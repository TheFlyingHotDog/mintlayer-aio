package com.example.wallet

import java.security.MessageDigest
import java.security.SecureRandom
import java.text.Normalizer
import java.util.Locale

data class MnemonicValidationResult(
    val isValid: Boolean,
    val normalizedPhrase: String = "",
    val wordCount: Int = 0,
    val invalidWords: List<String> = emptyList(),
    val errorMessage: String = ""
) {
    override fun toString(): String {
        return "MnemonicValidationResult(isValid=$isValid, wordCount=$wordCount, invalidCount=${invalidWords.size}, normalizedPhrase=<REDACTED>)"
    }
}

/**
 * Pure-Kotlin BIP-39 English mnemonic generator and checksum validator.
 * Loads the official 2,048-word BIP-39 English wordlist from `bip39_english.txt`.
 */
object Bip39MnemonicEngine {

    private val VALID_WORD_COUNTS = setOf(12, 15, 18, 21, 24)

    val wordlist: List<String> by lazy {
        val stream = Bip39MnemonicEngine::class.java.classLoader
            ?.getResourceAsStream("bip39_english.txt")
            ?: error("Missing bip39_english.txt resource")
        stream.bufferedReader(Charsets.UTF_8).useLines { seq ->
            seq.map { it.trim() }.filter { it.isNotEmpty() }.toList()
        }.also { list ->
            require(list.size == 2048) { "Expected 2048 BIP-39 words, found ${list.size}" }
        }
    }

    private val wordToIndex: Map<String, Int> by lazy {
        wordlist.withIndex().associate { (idx, word) -> word to idx }
    }

    /**
     * Generates a cryptographically secure 12-word (128-bit) or 24-word (256-bit) BIP-39 mnemonic.
     */
    fun generateMnemonic(wordCount: Int = 12, random: SecureRandom = SecureRandom()): String {
        require(wordCount in VALID_WORD_COUNTS) { "Word count must be one of $VALID_WORD_COUNTS" }
        val entropyBits = (wordCount * 11 * 32) / 33
        val entropy = ByteArray(entropyBits / 8)
        random.nextBytes(entropy)
        return try {
            entropyToMnemonic(entropy)
        } finally {
            entropy.fill(0)
        }
    }

    internal fun entropyToMnemonic(entropy: ByteArray): String {
        val entropyBits = entropy.size * 8
        require(entropyBits in setOf(128, 160, 192, 224, 256)) {
            "Invalid BIP-39 entropy length: $entropyBits bits"
        }
        val checksumBits = entropyBits / 32
        val hash = MessageDigest.getInstance("SHA-256").digest(entropy)
        val totalBits = entropyBits + checksumBits
        val wordCount = totalBits / 11

        val bits = BooleanArray(totalBits)
        try {
            for (i in 0 until entropyBits) {
                bits[i] = ((entropy[i / 8].toInt() ushr (7 - (i % 8))) and 1) == 1
            }
            for (i in 0 until checksumBits) {
                bits[entropyBits + i] = ((hash[i / 8].toInt() ushr (7 - (i % 8))) and 1) == 1
            }

            val words = ArrayList<String>(wordCount)
            for (w in 0 until wordCount) {
                var idx = 0
                for (b in 0 until 11) {
                    idx = (idx shl 1) or if (bits[w * 11 + b]) 1 else 0
                }
                words.add(wordlist[idx])
            }
            return words.joinToString(" ")
        } finally {
            bits.fill(false)
            hash.fill(0)
        }
    }

    fun normalizePhrase(raw: String): String {
        val nfkd = Normalizer.normalize(raw, Normalizer.Form.NFKD)
        return nfkd
            .replace("\uFEFF", "")
            .replace("\u200B", "")
            .replace("\u200C", "")
            .replace("\u200D", "")
            .replace("\u2060", "")
            .replace('\u00A0', ' ')
            .replace('\u2007', ' ')
            .replace('\u202F', ' ')
            .replace('\u3000', ' ')
            .trim()
            .lowercase(Locale.US)
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }
            .joinToString(" ")
    }

    fun validateMnemonic(rawPhrase: String): MnemonicValidationResult {
        val normalized = normalizePhrase(rawPhrase)
        if (normalized.isEmpty()) {
            return MnemonicValidationResult(
                isValid = false,
                errorMessage = "Enter a 12-word or 24-word BIP-39 recovery phrase."
            )
        }
        val words = normalized.split(' ')
        if (words.size !in VALID_WORD_COUNTS) {
            return MnemonicValidationResult(
                isValid = false,
                normalizedPhrase = normalized,
                wordCount = words.size,
                errorMessage = "Recovery phrase has ${words.size} words; BIP-39 requires 12, 15, 18, 21, or 24 words."
            )
        }

        val unknown = words.filter { it !in wordToIndex }
        if (unknown.isNotEmpty()) {
            return MnemonicValidationResult(
                isValid = false,
                normalizedPhrase = normalized,
                wordCount = words.size,
                invalidWords = unknown,
                errorMessage = "Unknown BIP-39 word(s): ${unknown.take(3).joinToString(", ")}"
            )
        }

        val totalBits = words.size * 11
        val checksumBits = totalBits / 33
        val entropyBits = totalBits - checksumBits
        val bits = BooleanArray(totalBits)
        val entropy = ByteArray(entropyBits / 8)
        var expectedHash: ByteArray? = null
        try {
            words.forEachIndexed { wIdx, word ->
                val value = wordToIndex[word]!!
                for (b in 0 until 11) {
                    bits[wIdx * 11 + b] = ((value ushr (10 - b)) and 1) == 1
                }
            }

            for (i in 0 until entropyBits) {
                if (bits[i]) {
                    val byteIdx = i / 8
                    val bitIdx = 7 - (i % 8)
                    entropy[byteIdx] = (entropy[byteIdx].toInt() or (1 shl bitIdx)).toByte()
                }
            }

            expectedHash = MessageDigest.getInstance("SHA-256").digest(entropy)
            for (i in 0 until checksumBits) {
                val expectedBit = ((expectedHash[i / 8].toInt() ushr (7 - (i % 8))) and 1) == 1
                if (bits[entropyBits + i] != expectedBit) {
                    return MnemonicValidationResult(
                        isValid = false,
                        normalizedPhrase = normalized,
                        wordCount = words.size,
                        errorMessage = "Invalid BIP-39 checksum — check the spelling and order of your recovery words."
                    )
                }
            }

            return MnemonicValidationResult(
                isValid = true,
                normalizedPhrase = normalized,
                wordCount = words.size
            )
        } finally {
            bits.fill(false)
            entropy.fill(0)
            expectedHash?.fill(0)
        }
    }

    fun suggestWords(prefix: String, limit: Int = 6): List<String> {
        val clean = Normalizer.normalize(prefix, Normalizer.Form.NFKD)
            .replace('\u3000', ' ')
            .trim()
            .lowercase(Locale.US)
        if (clean.length < 2) return emptyList()
        return wordlist.filter { it.startsWith(clean) }.take(limit)
    }
}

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

        val unknownEntries = words.mapIndexedNotNull { idx, word ->
            if (word !in wordToIndex) (idx + 1) to word else null
        }
        if (unknownEntries.isNotEmpty()) {
            val positionsText = unknownEntries.take(5).joinToString(", ") { "#${it.first}" } +
                if (unknownEntries.size > 5) ", …" else ""
            return MnemonicValidationResult(
                isValid = false,
                normalizedPhrase = normalized,
                wordCount = words.size,
                invalidWords = unknownEntries.map { it.second },
                errorMessage = "${unknownEntries.size} unrecognized BIP-39 word(s) at position(s) $positionsText. Check spelling and try again."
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

    /**
     * Selects [pickCount] distinct, sorted 0-based word indices using [SecureRandom] for
     * randomized backup spot-check verification (2 words for 12-word seeds, 3 words for 24-word seeds).
     */
    fun pickRandomVerificationIndices(
        wordCount: Int,
        pickCount: Int = if (wordCount >= 24) 3 else 2,
        random: SecureRandom = SecureRandom()
    ): List<Int> {
        if (wordCount <= 0 || pickCount <= 0) return emptyList()
        val count = pickCount.coerceAtMost(wordCount)
        val pool = (0 until wordCount).toMutableList()
        val picked = ArrayList<Int>(count)
        repeat(count) {
            val idx = random.nextInt(pool.size)
            picked.add(pool.removeAt(idx))
        }
        return picked.sorted()
    }
}

/**
 * Input hygiene and user-hazard detection for optional BIP-39 passphrases ("25th word").
 * Preserves case and spaces verbatim (required by BIP-39 / Mintlayer Rust / Mojito parity)
 * while stripping ASCII control characters (`\r`, `\n`, `\u0000`, etc.) and warning when
 * leading/trailing spaces or invisible Unicode characters could silently alter derived keys.
 */
object PassphraseInputPolicy {
    data class SanitizedPassphrase(
        val value: String,
        val strippedControlChars: Boolean
    ) {
        override fun toString(): String =
            "SanitizedPassphrase(length=${value.length}, strippedControlChars=$strippedControlChars)"
    }

    private val SPACE_LIKE_CHARS = setOf(
        '\u00A0', // Non-breaking space
        '\u2007', // Figure space
        '\u202F', // Narrow no-break space
        '\u3000'  // Ideographic full-width space
    )

    private val EXPLICIT_INVISIBLE_OR_NONSTANDARD_CHARS = setOf(
        '\uFEFF', // UTF-8 BOM / ZWNBSP
        '\u200B', // Zero-width space
        '\u200C', // Zero-width non-joiner
        '\u200D', // Zero-width joiner
        '\u2060', // Word joiner
        '\u00AD'  // Soft hyphen
    ) + SPACE_LIKE_CHARS

    fun sanitizeInput(raw: String): SanitizedPassphrase {
        if (raw.isEmpty()) return SanitizedPassphrase("", false)
        var stripped = false
        val sb = StringBuilder(raw.length)
        for (ch in raw) {
            val code = ch.code
            if (code in 0x00..0x1F || code == 0x7F) {
                stripped = true
            } else {
                sb.append(ch)
            }
        }
        return SanitizedPassphrase(
            value = if (stripped) sb.toString() else raw,
            strippedControlChars = stripped
        )
    }

    fun detectHazards(passphrase: String): List<String> {
        if (passphrase.isEmpty()) return emptyList()
        val warnings = ArrayList<String>(2)
        val first = passphrase.first()
        val last = passphrase.last()
        if (first.isWhitespace() || last.isWhitespace() ||
            first in SPACE_LIKE_CHARS ||
            last in SPACE_LIKE_CHARS
        ) {
            warnings.add(
                "Passphrase starts or ends with a space — spaces are significant in BIP-39 and change your derived wallet addresses."
            )
        }
        var hasInvisible = false
        var idx = 0
        while (idx < passphrase.length) {
            val cp = passphrase.codePointAt(idx)
            val charCount = Character.charCount(cp)
            val type = Character.getType(cp)
            if ((charCount == 1 && passphrase[idx] in EXPLICIT_INVISIBLE_OR_NONSTANDARD_CHARS) ||
                type == Character.FORMAT.toInt() ||
                type == Character.CONTROL.toInt() ||
                type == Character.LINE_SEPARATOR.toInt() ||
                type == Character.PARAGRAPH_SEPARATOR.toInt()
            ) {
                hasInvisible = true
                break
            }
            idx += charCount
        }
        if (hasInvisible) {
            warnings.add(
                "Passphrase contains invisible or non-standard Unicode characters (such as zero-width or non-breaking spaces). Double-check it matches your offline backup."
            )
        }
        return warnings
    }
}

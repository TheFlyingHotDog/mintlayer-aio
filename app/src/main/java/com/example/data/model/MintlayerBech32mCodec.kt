package com.example.data.model

/**
 * Pure-Kotlin, zero-dependency BIP-350 Bech32m cryptographic checksum engine for Mintlayer.
 *
 * Implements exact parity with `mintlayer-core` and the official Mintlayer Mobile SDK
 * (`org.mintlayer.wallet.bindings` UniFFI bindings, https://docs.mintlayer.org/docs/build/sdks/mobile-bindings/)
 * for watch-only Mainnet identifier verification without requiring private keys or native FFI binaries.
 *
 * Specification:
 * - BIP-350 Bech32m Polymod Constant: `0x2bc830a3`
 * - Bech32 Character Set: `"qpzry9x8gf2tvdw0s3jn54khce6mua7l"`
 * - Official Mintlayer Mainnet HRPs: `mtc`, `mptc`, `mstc`, `mmtc`, `mpool`, `mdelg`, `mmltk`, `mordr`, `mvrfpk` (plus legacy aliases `mpkc`, `mshc`)
 * - Official Mintlayer Testnet HRPs: `tmt`, `tpmt`, `tstc`, `tmtc`, `tpool`, `tdelg`, `tmltk`, `tordr`, `tvrfpk`
 *   (plus legacy/alternate testnet prefixes rejected as `TESTNET_REJECTED`)
 */
enum class Bech32mValidationStatus {
    EMPTY,
    VALID_MAINNET_BECH32M,
    TESTNET_REJECTED,
    INVALID_CHECKSUM,
    INVALID_CHARACTER_OR_MIXED_CASE,
    INVALID_LENGTH,
    UNRECOGNIZED_PREFIX
}

data class Bech32mValidationResult(
    val rawInput: String,
    val status: Bech32mValidationStatus,
    val hrp: String = "",
    val entityTypeLabel: String = "",
    val payloadByteCount: Int = 0,
    val isValidMainnet: Boolean = status == Bech32mValidationStatus.VALID_MAINNET_BECH32M,
    val isChecksumError: Boolean = status == Bech32mValidationStatus.INVALID_CHECKSUM ||
        status == Bech32mValidationStatus.INVALID_CHARACTER_OR_MIXED_CASE ||
        status == Bech32mValidationStatus.INVALID_LENGTH,
    val diagnosticMessage: String = ""
)

object MintlayerBech32mCodec {

    const val BECH32M_CONST: Int = 0x2bc830a3
    private const val BECH32_CHARSET = "qpzry9x8gf2tvdw0s3jn54khce6mua7l"

    private val GENERATOR = intArrayOf(
        0x3b6a57b2,
        0x26508e6d,
        0x1ea119fa,
        0x3d4233dd,
        0x2a1462b3
    )

    private val CHAR_TO_VALUE: IntArray = IntArray(128) { -1 }.apply {
        BECH32_CHARSET.forEachIndexed { index, ch ->
            this[ch.code] = index
            this[ch.uppercaseChar().code] = index
        }
    }

    val MAINNET_HRP_LABELS: Map<String, String> = mapOf(
        "mtc" to "Mainnet Public Key Hash Address",
        "mmtc" to "Mainnet Classic Multisig Address",
        "mpkc" to "Mainnet Public Key Address",
        "mshc" to "Mainnet Script Hash Address",
        "mstc" to "Mainnet Script Hash Address",
        "mptc" to "Mainnet Pool Staker Key Address",
        "mpool" to "Mainnet Staking Pool ID",
        "mdelg" to "Mainnet PoS Delegation ID",
        "mmltk" to "Mainnet MLS-01 Token ID",
        "mordr" to "Mainnet Native Order V2 ID",
        "mvrfpk" to "Mainnet VRF Consensus Public Key"
    )

    /**
     * Exact SCALE-encoded payload byte lengths per Mintlayer Mainnet HRP (matching `mintlayer-core`
     * `common/src/address/mod.rs` and `crypto::key` / `chain::tokens` / `pos` encodings).
     */
    val MAINNET_HRP_EXPECTED_BYTE_LENGTHS: Map<String, Set<Int>> = mapOf(
        "mtc" to setOf(21),
        "mmtc" to setOf(21),
        "mpool" to setOf(32),
        "mdelg" to setOf(32),
        "mmltk" to setOf(32),
        "mordr" to setOf(32),
        "mvrfpk" to setOf(33),
        "mshc" to setOf(33),
        "mstc" to setOf(33),
        "mptc" to setOf(34, 35),
        "mpkc" to setOf(34, 35)
    )

    /**
     * Mintlayer Core v1.5.2 (`wallet/src/send_request/mod.rs::check_payment_outputs`) refuses
     * ordinary wallet payments (`Transfer` / `LockThenTransfer`) to `Destination::ScriptHash`
     * (`mstc1...`, plus legacy alias `mshc1...`) because script-hash outputs cannot currently be spent.
     * Read-only Explorer & Watchlist inspection remains allowed.
     */
    val SCRIPT_HASH_HRPS: Set<String> = setOf("mstc", "mshc")

    /**
     * Spendable Mintlayer Mainnet destination HRPs accepted for ordinary outgoing payments:
     * `mtc` (`PublicKeyHash`), `mptc` (`PublicKey`), and `mmtc` (`ClassicMultisig`).
     */
    val SENDABLE_MAINNET_ADDRESS_HRPS: Set<String> = setOf("mtc", "mptc", "mmtc")

    fun isScriptHashAddress(address: String?): Boolean {
        val clean = address?.trim().orEmpty()
        val sep = clean.lastIndexOf('1')
        if (sep <= 0) return false
        return clean.substring(0, sep).lowercase(java.util.Locale.US) in SCRIPT_HASH_HRPS
    }

    val TESTNET_HRPS: Set<String> = setOf(
        // Official Mintlayer Core (Babbage / Lovelace) Testnet HRPs
        "tmt",
        "tpmt",
        "tstc",
        "tmtc",
        "tpool",
        "tdelg",
        "tmltk",
        "tordr",
        "tvrfpk",
        // Legacy / alternate / typo testnet prefixes (kept so non-Mainnet inputs still classify as TESTNET_REJECTED)
        "tmmtc",
        "tmpkc",
        "tmshc",
        "tmstc",
        "tmptc",
        "tmpool",
        "tmdelg",
        "tmmltk",
        "tmordr",
        "tmvrfpk",
        "t1ml",
        "tml",
        "tmpo",
        "tmdlg",
        "tb"
    )

    /**
     * Validates a single Mintlayer identifier against BIP-350 Bech32m rules and official Mainnet HRPs.
     */
    fun validate(input: String?): Bech32mValidationResult {
        val clean = input?.trim().orEmpty()
        if (clean.isEmpty()) {
            return Bech32mValidationResult(
                rawInput = "",
                status = Bech32mValidationStatus.EMPTY,
                diagnosticMessage = ""
            )
        }

        // Reject Testnet immediately before or after separator parsing
        if (MintlayerNetwork.isTestnetAddress(clean)) {
            val sep = clean.lastIndexOf('1')
            val hrp = if (sep > 0) clean.substring(0, sep).lowercase() else clean.take(4).lowercase()
            return Bech32mValidationResult(
                rawInput = clean,
                status = Bech32mValidationStatus.TESTNET_REJECTED,
                hrp = hrp,
                entityTypeLabel = "Testnet Identifier (Excluded)",
                diagnosticMessage = "Testnet identifier (${hrp}1...) detected. This app exclusively monitors live Mintlayer Mainnet."
            )
        }

        val hasLower = clean.any { it in 'a'..'z' }
        val hasUpper = clean.any { it in 'A'..'Z' }
        val sepIndex = clean.lastIndexOf('1')
        val candidateHrp = if (sepIndex > 0) clean.substring(0, sepIndex).lowercase() else ""

        if (candidateHrp in TESTNET_HRPS) {
            return Bech32mValidationResult(
                rawInput = clean,
                status = Bech32mValidationStatus.TESTNET_REJECTED,
                hrp = candidateHrp,
                entityTypeLabel = "Testnet Identifier (Excluded)",
                diagnosticMessage = "Testnet identifier (${candidateHrp}1...) detected. Only Mintlayer Mainnet identifiers are tracked."
            )
        }

        val entityLabel = MAINNET_HRP_LABELS[candidateHrp]
        if (sepIndex <= 0 || entityLabel == null) {
            return Bech32mValidationResult(
                rawInput = clean,
                status = Bech32mValidationStatus.UNRECOGNIZED_PREFIX,
                hrp = candidateHrp,
                diagnosticMessage = "Enter a full Mintlayer Mainnet Bech32m identifier (mtc1..., mpool1..., mdelg1..., mmltk1..., mordr1...)."
            )
        }

        if (hasLower && hasUpper) {
            return Bech32mValidationResult(
                rawInput = clean,
                status = Bech32mValidationStatus.INVALID_CHARACTER_OR_MIXED_CASE,
                hrp = candidateHrp,
                entityTypeLabel = entityLabel,
                diagnosticMessage = "Invalid BIP-350 Bech32m casing: mixed uppercase and lowercase characters are not permitted."
            )
        }

        val dataPart = clean.substring(sepIndex + 1)
        if (dataPart.length < 7 || clean.length > 90) {
            return Bech32mValidationResult(
                rawInput = clean,
                status = Bech32mValidationStatus.INVALID_LENGTH,
                hrp = candidateHrp,
                entityTypeLabel = entityLabel,
                diagnosticMessage = "Incomplete $entityLabel (${clean.length} chars) — paste the full Bech32m string including its 6-character checksum."
            )
        }

        val values = IntArray(dataPart.length)
        for (i in dataPart.indices) {
            val ch = dataPart[i]
            val code = ch.code
            val mapped = if (code in 0..127) CHAR_TO_VALUE[code] else -1
            if (mapped == -1) {
                return Bech32mValidationResult(
                    rawInput = clean,
                    status = Bech32mValidationStatus.INVALID_CHARACTER_OR_MIXED_CASE,
                    hrp = candidateHrp,
                    entityTypeLabel = entityLabel,
                    diagnosticMessage = "Invalid Bech32m character '$ch' at position ${sepIndex + 2 + i} (characters '1', 'b', 'i', and 'o' are excluded by BIP-350)."
                )
            }
            values[i] = mapped
        }

        val polymodVal = polymod(hrpExpand(candidateHrp), values)
        if (polymodVal != BECH32M_CONST) {
            return Bech32mValidationResult(
                rawInput = clean,
                status = Bech32mValidationStatus.INVALID_CHECKSUM,
                hrp = candidateHrp,
                entityTypeLabel = entityLabel,
                diagnosticMessage = "Invalid BIP-350 Bech32m checksum for ${candidateHrp}1... — verify that no character was mistyped or truncated."
            )
        }

        val dataWordsWithoutChecksum = values.copyOfRange(0, values.size - 6)
        // Strict BIP-350 5->8 bit conversion with zero-padding verification; fail closed on any padding error.
        val decodedBytes = convertBits(dataWordsWithoutChecksum, fromBits = 5, toBits = 8, pad = false)
            ?: return Bech32mValidationResult(
                rawInput = clean,
                status = Bech32mValidationStatus.INVALID_LENGTH,
                hrp = candidateHrp,
                entityTypeLabel = entityLabel,
                payloadByteCount = 0,
                diagnosticMessage = "Invalid BIP-350 Bech32m bit-padding in $entityLabel."
            )

        val byteLen = decodedBytes.size
        val allowedByteLengths = MAINNET_HRP_EXPECTED_BYTE_LENGTHS[candidateHrp]
        if (allowedByteLengths == null || byteLen !in allowedByteLengths) {
            val expectedDesc = allowedByteLengths?.sorted()?.joinToString(" or ") ?: "valid"
            return Bech32mValidationResult(
                rawInput = clean,
                status = Bech32mValidationStatus.INVALID_LENGTH,
                hrp = candidateHrp,
                entityTypeLabel = entityLabel,
                payloadByteCount = byteLen,
                diagnosticMessage = "Invalid payload length ($byteLen bytes; expected $expectedDesc bytes) for $entityLabel."
            )
        }

        return Bech32mValidationResult(
            rawInput = clean,
            status = Bech32mValidationStatus.VALID_MAINNET_BECH32M,
            hrp = candidateHrp,
            entityTypeLabel = entityLabel,
            payloadByteCount = byteLen,
            diagnosticMessage = "Verified BIP-350 Bech32m Checksum • $entityLabel"
        )
    }

    /**
     * Encodes a raw payload into a spec-compliant BIP-350 Bech32m string for a given HRP.
     */
    fun encode(hrp: String, payload: ByteArray): String {
        val cleanHrp = hrp.trim().lowercase()
        require(cleanHrp.isNotEmpty()) { "HRP must not be empty" }
        val payloadInts = IntArray(payload.size) { payload[it].toInt() and 0xFF }
        val fiveBitData = convertBits(payloadInts, fromBits = 8, toBits = 5, pad = true)
            ?: error("Failed to convert payload bits to 5-bit words")
        val checksum = createChecksum(cleanHrp, fiveBitData)
        return buildString(cleanHrp.length + 1 + fiveBitData.size + checksum.size) {
            append(cleanHrp)
            append('1')
            for (v in fiveBitData) append(BECH32_CHARSET[v])
            for (v in checksum) append(BECH32_CHARSET[v])
        }
    }

    private fun hrpExpand(hrp: String): IntArray {
        val out = IntArray(hrp.length * 2 + 1)
        for (i in hrp.indices) {
            out[i] = hrp[i].code ushr 5
            out[i + hrp.length + 1] = hrp[i].code and 31
        }
        out[hrp.length] = 0
        return out
    }

    private fun polymod(hrpExpanded: IntArray, dataValues: IntArray): Int {
        var chk = 1
        for (v in hrpExpanded) {
            val top = chk ushr 25
            chk = ((chk and 0x1ffffff) shl 5) xor v
            for (i in 0 until 5) {
                if (((top ushr i) and 1) != 0) {
                    chk = chk xor GENERATOR[i]
                }
            }
        }
        for (v in dataValues) {
            val top = chk ushr 25
            chk = ((chk and 0x1ffffff) shl 5) xor v
            for (i in 0 until 5) {
                if (((top ushr i) and 1) != 0) {
                    chk = chk xor GENERATOR[i]
                }
            }
        }
        return chk
    }

    private fun createChecksum(hrp: String, dataFiveBit: IntArray): IntArray {
        val padded = IntArray(dataFiveBit.size + 6)
        dataFiveBit.copyInto(padded, 0)
        val mod = polymod(hrpExpand(hrp), padded) xor BECH32M_CONST
        return IntArray(6) { i -> (mod ushr (5 * (5 - i))) and 31 }
    }

    private fun convertBits(data: IntArray, fromBits: Int, toBits: Int, pad: Boolean): IntArray? {
        var acc = 0
        var bits = 0
        val out = ArrayList<Int>((data.size * fromBits + toBits - 1) / toBits)
        val maxv = (1 shl toBits) - 1
        val maxAcc = (1 shl (fromBits + toBits - 1)) - 1
        for (value in data) {
            if (value < 0 || (value ushr fromBits) != 0) return null
            acc = ((acc shl fromBits) or value) and maxAcc
            bits += fromBits
            while (bits >= toBits) {
                bits -= toBits
                out.add((acc ushr bits) and maxv)
            }
        }
        if (pad) {
            if (bits > 0) {
                out.add((acc shl (toBits - bits)) and maxv)
            }
        } else if (bits >= fromBits || ((acc shl (toBits - bits)) and maxv) != 0) {
            return null
        }
        return out.toIntArray()
    }
}

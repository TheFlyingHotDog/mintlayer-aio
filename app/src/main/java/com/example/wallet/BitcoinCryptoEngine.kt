package com.example.wallet

import fr.acinq.bitcoin.Bitcoin
import fr.acinq.bitcoin.ByteVector
import fr.acinq.bitcoin.Chain
import fr.acinq.bitcoin.DeterministicWallet
import fr.acinq.bitcoin.KeyPath
import fr.acinq.bitcoin.OP_CHECKSEQUENCEVERIFY
import fr.acinq.bitcoin.OP_CHECKSIG
import fr.acinq.bitcoin.OP_DROP
import fr.acinq.bitcoin.OP_ELSE
import fr.acinq.bitcoin.OP_ENDIF
import fr.acinq.bitcoin.OP_EQUALVERIFY
import fr.acinq.bitcoin.OP_HASH160
import fr.acinq.bitcoin.OP_IF
import fr.acinq.bitcoin.OP_PUSHDATA
import fr.acinq.bitcoin.OP_SHA256
import fr.acinq.bitcoin.OutPoint
import fr.acinq.bitcoin.PrivateKey
import fr.acinq.bitcoin.PublicKey
import fr.acinq.bitcoin.Satoshi
import fr.acinq.bitcoin.Script
import fr.acinq.bitcoin.ScriptElt
import fr.acinq.bitcoin.ScriptWitness
import fr.acinq.bitcoin.SigHash
import fr.acinq.bitcoin.SigVersion
import fr.acinq.bitcoin.Transaction
import fr.acinq.bitcoin.TxId
import fr.acinq.bitcoin.TxIn
import fr.acinq.bitcoin.TxOut
import fr.acinq.bitcoin.byteVector
import fr.acinq.bitcoin.byteVector32
import fr.acinq.bitcoin.utils.Either
import java.security.MessageDigest
import java.text.Normalizer
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Mojito-aligned Bitcoin HD account derivation standards (single BIP-39 seed):
 *  - Primary default: Native SegWit (`BIP-84`, `m/84'/0'/0'`, `bc1q...` P2WPKH)
 *  - Legacy compatibility: Nested SegWit (`BIP-49`, `m/49'/0'/0'`, `3...` P2SH-P2WPKH)
 *
 * Taproot (`BIP-86` / `bc1p...`) is intentionally omitted from local Receive generation so
 * users never receive to an address Mojito Wallet doesn't scan, while sending *to* external
 * `bc1p...` Taproot recipients remains fully supported.
 */
enum class BitcoinAddressType(
    val purpose: Int,
    val accountPath: String,
    val displayLabel: String,
    val shortBadge: String,
    val hrpPrefix: String
) {
    NATIVE_SEGWIT_BIP84(84, "m/84'/0'/0'", "Native SegWit (BIP-84)", "bc1q SegWit", "bc1q"),
    NESTED_SEGWIT_BIP49(49, "m/49'/0'/0'", "Nested SegWit (BIP-49)", "3... Legacy SegWit", "3")
}

data class DerivedBitcoinAccountMaterial(
    val segwitZpub: String,
    val nestedSegwitYpub: String,
    val primarySegwitAddress: String,
    val primaryNestedSegwitAddress: String,
    val primarySegwitPubKeyHex: String
)

data class BitcoinUtxoInputSpec(
    val txid: String,
    val vout: Int,
    val valueSats: Long,
    val address: String,
    val addressType: BitcoinAddressType,
    val chainType: HdChainType,
    val keyIndex: Int,
    val confirmed: Boolean = true
)

data class BitcoinTxOutputSpec(
    val address: String,
    val amountSats: Long
)

data class SignedBitcoinTransactionResult(
    val txid: String,
    val rawTxHex: String,
    val vsizeBytes: Long,
    val feeSats: Long
)

data class BitcoinHtlcContractSpec(
    val p2wshAddress: String,
    val witnessScriptHex: String,
    val secretHashHex: String,
    val spendPubKeyHex: String,
    val refundPubKeyHex: String,
    val refundCsvBlocks: Int
)

data class ParsedBtcHtlcScript(
    val secretHashHex: String,
    val spendPubKeyHex: String,
    val refundPubKeyHex: String,
    val refundCsvBlocks: Int
)

/**
 * Audited native Bitcoin (BTC) cryptography & HD derivation engine powered by ACINQ's
 * `bitcoin-kmp` + `libsecp256k1` (`secp256k1-kmp`), matching Mojito Wallet's exact
 * Bitcoin derivation paths from the same BIP-39 seed:
 *  - Primary: Native SegWit (`BIP-84`, `m/84'/0'/0'`, `bc1q...` P2WPKH)
 *  - Legacy compatibility: Nested SegWit (`BIP-49`, `m/49'/0'/0'`, `3...` P2SH-P2WPKH)
 *  - Sending to any valid Mainnet address (`bc1q...`, `bc1p...` Taproot, `3...`, `1...`)
 *  - Custom Bitcoin P2WSH HTLC scripts (fund, claim with 32-byte secret, CSV refund) for
 *    Phase 4 native BTC <-> ML atomic swaps.
 */
object BitcoinCryptoEngine {

    const val MAX_BTC_SATS = 2_100_000_000_000_000L
    const val RBF_SEQUENCE = 0xFFFFFFFDL
    private const val BIP39_PBKDF2_ITERATIONS = 2048
    private const val BIP39_SEED_BYTES = 64
    private const val HMAC_SHA512_ALGORITHM = "HmacSHA512"
    private val MAINNET_HASH = Chain.Mainnet.chainHash
    private val HEX_64_REGEX = Regex("^[0-9a-f]{64}$")

    /**
     * Pure-Kotlin, zeroizable BIP-39 PBKDF2-HMAC-SHA512 seed derivation backed by JCA
     * `Mac.getInstance("HmacSHA512")`:
     *  - Applies Unicode NFKD normalization to both mnemonic and passphrase (exact BIP-39 /
     *    Mintlayer Rust `bip39::Mnemonic::to_seed` / Mojito parity).
     *  - Supports full UTF-8 / non-ASCII passphrases (accented letters, currency symbols, CJK,
     *    smart apostrophes, emoji) without `bitcoin-kmp`'s ASCII-only crash.
     *  - Preserves passphrase whitespace verbatim (never trims or collapses passphrase spaces).
     *  - Zeroes password, salt, block, and intermediate HMAC buffers in `finally`.
     */
    internal fun bip39MnemonicToSeed(
        mnemonic: String,
        passphrase: String? = null
    ): ByteArray {
        val normalizedMnemonic = Normalizer.normalize(
            Bip39MnemonicEngine.normalizePhrase(mnemonic),
            Normalizer.Form.NFKD
        )
        require(normalizedMnemonic.isNotEmpty()) { "BIP-39 mnemonic must not be empty." }
        val normalizedPassphrase = Normalizer.normalize(
            passphrase?.takeIf { it.isNotEmpty() }.orEmpty(),
            Normalizer.Form.NFKD
        )
        val passwordBytes = normalizedMnemonic.toByteArray(Charsets.UTF_8)
        val saltPrefixBytes = "mnemonic".toByteArray(Charsets.UTF_8)
        val passBytes = normalizedPassphrase.toByteArray(Charsets.UTF_8)
        val saltBlock = ByteArray(saltPrefixBytes.size + passBytes.size + 4)
        val u = ByteArray(BIP39_SEED_BYTES)
        val acc = ByteArray(BIP39_SEED_BYTES)
        var succeeded = false
        try {
            System.arraycopy(saltPrefixBytes, 0, saltBlock, 0, saltPrefixBytes.size)
            if (passBytes.isNotEmpty()) {
                System.arraycopy(passBytes, 0, saltBlock, saltPrefixBytes.size, passBytes.size)
            }
            // PBKDF2 block index INT(1) big-endian (dkLen = 64 == hLen = 64, single block)
            saltBlock[saltBlock.size - 4] = 0
            saltBlock[saltBlock.size - 3] = 0
            saltBlock[saltBlock.size - 2] = 0
            saltBlock[saltBlock.size - 1] = 1

            val mac = Mac.getInstance(HMAC_SHA512_ALGORITHM)
            val keySpec = SecretKeySpec(passwordBytes, HMAC_SHA512_ALGORITHM)
            mac.init(keySpec)

            mac.update(saltBlock)
            mac.doFinal(u, 0)
            System.arraycopy(u, 0, acc, 0, BIP39_SEED_BYTES)
            for (iter in 2..BIP39_PBKDF2_ITERATIONS) {
                mac.update(u)
                mac.doFinal(u, 0)
                for (j in 0 until BIP39_SEED_BYTES) {
                    acc[j] = (acc[j].toInt() xor u[j].toInt()).toByte()
                }
            }
            succeeded = true
            return acc
        } finally {
            passwordBytes.fill(0)
            saltPrefixBytes.fill(0)
            passBytes.fill(0)
            saltBlock.fill(0)
            u.fill(0)
            if (!succeeded) {
                acc.fill(0)
            }
        }
    }

    fun deriveMainnetAccounts(
        mnemonic: String,
        passphrase: String? = null
    ): DerivedBitcoinAccountMaterial {
        val seed = bip39MnemonicToSeed(mnemonic, passphrase)
        try {
            val master = DeterministicWallet.generate(seed)
            val segwitAccount = master.derivePrivateKey(BitcoinAddressType.NATIVE_SEGWIT_BIP84.accountPath)
            val nestedSegwitAccount = master.derivePrivateKey(BitcoinAddressType.NESTED_SEGWIT_BIP49.accountPath)

            val segwitXpub = segwitAccount.extendedPublicKey
            val nestedSegwitXpub = nestedSegwitAccount.extendedPublicKey

            val firstSegwitPub = segwitXpub.derivePublicKey("0/0").publicKey
            val firstNestedPub = nestedSegwitXpub.derivePublicKey("0/0").publicKey

            return DerivedBitcoinAccountMaterial(
                segwitZpub = segwitXpub.encode(DeterministicWallet.zpub),
                nestedSegwitYpub = nestedSegwitXpub.encode(DeterministicWallet.ypub),
                primarySegwitAddress = firstSegwitPub.p2wpkhAddress(MAINNET_HASH),
                primaryNestedSegwitAddress = p2shP2wpkhAddress(firstNestedPub),
                primarySegwitPubKeyHex = firstSegwitPub.value.toHex()
            )
        } finally {
            seed.fill(0)
        }
    }

    private fun decodeValidatedMainnetAccountXpub(
        encodedAccountXpub: String,
        addressType: BitcoinAddressType
    ): DeterministicWallet.ExtendedPublicKey {
        val (prefix, xpub) = DeterministicWallet.ExtendedPublicKey.decode(
            encodedAccountXpub.trim(),
            KeyPath(addressType.accountPath)
        )
        val allowedPrefixes = when (addressType) {
            BitcoinAddressType.NATIVE_SEGWIT_BIP84 -> setOf(DeterministicWallet.zpub, DeterministicWallet.xpub)
            BitcoinAddressType.NESTED_SEGWIT_BIP49 -> setOf(DeterministicWallet.ypub, DeterministicWallet.xpub)
        }
        require(prefix in allowedPrefixes) {
            "Unsupported or non-Mainnet extended public key prefix for ${addressType.displayLabel}."
        }
        return xpub
    }

    fun deriveAddressFromAccountXpub(
        encodedAccountXpub: String,
        addressType: BitcoinAddressType,
        chainType: HdChainType,
        index: Int
    ): String {
        require(index >= 0) { "HD index must be non-negative" }
        val xpub = decodeValidatedMainnetAccountXpub(encodedAccountXpub, addressType)
        val pub = xpub.derivePublicKey("${chainType.pathBranch}/$index").publicKey
        return when (addressType) {
            BitcoinAddressType.NATIVE_SEGWIT_BIP84 -> pub.p2wpkhAddress(MAINNET_HASH)
            BitcoinAddressType.NESTED_SEGWIT_BIP49 -> p2shP2wpkhAddress(pub)
        }
    }

    fun derivePublicKeyHexFromAccountXpub(
        encodedAccountXpub: String,
        addressType: BitcoinAddressType,
        chainType: HdChainType,
        index: Int
    ): String {
        require(index >= 0) { "HD index must be non-negative" }
        val xpub = decodeValidatedMainnetAccountXpub(encodedAccountXpub, addressType)
        return xpub.derivePublicKey("${chainType.pathBranch}/$index").publicKey.value.toHex()
    }

    /**
     * Derives the standard BIP-49 P2SH-P2WPKH (`3...`) Mainnet address from a compressed public key.
     */
    fun p2shP2wpkhAddress(pubKey: PublicKey): String {
        val p2shScript = Script.pay2sh(Script.pay2wpkh(pubKey))
        return when (val res = Bitcoin.addressFromPublicKeyScript(MAINNET_HASH, p2shScript)) {
            is Either.Right -> res.value
            is Either.Left -> throw IllegalStateException("Failed to derive BIP-49 address: ${res.value}")
        }
    }

    /**
     * Validates any Mainnet Bitcoin recipient address, including Native SegWit (`bc1q...`),
     * Taproot (`bc1p...`), Nested SegWit (`3...`), and Legacy P2PKH (`1...`).
     */
    fun isValidMainnetAddress(address: String): Boolean {
        val clean = address.trim()
        if (clean.isEmpty()) return false
        return Bitcoin.addressToPublicKeyScript(MAINNET_HASH, clean) is Either.Right
    }

    fun addressToScriptPubKeyBytes(address: String): ByteArray {
        val clean = address.trim()
        return when (val res = Bitcoin.addressToPublicKeyScript(MAINNET_HASH, clean)) {
            is Either.Right -> Script.write(res.value)
            is Either.Left -> throw IllegalArgumentException("Invalid Bitcoin Mainnet address ($clean): ${res.value}")
        }
    }

    /**
     * Accurate virtual-byte (`vB`) estimate for mixed BIP-84 Native SegWit (P2WPKH ~68 vB/in)
     * and BIP-49 Nested SegWit (P2SH-P2WPKH ~91 vB/in) inputs and arbitrary outputs (including `bc1p...`).
     */
    fun estimateTransactionVsize(
        inputs: List<BitcoinUtxoInputSpec>,
        outputs: List<BitcoinTxOutputSpec>
    ): Long {
        var weight = 42L // version(4) + segwit marker/flag(2) + counts(2) + locktime(4) = 10.5 vB
        for (input in inputs) {
            weight += when (input.addressType) {
                BitcoinAddressType.NATIVE_SEGWIT_BIP84 -> 272L // 68 vB
                BitcoinAddressType.NESTED_SEGWIT_BIP49 -> 364L // 91 vB (includes 23-byte scriptSig)
            }
        }
        for (out in outputs) {
            val spkLen = runCatching { addressToScriptPubKeyBytes(out.address).size }.getOrDefault(34)
            weight += (8L + 1L + spkLen) * 4L
        }
        return ((weight + 3L) / 4L).coerceAtLeast(110L)
    }

    /**
     * Builds and signs a Bitcoin Mainnet transaction spending any mix of BIP-84 (`bc1q` P2WPKH)
     * and BIP-49 (`3...` P2SH-P2WPKH) UTXOs from the user's BIP-39 mnemonic, paying to any valid
     * Mainnet recipient address (`bc1q...`, `bc1p...`, `3...`, or `1...`).
     */
    fun buildAndSignTransaction(
        mnemonic: String,
        passphrase: String?,
        inputs: List<BitcoinUtxoInputSpec>,
        outputs: List<BitcoinTxOutputSpec>,
        lockTime: Long = 0L,
        sequences: List<Long>? = null
    ): SignedBitcoinTransactionResult {
        require(inputs.isNotEmpty()) { "Bitcoin transaction requires at least one UTXO input" }
        require(outputs.isNotEmpty()) { "Bitcoin transaction requires at least one output" }
        require(lockTime in 0L..0xFFFFFFFFL) { "Invalid Bitcoin lockTime ($lockTime)." }
        if (sequences != null) {
            require(sequences.size == inputs.size) {
                "Bitcoin input sequences count (${sequences.size}) must match inputs count (${inputs.size})."
            }
            sequences.forEachIndexed { idx, seq ->
                require(seq in 0L..0xFFFFFFFFL) {
                    "Invalid Bitcoin input sequence ($seq) at index $idx."
                }
            }
        }

        // P2-5: Validate unique outpoints, 64-hex txids, valid bounds, overflow-safe sums, and totalIn > totalOut
        // BEFORE touching the mnemonic or deriving any private keys.
        val seenOutpoints = HashSet<String>(inputs.size)
        var totalIn = 0L
        val normalizedInputTxids = ArrayList<String>(inputs.size)
        for (spec in inputs) {
            val cleanTxid = spec.txid.trim().lowercase()
            require(HEX_64_REGEX.matches(cleanTxid)) {
                "Invalid Bitcoin input txid (expected 64 hex chars)."
            }
            require(spec.vout >= 0) { "Invalid Bitcoin input vout (${spec.vout})." }
            require(spec.keyIndex >= 0) { "Invalid Bitcoin HD keyIndex (${spec.keyIndex})." }
            require(spec.valueSats in 1L..MAX_BTC_SATS) {
                "Invalid Bitcoin input amount (${spec.valueSats} sats; must be in 1..$MAX_BTC_SATS)."
            }
            require(seenOutpoints.add("$cleanTxid:${spec.vout}")) {
                "Duplicate Bitcoin input outpoint ($cleanTxid:${spec.vout}) rejected."
            }
            totalIn = try {
                Math.addExact(totalIn, spec.valueSats)
            } catch (e: ArithmeticException) {
                throw IllegalArgumentException("Bitcoin input sum overflow.", e)
            }
            require(totalIn <= MAX_BTC_SATS) {
                "Bitcoin total input amount ($totalIn sats) exceeds maximum BTC supply."
            }
            normalizedInputTxids.add(cleanTxid)
        }

        var totalOut = 0L
        for (out in outputs) {
            require(out.amountSats in 1L..MAX_BTC_SATS) {
                "Invalid Bitcoin output amount (${out.amountSats} sats; must be in 1..$MAX_BTC_SATS)."
            }
            require(isValidMainnetAddress(out.address)) {
                "Invalid Bitcoin Mainnet output address (${out.address.trim()})."
            }
            totalOut = try {
                Math.addExact(totalOut, out.amountSats)
            } catch (e: ArithmeticException) {
                throw IllegalArgumentException("Bitcoin output sum overflow.", e)
            }
            require(totalOut <= MAX_BTC_SATS) {
                "Bitcoin total output amount ($totalOut sats) exceeds maximum BTC supply."
            }
        }
        require(totalIn > totalOut) {
            "Bitcoin transaction inputs ($totalIn sats) must strictly exceed outputs ($totalOut sats) to pay a positive network fee."
        }
        val feeSats = Math.subtractExact(totalIn, totalOut)

        val seed = bip39MnemonicToSeed(mnemonic, passphrase)
        try {
            val master = DeterministicWallet.generate(seed)
            val segwitAcct = master.derivePrivateKey(BitcoinAddressType.NATIVE_SEGWIT_BIP84.accountPath)
            val nestedAcct = master.derivePrivateKey(BitcoinAddressType.NESTED_SEGWIT_BIP49.accountPath)

            val txIns = inputs.mapIndexed { idx, spec ->
                TxIn(
                    outPoint = OutPoint(TxId(normalizedInputTxids[idx]), spec.vout.toLong()),
                    signatureScript = ByteVector.empty,
                    sequence = sequences?.get(idx) ?: RBF_SEQUENCE
                )
            }
            val txOuts = outputs.map { out ->
                TxOut(Satoshi(out.amountSats), addressToScriptPubKeyBytes(out.address))
            }

            var tx = Transaction(version = 2L, txIn = txIns, txOut = txOuts, lockTime = lockTime)

            inputs.forEachIndexed { idx, spec ->
                val childPath = "${spec.chainType.pathBranch}/${spec.keyIndex}"
                when (spec.addressType) {
                    BitcoinAddressType.NATIVE_SEGWIT_BIP84 -> {
                        val priv = segwitAcct.derivePrivateKey(childPath).privateKey
                        val pub = priv.publicKey()
                        val derivedAddr = pub.p2wpkhAddress(MAINNET_HASH)
                        if (spec.address.isNotBlank()) {
                            require(derivedAddr.equals(spec.address.trim(), ignoreCase = true)) {
                                "Derived BIP-84 address ($derivedAddr at $childPath) does not match input UTXO owner (${spec.address.trim()})."
                            }
                        }
                        val sig = tx.signInput(
                            inputIndex = idx,
                            previousOutputScript = Script.pay2pkh(pub),
                            sighashType = SigHash.SIGHASH_ALL,
                            amount = Satoshi(spec.valueSats),
                            signatureVersion = SigVersion.SIGVERSION_WITNESS_V0,
                            privateKey = priv
                        )
                        tx = tx.updateWitness(idx, Script.witnessPay2wpkh(pub, sig.byteVector()))
                    }

                    BitcoinAddressType.NESTED_SEGWIT_BIP49 -> {
                        val priv = nestedAcct.derivePrivateKey(childPath).privateKey
                        val pub = priv.publicKey()
                        val derivedAddr = p2shP2wpkhAddress(pub)
                        if (spec.address.isNotBlank()) {
                            require(derivedAddr.equals(spec.address.trim(), ignoreCase = true)) {
                                "Derived BIP-49 address ($derivedAddr at $childPath) does not match input UTXO owner (${spec.address.trim()})."
                            }
                        }
                        val redeemScriptBytes = Script.write(Script.pay2wpkh(pub))
                        val scriptSigBytes = Script.write(listOf(OP_PUSHDATA(redeemScriptBytes)))
                        val sig = tx.signInput(
                            inputIndex = idx,
                            previousOutputScript = Script.pay2pkh(pub),
                            sighashType = SigHash.SIGHASH_ALL,
                            amount = Satoshi(spec.valueSats),
                            signatureVersion = SigVersion.SIGVERSION_WITNESS_V0,
                            privateKey = priv
                        )
                        tx = tx.updateSigScript(idx, scriptSigBytes)
                            .updateWitness(idx, Script.witnessPay2wpkh(pub, sig.byteVector()))
                    }
                }
            }

            val rawBytes = Transaction.write(tx)
            val vsize = ((tx.weight().toLong() + 3L) / 4L).coerceAtLeast(1L)

            return SignedBitcoinTransactionResult(
                txid = tx.txid.toString(),
                rawTxHex = rawBytes.byteVector().toHex(),
                vsizeBytes = vsize,
                feeSats = feeSats
            )
        } finally {
            seed.fill(0)
        }
    }

    // =========================================================================
    // PHASE 4 BRIDGE: BITCOIN P2WSH HTLC SCRIPT BUILDING & SIGNING (BTC <-> ML)
    // =========================================================================

    fun buildBtcHtlcContract(
        secretHashHex: String,
        spendPubKeyHex: String,
        refundPubKeyHex: String,
        refundCsvBlocks: Int = 72
    ): BitcoinHtlcContractSpec {
        val cleanHash = NativeMintlayerCryptoEngine.stripSingleHexPrefix(secretHashHex).lowercase()
        val isHash160 = cleanHash.length == 40 && cleanHash.all { it in '0'..'9' || it in 'a'..'f' }
        val isSha256 = cleanHash.length == 64 && cleanHash.all { it in '0'..'9' || it in 'a'..'f' }
        require(isHash160 || isSha256) {
            "HTLC secret hash must be 20 bytes (40 hex chars, HASH160) or legacy 32 bytes (64 hex chars, SHA-256)."
        }
        require(refundCsvBlocks in 6..65_535) { "CSV refund timelock must be between 6 and 65,535 BTC blocks" }

        val hashBytes = NativeMintlayerCryptoEngine.hexToBytes(cleanHash).byteVector()
        val hashOp: ScriptElt = if (isHash160) OP_HASH160 else OP_SHA256
        val spendPub = PublicKey.parse(NativeMintlayerCryptoEngine.hexToBytes(NativeMintlayerCryptoEngine.stripSingleHexPrefix(spendPubKeyHex)))
        val refundPub = PublicKey.parse(NativeMintlayerCryptoEngine.hexToBytes(NativeMintlayerCryptoEngine.stripSingleHexPrefix(refundPubKeyHex)))
        require(spendPub.isValid()) { "Invalid HTLC spend public key (not a valid secp256k1 point)." }
        require(refundPub.isValid()) { "Invalid HTLC refund public key (not a valid secp256k1 point)." }

        val csvPushElt: ScriptElt = if (refundCsvBlocks in 1..16) {
            Script.fromSimpleValue(refundCsvBlocks.toByte())
        } else {
            OP_PUSHDATA(Script.encodeNumber(refundCsvBlocks.toLong()))
        }

        val scriptElts: List<ScriptElt> = listOf(
            OP_IF,
            hashOp,
            OP_PUSHDATA(hashBytes),
            OP_EQUALVERIFY,
            OP_PUSHDATA(spendPub.value),
            OP_CHECKSIG,
            OP_ELSE,
            csvPushElt,
            OP_CHECKSEQUENCEVERIFY,
            OP_DROP,
            OP_PUSHDATA(refundPub.value),
            OP_CHECKSIG,
            OP_ENDIF
        )

        val scriptBytes = Script.write(scriptElts)
        val p2wshScript = Script.pay2wsh(scriptBytes)
        val address = when (val res = Bitcoin.addressFromPublicKeyScript(MAINNET_HASH, p2wshScript)) {
            is Either.Right -> res.value
            is Either.Left -> throw IllegalStateException("Failed to derive P2WSH HTLC address: ${res.value}")
        }

        return BitcoinHtlcContractSpec(
            p2wshAddress = address,
            witnessScriptHex = scriptBytes.byteVector().toHex(),
            secretHashHex = cleanHash,
            spendPubKeyHex = spendPub.value.toHex(),
            refundPubKeyHex = refundPub.value.toHex(),
            refundCsvBlocks = refundCsvBlocks
        )
    }

    /**
     * Parses a standard Mintlayer-AIO Bitcoin P2WSH HTLC witness script:
     * `OP_IF OP_SHA256 <32-byte hash> OP_EQUALVERIFY <33-byte spendPub> OP_CHECKSIG
     *  OP_ELSE <csvBlocks> OP_CHECKSEQUENCEVERIFY OP_DROP <33-byte refundPub> OP_CHECKSIG OP_ENDIF`
     * returning null if the bytes do not match this exact template.
     */
    fun parseHtlcWitnessScript(witnessScriptHex: String): ParsedBtcHtlcScript? {
        val cleanHex = NativeMintlayerCryptoEngine.stripSingleHexPrefix(witnessScriptHex)
        if (cleanHex.isEmpty() || cleanHex.length % 2 != 0) return null
        val bytes = runCatching { NativeMintlayerCryptoEngine.hexToBytes(cleanHex) }.getOrNull() ?: return null
        // Supports both canonical Mintlayer-compatible OP_HASH160 (20-byte hash, min 99 bytes)
        // and legacy OP_SHA256 (32-byte hash, min 111 bytes).
        if (bytes.size < 99) return null
        if (bytes[0] != 0x63.toByte()) return null // OP_IF
        val hashLen: Int = when {
            bytes[1] == 0xa9.toByte() && bytes[2] == 0x14.toByte() -> 20 // OP_HASH160 + PUSH 20
            bytes[1] == 0xa8.toByte() && bytes[2] == 0x20.toByte() -> 32 // OP_SHA256 + PUSH 32
            else -> return null
        }
        val hashEnd = 3 + hashLen
        val prefixLen = hashEnd + 37 // OP_EQUALVERIFY(1) + PUSH33(1) + pub(33) + OP_CHECKSIG(1) + OP_ELSE(1)
        if (bytes.size < prefixLen + 1 + 38) return null
        if (bytes[hashEnd] != 0x88.toByte() || // OP_EQUALVERIFY
            bytes[hashEnd + 1] != 0x21.toByte() || // PUSH 33
            bytes[hashEnd + 35] != 0xac.toByte() || // OP_CHECKSIG
            bytes[hashEnd + 36] != 0x67.toByte()    // OP_ELSE
        ) {
            return null
        }
        val spendPubStart = hashEnd + 2
        val spendPrefix = bytes[spendPubStart]
        if (spendPrefix != 0x02.toByte() && spendPrefix != 0x03.toByte()) return null

        var pos = prefixLen
        val csvOp = bytes[pos].toInt() and 0xFF
        val csvBlocks: Int
        if (csvOp in 0x51..0x60) {
            csvBlocks = csvOp - 0x50
            pos += 1
        } else if (csvOp in 1..4) {
            if (pos + 1 + csvOp > bytes.size) return null
            val msb = bytes[pos + csvOp].toInt() and 0xFF
            if ((msb and 0x80) != 0) return null // negative CScriptNum invalid for CSV
            if (csvOp == 1) {
                val b0 = bytes[pos + 1].toInt() and 0xFF
                // BIP-62 MINIMALDATA: 0x00 and 1..16 MUST use OP_0 / OP_1..OP_16
                if (b0 == 0x00 || b0 in 1..16) return null
            } else if (msb == 0x00) {
                // Redundant trailing 0x00 is non-minimal unless preceding byte has sign bit set
                if ((bytes[pos + csvOp - 1].toInt() and 0x80) == 0) return null
            }
            var v = 0L
            for (k in 0 until csvOp) {
                v = v or ((bytes[pos + 1 + k].toLong() and 0xFFL) shl (8 * k))
            }
            if (v !in 1L..65_535L) return null
            csvBlocks = v.toInt()
            pos += 1 + csvOp
        } else {
            return null
        }

        if (pos + 38 != bytes.size) return null
        if (bytes[pos] != 0xb2.toByte() || // OP_CHECKSEQUENCEVERIFY
            bytes[pos + 1] != 0x75.toByte() || // OP_DROP
            bytes[pos + 2] != 0x21.toByte() || // PUSH 33
            bytes[pos + 36] != 0xac.toByte() || // OP_CHECKSIG
            bytes[pos + 37] != 0x68.toByte()    // OP_ENDIF
        ) {
            return null
        }
        val refundPrefix = bytes[pos + 3]
        if (refundPrefix != 0x02.toByte() && refundPrefix != 0x03.toByte()) return null

        val spendPubBytes = bytes.copyOfRange(spendPubStart, spendPubStart + 33)
        val refundPubBytes = bytes.copyOfRange(pos + 3, pos + 36)
        val spendPub = runCatching { PublicKey.parse(spendPubBytes) }.getOrNull()?.takeIf { it.isValid() } ?: return null
        val refundPub = runCatching { PublicKey.parse(refundPubBytes) }.getOrNull()?.takeIf { it.isValid() } ?: return null

        val secretHashHex = bytes.copyOfRange(3, hashEnd).byteVector().toHex()
        return ParsedBtcHtlcScript(
            secretHashHex = secretHashHex,
            spendPubKeyHex = spendPub.value.toHex(),
            refundPubKeyHex = refundPub.value.toHex(),
            refundCsvBlocks = csvBlocks
        )
    }

    /**
     * Computes the exact P2WSH `scriptPubKey` hex (`0020<sha256(witnessScript)>`) for [witnessScriptHex].
     */
    fun p2wshScriptPubKeyHex(witnessScriptHex: String): String {
        val cleanHex = NativeMintlayerCryptoEngine.stripSingleHexPrefix(witnessScriptHex)
        require(cleanHex.isNotEmpty() && cleanHex.length % 2 == 0) {
            "Bitcoin P2WSH witness script must be non-empty even-length hex."
        }
        val scriptBytes = NativeMintlayerCryptoEngine.hexToBytes(cleanHex)
        return Script.write(Script.pay2wsh(scriptBytes)).byteVector().toHex()
    }

    /**
     * Computes the Mainnet Bech32 P2WSH (`bc1q...`, 62-char) address corresponding to [witnessScriptHex].
     */
    fun p2wshAddressFromWitnessScript(witnessScriptHex: String): String {
        val cleanHex = NativeMintlayerCryptoEngine.stripSingleHexPrefix(witnessScriptHex)
        require(cleanHex.isNotEmpty() && cleanHex.length % 2 == 0) {
            "Bitcoin P2WSH witness script must be non-empty even-length hex."
        }
        val scriptBytes = NativeMintlayerCryptoEngine.hexToBytes(cleanHex)
        val p2wshScript = Script.pay2wsh(scriptBytes)
        return when (val res = Bitcoin.addressFromPublicKeyScript(MAINNET_HASH, p2wshScript)) {
            is Either.Right -> res.value
            is Either.Left -> throw IllegalArgumentException("Failed to derive P2WSH address from witness script: ${res.value}")
        }
    }

    /**
     * P2-2: Watch-only BIP-84 public-key path discovery via the account `xpub`/`zpub` so searching
     * for the matching HTLC signer key NEVER derives intermediate private keys on the heap.
     */
    internal fun findMatchingBip84PublicKeyPath(
        segwitXpub: DeterministicWallet.ExtendedPublicKey,
        preferredChainType: HdChainType,
        preferredKeyIndex: Int,
        expectedPubKeyHex: String,
        scanLimit: Int = 1_000
    ): Pair<HdChainType, Int>? {
        val targetLower = expectedPubKeyHex.trim().lowercase()
        if (preferredKeyIndex >= 0) {
            val preferredPub = segwitXpub.derivePublicKey("${preferredChainType.pathBranch}/$preferredKeyIndex").publicKey
            if (preferredPub.value.toHex().equals(targetLower, ignoreCase = true)) {
                return preferredChainType to preferredKeyIndex
            }
        }
        for (chain in listOf(HdChainType.EXTERNAL, HdChainType.CHANGE)) {
            for (idx in 0 until scanLimit) {
                if (chain == preferredChainType && idx == preferredKeyIndex) continue
                val candidatePub = segwitXpub.derivePublicKey("${chain.pathBranch}/$idx").publicKey
                if (candidatePub.value.toHex().equals(targetLower, ignoreCase = true)) {
                    return chain to idx
                }
            }
        }
        return null
    }

    internal fun findMatchingBip84PublicKeyPath(
        encodedSegwitZpub: String,
        preferredChainType: HdChainType,
        preferredKeyIndex: Int,
        expectedPubKeyHex: String,
        scanLimit: Int = 1_000
    ): Pair<HdChainType, Int>? {
        val xpub = decodeValidatedMainnetAccountXpub(
            encodedSegwitZpub,
            BitcoinAddressType.NATIVE_SEGWIT_BIP84
        )
        return findMatchingBip84PublicKeyPath(
            segwitXpub = xpub,
            preferredChainType = preferredChainType,
            preferredKeyIndex = preferredKeyIndex,
            expectedPubKeyHex = expectedPubKeyHex,
            scanLimit = scanLimit
        )
    }

    private fun resolveMatchingBip84PrivateKey(
        segwitAcct: DeterministicWallet.ExtendedPrivateKey,
        preferredChainType: HdChainType,
        preferredKeyIndex: Int,
        expectedPubKeyHex: String,
        scanLimit: Int = 1_000
    ): PrivateKey {
        val targetLower = expectedPubKeyHex.trim().lowercase()
        // P2-2: Scan watch-only account xpub first, then derive ONLY the single matched private key.
        val matchedPath = findMatchingBip84PublicKeyPath(
            segwitXpub = segwitAcct.extendedPublicKey,
            preferredChainType = preferredChainType,
            preferredKeyIndex = preferredKeyIndex,
            expectedPubKeyHex = targetLower,
            scanLimit = scanLimit
        ) ?: throw IllegalStateException(
            "None of the first $scanLimit BIP-84 receive/change keys match the HTLC script pubkey (${targetLower.take(12)}…)."
        )
        val matchedPriv = segwitAcct.derivePrivateKey("${matchedPath.first.pathBranch}/${matchedPath.second}").privateKey
        require(matchedPriv.publicKey().value.toHex().equals(targetLower, ignoreCase = true)) {
            "Derived BIP-84 private key does not match expected HTLC public key."
        }
        return matchedPriv
    }

    fun buildAndSignBtcHtlcClaim(
        mnemonic: String,
        passphrase: String?,
        htlcTxid: String,
        htlcVout: Int,
        htlcAmountSats: Long,
        witnessScriptHex: String,
        secretPreimageHex: String,
        signerChainType: HdChainType,
        signerKeyIndex: Int,
        destinationAddress: String,
        feeSats: Long
    ): SignedBitcoinTransactionResult {
        val cleanTxid = NativeMintlayerCryptoEngine.stripSingleHexPrefix(htlcTxid).lowercase()
        val cleanDest = destinationAddress.trim()
        val cleanScriptHex = NativeMintlayerCryptoEngine.stripSingleHexPrefix(witnessScriptHex)
        val cleanPreimageHex = NativeMintlayerCryptoEngine.stripSingleHexPrefix(secretPreimageHex)

        require(cleanTxid.length == 64 && cleanTxid.all { it in '0'..'9' || it in 'a'..'f' }) {
            "Invalid Bitcoin HTLC txid (expected 64 hex chars)."
        }
        require(htlcVout >= 0) { "Invalid Bitcoin HTLC output index ($htlcVout)." }
        require(signerKeyIndex >= 0) { "Invalid Bitcoin HD signer key index ($signerKeyIndex)." }
        require(htlcAmountSats in 1L..MAX_BTC_SATS && feeSats in 1L..MAX_BTC_SATS) {
            "Bitcoin HTLC amount and fee must be positive and within BTC supply bounds."
        }
        require(htlcAmountSats > feeSats) {
            "Bitcoin HTLC amount ($htlcAmountSats sats) must strictly exceed fee ($feeSats sats)."
        }
        require(isValidMainnetAddress(cleanDest)) { "Invalid Bitcoin Mainnet destination address." }
        val outputSats = Math.subtractExact(htlcAmountSats, feeSats)
        require(outputSats >= 546L) { "Net claimed BTC ($outputSats sats) is below dust threshold (546 sats)." }
        require(cleanPreimageHex.length == 64) { "HTLC secret preimage must be 32 bytes (64 hex chars)." }

        val rawPreimage = NativeMintlayerCryptoEngine.hexToBytes(cleanPreimageHex)
        try {
            val preimageBytes = rawPreimage.byteVector32()
            val witnessScriptBytes = NativeMintlayerCryptoEngine.hexToBytes(cleanScriptHex).byteVector()
            // P1-3: Fail closed on malformed/unrecognized witness scripts so we NEVER sign or reveal
            // the 32-byte secret preimage on an unverified script.
            val parsedHtlc = requireNotNull(parseHtlcWitnessScript(cleanScriptHex)) {
                "Malformed or unsupported Bitcoin P2WSH HTLC witness script; refusing to sign or reveal secret preimage."
            }
            val hashMatches = MintlayerHtlcSwapEngine.preimageMatchesSecretHash(rawPreimage, parsedHtlc.secretHashHex)
            require(hashMatches) {
                "Secret preimage hash does not match the HTLC witness script hash lock."
            }

            val seed = bip39MnemonicToSeed(mnemonic, passphrase)
            try {
                val master = DeterministicWallet.generate(seed)
                val segwitAcct = master.derivePrivateKey(BitcoinAddressType.NATIVE_SEGWIT_BIP84.accountPath)
                val priv = resolveMatchingBip84PrivateKey(
                    segwitAcct = segwitAcct,
                    preferredChainType = signerChainType,
                    preferredKeyIndex = signerKeyIndex,
                    expectedPubKeyHex = parsedHtlc.spendPubKeyHex
                )

                val txIn = TxIn(
                    outPoint = OutPoint(TxId(cleanTxid), htlcVout.toLong()),
                    signatureScript = ByteVector.empty,
                    sequence = RBF_SEQUENCE
                )
                val txOut = TxOut(Satoshi(outputSats), addressToScriptPubKeyBytes(cleanDest))
                var tx = Transaction(version = 2L, txIn = listOf(txIn), txOut = listOf(txOut), lockTime = 0L)

                val sig = tx.signInput(
                    inputIndex = 0,
                    previousOutputScript = witnessScriptBytes,
                    sighashType = SigHash.SIGHASH_ALL,
                    amount = Satoshi(htlcAmountSats),
                    signatureVersion = SigVersion.SIGVERSION_WITNESS_V0,
                    privateKey = priv
                )
                val witness = ScriptWitness(
                    listOf(
                        sig.byteVector(),
                        preimageBytes,
                        ByteVector(byteArrayOf(0x01)), // selects OP_IF (Claim branch)
                        witnessScriptBytes
                    )
                )
                tx = tx.updateWitness(0, witness)
                val rawBytes = Transaction.write(tx)
                return SignedBitcoinTransactionResult(
                    txid = tx.txid.toString(),
                    rawTxHex = rawBytes.byteVector().toHex(),
                    vsizeBytes = ((tx.weight().toLong() + 3L) / 4L).coerceAtLeast(1L),
                    feeSats = feeSats
                )
            } finally {
                seed.fill(0)
            }
        } finally {
            rawPreimage.fill(0)
        }
    }

    fun buildAndSignBtcHtlcRefund(
        mnemonic: String,
        passphrase: String?,
        htlcTxid: String,
        htlcVout: Int,
        htlcAmountSats: Long,
        witnessScriptHex: String,
        refundCsvBlocks: Int,
        signerChainType: HdChainType,
        signerKeyIndex: Int,
        destinationAddress: String,
        feeSats: Long
    ): SignedBitcoinTransactionResult {
        val cleanTxid = NativeMintlayerCryptoEngine.stripSingleHexPrefix(htlcTxid).lowercase()
        val cleanDest = destinationAddress.trim()
        val cleanScriptHex = NativeMintlayerCryptoEngine.stripSingleHexPrefix(witnessScriptHex)

        require(cleanTxid.length == 64 && cleanTxid.all { it in '0'..'9' || it in 'a'..'f' }) {
            "Invalid Bitcoin HTLC txid (expected 64 hex chars)."
        }
        require(htlcVout >= 0) { "Invalid Bitcoin HTLC output index ($htlcVout)." }
        require(signerKeyIndex >= 0) { "Invalid Bitcoin HD signer key index ($signerKeyIndex)." }
        require(htlcAmountSats in 1L..MAX_BTC_SATS && feeSats in 1L..MAX_BTC_SATS) {
            "Bitcoin HTLC amount and fee must be positive and within BTC supply bounds."
        }
        require(htlcAmountSats > feeSats) {
            "Bitcoin HTLC amount ($htlcAmountSats sats) must strictly exceed fee ($feeSats sats)."
        }
        require(refundCsvBlocks in 1..65_535) {
            "CSV refund timelock must be between 1 and 65,535 BTC blocks (got $refundCsvBlocks)."
        }
        require(isValidMainnetAddress(cleanDest)) { "Invalid Bitcoin Mainnet destination address." }
        val outputSats = Math.subtractExact(htlcAmountSats, feeSats)
        require(outputSats >= 546L) { "Net refunded BTC ($outputSats sats) is below dust threshold (546 sats)." }

        val witnessScriptBytes = NativeMintlayerCryptoEngine.hexToBytes(cleanScriptHex).byteVector()
        // P1-3: Fail closed on malformed/unrecognized witness scripts before signing a refund.
        val parsedHtlc = requireNotNull(parseHtlcWitnessScript(cleanScriptHex)) {
            "Malformed or unsupported Bitcoin P2WSH HTLC witness script; refusing to sign refund."
        }
        require(refundCsvBlocks >= parsedHtlc.refundCsvBlocks) {
            "Refund nSequence ($refundCsvBlocks blocks) is smaller than the HTLC script CSV timelock (${parsedHtlc.refundCsvBlocks} blocks)."
        }

        val seed = bip39MnemonicToSeed(mnemonic, passphrase)
        try {
            val master = DeterministicWallet.generate(seed)
            val segwitAcct = master.derivePrivateKey(BitcoinAddressType.NATIVE_SEGWIT_BIP84.accountPath)
            val priv = resolveMatchingBip84PrivateKey(
                segwitAcct = segwitAcct,
                preferredChainType = signerChainType,
                preferredKeyIndex = signerKeyIndex,
                expectedPubKeyHex = parsedHtlc.refundPubKeyHex
            )

            val txIn = TxIn(
                outPoint = OutPoint(TxId(cleanTxid), htlcVout.toLong()),
                signatureScript = ByteVector.empty,
                sequence = refundCsvBlocks.toLong()
            )
            val txOut = TxOut(Satoshi(outputSats), addressToScriptPubKeyBytes(cleanDest))
            var tx = Transaction(version = 2L, txIn = listOf(txIn), txOut = listOf(txOut), lockTime = 0L)

            val sig = tx.signInput(
                inputIndex = 0,
                previousOutputScript = witnessScriptBytes,
                sighashType = SigHash.SIGHASH_ALL,
                amount = Satoshi(htlcAmountSats),
                signatureVersion = SigVersion.SIGVERSION_WITNESS_V0,
                privateKey = priv
            )
            val witness = ScriptWitness(
                listOf(
                    sig.byteVector(),
                    ByteVector.empty, // selects OP_ELSE (CSV Refund branch)
                    witnessScriptBytes
                )
            )
            tx = tx.updateWitness(0, witness)
            val rawBytes = Transaction.write(tx)
            return SignedBitcoinTransactionResult(
                txid = tx.txid.toString(),
                rawTxHex = rawBytes.byteVector().toHex(),
                vsizeBytes = ((tx.weight().toLong() + 3L) / 4L).coerceAtLeast(1L),
                feeSats = feeSats
            )
        } finally {
            seed.fill(0)
        }
    }
}

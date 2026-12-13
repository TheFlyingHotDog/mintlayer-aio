package com.example.wallet

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import java.security.SecureRandom
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

enum class HtlcSwapChainLeg {
    MINTLAYER,
    BITCOIN
}

enum class HtlcSwapLifecycleStatus(val label: String, val isTerminal: Boolean) {
    PREPARED_PRE_BROADCAST("Prepared (Pre-Broadcast)", false),
    BROADCAST_MEMPOOL("Funded (Mempool)", false),
    FUNDED_CONFIRMED("Funded (Confirmed)", false),
    CLAIM_BROADCAST_MEMPOOL("Claim Broadcast (Mempool)", false),
    REFUND_BROADCAST_MEMPOOL("Refund Broadcast (Mempool)", false),
    CLAIMED_CONFIRMED("Claimed (Confirmed)", true),
    REFUNDED_CONFIRMED("Refunded (Confirmed)", true),
    BROADCAST_FAILED("Broadcast Failed (Retained)", false)
}

/**
 * Durable encrypted recovery record for a Mintlayer or Bitcoin P2WSH HTLC atomic swap leg.
 * Persisted synchronously BEFORE broadcast so backgrounding, sheet dismissal, network timeouts,
 * or process death can never lose a generated 32-byte secret preimage or Bitcoin witnessScriptHex.
 */
data class PersistedHtlcSwapRecord(
    val swapId: String,
    val chainLeg: HtlcSwapChainLeg,
    val role: HtlcSwapRole,
    val status: HtlcSwapLifecycleStatus = HtlcSwapLifecycleStatus.PREPARED_PRE_BROADCAST,
    val secretPreimageHex: String = "",
    val secretHashHex: String,
    val assetSymbol: String = "ML",
    val amountDisplay: String = "",
    val amountBaseUnits: String = "0",
    val spendAddress: String = "",
    val refundAddress: String = "",
    val mlRefundTimelockBlocks: Long = 0L,
    val p2wshAddress: String = "",
    val witnessScriptHex: String = "",
    val spendPubKeyHex: String = "",
    val refundPubKeyHex: String = "",
    val refundCsvBlocks: Int = 0,
    val fundingTxId: String = "",
    val fundingVout: Int = 0,
    val settlementTxId: String = "",
    val accountId: String = "",
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis()
) {
    val fundingOutpoint: String
        get() = if (fundingTxId.isNotBlank()) "$fundingTxId:$fundingVout" else ""

    override fun toString(): String =
        "PersistedHtlcSwapRecord(swapId=$swapId, chainLeg=$chainLeg, role=$role, status=$status, " +
            "secretHashHex=$secretHashHex, secretPreimageHex=<REDACTED>, p2wshAddress=$p2wshAddress, " +
            "fundingOutpoint=$fundingOutpoint)"
}

/**
 * Android Keystore (AES-256-GCM) encrypted durable store for active and historical BTC <-> ML
 * HTLC atomic swap secrets (`secretPreimageHex`) and Bitcoin P2WSH refund scripts (`witnessScriptHex`).
 *
 * Security & crash-safety guarantees:
 *  - Uses hardware-backed AndroidKeyStore AES-256-GCM with randomized IVs and domain-separated AAD.
 *  - Software AES fallback is restricted strictly to Robolectric host-JVM tests or an explicitly
 *    injected [testSecretKey] for unit tests; production Android devices fail closed if Keystore is unavailable.
 *  - Uses synchronous `SharedPreferences.Editor.commit()` so records hit disk BEFORE any tx broadcast.
 *  - Never auto-deletes active (non-terminal) swap records until confirmed CLAIMED or REFUNDED.
 */
class HtlcSwapPersistenceStore(
    context: Context,
    private val keyStoreAlias: String = DEFAULT_KEYSTORE_ALIAS,
    private val prefsName: String = PREFS_NAME,
    private val testSecretKey: SecretKey? = null
) {
    private val prefs = context.applicationContext.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
    private val storeLock = Any()

    fun hasEncryptedData(): Boolean = synchronized(storeLock) {
        prefs.contains(KEY_BLOB_IV) || prefs.contains(KEY_BLOB_CT)
    }

    fun listAllResult(): Result<List<PersistedHtlcSwapRecord>> = synchronized(storeLock) {
        runCatching { loadRecordsUnlockedStrict().sortedByDescending { it.updatedAtMs } }
    }

    fun listActiveResult(): Result<List<PersistedHtlcSwapRecord>> = synchronized(storeLock) {
        runCatching {
            loadRecordsUnlockedStrict()
                .filter { !it.status.isTerminal }
                .sortedByDescending { it.updatedAtMs }
        }
    }

    fun listAll(): List<PersistedHtlcSwapRecord> = listAllResult().getOrDefault(emptyList())

    fun listActive(): List<PersistedHtlcSwapRecord> = listActiveResult().getOrDefault(emptyList())

    fun getById(swapId: String): PersistedHtlcSwapRecord? = synchronized(storeLock) {
        val cleanId = swapId.trim()
        if (cleanId.isEmpty()) return null
        runCatching { loadRecordsUnlockedStrict().firstOrNull { it.swapId == cleanId } }.getOrNull()
    }

    fun findBySecretHash(secretHashHex: String): List<PersistedHtlcSwapRecord> = synchronized(storeLock) {
        val cleanHash = secretHashHex.trim().removePrefix("0x").removePrefix("0X").lowercase(Locale.US)
        if (cleanHash.isEmpty()) return emptyList()
        runCatching {
            loadRecordsUnlockedStrict()
                .filter { it.secretHashHex.equals(cleanHash, ignoreCase = true) }
                .sortedByDescending { it.updatedAtMs }
        }.getOrDefault(emptyList())
    }

    /**
     * Synchronously encrypts and commits [record] to durable storage BEFORE transaction broadcast.
     * Preserves any existing `secretPreimageHex` or `witnessScriptHex` if an update omits them.
     */
    fun upsertBeforeBroadcast(record: PersistedHtlcSwapRecord): Result<PersistedHtlcSwapRecord> = synchronized(storeLock) {
        runCatching {
            val cleanId = record.swapId.trim()
            require(cleanId.isNotEmpty()) { "HTLC swapId cannot be blank." }
            val cleanHash = record.secretHashHex.trim().removePrefix("0x").removePrefix("0X").lowercase(Locale.US)
            require(MintlayerHtlcSwapEngine.isValidAnyChainSecretHashHex(cleanHash)) {
                "HTLC secretHashHex must be a 40-hex HASH160 or legacy 64-hex SHA-256 digest."
            }
            val now = System.currentTimeMillis()
            val current = loadRecordsUnlockedStrict().toMutableList()
            val existingIdx = current.indexOfFirst { it.swapId == cleanId }
            val existing = if (existingIdx >= 0) current[existingIdx] else null

            val merged = record.copy(
                swapId = cleanId,
                secretHashHex = cleanHash,
                secretPreimageHex = record.secretPreimageHex.trim().removePrefix("0x").removePrefix("0X").lowercase(Locale.US)
                    .ifBlank { existing?.secretPreimageHex.orEmpty() },
                witnessScriptHex = record.witnessScriptHex.trim().removePrefix("0x").removePrefix("0X").lowercase(Locale.US)
                    .ifBlank { existing?.witnessScriptHex.orEmpty() },
                p2wshAddress = record.p2wshAddress.trim().ifBlank { existing?.p2wshAddress.orEmpty() },
                spendPubKeyHex = record.spendPubKeyHex.trim().lowercase(Locale.US).ifBlank { existing?.spendPubKeyHex.orEmpty() },
                refundPubKeyHex = record.refundPubKeyHex.trim().lowercase(Locale.US).ifBlank { existing?.refundPubKeyHex.orEmpty() },
                fundingTxId = record.fundingTxId.trim().lowercase(Locale.US).ifBlank { existing?.fundingTxId.orEmpty() },
                settlementTxId = record.settlementTxId.trim().lowercase(Locale.US).ifBlank { existing?.settlementTxId.orEmpty() },
                createdAtMs = existing?.createdAtMs ?: record.createdAtMs,
                updatedAtMs = now
            )
            if (existingIdx >= 0) {
                current[existingIdx] = merged
            } else {
                current.add(0, merged)
            }
            saveRecordsUnlocked(trimPreservingActive(current))
            merged
        }
    }

    fun markBroadcasted(
        swapId: String,
        fundingTxId: String,
        fundingVout: Int = 0
    ): Result<PersistedHtlcSwapRecord?> = updateStatus(
        swapId = swapId,
        status = HtlcSwapLifecycleStatus.BROADCAST_MEMPOOL,
        fundingTxId = fundingTxId,
        fundingVout = fundingVout
    )

    fun markBroadcastFailed(swapId: String): Result<PersistedHtlcSwapRecord?> = updateStatus(
        swapId = swapId,
        status = HtlcSwapLifecycleStatus.BROADCAST_FAILED
    )

    fun markSettlementBroadcasted(
        swapId: String,
        isClaim: Boolean,
        settlementTxId: String
    ): Result<PersistedHtlcSwapRecord?> = updateStatus(
        swapId = swapId,
        status = if (isClaim) {
            HtlcSwapLifecycleStatus.CLAIM_BROADCAST_MEMPOOL
        } else {
            HtlcSwapLifecycleStatus.REFUND_BROADCAST_MEMPOOL
        },
        settlementTxId = settlementTxId
    )

    fun updateStatus(
        swapId: String,
        status: HtlcSwapLifecycleStatus,
        fundingTxId: String? = null,
        fundingVout: Int? = null,
        settlementTxId: String? = null
    ): Result<PersistedHtlcSwapRecord?> = synchronized(storeLock) {
        runCatching {
            val cleanId = swapId.trim()
            if (cleanId.isEmpty()) return@runCatching null
            val current = loadRecordsUnlockedStrict().toMutableList()
            val idx = current.indexOfFirst { it.swapId == cleanId }
            if (idx < 0) return@runCatching null
            val existing = current[idx]
            val updated = existing.copy(
                status = status,
                fundingTxId = fundingTxId?.trim()?.lowercase(Locale.US)?.takeIf { it.isNotEmpty() } ?: existing.fundingTxId,
                fundingVout = fundingVout ?: existing.fundingVout,
                settlementTxId = settlementTxId?.trim()?.lowercase(Locale.US)?.takeIf { it.isNotEmpty() } ?: existing.settlementTxId,
                updatedAtMs = System.currentTimeMillis()
            )
            current[idx] = updated
            saveRecordsUnlocked(current)
            updated
        }
    }

    /**
     * Fail-closed variant of [reconcileWithConfirmedTxs] returning [Result.failure] if stored
     * ciphertext cannot be decrypted, without overwriting encrypted disk state.
     */
    fun reconcileWithConfirmedTxsResult(confirmedTxIds: Set<String>): Result<List<PersistedHtlcSwapRecord>> = synchronized(storeLock) {
        runCatching {
            val current = loadRecordsUnlockedStrict().toMutableList()
            if (confirmedTxIds.isEmpty()) return@runCatching current.sortedByDescending { it.updatedAtMs }
            val lowerConfirmed = confirmedTxIds.mapTo(HashSet(confirmedTxIds.size)) { it.trim().lowercase(Locale.US) }
            var changed = false
            val now = System.currentTimeMillis()
            for (i in current.indices) {
                val rec = current[i]
                val newStatus = when {
                    rec.settlementTxId.isNotBlank() && rec.settlementTxId.lowercase(Locale.US) in lowerConfirmed -> {
                        when (rec.status) {
                            HtlcSwapLifecycleStatus.CLAIM_BROADCAST_MEMPOOL,
                            HtlcSwapLifecycleStatus.CLAIMED_CONFIRMED -> HtlcSwapLifecycleStatus.CLAIMED_CONFIRMED
                            HtlcSwapLifecycleStatus.REFUND_BROADCAST_MEMPOOL,
                            HtlcSwapLifecycleStatus.REFUNDED_CONFIRMED -> HtlcSwapLifecycleStatus.REFUNDED_CONFIRMED
                            else -> rec.status
                        }
                    }
                    rec.fundingTxId.isNotBlank() &&
                        rec.fundingTxId.lowercase(Locale.US) in lowerConfirmed &&
                        (rec.status == HtlcSwapLifecycleStatus.PREPARED_PRE_BROADCAST ||
                            rec.status == HtlcSwapLifecycleStatus.BROADCAST_MEMPOOL ||
                            rec.status == HtlcSwapLifecycleStatus.BROADCAST_FAILED) -> {
                        HtlcSwapLifecycleStatus.FUNDED_CONFIRMED
                    }
                    else -> rec.status
                }
                if (newStatus != rec.status) {
                    current[i] = rec.copy(status = newStatus, updatedAtMs = now)
                    changed = true
                }
            }
            if (changed) {
                saveRecordsUnlocked(current)
            }
            current.sortedByDescending { it.updatedAtMs }
        }
    }

    /**
     * Advances persisted HTLC lifecycle statuses when matching funding or settlement txids are
     * observed as CONFIRMED on-chain. Never deletes records or overwrites unreadable ciphertext.
     */
    fun reconcileWithConfirmedTxs(confirmedTxIds: Set<String>): List<PersistedHtlcSwapRecord> =
        reconcileWithConfirmedTxsResult(confirmedTxIds).getOrDefault(emptyList())

    /**
     * Removes a record ONLY if it has reached a confirmed terminal state ([CLAIMED_CONFIRMED] or
     * [REFUNDED_CONFIRMED]), preventing accidental deletion of active swap secrets/witness scripts.
     */
    fun removeIfConfirmedTerminal(swapId: String): Boolean = synchronized(storeLock) {
        val cleanId = swapId.trim()
        val current = runCatching { loadRecordsUnlockedStrict().toMutableList() }.getOrNull() ?: return false
        val existing = current.firstOrNull { it.swapId == cleanId } ?: return false
        if (!existing.status.isTerminal) return false
        current.removeAll { it.swapId == cleanId }
        runCatching { saveRecordsUnlocked(current) }.isSuccess
    }

    fun clearAll() = synchronized(storeLock) {
        prefs.edit()
            .remove(KEY_BLOB_IV)
            .remove(KEY_BLOB_CT)
            .remove(KEY_TEST_FALLBACK_AES)
            .commit()
        if (testSecretKey == null) {
            runCatching {
                val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
                if (ks.containsAlias(keyStoreAlias)) {
                    ks.deleteEntry(keyStoreAlias)
                }
            }
        }
    }

    private fun trimPreservingActive(records: List<PersistedHtlcSwapRecord>): List<PersistedHtlcSwapRecord> {
        val active = records.filter { !it.status.isTerminal }.sortedByDescending { it.updatedAtMs }
        val terminal = records.filter { it.status.isTerminal }.sortedByDescending { it.updatedAtMs }
        val remainingSlots = (MAX_RECORDS - active.size).coerceAtLeast(0)
        return active + terminal.take(remainingSlots)
    }

    /**
     * Fail-closed decryption of persisted HTLC records: returns [emptyList] ONLY when no encrypted
     * blob has ever been stored. If stored ciphertext exists and decryption or JSON parsing fails,
     * throws [SecurityException] so callers NEVER overwrite existing HTLC secrets/witness scripts.
     */
    private fun loadRecordsUnlockedStrict(): List<PersistedHtlcSwapRecord> {
        val hasIv = prefs.contains(KEY_BLOB_IV)
        val hasCt = prefs.contains(KEY_BLOB_CT)
        if (!hasIv && !hasCt) return emptyList()

        val ivB64 = prefs.getString(KEY_BLOB_IV, null)?.takeIf { it.isNotBlank() }
        val ctB64 = prefs.getString(KEY_BLOB_CT, null)?.takeIf { it.isNotBlank() }
        if (ivB64 == null || ctB64 == null) {
            throw SecurityException(
                "Encrypted HTLC swap store is incomplete; refusing to overwrite existing records."
            )
        }

        val plain = try {
            decrypt(
                Base64.decode(ivB64, Base64.NO_WRAP),
                Base64.decode(ctB64, Base64.NO_WRAP),
                buildAad()
            )
        } catch (se: SecurityException) {
            throw se
        } catch (err: Exception) {
            throw SecurityException(
                "Unable to decrypt persisted HTLC swap records; preserving stored ciphertext untouched.",
                err
            )
        }

        return try {
            val json = String(plain, Charsets.UTF_8)
            parseJsonArray(json)
        } catch (err: Exception) {
            throw SecurityException(
                "Unable to parse decrypted HTLC swap records; preserving stored ciphertext untouched.",
                err
            )
        } finally {
            plain.fill(0)
        }
    }

    private fun saveRecordsUnlocked(records: List<PersistedHtlcSwapRecord>) {
        val arr = JSONArray()
        records.forEach { rec ->
            arr.put(
                JSONObject().apply {
                    put("swapId", rec.swapId)
                    put("chainLeg", rec.chainLeg.name)
                    put("role", rec.role.name)
                    put("status", rec.status.name)
                    put("secretPreimageHex", rec.secretPreimageHex)
                    put("secretHashHex", rec.secretHashHex)
                    put("assetSymbol", rec.assetSymbol)
                    put("amountDisplay", rec.amountDisplay)
                    put("amountBaseUnits", rec.amountBaseUnits)
                    put("spendAddress", rec.spendAddress)
                    put("refundAddress", rec.refundAddress)
                    put("mlRefundTimelockBlocks", rec.mlRefundTimelockBlocks)
                    put("p2wshAddress", rec.p2wshAddress)
                    put("witnessScriptHex", rec.witnessScriptHex)
                    put("spendPubKeyHex", rec.spendPubKeyHex)
                    put("refundPubKeyHex", rec.refundPubKeyHex)
                    put("refundCsvBlocks", rec.refundCsvBlocks)
                    put("fundingTxId", rec.fundingTxId)
                    put("fundingVout", rec.fundingVout)
                    put("settlementTxId", rec.settlementTxId)
                    put("accountId", rec.accountId)
                    put("createdAtMs", rec.createdAtMs)
                    put("updatedAtMs", rec.updatedAtMs)
                }
            )
        }
        val plainBytes = arr.toString().toByteArray(Charsets.UTF_8)
        val aad = buildAad()
        val (iv, ct) = try {
            encrypt(plainBytes, aad)
        } finally {
            plainBytes.fill(0)
            aad.fill(0)
        }
        val committed = prefs.edit()
            .putString(KEY_BLOB_IV, Base64.encodeToString(iv, Base64.NO_WRAP))
            .putString(KEY_BLOB_CT, Base64.encodeToString(ct, Base64.NO_WRAP))
            .commit()
        check(committed) { "Failed to commit encrypted HTLC swap record to durable storage." }
    }

    private fun parseJsonArray(rawJson: String): List<PersistedHtlcSwapRecord> {
        val arr = JSONArray(rawJson)
        val out = ArrayList<PersistedHtlcSwapRecord>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val swapId = o.optString("swapId", "").trim()
            val secretHash = o.optString("secretHashHex", "").trim()
            if (swapId.isEmpty() || secretHash.isEmpty()) continue
            val chainLeg = runCatching { HtlcSwapChainLeg.valueOf(o.optString("chainLeg", "MINTLAYER")) }
                .getOrDefault(HtlcSwapChainLeg.MINTLAYER)
            val role = runCatching { HtlcSwapRole.valueOf(o.optString("role", "RESPONDER")) }
                .getOrDefault(HtlcSwapRole.RESPONDER)
            val status = runCatching {
                HtlcSwapLifecycleStatus.valueOf(o.optString("status", "PREPARED_PRE_BROADCAST"))
            }.getOrDefault(HtlcSwapLifecycleStatus.PREPARED_PRE_BROADCAST)

            out.add(
                PersistedHtlcSwapRecord(
                    swapId = swapId,
                    chainLeg = chainLeg,
                    role = role,
                    status = status,
                    secretPreimageHex = o.optString("secretPreimageHex", ""),
                    secretHashHex = secretHash,
                    assetSymbol = o.optString("assetSymbol", if (chainLeg == HtlcSwapChainLeg.BITCOIN) "BTC" else "ML"),
                    amountDisplay = o.optString("amountDisplay", ""),
                    amountBaseUnits = o.optString("amountBaseUnits", "0"),
                    spendAddress = o.optString("spendAddress", ""),
                    refundAddress = o.optString("refundAddress", ""),
                    mlRefundTimelockBlocks = o.optLong("mlRefundTimelockBlocks", 0L),
                    p2wshAddress = o.optString("p2wshAddress", ""),
                    witnessScriptHex = o.optString("witnessScriptHex", ""),
                    spendPubKeyHex = o.optString("spendPubKeyHex", ""),
                    refundPubKeyHex = o.optString("refundPubKeyHex", ""),
                    refundCsvBlocks = o.optInt("refundCsvBlocks", 0),
                    fundingTxId = o.optString("fundingTxId", ""),
                    fundingVout = o.optInt("fundingVout", 0),
                    settlementTxId = o.optString("settlementTxId", ""),
                    accountId = o.optString("accountId", ""),
                    createdAtMs = o.optLong("createdAtMs", 0L),
                    updatedAtMs = o.optLong("updatedAtMs", 0L)
                )
            )
        }
        return out
    }

    private fun buildAad(): ByteArray = "htlc_swap_store_v1:$prefsName".toByteArray(Charsets.UTF_8)

    private fun generateKeystoreAesKey(
        preferStrongBox: Boolean,
        requireUnlockedDevice: Boolean = true
    ): SecretKey {
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val builder = KeyGenParameterSpec.Builder(
            keyStoreAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            if (requireUnlockedDevice) {
                builder.setUnlockedDeviceRequired(true)
            }
            if (preferStrongBox) {
                builder.setIsStrongBoxBacked(true)
            }
        }
        gen.init(builder.build())
        return gen.generateKey()
    }

    private fun getOrCreateKey(): SecretKey {
        testSecretKey?.let { return it }
        val ksResult = runCatching {
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val existing = ks.getKey(keyStoreAlias, null) as? SecretKey
            if (existing != null) return existing
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                runCatching { generateKeystoreAesKey(preferStrongBox = true, requireUnlockedDevice = true) }
                    .recoverCatching { generateKeystoreAesKey(preferStrongBox = false, requireUnlockedDevice = true) }
                    .getOrElse { generateKeystoreAesKey(preferStrongBox = false, requireUnlockedDevice = false) }
            } else {
                generateKeystoreAesKey(preferStrongBox = false, requireUnlockedDevice = false)
            }
        }
        ksResult.getOrNull()?.let { key ->
            if (prefs.contains(KEY_TEST_FALLBACK_AES)) {
                prefs.edit().remove(KEY_TEST_FALLBACK_AES).apply()
            }
            return key
        }

        if (!Build.FINGERPRINT.equals("robolectric", ignoreCase = true)) {
            throw SecurityException(
                "Hardware-backed Android Keystore is unavailable; refusing to persist HTLC swap secrets unencrypted.",
                ksResult.exceptionOrNull()
            )
        }
        val fallbackB64 = prefs.getString(KEY_TEST_FALLBACK_AES, null)
        val raw = if (fallbackB64 != null) {
            Base64.decode(fallbackB64, Base64.NO_WRAP)
        } else {
            ByteArray(32).also {
                SecureRandom().nextBytes(it)
                prefs.edit().putString(KEY_TEST_FALLBACK_AES, Base64.encodeToString(it, Base64.NO_WRAP)).commit()
            }
        }
        return try {
            SecretKeySpec(raw, "AES")
        } finally {
            raw.fill(0)
        }
    }

    private fun getExistingKeyOrNull(): SecretKey? {
        testSecretKey?.let { return it }
        val ksKey = runCatching {
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            ks.getKey(keyStoreAlias, null) as? SecretKey
        }.getOrNull()
        if (ksKey != null) return ksKey

        if (!Build.FINGERPRINT.equals("robolectric", ignoreCase = true)) {
            return null
        }
        val fallbackB64 = prefs.getString(KEY_TEST_FALLBACK_AES, null) ?: return null
        val raw = Base64.decode(fallbackB64, Base64.NO_WRAP)
        return try {
            SecretKeySpec(raw, "AES")
        } finally {
            raw.fill(0)
        }
    }

    private fun encrypt(plaintext: ByteArray, aad: ByteArray): Pair<ByteArray, ByteArray> {
        val cipher = Cipher.getInstance(AES_GCM)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        cipher.updateAAD(aad)
        return cipher.iv to cipher.doFinal(plaintext)
    }

    private fun decrypt(iv: ByteArray, ct: ByteArray, aad: ByteArray): ByteArray {
        val key = getExistingKeyOrNull()
            ?: throw SecurityException("HTLC Keystore key not found; refusing to regenerate during decrypt.")
        val cipher = Cipher.getInstance(AES_GCM)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
        cipher.updateAAD(aad)
        return cipher.doFinal(ct)
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val DEFAULT_KEYSTORE_ALIAS = "ml_htlc_swap_store_v1"
        const val PREFS_NAME = "ml_htlc_swap_persistence_v1"
        private const val AES_GCM = "AES/GCM/NoPadding"
        private const val KEY_BLOB_IV = "htlc_blob_iv"
        private const val KEY_BLOB_CT = "htlc_blob_ct"
        private const val KEY_TEST_FALLBACK_AES = "test_fallback_aes"
        private const val MAX_RECORDS = 150

        fun buildSwapId(chainLeg: HtlcSwapChainLeg, secretHashHex: String, fundingTxId: String = ""): String {
            val cleanHash = secretHashHex.trim().removePrefix("0x").lowercase(Locale.US).take(16)
            val cleanTx = fundingTxId.trim().lowercase(Locale.US).take(12)
            return if (cleanTx.isNotEmpty()) {
                "${chainLeg.name.lowercase(Locale.US)}_${cleanHash}_$cleanTx"
            } else {
                "${chainLeg.name.lowercase(Locale.US)}_${cleanHash}_${System.currentTimeMillis()}"
            }
        }
    }
}

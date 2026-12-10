package com.example.wallet

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Android Keystore (AES-256-GCM) encrypted durable store for [TrackedBridgeTransfer] records so
 * in-flight Mintlayer <-> EVM bridge requests (`bridge_request_uuid`, exact amounts, source/dest
 * txids, and signed deposit intents) survive process restarts and allow recovery/status polling.
 */
class BridgeTransferPersistenceStore(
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

    fun listAllResult(): Result<List<TrackedBridgeTransfer>> = synchronized(storeLock) {
        runCatching { loadUnlockedStrict().sortedByDescending { it.updatedAtMs } }
    }

    fun listAll(): List<TrackedBridgeTransfer> = listAllResult().getOrDefault(emptyList())

    fun getByUuid(requestUuid: String): TrackedBridgeTransfer? = synchronized(storeLock) {
        val clean = requestUuid.trim()
        if (clean.isEmpty()) return null
        runCatching { loadUnlockedStrict().firstOrNull { it.requestUuid == clean } }.getOrNull()
    }

    fun upsert(transfer: TrackedBridgeTransfer): Result<List<TrackedBridgeTransfer>> = synchronized(storeLock) {
        runCatching {
            val cleanUuid = transfer.requestUuid.trim()
            require(cleanUuid.isNotEmpty()) { "Bridge requestUuid cannot be blank." }
            val current = loadUnlockedStrict().toMutableList()
            val idx = current.indexOfFirst { it.requestUuid == cleanUuid }
            val existing = if (idx >= 0) current[idx] else null
            val merged = transfer.copy(
                requestUuid = cleanUuid,
                sourceTxId = transfer.sourceTxId.ifBlank { existing?.sourceTxId.orEmpty() },
                destinationTxId = transfer.destinationTxId.ifBlank { existing?.destinationTxId.orEmpty() },
                signedIntentHex = transfer.signedIntentHex.ifBlank { existing?.signedIntentHex.orEmpty() },
                depositAddress = transfer.depositAddress.ifBlank { existing?.depositAddress.orEmpty() },
                updatedAtMs = System.currentTimeMillis()
            )
            if (idx >= 0) {
                current[idx] = merged
            } else {
                current.add(0, merged)
            }
            val trimmed = trimPreservingInFlight(current)
            saveUnlocked(trimmed)
            trimmed.sortedByDescending { it.updatedAtMs }
        }
    }

    fun updateFromStatus(updated: TrackedBridgeTransfer): Result<List<TrackedBridgeTransfer>> = synchronized(storeLock) {
        runCatching {
            val cleanUuid = updated.requestUuid.trim()
            val current = loadUnlockedStrict().toMutableList()
            val idx = current.indexOfFirst { it.requestUuid == cleanUuid }
            if (idx >= 0) {
                val existing = current[idx]
                val nextAfterFees = if (updated.amountAfterFeesBigDecimal > BigDecimal.ZERO) {
                    updated.amountAfterFeesBigDecimal
                } else {
                    existing.amountAfterFeesBigDecimal
                }
                current[idx] = existing.copy(
                    stage = updated.stage,
                    rawApiState = updated.rawApiState.ifBlank { existing.rawApiState },
                    amountAfterFeesDecimal = nextAfterFees.toDouble(),
                    amountAfterFeesBigDecimal = nextAfterFees,
                    sourceTxId = updated.sourceTxId.ifBlank { existing.sourceTxId },
                    destinationTxId = updated.destinationTxId.ifBlank { existing.destinationTxId },
                    depositAddress = updated.depositAddress.ifBlank { existing.depositAddress },
                    updatedAtMs = System.currentTimeMillis()
                )
            } else if (cleanUuid.isNotEmpty()) {
                current.add(0, updated.copy(requestUuid = cleanUuid, updatedAtMs = System.currentTimeMillis()))
            }
            val trimmed = trimPreservingInFlight(current)
            saveUnlocked(trimmed)
            trimmed.sortedByDescending { it.updatedAtMs }
        }
    }

    fun updateFromLiveEvent(event: BridgeLiveEvent): Result<List<TrackedBridgeTransfer>> = synchronized(storeLock) {
        runCatching {
            val cleanUuid = event.uuid.trim()
            val current = loadUnlockedStrict().toMutableList()
            val idx = current.indexOfFirst { it.requestUuid == cleanUuid }
            if (idx < 0) return@runCatching current.sortedByDescending { it.updatedAtMs }
            val existing = current[idx]
            val isWithdrawalEvent = event.eventType.contains("Withdraw", ignoreCase = true)
            val isDepositEvent = event.eventType.contains("Deposit", ignoreCase = true)
            current[idx] = existing.copy(
                stage = event.stage,
                rawApiState = event.rawState.ifBlank { existing.rawApiState },
                sourceTxId = if (isDepositEvent && event.txHash.isNotBlank()) event.txHash else existing.sourceTxId,
                destinationTxId = if (isWithdrawalEvent && event.txHash.isNotBlank()) event.txHash else existing.destinationTxId,
                updatedAtMs = System.currentTimeMillis()
            )
            saveUnlocked(current)
            current.sortedByDescending { it.updatedAtMs }
        }
    }

    fun removeResult(requestUuid: String): Result<List<TrackedBridgeTransfer>> = synchronized(storeLock) {
        runCatching {
            val clean = requestUuid.trim()
            val current = loadUnlockedStrict().filterNot { it.requestUuid == clean }
            saveUnlocked(current)
            current.sortedByDescending { it.updatedAtMs }
        }
    }

    fun remove(requestUuid: String): List<TrackedBridgeTransfer> =
        removeResult(requestUuid).getOrDefault(emptyList())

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

    private fun trimPreservingInFlight(list: List<TrackedBridgeTransfer>): List<TrackedBridgeTransfer> {
        val inFlight = list.filter { it.stage != BridgeSettlementStage.COMPLETED }.sortedByDescending { it.updatedAtMs }
        val completed = list.filter { it.stage == BridgeSettlementStage.COMPLETED }.sortedByDescending { it.updatedAtMs }
        val slots = (MAX_PERSISTED_TRANSFERS - inFlight.size).coerceAtLeast(0)
        return inFlight + completed.take(slots)
    }

    /**
     * Fail-closed decryption of persisted bridge records: returns [emptyList] ONLY when no
     * encrypted blob exists on disk. If stored ciphertext exists and decryption or JSON parsing
     * fails, throws [SecurityException] so callers NEVER overwrite existing recovery records.
     */
    private fun loadUnlockedStrict(): List<TrackedBridgeTransfer> {
        val hasIv = prefs.contains(KEY_BLOB_IV)
        val hasCt = prefs.contains(KEY_BLOB_CT)
        if (!hasIv && !hasCt) return emptyList()

        val ivB64 = prefs.getString(KEY_BLOB_IV, null)?.takeIf { it.isNotBlank() }
        val ctB64 = prefs.getString(KEY_BLOB_CT, null)?.takeIf { it.isNotBlank() }
        if (ivB64 == null || ctB64 == null) {
            throw SecurityException(
                "Encrypted bridge transfer store is incomplete; refusing to overwrite existing records."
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
                "Unable to decrypt persisted bridge transfer records; preserving stored ciphertext untouched.",
                err
            )
        }

        return try {
            val arr = JSONArray(String(plain, Charsets.UTF_8))
            val out = ArrayList<TrackedBridgeTransfer>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val uuid = o.optString("requestUuid", "").trim()
                if (uuid.isEmpty()) continue
                val dir = runCatching { BridgeDirection.valueOf(o.optString("direction", "MINTLAYER_TO_EVM")) }
                    .getOrDefault(BridgeDirection.MINTLAYER_TO_EVM)
                val stage = runCatching { BridgeSettlementStage.valueOf(o.optString("stage", "PENDING_DEPOSIT")) }
                    .getOrDefault(BridgeSettlementStage.PENDING_DEPOSIT)
                val amountBd = o.optString("amountDecimalStr", "").trim()
                    .takeIf { it.isNotEmpty() }
                    ?.let { runCatching { BigDecimal(it) }.getOrNull() }
                    ?: BigDecimal.valueOf(o.optDouble("amountDecimal", 0.0).takeIf { it.isFinite() } ?: 0.0)
                val afterFeesBd = o.optString("amountAfterFeesDecimalStr", "").trim()
                    .takeIf { it.isNotEmpty() }
                    ?.let { runCatching { BigDecimal(it) }.getOrNull() }
                    ?: BigDecimal.valueOf(o.optDouble("amountAfterFeesDecimal", amountBd.toDouble()).takeIf { it.isFinite() } ?: 0.0)

                out.add(
                    TrackedBridgeTransfer(
                        requestUuid = uuid,
                        direction = dir,
                        assetSymbol = o.optString("assetSymbol", "ML"),
                        amountDecimal = amountBd.toDouble(),
                        amountAfterFeesDecimal = afterFeesBd.toDouble(),
                        receiverAddress = o.optString("receiverAddress", ""),
                        depositAddress = o.optString("depositAddress", ""),
                        sourceTxId = o.optString("sourceTxId", ""),
                        destinationTxId = o.optString("destinationTxId", ""),
                        signedIntentHex = o.optString("signedIntentHex", ""),
                        stage = stage,
                        rawApiState = o.optString("rawApiState", "PendingDeposit"),
                        updatedAtMs = o.optLong("updatedAtMs", 0L),
                        amountBigDecimal = amountBd,
                        amountAfterFeesBigDecimal = afterFeesBd
                    )
                )
            }
            out
        } catch (err: Exception) {
            throw SecurityException(
                "Unable to parse decrypted bridge transfer records; preserving stored ciphertext untouched.",
                err
            )
        } finally {
            plain.fill(0)
        }
    }

    private fun saveUnlocked(transfers: List<TrackedBridgeTransfer>) {
        val arr = JSONArray()
        transfers.forEach { tr ->
            arr.put(
                JSONObject().apply {
                    put("requestUuid", tr.requestUuid)
                    put("direction", tr.direction.name)
                    put("assetSymbol", tr.assetSymbol)
                    put("amountDecimal", tr.amountBigDecimal.toDouble())
                    put("amountDecimalStr", tr.amountBigDecimal.stripTrailingZeros().toPlainString())
                    put("amountAfterFeesDecimal", tr.amountAfterFeesBigDecimal.toDouble())
                    put("amountAfterFeesDecimalStr", tr.amountAfterFeesBigDecimal.stripTrailingZeros().toPlainString())
                    put("receiverAddress", tr.receiverAddress)
                    put("depositAddress", tr.depositAddress)
                    put("sourceTxId", tr.sourceTxId)
                    put("destinationTxId", tr.destinationTxId)
                    put("signedIntentHex", tr.signedIntentHex)
                    put("stage", tr.stage.name)
                    put("rawApiState", tr.rawApiState)
                    put("updatedAtMs", tr.updatedAtMs)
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
        check(committed) { "Failed to commit encrypted Bridge transfer record to durable storage." }
    }

    private fun buildAad(): ByteArray = "bridge_transfer_store_v1:$prefsName".toByteArray(Charsets.UTF_8)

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
                "Hardware-backed Android Keystore is unavailable; refusing to persist bridge transfer records unencrypted.",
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
            ?: throw SecurityException("Bridge Keystore key not found; refusing to regenerate during decrypt.")
        val cipher = Cipher.getInstance(AES_GCM)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
        cipher.updateAAD(aad)
        return cipher.doFinal(ct)
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val DEFAULT_KEYSTORE_ALIAS = "ml_bridge_transfer_store_v1"
        const val PREFS_NAME = "ml_bridge_transfer_persistence_v1"
        private const val AES_GCM = "AES/GCM/NoPadding"
        private const val KEY_BLOB_IV = "bridge_blob_iv"
        private const val KEY_BLOB_CT = "bridge_blob_ct"
        private const val KEY_TEST_FALLBACK_AES = "test_fallback_aes"
        private const val MAX_PERSISTED_TRANSFERS = 100
    }
}

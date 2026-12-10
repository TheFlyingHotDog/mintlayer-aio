package com.example.poolops

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import java.security.KeyStore
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Pluggable key provider strictly for host-JVM unit tests (injected exclusively from `app/src/test`).
 * Production builds ALWAYS leave this `null`, enforcing Android Keystore exclusively.
 */
internal interface PoolOpsKeyProvider {
    fun getOrCreateKey(alias: String): SecretKey
    fun getExistingKeyOrNull(alias: String): SecretKey?
    fun deleteKey(alias: String)
}

/**
 * Android Keystore (AES-256-GCM) encrypted storage for the paired `ml-poolops` read-only Bearer
 * token, node metadata, SSE `Last-Event-ID` cursor, and canonical alert deduplication keys.
 *
 * Production builds enforce Android Keystore exclusively with zero software AES key fallback.
 */
class PoolOpsVaultStore internal constructor(
    context: Context,
    private val keyStoreAlias: String = DEFAULT_KEYSTORE_ALIAS,
    private val keyProvider: PoolOpsKeyProvider?
) {
    constructor(
        context: Context,
        keyStoreAlias: String = DEFAULT_KEYSTORE_ALIAS
    ) : this(context = context, keyStoreAlias = keyStoreAlias, keyProvider = null)
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val storeLock = Any()

    fun isPaired(): Boolean = loadConfig() != null && loadDecryptedToken()?.isNotBlank() == true

    fun loadConfig(): PoolOpsPairingConfig? = synchronized(storeLock) {
        val baseUrl = prefs.getString(KEY_BASE_URL, null)?.trim().orEmpty()
        val nodeId = prefs.getString(KEY_NODE_ID, null)?.trim().orEmpty()
        if (baseUrl.isEmpty() || nodeId.isEmpty()) return null
        PoolOpsPairingConfig(
            nodeId = nodeId,
            label = prefs.getString(KEY_LABEL, nodeId).orEmpty().ifBlank { nodeId },
            baseUrl = baseUrl,
            certFingerprintSha256 = prefs.getString(KEY_CERT_FP, "").orEmpty(),
            allowPrivateHttp = prefs.getBoolean(KEY_ALLOW_PRIVATE_HTTP, false),
            pairedAtMs = prefs.getLong(KEY_PAIRED_AT_MS, 0L)
        )
    }

    fun savePairing(config: PoolOpsPairingConfig, rawBearerToken: String): Result<PoolOpsPairingConfig> = synchronized(storeLock) {
        val cleanToken = rawBearerToken.trim()
        if (cleanToken.isEmpty()) {
            return Result.failure(IllegalArgumentException("Bearer token cannot be blank."))
        }
        val (normalizedBaseUrl, normalizedPin) = PoolOpsTransportGuard.validatePairingConfig(
            baseUrl = config.baseUrl,
            certFingerprintSha256 = config.certFingerprintSha256,
            allowPrivateHttp = false
        ).getOrElse { err -> return Result.failure(err) }
        runCatching {
            val normalized = config.copy(
                nodeId = config.nodeId.trim(),
                label = config.label.trim().ifBlank { config.nodeId.trim() },
                baseUrl = normalizedBaseUrl,
                certFingerprintSha256 = normalizedPin,
                allowPrivateHttp = false
            )
            val plainBytes = cleanToken.toByteArray(Charsets.UTF_8)
            val aad = buildTokenAadV3(
                nodeId = normalized.nodeId,
                baseUrl = normalized.baseUrl,
                certFp = normalized.certFingerprintSha256,
                allowPrivateHttp = normalized.allowPrivateHttp
            )
            val (iv, ct) = try {
                encrypt(plainBytes, aad)
            } finally {
                plainBytes.fill(0)
                aad.fill(0)
            }
            prefs.edit()
                .putString(KEY_NODE_ID, normalized.nodeId)
                .putString(KEY_LABEL, normalized.label)
                .putString(KEY_BASE_URL, normalized.baseUrl)
                .putString(KEY_CERT_FP, normalized.certFingerprintSha256)
                .putBoolean(KEY_ALLOW_PRIVATE_HTTP, normalized.allowPrivateHttp)
                .putLong(KEY_PAIRED_AT_MS, normalized.pairedAtMs)
                .putString(KEY_TOKEN_IV, Base64.encodeToString(iv, Base64.NO_WRAP))
                .putString(KEY_TOKEN_CT, Base64.encodeToString(ct, Base64.NO_WRAP))
                .putInt(KEY_TOKEN_AAD_V, CURRENT_AAD_VERSION)
                .commit()
            normalized
        }
    }

    fun loadDecryptedToken(): String? = synchronized(storeLock) {
        val ivB64 = prefs.getString(KEY_TOKEN_IV, null) ?: return null
        val ctB64 = prefs.getString(KEY_TOKEN_CT, null) ?: return null
        val aadVersion = prefs.getInt(KEY_TOKEN_AAD_V, 1)
        val nodeId = prefs.getString(KEY_NODE_ID, null)?.trim().orEmpty()
        val baseUrl = prefs.getString(KEY_BASE_URL, null)?.trim().orEmpty()
        val certFp = prefs.getString(KEY_CERT_FP, null)?.trim().orEmpty()
        val allowPrivateHttp = prefs.getBoolean(KEY_ALLOW_PRIVATE_HTTP, false)
        runCatching {
            val aad = when {
                aadVersion >= CURRENT_AAD_VERSION -> buildTokenAadV3(
                    nodeId = nodeId,
                    baseUrl = baseUrl,
                    certFp = certFp,
                    allowPrivateHttp = allowPrivateHttp
                )
                aadVersion == 2 -> buildTokenAadV2(nodeId)
                else -> null
            }
            val plain = try {
                decrypt(
                    Base64.decode(ivB64, Base64.NO_WRAP),
                    Base64.decode(ctB64, Base64.NO_WRAP),
                    aad
                )
            } finally {
                aad?.fill(0)
            }
            try {
                String(plain, Charsets.UTF_8)
            } finally {
                plain.fill(0)
            }
        }.getOrNull()
    }

    fun clearPairing(): Unit = synchronized(storeLock) {
        prefs.edit()
            .remove(KEY_NODE_ID)
            .remove(KEY_LABEL)
            .remove(KEY_BASE_URL)
            .remove(KEY_CERT_FP)
            .remove(KEY_ALLOW_PRIVATE_HTTP)
            .remove(KEY_PAIRED_AT_MS)
            .remove(KEY_TOKEN_IV)
            .remove(KEY_TOKEN_CT)
            .remove(KEY_TOKEN_AAD_V)
            .remove(KEY_LAST_SSE_EVENT_ID)
            .remove(KEY_LAST_BG_STATUS)
            .remove(KEY_SEEN_DEDUPE_JSON)
            .commit()
        val injected = keyProvider
        if (injected != null) {
            runCatching { injected.deleteKey(keyStoreAlias) }
            return
        }
        runCatching {
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            if (ks.containsAlias(keyStoreAlias)) {
                ks.deleteEntry(keyStoreAlias)
            }
        }
    }

    fun loadLastSseEventId(): String? = prefs.getString(KEY_LAST_SSE_EVENT_ID, null)?.takeIf { it.isNotBlank() }

    fun saveLastSseEventId(eventId: String) {
        val clean = PoolOpsCompanionClient.sanitizeSseLastEventId(eventId)
        if (clean.isNotEmpty()) {
            prefs.edit().putString(KEY_LAST_SSE_EVENT_ID, clean).apply()
        }
    }

    fun loadLastBackgroundStatus(): String? = prefs.getString(KEY_LAST_BG_STATUS, null)

    fun saveLastBackgroundStatus(status: String) {
        prefs.edit().putString(KEY_LAST_BG_STATUS, status).apply()
    }

    fun markDedupeKeySeen(key: String): Boolean = synchronized(storeLock) {
        val clean = key.trim()
        if (clean.isEmpty()) return false
        val current = loadSeenDedupeKeys().toMutableList()
        if (clean in current) return false
        current.add(clean)
        val trimmed = current.takeLast(MAX_DEDUPE_KEYS)
        val arr = JSONArray().apply { trimmed.forEach { put(it) } }
        prefs.edit().putString(KEY_SEEN_DEDUPE_JSON, arr.toString()).apply()
        true
    }

    fun loadSeenDedupeKeys(): Set<String> {
        val raw = prefs.getString(KEY_SEEN_DEDUPE_JSON, null) ?: return emptySet()
        return runCatching {
            val arr = JSONArray(raw)
            buildSet {
                for (i in 0 until arr.length()) {
                    val v = arr.optString(i).trim()
                    if (v.isNotEmpty()) add(v)
                }
            }
        }.getOrDefault(emptySet())
    }

    private fun buildTokenAadV2(nodeId: String): ByteArray {
        return "poolops_v2:${nodeId.trim()}".toByteArray(Charsets.UTF_8)
    }

    private fun buildTokenAadV3(
        nodeId: String,
        baseUrl: String,
        certFp: String,
        allowPrivateHttp: Boolean
    ): ByteArray {
        return "poolops_v3:${nodeId.trim()}|${baseUrl.trim()}|${certFp.trim().lowercase(Locale.US)}|$allowPrivateHttp"
            .toByteArray(Charsets.UTF_8)
    }

    private fun generateKeystoreAesKey(
        preferStrongBox: Boolean,
        requireUnlockedDevice: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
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
            if (preferStrongBox) {
                builder.setIsStrongBoxBacked(true)
            }
            if (requireUnlockedDevice) {
                builder.setUnlockedDeviceRequired(true)
            }
        }
        gen.init(builder.build())
        return gen.generateKey()
    }

    private fun getOrCreateKey(): SecretKey {
        keyProvider?.let { injected ->
            return injected.getOrCreateKey(keyStoreAlias)
        }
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
        return ksResult.getOrNull() ?: throw SecurityException(
            "Hardware-backed Android Keystore is unavailable; refusing to store unencrypted companion token key.",
            ksResult.exceptionOrNull()
        )
    }

    private fun getExistingKeyOrNull(): SecretKey? {
        keyProvider?.let { injected ->
            return injected.getExistingKeyOrNull(keyStoreAlias)
        }
        return runCatching {
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            ks.getKey(keyStoreAlias, null) as? SecretKey
        }.getOrNull()
    }

    private fun encrypt(plaintext: ByteArray, aad: ByteArray? = null): Pair<ByteArray, ByteArray> {
        val cipher = Cipher.getInstance(AES_GCM)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        if (aad != null) cipher.updateAAD(aad)
        return cipher.iv to cipher.doFinal(plaintext)
    }

    private fun decrypt(iv: ByteArray, ct: ByteArray, aad: ByteArray? = null): ByteArray {
        val key = getExistingKeyOrNull()
            ?: throw SecurityException("Companion Keystore key not found; refusing to regenerate during decrypt.")
        val cipher = Cipher.getInstance(AES_GCM)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
        if (aad != null) cipher.updateAAD(aad)
        return cipher.doFinal(ct)
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        internal const val DEFAULT_KEYSTORE_ALIAS = "ml_poolops_companion_v1"
        private const val AES_GCM = "AES/GCM/NoPadding"
        private const val CURRENT_AAD_VERSION = 3
        internal const val PREFS_NAME = "ml_poolops_companion_store_v1"
        private const val KEY_NODE_ID = "node_id"
        private const val KEY_LABEL = "label"
        private const val KEY_BASE_URL = "base_url"
        private const val KEY_CERT_FP = "cert_fp"
        private const val KEY_ALLOW_PRIVATE_HTTP = "allow_private_http"
        private const val KEY_PAIRED_AT_MS = "paired_at_ms"
        private const val KEY_TOKEN_IV = "token_iv"
        private const val KEY_TOKEN_CT = "token_ct"
        private const val KEY_TOKEN_AAD_V = "token_aad_v"
        private const val KEY_LAST_SSE_EVENT_ID = "last_sse_event_id"
        private const val KEY_LAST_BG_STATUS = "last_bg_status"
        private const val KEY_SEEN_DEDUPE_JSON = "seen_dedupe_keys_json"
        private const val MAX_DEDUPE_KEYS = 250
    }
}

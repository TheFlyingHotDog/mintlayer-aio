package com.example

import com.example.poolops.PoolOpsKeyProvider
import com.example.wallet.VaultKeyProvider
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

/**
 * Host-JVM test-only in-memory AES-256 key providers for [com.example.wallet.WalletVaultManager]
 * and [com.example.poolops.PoolOpsVaultStore].
 *
 * Lives strictly under `app/src/test` so production APKs ship ZERO software/SharedPreferences AES
 * fallback code (P2-3).
 */
object TestVaultKeyProviders {

    class InMemoryWalletKeyProvider : VaultKeyProvider {
        private val keys = ConcurrentHashMap<String, SecretKey>()

        override fun getOrCreateKey(alias: String, requireUserAuth: Boolean): SecretKey =
            keys.computeIfAbsent(alias) { generateAes256Key() }

        override fun getExistingKeyOrNull(alias: String): SecretKey? = keys[alias]

        override fun deleteKey(alias: String) {
            keys.remove(alias)
        }

        fun hasKey(alias: String): Boolean = keys.containsKey(alias)
        fun allAliases(): Set<String> = keys.keys.toSet()
    }

    class InMemoryPoolOpsKeyProvider : PoolOpsKeyProvider {
        private val keys = ConcurrentHashMap<String, SecretKey>()

        override fun getOrCreateKey(alias: String): SecretKey =
            keys.computeIfAbsent(alias) { generateAes256Key() }

        override fun getExistingKeyOrNull(alias: String): SecretKey? = keys[alias]

        override fun deleteKey(alias: String) {
            keys.remove(alias)
        }

        fun hasKey(alias: String): Boolean = keys.containsKey(alias)
        fun allAliases(): Set<String> = keys.keys.toSet()
    }

    fun inMemoryWalletKeyProvider(): InMemoryWalletKeyProvider = InMemoryWalletKeyProvider()

    fun inMemoryPoolOpsKeyProvider(): InMemoryPoolOpsKeyProvider = InMemoryPoolOpsKeyProvider()

    fun generateTestAes256Key(): SecretKey = generateAes256Key()

    private fun generateAes256Key(): SecretKey {
        val raw = ByteArray(32)
        SecureRandom().nextBytes(raw)
        return try {
            SecretKeySpec(raw, "AES")
        } finally {
            raw.fill(0)
        }
    }
}

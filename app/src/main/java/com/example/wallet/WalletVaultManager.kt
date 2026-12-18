package com.example.wallet

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.security.keystore.UserNotAuthenticatedException
import android.util.Base64
import androidx.biometric.BiometricPrompt
import com.example.wallet.NativeMintlayerCryptoEngine.toHexStringLower
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

enum class PoolOperatorWalletRole(
    val roleId: String,
    val title: String,
    val shortBadge: String,
    val poolOpsFieldLabel: String
) {
    PAYOUTS(
        roleId = "pool_payouts",
        title = "Pool Payouts Wallet",
        shortBadge = "POOL PAYOUTS ROLE",
        poolOpsFieldLabel = "ML-PoolOps → Main Wallet Deposit Address"
    ),
    COLD_DECOMMISSION(
        roleId = "cold_decommission",
        title = "Cold Decommission Vault",
        shortBadge = "COLD DECOMMISSION ROLE",
        poolOpsFieldLabel = "ML-PoolOps → Cold Decommission Address"
    )
}

data class PoolOperatorRoleWalletUiState(
    val role: PoolOperatorWalletRole,
    val profile: NonCustodialVaultProfile? = null,
    val snapshot: NonCustodialWalletSnapshot? = null,
    val isSyncing: Boolean = false,
    val statusMessage: String? = null
)

data class PoolPayoutsDestinationUiState(
    val selectedAccount: NonCustodialVaultProfile? = null,
    val availableAccounts: List<NonCustodialVaultProfile> = emptyList(),
    val snapshot: NonCustodialWalletSnapshot? = null,
    val isSyncing: Boolean = false,
    val statusMessage: String? = null,
    val hasLegacyIsolatedPayoutsVault: Boolean = false,
    val legacyIsolatedPayoutsAddress: String? = null,
    val legacyIsolatedPayoutsHasPassphrase: Boolean = false
)

data class RevealedVaultSecret(
    val mnemonic: String,
    val passphrase: String?
) {
    override fun toString(): String =
        "RevealedVaultSecret(mnemonic=<REDACTED>, hasPassphrase=${!passphrase.isNullOrEmpty()})"
}

data class NonCustodialVaultProfile(
    val walletName: String,
    val primaryReceiveAddress: String,
    val accountPubKeyHex: String,
    val wordCount: Int,
    val hasPassphrase: Boolean,
    val createdAtMs: Long,
    val nextUnusedReceiveIndex: Int = 0,
    val nextUnusedChangeIndex: Int = 0,
    val backupVerified: Boolean = false,
    val biometricRequired: Boolean = true,
    // Dual-Chain Native Bitcoin (Mojito Parity): BIP-84 bc1q Native SegWit + BIP-49 3... Nested SegWit
    val btcSegwitZpub: String = "",
    val btcNestedSegwitYpub: String = "",
    val primaryBtcSegwitAddress: String = "",
    val primaryBtcNestedSegwitAddress: String = "",
    val primaryBtcSegwitPubKeyHex: String = "",
    val accountId: String = DEFAULT_VAULT_ACCOUNT_ID,
    val hardwareAuthBound: Boolean = false
) {
    companion object {
        const val DEFAULT_VAULT_ACCOUNT_ID = "account_primary"
    }
}

data class PreparedVaultDecryptCipher(
    val accountId: String,
    val keyAlias: String,
    val hardwareAuthBound: Boolean,
    val cipher: Cipher
) {
    fun toCryptoObject(): BiometricPrompt.CryptoObject = BiometricPrompt.CryptoObject(cipher)
}

private data class StoredVaultAccount(
    val profile: NonCustodialVaultProfile,
    val ivB64: String,
    val ciphertextB64: String,
    val aadVersion: Int = 1,
    val keyAlias: String = WalletVaultManager.DEFAULT_KEYSTORE_ALIAS,
    val hardwareAuthBound: Boolean = false
)

/**
 * Pluggable key provider strictly for host-JVM unit tests (injected exclusively from `app/src/test`).
 * Production callers ALWAYS leave this `null`, enforcing hardware-backed Android Keystore only.
 */
internal interface VaultKeyProvider {
    fun getOrCreateKey(alias: String, requireUserAuth: Boolean): SecretKey
    fun getExistingKeyOrNull(alias: String): SecretKey?
    fun deleteKey(alias: String)
}

/**
 * Hardware-backed Android Keystore (AES-256-GCM) multi-account envelope vault for the user's
 * self-custody BIP-39 recovery phrases.
 *
 * Security invariants:
 *  1. Mnemonics and optional passphrases are NEVER written in plaintext or logged.
 *  2. Each account's extended public keys (`xpub`, `zpub`, `ypub`) and primary addresses are
 *     stored as watch-only metadata so switching accounts and syncing balances/history never
 *     requires decrypting any recovery phrase.
 *  3. Decryption happens strictly inside transient signing or backup-reveal scopes and wipes
 *     temporary buffers immediately after use.
 *  4. Production builds use Android Keystore exclusively — zero software/SharedPreferences AES
 *     fallback keys exist in production code.
 */
class WalletVaultManager internal constructor(
    context: Context,
    private val cryptoEngine: MintlayerCryptoEngine = NativeMintlayerCryptoEngine,
    private val keyStoreAlias: String = DEFAULT_KEYSTORE_ALIAS,
    private val prefsName: String = PREFS_NAME,
    private val btcAccountDeriver: (mnemonic: String, passphrase: String?) -> DerivedBitcoinAccountMaterial =
        BitcoinCryptoEngine::deriveMainnetAccounts,
    private val keyProvider: VaultKeyProvider?,
    private val encryptCipherInitializer: (SecretKey) -> Cipher = { key ->
        Cipher.getInstance(AES_GCM_TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, key) }
    }
) {
    constructor(
        context: Context,
        cryptoEngine: MintlayerCryptoEngine = NativeMintlayerCryptoEngine,
        keyStoreAlias: String = DEFAULT_KEYSTORE_ALIAS,
        prefsName: String = PREFS_NAME,
        btcAccountDeriver: (mnemonic: String, passphrase: String?) -> DerivedBitcoinAccountMaterial =
            BitcoinCryptoEngine::deriveMainnetAccounts
    ) : this(
        context = context,
        cryptoEngine = cryptoEngine,
        keyStoreAlias = keyStoreAlias,
        prefsName = prefsName,
        btcAccountDeriver = btcAccountDeriver,
        keyProvider = null
    )
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
    private val vaultLock = lockForPrefs(prefsName)
    private val authBoundKeyAlias: String = "${keyStoreAlias}_auth_v2"

    fun hasVault(): Boolean = synchronized(vaultLock) {
        loadActiveStoredAccount() != null
    }

    fun listAccounts(): List<NonCustodialVaultProfile> = synchronized(vaultLock) {
        loadAllStoredAccounts().map { it.profile }
    }

    fun getActiveAccountId(): String? = synchronized(vaultLock) {
        loadActiveStoredAccount()?.profile?.accountId
    }

    fun loadProfile(): NonCustodialVaultProfile? = synchronized(vaultLock) {
        loadActiveStoredAccount()?.profile
    }

    fun switchActiveAccount(accountId: String): NonCustodialVaultProfile? = synchronized(vaultLock) {
        val accounts = loadAllStoredAccounts()
        val target = accounts.firstOrNull { it.profile.accountId == accountId } ?: return null
        val editor = prefs.edit().putString(KEY_ACTIVE_ACCOUNT_ID, target.profile.accountId)
        applyLegacyMirrorKeys(editor, target)
        editor.commit()
        target.profile
    }

    fun renameAccount(accountId: String, newName: String): NonCustodialVaultProfile? = synchronized(vaultLock) {
        val cleanName = newName.trim()
        if (cleanName.isEmpty()) return null
        val accounts = loadAllStoredAccounts()
        var updatedProfile: NonCustodialVaultProfile? = null
        val updatedList = accounts.map { acc ->
            if (acc.profile.accountId == accountId) {
                val nextProf = acc.profile.copy(walletName = cleanName)
                updatedProfile = nextProf
                acc.copy(profile = nextProf)
            } else {
                acc
            }
        }
        if (updatedProfile == null) return null
        val activeId = prefs.getString(KEY_ACTIVE_ACCOUNT_ID, null)
            ?: updatedList.firstOrNull()?.profile?.accountId
        persistAllStoredAccounts(updatedList, activeId)
        updatedProfile
    }

    fun removeAccount(accountId: String): NonCustodialVaultProfile? = synchronized(vaultLock) {
        val accounts = loadAllStoredAccounts()
        val remaining = accounts.filterNot { it.profile.accountId == accountId }
        if (remaining.size == accounts.size) {
            return loadProfile()
        }
        if (remaining.isEmpty()) {
            wipeVault()
            return null
        }
        val currentActive = prefs.getString(KEY_ACTIVE_ACCOUNT_ID, null)
        val nextActiveId = if (currentActive == accountId || remaining.none { it.profile.accountId == currentActive }) {
            remaining.first().profile.accountId
        } else {
            currentActive
        }
        persistAllStoredAccounts(remaining, nextActiveId, synchronousCommit = true)
        cleanupOrphanedLegacyKeyAliasLocked(remaining)
        remaining.firstOrNull { it.profile.accountId == nextActiveId }?.profile
    }

    fun needsBitcoinAccountDerivation(targetAccountId: String? = null): Boolean = synchronized(vaultLock) {
        val target = resolveTargetStoredAccount(targetAccountId) ?: return false
        target.profile.btcSegwitZpub.isBlank() || target.profile.btcNestedSegwitYpub.isBlank()
    }

    /**
     * Backfills watch-only BIP-84 (`bc1q`) and BIP-49 (`3...`) Bitcoin account xpubs for vaults
     * created before Mojito-aligned BIP-84/BIP-49 derivation was added.
     *
     * Security invariant (P1-1): NEVER silently decrypts the recovery phrase during passive or
     * background wallet sync. When BTC xpubs are missing on a legacy vault, decryption only runs
     * if [userAuthorized] is `true` or an authenticated [unlockedCipher] is supplied.
     */
    fun ensureBitcoinAccountsDerived(
        targetAccountId: String? = null,
        userAuthorized: Boolean = false,
        unlockedCipher: Cipher? = null
    ): NonCustodialVaultProfile? = synchronized(vaultLock) {
        val target = resolveTargetStoredAccount(targetAccountId) ?: return null
        if (target.profile.btcSegwitZpub.isNotBlank() && target.profile.btcNestedSegwitYpub.isNotBlank()) {
            return target.profile
        }
        if (!userAuthorized && unlockedCipher == null) {
            return target.profile
        }
        deriveBitcoinAccountsForTarget(target, unlockedCipher).getOrElse { target.profile }
    }

    /**
     * Explicit user-authorized Bitcoin BIP-84 / BIP-49 account xpub backfill that surfaces errors
     * cleanly instead of silently ignoring decryption or derivation failures.
     */
    fun deriveBitcoinAccountsWithAuthorization(
        targetAccountId: String? = null,
        unlockedCipher: Cipher? = null
    ): Result<NonCustodialVaultProfile> = synchronized(vaultLock) {
        val target = resolveTargetStoredAccount(targetAccountId)
            ?: return Result.failure(IllegalStateException("No encrypted wallet vault found"))
        if (target.profile.btcSegwitZpub.isNotBlank() && target.profile.btcNestedSegwitYpub.isNotBlank()) {
            return Result.success(target.profile)
        }
        deriveBitcoinAccountsForTarget(target, unlockedCipher)
    }

    private fun resolveTargetStoredAccount(targetAccountId: String?): StoredVaultAccount? {
        val accounts = loadAllStoredAccounts()
        return if (targetAccountId != null) {
            accounts.firstOrNull { it.profile.accountId == targetAccountId }
        } else {
            loadActiveStoredAccount()
        }
    }

    private fun deriveBitcoinAccountsForTarget(
        target: StoredVaultAccount,
        unlockedCipher: Cipher?
    ): Result<NonCustodialVaultProfile> {
        val btcDerived = withDecryptedSecretForAccount(target, unlockedCipher) { mnemonic, passphrase ->
            btcAccountDeriver(mnemonic, passphrase)
        }.getOrElse { err ->
            return Result.failure(err)
        }
        if (btcDerived.segwitZpub.isBlank() || btcDerived.nestedSegwitYpub.isBlank()) {
            return Result.failure(
                IllegalStateException("Derived Bitcoin BIP-84/BIP-49 account xpubs were empty.")
            )
        }
        val updatedProfile = target.profile.copy(
            btcSegwitZpub = btcDerived.segwitZpub,
            btcNestedSegwitYpub = btcDerived.nestedSegwitYpub,
            primaryBtcSegwitAddress = btcDerived.primarySegwitAddress,
            primaryBtcNestedSegwitAddress = btcDerived.primaryNestedSegwitAddress,
            primaryBtcSegwitPubKeyHex = btcDerived.primarySegwitPubKeyHex
        )
        val all = loadAllStoredAccounts().map { acc ->
            if (acc.profile.accountId == target.profile.accountId) {
                acc.copy(profile = updatedProfile)
            } else acc
        }
        val currentActiveId = prefs.getString(KEY_ACTIVE_ACCOUNT_ID, null) ?: target.profile.accountId
        persistAllStoredAccounts(all, currentActiveId, synchronousCommit = true)
        return Result.success(updatedProfile)
    }

    fun getAccountPubKeyBytes(): ByteArray? = synchronized(vaultLock) {
        val hex = loadProfile()?.accountPubKeyHex?.takeIf { it.isNotBlank() } ?: return null
        runCatching { NativeMintlayerCryptoEngine.hexToBytes(hex) }.getOrNull()
    }

    /**
     * Validates a BIP-39 mnemonic, derives the Mainnet Mojito-parity account (`m/44'/19788'/0'` +
     * Bitcoin `m/84'/0'/0'` / `m/49'/0'/0'`), encrypts the mnemonic + optional passphrase under
     * Android Keystore AES-256-GCM, and registers it as the active account in the multi-account vault.
     *
     * If an account with the exact same Mintlayer `accountPubKeyHex` already exists, its name and
     * encrypted payload are updated and it becomes active (preventing duplicates).
     *
     * When [replaceExistingVault] is true (used for isolated single-slot Pool Operator vaults),
     * the new account is encrypted FIRST and atomically replaces the stored vault ONLY after
     * Keystore encryption succeeds — a transient Keystore failure never wipes the prior key.
     */
    fun createOrImportVault(
        rawMnemonic: String,
        passphrase: String? = null,
        walletName: String = "My Mintlayer Wallet",
        backupVerified: Boolean = false,
        biometricRequired: Boolean = true,
        switchToNewAccount: Boolean = true,
        replaceExistingVault: Boolean = false,
        requireHardwareUserAuth: Boolean = false,
        unlockedEncryptCipher: Cipher? = null,
        allowHardwareAuthDowngrade: Boolean = false
    ): Result<NonCustodialVaultProfile> = synchronized(vaultLock) {
        val effectiveRequireHardwareAuth = requireHardwareUserAuth || (unlockedEncryptCipher != null)
        val validation = Bip39MnemonicEngine.validateMnemonic(rawMnemonic)
        if (!validation.isValid) {
            val safeMessage = if (validation.invalidWords.isNotEmpty()) {
                "Recovery phrase contains ${validation.invalidWords.size} unrecognized BIP-39 word(s). Check spelling and try again."
            } else {
                validation.errorMessage
            }
            return Result.failure(IllegalArgumentException(safeMessage))
        }
        if (effectiveRequireHardwareAuth && unlockedEncryptCipher == null) {
            return Result.failure(
                SecurityException("Hardware user-authenticated vault creation requires an authenticated BiometricPrompt CryptoObject encrypt cipher.")
            )
        }
        val cleanMnemonic = validation.normalizedPhrase
        val cleanPass = passphrase?.takeIf { it.isNotEmpty() }.orEmpty()
        if (cleanPass.indexOf('\u0000') >= 0) {
            return Result.failure(
                IllegalArgumentException("BIP-39 passphrase cannot contain null control characters.")
            )
        }
        val storedAccountsBefore = loadAllStoredAccounts()
        val existingAccounts = if (replaceExistingVault) emptyList() else storedAccountsBefore
        val defaultName = if (existingAccounts.isEmpty()) {
            "Main Account"
        } else {
            "Account #${existingAccounts.size + 1}"
        }
        val cleanName = walletName.trim().ifBlank { defaultName }

        return runCatching {
            val derived = cryptoEngine.deriveMainnetAccount(cleanMnemonic, cleanPass.ifEmpty { null })
            try {
                // P1-1: Fail closed if dual-chain Bitcoin BIP-84/BIP-49 derivation fails instead of
                // silently persisting a half-initialized vault that later requires unauthenticated backfill.
                val btcDerived = try {
                    btcAccountDeriver(cleanMnemonic, cleanPass.ifEmpty { null })
                } catch (err: Throwable) {
                    throw IllegalStateException(
                        "Failed to derive dual-chain Bitcoin BIP-84/BIP-49 account keys: ${err.message}",
                        err
                    )
                }
                if (btcDerived.segwitZpub.isBlank() || btcDerived.nestedSegwitYpub.isBlank()) {
                    throw IllegalStateException("Derived Bitcoin BIP-84/BIP-49 account xpubs were empty.")
                }

                val now = System.currentTimeMillis()
                val xpubHex = derived.accountPubKeyBlob.toHexStringLower()
                val matchingExisting = existingAccounts.firstOrNull {
                    it.profile.accountPubKeyHex.equals(xpubHex, ignoreCase = true)
                }
                val priorHardwareProtected = if (replaceExistingVault) {
                    storedAccountsBefore.firstOrNull { it.hardwareAuthBound }
                } else {
                    matchingExisting?.takeIf { it.hardwareAuthBound }
                }
                if (!allowHardwareAuthDowngrade &&
                    priorHardwareProtected != null &&
                    !effectiveRequireHardwareAuth
                ) {
                    throw SecurityException(
                        "Refusing to downgrade hardware-authenticated wallet account '${priorHardwareProtected.profile.walletName}' to software-accessible storage. Re-authenticate with hardware biometrics to update this vault."
                    )
                }
                val resolvedAccountId = when {
                    replaceExistingVault -> NonCustodialVaultProfile.DEFAULT_VAULT_ACCOUNT_ID
                    matchingExisting != null -> matchingExisting.profile.accountId
                    existingAccounts.isEmpty() -> NonCustodialVaultProfile.DEFAULT_VAULT_ACCOUNT_ID
                    else -> "acct_${UUID.randomUUID().toString().take(8)}"
                }

                val mnemonicBytes = cleanMnemonic.toByteArray(Charsets.UTF_8)
                val passBytes = cleanPass.toByteArray(Charsets.UTF_8)
                val plainBytes = ByteArray(mnemonicBytes.size + 1 + passBytes.size)
                val aad = buildAccountAad(resolvedAccountId, xpubHex)
                val effectiveKeyAlias = if (effectiveRequireHardwareAuth) authBoundKeyAlias else keyStoreAlias
                val (iv, ciphertext) = try {
                    System.arraycopy(mnemonicBytes, 0, plainBytes, 0, mnemonicBytes.size)
                    plainBytes[mnemonicBytes.size] = 0
                    System.arraycopy(passBytes, 0, plainBytes, mnemonicBytes.size + 1, passBytes.size)
                    if (effectiveRequireHardwareAuth) {
                        encryptWithUnlockedCipher(unlockedEncryptCipher!!, plainBytes, aad)
                    } else {
                        encryptPayload(plainBytes, aad, keyAlias = effectiveKeyAlias)
                    }
                } finally {
                    mnemonicBytes.fill(0)
                    passBytes.fill(0)
                    plainBytes.fill(0)
                    aad.fill(0)
                }

                val ivB64 = Base64.encodeToString(iv, Base64.NO_WRAP)
                val ctB64 = Base64.encodeToString(ciphertext, Base64.NO_WRAP)

                val newProfile = NonCustodialVaultProfile(
                    walletName = cleanName,
                    primaryReceiveAddress = derived.primaryReceiveAddress,
                    accountPubKeyHex = xpubHex,
                    wordCount = validation.wordCount,
                    hasPassphrase = cleanPass.isNotEmpty(),
                    createdAtMs = matchingExisting?.profile?.createdAtMs ?: now,
                    nextUnusedReceiveIndex = matchingExisting?.profile?.nextUnusedReceiveIndex ?: 0,
                    nextUnusedChangeIndex = matchingExisting?.profile?.nextUnusedChangeIndex ?: 0,
                    backupVerified = backupVerified || (matchingExisting?.profile?.backupVerified == true),
                    biometricRequired = biometricRequired,
                    btcSegwitZpub = btcDerived.segwitZpub,
                    btcNestedSegwitYpub = btcDerived.nestedSegwitYpub,
                    primaryBtcSegwitAddress = btcDerived.primarySegwitAddress,
                    primaryBtcNestedSegwitAddress = btcDerived.primaryNestedSegwitAddress,
                    primaryBtcSegwitPubKeyHex = btcDerived.primarySegwitPubKeyHex,
                    accountId = resolvedAccountId,
                    hardwareAuthBound = effectiveRequireHardwareAuth
                )
                val stored = StoredVaultAccount(
                    profile = newProfile,
                    ivB64 = ivB64,
                    ciphertextB64 = ctB64,
                    aadVersion = CURRENT_AAD_VERSION,
                    keyAlias = effectiveKeyAlias,
                    hardwareAuthBound = effectiveRequireHardwareAuth
                )

                val nextAccounts = when {
                    replaceExistingVault -> listOf(stored)
                    matchingExisting != null -> existingAccounts.map {
                        if (it.profile.accountId == resolvedAccountId) stored else it
                    }
                    else -> existingAccounts + stored
                }
                val previousActiveId = prefs.getString(KEY_ACTIVE_ACCOUNT_ID, null)
                val targetActiveId = if (replaceExistingVault || switchToNewAccount || previousActiveId.isNullOrBlank() ||
                    nextAccounts.none { it.profile.accountId == previousActiveId }
                ) {
                    resolvedAccountId
                } else {
                    previousActiveId
                }
                persistAllStoredAccounts(nextAccounts, targetActiveId, synchronousCommit = true)
                cleanupOrphanedLegacyKeyAliasLocked(nextAccounts)
                newProfile
            } finally {
                derived.wipePrivateMaterial()
            }
        }
    }

    fun updateAddressIndices(
        nextReceiveIndex: Int,
        nextChangeIndex: Int,
        targetAccountId: String? = null
    ) = synchronized(vaultLock) {
        val allExisting = loadAllStoredAccounts()
        val target = if (targetAccountId != null) {
            allExisting.firstOrNull { it.profile.accountId == targetAccountId }
        } else {
            loadActiveStoredAccount()
        } ?: return
        val updatedProfile = target.profile.copy(
            nextUnusedReceiveIndex = nextReceiveIndex.coerceAtLeast(0),
            nextUnusedChangeIndex = nextChangeIndex.coerceAtLeast(0)
        )
        val all = allExisting.map { acc ->
            if (acc.profile.accountId == target.profile.accountId) {
                acc.copy(profile = updatedProfile)
            } else acc
        }
        val currentActiveId = prefs.getString(KEY_ACTIVE_ACCOUNT_ID, null) ?: target.profile.accountId
        persistAllStoredAccounts(all, currentActiveId)
    }

    fun markBackupVerified() = synchronized(vaultLock) {
        val active = loadActiveStoredAccount() ?: return
        val updatedProfile = active.profile.copy(backupVerified = true)
        val all = loadAllStoredAccounts().map { acc ->
            if (acc.profile.accountId == active.profile.accountId) {
                acc.copy(profile = updatedProfile)
            } else acc
        }
        persistAllStoredAccounts(all, active.profile.accountId)
    }

    fun requiresCryptoObjectUnlock(expectedAccountId: String? = null): Boolean = synchronized(vaultLock) {
        val active = loadActiveStoredAccount() ?: return false
        val expected = expectedAccountId?.trim().orEmpty()
        if (expected.isNotEmpty() && active.profile.accountId != expected) {
            return false
        }
        active.hardwareAuthBound
    }

    /**
     * Returns `true` when the active vault account still uses a legacy non-hardware-auth Keystore
     * alias AND the device currently supports hardware-bound `BiometricPrompt.CryptoObject` keys,
     * signaling that the account can be safely migrated via [prepareEncryptCipherForHardwareAuth]
     * + [migrateAccountToHardwareAuth].
     */
    fun canUpgradeActiveAccountToHardwareAuth(
        context: Context,
        expectedAccountId: String? = null
    ): Boolean = synchronized(vaultLock) {
        val active = loadActiveStoredAccount() ?: return false
        val expected = expectedAccountId?.trim().orEmpty()
        if (expected.isNotEmpty() && active.profile.accountId != expected) {
            return false
        }
        !active.hardwareAuthBound && BiometricAuthHelper.canOfferHardwareVaultBinding(context)
    }

    /**
     * Initializes an AES-256-GCM decryption [Cipher] bound to the active account's Keystore key
     * and IV, ready to wrap in `BiometricPrompt.CryptoObject(cipher)` for hardware-enforced
     * per-use biometric/device-credential authentication.
     *
     * Note: AAD is applied inside [withDecryptedSecret] AFTER `BiometricPrompt` unlocks the
     * Keystore operation handle so Android KeyMint does not reject `updateAAD` pre-authentication.
     */
    fun prepareDecryptCipher(
        expectedAccountId: String? = null
    ): Result<PreparedVaultDecryptCipher> = synchronized(vaultLock) {
        val active = loadActiveStoredAccount()
            ?: return Result.failure(IllegalStateException("No encrypted wallet vault found"))
        val expected = expectedAccountId?.trim().orEmpty()
        if (expected.isNotEmpty() && active.profile.accountId != expected) {
            return Result.failure(
                IllegalStateException("Active wallet account changed before signing; please review and prepare the transaction again.")
            )
        }
        if (active.ivB64.isBlank() || active.ciphertextB64.isBlank()) {
            return Result.failure(IllegalStateException("No encrypted wallet vault found"))
        }
        runCatching {
            val iv = Base64.decode(active.ivB64, Base64.NO_WRAP)
            val key = getExistingSecretKey(active.keyAlias)
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            try {
                cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            } catch (err: KeyPermanentlyInvalidatedException) {
                throw SecurityException(
                    "Your hardware-protected Keystore key was permanently invalidated after an Android lock-screen reset. Wipe the local vault and re-import from your offline recovery phrase backup.",
                    err
                )
            }
            PreparedVaultDecryptCipher(
                accountId = active.profile.accountId,
                keyAlias = active.keyAlias,
                hardwareAuthBound = active.hardwareAuthBound,
                cipher = cipher
            )
        }
    }

    /**
     * Initializes an AES-256-GCM encryption [Cipher] backed by this vault's dedicated
     * user-authentication-required hardware Keystore key (`${keyStoreAlias}_auth_v2`), ready to
     * wrap in `BiometricPrompt.CryptoObject(cipher)` before creating or migrating a vault.
     *
     * If Android permanently invalidated the alias (e.g., after a screen-lock reset) AND zero
     * stored accounts reference `authBoundKeyAlias`, deletes the stale alias and regenerates a
     * fresh hardware-bound key cleanly. If any stored account still references it, fails closed
     * with explicit offline-backup recovery guidance.
     */
    fun prepareEncryptCipherForHardwareAuth(): Result<Cipher> = synchronized(vaultLock) {
        runCatching {
            val key = getOrCreateSecretKey(alias = authBoundKeyAlias, requireUserAuth = true)
            try {
                encryptCipherInitializer(key)
            } catch (err: KeyPermanentlyInvalidatedException) {
                val accountsReferencingAuthKey = loadAllStoredAccounts().any {
                    it.keyAlias == authBoundKeyAlias
                }
                if (accountsReferencingAuthKey) {
                    throw SecurityException(
                        "Your hardware-protected Keystore key was permanently invalidated after an Android lock-screen reset. Existing encrypted vault accounts cannot be unlocked on this device — wipe the local vault and re-import from your offline recovery phrase backup.",
                        err
                    )
                }
                deleteKeystoreAliasLocked(authBoundKeyAlias)
                val regeneratedKey = getOrCreateSecretKey(alias = authBoundKeyAlias, requireUserAuth = true)
                encryptCipherInitializer(regeneratedKey)
            }
        }
    }

    /**
     * Atomically upgrades an existing legacy-alias vault account to this vault's dedicated
     * user-authentication-bound hardware Keystore key without touching or losing existing keys
     * if decryption or re-encryption fails.
     */
    fun migrateAccountToHardwareAuth(
        expectedAccountId: String? = null,
        unlockedDecryptCipher: Cipher? = null,
        unlockedEncryptCipher: Cipher
    ): Result<NonCustodialVaultProfile> = synchronized(vaultLock) {
        val active = loadActiveStoredAccount()
            ?: return Result.failure(IllegalStateException("No encrypted wallet vault found"))
        val expected = expectedAccountId?.trim().orEmpty()
        if (expected.isNotEmpty() && active.profile.accountId != expected) {
            return Result.failure(
                IllegalStateException("Active wallet account changed before hardware-auth migration.")
            )
        }
        if (active.hardwareAuthBound && active.keyAlias == authBoundKeyAlias) {
            return Result.success(active.profile)
        }
        return withDecryptedSecretForAccount(active, unlockedDecryptCipher) { mnemonic, passphrase ->
            val mnemonicBytes = mnemonic.toByteArray(Charsets.UTF_8)
            val passBytes = passphrase.orEmpty().toByteArray(Charsets.UTF_8)
            val plainBytes = ByteArray(mnemonicBytes.size + 1 + passBytes.size)
            val aad = buildAccountAad(active.profile.accountId, active.profile.accountPubKeyHex)
            val (newIv, newCt) = try {
                System.arraycopy(mnemonicBytes, 0, plainBytes, 0, mnemonicBytes.size)
                plainBytes[mnemonicBytes.size] = 0
                System.arraycopy(passBytes, 0, plainBytes, mnemonicBytes.size + 1, passBytes.size)
                encryptWithUnlockedCipher(unlockedEncryptCipher, plainBytes, aad)
            } finally {
                mnemonicBytes.fill(0)
                passBytes.fill(0)
                plainBytes.fill(0)
                aad.fill(0)
            }
            val upgraded = active.copy(
                profile = active.profile.copy(hardwareAuthBound = true),
                ivB64 = Base64.encodeToString(newIv, Base64.NO_WRAP),
                ciphertextB64 = Base64.encodeToString(newCt, Base64.NO_WRAP),
                aadVersion = CURRENT_AAD_VERSION,
                keyAlias = authBoundKeyAlias,
                hardwareAuthBound = true
            )
            val all = loadAllStoredAccounts().map { acc ->
                if (acc.profile.accountId == active.profile.accountId) upgraded else acc
            }
            val preservedActiveId = prefs.getString(KEY_ACTIVE_ACCOUNT_ID, null)
                ?.takeIf { it.isNotBlank() }
                ?: active.profile.accountId
            persistAllStoredAccounts(all, preservedActiveId, synchronousCommit = true)
            cleanupOrphanedLegacyKeyAliasLocked(all)
            upgraded.profile
        }
    }

    /**
     * Decrypts the active account's stored mnemonic + optional passphrase transiently inside [block],
     * wiping the raw UTF-8 buffer in a `finally` clause immediately after execution.
     *
     * When [expectedAccountId] is non-blank, verifies under [vaultLock] that the active account
     * has not changed since the transaction plan was prepared, eliminating cross-account TOCTOU races.
     *
     * When [unlockedCipher] is provided (obtained from [prepareDecryptCipher] and authenticated via
     * `BiometricAuthHelper.authenticateWithCryptoObject`), decryption executes directly through the
     * hardware-unlocked `Cipher`. For `hardwareAuthBound` accounts, omitting [unlockedCipher] fails closed.
     */
    fun <T> withDecryptedSecret(
        expectedAccountId: String? = null,
        unlockedCipher: Cipher? = null,
        block: (mnemonic: String, passphrase: String?) -> T
    ): Result<T> = synchronized(vaultLock) {
        val active = loadActiveStoredAccount()
            ?: return Result.failure(IllegalStateException("No encrypted wallet vault found"))
        val expected = expectedAccountId?.trim().orEmpty()
        if (expected.isNotEmpty() && active.profile.accountId != expected) {
            return Result.failure(
                IllegalStateException("Active wallet account changed before signing; please review and prepare the transaction again.")
            )
        }
        withDecryptedSecretForAccount(active, unlockedCipher, block)
    }

    private fun <T> withDecryptedSecretForAccount(
        active: StoredVaultAccount,
        unlockedCipher: Cipher? = null,
        block: (mnemonic: String, passphrase: String?) -> T
    ): Result<T> {
        if (active.ivB64.isBlank() || active.ciphertextB64.isBlank()) {
            return Result.failure(IllegalStateException("No encrypted wallet vault found"))
        }
        if (active.hardwareAuthBound && unlockedCipher == null) {
            return Result.failure(
                SecurityException("Biometric or device credential CryptoObject unlock is required to decrypt this hardware-protected wallet key.")
            )
        }

        return runCatching {
            val iv = Base64.decode(active.ivB64, Base64.NO_WRAP)
            val ct = Base64.decode(active.ciphertextB64, Base64.NO_WRAP)
            val aad = if (active.aadVersion >= CURRENT_AAD_VERSION) {
                buildAccountAad(active.profile.accountId, active.profile.accountPubKeyHex)
            } else {
                null
            }
            val plain = try {
                if (unlockedCipher != null) {
                    decryptWithUnlockedCipher(unlockedCipher, expectedIv = iv, ciphertext = ct, aad = aad)
                } else {
                    decryptPayload(iv, ct, aad, keyAlias = active.keyAlias)
                }
            } catch (err: UserNotAuthenticatedException) {
                throw SecurityException(
                    "Device authentication is required to unlock the hardware-backed wallet key.",
                    err
                )
            } finally {
                aad?.fill(0)
            }
            try {
                if (active.aadVersion < CURRENT_AAD_VERSION && !active.hardwareAuthBound) {
                    runCatching {
                        val upgradeAad = buildAccountAad(active.profile.accountId, active.profile.accountPubKeyHex)
                        try {
                            val (newIv, newCt) = encryptPayload(plain, upgradeAad, keyAlias = active.keyAlias)
                            val upgraded = active.copy(
                                ivB64 = Base64.encodeToString(newIv, Base64.NO_WRAP),
                                ciphertextB64 = Base64.encodeToString(newCt, Base64.NO_WRAP),
                                aadVersion = CURRENT_AAD_VERSION
                            )
                            val updatedAll = loadAllStoredAccounts().map { acc ->
                                if (acc.profile.accountId == active.profile.accountId) upgraded else acc
                            }
                            val preservedActiveId = prefs.getString(KEY_ACTIVE_ACCOUNT_ID, null)
                                ?.takeIf { it.isNotBlank() }
                                ?: active.profile.accountId
                            persistAllStoredAccounts(updatedAll, preservedActiveId, synchronousCommit = true)
                        } finally {
                            upgradeAad.fill(0)
                        }
                    }
                }
                val decoded = String(plain, Charsets.UTF_8)
                val sep = decoded.indexOf('\u0000')
                val mnemonic = if (sep >= 0) decoded.substring(0, sep) else decoded
                val pass = if (sep >= 0 && sep + 1 < decoded.length) decoded.substring(sep + 1) else null
                block(mnemonic, pass)
            } finally {
                plain.fill(0)
            }
        }
    }

    fun wipeVault(): Unit = synchronized(vaultLock) {
        val aliasesToDelete = buildSet {
            add(keyStoreAlias)
            add(authBoundKeyAlias)
            loadAllStoredAccounts().forEach { acc ->
                if (acc.keyAlias.isNotBlank()) add(acc.keyAlias)
            }
        }
        prefs.edit().clear().commit()
        aliasesToDelete.forEach { alias -> deleteKeystoreAliasLocked(alias) }
    }

    private fun deleteKeystoreAliasLocked(alias: String) {
        if (alias.isBlank()) return
        val injected = keyProvider
        if (injected != null) {
            runCatching { injected.deleteKey(alias) }
            return
        }
        runCatching {
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            if (ks.containsAlias(alias)) {
                ks.deleteEntry(alias)
            }
        }
    }

    private fun cleanupOrphanedLegacyKeyAliasLocked(accounts: List<StoredVaultAccount>) {
        if (accounts.isNotEmpty() && accounts.none { it.keyAlias == keyStoreAlias }) {
            deleteKeystoreAliasLocked(keyStoreAlias)
        }
    }

    private fun loadAllStoredAccounts(): List<StoredVaultAccount> {
        val rawJson = prefs.getString(KEY_ACCOUNTS_JSON, null)
        if (!rawJson.isNullOrBlank()) {
            val parsed = runCatching {
                val arr = JSONArray(rawJson)
                buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val xpub = obj.optString("accountPubKeyHex", "").trim()
                        val addr = obj.optString("primaryReceiveAddress", "").trim()
                        val iv = obj.optString("ivB64", "").trim()
                        val ct = obj.optString("ciphertextB64", "").trim()
                        if (xpub.isEmpty() || addr.isEmpty() || iv.isEmpty() || ct.isEmpty()) continue
                        add(
                            StoredVaultAccount(
                                profile = NonCustodialVaultProfile(
                                    walletName = obj.optString("walletName", "Main Account"),
                                    primaryReceiveAddress = addr,
                                    accountPubKeyHex = xpub,
                                    wordCount = obj.optInt("wordCount", 12),
                                    hasPassphrase = obj.optBoolean("hasPassphrase", false),
                                    createdAtMs = obj.optLong("createdAtMs", 0L),
                                    nextUnusedReceiveIndex = obj.optInt("nextUnusedReceiveIndex", 0),
                                    nextUnusedChangeIndex = obj.optInt("nextUnusedChangeIndex", 0),
                                    backupVerified = obj.optBoolean("backupVerified", false),
                                    biometricRequired = obj.optBoolean("biometricRequired", true),
                                    btcSegwitZpub = obj.optString("btcSegwitZpub", ""),
                                    btcNestedSegwitYpub = obj.optString("btcNestedSegwitYpub", ""),
                                    primaryBtcSegwitAddress = obj.optString("primaryBtcSegwitAddress", ""),
                                    primaryBtcNestedSegwitAddress = obj.optString("primaryBtcNestedSegwitAddress", ""),
                                    primaryBtcSegwitPubKeyHex = obj.optString("primaryBtcSegwitPubKeyHex", ""),
                                    accountId = obj.optString("accountId", NonCustodialVaultProfile.DEFAULT_VAULT_ACCOUNT_ID),
                                    hardwareAuthBound = obj.optBoolean("hardwareAuthBound", false)
                                ),
                                ivB64 = iv,
                                ciphertextB64 = ct,
                                aadVersion = obj.optInt("aadVersion", 1),
                                keyAlias = obj.optString("keyAlias", keyStoreAlias).trim().ifBlank { keyStoreAlias },
                                hardwareAuthBound = obj.optBoolean("hardwareAuthBound", false)
                            )
                        )
                    }
                }
            }.getOrDefault(emptyList())
            if (parsed.isNotEmpty()) return parsed
        }

        // Seamless one-time migration from legacy single-vault prefs keys
        val legacyIv = prefs.getString(KEY_IV, null).orEmpty()
        val legacyCt = prefs.getString(KEY_CIPHERTEXT, null).orEmpty()
        val legacyXpub = prefs.getString(KEY_XPUB_HEX, null).orEmpty()
        val legacyAddr = prefs.getString(KEY_PRIMARY_ADDR, null).orEmpty()
        if (legacyIv.isBlank() || legacyCt.isBlank() || legacyXpub.isBlank() || legacyAddr.isBlank()) {
            return emptyList()
        }
        val migrated = StoredVaultAccount(
            profile = NonCustodialVaultProfile(
                walletName = prefs.getString(KEY_WALLET_NAME, "Main Account").orEmpty().ifBlank { "Main Account" },
                primaryReceiveAddress = legacyAddr,
                accountPubKeyHex = legacyXpub,
                wordCount = prefs.getInt(KEY_WORD_COUNT, 12),
                hasPassphrase = prefs.getBoolean(KEY_HAS_PASSPHRASE, false),
                createdAtMs = prefs.getLong(KEY_CREATED_AT, 0L),
                nextUnusedReceiveIndex = prefs.getInt(KEY_NEXT_RECEIVE_IDX, 0),
                nextUnusedChangeIndex = prefs.getInt(KEY_NEXT_CHANGE_IDX, 0),
                backupVerified = prefs.getBoolean(KEY_BACKUP_VERIFIED, false),
                biometricRequired = prefs.getBoolean(KEY_BIOMETRIC_REQUIRED, true),
                btcSegwitZpub = prefs.getString(KEY_BTC_SEGWIT_ZPUB, "").orEmpty(),
                btcNestedSegwitYpub = prefs.getString(KEY_BTC_NESTED_SEGWIT_YPUB, "").orEmpty(),
                primaryBtcSegwitAddress = prefs.getString(KEY_BTC_PRIMARY_SEGWIT, "").orEmpty(),
                primaryBtcNestedSegwitAddress = prefs.getString(KEY_BTC_PRIMARY_NESTED_SEGWIT, "").orEmpty(),
                primaryBtcSegwitPubKeyHex = prefs.getString(KEY_BTC_PRIMARY_PUBKEY_HEX, "").orEmpty(),
                accountId = NonCustodialVaultProfile.DEFAULT_VAULT_ACCOUNT_ID
            ),
            ivB64 = legacyIv,
            ciphertextB64 = legacyCt,
            keyAlias = keyStoreAlias,
            hardwareAuthBound = false
        )
        persistAllStoredAccounts(listOf(migrated), migrated.profile.accountId, synchronousCommit = true)
        return listOf(migrated)
    }

    private fun loadActiveStoredAccount(): StoredVaultAccount? {
        val accounts = loadAllStoredAccounts()
        if (accounts.isEmpty()) return null
        val activeId = prefs.getString(KEY_ACTIVE_ACCOUNT_ID, null)
        return accounts.firstOrNull { it.profile.accountId == activeId } ?: accounts.first()
    }

    private fun persistAllStoredAccounts(
        accounts: List<StoredVaultAccount>,
        activeAccountId: String?,
        synchronousCommit: Boolean = false
    ) {
        val arr = JSONArray()
        accounts.forEach { acc ->
            val p = acc.profile
            arr.put(
                JSONObject().apply {
                    put("accountId", p.accountId)
                    put("walletName", p.walletName)
                    put("primaryReceiveAddress", p.primaryReceiveAddress)
                    put("accountPubKeyHex", p.accountPubKeyHex)
                    put("wordCount", p.wordCount)
                    put("hasPassphrase", p.hasPassphrase)
                    put("createdAtMs", p.createdAtMs)
                    put("nextUnusedReceiveIndex", p.nextUnusedReceiveIndex)
                    put("nextUnusedChangeIndex", p.nextUnusedChangeIndex)
                    put("backupVerified", p.backupVerified)
                    put("biometricRequired", p.biometricRequired)
                    put("btcSegwitZpub", p.btcSegwitZpub)
                    put("btcNestedSegwitYpub", p.btcNestedSegwitYpub)
                    put("primaryBtcSegwitAddress", p.primaryBtcSegwitAddress)
                    put("primaryBtcNestedSegwitAddress", p.primaryBtcNestedSegwitAddress)
                    put("primaryBtcSegwitPubKeyHex", p.primaryBtcSegwitPubKeyHex)
                    put("ivB64", acc.ivB64)
                    put("ciphertextB64", acc.ciphertextB64)
                    put("aadVersion", acc.aadVersion)
                    put("keyAlias", acc.keyAlias)
                    put("hardwareAuthBound", acc.hardwareAuthBound)
                }
            )
        }
        val active = accounts.firstOrNull { it.profile.accountId == activeAccountId } ?: accounts.firstOrNull()
        val editor = prefs.edit()
            .putString(KEY_ACCOUNTS_JSON, arr.toString())
            .putString(KEY_ACTIVE_ACCOUNT_ID, active?.profile?.accountId.orEmpty())
            .remove(KEY_IV)
            .remove(KEY_CIPHERTEXT)
        if (active != null) {
            applyLegacyMirrorKeys(editor, active)
        }
        if (synchronousCommit) {
            editor.commit()
        } else {
            editor.apply()
        }
    }

    private fun applyLegacyMirrorKeys(editor: android.content.SharedPreferences.Editor, active: StoredVaultAccount) {
        val p = active.profile
        editor
            .putString(KEY_WALLET_NAME, p.walletName)
            .putString(KEY_PRIMARY_ADDR, p.primaryReceiveAddress)
            .putString(KEY_XPUB_HEX, p.accountPubKeyHex)
            .putInt(KEY_WORD_COUNT, p.wordCount)
            .putBoolean(KEY_HAS_PASSPHRASE, p.hasPassphrase)
            .putLong(KEY_CREATED_AT, p.createdAtMs)
            .putInt(KEY_NEXT_RECEIVE_IDX, p.nextUnusedReceiveIndex)
            .putInt(KEY_NEXT_CHANGE_IDX, p.nextUnusedChangeIndex)
            .putBoolean(KEY_BACKUP_VERIFIED, p.backupVerified)
            .putBoolean(KEY_BIOMETRIC_REQUIRED, p.biometricRequired)
            .putString(KEY_BTC_SEGWIT_ZPUB, p.btcSegwitZpub)
            .putString(KEY_BTC_NESTED_SEGWIT_YPUB, p.btcNestedSegwitYpub)
            .putString(KEY_BTC_PRIMARY_SEGWIT, p.primaryBtcSegwitAddress)
            .putString(KEY_BTC_PRIMARY_NESTED_SEGWIT, p.primaryBtcNestedSegwitAddress)
            .putString(KEY_BTC_PRIMARY_PUBKEY_HEX, p.primaryBtcSegwitPubKeyHex)
            .remove(KEY_IV)
            .remove(KEY_CIPHERTEXT)
    }

    private fun buildAccountAad(accountId: String, accountPubKeyHex: String): ByteArray {
        val canonical = "ml_vault_v2:${accountId.trim()}:${accountPubKeyHex.trim().lowercase(Locale.US)}"
        return canonical.toByteArray(Charsets.UTF_8)
    }

    internal fun buildKeyGenParameterSpec(
        alias: String = keyStoreAlias,
        preferStrongBox: Boolean = false,
        requireUserAuth: Boolean = false
    ): KeyGenParameterSpec {
        val builder = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .setUnlockedDeviceRequired(true)
        if (preferStrongBox) {
            builder.setIsStrongBoxBacked(true)
        }
        if (requireUserAuth) {
            builder.setUserAuthenticationRequired(true)
            builder.setInvalidatedByBiometricEnrollment(false)
            builder.setUserAuthenticationParameters(
                0,
                KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL
            )
        }
        return builder.build()
    }

    private fun generateKeystoreAesKey(
        alias: String,
        preferStrongBox: Boolean,
        requireUserAuth: Boolean
    ): SecretKey {
        val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        keyGen.init(
            buildKeyGenParameterSpec(
                alias = alias,
                preferStrongBox = preferStrongBox,
                requireUserAuth = requireUserAuth
            )
        )
        return keyGen.generateKey()
    }

    private fun getOrCreateSecretKey(
        alias: String = keyStoreAlias,
        requireUserAuth: Boolean = false
    ): SecretKey {
        keyProvider?.let { injected ->
            return injected.getOrCreateKey(alias = alias, requireUserAuth = requireUserAuth)
        }
        // Production builds strictly enforce Android Keystore (StrongBox preferred on API 28+);
        // fail closed if hardware-backed Android Keystore is unavailable.
        val ksResult = runCatching {
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val existing = ks.getKey(alias, null) as? SecretKey
            if (existing != null) return existing

            runCatching { generateKeystoreAesKey(alias = alias, preferStrongBox = true, requireUserAuth = requireUserAuth) }
                .getOrElse { generateKeystoreAesKey(alias = alias, preferStrongBox = false, requireUserAuth = requireUserAuth) }
        }
        return ksResult.getOrNull() ?: throw SecurityException(
            "Hardware-backed Android Keystore is unavailable; refusing to downgrade wallet encryption.",
            ksResult.exceptionOrNull()
        )
    }

    /**
     * Read-only Keystore lookup used strictly during decryption: NEVER generates or overwrites a
     * Keystore key when the expected alias is missing or transiently unavailable.
     */
    private fun getExistingSecretKey(alias: String = keyStoreAlias): SecretKey {
        keyProvider?.let { injected ->
            return injected.getExistingKeyOrNull(alias = alias)
                ?: throw SecurityException(
                    "Vault encryption key is missing or unavailable; refusing to generate a replacement key during decryption."
                )
        }
        val ksResult = runCatching {
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            ks.getKey(alias, null) as? SecretKey
        }
        return ksResult.getOrNull() ?: throw SecurityException(
            "Android Keystore encryption key is missing or temporarily unavailable; refusing to generate a replacement key during decryption.",
            ksResult.exceptionOrNull()
        )
    }

    private fun encryptPayload(
        plaintext: ByteArray,
        aad: ByteArray? = null,
        keyAlias: String = keyStoreAlias
    ): Pair<ByteArray, ByteArray> {
        val key = getOrCreateSecretKey(alias = keyAlias, requireUserAuth = false)
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        if (aad != null) {
            cipher.updateAAD(aad)
        }
        val ciphertext = cipher.doFinal(plaintext)
        return cipher.iv to ciphertext
    }

    private fun encryptWithUnlockedCipher(
        unlockedCipher: Cipher,
        plaintext: ByteArray,
        aad: ByteArray? = null
    ): Pair<ByteArray, ByteArray> {
        if (aad != null) {
            unlockedCipher.updateAAD(aad)
        }
        val ciphertext = unlockedCipher.doFinal(plaintext)
        val iv = unlockedCipher.iv
            ?: throw SecurityException("Authenticated encrypt cipher did not provide an AES-GCM IV.")
        return iv to ciphertext
    }

    private fun decryptPayload(
        iv: ByteArray,
        ciphertext: ByteArray,
        aad: ByteArray? = null,
        keyAlias: String = keyStoreAlias
    ): ByteArray {
        val key = getExistingSecretKey(alias = keyAlias)
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        if (aad != null) {
            cipher.updateAAD(aad)
        }
        return cipher.doFinal(ciphertext)
    }

    private fun decryptWithUnlockedCipher(
        unlockedCipher: Cipher,
        expectedIv: ByteArray,
        ciphertext: ByteArray,
        aad: ByteArray? = null
    ): ByteArray {
        val cipherIv = unlockedCipher.iv
        if (cipherIv == null || !cipherIv.contentEquals(expectedIv)) {
            throw SecurityException("Authenticated CryptoObject cipher IV does not match the active wallet account.")
        }
        if (aad != null) {
            unlockedCipher.updateAAD(aad)
        }
        return unlockedCipher.doFinal(ciphertext)
    }

    companion object {
        private val locksByPrefsName = ConcurrentHashMap<String, Any>()

        private fun lockForPrefs(prefsName: String): Any =
            locksByPrefsName.computeIfAbsent(prefsName) { Any() }

        const val POOL_PAYOUTS_PREFS_NAME = "ml_poolops_operator_payouts_vault_v1"
        const val POOL_PAYOUTS_KEYSTORE_ALIAS = "ml_poolops_operator_payouts_key_v1"
        const val COLD_DECOMM_PREFS_NAME = "ml_poolops_operator_cold_vault_v1"
        const val COLD_DECOMM_KEYSTORE_ALIAS = "ml_poolops_operator_cold_key_v1"

        fun validateDistinctRoleAddress(
            candidateAddress: String,
            mainWalletAddresses: Collection<String>,
            otherRoleAddress: String?
        ): String? {
            val clean = candidateAddress.trim()
            if (clean.isEmpty()) return null
            if (mainWalletAddresses.any { it.equals(clean, ignoreCase = true) }) {
                return "This recovery phrase matches an account in your Main Wallet. Use a separate wallet for Pool Operator roles so funds and keys never mix."
            }
            if (!otherRoleAddress.isNullOrBlank() && otherRoleAddress.equals(clean, ignoreCase = true)) {
                return "Pool Payouts and Cold Decommission must use separate wallets so your cold decommission key stays isolated from reward sweeps."
            }
            return null
        }

        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        internal const val DEFAULT_KEYSTORE_ALIAS = "ml_noncustodial_vault_v1"
        private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
        private const val CURRENT_AAD_VERSION = 2

        private const val PREFS_NAME = "ml_noncustodial_wallet_vault_v1"
        private const val KEY_ACCOUNTS_JSON = "vault_accounts_json_v2"
        private const val KEY_ACTIVE_ACCOUNT_ID = "vault_active_account_id_v2"
        private const val KEY_WALLET_NAME = "wallet_name"
        private const val KEY_PRIMARY_ADDR = "primary_receive_addr"
        private const val KEY_XPUB_HEX = "account_xpub_hex"
        private const val KEY_WORD_COUNT = "word_count"
        private const val KEY_HAS_PASSPHRASE = "has_passphrase"
        private const val KEY_CREATED_AT = "created_at_ms"
        private const val KEY_NEXT_RECEIVE_IDX = "next_receive_idx"
        private const val KEY_NEXT_CHANGE_IDX = "next_change_idx"
        private const val KEY_BACKUP_VERIFIED = "backup_verified"
        private const val KEY_BIOMETRIC_REQUIRED = "biometric_required"
        private const val KEY_IV = "enc_iv"
        private const val KEY_CIPHERTEXT = "enc_ct"
        private const val KEY_BTC_SEGWIT_ZPUB = "btc_segwit_zpub"
        private const val KEY_BTC_NESTED_SEGWIT_YPUB = "btc_nested_segwit_ypub"
        private const val KEY_BTC_PRIMARY_SEGWIT = "btc_primary_segwit_addr"
        private const val KEY_BTC_PRIMARY_NESTED_SEGWIT = "btc_primary_nested_segwit_addr"
        private const val KEY_BTC_PRIMARY_PUBKEY_HEX = "btc_primary_pubkey_hex"
    }
}

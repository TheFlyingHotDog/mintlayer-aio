package com.example.wallet

import android.app.KeyguardManager
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import javax.crypto.Cipher

/**
 * Fail-closed BiometricPrompt + Device Credential (PIN/Pattern/Password) gate for signing
 * transactions, revealing encrypted BIP-39 recovery phrases, and wiping/removing vault accounts.
 *
 * Security invariant: NEVER silently invokes `onSuccess()` when biometric hardware is busy,
 * unavailable, or unconfigured. Every path either completes OS authentication or fails closed.
 */
object BiometricAuthHelper {

    sealed class AuthGateDecision {
        data object PromptBiometricOrCredential : AuthGateDecision()
        data class FailClosed(val reason: String) : AuthGateDecision()
    }

    /**
     * P3-7: Never downgrades to `BIOMETRIC_WEAK` (Class 2) on API 24-29.
     *  - API 30+: `BIOMETRIC_STRONG or DEVICE_CREDENTIAL`.
     *  - API 24-29: `BIOMETRIC_STRONG` when strong biometrics are enrolled, otherwise `DEVICE_CREDENTIAL`
     *    (AndroidX forbids combining `BIOMETRIC_STRONG or DEVICE_CREDENTIAL` on API 28-29).
     */
    internal fun allowedAuthenticators(
        sdkInt: Int = Build.VERSION.SDK_INT,
        strongBiometricAvailable: Boolean = true
    ): Int {
        return if (sdkInt >= Build.VERSION_CODES.R) {
            BiometricManager.Authenticators.BIOMETRIC_STRONG or
                BiometricManager.Authenticators.DEVICE_CREDENTIAL
        } else if (strongBiometricAvailable) {
            BiometricManager.Authenticators.BIOMETRIC_STRONG
        } else {
            BiometricManager.Authenticators.DEVICE_CREDENTIAL
        }
    }

    private fun resolveRuntimeAuthenticators(context: Context): Pair<Int, Int> {
        val manager = BiometricManager.from(context)
        val auth = allowedAuthenticators(sdkInt = Build.VERSION.SDK_INT, strongBiometricAvailable = true)
        return auth to manager.canAuthenticate(auth)
    }

    internal fun cryptoAllowedAuthenticators(
        allowDeviceCredentialOnApi30Plus: Boolean = true,
        sdkInt: Int = Build.VERSION.SDK_INT
    ): Int {
        return if (sdkInt >= Build.VERSION_CODES.R && allowDeviceCredentialOnApi30Plus) {
            BiometricManager.Authenticators.BIOMETRIC_STRONG or
                BiometricManager.Authenticators.DEVICE_CREDENTIAL
        } else {
            BiometricManager.Authenticators.BIOMETRIC_STRONG
        }
    }

    fun isDeviceCredentialConfigured(context: Context): Boolean {
        val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        return km?.isDeviceSecure == true
    }

    fun canAuthenticate(context: Context): Boolean {
        val (_, status) = resolveRuntimeAuthenticators(context)
        return status == BiometricManager.BIOMETRIC_SUCCESS
    }

    fun canAuthenticateWithCryptoObject(
        context: Context,
        allowDeviceCredentialOnApi30Plus: Boolean = true
    ): Boolean {
        val manager = BiometricManager.from(context)
        val authenticators = cryptoAllowedAuthenticators(allowDeviceCredentialOnApi30Plus)
        return manager.canAuthenticate(authenticators) == BiometricManager.BIOMETRIC_SUCCESS
    }

    /**
     * Returns `true` when real hardware-backed `BiometricPrompt.CryptoObject` key binding should
     * be offered for vault creation or migration.
     */
    fun canOfferHardwareVaultBinding(
        context: Context,
        allowDeviceCredentialOnApi30Plus: Boolean = true
    ): Boolean {
        return canAuthenticateWithCryptoObject(
            context = context,
            allowDeviceCredentialOnApi30Plus = allowDeviceCredentialOnApi30Plus
        )
    }

    internal fun evaluateAuthGate(
        canAuthenticateStatus: Int,
        isDeviceSecure: Boolean
    ): AuthGateDecision {
        if (canAuthenticateStatus == BiometricManager.BIOMETRIC_SUCCESS) {
            return AuthGateDecision.PromptBiometricOrCredential
        }
        if (!isDeviceSecure) {
            return AuthGateDecision.FailClosed(
                "Set a device screen lock (PIN, pattern, or fingerprint) in Android Settings to protect and authorize wallet keys."
            )
        }
        if (canAuthenticateStatus == BiometricManager.BIOMETRIC_STATUS_UNKNOWN) {
            return AuthGateDecision.FailClosed(
                "Android could not verify biometric or screen-lock status. Confirm your device lock screen settings and try again."
            )
        }
        return AuthGateDecision.FailClosed(
            "Biometric or device credential authentication is temporarily unavailable. Unlock your phone and try again."
        )
    }

    internal fun evaluateCryptoAuthGate(
        canAuthenticateCryptoStatus: Int,
        isDeviceSecure: Boolean,
        sdkInt: Int = Build.VERSION.SDK_INT
    ): AuthGateDecision {
        if (canAuthenticateCryptoStatus == BiometricManager.BIOMETRIC_SUCCESS) {
            return AuthGateDecision.PromptBiometricOrCredential
        }
        if (!isDeviceSecure) {
            return AuthGateDecision.FailClosed(
                "Set a device screen lock (PIN, pattern, or fingerprint) in Android Settings to protect and authorize wallet keys."
            )
        }
        if (canAuthenticateCryptoStatus == BiometricManager.BIOMETRIC_STATUS_UNKNOWN) {
            return AuthGateDecision.FailClosed(
                "Android could not verify strong biometric or screen-lock status. Confirm your lock screen settings or unlock your phone and try again."
            )
        }
        if (sdkInt < Build.VERSION_CODES.R &&
            (canAuthenticateCryptoStatus == BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED ||
                canAuthenticateCryptoStatus == BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE)
        ) {
            return AuthGateDecision.FailClosed(
                "Enroll a strong biometric (fingerprint) in Android Settings to authorize hardware-bound CryptoObject keys on Android 10 or earlier."
            )
        }
        if (canAuthenticateCryptoStatus == BiometricManager.BIOMETRIC_ERROR_SECURITY_UPDATE_REQUIRED) {
            return AuthGateDecision.FailClosed(
                "A system security update is required before Android can authorize hardware-backed wallet keys."
            )
        }
        return AuthGateDecision.FailClosed(
            "Strong biometric or device credential authentication is temporarily unavailable. Unlock your phone and try again."
        )
    }

    fun findFragmentActivity(context: Context): FragmentActivity? {
        var cur: Context? = context
        while (cur is ContextWrapper) {
            if (cur is FragmentActivity) return cur
            cur = cur.baseContext
        }
        return null
    }

    fun authenticate(
        context: Context,
        title: String,
        subtitle: String,
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
        val activity = findFragmentActivity(context)
        if (activity == null) {
            onError("Biometric host activity unavailable.")
            return
        }
        val (authenticators, status) = resolveRuntimeAuthenticators(activity)
        val decision = evaluateAuthGate(
            canAuthenticateStatus = status,
            isDeviceSecure = isDeviceCredentialConfigured(activity)
        )
        if (decision is AuthGateDecision.FailClosed) {
            onError(decision.reason)
            return
        }

        val executor = ContextCompat.getMainExecutor(activity)
        val prompt = BiometricPrompt(
            activity,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    onSuccess()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    onError(errString.toString().ifBlank { "Authentication cancelled." })
                }

                override fun onAuthenticationFailed() {
                    // System prompt keeps listening until cancelled or max retries.
                }
            }
        )

        val promptBuilder = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setAllowedAuthenticators(authenticators)
        if ((authenticators and BiometricManager.Authenticators.DEVICE_CREDENTIAL) == 0) {
            promptBuilder.setNegativeButtonText("Cancel")
        }
        val promptInfo = promptBuilder.build()

        runCatching {
            prompt.authenticate(promptInfo)
        }.onFailure { err ->
            onError(err.message ?: "Unable to launch device authentication prompt.")
        }
    }

    /**
     * Hardware-enforced `BiometricPrompt.CryptoObject` authentication gate for Keystore-bound
     * encryption and decryption ciphers.
     *
     * Security invariants:
     *  - Never allows weak (Class 2) biometrics with a [BiometricPrompt.CryptoObject].
     *  - On API 30+, permits `BIOMETRIC_STRONG or DEVICE_CREDENTIAL` (matching Keystore
     *    `AUTH_BIOMETRIC_STRONG or AUTH_DEVICE_CREDENTIAL`) unless [allowDeviceCredentialOnApi30Plus]
     *    is false; on API 24–29 uses `BIOMETRIC_STRONG` with explicit negative Cancel button.
     *  - Fails closed if `onAuthenticationSucceeded` does not return an unlocked [Cipher] when a
     *    cipher-backed [cryptoObject] was requested.
     */
    fun authenticateWithCryptoObject(
        context: Context,
        title: String,
        subtitle: String,
        cryptoObject: BiometricPrompt.CryptoObject,
        allowDeviceCredentialOnApi30Plus: Boolean = true,
        onSuccess: (Cipher?) -> Unit,
        onError: (String) -> Unit
    ) {
        val activity = findFragmentActivity(context)
        if (activity == null) {
            onError("Biometric host activity unavailable.")
            return
        }
        val authenticators = cryptoAllowedAuthenticators(allowDeviceCredentialOnApi30Plus)
        val status = BiometricManager.from(activity).canAuthenticate(authenticators)
        val decision = evaluateCryptoAuthGate(
            canAuthenticateCryptoStatus = status,
            isDeviceSecure = isDeviceCredentialConfigured(activity)
        )
        if (decision is AuthGateDecision.FailClosed) {
            onError(decision.reason)
            return
        }

        val executor = ContextCompat.getMainExecutor(activity)
        val expectedCipher = cryptoObject.cipher != null
        val prompt = BiometricPrompt(
            activity,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    val unlockedCipher = result.cryptoObject?.cipher
                    if (expectedCipher && unlockedCipher == null) {
                        onError("Hardware authentication succeeded without returning an unlocked cryptographic cipher.")
                        return
                    }
                    onSuccess(unlockedCipher)
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    onError(errString.toString().ifBlank { "Authentication cancelled." })
                }

                override fun onAuthenticationFailed() {
                    // System prompt keeps listening until cancelled or max retries.
                }
            }
        )

        val promptBuilder = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setAllowedAuthenticators(authenticators)
        if ((authenticators and BiometricManager.Authenticators.DEVICE_CREDENTIAL) == 0) {
            promptBuilder.setNegativeButtonText("Cancel")
        }
        val promptInfo = promptBuilder.build()

        runCatching {
            prompt.authenticate(promptInfo, cryptoObject)
        }.onFailure { err ->
            onError(err.message ?: "Unable to launch cryptographic authentication prompt.")
        }
    }
}

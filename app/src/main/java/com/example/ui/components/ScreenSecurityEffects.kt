package com.example.ui.components

import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import android.os.SystemClock
import android.text.InputType
import android.util.Base64
import android.view.View
import android.view.inputmethod.EditorInfo
import androidx.biometric.BiometricPrompt
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import androidx.core.text.HtmlCompat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.io.File
import java.security.MessageDigest
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.crypto.Cipher

/**
 * Tracks whether `MainScreen` has already mounted the root-level global modal hosts
 * (`PoolOpsGlobalDialogsHost`, `StakingAndTxGlobalDialogsHost`) so nested `LazyColumn` hosts
 * never double-render dialogs while remaining self-contained in isolated UI tests (P1-19).
 */
val LocalGlobalModalsMounted = compositionLocalOf { false }

/**
 * Tracks active in-app BiometricPrompt / ConfirmDeviceCredentialActivity sessions so
 * `MainActivity.onStop()` does not tear down an in-flight signing/reveal sheet when the OS
 * PIN/Pattern credential activity briefly takes window focus — while closing the App Lock bypass
 * when the user backgrounds the app, switches tasks, locks the screen, or cancels the prompt
 * during an active session (P1-5).
 */
object InAppAuthPromptGuard {
    internal const val SAFETY_EXPIRY_MS = 60_000L
    private val activeCount = AtomicInteger(0)
    private val pendingLockAfterPrompt = AtomicBoolean(false)
    private val backgroundedDuringPrompt = AtomicBoolean(false)
    private val listenerLock = Any()
    private val deferredLockListeners = ArrayList<() -> Unit>()
    private val screenOffListeners = ArrayList<() -> Unit>()
    @Volatile
    private var lastStartElapsedMs: Long = 0L
    @Volatile
    internal var elapsedClockMs: () -> Long = { SystemClock.elapsedRealtime() }
    @Volatile
    internal var canOfferHardwareVaultBindingOverride: ((Context, Boolean) -> Boolean)? = null
    @Volatile
    internal var canAuthenticateOverride: ((Context) -> Boolean)? = null
    @Volatile
    internal var isDeviceCredentialConfiguredOverride: ((Context) -> Boolean)? = null
    @Volatile
    internal var authenticateGuardedOverrideForTests: ((onSuccess: () -> Unit, onError: (String) -> Unit) -> Unit)? = null

    fun addScreenOffListener(listener: () -> Unit) {
        synchronized(listenerLock) {
            if (screenOffListeners.none { it === listener }) {
                screenOffListeners.add(listener)
            }
        }
    }

    fun removeScreenOffListener(listener: () -> Unit) {
        synchronized(listenerLock) {
            screenOffListeners.removeAll { it === listener }
        }
    }

    private fun notifyScreenOffListeners() {
        val snapshot = synchronized(listenerLock) { screenOffListeners.toList() }
        snapshot.forEach { runCatching { it.invoke() } }
    }

    fun setDeferredLockListener(listener: (() -> Unit)?) {
        synchronized(listenerLock) {
            if (listener == null) {
                deferredLockListeners.clear()
            } else if (deferredLockListeners.none { it === listener }) {
                deferredLockListeners.add(listener)
            }
        }
    }

    fun clearDeferredLockListenerIfSame(listener: () -> Unit) {
        synchronized(listenerLock) {
            deferredLockListeners.removeAll { it === listener }
        }
    }

    fun begin() {
        lastStartElapsedMs = elapsedClockMs()
        activeCount.incrementAndGet()
    }

    fun end() {
        end(succeeded = false)
    }

    fun end(succeeded: Boolean) {
        val remaining = activeCount.updateAndGet { current -> (current - 1).coerceAtLeast(0) }
        if (remaining == 0) {
            val wasBackgrounded = backgroundedDuringPrompt.getAndSet(false)
            if (succeeded) {
                pendingLockAfterPrompt.set(false)
            } else if (wasBackgrounded || pendingLockAfterPrompt.get()) {
                pendingLockAfterPrompt.set(true)
                notifyDeferredLockListener()
            }
        }
    }

    fun isPromptActive(): Boolean {
        if (activeCount.get() <= 0) return false
        val elapsed = elapsedClockMs() - lastStartElapsedMs
        if (elapsed > SAFETY_EXPIRY_MS) {
            activeCount.set(0)
            if (backgroundedDuringPrompt.getAndSet(false) || pendingLockAfterPrompt.get()) {
                pendingLockAfterPrompt.set(true)
                notifyDeferredLockListener()
            }
            return false
        }
        return true
    }

    /**
     * Called when `MainActivity.onStop()` (or `ViewModel.lockAppIfEnabled()`) runs while App Lock
     * is enabled. Returns `true` if a biometric/credential prompt is currently active and locking
     * has been deferred until prompt dismissal/cancel or next resume; returns `false` if no prompt
     * is active (caller must engage App Lock immediately).
     */
    fun onHostStoppedWhileAppLockEnabled(): Boolean {
        if (isPromptActive()) {
            backgroundedDuringPrompt.set(true)
            pendingLockAfterPrompt.set(true)
            return true
        }
        return false
    }

    /**
     * Immediately cancels any active prompt grace window when the OS reports the screen turned off
     * or the device keyguard engaged, forcing immediate App Lock engagement.
     */
    fun forceCancelOnDeviceLock() {
        activeCount.set(0)
        backgroundedDuringPrompt.set(false)
        pendingLockAfterPrompt.set(true)
        notifyScreenOffListeners()
    }

    fun isPendingLockAfterPrompt(): Boolean {
        isPromptActive()
        return pendingLockAfterPrompt.get()
    }

    /**
     * Atomically consumes the deferred-lock flag once no prompt is active.
     * Returns `true` when the caller must engage App Lock immediately.
     */
    fun consumePendingLockAfterPrompt(): Boolean {
        if (isPromptActive()) return false
        return pendingLockAfterPrompt.getAndSet(false)
    }

    fun clearPendingLock() {
        pendingLockAfterPrompt.set(false)
        backgroundedDuringPrompt.set(false)
    }

    internal fun resetForTests(clock: () -> Long = { SystemClock.elapsedRealtime() }) {
        activeCount.set(0)
        pendingLockAfterPrompt.set(false)
        backgroundedDuringPrompt.set(false)
        lastStartElapsedMs = 0L
        synchronized(listenerLock) {
            deferredLockListeners.clear()
            screenOffListeners.clear()
        }
        elapsedClockMs = clock
        canOfferHardwareVaultBindingOverride = null
        canAuthenticateOverride = null
        isDeviceCredentialConfiguredOverride = null
        authenticateGuardedOverrideForTests = null
    }

    private fun notifyDeferredLockListener() {
        val snapshot = synchronized(listenerLock) { deferredLockListeners.toList() }
        snapshot.forEach { it.invoke() }
    }

    fun authenticateGuarded(
        context: Context,
        title: String,
        subtitle: String,
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
        begin()
        val finished = AtomicBoolean(false)
        fun finishOnce(succeeded: Boolean, action: () -> Unit) {
            if (finished.compareAndSet(false, true)) {
                end(succeeded = succeeded)
                action()
            }
        }
        try {
            val testOverride = authenticateGuardedOverrideForTests
            if (testOverride != null) {
                testOverride(
                    { finishOnce(succeeded = true, action = onSuccess) },
                    { err -> finishOnce(succeeded = false) { onError(err) } }
                )
                return
            }
            com.example.wallet.BiometricAuthHelper.authenticate(
                context = context,
                title = title,
                subtitle = subtitle,
                onSuccess = { finishOnce(succeeded = true, action = onSuccess) },
                onError = { err -> finishOnce(succeeded = false) { onError(err) } }
            )
        } catch (t: Throwable) {
            finishOnce(succeeded = false) { onError(t.message ?: "Authentication failed.") }
        }
    }

    fun authenticateWithCryptoObjectGuarded(
        context: Context,
        title: String,
        subtitle: String,
        cryptoObject: BiometricPrompt.CryptoObject,
        allowDeviceCredentialOnApi30Plus: Boolean = true,
        onSuccess: (Cipher?) -> Unit,
        onError: (String) -> Unit
    ) {
        begin()
        val finished = AtomicBoolean(false)
        fun finishOnce(succeeded: Boolean, action: () -> Unit) {
            if (finished.compareAndSet(false, true)) {
                end(succeeded = succeeded)
                action()
            }
        }
        try {
            com.example.wallet.BiometricAuthHelper.authenticateWithCryptoObject(
                context = context,
                title = title,
                subtitle = subtitle,
                cryptoObject = cryptoObject,
                allowDeviceCredentialOnApi30Plus = allowDeviceCredentialOnApi30Plus,
                onSuccess = { cipher -> finishOnce(succeeded = true) { onSuccess(cipher) } },
                onError = { err -> finishOnce(succeeded = false) { onError(err) } }
            )
        } catch (t: Throwable) {
            finishOnce(succeeded = false) { onError(t.message ?: "Authentication failed.") }
        }
    }

    /**
     * Unified guarded authentication entry point for signing transactions, revealing recovery
     * phrases, or decrypting any vault slot:
     *  - When [requiresHardwareCryptoObject] is `true`, prepares the vault's AES-GCM decrypt
     *    `Cipher` via [prepareDecryptCipher] and enforces hardware KeyMint `CryptoObject` unlock,
     *    failing closed if cipher preparation or hardware authentication fails.
     *  - When `false` (legacy non-hardware-bound vault), enforces standard fail-closed OS
     *    biometric/credential authentication and returns `null` for `unlockedCipher`.
     */
    fun authenticateForVaultOperationGuarded(
        context: Context,
        title: String,
        subtitle: String,
        requiresHardwareCryptoObject: Boolean,
        prepareDecryptCipher: () -> Result<com.example.wallet.PreparedVaultDecryptCipher>,
        allowDeviceCredentialOnApi30Plus: Boolean = true,
        onSuccess: (Cipher?) -> Unit,
        onError: (String) -> Unit
    ) {
        if (!requiresHardwareCryptoObject) {
            authenticateGuarded(
                context = context,
                title = title,
                subtitle = subtitle,
                onSuccess = { onSuccess(null) },
                onError = onError
            )
            return
        }
        val prepared = prepareDecryptCipher().getOrElse { err ->
            onError(err.message ?: "Unable to initialize hardware-protected wallet decryption cipher.")
            return
        }
        authenticateWithCryptoObjectGuarded(
            context = context,
            title = title,
            subtitle = subtitle,
            cryptoObject = prepared.toCryptoObject(),
            allowDeviceCredentialOnApi30Plus = allowDeviceCredentialOnApi30Plus,
            onSuccess = { unlockedCipher ->
                if (unlockedCipher == null) {
                    onError("Hardware authentication did not return an unlocked decryption cipher.")
                } else {
                    onSuccess(unlockedCipher)
                }
            },
            onError = onError
        )
    }

    /**
     * Unified guarded authentication entry point for creating, importing, or migrating a vault
     * slot to hardware user-authenticated Keystore (`setUserAuthenticationRequired(true)`):
     *  - When the device supports `BiometricPrompt.CryptoObject` binding, initializes the
     *    hardware-auth AES-GCM encrypt `Cipher` via [prepareEncryptCipher] and prompts the user
     *    with a `CryptoObject`. Fails closed if [prepareEncryptCipher] fails — NEVER silently
     *    downgrades to non-hardware encryption when hardware vault binding is supported.
     *  - On devices without hardware `CryptoObject` binding, requires standard OS authentication
     *    when configured; permits unauthenticated fallback ONLY when BOTH
     *    [allowUnauthenticatedFallbackWhenNoDeviceLock] is `true` AND the device has no screen
     *    lock configured (`!isDeviceCredentialConfigured`).
     */
    fun authenticateForVaultEncryptGuarded(
        context: Context,
        title: String,
        subtitle: String,
        prepareEncryptCipher: () -> Result<Cipher>,
        allowDeviceCredentialOnApi30Plus: Boolean = true,
        allowUnauthenticatedFallbackWhenNoDeviceLock: Boolean = false,
        onSuccess: (unlockedEncryptCipher: Cipher?, hardwareAuthEnabled: Boolean) -> Unit,
        onError: (String) -> Unit
    ) {
        val canOfferHw = canOfferHardwareVaultBindingOverride?.invoke(context, allowDeviceCredentialOnApi30Plus)
            ?: com.example.wallet.BiometricAuthHelper.canOfferHardwareVaultBinding(
                context = context,
                allowDeviceCredentialOnApi30Plus = allowDeviceCredentialOnApi30Plus
            )
        if (canOfferHw) {
            val encryptCipher = prepareEncryptCipher().getOrElse { err ->
                onError(
                    err.message?.takeIf { it.isNotBlank() }
                        ?: "Unable to initialize hardware-protected Keystore encryption cipher. Refusing to downgrade wallet encryption."
                )
                return
            }
            authenticateWithCryptoObjectGuarded(
                context = context,
                title = title,
                subtitle = subtitle,
                cryptoObject = BiometricPrompt.CryptoObject(encryptCipher),
                allowDeviceCredentialOnApi30Plus = allowDeviceCredentialOnApi30Plus,
                onSuccess = { unlocked ->
                    if (unlocked == null) {
                        onError("Hardware authentication did not return an unlocked encryption cipher.")
                    } else {
                        onSuccess(unlocked, true)
                    }
                },
                onError = onError
            )
            return
        }
        val canAuth = canAuthenticateOverride?.invoke(context)
            ?: com.example.wallet.BiometricAuthHelper.canAuthenticate(context)
        val deviceSecure = isDeviceCredentialConfiguredOverride?.invoke(context)
            ?: com.example.wallet.BiometricAuthHelper.isDeviceCredentialConfigured(context)
        if (canAuth) {
            authenticateGuarded(
                context = context,
                title = title,
                subtitle = subtitle,
                onSuccess = { onSuccess(null, false) },
                onError = onError
            )
        } else if (allowUnauthenticatedFallbackWhenNoDeviceLock && !deviceSecure) {
            onSuccess(null, false)
        } else if (deviceSecure) {
            onError("Device biometric or screen-lock authentication is temporarily unavailable. Unlock your phone and try again.")
        } else {
            onError("Set a device screen lock (PIN, pattern, or fingerprint) in Android Settings to enable hardware-protected wallet keys.")
        }
    }
}

/**
 * Applies IME incognito and no-suggestions flags directly to an [EditorInfo] for secret entry
 * fields (BIP-39 recovery phrases, passphrases, backup verification words, HTLC preimages).
 *
 * `TYPE_TEXT_FLAG_NO_SUGGESTIONS` is a `TYPE_CLASS_TEXT`-specific bitmask and is only ORed when
 * the input class is `TYPE_CLASS_TEXT` (or unset `TYPE_NULL`), avoiding flag pollution on numeric
 * fields rendered inside the same security scope.
 */
internal fun applySecretImeFlags(outAttributes: EditorInfo) {
    outAttributes.imeOptions = outAttributes.imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
    val inputClass = outAttributes.inputType and InputType.TYPE_MASK_CLASS
    if (outAttributes.inputType == InputType.TYPE_NULL || inputClass == InputType.TYPE_CLASS_TEXT) {
        outAttributes.inputType = outAttributes.inputType or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
    }
}

private data class AutofillOptOutState(
    val originalMode: Int,
    var refCount: Int
)

private object SecretAutofillOptOutRegistry {
    private val activeByView = WeakHashMap<View, AutofillOptOutState>()

    @Synchronized
    fun acquire(view: View) {
        val existing = activeByView[view]
        if (existing != null) {
            existing.refCount += 1
        } else {
            activeByView[view] = AutofillOptOutState(
                originalMode = view.importantForAutofill,
                refCount = 1
            )
        }
        view.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
    }

    @Synchronized
    fun release(view: View) {
        val existing = activeByView[view] ?: return
        existing.refCount -= 1
        if (existing.refCount <= 0) {
            activeByView.remove(view)
            view.importantForAutofill = existing.originalMode
        }
    }
}

/**
 * Wraps secret-bearing dialogs/sheets to:
 *  1. Opt the dialog view subtree out of Android Autofill (`IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS`),
 *     with per-view reference counting so nested scopes never prematurely restore autofill.
 *  2. Intercept Compose platform text input requests and enforce `IME_FLAG_NO_PERSONALIZED_LEARNING`
 *     plus `TYPE_TEXT_FLAG_NO_SUGGESTIONS` on every secret text input field.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun SecretInputSecurityScope(content: @Composable () -> Unit) {
    val view = LocalView.current
    DisposableEffect(view) {
        SecretAutofillOptOutRegistry.acquire(view)
        onDispose {
            SecretAutofillOptOutRegistry.release(view)
        }
    }
    InterceptPlatformTextInput(
        interceptor = { request, nextHandler ->
            val wrapped = PlatformTextInputMethodRequest { outAttributes ->
                val connection = request.createInputConnection(outAttributes)
                applySecretImeFlags(outAttributes)
                connection
            }
            nextHandler.startInputMethod(wrapped)
        },
        content = content
    )
}

/**
 * Lifecycle + `ACTION_SCREEN_OFF` observer for secret-bearing dialogs/sheets so backgrounding
 * (`ON_PAUSE`/`ON_STOP`) and device screen-off (`ACTION_SCREEN_OFF`, including during an active
 * `BiometricPrompt`) reliably mask or wipe secret state and cancel temporary paste grace windows.
 */
@Composable
fun SecretScreenLifecycleEffect(
    onPause: () -> Unit,
    onStop: () -> Unit = onPause,
    onScreenOff: () -> Unit = onStop
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val context = LocalContext.current
    val currentOnPause by rememberUpdatedState(onPause)
    val currentOnStop by rememberUpdatedState(onStop)
    val currentOnScreenOff by rememberUpdatedState(onScreenOff)

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> currentOnPause()
                Lifecycle.Event.ON_STOP -> currentOnStop()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)

        val guardListener: () -> Unit = { currentOnScreenOff() }
        InAppAuthPromptGuard.addScreenOffListener(guardListener)

        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (intent?.action == Intent.ACTION_SCREEN_OFF) {
                    currentOnScreenOff()
                }
            }
        }
        val appCtx = context.applicationContext
        val registered = runCatching {
            val filter = IntentFilter(Intent.ACTION_SCREEN_OFF)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                appCtx.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                appCtx.registerReceiver(receiver, filter)
            }
            true
        }.getOrDefault(false)

        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            InAppAuthPromptGuard.removeScreenOffListener(guardListener)
            if (registered) {
                runCatching { appCtx.unregisterReceiver(receiver) }
            }
        }
    }
}

/**
 * Immediately invokes [onBackground] whenever the host lifecycle enters `ON_PAUSE` or `ON_STOP`
 * (e.g., screen turns off, user switches apps, or an overlay interrupts), ensuring transiently
 * revealed recovery phrases or secret inputs do not remain in UI state while backgrounded.
 */
@Composable
fun ClearSecretsOnBackgroundEffect(onBackground: () -> Unit) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentCallback by rememberUpdatedState(onBackground)
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                currentCallback()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }
}

internal fun sanitizeClipboardText(raw: String): String {
    // Strip invisible Windows/browser formatting characters (UTF-8 BOM, zero-width spaces),
    // normalize CRLF/CR line endings and HTML/Unicode non-breaking spaces (&nbsp; / \u00A0, \u2007,
    // \u202F, \u3000) to ASCII spaces so Windows Phone Link / Edge / Electron clips parse cleanly
    // as addresses, URIs, mnemonics, and JSON, then trim outer whitespace.
    return raw
        .replace("\uFEFF", "")
        .replace("\u200B", "")
        .replace("\u200C", "")
        .replace("\u200D", "")
        .replace("\u2060", "")
        .replace("\r\n", "\n")
        .replace('\r', '\n')
        .replace('\u00A0', ' ')
        .replace('\u2007', ' ')
        .replace('\u202F', ' ')
        .replace('\u3000', ' ')
        .trim()
}

/**
 * Safely reads plain text from the Android system clipboard, guarding against empty `ClipData`
 * (`itemCount == 0`), HTML-only Windows Phone Link clips (`item.text == null && item.htmlText != null`),
 * rich HTML+URI clips, multi-item clips, invisible BOM/NBSP padding, and OEM binder exceptions.
 */
fun safeReadClipboardText(context: Context): String? {
    return runCatching {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return null
        val clip = cm.primaryClip ?: return null
        val count = clip.itemCount
        if (count <= 0) return null
        for (i in 0 until count) {
            val item = clip.getItemAt(i) ?: continue
            val plainText = item.text?.toString()?.let(::sanitizeClipboardText)
            if (!plainText.isNullOrEmpty()) return plainText
            val fromHtml = item.htmlText
                ?.takeIf { it.isNotBlank() }
                ?.let { html ->
                    runCatching {
                        HtmlCompat.fromHtml(html, HtmlCompat.FROM_HTML_MODE_LEGACY).toString()
                    }.getOrNull()
                }
                ?.let(::sanitizeClipboardText)
            if (!fromHtml.isNullOrEmpty()) return fromHtml
            val coerced = item.coerceToText(context)?.toString()?.let(::sanitizeClipboardText)
            if (!coerced.isNullOrEmpty()) return coerced
        }
        null
    }.getOrNull()
}

const val DEFAULT_SENSITIVE_CLIPBOARD_AUTO_CLEAR_MS = 45_000L

/**
 * Timed auto-clear manager for sensitive clipboard writes (P2-2).
 * Retains only a SHA-256 digest of the copied secret (never the plaintext secret on heap) and
 * re-checks the current clipboard content before wiping after [DEFAULT_SENSITIVE_CLIPBOARD_AUTO_CLEAR_MS]
 * so unrelated later user copies are never clobbered. Works across API 24–36 (including API 24–32
 * where `EXTRA_IS_SENSITIVE` is ignored by the OS).
 */
object SensitiveClipboardGuard {
    private const val PREFS_NAME = "ml_sensitive_clipboard_guard_v1"
    private const val KEY_DIGEST_B64 = "digest_sha256_b64"
    private const val KEY_EXPIRES_ELAPSED_MS = "expires_at_elapsed_ms"
    private const val KEY_EXPIRES_WALL_MS = "expires_at_wall_ms"
    private const val KEY_CLEAR_IN_BG = "clear_when_unreadable_in_bg"
    private const val KEY_BG_ATTEMPTED = "bg_clear_attempted"

    private data class TrackedClip(
        val token: Long,
        val digest: ByteArray,
        val expiresAtElapsedMs: Long,
        val expiresAtWallMs: Long,
        val runnable: Runnable?,
        val clearWhenUnreadableInBackground: Boolean,
        val backgroundClearAttempted: Boolean = false
    )

    private val lock = Any()
    private val generation = AtomicLong(0L)
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }
    private var activeTracked: TrackedClip? = null
    private var cachedAppContext: Context? = null
    private var activityResumed: Boolean = false
    private var windowFocused: Boolean = false

    @Volatile
    internal var elapsedClockMs: () -> Long = { SystemClock.elapsedRealtime() }

    @Volatile
    internal var wallClockMs: () -> Long = { System.currentTimeMillis() }

    @Volatile
    internal var sdkIntProvider: () -> Int = { Build.VERSION.SDK_INT }

    @Volatile
    internal var scheduleDelayed: (Long, Runnable) -> Unit = { delayMs, task ->
        mainHandler.postDelayed(task, delayMs)
    }

    @Volatile
    internal var cancelScheduled: (Runnable) -> Unit = { task ->
        mainHandler.removeCallbacks(task)
    }

    private fun persistTracked(context: Context, tracked: TrackedClip) {
        runCatching {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs.edit()
                .putString(KEY_DIGEST_B64, Base64.encodeToString(tracked.digest, Base64.NO_WRAP))
                .putLong(KEY_EXPIRES_ELAPSED_MS, tracked.expiresAtElapsedMs)
                .putLong(KEY_EXPIRES_WALL_MS, tracked.expiresAtWallMs)
                .putBoolean(KEY_CLEAR_IN_BG, tracked.clearWhenUnreadableInBackground)
                .putBoolean(KEY_BG_ATTEMPTED, tracked.backgroundClearAttempted)
                .commit()
        }
    }

    private fun clearPersisted(context: Context?) {
        val ctx = context ?: synchronized(lock) { cachedAppContext } ?: return
        runCatching {
            ctx.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .clear()
                .commit()
        }
    }

    private fun hydrateTrackedIfNeededLocked(context: Context): TrackedClip? {
        cachedAppContext = context.applicationContext
        activeTracked?.let { return it }
        val prefs = runCatching {
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        }.getOrNull() ?: return null
        val digestB64 = prefs.getString(KEY_DIGEST_B64, null)?.takeIf { it.isNotBlank() } ?: return null
        val digest = runCatching { Base64.decode(digestB64, Base64.NO_WRAP) }
            .getOrNull()
            ?.takeIf { it.size == 32 }
            ?: return null
        val expiresElapsed = prefs.getLong(KEY_EXPIRES_ELAPSED_MS, 0L)
        val expiresWall = prefs.getLong(KEY_EXPIRES_WALL_MS, 0L)
        val clearInBg = prefs.getBoolean(KEY_CLEAR_IN_BG, true)
        val bgAttempted = prefs.getBoolean(KEY_BG_ATTEMPTED, false)
        val hydrated = TrackedClip(
            token = generation.incrementAndGet(),
            digest = digest,
            expiresAtElapsedMs = expiresElapsed,
            expiresAtWallMs = expiresWall,
            runnable = null,
            clearWhenUnreadableInBackground = clearInBg,
            backgroundClearAttempted = bgAttempted
        )
        activeTracked = hydrated
        return hydrated
    }

    internal fun scheduleAutoClear(
        context: Context,
        secret: String,
        ttlMs: Long,
        clearWhenUnreadableInBackground: Boolean = true
    ) {
        if (ttlMs <= 0L) return
        val appCtx = context.applicationContext
        val digest = sha256(secret)
        val token = generation.incrementAndGet()
        val expiresAtElapsed = elapsedClockMs() + ttlMs
        val expiresAtWall = wallClockMs() + ttlMs
        val task = Runnable {
            val (focusedNow, resumedNow) = synchronized(lock) { windowFocused to activityResumed }
            clearIfMatching(
                context = appCtx,
                token = token,
                expectedDigest = digest,
                hasWindowFocus = focusedNow,
                allowBlindBackgroundClear = !focusedNow && !resumedNow
            )
        }
        val nextTracked = TrackedClip(
            token = token,
            digest = digest,
            expiresAtElapsedMs = expiresAtElapsed,
            expiresAtWallMs = expiresAtWall,
            runnable = task,
            clearWhenUnreadableInBackground = clearWhenUnreadableInBackground,
            backgroundClearAttempted = false
        )
        val previous = synchronized(lock) {
            cachedAppContext = appCtx
            val prev = activeTracked
            activeTracked = nextTracked
            prev
        }
        persistTracked(appCtx, nextTracked)
        previous?.runnable?.let { runCatching { cancelScheduled(it) } }
        runCatching { scheduleDelayed(ttlMs, task) }
    }

    /**
     * Cancels any armed sensitive clipboard wipe (e.g., when the app itself overwrites the
     * clipboard with non-sensitive public data like a receive address).
     */
    fun cancelPendingAutoClear(context: Context? = null) {
        val (previous, ctxToClear) = synchronized(lock) {
            if (context != null) cachedAppContext = context.applicationContext
            val prev = activeTracked
            activeTracked = null
            prev to (context ?: cachedAppContext)
        }
        clearPersisted(ctxToClear)
        previous?.runnable?.let { runCatching { cancelScheduled(it) } }
    }

    /**
     * Records Activity resume and runs a hash-verified check if window focus is already held.
     * Never blindly wipes an unreadable clipboard during `onResume()` before `onWindowFocusChanged(true)`
     * restores Android 10+ clipboard read access (prevents clobbering unrelated copies after OS
     * cached-app freezing).
     */
    fun onActivityResumed(context: Context, hasWindowFocus: Boolean) {
        synchronized(lock) {
            cachedAppContext = context.applicationContext
            activityResumed = true
            windowFocused = hasWindowFocus
        }
        clearExpiredIfNeeded(
            context = context,
            hasWindowFocus = hasWindowFocus,
            allowBlindBackgroundClear = false
        )
    }

    /**
     * Records window focus changes. When [hasFocus] becomes `true`, Android 10+ (API 29+) permits
     * reading `primaryClip` again so any expired secret undergoes a final SHA-256-verified sweep
     * (including persisted digests surviving process death).
     */
    fun onWindowFocusChanged(context: Context, hasFocus: Boolean) {
        synchronized(lock) {
            cachedAppContext = context.applicationContext
            windowFocused = hasFocus
        }
        if (hasFocus) {
            clearExpiredIfNeeded(
                context = context,
                hasWindowFocus = true,
                allowBlindBackgroundClear = false
            )
        }
    }

    /**
     * Records Activity stop (backgrounding). If an expired sensitive clip was deferred while
     * resumed without window focus (e.g., obscured by a system overlay), performs the one-shot
     * background clear now.
     */
    fun onActivityStopped(context: Context) {
        synchronized(lock) {
            cachedAppContext = context.applicationContext
            activityResumed = false
            windowFocused = false
        }
        clearExpiredIfNeeded(
            context = context,
            hasWindowFocus = false,
            allowBlindBackgroundClear = true
        )
    }

    /**
     * Re-checks any expired sensitive clipboard entry when the app returns to foreground or gains
     * window focus (`MainActivity.onWindowFocusChanged(true)`), verifying SHA-256 once Android 10+
     * permits reading `primaryClip` again. Survives process death by hydrating persisted SHA-256
     * digest + expiry metadata from private SharedPreferences.
     */
    fun clearExpiredIfNeeded(
        context: Context,
        hasWindowFocus: Boolean = false,
        allowBlindBackgroundClear: Boolean = false
    ) {
        val appCtx = context.applicationContext
        val snapshot = synchronized(lock) { hydrateTrackedIfNeededLocked(appCtx) } ?: return
        val nowElapsed = elapsedClockMs()
        val nowWall = wallClockMs()
        val isExpired = nowElapsed >= snapshot.expiresAtElapsedMs ||
            (snapshot.expiresAtWallMs > 0L && nowWall >= snapshot.expiresAtWallMs)
        if (isExpired) {
            clearIfMatching(
                context = appCtx,
                token = snapshot.token,
                expectedDigest = snapshot.digest,
                hasWindowFocus = hasWindowFocus,
                allowBlindBackgroundClear = allowBlindBackgroundClear
            )
        } else if (snapshot.runnable == null) {
            // Hydrated after process death BEFORE expiry: re-arm delayed auto-clear for the
            // remaining TTL so staying in foreground past expiry still sweeps the secret cleanly.
            val remainingElapsed = (snapshot.expiresAtElapsedMs - nowElapsed).coerceAtLeast(1L)
            val remainingMs = if (snapshot.expiresAtWallMs > 0L) {
                minOf(remainingElapsed, (snapshot.expiresAtWallMs - nowWall).coerceAtLeast(1L))
            } else {
                remainingElapsed
            }
            val token = snapshot.token
            val digest = snapshot.digest
            val task = Runnable {
                val (focusedNow, resumedNow) = synchronized(lock) { windowFocused to activityResumed }
                clearIfMatching(
                    context = appCtx,
                    token = token,
                    expectedDigest = digest,
                    hasWindowFocus = focusedNow,
                    allowBlindBackgroundClear = !focusedNow && !resumedNow
                )
            }
            val armed = synchronized(lock) {
                val current = activeTracked
                if (current != null && current.token == token && current.runnable == null) {
                    activeTracked = current.copy(runnable = task)
                    true
                } else {
                    false
                }
            }
            if (armed) {
                runCatching { scheduleDelayed(remainingMs, task) }
            }
        }
    }

    internal fun hasPendingAutoClear(): Boolean = synchronized(lock) { activeTracked != null }

    private fun wipeClipboard(cm: ClipboardManager): Boolean {
        val cleared = if (sdkIntProvider() >= Build.VERSION_CODES.P) {
            runCatching {
                cm.clearPrimaryClip()
                true
            }.getOrDefault(false)
        } else {
            false
        }
        if (cleared) return true
        return runCatching {
            val emptyClip = ClipData.newPlainText("", "")
            emptyClip.description.extras = buildSensitiveExtras()
            cm.setPrimaryClip(emptyClip)
            true
        }.getOrDefault(false)
    }

    internal fun clearIfMatching(
        context: Context,
        token: Long,
        expectedDigest: ByteArray,
        hasWindowFocus: Boolean = false,
        allowBlindBackgroundClear: Boolean = !hasWindowFocus
    ): Boolean {
        val currentTracked = synchronized(lock) {
            cachedAppContext = context.applicationContext
            activeTracked
        }
        if (currentTracked != null && currentTracked.token != token) {
            return false
        }
        return runCatching {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return false
            val clip = cm.primaryClip
            if (clip == null || clip.itemCount <= 0) {
                // If we currently have window focus (or are on API <= 28 where background reads are
                // not redacted), a null/empty primaryClip means the clipboard is already empty.
                if (hasWindowFocus || sdkIntProvider() < Build.VERSION_CODES.Q) {
                    var retired = false
                    synchronized(lock) {
                        if (activeTracked?.token == token) {
                            activeTracked = null
                            retired = true
                        }
                    }
                    if (retired) clearPersisted(context)
                    return false
                }
                // On Android 10+ (API 29+), background apps receive null from primaryClip even when
                // our copied secret is still on the clipboard. Only when genuinely backgrounded
                // (`allowBlindBackgroundClear == true`), invoke clearPrimaryClip() once at TTL expiry
                // while keeping tracked state for final hash-verified confirmation when
                // onWindowFocusChanged(true) regains clipboard read access. During onResume() before
                // window focus arrives, `allowBlindBackgroundClear == false` defers to
                // onWindowFocusChanged(true) so unrelated copies are never clobbered.
                val shouldAttemptBackgroundClear =
                    allowBlindBackgroundClear &&
                        currentTracked?.clearWhenUnreadableInBackground == true &&
                        !currentTracked.backgroundClearAttempted
                if (!shouldAttemptBackgroundClear) {
                    return false
                }
                val wiped = wipeClipboard(cm)
                val updated = synchronized(lock) {
                    val active = activeTracked
                    if (active != null && active.token == token) {
                        active.copy(backgroundClearAttempted = true).also { activeTracked = it }
                    } else null
                }
                if (updated != null) {
                    persistTracked(context, updated)
                }
                return wiped
            }
            val currentText = clip.getItemAt(0)?.coerceToText(context)?.toString()
            if (currentText != null && MessageDigest.isEqual(sha256(currentText), expectedDigest)) {
                val wiped = wipeClipboard(cm)
                var retired = false
                synchronized(lock) {
                    if (activeTracked?.token == token) {
                        activeTracked = null
                        retired = true
                    }
                }
                if (retired) clearPersisted(context)
                wiped
            } else {
                // User replaced clipboard with unrelated content; do NOT overwrite it.
                var retired = false
                synchronized(lock) {
                    if (activeTracked?.token == token) {
                        activeTracked = null
                        retired = true
                    }
                }
                if (retired) clearPersisted(context)
                false
            }
        }.getOrDefault(false)
    }

    internal fun simulateProcessDeathForTests() {
        val prev = synchronized(lock) {
            val p = activeTracked
            activeTracked = null
            activityResumed = false
            windowFocused = false
            p
        }
        prev?.runnable?.let { runCatching { cancelScheduled(it) } }
    }

    internal fun resetForTests(context: Context? = null) {
        val (prev, ctxToClear) = synchronized(lock) {
            val p = activeTracked
            val ctx = context ?: cachedAppContext
            activeTracked = null
            cachedAppContext = null
            activityResumed = false
            windowFocused = false
            p to ctx
        }
        clearPersisted(ctxToClear)
        prev?.runnable?.let { runCatching { cancelScheduled(it) } }
        elapsedClockMs = { SystemClock.elapsedRealtime() }
        wallClockMs = { System.currentTimeMillis() }
        sdkIntProvider = { Build.VERSION.SDK_INT }
        scheduleDelayed = { delayMs, task -> mainHandler.postDelayed(task, delayMs) }
        cancelScheduled = { task -> mainHandler.removeCallbacks(task) }
    }

    private fun sha256(value: String): ByteArray {
        val bytes = value.toByteArray(Charsets.UTF_8)
        return try {
            MessageDigest.getInstance("SHA-256").digest(bytes)
        } finally {
            bytes.fill(0)
        }
    }
}

private fun buildSensitiveExtras(): PersistableBundle = PersistableBundle().apply {
    val key = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ClipDescription.EXTRA_IS_SENSITIVE
    } else {
        "android.content.extra.IS_SENSITIVE"
    }
    putBoolean(key, true)
}

/**
 * Deletes any temporary QR pairing camera photos (`qr_capture_*.jpg`) in the FileProvider cache
 * directory immediately so sensitive pairing QR captures never linger on disk (P3-6).
 */
fun purgeTempQrCaptureFiles(context: Context, specificFilePath: String? = null): Int {
    var deletedCount = 0
    if (!specificFilePath.isNullOrBlank()) {
        runCatching {
            val specific = File(specificFilePath)
            if (specific.exists() && specific.isFile && specific.delete()) {
                deletedCount++
            }
        }
    }
    runCatching {
        val exportDir = File(context.applicationContext.cacheDir, "exports")
        exportDir.listFiles()?.forEach { f ->
            if (f.isFile && f.name.startsWith("qr_capture_") && f.name.endsWith(".jpg", ignoreCase = true)) {
                if (f.delete()) deletedCount++
            }
        }
    }
    return deletedCount
}

/**
 * Bounded, exception-safe plain-text clipboard writer that explicitly omits `EXTRA_IS_SENSITIVE`
 * so public identifiers, PoolOps watchlist JSON, alert reports, and unsigned transaction hex sync
 * reliably across Windows Phone Link without risking `TransactionTooLargeException` or binder crashes.
 * Optionally schedules a local timed auto-clear when [autoClearMs] > 0.
 */
fun copyPlainTextToClipboardSafe(
    context: Context,
    label: String,
    text: String,
    maxChars: Int = 512_000,
    autoClearMs: Long = 0L
): Boolean {
    if (text.length > maxChars) return false
    val copied = runCatching {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return false
        val clip = ClipData.newPlainText(label, text)
        cm.setPrimaryClip(clip)
        true
    }.getOrDefault(false)
    if (copied) {
        if (autoClearMs > 0L && text.isNotEmpty()) {
            SensitiveClipboardGuard.scheduleAutoClear(
                context = context,
                secret = text,
                ttlMs = autoClearMs,
                clearWhenUnreadableInBackground = false
            )
        } else {
            // Our own app just replaced the clipboard with non-sensitive text; disarm any
            // prior sensitive auto-clear timer so it never wipes this later public copy.
            SensitiveClipboardGuard.cancelPendingAutoClear(context)
        }
    }
    return copied
}

/**
 * Copies a cryptographic secret (such as an HTLC preimage) to the Android clipboard marked
 * sensitive (`EXTRA_IS_SENSITIVE = true`) and schedules a timed auto-clear (default 45s) that
 * re-checks clipboard contents before clearing so unrelated later copies are preserved (P2-2).
 */
fun copySensitiveToClipboard(
    context: Context,
    label: String,
    secret: String,
    autoClearMs: Long = DEFAULT_SENSITIVE_CLIPBOARD_AUTO_CLEAR_MS
) {
    copySensitiveToClipboardSafe(
        context = context,
        label = label,
        secret = secret,
        autoClearMs = autoClearMs
    )
}

/**
 * Bounded, exception-safe variant of [copySensitiveToClipboard] that prevents
 * `TransactionTooLargeException` on large payloads and schedules an automatic clipboard wipe
 * after [autoClearMs] ms (default 45s) across API 24–36.
 */
fun copySensitiveToClipboardSafe(
    context: Context,
    label: String,
    secret: String,
    maxChars: Int = 512_000,
    autoClearMs: Long = DEFAULT_SENSITIVE_CLIPBOARD_AUTO_CLEAR_MS
): Boolean {
    if (secret.length > maxChars) return false
    val copied = runCatching {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return false
        val clip = ClipData.newPlainText(label, secret)
        clip.description.extras = buildSensitiveExtras()
        cm.setPrimaryClip(clip)
        true
    }.getOrDefault(false)
    if (copied && autoClearMs > 0L && secret.isNotEmpty()) {
        SensitiveClipboardGuard.scheduleAutoClear(
            context = context,
            secret = secret,
            ttlMs = autoClearMs,
            clearWhenUnreadableInBackground = true
        )
    }
    return copied
}

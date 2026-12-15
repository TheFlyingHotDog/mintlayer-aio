package com.example.ui.components

import android.app.Activity
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import android.os.SystemClock
import android.view.Window
import android.view.WindowManager
import androidx.biometric.BiometricPrompt
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.local.AppPrivacyAndLockStore
import java.io.File
import java.security.MessageDigest
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.crypto.Cipher

/**
 * CompositionLocal propagating `SecureFlagPolicy.SecureOn` into modal bottom sheets and dialogs
 * whenever App Lock or Hide Balances privacy mode is enabled, because Android Dialog windows do
 * not inherit `FLAG_SECURE` from the host Activity window.
 */
val LocalSecureDialogPolicy = compositionLocalOf { SecureFlagPolicy.Inherit }

/**
 * CompositionLocal indicating whether opt-in Windows Phone Link Mode is active (default `false`).
 * When `true`, `SecureScreenEffect` and sensitive modal dialogs relax `FLAG_SECURE` so Windows
 * Phone Link screen mirroring renders visibly instead of a black screen.
 */
val LocalAllowScreenMirroring = compositionLocalOf { false }

/**
 * Resolves the effective [SecureFlagPolicy] for a sensitive dialog or bottom sheet.
 * Defaults to [SecureFlagPolicy.SecureOn]; relaxes to [SecureFlagPolicy.SecureOff] only when
 * opt-in Windows Phone Link Mode is enabled.
 */
@Composable
fun rememberSensitiveDialogSecurePolicy(requireSecure: Boolean = true): SecureFlagPolicy {
    val allowMirroring = LocalAllowScreenMirroring.current
    val basePolicy = LocalSecureDialogPolicy.current
    return when {
        allowMirroring -> SecureFlagPolicy.SecureOff
        requireSecure -> SecureFlagPolicy.SecureOn
        else -> basePolicy
    }
}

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
    @Volatile
    private var lastStartElapsedMs: Long = 0L
    @Volatile
    internal var elapsedClockMs: () -> Long = { SystemClock.elapsedRealtime() }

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
        }
        elapsedClockMs = clock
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
     *    with a `CryptoObject`. On success, returns `(unlockedEncryptCipher, true)`.
     *  - On devices without strong `CryptoObject` hardware (or if OEM KeyMint rejects user-auth
     *    keygen), falls back to standard OS authentication when configured (or skips hardware
     *    binding ONLY if [allowUnauthenticatedFallbackWhenNoDeviceLock] is explicitly `true` for
     *    brand-new vault creation on an unlocked emulator/device without PIN).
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
        if (com.example.wallet.BiometricAuthHelper.canOfferHardwareVaultBinding(
                context = context,
                allowDeviceCredentialOnApi30Plus = allowDeviceCredentialOnApi30Plus
            )
        ) {
            val encryptCipher = prepareEncryptCipher().getOrNull()
            if (encryptCipher != null) {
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
        }
        if (com.example.wallet.BiometricAuthHelper.canAuthenticate(context)) {
            authenticateGuarded(
                context = context,
                title = title,
                subtitle = subtitle,
                onSuccess = { onSuccess(null, false) },
                onError = onError
            )
        } else if (allowUnauthenticatedFallbackWhenNoDeviceLock) {
            onSuccess(null, false)
        } else {
            onError("Set a device screen lock (PIN, pattern, or fingerprint) in Android Settings to enable hardware-protected wallet keys.")
        }
    }
}

/**
 * Reference-counted `FLAG_SECURE` manager so overlapping sensitive dialogs or privacy states
 * never prematurely strip screenshot / screen-recording / Recents-thumbnail protection — AND
 * never strip a pre-existing `FLAG_SECURE` that was already set on the window before the first
 * `acquire()` (e.g. from `DialogProperties(securePolicy = SecureFlagPolicy.SecureOn)` or App Lock)
 * (P2-1).
 */
object WindowSecurityGuard {
    private data class WindowSecureState(
        val refCount: Int,
        val hadPreExistingSecureFlag: Boolean
    )

    private val windowStates = WeakHashMap<Window, WindowSecureState>()

    @Synchronized
    fun acquire(window: Window?) {
        if (window == null) return
        val existing = windowStates[window]
        if (existing == null) {
            val preExisting = ((window.attributes?.flags ?: 0) and WindowManager.LayoutParams.FLAG_SECURE) != 0
            windowStates[window] = WindowSecureState(
                refCount = 1,
                hadPreExistingSecureFlag = preExisting
            )
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            windowStates[window] = existing.copy(refCount = existing.refCount + 1)
        }
    }

    @Synchronized
    fun release(window: Window?) {
        if (window == null) return
        val existing = windowStates[window] ?: return
        val next = (existing.refCount - 1).coerceAtLeast(0)
        if (next == 0) {
            windowStates.remove(window)
            if (!existing.hadPreExistingSecureFlag) {
                window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        } else {
            windowStates[window] = existing.copy(refCount = next)
        }
    }

    @Synchronized
    internal fun resetForTests() {
        windowStates.clear()
    }

    fun findActivityWindow(context: Context): Window? {
        var cur: Context? = context
        while (cur is ContextWrapper) {
            if (cur is Activity) return cur.window
            cur = cur.baseContext
        }
        return null
    }
}

/**
 * Applies `WindowManager.LayoutParams.FLAG_SECURE` to both the current dialog window (if inside
 * a ModalBottomSheet/Dialog) and the host Activity window while [enabled] is true.
 */
@Composable
fun SecureScreenEffect(enabled: Boolean = true) {
    val context = LocalContext.current
    val view = LocalView.current
    val allowMirroring = LocalAllowScreenMirroring.current
    val effectiveEnabled = enabled && !allowMirroring
    DisposableEffect(effectiveEnabled, context, view) {
        val activityWindow = WindowSecurityGuard.findActivityWindow(context)
        val dialogWindow = generateSequence(view.parent) { it.parent }
            .filterIsInstance<DialogWindowProvider>()
            .firstOrNull()
            ?.window
            ?.takeIf { it !== activityWindow }
        if (effectiveEnabled) {
            WindowSecurityGuard.acquire(activityWindow)
            WindowSecurityGuard.acquire(dialogWindow)
        }
        onDispose {
            if (effectiveEnabled) {
                WindowSecurityGuard.release(dialogWindow)
                WindowSecurityGuard.release(activityWindow)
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

/**
 * Safely reads plain text from the Android system clipboard, guarding against empty `ClipData`
 * (`itemCount == 0`) and OEM binder exceptions.
 */
fun safeReadClipboardText(context: Context): String? {
    return runCatching {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return null
        val clip = cm.primaryClip ?: return null
        if (clip.itemCount <= 0) return null
        clip.getItemAt(0)?.coerceToText(context)?.toString()?.trim()?.takeIf { it.isNotEmpty() }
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
    private data class TrackedClip(
        val token: Long,
        val digest: ByteArray,
        val expiresAtElapsedMs: Long,
        val runnable: Runnable
    )

    private val lock = Any()
    private val generation = AtomicLong(0L)
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }
    private var activeTracked: TrackedClip? = null

    @Volatile
    internal var elapsedClockMs: () -> Long = { SystemClock.elapsedRealtime() }

    @Volatile
    internal var scheduleDelayed: (Long, Runnable) -> Unit = { delayMs, task ->
        mainHandler.postDelayed(task, delayMs)
    }

    @Volatile
    internal var cancelScheduled: (Runnable) -> Unit = { task ->
        mainHandler.removeCallbacks(task)
    }

    internal fun scheduleAutoClear(context: Context, secret: String, ttlMs: Long) {
        if (ttlMs <= 0L) return
        val appCtx = context.applicationContext
        val digest = sha256(secret)
        val token = generation.incrementAndGet()
        val expiresAt = elapsedClockMs() + ttlMs
        val task = Runnable {
            clearIfMatching(appCtx, token, digest)
        }
        val previous = synchronized(lock) {
            val prev = activeTracked
            activeTracked = TrackedClip(
                token = token,
                digest = digest,
                expiresAtElapsedMs = expiresAt,
                runnable = task
            )
            prev
        }
        previous?.let { runCatching { cancelScheduled(it.runnable) } }
        runCatching { scheduleDelayed(ttlMs, task) }
    }

    /**
     * Re-checks any expired sensitive clipboard entry when the app returns to foreground (e.g.
     * after the TTL elapsed while backgrounded on Android 10+ where background clipboard reads are blocked).
     */
    fun clearExpiredIfNeeded(context: Context) {
        val snapshot = synchronized(lock) { activeTracked } ?: return
        if (elapsedClockMs() >= snapshot.expiresAtElapsedMs) {
            clearIfMatching(context.applicationContext, snapshot.token, snapshot.digest)
        }
    }

    internal fun clearIfMatching(context: Context, token: Long, expectedDigest: ByteArray): Boolean {
        val currentTracked = synchronized(lock) { activeTracked }
        if (currentTracked != null && currentTracked.token != token) {
            return false
        }
        return runCatching {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return false
            val clip = cm.primaryClip
            if (clip == null || clip.itemCount <= 0) {
                // On API 29+, primaryClip may return null while backgrounded. Keep pending state
                // for clearExpiredIfNeeded() on next foreground resume without blindly wiping an
                // unreadable clipboard that may hold a newer unrelated copy.
                return false
            }
            val currentText = clip.getItemAt(0)?.coerceToText(context)?.toString()
            if (currentText != null && MessageDigest.isEqual(sha256(currentText), expectedDigest)) {
                val cleared = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    runCatching {
                        cm.clearPrimaryClip()
                        true
                    }.getOrDefault(false)
                } else {
                    false
                }
                if (!cleared) {
                    val emptyClip = ClipData.newPlainText("", "")
                    emptyClip.description.extras = buildSensitiveExtras()
                    cm.setPrimaryClip(emptyClip)
                }
                synchronized(lock) {
                    if (activeTracked?.token == token) {
                        activeTracked = null
                    }
                }
                true
            } else {
                // User replaced clipboard with unrelated content; do NOT overwrite it.
                synchronized(lock) {
                    if (activeTracked?.token == token) {
                        activeTracked = null
                    }
                }
                false
            }
        }.getOrDefault(false)
    }

    internal fun resetForTests() {
        val prev = synchronized(lock) {
            val p = activeTracked
            activeTracked = null
            p
        }
        prev?.let { runCatching { cancelScheduled(it.runnable) } }
        elapsedClockMs = { SystemClock.elapsedRealtime() }
        scheduleDelayed = { delayMs, task -> mainHandler.postDelayed(task, delayMs) }
        cancelScheduled = { task -> mainHandler.removeCallbacks(task) }
    }

    private fun sha256(value: String): ByteArray {
        return MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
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
    val allowPhoneLinkSync = AppPrivacyAndLockStore.isPhoneLinkModeEnabled(context)
    val copied = runCatching {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return false
        val clip = ClipData.newPlainText(label, secret)
        if (!allowPhoneLinkSync) {
            clip.description.extras = buildSensitiveExtras()
        }
        cm.setPrimaryClip(clip)
        true
    }.getOrDefault(false)
    if (copied && autoClearMs > 0L && secret.isNotEmpty()) {
        SensitiveClipboardGuard.scheduleAutoClear(context, secret, autoClearMs)
    }
    return copied
}

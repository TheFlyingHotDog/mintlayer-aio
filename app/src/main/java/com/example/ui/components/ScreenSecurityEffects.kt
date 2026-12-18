package com.example.ui.components

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import android.os.SystemClock
import androidx.biometric.BiometricPrompt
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
    private data class TrackedClip(
        val token: Long,
        val digest: ByteArray,
        val expiresAtElapsedMs: Long,
        val runnable: Runnable,
        val clearWhenUnreadableInBackground: Boolean,
        val backgroundClearAttempted: Boolean = false
    )

    private val lock = Any()
    private val generation = AtomicLong(0L)
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }
    private var activeTracked: TrackedClip? = null
    private var activityResumed: Boolean = false
    private var windowFocused: Boolean = false

    @Volatile
    internal var elapsedClockMs: () -> Long = { SystemClock.elapsedRealtime() }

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
        val expiresAt = elapsedClockMs() + ttlMs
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
        val previous = synchronized(lock) {
            val prev = activeTracked
            activeTracked = TrackedClip(
                token = token,
                digest = digest,
                expiresAtElapsedMs = expiresAt,
                runnable = task,
                clearWhenUnreadableInBackground = clearWhenUnreadableInBackground,
                backgroundClearAttempted = false
            )
            prev
        }
        previous?.let { runCatching { cancelScheduled(it.runnable) } }
        runCatching { scheduleDelayed(ttlMs, task) }
    }

    /**
     * Cancels any armed sensitive clipboard wipe (e.g., when the app itself overwrites the
     * clipboard with non-sensitive public data like a receive address).
     */
    fun cancelPendingAutoClear() {
        val previous = synchronized(lock) {
            val prev = activeTracked
            activeTracked = null
            prev
        }
        previous?.let { runCatching { cancelScheduled(it.runnable) } }
    }

    /**
     * Records Activity resume and runs a hash-verified check if window focus is already held.
     * Never blindly wipes an unreadable clipboard during `onResume()` before `onWindowFocusChanged(true)`
     * restores Android 10+ clipboard read access (prevents clobbering unrelated copies after OS
     * cached-app freezing).
     */
    fun onActivityResumed(context: Context, hasWindowFocus: Boolean) {
        synchronized(lock) {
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
     * reading `primaryClip` again so any expired secret undergoes a final SHA-256-verified sweep.
     */
    fun onWindowFocusChanged(context: Context, hasFocus: Boolean) {
        synchronized(lock) {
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
     * permits reading `primaryClip` again.
     */
    fun clearExpiredIfNeeded(
        context: Context,
        hasWindowFocus: Boolean = false,
        allowBlindBackgroundClear: Boolean = false
    ) {
        val snapshot = synchronized(lock) { activeTracked } ?: return
        if (elapsedClockMs() >= snapshot.expiresAtElapsedMs) {
            clearIfMatching(
                context = context.applicationContext,
                token = snapshot.token,
                expectedDigest = snapshot.digest,
                hasWindowFocus = hasWindowFocus,
                allowBlindBackgroundClear = allowBlindBackgroundClear
            )
        }
    }

    internal fun hasPendingAutoClear(): Boolean = synchronized(lock) { activeTracked != null }

    private fun wipeClipboard(cm: ClipboardManager): Boolean {
        val cleared = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && sdkIntProvider() >= Build.VERSION_CODES.P) {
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
        val currentTracked = synchronized(lock) { activeTracked }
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
                    synchronized(lock) {
                        if (activeTracked?.token == token) {
                            activeTracked = null
                        }
                    }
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
                synchronized(lock) {
                    val active = activeTracked
                    if (active != null && active.token == token) {
                        activeTracked = active.copy(backgroundClearAttempted = true)
                    }
                }
                return wiped
            }
            val currentText = clip.getItemAt(0)?.coerceToText(context)?.toString()
            if (currentText != null && MessageDigest.isEqual(sha256(currentText), expectedDigest)) {
                val wiped = wipeClipboard(cm)
                synchronized(lock) {
                    if (activeTracked?.token == token) {
                        activeTracked = null
                    }
                }
                wiped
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
            activityResumed = false
            windowFocused = false
            p
        }
        prev?.let { runCatching { cancelScheduled(it.runnable) } }
        elapsedClockMs = { SystemClock.elapsedRealtime() }
        sdkIntProvider = { Build.VERSION.SDK_INT }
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
            SensitiveClipboardGuard.cancelPendingAutoClear()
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

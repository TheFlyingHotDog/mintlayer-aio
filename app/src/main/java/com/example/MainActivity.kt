package com.example

import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.fragment.app.FragmentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.components.AppStabilityMonitor
import com.example.ui.components.InAppAuthPromptGuard
import com.example.ui.components.LocalSecureDialogPolicy
import com.example.ui.components.SensitiveClipboardGuard
import com.example.ui.components.purgeTempQrCaptureFiles
import com.example.ui.screens.MainScreen
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.effectiveIsLight
import com.example.ui.viewmodel.MintlayerSurveillanceViewModel
import com.example.worker.BackgroundAlertScheduler

/**
 * Guards privileged external deep links (`pair-poolops` and `sign-cold-decommission`) against
 * browser-triggered invocation and untrusted destination/callback parameter injection (P2-9).
 */
internal object PrivilegedDeepLinkGuard {
    const val MAX_PAIRING_URI_LENGTH = 8_192
    const val MAX_COLD_DECOMM_URI_LENGTH = 16_384
    private val ALLOWED_SCHEMES = setOf("mlsurveillance", "mintlayeraio")
    private val ALLOWED_COLD_DECOMM_PARAMS = setOf(
        "v",
        "pool_id",
        "unsigned_hex",
        "nonce",
        "broadcast_nonce"
    )

    fun isAllowedCustomScheme(uri: Uri?): Boolean {
        val scheme = uri?.scheme?.lowercase(java.util.Locale.US).orEmpty()
        return scheme in ALLOWED_SCHEMES
    }

    fun isRejectedBrowsableIntent(intent: Intent): Boolean {
        return intent.hasCategory(Intent.CATEGORY_BROWSABLE)
    }

    /**
     * Strips untrusted external destination (`output_address`, `destination`) and callback
     * (`callback_url`, `callback`) override parameters from external `sign-cold-decommission`
     * intents while preserving the pool ID, unsigned PTX hex, and broadcast nonce so Wave 1
     * Cold Decommission Vault anchoring remains strictly enforced.
     */
    fun sanitizeExternalColdDecommissionUri(uri: Uri): String {
        val builder = Uri.Builder()
            .scheme(uri.scheme?.lowercase(java.util.Locale.US) ?: "mintlayeraio")
            .authority(uri.host?.lowercase(java.util.Locale.US) ?: "sign-cold-decommission")
        for (name in uri.queryParameterNames) {
            if (name.lowercase(java.util.Locale.US) in ALLOWED_COLD_DECOMM_PARAMS) {
                val value = uri.getQueryParameter(name)
                if (!value.isNullOrBlank()) {
                    builder.appendQueryParameter(name, value)
                }
            }
        }
        return builder.build().toString()
    }
}

class MainActivity : FragmentActivity() {
    private val viewModel: MintlayerSurveillanceViewModel by viewModels()
    private val deferredLockCallback: () -> Unit = {
        runOnUiThread {
            if (viewModel.appLockEnabled.value && InAppAuthPromptGuard.consumePendingLockAfterPrompt()) {
                viewModel.lockAppIfEnabled()
            }
        }
    }
    private val screenOffReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: android.content.Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_SCREEN_OFF) {
                setAwaitingCameraCapture(false)
                purgeTempQrCaptureFiles(applicationContext)
                InAppAuthPromptGuard.forceCancelOnDeviceLock()
                if (viewModel.appLockEnabled.value) {
                    viewModel.lockAppIfEnabled()
                }
            }
        }
    }
    private var screenOffReceiverRegistered = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        InAppAuthPromptGuard.setDeferredLockListener(deferredLockCallback)
        runCatching {
            val filter = android.content.IntentFilter(Intent.ACTION_SCREEN_OFF)
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(screenOffReceiver, filter, android.content.Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                registerReceiver(screenOffReceiver, filter)
            }
            screenOffReceiverRegistered = true
        }
        purgeTempQrCaptureFiles(applicationContext)
        AppStabilityMonitor.install(applicationContext)
        BackgroundAlertScheduler.syncSchedule(applicationContext)
        val initialTheme = viewModel.notificationPreferences.value.visualTheme
        val initialSystemDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val initialIsLight = initialTheme.effectiveIsLight(initialSystemDark)
        val initialScrim = if (initialIsLight) {
            AndroidColor.parseColor("#FFFFFF")
        } else {
            AndroidColor.parseColor("#0D131F")
        }
        enableEdgeToEdge(
            statusBarStyle = if (initialIsLight) {
                SystemBarStyle.light(initialScrim, initialScrim)
            } else {
                SystemBarStyle.dark(initialScrim)
            },
            navigationBarStyle = if (initialIsLight) {
                SystemBarStyle.light(initialScrim, initialScrim)
            } else {
                SystemBarStyle.dark(initialScrim)
            }
        )
        setContent {
            val prefs by viewModel.notificationPreferences.collectAsStateWithLifecycle()
            // Collect isAppLocked directly (not lifecycle-suspended) so onStop() immediately renders
            // AppLockGateOverlay without a 1-frame unlocked flash on resume.
            val isAppLocked by viewModel.isAppLocked.collectAsState()
            val appLockEnabled by viewModel.appLockEnabled.collectAsStateWithLifecycle()
            val hideBalances by viewModel.hideBalances.collectAsStateWithLifecycle()
            val phoneLinkModeEnabled by viewModel.phoneLinkModeEnabled.collectAsStateWithLifecycle()
            val view = androidx.compose.ui.platform.LocalView.current
            val sysDark = (androidx.compose.ui.platform.LocalConfiguration.current.uiMode and
                Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
            val isLight = prefs.visualTheme.effectiveIsLight(sysDark)
            val secureDialogPolicy = when {
                phoneLinkModeEnabled -> SecureFlagPolicy.SecureOff
                isAppLocked || appLockEnabled || hideBalances -> SecureFlagPolicy.SecureOn
                else -> SecureFlagPolicy.Inherit
            }
            androidx.compose.runtime.SideEffect {
                androidx.core.view.WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = isLight
                    isAppearanceLightNavigationBars = isLight
                }
            }
            CompositionLocalProvider(
                com.example.ui.components.LocalAllowScreenMirroring provides phoneLinkModeEnabled,
                LocalSecureDialogPolicy provides secureDialogPolicy
            ) {
                com.example.ui.components.SecureScreenEffect(
                    enabled = isAppLocked || appLockEnabled || hideBalances
                )
                MyApplicationTheme(visualTheme = prefs.visualTheme) {
                    Surface(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(ObsidianBackground)
                            .windowInsetsPadding(WindowInsets.safeDrawing),
                        color = ObsidianBackground
                    ) {
                        if (isAppLocked) {
                            com.example.ui.components.AppLockGateOverlay(
                                onUnlocked = {
                                    InAppAuthPromptGuard.clearPendingLock()
                                    viewModel.unlockApp()
                                    viewModel.consumeDeferredLockedIntent()?.let { pending ->
                                        consumeAlertWalletIntent(pending)
                                    }
                                }
                            )
                        } else {
                            MainScreen(viewModel = viewModel)
                        }
                    }
                }
            }
        }
        consumeAlertWalletIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        AppStabilityMonitor.setForegroundActive(true)
    }

    override fun onResume() {
        super.onResume()
        AppStabilityMonitor.setForegroundActive(true)
        SensitiveClipboardGuard.clearExpiredIfNeeded(applicationContext)
        // P2-1: ActivityResult callbacks run before onResume(). If awaitingCameraCapture is still
        // set when resuming (e.g., user returned via Home/Recents/launcher or grace window expired),
        // clear the stale flag, purge temp QR captures, and enforce App Lock immediately.
        if (consumeStaleCameraCaptureOnResume()) {
            purgeTempQrCaptureFiles(applicationContext)
            if (viewModel.appLockEnabled.value) {
                viewModel.lockAppIfEnabled()
            }
        }
        if (viewModel.appLockEnabled.value && InAppAuthPromptGuard.consumePendingLockAfterPrompt()) {
            viewModel.lockAppIfEnabled()
        }
        viewModel.onAppForegrounded()
    }

    override fun onStop() {
        AppStabilityMonitor.setForegroundActive(false)
        if (!isChangingConfigurations) {
            val cameraInFlight = isAwaitingCameraCapture()
            if (!cameraInFlight) {
                purgeTempQrCaptureFiles(applicationContext)
            }
            if (viewModel.appLockEnabled.value) {
                val pm = getSystemService(android.content.Context.POWER_SERVICE) as? android.os.PowerManager
                val km = getSystemService(android.content.Context.KEYGUARD_SERVICE) as? android.app.KeyguardManager
                val screenOffOrLocked = (pm != null && !pm.isInteractive) || (km != null && km.isKeyguardLocked)
                if (screenOffOrLocked) {
                    setAwaitingCameraCapture(false)
                    purgeTempQrCaptureFiles(applicationContext)
                    InAppAuthPromptGuard.forceCancelOnDeviceLock()
                    viewModel.lockAppIfEnabled()
                } else if (!cameraInFlight && !InAppAuthPromptGuard.onHostStoppedWhileAppLockEnabled()) {
                    viewModel.lockAppIfEnabled()
                }
            }
        }
        super.onStop()
    }

    override fun onDestroy() {
        if (screenOffReceiverRegistered) {
            runCatching { unregisterReceiver(screenOffReceiver) }
            screenOffReceiverRegistered = false
        }
        InAppAuthPromptGuard.clearDeferredLockListenerIfSame(deferredLockCallback)
        super.onDestroy()
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        consumeAlertWalletIntent(intent)
    }

    private fun consumeAlertWalletIntent(intent: android.content.Intent?) {
        if (intent == null) return
        if ((intent.flags and android.content.Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0) {
            return
        }
        if (viewModel.isAppLocked.value) {
            val hasPayload = intent.data != null ||
                !intent.getStringExtra("alert_wallet_address").isNullOrBlank() ||
                intent.getBooleanExtra("open_alerts_tab", false)
            if (hasPayload) {
                viewModel.setDeferredLockedIntent(android.content.Intent(intent))
                intent.data = null
                intent.removeExtra("alert_wallet_address")
                intent.removeExtra("open_alerts_tab")
                return
            }
        }
        val deepLink = intent.data
        val validCustomScheme = PrivilegedDeepLinkGuard.isAllowedCustomScheme(deepLink)
        val isBrowsableExternal = PrivilegedDeepLinkGuard.isRejectedBrowsableIntent(intent)
        if (deepLink != null && validCustomScheme && deepLink.host.equals("pair-poolops", ignoreCase = true)) {
            val raw = deepLink.toString()
            intent.data = null
            if (!isBrowsableExternal && raw.length <= PrivilegedDeepLinkGuard.MAX_PAIRING_URI_LENGTH) {
                viewModel.receivePoolOpsPairingDeepLink(raw, fromExternalOrigin = true)
                viewModel.setNavIndex(2)
            }
            return
        }
        if (deepLink != null && validCustomScheme && deepLink.host.equals("sign-cold-decommission", ignoreCase = true)) {
            val raw = deepLink.toString()
            intent.data = null
            if (!isBrowsableExternal && raw.length <= PrivilegedDeepLinkGuard.MAX_COLD_DECOMM_URI_LENGTH) {
                // P2-9: Strip any untrusted external output_address / callback_url overrides and flag
                // external origin so the operator sees an explicit untrusted-origin confirmation banner.
                val sanitized = PrivilegedDeepLinkGuard.sanitizeExternalColdDecommissionUri(deepLink)
                viewModel.receivePoolOpsColdDecommissionDeepLink(sanitized, fromExternalOrigin = true)
                viewModel.setNavIndex(2)
            }
            return
        }
        val targetAddress = intent?.getStringExtra("alert_wallet_address")?.trim().orEmpty()
        if (targetAddress.isNotEmpty() && targetAddress.length <= 140) {
            intent?.removeExtra("alert_wallet_address")
            viewModel.inspectWallet(targetAddress)
            return
        }
        if (intent?.getBooleanExtra("open_alerts_tab", false) == true) {
            intent.removeExtra("open_alerts_tab")
            viewModel.setNavIndex(4)
        }
    }

    companion object {
        internal const val CAMERA_CAPTURE_LOCK_GRACE_MS = 120_000L
        private val awaitingCameraCapture = java.util.concurrent.atomic.AtomicBoolean(false)
        private val cameraCaptureStartedAtMs = java.util.concurrent.atomic.AtomicLong(0L)

        /**
         * Coordinates in-app OS Camera QR capture intents with [MainActivity.onStop] so launching
         * the camera while App Lock is enabled does not purge the active temp capture file or
         * prematurely trigger App Lock, while bounding the grace window with a monotonic TTL (P2-1).
         */
        fun setAwaitingCameraCapture(awaiting: Boolean, nowElapsedMs: Long = android.os.SystemClock.elapsedRealtime()) {
            if (awaiting) {
                cameraCaptureStartedAtMs.set(nowElapsedMs)
                awaitingCameraCapture.set(true)
            } else {
                awaitingCameraCapture.set(false)
                cameraCaptureStartedAtMs.set(0L)
            }
        }

        fun isAwaitingCameraCapture(nowElapsedMs: Long = android.os.SystemClock.elapsedRealtime()): Boolean {
            if (!awaitingCameraCapture.get()) return false
            val started = cameraCaptureStartedAtMs.get()
            val age = nowElapsedMs - started
            if (started <= 0L || age < 0L || age > CAMERA_CAPTURE_LOCK_GRACE_MS) {
                awaitingCameraCapture.set(false)
                cameraCaptureStartedAtMs.set(0L)
                return false
            }
            return true
        }

        /**
         * Called in `onResume()` after ActivityResult delivery: if `awaitingCameraCapture` is still
         * set (user returned via launcher/recents without completing the camera result or TTL elapsed),
         * atomically clears it and returns `true` so App Lock & temp file cleanup run immediately.
         */
        internal fun consumeStaleCameraCaptureOnResume(): Boolean {
            val wasSet = awaitingCameraCapture.getAndSet(false)
            cameraCaptureStartedAtMs.set(0L)
            return wasSet
        }
    }
}


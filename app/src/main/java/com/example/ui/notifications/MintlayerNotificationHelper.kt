package com.example.ui.notifications

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.data.local.AppPrivacyAndLockStore
import com.example.data.model.AlertTransactionType
import com.example.data.model.AppVisualTheme
import com.example.data.model.Bech32mDisplayMode
import com.example.data.model.CardDisplayMode
import com.example.data.model.ExchangeType
import com.example.data.model.MintlayerNetwork
import com.example.data.model.NetworkType
import com.example.data.model.NotificationPreferences
import com.example.data.model.SurveillanceAlert
import com.example.data.model.VolumeThresholdMode
import com.example.data.model.WalletLabelType
import com.example.data.model.WalletScopeMode
import com.example.ui.theme.ActiveVisualThemeState
import com.example.util.AppUpdateNotice
import java.util.Calendar
import java.util.UUID

data class QuietHoursConfig(
    val enabled: Boolean = false,
    val startHour: Int = 22,
    val endHour: Int = 7
)

object MintlayerNotificationHelper {
    private val nextNotificationId = java.util.concurrent.atomic.AtomicInteger(
        (((System.currentTimeMillis() / 1000L) % 500_000L).toInt() + 2000).coerceAtLeast(2000)
    )

    private const val PREFS_NAME = "mintlayer_phone_notification_prefs"
    private const val KEY_PHONE_ENABLED = "phone_notifications_enabled"
    private const val KEY_TRACKED_ONLY = "tracked_wallets_only"
    private const val KEY_MIN_AMOUNT_ML = "min_amount_ml_threshold"
    private const val KEY_MIN_AMOUNT_ML_BITS = "min_amount_ml_threshold_double_bits_v2"
    private const val KEY_VOL_THRESHOLD_ENABLED = "volume_threshold_enabled"
    private const val KEY_VOL_THRESHOLD_ML = "volume_threshold_ml"
    private const val KEY_VOL_THRESHOLD_ML_BITS = "volume_threshold_ml_double_bits_v2"
    private const val KEY_VOL_THRESHOLD_MODE = "volume_threshold_mode"
    private const val KEY_ENABLED_TYPES = "enabled_transaction_types"
    private const val KEY_SOUND_VIBRATE = "sound_and_vibrate"
    private const val KEY_CARD_DISPLAY_MODE = "card_display_mode"
    private const val KEY_PRICE_ALERT_ENABLED = "price_alert_enabled"
    private const val KEY_PRICE_TARGET_HIGH_USD = "price_target_high_usd"
    private const val KEY_PRICE_TARGET_HIGH_USD_BITS = "price_target_high_usd_double_bits_v2"
    private const val KEY_PRICE_TARGET_LOW_USD = "price_target_low_usd"
    private const val KEY_PRICE_TARGET_LOW_USD_BITS = "price_target_low_usd_double_bits_v2"
    private const val KEY_PRIMARY_WALLET_ADDRESS = "primary_wallet_address"
    private const val KEY_SMART_REFRESH_ENABLED = "smart_refresh_enabled"
    private const val KEY_BECH32M_DISPLAY_MODE = "bech32m_display_mode"
    private const val KEY_WALLET_SCOPE_MODE = "wallet_scope_mode"
    private const val KEY_FLOATING_MENU_X_FRACTION = "floating_menu_x_fraction"
    private const val KEY_FLOATING_MENU_Y_FRACTION = "floating_menu_y_fraction"
    private const val KEY_VISUAL_THEME = "visual_theme"
    private const val KEY_QUIET_HOURS_ENABLED = "quiet_hours_enabled_v1"
    private const val KEY_QUIET_HOURS_START_HOUR = "quiet_hours_start_hour_v1"
    private const val KEY_QUIET_HOURS_END_HOUR = "quiet_hours_end_hour_v1"

    const val REDACTED_PUBLIC_TITLE = "Mintlayer AIO Alert"
    const val REDACTED_PUBLIC_TEXT = "Unlock to view details"

    const val CHANNEL_ID_HIGH = "mintlayer_wallet_surveillance_high"
    const val CHANNEL_ID_SILENT = "mintlayer_wallet_surveillance_silent"
    const val CHANNEL_ID_BG_SOUND_VIBRATE = "mintlayer_onchain_bg_sound_vibrate"
    const val CHANNEL_ID_BG_SOUND_ONLY = "mintlayer_onchain_bg_sound_only"
    const val CHANNEL_ID_BG_VIBRATE_ONLY = "mintlayer_onchain_bg_vibrate_only"
    const val CHANNEL_ID_BG_SILENT = "mintlayer_onchain_bg_silent"
    const val CHANNEL_ID_APP_UPDATES = "mintlayer_aio_app_updates"
    const val APP_UPDATE_NOTIFICATION_ID = 900_220

    fun resolveBackgroundChannelId(soundEnabled: Boolean, vibrateEnabled: Boolean): String {
        return when {
            soundEnabled && vibrateEnabled -> CHANNEL_ID_BG_SOUND_VIBRATE
            soundEnabled && !vibrateEnabled -> CHANNEL_ID_BG_SOUND_ONLY
            !soundEnabled && vibrateEnabled -> CHANNEL_ID_BG_VIBRATE_ONLY
            else -> CHANNEL_ID_BG_SILENT
        }
    }

    fun ensureNotificationChannels(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return

            val highChannel = NotificationChannel(
                CHANNEL_ID_HIGH,
                "Tracked Wallet & Volume Threshold Alerts",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Real-time Mintlayer Mainnet notifications when transaction volume exceeds your threshold or tracked wallets move ML coins."
                enableVibration(true)
                lockscreenVisibility = Notification.VISIBILITY_PRIVATE
            }

            val silentChannel = NotificationChannel(
                CHANNEL_ID_SILENT,
                "Tracked Wallet Silent Alerts",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Quiet status-bar alerts for Mintlayer Mainnet wallet transactions and volume thresholds."
                enableVibration(false)
                setSound(null, null)
                lockscreenVisibility = Notification.VISIBILITY_PRIVATE
            }

            val bgSoundVibrate = NotificationChannel(
                CHANNEL_ID_BG_SOUND_VIBRATE,
                "Background On-Chain Alerts (Sound & Vibrate)",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Background wallet, staking, order, and network alerts with sound and vibration."
                enableVibration(true)
                lockscreenVisibility = Notification.VISIBILITY_PRIVATE
            }

            val bgSoundOnly = NotificationChannel(
                CHANNEL_ID_BG_SOUND_ONLY,
                "Background On-Chain Alerts (Sound Only)",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Background wallet, staking, order, and network alerts with sound and no vibration."
                enableVibration(false)
                lockscreenVisibility = Notification.VISIBILITY_PRIVATE
            }

            val bgVibrateOnly = NotificationChannel(
                CHANNEL_ID_BG_VIBRATE_ONLY,
                "Background On-Chain Alerts (Vibrate Only)",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Background wallet, staking, order, and network alerts with vibration and no sound."
                enableVibration(true)
                setSound(null, null)
                lockscreenVisibility = Notification.VISIBILITY_PRIVATE
            }

            val bgSilent = NotificationChannel(
                CHANNEL_ID_BG_SILENT,
                "Background On-Chain Alerts (Silent)",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Silent background status-bar alerts for on-chain rules."
                enableVibration(false)
                setSound(null, null)
                lockscreenVisibility = Notification.VISIBILITY_PRIVATE
            }

            val appUpdatesChannel = NotificationChannel(
                CHANNEL_ID_APP_UPDATES,
                "Mintlayer AIO App Updates",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Notifications when a new stable Mintlayer AIO release is published on GitHub."
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }

            manager.createNotificationChannel(highChannel)
            manager.createNotificationChannel(silentChannel)
            manager.createNotificationChannel(bgSoundVibrate)
            manager.createNotificationChannel(bgSoundOnly)
            manager.createNotificationChannel(bgVibrateOnly)
            manager.createNotificationChannel(bgSilent)
            manager.createNotificationChannel(appUpdatesChannel)
        }
    }

    fun hasNotificationPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private fun readDoublePref(
        sp: android.content.SharedPreferences,
        bitsKey: String,
        legacyFloatKey: String,
        defaultValue: Double
    ): Double {
        if (sp.contains(bitsKey)) {
            val decoded = Double.fromBits(sp.getLong(bitsKey, defaultValue.toRawBits()))
            if (decoded.isFinite()) return decoded
        }
        return if (sp.contains(legacyFloatKey)) {
            sp.getFloat(legacyFloatKey, defaultValue.toFloat()).toDouble()
        } else {
            defaultValue
        }
    }

    fun loadPreferences(context: Context): NotificationPreferences {
        val sp = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val phoneEnabled = sp.getBoolean(KEY_PHONE_ENABLED, true)
        val trackedOnly = sp.getBoolean(KEY_TRACKED_ONLY, true)
        val minAmount = readDoublePref(sp, KEY_MIN_AMOUNT_ML_BITS, KEY_MIN_AMOUNT_ML, 0.0)
        val volThresholdEnabled = sp.getBoolean(KEY_VOL_THRESHOLD_ENABLED, true)
        val volThresholdMl = readDoublePref(sp, KEY_VOL_THRESHOLD_ML_BITS, KEY_VOL_THRESHOLD_ML, 50_000.0)
        val volModeName = sp.getString(KEY_VOL_THRESHOLD_MODE, VolumeThresholdMode.SINGLE_TX_VOLUME.name)
        val volMode = VolumeThresholdMode.entries.firstOrNull { it.name == volModeName }
            ?: VolumeThresholdMode.SINGLE_TX_VOLUME
        val soundVibrate = sp.getBoolean(KEY_SOUND_VIBRATE, true)
        val displayModeName = sp.getString(KEY_CARD_DISPLAY_MODE, CardDisplayMode.RELAXED.name)
        val displayMode = CardDisplayMode.entries.firstOrNull { it.name == displayModeName }
            ?: CardDisplayMode.RELAXED
        val priceAlertEnabled = sp.getBoolean(KEY_PRICE_ALERT_ENABLED, false)
        val priceTargetHighUsd = readDoublePref(sp, KEY_PRICE_TARGET_HIGH_USD_BITS, KEY_PRICE_TARGET_HIGH_USD, 0.050)
        val priceTargetLowUsd = readDoublePref(sp, KEY_PRICE_TARGET_LOW_USD_BITS, KEY_PRICE_TARGET_LOW_USD, 0.015)
        val rawPrimary = sp.getString(KEY_PRIMARY_WALLET_ADDRESS, "")?.trim().orEmpty()
        val primaryWalletAddress = if (MintlayerNetwork.isLegacySyntheticPlaceholderAddress(rawPrimary)) {
            ""
        } else {
            rawPrimary
        }
        val smartRefreshEnabled = true
        val bech32mModeName = sp.getString(KEY_BECH32M_DISPLAY_MODE, Bech32mDisplayMode.FULL.name)
        val bech32mDisplayMode = Bech32mDisplayMode.entries.firstOrNull { it.name == bech32mModeName }
            ?: Bech32mDisplayMode.FULL
        val walletScopeName = sp.getString(KEY_WALLET_SCOPE_MODE, WalletScopeMode.HD_CLUSTER.name)
        val walletScopeMode = WalletScopeMode.entries.firstOrNull { it.name == walletScopeName }
            ?: WalletScopeMode.HD_CLUSTER
        val floatingMenuXFraction = sp.getFloat(
            KEY_FLOATING_MENU_X_FRACTION,
            NotificationPreferences.DEFAULT_FLOATING_MENU_X_FRACTION
        ).coerceIn(0f, 1f)
        val floatingMenuYFraction = sp.getFloat(
            KEY_FLOATING_MENU_Y_FRACTION,
            NotificationPreferences.DEFAULT_FLOATING_MENU_Y_FRACTION
        ).coerceIn(0f, 1f)
        val visualThemeName = sp.getString(KEY_VISUAL_THEME, AppVisualTheme.OLED_MINT_CHROME.name)
        val visualTheme = AppVisualTheme.entries.firstOrNull { it.name == visualThemeName }
            ?: when (visualThemeName) {
                "ALABASTER_RELIEF", "PORCELAIN_ATELIER" -> AppVisualTheme.PEARL_PORCELAIN_GLOSS
                "LIMESTONE_SOLID", "CHALK_MONOLITH" -> AppVisualTheme.DIAMOND_ICE_CRYSTAL
                "TACTILE_CERAMIC", "GLAZED_LINEN" -> AppVisualTheme.CLOUD_FROSTED_ALABASTER
                "CLEAN_LIGHT", "WARM_PAPER", "SOLAR_EDITORIAL" -> AppVisualTheme.SOLAR_QUARTZ_CHROME
                "OBSIDIAN_DEPTH", "SAPPHIRE_ATRIUM", "ABYSSAL_TRENCH" -> AppVisualTheme.ABYSSAL_SEA_GLASS
                "VELVET_CRIMSON" -> AppVisualTheme.RUBY_FACET_ICON
                "ASTRAL_NEBULA" -> AppVisualTheme.NEBULA_FROSTED_VIOLET
                "EMERALD_VAULT", "JADE_SANCTUM", "OBSIDIAN_LEDGER" -> AppVisualTheme.MINT_ENAMEL_ICON
                "SAPPHIRE_REACTOR" -> AppVisualTheme.MIDNIGHT_SAPPHIRE_GEL
                "VOLCANIC_CALDERA" -> AppVisualTheme.TOPAZ_SOLAR_GEM
                "ECLIPSE_CORONA", "ONYX_BRASS" -> AppVisualTheme.OLED_LIQUID_GOLD
                "NORD_FROST", "ARCTIC_NIGHTFALL" -> AppVisualTheme.ARCTIC_LIQUID_GLASS
                "TITANIUM_MONOLITH", "TUNGSTEN_FORGE", "SMOKED_TITANIUM" -> AppVisualTheme.TITANIUM_GLOSS_SHELL
                "KEVLAR_TACTICAL", "MATRIX", "PHOSPHOR_MATRIX" -> AppVisualTheme.CYBER_LIME_ENAMEL
                "CARBON_MATTE", "CARBON_IGNITION" -> AppVisualTheme.CRIMSON_SUPERCAR_GLOSS
                "COBALT_FOUNDRY", "IRONWORKS_NAVY", "COBALT_ANVIL" -> AppVisualTheme.COBALT_LACQUER_DOME
                "GRAPHITE_STEALTH" -> AppVisualTheme.SMOKED_QUARTZ_LENS
                "ANODIZED_BRONZE", "COPPER_ESPRESSO" -> AppVisualTheme.CHERRY_ESPRESSO_GLAZE
                "GRAPHITE_PRISM", "AMETHYST_ALLOY" -> AppVisualTheme.ULTRAVIOLET_VINYL
                "FOREST_CHRONO" -> AppVisualTheme.JADE_CERAMIC_GLOSS
                "MIDNIGHT_BORDEAUX" -> AppVisualTheme.BORDEAUX_WINE_CRYSTAL
                "PETROL_TURBINE" -> AppVisualTheme.HORIZON_TEAL_FROST
                "BASALT_CHISEL", "BASALT_PRISM" -> AppVisualTheme.RAINDROP_SLATE_GLASS
                "BRUTALIST", "SLATE_BUNKER", "AMBER_CRT", "CATHODE_AMBER" -> AppVisualTheme.AMBER_RESIN_CAPSULE
                "GLASSMORPHIC", "AURORA_FROSTGLASS" -> AppVisualTheme.AURORA_BOREALIS_PANE
                "SYNTHWAVE", "NEON_OUTRUN" -> AppVisualTheme.DRAGONFRUIT_NEON_GEM
                "PITCH_OLED_INFRARED" -> AppVisualTheme.OLED_INFRARED_GLASS
                "PITCH_OLED_MINT", "CYBER_TERMINAL" -> AppVisualTheme.OLED_MINT_CHROME
                else -> AppVisualTheme.OLED_MINT_CHROME
            }
        ActiveVisualThemeState.currentTheme = visualTheme

        val defaultSetNames = AlertTransactionType.entries.map { it.name }.toSet()
        val hasSavedTypes = sp.contains(KEY_ENABLED_TYPES)
        val savedNames = sp.getStringSet(KEY_ENABLED_TYPES, defaultSetNames) ?: defaultSetNames
        val enabledTypes = savedNames.mapNotNull { name ->
            AlertTransactionType.entries.firstOrNull { it.name == name }
        }.toSet().let { loaded ->
            val withVol = if (volThresholdEnabled) loaded + AlertTransactionType.VOLUME_THRESHOLD_EXCEEDED else loaded
            if (!hasSavedTypes) withVol + AlertTransactionType.NEW_EXCHANGE_LISTING else withVol
        }

        return NotificationPreferences(
            phoneNotificationsEnabled = phoneEnabled,
            trackedWalletsOnly = trackedOnly,
            minAmountMlThreshold = minAmount,
            volumeThresholdEnabled = volThresholdEnabled,
            volumeThresholdMl = volThresholdMl,
            volumeThresholdMode = volMode,
            enabledTransactionTypes = enabledTypes,
            soundAndVibrate = soundVibrate,
            cardDisplayMode = displayMode,
            priceAlertEnabled = priceAlertEnabled,
            priceTargetHighUsd = priceTargetHighUsd,
            priceTargetLowUsd = priceTargetLowUsd,
            primaryWalletAddress = primaryWalletAddress,
            smartRefreshEnabled = smartRefreshEnabled,
            bech32mDisplayMode = bech32mDisplayMode,
            walletScopeMode = walletScopeMode,
            floatingMenuXFraction = floatingMenuXFraction,
            floatingMenuYFraction = floatingMenuYFraction,
            visualTheme = visualTheme
        )
    }

    fun savePreferences(context: Context, prefs: NotificationPreferences) {
        ActiveVisualThemeState.currentTheme = prefs.visualTheme
        val sp = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        sp.edit()
            .putBoolean(KEY_PHONE_ENABLED, prefs.phoneNotificationsEnabled)
            .putBoolean(KEY_TRACKED_ONLY, prefs.trackedWalletsOnly)
            .putLong(KEY_MIN_AMOUNT_ML_BITS, prefs.minAmountMlThreshold.toRawBits())
            .putFloat(KEY_MIN_AMOUNT_ML, prefs.minAmountMlThreshold.toFloat())
            .putBoolean(KEY_VOL_THRESHOLD_ENABLED, prefs.volumeThresholdEnabled)
            .putLong(KEY_VOL_THRESHOLD_ML_BITS, prefs.volumeThresholdMl.toRawBits())
            .putFloat(KEY_VOL_THRESHOLD_ML, prefs.volumeThresholdMl.toFloat())
            .putString(KEY_VOL_THRESHOLD_MODE, prefs.volumeThresholdMode.name)
            .putStringSet(KEY_ENABLED_TYPES, prefs.enabledTransactionTypes.map { it.name }.toSet())
            .putBoolean(KEY_SOUND_VIBRATE, prefs.soundAndVibrate)
            .putString(KEY_CARD_DISPLAY_MODE, prefs.cardDisplayMode.name)
            .putBoolean(KEY_PRICE_ALERT_ENABLED, prefs.priceAlertEnabled)
            .putLong(KEY_PRICE_TARGET_HIGH_USD_BITS, prefs.priceTargetHighUsd.toRawBits())
            .putFloat(KEY_PRICE_TARGET_HIGH_USD, prefs.priceTargetHighUsd.toFloat())
            .putLong(KEY_PRICE_TARGET_LOW_USD_BITS, prefs.priceTargetLowUsd.toRawBits())
            .putFloat(KEY_PRICE_TARGET_LOW_USD, prefs.priceTargetLowUsd.toFloat())
            .putString(KEY_PRIMARY_WALLET_ADDRESS, prefs.primaryWalletAddress)
            .putBoolean(KEY_SMART_REFRESH_ENABLED, prefs.smartRefreshEnabled)
            .putString(KEY_BECH32M_DISPLAY_MODE, prefs.bech32mDisplayMode.name)
            .putString(KEY_WALLET_SCOPE_MODE, prefs.walletScopeMode.name)
            .putFloat(KEY_FLOATING_MENU_X_FRACTION, prefs.floatingMenuXFraction.coerceIn(0f, 1f))
            .putFloat(KEY_FLOATING_MENU_Y_FRACTION, prefs.floatingMenuYFraction.coerceIn(0f, 1f))
            .putString(KEY_VISUAL_THEME, prefs.visualTheme.name)
            .apply()
    }

    fun shouldSendPhoneNotification(
        alert: SurveillanceAlert,
        prefs: NotificationPreferences
    ): Boolean {
        if (!prefs.phoneNotificationsEnabled) return false
        if (!MintlayerNetwork.isMainnetAlert(alert)) return false

        // 1. User-Defined Transaction Volume Threshold Rule:
        // Whenever Volume Threshold Push Alerts are enabled and the alert represents a volume threshold breach
        // (or a single transaction exceeding the user's Single-Tx volume threshold), trigger push immediately.
        if (prefs.volumeThresholdEnabled && prefs.volumeThresholdMl > 0.0) {
            if (alert.transactionType == AlertTransactionType.VOLUME_THRESHOLD_EXCEEDED &&
                alert.amountMl >= prefs.volumeThresholdMl
            ) {
                return true
            }
            if (prefs.volumeThresholdMode == VolumeThresholdMode.SINGLE_TX_VOLUME &&
                alert.amountMl >= prefs.volumeThresholdMl
            ) {
                return true
            }
        }

        // 1b. Autonomous New On-Chain DEX Listing Rule (Global market event — not restricted to a single saved wallet):
        if (alert.transactionType == AlertTransactionType.NEW_EXCHANGE_LISTING &&
            AlertTransactionType.NEW_EXCHANGE_LISTING in prefs.enabledTransactionTypes
        ) {
            return true
        }

        // 1c. ML/USD Price Target Rule (Global market price alert — bypasses watchlist, minAmountMlThreshold & BUY/SELL toggles, P1-12):
        if (alert.transactionType == AlertTransactionType.PRICE_TARGET &&
            prefs.priceAlertEnabled
        ) {
            return true
        }

        // 2. Standard Per-Wallet & Category Notification Rules:
        if (prefs.trackedWalletsOnly && !alert.isSavedWallet && !alert.isSearchedWallet) return false
        if (alert.amountMl < prefs.minAmountMlThreshold) return false
        if (alert.transactionType !in prefs.enabledTransactionTypes) return false
        return true
    }

    fun loadQuietHoursConfig(context: Context): QuietHoursConfig {
        val sp = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return QuietHoursConfig(
            enabled = sp.getBoolean(KEY_QUIET_HOURS_ENABLED, false),
            startHour = sp.getInt(KEY_QUIET_HOURS_START_HOUR, 22).coerceIn(0, 23),
            endHour = sp.getInt(KEY_QUIET_HOURS_END_HOUR, 7).coerceIn(0, 23)
        )
    }

    fun saveQuietHoursConfig(context: Context, config: QuietHoursConfig) {
        val sp = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        sp.edit()
            .putBoolean(KEY_QUIET_HOURS_ENABLED, config.enabled)
            .putInt(KEY_QUIET_HOURS_START_HOUR, config.startHour.coerceIn(0, 23))
            .putInt(KEY_QUIET_HOURS_END_HOUR, config.endHour.coerceIn(0, 23))
            .apply()
    }

    fun isWithinQuietHours(config: QuietHoursConfig, hourOfDay: Int): Boolean {
        if (!config.enabled) return false
        val start = config.startHour.coerceIn(0, 23)
        val end = config.endHour.coerceIn(0, 23)
        val hour = hourOfDay.coerceIn(0, 23)
        if (start == end) return false
        return if (start < end) {
            hour in start until end
        } else {
            hour >= start || hour < end
        }
    }

    fun isInQuietHours(context: Context, nowMs: Long = System.currentTimeMillis()): Boolean {
        val cfg = loadQuietHoursConfig(context)
        if (!cfg.enabled) return false
        val cal = Calendar.getInstance().apply { timeInMillis = nowMs }
        return isWithinQuietHours(cfg, cal.get(Calendar.HOUR_OF_DAY))
    }

    fun shouldRedactNotificationContent(context: Context): Boolean {
        return AppPrivacyAndLockStore.isHideBalancesEnabled(context) ||
            AppPrivacyAndLockStore.isAppLockEnabled(context)
    }

    private fun buildRedactedPublicNotification(
        context: Context,
        channelId: String,
        priority: Int
    ): Notification {
        return NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle(REDACTED_PUBLIC_TITLE)
            .setContentText(REDACTED_PUBLIC_TEXT)
            .setPriority(priority)
            .setCategory(NotificationCompat.CATEGORY_EVENT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .build()
    }

    internal fun buildPhoneNotificationForAlert(
        context: Context,
        alert: SurveillanceAlert,
        prefs: NotificationPreferences,
        pendingIntent: PendingIntent? = null
    ): Notification {
        val channelId = if (prefs.soundAndVibrate) CHANNEL_ID_HIGH else CHANNEL_ID_SILENT
        val priority = if (prefs.soundAndVibrate) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT
        val redactBanner = shouldRedactNotificationContent(context)
        val publicVersion = buildRedactedPublicNotification(context, channelId, priority)

        val notifTitle: String
        val contentText: String
        val expandedBody: String

        if (redactBanner) {
            notifTitle = REDACTED_PUBLIC_TITLE
            contentText = "New on-chain alert — unlock to view details"
            expandedBody = "Privacy Mode or App Lock is active. Open and unlock Mintlayer AIO to view alert amounts, addresses, and details."
        } else {
            val scopeTag = when {
                alert.transactionType == AlertTransactionType.NEW_EXCHANGE_LISTING ->
                    "AUTO-DISCOVERED LISTING"
                alert.transactionType == AlertTransactionType.VOLUME_THRESHOLD_EXCEEDED ->
                    "THRESHOLD > ${String.format("%,.0f", prefs.volumeThresholdMl)} ML"
                alert.isSavedWallet -> "TRACKED WALLET"
                alert.isSearchedWallet -> "LIVE SEARCHED WALLET"
                else -> alert.walletLabel.shortLabel
            }
            notifTitle = "[${alert.transactionType.shortTag}] ${alert.title}"
            val amountFormatted = String.format("%,.2f", alert.amountMl)
            val usdFormatted = if (alert.totalUsd > 0.0) " ($${String.format("%,.2f", alert.totalUsd)} USD)" else ""
            contentText = "${alert.message} • ${alert.walletAddress}"
            expandedBody = buildString {
                appendLine(alert.message)
                appendLine("• Volume: $amountFormatted ML$usdFormatted")
                if (prefs.volumeThresholdEnabled && prefs.volumeThresholdMl > 0.0 && alert.amountMl >= prefs.volumeThresholdMl) {
                    val excessMl = (alert.amountMl - prefs.volumeThresholdMl).coerceAtLeast(0.0)
                    appendLine("• User Threshold: ${String.format("%,.0f", prefs.volumeThresholdMl)} ML (+${String.format("%,.0f", excessMl)} ML above limit)")
                }
                appendLine("• Category: ${alert.transactionType.displayName}")
                appendLine("• Wallet ($scopeTag): ${alert.walletAddress}")
                if (!alert.counterpartyAddress.isNullOrBlank()) {
                    appendLine("• Counterparty: ${alert.counterpartyAddress}")
                }
            }.trim()
        }

        return NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle(notifTitle)
            .setContentText(contentText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(expandedBody))
            .setPriority(priority)
            .setCategory(NotificationCompat.CATEGORY_EVENT)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion)
            .setAutoCancel(true)
            .apply { if (pendingIntent != null) setContentIntent(pendingIntent) }
            .build()
    }

    fun postPhoneNotificationForAlert(
        context: Context,
        alert: SurveillanceAlert,
        prefs: NotificationPreferences,
        forceBypassFilters: Boolean = false
    ): Boolean {
        if (!forceBypassFilters && !shouldSendPhoneNotification(alert, prefs)) {
            return false
        }
        if (!forceBypassFilters && isInQuietHours(context)) {
            return false
        }
        if (!hasNotificationPermission(context)) {
            return false
        }

        ensureNotificationChannels(context)

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("alert_wallet_address", alert.walletAddress)
        }
        val pendingIntentFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val notificationId = nextNotificationId.incrementAndGet()
        val pendingIntent = PendingIntent.getActivity(
            context,
            notificationId,
            intent,
            pendingIntentFlags
        )

        val notification = buildPhoneNotificationForAlert(
            context = context,
            alert = alert,
            prefs = prefs,
            pendingIntent = pendingIntent
        )

        return try {
            NotificationManagerCompat.from(context).notify(
                notificationId,
                notification
            )
            true
        } catch (_: SecurityException) {
            false
        } catch (_: Exception) {
            false
        }
    }

    internal fun buildBackgroundOnChainNotification(
        context: Context,
        categoryShortBadge: String,
        title: String,
        summary: String,
        targetIdentifier: String = "",
        soundEnabled: Boolean = true,
        vibrateEnabled: Boolean = true,
        pendingIntent: PendingIntent? = null
    ): Notification {
        val channelId = resolveBackgroundChannelId(soundEnabled = soundEnabled, vibrateEnabled = vibrateEnabled)
        val priority = when {
            soundEnabled -> NotificationCompat.PRIORITY_HIGH
            vibrateEnabled -> NotificationCompat.PRIORITY_DEFAULT
            else -> NotificationCompat.PRIORITY_LOW
        }
        val redactBanner = shouldRedactNotificationContent(context)
        val publicVersion = buildRedactedPublicNotification(context, channelId, priority)

        val fullTitle: String
        val contentText: String
        val expanded: String

        if (redactBanner) {
            fullTitle = REDACTED_PUBLIC_TITLE
            contentText = REDACTED_PUBLIC_TEXT
            expanded = "Privacy Mode or App Lock is active. Open and unlock Mintlayer AIO to view alert details."
        } else {
            fullTitle = "[$categoryShortBadge] $title"
            contentText = summary
            expanded = buildString {
                append(summary)
                if (targetIdentifier.isNotBlank()) {
                    append("\nTarget: ")
                    append(targetIdentifier)
                }
            }
        }

        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle(fullTitle)
            .setContentText(contentText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(expanded))
            .setPriority(priority)
            .setCategory(NotificationCompat.CATEGORY_EVENT)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion)
            .setAutoCancel(true)
            .apply { if (pendingIntent != null) setContentIntent(pendingIntent) }

        if (!soundEnabled) {
            builder.setSilent(!vibrateEnabled)
        }
        return builder.build()
    }

    fun postBackgroundOnChainAlert(
        context: Context,
        categoryShortBadge: String,
        title: String,
        summary: String,
        targetIdentifier: String = "",
        soundEnabled: Boolean = true,
        vibrateEnabled: Boolean = true
    ): Boolean {
        if (!hasNotificationPermission(context)) {
            return false
        }
        ensureNotificationChannels(context)

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            val lowerTarget = targetIdentifier.lowercase(java.util.Locale.US)
            if (lowerTarget.startsWith("mtc1") ||
                lowerTarget.startsWith("mptc1") ||
                lowerTarget.startsWith("mmtc1") ||
                lowerTarget.startsWith("mstc1") ||
                lowerTarget.startsWith("mpkc1") ||
                lowerTarget.startsWith("mshc1") ||
                lowerTarget.startsWith("mdelg1") ||
                lowerTarget.startsWith("mpool1")
            ) {
                putExtra("alert_wallet_address", targetIdentifier)
            } else {
                putExtra("open_alerts_tab", true)
            }
        }
        val pendingIntentFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val notificationId = nextNotificationId.incrementAndGet()
        val pendingIntent = PendingIntent.getActivity(
            context,
            notificationId,
            intent,
            pendingIntentFlags
        )

        val notification = buildBackgroundOnChainNotification(
            context = context,
            categoryShortBadge = categoryShortBadge,
            title = title,
            summary = summary,
            targetIdentifier = targetIdentifier,
            soundEnabled = soundEnabled,
            vibrateEnabled = vibrateEnabled,
            pendingIntent = pendingIntent
        )

        return try {
            NotificationManagerCompat.from(context).notify(notificationId, notification)
            true
        } catch (_: SecurityException) {
            false
        } catch (_: Exception) {
            false
        }
    }

    internal fun buildAppUpdateNotification(
        context: Context,
        notice: AppUpdateNotice,
        pendingIntent: PendingIntent? = null
    ): Notification {
        val title = "Mintlayer AIO ${notice.latestVersionTag} Available"
        val content = notice.summary.ifBlank {
            "Tap to inspect release notes and update directly or via GitHub."
        }
        val expanded = buildString {
            append(content)
            if (notice.installedVersion.isNotBlank()) {
                append("\nInstalled: ")
                append(notice.installedVersion)
            }
        }
        return NotificationCompat.Builder(context, CHANNEL_ID_APP_UPDATES)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(title)
            .setContentText(content)
            .setStyle(NotificationCompat.BigTextStyle().bigText(expanded))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_EVENT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .apply { if (pendingIntent != null) setContentIntent(pendingIntent) }
            .build()
    }

    fun postAppUpdateNotification(
        context: Context,
        notice: AppUpdateNotice
    ): Boolean {
        if (!hasNotificationPermission(context)) {
            return false
        }
        ensureNotificationChannels(context)

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_OPEN_APP_UPDATE_DIALOG, true)
        }
        val pendingIntentFlags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val notificationId = APP_UPDATE_NOTIFICATION_ID
        val pendingIntent = PendingIntent.getActivity(
            context,
            notificationId,
            intent,
            pendingIntentFlags
        )

        val notification = buildAppUpdateNotification(
            context = context,
            notice = notice,
            pendingIntent = pendingIntent
        )
        return try {
            NotificationManagerCompat.from(context).notify(notificationId, notification)
            true
        } catch (_: SecurityException) {
            false
        } catch (_: Exception) {
            false
        }
    }

    fun cancelAppUpdateNotification(context: Context) {
        runCatching { NotificationManagerCompat.from(context).cancel(APP_UPDATE_NOTIFICATION_ID) }
    }

    fun buildSampleTestAlert(
        walletAddress: String,
        transactionType: AlertTransactionType,
        currentPrice: Double,
        volumeThresholdMl: Double = 50_000.0,
        volumeThresholdMode: VolumeThresholdMode = VolumeThresholdMode.SINGLE_TX_VOLUME
    ): SurveillanceAlert {
        val cleanAddr = walletAddress.trim().ifBlank { "Unconfigured Wallet (Test Alert)" }
        val baseAmount = if (transactionType == AlertTransactionType.VOLUME_THRESHOLD_EXCEEDED) {
            (volumeThresholdMl * 1.35).coerceAtLeast(65_000.0)
        } else {
            48_500.0
        }
        val usd = baseAmount * currentPrice.coerceAtLeast(0.004)
        val (title, msg, ex, isWithdrawal, counterparty) = when (transactionType) {
            AlertTransactionType.SENDING_TO_EXCHANGE -> Quintuple<String, String, ExchangeType?, Boolean, String?>(
                "Diagnostic Test: Venue Deposit Notification",
                "Test alert for 48,500 ML ($${String.format("%,.2f", usd)}) sent from $cleanAddr",
                ExchangeType.MINTLAYER_DEX,
                false,
                null
            )
            AlertTransactionType.WITHDRAWING_FROM_EXCHANGE -> Quintuple(
                "Diagnostic Test: Self-Custody Receipt",
                "Test alert for 48,500 ML ($${String.format("%,.2f", usd)}) received into $cleanAddr",
                ExchangeType.MINTLAYER_DEX,
                true,
                null
            )
            AlertTransactionType.BUYING_COINS -> Quintuple(
                "Diagnostic Test: Native DEX BUY Fill",
                "Test alert for +48,500 ML ($${String.format("%,.2f", usd)}) @ $${String.format("%.5f", currentPrice)} on Mintlayer Native DEX (mordr1)",
                ExchangeType.MINTLAYER_DEX,
                false,
                null
            )
            AlertTransactionType.SELLING_COINS -> Quintuple(
                "Diagnostic Test: Native DEX SELL Fill",
                "Test alert for -48,500 ML ($${String.format("%,.2f", usd)}) @ $${String.format("%.5f", currentPrice)} on Mintlayer Native DEX (mordr1)",
                ExchangeType.MINTLAYER_DEX,
                false,
                null
            )
            AlertTransactionType.STAKING_OR_DELEGATION -> Quintuple(
                "Diagnostic Test: Staking Pool Delegation",
                "Test alert for 48,500 ML ($${String.format("%,.2f", usd)}) delegated from $cleanAddr",
                null,
                true,
                null
            )
            AlertTransactionType.WALLET_TO_WALLET_TRANSFER -> Quintuple(
                "Diagnostic Test: P2P UTXO Transfer",
                "Test alert for 48,500 ML ($${String.format("%,.2f", usd)}) transferred involving $cleanAddr",
                null,
                true,
                null
            )
            AlertTransactionType.HTLC_ATOMIC_SWAP -> Quintuple(
                "Diagnostic Test: On-Chain HTLC Order",
                "Test alert for 48,500 ML ($${String.format("%,.2f", usd)}) On-Chain HTLC Order settlement",
                ExchangeType.MINTLAYER_DEX,
                false,
                null
            )
            AlertTransactionType.VOLUME_THRESHOLD_EXCEEDED -> Quintuple(
                "Volume Threshold Exceeded (> ${String.format("%,.0f", volumeThresholdMl)} ML)",
                "${volumeThresholdMode.displayName} reached ${String.format("%,.0f", baseAmount)} ML ($${String.format("%,.2f", usd)}), exceeding your ${String.format("%,.0f", volumeThresholdMl)} ML threshold by +${String.format("%,.0f", (baseAmount - volumeThresholdMl).coerceAtLeast(0.0))} ML",
                ExchangeType.MINTLAYER_DEX,
                false,
                null
            )
            AlertTransactionType.NEW_EXCHANGE_LISTING -> Quintuple(
                "New On-Chain DEX Market: Mintlayer DEX (ML/BTC)",
                "Auto-discovered verified Mintlayer DEX (mordr1) pair @ $${String.format("%.5f", currentPrice)} ($${String.format("%,.0f", usd)} 24h liquidity). Added to Radar, Intel & Charts.",
                ExchangeType.MINTLAYER_DEX,
                false,
                null
            )
            AlertTransactionType.PRICE_TARGET -> Quintuple(
                "Diagnostic Test: ML/USD Price Target Reached ($${String.format(java.util.Locale.US, "%.4f", currentPrice)})",
                "Mintlayer spot price crossed your configured ML/USD alert target.",
                ExchangeType.MINTLAYER_DEX,
                false,
                null
            )
        }

        return SurveillanceAlert(
            id = "test_alert_${UUID.randomUUID()}",
            timestamp = System.currentTimeMillis(),
            title = title,
            message = msg,
            walletAddress = cleanAddr,
            walletLabel = WalletLabelType.RETAIL,
            amountMl = baseAmount,
            totalUsd = usd,
            exchange = ex,
            isWithdrawal = isWithdrawal,
            isSavedWallet = true,
            isSearchedWallet = true,
            transactionType = transactionType,
            counterpartyAddress = counterparty,
            network = NetworkType.MAINNET
        )
    }

    private data class Quintuple<A, B, C, D, E>(
        val first: A,
        val second: B,
        val third: C,
        val fourth: D,
        val fifth: E
    )
}


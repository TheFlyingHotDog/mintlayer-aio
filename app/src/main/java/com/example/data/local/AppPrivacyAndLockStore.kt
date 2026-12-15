package com.example.data.local

import android.content.Context

/**
 * Persists local privacy UX preferences for Mintlayer AIO:
 *  - [isHideBalancesEnabled]: Masks ML, BTC, and USD amounts with `•••••` across the Wallet UI.
 *  - [isAppLockEnabled]: Locks the app on launch / background resume using Android BiometricPrompt
 *    (fingerprint, face, or device PIN/pattern).
 *  - [isPhoneLinkModeEnabled]: Opt-in Windows Phone Link compatibility mode (default OFF). When ON,
 *    relaxes `FLAG_SECURE` so Phone Link screen mirroring does not show a black screen and omits
 *    `EXTRA_IS_SENSITIVE` on copied secrets so cross-device Phone Link clipboard sync works while
 *    preserving the 45-second local clipboard auto-clear timer.
 */
object AppPrivacyAndLockStore {
    private const val PREFS_NAME = "mintlayer_aio_privacy_prefs_v1"
    private const val KEY_HIDE_BALANCES = "hide_balances"
    private const val KEY_APP_LOCK_ENABLED = "app_lock_enabled"
    private const val KEY_PHONE_LINK_MODE_ENABLED = "phone_link_mode_enabled"

    fun isHideBalancesEnabled(context: Context): Boolean =
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_HIDE_BALANCES, false)

    fun setHideBalancesEnabled(context: Context, enabled: Boolean) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_HIDE_BALANCES, enabled)
            .apply()
    }

    fun isAppLockEnabled(context: Context): Boolean =
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_APP_LOCK_ENABLED, false)

    fun setAppLockEnabled(context: Context, enabled: Boolean) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_APP_LOCK_ENABLED, enabled)
            .apply()
    }

    fun isPhoneLinkModeEnabled(context: Context): Boolean =
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_PHONE_LINK_MODE_ENABLED, false)

    fun setPhoneLinkModeEnabled(context: Context, enabled: Boolean) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_PHONE_LINK_MODE_ENABLED, enabled)
            .apply()
    }
}

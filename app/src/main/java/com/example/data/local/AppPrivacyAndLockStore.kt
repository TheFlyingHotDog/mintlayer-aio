package com.example.data.local

import android.content.Context

/**
 * Persists local privacy UX preferences for Mintlayer AIO:
 *  - [isHideBalancesEnabled]: Masks ML, BTC, and USD amounts with `•••••` across the Wallet UI.
 *  - [isAppLockEnabled]: Locks the app on launch / background resume using Android BiometricPrompt
 *    (fingerprint, face, or device PIN/pattern).
 */
object AppPrivacyAndLockStore {
    private const val PREFS_NAME = "mintlayer_aio_privacy_prefs_v1"
    private const val KEY_HIDE_BALANCES = "hide_balances"
    private const val KEY_APP_LOCK_ENABLED = "app_lock_enabled"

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
            .commit()
    }
}

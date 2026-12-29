package com.example.widget

import android.content.Context

enum class WidgetPreset(val wireValue: String, val badgeLabel: String) {
    BASIC("basic", "BASIC"),
    POOLOPS("poolops", "POOLOPS"),
    CUSTOM("custom", "CUSTOM");

    companion object {
        fun fromWire(raw: String?, fallback: WidgetPreset): WidgetPreset {
            return entries.firstOrNull { it.wireValue.equals(raw?.trim(), ignoreCase = true) } ?: fallback
        }
    }
}

/**
 * Per-widget visibility configuration persisted in SharedPreferences (keyed by appWidgetId).
 * Supports Basic, PoolOps, and Custom presets with individual section toggles.
 */
data class MintlayerWidgetConfig(
    val preset: WidgetPreset = WidgetPreset.BASIC,
    val showNodeSyncHealth: Boolean = true,
    val showWalletStaking: Boolean = true,
    val showNetworkPulse: Boolean = true,
    val showFleetYield: Boolean = false,
    val showAutoFillStrategy: Boolean = false,
    val showHarvestQueue: Boolean = false,
    val showRpcIndexer: Boolean = false,
    val showPcSafety: Boolean = false,
    val showFleetAlerts: Boolean = false
) {
    fun withDerivedPreset(): MintlayerWidgetConfig {
        val basicDefault = forPreset(WidgetPreset.BASIC)
        val poolOpsDefault = forPreset(WidgetPreset.POOLOPS)
        val derived = when {
            sameFlagsAs(basicDefault) -> WidgetPreset.BASIC
            sameFlagsAs(poolOpsDefault) -> WidgetPreset.POOLOPS
            else -> WidgetPreset.CUSTOM
        }
        return copy(preset = derived)
    }

    private fun sameFlagsAs(other: MintlayerWidgetConfig): Boolean {
        return showNodeSyncHealth == other.showNodeSyncHealth &&
            showWalletStaking == other.showWalletStaking &&
            showNetworkPulse == other.showNetworkPulse &&
            showFleetYield == other.showFleetYield &&
            showAutoFillStrategy == other.showAutoFillStrategy &&
            showHarvestQueue == other.showHarvestQueue &&
            showRpcIndexer == other.showRpcIndexer &&
            showPcSafety == other.showPcSafety &&
            showFleetAlerts == other.showFleetAlerts
    }

    companion object {
        fun forPreset(preset: WidgetPreset): MintlayerWidgetConfig {
            return when (preset) {
                WidgetPreset.BASIC -> MintlayerWidgetConfig(
                    preset = WidgetPreset.BASIC,
                    showNodeSyncHealth = true,
                    showWalletStaking = true,
                    showNetworkPulse = true,
                    showFleetYield = false,
                    showAutoFillStrategy = false,
                    showHarvestQueue = false,
                    showRpcIndexer = false,
                    showPcSafety = false,
                    showFleetAlerts = false
                )
                WidgetPreset.POOLOPS -> MintlayerWidgetConfig(
                    preset = WidgetPreset.POOLOPS,
                    showNodeSyncHealth = true,
                    showWalletStaking = false,
                    showNetworkPulse = false,
                    showFleetYield = true,
                    showAutoFillStrategy = true,
                    showHarvestQueue = true,
                    showRpcIndexer = true,
                    showPcSafety = true,
                    showFleetAlerts = true
                )
                WidgetPreset.CUSTOM -> MintlayerWidgetConfig(
                    preset = WidgetPreset.CUSTOM,
                    showNodeSyncHealth = true,
                    showWalletStaking = true,
                    showNetworkPulse = true,
                    showFleetYield = true,
                    showAutoFillStrategy = true,
                    showHarvestQueue = true,
                    showRpcIndexer = true,
                    showPcSafety = true,
                    showFleetAlerts = true
                )
            }
        }
    }
}

object MintlayerWidgetConfigStore {
    private const val PREFS_NAME = "mintlayer_aio_widget_cfg_v1"

    private fun key(widgetId: Int, suffix: String) = "w_${widgetId}_$suffix"

    @Synchronized
    fun load(
        context: Context,
        appWidgetId: Int,
        defaultPreset: WidgetPreset
    ): MintlayerWidgetConfig {
        val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (!sp.contains(key(appWidgetId, "preset"))) {
            return MintlayerWidgetConfig.forPreset(defaultPreset)
        }
        val base = MintlayerWidgetConfig.forPreset(defaultPreset)
        val preset = WidgetPreset.fromWire(sp.getString(key(appWidgetId, "preset"), null), defaultPreset)
        val defaultAutoFill = preset == WidgetPreset.POOLOPS || preset == WidgetPreset.CUSTOM || base.showAutoFillStrategy
        return MintlayerWidgetConfig(
            preset = preset,
            showNodeSyncHealth = sp.getBoolean(key(appWidgetId, "node"), base.showNodeSyncHealth),
            showWalletStaking = sp.getBoolean(key(appWidgetId, "wallet"), base.showWalletStaking),
            showNetworkPulse = sp.getBoolean(key(appWidgetId, "pulse"), base.showNetworkPulse),
            showFleetYield = sp.getBoolean(key(appWidgetId, "fleet"), base.showFleetYield),
            showAutoFillStrategy = sp.getBoolean(key(appWidgetId, "autofill"), defaultAutoFill),
            showHarvestQueue = sp.getBoolean(key(appWidgetId, "harvest"), base.showHarvestQueue),
            showRpcIndexer = sp.getBoolean(key(appWidgetId, "rpc"), base.showRpcIndexer),
            showPcSafety = sp.getBoolean(key(appWidgetId, "safety"), base.showPcSafety),
            showFleetAlerts = sp.getBoolean(key(appWidgetId, "alerts"), base.showFleetAlerts)
        )
    }

    @Synchronized
    fun save(context: Context, appWidgetId: Int, config: MintlayerWidgetConfig) {
        val normalized = config.withDerivedPreset()
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(key(appWidgetId, "preset"), normalized.preset.wireValue)
            .putBoolean(key(appWidgetId, "node"), normalized.showNodeSyncHealth)
            .putBoolean(key(appWidgetId, "wallet"), normalized.showWalletStaking)
            .putBoolean(key(appWidgetId, "pulse"), normalized.showNetworkPulse)
            .putBoolean(key(appWidgetId, "fleet"), normalized.showFleetYield)
            .putBoolean(key(appWidgetId, "autofill"), normalized.showAutoFillStrategy)
            .putBoolean(key(appWidgetId, "harvest"), normalized.showHarvestQueue)
            .putBoolean(key(appWidgetId, "rpc"), normalized.showRpcIndexer)
            .putBoolean(key(appWidgetId, "safety"), normalized.showPcSafety)
            .putBoolean(key(appWidgetId, "alerts"), normalized.showFleetAlerts)
            .apply()
    }

    @Synchronized
    fun saveSize(context: Context, appWidgetId: Int, widthDp: Int, heightDp: Int) {
        if (appWidgetId == android.appwidget.AppWidgetManager.INVALID_APPWIDGET_ID) return
        if (widthDp <= 0 && heightDp <= 0) return
        val editor = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
        if (widthDp > 0) editor.putInt(key(appWidgetId, "width_dp"), widthDp)
        if (heightDp > 0) editor.putInt(key(appWidgetId, "height_dp"), heightDp)
        editor.apply()
    }

    @Synchronized
    fun loadSize(context: Context, appWidgetId: Int): Pair<Int, Int> {
        val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val w = sp.getInt(key(appWidgetId, "width_dp"), 0)
        val h = sp.getInt(key(appWidgetId, "height_dp"), 0)
        return w to h
    }

    @Synchronized
    fun delete(context: Context, appWidgetId: Int) {
        val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val prefix = "w_${appWidgetId}_"
        val editor = sp.edit()
        sp.all.keys.filter { it.startsWith(prefix) }.forEach { editor.remove(it) }
        editor.apply()
    }
}

package com.example.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.os.Bundle

/**
 * Dedicated Android Home-Screen Widget for ML-PoolOps Fleet Operators.
 * Defaults to the PoolOps preset (Node Health, Fleet Yield & Blocks, Harvest Queue,
 * RPC & Indexer Telemetry, 4-Tier PC Safety Headroom, and Fleet Alerts), renders all cards
 * in a vertically scrollable `ListView` with responsive width/height adaptation, and shares
 * the single zero-extra-polling telemetry snapshot with MintlayerAioWidgetProvider.
 */
class MintlayerPoolOpsWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val snap = MintlayerAioWidgetStore.load(context)
        appWidgetIds.forEach { id ->
            MintlayerAioWidgetProvider.renderModularWidget(
                context = context,
                appWidgetManager = appWidgetManager,
                appWidgetId = id,
                snap = snap,
                isPoolOpsLayout = true
            )
        }
        MintlayerAioWidgetProvider.triggerAsyncLiveFetch(
            context = context,
            goAsyncSafe = { runCatching { goAsync() }.getOrNull() }
        )
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        val snap = MintlayerAioWidgetStore.load(context)
        MintlayerAioWidgetProvider.renderModularWidget(
            context = context,
            appWidgetManager = appWidgetManager,
            appWidgetId = appWidgetId,
            snap = snap,
            isPoolOpsLayout = true,
            optionsOverride = newOptions
        )
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        appWidgetIds.forEach { id -> MintlayerWidgetConfigStore.delete(context, id) }
    }

    override fun onReceive(context: Context, intent: Intent) {
        // P2-10: Exported AppWidgetProvider strictly ignores custom refresh broadcasts from external apps;
        // manual widget taps route exclusively through the internal exported="false" MintlayerWidgetRefreshReceiver.
        if (intent.action == MintlayerAioWidgetProvider.ACTION_REFRESH_WIDGET) return
        super.onReceive(context, intent)
    }
}

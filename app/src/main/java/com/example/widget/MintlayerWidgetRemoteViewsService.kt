package com.example.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import com.example.R

/**
 * Scrollable `ListView` `RemoteViewsService` backing Mintlayer AIO & ML-PoolOps widgets on
 * Android 7-11 (API 24-30) and providing a unified `RemoteViewsFactory` sharing 100% of card
 * rendering, responsive width-tier layout switching, and P1-12 App Lock / Privacy Mode masking
 * with Android 12+ (API 31+) `RemoteViews.RemoteCollectionItems`.
 *
 * Security: Registered in `AndroidManifest.xml` with `android:exported="false"` and
 * `android:permission="android.permission.BIND_REMOTEVIEWS"`. Validates `appWidgetId` ownership
 * via `AppWidgetManager.getAppWidgetInfo` and fails closed on foreign/invalid IDs.
 */
class MintlayerWidgetRemoteViewsService : RemoteViewsService() {

    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory {
        val appWidgetId = intent.getIntExtra(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID
        )
        val fallbackPoolOps = intent.getBooleanExtra(EXTRA_IS_POOLOPS_LAYOUT, false)
        val hintWidthDp = intent.getIntExtra(EXTRA_WIDTH_DP, 0)
        val hintHeightDp = intent.getIntExtra(EXTRA_HEIGHT_DP, 0)
        return MintlayerWidgetRemoteViewsFactory(
            context = applicationContext,
            appWidgetId = appWidgetId,
            fallbackIsPoolOpsLayout = fallbackPoolOps,
            hintWidthDp = hintWidthDp,
            hintHeightDp = hintHeightDp
        )
    }

    companion object {
        const val EXTRA_IS_POOLOPS_LAYOUT = "com.example.widget.EXTRA_SERVICE_POOLOPS_LAYOUT"
        const val EXTRA_WIDTH_DP = "com.example.widget.EXTRA_SERVICE_WIDTH_DP"
        const val EXTRA_HEIGHT_DP = "com.example.widget.EXTRA_SERVICE_HEIGHT_DP"
    }
}

internal class MintlayerWidgetRemoteViewsFactory(
    private val context: Context,
    private val appWidgetId: Int,
    private val fallbackIsPoolOpsLayout: Boolean = false,
    private val hintWidthDp: Int = 0,
    private val hintHeightDp: Int = 0
) : RemoteViewsService.RemoteViewsFactory {

    @Volatile
    private var items: List<BuiltWidgetCardItem> = emptyList()

    override fun onCreate() {
        onDataSetChanged()
    }

    override fun onDataSetChanged() {
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            items = emptyList()
            return
        }
        val appCtx = context.applicationContext
        val mgr = AppWidgetManager.getInstance(appCtx)
        val provider = MintlayerWidgetConfigActivity.providerLookupOverrideForTest?.invoke(appWidgetId)
            ?: runCatching { mgr.getAppWidgetInfo(appWidgetId)?.provider }.getOrNull()

        // Fail closed if OS reports a foreign/non-widget provider for this appWidgetId.
        val effectivePoolOps = if (provider != null) {
            val verified = validateOwnedWidgetProvider(appCtx.packageName, appWidgetId, provider)
            if (verified == null) {
                items = emptyList()
                return
            }
            verified.isPoolOpsWidget
        } else {
            fallbackIsPoolOpsLayout
        }

        val options = runCatching { mgr.getAppWidgetOptions(appWidgetId) }.getOrNull()
        val isLandscape = appCtx.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val (savedW, savedH) = MintlayerWidgetConfigStore.loadSize(appCtx, appWidgetId)
        val sizeProfile = WidgetSizeProfile.fromOptions(
            options = options,
            fallbackWidthDp = if (savedW > 0) savedW else hintWidthDp,
            fallbackHeightDp = if (savedH > 0) savedH else hintHeightDp,
            isLandscape = isLandscape
        )
        val snap = MintlayerAioWidgetStore.load(appCtx)
        items = MintlayerWidgetCardBuilder.buildCardItems(
            context = appCtx,
            appWidgetId = appWidgetId,
            snap = snap,
            isPoolOpsLayout = effectivePoolOps,
            sizeProfile = sizeProfile
        )
    }

    override fun onDestroy() {
        items = emptyList()
    }

    override fun getCount(): Int = items.size

    override fun getViewAt(position: Int): RemoteViews {
        val snapshot = items
        if (position < 0 || position >= snapshot.size) {
            return RemoteViews(context.packageName, R.layout.widget_card_footer_status)
        }
        return snapshot[position].remoteViews
    }

    override fun getLoadingView(): RemoteViews? = null

    override fun getViewTypeCount(): Int = MintlayerWidgetCardBuilder.TOTAL_VIEW_TYPE_COUNT

    override fun getItemId(position: Int): Long {
        val snapshot = items
        return if (position in snapshot.indices) snapshot[position].itemId else position.toLong()
    }

    override fun hasStableIds(): Boolean = true
}

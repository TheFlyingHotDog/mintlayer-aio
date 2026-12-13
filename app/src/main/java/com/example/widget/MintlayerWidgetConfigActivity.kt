package com.example.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.annotation.VisibleForTesting
import androidx.fragment.app.FragmentActivity
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.local.AppPrivacyAndLockStore
import com.example.ui.components.AppLockGateOverlay
import com.example.ui.components.SecureScreenEffect
import com.example.ui.theme.MyApplicationTheme
import java.util.Locale
import kotlin.math.roundToInt

internal data class ValidatedWidgetTarget(
    val appWidgetId: Int,
    val isPoolOpsWidget: Boolean
)

internal fun validateOwnedWidgetProvider(
    packageName: String,
    appWidgetId: Int,
    provider: ComponentName?
): ValidatedWidgetTarget? {
    if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) return null
    if (provider == null) return null
    if (provider.packageName != packageName) return null
    val cls = provider.className
    val isBasic = cls == MintlayerAioWidgetProvider::class.java.name ||
        cls.endsWith(".MintlayerAioWidgetProvider")
    val isPoolOps = cls == MintlayerPoolOpsWidgetProvider::class.java.name ||
        cls.endsWith(".MintlayerPoolOpsWidgetProvider")
    if (!isBasic && !isPoolOps) return null
    return ValidatedWidgetTarget(
        appWidgetId = appWidgetId,
        isPoolOpsWidget = isPoolOps
    )
}

/**
 * Verifies that [appWidgetId] resolves via [AppWidgetManager.getAppWidgetInfo] to a real widget
 * instance owned by THIS application's package and provider class, and derives [isPoolOpsWidget]
 * strictly from the OS provider component (never trusting caller-supplied Intent extras).
 */
internal fun validateOwnedWidgetTarget(
    context: Context,
    appWidgetManager: AppWidgetManager,
    appWidgetId: Int
): ValidatedWidgetTarget? {
    if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) return null
    val provider = MintlayerWidgetConfigActivity.providerLookupOverrideForTest?.invoke(appWidgetId)
        ?: runCatching { appWidgetManager.getAppWidgetInfo(appWidgetId)?.provider }.getOrNull()
    return validateOwnedWidgetProvider(context.packageName, appWidgetId, provider)
}

/**
 * Reconfigurable Android Home-Screen Widget customization activity.
 * Displays a live dark-glass mini widget preview and lets users pick Basic vs. PoolOps presets
 * or toggle individual telemetry sections per widget instance on their home screen.
 *
 * Security invariants (P1-12):
 *  - Verifies `appWidgetId` ownership against `AppWidgetManager.getAppWidgetInfo(appWidgetId)`
 *    and ignores caller-supplied `EXTRA_IS_POOLOPS_WIDGET`.
 *  - Applies `FLAG_SECURE` whenever App Lock or Hide Balances is enabled.
 *  - Gates live widget preview and financial panel toggles behind `BiometricPrompt`
 *    (`AppLockGateOverlay`) whenever App Lock is enabled.
 */
class MintlayerWidgetConfigActivity : FragmentActivity() {

    private var appWidgetId: Int = AppWidgetManager.INVALID_APPWIDGET_ID
    internal var isPoolOpsWidget: Boolean = false
        private set
    internal val isLockedState = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Default result is CANCELED if user backs out or validation fails
        setResult(RESULT_CANCELED)

        val candidateWidgetId = intent?.extras?.getInt(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID

        val mgr = AppWidgetManager.getInstance(this)
        val verifiedTarget = validateOwnedWidgetTarget(this, mgr, candidateWidgetId)
        if (verifiedTarget == null) {
            finish()
            return
        }

        appWidgetId = verifiedTarget.appWidgetId
        isPoolOpsWidget = verifiedTarget.isPoolOpsWidget

        val appLockEnabled = AppPrivacyAndLockStore.isAppLockEnabled(this)
        val hideBalances = AppPrivacyAndLockStore.isHideBalancesEnabled(this)
        val maskSensitive = hideBalances || appLockEnabled
        isLockedState.value = appLockEnabled

        if (maskSensitive) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }

        val defaultPreset = if (isPoolOpsWidget) WidgetPreset.POOLOPS else WidgetPreset.BASIC
        val initialConfig = MintlayerWidgetConfigStore.load(this, appWidgetId, defaultPreset)

        setContent {
            val isLocked by isLockedState
            SecureScreenEffect(enabled = isLocked || maskSensitive)
            MyApplicationTheme {
                if (isLocked) {
                    AppLockGateOverlay(
                        onUnlocked = {
                            isLockedState.value = false
                        }
                    )
                } else {
                    val cachedSnapshot = remember { MintlayerAioWidgetStore.load(this@MintlayerWidgetConfigActivity) }
                    WidgetConfigScreen(
                        isPoolOpsWidget = isPoolOpsWidget,
                        initialConfig = initialConfig,
                        snapshot = cachedSnapshot,
                        maskSensitive = maskSensitive,
                        onCancel = { finish() },
                        onSave = { updated ->
                            MintlayerWidgetConfigStore.save(this, appWidgetId, updated)
                            val snap = MintlayerAioWidgetStore.load(this)
                            MintlayerAioWidgetProvider.renderModularWidget(
                                context = this,
                                appWidgetManager = mgr,
                                appWidgetId = appWidgetId,
                                snap = snap,
                                isPoolOpsLayout = isPoolOpsWidget
                            )
                            val resultIntent = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                            setResult(RESULT_OK, resultIntent)
                            finish()
                        }
                    )
                }
            }
        }
    }

    override fun onStop() {
        if (!isChangingConfigurations && AppPrivacyAndLockStore.isAppLockEnabled(this)) {
            isLockedState.value = true
        }
        super.onStop()
    }

    companion object {
        // Kept for binary compatibility only; ignored in favor of AppWidgetManager provider lookup.
        const val EXTRA_IS_POOLOPS_WIDGET = "com.example.widget.EXTRA_IS_POOLOPS_WIDGET"

        @VisibleForTesting
        @Volatile
        internal var providerLookupOverrideForTest: ((Int) -> ComponentName?)? = null
    }
}

@Composable
private fun WidgetConfigScreen(
    isPoolOpsWidget: Boolean,
    initialConfig: MintlayerWidgetConfig,
    snapshot: MintlayerWidgetSnapshot,
    maskSensitive: Boolean,
    onCancel: () -> Unit,
    onSave: (MintlayerWidgetConfig) -> Unit
) {
    var config by remember { mutableStateOf(initialConfig) }
    val bgBrush = Brush.verticalGradient(
        colors = listOf(Color(0xFF050B17), Color(0xFF091526), Color(0xFF0B1D2E))
    )
    val cardBg = Color(0xFF0F1B2E)
    val borderColor = Color(0xFF213654)
    val accentCyan = Color(0xFF38BDF8)
    val accentEmerald = Color(0xFF34D399)
    val accentViolet = Color(0xFFC084FC)
    val activeCount = listOf(
        config.showNodeSyncHealth,
        config.showWalletStaking,
        config.showNetworkPulse,
        config.showFleetYield,
        config.showHarvestQueue,
        config.showRpcIndexer,
        config.showPcSafety,
        config.showFleetAlerts
    ).count { it }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(bgBrush)
            .windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            // Branded Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFF050B17))
                        .border(1.2.dp, Color(0xFF307899), RoundedCornerShape(10.dp))
                        .padding(3.dp)
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_mintlayer_aio_fg),
                        contentDescription = "Mintlayer AIO",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(7.dp))
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isPoolOpsWidget) "PoolOps Fleet Widget" else "Mintlayer AIO Widget",
                        color = Color(0xFFF8FAFC),
                        fontWeight = FontWeight.Bold,
                        fontSize = 17.sp
                    )
                    Text(
                        text = "Zero extra polling • cached telemetry",
                        color = Color(0xFF94A3B8),
                        fontSize = 11.5.sp
                    )
                }
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = accentCyan.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, accentCyan.copy(alpha = 0.45f))
                ) {
                    Text(
                        text = "$activeCount ACTIVE",
                        color = accentCyan,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.5.sp,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Role Presets Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                PresetChipButton(
                    label = "Basic",
                    selected = config.preset == WidgetPreset.BASIC,
                    accent = accentCyan,
                    modifier = Modifier.weight(1f),
                    onClick = { config = MintlayerWidgetConfig.forPreset(WidgetPreset.BASIC) }
                )
                PresetChipButton(
                    label = "PoolOps",
                    selected = config.preset == WidgetPreset.POOLOPS,
                    accent = accentEmerald,
                    modifier = Modifier.weight(1f),
                    onClick = { config = MintlayerWidgetConfig.forPreset(WidgetPreset.POOLOPS) }
                )
                PresetChipButton(
                    label = "All",
                    selected = config.preset == WidgetPreset.CUSTOM && activeCount == 8,
                    accent = accentViolet,
                    modifier = Modifier.weight(1f),
                    onClick = { config = MintlayerWidgetConfig.forPreset(WidgetPreset.CUSTOM) }
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Live Mini Visual Widget Preview
                LiveWidgetMiniPreview(
                    isPoolOpsWidget = isPoolOpsWidget,
                    config = config,
                    snapshot = snapshot,
                    maskSensitive = maskSensitive
                )

                // Group 1: Basic User Sections
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = cardBg,
                    border = BorderStroke(1.dp, borderColor),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        SectionGroupHeader(
                            title = "BASIC PULSE & STAKING",
                            dotColor = accentCyan
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        SectionToggleRow(
                            title = "Node & Sync Health",
                            subtitle = "Live sync gauge, node/RPC status pills, peers & uptime",
                            checked = config.showNodeSyncHealth,
                            accent = accentCyan,
                            onCheckedChange = { config = config.copy(showNodeSyncHealth = it).withDerivedPreset() }
                        )
                        HorizontalDivider(color = borderColor, thickness = 0.6.dp)
                        SectionToggleRow(
                            title = "Wallet & Staking Overview",
                            subtitle = "3-column liquid, staked & rewards KPIs with Hide Balances",
                            checked = config.showWalletStaking,
                            accent = accentViolet,
                            onCheckedChange = { config = config.copy(showWalletStaking = it).withDerivedPreset() }
                        )
                        HorizontalDivider(color = borderColor, thickness = 0.6.dp)
                        SectionToggleRow(
                            title = "Network Pulse",
                            subtitle = "Chain height, ~120s average block pace & freshness badge",
                            checked = config.showNetworkPulse,
                            accent = accentCyan,
                            onCheckedChange = { config = config.copy(showNetworkPulse = it).withDerivedPreset() }
                        )
                    }
                }

                // Group 2: PoolOps Operator Sections
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = cardBg,
                    border = BorderStroke(1.dp, borderColor),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        SectionGroupHeader(
                            title = "POOLOPS OPERATOR TELEMETRY",
                            dotColor = accentEmerald
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        SectionToggleRow(
                            title = "Fleet Yield & Blocks",
                            subtitle = "Pools, fleet stake, est. daily yield & 24h/7d/30d block pills",
                            checked = config.showFleetYield,
                            accent = accentEmerald,
                            onCheckedChange = { config = config.copy(showFleetYield = it).withDerivedPreset() }
                        )
                        HorizontalDivider(color = borderColor, thickness = 0.6.dp)
                        SectionToggleRow(
                            title = "Autopilot & Harvest Queue",
                            subtitle = "Eligible queue, staggered batch count & auto-harvested ML",
                            checked = config.showHarvestQueue,
                            accent = Color(0xFFFBBF24),
                            onCheckedChange = { config = config.copy(showHarvestQueue = it).withDerivedPreset() }
                        )
                        HorizontalDivider(color = borderColor, thickness = 0.6.dp)
                        SectionToggleRow(
                            title = "RPC & Indexer Telemetry",
                            subtitle = "wallet-rpc latency, 120s cache fresh/total & 429/errors",
                            checked = config.showRpcIndexer,
                            accent = accentCyan,
                            onCheckedChange = { config = config.copy(showRpcIndexer = it).withDerivedPreset() }
                        )
                        HorizontalDivider(color = borderColor, thickness = 0.6.dp)
                        SectionToggleRow(
                            title = "PC Safety & Scaling Headroom",
                            subtitle = "Live RAM gauge bar, tier pill, pool cap & SSD free headroom",
                            checked = config.showPcSafety,
                            accent = accentCyan,
                            onCheckedChange = { config = config.copy(showPcSafety = it).withDerivedPreset() }
                        )
                        HorizontalDivider(color = borderColor, thickness = 0.6.dp)
                        SectionToggleRow(
                            title = "Fleet Alerts & Anomalies",
                            subtitle = "Tinted nominal emerald or amber/coral alert status banner",
                            checked = config.showFleetAlerts,
                            accent = accentEmerald,
                            onCheckedChange = { config = config.copy(showFleetAlerts = it).withDerivedPreset() }
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onCancel,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, borderColor),
                    modifier = Modifier
                        .weight(1f)
                        .height(46.dp)
                ) {
                    Text("Cancel", color = Color(0xFFCBD5E1), fontWeight = FontWeight.SemiBold)
                }
                Button(
                    onClick = { onSave(config) },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF00E5FF),
                        contentColor = Color(0xFF050B17)
                    ),
                    modifier = Modifier
                        .weight(1.7f)
                        .height(46.dp)
                ) {
                    Text(
                        text = "Apply to Home Screen",
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun LiveWidgetMiniPreview(
    isPoolOpsWidget: Boolean,
    config: MintlayerWidgetConfig,
    snapshot: MintlayerWidgetSnapshot,
    maskSensitive: Boolean
) {
    val widgetShellBrush = Brush.linearGradient(
        colors = listOf(Color(0xFF060E1C), Color(0xFF0A172A), Color(0xFF0E273A))
    )
    val topGlowBrush = if (isPoolOpsWidget) {
        Brush.horizontalGradient(listOf(Color(0x44FBBF24), Color(0xFF00E676), Color(0x4400E5FF)))
    } else {
        Brush.horizontalGradient(listOf(Color(0x4400E676), Color(0xFF00E5FF), Color(0x4400E676)))
    }
    val presetAccent = when (config.preset) {
        WidgetPreset.BASIC -> Color(0xFF38BDF8)
        WidgetPreset.POOLOPS -> Color(0xFF34D399)
        WidgetPreset.CUSTOM -> Color(0xFFD8B4FE)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(widgetShellBrush)
            .border(1.2.dp, Color(0xFF2B4F73), RoundedCornerShape(20.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        // Top glow accent bar
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .height(3.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(topGlowBrush)
        )

        // Mini Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .background(Color(0xFF050B17))
                    .border(1.dp, Color(0xFF307899), RoundedCornerShape(7.dp))
                    .padding(2.dp)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_mintlayer_aio_fg),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            Spacer(modifier = Modifier.width(7.dp))
            Text(
                text = if (isPoolOpsWidget) "ML-PoolOps Fleet" else "Mintlayer AIO",
                color = Color(0xFFF8FAFC),
                fontWeight = FontWeight.Bold,
                fontSize = 12.5.sp,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = presetAccent.copy(alpha = 0.18f),
                border = BorderStroke(1.dp, presetAccent.copy(alpha = 0.55f))
            ) {
                Text(
                    text = config.preset.badgeLabel,
                    color = presetAccent,
                    fontWeight = FontWeight.Bold,
                    fontSize = 9.5.sp,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                )
            }
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = "LIVE PREVIEW",
                color = Color(0xFF64748B),
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 9.sp
            )
        }

        // Hero Price Preview (Basic widget)
        if (!isPoolOpsWidget) {
            val px = if (snapshot.mlPriceUsd > 0.0) {
                String.format(Locale.US, "$%.4f", snapshot.mlPriceUsd)
            } else {
                "$0.0482"
            }
            val chgVal = if (snapshot.mlPriceUsd > 0.0) snapshot.mlChange24hPct else 4.35
            val chgPositive = chgVal >= 0.0
            val chgText = String.format(Locale.US, "%s%.2f%%", if (chgPositive) "+" else "", chgVal)
            val chgColor = if (chgPositive) Color(0xFF34D399) else Color(0xFFFF6B6B)
            Surface(
                shape = RoundedCornerShape(13.dp),
                color = Color(0xFF0E2136),
                border = BorderStroke(1.dp, Color(0xFF2B5B7E)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 11.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = px,
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 22.sp
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = chgColor.copy(alpha = 0.18f),
                        border = BorderStroke(1.dp, chgColor.copy(alpha = 0.5f))
                    ) {
                        Text(
                            text = chgText,
                            color = chgColor,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.5.sp,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                        )
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    Text(
                        text = "ML / USD",
                        color = Color(0xFF7DD3FC),
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.sp
                    )
                }
            }
        }

        // Mini Preview Cards for Enabled Sections
        if (config.showNodeSyncHealth) {
            val syncPct = if (snapshot.syncProgressPct.isFinite() && snapshot.syncProgressPct > 0.0) {
                snapshot.syncProgressPct.roundToInt().coerceIn(0, 100)
            } else 100
            MiniPreviewCard(accent = Color(0xFF34D399)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("NODE & SYNC", color = Color(0xFF94A3B8), fontSize = 9.5.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Text("● NODE UP", color = Color(0xFF34D399), fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(modifier = Modifier.height(4.dp))
                MiniGradientBar(fraction = syncPct / 100f, colors = listOf(Color(0xFF00E676), Color(0xFF00E5FF)))
            }
        }

        if (config.showWalletStaking) {
            val liq = if (maskSensitive) "••••" else "${MintlayerAioWidgetProvider.formatCompactMl(snapshot.walletLiquidMl)} ML"
            val stk = if (maskSensitive) "••••" else "${MintlayerAioWidgetProvider.formatCompactMl(snapshot.walletStakedMl)} ML"
            val rew = if (maskSensitive) "••••" else "${MintlayerAioWidgetProvider.formatCompactMl(snapshot.walletPendingRewardsMl)} ML"
            MiniPreviewCard(accent = Color(0xFFC084FC)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    MiniKpiCell("LIQUID", liq, Color(0xFFF8FAFC), Modifier.weight(1f))
                    MiniKpiCell("STAKED", stk, Color(0xFF38BDF8), Modifier.weight(1f))
                    MiniKpiCell("REWARDS", rew, Color(0xFF34D399), Modifier.weight(1f))
                }
            }
        }

        if (config.showNetworkPulse) {
            val h = if (snapshot.chainHeight > 0L) String.format(Locale.US, "#%,d", snapshot.chainHeight) else "#742,810"
            MiniPreviewCard(accent = Color(0xFF38BDF8)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    MiniKpiCell("BLOCK HEIGHT", h, Color(0xFFF8FAFC), Modifier.weight(1.1f))
                    MiniKpiCell("AVG BLOCK", "~120s AVG", Color(0xFF38BDF8), Modifier.weight(0.9f))
                }
            }
        }

        if (config.showFleetYield) {
            val stake = if (maskSensitive) "••••" else if (snapshot.fleetTotalStakeMl > 0.0) {
                "${MintlayerAioWidgetProvider.formatCompactMl(snapshot.fleetTotalStakeMl)} ML"
            } else {
                "5.00M ML"
            }
            val pools = if (maskSensitive) "••" else if (snapshot.activePoolsOperated > 0) "${snapshot.activePoolsOperated}" else "18"
            val blocksSummary = if (maskSensitive) "•• / ••" else "${snapshot.blocks24h} / ${snapshot.blocks7d}"
            MiniPreviewCard(accent = Color(0xFF34D399)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    MiniKpiCell("POOLS", pools, Color(0xFFF8FAFC), Modifier.weight(0.75f))
                    MiniKpiCell("FLEET STAKE", stake, Color(0xFF38BDF8), Modifier.weight(1.25f))
                    MiniKpiCell("24H / 7D", blocksSummary, Color(0xFF34D399), Modifier.weight(1f))
                }
            }
        }

        if (config.showHarvestQueue) {
            val harv = if (maskSensitive) "••••" else "${MintlayerAioWidgetProvider.formatCompactMl(snapshot.totalAutoHarvestedMl)} ML"
            val queue = if (maskSensitive) "••" else "${snapshot.harvestEligibleCount}"
            val batch = if (maskSensitive) "••/••" else "${snapshot.harvestNextBatchCount}/${snapshot.harvestMaxPerTick}"
            MiniPreviewCard(accent = Color(0xFFFBBF24)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    MiniKpiCell("QUEUE", queue, Color(0xFFF8FAFC), Modifier.weight(0.8f))
                    MiniKpiCell("BATCH", batch, Color(0xFFFBBF24), Modifier.weight(1f))
                    MiniKpiCell("HARVESTED", harv, Color(0xFF34D399), Modifier.weight(1.2f))
                }
            }
        }

        if (config.showRpcIndexer) {
            val ms = if (snapshot.walletRpcLastLatencyMs >= 0L) "${snapshot.walletRpcLastLatencyMs}ms" else "19ms"
            val cacheFresh = if (maskSensitive) "••/••" else "${snapshot.indexerFreshPools}/${maxOf(snapshot.indexerTotalPools, snapshot.indexerFreshPools)}"
            MiniPreviewCard(accent = Color(0xFF38BDF8)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    MiniKpiCell("RPC MS", ms, Color(0xFF38BDF8), Modifier.weight(1f))
                    MiniKpiCell("CACHE FRESH", cacheFresh, Color(0xFF34D399), Modifier.weight(1f))
                    MiniKpiCell("429 / ERR", "${snapshot.indexer429Count} / ${snapshot.walletRpcErrorCount + snapshot.indexerErrorCount}", Color(0xFFF8FAFC), Modifier.weight(1f))
                }
            }
        }

        if (config.showPcSafety) {
            val ram = if (snapshot.pcSafetyRamUsedPct.isFinite() && snapshot.pcSafetyRamUsedPct > 0.0) {
                snapshot.pcSafetyRamUsedPct.roundToInt().coerceIn(0, 100)
            } else 54
            val tier = if (snapshot.pcSafetyTier.isNotBlank()) MintlayerAioWidgetProvider.formatTierBadge(snapshot.pcSafetyTier) else "BALANCED"
            MiniPreviewCard(accent = Color(0xFF38BDF8)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("PC SAFETY • $tier", color = Color(0xFF7DD3FC), fontSize = 9.5.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Text("RAM $ram%", color = Color(0xFFE2E8F0), fontFamily = FontFamily.Monospace, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(modifier = Modifier.height(4.dp))
                MiniGradientBar(fraction = ram / 100f, colors = listOf(Color(0xFF38BDF8), Color(0xFF00E676)))
            }
        }

        if (config.showFleetAlerts) {
            val hasAlerts = snapshot.anomalyCount > 0
            val bannerBg = if (hasAlerts) Color(0xFF2D2110) else Color(0xFF102A22)
            val bannerStroke = if (hasAlerts) Color(0xFFD97706) else Color(0xFF1D8F67)
            val bannerTitleColor = if (hasAlerts) Color(0xFFFBBF24) else Color(0xFF34D399)
            val alertText = when {
                !hasAlerts -> "● All Systems Nominal"
                maskSensitive -> "⚠ Fleet Alert Active"
                else -> "⚠ ${snapshot.anomalyCount} Fleet Alerts Active"
            }
            Surface(
                shape = RoundedCornerShape(11.dp),
                color = bannerBg,
                border = BorderStroke(1.dp, bannerStroke),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = alertText,
                    color = bannerTitleColor,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
        }

        if (!config.showNodeSyncHealth && !config.showWalletStaking && !config.showNetworkPulse &&
            !config.showFleetYield && !config.showHarvestQueue && !config.showRpcIndexer &&
            !config.showPcSafety && !config.showFleetAlerts
        ) {
            Text(
                text = "Toggle one or more sections below to build your custom layout",
                color = Color(0xFF94A3B8),
                fontSize = 11.sp,
                modifier = Modifier.padding(vertical = 4.dp)
            )
        }
    }
}

@Composable
private fun MiniPreviewCard(
    accent: Color,
    content: @Composable () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .clip(RoundedCornerShape(11.dp))
            .background(Color(0xFF101C2F))
            .border(0.8.dp, Color(0xFF223755), RoundedCornerShape(11.dp))
    ) {
        Box(
            modifier = Modifier
                .width(3.5.dp)
                .fillMaxHeight()
                .background(accent)
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 8.dp, vertical = 6.dp)
        ) {
            content()
        }
    }
}

@Composable
private fun MiniKpiCell(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        Text(
            text = value,
            color = valueColor,
            fontWeight = FontWeight.Bold,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = label,
            color = Color(0xFF94A3B8),
            fontWeight = FontWeight.Bold,
            fontSize = 8.5.sp,
            maxLines = 1
        )
    }
}

@Composable
private fun MiniGradientBar(
    fraction: Float,
    colors: List<Color>
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(6.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(Color(0xFF081220))
            .border(0.5.dp, Color(0xFF1E3554), RoundedCornerShape(999.dp))
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(fraction.coerceIn(0.04f, 1f))
                .fillMaxHeight()
                .clip(RoundedCornerShape(999.dp))
                .background(Brush.horizontalGradient(colors))
        )
    }
}

@Composable
private fun SectionGroupHeader(
    title: String,
    dotColor: Color
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(dotColor)
        )
        Spacer(modifier = Modifier.width(7.dp))
        Text(
            text = title,
            color = dotColor,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 11.sp
        )
    }
}

@Composable
private fun PresetChipButton(
    label: String,
    selected: Boolean,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.height(40.dp),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, if (selected) accent else Color(0xFF243652)),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = if (selected) accent.copy(alpha = 0.18f) else Color(0xFF0E1A2C),
            contentColor = if (selected) accent else Color(0xFF94A3B8)
        )
    ) {
        Text(
            text = label,
            fontWeight = FontWeight.Bold,
            fontSize = 12.5.sp
        )
    }
}

@Composable
private fun SectionToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    accent: Color,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = Color(0xFFF8FAFC),
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = subtitle,
                color = Color(0xFF94A3B8),
                fontSize = 11.5.sp,
                lineHeight = 15.sp
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color(0xFF050B17),
                checkedTrackColor = accent,
                uncheckedThumbColor = Color(0xFF94A3B8),
                uncheckedTrackColor = Color(0xFF1E293B)
            )
        )
    }
}

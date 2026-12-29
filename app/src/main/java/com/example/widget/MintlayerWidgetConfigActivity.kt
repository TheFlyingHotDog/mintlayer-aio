package com.example.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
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
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material3.HorizontalDivider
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
import com.example.ui.components.CoinOrTokenIcon
import com.example.ui.components.Elevated3dCard
import com.example.ui.components.Mintlayer3dIconBadge
import com.example.ui.components.Mintlayer3dIconKind
import com.example.ui.components.Recessed3dWell
import com.example.ui.components.TabularKpiText
import com.example.ui.components.Tactile3dButton
import com.example.ui.components.Tactile3dOutlinedButton
import com.example.ui.components.Tactile3dPill
import com.example.ui.notifications.MintlayerNotificationHelper
import com.example.ui.theme.ActiveVisualThemeState
import com.example.ui.theme.AppThemeCardShape
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.MintlayerGreen
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.OnAccentPrimary
import com.example.ui.theme.PurpleAccent
import com.example.ui.theme.RobotoMonoFontFamily
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceRecessed
import com.example.ui.theme.TABULAR_NUMERALS_FEATURE_SETTINGS
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WhaleGold
import com.example.ui.theme.appTheme3dGlossPill
import com.example.ui.theme.visualThemeAtmosphereBackdrop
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

        val defaultPreset = if (isPoolOpsWidget) WidgetPreset.POOLOPS else WidgetPreset.BASIC
        val initialConfig = MintlayerWidgetConfigStore.load(this, appWidgetId, defaultPreset)
        val savedVisualTheme = MintlayerNotificationHelper.loadPreferences(this).visualTheme

        setContent {
            val isLocked by isLockedState
            MyApplicationTheme(visualTheme = savedVisualTheme) {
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
    val borderColor = BorderSubtle
    val accentCyan = NeonCyan
    val accentEmerald = MintlayerGreen
    val accentViolet = PurpleAccent
    val activeCount = listOf(
        config.showNodeSyncHealth,
        config.showWalletStaking,
        config.showNetworkPulse,
        config.showFleetYield,
        config.showAutoFillStrategy,
        config.showHarvestQueue,
        config.showRpcIndexer,
        config.showPcSafety,
        config.showFleetAlerts
    ).count { it }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .visualThemeAtmosphereBackdrop(theme = ActiveVisualThemeState.currentTheme)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            // Branded 3D Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .appTheme3dGlossPill(
                            containerColor = Color(0xFF07111F),
                            accentColor = accentEmerald,
                            cornerRadius = 12.dp,
                            isSelected = true
                        )
                        .padding(3.dp)
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_mintlayer_aio_badge),
                        contentDescription = "Mintlayer AIO",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(CircleShape)
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isPoolOpsWidget) "PoolOps Fleet Widget" else "Mintlayer AIO Widget",
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 17.sp
                    )
                    Text(
                        text = "Zero extra polling • cached 3D telemetry",
                        color = TextMuted,
                        fontSize = 11.5.sp
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .appTheme3dGlossPill(
                            containerColor = accentCyan.copy(alpha = 0.16f),
                            accentColor = accentCyan,
                            cornerRadius = 999.dp,
                            isSelected = false
                        )
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = "$activeCount ACTIVE",
                        color = accentCyan,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.5.sp,
                        style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = TABULAR_NUMERALS_FEATURE_SETTINGS)
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Recessed 3D Role Presets Dock
            Recessed3dWell(
                accentColor = accentCyan,
                cornerRadius = 14.dp,
                contentPadding = PaddingValues(5.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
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
                        selected = config.preset == WidgetPreset.CUSTOM && activeCount == 9,
                        accent = accentViolet,
                        modifier = Modifier.weight(1f),
                        onClick = { config = MintlayerWidgetConfig.forPreset(WidgetPreset.CUSTOM) }
                    )
                }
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
                Elevated3dCard(
                    accentColor = accentCyan,
                    containerColor = SurfaceDark,
                    shape = AppThemeCardShape,
                    contentPadding = PaddingValues(14.dp),
                    verticalSpacing = 4.dp
                ) {
                    SectionGroupHeader(
                        title = "BASIC PULSE & STAKING",
                        iconKind = Mintlayer3dIconKind.RADAR_EXPLORER,
                        accent = accentCyan
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    SectionToggleRow(
                        title = "Node & Sync Health",
                        subtitle = "Live sync gauge, node/RPC status pills, peers & uptime",
                        checked = config.showNodeSyncHealth,
                        accent = accentCyan,
                        onCheckedChange = { config = config.copy(showNodeSyncHealth = it).withDerivedPreset() }
                    )
                    HorizontalDivider(color = borderColor.copy(alpha = 0.6f), thickness = 0.6.dp)
                    SectionToggleRow(
                        title = "Wallet & Staking Overview",
                        subtitle = "3-column liquid, staked & rewards KPIs with Hide Balances",
                        checked = config.showWalletStaking,
                        accent = accentViolet,
                        onCheckedChange = { config = config.copy(showWalletStaking = it).withDerivedPreset() }
                    )
                    HorizontalDivider(color = borderColor.copy(alpha = 0.6f), thickness = 0.6.dp)
                    SectionToggleRow(
                        title = "Network Pulse",
                        subtitle = "Chain height, ~120s average block pace & freshness badge",
                        checked = config.showNetworkPulse,
                        accent = accentCyan,
                        onCheckedChange = { config = config.copy(showNetworkPulse = it).withDerivedPreset() }
                    )
                }

                // Group 2: PoolOps Operator Sections
                Elevated3dCard(
                    accentColor = accentEmerald,
                    containerColor = SurfaceDark,
                    shape = AppThemeCardShape,
                    contentPadding = PaddingValues(14.dp),
                    verticalSpacing = 4.dp
                ) {
                    SectionGroupHeader(
                        title = "POOLOPS OPERATOR TELEMETRY",
                        iconKind = Mintlayer3dIconKind.STAKING_POOLS,
                        accent = accentEmerald
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    SectionToggleRow(
                        title = "Fleet Yield & Blocks",
                        subtitle = "Pools, fleet stake, est. daily yield & 24h/7d/30d block pills",
                        checked = config.showFleetYield,
                        accent = accentEmerald,
                        onCheckedChange = { config = config.copy(showFleetYield = it).withDerivedPreset() }
                    )
                    HorizontalDivider(color = borderColor.copy(alpha = 0.6f), thickness = 0.6.dp)
                    SectionToggleRow(
                        title = "Auto-Fill & Redistribution",
                        subtitle = "Target pool progress, harvested outflows, 10d lock & auto-filled ML",
                        checked = config.showAutoFillStrategy,
                        accent = accentViolet,
                        onCheckedChange = { config = config.copy(showAutoFillStrategy = it).withDerivedPreset() }
                    )
                    HorizontalDivider(color = borderColor.copy(alpha = 0.6f), thickness = 0.6.dp)
                    SectionToggleRow(
                        title = "Autopilot & Harvest Queue",
                        subtitle = "Eligible queue, staggered batch count & auto-harvested ML",
                        checked = config.showHarvestQueue,
                        accent = WhaleGold,
                        onCheckedChange = { config = config.copy(showHarvestQueue = it).withDerivedPreset() }
                    )
                    HorizontalDivider(color = borderColor.copy(alpha = 0.6f), thickness = 0.6.dp)
                    SectionToggleRow(
                        title = "RPC & Indexer Telemetry",
                        subtitle = "wallet-rpc latency, 120s cache fresh/total & 429/errors",
                        checked = config.showRpcIndexer,
                        accent = accentCyan,
                        onCheckedChange = { config = config.copy(showRpcIndexer = it).withDerivedPreset() }
                    )
                    HorizontalDivider(color = borderColor.copy(alpha = 0.6f), thickness = 0.6.dp)
                    SectionToggleRow(
                        title = "PC Safety & Scaling Headroom",
                        subtitle = "Live RAM gauge bar, tier pill, pool cap & SSD free headroom",
                        checked = config.showPcSafety,
                        accent = accentCyan,
                        onCheckedChange = { config = config.copy(showPcSafety = it).withDerivedPreset() }
                    )
                    HorizontalDivider(color = borderColor.copy(alpha = 0.6f), thickness = 0.6.dp)
                    SectionToggleRow(
                        title = "Fleet Alerts & Anomalies",
                        subtitle = "Tinted nominal emerald or amber/coral alert status banner",
                        checked = config.showFleetAlerts,
                        accent = accentEmerald,
                        onCheckedChange = { config = config.copy(showFleetAlerts = it).withDerivedPreset() }
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Tactile3dOutlinedButton(
                    onClick = onCancel,
                    accentColor = TextSecondary,
                    cornerRadius = 12.dp,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                ) {
                    Text(
                        text = "Cancel",
                        color = TextSecondary,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.5.sp
                    )
                }
                Tactile3dButton(
                    onClick = { onSave(config) },
                    containerColor = accentCyan,
                    contentColor = OnAccentPrimary,
                    accentColor = accentCyan,
                    cornerRadius = 12.dp,
                    modifier = Modifier
                        .weight(1.7f)
                        .height(48.dp)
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
        colors = listOf(Color(0xFF040914), Color(0xFF071220), Color(0xFF0B2030))
    )
    val topGlowBrush = if (isPoolOpsWidget) {
        Brush.horizontalGradient(listOf(Color(0x44FFB703), Color(0xFF37DB8C), Color(0x4400E5FF)))
    } else {
        Brush.horizontalGradient(listOf(Color(0x4400E5FF), Color(0xFF37DB8C), Color(0x4400E5FF)))
    }
    val presetAccent = when (config.preset) {
        WidgetPreset.BASIC -> Color(0xFF38BDF8)
        WidgetPreset.POOLOPS -> Color(0xFF37DB8C)
        WidgetPreset.CUSTOM -> Color(0xFFD8B4FE)
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(Color(0xFF02050A))
            .border(1.dp, Color(0xFF19334C), RoundedCornerShape(20.dp))
            .padding(bottom = 3.dp)
    ) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(widgetShellBrush)
            .border(1.2.dp, Color(0xFF28506F), RoundedCornerShape(20.dp))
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
                    .size(26.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xFF060E1B))
                    .border(1.dp, Color(0xFF378B8C), RoundedCornerShape(8.dp))
                    .padding(2.dp)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_mintlayer_aio_badge),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(CircleShape)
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
                        .padding(horizontal = 11.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CoinOrTokenIcon(symbol = "ML", size = 18.dp)
                    Spacer(modifier = Modifier.width(6.dp))
                    TabularKpiText(
                        text = px,
                        color = Color.White,
                        fontSize = 21.sp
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

        if (config.showAutoFillStrategy) {
            val outVal = if (maskSensitive) "••••" else "${MintlayerAioWidgetProvider.formatCompactMl(snapshot.autoFillHarvestedOutMl)} ML"
            val lockVal = if (maskSensitive) "••••" else "${MintlayerAioWidgetProvider.formatCompactMl(snapshot.autoFillMaturingHarvestMl)} ML"
            val inVal = if (maskSensitive) "••••" else "${MintlayerAioWidgetProvider.formatCompactMl(snapshot.autoFillTotalStakedMl)} ML"
            val fillFrac = if (maskSensitive) {
                0.04f
            } else if (snapshot.autoFillActivePoolSaturationPct > 0.0 && snapshot.autoFillTargetSaturationPct > 0.0) {
                (snapshot.autoFillActivePoolSaturationPct / snapshot.autoFillTargetSaturationPct).toFloat().coerceIn(0.04f, 1f)
            } else {
                0.87f
            }
            val pillLabel = when {
                maskSensitive -> "PRIVATE"
                snapshot.autoFillActivePoolLabel.isNotBlank() ->
                    "${snapshot.autoFillActivePoolLabel.uppercase(Locale.US)} • ${com.example.ui.components.formatPoolOpsSaturationPct(snapshot.autoFillActivePoolSaturationPct)}"
                else -> "AUTO-FILL • 100%"
            }
            MiniPreviewCard(accent = Color(0xFFC084FC)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("AUTO-FILL & FLOW", color = Color(0xFFDDD6FE), fontSize = 9.5.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Text(pillLabel, color = Color(0xFFE9D5FF), fontFamily = FontFamily.Monospace, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(modifier = Modifier.height(4.dp))
                MiniGradientBar(fraction = fillFrac, colors = listOf(Color(0xFFA855F7), Color(0xFF38BDF8)))
                Spacer(modifier = Modifier.height(5.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    MiniKpiCell("OUT", outVal, Color(0xFF34D399), Modifier.weight(1f))
                    MiniKpiCell("10D LOCK", lockVal, Color(0xFFFBBF24), Modifier.weight(1f))
                    MiniKpiCell("IN (FILL)", inVal, Color(0xFFD8B4FE), Modifier.weight(1f))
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
            !config.showFleetYield && !config.showAutoFillStrategy && !config.showHarvestQueue &&
            !config.showRpcIndexer && !config.showPcSafety && !config.showFleetAlerts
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
}

@Composable
private fun MiniPreviewCard(
    accent: Color,
    content: @Composable () -> Unit
) {
    val cardShape = RoundedCornerShape(12.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(Color(0xFF030812))
            .padding(bottom = 2.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .clip(cardShape)
                .background(Brush.verticalGradient(listOf(Color(0xFF122136), Color(0xFF0A1424))))
                .border(0.9.dp, Color(0xFF274263), cardShape)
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
                    .padding(horizontal = 8.dp, vertical = 7.dp)
            ) {
                content()
            }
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
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xFF040A14))
            .border(0.6.dp, Color(0xFF1E3654), RoundedCornerShape(8.dp))
            .padding(horizontal = 6.dp, vertical = 4.dp)
    ) {
        Text(
            text = value,
            color = valueColor,
            fontWeight = FontWeight.Bold,
            fontSize = 10.5.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = TABULAR_NUMERALS_FEATURE_SETTINGS)
        )
        Text(
            text = label,
            color = Color(0xFF94A3B8),
            fontWeight = FontWeight.Bold,
            fontSize = 8.sp,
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
            .background(Color(0xFF050B16))
            .border(0.6.dp, Color(0xFF213C5E), RoundedCornerShape(999.dp))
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
    iconKind: Mintlayer3dIconKind,
    accent: Color
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Mintlayer3dIconBadge(
            kind = iconKind,
            accentColor = accent,
            badgeSize = 24.dp,
            iconSize = 14.dp
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = title,
            color = accent,
            fontFamily = RobotoMonoFontFamily,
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
    Tactile3dPill(
        label = label,
        selected = selected,
        onClick = onClick,
        accentColor = accent,
        cornerRadius = 10.dp,
        minHeight = 38.dp,
        modifier = modifier
    )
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
                color = TextPrimary,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = subtitle,
                color = TextMuted,
                fontSize = 11.5.sp,
                lineHeight = 15.sp
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = OnAccentPrimary,
                checkedTrackColor = accent,
                uncheckedThumbColor = TextMuted,
                uncheckedTrackColor = SurfaceRecessed
            )
        )
    }
}

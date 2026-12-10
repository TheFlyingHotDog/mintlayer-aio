package com.example.ui.screens
import androidx.compose.ui.text.style.TextOverflow

import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.example.ui.components.LocalGlobalModalsMounted
import com.example.ui.components.LocalSecureDialogPolicy
import com.example.ui.components.PoolOpsGlobalDialogsHost
import com.example.ui.components.StakingAndTxGlobalDialogsHost
import com.example.ui.components.safeReadClipboardText
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.Bech32mDisplayMode
import com.example.data.model.ExchangeType
import com.example.data.model.MintlayerBech32mCodec
import com.example.data.model.MintlayerNetwork
import com.example.data.model.OrderBookHeatmapState
import com.example.data.model.TelemetryHeartbeatState
import com.example.data.model.WalletLabelType
import com.example.data.model.formatBech32mIdentifier
import com.example.ui.components.DraggableHubMenuContainer
import com.example.ui.components.DropdownMenuItem
import com.example.ui.components.DropdownOverlayHost
import com.example.ui.components.HubFloatingMenuHeaderBanner
import com.example.ui.components.LocalBech32mDisplayMode
import com.example.ui.components.LocalCardDisplayMode
import com.example.ui.components.MarketSentimentExpandableDialPanel
import com.example.ui.components.MarketSentimentMetrics
import com.example.ui.components.OrderBookDensityHeatmapExpandablePanel
import com.example.ui.components.SwipeUpDismissDropdownPanel
import com.example.ui.components.ThemeStudioScreen
import com.example.ui.components.TopBarApiHeartbeatDotButton
import com.example.ui.components.TopBarHeatmapPill
import com.example.ui.components.TopBarSentimentPill
import com.example.ui.components.TradingViewChartHubScreen
import com.example.ui.components.computeMarketSentiment
import com.example.ui.components.currentCardSpacing
import com.example.ui.components.fitToSingleLine
import com.example.ui.dialogs.StakingPoolDetailBottomSheet
import com.example.ui.dialogs.WalletDetailBottomSheet
import com.example.ui.theme.AppThemeBorderWidth
import com.example.ui.theme.AppThemeChipCornerRadius
import com.example.ui.theme.AppThemeFlushCardShape
import com.example.ui.theme.AppThemeNavPillShape
import com.example.ui.theme.AppThemeSubCardShape
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.FieryRed
import com.example.ui.theme.MintlayerGreen
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.OnAccentPrimary
import com.example.ui.theme.OnAccentWarning
import com.example.ui.theme.PurpleAccent
import com.example.ui.theme.RobotoMonoFontFamily
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WhaleGold
import com.example.ui.theme.appTheme3dGlossPill
import com.example.ui.theme.appThemeTactileSurface
import com.example.ui.theme.visualThemeAtmosphereBackdrop
import com.example.ui.viewmodel.MintlayerSurveillanceViewModel
import java.util.Locale

data class NavItem(
    val title: String,
    val subtitle: String,
    val testTag: String
)

private enum class ActiveTopAnalyticsPanel {
    NONE,
    SENTIMENT,
    HEATMAP
}

@Composable
fun MainScreen(
    viewModel: MintlayerSurveillanceViewModel,
    modifier: Modifier = Modifier
) {
    val currentNavIndex by viewModel.currentNavIndex.collectAsState()
    val isChartFullScreen by viewModel.isChartFullScreen.collectAsState()
    val isActiveChartFullScreen = currentNavIndex == 1 && isChartFullScreen
    val walletsHubSubTab by viewModel.walletsHubSubTab.collectAsState()
    val intelHubSubTab by viewModel.intelHubSubTab.collectAsState()
    val stakeHubSubTab by viewModel.stakeHubSubTab.collectAsState()
    val poolOpsConfig by viewModel.poolOpsConfig.collectAsState()
    val isStreaming by viewModel.isStreaming.collectAsState()
    val telemetryHeartbeat by viewModel.telemetryHeartbeat.collectAsStateWithLifecycle()
    val alerts by viewModel.alerts.collectAsState()
    val inspectedWallet by viewModel.inspectedWallet.collectAsState()
    val isLoadingWallet by viewModel.isLoadingWallet.collectAsState()
    val inspectedStakingPool by viewModel.inspectedStakingPool.collectAsState()
    val inspectedPoolDelegators by viewModel.inspectedPoolDelegators.collectAsState()
    val isLoadingPoolDelegators by viewModel.isLoadingPoolDelegators.collectAsState()
    val isSyncingFocusedWallet by viewModel.isSyncingFocusedWallet.collectAsState()
    val market by viewModel.marketOverview.collectAsState()
    val executedSpotTrades by viewModel.executedMainnetSpotTrades.collectAsStateWithLifecycle()
    val intelMainnetTrades by viewModel.intelMainnetTrades.collectAsStateWithLifecycle()
    val intelMainnetWithdrawals by viewModel.intelMainnetWithdrawals.collectAsStateWithLifecycle()
    val heatmapState by viewModel.orderBookHeatmapState.collectAsStateWithLifecycle()
    val isSyncingHeatmap by viewModel.isSyncingHeatmap.collectAsStateWithLifecycle()
    val filters by viewModel.filters.collectAsStateWithLifecycle()
    val globalSearchQuery by viewModel.globalSearchQuery.collectAsState()
    val notificationPrefs by viewModel.notificationPreferences.collectAsState()
    val delegationFilterConfig by viewModel.delegationFilterConfig.collectAsState()
    val trackedWallets by viewModel.trackedWallets.collectAsState()
    val walletScopeMode by viewModel.walletScopeMode.collectAsState()

    val sentimentMetrics = remember(executedSpotTrades, intelMainnetWithdrawals, market) {
        computeMarketSentiment(executedSpotTrades, intelMainnetWithdrawals, market)
    }

    val quickPresets = remember(trackedWallets) {
        trackedWallets.take(4).map { it.nickname to it.address }
    }

    var lastPrimaryHubIndex by remember { mutableIntStateOf(0) }
    var isSearchDialogOpen by remember { mutableStateOf(false) }
    var activeTopPanel by remember { mutableStateOf(ActiveTopAnalyticsPanel.NONE) }
    val focusManager = LocalFocusManager.current

    if (currentNavIndex in 0..3 && lastPrimaryHubIndex != currentNavIndex) {
        lastPrimaryHubIndex = currentNavIndex
    }

    LaunchedEffect(isActiveChartFullScreen, currentNavIndex) {
        if ((isActiveChartFullScreen || currentNavIndex >= 4) && activeTopPanel != ActiveTopAnalyticsPanel.NONE) {
            activeTopPanel = ActiveTopAnalyticsPanel.NONE
        }
    }

    BackHandler(
        enabled = isActiveChartFullScreen ||
            activeTopPanel != ActiveTopAnalyticsPanel.NONE ||
            currentNavIndex != 0 ||
            isSearchDialogOpen
    ) {
        if (isActiveChartFullScreen) {
            viewModel.setChartFullScreen(false)
        } else if (isSearchDialogOpen) {
            isSearchDialogOpen = false
        } else if (activeTopPanel != ActiveTopAnalyticsPanel.NONE) {
            activeTopPanel = ActiveTopAnalyticsPanel.NONE
        } else if (currentNavIndex >= 4) {
            viewModel.setNavIndex(lastPrimaryHubIndex)
        } else {
            viewModel.setNavIndex(0)
        }
    }

    // 4 Thumb-Friendly Primary Bottom Hubs (Wallet, Trade, Stake, Explorer)
    val primaryHubItems = remember {
        listOf(
            NavItem("Wallet", "ML & BTC", "nav_wallets"),
            NavItem("Trade", "Swap & Bridge", "nav_chart"),
            NavItem("Stake", "Pools & Rewards", "nav_staking"),
            NavItem("Explorer", "Blocks & Search", "nav_feed")
        )
    }

    CompositionLocalProvider(
        LocalCardDisplayMode provides notificationPrefs.cardDisplayMode,
        LocalBech32mDisplayMode provides notificationPrefs.bech32mDisplayMode,
        LocalGlobalModalsMounted provides true
    ) {
        DropdownOverlayHost {
            BoxWithConstraints(
                modifier = modifier
                    .fillMaxSize()
                    .visualThemeAtmosphereBackdrop(notificationPrefs.visualTheme)
            ) {
                val isCompactHeader = maxWidth < 560.dp
                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    containerColor = Color.Transparent,
                    contentWindowInsets = WindowInsets(0, 0, 0, 0),
                    topBar = {
                        if (!isActiveChartFullScreen) {
                            TopUtilityAndGlobalSearchHeader(
                                sentimentMetrics = sentimentMetrics,
                                heatmapState = heatmapState,
                                telemetryHeartbeat = telemetryHeartbeat,
                                isStreaming = isStreaming,
                                activeExchangeFilter = filters.selectedExchange,
                                activeTopPanel = activeTopPanel,
                                alertsCount = alerts.size,
                                currentNavIndex = currentNavIndex,
                                isCompactHeader = isCompactHeader,
                                onToggleSentimentPanel = {
                                    activeTopPanel = if (activeTopPanel == ActiveTopAnalyticsPanel.SENTIMENT) {
                                        ActiveTopAnalyticsPanel.NONE
                                    } else {
                                        ActiveTopAnalyticsPanel.SENTIMENT
                                    }
                                },
                                onToggleHeatmapPanel = {
                                    val opening = activeTopPanel != ActiveTopAnalyticsPanel.HEATMAP
                                    activeTopPanel = if (opening) {
                                        ActiveTopAnalyticsPanel.HEATMAP
                                    } else {
                                        ActiveTopAnalyticsPanel.NONE
                                    }
                                    if (opening) {
                                        viewModel.ensureOrderBookHeatmapFresh()
                                    }
                                },
                                onOpenHeartbeatDashboard = {
                                    activeTopPanel = ActiveTopAnalyticsPanel.NONE
                                    viewModel.setNavIndex(if (currentNavIndex == 6) lastPrimaryHubIndex else 6)
                                },
                                onOpenAlerts = {
                                    activeTopPanel = ActiveTopAnalyticsPanel.NONE
                                    viewModel.setNavIndex(if (currentNavIndex == 4) lastPrimaryHubIndex else 4)
                                },
                                onOpenThemeStudio = {
                                    activeTopPanel = ActiveTopAnalyticsPanel.NONE
                                    viewModel.setNavIndex(if (currentNavIndex == 7) lastPrimaryHubIndex else 7)
                                },
                                onOpenGuide = {
                                    activeTopPanel = ActiveTopAnalyticsPanel.NONE
                                    viewModel.setNavIndex(if (currentNavIndex == 5) lastPrimaryHubIndex else 5)
                                },
                                onBackToHub = { viewModel.setNavIndex(lastPrimaryHubIndex) }
                            )
                        }
                    },
                    bottomBar = {
                        if (!isActiveChartFullScreen) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(SurfaceElevated)
                                    .testTag("main_bottom_nav")
                            ) {
                                HorizontalDivider(thickness = 0.5.dp, color = BorderSubtle.copy(alpha = 0.65f))
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(androidx.compose.foundation.layout.IntrinsicSize.Min)
                                        .defaultMinSize(minHeight = 56.dp)
                                        .padding(horizontal = 4.dp, vertical = 3.dp),
                                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    primaryHubItems.forEachIndexed { index, item ->
                                        val isSelected = currentNavIndex == index &&
                                            activeTopPanel == ActiveTopAnalyticsPanel.NONE
                                        val slotBackground by animateColorAsState(
                                            targetValue = if (isSelected) NeonCyan else SurfaceElevated,
                                            animationSpec = tween(durationMillis = 220),
                                            label = "bottomNavSlotBg_$index"
                                        )
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier
                                                .weight(1f)
                                                .fillMaxHeight()
                                                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                                .appTheme3dGlossPill(
                                                    containerColor = slotBackground,
                                                    accentColor = NeonCyan,
                                                    cornerRadius = 8.dp,
                                                    isSelected = isSelected,
                                                    insetDp = 1.dp
                                                )
                                                .semantics {
                                                    role = Role.Tab
                                                    selected = isSelected
                                                }
                                                .clickable {
                                                    activeTopPanel = ActiveTopAnalyticsPanel.NONE
                                                    viewModel.setNavIndex(index)
                                                }
                                                .testTag(item.testTag)
                                        ) {
                                            Column(
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.Center,
                                                modifier = Modifier.padding(horizontal = 2.dp, vertical = 3.dp)
                                            ) {
                                                Text(
                                                    text = item.title,
                                                    fontWeight = FontWeight.Black,
                                                    color = if (isSelected) OnAccentPrimary else TextPrimary,
                                                    fontFamily = RobotoMonoFontFamily,
                                                    fontSize = 13.sp,
                                                    lineHeight = 14.sp,
                                                    softWrap = true,
                                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                                    style = TextStyle(
                                                        platformStyle = PlatformTextStyle(includeFontPadding = false)
                                                    )
                                                )
                                                Text(
                                                    text = item.subtitle,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = if (isSelected) OnAccentPrimary.copy(alpha = 0.88f) else TextSecondary,
                                                    fontFamily = RobotoMonoFontFamily,
                                                    fontSize = 11.sp,
                                                    lineHeight = 12.sp,
                                                    softWrap = true,
                                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                                    style = TextStyle(
                                                        platformStyle = PlatformTextStyle(includeFontPadding = false)
                                                    )
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                ) { innerPadding ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                    ) {
                        when {
                            else -> {
                                when (currentNavIndex) {
                                    0 -> UnifiedWalletsHubContainer(
                                        selectedSubTab = walletsHubSubTab,
                                        onSelectSubTab = { viewModel.setWalletsHubSubTab(it) },
                                        onOpenSearchDialog = { isSearchDialogOpen = true },
                                        viewModel = viewModel
                                    )
                                    1 -> TradingViewChartHubScreen(viewModel = viewModel)
                                    2 -> UnifiedIntelHubContainer(
                                        selectedSubTab = stakeHubSubTab,
                                        isPoolOpsPaired = poolOpsConfig != null,
                                        onSelectSubTab = { viewModel.setStakeHubSubTab(it) },
                                        viewModel = viewModel
                                    )
                                    3 -> SurveillanceFeedScreen(viewModel = viewModel)
                                    4 -> AlertsScreen(viewModel = viewModel)
                                    5 -> GuideScreen(
                                        viewModel = viewModel,
                                        floatingMenuXFraction = notificationPrefs.floatingMenuXFraction,
                                        floatingMenuYFraction = notificationPrefs.floatingMenuYFraction,
                                        onFloatingMenuPositionCommitted = { x, y ->
                                            viewModel.updateFloatingMenuPosition(x, y)
                                        },
                                        onOpenRoadmapHub = {
                                            viewModel.setIntelHubSubTab(2)
                                            viewModel.setNavIndex(3)
                                        },
                                        onNavigateToFeature = { targetNavIndex, targetSubTab, _ ->
                                            when (targetNavIndex) {
                                                0 -> targetSubTab?.let { viewModel.setWalletsHubSubTab(it) }
                                                2 -> viewModel.setIntelAnalyticsSection(3)
                                                3 -> targetSubTab?.let { viewModel.setIntelHubSubTab(it) }
                                                4 -> targetSubTab?.let { viewModel.setAlertsSubTab(it) }
                                            }
                                            viewModel.setNavIndex(targetNavIndex)
                                        }
                                    )
                                    6 -> HeartbeatDashboardScreen(viewModel = viewModel)
                                    7 -> ThemeStudioScreen(
                                        activeTheme = notificationPrefs.visualTheme,
                                        onSelectTheme = { viewModel.setVisualTheme(it) }
                                    )
                                }
                            }
                        }
                    }
                }

                // Clean Modal Search Dialog (triggered by top Search icon or Wallet Hub Floating Search Icon)
                if (isSearchDialogOpen) {
                    WalletAndTxSearchDialog(
                        initialQuery = globalSearchQuery,
                        quickPresets = quickPresets,
                        onDismiss = { isSearchDialogOpen = false },
                        onSubmitAddress = { submittedQuery ->
                            val clean = submittedQuery.trim()
                            if (clean.isNotEmpty()) {
                                viewModel.setGlobalSearchQuery(clean)
                                viewModel.openWalletInLiveTracker(clean)
                            }
                            isSearchDialogOpen = false
                            focusManager.clearFocus()
                        }
                    )
                }

                // Inspected Wallet BottomSheet
                inspectedWallet?.let { walletSummary ->
                    WalletDetailBottomSheet(
                        wallet = walletSummary,
                        currentPriceUsd = market.price,
                        isStreaming = isStreaming,
                        isSyncing = isLoadingWallet || isSyncingFocusedWallet,
                        onSyncNow = { viewModel.syncInspectedWalletNow() },
                        onDismiss = { viewModel.closeInspectedWallet() },
                        onOpenInTracker = null,
                        onSaveWallet = { address, nickname, category, notes, alertsEnabled ->
                            viewModel.saveTrackedWallet(address, nickname, category, notes, alertsEnabled)
                        },
                        onToggleWalletAlerts = { address, enabled ->
                            viewModel.setTrackedWalletAlertsEnabled(address, enabled)
                        },
                        onRemoveWallet = { address ->
                            viewModel.removeTrackedWallet(address)
                        },
                        delegationFilterConfig = delegationFilterConfig,
                        onResetDelegationFilter = { viewModel.resetDelegationFilter() },
                        walletScopeMode = walletScopeMode,
                        onSelectScopeMode = { viewModel.setWalletScopeMode(it) }
                    )
                }

                // Inspected Staking Pool Deep-Dive BottomSheet
                inspectedStakingPool?.let { poolEntry ->
                    StakingPoolDetailBottomSheet(
                        pool = poolEntry,
                        delegators = inspectedPoolDelegators,
                        isLoadingDelegators = isLoadingPoolDelegators,
                        spotPriceUsd = market.price,
                        onDismiss = { viewModel.closeInspectedStakingPool() },
                        onTrackWallet = { addr ->
                            viewModel.closeInspectedStakingPool()
                            viewModel.openWalletInLiveTracker(addr)
                        }
                    )
                }

                // P1-19: Root-mounted global hosts for PoolOps deep links/cold decommission,
                // Staking action sheets, and Transaction detail sheets (never disposed by LazyColumn scroll).
                PoolOpsGlobalDialogsHost(viewModel = viewModel)
                StakingAndTxGlobalDialogsHost(viewModel = viewModel)
            }
        }
    }
}

@Composable
private fun TopUtilityAndGlobalSearchHeader(
    sentimentMetrics: MarketSentimentMetrics,
    heatmapState: OrderBookHeatmapState,
    telemetryHeartbeat: TelemetryHeartbeatState,
    isStreaming: Boolean,
    activeExchangeFilter: ExchangeType?,
    activeTopPanel: ActiveTopAnalyticsPanel,
    alertsCount: Int,
    currentNavIndex: Int,
    isCompactHeader: Boolean,
    onToggleSentimentPanel: () -> Unit,
    onToggleHeatmapPanel: () -> Unit,
    onOpenHeartbeatDashboard: () -> Unit,
    onOpenAlerts: () -> Unit,
    onOpenThemeStudio: () -> Unit,
    onOpenGuide: () -> Unit,
    onBackToHub: () -> Unit
) {
    val isHeartbeatActive = currentNavIndex == 6
    val isAlertsStreamActive = currentNavIndex == 4
    val isThemeStudioActive = currentNavIndex == 7

    @Composable
    fun AlertsHeaderIconButton(modifier: Modifier = Modifier) {
        val slotBackground by animateColorAsState(
            targetValue = if (isAlertsStreamActive) NeonCyan else SurfaceElevated,
            animationSpec = tween(durationMillis = 220),
            label = "topBarAlertsSlotBg"
        )
        val iconTint = if (isAlertsStreamActive) OnAccentPrimary else TextPrimary
        Box(
            modifier = modifier
                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                .clip(RectangleShape)
                .appTheme3dGlossPill(
                    containerColor = slotBackground,
                    accentColor = if (alertsCount > 0) WhaleGold else NeonCyan,
                    cornerRadius = 11.dp,
                    isSelected = isAlertsStreamActive,
                    insetDp = 2.dp
                )
                .clickable { onOpenAlerts() }
                .testTag("nav_alerts"),
            contentAlignment = Alignment.Center
        ) {
            if (alertsCount > 0) {
                BadgedBox(
                    badge = {
                        Badge(containerColor = WhaleGold, contentColor = OnAccentWarning) {
                            Text(
                                text = alertsCount.coerceAtMost(99).toString(),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                ) {
                    Icon(
                        imageVector = Icons.Default.Notifications,
                        contentDescription = "Alerts",
                        tint = iconTint,
                        modifier = Modifier.size(20.dp)
                    )
                }
            } else {
                Icon(
                    imageVector = Icons.Default.Notifications,
                    contentDescription = "Alerts",
                    tint = iconTint,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }

    @Composable
    fun ThemeHeaderIconButton(modifier: Modifier = Modifier) {
        val slotBackground by animateColorAsState(
            targetValue = if (isThemeStudioActive) NeonCyan else SurfaceElevated,
            animationSpec = tween(durationMillis = 220),
            label = "topBarThemeSlotBg"
        )
        Box(
            modifier = modifier
                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                .clip(RectangleShape)
                .appTheme3dGlossPill(
                    containerColor = slotBackground,
                    accentColor = NeonCyan,
                    cornerRadius = 11.dp,
                    isSelected = isThemeStudioActive,
                    insetDp = 2.dp
                )
                .clickable { onOpenThemeStudio() }
                .testTag("nav_theme_studio"),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.Palette,
                contentDescription = "Theme Studio",
                tint = if (isThemeStudioActive) OnAccentPrimary else NeonCyan,
                modifier = Modifier.size(20.dp)
            )
        }
    }

    @Composable
    fun GuideHeaderIconButton(modifier: Modifier = Modifier) {
        val isGuideActive = currentNavIndex == 5
        val slotBackground by animateColorAsState(
            targetValue = if (isGuideActive) NeonCyan else SurfaceElevated,
            animationSpec = tween(durationMillis = 220),
            label = "topBarGuideSlotBg"
        )
        Box(
            modifier = modifier
                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                .clip(RectangleShape)
                .appTheme3dGlossPill(
                    containerColor = slotBackground,
                    accentColor = NeonCyan,
                    cornerRadius = 11.dp,
                    isSelected = isGuideActive,
                    insetDp = 2.dp
                )
                .clickable { onOpenGuide() }
                .testTag("nav_guide"),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.MenuBook,
                contentDescription = "Guide",
                tint = if (isGuideActive) OnAccentPrimary else TextPrimary,
                modifier = Modifier.size(20.dp)
            )
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(SurfaceElevated)
    ) {
        if (currentNavIndex >= 4) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("header_subpage_seamless_row"),
                horizontalArrangement = Arrangement.spacedBy(0.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .weight(2f)
                        .fillMaxHeight()
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .clip(RectangleShape)
                        .appTheme3dGlossPill(
                            containerColor = SurfaceElevated,
                            accentColor = NeonCyan,
                            cornerRadius = 11.dp,
                            isSelected = false,
                            insetDp = 2.dp
                        )
                        .clickable { onBackToHub() }
                        .padding(horizontal = 8.dp)
                        .testTag("header_back_to_hub_btn"),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back to Hub",
                        tint = NeonCyan,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (isCompactHeader) {
                            "BACK"
                        } else {
                            when {
                                isHeartbeatActive -> "HEARTBEAT • BACK"
                                isThemeStudioActive -> "THEMES • BACK"
                                currentNavIndex == 4 -> "ALERTS • BACK"
                                else -> "GUIDE • BACK"
                            }
                        },
                        color = NeonCyan,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        softWrap = true
                    )
                }

                TopBarApiHeartbeatDotButton(
                    heartbeat = telemetryHeartbeat,
                    isStreaming = isStreaming,
                    isSelected = isHeartbeatActive,
                    onClick = onOpenHeartbeatDashboard,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
                AlertsHeaderIconButton(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
                ThemeHeaderIconButton(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
                GuideHeaderIconButton(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("header_evenly_spaced_icon_row"),
                horizontalArrangement = Arrangement.spacedBy(0.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TopBarApiHeartbeatDotButton(
                    heartbeat = telemetryHeartbeat,
                    isStreaming = isStreaming,
                    isSelected = isHeartbeatActive,
                    onClick = onOpenHeartbeatDashboard,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
                AlertsHeaderIconButton(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
                ThemeHeaderIconButton(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
                GuideHeaderIconButton(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
            }
        }

        HorizontalDivider(color = BorderSubtle.copy(alpha = 0.65f))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WalletAndTxSearchDialog(
    initialQuery: String,
    quickPresets: List<Pair<String, String>>,
    onDismiss: () -> Unit,
    onSubmitAddress: (String) -> Unit
) {
    val context = LocalContext.current
    var query by remember(initialQuery) { mutableStateOf(initialQuery) }
    val trimmedQuery = query.trim()
    val looksLikeBech32Candidate = trimmedQuery.contains('1') &&
        trimmedQuery.none { it.isWhitespace() } &&
        trimmedQuery.length >= 10
    val searchBech32 = remember(trimmedQuery) {
        if (looksLikeBech32Candidate) MintlayerBech32mCodec.validate(trimmedQuery) else null
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(securePolicy = LocalSecureDialogPolicy.current),
        containerColor = SurfaceDark,
        modifier = Modifier.testTag("wallet_search_dialog"),
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Search,
                    contentDescription = null,
                    tint = NeonCyan,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = "LOOK UP ADDRESS OR POOL",
                    style = MaterialTheme.typography.titleMedium,
                    color = NeonCyan,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    softWrap = true
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = {
                        Text(
                            text = "Mainnet Bech32m (mtc1 / mpool1 / mdelg1) or nickname",
                            fontSize = 14.sp,
                            softWrap = true
                        )
                    },
                    textStyle = TextStyle(
                        color = TextPrimary,
                        fontFamily = RobotoMonoFontFamily,
                        fontSize = 14.sp
                    ),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(
                        onSearch = {
                            if (trimmedQuery.isNotEmpty()) onSubmitAddress(trimmedQuery)
                        }
                    ),
                    trailingIcon = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (query.isNotEmpty()) {
                                IconButton(
                                    onClick = { query = "" },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("clear_tracker_search_btn")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Clear,
                                        contentDescription = "Clear Search",
                                        tint = TextMuted,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            IconButton(
                                onClick = {
                                    val clip = safeReadClipboardText(context)
                                    if (!clip.isNullOrBlank()) {
                                        query = clip
                                    }
                                },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("paste_tracker_search_btn")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ContentPaste,
                                    contentDescription = "Paste Wallet Address",
                                    tint = NeonCyan,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    },
                    shape = RoundedCornerShape(10.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = NeonCyan,
                        unfocusedBorderColor = BorderSubtle,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        focusedContainerColor = SurfaceElevated,
                        unfocusedContainerColor = SurfaceElevated
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("wallet_tracker_search_input")
                )

                if (searchBech32 != null) {
                    Text(
                        text = if (searchBech32.isValidMainnet) {
                            "✓ ${searchBech32.diagnosticMessage}"
                        } else {
                            "⚠ ${searchBech32.diagnosticMessage}"
                        },
                        color = if (searchBech32.isValidMainnet) MintlayerGreen else FieryRed,
                        fontFamily = RobotoMonoFontFamily,
                        fontSize = 14.sp,
                        softWrap = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("tracker_search_bech32m_diagnostic")
                    )
                }

                if (quickPresets.isNotEmpty()) {
                    Text(
                        text = "SAVED SHORTCUTS",
                        color = TextSecondary,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        softWrap = true
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        quickPresets.forEach { (label, addr) ->
                            Box(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(AppThemeChipCornerRadius))
                                    .appTheme3dGlossPill(
                                        containerColor = SurfaceElevated,
                                        accentColor = NeonCyan,
                                        cornerRadius = AppThemeChipCornerRadius,
                                        isSelected = false
                                    )
                                    .clickable { onSubmitAddress(addr) }
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = label,
                                    color = NeonCyan,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp,
                                    softWrap = true
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSubmitAddress(trimmedQuery) },
                enabled = trimmedQuery.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = NeonCyan,
                    contentColor = OnAccentPrimary,
                    disabledContainerColor = SurfaceElevated
                ),
                modifier = Modifier.testTag("global_search_submit_btn")
            ) {
                Text(
                    text = "INSPECT",
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(
                    text = "Cancel",
                    color = TextMuted,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    )
}

@Composable
private fun UnifiedWalletsHubContainer(
    selectedSubTab: Int,
    onSelectSubTab: (Int) -> Unit,
    onOpenSearchDialog: () -> Unit,
    viewModel: MintlayerSurveillanceViewModel
) {
    var selectedEntityFilter by remember { mutableStateOf<WalletLabelType?>(null) }
    var requestAddWalletCounter by remember { mutableIntStateOf(0) }
    var requestManageWalletsCounter by remember { mutableIntStateOf(0) }
    var requestLinkDerivedCounter by remember { mutableIntStateOf(0) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBackground)
    ) {
        // Clean inline Wallet mode bar (zero floating edge bubbles blocking content)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(SurfaceElevated)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            listOf(
                Triple(0, "MY WALLET", "nav_tracker"),
                Triple(1, "ADDRESS BOOK", "nav_wallets_watchlist")
            ).forEach { (idx, label, tag) ->
                val selected = selectedSubTab == idx
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 42.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (selected) NeonCyan else SurfaceDark)
                        .border(
                            width = 1.dp,
                            color = if (selected) NeonCyan else BorderSubtle,
                            shape = RoundedCornerShape(8.dp)
                        )
                        .clickable { onSelectSubTab(idx) }
                        .padding(horizontal = 8.dp, vertical = 8.dp)
                        .testTag(tag)
                ) {
                    Text(
                        text = label,
                        color = if (selected) OnAccentPrimary else TextSecondary,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Black,
                        fontSize = 12.sp,
                        lineHeight = 15.sp,
                        softWrap = true,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                }
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .defaultMinSize(minWidth = 42.dp, minHeight = 42.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(SurfaceDark)
                    .border(1.dp, MintlayerGreen.copy(alpha = 0.65f), RoundedCornerShape(8.dp))
                    .clickable(
                        role = Role.Button,
                        onClickLabel = "Save address or pool",
                        onClick = {
                            if (selectedSubTab != 1) {
                                onSelectSubTab(1)
                            }
                            requestAddWalletCounter++
                        }
                    )
                    .padding(horizontal = 10.dp, vertical = 8.dp)
                    .testTag("wallet_add_inline_btn")
            ) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = "Save address or pool",
                    tint = MintlayerGreen,
                    modifier = Modifier.size(18.dp)
                )
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .defaultMinSize(minWidth = 42.dp, minHeight = 42.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(SurfaceDark)
                    .border(1.dp, NeonCyan.copy(alpha = 0.65f), RoundedCornerShape(8.dp))
                    .clickable(
                        role = Role.Button,
                        onClickLabel = "Look up address or pool",
                        onClick = onOpenSearchDialog
                    )
                    .padding(horizontal = 10.dp, vertical = 8.dp)
                    .testTag("wallet_search_inline_btn")
            ) {
                Icon(
                    imageVector = Icons.Default.Search,
                    contentDescription = "Look up address or pool",
                    tint = NeonCyan,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        HorizontalDivider(thickness = 0.5.dp, color = BorderSubtle.copy(alpha = 0.7f))

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when (selectedSubTab) {
                0 -> PersonalSelfCustodyWalletScreen(viewModel = viewModel)
                else -> WalletExplorerScreen(
                    viewModel = viewModel,
                    selectedSectionIndex = 0,
                    selectedEntityFilter = selectedEntityFilter,
                    onClearEntityFilter = { selectedEntityFilter = null },
                    requestAddWalletCounter = requestAddWalletCounter,
                    onAddWalletRequestConsumed = { requestAddWalletCounter = 0 }
                )
            }
        }
    }
}

@Composable
private fun PersonalSelfCustodyWalletScreen(
    viewModel: MintlayerSurveillanceViewModel,
    modifier: Modifier = Modifier
) {
    val spacing = currentCardSpacing()

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBackground)
            .testTag("live_wallet_tracker_screen"),
        contentPadding = PaddingValues(
            start = spacing.listContentPadding,
            end = spacing.listContentPadding,
            top = spacing.listContentPadding,
            bottom = 64.dp
        ),
        verticalArrangement = Arrangement.spacedBy(spacing.cardVerticalGap)
    ) {
        item(key = "non_custodial_wallet_core") {
            com.example.ui.components.NonCustodialWalletHost(viewModel = viewModel)
        }
    }
}

@Composable
private fun UnifiedIntelHubContainer(
    selectedSubTab: Int,
    isPoolOpsPaired: Boolean,
    onSelectSubTab: (Int) -> Unit,
    viewModel: MintlayerSurveillanceViewModel
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBackground)
            .testTag("stake_tab_container")
    ) {
        // Clean inline Stake mode bar matching MY WALLET | SAVED ADDRESSES
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(SurfaceElevated)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            listOf(
                Triple(0, "DELEGATE & POOLS", "stake_subtab_delegate"),
                Triple(1, "POOL OPERATOR", "stake_subtab_pool_operator")
            ).forEach { (idx, label, tag) ->
                val selected = selectedSubTab == idx
                val activeAccent = if (idx == 1) WhaleGold else NeonCyan
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 42.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (selected) activeAccent else SurfaceDark)
                        .border(
                            width = 1.dp,
                            color = if (selected) activeAccent else BorderSubtle,
                            shape = RoundedCornerShape(8.dp)
                        )
                        .clickable { onSelectSubTab(idx) }
                        .padding(horizontal = 8.dp, vertical = 8.dp)
                        .testTag(tag)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (idx == 1 && isPoolOpsPaired) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(if (selected) OnAccentPrimary else MintlayerGreen)
                            )
                        }
                        Text(
                            text = label,
                            color = if (selected) OnAccentPrimary else TextSecondary,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Black,
                            fontSize = 12.sp,
                            lineHeight = 15.sp,
                            softWrap = true,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                    }
                }
            }
        }
        HorizontalDivider(thickness = 0.5.dp, color = BorderSubtle.copy(alpha = 0.7f))

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when (selectedSubTab) {
                1 -> PoolOperatorHubScreen(viewModel = viewModel)
                else -> MarketAnalyticsScreen(
                    viewModel = viewModel,
                    selectedSection = 3,
                    onOpenPoolOperatorHub = { onSelectSubTab(1) }
                )
            }
        }
    }
}

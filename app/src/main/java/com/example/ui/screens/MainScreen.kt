package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.PushPin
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.local.TrackedWalletEntity
import com.example.data.model.Bech32mValidationStatus
import com.example.data.model.MintlayerBech32mCodec
import com.example.data.model.TelemetryHeartbeatState
import com.example.data.model.formatBech32mIdentifier
import com.example.ui.components.AppUpdateNoticeBanner
import com.example.ui.components.DropdownOverlayHost
import com.example.ui.components.LocalBech32mDisplayMode
import com.example.ui.components.LocalCardDisplayMode
import com.example.ui.components.LocalGlobalModalsMounted
import com.example.ui.components.Mintlayer3dIcon
import com.example.ui.components.Mintlayer3dIconBadge
import com.example.ui.components.Mintlayer3dIconKind
import com.example.ui.components.PoolOpsGlobalDialogsHost
import com.example.ui.components.StakingAndTxGlobalDialogsHost
import com.example.ui.components.Tactile3dButton
import com.example.ui.components.Tactile3dIconButton
import com.example.ui.components.Tactile3dPill
import com.example.ui.components.ThemeStudioScreen
import com.example.ui.components.TopBarApiHeartbeatDotButton
import com.example.ui.components.TradingViewChartHubScreen
import com.example.ui.components.currentCardSpacing
import com.example.ui.components.openValidatedAppReleaseUrl
import com.example.ui.components.rememberTactilePressProgress
import com.example.ui.components.safeReadClipboardText
import com.example.ui.dialogs.AppSelfUpdateDialog
import com.example.ui.dialogs.StakingPoolDetailBottomSheet
import com.example.ui.dialogs.WalletDetailBottomSheet
import com.example.ui.theme.ActiveVisualThemeState
import com.example.ui.theme.AppThemeChipCornerRadius
import com.example.ui.theme.AppThemeNavPillCornerRadius
import com.example.ui.theme.AppThemeSubCardCornerRadius
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.FieryRed
import com.example.ui.theme.MintlayerGreen
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.OnAccentPrimary
import com.example.ui.theme.OnAccentWarning
import com.example.ui.theme.RobotoMonoFontFamily
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.SurfaceRecessed
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WhaleGold
import com.example.ui.theme.appTheme3dGlossPill
import com.example.ui.theme.appTheme3dSunkenWell
import com.example.ui.theme.appThemeTactileSurface
import com.example.ui.theme.visualThemeAtmosphereBackdrop
import com.example.ui.viewmodel.MintlayerSurveillanceViewModel
import com.example.ui.viewmodel.filterAddressBookForSearch
import com.example.ui.viewmodel.resolveAddressBookLookup
import com.example.util.AppSelfUpdateState
import com.example.util.AppSelfUpdater
import com.example.util.AppUpdateChecker

data class NavItem(
    val title: String,
    val subtitle: String,
    val testTag: String,
    val iconKind: Mintlayer3dIconKind
)

@Composable
fun MainScreen(
    viewModel: MintlayerSurveillanceViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentNavIndex by viewModel.currentNavIndex.collectAsState()
    val isChartFullScreen by viewModel.isChartFullScreen.collectAsState()
    val isActiveChartFullScreen = currentNavIndex == 1 && isChartFullScreen
    val walletsHubSubTab by viewModel.walletsHubSubTab.collectAsState()
    val stakeHubSubTab by viewModel.stakeHubSubTab.collectAsState()
    val poolOpsConfig by viewModel.poolOpsConfig.collectAsState()
    val isStreaming by viewModel.isStreaming.collectAsState()
    val telemetryHeartbeat by viewModel.telemetryHeartbeat.collectAsStateWithLifecycle()
    val alerts by viewModel.alerts.collectAsState()
    val appUpdateNotice by viewModel.appUpdateNotice.collectAsState()
    val appSelfUpdateState by viewModel.appSelfUpdateState.collectAsState()
    val isAppUpdateDialogOpen by viewModel.isAppUpdateDialogOpen.collectAsState()
    val pendingInstallConfirmIntent by viewModel.pendingInstallConfirmIntent.collectAsState()
    val isAppLocked by viewModel.isAppLocked.collectAsState()
    val inspectedWallet by viewModel.inspectedWallet.collectAsState()
    val isLoadingWallet by viewModel.isLoadingWallet.collectAsState()
    val inspectedStakingPool by viewModel.inspectedStakingPool.collectAsState()
    val inspectedPoolDelegators by viewModel.inspectedPoolDelegators.collectAsState()
    val isLoadingPoolDelegators by viewModel.isLoadingPoolDelegators.collectAsState()
    val isSyncingFocusedWallet by viewModel.isSyncingFocusedWallet.collectAsState()
    val market by viewModel.marketOverview.collectAsState()
    val observedBlockTimeSec by viewModel.poolOpsObservedBlockTimeSec.collectAsState()
    val globalSearchQuery by viewModel.globalSearchQuery.collectAsState()
    val notificationPrefs by viewModel.notificationPreferences.collectAsState()
    val delegationFilterConfig by viewModel.delegationFilterConfig.collectAsState()
    val trackedWallets by viewModel.trackedWallets.collectAsState()
    val walletScopeMode by viewModel.walletScopeMode.collectAsState()
    val stakingPoolLeaderboard by viewModel.stakingPoolLeaderboard.collectAsState()
    val leaderboardPoolNamesById = remember(stakingPoolLeaderboard) {
        stakingPoolLeaderboard
            .filter { it.poolId.isNotBlank() && it.poolName.isNotBlank() }
            .associate { it.poolId.trim().lowercase(java.util.Locale.US) to it.poolName }
    }

    var lastPrimaryHubIndex by remember { mutableIntStateOf(0) }
    var isSearchDialogOpen by remember { mutableStateOf(false) }
    var isBackgrounded by remember(lifecycleOwner) { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current

    val installUnknownAppsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        viewModel.onResumeAfterInstallPermissionCheck()
    }

    LaunchedEffect(pendingInstallConfirmIntent, isAppLocked) {
        if (isAppLocked) return@LaunchedEffect
        val confirmIntent = pendingInstallConfirmIntent ?: return@LaunchedEffect
        viewModel.consumePendingInstallConfirmIntent()
        runCatching { context.startActivity(confirmIntent) }
    }

    if (currentNavIndex in 0..3 && lastPrimaryHubIndex != currentNavIndex) {
        lastPrimaryHubIndex = currentNavIndex
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> isBackgrounded = false
                Lifecycle.Event.ON_RESUME -> viewModel.onResumeAfterInstallPermissionCheck()
                Lifecycle.Event.ON_STOP -> isBackgrounded = true
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.setPoolOpsForegroundActive(false)
        }
    }

    LaunchedEffect(isBackgrounded, isAppLocked) {
        viewModel.setPoolOpsForegroundActive(!isBackgrounded && !isAppLocked)
    }

    BackHandler(
        enabled = isActiveChartFullScreen ||
            currentNavIndex != 0 ||
            isSearchDialogOpen
    ) {
        if (isActiveChartFullScreen) {
            viewModel.setChartFullScreen(false)
        } else if (isSearchDialogOpen) {
            isSearchDialogOpen = false
        } else if (currentNavIndex >= 4) {
            viewModel.setNavIndex(lastPrimaryHubIndex)
        } else {
            viewModel.setNavIndex(0)
        }
    }

    // 4 Thumb-Friendly Primary Bottom Hubs (Wallet, Trade, Stake, Explorer)
    val primaryHubItems = remember {
        listOf(
            NavItem("Wallet", "ML & BTC", "nav_wallets", Mintlayer3dIconKind.WALLET_VAULT),
            NavItem("Trade", "Swap & Bridge", "nav_chart", Mintlayer3dIconKind.DEX_SWAP_BRIDGE),
            NavItem("Stake", "Pools & Ops", "nav_staking", Mintlayer3dIconKind.STAKING_POOLS),
            NavItem("Explorer", "Radar & Tip", "nav_feed", Mintlayer3dIconKind.RADAR_EXPLORER)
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
                                telemetryHeartbeat = telemetryHeartbeat,
                                isStreaming = isStreaming,
                                alertsCount = alerts.size,
                                currentNavIndex = currentNavIndex,
                                isCompactHeader = isCompactHeader,
                                onOpenHeartbeatDashboard = {
                                    viewModel.setNavIndex(if (currentNavIndex == 6) lastPrimaryHubIndex else 6)
                                },
                                onOpenAlerts = {
                                    viewModel.setNavIndex(if (currentNavIndex == 4) lastPrimaryHubIndex else 4)
                                },
                                onOpenThemeStudio = {
                                    viewModel.setNavIndex(if (currentNavIndex == 7) lastPrimaryHubIndex else 7)
                                },
                                onOpenGuide = {
                                    viewModel.setNavIndex(if (currentNavIndex == 5) lastPrimaryHubIndex else 5)
                                },
                                onBackToHub = { viewModel.setNavIndex(lastPrimaryHubIndex) }
                            )
                        }
                    },
                    bottomBar = {
                        if (!isActiveChartFullScreen) {
                            val navDockShape = RoundedCornerShape(22.dp)
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(Color.Transparent)
                                    .pointerInput(Unit) {
                                        awaitEachGesture {
                                            val down = awaitFirstDown(
                                                requireUnconsumed = true,
                                                pass = PointerEventPass.Main
                                            )
                                            down.consume()
                                            waitForUpOrCancellation(PointerEventPass.Main)?.consume()
                                        }
                                    }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                                    .testTag("main_bottom_nav")
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(androidx.compose.foundation.layout.IntrinsicSize.Min)
                                        .defaultMinSize(minHeight = 62.dp)
                                        .appThemeTactileSurface(shape = navDockShape)
                                        .clip(navDockShape)
                                        .background(SurfaceDark)
                                        .appTheme3dSunkenWell(
                                            containerColor = SurfaceRecessed,
                                            accentColor = NeonCyan,
                                            cornerRadius = 22.dp,
                                            insetDp = 2.dp
                                        )
                                        .padding(horizontal = 6.dp, vertical = 5.dp),
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    primaryHubItems.forEachIndexed { index, item ->
                                        val isSelected = currentNavIndex == index
                                        val interactionSource = remember { MutableInteractionSource() }
                                        val pressProgress = rememberTactilePressProgress(interactionSource)
                                        val slotBackground by animateColorAsState(
                                            targetValue = if (isSelected) NeonCyan else SurfaceElevated,
                                            animationSpec = tween(durationMillis = 200),
                                            label = "bottomNavSlotBg_$index"
                                        )
                                        val pillShape = RoundedCornerShape(17.dp)
                                        val iconAccent = when {
                                            isSelected -> OnAccentPrimary
                                            ActiveVisualThemeState.isChromostereopsis -> BorderSubtle
                                            else -> NeonCyan
                                        }
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier
                                                .weight(1f)
                                                .fillMaxHeight()
                                                .defaultMinSize(minWidth = 48.dp, minHeight = 52.dp)
                                                .clip(pillShape)
                                                .appTheme3dGlossPill(
                                                    containerColor = slotBackground,
                                                    accentColor = NeonCyan,
                                                    cornerRadius = 17.dp,
                                                    isSelected = isSelected,
                                                    pressProgressProvider = { pressProgress.value }
                                                )
                                                .semantics {
                                                    role = Role.Tab
                                                    selected = isSelected
                                                }
                                                .clickable(
                                                    interactionSource = interactionSource,
                                                    indication = null
                                                ) {
                                                    viewModel.setNavIndex(index)
                                                }
                                                .testTag(item.testTag)
                                        ) {
                                            Column(
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
                                                modifier = Modifier.padding(horizontal = 3.dp, vertical = 4.dp)
                                            ) {
                                                Mintlayer3dIcon(
                                                    kind = item.iconKind,
                                                    size = 19.dp,
                                                    accentColor = iconAccent,
                                                    secondaryColor = if (isSelected) OnAccentPrimary.copy(alpha = 0.85f) else Color.Unspecified
                                                )
                                                Text(
                                                    text = item.title,
                                                    fontWeight = if (isSelected) FontWeight.Black else FontWeight.Bold,
                                                    color = if (isSelected) OnAccentPrimary else TextPrimary,
                                                    fontFamily = RobotoMonoFontFamily,
                                                    fontSize = 11.5.sp,
                                                    lineHeight = 13.sp,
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
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                    ) {
                        if (!isActiveChartFullScreen) {
                            appUpdateNotice?.let { notice ->
                                AppUpdateNoticeBanner(
                                    notice = notice,
                                    onOpenRelease = { url -> openValidatedAppReleaseUrl(context, url) },
                                    onDismiss = { viewModel.dismissAppUpdateNotice(notice.latestVersionTag) },
                                    updateState = appSelfUpdateState,
                                    onInstallInApp = { viewModel.startAppSelfUpdate(notice) },
                                    onOpenUpdateDialog = { viewModel.openAppUpdateDialog() },
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                        ) {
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
                                            1 -> viewModel.setTradeHubSubTab(targetSubTab ?: 0)
                                            2 -> viewModel.setStakeHubSubTab(targetSubTab ?: 0)
                                            3 -> viewModel.setIntelHubSubTab(targetSubTab ?: 0)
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

                // Clean Modal Search Dialog (triggered by top Search icon or Wallet Hub Floating Search Icon)
                if (isSearchDialogOpen) {
                    WalletAndTxSearchDialog(
                        initialQuery = globalSearchQuery,
                        trackedWallets = trackedWallets,
                        onTogglePin = { address, pinned ->
                            viewModel.setTrackedWalletPinned(address, pinned)
                        },
                        onDismiss = { isSearchDialogOpen = false },
                        onSubmitAddress = { submittedQuery ->
                            val resolved = viewModel.resolveAddressBookLookup(submittedQuery)
                            if (resolved.isNotEmpty()) {
                                viewModel.setGlobalSearchQuery(resolved)
                                viewModel.openWalletInLiveTracker(resolved)
                            }
                            isSearchDialogOpen = false
                            focusManager.clearFocus()
                        }
                    )
                }

                // Inspected Wallet BottomSheet
                inspectedWallet?.let { walletSummary ->
                    val inspectedIsPinned = trackedWallets.any {
                        it.address.equals(walletSummary.address, ignoreCase = true) && it.isPinned
                    }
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
                        isPinned = inspectedIsPinned,
                        onToggleWalletPinned = { address, pinned ->
                            viewModel.setTrackedWalletPinned(address, pinned)
                        },
                        onSaveWalletWithPin = { address, nickname, category, notes, alertsEnabled, pinned ->
                            viewModel.saveTrackedWallet(address, nickname, category, notes, alertsEnabled, isPinned = pinned)
                        },
                        onRemoveWallet = { address ->
                            viewModel.removeTrackedWallet(address)
                        },
                        delegationFilterConfig = delegationFilterConfig,
                        onResetDelegationFilter = { viewModel.resetDelegationFilter() },
                        walletScopeMode = walletScopeMode,
                        onSelectScopeMode = { viewModel.setWalletScopeMode(it) },
                        poolNamesById = leaderboardPoolNamesById,
                        onInspectUnbondingTx = { txId -> viewModel.lookupExplorerEntity(txId) },
                        currentChainHeight = market.latestBlockHeight,
                        observedBlockTimeSec = observedBlockTimeSec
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

                if (isAppUpdateDialogOpen) {
                    appUpdateNotice?.let { notice ->
                        AppSelfUpdateDialog(
                            notice = notice,
                            updateState = appSelfUpdateState,
                            deviceAbi = AppUpdateChecker.resolveRecommendedApkAbi(),
                            onStartDownload = { viewModel.startAppSelfUpdate(notice) },
                            onConfirmMeteredDownload = { viewModel.confirmMeteredAppSelfUpdate() },
                            onCancelDownload = { viewModel.cancelAppSelfUpdate() },
                            onOpenInstallPermissionSettings = {
                                runCatching {
                                    installUnknownAppsLauncher.launch(
                                        AppSelfUpdater.createInstallUnknownAppsIntent(context.packageName)
                                    )
                                }
                            },
                            onInstallReadyApk = {
                                val st = appSelfUpdateState
                                when {
                                    st is AppSelfUpdateState.ReadyToInstall ->
                                        viewModel.installStagedAppUpdate(notice, st.stagedApkPath, st.verifiedSha256)
                                    st is AppSelfUpdateState.Failed && st.stagedApkPath != null && st.verifiedSha256 != null ->
                                        viewModel.installStagedAppUpdate(notice, st.stagedApkPath, st.verifiedSha256)
                                    else -> viewModel.startAppSelfUpdate(notice)
                                }
                            },
                            onReopenInstallPrompt = {
                                AppSelfUpdater.reopenPendingInstallConfirmation(context)
                            },
                            onOpenGitHub = { openValidatedAppReleaseUrl(context, notice.releaseUrl) },
                            onDismiss = { viewModel.closeAppUpdateDialog() }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TopUtilityAndGlobalSearchHeader(
    telemetryHeartbeat: TelemetryHeartbeatState,
    isStreaming: Boolean,
    alertsCount: Int,
    currentNavIndex: Int,
    isCompactHeader: Boolean,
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
        val interactionSource = remember { MutableInteractionSource() }
        val pressProgress = rememberTactilePressProgress(interactionSource)
        val slotBackground by animateColorAsState(
            targetValue = if (isAlertsStreamActive) NeonCyan else SurfaceElevated,
            animationSpec = tween(durationMillis = 200),
            label = "topBarAlertsSlotBg"
        )
        val iconTint = when {
            isAlertsStreamActive -> OnAccentPrimary
            ActiveVisualThemeState.isChromostereopsis -> BorderSubtle
            else -> TextPrimary
        }
        Box(
            modifier = modifier
                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                .clip(RectangleShape)
                .appTheme3dGlossPill(
                    containerColor = slotBackground,
                    accentColor = if (alertsCount > 0) WhaleGold else NeonCyan,
                    cornerRadius = 11.dp,
                    isSelected = isAlertsStreamActive,
                    insetDp = 2.dp,
                    pressProgressProvider = { pressProgress.value }
                )
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = onOpenAlerts
                )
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
                    Mintlayer3dIcon(
                        kind = Mintlayer3dIconKind.ALERTS_BELL,
                        size = 21.dp,
                        accentColor = iconTint,
                        statusDotColor = WhaleGold,
                        contentDescriptionText = "Alerts"
                    )
                }
            } else {
                Mintlayer3dIcon(
                    kind = Mintlayer3dIconKind.ALERTS_BELL,
                    size = 21.dp,
                    accentColor = iconTint,
                    contentDescriptionText = "Alerts"
                )
            }
        }
    }

    @Composable
    fun ThemeHeaderIconButton(modifier: Modifier = Modifier) {
        val interactionSource = remember { MutableInteractionSource() }
        val pressProgress = rememberTactilePressProgress(interactionSource)
        val slotBackground by animateColorAsState(
            targetValue = if (isThemeStudioActive) NeonCyan else SurfaceElevated,
            animationSpec = tween(durationMillis = 200),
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
                    insetDp = 2.dp,
                    pressProgressProvider = { pressProgress.value }
                )
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = onOpenThemeStudio
                )
                .testTag("nav_theme_studio"),
            contentAlignment = Alignment.Center
        ) {
            Mintlayer3dIcon(
                kind = Mintlayer3dIconKind.THEME_STUDIO_GEM,
                size = 21.dp,
                accentColor = when {
                    isThemeStudioActive -> OnAccentPrimary
                    ActiveVisualThemeState.isChromostereopsis -> BorderSubtle
                    else -> NeonCyan
                },
                contentDescriptionText = "Theme Studio"
            )
        }
    }

    @Composable
    fun GuideHeaderIconButton(modifier: Modifier = Modifier) {
        val isGuideActive = currentNavIndex == 5
        val interactionSource = remember { MutableInteractionSource() }
        val pressProgress = rememberTactilePressProgress(interactionSource)
        val slotBackground by animateColorAsState(
            targetValue = if (isGuideActive) NeonCyan else SurfaceElevated,
            animationSpec = tween(durationMillis = 200),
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
                    insetDp = 2.dp,
                    pressProgressProvider = { pressProgress.value }
                )
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = onOpenGuide
                )
                .testTag("nav_guide"),
            contentAlignment = Alignment.Center
        ) {
            Mintlayer3dIcon(
                kind = Mintlayer3dIconKind.GUIDE_CODEX,
                size = 21.dp,
                accentColor = when {
                    isGuideActive -> OnAccentPrimary
                    ActiveVisualThemeState.isChromostereopsis -> BorderSubtle
                    else -> TextPrimary
                },
                contentDescriptionText = "Guide"
            )
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(SurfaceRecessed)
    ) {
        if (currentNavIndex >= 4) {
            val backInteraction = remember { MutableInteractionSource() }
            val backPress = rememberTactilePressProgress(backInteraction)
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
                            insetDp = 2.dp,
                            pressProgressProvider = { backPress.value }
                        )
                        .clickable(
                            interactionSource = backInteraction,
                            indication = null,
                            onClick = onBackToHub
                        )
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
internal fun WalletAndTxSearchDialog(
    initialQuery: String,
    trackedWallets: List<TrackedWalletEntity>,
    onTogglePin: (address: String, pinned: Boolean) -> Unit,
    onDismiss: () -> Unit,
    onSubmitAddress: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val bech32mMode = LocalBech32mDisplayMode.current
    var query by remember(initialQuery) { mutableStateOf(initialQuery) }
    var showPinPicker by remember { mutableStateOf(false) }
    val trimmedQuery = query.trim()
    val looksLikeBech32Candidate = trimmedQuery.contains('1') &&
        trimmedQuery.none { it.isWhitespace() } &&
        trimmedQuery.length >= 10
    val searchBech32 = remember(trimmedQuery) {
        if (looksLikeBech32Candidate) MintlayerBech32mCodec.validate(trimmedQuery) else null
    }
    val pinnedWallets = remember(trackedWallets) {
        trackedWallets.filter { it.isPinned }
    }
    val matchingWallets = remember(trackedWallets, trimmedQuery) {
        if (trimmedQuery.isNotEmpty()) {
            filterAddressBookForSearch(trackedWallets, trimmedQuery).take(8)
        } else {
            emptyList()
        }
    }
    val submitCurrentQuery: () -> Unit = {
        if (trimmedQuery.isNotEmpty()) {
            onSubmitAddress(resolveAddressBookLookup(trimmedQuery, trackedWallets))
        }
    }
    val visibleSearchBech32 = searchBech32?.takeIf { diagnostic ->
        diagnostic.status != Bech32mValidationStatus.UNRECOGNIZED_PREFIX ||
            (matchingWallets.isEmpty() && trimmedQuery.length >= 26)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceDark,
        modifier = modifier.testTag("wallet_search_dialog"),
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Mintlayer3dIconBadge(
                    kind = Mintlayer3dIconKind.RADAR_EXPLORER,
                    badgeSize = 34.dp,
                    iconSize = 19.dp,
                    accentColor = NeonCyan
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
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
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
                        onSearch = { submitCurrentQuery() }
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
                                    } else {
                                        android.widget.Toast.makeText(context, "Clipboard is empty", android.widget.Toast.LENGTH_SHORT).show()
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
                        focusedContainerColor = SurfaceRecessed,
                        unfocusedContainerColor = SurfaceRecessed
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("wallet_tracker_search_input")
                )

                if (visibleSearchBech32 != null) {
                    Text(
                        text = if (visibleSearchBech32.isValidMainnet) {
                            "✓ ${visibleSearchBech32.diagnosticMessage}"
                        } else {
                            "⚠ ${visibleSearchBech32.diagnosticMessage}"
                        },
                        color = if (visibleSearchBech32.isValidMainnet) MintlayerGreen else FieryRed,
                        fontFamily = RobotoMonoFontFamily,
                        fontSize = 14.sp,
                        softWrap = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("tracker_search_bech32m_diagnostic")
                    )
                }

                if (matchingWallets.isNotEmpty()) {
                    Text(
                        text = "ADDRESS BOOK MATCHES",
                        color = TextSecondary,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.5.sp,
                        softWrap = true
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("search_address_book_matches_list"),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        matchingWallets.forEach { wallet ->
                            val displayName = wallet.nickname.ifBlank {
                                formatBech32mIdentifier(wallet.address, bech32mMode)
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(SurfaceElevated)
                                    .border(
                                        1.dp,
                                        if (wallet.isPinned) WhaleGold.copy(alpha = 0.55f) else BorderSubtle,
                                        RoundedCornerShape(8.dp)
                                    )
                                    .padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clickable { onSubmitAddress(wallet.address) }
                                        .padding(vertical = 4.dp, horizontal = 2.dp)
                                        .testTag("search_match_row_${wallet.address}")
                                ) {
                                    Text(
                                        text = displayName,
                                        color = TextPrimary,
                                        fontFamily = RobotoMonoFontFamily,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = formatBech32mIdentifier(wallet.address, bech32mMode),
                                        color = NeonCyan,
                                        fontFamily = RobotoMonoFontFamily,
                                        fontSize = 11.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(
                                    onClick = { onTogglePin(wallet.address, !wallet.isPinned) },
                                    modifier = Modifier
                                        .size(40.dp)
                                        .testTag("search_match_pin_${wallet.address}")
                                ) {
                                    Icon(
                                        imageVector = if (wallet.isPinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                                        contentDescription = if (wallet.isPinned) "Unpin $displayName" else "Pin $displayName",
                                        tint = if (wallet.isPinned) WhaleGold else TextMuted,
                                        modifier = Modifier.size(17.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("search_pinned_shortcuts_section"),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "PINNED SHORTCUTS",
                            color = TextSecondary,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            softWrap = true
                        )
                        if (trackedWallets.isNotEmpty()) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (showPinPicker) WhaleGold.copy(alpha = 0.2f) else SurfaceElevated)
                                    .border(
                                        1.dp,
                                        if (showPinPicker) WhaleGold.copy(alpha = 0.7f) else NeonCyan.copy(alpha = 0.55f),
                                        RoundedCornerShape(6.dp)
                                    )
                                    .clickable { showPinPicker = !showPinPicker }
                                    .padding(horizontal = 9.dp, vertical = 5.dp)
                                    .testTag("toggle_search_pin_picker_btn")
                            ) {
                                Text(
                                    text = if (showPinPicker) "Done" else "+ Pin",
                                    color = if (showPinPicker) WhaleGold else NeonCyan,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp
                                )
                            }
                        }
                    }

                    if (pinnedWallets.isNotEmpty()) {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            pinnedWallets.forEach { wallet ->
                                val label = wallet.nickname.ifBlank {
                                    formatBech32mIdentifier(wallet.address, bech32mMode)
                                }
                                Row(
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .clip(RoundedCornerShape(AppThemeChipCornerRadius))
                                        .appTheme3dGlossPill(
                                            containerColor = SurfaceElevated,
                                            accentColor = WhaleGold,
                                            cornerRadius = AppThemeChipCornerRadius,
                                            isSelected = false
                                        ),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .weight(1f, fill = false)
                                            .clickable { onSubmitAddress(wallet.address) }
                                            .padding(start = 10.dp, top = 8.dp, bottom = 8.dp, end = 4.dp)
                                            .testTag("search_pinned_chip_${wallet.address}"),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.PushPin,
                                            contentDescription = null,
                                            tint = WhaleGold,
                                            modifier = Modifier.size(13.dp)
                                        )
                                        Text(
                                            text = label,
                                            color = NeonCyan,
                                            fontFamily = RobotoMonoFontFamily,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 13.5.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .defaultMinSize(minWidth = 34.dp, minHeight = 36.dp)
                                            .clickable { onTogglePin(wallet.address, false) }
                                            .padding(horizontal = 6.dp, vertical = 6.dp)
                                            .testTag("unpin_search_shortcut_${wallet.address}"),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Close,
                                            contentDescription = "Unpin $label",
                                            tint = TextMuted,
                                            modifier = Modifier.size(15.dp)
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        Text(
                            text = if (trackedWallets.isNotEmpty()) {
                                "No pinned shortcuts yet. Tap + Pin or pin any entry in Address Book."
                            } else {
                                "Save and pin an address or pool in Address Book for quick shortcuts."
                            },
                            color = TextMuted,
                            fontSize = 12.5.sp,
                            softWrap = true,
                            modifier = Modifier.testTag("search_pinned_shortcuts_empty_hint")
                        )
                    }

                    if (showPinPicker && trackedWallets.isNotEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("search_pin_picker_list"),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            trackedWallets.forEach { wallet ->
                                val displayName = wallet.nickname.ifBlank {
                                    formatBech32mIdentifier(wallet.address, bech32mMode)
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (wallet.isPinned) WhaleGold.copy(alpha = 0.12f) else SurfaceRecessed)
                                        .border(
                                            1.dp,
                                            if (wallet.isPinned) WhaleGold.copy(alpha = 0.6f) else BorderSubtle,
                                            RoundedCornerShape(8.dp)
                                        )
                                        .clickable { onTogglePin(wallet.address, !wallet.isPinned) }
                                        .padding(horizontal = 10.dp, vertical = 8.dp)
                                        .testTag("search_pin_picker_row_${wallet.address}"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = if (wallet.isPinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                                        contentDescription = null,
                                        tint = if (wallet.isPinned) WhaleGold else TextMuted,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = displayName,
                                            color = TextPrimary,
                                            fontFamily = RobotoMonoFontFamily,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 12.5.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = formatBech32mIdentifier(wallet.address, bech32mMode),
                                            color = TextMuted,
                                            fontFamily = RobotoMonoFontFamily,
                                            fontSize = 11.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Text(
                                        text = if (wallet.isPinned) "PINNED" else "Pin",
                                        color = if (wallet.isPinned) WhaleGold else NeonCyan,
                                        fontFamily = RobotoMonoFontFamily,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 11.5.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Tactile3dButton(
                onClick = submitCurrentQuery,
                enabled = trimmedQuery.isNotEmpty(),
                containerColor = NeonCyan,
                contentColor = OnAccentPrimary,
                minHeight = 44.dp,
                modifier = Modifier.testTag("global_search_submit_btn")
            ) {
                Text(
                    text = "INSPECT",
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Black,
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
    var requestAddWalletCounter by remember { mutableIntStateOf(0) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Transparent)
    ) {
        // Tactile recessed 3D Wallet mode dock
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp)
                .clip(RoundedCornerShape(14.dp))
                .appTheme3dSunkenWell(
                    containerColor = SurfaceRecessed,
                    accentColor = NeonCyan,
                    cornerRadius = 14.dp
                )
                .padding(horizontal = 6.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            listOf(
                Triple(0, "MY WALLET", "nav_tracker" to Mintlayer3dIconKind.WALLET_VAULT),
                Triple(1, "ADDRESS BOOK", "nav_wallets_watchlist" to Mintlayer3dIconKind.ADDRESS_BOOK)
            ).forEach { (idx, label, tagAndIcon) ->
                val (tag, iconKind) = tagAndIcon
                val selected = selectedSubTab == idx
                Tactile3dPill(
                    label = label,
                    selected = selected,
                    onClick = { onSelectSubTab(idx) },
                    accentColor = NeonCyan,
                    selectedContentColor = OnAccentPrimary,
                    unselectedContainerColor = SurfaceDark,
                    cornerRadius = 10.dp,
                    minHeight = 42.dp,
                    fontSize = 12.sp,
                    leadingIcon = iconKind,
                    modifier = Modifier
                        .weight(1f)
                        .testTag(tag)
                )
            }
            Tactile3dIconButton(
                onClick = {
                    if (selectedSubTab != 1) {
                        onSelectSubTab(1)
                    }
                    requestAddWalletCounter++
                },
                accentColor = MintlayerGreen,
                containerColor = SurfaceDark,
                cornerRadius = 10.dp,
                minSize = 42.dp,
                onClickLabel = "Save address or pool",
                modifier = Modifier.testTag("wallet_add_inline_btn")
            ) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = "Save address or pool",
                    tint = MintlayerGreen,
                    modifier = Modifier.size(18.dp)
                )
            }
            Tactile3dIconButton(
                onClick = onOpenSearchDialog,
                accentColor = NeonCyan,
                containerColor = SurfaceDark,
                cornerRadius = 10.dp,
                minSize = 42.dp,
                onClickLabel = "Look up address or pool",
                modifier = Modifier.testTag("wallet_search_inline_btn")
            ) {
                Icon(
                    imageVector = Icons.Default.Search,
                    contentDescription = "Look up address or pool",
                    tint = NeonCyan,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when (selectedSubTab) {
                0 -> PersonalSelfCustodyWalletScreen(viewModel = viewModel)
                else -> WalletExplorerScreen(
                    viewModel = viewModel,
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
            .background(Color.Transparent)
            .testTag("live_wallet_tracker_screen"),
        contentPadding = PaddingValues(
            start = spacing.listContentPadding,
            end = spacing.listContentPadding,
            top = 2.dp,
            bottom = 28.dp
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
            .background(Color.Transparent)
            .testTag("stake_tab_container")
    ) {
        // Tactile recessed 3D Stake mode dock
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp)
                .clip(RoundedCornerShape(14.dp))
                .appTheme3dSunkenWell(
                    containerColor = SurfaceRecessed,
                    accentColor = NeonCyan,
                    cornerRadius = 14.dp
                )
                .padding(horizontal = 6.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            listOf(
                Triple(0, "DELEGATE & POOLS", "stake_subtab_delegate"),
                Triple(1, "POOL OPERATOR", "stake_subtab_pool_operator")
            ).forEach { (idx, label, tag) ->
                val selected = selectedSubTab == idx
                val activeAccent = if (idx == 1) WhaleGold else NeonCyan
                val selectedContent = if (idx == 1) OnAccentWarning else OnAccentPrimary
                Tactile3dPill(
                    label = label,
                    selected = selected,
                    onClick = { onSelectSubTab(idx) },
                    accentColor = activeAccent,
                    selectedContentColor = selectedContent,
                    unselectedContainerColor = SurfaceDark,
                    cornerRadius = 10.dp,
                    minHeight = 42.dp,
                    fontSize = 12.sp,
                    leadingContent = {
                        Mintlayer3dIcon(
                            kind = if (idx == 1) Mintlayer3dIconKind.POOLOPS_FLEET_YIELD else Mintlayer3dIconKind.STAKING_POOLS,
                            size = 15.dp,
                            accentColor = if (selected) selectedContent else activeAccent,
                            statusDotColor = if (idx == 1 && isPoolOpsPaired) MintlayerGreen else null
                        )
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag(tag)
                )
            }
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when (selectedSubTab) {
                1 -> PoolOperatorHubScreen(viewModel = viewModel)
                else -> MarketAnalyticsScreen(
                    viewModel = viewModel,
                    onOpenPoolOperatorHub = { onSelectSubTab(1) }
                )
            }
        }
    }
}

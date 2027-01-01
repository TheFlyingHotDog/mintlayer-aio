package com.example.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.core.app.ActivityCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.util.Locale
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import com.example.ui.components.DropdownMenu
import com.example.ui.components.DropdownMenuItem
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import com.example.data.local.BackgroundAlertRecord
import com.example.data.local.OnChainAlertCategory
import com.example.data.local.OnChainAlertRuleStore
import com.example.data.local.TrackedWalletEntity
import com.example.data.model.AlertTransactionType
import com.example.data.model.Bech32mDisplayMode
import com.example.data.model.ExchangeType
import com.example.data.model.NotificationPreferences
import com.example.data.model.SurveillanceAlert
import com.example.data.model.TelemetryHeartbeatState
import com.example.data.model.formatBech32mIdentifier
import com.example.data.model.formatEmbeddedBech32mInText
import com.example.ui.components.ApiHeartbeatDashboardCard
import com.example.ui.components.BackgroundAlertDeliverySettingsCard
import com.example.ui.components.Mintlayer3dIconKind
import com.example.ui.components.OnChainAlertRulesPanel
import com.example.ui.components.Tactile3dPill
import com.example.ui.components.openValidatedAppReleaseUrl
import com.example.worker.BackgroundAlertScheduler
import com.example.ui.components.ExchangeBadge
import com.example.ui.components.LocalBech32mDisplayMode
import com.example.ui.components.TapToCopyIdentifier
import com.example.ui.components.WalletLabelBadge
import com.example.ui.components.currentCardSpacing
import com.example.ui.components.formatTimeAgo
import com.example.ui.components.rememberCopyHighlightState
import com.example.ui.notifications.MintlayerNotificationHelper
import com.example.ui.theme.AppThemeBorderWidth
import com.example.ui.theme.AppThemeCardShape
import com.example.ui.theme.AppThemeFlushCardShape
import com.example.ui.theme.AppThemeSubCardShape
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.appTheme3dGlossPill
import com.example.ui.theme.appTheme3dSunkenWell
import com.example.ui.theme.appThemeTactileSurface
import com.example.ui.theme.FieryRed
import com.example.ui.theme.MintlayerGreen
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.OnAccentPrimary
import com.example.ui.theme.OnAccentSecondary
import com.example.ui.theme.OnAccentWarning
import com.example.ui.theme.PurpleAccent
import com.example.ui.theme.RobotoMonoFontFamily
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.SurfaceRecessed
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WhaleGold
import com.example.ui.viewmodel.MintlayerSurveillanceViewModel
import com.example.util.AppUpdateChecker

private enum class AlertsHubViewMode {
    ALERT_RULES,
    LIVE_STREAM,
    PUSH_SETTINGS
}

/**
 * Native on-chain alert filter types exposed in the Alerts Hub (P2-17):
 * deprecated CEX-only `SENDING_TO_EXCHANGE` alert filter options are excluded while preserving
 * all native Mintlayer on-chain, staking/delegation, P2P, HTLC, and `MINTLAYER_DEX` alerts.
 */
internal val NATIVE_ONCHAIN_ALERT_FILTER_TYPES: List<AlertTransactionType> =
    AlertTransactionType.entries.filter { it != AlertTransactionType.SENDING_TO_EXCHANGE }

internal enum class AlertHistorySortOrder {
    NEWEST_FIRST,
    OLDEST_FIRST
}

internal sealed interface AlertHistoryEntry {
    val id: String
    val timestampMs: Long

    data class Live(val alert: SurveillanceAlert) : AlertHistoryEntry {
        override val id: String get() = alert.id
        override val timestampMs: Long get() = alert.timestamp
    }

    data class Background(val record: BackgroundAlertRecord) : AlertHistoryEntry {
        override val id: String get() = "bg_${record.id}"
        override val timestampMs: Long get() = record.timestampMs
    }
}

internal fun matchesBackgroundAlertFilter(
    record: BackgroundAlertRecord,
    selectedTxTypeFilter: AlertTransactionType?,
    filterSavedOnly: Boolean,
    trackedAddressesLower: Set<String>
): Boolean {
    if (filterSavedOnly) {
        val target = record.targetIdentifier.trim().lowercase(Locale.US)
        if (target.isEmpty() || target !in trackedAddressesLower) return false
    }
    if (selectedTxTypeFilter == null) return true
    return when (record.category) {
        OnChainAlertCategory.STAKING_REWARDS ->
            selectedTxTypeFilter == AlertTransactionType.STAKING_OR_DELEGATION
        OnChainAlertCategory.ORDER_SWAP_BRIDGE ->
            selectedTxTypeFilter == AlertTransactionType.BUYING_COINS ||
                selectedTxTypeFilter == AlertTransactionType.SELLING_COINS ||
                selectedTxTypeFilter == AlertTransactionType.HTLC_ATOMIC_SWAP
        OnChainAlertCategory.WALLET_TX ->
            selectedTxTypeFilter == AlertTransactionType.WALLET_TO_WALLET_TRANSFER ||
                selectedTxTypeFilter == AlertTransactionType.WITHDRAWING_FROM_EXCHANGE
        OnChainAlertCategory.NETWORK_EXPLORER ->
            record.targetIdentifier.isNotBlank() &&
                selectedTxTypeFilter == AlertTransactionType.WALLET_TO_WALLET_TRANSFER
    }
}

internal fun buildAlertHistoryEntries(
    nativeAlerts: List<SurveillanceAlert>,
    bgRecords: List<BackgroundAlertRecord>,
    selectedTxTypeFilter: AlertTransactionType?,
    filterSavedOnly: Boolean,
    trackedAddressesLower: Set<String>,
    sortOrder: AlertHistorySortOrder
): List<AlertHistoryEntry> {
    val liveEntries = nativeAlerts.asSequence()
        .filter { alert ->
            isNativeOnChainAlertVisible(alert) &&
                (!filterSavedOnly || alert.isSavedWallet || alert.isSearchedWallet) &&
                (selectedTxTypeFilter == null || alert.transactionType == selectedTxTypeFilter)
        }
        .map { AlertHistoryEntry.Live(it) }
    val bgEntries = bgRecords.asSequence()
        .filter { record ->
            matchesBackgroundAlertFilter(
                record = record,
                selectedTxTypeFilter = selectedTxTypeFilter,
                filterSavedOnly = filterSavedOnly,
                trackedAddressesLower = trackedAddressesLower
            )
        }
        .map { AlertHistoryEntry.Background(it) }
    val comparator = when (sortOrder) {
        AlertHistorySortOrder.NEWEST_FIRST ->
            compareByDescending<AlertHistoryEntry> { it.timestampMs }.thenBy { it.id }
        AlertHistorySortOrder.OLDEST_FIRST ->
            compareBy<AlertHistoryEntry> { it.timestampMs }.thenBy { it.id }
    }
    return (liveEntries + bgEntries)
        .distinctBy { it.id }
        .sortedWith(comparator)
        .toList()
}

internal fun isNativeOnChainAlertVisible(alert: SurveillanceAlert): Boolean {
    if (alert.transactionType == AlertTransactionType.SENDING_TO_EXCHANGE) return false
    val ex = alert.exchange
    return ex == null || ex == ExchangeType.MINTLAYER_DEX || ex == ExchangeType.DYNAMIC_LISTING
}

private fun Context.findHostActivity(): Activity? {
    var cur = this
    while (cur is ContextWrapper) {
        if (cur is Activity) return cur
        cur = cur.baseContext
    }
    return null
}

private fun openAppNotificationSettings(context: Context) {
    val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        }
    } else {
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
        }
    }
    runCatching { context.startActivity(intent) }.onFailure {
        val fallback = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
        }
        runCatching { context.startActivity(fallback) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AlertsScreen(
    viewModel: MintlayerSurveillanceViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val alerts by viewModel.alerts.collectAsState()
    val notificationPrefs by viewModel.notificationPreferences.collectAsState()
    val phoneNotificationsSentCount by viewModel.phoneNotificationsSentCount.collectAsState()
    val trackedWallets by viewModel.trackedWallets.collectAsState()
    val poolOpsConfig by viewModel.poolOpsConfig.collectAsState()
    val alertsSubTab by viewModel.alertsSubTab.collectAsState()

    var filterSavedOnly by remember { mutableStateOf(false) }
    var selectedTxTypeFilter by remember { mutableStateOf<AlertTransactionType?>(null) }
    var historySortOrder by remember { mutableStateOf(AlertHistorySortOrder.NEWEST_FIRST) }
    var isHistoryFilterExpanded by remember { mutableStateOf(false) }
    var customAlertRules by remember {
        mutableStateOf(OnChainAlertRuleStore.loadRules(context))
    }
    var backgroundAlertConfig by remember {
        mutableStateOf(OnChainAlertRuleStore.loadBackgroundConfig(context))
    }
    var recentBgAlertHistory by remember {
        mutableStateOf(OnChainAlertRuleStore.loadTriggeredHistory(context))
    }

    LaunchedEffect(alertsSubTab) {
        backgroundAlertConfig = OnChainAlertRuleStore.loadBackgroundConfig(context)
        recentBgAlertHistory = OnChainAlertRuleStore.loadTriggeredHistory(context)
    }

    val selectedViewMode = when (alertsSubTab) {
        1 -> AlertsHubViewMode.LIVE_STREAM
        2 -> AlertsHubViewMode.PUSH_SETTINGS
        else -> AlertsHubViewMode.ALERT_RULES
    }
    fun updateSelectedViewMode(mode: AlertsHubViewMode) {
        val nextTab = when (mode) {
            AlertsHubViewMode.ALERT_RULES -> 0
            AlertsHubViewMode.LIVE_STREAM -> 1
            AlertsHubViewMode.PUSH_SETTINGS -> 2
        }
        viewModel.setAlertsSubTab(nextTab)
    }

    if (selectedViewMode != AlertsHubViewMode.ALERT_RULES) {
        BackHandler {
            updateSelectedViewMode(AlertsHubViewMode.ALERT_RULES)
        }
    }

    var hasOsPermission by remember {
        mutableStateOf(MintlayerNotificationHelper.hasNotificationPermission(context))
    }
    var hasRequestedNotificationPermissionOnce by remember { mutableStateOf(false) }
    var pendingTestType by remember { mutableStateOf<AlertTransactionType?>(null) }

    // P2-14: Refresh OS notification permission and background alert history on resume.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasOsPermission = MintlayerNotificationHelper.hasNotificationPermission(context)
                backgroundAlertConfig = OnChainAlertRuleStore.loadBackgroundConfig(context)
                recentBgAlertHistory = OnChainAlertRuleStore.loadTriggeredHistory(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        hasRequestedNotificationPermissionOnce = true
        hasOsPermission = isGranted
        if (isGranted) {
            viewModel.setPhoneNotificationsEnabled(true)
            val testType = pendingTestType ?: AlertTransactionType.STAKING_OR_DELEGATION
            pendingTestType = null
            viewModel.triggerTestPhoneNotification(testType)
            Toast.makeText(
                context,
                "Notifications enabled! Sent a test alert.",
                Toast.LENGTH_SHORT
            ).show()
        } else {
            val activity = context.findHostActivity()
            val permanentlyDenied = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                activity != null &&
                !ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.POST_NOTIFICATIONS)
            if (permanentlyDenied) {
                Toast.makeText(
                    context,
                    "Notifications are blocked in Android Settings — opening app notification settings…",
                    Toast.LENGTH_LONG
                ).show()
                openAppNotificationSettings(context)
            } else {
                Toast.makeText(
                    context,
                    "Notification permission denied in Android settings.",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    fun requestNotificationPermissionOrOpenSettings() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            hasOsPermission = MintlayerNotificationHelper.hasNotificationPermission(context)
            if (!hasOsPermission) {
                openAppNotificationSettings(context)
            }
            return
        }
        val activity = context.findHostActivity()
        val permanentlyDenied = hasRequestedNotificationPermissionOnce &&
            activity != null &&
            !ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.POST_NOTIFICATIONS)
        if (permanentlyDenied) {
            openAppNotificationSettings(context)
        } else {
            hasRequestedNotificationPermissionOnce = true
            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val nativeAlerts = remember(alerts) {
        alerts.filter { isNativeOnChainAlertVisible(it) }
    }

    val trackedAddressesLower = remember(trackedWallets) {
        trackedWallets.mapTo(HashSet()) { it.address.trim().lowercase(Locale.US) }
    }

    val historyEntries = remember(
        nativeAlerts,
        recentBgAlertHistory,
        selectedTxTypeFilter,
        filterSavedOnly,
        trackedAddressesLower,
        historySortOrder
    ) {
        buildAlertHistoryEntries(
            nativeAlerts = nativeAlerts,
            bgRecords = recentBgAlertHistory,
            selectedTxTypeFilter = selectedTxTypeFilter,
            filterSavedOnly = filterSavedOnly,
            trackedAddressesLower = trackedAddressesLower,
            sortOrder = historySortOrder
        )
    }

    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    var isAutoScrollEnabled by remember { mutableStateOf(true) }
    val topEntryId = historyEntries.firstOrNull()?.id
    var lastSeenTopEntryId by remember { mutableStateOf(topEntryId) }

    val nestedScrollConnection = remember(listState) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y < -0.5f) {
                    isAutoScrollEnabled = false
                    if (isHistoryFilterExpanded) {
                        isHistoryFilterExpanded = false
                    }
                }
                return Offset.Zero
            }

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset {
                if (source == NestedScrollSource.UserInput && available.y > 0.5f) {
                    if (listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset <= 12) {
                        isAutoScrollEnabled = historySortOrder == AlertHistorySortOrder.NEWEST_FIRST
                    }
                }
                return Offset.Zero
            }
        }
    }

    LaunchedEffect(listState, historySortOrder) {
        snapshotFlow {
            Triple(
                listState.firstVisibleItemIndex,
                listState.firstVisibleItemScrollOffset,
                listState.isScrollInProgress
            )
        }.collect { (firstIdx, firstOffset, _) ->
            if (!isAutoScrollEnabled &&
                historySortOrder == AlertHistorySortOrder.NEWEST_FIRST &&
                firstIdx == 0 &&
                firstOffset <= 12
            ) {
                isAutoScrollEnabled = true
            }
        }
    }

    LaunchedEffect(historySortOrder, filterSavedOnly, selectedTxTypeFilter) {
        lastSeenTopEntryId = historyEntries.firstOrNull()?.id
        isAutoScrollEnabled = historySortOrder == AlertHistorySortOrder.NEWEST_FIRST
        if (historyEntries.isNotEmpty()) {
            listState.scrollToItem(0, 0)
        }
    }

    LaunchedEffect(topEntryId) {
        if (topEntryId != null && topEntryId != lastSeenTopEntryId) {
            lastSeenTopEntryId = topEntryId
            if (historySortOrder == AlertHistorySortOrder.NEWEST_FIRST && isAutoScrollEnabled) {
                listState.animateScrollToItem(0, 0)
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Transparent)
            .testTag("alerts_screen")
    ) {
        val totalUnfilteredHistoryCount = nativeAlerts.size + recentBgAlertHistory.size
        val historyTotalCount = historyEntries.size

        // Recessed 3D Segmented Mode Dock: Alerts | History | Settings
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
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            listOf(
                Triple(AlertsHubViewMode.ALERT_RULES, "ALERTS (${customAlertRules.count { it.enabled }})", "alerts_view_mode_rules" to Mintlayer3dIconKind.ALERTS_BELL),
                Triple(AlertsHubViewMode.LIVE_STREAM, "HISTORY ($historyTotalCount)", "alerts_view_mode_stream" to Mintlayer3dIconKind.RADAR_EXPLORER),
                Triple(AlertsHubViewMode.PUSH_SETTINGS, "SETTINGS", "alerts_view_mode_push_rules" to Mintlayer3dIconKind.NETWORK_GEAR)
            ).forEach { (mode, label, tagAndIcon) ->
                val (tag, iconKind) = tagAndIcon
                val isSelected = selectedViewMode == mode
                val (accent, onAccent) = when (mode) {
                    AlertsHubViewMode.ALERT_RULES -> MintlayerGreen to OnAccentSecondary
                    AlertsHubViewMode.LIVE_STREAM -> NeonCyan to OnAccentPrimary
                    AlertsHubViewMode.PUSH_SETTINGS -> WhaleGold to OnAccentWarning
                }
                Tactile3dPill(
                    label = label,
                    selected = isSelected,
                    onClick = { updateSelectedViewMode(mode) },
                    accentColor = accent,
                    selectedContentColor = onAccent,
                    unselectedContainerColor = SurfaceDark,
                    cornerRadius = 10.dp,
                    minHeight = 42.dp,
                    fontSize = 11.5.sp,
                    leadingIcon = iconKind,
                    modifier = Modifier
                        .weight(1f)
                        .testTag(tag)
                )
            }
        }

        val spacing = currentCardSpacing()
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when (selectedViewMode) {
                AlertsHubViewMode.ALERT_RULES -> {
                    OnChainAlertRulesPanel(
                        rules = customAlertRules,
                        hasOsPermission = hasOsPermission,
                        phoneNotificationsEnabled = notificationPrefs.phoneNotificationsEnabled,
                        onRequestPermissionOrEnable = {
                            if (!hasOsPermission) {
                                requestNotificationPermissionOrOpenSettings()
                            } else {
                                viewModel.setPhoneNotificationsEnabled(true)
                            }
                        },
                        onCreateRule = { rule ->
                            val updated = listOf(rule) + customAlertRules
                            customAlertRules = updated
                            OnChainAlertRuleStore.saveAll(context, updated)
                            BackgroundAlertScheduler.syncSchedule(context)
                            Toast.makeText(context, "Alert rule saved", Toast.LENGTH_SHORT).show()
                        },
                        onUpdateRule = { edited ->
                            val updated = customAlertRules.map { if (it.id == edited.id) edited else it }
                            customAlertRules = updated
                            OnChainAlertRuleStore.saveAll(context, updated)
                            BackgroundAlertScheduler.syncSchedule(context)
                            Toast.makeText(context, "Alert rule updated", Toast.LENGTH_SHORT).show()
                        },
                        onToggleRule = { id, enabled ->
                            val updated = customAlertRules.map { if (it.id == id) it.copy(enabled = enabled) else it }
                            customAlertRules = updated
                            OnChainAlertRuleStore.saveAll(context, updated)
                            BackgroundAlertScheduler.syncSchedule(context)
                        },
                        onDeleteRule = { id ->
                            val updated = customAlertRules.filterNot { it.id == id }
                            customAlertRules = updated
                            OnChainAlertRuleStore.saveAll(context, updated)
                            BackgroundAlertScheduler.syncSchedule(context)
                            Toast.makeText(context, "Alert rule deleted", Toast.LENGTH_SHORT).show()
                        },
                        onResetDefaults = {
                            val defaults = OnChainAlertRuleStore.defaultRules()
                            customAlertRules = defaults
                            OnChainAlertRuleStore.saveAll(context, defaults)
                            BackgroundAlertScheduler.syncSchedule(context)
                            Toast.makeText(context, "Default alert rules restored", Toast.LENGTH_SHORT).show()
                        }
                    )
                }

                AlertsHubViewMode.LIVE_STREAM -> {
                    Column(modifier = Modifier.fillMaxSize()) {
                        val activeType = selectedTxTypeFilter
                        val hasActiveFilter = filterSavedOnly || activeType != null
                        val selectorAccent = activeType?.let { Color(it.colorHex) } ?: NeonCyan
                        val selectorLabel = if (activeType != null) {
                            "${activeType.shortTag} (${historyEntries.size})"
                        } else {
                            "ALL TYPES (${historyEntries.size})"
                        }

                        // Compact single-row filter & sort bar (~44dp) — expands on tap and auto-collapses on selection
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(SurfaceDark)
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 36.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(
                                        if (activeType != null || isHistoryFilterExpanded) {
                                            selectorAccent.copy(alpha = 0.18f)
                                        } else {
                                            SurfaceElevated
                                        }
                                    )
                                    .border(
                                        1.dp,
                                        if (activeType != null || isHistoryFilterExpanded) selectorAccent else BorderSubtle,
                                        RoundedCornerShape(8.dp)
                                    )
                                    .clickable { isHistoryFilterExpanded = !isHistoryFilterExpanded }
                                    .padding(horizontal = 9.dp, vertical = 6.dp)
                                    .testTag("alerts_history_filter_selector"),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = selectorLabel,
                                    color = if (activeType != null || isHistoryFilterExpanded) selectorAccent else TextPrimary,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = if (isHistoryFilterExpanded) "▲" else "▼",
                                    color = selectorAccent,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp
                                )
                            }

                            AlertFilterChip(
                                label = if (historySortOrder == AlertHistorySortOrder.NEWEST_FIRST) "↓ Newest" else "↑ Oldest",
                                selected = historySortOrder == AlertHistorySortOrder.OLDEST_FIRST,
                                accent = NeonCyan,
                                tag = "alerts_history_sort_toggle_btn",
                                onClick = {
                                    historySortOrder = if (historySortOrder == AlertHistorySortOrder.NEWEST_FIRST) {
                                        AlertHistorySortOrder.OLDEST_FIRST
                                    } else {
                                        AlertHistorySortOrder.NEWEST_FIRST
                                    }
                                    isHistoryFilterExpanded = false
                                }
                            )

                            AlertFilterChip(
                                label = if (filterSavedOnly) "★ Saved" else "Saved",
                                selected = filterSavedOnly,
                                accent = WhaleGold,
                                tag = "filter_saved_alerts_btn",
                                onClick = {
                                    filterSavedOnly = !filterSavedOnly
                                    isHistoryFilterExpanded = false
                                }
                            )

                            if (hasActiveFilter) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .heightIn(min = 36.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(SurfaceElevated)
                                        .border(1.dp, BorderSubtle, RoundedCornerShape(8.dp))
                                        .clickable {
                                            filterSavedOnly = false
                                            selectedTxTypeFilter = null
                                            isHistoryFilterExpanded = false
                                        }
                                        .padding(horizontal = 8.dp, vertical = 6.dp)
                                        .testTag("alerts_history_filter_reset_btn")
                                ) {
                                    Text(
                                        text = "Reset",
                                        color = TextSecondary,
                                        fontFamily = RobotoMonoFontFamily,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 11.sp
                                    )
                                }
                            }
                        }

                        AnimatedVisibility(visible = isHistoryFilterExpanded) {
                            FlowRow(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(SurfaceDark)
                                    .padding(start = 10.dp, end = 10.dp, bottom = 8.dp)
                                    .testTag("alerts_history_filter_drawer"),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                val allActive = selectedTxTypeFilter == null
                                AlertFilterChip(
                                    label = "ALL ($totalUnfilteredHistoryCount)",
                                    selected = allActive,
                                    accent = NeonCyan,
                                    tag = "filter_alert_type_ALL",
                                    onClick = {
                                        selectedTxTypeFilter = null
                                        isHistoryFilterExpanded = false
                                    }
                                )
                                NATIVE_ONCHAIN_ALERT_FILTER_TYPES.forEach { txType ->
                                    val isSel = selectedTxTypeFilter == txType
                                    AlertFilterChip(
                                        label = txType.shortTag,
                                        selected = isSel,
                                        accent = Color(txType.colorHex),
                                        tag = "filter_alert_type_${txType.name}",
                                        onClick = {
                                            selectedTxTypeFilter = if (isSel) null else txType
                                            isHistoryFilterExpanded = false
                                        }
                                    )
                                }
                            }
                        }
                        HorizontalDivider(thickness = 0.5.dp, color = BorderSubtle.copy(alpha = 0.6f))

                        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                            LazyColumn(
                                state = listState,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .nestedScroll(nestedScrollConnection)
                                    .testTag("alerts_list"),
                                contentPadding = PaddingValues(spacing.listContentPadding),
                                verticalArrangement = Arrangement.spacedBy(spacing.cardVerticalGap)
                            ) {
                                if (historyEntries.isEmpty()) {
                                    item(key = "empty_alerts_box") {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 16.dp, vertical = 32.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Column(
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Notifications,
                                                    contentDescription = null,
                                                    tint = TextMuted,
                                                    modifier = Modifier.size(44.dp)
                                                )
                                                Text(
                                                    text = if (hasActiveFilter && totalUnfilteredHistoryCount > 0) {
                                                        "No alerts match this filter"
                                                    } else {
                                                        "No alerts triggered yet"
                                                    },
                                                    style = MaterialTheme.typography.titleMedium,
                                                    color = TextPrimary
                                                )
                                                Text(
                                                    text = if (hasActiveFilter && totalUnfilteredHistoryCount > 0) {
                                                        "Tap Reset or choose a different filter to view all $totalUnfilteredHistoryCount alerts."
                                                    } else {
                                                        "Choose what to notify you about under Alerts, or send a test notification in Settings."
                                                    },
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = TextSecondary,
                                                    fontSize = 13.sp,
                                                    softWrap = true,
                                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                                                )
                                            }
                                        }
                                    }
                                } else {
                                    items(historyEntries, key = { it.id }) { entry ->
                                        when (entry) {
                                            is AlertHistoryEntry.Background -> {
                                                val rec = entry.record
                                                val accent = Color(rec.category.colorHex)
                                                Card(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .appThemeTactileSurface(shape = AppThemeFlushCardShape)
                                                        .testTag("bg_alert_card_${rec.id}"),
                                                    shape = AppThemeFlushCardShape,
                                                    colors = CardDefaults.cardColors(containerColor = SurfaceDark),
                                                    border = CardDefaults.outlinedCardBorder().copy(
                                                        brush = SolidColor(accent.copy(alpha = 0.45f))
                                                    )
                                                ) {
                                                    Column(
                                                        modifier = Modifier.padding(spacing.cardInternalPadding),
                                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                                    ) {
                                                        Row(
                                                            modifier = Modifier.fillMaxWidth(),
                                                            horizontalArrangement = Arrangement.SpaceBetween,
                                                            verticalAlignment = Alignment.CenterVertically
                                                        ) {
                                                            FlowRow(
                                                                modifier = Modifier
                                                                    .weight(1f)
                                                                    .padding(end = 8.dp),
                                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                                verticalArrangement = Arrangement.spacedBy(4.dp)
                                                            ) {
                                                                Box(
                                                                    modifier = Modifier
                                                                        .clip(RoundedCornerShape(6.dp))
                                                                        .background(accent.copy(alpha = 0.2f))
                                                                        .padding(horizontal = 7.dp, vertical = 2.dp)
                                                                ) {
                                                                    Text(
                                                                        text = rec.category.shortBadge,
                                                                        color = accent,
                                                                        fontFamily = RobotoMonoFontFamily,
                                                                        fontWeight = FontWeight.Bold,
                                                                        fontSize = 11.5.sp
                                                                    )
                                                                }
                                                                Box(
                                                                    modifier = Modifier
                                                                        .clip(RoundedCornerShape(6.dp))
                                                                        .background(SurfaceElevated)
                                                                        .border(1.dp, BorderSubtle, RoundedCornerShape(6.dp))
                                                                        .padding(horizontal = 7.dp, vertical = 2.dp)
                                                                ) {
                                                                    Text(
                                                                        text = "BACKGROUND",
                                                                        color = TextSecondary,
                                                                        fontFamily = RobotoMonoFontFamily,
                                                                        fontWeight = FontWeight.SemiBold,
                                                                        fontSize = 10.5.sp
                                                                    )
                                                                }
                                                            }
                                                            Text(
                                                                text = formatTimeAgo(rec.timestampMs),
                                                                style = MaterialTheme.typography.labelSmall,
                                                                color = TextMuted
                                                            )
                                                        }
                                                        Text(
                                                            text = rec.title,
                                                            color = TextPrimary,
                                                            fontFamily = RobotoMonoFontFamily,
                                                            fontWeight = FontWeight.Bold,
                                                            fontSize = 14.sp,
                                                            softWrap = true
                                                        )
                                                        Text(
                                                            text = rec.summary,
                                                            color = TextSecondary,
                                                            fontSize = 13.sp,
                                                            softWrap = true
                                                        )
                                                    }
                                                }
                                            }
                                            is AlertHistoryEntry.Live -> {
                                                val alert = entry.alert
                                                val savedEntity = trackedWallets.firstOrNull {
                                                    it.address.equals(alert.walletAddress, ignoreCase = true)
                                                }
                                                val isWalletAlertOn = savedEntity?.let { it.alertOnWithdrawal || it.alertOnTrade } ?: true
                                                AlertCard(
                                                    alert = alert,
                                                    isSavedWalletAlertOn = isWalletAlertOn,
                                                    onToggleWalletAlert = if (savedEntity != null) {
                                                        {
                                                            val next = !isWalletAlertOn
                                                            viewModel.setTrackedWalletAlertsEnabled(savedEntity.address, next)
                                                            Toast.makeText(
                                                                context,
                                                                if (next) "Alerts enabled for ${savedEntity.nickname}" else "Muted alerts for ${savedEntity.nickname}",
                                                                Toast.LENGTH_SHORT
                                                            ).show()
                                                        }
                                                    } else null,
                                                    onInspectWallet = { viewModel.inspectWallet(alert.walletAddress) }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                AlertsHubViewMode.PUSH_SETTINGS -> {
                    PhoneNotificationSettingsCard(
                        topHeaderContent = {
                            BackgroundAlertDeliverySettingsCard(
                                config = backgroundAlertConfig,
                                enabledRuleCount = customAlertRules.count { it.enabled },
                                recentBackgroundRecords = recentBgAlertHistory,
                                isPoolOpsPaired = poolOpsConfig != null,
                                onToggleBackgroundSync = { enabled ->
                                    val next = backgroundAlertConfig.copy(
                                        backgroundSyncEnabled = enabled,
                                        lastBackgroundStatus = if (enabled) {
                                            "Scheduled every ${backgroundAlertConfig.pollIntervalMinutes} min"
                                        } else {
                                            "Background sync paused"
                                        }
                                    )
                                    backgroundAlertConfig = next
                                    OnChainAlertRuleStore.saveBackgroundConfig(context, next)
                                    BackgroundAlertScheduler.syncSchedule(context)
                                },
                                onSelectIntervalMinutes = { mins ->
                                    val next = backgroundAlertConfig.copy(
                                        pollIntervalMinutes = mins,
                                        lastBackgroundStatus = "Scheduled every $mins min"
                                    )
                                    backgroundAlertConfig = next
                                    OnChainAlertRuleStore.saveBackgroundConfig(context, next)
                                    BackgroundAlertScheduler.syncSchedule(context)
                                },
                                onToggleCategorySound = { category, enabled ->
                                    val nextMap = backgroundAlertConfig.soundEnabledByCategory.toMutableMap().apply {
                                        put(category, enabled)
                                    }
                                    val next = backgroundAlertConfig.copy(soundEnabledByCategory = nextMap)
                                    backgroundAlertConfig = next
                                    OnChainAlertRuleStore.saveBackgroundConfig(context, next)
                                },
                                onToggleCategoryVibrate = { category, enabled ->
                                    val nextMap = backgroundAlertConfig.vibrateEnabledByCategory.toMutableMap().apply {
                                        put(category, enabled)
                                    }
                                    val next = backgroundAlertConfig.copy(vibrateEnabledByCategory = nextMap)
                                    backgroundAlertConfig = next
                                    OnChainAlertRuleStore.saveBackgroundConfig(context, next)
                                },
                                onCheckNow = {
                                    BackgroundAlertScheduler.triggerImmediateCheck(context)
                                    Toast.makeText(
                                        context,
                                        "Running background sync & alert check…",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                    coroutineScope.launch {
                                        kotlinx.coroutines.delay(3500L)
                                        backgroundAlertConfig = OnChainAlertRuleStore.loadBackgroundConfig(context)
                                        recentBgAlertHistory = OnChainAlertRuleStore.loadTriggeredHistory(context)
                                    }
                                }
                            )
                        },
                        prefs = notificationPrefs,
                        hasOsPermission = hasOsPermission,
                        sentCount = phoneNotificationsSentCount,
                        trackedWallets = trackedWallets,
                        onToggleMasterPhoneNotifications = { enabled ->
                            if (enabled && !hasOsPermission) {
                                requestNotificationPermissionOrOpenSettings()
                            } else {
                                viewModel.setPhoneNotificationsEnabled(enabled)
                            }
                        },
                        onRequestOsPermission = {
                            requestNotificationPermissionOrOpenSettings()
                        },
                        onManageMonitoredWallets = {
                            viewModel.setWalletsHubSubTab(1)
                            viewModel.setNavIndex(0)
                        },
                        onToggleSoundVibrate = { viewModel.setNotificationSoundAndVibrate(it) },
                        onTestNotification = { txType ->
                            if (!hasOsPermission) {
                                pendingTestType = txType
                                requestNotificationPermissionOrOpenSettings()
                            } else {
                                val posted = viewModel.triggerTestPhoneNotification(txType)
                                Toast.makeText(
                                    context,
                                    if (posted) "Sent test phone notification!" else "Alert added to History (check Android notification settings)",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun AlertFilterChip(
    label: String,
    selected: Boolean,
    accent: Color,
    tag: String,
    onClick: () -> Unit
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .heightIn(min = 36.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) accent.copy(alpha = 0.22f) else SurfaceElevated)
            .border(1.dp, if (selected) accent else BorderSubtle, RoundedCornerShape(8.dp))
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .testTag(tag)
    ) {
        Text(
            text = label,
            color = if (selected) accent else TextSecondary,
            fontFamily = RobotoMonoFontFamily,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            fontSize = 11.sp,
            softWrap = true
        )
    }
}

/**
 * Standalone Top-Bar Heartbeat Workspace.
 * Opens strictly from the Global Top Bar Heartbeat Dot (or User Guide Jump) with zero Alerts View dropdown chrome.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HeartbeatDashboardScreen(
    viewModel: MintlayerSurveillanceViewModel,
    modifier: Modifier = Modifier
) {
    val prefs by viewModel.notificationPreferences.collectAsState()
    val heartbeat by viewModel.telemetryHeartbeat.collectAsState()
    val isStreaming by viewModel.isStreaming.collectAsState()
    val poolOpsConfig by viewModel.poolOpsConfig.collectAsState()
    val poolOpsHealth by viewModel.poolOpsHealth.collectAsState()
    val appUpdateNotice by viewModel.appUpdateNotice.collectAsState()
    val isCheckingAppUpdate by viewModel.isCheckingAppUpdate.collectAsState()
    val lastAppUpdateCheckStatus by viewModel.lastAppUpdateCheckStatus.collectAsState()
    val context = LocalContext.current
    val installedVersionName = remember(context) {
        AppUpdateChecker.normalizeVersionTag(AppUpdateChecker.resolveInstalledVersionName(context))
            .ifEmpty { AppUpdateChecker.resolveInstalledVersionName(context) }
    }
    val deviceAbi = remember { AppUpdateChecker.resolveRecommendedApkAbi() }

    val spacing = currentCardSpacing()
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Transparent)
            .verticalScroll(rememberScrollState())
            .padding(
                start = spacing.listContentPadding,
                end = spacing.listContentPadding,
                top = spacing.listContentPadding,
                bottom = 28.dp
            )
            .testTag("alerts_api_heartbeat_pane"),
        verticalArrangement = Arrangement.spacedBy(spacing.cardVerticalGap)
    ) {
        // 1. Clean Network & API Status Dashboard
        ApiHeartbeatDashboardCard(
            heartbeat = heartbeat,
            isStreaming = isStreaming,
            poolOpsConfig = poolOpsConfig,
            poolOpsHealth = poolOpsHealth,
            onPingNow = { viewModel.pingAllApisNow() },
            onResumeStream = {
                if (!isStreaming) {
                    viewModel.toggleStream()
                }
            }
        )

        // 2. Address Display Format Preference (FULL vs COMPACT Bech32m)
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .appThemeTactileSurface(shape = AppThemeFlushCardShape)
                .testTag("heartbeat_preferences_card"),
            shape = AppThemeFlushCardShape,
            colors = CardDefaults.cardColors(containerColor = SurfaceDark),
            border = CardDefaults.outlinedCardBorder().copy(
                width = AppThemeBorderWidth,
                brush = SolidColor(MintlayerGreen.copy(alpha = 0.55f))
            )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp)
            ) {
                Text(
                    text = "ADDRESS DISPLAY FORMAT",
                    style = MaterialTheme.typography.labelMedium,
                    color = MintlayerGreen,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    softWrap = true
                )

                Spacer(modifier = Modifier.height(12.dp))

                // Global Bech32m Identifier Format Toggle (FULL vs COMPACT)
                val isCompactBech32m = prefs.bech32mDisplayMode == Bech32mDisplayMode.COMPACT
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("bech32m_format_gear_section"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "BECH32M FORMAT",
                                color = if (isCompactBech32m) WhaleGold else NeonCyan,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                softWrap = true,
                                modifier = Modifier.align(Alignment.CenterVertically)
                            )
                            Box(
                                modifier = Modifier
                                    .align(Alignment.CenterVertically)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(
                                        if (isCompactBech32m) WhaleGold.copy(alpha = 0.2f) else NeonCyan.copy(alpha = 0.2f)
                                    )
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = if (isCompactBech32m) "COMPACT (HRP+6···6)" else "FULL BECH32M",
                                    color = if (isCompactBech32m) WhaleGold else NeonCyan,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp,
                                    softWrap = true
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(
                            text = prefs.bech32mDisplayMode.subtitle,
                            color = TextSecondary,
                            fontSize = 14.sp,
                            softWrap = true
                        )
                    }

                    Switch(
                        checked = isCompactBech32m,
                        onCheckedChange = { compact ->
                            viewModel.setBech32mDisplayMode(
                                if (compact) Bech32mDisplayMode.COMPACT else Bech32mDisplayMode.FULL
                            )
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = OnAccentWarning,
                            checkedTrackColor = WhaleGold,
                            uncheckedThumbColor = TextMuted,
                            uncheckedTrackColor = SurfaceElevated
                        ),
                        modifier = Modifier.testTag("bech32m_format_gear_switch")
                    )
                }
            }
        }

        // 3. Mintlayer AIO Self-Updater (Manual Check + Direct Install / GitHub)
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .appThemeTactileSurface(shape = AppThemeFlushCardShape)
                .testTag("app_updates_settings_card"),
            shape = AppThemeFlushCardShape,
            colors = CardDefaults.cardColors(containerColor = SurfaceDark),
            border = CardDefaults.outlinedCardBorder().copy(
                width = AppThemeBorderWidth,
                brush = SolidColor(NeonCyan.copy(alpha = 0.55f))
            )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.SystemUpdate,
                        contentDescription = null,
                        tint = NeonCyan,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "APP UPDATES — MINTLAYER AIO",
                        style = MaterialTheme.typography.labelMedium,
                        color = NeonCyan,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        softWrap = true
                    )
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "Installed: $installedVersionName",
                        color = TextPrimary,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.5.sp
                    )
                    if (deviceAbi != null) {
                        Text(
                            text = "• ABI: $deviceAbi",
                            color = TextSecondary,
                            fontFamily = RobotoMonoFontFamily,
                            fontSize = 12.5.sp
                        )
                    }
                }

                if (!lastAppUpdateCheckStatus.isNullOrBlank()) {
                    Text(
                        text = lastAppUpdateCheckStatus!!,
                        color = if (appUpdateNotice != null) MintlayerGreen else TextSecondary,
                        fontSize = 12.5.sp,
                        softWrap = true
                    )
                }

                val notice = appUpdateNotice
                if (notice != null) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(MintlayerGreen.copy(alpha = 0.18f))
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = "New: ${notice.latestVersionTag}",
                                color = MintlayerGreen,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp
                            )
                        }
                        if (notice.canInstallInApp) {
                            Button(
                                onClick = { viewModel.startAppSelfUpdate(notice) },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = NeonCyan,
                                    contentColor = OnAccentPrimary
                                ),
                                modifier = Modifier.testTag("app_updates_card_install_btn")
                            ) {
                                Text(
                                    text = "Install Update",
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.5.sp
                                )
                            }
                        }
                        OutlinedButton(
                            onClick = { openValidatedAppReleaseUrl(context, notice.releaseUrl) },
                            modifier = Modifier.testTag("app_updates_card_github_btn")
                        ) {
                            Text(
                                text = "GitHub",
                                color = TextPrimary,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 12.5.sp
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                contentDescription = null,
                                tint = TextPrimary,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }

                Button(
                    onClick = { viewModel.checkForAppUpdate(force = true, openDialogIfFound = true) },
                    enabled = !isCheckingAppUpdate,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SurfaceElevated,
                        contentColor = NeonCyan
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("app_updates_check_now_btn")
                ) {
                    if (isCheckingAppUpdate) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            color = NeonCyan,
                            strokeWidth = 2.dp
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Checking GitHub Releases…",
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                    } else {
                        Text(
                            text = "Check for Updates",
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PhoneNotificationSettingsCard(
    topHeaderContent: (@Composable () -> Unit)? = null,
    prefs: NotificationPreferences,
    hasOsPermission: Boolean,
    sentCount: Int,
    trackedWallets: List<TrackedWalletEntity>,
    onToggleMasterPhoneNotifications: (Boolean) -> Unit,
    onRequestOsPermission: () -> Unit,
    onManageMonitoredWallets: () -> Unit,
    onToggleSoundVibrate: (Boolean) -> Unit,
    onTestNotification: (AlertTransactionType) -> Unit
) {
    val activeSavedCount = remember(trackedWallets) {
        trackedWallets.count { it.alertOnWithdrawal || it.alertOnTrade }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .testTag("phone_notification_settings_card"),
        verticalArrangement = Arrangement.spacedBy(0.dp)
    ) {
        topHeaderContent?.invoke()
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .appThemeTactileSurface(shape = AppThemeFlushCardShape),
            shape = AppThemeFlushCardShape,
            colors = CardDefaults.cardColors(containerColor = SurfaceDark),
            border = CardDefaults.outlinedCardBorder().copy(
                width = AppThemeBorderWidth,
                brush = SolidColor(WhaleGold.copy(alpha = 0.65f))
            )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "PHONE NOTIFICATIONS",
                    style = MaterialTheme.typography.labelMedium,
                    color = WhaleGold,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.5.sp,
                    softWrap = true
                )

                // 1. Master Phone Push Notification Toggle
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.weight(1f).padding(end = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "PHONE PUSH ALERTS",
                                style = MaterialTheme.typography.titleSmall,
                                color = NeonCyan,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                softWrap = true
                            )
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(
                                        if (prefs.phoneNotificationsEnabled && hasOsPermission) {
                                            MintlayerGreen.copy(alpha = 0.2f)
                                        } else {
                                            WhaleGold.copy(alpha = 0.2f)
                                        }
                                    )
                                    .padding(horizontal = 7.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = if (prefs.phoneNotificationsEnabled && hasOsPermission) "ACTIVE ($sentCount SENT)" else "PAUSED",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (prefs.phoneNotificationsEnabled && hasOsPermission) MintlayerGreen else WhaleGold,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.5.sp,
                                    softWrap = true
                                )
                            }
                        }
                        Text(
                            text = "Allow Mintlayer AIO to display status-bar and heads-up notifications on your phone.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            fontSize = 12.5.sp,
                            lineHeight = 17.sp,
                            softWrap = true
                        )
                    }

                    Switch(
                        checked = prefs.phoneNotificationsEnabled && hasOsPermission,
                        onCheckedChange = onToggleMasterPhoneNotifications,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = OnAccentSecondary,
                            checkedTrackColor = MintlayerGreen,
                            uncheckedThumbColor = TextMuted,
                            uncheckedTrackColor = SurfaceElevated
                        ),
                        modifier = Modifier.testTag("master_phone_notification_switch")
                    )
                }

                // Android 13+ OS Permission Banner
                AnimatedVisibility(visible = !hasOsPermission) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(WhaleGold.copy(alpha = 0.16f))
                            .border(1.dp, WhaleGold.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "ANDROID NOTIFICATION PERMISSION REQUIRED",
                            style = MaterialTheme.typography.labelMedium,
                            color = WhaleGold,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.5.sp,
                            softWrap = true
                        )
                        Text(
                            text = "Tap Grant so Android can display status-bar and heads-up alerts on your phone.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextPrimary,
                            fontSize = 12.5.sp,
                            lineHeight = 17.sp,
                            softWrap = true
                        )
                        Button(
                            onClick = onRequestOsPermission,
                            colors = ButtonDefaults.buttonColors(containerColor = WhaleGold),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "GRANT NOTIFICATION PERMISSION",
                                color = OnAccentWarning,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.5.sp,
                                softWrap = true,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )
                        }
                    }
                }

                HorizontalDivider(color = BorderSubtle, thickness = 1.dp)

                // 2. Live In-App Sound & Vibration Toggle
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.weight(1f).padding(end = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "IN-APP ALERT SOUND",
                            color = TextPrimary,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            softWrap = true
                        )
                        Text(
                            text = "Play sound & vibration for live alerts while the app is open.",
                            color = TextSecondary,
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                            softWrap = true
                        )
                    }
                    Switch(
                        checked = prefs.soundAndVibrate,
                        onCheckedChange = onToggleSoundVibrate,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = OnAccentSecondary,
                            checkedTrackColor = MintlayerGreen,
                            uncheckedThumbColor = TextMuted,
                            uncheckedTrackColor = SurfaceElevated
                        )
                    )
                }

                HorizontalDivider(color = BorderSubtle, thickness = 1.dp)

                // 3. Saved Address Book Shortcut
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(SurfaceElevated)
                        .border(1.dp, BorderSubtle, RoundedCornerShape(8.dp))
                        .clickable { onManageMonitoredWallets() }
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                        .testTag("manage_wallet_alerts_shortcut_row"),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            imageVector = Icons.Default.NotificationsActive,
                            contentDescription = null,
                            tint = WhaleGold,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "$activeSavedCount/${trackedWallets.size} Saved Address(es) with Alerts Enabled",
                            color = TextPrimary,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.5.sp,
                            lineHeight = 17.sp,
                            softWrap = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Text(
                        text = "Manage saved addresses & pools in Address Book →",
                        color = NeonCyan,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                        softWrap = true
                    )
                }

                HorizontalDivider(color = BorderSubtle, thickness = 1.dp)

                // 4. 1-Tap Test Notification
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Sends a sample notification right now to confirm Android delivery.",
                        color = TextSecondary,
                        fontSize = 12.sp,
                        softWrap = true
                    )
                    Button(
                        onClick = { onTestNotification(AlertTransactionType.STAKING_OR_DELEGATION) },
                        colors = ButtonDefaults.buttonColors(containerColor = NeonCyan),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("send_test_phone_notification_btn")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = null,
                            tint = OnAccentPrimary,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "SEND TEST PHONE NOTIFICATION",
                            color = OnAccentPrimary,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.5.sp,
                            softWrap = true,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AlertCard(
    alert: SurveillanceAlert,
    isSavedWalletAlertOn: Boolean = true,
    onToggleWalletAlert: (() -> Unit)? = null,
    onInspectWallet: () -> Unit
) {
    val context = LocalContext.current
    val bech32mMode = LocalBech32mDisplayMode.current
    val txColor = Color(alert.transactionType.colorHex)
    val accentColor = if (alert.isSavedWallet || alert.isSearchedWallet) WhaleGold else txColor
    val spacing = currentCardSpacing()

    val canInspectAlertWallet = com.example.data.model.MintlayerNetwork.isMainnetAddress(alert.walletAddress)
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .appThemeTactileSurface(shape = AppThemeFlushCardShape)
            .clickable(enabled = canInspectAlertWallet) { onInspectWallet() }
            .testTag("alert_card_${alert.id}"),
        shape = AppThemeFlushCardShape,
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = CardDefaults.outlinedCardBorder().copy(
            brush = SolidColor(
                if (alert.isSavedWallet || alert.isSearchedWallet) WhaleGold.copy(alpha = 0.55f) else txColor.copy(alpha = 0.4f)
            )
        )
    ) {
        Column(
            modifier = Modifier.padding(
                start = spacing.cardInternalPadding,
                end = spacing.cardInternalPadding,
                top = spacing.cardInternalPadding,
                bottom = spacing.cardInternalPadding + 4.dp
            )
        ) {
            // Top Row: Transaction Category 3D Badge + Saved Badge + Exchange + Timestamp
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp)
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.Center,
                        verticalArrangement = Arrangement.Center,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .appTheme3dGlossPill(
                                containerColor = txColor.copy(alpha = 0.24f),
                                accentColor = txColor,
                                cornerRadius = 6.dp,
                                isSelected = true
                            )
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = alert.transactionType.shortTag,
                            style = MaterialTheme.typography.labelSmall,
                            color = txColor,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            softWrap = true
                        )
                    }

                    if (alert.isSavedWallet || alert.isSearchedWallet) {
                        FlowRow(
                            horizontalArrangement = Arrangement.Center,
                            verticalArrangement = Arrangement.Center,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .appTheme3dGlossPill(
                                    containerColor = WhaleGold.copy(alpha = 0.24f),
                                    accentColor = WhaleGold,
                                    cornerRadius = 6.dp,
                                    isSelected = true
                                )
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = if (alert.isSavedWallet) "★ TRACKED" else "◉ SEARCHED",
                                style = MaterialTheme.typography.labelSmall,
                                color = WhaleGold,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                softWrap = true
                            )
                        }
                    }

                    val nativeVenue = alert.exchange?.takeIf {
                        it == ExchangeType.MINTLAYER_DEX || it == ExchangeType.DYNAMIC_LISTING
                    }
                    if (nativeVenue != null) {
                        ExchangeBadge(exchange = nativeVenue)
                    }
                }

                Text(
                    text = formatTimeAgo(alert.timestamp),
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted
                )
            }

            Spacer(modifier = Modifier.height(spacing.sectionSpacing))

            // Title & Non-Wrapping ML Amount Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(accentColor)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = alert.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = accentColor,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        softWrap = true,
                        modifier = Modifier.weight(1f)
                    )
                }

                Text(
                    text = "${String.format(Locale.US, "%,.0f", alert.amountMl)} ML",
                    style = MaterialTheme.typography.titleMedium,
                    color = txColor,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    softWrap = true
                )
            }

            Spacer(modifier = Modifier.height(spacing.itemRowVerticalPadding))

            Text(
                text = formatEmbeddedBech32mInText(alert.message, bech32mMode),
                style = MaterialTheme.typography.bodyMedium,
                color = TextPrimary
            )

            Spacer(modifier = Modifier.height(spacing.sectionSpacing))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(7.dp))
                    .appTheme3dSunkenWell(
                        containerColor = SurfaceElevated,
                        accentColor = accentColor,
                        cornerRadius = 7.dp
                    )
                    .padding(horizontal = 10.dp, vertical = spacing.subCardPadding)
            ) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    WalletLabelBadge(
                        labelType = alert.walletLabel,
                        compact = true
                    )

                    val (reportCopied, triggerAlertReportHighlight) = rememberCopyHighlightState()
                    val copyBtnAccent = if (reportCopied) MintlayerGreen else WhaleGold
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .appTheme3dGlossPill(
                                containerColor = copyBtnAccent.copy(alpha = 0.24f),
                                accentColor = copyBtnAccent,
                                cornerRadius = 5.dp,
                                isSelected = true
                            )
                            .clickable {
                                val report = buildString {
                                    appendLine("=== ON-CHAIN ALERT ===")
                                    appendLine("[${alert.transactionType.shortTag}] ${alert.title}")
                                    appendLine("Volume: ${String.format(Locale.US, "%,.2f", alert.amountMl)} ML")
                                    val venueLabel = alert.exchange
                                        ?.takeIf { it == ExchangeType.MINTLAYER_DEX || it == ExchangeType.DYNAMIC_LISTING }
                                        ?.displayName
                                        ?: "Mintlayer Mainnet"
                                    appendLine("Venue: $venueLabel")
                                    appendLine("Details: ${alert.message}")
                                    appendLine("Wallet (${alert.walletLabel.shortLabel}): ${alert.walletAddress}")
                                    if (!alert.counterpartyAddress.isNullOrBlank()) {
                                        appendLine("Counterparty: ${alert.counterpartyAddress}")
                                    }
                                }.trim()
                                val copied = com.example.ui.components.copyPlainTextToClipboardSafe(
                                    context,
                                    "Mintlayer Alert Report",
                                    report
                                )
                                Toast.makeText(
                                    context,
                                    if (copied) "Copied alert report to clipboard!" else "Unable to copy alert report",
                                    Toast.LENGTH_SHORT
                                ).show()
                                if (copied) triggerAlertReportHighlight()
                            }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                            .testTag("copy_alert_report_${alert.id}")
                    ) {
                        Text(
                            text = if (reportCopied) "✓ Copied" else "Copy Report",
                            style = MaterialTheme.typography.labelSmall,
                            color = copyBtnAccent,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            softWrap = true
                        )
                    }

                    if (onToggleWalletAlert != null) {
                        val muteAccent = if (isSavedWalletAlertOn) MintlayerGreen else TextMuted
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(5.dp))
                                .appTheme3dGlossPill(
                                    containerColor = if (isSavedWalletAlertOn) MintlayerGreen.copy(alpha = 0.20f) else SurfaceDark,
                                    accentColor = muteAccent,
                                    cornerRadius = 5.dp,
                                    isSelected = isSavedWalletAlertOn
                                )
                                .clickable { onToggleWalletAlert() }
                                .padding(horizontal = 6.dp, vertical = 3.dp)
                        ) {
                            Icon(
                                imageVector = if (isSavedWalletAlertOn) Icons.Default.NotificationsActive else Icons.Default.NotificationsOff,
                                contentDescription = null,
                                tint = muteAccent,
                                modifier = Modifier.size(12.dp)
                            )
                            Spacer(modifier = Modifier.width(3.dp))
                            Text(
                                text = if (isSavedWalletAlertOn) "Alerts ON" else "Muted",
                                style = MaterialTheme.typography.labelSmall,
                                color = muteAccent,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                softWrap = true
                            )
                        }
                    }

                    if (canInspectAlertWallet) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.clickable { onInspectWallet() }
                        ) {
                            Text(
                                text = "Inspect →",
                                style = MaterialTheme.typography.labelSmall,
                                color = NeonCyan,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                softWrap = true
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                Text(
                    text = "WALLET ADDRESS",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted,
                    fontFamily = RobotoMonoFontFamily,
                    fontSize = 14.sp
                )
                Spacer(modifier = Modifier.height(1.dp))
                TapToCopyIdentifier(
                    rawValue = alert.walletAddress,
                    copyLabel = "Alert Wallet Address",
                    color = if (alert.isSavedWallet || alert.isSearchedWallet) WhaleGold else NeonCyan,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.testTag("copy_alert_wallet_${alert.id}")
                )

                if (!alert.counterpartyAddress.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "COUNTERPARTY ADDRESS",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted,
                        fontFamily = RobotoMonoFontFamily,
                        fontSize = 14.sp
                    )
                    Spacer(modifier = Modifier.height(1.dp))
                    TapToCopyIdentifier(
                        rawValue = alert.counterpartyAddress,
                        copyLabel = "Counterparty Address",
                        color = TextSecondary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.testTag("copy_alert_counterparty_${alert.id}")
                    )
                }
            }
        }
    }
}

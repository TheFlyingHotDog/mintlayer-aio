package com.example.ui.components

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.WifiFind
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.MainActivity
import com.example.data.model.MintlayerNetwork
import com.example.poolops.DiscoveredPoolOpsNode
import com.example.poolops.ParsedColdDecommissionUri
import com.example.poolops.PoolOpsColdDecommissionUriParser
import com.example.poolops.PoolOpsCoreUpgradeReadiness
import com.example.poolops.PoolOpsHarvestQueueTelemetry
import com.example.poolops.PoolOpsHealthSnapshot
import com.example.poolops.PoolOpsLanDiscovery
import com.example.poolops.PoolOpsNodeStatus
import com.example.poolops.PoolOpsPairingConfig
import com.example.poolops.PoolOpsRewardStrategyTelemetry
import com.example.poolops.PoolOpsStakingTelemetry
import com.example.poolops.PoolOpsPairingUriParser
import com.example.poolops.PoolOpsPoolSnapshot
import com.example.poolops.PoolOpsSseEvent
import com.example.poolops.PoolOpsTransportGuard
import com.example.ui.theme.AppThemeCardShape
import com.example.ui.theme.AppThemeFlushCardShape
import com.example.ui.theme.AppThemeSubCardCornerRadius
import com.example.ui.theme.BorderSubtle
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
import com.example.ui.theme.appTheme3dSunkenWell
import com.example.ui.theme.appThemeTactileSurface
import com.example.ui.viewmodel.MintlayerSurveillanceViewModel
import com.example.wallet.BiometricAuthHelper
import com.example.wallet.DecodedColdDecommissionRequest
import com.example.wallet.NativeMintlayerCryptoEngine
import com.example.wallet.PoolOperatorWalletRole
import com.example.wallet.PreparedVaultDecryptCipher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.math.BigInteger
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import javax.crypto.Cipher
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PoolOpsMonitorHost(
    viewModel: MintlayerSurveillanceViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val config by viewModel.poolOpsConfig.collectAsState()
    val health by viewModel.poolOpsHealth.collectAsState()
    val pools by viewModel.poolOpsPools.collectAsState()
    val unbondingDelegations by viewModel.poolOpsUnbondingDelegations.collectAsState()
    val events by viewModel.poolOpsRecentEvents.collectAsState()
    val market by viewModel.marketOverview.collectAsState()
    val isSyncing by viewModel.isSyncingPoolOps.collectAsState()
    val statusMsg by viewModel.poolOpsStatusMessage.collectAsState()
    val hideBalances by viewModel.hideBalances.collectAsState()

    var showPairingDialog by remember { mutableStateOf(false) }
    var showImportJsonDialog by remember { mutableStateOf(false) }
    var showDisconnectConfirm by remember { mutableStateOf(false) }
    var isDisconnecting by remember { mutableStateOf(false) }
    var disconnectAuthError by remember { mutableStateOf<String?>(null) }

    val spacing = currentCardSpacing()

    Surface(
        color = SurfaceDark,
        shape = AppThemeCardShape,
        border = BorderStroke(
            1.dp,
            if (config != null) statusAccentColor(health?.status ?: PoolOpsNodeStatus.OFFLINE).copy(alpha = 0.55f)
            else BorderSubtle
        ),
        modifier = modifier
            .fillMaxWidth()
            .appThemeTactileSurface(
                shape = AppThemeCardShape,
                accentColor = if (config != null) statusAccentColor(health?.status ?: PoolOpsNodeStatus.OFFLINE) else NeonCyan
            )
            .testTag("poolops_monitor_card")
    ) {
        Column(
            modifier = Modifier.padding(spacing.cardInternalPadding),
            verticalArrangement = Arrangement.spacedBy(spacing.sectionSpacing)
        ) {
            if (config == null) {
                // Compact Optional Unpaired Card (keeps standalone experience completely uncluttered)
                Tactile3dSectionHeader(
                    title = "ML POOLOPS NODE MONITOR",
                    subtitle = "Optional read-only companion for staking pool & node operators",
                    iconKind = Mintlayer3dIconKind.POOLOPS_FLEET_YIELD,
                    accentColor = NeonCyan
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Tactile3dButton(
                        onClick = { showPairingDialog = true },
                        containerColor = NeonCyan,
                        contentColor = OnAccentPrimary,
                        minHeight = 44.dp,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("poolops_open_pair_btn")
                    ) {
                        Icon(Icons.Default.Link, contentDescription = null, modifier = Modifier.size(16.dp))
                        Text(
                            text = "PAIR POOLOPS NODE",
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Black,
                            fontSize = 11.5.sp
                        )
                    }
                    Tactile3dOutlinedButton(
                        onClick = { showImportJsonDialog = true },
                        accentColor = WhaleGold,
                        minHeight = 44.dp,
                        modifier = Modifier.testTag("poolops_offline_import_btn")
                    ) {
                        Icon(Icons.Default.UploadFile, contentDescription = null, tint = WhaleGold, modifier = Modifier.size(16.dp))
                        Text(
                            text = "JSON",
                            color = WhaleGold,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.5.sp
                        )
                    }
                }
            } else {
                // Paired Live PoolOps Monitoring Suite
                val activeCfg = config!!
                val nodeStatus = health?.status ?: PoolOpsNodeStatus.OFFLINE
                val statusAccent = statusAccentColor(nodeStatus)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                    ) {
                        Mintlayer3dIconBadge(
                            kind = Mintlayer3dIconKind.POOLOPS_FLEET_YIELD,
                            badgeSize = 36.dp,
                            iconSize = 20.dp,
                            accentColor = statusAccent,
                            statusDotColor = statusAccent
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                text = activeCfg.label.uppercase(Locale.US),
                                color = TextPrimary,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Black,
                                fontSize = 14.sp,
                                softWrap = true
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(statusAccent.copy(alpha = 0.18f))
                                        .border(1.dp, statusAccent.copy(alpha = 0.65f), RoundedCornerShape(5.dp))
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        text = nodeStatus.badgeLabel,
                                        color = statusAccent,
                                        fontFamily = RobotoMonoFontFamily,
                                        fontWeight = FontWeight.Black,
                                        fontSize = 11.5.sp
                                    )
                                }
                                Text(
                                    text = "ML PoolOps v1 • ${activeCfg.nodeId}",
                                    color = TextMuted,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontSize = 11.sp,
                                    softWrap = true
                                )
                            }
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Tactile3dIconButton(
                            onClick = { viewModel.refreshPoolOpsNow() },
                            enabled = !isSyncing,
                            accentColor = NeonCyan,
                            minSize = 44.dp,
                            modifier = Modifier.testTag("poolops_refresh_btn")
                        ) {
                            if (isSyncing) {
                                CircularProgressIndicator(color = NeonCyan, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                            } else {
                                Icon(Icons.Default.Refresh, contentDescription = "Refresh PoolOps", tint = NeonCyan, modifier = Modifier.size(18.dp))
                            }
                        }
                        Tactile3dIconButton(
                            onClick = {
                                disconnectAuthError = null
                                showDisconnectConfirm = true
                            },
                            accentColor = FieryRed,
                            minSize = 44.dp,
                            modifier = Modifier.testTag("poolops_unpair_btn")
                        ) {
                            Icon(Icons.Default.LinkOff, contentDescription = "Disconnect PoolOps", tint = FieryRed, modifier = Modifier.size(18.dp))
                        }
                    }
                }

                // 2x2 Stacked Node & Staker Telemetry Grid (Zero Clipping)
                val h = health
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    PoolOpsMetricTile(
                        label = "SYNC & TIP HEIGHT",
                        value = if (h != null && h.sync.bestBlockHeight > 0L) {
                            "#${String.format(Locale.US, "%,d", h.sync.bestBlockHeight)}"
                        } else {
                            "Offline / Waiting"
                        },
                        subtext = if (h != null && h.sync.bestBlockHeight > 0L) {
                            val ibdSuffix = if (h.sync.isInitialBlockDownload) " • IBD" else ""
                            "${h.sync.tipLagSeconds}s lag • ${h.nodeVersion.ifBlank { "mainnet" }}$ibdSuffix"
                        } else {
                            h?.errorNote?.ifBlank { "Connect VPN or refresh" } ?: "Connect VPN or refresh"
                        },
                        accent = if (h?.sync?.isSynced == true && h.sync.isInitialBlockDownload != true) MintlayerGreen else WhaleGold,
                        modifier = Modifier.weight(1f)
                    )
                    PoolOpsMetricTile(
                        label = "PEERS & UPTIME",
                        value = if (h != null && h.sync.peerCount > 0) "${h.sync.peerCount} Peers" else "—",
                        subtext = if (h != null && h.staking.uptimeSeconds > 0L) {
                            "Uptime: ${formatUptime(h.staking.uptimeSeconds)}"
                        } else {
                            "Read-only telemetry"
                        },
                        accent = NeonCyan,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    val stakingOn = h?.staking?.stakingEnabled == true
                    PoolOpsMetricTile(
                        label = "STAKER ENGINE",
                        value = when {
                            h == null || h.status == PoolOpsNodeStatus.OFFLINE -> "OFFLINE"
                            stakingOn -> "STAKING ACTIVE"
                            else -> "STAKING PAUSED"
                        },
                        subtext = if (h != null && h.status != PoolOpsNodeStatus.OFFLINE) {
                            "${h.staking.activePoolsOperated} pool(s) • Wallet ${if (h.staking.walletLocked) "Locked" else "Unlocked"}"
                        } else {
                            "Standalone API v2 active"
                        },
                        accent = when {
                            h == null || h.status == PoolOpsNodeStatus.OFFLINE -> TextMuted
                            stakingOn -> MintlayerGreen
                            else -> FieryRed
                        },
                        modifier = Modifier.weight(1f)
                    )
                    PoolOpsMetricTile(
                        label = "BLOCKS (24H / 7D)",
                        value = if (h != null && h.status != PoolOpsNodeStatus.OFFLINE) {
                            "${h.staking.blocksProduced24h} / ${h.staking.blocksProduced7d}"
                        } else {
                            "—"
                        },
                        subtext = if (h != null && h.status != PoolOpsNodeStatus.OFFLINE) {
                            val luck = formatBlockLuckSummary(h.staking.blocksProduced7d, h.staking.expectedBlocks7d)
                            when {
                                luck != null -> "Luck ${luck.first}% • Exp ${String.format(Locale.US, "%.1f", h.staking.expectedBlocks7d)}"
                                h.staking.expectedBlocks7d > 0.0 -> "Expected 7d: ${String.format(Locale.US, "%.1f", h.staking.expectedBlocks7d)}"
                                else -> "Block production tracker"
                            }
                        } else {
                            "Block production tracker"
                        },
                        accent = WhaleGold,
                        modifier = Modifier.weight(1f)
                    )
                }

                // Live ticker shared across anomalies, unbonding countdowns, luck age, autopilot countdown, and SSE timestamps
                val telemetryAnomalies = h?.telemetry?.anomalies.orEmpty()
                val liveChainHeight = maxOf(
                    h?.telemetry?.networkPulse?.currentHeight ?: 0L,
                    h?.sync?.bestBlockHeight ?: 0L,
                    market.latestBlockHeight
                )
                val effectivePools = remember(pools, liveChainHeight) {
                    if (liveChainHeight > 0L) pools.map { it.withLiveChainHeight(liveChainHeight) } else pools
                }
                val effectiveUnbondingDelegations = remember(unbondingDelegations, liveChainHeight) {
                    if (liveChainHeight > 0L) unbondingDelegations.map { it.withLiveChainHeight(liveChainHeight) } else unbondingDelegations
                }
                val hasUnbondingCountdown = effectivePools.any { it.isUnbonding } ||
                    effectiveUnbondingDelegations.any { !it.isMatured }
                val hasAutopilotCountdown = h != null &&
                    h.status != PoolOpsNodeStatus.OFFLINE &&
                    (h.telemetry?.harvestQueue?.nextAutopilotSyncInSec ?: -1) >= 0
                val unbondingAnchorKey = remember(effectivePools, effectiveUnbondingDelegations) {
                    val poolPart = effectivePools.filter { it.isUnbonding }
                        .joinToString(",") { "${it.poolId}=${it.unbondingBlocksRemaining}" }
                    val delgPart = effectiveUnbondingDelegations
                        .joinToString(",") { "${it.id}=${it.blocksRemaining}:${it.pendingMempool}" }
                    "$poolPart|$delgPart"
                }
                val hasRewardFlowTimestamps = h?.telemetry?.rewardStrategy?.let {
                    it.flowLastHarvestOutAt.isNotBlank() || it.autoFillLastStakedAt.isNotBlank()
                } == true
                val liveNowMs = rememberLiveTickerNowMs(
                    intervalMs = if (hasAutopilotCountdown) 15_000L else 30_000L,
                    enabled = telemetryAnomalies.isNotEmpty() ||
                        events.isNotEmpty() ||
                        hasUnbondingCountdown ||
                        hasAutopilotCountdown ||
                        hasRewardFlowTimestamps ||
                        (h?.staking?.lastBlockProducedAtMs ?: 0L) > 0L
                )
                val unbondingAnchorMs = remember(unbondingAnchorKey) { liveNowMs }
                val unbondingElapsedSec = ((liveNowMs - unbondingAnchorMs) / 1000L).coerceAtLeast(0L)
                // Anchor multi-day unbonding countdowns to the consensus target block interval (120s/block)
                // rather than short-term observed network pulse variance.
                val countdownBlockTimeSec = com.example.wallet.resolveProtocolCountdownBlockTimeSec(
                    h?.telemetry?.networkPulse?.targetBlockTimeSec
                )

                // 7-Day Block Luck % & Last Block Won Strip
                if (h != null && h.status != PoolOpsNodeStatus.OFFLINE &&
                    (h.staking.expectedBlocks7d >= 0.05 ||
                        h.staking.lastBlockProducedHeight > 0L ||
                        h.staking.lastBlockProducedAtMs > 0L)
                ) {
                    PoolOpsFleetLuckBanner(
                        staking = h.staking,
                        nowMs = liveNowMs
                    )
                }

                // Live Autopilot Harvest Queue & Sync Countdown Strip
                val harvestQueue = h?.telemetry?.harvestQueue
                if (h != null && h.status != PoolOpsNodeStatus.OFFLINE && harvestQueue != null) {
                    PoolOpsAutopilotHarvestStrip(
                        harvestQueue = harvestQueue,
                        healthTimestampMs = h.timestampMs,
                        hideBalances = hideBalances,
                        nowMs = liveNowMs
                    )
                }

                // Live Auto-Fill & Reward Redistribution Flow Card
                val rewardStrategy = h?.telemetry?.rewardStrategy
                if (h != null && h.status != PoolOpsNodeStatus.OFFLINE && rewardStrategy != null) {
                    PoolOpsAutoFillRedistributionCard(
                        strategy = rewardStrategy,
                        hideBalances = hideBalances,
                        nowMs = liveNowMs
                    )
                }

                // Core v1.5.0-v1.5.2 / block 806,500 upgrade readiness & audited-ceiling banner (never silently hides v1.5.3+/v1.6.0/prerelease/skew alerts)
                val readiness = h?.upgradeReadiness
                if (readiness != null) {
                    val cleanRecommendedVer = PoolOpsCoreUpgradeReadiness.normalizeTargetVersion(
                        readiness.recommendedVersion.ifBlank { readiness.targetVersion }
                    )
                    val isBlockedCompat = readiness.compatibilityStatus in setOf(
                        PoolOpsCoreUpgradeReadiness.COMPAT_STATUS_UPGRADE_REQUIRED,
                        PoolOpsCoreUpgradeReadiness.COMPAT_STATUS_UNSUPPORTED_NEWER,
                        PoolOpsCoreUpgradeReadiness.COMPAT_STATUS_PRERELEASE_BLOCKED
                    )
                    val isCriticalReadiness = readiness.upgradeRequired ||
                        readiness.requiresPoolOpsUpdate ||
                        readiness.daemonVersionSkewCritical ||
                        isBlockedCompat
                    val shouldShowReadinessBanner = isCriticalReadiness ||
                        readiness.daemonVersionSkew ||
                        readiness.warningMessage.isNotBlank() ||
                        readiness.detail.isNotBlank() ||
                        readiness.headline.isNotBlank()
                    if (shouldShowReadinessBanner) {
                        val accent = when {
                            isCriticalReadiness -> FieryRed
                            readiness.daemonVersionSkew -> WhaleGold
                            else -> MintlayerGreen
                        }
                        val liveForkTip = maxOf(
                            h.telemetry?.networkPulse?.currentHeight ?: 0L,
                            h.sync.bestBlockHeight,
                            market.latestBlockHeight
                        )
                        val effectiveForkRem = if (liveForkTip > 0L) {
                            (readiness.consensusForkHeight - liveForkTip).coerceAtLeast(0L)
                        } else {
                            readiness.blocksRemaining
                        }
                        val blocksRemText = effectiveForkRem?.let { rem ->
                            if (rem > 0L) " • ${String.format(Locale.US, "%,d", rem)} blocks until #${String.format(Locale.US, "%,d", readiness.consensusForkHeight)}"
                            else " • Consensus height #${String.format(Locale.US, "%,d", readiness.consensusForkHeight)} active"
                        }.orEmpty()
                        val titlePrefix = readiness.statusLabel.ifBlank {
                            if (isCriticalReadiness) "Core v$cleanRecommendedVer Action Required"
                            else "Core v1.5.x Ready"
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(7.dp))
                                .background(accent.copy(alpha = 0.12f))
                                .border(1.dp, accent.copy(alpha = 0.5f), RoundedCornerShape(7.dp))
                                .padding(8.dp)
                                .testTag("poolops_core_upgrade_readiness_banner"),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                text = "$titlePrefix$blocksRemText",
                                color = accent,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Black,
                                fontSize = 11.sp,
                                softWrap = true
                            )
                            if (readiness.headline.isNotBlank()) {
                                Text(
                                    text = readiness.headline,
                                    color = TextPrimary,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.5.sp,
                                    softWrap = true,
                                    modifier = Modifier.testTag("poolops_core_readiness_headline")
                                )
                            }
                            val rangeAndFlags = buildList {
                                if (readiness.supportedCoreRange.isNotBlank()) {
                                    add("Supported: ${readiness.supportedCoreRange}")
                                }
                                if (readiness.requiresPoolOpsUpdate) {
                                    add("ML-PoolOps update required")
                                }
                                if (readiness.daemonVersionSkewCritical) {
                                    add("Critical daemon version skew")
                                } else if (readiness.daemonVersionSkew) {
                                    add("Daemon version skew")
                                }
                                if ((readiness.daemonVersionSkew || readiness.daemonVersionSkewCritical) &&
                                    readiness.nodeDaemonVersion.isNotBlank() &&
                                    readiness.walletDaemonVersion.isNotBlank()
                                ) {
                                    add("node ${readiness.nodeDaemonVersion} / wallet ${readiness.walletDaemonVersion}")
                                }
                            }.joinToString(" • ")
                            if (rangeAndFlags.isNotBlank()) {
                                Text(
                                    text = rangeAndFlags,
                                    color = if (isCriticalReadiness) accent else TextSecondary,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontSize = 10.5.sp,
                                    softWrap = true,
                                    modifier = Modifier.testTag("poolops_core_readiness_range")
                                )
                            }
                            val nonDuplicateWarning = readiness.warningMessage
                                .ifBlank { readiness.detail }
                                .takeIf { it.isNotBlank() && !it.equals(readiness.headline, ignoreCase = true) }
                                .orEmpty()
                            val detailMsg = nonDuplicateWarning.ifBlank {
                                when {
                                    readiness.requiresPoolOpsUpdate ->
                                        "Update ML-PoolOps Desktop to support this Mintlayer Core release (supported range: ${readiness.supportedCoreRange.ifBlank { "Core v$cleanRecommendedVer" }})."
                                    readiness.daemonVersionSkewCritical ->
                                        "node-daemon and wallet-rpc-daemon versions are mismatched across a critical boundary. Update both binaries together."
                                    readiness.compatibilityStatus == PoolOpsCoreUpgradeReadiness.COMPAT_STATUS_PRERELEASE_BLOCKED ->
                                        "Pre-release Mintlayer Core builds are blocked on Mainnet. Install a stable Core v$cleanRecommendedVer release."
                                    readiness.upgradeRequired ->
                                        "Upgrade node daemon to Mintlayer Core v$cleanRecommendedVer before Mainnet block #${String.format(Locale.US, "%,d", readiness.consensusForkHeight)}."
                                    else -> ""
                                }
                            }
                            if (detailMsg.isNotBlank()) {
                                Text(
                                    text = detailMsg,
                                    color = TextSecondary,
                                    fontSize = 11.sp,
                                    softWrap = true,
                                    modifier = Modifier.testTag("poolops_core_readiness_detail")
                                )
                            }
                        }
                    }
                }

                // Live ML-PoolOps Telemetry Anomalies
                if (telemetryAnomalies.isNotEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("poolops_telemetry_anomalies_section"),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text(
                            text = "FLEET ANOMALIES (${telemetryAnomalies.size})",
                            color = FieryRed,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Black,
                            fontSize = 11.sp
                        )
                        if (h != null && h.timestampMs > 0L) {
                            Text(
                                text = "Live check • ${formatPoolOpsEventTimestamp(h.timestampMs, liveNowMs)}",
                                color = TextMuted,
                                fontFamily = RobotoMonoFontFamily,
                                fontSize = 10.sp,
                                softWrap = true,
                                modifier = Modifier.testTag("poolops_anomalies_checked_at")
                            )
                        }
                        telemetryAnomalies.take(4).forEach { anomaly ->
                            val anomAccent = when (anomaly.severity.trim().lowercase(Locale.US)) {
                                "critical", "error" -> FieryRed
                                "warning", "warn", "high" -> WhaleGold
                                else -> NeonCyan
                            }
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(anomAccent.copy(alpha = 0.1f))
                                    .border(1.dp, anomAccent.copy(alpha = 0.5f), RoundedCornerShape(7.dp))
                                    .padding(8.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = "[${anomaly.severity.ifBlank { "WARN" }.uppercase(Locale.US)}] ${anomaly.title.ifBlank { "PoolOps Anomaly" }}",
                                    color = anomAccent,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp,
                                    softWrap = true
                                )
                                if (anomaly.detail.isNotBlank()) {
                                    Text(
                                        text = anomaly.detail,
                                        color = TextSecondary,
                                        fontSize = 11.sp,
                                        softWrap = true
                                    )
                                }
                            }
                        }
                    }
                }

                // Operated & Watched Pools from PoolOps (collapsible; auto-collapses when > 2 items)
                if (effectivePools.isNotEmpty()) {
                    HorizontalDivider(color = BorderSubtle.copy(alpha = 0.7f))
                    val authoritativeFleetBlocks24h = h?.let { snapshot ->
                        maxOf(
                            snapshot.staking.blocksProduced24h.coerceAtLeast(0),
                            (snapshot.telemetry?.fleetYield?.blocks24h ?: 0).coerceAtLeast(0)
                        )
                    }
                    PoolOpsPoolsSection(
                        pools = effectivePools,
                        hideBalances = hideBalances,
                        fleetBlocks24h = authoritativeFleetBlocks24h,
                        currentChainHeight = liveChainHeight,
                        observedBlockTimeSec = countdownBlockTimeSec,
                        nowMs = liveNowMs,
                        elapsedSinceAnchorSec = unbondingElapsedSec,
                        anchorMs = unbondingAnchorMs,
                        onInspectPool = { poolId -> viewModel.lookupExplorerEntity(poolId) }
                    )
                }

                // Unbonding / Unstaking Delegations from PoolOps (collapsible; auto-collapses when > 2 items)
                if (effectiveUnbondingDelegations.isNotEmpty()) {
                    HorizontalDivider(color = BorderSubtle.copy(alpha = 0.7f))
                    PoolOpsUnbondingDelegationsSection(
                        unbondingDelegations = effectiveUnbondingDelegations,
                        hideBalances = hideBalances,
                        currentChainHeight = liveChainHeight,
                        observedBlockTimeSec = countdownBlockTimeSec,
                        nowMs = liveNowMs,
                        elapsedSinceAnchorSec = unbondingElapsedSec,
                        anchorMs = unbondingAnchorMs
                    )
                }

                // Recent Live SSE Events
                if (events.isNotEmpty()) {
                    PoolOpsLiveEventsSection(
                        events = events,
                        nowMs = liveNowMs,
                        onClearEvents = { viewModel.clearPoolOpsRecentEvents() },
                        onInspectEntity = { target -> viewModel.lookupExplorerEntity(target) }
                    )
                }

                statusMsg?.takeIf { it.isNotBlank() }?.let { msg ->
                    Text(
                        text = msg,
                        color = TextMuted,
                        fontFamily = RobotoMonoFontFamily,
                        fontSize = 11.sp,
                        softWrap = true
                    )
                }

                // Portable Address Book Sync Strip
                HorizontalDivider(color = BorderSubtle.copy(alpha = 0.7f))
                PoolOpsAddressBookSyncStrip(
                    onSyncToAddressBook = {
                        viewModel.syncPoolOpsWatchlistPull { res ->
                            res.onSuccess { cnt ->
                                Toast.makeText(context, "Saved $cnt PoolOps entry(ies) to Address Book", Toast.LENGTH_SHORT).show()
                            }.onFailure { err ->
                                Toast.makeText(context, err.message ?: "Address Book sync failed", Toast.LENGTH_LONG).show()
                            }
                        }
                    },
                    onExportJson = {
                        val json = viewModel.exportPoolOpsWatchlistJson()
                        val copied = copyPlainTextToClipboardSafe(context, "ML PoolOps Watchlist JSON", json)
                        Toast.makeText(
                            context,
                            if (copied) "Copied Address Book JSON" else "Unable to copy Address Book JSON (too large)",
                            Toast.LENGTH_SHORT
                        ).show()
                    },
                    onImportJson = { showImportJsonDialog = true }
                )
            }
        }
    }

    if (showPairingDialog) {
        var isManualPairBusy by remember { mutableStateOf(false) }
        PoolOpsPairingDialog(
            initialPairingUri = "",
            isPairingBusy = isManualPairBusy,
            onDismiss = {
                showPairingDialog = false
            },
            onConfirmPair = { baseUrl, token, nodeId, label, fp ->
                if (isManualPairBusy) return@PoolOpsPairingDialog
                isManualPairBusy = true
                viewModel.pairPoolOpsManual(
                    baseUrl = baseUrl,
                    bearerToken = token,
                    nodeId = nodeId,
                    label = label,
                    certFingerprintSha256 = fp
                ) { res ->
                    isManualPairBusy = false
                    res.onSuccess { paired ->
                        showPairingDialog = false
                        Toast.makeText(context, "Paired with ${paired.label}", Toast.LENGTH_SHORT).show()
                    }.onFailure { err ->
                        Toast.makeText(context, err.message ?: "Pairing failed", Toast.LENGTH_LONG).show()
                    }
                }
            },
            onConfirmCodePair = { baseUrl, sixDigitCode, certFp, onDone ->
                viewModel.pairPoolOpsWithCode(
                    baseUrl = baseUrl,
                    sixDigitCode = sixDigitCode,
                    certFingerprintSha256 = certFp
                ) { res ->
                    onDone()
                    res.onSuccess { paired ->
                        showPairingDialog = false
                        Toast.makeText(context, "Paired with ${paired.label}", Toast.LENGTH_SHORT).show()
                    }.onFailure { err ->
                        Toast.makeText(context, err.message ?: "Code pairing failed", Toast.LENGTH_LONG).show()
                    }
                }
            },
            onColdDecommissionQrScanned = { scannedUri ->
                showPairingDialog = false
                viewModel.receivePoolOpsColdDecommissionDeepLink(scannedUri, fromExternalOrigin = false)
            }
        )
    }

    if (showImportJsonDialog) {
        var jsonInput by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showImportJsonDialog = false },
            containerColor = SurfaceDark,
            title = {
                Text(
                    text = "IMPORT POOLOPS WATCHLIST JSON",
                    color = WhaleGold,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Black,
                    fontSize = 14.5.sp
                )
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Paste an ml-poolops v1 watchlist JSON bundle to merge pools, self-delegations, and wallets into your Address Book (unpinned by default).",
                        color = TextSecondary,
                        fontSize = 12.5.sp
                    )
                    OutlinedTextField(
                        value = jsonInput,
                        onValueChange = { jsonInput = it },
                        label = { Text("Watchlist JSON") },
                        minLines = 4,
                        maxLines = 7,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = WhaleGold,
                            unfocusedBorderColor = BorderSubtle,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary,
                            focusedContainerColor = ObsidianBackground,
                            unfocusedContainerColor = ObsidianBackground
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                    TextButton(
                        onClick = {
                            val clip = safeReadClipboardText(context)
                            if (!clip.isNullOrBlank()) {
                                jsonInput = clip
                            } else {
                                Toast.makeText(context, "Clipboard is empty", Toast.LENGTH_SHORT).show()
                            }
                        }
                    ) {
                        Icon(Icons.Default.ContentPaste, contentDescription = null, tint = NeonCyan, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Paste from Clipboard", color = NeonCyan, fontWeight = FontWeight.Bold)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.importPoolOpsWatchlistJson(jsonInput) { res ->
                            res.onSuccess { count ->
                                showImportJsonDialog = false
                                Toast.makeText(context, "Imported $count entry(ies) into Address Book", Toast.LENGTH_SHORT).show()
                            }.onFailure { err ->
                                Toast.makeText(context, "Invalid JSON: ${err.message}", Toast.LENGTH_LONG).show()
                            }
                        }
                    },
                    enabled = jsonInput.trim().isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(containerColor = WhaleGold, contentColor = OnAccentWarning)
                ) {
                    Text("Import", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showImportJsonDialog = false }) {
                    Text("Cancel", color = TextMuted)
                }
            }
        )
    }

    if (showDisconnectConfirm && config != null) {
        val activeNodeLabel = config!!.label
        AlertDialog(
            onDismissRequest = {
                if (!isDisconnecting) {
                    showDisconnectConfirm = false
                    disconnectAuthError = null
                }
            },
            properties = DialogProperties(
                dismissOnBackPress = !isDisconnecting,
                dismissOnClickOutside = !isDisconnecting
            ),
            containerColor = SurfaceDark,
            title = {
                Text(
                    text = "DISCONNECT POOLOPS NODE?",
                    color = FieryRed,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Black,
                    fontSize = 15.sp
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Remove the encrypted companion token and TLS certificate pin for \"$activeNodeLabel\" from this phone? You will need to re-pair via QR or pairing code from ML-PoolOps Desktop to reconnect. Your saved addresses and non-custodial wallets stay untouched.",
                        color = TextSecondary,
                        fontSize = 13.sp,
                        lineHeight = 18.sp
                    )
                    disconnectAuthError?.let { err ->
                        Text(
                            text = err,
                            color = FieryRed,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    HoldToConfirmButton(
                        text = "HOLD TO DISCONNECT NODE",
                        holdingText = "KEEP HOLDING TO UNPAIR…",
                        busyText = "DISCONNECTING…",
                        holdDurationMs = AccidentalTapGuardDefaults.STANDARD_HOLD_DURATION_MS,
                        enabled = !isDisconnecting,
                        isBusy = isDisconnecting,
                        containerColor = FieryRed,
                        contentColor = TextPrimary,
                        leadingIcon = Icons.Default.LinkOff,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("poolops_confirm_disconnect_btn"),
                        onConfirmed = {
                            if (isDisconnecting) return@HoldToConfirmButton
                            disconnectAuthError = null
                            val performDisconnect = {
                                viewModel.disconnectPoolOps()
                                isDisconnecting = false
                                showDisconnectConfirm = false
                                Toast.makeText(context, "Disconnected ML PoolOps node", Toast.LENGTH_SHORT).show()
                            }
                            if (BiometricAuthHelper.isDeviceCredentialConfigured(context)) {
                                isDisconnecting = true
                                InAppAuthPromptGuard.authenticateGuarded(
                                    context = context,
                                    title = "Disconnect ML PoolOps Node",
                                    subtitle = "Confirm identity to remove companion credentials for \"$activeNodeLabel\"",
                                    onSuccess = { performDisconnect() },
                                    onError = { err ->
                                        isDisconnecting = false
                                        disconnectAuthError = err
                                    }
                                )
                            } else {
                                performDisconnect()
                            }
                        }
                    )
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(
                    enabled = !isDisconnecting,
                    onClick = {
                        showDisconnectConfirm = false
                        disconnectAuthError = null
                    }
                ) {
                    Text("Cancel", color = TextMuted)
                }
            }
        )
    }
}

/**
 * Root-mounted host for deep-link & cross-screen PoolOps modals (`PoolOpsPairingDialog` and
 * `ColdDecommissionReturnDialog`) so they are never dropped when `PoolOpsMonitorHost` is
 * scrolled off-screen inside a `LazyColumn` (P1-19).
 */
@Composable
fun PoolOpsGlobalDialogsHost(
    viewModel: MintlayerSurveillanceViewModel
) {
    val context = LocalContext.current
    val config by viewModel.poolOpsConfig.collectAsState()
    val pendingUri by viewModel.pendingPoolOpsPairUri.collectAsState()
    val pendingPairFromExternal by viewModel.pendingPoolOpsPairFromExternalOrigin.collectAsState()
    val pendingColdDecomm by viewModel.pendingColdDecommission.collectAsState()
    val pendingColdDecommFromExternal by viewModel.pendingColdDecommFromExternalOrigin.collectAsState()

    if (!pendingUri.isNullOrBlank()) {
        var isManualPairBusy by remember(pendingUri) { mutableStateOf(false) }
        PoolOpsPairingDialog(
            initialPairingUri = pendingUri.orEmpty(),
            isExternalUntrustedOrigin = pendingPairFromExternal,
            isPairingBusy = isManualPairBusy,
            onDismiss = {
                viewModel.clearPendingPoolOpsPairUri()
            },
            onConfirmPair = { baseUrl, token, nodeId, label, fp ->
                if (isManualPairBusy) return@PoolOpsPairingDialog
                isManualPairBusy = true
                viewModel.pairPoolOpsManual(
                    baseUrl = baseUrl,
                    bearerToken = token,
                    nodeId = nodeId,
                    label = label,
                    certFingerprintSha256 = fp
                ) { res ->
                    isManualPairBusy = false
                    res.onSuccess { paired ->
                        viewModel.clearPendingPoolOpsPairUri()
                        Toast.makeText(context, "Paired with ${paired.label}", Toast.LENGTH_SHORT).show()
                    }.onFailure { err ->
                        Toast.makeText(context, err.message ?: "Pairing failed", Toast.LENGTH_LONG).show()
                    }
                }
            },
            onConfirmCodePair = { baseUrl, sixDigitCode, certFp, onDone ->
                viewModel.pairPoolOpsWithCode(
                    baseUrl = baseUrl,
                    sixDigitCode = sixDigitCode,
                    certFingerprintSha256 = certFp
                ) { res ->
                    onDone()
                    res.onSuccess { paired ->
                        viewModel.clearPendingPoolOpsPairUri()
                        Toast.makeText(context, "Paired with ${paired.label}", Toast.LENGTH_SHORT).show()
                    }.onFailure { err ->
                        Toast.makeText(context, err.message ?: "Code pairing failed", Toast.LENGTH_LONG).show()
                    }
                }
            },
            onColdDecommissionQrScanned = { scannedUri ->
                viewModel.clearPendingPoolOpsPairUri()
                viewModel.receivePoolOpsColdDecommissionDeepLink(scannedUri, fromExternalOrigin = false)
            }
        )
    }

    if (pendingColdDecomm != null) {
        val coldProfile by viewModel.coldDecommWalletState.collectAsState()
        val req = pendingColdDecomm!!
        val primaryColdAddr = coldProfile.profile?.primaryReceiveAddress.orEmpty()
        val coldAccountPubKeyHex = coldProfile.profile?.accountPubKeyHex.orEmpty()
        var ownedColdAddresses by remember(primaryColdAddr, coldAccountPubKeyHex) {
            mutableStateOf(
                if (primaryColdAddr.isNotBlank()) setOf(primaryColdAddr) else emptySet()
            )
        }
        var isDerivingColdVaultAddresses by remember(primaryColdAddr, coldAccountPubKeyHex) {
            mutableStateOf(primaryColdAddr.isNotBlank())
        }
        LaunchedEffect(primaryColdAddr, coldAccountPubKeyHex) {
            if (primaryColdAddr.isBlank()) {
                ownedColdAddresses = emptySet()
                isDerivingColdVaultAddresses = false
                return@LaunchedEffect
            }
            isDerivingColdVaultAddresses = true
            try {
                ownedColdAddresses = withContext(Dispatchers.Default) {
                    viewModel.getColdDecommissionVaultOwnedAddresses()
                }
            } finally {
                isDerivingColdVaultAddresses = false
            }
        }
        ColdDecommissionReturnDialog(
            request = req,
            coldVaultAddress = primaryColdAddr,
            coldVaultOwnedAddresses = ownedColdAddresses,
            isPoolOpsPaired = config != null,
            isExternalUntrustedOrigin = pendingColdDecommFromExternal,
            inspectHex = { hex -> viewModel.inspectColdDecommissionHex(hex) },
            onDismiss = { viewModel.clearPendingColdDecommission() },
            onSignWithColdVault = { updatedRequest, directMainnet, onDone ->
                viewModel.signAndBroadcastColdDecommissionWithVault(
                    request = updatedRequest,
                    broadcastDirectToMainnet = directMainnet,
                    onResult = { res ->
                        onDone()
                        res.onSuccess { msg ->
                            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                        }.onFailure { err ->
                            Toast.makeText(context, err.message ?: "Cold-vault signing failed", Toast.LENGTH_LONG).show()
                        }
                    }
                )
            },
            onBroadcastSigned = { signedHex, nonce, onDone ->
                viewModel.submitSignedColdDecommissionToPoolOps(
                    signedTxHex = signedHex,
                    callbackUrlOverride = req.callbackUrl,
                    expectedPoolId = req.poolId,
                    broadcastNonce = nonce,
                    externalOriginConfirmed = !pendingColdDecommFromExternal
                ) { res ->
                    onDone()
                    res.onSuccess { msg ->
                        Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                    }.onFailure { err ->
                        Toast.makeText(context, err.message ?: "Broadcast failed", Toast.LENGTH_LONG).show()
                    }
                }
            },
            inspectHexAsync = { hex -> viewModel.inspectColdDecommissionHexAsync(hex) },
            isLoadingColdVaultAddresses = isDerivingColdVaultAddresses,
            requiresHardwareCryptoObject = viewModel.requiresPoolOperatorCryptoObjectUnlock(PoolOperatorWalletRole.COLD_DECOMMISSION),
            onPrepareDecryptCipher = {
                viewModel.preparePoolOperatorDecryptCipher(PoolOperatorWalletRole.COLD_DECOMMISSION)
            },
            onSignWithColdVaultWithCipher = { updatedRequest, directMainnet, unlockedCipher, onDone ->
                viewModel.signAndBroadcastColdDecommissionWithVault(
                    request = updatedRequest,
                    broadcastDirectToMainnet = directMainnet,
                    onResult = { res ->
                        onDone()
                        res.onSuccess { msg ->
                            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                        }.onFailure { err ->
                            Toast.makeText(context, err.message ?: "Cold-vault signing failed", Toast.LENGTH_LONG).show()
                        }
                    },
                    unlockedCipher = unlockedCipher
                )
            },
            validateSignedHexLocally = { signedHex, expectedPoolId ->
                viewModel.validateSignedColdDecommissionHexLocally(signedHex, expectedPoolId)
            },
            onBroadcastSignedWithRequest = { signedHex, updatedReq, extOriginConfirmed, onDone ->
                viewModel.submitSignedColdDecommissionToPoolOps(
                    signedTxHex = signedHex,
                    callbackUrlOverride = updatedReq.callbackUrl,
                    expectedPoolId = updatedReq.poolId,
                    broadcastNonce = updatedReq.broadcastNonce,
                    externalOriginConfirmed = extOriginConfirmed
                ) { res ->
                    onDone()
                    res.onSuccess { msg ->
                        Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                    }.onFailure { err ->
                        Toast.makeText(context, err.message ?: "Broadcast failed", Toast.LENGTH_LONG).show()
                    }
                }
            }
        )
    }
}

@Composable
internal fun ColdDecommissionReturnDialog(
    request: ParsedColdDecommissionUri,
    coldVaultAddress: String,
    coldVaultOwnedAddresses: Set<String> = emptySet(),
    isPoolOpsPaired: Boolean,
    isExternalUntrustedOrigin: Boolean = false,
    inspectHex: (String) -> Result<DecodedColdDecommissionRequest>,
    onDismiss: () -> Unit,
    onSignWithColdVault: (ParsedColdDecommissionUri, Boolean, () -> Unit) -> Unit,
    onBroadcastSigned: (String, String, () -> Unit) -> Unit,
    inspectHexAsync: (suspend (String) -> Result<DecodedColdDecommissionRequest>)? = null,
    isLoadingColdVaultAddresses: Boolean = false,
    requiresHardwareCryptoObject: Boolean = false,
    onPrepareDecryptCipher: (() -> Result<PreparedVaultDecryptCipher>)? = null,
    onSignWithColdVaultWithCipher: ((ParsedColdDecommissionUri, Boolean, Cipher?, () -> Unit) -> Unit)? = null,
    validateSignedHexLocally: ((signedHex: String, expectedPoolId: String?) -> Result<String>)? = null,
    onBroadcastSignedWithRequest: ((signedHex: String, updatedRequest: ParsedColdDecommissionUri, externalOriginConfirmed: Boolean, onDone: () -> Unit) -> Unit)? = null
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    var activeRequest by remember(request) { mutableStateOf(request) }
    var unsignedHexInput by remember(request) { mutableStateOf(request.unsignedHex) }
    var signedHexInput by remember(request) { mutableStateOf("") }
    var manualBroadcastError by remember(request) { mutableStateOf<String?>(null) }
    var showManualFallback by remember(request) { mutableStateOf(coldVaultAddress.isBlank()) }
    var directMainnetMode by remember(request, isPoolOpsPaired) {
        mutableStateOf(request.callbackUrl.isBlank() && !isPoolOpsPaired)
    }
    var isSubmitting by remember(request) { mutableStateOf(false) }
    var externalOriginConfirmed by remember(request, isExternalUntrustedOrigin) {
        mutableStateOf(!isExternalUntrustedOrigin)
    }
    var pendingQrFilePath by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }

    fun applyScannedOrPastedColdInput(raw: String, fromQr: Boolean) {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return
        val parsedUri = PoolOpsColdDecommissionUriParser.parse(trimmed).getOrNull()
        if (parsedUri != null) {
            activeRequest = parsedUri
            unsignedHexInput = parsedUri.unsignedHex
            if (fromQr) {
                Toast.makeText(
                    context,
                    "Scanned Cold-Decommission QR (${parsedUri.poolId.take(14)}…)",
                    Toast.LENGTH_SHORT
                ).show()
            }
        } else {
            val cleanHex = trimmed.removePrefix("0x").removePrefix("0X")
            if (fromQr && cleanHex.none { it !in '0'..'9' && it !in 'a'..'f' && it !in 'A'..'F' } && cleanHex.length >= 20) {
                unsignedHexInput = cleanHex
                Toast.makeText(context, "Scanned unsigned decommission hex", Toast.LENGTH_SHORT).show()
            } else if (!fromQr) {
                unsignedHexInput = trimmed
            } else {
                Toast.makeText(
                    context,
                    "QR code is not a valid Mintlayer cold-decommission request.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    val coldQrCameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { captured ->
        MainActivity.setAwaitingCameraCapture(false)
        val path = pendingQrFilePath
        pendingQrFilePath = null
        val file = path?.let { java.io.File(it) }
        if (captured && file != null) {
            scope.launch {
                val decodedQr = try {
                    PoolOpsLanDiscovery.decodeQrFromFileAndCleanup(file)
                } finally {
                    purgeTempQrCaptureFiles(context, path)
                }
                if (!decodedQr.isNullOrBlank()) {
                    applyScannedOrPastedColdInput(decodedQr, fromQr = true)
                } else {
                    Toast.makeText(
                        context,
                        "Could not read Cold-Decommission QR clearly. Hold steady closer to the PC screen or paste the link.",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        } else {
            purgeTempQrCaptureFiles(context, path)
        }
    }

    // Purge temp QR files on genuine ON_STOP/dispose.
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && !MainActivity.isAwaitingCameraCapture()) {
                purgeTempQrCaptureFiles(context, pendingQrFilePath)
                pendingQrFilePath = null
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            MainActivity.setAwaitingCameraCapture(false)
            purgeTempQrCaptureFiles(context, pendingQrFilePath)
            pendingQrFilePath = null
        }
    }

    // Move native Rust FFI decoding off the Main thread to eliminate ANR on large PTX payloads.
    var decodedResult by remember(request) { mutableStateOf<Result<DecodedColdDecommissionRequest>?>(null) }
    var isDecodingHex by remember(request) { mutableStateOf(false) }

    LaunchedEffect(unsignedHexInput) {
        val clean = unsignedHexInput.trim().removePrefix("0x").removePrefix("0X")
        if (clean.length < 20) {
            decodedResult = null
            isDecodingHex = false
            return@LaunchedEffect
        }
        isDecodingHex = true
        decodedResult = try {
            if (inspectHexAsync != null) {
                inspectHexAsync(clean)
            } else {
                withContext(Dispatchers.Default) {
                    inspectHex(clean)
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            isDecodingHex = false
        }
    }
    val decoded = decodedResult?.getOrNull()
    val decodeError = decodedResult?.exceptionOrNull()?.message
    var permanentDecommConfirmed by remember(request, decoded?.txId) { mutableStateOf(false) }
    val isDecodeArmed = rememberTransitionArmGuard(
        stepKey = decoded?.txId ?: activeRequest.unsignedHex,
        cooldownMs = AccidentalTapGuardDefaults.DEFAULT_TRANSITION_ARM_COOLDOWN_MS
    )

    val ownedColdLowerSet = remember(coldVaultAddress, coldVaultOwnedAddresses) {
        (coldVaultOwnedAddresses + coldVaultAddress)
            .map { it.trim().lowercase(Locale.US) }
            .filter { it.isNotEmpty() }
            .toSet()
    }
    val expectedPoolId = activeRequest.poolId.trim()
    val rawRequestedOutput = activeRequest.outputAddress.trim()
    // P0-1: NEVER trust an untrusted external output_address over this phone's Cold Decommission Vault.
    val requestedOutputUntrusted = rawRequestedOutput.isNotEmpty() &&
        rawRequestedOutput.lowercase(Locale.US) !in ownedColdLowerSet
    val verifiedColdVaultDest = if (rawRequestedOutput.isNotEmpty() && !requestedOutputUntrusted) {
        rawRequestedOutput
    } else {
        coldVaultAddress.trim()
    }

    val decodedOutputs = decoded?.outputs.orEmpty()
    val singleInputSingleOutput = decoded != null && decoded.numInputs == 1 && decodedOutputs.size == 1
    val allOutputsLockThenTransfer = decodedOutputs.isNotEmpty() && decodedOutputs.all {
        it.outputType.equals("LockThenTransfer", ignoreCase = true)
    }
    val allOutputsLockBounded = decodedOutputs.isNotEmpty() && decodedOutputs.all { out ->
        val b = out.lockBlockCount
        b != null && b in 1L..NativeMintlayerCryptoEngine.MAX_COLD_DECOMMISSION_LOCK_BLOCKS
    }
    val allOutputsMatchColdVault = ownedColdLowerSet.isNotEmpty() &&
        decodedOutputs.isNotEmpty() &&
        decodedOutputs.all { it.destinationAddress.trim().lowercase(Locale.US) in ownedColdLowerSet }
    val allOutputsMatchRequested = rawRequestedOutput.isEmpty() ||
        (!requestedOutputUntrusted &&
            decodedOutputs.isNotEmpty() &&
            decodedOutputs.all { it.destinationAddress.equals(rawRequestedOutput, ignoreCase = true) })
    val stakerBalanceAtoms = decoded?.stakerBalanceAtoms
    val impliedFeeAtoms = decoded?.impliedFeeAtoms
    val feeValid = stakerBalanceAtoms != null &&
        impliedFeeAtoms != null &&
        impliedFeeAtoms > BigInteger.ZERO &&
        impliedFeeAtoms <= NativeMintlayerCryptoEngine.MAX_COLD_DECOMMISSION_FEE_ATOMS
    val poolIdMismatch = expectedPoolId.isNotBlank() &&
        decoded != null &&
        decoded.poolId.isNotBlank() &&
        !decoded.poolId.equals(expectedPoolId, ignoreCase = true)
    val expectedSignerMatchesVault = decoded?.requiredSignerAddresses?.any {
        it.trim().lowercase(Locale.US) in ownedColdLowerSet
    } == true
    val isFullySafeToSign = !isDecodingHex &&
        !isLoadingColdVaultAddresses &&
        decoded != null &&
        coldVaultAddress.isNotBlank() &&
        !requestedOutputUntrusted &&
        singleInputSingleOutput &&
        allOutputsLockThenTransfer &&
        allOutputsLockBounded &&
        allOutputsMatchColdVault &&
        allOutputsMatchRequested &&
        !poolIdMismatch &&
        feeValid

    AlertDialog(
        onDismissRequest = { if (!isSubmitting) onDismiss() },
        properties = DialogProperties(
            dismissOnBackPress = !isSubmitting,
            dismissOnClickOutside = !isSubmitting
        ),
        containerColor = SurfaceDark,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Default.Shield, contentDescription = null, tint = WhaleGold, modifier = Modifier.size(20.dp))
                Text(
                    text = "COLD DECOMMISSION SIGN & BROADCAST",
                    color = WhaleGold,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Black,
                    fontSize = 13.5.sp
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 480.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Inspect the decoded transaction below, authenticate with your Cold Decommission Vault, and broadcast directly to ML-PoolOps or Mintlayer Mainnet.",
                    color = TextSecondary,
                    fontSize = 11.5.sp,
                    lineHeight = 16.sp
                )

                if (isExternalUntrustedOrigin) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(WhaleGold.copy(alpha = 0.14f))
                            .border(1.dp, WhaleGold, RoundedCornerShape(8.dp))
                            .padding(9.dp)
                            .testTag("cold_decomm_external_origin_warning"),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "⚠ EXTERNAL DEEP LINK — VERIFY ORIGIN",
                            color = WhaleGold,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Black,
                            fontSize = 11.sp
                        )
                        Text(
                            text = "This cold-decommission request arrived from an external app link. Untrusted destination/callback overrides have been stripped and outputs remain strictly anchored to your phone's Cold Decommission Vault.",
                            color = TextPrimary,
                            fontSize = 11.sp,
                            lineHeight = 15.sp
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = !isSubmitting) {
                                    externalOriginConfirmed = !externalOriginConfirmed
                                }
                        ) {
                            Checkbox(
                                checked = externalOriginConfirmed,
                                onCheckedChange = { if (!isSubmitting) externalOriginConfirmed = it },
                                enabled = !isSubmitting,
                                colors = CheckboxDefaults.colors(checkedColor = WhaleGold, uncheckedColor = TextMuted),
                                modifier = Modifier.testTag("cold_decomm_external_origin_confirm_checkbox")
                            )
                            Text(
                                text = "I initiated this cold decommission myself and verified every decoded field below",
                                color = TextPrimary,
                                fontSize = 11.sp,
                                lineHeight = 15.sp
                            )
                        }
                    }
                }

                // Unsigned Hex / Deep-link input (pre-filled when opened from QR/deep link, editable if opened manually)
                if (request.unsignedHex.isBlank()) {
                    OutlinedTextField(
                        value = unsignedHexInput,
                        onValueChange = { raw ->
                            applyScannedOrPastedColdInput(raw, fromQr = false)
                        },
                        enabled = !isSubmitting,
                        label = { Text("Unsigned Decommission Hex (40…) or Deep Link", color = TextSecondary) },
                        minLines = 2,
                        maxLines = 4,
                        colors = poolOpsFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            enabled = !isSubmitting,
                            onClick = {
                                runCatching {
                                    purgeTempQrCaptureFiles(context, pendingQrFilePath)
                                    val (file, uri) = PoolOpsLanDiscovery.createTempQrCaptureTarget(context)
                                    pendingQrFilePath = file.absolutePath
                                    MainActivity.setAwaitingCameraCapture(true)
                                    coldQrCameraLauncher.launch(uri)
                                }.onFailure { err ->
                                    MainActivity.setAwaitingCameraCapture(false)
                                    purgeTempQrCaptureFiles(context, pendingQrFilePath)
                                    pendingQrFilePath = null
                                    Toast.makeText(
                                        context,
                                        err.message ?: "Camera unavailable — paste the Cold-Decommission link or hex.",
                                        Toast.LENGTH_LONG
                                    ).show()
                                }
                            },
                            border = BorderStroke(1.dp, WhaleGold.copy(alpha = 0.7f)),
                            modifier = Modifier
                                .defaultMinSize(minHeight = 40.dp)
                                .testTag("cold_decomm_scan_qr_btn")
                        ) {
                            Icon(Icons.Default.QrCodeScanner, contentDescription = null, tint = WhaleGold, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("Scan QR", color = WhaleGold, fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Bold, fontSize = 11.5.sp)
                        }
                        TextButton(
                            enabled = !isSubmitting,
                            onClick = {
                                val clip = safeReadClipboardText(context)
                                if (!clip.isNullOrBlank()) {
                                    applyScannedOrPastedColdInput(clip, fromQr = false)
                                } else {
                                    Toast.makeText(context, "Clipboard is empty", Toast.LENGTH_SHORT).show()
                                }
                            }
                        ) {
                            Icon(Icons.Default.ContentPaste, contentDescription = null, tint = NeonCyan, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Paste Hex / Link", color = NeonCyan, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }
                }

                if (isDecodingHex || isLoadingColdVaultAddresses) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(ObsidianBackground)
                            .border(1.dp, NeonCyan.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                            .padding(10.dp)
                            .testTag("cold_decomm_decoding_indicator"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CircularProgressIndicator(
                            color = NeonCyan,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = if (isDecodingHex) "Decoding unsigned transaction on background thread…" else "Verifying Cold Decommission Vault HD addresses…",
                            color = TextSecondary,
                            fontFamily = RobotoMonoFontFamily,
                            fontSize = 11.sp
                        )
                    }
                }

                if (requestedOutputUntrusted) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(FieryRed.copy(alpha = 0.14f))
                            .border(1.dp, FieryRed, RoundedCornerShape(8.dp))
                            .padding(9.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = "⚠ DESTINATION HIJACK BLOCKED",
                            color = FieryRed,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Black,
                            fontSize = 11.sp
                        )
                        Text(
                            text = "External link requested output_address ($rawRequestedOutput) which does NOT belong to your phone's Cold Decommission Vault ($coldVaultAddress). Signing is disabled.",
                            color = FieryRed,
                            fontSize = 11.sp,
                            lineHeight = 15.sp
                        )
                    }
                }

                // Decoded Verification Summary Card — anchored strictly to this phone's Cold Decommission Vault
                if (!isDecodingHex && !isLoadingColdVaultAddresses && decoded != null) {
                    val payoutMl = MintlayerNetwork.atomsBigIntegerToDecimalMl(decoded.totalCoinOutAtoms)
                    val stakerBalMl = stakerBalanceAtoms?.let { MintlayerNetwork.atomsBigIntegerToDecimalMl(it) }
                    val feeMl = impliedFeeAtoms?.let { MintlayerNetwork.atomsBigIntegerToDecimalMl(it) }
                    val cardAccent = if (isFullySafeToSign) MintlayerGreen else FieryRed
                    val feeColor = when {
                        !feeValid -> FieryRed
                        (feeMl ?: 0.0) > 1.0 -> WhaleGold
                        else -> MintlayerGreen
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(ObsidianBackground)
                            .border(1.dp, cardAccent.copy(alpha = 0.75f), RoundedCornerShape(8.dp))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.VerifiedUser,
                                contentDescription = null,
                                tint = cardAccent,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = "ON-DEVICE DECODED TRANSACTION (${decodedOutputs.size} OUTPUT${if (decodedOutputs.size == 1) "" else "S"})",
                                color = cardAccent,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Black,
                                fontSize = 10.5.sp
                            )
                        }
                        if (decoded.poolId.isNotBlank() || expectedPoolId.isNotBlank()) {
                            Text(
                                text = "DECODED POOL: ${decoded.poolId.ifBlank { "Unknown" }}",
                                color = if (poolIdMismatch) FieryRed else TextPrimary,
                                fontFamily = RobotoMonoFontFamily,
                                fontSize = 11.sp,
                                softWrap = true
                            )
                            if (poolIdMismatch) {
                                Text(
                                    text = "⚠ POOL ID MISMATCH: Request expected $expectedPoolId — signing blocked!",
                                    color = FieryRed,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp,
                                    softWrap = true
                                )
                            }
                        }
                        if (stakerBalMl != null) {
                            Text(
                                text = "POOL STAKER BALANCE: ${String.format(Locale.US, "%,.4f", stakerBalMl)} ML",
                                color = TextPrimary,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp
                            )
                        }
                        Text(
                            text = "RETURN TO COLD VAULT: ${String.format(Locale.US, "%,.4f", payoutMl)} ML",
                            color = if (allOutputsMatchColdVault && feeValid) MintlayerGreen else FieryRed,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Black,
                            fontSize = 12.sp
                        )
                        Text(
                            text = if (feeMl != null) {
                                "IMPLIED NETWORK FEE: ${String.format(Locale.US, "%,.6f", feeMl)} ML"
                            } else {
                                "IMPLIED NETWORK FEE: UNKNOWN (BLOCKED)"
                            },
                            color = feeColor,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp
                        )
                        if (coldVaultAddress.isNotBlank()) {
                            Text(
                                text = "YOUR COLD DECOMMISSION VAULT: $coldVaultAddress",
                                color = TextSecondary,
                                fontFamily = RobotoMonoFontFamily,
                                fontSize = 10.sp,
                                softWrap = true
                            )
                        }

                        // List EVERY decoded output individually; green ONLY when owned by this phone's Cold Vault
                        decodedOutputs.forEachIndexed { idx, out ->
                            val isLockTransfer = out.outputType.equals("LockThenTransfer", ignoreCase = true)
                            val destOwnedByColdVault = ownedColdLowerSet.isNotEmpty() &&
                                out.destinationAddress.trim().lowercase(Locale.US) in ownedColdLowerSet
                            val lockOk = out.lockBlockCount != null &&
                                out.lockBlockCount in 1L..NativeMintlayerCryptoEngine.MAX_COLD_DECOMMISSION_LOCK_BLOCKS
                            val rowSafe = isLockTransfer && destOwnedByColdVault && lockOk
                            val outMl = MintlayerNetwork.atomsBigIntegerToDecimalMl(out.amountAtoms)
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(SurfaceElevated)
                                    .border(
                                        1.dp,
                                        if (rowSafe) MintlayerGreen.copy(alpha = 0.45f) else FieryRed.copy(alpha = 0.85f),
                                        RoundedCornerShape(6.dp)
                                    )
                                    .padding(7.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = "OUTPUT #${idx + 1} • ${out.outputType.uppercase(Locale.US)} • ${String.format(Locale.US, "%,.4f", outMl)} ML",
                                    color = if (isLockTransfer) MintlayerGreen else FieryRed,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 10.5.sp
                                )
                                Text(
                                    text = "LOCK: ${out.lockSummary.ifBlank { "None" }}",
                                    color = if (lockOk) WhaleGold else FieryRed,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontSize = 10.sp
                                )
                                Text(
                                    text = "TO: ${out.destinationAddress.ifBlank { "Unknown" }}",
                                    color = if (destOwnedByColdVault) MintlayerGreen else FieryRed,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontSize = 10.sp,
                                    softWrap = true
                                )
                            }
                        }

                        Text(
                            text = when {
                                coldVaultAddress.isBlank() -> "Cold Decommission Vault not configured on this phone."
                                requestedOutputUntrusted ->
                                    "⚠ SAFETY BLOCK: External link specified a destination NOT owned by your Cold Decommission Vault. Signing disabled."
                                !singleInputSingleOutput ->
                                    "⚠ SAFETY BLOCK: Cold decommission must have exactly 1 pool input and 1 LockThenTransfer output. Signing disabled."
                                !allOutputsLockThenTransfer ->
                                    "⚠ SAFETY BLOCK: Output is NOT a LockThenTransfer decommission return. Signing disabled."
                                !allOutputsLockBounded ->
                                    "⚠ SAFETY BLOCK: Output timelock exceeds safe ForBlockCount ceiling (${NativeMintlayerCryptoEngine.MAX_COLD_DECOMMISSION_LOCK_BLOCKS} blocks). Signing disabled."
                                !feeValid ->
                                    "⚠ SAFETY BLOCK: Implied network fee is outside safe bounds (must be > 0 and <= 10 ML). Signing disabled."
                                poolIdMismatch ->
                                    "⚠ SAFETY BLOCK: Decoded pool ID does not match the requested pool ID. Signing disabled."
                                !allOutputsMatchColdVault ->
                                    "⚠ SAFETY BLOCK: Output pays an address NOT owned by your phone's Cold Decommission Vault. Signing disabled."
                                !allOutputsMatchRequested ->
                                    "⚠ SAFETY BLOCK: Decoded output does not match your verified Cold Vault destination. Signing disabled."
                                expectedSignerMatchesVault ->
                                    "✓ Verified: 1-input LockThenTransfer paying your Cold Decommission Vault with bounded lock & fee, and required key matches."
                                else ->
                                    "✓ Verified: 1-input LockThenTransfer paying your Cold Decommission Vault with bounded lock & fee (will scan HD keys when signing)."
                            },
                            color = cardAccent,
                            fontSize = 11.sp,
                            lineHeight = 15.sp
                        )
                    }
                } else if (!decodeError.isNullOrBlank()) {
                    Text(
                        text = "Unable to decode unsigned hex: $decodeError",
                        color = FieryRed,
                        fontSize = 11.5.sp,
                        lineHeight = 15.sp
                    )
                } else {
                    if (expectedPoolId.isNotBlank()) {
                        Text(
                            text = "POOL: $expectedPoolId",
                            color = TextPrimary,
                            fontFamily = RobotoMonoFontFamily,
                            fontSize = 11.sp,
                            softWrap = true
                        )
                    }
                    if (coldVaultAddress.isNotBlank()) {
                        Text(
                            text = "YOUR COLD DECOMMISSION VAULT: $coldVaultAddress",
                            color = MintlayerGreen,
                            fontFamily = RobotoMonoFontFamily,
                            fontSize = 11.sp,
                            softWrap = true
                        )
                    }
                }

                // Mandatory irreversible pool-decommission acknowledgment before any sign/broadcast action
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(FieryRed.copy(alpha = 0.12f))
                        .border(
                            1.dp,
                            if (permanentDecommConfirmed) WhaleGold else FieryRed.copy(alpha = 0.75f),
                            RoundedCornerShape(8.dp)
                        )
                        .clickable(enabled = !isSubmitting) {
                            permanentDecommConfirmed = !permanentDecommConfirmed
                        }
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "IRREVERSIBLE POOL DECOMMISSION",
                        color = FieryRed,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Black,
                        fontSize = 10.5.sp
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = permanentDecommConfirmed,
                            onCheckedChange = { if (!isSubmitting) permanentDecommConfirmed = it },
                            enabled = !isSubmitting,
                            colors = CheckboxDefaults.colors(
                                checkedColor = WhaleGold,
                                uncheckedColor = TextSecondary,
                                checkmarkColor = OnAccentWarning
                            ),
                            modifier = Modifier.testTag("cold_decomm_permanent_ack_checkbox")
                        )
                        Text(
                            text = "I understand decommissioning this pool is PERMANENT (cannot be undone) and locks the returned pledge for ~7,200 blocks.",
                            color = TextPrimary,
                            fontSize = 11.sp,
                            lineHeight = 15.sp
                        )
                    }
                }

                // Primary In-App Cold Vault Signing Path
                if (coldVaultAddress.isNotBlank()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !isSubmitting) { directMainnetMode = !directMainnetMode }
                    ) {
                        Checkbox(
                            checked = directMainnetMode,
                            onCheckedChange = { if (!isSubmitting) directMainnetMode = it },
                            enabled = !isSubmitting,
                            colors = CheckboxDefaults.colors(
                                checkedColor = NeonCyan,
                                uncheckedColor = TextMuted
                            )
                        )
                        Text(
                            text = "Broadcast directly to Mintlayer Mainnet API v2 (works even if PC is offline)",
                            color = TextSecondary,
                            fontSize = 11.sp,
                            lineHeight = 15.sp
                        )
                    }

                    val canSignColdDecomm = !isSubmitting &&
                        isFullySafeToSign &&
                        permanentDecommConfirmed &&
                        (!isExternalUntrustedOrigin || externalOriginConfirmed)
                    HoldToConfirmButton(
                        text = if (directMainnetMode) "HOLD TO SIGN & BROADCAST" else "HOLD TO SIGN & RETURN TO POOLOPS",
                        holdingText = "KEEP HOLDING TO DECOMMISSION…",
                        armingText = "REVIEW DECODED TX…",
                        busyText = "SIGNING & BROADCASTING…",
                        holdDurationMs = AccidentalTapGuardDefaults.CRITICAL_HOLD_DURATION_MS,
                        enabled = canSignColdDecomm,
                        armed = isDecodeArmed,
                        isBusy = isSubmitting,
                        containerColor = WhaleGold,
                        contentColor = OnAccentWarning,
                        leadingIcon = Icons.Default.Lock,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("cold_decomm_sign_with_vault_btn"),
                        onConfirmed = {
                            if (!canSignColdDecomm) return@HoldToConfirmButton
                            // P0-1: Anchor outputAddress strictly to this phone's verified Cold Decommission Vault address.
                            val updatedReq = activeRequest.copy(
                                poolId = expectedPoolId,
                                outputAddress = verifiedColdVaultDest,
                                unsignedHex = unsignedHexInput.trim()
                            )
                            // P1-20: Lock button BEFORE launching biometric/PIN prompt to prevent double-tap race.
                            isSubmitting = true
                            InAppAuthPromptGuard.authenticateForVaultOperationGuarded(
                                context = context,
                                title = "Sign Cold Pool Decommission",
                                subtitle = "Authorize your isolated Cold Decommission Vault to sign & broadcast",
                                requiresHardwareCryptoObject = requiresHardwareCryptoObject,
                                prepareDecryptCipher = {
                                    onPrepareDecryptCipher?.invoke()
                                        ?: Result.failure(IllegalStateException("Hardware decryption cipher provider is not configured."))
                                },
                                onSuccess = { unlockedCipher ->
                                    if (onSignWithColdVaultWithCipher != null) {
                                        onSignWithColdVaultWithCipher(updatedReq, directMainnetMode, unlockedCipher) {
                                            isSubmitting = false
                                        }
                                    } else {
                                        onSignWithColdVault(updatedReq, directMainnetMode) {
                                            isSubmitting = false
                                        }
                                    }
                                },
                                onError = { err ->
                                    isSubmitting = false
                                    Toast.makeText(context, err, Toast.LENGTH_SHORT).show()
                                }
                            )
                        }
                    )
                }

                // Collapsible Manual External Hardware / Air-Gapped Signer Fallback
                TextButton(
                    onClick = { showManualFallback = !showManualFallback },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (showManualFallback) "Hide Manual External Signer Hex" else "Advanced: External / Manual Signed Hex Fallback",
                        color = NeonCyan,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp
                    )
                }

                if (showManualFallback) {
                    if (unsignedHexInput.isNotBlank()) {
                        OutlinedButton(
                            onClick = {
                                val copied = copyPlainTextToClipboardSafe(
                                    context = context,
                                    label = "Unsigned Cold Decommission Hex",
                                    text = unsignedHexInput.trim(),
                                    autoClearMs = DEFAULT_SENSITIVE_CLIPBOARD_AUTO_CLEAR_MS
                                )
                                Toast.makeText(
                                    context,
                                    if (copied) "Copied unsigned decommission hex (auto-clears in 45s)" else "Unable to copy unsigned hex",
                                    Toast.LENGTH_SHORT
                                ).show()
                            },
                            border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.6f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = null, tint = NeonCyan, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Copy Unsigned Hex (${unsignedHexInput.trim().length / 2} bytes)", color = NeonCyan, fontWeight = FontWeight.Bold, fontSize = 11.5.sp)
                        }
                    }
                    OutlinedTextField(
                        value = signedHexInput,
                        onValueChange = {
                            signedHexInput = it
                            manualBroadcastError = null
                        },
                        label = { Text("Signed Transaction Hex", color = TextSecondary) },
                        placeholder = { Text("Paste externally signed hex to return to ML-PoolOps...", color = TextMuted) },
                        minLines = 2,
                        maxLines = 4,
                        colors = poolOpsFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    manualBroadcastError?.let { errText ->
                        Text(
                            text = errText,
                            color = FieryRed,
                            fontSize = 11.5.sp,
                            lineHeight = 15.sp,
                            modifier = Modifier.testTag("cold_decomm_manual_error")
                        )
                    }
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TextButton(
                            enabled = !isSubmitting,
                            onClick = {
                                val clip = safeReadClipboardText(context)
                                if (!clip.isNullOrBlank()) {
                                    signedHexInput = clip
                                    manualBroadcastError = null
                                } else {
                                    Toast.makeText(context, "Clipboard is empty", Toast.LENGTH_SHORT).show()
                                }
                            }
                        ) {
                            Icon(Icons.Default.ContentPaste, contentDescription = null, tint = NeonCyan, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Paste Signed Hex", color = NeonCyan, fontWeight = FontWeight.Bold, fontSize = 11.5.sp)
                        }
                        val canManualBroadcast = !isSubmitting &&
                            permanentDecommConfirmed &&
                            signedHexInput.trim().length >= 20 &&
                            (!isExternalUntrustedOrigin || externalOriginConfirmed)
                        HoldToConfirmButton(
                            text = "HOLD TO BROADCAST MANUAL HEX",
                            holdingText = "KEEP HOLDING TO BROADCAST…",
                            armingText = "REVIEW SIGNED HEX…",
                            busyText = "BROADCASTING…",
                            holdDurationMs = AccidentalTapGuardDefaults.CRITICAL_HOLD_DURATION_MS,
                            enabled = canManualBroadcast,
                            armed = isDecodeArmed,
                            isBusy = isSubmitting,
                            containerColor = MintlayerGreen,
                            contentColor = OnAccentSecondary,
                            leadingIcon = Icons.Default.Lock,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("cold_decomm_broadcast_manual_btn"),
                            onConfirmed = {
                                if (!canManualBroadcast) return@HoldToConfirmButton
                                val trimmedSignedHex = signedHexInput.trim()
                                manualBroadcastError = null
                                isSubmitting = true
                                scope.launch {
                                    val localValidation = if (validateSignedHexLocally != null) {
                                        withContext(Dispatchers.Default) {
                                            validateSignedHexLocally(trimmedSignedHex, expectedPoolId.ifBlank { null })
                                        }
                                    } else {
                                        Result.success(trimmedSignedHex)
                                    }
                                    val validatedHex = localValidation.getOrElse { err ->
                                        isSubmitting = false
                                        val msg = err.message ?: "Signed cold-decommission hex failed local validation."
                                        manualBroadcastError = msg
                                        Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                                        return@launch
                                    }
                                    InAppAuthPromptGuard.authenticateGuarded(
                                        context = context,
                                        title = "Broadcast Signed Cold Decommission",
                                        subtitle = "Authenticate to submit externally signed cold-decommission transaction",
                                        onSuccess = {
                                            if (onBroadcastSignedWithRequest != null) {
                                                onBroadcastSignedWithRequest(
                                                    validatedHex,
                                                    activeRequest,
                                                    externalOriginConfirmed
                                                ) {
                                                    isSubmitting = false
                                                }
                                            } else {
                                                onBroadcastSigned(validatedHex, activeRequest.broadcastNonce) {
                                                    isSubmitting = false
                                                }
                                            }
                                        },
                                        onError = { err ->
                                            isSubmitting = false
                                            manualBroadcastError = err
                                            Toast.makeText(context, err, Toast.LENGTH_SHORT).show()
                                        }
                                    )
                                }
                            }
                        )
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = { if (!isSubmitting) onDismiss() }, enabled = !isSubmitting) {
                Text("Close", color = TextMuted)
            }
        }
    )
}

internal fun formatBlockLuckSummary(
    blocks7d: Int,
    expectedBlocks7d: Double
): Pair<Int, String>? {
    if (!expectedBlocks7d.isFinite() || expectedBlocks7d < 0.05) return null
    val pct = ((blocks7d.coerceAtLeast(0).toDouble() / expectedBlocks7d) * 100.0).roundToInt()
    val label = "${pct}% luck (${blocks7d.coerceAtLeast(0)} / ${String.format(Locale.US, "%.1f", expectedBlocks7d)} exp)"
    return pct to label
}

internal fun formatAutopilotCountdownLabel(
    nextAutopilotSyncInSec: Int?,
    healthTimestampMs: Long = 0L,
    nowMs: Long = System.currentTimeMillis()
): String {
    if (nextAutopilotSyncInSec == null || nextAutopilotSyncInSec < 0) return "Autopilot standby"
    val elapsedSec = if (healthTimestampMs > 0L) {
        ((nowMs - healthTimestampMs) / 1000L).coerceAtLeast(0L)
    } else {
        0L
    }
    val remSec = (nextAutopilotSyncInSec.toLong() - elapsedSec).coerceAtLeast(0L)
    return when {
        remSec == 0L -> "Autopilot check due"
        remSec < 60L -> "Next check ~${remSec}s"
        else -> {
            val mins = remSec / 60L
            val secs = remSec % 60L
            if (secs > 0L) "Next check ~${mins}m ${secs}s" else "Next check ~${mins}m"
        }
    }
}

internal fun formatCompactRelativeAge(timestampMs: Long, nowMs: Long = System.currentTimeMillis()): String {
    if (timestampMs <= 0L) return "unknown"
    val diffSec = ((nowMs - timestampMs) / 1000L).coerceAtLeast(0L)
    return when {
        diffSec < 60L -> "${diffSec}s ago"
        diffSec < 3_600L -> "${diffSec / 60L}m ago"
        diffSec < 86_400L -> "${diffSec / 3_600L}h ago"
        else -> "${diffSec / 86_400L}d ago"
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PoolOpsFleetLuckBanner(
    staking: PoolOpsStakingTelemetry,
    nowMs: Long = System.currentTimeMillis(),
    modifier: Modifier = Modifier
) {
    val luck = formatBlockLuckSummary(staking.blocksProduced7d, staking.expectedBlocks7d)
    val luckAccent = when {
        luck == null -> NeonCyan
        luck.first >= 90 -> MintlayerGreen
        luck.first >= 60 -> WhaleGold
        else -> FieryRed
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(AppThemeSubCardCornerRadius))
            .appTheme3dSunkenWell(
                containerColor = SurfaceRecessed,
                accentColor = luckAccent,
                cornerRadius = AppThemeSubCardCornerRadius
            )
            .padding(horizontal = 11.dp, vertical = 9.dp)
            .testTag("poolops_fleet_luck_banner"),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Mintlayer3dIcon(
                    kind = Mintlayer3dIconKind.POOLOPS_FLEET_YIELD,
                    size = 16.dp,
                    accentColor = luckAccent
                )
                if (luck != null) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(luckAccent.copy(alpha = 0.16f))
                            .border(1.dp, luckAccent.copy(alpha = 0.6f), RoundedCornerShape(4.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        TabularKpiText(
                            text = "7D LUCK ${luck.first}%",
                            color = luckAccent,
                            fontSize = 10.5.sp
                        )
                    }
                }
            }
            Text(
                text = buildString {
                    if (luck != null) {
                        append("${staking.blocksProduced7d} / ${String.format(Locale.US, "%.1f", staking.expectedBlocks7d)} exp")
                    }
                    if (staking.blocksProduced30d > 0) {
                        if (isNotEmpty()) append(" • ")
                        append("30d: ${staking.blocksProduced30d} blk")
                    }
                }.ifBlank { "Block performance active" },
                color = TextSecondary,
                fontFamily = RobotoMonoFontFamily,
                fontSize = 10.5.sp
            )
        }
        val lastBlockLine = when {
            staking.lastBlockProducedHeight > 0L && staking.lastBlockProducedAtMs > 0L ->
                "Last block won: #${String.format(Locale.US, "%,d", staking.lastBlockProducedHeight)} • ${formatCompactRelativeAge(staking.lastBlockProducedAtMs, nowMs)}"
            staking.lastBlockProducedHeight > 0L ->
                "Last block won: #${String.format(Locale.US, "%,d", staking.lastBlockProducedHeight)}"
            staking.lastBlockProducedAtMs > 0L ->
                "Last block won: ${formatCompactRelativeAge(staking.lastBlockProducedAtMs, nowMs)}"
            else -> null
        }
        if (lastBlockLine != null) {
            Text(
                text = lastBlockLine,
                color = TextMuted,
                fontFamily = RobotoMonoFontFamily,
                fontSize = 10.5.sp,
                softWrap = true
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PoolOpsAutopilotHarvestStrip(
    harvestQueue: PoolOpsHarvestQueueTelemetry,
    healthTimestampMs: Long = 0L,
    hideBalances: Boolean = false,
    nowMs: Long = System.currentTimeMillis(),
    modifier: Modifier = Modifier
) {
    val countdownText = formatAutopilotCountdownLabel(
        nextAutopilotSyncInSec = harvestQueue.nextAutopilotSyncInSec,
        healthTimestampMs = healthTimestampMs,
        nowMs = nowMs
    )
    val accent = when {
        harvestQueue.eligiblePoolCount > 0 -> WhaleGold
        harvestQueue.nextAutopilotSyncInSec != null && harvestQueue.nextAutopilotSyncInSec >= 0 -> MintlayerGreen
        else -> NeonCyan
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(AppThemeSubCardCornerRadius))
            .appTheme3dSunkenWell(
                containerColor = SurfaceRecessed,
                accentColor = accent,
                cornerRadius = AppThemeSubCardCornerRadius
            )
            .padding(horizontal = 11.dp, vertical = 9.dp)
            .testTag("poolops_autopilot_harvest_strip"),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Mintlayer3dIcon(
                    kind = Mintlayer3dIconKind.POOLOPS_HARVEST_QUEUE,
                    size = 16.dp,
                    accentColor = accent
                )
                Text(
                    text = "AUTOPILOT HARVEST",
                    color = accent,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Black,
                    fontSize = 11.sp
                )
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(accent.copy(alpha = 0.16f))
                    .border(1.dp, accent.copy(alpha = 0.55f), RoundedCornerShape(4.dp))
                    .padding(horizontal = 6.dp, vertical = 1.dp)
                    .testTag("poolops_autopilot_countdown_pill")
            ) {
                Text(
                    text = countdownText,
                    color = accent,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.sp
                )
            }
        }
        val harvestedStr = if (hideBalances) {
            "•••• ML"
        } else {
            "${String.format(Locale.US, "%,.2f", harvestQueue.totalAutoHarvestedMl)} ML"
        }
        val queueParts = buildList {
            add("Queue: ${harvestQueue.eligiblePoolCount}")
            add("Batch: ${harvestQueue.nextBatchCount}/${harvestQueue.maxPerTick.coerceAtLeast(1)}")
            if (harvestQueue.remainingAfterNextBatch > 0) {
                add("+${harvestQueue.remainingAfterNextBatch} queued")
            }
            if (harvestQueue.inMempoolCooldownCount > 0) {
                add("${harvestQueue.inMempoolCooldownCount} cooldown")
            }
            add("Harvested: $harvestedStr")
        }.joinToString(" • ")
        Text(
            text = queueParts,
            color = TextSecondary,
            fontFamily = RobotoMonoFontFamily,
            fontSize = 10.5.sp,
            softWrap = true
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PoolOpsAutoFillRedistributionCard(
    strategy: PoolOpsRewardStrategyTelemetry,
    hideBalances: Boolean = false,
    nowMs: Long = System.currentTimeMillis(),
    modifier: Modifier = Modifier
) {
    var transfersExpanded by rememberSaveable { mutableStateOf(false) }
    val mode = strategy.mode.trim().lowercase(Locale.US)
    val phase = strategy.autoFillPhase.trim().lowercase(Locale.US)
    val accent = when (mode) {
        "auto_fill_pools" -> PurpleAccent
        "hold_and_accumulate" -> MintlayerGreen
        else -> NeonCyan
    }
    val modeLabel = when (mode) {
        "auto_fill_pools" -> "AUTO-FILL POOLS"
        "hold_and_accumulate" -> "COMPOUND & GROW"
        else -> "SWEEP TO WALLET"
    }
    val selectionLabel = if (strategy.autoFillPoolSelection.equals("selected_pool", ignoreCase = true)) {
        "Selected Pool"
    } else {
        "Lowest Sat."
    }
    val targetCapPct = strategy.autoFillTargetSaturationPct.takeIf { it.isFinite() && it > 0.0 } ?: 100.0
    val curSatPct = strategy.autoFillActivePoolSaturationPct?.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0

    fun fmtMl(v: Double): String {
        val safe = v.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
        return if (hideBalances) "•••• ML" else "${String.format(Locale.US, "%,.0f", safe)} ML"
    }

    fun fmtIsoShort(iso: String): String {
        val t = iso.trim()
        if (t.length < 16) return ""
        val parsedMs = runCatching {
            java.time.Instant.parse(t).toEpochMilli()
        }.getOrElse {
            runCatching {
                val pattern = if (t.length >= 19) "yyyy-MM-dd'T'HH:mm:ss" else "yyyy-MM-dd'T'HH:mm"
                val slice = t.take(if (t.length >= 19) 19 else 16)
                SimpleDateFormat(pattern, Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                }.parse(slice)?.time ?: 0L
            }.getOrDefault(0L)
        }
        val utcShort = if (parsedMs > 0L) {
            SimpleDateFormat("MM-dd HH:mm'Z'", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }.format(Date(parsedMs))
        } else {
            "${t.substring(5, 10)} ${t.substring(11, 16)}Z"
        }
        return if (parsedMs > 0L && nowMs > 0L) {
            "$utcShort (${formatTimeAgo(parsedMs, nowMs)})"
        } else {
            utcShort
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(AppThemeSubCardCornerRadius))
            .appTheme3dSunkenWell(
                containerColor = SurfaceRecessed,
                accentColor = accent,
                cornerRadius = AppThemeSubCardCornerRadius
            )
            .padding(horizontal = 11.dp, vertical = 9.dp)
            .testTag("poolops_autofill_redistribution_card"),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Mintlayer3dIcon(
                    kind = Mintlayer3dIconKind.POOLOPS_FLEET_YIELD,
                    size = 16.dp,
                    accentColor = accent
                )
                Text(
                    text = "AUTO-FILL & FLOW",
                    color = accent,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Black,
                    fontSize = 11.sp
                )
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(accent.copy(alpha = 0.16f))
                    .border(1.dp, accent.copy(alpha = 0.55f), RoundedCornerShape(4.dp))
                    .padding(horizontal = 6.dp, vertical = 1.dp)
            ) {
                Text(
                    text = "$modeLabel • ${targetCapPct.roundToInt()}%",
                    color = accent,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.sp
                )
            }
        }

        // Target Pool / Next-Pool Progress Bar
        if (mode == "auto_fill_pools" && phase == "filling_pool" && strategy.autoFillActivePoolLabel.isNotBlank()) {
            val fillFraction = (curSatPct / targetCapPct).toFloat().coerceIn(0.02f, 1f)
            val targetTitle = if (hideBalances) {
                "Filling Target ($selectionLabel) • ${formatPoolOpsSaturationPct(curSatPct)} / ${targetCapPct.roundToInt()}%"
            } else {
                "Filling ${strategy.autoFillActivePoolLabel} ($selectionLabel) • ${formatPoolOpsSaturationPct(curSatPct)} → ${targetCapPct.roundToInt()}%"
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = targetTitle,
                    color = TextPrimary,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.5.sp,
                    softWrap = true
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(ObsidianBackground)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(if (hideBalances) 0.04f else fillFraction)
                            .fillMaxHeight()
                            .background(PurpleAccent)
                    )
                }
                if (!hideBalances) {
                    Text(
                        text = "Remaining ~${String.format(Locale.US, "%,.0f", strategy.autoFillRemainingToTargetMl)} ML • Min batch ${String.format(Locale.US, "%,.0f", strategy.autoFillMinBatchMl)} ML",
                        color = TextMuted,
                        fontFamily = RobotoMonoFontFamily,
                        fontSize = 10.sp,
                        softWrap = true
                    )
                }
            }
        } else if (mode == "auto_fill_pools" && phase == "saturated_at_cap") {
            val capHeadline = if (hideBalances) {
                "Fleet Saturated at ${targetCapPct.roundToInt()}% Cap"
            } else if (strategy.nextPoolRequiredMl > 0.0) {
                "Fleet at ${targetCapPct.roundToInt()}% Cap • Next #${strategy.nextPoolNumber}: ${String.format(Locale.US, "%,.0f", strategy.nextPoolReserveMl)} / ${String.format(Locale.US, "%,.0f", strategy.nextPoolRequiredMl)} ML"
            } else {
                "All Active Pools at ${targetCapPct.roundToInt()}% Saturation Cap"
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = capHeadline,
                    color = MintlayerGreen,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.5.sp,
                    softWrap = true
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(ObsidianBackground)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(if (hideBalances) 0.04f else 1f)
                            .fillMaxHeight()
                            .background(MintlayerGreen)
                    )
                }
            }
        } else if (mode == "auto_fill_pools" || mode == "hold_and_accumulate") {
            val nextFrac = (strategy.nextPoolProgressPct / 100.0).toFloat().coerceIn(0.02f, 1f)
            val nextLine = if (hideBalances) {
                "Next Pool Reserve • ••••"
            } else {
                "Next Pool #${strategy.nextPoolNumber}: ${String.format(Locale.US, "%,.0f", strategy.nextPoolReserveMl)} / ${String.format(Locale.US, "%,.0f", strategy.nextPoolRequiredMl)} ML (${String.format(Locale.US, "%.1f%%", strategy.nextPoolProgressPct)})"
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = nextLine,
                    color = TextPrimary,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.5.sp,
                    softWrap = true
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(ObsidianBackground)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(if (hideBalances) 0.04f else nextFrac)
                            .fillMaxHeight()
                            .background(MintlayerGreen)
                    )
                }
            }
        }

        // 2x2 Outflows -> 10d Lock -> Staging -> Inflows Grid
        val outSub = when {
            hideBalances -> "Source pools"
            strategy.flowLastHarvestOutAt.isNotBlank() ->
                "${strategy.flowHarvestedOutCount}x • ${fmtIsoShort(strategy.flowLastHarvestOutAt)}"
            else -> "${strategy.flowHarvestedOutCount} harvests"
        }
        val lockSub = when {
            hideBalances -> "In transit"
            strategy.flowNextMaturingBlocks != null ->
                "${strategy.flowMaturingHarvestCount} lock • ${String.format(Locale.US, "%,d", strategy.flowNextMaturingBlocks)} blks"
            else -> "No locks"
        }
        val stgSub = if (hideBalances) "Account 0" else "Min ${String.format(Locale.US, "%,.0f", strategy.autoFillMinBatchMl)} ML"
        val inSub = when {
            hideBalances -> "Target pools"
            strategy.autoFillLastStakedAt.isNotBlank() ->
                "${strategy.flowAutoFilledInCount}x • ${fmtIsoShort(strategy.autoFillLastStakedAt)}"
            else -> "${strategy.flowAutoFilledInCount} stakes"
        }

        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            PoolOpsMetricTile(
                label = "OUT (HARVESTED)",
                value = fmtMl(strategy.flowHarvestedOutMl),
                subtext = outSub,
                accent = MintlayerGreen,
                modifier = Modifier.weight(1f)
            )
            PoolOpsMetricTile(
                label = "10D LOCK",
                value = fmtMl(strategy.flowMaturingHarvestMl),
                subtext = lockSub,
                accent = WhaleGold,
                modifier = Modifier.weight(1f)
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            PoolOpsMetricTile(
                label = "STAGING READY",
                value = fmtMl(strategy.stagingSpendableMl),
                subtext = stgSub,
                accent = NeonCyan,
                modifier = Modifier.weight(1f)
            )
            PoolOpsMetricTile(
                label = "AUTO-FILLED IN",
                value = fmtMl(strategy.flowAutoFilledInMl),
                subtext = inSub,
                accent = PurpleAccent,
                modifier = Modifier.weight(1f)
            )
        }

        if (!hideBalances && mode == "auto_fill_pools" && strategy.harvestThresholdMl > 10_000.0 && strategy.flowHarvestedOutCount == 0) {
            Text(
                text = "Note: Min Harvest Threshold is ${String.format(Locale.US, "%,.0f", strategy.harvestThresholdMl)} ML — lower it in ML-PoolOps Desktop to circulate rewards sooner.",
                color = WhaleGold,
                fontFamily = RobotoMonoFontFamily,
                fontSize = 10.sp,
                softWrap = true
            )
        }

        // Collapsible Recent Redistribution Transfers
        if (strategy.flowRecentTransfers.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp))
                    .background(ObsidianBackground.copy(alpha = 0.7f))
                    .clickable { transfersExpanded = !transfersExpanded }
                    .padding(horizontal = 8.dp, vertical = 6.dp)
                    .testTag("poolops_autofill_transfers_toggle"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "RECENT REDISTRIBUTION TRANSFERS (${strategy.flowRecentTransfers.size})",
                    color = TextSecondary,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.sp
                )
                Icon(
                    imageVector = if (transfersExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = if (transfersExpanded) "Collapse transfers" else "Expand transfers",
                    tint = TextSecondary,
                    modifier = Modifier.size(16.dp)
                )
            }
            if (transfersExpanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("poolops_autofill_transfers_list"),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    strategy.flowRecentTransfers.take(8).forEach { tx ->
                        val isIn = tx.direction.equals("auto_fill_in", ignoreCase = true)
                        val dirAccent = if (isIn) PurpleAccent else MintlayerGreen
                        val amtText = if (hideBalances) {
                            "•••• ML"
                        } else {
                            val safeAmt = tx.amountMl.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
                            "${if (isIn) "+" else "-"}${String.format(Locale.US, "%,.2f", safeAmt)} ML"
                        }
                        val poolTxt = if (hideBalances) "Pool ••" else tx.poolLabel.ifBlank { "Pool" }
                        val timeSuffix = if (hideBalances) {
                            ""
                        } else {
                            fmtIsoShort(tx.timestamp).takeIf { it.isNotBlank() }?.let { " • $it" }.orEmpty()
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .background(ObsidianBackground)
                                .border(1.dp, dirAccent.copy(alpha = 0.35f), RoundedCornerShape(6.dp))
                                .padding(horizontal = 8.dp, vertical = 5.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                    text = if (isIn) "IN" else "OUT",
                                    color = dirAccent,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Black,
                                    fontSize = 9.5.sp
                                )
                                Text(
                                    text = "$poolTxt$timeSuffix",
                                    color = TextSecondary,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontSize = 10.sp,
                                    softWrap = true
                                )
                            }
                            Text(
                                text = amtText,
                                color = dirAccent,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.5.sp
                            )
                        }
                    }
                }
            }
        }
    }
}

internal const val POOLOPS_POOLS_AUTO_COLLAPSE_THRESHOLD = 2

internal enum class PoolOpsPoolsAlertTone {
    NORMAL,
    WARNING,
    CRITICAL
}

internal data class PoolOpsPoolsCollapsedSummary(
    val totalPools: Int,
    val operatedCount: Int,
    val watchedCount: Int,
    val totalStakedMl: Double,
    val blocks24h: Int,
    val rewards24hMl: Double,
    val maxSaturationPct: Double,
    val oversaturatedCount: Int,
    val nearSaturationCount: Int,
    val unbondingCount: Int,
    val decommissionedCount: Int,
    val healthFlagPoolCount: Int,
    val alertTone: PoolOpsPoolsAlertTone
)

internal fun formatPoolOpsSaturationPct(pct: Double): String {
    if (!pct.isFinite() || pct <= 0.0) return "0.0%"
    val oneDec = String.format(Locale.US, "%.1f", pct)
    if (pct != 100.0 && (oneDec == "100.0" || pct in 99.95..100.05)) {
        val twoDec = String.format(Locale.US, "%.2f", pct)
        if (twoDec != "100.00") return "$twoDec%"
        return if (pct < 100.0) "99.99%" else "100.01%"
    }
    return "$oneDec%"
}

internal fun summarizePoolOpsPools(
    pools: List<PoolOpsPoolSnapshot>,
    fleetBlocks24h: Int? = null
): PoolOpsPoolsCollapsedSummary {
    val operatedCount = pools.count { it.role.equals("OPERATED", ignoreCase = true) }
    val watchedCount = (pools.size - operatedCount).coerceAtLeast(0)
    val totalStakedMl = pools.sumOf { p ->
        p.totalStakedMl.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
    }
    val operatedBlocks24h = pools
        .filter { it.role.equals("OPERATED", ignoreCase = true) }
        .sumOf { it.blocksProduced24h.coerceAtLeast(0) }
    val watchedBlocks24h = pools
        .filter { !it.role.equals("OPERATED", ignoreCase = true) }
        .sumOf { it.blocksProduced24h.coerceAtLeast(0) }
    val blocks24h = if (fleetBlocks24h != null && fleetBlocks24h >= 0 && operatedCount > 0) {
        fleetBlocks24h + watchedBlocks24h
    } else {
        operatedBlocks24h + watchedBlocks24h
    }
    val rewards24hMl = pools.sumOf { p ->
        p.rewardsEarned24hMl.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
    }
    val activeSats = pools
        .filter { !it.isDecommissioned }
        .map { p -> p.saturationPercent.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0 }
    val maxSaturationPct = activeSats.maxOrNull() ?: 0.0
    val oversaturatedCount = activeSats.count { it >= 100.0 }
    val nearSaturationCount = activeSats.count { it >= 85.0 && it < 100.0 }
    val unbondingCount = pools.count { it.isUnbonding }
    val decommissionedCount = pools.count { it.isDecommissioned }
    val healthFlagPoolCount = pools.count { p ->
        val satPct = p.saturationPercent.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
        p.healthFlags.any { raw ->
            val flag = raw.trim().uppercase(Locale.US)
            if (flag.isEmpty()) return@any false
            if (p.isDecommissioned && flag == "DECOMMISSIONED") return@any false
            if (p.isUnbonding && flag == "UNBONDING") return@any false
            if ((p.isDecommissioned || satPct >= 85.0) && (flag == "NEAR_SATURATION" || flag == "OVERSATURATED")) {
                return@any false
            }
            true
        }
    }
    val hasCriticalFlag = pools.any { p ->
        p.healthFlags.any { raw ->
            val f = raw.trim().uppercase(Locale.US)
            if (p.isDecommissioned && (f == "NEAR_SATURATION" || f == "OVERSATURATED")) return@any false
            f.contains("DECOMM") || f.contains("DISABLED") || f.contains("OVERSAT") || f.contains("ZERO_YIELD")
        }
    }
    val alertTone = when {
        decommissionedCount > 0 || unbondingCount > 0 || oversaturatedCount > 0 || hasCriticalFlag ->
            PoolOpsPoolsAlertTone.CRITICAL
        nearSaturationCount > 0 || healthFlagPoolCount > 0 ->
            PoolOpsPoolsAlertTone.WARNING
        else ->
            PoolOpsPoolsAlertTone.NORMAL
    }
    return PoolOpsPoolsCollapsedSummary(
        totalPools = pools.size,
        operatedCount = operatedCount,
        watchedCount = watchedCount,
        totalStakedMl = totalStakedMl,
        blocks24h = blocks24h,
        rewards24hMl = rewards24hMl,
        maxSaturationPct = maxSaturationPct,
        oversaturatedCount = oversaturatedCount,
        nearSaturationCount = nearSaturationCount,
        unbondingCount = unbondingCount,
        decommissionedCount = decommissionedCount,
        healthFlagPoolCount = healthFlagPoolCount,
        alertTone = alertTone
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PoolOpsPoolsSection(
    pools: List<PoolOpsPoolSnapshot>,
    hideBalances: Boolean = false,
    fleetBlocks24h: Int? = null,
    currentChainHeight: Long = 0L,
    observedBlockTimeSec: Double = 120.0,
    nowMs: Long = System.currentTimeMillis(),
    elapsedSinceAnchorSec: Long = 0L,
    anchorMs: Long? = null,
    onInspectPool: ((String) -> Unit)? = null,
    initialExpanded: Boolean? = null,
    autoCollapseThreshold: Int = POOLOPS_POOLS_AUTO_COLLAPSE_THRESHOLD,
    modifier: Modifier = Modifier
) {
    if (pools.isEmpty()) return
    val defaultExpanded = initialExpanded ?: (pools.size <= autoCollapseThreshold)
    var userExpandedOverride by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val isExpanded = userExpandedOverride ?: defaultExpanded

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("poolops_pools_section"),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 40.dp)
                .clip(RoundedCornerShape(6.dp))
                .clickable { userExpandedOverride = !isExpanded }
                .padding(vertical = 2.dp)
                .testTag("poolops_pools_toggle_btn"),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "OPERATED & MONITORED POOLS (${pools.size})",
                color = NeonCyan,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 11.5.sp,
                softWrap = true,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp)
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(NeonCyan.copy(alpha = 0.14f))
                    .border(1.dp, NeonCyan.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 7.dp, vertical = 4.dp)
            ) {
                Text(
                    text = if (isExpanded) "HIDE" else "SHOW",
                    color = NeonCyan,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Black,
                    fontSize = 10.5.sp
                )
                Icon(
                    imageVector = if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = if (isExpanded) "Collapse operated and monitored pools" else "Expand operated and monitored pools",
                    tint = NeonCyan,
                    modifier = Modifier.size(16.dp)
                )
            }
        }

        if (!isExpanded) {
            val summary = remember(pools, fleetBlocks24h) {
                summarizePoolOpsPools(pools, fleetBlocks24h = fleetBlocks24h)
            }
            val accentColor = when (summary.alertTone) {
                PoolOpsPoolsAlertTone.CRITICAL -> FieryRed
                PoolOpsPoolsAlertTone.WARNING -> WhaleGold
                PoolOpsPoolsAlertTone.NORMAL -> NeonCyan
            }
            val roleBreakdown = if (summary.operatedCount > 0 && summary.watchedCount > 0) {
                " (${summary.operatedCount} op / ${summary.watchedCount} watched)"
            } else {
                ""
            }
            val countLabel = "${summary.totalPools} pool${if (summary.totalPools == 1) "" else "s"}$roleBreakdown"
            val primaryLine = when {
                hideBalances -> "•••• ML • $countLabel"
                summary.totalStakedMl > 0.0 -> "${String.format(Locale.US, "%,.0f", summary.totalStakedMl)} ML • $countLabel"
                else -> countLabel
            }
            val rewardsStr = if (hideBalances) {
                "•••• ML"
            } else {
                "${String.format(Locale.US, "%,.1f", summary.rewards24hMl)} ML"
            }
            val alertParts = buildList {
                if (summary.oversaturatedCount > 0) add("${summary.oversaturatedCount} oversat")
                if (summary.nearSaturationCount > 0) add("${summary.nearSaturationCount} near sat")
                if (summary.unbondingCount > 0) add("${summary.unbondingCount} unbonding")
                if (summary.decommissionedCount > 0) add("${summary.decommissionedCount} decomm")
                if (summary.healthFlagPoolCount > 0) add("${summary.healthFlagPoolCount} flagged")
            }
            val statusLine = when {
                alertParts.isNotEmpty() -> alertParts.joinToString(" • ")
                summary.maxSaturationPct > 0.0 -> "All healthy • Max sat ${formatPoolOpsSaturationPct(summary.maxSaturationPct)}"
                else -> "All healthy"
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(accentColor.copy(alpha = 0.11f))
                    .border(1.dp, accentColor.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
                    .clickable { userExpandedOverride = true }
                    .padding(horizontal = 10.dp, vertical = 8.dp)
                    .testTag("poolops_pools_collapsed_summary"),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = primaryLine,
                        color = TextPrimary,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                        softWrap = true,
                        modifier = Modifier.padding(end = 8.dp)
                    )
                    Text(
                        text = "24h: ${summary.blocks24h} blk (+$rewardsStr)",
                        color = TextSecondary,
                        fontFamily = RobotoMonoFontFamily,
                        fontSize = 11.sp
                    )
                }
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = statusLine,
                        color = accentColor,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(end = 8.dp)
                    )
                    Text(
                        text = "Tap to expand",
                        color = TextMuted,
                        fontFamily = RobotoMonoFontFamily,
                        fontSize = 10.5.sp
                    )
                }
            }
        } else {
            pools.forEach { pool ->
                PoolOpsPoolRowCard(
                    pool = pool,
                    hideBalances = hideBalances,
                    currentChainHeight = currentChainHeight,
                    observedBlockTimeSec = observedBlockTimeSec,
                    nowMs = nowMs,
                    elapsedSinceAnchorSec = elapsedSinceAnchorSec,
                    anchorMs = anchorMs,
                    onInspectPool = onInspectPool
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PoolOpsPoolRowCard(
    pool: PoolOpsPoolSnapshot,
    hideBalances: Boolean = false,
    currentChainHeight: Long = 0L,
    observedBlockTimeSec: Double = 120.0,
    nowMs: Long = System.currentTimeMillis(),
    elapsedSinceAnchorSec: Long = 0L,
    anchorMs: Long? = null,
    onInspectPool: ((String) -> Unit)? = null
) {
    val roleAccent = if (pool.role.equals("OPERATED", ignoreCase = true)) MintlayerGreen else NeonCyan
    val canInspect = onInspectPool != null && pool.poolId.isNotBlank()
    val satPct = pool.saturationPercent.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
    val satAccent = when {
        satPct >= 100.0 -> FieryRed
        satPct >= 85.0 -> WhaleGold
        else -> MintlayerGreen
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(ObsidianBackground)
            .border(
                1.dp,
                if (pool.isDecommissioned) FieryRed.copy(alpha = 0.65f) else roleAccent.copy(alpha = 0.35f),
                RoundedCornerShape(8.dp)
            )
            .let { base ->
                if (canInspect) base.clickable { onInspectPool!!.invoke(pool.poolId) } else base
            }
            .padding(9.dp)
            .testTag("poolops_pool_row_${pool.poolId}"),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = pool.poolName.ifBlank { pool.poolId.take(14) },
                color = TextPrimary,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.Black,
                fontSize = 12.5.sp,
                lineHeight = 16.sp,
                modifier = Modifier.weight(1f),
                softWrap = true
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (pool.isAutoFillTarget && !pool.isDecommissioned) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(PurpleAccent.copy(alpha = 0.18f))
                            .border(1.dp, PurpleAccent.copy(alpha = 0.65f), RoundedCornerShape(5.dp))
                            .padding(horizontal = 5.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "TARGET",
                            color = PurpleAccent,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Black,
                            fontSize = 10.sp
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(5.dp))
                        .background(roleAccent.copy(alpha = 0.16f))
                        .border(1.dp, roleAccent.copy(alpha = 0.6f), RoundedCornerShape(5.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = pool.role.uppercase(Locale.US),
                        color = roleAccent,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.5.sp
                    )
                }
            }
        }
        val rewardsDisplay = if (hideBalances) "•••• ML" else "${String.format(Locale.US, "%,.1f", pool.rewardsEarned24hMl)} ML"
        PoolOpsInlineSegmentedLine(
            segments = listOf(
                "APY ${String.format(Locale.US, "%.2f%%", pool.effectiveApyPercent)}",
                "Margin ${String.format(Locale.US, "%.1f%%", pool.marginPercent)}",
                "24h: ${pool.blocksProduced24h} blk (+$rewardsDisplay)"
            ),
            color = TextSecondary,
            fontSize = 11.sp,
            lineHeight = 15.sp,
            testTagPrefix = "poolops_pool_apy_${pool.poolId}"
        )
        if (pool.totalStakedMl > 0.0 || pool.operatorPledgeMl > 0.0 || pool.delegatorCount > 0 || pool.blocksProduced7d > 0 || pool.blocksSignedTotal > 0) {
            val totalStakeStr = if (hideBalances) "•••• ML" else "${String.format(Locale.US, "%,.0f", pool.totalStakedMl)} ML"
            val pledgeStr = if (hideBalances) "••••" else String.format(Locale.US, "%,.0f", pool.operatorPledgeMl)
            val delgStr = if (hideBalances) "••••" else String.format(Locale.US, "%,.0f", pool.delegatedBalanceMl)
            val detailSegments = buildList {
                if (pool.totalStakedMl > 0.0 || pool.operatorPledgeMl > 0.0) {
                    add("Stake $totalStakeStr ($pledgeStr pledge / $delgStr delg)")
                }
                if (pool.delegatorCount > 0) {
                    add("${pool.delegatorCount} delegator${if (pool.delegatorCount == 1) "" else "s"}")
                }
                if (pool.blocksProduced7d > 0) {
                    add("7d: ${pool.blocksProduced7d} blk")
                }
                if (pool.blocksSignedTotal > 0 && pool.blocksSignedTotal > pool.blocksProduced7d) {
                    add("Total: ${pool.blocksSignedTotal} blk")
                }
                if (pool.costPerBlockMl > 0.0) {
                    add("Cost ${String.format(Locale.US, "%.1f", pool.costPerBlockMl)} ML")
                }
            }
            if (detailSegments.isNotEmpty()) {
                PoolOpsInlineSegmentedLine(
                    segments = detailSegments,
                    color = TextMuted,
                    fontSize = 10.5.sp,
                    lineHeight = 14.sp,
                    testTagPrefix = "poolops_pool_stake_${pool.poolId}"
                )
            }
        }
        val safeHarvestedOut = pool.harvestedOutMl.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
        val safeMaturingOut = pool.maturingOutMl.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
        val safeAutoFilledIn = pool.autoFilledInMl.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
        if (safeHarvestedOut > 0.0 || safeMaturingOut > 0.0 || safeAutoFilledIn > 0.0) {
            val flowSegments = buildList {
                if (safeHarvestedOut > 0.0) {
                    add(
                        if (hideBalances) "Out ••••"
                        else "Out -${String.format(Locale.US, "%,.0f", safeHarvestedOut)} ML"
                    )
                }
                if (safeMaturingOut > 0.0) {
                    add(
                        if (hideBalances) "Lock ••••"
                        else "10d Lock ${String.format(Locale.US, "%,.0f", safeMaturingOut)} ML"
                    )
                }
                if (safeAutoFilledIn > 0.0) {
                    add(
                        if (hideBalances) "In ••••"
                        else "Auto-Fill +${String.format(Locale.US, "%,.0f", safeAutoFilledIn)} ML"
                    )
                }
            }
            if (flowSegments.isNotEmpty()) {
                PoolOpsInlineSegmentedLine(
                    segments = flowSegments,
                    color = PurpleAccent,
                    fontSize = 10.sp,
                    lineHeight = 14.sp,
                    prefix = "Flow: ",
                    testTagPrefix = "poolops_pool_flow_${pool.poolId}"
                )
            }
        }
        if (satPct > 0.0 && !pool.isDecommissioned) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("poolops_pool_saturation_${pool.poolId}"),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "Saturation ${formatPoolOpsSaturationPct(satPct)}",
                        color = satAccent,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.sp,
                        lineHeight = 14.sp,
                        modifier = Modifier.padding(end = 8.dp)
                    )
                    if (satPct >= 85.0) {
                        Text(
                            text = if (satPct >= 100.0) "OVERSATURATED" else "NEAR SATURATION",
                            color = satAccent,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Black,
                            fontSize = 9.5.sp,
                            lineHeight = 14.sp
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(BorderSubtle.copy(alpha = 0.45f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth((satPct / 100.0).toFloat().coerceIn(0.02f, 1f))
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(2.dp))
                            .background(satAccent)
                    )
                }
            }
        }
        if (pool.isUnbonding) {
            PoolOpsPoolUnbondingStrip(
                pool = pool,
                currentChainHeight = currentChainHeight,
                observedBlockTimeSec = observedBlockTimeSec,
                nowMs = nowMs,
                elapsedSinceAnchorSec = elapsedSinceAnchorSec,
                anchorMs = anchorMs
            )
        }
        val visibleFlags = resolveVisiblePoolOpsHealthFlags(pool)
        if (visibleFlags.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                visibleFlags.forEach { flag ->
                    val flagColor = if (
                        flag.contains("DECOMM", ignoreCase = true) ||
                        flag.contains("DISABLED", ignoreCase = true) ||
                        flag.contains("OVERSAT", ignoreCase = true) ||
                        flag.contains("ZERO_YIELD", ignoreCase = true)
                    ) {
                        FieryRed
                    } else {
                        WhaleGold
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(flagColor.copy(alpha = 0.16f))
                            .border(1.dp, flagColor.copy(alpha = 0.6f), RoundedCornerShape(4.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = flag.replace('_', ' '),
                            color = flagColor,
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

/**
 * Renders a compact bullet-separated telemetry line as a flow-wrapping [Layout] of atomic segments
 * so multi-token segments (e.g., `Auto-Fill +559,990 ML`, `1 delegator`, `24h: 5 blk (+565.0 ML)`)
 * wrap cleanly as whole units without splitting trailing units or leaving oversized vertical gaps.
 *
 * Places `" • "` separators ONLY between adjacent segments that sit on the same row — suppressing
 * both dangling trailing bullets on wrapped rows and stray leading bullets at the start of
 * continuation rows — while matching the active theme's font metrics and Android fontScale
 * symmetrically on both sides of the bullet. If a single segment is wider than the available width
 * and wraps internally across multiple lines, it occupies its own row so subsequent segments never
 * render side-by-side next to it.
 *
 * Exposes the full joined ASCII-space string on the container semantics node (while clearing
 * duplicate text semantics on individual segment/separator [Text] nodes) so TalkBack and existing
 * UI text matchers read the line as one coherent utterance while segment and separator placement
 * remain inspectable via [testTagPrefix].
 */
@Composable
private fun PoolOpsInlineSegmentedLine(
    segments: List<String>,
    color: Color,
    fontSize: TextUnit,
    lineHeight: TextUnit,
    prefix: String = "",
    testTagPrefix: String? = null
) {
    val nonEmptySegments = segments.filter { it.isNotBlank() }
    if (nonEmptySegments.isEmpty()) return
    val fullSemanticText = buildString {
        if (prefix.isNotEmpty()) append(prefix)
        append(nonEmptySegments.joinToString(" • "))
    }
    Layout(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (testTagPrefix != null) Modifier.testTag(testTagPrefix) else Modifier)
            .semantics { text = AnnotatedString(fullSemanticText) },
        content = {
            nonEmptySegments.forEachIndexed { index, segment ->
                val rawDisplay = if (index == 0 && prefix.isNotEmpty()) "$prefix$segment" else segment
                Text(
                    text = bindPoolOpsNonBreakingUnits(rawDisplay),
                    color = color,
                    fontFamily = RobotoMonoFontFamily,
                    fontSize = fontSize,
                    lineHeight = lineHeight,
                    softWrap = true,
                    modifier = Modifier.clearAndSetSemantics {
                        if (testTagPrefix != null) {
                            testTag = "${testTagPrefix}_seg_$index"
                        }
                    }
                )
            }
            for (sepIndex in 0 until (nonEmptySegments.size - 1)) {
                Text(
                    text = " • ",
                    color = color,
                    fontFamily = RobotoMonoFontFamily,
                    fontSize = fontSize,
                    lineHeight = lineHeight,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.clearAndSetSemantics {
                        if (testTagPrefix != null) {
                            testTag = "${testTagPrefix}_sep_$sepIndex"
                        }
                    }
                )
            }
        }
    ) { measurables, constraints ->
        val n = nonEmptySegments.size
        val hasBoundedWidth = constraints.hasBoundedWidth
        val maxWidth = if (hasBoundedWidth) constraints.maxWidth else Int.MAX_VALUE
        val childConstraints = constraints.copy(minWidth = 0, minHeight = 0)

        val segPlaceables = ArrayList<Placeable>(n)
        for (i in 0 until n) {
            segPlaceables.add(measurables[i].measure(childConstraints))
        }
        val sepPlaceables = ArrayList<Placeable>((n - 1).coerceAtLeast(0))
        for (i in n until measurables.size) {
            sepPlaceables.add(measurables[i].measure(childConstraints))
        }
        val singleLineHeight = sepPlaceables.firstOrNull()?.height ?: 0

        val placedPlaceables = ArrayList<Placeable>(n * 2)
        val placedXs = IntArray(n * 2)
        val placedYs = IntArray(n * 2)
        var placedCount = 0

        var currentX = 0
        var currentY = 0
        var currentRowHeight = 0
        var maxRowWidth = 0
        var currentRowHasMultiLine = false

        for (i in 0 until n) {
            val seg = segPlaceables[i]
            val isMultiLine = singleLineHeight > 0 && seg.height > singleLineHeight + (singleLineHeight / 2)
            if (i == 0) {
                placedPlaceables.add(seg)
                placedXs[placedCount] = 0
                placedYs[placedCount] = 0
                placedCount++
                currentX = seg.width
                currentRowHeight = seg.height
                maxRowWidth = maxOf(maxRowWidth, currentX)
                currentRowHasMultiLine = isMultiLine
            } else {
                val sep = sepPlaceables[i - 1]
                val neededWidth = currentX.toLong() + sep.width.toLong() + seg.width.toLong()
                val fitsOnCurrentRow =
                    !currentRowHasMultiLine &&
                        !isMultiLine &&
                        (!hasBoundedWidth || neededWidth <= maxWidth.toLong())

                if (fitsOnCurrentRow) {
                    placedPlaceables.add(sep)
                    placedXs[placedCount] = currentX
                    placedYs[placedCount] = currentY
                    placedCount++
                    currentX += sep.width

                    placedPlaceables.add(seg)
                    placedXs[placedCount] = currentX
                    placedYs[placedCount] = currentY
                    placedCount++
                    currentX += seg.width

                    currentRowHeight = maxOf(currentRowHeight, sep.height, seg.height)
                    maxRowWidth = maxOf(maxRowWidth, currentX)
                } else {
                    currentY += currentRowHeight
                    currentX = 0
                    currentRowHeight = seg.height
                    currentRowHasMultiLine = isMultiLine

                    placedPlaceables.add(seg)
                    placedXs[placedCount] = 0
                    placedYs[placedCount] = currentY
                    placedCount++
                    currentX = seg.width
                    maxRowWidth = maxOf(maxRowWidth, currentX)
                }
            }
        }

        val totalWidth = constraints.constrainWidth(maxRowWidth)
        val totalHeight = constraints.constrainHeight(currentY + currentRowHeight)

        layout(totalWidth, totalHeight) {
            for (k in 0 until placedCount) {
                placedPlaceables[k].placeRelative(x = placedXs[k], y = placedYs[k])
            }
        }
    }
}

/**
 * Binds trailing numeric units (`ML`, `blk`, `pledge`, `delg`, `delegator(s)`) with non-breaking
 * spaces for visual display only (semantics retain plain ASCII spaces) so even if a single segment
 * must wrap internally on very narrow widths or 2.0x font scale, trailing units never orphan alone.
 */
private fun bindPoolOpsNonBreakingUnits(raw: String): String = raw
    .replace(" ML", "\u00A0ML")
    .replace(" blk", "\u00A0blk")
    .replace(" pledge", "\u00A0pledge")
    .replace(" delg", "\u00A0delg")
    .replace(" delegator", "\u00A0delegator")

/**
 * Normalizes, deduplicates, and filters `pool.healthFlags` for `PoolOpsPoolRowCard`:
 * - Suppresses `NEAR_SATURATION` / `OVERSATURATED` whenever the pool is decommissioned
 *   or the saturation progress bar already renders `NEAR SATURATION` (>= 85%) / `OVERSATURATED` (>= 100%).
 * - In fallback payloads where `saturationPercent` is missing (0.0), suppresses `NEAR_SATURATION`
 *   if `OVERSATURATED` is also present.
 */
internal fun resolveVisiblePoolOpsHealthFlags(pool: PoolOpsPoolSnapshot): List<String> {
    val satPct = pool.saturationPercent.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
    val normalized = LinkedHashSet<String>()
    if (pool.isDecommissioned) {
        normalized.add("DECOMMISSIONED")
    }
    pool.healthFlags.forEach { raw ->
        val clean = raw.trim().uppercase(Locale.US)
        if (clean.isNotEmpty()) normalized.add(clean)
    }
    val suppressSaturationChips = pool.isDecommissioned || satPct >= 85.0
    val hasOversaturated = "OVERSATURATED" in normalized
    return normalized.filter { flag ->
        when (flag) {
            "NEAR_SATURATION" -> !suppressSaturationChips && !hasOversaturated
            "OVERSATURATED" -> !suppressSaturationChips
            else -> true
        }
    }
}

@Composable
private fun PoolOpsMetricTile(
    label: String,
    value: String,
    subtext: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(AppThemeSubCardCornerRadius))
            .appTheme3dSunkenWell(
                containerColor = SurfaceRecessed,
                accentColor = accent,
                cornerRadius = AppThemeSubCardCornerRadius
            )
            .padding(11.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Text(
            text = label,
            color = TextMuted,
            fontFamily = RobotoMonoFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 11.sp,
            softWrap = true
        )
        TabularKpiText(
            text = value,
            color = accent,
            fontSize = 13.sp
        )
        Text(
            text = subtext,
            color = TextSecondary,
            fontFamily = RobotoMonoFontFamily,
            fontSize = 11.5.sp,
            softWrap = true
        )
    }
}

private enum class PoolOpsPairMode(val label: String) {
    QR_OR_URI("QR / LINK"),
    WIFI_CODE("WI-FI CODE"),
    MANUAL("MANUAL")
}

@Composable
internal fun PoolOpsPairingDialog(
    initialPairingUri: String,
    isExternalUntrustedOrigin: Boolean = false,
    isPairingBusy: Boolean = false,
    onDismiss: () -> Unit,
    onConfirmPair: (
        baseUrl: String,
        token: String,
        nodeId: String,
        label: String,
        certFingerprint: String
    ) -> Unit,
    onConfirmCodePair: (
        baseUrl: String,
        sixDigitCode: String,
        certFingerprint: String,
        onDone: () -> Unit
    ) -> Unit,
    onColdDecommissionQrScanned: ((String) -> Unit)? = null
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    var mode by remember { mutableStateOf(PoolOpsPairMode.QR_OR_URI) }
    var rawUri by remember(initialPairingUri) { mutableStateOf(initialPairingUri) }
    var showPairingUriPlaintext by remember { mutableStateOf(false) }
    var externalOriginConfirmed by remember(initialPairingUri, isExternalUntrustedOrigin) {
        mutableStateOf(!isExternalUntrustedOrigin)
    }
    var baseUrl by remember { mutableStateOf("") }
    var token by remember { mutableStateOf("") }
    var nodeId by remember { mutableStateOf("home-staker-01") }
    var label by remember { mutableStateOf("Home Mintlayer Staker") }
    var certFp by remember { mutableStateOf("") }

    // Wi-Fi Auto-Discovery + 6-Digit Code state
    var discoveredNodes by remember { mutableStateOf<List<DiscoveredPoolOpsNode>>(emptyList()) }
    var isScanningLan by remember { mutableStateOf(false) }
    var lanScanDone by remember { mutableStateOf(false) }
    var codeBaseUrl by remember { mutableStateOf("") }
    var wifiCertFp by remember { mutableStateOf("") }
    var sixDigitCode by remember { mutableStateOf("") }
    var isExchangingCode by remember { mutableStateOf(false) }
    var isAwaitingQrCamera by remember { mutableStateOf(false) }
    var pendingQrFilePath by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }

    val qrCameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { captured ->
        MainActivity.setAwaitingCameraCapture(false)
        isAwaitingQrCamera = false
        val path = pendingQrFilePath
        pendingQrFilePath = null
        val file = path?.let { java.io.File(it) }
        if (captured && file != null) {
            scope.launch {
                val decoded = try {
                    PoolOpsLanDiscovery.decodeQrFromFileAndCleanup(file)
                } finally {
                    // P3-6: Guarantee immediate deletion of temp QR camera capture immediately after decoding.
                    purgeTempQrCaptureFiles(context, path)
                }
                if (!decoded.isNullOrBlank()) {
                    if (onColdDecommissionQrScanned != null && PoolOpsColdDecommissionUriParser.parse(decoded).isSuccess) {
                        Toast.makeText(
                            context,
                            "Cold-Decommission QR detected — opening Cold Decommission signer…",
                            Toast.LENGTH_SHORT
                        ).show()
                        onColdDecommissionQrScanned(decoded)
                        onDismiss()
                    } else {
                        rawUri = decoded
                        Toast.makeText(context, "QR code scanned!", Toast.LENGTH_SHORT).show()
                    }
                } else {
                    Toast.makeText(
                        context,
                        "Could not read QR code clearly. Hold steady closer to the PC screen or use Wi-Fi 6-Digit Code.",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        } else {
            purgeTempQrCaptureFiles(context, path)
        }
    }

    fun runLanScan() {
        if (isScanningLan) return
        scope.launch {
            isScanningLan = true
            val found = PoolOpsLanDiscovery.discoverOnLan(timeoutMs = 1_600L)
            discoveredNodes = found
            // P1-11: NEVER auto-select an unauthenticated UDP discovery result — user must explicitly tap & verify.
            isScanningLan = false
            lanScanDone = true
        }
    }

    LaunchedEffect(mode) {
        if (mode == PoolOpsPairMode.WIFI_CODE && !lanScanDone) {
            runLanScan()
        }
    }

    val parsedUriResult = remember(rawUri) {
        if (rawUri.isBlank()) null else PoolOpsPairingUriParser.parse(rawUri)
    }

    val effectiveUrl = when (mode) {
        PoolOpsPairMode.QR_OR_URI -> parsedUriResult?.getOrNull()?.baseUrl.orEmpty()
        PoolOpsPairMode.WIFI_CODE -> codeBaseUrl
        PoolOpsPairMode.MANUAL -> baseUrl
    }
    val effectiveCertFp = when (mode) {
        PoolOpsPairMode.QR_OR_URI -> parsedUriResult?.getOrNull()?.certFingerprintSha256.orEmpty()
        PoolOpsPairMode.WIFI_CODE -> wifiCertFp
        PoolOpsPairMode.MANUAL -> certFp
    }
    val pairingPolicyResult = remember(effectiveUrl, effectiveCertFp) {
        if (effectiveUrl.isBlank()) null else PoolOpsTransportGuard.validatePairingConfig(
            baseUrl = effectiveUrl,
            certFingerprintSha256 = effectiveCertFp
        )
    }

    // P1-24 + P3-6: Clear PoolOps bearer token / pairing URI inputs on background & coordinate temp QR camera
    // captures with MainActivity.isAwaitingCameraCapture() so App Lock does not break QR scanning
    // while genuine ON_STOP / dispose ALWAYS purges temp QR photos unconditionally.
    ClearSecretsOnBackgroundEffect {
        if (!MainActivity.isAwaitingCameraCapture()) {
            rawUri = ""
            showPairingUriPlaintext = false
            token = ""
            sixDigitCode = ""
        }
    }
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && !MainActivity.isAwaitingCameraCapture()) {
                purgeTempQrCaptureFiles(context, pendingQrFilePath)
                pendingQrFilePath = null
                isAwaitingQrCamera = false
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            MainActivity.setAwaitingCameraCapture(false)
            purgeTempQrCaptureFiles(context, pendingQrFilePath)
            pendingQrFilePath = null
            isAwaitingQrCamera = false
            rawUri = ""
            showPairingUriPlaintext = false
            token = ""
            sixDigitCode = ""
        }
    }

    val pairingBusy = isExchangingCode || isPairingBusy
    AlertDialog(
        onDismissRequest = { if (!pairingBusy) onDismiss() },
        properties = DialogProperties(
            dismissOnBackPress = !pairingBusy,
            dismissOnClickOutside = !pairingBusy
        ),
        containerColor = SurfaceDark,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "PAIR WITH ML POOLOPS",
                    color = NeonCyan,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Black,
                    fontSize = 15.sp
                )
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.fillMaxWidth()) {
                    PoolOpsPairMode.entries.forEach { tab ->
                        val active = mode == tab
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 36.dp)
                                .clip(RoundedCornerShape(7.dp))
                                .background(if (active) NeonCyan else ObsidianBackground)
                                .border(1.dp, if (active) NeonCyan else BorderSubtle, RoundedCornerShape(7.dp))
                                .clickable { mode = tab }
                                .padding(horizontal = 4.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = tab.label,
                                color = if (active) OnAccentPrimary else TextSecondary,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Black,
                                fontSize = 11.5.sp
                            )
                        }
                    }
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 430.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Read-only monitoring pairing (no private keys or wallet secrets are ever shared). In ML-PoolOps, turn Mobile Companion ON in Wallets & Keys.",
                    color = TextSecondary,
                    fontSize = 12.sp,
                    lineHeight = 16.sp
                )

                if (isExternalUntrustedOrigin) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(WhaleGold.copy(alpha = 0.14f))
                            .border(1.dp, WhaleGold, RoundedCornerShape(8.dp))
                            .padding(9.dp)
                            .testTag("poolops_external_origin_warning"),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "⚠ EXTERNAL DEEP LINK — VERIFY HOST & TLS PIN",
                            color = WhaleGold,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Black,
                            fontSize = 11.sp
                        )
                        Text(
                            text = "This pairing URI arrived from an external app link. Confirm the target host URL and SHA-256 TLS fingerprint match your ML-PoolOps PC before pairing.",
                            color = TextPrimary,
                            fontSize = 11.sp,
                            lineHeight = 15.sp
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = !isExchangingCode) {
                                    externalOriginConfirmed = !externalOriginConfirmed
                                }
                        ) {
                            Checkbox(
                                checked = externalOriginConfirmed,
                                onCheckedChange = { if (!isExchangingCode) externalOriginConfirmed = it },
                                enabled = !isExchangingCode,
                                colors = CheckboxDefaults.colors(checkedColor = WhaleGold, uncheckedColor = TextMuted),
                                modifier = Modifier.testTag("poolops_external_origin_confirm_checkbox")
                            )
                            Text(
                                text = "I initiated this pairing from my own ML-PoolOps PC and verified the host & TLS pin",
                                color = TextPrimary,
                                fontSize = 11.sp,
                                lineHeight = 15.sp
                            )
                        }
                    }
                }

                when (mode) {
                    PoolOpsPairMode.QR_OR_URI -> {
                        Button(
                            onClick = {
                                runCatching {
                                    purgeTempQrCaptureFiles(context, pendingQrFilePath)
                                    val (file, uri) = PoolOpsLanDiscovery.createTempQrCaptureTarget(context)
                                    pendingQrFilePath = file.absolutePath
                                    isAwaitingQrCamera = true
                                    MainActivity.setAwaitingCameraCapture(true)
                                    qrCameraLauncher.launch(uri)
                                }.onFailure { err ->
                                    MainActivity.setAwaitingCameraCapture(false)
                                    isAwaitingQrCamera = false
                                    purgeTempQrCaptureFiles(context, pendingQrFilePath)
                                    pendingQrFilePath = null
                                    Toast.makeText(
                                        context,
                                        err.message ?: "Camera unavailable — use Wi-Fi 6-Digit Code or Paste URI.",
                                        Toast.LENGTH_LONG
                                    ).show()
                                }
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = NeonCyan,
                                contentColor = OnAccentPrimary
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 44.dp)
                                .testTag("poolops_scan_qr_btn")
                        ) {
                            Icon(Icons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "SCAN QR CODE FROM PC",
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Black,
                                fontSize = 12.sp
                            )
                        }
                        OutlinedTextField(
                            value = rawUri,
                            onValueChange = { rawUri = it },
                            label = { Text("Or paste mintlayeraio://pair-poolops?v=1&…") },
                            minLines = 2,
                            maxLines = 4,
                            visualTransformation = if (showPairingUriPlaintext) {
                                VisualTransformation.None
                            } else {
                                PasswordVisualTransformation()
                            },
                            trailingIcon = {
                                IconButton(
                                    onClick = { showPairingUriPlaintext = !showPairingUriPlaintext },
                                    modifier = Modifier.testTag("poolops_uri_visibility_toggle")
                                ) {
                                    Icon(
                                        imageVector = if (showPairingUriPlaintext) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                        contentDescription = if (showPairingUriPlaintext) "Hide pairing URI" else "Show pairing URI",
                                        tint = TextMuted
                                    )
                                }
                            },
                            keyboardOptions = KeyboardOptions(
                                autoCorrectEnabled = false,
                                keyboardType = KeyboardType.Password
                            ),
                            colors = poolOpsFieldColors(),
                            modifier = Modifier.fillMaxWidth().testTag("poolops_uri_input")
                        )
                        TextButton(
                            onClick = {
                                val clip = safeReadClipboardText(context)
                                if (!clip.isNullOrBlank()) {
                                    if (onColdDecommissionQrScanned != null && PoolOpsColdDecommissionUriParser.parse(clip).isSuccess) {
                                        Toast.makeText(
                                            context,
                                            "Cold-Decommission link detected — opening Cold Decommission signer…",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                        onColdDecommissionQrScanned(clip)
                                        onDismiss()
                                    } else {
                                        rawUri = clip
                                    }
                                } else {
                                    Toast.makeText(context, "Clipboard is empty", Toast.LENGTH_SHORT).show()
                                }
                            }
                        ) {
                            Icon(Icons.Default.ContentPaste, contentDescription = null, tint = NeonCyan, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Paste Pairing URI", color = NeonCyan, fontWeight = FontWeight.Bold)
                        }
                        parsedUriResult?.onSuccess { parsed ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(ObsidianBackground)
                                    .border(1.dp, MintlayerGreen.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                                    .padding(9.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text("✓ Valid PoolOps v1 HTTPS Pairing URI", color = MintlayerGreen, fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Bold, fontSize = 11.5.sp)
                                Text("Node: ${parsed.label} (${parsed.nodeId})", color = TextPrimary, fontSize = 12.sp)
                                Text("Host: ${parsed.baseUrl}", color = TextSecondary, fontFamily = RobotoMonoFontFamily, fontSize = 11.sp)
                                val pinSummary = if (parsed.certFingerprintSha256.isNotBlank()) {
                                    "TLS Pin: sha256:${parsed.certFingerprintSha256.take(16)}…${parsed.certFingerprintSha256.takeLast(8)}"
                                } else {
                                    "TLS: Tailscale / System CA HTTPS"
                                }
                                Text(pinSummary, color = NeonCyan, fontFamily = RobotoMonoFontFamily, fontSize = 10.5.sp)
                            }
                        }?.onFailure { err ->
                            Text(err.message ?: "Invalid pairing URI", color = FieryRed, fontSize = 12.sp)
                        }
                    }

                    PoolOpsPairMode.WIFI_CODE -> {
                        OutlinedButton(
                            onClick = { runLanScan() },
                            enabled = !isScanningLan,
                            border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.6f)),
                            modifier = Modifier.fillMaxWidth().testTag("poolops_wifi_scan_btn")
                        ) {
                            if (isScanningLan) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(15.dp),
                                    strokeWidth = 2.dp,
                                    color = NeonCyan
                                )
                                Spacer(Modifier.width(8.dp))
                                Text("Scanning Home Wi-Fi…", color = NeonCyan, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            } else {
                                Icon(Icons.Default.WifiFind, contentDescription = null, tint = NeonCyan, modifier = Modifier.size(17.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Auto-Find ML-PoolOps on Wi-Fi", color = NeonCyan, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                        }

                        if (discoveredNodes.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = "FOUND ON YOUR WI-FI (${discoveredNodes.size}) — TAP TO SELECT & VERIFY",
                                    color = MintlayerGreen,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp
                                )
                                discoveredNodes.forEach { node ->
                                    val selected = codeBaseUrl.trim() == node.baseUrl
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(ObsidianBackground)
                                            .border(
                                                1.dp,
                                                if (selected) MintlayerGreen else BorderSubtle,
                                                RoundedCornerShape(8.dp)
                                            )
                                            .clickable { codeBaseUrl = node.baseUrl }
                                            .padding(9.dp),
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Text(
                                            text = node.label,
                                            color = if (selected) MintlayerGreen else TextPrimary,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 12.5.sp
                                        )
                                        Text(
                                            text = node.baseUrl,
                                            color = TextSecondary,
                                            fontFamily = RobotoMonoFontFamily,
                                            fontSize = 11.sp
                                        )
                                    }
                                }
                            }
                        } else if (lanScanDone && !isScanningLan) {
                            Text(
                                text = "No PC replied to Wi-Fi broadcast yet. Make sure Mobile Companion is ON in ML-PoolOps (or enter your PC's HTTPS Wi-Fi / Tailscale URL below).",
                                color = TextMuted,
                                fontSize = 11.5.sp,
                                lineHeight = 16.sp
                            )
                        }

                        OutlinedTextField(
                            value = codeBaseUrl,
                            onValueChange = { codeBaseUrl = it },
                            label = { Text("PC HTTPS Address (https://192.168.x.y:3001 or *.ts.net)") },
                            singleLine = true,
                            colors = poolOpsFieldColors(),
                            modifier = Modifier.fillMaxWidth().testTag("poolops_code_url_input")
                        )
                        OutlinedTextField(
                            value = wifiCertFp,
                            onValueChange = { wifiCertFp = it },
                            label = { Text("TLS Cert SHA-256 Fingerprint (required for LAN IP)") },
                            placeholder = { Text("sha256:<64-hex> shown in ML-PoolOps", color = TextMuted) },
                            singleLine = true,
                            colors = poolOpsFieldColors(),
                            modifier = Modifier.fillMaxWidth().testTag("poolops_wifi_fp_input")
                        )
                        OutlinedTextField(
                            value = sixDigitCode,
                            onValueChange = { input ->
                                sixDigitCode = input.filter { it.isDigit() }.take(6)
                            },
                            label = { Text("6-Digit Code Shown on PC") },
                            placeholder = { Text("e.g. 482917", color = TextMuted) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(
                                autoCorrectEnabled = false,
                                keyboardType = KeyboardType.NumberPassword
                            ),
                            colors = poolOpsFieldColors(),
                            modifier = Modifier.fillMaxWidth().testTag("poolops_six_digit_input")
                        )
                    }

                    PoolOpsPairMode.MANUAL -> {
                        OutlinedTextField(
                            value = baseUrl,
                            onValueChange = { baseUrl = it },
                            label = { Text("HTTPS Base URL (https://poolops.tailnet.ts.net or https://192.168.x.y:3001)") },
                            singleLine = true,
                            colors = poolOpsFieldColors(),
                            modifier = Modifier.fillMaxWidth().testTag("poolops_url_input")
                        )
                        OutlinedTextField(
                            value = certFp,
                            onValueChange = { certFp = it },
                            label = { Text("TLS Cert SHA-256 Fingerprint (required for LAN IP)") },
                            placeholder = { Text("sha256:<64-hex> (optional for https://*.ts.net)", color = TextMuted) },
                            singleLine = true,
                            colors = poolOpsFieldColors(),
                            modifier = Modifier.fillMaxWidth().testTag("poolops_manual_fp_input")
                        )
                        OutlinedTextField(
                            value = token,
                            onValueChange = { token = it },
                            label = { Text("Read-Only Bearer Token (mlpo_live_… or mlpo_pair_…)") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(
                                autoCorrectEnabled = false,
                                keyboardType = KeyboardType.Password
                            ),
                            colors = poolOpsFieldColors(),
                            modifier = Modifier.fillMaxWidth().testTag("poolops_token_input")
                        )
                        OutlinedTextField(
                            value = nodeId,
                            onValueChange = { nodeId = it },
                            label = { Text("Node ID (e.g. home-staker-01)") },
                            singleLine = true,
                            colors = poolOpsFieldColors(),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = label,
                            onValueChange = { label = it },
                            label = { Text("Display Label") },
                            singleLine = true,
                            colors = poolOpsFieldColors(),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                if (pairingPolicyResult != null && pairingPolicyResult.isFailure) {
                    Text(
                        text = pairingPolicyResult.exceptionOrNull()?.message ?: "Invalid HTTPS pairing configuration.",
                        color = FieryRed,
                        fontSize = 12.sp,
                        softWrap = true
                    )
                }
            }
        },
        confirmButton = {
            val originApproved = !isExternalUntrustedOrigin || externalOriginConfirmed
            val canPair = !pairingBusy && originApproved && when (mode) {
                PoolOpsPairMode.QR_OR_URI -> parsedUriResult?.isSuccess == true && pairingPolicyResult?.isSuccess == true
                PoolOpsPairMode.WIFI_CODE -> sixDigitCode.length == 6 && pairingPolicyResult?.isSuccess == true
                PoolOpsPairMode.MANUAL -> pairingPolicyResult?.isSuccess == true && token.trim().isNotEmpty() && nodeId.trim().isNotEmpty()
            }
            Button(
                onClick = {
                    if (pairingBusy) return@Button
                    when (mode) {
                        PoolOpsPairMode.QR_OR_URI -> {
                            val p = parsedUriResult?.getOrNull() ?: return@Button
                            onConfirmPair(p.baseUrl, p.token, p.nodeId, p.label, p.certFingerprintSha256)
                        }
                        PoolOpsPairMode.WIFI_CODE -> {
                            isExchangingCode = true
                            onConfirmCodePair(codeBaseUrl, sixDigitCode, wifiCertFp) {
                                isExchangingCode = false
                            }
                        }
                        PoolOpsPairMode.MANUAL -> {
                            onConfirmPair(baseUrl, token, nodeId, label, certFp)
                        }
                    }
                },
                enabled = canPair,
                colors = ButtonDefaults.buttonColors(containerColor = MintlayerGreen, contentColor = OnAccentSecondary),
                modifier = Modifier.testTag("poolops_confirm_pair_btn")
            ) {
                Text(
                    text = if (pairingBusy) "Pairing…" else "Pair Node",
                    fontWeight = FontWeight.Bold
                )
            }
        },
        dismissButton = {
            TextButton(onClick = { if (!pairingBusy) onDismiss() }, enabled = !pairingBusy) {
                Text("Cancel", color = TextMuted)
            }
        }
    )
}

@Composable
private fun poolOpsFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = NeonCyan,
    unfocusedBorderColor = BorderSubtle,
    focusedTextColor = TextPrimary,
    unfocusedTextColor = TextPrimary,
    focusedContainerColor = ObsidianBackground,
    unfocusedContainerColor = ObsidianBackground
)

private fun statusAccentColor(status: PoolOpsNodeStatus): Color = when (status) {
    PoolOpsNodeStatus.HEALTHY -> MintlayerGreen
    PoolOpsNodeStatus.SYNCING -> NeonCyan
    PoolOpsNodeStatus.DEGRADED -> WhaleGold
    PoolOpsNodeStatus.STAKING_PAUSED -> FieryRed
    PoolOpsNodeStatus.OFFLINE -> TextMuted
}

private fun formatUptime(seconds: Long): String {
    val days = seconds / 86_400L
    val hours = (seconds % 86_400L) / 3_600L
    val mins = (seconds % 3_600L) / 60L
    return when {
        days > 0L -> "${days}d ${hours}h"
        hours > 0L -> "${hours}h ${mins}m"
        else -> "${mins}m"
    }
}

internal fun formatPoolOpsEventTimestamp(
    timestampMs: Long,
    nowMs: Long = System.currentTimeMillis(),
    timeZone: TimeZone = TimeZone.getDefault(),
    locale: Locale = Locale.getDefault()
): String {
    if (timestampMs <= 0L) return "Unknown time"
    val fmt = SimpleDateFormat("MMM d, yyyy • h:mm:ss a", locale).apply {
        this.timeZone = timeZone
    }
    val absolute = fmt.format(Date(timestampMs))
    val relative = formatTimeAgo(timestampMs, nowMs)
    return "$absolute ($relative)"
}

internal enum class PoolOpsEventFilter(val label: String) {
    ALL("ALL"),
    ALERTS("ALERTS"),
    BLOCKS("BLOCKS"),
    DELEGATIONS("DELEGATIONS")
}

internal fun matchesPoolOpsEventFilter(ev: PoolOpsSseEvent, filter: PoolOpsEventFilter): Boolean {
    val type = ev.eventType.trim().lowercase(Locale.US)
    val sev = ev.severity.trim().uppercase(Locale.US)
    return when (filter) {
        PoolOpsEventFilter.ALL -> true
        PoolOpsEventFilter.BLOCKS -> type == "block_produced"
        PoolOpsEventFilter.DELEGATIONS -> type in setOf(
            "delegation_surge",
            "pool_decommissioned",
            "pool_margin_changed",
            "pool_cost_changed"
        )
        PoolOpsEventFilter.ALERTS -> sev == "CRITICAL" || sev == "HIGH" ||
            (type != "block_produced" && type != "mempool_tx_seen")
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PoolOpsLiveEventsSection(
    events: List<PoolOpsSseEvent>,
    onClearEvents: () -> Unit,
    nowMs: Long = System.currentTimeMillis(),
    timeZone: TimeZone = TimeZone.getDefault(),
    locale: Locale = Locale.getDefault(),
    onInspectEntity: ((String) -> Unit)? = null
) {
    if (events.isEmpty()) return
    var selectedFilter by remember { mutableStateOf(PoolOpsEventFilter.ALL) }
    val filteredEvents = remember(events, selectedFilter) {
        events.filter { matchesPoolOpsEventFilter(it, selectedFilter) }
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("poolops_live_events_section"),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        HorizontalDivider(color = BorderSubtle.copy(alpha = 0.7f))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "LIVE POOLOPS EVENTS (${events.size})",
                color = WhaleGold,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 11.5.sp,
                modifier = Modifier.weight(1f).padding(end = 8.dp)
            )
            Row(
                modifier = Modifier
                    .defaultMinSize(minHeight = 32.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(ObsidianBackground)
                    .border(1.dp, BorderSubtle, RoundedCornerShape(6.dp))
                    .clickable(onClick = onClearEvents)
                    .padding(horizontal = 8.dp, vertical = 5.dp)
                    .testTag("poolops_clear_events_button"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.DeleteOutline,
                    contentDescription = "Clear PoolOps events",
                    tint = TextSecondary,
                    modifier = Modifier.size(13.dp)
                )
                Text(
                    text = "CLEAR",
                    color = TextSecondary,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.5.sp
                )
            }
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            PoolOpsEventFilter.entries.forEach { filter ->
                val count = if (filter == PoolOpsEventFilter.ALL) {
                    events.size
                } else {
                    events.count { matchesPoolOpsEventFilter(it, filter) }
                }
                val isSelected = selectedFilter == filter
                val chipAccent = when {
                    isSelected -> WhaleGold
                    count > 0 -> TextSecondary
                    else -> TextMuted
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(5.dp))
                        .background(if (isSelected) WhaleGold.copy(alpha = 0.18f) else ObsidianBackground)
                        .border(
                            1.dp,
                            if (isSelected) WhaleGold.copy(alpha = 0.75f) else BorderSubtle,
                            RoundedCornerShape(5.dp)
                        )
                        .clickable { selectedFilter = filter }
                        .padding(horizontal = 7.dp, vertical = 4.dp)
                        .testTag("poolops_events_filter_${filter.name}")
                ) {
                    Text(
                        text = "${filter.label} ($count)",
                        color = chipAccent,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = if (isSelected) FontWeight.Black else FontWeight.Bold,
                        fontSize = 10.sp
                    )
                }
            }
        }
        if (filteredEvents.isEmpty()) {
            Text(
                text = "No ${selectedFilter.label.lowercase(Locale.US)} events in recent buffer.",
                color = TextMuted,
                fontFamily = RobotoMonoFontFamily,
                fontSize = 10.5.sp,
                modifier = Modifier.testTag("poolops_events_filter_empty")
            )
        }
        filteredEvents.take(4).forEach { ev ->
            val evAccent = when (ev.severity.uppercase(Locale.US)) {
                "CRITICAL" -> FieryRed
                "HIGH" -> WhaleGold
                else -> NeonCyan
            }
            val inspectTarget = ev.txHash.trim()
                .ifBlank { ev.poolId.trim() }
                .ifBlank { ev.walletAddress.trim() }
            val canInspect = onInspectEntity != null && inspectTarget.isNotBlank()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(7.dp))
                    .background(ObsidianBackground)
                    .border(1.dp, evAccent.copy(alpha = 0.4f), RoundedCornerShape(7.dp))
                    .let { base ->
                        if (canInspect) base.clickable { onInspectEntity!!.invoke(inspectTarget) } else base
                    }
                    .padding(8.dp)
                    .testTag("poolops_event_card_${ev.eventId}"),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = "[${ev.severity.uppercase(Locale.US)}] ${ev.title}",
                    color = evAccent,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.5.sp,
                    softWrap = true
                )
                Text(
                    text = formatPoolOpsEventTimestamp(
                        timestampMs = ev.timestampMs,
                        nowMs = nowMs,
                        timeZone = timeZone,
                        locale = locale
                    ),
                    color = TextMuted,
                    fontFamily = RobotoMonoFontFamily,
                    fontSize = 10.sp,
                    softWrap = true,
                    modifier = Modifier.testTag("poolops_event_timestamp_${ev.eventId}")
                )
                if (ev.message.isNotBlank()) {
                    Text(
                        text = ev.message,
                        color = TextSecondary,
                        fontSize = 11.5.sp,
                        softWrap = true
                    )
                }
                if (canInspect) {
                    val preview = if (inspectTarget.length > 18) "${inspectTarget.take(14)}…" else inspectTarget
                    Text(
                        text = "Tap to inspect $preview →",
                        color = NeonCyan,
                        fontFamily = RobotoMonoFontFamily,
                        fontSize = 10.sp
                    )
                }
            }
        }
        if (filteredEvents.size > 4) {
            Text(
                text = "Showing 4 most recent of ${filteredEvents.size} events • Tap CLEAR to dismiss all",
                color = TextMuted,
                fontFamily = RobotoMonoFontFamily,
                fontSize = 10.sp,
                softWrap = true,
                modifier = Modifier.testTag("poolops_events_overflow_note")
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PoolOpsAddressBookSyncStrip(
    onSyncToAddressBook: () -> Unit,
    onExportJson: () -> Unit,
    onImportJson: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = "ADDRESS BOOK SYNC",
            color = TextSecondary,
            fontFamily = RobotoMonoFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 11.5.sp
        )
        Text(
            text = "Adds your operated pools, self-delegations, and harvest/cold wallets to your Address Book (unpinned by default).",
            color = TextMuted,
            fontSize = 11.5.sp,
            lineHeight = 15.5.sp,
            softWrap = true,
            modifier = Modifier.testTag("poolops_address_book_sync_hint")
        )
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            OutlinedButton(
                onClick = onSyncToAddressBook,
                border = BorderStroke(1.dp, MintlayerGreen.copy(alpha = 0.65f)),
                modifier = Modifier
                    .defaultMinSize(minHeight = 38.dp)
                    .testTag("poolops_pull_watchlist_btn")
            ) {
                Icon(Icons.Default.Sync, contentDescription = null, tint = MintlayerGreen, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(4.dp))
                Text(
                    text = "SYNC TO ADDRESS BOOK",
                    color = MintlayerGreen,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp
                )
            }
            OutlinedButton(
                onClick = onExportJson,
                border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.65f)),
                modifier = Modifier
                    .defaultMinSize(minHeight = 38.dp)
                    .testTag("poolops_copy_watchlist_btn")
            ) {
                Icon(Icons.Default.ContentCopy, contentDescription = null, tint = NeonCyan, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(4.dp))
                Text(
                    text = "EXPORT JSON",
                    color = NeonCyan,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp
                )
            }
            OutlinedButton(
                onClick = onImportJson,
                border = BorderStroke(1.dp, WhaleGold.copy(alpha = 0.65f)),
                modifier = Modifier
                    .defaultMinSize(minHeight = 38.dp)
                    .testTag("poolops_import_watchlist_btn")
            ) {
                Icon(Icons.Default.UploadFile, contentDescription = null, tint = WhaleGold, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(4.dp))
                Text(
                    text = "IMPORT JSON",
                    color = WhaleGold,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp
                )
            }
        }
    }
}

package com.example.ui.components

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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.LockClock
import androidx.compose.material.icons.filled.Outbox
import androidx.compose.material.icons.filled.Savings
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.example.ui.dialogs.ExplorerEntityDetailSheet
import com.example.ui.dialogs.StakingActionBottomSheet
import com.example.ui.dialogs.TransactionDetailBottomSheet
import com.example.ui.viewmodel.MintlayerSurveillanceViewModel
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.StakingPoolLeaderboardEntry
import com.example.data.model.formatBech32mIdentifier
import com.example.ui.theme.AppThemeCardShape
import com.example.ui.theme.AppThemeFlushCardShape
import com.example.ui.theme.AppThemeSubCardCornerRadius
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.FieryRed
import com.example.ui.theme.MintlayerGreen
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.OnAccentSecondary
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
import com.example.wallet.NonCustodialVaultProfile
import com.example.wallet.NonCustodialWalletSnapshot
import com.example.wallet.WalletDelegationPosition
import java.math.BigInteger
import java.util.Locale

private val RESIDUAL_THRESHOLD_OPTIONS_ML = listOf(1.0, 5.0, 10.0, 50.0)

/**
 * Determines whether a delegation position should be hidden under the "ACTIVE" view:
 * - Manually hidden by the user (`delegationId` in [hiddenDelegationIdsLower]).
 * - Fully withdrawn legacy delegation (`balanceAtoms == 0` with `nextNonce > 0` or decommissioned).
 *   A brand-new delegation (`balanceAtoms == 0 && nextNonce == 0 && !isDecommissioned`) stays
 *   visible so the user can immediately tap Stake / Top-Up.
 * - Residual dust balance strictly below [residualThresholdMl] (e.g., pools the user is no longer
 *   actively staking with that retain a small leftover ML balance).
 */
fun isResidualOrHiddenDelegation(
    dlg: WalletDelegationPosition,
    isDecommissioned: Boolean,
    residualThresholdMl: Double,
    hiddenDelegationIdsLower: Set<String>
): Boolean {
    val idLower = dlg.delegationId.trim().lowercase(Locale.US)
    if (idLower in hiddenDelegationIdsLower) return true
    val isFreshZeroDelegation = dlg.balanceAtoms == BigInteger.ZERO && dlg.nextNonce == 0L && !isDecommissioned
    if (isFreshZeroDelegation) return false
    if (dlg.balanceAtoms == BigInteger.ZERO) return true
    return dlg.balanceMl < residualThresholdMl
}

/**
 * Phase 3 Active Staking Positions Dashboard (`mdelg1` delegations, estimated reward accrual,
 * Stake/Top-Up & Unbond/Withdraw actions, residual-pool filtering, and live LockThenTransfer
 * maturity-lock countdown badges).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ActiveStakingPositionsCard(
    profile: NonCustodialVaultProfile?,
    snapshot: NonCustodialWalletSnapshot?,
    pools: List<StakingPoolLeaderboardEntry>,
    spotPriceUsd: Double,
    onStakeTopUp: (WalletDelegationPosition, StakingPoolLeaderboardEntry?) -> Unit,
    onWithdrawDelegation: (WalletDelegationPosition, StakingPoolLeaderboardEntry?) -> Unit,
    hideBalances: Boolean = false,
    hideResidualPositions: Boolean = false,
    residualThresholdMl: Double = 1.0,
    hiddenDelegationIds: Set<String> = emptySet(),
    onToggleHideResidual: ((Boolean) -> Unit)? = null,
    onSelectResidualThreshold: ((Double) -> Unit)? = null,
    onToggleHideDelegation: ((String) -> Unit)? = null,
    isSyncingPools: Boolean = false,
    onInspectUnbondingTx: ((String) -> Unit)? = null,
    currentChainHeight: Long = 0L,
    observedBlockTimeSec: Double = 120.0,
    modifier: Modifier = Modifier
) {
    val spacing = currentCardSpacing()
    val bech32mMode = LocalBech32mDisplayMode.current
    val poolById = remember(pools) { pools.associateBy { it.poolId.lowercase() } }
    val poolNamesById = remember(pools) {
        pools.associate { it.poolId.trim().lowercase(Locale.US) to it.poolName }
    }

    Surface(
        color = SurfaceDark,
        shape = AppThemeCardShape,
        border = BorderStroke(1.dp, MintlayerGreen.copy(alpha = 0.48f)),
        modifier = modifier
            .fillMaxWidth()
            .appThemeTactileSurface(shape = AppThemeCardShape, accentColor = MintlayerGreen)
            .testTag("active_staking_positions_card")
    ) {
        Column(
            modifier = Modifier.padding(spacing.cardInternalPadding),
            verticalArrangement = Arrangement.spacedBy(spacing.sectionSpacing)
        ) {
            Tactile3dSectionHeader(
                title = "MY STAKING POSITIONS",
                subtitle = "Create delegations, add stake & track rewards",
                iconKind = Mintlayer3dIconKind.STAKING_DELEGATIONS,
                accentColor = MintlayerGreen
            )

            if (profile == null) {
                Recessed3dWell(
                    containerColor = SurfaceRecessed,
                    accentColor = MintlayerGreen,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Create or import a wallet in the Wallet tab to delegate ML, add stake, or withdraw rewards from any pool below.",
                        color = TextSecondary,
                        fontSize = 13.sp,
                        lineHeight = 18.sp
                    )
                }
            } else {
                val delegations = snapshot?.delegations.orEmpty()
                val rawUnbondingLocks = remember(snapshot?.unbondingLocks) {
                    snapshot?.unbondingLocks.orEmpty()
                        .filter { it.lockType != com.example.data.remote.MintlayerLockType.POOL_STAKER_LOCK }
                }
                val unbondingLocks = remember(rawUnbondingLocks, currentChainHeight) {
                    if (currentChainHeight > 0L) {
                        rawUnbondingLocks.map { it.withLiveChainHeight(currentChainHeight) }
                    } else {
                        rawUnbondingLocks
                    }
                }
                val safeBlockSec = if (observedBlockTimeSec.isFinite() && observedBlockTimeSec in 30.0..600.0) {
                    observedBlockTimeSec
                } else {
                    120.0
                }
                val inlineAnchorKey = remember(unbondingLocks) {
                    unbondingLocks.joinToString("|") {
                        "${it.sourceTxId}:${it.outputIndex}:${it.lockType.name}:${it.lockValue}:${it.remainingBlocksEstimate}:${it.fundingBlockTimestampSec}:${it.isPendingMempool}"
                    }
                }
                var inlineTickerEnabled by remember { mutableStateOf(unbondingLocks.any { !it.isMatured() }) }
                val inlineLiveNowMs = rememberLiveTickerNowMs(intervalMs = 30_000L, enabled = inlineTickerEnabled)
                val hasActiveInlineUnbonding = unbondingLocks.any { !it.isMatured(inlineLiveNowMs) }
                if (inlineTickerEnabled != hasActiveInlineUnbonding) {
                    SideEffect { inlineTickerEnabled = hasActiveInlineUnbonding }
                }
                val inlineAnchorMs = remember(inlineAnchorKey) { inlineLiveNowMs }
                val inlineElapsedSinceAnchorSec = ((inlineLiveNowMs - inlineAnchorMs) / 1000L).coerceAtLeast(0L)
                val totalStakedMl = snapshot?.stakedMl ?: 0.0
                val totalUnbondingMl = snapshot?.unbondingLockedMl ?: 0.0
                val estAnnualRewardsMl = remember(delegations, poolById) {
                    delegations.sumOf { dlg ->
                        val p = poolById[dlg.poolId.lowercase()]
                        val apy = if (p?.isDecommissioned == true) 0.0 else (p?.effectiveApyPercent ?: 0.0)
                        dlg.balanceMl * (apy / 100.0)
                    }
                }

                // Recessed 3D KPI Summary Strip
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(AppThemeSubCardCornerRadius))
                        .appTheme3dSunkenWell(
                            containerColor = SurfaceRecessed,
                            accentColor = MintlayerGreen,
                            cornerRadius = AppThemeSubCardCornerRadius
                        )
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("TOTAL STAKED", color = TextMuted, fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                        TabularKpiText(
                            text = if (hideBalances) "•••• ML" else "${String.format(Locale.US, "%,.2f", totalStakedMl)} ML",
                            color = MintlayerGreen,
                            fontSize = 16.sp,
                            modifier = Modifier.testTag("staking_dashboard_total_staked")
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("EST. ANNUAL REWARDS", color = TextMuted, fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                        TabularKpiText(
                            text = if (hideBalances) "+•••• ML/yr" else "+${String.format(Locale.US, "%,.1f", estAnnualRewardsMl)} ML/yr",
                            color = NeonCyan,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.5.sp
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("UNBONDING LOCKED", color = TextMuted, fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                        TabularKpiText(
                            text = if (hideBalances) "•••• ML" else "${String.format(Locale.US, "%,.2f", totalUnbondingMl)} ML",
                            color = if (totalUnbondingMl > 0.0) WhaleGold else TextSecondary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.5.sp
                        )
                    }
                }

                // Active mdelg1 Positions
                if (delegations.isEmpty()) {
                    Text(
                        text = "No active delegations yet. Tap Create Delegation on any active staking pool below to start earning rewards.",
                        color = TextSecondary,
                        fontSize = 13.sp
                    )
                } else {
                    val hiddenIdsLower = remember(hiddenDelegationIds) {
                        hiddenDelegationIds.map { it.trim().lowercase(Locale.US) }.toSet()
                    }
                    val (filteredOutDelegations, activeDelegations) = remember(
                        delegations,
                        poolById,
                        residualThresholdMl,
                        hiddenIdsLower
                    ) {
                        delegations.partition { dlg ->
                            val isDecomm = poolById[dlg.poolId.lowercase()]?.isDecommissioned == true
                            isResidualOrHiddenDelegation(
                                dlg = dlg,
                                isDecommissioned = isDecomm,
                                residualThresholdMl = residualThresholdMl,
                                hiddenDelegationIdsLower = hiddenIdsLower
                            )
                        }
                    }
                    val visibleDelegations = if (hideResidualPositions) activeDelegations else delegations

                    // Inline Active vs. All Filter Bar + Residual Dust Cutoff Chips
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier.padding(top = 5.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.FilterList,
                                    contentDescription = null,
                                    tint = TextMuted,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = "POSITIONS",
                                    color = TextMuted,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(
                                        if (hideResidualPositions) MintlayerGreen.copy(alpha = 0.2f)
                                        else ObsidianBackground
                                    )
                                    .border(
                                        1.dp,
                                        if (hideResidualPositions) MintlayerGreen else BorderSubtle,
                                        RoundedCornerShape(7.dp)
                                    )
                                    .clickable { onToggleHideResidual?.invoke(true) }
                                    .padding(horizontal = 9.dp, vertical = 5.dp)
                                    .testTag("staking_positions_filter_active")
                            ) {
                                Text(
                                    text = "ACTIVE (${activeDelegations.size})",
                                    color = if (hideResidualPositions) MintlayerGreen else TextSecondary,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(
                                        if (!hideResidualPositions) NeonCyan.copy(alpha = 0.18f)
                                        else ObsidianBackground
                                    )
                                    .border(
                                        1.dp,
                                        if (!hideResidualPositions) NeonCyan else BorderSubtle,
                                        RoundedCornerShape(7.dp)
                                    )
                                    .clickable { onToggleHideResidual?.invoke(false) }
                                    .padding(horizontal = 9.dp, vertical = 5.dp)
                                    .testTag("staking_positions_filter_all")
                            ) {
                                Text(
                                    text = "ALL (${delegations.size})",
                                    color = if (!hideResidualPositions) NeonCyan else TextSecondary,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp
                                )
                            }
                        }

                        if (hideResidualPositions && onSelectResidualThreshold != null) {
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "Hide residual:",
                                    color = TextMuted,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontSize = 11.sp,
                                    modifier = Modifier.padding(top = 4.dp)
                                )
                                RESIDUAL_THRESHOLD_OPTIONS_ML.forEach { cutoffMl ->
                                    val selected = kotlin.math.abs(residualThresholdMl - cutoffMl) < 0.001
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(
                                                if (selected) WhaleGold.copy(alpha = 0.2f)
                                                else ObsidianBackground
                                            )
                                            .border(
                                                1.dp,
                                                if (selected) WhaleGold else BorderSubtle,
                                                RoundedCornerShape(6.dp)
                                            )
                                            .clickable { onSelectResidualThreshold(cutoffMl) }
                                            .padding(horizontal = 8.dp, vertical = 4.dp)
                                            .testTag("staking_residual_chip_${cutoffMl.toInt()}")
                                    ) {
                                        Text(
                                            text = "< ${cutoffMl.toInt()} ML",
                                            color = if (selected) WhaleGold else TextSecondary,
                                            fontFamily = RobotoMonoFontFamily,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            fontSize = 11.sp
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (hideResidualPositions && filteredOutDelegations.isNotEmpty()) {
                        val hiddenResidualMl = filteredOutDelegations.sumOf { it.balanceMl }
                        val countLabel = if (filteredOutDelegations.size == 1) "position" else "positions"
                        val mlPart = if (!hideBalances && hiddenResidualMl > 0.0) {
                            " (${String.format(Locale.US, "%,.2f", hiddenResidualMl)} ML)"
                        } else {
                            ""
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(ObsidianBackground)
                                .border(1.dp, BorderSubtle, RoundedCornerShape(8.dp))
                                .clickable { onToggleHideResidual?.invoke(false) }
                                .padding(horizontal = 10.dp, vertical = 7.dp)
                                .testTag("staking_positions_hidden_summary")
                        ) {
                            Text(
                                text = "Hiding ${filteredOutDelegations.size} residual/inactive $countLabel$mlPart • Tap ALL (${delegations.size}) to view",
                                color = TextSecondary,
                                fontFamily = RobotoMonoFontFamily,
                                fontSize = 11.sp
                            )
                        }
                    }

                    if (visibleDelegations.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(SurfaceElevated)
                                .border(1.dp, BorderSubtle, RoundedCornerShape(8.dp))
                                .padding(10.dp)
                        ) {
                            Text(
                                text = "All ${delegations.size} delegation(s) are currently filtered as residual or hidden. Tap ALL (${delegations.size}) above to inspect or withdraw residual ML.",
                                color = TextSecondary,
                                fontSize = 12.5.sp
                            )
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            visibleDelegations.forEach { dlg ->
                                val pool = poolById[dlg.poolId.lowercase()]
                                val isDecomm = pool?.isDecommissioned == true
                                val isPoolStatusUnknown = pool == null
                                val canTopUp = pool != null && !isDecomm
                                val isManuallyHidden = dlg.delegationId.trim().lowercase(Locale.US) in hiddenIdsLower
                                val isResidual = isResidualOrHiddenDelegation(
                                    dlg = dlg,
                                    isDecommissioned = isDecomm,
                                    residualThresholdMl = residualThresholdMl,
                                    hiddenDelegationIdsLower = hiddenIdsLower
                                )
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(SurfaceElevated)
                                        .border(
                                            1.dp,
                                            when {
                                                isDecomm -> FieryRed
                                                isPoolStatusUnknown -> WhaleGold.copy(alpha = 0.65f)
                                                else -> BorderSubtle
                                            },
                                            RoundedCornerShape(10.dp)
                                        )
                                        .padding(10.dp)
                                        .testTag("active_delegation_row_${dlg.delegationId}"),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            FlowRow(
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                verticalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                if (canTopUp && !isResidual) {
                                                    ProtocolStatusPill(kind = ProtocolStatusPillKind.STAKED)
                                                } else if (isPoolStatusUnknown && !isResidual) {
                                                    Box(
                                                        modifier = Modifier
                                                            .clip(RoundedCornerShape(5.dp))
                                                            .background(WhaleGold.copy(alpha = 0.16f))
                                                            .border(1.dp, WhaleGold.copy(alpha = 0.55f), RoundedCornerShape(5.dp))
                                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                                    ) {
                                                        Text(
                                                            text = "UNVERIFIED",
                                                            color = WhaleGold,
                                                            fontFamily = RobotoMonoFontFamily,
                                                            fontWeight = FontWeight.Bold,
                                                            fontSize = 10.sp
                                                        )
                                                    }
                                                }
                                                if (isManuallyHidden) {
                                                    Box(
                                                        modifier = Modifier
                                                            .clip(RoundedCornerShape(5.dp))
                                                            .background(TextMuted.copy(alpha = 0.22f))
                                                            .border(1.dp, TextMuted.copy(alpha = 0.6f), RoundedCornerShape(5.dp))
                                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                                    ) {
                                                        Text(
                                                            text = "HIDDEN",
                                                            color = TextSecondary,
                                                            fontFamily = RobotoMonoFontFamily,
                                                            fontWeight = FontWeight.Bold,
                                                            fontSize = 10.sp
                                                        )
                                                    }
                                                } else if (isResidual) {
                                                    Box(
                                                        modifier = Modifier
                                                            .clip(RoundedCornerShape(5.dp))
                                                            .background(WhaleGold.copy(alpha = 0.16f))
                                                            .border(1.dp, WhaleGold.copy(alpha = 0.55f), RoundedCornerShape(5.dp))
                                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                                    ) {
                                                        Text(
                                                            text = "RESIDUAL",
                                                            color = WhaleGold,
                                                            fontFamily = RobotoMonoFontFamily,
                                                            fontWeight = FontWeight.Bold,
                                                            fontSize = 10.sp
                                                        )
                                                    }
                                                }
                                                Text(
                                                    text = pool?.poolName ?: formatBech32mIdentifier(dlg.poolId, bech32mMode),
                                                    color = TextPrimary,
                                                    fontWeight = FontWeight.ExtraBold,
                                                    fontSize = 14.sp
                                                )
                                            }
                                            Text(
                                                text = formatBech32mIdentifier(dlg.delegationId, bech32mMode),
                                                color = NeonCyan,
                                                fontFamily = RobotoMonoFontFamily,
                                                fontSize = 12.sp
                                            )
                                            if (pool != null && !isDecomm && dlg.balanceMl > 0.0 && pool.effectiveApyPercent > 0.0) {
                                                val annualMl = dlg.balanceMl * (pool.effectiveApyPercent / 100.0)
                                                val dailyMl = annualMl / 365.0
                                                val monthlyMl = annualMl / 12.0
                                                Text(
                                                    text = if (hideBalances) "Est. Rewards: +•••• ML/d • +•••• ML/mo" else "Est. Rewards: +${String.format(Locale.US, "%,.2f", dailyMl)} ML/d • +${String.format(Locale.US, "%,.1f", monthlyMl)} ML/mo",
                                                    color = MintlayerGreen.copy(alpha = 0.9f),
                                                    fontFamily = RobotoMonoFontFamily,
                                                    fontSize = 11.sp,
                                                    modifier = Modifier.testTag("delegation_est_rewards_${dlg.delegationId}")
                                                )
                                            }
                                        }
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Column(horizontalAlignment = Alignment.End) {
                                                Text(
                                                    text = if (hideBalances) "•••• ML" else "${String.format(Locale.US, "%,.4f", dlg.balanceMl)} ML",
                                                    color = if (isDecomm) FieryRed else MintlayerGreen,
                                                    fontFamily = RobotoMonoFontFamily,
                                                    fontWeight = FontWeight.Black,
                                                    fontSize = 15.sp
                                                )
                                                if (pool != null) {
                                                    Text(
                                                        text = if (isDecomm) "0.00% • DECOMMISSIONED" else "${String.format(Locale.US, "%.2f%%", pool.effectiveApyPercent)} APY • ${String.format(Locale.US, "%.1f%%", pool.marginPercent)} fee",
                                                        color = if (isDecomm) FieryRed else TextSecondary,
                                                        fontFamily = RobotoMonoFontFamily,
                                                        fontSize = 11.sp
                                                    )
                                                } else if (isSyncingPools) {
                                                    Text(
                                                        text = "Syncing pool status…",
                                                        color = WhaleGold,
                                                        fontFamily = RobotoMonoFontFamily,
                                                        fontSize = 11.sp
                                                    )
                                                } else {
                                                    Text(
                                                        text = "Pool status unverified",
                                                        color = WhaleGold,
                                                        fontFamily = RobotoMonoFontFamily,
                                                        fontSize = 11.sp
                                                    )
                                                }
                                            }
                                            if (onToggleHideDelegation != null) {
                                                IconButton(
                                                    onClick = { onToggleHideDelegation(dlg.delegationId) },
                                                    modifier = Modifier
                                                        .size(34.dp)
                                                        .testTag("toggle_hide_dlg_btn_${dlg.delegationId}")
                                                ) {
                                                    Icon(
                                                        imageVector = if (isManuallyHidden) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                                                        contentDescription = if (isManuallyHidden) "Unhide staking position" else "Hide staking position",
                                                        tint = if (isManuallyHidden) NeonCyan else TextMuted,
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    if (isDecomm) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                            Icon(Icons.Default.WarningAmber, contentDescription = null, tint = FieryRed, modifier = Modifier.size(15.dp))
                                            Text(
                                                text = "Pool decommissioned — withdraw & redelegate to resume rewards.",
                                                color = FieryRed,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    } else if (isPoolStatusUnknown) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                                            modifier = Modifier.testTag("delegation_unverified_pool_banner_${dlg.delegationId}")
                                        ) {
                                            Icon(Icons.Default.WarningAmber, contentDescription = null, tint = WhaleGold, modifier = Modifier.size(15.dp))
                                            Text(
                                                text = if (isSyncingPools) {
                                                    "Verifying live pool status — top-up locked until confirmed active."
                                                } else {
                                                    "Pool status unverified — top-up locked until pool is confirmed active."
                                                },
                                                color = WhaleGold,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }

                                    // Inline active unbonding countdown strip when this delegation has active unbonding UTXOs
                                    // Never attribute POOL_DECOMMISSION pledge locks to a delegation card.
                                    val matchingUnbondingLocks = unbondingLocks
                                        .filter { lk ->
                                            !lk.isMatured(inlineLiveNowMs) &&
                                                lk.originKind != com.example.wallet.UnbondingLockOriginKind.POOL_DECOMMISSION && (
                                                lk.originDelegationId.equals(dlg.delegationId, ignoreCase = true) ||
                                                    (lk.originKind == com.example.wallet.UnbondingLockOriginKind.DELEGATION_UNBOND &&
                                                        lk.originDelegationId.isBlank() &&
                                                        lk.originPoolId.equals(dlg.poolId, ignoreCase = true))
                                                )
                                        }
                                        .sortedWith(
                                            compareBy<com.example.wallet.WalletUnbondingLockPosition> { it.isPendingMempool }
                                                .thenBy {
                                                    it.remainingSecondsEstimate(
                                                        nowMs = inlineLiveNowMs,
                                                        blockTimeSec = safeBlockSec,
                                                        elapsedSinceAnchorSec = inlineElapsedSinceAnchorSec
                                                    ) ?: Long.MAX_VALUE
                                                }
                                                .thenByDescending { it.amountAtoms }
                                        )
                                    if (matchingUnbondingLocks.isNotEmpty()) {
                                        val nextUnlock = matchingUnbondingLocks.first()
                                        val totalMatchingMl = matchingUnbondingLocks.sumOf { it.amountMl }
                                        val remSec = nextUnlock.remainingSecondsEstimate(
                                            nowMs = inlineLiveNowMs,
                                            blockTimeSec = safeBlockSec,
                                            elapsedSinceAnchorSec = inlineElapsedSinceAnchorSec
                                        )
                                        val etaText = nextUnlock.formattedEtaShort(
                                            nowMs = inlineLiveNowMs,
                                            blockTimeSec = safeBlockSec,
                                            elapsedSinceAnchorSec = inlineElapsedSinceAnchorSec
                                        )
                                        val blocksSuffix = nextUnlock.remainingBlocksEstimate
                                            ?.takeIf { it > 0L }
                                            ?.let { " (${String.format(Locale.US, "%,d", it)} blks)" }
                                            .orEmpty()
                                        val multiSuffix = if (matchingUnbondingLocks.size > 1) {
                                            " • next of ${matchingUnbondingLocks.size}"
                                        } else ""
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(WhaleGold.copy(alpha = 0.14f))
                                                .border(1.dp, WhaleGold.copy(alpha = 0.5f), RoundedCornerShape(6.dp))
                                                .padding(horizontal = 8.dp, vertical = 5.dp)
                                                .testTag("delegation_inline_unbonding_countdown_${dlg.delegationId}")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.LockClock,
                                                contentDescription = null,
                                                tint = WhaleGold,
                                                modifier = Modifier.size(14.dp)
                                            )
                                            Text(
                                                text = buildString {
                                                    append("Unstaking ")
                                                    append(
                                                        if (hideBalances) "•••• ML"
                                                        else "${String.format(Locale.US, "%,.2f", totalMatchingMl)} ML"
                                                    )
                                                    if (nextUnlock.isPendingMempool) {
                                                        append(" • Mempool ($etaText)")
                                                    } else if (remSec != null && remSec > 0L) {
                                                        append(" • $etaText left$blocksSuffix")
                                                    } else {
                                                        append(" • $etaText")
                                                    }
                                                    append(multiSuffix)
                                                },
                                                color = WhaleGold,
                                                fontFamily = RobotoMonoFontFamily,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 11.sp,
                                                softWrap = true
                                            )
                                        }
                                    }

                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                        if (canTopUp) {
                                            Button(
                                                onClick = { onStakeTopUp(dlg, pool) },
                                                colors = ButtonDefaults.buttonColors(containerColor = MintlayerGreen, contentColor = OnAccentSecondary),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .defaultMinSize(minHeight = 46.dp)
                                                    .testTag("stake_topup_btn_${dlg.delegationId}")
                                            ) {
                                                Icon(Icons.Default.AddCircleOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(5.dp))
                                                Text("STAKE / TOP-UP", fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Black, fontSize = 12.sp)
                                            }
                                        }
                                        OutlinedButton(
                                            enabled = dlg.balanceMl > 0.0,
                                            onClick = { onWithdrawDelegation(dlg, pool) },
                                            border = BorderStroke(1.dp, if (isDecomm) FieryRed else WhaleGold),
                                            modifier = Modifier
                                                .weight(1f)
                                                .defaultMinSize(minHeight = 46.dp)
                                                .testTag("withdraw_dlg_btn_${dlg.delegationId}")
                                        ) {
                                            Icon(Icons.Default.Outbox, contentDescription = null, tint = if (isDecomm) FieryRed else WhaleGold, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(5.dp))
                                            Text(
                                                text = "UNBOND / WITHDRAW",
                                                color = if (isDecomm) FieryRed else WhaleGold,
                                                fontFamily = RobotoMonoFontFamily,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 12.sp
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Live Maturity-Lock Unbonding UTXO Countdown Cards (Pools & Delegations)
                if (unbondingLocks.isNotEmpty()) {
                    HorizontalDivider(color = BorderSubtle, thickness = 1.dp)
                    UnbondingLocksCountdownSection(
                        unbondingLocks = unbondingLocks,
                        poolNamesById = poolNamesById,
                        spotPriceUsd = spotPriceUsd,
                        hideBalances = hideBalances,
                        onInspectTxId = onInspectUnbondingTx,
                        currentChainHeight = currentChainHeight,
                        observedBlockTimeSec = safeBlockSec
                    )
                }
            }
        }
    }
}

/**
 * Stateful host wrapping [ActiveStakingPositionsCard], [StakingActionBottomSheet], and
 * [TransactionDetailBottomSheet] so both the Wallets Hub Staking tab and Intel Hub Staking tab
 * share identical end-to-end `mdelg1` delegation management.
 */
@Composable
fun ActiveStakingPositionsHost(
    viewModel: MintlayerSurveillanceViewModel,
    pools: List<StakingPoolLeaderboardEntry>,
    modifier: Modifier = Modifier
) {
    val profile by viewModel.nonCustodialVaultProfile.collectAsState()
    val snapshot by viewModel.nonCustodialSnapshot.collectAsState()
    val btcSnapshot by viewModel.bitcoinSnapshot.collectAsState()
    val market by viewModel.marketOverview.collectAsState()
    val observedBlockTimeSec by viewModel.poolOpsObservedBlockTimeSec.collectAsState()
    val activeSheetRequest by viewModel.activeStakingSheetRequest.collectAsState()
    val inspectedTx by viewModel.inspectedTxDetail.collectAsState()
    val hideBalances by viewModel.hideBalances.collectAsState()
    val hideResidualPositions by viewModel.hideResidualStakingPositions.collectAsState()
    val residualThresholdMl by viewModel.residualStakingThresholdMl.collectAsState()
    val hiddenDelegationIds by viewModel.hiddenDelegationIds.collectAsState()
    val isSyncingPools by viewModel.isSyncingStakingPools.collectAsState()

    val localRbfDetailOpen = !LocalGlobalModalsMounted.current &&
        inspectedTx?.let { it.isBitcoinTx && it.isPendingMempool && it.btcRbfMeta?.canRbfBump == true } == true
    DisposableEffect(localRbfDetailOpen) {
        if (localRbfDetailOpen) viewModel.beginLocalSendSheet()
        onDispose {
            if (localRbfDetailOpen) viewModel.endLocalSendSheet()
        }
    }

    ActiveStakingPositionsCard(
        profile = profile,
        snapshot = snapshot,
        pools = pools,
        spotPriceUsd = market.price,
        hideBalances = hideBalances,
        hideResidualPositions = hideResidualPositions,
        residualThresholdMl = residualThresholdMl,
        hiddenDelegationIds = hiddenDelegationIds,
        isSyncingPools = isSyncingPools,
        onToggleHideResidual = { enabled -> viewModel.setHideResidualStakingPositions(enabled) },
        onSelectResidualThreshold = { cutoffMl -> viewModel.setResidualStakingThresholdMl(cutoffMl) },
        onToggleHideDelegation = { dlgId -> viewModel.toggleHiddenDelegationId(dlgId) },
        onStakeTopUp = { delegation, pool ->
            viewModel.openDelegateStakeSheet(delegation, pool)
        },
        onWithdrawDelegation = { delegation, pool ->
            viewModel.openWithdrawDelegationSheet(delegation, pool)
        },
        onInspectUnbondingTx = { txId ->
            viewModel.lookupExplorerEntity(txId)
        },
        currentChainHeight = market.latestBlockHeight,
        observedBlockTimeSec = observedBlockTimeSec,
        modifier = modifier
    )

    if (!LocalGlobalModalsMounted.current) {
        val currentRequest = activeSheetRequest
        val currentSnapshot = snapshot
        if (currentRequest != null && currentSnapshot != null) {
            StakingActionBottomSheet(
                request = currentRequest,
                snapshot = currentSnapshot,
                spotPriceUsd = market.price,
                hideBalances = hideBalances,
                onDismiss = { viewModel.dismissStakingSheet() },
                onPrepareCreateDelegation = { poolId, poolName, ownerAddress, cb ->
                    viewModel.prepareCreateDelegation(poolId, poolName, ownerAddress, cb)
                },
                onPrepareDelegateStaking = { delegationId, poolId, poolName, amountAtoms, cb ->
                    viewModel.prepareDelegateStaking(delegationId, poolId, poolName, amountAtoms, cb)
                },
                onPrepareWithdrawDelegation = { delegation, poolName, amountAtoms, recipientAddress, cb ->
                    viewModel.prepareWithdrawFromDelegation(delegation, poolName, amountAtoms, recipientAddress, cb)
                },
                onSignAndBroadcast = { plan, cb ->
                    viewModel.signAndBroadcastStakingPlan(plan, cb)
                },
                onInspectBroadcastTx = { tx ->
                    viewModel.dismissStakingSheet()
                    viewModel.inspectTransactionDetail(tx)
                },
                requiresHardwareCryptoObject = viewModel.requiresVaultCryptoObjectUnlock(profile?.accountId),
                onPrepareDecryptCipher = { viewModel.prepareVaultDecryptCipher(profile?.accountId) },
                onSignAndBroadcastWithCipher = { plan, unlockedCipher, cb ->
                    viewModel.signAndBroadcastStakingPlan(
                        plan = plan,
                        onResult = cb,
                        unlockedCipher = unlockedCipher
                    )
                }
            )
        }

        inspectedTx?.let { detail ->
            TransactionDetailBottomSheet(
                tx = detail,
                spotPriceUsd = market.price,
                hideBalances = hideBalances,
                onDismiss = { viewModel.dismissInspectedTransactionDetail() },
                onInspectAddress = { addr ->
                    viewModel.dismissInspectedTransactionDetail()
                    viewModel.openWalletInLiveTracker(addr)
                },
                btcRecommendedFees = btcSnapshot?.recommendedFees,
                requiresHardwareCryptoObject = viewModel.requiresVaultCryptoObjectUnlock(profile?.accountId),
                onPrepareDecryptCipher = { viewModel.prepareVaultDecryptCipher(profile?.accountId) },
                onPrepareRbfBump = { origTx, newRate, allowOverride, cb ->
                    viewModel.prepareBitcoinRbfBump(origTx, newRate, allowOverride, cb)
                },
                onSignAndBroadcastRbfBump = { plan, unlockedCipher, cb ->
                    viewModel.signAndBroadcastBitcoinRbfBump(
                        plan = plan,
                        unlockedCipher = unlockedCipher,
                        onOutcome = cb
                    )
                },
                onInspectReplacementTx = { replacement ->
                    viewModel.inspectTransactionDetail(replacement)
                }
            )
        }
    }
}

/**
 * Root-mounted host for `StakingActionBottomSheet`, `ExplorerEntityDetailSheet`, and
 * `TransactionDetailBottomSheet` so they never get disposed when scrolled down inside a
 * `LazyColumn` or stranded when invoked from another hub tab (P1-19).
 */
@Composable
fun StakingAndTxGlobalDialogsHost(
    viewModel: MintlayerSurveillanceViewModel
) {
    val profile by viewModel.nonCustodialVaultProfile.collectAsState()
    val snapshot by viewModel.nonCustodialSnapshot.collectAsState()
    val btcSnapshot by viewModel.bitcoinSnapshot.collectAsState()
    val market by viewModel.marketOverview.collectAsState()
    val activeSheetRequest by viewModel.activeStakingSheetRequest.collectAsState()
    val activeExplorerEntity by viewModel.inspectedExplorerEntity.collectAsState()
    val inspectedTx by viewModel.inspectedTxDetail.collectAsState()
    val hideBalances by viewModel.hideBalances.collectAsState()

    val globalRbfDetailOpen = inspectedTx?.let {
        it.isBitcoinTx && it.isPendingMempool && it.btcRbfMeta?.canRbfBump == true
    } == true
    DisposableEffect(globalRbfDetailOpen) {
        if (globalRbfDetailOpen) viewModel.beginLocalSendSheet()
        onDispose {
            if (globalRbfDetailOpen) viewModel.endLocalSendSheet()
        }
    }

    val currentRequest = activeSheetRequest
    val currentSnapshot = snapshot
    if (currentRequest != null && currentSnapshot != null) {
        StakingActionBottomSheet(
            request = currentRequest,
            snapshot = currentSnapshot,
            spotPriceUsd = market.price,
            hideBalances = hideBalances,
            onDismiss = { viewModel.dismissStakingSheet() },
            onPrepareCreateDelegation = { poolId, poolName, ownerAddress, cb ->
                viewModel.prepareCreateDelegation(poolId, poolName, ownerAddress, cb)
            },
            onPrepareDelegateStaking = { delegationId, poolId, poolName, amountAtoms, cb ->
                viewModel.prepareDelegateStaking(delegationId, poolId, poolName, amountAtoms, cb)
            },
            onPrepareWithdrawDelegation = { delegation, poolName, amountAtoms, recipientAddress, cb ->
                viewModel.prepareWithdrawFromDelegation(delegation, poolName, amountAtoms, recipientAddress, cb)
            },
            onSignAndBroadcast = { plan, cb ->
                viewModel.signAndBroadcastStakingPlan(plan, cb)
            },
            onInspectBroadcastTx = { tx ->
                viewModel.dismissStakingSheet()
                viewModel.inspectTransactionDetail(tx)
            },
            requiresHardwareCryptoObject = viewModel.requiresVaultCryptoObjectUnlock(profile?.accountId),
            onPrepareDecryptCipher = { viewModel.prepareVaultDecryptCipher(profile?.accountId) },
            onSignAndBroadcastWithCipher = { plan, unlockedCipher, cb ->
                viewModel.signAndBroadcastStakingPlan(
                    plan = plan,
                    onResult = cb,
                    unlockedCipher = unlockedCipher
                )
            }
        )
    }

    activeExplorerEntity?.let { entity ->
        ExplorerEntityDetailSheet(
            entity = entity,
            onDismiss = { viewModel.dismissExplorerEntity() },
            onInspectTx = { tx ->
                viewModel.dismissExplorerEntity()
                viewModel.inspectTransactionDetail(tx)
            },
            onLookupQuery = { nextQuery ->
                viewModel.lookupExplorerEntity(nextQuery)
            },
            onOpenWalletTracker = { addr ->
                viewModel.dismissExplorerEntity()
                viewModel.openWalletInLiveTracker(addr)
            }
        )
    }

    inspectedTx?.let { detail ->
        TransactionDetailBottomSheet(
            tx = detail,
            spotPriceUsd = market.price,
            hideBalances = hideBalances,
            onDismiss = { viewModel.dismissInspectedTransactionDetail() },
            onInspectAddress = { addr ->
                viewModel.dismissInspectedTransactionDetail()
                viewModel.openWalletInLiveTracker(addr)
            },
            btcRecommendedFees = btcSnapshot?.recommendedFees,
            requiresHardwareCryptoObject = viewModel.requiresVaultCryptoObjectUnlock(profile?.accountId),
            onPrepareDecryptCipher = { viewModel.prepareVaultDecryptCipher(profile?.accountId) },
            onPrepareRbfBump = { origTx, newRate, allowOverride, cb ->
                viewModel.prepareBitcoinRbfBump(origTx, newRate, allowOverride, cb)
            },
            onSignAndBroadcastRbfBump = { plan, unlockedCipher, cb ->
                viewModel.signAndBroadcastBitcoinRbfBump(
                    plan = plan,
                    unlockedCipher = unlockedCipher,
                    onOutcome = cb
                )
            },
            onInspectReplacementTx = { replacement ->
                viewModel.inspectTransactionDetail(replacement)
            }
        )
    }
}

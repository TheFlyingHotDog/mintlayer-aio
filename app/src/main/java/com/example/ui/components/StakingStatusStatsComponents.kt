package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LockClock
import androidx.compose.material.icons.filled.Savings
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.FilteredWalletDelegationProjection
import com.example.data.model.NetworkStakingStatusStats
import com.example.data.model.WalletDelegationInfo
import com.example.data.model.WalletStakingStatusStats
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.FieryRed
import com.example.ui.theme.MintlayerGreen
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.PurpleAccent
import com.example.ui.theme.RobotoMonoFontFamily
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.AppThemeFlushCardShape
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WhaleGold
import com.example.ui.theme.appThemeTactileSurface
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NetworkStakingStatusStrip(
    stats: NetworkStakingStatusStats,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(SurfaceDark)
            .appThemeTactileSurface(shape = AppThemeFlushCardShape)
            .border(1.dp, MintlayerGreen.copy(alpha = 0.45f), AppThemeFlushCardShape)
            .padding(10.dp)
            .testTag("network_staking_status_strip"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(end = 6.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Verified,
                    contentDescription = null,
                    tint = MintlayerGreen,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "MAINNET POS NETWORK STAKING",
                    style = MaterialTheme.typography.labelMedium,
                    color = MintlayerGreen,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    softWrap = true
                )
            }

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(NeonCyan.copy(alpha = 0.16f))
                    .border(1.dp, NeonCyan.copy(alpha = 0.45f), RoundedCornerShape(4.dp))
                    .padding(horizontal = 7.dp, vertical = 2.dp)
            ) {
                Text(
                    text = "${stats.activeStakingPoolsCount} ACTIVE POOLS • ${String.format(Locale.US, "%.1f%%", stats.networkAvgEffectiveApyPercent)} AVG APY",
                    style = MaterialTheme.typography.labelSmall,
                    color = NeonCyan,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    softWrap = true
                )
            }
        }

        // Network Staked Share Bar
        val stakedFraction = (stats.stakedShareOfCirculatingPercent / 100.0).toFloat().coerceIn(0.04f, 1f)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(SurfaceElevated)
            ) {
                Box(
                    modifier = Modifier
                        .weight(stakedFraction)
                        .fillMaxHeight()
                        .background(MintlayerGreen)
                )
                if (1f - stakedFraction > 0.01f) {
                    Box(
                        modifier = Modifier
                            .weight((1f - stakedFraction).coerceAtLeast(0.01f))
                            .fillMaxHeight()
                            .background(BorderSubtle.copy(alpha = 0.45f))
                    )
                }
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = "Staked Supply: ${String.format(Locale.US, "%,.0f", stats.stakedSupplyMl)} ML (≈ $${String.format(Locale.US, "%,.0f", stats.stakedSupplyUsd)})",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextPrimary,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    softWrap = true
                )
                Text(
                    text = "${String.format(Locale.US, "%.1f%%", stats.stakedShareOfCirculatingPercent)} of Circulating",
                    style = MaterialTheme.typography.labelSmall,
                    color = MintlayerGreen,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 14.sp,
                    softWrap = true
                )
            }
        }

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = "Min Pool Pledge: ${String.format(Locale.US, "%,.0f", stats.minPoolPledgeMl)} ML",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
                fontFamily = RobotoMonoFontFamily,
                fontSize = 14.sp,
                softWrap = true
            )
            Text(
                text = "Total Supply Staked: ${String.format(Locale.US, "%.1f%%", stats.stakedShareOfTotalSupplyPercent)} • Block #${String.format(Locale.US, "%,d", stats.latestBlockHeight)}",
                style = MaterialTheme.typography.labelSmall,
                color = TextMuted,
                fontFamily = RobotoMonoFontFamily,
                fontSize = 14.sp,
                softWrap = true
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WalletStakingStatusTelemetryCard(
    stats: WalletStakingStatusStats,
    projection: FilteredWalletDelegationProjection? = null,
    poolNamesById: Map<String, String> = emptyMap(),
    onInspectUnbondingTx: ((String) -> Unit)? = null,
    currentChainHeight: Long = 0L,
    observedBlockTimeSec: Double = 120.0,
    modifier: Modifier = Modifier
) {
    val postureColor = when {
        stats.decommissionedActiveDelegationCount > 0 -> FieryRed
        stats.stakedBalanceMl > 0.0 -> MintlayerGreen
        stats.isInMaturityCooldown -> WhaleGold
        else -> NeonCyan
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(SurfaceElevated)
            .border(1.dp, postureColor.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
            .padding(10.dp)
            .testTag("wallet_staking_status_telemetry_card"),
        verticalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        // Header + Posture Badge
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(end = 6.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Savings,
                    contentDescription = null,
                    tint = postureColor,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "WALLET STAKING STATUS & YIELD",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextPrimary,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    softWrap = true
                )
            }

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(postureColor.copy(alpha = 0.18f))
                    .border(1.dp, postureColor.copy(alpha = 0.55f), RoundedCornerShape(4.dp))
                    .padding(horizontal = 7.dp, vertical = 2.dp)
                    .testTag("wallet_staking_posture_badge")
            ) {
                Text(
                    text = stats.stakingPostureBadge,
                    style = MaterialTheme.typography.labelSmall,
                    color = postureColor,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    softWrap = true
                )
            }
        }

        if (stats.decommissionedActiveDelegationCount > 0) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp))
                    .background(FieryRed.copy(alpha = 0.16f))
                    .border(1.dp, FieryRed.copy(alpha = 0.65f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 8.dp, vertical = 6.dp)
                    .testTag("wallet_decommissioned_pool_warning")
            ) {
                Icon(
                    imageVector = Icons.Default.WarningAmber,
                    contentDescription = "Decommissioned Pool Warning",
                    tint = FieryRed,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "${stats.decommissionedActiveDelegationCount} active delegation(s) point to a DECOMMISSIONED Staking Pool (0% APY). Withdraw & redelegate to resume rewards.",
                    style = MaterialTheme.typography.bodySmall,
                    color = FieryRed,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp,
                    softWrap = true,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Pillar 1A: Staked Ratio vs. Liquid vs. Maturity Lock Allocation Bar
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(SurfaceDark)
                .padding(9.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = "STAKED RATIO: ${String.format(Locale.US, "%.1f%%", stats.stakedRatioPercent)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MintlayerGreen,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 14.sp,
                    softWrap = true
                )
                Text(
                    text = "WEIGHTED NET APY: ${String.format(Locale.US, "%.2f%%", stats.effectiveNetApyPercent)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = WhaleGold,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 14.sp,
                    softWrap = true
                )
            }

            val sFrac = (stats.stakedRatioPercent / 100.0).toFloat().coerceAtLeast(0f)
            val lFrac = (stats.liquidRatioPercent / 100.0).toFloat().coerceAtLeast(0f)
            val mFrac = (stats.lockedRatioPercent / 100.0).toFloat().coerceAtLeast(0f)
            val totalFrac = (sFrac + lFrac + mFrac)

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(BorderSubtle.copy(alpha = 0.4f))
            ) {
                if (totalFrac > 0f) {
                    if (sFrac > 0f) {
                        Box(
                            modifier = Modifier
                                .weight(sFrac.coerceAtLeast(0.03f))
                                .fillMaxHeight()
                                .background(MintlayerGreen)
                        )
                    }
                    if (lFrac > 0f) {
                        Box(
                            modifier = Modifier
                                .weight(lFrac.coerceAtLeast(0.03f))
                                .fillMaxHeight()
                                .background(NeonCyan)
                        )
                    }
                    if (mFrac > 0f) {
                        Box(
                            modifier = Modifier
                                .weight(mFrac.coerceAtLeast(0.03f))
                                .fillMaxHeight()
                                .background(WhaleGold)
                        )
                    }
                }
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                AllocationLegendItem("Delegated ${String.format(Locale.US, "%.1f%%", stats.stakedRatioPercent)}", MintlayerGreen)
                AllocationLegendItem("Liquid ${String.format(Locale.US, "%.1f%%", stats.liquidRatioPercent)}", NeonCyan)
                AllocationLegendItem("Maturity Lock ${String.format(Locale.US, "%.1f%%", stats.lockedRatioPercent)}", WhaleGold)
            }
        }

        // Pillar 1B: Estimated Daily / Monthly / Annual ML + USD Yield
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(SurfaceDark)
                .padding(9.dp)
                .testTag("wallet_estimated_yield_box"),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = "ESTIMATED DELEGATION REWARDS (NET OF POOL MARGIN & BLOCK COST)",
                style = MaterialTheme.typography.labelSmall,
                color = TextMuted,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                softWrap = true
            )

            YieldHorizonRow(
                horizonLabel = "Est. Daily Yield",
                mlAmount = stats.estimatedDailyYieldMl,
                usdAmount = stats.estimatedDailyYieldUsd,
                accent = NeonCyan
            )
            YieldHorizonRow(
                horizonLabel = "Est. Monthly Yield (30d)",
                mlAmount = stats.estimatedMonthlyYieldMl,
                usdAmount = stats.estimatedMonthlyYieldUsd,
                accent = MintlayerGreen
            )
            YieldHorizonRow(
                horizonLabel = "Est. Annual Yield (365d)",
                mlAmount = stats.estimatedAnnualYieldMl,
                usdAmount = stats.estimatedAnnualYieldUsd,
                accent = WhaleGold
            )
        }

        // Pillar 3: Active vs. Withdrawn Delegations & LockThenTransfer Maturity Lock Stats
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(SurfaceDark)
                .padding(9.dp)
                .testTag("wallet_delegation_lifecycle_and_maturity_box"),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.LockClock,
                    contentDescription = null,
                    tint = if (stats.isInMaturityCooldown) WhaleGold else TextSecondary,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(modifier = Modifier.width(5.dp))
                Text(
                    text = "DELEGATION LIFECYCLE & MATURITY LOCK",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    softWrap = true
                )
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                val activeDisplay = projection?.activeVisibleDelegationCount ?: stats.activeDelegationCount
                val poolsDisplay = projection?.visiblePoolCount ?: stats.activePoolsCount
                val withdrawnDisplay = projection?.withdrawnVisibleDelegationCount ?: stats.withdrawnDelegationCount
                Text(
                    text = "Active Delegations: $activeDisplay (${poolsDisplay} Staking Pools)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MintlayerGreen,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    softWrap = true
                )
                Text(
                    text = "Withdrawn (0 ML): $withdrawnDisplay",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (withdrawnDisplay > 0) WhaleGold else TextSecondary,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp,
                    softWrap = true
                )
            }

            if (stats.lifetimeDelegatedMl > 0.0 || stats.lifetimeWithdrawnMl > 0.0) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "Lifetime Delegated: +${String.format(Locale.US, "%,.2f", stats.lifetimeDelegatedMl)} ML",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                        fontFamily = RobotoMonoFontFamily,
                        fontSize = 14.sp,
                        softWrap = true
                    )
                    Text(
                        text = "Lifetime Withdrawn: -${String.format(Locale.US, "%,.2f", stats.lifetimeWithdrawnMl)} ML",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                        fontFamily = RobotoMonoFontFamily,
                        fontSize = 14.sp,
                        softWrap = true
                    )
                }
            }

            HorizontalDivider(color = BorderSubtle.copy(alpha = 0.6f), thickness = 0.8.dp)

            Text(
                text = if (stats.isInMaturityCooldown) {
                    "Maturity Lock Active: ${String.format(Locale.US, "%,.2f", stats.maturityLockedMl)} ML (≈ $${String.format(Locale.US, "%,.2f", stats.maturityLockedUsd)}) in ~${String.format(Locale.US, "%,d", stats.maturityCooldownBlocks)}-block (~10-day) LockThenTransfer cooldown"
                } else {
                    "Maturity Lock: 0.00 ML Locked • All unstaked coins have completed the ~${String.format(Locale.US, "%,d", stats.maturityCooldownBlocks)}-block cooldown"
                },
                style = MaterialTheme.typography.labelSmall,
                color = if (stats.isInMaturityCooldown) WhaleGold else TextSecondary,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = if (stats.isInMaturityCooldown) FontWeight.Bold else FontWeight.Normal,
                fontSize = 14.sp,
                softWrap = true
            )

            val eligibleUnbondingLocks = remember(stats.unbondingLocks) {
                stats.unbondingLocks.filterEligibleUnbondingLocks()
            }
            if (eligibleUnbondingLocks.isNotEmpty()) {
                val derivedPriceUsd = if (stats.maturityLockedMl > 0.0 && stats.maturityLockedUsd > 0.0) {
                    stats.maturityLockedUsd / stats.maturityLockedMl
                } else {
                    0.0
                }
                UnbondingLocksCountdownSection(
                    unbondingLocks = eligibleUnbondingLocks,
                    poolNamesById = poolNamesById,
                    spotPriceUsd = derivedPriceUsd,
                    headerTitle = "LIVE MATURITY LOCK COUNTDOWN (${eligibleUnbondingLocks.size})",
                    onInspectTxId = onInspectUnbondingTx,
                    currentChainHeight = currentChainHeight,
                    observedBlockTimeSec = observedBlockTimeSec
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DelegationTargetPoolStatusBox(
    delegation: WalletDelegationInfo,
    spotPriceUsd: Double,
    modifier: Modifier = Modifier
) {
    val statusColor = when {
        delegation.isPoolDecommissioned || delegation.poolStatusLabel == "DECOMMISSIONED" -> FieryRed
        delegation.poolStatusLabel == "NEAR SATURATION" || delegation.poolSaturationPercent >= 85.0 -> WhaleGold
        delegation.poolStatusLabel == "OPTIMAL YIELD" -> MintlayerGreen
        delegation.poolStatusLabel == "HIGH PLEDGE" -> NeonCyan
        else -> PurpleAccent
    }
    val satColor = when {
        delegation.isPoolDecommissioned -> FieryRed
        delegation.poolSaturationPercent >= 85.0 -> WhaleGold
        else -> MintlayerGreen
    }
    val estAnnualDelegationMl = if (delegation.isHistoricalUnstaked || delegation.isPoolDecommissioned) {
        0.0
    } else {
        delegation.stakedAmountMl * (delegation.poolEffectiveApyPercent / 100.0)
    }
    val estAnnualDelegationUsd = estAnnualDelegationMl * spotPriceUsd.coerceAtLeast(0.0)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(SurfaceDark.copy(alpha = 0.72f))
            .border(1.dp, statusColor.copy(alpha = 0.42f), RoundedCornerShape(6.dp))
            .padding(8.dp)
            .testTag("delegation_target_pool_status_${delegation.delegationId}"),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(statusColor.copy(alpha = 0.18f))
                    .border(1.dp, statusColor.copy(alpha = 0.55f), RoundedCornerShape(4.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    text = "POOL STATUS: ${delegation.poolStatusLabel}",
                    style = MaterialTheme.typography.labelSmall,
                    color = statusColor,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    softWrap = true
                )
            }

            Text(
                text = if (delegation.isPoolDecommissioned) {
                    "0.00% APY (DECOMMISSIONED)"
                } else {
                    "${String.format(Locale.US, "%.2f%%", delegation.poolEffectiveApyPercent)} Net APY"
                },
                style = MaterialTheme.typography.labelSmall,
                color = if (delegation.isPoolDecommissioned) FieryRed else MintlayerGreen,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 14.sp,
                softWrap = true
            )
        }

        // Pool Saturation Progress Bar
        val satFraction = (delegation.poolSaturationPercent / 100.0).toFloat().coerceIn(0.03f, 1f)
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(SurfaceElevated)
            ) {
                Box(
                    modifier = Modifier
                        .weight(satFraction)
                        .fillMaxHeight()
                        .background(satColor)
                )
                if (1f - satFraction > 0.01f) {
                    Box(
                        modifier = Modifier
                            .weight((1f - satFraction).coerceAtLeast(0.01f))
                            .fillMaxHeight()
                            .background(Color.Transparent)
                    )
                }
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = "Saturation: ${String.format(Locale.US, "%.1f%%", delegation.poolSaturationPercent)} (Pool Stake: ${String.format(Locale.US, "%,.0f", delegation.poolTotalStakedMl)} ML)",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                    fontFamily = RobotoMonoFontFamily,
                    fontSize = 14.sp,
                    softWrap = true
                )
                Text(
                    text = "Operator Pledge: ${String.format(Locale.US, "%,.0f", delegation.poolOperatorPledgeMl)} ML",
                    style = MaterialTheme.typography.labelSmall,
                    color = NeonCyan,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp,
                    softWrap = true
                )
            }
        }

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = "Margin Ratio: ${String.format(Locale.US, "%.1f%%", delegation.poolMarginPercent)} • Cost/Block: ${String.format(Locale.US, "%.2f", delegation.poolCostPerBlockMl)} ML",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
                fontFamily = RobotoMonoFontFamily,
                fontSize = 14.sp,
                softWrap = true
            )
            if (!delegation.isHistoricalUnstaked && delegation.stakedAmountMl > 0.0) {
                Text(
                    text = "Est. +${String.format(Locale.US, "%,.1f", estAnnualDelegationMl)} ML/yr ($${String.format(Locale.US, "%,.2f", estAnnualDelegationUsd)})",
                    style = MaterialTheme.typography.labelSmall,
                    color = WhaleGold,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    softWrap = true
                )
            }
        }
    }
}

@Composable
private fun AllocationLegendItem(
    label: String,
    dotColor: Color
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(dotColor)
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary,
            fontFamily = RobotoMonoFontFamily,
            fontSize = 14.sp,
            softWrap = true
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun YieldHorizonRow(
    horizonLabel: String,
    mlAmount: Double,
    usdAmount: Double,
    accent: Color
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = horizonLabel,
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary,
            fontFamily = RobotoMonoFontFamily,
            fontSize = 14.sp,
            softWrap = true
        )
        Text(
            text = "+${String.format(Locale.US, "%,.2f", mlAmount)} ML (≈ $${String.format(Locale.US, "%,.2f", usdAmount)})",
            style = MaterialTheme.typography.labelSmall,
            color = accent,
            fontFamily = RobotoMonoFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 14.sp,
            softWrap = true
        )
    }
}

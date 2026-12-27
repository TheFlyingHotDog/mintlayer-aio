package com.example.ui.screens

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.components.ActiveStakingPositionsHost
import com.example.ui.components.Mintlayer3dIconBadge
import com.example.ui.components.Mintlayer3dIconKind
import com.example.ui.components.NetworkStakingStatusStrip
import com.example.ui.components.PoolConcentrationAndApyChartCard
import com.example.ui.components.PoolOpsMonitorHost
import com.example.ui.components.StakingPoolLeaderboardAndCalculatorCard
import com.example.ui.components.StakingPoolStatusExplorerCard
import com.example.ui.components.SupplyAndNakamotoDecentralizationCard
import com.example.ui.components.currentCardSpacing
import com.example.ui.theme.AppThemeCardShape
import com.example.ui.theme.AppThemeFlushCardShape
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.MintlayerGreen
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.RobotoMonoFontFamily
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.appThemeTactileSurface
import com.example.ui.viewmodel.MintlayerSurveillanceViewModel
import kotlinx.coroutines.launch

@Composable
fun MarketAnalyticsScreen(
    viewModel: MintlayerSurveillanceViewModel,
    onOpenPoolOperatorHub: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val spacing = currentCardSpacing()
    val listState = remember { LazyListState() }
    val coroutineScope = rememberCoroutineScope()
    var selectedCalculatorPoolId by rememberSaveable { mutableStateOf<String?>(null) }
    var showRewardsCalculator by rememberSaveable { mutableStateOf(false) }
    var showNetworkAnalytics by rememberSaveable { mutableStateOf(false) }

    LazyColumn(
        state = listState,
        modifier = modifier
            .fillMaxSize()
            .background(Color.Transparent)
            .testTag("market_analytics_screen"),
        contentPadding = PaddingValues(
            start = spacing.listContentPadding,
            end = spacing.listContentPadding,
            top = 2.dp,
            bottom = 28.dp
        ),
        verticalArrangement = Arrangement.spacedBy(spacing.cardVerticalGap)
    ) {
        item(key = "analytics_staking_status_strip") {
            val networkStakingStats by viewModel.networkStakingStats.collectAsStateWithLifecycle()
            NetworkStakingStatusStrip(stats = networkStakingStats)
        }

        item(key = "analytics_staking_active_positions") {
            val poolLeaderboard by viewModel.stakingPoolLeaderboard.collectAsStateWithLifecycle()
            ActiveStakingPositionsHost(
                viewModel = viewModel,
                pools = poolLeaderboard
            )
        }

        if (onOpenPoolOperatorHub == null) {
            item(key = "analytics_staking_poolops_monitor") {
                PoolOpsMonitorHost(viewModel = viewModel)
            }
        }

        item(key = "analytics_staking_calculator_toggle") {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .appThemeTactileSurface(shape = AppThemeCardShape, accentColor = MintlayerGreen)
                    .clickable { showRewardsCalculator = !showRewardsCalculator }
                    .testTag("delegate_rewards_calculator_toggle"),
                shape = AppThemeCardShape,
                colors = CardDefaults.cardColors(containerColor = SurfaceDark),
                border = CardDefaults.outlinedCardBorder().copy(
                    brush = SolidColor(MintlayerGreen.copy(alpha = 0.42f))
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(spacing.cardInternalPadding),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f).padding(end = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Mintlayer3dIconBadge(
                            kind = Mintlayer3dIconKind.POOLOPS_FLEET_YIELD,
                            badgeSize = 34.dp,
                            iconSize = 18.dp,
                            accentColor = MintlayerGreen
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "STAKING REWARDS CALCULATOR",
                                color = MintlayerGreen,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.5.sp
                            )
                            Text(
                                text = "Estimate daily, monthly & annual ML rewards",
                                color = TextSecondary,
                                fontSize = 12.sp
                            )
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = if (showRewardsCalculator) "HIDE" else "SHOW",
                            color = MintlayerGreen,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp
                        )
                        Icon(
                            imageVector = if (showRewardsCalculator) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = null,
                            tint = MintlayerGreen,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        if (showRewardsCalculator) {
            item(key = "analytics_staking_rewards_calculator") {
                val poolLeaderboard by viewModel.stakingPoolLeaderboard.collectAsStateWithLifecycle()
                val market by viewModel.marketOverview.collectAsStateWithLifecycle()
                val vaultProfile by viewModel.nonCustodialVaultProfile.collectAsStateWithLifecycle()
                val walletSnap by viewModel.nonCustodialSnapshot.collectAsStateWithLifecycle()
                val hideBalances by viewModel.hideBalances.collectAsStateWithLifecycle()
                val defaultStakeMl = (walletSnap?.totalControlledMl ?: 10_000.0).coerceAtLeast(10_000.0)
                StakingPoolLeaderboardAndCalculatorCard(
                    pools = poolLeaderboard,
                    spotPriceUsd = market.price,
                    initialStakeMl = defaultStakeMl,
                    focusedWalletLabel = vaultProfile?.walletName,
                    selectedPoolIdOverride = selectedCalculatorPoolId,
                    onSelectPoolId = { selectedCalculatorPoolId = it },
                    hideBalances = hideBalances
                )
            }
        }

        item(key = "analytics_staking_optional_network_toggle") {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .appThemeTactileSurface(shape = AppThemeCardShape, accentColor = NeonCyan)
                    .clickable { showNetworkAnalytics = !showNetworkAnalytics }
                    .testTag("delegate_advanced_analytics_toggle"),
                shape = AppThemeCardShape,
                colors = CardDefaults.cardColors(containerColor = SurfaceDark),
                border = CardDefaults.outlinedCardBorder().copy(
                    brush = SolidColor(NeonCyan.copy(alpha = 0.42f))
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(spacing.cardInternalPadding),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f).padding(end = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Mintlayer3dIconBadge(
                            kind = Mintlayer3dIconKind.HOLOGRAPHIC_CHARTS,
                            badgeSize = 34.dp,
                            iconSize = 18.dp,
                            accentColor = NeonCyan
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "NETWORK STAKING ANALYTICS",
                                color = NeonCyan,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.5.sp
                            )
                            Text(
                                text = "Supply & pool decentralization charts",
                                color = TextSecondary,
                                fontSize = 12.sp
                            )
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = if (showNetworkAnalytics) "HIDE" else "SHOW",
                            color = NeonCyan,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp
                        )
                        Icon(
                            imageVector = if (showNetworkAnalytics) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = null,
                            tint = NeonCyan,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        if (showNetworkAnalytics) {
            item(key = "analytics_staking_supply_nakamoto") {
                val stakeAnalyticsSummary by viewModel.stakeAnalyticsSummary.collectAsStateWithLifecycle()
                SupplyAndNakamotoDecentralizationCard(
                    summary = stakeAnalyticsSummary
                )
            }

            item(key = "analytics_staking_pool_concentration") {
                val stakeAnalyticsSummary by viewModel.stakeAnalyticsSummary.collectAsStateWithLifecycle()
                val poolLeaderboard by viewModel.stakingPoolLeaderboard.collectAsStateWithLifecycle()
                PoolConcentrationAndApyChartCard(
                    summary = stakeAnalyticsSummary,
                    onInspectPoolById = { poolId ->
                        poolLeaderboard.firstOrNull { it.poolId.equals(poolId, ignoreCase = true) }
                            ?.let { viewModel.inspectStakingPool(it) }
                    }
                )
            }
        }

        item(key = "analytics_staking_pool_explorer") {
            val poolLeaderboard by viewModel.stakingPoolLeaderboard.collectAsStateWithLifecycle()
            val market by viewModel.marketOverview.collectAsStateWithLifecycle()
            val watchedPoolIds by viewModel.watchedStakingPoolIds.collectAsStateWithLifecycle()
            val vaultProfile by viewModel.nonCustodialVaultProfile.collectAsStateWithLifecycle()
            val context = LocalContext.current
            StakingPoolStatusExplorerCard(
                pools = poolLeaderboard,
                spotPriceUsd = market.price,
                selectedCalculatorPoolId = selectedCalculatorPoolId,
                onInspectPool = { viewModel.inspectStakingPool(it) },
                onTrackOperatorWallet = { viewModel.openWalletInLiveTracker(it) },
                onSelectForCalculator = { pool ->
                    selectedCalculatorPoolId = pool.poolId
                    showRewardsCalculator = true
                    coroutineScope.launch {
                        listState.animateScrollToItem(2)
                    }
                },
                onRefreshPools = { viewModel.refreshStakingPoolsNow() },
                watchedPoolIds = watchedPoolIds,
                onToggleWatchPool = { viewModel.toggleWatchedStakingPool(it) },
                onCreateDelegation = { pool ->
                    if (!viewModel.openCreateDelegationSheet(pool)) {
                        val msg = if (vaultProfile == null) {
                            "Create or import a non-custodial wallet in the Wallet tab to delegate ML."
                        } else {
                            "Syncing HD wallet UTXOs… tap Create Delegation again in a moment."
                        }
                        Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                    }
                }
            )
        }
    }
}

package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Savings
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.MintlayerNetwork
import com.example.data.model.PoolAdvancedFilterCriteria
import com.example.data.model.PoolFilterStatus
import com.example.data.model.PoolQuickPreset
import com.example.data.model.PoolSortOption
import com.example.data.model.StakingPoolLeaderboardEntry
import com.example.data.model.filterAndSortPools
import com.example.data.model.formatBech32mIdentifier
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.FieryRed
import com.example.ui.theme.MintlayerGreen
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.ObsidianBackground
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
import kotlin.math.abs

private fun formatPoolMlShort(value: Double): String {
    val absVal = abs(value)
    return when {
        absVal >= 1_000_000.0 -> String.format(Locale.US, "%.2fM", value / 1_000_000.0)
        absVal >= 1_000.0 -> String.format(Locale.US, "%.1fK", value / 1_000.0)
        else -> String.format(Locale.US, "%.1f", value)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StakingPoolStatusExplorerCard(
    pools: List<StakingPoolLeaderboardEntry>,
    spotPriceUsd: Double,
    selectedCalculatorPoolId: String? = null,
    onInspectPool: (StakingPoolLeaderboardEntry) -> Unit,
    onTrackOperatorWallet: (String) -> Unit,
    onSelectForCalculator: ((StakingPoolLeaderboardEntry) -> Unit)? = null,
    onRefreshPools: (() -> Unit)? = null,
    watchedPoolIds: Set<String> = emptySet(),
    onToggleWatchPool: ((StakingPoolLeaderboardEntry) -> Unit)? = null,
    onCreateDelegation: ((StakingPoolLeaderboardEntry) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val spacing = currentCardSpacing()
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var statusFilter by rememberSaveable { mutableStateOf(PoolFilterStatus.ALL) }
    var sortOption by rememberSaveable { mutableStateOf(PoolSortOption.NET_APY) }

    // Standalone full-suite staking filter controls (persisted across config changes)
    var showAdvancedFilters by rememberSaveable { mutableStateOf(false) }
    var activePresetName by rememberSaveable { mutableStateOf<String?>(null) }
    var maxMarginPercent by rememberSaveable { mutableStateOf<Double?>(null) }
    var maxCostPerBlockMl by rememberSaveable { mutableStateOf<Double?>(null) }
    var minOperatorPledgeMl by rememberSaveable { mutableStateOf<Double?>(null) }
    var maxSaturationPercent by rememberSaveable { mutableStateOf<Double?>(null) }
    var minEffectiveApyPercent by rememberSaveable { mutableStateOf<Double?>(null) }
    var minDelegatorsCount by rememberSaveable { mutableStateOf<Int?>(null) }
    var hideDecommissioned by rememberSaveable { mutableStateOf(false) }
    var onlyWatchedPools by rememberSaveable { mutableStateOf(false) }

    val advancedCriteria = remember(
        maxMarginPercent,
        maxCostPerBlockMl,
        minOperatorPledgeMl,
        maxSaturationPercent,
        minEffectiveApyPercent,
        minDelegatorsCount,
        hideDecommissioned,
        onlyWatchedPools
    ) {
        PoolAdvancedFilterCriteria(
            maxMarginPercent = maxMarginPercent,
            maxCostPerBlockMl = maxCostPerBlockMl,
            minOperatorPledgeMl = minOperatorPledgeMl,
            maxSaturationPercent = maxSaturationPercent,
            minEffectiveApyPercent = minEffectiveApyPercent,
            minDelegatorsCount = minDelegatorsCount,
            hideDecommissioned = hideDecommissioned,
            onlyWatchedPools = onlyWatchedPools
        )
    }

    val resetAllFilters: () -> Unit = {
        searchQuery = ""
        statusFilter = PoolFilterStatus.ALL
        sortOption = PoolSortOption.NET_APY
        activePresetName = null
        maxMarginPercent = null
        maxCostPerBlockMl = null
        minOperatorPledgeMl = null
        maxSaturationPercent = null
        minEffectiveApyPercent = null
        minDelegatorsCount = null
        hideDecommissioned = false
        onlyWatchedPools = false
    }

    val applyQuickPreset: (PoolQuickPreset) -> Unit = { preset ->
        if (activePresetName == preset.name) {
            resetAllFilters()
        } else {
            activePresetName = preset.name
            statusFilter = preset.statusFilter
            sortOption = preset.sortOption
            maxMarginPercent = preset.criteria.maxMarginPercent
            maxCostPerBlockMl = preset.criteria.maxCostPerBlockMl
            minOperatorPledgeMl = preset.criteria.minOperatorPledgeMl
            maxSaturationPercent = preset.criteria.maxSaturationPercent
            minEffectiveApyPercent = preset.criteria.minEffectiveApyPercent
            minDelegatorsCount = preset.criteria.minDelegatorsCount
            hideDecommissioned = preset.criteria.hideDecommissioned
            onlyWatchedPools = preset.criteria.onlyWatchedPools
        }
    }

    val normalizedWatchedIds = remember(watchedPoolIds) {
        watchedPoolIds.map { it.trim().lowercase(Locale.US) }.toSet()
    }

    val filteredPools = remember(pools, searchQuery, statusFilter, sortOption, advancedCriteria, normalizedWatchedIds) {
        pools.filterAndSortPools(
            query = searchQuery,
            statusFilter = statusFilter,
            sortOption = sortOption,
            advancedCriteria = advancedCriteria,
            watchedPoolIds = normalizedWatchedIds
        )
    }

    val hasAnyFilterActive = searchQuery.isNotBlank() || statusFilter != PoolFilterStatus.ALL || !advancedCriteria.isDefault

    val activeCount = remember(pools) { pools.count { !it.isDecommissioned && it.statusLabel != "DECOMMISSIONED" } }
    val decommCount = remember(pools) { pools.count { it.isDecommissioned || it.statusLabel == "DECOMMISSIONED" } }
    val totalActivePoolStakeMl = remember(pools) {
        pools.filter { !it.isDecommissioned }.sumOf { it.totalStakedMl }
    }

    Surface(
        color = SurfaceDark,
        shape = AppThemeFlushCardShape,
        border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.45f)),
        modifier = modifier
            .fillMaxWidth()
            .appThemeTactileSurface(shape = AppThemeFlushCardShape)
            .testTag("staking_pool_status_explorer_card")
    ) {
        Column(
            modifier = Modifier.padding(spacing.cardInternalPadding),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Header + Live Sync Action
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(end = 6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Verified,
                        contentDescription = null,
                        tint = NeonCyan,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(
                            text = "STAKING POOLS",
                            color = TextPrimary,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Black,
                            fontSize = 15.sp,
                            softWrap = true
                        )
                        Text(
                            text = "Live staking pools, estimated APY, margin, operator pledge, and pool health",
                            color = TextSecondary,
                            fontSize = 14.sp,
                            softWrap = true
                        )
                    }
                }

                onRefreshPools?.let { refresh ->
                    Surface(
                        color = SurfaceElevated,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.55f)),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clickable { refresh() }
                            .testTag("refresh_staking_pools_btn")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Sync Staking Pools",
                                tint = NeonCyan,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "SYNC POOLS",
                                color = NeonCyan,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp
                            )
                        }
                    }
                }
            }

            // KPI Summary Strip
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(SurfaceElevated)
                    .padding(9.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "Active: $activeCount Pools",
                    color = MintlayerGreen,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
                Text(
                    text = "Decommissioned: $decommCount",
                    color = if (decommCount > 0) FieryRed else TextSecondary,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
                Text(
                    text = "Pool Stake: ${formatPoolMlShort(totalActivePoolStakeMl)} ML (≈ $${formatPoolMlShort(totalActivePoolStakeMl * spotPriceUsd)})",
                    color = NeonCyan,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp,
                    softWrap = true
                )
            }

            // Search Bar
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                singleLine = true,
                textStyle = TextStyle(
                    color = TextPrimary,
                    fontFamily = RobotoMonoFontFamily,
                    fontSize = 14.sp
                ),
                placeholder = {
                    Text(
                        text = "Search mpool1 ID, pool name, mtc1 operator or mvrfpk1",
                        color = TextMuted,
                        fontSize = 14.sp,
                        softWrap = true
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = "Search Staking Pools",
                        tint = NeonCyan
                    )
                },
                trailingIcon = if (searchQuery.isNotEmpty()) {
                    {
                        IconButton(
                            onClick = { searchQuery = "" },
                            modifier = Modifier.testTag("clear_pool_search_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Clear Search",
                                tint = TextSecondary
                            )
                        }
                    }
                } else null,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = NeonCyan,
                    unfocusedBorderColor = BorderSubtle,
                    focusedContainerColor = ObsidianBackground,
                    unfocusedContainerColor = ObsidianBackground
                ),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("pool_status_search_input")
            )

            // Status Filter Chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                PoolFilterStatus.entries.forEach { filter ->
                    val selected = statusFilter == filter
                    val chipAccent = when (filter) {
                        PoolFilterStatus.DECOMMISSIONED -> FieryRed
                        PoolFilterStatus.NEAR_SATURATION -> WhaleGold
                        PoolFilterStatus.OPTIMAL_YIELD -> MintlayerGreen
                        else -> NeonCyan
                    }
                    Surface(
                        color = if (selected) chipAccent.copy(alpha = 0.2f) else SurfaceElevated,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, if (selected) chipAccent else BorderSubtle),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .clickable {
                                activePresetName = null
                                statusFilter = filter
                                if (filter == PoolFilterStatus.DECOMMISSIONED) {
                                    hideDecommissioned = false
                                }
                            }
                            .testTag("pool_filter_chip_${filter.name}")
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Text(
                                text = filter.shortLabel,
                                color = if (selected) chipAccent else TextSecondary,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
                                fontSize = 14.sp,
                                softWrap = true
                            )
                        }
                    }
                }
            }

            // Standalone One-Tap Staking Presets
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "PRESETS:",
                    color = TextMuted,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp
                )
                PoolQuickPreset.entries.forEach { preset ->
                    val selected = activePresetName == preset.name
                    Surface(
                        color = if (selected) MintlayerGreen.copy(alpha = 0.22f) else ObsidianBackground,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, if (selected) MintlayerGreen else BorderSubtle),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .clickable { applyQuickPreset(preset) }
                            .testTag("pool_preset_chip_${preset.name}")
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp)
                        ) {
                            Text(
                                text = preset.shortLabel,
                                color = if (selected) MintlayerGreen else TextSecondary,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
                                fontSize = 13.sp,
                                softWrap = true
                            )
                        }
                    }
                }
            }

            // Sort Option Chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "SORT BY:",
                    color = TextMuted,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
                PoolSortOption.entries.forEach { sort ->
                    val selected = sortOption == sort
                    Surface(
                        color = if (selected) PurpleAccent.copy(alpha = 0.2f) else ObsidianBackground,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, if (selected) PurpleAccent else BorderSubtle),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .clickable {
                                activePresetName = null
                                sortOption = sort
                            }
                            .testTag("pool_sort_chip_${sort.name}")
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp)
                        ) {
                            Text(
                                text = sort.shortLabel,
                                color = if (selected) PurpleAccent else TextSecondary,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
                                fontSize = 14.sp,
                                softWrap = true
                            )
                        }
                    }
                }
            }

            // Advanced Filters Toggle Bar & Match Count
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "SHOWING ${filteredPools.size} / ${pools.size} POOLS",
                    color = TextSecondary,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    modifier = Modifier
                        .align(Alignment.CenterVertically)
                        .testTag("pool_status_match_count")
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (hasAnyFilterActive) {
                        Surface(
                            color = FieryRed.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, FieryRed.copy(alpha = 0.65f)),
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .clickable { resetAllFilters() }
                                .testTag("pool_inline_reset_filters_btn")
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                            ) {
                                Text(
                                    text = "RESET",
                                    color = FieryRed,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 13.sp
                                )
                            }
                        }
                    }

                    val advActive = advancedCriteria.activeCount
                    Surface(
                        color = if (showAdvancedFilters || advActive > 0) NeonCyan.copy(alpha = 0.18f) else SurfaceElevated,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, if (showAdvancedFilters || advActive > 0) NeonCyan else BorderSubtle),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .clickable { showAdvancedFilters = !showAdvancedFilters }
                            .testTag("pool_advanced_filters_toggle")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Tune,
                                contentDescription = "Toggle Advanced Pool Filters",
                                tint = if (showAdvancedFilters || advActive > 0) NeonCyan else TextSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = if (advActive > 0) "FILTERS ($advActive)" else "FILTERS",
                                color = if (showAdvancedFilters || advActive > 0) NeonCyan else TextSecondary,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 13.sp
                            )
                        }
                    }
                }
            }

            // Collapsible Full-Suite Standalone Staking Filter Panel
            AnimatedVisibility(visible = showAdvancedFilters) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(ObsidianBackground)
                        .border(1.dp, NeonCyan.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                        .padding(10.dp)
                        .testTag("pool_advanced_filters_panel"),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "STANDALONE STAKING POOL FILTERS (MARGIN • COST • PLEDGE • SATURATION • APY)",
                        color = NeonCyan,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                        softWrap = true
                    )

                    // Max Margin %
                    PoolThresholdFilterRow(
                        label = "MAX MARGIN:",
                        options = listOf(
                            "ANY" to null,
                            "≤ 2%" to 2.0,
                            "≤ 5%" to 5.0,
                            "≤ 10%" to 10.0
                        ),
                        selectedValue = maxMarginPercent,
                        tagPrefix = "pool_filter_margin",
                        accentColor = MintlayerGreen,
                        onSelect = {
                            activePresetName = null
                            maxMarginPercent = it
                        }
                    )

                    // Max Cost/Block (ML)
                    PoolThresholdFilterRow(
                        label = "COST/BLK:",
                        options = listOf(
                            "ANY" to null,
                            "0 ML" to 0.0,
                            "≤ 10 ML" to 10.0,
                            "≤ 40 ML" to 40.0
                        ),
                        selectedValue = maxCostPerBlockMl,
                        tagPrefix = "pool_filter_cost",
                        accentColor = WhaleGold,
                        onSelect = {
                            activePresetName = null
                            maxCostPerBlockMl = it
                        }
                    )

                    // Min Operator Pledge (ML)
                    PoolThresholdFilterRow(
                        label = "MIN PLEDGE:",
                        options = listOf(
                            "ANY" to null,
                            "≥ 40K" to 40_000.0,
                            "≥ 100K" to 100_000.0,
                            "≥ 500K" to 500_000.0
                        ),
                        selectedValue = minOperatorPledgeMl,
                        tagPrefix = "pool_filter_pledge",
                        accentColor = NeonCyan,
                        onSelect = {
                            activePresetName = null
                            minOperatorPledgeMl = it
                        }
                    )

                    // Max Saturation %
                    PoolThresholdFilterRow(
                        label = "MAX SAT:",
                        options = listOf(
                            "ANY" to null,
                            "≤ 70%" to 70.0,
                            "≤ 85%" to 85.0,
                            "≤ 95%" to 95.0
                        ),
                        selectedValue = maxSaturationPercent,
                        tagPrefix = "pool_filter_sat",
                        accentColor = PurpleAccent,
                        onSelect = {
                            activePresetName = null
                            maxSaturationPercent = it
                        }
                    )

                    // Min Net APY %
                    PoolThresholdFilterRow(
                        label = "MIN APY:",
                        options = listOf(
                            "ANY" to null,
                            "≥ 15%" to 15.0,
                            "≥ 18%" to 18.0,
                            "≥ 20%" to 20.0
                        ),
                        selectedValue = minEffectiveApyPercent,
                        tagPrefix = "pool_filter_apy",
                        accentColor = MintlayerGreen,
                        onSelect = {
                            activePresetName = null
                            minEffectiveApyPercent = it
                        }
                    )

                    // Min Delegators
                    PoolThresholdIntFilterRow(
                        label = "DELEGATORS:",
                        options = listOf(
                            "ANY" to null,
                            "≥ 1" to 1,
                            "≥ 10" to 10,
                            "≥ 50" to 50
                        ),
                        selectedValue = minDelegatorsCount,
                        tagPrefix = "pool_filter_delegators",
                        accentColor = NeonCyan,
                        onSelect = {
                            activePresetName = null
                            minDelegatorsCount = it
                        }
                    )

                    // Boolean toggles: Hide Decommissioned & Watched Pools Only
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Surface(
                            color = if (hideDecommissioned) FieryRed.copy(alpha = 0.2f) else SurfaceElevated,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, if (hideDecommissioned) FieryRed else BorderSubtle),
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .clickable {
                                    activePresetName = null
                                    hideDecommissioned = !hideDecommissioned
                                    if (hideDecommissioned && statusFilter == PoolFilterStatus.DECOMMISSIONED) {
                                        statusFilter = PoolFilterStatus.ALL
                                    }
                                }
                                .testTag("pool_filter_hide_decomm_toggle")
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp)
                            ) {
                                Text(
                                    text = if (hideDecommissioned) "✓ HIDE DECOMMISSIONED" else "HIDE DECOMMISSIONED",
                                    color = if (hideDecommissioned) FieryRed else TextSecondary,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp
                                )
                            }
                        }

                        if (onToggleWatchPool != null || normalizedWatchedIds.isNotEmpty()) {
                            Surface(
                                color = if (onlyWatchedPools) WhaleGold.copy(alpha = 0.22f) else SurfaceElevated,
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, if (onlyWatchedPools) WhaleGold else BorderSubtle),
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .clickable {
                                        activePresetName = null
                                        onlyWatchedPools = !onlyWatchedPools
                                    }
                                    .testTag("pool_filter_watched_only_toggle")
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp)
                                ) {
                                    Text(
                                        text = if (onlyWatchedPools) {
                                            "✓ WATCHED ONLY (${normalizedWatchedIds.size})"
                                        } else {
                                            "WATCHED ONLY (${normalizedWatchedIds.size})"
                                        },
                                        color = if (onlyWatchedPools) WhaleGold else TextSecondary,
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

            // Filtered Pool Cards or Empty State
            if (filteredPools.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(SurfaceElevated)
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.WarningAmber,
                        contentDescription = null,
                        tint = WhaleGold,
                        modifier = Modifier.size(26.dp)
                    )
                    Text(
                        text = "No Staking Pools match your current search or filter thresholds.",
                        color = TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        softWrap = true
                    )
                    Surface(
                        color = NeonCyan.copy(alpha = 0.18f),
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, NeonCyan),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .clickable { resetAllFilters() }
                            .testTag("pool_status_reset_filters_btn")
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                        ) {
                            Text(
                                text = "RESET POOL FILTERS",
                                color = NeonCyan,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp
                            )
                        }
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    filteredPools.forEach { pool ->
                        val isWatched = pool.poolId.trim().lowercase(Locale.US) in normalizedWatchedIds
                        StakingPoolStatusItemCard(
                            pool = pool,
                            spotPriceUsd = spotPriceUsd,
                            isCalculatorSelected = selectedCalculatorPoolId?.equals(pool.poolId, ignoreCase = true) == true,
                            isWatched = isWatched,
                            onInspectPool = { onInspectPool(pool) },
                            onTrackOperatorWallet = { onTrackOperatorWallet(pool.decommissionDestination) },
                            onSelectForCalculator = onSelectForCalculator?.let { cb -> { cb(pool) } },
                            onToggleWatchPool = onToggleWatchPool?.let { cb -> { cb(pool) } },
                            onCreateDelegation = onCreateDelegation?.let { cb -> { cb(pool) } }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PoolThresholdFilterRow(
    label: String,
    options: List<Pair<String, Double?>>,
    selectedValue: Double?,
    tagPrefix: String,
    accentColor: Color,
    onSelect: (Double?) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            color = TextMuted,
            fontFamily = RobotoMonoFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 12.sp
        )
        options.forEach { (title, value) ->
            val selected = selectedValue == value
            val tagKey = value?.toString()?.replace('.', '_') ?: "ANY"
            Surface(
                color = if (selected) accentColor.copy(alpha = 0.2f) else SurfaceElevated,
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, if (selected) accentColor else BorderSubtle),
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .clickable { onSelect(value) }
                    .testTag("${tagPrefix}_$tagKey")
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = title,
                        color = if (selected) accentColor else TextSecondary,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
                        fontSize = 13.sp,
                        softWrap = true
                    )
                }
            }
        }
    }
}

@Composable
private fun PoolThresholdIntFilterRow(
    label: String,
    options: List<Pair<String, Int?>>,
    selectedValue: Int?,
    tagPrefix: String,
    accentColor: Color,
    onSelect: (Int?) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            color = TextMuted,
            fontFamily = RobotoMonoFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 12.sp
        )
        options.forEach { (title, value) ->
            val selected = selectedValue == value
            val tagKey = value?.toString() ?: "ANY"
            Surface(
                color = if (selected) accentColor.copy(alpha = 0.2f) else SurfaceElevated,
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, if (selected) accentColor else BorderSubtle),
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .clickable { onSelect(value) }
                    .testTag("${tagPrefix}_$tagKey")
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = title,
                        color = if (selected) accentColor else TextSecondary,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
                        fontSize = 13.sp,
                        softWrap = true
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StakingPoolStatusItemCard(
    pool: StakingPoolLeaderboardEntry,
    spotPriceUsd: Double,
    isCalculatorSelected: Boolean,
    isWatched: Boolean = false,
    onInspectPool: () -> Unit,
    onTrackOperatorWallet: () -> Unit,
    onSelectForCalculator: (() -> Unit)?,
    onToggleWatchPool: (() -> Unit)? = null,
    onCreateDelegation: (() -> Unit)? = null
) {
    val bech32mMode = LocalBech32mDisplayMode.current
    val statusColor = when {
        pool.isDecommissioned || pool.statusLabel == "DECOMMISSIONED" -> FieryRed
        pool.statusLabel == "NEAR SATURATION" || pool.saturationPercent >= 85.0 -> WhaleGold
        pool.statusLabel == "OPTIMAL YIELD" -> MintlayerGreen
        pool.statusLabel == "HIGH PLEDGE" -> NeonCyan
        else -> PurpleAccent
    }

    Surface(
        color = SurfaceElevated,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, statusColor.copy(alpha = 0.5f)),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onInspectPool() }
            .testTag("pool_status_card_${pool.poolId}")
    ) {
        Column(
            modifier = Modifier.padding(11.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Top Row: Pool Rank/Name + Status Badge + APY
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Column(modifier = Modifier.padding(end = 6.dp)) {
                    Text(
                        text = "#${pool.rank} ${pool.poolName}",
                        color = TextPrimary,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 14.5.sp,
                        softWrap = true
                    )
                    Text(
                        text = if (pool.isDecommissioned) {
                            "Decommissioned on Mainnet (0.00% APY)"
                        } else {
                            "Margin: ${String.format(Locale.US, "%.1f%%", pool.marginPercent)} • Cost/Block: ${String.format(Locale.US, "%.0f", pool.costPerBlockMl)} ML"
                        },
                        color = if (pool.isDecommissioned) FieryRed else TextSecondary,
                        fontFamily = RobotoMonoFontFamily,
                        fontSize = 14.sp,
                        softWrap = true
                    )
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(statusColor.copy(alpha = 0.18f))
                            .border(1.dp, statusColor.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
                            .padding(horizontal = 7.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = pool.statusLabel,
                            color = statusColor,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        )
                    }

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background((if (pool.isDecommissioned) FieryRed else MintlayerGreen).copy(alpha = 0.16f))
                            .padding(horizontal = 7.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = if (pool.isDecommissioned) "0.00% APY" else "${String.format(Locale.US, "%.2f%%", pool.effectiveApyPercent)} APY",
                            color = if (pool.isDecommissioned) FieryRed else MintlayerGreen,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Black,
                            fontSize = 14.sp
                        )
                    }
                }
            }

            // Saturation Bar
            val satRatio = (pool.saturationPercent / 100.0).toFloat().coerceIn(0.03f, 1f)
            val satColor = when {
                pool.isDecommissioned -> FieryRed
                pool.saturationPercent >= 85.0 -> WhaleGold
                else -> MintlayerGreen
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(7.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(ObsidianBackground)
                ) {
                    Box(Modifier.weight(satRatio).fillMaxHeight().background(satColor))
                    if (1f - satRatio > 0.01f) {
                        Box(Modifier.weight((1f - satRatio).coerceAtLeast(0.01f)).fillMaxHeight())
                    }
                }

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = "Saturation: ${String.format(Locale.US, "%.1f%%", pool.saturationPercent)} (${formatPoolMlShort(pool.totalStakedMl)} ML / $${formatPoolMlShort(pool.totalStakedMl * spotPriceUsd)})",
                        color = TextPrimary,
                        fontFamily = RobotoMonoFontFamily,
                        fontSize = 14.sp,
                        softWrap = true
                    )
                    Text(
                        text = pool.delegatorCount?.let { "$it Delegations" } ?: "Tap to Load Delegations",
                        color = NeonCyan,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                }
            }

            // Operator Pledge, Delegated Balance, Margin Ratio & Cost/Block
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(ObsidianBackground)
                    .padding(8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "Operator Pledge: ${formatPoolMlShort(pool.operatorPledgeMl)} ML",
                    color = NeonCyan,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp
                )
                Text(
                    text = "Delegated: ${formatPoolMlShort(pool.delegatedBalanceMl)} ML",
                    color = MintlayerGreen,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp
                )
                Text(
                    text = "Margin: ${String.format(Locale.US, "%.1f%%", pool.marginPercent)} • Cost/Blk: ${String.format(Locale.US, "%.0f", pool.costPerBlockMl)} ML",
                    color = WhaleGold,
                    fontFamily = RobotoMonoFontFamily,
                    fontSize = 14.sp,
                    softWrap = true
                )
            }

            // Tap-to-Copy Bech32m Pool ID + Decommission Destination
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                TapToCopyIdentifier(
                    rawValue = pool.poolId,
                    prefixLabel = "POOL ID:",
                    copyLabel = "Staking Pool ID",
                    color = NeonCyan,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.testTag("copy_pool_status_id_${pool.poolId}")
                )
                TapToCopyIdentifier(
                    rawValue = pool.decommissionDestination,
                    prefixLabel = "DECOMM DEST:",
                    copyLabel = "Decommission Destination",
                    color = TextSecondary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.testTag("copy_pool_status_decomm_${pool.poolId}")
                )
            }

            // Action Buttons (>= 48dp touch target)
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (onCreateDelegation != null && !pool.isDecommissioned && pool.statusLabel != "DECOMMISSIONED") {
                    Surface(
                        color = MintlayerGreen.copy(alpha = 0.22f),
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, MintlayerGreen),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .clickable { onCreateDelegation() }
                            .testTag("create_delegation_btn_${pool.poolId}")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Savings,
                                contentDescription = "Create Delegation",
                                tint = MintlayerGreen,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "CREATE DELEGATION",
                                color = MintlayerGreen,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Black,
                                fontSize = 14.sp
                            )
                        }
                    }
                }

                Surface(
                    color = NeonCyan.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.7f)),
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .clickable { onInspectPool() }
                        .testTag("inspect_pool_btn_${pool.poolId}")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Key,
                            contentDescription = "Inspect VRF Key and Delegators",
                            tint = NeonCyan,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "INSPECT VRF & DELEGATORS",
                            color = NeonCyan,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        )
                    }
                }

                if (MintlayerNetwork.isMainnetAddress(pool.decommissionDestination)) {
                    Surface(
                        color = SurfaceDark,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, BorderSubtle),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .clickable { onTrackOperatorWallet() }
                            .testTag("track_pool_operator_btn_${pool.poolId}")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.AccountBalanceWallet,
                                contentDescription = "Track Operator Wallet",
                                tint = WhaleGold,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "OPERATOR WALLET",
                                color = WhaleGold,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp
                            )
                        }
                    }
                }

                onSelectForCalculator?.let { selectCalc ->
                    Surface(
                        color = if (isCalculatorSelected) MintlayerGreen.copy(alpha = 0.22f) else SurfaceDark,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, if (isCalculatorSelected) MintlayerGreen else BorderSubtle),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .clickable { selectCalc() }
                            .testTag("select_pool_calc_btn_${pool.poolId}")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Calculate,
                                contentDescription = "Simulate in Calculator",
                                tint = MintlayerGreen,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = if (isCalculatorSelected) "SELECTED IN CALC" else "USE IN CALCULATOR",
                                color = MintlayerGreen,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp
                            )
                        }
                    }
                }

                onToggleWatchPool?.let { toggleWatch ->
                    Surface(
                        color = if (isWatched) WhaleGold.copy(alpha = 0.22f) else SurfaceDark,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, if (isWatched) WhaleGold else BorderSubtle),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .clickable { toggleWatch() }
                            .testTag("watch_pool_alerts_btn_${pool.poolId}")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = if (isWatched) Icons.Default.NotificationsActive else Icons.Default.NotificationsNone,
                                contentDescription = if (isWatched) "Watching Pool Alerts" else "Watch Pool Alerts",
                                tint = if (isWatched) WhaleGold else TextSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = if (isWatched) "WATCHING POOL" else "WATCH ALERTS",
                                color = if (isWatched) WhaleGold else TextSecondary,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp
                            )
                        }
                    }
                }
            }
        }
    }
}

package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.AtomicSwapOrder
import com.example.data.model.BridgedEvmDexPoolSnapshot
import com.example.data.model.DexAndBridgeVenue
import com.example.data.model.MintlayerNetwork
import com.example.data.model.NetworkStakingStatusStats
import com.example.data.model.StakingPoolLeaderboardEntry
import com.example.data.model.WalletLabelType
import com.example.data.model.formatBech32mIdentifier
import com.example.ui.theme.*
import java.util.Locale
import kotlin.math.abs
import kotlin.math.pow

private fun formatCompactMlValue(value: Double): String {
    val absVal = abs(value)
    return when {
        absVal >= 1_000_000.0 -> String.format(Locale.US, "%.2fM", value / 1_000_000.0)
        absVal >= 1_000.0 -> String.format(Locale.US, "%.1fK", value / 1_000.0)
        else -> String.format(Locale.US, "%.1f", value)
    }
}

private fun formatWholeMl(value: Long): String {
    return String.format(Locale.US, "%,d", value)
}

private fun formatExactOrderQuantity(value: Double): String {
    val absVal = abs(value)
    return when {
        absVal == 0.0 -> "0"
        abs(value - value.toLong().toDouble()) < 1e-6 -> String.format(Locale.US, "%,d", value.toLong())
        absVal >= 1.0 -> String.format(Locale.US, "%,.4f", value).trimEnd('0').trimEnd('.')
        else -> String.format(Locale.US, "%.8f", value).trimEnd('0').trimEnd('.')
    }
}

private fun formatKpiMlAmount(value: Double): String {
    val absVal = abs(value)
    return when {
        absVal >= 10_000_000.0 -> String.format(Locale.US, "%.2fM", value / 1_000_000.0)
        absVal >= 100.0 -> {
            if (abs(value - value.toLong().toDouble()) < 1e-6) {
                String.format(Locale.US, "%,d", value.toLong())
            } else {
                String.format(Locale.US, "%,.2f", value).trimEnd('0').trimEnd('.')
            }
        }
        else -> String.format(Locale.US, "%.2f", value)
    }
}

private fun formatTokenCrossRate(rateMl: Double): String {
    val absRate = abs(rateMl)
    return when {
        absRate <= 0.0 -> "0"
        absRate >= 1.0 -> String.format(Locale.US, "%,.4f", rateMl).trimEnd('0').trimEnd('.')
        absRate >= 0.0001 -> String.format(Locale.US, "%.6f", rateMl).trimEnd('0').trimEnd('.')
        else -> String.format(Locale.US, "%.8f", rateMl)
    }
}

private fun formatUsdCrossRate(usdValue: Double): String {
    val absUsd = abs(usdValue)
    return when {
        absUsd <= 0.0 -> "$0.00"
        absUsd >= 1.0 -> String.format(Locale.US, "$%,.2f", usdValue)
        absUsd >= 0.01 -> String.format(Locale.US, "$%.4f", usdValue)
        else -> String.format(Locale.US, "$%.6f", usdValue)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BtcMlAtomicSwapRadarCard(
    orders: List<AtomicSwapOrder>,
    spotPriceUsd: Double,
    onInspectWallet: (String) -> Unit,
    minAmountMl: Double = 0.0,
    minAmountUsd: Double = 0.0,
    selectedWalletLabel: WalletLabelType? = null,
    selectedDexBridgeVenue: DexAndBridgeVenue? = null,
    onSelectDexBridgeVenue: ((DexAndBridgeVenue?) -> Unit)? = null,
    evmDexPools: List<BridgedEvmDexPoolSnapshot> = emptyList(),
    nowMs: Long = System.currentTimeMillis(),
    modifier: Modifier = Modifier
) {
    val spacing = currentCardSpacing()
    // Filters: ALL, ML_TO_TOKEN, TOKEN_TO_ML, REAL_HTLC
    var selectedFilter by remember { mutableStateOf("ALL") }

    val baseEligibleOrders = remember(
        orders,
        minAmountMl,
        minAmountUsd,
        selectedWalletLabel,
        selectedDexBridgeVenue,
        spotPriceUsd
    ) {
        orders.filter { order ->
            val matchesMinMl = minAmountMl <= 0.0 || order.mlAmount >= minAmountMl
            val matchesMinUsd = minAmountUsd <= 0.0 || (order.mlAmount * spotPriceUsd) >= minAmountUsd
            val matchesEntity = selectedWalletLabel == null || order.makerLabel == selectedWalletLabel
            val matchesDexBridge = selectedDexBridgeVenue == null || order.dexOrBridgeVenue == selectedDexBridgeVenue
            matchesMinMl && matchesMinUsd && matchesEntity && matchesDexBridge
        }
    }

    val allDexOrders = remember(baseEligibleOrders) {
        baseEligibleOrders.filter { !it.isRealHtlcContract }
    }
    val allRealHtlcs = remember(baseEligibleOrders) {
        baseEligibleOrders.filter { it.isRealHtlcContract }
    }
    val mlToTokenDexOrders = remember(allDexOrders) {
        allDexOrders.filter { it.giveAssetSymbol.equals("ML", ignoreCase = true) && !it.askAssetSymbol.equals("ML", ignoreCase = true) }
    }
    val tokenToMlDexOrders = remember(allDexOrders) {
        allDexOrders.filter { !it.giveAssetSymbol.equals("ML", ignoreCase = true) && it.askAssetSymbol.equals("ML", ignoreCase = true) }
    }

    val filteredDexOrders = remember(allDexOrders, mlToTokenDexOrders, tokenToMlDexOrders, selectedFilter) {
        when (selectedFilter) {
            "ML_TO_TOKEN" -> mlToTokenDexOrders
            "TOKEN_TO_ML" -> tokenToMlDexOrders
            "REAL_HTLC" -> emptyList()
            else -> allDexOrders
        }
    }
    val filteredRealHtlcs = remember(allRealHtlcs, selectedFilter) {
        when (selectedFilter) {
            "ALL", "REAL_HTLC" -> allRealHtlcs
            else -> emptyList()
        }
    }

    // KPI Metrics computed strictly from accurate currency-aware balances
    val kpiScopeOrders = remember(filteredDexOrders, filteredRealHtlcs, baseEligibleOrders, selectedFilter) {
        if (selectedFilter == "ALL") baseEligibleOrders else (filteredDexOrders + filteredRealHtlcs)
    }
    val totalLockedMl = remember(kpiScopeOrders) {
        kpiScopeOrders.sumOf { order ->
            when {
                order.lockedMlAmount > 0.0 -> order.lockedMlAmount
                order.giveAssetSymbol.equals("ML", ignoreCase = true) && order.giveAmount > 0.0 -> order.giveAmount
                else -> 0.0
            }
        }
    }
    val totalAskedMl = remember(kpiScopeOrders) {
        kpiScopeOrders.sumOf { order ->
            when {
                order.askedMlAmount > 0.0 -> order.askedMlAmount
                order.askAssetSymbol.equals("ML", ignoreCase = true) && order.askAmount > 0.0 -> order.askAmount
                else -> 0.0
            }
        }
    }
    val distinctTokenDescriptors = remember(baseEligibleOrders) {
        val bySymbol = LinkedHashMap<String, Triple<String, String, String>>()
        baseEligibleOrders.forEach { order ->
            val sym = order.counterTokenSymbol.takeIf { it.isNotBlank() }
                ?: order.giveAssetSymbol.takeIf { !it.equals("ML", ignoreCase = true) && !it.equals("HASHLOCK", ignoreCase = true) }
                ?: order.askAssetSymbol.takeIf { !it.equals("ML", ignoreCase = true) && !it.equals("HASHLOCK", ignoreCase = true) }
            if (!sym.isNullOrBlank()) {
                val tid = order.counterTokenId.ifBlank {
                    if (!order.giveAssetSymbol.equals("ML", ignoreCase = true)) order.giveTokenId else order.askTokenId
                }
                val icon = order.counterTokenIconUrl.ifBlank {
                    if (!order.giveAssetSymbol.equals("ML", ignoreCase = true)) order.giveIconUrl else order.askIconUrl
                }
                val existing = bySymbol[sym]
                if (existing == null || (existing.third.isBlank() && icon.isNotBlank())) {
                    bySymbol[sym] = Triple(sym, tid, icon)
                }
            }
        }
        bySymbol.values.toList()
    }
    val distinctTokenTickers = remember(distinctTokenDescriptors) {
        distinctTokenDescriptors.map { it.first }
    }
    val distinctTokenTickersLabel = remember(distinctTokenTickers) {
        if (distinctTokenTickers.isEmpty()) "NONE" else distinctTokenTickers.joinToString(" \u2022 ")
    }
    val openDexCount = remember(allDexOrders) {
        allDexOrders.count { it.htlcState != "CONCLUDED / FILLED" }
    }
    val openRealHtlcCount = remember(allRealHtlcs) {
        allRealHtlcs.count { it.fillPercent < 100 && it.htlcState != "CLAIMED / REFUNDED" }
    }

    Surface(
        color = SurfaceElevated,
        shape = AppThemeFlushCardShape,
        border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.35f)),
        modifier = modifier
            .fillMaxWidth()
            .appThemeTactileSurface(shape = AppThemeFlushCardShape)
            .testTag("btc_ml_atomic_swap_radar_card")
    ) {
        Column(
            modifier = Modifier.padding(spacing.cardInternalPadding),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Header with unrestricted multi-line description
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(end = 6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.SwapHoriz,
                        contentDescription = "On-Chain DEX Order Book and Real HTLC Swap Radar",
                        tint = NeonCyan,
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text(
                            text = "ON-CHAIN DEX ORDER BOOK & HTLC SWAP RADAR",
                            color = TextPrimary,
                            fontSize = 14.5.sp,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 0.5.sp,
                            softWrap = true
                        )
                        Text(
                            text = "Live Mintlayer Native DEX Orders (mordr1... ML \u2194 MLS-01 Tokens) & Real On-Chain HTLC UTXO Contracts \u2022 ML Spot $${String.format(Locale.US, "%.4f", spotPriceUsd)}",
                            color = TextSecondary,
                            fontSize = 14.sp,
                            softWrap = true
                        )
                    }
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Surface(
                        color = NeonCyan.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(6.dp),
                        border = BorderStroke(0.5.dp, NeonCyan.copy(alpha = 0.5f))
                    ) {
                        Text(
                            text = "$openDexCount DEX ORDERS",
                            color = NeonCyan,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.ExtraBold,
                            fontFamily = RobotoMonoFontFamily,
                            softWrap = true,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                    Surface(
                        color = PurpleAccent.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(6.dp),
                        border = BorderStroke(0.5.dp, PurpleAccent.copy(alpha = 0.55f))
                    ) {
                        Text(
                            text = "$openRealHtlcCount REAL HTLCs",
                            color = PurpleAccent,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.ExtraBold,
                            fontFamily = RobotoMonoFontFamily,
                            softWrap = true,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                    Surface(
                        color = MintlayerGreen.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(6.dp),
                        border = BorderStroke(0.5.dp, MintlayerGreen.copy(alpha = 0.55f))
                    ) {
                        Text(
                            text = "${evmDexPools.size} EVM POOLS",
                            color = MintlayerGreen,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.ExtraBold,
                            fontFamily = RobotoMonoFontFamily,
                            softWrap = true,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            if (onSelectDexBridgeVenue != null) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val allSelected = selectedDexBridgeVenue == null
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (allSelected) NeonCyan.copy(alpha = 0.2f) else SurfaceDark)
                            .border(
                                1.dp,
                                if (allSelected) NeonCyan else BorderSubtle,
                                RoundedCornerShape(8.dp)
                            )
                            .clickable { onSelectDexBridgeVenue(null) }
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                            .testTag("swap_tab_dex_bridge_ALL")
                    ) {
                        Text(
                            text = "ALL DEXs & BRIDGES",
                            color = if (allSelected) NeonCyan else TextPrimary,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            softWrap = true
                        )
                    }
                    DexAndBridgeVenue.entries.forEach { venue ->
                        val isSel = selectedDexBridgeVenue == venue
                        val c = Color(venue.colorHex)
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (isSel) c.copy(alpha = 0.2f) else SurfaceDark)
                                .border(
                                    1.dp,
                                    if (isSel) c else BorderSubtle,
                                    RoundedCornerShape(8.dp)
                                )
                                .clickable { onSelectDexBridgeVenue(if (isSel) null else venue) }
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                                .testTag("swap_tab_dex_bridge_${venue.name}")
                        ) {
                            Text(
                                text = venue.shortName,
                                color = if (isSel) c else TextPrimary,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                softWrap = true
                            )
                        }
                    }
                }
            }

            // Adaptive Top KPI Strip: Locked ML, Asked ML, and Exact MLS-01 Token Tickers
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val isUltraCompact = maxWidth < 340.dp
                if (isUltraCompact) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            SwapMetricBox(
                                label = "LOCKED ML",
                                value = "${formatKpiMlAmount(totalLockedMl)} ML",
                                subValue = "${formatUsdCrossRate(totalLockedMl * spotPriceUsd)} escrowed",
                                color = NeonCyan,
                                leadingIcon = {
                                    CoinOrTokenIcon(
                                        symbol = "ML",
                                        size = 16.dp,
                                        testTag = "kpi_locked_ml_icon"
                                    )
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("kpi_locked_ml_box")
                            )
                            SwapMetricBox(
                                label = "ASKED ML",
                                value = "${formatKpiMlAmount(totalAskedMl)} ML",
                                subValue = "$openDexCount mordr1 orders",
                                color = WhaleGold,
                                leadingIcon = {
                                    CoinOrTokenIcon(
                                        symbol = "ML",
                                        size = 16.dp,
                                        testTag = "kpi_asked_ml_icon"
                                    )
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("kpi_asked_ml_box")
                            )
                        }
                        SwapMetricBox(
                            label = "MLS-01 TOKENS",
                            value = distinctTokenTickersLabel,
                            subValue = "${distinctTokenTickers.size} active tickers \u2022 $openRealHtlcCount HTLCs",
                            color = MintlayerGreen,
                            leadingIcon = if (distinctTokenDescriptors.isNotEmpty()) {
                                {
                                    TokenTickerIconStack(
                                        tokens = distinctTokenDescriptors,
                                        iconSize = 16.dp,
                                        maxVisible = 3,
                                        modifier = Modifier.testTag("kpi_mls01_token_icons")
                                    )
                                }
                            } else null,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("kpi_mls01_tokens_box")
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SwapMetricBox(
                            label = "LOCKED ML",
                            value = "${formatKpiMlAmount(totalLockedMl)} ML",
                            subValue = "${formatUsdCrossRate(totalLockedMl * spotPriceUsd)} escrowed",
                            color = NeonCyan,
                            leadingIcon = {
                                CoinOrTokenIcon(
                                    symbol = "ML",
                                    size = 16.dp,
                                    testTag = "kpi_locked_ml_icon"
                                )
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("kpi_locked_ml_box")
                        )
                        SwapMetricBox(
                            label = "ASKED ML",
                            value = "${formatKpiMlAmount(totalAskedMl)} ML",
                            subValue = "$openDexCount mordr1 orders",
                            color = WhaleGold,
                            leadingIcon = {
                                CoinOrTokenIcon(
                                    symbol = "ML",
                                    size = 16.dp,
                                    testTag = "kpi_asked_ml_icon"
                                )
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("kpi_asked_ml_box")
                        )
                        SwapMetricBox(
                            label = "MLS-01 TOKENS",
                            value = distinctTokenTickersLabel,
                            subValue = "${distinctTokenTickers.size} tickers \u2022 $openRealHtlcCount HTLCs",
                            color = MintlayerGreen,
                            leadingIcon = if (distinctTokenDescriptors.isNotEmpty()) {
                                {
                                    TokenTickerIconStack(
                                        tokens = distinctTokenDescriptors,
                                        iconSize = 16.dp,
                                        maxVisible = 3,
                                        modifier = Modifier.testTag("kpi_mls01_token_icons")
                                    )
                                }
                            } else null,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("kpi_mls01_tokens_box")
                        )
                    }
                }
            }

            if (orders.isEmpty()) {
                Surface(
                    color = SurfaceDark,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, BorderSubtle),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("atomic_swap_live_empty_state")
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "LIVE MAINNET /api/v2/order SYNCED \u2022 0 OPEN ORDERS & 0 HTLCs",
                            color = NeonCyan,
                            fontSize = 14.sp,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            softWrap = true
                        )
                        Text(
                            text = "Mintlayer Mainnet Indexer (/api/v2/order & /api/v2/transaction) currently reports 0 open mordr1 DEX orders and 0 active Htlc UTXO contracts. Zero simulated contracts are injected.",
                            color = TextSecondary,
                            fontSize = 14.sp,
                            softWrap = true
                        )
                    }
                }
            } else {
                // Visual Order-Book Depth Split (ML -> Token Offers vs Token -> ML Asks)
                if (allDexOrders.isNotEmpty()) {
                    HtlcOrderBookDepthLadder(
                        orders = filteredDexOrders.ifEmpty { allDexOrders },
                        spotPriceUsd = spotPriceUsd,
                        onInspectWallet = onInspectWallet
                    )
                }

                // Horizontally Scrollable Filter Chip Strip (48dp touch targets, >= 13sp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val filters = listOf(
                        "ALL" to "ALL (${baseEligibleOrders.size})",
                        "ML_TO_TOKEN" to "ML \u2192 TOKEN (${mlToTokenDexOrders.size})",
                        "TOKEN_TO_ML" to "TOKEN \u2192 ML (${tokenToMlDexOrders.size})",
                        "REAL_HTLC" to "REAL HTLCs (${allRealHtlcs.size})"
                    )
                    filters.forEach { (key, label) ->
                        val isSelected = selectedFilter == key
                        val chipAccent = if (key == "REAL_HTLC") PurpleAccent else NeonCyan
                        Surface(
                            color = if (isSelected) chipAccent.copy(alpha = 0.2f) else SurfaceDark,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(
                                1.dp,
                                if (isSelected) chipAccent else BorderSubtle
                            ),
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .clickable { selectedFilter = key }
                                .testTag("atomic_swap_filter_$key")
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = label,
                                    color = if (isSelected) chipAccent else TextSecondary,
                                    fontSize = 14.sp,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.SemiBold,
                                    softWrap = true
                                )
                            }
                        }
                    }
                }

                // SECTION A: Live On-Chain DEX Orders (mordr1...)
                if (selectedFilter != "REAL_HTLC") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("dex_orders_section"),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            color = ObsidianBackground.copy(alpha = 0.85f),
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(0.5.dp, NeonCyan.copy(alpha = 0.45f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = "SECTION A \u2022 NATIVE ON-CHAIN DEX ORDERS (mordr1)",
                                    color = NeonCyan,
                                    fontSize = 14.sp,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Black,
                                    softWrap = true
                                )
                                Text(
                                    text = "Protocol-native Mintlayer Orders V2 trading Coin (ML) \u2194 MLS-01 tokens via GET /api/v2/order with exact per-token decimal scaling.",
                                    color = TextSecondary,
                                    fontSize = 14.sp,
                                    softWrap = true
                                )
                            }
                        }

                        if (filteredDexOrders.isEmpty()) {
                            Surface(
                                color = SurfaceDark,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, BorderSubtle),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "0 open mordr1 DEX orders match the active filter.",
                                    color = TextSecondary,
                                    fontSize = 14.sp,
                                    softWrap = true,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        } else {
                            filteredDexOrders.forEach { order ->
                                DexOrderCardRow(
                                    order = order,
                                    spotPriceUsd = spotPriceUsd,
                                    nowMs = nowMs,
                                    onInspectWallet = onInspectWallet
                                )
                            }
                        }
                    }
                }

                // SECTION B: Real On-Chain HTLC Atomic Swap UTXO Contracts
                if (selectedFilter == "ALL" || selectedFilter == "REAL_HTLC") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("real_htlc_contracts_section"),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            color = ObsidianBackground.copy(alpha = 0.85f),
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(0.5.dp, PurpleAccent.copy(alpha = 0.5f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = "SECTION B \u2022 REAL ON-CHAIN HTLC ATOMIC SWAPS (Htlc UTXOs)",
                                    color = PurpleAccent,
                                    fontSize = 14.sp,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Black,
                                    softWrap = true
                                )
                                Text(
                                    text = "Cryptographic Hash-Time-Locked Contract (\"type\": \"Htlc\") UTXOs scanned directly from live Mintlayer Mainnet transactions.",
                                    color = TextSecondary,
                                    fontSize = 14.sp,
                                    softWrap = true
                                )
                            }
                        }

                        if (filteredRealHtlcs.isEmpty()) {
                            Surface(
                                color = SurfaceDark,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, PurpleAccent.copy(alpha = 0.35f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("real_htlc_zero_state_card")
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = "0 ACTIVE MAINNET HTLC UTXO CONTRACTS",
                                        color = PurpleAccent,
                                        fontSize = 14.sp,
                                        fontFamily = RobotoMonoFontFamily,
                                        fontWeight = FontWeight.ExtraBold,
                                        softWrap = true
                                    )
                                    Text(
                                        text = "Live Mainnet transaction scan (/api/v2/transaction) currently detects 0 open \"Htlc\" UTXO outputs. Native mordr1 MLS-01 token orders are isolated in Section A above and never misreported as locked BTC.",
                                        color = TextSecondary,
                                        fontSize = 14.sp,
                                        softWrap = true
                                    )
                                }
                            }
                        } else {
                            filteredRealHtlcs.forEach { htlcOrder ->
                                RealHtlcContractRow(
                                    order = htlcOrder,
                                    spotPriceUsd = spotPriceUsd,
                                    nowMs = nowMs,
                                    onInspectWallet = onInspectWallet
                                )
                            }
                        }
                    }
                }

                // SECTION C: Cross-Chain Bridges & Verified EVM DEX Pools (DexScreener + Mainnet Indexer)
                if (selectedDexBridgeVenue == null ||
                    selectedDexBridgeVenue == DexAndBridgeVenue.EVM_BRIDGE_DEX ||
                    selectedDexBridgeVenue == DexAndBridgeVenue.ZK_THUNDER_BRIDGE
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("section_c_cross_chain_bridges"),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            color = MintlayerGreen.copy(alpha = 0.10f),
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, MintlayerGreen.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = "SECTION C \u2022 CROSS-CHAIN BRIDGES & ACTIVE EVM DEX POOLS",
                                    color = MintlayerGreen,
                                    fontSize = 14.sp,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Black,
                                    softWrap = true
                                )
                                Text(
                                    text = "Live DexScreener bridged ML pools & ZK Thunder L3 anchors (closed legacy ERC-20 0x0599...4Cc6 strictly excluded).",
                                    color = TextSecondary,
                                    fontSize = 14.sp,
                                    softWrap = true
                                )
                            }
                        }

                        if (evmDexPools.isEmpty()) {
                            Surface(
                                color = SurfaceDark,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.32f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("evm_pools_zero_state_card")
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = "0 ACTIVE BRIDGED EVM DEX POOLS (LEGACY ERC-20 EXCLUDED)",
                                        color = NeonCyan,
                                        fontSize = 14.sp,
                                        fontFamily = RobotoMonoFontFamily,
                                        fontWeight = FontWeight.ExtraBold,
                                        softWrap = true
                                    )
                                    Text(
                                        text = "Live DexScreener scan shows 0 active non-deprecated bridged EVM pools above liquidity floor. On-chain MLS-01 Mint/Burn & ZK Thunder L3 bridge transfers stream in real time.",
                                        color = TextSecondary,
                                        fontSize = 14.sp,
                                        softWrap = true
                                    )
                                }
                            }
                        } else {
                            evmDexPools.forEach { pool ->
                                Surface(
                                    color = SurfaceDark,
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.45f)),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("evm_dex_pool_row_${pool.pairAddress}")
                                ) {
                                    Column(
                                        modifier = Modifier.padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        FlowRow(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Text(
                                                text = "${pool.displayName} \u2022 ${pool.pairLabel}",
                                                color = TextPrimary,
                                                fontSize = 14.sp,
                                                fontFamily = RobotoMonoFontFamily,
                                                fontWeight = FontWeight.ExtraBold,
                                                softWrap = true
                                            )
                                            Text(
                                                text = formatUsdCrossRate(pool.priceUsd),
                                                color = MintlayerGreen,
                                                fontSize = 14.sp,
                                                fontFamily = RobotoMonoFontFamily,
                                                fontWeight = FontWeight.Bold,
                                                softWrap = true
                                            )
                                        }
                                        FlowRow(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Text(
                                                text = "Liq $${String.format(Locale.US, "%,.0f", pool.liquidityUsd)} \u2022 24h Vol $${String.format(Locale.US, "%,.0f", pool.volume24hUsd)}",
                                                color = TextSecondary,
                                                fontSize = 14.sp,
                                                fontFamily = RobotoMonoFontFamily,
                                                softWrap = true
                                            )
                                            Text(
                                                text = "24h Swaps: ${pool.buys24h}B / ${pool.sells24h}S",
                                                color = NeonCyan,
                                                fontSize = 14.sp,
                                                fontFamily = RobotoMonoFontFamily,
                                                fontWeight = FontWeight.Bold,
                                                softWrap = true
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HtlcOrderBookDepthLadder(
    orders: List<AtomicSwapOrder>,
    spotPriceUsd: Double,
    onInspectWallet: (String) -> Unit
) {
    val mlToTokenOffers = remember(orders) {
        orders.filter {
            !it.isRealHtlcContract &&
                it.giveAssetSymbol.equals("ML", ignoreCase = true) &&
                !it.askAssetSymbol.equals("ML", ignoreCase = true)
        }.sortedByDescending { it.lockedMlAmount.coerceAtLeast(it.giveAmount) }
    }
    val tokenToMlAsks = remember(orders) {
        orders.filter {
            !it.isRealHtlcContract &&
                !it.giveAssetSymbol.equals("ML", ignoreCase = true) &&
                it.askAssetSymbol.equals("ML", ignoreCase = true)
        }.sortedByDescending { it.askedMlAmount.coerceAtLeast(it.askAmount) }
    }

    val totalLockedSideMl = remember(mlToTokenOffers) {
        mlToTokenOffers.sumOf { it.lockedMlAmount.coerceAtLeast(it.giveAmount) }
    }
    val totalAskedSideMl = remember(tokenToMlAsks) {
        tokenToMlAsks.sumOf { it.askedMlAmount.coerceAtLeast(it.askAmount) }
    }
    val maxLockedOrderMl = remember(mlToTokenOffers) {
        mlToTokenOffers.maxOfOrNull { it.lockedMlAmount.coerceAtLeast(it.giveAmount) }?.coerceAtLeast(1.0) ?: 1.0
    }
    val maxAskedOrderMl = remember(tokenToMlAsks) {
        tokenToMlAsks.maxOfOrNull { it.askedMlAmount.coerceAtLeast(it.askAmount) }?.coerceAtLeast(1.0) ?: 1.0
    }
    val lockedBarWeight = remember(mlToTokenOffers, tokenToMlAsks) {
        val totalCount = (mlToTokenOffers.size + tokenToMlAsks.size).coerceAtLeast(1)
        ((mlToTokenOffers.size.toDouble() / totalCount.toDouble()) * 100.0).toInt().coerceIn(10, 90)
    }

    Surface(
        color = SurfaceDark,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, BorderSubtle),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("htlc_order_book_depth_ladder")
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Column(modifier = Modifier.padding(end = 6.dp)) {
                    Text(
                        text = "ON-CHAIN ORDER-BOOK DEPTH SPLIT (ML \u2194 MLS-01)",
                        color = NeonCyan,
                        fontSize = 14.sp,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Black,
                        softWrap = true
                    )
                    Text(
                        text = "Left: makers locking real ML to buy MLS-01 tokens. Right: makers locking MLS-01 tokens to ask for ML ($${String.format(Locale.US, "%.4f", spotPriceUsd)}/ML). Tap any tier to inspect its maker wallet.",
                        color = TextSecondary,
                        fontSize = 14.sp,
                        softWrap = true
                    )
                }
                Surface(
                    color = ObsidianBackground,
                    shape = RoundedCornerShape(6.dp),
                    border = BorderStroke(0.5.dp, NeonCyan.copy(alpha = 0.5f))
                ) {
                    Text(
                        text = "LOCKED ${formatKpiMlAmount(totalLockedSideMl)} ML / ASKED ${formatKpiMlAmount(totalAskedSideMl)} ML",
                        color = NeonCyan,
                        fontSize = 14.sp,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        softWrap = true,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp)
                    )
                }
            }

            // Proportional Order Count Split Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(ObsidianBackground)
            ) {
                Box(
                    modifier = Modifier
                        .weight(lockedBarWeight.toFloat())
                        .fillMaxHeight()
                        .background(MintlayerGreen)
                )
                Box(
                    modifier = Modifier
                        .weight((100 - lockedBarWeight).toFloat())
                        .fillMaxHeight()
                        .background(WhaleGold)
                )
            }

            // Responsive Dual-Sided Depth Columns (stacks cleanly on narrow < 360dp phones)
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val stackVertically = maxWidth < 360.dp
                if (stackVertically) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        DepthSideColumn(
                            headerText = "ML \u2192 TOKEN OFFERS (${formatKpiMlAmount(totalLockedSideMl)} ML LOCKED)",
                            accentColor = MintlayerGreen,
                            orders = mlToTokenOffers,
                            maxOrderMl = maxLockedOrderMl,
                            isLockedMlSide = true,
                            onInspectWallet = onInspectWallet,
                            modifier = Modifier.fillMaxWidth()
                        )
                        DepthSideColumn(
                            headerText = "TOKEN \u2192 ML ASKS (${formatKpiMlAmount(totalAskedSideMl)} ML ASKED)",
                            accentColor = WhaleGold,
                            orders = tokenToMlAsks,
                            maxOrderMl = maxAskedOrderMl,
                            isLockedMlSide = false,
                            onInspectWallet = onInspectWallet,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        DepthSideColumn(
                            headerText = "ML \u2192 TOKEN (${formatKpiMlAmount(totalLockedSideMl)} ML)",
                            accentColor = MintlayerGreen,
                            orders = mlToTokenOffers,
                            maxOrderMl = maxLockedOrderMl,
                            isLockedMlSide = true,
                            onInspectWallet = onInspectWallet,
                            modifier = Modifier.weight(1f)
                        )
                        DepthSideColumn(
                            headerText = "TOKEN \u2192 ML (${formatKpiMlAmount(totalAskedSideMl)} ML)",
                            accentColor = WhaleGold,
                            orders = tokenToMlAsks,
                            maxOrderMl = maxAskedOrderMl,
                            isLockedMlSide = false,
                            onInspectWallet = onInspectWallet,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DepthSideColumn(
    headerText: String,
    accentColor: Color,
    orders: List<AtomicSwapOrder>,
    maxOrderMl: Double,
    isLockedMlSide: Boolean,
    onInspectWallet: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Text(
            text = headerText,
            color = accentColor,
            fontSize = 14.sp,
            fontFamily = RobotoMonoFontFamily,
            fontWeight = FontWeight.ExtraBold,
            softWrap = true
        )
        if (orders.isEmpty()) {
            Text(
                text = "0 open orders on this side",
                color = TextMuted,
                fontSize = 14.sp,
                softWrap = true
            )
        } else {
            orders.forEach { item ->
                val mlRef = if (isLockedMlSide) {
                    item.lockedMlAmount.coerceAtLeast(item.giveAmount)
                } else {
                    item.askedMlAmount.coerceAtLeast(item.askAmount)
                }
                val depthFraction = (mlRef / maxOrderMl).toFloat().coerceIn(0.15f, 1f)
                val tokenTicker = item.counterTokenSymbol.ifBlank {
                    if (isLockedMlSide) item.askAssetSymbol else item.giveAssetSymbol
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(ObsidianBackground)
                        .border(0.5.dp, accentColor.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
                        .clickable { onInspectWallet(item.makerWallet) }
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(depthFraction)
                            .matchParentSize()
                            .background(accentColor.copy(alpha = 0.14f))
                    )
                    Column(
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            AssetPairIconBadge(
                                primarySymbol = item.giveAssetSymbol,
                                secondarySymbol = item.askAssetSymbol,
                                primaryTokenId = item.giveTokenId,
                                secondaryTokenId = item.askTokenId,
                                primaryIconUrl = item.giveIconUrl,
                                secondaryIconUrl = item.askIconUrl,
                                iconSize = 16.dp
                            )
                            Text(
                                text = "${formatExactOrderQuantity(item.giveAmount)} ${item.giveAssetSymbol} \u2192 ${formatExactOrderQuantity(item.askAmount)} ${item.askAssetSymbol}",
                                color = TextPrimary,
                                fontSize = 14.sp,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                softWrap = true
                            )
                        }
                        if (item.impliedMlPerToken > 0.0) {
                            Text(
                                text = "Rate: ${formatTokenCrossRate(item.impliedMlPerToken)} ML/$tokenTicker",
                                color = accentColor,
                                fontSize = 14.sp,
                                fontFamily = RobotoMonoFontFamily,
                                softWrap = true
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SwapMetricBox(
    label: String,
    value: String,
    subValue: String,
    color: Color,
    leadingIcon: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Surface(
        color = SurfaceDark,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(0.5.dp, color.copy(alpha = 0.35f)),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                leadingIcon?.invoke()
                Text(
                    text = label,
                    color = TextMuted,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    softWrap = true
                )
            }
            Text(
                text = value,
                color = color,
                fontSize = 14.sp,
                fontWeight = FontWeight.Black,
                fontFamily = RobotoMonoFontFamily,
                softWrap = true
            )
            Text(
                text = subValue,
                color = TextSecondary,
                fontSize = 14.sp,
                softWrap = true
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DexOrderCardRow(
    order: AtomicSwapOrder,
    spotPriceUsd: Double,
    nowMs: Long,
    onInspectWallet: (String) -> Unit
) {
    val isLockingMl = order.giveAssetSymbol.equals("ML", ignoreCase = true)
    val directionColor = if (isLockingMl) MintlayerGreen else WhaleGold
    val tokenTicker = order.counterTokenSymbol.ifBlank {
        if (isLockingMl) order.askAssetSymbol else order.giveAssetSymbol
    }
    val tokenBech32Id = order.counterTokenId.ifBlank { order.btcHtlcScriptAddress }

    Surface(
        color = SurfaceDark,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, directionColor.copy(alpha = 0.35f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("atomic_swap_order_${order.id}")
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // Top Row: Multi-line Wrapping Direction Pill + Status + Live Age + Escrow Summary
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Surface(
                        color = directionColor.copy(alpha = 0.18f),
                        shape = RoundedCornerShape(6.dp),
                        border = BorderStroke(0.5.dp, directionColor.copy(alpha = 0.6f))
                    ) {
                        Text(
                            text = order.direction,
                            color = directionColor,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Black,
                            fontFamily = RobotoMonoFontFamily,
                            softWrap = true,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                    Surface(
                        color = NeonCyan.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = order.htlcState,
                            color = NeonCyan,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = RobotoMonoFontFamily,
                            softWrap = true,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                    Text(
                        text = formatTimeAgo(order.timestamp, nowMs),
                        color = TextMuted,
                        fontSize = 14.sp,
                        fontFamily = RobotoMonoFontFamily,
                        softWrap = true,
                        modifier = Modifier.padding(vertical = 3.dp)
                    )
                }
                Text(
                    text = if (isLockingMl) {
                        "ESCROWED: ${formatExactOrderQuantity(order.lockedMlAmount.coerceAtLeast(order.giveAmount))} ML"
                    } else {
                        "ASKING: ${formatExactOrderQuantity(order.askedMlAmount.coerceAtLeast(order.askAmount))} ML"
                    },
                    color = directionColor,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.ExtraBold,
                    fontFamily = RobotoMonoFontFamily,
                    softWrap = true
                )
            }

            // Middle Row: Exact Give -> Ask Quantities, Asset Pair Icons & Token Cross-Rate
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    AssetPairIconBadge(
                        primarySymbol = order.giveAssetSymbol,
                        secondarySymbol = order.askAssetSymbol,
                        primaryTokenId = order.giveTokenId,
                        secondaryTokenId = order.askTokenId,
                        primaryIconUrl = order.giveIconUrl,
                        secondaryIconUrl = order.askIconUrl,
                        iconSize = 22.dp,
                        modifier = Modifier.testTag("dex_order_pair_icon_${order.id}")
                    )
                    Text(
                        text = "GIVE ${formatExactOrderQuantity(order.giveAmount)} ${order.giveAssetSymbol} \u2192 ASK ${formatExactOrderQuantity(order.askAmount)} ${order.askAssetSymbol}",
                        color = TextPrimary,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.Black,
                        fontFamily = RobotoMonoFontFamily,
                        softWrap = true
                    )
                }
                val crossRateUsd = if (order.impliedTokenUsdPrice > 0.0) {
                    order.impliedTokenUsdPrice
                } else {
                    order.impliedMlPerToken * spotPriceUsd
                }
                val rateLine = if (order.impliedMlPerToken > 0.0 && tokenTicker.isNotBlank()) {
                    "Implied Price: 1 $tokenTicker = ${formatTokenCrossRate(order.impliedMlPerToken)} ML (${formatUsdCrossRate(crossRateUsd)}) \u2022 Decimals: ${order.counterTokenDecimals}"
                } else {
                    "On-Chain Order V2 Contract \u2022 Token Decimals: ${order.counterTokenDecimals}"
                }
                Text(
                    text = rateLine,
                    color = TextSecondary,
                    fontSize = 14.sp,
                    softWrap = true
                )
                if (order.initiallyGivenAmount > order.giveAmount + 1e-9) {
                    Text(
                        text = "Initial Offer: ${formatExactOrderQuantity(order.initiallyGivenAmount)} ${order.giveAssetSymbol} for ${formatExactOrderQuantity(order.initiallyAskedAmount)} ${order.askAssetSymbol}",
                        color = NeonCyan,
                        fontSize = 14.sp,
                        fontFamily = RobotoMonoFontFamily,
                        softWrap = true
                    )
                }
            }

            // Fill Progress Bar
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                val formattedFill = if (order.fillProgressPercent > 0.0 && order.fillProgressPercent < 100.0) {
                    String.format(Locale.US, "%.2f%%", order.fillProgressPercent).trimEnd('0').trimEnd('.') + "%"
                } else {
                    "${order.fillPercent}%"
                }
                // Fix double % if trimEnd didn't strip anything:
                val cleanFillText = formattedFill.replace("%%", "%")
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "Order Fill Progress: $cleanFillText",
                        color = TextSecondary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        softWrap = true
                    )
                    Text(
                        text = "MAINNET API v2 VERIFIED",
                        color = MintlayerGreen,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = RobotoMonoFontFamily,
                        softWrap = true
                    )
                }
                LinearProgressIndicator(
                    progress = { (order.fillProgressPercent.toFloat() / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp)),
                    color = directionColor,
                    trackColor = ObsidianBackground
                )
            }

            // Horizontally Scrollable Tap-to-Copy Bech32m Order ID + MLS-01 Token ID
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                TapToCopyIdentifier(
                    rawValue = order.orderIdBech32,
                    prefixLabel = "ORDER ID:",
                    copyLabel = "On-Chain DEX Order ID",
                    color = NeonCyan,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.testTag("copy_swap_order_id_${order.id}")
                )
                if (tokenBech32Id.isNotBlank()) {
                    TapToCopyIdentifier(
                        rawValue = tokenBech32Id,
                        prefixLabel = "TOKEN ID ($tokenTicker):",
                        copyLabel = "MLS-01 Token ID",
                        color = WhaleGold,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.testTag("copy_swap_token_id_${order.id}")
                    )
                }
            }

            // Horizontally Scrollable Tap-to-Copy Maker Wallet + 1-Tap Dossier Button (48dp touch target)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TapToCopyIdentifier(
                    rawValue = order.makerWallet,
                    prefixLabel = "${order.makerLabel.shortLabel}:",
                    prefixColor = TextSecondary,
                    copyLabel = "Maker Conclude Destination",
                    color = TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    fillWidth = false,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("copy_swap_maker_wallet_${order.id}")
                )
                Spacer(modifier = Modifier.width(8.dp))
                Surface(
                    color = NeonCyan.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(6.dp),
                    border = BorderStroke(0.5.dp, NeonCyan.copy(alpha = 0.6f)),
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .clickable { onInspectWallet(order.makerWallet) }
                        .testTag("inspect_swap_maker_${order.id}")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.AccountBalanceWallet,
                            contentDescription = "Inspect Maker Wallet",
                            tint = NeonCyan,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = "DOSSIER",
                            color = NeonCyan,
                            fontSize = 14.sp,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RealHtlcContractRow(
    order: AtomicSwapOrder,
    spotPriceUsd: Double,
    nowMs: Long,
    onInspectWallet: (String) -> Unit
) {
    Surface(
        color = SurfaceDark,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, PurpleAccent.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("atomic_swap_order_${order.id}")
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Surface(
                        color = PurpleAccent.copy(alpha = 0.18f),
                        shape = RoundedCornerShape(6.dp),
                        border = BorderStroke(0.5.dp, PurpleAccent.copy(alpha = 0.65f))
                    ) {
                        Text(
                            text = order.direction,
                            color = PurpleAccent,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Black,
                            fontFamily = RobotoMonoFontFamily,
                            softWrap = true,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                    Surface(
                        color = MintlayerGreen.copy(alpha = 0.15f),
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = order.htlcState,
                            color = MintlayerGreen,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = RobotoMonoFontFamily,
                            softWrap = true,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                    Text(
                        text = formatTimeAgo(order.timestamp, nowMs),
                        color = TextMuted,
                        fontSize = 14.sp,
                        fontFamily = RobotoMonoFontFamily,
                        softWrap = true,
                        modifier = Modifier.padding(vertical = 3.dp)
                    )
                }
                if (order.giveAssetSymbol.equals("ML", ignoreCase = true)) {
                    Text(
                        text = formatUsdCrossRate(order.giveAmount * spotPriceUsd),
                        color = NeonCyan,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.ExtraBold,
                        fontFamily = RobotoMonoFontFamily,
                        softWrap = true
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                CoinOrTokenIcon(
                    symbol = order.giveAssetSymbol,
                    tokenId = order.giveTokenId,
                    iconUrl = order.giveIconUrl,
                    size = 22.dp,
                    testTag = "htlc_asset_icon_${order.id}"
                )
                Text(
                    text = "ESCROWED: ${formatExactOrderQuantity(order.giveAmount)} ${order.giveAssetSymbol}",
                    color = TextPrimary,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.Black,
                    fontFamily = RobotoMonoFontFamily,
                    softWrap = true
                )
            }
            Text(
                text = "Refund Timelock: ${order.htlcTimelockSummary.ifBlank { "${order.timelockBlocksRemaining} blocks" }}",
                color = TextSecondary,
                fontSize = 14.sp,
                softWrap = true
            )

            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                TapToCopyIdentifier(
                    rawValue = order.orderIdBech32,
                    prefixLabel = "HTLC OUTPOINT:",
                    copyLabel = "HTLC Transaction Outpoint",
                    color = PurpleAccent,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.testTag("copy_swap_order_id_${order.id}")
                )
                if (order.htlcSecretHash.isNotBlank()) {
                    TapToCopyIdentifier(
                        rawValue = order.htlcSecretHash,
                        prefixLabel = "SECRET HASH:",
                        copyLabel = "HTLC Secret Hash",
                        color = WhaleGold,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.testTag("copy_htlc_secret_hash_${order.id}")
                    )
                }
                if (order.htlcSpendDestination.isNotBlank()) {
                    TapToCopyIdentifier(
                        rawValue = order.htlcSpendDestination,
                        prefixLabel = "SPEND KEY:",
                        copyLabel = "HTLC Spend Destination",
                        color = MintlayerGreen,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.testTag("copy_htlc_spend_key_${order.id}")
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TapToCopyIdentifier(
                    rawValue = order.htlcRefundDestination.ifBlank { order.makerWallet },
                    prefixLabel = "REFUND KEY:",
                    prefixColor = TextSecondary,
                    copyLabel = "HTLC Refund Destination",
                    color = TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    fillWidth = false,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("copy_swap_maker_wallet_${order.id}")
                )
                Spacer(modifier = Modifier.width(8.dp))
                Surface(
                    color = PurpleAccent.copy(alpha = 0.18f),
                    shape = RoundedCornerShape(6.dp),
                    border = BorderStroke(0.5.dp, PurpleAccent.copy(alpha = 0.65f)),
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .clickable { onInspectWallet(order.htlcRefundDestination.ifBlank { order.makerWallet }) }
                        .testTag("inspect_swap_maker_${order.id}")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.AccountBalanceWallet,
                            contentDescription = "Inspect HTLC Participant Wallet",
                            tint = PurpleAccent,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = "DOSSIER",
                            color = PurpleAccent,
                            fontSize = 14.sp,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun StakingPoolLeaderboardAndCalculatorCard(
    pools: List<StakingPoolLeaderboardEntry>,
    spotPriceUsd: Double,
    initialStakeMl: Double = 100_000.0,
    focusedWalletLabel: String? = null,
    onInspectWallet: (String) -> Unit = {},
    showLeaderboard: Boolean = true,
    networkStakingStats: NetworkStakingStatusStats? = null,
    selectedPoolIdOverride: String? = null,
    onSelectPoolId: ((String) -> Unit)? = null,
    hideBalances: Boolean = false,
    modifier: Modifier = Modifier
) {
    val spacing = currentCardSpacing()
    val effectiveInitialStake = if (hideBalances) 100_000.0 else initialStakeMl
    var stakeAmountMl by remember(effectiveInitialStake) {
        mutableStateOf(effectiveInitialStake.coerceIn(10_000.0, 5_000_000.0))
    }
    var selectedPoolIndex by remember { mutableStateOf(0) }
    LaunchedEffect(selectedPoolIdOverride, pools) {
        if (!selectedPoolIdOverride.isNullOrBlank()) {
            val matchedIdx = pools.indexOfFirst { it.poolId.equals(selectedPoolIdOverride, ignoreCase = true) }
            if (matchedIdx >= 0) {
                selectedPoolIndex = matchedIdx
            }
        }
    }
    var horizonDays by remember { mutableStateOf(365) } // 30, 90, 365, 730
    var autoCompound by remember { mutableStateOf(true) }

    val activePool = pools.getOrNull(selectedPoolIndex) ?: pools.firstOrNull()
    val netApyDecimal = (activePool?.effectiveApyPercent ?: 19.4) / 100.0

    val projectedRewardMl = remember(stakeAmountMl, netApyDecimal, horizonDays, autoCompound) {
        val years = horizonDays / 365.0
        if (autoCompound) {
            stakeAmountMl * ((1.0 + netApyDecimal / 365.0).pow(horizonDays.toDouble()) - 1.0)
        } else {
            stakeAmountMl * netApyDecimal * years
        }
    }
    val dailyRewardMl = remember(stakeAmountMl, netApyDecimal) {
        (stakeAmountMl * netApyDecimal) / 365.0
    }
    val monthlyRewardMl = remember(stakeAmountMl, netApyDecimal) {
        (stakeAmountMl * netApyDecimal) / 12.0
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("staking_pool_leaderboard_and_calculator"),
        verticalArrangement = Arrangement.spacedBy(0.dp)
    ) {
        if (showLeaderboard && networkStakingStats != null) {
            NetworkStakingStatusStrip(stats = networkStakingStats)
        }

        // 1. Delegator PoS Yield & Compounding Simulator Card
        Surface(
            color = SurfaceElevated,
            shape = AppThemeFlushCardShape,
            border = BorderStroke(1.dp, MintlayerGreen.copy(alpha = 0.4f)),
            modifier = Modifier
                .fillMaxWidth()
                .appThemeTactileSurface(shape = AppThemeFlushCardShape)
                .testTag("pos_yield_calculator_card")
        ) {
            Column(
                modifier = Modifier.padding(spacing.cardInternalPadding),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Calculate,
                            contentDescription = "PoS Staking Yield Calculator",
                            tint = MintlayerGreen,
                            modifier = Modifier.size(20.dp)
                        )
                        Column {
                            Text(
                                text = "MINTLAYER POS DELEGATION YIELD CALCULATOR",
                                color = TextPrimary,
                                fontSize = 14.sp,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Black,
                                letterSpacing = 0.5.sp,
                                softWrap = true
                            )
                            Text(
                                text = if (!focusedWalletLabel.isNullOrBlank()) {
                                    "Simulating net delegation yield for $focusedWalletLabel after staking pool margin ratio & cost per block"
                                } else {
                                    "Interactive Mainnet PoS delegation & epoch compounding reward simulator"
                                },
                                color = TextSecondary,
                                fontSize = 14.sp,
                                softWrap = true
                            )
                        }
                    }
                    Surface(
                        color = MintlayerGreen.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(6.dp),
                        border = BorderStroke(0.5.dp, MintlayerGreen.copy(alpha = 0.5f))
                    ) {
                        Text(
                            text = String.format(Locale.US, "%.2f%% NET APY", activePool?.effectiveApyPercent ?: 19.4),
                            color = MintlayerGreen,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Black,
                            fontFamily = RobotoMonoFontFamily,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }

                // Active Staking Pool Selector Strip
                if (pools.isNotEmpty()) {
                    Text(
                        text = "SELECT STAKING POOL (mpool1...):",
                        color = TextMuted,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        pools.forEachIndexed { idx, pool ->
                            val isSelected = idx == selectedPoolIndex
                            Surface(
                                color = if (isSelected) MintlayerGreen.copy(alpha = 0.2f) else SurfaceDark,
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(
                                    1.dp,
                                    if (isSelected) MintlayerGreen else BorderSubtle
                                ),
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 36.dp)
                                    .clickable {
                                        selectedPoolIndex = idx
                                        onSelectPoolId?.invoke(pool.poolId)
                                    }
                                    .testTag("calc_pool_chip_${pool.rank}")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = "#${pool.rank} ${pool.poolName}",
                                        color = if (isSelected) MintlayerGreen else TextPrimary,
                                        fontSize = 14.sp,
                                        fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.SemiBold,
                                        softWrap = true
                                    )
                                    Text(
                                        text = "(${String.format(Locale.US, "%.1f%%", pool.effectiveApyPercent)})",
                                        color = NeonCyan,
                                        fontSize = 14.sp,
                                        fontFamily = RobotoMonoFontFamily,
                                        fontWeight = FontWeight.Bold,
                                        softWrap = true
                                    )
                                }
                            }
                        }
                    }
                }

                // Stake Amount Presets + Slider
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "DELEGATED STAKE AMOUNT:",
                            color = TextSecondary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "${formatWholeMl(stakeAmountMl.toLong())} ML ($${formatCompactMlValue(stakeAmountMl * spotPriceUsd)})",
                            color = NeonCyan,
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.Black,
                            fontFamily = RobotoMonoFontFamily
                        )
                    }

                    // Preset Stake Chips
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val presets = buildList {
                            if (!hideBalances && initialStakeMl >= 10_000.0) {
                                add(initialStakeMl to "WALLET (${formatCompactMlValue(initialStakeMl)} ML)")
                            }
                            add(40_000.0 to "40K ML (1 POOL MIN)")
                            add(100_000.0 to "100K ML")
                            add(500_000.0 to "500K ML")
                            add(1_500_000.0 to "1.5M ML WHALE")
                        }
                        presets.forEachIndexed { idx, (amount, label) ->
                            val isActive = abs(stakeAmountMl - amount) < 500.0
                            Surface(
                                color = if (isActive) NeonCyan.copy(alpha = 0.2f) else SurfaceDark,
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, if (isActive) NeonCyan else BorderSubtle),
                                modifier = Modifier
                                    .clickable { stakeAmountMl = amount.coerceIn(10_000.0, 5_000_000.0) }
                                    .testTag("stake_preset_chip_$idx")
                            ) {
                                Text(
                                    text = label,
                                    color = if (isActive) NeonCyan else TextSecondary,
                                    fontSize = 14.sp,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    softWrap = true,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }

                    Slider(
                        value = stakeAmountMl.toFloat(),
                        onValueChange = { stakeAmountMl = it.toDouble() },
                        valueRange = 10_000f..5_000_000f,
                        colors = SliderDefaults.colors(
                            thumbColor = MintlayerGreen,
                            activeTrackColor = MintlayerGreen,
                            inactiveTrackColor = ObsidianBackground
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("stake_amount_slider")
                    )
                }

                // Horizon & Auto-Compound Selector Row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val horizons = listOf(
                        30 to "30 DAYS",
                        90 to "90 DAYS",
                        365 to "1 YEAR",
                        730 to "2 YEARS"
                    )
                    horizons.forEach { (days, label) ->
                        val isSelected = horizonDays == days
                        Surface(
                            color = if (isSelected) WhaleGold.copy(alpha = 0.2f) else SurfaceDark,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, if (isSelected) WhaleGold else BorderSubtle),
                            modifier = Modifier
                                .clickable { horizonDays = days }
                                .testTag("calc_horizon_${days}d")
                        ) {
                            Text(
                                text = label,
                                color = if (isSelected) WhaleGold else TextSecondary,
                                fontSize = 14.sp,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                softWrap = true,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }

                    Surface(
                        color = if (autoCompound) MintlayerGreen.copy(alpha = 0.2f) else SurfaceDark,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, if (autoCompound) MintlayerGreen else BorderSubtle),
                        modifier = Modifier
                            .clickable { autoCompound = !autoCompound }
                            .testTag("calc_autocompound_toggle")
                    ) {
                        Text(
                            text = if (autoCompound) "COMPOUND: ON" else "COMPOUND: OFF",
                            color = if (autoCompound) MintlayerGreen else TextSecondary,
                            fontSize = 14.sp,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.ExtraBold,
                            softWrap = true,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }

                // Projected Yield Output Grid
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SwapMetricBox(
                        label = "DAILY REWARD",
                        value = "+${String.format(Locale.US, "%.1f", dailyRewardMl)} ML",
                        subValue = "+$${String.format(Locale.US, "%.2f", dailyRewardMl * spotPriceUsd)} / day",
                        color = NeonCyan,
                        leadingIcon = { CoinOrTokenIcon(symbol = "ML", size = 15.dp) },
                        modifier = Modifier.weight(1f)
                    )
                    SwapMetricBox(
                        label = "MONTHLY REWARD",
                        value = "+${formatCompactMlValue(monthlyRewardMl)} ML",
                        subValue = "+$${String.format(Locale.US, "%.2f", monthlyRewardMl * spotPriceUsd)} / mo",
                        color = WhaleGold,
                        leadingIcon = { CoinOrTokenIcon(symbol = "ML", size = 15.dp) },
                        modifier = Modifier.weight(1f)
                    )
                    SwapMetricBox(
                        label = "${horizonDays}D NET YIELD",
                        value = "+${formatCompactMlValue(projectedRewardMl)} ML",
                        subValue = "Total: $${formatCompactMlValue((stakeAmountMl + projectedRewardMl) * spotPriceUsd)}",
                        color = MintlayerGreen,
                        leadingIcon = { CoinOrTokenIcon(symbol = "ML", size = 15.dp) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // 2. Mainnet Staking Pools Leaderboard (mpool1...)
        if (showLeaderboard && pools.isNotEmpty()) {
            Surface(
                color = SurfaceElevated,
                shape = AppThemeFlushCardShape,
                border = BorderStroke(1.dp, BorderSubtle),
                modifier = Modifier
                    .fillMaxWidth()
                    .appThemeTactileSurface(shape = AppThemeFlushCardShape)
                    .testTag("staking_pool_leaderboard_card")
            ) {
                Column(
                    modifier = Modifier.padding(spacing.cardInternalPadding),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "MAINNET STAKING POOLS (mpool1...)",
                                color = TextPrimary,
                                fontSize = 14.sp,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Black,
                                letterSpacing = 0.5.sp,
                                softWrap = true
                            )
                            Text(
                                text = "Ranked by Effective Delegator APY, Operator Pledge & Margin Ratio (Live /api/v2/pool)",
                                color = TextSecondary,
                                fontSize = 14.sp,
                                softWrap = true
                            )
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        pools.forEachIndexed { idx, pool ->
                            val isSelectedInCalc = idx == selectedPoolIndex
                            StakingPoolLeaderboardRow(
                                pool = pool,
                                spotPriceUsd = spotPriceUsd,
                                isSelectedInCalc = isSelectedInCalc,
                                onSelectForCalculator = { selectedPoolIndex = idx },
                                onInspectOperator = { onInspectWallet(pool.operatorAddress) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StakingPoolLeaderboardRow(
    pool: StakingPoolLeaderboardEntry,
    spotPriceUsd: Double,
    isSelectedInCalc: Boolean,
    onSelectForCalculator: () -> Unit,
    onInspectOperator: () -> Unit
) {
    val bech32mMode = LocalBech32mDisplayMode.current
    val badgeColor = when (pool.statusLabel) {
        "OPTIMAL YIELD" -> MintlayerGreen
        "HIGH PLEDGE" -> NeonCyan
        else -> WhaleGold
    }

    Surface(
        color = if (isSelectedInCalc) MintlayerGreen.copy(alpha = 0.08f) else SurfaceDark,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(
            1.dp,
            if (isSelectedInCalc) MintlayerGreen.copy(alpha = 0.6f) else BorderSubtle
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("validator_pool_row_${pool.rank}")
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // Rank + Pool Name + Status Badge + Net APY
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        color = badgeColor.copy(alpha = 0.18f),
                        shape = RoundedCornerShape(6.dp),
                        border = BorderStroke(0.5.dp, badgeColor.copy(alpha = 0.6f))
                    ) {
                        Text(
                            text = "#${pool.rank}",
                            color = badgeColor,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Black,
                            fontFamily = RobotoMonoFontFamily,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = pool.poolName,
                            color = TextPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.ExtraBold,
                            softWrap = true
                        )
                        Text(
                            text = (pool.delegatorCount?.let { "$it Delegations \u2022 " } ?: "") +
                                "Cost/Block: ${String.format(Locale.US, "%.0f", pool.costPerBlockMl)} ML",
                            color = TextSecondary,
                            fontSize = 14.sp,
                            softWrap = true
                        )
                    }
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = String.format(Locale.US, "%.2f%% APY", pool.effectiveApyPercent),
                        color = MintlayerGreen,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.Black,
                        fontFamily = RobotoMonoFontFamily
                    )
                    Text(
                        text = "Margin Ratio: ${String.format(Locale.US, "%.1f%%", pool.marginPercent)}",
                        color = TextSecondary,
                        fontSize = 14.sp,
                        fontFamily = RobotoMonoFontFamily
                    )
                }
            }

            // Total Stake, Pledge & Saturation Progress
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Pool Stake: ${formatCompactMlValue(pool.totalStakedMl)} ML ($${formatCompactMlValue(pool.totalStakedMl * spotPriceUsd)})",
                    color = NeonCyan,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = RobotoMonoFontFamily,
                    softWrap = true,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "Pledge: ${formatCompactMlValue(pool.operatorPledgeMl)} ML",
                    color = WhaleGold,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = RobotoMonoFontFamily
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "Pool Saturation: ${String.format(Locale.US, "%.1f%%", pool.saturationPercent)}",
                        color = TextSecondary,
                        fontSize = 14.sp,
                        softWrap = true
                    )
                    Text(
                        text = pool.statusLabel,
                        color = badgeColor,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.ExtraBold,
                        fontFamily = RobotoMonoFontFamily,
                        softWrap = true
                    )
                }
                LinearProgressIndicator(
                    progress = { (pool.saturationPercent / 100.0).toFloat().coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp)),
                    color = badgeColor,
                    trackColor = ObsidianBackground
                )
            }

            // Tap-to-Copy Pool ID & Operator Wallet Address
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                TapToCopyIdentifier(
                    rawValue = pool.poolId,
                    prefixLabel = "POOL ID:",
                    copyLabel = "Staking Pool ID",
                    color = NeonCyan,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
                TapToCopyIdentifier(
                    rawValue = pool.operatorAddress,
                    prefixLabel = "OPERATOR:",
                    copyLabel = "Pool Operator Address",
                    color = TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium
                )
            }

            // Action Buttons: Use in Calculator + Inspect Operator Wallet
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    color = if (isSelectedInCalc) MintlayerGreen.copy(alpha = 0.22f) else SurfaceElevated,
                    shape = RoundedCornerShape(6.dp),
                    border = BorderStroke(0.5.dp, MintlayerGreen.copy(alpha = 0.6f)),
                    modifier = Modifier
                        .weight(1f)
                        .clickable { onSelectForCalculator() }
                        .testTag("use_pool_in_calc_${pool.rank}")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Calculate,
                            contentDescription = "Simulate Pool Yield",
                            tint = MintlayerGreen,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if (isSelectedInCalc) "ACTIVE IN CALCULATOR" else "SIMULATE YIELD",
                            color = MintlayerGreen,
                            fontSize = 14.sp,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }

                if (MintlayerNetwork.isMainnetAddress(pool.operatorAddress)) {
                    Surface(
                        color = NeonCyan.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(6.dp),
                        border = BorderStroke(0.5.dp, NeonCyan.copy(alpha = 0.6f)),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .clickable { onInspectOperator() }
                            .testTag("inspect_pool_operator_${pool.rank}")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.AccountBalanceWallet,
                                contentDescription = "Inspect Pool Operator",
                                tint = NeonCyan,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "OPERATOR DOSSIER",
                                color = NeonCyan,
                                fontSize = 14.sp,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }
                }
            }
        }
    }
}

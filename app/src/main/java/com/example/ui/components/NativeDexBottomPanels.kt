package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.AtomicSwapOrder
import com.example.data.model.MarketOverview
import com.example.data.model.MarketVenueItem
import com.example.data.model.Trade
import com.example.data.model.TradeType
import com.example.data.model.VenueOrderBookDepthSnapshot
import com.example.ui.theme.AppThemeFlushCardShape
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.FieryRed
import com.example.ui.theme.MintlayerGreen
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.RobotoMonoFontFamily
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WhaleGold
import com.example.ui.theme.appThemeTactileSurface
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun NativeDexOrderBookSection(
    dexOrders: List<AtomicSwapOrder>,
    dexOrderBook: VenueOrderBookDepthSnapshot?,
    spotPriceUsd: Double,
    onFillOrder: ((AtomicSwapOrder) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val spacing = currentCardSpacing()
    val openOrders = remember(dexOrders) {
        dexOrders.filter { !it.isRealHtlcContract && it.htlcState != "CONCLUDED / FILLED" }
    }
    val availablePairs = remember(openOrders) {
        val pairs = openOrders.map { order ->
            val counter = order.counterTokenSymbol.trim().uppercase(Locale.US).ifBlank {
                if (order.giveAssetSymbol.equals("ML", ignoreCase = true)) order.askAssetSymbol else order.giveAssetSymbol
            }
            "ML/$counter"
        }.distinct().sorted()
        listOf("ALL") + pairs
    }
    var selectedPair by remember { mutableStateOf("ALL") }
    val effectivePair = if (selectedPair in availablePairs) selectedPair else "ALL"
    val filteredOrders = remember(openOrders, effectivePair) {
        if (effectivePair == "ALL") {
            openOrders
        } else {
            openOrders.filter { order ->
                val counter = order.counterTokenSymbol.trim().uppercase(Locale.US).ifBlank {
                    if (order.giveAssetSymbol.equals("ML", ignoreCase = true)) order.askAssetSymbol else order.giveAssetSymbol
                }
                "ML/$counter".equals(effectivePair, ignoreCase = true)
            }
        }
    }
    val totalLockedMl = remember(filteredOrders) { filteredOrders.sumOf { it.lockedMlAmount.coerceAtLeast(0.0) } }
    val totalBidsMl = dexOrderBook?.bids?.sumOf { it.amountMl } ?: 0.0
    val totalAsksMl = dexOrderBook?.asks?.sumOf { it.amountMl } ?: 0.0
    val totalBookMl = (totalBidsMl + totalAsksMl).coerceAtLeast(1.0)
    val bidPct = ((totalBidsMl / totalBookMl) * 100.0).coerceIn(0.0, 100.0)
    val askPct = (100.0 - bidPct).coerceIn(0.0, 100.0)

    Card(
        modifier = modifier
            .fillMaxWidth()
            .appThemeTactileSurface(shape = AppThemeFlushCardShape)
            .testTag("native_dex_order_book_card"),
        shape = AppThemeFlushCardShape,
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = CardDefaults.outlinedCardBorder().copy(brush = SolidColor(MintlayerGreen.copy(alpha = 0.45f)))
    ) {
        Column(modifier = Modifier.padding(spacing.cardInternalPadding)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "NATIVE DEX ORDER BOOK (MORDR1)",
                    color = MintlayerGreen,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "${filteredOrders.size} LIVE",
                    color = NeonCyan,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
            }
            if (availablePairs.size > 1) {
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    availablePairs.forEach { pair ->
                        val active = pair == effectivePair
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (active) MintlayerGreen.copy(alpha = 0.2f) else ObsidianBackground)
                                .border(
                                    1.dp,
                                    if (active) MintlayerGreen else BorderSubtle,
                                    RoundedCornerShape(6.dp)
                                )
                                .clickable { selectedPair = pair }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                                .testTag("dex_pair_filter_${pair.replace("/", "_").lowercase(Locale.US)}")
                        ) {
                            Text(
                                text = pair,
                                color = if (active) MintlayerGreen else TextSecondary,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Locked ML: ${formatShortMl(totalLockedMl)} ML • Bid ${String.format(Locale.US, "%.1f", bidPct)}% / Ask ${String.format(Locale.US, "%.1f", askPct)}% • Ref ${String.format(Locale.US, "$%.5f", spotPriceUsd)}",
                color = TextSecondary,
                fontFamily = RobotoMonoFontFamily,
                fontSize = 13.sp
            )
            Spacer(modifier = Modifier.height(8.dp))
            HorizontalDivider(color = BorderSubtle, thickness = 1.dp)
            Spacer(modifier = Modifier.height(6.dp))

            if (filteredOrders.isEmpty()) {
                Text(
                    text = "No open mordr1 limit orders currently indexed for $selectedPair on Mainnet /api/v2/order.",
                    color = TextSecondary,
                    fontSize = 14.sp
                )
            } else {
                filteredOrders.take(12).forEach { order ->
                    val isBuyingMl = order.askAssetSymbol.equals("ML", ignoreCase = true)
                    val sideColor = if (isBuyingMl) MintlayerGreen else FieryRed
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1.2f)) {
                            Text(
                                text = "${order.giveAssetSymbol} → ${order.askAssetSymbol}",
                                color = sideColor,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp
                            )
                            Text(
                                text = "${order.orderIdBech32.take(14)}… • ${order.htlcState}",
                                color = TextMuted,
                                fontFamily = RobotoMonoFontFamily,
                                fontSize = 12.sp
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            horizontalAlignment = Alignment.End
                        ) {
                            Text(
                                text = "${formatShortMl(order.mlAmount)} ML",
                                color = TextPrimary,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp
                            )
                            Text(
                                text = "${String.format(Locale.US, "%.1f", order.fillProgressPercent)}% filled",
                                color = if (order.fillProgressPercent > 0.0) WhaleGold else TextSecondary,
                                fontFamily = RobotoMonoFontFamily,
                                fontSize = 12.sp
                            )
                        }
                        if (onFillOrder != null && order.orderIdBech32.startsWith("mordr1", ignoreCase = true)) {
                            Spacer(modifier = Modifier.width(8.dp))
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MintlayerGreen.copy(alpha = 0.2f))
                                    .border(1.dp, MintlayerGreen, RoundedCornerShape(8.dp))
                                    .clickable { onFillOrder(order) }
                                    .padding(horizontal = 10.dp, vertical = 8.dp)
                                    .testTag("dex_fill_order_btn_${order.orderIdBech32}")
                            ) {
                                Text(
                                    text = "FILL",
                                    color = MintlayerGreen,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Black,
                                    fontSize = 12.sp
                                )
                            }
                        }
                    }
                    HorizontalDivider(color = BorderSubtle.copy(alpha = 0.45f), thickness = 0.5.dp)
                }
            }
        }
    }
}

@Composable
fun NativeDexDepthSection(
    dexOrderBook: VenueOrderBookDepthSnapshot?,
    spotPriceUsd: Double,
    modifier: Modifier = Modifier
) {
    val spacing = currentCardSpacing()
    val bids = dexOrderBook?.bids.orEmpty()
    val asks = dexOrderBook?.asks.orEmpty()
    Card(
        modifier = modifier
            .fillMaxWidth()
            .appThemeTactileSurface(shape = AppThemeFlushCardShape)
            .testTag("native_dex_depth_card"),
        shape = AppThemeFlushCardShape,
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = CardDefaults.outlinedCardBorder().copy(brush = SolidColor(NeonCyan.copy(alpha = 0.45f)))
    ) {
        Column(modifier = Modifier.padding(spacing.cardInternalPadding)) {
            Text(
                text = "ON-CHAIN MORDR1 LIQUIDITY DEPTH",
                color = NeonCyan,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Bids: ${bids.size} levels (${formatShortMl(bids.sumOf { it.amountMl })} ML) • Asks: ${asks.size} levels (${formatShortMl(asks.sumOf { it.amountMl })} ML) • Ref ${String.format(Locale.US, "$%.5f", spotPriceUsd)}",
                color = TextSecondary,
                fontFamily = RobotoMonoFontFamily,
                fontSize = 13.sp
            )
            Spacer(modifier = Modifier.height(10.dp))
            if (bids.isEmpty() && asks.isEmpty()) {
                Text(
                    text = "Awaiting active mordr1 bid/ask liquidity from Mintlayer Mainnet API v2.",
                    color = TextSecondary,
                    fontSize = 14.sp
                )
            } else {
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(ObsidianBackground)
                ) {
                    val midX = size.width * 0.5f
                    val maxCum = maxOf(
                        bids.sumOf { it.amountMl },
                        asks.sumOf { it.amountMl },
                        1.0
                    )
                    if (bids.isNotEmpty()) {
                        val bidPath = Path().apply {
                            moveTo(midX, size.height)
                            var cum = 0.0
                            bids.forEachIndexed { idx, lvl ->
                                cum += lvl.amountMl
                                val x = midX - ((idx + 1).toFloat() / bids.size.coerceAtLeast(1)) * (midX - 8f)
                                val y = size.height - ((cum / maxCum).toFloat() * (size.height - 14f))
                                lineTo(x, y)
                            }
                            lineTo(8f, size.height)
                            close()
                        }
                        drawPath(
                            path = bidPath,
                            brush = Brush.verticalGradient(
                                listOf(MintlayerGreen.copy(alpha = 0.35f), MintlayerGreen.copy(alpha = 0.04f))
                            )
                        )
                        drawPath(path = bidPath, color = MintlayerGreen, style = Stroke(width = 2f))
                    }
                    if (asks.isNotEmpty()) {
                        val askPath = Path().apply {
                            moveTo(midX, size.height)
                            var cum = 0.0
                            asks.forEachIndexed { idx, lvl ->
                                cum += lvl.amountMl
                                val x = midX + ((idx + 1).toFloat() / asks.size.coerceAtLeast(1)) * (midX - 8f)
                                val y = size.height - ((cum / maxCum).toFloat() * (size.height - 14f))
                                lineTo(x, y)
                            }
                            lineTo(size.width - 8f, size.height)
                            close()
                        }
                        drawPath(
                            path = askPath,
                            brush = Brush.verticalGradient(
                                listOf(FieryRed.copy(alpha = 0.35f), FieryRed.copy(alpha = 0.04f))
                            )
                        )
                        drawPath(path = askPath, color = FieryRed, style = Stroke(width = 2f))
                    }
                    drawLine(
                        color = BorderSubtle,
                        start = Offset(midX, 0f),
                        end = Offset(midX, size.height),
                        strokeWidth = 1.5f
                    )
                }
            }
        }
    }
}

@Composable
fun NativeDexRecentFillsSection(
    trades: List<Trade>,
    modifier: Modifier = Modifier
) {
    val spacing = currentCardSpacing()
    val timeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }
    val recentOnChainFills = remember(trades) { trades.take(18) }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .appThemeTactileSurface(shape = AppThemeFlushCardShape)
            .testTag("native_dex_recent_fills_card"),
        shape = AppThemeFlushCardShape,
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = CardDefaults.outlinedCardBorder().copy(brush = SolidColor(BorderSubtle))
    ) {
        Column(modifier = Modifier.padding(spacing.cardInternalPadding)) {
            Text(
                text = "RECENT ON-CHAIN DEX & HTLC FILLS",
                color = TextPrimary,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp
            )
            Spacer(modifier = Modifier.height(6.dp))
            if (recentOnChainFills.isEmpty()) {
                Text(
                    text = "Listening for live FillOrder (mordr1) and HTLC swap executions on Mintlayer Mainnet.",
                    color = TextSecondary,
                    fontSize = 14.sp
                )
            } else {
                recentOnChainFills.forEach { trade ->
                    val isBuy = trade.type == TradeType.BUY
                    val isMempool = trade.originProofTier.equals("MEMPOOL_UNCONFIRMED", ignoreCase = true)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1.1f)) {
                            Text(
                                text = "${timeFmt.format(Date(trade.timestamp))} • ${if (isMempool) "MEMPOOL" else "ON-CHAIN DEX"}",
                                color = if (isMempool) WhaleGold else MintlayerGreen,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp
                            )
                            Text(
                                text = trade.behaviorSubTag,
                                color = TextSecondary,
                                fontSize = 12.sp,
                                maxLines = Int.MAX_VALUE
                            )
                        }
                        Text(
                            text = "${if (isBuy) "+" else "-"}${formatShortMl(trade.amount)} ML",
                            color = if (isBuy) MintlayerGreen else FieryRed,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        )
                    }
                    HorizontalDivider(color = BorderSubtle.copy(alpha = 0.45f), thickness = 0.5.dp)
                }
            }
        }
    }
}

@Composable
fun NativeDexVenueMatrixSection(
    market: MarketOverview,
    activeVenues: List<MarketVenueItem>,
    selectedVenueId: String,
    onSelectVenue: (MarketVenueItem) -> Unit,
    modifier: Modifier = Modifier
) {
    val spacing = currentCardSpacing()
    Card(
        modifier = modifier
            .fillMaxWidth()
            .appThemeTactileSurface(shape = AppThemeFlushCardShape)
            .testTag("chart_hub_venue_comparison_card"),
        shape = AppThemeFlushCardShape,
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = CardDefaults.outlinedCardBorder().copy(brush = SolidColor(BorderSubtle))
    ) {
        Column(modifier = Modifier.padding(spacing.cardInternalPadding)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = "ON-CHAIN DEX & SWAP VENUES",
                        style = MaterialTheme.typography.labelMedium,
                        color = TextPrimary,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Tap any verified on-chain venue to inspect depth & price",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                        fontSize = 13.sp
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(MintlayerGreen.copy(alpha = 0.14f))
                        .border(1.dp, MintlayerGreen.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "${activeVenues.size} ACTIVE",
                        color = MintlayerGreen,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            activeVenues.forEach { venue ->
                val isSelected = venue.venueId.equals(selectedVenueId, ignoreCase = true)
                val accent = Color(venue.colorHex)
                val px = venue.lastPriceUsd.takeIf { it > 0.00001 } ?: market.price
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (isSelected) accent.copy(alpha = 0.14f) else ObsidianBackground)
                        .border(
                            1.dp,
                            if (isSelected) accent else BorderSubtle,
                            RoundedCornerShape(8.dp)
                        )
                        .clickable { onSelectVenue(venue) }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(accent)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text(
                                text = "${venue.displayName} (${venue.pairLabel})",
                                color = TextPrimary,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp
                            )
                            Text(
                                text = venue.sourceLabel,
                                color = TextMuted,
                                fontSize = 12.sp
                            )
                        }
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = String.format(Locale.US, "$%.5f", px),
                            color = accent,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        )
                        Text(
                            text = "Liq ${String.format(Locale.US, "$%,.0f", venue.liquidityUsd)}",
                            color = TextSecondary,
                            fontFamily = RobotoMonoFontFamily,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }
    }
}

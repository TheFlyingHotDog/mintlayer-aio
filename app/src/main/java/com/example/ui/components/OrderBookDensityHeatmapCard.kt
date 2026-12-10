package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.BandAggregateSummary
import com.example.data.model.ExchangeType
import com.example.data.model.HeatmapDominantSide
import com.example.data.model.OrderBookHeatmapCell
import com.example.data.model.OrderBookHeatmapState
import com.example.ui.theme.AppThemeBorderWidth
import com.example.ui.theme.appTheme3dGlossPill
import com.example.ui.theme.AppThemeSubCardShape
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.FieryRed
import com.example.ui.theme.MintlayerGreen
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.RobotoMonoFontFamily
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.SurfaceRecessed
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WhaleGold
import java.util.Locale
import kotlin.math.roundToInt

private val HeatmapEmptyCellColor: Color get() = SurfaceRecessed
private val HeatmapLowStopColor = Color(0xFF0C4A6E)
private val HeatmapMidStopColor = Color(0xFF0284C7)
private val HeatmapBuyPeakColor = Color(0xFF00A859)
private val HeatmapSellPeakColor = Color(0xFFC62828)
private val HeatmapNeutralPeakColor = Color(0xFF0097A7)

private val PinnedPriceAxisWidth = 88.dp
private val ScrollableVenueColumnWidth = 98.dp
private val MatrixHeaderHeight = 40.dp
private val MatrixBandCellHeight = 62.dp
private val MatrixMidDividerHeight = 24.dp
private val MatrixFooterHeight = 56.dp

internal fun interpolateD3DensityColor(
    normalizedIntensity: Float,
    dominantSide: HeatmapDominantSide
): Color {
    val t = normalizedIntensity.coerceIn(0f, 1f)
    if (t <= 0.01f) return HeatmapEmptyCellColor
    val peakColor = when (dominantSide) {
        HeatmapDominantSide.BUY_BID -> HeatmapBuyPeakColor
        HeatmapDominantSide.SELL_ASK -> HeatmapSellPeakColor
        HeatmapDominantSide.NEUTRAL -> HeatmapNeutralPeakColor
    }
    return when {
        t <= 0.38f -> lerp(HeatmapEmptyCellColor, HeatmapLowStopColor, t / 0.38f)
        t <= 0.72f -> lerp(HeatmapLowStopColor, HeatmapMidStopColor, (t - 0.38f) / 0.34f)
        else -> lerp(HeatmapMidStopColor, peakColor, (t - 0.72f) / 0.28f)
    }
}

private fun venueHeaderShortCode(exchange: ExchangeType): String = exchange.headerCode

internal fun formatCellCompactMl(amountMl: Double): String {
    if (!amountMl.isFinite() || amountMl <= 0.0) return "—"
    return when {
        amountMl >= 10_000_000.0 -> "${(amountMl / 1_000_000.0).roundToInt()}M"
        amountMl >= 1_000_000.0 -> String.format(Locale.US, "%.1fM", amountMl / 1_000_000.0)
        amountMl >= 10_000.0 -> "${(amountMl / 1_000.0).roundToInt()}K"
        amountMl >= 1_000.0 -> String.format(Locale.US, "%.1fK", amountMl / 1_000.0)
        else -> "${amountMl.roundToInt().coerceAtLeast(1)}"
    }
}

internal fun formatCellCompactUsd(amountUsd: Double): String {
    if (amountUsd <= 0.0) return "$0"
    return when {
        amountUsd >= 1_000_000.0 -> String.format(Locale.US, "$%.1fM", amountUsd / 1_000_000.0)
        amountUsd >= 10_000.0 -> String.format(Locale.US, "$%.0fK", amountUsd / 1_000.0)
        amountUsd >= 1_000.0 -> String.format(Locale.US, "$%.1fK", amountUsd / 1_000.0)
        amountUsd >= 1.0 -> String.format(Locale.US, "$%.0f", amountUsd)
        else -> "<$1"
    }
}

private fun formatDetailMl(amountMl: Double): String {
    if (amountMl <= 0.0) return "0"
    return when {
        amountMl >= 1_000_000.0 -> String.format(Locale.US, "%.2fM", amountMl / 1_000_000.0)
        amountMl >= 1_000.0 -> String.format(Locale.US, "%,.0f", amountMl)
        else -> String.format(Locale.US, "%.1f", amountMl)
    }
}

private fun formatDetailUsd(amountUsd: Double): String {
    if (amountUsd <= 0.0) return "$0"
    return when {
        amountUsd >= 1_000.0 -> String.format(Locale.US, "$%,.0f", amountUsd)
        amountUsd >= 1.0 -> String.format(Locale.US, "$%,.2f", amountUsd)
        else -> String.format(Locale.US, "$%.4f", amountUsd)
    }
}

@Composable
fun TopBarHeatmapPill(
    heatmapState: OrderBookHeatmapState,
    activeExchangeFilter: ExchangeType?,
    isExpanded: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val peakCell = heatmapState.peakCell
    val peakBand = peakCell?.let { pk -> heatmapState.bands.getOrNull(pk.bandIndex) }

    val bannerSummaryText = when {
        peakCell != null && peakCell.totalDensityMl > 0.0 && peakBand != null -> {
            "${venueHeaderShortCode(peakCell.exchange)} ${peakBand.compactPriceLabel} • ${formatCellCompactMl(peakCell.totalDensityMl)} ML"
        }
        else -> "${heatmapState.venues.size} Venue Order Books"
    }

    val targetAccent = when {
        activeExchangeFilter != null -> WhaleGold
        peakCell?.dominantSide == HeatmapDominantSide.BUY_BID -> MintlayerGreen
        peakCell?.dominantSide == HeatmapDominantSide.SELL_ASK -> FieryRed
        else -> NeonCyan
    }
    val bannerAccent by animateColorAsState(
        targetValue = targetAccent,
        animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing),
        label = "topBarHeatmapIconAccent"
    )

    val filterSuffix = if (activeExchangeFilter != null) {
        ", filtered to ${activeExchangeFilter.displayName}"
    } else {
        ""
    }

    val slotBackground by animateColorAsState(
        targetValue = when {
            isExpanded -> bannerAccent.copy(alpha = 0.18f)
            activeExchangeFilter != null -> WhaleGold.copy(alpha = 0.14f)
            else -> SurfaceElevated
        },
        animationSpec = tween(durationMillis = 220),
        label = "topBarHeatmapSlotBg"
    )

    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .clip(RectangleShape)
            .appTheme3dGlossPill(
                containerColor = slotBackground,
                accentColor = bannerAccent,
                cornerRadius = 11.dp,
                isSelected = isExpanded || activeExchangeFilter != null,
                insetDp = 2.dp
            )
            .clickable { onClick() }
            .semantics {
                contentDescription = "Live Order-Book Density Heatmap, $bannerSummaryText$filterSuffix. Tap to ${if (isExpanded) "collapse" else "open full-screen"} heatmap."
            }
            .testTag("header_heatmap_pill"),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier.size(width = 32.dp, height = 26.dp),
            contentAlignment = Alignment.Center
        ) {
            MiniHeatmapMatrixIcon(
                accentColor = bannerAccent,
                heatmapState = heatmapState,
                modifier = Modifier.size(width = 22.dp, height = 18.dp)
            )

            if (activeExchangeFilter != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(WhaleGold)
                        .border(1.dp, ObsidianBackground, CircleShape)
                        .testTag("header_heatmap_filter_dot")
                )
            }
        }

        if (isExpanded || activeExchangeFilter != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(2.5.dp)
                    .background(if (isExpanded) bannerAccent else WhaleGold)
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OrderBookDensityHeatmapExpandablePanel(
    heatmapState: OrderBookHeatmapState,
    spotPriceUsd: Double,
    activeExchangeFilter: ExchangeType?,
    isSyncing: Boolean = false,
    maxPanelHeight: Dp = 540.dp,
    isFullScreen: Boolean = false,
    onSelectExchangeFilter: (ExchangeType?) -> Unit,
    onClose: (() -> Unit)? = null,
    swipeController: SwipeUpDismissController? = null,
    modifier: Modifier = Modifier
) {
    // Pair<ExchangeType?, Int>: null ExchangeType means the cross-market "ALL" column is selected
    var userSelectedCoord by remember { mutableStateOf<Pair<ExchangeType?, Int>?>(null) }
    val peakCell = heatmapState.peakCell
    val horizontalMatrixScroll = rememberScrollState()

    val defaultCoord: Pair<ExchangeType?, Int> = if (activeExchangeFilter != null && activeExchangeFilter in heatmapState.venues) {
        val peakBandForFiltered = heatmapState.cells.values
            .filter { it.exchange == activeExchangeFilter }
            .maxByOrNull { it.totalDensityMl }
            ?.bandIndex
            ?: peakCell?.bandIndex
            ?: 2
        activeExchangeFilter to peakBandForFiltered
    } else {
        peakCell?.let { it.exchange to it.bandIndex }
            ?: (heatmapState.venues.firstOrNull() to 2)
    }

    val activeCoord: Pair<ExchangeType?, Int> = userSelectedCoord?.takeIf { (ex, bIdx) ->
        bIdx in heatmapState.bands.indices && (ex == null || ex in heatmapState.venues)
    } ?: defaultCoord

    val selectedExchange: ExchangeType? = activeCoord.first
    val selectedBandIndex: Int = activeCoord.second
    val selectedBand = heatmapState.bands.getOrNull(selectedBandIndex)
    val selectedCell: OrderBookHeatmapCell? = selectedExchange?.let { ex ->
        heatmapState.cellAt(ex, selectedBandIndex)
    }
    val selectedAllSummary: BandAggregateSummary? = if (selectedExchange == null) {
        heatmapState.bandSummaries[selectedBandIndex]
    } else {
        null
    }

    val totalCombinedMl = heatmapState.totalExecutedMl + heatmapState.totalRestingDepthMl
    val effectiveSpot = if (spotPriceUsd > 0.00001) spotPriceUsd else heatmapState.referenceMidPrice
    val totalCombinedUsd = if (heatmapState.totalDensityUsd > 0.0) {
        heatmapState.totalDensityUsd
    } else {
        totalCombinedMl * effectiveSpot
    }
    val overallBuyPct = heatmapState.overallBuySharePercent.coerceIn(0, 100)
    val overallSellPct = 100 - overallBuyPct

    val maxAllBandDensityMl = remember(heatmapState.bandSummaries) {
        heatmapState.bandSummaries.values.maxOfOrNull { it.totalDensityMl }?.coerceAtLeast(1.0) ?: 1.0
    }

    val containerSizeModifier = if (isFullScreen) {
        modifier.fillMaxSize()
    } else {
        modifier
            .fillMaxWidth()
            .heightIn(max = maxPanelHeight)
    }

    Column(
        modifier = containerSizeModifier
            .then(
                if (isFullScreen) {
                    Modifier.background(SurfaceElevated)
                } else {
                    Modifier
                        .background(SurfaceElevated)
                        .border(1.dp, BorderSubtle, RectangleShape)
                }
            )
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 10.dp, vertical = 10.dp)
            .testTag("radar_orderbook_heatmap_card"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Card Header + Pure Live Multi-Exchange Status (Swipe up to hide — no Hide button)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .swipeUpHeaderZone(swipeController)
                .testTag("radar_heatmap_header_zone"),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = "MULTI-EXCHANGE LIVE HEATMAP",
                color = TextPrimary,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 15.sp,
                softWrap = true
            )
            Text(
                text = if (isSyncing) {
                    "Syncing live L2 depth across ${heatmapState.venues.size} exchanges..."
                } else {
                    "${heatmapState.venues.size} Exchanges Live • Real-Time L2 + ${heatmapState.totalFillCount} Stream Fills"
                },
                color = NeonCyan,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                softWrap = true
            )
        }

        // Cross-Market Summary Strip: Total ML Depth, USD Value, and Buy/Sell Split
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(SurfaceDark)
                .border(1.dp, BorderSubtle.copy(alpha = 0.75f), RoundedCornerShape(8.dp))
                .padding(horizontal = 10.dp, vertical = 8.dp)
                .testTag("radar_heatmap_summary_kpi_strip"),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "Depth: ${formatDetailMl(totalCombinedMl)} ML",
                    color = TextPrimary,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 14.sp,
                    softWrap = true
                )
                Text(
                    text = "${formatDetailUsd(totalCombinedUsd)} USD",
                    color = WhaleGold,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 14.sp,
                    softWrap = true
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "Buy/Bid: $overallBuyPct%",
                        color = MintlayerGreen,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        softWrap = true
                    )
                    Text(
                        text = "Sell/Ask: $overallSellPct%",
                        color = FieryRed,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        softWrap = true
                    )
                }
                BuySellSplitBar(
                    buyFraction = (overallBuyPct / 100f).coerceIn(0f, 1f),
                    hasVolume = totalCombinedMl > 0.0,
                    barHeight = 6.dp
                )
            }
        }

        // D3 Perceptual Thermal Density Scale Legend + Horizontal Scroll Cue
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(SurfaceDark)
                .padding(horizontal = 8.dp, vertical = 6.dp)
                .testTag("radar_heatmap_color_legend"),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp))
            ) {
                drawRoundRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(
                            HeatmapEmptyCellColor,
                            HeatmapLowStopColor,
                            HeatmapMidStopColor,
                            MintlayerGreen,
                            WhaleGold,
                            FieryRed
                        )
                    ),
                    cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                )
            }
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = "Low ML → Peak Wall",
                    color = TextSecondary,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp,
                    softWrap = true
                )
                Text(
                    text = "⇄ Swipe ${heatmapState.venues.size} Venues",
                    color = NeonCyan,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    softWrap = true
                )
            }
        }

        // Pinned Price-Band Axis + Synchronized Horizontally Scrollable Exchange Columns
        if (heatmapState.bands.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("radar_heatmap_grid"),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.Top
            ) {
                // LEFT PINNED PRICE-BAND AXIS COLUMN
                Column(
                    modifier = Modifier
                        .width(PinnedPriceAxisWidth)
                        .testTag("radar_heatmap_pinned_price_axis"),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    // Pinned Header
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(MatrixHeaderHeight)
                            .clip(RoundedCornerShape(6.dp))
                            .background(SurfaceDark)
                            .border(1.dp, BorderSubtle, RoundedCornerShape(6.dp))
                            .padding(horizontal = 6.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Text(
                            text = "PRICE",
                            color = TextMuted,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 14.sp,
                            softWrap = true
                        )
                    }

                    // Pinned Price Bands + Mid Spread Marker
                    heatmapState.bands.forEach { band ->
                        if (band.bandIndex == 3) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(MatrixMidDividerHeight)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(NeonCyan.copy(alpha = 0.14f))
                                    .padding(horizontal = 4.dp),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                Text(
                                    text = "MID",
                                    color = NeonCyan,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 14.sp,
                                    softWrap = true
                                )
                            }
                        }

                        val isAskZone = band.bandIndex < 3
                        val zoneTint = if (isAskZone) FieryRed else MintlayerGreen
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(MatrixBandCellHeight)
                                .clip(RoundedCornerShape(7.dp))
                                .background(SurfaceDark)
                                .border(
                                    width = 1.dp,
                                    color = zoneTint.copy(alpha = 0.42f),
                                    shape = RoundedCornerShape(7.dp)
                                )
                                .padding(horizontal = 6.dp, vertical = 4.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                Text(
                                    text = band.compactPriceLabel,
                                    color = zoneTint,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 14.sp,
                                    softWrap = true,
                                    modifier = Modifier
                                )
                                Text(
                                    text = if (isAskZone) "ASK" else "BID",
                                    color = TextSecondary,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 14.sp,
                                    softWrap = true
                                )
                            }
                        }
                    }

                    // Pinned Totals Footer Label
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(MatrixFooterHeight)
                            .clip(RoundedCornerShape(6.dp))
                            .background(SurfaceDark)
                            .border(1.dp, BorderSubtle, RoundedCornerShape(6.dp))
                            .padding(horizontal = 6.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Text(
                            text = "TOTAL",
                            color = WhaleGold,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 14.sp,
                            softWrap = true
                        )
                    }
                }

                // RIGHT SYNCHRONIZED HORIZONTALLY SCROLLABLE COLUMNS (ALL + EVERY ACTIVE EXCHANGE)
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(horizontalMatrixScroll)
                        .testTag("radar_heatmap_scroll_viewport")
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        // 1. Scrollable Column Headers: ALL + Every Venue
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val isAllSelected = activeExchangeFilter == null
                            Box(
                                modifier = Modifier
                                    .width(ScrollableVenueColumnWidth)
                                    .height(MatrixHeaderHeight)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(
                                        if (isAllSelected) NeonCyan.copy(alpha = 0.18f) else SurfaceDark
                                    )
                                    .border(
                                        width = 1.dp,
                                        color = if (isAllSelected) NeonCyan else BorderSubtle,
                                        shape = RoundedCornerShape(6.dp)
                                    )
                                    .clickable {
                                        userSelectedCoord = null to selectedBandIndex
                                        if (activeExchangeFilter != null) {
                                            onSelectExchangeFilter(null)
                                        }
                                    }
                                    .padding(horizontal = 6.dp)
                                    .testTag("heatmap_col_header_all"),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "ALL (${heatmapState.venues.size})",
                                    color = if (isAllSelected) NeonCyan else TextPrimary,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 14.sp,
                                    softWrap = true
                                )
                            }

                            heatmapState.venues.forEach { venue ->
                                val isFilteredVenue = activeExchangeFilter == venue
                                val venueColor = Color(venue.colorHex)
                                Box(
                                    modifier = Modifier
                                        .width(ScrollableVenueColumnWidth)
                                        .height(MatrixHeaderHeight)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(
                                            if (isFilteredVenue) venueColor.copy(alpha = 0.22f)
                                            else SurfaceDark
                                        )
                                        .border(
                                            width = if (isFilteredVenue) 1.5.dp else 1.dp,
                                            color = if (isFilteredVenue) venueColor else BorderSubtle,
                                            shape = RoundedCornerShape(6.dp)
                                        )
                                        .clickable {
                                            userSelectedCoord = venue to selectedBandIndex
                                        }
                                        .padding(horizontal = 6.dp)
                                        .testTag("heatmap_col_header_${venue.name.lowercase()}"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = venueHeaderShortCode(venue),
                                        color = if (isFilteredVenue) venueColor else TextPrimary,
                                        fontFamily = RobotoMonoFontFamily,
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 14.sp,
                                        softWrap = true
                                    )
                                }
                            }
                        }

                        // 2. Scrollable 6 Price-Band Matrix Rows + Mid Spread Divider
                        val totalMatrixRowWidth = ScrollableVenueColumnWidth * (1 + heatmapState.venues.size) +
                            5.dp * heatmapState.venues.size

                        heatmapState.bands.forEach { band ->
                            if (band.bandIndex == 3) {
                                Row(
                                    modifier = Modifier
                                        .width(totalMatrixRowWidth)
                                        .height(MatrixMidDividerHeight),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    HorizontalDivider(
                                        modifier = Modifier.weight(1f),
                                        color = NeonCyan.copy(alpha = 0.45f)
                                    )
                                    Text(
                                        text = " ${formatPriceLabelForDivider(heatmapState.referenceMidPrice)} ",
                                        color = NeonCyan,
                                        fontFamily = RobotoMonoFontFamily,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp,
                                        softWrap = true
                                    )
                                    HorizontalDivider(
                                        modifier = Modifier.weight(1f),
                                        color = NeonCyan.copy(alpha = 0.45f)
                                    )
                                }
                            }

                            Row(
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                // Leading Cross-Market "ALL" Aggregate Cell
                                val allSummary = heatmapState.bandSummaries[band.bandIndex]
                                val allMl = allSummary?.totalDensityMl ?: 0.0
                                val allUsd = allSummary?.usdValue ?: 0.0
                                val allBuyPct = allSummary?.buySharePercent ?: 50
                                val allDom = allSummary?.dominantSide ?: HeatmapDominantSide.NEUTRAL
                                val allIntensity = if (allMl > 0.0) {
                                    (allMl / maxAllBandDensityMl).toFloat().coerceIn(0.14f, 1f)
                                } else {
                                    0f
                                }
                                HeatmapMatrixDataCell(
                                    totalMl = allMl,
                                    usdValue = allUsd,
                                    buySharePercent = allBuyPct,
                                    normalizedIntensity = allIntensity,
                                    dominantSide = allDom,
                                    hasFills = (allSummary?.fillCount ?: 0) > 0,
                                    isSelected = activeCoord == (null to band.bandIndex),
                                    isPeak = false,
                                    semanticDesc = "All Exchanges ${band.rangeLabel} (Live), ${formatDetailMl(allMl)} ML, ${formatDetailUsd(allUsd)}",
                                    testTag = "heatmap_all_cell_${band.bandIndex}",
                                    onClick = { userSelectedCoord = null to band.bandIndex }
                                )

                                // Individual Venue Cells (supports any number of exchanges)
                                heatmapState.venues.forEach { venue ->
                                    val cell = heatmapState.cellAt(venue, band.bandIndex)
                                    val cellMl = cell?.totalDensityMl ?: 0.0
                                    val cellUsd = cell?.usdValue ?: (cellMl * effectiveSpot)
                                    val isPeak = peakCell != null &&
                                        peakCell.totalDensityMl > 0.0 &&
                                        peakCell.exchange == venue &&
                                        peakCell.bandIndex == band.bandIndex

                                    HeatmapMatrixDataCell(
                                        totalMl = cellMl,
                                        usdValue = cellUsd,
                                        buySharePercent = cell?.buySharePercent ?: 50,
                                        normalizedIntensity = cell?.normalizedIntensity ?: 0f,
                                        dominantSide = cell?.dominantSide ?: HeatmapDominantSide.NEUTRAL,
                                        hasFills = (cell?.fillCount ?: 0) > 0,
                                        isSelected = activeCoord == (venue to band.bandIndex),
                                        isPeak = isPeak,
                                        semanticDesc = "${venue.displayName} ${band.rangeLabel} (Live), ${cell?.fillCount ?: 0} fills, ${formatDetailMl(cellMl)} ML, ${formatDetailUsd(cellUsd)}",
                                        testTag = "heatmap_cell_${venue.name.lowercase()}_${band.bandIndex}",
                                        onClick = { userSelectedCoord = venue to band.bandIndex }
                                    )
                                }
                            }
                        }

                        // 3. Scrollable Column Totals Footer Row (Total ML + Buy% Split per Venue)
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            VenueColumnFooterSummary(
                                totalMl = totalCombinedMl,
                                buySharePercent = overallBuyPct,
                                accentColor = NeonCyan,
                                testTag = "heatmap_col_footer_all"
                            )

                            heatmapState.venues.forEach { venue ->
                                val vMl = heatmapState.venueTotalsMl[venue] ?: 0.0
                                val vBuyPct = heatmapState.venueBuySharePercent[venue] ?: 50
                                VenueColumnFooterSummary(
                                    totalMl = vMl,
                                    buySharePercent = vBuyPct,
                                    accentColor = Color(venue.colorHex),
                                    testTag = "heatmap_col_footer_${venue.name.lowercase()}"
                                )
                            }
                        }
                    }
                }
            }
        }

        // Selected Cell / Cross-Market Band Detail Readout Card + 1-Tap Radar Filter Button
        if (selectedBand != null && (selectedCell != null || selectedAllSummary != null)) {
            val detailTitle = if (selectedCell != null) {
                "${selectedCell.exchange.displayName} • ${selectedBand.zoneRoleLabel}"
            } else {
                "All ${heatmapState.venues.size} Exchanges • ${selectedBand.zoneRoleLabel}"
            }
            val detailTotalMl = selectedCell?.totalDensityMl ?: selectedAllSummary?.totalDensityMl ?: 0.0
            val detailExecMl = selectedCell?.executedMl ?: selectedAllSummary?.executedMl ?: 0.0
            val detailRestMl = selectedCell?.restingTotalMl ?: selectedAllSummary?.restingTotalMl ?: 0.0
            val detailFills = selectedCell?.fillCount ?: selectedAllSummary?.fillCount ?: 0
            val detailBuyPct = (selectedCell?.buySharePercent ?: selectedAllSummary?.buySharePercent ?: 50).coerceIn(0, 100)
            val detailSellPct = 100 - detailBuyPct
            val detailUsd = selectedCell?.usdValue?.takeIf { it > 0.0 }
                ?: selectedAllSummary?.usdValue?.takeIf { it > 0.0 }
                ?: (detailTotalMl * effectiveSpot)
            val detailDomSide = selectedCell?.dominantSide ?: selectedAllSummary?.dominantSide ?: HeatmapDominantSide.NEUTRAL
            val sideAccent = when (detailDomSide) {
                HeatmapDominantSide.BUY_BID -> MintlayerGreen
                HeatmapDominantSide.SELL_ASK -> FieryRed
                HeatmapDominantSide.NEUTRAL -> NeonCyan
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(SurfaceDark)
                    .border(1.dp, WhaleGold.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                    .padding(10.dp)
                    .testTag("radar_heatmap_detail_card"),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = detailTitle,
                        color = WhaleGold,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 14.sp,
                        softWrap = true
                    )
                    Text(
                        text = selectedBand.rangeLabel,
                        color = TextPrimary,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        softWrap = true
                    )
                }

                // Emphasized Total ML Depth + USD Value
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "Total Depth: ${formatDetailMl(detailTotalMl)} ML",
                        color = TextPrimary,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 14.sp,
                        softWrap = true
                    )
                    Text(
                        text = "${formatDetailUsd(detailUsd)} USD",
                        color = WhaleGold,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 14.sp,
                        softWrap = true
                    )
                }

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "Book: ${formatDetailMl(detailRestMl)} ML",
                        color = TextSecondary,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp,
                        softWrap = true
                    )
                    Text(
                        text = "Executed: ${formatDetailMl(detailExecMl)} ML ($detailFills)",
                        color = TextSecondary,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp,
                        softWrap = true
                    )
                }

                // Emphasized Buy/Bid vs Sell/Ask Split + Proportional Bar
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Buy/Sell Split: $detailBuyPct% Buy/Bid • $detailSellPct% Sell/Ask",
                        color = sideAccent,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        softWrap = true
                    )
                    BuySellSplitBar(
                        buyFraction = (detailBuyPct / 100f).coerceIn(0f, 1f),
                        hasVolume = detailTotalMl > 0.0,
                        barHeight = 7.dp
                    )
                }

                if (selectedCell != null) {
                    val isAlreadyFilteredToSelected = activeExchangeFilter == selectedCell.exchange
                    Button(
                        onClick = {
                            if (isAlreadyFilteredToSelected) {
                                onSelectExchangeFilter(null)
                            } else {
                                onSelectExchangeFilter(selectedCell.exchange)
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("radar_heatmap_filter_exchange_btn"),
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isAlreadyFilteredToSelected) {
                                WhaleGold
                            } else {
                                NeonCyan
                            }
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Default.FilterList,
                            contentDescription = null,
                            tint = Color(0xFF002229),
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (isAlreadyFilteredToSelected) {
                                "Showing ${selectedCell.exchange.displayName} • Show All Exchanges"
                            } else {
                                "Filter Radar to ${selectedCell.exchange.displayName}"
                            },
                            color = Color(0xFF002229),
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 14.sp,
                            softWrap = true
                        )
                    }
                } else if (activeExchangeFilter != null) {
                    Button(
                        onClick = { onSelectExchangeFilter(null) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("radar_heatmap_filter_exchange_btn"),
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = WhaleGold)
                    ) {
                        Icon(
                            imageVector = Icons.Default.FilterList,
                            contentDescription = null,
                            tint = Color(0xFF002229),
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Showing ${activeExchangeFilter.displayName} • Show All Exchanges",
                            color = Color(0xFF002229),
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 14.sp,
                            softWrap = true
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HeatmapMatrixDataCell(
    totalMl: Double,
    usdValue: Double,
    buySharePercent: Int,
    normalizedIntensity: Float,
    dominantSide: HeatmapDominantSide,
    hasFills: Boolean,
    isSelected: Boolean,
    isPeak: Boolean,
    semanticDesc: String,
    testTag: String,
    onClick: () -> Unit
) {
    val targetFill = interpolateD3DensityColor(normalizedIntensity, dominantSide)
    val animatedFill by animateColorAsState(
        targetValue = targetFill,
        animationSpec = tween(durationMillis = 280),
        label = "heatmapCellColor"
    )
    val hasVolume = totalMl > 0.0
    val buyFraction = (buySharePercent.coerceIn(0, 100) / 100f).coerceIn(0f, 1f)
    val mlLabel = formatCellCompactMl(totalMl)
    val usdLabel = if (hasVolume) formatCellCompactUsd(usdValue) else "$0"

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .width(ScrollableVenueColumnWidth)
            .height(MatrixBandCellHeight)
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(7.dp))
            .drawBehind {
                val r = 7.dp.toPx()
                drawRoundRect(
                    color = animatedFill,
                    cornerRadius = CornerRadius(r, r)
                )
                if (hasVolume) {
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                ObsidianBackground.copy(alpha = 0.14f),
                                ObsidianBackground.copy(alpha = 0.34f),
                                ObsidianBackground.copy(alpha = 0.52f)
                            )
                        ),
                        cornerRadius = CornerRadius(r, r)
                    )
                    val barHeight = 4.dp.toPx()
                    val yTop = size.height - barHeight
                    val buyW = size.width * buyFraction
                    if (buyW > 0f) {
                        drawRect(
                            color = MintlayerGreen,
                            topLeft = Offset(0f, yTop),
                            size = Size(buyW, barHeight)
                        )
                    }
                    if (buyW < size.width) {
                        drawRect(
                            color = FieryRed,
                            topLeft = Offset(buyW, yTop),
                            size = Size(size.width - buyW, barHeight)
                        )
                    }
                }
                if (hasFills) {
                    drawCircle(
                        color = WhaleGold,
                        radius = 3.dp.toPx(),
                        center = Offset(
                            x = size.width - 6.dp.toPx(),
                            y = 6.dp.toPx()
                        )
                    )
                }
                val strokeColor = when {
                    isSelected -> WhaleGold
                    isPeak -> NeonCyan.copy(alpha = 0.88f)
                    else -> BorderSubtle.copy(alpha = 0.65f)
                }
                val strokeWidth = if (isSelected) 2.dp.toPx() else 1.dp.toPx()
                drawRoundRect(
                    color = strokeColor,
                    cornerRadius = CornerRadius(r, r),
                    style = Stroke(width = strokeWidth)
                )
            }
            .clickable { onClick() }
            .padding(horizontal = 4.dp, vertical = 4.dp)
            .semantics { contentDescription = semanticDesc }
            .testTag(testTag)
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = mlLabel,
                color = if (hasVolume) Color.White else TextMuted,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = if (hasVolume) FontWeight.ExtraBold else FontWeight.Medium,
                fontSize = 14.sp,
                softWrap = true
            )
            Text(
                text = usdLabel,
                color = if (hasVolume) WhaleGold else TextMuted.copy(alpha = 0.75f),
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
                softWrap = true
            )
        }
    }
}

@Composable
private fun VenueColumnFooterSummary(
    totalMl: Double,
    buySharePercent: Int,
    accentColor: Color,
    testTag: String
) {
    val hasVolume = totalMl > 0.0
    val safeBuy = buySharePercent.coerceIn(0, 100)
    Column(
        modifier = Modifier
            .width(ScrollableVenueColumnWidth)
            .height(MatrixFooterHeight)
            .clip(RoundedCornerShape(6.dp))
            .background(SurfaceDark)
            .border(1.dp, accentColor.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
            .padding(horizontal = 5.dp, vertical = 4.dp)
            .testTag(testTag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = formatCellCompactMl(totalMl),
            color = if (hasVolume) TextPrimary else TextMuted,
            fontFamily = RobotoMonoFontFamily,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 14.sp,
            softWrap = true
        )
        Text(
            text = if (hasVolume) "${safeBuy}% Buy" else "0% Buy",
            color = if (!hasVolume) {
                TextMuted
            } else if (safeBuy >= 50) {
                MintlayerGreen
            } else {
                FieryRed
            },
            fontFamily = RobotoMonoFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 14.sp,
            softWrap = true
        )
    }
}

@Composable
private fun BuySellSplitBar(
    buyFraction: Float,
    hasVolume: Boolean,
    barHeight: Dp
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(barHeight)
            .clip(RoundedCornerShape(4.dp))
            .background(HeatmapEmptyCellColor)
    ) {
        if (hasVolume) {
            val cleanBuy = if (buyFraction.isFinite()) buyFraction else 0.5f
            val safeBuy = cleanBuy.coerceIn(0f, 1f)
            val safeSell = (1f - safeBuy).coerceIn(0f, 1f)
            if (safeBuy > 0.005f) {
                Box(
                    modifier = Modifier
                        .weight(safeBuy.coerceAtLeast(0.02f))
                        .fillMaxHeight()
                        .background(MintlayerGreen)
                )
            }
            if (safeSell > 0.005f) {
                Box(
                    modifier = Modifier
                        .weight(safeSell.coerceAtLeast(0.02f))
                        .fillMaxHeight()
                        .background(FieryRed)
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OrderBookDensityHeatmapBannerAndCard(
    heatmapState: OrderBookHeatmapState,
    spotPriceUsd: Double,
    activeExchangeFilter: ExchangeType?,
    isExpanded: Boolean,
    onToggleExpand: () -> Unit,
    onSelectExchangeFilter: (ExchangeType?) -> Unit,
    modifier: Modifier = Modifier
) {
    val spacing = currentCardSpacing()
    val peakCell = heatmapState.peakCell
    val peakBand = peakCell?.let { pk -> heatmapState.bands.getOrNull(pk.bandIndex) }

    val bannerSummaryText = when {
        peakCell != null && peakCell.totalDensityMl > 0.0 && peakBand != null -> {
            "${venueHeaderShortCode(peakCell.exchange)} ${peakBand.compactPriceLabel} • ${formatCellCompactMl(peakCell.totalDensityMl)} ML"
        }
        else -> "${heatmapState.venues.size} Venue Order Books"
    }

    val bannerAccent = when (peakCell?.dominantSide) {
        HeatmapDominantSide.BUY_BID -> MintlayerGreen
        HeatmapDominantSide.SELL_ASK -> FieryRed
        else -> NeonCyan
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = spacing.listContentPadding, vertical = 2.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(SurfaceElevated)
                .border(
                    width = 1.dp,
                    color = if (isExpanded) bannerAccent.copy(alpha = 0.65f) else BorderSubtle,
                    shape = RoundedCornerShape(10.dp)
                )
                .clickable { onToggleExpand() }
                .padding(horizontal = 10.dp, vertical = 6.dp)
                .semantics {
                    contentDescription = "Order-Book Density Heatmap, $bannerSummaryText. Tap to ${if (isExpanded) "collapse" else "expand"} heatmap."
                }
                .testTag("radar_orderbook_heatmap_banner"),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp)
            ) {
                MiniHeatmapMatrixIcon(
                    accentColor = bannerAccent,
                    modifier = Modifier.size(width = 22.dp, height = 18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "HEATMAP",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextSecondary,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    softWrap = true
                )
                Spacer(modifier = Modifier.width(6.dp))
                Box(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .clip(RoundedCornerShape(6.dp))
                        .background(bannerAccent.copy(alpha = 0.14f))
                        .border(1.dp, bannerAccent.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 7.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = bannerSummaryText,
                        color = bannerAccent,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 14.sp,
                        softWrap = true,
                        modifier = Modifier
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(SurfaceDark)
                    .border(1.dp, BorderSubtle, RoundedCornerShape(6.dp))
                    .padding(horizontal = 8.dp, vertical = 4.dp)
                    .testTag("radar_heatmap_toggle_btn")
            ) {
                Text(
                    text = "MAP",
                    color = NeonCyan,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    softWrap = true
                )
                Spacer(modifier = Modifier.width(2.dp))
                Icon(
                    imageVector = if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = if (isExpanded) "Collapse order-book heatmap" else "Expand order-book heatmap",
                    tint = NeonCyan,
                    modifier = Modifier.size(16.dp)
                )
            }
        }

        AnimatedVisibility(
            visible = isExpanded,
            enter = expandVertically(animationSpec = tween(240, easing = FastOutSlowInEasing)) +
                fadeIn(animationSpec = tween(220)),
            exit = shrinkVertically(animationSpec = tween(200, easing = FastOutSlowInEasing)) +
                fadeOut(animationSpec = tween(180))
        ) {
            OrderBookDensityHeatmapExpandablePanel(
                heatmapState = heatmapState,
                spotPriceUsd = spotPriceUsd,
                activeExchangeFilter = activeExchangeFilter,
                maxPanelHeight = 540.dp,
                onSelectExchangeFilter = onSelectExchangeFilter,
                onClose = onToggleExpand,
                modifier = Modifier.padding(top = 6.dp)
            )
        }
    }
}

private fun formatPriceLabelForDivider(price: Double): String {
    if (price <= 0.0) return "$0.0000"
    return when {
        price >= 1.0 -> String.format(Locale.US, "$%.3f", price)
        price >= 0.01 -> String.format(Locale.US, "$%.4f", price)
        else -> String.format(Locale.US, "$%.5f", price)
    }
}

@Composable
private fun MiniHeatmapMatrixIcon(
    accentColor: Color,
    heatmapState: OrderBookHeatmapState? = null,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val cols = 3
        val rows = 3
        val gap = 2.dp.toPx()
        val cellW = (size.width - gap * (cols - 1)) / cols
        val cellH = (size.height - gap * (rows - 1)) / rows
        val defaultAlphas = listOf(
            0.38f, 0.92f, 0.52f,
            0.84f, 0.62f, 0.96f,
            0.46f, 0.78f, 0.42f
        )
        val liveCells = heatmapState?.cells?.values
            ?.sortedByDescending { it.totalDensityMl }
            ?.take(cols * rows)
            .orEmpty()

        for (r in 0 until rows) {
            for (c in 0 until cols) {
                val idx = r * cols + c
                val liveCell = liveCells.getOrNull(idx)
                val alpha = if (liveCell != null && liveCell.totalDensityMl > 0.0) {
                    (0.36f + liveCell.normalizedIntensity.coerceIn(0f, 1f) * 0.62f).coerceIn(0.36f, 0.98f)
                } else {
                    defaultAlphas[idx]
                }
                val cellColor = when {
                    liveCell?.dominantSide == HeatmapDominantSide.BUY_BID -> MintlayerGreen
                    liveCell?.dominantSide == HeatmapDominantSide.SELL_ASK -> FieryRed
                    liveCell != null && liveCell.totalDensityMl > 0.0 -> NeonCyan
                    idx == 1 || idx == 5 -> accentColor
                    idx == 3 || idx == 7 -> MintlayerGreen
                    idx == 4 -> NeonCyan
                    else -> accentColor
                }
                drawRoundRect(
                    color = cellColor.copy(alpha = alpha),
                    topLeft = Offset(c * (cellW + gap), r * (cellH + gap)),
                    size = Size(cellW, cellH),
                    cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
                )
            }
        }
    }
}

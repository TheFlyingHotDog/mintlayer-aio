package com.example.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.CandlestickChart
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.HorizontalRule
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.ViewStream
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.ExchangeType
import com.example.ui.theme.AppThemeFlushCardShape
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.RobotoMonoFontFamily
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WhaleGold
import com.example.ui.theme.appTheme3dGlossPill
import com.example.ui.theme.appTheme3dSunkenWell
import com.example.ui.theme.appThemeTactileSurface
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val TERMINAL_TIMEFRAME_ORDER = listOf(
    ChartTimeframe.M1,
    ChartTimeframe.M5,
    ChartTimeframe.M15,
    ChartTimeframe.H1,
    ChartTimeframe.H4,
    ChartTimeframe.D1,
    ChartTimeframe.W1,
    ChartTimeframe.LINE
)

private class ChartViewportController(initialVisibleBars: Float) {
    var visibleBarsFloat by mutableFloatStateOf(initialVisibleBars)
    var rightOffsetBars by mutableFloatStateOf(DEFAULT_RIGHT_MARGIN_BARS)
    var manualPriceZoom by mutableFloatStateOf(1f)
    var inspectedTimestampMs by mutableStateOf<Long?>(null)
    var flingJob: Job? = null
    var lastTransitionSignature: String? = null
    var lastManualReloadNonce: Int = 0

    fun cancelFling() {
        flingJob?.cancel()
        flingJob = null
    }

    fun snapToLiveAutoFit(defaultVisibleBars: Float) {
        cancelFling()
        visibleBarsFloat = defaultVisibleBars
        rightOffsetBars = DEFAULT_RIGHT_MARGIN_BARS
        manualPriceZoom = 1f
        inspectedTimestampMs = null
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NativeSpotChartTerminal(
    selectedExchange: ExchangeType,
    venueDisplayLabel: String,
    spotPriceUsd: Double,
    sparkline: List<Double>,
    volume24hUsd: Double,
    selectedStyle: CanvasChartSeriesStyle,
    selectedTimeframeLabel: String,
    activeIndicators: Set<String>,
    manualReloadNonce: Int,
    reserveTopRightFloatingSpace: Boolean,
    onSelectStyle: (CanvasChartSeriesStyle) -> Unit,
    onSelectTimeframe: (String) -> Unit,
    onToggleIndicator: (String) -> Unit,
    modifier: Modifier = Modifier,
    venueKey: String = selectedExchange.name.lowercase(Locale.US),
    onChainTrades: List<com.example.data.model.Trade> = emptyList()
) {
    val uiDensity = LocalDensity.current
    val hostView = LocalView.current

    val activeTimeframe = remember(selectedTimeframeLabel) {
        ChartTimeframe.entries.firstOrNull {
            it.label.equals(selectedTimeframeLabel, ignoreCase = true)
        } ?: ChartTimeframe.M15
    }

    val effectiveStyle = if (activeTimeframe == ChartTimeframe.LINE) {
        CanvasChartSeriesStyle.AREA
    } else {
        selectedStyle
    }

    val defaultVisibleBars = activeTimeframe.candleCount.toFloat().coerceIn(24f, 76f)

    // Single permanent state holders — NEVER keyed on exchange/timeframe so pointerInput closures never go stale!
    val viewport = remember { ChartViewportController(defaultVisibleBars) }
    var candles by remember {
        mutableStateOf(
            getCachedExchangeCandles(venueKey, activeTimeframe) ?: buildTradingViewCandles(
                basePrice = spotPriceUsd.coerceAtLeast(0.0001),
                sparkline = sparkline,
                timeframe = activeTimeframe,
                exchange = selectedExchange,
                volume24hUsd = volume24hUsd.coerceAtLeast(25_000.0),
                onChainTrades = onChainTrades
            ).also { putCachedExchangeCandles(venueKey, activeTimeframe, it) }
        )
    }

    // Snap viewport to latest live candles at auto-fit scale & refresh on-chain OHLCV bars on switch/fill updates
    LaunchedEffect(venueKey, selectedExchange, activeTimeframe, manualReloadNonce, onChainTrades.size) {
        val signature = "$venueKey|${activeTimeframe.name}|$manualReloadNonce"
        val isManualRefresh = manualReloadNonce != viewport.lastManualReloadNonce
        viewport.lastManualReloadNonce = manualReloadNonce
        if (viewport.lastTransitionSignature != null && viewport.lastTransitionSignature != signature) {
            viewport.snapToLiveAutoFit(defaultVisibleBars)
        }
        viewport.lastTransitionSignature = signature

        if (isRobolectricUnitTest()) {
            val generated = buildTradingViewCandles(
                basePrice = spotPriceUsd.coerceAtLeast(0.0001),
                sparkline = sparkline,
                timeframe = activeTimeframe,
                exchange = selectedExchange,
                volume24hUsd = volume24hUsd.coerceAtLeast(25_000.0),
                onChainTrades = onChainTrades
            )
            putCachedExchangeCandles(venueKey, activeTimeframe, generated)
            candles = generated
            return@LaunchedEffect
        }

        val cached = if (!isManualRefresh && onChainTrades.isEmpty()) getCachedExchangeCandles(venueKey, activeTimeframe) else null
        if (cached != null) {
            candles = cached
        } else {
            val seeded = withContext(Dispatchers.Default) {
                buildTradingViewCandles(
                    basePrice = spotPriceUsd.coerceAtLeast(0.0001),
                    sparkline = sparkline,
                    timeframe = activeTimeframe,
                    exchange = selectedExchange,
                    volume24hUsd = volume24hUsd.coerceAtLeast(25_000.0),
                    onChainTrades = onChainTrades
                )
            }
            candles = seeded
        }

        while (isActive) {
            val fetched = fetchExchangeOhlcvCandles(
                exchange = selectedExchange,
                timeframe = activeTimeframe,
                fallbackBasePrice = spotPriceUsd.coerceAtLeast(0.0001),
                fallbackSparkline = sparkline,
                fallbackVolume24hUsd = volume24hUsd.coerceAtLeast(25_000.0),
                onChainTrades = onChainTrades
            )
            if (fetched.isNotEmpty()) {
                putCachedExchangeCandles(venueKey, activeTimeframe, fetched)
                candles = fetched
            }
            delay(10_000L)
        }
    }

    // 1-second wall-clock ticker read exclusively inside DrawScope so ticking never recomposes the UI tree
    val nowEpochMillisState = remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        if (isRobolectricUnitTest()) return@LaunchedEffect
        while (isActive) {
            delay(1_000L)
            nowEpochMillisState.longValue = System.currentTimeMillis()
        }
    }

    val liveCandles = remember(candles, spotPriceUsd) {
        if (candles.isEmpty() || spotPriceUsd <= 0.00001) {
            candles
        } else {
            updateRightmostLiveCandle(candles, spotPriceUsd)
        }
    }

    val heikinAshiAll = remember(liveCandles, effectiveStyle) {
        if (effectiveStyle == CanvasChartSeriesStyle.HEIKIN_ASHI) {
            computeHeikinAshiBars(liveCandles)
        } else {
            emptyList()
        }
    }

    val coroutineScope = rememberCoroutineScope()
    val configuration = LocalConfiguration.current
    val isCompactPortrait = configuration.screenWidthDp < 600 &&
        configuration.screenWidthDp <= configuration.screenHeightDp

    var activeTool by remember { mutableStateOf(CanvasDrawingTool.CROSSHAIR) }
    var isToolTipDismissed by remember { mutableStateOf(false) }
    var isRailCollapsed by remember { mutableStateOf(isCompactPortrait) }
    val drawings = remember { mutableStateListOf<NativeChartDrawing>() }
    var anchor1 by remember { mutableStateOf<ChartAnchorPoint?>(null) }
    var anchor2 by remember { mutableStateOf<ChartAnchorPoint?>(null) }
    var livePointerAnchor by remember { mutableStateOf<ChartAnchorPoint?>(null) }

    var showStyleDropdown by remember { mutableStateOf(false) }
    var showIndicatorsDropdown by remember { mutableStateOf(false) }

    val totalBars = liveCandles.size
    val maxAllowedVisibleBars = max(120f, totalBars.toFloat().coerceAtMost(MAX_VISIBLE_BARS_FLOAT))
    val safeVisibleBars = viewport.visibleBarsFloat.coerceIn(MIN_VISIBLE_BARS_FLOAT, maxAllowedVisibleBars)
    val minRightOffset = -safeVisibleBars * 0.72f
    val maxRightOffset = (totalBars.toFloat() - safeVisibleBars * 0.18f).coerceAtLeast(0f)
    val clampedRightOffset = viewport.rightOffsetBars.coerceIn(minRightOffset, maxRightOffset)
    val manualPriceZoom = viewport.manualPriceZoom
    val inspectedTimestampMs = viewport.inspectedTimestampMs

    val rightEdgeCoord = (liveCandles.lastIndex.coerceAtLeast(0).toFloat() + 1.0f) - clampedRightOffset
    val leftEdgeCoord = rightEdgeCoord - safeVisibleBars
    val visFirstIdx = floor(leftEdgeCoord - 0.5f).toInt().coerceIn(0, liveCandles.lastIndex.coerceAtLeast(0))
    val visLastIdx = ceil(rightEdgeCoord + 0.5f).toInt().coerceIn(0, liveCandles.lastIndex.coerceAtLeast(0))
    val priceRangeStartIdx = min(visFirstIdx, visLastIdx)
    val priceRangeEndIdx = max(visFirstIdx, visLastIdx)

    val activeOscillator = remember(activeIndicators) {
        listOf("MACD", "RSI", "KDJ", "WR").firstOrNull { it in activeIndicators }
    }
    val activeStudyCount = remember(activeIndicators) {
        activeIndicators.count { it in ALL_KNOWN_STUDY_KEYS }
    }

    val inspectedCandle = remember(liveCandles, priceRangeEndIdx, inspectedTimestampMs) {
        if (liveCandles.isEmpty()) null
        else if (inspectedTimestampMs != null) {
            liveCandles.minByOrNull { abs(it.timestamp - inspectedTimestampMs) }
        } else {
            liveCandles.last()
        }
    }

    val isAutoFit = abs(manualPriceZoom - 1f) < 0.02f &&
        abs(clampedRightOffset - DEFAULT_RIGHT_MARGIN_BARS) < 0.75f

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MexcBgDark)
            .testTag("spot_canvas_terminal_surface")
    ) {
        // 1. Slim Top TradingView-Modeled 3D Beveled Control Bar (Timeframes + Chart Style + fx Indicators)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .appThemeTactileSurface(shape = AppThemeFlushCardShape)
                .background(MexcSurfaceCard)
                .padding(
                    start = 6.dp,
                    end = if (reserveTopRightFloatingSpace) 68.dp else 8.dp,
                    top = 2.dp,
                    bottom = 3.dp
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TERMINAL_TIMEFRAME_ORDER.forEach { tf ->
                    val isSelected = tf == activeTimeframe
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(6.dp))
                            .appTheme3dGlossPill(
                                containerColor = if (isSelected) MexcBullGreen.copy(alpha = 0.24f) else MexcSurfaceElevated,
                                accentColor = if (isSelected) MexcBullGreen else NeonCyan,
                                cornerRadius = 6.dp,
                                isSelected = isSelected
                            )
                            .clickable {
                                onSelectTimeframe(tf.label)
                            }
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                            .testTag("tv_tf_${tf.label.lowercase()}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = tf.label,
                            color = if (isSelected) MexcBullGreen else TextSecondary,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.SemiBold,
                            fontSize = 14.sp,
                            softWrap = true
                        )
                    }
                }

                // Chart Series Style Selector 3D Keycap Pill (Candlesticks, Hollow Candles, Heikin Ashi, Area Line)
                Box {
                    Row(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(6.dp))
                            .appTheme3dGlossPill(
                                containerColor = MexcSurfaceElevated,
                                accentColor = WhaleGold,
                                cornerRadius = 6.dp,
                                isSelected = true
                            )
                            .clickable { showStyleDropdown = !showStyleDropdown }
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                            .testTag("tv_style_selector_btn"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Icon(
                            imageVector = if (effectiveStyle == CanvasChartSeriesStyle.AREA) {
                                Icons.AutoMirrored.Filled.ShowChart
                            } else {
                                Icons.Default.CandlestickChart
                            },
                            contentDescription = "Select Chart Style",
                            tint = WhaleGold,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = effectiveStyle.shortLabel,
                            color = WhaleGold,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            softWrap = true
                        )
                        Icon(
                            imageVector = Icons.Default.ArrowDropDown,
                            contentDescription = null,
                            tint = TextSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                    }

                    DropdownMenu(
                        expanded = showStyleDropdown,
                        onDismissRequest = { showStyleDropdown = false },
                        modifier = Modifier
                            .widthIn(min = 240.dp, max = 310.dp)
                            .background(MexcSurfaceElevated)
                            .border(1.dp, MexcPanelBorder, RoundedCornerShape(10.dp))
                    ) {
                        Text(
                            text = "CHART SERIES STYLE",
                            color = WhaleGold,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 14.sp,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                        )
                        CanvasChartSeriesStyle.entries.forEach { styleOpt ->
                            val active = effectiveStyle == styleOpt
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = styleOpt.menuTitle,
                                        color = if (active) WhaleGold else TextPrimary,
                                        fontFamily = RobotoMonoFontFamily,
                                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                        fontSize = 14.sp,
                                        softWrap = true
                                    )
                                },
                                trailingIcon = if (active) {
                                    {
                                        Icon(
                                            imageVector = Icons.Default.Check,
                                            contentDescription = "Selected",
                                            tint = WhaleGold,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                } else null,
                                onClick = {
                                    onSelectStyle(styleOpt)
                                    showStyleDropdown = false
                                },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag(styleOpt.testTag)
                            )
                        }
                    }
                }
            }

            // 'fx' Technical Indicators Button + Popover (MA 20/50/100/200, EMA 20/50/100/200, Overlays, Oscillators)
            Box {
                Row(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(6.dp))
                        .appTheme3dGlossPill(
                            containerColor = if (activeStudyCount > 0) NeonCyan.copy(alpha = 0.22f) else MexcSurfaceElevated,
                            accentColor = NeonCyan,
                            cornerRadius = 6.dp,
                            isSelected = activeStudyCount > 0
                        )
                        .clickable { showIndicatorsDropdown = !showIndicatorsDropdown }
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                        .testTag("tv_indicators_btn"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Tune,
                        contentDescription = "Technical Indicators Menu",
                        tint = NeonCyan,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = if (activeStudyCount > 0) "fx ($activeStudyCount)" else "fx",
                        color = NeonCyan,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 14.sp,
                        softWrap = true
                    )
                }

                DropdownMenu(
                    expanded = showIndicatorsDropdown,
                    onDismissRequest = { showIndicatorsDropdown = false },
                    modifier = Modifier
                        .widthIn(min = 296.dp, max = 368.dp)
                        .heightIn(max = 460.dp)
                        .background(MexcSurfaceElevated)
                        .border(1.dp, MexcPanelBorder, RoundedCornerShape(10.dp))
                ) {
                    Text(
                        text = "SIMPLE MOVING AVERAGE (MA)",
                        color = Ma20Gold,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 14.sp,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                    )
                    PeriodRibbonToggleGrid(
                        studies = NATIVE_MA_STUDIES,
                        activeIndicators = activeIndicators,
                        onToggleIndicator = onToggleIndicator
                    )

                    HorizontalDivider(
                        color = BorderSubtle.copy(alpha = 0.65f),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )

                    Text(
                        text = "EXPONENTIAL MA (EMA)",
                        color = Ema20Cyan,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 14.sp,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                    )
                    PeriodRibbonToggleGrid(
                        studies = NATIVE_EMA_STUDIES,
                        activeIndicators = activeIndicators,
                        onToggleIndicator = onToggleIndicator
                    )

                    HorizontalDivider(
                        color = BorderSubtle.copy(alpha = 0.65f),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )

                    Text(
                        text = "PRICE & VOLUME OVERLAYS",
                        color = MexcBullGreen,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 14.sp,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                    )
                    NATIVE_OVERLAY_STUDIES.forEach { opt ->
                        StudyMenuRowItem(
                            option = opt,
                            enabled = opt.key in activeIndicators,
                            onClick = { onToggleIndicator(opt.key) }
                        )
                    }

                    HorizontalDivider(
                        color = BorderSubtle.copy(alpha = 0.65f),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )

                    Text(
                        text = "SUB-CHART OSCILLATORS (1 ACTIVE)",
                        color = NeonCyan,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 14.sp,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                    )
                    NATIVE_OSCILLATOR_STUDIES.forEach { opt ->
                        StudyMenuRowItem(
                            option = opt,
                            enabled = opt.key in activeIndicators,
                            onClick = { onToggleIndicator(opt.key) }
                        )
                    }
                }
            }
        }

        HorizontalDivider(color = MexcPanelBorder, thickness = 1.dp)

        // 2. Single-Line Scrollable >= 14sp Live OHLCV & Active Study Readout Strip (Zero Truncation, Max Vertical Chart Space)
        if (inspectedCandle != null) {
            val c = inspectedCandle
            val isBull = c.close >= c.open
            val barPct = if (c.open > 0.0) ((c.close - c.open) / c.open) * 100.0 else 0.0
            val ohlcColor = if (isBull) MexcBullGreen else MexcBearRed

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .appTheme3dSunkenWell(
                        containerColor = MexcBgDark,
                        accentColor = ohlcColor,
                        cornerRadius = 0.dp
                    )
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 8.dp, vertical = 3.dp)
                    .testTag("tv_ohlcv_legend_strip"),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "$venueDisplayLabel • ${activeTimeframe.label} • ${effectiveStyle.shortLabel}",
                    color = TextPrimary,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 14.sp,
                    softWrap = true
                )
                Text(
                    text = "O ${formatSpotUsd(c.open)} H ${formatSpotUsd(c.high)} L ${formatSpotUsd(c.low)} C ${formatSpotUsd(c.close)} (${if (barPct >= 0) "+" else ""}${String.format(Locale.US, "%.2f", barPct)}%)",
                    color = ohlcColor,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    softWrap = true
                )
                Text(
                    text = "Vol ${formatCompactMlVol(c.volumeMl)} ML",
                    color = TextSecondary,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp,
                    softWrap = true
                )
                (NATIVE_MA_STUDIES + NATIVE_EMA_STUDIES).forEach { study ->
                    if (study.key in activeIndicators) {
                        Text(
                            text = "${study.shortChipLabel} ${formatSpotUsd(c.studyValueForKey(study.key))}",
                            color = study.color,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp,
                            softWrap = true
                        )
                    }
                }
                if ("BOLL" in activeIndicators) {
                    Text(
                        text = "BB ${formatSpotUsd(c.bbLower)}–${formatSpotUsd(c.bbUpper)}",
                        color = Ma100Violet,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp,
                        softWrap = true
                    )
                }
                if ("SAR" in activeIndicators) {
                    Text(
                        text = "SAR ${formatSpotUsd(c.sar)}",
                        color = Ema100Amber,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp,
                        softWrap = true
                    )
                }
            }
            HorizontalDivider(color = MexcGridLine, thickness = 1.dp)
        }

        // 3. Main TradingView-Modeled Workspace: Left Drawing Sidebar + Multi-Pane Canvas + Right Scale
        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            if (!isRailCollapsed) {
                LeftDrawingToolsSidebar(
                    activeTool = activeTool,
                    hasDrawings = drawings.isNotEmpty() || anchor1 != null,
                    onSelectTool = { next ->
                        activeTool = if (activeTool == next && next != CanvasDrawingTool.CROSSHAIR) {
                            CanvasDrawingTool.CROSSHAIR
                        } else {
                            next
                        }
                        isToolTipDismissed = false
                        anchor1 = null
                        anchor2 = null
                        livePointerAnchor = null
                    },
                    onUndo = {
                        if (anchor1 != null) {
                            anchor1 = null
                            anchor2 = null
                            livePointerAnchor = null
                        } else if (drawings.isNotEmpty()) {
                            drawings.removeAt(drawings.lastIndex)
                        }
                    },
                    onClearDrawings = {
                        anchor1 = null
                        anchor2 = null
                        livePointerAnchor = null
                        drawings.clear()
                        activeTool = CanvasDrawingTool.CROSSHAIR
                        isToolTipDismissed = false
                    },
                    onCollapse = { isRailCollapsed = true }
                )
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .fillMaxHeight()
                        .background(MexcPanelBorder)
                )
            }

            // Right Multi-Pane Chart Column (Main Price Canvas + Optional Oscillator Sub-Pane + Shared UTC Time Axis)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            ) {
                var mainCanvasSize by remember { mutableStateOf(IntSize.Zero) }
                val yAxisGutterWidthDp = 56.dp
                val yAxisGutterWidthPx = with(uiDensity) { yAxisGutterWidthDp.toPx() }
                val plotWidthPx = (mainCanvasSize.width.toFloat() - yAxisGutterWidthPx).coerceAtLeast(60f)

                val showVolume = "VOL" in activeIndicators
                val showBoll = "BOLL" in activeIndicators
                val showSar = "SAR" in activeIndicators
                val allMaEmaStudies = remember { NATIVE_MA_STUDIES + NATIVE_EMA_STUDIES }
                val rememberedGridDash = remember { PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f) }
                val rememberedEmaDash = remember(uiDensity.density) {
                    PathEffect.dashPathEffect(floatArrayOf(12f * uiDensity.density, 6f * uiDensity.density), 0f)
                }
                val mainPathA = remember { Path() }
                val mainPathB = remember { Path() }
                val mainPathC = remember { Path() }
                val mainPathD = remember { Path() }

                // Compute dynamic auto-fit price range across visible continuous candle window & active moving averages
                val (minPriceBound, maxPriceBound) = remember(
                    liveCandles,
                    heikinAshiAll,
                    priceRangeStartIdx,
                    priceRangeEndIdx,
                    effectiveStyle,
                    activeIndicators,
                    manualPriceZoom
                ) {
                    if (liveCandles.isEmpty()) {
                        Pair(0.01, 0.02)
                    } else {
                        var lo = Double.POSITIVE_INFINITY
                        var hi = Double.NEGATIVE_INFINITY
                        for (i in priceRangeStartIdx..priceRangeEndIdx) {
                            val bar = liveCandles[i]
                            if (effectiveStyle == CanvasChartSeriesStyle.AREA) {
                                lo = min(lo, bar.close)
                                hi = max(hi, bar.close)
                            } else if (effectiveStyle == CanvasChartSeriesStyle.HEIKIN_ASHI && i < heikinAshiAll.size) {
                                val ha = heikinAshiAll[i]
                                lo = min(lo, ha.low)
                                hi = max(hi, ha.high)
                            } else {
                                lo = min(lo, bar.low)
                                hi = max(hi, bar.high)
                            }
                            if (showBoll) {
                                lo = min(lo, bar.bbLower)
                                hi = max(hi, bar.bbUpper)
                            }
                            if (showSar) {
                                lo = min(lo, bar.sar)
                                hi = max(hi, bar.sar)
                            }
                            (NATIVE_MA_STUDIES + NATIVE_EMA_STUDIES).forEach { st ->
                                if (st.key in activeIndicators) {
                                    val v = bar.studyValueForKey(st.key)
                                    lo = min(lo, v)
                                    hi = max(hi, v)
                                }
                            }
                        }
                        if (!lo.isFinite() || !hi.isFinite() || hi <= lo) {
                            val mid = liveCandles.last().close.coerceAtLeast(0.0001)
                            lo = mid * 0.98
                            hi = mid * 1.02
                        }
                        val rawSpan = (hi - lo).coerceAtLeast(lo * 0.004)
                        val midPx = (hi + lo) * 0.5
                        val scaledHalf = (rawSpan * 0.56) * manualPriceZoom.toDouble()
                        Pair((midPx - scaledHalf).coerceAtLeast(0.000001), midPx + scaledHalf)
                    }
                }

                val plotTopMarginPx = with(uiDensity) { 10.dp.toPx() }
                val plotBottomMarginPx = with(uiDensity) {
                    if (showVolume) 54.dp.toPx() else 12.dp.toPx()
                }
                val plotBottomPx = (mainCanvasSize.height.toFloat() - plotBottomMarginPx)
                    .coerceAtLeast(plotTopMarginPx + 24f)

                val viewportGeometry = remember(
                    liveCandles,
                    activeTimeframe,
                    plotWidthPx,
                    plotTopMarginPx,
                    plotBottomPx,
                    safeVisibleBars,
                    clampedRightOffset,
                    minPriceBound,
                    maxPriceBound
                ) {
                    CanvasViewportGeometry(
                        allCandles = liveCandles,
                        stepMillis = activeTimeframe.stepMillis,
                        plotWidthPx = plotWidthPx,
                        plotTopPx = plotTopMarginPx,
                        plotBottomPx = plotBottomPx,
                        visibleBarsFloat = safeVisibleBars,
                        rightOffsetBars = clampedRightOffset,
                        minPrice = minPriceBound,
                        maxPrice = maxPriceBound
                    )
                }

                val currentGeoState = rememberUpdatedState(viewportGeometry)
                val currentCandlesState = rememberUpdatedState(liveCandles)
                val currentMaxVisBarsState = rememberUpdatedState(maxAllowedVisibleBars)
                val currentGeo by currentGeoState
                val currentCandles by currentCandlesState
                val currentMaxVisBars by currentMaxVisBarsState
                val currentDefaultVisibleBars by rememberUpdatedState(defaultVisibleBars)

                val textSize14Px = with(uiDensity) { 14.sp.toPx() }
                val regularMonoPaint = remember(textSize14Px) { createNativeMonospaceTextPaint(textSize14Px, bold = false) }
                val boldMonoPaint = remember(textSize14Px) { createNativeMonospaceTextPaint(textSize14Px, bold = true) }

                // 3A. Main Price, Overlays & Anchored Drawings Canvas
                Box(
                    modifier = Modifier
                        .weight(if (activeOscillator != null) 0.75f else 1f)
                        .fillMaxWidth()
                        .onSizeChanged { mainCanvasSize = it }
                ) {
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            // Keyed on activeTool while mutating permanent `viewport` controller directly!
                            .pointerInput(activeTool) {
                                val minDragCommitPx = 18.dp.toPx()
                                val minHorizPinchSpanPx = 28.dp.toPx()
                                val tapSlopPx = 10.dp.toPx()
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    // Never place drawings or pan when a top overlay (e.g., dismissible tool tip) consumed touch!
                                    if (down.isConsumed) {
                                        return@awaitEachGesture
                                    }
                                    // Immediately halt any running momentum fling when finger touches the chart
                                    viewport.cancelFling()
                                    // Right Y-Axis gutter is handled by its dedicated drag-to-scale box
                                    if (down.position.x >= currentGeo.plotWidthPx) {
                                        return@awaitEachGesture
                                    }
                                    hostView.parent?.requestDisallowInterceptTouchEvent(true)
                                    try {
                                        if (activeTool != CanvasDrawingTool.CROSSHAIR) {
                                            val downAnchor = currentGeo.offsetToAnchor(down.position)
                                            livePointerAnchor = downAnchor
                                            var latestPos = down.position

                                            if (activeTool == CanvasDrawingTool.HORIZONTAL_RAY) {
                                                do {
                                                    val ev = awaitPointerEvent()
                                                    ev.changes.forEach { ch ->
                                                        latestPos = ch.position
                                                        livePointerAnchor = currentGeo.offsetToAnchor(latestPos)
                                                        ch.consume()
                                                    }
                                                } while (ev.changes.any { it.pressed })
                                                drawings.add(
                                                    NativeChartDrawing.HorizontalRay(
                                                        currentGeo.offsetToAnchor(latestPos)
                                                    )
                                                )
                                                livePointerAnchor = null
                                                activeTool = CanvasDrawingTool.CROSSHAIR
                                                isToolTipDismissed = false
                                                return@awaitEachGesture
                                            }

                                            if (activeTool == CanvasDrawingTool.PRICE_CHANNEL) {
                                                if (anchor1 == null) {
                                                    anchor1 = downAnchor
                                                    do {
                                                        val ev = awaitPointerEvent()
                                                        ev.changes.forEach { ch ->
                                                            latestPos = ch.position
                                                            livePointerAnchor = currentGeo.offsetToAnchor(latestPos)
                                                            ch.consume()
                                                        }
                                                    } while (ev.changes.any { it.pressed })
                                                    val draggedDist = hypot(
                                                        latestPos.x - down.position.x,
                                                        latestPos.y - down.position.y
                                                    )
                                                    if (draggedDist >= minDragCommitPx) {
                                                        anchor2 = currentGeo.offsetToAnchor(latestPos)
                                                    }
                                                } else if (anchor2 == null) {
                                                    do {
                                                        val ev = awaitPointerEvent()
                                                        ev.changes.forEach { ch ->
                                                            latestPos = ch.position
                                                            livePointerAnchor = currentGeo.offsetToAnchor(latestPos)
                                                            ch.consume()
                                                        }
                                                    } while (ev.changes.any { it.pressed })
                                                    anchor2 = currentGeo.offsetToAnchor(latestPos)
                                                } else {
                                                    do {
                                                        val ev = awaitPointerEvent()
                                                        ev.changes.forEach { ch ->
                                                            latestPos = ch.position
                                                            livePointerAnchor = currentGeo.offsetToAnchor(latestPos)
                                                            ch.consume()
                                                        }
                                                    } while (ev.changes.any { it.pressed })
                                                    val third = currentGeo.offsetToAnchor(latestPos)
                                                    val offsetUsd = third.priceUsd - anchor2!!.priceUsd
                                                    drawings.add(
                                                        NativeChartDrawing.PriceChannel(
                                                            p1 = anchor1!!,
                                                            p2 = anchor2!!,
                                                            priceOffsetUsd = offsetUsd
                                                        )
                                                    )
                                                    anchor1 = null
                                                    anchor2 = null
                                                    livePointerAnchor = null
                                                    activeTool = CanvasDrawingTool.CROSSHAIR
                                                    isToolTipDismissed = false
                                                }
                                                return@awaitEachGesture
                                            }

                                            // 2-Point Tools: Trendline, Fibonacci Retracement, Price & Bar Measure
                                            if (anchor1 == null) {
                                                anchor1 = downAnchor
                                                do {
                                                    val ev = awaitPointerEvent()
                                                    ev.changes.forEach { ch ->
                                                        latestPos = ch.position
                                                        livePointerAnchor = currentGeo.offsetToAnchor(latestPos)
                                                        ch.consume()
                                                    }
                                                } while (ev.changes.any { it.pressed })
                                                val dist = hypot(
                                                    latestPos.x - down.position.x,
                                                    latestPos.y - down.position.y
                                                )
                                                if (dist >= minDragCommitPx) {
                                                    val second = currentGeo.offsetToAnchor(latestPos)
                                                    drawings.add(buildTwoPointDrawing(activeTool, anchor1!!, second))
                                                    anchor1 = null
                                                    livePointerAnchor = null
                                                    activeTool = CanvasDrawingTool.CROSSHAIR
                                                    isToolTipDismissed = false
                                                }
                                            } else {
                                                do {
                                                    val ev = awaitPointerEvent()
                                                    ev.changes.forEach { ch ->
                                                        latestPos = ch.position
                                                        livePointerAnchor = currentGeo.offsetToAnchor(latestPos)
                                                        ch.consume()
                                                    }
                                                } while (ev.changes.any { it.pressed })
                                                val second = currentGeo.offsetToAnchor(latestPos)
                                                drawings.add(buildTwoPointDrawing(activeTool, anchor1!!, second))
                                                anchor1 = null
                                                livePointerAnchor = null
                                                activeTool = CanvasDrawingTool.CROSSHAIR
                                                isToolTipDismissed = false
                                            }
                                            return@awaitEachGesture
                                        }

                                        // Default TradingView Free Sub-Pixel Pan + Momentum Fling + Focal-Point Pinch-to-Skinny Zoom
                                        val velocityTracker = VelocityTracker()
                                        velocityTracker.addPosition(down.uptimeMillis, down.position)
                                        var totalMovePx = 0f
                                        var latestPos = down.position
                                        var hadMultiTouch = false

                                        do {
                                            val event = awaitPointerEvent()
                                            val pressedChanges = event.changes.filter { it.pressed }

                                            if (pressedChanges.size >= 2) {
                                                hadMultiTouch = true
                                                val p0 = pressedChanges[0]
                                                val p1 = pressedChanges[1]

                                                val prevSpanX = abs(p0.previousPosition.x - p1.previousPosition.x)
                                                val currSpanX = abs(p0.position.x - p1.position.x)
                                                val prevDist = hypot(
                                                    p0.previousPosition.x - p1.previousPosition.x,
                                                    p0.previousPosition.y - p1.previousPosition.y
                                                )
                                                val currDist = hypot(
                                                    p0.position.x - p1.position.x,
                                                    p0.position.y - p1.position.y
                                                )
                                                val radialZoom = event.calculateZoom()
                                                val rawZoom = if (
                                                    prevSpanX >= minHorizPinchSpanPx &&
                                                    currSpanX > 8f &&
                                                    abs(currSpanX - prevSpanX) >= abs(currDist - prevDist) * 0.60f
                                                ) {
                                                    currSpanX / prevSpanX
                                                } else {
                                                    radialZoom
                                                }

                                                val plotW = currentGeo.plotWidthPx.coerceAtLeast(1f)
                                                val prevCentroidX = ((p0.previousPosition.x + p1.previousPosition.x) * 0.5f)
                                                    .coerceIn(0f, plotW)
                                                val currCentroidX = ((p0.position.x + p1.position.x) * 0.5f)
                                                    .coerceIn(0f, plotW)

                                                if (rawZoom.isFinite() && rawZoom > 0f) {
                                                    val safeZoom = rawZoom.coerceIn(0.72f, 1.38f)
                                                    val oldVis = viewport.visibleBarsFloat
                                                        .coerceIn(MIN_VISIBLE_BARS_FLOAT, currentMaxVisBars)
                                                    val newVis = (oldVis / safeZoom)
                                                        .coerceIn(MIN_VISIBLE_BARS_FLOAT, currentMaxVisBars)
                                                    val oldMinOff = -oldVis * 0.72f
                                                    val oldMaxOff = (currentCandles.size.toFloat() - oldVis * 0.18f)
                                                        .coerceAtLeast(0f)
                                                    val baseOff = viewport.rightOffsetBars.coerceIn(oldMinOff, oldMaxOff)
                                                    val newMinOff = -newVis * 0.72f
                                                    val newMaxOff = (currentCandles.size.toFloat() - newVis * 0.18f)
                                                        .coerceAtLeast(0f)
                                                    val newOffset = (
                                                        baseOff +
                                                            (1f - prevCentroidX / plotW) * oldVis -
                                                            (1f - currCentroidX / plotW) * newVis
                                                        ).coerceIn(newMinOff, newMaxOff)

                                                    viewport.visibleBarsFloat = newVis
                                                    viewport.rightOffsetBars = newOffset
                                                }
                                                event.changes.forEach { it.consume() }
                                            } else if (pressedChanges.size == 1 && !hadMultiTouch) {
                                                val change = pressedChanges[0]
                                                velocityTracker.addPosition(change.uptimeMillis, change.position)
                                                val dx = change.position.x - change.previousPosition.x
                                                val dy = change.position.y - change.previousPosition.y
                                                totalMovePx += hypot(dx, dy)
                                                latestPos = change.position

                                                val visNow = viewport.visibleBarsFloat
                                                    .coerceIn(MIN_VISIBLE_BARS_FLOAT, currentMaxVisBars)
                                                val slotWNow = (currentGeo.plotWidthPx / visNow).coerceAtLeast(0.2f)
                                                if (abs(dx) > 0.05f) {
                                                    val deltaBars = dx / slotWNow
                                                    val minOff = -visNow * 0.72f
                                                    val maxOff = (currentCandles.size.toFloat() - visNow * 0.18f)
                                                        .coerceAtLeast(0f)
                                                    val baseOff = viewport.rightOffsetBars.coerceIn(minOff, maxOff)
                                                    viewport.rightOffsetBars = (baseOff + deltaBars)
                                                        .coerceIn(minOff, maxOff)
                                                }
                                                event.changes.forEach { it.consume() }
                                            } else {
                                                event.changes.forEach { it.consume() }
                                            }
                                        } while (event.changes.any { it.pressed })

                                        if (!hadMultiTouch && totalMovePx < tapSlopPx && currentCandles.isNotEmpty()) {
                                            // Clean single tap toggles crosshair inspection on the tapped candle
                                            val idx = currentGeo.xToNearestGlobalIndex(latestPos.x)
                                            val tappedTs = currentCandles[idx].timestamp
                                            viewport.inspectedTimestampMs = if (viewport.inspectedTimestampMs == tappedTs) {
                                                null
                                            } else {
                                                tappedTs
                                            }
                                        } else if (!hadMultiTouch && currentCandles.isNotEmpty()) {
                                            // TradingView-style horizontal momentum glide on flick release
                                            val velPxPerSec = velocityTracker.calculateVelocity().x
                                            val visNow = viewport.visibleBarsFloat
                                                .coerceIn(MIN_VISIBLE_BARS_FLOAT, currentMaxVisBars)
                                            val slotWNow = (currentGeo.plotWidthPx / visNow).coerceAtLeast(0.2f)
                                            if (abs(velPxPerSec) > 140f) {
                                                val velBarsPerSec = (velPxPerSec / slotWNow).coerceIn(-500f, 500f)
                                                val totalNow = currentCandles.size.toFloat()
                                                val minOff = -visNow * 0.72f
                                                val maxOff = (totalNow - visNow * 0.18f).coerceAtLeast(0f)
                                                val startOff = viewport.rightOffsetBars.coerceIn(minOff, maxOff)

                                                viewport.flingJob = coroutineScope.launch {
                                                    val anim = Animatable(startOff)
                                                    anim.animateDecay(
                                                        initialVelocity = velBarsPerSec,
                                                        animationSpec = exponentialDecay(frictionMultiplier = 1.9f)
                                                    ) {
                                                        val clamped = value.coerceIn(minOff, maxOff)
                                                        viewport.rightOffsetBars = clamped
                                                        if (value < minOff - 0.01f || value > maxOff + 0.01f) {
                                                            coroutineScope.launch { anim.stop() }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    } finally {
                                        hostView.parent?.requestDisallowInterceptTouchEvent(false)
                                    }
                                }
                            }
                            .testTag("native_cex_ohlcv_canvas")
                    ) {
                        val w = size.width
                        val h = size.height
                        val plotW = viewportGeometry.plotWidthPx
                        val slotW = viewportGeometry.slotWidthPx
                        val drawFirst = viewportGeometry.firstDrawIndex
                        val drawLast = viewportGeometry.lastDrawIndex
                        val gridDash = rememberedGridDash
                        val emaDash = rememberedEmaDash

                        // 1. Horizontal Price Gridlines across Plot Area (Y-axis tick numbers draw in foreground at Step 9)
                        val tickCount = 5
                        for (t in 0 until tickCount) {
                            val frac = (t + 0.5f) / tickCount.toFloat()
                            val y = viewportGeometry.plotTopPx +
                                frac * (viewportGeometry.plotBottomPx - viewportGeometry.plotTopPx)
                            drawLine(
                                color = MexcGridLine,
                                start = Offset(0f, y),
                                end = Offset(plotW, y),
                                strokeWidth = 1f * density
                            )
                        }

                        // Clip all world-coordinate series & drawings smoothly at plotW so sub-pixel scrolling glides cleanly
                        clipRect(left = 0f, top = 0f, right = plotW, bottom = h) {
                            // 2. World-Anchored Vertical Time Gridlines (locked to candle timestamps, never swim!)
                            if (liveCandles.isNotEmpty() && drawFirst <= drawLast) {
                                val stride = max(1, (112f * density / slotW).roundToInt())
                                val firstGridIdx = (drawFirst / stride) * stride
                                var gi = firstGridIdx
                                while (gi <= drawLast) {
                                    if (gi in liveCandles.indices) {
                                        val gx = viewportGeometry.globalIndexToX(gi)
                                        if (gx in -2f..(plotW + 2f)) {
                                            drawLine(
                                                color = MexcGridLine,
                                                start = Offset(gx, 0f),
                                                end = Offset(gx, h),
                                                strokeWidth = 1f * density
                                            )
                                        }
                                    }
                                    gi += stride
                                }
                            }

                            // 3. Volume Histogram + Vol MA5 along bottom margin (scales down to crisp 1px skinny bars)
                            if (showVolume && liveCandles.isNotEmpty() && drawFirst <= drawLast) {
                                var maxVol = 1.0
                                for (i in drawFirst..drawLast) {
                                    val bar = liveCandles[i]
                                    maxVol = max(maxVol, max(bar.volumeMl, bar.volMa5))
                                }
                                val volAreaTop = h - 48f * density
                                val volAreaBottom = h - 2f * density
                                val volSpanH = (volAreaBottom - volAreaTop).coerceAtLeast(8f)
                                val barW = when {
                                    slotW < 2.2f -> 1f
                                    slotW < 4.5f -> (slotW - 1.0f).coerceAtLeast(1f)
                                    else -> (slotW * 0.70f).coerceAtMost(20f * density)
                                }

                                val volMaPath = mainPathA.apply { rewind() }
                                for (i in drawFirst..drawLast) {
                                    val bar = liveCandles[i]
                                    val cx = viewportGeometry.globalIndexToX(i)
                                    val frac = (bar.volumeMl / maxVol).toFloat().coerceIn(0.04f, 1f)
                                    val bh = frac * volSpanH
                                    val isBull = bar.close >= bar.open
                                    drawRect(
                                        color = (if (isBull) MexcBullGreen else MexcBearRed).copy(alpha = 0.38f),
                                        topLeft = Offset(cx - barW * 0.5f, volAreaBottom - bh),
                                        size = Size(barW, bh)
                                    )
                                    val maFrac = (bar.volMa5 / maxVol).toFloat().coerceIn(0.04f, 1f)
                                    val my = volAreaBottom - maFrac * volSpanH
                                    if (i == drawFirst) volMaPath.moveTo(cx, my) else volMaPath.lineTo(cx, my)
                                }
                                drawPath(
                                    path = volMaPath,
                                    color = Ma20Gold.copy(alpha = 0.80f),
                                    style = Stroke(width = 1.4f * density)
                                )
                            }

                            // 4. Bollinger Bands Shaded Volatility Channel (when BOLL is enabled)
                            if (showBoll && liveCandles.size >= 2 && drawLast - drawFirst >= 1) {
                                val upPath = mainPathA.apply { rewind() }
                                val midPath = mainPathB.apply { rewind() }
                                val lowPath = mainPathC.apply { rewind() }
                                val fillPath = mainPathD.apply { rewind() }

                                for (i in drawFirst..drawLast) {
                                    val c = liveCandles[i]
                                    val x = viewportGeometry.globalIndexToX(i)
                                    val yu = viewportGeometry.priceToY(c.bbUpper)
                                    val ym = viewportGeometry.priceToY(c.bbMiddle)
                                    val yl = viewportGeometry.priceToY(c.bbLower)
                                    if (i == drawFirst) {
                                        upPath.moveTo(x, yu)
                                        midPath.moveTo(x, ym)
                                        lowPath.moveTo(x, yl)
                                        fillPath.moveTo(x, yu)
                                    } else {
                                        upPath.lineTo(x, yu)
                                        midPath.lineTo(x, ym)
                                        lowPath.lineTo(x, yl)
                                        fillPath.lineTo(x, yu)
                                    }
                                }
                                for (i in drawLast downTo drawFirst) {
                                    val c = liveCandles[i]
                                    fillPath.lineTo(
                                        viewportGeometry.globalIndexToX(i),
                                        viewportGeometry.priceToY(c.bbLower)
                                    )
                                }
                                fillPath.close()
                                drawPath(path = fillPath, color = Ma100Violet.copy(alpha = 0.09f))
                                drawPath(path = upPath, color = Ma100Violet.copy(alpha = 0.85f), style = Stroke(width = 1.6f * density))
                                drawPath(
                                    path = midPath,
                                    color = Ma100Violet.copy(alpha = 0.55f),
                                    style = Stroke(width = 1.2f * density, pathEffect = gridDash)
                                )
                                drawPath(path = lowPath, color = Ma100Violet.copy(alpha = 0.85f), style = Stroke(width = 1.6f * density))
                            }

                            // 5. Primary Price Series (Candlesticks, Hollow Candles, Heikin Ashi, or Area Line)
                            if (liveCandles.isNotEmpty() && drawFirst <= drawLast) {
                                when (effectiveStyle) {
                                    CanvasChartSeriesStyle.AREA -> {
                                        val linePath = mainPathA.apply { rewind() }
                                        val areaPath = mainPathB.apply { rewind() }
                                        val firstX = viewportGeometry.globalIndexToX(drawFirst)
                                        for (i in drawFirst..drawLast) {
                                            val x = viewportGeometry.globalIndexToX(i)
                                            val y = viewportGeometry.priceToY(liveCandles[i].close)
                                            if (i == drawFirst) {
                                                linePath.moveTo(x, y)
                                                areaPath.moveTo(firstX, h)
                                                areaPath.lineTo(x, y)
                                            } else {
                                                linePath.lineTo(x, y)
                                                areaPath.lineTo(x, y)
                                            }
                                        }
                                        val lastDrawX = viewportGeometry.globalIndexToX(drawLast)
                                        areaPath.lineTo(lastDrawX, h)
                                        areaPath.close()

                                        drawPath(
                                            path = areaPath,
                                            brush = Brush.verticalGradient(
                                                colors = listOf(
                                                    Ema20Cyan.copy(alpha = 0.30f),
                                                    Ema20Cyan.copy(alpha = 0.02f)
                                                ),
                                                startY = viewportGeometry.plotTopPx,
                                                endY = h
                                            )
                                        )
                                        drawPath(
                                            path = linePath,
                                            color = Ema20Cyan,
                                            style = Stroke(width = 2.2f * density)
                                        )
                                        val latestAbsX = viewportGeometry.globalIndexToX(liveCandles.lastIndex)
                                        if (latestAbsX in -10f..(plotW + 10f)) {
                                            val liveY = viewportGeometry.priceToY(liveCandles.last().close)
                                            drawCircle(color = Ema20Cyan.copy(alpha = 0.28f), radius = 6f * density, center = Offset(latestAbsX, liveY))
                                            drawCircle(color = Ema20Cyan, radius = 3.2f * density, center = Offset(latestAbsX, liveY))
                                        }
                                    }

                                    CanvasChartSeriesStyle.CANDLES,
                                    CanvasChartSeriesStyle.HOLLOW,
                                    CanvasChartSeriesStyle.HEIKIN_ASHI -> {
                                        // TradingView bar-width law: smoothly compresses down to razor-sharp 1px skinny bars!
                                        val bodyW = when {
                                            slotW < 2.2f -> 1f
                                            slotW < 4.5f -> (slotW - 1.1f).coerceAtLeast(1f)
                                            else -> (slotW * 0.74f).coerceAtMost(24f * density)
                                        }
                                        val wickW = when {
                                            slotW < 3.5f -> 1f
                                            else -> (1.35f * density).coerceAtMost(bodyW)
                                        }
                                        val hollowStrokeW = min(1.5f * density, (bodyW * 0.36f).coerceAtLeast(1f))

                                        for (i in drawFirst..drawLast) {
                                            val raw = liveCandles[i]
                                            val o: Double
                                            val hi: Double
                                            val lo: Double
                                            val cl: Double
                                            if (effectiveStyle == CanvasChartSeriesStyle.HEIKIN_ASHI && i < heikinAshiAll.size) {
                                                val ha = heikinAshiAll[i]
                                                o = ha.open
                                                hi = ha.high
                                                lo = ha.low
                                                cl = ha.close
                                            } else {
                                                o = raw.open
                                                hi = raw.high
                                                lo = raw.low
                                                cl = raw.close
                                            }

                                            val cx = viewportGeometry.globalIndexToX(i)
                                            val yHigh = viewportGeometry.priceToY(hi)
                                            val yLow = viewportGeometry.priceToY(lo)
                                            val yOpen = viewportGeometry.priceToY(o)
                                            val yClose = viewportGeometry.priceToY(cl)

                                            val isHollowBody = effectiveStyle == CanvasChartSeriesStyle.HOLLOW && cl >= o
                                            val prevClose = if (i > 0) liveCandles[i - 1].close else o
                                            val candleColor = if (effectiveStyle == CanvasChartSeriesStyle.HOLLOW) {
                                                if (cl >= prevClose) MexcBullGreen else MexcBearRed
                                            } else {
                                                if (cl >= o) MexcBullGreen else MexcBearRed
                                            }

                                            val topY = min(yOpen, yClose)
                                            val botY = max(yOpen, yClose)
                                            val bodyH = max(botY - topY, if (slotW < 3f) 1.2f else 1.8f * density)

                                            if (bodyW <= 1.6f) {
                                                // Ultra-skinny TradingView macro zoom: crisp high-low bar + body accent
                                                drawLine(candleColor, Offset(cx, yHigh), Offset(cx, yLow), strokeWidth = 1f)
                                            } else if (isHollowBody && bodyW >= 2.8f) {
                                                if (topY > yHigh) {
                                                    drawLine(candleColor, Offset(cx, yHigh), Offset(cx, topY), strokeWidth = wickW)
                                                }
                                                if (yLow > botY) {
                                                    drawLine(candleColor, Offset(cx, botY), Offset(cx, yLow), strokeWidth = wickW)
                                                }
                                                drawRect(
                                                    color = candleColor,
                                                    topLeft = Offset(cx - bodyW * 0.5f, topY),
                                                    size = Size(bodyW, bodyH),
                                                    style = Stroke(width = hollowStrokeW)
                                                )
                                            } else {
                                                drawLine(candleColor, Offset(cx, yHigh), Offset(cx, yLow), strokeWidth = wickW)
                                                drawRect(
                                                    color = candleColor,
                                                    topLeft = Offset(cx - bodyW * 0.5f, topY),
                                                    size = Size(bodyW, bodyH)
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            // 6. Individually Selected MA (20/50/100/200) & EMA (20/50/100/200) Curves
                            if (liveCandles.size >= 2 && drawLast - drawFirst >= 1) {
                                allMaEmaStudies.forEach { study ->
                                    if (study.key in activeIndicators) {
                                        val path = mainPathA.apply { rewind() }
                                        for (i in drawFirst..drawLast) {
                                            val x = viewportGeometry.globalIndexToX(i)
                                            val y = viewportGeometry.priceToY(liveCandles[i].studyValueForKey(study.key))
                                            if (i == drawFirst) path.moveTo(x, y) else path.lineTo(x, y)
                                        }
                                        drawPath(
                                            path = path,
                                            color = study.color,
                                            style = Stroke(
                                                width = 1.9f * density,
                                                pathEffect = if (study.isDashed) emaDash else null
                                            )
                                        )
                                    }
                                }
                            }

                            // 7. Parabolic SAR Above/Below Bar Dots (scales down cleanly when pinched skinny)
                            if (showSar && liveCandles.isNotEmpty() && drawFirst <= drawLast) {
                                val dotR = (slotW * 0.28f).coerceIn(1.0f, 3.6f * density)
                                for (i in drawFirst..drawLast) {
                                    val c = liveCandles[i]
                                    drawCircle(
                                        color = Ema100Amber,
                                        radius = dotR,
                                        center = Offset(
                                            viewportGeometry.globalIndexToX(i),
                                            viewportGeometry.priceToY(c.sar)
                                        )
                                    )
                                }
                            }

                            // 8. Coordinate-Anchored User Drawings + Live Rubber-Band Preview
                            for (d in drawings) {
                                drawNativeChartShape(
                                    drawing = d,
                                    geo = viewportGeometry,
                                    textPaint = boldMonoPaint,
                                    isPreview = false,
                                    scratchPath = mainPathD
                                )
                            }
                            if (activeTool != CanvasDrawingTool.CROSSHAIR && anchor1 != null && livePointerAnchor != null) {
                                val previewShape = when (activeTool) {
                                    CanvasDrawingTool.PRICE_CHANNEL -> {
                                        if (anchor2 == null) {
                                            val autoOffset = (maxPriceBound - minPriceBound) * 0.12
                                            NativeChartDrawing.PriceChannel(anchor1!!, livePointerAnchor!!, autoOffset)
                                        } else {
                                            NativeChartDrawing.PriceChannel(
                                                anchor1!!,
                                                anchor2!!,
                                                livePointerAnchor!!.priceUsd - anchor2!!.priceUsd
                                            )
                                        }
                                    }
                                    CanvasDrawingTool.HORIZONTAL_RAY -> NativeChartDrawing.HorizontalRay(livePointerAnchor!!)
                                    else -> buildTwoPointDrawing(activeTool, anchor1!!, livePointerAnchor!!)
                                }
                                drawNativeChartShape(
                                    drawing = previewShape,
                                    geo = viewportGeometry,
                                    textPaint = boldMonoPaint,
                                    isPreview = true,
                                    scratchPath = mainPathD
                                )
                            }
                        }

                        // 9. Solid Slim 56dp Right-Bar Backdrop + Foreground Bold Pure-Bright Tick Numbers + Stacked Live Badge
                        drawRect(
                            color = MexcSurfaceCard,
                            topLeft = Offset(plotW, 0f),
                            size = Size(w - plotW, h)
                        )
                        drawLine(
                            color = MexcPanelBorder,
                            start = Offset(plotW, 0f),
                            end = Offset(plotW, h),
                            strokeWidth = 1.3f * density
                        )

                        val (axisFgColor, axisHaloColor) = axisContrastColorsForBackdrop(MexcSurfaceCard)
                        val badgeDarkHalo = Color(0xF202060C)
                        val axisTextLeftPx = plotW + 3f * density
                        val axisMaxTextWidthPx = (w - plotW - 5f * density).coerceAtLeast(24f)

                        val liveTagTopPx: Float? = if (liveCandles.isNotEmpty()) {
                            val latestCloseY = viewportGeometry.priceToY(liveCandles.last().close)
                                .coerceIn(22f * density, h - 26f * density)
                            (latestCloseY - 19f * density).coerceIn(2f, (h - 40f * density).coerceAtLeast(2f))
                        } else {
                            null
                        }
                        val liveTagH = 38f * density

                        val inspectedTagTopPx: Float? = if (inspectedTimestampMs != null && inspectedCandle != null) {
                            val ixCheck = viewportGeometry.timestampToX(inspectedCandle.timestamp)
                            if (ixCheck in 0f..plotW) {
                                val iyCheck = viewportGeometry.priceToY(inspectedCandle.close)
                                (iyCheck - 11f * density).coerceIn(2f, (h - 24f * density).coerceAtLeast(2f))
                            } else {
                                null
                            }
                        } else {
                            null
                        }
                        val inspectedTagH = 22f * density
                        val collisionPadPx = 7f * density

                        // Foreground Static Grid Tick Numbers (100% opaque bold pure-bright digits + crisp dark halo)
                        for (t in 0 until tickCount) {
                            val frac = (t + 0.5f) / tickCount.toFloat()
                            val y = viewportGeometry.plotTopPx +
                                frac * (viewportGeometry.plotBottomPx - viewportGeometry.plotTopPx)
                            val overlapsLive = liveTagTopPx != null &&
                                y >= (liveTagTopPx - collisionPadPx) &&
                                y <= (liveTagTopPx + liveTagH + collisionPadPx)
                            val overlapsInspected = inspectedTagTopPx != null &&
                                y >= (inspectedTagTopPx - collisionPadPx) &&
                                y <= (inspectedTagTopPx + inspectedTagH + collisionPadPx)
                            if (!overlapsLive && !overlapsInspected) {
                                // Subtle 3dp tick mark on the right bar divider for crisp alignment
                                drawLine(
                                    color = axisFgColor.copy(alpha = 0.55f),
                                    start = Offset(plotW, y),
                                    end = Offset(plotW + 2.2f * density, y),
                                    strokeWidth = 1.1f * density
                                )
                                val tickPrice = viewportGeometry.yToPrice(y)
                                drawFittedAxisText(
                                    text = formatCompactYAxisUsd(tickPrice),
                                    x = axisTextLeftPx,
                                    baselineY = y + 4.8f * density,
                                    maxWidthPx = axisMaxTextWidthPx,
                                    paint = boldMonoPaint,
                                    textColor = axisFgColor,
                                    haloColor = axisHaloColor,
                                    haloStrokePx = 2.6f * density
                                )
                            }
                        }

                        if (liveCandles.isNotEmpty() && liveTagTopPx != null) {
                            val latestBar = liveCandles.last()
                            val liveY = viewportGeometry.priceToY(latestBar.close)
                                .coerceIn(22f * density, h - 26f * density)
                            val isBullLive = latestBar.close >= latestBar.open
                            val liveBadgeBg = if (isBullLive) MexcBullGreen else MexcBearRed

                            drawLine(
                                color = liveBadgeBg.copy(alpha = 0.78f),
                                start = Offset(0f, liveY),
                                end = Offset(plotW, liveY),
                                strokeWidth = 1.2f * density,
                                pathEffect = gridDash
                            )

                            val countdownText = activeTimeframe.formatCompactAxisCountdown(nowEpochMillisState.longValue)
                            val tagW = (w - plotW - 3f * density).coerceAtLeast(32f)
                            val badgeTextX = plotW + 3.5f * density
                            val badgeMaxTextW = (w - plotW - 6f * density).coerceAtLeast(24f)

                            drawRoundRect(
                                color = liveBadgeBg,
                                topLeft = Offset(plotW + 1.5f * density, liveTagTopPx),
                                size = Size(tagW, liveTagH),
                                cornerRadius = CornerRadius(4.5f * density, 4.5f * density)
                            )
                            drawRoundRect(
                                color = Color.White.copy(alpha = 0.48f),
                                topLeft = Offset(plotW + 1.5f * density, liveTagTopPx),
                                size = Size(tagW, liveTagH),
                                cornerRadius = CornerRadius(4.5f * density, 4.5f * density),
                                style = Stroke(width = 1.1f * density)
                            )
                            drawFittedAxisText(
                                text = formatCompactYAxisUsd(latestBar.close),
                                x = badgeTextX,
                                baselineY = liveTagTopPx + 15.5f * density,
                                maxWidthPx = badgeMaxTextW,
                                paint = boldMonoPaint,
                                textColor = Color.White,
                                haloColor = badgeDarkHalo,
                                haloStrokePx = 2.8f * density
                            )
                            drawFittedAxisText(
                                text = countdownText,
                                x = badgeTextX,
                                baselineY = liveTagTopPx + 32.5f * density,
                                maxWidthPx = badgeMaxTextW,
                                paint = boldMonoPaint,
                                textColor = Color.White,
                                haloColor = badgeDarkHalo,
                                haloStrokePx = 2.8f * density
                            )
                        }

                        // 10. Locked Crosshair Inspection Overlay + High-Contrast Right-Axis Price Tag
                        if (inspectedTimestampMs != null && inspectedCandle != null && inspectedTagTopPx != null) {
                            val ix = viewportGeometry.timestampToX(inspectedCandle.timestamp)
                            val iy = viewportGeometry.priceToY(inspectedCandle.close)
                            if (ix in 0f..plotW) {
                                drawLine(
                                    color = Ma50Sky,
                                    start = Offset(ix, 0f),
                                    end = Offset(ix, h),
                                    strokeWidth = 1.2f * density,
                                    pathEffect = gridDash
                                )
                                drawLine(
                                    color = Ma50Sky,
                                    start = Offset(0f, iy),
                                    end = Offset(plotW, iy),
                                    strokeWidth = 1.2f * density,
                                    pathEffect = gridDash
                                )
                                drawCircle(color = Ma50Sky, radius = 4f * density, center = Offset(ix, iy))

                                val badgeTextX = plotW + 3.5f * density
                                val badgeMaxTextW = (w - plotW - 6f * density).coerceAtLeast(24f)
                                val inspW = (w - plotW - 3f * density).coerceAtLeast(32f)
                                drawRoundRect(
                                    color = Color(0xF008111E),
                                    topLeft = Offset(plotW + 1.5f * density, inspectedTagTopPx),
                                    size = Size(inspW, inspectedTagH),
                                    cornerRadius = CornerRadius(4f * density, 4f * density)
                                )
                                drawRoundRect(
                                    color = Ma50Sky,
                                    topLeft = Offset(plotW + 1.5f * density, inspectedTagTopPx),
                                    size = Size(inspW, inspectedTagH),
                                    cornerRadius = CornerRadius(4f * density, 4f * density),
                                    style = Stroke(width = 1.2f * density)
                                )
                                drawFittedAxisText(
                                    text = formatCompactYAxisUsd(inspectedCandle.close),
                                    x = badgeTextX,
                                    baselineY = inspectedTagTopPx + 16f * density,
                                    maxWidthPx = badgeMaxTextW,
                                    paint = boldMonoPaint,
                                    textColor = Color.White,
                                    haloColor = badgeDarkHalo,
                                    haloStrokePx = 2.6f * density
                                )
                            }
                        }
                    }

                    // Dedicated Right Y-Axis Drag-to-Scale & Double-Tap Auto-Fit Touch Gutter
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .width(yAxisGutterWidthDp)
                            .fillMaxHeight()
                            .pointerInput(Unit) {
                                detectTapGestures(
                                    onDoubleTap = { viewport.manualPriceZoom = 1f }
                                )
                            }
                            .pointerInput(Unit) {
                                detectVerticalDragGestures(
                                    onDragStart = {
                                        hostView.parent?.requestDisallowInterceptTouchEvent(true)
                                    },
                                    onDragEnd = {
                                        hostView.parent?.requestDisallowInterceptTouchEvent(false)
                                    },
                                    onDragCancel = {
                                        hostView.parent?.requestDisallowInterceptTouchEvent(false)
                                    },
                                    onVerticalDrag = { change, dragAmount ->
                                        change.consume()
                                        // Dragging down compresses candles (wider price range); dragging up stretches candles
                                        val factor = 1f + (dragAmount / 260f)
                                        viewport.manualPriceZoom = (viewport.manualPriceZoom * factor)
                                            .coerceIn(0.30f, 3.50f)
                                    }
                                )
                            }
                            .testTag("tv_yaxis_drag_zone")
                    )

                    // Expand button when Left Drawing Rail is collapsed on compact screens
                    if (isRailCollapsed) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(6.dp)
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(6.dp))
                                .background(MexcSurfaceElevated.copy(alpha = 0.92f))
                                .border(1.dp, NeonCyan.copy(alpha = 0.65f), RoundedCornerShape(6.dp))
                                .clickable { isRailCollapsed = false }
                                .padding(horizontal = 6.dp, vertical = 6.dp)
                                .testTag("tv_draw_expand"),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.ChevronRight,
                                contentDescription = "Show Drawing Tools",
                                tint = NeonCyan,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    // Tap-to-Dismiss Drawing / Indicator Tool Tip Banner (consumes touch completely so zero drawing is applied on chart!)
                    if (activeTool != CanvasDrawingTool.CROSSHAIR && !isToolTipDismissed) {
                        val stepText = when (activeTool) {
                            CanvasDrawingTool.HORIZONTAL_RAY -> "Price Ray: Tap chart to pin support/resistance level"
                            CanvasDrawingTool.PRICE_CHANNEL -> when {
                                anchor1 == null -> "Price Channel: Tap or drag 1st & 2nd baseline points"
                                anchor2 == null -> "Price Channel: Tap 2nd baseline point"
                                else -> "Price Channel: Tap 3rd point to set channel width"
                            }
                            else -> if (anchor1 == null) {
                                "${activeTool.description}: Tap or drag from 1st point"
                            } else {
                                "${activeTool.description}: Tap 2nd point to finish"
                            }
                        }
                        Row(
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(
                                    start = if (isRailCollapsed) 54.dp else 8.dp,
                                    top = 4.dp,
                                    end = yAxisGutterWidthDp + 6.dp
                                )
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(7.dp))
                                .appTheme3dGlossPill(
                                    containerColor = MexcSurfaceCard.copy(alpha = 0.96f),
                                    accentColor = WhaleGold,
                                    cornerRadius = 7.dp,
                                    isSelected = true
                                )
                                .pointerInput(activeTool) {
                                    awaitEachGesture {
                                        val down = awaitFirstDown(
                                            requireUnconsumed = false,
                                            pass = PointerEventPass.Initial
                                        )
                                        down.consume()
                                        var canceled = false
                                        do {
                                            val event = awaitPointerEvent(pass = PointerEventPass.Initial)
                                            event.changes.forEach { change ->
                                                if (change.isConsumed) canceled = true
                                                change.consume()
                                            }
                                        } while (event.changes.any { it.pressed })
                                        if (!canceled) {
                                            isToolTipDismissed = true
                                        }
                                    }
                                }
                                .semantics {
                                    role = Role.Button
                                    onClick(label = "Dismiss tool tip") {
                                        isToolTipDismissed = true
                                        true
                                    }
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                                .testTag("tv_drawing_tool_tip_banner"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = stepText,
                                color = WhaleGold,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                softWrap = true,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Dismiss tool tip",
                                tint = WhaleGold,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }

                    // TradingView-Style Bottom-Right 'AUTO' Fit / Reset Scale Button
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = yAxisGutterWidthDp + 6.dp, bottom = 6.dp)
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(6.dp))
                            .background(
                                if (isAutoFit) NeonCyan.copy(alpha = 0.16f) else WhaleGold.copy(alpha = 0.22f)
                            )
                            .border(
                                width = 1.dp,
                                color = if (isAutoFit) NeonCyan.copy(alpha = 0.70f) else WhaleGold,
                                shape = RoundedCornerShape(6.dp)
                            )
                            .clickable {
                                viewport.cancelFling()
                                viewport.manualPriceZoom = 1f
                                viewport.rightOffsetBars = DEFAULT_RIGHT_MARGIN_BARS
                                viewport.inspectedTimestampMs = null
                            }
                            .padding(horizontal = 9.dp, vertical = 4.dp)
                            .testTag("tv_auto_fit_btn"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (isAutoFit) "AUTO" else "AUTO ↺",
                            color = if (isAutoFit) NeonCyan else WhaleGold,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 14.sp,
                            softWrap = true
                        )
                    }
                }

                // 3B. Synchronized Sub-Chart Oscillator Pane (MACD, RSI, KDJ, or Williams %R)
                if (activeOscillator != null && liveCandles.isNotEmpty()) {
                    HorizontalDivider(color = MexcPanelBorder, thickness = 1.dp)
                    OscillatorSubPaneCanvas(
                        oscillatorKey = activeOscillator,
                        allCandles = liveCandles,
                        viewportGeometry = viewportGeometry,
                        inspectedCandle = inspectedCandle ?: liveCandles.last(),
                        inspectedTimestampMs = inspectedTimestampMs,
                        yAxisGutterWidthPx = yAxisGutterWidthPx,
                        boldMonoPaint = boldMonoPaint,
                        viewport = viewport,
                        currentGeoState = currentGeoState,
                        currentCandlesState = currentCandlesState,
                        currentMaxVisBarsState = currentMaxVisBarsState,
                        coroutineScope = coroutineScope,
                        hostView = hostView,
                        modifier = Modifier
                            .weight(0.25f)
                            .fillMaxWidth()
                            .testTag("tv_oscillator_pane")
                    )
                }

                // 3C. Slim Shared UTC Bottom Time Scale Axis (>= 14sp Non-Overlapping Timestamps + Horizontal Drag-to-Zoom)
                HorizontalDivider(color = MexcPanelBorder, thickness = 1.dp)
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(24.dp)
                        .background(MexcSurfaceCard)
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onDoubleTap = {
                                    viewport.cancelFling()
                                    viewport.visibleBarsFloat = currentDefaultVisibleBars
                                }
                            )
                        }
                        .pointerInput(Unit) {
                            detectHorizontalDragGestures(
                                onDragStart = {
                                    viewport.cancelFling()
                                    hostView.parent?.requestDisallowInterceptTouchEvent(true)
                                },
                                onDragEnd = {
                                    hostView.parent?.requestDisallowInterceptTouchEvent(false)
                                },
                                onDragCancel = {
                                    hostView.parent?.requestDisallowInterceptTouchEvent(false)
                                }
                            ) { change, dragAmountX ->
                                change.consume()
                                // Dragging left compresses time (skinnier bars); dragging right expands time (wider bars)
                                val factor = exp(-dragAmountX / 170f)
                                val baseVis = viewport.visibleBarsFloat
                                    .coerceIn(MIN_VISIBLE_BARS_FLOAT, currentMaxVisBars)
                                viewport.visibleBarsFloat = (baseVis * factor)
                                    .coerceIn(MIN_VISIBLE_BARS_FLOAT, currentMaxVisBars)
                            }
                        }
                        .testTag("tv_xaxis_zoom_zone")
                ) {
                    if (liveCandles.isEmpty()) return@Canvas
                    val plotW = (size.width - yAxisGutterWidthPx).coerceAtLeast(40f)
                    val slotW = viewportGeometry.slotWidthPx
                    val drawFirst = viewportGeometry.firstDrawIndex
                    val drawLast = viewportGeometry.lastDrawIndex
                    val minSpacingPx = 112f * density
                    val stride = max(1, (minSpacingPx / slotW).roundToInt())
                    regularMonoPaint.color = TextSecondary.toArgb()

                    var lastRightEdge = -20f
                    val firstTickIdx = (drawFirst / stride) * stride
                    var ti = firstTickIdx
                    while (ti <= drawLast) {
                        if (ti in liveCandles.indices) {
                            val cx = viewportGeometry.globalIndexToX(ti)
                            if (cx in 4f..plotW) {
                                val label = formatUtcAxisTimestamp(liveCandles[ti].timestamp, activeTimeframe)
                                val tw = regularMonoPaint.measureText(label)
                                val left = cx - tw * 0.5f
                                if (left >= 2f && left + tw <= plotW - 2f && left >= lastRightEdge + 8f * density) {
                                    drawContext.canvas.nativeCanvas.drawText(
                                        label,
                                        left,
                                        16.5f * density,
                                        regularMonoPaint
                                    )
                                    lastRightEdge = left + tw
                                }
                            }
                        }
                        ti += stride
                    }

                    // Highlight inspected timestamp pill on the X-axis when crosshair is locked
                    if (inspectedTimestampMs != null && inspectedCandle != null) {
                        val ix = viewportGeometry.timestampToX(inspectedCandle.timestamp)
                        if (ix in 0f..plotW) {
                            val lbl = formatUtcAxisTimestamp(inspectedCandle.timestamp, activeTimeframe)
                            drawCanvasCalloutPill(
                                text = lbl,
                                anchorX = ix - regularMonoPaint.measureText(lbl) * 0.5f,
                                centerY = size.height * 0.5f,
                                bgColor = MexcSurfaceElevated,
                                borderColor = Ma50Sky,
                                textColor = Ma50Sky,
                                textPaint = boldMonoPaint,
                                maxRightPx = plotW
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun buildTwoPointDrawing(
    tool: CanvasDrawingTool,
    p1: ChartAnchorPoint,
    p2: ChartAnchorPoint
): NativeChartDrawing = when (tool) {
    CanvasDrawingTool.FIBONACCI -> NativeChartDrawing.Fibonacci(p1, p2)
    CanvasDrawingTool.MEASURE -> NativeChartDrawing.MeasureBox(p1, p2)
    else -> NativeChartDrawing.Trendline(p1, p2)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PeriodRibbonToggleGrid(
    studies: List<NativeStudyOption>,
    activeIndicators: Set<String>,
    onToggleIndicator: (String) -> Unit
) {
    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        maxItemsInEachRow = 2
    ) {
        studies.forEach { opt ->
            val enabled = opt.key in activeIndicators
            Row(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .background(if (enabled) opt.color.copy(alpha = 0.16f) else MexcBgDark)
                    .border(
                        width = 1.dp,
                        color = if (enabled) opt.color else MexcPanelBorder,
                        shape = RoundedCornerShape(7.dp)
                    )
                    .clickable { onToggleIndicator(opt.key) }
                    .padding(horizontal = 10.dp, vertical = 8.dp)
                    .testTag("tv_study_${opt.key.lowercase()}"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(opt.color)
                    )
                    Text(
                        text = opt.shortChipLabel,
                        color = if (enabled) opt.color else TextPrimary,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = if (enabled) FontWeight.ExtraBold else FontWeight.SemiBold,
                        fontSize = 14.sp,
                        softWrap = true
                    )
                }
                if (enabled) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = "Enabled",
                        tint = opt.color,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun StudyMenuRowItem(
    option: NativeStudyOption,
    enabled: Boolean,
    onClick: () -> Unit
) {
    DropdownMenuItem(
        text = {
            Text(
                text = option.fullTitle,
                color = if (enabled) option.color else TextPrimary,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = if (enabled) FontWeight.Bold else FontWeight.Medium,
                fontSize = 14.sp,
                softWrap = true
            )
        },
        trailingIcon = if (enabled) {
            {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = "Enabled",
                    tint = option.color,
                    modifier = Modifier.size(16.dp)
                )
            }
        } else null,
        onClick = onClick,
        modifier = Modifier
            .heightIn(min = 48.dp)
            .testTag("tv_study_${option.key.lowercase()}")
    )
}

@Composable
private fun LeftDrawingToolsSidebar(
    activeTool: CanvasDrawingTool,
    hasDrawings: Boolean,
    onSelectTool: (CanvasDrawingTool) -> Unit,
    onUndo: () -> Unit,
    onClearDrawings: () -> Unit,
    onCollapse: () -> Unit
) {
    Column(
        modifier = Modifier
            .width(50.dp)
            .fillMaxHeight()
            .background(MexcSurfaceCard)
            .padding(top = 4.dp)
            .testTag("tv_draw_rail"),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Pinned Top Collapse Button (matches exact Top-Left location of Expand button in Full Screen)
        Box(
            modifier = Modifier
                .size(48.dp)
                .padding(3.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(MexcSurfaceElevated)
                .border(1.dp, NeonCyan.copy(alpha = 0.45f), RoundedCornerShape(7.dp))
                .clickable { onCollapse() }
                .testTag("tv_draw_collapse"),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.ChevronLeft,
                contentDescription = "Collapse Drawing Tools",
                tint = NeonCyan,
                modifier = Modifier.size(20.dp)
            )
        }

        HorizontalDivider(
            color = MexcPanelBorder,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            CanvasDrawingTool.entries.forEach { tool ->
                val selected = activeTool == tool
                val icon = when (tool) {
                    CanvasDrawingTool.CROSSHAIR -> Icons.Default.GpsFixed
                    CanvasDrawingTool.TRENDLINE -> Icons.AutoMirrored.Filled.ShowChart
                    CanvasDrawingTool.HORIZONTAL_RAY -> Icons.Default.HorizontalRule
                    CanvasDrawingTool.PRICE_CHANNEL -> Icons.Default.ViewStream
                    CanvasDrawingTool.FIBONACCI -> Icons.Default.Tune
                    CanvasDrawingTool.MEASURE -> Icons.Default.Straighten
                }
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .padding(3.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(if (selected) NeonCyan.copy(alpha = 0.20f) else MexcSurfaceElevated)
                        .border(
                            width = 1.dp,
                            color = if (selected) NeonCyan else MexcPanelBorder,
                            shape = RoundedCornerShape(7.dp)
                        )
                        .clickable { onSelectTool(tool) }
                        .testTag(tool.testTag),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = tool.description,
                        tint = if (selected) NeonCyan else TextPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            HorizontalDivider(
                color = MexcPanelBorder,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
            )

            // Undo Last Drawing
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .padding(3.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .background(MexcSurfaceElevated)
                    .border(1.dp, MexcPanelBorder, RoundedCornerShape(7.dp))
                    .clickable(enabled = hasDrawings) { onUndo() }
                    .testTag("tv_draw_undo"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Undo,
                    contentDescription = "Undo Last Drawing",
                    tint = if (hasDrawings) WhaleGold else TextMuted,
                    modifier = Modifier.size(19.dp)
                )
            }

            // Clear All Drawings
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .padding(3.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .background(MexcSurfaceElevated)
                    .border(1.dp, MexcPanelBorder, RoundedCornerShape(7.dp))
                    .clickable(enabled = hasDrawings) { onClearDrawings() }
                    .testTag("tv_draw_clear"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.DeleteOutline,
                    contentDescription = "Clear All Drawings",
                    tint = if (hasDrawings) MexcBearRed else TextMuted,
                    modifier = Modifier.size(19.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OscillatorSubPaneCanvas(
    oscillatorKey: String,
    allCandles: List<OhlcvCandle>,
    viewportGeometry: CanvasViewportGeometry,
    inspectedCandle: OhlcvCandle,
    inspectedTimestampMs: Long?,
    yAxisGutterWidthPx: Float,
    boldMonoPaint: android.graphics.Paint,
    viewport: ChartViewportController,
    currentGeoState: androidx.compose.runtime.State<CanvasViewportGeometry>,
    currentCandlesState: androidx.compose.runtime.State<List<OhlcvCandle>>,
    currentMaxVisBarsState: androidx.compose.runtime.State<Float>,
    coroutineScope: CoroutineScope,
    hostView: android.view.View,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.background(MexcBgDark)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MexcSurfaceCard)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            when (oscillatorKey) {
                "MACD" -> {
                    Text(
                        text = "MACD (12,26,9)",
                        color = Ema20Cyan,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 14.sp,
                        softWrap = true
                    )
                    Text(
                        text = "MACD ${String.format(Locale.US, "%.5f", inspectedCandle.macdLine)}",
                        color = Ema20Cyan,
                        fontFamily = RobotoMonoFontFamily,
                        fontSize = 14.sp,
                        softWrap = true
                    )
                    Text(
                        text = "SIG ${String.format(Locale.US, "%.5f", inspectedCandle.signalLine)}",
                        color = Ma20Gold,
                        fontFamily = RobotoMonoFontFamily,
                        fontSize = 14.sp,
                        softWrap = true
                    )
                    Text(
                        text = "HIST ${String.format(Locale.US, "%.5f", inspectedCandle.macdHist)}",
                        color = if (inspectedCandle.macdHist >= 0.0) MexcBullGreen else MexcBearRed,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        softWrap = true
                    )
                }

                "RSI" -> {
                    Text(
                        text = "RSI (14)",
                        color = Ma100Violet,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 14.sp,
                        softWrap = true
                    )
                    Text(
                        text = String.format(Locale.US, "%.2f", inspectedCandle.rsi14),
                        color = TextPrimary,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        softWrap = true
                    )
                    Text(
                        text = "OB 70 / OS 30",
                        color = TextSecondary,
                        fontFamily = RobotoMonoFontFamily,
                        fontSize = 14.sp,
                        softWrap = true
                    )
                }

                "KDJ" -> {
                    Text(
                        text = "KDJ (9,3,3)",
                        color = Ma20Gold,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 14.sp,
                        softWrap = true
                    )
                    Text(
                        text = "K ${String.format(Locale.US, "%.1f", inspectedCandle.kdjK)}",
                        color = Ma20Gold,
                        fontFamily = RobotoMonoFontFamily,
                        fontSize = 14.sp,
                        softWrap = true
                    )
                    Text(
                        text = "D ${String.format(Locale.US, "%.1f", inspectedCandle.kdjD)}",
                        color = Ema20Cyan,
                        fontFamily = RobotoMonoFontFamily,
                        fontSize = 14.sp,
                        softWrap = true
                    )
                    Text(
                        text = "J ${String.format(Locale.US, "%.1f", inspectedCandle.kdjJ)}",
                        color = Ma100Violet,
                        fontFamily = RobotoMonoFontFamily,
                        fontSize = 14.sp,
                        softWrap = true
                    )
                }

                "WR" -> {
                    Text(
                        text = "Williams %R (14)",
                        color = Ma200Coral,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 14.sp,
                        softWrap = true
                    )
                    Text(
                        text = String.format(Locale.US, "%.2f", -inspectedCandle.wr14),
                        color = TextPrimary,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        softWrap = true
                    )
                    Text(
                        text = "OB -20 / OS -80",
                        color = TextSecondary,
                        fontFamily = RobotoMonoFontFamily,
                        fontSize = 14.sp,
                        softWrap = true
                    )
                }
            }
        }

        val oscRefDash = remember { PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f) }
        val oscPathA = remember { Path() }
        val oscPathB = remember { Path() }
        val oscPathC = remember { Path() }

        Canvas(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .pointerInput(Unit) {
                    val minHorizPinchSpanPx = 28.dp.toPx()
                    val tapSlopPx = 10.dp.toPx()
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        viewport.cancelFling()
                        val geo0 = currentGeoState.value
                        if (down.position.x >= geo0.plotWidthPx) {
                            return@awaitEachGesture
                        }
                        hostView.parent?.requestDisallowInterceptTouchEvent(true)
                        try {
                            val velocityTracker = VelocityTracker()
                            velocityTracker.addPosition(down.uptimeMillis, down.position)
                            var totalMovePx = 0f
                            var latestPos = down.position
                            var hadMultiTouch = false

                            do {
                                val event = awaitPointerEvent()
                                val pressedChanges = event.changes.filter { it.pressed }
                                val geoNow = currentGeoState.value
                                val candlesNow = currentCandlesState.value
                                val maxVisNow = currentMaxVisBarsState.value

                                if (pressedChanges.size >= 2) {
                                    hadMultiTouch = true
                                    val p0 = pressedChanges[0]
                                    val p1 = pressedChanges[1]
                                    val prevSpanX = abs(p0.previousPosition.x - p1.previousPosition.x)
                                    val currSpanX = abs(p0.position.x - p1.position.x)
                                    val prevDist = hypot(
                                        p0.previousPosition.x - p1.previousPosition.x,
                                        p0.previousPosition.y - p1.previousPosition.y
                                    )
                                    val currDist = hypot(
                                        p0.position.x - p1.position.x,
                                        p0.position.y - p1.position.y
                                    )
                                    val radialZoom = event.calculateZoom()
                                    val rawZoom = if (
                                        prevSpanX >= minHorizPinchSpanPx &&
                                        currSpanX > 8f &&
                                        abs(currSpanX - prevSpanX) >= abs(currDist - prevDist) * 0.60f
                                    ) {
                                        currSpanX / prevSpanX
                                    } else {
                                        radialZoom
                                    }
                                    val plotW = geoNow.plotWidthPx.coerceAtLeast(1f)
                                    val prevCentroidX = ((p0.previousPosition.x + p1.previousPosition.x) * 0.5f)
                                        .coerceIn(0f, plotW)
                                    val currCentroidX = ((p0.position.x + p1.position.x) * 0.5f)
                                        .coerceIn(0f, plotW)
                                    if (rawZoom.isFinite() && rawZoom > 0f) {
                                        val safeZoom = rawZoom.coerceIn(0.72f, 1.38f)
                                        val oldVis = viewport.visibleBarsFloat
                                            .coerceIn(MIN_VISIBLE_BARS_FLOAT, maxVisNow)
                                        val newVis = (oldVis / safeZoom)
                                            .coerceIn(MIN_VISIBLE_BARS_FLOAT, maxVisNow)
                                        val oldMinOff = -oldVis * 0.72f
                                        val oldMaxOff = (candlesNow.size.toFloat() - oldVis * 0.18f).coerceAtLeast(0f)
                                        val baseOff = viewport.rightOffsetBars.coerceIn(oldMinOff, oldMaxOff)
                                        val newMinOff = -newVis * 0.72f
                                        val newMaxOff = (candlesNow.size.toFloat() - newVis * 0.18f).coerceAtLeast(0f)
                                        viewport.visibleBarsFloat = newVis
                                        viewport.rightOffsetBars = (
                                            baseOff +
                                                (1f - prevCentroidX / plotW) * oldVis -
                                                (1f - currCentroidX / plotW) * newVis
                                            ).coerceIn(newMinOff, newMaxOff)
                                    }
                                    event.changes.forEach { it.consume() }
                                } else if (pressedChanges.size == 1 && !hadMultiTouch) {
                                    val change = pressedChanges[0]
                                    velocityTracker.addPosition(change.uptimeMillis, change.position)
                                    val dx = change.position.x - change.previousPosition.x
                                    val dy = change.position.y - change.previousPosition.y
                                    totalMovePx += hypot(dx, dy)
                                    latestPos = change.position

                                    val visNow = viewport.visibleBarsFloat
                                        .coerceIn(MIN_VISIBLE_BARS_FLOAT, maxVisNow)
                                    val slotWNow = (geoNow.plotWidthPx / visNow).coerceAtLeast(0.2f)
                                    if (abs(dx) > 0.05f) {
                                        val deltaBars = dx / slotWNow
                                        val minOff = -visNow * 0.72f
                                        val maxOff = (candlesNow.size.toFloat() - visNow * 0.18f).coerceAtLeast(0f)
                                        val baseOff = viewport.rightOffsetBars.coerceIn(minOff, maxOff)
                                        viewport.rightOffsetBars = (baseOff + deltaBars).coerceIn(minOff, maxOff)
                                    }
                                    event.changes.forEach { it.consume() }
                                } else {
                                    event.changes.forEach { it.consume() }
                                }
                            } while (event.changes.any { it.pressed })

                            val candlesEnd = currentCandlesState.value
                            val geoEnd = currentGeoState.value
                            val maxVisEnd = currentMaxVisBarsState.value
                            if (!hadMultiTouch && totalMovePx < tapSlopPx && candlesEnd.isNotEmpty()) {
                                val idx = geoEnd.xToNearestGlobalIndex(latestPos.x)
                                val tappedTs = candlesEnd[idx].timestamp
                                viewport.inspectedTimestampMs = if (viewport.inspectedTimestampMs == tappedTs) {
                                    null
                                } else {
                                    tappedTs
                                }
                            } else if (!hadMultiTouch && candlesEnd.isNotEmpty()) {
                                val velPxPerSec = velocityTracker.calculateVelocity().x
                                val visNow = viewport.visibleBarsFloat
                                    .coerceIn(MIN_VISIBLE_BARS_FLOAT, maxVisEnd)
                                val slotWNow = (geoEnd.plotWidthPx / visNow).coerceAtLeast(0.2f)
                                if (abs(velPxPerSec) > 140f) {
                                    val velBarsPerSec = (velPxPerSec / slotWNow).coerceIn(-500f, 500f)
                                    val minOff = -visNow * 0.72f
                                    val maxOff = (candlesEnd.size.toFloat() - visNow * 0.18f).coerceAtLeast(0f)
                                    val startOff = viewport.rightOffsetBars.coerceIn(minOff, maxOff)
                                    viewport.flingJob = coroutineScope.launch {
                                        val anim = Animatable(startOff)
                                        anim.animateDecay(
                                            initialVelocity = velBarsPerSec,
                                            animationSpec = exponentialDecay(frictionMultiplier = 1.9f)
                                        ) {
                                            val clamped = value.coerceIn(minOff, maxOff)
                                            viewport.rightOffsetBars = clamped
                                            if (value < minOff - 0.01f || value > maxOff + 0.01f) {
                                                coroutineScope.launch { anim.stop() }
                                            }
                                        }
                                    }
                                }
                            }
                        } finally {
                            hostView.parent?.requestDisallowInterceptTouchEvent(false)
                        }
                    }
                }
                .testTag("tv_oscillator_canvas")
        ) {
            if (allCandles.isEmpty()) return@Canvas
            val w = size.width
            val h = size.height
            val plotW = (w - yAxisGutterWidthPx).coerceAtLeast(40f)
            val slotW = viewportGeometry.slotWidthPx
            val drawFirst = viewportGeometry.firstDrawIndex
            val drawLast = viewportGeometry.lastDrawIndex
            val topPad = 6f * density
            val botPad = 6f * density
            val usableH = (h - topPad - botPad).coerceAtLeast(10f)
            val refDash = oscRefDash

            fun yFor(v: Double, lo: Double, hi: Double): Float {
                val span = (hi - lo).coerceAtLeast(1e-7)
                return (h - botPad) - (((v - lo) / span).toFloat() * usableH)
            }

            when (oscillatorKey) {
                "MACD" -> {
                    var lo = 0.0
                    var hi = 0.0
                    for (i in drawFirst..drawLast) {
                        val c = allCandles[i]
                        lo = min(lo, min(c.macdLine, min(c.signalLine, c.macdHist)))
                        hi = max(hi, max(c.macdLine, max(c.signalLine, c.macdHist)))
                    }
                    val absMax = max(abs(lo), abs(hi)).coerceAtLeast(0.00001) * 1.15
                    lo = -absMax
                    hi = absMax

                    val zeroY = yFor(0.0, lo, hi)
                    drawLine(
                        color = MexcPanelBorder,
                        start = Offset(0f, zeroY),
                        end = Offset(plotW, zeroY),
                        strokeWidth = 1f * density,
                        pathEffect = refDash
                    )

                    val barW = when {
                        slotW < 2.2f -> 1f
                        slotW < 4.5f -> (slotW - 1.0f).coerceAtLeast(1f)
                        else -> (slotW * 0.68f).coerceAtMost(18f * density)
                    }
                    clipRect(left = 0f, top = 0f, right = plotW, bottom = h) {
                        val macdPath = oscPathA.apply { rewind() }
                        val sigPath = oscPathB.apply { rewind() }

                        for (i in drawFirst..drawLast) {
                            val c = allCandles[i]
                            val cx = viewportGeometry.globalIndexToX(i)
                            val hy = yFor(c.macdHist, lo, hi)
                            val histTop = min(zeroY, hy)
                            val histH = max(abs(hy - zeroY), 1.5f)
                            drawRect(
                                color = (if (c.macdHist >= 0.0) MexcBullGreen else MexcBearRed).copy(alpha = 0.72f),
                                topLeft = Offset(cx - barW * 0.5f, histTop),
                                size = Size(barW, histH)
                            )
                            val my = yFor(c.macdLine, lo, hi)
                            val sy = yFor(c.signalLine, lo, hi)
                            if (i == drawFirst) {
                                macdPath.moveTo(cx, my)
                                sigPath.moveTo(cx, sy)
                            } else {
                                macdPath.lineTo(cx, my)
                                sigPath.lineTo(cx, sy)
                            }
                        }
                        drawPath(path = macdPath, color = Ema20Cyan, style = Stroke(width = 1.8f * density))
                        drawPath(path = sigPath, color = Ma20Gold, style = Stroke(width = 1.6f * density))
                    }

                    drawRect(
                        color = MexcSurfaceCard,
                        topLeft = Offset(plotW, 0f),
                        size = Size(w - plotW, h)
                    )
                    val (oscFg, oscHalo) = axisContrastColorsForBackdrop(MexcSurfaceCard)
                    drawFittedAxisText(
                        text = "0.0",
                        x = plotW + 4f * density,
                        baselineY = zeroY + 4.5f * density,
                        maxWidthPx = (w - plotW - 6f * density).coerceAtLeast(20f),
                        paint = boldMonoPaint,
                        textColor = oscFg,
                        haloColor = oscHalo,
                        haloStrokePx = 2.5f * density
                    )
                }

                "RSI" -> {
                    val lo = 0.0
                    val hi = 100.0
                    val y70 = yFor(70.0, lo, hi)
                    val y30 = yFor(30.0, lo, hi)
                    drawRect(
                        color = Ma100Violet.copy(alpha = 0.06f),
                        topLeft = Offset(0f, y70),
                        size = Size(plotW, (y30 - y70).coerceAtLeast(2f))
                    )
                    drawLine(MexcBearRed.copy(alpha = 0.55f), Offset(0f, y70), Offset(plotW, y70), 1f * density, pathEffect = refDash)
                    drawLine(MexcBullGreen.copy(alpha = 0.55f), Offset(0f, y30), Offset(plotW, y30), 1f * density, pathEffect = refDash)

                    clipRect(left = 0f, top = 0f, right = plotW, bottom = h) {
                        val rsiPath = oscPathA.apply { rewind() }
                        for (i in drawFirst..drawLast) {
                            val cx = viewportGeometry.globalIndexToX(i)
                            val ry = yFor(allCandles[i].rsi14, lo, hi)
                            if (i == drawFirst) rsiPath.moveTo(cx, ry) else rsiPath.lineTo(cx, ry)
                        }
                        drawPath(path = rsiPath, color = Ma100Violet, style = Stroke(width = 1.9f * density))
                    }

                    drawRect(
                        color = MexcSurfaceCard,
                        topLeft = Offset(plotW, 0f),
                        size = Size(w - plotW, h)
                    )
                    val (oscFg, oscHalo) = axisContrastColorsForBackdrop(MexcSurfaceCard)
                    val oscMaxW = (w - plotW - 6f * density).coerceAtLeast(20f)
                    drawFittedAxisText("70", plotW + 4f * density, y70 + 4.5f * density, oscMaxW, boldMonoPaint, oscFg, oscHalo, 2.5f * density)
                    drawFittedAxisText("30", plotW + 4f * density, y30 + 4.5f * density, oscMaxW, boldMonoPaint, oscFg, oscHalo, 2.5f * density)
                }

                "KDJ" -> {
                    val lo = 0.0
                    val hi = 100.0
                    val y80 = yFor(80.0, lo, hi)
                    val y20 = yFor(20.0, lo, hi)
                    drawLine(MexcBearRed.copy(alpha = 0.50f), Offset(0f, y80), Offset(plotW, y80), 1f * density, pathEffect = refDash)
                    drawLine(MexcBullGreen.copy(alpha = 0.50f), Offset(0f, y20), Offset(plotW, y20), 1f * density, pathEffect = refDash)

                    clipRect(left = 0f, top = 0f, right = plotW, bottom = h) {
                        val kPath = oscPathA.apply { rewind() }
                        val dPath = oscPathB.apply { rewind() }
                        val jPath = oscPathC.apply { rewind() }
                        for (i in drawFirst..drawLast) {
                            val c = allCandles[i]
                            val cx = viewportGeometry.globalIndexToX(i)
                            val ky = yFor(c.kdjK, lo, hi)
                            val dy = yFor(c.kdjD, lo, hi)
                            val jy = yFor(c.kdjJ, lo, hi)
                            if (i == drawFirst) {
                                kPath.moveTo(cx, ky)
                                dPath.moveTo(cx, dy)
                                jPath.moveTo(cx, jy)
                            } else {
                                kPath.lineTo(cx, ky)
                                dPath.lineTo(cx, dy)
                                jPath.lineTo(cx, jy)
                            }
                        }
                        drawPath(path = kPath, color = Ma20Gold, style = Stroke(width = 1.8f * density))
                        drawPath(path = dPath, color = Ema20Cyan, style = Stroke(width = 1.6f * density))
                        drawPath(path = jPath, color = Ma100Violet, style = Stroke(width = 1.3f * density))
                    }

                    drawRect(
                        color = MexcSurfaceCard,
                        topLeft = Offset(plotW, 0f),
                        size = Size(w - plotW, h)
                    )
                    val (oscFg, oscHalo) = axisContrastColorsForBackdrop(MexcSurfaceCard)
                    val oscMaxW = (w - plotW - 6f * density).coerceAtLeast(20f)
                    drawFittedAxisText("80", plotW + 4f * density, y80 + 4.5f * density, oscMaxW, boldMonoPaint, oscFg, oscHalo, 2.5f * density)
                    drawFittedAxisText("20", plotW + 4f * density, y20 + 4.5f * density, oscMaxW, boldMonoPaint, oscFg, oscHalo, 2.5f * density)
                }

                "WR" -> {
                    val lo = -100.0
                    val hi = 0.0
                    val y20 = yFor(-20.0, lo, hi)
                    val y80 = yFor(-80.0, lo, hi)
                    drawLine(MexcBearRed.copy(alpha = 0.50f), Offset(0f, y20), Offset(plotW, y20), 1f * density, pathEffect = refDash)
                    drawLine(MexcBullGreen.copy(alpha = 0.50f), Offset(0f, y80), Offset(plotW, y80), 1f * density, pathEffect = refDash)

                    clipRect(left = 0f, top = 0f, right = plotW, bottom = h) {
                        val wrPath = oscPathA.apply { rewind() }
                        for (i in drawFirst..drawLast) {
                            val cx = viewportGeometry.globalIndexToX(i)
                            val wy = yFor(-allCandles[i].wr14, lo, hi)
                            if (i == drawFirst) wrPath.moveTo(cx, wy) else wrPath.lineTo(cx, wy)
                        }
                        drawPath(path = wrPath, color = Ma200Coral, style = Stroke(width = 1.9f * density))
                    }

                    drawRect(
                        color = MexcSurfaceCard,
                        topLeft = Offset(plotW, 0f),
                        size = Size(w - plotW, h)
                    )
                    val (oscFg, oscHalo) = axisContrastColorsForBackdrop(MexcSurfaceCard)
                    val oscMaxW = (w - plotW - 6f * density).coerceAtLeast(20f)
                    drawFittedAxisText("-20", plotW + 4f * density, y20 + 4.5f * density, oscMaxW, boldMonoPaint, oscFg, oscHalo, 2.5f * density)
                    drawFittedAxisText("-80", plotW + 4f * density, y80 + 4.5f * density, oscMaxW, boldMonoPaint, oscFg, oscHalo, 2.5f * density)
                }
            }

            // Right Y-axis border & synchronized sub-pixel vertical crosshair line
            drawLine(MexcPanelBorder, Offset(plotW, 0f), Offset(plotW, h), 1.3f * density)
            if (inspectedTimestampMs != null) {
                val ix = viewportGeometry.timestampToX(inspectedCandle.timestamp)
                if (ix in 0f..plotW) {
                    drawLine(Ma50Sky, Offset(ix, 0f), Offset(ix, h), 1.2f * density, pathEffect = refDash)
                }
            }
        }
    }
}

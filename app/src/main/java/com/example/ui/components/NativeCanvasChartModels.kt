package com.example.ui.components

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import com.example.util.formatUtcTimestampFast
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

// Distinct 20 / 50 / 100 / 200 Moving Average Ribbon Palette
val Ma20Gold = Color(0xFFF5B841)
val Ma50Sky = Color(0xFF38BDF8)
val Ma100Violet = Color(0xFFC084FC)
val Ma200Coral = Color(0xFFF43F5E)

val Ema20Cyan = Color(0xFF00F0FF)
val Ema50Emerald = Color(0xFF34D399)
val Ema100Amber = Color(0xFFFB923C)
val Ema200Pink = Color(0xFFF472B6)

enum class CanvasChartSeriesStyle(
    val shortLabel: String,
    val menuTitle: String,
    val testTag: String
) {
    CANDLES("Candles", "Candlesticks", "tv_style_candles"),
    HOLLOW("Hollow", "Hollow Candles", "tv_style_hollow"),
    HEIKIN_ASHI("Heikin Ashi", "Heikin Ashi", "tv_style_heikin_ashi"),
    AREA("Area", "Area Line", "tv_style_area")
}

enum class CanvasDrawingTool(
    val shortLabel: String,
    val description: String,
    val testTag: String
) {
    CROSSHAIR("Inspect", "Crosshair & Pan", "tv_draw_crosshair"),
    TRENDLINE("Trend", "Trendline", "tv_draw_trend"),
    HORIZONTAL_RAY("Ray", "Horizontal Price Ray", "tv_draw_ray"),
    PRICE_CHANNEL("Channel", "Parallel Price Channel", "tv_draw_channel"),
    FIBONACCI("Fib", "Fibonacci Retracement", "tv_draw_fib"),
    MEASURE("Measure", "Price & Bar Measure", "tv_draw_measure")
}

internal data class NativeStudyOption(
    val key: String,
    val shortChipLabel: String,
    val fullTitle: String,
    val color: Color,
    val isDashed: Boolean = false
)

internal val NATIVE_MA_STUDIES = listOf(
    NativeStudyOption("MA20", "MA 20", "Simple MA (20)", Ma20Gold, isDashed = false),
    NativeStudyOption("MA50", "MA 50", "Simple MA (50)", Ma50Sky, isDashed = false),
    NativeStudyOption("MA100", "MA 100", "Simple MA (100)", Ma100Violet, isDashed = false),
    NativeStudyOption("MA200", "MA 200", "Simple MA (200)", Ma200Coral, isDashed = false)
)

internal val NATIVE_EMA_STUDIES = listOf(
    NativeStudyOption("EMA20", "EMA 20", "Exponential MA (20)", Ema20Cyan, isDashed = true),
    NativeStudyOption("EMA50", "EMA 50", "Exponential MA (50)", Ema50Emerald, isDashed = true),
    NativeStudyOption("EMA100", "EMA 100", "Exponential MA (100)", Ema100Amber, isDashed = true),
    NativeStudyOption("EMA200", "EMA 200", "Exponential MA (200)", Ema200Pink, isDashed = true)
)

internal val NATIVE_OVERLAY_STUDIES = listOf(
    NativeStudyOption("BOLL", "BOLL", "Bollinger Bands (20, 2)", Ma100Violet),
    NativeStudyOption("SAR", "SAR", "Parabolic SAR Dots", Ema100Amber),
    NativeStudyOption("VOL", "VOL", "Volume Histogram + MA", MexcBullGreen)
)

internal val NATIVE_OSCILLATOR_STUDIES = listOf(
    NativeStudyOption("MACD", "MACD", "MACD (12, 26, 9) Oscillator", Ema20Cyan),
    NativeStudyOption("RSI", "RSI", "Relative Strength Index (RSI 14)", Ma100Violet),
    NativeStudyOption("KDJ", "KDJ", "Stochastic KDJ (9, 3, 3)", Ma20Gold),
    NativeStudyOption("WR", "WR", "Williams %R (14)", Ma200Coral)
)

internal val ALL_KNOWN_STUDY_KEYS: Set<String> = (
    NATIVE_MA_STUDIES.map { it.key } +
        NATIVE_EMA_STUDIES.map { it.key } +
        NATIVE_OVERLAY_STUDIES.map { it.key } +
        NATIVE_OSCILLATOR_STUDIES.map { it.key }
    ).toSet()

internal fun OhlcvCandle.studyValueForKey(key: String): Double = when (key) {
    "MA20" -> sma20
    "MA50" -> sma50
    "MA100" -> sma100
    "MA200" -> sma200
    "EMA20" -> ema20
    "EMA50" -> ema50
    "EMA100" -> ema100
    "EMA200" -> ema200
    else -> close
}

data class ChartAnchorPoint(
    val timestampMs: Long,
    val priceUsd: Double
)

sealed interface NativeChartDrawing {
    data class Trendline(
        val p1: ChartAnchorPoint,
        val p2: ChartAnchorPoint
    ) : NativeChartDrawing

    data class HorizontalRay(
        val origin: ChartAnchorPoint
    ) : NativeChartDrawing

    data class PriceChannel(
        val p1: ChartAnchorPoint,
        val p2: ChartAnchorPoint,
        val priceOffsetUsd: Double
    ) : NativeChartDrawing

    data class Fibonacci(
        val p1: ChartAnchorPoint,
        val p2: ChartAnchorPoint
    ) : NativeChartDrawing

    data class MeasureBox(
        val p1: ChartAnchorPoint,
        val p2: ChartAnchorPoint
    ) : NativeChartDrawing
}

internal const val MIN_VISIBLE_BARS_FLOAT = 6f
internal const val MAX_VISIBLE_BARS_FLOAT = 420f
internal const val DEFAULT_RIGHT_MARGIN_BARS = -2.5f

internal class CanvasViewportGeometry(
    val allCandles: List<OhlcvCandle>,
    val stepMillis: Long,
    val plotWidthPx: Float,
    val plotTopPx: Float,
    val plotBottomPx: Float,
    val visibleBarsFloat: Float,
    val rightOffsetBars: Float,
    val minPrice: Double,
    val maxPrice: Double
) {
    val safeVisibleBars: Float = visibleBarsFloat.coerceIn(MIN_VISIBLE_BARS_FLOAT, MAX_VISIBLE_BARS_FLOAT)
    val slotWidthPx: Float = plotWidthPx.coerceAtLeast(1f) / safeVisibleBars

    // Continuous bar-space coordinate aligned with x = plotWidthPx (candle i center sits at i + 0.5f)
    val rightEdgeBarCoord: Float =
        (allCandles.lastIndex.coerceAtLeast(0).toFloat() + 1.0f) - rightOffsetBars
    val leftEdgeBarCoord: Float = rightEdgeBarCoord - safeVisibleBars

    val firstDrawIndex: Int = if (allCandles.isEmpty()) {
        0
    } else {
        kotlin.math.floor(leftEdgeBarCoord - 1.5f).toInt().coerceIn(0, allCandles.lastIndex)
    }

    val lastDrawIndex: Int = if (allCandles.isEmpty()) {
        0
    } else {
        kotlin.math.ceil(rightEdgeBarCoord + 1.5f).toInt().coerceIn(0, allCandles.lastIndex)
    }

    private val priceSpan = (maxPrice - minPrice).coerceAtLeast(1e-7)
    private val usableHeight = (plotBottomPx - plotTopPx).coerceAtLeast(1f)

    fun globalIndexToX(globalIdx: Int): Float =
        ((globalIdx.toFloat() + 0.5f) - leftEdgeBarCoord) * slotWidthPx

    fun xToContinuousBarIndex(x: Float): Float =
        leftEdgeBarCoord + (x / slotWidthPx) - 0.5f

    fun xToNearestGlobalIndex(x: Float): Int {
        if (allCandles.isEmpty() || !x.isFinite()) return 0
        val cont = xToContinuousBarIndex(x)
        if (!cont.isFinite()) return 0
        return cont.roundToInt().coerceIn(0, allCandles.lastIndex)
    }

    fun priceToY(price: Double): Float {
        val norm = ((price - minPrice) / priceSpan).toFloat()
        return plotBottomPx - norm * usableHeight
    }

    fun yToPrice(y: Float): Double {
        val norm = ((plotBottomPx - y) / usableHeight).toDouble().coerceIn(-0.5, 1.5)
        return (minPrice + norm * priceSpan).coerceAtLeast(0.000001)
    }

    fun timestampToX(timestampMs: Long): Float {
        if (allCandles.isEmpty()) return 0f
        val firstTs = allCandles.first().timestamp
        val lastTs = allCandles.last().timestamp
        val safeStep = stepMillis.coerceAtLeast(1_000L).toDouble()

        if (timestampMs <= firstTs) {
            val deltaBars = (timestampMs - firstTs).toDouble() / safeStep
            return (((0.5 + deltaBars) - leftEdgeBarCoord.toDouble()) * slotWidthPx).toFloat()
        }
        if (timestampMs >= lastTs) {
            val deltaBars = (timestampMs - lastTs).toDouble() / safeStep
            return (((allCandles.lastIndex + 0.5 + deltaBars) - leftEdgeBarCoord.toDouble()) * slotWidthPx).toFloat()
        }
        var lo = 0
        var hi = allCandles.lastIndex
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val midTs = allCandles[mid].timestamp
            when {
                midTs < timestampMs -> lo = mid + 1
                midTs > timestampMs -> hi = mid - 1
                else -> return globalIndexToX(mid)
            }
        }
        val leftIdx = hi.coerceIn(0, allCandles.lastIndex)
        val rightIdx = lo.coerceIn(0, allCandles.lastIndex)
        if (leftIdx == rightIdx) return globalIndexToX(leftIdx)
        val t0 = allCandles[leftIdx].timestamp
        val t1 = allCandles[rightIdx].timestamp
        val frac = if (t1 > t0) (timestampMs - t0).toFloat() / (t1 - t0).toFloat() else 0f
        return globalIndexToX(leftIdx) + frac * (globalIndexToX(rightIdx) - globalIndexToX(leftIdx))
    }

    fun xToTimestamp(x: Float): Long {
        if (allCandles.isEmpty()) return System.currentTimeMillis()
        val exactIdx = xToContinuousBarIndex(x)
        val safeStep = stepMillis.coerceAtLeast(1_000L)
        if (exactIdx <= 0f) {
            return allCandles.first().timestamp + (exactIdx * safeStep).toLong()
        }
        if (exactIdx >= allCandles.lastIndex.toFloat()) {
            val extra = exactIdx - allCandles.lastIndex.toFloat()
            return allCandles.last().timestamp + (extra * safeStep).toLong()
        }
        val i0 = exactIdx.toInt().coerceIn(0, allCandles.lastIndex)
        val i1 = (i0 + 1).coerceIn(0, allCandles.lastIndex)
        val frac = exactIdx - i0
        val t0 = allCandles[i0].timestamp
        val t1 = allCandles[i1].timestamp
        return t0 + ((t1 - t0) * frac).toLong()
    }

    fun anchorToOffset(anchor: ChartAnchorPoint): Offset =
        Offset(timestampToX(anchor.timestampMs), priceToY(anchor.priceUsd))

    fun offsetToAnchor(offset: Offset): ChartAnchorPoint =
        ChartAnchorPoint(
            timestampMs = xToTimestamp(offset.x.coerceIn(0f, plotWidthPx)),
            priceUsd = yToPrice(offset.y)
        )
}

internal fun formatSpotUsd(price: Double): String {
    if (!price.isFinite() || price <= 0.0) return "0.00000"
    return if (price >= 1.0) {
        String.format(Locale.US, "%.4f", price)
    } else {
        String.format(Locale.US, "%.5f", price)
    }
}

internal fun formatCompactYAxisUsd(price: Double): String {
    if (!price.isFinite() || price <= 0.0) return ".00000"
    return when {
        price >= 1000.0 -> String.format(Locale.US, "%.1f", price)
        price >= 100.0 -> String.format(Locale.US, "%.2f", price)
        price >= 10.0 -> String.format(Locale.US, "%.3f", price)
        price >= 0.999995 -> String.format(Locale.US, "%.4f", price)
        else -> String.format(Locale.US, "%.5f", price).removePrefix("0")
    }
}

internal fun formatCompactMlVol(vol: Double): String {
    if (!vol.isFinite() || vol <= 0.0) return "0"
    return when {
        vol >= 1_000_000.0 -> String.format(Locale.US, "%.2fM", vol / 1_000_000.0)
        vol >= 1_000.0 -> String.format(Locale.US, "%.1fK", vol / 1_000.0)
        else -> String.format(Locale.US, "%.0f", vol)
    }
}

internal fun formatUtcAxisTimestamp(timestampMs: Long, timeframe: ChartTimeframe): String {
    val mode = when (timeframe) {
        ChartTimeframe.D1, ChartTimeframe.W1 -> 2
        ChartTimeframe.H4 -> 1
        else -> 0
    }
    return formatUtcTimestampFast(timestampMs, mode)
}

private fun formatElapsedDurationCompact(durationMs: Long): String {
    val totalMin = (abs(durationMs) / 60_000L).coerceAtLeast(0L)
    val days = totalMin / 1440L
    val hours = (totalMin % 1440L) / 60L
    val mins = totalMin % 60L
    return when {
        days > 0L -> "${days}d ${hours}h"
        hours > 0L -> "${hours}h ${mins}m"
        else -> "${mins}m"
    }
}

internal fun DrawScope.drawCanvasCalloutPill(
    text: String,
    anchorX: Float,
    centerY: Float,
    bgColor: Color,
    borderColor: Color,
    textColor: Color,
    textPaint: Paint,
    maxRightPx: Float,
    alignRightEdge: Boolean = false
) {
    textPaint.color = textColor.toArgb()
    val padH = 6f * density
    val padV = 4f * density
    val textW = textPaint.measureText(text)
    val boxW = textW + padH * 2f
    val fontMetrics = textPaint.fontMetrics
    val textH = fontMetrics.descent - fontMetrics.ascent
    val boxH = textH + padV * 2f

    val left = if (alignRightEdge) {
        (anchorX - boxW).coerceIn(2f, (maxRightPx - boxW).coerceAtLeast(2f))
    } else {
        anchorX.coerceIn(4f, (maxRightPx - boxW - 4f).coerceAtLeast(4f))
    }
    val top = (centerY - boxH * 0.5f).coerceIn(2f, (size.height - boxH - 2f).coerceAtLeast(2f))

    val radius = 5f * density

    drawRoundRect(
        color = bgColor,
        topLeft = Offset(left, top),
        size = Size(boxW, boxH),
        cornerRadius = CornerRadius(radius, radius)
    )
    drawRoundRect(
        color = borderColor,
        topLeft = Offset(left, top),
        size = Size(boxW, boxH),
        cornerRadius = CornerRadius(radius, radius),
        style = Stroke(width = 1.2f * density)
    )

    val baselineY = top + padV - fontMetrics.ascent
    drawContext.canvas.nativeCanvas.drawText(text, left + padH, baselineY, textPaint)
}

internal fun DrawScope.drawAnchorHandleRing(center: Offset, color: Color) {
    val r = 4.8f * density
    drawCircle(color = MexcBgDark, radius = r, center = center)
    drawCircle(color = color, radius = r, center = center, style = Stroke(width = 2f * density))
}

private val SHARED_PREVIEW_DASH: PathEffect by lazy {
    PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f)
}
private val SHARED_FINE_DASH: PathEffect by lazy {
    PathEffect.dashPathEffect(floatArrayOf(10f, 7f), 0f)
}
private val FIB_LEVEL_SPECS = listOf(
    Triple(0.0, "0%", Color(0xFF9CA3AF)),
    Triple(0.236, "23.6%", Ma200Coral),
    Triple(0.382, "38.2%", Ma20Gold),
    Triple(0.5, "50%", MexcBullGreen),
    Triple(0.618, "61.8%", Ema20Cyan),
    Triple(0.786, "78.6%", Ma100Violet),
    Triple(1.0, "100%", Color(0xFF9CA3AF))
)

internal fun DrawScope.drawNativeChartShape(
    drawing: NativeChartDrawing,
    geo: CanvasViewportGeometry,
    textPaint: Paint,
    isPreview: Boolean,
    scratchPath: Path? = null
) {
    val previewDash = SHARED_PREVIEW_DASH
    val dashedFine = SHARED_FINE_DASH

    when (drawing) {
        is NativeChartDrawing.HorizontalRay -> {
            val p = geo.anchorToOffset(drawing.origin)
            val startX = p.x.coerceIn(0f, geo.plotWidthPx)
            drawLine(
                color = Ma20Gold,
                start = Offset(startX, p.y),
                end = Offset(geo.plotWidthPx, p.y),
                strokeWidth = 2f * density,
                pathEffect = dashedFine
            )
            drawAnchorHandleRing(Offset(startX, p.y), Ma20Gold)
            drawCanvasCalloutPill(
                text = "Ray $${formatSpotUsd(drawing.origin.priceUsd)}",
                anchorX = (startX + 10f * density).coerceAtMost(geo.plotWidthPx - 130f * density),
                centerY = p.y - 14f * density,
                bgColor = MexcSurfaceElevated.copy(alpha = 0.94f),
                borderColor = Ma20Gold,
                textColor = Ma20Gold,
                textPaint = textPaint,
                maxRightPx = geo.plotWidthPx
            )
        }

        is NativeChartDrawing.Trendline -> {
            val a = geo.anchorToOffset(drawing.p1)
            val b = geo.anchorToOffset(drawing.p2)
            drawLine(
                color = Ema20Cyan,
                start = a,
                end = b,
                strokeWidth = 2.2f * density,
                pathEffect = if (isPreview) previewDash else null
            )
            drawAnchorHandleRing(a, Ema20Cyan)
            drawAnchorHandleRing(b, Ema20Cyan)
            if (drawing.p1.priceUsd > 0.0) {
                val pct = ((drawing.p2.priceUsd - drawing.p1.priceUsd) / drawing.p1.priceUsd) * 100.0
                val sign = if (pct >= 0.0) "+" else ""
                val label = "$sign${String.format(Locale.US, "%.2f", pct)}% ($${formatSpotUsd(drawing.p2.priceUsd)})"
                drawCanvasCalloutPill(
                    text = label,
                    anchorX = (a.x + b.x) * 0.5f - 50f * density,
                    centerY = (a.y + b.y) * 0.5f - 15f * density,
                    bgColor = MexcSurfaceElevated.copy(alpha = 0.94f),
                    borderColor = Ema20Cyan,
                    textColor = Ema20Cyan,
                    textPaint = textPaint,
                    maxRightPx = geo.plotWidthPx
                )
            }
        }

        is NativeChartDrawing.PriceChannel -> {
            val a1 = geo.anchorToOffset(drawing.p1)
            val a2 = geo.anchorToOffset(drawing.p2)
            val b1 = Offset(a1.x, geo.priceToY(drawing.p1.priceUsd + drawing.priceOffsetUsd))
            val b2 = Offset(a2.x, geo.priceToY(drawing.p2.priceUsd + drawing.priceOffsetUsd))
            val mid1 = Offset(a1.x, (a1.y + b1.y) * 0.5f)
            val mid2 = Offset(a2.x, (a2.y + b2.y) * 0.5f)

            val corridor = (scratchPath ?: Path()).apply {
                rewind()
                moveTo(a1.x, a1.y)
                lineTo(a2.x, a2.y)
                lineTo(b2.x, b2.y)
                lineTo(b1.x, b1.y)
                close()
            }
            drawPath(path = corridor, color = Ma50Sky.copy(alpha = 0.12f))
            drawLine(
                color = Ma50Sky,
                start = a1,
                end = a2,
                strokeWidth = 2f * density,
                pathEffect = if (isPreview) previewDash else null
            )
            drawLine(
                color = Ma50Sky,
                start = b1,
                end = b2,
                strokeWidth = 2f * density,
                pathEffect = if (isPreview) previewDash else null
            )
            drawLine(
                color = Ma50Sky.copy(alpha = 0.65f),
                start = mid1,
                end = mid2,
                strokeWidth = 1.2f * density,
                pathEffect = dashedFine
            )
            drawAnchorHandleRing(a1, Ma50Sky)
            drawAnchorHandleRing(a2, Ma50Sky)
            drawAnchorHandleRing(b2, Ma50Sky)
        }

        is NativeChartDrawing.Fibonacci -> {
            val a = geo.anchorToOffset(drawing.p1)
            val b = geo.anchorToOffset(drawing.p2)
            val leftX = min(a.x, b.x).coerceIn(0f, geo.plotWidthPx - 24f)
            val rightX = max(max(a.x, b.x), min(geo.plotWidthPx, leftX + 190f * density))
            val diff = drawing.p2.priceUsd - drawing.p1.priceUsd

            val y382 = geo.priceToY(drawing.p2.priceUsd - diff * 0.382)
            val y618 = geo.priceToY(drawing.p2.priceUsd - diff * 0.618)
            drawRect(
                color = Ema20Cyan.copy(alpha = 0.08f),
                topLeft = Offset(leftX, min(y382, y618)),
                size = Size((rightX - leftX).coerceAtLeast(12f), abs(y618 - y382))
            )

            for ((ratio, lbl, col) in FIB_LEVEL_SPECS) {
                val pxVal = drawing.p2.priceUsd - diff * ratio
                val ly = geo.priceToY(pxVal)
                if (ly < geo.plotTopPx - 14f || ly > geo.plotBottomPx + 14f) continue
                drawLine(
                    color = col,
                    start = Offset(leftX, ly),
                    end = Offset(rightX, ly),
                    strokeWidth = if (ratio == 0.5 || ratio == 0.618) 1.9f * density else 1.2f * density,
                    pathEffect = if (ratio == 0.0 || ratio == 1.0) null else dashedFine
                )
                textPaint.color = col.toArgb()
                drawContext.canvas.nativeCanvas.drawText(
                    "$lbl $${formatSpotUsd(pxVal)}",
                    (leftX + 4f * density).coerceAtMost(geo.plotWidthPx - 135f * density),
                    ly - 4f * density,
                    textPaint
                )
            }
            drawAnchorHandleRing(a, Ma100Violet)
            drawAnchorHandleRing(b, Ma100Violet)
        }

        is NativeChartDrawing.MeasureBox -> {
            val a = geo.anchorToOffset(drawing.p1)
            val b = geo.anchorToOffset(drawing.p2)
            val deltaPx = drawing.p2.priceUsd - drawing.p1.priceUsd
            val isGain = deltaPx >= 0.0
            val boxColor = if (isGain) MexcBullGreen else MexcBearRed

            val left = min(a.x, b.x).coerceIn(0f, geo.plotWidthPx)
            val right = max(a.x, b.x).coerceIn(0f, geo.plotWidthPx)
            val top = min(a.y, b.y)
            val bottom = max(a.y, b.y)
            val rectW = (right - left).coerceAtLeast(4f)
            val rectH = (bottom - top).coerceAtLeast(4f)

            drawRect(
                color = boxColor.copy(alpha = 0.16f),
                topLeft = Offset(left, top),
                size = Size(rectW, rectH)
            )
            drawRect(
                color = boxColor,
                topLeft = Offset(left, top),
                size = Size(rectW, rectH),
                style = Stroke(width = 1.6f * density, pathEffect = if (isPreview) previewDash else null)
            )
            // Internal TradingView-style horizontal & vertical ruler crossbars
            val midX = (left + right) * 0.5f
            val midY = (top + bottom) * 0.5f
            drawLine(color = boxColor.copy(alpha = 0.75f), start = Offset(left, midY), end = Offset(right, midY), strokeWidth = 1.3f * density)
            drawLine(color = boxColor.copy(alpha = 0.75f), start = Offset(midX, top), end = Offset(midX, bottom), strokeWidth = 1.3f * density)

            val pct = if (drawing.p1.priceUsd > 0.0) (deltaPx / drawing.p1.priceUsd) * 100.0 else 0.0
            val sign = if (deltaPx >= 0.0) "+" else "-"
            val dtMs = abs(drawing.p2.timestampMs - drawing.p1.timestampMs)
            val barsCount = (dtMs.toDouble() / geo.stepMillis.coerceAtLeast(1_000L).toDouble()).roundToInt()
            val summary = "$sign$${formatSpotUsd(abs(deltaPx))} (${if (pct >= 0) "+" else ""}${String.format(Locale.US, "%.2f", pct)}%) • ${barsCount}b (${formatElapsedDurationCompact(dtMs)})"

            drawCanvasCalloutPill(
                text = summary,
                anchorX = left,
                centerY = (top - 16f * density).coerceAtLeast(geo.plotTopPx + 14f * density),
                bgColor = MexcSurfaceElevated.copy(alpha = 0.96f),
                borderColor = boxColor,
                textColor = boxColor,
                textPaint = textPaint,
                maxRightPx = geo.plotWidthPx
            )
        }
    }
}

internal fun createNativeMonospaceTextPaint(textSizePx: Float, bold: Boolean = false): Paint =
    Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.MONOSPACE, if (bold) Typeface.BOLD else Typeface.NORMAL)
        textSize = textSizePx
    }

internal fun axisContrastColorsForBackdrop(backdrop: Color): Pair<Color, Color> {
    return if (backdrop.luminance() < 0.48f) {
        // Pure-bright white foreground digits with deep dark obsidian halo
        Pair(Color.White, Color(0xF202060C))
    } else {
        // Ultra-crisp deep obsidian digits with pure-bright halo on light enamel surfaces
        Pair(Color(0xFF050B14), Color(0xF2FFFFFF))
    }
}

internal fun DrawScope.drawFittedAxisText(
    text: String,
    x: Float,
    baselineY: Float,
    maxWidthPx: Float,
    paint: Paint,
    textColor: Color = Color.White,
    haloColor: Color? = Color(0xF202060C),
    haloStrokePx: Float = 0f,
    baseScaleX: Float = 0.92f
) {
    val savedScaleX = paint.textScaleX
    val savedStyle = paint.style
    val savedStrokeWidth = paint.strokeWidth
    val savedStrokeJoin = paint.strokeJoin
    val savedStrokeCap = paint.strokeCap
    val savedColor = paint.color

    paint.style = Paint.Style.FILL
    paint.textScaleX = baseScaleX
    val measuredW = paint.measureText(text)
    if (measuredW > maxWidthPx && measuredW > 1f && maxWidthPx > 1f) {
        paint.textScaleX = (baseScaleX * (maxWidthPx / measuredW)).coerceAtLeast(0.58f)
    }

    if (haloColor != null && haloStrokePx > 0f) {
        paint.style = Paint.Style.STROKE
        paint.strokeJoin = Paint.Join.ROUND
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = haloStrokePx
        paint.color = haloColor.toArgb()
        drawContext.canvas.nativeCanvas.drawText(text, x, baselineY, paint)
    }

    paint.style = Paint.Style.FILL
    paint.strokeWidth = 0f
    paint.color = textColor.toArgb()
    drawContext.canvas.nativeCanvas.drawText(text, x, baselineY, paint)

    paint.textScaleX = savedScaleX
    paint.style = savedStyle
    paint.strokeWidth = savedStrokeWidth
    paint.strokeJoin = savedStrokeJoin
    paint.strokeCap = savedStrokeCap
    paint.color = savedColor
}



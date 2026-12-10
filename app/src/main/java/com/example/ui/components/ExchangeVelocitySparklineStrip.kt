package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.ExchangeFlow
import com.example.data.model.ExchangeType
import com.example.data.model.FlowType
import com.example.data.model.Trade
import com.example.data.model.TradeType
import com.example.data.repository.MintlayerRepository
import com.example.ui.theme.AppThemeChipShape
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.FieryRed
import com.example.ui.theme.MintlayerGreen
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.RobotoMonoFontFamily
import com.example.ui.theme.SurfaceRecessed
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextSecondary
import java.util.Locale
import kotlin.math.abs

const val VELOCITY_BUCKET_COUNT = 12
const val VELOCITY_BUCKET_DURATION_MS = 5L * 60_000L // 5 minutes per bucket
const val VELOCITY_WINDOW_DURATION_MS = 60L * 60_000L // 60 minutes rolling window

data class ExchangeHourlyVelocitySnapshot(
    val exchange: ExchangeType,
    val outflowBucketsMl: List<Double>,
    val inflowBucketsMl: List<Double>,
    val totalOutflow1hMl: Double,
    val totalInflow1hMl: Double,
    val avgOutflowMlPerMin: Double,
    val avgInflowMlPerMin: Double,
    val latest5mOutflowMlPerMin: Double,
    val latest5mInflowMlPerMin: Double,
    val peakBucketMl: Double,
    val hasActivity1h: Boolean
)

/**
 * Pure O(N) 1-hour Mintlayer DEX & on-chain inflow/outflow velocity aggregator across 12
 * chronological 5-minute buckets (P2-17).
 * Zero artificial ML floors: idle buckets stay 0.0 and idle venues report exact 0 ML/m.
 */
fun computeExchangeHourlyVelocityMap(
    trades: List<Trade>,
    flows: List<ExchangeFlow>,
    nowTimestampMs: Long? = null
): Map<ExchangeType, ExchangeHourlyVelocitySnapshot> {
    val refNowMs = MintlayerRepository.resolveTelemetryReferenceNowMs(
        trades = trades,
        flows = flows,
        explicitNowMs = nowTimestampMs
    )
    val windowStartMs = refNowMs - VELOCITY_WINDOW_DURATION_MS
    val maxAcceptedMs = refNowMs + 60_000L

    val outMatrix = ExchangeType.entries.associateWith { DoubleArray(VELOCITY_BUCKET_COUNT) }
    val inMatrix = ExchangeType.entries.associateWith { DoubleArray(VELOCITY_BUCKET_COUNT) }

    for (trade in trades) {
        if (trade.dexOrBridgeVenue != null && trade.exchange != ExchangeType.MINTLAYER_DEX) continue
        val ts = trade.timestamp
        if (ts < windowStartMs || ts > maxAcceptedMs) continue
        val clampedTs = ts.coerceAtMost(refNowMs)
        val bucketIdx = (((clampedTs - windowStartMs) / VELOCITY_BUCKET_DURATION_MS).toInt())
            .coerceIn(0, VELOCITY_BUCKET_COUNT - 1)
        if (trade.type == TradeType.BUY) {
            outMatrix.getValue(trade.exchange)[bucketIdx] += trade.amount
        } else {
            inMatrix.getValue(trade.exchange)[bucketIdx] += trade.amount
        }
    }

    for (flow in flows) {
        val ts = flow.timestamp
        if (ts < windowStartMs || ts > maxAcceptedMs) continue
        val clampedTs = ts.coerceAtMost(refNowMs)
        val bucketIdx = (((clampedTs - windowStartMs) / VELOCITY_BUCKET_DURATION_MS).toInt())
            .coerceIn(0, VELOCITY_BUCKET_COUNT - 1)
        val targetVenue = flow.exchange ?: ExchangeType.MINTLAYER_DEX
        when {
            targetVenue == ExchangeType.MINTLAYER_DEX -> {
                if (flow.flowType == FlowType.DEPOSIT) {
                    inMatrix.getValue(ExchangeType.MINTLAYER_DEX)[bucketIdx] += flow.amount
                } else {
                    outMatrix.getValue(ExchangeType.MINTLAYER_DEX)[bucketIdx] += flow.amount
                }
            }
            flow.isExternalCexFlow -> {
                if (flow.isExternalCexWithdrawal) {
                    outMatrix.getValue(targetVenue)[bucketIdx] += flow.amount
                } else if (flow.isExternalCexDeposit) {
                    inMatrix.getValue(targetVenue)[bucketIdx] += flow.amount
                }
            }
        }
    }

    return ExchangeType.entries.associateWith { ex ->
        val outArr = outMatrix.getValue(ex)
        val inArr = inMatrix.getValue(ex)
        val outList = outArr.toList()
        val inList = inArr.toList()
        val totalOut = outArr.sum()
        val totalIn = inArr.sum()
        val last5mOut = outArr.lastOrNull() ?: 0.0
        val last5mIn = inArr.lastOrNull() ?: 0.0
        val peak = maxOf(outArr.maxOrNull() ?: 0.0, inArr.maxOrNull() ?: 0.0)
        ExchangeHourlyVelocitySnapshot(
            exchange = ex,
            outflowBucketsMl = outList,
            inflowBucketsMl = inList,
            totalOutflow1hMl = totalOut,
            totalInflow1hMl = totalIn,
            avgOutflowMlPerMin = totalOut / 60.0,
            avgInflowMlPerMin = totalIn / 60.0,
            latest5mOutflowMlPerMin = last5mOut / 5.0,
            latest5mInflowMlPerMin = last5mIn / 5.0,
            peakBucketMl = peak,
            hasActivity1h = totalOut >= 0.005 || totalIn >= 0.005
        )
    }
}

fun formatMlPerMinRate(rateMlPerMin: Double): String {
    val a = abs(rateMlPerMin)
    if (a < 0.005) return "0"
    return when {
        a >= 1_000_000.0 -> String.format(Locale.US, "%.2fM", a / 1_000_000.0)
        a >= 1_000.0 -> String.format(Locale.US, "%.1fK", a / 1_000.0)
        a >= 10.0 -> String.format(Locale.US, "%.0f", a)
        a >= 1.0 -> String.format(Locale.US, "%.1f", a)
        else -> String.format(Locale.US, "%.2f", a)
    }
}

/**
 * Compact, universal-phone-ready 1-hour dual-line velocity sparkline strip.
 * Plots 12 five-minute buckets of ML Outflow (MintlayerGreen) vs ML Inflow (FieryRed)
 * paired with >= 14sp live ML/min velocity readouts and zero text truncation.
 * Tapping toggles between 60-minute average rate ("1H VEL (5M)") and latest 5-minute burst ("LAST 5M BURST").
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExchangeHourlyVelocitySparklineStrip(
    snapshot: ExchangeHourlyVelocitySnapshot,
    tagPrefix: String = "netflow",
    modifier: Modifier = Modifier
) {
    var showLatest5mBurst by remember { mutableStateOf(false) }

    val activeOutRate = if (showLatest5mBurst) {
        snapshot.latest5mOutflowMlPerMin
    } else {
        snapshot.avgOutflowMlPerMin
    }
    val activeInRate = if (showLatest5mBurst) {
        snapshot.latest5mInflowMlPerMin
    } else {
        snapshot.avgInflowMlPerMin
    }
    val hasRateInSelectedMode = activeOutRate >= 0.005 || activeInRate >= 0.005
    val modeTitle = if (showLatest5mBurst) "LAST 5M BURST" else "1H VEL (5M)"
    val exSlug = snapshot.exchange.name.lowercase()
    val a11ySummary = if (hasRateInSelectedMode) {
        "${snapshot.exchange.displayName} $modeTitle outflow +${formatMlPerMinRate(activeOutRate)} ML per minute, inflow -${formatMlPerMinRate(activeInRate)} ML per minute. Tap to switch rate window."
    } else {
        "${snapshot.exchange.displayName} $modeTitle 0 ML per minute. Tap to switch rate window."
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .clip(AppThemeChipShape)
            .background(SurfaceRecessed)
            .border(
                width = 1.dp,
                color = if (showLatest5mBurst) NeonCyan.copy(alpha = 0.55f) else BorderSubtle.copy(alpha = 0.55f),
                shape = AppThemeChipShape
            )
            .clickable(role = Role.Button) { showLatest5mBurst = !showLatest5mBurst }
            .semantics { contentDescription = a11ySummary }
            .padding(horizontal = 8.dp, vertical = 6.dp)
            .testTag("${tagPrefix}_velocity_strip_$exSlug")
    ) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = modeTitle,
                style = MaterialTheme.typography.labelSmall,
                color = if (showLatest5mBurst) NeonCyan else TextSecondary,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                modifier = Modifier.padding(end = 6.dp)
            )

            if (!hasRateInSelectedMode) {
                Text(
                    text = "0 ML/m",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.End
                ) {
                    Text(
                        text = "+${formatMlPerMinRate(activeOutRate)}/m",
                        style = MaterialTheme.typography.labelSmall,
                        color = MintlayerGreen,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                    Text(
                        text = " • ",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                    Text(
                        text = "-${formatMlPerMinRate(activeInRate)}/m",
                        style = MaterialTheme.typography.labelSmall,
                        color = FieryRed,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(5.dp))

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(38.dp)
                .testTag("${tagPrefix}_velocity_canvas_$exSlug")
        ) {
            val w = size.width
            val h = size.height
            if (w <= 2f || h <= 2f) return@Canvas

            val padX = 4.dp.toPx()
            val topY = 5.dp.toPx()
            val bottomY = (h - 4.dp.toPx()).coerceAtLeast(topY + 4f)
            val usableW = (w - padX * 2f).coerceAtLeast(1f)
            val usableH = (bottomY - topY).coerceAtLeast(1f)
            val count = snapshot.outflowBucketsMl.size.coerceAtLeast(2)

            // Subtle 5-minute interval ticks + dashed zero baseline
            val dashEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
            drawLine(
                color = BorderSubtle.copy(alpha = 0.50f),
                start = Offset(padX, bottomY),
                end = Offset(w - padX, bottomY),
                strokeWidth = 1.dp.toPx(),
                pathEffect = dashEffect
            )
            for (i in 0 until count step 3) {
                val tx = padX + (i.toFloat() / (count - 1).toFloat()) * usableW
                drawLine(
                    color = BorderSubtle.copy(alpha = 0.25f),
                    start = Offset(tx, topY),
                    end = Offset(tx, bottomY),
                    strokeWidth = 1.dp.toPx()
                )
            }

            if (showLatest5mBurst) {
                val lastStartX = padX + ((count - 2).toFloat() / (count - 1).toFloat()) * usableW
                drawRect(
                    color = NeonCyan.copy(alpha = 0.10f),
                    topLeft = Offset(lastStartX, 0f),
                    size = androidx.compose.ui.geometry.Size((w - padX - lastStartX).coerceAtLeast(2f), h)
                )
            }

            if (!snapshot.hasActivity1h || snapshot.peakBucketMl <= 0.0) {
                // Honest flat zero-velocity dual baselines when no 1H flow occurred
                drawLine(
                    color = FieryRed.copy(alpha = 0.35f),
                    start = Offset(padX, bottomY),
                    end = Offset(w - padX, bottomY),
                    strokeWidth = 1.5.dp.toPx(),
                    cap = StrokeCap.Round
                )
                drawLine(
                    color = MintlayerGreen.copy(alpha = 0.45f),
                    start = Offset(padX, bottomY),
                    end = Offset(w - padX, bottomY),
                    strokeWidth = 1.8.dp.toPx(),
                    cap = StrokeCap.Round
                )
                return@Canvas
            }

            val scaleMax = snapshot.peakBucketMl.coerceAtLeast(1e-6)
            val outPoints = snapshot.outflowBucketsMl.mapIndexed { idx, v ->
                val x = padX + (idx.toFloat() / (count - 1).toFloat()) * usableW
                val ratio = (v / scaleMax).toFloat().coerceIn(0f, 1f)
                Offset(x, bottomY - ratio * usableH)
            }
            val inPoints = snapshot.inflowBucketsMl.mapIndexed { idx, v ->
                val x = padX + (idx.toFloat() / (count - 1).toFloat()) * usableW
                val ratio = (v / scaleMax).toFloat().coerceIn(0f, 1f)
                Offset(x, bottomY - ratio * usableH)
            }

            // Draw Inflow (FieryRed) area + curve first, then Outflow (MintlayerGreen) area + curve
            drawVelocitySeries(
                points = inPoints,
                lineColor = FieryRed,
                fillTopAlpha = 0.18f,
                strokeWidthPx = 1.8.dp.toPx(),
                topBoundY = topY,
                bottomBoundY = bottomY,
                emphasizeEndpoint = snapshot.latest5mInflowMlPerMin > snapshot.latest5mOutflowMlPerMin &&
                    snapshot.latest5mInflowMlPerMin >= 0.005
            )
            drawVelocitySeries(
                points = outPoints,
                lineColor = MintlayerGreen,
                fillTopAlpha = 0.22f,
                strokeWidthPx = 2.1.dp.toPx(),
                topBoundY = topY,
                bottomBoundY = bottomY,
                emphasizeEndpoint = snapshot.latest5mOutflowMlPerMin >= snapshot.latest5mInflowMlPerMin &&
                    snapshot.latest5mOutflowMlPerMin >= 0.005
            )
        }
    }
}

private fun DrawScope.drawVelocitySeries(
    points: List<Offset>,
    lineColor: Color,
    fillTopAlpha: Float,
    strokeWidthPx: Float,
    topBoundY: Float,
    bottomBoundY: Float,
    emphasizeEndpoint: Boolean
) {
    if (points.size < 2) return

    val linePath = Path().apply {
        moveTo(points.first().x, points.first().y)
        for (i in 0 until points.lastIndex) {
            val p0 = points[i]
            val p1 = points[i + 1]
            val midX = (p0.x + p1.x) * 0.5f
            cubicTo(
                midX, p0.y.coerceIn(topBoundY, bottomBoundY),
                midX, p1.y.coerceIn(topBoundY, bottomBoundY),
                p1.x, p1.y.coerceIn(topBoundY, bottomBoundY)
            )
        }
    }

    val fillPath = Path().apply {
        addPath(linePath)
        lineTo(points.last().x, bottomBoundY)
        lineTo(points.first().x, bottomBoundY)
        close()
    }

    drawPath(
        path = fillPath,
        brush = Brush.verticalGradient(
            colors = listOf(
                lineColor.copy(alpha = fillTopAlpha),
                lineColor.copy(alpha = 0.01f)
            ),
            startY = topBoundY,
            endY = bottomBoundY
        )
    )

    drawPath(
        path = linePath,
        color = lineColor,
        style = Stroke(
            width = strokeWidthPx,
            cap = StrokeCap.Round,
            join = StrokeJoin.Round
        )
    )

    val endPt = points.last()
    if (emphasizeEndpoint) {
        drawCircle(
            color = lineColor.copy(alpha = 0.32f),
            radius = 5.5.dp.toPx(),
            center = endPt
        )
    }
    drawCircle(
        color = lineColor,
        radius = if (emphasizeEndpoint) 3.dp.toPx() else 2.2.dp.toPx(),
        center = endPt
    )
}

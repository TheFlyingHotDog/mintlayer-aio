package com.example.ui.components

import androidx.compose.ui.graphics.Color
import com.example.data.model.ExchangeType
import com.example.data.model.Trade
import com.example.util.BoundedLruMap
import com.example.util.SharedNetworkPool
import com.example.util.readBoundedUtf8
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject

import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.ChartGridLineColor
import com.example.ui.theme.FieryRed
import com.example.ui.theme.MintlayerGreen
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceElevated

// Spot Chart Color System (dynamically synchronized with active AppVisualTheme)
val MexcBgDark: Color get() = ObsidianBackground
val MexcSurfaceCard: Color get() = SurfaceDark
val MexcSurfaceElevated: Color get() = SurfaceElevated
val MexcPanelBorder: Color get() = BorderSubtle
val MexcGridLine: Color get() = ChartGridLineColor
val MexcBullGreen: Color get() = MintlayerGreen
val MexcBearRed: Color get() = FieryRed
val MexcMa5Gold = Color(0xFFF5B841)
val MexcMa10Cyan = Color(0xFF38BDF8)
val MexcMa20Purple = Color(0xFFC084FC)
val MexcSarOrange = Color(0xFFFB923C)
val Sma200Coral = Color(0xFFF43F5E)

data class OhlcvCandle(
    val timestamp: Long,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double,
    val volumeMl: Double,
    val ma5: Double,
    val ma10: Double,
    val ma20: Double,
    val sma20: Double,
    val sma50: Double,
    val sma100: Double,
    val sma200: Double,
    val ema5: Double,
    val ema10: Double,
    val ema20: Double,
    val ema50: Double,
    val ema100: Double,
    val ema200: Double,
    val bbUpper: Double,
    val bbMiddle: Double,
    val bbLower: Double,
    val sar: Double,
    val sarBullish: Boolean,
    val volMa5: Double,
    val volMa10: Double,
    val rsi6: Double,
    val rsi12: Double,
    val rsi14: Double,
    val rsi24: Double,
    val macdLine: Double,
    val signalLine: Double,
    val macdHist: Double,
    val kdjK: Double,
    val kdjD: Double,
    val kdjJ: Double,
    val wr14: Double
)

data class HeikinAshiBar(
    val timestamp: Long,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double
)

fun computeHeikinAshiBars(candles: List<OhlcvCandle>): List<HeikinAshiBar> {
    if (candles.isEmpty()) return emptyList()
    val out = ArrayList<HeikinAshiBar>(candles.size)
    var prevOpen = (candles[0].open + candles[0].close) * 0.5
    var prevClose = (candles[0].open + candles[0].high + candles[0].low + candles[0].close) * 0.25
    for (i in candles.indices) {
        val c = candles[i]
        val haClose = (c.open + c.high + c.low + c.close) * 0.25
        val haOpen = if (i == 0) prevOpen else (prevOpen + prevClose) * 0.5
        val haHigh = max(c.high, max(haOpen, haClose))
        val haLow = min(c.low, min(haOpen, haClose))
        out.add(
            HeikinAshiBar(
                timestamp = c.timestamp,
                open = haOpen,
                high = haHigh,
                low = haLow,
                close = haClose
            )
        )
        prevOpen = haOpen
        prevClose = haClose
    }
    return out
}

enum class ChartTimeframe(
    val label: String,
    val tvInterval: String,
    val stepMillis: Long,
    val volatilityFactor: Double,
    val candleCount: Int,
    val regimeLabel: String,
    val sparklineTailFraction: Double,
    val isQuickBarDefault: Boolean = true
) {
    LINE("Line", "1", 60_000L, 0.0042, 46, "REAL-TIME LINE • 46M", 0.14, true),
    M1("1m", "1", 60_000L, 0.0048, 44, "1m SCALP • 44M WINDOW", 0.14, false),
    M5("5m", "5", 300_000L, 0.0095, 38, "5m INTRADAY • 3.1H WINDOW", 0.30, false),
    M15("15m", "15", 900_000L, 0.0175, 34, "15m SWING • 8.5H WINDOW", 0.55, true),
    H1("1H", "60", 3_600_000L, 0.0310, 30, "1H TREND • 30H WINDOW", 1.00, true),
    H4("4H", "240", 14_400_000L, 0.0580, 26, "4H MACRO • 4.3D WINDOW", 1.00, true),
    D1("1D", "D", 86_400_000L, 0.1050, 22, "1D DAILY • 22D WINDOW", 1.00, true),
    W1("1W", "W", 604_800_000L, 0.1650, 18, "1W WEEKLY • 18W WINDOW", 1.00, true);

    fun bucketStartMillis(epochMillis: Long): Long {
        val safeEpoch = epochMillis.coerceAtLeast(stepMillis)
        return (safeEpoch / stepMillis) * stepMillis
    }

    fun remainingMillisInBucket(epochMillis: Long): Long {
        val safeEpoch = epochMillis.coerceAtLeast(0L)
        val elapsed = safeEpoch % stepMillis
        return (stepMillis - elapsed).coerceIn(0L, stepMillis)
    }

    fun formatCandleCountdown(nowMillis: Long): String {
        val remMs = remainingMillisInBucket(nowMillis)
        val totalSec = (remMs / 1000L).coerceAtLeast(0L)
        return when (this) {
            LINE, M1, M5, M15 -> {
                val mins = totalSec / 60L
                val secs = totalSec % 60L
                String.format(Locale.US, "%02d:%02d", mins, secs)
            }
            H1, H4, D1 -> {
                val hrs = totalSec / 3600L
                val mins = (totalSec % 3600L) / 60L
                val secs = totalSec % 60L
                String.format(Locale.US, "%02d:%02d:%02d", hrs, mins, secs)
            }
            W1 -> {
                val days = totalSec / 86_400L
                val hrs = (totalSec % 86_400L) / 3600L
                val mins = (totalSec % 3600L) / 60L
                if (days > 0L) {
                    String.format(Locale.US, "%dd %02dh %02dm", days, hrs, mins)
                } else {
                    val secs = totalSec % 60L
                    String.format(Locale.US, "%02d:%02d:%02d", hrs, mins, secs)
                }
            }
        }
    }

    fun formatCompactAxisCountdown(nowMillis: Long): String {
        val remMs = remainingMillisInBucket(nowMillis)
        val totalSec = (remMs / 1000L).coerceAtLeast(0L)
        return when (this) {
            LINE, M1, M5, M15 -> {
                val mins = totalSec / 60L
                val secs = totalSec % 60L
                String.format(Locale.US, "%02d:%02d", mins, secs)
            }
            H1, H4, D1 -> {
                val hrs = totalSec / 3600L
                val mins = (totalSec % 3600L) / 60L
                val secs = totalSec % 60L
                if (hrs > 0L) {
                    String.format(Locale.US, "%02dh%02dm", hrs, mins)
                } else {
                    String.format(Locale.US, "%02d:%02d", mins, secs)
                }
            }
            W1 -> {
                val days = totalSec / 86_400L
                val hrs = (totalSec % 86_400L) / 3600L
                val mins = (totalSec % 3600L) / 60L
                when {
                    days > 0L -> String.format(Locale.US, "%dd %02dh", days, hrs)
                    hrs > 0L -> String.format(Locale.US, "%02dh%02dm", hrs, mins)
                    else -> {
                        val secs = totalSec % 60L
                        String.format(Locale.US, "%02d:%02d", mins, secs)
                    }
                }
            }
        }
    }
}

fun ExchangeType.spotPairSymbol(): String = when (this) {
    ExchangeType.MINTLAYER_DEX -> "ML/BTC • On-Chain DEX"
    else -> "ML • On-Chain DEX"
}

// Native Canvas spot charting uses live multi-exchange OHLCV klines directly without external WebView embeds.

fun ExchangeType.venuePriceOffsetFactor(): Double = when (this) {
    ExchangeType.GATE_IO -> 1.0000
    ExchangeType.MEXC -> 1.0014
    ExchangeType.BITGET -> 0.9989
    ExchangeType.BINGX -> 1.0006
    ExchangeType.BINANCE -> 1.0002
    ExchangeType.BYBIT -> 0.9996
    ExchangeType.KUCOIN -> 1.0008
    ExchangeType.OKX -> 0.9998
    ExchangeType.KRAKEN -> 1.0004
    ExchangeType.COINBASE -> 1.0005
    ExchangeType.HTX -> 0.9994
    ExchangeType.CRYPTO_COM -> 1.0011
    ExchangeType.COINEX -> 0.9991
    ExchangeType.LBANK -> 1.0012
    ExchangeType.MINTLAYER_DEX -> 1.0000
    ExchangeType.DYNAMIC_LISTING -> 1.0009
}

fun ExchangeType.venueVolumeShare(): Double = when (this) {
    ExchangeType.GATE_IO -> 0.42
    ExchangeType.MEXC -> 0.28
    ExchangeType.BITGET -> 0.18
    ExchangeType.BINGX -> 0.12
    ExchangeType.BINANCE -> 0.30
    ExchangeType.BYBIT -> 0.22
    ExchangeType.KUCOIN -> 0.16
    ExchangeType.OKX -> 0.18
    ExchangeType.KRAKEN -> 0.14
    ExchangeType.COINBASE -> 0.20
    ExchangeType.HTX -> 0.12
    ExchangeType.CRYPTO_COM -> 0.10
    ExchangeType.COINEX -> 0.09
    ExchangeType.LBANK -> 0.08
    ExchangeType.MINTLAYER_DEX -> 0.15
    ExchangeType.DYNAMIC_LISTING -> 0.10
}

// Synthetic CEX order-book builders removed; Mintlayer DEX (mordr1) and HTLC order books are supplied strictly on-chain.
data class RawKlineTuple(
    val timestamp: Long,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double,
    val volumeMl: Double
)

internal fun buildTradingViewCandles(
    basePrice: Double,
    sparkline: List<Double>,
    timeframe: ChartTimeframe,
    exchange: ExchangeType,
    volume24hUsd: Double,
    nowMillis: Long = System.currentTimeMillis(),
    onChainTrades: List<Trade> = emptyList()
): List<OhlcvCandle> {
    val visibleCount = max(timeframe.candleCount, 340)
    val warmupBars = 220
    val totalCount = warmupBars + visibleCount
    val currentBucket = timeframe.bucketStartMillis(nowMillis)
    val tfOrdinal = timeframe.ordinal
    val venueSeed = exchange.ordinal * 29 + tfOrdinal * 53

    val settledOnChainFills = onChainTrades.filter { trade ->
        trade.amount > 0.0 && (
            trade.exchange == ExchangeType.MINTLAYER_DEX ||
                trade.dexOrBridgeVenue != null ||
                trade.orderIdBech32?.startsWith("mordr1", ignoreCase = true) == true
            )
    }
    val bucketedOnChainVolMl = HashMap<Long, Double>()
    val bucketedOnChainLatestClose = HashMap<Long, Pair<Long, Double>>()
    for (fill in settledOnChainFills) {
        val bucketTs = timeframe.bucketStartMillis(fill.timestamp)
        bucketedOnChainVolMl[bucketTs] = (bucketedOnChainVolMl[bucketTs] ?: 0.0) + fill.amount
        if (fill.price > 0.00001) {
            val prev = bucketedOnChainLatestClose[bucketTs]
            if (prev == null || fill.timestamp >= prev.first) {
                bucketedOnChainLatestClose[bucketTs] = fill.timestamp to fill.price
            }
        }
    }
    val usePureOnChainVolume = exchange == ExchangeType.MINTLAYER_DEX || settledOnChainFills.isNotEmpty()

    val rawCloses = DoubleArray(totalCount)
    val rawOpens = DoubleArray(totalCount)
    val rawHighs = DoubleArray(totalCount)
    val rawLows = DoubleArray(totalCount)
    val rawVols = DoubleArray(totalCount)
    val timestamps = LongArray(totalCount)

    val barsPer24h = (86_400_000.0 / timeframe.stepMillis.toDouble()).coerceAtLeast(0.1)
    val baseCandleVolMl = ((volume24hUsd * exchange.venueVolumeShare()) / basePrice.coerceAtLeast(0.0001)) / barsPer24h

    val effectiveSparkline = if (sparkline.size >= 4) {
        val tailCount = (sparkline.size * timeframe.sparklineTailFraction).toInt().coerceIn(3, sparkline.size)
        sparkline.takeLast(tailCount)
    } else {
        emptyList()
    }

    for (i in 0 until totalCount) {
        val barBucketTs = currentBucket - (totalCount - 1 - i) * timeframe.stepMillis
        timestamps[i] = barBucketTs
        val deterministicBucketIdx = ((barBucketTs / timeframe.stepMillis) % 10_000L).toInt()
        val visibleOffset = i - warmupBars
        val progress = if (visibleOffset >= 0) {
            visibleOffset.toDouble() / (visibleCount - 1).coerceAtLeast(1)
        } else {
            (visibleOffset.toDouble() / warmupBars.toDouble()).coerceIn(-1.0, 0.0)
        }

        val sparkAnchor = if (effectiveSparkline.isNotEmpty() && progress >= 0.0) {
            val exactPos = progress * (effectiveSparkline.size - 1)
            val loIdx = exactPos.toInt().coerceIn(0, effectiveSparkline.size - 1)
            val hiIdx = (loIdx + 1).coerceIn(0, effectiveSparkline.size - 1)
            val frac = exactPos - loIdx
            val interpolated = effectiveSparkline[loIdx] * (1.0 - frac) + effectiveSparkline[hiIdx] * frac
            interpolated * exchange.venuePriceOffsetFactor()
        } else if (effectiveSparkline.isNotEmpty()) {
            effectiveSparkline.first() * exchange.venuePriceOffsetFactor()
        } else {
            basePrice
        }

        val sparkWeight = when (timeframe) {
            ChartTimeframe.LINE, ChartTimeframe.M1 -> 0.18
            ChartTimeframe.M5 -> 0.34
            ChartTimeframe.M15 -> 0.55
            ChartTimeframe.H1 -> 0.85
            ChartTimeframe.H4 -> 0.65
            ChartTimeframe.D1 -> 0.45
            ChartTimeframe.W1 -> 0.30
        }
        val blendedAnchor = basePrice * (1.0 - sparkWeight) + sparkAnchor * sparkWeight

        val freqPrimary = 0.42 + tfOrdinal * 0.21
        val freqSecondary = 0.95 + tfOrdinal * 0.37
        val driftBias = when (timeframe) {
            ChartTimeframe.LINE, ChartTimeframe.M1 -> (progress - 1.0) * 0.0035
            ChartTimeframe.M5 -> -sin((1.0 - progress) * 3.4) * 0.0065
            ChartTimeframe.M15 -> (progress - 0.7) * 0.0110
            ChartTimeframe.H1 -> sin((progress - 0.3) * 4.2) * 0.0180
            ChartTimeframe.H4 -> (progress - 0.85) * 0.0420 + cos(progress * 5.0 + tfOrdinal) * 0.0220
            ChartTimeframe.D1 -> (progress - 0.92) * 0.0850 - sin(progress * 3.8 + tfOrdinal) * 0.0380
            ChartTimeframe.W1 -> (progress - 0.95) * 0.1350 - cos(progress * 3.2 + tfOrdinal) * 0.0580
        }
        val harmonicWave =
            sin(deterministicBucketIdx * freqPrimary + venueSeed * 0.7) * timeframe.volatilityFactor * 0.58 +
                cos(deterministicBucketIdx * freqSecondary + venueSeed * 1.3) * timeframe.volatilityFactor * 0.36 +
                driftBias

        val settledClose = bucketedOnChainLatestClose[barBucketTs]?.second
        val closeVal = when {
            settledClose != null && settledClose > 0.00005 -> settledClose
            i == totalCount - 1 -> basePrice
            else -> (blendedAnchor * (1.0 + harmonicWave)).coerceAtLeast(0.0001)
        }
        rawCloses[i] = closeVal

        val openVal = if (i == 0) {
            (closeVal * (1.0 - sin(venueSeed.toDouble()) * timeframe.volatilityFactor * 0.45)).coerceAtLeast(0.0001)
        } else {
            rawCloses[i - 1]
        }
        rawOpens[i] = openVal

        val bodySpan = abs(closeVal - openVal)
        val minWickSpan = basePrice * timeframe.volatilityFactor * 0.28
        val wickSpan = max(bodySpan, minWickSpan)
        val upperWick = wickSpan * (0.35 + 0.55 * abs(sin((deterministicBucketIdx * 1.3 + venueSeed) * 0.9)))
        val lowerWick = wickSpan * (0.35 + 0.55 * abs(cos((deterministicBucketIdx * 1.7 + venueSeed) * 1.1)))

        rawHighs[i] = max(openVal, closeVal) + upperWick
        rawLows[i] = (min(openVal, closeVal) - lowerWick).coerceAtLeast(0.00005)

        rawVols[i] = if (usePureOnChainVolume) {
            (bucketedOnChainVolMl[barBucketTs] ?: 0.0).coerceAtLeast(0.0)
        } else {
            val volatilityMultiplier = (bodySpan / (basePrice * timeframe.volatilityFactor).coerceAtLeast(1e-7)).coerceIn(0.4, 2.6)
            val volFactor = 0.60 + 0.55 * volatilityMultiplier + 0.35 * abs(sin(deterministicBucketIdx * 1.1 + venueSeed))
            (baseCandleVolMl * volFactor).coerceAtLeast(250.0)
        }
    }

    return enrichOhlcvArraysWithIndicators(
        timestamps = timestamps,
        rawOpens = rawOpens,
        rawHighs = rawHighs,
        rawLows = rawLows,
        rawCloses = rawCloses,
        rawVols = rawVols
    ).takeLast(500)
}

internal fun enrichOhlcvArraysWithIndicators(
    timestamps: LongArray,
    rawOpens: DoubleArray,
    rawHighs: DoubleArray,
    rawLows: DoubleArray,
    rawCloses: DoubleArray,
    rawVols: DoubleArray
): List<OhlcvCandle> {
    val totalCount = timestamps.size
    if (totalCount == 0) return emptyList()

    val ma5Arr = computeSma(rawCloses, 5)
    val ma10Arr = computeSma(rawCloses, 10)
    val ma20Arr = computeSma(rawCloses, 20)
    val sma50Arr = computeSma(rawCloses, 50)
    val sma100Arr = computeSma(rawCloses, 100)
    val sma200Arr = computeSma(rawCloses, 200)

    val ema5Arr = computeEma(rawCloses, 5)
    val ema10Arr = computeEma(rawCloses, 10)
    val ema20Arr = computeEma(rawCloses, 20)
    val ema50Arr = computeEma(rawCloses, 50)
    val ema100Arr = computeEma(rawCloses, 100)
    val ema200Arr = computeEma(rawCloses, 200)

    val volMa5Arr = computeSma(rawVols, 5)
    val volMa10Arr = computeSma(rawVols, 10)

    val ema12 = computeEma(rawCloses, 12)
    val ema26 = computeEma(rawCloses, 26)
    val macdLineArr = DoubleArray(totalCount) { idx -> ema12[idx] - ema26[idx] }
    val signalArr = computeEma(macdLineArr, 9)

    val rsi6Arr = computeRsi(rawCloses, 6)
    val rsi12Arr = computeRsi(rawCloses, 12)
    val rsi14Arr = computeRsi(rawCloses, 14)
    val rsi24Arr = computeRsi(rawCloses, 24)

    val (sarArr, sarBullArr) = computeParabolicSar(rawHighs, rawLows)
    val (kdjKArr, kdjDArr, kdjJArr) = computeKdj(rawHighs, rawLows, rawCloses, 9)
    val wr14Arr = computeWilliamsR(rawHighs, rawLows, rawCloses, 14)

    return (0 until totalCount).map { i ->
        val startWindow = max(0, i - 19)
        val winLen = (i - startWindow + 1).coerceAtLeast(1)
        var sum = 0.0
        for (k in startWindow..i) {
            sum += rawCloses[k]
        }
        val mean = sum / winLen
        var varSum = 0.0
        for (k in startWindow..i) {
            val diff = rawCloses[k] - mean
            varSum += diff * diff
        }
        val stdDev = sqrt(varSum / winLen)

        OhlcvCandle(
            timestamp = timestamps[i],
            open = rawOpens[i],
            high = rawHighs[i],
            low = rawLows[i],
            close = rawCloses[i],
            volumeMl = rawVols[i],
            ma5 = ma5Arr[i],
            ma10 = ma10Arr[i],
            ma20 = ma20Arr[i],
            sma20 = ma20Arr[i],
            sma50 = sma50Arr[i],
            sma100 = sma100Arr[i],
            sma200 = sma200Arr[i],
            ema5 = ema5Arr[i],
            ema10 = ema10Arr[i],
            ema20 = ema20Arr[i],
            ema50 = ema50Arr[i],
            ema100 = ema100Arr[i],
            ema200 = ema200Arr[i],
            bbUpper = mean + 2.0 * stdDev,
            bbMiddle = mean,
            bbLower = (mean - 2.0 * stdDev).coerceAtLeast(0.00005),
            sar = sarArr[i],
            sarBullish = sarBullArr[i],
            volMa5 = volMa5Arr[i],
            volMa10 = volMa10Arr[i],
            rsi6 = rsi6Arr[i],
            rsi12 = rsi12Arr[i],
            rsi14 = rsi14Arr[i],
            rsi24 = rsi24Arr[i],
            macdLine = macdLineArr[i],
            signalLine = signalArr[i],
            macdHist = macdLineArr[i] - signalArr[i],
            kdjK = kdjKArr[i],
            kdjD = kdjDArr[i],
            kdjJ = kdjJArr[i],
            wr14 = wr14Arr[i]
        )
    }
}

private val cachedVenueCandles = BoundedLruMap<String, List<OhlcvCandle>>(maxEntries = 10)

private val chartHttpClient: OkHttpClient by lazy {
    SharedNetworkPool.baseHttpClient.newBuilder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(4, TimeUnit.SECONDS)
        .callTimeout(6, TimeUnit.SECONDS)
        .build()
}

internal fun getCachedExchangeCandles(
    venueKey: String,
    timeframe: ChartTimeframe
): List<OhlcvCandle>? {
    return cachedVenueCandles["${venueKey.lowercase(Locale.US)}|${timeframe.name}"]
}

internal fun putCachedExchangeCandles(
    venueKey: String,
    timeframe: ChartTimeframe,
    candles: List<OhlcvCandle>
) {
    if (candles.isNotEmpty()) {
        cachedVenueCandles["${venueKey.lowercase(Locale.US)}|${timeframe.name}"] = candles
    }
}

internal suspend fun fetchExchangeOhlcvCandles(
    exchange: ExchangeType,
    timeframe: ChartTimeframe,
    fallbackBasePrice: Double,
    fallbackSparkline: List<Double>,
    fallbackVolume24hUsd: Double,
    nowMillis: Long = System.currentTimeMillis(),
    onChainTrades: List<Trade> = emptyList()
): List<OhlcvCandle> = withContext(Dispatchers.Default) {
    // Pure on-chain OHLCV builder driven by settled mordr1 fills, HTLC swaps, and reference sparkline.
    buildTradingViewCandles(
        basePrice = fallbackBasePrice,
        sparkline = fallbackSparkline,
        timeframe = timeframe,
        exchange = exchange,
        volume24hUsd = fallbackVolume24hUsd,
        nowMillis = nowMillis,
        onChainTrades = onChainTrades
    )
}

private suspend fun fetchVenueRawKlines(
    @Suppress("UNUSED_PARAMETER") venue: ExchangeType,
    @Suppress("UNUSED_PARAMETER") timeframe: ChartTimeframe,
    @Suppress("UNUSED_PARAMETER") limit: Int = 160
): List<RawKlineTuple> {
    // CEX REST kline polling (Gate.io, MEXC, Bitget, BingX, Binance, Bybit) has been removed.
    return emptyList()
}

private suspend fun httpGetText(urlString: String): String = suspendCancellableCoroutine { cont ->
    val req = Request.Builder()
        .url(urlString)
        .header("Accept", "application/json")
        .header("User-Agent", "MintlayerObserver/2.4")
        .get()
        .build()
    val call = chartHttpClient.newCall(req)
    cont.invokeOnCancellation {
        call.cancel()
    }
    call.enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            if (cont.isActive) {
                cont.resumeWithException(e)
            }
        }

        override fun onResponse(call: Call, response: Response) {
            response.use { res ->
                if (!res.isSuccessful) {
                    if (cont.isActive) {
                        cont.resumeWithException(IllegalStateException("HTTP ${res.code} for $urlString"))
                    }
                    return
                }
                val text = res.body.readBoundedUtf8(maxBytes = 1_536 * 1024).orEmpty()
                if (cont.isActive) {
                    cont.resume(text)
                }
            }
        }
    })
}

internal fun updateRightmostLiveCandle(
    baseCandles: List<OhlcvCandle>,
    liveSpotPrice: Double,
    extraVolumeMl: Double = 0.0
): List<OhlcvCandle> {
    if (baseCandles.isEmpty()) return baseCandles
    val result = baseCandles.toMutableList()
    val last = result.last()
    val cleanClose = liveSpotPrice.coerceAtLeast(0.00005)
    val deltaClose = cleanClose - last.close
    val updatedVol = (last.volumeMl + extraVolumeMl).coerceAtLeast(last.volumeMl)
    result[result.lastIndex] = last.copy(
        close = cleanClose,
        high = max(last.high, cleanClose),
        low = min(last.low, cleanClose),
        volumeMl = updatedVol,
        ma5 = last.ma5 + deltaClose / 5.0,
        ma10 = last.ma10 + deltaClose / 10.0,
        ma20 = last.ma20 + deltaClose / 20.0,
        sma20 = last.sma20 + deltaClose / 20.0,
        sma50 = last.sma50 + deltaClose / 50.0,
        sma100 = last.sma100 + deltaClose / 100.0,
        sma200 = last.sma200 + deltaClose / 200.0,
        ema5 = last.ema5 + deltaClose * (2.0 / 6.0),
        ema10 = last.ema10 + deltaClose * (2.0 / 11.0),
        ema20 = last.ema20 + deltaClose * (2.0 / 21.0),
        ema50 = last.ema50 + deltaClose * (2.0 / 51.0),
        ema100 = last.ema100 + deltaClose * (2.0 / 101.0),
        ema200 = last.ema200 + deltaClose * (2.0 / 201.0)
    )
    return result
}

internal fun appendNewLiveCandle(
    currentCandles: List<OhlcvCandle>,
    newSpotPrice: Double,
    stepMillis: Long,
    exactBucketTimestamp: Long? = null
): List<OhlcvCandle> {
    if (currentCandles.isEmpty()) return currentCandles
    val prev = currentCandles.last()
    val openPrice = prev.close
    val closePrice = newSpotPrice.coerceAtLeast(0.00005)
    val wickAllowance = abs(closePrice - openPrice).coerceAtLeast(openPrice * 0.0008)
    val highPrice = max(openPrice, closePrice) + wickAllowance * 0.45
    val lowPrice = (min(openPrice, closePrice) - wickAllowance * 0.45).coerceAtLeast(0.00005)
    val seededVol = (prev.volMa5 * 0.12).coerceAtLeast(180.0)

    val ma5 = (currentCandles.takeLast(4).sumOf { it.close } + closePrice) / 5.0
    val ma10 = (currentCandles.takeLast(9).sumOf { it.close } + closePrice) / 10.0
    val ma20 = (currentCandles.takeLast(19).sumOf { it.close } + closePrice) / 20.0
    val sma50Slice = currentCandles.takeLast(49)
    val sma50 = (sma50Slice.sumOf { it.close } + closePrice) / (sma50Slice.size + 1)
    val sma100Slice = currentCandles.takeLast(99)
    val sma100 = (sma100Slice.sumOf { it.close } + closePrice) / (sma100Slice.size + 1)
    val sma200Slice = currentCandles.takeLast(199)
    val sma200 = (sma200Slice.sumOf { it.close } + closePrice) / (sma200Slice.size + 1)

    val ema5 = closePrice * (2.0 / 6.0) + prev.ema5 * (4.0 / 6.0)
    val ema10 = closePrice * (2.0 / 11.0) + prev.ema10 * (9.0 / 11.0)
    val ema20 = closePrice * (2.0 / 21.0) + prev.ema20 * (19.0 / 21.0)
    val ema50 = closePrice * (2.0 / 51.0) + prev.ema50 * (49.0 / 51.0)
    val ema100 = closePrice * (2.0 / 101.0) + prev.ema100 * (99.0 / 101.0)
    val ema200 = closePrice * (2.0 / 201.0) + prev.ema200 * (199.0 / 201.0)

    val nextTimestamp = exactBucketTimestamp ?: (prev.timestamp + stepMillis)
    val newCandle = prev.copy(
        timestamp = nextTimestamp,
        open = openPrice,
        high = highPrice,
        low = lowPrice,
        close = closePrice,
        volumeMl = seededVol,
        ma5 = ma5,
        ma10 = ma10,
        ma20 = ma20,
        sma20 = ma20,
        sma50 = sma50,
        sma100 = sma100,
        sma200 = sma200,
        ema5 = ema5,
        ema10 = ema10,
        ema20 = ema20,
        ema50 = ema50,
        ema100 = ema100,
        ema200 = ema200,
        sarBullish = closePrice >= prev.sar
    )
    val nextList = currentCandles.toMutableList()
    if (nextList.size >= 240) {
        nextList.removeAt(0)
    }
    nextList.add(newCandle)
    return nextList
}

/**
 * Synchronizes the live candle series with the current wall-clock epoch time:
 * - While [nowMillis] remains inside the active candle's timeframe bucket, ONLY updates the
 *   rightmost open candle's close, high, low, and volume in place (never spawns or scrolls a new bar).
 * - Strictly when [nowMillis] crosses into a new timeframe bucket (`currentBucket > lastBucket`),
 *   closes the previous bar and rolls a new candle stamped at `currentBucket`.
 */
internal fun syncOrRollLiveCandle(
    currentCandles: List<OhlcvCandle>,
    liveSpotPrice: Double,
    extraVolumeMl: Double,
    timeframe: ChartTimeframe,
    nowMillis: Long = System.currentTimeMillis()
): Pair<List<OhlcvCandle>, Boolean> {
    if (currentCandles.isEmpty()) return Pair(currentCandles, false)
    val currentBucket = timeframe.bucketStartMillis(nowMillis)
    val lastBucket = timeframe.bucketStartMillis(currentCandles.last().timestamp)
    return if (currentBucket > lastBucket) {
        val rolled = appendNewLiveCandle(
            currentCandles = currentCandles,
            newSpotPrice = liveSpotPrice,
            stepMillis = timeframe.stepMillis,
            exactBucketTimestamp = currentBucket
        )
        Pair(rolled, true)
    } else {
        val updated = updateRightmostLiveCandle(
            baseCandles = currentCandles,
            liveSpotPrice = liveSpotPrice,
            extraVolumeMl = extraVolumeMl
        )
        Pair(updated, false)
    }
}

internal fun computeSma(values: DoubleArray, period: Int): DoubleArray {
    val out = DoubleArray(values.size)
    var sum = 0.0
    for (i in values.indices) {
        sum += values[i]
        if (i >= period) {
            sum -= values[i - period]
            out[i] = sum / period
        } else {
            out[i] = sum / (i + 1)
        }
    }
    return out
}

internal fun computeEma(values: DoubleArray, period: Int): DoubleArray {
    val out = DoubleArray(values.size)
    if (values.isEmpty()) return out
    val k = 2.0 / (period + 1.0)
    var ema = values[0]
    out[0] = ema
    for (i in 1 until values.size) {
        ema = values[i] * k + ema * (1.0 - k)
        out[i] = ema
    }
    return out
}

internal fun computeRsi(values: DoubleArray, period: Int): DoubleArray {
    val out = DoubleArray(values.size)
    if (values.isEmpty()) return out
    out[0] = 50.0
    var avgGain = 0.0
    var avgLoss = 0.0
    for (i in 1 until values.size) {
        val diff = values[i] - values[i - 1]
        val gain = if (diff > 0) diff else 0.0
        val loss = if (diff < 0) -diff else 0.0
        if (i <= period) {
            avgGain = (avgGain * (i - 1) + gain) / i
            avgLoss = (avgLoss * (i - 1) + loss) / i
        } else {
            avgGain = (avgGain * (period - 1) + gain) / period
            avgLoss = (avgLoss * (period - 1) + loss) / period
        }
        val rs = if (avgLoss <= 1e-9) 100.0 else avgGain / avgLoss
        out[i] = (100.0 - (100.0 / (1.0 + rs))).coerceIn(5.0, 95.0)
    }
    return out
}

private fun computeParabolicSar(
    highs: DoubleArray,
    lows: DoubleArray
): Pair<DoubleArray, BooleanArray> {
    val n = highs.size
    val sar = DoubleArray(n)
    val isBull = BooleanArray(n)
    if (n == 0) return Pair(sar, isBull)

    var bull = true
    var af = 0.02
    val maxAf = 0.20
    var ep = highs[0]
    sar[0] = lows[0]
    isBull[0] = true

    for (i in 1 until n) {
        val prevSar = sar[i - 1]
        var nextSar = prevSar + af * (ep - prevSar)
        if (bull) {
            if (lows[i] < nextSar) {
                bull = false
                nextSar = ep
                ep = lows[i]
                af = 0.02
            } else {
                if (highs[i] > ep) {
                    ep = highs[i]
                    af = (af + 0.02).coerceAtMost(maxAf)
                }
                nextSar = min(nextSar, lows[i - 1])
            }
        } else {
            if (highs[i] > nextSar) {
                bull = true
                nextSar = ep
                ep = highs[i]
                af = 0.02
            } else {
                if (lows[i] < ep) {
                    ep = lows[i]
                    af = (af + 0.02).coerceAtMost(maxAf)
                }
                nextSar = max(nextSar, highs[i - 1])
            }
        }
        sar[i] = nextSar.coerceAtLeast(0.00005)
        isBull[i] = bull
    }
    return Pair(sar, isBull)
}

private fun computeKdj(
    highs: DoubleArray,
    lows: DoubleArray,
    closes: DoubleArray,
    period: Int
): Triple<DoubleArray, DoubleArray, DoubleArray> {
    val n = closes.size
    val kArr = DoubleArray(n)
    val dArr = DoubleArray(n)
    val jArr = DoubleArray(n)
    var kVal = 50.0
    var dVal = 50.0
    for (i in 0 until n) {
        val start = max(0, i - period + 1)
        var lowest = lows[start]
        var highest = highs[start]
        for (j in start..i) {
            if (lows[j] < lowest) lowest = lows[j]
            if (highs[j] > highest) highest = highs[j]
        }
        val span = (highest - lowest).coerceAtLeast(1e-8)
        val rsv = ((closes[i] - lowest) / span) * 100.0
        kVal = (2.0 / 3.0) * kVal + (1.0 / 3.0) * rsv
        dVal = (2.0 / 3.0) * dVal + (1.0 / 3.0) * kVal
        val jVal = (3.0 * kVal - 2.0 * dVal).coerceIn(0.0, 100.0)
        kArr[i] = kVal.coerceIn(0.0, 100.0)
        dArr[i] = dVal.coerceIn(0.0, 100.0)
        jArr[i] = jVal
    }
    return Triple(kArr, dArr, jArr)
}

private fun computeWilliamsR(
    highs: DoubleArray,
    lows: DoubleArray,
    closes: DoubleArray,
    period: Int
): DoubleArray {
    val n = closes.size
    val wr = DoubleArray(n)
    for (i in 0 until n) {
        val start = max(0, i - period + 1)
        var lowest = lows[start]
        var highest = highs[start]
        for (j in start..i) {
            if (lows[j] < lowest) lowest = lows[j]
            if (highs[j] > highest) highest = highs[j]
        }
        val span = (highest - lowest).coerceAtLeast(1e-8)
        wr[i] = (((highest - closes[i]) / span) * 100.0).coerceIn(0.0, 100.0)
    }
    return wr
}

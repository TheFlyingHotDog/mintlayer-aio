package com.example.data.local

import android.content.Context
import com.example.ui.components.ALL_KNOWN_STUDY_KEYS
import com.example.ui.components.CanvasChartSeriesStyle
import java.util.Locale

data class PersistedChartPreferences(
    val chartStyle: CanvasChartSeriesStyle,
    val activeIndicators: Set<String>,
    val timeframeLabel: String,
    val lastNonLineTimeframeLabel: String
)

object ChartPreferencesStorage {
    internal const val PREFS_NAME = "ml_spot_chart_preferences"
    private const val KEY_CHART_STYLE = "selected_chart_style"
    private const val KEY_HAS_SAVED_INDICATORS = "has_saved_indicators"
    private const val KEY_ACTIVE_INDICATORS_CSV = "active_indicators_csv"
    private const val KEY_TIMEFRAME_LABEL = "selected_timeframe_label"
    private const val KEY_LAST_NON_LINE_TIMEFRAME = "last_non_line_timeframe_label"

    val DEFAULT_INDICATORS: Set<String> = setOf("MA20", "MA50", "VOL", "MACD")
    const val DEFAULT_TIMEFRAME_LABEL: String = "15m"

    private val OSCILLATOR_KEYS = setOf("MACD", "RSI", "KDJ", "WR")

    fun canonicalizeIndicatorKey(rawKey: String): String {
        return when (val raw = rawKey.trim().uppercase(Locale.US)) {
            "SMA20" -> "MA20"
            "SMA50" -> "MA50"
            "SMA100" -> "MA100"
            "SMA200" -> "MA200"
            "BB" -> "BOLL"
            else -> raw
        }
    }

    fun sanitizeIndicatorSet(rawKeys: Iterable<String>): Set<String> {
        val result = LinkedHashSet<String>()
        var chosenOscillator: String? = null
        for (item in rawKeys) {
            val canonical = canonicalizeIndicatorKey(item)
            if (canonical.isEmpty() || canonical !in ALL_KNOWN_STUDY_KEYS) continue
            if (canonical in OSCILLATOR_KEYS) {
                chosenOscillator = canonical
            } else {
                result.add(canonical)
            }
        }
        if (chosenOscillator != null) {
            result.add(chosenOscillator)
        }
        return result
    }

    fun load(context: Context): PersistedChartPreferences {
        return try {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val rawStyle = prefs.getString(KEY_CHART_STYLE, null)
            val parsedStyle = rawStyle?.let { name ->
                CanvasChartSeriesStyle.entries.firstOrNull { it.name.equals(name, ignoreCase = true) }
            } ?: CanvasChartSeriesStyle.CANDLES

            val hasSavedIndicators = prefs.getBoolean(KEY_HAS_SAVED_INDICATORS, false)
            val parsedIndicators = if (!hasSavedIndicators) {
                DEFAULT_INDICATORS
            } else {
                val csv = prefs.getString(KEY_ACTIVE_INDICATORS_CSV, "") ?: ""
                if (csv.isBlank()) {
                    emptySet()
                } else {
                    sanitizeIndicatorSet(csv.split(','))
                }
            }

            val timeframe = prefs.getString(KEY_TIMEFRAME_LABEL, DEFAULT_TIMEFRAME_LABEL)
                ?.takeIf { it.isNotBlank() }
                ?: DEFAULT_TIMEFRAME_LABEL
            val lastNonLine = prefs.getString(KEY_LAST_NON_LINE_TIMEFRAME, DEFAULT_TIMEFRAME_LABEL)
                ?.takeIf { it.isNotBlank() && !it.equals("Line", ignoreCase = true) }
                ?: DEFAULT_TIMEFRAME_LABEL

            PersistedChartPreferences(
                chartStyle = parsedStyle,
                activeIndicators = parsedIndicators,
                timeframeLabel = timeframe,
                lastNonLineTimeframeLabel = lastNonLine
            )
        } catch (_: Exception) {
            PersistedChartPreferences(
                chartStyle = CanvasChartSeriesStyle.CANDLES,
                activeIndicators = DEFAULT_INDICATORS,
                timeframeLabel = DEFAULT_TIMEFRAME_LABEL,
                lastNonLineTimeframeLabel = DEFAULT_TIMEFRAME_LABEL
            )
        }
    }

    fun saveChartStyle(context: Context, style: CanvasChartSeriesStyle) {
        try {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_CHART_STYLE, style.name)
                .apply()
        } catch (_: Exception) {
        }
    }

    fun saveActiveIndicators(context: Context, indicators: Set<String>) {
        try {
            val sanitized = sanitizeIndicatorSet(indicators)
            val csv = sanitized.sorted().joinToString(",")
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_HAS_SAVED_INDICATORS, true)
                .putString(KEY_ACTIVE_INDICATORS_CSV, csv)
                .apply()
        } catch (_: Exception) {
        }
    }

    fun saveChartTimeframe(
        context: Context,
        timeframeLabel: String,
        lastNonLineTimeframeLabel: String
    ) {
        try {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_TIMEFRAME_LABEL, timeframeLabel)
                .putString(KEY_LAST_NON_LINE_TIMEFRAME, lastNonLineTimeframeLabel)
                .apply()
        } catch (_: Exception) {
        }
    }

    fun clear(context: Context) {
        try {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .clear()
                .apply()
        } catch (_: Exception) {
        }
    }
}

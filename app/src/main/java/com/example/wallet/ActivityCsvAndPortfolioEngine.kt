package com.example.wallet

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

enum class PortfolioDateRange(val shortLabel: String, val displayName: String) {
    LAST_7D("7D", "Last 7 Days"),
    LAST_30D("30D", "Last 30 Days"),
    LAST_90D("90D", "Last 90 Days"),
    YTD("YTD", "Year to Date"),
    ALL_TIME("All", "All Time")
}

enum class CsvExportScope(val label: String) {
    ALL("All Activity"),
    MINTLAYER_ONLY("Mintlayer (ML)"),
    BITCOIN_ONLY("Bitcoin (BTC)"),
    STAKING_ONLY("Staking"),
    TRADES_SWAPS_BRIDGE("Trades & Swaps")
}

data class WalletPortfolioSummary(
    val dateRange: PortfolioDateRange,
    val totalTxCount: Int,
    val mintlayerTxCount: Int,
    val bitcoinTxCount: Int,
    val stakingTxCount: Int,
    val tradeSwapBridgeCount: Int,
    val mlInflow: Double,
    val mlOutflow: Double,
    val mlNetFlow: Double,
    val mlTotalFees: Double,
    val btcInflow: Double,
    val btcOutflow: Double,
    val btcNetFlow: Double,
    val btcTotalFees: Double,
    val spendableMl: Double,
    val stakedMl: Double,
    val unbondingMl: Double,
    val dexLockedMl: Double,
    val totalMlControlled: Double,
    val estimatedMlUsd: Double,
    val totalBtcControlled: Double,
    val activeDelegationCount: Int,
    val tokenHoldingCount: Int
) {
    val spendableFraction: Float
        get() = if (totalMlControlled > 0.0) (spendableMl / totalMlControlled).toFloat().coerceIn(0f, 1f) else 0f
    val stakedFraction: Float
        get() = if (totalMlControlled > 0.0) (stakedMl / totalMlControlled).toFloat().coerceIn(0f, 1f) else 0f
    val unbondingFraction: Float
        get() = if (totalMlControlled > 0.0) (unbondingMl / totalMlControlled).toFloat().coerceIn(0f, 1f) else 0f
    val dexLockedFraction: Float
        get() = if (totalMlControlled > 0.0) (dexLockedMl / totalMlControlled).toFloat().coerceIn(0f, 1f) else 0f
}

/**
 * Pure portfolio analytics and RFC-4180 CSV export engine for unified Mintlayer (ML & tokens)
 * and Bitcoin (BTC) wallet activity.
 */
object ActivityCsvAndPortfolioEngine {

    const val CSV_HEADER =
        "Timestamp_UTC,Chain,Status,Action_Type,Asset,Net_Amount,Fee_Amount,Fee_Asset,Token_Deltas,Counterparty,Block_Height,Confirmations,Tx_ID,Staking_Reference,Order_ID,Account_Name,Note"

    fun computeRangeStartMs(dateRange: PortfolioDateRange, nowMs: Long = System.currentTimeMillis()): Long {
        val dayMs = 86_400_000L
        return when (dateRange) {
            PortfolioDateRange.LAST_7D -> nowMs - (7L * dayMs)
            PortfolioDateRange.LAST_30D -> nowMs - (30L * dayMs)
            PortfolioDateRange.LAST_90D -> nowMs - (90L * dayMs)
            PortfolioDateRange.YTD -> {
                val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
                    timeInMillis = nowMs
                    set(Calendar.MONTH, Calendar.JANUARY)
                    set(Calendar.DAY_OF_MONTH, 1)
                    set(Calendar.HOUR_OF_DAY, 0)
                    set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }
                cal.timeInMillis
            }
            PortfolioDateRange.ALL_TIME -> 0L
        }
    }

    fun filterRecords(
        records: List<TransactionDetailRecord>,
        dateRange: PortfolioDateRange,
        scope: CsvExportScope = CsvExportScope.ALL,
        nowMs: Long = System.currentTimeMillis()
    ): List<TransactionDetailRecord> {
        val minTs = computeRangeStartMs(dateRange, nowMs)
        return records.filter { tx ->
            val matchesDate = dateRange == PortfolioDateRange.ALL_TIME || tx.timestampMs >= minTs
            val matchesScope = when (scope) {
                CsvExportScope.ALL -> true
                CsvExportScope.MINTLAYER_ONLY -> !tx.isBitcoinTx
                CsvExportScope.BITCOIN_ONLY -> tx.isBitcoinTx
                CsvExportScope.STAKING_ONLY -> tx.actionType == WalletTxActionType.STAKED_DELEGATION ||
                    tx.actionType == WalletTxActionType.WITHDRAWN_DELEGATION
                CsvExportScope.TRADES_SWAPS_BRIDGE -> tx.actionType in setOf(
                    WalletTxActionType.DEX_ORDER_CREATE,
                    WalletTxActionType.DEX_ORDER_FILL,
                    WalletTxActionType.DEX_ORDER_CONCLUDE,
                    WalletTxActionType.HTLC_ATOMIC_SWAP,
                    WalletTxActionType.BTC_HTLC_SWAP,
                    WalletTxActionType.EVM_BRIDGE
                )
            }
            matchesDate && matchesScope
        }.sortedByDescending { it.timestampMs }
    }

    fun computePortfolioSummary(
        records: List<TransactionDetailRecord>,
        snapshot: NonCustodialWalletSnapshot?,
        btcSnapshot: BitcoinWalletSnapshot?,
        mlSpotUsd: Double,
        dateRange: PortfolioDateRange = PortfolioDateRange.ALL_TIME,
        nowMs: Long = System.currentTimeMillis()
    ): WalletPortfolioSummary {
        val scoped = filterRecords(records, dateRange, CsvExportScope.ALL, nowMs)

        var mlTxCount = 0
        var btcTxCount = 0
        var stakingCount = 0
        var tradeSwapCount = 0

        var mlIn = 0.0
        var mlOut = 0.0
        var mlFees = 0.0

        var btcIn = 0.0
        var btcOut = 0.0
        var btcFees = 0.0

        scoped.forEach { tx ->
            if (tx.actionType == WalletTxActionType.STAKED_DELEGATION ||
                tx.actionType == WalletTxActionType.WITHDRAWN_DELEGATION
            ) {
                stakingCount++
            }
            if (tx.actionType in setOf(
                    WalletTxActionType.DEX_ORDER_CREATE,
                    WalletTxActionType.DEX_ORDER_FILL,
                    WalletTxActionType.DEX_ORDER_CONCLUDE,
                    WalletTxActionType.HTLC_ATOMIC_SWAP,
                    WalletTxActionType.BTC_HTLC_SWAP,
                    WalletTxActionType.EVM_BRIDGE
                )
            ) {
                tradeSwapCount++
            }

            if (tx.isBitcoinTx) {
                btcTxCount++
                val delta = tx.netBtcDelta
                if (delta >= 0.0) btcIn += delta else btcOut += abs(delta)
                btcFees += tx.feeBtc.coerceAtLeast(0.0)
            } else {
                mlTxCount++
                val delta = tx.netMlDelta
                if (delta >= 0.0) mlIn += delta else mlOut += abs(delta)
                mlFees += tx.feeMl.coerceAtLeast(0.0)
            }
        }

        val spendableMl = snapshot?.spendableMl ?: 0.0
        val stakedMl = snapshot?.stakedMl ?: 0.0
        val unbondingMl = snapshot?.unbondingLockedMl ?: 0.0
        val dexLockedMl = snapshot?.dexLockedMl ?: 0.0
        val totalMl = snapshot?.totalControlledMl ?: (spendableMl + stakedMl + unbondingMl + dexLockedMl)
        val totalBtc = (btcSnapshot?.totalSats ?: 0L) / 100_000_000.0

        return WalletPortfolioSummary(
            dateRange = dateRange,
            totalTxCount = scoped.size,
            mintlayerTxCount = mlTxCount,
            bitcoinTxCount = btcTxCount,
            stakingTxCount = stakingCount,
            tradeSwapBridgeCount = tradeSwapCount,
            mlInflow = mlIn,
            mlOutflow = mlOut,
            mlNetFlow = mlIn - mlOut,
            mlTotalFees = mlFees,
            btcInflow = btcIn,
            btcOutflow = btcOut,
            btcNetFlow = btcIn - btcOut,
            btcTotalFees = btcFees,
            spendableMl = spendableMl,
            stakedMl = stakedMl,
            unbondingMl = unbondingMl,
            dexLockedMl = dexLockedMl,
            totalMlControlled = totalMl,
            estimatedMlUsd = totalMl * mlSpotUsd.coerceAtLeast(0.0),
            totalBtcControlled = totalBtc,
            activeDelegationCount = snapshot?.delegations?.size ?: 0,
            tokenHoldingCount = snapshot?.tokenHoldings?.size ?: 0
        )
    }

    fun buildActivityCsv(
        records: List<TransactionDetailRecord>,
        accountName: String,
        dateRange: PortfolioDateRange = PortfolioDateRange.ALL_TIME,
        scope: CsvExportScope = CsvExportScope.ALL,
        nowMs: Long = System.currentTimeMillis()
    ): String {
        val scoped = filterRecords(records, dateRange, scope, nowMs)
        val utcFmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val sb = StringBuilder()
        sb.appendLine(CSV_HEADER)
        scoped.forEach { tx ->
            val tsIso = if (tx.timestampMs > 0L) utcFmt.format(Date(tx.timestampMs)) else ""
            val chain = if (tx.isBitcoinTx) "Bitcoin" else "Mintlayer"
            val asset = if (tx.isBitcoinTx) "BTC" else "ML"
            val netAmt = if (tx.isBitcoinTx) {
                java.math.BigDecimal.valueOf(tx.btcNetSats)
                    .divide(java.math.BigDecimal("100000000"), 8, java.math.RoundingMode.HALF_UP)
                    .toPlainString()
            } else {
                java.math.BigDecimal(tx.netMlDeltaAtoms)
                    .divide(java.math.BigDecimal("100000000000"), 11, java.math.RoundingMode.HALF_UP)
                    .stripTrailingZeros()
                    .toPlainString()
                    .let { if (it == "-0") "0" else it }
            }
            val feeAmt = if (tx.isBitcoinTx) {
                java.math.BigDecimal.valueOf(tx.btcFeeSats)
                    .divide(java.math.BigDecimal("100000000"), 8, java.math.RoundingMode.HALF_UP)
                    .toPlainString()
            } else {
                java.math.BigDecimal(tx.feeAtoms)
                    .divide(java.math.BigDecimal("100000000000"), 11, java.math.RoundingMode.HALF_UP)
                    .stripTrailingZeros()
                    .toPlainString()
                    .let { if (it == "-0") "0" else it }
            }
            val tokenStr = tx.tokenDeltas.joinToString("; ") { it.formattedSigned() }
            val stakingRef = listOfNotNull(
                tx.stakingMeta?.delegationId?.takeIf { it.isNotBlank() },
                tx.stakingMeta?.poolId?.takeIf { it.isNotBlank() }
            ).joinToString(" / ")
            val orderId = tx.dexMeta?.orderId.orEmpty()
            val row = listOf(
                tsIso,
                chain,
                tx.status.badgeText,
                tx.actionType.label,
                asset,
                netAmt,
                feeAmt,
                asset,
                tokenStr,
                tx.counterpartyPrimary,
                tx.blockHeight?.toString().orEmpty(),
                tx.confirmations.toString(),
                tx.txId,
                stakingRef,
                orderId,
                accountName,
                tx.memoOrNote
            ).joinToString(",") { escapeCsvField(it) }
            sb.appendLine(row)
        }
        return sb.toString()
    }

    private val PLAIN_FINITE_SIGNED_NUMBER_REGEX = Regex("^[+-]\\d+(?:\\.\\d+)?$")

    fun escapeCsvField(raw: String): String {
        val leadingWhitespace = raw.takeWhile { it.isWhitespace() }
        val hasLeadingControlTrigger = leadingWhitespace.any { it == '\t' || it == '\r' || it == '\n' }
        val clean = raw.replace("\r\n", " ").replace("\n", " ").replace("\r", " ")
        val trimmed = clean.trimStart()
        val firstNonWs = trimmed.firstOrNull()
        val isDangerousFormulaPrefix = hasLeadingControlTrigger || when (firstNonWs) {
            '=', '@', '\t', '\r', '\n', '|' -> true
            '+', '-' -> !PLAIN_FINITE_SIGNED_NUMBER_REGEX.matches(clean)
            else -> false
        }
        val safeValue = if (isDangerousFormulaPrefix) "'$clean" else clean
        val needsQuotes = isDangerousFormulaPrefix ||
            safeValue.contains(',') ||
            safeValue.contains('"') ||
            safeValue.startsWith(' ') ||
            safeValue.endsWith(' ')
        return if (needsQuotes) {
            "\"${safeValue.replace("\"", "\"\"")}\""
        } else {
            safeValue
        }
    }

    fun writeCsvToCacheAndGetUri(
        context: Context,
        csvContent: String,
        accountName: String,
        dateRange: PortfolioDateRange
    ): Uri {
        val exportsDir = File(context.cacheDir, "exports").apply { mkdirs() }
        pruneStaleExportFiles(exportsDir)
        val safeName = accountName
            .lowercase(Locale.US)
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
            .ifBlank { "wallet" }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val fileName = "mintlayer_aio_${safeName}_${dateRange.shortLabel.lowercase(Locale.US)}_$stamp.csv"
        val outFile = File(exportsDir, fileName)
        outFile.writeText(csvContent, Charsets.UTF_8)
        return FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            outFile
        )
    }

    internal fun pruneStaleExportFiles(dir: File, maxAgeMs: Long = 15 * 60_000L, nowMs: Long = System.currentTimeMillis()) {
        runCatching {
            dir.listFiles()?.forEach { f ->
                if (f.isFile && (nowMs - f.lastModified()) > maxAgeMs) {
                    f.delete()
                }
            }
        }
    }
}

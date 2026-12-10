package com.example

import com.example.wallet.ActivityCsvAndPortfolioEngine
import com.example.wallet.CsvExportScope
import com.example.wallet.DecodedDexTxMeta
import com.example.wallet.DecodedStakingTxMeta
import com.example.wallet.PortfolioDateRange
import com.example.wallet.TransactionDetailRecord
import com.example.wallet.WalletTxActionType
import com.example.wallet.WalletTxConfirmationStatus
import com.example.wallet.WalletTxTokenDelta
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigInteger

class ActivityCsvAndPortfolioTest {

    private val nowMs = 1_760_000_000_000L // Fixed UTC timestamp
    private val dayMs = 86_400_000L

    private fun sampleRecords(): List<TransactionDetailRecord> = listOf(
        TransactionDetailRecord(
            txId = "ml_tx_recv_1",
            status = WalletTxConfirmationStatus.CONFIRMED,
            confirmations = 12,
            blockHeight = 750_100L,
            timestampMs = nowMs - (2L * dayMs),
            actionType = WalletTxActionType.RECEIVED,
            netMlDeltaAtoms = BigInteger("50000000000000"), // +500 ML
            feeAtoms = BigInteger("1000000000"), // 0.01 ML
            counterpartyPrimary = "mtc1qsender123",
            tokenDeltas = listOf(
                WalletTxTokenDelta("mmltk1usdc", "USDC", 6, BigInteger("25000000"))
            ),
            memoOrNote = "Received, \"quoted\" note"
        ),
        TransactionDetailRecord(
            txId = "ml_tx_stake_2",
            status = WalletTxConfirmationStatus.CONFIRMED,
            confirmations = 40,
            blockHeight = 749_000L,
            timestampMs = nowMs - (20L * dayMs),
            actionType = WalletTxActionType.STAKED_DELEGATION,
            netMlDeltaAtoms = BigInteger("-20000000000000"), // -200 ML
            feeAtoms = BigInteger("5000000000"), // 0.05 ML
            stakingMeta = DecodedStakingTxMeta(poolId = "mpool1alpha", delegationId = "mdelg1beta")
        ),
        TransactionDetailRecord(
            txId = "btc_tx_send_3",
            status = WalletTxConfirmationStatus.CONFIRMED,
            confirmations = 6,
            blockHeight = 890_000L,
            timestampMs = nowMs - (5L * dayMs),
            actionType = WalletTxActionType.BTC_SENT,
            netMlDeltaAtoms = BigInteger.ZERO,
            feeAtoms = BigInteger.ZERO,
            assetSymbol = "BTC",
            btcNetSats = -150_000L, // -0.0015 BTC
            btcFeeSats = 1_200L, // 0.000012 BTC
            counterpartyPrimary = "bc1qdest999"
        ),
        TransactionDetailRecord(
            txId = "ml_tx_dex_4",
            status = WalletTxConfirmationStatus.CONFIRMED,
            confirmations = 500,
            blockHeight = 700_000L,
            timestampMs = nowMs - (120L * dayMs),
            actionType = WalletTxActionType.DEX_ORDER_FILL,
            netMlDeltaAtoms = BigInteger("10000000000000"), // +100 ML
            feeAtoms = BigInteger("2000000000"), // 0.02 ML
            dexMeta = DecodedDexTxMeta(orderId = "mordr1xyz")
        )
    )

    @Test
    fun portfolioSummaryComputesAccurateFlowsFeesAndDateFiltering() {
        val allSummary = ActivityCsvAndPortfolioEngine.computePortfolioSummary(
            records = sampleRecords(),
            snapshot = null,
            btcSnapshot = null,
            mlSpotUsd = 0.04,
            dateRange = PortfolioDateRange.ALL_TIME,
            nowMs = nowMs
        )
        assertEquals(4, allSummary.totalTxCount)
        assertEquals(3, allSummary.mintlayerTxCount)
        assertEquals(1, allSummary.bitcoinTxCount)
        assertEquals(1, allSummary.stakingTxCount)
        assertEquals(1, allSummary.tradeSwapBridgeCount)
        assertEquals(600.0, allSummary.mlInflow, 0.0001)
        assertEquals(200.0, allSummary.mlOutflow, 0.0001)
        assertEquals(400.0, allSummary.mlNetFlow, 0.0001)
        assertEquals(0.08, allSummary.mlTotalFees, 0.0001)
        assertEquals(0.0015, allSummary.btcOutflow, 0.0000001)
        assertEquals(0.000012, allSummary.btcTotalFees, 0.0000001)

        val last7dSummary = ActivityCsvAndPortfolioEngine.computePortfolioSummary(
            records = sampleRecords(),
            snapshot = null,
            btcSnapshot = null,
            mlSpotUsd = 0.04,
            dateRange = PortfolioDateRange.LAST_7D,
            nowMs = nowMs
        )
        assertEquals(2, last7dSummary.totalTxCount) // ml_tx_recv_1 (2d) + btc_tx_send_3 (5d)
        assertEquals(500.0, last7dSummary.mlInflow, 0.0001)
        assertEquals(0.0, last7dSummary.mlOutflow, 0.0001)
    }

    @Test
    fun csvExportProducesValidRfc4180RowsAndRespectsScope() {
        val allCsv = ActivityCsvAndPortfolioEngine.buildActivityCsv(
            records = sampleRecords(),
            accountName = "Main, Account",
            dateRange = PortfolioDateRange.ALL_TIME,
            scope = CsvExportScope.ALL,
            nowMs = nowMs
        )
        val lines = allCsv.trim().lines()
        assertEquals(5, lines.size) // header + 4 rows
        assertEquals(ActivityCsvAndPortfolioEngine.CSV_HEADER, lines.first())
        assertTrue(allCsv.contains("\"Received, \"\"quoted\"\" note\""))
        assertTrue(allCsv.contains("\"Main, Account\""))
        assertTrue(allCsv.contains("+25 USDC"))
        assertTrue(allCsv.contains("mdelg1beta / mpool1alpha"))
        assertTrue(allCsv.contains("mordr1xyz"))
        assertTrue(allCsv.contains("-0.00150000"))

        val btcOnlyCsv = ActivityCsvAndPortfolioEngine.buildActivityCsv(
            records = sampleRecords(),
            accountName = "Main",
            dateRange = PortfolioDateRange.ALL_TIME,
            scope = CsvExportScope.BITCOIN_ONLY,
            nowMs = nowMs
        )
        assertEquals(2, btcOnlyCsv.trim().lines().size) // header + 1 BTC row
        assertTrue(btcOnlyCsv.contains("btc_tx_send_3"))
    }
}

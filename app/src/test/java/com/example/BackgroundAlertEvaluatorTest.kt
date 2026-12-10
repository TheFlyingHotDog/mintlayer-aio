package com.example

import com.example.data.local.BackgroundAlertCheckpoints
import com.example.data.local.OnChainAlertCategory
import com.example.data.local.OnChainAlertRule
import com.example.ui.notifications.MintlayerNotificationHelper
import com.example.worker.BgBitcoinTxSample
import com.example.worker.BgChainSnapshot
import com.example.worker.BgDelegationSnapshot
import com.example.worker.BgDexOrderSample
import com.example.worker.BgMintlayerTxSample
import com.example.worker.OnChainAlertEvaluator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackgroundAlertEvaluatorTest {

    @Test
    fun firstRunEstablishesBaselineWithoutBackfillSpam() {
        val rules = listOf(
            OnChainAlertRule(id = "r1", title = "Wallet TX", category = OnChainAlertCategory.WALLET_TX, enabled = true),
            OnChainAlertRule(id = "r2", title = "Staking", category = OnChainAlertCategory.STAKING_REWARDS, enabled = true),
            OnChainAlertRule(id = "r3", title = "Orders", category = OnChainAlertCategory.ORDER_SWAP_BRIDGE, enabled = true)
        )
        val initialSnapshot = BgChainSnapshot(
            currentTipHeight = 740_000L,
            mintlayerTxs = listOf(BgMintlayerTxSample("tx_old_1", "mtc1qexample1234567890", 500.0)),
            bitcoinTxs = listOf(BgBitcoinTxSample("btc_old_1", "bc1qexample1234567890", 0.05, true)),
            delegations = listOf(BgDelegationSnapshot("mdelg1abc", "mpool1xyz", 10_000.0)),
            dexOrders = listOf(BgDexOrderSample("mordr1old", "ML", "USDC", 1_000.0, 25.0))
        )

        val result = OnChainAlertEvaluator.evaluate(
            rules = rules,
            previous = BackgroundAlertCheckpoints(),
            snapshot = initialSnapshot,
            nowMs = 1_700_000_000_000L
        )

        assertTrue(result.baselineEstablished)
        assertTrue(result.triggeredAlerts.isEmpty())
        assertTrue(result.updatedCheckpoints.initializedBaseline)
        assertEquals(740_000L, result.updatedCheckpoints.lastTipHeight)
        assertTrue("tx_old_1" in result.updatedCheckpoints.seenMintlayerTxIds)
        assertTrue("btc_old_1" in result.updatedCheckpoints.seenBitcoinTxIds)
        assertTrue("mordr1old" in result.updatedCheckpoints.seenDexOrderIds)
        assertEquals(10_000.0, result.updatedCheckpoints.delegationBalancesById["mdelg1abc"] ?: 0.0, 0.001)
    }

    @Test
    fun subsequentRunTriggersWalletStakingAndOrderAlertsAndDeduplicates() {
        val rules = listOf(
            OnChainAlertRule(
                id = "r_ml",
                title = "ML Transfer",
                category = OnChainAlertCategory.WALLET_TX,
                targetIdentifier = "mtc1qtarget",
                minAmountMl = 100.0,
                enabled = true
            ),
            OnChainAlertRule(
                id = "r_btc",
                title = "BTC Activity",
                category = OnChainAlertCategory.WALLET_TX,
                targetIdentifier = "bc1qtarget",
                minAmountMl = 0.0,
                enabled = true
            ),
            OnChainAlertRule(
                id = "r_stake",
                title = "Staking Monitor",
                category = OnChainAlertCategory.STAKING_REWARDS,
                enabled = true
            ),
            OnChainAlertRule(
                id = "r_order",
                title = "DEX Order",
                category = OnChainAlertCategory.ORDER_SWAP_BRIDGE,
                minAmountMl = 500.0,
                enabled = true
            ),
            OnChainAlertRule(
                id = "r_disabled",
                title = "Disabled Rule",
                category = OnChainAlertCategory.NETWORK_EXPLORER,
                enabled = false
            )
        )

        val baseline = BackgroundAlertCheckpoints(
            initializedBaseline = true,
            lastTipHeight = 740_000L,
            seenMintlayerTxIds = setOf("tx_old"),
            seenBitcoinTxIds = setOf("btc_old"),
            seenDexOrderIds = setOf("mordr1old"),
            delegationBalancesById = mapOf("mdelg1abc" to 10_000.0)
        )

        val nextSnapshot = BgChainSnapshot(
            currentTipHeight = 747_200L,
            mempoolTxCount = 12,
            mintlayerTxs = listOf(
                BgMintlayerTxSample("tx_old", "mtc1qtarget123", 1_000.0), // already seen
                BgMintlayerTxSample("tx_small", "mtc1qtarget123", 10.0), // below 100 ML min
                BgMintlayerTxSample("tx_new_hit", "mtc1qtarget123", 250.0) // should fire
            ),
            bitcoinTxs = listOf(
                BgBitcoinTxSample("btc_new_hit", "bc1qtarget999", 0.025, true) // should fire
            ),
            delegations = listOf(
                BgDelegationSnapshot(
                    delegationId = "mdelg1abc",
                    poolId = "mpool1xyz",
                    balanceMl = 10_045.5, // +45.5 ML reward
                    isPoolDecommissioned = true, // newly decommissioned
                    unlockBlockHeight = 747_200L // reached 7,200-block unlock height
                )
            ),
            dexOrders = listOf(
                BgDexOrderSample("mordr1small", "ML", "USDC", 100.0, 2.0), // below 500 ML
                BgDexOrderSample("mordr1big", "ML", "USDC", 2_500.0, 50.0) // should fire
            )
        )

        val run1 = OnChainAlertEvaluator.evaluate(rules, baseline, nextSnapshot, nowMs = 1_700_000_500_000L)
        assertFalse(run1.baselineEstablished)
        assertEquals(6, run1.triggeredAlerts.size)
        assertTrue(run1.triggeredAlerts.any { it.id == "bg_ml_tx_new_hit" })
        assertTrue(run1.triggeredAlerts.any { it.id == "bg_btc_btc_new_hit" })
        assertTrue(run1.triggeredAlerts.any { it.id.startsWith("bg_stake_rwd_mdelg1abc") })
        assertTrue(run1.triggeredAlerts.any { it.id == "bg_stake_decomm_mdelg1abc" })
        assertTrue(run1.triggeredAlerts.any { it.id == "bg_stake_unlock_mdelg1abc_747200" })
        assertTrue(run1.triggeredAlerts.any { it.id == "bg_order_mordr1big" })
        assertTrue(run1.triggeredAlerts.none { it.ruleId == "r_disabled" })

        // Re-running with identical snapshot emits zero duplicate alerts
        val run2 = OnChainAlertEvaluator.evaluate(rules, run1.updatedCheckpoints, nextSnapshot, nowMs = 1_700_000_900_000L)
        assertTrue(run2.triggeredAlerts.isEmpty())
    }

    @Test
    fun backgroundChannelRoutingCoversAllSoundAndVibrateCombinations() {
        assertEquals(
            MintlayerNotificationHelper.CHANNEL_ID_BG_SOUND_VIBRATE,
            MintlayerNotificationHelper.resolveBackgroundChannelId(soundEnabled = true, vibrateEnabled = true)
        )
        assertEquals(
            MintlayerNotificationHelper.CHANNEL_ID_BG_SOUND_ONLY,
            MintlayerNotificationHelper.resolveBackgroundChannelId(soundEnabled = true, vibrateEnabled = false)
        )
        assertEquals(
            MintlayerNotificationHelper.CHANNEL_ID_BG_VIBRATE_ONLY,
            MintlayerNotificationHelper.resolveBackgroundChannelId(soundEnabled = false, vibrateEnabled = true)
        )
        assertEquals(
            MintlayerNotificationHelper.CHANNEL_ID_BG_SILENT,
            MintlayerNotificationHelper.resolveBackgroundChannelId(soundEnabled = false, vibrateEnabled = false)
        )
    }
}

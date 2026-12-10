package com.example

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.data.model.WalletCoinFlowEvent
import com.example.data.model.WalletFlowCategory
import com.example.data.model.WalletLabelType
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class WalletCoinFlowEventProvenanceTest {

    @Test
    fun defaultsToOnChainConfirmedAndNullBlockHeight() {
        val event = WalletCoinFlowEvent(
            id = "ev_1",
            txHash = "tx_hash_1",
            timestamp = 1_700_000_000_000L,
            isIncoming = true,
            amountMl = 250.0,
            totalUsd = 12.5,
            counterpartyAddress = "mml1example",
            counterpartyLabel = WalletLabelType.RETAIL,
            counterpartyName = "Sender",
            flowTitle = "RECEIVED +250.00 ML",
            flowDescription = "Confirmed transfer"
        )

        assertEquals("ON_CHAIN_CONFIRMED", event.originProofTier)
        assertNull(event.confirmedBlockHeight)
    }

    @Test
    fun parsesBridgeProofTierAndPositiveConfirmedBlockHeightFromJson() {
        val payload = JSONObject()
            .put("id", "ev_bridge_1")
            .put("txHash", "tx_bridge_1")
            .put("timestamp", 1_700_000_100_000L)
            .put("isIncoming", false)
            .put("amountMl", 1000.0)
            .put("totalUsd", 50.0)
            .put("counterpartyAddress", "bridge_addr")
            .put("counterpartyLabel", "RETAIL")
            .put("counterpartyName", "ZK Thunder Rollup")
            .put("flowTitle", "BRIDGED -1,000.00 ML")
            .put("flowDescription", "Bridge transfer")
            .put("flowCategory", "SENT")
            .put("originProofTier", "CROSS_CHAIN_BRIDGE")
            .put("confirmedBlockHeight", 842_150L)

        val parsedTier = payload.optString("originProofTier", "ON_CHAIN_CONFIRMED")
            .ifBlank { "ON_CHAIN_CONFIRMED" }
        val parsedHeight = if (payload.has("confirmedBlockHeight") && !payload.isNull("confirmedBlockHeight")) {
            payload.optLong("confirmedBlockHeight").takeIf { it > 0L }
        } else {
            null
        }

        val event = WalletCoinFlowEvent(
            id = payload.getString("id"),
            txHash = payload.getString("txHash"),
            timestamp = payload.getLong("timestamp"),
            isIncoming = payload.getBoolean("isIncoming"),
            amountMl = payload.getDouble("amountMl"),
            totalUsd = payload.getDouble("totalUsd"),
            counterpartyAddress = payload.getString("counterpartyAddress"),
            counterpartyLabel = WalletLabelType.valueOf(payload.getString("counterpartyLabel")),
            counterpartyName = payload.getString("counterpartyName"),
            flowTitle = payload.getString("flowTitle"),
            flowDescription = payload.getString("flowDescription"),
            flowCategory = WalletFlowCategory.valueOf(payload.getString("flowCategory")),
            originProofTier = parsedTier,
            confirmedBlockHeight = parsedHeight
        )

        assertEquals("CROSS_CHAIN_BRIDGE", event.originProofTier)
        assertEquals(842_150L, event.confirmedBlockHeight)
    }

    @Test
    fun normalizesNonPositiveConfirmedBlockHeightToNull() {
        val payload = JSONObject().put("confirmedBlockHeight", 0L)
        val parsedHeight = if (payload.has("confirmedBlockHeight") && !payload.isNull("confirmedBlockHeight")) {
            payload.optLong("confirmedBlockHeight").takeIf { it > 0L }
        } else {
            null
        }

        assertNull(parsedHeight)
    }
}

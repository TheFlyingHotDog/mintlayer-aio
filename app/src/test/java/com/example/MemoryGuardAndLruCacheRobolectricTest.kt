package com.example

import android.app.Application
import android.content.ComponentCallbacks2
import android.content.pm.ApplicationInfo
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.HdDerivedAddressInfo
import com.example.data.model.MintlayerNetwork
import com.example.data.model.NetworkType
import com.example.data.model.WalletCoinFlowEvent
import com.example.data.model.WalletFlowCategory
import com.example.data.model.WalletLabelType
import com.example.data.model.WalletSummary
import com.example.ui.viewmodel.MintlayerSurveillanceViewModel
import com.example.util.BoundedLruMap
import com.example.util.BoundedLruSet
import com.example.util.MemoryGuardRegistry
import com.example.util.SharedNetworkPool
import com.example.util.compactMintlayerTransactionJson
import com.example.util.formatUtcTimestampFast
import com.example.util.readBoundedUtf8
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MemoryGuardAndLruCacheRobolectricTest {

    @Test
    fun verifyLargeHeapFlagAndSharedNetworkPoolBounds() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val hasLargeHeap = (app.applicationInfo.flags and ApplicationInfo.FLAG_LARGE_HEAP) != 0
        assertTrue("Application manifest must enable android:largeHeap=\"true\" to prevent heap growth-limit SIGABRT", hasLargeHeap)

        assertEquals(48, SharedNetworkPool.baseHttpClient.dispatcher.maxRequests)
        assertEquals(12, SharedNetworkPool.baseHttpClient.dispatcher.maxRequestsPerHost)

        val oversizedPayload = "A".repeat(4096)
        val body = oversizedPayload.toResponseBody("text/plain".toMediaType())
        val truncated = body.readBoundedUtf8(maxBytes = 1024)
        assertNotNull(truncated)
        assertEquals(1024, truncated!!.length)
    }

    @Suppress("DEPRECATION")
    @Test
    fun verifyBoundedLruEvictionAndSilentMemoryGuardTrimming() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        MemoryGuardRegistry.installComponentCallbacks(app)

        val lruMap = BoundedLruMap<String, Int>(maxEntries = 6)
        val lruSet = BoundedLruSet<String>(maxEntries = 6)

        for (i in 1..10) {
            lruMap["k$i"] = i
            lruSet.add("s$i")
            // Touch k5 so it becomes MRU and survives eviction
            if (i == 6) {
                assertEquals(5, lruMap["k5"])
            }
        }

        assertEquals("BoundedLruMap must strictly enforce maxEntries", 6, lruMap.size)
        assertEquals("BoundedLruSet must strictly enforce maxEntries", 6, lruSet.size)
        assertNull("Oldest untouched keys must be evicted", lruMap["k1"])
        assertEquals("Recently accessed key k5 must remain resident", 5, lruMap["k5"])
        assertEquals(10, lruMap["k10"])
        assertFalse("s1" in lruSet)
        assertTrue("s10" in lruSet)

        // Trigger silent OS trim callback and verify cold entries are evicted without throwing
        val prevTrims = MemoryGuardRegistry.totalSilentTrims
        app.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)
        assertTrue("OS trim callback must increment silent trim counter", MemoryGuardRegistry.totalSilentTrims > prevTrims)
        assertTrue("Cache size must shrink after TRIM_MEMORY_RUNNING_CRITICAL", lruMap.size <= 2)
        assertTrue("Set size must shrink after TRIM_MEMORY_RUNNING_CRITICAL", lruSet.size <= 2)
    }

    @Test
    fun verifyCompactMintlayerTransactionJsonStripsBloatAndPreservesExactAccounting() {
        val heavySignatureHex = "ff".repeat(8192)
        val rawTxJson = JSONObject(
            """
            {
              "id": "tx_heavy_001",
              "version_byte": 1,
              "is_replaceable": false,
              "flags": 0,
              "confirmations": "42",
              "block_id": "block_hash_ignored_bloat_0000000000000000000000",
              "witnesses": ["$heavySignatureHex", "$heavySignatureHex"],
              "fee": { "atoms": "25000000000", "decimal": "0.25" },
              "timestamp": { "timestamp": 1732012800 },
              "inputs": [
                {
                  "input": { "input_type": "Utxo", "source_id": "prev_tx", "index": 0 },
                  "witness": "$heavySignatureHex",
                  "utxo": {
                    "type": "Transfer",
                    "destination": "mtc1qseedaddress0000000000000000000000000001",
                    "script_hex": "$heavySignatureHex",
                    "value": {
                      "type": "Coin",
                      "amount": { "atoms": "10000000000000", "decimal": "100" }
                    }
                  }
                }
              ],
              "outputs": [
                {
                  "type": "CreateDelegationId",
                  "pool_id": "mpool1qpool000000000000000000000000000001",
                  "destination": "mtc1qchangeaddress0000000000000000000000002",
                  "delegation_id": "mdelg1qdelegation000000000000000000000001",
                  "extra_metadata_blob": "$heavySignatureHex"
                },
                {
                  "type": "DelegateStaking",
                  "delegation_id": "mdelg1qdelegation000000000000000000000001",
                  "amount": { "atoms": "9975000000000", "decimal": "99.75" }
                }
              ]
            }
            """.trimIndent()
        )

        val compacted = compactMintlayerTransactionJson(rawTxJson)
        val rawLength = rawTxJson.toString().length
        val compactedLength = compacted.toString().length

        assertTrue(
            "Compacted tx JSON ($compactedLength chars) must be drastically smaller than raw JSON ($rawLength chars)",
            compactedLength < rawLength / 10
        )
        assertFalse(compacted.has("witnesses"))
        assertEquals("42", compacted.optString("confirmations"))
        assertEquals("0.25", compacted.getJSONObject("fee").getString("decimal"))
        assertEquals(1732012800L, compacted.getJSONObject("timestamp").getLong("timestamp"))

        val inUtxo = compacted.getJSONArray("inputs").getJSONObject(0).getJSONObject("utxo")
        assertFalse(inUtxo.has("script_hex"))
        assertEquals("mtc1qseedaddress0000000000000000000000000001", inUtxo.getString("destination"))
        assertEquals("100", inUtxo.getJSONObject("value").getJSONObject("amount").getString("decimal"))

        val out0 = compacted.getJSONArray("outputs").getJSONObject(0)
        assertFalse(out0.has("extra_metadata_blob"))
        assertEquals("CreateDelegationId", out0.getString("type"))
        assertEquals("mdelg1qdelegation000000000000000000000001", out0.getString("delegation_id"))

        val out1 = compacted.getJSONArray("outputs").getJSONObject(1)
        assertEquals("DelegateStaking", out1.getString("type"))
        assertEquals("99.75", out1.getJSONObject("amount").getString("decimal"))
    }

    @Test
    fun verifyZeroAllocationUtcTimestampFormatterMatchesReferenceFormats() {
        val utc = TimeZone.getTimeZone("UTC")
        val sdfHhMm = SimpleDateFormat("HH:mm", Locale.US).apply { timeZone = utc }
        val sdfMmDdHhMm = SimpleDateFormat("MM/dd HH:mm", Locale.US).apply { timeZone = utc }
        val sdfMmmDd = SimpleDateFormat("MMM dd", Locale.US).apply { timeZone = utc }

        val sampleTimestamps = listOf(
            0L,
            1709164800_000L, // 2024-02-29 00:00:00 UTC (leap day)
            1709251199_000L, // 2024-02-29 23:59:59 UTC
            1732039625_000L, // 2024-11-19 18:07:05 UTC
            1735689599_000L, // 2024-12-31 23:59:59 UTC
            1735689600_000L  // 2025-01-01 00:00:00 UTC
        )

        for (ts in sampleTimestamps) {
            val d = Date(ts)
            assertEquals(sdfHhMm.format(d), formatUtcTimestampFast(ts, 0))
            assertEquals(sdfMmDdHhMm.format(d), formatUtcTimestampFast(ts, 1))
            assertEquals(sdfMmmDd.format(d), formatUtcTimestampFast(ts, 2))
        }
    }

    @Test
    fun verifyClusterFlowCapAndDeduplicatedWithdrawalProjection() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = MintlayerSurveillanceViewModel(app, autoStartNetworkSync = false)
        try {
            val rootAddr = com.example.data.model.MintlayerBech32mCodec.encode(
                "mtc",
                ByteArray(21) { idx -> if (idx == 0) 0 else (idx + 7).toByte() }
            )
            val childAddresses = (1..20).map { idx ->
                HdDerivedAddressInfo(
                    address = String.format(Locale.US, "mtc1qchildclusteraddress%022d", idx),
                    roleLabel = "HD Change #$idx",
                    liquidBalanceMl = 100.0,
                    lockedBalanceMl = 0.0,
                    stakedBalanceMl = 0.0,
                    txCount = 2
                )
            }
            val oversizedFlows = (1..320).map { idx ->
                WalletCoinFlowEvent(
                    id = "flow_$idx",
                    txHash = String.format(Locale.US, "tx_hash_%04d", idx),
                    timestamp = 1_732_000_000_000L + idx * 1_000L,
                    isIncoming = false,
                    amountMl = 50.0,
                    totalUsd = 1.0,
                    counterpartyAddress = "mdelg1qtargetdelegation000000000000000001",
                    counterpartyLabel = WalletLabelType.RETAIL,
                    counterpartyName = "Delegation Stake",
                    flowTitle = "STAKED 50 ML",
                    flowDescription = "Staked",
                    flowCategory = WalletFlowCategory.STAKED,
                    derivedAddressUsed = rootAddr
                )
            }

            val incoming = WalletSummary(
                address = rootAddr,
                clusterRootAddress = rootAddr,
                estimatedBalance = 2_000.0,
                liquidBalanceMl = 2_000.0,
                totalControlledMl = 2_000.0,
                derivedAddressCount = childAddresses.size,
                derivedAddresses = childAddresses,
                liveFlows = oversizedFlows,
                singleAddressFlows = oversizedFlows,
                hasSingleAddressSnapshot = true,
                isAuthoritativeLiveScan = true,
                network = NetworkType.MAINNET
            )

            val merged = vm.mergeWalletSummariesMonotonically(incoming, incoming)
            assertEquals("Cluster liveFlows must be capped at 250 entries", 250, merged.liveFlows.size)
            assertEquals("Single-address flows must be capped at 160 entries", 160, merged.singleAddressFlows.size)
            assertEquals("Full balance accuracy across all 20 derived addresses must remain intact", 2_000.0, merged.totalControlledMl, 0.001)

            vm.storeAndPersistVerifiedSummary(rootAddr, merged)
            assertNotNull(vm.verifiedSummariesFlow.value[rootAddr.lowercase()])
            assertNotNull(vm.verifiedSummariesFlow.value[childAddresses.first().address.lowercase()])
        } finally {
            vm.closeForTest()
        }
    }

    @Test
    fun verifyZeroHardcodedWalletAddressInApkAndEmptyMyWalletStartup() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        app.getSharedPreferences("mintlayer_surveillance_notification_prefs", android.content.Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        app.getSharedPreferences(MintlayerSurveillanceViewModel.AUTO_DEFAULT_MIGRATION_PREFS, android.content.Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()

        assertEquals("APK source default reference address must be empty", "", MintlayerNetwork.DEFAULT_MAINNET_REFERENCE_ADDRESS)
        assertEquals("Default NotificationPreferences must start with empty primaryWalletAddress", "", com.example.data.model.NotificationPreferences().primaryWalletAddress)
        assertEquals(
            "Loaded preferences on fresh install must start with empty primaryWalletAddress",
            "",
            com.example.ui.notifications.MintlayerNotificationHelper.loadPreferences(app).primaryWalletAddress
        )

        val vm = MintlayerSurveillanceViewModel(app, autoStartNetworkSync = false)
        try {
            assertEquals("Fresh ViewModel must start with empty primaryWalletAddress", "", vm.notificationPreferences.value.primaryWalletAddress)
            assertEquals("Fresh ViewModel must start with empty focusedWalletAddress", "", vm.focusedWalletAddress.value)
            assertEquals("Fresh ViewModel must start with empty search query", "", vm.walletTrackerSearchQuery.value)

            // Pinning a local wallet works on-device, and unpinning clears it back to empty
            val localWallet = com.example.data.model.MintlayerBech32mCodec.encode(
                "mtc",
                ByteArray(21) { idx -> if (idx == 0) 0 else (idx + 29).toByte() }
            )
            vm.setPrimaryWalletAddress(localWallet)
            assertEquals(localWallet, vm.notificationPreferences.value.primaryWalletAddress)
            assertEquals(localWallet, vm.focusedWalletAddress.value)

            vm.clearPrimaryWalletAddress()
            assertEquals("", vm.notificationPreferences.value.primaryWalletAddress)
            assertEquals("", vm.focusedWalletAddress.value)
            assertEquals("", vm.walletTrackerSearchQuery.value)
        } finally {
            vm.closeForTest()
        }
    }
}

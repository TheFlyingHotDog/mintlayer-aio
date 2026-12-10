package com.example

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import com.example.data.model.ExchangeType
import com.example.data.remote.VenueDiscoveryEngine
import com.example.data.repository.MintlayerRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class IntelHubNetflowAccuracyRobolectricTest {

    @Test
    fun `venueDiscoveryEnforcesMintlayerDexOnlyAndHttpsDexScreenerQuery`() {
        assertEquals(ExchangeType.MINTLAYER_DEX, VenueDiscoveryEngine.mapIdentifierToExchangeType("mintlayer_dex", "Mintlayer Native DEX"))
        assertNull(VenueDiscoveryEngine.mapIdentifierToExchangeType("gate", "Gate.io"))
        assertNull(VenueDiscoveryEngine.mapIdentifierToExchangeType("kucoin", "KuCoin"))
        assertNull(VenueDiscoveryEngine.mapIdentifierToExchangeType("mexc", "MEXC"))

        val built = VenueDiscoveryEngine.buildDexScreenerSearchUrl("ML / USDT")
        assertTrue(built.isHttps)
        assertEquals("api.dexscreener.com", built.host)
        assertEquals("ML / USDT", built.queryParameter("q"))
    }

    @Test
    fun `posStakingDelegationParsesDelegateAndUnstakeTransactionsAndExcludesZeroMlCreateDelegation`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val testScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val repo = MintlayerRepository(
            trackedWalletDao = db.trackedWalletDao(),
            scope = testScope,
            autoStartSimulation = false
        )

        try {
            val nowMs = 1_763_490_000_000L
            val threeDaysAgoSec = (nowMs - 3L * 86_400_000L) / 1000L
            val fiveDaysAgoSec = (nowMs - 5L * 86_400_000L) / 1000L
            val fourDaysAgoSec = (nowMs - 4L * 86_400_000L) / 1000L

            // 1) DelegateStaking with Transfer change output at index 0 (92,912 ML staked to mdelg1)
            // 2) DelegationBalance input -> LockThenTransfer unstaking output (200,004 ML unstaked from mdelg1)
            // 3) CreateDelegationId 0 ML registration with full UTXO self-change (must be ignored)
            val mainnetTxBatchJson = """
                [
                  {
                    "id": "6985f5c300112233445566778899aabbccddeeff00112233445566778899aabb",
                    "timestamp": { "timestamp": $threeDaysAgoSec },
                    "fee": { "atoms": "20000000000", "decimal": "0.2" },
                    "inputs": [
                      {
                        "input": { "input_type": "Utxo" },
                        "utxo": {
                          "type": "Transfer",
                          "destination": "mtc1qsenderwallet00000000000000000000000001",
                          "value": { "type": "Coin", "amount": { "atoms": "10000000000000000", "decimal": "100000" } }
                        }
                      }
                    ],
                    "outputs": [
                      {
                        "type": "Transfer",
                        "destination": "mtc1qnewlyderivedchange00000000000000000002",
                        "value": { "type": "Coin", "amount": { "atoms": "708780000000000", "decimal": "7087.8" } }
                      },
                      {
                        "type": "DelegateStaking",
                        "delegation_id": "mdelg1qtargetdelegation0000000000000000000003",
                        "amount": { "atoms": "9291200000000000", "decimal": "92912" }
                      }
                    ]
                  },
                  {
                    "id": "92cd8eda00112233445566778899aabbccddeeff00112233445566778899ccdd",
                    "timestamp": { "timestamp": $fiveDaysAgoSec },
                    "fee": { "atoms": "20000000000", "decimal": "0.2" },
                    "inputs": [
                      {
                        "input": {
                          "input_type": "Account",
                          "account_type": "DelegationBalance",
                          "delegation_id": "mdelg1qunstakingdelegation000000000000000004",
                          "amount": { "atoms": "20000400000000000", "decimal": "200004" }
                        },
                        "utxo": null
                      }
                    ],
                    "outputs": [
                      {
                        "type": "LockThenTransfer",
                        "destination": "mtc1qownerreceivingunstake00000000000000005",
                        "lock": { "type": "ForBlockCount", "content": 7200 },
                        "value": { "type": "Coin", "amount": { "atoms": "20000380000000000", "decimal": "200003.8" } }
                      }
                    ]
                  },
                  {
                    "id": "aa11bb2200112233445566778899aabbccddeeff00112233445566778899eeff",
                    "timestamp": { "timestamp": $fourDaysAgoSec },
                    "fee": { "atoms": "20000000000", "decimal": "0.2" },
                    "inputs": [
                      {
                        "input": { "input_type": "Utxo" },
                        "utxo": {
                          "type": "Transfer",
                          "destination": "mtc1qsenderwallet00000000000000000000000001",
                          "value": { "type": "Coin", "amount": { "atoms": "9291240000000000", "decimal": "92912.4" } }
                        }
                      }
                    ],
                    "outputs": [
                      {
                        "type": "CreateDelegationId",
                        "pool_id": "mpool1qactivepool0000000000000000000000000006",
                        "destination": "mtc1qsenderwallet00000000000000000000000001"
                      },
                      {
                        "type": "Transfer",
                        "destination": "mtc1qchangeaftercreateid0000000000000000007",
                        "value": { "type": "Coin", "amount": { "atoms": "9291220000000000", "decimal": "92912.2" } }
                      }
                    ]
                  }
                ]
            """.trimIndent()

            val parsedFlows = repo.parseMainnetTransactionsToFlows(
                body = mainnetTxBatchJson,
                existingTxHashes = emptySet(),
                spotPriceUsd = 0.041
            )

            // Only the real DelegateStaking (92,912 ML) and DelegationBalance unstaking (200,004 ML) are emitted;
            // the 0 ML CreateDelegationId self-change registration is excluded!
            assertEquals(2, parsedFlows.size)

            val stakeFlow = parsedFlows.first { it.txHash.startsWith("6985f5c3") }
            assertEquals("mdelg1qtargetdelegation0000000000000000000003", stakeFlow.destinationAddress)
            assertEquals(92_912.0, stakeFlow.amount, 0.01)

            val unstakeFlow = parsedFlows.first { it.txHash.startsWith("92cd8eda") }
            assertEquals("mdelg1qunstakingdelegation000000000000000004", unstakeFlow.sourceAddress)
            assertEquals("mtc1qownerreceivingunstake00000000000000005", unstakeFlow.destinationAddress)
            assertEquals(200_003.8, unstakeFlow.amount, 0.01)
        } finally {
            repo.close()
            testScope.cancel()
            db.close()
        }
    }
}

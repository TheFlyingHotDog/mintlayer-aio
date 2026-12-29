package com.example

import android.app.Application
import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import com.example.data.local.TrackedWalletEntity
import com.example.data.model.HdDerivedAddressInfo
import com.example.data.model.MintlayerBech32mCodec
import com.example.data.model.MintlayerNetwork
import com.example.data.model.WalletScopeMode
import com.example.data.model.WalletSummary
import com.example.data.model.projectForDelegationFilter
import com.example.data.model.projectForScope
import com.example.data.repository.MintlayerRepository
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.viewmodel.MintlayerSurveillanceViewModel
import com.example.worker.OnChainBackgroundAlertWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.math.BigInteger
import java.util.concurrent.ConcurrentHashMap

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WalletBalanceAndDelegationAccuracyRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun testBech32m(hrp: String, seed: Int): String {
        val byteLen = if (hrp == "mtc") 21 else 32
        val payload = ByteArray(byteLen) { idx ->
            if (idx == 0 && hrp == "mtc") 0x00.toByte()
            else ((seed * 37 + idx * 13 + 7) and 0xFF).toByte()
        }
        return MintlayerBech32mCodec.encode(hrp, payload)
    }

    private fun buildMockApiClient(routes: Map<String, Pair<Int, String>>): OkHttpClient {
        val jsonMediaType = "application/json; charset=utf-8".toMediaType()
        return OkHttpClient.Builder()
            .addInterceptor(
                Interceptor { chain ->
                    val req = chain.request()
                    val path = req.url.encodedPath
                    val hit = routes[path]
                    val (code, bodyStr) = when {
                        hit != null -> hit
                        path.endsWith("/chain/tip") -> 200 to """{"block_height": 300000}"""
                        path.endsWith("/delegations") -> 200 to "[]"
                        path.endsWith("/spendable-utxos") -> 404 to "[]"
                        path.endsWith("/all-utxos") -> 404 to "[]"
                        path.contains("/address/") -> 404 to """{"error": "Address not found"}"""
                        else -> 404 to """{"error": "Not found"}"""
                    }
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(code)
                        .message(if (code in 200..299) "OK" else "Not Found")
                        .body(bodyStr.toResponseBody(jsonMediaType))
                        .build()
                }
            )
            .build()
    }

    @Test
    fun `strict HD cluster cross-checks exact spendable-utxos and all-utxos atoms, MLS-01 tokens, Single vs HD scope, and never absorbs 2-output payment recipients`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

        // Mojito HD wallet addresses:
        // 1. Primary receive seed address: 1,250.12345678901 ML = 125012345678901 atoms
        val seedAddr = testBech32m("mtc", 1)
        // 2. Co-spent sibling receive address: 349.87654321099 ML = 34987654321099 atoms
        val coSpentAddr = testBech32m("mtc", 2)
        // 3. Staking change address created in DelegateStaking tx_cospend_stake: 799.98734192000 ML = 79998734192000 atoms
        val stakingChangeAddr = testBech32m("mtc", 3)
        // 4. Staking Spend Destination address: 50.01265808000 ML = 5001265808000 atoms + 1,000.00 ML locked
        val spendDestAddr = testBech32m("mtc", 4)
        // External recipients in 2-output Transfer tx_pay_1 (neither may be speculatively guessed as change!)
        val externalRecipientA = testBech32m("mtc", 98)
        val externalRecipientB = testBech32m("mtc", 99)

        val activeDlgId = testBech32m("mdelg", 1)
        val poolId = testBech32m("mpool", 1)
        val tokenId = testBech32m("mmltk", 1)

        val routes = ConcurrentHashMap<String, Pair<Int, String>>()

        // Exact atom sums:
        // 125012345678901 + 34987654321099 + 79998734192000 + 5001265808000 = 245000000000000 atoms = 2,450.00000000000 ML
        routes["/api/v2/address/$seedAddr"] = 200 to """
            {
              "coin_balance": {"atoms": "125012345678901", "decimal": "1250.12345679"},
              "locked_coin_balance": {"atoms": "0", "decimal": "0"},
              "transaction_history": ["tx_cospend_stake", "tx_pay_1"]
            }
        """.trimIndent()
        routes["/api/v2/address/$seedAddr/spendable-utxos"] = 200 to """
            [
              {"utxo": {"type": "Transfer", "destination": "$seedAddr", "value": {"type": "Coin", "amount": {"atoms": "125012345678901", "decimal": "1250.12345679"}}}},
              {"utxo": {"type": "Transfer", "destination": "$seedAddr", "value": {"type": "TokenV1", "token_id": "$tokenId", "amount": {"atoms": "250000000", "decimal": "2500.0"}}}}
            ]
        """.trimIndent()
        routes["/api/v2/address/$seedAddr/all-utxos"] = routes["/api/v2/address/$seedAddr/spendable-utxos"]!!
        routes["/api/v2/token/$tokenId"] = 200 to """{"token_ticker": {"string": "MLRWA"}, "number_of_decimals": 5}"""

        routes["/api/v2/address/$coSpentAddr"] = 200 to """
            {
              "coin_balance": {"atoms": "34987654321099", "decimal": "349.87654321"},
              "locked_coin_balance": {"atoms": "0", "decimal": "0"},
              "transaction_history": ["tx_cospend_stake"]
            }
        """.trimIndent()

        routes["/api/v2/address/$stakingChangeAddr"] = 200 to """
            {
              "coin_balance": {"atoms": "79998734192000", "decimal": "799.98734192"},
              "locked_coin_balance": {"atoms": "0", "decimal": "0"},
              "transaction_history": ["tx_cospend_stake"]
            }
        """.trimIndent()

        routes["/api/v2/address/$spendDestAddr"] = 200 to """
            {
              "coin_balance": {"atoms": "5001265808000", "decimal": "50.01265808"},
              "locked_coin_balance": {"atoms": "100000000000000", "decimal": "1000"},
              "transaction_history": ["tx_cospend_stake"]
            }
        """.trimIndent()
        routes["/api/v2/address/$spendDestAddr/spendable-utxos"] = 200 to """
            [
              {"utxo": {"type": "Transfer", "destination": "$spendDestAddr", "value": {"type": "Coin", "amount": {"atoms": "5001265808000", "decimal": "50.01265808"}}}}
            ]
        """.trimIndent()
        routes["/api/v2/address/$spendDestAddr/all-utxos"] = 200 to """
            [
              {"utxo": {"type": "Transfer", "destination": "$spendDestAddr", "value": {"type": "Coin", "amount": {"atoms": "5001265808000", "decimal": "50.01265808"}}}},
              {"utxo": {"type": "LockThenTransfer", "destination": "$spendDestAddr", "value": {"type": "Coin", "amount": {"atoms": "100000000000000", "decimal": "1000"}}}}
            ]
        """.trimIndent()

        routes["/api/v2/address/$externalRecipientA"] = 200 to """
            {
              "coin_balance": {"atoms": "90000000000000000", "decimal": "900000"},
              "locked_coin_balance": {"atoms": "0", "decimal": "0"},
              "transaction_history": ["tx_pay_1"]
            }
        """.trimIndent()
        routes["/api/v2/address/$externalRecipientB"] = 200 to """
            {
              "coin_balance": {"atoms": "45000000000000000", "decimal": "450000"},
              "locked_coin_balance": {"atoms": "0", "decimal": "0"},
              "transaction_history": ["tx_pay_1"]
            }
        """.trimIndent()

        routes["/api/v2/address/$spendDestAddr/delegations"] = 200 to """
            [
              {
                "delegation_id": "$activeDlgId",
                "pool_id": "$poolId",
                "balance": {"atoms": "5142839104821000", "decimal": "51428.39104821"}
              }
            ]
        """.trimIndent()

        routes["/api/v2/delegation/$activeDlgId"] = 200 to """
            {
              "delegation_id": "$activeDlgId",
              "pool_id": "$poolId",
              "spend_destination": "$spendDestAddr",
              "balance": {"atoms": "5142839104821000", "decimal": "51428.39104821"}
            }
        """.trimIndent()

        routes["/api/v2/pool/$poolId"] = 200 to """
            {
              "pool_id": "$poolId",
              "pledge": {"atoms": "4000000000000000", "decimal": "40000"},
              "balance": {"atoms": "25000000000000000", "decimal": "250000"},
              "margin_ratio_per_thousand": "35",
              "cost_per_block": {"atoms": "600000000000", "decimal": "6"},
              "decommission_destination": "mtc1qexternalpooloperator0000000000000000088",
              "staker": "mtc1qexternalpoolstaker000000000000000000089"
            }
        """.trimIndent()

        // tx_cospend_stake: co-spends seedAddr + coSpentAddr, creates delegation activeDlgId, and sends staking change to stakingChangeAddr
        routes["/api/v2/transaction/tx_cospend_stake"] = 200 to """
            {
              "id": "tx_cospend_stake",
              "confirmations": "500",
              "timestamp": 1730001000,
              "fee": {"atoms": "2500000000", "decimal": "0.025"},
              "inputs": [
                {"utxo": {"destination": "$seedAddr", "value": {"amount": {"atoms": "3080000000000000", "decimal": "30800"}}}},
                {"utxo": {"destination": "$coSpentAddr", "value": {"amount": {"atoms": "2000000000000000", "decimal": "20000"}}}}
              ],
              "outputs": [
                {"type": "CreateDelegationId", "pool_id": "$poolId", "destination": "$spendDestAddr", "delegation_id": "$activeDlgId"},
                {"type": "DelegateStaking", "delegation_id": "$activeDlgId", "amount": {"atoms": "5000000000000000", "decimal": "50000"}},
                {"type": "Transfer", "destination": "$stakingChangeAddr", "value": {"amount": {"atoms": "79998734192000", "decimal": "799.98734192"}}}
              ]
            }
        """.trimIndent()

        // tx_pay_1: pure 2-output Transfer to externalRecipientA + externalRecipientB — neither output may be guessed as change!
        routes["/api/v2/transaction/tx_pay_1"] = 200 to """
            {
              "id": "tx_pay_1",
              "confirmations": "120",
              "timestamp": 1730005000,
              "fee": {"atoms": "1265808000", "decimal": "0.01265808"},
              "inputs": [
                {"utxo": {"destination": "$seedAddr", "value": {"amount": {"atoms": "100000000000000", "decimal": "1000"}}}}
              ],
              "outputs": [
                {"type": "Transfer", "destination": "$externalRecipientA", "value": {"amount": {"atoms": "20000000000000", "decimal": "200"}}},
                {"type": "Transfer", "destination": "$externalRecipientB", "value": {"amount": {"atoms": "79998734192000", "decimal": "799.98734192"}}}
              ]
            }
        """.trimIndent()

        val repo = MintlayerRepository(
            trackedWalletDao = db.trackedWalletDao(),
            scope = scope,
            autoStartSimulation = false,
            httpClientOverride = buildMockApiClient(routes)
        )

        try {
            val summary = repo.getWalletSummary(seedAddr)
            assertTrue("Live HTTP 200 scan must be marked authoritative", summary.isAuthoritativeLiveScan)
            assertTrue("UTXO cross-check flag must be true", summary.utxoCrossChecked)

            val memberAddrs = summary.derivedAddresses.map { it.address.lowercase() }.toSet()
            assertTrue("Must include seed address", seedAddr in memberAddrs)
            assertTrue("Must include co-spent sibling address", coSpentAddr in memberAddrs)
            assertTrue("Must include staking change leaf", stakingChangeAddr in memberAddrs)
            assertTrue("Must include staking spend destination", spendDestAddr in memberAddrs)
            assertFalse("Must NOT absorb external recipient A", externalRecipientA in memberAddrs)
            assertFalse("Must NOT absorb external recipient B from 2-output Transfer", externalRecipientB in memberAddrs)
            assertEquals("Must discover exactly 4 strict HD cluster addresses", 4, summary.derivedAddressCount)

            // Exact BigInteger atom sum = 2,450.00000000000 ML
            assertEquals(2450.0, summary.liquidBalanceMl, 1e-9)
            assertEquals(1000.0, summary.lockedBalanceMl, 1e-9)
            // Compounded staking reward balance from live API v2 (51,428.39104821 ML)
            assertEquals(51428.39104821, summary.stakedBalanceMl, 1e-8)
            assertEquals(1428.39104821, summary.netStakingRewardsMl, 1e-6)
            assertEquals(1, summary.delegationCount)
            assertEquals(2450.0 + 1000.0 + 51428.39104821, summary.totalControlledMl, 1e-7)

            // MLS-01 TokenV1 balance extracted from /spendable-utxos + /token/{id}
            assertEquals(1, summary.mls01Tokens.size)
            assertEquals("MLRWA", summary.mls01Tokens.single().symbol)
            assertEquals(2500.0, summary.mls01Tokens.single().spendableBalance, 0.001)

            // Single-Address Explorer scope projection matches strictly seedAddr's own UTXO balance (1,250.12345678901 ML)
            val singleProjected = summary.projectForScope(WalletScopeMode.SINGLE_ADDRESS)
            assertEquals(1250.12345678901, singleProjected.liquidBalanceMl, 1e-9)
            assertEquals(0.0, singleProjected.lockedBalanceMl, 1e-9)
            assertEquals(0.0, singleProjected.stakedBalanceMl, 1e-9)
            assertEquals(1, singleProjected.derivedAddressCount)
        } finally {
            repo.close()
            scope.cancel()
            db.close()
        }
    }

    @Test
    fun `incoming multi-input CEX withdrawal sweep does NOT absorb exchange hot wallet UTXOs`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

        // Seed address holds 179,358.74 ML (17935874000000000 atoms)
        val userSeed = testBech32m("mtc", 80)
        // Active staking change leaf from DelegateStaking tx holds 19.45869585454 ML (1945869585454 atoms)
        val stakingChange = testBech32m("mtc", 84)
        // Historical spent staking change leaf (0 ML)
        val spentChange = testBech32m("mtc", 81)
        val userDlgId = testBech32m("mdelg", 82)
        val poolId = testBech32m("mpool", 83)

        // Exchange hot wallet inputs swept in incoming 4-input -> 1-output CEX withdrawal tx f9b0ab66f4...
        val cexHot1 = testBech32m("mtc", 91)
        val cexHot2 = testBech32m("mtc", 92)
        val cexHot3 = testBech32m("mtc", 93)
        val cexHot4 = testBech32m("mtc", 94)

        val routes = ConcurrentHashMap<String, Pair<Int, String>>()

        routes["/api/v2/address/$userSeed"] = 200 to """
            {
              "coin_balance": {"atoms": "17935874000000000", "decimal": "179358.74"},
              "locked_coin_balance": {"atoms": "0", "decimal": "0"},
              "transaction_history": [
                "ac447f0acb3c64ed219af3415f5e8f5b33930414c8078cc610fb8c7510b4fde1",
                "f9b0ab66f46c5207af447de96a3ad09f91e3b45dc1a21938f64b056a6a707701",
                "tx_old_stake_spent_change"
              ]
            }
        """.trimIndent()

        routes["/api/v2/address/$stakingChange"] = 200 to """
            {
              "coin_balance": {"atoms": "1945869585454", "decimal": "19.45869585"},
              "locked_coin_balance": {"atoms": "0", "decimal": "0"},
              "transaction_history": ["ac447f0acb3c64ed219af3415f5e8f5b33930414c8078cc610fb8c7510b4fde1"]
            }
        """.trimIndent()

        routes["/api/v2/address/$spentChange"] = 200 to """
            {
              "coin_balance": {"atoms": "0", "decimal": "0"},
              "locked_coin_balance": {"atoms": "0", "decimal": "0"},
              "transaction_history": ["tx_old_stake_spent_change"]
            }
        """.trimIndent()

        routes["/api/v2/address/$userSeed/delegations"] = 200 to """
            [
              {
                "delegation_id": "$userDlgId",
                "pool_id": "$poolId",
                "balance": {"atoms": "513793930546339881", "decimal": "5137939.3054634"}
              }
            ]
        """.trimIndent()
        routes["/api/v2/delegation/$userDlgId"] = 200 to """
            {
              "delegation_id": "$userDlgId",
              "pool_id": "$poolId",
              "spend_destination": "$userSeed",
              "balance": {"atoms": "513793930546339881", "decimal": "5137939.3054634"}
            }
        """.trimIndent()
        routes["/api/v2/pool/$poolId"] = 200 to """
            {
              "pool_id": "$poolId",
              "pledge": {"atoms": "4000000000000000", "decimal": "40000"},
              "balance": {"atoms": "800000000000000000", "decimal": "8000000"}
            }
        """.trimIndent()

        // Exchange hot wallet UTXOs hold huge foreign balances (62,539.64 ML, 24,151.96 ML, 104,965.99 ML) that MUST NEVER be absorbed!
        routes["/api/v2/address/$cexHot1"] = 200 to """
            {
              "coin_balance": {"atoms": "6253964000000000", "decimal": "62539.64"},
              "locked_coin_balance": {"atoms": "0", "decimal": "0"},
              "transaction_history": ["f9b0ab66f46c5207af447de96a3ad09f91e3b45dc1a21938f64b056a6a707701"]
            }
        """.trimIndent()
        routes["/api/v2/address/$cexHot2"] = 200 to """
            {
              "coin_balance": {"atoms": "2415196000000000", "decimal": "24151.96"},
              "locked_coin_balance": {"atoms": "0", "decimal": "0"},
              "transaction_history": ["f9b0ab66f46c5207af447de96a3ad09f91e3b45dc1a21938f64b056a6a707701"]
            }
        """.trimIndent()
        routes["/api/v2/address/$cexHot3"] = 200 to """
            {
              "coin_balance": {"atoms": "10496599000000000", "decimal": "104965.99"},
              "locked_coin_balance": {"atoms": "0", "decimal": "0"},
              "transaction_history": ["f9b0ab66f46c5207af447de96a3ad09f91e3b45dc1a21938f64b056a6a707701"]
            }
        """.trimIndent()
        routes["/api/v2/address/$cexHot4"] = 200 to """
            {
              "coin_balance": {"atoms": "9278590000000000", "decimal": "92785.90"},
              "locked_coin_balance": {"atoms": "0", "decimal": "0"},
              "transaction_history": ["f9b0ab66f46c5207af447de96a3ad09f91e3b45dc1a21938f64b056a6a707701"]
            }
        """.trimIndent()

        // Tx 1: DelegateStaking creating unspent stakingChange (19.45869585454 ML)
        routes["/api/v2/transaction/ac447f0acb3c64ed219af3415f5e8f5b33930414c8078cc610fb8c7510b4fde1"] = 200 to """
            {
              "id": "ac447f0acb3c64ed219af3415f5e8f5b33930414c8078cc610fb8c7510b4fde1",
              "confirmations": "180",
              "timestamp": 1735000000,
              "fee": {"atoms": "29500000000", "decimal": "0.295"},
              "inputs": [
                {"utxo": {"destination": "$userSeed", "value": {"amount": {"atoms": "2271975369585454", "decimal": "22719.75369585"}}}}
              ],
              "outputs": [
                {"type": "DelegateStaking", "delegation_id": "$userDlgId", "amount": {"atoms": "2270000000000000", "decimal": "22700"}},
                {"type": "Transfer", "destination": "$stakingChange", "value": {"amount": {"atoms": "1945869585454", "decimal": "19.45869585"}}}
              ]
            }
        """.trimIndent()

        // Tx 2: Incoming 4-input -> 1-output CEX withdrawal sweep sending 75,872.13 ML to userSeed
        routes["/api/v2/transaction/f9b0ab66f46c5207af447de96a3ad09f91e3b45dc1a21938f64b056a6a707701"] = 200 to """
            {
              "id": "f9b0ab66f46c5207af447de96a3ad09f91e3b45dc1a21938f64b056a6a707701",
              "confirmations": "2400",
              "timestamp": 1731000000,
              "fee": {"atoms": "45000000000", "decimal": "0.45"},
              "inputs": [
                {"utxo": {"destination": "$cexHot1", "value": {"amount": {"atoms": "2000000000000000", "decimal": "20000"}}}},
                {"utxo": {"destination": "$cexHot2", "value": {"amount": {"atoms": "2000000000000000", "decimal": "20000"}}}},
                {"utxo": {"destination": "$cexHot3", "value": {"amount": {"atoms": "2000000000000000", "decimal": "20000"}}}},
                {"utxo": {"destination": "$cexHot4", "value": {"amount": {"atoms": "1587258000000000", "decimal": "15872.58"}}}}
              ],
              "outputs": [
                {"type": "Transfer", "destination": "$userSeed", "value": {"amount": {"atoms": "7587213000000000", "decimal": "75872.13"}}}
              ]
            }
        """.trimIndent()

        // Tx 3: Historical staking tx producing spentChange (now 0 ML)
        routes["/api/v2/transaction/tx_old_stake_spent_change"] = 200 to """
            {
              "id": "tx_old_stake_spent_change",
              "confirmations": "5000",
              "timestamp": 1728000000,
              "fee": {"atoms": "25000000000", "decimal": "0.25"},
              "inputs": [
                {"utxo": {"destination": "$userSeed", "value": {"amount": {"atoms": "5001000000000000", "decimal": "50010"}}}}
              ],
              "outputs": [
                {"type": "DelegateStaking", "delegation_id": "$userDlgId", "amount": {"atoms": "5000000000000000", "decimal": "50000"}},
                {"type": "Transfer", "destination": "$spentChange", "value": {"amount": {"atoms": "975000000000", "decimal": "9.75"}}}
              ]
            }
        """.trimIndent()

        val repo = MintlayerRepository(
            trackedWalletDao = db.trackedWalletDao(),
            scope = scope,
            autoStartSimulation = false,
            httpClientOverride = buildMockApiClient(routes)
        )

        try {
            val summary = repo.getWalletSummary(userSeed)
            val memberAddrs = summary.derivedAddresses.map { it.address.lowercase() }.toSet()

            // Must include userSeed + stakingChange + spentChange, and ZERO CEX hot wallet inputs!
            assertTrue(userSeed in memberAddrs)
            assertTrue(stakingChange in memberAddrs)
            assertTrue(spentChange in memberAddrs)
            assertFalse("Must NOT absorb CEX hot wallet input #1", cexHot1 in memberAddrs)
            assertFalse("Must NOT absorb CEX hot wallet input #2", cexHot2 in memberAddrs)
            assertFalse("Must NOT absorb CEX hot wallet input #3", cexHot3 in memberAddrs)
            assertFalse("Must NOT absorb CEX hot wallet input #4", cexHot4 in memberAddrs)

            // Exact Mojito liquid balance: 179,358.74 + 19.45869585454 = 179,378.19869585454 ML
            assertEquals(179378.19869585454, summary.liquidBalanceMl, 1e-7)
            assertEquals(5137939.305463399, summary.stakedBalanceMl, 1e-5)
            assertEquals(1, summary.delegationCount)
        } finally {
            repo.close()
            scope.cancel()
            db.close()
        }
    }

    @Test
    fun `quarantines DEX FillOrder counterparties and ProduceBlockFromStake pool operators preventing extra delegations and inflated balances`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

        val userWallet = testBech32m("mtc", 10)
        val dexMakerCounterparty = testBech32m("mtc", 20)
        val foreignMakerDlg = testBech32m("mdelg", 21)
        val poolOperatorDecomm = testBech32m("mtc", 30)
        val foreignPoolId = testBech32m("mpool", 31)
        val ownPoolId = testBech32m("mpool", 40)

        val routes = ConcurrentHashMap<String, Pair<Int, String>>()

        routes["/api/v2/address/$userWallet"] = 200 to """
            {
              "coin_balance": {"atoms": "500000000000000", "decimal": "5000"},
              "locked_coin_balance": {"atoms": "0", "decimal": "0"},
              "transaction_history": ["tx_dex_fill", "tx_block_reward", "tx_create_own_pool"]
            }
        """.trimIndent()
        routes["/api/v2/address/$userWallet/delegations"] = 200 to "[]"

        routes["/api/v2/address/$dexMakerCounterparty"] = 200 to """
            {
              "coin_balance": {"atoms": "75000000000000000", "decimal": "750000"},
              "locked_coin_balance": {"atoms": "0", "decimal": "0"},
              "transaction_history": ["tx_dex_fill"]
            }
        """.trimIndent()
        routes["/api/v2/address/$dexMakerCounterparty/delegations"] = 200 to """
            [
              {
                "delegation_id": "$foreignMakerDlg",
                "pool_id": "$foreignPoolId",
                "balance": {"atoms": "12000000000000000", "decimal": "120000"}
              }
            ]
        """.trimIndent()
        routes["/api/v2/delegation/$foreignMakerDlg"] = 200 to """
            {
              "delegation_id": "$foreignMakerDlg",
              "pool_id": "$foreignPoolId",
              "spend_destination": "$dexMakerCounterparty",
              "balance": {"atoms": "12000000000000000", "decimal": "120000"}
            }
        """.trimIndent()

        routes["/api/v2/transaction/tx_dex_fill"] = 200 to """
            {
              "id": "tx_dex_fill",
              "confirmations": "90",
              "timestamp": 1730010000,
              "fee": {"atoms": "1000000000", "decimal": "0.01"},
              "inputs": [
                {"utxo": {"destination": "$userWallet", "value": {"amount": {"atoms": "100000000000000", "decimal": "1000"}}}},
                {"utxo": {"destination": "$dexMakerCounterparty", "value": {"amount": {"atoms": "500000000000000", "decimal": "5000"}}}},
                {"input": {"input_type": "AccountCommand", "command": "FillOrder", "order_id": "mordr1qxyz00000000001"}}
              ],
              "outputs": [
                {"type": "Transfer", "destination": "$userWallet", "value": {"amount": {"atoms": "250000000000000", "decimal": "2500"}}},
                {"type": "DelegateStaking", "delegation_id": "$foreignMakerDlg", "amount": {"atoms": "12000000000000000", "decimal": "120000"}}
              ]
            }
        """.trimIndent()

        routes["/api/v2/transaction/tx_block_reward"] = 200 to """
            {
              "id": "tx_block_reward",
              "confirmations": "300",
              "timestamp": 1730020000,
              "inputs": [
                {"utxo": {"destination": "$poolOperatorDecomm", "value": {"amount": {"atoms": "4000000000000000", "decimal": "40000"}}}}
              ],
              "outputs": [
                {"type": "ProduceBlockFromStake", "pool_id": "$foreignPoolId", "destination": "$poolOperatorDecomm", "staker": "$poolOperatorDecomm"},
                {"type": "LockThenTransfer", "destination": "$userWallet", "value": {"amount": {"atoms": "5000000000000", "decimal": "50"}}}
              ]
            }
        """.trimIndent()

        routes["/api/v2/transaction/tx_create_own_pool"] = 200 to """
            {
              "id": "tx_create_own_pool",
              "confirmations": "800",
              "timestamp": 1730000500,
              "inputs": [
                {"utxo": {"destination": "$userWallet", "value": {"amount": {"atoms": "4000000000000000", "decimal": "40000"}}}}
              ],
              "outputs": [
                {"type": "CreateStakePool", "pool_id": "$ownPoolId", "decommission_destination": "$userWallet", "staker": "$userWallet"}
              ]
            }
        """.trimIndent()
        routes["/api/v2/pool/$ownPoolId"] = 200 to """
            {
              "pool_id": "$ownPoolId",
              "pledge": {"atoms": "4000000000000000", "decimal": "40000"},
              "balance": {"atoms": "4000000000000000", "decimal": "40000"},
              "decommission_destination": "$userWallet",
              "staker": "$userWallet"
            }
        """.trimIndent()

        val repo = MintlayerRepository(
            trackedWalletDao = db.trackedWalletDao(),
            scope = scope,
            autoStartSimulation = false,
            httpClientOverride = buildMockApiClient(routes)
        )

        try {
            val summary = repo.getWalletSummary(userWallet)
            assertEquals("Liquid spendable ML must be strictly userWallet's 5,000 ML", 5000.0, summary.liquidBalanceMl, 0.001)
            assertEquals("Delegated balance must be 0.0 ML (no foreign delegation & no mpool1 operator pledge mixed in)", 0.0, summary.stakedBalanceMl, 0.001)
            assertEquals("Active delegation count must be 0", 0, summary.delegationCount)
            assertTrue("Must NOT contain foreign maker delegation or synthetic mpool1 delegation", summary.delegations.isEmpty())
            assertEquals("Must NOT absorb DEX counterparty or foreign pool operator addresses", listOf(userWallet), summary.derivedAddresses.map { it.address })
        } finally {
            repo.close()
            scope.cancel()
            db.close()
        }
    }

    @Test
    fun `trusts live API v2 0 ML balance on emptied delegations without resurrecting historical stake and hides 0 ML by default`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        app.getSharedPreferences(MintlayerSurveillanceViewModel.DELEGATION_FILTER_PREFS, Context.MODE_PRIVATE)
            .edit().clear().commit()

        val db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

        val walletAddr = testBech32m("mtc", 50)
        val activeDlg = testBech32m("mdelg", 51)
        val emptiedDlg = testBech32m("mdelg", 52)
        val poolId = testBech32m("mpool", 53)

        val routes = ConcurrentHashMap<String, Pair<Int, String>>()

        routes["/api/v2/address/$walletAddr"] = 200 to """
            {
              "coin_balance": {"atoms": "1000000000000000", "decimal": "10000"},
              "locked_coin_balance": {"atoms": "0", "decimal": "0"},
              "transaction_history": ["tx_stake_old_and_new"]
            }
        """.trimIndent()

        routes["/api/v2/address/$walletAddr/delegations"] = 200 to """
            [
              {
                "delegation_id": "$activeDlg",
                "pool_id": "$poolId",
                "balance": {"atoms": "2500000000000000", "decimal": "25000"}
              },
              {
                "delegation_id": "$emptiedDlg",
                "pool_id": "$poolId",
                "balance": {"atoms": "0", "decimal": "0"}
              }
            ]
        """.trimIndent()
        routes["/api/v2/delegation/$activeDlg"] = 200 to """
            {
              "delegation_id": "$activeDlg",
              "pool_id": "$poolId",
              "spend_destination": "$walletAddr",
              "balance": {"atoms": "2500000000000000", "decimal": "25000"}
            }
        """.trimIndent()
        routes["/api/v2/delegation/$emptiedDlg"] = 200 to """
            {
              "delegation_id": "$emptiedDlg",
              "pool_id": "$poolId",
              "spend_destination": "$walletAddr",
              "balance": {"atoms": "0", "decimal": "0"}
            }
        """.trimIndent()
        routes["/api/v2/pool/$poolId"] = 200 to """
            {
              "pool_id": "$poolId",
              "pledge": {"atoms": "4000000000000000", "decimal": "40000"},
              "balance": {"atoms": "18000000000000000", "decimal": "180000"},
              "margin_ratio_per_thousand": "20",
              "cost_per_block": {"atoms": "0", "decimal": "0"}
            }
        """.trimIndent()

        routes["/api/v2/transaction/tx_stake_old_and_new"] = 200 to """
            {
              "id": "tx_stake_old_and_new",
              "confirmations": "1200",
              "timestamp": 1729000000,
              "inputs": [
                {"utxo": {"destination": "$walletAddr", "value": {"amount": {"atoms": "8500000000000000", "decimal": "85000"}}}}
              ],
              "outputs": [
                {"type": "DelegateStaking", "delegation_id": "$emptiedDlg", "amount": {"atoms": "6000000000000000", "decimal": "60000"}},
                {"type": "DelegateStaking", "delegation_id": "$activeDlg", "amount": {"atoms": "2500000000000000", "decimal": "25000"}}
              ]
            }
        """.trimIndent()

        val repo = MintlayerRepository(
            trackedWalletDao = db.trackedWalletDao(),
            scope = scope,
            autoStartSimulation = false,
            httpClientOverride = buildMockApiClient(routes)
        )

        try {
            val summary = repo.getWalletSummary(walletAddr)
            assertEquals("Must NOT resurrect 60,000 ML from emptied delegation", 25000.0, summary.stakedBalanceMl, 0.001)
            assertEquals("Active delegation count must be 1", 1, summary.delegationCount)

            val emptiedEntry = summary.delegations.first { it.delegationId == emptiedDlg }
            assertEquals(0.0, emptiedEntry.stakedAmountMl, 0.001)
            assertTrue(emptiedEntry.isHistoricalUnstaked)

            val vm = MintlayerSurveillanceViewModel(app, autoStartNetworkSync = false)
            try {
                val projected = summary.projectForDelegationFilter(vm.delegationFilterConfig.value)
                assertEquals("Only the 1 active non-zero delegation should be visible by default", listOf(activeDlg), projected.visibleDelegations.map { it.delegationId })
            } finally {
                vm.closeForTest()
            }
        } finally {
            repo.close()
            scope.cancel()
            db.close()
        }
    }

    @Test
    fun `auto purges legacy pre-v6 contaminated snapshots on startup and updates balances downward on SYNC`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()

        // 1. Seed a pre-v6 (schema_version = 5) legacy snapshot in VERIFIED_WALLET_SNAPSHOTS_PREFS
        val contaminatedAddr = "mtc1qlegacycontaminatedsnapshot00000000000090"
        val prefs = app.getSharedPreferences(MintlayerSurveillanceViewModel.VERIFIED_WALLET_SNAPSHOTS_PREFS, Context.MODE_PRIVATE)
        val fakeV5Json = JSONObject().apply {
            put("address", contaminatedAddr)
            put("liquidBalanceMl", 512000.0)
            put("stakedBalanceMl", 5137939.31)
            put("totalControlledMl", 5649939.31)
            put("delegations", JSONArray())
        }
        prefs.edit()
            .clear()
            .putInt("snapshot_schema_version", 5)
            .putString("snap_${contaminatedAddr.lowercase()}", fakeV5Json.toString())
            .commit()

        val vm = MintlayerSurveillanceViewModel(app, autoStartNetworkSync = false)
        try {
            assertEquals(8, MintlayerSurveillanceViewModel.CURRENT_SNAPSHOT_SCHEMA_VERSION)
            assertFalse(
                "Startup migration must wipe pre-v8 legacy wallet snapshots",
                vm.verifiedSummariesFlow.value.containsKey(contaminatedAddr.lowercase())
            )
            assertEquals(
                MintlayerSurveillanceViewModel.CURRENT_SNAPSHOT_SCHEMA_VERSION,
                prefs.getInt("snapshot_schema_version", 0)
            )
        } finally {
            vm.closeForTest()
        }

        // 2. Verify live SYNC (forceRefreshWalletSummary + mergeWalletSummariesMonotonically) updates balances DOWNWARD
        val db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

        val liveAddr = testBech32m("mtc", 70)
        val dlgId = testBech32m("mdelg", 71)
        val poolId = testBech32m("mpool", 72)
        val routes = ConcurrentHashMap<String, Pair<Int, String>>()

        routes["/api/v2/address/$liveAddr"] = 200 to """
            {
              "coin_balance": {"atoms": "800000000000000", "decimal": "8000"},
              "locked_coin_balance": {"atoms": "0", "decimal": "0"},
              "transaction_history": []
            }
        """.trimIndent()
        routes["/api/v2/address/$liveAddr/delegations"] = 200 to """
            [
              {"delegation_id": "$dlgId", "pool_id": "$poolId", "balance": {"atoms": "3000000000000000", "decimal": "30000"}}
            ]
        """.trimIndent()
        routes["/api/v2/delegation/$dlgId"] = 200 to """
            {
              "delegation_id": "$dlgId",
              "pool_id": "$poolId",
              "spend_destination": "$liveAddr",
              "balance": {"atoms": "3000000000000000", "decimal": "30000"}
            }
        """.trimIndent()
        routes["/api/v2/pool/$poolId"] = 200 to """
            {"pool_id": "$poolId", "pledge": {"atoms": "4000000000000000"}, "balance": {"atoms": "9000000000000000"}}
        """.trimIndent()

        val repo = MintlayerRepository(
            trackedWalletDao = db.trackedWalletDao(),
            scope = scope,
            autoStartSimulation = false,
            httpClientOverride = buildMockApiClient(routes)
        )

        try {
            val initialSummary = repo.getWalletSummary(liveAddr)
            assertEquals(8000.0, initialSummary.liquidBalanceMl, 0.001)
            assertEquals(30000.0, initialSummary.stakedBalanceMl, 0.001)

            routes["/api/v2/address/$liveAddr"] = 200 to """
                {
                  "coin_balance": {"atoms": "150000000000000", "decimal": "1500"},
                  "locked_coin_balance": {"atoms": "0", "decimal": "0"},
                  "transaction_history": []
                }
            """.trimIndent()
            routes["/api/v2/address/$liveAddr/delegations"] = 200 to """
                [
                  {"delegation_id": "$dlgId", "pool_id": "$poolId", "balance": {"atoms": "1000000000000000", "decimal": "10000"}}
                ]
            """.trimIndent()
            routes["/api/v2/delegation/$dlgId"] = 200 to """
                {
                  "delegation_id": "$dlgId",
                  "pool_id": "$poolId",
                  "spend_destination": "$liveAddr",
                  "balance": {"atoms": "1000000000000000", "decimal": "10000"}
                }
            """.trimIndent()

            val refreshedSummary = repo.forceRefreshWalletSummary(liveAddr)
            val vmMerged = vm.mergeWalletSummariesMonotonically(initialSummary, refreshedSummary)
            assertEquals("Liquid spendable balance must decrease immediately to 1,500 ML", 1500.0, vmMerged.liquidBalanceMl, 0.001)
            assertEquals("Delegated balance must decrease immediately to 10,000 ML", 10000.0, vmMerged.stakedBalanceMl, 0.001)
            assertEquals("Total controlled ML must decrease immediately to 11,500 ML", 11500.0, vmMerged.totalControlledMl, 0.001)

            assertEquals(
                BigInteger("125012345678901"),
                MintlayerNetwork.atomsToBigInteger("125012345678901")
            )
            assertEquals(
                1250.12345678901,
                MintlayerNetwork.atomsToDecimalMl("125012345678901")!!,
                1e-11
            )
        } finally {
            repo.close()
            scope.cancel()
            db.close()
        }
    }

    @Test
    fun `PoolOps hot wallet CreateStakePool, self-delegation, and direct mpool1 lookup never absorb or overwrite isolated Cold Decommission wallet balance`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        app.getSharedPreferences(MintlayerSurveillanceViewModel.VERIFIED_WALLET_SNAPSHOTS_PREFS, Context.MODE_PRIVATE)
            .edit().clear().commit()

        val db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

        val hotWallet = testBech32m("mtc", 101)
        val hotChangeWallet = testBech32m("mtc", 102)
        val coldDecommWallet = testBech32m("mtc", 103)
        val poolId = testBech32m("mpool", 104)
        val selfDlgId = testBech32m("mdelg", 105)

        val dao = db.trackedWalletDao()
        dao.insertWallet(
            TrackedWalletEntity(
                address = hotWallet,
                nickname = "PoolOps Hot Wallet",
                category = "Staking Pool",
                notes = "PC hot staking wallet",
                cachedBalance = 0.0
            )
        )
        dao.insertWallet(
            TrackedWalletEntity(
                address = coldDecommWallet,
                nickname = "PoolOps Cold Decommission Dest",
                category = "Staking Pool",
                notes = "Cold storage destination for decommissioned pool pledges",
                cachedBalance = 0.0
            )
        )
        dao.insertWallet(
            TrackedWalletEntity(
                address = poolId,
                nickname = "PoolOps Mainnet Pool",
                category = "Staking Pool",
                notes = "Operated stake pool",
                cachedBalance = 0.0
            )
        )
        dao.insertWallet(
            TrackedWalletEntity(
                address = selfDlgId,
                nickname = "PoolOps Self-Delegation",
                category = "Staking Pool",
                notes = "Self-delegation slot",
                cachedBalance = 0.0
            )
        )

        val routes = ConcurrentHashMap<String, Pair<Int, String>>()

        // Hot wallet just received 12,345 ML transfer + holds 55 ML staking change on hotChangeWallet
        routes["/api/v2/address/$hotWallet"] = 200 to """
            {
              "coin_balance": {"atoms": "1234500000000000", "decimal": "12345"},
              "locked_coin_balance": {"atoms": "0", "decimal": "0"},
              "transaction_history": ["tx_create_poolops_pool", "tx_hot_deposit"]
            }
        """.trimIndent()
        routes["/api/v2/address/$hotWallet/delegations"] = 200 to """
            [
              {
                "delegation_id": "$selfDlgId",
                "pool_id": "$poolId",
                "balance": {"atoms": "500000000000000", "decimal": "5000"}
              }
            ]
        """.trimIndent()

        routes["/api/v2/address/$hotChangeWallet"] = 200 to """
            {
              "coin_balance": {"atoms": "5500000000000", "decimal": "55"},
              "locked_coin_balance": {"atoms": "0", "decimal": "0"},
              "transaction_history": ["tx_create_poolops_pool"]
            }
        """.trimIndent()

        // Isolated Cold Decommission Vault has 0 ML spendable and 0 ML locked; tx_create_poolops_pool references it as decommission_key
        routes["/api/v2/address/$coldDecommWallet"] = 200 to """
            {
              "coin_balance": {"atoms": "0", "decimal": "0"},
              "locked_coin_balance": {"atoms": "0", "decimal": "0"},
              "transaction_history": ["tx_create_poolops_pool"]
            }
        """.trimIndent()
        routes["/api/v2/address/$coldDecommWallet/delegations"] = 200 to "[]"

        routes["/api/v2/delegation/$selfDlgId"] = 200 to """
            {
              "delegation_id": "$selfDlgId",
              "pool_id": "$poolId",
              "spend_destination": "$hotWallet",
              "balance": {"atoms": "500000000000000", "decimal": "5000"}
            }
        """.trimIndent()

        routes["/api/v2/pool/$poolId"] = 200 to """
            {
              "pool_id": "$poolId",
              "pledge": {"atoms": "4000000000000000", "decimal": "40000"},
              "staker_balance": {"atoms": "4000000000000000", "decimal": "40000"},
              "delegations_balance": {"atoms": "500000000000000", "decimal": "5000"},
              "balance": {"atoms": "4500000000000000", "decimal": "45000"},
              "margin_ratio_per_thousand": "50",
              "cost_per_block": {"atoms": "0", "decimal": "0"},
              "decommission_destination": "$coldDecommWallet",
              "staker": "$hotWallet"
            }
        """.trimIndent()

        routes["/api/v2/transaction/tx_create_poolops_pool"] = 200 to """
            {
              "id": "tx_create_poolops_pool",
              "confirmations": "1000",
              "timestamp": 1735000000,
              "fee": {"atoms": "10000000000", "decimal": "0.1"},
              "inputs": [
                {"utxo": {"destination": "$hotWallet", "value": {"amount": {"atoms": "4005510000000000", "decimal": "40055.1"}}}}
              ],
              "outputs": [
                {
                  "type": "CreateStakePool",
                  "pool_id": "$poolId",
                  "data": {
                    "decommission_key": "$coldDecommWallet",
                    "staker": "$hotWallet",
                    "pledge": {"atoms": "4000000000000000", "decimal": "40000"}
                  }
                },
                {
                  "type": "Transfer",
                  "destination": "$hotChangeWallet",
                  "value": {"amount": {"atoms": "5500000000000", "decimal": "55"}}
                }
              ]
            }
        """.trimIndent()

        routes["/api/v2/transaction/tx_hot_deposit"] = 200 to """
            {
              "id": "tx_hot_deposit",
              "confirmations": "3",
              "timestamp": 1735099000,
              "fee": {"atoms": "5000000000", "decimal": "0.05"},
              "inputs": [
                {"utxo": {"destination": "${testBech32m("mtc", 109)}", "value": {"amount": {"atoms": "1234505000000000", "decimal": "12345.05"}}}}
              ],
              "outputs": [
                {
                  "type": "Transfer",
                  "destination": "$hotWallet",
                  "value": {"amount": {"atoms": "1234500000000000", "decimal": "12345"}}
                }
              ]
            }
        """.trimIndent()

        val repo = MintlayerRepository(
            trackedWalletDao = dao,
            scope = scope,
            autoStartSimulation = false,
            httpClientOverride = buildMockApiClient(routes)
        )
        val vm = MintlayerSurveillanceViewModel(app, autoStartNetworkSync = false)

        try {
            // 1. Scan PoolOps Hot Wallet
            val hotSummary = repo.getWalletSummary(hotWallet)
            vm.storeAndPersistVerifiedSummary(hotWallet, hotSummary)

            val hotClusterAddrs = hotSummary.derivedAddresses.map { it.address.lowercase() }.toSet()
            assertTrue("Hot wallet cluster must include hotWallet", hotWallet.lowercase() in hotClusterAddrs)
            assertTrue("Hot wallet cluster must still discover its own staking change output", hotChangeWallet.lowercase() in hotClusterAddrs)
            assertFalse(
                "Hot wallet CreateStakePool scan MUST NOT absorb external Cold Decommission key into its HD cluster",
                coldDecommWallet.lowercase() in hotClusterAddrs
            )
            assertFalse(
                "Hot wallet and Cold Decommission wallet must NOT be linked in the same HD cluster",
                repo.areAddressesInSameHdCluster(hotWallet, coldDecommWallet)
            )
            assertEquals(12400.0, hotSummary.liquidBalanceMl, 0.001)
            assertEquals(5000.0, hotSummary.stakedBalanceMl, 0.001)
            assertEquals(
                "Scanning hot wallet MUST NOT overwrite Cold Decommission Room cachedBalance",
                0.0,
                dao.getWalletDirect(coldDecommWallet)!!.cachedBalance,
                0.0001
            )
            assertFalse(
                "Scanning hot wallet MUST NOT populate Cold Decommission entry in verifiedSummariesFlow",
                vm.verifiedSummariesFlow.value.containsKey(coldDecommWallet.lowercase())
            )

            // 2. Scan Self-Delegation (mdelg1... -> spend_destination = hotWallet)
            val dlgSummary = repo.getWalletSummary(selfDlgId)
            vm.storeAndPersistVerifiedSummary(selfDlgId, dlgSummary)
            assertEquals("Self-delegation scan must report its 5,000 ML stake", 5000.0, dlgSummary.stakedBalanceMl, 0.001)
            assertEquals("Self-delegation scan must report hotWallet cluster liquid ML", 12400.0, dlgSummary.liquidBalanceMl, 0.001)
            assertFalse(
                "Self-delegation scan MUST NOT absorb Cold Decommission key",
                dlgSummary.derivedAddresses.any { it.address.equals(coldDecommWallet, ignoreCase = true) }
            )
            assertEquals(
                "Scanning self-delegation MUST NOT overwrite Cold Decommission Room cachedBalance",
                0.0,
                dao.getWalletDirect(coldDecommWallet)!!.cachedBalance,
                0.0001
            )

            // 3. Scan Cold Decommission wallet itself -> must report exact 0.0 ML
            val coldSummaryBeforePool = repo.getWalletSummary(coldDecommWallet)
            vm.storeAndPersistVerifiedSummary(coldDecommWallet, coldSummaryBeforePool)
            assertEquals(0.0, coldSummaryBeforePool.totalControlledMl, 0.0001)
            assertEquals(listOf(coldDecommWallet), coldSummaryBeforePool.derivedAddresses.map { it.address })

            // 4. Direct mpool1... lookup MUST display pool pledge under mpool1... without contaminating Cold Decommission wallet
            val poolSummary = repo.getWalletSummary(poolId)
            vm.storeAndPersistVerifiedSummary(poolId, poolSummary)
            assertTrue("Direct mpool1 lookup must be marked authoritative", poolSummary.isAuthoritativeLiveScan)
            assertEquals("Direct mpool1 lookup must still report operator pledge", 40000.0, poolSummary.stakedBalanceMl, 0.001)
            assertEquals("Direct mpool1 lookup must keep clusterRootAddress equal to poolId", poolId, poolSummary.clusterRootAddress)
            assertEquals(
                "Direct mpool1 delegation entry must retain decommission_destination for UI display",
                coldDecommWallet,
                poolSummary.delegations.single().spendDestination
            )
            assertFalse(
                "Direct mpool1 derivedAddresses MUST NOT absorb Cold Decommission wallet",
                poolSummary.derivedAddresses.any { it.address.equals(coldDecommWallet, ignoreCase = true) }
            )
            assertFalse(
                "Direct mpool1 lookup MUST NOT bidirectionally bind poolId to Cold Decommission wallet",
                repo.areAddressesInSameHdCluster(poolId, coldDecommWallet)
            )
            assertEquals(
                "Direct mpool1 lookup MUST NOT overwrite Cold Decommission Room cachedBalance",
                0.0,
                dao.getWalletDirect(coldDecommWallet)!!.cachedBalance,
                0.0001
            )
            assertEquals(
                "Direct mpool1 lookup MUST NOT overwrite Cold Decommission verifiedSummariesFlow total",
                0.0,
                vm.verifiedSummariesFlow.value[coldDecommWallet.lowercase()]?.totalControlledMl ?: -1.0,
                0.0001
            )
            val coldSummaryAfterPool = repo.getWalletSummary(coldDecommWallet)
            assertEquals(
                "Cold Decommission cache must stay isolated at 0.0 ML after mpool1 lookup",
                0.0,
                coldSummaryAfterPool.totalControlledMl,
                0.0001
            )

            // 5. Cold restart persistence round-trip: restoring mpool1 snapshot must NOT overwrite Cold Decommission summary
            vm.persistVerifiedWalletSnapshotToPrefsNow(coldSummaryAfterPool)
            vm.persistVerifiedWalletSnapshotToPrefsNow(poolSummary)
            val restartedVm = MintlayerSurveillanceViewModel(app, autoStartNetworkSync = false)
            try {
                assertEquals(
                    "Restored mpool1 snapshot must keep its 40,000 ML pledge",
                    40000.0,
                    restartedVm.verifiedSummariesFlow.value[poolId.lowercase()]?.stakedBalanceMl ?: 0.0,
                    0.001
                )
                assertEquals(
                    "Restored mpool1 snapshot MUST NOT overwrite Cold Decommission summary on cold restart",
                    0.0,
                    restartedVm.verifiedSummariesFlow.value[coldDecommWallet.lowercase()]?.totalControlledMl ?: -1.0,
                    0.0001
                )

                // 6. Force-refreshing mpool1 must NOT evict or overwrite Cold Decommission summary
                val forceRefreshedPool = repo.forceRefreshWalletSummary(poolId)
                restartedVm.storeAndPersistVerifiedSummary(poolId, forceRefreshedPool)
                assertEquals(
                    "Force-refreshing mpool1 MUST preserve Cold Decommission summary at 0.0 ML",
                    0.0,
                    restartedVm.verifiedSummariesFlow.value[coldDecommWallet.lowercase()]?.totalControlledMl ?: -1.0,
                    0.0001
                )
            } finally {
                restartedVm.closeForTest()
            }

            // 7. Upgrade migration: legacy v7 contaminated snapshot is auto-purged on startup
            val snapPrefs = app.getSharedPreferences(
                MintlayerSurveillanceViewModel.VERIFIED_WALLET_SNAPSHOTS_PREFS,
                Context.MODE_PRIVATE
            )
            snapPrefs.edit()
                .clear()
                .putInt("snapshot_schema_version", 7)
                .putString(
                    "snap_${coldDecommWallet.lowercase()}",
                    JSONObject().apply {
                        put("address", coldDecommWallet)
                        put("liquidBalanceMl", 12400.0)
                        put("stakedBalanceMl", 0.0)
                        put("totalControlledMl", 12400.0)
                        put("delegations", JSONArray())
                    }.toString()
                )
                .commit()
            val upgradedVm = MintlayerSurveillanceViewModel(app, autoStartNetworkSync = false)
            try {
                assertFalse(
                    "Startup migration to schema v8 must purge legacy v7 contaminated Cold Decommission snapshot",
                    upgradedVm.verifiedSummariesFlow.value.containsKey(coldDecommWallet.lowercase())
                )
                assertEquals(
                    MintlayerSurveillanceViewModel.CURRENT_SNAPSHOT_SCHEMA_VERSION,
                    snapPrefs.getInt("snapshot_schema_version", 0)
                )
            } finally {
                upgradedVm.closeForTest()
            }
        } finally {
            vm.closeForTest()
            repo.close()
            scope.cancel()
            db.close()
        }
    }

    @Test
    fun `audit hardening blocks pool watchdog note linking, reverse cold-to-pool bleed, pool deletion eviction, decomm payout bleed, v8 Room cache reset, and worker CreateStakePool false alert`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

        val hotWallet = testBech32m("mtc", 121)
        val coldDecommWallet = testBech32m("mtc", 122)
        val externalPayoutWallet = testBech32m("mtc", 123)
        val poolId = testBech32m("mpool", 124)

        val routes = ConcurrentHashMap<String, Pair<Int, String>>()

        // Cold Decommission holds 777 ML liquid of its own AND decommissioned a pool routing LockThenTransfer to externalPayoutWallet
        routes["/api/v2/address/$coldDecommWallet"] = 200 to """
            {
              "coin_balance": {"atoms": "77700000000000", "decimal": "777"},
              "locked_coin_balance": {"atoms": "0", "decimal": "0"},
              "transaction_history": ["tx_create_pool_alt", "tx_decomm_to_external"]
            }
        """.trimIndent()
        routes["/api/v2/address/$coldDecommWallet/delegations"] = 200 to "[]"

        routes["/api/v2/address/$externalPayoutWallet"] = 200 to """
            {
              "coin_balance": {"atoms": "999900000000000", "decimal": "9999"},
              "locked_coin_balance": {"atoms": "4000000000000000", "decimal": "40000"},
              "transaction_history": ["tx_decomm_to_external"]
            }
        """.trimIndent()

        routes["/api/v2/address/$hotWallet"] = 200 to """
            {
              "coin_balance": {"atoms": "200000000000000", "decimal": "2000"},
              "locked_coin_balance": {"atoms": "0", "decimal": "0"},
              "transaction_history": ["tx_create_pool_alt"]
            }
        """.trimIndent()

        routes["/api/v2/pool/$poolId"] = 200 to """
            {
              "pool_id": "$poolId",
              "pledge": {"atoms": "4000000000000000", "decimal": "40000"},
              "staker_balance": {"atoms": "4000000000000000", "decimal": "40000"},
              "delegations_balance": {"atoms": "0", "decimal": "0"},
              "balance": {"atoms": "4000000000000000", "decimal": "40000"},
              "margin_ratio_per_thousand": "25",
              "cost_per_block": {"atoms": "0", "decimal": "0"},
              "decommission_destination": "$coldDecommWallet",
              "staker": "$hotWallet"
            }
        """.trimIndent()

        // CreateStakePool with top-level decommission_destination and a Transfer matching coldDecommWallet (tests Rule D3a guard too)
        val createPoolTxStr = """
            {
              "id": "tx_create_pool_alt",
              "confirmations": "500",
              "timestamp": 1735100000,
              "fee": {"atoms": "10000000000", "decimal": "0.1"},
              "inputs": [
                {"utxo": {"destination": "$hotWallet", "value": {"amount": {"atoms": "4050010000000000", "decimal": "40500.1"}}}}
              ],
              "outputs": [
                {
                  "type": "CreateStakePool",
                  "pool_id": "$poolId",
                  "decommission_destination": "$coldDecommWallet",
                  "staker": "$hotWallet"
                },
                {
                  "type": "Transfer",
                  "destination": "$coldDecommWallet",
                  "value": {"type": "Coin", "amount": {"atoms": "50000000000000", "decimal": "500"}}
                }
              ]
            }
        """.trimIndent()
        routes["/api/v2/transaction/tx_create_pool_alt"] = 200 to createPoolTxStr

        // Pool decommission tx spending CreateStakePool UTXO (with explicit JSON null decommission_key)
        // AND co-spending a hotWallet fee UTXO while routing LockThenTransfer to externalPayoutWallet
        routes["/api/v2/transaction/tx_decomm_to_external"] = 200 to """
            {
              "id": "tx_decomm_to_external",
              "confirmations": "20",
              "timestamp": 1735200000,
              "fee": {"atoms": "5000000000", "decimal": "0.05"},
              "inputs": [
                {
                  "utxo": {
                    "type": "CreateStakePool",
                    "data": {"decommission_key": null, "decommission_destination": "$coldDecommWallet"}
                  }
                },
                {
                  "utxo": {
                    "type": "Transfer",
                    "destination": "$hotWallet",
                    "value": {"type": "Coin", "amount": {"atoms": "100000000000", "decimal": "1"}}
                  }
                }
              ],
              "outputs": [
                {
                  "type": "LockThenTransfer",
                  "destination": "$externalPayoutWallet",
                  "value": {"type": "Coin", "amount": {"atoms": "4000000000000000", "decimal": "40000"}}
                }
              ]
            }
        """.trimIndent()

        val dao = db.trackedWalletDao()
        val repo = MintlayerRepository(
            trackedWalletDao = dao,
            scope = scope,
            autoStartSimulation = false,
            httpClientOverride = buildMockApiClient(routes)
        )

        try {
            // 1. CRITICAL #1: Saving mpool1 with Pool Watchdog note mentioning coldDecommWallet MUST NOT link them
            repo.saveTrackedWallet(
                address = poolId,
                nickname = "Watched Pool",
                category = "Staking Pool",
                notes = "Standalone Pool Watchdog • Margin 2.50% • Cost/Blk 0.0 ML • Op $coldDecommWallet"
            )
            repo.saveTrackedWallet(
                address = coldDecommWallet,
                nickname = "PoolOps Cold Decommission Dest",
                category = "Staking Pool",
                notes = "Cold storage destination"
            )
            assertEquals(coldDecommWallet, repo.resolvePrimaryWalletAddress(coldDecommWallet))
            assertFalse(
                "Pool Watchdog note referencing coldDecommWallet MUST NOT merge poolId and coldDecommWallet",
                repo.areAddressesInSameHdCluster(poolId, coldDecommWallet)
            )
            assertFalse(
                "getKnownClusterMembers(coldDecommWallet) MUST NOT include poolId",
                repo.getKnownClusterMembers(coldDecommWallet).any { it.equals(poolId, ignoreCase = true) }
            )

            // Reject manual linkDerivedAddressToWallet involving pool IDs
            var rejectedPoolLink = false
            try {
                repo.linkDerivedAddressToWallet(hotWallet, poolId)
            } catch (_: IllegalArgumentException) {
                rejectedPoolLink = true
            }
            assertTrue("linkDerivedAddressToWallet must reject mpool1 targets", rejectedPoolLink)

            // 2. HIGH #3: Direct mpool1 lookup MUST NOT pull coldDecommWallet's 777 ML liquid into mpool1
            val poolSummary = repo.getWalletSummary(poolId)
            assertEquals("mpool1 liquid must be 0.0 ML (no reverse bleed from Cold Vault's 777 ML)", 0.0, poolSummary.liquidBalanceMl, 0.001)
            assertEquals("mpool1 staked must be exact 40,000 ML pledge", 40000.0, poolSummary.stakedBalanceMl, 0.001)
            assertEquals("mpool1 totalControlledMl must be strictly 40,000 ML", 40000.0, poolSummary.totalControlledMl, 0.001)
            assertEquals("mpool1 clusterRootAddress must be poolId", poolId, poolSummary.clusterRootAddress)

            // 3. Rule D3a guard: hotWallet CreateStakePool tx with Transfer to decommission_destination MUST NOT absorb coldDecommWallet
            val hotSummary = repo.getWalletSummary(hotWallet)
            assertEquals("hotWallet must keep strictly its own 2,000 ML liquid", 2000.0, hotSummary.liquidBalanceMl, 0.001)
            assertFalse(
                "hotWallet MUST NOT absorb coldDecommWallet even via single Transfer matching decommission_destination",
                hotSummary.derivedAddresses.any { it.address.equals(coldDecommWallet, ignoreCase = true) }
            )

            // 4. MEDIUM #5: CreateStakePool input decommission with co-spent hotWallet fee UTXO + LockThenTransfer to externalPayoutWallet
            // MUST NOT absorb either hotWallet (Rule D1) or externalPayoutWallet (Rule D3b) into Cold Vault cluster
            val coldSummary = repo.getWalletSummary(coldDecommWallet)
            assertEquals("coldDecommWallet must keep strictly its own 777 ML", 777.0, coldSummary.liquidBalanceMl, 0.001)
            assertFalse(
                "Pool decommission LockThenTransfer to external payout address MUST NOT absorb externalPayoutWallet into Cold Vault cluster",
                coldSummary.derivedAddresses.any { it.address.equals(externalPayoutWallet, ignoreCase = true) }
            )
            assertFalse(
                "Pool decommission co-spent hotWallet fee UTXO MUST NOT absorb hotWallet into Cold Vault cluster",
                coldSummary.derivedAddresses.any { it.address.equals(hotWallet, ignoreCase = true) }
            )

            // 5. HIGH #2: Removing mpool1 from watchlist (even if legacy poolSummary carried coldDecommWallet in derivedAddresses)
            // MUST NOT evict coldDecommWallet's verified summary (await async removal completion!)
            val vm = MintlayerSurveillanceViewModel(app, autoStartNetworkSync = false)
            try {
                val legacyStylePoolSummaryWithColdMember = poolSummary.copy(
                    derivedAddresses = poolSummary.derivedAddresses + HdDerivedAddressInfo(
                        address = coldDecommWallet,
                        roleLabel = "Legacy Pool Decommission Destination"
                    )
                )
                vm.storeAndPersistVerifiedSummary(coldDecommWallet, coldSummary)
                vm.storeAndPersistVerifiedSummary(poolId, legacyStylePoolSummaryWithColdMember)
                assertEquals(777.0, vm.verifiedSummariesFlow.value[coldDecommWallet.lowercase()]?.totalControlledMl ?: 0.0, 0.001)
                assertTrue(vm.verifiedSummariesFlow.value.containsKey(poolId.lowercase()))
                vm.removeTrackedWallet(poolId)
                var poolRemoved = false
                repeat(80) {
                    org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                    if (!vm.verifiedSummariesFlow.value.containsKey(poolId.lowercase())) {
                        poolRemoved = true
                        return@repeat
                    }
                    Thread.sleep(25L)
                }
                assertTrue("Expected poolId to be purged from verifiedSummariesFlow asynchronously", poolRemoved)
                assertEquals(
                    "Removing mpool1 must NOT evict Cold Decommission summary from verifiedSummariesFlow",
                    777.0,
                    vm.verifiedSummariesFlow.value[coldDecommWallet.lowercase()]?.totalControlledMl ?: -1.0,
                    0.001
                )
            } finally {
                vm.closeForTest()
            }

            // 6. MEDIUM #6: Background alert worker must NOT emit hot wallet's change amount on Cold Decommission key for CreateStakePool
            val hotChangeOnlyCreatePoolTx = JSONObject(
                """
                {
                  "id": "tx_create_pool_hot_change",
                  "inputs": [
                    {"utxo": {"destination": "$hotWallet", "value": {"type": "Coin", "amount": {"atoms": "9000010000000000", "decimal": "90000.1"}}}}
                  ],
                  "outputs": [
                    {
                      "type": "CreateStakePool",
                      "pool_id": "$poolId",
                      "data": {"decommission_key": "$coldDecommWallet", "staker": "$hotWallet"}
                    },
                    {
                      "type": "Transfer",
                      "destination": "$hotWallet",
                      "value": {"type": "Coin", "amount": {"atoms": "5000000000000000", "decimal": "50000"}}
                    }
                  ]
                }
                """.trimIndent()
            )
            val (bgAmt, bgLabel) = OnChainBackgroundAlertWorker.computeMintlayerTxAmountForAddress(
                hotChangeOnlyCreatePoolTx,
                coldDecommWallet
            )
            assertEquals("Background worker must NOT attribute hot wallet's 50,000 ML change to Cold Decommission key", 0.0, bgAmt, 0.0001)
            assertEquals("Pool Decommission Key", bgLabel)

            // 7. HIGH #4: Upgrade from v7 -> v8 clears stale Room cachedBalance on AppDatabase
            val appDb = AppDatabase.getDatabase(app)
            appDb.trackedWalletDao().insertWallet(
                TrackedWalletEntity(
                    address = coldDecommWallet,
                    nickname = "PoolOps Cold Decommission Dest",
                    category = "Staking Pool",
                    cachedBalance = 12400.0
                )
            )
            val upgradePrefs = app.getSharedPreferences(
                MintlayerSurveillanceViewModel.VERIFIED_WALLET_SNAPSHOTS_PREFS,
                Context.MODE_PRIVATE
            )
            upgradePrefs.edit().clear().putInt("snapshot_schema_version", 7).commit()

            val upgradingVm = MintlayerSurveillanceViewModel(app, autoStartNetworkSync = false)
            try {
                // Wait briefly for IO schemaUpgradeCacheResetJob to flush and clear durable pending flag
                var cleared = false
                repeat(80) {
                    org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                    val row = appDb.trackedWalletDao().getWalletDirect(coldDecommWallet)
                    val flagCleared = !upgradePrefs.getBoolean(
                        MintlayerSurveillanceViewModel.KEY_PENDING_ROOM_BALANCE_RESET_V8,
                        false
                    )
                    if (row != null && row.cachedBalance == 0.0 && flagCleared) {
                        cleared = true
                        return@repeat
                    }
                    Thread.sleep(25L)
                }
                assertTrue(
                    "Upgrading from schema v7 -> v8 must reset stale Room cachedBalance to 0.0 and clear durable pending flag",
                    cleared
                )
            } finally {
                upgradingVm.closeForTest()
                appDb.trackedWalletDao().deleteWallet(coldDecommWallet)
            }
        } finally {
            repo.close()
            scope.cancel()
            db.close()
        }
    }

    @Test
    fun `hot wallet tracks funded CreateStakePool pledges separately from Total Controlled across cluster, single-address, persistence, and legacy cache`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        app.getSharedPreferences(MintlayerSurveillanceViewModel.VERIFIED_WALLET_SNAPSHOTS_PREFS, Context.MODE_PRIVATE)
            .edit().clear().commit()

        val db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

        val hotAddr0 = testBech32m("mtc", 141)
        val hotAddr1 = testBech32m("mtc", 142)
        val coldDecomm = testBech32m("mtc", 143)
        val externalFunder = testBech32m("mtc", 144)
        val poolId1 = testBech32m("mpool", 145)
        val poolId2 = testBech32m("mpool", 146)

        val routes = ConcurrentHashMap<String, Pair<Int, String>>()

        // hotAddr0 received 100,000 ML, launched poolId1 (40,000 ML pledge) with 59,999 ML change to hotAddr1
        routes["/api/v2/address/$hotAddr0"] = 200 to """
            {
              "coin_balance": {"atoms": "0", "decimal": "0"},
              "locked_coin_balance": {"atoms": "0", "decimal": "0"},
              "transaction_history": ["tx_launch_pool_1", "tx_fund_hot"]
            }
        """.trimIndent()
        routes["/api/v2/address/$hotAddr0/spendable-utxos"] = 200 to "[]"
        routes["/api/v2/address/$hotAddr0/all-utxos"] = 200 to "[]"
        routes["/api/v2/address/$hotAddr0/delegations"] = 200 to "[]"

        // hotAddr1 received 59,999 ML change, launched poolId2 (40,000 ML pledge) keeping 19,998 ML liquid
        routes["/api/v2/address/$hotAddr1"] = 200 to """
            {
              "coin_balance": {"atoms": "1999800000000000", "decimal": "19998"},
              "locked_coin_balance": {"atoms": "0", "decimal": "0"},
              "transaction_history": ["tx_launch_pool_2", "tx_launch_pool_1"]
            }
        """.trimIndent()
        routes["/api/v2/address/$hotAddr1/spendable-utxos"] = 200 to """
            [{"outpoint":{"source_id":{"type":"Transaction","content":{"tx_id":"tx_launch_pool_2"}},"index":1},"utxo":{"type":"Transfer","destination":"$hotAddr1","value":{"type":"Coin","amount":{"atoms":"1999800000000000"}}}}]
        """.trimIndent()
        routes["/api/v2/address/$hotAddr1/all-utxos"] = routes["/api/v2/address/$hotAddr1/spendable-utxos"]!!
        routes["/api/v2/address/$hotAddr1/delegations"] = 200 to "[]"

        routes["/api/v2/transaction/tx_fund_hot"] = 200 to """
            {
              "id": "tx_fund_hot",
              "confirmations": 100,
              "timestamp": 1765200000,
              "inputs": [
                {"utxo": {"destination": "$externalFunder", "value": {"type": "Coin", "amount": {"atoms": "10000100000000000", "decimal": "100001"}}}}
              ],
              "outputs": [
                {"type": "Transfer", "destination": "$hotAddr0", "value": {"type": "Coin", "amount": {"atoms": "10000000000000000", "decimal": "100000"}}}
              ]
            }
        """.trimIndent()

        routes["/api/v2/transaction/tx_launch_pool_1"] = 200 to """
            {
              "id": "tx_launch_pool_1",
              "confirmations": 80,
              "timestamp": 1765201000,
              "inputs": [
                {"utxo": {"destination": "$hotAddr0", "value": {"type": "Coin", "amount": {"atoms": "10000000000000000", "decimal": "100000"}}}}
              ],
              "outputs": [
                {
                  "type": "CreateStakePool",
                  "pool_id": "$poolId1",
                  "data": {
                    "amount": {"atoms": "4000000000000000", "decimal": "40000"},
                    "decommission_key": "$coldDecomm"
                  }
                },
                {"type": "Transfer", "destination": "$hotAddr1", "value": {"type": "Coin", "amount": {"atoms": "5999900000000000", "decimal": "59999"}}}
              ]
            }
        """.trimIndent()

        routes["/api/v2/transaction/tx_launch_pool_2"] = 200 to """
            {
              "id": "tx_launch_pool_2",
              "confirmations": 60,
              "timestamp": 1765202000,
              "inputs": [
                {"utxo": {"destination": "$hotAddr1", "value": {"type": "Coin", "amount": {"atoms": "5999900000000000", "decimal": "59999"}}}}
              ],
              "outputs": [
                {
                  "type": "CreateStakePool",
                  "pool_id": "$poolId2",
                  "data": {
                    "amount": {"atoms": "4000000000000000", "decimal": "40000"},
                    "decommission_key": "$coldDecomm"
                  }
                },
                {"type": "Transfer", "destination": "$hotAddr1", "value": {"type": "Coin", "amount": {"atoms": "1999800000000000", "decimal": "19998"}}}
              ]
            }
        """.trimIndent()

        routes["/api/v2/pool/$poolId1"] = 200 to """
            {"pool_id": "$poolId1", "staker_balance": {"atoms": "4000000000000000"}, "balance": {"atoms": "4000000000000000"}, "decommission_destination": "$coldDecomm"}
        """.trimIndent()
        routes["/api/v2/pool/$poolId2"] = 200 to """
            {"pool_id": "$poolId2", "staker_balance": {"atoms": "4000000000000000"}, "balance": {"atoms": "4000000000000000"}, "decommission_destination": "$coldDecomm"}
        """.trimIndent()

        val repo = MintlayerRepository(
            trackedWalletDao = db.trackedWalletDao(),
            scope = scope,
            autoStartSimulation = false,
            httpClientOverride = buildMockApiClient(routes)
        )

        try {
            val hotSummary = repo.getWalletSummary(hotAddr0)
            // Total Controlled MUST strictly exclude the 80,000 ML pool pledges (only 19,998 ML liquid remains controlled)
            assertEquals(19_998.0, hotSummary.totalControlledMl, 0.01)
            assertEquals(100_000.0, hotSummary.totalReceivedMl, 0.01)
            assertEquals(0.0, hotSummary.totalSentMl, 0.01)
            // Funded pool pledges across the HD cluster = 2 pools * 40,000 ML = 80,000 ML
            assertEquals(80_000.0, hotSummary.totalPoolPledgesFundedMl, 0.01)
            assertEquals(2, hotSummary.fundedPoolPledgeCount)

            // Single-address projection on hotAddr0 must scope to ONLY poolId1 (40,000 ML, 1 pool)
            val singleView = hotSummary.projectForScope(com.example.data.model.WalletScopeMode.SINGLE_ADDRESS)
            assertEquals(40_000.0, singleView.totalPoolPledgesFundedMl, 0.01)
            assertEquals(1, singleView.fundedPoolPledgeCount)

            // Direct mpool1 lookup already counts staker_balance in stakedBalanceMl / totalControlledMl -> funded pledges must be 0
            val poolSummary = repo.getWalletSummary(poolId1)
            assertEquals(40_000.0, poolSummary.totalControlledMl, 0.01)
            assertEquals(0.0, poolSummary.totalPoolPledgesFundedMl, 0.01)
            assertEquals(0, poolSummary.fundedPoolPledgeCount)

            // Persistence round-trip + cold restart preserves pool pledge totals and per-member single-address scope
            val vm = MintlayerSurveillanceViewModel(app, autoStartNetworkSync = false)
            try {
                vm.storeAndPersistVerifiedSummary(hotAddr0, hotSummary)
                vm.persistVerifiedWalletSnapshotToPrefsNow(hotSummary)
            } finally {
                vm.closeForTest()
            }
            val restartedVm = MintlayerSurveillanceViewModel(app, autoStartNetworkSync = false)
            try {
                val restoredHot = restartedVm.verifiedSummariesFlow.value[hotAddr0.lowercase()]
                assertNotNull(restoredHot)
                assertEquals(80_000.0, restoredHot!!.totalPoolPledgesFundedMl, 0.01)
                assertEquals(2, restoredHot.fundedPoolPledgeCount)
                assertEquals(40_000.0, restoredHot.singleAddressPoolPledgesFundedMl, 0.01)
                assertEquals(1, restoredHot.singleAddressFundedPoolPledgeCount)
                // Derived member hotAddr1 single-address scope should reflect its 1 pool (40,000 ML)
                val restoredMember = restartedVm.verifiedSummariesFlow.value[hotAddr1.lowercase()]
                assertNotNull(restoredMember)
                assertEquals(40_000.0, restoredMember!!.singleAddressPoolPledgesFundedMl, 0.01)
                assertEquals(1, restoredMember.singleAddressFundedPoolPledgeCount)
            } finally {
                restartedVm.closeForTest()
            }

            // Legacy cached v8 JSON without explicit pledge fields (both root AND derivedAddresses[])
            // falls back cleanly from ontx_pool_ flows for seed and derived member alike
            val prefs = app.getSharedPreferences(MintlayerSurveillanceViewModel.VERIFIED_WALLET_SNAPSHOTS_PREFS, Context.MODE_PRIVATE)
            val rawJsonStr = prefs.getString("snap_${hotAddr0.lowercase()}", null)
            assertNotNull(rawJsonStr)
            val legacyObj = JSONObject(rawJsonStr!!).apply {
                remove("totalPoolPledgesFundedMl")
                remove("fundedPoolPledgeCount")
                remove("singleAddressPoolPledgesFundedMl")
                remove("singleAddressFundedPoolPledgeCount")
                optJSONArray("derivedAddresses")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        arr.optJSONObject(i)?.apply {
                            remove("poolPledgesFundedMl")
                            remove("fundedPoolPledgeCount")
                        }
                    }
                }
            }
            prefs.edit().putString("snap_${hotAddr0.lowercase()}", legacyObj.toString()).commit()
            val legacyVm = MintlayerSurveillanceViewModel(app, autoStartNetworkSync = false)
            try {
                val legacyRestored = legacyVm.verifiedSummariesFlow.value[hotAddr0.lowercase()]
                assertNotNull(legacyRestored)
                assertEquals(80_000.0, legacyRestored!!.totalPoolPledgesFundedMl, 0.01)
                assertEquals(2, legacyRestored.fundedPoolPledgeCount)
                assertEquals(40_000.0, legacyRestored.singleAddressPoolPledgesFundedMl, 0.01)
                assertEquals(1, legacyRestored.singleAddressFundedPoolPledgeCount)
                val legacyMember = legacyVm.verifiedSummariesFlow.value[hotAddr1.lowercase()]
                assertNotNull(legacyMember)
                assertEquals(40_000.0, legacyMember!!.singleAddressPoolPledgesFundedMl, 0.01)
                assertEquals(1, legacyMember.singleAddressFundedPoolPledgeCount)
            } finally {
                legacyVm.closeForTest()
            }
        } finally {
            repo.close()
            scope.cancel()
            db.close()
        }
    }

    @Test
    fun `audit hardening verifies sibling cache fan-out isolation, truncated flow persistence, mixed CreateStakePool txs, partial-scan merge, and NaN sanitization`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        app.getSharedPreferences(MintlayerSurveillanceViewModel.VERIFIED_WALLET_SNAPSHOTS_PREFS, Context.MODE_PRIVATE)
            .edit().clear().commit()

        val db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

        // Cluster A: hotAddr0 launches 2 pools (with fractional atom amounts summing to exact 80,001 ML)
        // and sends change to hotAddr1, which launches 0 pools.
        val hotAddr0 = testBech32m("mtc", 161)
        val hotAddr1 = testBech32m("mtc", 162)
        val coldDecomm = testBech32m("mtc", 163)
        val externalFunder = testBech32m("mtc", 164)
        val poolA = testBech32m("mpool", 165)
        val poolB = testBech32m("mpool", 166)

        // Cluster B: hotAddr2 has a co-funded CreateStakePool with positive net gain, an unstake-funded
        // CreateStakePool, and a malformed CreateStakePool missing pledge amount (must NOT fabricate 40,000 ML).
        val hotAddr2 = testBech32m("mtc", 167)
        val dlg2 = testBech32m("mdelg", 168)
        val poolC = testBech32m("mpool", 169)
        val poolD = testBech32m("mpool", 170)
        val poolMissingAmt = testBech32m("mpool", 171)

        val routes = ConcurrentHashMap<String, Pair<Int, String>>()

        routes["/api/v2/address/$hotAddr0"] = 200 to """
            {
              "coin_balance": {"atoms": "0", "decimal": "0"},
              "locked_coin_balance": {"atoms": "0", "decimal": "0"},
              "transaction_history": ["tx_a_launch_2", "tx_a_launch_1", "tx_a_fund"]
            }
        """.trimIndent()
        routes["/api/v2/address/$hotAddr0/spendable-utxos"] = 200 to "[]"
        routes["/api/v2/address/$hotAddr0/all-utxos"] = 200 to "[]"
        routes["/api/v2/address/$hotAddr0/delegations"] = 200 to "[]"

        routes["/api/v2/address/$hotAddr1"] = 200 to """
            {
              "coin_balance": {"atoms": "1999900000000000", "decimal": "19999"},
              "locked_coin_balance": {"atoms": "0", "decimal": "0"},
              "transaction_history": ["tx_a_launch_2"]
            }
        """.trimIndent()
        routes["/api/v2/address/$hotAddr1/spendable-utxos"] = 200 to """
            [{"outpoint":{"source_id":{"type":"Transaction","content":{"tx_id":"tx_a_launch_2"}},"index":1},"utxo":{"type":"Transfer","destination":"$hotAddr1","value":{"type":"Coin","amount":{"atoms":"1999900000000000"}}}}]
        """.trimIndent()
        routes["/api/v2/address/$hotAddr1/all-utxos"] = routes["/api/v2/address/$hotAddr1/spendable-utxos"]!!
        routes["/api/v2/address/$hotAddr1/delegations"] = 200 to "[]"

        routes["/api/v2/transaction/tx_a_fund"] = 200 to """
            {
              "id": "tx_a_fund",
              "confirmations": 200,
              "timestamp": 1765300000,
              "inputs": [
                {"utxo": {"destination": "$externalFunder", "value": {"type": "Coin", "amount": {"atoms": "10000000000000000"}}}}
              ],
              "outputs": [
                {"type": "Transfer", "destination": "$hotAddr0", "value": {"type": "Coin", "amount": {"atoms": "10000000000000000"}}}
              ]
            }
        """.trimIndent()
        routes["/api/v2/transaction/tx_a_launch_1"] = 200 to """
            {
              "id": "tx_a_launch_1",
              "confirmations": 150,
              "timestamp": 1765301000,
              "inputs": [
                {"utxo": {"destination": "$hotAddr0", "value": {"type": "Coin", "amount": {"atoms": "10000000000000000"}}}}
              ],
              "outputs": [
                {
                  "type": "CreateStakePool",
                  "pool_id": "$poolA",
                  "data": {
                    "amount": {"atoms": "4000012345678901"},
                    "decommission_key": "$coldDecomm"
                  }
                },
                {"type": "Transfer", "destination": "$hotAddr0", "value": {"type": "Coin", "amount": {"atoms": "5999987654321099"}}}
              ]
            }
        """.trimIndent()
        routes["/api/v2/transaction/tx_a_launch_2"] = 200 to """
            {
              "id": "tx_a_launch_2",
              "confirmations": 120,
              "timestamp": 1765302000,
              "inputs": [
                {"utxo": {"destination": "$hotAddr0", "value": {"type": "Coin", "amount": {"atoms": "5999987654321099"}}}}
              ],
              "outputs": [
                {
                  "type": "CreateStakePool",
                  "pool_id": "$poolB",
                  "data": {
                    "amount": {"atoms": "4000087654321099"},
                    "decommission_key": "$coldDecomm"
                  }
                },
                {"type": "Transfer", "destination": "$hotAddr1", "value": {"type": "Coin", "amount": {"atoms": "1999900000000000"}}}
              ]
            }
        """.trimIndent()

        // Cluster B routes (mixed/co-funded + unstake-funded + missing-amount CreateStakePool)
        routes["/api/v2/address/$hotAddr2"] = 200 to """
            {
              "coin_balance": {"atoms": "5000000000000000", "decimal": "50000"},
              "locked_coin_balance": {"atoms": "500000000000000", "decimal": "5000"},
              "transaction_history": ["tx_b_missing_amt", "tx_b_unstake_create", "tx_b_cofunded_gain"]
            }
        """.trimIndent()
        routes["/api/v2/address/$hotAddr2/spendable-utxos"] = 200 to """
            [{"outpoint":{"source_id":{"type":"Transaction","content":{"tx_id":"tx_b_cofunded_gain"}},"index":1},"utxo":{"type":"Transfer","destination":"$hotAddr2","value":{"type":"Coin","amount":{"atoms":"5000000000000000"}}}}]
        """.trimIndent()
        routes["/api/v2/address/$hotAddr2/all-utxos"] = routes["/api/v2/address/$hotAddr2/spendable-utxos"]!!
        routes["/api/v2/address/$hotAddr2/delegations"] = 200 to """
            [{"delegation_id": "$dlg2", "pool_id": "$poolA", "balance": {"atoms": "0", "decimal": "0"}}]
        """.trimIndent()
        routes["/api/v2/delegation/$dlg2"] = 200 to """
            {"delegation_id": "$dlg2", "pool_id": "$poolA", "spend_destination": "$hotAddr2", "balance": {"atoms": "0", "decimal": "0"}}
        """.trimIndent()
        routes["/api/v2/transaction/tx_b_cofunded_gain"] = 200 to """
            {
              "id": "tx_b_cofunded_gain",
              "confirmations": 80,
              "timestamp": 1765310000,
              "inputs": [
                {"utxo": {"destination": "$hotAddr2", "value": {"type": "Coin", "amount": {"atoms": "1000000000000000"}}}},
                {"utxo": {"destination": "$externalFunder", "value": {"type": "Coin", "amount": {"atoms": "9000000000000000"}}}}
              ],
              "outputs": [
                {
                  "type": "CreateStakePool",
                  "pool_id": "$poolC",
                  "data": {
                    "amount": {},
                    "pledge": {"atoms": "4000000000000000"},
                    "decommission_key": "$coldDecomm"
                  }
                },
                {"type": "Transfer", "destination": "$hotAddr2", "value": {"type": "Coin", "amount": {"atoms": "5000000000000000"}}}
              ]
            }
        """.trimIndent()
        routes["/api/v2/transaction/tx_b_unstake_create"] = 200 to """
            {
              "id": "tx_b_unstake_create",
              "confirmations": 60,
              "timestamp": 1765311000,
              "inputs": [
                {"account": {"type": "DelegationBalance", "delegation_id": "$dlg2", "amount": {"atoms": "5000000000000000"}}}
              ],
              "outputs": [
                {
                  "type": "CreateStakePool",
                  "pool_id": "$poolD",
                  "data": {
                    "amount": {"atoms": "4500000000000000"},
                    "decommission_key": "$coldDecomm"
                  }
                },
                {"type": "LockThenTransfer", "destination": "$hotAddr2", "value": {"type": "Coin", "amount": {"atoms": "500000000000000"}}}
              ]
            }
        """.trimIndent()
        routes["/api/v2/transaction/tx_b_missing_amt"] = 200 to """
            {
              "id": "tx_b_missing_amt",
              "confirmations": 40,
              "timestamp": 1765312000,
              "inputs": [
                {"utxo": {"destination": "$hotAddr2", "value": {"type": "Coin", "amount": {"atoms": "10000000000000"}}}}
              ],
              "outputs": [
                {
                  "type": "CreateStakePool",
                  "pool_id": "$poolMissingAmt",
                  "data": {
                    "decommission_key": "$coldDecomm"
                  }
                }
              ]
            }
        """.trimIndent()

        val repo = MintlayerRepository(
            trackedWalletDao = db.trackedWalletDao(),
            scope = scope,
            autoStartSimulation = false,
            httpClientOverride = buildMockApiClient(routes)
        )

        try {
            // 1. Critical #2: Sibling cache fan-out isolation + exact BigInteger atom precision
            val summaryHot0 = repo.getWalletSummary(hotAddr0)
            assertEquals(80_001.0, summaryHot0.totalPoolPledgesFundedMl, 1e-11)
            assertEquals(2, summaryHot0.fundedPoolPledgeCount)
            val singleHot0 = summaryHot0.projectForScope(com.example.data.model.WalletScopeMode.SINGLE_ADDRESS)
            assertEquals(80_001.0, singleHot0.totalPoolPledgesFundedMl, 1e-11)
            assertEquals(2, singleHot0.fundedPoolPledgeCount)

            // Immediate lookup of hotAddr1 hits the fanned-out cache and MUST NOT inherit hotAddr0's single-address pledges
            val summaryHot1 = repo.getWalletSummary(hotAddr1)
            assertEquals(80_001.0, summaryHot1.totalPoolPledgesFundedMl, 1e-11)
            assertEquals(2, summaryHot1.fundedPoolPledgeCount)
            val singleHot1 = summaryHot1.projectForScope(com.example.data.model.WalletScopeMode.SINGLE_ADDRESS)
            assertEquals("Sibling hotAddr1 launched 0 pools and must show 0.0 ML in SINGLE_ADDRESS scope", 0.0, singleHot1.totalPoolPledgesFundedMl, 0.0001)
            assertEquals("Sibling hotAddr1 launched 0 pools and must show 0 count in SINGLE_ADDRESS scope", 0, singleHot1.fundedPoolPledgeCount)

            // 2. Important #3: Co-funded net-gain CreateStakePool + unstake-funded CreateStakePool + missing amount ignored
            val summaryHot2 = repo.getWalletSummary(hotAddr2)
            assertEquals(
                "Must count co-funded net-gain pool (40,000) + unstake-funded pool (45,000) without fabricating 40,000 for missing-amount output",
                85_000.0,
                summaryHot2.totalPoolPledgesFundedMl,
                0.001
            )
            assertEquals(2, summaryHot2.fundedPoolPledgeCount)
            val singleHot2 = summaryHot2.projectForScope(com.example.data.model.WalletScopeMode.SINGLE_ADDRESS)
            assertEquals(85_000.0, singleHot2.totalPoolPledgesFundedMl, 0.001)
            assertEquals(2, singleHot2.fundedPoolPledgeCount)

            // 3. Critical #1: Derived member pledges survive >60-flow truncation & seed singleAddressFlows is preserved
            val seedSinglePoolFlow = com.example.data.model.WalletCoinFlowEvent(
                id = "single_pool_seed_tx_0",
                txHash = "tx_seed_pool",
                timestamp = 1_765_000_000_000L,
                isIncoming = false,
                amountMl = 40_000.0,
                totalUsd = 800.0,
                counterpartyAddress = poolA,
                counterpartyLabel = com.example.data.model.WalletLabelType.RETAIL,
                counterpartyName = "Staking Pool ($poolA)",
                flowTitle = "PLEDGED 40,000.00 ML TO STAKING POOL",
                flowDescription = "Single seed pool pledge",
                flowCategory = com.example.data.model.WalletFlowCategory.STAKED,
                derivedAddressUsed = hotAddr0
            )
            val newerNonPoolFlows = (1..75).map { idx ->
                com.example.data.model.WalletCoinFlowEvent(
                    id = "ontx_recv_filler_$idx",
                    txHash = "tx_filler_$idx",
                    timestamp = 1_765_500_000_000L + idx * 1_000L,
                    isIncoming = true,
                    amountMl = 10.0,
                    totalUsd = 0.2,
                    counterpartyAddress = externalFunder,
                    counterpartyLabel = com.example.data.model.WalletLabelType.RETAIL,
                    counterpartyName = "External",
                    flowTitle = "RECEIVED +10.00 ML",
                    flowDescription = "Filler tx",
                    flowCategory = com.example.data.model.WalletFlowCategory.RECEIVED,
                    derivedAddressUsed = hotAddr0
                )
            }
            val truncatedClusterSummary = com.example.data.model.WalletSummary(
                address = hotAddr0,
                clusterRootAddress = hotAddr0,
                liquidBalanceMl = 1_000.0,
                totalControlledMl = 1_000.0,
                estimatedBalance = 1_000.0,
                totalPoolPledgesFundedMl = 120_000.0,
                fundedPoolPledgeCount = 3,
                hasSingleAddressSnapshot = true,
                singleAddressLiquidMl = 500.0,
                singleAddressPoolPledgesFundedMl = 40_000.0,
                singleAddressFundedPoolPledgeCount = 1,
                singleAddressFlows = listOf(seedSinglePoolFlow),
                liveFlows = newerNonPoolFlows,
                derivedAddressCount = 2,
                derivedAddresses = listOf(
                    com.example.data.model.HdDerivedAddressInfo(
                        address = hotAddr0,
                        roleLabel = "Primary Seed Address",
                        liquidBalanceMl = 500.0,
                        poolPledgesFundedMl = 40_000.0,
                        fundedPoolPledgeCount = 1
                    ),
                    com.example.data.model.HdDerivedAddressInfo(
                        address = hotAddr1,
                        roleLabel = "HD Change #1",
                        liquidBalanceMl = 500.0,
                        poolPledgesFundedMl = 80_000.0,
                        fundedPoolPledgeCount = 2
                    )
                ),
                isAuthoritativeLiveScan = true
            )

            val vm = MintlayerSurveillanceViewModel(app, autoStartNetworkSync = false)
            try {
                vm.storeAndPersistVerifiedSummary(hotAddr0, truncatedClusterSummary)
                // Seed singleAddressFlows must NOT be overwritten by member fan-out
                val storedSeed = vm.verifiedSummariesFlow.value[hotAddr0.lowercase()]
                assertNotNull(storedSeed)
                assertTrue(
                    "Seed singleAddressFlows must preserve single_pool_ event without being overwritten by fan-out",
                    storedSeed!!.singleAddressFlows.any { it.id == "single_pool_seed_tx_0" }
                )
                val storedDerived = vm.verifiedSummariesFlow.value[hotAddr1.lowercase()]
                assertNotNull(storedDerived)
                assertEquals(80_000.0, storedDerived!!.singleAddressPoolPledgesFundedMl, 0.01)
                assertEquals(2, storedDerived.singleAddressFundedPoolPledgeCount)

                vm.persistVerifiedWalletSnapshotToPrefsNow(truncatedClusterSummary)

                // 4. Important #4: Partial-scan merge preserves single-address pledges, cross-address never leaks,
                // NaN/Infinity never aborts SharedPreferences persistence, and mpool1 always stays 0.
                val partialZeroIncoming = truncatedClusterSummary.copy(
                    isAuthoritativeLiveScan = false,
                    hasSingleAddressSnapshot = true,
                    totalPoolPledgesFundedMl = 0.0,
                    fundedPoolPledgeCount = 0,
                    singleAddressPoolPledgesFundedMl = 0.0,
                    singleAddressFundedPoolPledgeCount = 0
                )
                val partialMerged = vm.mergeWalletSummariesMonotonically(truncatedClusterSummary, partialZeroIncoming)
                assertEquals(120_000.0, partialMerged.totalPoolPledgesFundedMl, 0.01)
                assertEquals(3, partialMerged.fundedPoolPledgeCount)
                assertEquals(40_000.0, partialMerged.singleAddressPoolPledgesFundedMl, 0.01)
                assertEquals(1, partialMerged.singleAddressFundedPoolPledgeCount)

                val siblingPartialNoSingle = truncatedClusterSummary.copy(
                    address = hotAddr1,
                    isAuthoritativeLiveScan = false,
                    hasSingleAddressSnapshot = false,
                    singleAddressPoolPledgesFundedMl = 0.0,
                    singleAddressFundedPoolPledgeCount = 0,
                    derivedAddresses = listOf(
                        com.example.data.model.HdDerivedAddressInfo(
                            address = hotAddr1,
                            roleLabel = "HD Change #1",
                            liquidBalanceMl = 500.0,
                            poolPledgesFundedMl = 0.0,
                            fundedPoolPledgeCount = 0
                        )
                    )
                )
                val prevWithZeroOnHot1 = truncatedClusterSummary.copy(
                    derivedAddresses = listOf(
                        truncatedClusterSummary.derivedAddresses[0],
                        truncatedClusterSummary.derivedAddresses[1].copy(poolPledgesFundedMl = 0.0, fundedPoolPledgeCount = 0)
                    )
                )
                val crossMerged = vm.mergeWalletSummariesMonotonically(prevWithZeroOnHot1, siblingPartialNoSingle)
                assertEquals(
                    "Cross-address partial merge without single snapshot must NOT inherit previous seed's single-address pledges",
                    0.0,
                    crossMerged.singleAddressPoolPledgesFundedMl,
                    0.001
                )
                assertEquals(0, crossMerged.singleAddressFundedPoolPledgeCount)

                val nanSummary = truncatedClusterSummary.copy(
                    address = hotAddr2,
                    clusterRootAddress = hotAddr2,
                    totalPoolPledgesFundedMl = Double.NaN,
                    fundedPoolPledgeCount = -4,
                    singleAddressPoolPledgesFundedMl = Double.POSITIVE_INFINITY,
                    singleAddressFundedPoolPledgeCount = -2,
                    derivedAddresses = listOf(
                        com.example.data.model.HdDerivedAddressInfo(
                            address = hotAddr2,
                            roleLabel = "Primary Seed Address",
                            liquidBalanceMl = 100.0,
                            poolPledgesFundedMl = Double.NaN,
                            fundedPoolPledgeCount = -1
                        )
                    )
                )
                val sanitizedMerge = vm.mergeWalletSummariesMonotonically(null, nanSummary)
                assertEquals(0.0, sanitizedMerge.totalPoolPledgesFundedMl, 0.0)
                assertEquals(0, sanitizedMerge.fundedPoolPledgeCount)
                assertEquals(0.0, sanitizedMerge.singleAddressPoolPledgesFundedMl, 0.0)
                assertEquals(0, sanitizedMerge.singleAddressFundedPoolPledgeCount)
                vm.persistVerifiedWalletSnapshotToPrefsNow(nanSummary)
                val prefsAfterNan = app.getSharedPreferences(
                    MintlayerSurveillanceViewModel.VERIFIED_WALLET_SNAPSHOTS_PREFS,
                    Context.MODE_PRIVATE
                )
                assertNotNull(
                    "NaN/Infinity pledge values must be sanitized so SharedPreferences persistence succeeds",
                    prefsAfterNan.getString("snap_${hotAddr2.lowercase()}", null)
                )

                val bogusPoolSummary = truncatedClusterSummary.copy(
                    address = poolA,
                    isAuthoritativeLiveScan = true,
                    totalPoolPledgesFundedMl = 40_000.0,
                    fundedPoolPledgeCount = 1,
                    singleAddressPoolPledgesFundedMl = 40_000.0,
                    singleAddressFundedPoolPledgeCount = 1
                )
                val sanitizedPool = vm.mergeWalletSummariesMonotonically(null, bogusPoolSummary)
                assertEquals(0.0, sanitizedPool.totalPoolPledgesFundedMl, 0.0)
                assertEquals(0, sanitizedPool.fundedPoolPledgeCount)
                assertEquals(0.0, sanitizedPool.singleAddressPoolPledgesFundedMl, 0.0)
                assertEquals(0, sanitizedPool.singleAddressFundedPoolPledgeCount)
            } finally {
                vm.closeForTest()
            }

            // Cold restart verifies hotAddr1's 80,000 ML / 2 pools survived liveFlows.take(60) truncation!
            val restartedVm = MintlayerSurveillanceViewModel(app, autoStartNetworkSync = false)
            try {
                val restoredHot1 = restartedVm.verifiedSummariesFlow.value[hotAddr1.lowercase()]
                assertNotNull(restoredHot1)
                assertEquals(
                    "Derived member single-address pledges must survive liveFlows.take(60) persistence truncation",
                    80_000.0,
                    restoredHot1!!.singleAddressPoolPledgesFundedMl,
                    0.01
                )
                assertEquals(2, restoredHot1.singleAddressFundedPoolPledgeCount)

                // 5. Second-pass audit hardening:
                // (a) Unstake-funded CreateStakePool whose change goes to innocent sibling hotAddrC
                // must attribute ontx_pool_ & pledges strictly to delegation owner hotAddrB, NOT hotAddrC
                val hotAddrB = testBech32m("mtc", 172)
                val hotAddrC = testBech32m("mtc", 173)
                val dlgB = testBech32m("mdelg", 174)
                val poolE = testBech32m("mpool", 175)
                routes["/api/v2/address/$hotAddrB"] = 200 to """
                    {
                      "coin_balance": {"atoms": "0", "decimal": "0"},
                      "locked_coin_balance": {"atoms": "0", "decimal": "0"},
                      "transaction_history": ["tx_unstake_to_sibling_c"]
                    }
                """.trimIndent()
                routes["/api/v2/address/$hotAddrB/spendable-utxos"] = 200 to "[]"
                routes["/api/v2/address/$hotAddrB/all-utxos"] = 200 to "[]"
                routes["/api/v2/address/$hotAddrB/delegations"] = 200 to """
                    [{"delegation_id": "$dlgB", "pool_id": "$poolA", "balance": {"atoms": "0", "decimal": "0"}}]
                """.trimIndent()
                routes["/api/v2/delegation/$dlgB"] = 200 to """
                    {"delegation_id": "$dlgB", "pool_id": "$poolA", "spend_destination": "$hotAddrB", "balance": {"atoms": "0", "decimal": "0"}}
                """.trimIndent()
                routes["/api/v2/address/$hotAddrC"] = 200 to """
                    {
                      "coin_balance": {"atoms": "0", "decimal": "0"},
                      "locked_coin_balance": {"atoms": "500000000000000", "decimal": "5000"},
                      "transaction_history": ["tx_unstake_to_sibling_c"]
                    }
                """.trimIndent()
                routes["/api/v2/address/$hotAddrC/spendable-utxos"] = 200 to "[]"
                routes["/api/v2/address/$hotAddrC/all-utxos"] = 200 to "[]"
                routes["/api/v2/address/$hotAddrC/delegations"] = 200 to "[]"
                routes["/api/v2/transaction/tx_unstake_to_sibling_c"] = 200 to """
                    {
                      "id": "tx_unstake_to_sibling_c",
                      "confirmations": 50,
                      "timestamp": 1765320000,
                      "inputs": [
                        {"account": {"type": "DelegationBalance", "delegation_id": "$dlgB", "amount": {"atoms": "4500000000000000"}}}
                      ],
                      "outputs": [
                        {
                          "type": "CreateStakePool",
                          "pool_id": "$poolE",
                          "data": {
                            "amount": {"atoms": "4000000000000000"},
                            "decommission_key": "$coldDecomm"
                          }
                        },
                        {"type": "LockThenTransfer", "destination": "$hotAddrC", "value": {"type": "Coin", "amount": {"atoms": "500000000000000"}}}
                      ]
                    }
                """.trimIndent()

                val summaryB = repo.getWalletSummary(hotAddrB)
                assertEquals(40_000.0, summaryB.totalPoolPledgesFundedMl, 0.01)
                assertEquals(1, summaryB.fundedPoolPledgeCount)
                assertEquals(40_000.0, summaryB.singleAddressPoolPledgesFundedMl, 0.01)
                assertTrue(
                    "ontx_pool_ event must attribute derivedAddressUsed to delegation owner hotAddrB, not change recipient hotAddrC",
                    summaryB.liveFlows.any { it.id.startsWith("ontx_pool_") && it.derivedAddressUsed.equals(hotAddrB, ignoreCase = true) }
                )
                restartedVm.storeAndPersistVerifiedSummary(hotAddrB, summaryB)
                val storedC = restartedVm.verifiedSummariesFlow.value[hotAddrC.lowercase()]
                assertNotNull(storedC)
                assertEquals("Innocent change sibling hotAddrC must stay 0.0 ML single-address pledge", 0.0, storedC!!.singleAddressPoolPledgesFundedMl, 0.001)
                assertEquals("Innocent change sibling hotAddrC must stay 0 count", 0, storedC.singleAddressFundedPoolPledgeCount)

                // (b) Sibling fallback re-scoping (used by findLockedSummaryForAddress, _rawInspectedWallet, _rawFocusedWalletSummary)
                // must NEVER leak seed's singleAddressPoolPledgesFundedMl onto an uncached sibling
                val uncachedSibling = testBech32m("mtc", 176)
                val singleSeedOnlySummary = summaryB.copy(
                    derivedAddresses = listOf(
                        com.example.data.model.HdDerivedAddressInfo(
                            address = hotAddrB,
                            roleLabel = "Primary Seed Address",
                            poolPledgesFundedMl = 40_000.0,
                            fundedPoolPledgeCount = 1
                        )
                    )
                )
                val rescopedAbsentSibling = restartedVm.reScopeSummaryForAddress(singleSeedOnlySummary, uncachedSibling)
                assertEquals(
                    "Re-scoping seed summary for an absent sibling must NOT leak seed's singleAddressPoolPledgesFundedMl",
                    0.0,
                    rescopedAbsentSibling.singleAddressPoolPledgesFundedMl,
                    0.001
                )
                assertEquals(0, rescopedAbsentSibling.singleAddressFundedPoolPledgeCount)
                assertEquals(false, rescopedAbsentSibling.hasSingleAddressSnapshot)

                val rescopedPresentSibling = restartedVm.reScopeSummaryForAddress(summaryB, hotAddrC)
                assertEquals(
                    "Re-scoping seed summary for change sibling hotAddrC must yield 0.0 ML single-address pledge",
                    0.0,
                    rescopedPresentSibling.singleAddressPoolPledgesFundedMl,
                    0.001
                )
                assertEquals(0, rescopedPresentSibling.singleAddressFundedPoolPledgeCount)

                // (c) Partial merge sanitizes NaN / negative pledges on BOTH previous.derivedAddresses and newly added incoming.derivedAddresses
                val prevWithDirtyRetained = truncatedClusterSummary.copy(
                    isAuthoritativeLiveScan = false,
                    derivedAddresses = listOf(
                        com.example.data.model.HdDerivedAddressInfo(
                            address = hotAddr0,
                            roleLabel = "Primary Seed Address",
                            liquidBalanceMl = 100.0,
                            poolPledgesFundedMl = Double.NaN,
                            fundedPoolPledgeCount = -3
                        ),
                        com.example.data.model.HdDerivedAddressInfo(
                            address = hotAddr1,
                            roleLabel = "Retained Dirty Sibling",
                            liquidBalanceMl = 50.0,
                            poolPledgesFundedMl = Double.POSITIVE_INFINITY,
                            fundedPoolPledgeCount = -7
                        )
                    )
                )
                val incomingWithDirtyNew = truncatedClusterSummary.copy(
                    isAuthoritativeLiveScan = false,
                    derivedAddresses = listOf(
                        com.example.data.model.HdDerivedAddressInfo(
                            address = hotAddr0,
                            roleLabel = "Primary Seed Address",
                            liquidBalanceMl = 100.0,
                            poolPledgesFundedMl = 40_000.0,
                            fundedPoolPledgeCount = 1
                        ),
                        com.example.data.model.HdDerivedAddressInfo(
                            address = hotAddrC,
                            roleLabel = "Newly Added Dirty Sibling",
                            liquidBalanceMl = 25.0,
                            poolPledgesFundedMl = Double.NaN,
                            fundedPoolPledgeCount = -2
                        )
                    )
                )
                val sanitizedPartialMerge = restartedVm.mergeWalletSummariesMonotonically(prevWithDirtyRetained, incomingWithDirtyNew)
                assertEquals(3, sanitizedPartialMerge.derivedAddresses.size)
                sanitizedPartialMerge.derivedAddresses.forEach { d ->
                    assertTrue("Derived ${d.address} pledge must be finite & >= 0", d.poolPledgesFundedMl.isFinite() && d.poolPledgesFundedMl >= 0.0)
                    assertTrue("Derived ${d.address} count must be >= 0", d.fundedPoolPledgeCount >= 0)
                }

                // Also verify MintlayerRepository.mergeClusterSnapshots sanitizes previous & fresh derivedAddresses
                val dirtyRepoPrev = MintlayerRepository.CachedOnChainWalletData(
                    timestampMs = 1L,
                    liquidBalanceMl = 100.0,
                    lockedBalanceMl = 0.0,
                    stakedBalanceMl = 0.0,
                    delegations = emptyList(),
                    liveFlows = emptyList(),
                    derivedAddresses = prevWithDirtyRetained.derivedAddresses,
                    totalPoolPledgesFundedMl = Double.NaN,
                    fundedPoolPledgeCount = -2,
                    lastActiveTimestamp = 1L,
                    dataSourceLabel = "test",
                    isAuthoritativeLiveScan = false
                )
                val dirtyRepoFresh = dirtyRepoPrev.copy(
                    timestampMs = 2L,
                    derivedAddresses = incomingWithDirtyNew.derivedAddresses,
                    totalPoolPledgesFundedMl = 40_000.0,
                    fundedPoolPledgeCount = 1
                )
                val mergedRepoSnap = repo.mergeClusterSnapshots(dirtyRepoPrev, dirtyRepoFresh, hotAddr0)
                assertEquals(3, mergedRepoSnap.derivedAddresses.size)
                mergedRepoSnap.derivedAddresses.forEach { d ->
                    assertTrue("Repo merged derived ${d.address} pledge must be finite & >= 0", d.poolPledgesFundedMl.isFinite() && d.poolPledgesFundedMl >= 0.0)
                    assertTrue("Repo merged derived ${d.address} count must be >= 0", d.fundedPoolPledgeCount >= 0)
                }
                val mergedRepoPoolSnap = repo.mergeClusterSnapshots(dirtyRepoPrev, dirtyRepoFresh, poolA)
                assertEquals(0.0, mergedRepoPoolSnap.totalPoolPledgesFundedMl, 0.0)
                assertEquals(0, mergedRepoPoolSnap.fundedPoolPledgeCount)
                mergedRepoPoolSnap.derivedAddresses.forEach { d ->
                    assertEquals("Direct mpool1 mergeClusterSnapshots must zero derived pledges", 0.0, d.poolPledgesFundedMl, 0.0)
                    assertEquals("Direct mpool1 mergeClusterSnapshots must zero derived counts", 0, d.fundedPoolPledgeCount)
                }
            } finally {
                restartedVm.closeForTest()
            }
        } finally {
            repo.close()
            scope.cancel()
            db.close()
        }
    }
}



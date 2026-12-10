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
import com.example.data.model.HdDerivedAddressInfo
import com.example.data.model.MintlayerBech32mCodec
import com.example.data.model.MintlayerNetwork
import com.example.data.model.WalletScopeMode
import com.example.data.model.WalletSummary
import com.example.data.model.projectForDelegationFilter
import com.example.data.model.projectForScope
import com.example.data.repository.MintlayerRepository
import com.example.ui.components.WalletLiveFlowTrackerCard
import com.example.ui.components.formatExactLiquidMl
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.viewmodel.MintlayerSurveillanceViewModel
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

            val vm = MintlayerSurveillanceViewModel(app)
            val projected = summary.projectForDelegationFilter(vm.delegationFilterConfig.value)
            assertEquals("Only the 1 active non-zero delegation should be visible by default", listOf(activeDlg), projected.visibleDelegations.map { it.delegationId })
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

        val vm = MintlayerSurveillanceViewModel(app)
        assertEquals(7, MintlayerSurveillanceViewModel.CURRENT_SNAPSHOT_SCHEMA_VERSION)
        assertFalse(
            "Startup migration must wipe pre-v7 legacy wallet snapshots",
            vm.verifiedSummariesFlow.value.containsKey(contaminatedAddr.lowercase())
        )
        assertEquals(
            MintlayerSurveillanceViewModel.CURRENT_SNAPSHOT_SCHEMA_VERSION,
            prefs.getInt("snapshot_schema_version", 0)
        )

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
    fun `per-address liquid spendable breakdown UI lists non-zero HD addresses and toggles historical zero-balance nodes`() {
        assertEquals("179,358.74", formatExactLiquidMl(179358.74))
        assertEquals("19.458696", formatExactLiquidMl(19.45869585454))
        assertEquals("179,378.198696", formatExactLiquidMl(179378.19869585454))
        assertEquals("0.00", formatExactLiquidMl(0.0))

        val seedAddr = "mtc1qsyntheticseedbreakdown000000000000000100"
        val changeAddr = "mtc1qsyntheticchangebreakdown0000000000000104"
        val hist1 = "mtc1qhistzerochangeaddr000000000000000000101"
        val hist2 = "mtc1qhistzerochangeaddr000000000000000000102"
        val hist3 = "mtc1qhistzerochangeaddr000000000000000000103"

        val derivedNodes = listOf(
            HdDerivedAddressInfo(
                address = seedAddr,
                roleLabel = "Primary Seed Address",
                liquidBalanceMl = 179358.74,
                txCount = 564,
                hopDepth = 0,
                discoveryDirection = "SEED"
            ),
            HdDerivedAddressInfo(
                address = changeAddr,
                roleLabel = "HD Staking Change Output",
                liquidBalanceMl = 19.45869585454,
                txCount = 1,
                hopDepth = 1,
                discoveryDirection = "DOWNSTREAM CHILD"
            ),
            HdDerivedAddressInfo(
                address = hist1,
                roleLabel = "HD Staking Change Output",
                liquidBalanceMl = 0.0,
                txCount = 2,
                hopDepth = 1,
                discoveryDirection = "DOWNSTREAM CHILD"
            ),
            HdDerivedAddressInfo(
                address = hist2,
                roleLabel = "HD Staking Change Output",
                liquidBalanceMl = 0.0,
                txCount = 2,
                hopDepth = 1,
                discoveryDirection = "DOWNSTREAM CHILD"
            ),
            HdDerivedAddressInfo(
                address = hist3,
                roleLabel = "HD Staking Change Output",
                liquidBalanceMl = 0.0,
                txCount = 2,
                hopDepth = 1,
                discoveryDirection = "DOWNSTREAM CHILD"
            )
        )

        val walletSummary = WalletSummary(
            address = seedAddr,
            nickname = "Tracked Whale Wallet",
            liquidBalanceMl = 179378.19869585454,
            stakedBalanceMl = 5137939.305463399,
            lockedBalanceMl = 0.0,
            totalControlledMl = 179378.19869585454 + 5137939.305463399,
            derivedAddressCount = derivedNodes.size,
            derivedAddresses = derivedNodes,
            isAuthoritativeLiveScan = true
        )

        composeTestRule.setContent {
            MyApplicationTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    WalletLiveFlowTrackerCard(
                        wallet = walletSummary,
                        currentPriceUsd = 0.08,
                        isStreaming = false,
                        onSelectCounterpartyWallet = {},
                        onToggleSaveWallet = {},
                        focusedSection = -1
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("wallet_per_address_liquid_breakdown")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("liquid_breakdown_row_1")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("liquid_breakdown_row_2")
            .performScrollTo()
            .assertIsDisplayed()
        assertTrue(
            composeTestRule.onAllNodesWithText("179,358.74 ML", substring = true, useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        )
        assertTrue(
            composeTestRule.onAllNodesWithText("19.458696 ML", substring = true, useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        )

        // By default (> 4 derived nodes with 0 ML historical nodes), ACTIVE BALANCE (2) filter is selected
        composeTestRule.onNodeWithTag("hd_cluster_active_only_chip")
            .performScrollTo()
            .assertTextContains("ACTIVE BALANCE (2)", substring = true)
        composeTestRule.onNodeWithTag("hd_cluster_all_nodes_chip")
            .performScrollTo()
            .assertTextContains("ALL HD ADDRS (5)", substring = true)

        // Tapping ALL HD ADDRS (5) reveals the historical 0 ML change nodes
        composeTestRule.onNodeWithTag("hd_cluster_all_nodes_chip")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        assertTrue(
            "Expected historical 0 ML address to appear when ALL HD ADDRS is selected",
            composeTestRule.onAllNodesWithText(hist1, substring = true, useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        )
    }
}



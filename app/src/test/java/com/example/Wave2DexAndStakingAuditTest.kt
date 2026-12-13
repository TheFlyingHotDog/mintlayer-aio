package com.example

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.example.data.model.AtomicSwapOrder
import com.example.data.model.MintlayerBech32mCodec
import com.example.data.model.MintlayerStakingMath
import com.example.data.model.PoolFilterStatus
import com.example.data.model.PoolSortOption
import com.example.data.model.StakingPoolLeaderboardEntry
import com.example.data.model.filterAndSortPools
import com.example.data.remote.MintlayerApiV2Client
import com.example.data.repository.MintlayerRepository
import com.example.ui.components.ActiveStakingPositionsCard
import com.example.ui.dialogs.ActiveTradeSheetRequest
import com.example.ui.dialogs.TradeActionBottomSheet
import com.example.ui.theme.MyApplicationTheme
import com.example.wallet.DelegationWithdrawInputSpec
import com.example.wallet.DerivedAccountKeyMaterial
import com.example.wallet.DerivedHdAddressState
import com.example.wallet.DexOrderActionKind
import com.example.wallet.HdChainType
import com.example.wallet.MintlayerCryptoEngine
import com.example.wallet.MintlayerDexTransactionBuilder
import com.example.wallet.MintlayerStakingTransactionBuilder
import com.example.wallet.NonCustodialVaultProfile
import com.example.wallet.NonCustodialWalletSnapshot
import com.example.wallet.OrderActionInputSpec
import com.example.wallet.SignedTransferTransactionResult
import com.example.wallet.SpendableUtxoInputSpec
import com.example.wallet.TransferOutputSpec
import com.example.wallet.WalletDelegationPosition
import com.example.wallet.WalletDexLockedOrder
import java.math.BigInteger
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class Wave2DexAndStakingAuditTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun deterministicBech32m(hrp: String, seed: Int): String {
        val payload = ByteArray(32)
        payload[0] = 0x01
        payload[1] = (seed and 0xFF).toByte()
        for (i in 2 until 32) payload[i] = ((seed * 37 + i * 19) and 0xFF).toByte()
        return MintlayerBech32mCodec.encode(hrp, payload)
    }

    private fun deterministicMtc(branch: Int, index: Int): String {
        val payload = ByteArray(21)
        payload[0] = 0x01
        payload[1] = branch.toByte()
        payload[2] = index.toByte()
        for (i in 3 until 21) payload[i] = ((branch * 31 + index * 17 + i) and 0xFF).toByte()
        return MintlayerBech32mCodec.encode("mtc", payload)
    }

    private val receiveAddr0 = deterministicMtc(0, 0)
    private val receiveAddr1 = deterministicMtc(0, 1)
    private val changeAddr0 = deterministicMtc(1, 0)
    private val goldTokenId = deterministicBech32m("mmltk", 11)
    private val usdcTokenId = deterministicBech32m("mmltk", 22)
    private val orderIdTokenPair = deterministicBech32m("mordr", 31)
    private val poolIdActive = deterministicBech32m("mpool", 41)
    private val poolIdDecommFlag = deterministicBech32m("mpool", 42)
    private val poolIdZeroPledge = deterministicBech32m("mpool", 43)
    private val poolIdUnreachable = deterministicBech32m("mpool", 44)
    private val delegationIdLive = deterministicBech32m("mdelg", 51)
    private val delegationIdPredicted = deterministicBech32m("mdelg", 52)

    private val fakeCryptoEngine = object : MintlayerCryptoEngine {
        override fun deriveMainnetAccount(mnemonic: String, passphrase: String?): DerivedAccountKeyMaterial =
            DerivedAccountKeyMaterial(ByteArray(32) { 1 }, ByteArray(33) { 2 }, receiveAddr0)

        override fun deriveReceivingAddress(accountPubKeyBlob: ByteArray, index: Int): String =
            deterministicMtc(0, index)

        override fun deriveChangeAddress(accountPubKeyBlob: ByteArray, index: Int): String =
            deterministicMtc(1, index)

        override fun stakingMaturityBlockCount(blockHeight: Long): Long = 7_200L

        override fun predictDelegationId(inputs: List<SpendableUtxoInputSpec>): String = delegationIdPredicted

        override fun estimateTransferSizeBytes(
            inputs: List<SpendableUtxoInputSpec>,
            outputs: List<TransferOutputSpec>
        ): Long = 220L + inputs.size * 110L + outputs.size * 48L

        override fun estimateStakingWithdrawSizeBytes(
            withdrawInput: DelegationWithdrawInputSpec,
            extraCoinInputs: List<SpendableUtxoInputSpec>,
            outputs: List<TransferOutputSpec>
        ): Long = 260L + extraCoinInputs.size * 110L + outputs.size * 52L

        override fun estimateOrderActionSizeBytes(
            orderInput: OrderActionInputSpec,
            utxoInputs: List<SpendableUtxoInputSpec>,
            outputs: List<TransferOutputSpec>,
            inclusionBlockHeight: Long
        ): Long = 280L + utxoInputs.size * 110L + outputs.size * 52L

        override fun buildAndSignTransfer(
            mnemonic: String,
            passphrase: String?,
            inputs: List<SpendableUtxoInputSpec>,
            outputs: List<TransferOutputSpec>,
            inclusionBlockHeight: Long
        ): SignedTransferTransactionResult = SignedTransferTransactionResult(
            txId = "aa".repeat(32),
            signedTxHex = "cafe".repeat(32),
            estimatedSizeBytes = estimateTransferSizeBytes(inputs, outputs),
            predictedDelegationId = delegationIdPredicted
        )

        override fun buildAndSignDelegationWithdraw(
            mnemonic: String,
            passphrase: String?,
            withdrawInput: DelegationWithdrawInputSpec,
            extraCoinInputs: List<SpendableUtxoInputSpec>,
            outputs: List<TransferOutputSpec>,
            inclusionBlockHeight: Long
        ): SignedTransferTransactionResult = SignedTransferTransactionResult(
            txId = "bb".repeat(32),
            signedTxHex = "beef".repeat(32),
            estimatedSizeBytes = estimateStakingWithdrawSizeBytes(withdrawInput, extraCoinInputs, outputs)
        )
    }

    private fun buildMockApiClient(handler: (String) -> Pair<Int, String>): MintlayerApiV2Client {
        val mockHttp = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val path = req.url.encodedPath
                val (code, body) = handler(path)
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message(if (code in 200..299) "OK" else "ERR")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()
        return MintlayerApiV2Client(httpClient = mockHttp)
    }

    private fun buildWalletSnapshot(
        mlAtoms: BigInteger = BigInteger("500000000000000"), // 5,000 ML
        usdcAtoms: BigInteger = BigInteger("200000000") // 200 USDC (6 decimals)
    ): NonCustodialWalletSnapshot {
        val mlUtxo = SpendableUtxoInputSpec(
            sourceIdHex = "11".repeat(32),
            outputIndex = 0,
            isBlockReward = false,
            ownerAddress = receiveAddr0,
            chainType = HdChainType.EXTERNAL,
            keyIndex = 0,
            coinAtoms = mlAtoms
        )
        val usdcUtxo = SpendableUtxoInputSpec(
            sourceIdHex = "22".repeat(32),
            outputIndex = 1,
            isBlockReward = false,
            ownerAddress = receiveAddr0,
            chainType = HdChainType.EXTERNAL,
            keyIndex = 0,
            coinAtoms = BigInteger.ZERO,
            tokenId = usdcTokenId,
            tokenAtoms = usdcAtoms
        )
        return NonCustodialWalletSnapshot(
            primaryReceiveAddress = receiveAddr0,
            nextUnusedReceiveAddress = receiveAddr1,
            nextUnusedReceiveIndex = 1,
            nextUnusedChangeAddress = changeAddr0,
            nextUnusedChangeIndex = 0,
            chainTipHeight = 450_000L,
            spendableMlAtoms = mlAtoms,
            stakedMlAtoms = BigInteger("25000000000000"), // 250 ML
            unbondingLockedMlAtoms = BigInteger.ZERO,
            dexLockedMlAtoms = BigInteger.ZERO,
            spendableUtxos = listOf(mlUtxo, usdcUtxo),
            derivedAddresses = listOf(
                DerivedHdAddressState(receiveAddr0, HdChainType.EXTERNAL, 0, liquidAtoms = mlAtoms, txHistoryIds = listOf("11".repeat(32))),
                DerivedHdAddressState(receiveAddr1, HdChainType.EXTERNAL, 1),
                DerivedHdAddressState(changeAddr0, HdChainType.CHANGE, 0)
            ),
            delegations = listOf(
                WalletDelegationPosition(
                    delegationId = delegationIdLive,
                    poolId = poolIdActive,
                    spendDestination = receiveAddr0,
                    balanceAtoms = BigInteger("25000000000000"), // 250 ML
                    nextNonce = 0L
                )
            ),
            unbondingLocks = emptyList(),
            dexLockedOrders = listOf(
                WalletDexLockedOrder(
                    orderId = orderIdTokenPair,
                    concludeDestination = receiveAddr0,
                    lockedMlAtoms = BigInteger.ZERO,
                    giveTokenId = goldTokenId,
                    giveSymbol = "GOLD",
                    giveDecimals = 8,
                    initiallyGivenAtoms = BigInteger("1000000000"), // 10 GOLD
                    remainingGiveAtoms = BigInteger("1000000000"),
                    askTokenId = usdcTokenId,
                    askSymbol = "USDC",
                    askDecimals = 6,
                    initiallyAskedAtoms = BigInteger("100000000"), // 100 USDC
                    remainingAskAtoms = BigInteger("100000000"),
                    nextNonce = 0L
                )
            ),
            tokenHoldings = emptyList(),
            mergedTransactionIds = listOf("11".repeat(32))
        )
    }

    // ───────────────────────────────────────────────────────────────────────────
    // P1-7: DEX Dual-Token Decimal Scaling & Fail-Closed Live Order Verification
    // ───────────────────────────────────────────────────────────────────────────

    @Test
    fun `P1-7 token-to-token FillOrder scales give 8 decimals and ask 6 decimals independently offline`() = runTest {
        val builder = MintlayerDexTransactionBuilder(cryptoEngine = fakeCryptoEngine, apiClient = null)
        val snap = buildWalletSnapshot()
        // Intentionally set counterTokenDecimals = 8 (GOLD) while askTokenDecimals = 6 (USDC)
        val tokenPairOrder = AtomicSwapOrder(
            id = "api_order_$orderIdTokenPair",
            orderIdBech32 = orderIdTokenPair,
            direction = "GOLD -> USDC",
            mlAmount = 0.0,
            htlcState = "OPEN",
            makerWallet = receiveAddr0,
            giveAssetSymbol = "GOLD",
            giveTokenId = goldTokenId,
            giveAmount = 10.0,
            initiallyGivenAmount = 10.0,
            askAssetSymbol = "USDC",
            askTokenId = usdcTokenId,
            askAmount = 100.0,
            initiallyAskedAmount = 100.0,
            counterTokenSymbol = "GOLD",
            counterTokenId = goldTokenId,
            counterTokenDecimals = 8,
            giveTokenDecimals = 8,
            askTokenDecimals = 6
        )

        val fillRes = builder.prepareFillOrder(
            snapshot = snap,
            order = tokenPairOrder,
            fillAmountInAskAtoms = BigInteger("50000000"), // 50.000000 USDC (6 dec)
            receiveDestination = receiveAddr1,
            feeRateOverrideAtomsPerKb = BigInteger("100000000000")
        )
        assertTrue("Token-to-token FillOrder must succeed: ${fillRes.exceptionOrNull()}", fillRes.isSuccess)
        val plan = fillRes.getOrThrow()
        assertEquals(DexOrderActionKind.FILL_ORDER, plan.actionKind)
        assertEquals(8, plan.giveAsset.decimals)
        assertEquals(6, plan.askAsset.decimals)
        assertEquals(BigInteger("500000000"), plan.receiveAmountAtoms) // Exact 5.0 GOLD (8 dec)
        assertEquals(BigInteger("150000000"), plan.tokenChangeAtoms) // 200 - 50 = 150 USDC (6 dec)
        assertEquals("1 GOLD = 10 USDC", plan.exchangeRateLabel)
    }

    @Test
    fun `P1-7 online FillOrder resolves independent give and ask token metadata from API v2`() = runTest {
        val apiClient = buildMockApiClient { path ->
            when {
                path.endsWith("/order/$orderIdTokenPair") -> 200 to """
                    {
                      "conclude_destination": "$receiveAddr0",
                      "give_currency": { "type": "Token", "token_id": "$goldTokenId" },
                      "ask_currency": { "type": "Token", "token_id": "$usdcTokenId" },
                      "initially_given": { "decimal": "10" },
                      "give_balance": { "decimal": "10" },
                      "initially_asked": { "decimal": "100" },
                      "ask_balance": { "decimal": "100" },
                      "next_nonce": 4,
                      "is_frozen": false
                    }
                """.trimIndent()
                path.endsWith("/token/$goldTokenId") -> 200 to """
                    { "token_ticker": { "string": "GOLD" }, "number_of_decimals": 8 }
                """.trimIndent()
                path.endsWith("/token/$usdcTokenId") -> 200 to """
                    { "token_ticker": { "string": "USDC" }, "number_of_decimals": 6 }
                """.trimIndent()
                else -> 404 to "{}"
            }
        }
        val builder = MintlayerDexTransactionBuilder(cryptoEngine = fakeCryptoEngine, apiClient = apiClient)
        val snap = buildWalletSnapshot()
        // Fallback carries wrong/default 11 decimals — live /token/{id} metadata must override both sides
        val staleOrder = AtomicSwapOrder(
            id = "api_order_$orderIdTokenPair",
            orderIdBech32 = orderIdTokenPair,
            direction = "GOLD -> USDC",
            mlAmount = 0.0,
            htlcState = "OPEN",
            makerWallet = receiveAddr0,
            giveAssetSymbol = "GOLD",
            giveTokenId = goldTokenId,
            giveAmount = 10.0,
            askAssetSymbol = "USDC",
            askTokenId = usdcTokenId,
            askAmount = 100.0,
            counterTokenDecimals = 11
        )

        val fillRes = builder.prepareFillOrder(
            snapshot = snap,
            order = staleOrder,
            fillAmountInAskAtoms = BigInteger("25000000"), // 25 USDC (6 dec)
            receiveDestination = receiveAddr1,
            feeRateOverrideAtomsPerKb = BigInteger("100000000000")
        )
        assertTrue("Online token-to-token FillOrder should succeed: ${fillRes.exceptionOrNull()}", fillRes.isSuccess)
        val plan = fillRes.getOrThrow()
        assertEquals(8, plan.giveAsset.decimals)
        assertEquals(6, plan.askAsset.decimals)
        assertEquals(BigInteger("250000000"), plan.receiveAmountAtoms) // 2.5 GOLD (8 dec)
        assertEquals(4L, (plan.orderInput as OrderActionInputSpec.FillOrder).nonce)
    }

    @Test
    fun `P1-7 FillOrder and ConcludeOrder fail closed when online API cannot verify live order state or nonce`() = runTest {
        val failingApiClient = buildMockApiClient { 500 to """{"error":"upstream timeout"}""" }
        val builder = MintlayerDexTransactionBuilder(cryptoEngine = fakeCryptoEngine, apiClient = failingApiClient)
        val snap = buildWalletSnapshot()
        val order = AtomicSwapOrder(
            id = "api_order_$orderIdTokenPair",
            orderIdBech32 = orderIdTokenPair,
            direction = "GOLD -> USDC",
            mlAmount = 0.0,
            htlcState = "OPEN",
            makerWallet = receiveAddr0,
            giveAssetSymbol = "GOLD",
            giveTokenId = goldTokenId,
            giveAmount = 10.0,
            askAssetSymbol = "USDC",
            askTokenId = usdcTokenId,
            askAmount = 100.0,
            giveTokenDecimals = 8,
            askTokenDecimals = 6
        )

        val fillRes = builder.prepareFillOrder(
            snapshot = snap,
            order = order,
            fillAmountInAskAtoms = BigInteger("10000000"),
            receiveDestination = receiveAddr1,
            feeRateOverrideAtomsPerKb = BigInteger("100000000000")
        )
        assertTrue("FillOrder MUST fail closed when live order fetch fails", fillRes.isFailure)
        assertTrue(fillRes.exceptionOrNull()?.message.orEmpty().contains("live", ignoreCase = true))

        val concludeRes = builder.prepareConcludeOrder(
            snapshot = snap,
            ownOrder = snap.dexLockedOrders.first(),
            reclaimDestination = receiveAddr1,
            feeRateOverrideAtomsPerKb = BigInteger("100000000000")
        )
        assertTrue("ConcludeOrder MUST fail closed when live order fetch fails", concludeRes.isFailure)
        assertTrue(concludeRes.exceptionOrNull()?.message.orEmpty().contains("live", ignoreCase = true))

        // Frozen order must also be rejected on FillOrder
        val frozenClient = buildMockApiClient { path ->
            if (path.endsWith("/order/$orderIdTokenPair")) {
                200 to """{"is_frozen": true, "next_nonce": 2}"""
            } else {
                404 to "{}"
            }
        }
        val frozenBuilder = MintlayerDexTransactionBuilder(cryptoEngine = fakeCryptoEngine, apiClient = frozenClient)
        val frozenFill = frozenBuilder.prepareFillOrder(
            snapshot = snap,
            order = order,
            fillAmountInAskAtoms = BigInteger("10000000"),
            receiveDestination = receiveAddr1,
            feeRateOverrideAtomsPerKb = BigInteger("100000000000")
        )
        assertTrue("Frozen order MUST fail closed", frozenFill.isFailure)
        assertTrue(frozenFill.exceptionOrNull()?.message.orEmpty().contains("frozen", ignoreCase = true))

        // Live order response missing next_nonce/nonce must also fail closed on both FillOrder and ConcludeOrder
        val missingNonceClient = buildMockApiClient { path ->
            if (path.endsWith("/order/$orderIdTokenPair")) {
                200 to """
                    {
                      "conclude_destination": "$receiveAddr0",
                      "give_currency": { "type": "Token", "token_id": "$goldTokenId" },
                      "ask_currency": { "type": "Token", "token_id": "$usdcTokenId" },
                      "initially_given": { "atoms": "1000000000" },
                      "give_balance": { "atoms": "1000000000" },
                      "initially_asked": { "atoms": "100000000" },
                      "ask_balance": { "atoms": "100000000" },
                      "is_frozen": false
                    }
                """.trimIndent()
            } else {
                404 to "{}"
            }
        }
        val missingNonceBuilder = MintlayerDexTransactionBuilder(cryptoEngine = fakeCryptoEngine, apiClient = missingNonceClient)
        // Pre-Orders-V1 height (< 411,800): missing nonce MUST fail closed on both FillOrder and ConcludeOrder
        val preV1Snap = snap.copy(chainTipHeight = 400_000L)
        val noNonceFillPreV1 = missingNonceBuilder.prepareFillOrder(
            snapshot = preV1Snap,
            order = order,
            fillAmountInAskAtoms = BigInteger("10000000"),
            receiveDestination = receiveAddr1,
            feeRateOverrideAtomsPerKb = BigInteger("100000000000")
        )
        assertTrue("Missing nonce MUST fail closed on pre-V1 FillOrder", noNonceFillPreV1.isFailure)
        assertTrue(noNonceFillPreV1.exceptionOrNull()?.message.orEmpty().contains("nonce", ignoreCase = true))

        val noNonceConcludePreV1 = missingNonceBuilder.prepareConcludeOrder(
            snapshot = preV1Snap,
            ownOrder = preV1Snap.dexLockedOrders.first(),
            reclaimDestination = receiveAddr1,
            feeRateOverrideAtomsPerKb = BigInteger("100000000000")
        )
        assertTrue("Missing nonce MUST fail closed on pre-V1 ConcludeOrder", noNonceConcludePreV1.isFailure)
        assertTrue(noNonceConcludePreV1.exceptionOrNull()?.message.orEmpty().contains("nonce", ignoreCase = true))

        // Orders V1 Mainnet height (>= 411,800): API v2 omits / returns nonce: null -> MUST succeed with nonce = 0L (P0-3)
        val v1Fill = missingNonceBuilder.prepareFillOrder(
            snapshot = snap,
            order = order,
            fillAmountInAskAtoms = BigInteger("10000000"),
            receiveDestination = receiveAddr1,
            feeRateOverrideAtomsPerKb = BigInteger("100000000000")
        )
        assertTrue("Orders V1 FillOrder with missing/null nonce MUST succeed: ${v1Fill.exceptionOrNull()}", v1Fill.isSuccess)
        assertEquals(0L, (v1Fill.getOrThrow().orderInput as OrderActionInputSpec.FillOrder).nonce)

        val v1Conclude = missingNonceBuilder.prepareConcludeOrder(
            snapshot = snap,
            ownOrder = snap.dexLockedOrders.first(),
            reclaimDestination = receiveAddr1,
            feeRateOverrideAtomsPerKb = BigInteger("100000000000")
        )
        assertTrue("Orders V1 ConcludeOrder with missing/null nonce MUST succeed: ${v1Conclude.exceptionOrNull()}", v1Conclude.isSuccess)
        assertEquals(0L, (v1Conclude.getOrThrow().orderInput as OrderActionInputSpec.ConcludeOrder).nonce)
    }

    @Test
    fun `P1-7 TradeActionBottomSheet FillDexOrder parses ask atoms using askTokenDecimals not counterTokenDecimals`() {
        val snap = buildWalletSnapshot()
        val tokenPairOrder = AtomicSwapOrder(
            id = "api_order_$orderIdTokenPair",
            orderIdBech32 = orderIdTokenPair,
            direction = "GOLD -> USDC",
            mlAmount = 0.0,
            htlcState = "OPEN",
            makerWallet = receiveAddr0,
            giveAssetSymbol = "GOLD",
            giveTokenId = goldTokenId,
            giveAmount = 10.0,
            initiallyGivenAmount = 10.0,
            askAssetSymbol = "USDC",
            askTokenId = usdcTokenId,
            askAmount = 100.0,
            initiallyAskedAmount = 100.0,
            counterTokenSymbol = "GOLD",
            counterTokenId = goldTokenId,
            counterTokenDecimals = 8, // deliberately differs from askTokenDecimals (6)
            giveTokenDecimals = 8,
            askTokenDecimals = 6
        )

        var capturedFillAtoms: BigInteger? = null
        composeTestRule.setContent {
            MyApplicationTheme {
                TradeActionBottomSheet(
                    request = ActiveTradeSheetRequest.FillDexOrder(tokenPairOrder),
                    snapshot = snap,
                    bridgeFees = emptyList(),
                    spotPriceUsd = 0.05,
                    onDismiss = {},
                    onPrepareCreateOrder = { _, _, _, _, _, _ -> },
                    onPrepareFillOrder = { _, fillAtoms, _, cb ->
                        capturedFillAtoms = fillAtoms
                        cb(Result.failure(IllegalStateException("captured")))
                    },
                    onPrepareConcludeOrder = { _, _, _ -> },
                    onSignAndBroadcastDex = { _, _ -> },
                    onPrepareInitiateHtlc = { _, _, _, _, _, _, _ -> },
                    onPrepareClaimHtlc = { _, _, _, _ -> },
                    onPrepareRefundHtlc = { _, _, _ -> },
                    onSignAndBroadcastHtlc = { _, _ -> },
                    onPrepareBridge = { _, _, _, _, _, _, _ -> },
                    onExecuteBridge = { _, _ -> },
                    onInspectBroadcastTx = {}
                )
            }
        }

        // Click 50% fill button (50 USDC) and trigger prepare/review
        composeTestRule.onNodeWithText("50%").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("trade_prepare_btn").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        assertNotNull("FillOrder prepare callback should have been invoked", capturedFillAtoms)
        assertEquals(
            "50 USDC MUST serialize with 6 askTokenDecimals (50_000_000), not 8 counterTokenDecimals (5_000_000_000)",
            BigInteger("50000000"),
            capturedFillAtoms
        )
    }

    // ───────────────────────────────────────────────────────────────────────────
    // P1-9: Staking Fail-Closed Live Decommissioned Pool & Nonce/Balance Checks
    // ───────────────────────────────────────────────────────────────────────────

    @Test
    fun `P1-9 CreateDelegation and DelegateStaking reject decommissioned, zero-pledge, and unreachable pools`() = runTest {
        val apiClient = buildMockApiClient { path ->
            when {
                path.endsWith("/pool/$poolIdActive") -> 200 to """
                    {
                      "pool_id": "$poolIdActive",
                      "decommissioned": false,
                      "staker_balance": { "atoms": "4000000000000000" },
                      "pledge": { "atoms": "4000000000000000" }
                    }
                """.trimIndent()
                path.endsWith("/pool/$poolIdDecommFlag") -> 200 to """
                    {
                      "pool_id": "$poolIdDecommFlag",
                      "decommissioned": true,
                      "staker_balance": { "atoms": "4000000000000000" }
                    }
                """.trimIndent()
                path.endsWith("/pool/$poolIdZeroPledge") -> 200 to """
                    {
                      "pool_id": "$poolIdZeroPledge",
                      "decommissioned": false,
                      "staker_balance": { "atoms": "0" },
                      "pledge": { "atoms": "4000000000000000" }
                    }
                """.trimIndent()
                path.endsWith("/pool/$poolIdUnreachable") -> 500 to """{"error":"node unavailable"}"""
                path.endsWith("/delegation/$delegationIdLive") -> 200 to """
                    {
                      "pool_id": "$poolIdZeroPledge",
                      "spend_destination": "$receiveAddr0",
                      "balance": { "atoms": "25000000000000" },
                      "next_nonce": 2
                    }
                """.trimIndent()
                else -> 404 to "{}"
            }
        }
        val builder = MintlayerStakingTransactionBuilder(cryptoEngine = fakeCryptoEngine, apiClient = apiClient)
        val snap = buildWalletSnapshot()
        val feeOverride = BigInteger("100000000000")
        val stakeAtoms = BigInteger("10000000000000") // 100 ML

        // 1. Active pool succeeds for CreateDelegation and DelegateStaking
        val createActive = builder.prepareCreateDelegation(snap, poolIdActive, "Active", receiveAddr0, feeOverride)
        assertTrue("Active pool CreateDelegation should succeed: ${createActive.exceptionOrNull()}", createActive.isSuccess)
        val stakeActive = builder.prepareDelegateStaking(snap, delegationIdLive, poolIdActive, "Active", stakeAtoms, feeOverride)
        assertTrue("Active pool DelegateStaking should succeed: ${stakeActive.exceptionOrNull()}", stakeActive.isSuccess)

        // 2. Explicit decommissioned=true pool MUST be rejected on both
        val createDecomm = builder.prepareCreateDelegation(snap, poolIdDecommFlag, "Decomm", receiveAddr0, feeOverride)
        assertTrue("Decommissioned pool CreateDelegation must fail", createDecomm.isFailure)
        assertTrue(createDecomm.exceptionOrNull()?.message.orEmpty().contains("decommissioned", ignoreCase = true))

        val stakeDecomm = builder.prepareDelegateStaking(snap, delegationIdLive, poolIdDecommFlag, "Decomm", stakeAtoms, feeOverride)
        assertTrue("Decommissioned pool DelegateStaking must fail", stakeDecomm.isFailure)
        assertTrue(stakeDecomm.exceptionOrNull()?.message.orEmpty().contains("decommissioned", ignoreCase = true))

        // 3. Zero-pledge (staker_balance=0) decommissioned pool MUST be rejected even when pledge > 0
        val createZeroPledge = builder.prepareCreateDelegation(snap, poolIdZeroPledge, "ZeroPledge", receiveAddr0, feeOverride)
        assertTrue("Zero-pledge pool CreateDelegation must fail", createZeroPledge.isFailure)
        assertTrue(createZeroPledge.exceptionOrNull()?.message.orEmpty().contains("0 ML", ignoreCase = true))

        val stakeZeroPledge = builder.prepareDelegateStaking(snap, delegationIdLive, poolIdZeroPledge, "ZeroPledge", stakeAtoms, feeOverride)
        assertTrue("Zero-pledge pool DelegateStaking must fail", stakeZeroPledge.isFailure)

        // 4. Blank poolId on DelegateStaking resolves pool_id from /delegation/{id} and rejects zero-pledge pool
        val stakeBlankPool = builder.prepareDelegateStaking(snap, delegationIdLive, "", "", stakeAtoms, feeOverride)
        assertTrue("Blank poolId DelegateStaking must resolve live pool_id and fail closed on decommissioned pool", stakeBlankPool.isFailure)

        // 5. Unreachable pool (HTTP 500) MUST fail closed on both
        val createOffline = builder.prepareCreateDelegation(snap, poolIdUnreachable, "Offline", receiveAddr0, feeOverride)
        assertTrue("Unreachable pool CreateDelegation must fail closed", createOffline.isFailure)
        val stakeOffline = builder.prepareDelegateStaking(snap, delegationIdLive, poolIdUnreachable, "Offline", stakeAtoms, feeOverride)
        assertTrue("Unreachable pool DelegateStaking must fail closed", stakeOffline.isFailure)
    }

    @Test
    fun `P1-9 WithdrawFromDelegation fails closed on API error and enforces live next_nonce and live balance`() = runTest {
        val snap = buildWalletSnapshot()
        val dlg = snap.delegations.first() // local snapshot claims 250 ML, nextNonce = 0
        val feeOverride = BigInteger("100000000000")

        // 1. API failure MUST fail closed (never sign with stale nextNonce = 0)
        val failingBuilder = MintlayerStakingTransactionBuilder(
            cryptoEngine = fakeCryptoEngine,
            apiClient = buildMockApiClient { 500 to """{"error":"down"}""" }
        )
        val failRes = failingBuilder.prepareWithdrawFromDelegation(
            snapshot = snap,
            delegation = dlg,
            poolName = "Active Pool",
            withdrawAmountAtoms = BigInteger("5000000000000"),
            recipientAddress = receiveAddr1,
            feeRateOverrideAtomsPerKb = feeOverride
        )
        assertTrue("Withdraw MUST fail closed when live delegation detail cannot be verified", failRes.isFailure)
        assertTrue(failRes.exceptionOrNull()?.message.orEmpty().contains("stale nonce", ignoreCase = true))

        // 2. Live delegation has next_nonce = 7 and balance = 100 ML (lower than stale snapshot 250 ML)
        val liveBuilder = MintlayerStakingTransactionBuilder(
            cryptoEngine = fakeCryptoEngine,
            apiClient = buildMockApiClient { path ->
                if (path.endsWith("/delegation/$delegationIdLive")) {
                    200 to """
                        {
                          "pool_id": "$poolIdActive",
                          "spend_destination": "$receiveAddr0",
                          "balance": { "atoms": "10000000000000" },
                          "next_nonce": 7
                        }
                    """.trimIndent()
                } else {
                    404 to "{}"
                }
            }
        )

        // Requesting 150 ML fails against live 100 ML balance even though snapshot showed 250 ML
        val overBalance = liveBuilder.prepareWithdrawFromDelegation(
            snapshot = snap,
            delegation = dlg,
            poolName = "Active Pool",
            withdrawAmountAtoms = BigInteger("15000000000000"),
            recipientAddress = receiveAddr1,
            feeRateOverrideAtomsPerKb = feeOverride
        )
        assertTrue("Withdraw exceeding live delegation balance must fail", overBalance.isFailure)

        // Requesting 80 ML succeeds and binds authoritative live next_nonce = 7
        val validWithdraw = liveBuilder.prepareWithdrawFromDelegation(
            snapshot = snap,
            delegation = dlg,
            poolName = "Active Pool",
            withdrawAmountAtoms = BigInteger("8000000000000"),
            recipientAddress = receiveAddr1,
            feeRateOverrideAtomsPerKb = feeOverride
        )
        assertTrue("Valid withdraw should succeed: ${validWithdraw.exceptionOrNull()}", validWithdraw.isSuccess)
        assertEquals(7L, validWithdraw.getOrThrow().withdrawInput?.nonce)
    }

    @Test
    fun `P1-9 ActiveStakingPositionsCard locks Stake Top-Up when pool status is unverified`() {
        val dlg = WalletDelegationPosition(
            delegationId = delegationIdLive,
            poolId = poolIdUnreachable,
            spendDestination = receiveAddr0,
            balanceAtoms = BigInteger("25000000000000"), // 250 ML
            nextNonce = 1L
        )
        val snap = buildWalletSnapshot().copy(delegations = listOf(dlg))
        val profile = NonCustodialVaultProfile(
            walletName = "Wave 2 Vault",
            primaryReceiveAddress = receiveAddr0,
            accountPubKeyHex = "02".repeat(33),
            wordCount = 24,
            hasPassphrase = false,
            createdAtMs = 1_700_000_000_000L,
            backupVerified = true
        )
        var withdrawClicked = false

        composeTestRule.setContent {
            MyApplicationTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    ActiveStakingPositionsCard(
                        profile = profile,
                        snapshot = snap,
                        pools = emptyList(), // Pool missing -> unverified status
                        spotPriceUsd = 0.05,
                        isSyncingPools = false,
                        onStakeTopUp = { _, _ -> },
                        onWithdrawDelegation = { _, _ -> withdrawClicked = true }
                    )
                }
            }
        }

        // Top-up button MUST NOT be rendered when pool status is unknown/unverified
        assertEquals(
            "STAKE / TOP-UP must be locked when pool status is unverified",
            0,
            composeTestRule.onAllNodesWithTag("stake_topup_btn_$delegationIdLive").fetchSemanticsNodes().size
        )
        // Unverified warning banner MUST be shown
        composeTestRule.onNodeWithTag("delegation_unverified_pool_banner_$delegationIdLive")
            .performScrollTo()
            .assertIsDisplayed()
        // Withdrawal remains available so user can always unbond/recover funds
        composeTestRule.onNodeWithTag("withdraw_dlg_btn_$delegationIdLive")
            .performScrollTo()
            .performClick()
        assertTrue("Withdrawal must remain enabled even when pool status is unverified", withdrawClicked)
    }

    // ───────────────────────────────────────────────────────────────────────────
    // P1-10: Predatory Staking Pool APY Math, Margin Clamping & Pool Ranking
    // ───────────────────────────────────────────────────────────────────────────

    @Test
    fun `P1-10 MintlayerStakingMath reflects sequential cost_per_block deduction and blocks predatory labels`() {
        // Year 3 default era (113 ML/block, 200M ML fallback stake): 0 cost, 0% margin -> 14.8482% APY, OPTIMAL YIELD
        val expectedYear3GrossApy = ((113.0 * 262_800.0) / 200_000_000.0) * 100.0
        assertEquals(expectedYear3GrossApy, MintlayerStakingMath.computePoolEffectiveApyPercent(0.0, 0.0), 0.001)
        assertEquals(
            "OPTIMAL YIELD",
            MintlayerStakingMath.resolvePoolStatusLabel(40_000.0, 0.0, 10.0, false, costPerBlockMl = 0.0)
        )

        // Normal pool in Year 3: 10 ML cost, 5% margin -> gross * (103/113) * 0.95
        val expectedNormalYear3 = expectedYear3GrossApy * ((113.0 - 10.0) / 113.0) * 0.95
        assertEquals(expectedNormalYear3, MintlayerStakingMath.computePoolEffectiveApyPercent(5.0, 10.0), 0.001)

        // Explicit Year-1 subsidy (202 ML/block) with 200M fallback -> 200 ML/block predatory cost leaves 2/202, HIGH COST
        val year1GrossApy = MintlayerStakingMath.computeGrossNetworkApyPercent(blockSubsidyMl = 202.0)
        val predatory200Year1Apy = MintlayerStakingMath.computePoolEffectiveApyPercent(
            marginPercent = 0.0,
            costPerBlockMl = 200.0,
            blockSubsidyMl = 202.0
        )
        assertEquals(year1GrossApy * (2.0 / 202.0), predatory200Year1Apy, 0.001)
        assertEquals(
            "HIGH COST",
            MintlayerStakingMath.resolvePoolStatusLabel(
                1_000_000.0,
                0.0,
                10.0,
                false,
                costPerBlockMl = 200.0,
                blockSubsidyMl = 202.0
            )
        )

        // Year 3 predatory high-cost pool: 100 ML/block cost (> 50% of 113 ML) -> HIGH COST (never OPTIMAL YIELD)
        assertEquals(
            "HIGH COST",
            MintlayerStakingMath.resolvePoolStatusLabel(1_000_000.0, 0.0, 10.0, false, costPerBlockMl = 100.0)
        )

        // Full-extraction 113 ML/block (Year 3) or 500 ML/block cost -> 0.0% APY, ZERO YIELD
        assertEquals(0.0, MintlayerStakingMath.computePoolEffectiveApyPercent(0.0, 113.0), 0.0001)
        assertEquals(0.0, MintlayerStakingMath.computePoolEffectiveApyPercent(0.0, 500.0), 0.0001)
        assertEquals(
            "ZERO YIELD",
            MintlayerStakingMath.resolvePoolStatusLabel(40_000.0, 0.0, 5.0, false, costPerBlockMl = 113.0)
        )
        assertEquals(
            "ZERO YIELD",
            MintlayerStakingMath.resolvePoolStatusLabel(40_000.0, 100.0, 5.0, false, costPerBlockMl = 0.0)
        )

        // Era subsidy schedule helper (Year 1 = 202, Year 2 = 151, Year 3 = 113, Year 4 = 85)
        assertEquals(202.0, MintlayerStakingMath.blockSubsidyMlForHeight(0L), 0.001)
        assertEquals(202.0, MintlayerStakingMath.blockSubsidyMlForHeight(100_000L), 0.001)
        assertEquals(151.0, MintlayerStakingMath.blockSubsidyMlForHeight(262_800L), 0.001)
        assertEquals(113.0, MintlayerStakingMath.blockSubsidyMlForHeight(525_600L), 0.001)
        assertEquals(85.0, MintlayerStakingMath.blockSubsidyMlForHeight(788_400L), 0.001)
    }

    @Test
    fun `P1-10 parseMarginPercent clamps percent-suffixed and per-thousand inputs to 0 through 100`() {
        assertEquals(100.0, MintlayerRepository.parseMarginPercent("150%"), 0.0001)
        assertEquals(0.0, MintlayerRepository.parseMarginPercent("-5%"), 0.0001)
        assertEquals(0.0, MintlayerRepository.parseMarginPercent("NaN%"), 0.0001)
        assertEquals(5.5, MintlayerRepository.parseMarginPercent("5.5%"), 0.0001)
        assertEquals(2.5, MintlayerRepository.parseMarginPercent("25"), 0.0001)
        assertEquals(100.0, MintlayerRepository.parseMarginPercent("1500"), 0.0001)
        assertEquals(0.0, MintlayerRepository.parseMarginPercent("-20"), 0.0001)
    }

    @Test
    fun `P1-10 zero-yield predatory pools rank below positive-yield pools in NET_APY and LOWEST_MARGIN`() {
        val predatoryZeroYield = StakingPoolLeaderboardEntry(
            rank = 1,
            poolId = poolIdDecommFlag,
            poolName = "Predatory 0% Margin / 250 ML Cost Pool",
            operatorAddress = receiveAddr0,
            totalStakedMl = 10_000_000.0,
            operatorPledgeMl = 1_000_000.0,
            marginPercent = 0.0,
            effectiveApyPercent = MintlayerStakingMath.computePoolEffectiveApyPercent(0.0, 250.0),
            saturationPercent = 50.0,
            delegatorCount = 12,
            statusLabel = MintlayerStakingMath.resolvePoolStatusLabel(1_000_000.0, 0.0, 50.0, false, costPerBlockMl = 250.0),
            costPerBlockMl = 250.0,
            isDecommissioned = false
        )
        val honestPool = StakingPoolLeaderboardEntry(
            rank = 2,
            poolId = poolIdActive,
            poolName = "Honest 5% Margin / 0 ML Cost Pool",
            operatorAddress = receiveAddr1,
            totalStakedMl = 100_000.0,
            operatorPledgeMl = 40_000.0,
            marginPercent = 5.0,
            effectiveApyPercent = MintlayerStakingMath.computePoolEffectiveApyPercent(5.0, 0.0),
            saturationPercent = 0.5,
            delegatorCount = 30,
            statusLabel = MintlayerStakingMath.resolvePoolStatusLabel(40_000.0, 5.0, 0.5, false, costPerBlockMl = 0.0),
            costPerBlockMl = 0.0,
            isDecommissioned = false
        )

        assertEquals(0.0, predatoryZeroYield.effectiveApyPercent, 0.0001)
        assertEquals("ZERO YIELD", predatoryZeroYield.statusLabel)

        val byApy = listOf(predatoryZeroYield, honestPool).filterAndSortPools(
            query = "",
            statusFilter = PoolFilterStatus.ALL,
            sortOption = PoolSortOption.NET_APY
        )
        assertEquals("Honest yielding pool must rank #1 in NET_APY", poolIdActive, byApy.first().poolId)

        val byLowestMargin = listOf(predatoryZeroYield, honestPool).filterAndSortPools(
            query = "",
            statusFilter = PoolFilterStatus.ALL,
            sortOption = PoolSortOption.LOWEST_MARGIN
        )
        assertEquals(
            "Zero-yield predatory 0%-margin pool must rank below positive-yield pool even in LOWEST_MARGIN",
            poolIdActive,
            byLowestMargin.first().poolId
        )
    }
}

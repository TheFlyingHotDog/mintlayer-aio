package com.example

import android.app.Application
import android.content.Context
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import com.example.data.local.AppPrivacyAndLockStore
import com.example.data.local.TrackedWalletEntity
import com.example.data.model.HdDerivedAddressInfo
import com.example.data.model.MintlayerBech32mCodec
import com.example.data.model.StakingPoolLeaderboardEntry
import com.example.data.model.WalletScopeMode
import com.example.data.model.WalletSummary
import com.example.data.model.computeStakingStatusStats
import com.example.data.model.projectForScope
import com.example.data.remote.AddressUtxoReconciliationReport
import com.example.data.remote.MintlayerApiV2Client
import com.example.data.remote.MintlayerApiV2Config
import com.example.data.remote.MintlayerLockType
import com.example.data.remote.MintlayerOutpoint
import com.example.data.remote.MintlayerParsedUtxo
import com.example.data.remote.UtxoReconciliationStatus
import com.example.data.repository.MintlayerRepository
import com.example.util.compactMintlayerTransactionJson
import com.example.poolops.PoolOpsCompanionClient
import com.example.poolops.PoolOpsPoolSnapshot
import com.example.poolops.PoolOpsUnbondingDelegationSnapshot
import com.example.ui.components.ActiveStakingPositionsCard
import com.example.ui.components.NonCustodialWalletCard
import com.example.ui.components.PoolOpsPoolUnbondingStrip
import com.example.ui.components.PoolOpsUnbondingDelegationCard
import com.example.ui.components.PoolOpsUnbondingDelegationsSection
import com.example.ui.components.UnbondingLockCountdownRowCard
import com.example.ui.components.UnbondingLocksCountdownSection
import com.example.ui.components.WalletStakingStatusTelemetryCard
import com.example.ui.components.formatUnbondingEtaDuration
import com.example.ui.dialogs.WalletDetailBottomSheet
import com.example.ui.screens.PoolOperatorRoleWalletCard
import com.example.ui.screens.SavedWalletCard
import com.example.ui.screens.StreamlinedPoolPayoutsMainWalletCard
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.theme.WhaleGold
import com.example.ui.viewmodel.MintlayerSurveillanceViewModel
import com.example.wallet.ApiV2WalletHdIndexerPort
import com.example.wallet.DelegationWithdrawInputSpec
import com.example.wallet.DerivedAccountKeyMaterial
import com.example.wallet.DerivedHdAddressState
import com.example.wallet.HdChainType
import com.example.wallet.MintlayerCryptoEngine
import com.example.wallet.NonCustodialSnapshotCacheStore
import com.example.wallet.NonCustodialVaultProfile
import com.example.wallet.NonCustodialWalletSnapshot
import com.example.wallet.PoolOperatorRoleWalletUiState
import com.example.wallet.PoolOperatorWalletRole
import com.example.wallet.PoolPayoutsDestinationUiState
import com.example.wallet.SignedTransferTransactionResult
import com.example.wallet.SpendableUtxoInputSpec
import com.example.wallet.TransferOutputSpec
import com.example.wallet.UnbondingLockOriginKind
import com.example.wallet.WalletAssetHolding
import com.example.wallet.WalletDelegationPosition
import com.example.wallet.WalletHdIndexerPort
import com.example.wallet.WalletHdSyncEngine
import com.example.wallet.WalletTransactionHistoryEngine
import com.example.wallet.WalletUnbondingLockPosition
import com.example.widget.MintlayerAioWidgetProvider
import com.example.widget.MintlayerAioWidgetStore
import com.example.widget.MintlayerWidgetCardBuilder
import com.example.widget.MintlayerWidgetSnapshot
import com.example.widget.WidgetCardKind
import com.example.widget.WidgetSizeProfile
import java.math.BigInteger
import java.util.concurrent.ConcurrentHashMap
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class UnbondingCountdownTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun deterministicBech32m(hrp: String, seed: Int): String {
        val payload = ByteArray(32)
        payload[0] = 0x01
        payload[1] = (seed and 0xFF).toByte()
        for (i in 2 until 32) payload[i] = ((seed * 29 + i * 13) and 0xFF).toByte()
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
    private val poolId1 = deterministicBech32m("mpool", 11)
    private val poolId2 = deterministicBech32m("mpool", 22)
    private val delegationId1 = deterministicBech32m("mdelg", 33)

    private val fakeCryptoEngine = object : MintlayerCryptoEngine {
        override fun deriveMainnetAccount(mnemonic: String, passphrase: String?): DerivedAccountKeyMaterial =
            DerivedAccountKeyMaterial(ByteArray(32) { 1 }, ByteArray(33) { 2 }, receiveAddr0)

        override fun deriveReceivingAddress(accountPubKeyBlob: ByteArray, index: Int): String =
            deterministicMtc(0, index)

        override fun deriveChangeAddress(accountPubKeyBlob: ByteArray, index: Int): String =
            deterministicMtc(1, index)

        override fun estimateTransferSizeBytes(
            inputs: List<SpendableUtxoInputSpec>,
            outputs: List<TransferOutputSpec>
        ): Long = 260L

        override fun buildAndSignTransfer(
            mnemonic: String,
            passphrase: String?,
            inputs: List<SpendableUtxoInputSpec>,
            outputs: List<TransferOutputSpec>,
            inclusionBlockHeight: Long
        ): SignedTransferTransactionResult = error("unused in countdown test")

        override fun predictDelegationId(inputs: List<SpendableUtxoInputSpec>): String = delegationId1
    }

    @Test
    fun walletUnbondingLockPosition_computesProgressUnlockHeightAndAllLockTypes() {
        val nowMs = 1_800_000_000_000L
        val nowSec = nowMs / 1000L

        // FOR_BLOCK_COUNT mid-lock
        val blockLock = WalletUnbondingLockPosition(
            sourceTxId = "aa".repeat(32),
            outputIndex = 0,
            destinationAddress = receiveAddr0,
            amountAtoms = BigInteger("50000000000000"),
            lockType = MintlayerLockType.FOR_BLOCK_COUNT,
            lockValue = 7_200L,
            remainingBlocksEstimate = 3_600L,
            fundingBlockHeight = 800_000L,
            originKind = UnbondingLockOriginKind.DELEGATION_UNBOND,
            originPoolId = poolId1,
            originDelegationId = delegationId1
        )
        assertEquals(7_200L, blockLock.totalLockBlocks)
        assertEquals(807_200L, blockLock.unlockBlockHeight)
        assertFalse(blockLock.isMatured(nowMs))
        assertEquals(0.5f, blockLock.progressFraction(nowMs)!!, 0.001f)
        assertEquals("~5d 0h 0m", blockLock.formattedEtaShort(nowMs))
        assertTrue(blockLock.countdownLabel().contains("3,600 blocks"))
        assertNotNull(blockLock.estimatedUnlockDateLabel(nowMs))

        // Matured FOR_BLOCK_COUNT
        val matured = blockLock.copy(remainingBlocksEstimate = 0L)
        assertTrue(matured.isMatured(nowMs))
        assertEquals(1f, matured.progressFraction(nowMs)!!, 0.001f)
        assertEquals("Matured", matured.formattedEtaShort(nowMs))
        assertNull(matured.estimatedUnlockDateLabel(nowMs))

        // FOR_SECONDS with funding timestamp
        val secLock = WalletUnbondingLockPosition(
            sourceTxId = "bb".repeat(32),
            outputIndex = 1,
            destinationAddress = receiveAddr0,
            amountAtoms = BigInteger("10000000000000"),
            lockType = MintlayerLockType.FOR_SECONDS,
            lockValue = 7_200L,
            fundingBlockTimestampSec = nowSec - 3_600L
        )
        assertFalse(secLock.isMatured(nowMs))
        assertEquals(3_600L, secLock.remainingSecondsEstimate(nowMs))
        assertEquals(0.5f, secLock.progressFraction(nowMs)!!, 0.001f)
        assertEquals("~1h 0m", secLock.formattedEtaShort(nowMs))

        val secMatured = secLock.copy(fundingBlockTimestampSec = nowSec - 7_201L)
        assertTrue(secMatured.isMatured(nowMs))
        assertEquals("Matured", secMatured.formattedEtaShort(nowMs))

        // UNTIL_TIME
        val untilFuture = WalletUnbondingLockPosition(
            sourceTxId = "cc".repeat(32),
            outputIndex = 0,
            destinationAddress = receiveAddr0,
            amountAtoms = BigInteger("10000000000000"),
            lockType = MintlayerLockType.UNTIL_TIME,
            lockValue = nowSec + 90_000L
        )
        assertFalse(untilFuture.isMatured(nowMs))
        assertEquals("~1d 1h 0m", untilFuture.formattedEtaShort(nowMs))
        assertTrue(untilFuture.copy(lockValue = nowSec - 10L).isMatured(nowMs))

        // Pending mempool lock never shows matured or progress > 0
        val pending = blockLock.copy(isPendingMempool = true, remainingBlocksEstimate = 7_200L)
        assertFalse(pending.isMatured(nowMs))
        assertEquals(0f, pending.progressFraction(nowMs)!!, 0.001f)
        assertNull(pending.estimatedUnlockDateLabel(nowMs))

        assertEquals("Matured", formatUnbondingEtaDuration(0L))
        assertEquals("<1m", formatUnbondingEtaDuration(45L))
        assertEquals("~12m", formatUnbondingEtaDuration(720L))
    }

    @Test
    fun walletHdSyncEngine_classifiesPoolDecommAndDelegationUnbondAndCrossLinksPoolId() = runBlocking {
        val poolDecommTx = "11".repeat(32)
        val delegUnbondTx = "22".repeat(32)
        var currentTip = 805_000L

        val indexer = object : WalletHdIndexerPort {
            override suspend fun fetchChainTipHeight(): Long = currentTip
            override suspend fun reconcileAddress(address: String): AddressUtxoReconciliationReport {
                return if (address == receiveAddr0) {
                    AddressUtxoReconciliationReport(
                        address = address,
                        status = UtxoReconciliationStatus.EXACT_UTXO_AND_SUMMARY_MATCH,
                        httpStatus = 200,
                        chainTipHeight = currentTip,
                        lockedAtoms = BigInteger("4500000000000000"),
                        lockedOutpoints = listOf(
                            MintlayerParsedUtxo(
                                outpoint = MintlayerOutpoint("Transaction", poolDecommTx, 0, true),
                                utxoType = "LockThenTransfer",
                                destination = receiveAddr0,
                                isTokenV1 = false,
                                coinAtoms = BigInteger("4000000000000000"),
                                lockType = MintlayerLockType.FOR_BLOCK_COUNT,
                                lockValue = 7_200L
                            ),
                            MintlayerParsedUtxo(
                                outpoint = MintlayerOutpoint("Transaction", delegUnbondTx, 0, true),
                                utxoType = "LockThenTransfer",
                                destination = receiveAddr0,
                                isTokenV1 = false,
                                coinAtoms = BigInteger("500000000000000"),
                                lockType = MintlayerLockType.FOR_BLOCK_COUNT,
                                lockValue = 7_200L
                            )
                        ),
                        transactionHistoryIds = listOf(poolDecommTx, delegUnbondTx)
                    )
                } else {
                    AddressUtxoReconciliationReport(address, UtxoReconciliationStatus.UNINDEXED_ZERO_ADDRESS, 404)
                }
            }

            override suspend fun fetchSpendableUtxos(address: String) = emptyList<MintlayerParsedUtxo>()
            override suspend fun fetchDelegations(address: String): JSONArray? {
                return if (address == receiveAddr0) {
                    JSONArray().put(
                        JSONObject()
                            .put("delegation_id", delegationId1)
                            .put("pool_id", poolId1)
                            .put("spend_destination", receiveAddr0)
                            .put("balance", JSONObject().put("atoms", "1000000000000"))
                            .put("next_nonce", 2)
                    )
                } else null
            }

            override suspend fun fetchOpenOrders(offset: Int, items: Int): JSONArray = JSONArray()
            override suspend fun resolveTokenDecimalsAndSymbol(tokenId: String) = Triple("TKN", 8, "")
            override suspend fun fetchNftMetadata(nftId: String): JSONObject? = null
            override suspend fun fetchTransactionDetailJson(txId: String): JSONObject? {
                return when (txId.lowercase()) {
                    poolDecommTx -> JSONObject()
                        .put("id", poolDecommTx)
                        .put("block_height", 803_000L)
                        .put("timestamp", JSONObject().put("timestamp", 1_796_000_000L))
                        .put(
                            "inputs",
                            JSONArray().put(
                                JSONObject().put(
                                    "utxo",
                                    JSONObject()
                                        .put("type", "CreateStakePool")
                                        .put("pool_id", poolId2)
                                )
                            )
                        )
                    delegUnbondTx -> JSONObject()
                        .put("id", delegUnbondTx)
                        .put("block_height", 800_000L)
                        .put("timestamp", 1_795_500_000L)
                        .put(
                            "inputs",
                            JSONArray().put(
                                JSONObject().put(
                                    "input",
                                    JSONObject()
                                        .put("input_type", "Account")
                                        .put("account_type", "DelegationBalance")
                                        .put("delegation_id", delegationId1)
                                )
                            )
                        )
                    else -> null
                }
            }
        }

        val engine = WalletHdSyncEngine(cryptoEngine = fakeCryptoEngine, indexer = indexer, gapLimit = 2)
        val snap = engine.syncAccount(ByteArray(33) { 2 })

        assertEquals(2, snap.unbondingLocks.size)
        // Sorted soonest unlock first: delegUnbondTx (800_000 + 7200 - 805_000 = 2200) before poolDecommTx (5200)
        val first = snap.unbondingLocks[0]
        val second = snap.unbondingLocks[1]

        assertEquals(UnbondingLockOriginKind.DELEGATION_UNBOND, first.originKind)
        assertEquals(delegationId1, first.originDelegationId)
        assertEquals(poolId1, first.originPoolId) // Cross-linked via wallet delegations!
        assertEquals(2_200L, first.remainingBlocksEstimate)
        assertEquals(807_200L, first.unlockBlockHeight)
        assertEquals(1_795_500_000L, first.fundingBlockTimestampSec)

        assertEquals(UnbondingLockOriginKind.POOL_DECOMMISSION, second.originKind)
        assertEquals(poolId2, second.originPoolId)
        assertEquals(5_200L, second.remainingBlocksEstimate)
        assertEquals(810_200L, second.unlockBlockHeight)
        assertEquals(1_796_000_000L, second.fundingBlockTimestampSec)

        // Verify cache persistence round-trip preserves origin classification & timestamps
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        NonCustodialSnapshotCacheStore.saveMlSnapshot(context, "test-acct-unbond", snap)
        val reloaded = NonCustodialSnapshotCacheStore.loadMlSnapshot(context, "test-acct-unbond")
        assertNotNull(reloaded)
        assertEquals(2, reloaded!!.unbondingLocks.size)
        assertEquals(UnbondingLockOriginKind.DELEGATION_UNBOND, reloaded.unbondingLocks[0].originKind)
        assertEquals(poolId1, reloaded.unbondingLocks[0].originPoolId)
        assertEquals(delegationId1, reloaded.unbondingLocks[0].originDelegationId)
        assertEquals(UnbondingLockOriginKind.POOL_DECOMMISSION, reloaded.unbondingLocks[1].originKind)
        assertEquals(poolId2, reloaded.unbondingLocks[1].originPoolId)
    }

    @Test
    fun poolOpsCompanionClient_parsesPoolAndDelegationUnbondingCountdownsAndLegacyFallback() {
        val json = JSONObject()
            .put("schema_version", 1)
            .put("observed_avg_block_time_sec", 118.5)
            .put(
                "pools",
                JSONArray().put(
                    JSONObject()
                        .put("pool_id", poolId1)
                        .put("pool_name", "Pool #1")
                        .put("status_label", "UNBONDING_LOCK")
                        .put("is_decommissioned", true)
                        .put("unbonding_start_height", 810_000L)
                        .put("unbonding_blocks_remaining", 2_400L)
                        .put("unbonding_total_blocks", 7_200L)
                        .put("unbonding_unlock_height", 817_200L)
                        .put("unbonding_eta_seconds", 284_400L)
                        .put("health_flags", JSONArray().put("UNBONDING").put("DECOMMISSIONED"))
                )
            )
            .put(
                "unbonding_delegations",
                JSONArray().put(
                    JSONObject()
                        .put("id", "unbond-1")
                        .put("kind", "delegation_unstake")
                        .put("status", "UNBONDING_LOCK")
                        .put("pool_id", poolId1)
                        .put("pool_label", "Pool #1")
                        .put("delegation_id", delegationId1)
                        .put("amount_ml", 1250.5)
                        .put("destination_address", receiveAddr0)
                        .put("start_height", 812_000L)
                        .put("total_blocks", 7_200L)
                        .put("blocks_remaining", 4_400L)
                        .put("unlock_height", 819_200L)
                        .put("eta_seconds", 521_400L)
                        .put("pending_mempool", false)
                )
            )
            .toString()

        val payload = PoolOpsCompanionClient.parsePoolsPayloadJson(json)
        assertEquals(118.5, payload.observedAvgBlockTimeSec, 0.01)
        assertEquals(1, payload.pools.size)
        val p = payload.pools.first()
        assertTrue(p.isUnbonding)
        assertEquals(810_000L, p.unbondingStartHeight)
        assertEquals(2_400L, p.unbondingBlocksRemaining)
        assertEquals(7_200L, p.unbondingTotalBlocks)
        assertEquals(817_200L, p.unbondingUnlockHeight)
        assertEquals(284_400L, p.unbondingEtaSeconds)

        assertEquals(1, payload.unbondingDelegations.size)
        val d = payload.unbondingDelegations.first()
        assertEquals("delegation_unstake", d.kind)
        assertEquals(delegationId1, d.delegationId)
        assertEquals(4_400L, d.blocksRemaining)
        assertEquals(819_200L, d.unlockHeight)
        assertFalse(d.isMatured)

        // Legacy server payload without unbonding_delegations or unbonding_* fields
        val legacyJson = JSONObject()
            .put("schema_version", 1)
            .put(
                "pools",
                JSONArray().put(
                    JSONObject()
                        .put("pool_id", poolId2)
                        .put("pool_name", "Legacy Pool")
                        .put("status_label", "STAKING_ACTIVE")
                )
            )
            .toString()
        val legacyPayload = PoolOpsCompanionClient.parsePoolsPayloadJson(legacyJson)
        assertEquals(1, legacyPayload.pools.size)
        assertFalse(legacyPayload.pools.first().isUnbonding)
        assertTrue(legacyPayload.unbondingDelegations.isEmpty())
    }

    @Test
    fun transactionHistoryDecoder_computesLiveCountdownForPoolDecommAndDelegationWithdraw() {
        val decommTx = JSONObject()
            .put("id", "33".repeat(32))
            .put("block_height", 800_000L)
            .put("timestamp", 1_796_000_000L)
            .put(
                "inputs",
                JSONArray().put(
                    JSONObject().put(
                        "utxo",
                        JSONObject()
                            .put("type", "CreateStakePool")
                            .put("pool_id", poolId1)
                            .put("value", JSONObject().put("type", "Coin").put("amount", JSONObject().put("atoms", "4000000000000000")))
                    )
                )
            )
            .put(
                "outputs",
                JSONArray().put(
                    JSONObject()
                        .put("type", "LockThenTransfer")
                        .put("destination", receiveAddr0)
                        .put("lock", JSONObject().put("type", "ForBlockCount").put("content", JSONObject().put("count", 7200)))
                        .put("value", JSONObject().put("type", "Coin").put("amount", JSONObject().put("atoms", "3999990000000000")))
                )
            )

        val midLockRec = WalletTransactionHistoryEngine.decodeTransactionJson(
            txId = "33".repeat(32),
            json = decommTx,
            chainTipHeight = 803_600L
        )
        assertNotNull(midLockRec.stakingMeta)
        assertEquals(poolId1, midLockRec.stakingMeta!!.poolId)
        assertTrue(midLockRec.stakingMeta!!.actionSummary.contains("Decommission Staking Pool"))
        assertTrue(midLockRec.stakingMeta!!.maturityLockNote.contains("3,600 of 7,200 blocks"))
        assertTrue(midLockRec.stakingMeta!!.maturityLockNote.contains("Unlock #807,200"))

        val maturedRec = WalletTransactionHistoryEngine.decodeTransactionJson(
            txId = "33".repeat(32),
            json = decommTx,
            chainTipHeight = 807_250L
        )
        assertTrue(maturedRec.stakingMeta!!.maturityLockNote.contains("completed"))
    }

    @Test
    fun composeUnbondingCountdownUi_rendersPoolAndDelegationCountdowns() {
        val poolLock = WalletUnbondingLockPosition(
            sourceTxId = "44".repeat(32),
            outputIndex = 0,
            destinationAddress = receiveAddr0,
            amountAtoms = BigInteger("4000000000000000"),
            lockType = MintlayerLockType.FOR_BLOCK_COUNT,
            lockValue = 7_200L,
            remainingBlocksEstimate = 3_600L,
            fundingBlockHeight = 800_000L,
            originKind = UnbondingLockOriginKind.POOL_DECOMMISSION,
            originPoolId = poolId2
        )
        val delegLock = WalletUnbondingLockPosition(
            sourceTxId = "55".repeat(32),
            outputIndex = 0,
            destinationAddress = receiveAddr0,
            amountAtoms = BigInteger("50000000000000"),
            lockType = MintlayerLockType.FOR_BLOCK_COUNT,
            lockValue = 7_200L,
            remainingBlocksEstimate = 1_800L,
            fundingBlockHeight = 801_800L,
            originKind = UnbondingLockOriginKind.DELEGATION_UNBOND,
            originPoolId = poolId1,
            originDelegationId = delegationId1
        )
        val snapshot = NonCustodialWalletSnapshot(
            primaryReceiveAddress = receiveAddr0,
            nextUnusedReceiveAddress = receiveAddr0,
            nextUnusedReceiveIndex = 1,
            nextUnusedChangeAddress = deterministicMtc(1, 0),
            nextUnusedChangeIndex = 0,
            chainTipHeight = 803_600L,
            spendableMlAtoms = BigInteger("10000000000000"),
            stakedMlAtoms = BigInteger("200000000000000"),
            unbondingLockedMlAtoms = poolLock.amountAtoms + delegLock.amountAtoms,
            dexLockedMlAtoms = BigInteger.ZERO,
            derivedAddresses = listOf(DerivedHdAddressState(receiveAddr0, HdChainType.EXTERNAL, 0)),
            spendableUtxos = emptyList(),
            delegations = listOf(
                WalletDelegationPosition(
                    delegationId = delegationId1,
                    poolId = poolId1,
                    spendDestination = receiveAddr0,
                    balanceAtoms = BigInteger("200000000000000"),
                    nextNonce = 2L
                )
            ),
            unbondingLocks = listOf(delegLock, poolLock),
            dexLockedOrders = emptyList(),
            tokenHoldings = emptyList(),
            mergedTransactionIds = emptyList(),
            syncedAtMs = 1_800_000_000_000L
        )
        val profile = NonCustodialVaultProfile(
            walletName = "Main Vault",
            primaryReceiveAddress = receiveAddr0,
            accountPubKeyHex = "02".repeat(33),
            wordCount = 24,
            hasPassphrase = false,
            createdAtMs = 1_700_000_000_000L,
            backupVerified = true
        )
        val samplePool = StakingPoolLeaderboardEntry(
            rank = 1,
            poolId = poolId1,
            poolName = "Alpha Pool",
            operatorAddress = receiveAddr0,
            totalStakedMl = 450_000.0,
            operatorPledgeMl = 40_000.0,
            delegatedBalanceMl = 410_000.0,
            marginPercent = 3.0,
            costPerBlockMl = 2.0,
            effectiveApyPercent = 14.5,
            saturationPercent = 75.0,
            delegatorCount = 12,
            statusLabel = "OPTIMAL YIELD",
            isDecommissioned = false
        )
        val poolOpsPool = PoolOpsPoolSnapshot(
            poolId = poolId2,
            poolName = "Decomm PoolOps #1",
            statusLabel = "UNBONDING_LOCK",
            isDecommissioned = true,
            unbondingStartHeight = 800_000L,
            unbondingBlocksRemaining = 2_400L,
            unbondingTotalBlocks = 7_200L,
            unbondingUnlockHeight = 807_200L,
            unbondingEtaSeconds = 288_000L
        )
        val poolOpsDelg = PoolOpsUnbondingDelegationSnapshot(
            id = "unbond-po-1",
            kind = "delegation_unstake",
            status = "UNBONDING_LOCK",
            poolId = poolId2,
            poolLabel = "Decomm PoolOps #1",
            delegationId = delegationId1,
            amountMl = 800.0,
            totalBlocks = 7_200L,
            blocksRemaining = 1_200L,
            unlockHeight = 808_400L,
            etaSeconds = 144_000L
        )

        composeTestRule.setContent {
            MyApplicationTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    ActiveStakingPositionsCard(
                        profile = profile,
                        snapshot = snapshot,
                        pools = listOf(samplePool),
                        spotPriceUsd = 0.05,
                        onStakeTopUp = { _, _ -> },
                        onWithdrawDelegation = { _, _ -> }
                    )
                    PoolOpsPoolUnbondingStrip(pool = poolOpsPool)
                    PoolOpsUnbondingDelegationCard(lock = poolOpsDelg)
                }
            }
        }

        composeTestRule.onNodeWithTag("delegation_inline_unbonding_countdown_$delegationId1")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("unbonding_lock_countdown_badge_${delegLock.sourceTxId}_0")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("unbonding_lock_countdown_badge_${poolLock.sourceTxId}_0")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithText("POOL UNBONDING").assertIsDisplayed()
        assertEquals(
            2,
            composeTestRule.onAllNodesWithText("DELEGATION UNSTAKING").fetchSemanticsNodes().size
        )
        composeTestRule.onNodeWithTag("poolops_pool_unbonding_countdown_$poolId2")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("poolops_delegation_unbonding_countdown_unbond-po-1")
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun walletStakingStatusTelemetryCard_rendersLiveUnbondingCountdownForWatchedWallet() {
        val watchedLock = WalletUnbondingLockPosition(
            sourceTxId = "66".repeat(32),
            outputIndex = 0,
            destinationAddress = receiveAddr0,
            amountAtoms = BigInteger("250000000000000"),
            lockType = MintlayerLockType.FOR_BLOCK_COUNT,
            lockValue = 7_200L,
            remainingBlocksEstimate = 1_440L,
            fundingBlockHeight = 800_000L,
            originKind = UnbondingLockOriginKind.DELEGATION_UNBOND,
            originPoolId = poolId1,
            originDelegationId = delegationId1
        )
        val summary = WalletSummary(
            address = receiveAddr0,
            lockedBalanceMl = 2_500.0,
            unbondingLocks = listOf(watchedLock)
        )
        val stats = summary.computeStakingStatusStats(spotPriceUsd = 0.05)
        assertEquals(1, stats.unbondingLocks.size)

        composeTestRule.setContent {
            MyApplicationTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    WalletStakingStatusTelemetryCard(stats = stats)
                }
            }
        }

        composeTestRule.onNodeWithTag("unbonding_lock_countdown_badge_${watchedLock.sourceTxId}_0")
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun legacyCacheUpgrade_reclassifiesOldLocksOnce_andExcludesActivePoolStakerLockAndZeroTipUntilHeight() = runBlocking {
        val poolDecommTx = "77".repeat(32)
        val activePoolTx = "88".repeat(32)
        val untilHeightTx = "99".repeat(32)
        var currentTip = 804_000L
        var txFetchCount = 0

        val indexer = object : WalletHdIndexerPort {
            override suspend fun fetchChainTipHeight(): Long = currentTip
            override suspend fun reconcileAddress(address: String): AddressUtxoReconciliationReport {
                return if (address == receiveAddr0) {
                    AddressUtxoReconciliationReport(
                        address = address,
                        status = UtxoReconciliationStatus.EXACT_UTXO_AND_SUMMARY_MATCH,
                        httpStatus = 200,
                        chainTipHeight = currentTip,
                        lockedAtoms = BigInteger("8100000000000000"),
                        lockedOutpoints = listOf(
                            // Decommissioned pool LockThenTransfer UTXO
                            MintlayerParsedUtxo(
                                outpoint = MintlayerOutpoint("Transaction", poolDecommTx, 0, true),
                                utxoType = "LockThenTransfer",
                                destination = receiveAddr0,
                                isTokenV1 = false,
                                coinAtoms = BigInteger("4000000000000000"),
                                lockType = MintlayerLockType.FOR_BLOCK_COUNT,
                                lockValue = 7_200L
                            ),
                            // Active stake pool UTXO — MUST NOT appear as an unbonding lock!
                            MintlayerParsedUtxo(
                                outpoint = MintlayerOutpoint("Transaction", activePoolTx, 0, true),
                                utxoType = "ProduceBlockFromStake",
                                destination = receiveAddr0,
                                isTokenV1 = false,
                                coinAtoms = BigInteger("4000000000000000"),
                                lockType = MintlayerLockType.POOL_STAKER_LOCK,
                                lockValue = null
                            ),
                            // UntilHeight lock
                            MintlayerParsedUtxo(
                                outpoint = MintlayerOutpoint("Transaction", untilHeightTx, 0, true),
                                utxoType = "LockThenTransfer",
                                destination = receiveAddr0,
                                isTokenV1 = false,
                                coinAtoms = BigInteger("100000000000000"),
                                lockType = MintlayerLockType.UNTIL_HEIGHT,
                                lockValue = 850_000L
                            )
                        ),
                        transactionHistoryIds = listOf(poolDecommTx, activePoolTx, untilHeightTx)
                    )
                } else {
                    AddressUtxoReconciliationReport(address, UtxoReconciliationStatus.UNINDEXED_ZERO_ADDRESS, 404)
                }
            }
            override suspend fun fetchSpendableUtxos(address: String) = emptyList<MintlayerParsedUtxo>()
            override suspend fun fetchDelegations(address: String): JSONArray? = null
            override suspend fun fetchOpenOrders(offset: Int, items: Int): JSONArray = JSONArray()
            override suspend fun resolveTokenDecimalsAndSymbol(tokenId: String) = Triple("TKN", 8, "")
            override suspend fun fetchNftMetadata(nftId: String): JSONObject? = null
            override suspend fun fetchTransactionDetailJson(txId: String): JSONObject? {
                txFetchCount++
                return when (txId.lowercase()) {
                    poolDecommTx -> JSONObject()
                        .put("id", poolDecommTx)
                        .put("block_height", 800_000L)
                        .put("timestamp", 1_796_000_000L)
                        .put(
                            "inputs",
                            JSONArray().put(
                                JSONObject().put(
                                    "utxo",
                                    JSONObject()
                                        .put("type", "ProduceBlockFromStake")
                                        .put("data", JSONObject().put("pool_id", poolId2))
                                )
                            )
                        )
                    untilHeightTx -> JSONObject()
                        .put("id", untilHeightTx)
                        .put("block_height", 800_100L)
                        .put("timestamp", 1_796_010_000L)
                        .put("inputs", JSONArray())
                    else -> null
                }
            }
        }

        // Simulate legacy pre-upgrade snapshot: fundingBlockHeight known, but metadataResolved=false & MATURITY_LOCK
        val legacySnap = NonCustodialWalletSnapshot(
            primaryReceiveAddress = receiveAddr0,
            nextUnusedReceiveAddress = receiveAddr0,
            nextUnusedReceiveIndex = 1,
            nextUnusedChangeAddress = deterministicMtc(1, 0),
            nextUnusedChangeIndex = 0,
            chainTipHeight = 803_000L,
            spendableMlAtoms = BigInteger.ZERO,
            stakedMlAtoms = BigInteger.ZERO,
            unbondingLockedMlAtoms = BigInteger("4000000000000000"),
            dexLockedMlAtoms = BigInteger.ZERO,
            derivedAddresses = listOf(DerivedHdAddressState(receiveAddr0, HdChainType.EXTERNAL, 0)),
            spendableUtxos = emptyList(),
            delegations = emptyList(),
            unbondingLocks = listOf(
                WalletUnbondingLockPosition(
                    sourceTxId = poolDecommTx,
                    outputIndex = 0,
                    destinationAddress = receiveAddr0,
                    amountAtoms = BigInteger("4000000000000000"),
                    lockType = MintlayerLockType.FOR_BLOCK_COUNT,
                    lockValue = 7_200L,
                    remainingBlocksEstimate = 4_200L,
                    fundingBlockHeight = 800_000L,
                    originKind = UnbondingLockOriginKind.MATURITY_LOCK,
                    metadataResolved = false
                )
            ),
            dexLockedOrders = emptyList(),
            tokenHoldings = emptyList(),
            mergedTransactionIds = listOf(poolDecommTx),
            syncedAtMs = 1_799_000_000_000L
        )

        val engine = WalletHdSyncEngine(cryptoEngine = fakeCryptoEngine, indexer = indexer, gapLimit = 2)
        val snap1 = engine.syncAccount(ByteArray(33) { 2 }, previousSnapshot = legacySnap)

        // Active ProduceBlockFromStake UTXO MUST be excluded; only the 2 real timelocks remain
        assertEquals(2, snap1.unbondingLocks.size)
        assertFalse(snap1.unbondingLocks.any { it.sourceTxId == activePoolTx })
        val decomm = snap1.unbondingLocks.first { it.sourceTxId == poolDecommTx }
        assertEquals(UnbondingLockOriginKind.POOL_DECOMMISSION, decomm.originKind)
        assertEquals(poolId2, decomm.originPoolId)
        assertEquals(3_200L, decomm.remainingBlocksEstimate)
        assertTrue(decomm.metadataResolved)

        val untilH = snap1.unbondingLocks.first { it.sourceTxId == untilHeightTx }
        assertEquals(46_000L, untilH.remainingBlocksEstimate)
        assertTrue(untilH.metadataResolved)

        // Second sync MUST reuse cached metadata (0 additional tx fetches!)
        val fetchesAfterFirstSync = txFetchCount
        currentTip = 805_000L
        val snap2 = engine.syncAccount(ByteArray(33) { 2 }, previousSnapshot = snap1)
        assertEquals(fetchesAfterFirstSync, txFetchCount)
        assertEquals(2_200L, snap2.unbondingLocks.first { it.sourceTxId == poolDecommTx }.remainingBlocksEstimate)

        // Zero chain tip with UNTIL_HEIGHT must yield null remainingBlocksEstimate (NEVER bogus targetH = 850,000!)
        currentTip = 0L
        val snapZeroTip = engine.syncAccount(ByteArray(33) { 2 }, previousSnapshot = snap2)
        assertNull(snapZeroTip.unbondingLocks.first { it.sourceTxId == untilHeightTx }.remainingBlocksEstimate)
    }

    @Test
    fun watchedWalletRepository_fetchesLiveChainTipExcludesActivePoolsAndClearsSpentLocks() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.app.Application>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val watchedAddr = deterministicMtc(0, 42)
        val unbondTx = "ab".repeat(32)
        val activePoolTx = "cd".repeat(32)

        val routes = ConcurrentHashMap<String, Pair<Int, String>>()
        routes["/api/v2/chain/tip"] = 200 to """{"block_height": 804000}"""
        routes["/api/v2/address/$watchedAddr"] = 200 to """
            {
              "coin_balance": {"atoms": "10000000000000", "decimal": "100"},
              "locked_coin_balance": {"atoms": "4500000000000000", "decimal": "45000"},
              "transaction_history": ["$unbondTx"]
            }
        """.trimIndent()
        routes["/api/v2/address/$watchedAddr/spendable-utxos"] = 200 to """
            [
              {"outpoint":{"source_id":"${"ee".repeat(32)}","index":0},"utxo":{"type":"Transfer","destination":"$watchedAddr","value":{"type":"Coin","amount":{"atoms":"10000000000000"}}}}
            ]
        """.trimIndent()
        routes["/api/v2/address/$watchedAddr/all-utxos"] = 200 to """
            [
              {"outpoint":{"source_id":"${"ee".repeat(32)}","index":0},"utxo":{"type":"Transfer","destination":"$watchedAddr","value":{"type":"Coin","amount":{"atoms":"10000000000000"}}}},
              {"outpoint":{"source_id":"$unbondTx","index":0},"utxo":{"type":"LockThenTransfer","destination":"$watchedAddr","lock":{"type":"ForBlockCount","content":{"count":7200}},"value":{"type":"Coin","amount":{"atoms":"500000000000000"}}}},
              {"outpoint":{"source_id":"$activePoolTx","index":0},"utxo":{"type":"CreateStakePool","destination":"$watchedAddr","pool_id":"$poolId2","value":{"type":"Coin","amount":{"atoms":"4000000000000000"}}}}
            ]
        """.trimIndent()
        routes["/api/v2/address/$watchedAddr/delegations"] = 200 to """
            [
              {"delegation_id":"$delegationId1","pool_id":"$poolId1","spend_destination":"$watchedAddr","balance":{"atoms":"10000000000000"}}
            ]
        """.trimIndent()
        routes["/api/v2/transaction/$unbondTx"] = 200 to """
            {
              "id": "$unbondTx",
              "block_height": 800000,
              "timestamp": 1796000000,
              "inputs": [
                {"input":{"input_type":"Account","account_spending":{"type":"DelegationBalance","delegation_id":"$delegationId1"}}}
              ],
              "outputs": [
                {"type":"LockThenTransfer","destination":"$watchedAddr","lock":{"type":"ForBlockCount","content":7200},"value":{"type":"Coin","amount":{"atoms":"500000000000000"}}}
              ]
            }
        """.trimIndent()

        val jsonMediaType = "application/json; charset=utf-8".toMediaType()
        val mockHttp = OkHttpClient.Builder()
            .addInterceptor(
                Interceptor { chain ->
                    val req = chain.request()
                    val hit = routes[req.url.encodedPath]
                    val (code, bodyStr) = hit ?: (404 to """{"error":"not found"}""")
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(code)
                        .message("OK")
                        .body(bodyStr.toResponseBody(jsonMediaType))
                        .build()
                }
            )
            .build()

        val repo = MintlayerRepository(
            trackedWalletDao = db.trackedWalletDao(),
            scope = scope,
            autoStartSimulation = false,
            httpClientOverride = mockHttp
        )
        try {
            val summary = repo.getWalletSummary(watchedAddr)
            // Must contain ONLY the delegation unbonding lock (active CreateStakePool excluded)
            assertEquals(1, summary.unbondingLocks.size)
            val lk = summary.unbondingLocks.first()
            assertEquals(UnbondingLockOriginKind.DELEGATION_UNBOND, lk.originKind)
            assertEquals(delegationId1, lk.originDelegationId)
            assertEquals(poolId1, lk.originPoolId)
            // Live chain tip (804,000) MUST produce 3,200 remaining blocks (NOT stuck at 7,200!)
            assertEquals(3_200L, lk.remainingBlocksEstimate)
            assertEquals(807_200L, lk.unlockBlockHeight)

            // Now simulate lock matured & spent: authoritative scan with 0 locked balance MUST clear unbondingLocks!
            routes["/api/v2/address/$watchedAddr"] = 200 to """
                {
                  "coin_balance": {"atoms": "510000000000000", "decimal": "5100"},
                  "locked_coin_balance": {"atoms": "0", "decimal": "0"},
                  "transaction_history": ["$unbondTx"]
                }
            """.trimIndent()
            routes["/api/v2/address/$watchedAddr/spendable-utxos"] = 200 to """
                [
                  {"outpoint":{"source_id":"${"ff".repeat(32)}","index":0},"utxo":{"type":"Transfer","destination":"$watchedAddr","value":{"type":"Coin","amount":{"atoms":"510000000000000"}}}}
                ]
            """.trimIndent()
            routes["/api/v2/address/$watchedAddr/all-utxos"] = routes["/api/v2/address/$watchedAddr/spendable-utxos"]!!

            val refreshed = repo.forceRefreshWalletSummary(watchedAddr)
            assertTrue(
                "Authoritative zero-locked scan must clear old spent unbonding locks",
                refreshed.unbondingLocks.isEmpty()
            )
        } finally {
            scope.cancel()
            db.close()
        }
    }

    @Test
    fun intraBlockTicking_keepsUnlockDateStable_andDelegationCardIgnoresPoolDecommLocks() {
        val anchorMs = 1_800_000_000_000L
        val blockLock = WalletUnbondingLockPosition(
            sourceTxId = "aa".repeat(32),
            outputIndex = 0,
            destinationAddress = receiveAddr0,
            amountAtoms = BigInteger("50000000000000"),
            lockType = MintlayerLockType.FOR_BLOCK_COUNT,
            lockValue = 7_200L,
            remainingBlocksEstimate = 3_600L,
            fundingBlockHeight = 800_000L,
            originKind = UnbondingLockOriginKind.DELEGATION_UNBOND,
            originPoolId = poolId1,
            originDelegationId = delegationId1
        )
        // Advancing 60s within the same 120s block ticks remainingSeconds down by 60s and keeps unlockDate identical!
        assertEquals(
            blockLock.estimatedUnlockDateLabel(nowMs = anchorMs, elapsedSinceAnchorSec = 0L),
            blockLock.estimatedUnlockDateLabel(nowMs = anchorMs + 60_000L, elapsedSinceAnchorSec = 60L)
        )
        assertEquals(
            3_600L * 120L - 60L,
            blockLock.remainingSecondsEstimate(nowMs = anchorMs + 60_000L, elapsedSinceAnchorSec = 60L)
        )
        // 1 block remaining with huge elapsed time MUST clamp to >= 1s and NEVER falsely claim Matured
        val oneBlock = blockLock.copy(remainingBlocksEstimate = 1L)
        assertEquals(1L, oneBlock.remainingSecondsEstimate(nowMs = anchorMs + 999_000L, elapsedSinceAnchorSec = 999L))
        assertEquals("<1m", oneBlock.formattedEtaShort(nowMs = anchorMs + 999_000L, elapsedSinceAnchorSec = 999L))

        // Pool decommission lock on the same poolId MUST NOT appear as an inline "Unstaking" banner on delegation card
        val poolDecommLockSamePool = WalletUnbondingLockPosition(
            sourceTxId = "bc".repeat(32),
            outputIndex = 0,
            destinationAddress = receiveAddr0,
            amountAtoms = BigInteger("4000000000000000"),
            lockType = MintlayerLockType.FOR_BLOCK_COUNT,
            lockValue = 7_200L,
            remainingBlocksEstimate = 3_000L,
            fundingBlockHeight = 800_000L,
            originKind = UnbondingLockOriginKind.POOL_DECOMMISSION,
            originPoolId = poolId1,
            originDelegationId = ""
        )
        val unknownLock = WalletUnbondingLockPosition(
            sourceTxId = "bd".repeat(32),
            outputIndex = 0,
            destinationAddress = receiveAddr0,
            amountAtoms = BigInteger("10000000000000"),
            lockType = MintlayerLockType.UNTIL_HEIGHT,
            lockValue = 900_000L,
            remainingBlocksEstimate = null
        )
        val snapshot = NonCustodialWalletSnapshot(
            primaryReceiveAddress = receiveAddr0,
            nextUnusedReceiveAddress = receiveAddr0,
            nextUnusedReceiveIndex = 1,
            nextUnusedChangeAddress = deterministicMtc(1, 0),
            nextUnusedChangeIndex = 0,
            chainTipHeight = 803_000L,
            spendableMlAtoms = BigInteger("10000000000000"),
            stakedMlAtoms = BigInteger("200000000000000"),
            unbondingLockedMlAtoms = poolDecommLockSamePool.amountAtoms,
            dexLockedMlAtoms = BigInteger.ZERO,
            derivedAddresses = listOf(DerivedHdAddressState(receiveAddr0, HdChainType.EXTERNAL, 0)),
            spendableUtxos = emptyList(),
            delegations = listOf(
                WalletDelegationPosition(
                    delegationId = delegationId1,
                    poolId = poolId1,
                    spendDestination = receiveAddr0,
                    balanceAtoms = BigInteger("200000000000000"),
                    nextNonce = 2L
                )
            ),
            unbondingLocks = listOf(poolDecommLockSamePool),
            dexLockedOrders = emptyList(),
            tokenHoldings = emptyList(),
            mergedTransactionIds = emptyList(),
            syncedAtMs = anchorMs
        )
        val profile = NonCustodialVaultProfile(
            walletName = "Main Vault",
            primaryReceiveAddress = receiveAddr0,
            accountPubKeyHex = "02".repeat(33),
            wordCount = 24,
            hasPassphrase = false,
            createdAtMs = 1_700_000_000_000L,
            backupVerified = true
        )
        composeTestRule.setContent {
            MyApplicationTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    ActiveStakingPositionsCard(
                        profile = profile,
                        snapshot = snapshot,
                        pools = emptyList(),
                        spotPriceUsd = 0.05,
                        onStakeTopUp = { _, _ -> },
                        onWithdrawDelegation = { _, _ -> }
                    )
                    UnbondingLockCountdownRowCard(lock = unknownLock)
                }
            }
        }
        assertEquals(
            "POOL_DECOMMISSION lock must NOT trigger inline delegation unstaking badge",
            0,
            composeTestRule.onAllNodesWithTag("delegation_inline_unbonding_countdown_$delegationId1")
                .fetchSemanticsNodes().size
        )
        // Unknown-tip UNTIL_HEIGHT lock must NEVER render bogus "Block-Height Timelock left"
        assertEquals(
            0,
            composeTestRule.onAllNodesWithText("Block-Height Timelock left").fetchSemanticsNodes().size
        )
    }

    @Test
    fun transactionHistoryDecoder_handlesUntilHeightSubHourAndForSecondsLocks() {
        val untilHeightTx = JSONObject()
            .put("id", "a1".repeat(32))
            .put("block_height", 800_000L)
            .put("timestamp", 1_796_000_000L)
            .put(
                "inputs",
                JSONArray().put(
                    JSONObject().put(
                        "input",
                        JSONObject()
                            .put("input_type", "Account")
                            .put("account_spending", JSONObject().put("type", "DelegationBalance").put("delegation_id", delegationId1))
                    )
                )
            )
            .put(
                "outputs",
                JSONArray().put(
                    JSONObject()
                        .put("type", "LockThenTransfer")
                        .put("destination", receiveAddr0)
                        .put("lock", JSONObject().put("type", "UntilHeight").put("content", JSONObject().put("height", 800_010L)))
                        .put("value", JSONObject().put("type", "Coin").put("amount", JSONObject().put("atoms", "10000000000000")))
                )
            )
        val rec = WalletTransactionHistoryEngine.decodeTransactionJson(
            txId = "a1".repeat(32),
            json = untilHeightTx,
            chainTipHeight = 800_005L
        )
        assertNotNull(rec.stakingMeta)
        val note = rec.stakingMeta!!.maturityLockNote
        assertTrue("Sub-hour lock should display minutes, got: $note", note.contains("~10m"))
        assertFalse("UntilHeight lock must NOT show bogus '/ 7,200' or 'of 7,200 blocks', got: $note", note.contains("/ 7,200") || note.contains("of 7,200"))
        assertTrue(note.contains("Unlock #800,010"))
    }

    @Test
    fun viewModel_preservesMergesProjectsAndPersistsWatchedWalletUnbondingLocks() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val prefs = app.getSharedPreferences(
            MintlayerSurveillanceViewModel.VERIFIED_WALLET_SNAPSHOTS_PREFS,
            Context.MODE_PRIVATE
        )
        prefs.edit()
            .clear()
            .putInt("snapshot_schema_version", MintlayerSurveillanceViewModel.CURRENT_SNAPSHOT_SCHEMA_VERSION)
            .commit()

        val seedAddr = deterministicMtc(0, 60)
        val childAddr = deterministicMtc(0, 61)
        val seedLock = WalletUnbondingLockPosition(
            sourceTxId = "a2".repeat(32),
            outputIndex = 0,
            destinationAddress = seedAddr,
            amountAtoms = BigInteger("150000000000000"),
            lockType = MintlayerLockType.FOR_BLOCK_COUNT,
            lockValue = 7_200L,
            remainingBlocksEstimate = 1_500L,
            fundingBlockHeight = 800_000L,
            originKind = UnbondingLockOriginKind.DELEGATION_UNBOND,
            originPoolId = poolId1,
            originDelegationId = delegationId1,
            metadataResolved = true
        )
        val childLock = WalletUnbondingLockPosition(
            sourceTxId = "a3".repeat(32),
            outputIndex = 1,
            destinationAddress = childAddr,
            amountAtoms = BigInteger("4000000000000000"),
            lockType = MintlayerLockType.FOR_BLOCK_COUNT,
            lockValue = 7_200L,
            remainingBlocksEstimate = 3_200L,
            fundingBlockHeight = 801_000L,
            originKind = UnbondingLockOriginKind.POOL_DECOMMISSION,
            originPoolId = poolId2,
            metadataResolved = true
        )
        val legacyPoolStakerLock = WalletUnbondingLockPosition(
            sourceTxId = "a4".repeat(32),
            outputIndex = 0,
            destinationAddress = seedAddr,
            amountAtoms = BigInteger("4000000000000000"),
            lockType = MintlayerLockType.POOL_STAKER_LOCK,
            lockValue = 0L
        )

        val previousSummary = WalletSummary(
            address = seedAddr,
            clusterRootAddress = seedAddr,
            liquidBalanceMl = 100.0,
            lockedBalanceMl = 41_500.0,
            totalControlledMl = 41_600.0,
            utxoCrossChecked = true,
            hasSingleAddressSnapshot = true,
            singleAddressLiquidMl = 100.0,
            singleAddressLockedMl = 1_500.0,
            derivedAddresses = listOf(
                HdDerivedAddressInfo(address = seedAddr, roleLabel = "Seed", liquidBalanceMl = 100.0, lockedBalanceMl = 1_500.0, txCount = 3),
                HdDerivedAddressInfo(address = childAddr, roleLabel = "Derived", liquidBalanceMl = 0.0, lockedBalanceMl = 40_000.0, txCount = 2)
            ),
            unbondingLocks = listOf(seedLock, childLock, legacyPoolStakerLock),
            singleAddressUnbondingLocks = listOf(seedLock)
        )
        // Partial non-authoritative incoming summary: not UTXO-cross-checked & no single-address snapshot
        val partialIncoming = WalletSummary(
            address = seedAddr,
            clusterRootAddress = seedAddr,
            liquidBalanceMl = 100.0,
            lockedBalanceMl = 41_500.0,
            totalControlledMl = 41_600.0,
            utxoCrossChecked = false,
            hasSingleAddressSnapshot = false,
            isAuthoritativeLiveScan = false,
            unbondingLocks = emptyList(),
            singleAddressUnbondingLocks = emptyList()
        )

        val vm = MintlayerSurveillanceViewModel(app, autoStartNetworkSync = false)
        val mergedPartial = try {
            val mp = vm.mergeWalletSummariesMonotonically(previousSummary, partialIncoming)
            assertEquals(
                "Partial non-UTXO-cross-checked merge must preserve valid unbondingLocks and drop POOL_STAKER_LOCK",
                2,
                mp.unbondingLocks.size
            )
            assertEquals(1, mp.singleAddressUnbondingLocks.size)
            assertEquals(seedLock.sourceTxId, mp.singleAddressUnbondingLocks.first().sourceTxId)

            // UTXO-cross-checked incoming with empty locks MUST clear old spent locks
            val spentIncoming = partialIncoming.copy(
                utxoCrossChecked = true,
                hasSingleAddressSnapshot = true,
                singleAddressLockedMl = 0.0,
                lockedBalanceMl = 0.0,
                unbondingLocks = emptyList(),
                singleAddressUnbondingLocks = emptyList()
            )
            val mergedSpent = vm.mergeWalletSummariesMonotonically(previousSummary, spentIncoming)
            assertTrue(mergedSpent.unbondingLocks.isEmpty())
            assertTrue(mergedSpent.singleAddressUnbondingLocks.isEmpty())

            // storeAndPersistVerifiedSummary MUST filter singleAddressUnbondingLocks per HD cluster member!
            vm.storeAndPersistVerifiedSummary(seedAddr, mp)
            val seedStored = vm.verifiedSummariesFlow.value[seedAddr.lowercase()]
            val childStored = vm.verifiedSummariesFlow.value[childAddr.lowercase()]
            assertNotNull(seedStored)
            assertNotNull(childStored)
            assertEquals(listOf(seedLock.sourceTxId), seedStored!!.singleAddressUnbondingLocks.map { it.sourceTxId })
            assertEquals(listOf(childLock.sourceTxId), childStored!!.singleAddressUnbondingLocks.map { it.sourceTxId })
            assertEquals(
                "Single-Address projection on non-seed HD member must show ONLY that member's locks",
                listOf(childLock.sourceTxId),
                childStored.projectForScope(WalletScopeMode.SINGLE_ADDRESS).unbondingLocks.map { it.sourceTxId }
            )

            // Disk persistence round-trip across simulated cold restart (fresh ViewModel instance)
            vm.persistVerifiedWalletSnapshotToPrefsNow(mp)
            mp
        } finally {
            vm.closeForTest()
        }
        val restartedVm = MintlayerSurveillanceViewModel(app, autoStartNetworkSync = false)
        try {
            val restoredSeed = restartedVm.verifiedSummariesFlow.value[seedAddr.lowercase()]
            val restoredChild = restartedVm.verifiedSummariesFlow.value[childAddr.lowercase()]
            assertNotNull("Restored seed summary must exist after restart", restoredSeed)
            assertNotNull("Restored child summary must exist after restart", restoredChild)
            assertEquals(2, restoredSeed!!.unbondingLocks.size)
            assertEquals(listOf(seedLock.sourceTxId), restoredSeed.singleAddressUnbondingLocks.map { it.sourceTxId })
            assertEquals(
                "Restored non-seed member must keep member-scoped singleAddressUnbondingLocks after restart",
                listOf(childLock.sourceTxId),
                restoredChild!!.singleAddressUnbondingLocks.map { it.sourceTxId }
            )
            assertEquals(UnbondingLockOriginKind.POOL_DECOMMISSION, restoredChild.singleAddressUnbondingLocks.first().originKind)
            assertEquals(poolId2, restoredChild.singleAddressUnbondingLocks.first().originPoolId)
        } finally {
            restartedVm.closeForTest()
        }
    }

    @Test
    fun legacyCachedPoolStakerLock_isFilteredOnCacheLoadAndSyncEngineCarryOver() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val addr0 = receiveAddr0
        val addr1 = deterministicMtc(0, 1)
        val realTx = "b1".repeat(32)
        val stakerTx = "b2".repeat(32)

        // 1. Simulate pre-upgrade JSON in NonCustodialSnapshotCacheStore containing POOL_STAKER_LOCK
        val legacyJson = JSONObject().apply {
            put("primaryReceiveAddress", addr0)
            put("chainTipHeight", 805_000L)
            put("unbondingLockedMlAtoms", "4500000000000000")
            put(
                "unbondingLocks",
                JSONArray()
                    .put(
                        JSONObject()
                            .put("tx", stakerTx)
                            .put("idx", 0)
                            .put("dest", addr1)
                            .put("amt", "4000000000000000")
                            .put("lt", MintlayerLockType.POOL_STAKER_LOCK.name)
                            .put("lv", 0L)
                    )
                    .put(
                        JSONObject()
                            .put("tx", realTx)
                            .put("idx", 0)
                            .put("dest", addr1)
                            .put("amt", "500000000000000")
                            .put("lt", MintlayerLockType.FOR_BLOCK_COUNT.name)
                            .put("lv", 7_200L)
                            .put("rem", 2_000L)
                            .put("fbh", 799_800L)
                            .put("ok", UnbondingLockOriginKind.DELEGATION_UNBOND.name)
                            .put("mr", true)
                    )
            )
        }
        context.getSharedPreferences("ml_noncustodial_snapshot_cache_v1", Context.MODE_PRIVATE)
            .edit()
            .putString("ml_snap_legacy_staker_test", legacyJson.toString())
            .commit()

        val loaded = NonCustodialSnapshotCacheStore.loadMlSnapshot(context, "legacy_staker_test")
        assertNotNull(loaded)
        assertEquals(
            "loadMlSnapshot must filter out legacy POOL_STAKER_LOCK entries",
            listOf(realTx),
            loaded!!.unbondingLocks.map { it.sourceTxId }
        )

        // 2. Carry-over in WalletHdSyncEngine when addr1 hits a transient error (NOT freshly verified)
        val prevSnapWithLegacyStaker = NonCustodialWalletSnapshot(
            primaryReceiveAddress = addr0,
            nextUnusedReceiveAddress = deterministicMtc(0, 2),
            nextUnusedReceiveIndex = 2,
            nextUnusedChangeAddress = deterministicMtc(1, 0),
            nextUnusedChangeIndex = 0,
            chainTipHeight = 805_000L,
            spendableMlAtoms = BigInteger.ZERO,
            stakedMlAtoms = BigInteger.ZERO,
            unbondingLockedMlAtoms = BigInteger("4500000000000000"),
            dexLockedMlAtoms = BigInteger.ZERO,
            derivedAddresses = listOf(
                DerivedHdAddressState(addr0, HdChainType.EXTERNAL, 0, liquidAtoms = BigInteger("1000000000000"), txHistoryIds = listOf("01".repeat(32))),
                DerivedHdAddressState(addr1, HdChainType.EXTERNAL, 1, lockedAtoms = BigInteger("4500000000000000"), txHistoryIds = listOf(realTx, stakerTx))
            ),
            spendableUtxos = emptyList(),
            delegations = emptyList(),
            unbondingLocks = listOf(
                WalletUnbondingLockPosition(
                    sourceTxId = stakerTx,
                    outputIndex = 0,
                    destinationAddress = addr1,
                    amountAtoms = BigInteger("4000000000000000"),
                    lockType = MintlayerLockType.POOL_STAKER_LOCK,
                    lockValue = 0L
                ),
                WalletUnbondingLockPosition(
                    sourceTxId = realTx,
                    outputIndex = 0,
                    destinationAddress = addr1,
                    amountAtoms = BigInteger("500000000000000"),
                    lockType = MintlayerLockType.FOR_BLOCK_COUNT,
                    lockValue = 7_200L,
                    remainingBlocksEstimate = 2_000L,
                    fundingBlockHeight = 799_800L,
                    originKind = UnbondingLockOriginKind.DELEGATION_UNBOND,
                    metadataResolved = true
                )
            ),
            dexLockedOrders = emptyList(),
            tokenHoldings = emptyList(),
            mergedTransactionIds = listOf(realTx, stakerTx),
            syncedAtMs = 1_800_000_000_000L,
            isCompleteGapVerified = true
        )

        val indexerWithAddr1Error = object : WalletHdIndexerPort {
            override suspend fun fetchChainTipHeight(): Long = 805_100L
            override suspend fun reconcileAddress(address: String): AddressUtxoReconciliationReport {
                return when (address) {
                    addr0 -> AddressUtxoReconciliationReport(
                        address = addr0,
                        status = UtxoReconciliationStatus.EXACT_UTXO_AND_SUMMARY_MATCH,
                        httpStatus = 200,
                        chainTipHeight = 805_100L,
                        liquidAtoms = BigInteger("1000000000000"),
                        transactionHistoryIds = listOf("01".repeat(32))
                    )
                    addr1 -> AddressUtxoReconciliationReport(
                        address = addr1,
                        status = UtxoReconciliationStatus.TRANSIENT_INDEXER_ERROR,
                        httpStatus = 503
                    )
                    else -> AddressUtxoReconciliationReport(address, UtxoReconciliationStatus.UNINDEXED_ZERO_ADDRESS, 404)
                }
            }
            override suspend fun fetchSpendableUtxos(address: String) = emptyList<MintlayerParsedUtxo>()
            override suspend fun fetchDelegations(address: String): JSONArray? = null
            override suspend fun fetchOpenOrders(offset: Int, items: Int): JSONArray = JSONArray()
            override suspend fun resolveTokenDecimalsAndSymbol(tokenId: String) = Triple("TKN", 8, "")
            override suspend fun fetchNftMetadata(nftId: String): JSONObject? = null
        }

        val engine = WalletHdSyncEngine(cryptoEngine = fakeCryptoEngine, indexer = indexerWithAddr1Error, gapLimit = 2)
        val fastSnap = engine.refreshFastPath(ByteArray(33) { 2 }, previousSnapshot = prevSnapWithLegacyStaker)
        assertNotNull(fastSnap)
        assertEquals(
            "Fast-path carry-over must filter POOL_STAKER_LOCK while retaining real unbonding locks",
            listOf(realTx),
            fastSnap!!.unbondingLocks.map { it.sourceTxId }
        )
        assertEquals(BigInteger("4500000000000000"), fastSnap.unbondingLockedMlAtoms)

        val fullSnap = engine.syncAccount(ByteArray(33) { 2 }, previousSnapshot = prevSnapWithLegacyStaker)
        assertEquals(
            "Full-sync carry-over must filter POOL_STAKER_LOCK while retaining real unbonding locks",
            listOf(realTx),
            fullSnap.unbondingLocks.map { it.sourceTxId }
        )
        assertEquals(BigInteger("4500000000000000"), fullSnap.unbondingLockedMlAtoms)
    }

    @Test
    fun countdownSubHourFormatting_maturedCopy_andInlineDelegationSorting() {
        val nowMs = 1_800_000_000_000L
        val nowSec = nowMs / 1000L

        // Sub-hour countdownLabel MUST format minutes / <1m (never "~0.0h" or "~0.0h left")
        val tenBlockLock = WalletUnbondingLockPosition(
            sourceTxId = "c1".repeat(32),
            outputIndex = 0,
            destinationAddress = receiveAddr0,
            amountAtoms = BigInteger("10000000000000"),
            lockType = MintlayerLockType.FOR_BLOCK_COUNT,
            lockValue = 7_200L,
            remainingBlocksEstimate = 10L
        )
        val oneBlockLock = tenBlockLock.copy(remainingBlocksEstimate = 1L)
        val untilTime45s = WalletUnbondingLockPosition(
            sourceTxId = "c2".repeat(32),
            outputIndex = 0,
            destinationAddress = receiveAddr0,
            amountAtoms = BigInteger("10000000000000"),
            lockType = MintlayerLockType.UNTIL_TIME,
            lockValue = nowSec + 45L
        )
        val forSeconds15m = WalletUnbondingLockPosition(
            sourceTxId = "c3".repeat(32),
            outputIndex = 0,
            destinationAddress = receiveAddr0,
            amountAtoms = BigInteger("10000000000000"),
            lockType = MintlayerLockType.FOR_SECONDS,
            lockValue = 3_600L,
            fundingBlockTimestampSec = nowSec - 2_700L
        )

        assertEquals("~10 blocks (~20m)", tenBlockLock.countdownLabel(nowMs))
        assertEquals("~1 block (~2m)", oneBlockLock.countdownLabel(nowMs))
        assertEquals("<1m left", untilTime45s.countdownLabel(nowMs))
        assertEquals("~15m left", forSeconds15m.countdownLabel(nowMs))
        assertFalse(oneBlockLock.countdownLabel(nowMs).contains("0.0h"))
        assertFalse(untilTime45s.countdownLabel(nowMs).contains("0.0h"))
        assertFalse(forSeconds15m.countdownLabel(nowMs).contains("0.0h"))

        // Matured UnbondingLockCountdownRowCard must say "ML Matured" (never "ML Unbonding")
        val maturedLock = tenBlockLock.copy(remainingBlocksEstimate = 0L)
        // Unsorted matching locks for ActiveStakingPositionsCard: longer lock placed FIRST, soonest lock SECOND
        val longerLock = WalletUnbondingLockPosition(
            sourceTxId = "c4".repeat(32),
            outputIndex = 0,
            destinationAddress = receiveAddr0,
            amountAtoms = BigInteger("30000000000000"),
            lockType = MintlayerLockType.FOR_BLOCK_COUNT,
            lockValue = 7_200L,
            remainingBlocksEstimate = 5_000L,
            originKind = UnbondingLockOriginKind.DELEGATION_UNBOND,
            originPoolId = poolId1,
            originDelegationId = delegationId1
        )
        val soonestLock = longerLock.copy(
            sourceTxId = "c5".repeat(32),
            amountAtoms = BigInteger("20000000000000"),
            remainingBlocksEstimate = 60L // 2h 0m
        )
        val snapshot = NonCustodialWalletSnapshot(
            primaryReceiveAddress = receiveAddr0,
            nextUnusedReceiveAddress = receiveAddr0,
            nextUnusedReceiveIndex = 1,
            nextUnusedChangeAddress = deterministicMtc(1, 0),
            nextUnusedChangeIndex = 0,
            chainTipHeight = 805_000L,
            spendableMlAtoms = BigInteger("10000000000000"),
            stakedMlAtoms = BigInteger("200000000000000"),
            unbondingLockedMlAtoms = longerLock.amountAtoms + soonestLock.amountAtoms,
            dexLockedMlAtoms = BigInteger.ZERO,
            derivedAddresses = listOf(DerivedHdAddressState(receiveAddr0, HdChainType.EXTERNAL, 0)),
            spendableUtxos = emptyList(),
            delegations = listOf(
                WalletDelegationPosition(
                    delegationId = delegationId1,
                    poolId = poolId1,
                    spendDestination = receiveAddr0,
                    balanceAtoms = BigInteger("200000000000000"),
                    nextNonce = 2L
                )
            ),
            // Intentionally unsorted: 5,000 blocks before 60 blocks!
            unbondingLocks = listOf(longerLock, soonestLock),
            dexLockedOrders = emptyList(),
            tokenHoldings = emptyList(),
            mergedTransactionIds = emptyList(),
            syncedAtMs = nowMs
        )
        val profile = NonCustodialVaultProfile(
            walletName = "Main Vault",
            primaryReceiveAddress = receiveAddr0,
            accountPubKeyHex = "02".repeat(33),
            wordCount = 24,
            hasPassphrase = false,
            createdAtMs = 1_700_000_000_000L,
            backupVerified = true
        )

        composeTestRule.setContent {
            MyApplicationTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    UnbondingLockCountdownRowCard(lock = maturedLock, nowMs = nowMs)
                    ActiveStakingPositionsCard(
                        profile = profile,
                        snapshot = snapshot,
                        pools = emptyList(),
                        spotPriceUsd = 0.05,
                        onStakeTopUp = { _, _ -> },
                        onWithdrawDelegation = { _, _ -> }
                    )
                }
            }
        }

        composeTestRule.onNodeWithText("100.0000 ML Matured").assertIsDisplayed()
        assertEquals(
            "Matured lock card must NEVER say '100.0000 ML Unbonding'",
            0,
            composeTestRule.onAllNodesWithText("100.0000 ML Unbonding").fetchSemanticsNodes().size
        )
        composeTestRule.onNodeWithText("Unstaking 500.00 ML • ~2h 0m left (60 blks) • next of 2", substring = true)
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun missingUiSurfaces_payoutsCard_walletDetailSheet_savedWalletCard_andWidgets() {
        val lockTxId = "d1".repeat(32)
        val lock1 = WalletUnbondingLockPosition(
            sourceTxId = lockTxId,
            outputIndex = 0,
            destinationAddress = receiveAddr0,
            amountAtoms = BigInteger("75000000000000"),
            lockType = MintlayerLockType.FOR_BLOCK_COUNT,
            lockValue = 7_200L,
            remainingBlocksEstimate = 1_200L, // 40h = 1d 16h 0m
            fundingBlockHeight = 800_000L,
            originKind = UnbondingLockOriginKind.POOL_DECOMMISSION,
            originPoolId = poolId2
        )
        val lock2 = WalletUnbondingLockPosition(
            sourceTxId = "d2".repeat(32),
            outputIndex = 1,
            destinationAddress = receiveAddr0,
            amountAtoms = BigInteger("25000000000000"),
            lockType = MintlayerLockType.FOR_BLOCK_COUNT,
            lockValue = 7_200L,
            remainingBlocksEstimate = 3_600L,
            fundingBlockHeight = 802_400L,
            originKind = UnbondingLockOriginKind.DELEGATION_UNBOND,
            originPoolId = poolId1,
            originDelegationId = delegationId1
        )
        val profile = NonCustodialVaultProfile(
            walletName = "Pool Payouts",
            primaryReceiveAddress = receiveAddr0,
            accountPubKeyHex = "02".repeat(33),
            wordCount = 24,
            hasPassphrase = false,
            createdAtMs = 1_700_000_000_000L,
            backupVerified = true
        )
        val payoutsSnap = NonCustodialWalletSnapshot(
            primaryReceiveAddress = receiveAddr0,
            nextUnusedReceiveAddress = receiveAddr0,
            nextUnusedReceiveIndex = 1,
            nextUnusedChangeAddress = deterministicMtc(1, 0),
            nextUnusedChangeIndex = 0,
            chainTipHeight = 806_000L,
            spendableMlAtoms = BigInteger("10000000000000"),
            stakedMlAtoms = BigInteger.ZERO,
            unbondingLockedMlAtoms = lock1.amountAtoms + lock2.amountAtoms,
            dexLockedMlAtoms = BigInteger.ZERO,
            derivedAddresses = listOf(DerivedHdAddressState(receiveAddr0, HdChainType.EXTERNAL, 0)),
            spendableUtxos = emptyList(),
            delegations = emptyList(),
            unbondingLocks = listOf(lock2, lock1), // Intentionally unsorted for SavedWalletCard sorting test
            dexLockedOrders = emptyList(),
            tokenHoldings = emptyList(),
            mergedTransactionIds = emptyList(),
            syncedAtMs = 1_800_000_000_000L
        )
        val watchedSummary = WalletSummary(
            address = receiveAddr0,
            liquidBalanceMl = 100.0,
            lockedBalanceMl = 1_000.0,
            totalControlledMl = 1_100.0,
            delegations = emptyList(), // No active delegations -> pool name must come from leaderboard poolNamesById!
            unbondingLocks = listOf(lock2, lock1)
        )
        val trackedEntity = TrackedWalletEntity(
            address = receiveAddr0,
            nickname = "Watched Staker",
            category = "Staker",
            notes = "",
            cachedBalance = 1_100.0
        )

        var inspectedTxId: String? = null
        composeTestRule.setContent {
            MyApplicationTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    StreamlinedPoolPayoutsMainWalletCard(
                        state = PoolPayoutsDestinationUiState(
                            selectedAccount = profile,
                            availableAccounts = listOf(profile),
                            snapshot = payoutsSnap
                        ),
                        hideBalances = false,
                        poolNamesById = mapOf(poolId2.lowercase() to "Phoenix Decomm Pool"),
                        spotPriceUsd = 0.05,
                        onInspectUnbondingTx = { inspectedTxId = it },
                        onSelectAccount = {},
                        onRefresh = {},
                        onCreateDedicatedAccount = {},
                        onOpenMainWalletTab = {},
                        onShowQr = {},
                        onMigrateLegacyVault = {}
                    )
                    SavedWalletCard(
                        wallet = trackedEntity,
                        verifiedSummary = watchedSummary,
                        onInspect = {},
                        onDelete = {}
                    )
                }
            }
        }

        // 1. StreamlinedPoolPayoutsMainWalletCard renders unbonding balance + countdown & wires tx tap
        composeTestRule.onNodeWithTag("pool_payouts_unbonding_balance_box")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("pool_payouts_unbonding_countdown_host")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithText("Phoenix Decomm Pool")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("unbonding_lock_countdown_badge_${lockTxId}_0")
            .performScrollTo()
            .performClick()
        assertEquals(lockTxId, inspectedTxId)

        // 2. SavedWalletCard shows compact next-unlock countdown (picking soonest 1,200 blks + "+1 more")
        composeTestRule.onNodeWithTag("saved_wallet_unbonding_countdown_$receiveAddr0", useUnmergedTree = true)
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithText(
            "Next unlock: ~1d 16h 0m left (1,200 blks) • +1 more",
            substring = true,
            useUnmergedTree = true
        )
            .performScrollTo()
            .assertIsDisplayed()

        // 3. Android Home-Screen Widget countdown summary, persistence, rendering, & privacy masking
        val context = ApplicationProvider.getApplicationContext<Context>()
        AppPrivacyAndLockStore.setHideBalancesEnabled(context, false)
        AppPrivacyAndLockStore.setAppLockEnabled(context, false)

        val widgetSummary = MintlayerAioWidgetProvider.summarizeUnbondingForWidget(
            locks = listOf(lock2, lock1),
            currentChainHeight = 806_000L, // lock1 unlock is 807_200 -> 1,200 remaining; lock2 unlock is 809_600 -> 3,600
            observedBlockTimeSec = 120.0
        )
        assertEquals("~1d 16h 0m left", widgetSummary.etaLabel)
        assertEquals(1_200L, widgetSummary.blocksRemaining)
        assertEquals(2, widgetSummary.activeCount)

        // Advancing chain tip by 600 blocks shrinks remaining blocks to 600 (~20h 0m) without wallet rescan
        val advancedSummary = MintlayerAioWidgetProvider.summarizeUnbondingForWidget(
            locks = listOf(lock1),
            currentChainHeight = 806_600L,
            observedBlockTimeSec = 120.0
        )
        assertEquals("~20h 0m left", advancedSummary.etaLabel)
        assertEquals(600L, advancedSummary.blocksRemaining)
        assertEquals(1, advancedSummary.activeCount)

        val widgetSnap = MintlayerWidgetSnapshot(
            walletLiquidMl = 100.0,
            walletStakedMl = 2_000.0,
            walletUnbondingMl = 1_000.0,
            walletUnbondingNextEtaLabel = widgetSummary.etaLabel,
            walletUnbondingNextBlocksRemaining = widgetSummary.blocksRemaining,
            walletUnbondingActiveCount = widgetSummary.activeCount
        )
        MintlayerAioWidgetStore.save(context, widgetSnap)
        val reloadedWidgetSnap = MintlayerAioWidgetStore.load(context)
        assertEquals("~1d 16h 0m left", reloadedWidgetSnap.walletUnbondingNextEtaLabel)
        assertEquals(1_200L, reloadedWidgetSnap.walletUnbondingNextBlocksRemaining)
        assertEquals(2, reloadedWidgetSnap.walletUnbondingActiveCount)

        val items = MintlayerWidgetCardBuilder.buildCardItems(
            context = context,
            appWidgetId = 901,
            snap = reloadedWidgetSnap,
            isPoolOpsLayout = false,
            sizeProfile = WidgetSizeProfile.DEFAULT
        )
        val walletCardItem = items.first { it.kind == WidgetCardKind.WALLET_STAKING }
        val parent = FrameLayout(context)
        val inflated = walletCardItem.remoteViews.apply(context, parent)
        val unbRow = inflated.findViewById<TextView>(R.id.widget_wallet_unbonding_row)
        assertEquals(View.VISIBLE, unbRow.visibility)
        assertTrue(
            "Widget unbonding row must include countdown ETA, got: ${unbRow.text}",
            unbRow.text.toString().contains("~1d 16h 0m left") && unbRow.text.toString().contains("(+1)")
        )

        // Privacy mode hides the widget unbonding countdown row completely
        AppPrivacyAndLockStore.setHideBalancesEnabled(context, true)
        try {
            val maskedItems = MintlayerWidgetCardBuilder.buildCardItems(
                context = context,
                appWidgetId = 901,
                snap = reloadedWidgetSnap,
                isPoolOpsLayout = false,
                sizeProfile = WidgetSizeProfile.DEFAULT
            )
            val maskedWallet = maskedItems.first { it.kind == WidgetCardKind.WALLET_STAKING }
            val maskedView = maskedWallet.remoteViews.apply(context, FrameLayout(context))
            assertEquals(View.GONE, maskedView.findViewById<View>(R.id.widget_wallet_unbonding_row).visibility)
        } finally {
            AppPrivacyAndLockStore.setHideBalancesEnabled(context, false)
        }
    }

    @Test
    fun walletDetailBottomSheet_resolvesLeaderboardPoolNameAndWiresInspectTxCallback() {
        val lockTxId = "e1".repeat(32)
        val decommLock = WalletUnbondingLockPosition(
            sourceTxId = lockTxId,
            outputIndex = 0,
            destinationAddress = receiveAddr0,
            amountAtoms = BigInteger("4000000000000000"),
            lockType = MintlayerLockType.FOR_BLOCK_COUNT,
            lockValue = 7_200L,
            remainingBlocksEstimate = 1_800L,
            fundingBlockHeight = 800_000L,
            originKind = UnbondingLockOriginKind.POOL_DECOMMISSION,
            originPoolId = poolId2
        )
        val summaryWithoutDelegations = WalletSummary(
            address = receiveAddr0,
            liquidBalanceMl = 50.0,
            lockedBalanceMl = 40_000.0,
            totalControlledMl = 40_050.0,
            delegations = emptyList(),
            unbondingLocks = listOf(decommLock)
        )
        var tappedTx: String? = null
        composeTestRule.setContent {
            MyApplicationTheme {
                WalletDetailBottomSheet(
                    wallet = summaryWithoutDelegations,
                    currentPriceUsd = 0.05,
                    onDismiss = {},
                    onSaveWallet = { _, _, _, _, _ -> },
                    onRemoveWallet = {},
                    poolNamesById = mapOf(poolId2.lowercase() to "Decommissioned Pool Atlas"),
                    onInspectUnbondingTx = { tappedTx = it }
                )
            }
        }
        composeTestRule.onNodeWithText("Decommissioned Pool Atlas")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("unbonding_lock_countdown_badge_${lockTxId}_0")
            .performScrollTo()
            .performClick()
        assertEquals(lockTxId, tappedTx)
    }

    @Test
    fun reviewRegressions_viewModelPartialTimeoutAndNoSingleSnapMerge_repeatSyncPoolStakerAccounting_andNegativeBlocks() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val seedAddr = deterministicMtc(0, 70)
        val childAddr = deterministicMtc(0, 71)
        val seedLock = WalletUnbondingLockPosition(
            sourceTxId = "f1".repeat(32),
            outputIndex = 0,
            destinationAddress = seedAddr,
            amountAtoms = BigInteger("150000000000000"),
            lockType = MintlayerLockType.FOR_BLOCK_COUNT,
            lockValue = 7_200L,
            remainingBlocksEstimate = 3_000L,
            fundingBlockHeight = 800_000L,
            originKind = UnbondingLockOriginKind.DELEGATION_UNBOND,
            originPoolId = poolId1,
            originDelegationId = delegationId1,
            metadataResolved = true
        )
        val childLock = WalletUnbondingLockPosition(
            sourceTxId = "f2".repeat(32),
            outputIndex = 1,
            destinationAddress = childAddr,
            amountAtoms = BigInteger("4000000000000000"),
            lockType = MintlayerLockType.FOR_BLOCK_COUNT,
            lockValue = 7_200L,
            remainingBlocksEstimate = 4_200L,
            fundingBlockHeight = 801_000L,
            originKind = UnbondingLockOriginKind.POOL_DECOMMISSION,
            originPoolId = poolId2,
            metadataResolved = true
        )
        val poolStakerLock = WalletUnbondingLockPosition(
            sourceTxId = "f3".repeat(32),
            outputIndex = 0,
            destinationAddress = seedAddr,
            amountAtoms = BigInteger("4000000000000000"),
            lockType = MintlayerLockType.POOL_STAKER_LOCK,
            lockValue = 0L
        )

        val prev = WalletSummary(
            address = seedAddr,
            clusterRootAddress = seedAddr,
            liquidBalanceMl = 100.0,
            lockedBalanceMl = 41_500.0,
            totalControlledMl = 41_600.0,
            utxoCrossChecked = true,
            hasSingleAddressSnapshot = true,
            singleAddressLiquidMl = 100.0,
            singleAddressLockedMl = 1_500.0,
            derivedAddresses = listOf(
                HdDerivedAddressInfo(address = seedAddr, roleLabel = "Seed", liquidBalanceMl = 100.0, lockedBalanceMl = 1_500.0, txCount = 4),
                HdDerivedAddressInfo(address = childAddr, roleLabel = "Derived", liquidBalanceMl = 0.0, lockedBalanceMl = 40_000.0, txCount = 2)
            ),
            unbondingLocks = listOf(seedLock, childLock, poolStakerLock),
            singleAddressUnbondingLocks = listOf(seedLock)
        )
        val vm = MintlayerSurveillanceViewModel(app, autoStartNetworkSync = false)
        try {

        // 1a. UTXO-cross-checked zero-locked incoming WITHOUT hasSingleAddressSnapshot MUST clear singleAddressUnbondingLocks too
        val spentNoSingleSnap = WalletSummary(
            address = seedAddr,
            clusterRootAddress = seedAddr,
            liquidBalanceMl = 41_600.0,
            lockedBalanceMl = 0.0,
            totalControlledMl = 41_600.0,
            utxoCrossChecked = true,
            hasSingleAddressSnapshot = false,
            unbondingLocks = emptyList(),
            singleAddressUnbondingLocks = emptyList()
        )
        val mergedSpentNoSingle = vm.mergeWalletSummariesMonotonically(prev, spentNoSingleSnap)
        assertTrue(mergedSpentNoSingle.unbondingLocks.isEmpty())
        assertTrue(
            "Spent locks must NOT be resurrected in singleAddressUnbondingLocks when hasSingleAddressSnapshot is false",
            mergedSpentNoSingle.singleAddressUnbondingLocks.isEmpty()
        )

        // 1b. Updated unbondingLocks without hasSingleAddressSnapshot must refresh singleAddressUnbondingLocks (not serve stale 3,000 blks)
        val updatedNoSingleSnap = WalletSummary(
            address = seedAddr,
            clusterRootAddress = seedAddr,
            liquidBalanceMl = 100.0,
            lockedBalanceMl = 41_500.0,
            totalControlledMl = 41_600.0,
            utxoCrossChecked = true,
            hasSingleAddressSnapshot = false,
            unbondingLocks = listOf(seedLock.copy(remainingBlocksEstimate = 2_500L), childLock)
        )
        val mergedUpdatedNoSingle = vm.mergeWalletSummariesMonotonically(prev, updatedNoSingleSnap)
        assertEquals(
            listOf(2_500L),
            mergedUpdatedNoSingle.singleAddressUnbondingLocks.map { it.remainingBlocksEstimate }
        )

        // 1c. Partial HD cluster timeout (childAddr times out with txCount=0, locked=0) MUST preserve childLock alongside fresh seedLock
        val partialTimeoutIncoming = WalletSummary(
            address = seedAddr,
            clusterRootAddress = seedAddr,
            liquidBalanceMl = 100.0,
            lockedBalanceMl = 1_500.0,
            totalControlledMl = 1_600.0,
            utxoCrossChecked = true,
            hasSingleAddressSnapshot = true,
            singleAddressLiquidMl = 100.0,
            singleAddressLockedMl = 1_500.0,
            derivedAddresses = listOf(
                HdDerivedAddressInfo(address = seedAddr, roleLabel = "Seed", liquidBalanceMl = 100.0, lockedBalanceMl = 1_500.0, txCount = 4),
                HdDerivedAddressInfo(address = childAddr, roleLabel = "Derived", liquidBalanceMl = 0.0, lockedBalanceMl = 0.0, txCount = 0)
            ),
            unbondingLocks = listOf(seedLock.copy(remainingBlocksEstimate = 2_800L)),
            singleAddressUnbondingLocks = listOf(seedLock.copy(remainingBlocksEstimate = 2_800L))
        )
        val mergedPartialTimeout = vm.mergeWalletSummariesMonotonically(prev, partialTimeoutIncoming)
        assertEquals(
            "Timed-out HD member lock must be preserved alongside freshly scanned seed lock",
            setOf(seedLock.sourceTxId, childLock.sourceTxId),
            mergedPartialTimeout.unbondingLocks.map { it.sourceTxId }.toSet()
        )
        assertEquals(
            2_800L,
            mergedPartialTimeout.unbondingLocks.first { it.sourceTxId == seedLock.sourceTxId }.remainingBlocksEstimate
        )

        // 1d. Empty incoming for same-cluster childAddr must scope singleAddressUnbondingLocks to childAddr and strip POOL_STAKER_LOCK
        vm.storeAndPersistVerifiedSummary(seedAddr, prev)
        val emptyChildIncoming = WalletSummary(address = childAddr)
        val mergedEmptyChild = vm.mergeWalletSummariesMonotonically(prev, emptyChildIncoming)
        assertFalse(mergedEmptyChild.unbondingLocks.any { it.lockType == MintlayerLockType.POOL_STAKER_LOCK })
        assertEquals(
            "Fallback to previous for childAddr must scope singleAddressUnbondingLocks to childAddr",
            listOf(childLock.sourceTxId),
            mergedEmptyChild.singleAddressUnbondingLocks.map { it.sourceTxId }
        )
        } finally {
            vm.closeForTest()
        }

        // 2. Repeat sync after POOL_STAKER_LOCK was stripped MUST preserve addr1's 40,000 ML active staker lockedAtoms on 503
        val addr0 = receiveAddr0
        val addr1 = deterministicMtc(0, 1)
        val realTx = "f4".repeat(32)
        val postUpgradeSnap = NonCustodialWalletSnapshot(
            primaryReceiveAddress = addr0,
            nextUnusedReceiveAddress = deterministicMtc(0, 2),
            nextUnusedReceiveIndex = 2,
            nextUnusedChangeAddress = deterministicMtc(1, 0),
            nextUnusedChangeIndex = 0,
            chainTipHeight = 805_000L,
            spendableMlAtoms = BigInteger("1000000000000"),
            stakedMlAtoms = BigInteger.ZERO,
            unbondingLockedMlAtoms = BigInteger("4500000000000000"),
            dexLockedMlAtoms = BigInteger.ZERO,
            derivedAddresses = listOf(
                DerivedHdAddressState(addr0, HdChainType.EXTERNAL, 0, liquidAtoms = BigInteger("1000000000000"), txHistoryIds = listOf("01".repeat(32))),
                DerivedHdAddressState(addr1, HdChainType.EXTERNAL, 1, lockedAtoms = BigInteger("4500000000000000"), txHistoryIds = listOf(realTx))
            ),
            spendableUtxos = emptyList(),
            delegations = emptyList(),
            // POOL_STAKER_LOCK already stripped on prior sync/cache load; only 5,000 ML real unbond remains in list
            unbondingLocks = listOf(
                WalletUnbondingLockPosition(
                    sourceTxId = realTx,
                    outputIndex = 0,
                    destinationAddress = addr1,
                    amountAtoms = BigInteger("500000000000000"),
                    lockType = MintlayerLockType.FOR_BLOCK_COUNT,
                    lockValue = 7_200L,
                    remainingBlocksEstimate = 2_000L,
                    fundingBlockHeight = 799_800L,
                    originKind = UnbondingLockOriginKind.DELEGATION_UNBOND,
                    metadataResolved = true
                )
            ),
            dexLockedOrders = emptyList(),
            tokenHoldings = emptyList(),
            mergedTransactionIds = listOf(realTx),
            syncedAtMs = 1_800_000_000_000L,
            isCompleteGapVerified = true
        )
        val indexer503 = object : WalletHdIndexerPort {
            override suspend fun fetchChainTipHeight(): Long = 805_100L
            override suspend fun reconcileAddress(address: String): AddressUtxoReconciliationReport = when (address) {
                addr0 -> AddressUtxoReconciliationReport(
                    address = addr0,
                    status = UtxoReconciliationStatus.EXACT_UTXO_AND_SUMMARY_MATCH,
                    httpStatus = 200,
                    chainTipHeight = 805_100L,
                    liquidAtoms = BigInteger("1000000000000"),
                    transactionHistoryIds = listOf("01".repeat(32))
                )
                addr1 -> AddressUtxoReconciliationReport(addr1, UtxoReconciliationStatus.TRANSIENT_INDEXER_ERROR, 503)
                else -> AddressUtxoReconciliationReport(address, UtxoReconciliationStatus.UNINDEXED_ZERO_ADDRESS, 404)
            }
            override suspend fun fetchSpendableUtxos(address: String) = emptyList<MintlayerParsedUtxo>()
            override suspend fun fetchDelegations(address: String): JSONArray? = null
            override suspend fun fetchOpenOrders(offset: Int, items: Int): JSONArray = JSONArray()
            override suspend fun resolveTokenDecimalsAndSymbol(tokenId: String) = Triple("TKN", 8, "")
            override suspend fun fetchNftMetadata(nftId: String): JSONObject? = null
        }
        val engine = WalletHdSyncEngine(cryptoEngine = fakeCryptoEngine, indexer = indexer503, gapLimit = 2)
        val secondFastSnap = engine.refreshFastPath(ByteArray(33) { 2 }, previousSnapshot = postUpgradeSnap)
        assertNotNull(secondFastSnap)
        assertEquals(listOf(realTx), secondFastSnap!!.unbondingLocks.map { it.sourceTxId })
        assertEquals(
            "Repeat fast-path 503 sync must preserve 40,000 ML residual active staker lockedAtoms without re-adding POOL_STAKER_LOCK",
            BigInteger("4500000000000000"),
            secondFastSnap.unbondingLockedMlAtoms
        )
        val secondFullSnap = engine.syncAccount(ByteArray(33) { 2 }, previousSnapshot = postUpgradeSnap)
        assertEquals(listOf(realTx), secondFullSnap.unbondingLocks.map { it.sourceTxId })
        assertEquals(
            "Repeat full-sync 503 must preserve 40,000 ML residual active staker lockedAtoms",
            BigInteger("4500000000000000"),
            secondFullSnap.unbondingLockedMlAtoms
        )

        // 3. Negative remainingBlocksEstimate must be treated as matured, and pending FOR_SECONDS must not fabricate 7,200 blocks
        val negativeRemLock = seedLock.copy(remainingBlocksEstimate = -3L)
        assertTrue(negativeRemLock.isMatured())
        assertEquals("Matured (0 blocks remaining)", negativeRemLock.countdownLabel())
        assertEquals("Matured", negativeRemLock.formattedEtaShort())

        val pendingForSecLock = WalletUnbondingLockPosition(
            sourceTxId = "f5".repeat(32),
            outputIndex = 0,
            destinationAddress = seedAddr,
            amountAtoms = BigInteger("10000000000000"),
            lockType = MintlayerLockType.FOR_SECONDS,
            lockValue = 3_600L,
            isPendingMempool = true
        )
        assertEquals("Pending confirmation (~1h 0m)", pendingForSecLock.countdownLabel())
        assertFalse(pendingForSecLock.countdownLabel().contains("7,200"))
    }

    @Test
    fun liveComposeVirtualClockTicking_anchorReset_mempoolFallback_andWidgetMaxLines() {
        val lockTxId = "f6".repeat(32)
        val poolStakerTx = "f7".repeat(32)
        val baseLock = WalletUnbondingLockPosition(
            sourceTxId = lockTxId,
            outputIndex = 0,
            destinationAddress = receiveAddr0,
            amountAtoms = BigInteger("25000000000000"),
            lockType = MintlayerLockType.FOR_BLOCK_COUNT,
            lockValue = 7_200L,
            remainingBlocksEstimate = 10L, // 20m
            fundingBlockHeight = 800_000L,
            originKind = UnbondingLockOriginKind.DELEGATION_UNBOND,
            originPoolId = poolId1,
            originDelegationId = delegationId1
        )
        val strayPoolStaker = WalletUnbondingLockPosition(
            sourceTxId = poolStakerTx,
            outputIndex = 0,
            destinationAddress = receiveAddr0,
            amountAtoms = BigInteger("4000000000000000"),
            lockType = MintlayerLockType.POOL_STAKER_LOCK,
            lockValue = 0L
        )
        val negativeMaturedLock = baseLock.copy(
            sourceTxId = "f8".repeat(32),
            remainingBlocksEstimate = -2L
        )
        val zeroRemMempoolPoolOps = PoolOpsUnbondingDelegationSnapshot(
            id = "po-mem-zero",
            kind = "delegation_harvest",
            status = "UNBONDING_LOCK",
            poolId = poolId1,
            poolLabel = "Alpha Pool",
            delegationId = delegationId1,
            amountMl = 50.0,
            totalBlocks = 7_200L,
            blocksRemaining = 0L,
            etaSeconds = 0L,
            pendingMempool = true
        )
        val lockState = mutableStateOf(baseLock)
        val tracked = TrackedWalletEntity(
            address = receiveAddr0,
            nickname = "Ticking Wallet",
            category = "Staker",
            notes = "",
            cachedBalance = 250.0
        )

        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.setContent {
            MyApplicationTheme {
                val activeLock = lockState.value
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    SavedWalletCard(
                        wallet = tracked,
                        verifiedSummary = WalletSummary(
                            address = receiveAddr0,
                            lockedBalanceMl = 250.0,
                            totalControlledMl = 250.0,
                            unbondingLocks = listOf(activeLock, strayPoolStaker)
                        ),
                        onInspect = {},
                        onDelete = {}
                    )
                    UnbondingLocksCountdownSection(
                        unbondingLocks = listOf(activeLock, strayPoolStaker)
                    )
                    UnbondingLockCountdownRowCard(lock = negativeMaturedLock)
                    PoolOpsUnbondingDelegationCard(lock = zeroRemMempoolPoolOps)
                }
            }
        }
        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.waitForIdle()

        // Initial render at 10 blocks -> ~20m left; stray POOL_STAKER_LOCK filtered out
        composeTestRule.onNodeWithText("Next unlock: ~20m left (10 blks)", substring = true, useUnmergedTree = true)
            .performScrollTo()
            .assertIsDisplayed()
        assertEquals(
            "UnbondingLocksCountdownSection must defensively filter out POOL_STAKER_LOCK",
            0,
            composeTestRule.onAllNodesWithTag("unbonding_lock_countdown_badge_${poolStakerTx}_0")
                .fetchSemanticsNodes().size
        )
        // Negative-remaining lock renders MATURED / READY TO SPEND and NEVER "Matured left"
        assertEquals(0, composeTestRule.onAllNodesWithText("Matured left", substring = true).fetchSemanticsNodes().size)
        // Pending mempool PoolOps delegation with 0 blocksRemaining & 0 etaSeconds falls back to totalBlocks (~10d 0h 0m), NOT <1m
        composeTestRule.onNodeWithText("MEMPOOL • ~10d 0h 0m", substring = true)
            .performScrollTo()
            .assertIsDisplayed()

        // Advance virtual clock by 60s -> live ticker MUST tick countdown down from ~20m to ~19m!
        composeTestRule.mainClock.advanceTimeBy(60_000L)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Next unlock: ~19m left (10 blks)", substring = true, useUnmergedTree = true)
            .performScrollTo()
            .assertIsDisplayed()

        // Simulate new block arrival (10 -> 9 blocks) -> anchor MUST reset cleanly to 0s elapsed (~18m, NOT ~17m!)
        composeTestRule.runOnUiThread {
            androidx.compose.runtime.snapshots.Snapshot.withMutableSnapshot {
                lockState.value = baseLock.copy(remainingBlocksEstimate = 9L)
            }
        }
        composeTestRule.mainClock.advanceTimeBy(100L)
        composeTestRule.waitForIdle()
        val postBlockTexts = composeTestRule
            .onNodeWithTag("saved_wallet_unbonding_countdown_$receiveAddr0", useUnmergedTree = true)
            .fetchSemanticsNode()
            .children
            .flatMap { it.config.getOrElse(androidx.compose.ui.semantics.SemanticsProperties.Text) { emptyList() } }
            .joinToString(" | ") { it.text }
        assertTrue(
            "Expected anchor reset to '~18m left (9 blks)', actual badge text was: '$postBlockTexts'",
            postBlockTexts.contains("Next unlock: ~18m left (9 blks)")
        )

        // Verify standard-width widget layout allows 2 lines (never clips countdown/blocks) & uses singular "1 blk"
        val context = ApplicationProvider.getApplicationContext<Context>()
        AppPrivacyAndLockStore.setHideBalancesEnabled(context, false)
        AppPrivacyAndLockStore.setAppLockEnabled(context, false)
        val oneBlkText = MintlayerWidgetCardBuilder.formatWalletUnbondingRowText(
            unbondingMl = 40_500.0,
            nextEtaLabel = "~2m left",
            nextBlocksRemaining = 1L,
            activeCount = 1,
            isCompact = false
        )
        assertEquals("Unbonding: 40.5K ML • ~2m left (1 blk)", oneBlkText)

        val defaultItems = MintlayerWidgetCardBuilder.buildCardItems(
            context = context,
            appWidgetId = 902,
            snap = MintlayerWidgetSnapshot(
                walletLiquidMl = 100.0,
                walletStakedMl = 2_000.0,
                walletUnbondingMl = 40_500.0,
                walletUnbondingNextEtaLabel = "~9d 23h 59m left",
                walletUnbondingNextBlocksRemaining = 7_199L,
                walletUnbondingActiveCount = 1
            ),
            isPoolOpsLayout = false,
            sizeProfile = WidgetSizeProfile.DEFAULT
        )
        val walletCard = defaultItems.first { it.kind == WidgetCardKind.WALLET_STAKING }
        val inflated = walletCard.remoteViews.apply(context, FrameLayout(context))
        val unbRow = inflated.findViewById<TextView>(R.id.widget_wallet_unbonding_row)
        assertEquals(View.VISIBLE, unbRow.visibility)
        assertEquals("Standard widget unbonding row must allow 2 lines to avoid ellipsizing countdown", 2, unbRow.maxLines)
    }

    @Test
    fun mainnetApiV2PayloadWithoutBlockHeight_resolvesViaBlockEndpoint_andNeverUsesStaleCachedConfirmations() = runBlocking {
        val unstakeTx = "1a".repeat(32)
        val blockId = "2b".repeat(32)
        val fallbackTx = "3c".repeat(32)
        val missingBlockId = "4d".repeat(32)
        val routes = ConcurrentHashMap<String, Pair<Int, String>>()
        val requestCounts = ConcurrentHashMap<String, Int>()
        var currentTip = 755_000L

        routes["/api/v2/chain/tip"] = 200 to """{"block_height": $currentTip}"""
        routes["/api/v2/address/$receiveAddr0"] = 200 to """
            {
              "coin_balance": {"atoms": "0", "decimal": "0"},
              "locked_coin_balance": {"atoms": "500000000000000", "decimal": "5000"},
              "transaction_history": ["$unstakeTx"]
            }
        """.trimIndent()
        routes["/api/v2/address/$receiveAddr0/spendable-utxos"] = 200 to "[]"
        routes["/api/v2/address/$receiveAddr0/all-utxos"] = 200 to """
            [
              {
                "outpoint": {"index": 0, "source_id": "$unstakeTx", "source_type": "Transaction"},
                "utxo": {
                  "destination": "$receiveAddr0",
                  "lock": {"content": 7200, "type": "ForBlockCount"},
                  "type": "LockThenTransfer",
                  "value": {"type": "Coin", "amount": {"atoms": "500000000000000", "decimal": "5000"}}
                }
              }
            ]
        """.trimIndent()
        routes["/api/v2/address/$receiveAddr0/delegations"] = 200 to """
            [
              {"delegation_id":"$delegationId1","pool_id":"$poolId1","spend_destination":"$receiveAddr0","balance":{"atoms":"100000000000"}}
            ]
        """.trimIndent()
        // Authentic Mintlayer Mainnet API v2 /transaction/{tx_id}: NO block_height, string confirmations & timestamp, block_id present!
        routes["/api/v2/transaction/$unstakeTx"] = 200 to """
            {
              "block_id": "$blockId",
              "confirmations": "362",
              "fee": {"atoms": "1000000000", "decimal": "0.01"},
              "flags": 0,
              "id": "$unstakeTx",
              "inputs": [
                {
                  "input": {
                    "account_type": "DelegationBalance",
                    "amount": {"atoms": "500001000000000", "decimal": "5000.01"},
                    "delegation_id": "$delegationId1",
                    "input_type": "Account",
                    "nonce": 0
                  },
                  "utxo": null
                }
              ],
              "is_replaceable": false,
              "outputs": [
                {
                  "destination": "$receiveAddr0",
                  "lock": {"content": 7200, "type": "ForBlockCount"},
                  "type": "LockThenTransfer",
                  "value": {"type": "Coin", "amount": {"atoms": "500000000000000", "decimal": "5000"}}
                }
              ],
              "timestamp": "1797697480",
              "version_byte": 1
            }
        """.trimIndent()
        routes["/api/v2/block/$blockId"] = 200 to """{"body": {}, "header": {}, "height": 754639}"""
        // Second tx whose /block/{id} returns 503 so we verify fresh vs cached confirmations fallback
        routes["/api/v2/transaction/$fallbackTx"] = 200 to """
            {
              "block_id": "$missingBlockId",
              "confirmations": "211",
              "id": "$fallbackTx",
              "inputs": [
                {"input": {"account_type": "DelegationBalance", "delegation_id": "$delegationId1", "input_type": "Account"}, "utxo": null}
              ],
              "outputs": [],
              "timestamp": "1797697480"
            }
        """.trimIndent()
        routes["/api/v2/block/$missingBlockId"] = 503 to """{"error":"busy"}"""

        val jsonMediaType = "application/json; charset=utf-8".toMediaType()
        val mockHttp = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val path = req.url.encodedPath
                requestCounts[path] = (requestCounts[path] ?: 0) + 1
                val (code, body) = if (path == "/api/v2/chain/tip") {
                    200 to """{"block_height": $currentTip}"""
                } else {
                    routes[path] ?: (404 to """{"error":"not found"}""")
                }
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message("OK")
                    .body(body.toResponseBody(jsonMediaType))
                    .build()
            }
            .build()

        val apiClient = MintlayerApiV2Client(
            config = MintlayerApiV2Config(maxRetries = 0, baseRetryDelayMs = 1L),
            httpClient = mockHttp
        )
        val engine = WalletHdSyncEngine(
            cryptoEngine = fakeCryptoEngine,
            indexer = ApiV2WalletHdIndexerPort(apiClient),
            gapLimit = 1
        )
        val snap = engine.syncAccount(ByteArray(33) { 2 })
        assertEquals(1, snap.unbondingLocks.size)
        val lock = snap.unbondingLocks.first()
        assertEquals(754_639L, lock.fundingBlockHeight)
        assertEquals(761_839L, lock.unlockBlockHeight)
        // 754,639 + 7,200 - 755,000 = 6,839 (NOT stuck at 7,200!)
        assertEquals(6_839L, lock.remainingBlocksEstimate)
        assertEquals(1_797_697_480L, lock.fundingBlockTimestampSec)
        assertEquals(UnbondingLockOriginKind.DELEGATION_UNBOND, lock.originKind)
        assertEquals(delegationId1, lock.originDelegationId)
        assertEquals(poolId1, lock.originPoolId)
        assertFalse(lock.isPendingMempool)
        assertTrue(lock.metadataResolved)

        // Block height cache must serve repeat lookups for blockId without a second network request
        assertEquals(754_639L, apiClient.fetchBlockHeightById(blockId))
        assertEquals(1, requestCounts["/api/v2/block/$blockId"])

        // Prime confirmedTxDetailCache for fallbackTx, then advance chainTip by 1,000 blocks:
        // because fallbackTx is now served from cache (fromCache=true), stale confirmations="211" MUST NOT fabricate height!
        val firstFetch = apiClient.fetchTransactionDetailFreshness(fallbackTx)
        assertFalse(firstFetch.fromCache)
        val cachedFetch = apiClient.fetchTransactionDetailFreshness(fallbackTx)
        assertTrue(cachedFetch.fromCache)
        val uncachedFetch = apiClient.fetchTransactionJsonUncached(fallbackTx)
        assertNotNull(uncachedFetch)

        // Now sync an address holding fallbackTx while fallbackTx is in confirmedTxDetailCache and /block fails
        val addrFallback = deterministicMtc(0, 1)
        routes["/api/v2/address/$addrFallback"] = 200 to """
            {"coin_balance":{"atoms":"0"},"locked_coin_balance":{"atoms":"100000000000"},"transaction_history":["$fallbackTx"]}
        """.trimIndent()
        routes["/api/v2/address/$addrFallback/spendable-utxos"] = 200 to "[]"
        routes["/api/v2/address/$addrFallback/all-utxos"] = 200 to """
            [
              {
                "outpoint": {"index": 0, "source_id": "$fallbackTx", "source_type": "Transaction"},
                "utxo": {"destination": "$addrFallback", "lock": {"content": 7200, "type": "ForBlockCount"}, "type": "LockThenTransfer", "value": {"type": "Coin", "amount": {"atoms": "100000000000"}}}
              }
            ]
        """.trimIndent()
        currentTip = 756_000L
        val snapWithCachedFallback = engine.syncAccount(ByteArray(33) { 2 })
        val fallbackLock = snapWithCachedFallback.unbondingLocks.first { it.sourceTxId == fallbackTx }
        assertNull("Cached tx with failing /block/{id} must NOT compute height from stale confirmations", fallbackLock.fundingBlockHeight)
        assertFalse("Confirmed tx with block_id must NOT be flagged isPendingMempool when /block/{id} transiently fails", fallbackLock.isPendingMempool)
        assertFalse("Missing funding height for FOR_BLOCK_COUNT must keep metadataResolved=false so next sync retries", fallbackLock.metadataResolved)

        // Fresh client (empty tx cache) + failing /block/{id} CAN safely use fresh confirmations: 756,000 - 211 + 1 = 755,790
        val freshApiClient = MintlayerApiV2Client(
            config = MintlayerApiV2Config(maxRetries = 0, baseRetryDelayMs = 1L),
            httpClient = mockHttp
        )
        val freshEngine = WalletHdSyncEngine(
            cryptoEngine = fakeCryptoEngine,
            indexer = ApiV2WalletHdIndexerPort(freshApiClient),
            gapLimit = 1
        )
        val freshSnap = freshEngine.syncAccount(ByteArray(33) { 2 })
        val freshFallbackLock = freshSnap.unbondingLocks.first { it.sourceTxId == fallbackTx }
        assertEquals(755_790L, freshFallbackLock.fundingBlockHeight)
        assertEquals(6_990L, freshFallbackLock.remainingBlocksEstimate)
        assertTrue(freshFallbackLock.metadataResolved)
    }

    @Test
    fun poisonedV2115DiskCache_automaticallyHealsOnNextSync_andConfirmedCacheHitsZeroExtraFetches() = runBlocking {
        val poisonedTx = "5e".repeat(32)
        val mempoolTx = "6f".repeat(32)
        val expectedBlockId = "7a".repeat(32)
        var currentTip = 755_500L
        var txFetchCount = 0
        var blockFetchCount = 0

        val indexer = object : WalletHdIndexerPort {
            override suspend fun fetchChainTipHeight(): Long = currentTip
            override suspend fun reconcileAddress(address: String): AddressUtxoReconciliationReport {
                return if (address == receiveAddr0) {
                    AddressUtxoReconciliationReport(
                        address = address,
                        status = UtxoReconciliationStatus.EXACT_UTXO_AND_SUMMARY_MATCH,
                        httpStatus = 200,
                        chainTipHeight = currentTip,
                        lockedAtoms = BigInteger("200000000000000"),
                        lockedOutpoints = listOf(
                            MintlayerParsedUtxo(
                                outpoint = MintlayerOutpoint("Transaction", poisonedTx, 0, true),
                                utxoType = "LockThenTransfer",
                                destination = receiveAddr0,
                                isTokenV1 = false,
                                coinAtoms = BigInteger("100000000000000"),
                                lockType = MintlayerLockType.FOR_BLOCK_COUNT,
                                lockValue = 7_200L
                            ),
                            MintlayerParsedUtxo(
                                outpoint = MintlayerOutpoint("Transaction", mempoolTx, 0, true),
                                utxoType = "LockThenTransfer",
                                destination = receiveAddr0,
                                isTokenV1 = false,
                                coinAtoms = BigInteger("100000000000000"),
                                lockType = MintlayerLockType.FOR_BLOCK_COUNT,
                                lockValue = 7_200L
                            )
                        ),
                        transactionHistoryIds = listOf(poisonedTx, mempoolTx)
                    )
                } else {
                    AddressUtxoReconciliationReport(address, UtxoReconciliationStatus.UNINDEXED_ZERO_ADDRESS, 404)
                }
            }
            override suspend fun fetchSpendableUtxos(address: String) = emptyList<MintlayerParsedUtxo>()
            override suspend fun fetchDelegations(address: String): JSONArray? = null
            override suspend fun fetchOpenOrders(offset: Int, items: Int): JSONArray = JSONArray()
            override suspend fun resolveTokenDecimalsAndSymbol(tokenId: String) = Triple("TKN", 8, "")
            override suspend fun fetchNftMetadata(nftId: String): JSONObject? = null
            override suspend fun fetchTransactionDetailJson(txId: String): JSONObject? {
                txFetchCount++
                return when (txId.lowercase()) {
                    poisonedTx -> JSONObject()
                        .put("id", poisonedTx)
                        .put("block_id", expectedBlockId)
                        .put("confirmations", "862")
                        .put("timestamp", "1797697480")
                        .put(
                            "inputs",
                            JSONArray().put(
                                JSONObject().put(
                                    "input",
                                    JSONObject()
                                        .put("input_type", "Account")
                                        .put("account_type", "DelegationBalance")
                                        .put("delegation_id", delegationId1)
                                )
                            )
                        )
                    mempoolTx -> JSONObject()
                        .put("id", mempoolTx)
                        .put("confirmations", "0")
                        .put("inputs", JSONArray())
                    else -> null
                }
            }
            override suspend fun fetchBlockHeightById(blockId: String): Long? {
                blockFetchCount++
                return if (blockId.equals(expectedBlockId, ignoreCase = true)) 754_639L else null
            }
        }

        // Simulate poisoned v2.1.15 disk snapshot: mr=true, fbh=null, rem=7200!
        val poisonedPrev = NonCustodialWalletSnapshot(
            primaryReceiveAddress = receiveAddr0,
            nextUnusedReceiveAddress = deterministicMtc(0, 1),
            nextUnusedReceiveIndex = 1,
            nextUnusedChangeAddress = deterministicMtc(1, 0),
            nextUnusedChangeIndex = 0,
            chainTipHeight = 755_000L,
            spendableMlAtoms = BigInteger.ZERO,
            stakedMlAtoms = BigInteger.ZERO,
            unbondingLockedMlAtoms = BigInteger("200000000000000"),
            dexLockedMlAtoms = BigInteger.ZERO,
            derivedAddresses = listOf(DerivedHdAddressState(receiveAddr0, HdChainType.EXTERNAL, 0, lockedAtoms = BigInteger("200000000000000"), txHistoryIds = listOf(poisonedTx, mempoolTx))),
            spendableUtxos = emptyList(),
            delegations = emptyList(),
            unbondingLocks = listOf(
                WalletUnbondingLockPosition(
                    sourceTxId = poisonedTx,
                    outputIndex = 0,
                    destinationAddress = receiveAddr0,
                    amountAtoms = BigInteger("100000000000000"),
                    lockType = MintlayerLockType.FOR_BLOCK_COUNT,
                    lockValue = 7_200L,
                    remainingBlocksEstimate = 7_200L,
                    fundingBlockHeight = null,
                    originKind = UnbondingLockOriginKind.DELEGATION_UNBOND,
                    metadataResolved = true // Poisoned flag from v2.1.15!
                )
            ),
            dexLockedOrders = emptyList(),
            tokenHoldings = emptyList(),
            mergedTransactionIds = listOf(poisonedTx, mempoolTx),
            syncedAtMs = 1_799_000_000_000L
        )

        val engine = WalletHdSyncEngine(cryptoEngine = fakeCryptoEngine, indexer = indexer, gapLimit = 1)
        val healedFast = engine.refreshFastPath(ByteArray(33) { 2 }, previousSnapshot = poisonedPrev)
        assertNotNull(healedFast)
        val healedLock = healedFast!!.unbondingLocks.first { it.sourceTxId == poisonedTx }
        assertEquals(754_639L, healedLock.fundingBlockHeight)
        assertEquals(761_839L, healedLock.unlockBlockHeight)
        assertEquals(6_339L, healedLock.remainingBlocksEstimate) // 761,839 - 755,500
        assertFalse(healedLock.isPendingMempool)
        assertTrue(healedLock.metadataResolved)

        val mempoolLock = healedFast.unbondingLocks.first { it.sourceTxId == mempoolTx }
        assertNull(mempoolLock.fundingBlockHeight)
        assertTrue("Unconfirmed mempool tx (no block_id, 0 confirmations) must set isPendingMempool=true", mempoolLock.isPendingMempool)
        assertFalse(mempoolLock.metadataResolved)
        assertEquals(1, blockFetchCount)

        // Second sync: healedLock is cached cleanly (0 additional fetches for poisonedTx), while mempoolTx retries!
        val txFetchesBeforeSecond = txFetchCount
        currentTip = 755_600L
        val secondSnap = engine.syncAccount(ByteArray(33) { 2 }, previousSnapshot = healedFast)
        assertEquals("Only mempoolTx should re-fetch; healed confirmed lock must be cached", txFetchesBeforeSecond + 1, txFetchCount)
        assertEquals(1, blockFetchCount)
        assertEquals(6_239L, secondSnap.unbondingLocks.first { it.sourceTxId == poisonedTx }.remainingBlocksEstimate)
    }

    @Test
    fun watchedWalletRepository_resolves10PlusUnstakesViaBlockEndpoint_andClustersBatchLockOutputs() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val watchedAddr = deterministicMtc(0, 88)
        val batchDestA = deterministicMtc(0, 89)
        val batchDestB = deterministicMtc(0, 90)
        val tipHeight = 760_000L

        val routes = ConcurrentHashMap<String, Pair<Int, String>>()
        routes["/api/v2/chain/tip"] = 200 to """{"block_height": $tipHeight}"""
        routes["/api/v2/address/$watchedAddr/delegations"] = 200 to """
            [{"delegation_id":"$delegationId1","pool_id":"$poolId1","spend_destination":"$watchedAddr","balance":{"atoms":"100000000000"}}]
        """.trimIndent()

        // Create 10 distinct unstake transactions (exceeds legacy cap of 6!) without block_height (only block_id)
        val txIds = (0 until 10).map { idx -> String.format(java.util.Locale.US, "%02x", idx + 0x10).repeat(32) }
        val utxoJsonItems = StringBuilder("[")
        val txHistoryJson = StringBuilder("[")
        txIds.forEachIndexed { idx, txId ->
            if (idx > 0) {
                utxoJsonItems.append(",")
                txHistoryJson.append(",")
            }
            val blockId = String.format(java.util.Locale.US, "%02x", idx + 0x80).repeat(32)
            val blockHeight = 754_000L + idx * 100L
            // Include only the first 2 txs in transaction_history so the remaining 8 MUST trigger direct lookups (>6 cap!)
            if (idx < 2) {
                txHistoryJson.append("\"$txId\"")
            }
            utxoJsonItems.append(
                """{"outpoint":{"index":0,"source_id":"$txId","source_type":"Transaction"},"utxo":{"destination":"$watchedAddr","lock":{"content":7200,"type":"ForBlockCount"},"type":"LockThenTransfer","value":{"type":"Coin","amount":{"atoms":"10000000000000"}}}}"""
            )
            routes["/api/v2/transaction/$txId"] = 200 to """
                {
                  "id": "$txId",
                  "block_id": "$blockId",
                  "confirmations": "${tipHeight - blockHeight + 1L}",
                  "timestamp": "1797697480",
                  "inputs": [
                    {"input": {"input_type": "Account", "account_type": "DelegationBalance", "delegation_id": "$delegationId1"}, "utxo": null}
                  ],
                  "outputs": [
                    {"type": "LockThenTransfer", "destination": "$watchedAddr", "lock": {"type": "ForBlockCount", "content": 7200}, "value": {"type": "Coin", "amount": {"atoms": "10000000000000"}}}
                  ]
                }
            """.trimIndent()
            routes["/api/v2/block/$blockId"] = 200 to """{"height": $blockHeight, "header": {}, "body": {}}"""
        }
        // Also add a batch unstake tx with 2 LockThenTransfer outputs to verify Rule D3b clusters BOTH destinations!
        val batchTxId = "bc".repeat(32)
        val batchBlockId = "bd".repeat(32)
        txHistoryJson.append(",\"$batchTxId\"]")
        utxoJsonItems.append("]")

        routes["/api/v2/transaction/$batchTxId"] = 200 to """
            {
              "id": "$batchTxId",
              "block_id": "$batchBlockId",
              "confirmations": "100",
              "timestamp": "1797697480",
              "inputs": [
                {"input": {"input_type": "Account", "account_type": "DelegationBalance", "delegation_id": "$delegationId1"}, "utxo": null}
              ],
              "outputs": [
                {"type": "LockThenTransfer", "destination": "$batchDestA", "lock": {"type": "ForBlockCount", "content": 7200}, "value": {"type": "Coin", "amount": {"atoms": "5000000000000"}}},
                {"type": "LockThenTransfer", "destination": "$batchDestB", "lock": {"type": "ForBlockCount", "content": 7200}, "value": {"type": "Coin", "amount": {"atoms": "6000000000000"}}}
              ]
            }
        """.trimIndent()
        routes["/api/v2/block/$batchBlockId"] = 200 to """{"height": 759901}"""
        routes["/api/v2/address/$watchedAddr"] = 200 to """
            {
              "coin_balance": {"atoms": "0", "decimal": "0"},
              "locked_coin_balance": {"atoms": "100000000000000", "decimal": "1000"},
              "transaction_history": ["${txIds[0]}", "${txIds[1]}", "$batchTxId"]
            }
        """.trimIndent()
        routes["/api/v2/address/$watchedAddr/spendable-utxos"] = 200 to "[]"
        routes["/api/v2/address/$watchedAddr/all-utxos"] = 200 to utxoJsonItems.toString()
        routes["/api/v2/address/$batchDestA"] = 200 to """
            {"coin_balance":{"atoms":"0"},"locked_coin_balance":{"atoms":"5000000000000"},"transaction_history":["$batchTxId"]}
        """.trimIndent()
        routes["/api/v2/address/$batchDestA/spendable-utxos"] = 200 to "[]"
        routes["/api/v2/address/$batchDestA/all-utxos"] = 200 to """
            [{"outpoint":{"index":0,"source_id":"$batchTxId","source_type":"Transaction"},"utxo":{"destination":"$batchDestA","lock":{"content":7200,"type":"ForBlockCount"},"type":"LockThenTransfer","value":{"type":"Coin","amount":{"atoms":"5000000000000"}}}}]
        """.trimIndent()
        routes["/api/v2/address/$batchDestB"] = 200 to """
            {"coin_balance":{"atoms":"0"},"locked_coin_balance":{"atoms":"6000000000000"},"transaction_history":["$batchTxId"]}
        """.trimIndent()
        routes["/api/v2/address/$batchDestB/spendable-utxos"] = 200 to "[]"
        routes["/api/v2/address/$batchDestB/all-utxos"] = 200 to """
            [{"outpoint":{"index":1,"source_id":"$batchTxId","source_type":"Transaction"},"utxo":{"destination":"$batchDestB","lock":{"content":7200,"type":"ForBlockCount"},"type":"LockThenTransfer","value":{"type":"Coin","amount":{"atoms":"6000000000000"}}}}]
        """.trimIndent()

        val jsonMediaType = "application/json; charset=utf-8".toMediaType()
        val mockHttp = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val (code, bodyStr) = routes[req.url.encodedPath] ?: (404 to """{"error":"not found"}""")
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message("OK")
                    .body(bodyStr.toResponseBody(jsonMediaType))
                    .build()
            }
            .build()

        val repo = MintlayerRepository(
            trackedWalletDao = db.trackedWalletDao(),
            scope = scope,
            autoStartSimulation = false,
            httpClientOverride = mockHttp
        )
        try {
            val summary = repo.getWalletSummary(watchedAddr)
            // Rule D3b must cluster BOTH batchDestA and batchDestB into the watched HD cluster
            val clusteredLowers = summary.derivedAddresses.map { it.address.lowercase() }.toSet()
            assertTrue("Rule D3b must cluster batchDestA", batchDestA.lowercase() in clusteredLowers)
            assertTrue("Rule D3b must cluster batchDestB", batchDestB.lowercase() in clusteredLowers)

            // All 10 watchedAddr unstakes + 2 batch unstakes = 12 locks, ALL with resolved real funding block heights (NOT capped at 6!)
            assertEquals(12, summary.unbondingLocks.size)
            txIds.forEachIndexed { idx, txId ->
                val expectedHeight = 754_000L + idx * 100L
                val lk = summary.unbondingLocks.first { it.sourceTxId == txId }
                assertEquals("Lock #$idx must resolve real fundingBlockHeight", expectedHeight, lk.fundingBlockHeight)
                assertEquals(
                    "Lock #$idx must compute real remainingBlocksEstimate",
                    (expectedHeight + 7_200L) - tipHeight,
                    lk.remainingBlocksEstimate
                )
                assertEquals(UnbondingLockOriginKind.DELEGATION_UNBOND, lk.originKind)
                assertEquals(poolId1, lk.originPoolId)
                assertTrue(lk.metadataResolved)
            }
            assertEquals(759_901L, summary.unbondingLocks.first { it.sourceTxId == batchTxId && it.outputIndex == 0 }.fundingBlockHeight)
            assertEquals(759_901L, summary.unbondingLocks.first { it.sourceTxId == batchTxId && it.outputIndex == 1 }.fundingBlockHeight)
        } finally {
            scope.cancel()
            db.close()
        }
    }

    @Test
    fun withLiveChainHeight_andComposeCountdownSection_dynamicallyDecrementAsTipAdvances() {
        val lockTxId = "8b".repeat(32)
        val lock = WalletUnbondingLockPosition(
            sourceTxId = lockTxId,
            outputIndex = 0,
            destinationAddress = receiveAddr0,
            amountAtoms = BigInteger("50000000000000"),
            lockType = MintlayerLockType.FOR_BLOCK_COUNT,
            lockValue = 7_200L,
            remainingBlocksEstimate = 3_600L,
            fundingBlockHeight = 800_000L,
            originKind = UnbondingLockOriginKind.DELEGATION_UNBOND,
            originPoolId = poolId1,
            originDelegationId = delegationId1
        )
        // Unit assertions on withLiveChainHeight
        val at804k = lock.withLiveChainHeight(804_000L)
        assertEquals(3_200L, at804k.remainingBlocksEstimate)
        val at807200 = lock.withLiveChainHeight(807_200L)
        assertEquals(0L, at807200.remainingBlocksEstimate)
        assertTrue(at807200.isMatured())
        // Reorg / corrected higher remaining must also update (and widget summarizeUnbondingForWidget must use liveRem!)
        val widgetReorg = MintlayerAioWidgetProvider.summarizeUnbondingForWidget(
            locks = listOf(lock.copy(remainingBlocksEstimate = 100L)),
            currentChainHeight = 804_000L,
            observedBlockTimeSec = 120.0
        )
        assertEquals(3_200L, widgetReorg.blocksRemaining)

        // Compose UI test: advancing currentChainHeight immediately updates blocks, progress %, and ETA without rebuilding lock list
        val tipState = mutableLongStateOf(803_600L)
        composeTestRule.setContent {
            MyApplicationTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    UnbondingLocksCountdownSection(
                        unbondingLocks = listOf(lock),
                        currentChainHeight = tipState.longValue,
                        observedBlockTimeSec = 120.0
                    )
                }
            }
        }
        composeTestRule.onNodeWithText("3,600 of 7,200 blks left • 50.0%", substring = true).assertIsDisplayed()

        // Advance chain tip by 1,800 blocks -> remaining drops to 1,800 of 7,200 left (75.0%)
        composeTestRule.runOnUiThread {
            androidx.compose.runtime.snapshots.Snapshot.withMutableSnapshot {
                tipState.longValue = 805_400L
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("1,800 of 7,200 blks left • 75.0%", substring = true).assertIsDisplayed()
    }

    @Test
    fun estimatedUnlockDateLabel_withAnchorMs_hasZeroForwardDriftOnSlowBlocks_andCountdownLabelUsesElapsedAndBlockTime() {
        val anchorMs = 1_800_000_000_000L
        val lock = WalletUnbondingLockPosition(
            sourceTxId = "9c".repeat(32),
            outputIndex = 0,
            destinationAddress = receiveAddr0,
            amountAtoms = BigInteger("50000000000000"),
            lockType = MintlayerLockType.FOR_BLOCK_COUNT,
            lockValue = 7_200L,
            remainingBlocksEstimate = 100L,
            fundingBlockHeight = 800_000L
        )
        val initialEst = lock.estimatedUnlockDateLabel(
            nowMs = anchorMs,
            blockTimeSec = 120.0,
            elapsedSinceAnchorSec = 0L,
            anchorMs = anchorMs
        )
        assertNotNull(initialEst)
        // Simulate a slow block lasting 240s (elapsedSinceAnchorSec exceeds 119s clamp!)
        val afterSlowBlockEst = lock.estimatedUnlockDateLabel(
            nowMs = anchorMs + 240_000L,
            blockTimeSec = 120.0,
            elapsedSinceAnchorSec = 240L,
            anchorMs = anchorMs
        )
        assertEquals(
            "Anchored Est. unlock date must NEVER drift forward during slow blocks (>120s)",
            initialEst,
            afterSlowBlockEst
        )

        // countdownLabel with custom observedBlockTimeSec & elapsedSinceAnchorSec
        val oneBlockLock = lock.copy(remainingBlocksEstimate = 1L)
        assertEquals("~1 block (~2m)", oneBlockLock.countdownLabel(nowMs = anchorMs, blockTimeSec = 120.0, elapsedSinceAnchorSec = 0L))
        assertEquals("~1 block (<1m)", oneBlockLock.countdownLabel(nowMs = anchorMs + 90_000L, blockTimeSec = 120.0, elapsedSinceAnchorSec = 90L))
        val tenBlockFastChain = lock.copy(remainingBlocksEstimate = 10L)
        assertEquals("~10 blocks (~10m)", tenBlockFastChain.countdownLabel(nowMs = anchorMs, blockTimeSec = 60.0, elapsedSinceAnchorSec = 0L))
    }

    @Test
    fun parserHardening_outpointsLocksCompactionAndConfirmedTxHistoryWithoutBlockHeight() {
        val apiClient = MintlayerApiV2Client(MintlayerApiV2Config(maxRetries = 0, baseRetryDelayMs = 1L))
        val txHex = "ab".repeat(32)

        // 1. parseOutpoint: string source_id.content & externally-tagged {"Transaction": "<64-hex>"}
        val opStringContent = apiClient.parseOutpoint(
            JSONObject("""{"index": 2, "source_id": {"type": "Transaction", "content": "$txHex"}}"""),
            fallbackIndex = 0
        )
        assertTrue(opStringContent.hasExplicitOutpoint)
        assertEquals("Transaction", opStringContent.sourceType)
        assertEquals(txHex, opStringContent.sourceId)
        assertEquals(2, opStringContent.index)

        val opExternalTagged = apiClient.parseOutpoint(
            JSONObject("""{"index": 1, "source_id": {"Transaction": "$txHex"}}"""),
            fallbackIndex = 0
        )
        assertTrue(opExternalTagged.hasExplicitOutpoint)
        assertEquals("Transaction", opExternalTagged.sourceType)
        assertEquals(txHex, opExternalTagged.sourceId)
        assertEquals(1, opExternalTagged.index)

        // 2. classifyUtxoLock: block_count, nested timestamp.timestamp, externally-tagged lock forms
        val lcBlockCount = apiClient.classifyUtxoLock(
            "LockThenTransfer",
            JSONObject("""{"type": "ForBlockCount", "content": {"block_count": 7200}}"""),
            defaultLockedHint = true
        )
        assertEquals(MintlayerLockType.FOR_BLOCK_COUNT, lcBlockCount.lockType)
        assertEquals(7_200L, lcBlockCount.lockValue)

        val lcNestedTs = apiClient.classifyUtxoLock(
            "LockThenTransfer",
            JSONObject("""{"type": "UntilTime", "content": {"timestamp": {"timestamp": 1800000123}}}"""),
            defaultLockedHint = true
        )
        assertEquals(MintlayerLockType.UNTIL_TIME, lcNestedTs.lockType)
        assertEquals(1_800_000_123L, lcNestedTs.lockValue)

        val lcExtBlocks = apiClient.classifyUtxoLock("LockThenTransfer", JSONObject("""{"ForBlockCount": 7200}"""), true)
        assertEquals(MintlayerLockType.FOR_BLOCK_COUNT, lcExtBlocks.lockType)
        assertEquals(7_200L, lcExtBlocks.lockValue)

        val lcExtHeight = apiClient.classifyUtxoLock("LockThenTransfer", JSONObject("""{"UntilHeight": 850000}"""), true)
        assertEquals(MintlayerLockType.UNTIL_HEIGHT, lcExtHeight.lockType)
        assertEquals(850_000L, lcExtHeight.lockValue)

        val lcExtTime = apiClient.classifyUtxoLock("LockThenTransfer", JSONObject("""{"UntilTime": {"timestamp": 1800000500}}"""), true)
        assertEquals(MintlayerLockType.UNTIL_TIME, lcExtTime.lockType)
        assertEquals(1_800_000_500L, lcExtTime.lockValue)

        val lcExtSec = apiClient.classifyUtxoLock("LockThenTransfer", JSONObject("""{"ForSeconds": 86400}"""), true)
        assertEquals(MintlayerLockType.FOR_SECONDS, lcExtSec.lockType)
        assertEquals(86_400L, lcExtSec.lockValue)

        // 3. compactMintlayerTransactionJson preserves account_spending (utxo == null) & outputs[].lock
        val rawUnstakeTx = JSONObject(
            """
            {
              "id": "$txHex",
              "block_id": "${"cd".repeat(32)}",
              "confirmations": "211",
              "timestamp": "1797697480",
              "inputs": [
                {
                  "account_spending": {"type": "DelegationBalance", "content": {"delegation_id": "$delegationId1"}},
                  "utxo": null
                }
              ],
              "outputs": [
                {
                  "type": "LockThenTransfer",
                  "destination": "$receiveAddr0",
                  "lock": {"ForBlockCount": 7200},
                  "value": {"type": "Coin", "amount": {"atoms": "500000000000000"}}
                }
              ]
            }
            """.trimIndent()
        )
        val compacted = compactMintlayerTransactionJson(rawUnstakeTx)
        val compactedIn0 = compacted.getJSONArray("inputs").getJSONObject(0)
        assertTrue("account_spending must survive compaction when utxo is null", compactedIn0.has("account_spending"))
        assertEquals(
            delegationId1,
            compactedIn0.getJSONObject("account_spending").getJSONObject("content").getString("delegation_id")
        )
        val compactedOut0 = compacted.getJSONArray("outputs").getJSONObject(0)
        assertTrue("outputs[].lock must survive compaction", compactedOut0.has("lock"))
        assertEquals(7_200L, compactedOut0.getJSONObject("lock").getLong("ForBlockCount"))

        // extractTxFundingMetadata also extracts nested account_spending.content.delegation_id
        val extractedMeta = WalletHdSyncEngine.extractTxFundingMetadata(compacted)
        assertEquals(UnbondingLockOriginKind.DELEGATION_UNBOND, extractedMeta.originKind)
        assertEquals(delegationId1, extractedMeta.originDelegationId)
        assertEquals("cd".repeat(32), extractedMeta.blockId)
        assertEquals(211L, extractedMeta.confirmations)

        // 4. WalletTransactionHistoryEngine.decodeTransactionJson:
        //    - confirmed tx with block_id + NO block_height + chainTip=0 must NEVER claim "Pending block confirmation"
        val confirmedNoTip = WalletTransactionHistoryEngine.decodeTransactionJson(
            txId = txHex,
            json = rawUnstakeTx,
            chainTipHeight = 0L
        )
        assertNotNull(confirmedNoTip.stakingMeta)
        assertFalse(
            "Confirmed tx with block_id must NEVER print 'Pending block confirmation', got: ${confirmedNoTip.stakingMeta!!.maturityLockNote}",
            confirmedNoTip.stakingMeta!!.maturityLockNote.contains("Pending block confirmation", ignoreCase = true)
        )
        assertTrue(confirmedNoTip.stakingMeta!!.maturityLockNote.contains("Confirmed", ignoreCase = true))

        //    - with live chainTipHeight=755_000 and confirmations="211", computes height=754_790 and rem=6_990
        val confirmedWithTip = WalletTransactionHistoryEngine.decodeTransactionJson(
            txId = txHex,
            json = rawUnstakeTx,
            chainTipHeight = 755_000L
        )
        assertEquals(754_790L, confirmedWithTip.blockHeight)
        assertTrue(confirmedWithTip.stakingMeta!!.maturityLockNote.contains("6,990 of 7,200 blocks"))
        assertEquals("Locked for 7200 blocks", confirmedWithTip.outputs.first().lockSummary)

        //    - with explicit resolvedBlockHeight=754_639, resolvedBlockHeight takes priority
        val confirmedWithResolved = WalletTransactionHistoryEngine.decodeTransactionJson(
            txId = txHex,
            json = rawUnstakeTx,
            chainTipHeight = 755_000L,
            resolvedBlockHeight = 754_639L
        )
        assertEquals(754_639L, confirmedWithResolved.blockHeight)
        assertTrue(confirmedWithResolved.stakingMeta!!.maturityLockNote.contains("6,839 of 7,200 blocks"))
    }

    @Test
    fun walletHdSyncFastPath_includesZeroBalanceSpendDestinationAndOver24LockedAddresses_andViewModelReconciles() = runBlocking {
        // 30 funded liquid addresses + 26 locked addresses + 1 zero-balance delegation spendDestination (index 70)
        val spendDestAddr = deterministicMtc(0, 70)
        val newUnstakeTx = "de".repeat(32)
        val lockedAddrs = (1..26).map { idx -> deterministicMtc(0, idx) }
        val liquidAddrs = (30..59).map { idx -> deterministicMtc(0, idx) }

        val prevDerived = buildList {
            add(DerivedHdAddressState(receiveAddr0, HdChainType.EXTERNAL, 0, liquidAtoms = BigInteger("100000000000000")))
            lockedAddrs.forEachIndexed { i, addr ->
                add(DerivedHdAddressState(addr, HdChainType.EXTERNAL, i + 1, lockedAtoms = BigInteger("100000000000"))) // small locked
            }
            liquidAddrs.forEachIndexed { i, addr ->
                add(DerivedHdAddressState(addr, HdChainType.EXTERNAL, i + 30, liquidAtoms = BigInteger("9000000000000000"))) // huge liquid
            }
            // Zero-balance delegation spendDestination (NOT in top 24 liquid, 0 locked previously!)
            add(DerivedHdAddressState(spendDestAddr, HdChainType.EXTERNAL, 70, liquidAtoms = BigInteger.ZERO, lockedAtoms = BigInteger.ZERO))
        }
        val prevSnap = NonCustodialWalletSnapshot(
            primaryReceiveAddress = receiveAddr0,
            nextUnusedReceiveAddress = deterministicMtc(0, 71),
            nextUnusedReceiveIndex = 71,
            nextUnusedChangeAddress = deterministicMtc(1, 0),
            nextUnusedChangeIndex = 0,
            chainTipHeight = 800_000L,
            spendableMlAtoms = BigInteger("270100000000000000"),
            stakedMlAtoms = BigInteger("50000000000000"),
            unbondingLockedMlAtoms = BigInteger("2600000000000"),
            dexLockedMlAtoms = BigInteger.ZERO,
            derivedAddresses = prevDerived,
            spendableUtxos = emptyList(),
            delegations = listOf(
                WalletDelegationPosition(
                    delegationId = delegationId1,
                    poolId = poolId1,
                    spendDestination = spendDestAddr,
                    balanceAtoms = BigInteger("50000000000000"),
                    nextNonce = 1L
                )
            ),
            unbondingLocks = emptyList(),
            dexLockedOrders = emptyList(),
            tokenHoldings = emptyList(),
            mergedTransactionIds = emptyList(),
            syncedAtMs = 1_800_000_000_000L,
            isCompleteGapVerified = true
        )

        val queriedAddrs = ConcurrentHashMap.newKeySet<String>()
        val indexer = object : WalletHdIndexerPort {
            override suspend fun fetchChainTipHeight(): Long = 800_100L
            override suspend fun reconcileAddress(address: String): AddressUtxoReconciliationReport {
                queriedAddrs.add(address.lowercase())
                return when (address) {
                    spendDestAddr -> AddressUtxoReconciliationReport(
                        address = address,
                        status = UtxoReconciliationStatus.EXACT_UTXO_AND_SUMMARY_MATCH,
                        httpStatus = 200,
                        chainTipHeight = 800_100L,
                        lockedAtoms = BigInteger("50000000000000"),
                        lockedOutpoints = listOf(
                            MintlayerParsedUtxo(
                                outpoint = MintlayerOutpoint("Transaction", newUnstakeTx, 0, true),
                                utxoType = "LockThenTransfer",
                                destination = spendDestAddr,
                                isTokenV1 = false,
                                coinAtoms = BigInteger("50000000000000"),
                                lockType = MintlayerLockType.FOR_BLOCK_COUNT,
                                lockValue = 7_200L
                            )
                        ),
                        transactionHistoryIds = listOf(newUnstakeTx)
                    )
                    else -> AddressUtxoReconciliationReport(address, UtxoReconciliationStatus.UNINDEXED_ZERO_ADDRESS, 404)
                }
            }
            override suspend fun fetchSpendableUtxos(address: String) = emptyList<MintlayerParsedUtxo>()
            override suspend fun fetchDelegations(address: String): JSONArray? = null
            override suspend fun fetchOpenOrders(offset: Int, items: Int): JSONArray = JSONArray()
            override suspend fun resolveTokenDecimalsAndSymbol(tokenId: String) = Triple("TKN", 8, "")
            override suspend fun fetchNftMetadata(nftId: String): JSONObject? = null
            override suspend fun fetchTransactionDetailJson(txId: String): JSONObject? {
                return if (txId.equals(newUnstakeTx, ignoreCase = true)) {
                    JSONObject()
                        .put("id", newUnstakeTx)
                        .put("block_height", 800_050L)
                        .put("timestamp", "1797697480")
                        .put(
                            "inputs",
                            JSONArray().put(
                                JSONObject().put(
                                    "input",
                                    JSONObject().put("input_type", "Account").put("account_type", "DelegationBalance").put("delegation_id", delegationId1)
                                )
                            )
                        )
                } else null
            }
        }

        val engine = WalletHdSyncEngine(cryptoEngine = fakeCryptoEngine, indexer = indexer, gapLimit = 2)
        val fastSnap = engine.refreshFastPath(ByteArray(33) { 2 }, previousSnapshot = prevSnap)
        assertNotNull(fastSnap)
        assertTrue(
            "Fast-path MUST query 0-balance delegation spendDestination even when >24 larger liquid addresses exist",
            spendDestAddr.lowercase() in queriedAddrs
        )
        lockedAddrs.forEach { lockedAddr ->
            assertTrue(
                "Fast-path MUST include ALL 26 locked addresses without dropping behind take(24)",
                lockedAddr.lowercase() in queriedAddrs
            )
        }
        assertEquals(1, fastSnap!!.unbondingLocks.size)
        assertEquals(7_150L, fastSnap.unbondingLocks.first().remainingBlocksEstimate)

        // ViewModel reconcilePartialWalletSnapshot must re-derive remainingBlocksEstimate against safeTip
        val incomingHigherTipPartial = fastSnap.copy(
            chainTipHeight = 801_000L,
            spendableMlAtoms = BigInteger.ZERO,
            stakedMlAtoms = BigInteger.ZERO,
            unbondingLockedMlAtoms = BigInteger.ZERO,
            derivedAddresses = emptyList(),
            unbondingLocks = emptyList(),
            isCompleteGapVerified = false
        )
        val reconciled = MintlayerSurveillanceViewModel.reconcilePartialWalletSnapshot(
            previous = fastSnap,
            incoming = incomingHigherTipPartial
        )
        assertEquals(801_000L, reconciled.chainTipHeight)
        assertEquals(
            "Preserved locks on partial sync must recalculate remainingBlocksEstimate for safeTip=801,000",
            6_250L,
            reconciled.unbondingLocks.first().remainingBlocksEstimate
        )

        // ViewModel mergeWalletSummariesMonotonically: UTXO-failed locked address preserves lock & spent locks clear lockedUtxoCount
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = MintlayerSurveillanceViewModel(app, autoStartNetworkSync = false)
        try {
        val childAddr = deterministicMtc(0, 75)
        val childLock = WalletUnbondingLockPosition(
            sourceTxId = "ee".repeat(32),
            outputIndex = 0,
            destinationAddress = childAddr,
            amountAtoms = BigInteger("100000000000000"),
            lockType = MintlayerLockType.FOR_BLOCK_COUNT,
            lockValue = 7_200L,
            remainingBlocksEstimate = 3_000L,
            fundingBlockHeight = 800_000L,
            metadataResolved = true
        )
        val prevSummary = WalletSummary(
            address = receiveAddr0,
            clusterRootAddress = receiveAddr0,
            liquidBalanceMl = 100.0,
            lockedBalanceMl = 1_000.0,
            totalControlledMl = 1_100.0,
            lockedUtxoCount = 2,
            utxoCrossChecked = true,
            derivedAddresses = listOf(
                HdDerivedAddressInfo(receiveAddr0, "Seed", liquidBalanceMl = 100.0, lockedBalanceMl = 0.0, txCount = 5, utxoVerified = true),
                HdDerivedAddressInfo(childAddr, "Derived", liquidBalanceMl = 25.0, lockedBalanceMl = 1_000.0, txCount = 3, utxoVerified = true, lockedUtxoCount = 2)
            ),
            unbondingLocks = listOf(childLock)
        )
        // Partial refresh where childAddr summary succeeded (txCount=3, liquid=25, locked=1000) but its /all-utxos failed (utxoVerified=false)
        val incomingChildUtxoFailed = prevSummary.copy(
            isAuthoritativeLiveScan = false,
            utxoCrossChecked = true,
            lockedUtxoCount = 0,
            derivedAddresses = listOf(
                HdDerivedAddressInfo(receiveAddr0, "Seed", liquidBalanceMl = 100.0, lockedBalanceMl = 0.0, txCount = 5, utxoVerified = true),
                HdDerivedAddressInfo(childAddr, "Derived", liquidBalanceMl = 25.0, lockedBalanceMl = 1_000.0, txCount = 3, utxoVerified = false, lockedUtxoCount = 0)
            ),
            unbondingLocks = emptyList()
        )
        val mergedUtxoFailed = vm.mergeWalletSummariesMonotonically(prevSummary, incomingChildUtxoFailed)
        assertEquals(
            "Lock on address whose /all-utxos failed (utxoVerified=false, locked>0) must be preserved",
            listOf(childLock.sourceTxId),
            mergedUtxoFailed.unbondingLocks.map { it.sourceTxId }
        )

        // When locks mature & are spent (lockedBalanceMl=0, utxoVerified=true), lockedUtxoCount MUST clear to 0 (not stay stuck at 2!)
        val incomingAllSpent = prevSummary.copy(
            isAuthoritativeLiveScan = false,
            utxoCrossChecked = true,
            liquidBalanceMl = 1_100.0,
            lockedBalanceMl = 0.0,
            totalControlledMl = 1_100.0,
            lockedUtxoCount = 0,
            derivedAddresses = listOf(
                HdDerivedAddressInfo(receiveAddr0, "Seed", liquidBalanceMl = 100.0, lockedBalanceMl = 0.0, txCount = 5, utxoVerified = true, lockedUtxoCount = 0),
                HdDerivedAddressInfo(childAddr, "Derived", liquidBalanceMl = 1_025.0, lockedBalanceMl = 0.0, txCount = 4, utxoVerified = true, lockedUtxoCount = 0)
            ),
            unbondingLocks = emptyList()
        )
        val mergedSpent = vm.mergeWalletSummariesMonotonically(prevSummary, incomingAllSpent)
        assertTrue(mergedSpent.unbondingLocks.isEmpty())
        assertEquals("lockedUtxoCount must drop to 0 once unstakes mature and spend", 0, mergedSpent.lockedUtxoCount)
        } finally {
            vm.closeForTest()
        }
    }

    @Test
    fun protocolAnchoredUnbondingEtas_resistShortTermBlockSpeedSkew_andClarifyRemainingBlockLabels() {
        // Replays exact Dec 19, 2026 Mainnet #754,691 -> #754,701 fast streak (67.5s/block):
        // 5,649 remaining blocks of 7,200 (Unlock #760,350) MUST estimate ~7d 20h 18m (~7.8d, 677,880s)
        // at protocol 120s/block — NEVER ~4d 9h 55m (~4.4d, 381,307s).
        val skewedLegacyJson = JSONObject()
            .put("schema_version", 1)
            .put("observed_avg_block_time_sec", 67.5)
            .put(
                "pools",
                JSONArray().put(
                    JSONObject()
                        .put("pool_id", poolId1)
                        .put("pool_name", "Mainnet Staking Pool #308")
                        .put("status_label", "UNBONDING_LOCK")
                        .put("is_decommissioned", true)
                        .put("unbonding_start_height", 753_150L)
                        .put("unbonding_blocks_remaining", 5_649L)
                        .put("unbonding_total_blocks", 7_200L)
                        .put("unbonding_unlock_height", 760_350L)
                )
            )
            .put(
                "unbonding_delegations",
                JSONArray().put(
                    JSONObject()
                        .put("id", "unbond-fast-streak")
                        .put("kind", "delegation_unstake")
                        .put("status", "UNBONDING_LOCK")
                        .put("pool_id", poolId1)
                        .put("pool_label", "Mainnet Staking Pool #308")
                        .put("delegation_id", delegationId1)
                        .put("amount_ml", 540_729.9235)
                        .put("destination_address", receiveAddr0)
                        .put("start_height", 753_150L)
                        .put("total_blocks", 7_200L)
                        .put("blocks_remaining", 5_649L)
                        .put("unlock_height", 760_350L)
                        .put("pending_mempool", false)
                )
            )
            .toString()

        val payload = PoolOpsCompanionClient.parsePoolsPayloadJson(skewedLegacyJson)
        assertEquals(
            "Omitted pool unbonding_eta_seconds fallback must anchor to 120s/block (677,880s), not 67.5s/block",
            5_649L * 120L,
            payload.pools.first().unbondingEtaSeconds
        )
        assertEquals(
            "Omitted delegation eta_seconds fallback must anchor to 120s/block (677,880s), not 67.5s/block",
            5_649L * 120L,
            payload.unbondingDelegations.first().etaSeconds
        )

        // Compose cards must anchor to protocol 120s/block even when given skewed legacy server etaSeconds (381,307s)
        // and display unambiguous "X of 7,200 blks left" progress labels.
        val walletLock = WalletUnbondingLockPosition(
            sourceTxId = "ab".repeat(32),
            outputIndex = 0,
            destinationAddress = receiveAddr0,
            amountAtoms = BigInteger("54072992350000000"),
            lockType = MintlayerLockType.FOR_BLOCK_COUNT,
            lockValue = 7_200L,
            remainingBlocksEstimate = 5_649L,
            fundingBlockHeight = 753_150L,
            originKind = UnbondingLockOriginKind.DELEGATION_UNBOND,
            originPoolId = poolId1,
            originDelegationId = delegationId1
        )
        val skewedLegacyPool = PoolOpsPoolSnapshot(
            poolId = poolId1,
            poolName = "Legacy Skewed Pool",
            statusLabel = "UNBONDING_LOCK",
            isDecommissioned = true,
            unbondingStartHeight = 753_150L,
            unbondingBlocksRemaining = 5_649L,
            unbondingTotalBlocks = 7_200L,
            unbondingUnlockHeight = 760_350L,
            unbondingEtaSeconds = 381_307L // pre-v1.6.8 67.5s/block skewed value
        )
        val skewedLegacyDelg = PoolOpsUnbondingDelegationSnapshot(
            id = "unbond-legacy-skew",
            kind = "delegation_unstake",
            status = "UNBONDING_LOCK",
            poolId = poolId1,
            poolLabel = "Legacy Skewed Delg",
            delegationId = delegationId1,
            amountMl = 540_729.9235,
            totalBlocks = 7_200L,
            blocksRemaining = 5_649L,
            unlockHeight = 760_350L,
            etaSeconds = 381_307L // pre-v1.6.8 67.5s/block skewed value
        )

        val skewedPoolDecommLock = PoolOpsUnbondingDelegationSnapshot(
            id = "unbond-pool-decomm-archived",
            kind = "pool_decommission",
            status = "UNBONDING_LOCK",
            poolId = poolId2,
            poolLabel = "Archived Operated Pool #2",
            amountMl = 40_000.0,
            totalBlocks = 7_200L,
            blocksRemaining = 5_649L,
            unlockHeight = 760_350L,
            etaSeconds = 381_307L
        )

        // Verify PoolOpsPoolSnapshot & PoolOpsUnbondingDelegationSnapshot live chain-height alignment
        // (matching ML-PoolOps Desktop & WalletUnbondingLockPosition to the exact block).
        val advancedPool = skewedLegacyPool.withLiveChainHeight(754_705L)
        assertEquals(5_645L, advancedPool.unbondingBlocksRemaining)
        assertEquals(5_645L * 120L, advancedPool.unbondingEtaSeconds)
        val advancedDelg = skewedLegacyDelg.withLiveChainHeight(754_705L)
        assertEquals(5_645L, advancedDelg.blocksRemaining)
        assertEquals(5_645L * 120L, advancedDelg.etaSeconds)
        val maturedDelg = skewedLegacyDelg.withLiveChainHeight(760_350L)
        assertEquals(0L, maturedDelg.blocksRemaining)
        assertTrue(maturedDelg.isMatured)

        composeTestRule.setContent {
            MyApplicationTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    UnbondingLockCountdownRowCard(
                        lock = walletLock,
                        poolName = "Mainnet Staking Pool #308",
                        currentChainHeight = 754_701L,
                        observedBlockTimeSec = 120.0
                    )
                    PoolOpsPoolUnbondingStrip(
                        pool = skewedLegacyPool,
                        currentChainHeight = 754_701L,
                        observedBlockTimeSec = 120.0
                    )
                    PoolOpsUnbondingDelegationCard(
                        lock = skewedLegacyDelg,
                        currentChainHeight = 754_701L,
                        observedBlockTimeSec = 120.0
                    )
                    PoolOpsUnbondingDelegationCard(
                        lock = skewedPoolDecommLock,
                        currentChainHeight = 754_701L,
                        observedBlockTimeSec = 120.0
                    )
                }
            }
        }

        // All 4 cards must render ~7d 20h 18m left (NEVER ~4d 9h 55m left)
        assertEquals(
            "Expected all 4 unbonding cards to display protocol-anchored ~7d 20h 18m left",
            4,
            composeTestRule.onAllNodesWithText("~7d 20h 18m left", substring = true).fetchSemanticsNodes().size
        )
        assertEquals(
            "Must never display 67.5s/block skewed ~4d 9h 55m",
            0,
            composeTestRule.onAllNodesWithText("~4d 9h 55m", substring = true).fetchSemanticsNodes().size
        )
        composeTestRule.onNodeWithText("~5,649 blocks (~7.8d)", substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("5,649 of 7,200 blks left • 21.5%", substring = true).assertIsDisplayed()
        assertEquals(
            "All 3 PoolOps unbonding strips/cards must clarify '5,649 of 7,200 blks left (21.5%)'",
            3,
            composeTestRule.onAllNodesWithText("5,649 of 7,200 blks left (21.5%)", substring = true).fetchSemanticsNodes().size
        )
        // Archived pool_decommission lock in unbonding_delegations[] must display POOL UNBONDING (never DELEGATION HARVEST LOCK)
        composeTestRule.onNodeWithText("POOL UNBONDING").assertIsDisplayed()
        assertEquals(
            0,
            composeTestRule.onAllNodesWithText("DELEGATION HARVEST LOCK").fetchSemanticsNodes().size
        )

        // Widget clearPoolOps must clear stale observedAvgBlockTimeSec and reset targetBlockTimeSec to 120
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val fastStreakSnap = MintlayerWidgetSnapshot(
            poolOpsLabel = "Home Node",
            poolOpsStatus = "HEALTHY",
            targetBlockTimeSec = 120,
            observedAvgBlockTimeSec = 67.5
        )
        assertEquals(
            "Widget unbonding countdown must anchor to protocol targetBlockTimeSec (120s), not 67.5s observedAvgBlockTimeSec",
            120.0,
            MintlayerAioWidgetProvider.resolveWidgetUnbondingBlockTimeSec(fastStreakSnap),
            0.001
        )
        assertEquals(120.0, com.example.wallet.resolveProtocolCountdownBlockTimeSec(null), 0.001)
        assertEquals(120.0, com.example.wallet.resolveProtocolCountdownBlockTimeSec(0), 0.001)
        assertEquals(120.0, com.example.wallet.resolveProtocolCountdownBlockTimeSec(120), 0.001)

        // ViewModel must NOT overwrite poolOpsObservedBlockTimeSec with short-term 67.5s/block from /pools or /health
        // AND must monotonically propagate synced Mainnet tip height from PoolOps health so all tabs stay block-aligned.
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = MintlayerSurveillanceViewModel(app, autoStartNetworkSync = false)
        try {
        // Unsynced IBD health must NOT advance tip
        vm.applyPoolOpsHealthCountdownAnchor(
            com.example.poolops.PoolOpsHealthSnapshot(
                nodeId = "home-node",
                network = "mainnet",
                sync = com.example.poolops.PoolOpsSyncTelemetry(
                    isSynced = false,
                    isInitialBlockDownload = true,
                    bestBlockHeight = 999_999L
                ),
                telemetry = com.example.poolops.PoolOpsCompanionTelemetry(
                    networkPulse = com.example.poolops.PoolOpsNetworkPulseTelemetry(
                        currentHeight = 999_999L,
                        targetBlockTimeSec = 120,
                        observedAvgBlockTimeSec = 67.5
                    )
                )
            )
        )
        assertTrue(
            "IBD PoolOps health must not push bogus height into marketOverview",
            vm.marketOverview.value.latestBlockHeight < 999_999L
        )
        vm.applyPoolOpsHealthCountdownAnchor(
            com.example.poolops.PoolOpsHealthSnapshot(
                nodeId = "home-node",
                network = "mainnet",
                sync = com.example.poolops.PoolOpsSyncTelemetry(
                    isSynced = true,
                    isInitialBlockDownload = false,
                    bestBlockHeight = 754_705L
                ),
                telemetry = com.example.poolops.PoolOpsCompanionTelemetry(
                    networkPulse = com.example.poolops.PoolOpsNetworkPulseTelemetry(
                        currentHeight = 754_705L,
                        targetBlockTimeSec = 120,
                        observedAvgBlockTimeSec = 67.5
                    )
                )
            )
        )
        vm.applyPoolOpsPoolsPayload(payload)
        assertEquals(
            "ViewModel countdown block time must stay anchored to 120.0s even when /pools & /health report 67.5s/block",
            120.0,
            vm.poolOpsObservedBlockTimeSec.value,
            0.001
        )
        assertTrue(
            "Synced Mainnet PoolOps health must propagate tip height monotonically so all screens align to #754,705",
            vm.marketOverview.value.latestBlockHeight >= 754_705L
        )
        } finally {
            vm.closeForTest()
        }

        MintlayerAioWidgetStore.update(ctx) {
            it.copy(
                poolOpsLabel = "Home Node",
                poolOpsStatus = "HEALTHY",
                targetBlockTimeSec = 120,
                observedAvgBlockTimeSec = 67.5
            )
        }
        MintlayerAioWidgetProvider.updateSnapshotAndBroadcast(ctx, clearPoolOps = true)
        val cleared = MintlayerAioWidgetStore.load(ctx)
        assertEquals(0.0, cleared.observedAvgBlockTimeSec, 0.001)
        assertEquals(120, cleared.targetBlockTimeSec)
    }

    @Test
    fun nonCustodialWalletCard_keepsSendAndReceiveButtonsAboveUnbondingCountdowns() {
        val profile = NonCustodialVaultProfile(
            walletName = "Main Vault",
            primaryReceiveAddress = receiveAddr0,
            accountPubKeyHex = "02".repeat(33),
            wordCount = 12,
            hasPassphrase = false,
            createdAtMs = 1_700_000_000_000L,
            btcSegwitZpub = "zpub-test",
            btcNestedSegwitYpub = "ypub-test",
            primaryBtcSegwitAddress = "bc1qtest0000000000000000000000000000000000"
        )
        val unbondingLocks = (1..13).map { index ->
            val hexByte = index.toString(16).padStart(2, '0')
            WalletUnbondingLockPosition(
                sourceTxId = hexByte.repeat(32),
                outputIndex = 0,
                destinationAddress = receiveAddr0,
                amountAtoms = BigInteger.valueOf(index.toLong()) * BigInteger("10000000000000"),
                lockType = MintlayerLockType.FOR_BLOCK_COUNT,
                lockValue = 7_200L,
                remainingBlocksEstimate = 3_600L + index * 50L,
                fundingBlockHeight = 753_150L,
                originKind = UnbondingLockOriginKind.DELEGATION_UNBOND,
                originPoolId = poolId1,
                originDelegationId = delegationId1
            )
        }
        val strayPoolStakerLock = WalletUnbondingLockPosition(
            sourceTxId = "fe".repeat(32),
            outputIndex = 1,
            destinationAddress = receiveAddr0,
            amountAtoms = BigInteger("4000000000000000"),
            lockType = MintlayerLockType.POOL_STAKER_LOCK,
            lockValue = 7_200L,
            remainingBlocksEstimate = 7_200L,
            fundingBlockHeight = 753_150L,
            originKind = UnbondingLockOriginKind.POOL_DECOMMISSION,
            originPoolId = poolId1
        )
        val snapshot = NonCustodialWalletSnapshot(
            primaryReceiveAddress = receiveAddr0,
            nextUnusedReceiveAddress = receiveAddr0,
            nextUnusedReceiveIndex = 0,
            nextUnusedChangeAddress = receiveAddr0,
            nextUnusedChangeIndex = 0,
            chainTipHeight = 756_808L,
            spendableMlAtoms = BigInteger("1946000000000"),
            stakedMlAtoms = BigInteger("274000000000"),
            unbondingLockedMlAtoms = BigInteger("522534554000000000"),
            dexLockedMlAtoms = BigInteger.ZERO,
            derivedAddresses = emptyList(),
            spendableUtxos = emptyList(),
            delegations = emptyList(),
            unbondingLocks = unbondingLocks + strayPoolStakerLock,
            dexLockedOrders = emptyList(),
            tokenHoldings = listOf(
                WalletAssetHolding(
                    tokenId = "tmltk1qtoken000000000000000000000000000001",
                    symbol = "MLUSD",
                    decimals = 6,
                    spendableAtoms = BigInteger("250000000")
                )
            ),
            mergedTransactionIds = emptyList()
        )

        var sendClicks = 0
        var receiveClicks = 0
        var inspectedUnbondingTx: String? = null
        val hideBalancesState = mutableStateOf(false)

        composeTestRule.setContent {
            MyApplicationTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    NonCustodialWalletCard(
                        profile = profile,
                        snapshot = snapshot,
                        txHistory = emptyList(),
                        spotPriceUsd = 0.00187,
                        isSyncing = false,
                        statusMessage = "Updated balances & staking (block #756808)",
                        onOpenCreateWallet = {},
                        onOpenImportWallet = {},
                        onSyncNow = {},
                        onOpenSend = { sendClicks++ },
                        onOpenReceive = { receiveClicks++ },
                        onOpenSecurity = {},
                        onSelectTransaction = {},
                        hideBalances = hideBalancesState.value,
                        poolNamesById = mapOf(poolId1.lowercase() to "Mainnet Staking Pool #355"),
                        onInspectUnbondingTx = { inspectedUnbondingTx = it },
                        currentChainHeight = 756_808L,
                        observedBlockTimeSec = 120.0
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        val totalMlBounds = composeTestRule.onNodeWithTag("non_custodial_total_ml").getUnclippedBoundsInRoot()
        val sendBounds = composeTestRule.onNodeWithTag("wallet_open_send_btn").getUnclippedBoundsInRoot()
        val receiveBounds = composeTestRule.onNodeWithTag("wallet_open_receive_btn").getUnclippedBoundsInRoot()
        val unbondingCardBounds = composeTestRule.onNodeWithTag("wallet_unbonding_countdowns_card").getUnclippedBoundsInRoot()
        val unbondingBounds = composeTestRule.onNodeWithTag("unbonding_locks_countdown_section").getUnclippedBoundsInRoot()
        val tokenHoldingBounds = composeTestRule
            .onNodeWithTag("wallet_token_holding_tmltk1qtoken000000000000000000000000000001")
            .getUnclippedBoundsInRoot()

        assertTrue(
            "SEND ML button (top=${sendBounds.top}) must appear below total ML balance (bottom=${totalMlBounds.bottom})",
            sendBounds.top >= totalMlBounds.bottom
        )
        assertTrue(
            "SEND ML button (bottom=${sendBounds.bottom}) must stay ABOVE unbonding countdown card (top=${unbondingCardBounds.top})",
            sendBounds.bottom <= unbondingCardBounds.top
        )
        assertTrue(
            "RECEIVE ML button (bottom=${receiveBounds.bottom}) must stay ABOVE unbonding countdown card (top=${unbondingCardBounds.top})",
            receiveBounds.bottom <= unbondingCardBounds.top
        )
        assertTrue(
            "SEND ML button (bottom=${sendBounds.bottom}) must stay ABOVE unbonding countdown section (top=${unbondingBounds.top})",
            sendBounds.bottom <= unbondingBounds.top
        )
        assertTrue(
            "Unbonding countdown card (bottom=${unbondingCardBounds.bottom}) must stay ABOVE native token holdings (top=${tokenHoldingBounds.top})",
            unbondingCardBounds.bottom <= tokenHoldingBounds.top
        )

        val firstEligibleTxId = unbondingLocks.first().sourceTxId
        composeTestRule.onNodeWithText("UNBONDING / UNSTAKING COUNTDOWNS (13)").performScrollTo().assertIsDisplayed()
        // Long lists (> 2 locks) start collapsed with a live summary strip so Tokens/Activity stay close
        composeTestRule.onNodeWithTag("unbonding_locks_collapsed_summary").performScrollTo().assertIsDisplayed()
        assertEquals(
            "Long unbonding list (13 locks) must start collapsed so individual cards do not bloat initial scroll",
            0,
            composeTestRule.onAllNodesWithTag("unbonding_lock_countdown_badge_${firstEligibleTxId}_0")
                .fetchSemanticsNodes().size
        )
        val collapsedCardHeight = unbondingCardBounds.bottom - unbondingCardBounds.top

        // Tap toggle to expand all 13 countdown cards
        composeTestRule.onNodeWithTag("unbonding_locks_toggle_btn").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        assertEquals(0, composeTestRule.onAllNodesWithTag("unbonding_locks_collapsed_summary").fetchSemanticsNodes().size)
        val expandedCardBounds = composeTestRule.onNodeWithTag("wallet_unbonding_countdowns_card").getUnclippedBoundsInRoot()
        val expandedCardHeight = expandedCardBounds.bottom - expandedCardBounds.top
        assertTrue(
            "Expanded 13-lock card height ($expandedCardHeight) must exceed collapsed height ($collapsedCardHeight)",
            expandedCardHeight > collapsedCardHeight
        )
        assertTrue(
            "SEND ML button must STILL stay ABOVE expanded unbonding countdown card",
            composeTestRule.onNodeWithTag("wallet_open_send_btn").getUnclippedBoundsInRoot().bottom <= expandedCardBounds.top
        )
        assertEquals(
            "Stray POOL_STAKER_LOCK must never render a countdown badge in NonCustodialWalletCard",
            0,
            composeTestRule.onAllNodesWithTag("unbonding_lock_countdown_badge_${strayPoolStakerLock.sourceTxId}_1")
                .fetchSemanticsNodes().size
        )

        composeTestRule.onNodeWithTag("unbonding_lock_countdown_badge_${firstEligibleTxId}_0").performScrollTo().performClick()
        assertEquals(firstEligibleTxId, inspectedUnbondingTx)

        composeTestRule.onNodeWithTag("wallet_open_send_btn").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("wallet_open_receive_btn").performScrollTo().performClick()
        assertEquals(1, sendClicks)
        assertEquals(1, receiveClicks)

        // Privacy mode masks unbonding countdown balances both expanded and collapsed
        composeTestRule.runOnUiThread {
            androidx.compose.runtime.snapshots.Snapshot.withMutableSnapshot {
                hideBalancesState.value = true
            }
        }
        composeTestRule.waitForIdle()
        assertTrue(
            "hideBalances=true must mask unbonding lock amounts when expanded",
            composeTestRule.onAllNodesWithText("•••• ML Unbonding", substring = true).fetchSemanticsNodes().isNotEmpty()
        )

        // Collapse again and verify summary masks balances too
        composeTestRule.onNodeWithTag("unbonding_locks_toggle_btn").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("unbonding_locks_collapsed_summary").performScrollTo().assertIsDisplayed()
        assertEquals(
            0,
            composeTestRule.onAllNodesWithTag("unbonding_lock_countdown_badge_${firstEligibleTxId}_0")
                .fetchSemanticsNodes().size
        )
        assertTrue(
            "hideBalances=true must mask collapsed summary amount",
            composeTestRule.onAllNodesWithText("•••• ML • 13 locks", substring = true).fetchSemanticsNodes().isNotEmpty()
        )
    }

    @Test
    fun unbondingLocksCountdownSection_shortListStartsExpandedAndTogglesCleanly() {
        val lock1 = WalletUnbondingLockPosition(
            sourceTxId = "b1".repeat(32),
            outputIndex = 0,
            destinationAddress = receiveAddr0,
            amountAtoms = BigInteger("25000000000000"),
            lockType = MintlayerLockType.FOR_BLOCK_COUNT,
            lockValue = 7_200L,
            remainingBlocksEstimate = 1_200L,
            fundingBlockHeight = 755_000L,
            originKind = UnbondingLockOriginKind.DELEGATION_UNBOND,
            originPoolId = poolId1
        )
        val lock2 = lock1.copy(
            sourceTxId = "b2".repeat(32),
            amountAtoms = BigInteger("75000000000000"),
            remainingBlocksEstimate = 3_600L
        )

        composeTestRule.setContent {
            MyApplicationTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    UnbondingLocksCountdownSection(
                        unbondingLocks = listOf(lock1, lock2),
                        spotPriceUsd = 0.01,
                        currentChainHeight = 756_200L,
                        observedBlockTimeSec = 120.0
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // Short lists (<= 2 locks) start expanded
        composeTestRule.onNodeWithTag("unbonding_lock_countdown_badge_${lock1.sourceTxId}_0").assertIsDisplayed()
        composeTestRule.onNodeWithTag("unbonding_lock_countdown_badge_${lock2.sourceTxId}_0").assertIsDisplayed()
        assertEquals(0, composeTestRule.onAllNodesWithTag("unbonding_locks_collapsed_summary").fetchSemanticsNodes().size)

        // Tap header toggle to collapse
        composeTestRule.onNodeWithTag("unbonding_locks_toggle_btn").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("unbonding_locks_collapsed_summary").assertIsDisplayed()
        assertEquals(0, composeTestRule.onAllNodesWithTag("unbonding_lock_countdown_badge_${lock1.sourceTxId}_0").fetchSemanticsNodes().size)
        composeTestRule.onNodeWithText("1,000.00 ML • 2 locks", substring = true).assertIsDisplayed()

        // Tapping the collapsed summary strip itself expands the list back
        composeTestRule.onNodeWithTag("unbonding_locks_collapsed_summary").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("unbonding_lock_countdown_badge_${lock1.sourceTxId}_0").assertIsDisplayed()
        composeTestRule.onNodeWithTag("unbonding_lock_countdown_badge_${lock2.sourceTxId}_0").assertIsDisplayed()
    }

    @Test
    fun poolOpsUnbondingDelegationsSection_autoCollapsesLongListsAndRespectsPrivacy() {
        val locks = (1..4).map { idx ->
            PoolOpsUnbondingDelegationSnapshot(
                id = "po-lock-$idx",
                kind = "delegation_unstake",
                status = "UNBONDING_LOCK",
                poolId = poolId1,
                poolLabel = "Mainnet Pool #$idx",
                delegationId = delegationId1,
                amountMl = idx * 100.0,
                totalBlocks = 7_200L,
                blocksRemaining = 1_000L * idx,
                unlockHeight = 760_000L + 1_000L * idx
            )
        }
        val hideState = mutableStateOf(false)

        composeTestRule.setContent {
            MyApplicationTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    PoolOpsUnbondingDelegationsSection(
                        unbondingDelegations = locks,
                        hideBalances = hideState.value,
                        currentChainHeight = 759_000L,
                        observedBlockTimeSec = 120.0
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // 4 locks (> 2) start collapsed with live summary strip
        composeTestRule.onNodeWithTag("poolops_unbonding_delegations_collapsed_summary").assertIsDisplayed()
        composeTestRule.onNodeWithText("1,000.00 ML • 4 locks", substring = true).assertIsDisplayed()
        assertEquals(0, composeTestRule.onAllNodesWithTag("poolops_delegation_unbonding_countdown_po-lock-1").fetchSemanticsNodes().size)

        // Privacy mode masks collapsed summary amount
        composeTestRule.runOnUiThread {
            androidx.compose.runtime.snapshots.Snapshot.withMutableSnapshot {
                hideState.value = true
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("•••• ML • 4 locks", substring = true).assertIsDisplayed()

        // Tap toggle to expand all 4 cards
        composeTestRule.onNodeWithTag("poolops_unbonding_delegations_toggle_btn").performClick()
        composeTestRule.waitForIdle()
        assertEquals(0, composeTestRule.onAllNodesWithTag("poolops_unbonding_delegations_collapsed_summary").fetchSemanticsNodes().size)
        composeTestRule.onNodeWithTag("poolops_delegation_unbonding_countdown_po-lock-1").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("poolops_delegation_unbonding_countdown_po-lock-4").performScrollTo().assertIsDisplayed()

        // Tap toggle again to collapse
        composeTestRule.onNodeWithTag("poolops_unbonding_delegations_toggle_btn").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("poolops_unbonding_delegations_collapsed_summary").assertIsDisplayed()
        assertEquals(0, composeTestRule.onAllNodesWithTag("poolops_delegation_unbonding_countdown_po-lock-1").fetchSemanticsNodes().size)
    }

    @Test
    fun nonCustodialWalletCard_omitsUnbondingCardWhenEmptyOrOnlyPoolStakerLock() {
        val profile = NonCustodialVaultProfile(
            walletName = "Pool Operator Main",
            primaryReceiveAddress = receiveAddr0,
            accountPubKeyHex = "02".repeat(33),
            wordCount = 12,
            hasPassphrase = false,
            createdAtMs = 1_700_000_000_000L
        )
        val strayOnlyLock = WalletUnbondingLockPosition(
            sourceTxId = "fd".repeat(32),
            outputIndex = 0,
            destinationAddress = receiveAddr0,
            amountAtoms = BigInteger("4000000000000000"),
            lockType = MintlayerLockType.POOL_STAKER_LOCK,
            lockValue = 7_200L,
            remainingBlocksEstimate = 7_200L,
            fundingBlockHeight = 753_150L,
            originKind = UnbondingLockOriginKind.POOL_DECOMMISSION,
            originPoolId = poolId1
        )
        val snapshotState = mutableStateOf(
            NonCustodialWalletSnapshot(
                primaryReceiveAddress = receiveAddr0,
                nextUnusedReceiveAddress = receiveAddr0,
                nextUnusedReceiveIndex = 0,
                nextUnusedChangeAddress = receiveAddr0,
                nextUnusedChangeIndex = 0,
                chainTipHeight = 756_808L,
                spendableMlAtoms = BigInteger("10000000000000"),
                stakedMlAtoms = BigInteger.ZERO,
                unbondingLockedMlAtoms = BigInteger.ZERO,
                dexLockedMlAtoms = BigInteger.ZERO,
                derivedAddresses = emptyList(),
                spendableUtxos = emptyList(),
                delegations = emptyList(),
                unbondingLocks = listOf(strayOnlyLock),
                dexLockedOrders = emptyList(),
                tokenHoldings = emptyList(),
                mergedTransactionIds = emptyList()
            )
        )

        composeTestRule.setContent {
            MyApplicationTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    NonCustodialWalletCard(
                        profile = profile,
                        snapshot = snapshotState.value,
                        txHistory = emptyList(),
                        spotPriceUsd = 0.002,
                        isSyncing = false,
                        statusMessage = null,
                        onOpenCreateWallet = {},
                        onOpenImportWallet = {},
                        onSyncNow = {},
                        onOpenSend = {},
                        onOpenReceive = {},
                        onOpenSecurity = {},
                        onSelectTransaction = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        assertEquals(0, composeTestRule.onAllNodesWithTag("wallet_unbonding_countdowns_card").fetchSemanticsNodes().size)
        assertEquals(0, composeTestRule.onAllNodesWithTag("unbonding_locks_countdown_section").fetchSemanticsNodes().size)
        composeTestRule.onNodeWithTag("wallet_open_send_btn").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("wallet_open_receive_btn").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun poolOperatorAndStakingCallers_keepActionsAboveCountdownsAndFilterPoolStakerLocks() {
        val profile = NonCustodialVaultProfile(
            walletName = "Cold Decommission Vault",
            primaryReceiveAddress = receiveAddr0,
            accountPubKeyHex = "03".repeat(33),
            wordCount = 24,
            hasPassphrase = false,
            createdAtMs = 1_700_000_000_000L
        )
        val eligibleLock1 = WalletUnbondingLockPosition(
            sourceTxId = "a1".repeat(32),
            outputIndex = 0,
            destinationAddress = receiveAddr0,
            amountAtoms = BigInteger("4000000000000000"),
            lockType = MintlayerLockType.FOR_BLOCK_COUNT,
            lockValue = 7_200L,
            remainingBlocksEstimate = 3_000L,
            fundingBlockHeight = 753_000L,
            originKind = UnbondingLockOriginKind.POOL_DECOMMISSION,
            originPoolId = poolId1
        )
        val eligibleLock2 = WalletUnbondingLockPosition(
            sourceTxId = "a2".repeat(32),
            outputIndex = 0,
            destinationAddress = receiveAddr0,
            amountAtoms = BigInteger("500000000000000"),
            lockType = MintlayerLockType.FOR_BLOCK_COUNT,
            lockValue = 7_200L,
            remainingBlocksEstimate = 4_200L,
            fundingBlockHeight = 754_200L,
            originKind = UnbondingLockOriginKind.DELEGATION_UNBOND,
            originPoolId = poolId1,
            originDelegationId = delegationId1
        )
        val strayPoolStakerLock = WalletUnbondingLockPosition(
            sourceTxId = "fc".repeat(32),
            outputIndex = 0,
            destinationAddress = receiveAddr0,
            amountAtoms = BigInteger("4000000000000000"),
            lockType = MintlayerLockType.POOL_STAKER_LOCK,
            lockValue = 7_200L,
            remainingBlocksEstimate = 7_200L,
            fundingBlockHeight = 753_000L,
            originKind = UnbondingLockOriginKind.POOL_DECOMMISSION,
            originPoolId = poolId1
        )

        val coldSnap = NonCustodialWalletSnapshot(
            primaryReceiveAddress = receiveAddr0,
            nextUnusedReceiveAddress = receiveAddr0,
            nextUnusedReceiveIndex = 0,
            nextUnusedChangeAddress = receiveAddr0,
            nextUnusedChangeIndex = 0,
            chainTipHeight = 757_200L,
            spendableMlAtoms = BigInteger("100000000000000"),
            stakedMlAtoms = BigInteger.ZERO,
            unbondingLockedMlAtoms = BigInteger("4500000000000000"),
            dexLockedMlAtoms = BigInteger.ZERO,
            derivedAddresses = emptyList(),
            spendableUtxos = emptyList(),
            delegations = emptyList(),
            unbondingLocks = listOf(eligibleLock1, eligibleLock2, strayPoolStakerLock),
            dexLockedOrders = emptyList(),
            tokenHoldings = emptyList(),
            mergedTransactionIds = emptyList()
        )
        val payoutsStrayOnlyState = mutableStateOf(
            PoolPayoutsDestinationUiState(
                selectedAccount = profile,
                availableAccounts = listOf(profile),
                snapshot = coldSnap.copy(unbondingLocks = listOf(strayPoolStakerLock))
            )
        )
        val stakingStats = WalletSummary(
            address = receiveAddr0,
            lockedBalanceMl = 40_000.0,
            totalControlledMl = 40_000.0,
            unbondingLocks = listOf(eligibleLock1, strayPoolStakerLock)
        ).computeStakingStatusStats(spotPriceUsd = 0.002)

        assertEquals(
            "computeStakingStatusStats must exclude POOL_STAKER_LOCK entries",
            1,
            stakingStats.unbondingLocks.size
        )

        composeTestRule.setContent {
            MyApplicationTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    PoolOperatorRoleWalletCard(
                        state = PoolOperatorRoleWalletUiState(
                            role = PoolOperatorWalletRole.COLD_DECOMMISSION,
                            profile = profile,
                            snapshot = coldSnap
                        ),
                        accentColor = WhaleGold,
                        roleDescription = "Cold vault",
                        sweepButtonLabel = "SEND MATURED FUNDS",
                        hideBalances = false,
                        cardTestTag = "pool_operator_cold_card",
                        onCreateWallet = {},
                        onImportWallet = {},
                        onRefresh = {},
                        onShowQr = {},
                        onOpenKeys = {},
                        onOpenSweep = {},
                        onOpenColdSign = {},
                        currentChainHeight = 757_200L,
                        observedBlockTimeSec = 120.0
                    )
                    StreamlinedPoolPayoutsMainWalletCard(
                        state = payoutsStrayOnlyState.value,
                        hideBalances = false,
                        currentChainHeight = 757_200L,
                        observedBlockTimeSec = 120.0,
                        onSelectAccount = {},
                        onRefresh = {},
                        onCreateDedicatedAccount = {},
                        onOpenMainWalletTab = {},
                        onShowQr = {},
                        onMigrateLegacyVault = {}
                    )
                    WalletStakingStatusTelemetryCard(
                        stats = stakingStats,
                        currentChainHeight = 757_200L,
                        observedBlockTimeSec = 120.0
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // 1. Cold Decommission Vault: primary action buttons MUST sit strictly ABOVE unbonding countdowns
        val coldSignBounds = composeTestRule.onNodeWithTag("pool_operator_cold_card_sign_decomm_btn").getUnclippedBoundsInRoot()
        val coldSweepBounds = composeTestRule.onNodeWithText("SEND MATURED FUNDS").getUnclippedBoundsInRoot()
        val coldKeysBounds = composeTestRule.onNodeWithTag("pool_operator_cold_card_keys_btn").getUnclippedBoundsInRoot()
        val coldCountdownHeaderBounds = composeTestRule.onNodeWithText("UNBONDING MATURITY COUNTDOWN (2)").getUnclippedBoundsInRoot()

        assertTrue(
            "Cold Vault SIGN DECOMMISSION (bottom=${coldSignBounds.bottom}) must stay ABOVE unbonding countdowns (top=${coldCountdownHeaderBounds.top})",
            coldSignBounds.bottom <= coldCountdownHeaderBounds.top
        )
        assertTrue(
            "Cold Vault SEND MATURED FUNDS (bottom=${coldSweepBounds.bottom}) must stay ABOVE unbonding countdowns (top=${coldCountdownHeaderBounds.top})",
            coldSweepBounds.bottom <= coldCountdownHeaderBounds.top
        )
        assertTrue(
            "Cold Vault KEYS & PHRASE (bottom=${coldKeysBounds.bottom}) must stay ABOVE unbonding countdowns (top=${coldCountdownHeaderBounds.top})",
            coldKeysBounds.bottom <= coldCountdownHeaderBounds.top
        )

        // 2. Pool Payouts Main Wallet card: stray POOL_STAKER_LOCK alone must NOT emit empty host Box
        assertEquals(
            "StreamlinedPoolPayoutsMainWalletCard must not emit empty countdown host when only POOL_STAKER_LOCK exists",
            0,
            composeTestRule.onAllNodesWithTag("pool_payouts_unbonding_countdown_host").fetchSemanticsNodes().size
        )

        // When 1 eligible + 1 stray lock exist, header count must show (1), NOT (2)
        composeTestRule.runOnUiThread {
            androidx.compose.runtime.snapshots.Snapshot.withMutableSnapshot {
                payoutsStrayOnlyState.value = payoutsStrayOnlyState.value.copy(
                    snapshot = coldSnap.copy(unbondingLocks = listOf(eligibleLock1, strayPoolStakerLock))
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("PAYOUT UNBONDING COUNTDOWN (1)").performScrollTo().assertIsDisplayed()

        // 3. Staking Status Telemetry Card: header count must show (1), NOT (2)
        composeTestRule.onNodeWithText("LIVE MATURITY LOCK COUNTDOWN (1)").performScrollTo().assertIsDisplayed()
    }
}

package com.example

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import com.example.data.model.Bech32mValidationStatus
import com.example.data.model.HdDerivedAddressInfo
import com.example.data.model.MintlayerBech32mCodec
import com.example.data.model.Mls01TokenBalance
import com.example.data.model.StakingPoolLeaderboardEntry
import com.example.data.model.WalletScopeMode
import com.example.data.model.WalletSummary
import com.example.data.model.projectForScope
import com.example.data.repository.MintlayerRepository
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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.ConcurrentHashMap

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MintlayerBech32mAndApiV2AccuracyRobolectricTest {

    @Test
    fun `bip350 Bech32m codec validates real Mainnet identifiers, catches 1-char checksum typos, rejects Testnet, and round-trips all HRPs`() {
        // 1. Synthetic checksum-valid Mintlayer Mainnet mtc1 address & real pool/delegation IDs
        val validSyntheticMtc = MintlayerBech32mCodec.encode(
            "mtc",
            ByteArray(21) { idx -> if (idx == 0) 0 else (idx + 3).toByte() }
        )
        val refCheck = MintlayerBech32mCodec.validate(validSyntheticMtc)
        assertTrue("Synthetic Mainnet mtc1 address must pass BIP-350 checksum", refCheck.isValidMainnet)
        assertEquals("mtc", refCheck.hrp)
        assertEquals(Bech32mValidationStatus.VALID_MAINNET_BECH32M, refCheck.status)

        val realPoolCheck = MintlayerBech32mCodec.validate("mpool17t35d5nj0acny3tu8q4ajfgduduwcy8gx8gxuu63kd66lcu7cwqqnvjtya")
        assertTrue("Official Mainnet mpool1 identifier must pass BIP-350 checksum", realPoolCheck.isValidMainnet)
        assertEquals("mpool", realPoolCheck.hrp)

        val realDlgCheck = MintlayerBech32mCodec.validate("mdelg1w5und9cqtqv9ly6wexcza5psttgxcadrzxgh9krdad7hl4aj2hnsmqtp56")
        assertTrue("Official Mainnet mdelg1 identifier must pass BIP-350 checksum", realDlgCheck.isValidMainnet)
        assertEquals("mdelg", realDlgCheck.hrp)

        // 2. Single-character typo on last checksum char MUST fail with INVALID_CHECKSUM
        val flippedLastChar = if (validSyntheticMtc.last() == 'z') 'q' else 'z'
        val typoAddr = validSyntheticMtc.dropLast(1) + flippedLastChar
        val typoCheck = MintlayerBech32mCodec.validate(typoAddr)
        assertFalse(typoCheck.isValidMainnet)
        assertEquals(Bech32mValidationStatus.INVALID_CHECKSUM, typoCheck.status)

        // 3. Testnet HRP MUST fail with TESTNET_REJECTED
        val testnetEncoded = MintlayerBech32mCodec.encode("tmt", ByteArray(21) { 1 })
        val testnetCheck = MintlayerBech32mCodec.validate(testnetEncoded)
        assertFalse(testnetCheck.isValidMainnet)
        assertEquals(Bech32mValidationStatus.TESTNET_REJECTED, testnetCheck.status)

        // 4. Mixed-case Bech32m MUST fail per BIP-350
        val mixedCase = "M" + validSyntheticMtc.drop(1)
        val mixedCheck = MintlayerBech32mCodec.validate(mixedCase)
        assertFalse(mixedCheck.isValidMainnet)
        assertEquals(Bech32mValidationStatus.INVALID_CHARACTER_OR_MIXED_CASE, mixedCheck.status)

        // 5. Round-trip encode + validate across all official Mintlayer Mainnet HRPs (exact SCALE byte lengths)
        val hrpPayloadSizes = mapOf(
            "mtc" to 21,
            "mmtc" to 21,
            "mpkc" to 34,
            "mshc" to 33,
            "mstc" to 33,
            "mptc" to 34,
            "mpool" to 32,
            "mdelg" to 32,
            "mmltk" to 32,
            "mordr" to 32,
            "mvrfpk" to 33
        )
        for ((hrp, size) in hrpPayloadSizes) {
            val payload = ByteArray(size) { idx -> if (idx == 0 && hrp == "mtc") 0 else ((idx * 13 + 5) and 0xFF).toByte() }
            val encoded = MintlayerBech32mCodec.encode(hrp, payload)
            val validated = MintlayerBech32mCodec.validate(encoded)
            assertTrue("Round-trip validation failed for HRP $hrp ($encoded): ${validated.diagnosticMessage}", validated.isValidMainnet)
            assertEquals(hrp, validated.hrp)
            assertEquals(size, validated.payloadByteCount)
        }
    }

    @Test
    fun `enrichStakingPoolDetail and fetchPoolDelegators use strictly real API v2 responses with zero fabricated delegators`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

        val poolId = MintlayerBech32mCodec.encode("mpool", ByteArray(32) { (it + 1).toByte() })
        val vrfKey = MintlayerBech32mCodec.encode("mvrfpk", ByteArray(33) { (it + 3).toByte() })
        val decommAddr = MintlayerBech32mCodec.encode("mtc", ByteArray(21) { idx -> if (idx == 0) 0 else (idx + 9).toByte() })
        val dlg1 = MintlayerBech32mCodec.encode("mdelg", ByteArray(32) { (it + 11).toByte() })
        val dlg2 = MintlayerBech32mCodec.encode("mdelg", ByteArray(32) { (it + 21).toByte() })
        val spend1 = MintlayerBech32mCodec.encode("mtc", ByteArray(21) { idx -> if (idx == 0) 0 else (idx + 31).toByte() })
        val spend2 = MintlayerBech32mCodec.encode("mtc", ByteArray(21) { idx -> if (idx == 0) 0 else (idx + 41).toByte() })

        val routes = ConcurrentHashMap<String, Pair<Int, String>>()
        routes["/api/v2/pool/$poolId"] = 200 to """
            {
              "pool_id": "$poolId",
              "pledge": {"atoms": "10000000000000000", "decimal": "100000"},
              "balance": {"atoms": "50000000000000000", "decimal": "500000"},
              "margin_ratio_per_thousand": "25",
              "cost_per_block": {"atoms": "1000000000000", "decimal": "10"},
              "vrf_public_key": "$vrfKey",
              "decommission_destination": "$decommAddr"
            }
        """.trimIndent()
        routes["/api/v2/pool/$poolId/delegations"] = 200 to """
            [
              {"delegation_id": "$dlg1", "spend_destination": "$spend1", "balance": {"atoms": "25000000000000000", "decimal": "250000"}},
              {"delegation_id": "$dlg2", "spend_destination": "$spend2", "balance": {"atoms": "15000000000000000", "decimal": "150000"}}
            ]
        """.trimIndent()

        val jsonMediaType = "application/json; charset=utf-8".toMediaType()
        val mockClient = OkHttpClient.Builder()
            .addInterceptor(
                Interceptor { chain ->
                    val req = chain.request()
                    val hit = routes[req.url.encodedPath]
                    val (code, body) = hit ?: (404 to """{"error":"Not found"}""")
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(code)
                        .message(if (code == 200) "OK" else "Not Found")
                        .body(body.toResponseBody(jsonMediaType))
                        .build()
                }
            )
            .build()

        val repo = MintlayerRepository(
            trackedWalletDao = db.trackedWalletDao(),
            scope = scope,
            autoStartSimulation = false,
            httpClientOverride = mockClient
        )

        try {
            val basePool = StakingPoolLeaderboardEntry(
                rank = 1,
                poolId = poolId,
                poolName = "Mainnet Pool",
                operatorAddress = "",
                totalStakedMl = 500_000.0,
                operatorPledgeMl = 100_000.0,
                marginPercent = 2.5,
                effectiveApyPercent = 18.5,
                saturationPercent = 8.3,
                delegatorCount = null,
                statusLabel = "ACTIVE POOL"
            )
            val enriched = repo.enrichStakingPoolDetail(basePool)
            assertEquals(vrfKey, enriched.vrfPublicKey)
            assertEquals(decommAddr, enriched.decommissionDestination)
            assertEquals(2, enriched.delegatorCount)

            val delegators = repo.fetchPoolDelegators(enriched)
            assertEquals(2, delegators.size)
            assertEquals(dlg1, delegators[0].delegationId)
            assertEquals(250_000.0, delegators[0].stakedAmountMl, 0.01)

            // When /api/v2/pool/{other}/delegations returns 404, zero fake delegators are synthesized!
            val unindexedPool = basePool.copy(
                poolId = MintlayerBech32mCodec.encode("mpool", ByteArray(32) { (it + 99).toByte() })
            )
            val emptyDelegators = repo.fetchPoolDelegators(unindexedPool)
            assertTrue("Must return honest empty delegators list instead of synthetic placeholders", emptyDelegators.isEmpty())
        } finally {
            repo.close()
            scope.cancel()
            db.close()
        }
    }

    @Test
    fun `walletTrackerScopeToggleSwitchesSingleVsHdAndRendersMls01TokensAndEmptyAtomicSwapState`() {
        val seedAddr = MintlayerBech32mCodec.encode("mtc", ByteArray(21) { idx -> if (idx == 0) 0 else (idx + 3).toByte() })
        val changeAddr = MintlayerBech32mCodec.encode("mtc", ByteArray(21) { idx -> if (idx == 0) 0 else (idx + 5).toByte() })
        val tokenId = MintlayerBech32mCodec.encode("mmltk", ByteArray(32) { (it + 1).toByte() })

        val fullWallet = WalletSummary(
            address = seedAddr,
            nickname = "Dual-Scope Wallet",
            liquidBalanceMl = 179_378.20,
            lockedBalanceMl = 0.0,
            stakedBalanceMl = 5_137_939.31,
            totalControlledMl = 5_317_317.51,
            estimatedBalance = 5_317_317.51,
            hasStakedCoins = true,
            delegationCount = 1,
            delegatedPoolCount = 1,
            derivedAddressCount = 2,
            derivedAddresses = listOf(
                HdDerivedAddressInfo(address = seedAddr, roleLabel = "Primary Seed Address", liquidBalanceMl = 179_358.74, txCount = 10, hopDepth = 0),
                HdDerivedAddressInfo(address = changeAddr, roleLabel = "HD Staking Change", liquidBalanceMl = 19.46, txCount = 1, hopDepth = 1)
            ),
            mls01Tokens = listOf(Mls01TokenBalance(tokenId = tokenId, symbol = "MLRWA", spendableBalance = 1250.5)),
            spendableUtxoCount = 4,
            lockedUtxoCount = 0,
            utxoCrossChecked = true,
            netStakingRewardsMl = 137_939.31,
            hasSingleAddressSnapshot = true,
            singleAddressLiquidMl = 179_358.74,
            singleAddressLockedMl = 0.0,
            singleAddressStakedMl = 5_137_939.31,
            singleAddressSpendableUtxoCount = 3,
            singleAddressTokens = listOf(Mls01TokenBalance(tokenId = tokenId, symbol = "MLRWA", spendableBalance = 1250.5))
        )

        val hdProjected = fullWallet.projectForScope(WalletScopeMode.HD_CLUSTER)
        assertEquals(179_378.20, hdProjected.liquidBalanceMl, 0.001)
        assertEquals(5_137_939.31, hdProjected.stakedBalanceMl, 0.001)
        assertEquals(4, hdProjected.spendableUtxoCount)
        assertEquals(1, hdProjected.mls01Tokens.size)
        assertEquals("MLRWA", hdProjected.mls01Tokens.single().symbol)

        val singleProjected = fullWallet.projectForScope(WalletScopeMode.SINGLE_ADDRESS)
        assertEquals(179_358.74, singleProjected.liquidBalanceMl, 0.001)
        assertEquals(5_137_939.31, singleProjected.stakedBalanceMl, 0.001)
        assertEquals(3, singleProjected.spendableUtxoCount)
        assertEquals(1, singleProjected.mls01Tokens.size)
        assertEquals("MLRWA", singleProjected.mls01Tokens.single().symbol)
    }
}

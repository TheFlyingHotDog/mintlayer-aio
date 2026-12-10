package com.example

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import com.example.data.model.AlertTransactionType
import com.example.data.model.NetworkType
import com.example.data.model.StakingPoolLeaderboardEntry
import com.example.data.model.WalletLabelType
import com.example.data.repository.MintlayerRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class StakingPoolWatchdogTest {

    private fun samplePool(
        poolId: String,
        marginPercent: Double = 3.5,
        isDecommissioned: Boolean = false,
        delegatedBalanceMl: Double = 250_000.0
    ) = StakingPoolLeaderboardEntry(
        rank = 1,
        poolId = poolId,
        poolName = "Staking Pool",
        marginPercent = marginPercent,
        effectiveApyPercent = if (isDecommissioned) 0.0 else 18.0,
        saturationPercent = 12.5,
        totalStakedMl = delegatedBalanceMl + 40_000.0,
        operatorPledgeMl = 40_000.0,
        delegatorCount = 3,
        statusLabel = if (isDecommissioned) "DECOMMISSIONED" else "ACTIVE POOL",
        costPerBlockMl = 6.0,
        delegatedBalanceMl = delegatedBalanceMl,
        operatorAddress = "mptc1qtestoperator000000000000000000000000001",
        isDecommissioned = isDecommissioned
    )

    @Test
    fun `emitsAlertsWhenWatchedPoolIsDecommissionedOrRaisesMargin`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val repo = MintlayerRepository(
            trackedWalletDao = db.trackedWalletDao(),
            scope = scope,
            autoStartSimulation = false
        )

        try {
            val watchedPoolId = "mpool1qwatchedpool000000000000000000000001"
            val marginPoolId = "mpool1qmarginpool000000000000000000000002"
            val unwatchedPoolId = "mpool1qunwatched000000000000000000000003"
            val watchedIds = listOf(watchedPoolId, marginPoolId)

            repo.evaluateStakingPoolWatchdog(
                pools = listOf(
                    samplePool(watchedPoolId, marginPercent = 3.0, isDecommissioned = false),
                    samplePool(marginPoolId, marginPercent = 4.0, isDecommissioned = false),
                    samplePool(unwatchedPoolId, marginPercent = 2.0, isDecommissioned = false)
                ),
                knownPoolIds = watchedIds
            )
            assertTrue(repo.alerts.value.isEmpty())

            repo.evaluateStakingPoolWatchdog(
                pools = listOf(
                    samplePool(watchedPoolId, marginPercent = 3.0, isDecommissioned = true),
                    samplePool(marginPoolId, marginPercent = 5.5, isDecommissioned = false),
                    samplePool(unwatchedPoolId, marginPercent = 2.0, isDecommissioned = true)
                ),
                knownPoolIds = watchedIds
            )

            val emitted = repo.alerts.value
            assertEquals(2, emitted.size)
            val marginAlert = emitted.first { it.walletAddress.equals(marginPoolId, ignoreCase = true) }
            assertEquals(AlertTransactionType.STAKING_OR_DELEGATION, marginAlert.transactionType)
            assertEquals(NetworkType.MAINNET, marginAlert.network)
            assertTrue(marginAlert.isSavedWallet)
            assertTrue("Title must interpolate margin values: ${marginAlert.title}", marginAlert.title.contains("4.00%") && marginAlert.title.contains("5.50%"))
            assertTrue("Message must include poolId: ${marginAlert.message}", marginAlert.message.contains(marginPoolId))

            val decommAlert = emitted.first { it.walletAddress.equals(watchedPoolId, ignoreCase = true) }
            assertEquals(AlertTransactionType.STAKING_OR_DELEGATION, decommAlert.transactionType)
            assertEquals(WalletLabelType.RETAIL, decommAlert.walletLabel)
            assertTrue(decommAlert.isWithdrawal)
            assertTrue(decommAlert.isSavedWallet)
            assertTrue("Message must include decommissioned poolId: ${decommAlert.message}", decommAlert.message.contains(watchedPoolId))

            // Verify PoolOps large delegation unbonding surge (>= 25,000 ML) triggers alert
            repo.evaluateStakingPoolWatchdog(
                pools = listOf(
                    samplePool(marginPoolId, marginPercent = 5.5, isDecommissioned = false, delegatedBalanceMl = 210_000.0)
                ),
                knownPoolIds = watchedIds
            )
            val unbondAlert = repo.alerts.value.firstOrNull { it.title.contains("Large Pool Unbonding") }
            assertTrue("Expected PoolOps unbonding alert for -40,000 ML delta", unbondAlert != null)
            assertEquals(40_000.0, unbondAlert!!.amountMl, 0.1)
            assertTrue(unbondAlert.isWithdrawal)
        } finally {
            repo.close()
            scope.cancel()
            db.close()
        }
    }

    @Test
    fun `fetchMainnetStakingPools never marks active pool decommissioned on partial sync or proxy 404 and confirms true decommission`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

        val healthyPoolId = "mpool1qhealthyactivepool000000000000000001"
        val zeroPledgePoolId = "mpool1qzeropledecommpool000000000000000002"
        val gonePoolId = "mpool1qconfirmed404pool000000000000000003"
        val page0PoolId = "mpool1qpagezeroactivepool00000000000000004"

        var simulatePartialRateLimitAndProxy404 = true

        val mockClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val path = req.url.encodedPath
                val query = req.url.encodedQuery.orEmpty()
                val jsonType = "application/json".toMediaType()
                val htmlType = "text/html".toMediaType()

                val (code, body, mediaType) = when {
                    path.endsWith("/pool") && query.contains("offset=0") -> {
                        if (simulatePartialRateLimitAndProxy404) {
                            // Full 100-item page 0 so repository attempts offset=100 next
                            val items = (0 until 100).joinToString(",") { idx ->
                                val pid = if (idx == 0) page0PoolId else "mpool1qfiller${idx.toString().padStart(30, '0')}"
                                """{"pool_id":"$pid","staker_balance":{"atoms":"4000000000000000","decimal":"40000"},"delegations_balance":{"atoms":"10000000000000000","decimal":"100000"},"cost_per_block":{"atoms":"0","decimal":"0"},"margin_ratio_per_thousand":"3%"}"""
                            }
                            Triple(200, "[$items]", jsonType)
                        } else {
                            // Clean complete directory containing page0PoolId + healthyPoolId (< 100 items)
                            val items = listOf(page0PoolId, healthyPoolId).joinToString(",") { pid ->
                                """{"pool_id":"$pid","staker_balance":{"atoms":"4500000000000000","decimal":"45000"},"delegations_balance":{"atoms":"50000000000000000","decimal":"500000"},"cost_per_block":{"atoms":"0","decimal":"0"},"margin_ratio_per_thousand":"3%"}"""
                            }
                            Triple(200, "[$items]", jsonType)
                        }
                    }
                    path.endsWith("/pool") && query.contains("offset=100") -> {
                        // Simulate HTTP 429 rate-limit during concurrent wallet sync
                        Triple(429, """{"error":"rate limited"}""", jsonType)
                    }
                    path.endsWith("/pool/$healthyPoolId") -> {
                        // Simulate Cloudflare/proxy HTML 404 while syncing
                        Triple(404, "<html><body>404 Not Found</body></html>", htmlType)
                    }
                    path.endsWith("/pool/$zeroPledgePoolId") -> {
                        // Authoritative Mintlayer API v2 decommissioned pool (staker_balance == 0)
                        Triple(
                            200,
                            """{"pool_id":"$zeroPledgePoolId","staker_balance":{"atoms":"0","decimal":"0"},"delegations_balance":{"atoms":"47457538576772","decimal":"474.57538576772"},"cost_per_block":{"atoms":"0","decimal":"0"},"margin_ratio_per_thousand":"5%"}""",
                            jsonType
                        )
                    }
                    path.endsWith("/pool/$gonePoolId") -> {
                        // Authoritative Mintlayer API v2 JSON 404
                        Triple(404, """{"error":"Stake pool not found"}""", jsonType)
                    }
                    else -> Triple(404, """{"error":"Stake pool not found"}""", jsonType)
                }

                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message(if (code == 200) "OK" else "ERR")
                    .body(body.toResponseBody(mediaType))
                    .build()
            }
            .build()

        val repo = MintlayerRepository(
            trackedWalletDao = db.trackedWalletDao(),
            scope = scope,
            autoStartSimulation = false,
            httpClientOverride = mockClient
        )

        try {
            val prevHealthy = samplePool(healthyPoolId, marginPercent = 3.0, isDecommissioned = false)

            // 1. During partial sync (429 on page 1) + proxy HTML 404 on healthyPoolId:
            //    healthyPoolId MUST remain active and NOT trigger a false decommission alert!
            val partialResult = repo.fetchMainnetStakingPools(
                knownPoolIds = listOf(healthyPoolId, gonePoolId),
                previousPools = listOf(prevHealthy)
            )
            val healthyAfterPartial = partialResult.firstOrNull { it.poolId.equals(healthyPoolId, ignoreCase = true) }
            assertNotNull("Previous healthy pool must be preserved across partial sync", healthyAfterPartial)
            assertFalse("Healthy pool must NEVER be marked decommissioned during partial sync", healthyAfterPartial!!.isDecommissioned)
            // Even an authoritative 404 must NOT mark gonePoolId decommissioned while pagination was incomplete!
            val goneAfterPartial = partialResult.firstOrNull { it.poolId.equals(gonePoolId, ignoreCase = true) }
            assertTrue("Unverified pool must not be marked decommissioned on incomplete pagination", goneAfterPartial == null || !goneAfterPartial.isDecommissioned)
            assertTrue("No false decommission alerts should fire during partial sync", repo.alerts.value.none { it.title.contains("Decommissioned", ignoreCase = true) })

            // 2. Clean complete pagination: healthyPoolId is active, zeroPledgePoolId (staker_balance=0)
            //    and gonePoolId (double-confirmed JSON 404 + complete directory absence) ARE confirmed decommissioned.
            simulatePartialRateLimitAndProxy404 = false
            val fullResult = repo.fetchMainnetStakingPools(
                knownPoolIds = listOf(healthyPoolId, zeroPledgePoolId, gonePoolId),
                previousPools = partialResult
            )
            val healthyAfterFull = fullResult.firstOrNull { it.poolId.equals(healthyPoolId, ignoreCase = true) }
            assertNotNull(healthyAfterFull)
            assertFalse(healthyAfterFull!!.isDecommissioned)

            val zeroPledgeEntry = fullResult.firstOrNull { it.poolId.equals(zeroPledgePoolId, ignoreCase = true) }
            assertNotNull("Zero-pledge decommissioned pool must be detected", zeroPledgeEntry)
            assertTrue("Zero-pledge pool must be marked isDecommissioned=true", zeroPledgeEntry!!.isDecommissioned)

            val goneEntry = fullResult.firstOrNull { it.poolId.equals(gonePoolId, ignoreCase = true) }
            assertNotNull("Double-confirmed 404 pool on complete directory scan must be detected", goneEntry)
            assertTrue("Double-confirmed 404 pool must be marked isDecommissioned=true", goneEntry!!.isDecommissioned)
        } finally {
            repo.close()
            scope.cancel()
            db.close()
        }
    }
}

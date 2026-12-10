package com.example.data.repository

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ParentLineageResolverRobolectricTest {

    private lateinit var db: AppDatabase
    private lateinit var scope: CoroutineScope
    private lateinit var repository: MintlayerRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        repository = MintlayerRepository(
            trackedWalletDao = db.trackedWalletDao(),
            scope = scope,
            autoStartSimulation = false
        )
    }

    @After
    fun tearDown() {
        scope.cancel()
        db.close()
    }

    @Test
    fun resolveParentLineageChain_terminatesOnDirectAndMultiHopCycles() {
        val graph = mapOf(
            "tx_root" to listOf("tx_a", "tx_root"),
            "tx_a" to listOf("tx_b"),
            "tx_b" to listOf("tx_a", "tx_genesis")
        )

        val hops = repository.resolveParentLineageChain(
            rootTxHash = "tx_root",
            directParentsByTx = graph,
            maxDepth = 6,
            maxNodes = 64
        )

        assertEquals(listOf("tx_a"), hops[1])
        assertEquals(listOf("tx_b"), hops[2])
        assertEquals(listOf("tx_genesis"), hops[3])
        assertFalse(hops.values.flatten().any { it.equals("tx_root", ignoreCase = true) })
    }

    @Test
    fun resolveParentLineageChain_enforcesMaxDepthBound() {
        val graph = mapOf(
            "tx_tip" to listOf("tx_hop1"),
            "tx_hop1" to listOf("tx_hop2"),
            "tx_hop2" to listOf("tx_hop3"),
            "tx_hop3" to listOf("tx_hop4")
        )

        val hops = repository.resolveParentLineageChain(
            rootTxHash = "tx_tip",
            directParentsByTx = graph,
            maxDepth = 2,
            maxNodes = 64
        )

        assertEquals(setOf(1, 2), hops.keys)
        assertEquals(listOf("tx_hop1"), hops[1])
        assertEquals(listOf("tx_hop2"), hops[2])
        assertFalse(hops.containsKey(3))
    }

    @Test
    fun resolveParentLineageChain_reusesCachedParentRefsWhenNotInDirectMap() {
        repository.cacheTransactionParentRefs("tx_cached_parent", listOf("tx_origin_from_cache"))
        repository.cacheTransactionParentRefs("tx_cached_parent", listOf("tx_cached_parent", "tx_origin_from_cache"))

        val hops = repository.resolveParentLineageChain(
            rootTxHash = "tx_child",
            directParentsByTx = mapOf("tx_child" to listOf("tx_cached_parent")),
            maxDepth = 4,
            maxNodes = 32
        )

        assertEquals(listOf("tx_cached_parent"), hops[1])
        assertEquals(listOf("tx_origin_from_cache"), hops[2])
        assertTrue(hops[2]?.size == 1)
    }
}

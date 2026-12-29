package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.poolops.PoolOpsColdDecommissionUriParser
import com.example.poolops.PoolOpsCompanionClient
import com.example.poolops.PoolOpsLanDiscovery
import com.example.poolops.PoolOpsNodeStatus
import com.example.poolops.PoolOpsPairingConfig
import com.example.poolops.PoolOpsPairingUriParser
import com.example.poolops.PoolOpsSseEvent
import com.example.poolops.PoolOpsTransportGuard
import com.example.poolops.PoolOpsVaultStore
import com.example.poolops.PoolOpsWatchlistBundle
import com.example.poolops.PoolOpsWatchlistEntry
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
class PoolOpsCompanionTest {

    @Test
    fun pairingUriParser_acceptsBothSchemesAndRejectsInvalid() {
        val validPin = "0123456789abcdef".repeat(4)
        val valid1 =
            "mlsurveillance://pair-poolops?v=1&base_url=https%3A%2F%2Fpoolops.ts.net%3A8443&token=mlpo_pair_secret_123&node_id=main-node-1&fp=sha256%3A$validPin&label=Primary%20Staker"
        val parsed1 = PoolOpsPairingUriParser.parse(valid1).getOrThrow()
        assertEquals(1, parsed1.version)
        assertEquals("https://poolops.ts.net:8443", parsed1.baseUrl)
        assertEquals("mlpo_pair_secret_123", parsed1.token)
        assertEquals("main-node-1", parsed1.nodeId)
        assertEquals("Primary Staker", parsed1.label)
        assertEquals(validPin, parsed1.certFingerprintSha256)

        val valid2 =
            "mintlayeraio://pair-poolops?v=1&base_url=https%3A%2F%2F100.88.12.5%3A9100%2F&token=mlpo_pair_xyz&node_id=tailscale-box&fp=sha256:$validPin"
        val parsed2 = PoolOpsPairingUriParser.parse(valid2).getOrThrow()
        assertEquals("https://100.88.12.5:9100", parsed2.baseUrl)
        assertEquals("tailscale-box", parsed2.label)
        assertEquals(validPin, parsed2.certFingerprintSha256)

        // Cleartext HTTP and unpinned LAN/Tailscale IP URIs MUST be rejected
        assertTrue(
            PoolOpsPairingUriParser.parse(
                "mintlayeraio://pair-poolops?v=1&base_url=http%3A%2F%2F100.88.12.5%3A9100%2F&token=tok_xyz&node_id=tailscale-box"
            ).isFailure
        )
        assertTrue(
            PoolOpsPairingUriParser.parse(
                "mintlayeraio://pair-poolops?v=1&base_url=https%3A%2F%2F192.168.1.50%3A3001&token=tok_xyz&node_id=lan-box"
            ).isFailure
        )

        assertTrue(PoolOpsPairingUriParser.parse("https://example.com/pair").isFailure)
        assertTrue(PoolOpsPairingUriParser.parse("mlsurveillance://pair-poolops?v=2&base_url=https://a.ts.net&token=t&node_id=n").isFailure)
        assertTrue(PoolOpsPairingUriParser.parse("mlsurveillance://pair-poolops?v=1&base_url=https://a.ts.net&node_id=n").isFailure)
    }

    @Test
    fun transportGuard_enforcesZeroExposurePolicy() {
        val validPin = "ab".repeat(32)

        // HTTPS always accepted by validateBaseUrl
        val httpsPublic = PoolOpsTransportGuard.validateBaseUrl("https://poolops.example.com:8443/")
        assertTrue(httpsPublic.isValid)
        assertEquals("https://poolops.example.com:8443", httpsPublic.normalizedBaseUrl)
        assertFalse(httpsPublic.isPrivateHttpOrigin)

        // ALL cleartext HTTP (public, Tailscale, RFC1918 LAN, .ts.net, localhost) MUST be blocked unconditionally
        for (blockedHttp in listOf(
            "http://203.0.113.10:9100",
            "http://poolops.example.com",
            "http://100.92.14.8:9100",
            "http://192.168.1.42:9100",
            "http://10.0.0.5:9100",
            "http://172.20.4.11:9100",
            "http://staker.tail1234.ts.net:9100",
            "http://localhost:9100"
        )) {
            val res = PoolOpsTransportGuard.validateBaseUrl(blockedHttp)
            assertFalse("Cleartext HTTP must be blocked: $blockedHttp", res.isValid)
        }

        // LAN / private-IP & custom-port *.ts.net:3001 HTTPS require a 64-hex SHA-256 cert fingerprint;
        // only CA-signed Tailscale Serve (https://*.ts.net on default port 443) allows an optional pin.
        assertTrue(PoolOpsTransportGuard.validatePairingConfig("https://192.168.1.42:3001", "").isFailure)
        assertTrue(PoolOpsTransportGuard.validatePairingConfig("https://192.168.1.42:3001", validPin).isSuccess)
        assertTrue(PoolOpsTransportGuard.validatePairingConfig("https://100.92.14.8:3001", "").isFailure)
        assertTrue(PoolOpsTransportGuard.validatePairingConfig("https://100.92.14.8:3001", validPin).isSuccess)
        assertTrue(PoolOpsTransportGuard.validatePairingConfig("https://staker.tail1234.ts.net:3001", "").isFailure)
        assertTrue(PoolOpsTransportGuard.validatePairingConfig("https://staker.tail1234.ts.net:3001", validPin).isSuccess)
        assertTrue(PoolOpsTransportGuard.validatePairingConfig("https://staker.tail1234.ts.net", "").isSuccess)
        assertTrue(PoolOpsTransportGuard.validatePairingConfig("https://staker.tail1234.ts.net:443", "").isSuccess)
    }

    @Test
    fun parsersAndCanonicalDedupeKeys_matchInteropV1Contract() {
        val healthJson = """
            {
              "schema_version": 1,
              "timestamp_ms": 1733100000000,
              "node_id": "ml-staker-01",
              "network": "mainnet",
              "node_version": "1.1.0",
              "poolops_version": "0.4.2",
              "sync": {
                "is_synced": true,
                "is_initial_block_download": false,
                "best_block_height": 684210,
                "best_block_id": "0000abc",
                "best_block_timestamp_sec": 1733099990,
                "tip_lag_seconds": 10,
                "peer_count": 24
              },
              "staking": {
                "staking_enabled": true,
                "active_pools_operated": 2,
                "wallet_locked": false,
                "last_block_produced_height": 684190,
                "last_block_produced_at_ms": 1733097000000,
                "blocks_produced_24h": 4,
                "blocks_produced_7d": 26,
                "expected_blocks_7d": 25.4,
                "uptime_seconds": 864000
              },
              "status": "HEALTHY"
            }
        """.trimIndent()
        val health = PoolOpsCompanionClient.parseHealthJson(healthJson, latencyMs = 42L)
        assertEquals(PoolOpsNodeStatus.HEALTHY, health.status)
        assertEquals(684210L, health.sync.bestBlockHeight)
        assertEquals(24, health.sync.peerCount)
        assertTrue(health.staking.stakingEnabled)
        assertEquals(2, health.staking.activePoolsOperated)
        assertEquals(42L, health.latencyMs)
        assertNull(health.telemetry)

        // Extended v1.4.3 additive telemetry block on /api/poolops/v1/health
        val extendedHealthJson = """
            {
              "schema_version": 1,
              "timestamp_ms": 1733100000000,
              "node_id": "ml-staker-01",
              "network": "mainnet",
              "node_version": "mintlayer-core v1.4.5",
              "poolops_version": "v1.4.3",
              "sync": {
                "is_synced": true,
                "sync_progress_pct": 100.0,
                "is_initial_block_download": false,
                "best_block_height": 742850,
                "best_block_id": "",
                "best_block_timestamp_sec": 1733099980,
                "tip_lag_seconds": 0,
                "peer_count": 16
              },
              "staking": {
                "staking_enabled": true,
                "active_pools_operated": 12,
                "wallet_locked": false,
                "last_block_produced_height": 742840,
                "last_block_produced_at_ms": 1733099000000,
                "blocks_produced_24h": 4,
                "blocks_produced_7d": 27,
                "blocks_produced_30d": 116,
                "expected_blocks_7d": 26.5,
                "uptime_seconds": 432000
              },
              "telemetry": {
                "node_daemon_reachable": true,
                "wallet_daemon_reachable": true,
                "wallet_liquid_ml": 8500.5,
                "wallet_pending_rewards_ml": 124.25,
                "network_pulse": {
                  "current_height": 742850,
                  "target_block_time_sec": 120,
                  "observed_avg_block_time_sec": 118.4,
                  "last_block_timestamp": "2026-12-07T18:00:00.000Z",
                  "sample_count": 10
                },
                "fleet_yield": {
                  "active_pool_count": 12,
                  "total_pledge_ml": 480000.0,
                  "total_delegated_ml": 3120000.0,
                  "total_fleet_stake_ml": 3600000.0,
                  "blocks_24h": 4,
                  "blocks_7d": 27,
                  "blocks_30d": 116,
                  "est_daily_yield_ml": 72.5,
                  "est_monthly_yield_ml": 2175.0
                },
                "harvest_queue": {
                  "eligible_pool_count": 4,
                  "next_batch_count": 4,
                  "remaining_after_next_batch": 0,
                  "in_mempool_cooldown_count": 1,
                  "max_per_tick": 5,
                  "last_harvest_at": "2026-12-07T17:45:00.000Z",
                  "total_auto_harvested_ml": 2450.75,
                  "next_autopilot_sync_in_sec": 22
                },
                "rpc_indexer": {
                  "wallet_rpc_last_latency_ms": 14,
                  "wallet_rpc_avg_latency_ms": 19,
                  "wallet_rpc_error_count": 0,
                  "node_rpc_last_latency_ms": 8,
                  "indexer_fresh_pools": 11,
                  "indexer_stale_pools": 1,
                  "indexer_total_pools": 12,
                  "indexer_429_count": 0,
                  "indexer_error_count": 0
                },
                "pc_safety": {
                  "active_tier": "high_capacity",
                  "active_pools": 12,
                  "max_safe_pools": 96,
                  "global_hard_cap": 250,
                  "ram_used_pct": 48.5,
                  "ram_used_gb": 15.5,
                  "ram_total_gb": 32.0,
                  "ram_pressure_gate_pct": 95.0,
                  "ram_pressure_blocked": false,
                  "ssd_free_gb": 210.4,
                  "low_disk_brake_active": false,
                  "low_disk_threshold_gb": 5.0
                },
                "anomalies": [
                  {
                    "id": "stalled_pool_1",
                    "severity": "warning",
                    "title": "Pool #3 approaching saturation",
                    "detail": "Saturation at 92%",
                    "pool_id": "mpool1test"
                  }
                ]
              },
              "status": "HEALTHY"
            }
        """.trimIndent()
        val extHealth = PoolOpsCompanionClient.parseHealthJson(extendedHealthJson, latencyMs = 15L)
        assertEquals(116, extHealth.staking.blocksProduced30d)
        assertEquals(100.0, extHealth.sync.syncProgressPct, 0.01)
        val tel = extHealth.telemetry
        assertNotNull(tel)
        assertTrue(tel!!.nodeDaemonReachable)
        assertTrue(tel.walletDaemonReachable)
        assertEquals(118.4, tel.networkPulse.observedAvgBlockTimeSec!!, 0.01)
        assertEquals(3600000.0, tel.fleetYield.totalFleetStakeMl, 0.1)
        assertEquals(4, tel.harvestQueue.eligiblePoolCount)
        assertEquals(14L, tel.rpcIndexer.walletRpcLastLatencyMs)
        assertEquals(11, tel.rpcIndexer.indexerFreshPools)
        assertEquals("high_capacity", tel.pcSafety.activeTier)
        assertEquals(96, tel.pcSafety.maxSafePools)
        assertEquals(95.0, tel.pcSafety.ramPressureGatePct, 0.01)
        assertEquals(1, tel.anomalies.size)
        assertEquals("Pool #3 approaching saturation", tel.anomalies[0].title)

        val poolsJson = """
            {
              "schema_version": 1,
              "pools": [
                {
                  "pool_id": "mpool1qqqtestpool",
                  "pool_name": "Alpha Staker",
                  "role": "OPERATED",
                  "total_staked_ml": 1250000.5,
                  "margin_percent": 3.5,
                  "cost_per_block_ml": 2.0,
                  "effective_apy_percent": 11.4,
                  "delegator_count": 37,
                  "blocks_produced_24h": 3,
                  "blocks_produced_7d": 12,
                  "blocks_produced_30d": 41,
                  "blocks_signed_total": 88,
                  "health_flags": ["HEALTHY", "LOW_LAG"]
                },
                {
                  "pool_id": "mpool1qqqlegacyserver",
                  "pool_name": "Legacy Server Pool",
                  "role": "OPERATED",
                  "blocks_produced_24h": 1
                }
              ]
            }
        """.trimIndent()
        val pools = PoolOpsCompanionClient.parsePoolsJson(poolsJson)
        assertEquals(2, pools.size)
        assertEquals("Alpha Staker", pools[0].poolName)
        assertEquals(3.5, pools[0].marginPercent, 0.001)
        assertEquals(3, pools[0].blocksProduced24h)
        assertEquals(12, pools[0].blocksProduced7d)
        assertEquals(41, pools[0].blocksProduced30d)
        assertEquals(88, pools[0].blocksSignedTotal)
        assertEquals(listOf("HEALTHY", "LOW_LAG"), pools[0].healthFlags)
        // Backward-compatible defaults when older ML-PoolOps omits additive 30d/total fields
        assertEquals(1, pools[1].blocksProduced24h)
        assertEquals(0, pools[1].blocksProduced30d)
        assertEquals(0, pools[1].blocksSignedTotal)

        // Canonical dedupe keys per POOLOPS_INTEROP.md Section 5
        val decomm = PoolOpsSseEvent(eventId = "e1", eventType = "pool_decommissioned", poolId = "MPool1AbC")
        assertEquals("pool_decomm_mpool1abc", decomm.canonicalDedupeKey())

        val margin = PoolOpsSseEvent(eventId = "e2", eventType = "pool_margin_changed", poolId = "mpool1abc", newValue = 4.25)
        assertEquals("pool_margin_mpool1abc_425", margin.canonicalDedupeKey())

        val cost = PoolOpsSseEvent(eventId = "e3", eventType = "pool_cost_changed", poolId = "mpool1abc", newValue = 12.5)
        assertEquals("pool_cost_mpool1abc_125", cost.canonicalDedupeKey())

        val surge = PoolOpsSseEvent(eventId = "e4", eventType = "delegation_surge", poolId = "mpool1abc", txHash = "TxHash99")
        assertEquals("pool_dlg_mpool1abc_txhash99", surge.canonicalDedupeKey())

        val mempool = PoolOpsSseEvent(eventId = "e5", eventType = "mempool_tx_seen", txHash = "AABBCC")
        assertEquals("mempool_aabbcc", mempool.canonicalDedupeKey())

        // Watchlist JSON round-trip
        val bundle = PoolOpsWatchlistBundle(
            exportedAtMs = 1733100100000L,
            source = "mintlayer-aio",
            entries = listOf(
                PoolOpsWatchlistEntry(
                    identifier = "mpool1qqqtestpool",
                    kind = "STAKING_POOL",
                    nickname = "Alpha Staker",
                    category = "Staking Pool",
                    notes = "Operated pool",
                    alertsEnabled = true,
                    minAlertAmountMl = 25000.0
                )
            )
        )
        val json = PoolOpsCompanionClient.serializeWatchlistJson(bundle)
        val restored = PoolOpsCompanionClient.parseWatchlistJson(json)
        assertEquals(1, restored.entries.size)
        assertEquals("mpool1qqqtestpool", restored.entries[0].identifier)
        assertEquals(25000.0, restored.entries[0].minAlertAmountMl, 0.001)
    }

    @Test
    fun vaultStore_encryptsTokenAndTracksCursorAndDedupe() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val vault = PoolOpsVaultStore(context, keyProvider = TestVaultKeyProviders.inMemoryPoolOpsKeyProvider())
        vault.clearPairing()

        assertFalse(vault.isPaired())
        assertNull(vault.loadConfig())

        val validPin = "cd".repeat(32)
        val config = PoolOpsPairingConfig(
            nodeId = "box-01",
            label = "Home Staker",
            baseUrl = "https://100.70.1.5:9100/",
            certFingerprintSha256 = "sha256:$validPin"
        )
        val saved = vault.savePairing(config, "ro_token_super_secret").getOrThrow()
        assertEquals("https://100.70.1.5:9100", saved.baseUrl)
        assertEquals(validPin, saved.certFingerprintSha256)
        assertTrue(vault.isPaired())
        assertEquals("mintlayer-aio-android/${BuildConfig.VERSION_NAME}", PoolOpsCompanionClient.CLIENT_HEADER_VALUE)
        assertEquals(21, PoolOpsCompanionClient.DEFAULT_EVENT_TYPES.split(',').size)
        assertTrue(PoolOpsCompanionClient.DEFAULT_EVENT_TYPES.contains("vpn_dropped"))
        assertTrue(PoolOpsCompanionClient.DEFAULT_EVENT_TYPES.contains("binary_integrity_alert"))
        assertEquals("ro_token_super_secret", vault.loadDecryptedToken())
        assertNotNull(vault.loadConfig())

        vault.saveLastSseEventId("evt_9901")
        assertEquals("evt_9901", vault.loadLastSseEventId())

        assertTrue(vault.markDedupeKeySeen("pool_decomm_mpool1xyz"))
        assertFalse(vault.markDedupeKeySeen("pool_decomm_mpool1xyz"))

        vault.clearPairing()
        assertFalse(vault.isPaired())
        assertNull(vault.loadDecryptedToken())
        assertNull(vault.loadLastSseEventId())
    }

    @Test
    fun coldDecommissionUriParser_acceptsBothSchemesAndValidatesHex() {
        val sampleNonce = "ef".repeat(32)
        val valid =
            "mintlayeraio://sign-cold-decommission?v=1&pool_id=mpool1qqqtestpool&output_address=mtc1qqqcolddest&unsigned_hex=0102030405060708090a0b0c0d0e0f10&callback_url=https%3A%2F%2Fpoolops.ts.net%2Fapi%2Fpoolops%2Fv1%2Fcold-decommission%2Fbroadcast&nonce=$sampleNonce"
        val parsed = PoolOpsColdDecommissionUriParser.parse(valid).getOrThrow()
        assertEquals("mpool1qqqtestpool", parsed.poolId)
        assertEquals("mtc1qqqcolddest", parsed.outputAddress)
        assertEquals("0102030405060708090a0b0c0d0e0f10", parsed.unsignedHex)
        assertEquals("https://poolops.ts.net/api/poolops/v1/cold-decommission/broadcast", parsed.callbackUrl)
        assertEquals(sampleNonce, parsed.broadcastNonce)

        val legacy =
            "mlsurveillance://sign-cold-decommission?v=1&pool_id=mpool1legacy&unsigned_hex=aabbccddeeff001122334455"
        assertTrue(PoolOpsColdDecommissionUriParser.parse(legacy).isSuccess)

        // Reject cleartext http:// callback_url, invalid scheme / non-hex / short hex
        assertTrue(
            PoolOpsColdDecommissionUriParser.parse(
                "mintlayeraio://sign-cold-decommission?v=1&pool_id=mpool1qqqtestpool&unsigned_hex=0102030405060708090a0b0c&callback_url=http%3A%2F%2F192.168.1.50%3A3001%2Fapi%2Fpoolops%2Fv1%2Fcold-decommission%2Fbroadcast"
            ).isFailure
        )
        assertTrue(PoolOpsColdDecommissionUriParser.parse("https://evil.com/sign?pool_id=mpool1&unsigned_hex=aabbccddeeff001122334455").isFailure)
        assertTrue(PoolOpsColdDecommissionUriParser.parse("mintlayeraio://sign-cold-decommission?v=1&pool_id=mpool1&unsigned_hex=not_hex!!").isFailure)
        assertTrue(PoolOpsColdDecommissionUriParser.parse("mintlayeraio://sign-cold-decommission?v=1&pool_id=mpool1&unsigned_hex=abcd").isFailure)
    }

    @Test
    fun lanDiscoveryParser_extractsValidPrivateNodeAndRejectsMalformed() {
        val raw = """{"proto":"ML_POOLOPS_V1","node_id":"desktop-01","label":"Home Staker PC","port":3001,"base_url":"http://192.168.1.50:3001","tailscale_url":"https://evil.example.com:3001","pair_code_active":true}"""
        val node = PoolOpsLanDiscovery.parseDiscoveryReply(raw, "192.168.1.50")
        assertNotNull(node)
        assertEquals("desktop-01", node!!.nodeId)
        assertEquals("Home Staker PC", node.label)
        assertEquals("https://192.168.1.50:3001", node.baseUrl)
        assertEquals("", node.tailscaleUrl)
        assertFalse(node.pairCodeActive)

        assertNull(PoolOpsLanDiscovery.parseDiscoveryReply("""{"proto":"OTHER","node_id":"x"}""", "192.168.1.50"))
    }

    @Test
    fun rewardStrategyAndPerPoolAutoFillFlow_parseAndFallbackCleanly() {
        val healthWithAutoFillJson = """
            {
              "schema_version": 1,
              "timestamp_ms": 1796200000000,
              "node_id": "ml-staker-01",
              "network": "mainnet",
              "status": "HEALTHY",
              "sync": { "is_synced": true, "best_block_height": 792180, "peer_count": 24 },
              "staking": { "staking_enabled": true, "active_pools_operated": 11 },
              "telemetry": {
                "node_daemon_reachable": true,
                "wallet_daemon_reachable": true,
                "reward_strategy": {
                  "mode": "auto_fill_pools",
                  "launch_behavior": "manual_hold",
                  "auto_fill_phase": "filling_pool",
                  "auto_fill_pool_selection": "lowest_saturation",
                  "auto_fill_target_saturation_pct": 100.0,
                  "auto_fill_target_cap_ml": 599990.0,
                  "auto_fill_min_batch_ml": 500.0,
                  "harvest_threshold_ml": 100.0,
                  "auto_fill_active_pool_id": "mpool1qtarget05",
                  "auto_fill_active_pool_label": "Pool #05",
                  "auto_fill_active_pool_saturation_pct": 88.4,
                  "auto_fill_remaining_to_target_ml": 69600.0,
                  "auto_fill_total_fleet_remaining_ml": 69600.0,
                  "auto_fill_total_staked_ml": 12400.0,
                  "auto_fill_last_staked_at": "2026-12-11T17:20:00.000Z",
                  "next_pool_number": 12,
                  "next_pool_reserve_ml": 4200.0,
                  "next_pool_required_ml": 40025.0,
                  "next_pool_progress_pct": 10.5,
                  "ready_to_launch_pool": false,
                  "staging_spendable_ml": 850.25,
                  "flow_harvested_out_ml": 15200.0,
                  "flow_harvested_out_count": 14,
                  "flow_last_harvest_out_at": "2026-12-11T17:55:00.000Z",
                  "flow_maturing_harvest_ml": 1950.0,
                  "flow_maturing_harvest_count": 2,
                  "flow_next_maturing_blocks": 3120,
                  "flow_auto_filled_in_ml": 12400.0,
                  "flow_auto_filled_in_count": 9,
                  "flow_recent_transfers": [
                    {
                      "id": "tx-in-1",
                      "direction": "auto_fill_in",
                      "timestamp": "2026-12-11T17:20:00.000Z",
                      "pool_label": "Pool #05",
                      "amount_ml": 1500.0,
                      "tx_hash": "aaa111"
                    },
                    {
                      "id": "tx-out-1",
                      "direction": "harvest_out",
                      "timestamp": "2026-12-11T16:10:00.000Z",
                      "pool_label": "Pool #02",
                      "amount_ml": 620.5,
                      "tx_hash": "bbb222"
                    }
                  ]
                }
              }
            }
        """.trimIndent()

        val parsed = PoolOpsCompanionClient.parseHealthJson(healthWithAutoFillJson, latencyMs = 11L)
        val rs = parsed.telemetry?.rewardStrategy
        assertNotNull("Expected reward_strategy telemetry to be parsed", rs)
        assertEquals("auto_fill_pools", rs!!.mode)
        assertEquals("filling_pool", rs.autoFillPhase)
        assertEquals("lowest_saturation", rs.autoFillPoolSelection)
        assertEquals("Pool #05", rs.autoFillActivePoolLabel)
        assertEquals(88.4, rs.autoFillActivePoolSaturationPct!!, 0.01)
        assertEquals(69600.0, rs.autoFillRemainingToTargetMl, 0.01)
        assertEquals(12400.0, rs.autoFillTotalStakedMl, 0.01)
        assertEquals(850.25, rs.stagingSpendableMl, 0.01)
        assertEquals(15200.0, rs.flowHarvestedOutMl, 0.01)
        assertEquals(14, rs.flowHarvestedOutCount)
        assertEquals(1950.0, rs.flowMaturingHarvestMl, 0.01)
        assertEquals(2, rs.flowMaturingHarvestCount)
        assertEquals(3120L, rs.flowNextMaturingBlocks)
        assertEquals(12400.0, rs.flowAutoFilledInMl, 0.01)
        assertEquals(9, rs.flowAutoFilledInCount)
        assertEquals(2, rs.flowRecentTransfers.size)
        assertEquals("auto_fill_in", rs.flowRecentTransfers[0].direction)
        assertEquals("Pool #05", rs.flowRecentTransfers[0].poolLabel)
        assertEquals(1500.0, rs.flowRecentTransfers[0].amountMl, 0.01)
        assertEquals("harvest_out", rs.flowRecentTransfers[1].direction)
        assertEquals(620.5, rs.flowRecentTransfers[1].amountMl, 0.01)

        // Legacy payload without reward_strategy returns null cleanly
        val legacyHealthJson = """
            {
              "schema_version": 1,
              "timestamp_ms": 1796200000000,
              "node_id": "legacy",
              "status": "HEALTHY",
              "telemetry": { "node_daemon_reachable": true }
            }
        """.trimIndent()
        assertNull(PoolOpsCompanionClient.parseHealthJson(legacyHealthJson, latencyMs = 5L).telemetry?.rewardStrategy)

        // Per-pool additive flow fields + legacy fallback
        val poolsPayloadJson = """
            {
              "schema_version": 1,
              "pools": [
                {
                  "pool_id": "mpool1qtarget05",
                  "pool_name": "Pool #05",
                  "role": "OPERATED",
                  "is_auto_fill_target": true,
                  "harvested_out_ml": 0.0,
                  "maturing_out_ml": 0.0,
                  "auto_filled_in_ml": 12400.0,
                  "last_auto_fill_in_at": "2026-12-11T17:20:00.000Z",
                  "net_auto_fill_flow_ml": 12400.0
                },
                {
                  "pool_id": "mpool1qsource02",
                  "pool_name": "Pool #02",
                  "role": "OPERATED",
                  "is_auto_fill_target": false,
                  "harvested_out_ml": 4800.5,
                  "last_harvest_out_at": "2026-12-11T16:10:00.000Z",
                  "maturing_out_ml": 950.0,
                  "auto_filled_in_ml": 0.0,
                  "net_auto_fill_flow_ml": -4800.5
                },
                {
                  "pool_id": "mpool1qlegacy",
                  "pool_name": "Legacy Pool",
                  "role": "OPERATED"
                }
              ]
            }
        """.trimIndent()
        val pools = PoolOpsCompanionClient.parsePoolsPayloadJson(poolsPayloadJson).pools
        assertEquals(3, pools.size)
        assertTrue(pools[0].isAutoFillTarget)
        assertEquals(12400.0, pools[0].autoFilledInMl, 0.01)
        assertEquals("2026-12-11T17:20:00.000Z", pools[0].lastAutoFillInAt)
        assertEquals(12400.0, pools[0].netAutoFillFlowMl, 0.01)

        assertFalse(pools[1].isAutoFillTarget)
        assertEquals(4800.5, pools[1].harvestedOutMl, 0.01)
        assertEquals(950.0, pools[1].maturingOutMl, 0.01)
        assertEquals(-4800.5, pools[1].netAutoFillFlowMl, 0.01)

        assertFalse(pools[2].isAutoFillTarget)
        assertEquals(0.0, pools[2].harvestedOutMl, 0.001)
        assertEquals(0.0, pools[2].autoFilledInMl, 0.001)
    }
}

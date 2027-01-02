# Mintlayer AIO ↔ ML-PoolOps Interoperability Contract (`v1`)

> **Purpose**: Define the versioned interoperability contract between **`ML-PoolOps`** (v1.7.14+ Windows desktop node & staking-pool operations console) and **`Mintlayer AIO`** (`com.aistudio.mlsurveillance.qwnxkr`, v2.2.12+ Android mobile app) so operators can monitor their Mintlayer Core nodes, staking pools, delegations, Core 1.5.x (v1.5.3 recommended) upgrade readiness, and cold-decommission workflows while away from home — while keeping Mintlayer AIO 100% self-sufficient for standalone users who do not run `ML-PoolOps`.

---

## 1. Architecture & Security Principles

| Principle | Detail |
| :--- | :--- |
| **Standalone-First** | Mintlayer AIO provides full Mintlayer Mainnet wallet custody, DEX/HTLC swaps, staking pool browsing, delegator inspection, and public `/api/v2/pool` watchdog alerts **without** requiring `ML-PoolOps`. |
| **Optional Companion Pairing** | Pairing with `ML-PoolOps` adds private operator-grade telemetry unavailable from public explorers: local `node-daemon` / `wallet-rpc-daemon` sync & version health, Core `>=1.5.0 <=1.5.3` audited-ceiling compatibility & daemon skew status (from ML-PoolOps's Release Monitor & 1-Click Core Updater), fleet yield, harvest queue, PC Safety resource headroom, and live SSE operational alerts. |
| **Read-Only Telemetry Scope** | All mobile pairing tokens are minted with `scope: "read:telemetry"` (stored SHA-256-hashed per device on `ML-PoolOps`, DPAPI-sealed locally). No private keys, seed phrases, wallet unlock commands, or signing RPCs are ever exposed over the companion API. Mutating `POST /api/poolops/v1/watchlist/import` is permanently locked to HTTP `403`. |
| **Strict HTTPS-Only Transport** | All non-loopback companion connections **must** use **HTTPS** (never cleartext `http://` on LAN, CGNAT, or public FQDNs). The dedicated companion listener on TCP port `3001` (with fallback port range `3001-3029`, excluding Core ports `3030/3031/3034`) enforces **TLS 1.3** with a locally generated ECDSA P-256 X.509 v3 certificate (Android 10+/API 29+ supports native TLS 1.3). Operators using `tailscale serve` (`https://<host>.ts.net` on `443`) or an opt-in **Custom HTTPS Tunnel / Reverse Proxy** (`ML-PoolOps v1.6.2+`, e.g. Cloudflare Tunnel, Caddy, Nginx) connect over CA-signed public HTTPS verified via Android system trust roots. Browser cross-origin requests (`Origin` / `Sec-Fetch-Site`) are rejected with HTTP `403`. |
| **Contract Versioning** | All companion routes live under `/api/poolops/v1` and return JSON payloads containing `"schema_version": 1`. |

---

## 2. Pairing, Discovery & Authentication

### 2.1 QR Code / Deep-Link Pairing URI
`ML-PoolOps` generates a short-lived (3-minute), single-use **bootstrap** pairing QR code / URI (`mlpo_pair_...`) — live `mlpo_live_...` Bearer tokens are **never** embedded in QR codes:

```text
mintlayeraio://pair-poolops?v=1&base_url=https%3A%2F%2F192.168.1.50%3A3001&token=mlpo_pair_...&node_id=home-staker-01&label=Home+Staker&fp=sha256:9f86d081...
```
*(Legacy alias `mlsurveillance://pair-poolops?...` is also accepted by Mintlayer AIO and emitted as `legacyPairingUri`. Both intent filters are intentionally **not** `CATEGORY_BROWSABLE` in `AndroidManifest.xml`.)*

| Query Param | Required | Description |
| :--- | :---: | :--- |
| `v` | Yes | Protocol version (`1`). |
| `base_url` | Yes | URL-encoded HTTPS origin of the `ML-PoolOps` companion listener (no trailing slash, no embedded userinfo). |
| `token` | Yes | Short-lived single-use bootstrap token (`mlpo_pair_...`) exchanged at `POST /api/poolops/v1/pair/exchange` for a per-device `mlpo_live_...` Bearer token. |
| `node_id` | Yes | Operator instance identifier (e.g., `home-staker-01`). |
| `fp` | Required for self-signed | Leaf X.509 **DER certificate SHA-256** pin (`sha256:<64-hex>`). Omitted **only** for CA-signed `https://<host>.ts.net` (`tailscale serve`) or operator-configured **Custom HTTPS Tunnel** public FQDN origins (`ML-PoolOps v1.6.2+`), where Mintlayer AIO verifies the server certificate via Android system trust roots; **included** for RFC1918/CGNAT LAN listeners and direct self-signed `:3001` endpoints. |
| `label` | Optional | Display name shown in Mintlayer AIO (e.g., `"Home Mintlayer Staker"`). |

### 2.2 Bootstrap & 6-Digit Code Exchange (`POST /api/poolops/v1/pair/exchange`)
Mintlayer AIO exchanges either the QR bootstrap token (`{"bootstrap_token": "mlpo_pair_...", "token": "mlpo_pair_...", "device_label": "..."}`) or a 6-digit pairing code (`{"code": "123456", "device_label": "..."}`) to receive a per-device scoped Bearer token:

```json
{
  "schema_version": 1,
  "ok": true,
  "node_id": "home-staker-01",
  "label": "Home Mintlayer Staker",
  "token": "mlpo_live_...",
  "scope": "read:telemetry",
  "base_url": "https://192.168.1.50:3001",
  "cert_fingerprint_sha256": "sha256:9f86d081...",
  "fp": "sha256:9f86d081..."
}
```
- The Android client verifies leaf certificate validity (`checkValidity()`) and constant-time SHA-256 DER pin match (`MessageDigest.isEqual`) in both `X509TrustManager` and `HostnameVerifier`.

### 2.3 UDP Wi-Fi LAN Auto-Discovery (`UDP 41235`)
- **Probe (Android → LAN broadcast `UDP 41235`):** `ML_POOLOPS_DISCOVER_V1`
- **Reply (`ML-PoolOps` → sender):**
  ```json
  {
    "proto": "ML_POOLOPS_V1",
    "node_id": "home-staker-01",
    "label": "Home Mintlayer Staker",
    "port": 3001,
    "base_url": "https://192.168.1.50:3001"
  }
  ```
- Sensitive/spoofable fields (`tailscale_url`, `pair_code_active`) are stripped from UDP replies. Mintlayer AIO binds strictly to `https://<packetSenderIp>:<port>` and requires the leaf certificate `fp` pin before connecting.
- The `ML-PoolOps` Windows installer (`build/installer.nsh`) registers scoped inbound Windows Defender Firewall rules on `private,domain` profiles for `TCP 3031` (`node-daemon.exe`), `TCP 3001-3029` (`ML-PoolOps.exe` companion HTTPS fallback port range, excluding Core ports `3030/3031/3034`), and `UDP 41235` (`ML-PoolOps.exe` LAN discovery).

### 2.3.1 Opt-In Custom HTTPS Tunnel / Reverse Proxy (`ML-PoolOps v1.6.2+`)
- Operators who want remote companion access while keeping any commercial mobile VPN enabled on Android may configure a single CA-signed `https://<public-fqdn>` origin in `ML-PoolOps` (`POST /api/companion/tunnel-url`, disabled by default).
- **CA-Root Verification:** `ML-PoolOps` omits the self-signed `fp` parameter in Custom HTTPS Tunnel pairing QR codes/URIs; Mintlayer AIO (`PoolOpsTransportGuard`) validates the HTTPS FQDN and verifies the proxy's TLS certificate chain against Android's system CA trust store (TLS 1.2/1.3 only, `ConnectionSpec.MODERN_TLS`).
- **Reverse-Proxy Requirements:** Forward the tunnel to dedicated Companion HTTPS `https://127.0.0.1:3001` (strongly recommended) and preserve the original public `Host` header (`Host $http_host`). `ML-PoolOps` accepts the configured tunnel `Host` header **only** on `/api/poolops/v1/*` routes and rejects reverse-proxy forwarding headers (`CF-Ray`, `X-Forwarded-*`, `Forwarded`) with HTTP `403` on all desktop HUD routes.
- **Shared-Loopback Pairing DoS Mitigation (Edge Auth Recommended):** Because tunneled traffic enters `ML-PoolOps` via `127.0.0.1`, 5 unauthenticated internet probes to `POST /api/poolops/v1/pair/exchange` can invalidate active pairing codes and trigger the per-IP pairing cooldown on `127.0.0.1` (already-paired Bearer telemetry/broadcast routes remain isolated and unaffected because `verifyBearerAuth` executes before rate limiting). Place an edge access gate (such as **Cloudflare Access** or **mTLS**) in front of public-facing tunnels.
- **LAN-vs-Tunnel Callback Origin Pinning:** When `customTunnelUrl` is active on `ML-PoolOps`, Cold Decommission deep links emit the tunnel origin as `callback_url`. If Mintlayer AIO is still paired over a LAN IP (`https://192.168.x.y:3001`), AIO's origin-pinned callback guard fails closed on the origin mismatch — either re-pair Mintlayer AIO over the Custom HTTPS Tunnel QR code, or broadcast the signed decommission transaction directly via Mintlayer Mainnet API v2 (`POST /api/v2/transaction`).

### 2.4 Auth Headers
Every authenticated request from Mintlayer AIO sends:
```http
Authorization: Bearer <mlpo_live_token>
X-PoolOps-Client: mintlayer-aio-android/<BuildConfig.VERSION_NAME>
Accept: application/json
```
*(No `Origin` header is sent.)*
- `ML-PoolOps` returns `401 Unauthorized` if revoked/expired and `429 Too Many Requests` with `Retry-After` if rate-limited.
- Token revocation happens locally in `ML-PoolOps` and immediately closes active SSE streams (`rotateToken()` / `revokeDevice()`).

---

## 3. Shared REST & SSE Endpoints (`/api/poolops/v1`)

### 3.1 `GET /api/poolops/v1/health` — Node, Fleet & Core 1.5 Compatibility Health
Polled every 15–30s (and surfaced in the mobile API Heartbeat Dashboard, Pool Operator Hub, Home-Screen Widget, and Background Alert Worker).

```json
{
  "schema_version": 1,
  "timestamp_ms": 1796200000000,
  "node_id": "home-staker-01",
  "network": "mainnet",
  "node_version": "mintlayer-core v1.5.3 (RBB Lab Official)",
  "poolops_version": "v1.7.2",
  "sync": {
    "is_synced": true,
    "sync_progress_pct": 100.0,
    "is_initial_block_download": false,
    "best_block_height": 792180,
    "best_block_id": "",
    "best_block_timestamp_sec": 1796199985,
    "tip_lag_seconds": 15,
    "peer_count": 28
  },
  "staking": {
    "staking_enabled": true,
    "active_pools_operated": 2,
    "wallet_locked": false,
    "last_block_produced_height": 791902,
    "last_block_produced_at_ms": 1796166400000,
    "blocks_produced_24h": 3,
    "blocks_produced_7d": 19,
    "blocks_produced_30d": 76,
    "expected_blocks_7d": 18.4,
    "uptime_seconds": 1294820
  },
  "telemetry": {
    "node_daemon_reachable": true,
    "wallet_daemon_reachable": true,
    "wallet_liquid_ml": 1425.5,
    "wallet_pending_rewards_ml": 88.25,
    "network_pulse": {
      "current_height": 792180,
      "target_block_time_sec": 120,
      "observed_avg_block_time_sec": 119.4,
      "last_block_timestamp": "2026-12-11T18:10:00.000Z",
      "sample_count": 30
    },
    "fleet_yield": {
      "active_pool_count": 2,
      "total_pledge_ml": 80000.0,
      "total_delegated_ml": 1300000.0,
      "total_fleet_stake_ml": 1380000.0,
      "blocks_24h": 3,
      "blocks_7d": 19,
      "blocks_30d": 76,
      "est_daily_yield_ml": 285.4,
      "est_monthly_yield_ml": 8562.0
    },
    "harvest_queue": {
      "eligible_pool_count": 1,
      "next_batch_count": 1,
      "remaining_after_next_batch": 0,
      "in_mempool_cooldown_count": 0,
      "max_per_tick": 4,
      "last_harvest_at": "2026-12-10T08:30:00.000Z",
      "total_auto_harvested_ml": 4120.5,
      "next_autopilot_sync_in_sec": 45
    },
    "reward_strategy": {
      "mode": "auto_fill_pools",
      "launch_behavior": "manual_hold",
      "auto_fill_phase": "filling_pool",
      "auto_fill_pool_selection": "lowest_saturation",
      "auto_fill_target_saturation_pct": 100.0,
      "auto_fill_target_cap_ml": 599990.0,
      "auto_fill_active_pool_id": "mpool1q...",
      "auto_fill_active_pool_label": "Pool #05",
      "auto_fill_active_pool_saturation_pct": 88.4,
      "auto_fill_remaining_to_target_ml": 69600.0,
      "auto_fill_total_fleet_remaining_ml": 69600.0,
      "auto_fill_min_batch_ml": 500.0,
      "harvest_threshold_ml": 100.0,
      "auto_fill_total_staked_ml": 12400.0,
      "auto_fill_last_staked_at": "2026-12-11T17:20:00.000Z",
      "auto_fill_status_summary": "Filling Pool #05 (88.4% -> 100%)",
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
          "id": "af-1",
          "direction": "auto_fill_in",
          "timestamp": "2026-12-11T17:20:00.000Z",
          "pool_label": "Pool #05",
          "amount_ml": 1500.0,
          "tx_hash": "a9f1..."
        }
      ]
    },
    "rpc_indexer": {
      "wallet_rpc_last_latency_ms": 12,
      "wallet_rpc_avg_latency_ms": 15,
      "wallet_rpc_error_count": 0,
      "node_rpc_last_latency_ms": 9,
      "indexer_fresh_pools": 2,
      "indexer_stale_pools": 0,
      "indexer_total_pools": 2,
      "indexer_429_count": 0,
      "indexer_error_count": 0
    },
    "pc_safety": {
      "active_tier": "conservative",
      "active_pools": 2,
      "max_safe_pools": 16,
      "global_hard_cap": 32,
      "ram_used_pct": 42.5,
      "ram_used_gb": 13.6,
      "ram_total_gb": 32.0,
      "ram_pressure_gate_pct": 85,
      "ram_pressure_blocked": false,
      "ssd_free_gb": 240.5,
      "low_disk_brake_active": false,
      "low_disk_threshold_gb": 15
    },
    "anomalies": [],
    "core_upgrade": {
      "installed_version": "v1.5.3",
      "node_daemon_version": "1.5.3",
      "wallet_daemon_version": "1.5.3",
      "target_version": "v1.5.3",
      "recommended_version": "v1.5.3",
      "activation_block_height": 806500,
      "blocks_remaining": 14320,
      "upgrade_required": false,
      "is_core_v150_compatible": true,
      "supported_core_range": "v1.5.0-v1.5.3 (>=1.5.0 <=1.5.3)",
      "compatibility_status": "compatible",
      "requires_poolops_update": false,
      "daemon_version_skew": false,
      "daemon_version_skew_critical": false,
      "status": "CORE v1.5.3 READY",
      "headline": "Mintlayer Core v1.5.3 ready for Block #806,500 consensus activation.",
      "detail": "Running recommended stable Mintlayer Core v1.5.3.",
      "warning": ""
    }
  },
  "status": "HEALTHY"
}
```
- `status` enum: `"HEALTHY" | "SYNCING" | "DEGRADED" | "STAKING_PAUSED" | "OFFLINE"`.
- `telemetry.core_upgrade.compatibility_status` enum: `"compatible" | "upgrade_required_below_min" | "unsupported_newer_core" | "prerelease_blocked"`.

---

### 3.2 `GET /api/poolops/v1/pools` — Operated & Watched Pool Snapshots
Returns live snapshots of pools operated or tracked in `ML-PoolOps`. Effective APY is dynamically computed from the live era block subsidy (`blockReward.ts`), pool `cost_per_block_ml`, `margin_percent`, oversaturation dilution, and live network staked supply.

```json
{
  "schema_version": 1,
  "timestamp_ms": 1796200000000,
  "pools": [
    {
      "pool_id": "mpool1q...",
      "pool_name": "Home Staker Pool #1",
      "role": "OPERATED",
      "operator_address": "mtc1q...",
      "decommission_destination": "mtc1q...",
      "vrf_public_key": "mvrfpk1q...",
      "is_decommissioned": false,
      "status_label": "STAKING_ACTIVE",
      "total_staked_ml": 1420000.0,
      "operator_pledge_ml": 120000.0,
      "delegated_balance_ml": 1300000.0,
      "margin_percent": 2.5,
      "cost_per_block_ml": 5.0,
      "effective_apy_percent": 14.82,
      "saturation_percent": 41.8,
      "delegator_count": 37,
      "blocks_produced_24h": 2,
      "blocks_produced_7d": 12,
      "rewards_earned_24h_ml": 220.5,
      "last_parameter_change_height": 788400,
      "unbonding_start_height": null,
      "unbonding_blocks_remaining": 0,
      "unbonding_total_blocks": 7200,
      "unbonding_unlock_height": null,
      "unbonding_eta_seconds": 0,
      "health_flags": [],
      "is_auto_fill_target": true,
      "harvested_out_ml": 0.0,
      "last_harvest_out_at": "",
      "maturing_out_ml": 0.0,
      "auto_filled_in_ml": 12400.0,
      "last_auto_fill_in_at": "2026-12-11T17:20:00.000Z",
      "net_auto_fill_flow_ml": 12400.0
    }
  ],
  "observed_avg_block_time_sec": 120,
  "unbonding_delegations": [
    {
      "id": "unbond-1796200000000-a1b2c3",
      "kind": "delegation_unstake",
      "status": "UNBONDING_LOCK",
      "pool_id": "mpool1q...",
      "pool_label": "Home Staker Pool #1",
      "delegation_id": "mdelg1q...",
      "amount_ml": 5000.0,
      "destination_address": "mtc1q...",
      "tx_hash": "a9f1...",
      "start_height": 792180,
      "total_blocks": 7200,
      "blocks_remaining": 4800,
      "unlock_height": 799380,
      "eta_seconds": 576000,
      "started_at": "2026-12-11T18:10:00.000Z",
      "matured_at": "",
      "pending_mempool": false
    }
  ]
}
```
- `role`: `"OPERATED" | "WATCHED"`.
- `health_flags`: optional array of machine-readable warnings, e.g. `["STAKING_DISABLED", "UNBONDING", "NEAR_SATURATION", "OVERSATURATED", "ZERO_YIELD", "HIGH_COST", "LOW_PEERS", "TIP_LAGGING", "DECOMMISSIONED", "MARGIN_CHANGED"]` (`NEAR_SATURATION` for active pools at `85%–99.99%`, mutually exclusive with `OVERSATURATED` at `>= 100%`; omitted on decommissioned pools).

---

### 3.3 `GET /api/poolops/v1/events/stream` — Real-Time SSE Operational & Watchdog Stream
Long-lived Server-Sent Events stream (`Content-Type: text/event-stream`) with `Last-Event-ID` resume support, mirroring Mintlayer API v2 SSE (`/api/v2/stream`).

Query params:
- `?types=pool_decommissioned,pool_margin_changed,pool_cost_changed,delegation_surge,block_produced,node_lag,staking_stopped,mempool_tx_seen,vpn_dropped,clock_drift,low_disk_brake,wallet_locked_after_reboot,power_on_battery,windows_reboot_pending,exposed_rpc_socket,thermal_throttling,unexpected_wallet_spend,ransomware_canary_tripped,ssd_smart_warning,binary_integrity_alert,backup_exposure_warning`
- `?since_id=<event_id>` (optional fallback if client doesn't send `Last-Event-ID`)

Example SSE frame:
```text
id: evt_792180_0042
event: delegation_surge
data: {"schema_version":1,"event_id":"evt_792180_0042","event_type":"delegation_surge","severity":"HIGH","timestamp_ms":1796200012000,"pool_id":"mpool1q...","wallet_address":"mtc1q...","delegation_id":"mdelg1q...","tx_hash":"a9f1...","direction":"UNBONDING","amount_ml":40000.0,"previous_value":250000.0,"new_value":210000.0,"title":"Large Pool Unbonding (-40,000 ML)","message":"Delegation balance on mpool1q... dropped by 40,000 ML."}

```

#### Supported `event_type` values & mapping to Mintlayer AIO
| `event_type` | `severity` | Mintlayer AIO Mapping |
| :--- | :--- | :--- |
| `pool_decommissioned` | `CRITICAL` | `SurveillanceAlert` (`AlertTransactionType.STAKING_OR_DELEGATION`, `isWithdrawal = true`) |
| `pool_margin_changed` | `HIGH` / `INFO` | `SurveillanceAlert` (`AlertTransactionType.STAKING_OR_DELEGATION`, threshold `>= 0.25%`) |
| `pool_cost_changed` | `MEDIUM` / `INFO` | `SurveillanceAlert` (`AlertTransactionType.STAKING_OR_DELEGATION`, threshold `>= 1.0 ML`) |
| `delegation_surge` | `HIGH` | `SurveillanceAlert` (`AlertTransactionType.STAKING_OR_DELEGATION`, `direction = INFLOW \| UNBONDING`, threshold `>= 25,000 ML`) |
| `block_produced` | `INFO` | Operator telemetry banner / optional notification (`amountMl = reward_ml`) |
| `staking_stopped` | `CRITICAL` | High-priority Android notification + Companion Node Banner (`status = STAKING_PAUSED`) |
| `node_lag` | `HIGH` | Companion Node Banner (`status = DEGRADED` / `SYNCING`) + live refresh |
| `mempool_tx_seen` | `INFO` | Merged into pending mempool tracking (deduped by `tx_hash`) |
| `vpn_dropped`, `clock_drift`, `low_disk_brake`, `wallet_locked_after_reboot`, `power_on_battery`, `windows_reboot_pending`, `exposed_rpc_socket`, `thermal_throttling`, `unexpected_wallet_spend`, `ransomware_canary_tripped`, `ssd_smart_warning`, `binary_integrity_alert`, `backup_exposure_warning` | `CRITICAL` / `HIGH` / `MEDIUM` | PC / VPN / Host-Security operational alerts pushed to Android notification & companion recent-events feed |

---

### 3.4 `GET /api/poolops/v1/watchlist` (Read-Only Sync) & `POST /api/poolops/v1/watchlist/import` (`403` Lock)
- **`GET /api/poolops/v1/watchlist`**: One-way read-only export of watched addresses, operated pools, and delegations from `ML-PoolOps` into Mintlayer AIO Room `tracked_wallets`.
- **`POST /api/poolops/v1/watchlist/import`**: Permanently returns **HTTP `403 Forbidden`** (`{ "schema_version": 1, "ok": false, "error": "Companion Bearer token scope is strictly read:telemetry (read-only). Mutating watchlist imports are disabled." }`) to enforce least-privilege read-only companion tokens.

```json
{
  "schema_version": 1,
  "exported_at_ms": 1796200000000,
  "source": "ml-poolops",
  "network": "mainnet",
  "entries": [
    {
      "identifier": "mpool1q...",
      "kind": "STAKING_POOL",
      "nickname": "Home Staker Pool #1",
      "category": "Staking Pool",
      "notes": "Primary operated pool (40k pledge)",
      "alerts_enabled": true,
      "min_alert_amount_ml": 25000.0
    }
  ],
  "watchdog_thresholds": {
    "margin_delta_percent": 0.25,
    "cost_per_block_delta_ml": 1.0,
    "delegation_surge_ml": 25000.0,
    "saturation_warn_percent": 85.0,
    "tip_lag_warn_seconds": 180
  }
}
```

---

### 3.5 Cold-Decommission Signing Deep Link & `POST /api/poolops/v1/cold-decommission/broadcast`
When `ML-PoolOps` generates an unsigned cold-decommission transaction via `POST /api/mainnet/cold-decommission-request`, it emits a one-time `nonce` and a deep-link URI for **Mintlayer AIO**:

```text
mintlayeraio://sign-cold-decommission?v=1&pool_id=mpool1q...&output_address=mtc1q...&unsigned_hex=<hex>&callback_url=https%3A%2F%2F192.168.1.50%3A3001%2Fapi%2Fpoolops%2Fv1%2Fcold-decommission%2Fbroadcast&nonce=<one-time-nonce>
```
*(Legacy alias `mlsurveillance://sign-cold-decommission?...` is also registered in `AndroidManifest.xml` without `CATEGORY_BROWSABLE`.)*

- Mintlayer AIO opens the **Cold Decommission Sign & Broadcast** dialog, decodes `unsigned_hex` on-device via `mintlayer-wallet-bindings`, verifies single pool input, single `LockThenTransfer` Coin output anchored to the isolated **Cold Decommission Vault** HD addresses, `7,200`-block unbonding lock, and bounded fee, authenticates with hardware-backed `BiometricPrompt`, signs on-device, and POSTs to `POST /api/poolops/v1/cold-decommission/broadcast`:
  - **Headers:** `Authorization: Bearer <mlpo_live_token>`, `X-PoolOps-Client: mintlayer-aio-android/<BuildConfig.VERSION_NAME>`, `X-PoolOps-Decommission-Nonce: <nonce>`, `Content-Type: application/json; charset=utf-8`
  - **Request Body:** `{ "signed_tx_hex": "<hex>", "signedTxHex": "<hex>", "pool_id": "mpool1q...", "expectedPoolId": "mpool1q...", "broadcast_nonce": "<nonce>" }`
  - **Response (`200 OK`):** `{ "schema_version": 1, "ok": true, "txId": "<tx_hash>", "result": <rpc_result> }`
  - **Direct Fallback:** If `ML-PoolOps` is offline or unpaired, the operator can broadcast the signed transaction directly to Mintlayer Mainnet API v2 (`POST /api/v2/transaction`).
- **Streamlined Pool Payouts**: Harvested self-delegation rewards sweep directly from `ML-PoolOps` (`wallet-rpc-daemon` owns the self-delegation slot) to the operator's **Mintlayer AIO `Main Wallet`** (`mainWalletDepositAddress`) with zero intermediate wallet or extra sweep fee, while **Cold Decommission Vault** remains strictly isolated in its own Android Keystore slot.

---

## 4. Model Field Mapping (`ML-PoolOps` ↔ `Mintlayer AIO`)

| `ML-PoolOps` JSON Field | Mintlayer AIO Kotlin Type & Field | File |
| :--- | :--- | :--- |
| `telemetry.core_upgrade.*` (`installed_version`, `node_daemon_version`, `wallet_daemon_version`, `target_version`, `recommended_version`, `activation_block_height`, `is_core_v150_compatible`, `supported_core_range`, `compatibility_status`, `requires_poolops_update`, `daemon_version_skew*`, `status`, `headline`, `detail`, `warning`) | `PoolOpsCoreUpgradeReadiness` | `app/src/main/java/com/example/poolops/PoolOpsModels.kt` |
| `telemetry.reward_strategy.*` (`mode`, `auto_fill_phase`, `auto_fill_pool_selection`, `auto_fill_target_saturation_pct`, `auto_fill_active_pool_*`, `auto_fill_total_staked_ml`, `staging_spendable_ml`, `flow_harvested_out_*`, `flow_maturing_harvest_*`, `flow_auto_filled_in_*`, `flow_recent_transfers[]`) | `PoolOpsRewardStrategyTelemetry` / `PoolOpsRedistributionTransfer` | `app/src/main/java/com/example/poolops/PoolOpsModels.kt`, `app/src/main/java/com/example/ui/components/PoolOpsMonitorSection.kt`, `app/src/main/java/com/example/widget/MintlayerWidgetCardBuilder.kt` |
| `pool_id`, `pool_name`, `operator_address`, `decommission_destination`, `vrf_public_key`, `total_staked_ml`, `operator_pledge_ml`, `delegated_balance_ml`, `margin_percent`, `cost_per_block_ml`, `effective_apy_percent`, `saturation_percent`, `delegator_count`, `is_decommissioned`, `status_label`, `is_auto_fill_target`, `harvested_out_ml`, `maturing_out_ml`, `auto_filled_in_ml`, `net_auto_fill_flow_ml` | `PoolOpsPoolSnapshot` / `StakingPoolLeaderboardEntry` | `app/src/main/java/com/example/poolops/PoolOpsModels.kt`, `app/src/main/java/com/example/data/model/Models.kt` |
| `entries[].identifier`, `nickname`, `category`, `notes`, `alerts_enabled`, `min_alert_amount_ml` | `TrackedWalletEntity` (`address`, `nickname`, `category`, `notes`, `alertOnWithdrawal`, `alertOnTrade`, `minAlertAmount`) | `app/src/main/java/com/example/data/local/TrackedWalletEntity.kt` |
| `events/stream` alert frames | `PoolOpsStreamEvent` → `SurveillanceAlert` (`transactionType = STAKING_OR_DELEGATION`, `network = MAINNET`) | `app/src/main/java/com/example/poolops/PoolOpsModels.kt`, `app/src/main/java/com/example/data/model/Models.kt` |
| Watchdog thresholds (`0.25%` margin, `1.0 ML` cost/block, `25,000 ML` surge) | `MintlayerRepository.evaluateStakingPoolWatchdog(...)` | `app/src/main/java/com/example/data/repository/MintlayerRepository.kt` |

---

## 5. Alert Deduplication Rules

When Mintlayer AIO is paired with `ML-PoolOps` AND running its standalone Mintlayer API v2 `/api/v2/pool` watchdog simultaneously:
1. **Deterministic Alert Keys**: Both apps derive canonical dedupe keys:
   - Decommission: `pool_decomm_<pool_id>`
   - Margin change: `pool_margin_<pool_id>_<new_margin_bps>`
   - Cost/block change: `pool_cost_<pool_id>_<new_cost_tenths>`
   - Delegation surge: `pool_dlg_<pool_id>_<tx_hash_or_bucket>`
   - Mempool tx: `mempool_<tx_hash>`
2. **Source Precedence**: If an event arrives first from `ML-PoolOps` SSE, Mintlayer AIO suppresses the duplicate alert when the slower public `/api/v2/pool` poll catches up (and vice versa).
3. **Graceful Offline Fallback**: If the `ML-PoolOps` companion server is unreachable (e.g., VPN disconnected while traveling), Mintlayer AIO marks the companion tile `OFFLINE` and seamlessly continues public Mainnet API v2 polling + standalone staking pool watchdog alerts without interruption.

---

## 6. Implementation Status (`ML-PoolOps` v1.7.2+ & `Mintlayer AIO` v2.1.21+)

- **Shipped in `ML-PoolOps` (`src/server/companionInterop.ts`, `build/installer.nsh`)**:
  - Dedicated TLS 1.3 companion HTTPS listener (`TCP 3001-3029` fallback range), optional CA-signed Custom HTTPS Tunnel support, UDP LAN discovery responder (`UDP 41235`), scoped NSIS firewall rules (`TCP 3031`, `TCP 3001-3029`, `UDP 41235` on `private,domain`).
  - Short-lived `mlpo_pair_` bootstrap / 6-digit code exchange (`POST /pair/exchange`), SHA-256-hashed per-device `read:telemetry` tokens, `403` read-only lock on `POST /watchlist/import`, `GET /health` with full `telemetry.core_upgrade` Core `>=1.5.0 <=1.5.3` audited-ceiling readiness (`requires_poolops_update` on unaudited `v1.5.4+` / `v1.6.0+`) & skew fields, `GET /pools`, `GET /events/stream`, `GET /watchlist`, and nonce-verified `POST /cold-decommission/broadcast`.
- **Shipped in `Mintlayer AIO` (`app/src/main/java/com/example/poolops/*`, `PoolOpsMonitorSection.kt`, `OnChainBackgroundAlertWorker.kt`)**:
  - `PoolOpsCompanionClient` (strict HTTPS-only OkHttp REST + bounded SSE client, leaf DER SHA-256 pinning, `Last-Event-ID` sanitization), `PoolOpsLanDiscovery` (UDP `41235` + ZXing QR parsing), `PoolOpsVaultStore` (Android Keystore-encrypted token storage), `ApiEndpointId.ML_POOLOPS_NODE` heartbeat tile, full Core 1.5 compatibility & daemon-skew parsing, home-screen Fleet & Safety widget, and on-device Cold Decommission signing & broadcast.

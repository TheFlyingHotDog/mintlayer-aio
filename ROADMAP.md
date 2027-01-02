# Project Roadmap — Mintlayer AIO (`com.aistudio.mlsurveillance.qwnxkr`)

**Mintlayer AIO (All-In-One)** is an independent, standalone Android wallet, staking, on-chain trading, and block explorer app for Mintlayer (`ML` & native tokens) and Bitcoin (`BTC`).

---

## Completed & Verified Milestones

| # | Milestone | Status | Verification Summary |
|---|---|---|---|
| 1 | **On-Chain Migration & ART JIT Stability** | Complete | Deprecated/removed CEX polling & CEX UI; modularized wallet scan pipeline; eliminated ART JIT `33218` warnings on physical Android test hardware. |
| 2 | **Dual-Chain Self-Custody Wallet (`mtc1` + `bc1q`/`3...` BTC)** | Complete | Single BIP-39 seed in Android Keystore + `BiometricPrompt`; Native SegWit (`BIP-84`, `bc1q...`) default + Nested SegWit (`BIP-49`, `3...`) compatibility with 20-address gap-limit sync. |
| 3 | **Unified Transaction History & Detail Viewer** | Complete | Deduplicated chronological Mintlayer + Bitcoin activity feed, `MEMPOOL → CONFIRMED` status updates, and reusable Transaction Detail sheet. |
| 4 | **Staking & Delegation Management (`Stake` Tab)** | Complete | Live `mpool1` pool browser (APY, margin, pledge, saturation, health) and end-to-end `mdelg1` delegation lifecycle (`CreateDelegation`, `DelegateStaking`, `WithdrawFromDelegation` with 7,200-block / ~10-day lock period warnings & countdowns). |
| 5 | **Native Limit Orders (`mordr1`), BTC ↔ ML Swaps & EVM Bridge (`Trade` Tab)** | Complete | Live native limit orders (`CreateOrder`, `FillOrder`, `ConcludeOrder`), spendable vs. order-locked balance separation, BTC ↔ ML atomic swaps with strict asymmetric timelock checks (`BTC refund < ML refund`), and bidirectional Mintlayer ↔ EVM bridge tracking. |
| 6 | **Built-In Mobile Block Explorer & 4-Tab Layout (`Explorer` Tab)** | Complete | Universal search (`mtc1`, `mpool1`, `mdelg1`, `mmltk1`, `mordr1`, `tx_id`, block height/hash) with paste & QR scan, Chain & Supply Pulse, Recent Blocks, Live Mempool, and thumb-friendly 4-tab navigation (`Wallet`, `Trade`, `Stake`, `Explorer`). |
| 7 | **Android 16 KB Page-Size ELF Alignment** | Complete | Rebuilt `libmintlayer_wallet_bindings.so` (`arm64-v8a` & `x86_64`) with NDK r28c + 16 KB alignment, upgraded `jna` (`5.19.1`) & `graphics-path` (`1.1.0`), verified `Align 0x4000`, `zipalign -c -P 16`, and **`pageSizeCompat=0`** on physical Android test hardware. |
| 8 | **Retail UI Polish, Alerts Restoration, User Guide & In-App Roadmap** | Complete | Fixed clipped stat rows, removed all floating edge overlays, restored non-floating **Alerts** (`MY RULES` | `HISTORY` | `SETTINGS`), inline Wallet/Trade/Explorer controls, rewritten **User Guide**, **RBB GitHub** tracker, and standalone **App Plan**. |
| 9 | **Background Alert Delivery (`WorkManager`) & Per-Category Sound/Vibrate** | Complete | Added `OnChainBackgroundAlertWorker`, `OnChainAlertEvaluator`, `BackgroundAlertScheduler` (15/30/60 min + Check Now), checkpoint deduplication, and per-category Sound/Vibrate channels (no quiet hours). |
| 10 | **Multi-Account Switching & Saved Address Folders** | Complete | Upgraded `WalletVaultManager` to Keystore-encrypted multi-account registry with seamless migration, added `WalletAccountSwitcherDialog` (switch/create/import/rename/remove), and added `SavedAddressFolderStore` + wrapped folder filter bar, balance summaries, and Move-to-Folder picker in **Wallet → Saved Addresses**. |
| 11 | **Mintlayer AIO Branding, Custom Adaptive Icon, Token Display & Release Hardening** | Complete | Renamed app display label to **Mintlayer AIO**, generated custom obsidian/emerald/cyan/gold geometric prism adaptive + monochrome + all-density mipmap icons, upgraded MLS-01/NFT cards with monogram badges & tap-to-copy IDs, and hardened `proguard-rules.pro` for R8 release builds (keeping `applicationId` intact to preserve local device data). |
| 12 | **Activity Export (CSV) & Portfolio Summaries** | Complete | Added `ActivityCsvAndPortfolioEngine` (date-filtered portfolio inflow/outflow/fee analytics + RFC-4180 CSV generator), `FileProvider` share/save `.csv` attachment & clipboard copy, and `PortfolioSummaryAndExportDialog` wired to inline `SUMMARY` and `CSV` buttons on the **Wallet** tab. |
| 13 | **Trade Live Price Monitor & ML PoolOps Monitoring Suite (`v1`)** | Complete | Replaced Trade tab candlestick chart with `LivePriceMonitorCard` (`ML/USD`, `BTC/USD`, `BTC ↔ ML` swap rate, quick price alerts); built full `POOLOPS_INTEROP.md` `v1` companion suite (`PoolOpsModels`, `PoolOpsVaultStore` Keystore token encryption, `PoolOpsCompanionClient` REST + SSE, QR & Wi-Fi 6-digit code pairing, Cold Decommission deep link, `WorkManager` health alerts, watchlist JSON sync, and `PoolOpsMonitorHost` in **Stake** tab). |
| 14 | **Privacy Mode, Biometric App Lock, Home-Screen Widget & Signed Release APK** | Complete | Added 1-tap Hide Balances (`•••••`) + Biometric/PIN App Lock (`AppPrivacyAndLockStore`, `AppLockGateOverlay`), Android Home-Screen Live Pulse Widget (`MintlayerAioWidgetProvider`), modernized unit test suite (`100%` green), and signed R8-minified release APK pipeline (`0` hardcoded addresses). |
| 15 | **Passphrase & Secret Hardening, Live Unbonding Countdowns, Core v1.5.2 & In-App Self-Updater** | Complete | Comprehensive passphrase & secret-zeroing audit fixes, real API v2 block-height unbonding/unstaking countdowns pinned cleanly below Send/Receive, Mintlayer Core v1.5.2 & ScriptHash payment safeguards, and SHA-256 + signer-pinned in-app GitHub Release self-updater (`v2.1.14`–`v2.1.21`). |
| 16 | **3D Tactile UI Overhaul, Curated Top-10 Theme Studio, Custom 3D Launcher Icon & 3D Widgets (`v2.2.0`)** | Complete | Streamlined Theme Studio to 10 flagship 3D themes with silent migration, rebuilt surfaces/buttons/pill nav bar with physical press-down bevels & `drawWithCache` 60fps performance, crafted 22 custom 3D section icons + unique 3D orbital Mintlayer AIO adaptive/monochrome launcher icon + official `mintlayer.org` ML coin emblem, added zero-flash obsidian splash screen, and overhauled both home-screen widgets + customizer for 3D depth and high legibility. |
| 17 | **Mintlayer Core v1.5.3 Compatibility & API v2 Schema 32 Order Discovery** | Audited (Pending Live v1.5.3 Soak) | Raised `ML-PoolOps` companion audited Core ceiling to `>=1.5.0 <=1.5.3` (blocking unaudited `v1.5.4+`), implemented `GET /api/v2/address/{address}/orders` tip-pinned cursor discovery (`409 stale_cursor` restart, `503` catch-up preservation, `404` fallback) across full and fast-path sync, lossless unquoted `u64::MAX` nonce parsing, explicit `frozen`/`concluded`/`ask_decimals`/`give_decimals` (`null` unissued precision) handling, and `FILLED (UNCONCLUDED)` / `FROZEN` UI & builder fail-closed guards. |

---

## Upcoming & Release-Hardening Milestones

| Priority | Milestone | Status | Scope |
|---|---|---|---|
| P0 | **Public GitHub Repository & Release Distribution** | Complete | Published audited source code, MIT license, security policy, and SHA-256 verified APK releases on GitHub. |
| P1 | **Core v1.5.3 Live Schema-32 & Paired Daemon Verification** | Ready for Live Soak | Verify `GET /api/v2/address/{address}/orders` against `api-server.mintlayer.org` once upgraded to Core v1.5.3 (schema 32) and verify paired `ML-PoolOps` health telemetry against live Core `v1.5.3` daemons. |
| P2 | **Live Mainnet Small-Value Soak QA & Upload Keystore** | Ready for Device QA | Live small-value broadcast verification across send, stake/unbond, `mordr1` fill, BTC ↔ ML swap, and EVM bridge, plus creating a private Play Store upload keystore for signed `.aab` release builds. |

---

## Automated Verification Baseline
- `.\gradlew.bat compileDebugKotlin --console=plain` — Passing
- `.\gradlew.bat testDebugUnitTest --console=plain` — Full Robolectric & Unit Test Suite Passing
- `.\gradlew.bat lintDebug --console=plain` & `.\gradlew.bat assembleRelease --console=plain` — Passing (R8 minified, 16 KB page-size aligned, signed v2/v3 APK)
- Live Physical Android Device (`arm64-v8a`): `extractNativeLibs=false`, `pageSizeCompat=0`, zero crashes / zero ART JIT `33218` warnings.

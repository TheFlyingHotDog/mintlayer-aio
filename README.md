# Mintlayer AIO

**An independent, non-custodial Android wallet, staking manager, native DEX client, and mobile block explorer for Mintlayer (`ML` & MLS-01 tokens) and Bitcoin (`BTC`).**

> **Disclaimer:** Mintlayer AIO is an independent open-source community project. It is **not** affiliated with, sponsored by, or officially endorsed by Mintlayer or RBB S.r.l. Always verify downloads, test with small amounts first, and back up your recovery phrase offline.

---

## Download & Install (Android)

Ready-to-install signed APKs are published on the [**Releases**](https://github.com/TheFlyingHotDog/mintlayer-aio/releases) page — never trust APKs forwarded without matching checksums.

1. Open the latest release under [**Releases**](https://github.com/TheFlyingHotDog/mintlayer-aio/releases).
2. Download the `.apk` file matching your device ABI (e.g. `Mintlayer-AIO-v2.2.13-arm64-v8a-Mainnet.apk` for modern 64-bit Android devices, or `armeabi-v7a` for legacy 32-bit devices) and `SHA256SUMS.txt`.
3. Verify the SHA-256 checksum matches `SHA256SUMS.txt` before installing on Android (Android 11 / API 30+ required; 16 KB page-size compliant for Android 15/16).
4. **In-App Self-Updater (v2.1.21+):** Once installed, future stable GitHub Releases appear in an inline update card and in **Settings → App Updates**, letting you either **Install** directly inside the app (with automatic SHA-256, anti-downgrade, and signing-certificate verification) or open **GitHub Releases**.

---

## Key Features

### Wallet (`Wallet` Tab)
- **Dual-Chain Self-Custody:** Single BIP-39 recovery phrase secured by Android Keystore + `BiometricPrompt`, deriving Mintlayer (`mtc1...`) alongside Bitcoin Native SegWit (`BIP-84`, `bc1q...`) and Nested SegWit (`BIP-49`, `3...`).
- **Multi-Account Vault & Saved Address Folders:** Manage multiple encrypted accounts, watch-only addresses, and organized address folders.
- **Unified Activity & CSV Export:** Chronological Mintlayer + Bitcoin transaction feed with `MEMPOOL → CONFIRMED` status updates, detailed input/output inspection, portfolio summaries, and RFC-4180 CSV export.
- **Privacy Controls & 3D Home-Screen Widgets:** One-tap Hide Balances (`•••••`), Biometric/PIN App Lock, and high-legibility 3D Android Home-Screen Widgets (**Mintlayer AIO** & **ML-PoolOps Fleet**) with a theme-reactive live customizer.
- **3D Tactile Interface & Curated Top-10 Aesthetic Studio:** Sculpted elevated 3D cards, recessed stat wells, press-down pill navigation & action buttons, custom layered 3D section icons, official Mintlayer (`ML`) coin emblem, tabular numerals (`tnum`), and 10 curated high-contrast themes (OLED Chrome, Liquid Glass, Glossy Enamel, 3D Jewel, System Auto, and Chromostereopsis 3D Depth) with safe silent migration.

### Trade (`Trade` Tab)
- **Native Mintlayer Limit Orders (`mordr1...`):** Browse live on-chain order books, create/fill/conclude limit orders, and view spendable vs. order-locked balances.
- **BTC ↔ ML Atomic Swaps:** Non-custodial cross-chain HTLC swaps with strict asymmetric timelock checks, preimage claims, and refund flows.
- **Mintlayer ↔ EVM Token Bridge:** Bidirectional fungible token transfers with signed deposit intents and settlement tracking.
- **Live Price Monitor:** Track `ML/USD`, `BTC/USD`, and `BTC ↔ ML` swap rates with quick price alerts.

### Stake (`Stake` Tab)
- **Live Pool Browser (`mpool1...`):** Inspect pledge size, margin ratio, cost-per-block, estimated APY, saturation, and decommission status.
- **Full Delegation Lifecycle (`mdelg1...`):** Create delegations, stake, and withdraw with explicit consensus lock-period warnings, countdown badges, and pre-sign review sheets.
- **ML-PoolOps Companion Monitor:** Pair securely over HTTPS (QR code or 6-digit code) with the [**ML-PoolOps**](https://github.com/TheFlyingHotDog/ml-poolops) Windows desktop orchestrator to monitor your staking pools and handle cold-decommission workflows. See [POOLOPS_INTEROP.md](POOLOPS_INTEROP.md).

### Explorer & Alerts (`Explorer` Tab)
- **Built-In Mobile Block Explorer:** Universal search (`mtc1`, `mpool1`, `mdelg1`, `mmltk1`, `mordr1`, transaction IDs, block height/hash) with QR scan, Chain & Supply Pulse, Recent Blocks, and Live Mempool.
- **Background On-Chain Alerts:** Configurable `WorkManager` rules for wallet activity, staking/rewards, orders/swaps, and network health with per-category notification channels.
- **Mintlayer Core v1.5.3 Ready (v1.5.x):** Handles API v2 schema v32 order owner discovery (`/api/v2/address/{address}/orders` with tip-pinned cursors and `409 stale_cursor` recovery), explicit `frozen`/`concluded`/`ask_decimals`/`give_decimals` order state, capped listings/503 responses, block 806,500 consensus safeguards, and ScriptHash payment rejection.

---

## Build From Source (Developers & Auditors)

### Prerequisites
- **JDK 17+** (or Android Studio Ladybug / newer with bundled JBR)
- **Android SDK** (`compileSdk 36`, `minSdk 30`)

### Build & Verify Locally
```powershell
# Compile Kotlin sources
.\gradlew.bat compileDebugKotlin --console=plain

# Run unit tests
.\gradlew.bat testDebugUnitTest --console=plain

# Build a local debug APK
.\gradlew.bat assembleDebug --console=plain
```

### Signed Release Builds
Release builds read signing credentials strictly from environment variables (never committed to git). See [.env.example](.env.example):
- `KEYSTORE_PATH` — path to your `.jks` keystore file
- `STORE_PASSWORD` — keystore password
- `KEY_ALIAS` — signing key alias (defaults to `upload`)
- `KEY_PASSWORD` — signing key password

Then run:
```powershell
.\gradlew.bat assembleRelease --console=plain
```

---

## Companion Desktop App
Running your own Mintlayer staking pool on Windows 11? Check out [**ML-PoolOps**](https://github.com/TheFlyingHotDog/ml-poolops) — the companion desktop orchestrator that pairs directly with Mintlayer AIO.

> **Compatibility Note:** This project originally started as an on-chain monitoring tool, so the Android `applicationId` (`com.aistudio.mlsurveillance.qwnxkr`), local database name, and companion deep-link scheme (`mlsurveillance://`) are intentionally preserved for seamless upgrades and cross-app compatibility with ML-PoolOps.

## Security & License
- Security architecture and vulnerability reporting: [SECURITY.md](SECURITY.md)
- Development roadmap: [ROADMAP.md](ROADMAP.md)
- Licensed under the [MIT License](LICENSE).

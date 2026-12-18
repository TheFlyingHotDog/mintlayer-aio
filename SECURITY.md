# Security Policy — Mintlayer AIO

> **Independent Project Notice:** Mintlayer AIO is an independent, community-built open-source Android application. It is not affiliated with, sponsored by, or officially endorsed by Mintlayer or RBB S.r.l.

## 1. Self-Custody & Cryptographic Architecture
- **Keys Never Leave Your Device:** Recovery phrases and private keys are generated and stored locally in Android Keystore AES-256-GCM vaults (preferring StrongBox on API 28+), with `setUnlockedDeviceRequired(true)`, v2 domain-separated AAD bound to `accountId:xpubHex`, anti-downgrade guards, and per-use `BiometricPrompt.CryptoObject` (`AUTH_BIOMETRIC_STRONG | AUTH_DEVICE_CREDENTIAL`) authentication. Production builds enforce Android Keystore exclusively with zero software/SharedPreferences AES key fallback.
- **Cold Decommission Vault Isolation & Hardware Upgrade:** Pool Operator's Cold Decommission Vault lives in an isolated Android Keystore slot separate from the Main Wallet. On-device Cold Decommission signing validates SCALE transactions byte-for-byte (single stake-pool UTXO, single `LockThenTransfer` output anchored to the Cold Vault HD tree, bounded timelock `1..14,400` blocks, fee `<= 10 ML`). If a vault was created before a device screen lock was configured, Keys & Recovery dialogs offer an in-app **Hardware Keystore Upgrade** action once a screen lock is set.
- **100% On-Chain & Strict Transport Security:** Mintlayer AIO connects directly to Mintlayer Mainnet APIs, Bitcoin Esplora/Mempool APIs, and local native signing libraries (`mintlayer-wallet-bindings`). Cleartext HTTP is blocked globally; all OkHttp clients enforce **TLS 1.2/1.3 only** (`ConnectionSpec.MODERN_TLS`); the Mintlayer Bridge client enforces SSRF-hardened `publicOnlyDns` with `followRedirects(false)`.
- **Local Companion Encryption & Pinning:** Pairing credentials for the optional [ML-PoolOps](https://github.com/TheFlyingHotDog/ml-poolops) desktop companion are stored in Android Keystore and transmitted over pinned TLS 1.3 HTTPS (or Android system CA-verified HTTPS when using an operator-configured Custom HTTPS Tunnel).
- **Vendored Native Bindings Integrity:** `app/libs/mintlayer-wallet-bindings-0.2.0.aar` (16 KB ELF page-size aligned, built from `mintlayer/rust-sdk` tag `wallet-bindings-v0.2.0` with Android NDK r28c) is verified against its pinned SHA-256 digest at build time (`verifyWalletBindingsAarSha256` Gradle task) and in CI.
- **Zero Hardcoded Addresses or Personal Telemetry:** Fresh installs ship blank with no embedded user addresses, analytics trackers, or secret keys.

## 2. Explicit Threat Model & UX Security Tradeoffs
Mintlayer AIO documents its operational tradeoffs transparently rather than overclaiming:

- **Screen-Capture Policy (`FLAG_SECURE` Intentionally Omitted for Windows Phone Link):** Global `FLAG_SECURE` was intentionally removed so operators can view and control Mintlayer AIO via Windows Phone Link and accessibility/mirroring workflows. Secret-bearing dialogs (wallet creation, recovery phrase import, recovery phrase reveal, Cold Vault create/import/reveal, HTLC secret preimage display) display explicit screen-capture warnings, auto-hide revealed phrases after 60 seconds, and clear transient UI secret state on backgrounding. **Never screen-share, stream, or record your phone while revealing or entering recovery phrases or HTLC preimages.**
- **Seed Phrase Clipboard Copy & Android 10+ Auto-Clear:** Pool Operator seed creation/reveal dialogs provide a convenience `"COPY SEED PHRASE (AUTO-CLEARS 45s)"` button that marks clips with `EXTRA_IS_SENSITIVE = true` and schedules a 45-second `SensitiveClipboardGuard` auto-clear. On Android 10+ (API 29+), background apps cannot read `primaryClip`, so `SensitiveClipboardGuard` invokes `clearPrimaryClip()` at T+45s while backgrounded and performs a final SHA-256-verified sweep upon `MainActivity.onWindowFocusChanged(true)` when focus returns (protecting against OEMs that restrict background clears without clobbering unrelated copies on resume). Note that on Android 7–12 (API 24–32), `EXTRA_IS_SENSITIVE` is ignored by the OS and third-party keyboard clipboard histories. During brand-new Pool Operator wallet creation, a 60-second paste-to-password-manager grace window preserves the unsaved dialog across brief app switches.
- **App Lock Default-OFF:** Biometric/PIN App Lock is opt-in (off by default in Settings) so casual portfolio monitoring stays frictionless. When enabled, it fails closed across screen-off, backgrounding, camera-capture timeouts, and cancelled prompts. Wallet signing and phrase reveal ALWAYS enforce OS biometric/PIN authentication regardless of the App Lock setting.
- **Biometric Re-Enrollment (`setInvalidatedByBiometricEnrollment(false)`):** Hardware-bound Keystore keys remain valid if you enroll an additional fingerprint so users are not locked out of wallets after routine biometric updates; protect your device lock screen accordingly and always keep an offline recovery phrase backup.
- **Background-Readable Companion Token Scope (`PoolOpsVaultStore`):** To support lock-screen home widgets and background `WorkManager` node-health alerts while the phone is locked, `PoolOpsVaultStore` intentionally stores the **read-only (`read:telemetry`)** ML-PoolOps Bearer token under an Android Keystore key with `setUnlockedDeviceRequired(false)` and v3 AAD bound to `nodeId + baseUrl + certFp`. This token cannot sign transactions, unlock wallets, or move funds, and is completely isolated from wallet custody vaults (which require `setUnlockedDeviceRequired(true)` and per-use `CryptoObject` authentication).
- **Rooted Devices & Same-Device Compromise:** Mintlayer AIO cannot defend against root/kernel-level malware or malicious accessibility services on a compromised Android device.

## 3. Verifying Official Downloads
Always download compiled APKs from the **Releases** section of this GitHub repository and verify the file's SHA-256 checksum against the `SHA256SUMS.txt` attached to the release before installing:

```powershell
# Windows (PowerShell)
Get-FileHash .\Mintlayer-AIO-v2.1.13-arm64-v8a-Mainnet.apk -Algorithm SHA256
```

```bash
# Linux / macOS
sha256sum Mintlayer-AIO-v2.1.13-arm64-v8a-Mainnet.apk
```

## 4. Reporting a Vulnerability
If you discover a security bug or cryptographic issue, **please do not open a public GitHub Issue**. Instead:
1. Open the repository's **Security** tab on GitHub and click **Report a vulnerability** (GitHub Private Vulnerability Reporting / Security Advisories).
2. Include clear reproduction steps, affected version, and expected vs. actual behavior.
3. Never share your real recovery phrase, private keys, or wallet backups in any report.

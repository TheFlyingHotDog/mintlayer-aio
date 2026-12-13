# Security Policy — Mintlayer AIO

> **Independent Project Notice:** Mintlayer AIO is an independent, community-built open-source Android application. It is not affiliated with, sponsored by, or officially endorsed by Mintlayer or RBB S.r.l.

## Self-Custody & Security Architecture
- **Keys Never Leave Your Device:** Recovery phrases and private keys are generated and stored locally using Android Keystore encryption and hardware-backed `BiometricPrompt` authentication.
- **100% On-Chain:** Mintlayer AIO connects directly to Mintlayer Mainnet APIs, Bitcoin Esplora/Mempool APIs, and local native signing libraries (`mintlayer-wallet-bindings`). No custodial servers or centralized exchange APIs are used.
- **Local Companion Encryption:** Pairing credentials for the optional [ML-PoolOps](https://github.com/TheFlyingHotDog/ml-poolops) desktop companion are stored in Android Keystore and transmitted over pinned HTTPS.
- **Zero Hardcoded Addresses or Personal Telemetry:** Fresh installs ship blank with no embedded user addresses, analytics trackers, or secret keys.

## Verifying Official Downloads
Always download compiled APKs from the **Releases** section of this GitHub repository and verify the file's SHA-256 checksum against the `SHA256SUMS.txt` attached to the release before installing:

```powershell
# Windows (PowerShell)
Get-FileHash .\Mintlayer-AIO-v2.1.10-arm64-v8a-Mainnet.apk -Algorithm SHA256
```

```bash
# Linux / macOS
sha256sum Mintlayer-AIO-v2.1.10-arm64-v8a-Mainnet.apk
```

## Reporting a Vulnerability
If you discover a security bug or cryptographic issue, **please do not open a public GitHub Issue**. Instead:
1. Open the repository's **Security** tab on GitHub and click **Report a vulnerability** (GitHub Private Vulnerability Reporting / Security Advisories).
2. Include clear reproduction steps, affected version, and expected vs. actual behavior.
3. Never share your real recovery phrase, private keys, or wallet backups in any report.

package com.example.data.model

enum class NetworkType(val displayName: String, val hrpPrefix: String) {
    MAINNET("Mintlayer Mainnet", "mtc1"),
    TESTNET("Mintlayer Testnet", "tmt1")
}

object MintlayerNetwork {
    const val MAINNET_NAME = "Mintlayer Mainnet"
    const val TESTNET_NAME = "Mintlayer Testnet"
    const val API_SERVER_V2_BASE = "https://api-server.mintlayer.org/api/v2"
    const val ATOMS_PER_ML = 100_000_000_000.0 // 10^11 atoms per 1 ML coin
    const val MIN_POOL_PLEDGE_ML = 40_000.0    // 40,000 ML required to operate a PoS Stake Pool
    const val DEFAULT_MAINNET_REFERENCE_ADDRESS = ""

    // One-way SHA-256 digests of legacy auto-filled default addresses so existing installs can clear them
    // unless saved in Watchlist, while bundling ZERO wallet addresses inside the compiled APK.
    private const val LEGACY_SYNTHETIC_PLACEHOLDER_SHA256 =
        "382efa78b479107ccc8cd72352e4f07a8fbe75429b370664de64ad438abf3160"
    private const val LEGACY_AUTO_FILLED_REFERENCE_SHA256 =
        "f88c3112e88d2f2881f6b955c4930b3b65c87ece5a0839d52e6eeafd48c3da37"

    private fun sha256LowerHex(input: String): String {
        return try {
            val digest = java.security.MessageDigest.getInstance("SHA-256")
                .digest(input.toByteArray(Charsets.UTF_8))
            buildString(digest.size * 2) {
                for (b in digest) {
                    val v = b.toInt() and 0xFF
                    append("0123456789abcdef"[v ushr 4])
                    append("0123456789abcdef"[v and 0x0F])
                }
            }
        } catch (_: Exception) {
            ""
        }
    }

    fun isLegacySyntheticPlaceholderAddress(address: String?): Boolean {
        val clean = address?.trim()?.lowercase().orEmpty()
        if (clean.isBlank()) return false
        if (clean.startsWith("ml1q")) return true
        return sha256LowerHex(clean) == LEGACY_SYNTHETIC_PLACEHOLDER_SHA256
    }

    fun isLegacyAutoFilledReferenceAddress(address: String?): Boolean {
        val clean = address?.trim()?.lowercase().orEmpty()
        if (clean.isBlank()) return false
        return sha256LowerHex(clean) == LEGACY_AUTO_FILLED_REFERENCE_SHA256
    }

    // Official Mintlayer Bech32m Testnet Human-Readable Parts (HRPs) & common testnet prefixes
    private val TESTNET_PREFIXES = listOf(
        "tmt1",     // Official Mintlayer Testnet public key hash address
        "tmmtc1",   // Official Mintlayer Testnet classic multisig address
        "tmpkc1",   // Official Mintlayer Testnet public key address
        "tmshc1",   // Official Mintlayer Testnet script hash address
        "tmstc1",   // Official Mintlayer Testnet script hash address (v2)
        "tmptc1",   // Official Mintlayer Testnet pool staker public key address
        "t1ml1",    // Legacy/alternate Mintlayer testnet prefix
        "tml1",     // Alternate Mintlayer testnet prefix
        "tmmltk1",  // Mintlayer Testnet MLS-01 Token ID
        "tmmls1",   // Mintlayer Testnet MLS Token prefix
        "tmordr1",  // Official Mintlayer Testnet Orders V2 ID
        "tmtr1",    // Mintlayer Testnet Token/Order ID
        "tmor1",    // Mintlayer Testnet Order ID
        "tmpool1",  // Official Mintlayer Testnet Staking Pool ID
        "tmpo1",    // Mintlayer Testnet Staking Pool ID
        "tmdelg1",  // Official Mintlayer Testnet Delegation ID
        "tmdlg1",   // Mintlayer Testnet Delegation ID
        "tmvrfpk1", // Official Mintlayer Testnet VRF public key
        "tmvrf1",   // Mintlayer Testnet VRF public key
        "t1",       // Generic testnet prefix
        "tb1"       // Bitcoin testnet Bech32 prefix
    )

    // Official Mintlayer Bech32m Mainnet Human-Readable Parts (HRPs) per RBB Lab mintlayer-core & docs.mintlayer.org
    private val MAINNET_PREFIXES = listOf(
        "mtc1",     // Official Mintlayer Mainnet public key hash coin address
        "mmtc1",    // Official Mintlayer Mainnet classic multisig coin address
        "mpkc1",    // Official Mintlayer Mainnet public key coin address
        "mshc1",    // Official Mintlayer Mainnet script hash address
        "mstc1",    // Official Mintlayer Mainnet script hash address (v2)
        "mptc1",    // Official Mintlayer Mainnet pool staker public key address
        "ml1",      // Mintlayer Mainnet address prefix
        "mmltk1",   // Mintlayer Mainnet MLS-01 Fungible Token ID
        "mmls1",    // Mintlayer Mainnet MLS Token prefix
        "mordr1",   // Official Mintlayer Mainnet Orders V2 ID
        "mtr1",     // Mintlayer Mainnet Token / Order ID
        "mor1",     // Mintlayer Mainnet Native DEX Order ID
        "mpool1",   // Official Mintlayer Mainnet Staking Pool ID
        "mpo1",     // Mintlayer Mainnet Staking Pool ID
        "mdelg1",   // Official Mintlayer Mainnet Delegation ID
        "mdlg1",    // Mintlayer Mainnet Delegation ID
        "mvrfpk1",  // Official Mintlayer Mainnet VRF Public Key
        "mvrf1"     // Mintlayer Mainnet VRF Public Key
    )

    /**
     * Converts raw Mintlayer atoms (10^11 base units = 1 ML) to decimal ML using exact 11-decimal BigDecimal scale.
     */
    fun atomsToDecimalMl(atomsString: String?): Double? {
        if (atomsString.isNullOrBlank()) return null
        return atomsString.trim().toBigDecimalOrNull()
            ?.divide(java.math.BigDecimal("100000000000"), 11, java.math.RoundingMode.HALF_UP)
            ?.toDouble()
    }

    fun atomsToBigInteger(atomsString: String?): java.math.BigInteger? {
        if (atomsString.isNullOrBlank()) return null
        return atomsString.trim().toBigIntegerOrNull()
    }

    fun atomsBigIntegerToDecimalMl(atoms: java.math.BigInteger): Double {
        return java.math.BigDecimal(atoms)
            .divide(java.math.BigDecimal("100000000000"), 11, java.math.RoundingMode.HALF_UP)
            .toDouble()
    }

    /**
     * Identifies if an address, token ID, pool ID, or transaction identifier belongs to Mintlayer Testnet.
     * Official Mintlayer testnet addresses start with "tmt1...", "t1ml1...", "tml1...", "tmtr1...", "tmpo1...", "tmdlg1...".
     * Any testnet address or transaction is strictly excluded from surveillance.
     */
    fun isTestnetAddress(address: String?): Boolean {
        if (address.isNullOrBlank()) return false
        val clean = address.trim().lowercase()
        return TESTNET_PREFIXES.any { clean.startsWith(it) } ||
               clean.contains("testnet")
    }

    const val LEGACY_DEPRECATED_ERC20_ML_ADDRESS = "0x059956483753947536204e89bfad909e1a434cc6"

    fun isLegacyDeprecatedErc20MlContract(address: String?): Boolean {
        if (address.isNullOrBlank()) return false
        return address.trim().equals(LEGACY_DEPRECATED_ERC20_ML_ADDRESS, ignoreCase = true)
    }

    /**
     * Checks if the address is a valid Mintlayer Mainnet address (starts with "mtc1", "ml1", "mpo1", "mdlg1", etc. and is NOT testnet).
     */
    fun isMainnetAddress(address: String?): Boolean {
        if (address.isNullOrBlank()) return false
        val clean = address.trim().lowercase()
        if (isTestnetAddress(clean)) return false
        return MAINNET_PREFIXES.any { clean.startsWith(it) }
    }

    /**
     * Returns true ONLY if a trade occurred on Mintlayer Mainnet (either a live verified CEX spot orderbook fill
     * or a Mainnet Bech32m order/wallet fill) with zero Testnet involvement.
     */
    fun isMainnetTrade(trade: Trade): Boolean {
        if (trade.network != NetworkType.MAINNET) return false
        if (isTestnetAddress(trade.makerTakerWallet)) return false
        if (trade.counterpartyAddress != null && isTestnetAddress(trade.counterpartyAddress)) return false
        if (trade.txHash.contains("testnet", ignoreCase = true)) return false
        val walletClean = trade.makerTakerWallet.trim()
        val isLiveOrderbookVenue = walletClean.endsWith("Spot Orderbook", ignoreCase = true) ||
            walletClean.endsWith("DEX Orderbook", ignoreCase = true) ||
            walletClean.endsWith("Liquidity Pool", ignoreCase = true) ||
            walletClean.endsWith("Bridge Vault", ignoreCase = true) ||
            walletClean.endsWith("HTLC Escrow", ignoreCase = true)
        return isLiveOrderbookVenue || (
            isMainnetAddress(walletClean) &&
                (trade.counterpartyAddress == null || isMainnetAddress(trade.counterpartyAddress))
            )
    }

    /**
     * Returns true ONLY if an exchange withdrawal/deposit flow occurred on Mintlayer Mainnet
     * with valid Mainnet source and destination addresses and zero Testnet involvement.
     */
    fun isMainnetFlow(flow: ExchangeFlow): Boolean {
        return flow.network == NetworkType.MAINNET &&
               isMainnetAddress(flow.sourceAddress) &&
               isMainnetAddress(flow.destinationAddress) &&
               !isTestnetAddress(flow.sourceAddress) &&
               !isTestnetAddress(flow.destinationAddress) &&
               !flow.txHash.contains("testnet", ignoreCase = true)
    }

    /**
     * Returns true ONLY if a surveillance alert is on Mintlayer Mainnet and does not reference Testnet.
     */
    fun isMainnetAlert(alert: SurveillanceAlert): Boolean {
        val cleanAddr = alert.walletAddress.trim()
        val isOrderbookOrListingVenue = cleanAddr.endsWith("Spot Orderbook", ignoreCase = true) ||
            cleanAddr.endsWith("DEX Orderbook", ignoreCase = true) ||
            cleanAddr.endsWith("Liquidity Pool", ignoreCase = true) ||
            cleanAddr.endsWith("Bridge Vault", ignoreCase = true) ||
            cleanAddr.endsWith("HTLC Escrow", ignoreCase = true) ||
            alert.transactionType == AlertTransactionType.NEW_EXCHANGE_LISTING
        return alert.network == NetworkType.MAINNET &&
               (isOrderbookOrListingVenue || isMainnetAddress(cleanAddr)) &&
               !isTestnetAddress(cleanAddr) &&
               !alert.title.contains("testnet", ignoreCase = true) &&
               !alert.message.contains("testnet", ignoreCase = true)
    }

    /**
     * Returns true ONLY if a ledger transaction is on Mintlayer Mainnet with valid Mainnet sender and receiver.
     */
    fun isMainnetTransaction(tx: MainnetTransaction): Boolean {
        return tx.network == NetworkType.MAINNET &&
               isMainnetAddress(tx.sender) &&
               isMainnetAddress(tx.receiver) &&
               !isTestnetAddress(tx.sender) &&
               !isTestnetAddress(tx.receiver) &&
               !tx.txHash.contains("testnet", ignoreCase = true)
    }
}

data class MainnetTransaction(
    val id: String,
    val txHash: String,
    val sender: String,
    val senderLabel: WalletLabelType = WalletLabelType.RETAIL,
    val receiver: String,
    val receiverLabel: WalletLabelType = WalletLabelType.RETAIL,
    val amount: Double,
    val totalUsd: Double,
    val timestamp: Long,
    val exchange: ExchangeType? = null,
    val txCategory: String = "Mainnet Transfer",
    val network: NetworkType = NetworkType.MAINNET
)

enum class DiscoveredVenueKind(val shortBadge: String, val fullLabel: String) {
    CEX("CEX", "Centralized Exchange"),
    MINTLAYER_DEX("ML DEX", "Mintlayer Native DEX"),
    CROSS_CHAIN_DEX("DEX", "Cross-Chain DEX Pool");

    companion object {
        fun fromRaw(raw: String?): DiscoveredVenueKind {
            return entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: CROSS_CHAIN_DEX
        }
    }
}

enum class DexAndBridgeVenue(
    val venueId: String,
    val displayName: String,
    val shortName: String,
    val badgeLabel: String,
    val subtitle: String,
    val colorHex: Long,
    val isDex: Boolean,
    val isBridge: Boolean
) {
    NATIVE_DEX(
        venueId = "native_dex_mordr1",
        displayName = "Native DEX (mordr1)",
        shortName = "Native DEX",
        badgeLabel = "DEX • mordr1",
        subtitle = "Orders V2 CreateOrder / FillOrder / ConcludeOrder",
        colorHex = 0xFF00E676,
        isDex = true,
        isBridge = false
    ),
    RIOSWAP_HTLC(
        venueId = "rioswap_htlc",
        displayName = "RioSwap HTLC",
        shortName = "RioSwap",
        badgeLabel = "RIOSWAP • HTLC",
        subtitle = "Native BTC ↔ ML Atomic Swap HTLC Contracts",
        colorHex = 0xFFFFD54F,
        isDex = true,
        isBridge = false
    ),
    EVM_BRIDGE_DEX(
        venueId = "evm_bridge_dex",
        displayName = "EVM Bridge & DEX",
        shortName = "EVM Bridge",
        badgeLabel = "EVM • BRIDGE",
        subtitle = "Cross-Chain MLS-01 Mint/Burn & Active EVM DEX Pools",
        colorHex = 0xFF00E5FF,
        isDex = true,
        isBridge = true
    ),
    ZK_THUNDER_BRIDGE(
        venueId = "zk_thunder_bridge",
        displayName = "ZK Thunder Bridge",
        shortName = "ZK Thunder",
        badgeLabel = "ZK • L3",
        subtitle = "ZK Thunder L3 Rollup Anchor & Settlement Bridge",
        colorHex = 0xFFB388FF,
        isDex = false,
        isBridge = true
    ),
    KYA_AGENT_SETTLEMENT(
        venueId = "kya_agent_settlement",
        displayName = "KYA Agent Flow",
        shortName = "KYA Agent",
        badgeLabel = "KYA • AGENT",
        subtitle = "Know Your Agent (KYA) Credentialed Autonomous Settlement",
        colorHex = 0xFF38BDF8,
        isDex = false,
        isBridge = false
    ),
    AI_COPERNICUS_MWS(
        venueId = "ai_copernicus_mws",
        displayName = "AI Copernicus / MWS",
        shortName = "Copernicus",
        badgeLabel = "AI • MWS",
        subtitle = "AI Copernicus & Mintlayer Web Services Autonomous Telemetry",
        colorHex = 0xFFF472B6,
        isDex = true,
        isBridge = false
    );

    companion object {
        fun fromIdOrNull(raw: String?): DexAndBridgeVenue? {
            if (raw.isNullOrBlank()) return null
            return entries.firstOrNull {
                it.venueId.equals(raw, ignoreCase = true) ||
                    it.name.equals(raw, ignoreCase = true) ||
                    it.shortName.equals(raw, ignoreCase = true) ||
                    it.displayName.equals(raw, ignoreCase = true)
            }
        }
    }
}

enum class ExchangeType(
    val displayName: String,
    val shortName: String,
    val colorHex: Long,
    val isBaselineCore: Boolean = false,
    val venueKind: DiscoveredVenueKind = DiscoveredVenueKind.CEX,
    val headerCode: String = shortName.take(4).uppercase()
) {
    GATE_IO("Gate.io", "Gate", 0xFF00C087, isBaselineCore = true, venueKind = DiscoveredVenueKind.CEX, headerCode = "GATE"),
    MEXC("MEXC Global", "MEXC", 0xFF0075FF, isBaselineCore = true, venueKind = DiscoveredVenueKind.CEX, headerCode = "MEXC"),
    BITGET("Bitget", "Bitget", 0xFF00E5FF, isBaselineCore = true, venueKind = DiscoveredVenueKind.CEX, headerCode = "BITG"),
    BINGX("BingX", "BingX", 0xFF00E676, isBaselineCore = true, venueKind = DiscoveredVenueKind.CEX, headerCode = "BING"),
    BINANCE("Binance", "Binance", 0xFFF3BA2F, isBaselineCore = false, venueKind = DiscoveredVenueKind.CEX, headerCode = "BNCE"),
    BYBIT("Bybit", "Bybit", 0xFFF7A600, isBaselineCore = false, venueKind = DiscoveredVenueKind.CEX, headerCode = "BYBT"),
    KUCOIN("KuCoin", "KuCoin", 0xFF23AF91, isBaselineCore = false, venueKind = DiscoveredVenueKind.CEX, headerCode = "KUCN"),
    OKX("OKX", "OKX", 0xFF38BDF8, isBaselineCore = false, venueKind = DiscoveredVenueKind.CEX, headerCode = "OKX"),
    KRAKEN("Kraken", "Kraken", 0xFF7B61FF, isBaselineCore = false, venueKind = DiscoveredVenueKind.CEX, headerCode = "KRKN"),
    COINBASE("Coinbase", "Coinbase", 0xFF2563EB, isBaselineCore = false, venueKind = DiscoveredVenueKind.CEX, headerCode = "CBSE"),
    HTX("HTX", "HTX", 0xFF0EA5E9, isBaselineCore = false, venueKind = DiscoveredVenueKind.CEX, headerCode = "HTX"),
    CRYPTO_COM("Crypto.com", "CDC", 0xFF60A5FA, isBaselineCore = false, venueKind = DiscoveredVenueKind.CEX, headerCode = "CDC"),
    COINEX("CoinEx", "CoinEx", 0xFF10B981, isBaselineCore = false, venueKind = DiscoveredVenueKind.CEX, headerCode = "CNEX"),
    LBANK("LBank", "LBank", 0xFFF59E0B, isBaselineCore = false, venueKind = DiscoveredVenueKind.CEX, headerCode = "LBNK"),
    MINTLAYER_DEX("Mintlayer DEX", "ML DEX", 0xFF00E676, isBaselineCore = true, venueKind = DiscoveredVenueKind.MINTLAYER_DEX, headerCode = "MLDX"),
    DYNAMIC_LISTING("Listed Venue", "Listed", 0xFFFFD54F, isBaselineCore = false, venueKind = DiscoveredVenueKind.CROSS_CHAIN_DEX, headerCode = "DEX+");

    companion object {
        val CORE_VENUES: List<ExchangeType> = listOf(MINTLAYER_DEX)

        fun activeInStreams(
            trades: List<Trade> = emptyList(),
            flows: List<ExchangeFlow> = emptyList(),
            extraActive: Collection<ExchangeType> = emptyList()
        ): List<ExchangeType> {
            val ordered = LinkedHashSet<ExchangeType>(CORE_VENUES)
            extraActive.filter { it != DYNAMIC_LISTING && it.venueKind != DiscoveredVenueKind.CEX }.forEach { ordered.add(it) }
            trades.forEach { if (it.exchange != DYNAMIC_LISTING && it.exchange.venueKind != DiscoveredVenueKind.CEX) ordered.add(it.exchange) }
            flows.forEach { f -> f.exchange?.takeIf { it != DYNAMIC_LISTING && it.venueKind != DiscoveredVenueKind.CEX }?.let { ordered.add(it) } }
            return ordered.toList()
        }

        fun fromString(name: String?): ExchangeType {
            return entries.firstOrNull {
                it.name.equals(name, ignoreCase = true) ||
                    it.shortName.equals(name, ignoreCase = true) ||
                    it.displayName.equals(name, ignoreCase = true)
            } ?: MINTLAYER_DEX
        }

        fun fromStringOrNull(name: String?): ExchangeType? {
            if (name.isNullOrBlank()) return null
            return entries.firstOrNull {
                it.name.equals(name, ignoreCase = true) ||
                    it.shortName.equals(name, ignoreCase = true) ||
                    it.displayName.equals(name, ignoreCase = true)
            }
        }
    }
}

data class MarketVenueItem(
    val venueId: String,
    val displayName: String,
    val shortCode: String,
    val venueKind: DiscoveredVenueKind,
    val pairLabel: String,
    val exchangeType: ExchangeType?,
    val colorHex: Long,
    val isBaselineCore: Boolean,
    val lastPriceUsd: Double = 0.0,
    val volume24hUsd: Double = 0.0,
    val liquidityUsd: Double = 0.0,
    val spreadPct: Double = 0.0,
    val sourceLabel: String = "Core Spot Feed",
    val tradeUrl: String = "",
    val firstDiscoveredAtMs: Long = 0L,
    val lastSeenAtMs: Long = 0L
) {
    fun isNewlyDiscovered(nowMs: Long = System.currentTimeMillis()): Boolean {
        if (isBaselineCore || firstDiscoveredAtMs <= 0L) return false
        return (nowMs - firstDiscoveredAtMs) <= 72L * 3_600_000L
    }
}

data class VenueDiscoveryState(
    val isScanning: Boolean = false,
    val lastScanTimestampMs: Long = 0L,
    val activeVenues: List<MarketVenueItem> = ExchangeType.CORE_VENUES.map { ex ->
        MarketVenueItem(
            venueId = ex.name.lowercase(),
            displayName = ex.displayName,
            shortCode = ex.headerCode,
            venueKind = ex.venueKind,
            pairLabel = "ML/BTC",
            exchangeType = ex,
            colorHex = ex.colorHex,
            isBaselineCore = true,
            sourceLabel = "Mintlayer Mainnet API v2 (/order)"
        )
    },
    val discoveredVenues: List<MarketVenueItem> = emptyList(),
    val rejectedSpoofOrLowLiqCount: Int = 0,
    val statusMessage: String = "Auto-scanning Mintlayer Mainnet DEX (/order) & Bridged DEX Pools"
)

enum class WalletLabelType(
    val displayName: String,
    val shortLabel: String,
    val description: String,
    val colorHex: Long
) {
    RETAIL(
        displayName = "Self-Custody & Staker",
        shortLabel = "SELF-CUSTODY",
        description = "Verified Bech32m self-custody UTXO holder, spot accumulator, or PoS staker",
        colorHex = 0xFF00E676
    ),
    EXCHANGE_WALLET(
        displayName = "CEX Liquidity Vault",
        shortLabel = "CEX VAULT",
        description = "Verified centralized exchange hot vault, cold reserve, or settlement router",
        colorHex = 0xFF00E5FF
    );

    companion object {
        fun fromCategoryString(category: String?): WalletLabelType {
            if (category == null) return RETAIL
            val lower = category.lowercase()
            return when {
                lower.contains("exchange") || lower.contains("cex") || lower.contains("vault") ||
                    lower.contains("treasury") || lower.contains("omnibus") -> EXCHANGE_WALLET
                else -> RETAIL
            }
        }
    }
}

enum class TradeType(val label: String) {
    BUY("BUY"),
    SELL("SELL")
}

enum class FlowType(val label: String) {
    WITHDRAWAL("WITHDRAWAL"), // Exiting exchange to external wallet
    DEPOSIT("DEPOSIT")        // Entering exchange to sell/trade
}

enum class ProtocolStackLayer(val badgeLabel: String) {
    MAINNET_L1_UTXO("MAINNET L1"),
    NATIVE_DEX_ORDERS_V2("ORDERS V2"),
    BTC_HTLC_ATOMIC_SWAP("BTC HTLC"),
    EVM_BRIDGE_POST_MIGRATION("EVM BRIDGE"),
    ZK_THUNDER_L3("ZK THUNDER L3"),
    KYA_AI_AGENT_STACK("KYA / AI MWS")
}

data class Trade(
    val id: String,
    val timestamp: Long,
    val exchange: ExchangeType,
    val type: TradeType,
    val price: Double,
    val amount: Double,
    val totalUsd: Double,
    val makerTakerWallet: String,
    val walletLabel: WalletLabelType = WalletLabelType.RETAIL,
    val behaviorSubTag: String = "Spot Execution",
    val txHash: String,
    val isWhale: Boolean = amount >= 15000.0,
    val counterpartyAddress: String? = null,
    val network: NetworkType = NetworkType.MAINNET,
    val dexOrBridgeVenue: DexAndBridgeVenue? = null,
    val venueId: String = dexOrBridgeVenue?.venueId ?: exchange.name.lowercase(),
    val venueDisplayName: String = dexOrBridgeVenue?.displayName ?: exchange.displayName,
    val parentTxHashes: List<String> = emptyList(),
    val confirmedBlockHeight: Long? = null,
    val originProofTier: String = "ON_CHAIN_CONFIRMED",
    val orderIdBech32: String? = null,
    val protocolLayer: ProtocolStackLayer = ProtocolStackLayer.MAINNET_L1_UTXO,
    val kyaAgentCredentialId: String? = null
)

data class ExchangeFlow(
    val id: String,
    val timestamp: Long,
    val flowType: FlowType,
    val exchange: ExchangeType? = null,
    val sourceAddress: String,
    val sourceWalletLabel: WalletLabelType = WalletLabelType.RETAIL,
    val destinationAddress: String,
    val destinationWalletLabel: WalletLabelType = WalletLabelType.RETAIL,
    val amount: Double,
    val totalUsd: Double,
    val txHash: String,
    val destinationTag: String? = null,
    val isWhale: Boolean = amount >= 25000.0,
    val estimatedFee: Double = 0.0,
    val network: NetworkType = NetworkType.MAINNET,
    val dexOrBridgeVenue: DexAndBridgeVenue? = null,
    val venueId: String? = dexOrBridgeVenue?.venueId ?: exchange?.name?.lowercase(),
    val venueDisplayName: String? = dexOrBridgeVenue?.displayName ?: exchange?.displayName,
    val parentTxHashes: List<String> = emptyList(),
    val confirmedBlockHeight: Long? = null,
    val originProofTier: String = "ON_CHAIN_CONFIRMED",
    val orderIdBech32: String? = null,
    val protocolLayer: ProtocolStackLayer = ProtocolStackLayer.MAINNET_L1_UTXO,
    val kyaAgentCredentialId: String? = null
) {
    val isInternalCexSweep: Boolean
        get() = exchange != null &&
            sourceWalletLabel == WalletLabelType.EXCHANGE_WALLET &&
            destinationWalletLabel == WalletLabelType.EXCHANGE_WALLET

    val isExternalCexWithdrawal: Boolean
        get() = exchange != null &&
            exchange != ExchangeType.MINTLAYER_DEX &&
            flowType == FlowType.WITHDRAWAL &&
            !isInternalCexSweep &&
            destinationWalletLabel != WalletLabelType.EXCHANGE_WALLET

    val isExternalCexDeposit: Boolean
        get() = exchange != null &&
            exchange != ExchangeType.MINTLAYER_DEX &&
            flowType == FlowType.DEPOSIT &&
            !isInternalCexSweep &&
            sourceWalletLabel != WalletLabelType.EXCHANGE_WALLET

    val isExternalCexFlow: Boolean
        get() = isExternalCexWithdrawal || isExternalCexDeposit
}

data class WalletDelegationInfo(
    val delegationId: String,
    val poolId: String,
    val poolName: String,
    val stakedAmountMl: Double,
    val poolMarginPercent: Double = 3.5,
    val poolCostPerBlockMl: Double = 6.0,
    val isPoolOperatorPledge: Boolean = false,
    val spendDestination: String = "",
    val historicalStakedMl: Double = 0.0,
    val historicalUnstakedMl: Double = 0.0,
    val isHistoricalUnstaked: Boolean = false,
    val poolTotalStakedMl: Double = 0.0,
    val poolOperatorPledgeMl: Double = 40_000.0,
    val poolSaturationPercent: Double = 0.0,
    val poolEffectiveApyPercent: Double = 18.5,
    val isPoolDecommissioned: Boolean = false,
    val poolStatusLabel: String = "ACTIVE POOL"
)

object MintlayerStakingMath {
    const val ATOMS_PER_ML = 100_000_000_000L
    const val MAINNET_FINAL_SUPPLY_ML = 599_990_800.0
    val MAINNET_FINAL_SUPPLY_ATOMS: java.math.BigInteger = java.math.BigInteger("59999080000000000000")
    const val POOL_SATURATION_K = 1000L
    const val OPTIMAL_POOL_SATURATION_CAP_ML = 599_990.8 // MAINNET_FINAL_SUPPLY_ML / POOL_SATURATION_K
    const val PLEDGE_INFLUENCE_NUM = 75_375_728L
    const val PLEDGE_INFLUENCE_DEN = 1_000_000_000L
    const val GROSS_PROTOCOL_BASE_APY_PCT = 20.2
    const val MATURITY_LOCK_COOLDOWN_BLOCKS = 7200
    const val CURRENT_ERA_BLOCK_SUBSIDY_ML = 202.0
    const val BLOCKS_PER_SUBSIDY_ERA = 262_800L

    private val ATOMS_PER_ML_BD = java.math.BigDecimal.valueOf(ATOMS_PER_ML)
    private val POOL_SATURATION_K_BI = java.math.BigInteger.valueOf(POOL_SATURATION_K)
    private val PLEDGE_INFLUENCE_NUM_BI = java.math.BigInteger.valueOf(PLEDGE_INFLUENCE_NUM)
    private val PLEDGE_INFLUENCE_SUM_BI = java.math.BigInteger.valueOf(PLEDGE_INFLUENCE_NUM + PLEDGE_INFLUENCE_DEN)

    private val MAINNET_YEARLY_BLOCK_SUBSIDIES_ML = doubleArrayOf(
        202.0, 151.0, 113.0, 85.0, 64.0, 48.0, 36.0, 27.0, 20.0, 15.0
    )

    fun blockSubsidyMlForHeight(blockHeight: Long): Double {
        if (blockHeight <= 0L) return CURRENT_ERA_BLOCK_SUBSIDY_ML
        val eraIndex = (blockHeight / BLOCKS_PER_SUBSIDY_ERA).toInt()
        if (eraIndex < 0) return CURRENT_ERA_BLOCK_SUBSIDY_ML
        if (eraIndex >= MAINNET_YEARLY_BLOCK_SUBSIDIES_ML.size) return 0.0
        return MAINNET_YEARLY_BLOCK_SUBSIDIES_ML[eraIndex]
    }

    /**
     * Exact Mintlayer Core `consensus/src/pos/effective_pool_balance.rs` pledge-weighted effective
     * pool balance computation in integer atoms (`10^11` atoms = 1 ML):
     *   z = finalSupplyAtoms / 1000
     *   sigma = min(poolBalanceAtoms, z)
     *   s = min(min(pledgeAtoms, poolBalanceAtoms), z)
     *   adjustment = (((sigma * z^2 - (z * sigma - (z - sigma) * s) * s) * a_num) / (a_num + a_den)) / z^2
     *   effective = sigma - adjustment
     */
    fun computeEffectivePoolBalanceAtoms(
        pledgeAtoms: java.math.BigInteger,
        poolBalanceAtoms: java.math.BigInteger,
        finalSupplyAtoms: java.math.BigInteger = MAINNET_FINAL_SUPPLY_ATOMS
    ): java.math.BigInteger {
        if (poolBalanceAtoms <= java.math.BigInteger.ZERO || finalSupplyAtoms <= java.math.BigInteger.ZERO) {
            return java.math.BigInteger.ZERO
        }
        val z = finalSupplyAtoms.divide(POOL_SATURATION_K_BI)
        if (z <= java.math.BigInteger.ZERO) return java.math.BigInteger.ZERO

        val safePledge = pledgeAtoms.max(java.math.BigInteger.ZERO)
        val sigma = poolBalanceAtoms.min(z)
        val s = safePledge.min(poolBalanceAtoms).min(z)
        val zSq = z.multiply(z)
        val term1 = z.subtract(sigma).multiply(s)
        val term2 = z.multiply(sigma).subtract(term1).multiply(s)
        val adjNum = sigma.multiply(zSq).subtract(term2).multiply(PLEDGE_INFLUENCE_NUM_BI)
        val adjustment = adjNum.divide(PLEDGE_INFLUENCE_SUM_BI).divide(zSq)
        return sigma.subtract(adjustment).max(java.math.BigInteger.ZERO)
    }

    private fun mlDoubleToAtoms(ml: Double): java.math.BigInteger {
        if (!ml.isFinite() || ml <= 0.0) return java.math.BigInteger.ZERO
        return java.math.BigDecimal.valueOf(ml)
            .multiply(ATOMS_PER_ML_BD)
            .toBigInteger()
            .max(java.math.BigInteger.ZERO)
    }

    fun computeEffectivePoolBalanceMl(
        operatorPledgeMl: Double,
        totalPoolStakedMl: Double,
        finalSupplyMl: Double = MAINNET_FINAL_SUPPLY_ML
    ): Double {
        if (!totalPoolStakedMl.isFinite() || totalPoolStakedMl <= 0.0) return 0.0
        if (!finalSupplyMl.isFinite() || finalSupplyMl <= 0.0) return 0.0
        val effectiveAtoms = computeEffectivePoolBalanceAtoms(
            pledgeAtoms = mlDoubleToAtoms(operatorPledgeMl),
            poolBalanceAtoms = mlDoubleToAtoms(totalPoolStakedMl),
            finalSupplyAtoms = mlDoubleToAtoms(finalSupplyMl)
        )
        return MintlayerNetwork.atomsBigIntegerToDecimalMl(effectiveAtoms)
    }

    /**
     * Effective PoS staking weight efficiency ratio (`effective_pool_balance / total_pool_balance`)
     * in `[0.0, 1.0]`. Approaches `1.0` when fully pledged at optimal saturation `z` (`599,990.8 ML`)
     * and drops proportionally (`z / totalPoolStakedMl`) once a pool becomes oversaturated.
     */
    fun computeEffectiveYieldEfficiencyRatio(
        operatorPledgeMl: Double,
        totalPoolStakedMl: Double,
        finalSupplyMl: Double = MAINNET_FINAL_SUPPLY_ML
    ): Double {
        if (!totalPoolStakedMl.isFinite() || totalPoolStakedMl <= 0.0) return 0.0
        val effectiveMl = computeEffectivePoolBalanceMl(operatorPledgeMl, totalPoolStakedMl, finalSupplyMl)
        return (effectiveMl / totalPoolStakedMl).coerceIn(0.0, 1.0)
    }

    /**
     * Pledge-weighted PoS pool saturation percentage anchored to Mintlayer Mainnet protocol cap
     * `z = 599,990.8 ML` (`final_supply / k`):
     *  - Below saturation (`<= z`): ratio of current `effective_pool_balance` to this pledge's
     *    maximum `effective_pool_balance` at `z` (smoothly reaching `100.0%` at `z`).
     *  - Above saturation (`> z`): unclamped `(totalPoolStakedMl / z) * 100.0` so oversaturated
     *    pools (`> 100%`) surface true oversaturation consistently with ML-PoolOps.
     */
    fun computePoolSaturationPercent(
        totalPoolStakedMl: Double,
        operatorPledgeMl: Double = 40_000.0
    ): Double {
        if (!totalPoolStakedMl.isFinite() || totalPoolStakedMl <= 0.0) return 0.0
        if (totalPoolStakedMl >= OPTIMAL_POOL_SATURATION_CAP_ML) {
            return (totalPoolStakedMl / OPTIMAL_POOL_SATURATION_CAP_ML) * 100.0
        }
        val safePledge = operatorPledgeMl.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
        val effectiveNow = computeEffectivePoolBalanceMl(safePledge, totalPoolStakedMl)
        val effectiveAtCap = computeEffectivePoolBalanceMl(safePledge, OPTIMAL_POOL_SATURATION_CAP_ML)
        if (effectiveAtCap <= 0.0) {
            return ((totalPoolStakedMl / OPTIMAL_POOL_SATURATION_CAP_ML) * 100.0).coerceAtLeast(0.0)
        }
        return ((effectiveNow / effectiveAtCap) * 100.0).coerceIn(0.0, 100.0)
    }

    /**
     * Mintlayer PoS pool reward split applies `cost_per_block` FIRST out of the block subsidy,
     * and then takes `margin_ratio_per_thousand` from the remaining net block reward:
     *   delegator_share = max(0, (subsidy - cost_per_block) / subsidy) * (1 - margin)
     * When `cost_per_block >= blockSubsidyMl` or `marginPercent >= 100%`, delegators earn 0% APY.
     * When optional [poolTotalStakedMl] is supplied, scales APY by Mintlayer Core's pledge-weighted
     * [computeEffectiveYieldEfficiencyRatio] so oversaturated pools reflect their diluted yield.
     */
    fun computePoolEffectiveApyPercent(
        marginPercent: Double,
        costPerBlockMl: Double,
        isDecommissioned: Boolean = false,
        blockSubsidyMl: Double = CURRENT_ERA_BLOCK_SUBSIDY_ML,
        poolTotalStakedMl: Double? = null,
        operatorPledgeMl: Double? = null
    ): Double {
        if (isDecommissioned) return 0.0
        val subsidy = blockSubsidyMl.takeIf { it.isFinite() && it > 0.0 } ?: return 0.0
        val safeCost = costPerBlockMl.takeIf { it.isFinite() }?.coerceAtLeast(0.0) ?: return 0.0
        if (safeCost >= subsidy) return 0.0
        val safeMargin = marginPercent.takeIf { it.isFinite() }?.coerceIn(0.0, 100.0) ?: 100.0
        if (safeMargin >= 100.0) return 0.0
        val postCostFraction = ((subsidy - safeCost) / subsidy).coerceIn(0.0, 1.0)
        val netDelegatorShare = postCostFraction * (1.0 - (safeMargin / 100.0))
        val efficiencyMultiplier = if (poolTotalStakedMl != null && poolTotalStakedMl.isFinite() && poolTotalStakedMl > 0.0) {
            computeEffectiveYieldEfficiencyRatio(
                operatorPledgeMl = operatorPledgeMl ?: MintlayerNetwork.MIN_POOL_PLEDGE_ML,
                totalPoolStakedMl = poolTotalStakedMl
            )
        } else {
            1.0
        }
        return (GROSS_PROTOCOL_BASE_APY_PCT * netDelegatorShare * efficiencyMultiplier).coerceIn(0.0, 24.0)
    }

    fun resolvePoolStatusLabel(
        operatorPledgeMl: Double,
        marginPercent: Double,
        saturationPercent: Double,
        isDecommissioned: Boolean,
        costPerBlockMl: Double = 0.0,
        blockSubsidyMl: Double = CURRENT_ERA_BLOCK_SUBSIDY_ML
    ): String {
        val subsidy = blockSubsidyMl.takeIf { it.isFinite() && it > 0.0 } ?: CURRENT_ERA_BLOCK_SUBSIDY_ML
        val safeCost = costPerBlockMl.takeIf { it.isFinite() }?.coerceAtLeast(0.0) ?: subsidy
        val safeMargin = marginPercent.takeIf { it.isFinite() }?.coerceIn(0.0, 100.0) ?: 100.0
        val costShareRatio = safeCost / subsidy
        return when {
            isDecommissioned -> "DECOMMISSIONED"
            safeCost >= subsidy || safeMargin >= 100.0 -> "ZERO YIELD"
            costShareRatio >= 0.50 -> "HIGH COST"
            saturationPercent >= 85.0 -> "NEAR SATURATION"
            operatorPledgeMl >= 500_000.0 -> "HIGH PLEDGE"
            safeMargin <= 2.5 && costShareRatio <= 0.15 && saturationPercent < 80.0 -> "OPTIMAL YIELD"
            else -> "ACTIVE POOL"
        }
    }
}

enum class WalletFlowCategory(val displayName: String, val badgeLabel: String) {
    RECEIVED("Received Coins", "RECEIVED"),
    SENT("Sent Coins (External)", "SENT"),
    STAKED("Delegated to Staking Pool", "DELEGATED"),
    UNSTAKED("Withdrawn from Delegation", "WITHDRAWN"),
    INTERNAL_HD_CHANGE("Internal HD UTXO Change", "HD CHANGE")
}

enum class WalletScopeMode(
    val shortLabel: String,
    val titleLabel: String,
    val subtitle: String
) {
    HD_CLUSTER(
        shortLabel = "HD WALLET CLUSTER",
        titleLabel = "HD Wallet Cluster",
        subtitle = "Aggregates verified co-spent derived addresses & PoS delegations"
    ),
    SINGLE_ADDRESS(
        shortLabel = "SINGLE ADDRESS (EXPLORER)",
        titleLabel = "Single Address (Block Explorer)",
        subtitle = "Exact standalone UTXO & delegation stats for this single Bech32m address only"
    )
}

data class Mls01TokenBalance(
    val tokenId: String,
    val symbol: String = "",
    val spendableBalance: Double,
    val lockedBalance: Double = 0.0,
    val totalBalance: Double = spendableBalance + lockedBalance,
    val metadataUri: String = "",
    val iconUrl: String = ""
)

data class HdDerivedAddressInfo(
    val address: String,
    val roleLabel: String,
    val liquidBalanceMl: Double = 0.0,
    val lockedBalanceMl: Double = 0.0,
    val stakedBalanceMl: Double = 0.0,
    val totalReceivedMl: Double = 0.0,
    val totalSentMl: Double = 0.0,
    val txCount: Int = 0,
    val hopDepth: Int = 0,
    val linkedViaAddress: String = "",
    val discoveryDirection: String = "SEED",
    val discoveryTxHash: String = "",
    val utxoVerified: Boolean = false,
    val spendableUtxoCount: Int = 0,
    val lockedUtxoCount: Int = 0,
    val mls01Tokens: List<Mls01TokenBalance> = emptyList()
) {
    val totalControlledMl: Double get() = liquidBalanceMl + lockedBalanceMl + stakedBalanceMl
}

data class WalletCoinFlowEvent(
    val id: String,
    val txHash: String,
    val timestamp: Long,
    val isIncoming: Boolean, // true = Receiving into wallet, false = Sending out of wallet
    val amountMl: Double,
    val totalUsd: Double,
    val counterpartyAddress: String,
    val counterpartyLabel: WalletLabelType,
    val counterpartyName: String,
    val exchange: ExchangeType? = null,
    val flowTitle: String,
    val flowDescription: String,
    val flowCategory: WalletFlowCategory = if (isIncoming) WalletFlowCategory.RECEIVED else WalletFlowCategory.SENT,
    val derivedAddressUsed: String = "",
    val dexOrBridgeVenue: DexAndBridgeVenue? = null,
    val venueDisplayName: String? = dexOrBridgeVenue?.displayName ?: exchange?.displayName,
    val originProofTier: String = "ON_CHAIN_CONFIRMED",
    val confirmedBlockHeight: Long? = null
) {
    val isVerifiedVenueFlow: Boolean
        get() = exchange != null ||
            dexOrBridgeVenue != null ||
            counterpartyLabel == WalletLabelType.EXCHANGE_WALLET ||
            !venueDisplayName.isNullOrBlank()

    fun resolvedVenueBadgeText(): String? {
        return when {
            dexOrBridgeVenue != null -> dexOrBridgeVenue.shortName
            exchange != null -> exchange.displayName
            !venueDisplayName.isNullOrBlank() -> venueDisplayName
            counterpartyLabel == WalletLabelType.EXCHANGE_WALLET -> "CEX Vault"
            else -> null
        }
    }
}

data class WalletSummary(
    val address: String,
    val nickname: String? = null,
    val category: String = "Retail Wallet",
    val walletLabel: WalletLabelType = WalletLabelType.RETAIL,
    val classificationConfidence: Int = 92,
    val classificationReason: String = "Organic transaction intervals and self-custody storage pattern.",
    val estimatedBalance: Double = 0.0,
    val liquidBalanceMl: Double = 0.0,
    val lockedBalanceMl: Double = 0.0,
    val stakedBalanceMl: Double = 0.0,
    val totalControlledMl: Double = 0.0,
    val hasStakedCoins: Boolean = false,
    val delegationCount: Int = 0,
    val delegatedPoolCount: Int = 0,
    val delegations: List<WalletDelegationInfo> = emptyList(),
    val liveFlows: List<WalletCoinFlowEvent> = emptyList(),
    val isHdWalletCluster: Boolean = true,
    val derivedAddressCount: Int = 1,
    val derivedAddresses: List<HdDerivedAddressInfo> = emptyList(),
    val clusterRootAddress: String = "",
    val totalReceivedMl: Double = 0.0,
    val totalSentMl: Double = 0.0,
    val totalStakedHistoricalMl: Double = 0.0,
    val totalUnstakedMl: Double = 0.0,
    val netStakingRewardsMl: Double = (stakedBalanceMl + totalUnstakedMl - totalStakedHistoricalMl).coerceAtLeast(0.0),
    val internalChangeHopsCount: Int = 0,
    val dataSourceLabel: String = "Mintlayer Mainnet Indexer API v2 (/address, /spendable-utxos & /all-utxos)",
    val totalWithdrawnFromExchanges: Double = 0.0,
    val totalDepositedToExchanges: Double = 0.0,
    val tradeCount: Int = 0,
    val withdrawalCount: Int = 0,
    val lastActiveTimestamp: Long = System.currentTimeMillis(),
    val isSaved: Boolean = false,
    val alertEnabled: Boolean = false,
    val associatedExchanges: List<ExchangeType> = emptyList(),
    val associatedVenueLabels: List<String> = emptyList(),
    val notes: String = "",
    val network: NetworkType = NetworkType.MAINNET,
    val isTestnetExcluded: Boolean = false,
    val testnetWarningMessage: String? = null,
    val pollingIntervalSeconds: Int = 15,
    val pollingTierLabel: String = "REAL-TIME (15s)",
    val isAuthoritativeLiveScan: Boolean = false,
    val mls01Tokens: List<Mls01TokenBalance> = emptyList(),
    val spendableUtxoCount: Int = 0,
    val lockedUtxoCount: Int = 0,
    val timelockUtxoCount: Int = 0,
    val htlcUtxoCount: Int = 0,
    val utxoCrossChecked: Boolean = false,
    val utxoZeroAtomDrift: Boolean = true,
    val utxoReconciliationBadge: String = "EXACT UTXO MATCH • 0 ATOM DRIFT",
    val bech32mChecksumValid: Boolean = true,
    val bech32mDiagnosticMessage: String? = null,
    val activeScopeMode: WalletScopeMode = WalletScopeMode.HD_CLUSTER,
    val hasSingleAddressSnapshot: Boolean = false,
    val singleAddressLiquidMl: Double = liquidBalanceMl,
    val singleAddressLockedMl: Double = lockedBalanceMl,
    val singleAddressStakedMl: Double = stakedBalanceMl,
    val singleAddressReceivedMl: Double = totalReceivedMl,
    val singleAddressSentMl: Double = totalSentMl,
    val singleAddressStakedHistoricalMl: Double = totalStakedHistoricalMl,
    val singleAddressUnstakedMl: Double = totalUnstakedMl,
    val singleAddressTxCount: Int = tradeCount,
    val singleAddressSpendableUtxoCount: Int = spendableUtxoCount,
    val singleAddressLockedUtxoCount: Int = lockedUtxoCount,
    val singleAddressTimelockUtxoCount: Int = timelockUtxoCount,
    val singleAddressHtlcUtxoCount: Int = htlcUtxoCount,
    val singleAddressZeroAtomDrift: Boolean = utxoZeroAtomDrift,
    val singleAddressReconciliationBadge: String = utxoReconciliationBadge,
    val singleAddressDelegations: List<WalletDelegationInfo> = delegations,
    val singleAddressFlows: List<WalletCoinFlowEvent> = liveFlows,
    val singleAddressTokens: List<Mls01TokenBalance> = mls01Tokens
)

fun WalletSummary.projectForScope(mode: WalletScopeMode): WalletSummary {
    if (isTestnetExcluded || !hasSingleAddressSnapshot || mode == WalletScopeMode.HD_CLUSTER) {
        return copy(activeScopeMode = WalletScopeMode.HD_CLUSTER)
    }
    val singleTotal = singleAddressLiquidMl + singleAddressLockedMl + singleAddressStakedMl
    val activeDlgs = singleAddressDelegations.count { !it.isHistoricalUnstaked && it.stakedAmountMl > 0.0 }
    val activePools = singleAddressDelegations
        .filter { !it.isHistoricalUnstaked && it.stakedAmountMl > 0.0 }
        .map { it.poolId.lowercase() }
        .filter { it.isNotEmpty() }
        .distinct()
        .size
    val singleRewards = (singleAddressStakedMl + singleAddressUnstakedMl - singleAddressStakedHistoricalMl)
        .coerceAtLeast(0.0)
    val isSelfVault = walletLabel == WalletLabelType.EXCHANGE_WALLET
    val cexIn = singleAddressFlows
        .filter { it.flowCategory == WalletFlowCategory.RECEIVED && (isSelfVault || it.isVerifiedVenueFlow) }
        .sumOf { it.amountMl }
    val cexOut = singleAddressFlows
        .filter { it.flowCategory == WalletFlowCategory.SENT && (isSelfVault || it.isVerifiedVenueFlow) }
        .sumOf { it.amountMl }
    val singleAssocExchanges = singleAddressFlows.mapNotNull { it.exchange }.distinct()
    val singleAssocLabels = singleAddressFlows.mapNotNull { it.resolvedVenueBadgeText() }.distinct()
    val extFlowCount = singleAddressFlows.count {
        it.flowCategory != WalletFlowCategory.INTERNAL_HD_CHANGE
    }
    val singleNode = derivedAddresses.firstOrNull { it.address.equals(address, ignoreCase = true) }
        ?.copy(
            roleLabel = "Single Searched Address",
            liquidBalanceMl = singleAddressLiquidMl,
            lockedBalanceMl = singleAddressLockedMl,
            stakedBalanceMl = singleAddressStakedMl,
            totalReceivedMl = singleAddressReceivedMl,
            totalSentMl = singleAddressSentMl,
            txCount = singleAddressTxCount,
            hopDepth = 0,
            utxoVerified = utxoCrossChecked,
            spendableUtxoCount = singleAddressSpendableUtxoCount,
            lockedUtxoCount = singleAddressLockedUtxoCount,
            mls01Tokens = singleAddressTokens
        )
        ?: HdDerivedAddressInfo(
            address = address,
            roleLabel = "Single Searched Address",
            liquidBalanceMl = singleAddressLiquidMl,
            lockedBalanceMl = singleAddressLockedMl,
            stakedBalanceMl = singleAddressStakedMl,
            totalReceivedMl = singleAddressReceivedMl,
            totalSentMl = singleAddressSentMl,
            txCount = singleAddressTxCount,
            hopDepth = 0,
            utxoVerified = utxoCrossChecked,
            spendableUtxoCount = singleAddressSpendableUtxoCount,
            lockedUtxoCount = singleAddressLockedUtxoCount,
            mls01Tokens = singleAddressTokens
        )
    return copy(
        activeScopeMode = WalletScopeMode.SINGLE_ADDRESS,
        isHdWalletCluster = false,
        derivedAddressCount = 1,
        derivedAddresses = listOf(singleNode),
        estimatedBalance = singleTotal,
        liquidBalanceMl = singleAddressLiquidMl,
        lockedBalanceMl = singleAddressLockedMl,
        stakedBalanceMl = singleAddressStakedMl,
        totalControlledMl = singleTotal,
        hasStakedCoins = singleAddressStakedMl > 0.0,
        delegationCount = activeDlgs,
        delegatedPoolCount = activePools,
        delegations = singleAddressDelegations,
        liveFlows = singleAddressFlows,
        mls01Tokens = singleAddressTokens,
        spendableUtxoCount = singleAddressSpendableUtxoCount,
        lockedUtxoCount = singleAddressLockedUtxoCount,
        timelockUtxoCount = singleAddressTimelockUtxoCount,
        htlcUtxoCount = singleAddressHtlcUtxoCount,
        utxoZeroAtomDrift = singleAddressZeroAtomDrift,
        utxoReconciliationBadge = singleAddressReconciliationBadge,
        totalReceivedMl = singleAddressReceivedMl,
        totalSentMl = singleAddressSentMl,
        totalStakedHistoricalMl = singleAddressStakedHistoricalMl,
        totalUnstakedMl = singleAddressUnstakedMl,
        netStakingRewardsMl = singleRewards,
        internalChangeHopsCount = 0,
        totalWithdrawnFromExchanges = cexIn,
        totalDepositedToExchanges = cexOut,
        associatedExchanges = singleAssocExchanges,
        associatedVenueLabels = singleAssocLabels,
        tradeCount = singleAddressTxCount,
        withdrawalCount = extFlowCount,
        dataSourceLabel = "Mintlayer API v2 Single Address (/address, /spendable-utxos & /all-utxos)"
    )
}

data class DelegationFilterConfig(
    val minAmountMl: Double = 0.0,
    val hideZeroBalance: Boolean = false
) {
    val isActive: Boolean
        get() = minAmountMl > 0.0 || hideZeroBalance

    fun describeActiveRule(): String {
        return when {
            minAmountMl > 0.0 -> {
                val formatted = if (minAmountMl % 1.0 == 0.0) {
                    String.format(java.util.Locale.US, "%,.0f", minAmountMl)
                } else {
                    String.format(java.util.Locale.US, "%,.2f", minAmountMl)
                }
                "< $formatted ML"
            }
            hideZeroBalance -> "0 ML Withdrawn"
            else -> "None"
        }
    }
}

data class FilteredWalletDelegationProjection(
    val filterConfig: DelegationFilterConfig,
    val visibleDelegations: List<WalletDelegationInfo>,
    val hiddenDelegations: List<WalletDelegationInfo>,
    val hiddenDelegationsCount: Int,
    val activeVisibleDelegationCount: Int,
    val withdrawnVisibleDelegationCount: Int,
    val visiblePoolCount: Int,
    val filteredDerivedAddresses: List<HdDerivedAddressInfo>,
    val filteredLiveFlows: List<WalletCoinFlowEvent>
)

fun WalletSummary.projectForDelegationFilter(
    config: DelegationFilterConfig
): FilteredWalletDelegationProjection {
    if (!config.isActive || delegations.isEmpty()) {
        val activeCount = if (delegations.isNotEmpty()) {
            delegations.count { !it.isHistoricalUnstaked && it.stakedAmountMl > 0.0 }
        } else {
            delegationCount
        }
        val withdrawnCount = delegations.count { it.isHistoricalUnstaked || it.stakedAmountMl <= 0.0 }
        return FilteredWalletDelegationProjection(
            filterConfig = config,
            visibleDelegations = delegations,
            hiddenDelegations = emptyList(),
            hiddenDelegationsCount = 0,
            activeVisibleDelegationCount = activeCount,
            withdrawnVisibleDelegationCount = withdrawnCount,
            visiblePoolCount = delegatedPoolCount,
            filteredDerivedAddresses = derivedAddresses,
            filteredLiveFlows = liveFlows
        )
    }

    val visible = delegations.filter { dlg ->
        if (dlg.isPoolOperatorPledge) {
            val nonZeroOk = !config.hideZeroBalance || (!dlg.isHistoricalUnstaked && dlg.stakedAmountMl > 0.0)
            nonZeroOk && dlg.stakedAmountMl >= config.minAmountMl
        } else {
            val isZeroOrWithdrawn = dlg.isHistoricalUnstaked || dlg.stakedAmountMl <= 0.0
            if (isZeroOrWithdrawn) {
                false
            } else {
                dlg.stakedAmountMl >= config.minAmountMl
            }
        }
    }

    val visibleIdentitySet = visible.toSet()
    val hidden = delegations.filter { it !in visibleIdentitySet }
    val hiddenIds = hidden
        .map { it.delegationId.trim().lowercase() }
        .filter { it.isNotEmpty() }
        .toSet()

    val filteredDerived = if (hidden.isEmpty() || derivedAddresses.isEmpty()) {
        derivedAddresses
    } else {
        derivedAddresses.filterNot { node ->
            val isSeedNode = node.hopDepth == 0 || node.discoveryDirection.equals("SEED", ignoreCase = true)
            val hasLiquidOrLocked = node.liquidBalanceMl > 0.0 || node.lockedBalanceMl > 0.0
            val hasAboveThresholdStake = node.stakedBalanceMl > 0.0 &&
                (config.minAmountMl <= 0.0 || node.stakedBalanceMl >= config.minAmountMl)

            if (isSeedNode || hasLiquidOrLocked || hasAboveThresholdStake) {
                false
            } else {
                val lowerRole = node.roleLabel.lowercase()
                val matchesHiddenIdInRole = hiddenIds.any { id -> lowerRole.contains(id) }
                val isSpendDestOfHiddenOnly = hidden.any {
                    it.spendDestination.equals(node.address, ignoreCase = true)
                } && visible.none {
                    it.spendDestination.equals(node.address, ignoreCase = true)
                } && (
                    node.roleLabel.contains("Delegation", ignoreCase = true) ||
                        node.roleLabel.contains("Spend", ignoreCase = true) ||
                        node.discoveryDirection.contains("STAKING", ignoreCase = true)
                    )
                matchesHiddenIdInRole || isSpendDestOfHiddenOnly
            }
        }
    }

    val filteredFlows = if (hiddenIds.isEmpty() && config.minAmountMl <= 0.0) {
        liveFlows
    } else {
        liveFlows.filterNot { flow ->
            val lowerId = flow.id.lowercase()
            val lowerCounterparty = flow.counterpartyAddress.trim().lowercase()
            val lowerDesc = flow.flowDescription.lowercase()

            val matchesStakeId = lowerId.startsWith("wdlg_stake_") &&
                lowerId.removePrefix("wdlg_stake_") in hiddenIds
            val matchesRewardId = lowerId.startsWith("wdlg_reward_") &&
                lowerId.removePrefix("wdlg_reward_") in hiddenIds
            val matchesCounterparty = lowerCounterparty in hiddenIds
            val matchesDescHiddenId = hiddenIds.any { id -> id.length >= 8 && lowerDesc.contains(id) }
            val isBelowThresholdDelegationFlow = flow.flowCategory == WalletFlowCategory.STAKED &&
                config.minAmountMl > 0.0 &&
                flow.amountMl < config.minAmountMl &&
                !lowerCounterparty.startsWith("mpool") &&
                !lowerCounterparty.startsWith("mpo1")

            matchesStakeId || matchesRewardId || matchesCounterparty || matchesDescHiddenId || isBelowThresholdDelegationFlow
        }
    }

    val activeVisibleCount = visible.count { !it.isHistoricalUnstaked && it.stakedAmountMl > 0.0 }
    val withdrawnVisibleCount = visible.count { it.isHistoricalUnstaked || it.stakedAmountMl <= 0.0 }
    val visiblePools = visible
        .filter { !it.isHistoricalUnstaked && it.stakedAmountMl > 0.0 }
        .map { it.poolId.trim().lowercase() }
        .filter { it.isNotEmpty() }
        .distinct()
        .size

    return FilteredWalletDelegationProjection(
        filterConfig = config,
        visibleDelegations = visible,
        hiddenDelegations = hidden,
        hiddenDelegationsCount = hidden.size,
        activeVisibleDelegationCount = activeVisibleCount,
        withdrawnVisibleDelegationCount = withdrawnVisibleCount,
        visiblePoolCount = visiblePools,
        filteredDerivedAddresses = filteredDerived,
        filteredLiveFlows = filteredFlows
    )
}

enum class SupplyBaselineMode(val label: String, val shortSubtitle: String) {
    ON_CHAIN_SUPPLY("ON-CHAIN SUPPLY", "Mintlayer API v2 Full Circulating"),
    UNSTAKED_FLOAT("UNSTAKED FLOAT", "Mintlayer API v2 Liquid Ex-Staked")
}

data class MarketOverview(
    val price: Double = 0.005,
    val change24h: Double = 0.0,
    val volume24hUsd: Double = 0.0,
    val marketCapUsd: Double = 1_999_977.45,
    val circulatingSupplyMl: Double = 399_995_490.0,
    val totalSupplyMl: Double = 400_000_000.0,
    val premintedSupplyMl: Double = 400_000_000.0,
    val maxSupplyMl: Double = 600_000_000.0,
    val stakedSupplyMl: Double = 0.0,
    val burnedSupplyMl: Double = 4_510.0,
    val exchangeLiquidSupplyMl: Double = 0.0,
    val dexLockedSupplyMl: Double = 0.0,
    val evmBridgedLiquidityUsd: Double = 0.0,
    val evmBridgedVolume24hUsd: Double = 0.0,
    val activeEvmBridgePoolsCount: Int = 0,
    val pendingMempoolTxCount: Int = 0,
    val latestBlockHeight: Long = 0L,
    val latestBlockId: String = "",
    val activeStakingPools: Int = 0,
    val minPoolPledgeMl: Double = 40_000.0,
    val activeDexOrders: Int = 0,
    val indexerSynced: Boolean = false,
    val high24h: Double = 0.0,
    val low24h: Double = 0.0,
    val totalExchangeInflow24h: Double = 0.0,
    val totalExchangeOutflow24h: Double = 0.0,
    val netOutflow24h: Double = 0.0,
    val retailVolumeSharePercent: Double = 100.0,
    val exchangeInternalSharePercent: Double = 0.0,
    val network: NetworkType = NetworkType.MAINNET,
    val sparklinePoints: List<Double> = emptyList(),
    val lastTelemetrySyncTimestampMs: Long = 0L,
    val telemetryTickCount: Long = 0L,
    val btcPriceUsd: Double = 0.0,
    val btcChange24h: Double = 0.0
) {
    val mlPerBtc: Double
        get() = if (btcPriceUsd > 0.0 && price > 0.000001) btcPriceUsd / price else 0.0

    val btcPerMl: Double
        get() = if (btcPriceUsd > 0.0 && price > 0.0) price / btcPriceUsd else 0.0
    val unstakedFloatSupplyMl: Double
        get() = (circulatingSupplyMl - stakedSupplyMl).coerceAtLeast(1.0)

    val stakedSupplyRatioPercent: Double
        get() = if (circulatingSupplyMl > 0.0) {
            ((stakedSupplyMl / circulatingSupplyMl) * 100.0).coerceIn(0.0, 100.0)
        } else {
            0.0
        }

    /**
     * Net post-November 1, 2026 Mainnet supply delta relative to genesis premint (circulating - preminted).
     * Negative indicates net burn/unmigrated reduction; positive reflects PoS block-reward issuance above burns.
     */
    val postMigrationSupplyDeltaMl: Double
        get() = circulatingSupplyMl - premintedSupplyMl

    val postMigrationSupplyDeltaPercent: Double
        get() = if (premintedSupplyMl > 0.0) {
            ((circulatingSupplyMl - premintedSupplyMl) / premintedSupplyMl) * 100.0
        } else {
            0.0
        }

    fun effectiveSupplyMl(mode: SupplyBaselineMode): Double = when (mode) {
        SupplyBaselineMode.ON_CHAIN_SUPPLY -> circulatingSupplyMl
        SupplyBaselineMode.UNSTAKED_FLOAT -> unstakedFloatSupplyMl
    }

    fun effectiveMarketCapUsd(mode: SupplyBaselineMode): Double =
        price * effectiveSupplyMl(mode)
}

enum class ApiEndpointId(
    val displayName: String,
    val roleSubtitle: String,
    val isCoreMarketFeed: Boolean,
    val defaultExpectedCadenceMs: Long
) {
    MINTLAYER_MAINNET_API(
        displayName = "Mintlayer Mainnet API v2",
        roleSubtitle = "Chain tip, blocks, supply & UTXO indexer",
        isCoreMarketFeed = true,
        defaultExpectedCadenceMs = 3_000L
    ),
    MINTLAYER_DEX_HTLC(
        displayName = "Native DEX & HTLC Orders",
        roleSubtitle = "Protocol mordr1 orders & BTC-ML HTLC book",
        isCoreMarketFeed = true,
        defaultExpectedCadenceMs = 12_000L
    ),
    MINTLAYER_MEMPOOL_STREAM(
        displayName = "Mintlayer Mempool SSE",
        roleSubtitle = "Real-time /api/v2/stream tx_seen & blocks",
        isCoreMarketFeed = true,
        defaultExpectedCadenceMs = 30_000L
    ),
    COINGECKO(
        displayName = "CoinGecko USD Oracle",
        roleSubtitle = "Lightweight USD valuation oracle",
        isCoreMarketFeed = false,
        defaultExpectedCadenceMs = 45_000L
    )
}

enum class ApiHealthStatus(val badgeText: String) {
    LIVE("LIVE"),
    SLOW("SLOW"),
    STALE("STALE"),
    WAITING("SYNCING"),
    PAUSED("PAUSED")
}

data class ApiEndpointHeartbeat(
    val endpoint: ApiEndpointId,
    val lastLatencyMs: Long = 0L,
    val lastSuccessTimestampMs: Long = 0L,
    val lastAttemptTimestampMs: Long = 0L,
    val isLastAttemptSuccessful: Boolean = false,
    val expectedCadenceMs: Long = endpoint.defaultExpectedCadenceMs,
    val statusNote: String = endpoint.roleSubtitle
) {
    fun resolveStatus(nowMs: Long, isStreaming: Boolean): ApiHealthStatus {
        if (!isStreaming) return ApiHealthStatus.PAUSED
        if (lastAttemptTimestampMs <= 0L) return ApiHealthStatus.WAITING

        val staleCeilingMs = if (endpoint.isCoreMarketFeed) {
            maxOf(expectedCadenceMs * 4L, 45_000L)
        } else {
            maxOf(expectedCadenceMs * 3L, 180_000L)
        }
        val ageSinceSuccessMs = if (lastSuccessTimestampMs > 0L) {
            (nowMs - lastSuccessTimestampMs).coerceAtLeast(0L)
        } else {
            Long.MAX_VALUE
        }

        return when {
            lastSuccessTimestampMs <= 0L -> ApiHealthStatus.STALE
            ageSinceSuccessMs > staleCeilingMs -> ApiHealthStatus.STALE
            !isLastAttemptSuccessful && ageSinceSuccessMs > maxOf(expectedCadenceMs * 2L, 20_000L) -> ApiHealthStatus.STALE
            lastLatencyMs > 900L || !isLastAttemptSuccessful || ageSinceSuccessMs > maxOf(expectedCadenceMs * 2L + 4_000L, 20_000L) -> ApiHealthStatus.SLOW
            else -> ApiHealthStatus.LIVE
        }
    }
}

data class TelemetryHeartbeatState(
    val tickCount: Long = 0L,
    val lastSyncTimestampMs: Long = 0L,
    val activeCadenceMs: Long = 3_000L,
    val isFastForegroundMode: Boolean = true,
    val activeDexCadenceMs: Long = 12_000L,
    val isSwapRadarFocused: Boolean = false,
    val activeCexVenuesCount: Int = 0,
    val indexerSynced: Boolean = false,
    val latestBlockHeight: Long = 0L,
    val lastCexTickerSyncMs: Long = 0L,
    val lastCoinStatsSyncMs: Long = 0L,
    val lastDexOrdersSyncMs: Long = 0L,
    val lastCoinGeckoSyncMs: Long = 0L,
    val endpointHeartbeats: List<ApiEndpointHeartbeat> = ApiEndpointId.entries.map {
        ApiEndpointHeartbeat(endpoint = it)
    },
    val avgApiLatencyMs: Long = 0L,
    val apiLatencyHistoryMs: List<Long> = emptyList(),
    val isPingSweepInProgress: Boolean = false
) {
    val cadenceBadgeLabel: String
        get() = "${(activeCadenceMs / 1_000L).coerceAtLeast(1L)}s"

    val dexCadenceBadgeLabel: String
        get() = "${(activeDexCadenceMs / 1_000L).coerceAtLeast(1L)}s"

    fun staleOrOfflineCoreFeeds(nowMs: Long, isStreaming: Boolean): List<ApiEndpointHeartbeat> {
        if (!isStreaming) return emptyList()
        return endpointHeartbeats.filter {
            it.endpoint.isCoreMarketFeed && it.resolveStatus(nowMs, isStreaming) == ApiHealthStatus.STALE
        }
    }

    fun slowEndpoints(nowMs: Long, isStreaming: Boolean): List<ApiEndpointHeartbeat> {
        if (!isStreaming) return emptyList()
        return endpointHeartbeats.filter {
            it.resolveStatus(nowMs, isStreaming) == ApiHealthStatus.SLOW
        }
    }

    fun healthyEndpointCount(nowMs: Long, isStreaming: Boolean): Int {
        if (!isStreaming) return 0
        return endpointHeartbeats.count {
            val s = it.resolveStatus(nowMs, isStreaming)
            s == ApiHealthStatus.LIVE || s == ApiHealthStatus.SLOW
        }
    }

    fun overallHealthStatus(
        nowMs: Long,
        isStreaming: Boolean,
        uiLatencyMs: Long = 0L
    ): ApiHealthStatus {
        if (!isStreaming) return ApiHealthStatus.PAUSED
        val statuses = endpointHeartbeats.map { it to it.resolveStatus(nowMs, isStreaming) }
        if (statuses.all { it.second == ApiHealthStatus.WAITING }) {
            return ApiHealthStatus.WAITING
        }
        val coreStatuses = statuses.filter { it.first.endpoint.isCoreMarketFeed }
        val staleCoreCount = coreStatuses.count { it.second == ApiHealthStatus.STALE }
        val liveCoreCount = coreStatuses.count { it.second == ApiHealthStatus.LIVE || it.second == ApiHealthStatus.SLOW }
        val mainnetStatus = statuses.firstOrNull { it.first.endpoint == ApiEndpointId.MINTLAYER_MAINNET_API }?.second

        return when {
            mainnetStatus == ApiHealthStatus.STALE || staleCoreCount >= 3 || (liveCoreCount == 0 && staleCoreCount > 0) -> ApiHealthStatus.STALE
            staleCoreCount > 0 || statuses.any { it.second == ApiHealthStatus.SLOW } || uiLatencyMs >= 250L || avgApiLatencyMs > 900L -> ApiHealthStatus.SLOW
            else -> ApiHealthStatus.LIVE
        }
    }
}

data class WalletStakingStatusStats(
    val totalControlledMl: Double,
    val liquidBalanceMl: Double,
    val stakedBalanceMl: Double,
    val maturityLockedMl: Double,
    val maturityLockedUsd: Double,
    val stakedRatioPercent: Double,
    val liquidRatioPercent: Double,
    val lockedRatioPercent: Double,
    val effectiveNetApyPercent: Double,
    val estimatedDailyYieldMl: Double,
    val estimatedDailyYieldUsd: Double,
    val estimatedMonthlyYieldMl: Double,
    val estimatedMonthlyYieldUsd: Double,
    val estimatedAnnualYieldMl: Double,
    val estimatedAnnualYieldUsd: Double,
    val activeDelegationCount: Int,
    val operatorPledgeCount: Int,
    val withdrawnDelegationCount: Int,
    val activePoolsCount: Int,
    val decommissionedActiveDelegationCount: Int,
    val nearSaturationDelegationCount: Int,
    val avgPoolMarginPercent: Double,
    val avgPoolSaturationPercent: Double,
    val lifetimeDelegatedMl: Double,
    val lifetimeWithdrawnMl: Double,
    val isInMaturityCooldown: Boolean,
    val maturityCooldownBlocks: Int = MintlayerStakingMath.MATURITY_LOCK_COOLDOWN_BLOCKS,
    val stakingPostureBadge: String
)

fun WalletSummary.computeStakingStatusStats(spotPriceUsd: Double): WalletStakingStatusStats {
    val safePrice = spotPriceUsd.coerceAtLeast(0.0)
    val effectiveControlled = maxOf(
        totalControlledMl,
        liquidBalanceMl + lockedBalanceMl + stakedBalanceMl
    ).coerceAtLeast(0.0)

    val stakedPct = if (effectiveControlled > 0.0) {
        ((stakedBalanceMl / effectiveControlled) * 100.0).coerceIn(0.0, 100.0)
    } else {
        0.0
    }
    val liquidPct = if (effectiveControlled > 0.0) {
        ((liquidBalanceMl / effectiveControlled) * 100.0).coerceIn(0.0, 100.0)
    } else {
        0.0
    }
    val lockedPct = if (effectiveControlled > 0.0) {
        ((lockedBalanceMl / effectiveControlled) * 100.0).coerceIn(0.0, 100.0)
    } else {
        0.0
    }

    val activeDelegations = delegations.filter { !it.isHistoricalUnstaked && it.stakedAmountMl > 0.0 }
    val withdrawnDelegations = delegations.filter { it.isHistoricalUnstaked || it.stakedAmountMl <= 0.0 }
    val sumActiveDelegatedMl = activeDelegations.sumOf { it.stakedAmountMl }

    val weightedNetApyPct = when {
        activeDelegations.isNotEmpty() && sumActiveDelegatedMl > 0.0 -> {
            val weightedSum = activeDelegations.sumOf { dlg ->
                val dlgApy = if (dlg.isPoolDecommissioned) {
                    0.0
                } else if (dlg.poolEffectiveApyPercent > 0.0) {
                    dlg.poolEffectiveApyPercent
                } else {
                    MintlayerStakingMath.computePoolEffectiveApyPercent(
                        marginPercent = dlg.poolMarginPercent,
                        costPerBlockMl = dlg.poolCostPerBlockMl,
                        isDecommissioned = false
                    )
                }
                dlg.stakedAmountMl * dlgApy
            }
            (weightedSum / sumActiveDelegatedMl).coerceIn(0.0, 24.0)
        }
        stakedBalanceMl > 0.0 -> 18.5
        else -> 0.0
    }

    val annualMl = stakedBalanceMl * (weightedNetApyPct / 100.0)
    val monthlyMl = annualMl / 12.0
    val dailyMl = annualMl / 365.0

    val resolvedActiveCount = if (delegations.isNotEmpty()) activeDelegations.size else delegationCount
    val resolvedPoolsCount = if (activeDelegations.isNotEmpty()) {
        activeDelegations.map { it.poolId.trim().lowercase() }.filter { it.isNotEmpty() }.distinct().size
    } else {
        delegatedPoolCount
    }
    val decommissionedActiveCount = activeDelegations.count { it.isPoolDecommissioned }
    val nearSatActiveCount = activeDelegations.count { it.poolSaturationPercent >= 85.0 }
    val avgMargin = if (activeDelegations.isNotEmpty()) {
        activeDelegations.map { it.poolMarginPercent }.average()
    } else {
        0.0
    }
    val avgSat = if (activeDelegations.isNotEmpty()) {
        activeDelegations.map { it.poolSaturationPercent }.average()
    } else {
        0.0
    }

    val lifetimeDelegated = maxOf(
        totalStakedHistoricalMl,
        stakedBalanceMl,
        delegations.sumOf { maxOf(it.historicalStakedMl, it.stakedAmountMl) }
    )
    val lifetimeWithdrawn = maxOf(
        totalUnstakedMl,
        delegations.sumOf { it.historicalUnstakedMl }
    )

    val posture = when {
        decommissionedActiveCount > 0 -> "ACTION NEEDED • POOL DECOMMISSIONED"
        stakedPct >= 75.0 -> "HIGH-CONVICTION STAKER"
        stakedBalanceMl > 0.0 && lockedBalanceMl > 0.0 -> "EARNING POS + MATURITY COOLDOWN"
        stakedBalanceMl > 0.0 -> "EARNING POS REWARDS"
        lockedBalanceMl > 0.0 -> "MATURITY LOCK COOLDOWN"
        withdrawnDelegations.isNotEmpty() -> "WITHDRAWN DELEGATOR (0 ACTIVE)"
        else -> "100% LIQUID • UNSTAKED"
    }

    return WalletStakingStatusStats(
        totalControlledMl = effectiveControlled,
        liquidBalanceMl = liquidBalanceMl,
        stakedBalanceMl = stakedBalanceMl,
        maturityLockedMl = lockedBalanceMl,
        maturityLockedUsd = lockedBalanceMl * safePrice,
        stakedRatioPercent = stakedPct,
        liquidRatioPercent = liquidPct,
        lockedRatioPercent = lockedPct,
        effectiveNetApyPercent = weightedNetApyPct,
        estimatedDailyYieldMl = dailyMl,
        estimatedDailyYieldUsd = dailyMl * safePrice,
        estimatedMonthlyYieldMl = monthlyMl,
        estimatedMonthlyYieldUsd = monthlyMl * safePrice,
        estimatedAnnualYieldMl = annualMl,
        estimatedAnnualYieldUsd = annualMl * safePrice,
        activeDelegationCount = resolvedActiveCount,
        operatorPledgeCount = activeDelegations.count { it.isPoolOperatorPledge },
        withdrawnDelegationCount = withdrawnDelegations.size,
        activePoolsCount = resolvedPoolsCount,
        decommissionedActiveDelegationCount = decommissionedActiveCount,
        nearSaturationDelegationCount = nearSatActiveCount,
        avgPoolMarginPercent = avgMargin,
        avgPoolSaturationPercent = avgSat,
        lifetimeDelegatedMl = lifetimeDelegated,
        lifetimeWithdrawnMl = lifetimeWithdrawn,
        isInMaturityCooldown = lockedBalanceMl > 0.0,
        maturityCooldownBlocks = MintlayerStakingMath.MATURITY_LOCK_COOLDOWN_BLOCKS,
        stakingPostureBadge = posture
    )
}

data class NetworkStakingStatusStats(
    val stakedSupplyMl: Double,
    val stakedSupplyUsd: Double,
    val circulatingSupplyMl: Double,
    val totalSupplyMl: Double,
    val stakedShareOfCirculatingPercent: Double,
    val stakedShareOfTotalSupplyPercent: Double,
    val activeStakingPoolsCount: Int,
    val minPoolPledgeMl: Double,
    val networkAvgEffectiveApyPercent: Double,
    val avgPoolSaturationPercent: Double,
    val latestBlockHeight: Long
)

fun MarketOverview.computeNetworkStakingStats(
    pools: List<StakingPoolLeaderboardEntry> = emptyList()
): NetworkStakingStatusStats {
    val circShare = if (circulatingSupplyMl > 0.0) {
        ((stakedSupplyMl / circulatingSupplyMl) * 100.0).coerceIn(0.0, 100.0)
    } else {
        0.0
    }
    val totalShare = if (totalSupplyMl > 0.0) {
        ((stakedSupplyMl / totalSupplyMl) * 100.0).coerceIn(0.0, 100.0)
    } else {
        0.0
    }
    val avgApy = if (pools.isNotEmpty()) {
        pools.filter { !it.isDecommissioned }.map { it.effectiveApyPercent }.takeIf { it.isNotEmpty() }?.average() ?: 0.0
    } else {
        0.0
    }
    val avgSaturation = if (pools.isNotEmpty()) {
        pools.filter { !it.isDecommissioned }.map { it.saturationPercent }.takeIf { it.isNotEmpty() }?.average() ?: 0.0
    } else {
        0.0
    }
    return NetworkStakingStatusStats(
        stakedSupplyMl = stakedSupplyMl,
        stakedSupplyUsd = stakedSupplyMl * price.coerceAtLeast(0.0),
        circulatingSupplyMl = circulatingSupplyMl,
        totalSupplyMl = totalSupplyMl,
        stakedShareOfCirculatingPercent = circShare,
        stakedShareOfTotalSupplyPercent = totalShare,
        activeStakingPoolsCount = activeStakingPools,
        minPoolPledgeMl = minPoolPledgeMl,
        networkAvgEffectiveApyPercent = avgApy,
        avgPoolSaturationPercent = avgSaturation,
        latestBlockHeight = latestBlockHeight
    )
}

enum class AlertTransactionType(
    val displayName: String,
    val shortTag: String,
    val description: String,
    val colorHex: Long
) {
    SENDING_TO_EXCHANGE(
        displayName = "Outbound Liquidity & Bridge Transfer",
        shortTag = "OUTBOUND FLOW",
        description = "Tracked wallet sends ML coins into a DEX order escrow, bridge vault, or outbound liquidity router",
        colorHex = 0xFFFF3366
    ),
    WITHDRAWING_FROM_EXCHANGE(
        displayName = "Inbound Self-Custody Receipt",
        shortTag = "SELF-CUSTODY IN",
        description = "Tracked wallet receives ML coins from a DEX fill, bridge settlement, or staking maturity release into Bech32m self-custody",
        colorHex = 0xFF00E5FF
    ),
    BUYING_COINS(
        displayName = "Buying ML Coins (Native DEX Buy Fill)",
        shortTag = "DEX BUY",
        description = "Tracked wallet executes a BUY fill on Mintlayer Native DEX (mordr1) or BTC-ML HTLC atomic swap",
        colorHex = 0xFF00E676
    ),
    SELLING_COINS(
        displayName = "Selling ML Coins (Native DEX Sell Fill)",
        shortTag = "DEX SELL",
        description = "Tracked wallet executes a SELL fill on Mintlayer Native DEX (mordr1) or BTC-ML HTLC atomic swap",
        colorHex = 0xFFFF3366
    ),
    STAKING_OR_DELEGATION(
        displayName = "Staking Pool & Delegation Activity (mpool1 / mdelg1)",
        shortTag = "DELEGATION / POOL",
        description = "Tracked wallet delegates ML via a Delegation ID (mdelg1), creates a Staking Pool pledge (mpool1), or withdraws from a delegation",
        colorHex = 0xFFFFC107
    ),
    WALLET_TO_WALLET_TRANSFER(
        displayName = "Peer-to-Peer Wallet Transfer (Send / Receive ML)",
        shortTag = "P2P TRANSFER",
        description = "Direct UTXO coin transfer sent to or received from another Mainnet mtc1/ml1 wallet",
        colorHex = 0xFF00E5FF
    ),
    HTLC_ATOMIC_SWAP(
        displayName = "HTLC Atomic Swap & On-Chain Order Settlement",
        shortTag = "ATOMIC SWAP",
        description = "Native Bitcoin/ML Hash Time-Locked Contract (HTLC) or protocol on-chain order (mordr1) settlement",
        colorHex = 0xFF00E676
    ),
    VOLUME_THRESHOLD_EXCEEDED(
        displayName = "Transaction Volume Threshold Exceeded (Volume Spike)",
        shortTag = "VOL THRESHOLD",
        description = "Triggered when single-transaction or rolling Mintlayer Mainnet transaction volume exceeds your user-defined ML threshold",
        colorHex = 0xFFFFEA00
    ),
    NEW_EXCHANGE_LISTING(
        displayName = "New On-Chain DEX / Bridge Market Discovered",
        shortTag = "NEW DEX PAIR",
        description = "Triggered automatically when the on-chain scanner verifies a new Mintlayer native DEX (mordr1) pair or EVM Bridge liquidity pool for ML",
        colorHex = 0xFFFFD54F
    )
}

enum class VolumeThresholdMode(
    val displayName: String,
    val shortLabel: String,
    val description: String
) {
    SINGLE_TX_VOLUME(
        displayName = "Single Transaction Volume (ML)",
        shortLabel = "Single Tx (ML)",
        description = "Alerts whenever any individual Mainnet trade or withdrawal exceeds your ML threshold"
    ),
    ROLLING_5M_VOLUME(
        displayName = "Rolling 5-Min Network Volume (ML)",
        shortLabel = "5m Rolling (ML)",
        description = "Alerts whenever cumulative 5-minute Mainnet transaction volume exceeds your ML threshold"
    ),
    CUMULATIVE_24H_VOLUME(
        displayName = "24H Mainnet Volume (ML)",
        shortLabel = "24H Total (ML)",
        description = "Alerts whenever 24-hour total Mintlayer transaction volume exceeds your ML threshold"
    )
}

enum class CardDisplayMode(
    val displayName: String,
    val shortLabel: String,
    val subtitle: String
) {
    COMPACT(
        displayName = "Compact (Dense)",
        shortLabel = "COMPACT",
        subtitle = "Dense card padding & tighter vertical gaps to fit more cards on screen"
    ),
    RELAXED(
        displayName = "Relaxed (Spacious)",
        shortLabel = "RELAXED",
        subtitle = "Spacious card padding & generous vertical gaps between cards and sections"
    )
}

enum class Bech32mDisplayMode(
    val displayName: String,
    val shortLabel: String,
    val pillLabel: String,
    val subtitle: String
) {
    FULL(
        displayName = "Full Bech32m Address",
        shortLabel = "FULL",
        pillLabel = "BECH32M: FULL",
        subtitle = "Shows complete unbroken Bech32m identifiers (mtc1, mpool1, mdelg1) with zero shortening"
    ),
    COMPACT(
        displayName = "Compact Prefix + Tail",
        shortLabel = "COMPACT",
        pillLabel = "BECH32M: COMPACT",
        subtitle = "Shows full HRP prefix + first 6 payload chars + ··· + last 6 checksum chars (Copy still copies full raw ID)"
    )
}

private val KNOWN_BECH32M_HRPS = listOf(
    "mvrfpk1",
    "mpool1",
    "mdelg1",
    "mmltk1",
    "mordr1",
    "tmpo1",
    "tmdlg1",
    "mpkc1",
    "mshc1",
    "mptc1",
    "mmls1",
    "mvrf1",
    "mdlg1",
    "mtc1",
    "mpo1",
    "mtr1",
    "mor1",
    "tmt1",
    "tml1",
    "bc1q",
    "bc1p",
    "tb1q",
    "ml1"
)

private val EMBEDDED_BECH32M_REGEX = Regex(
    "\\b(?:mvrfpk1|mpool1|mdelg1|mmltk1|mordr1|tmpo1|tmdlg1|mpkc1|mshc1|mptc1|mmls1|mvrf1|mdlg1|mtc1|mpo1|mtr1|mor1|tmt1|tml1|bc1q|bc1p|tb1q|ml1)[a-zA-Z0-9]{15,}\\b"
)

/**
 * Formats a Mintlayer or Bitcoin Bech32/Bech32m identifier according to the user's [Bech32mDisplayMode].
 * - [Bech32mDisplayMode.FULL]: Returns [raw] completely unchanged.
 * - [Bech32mDisplayMode.COMPACT]: Preserves the full HRP prefix (e.g. `mtc1`, `mpool1`, `mdelg1`),
 *   the first 6 payload characters, `···`, and the final 6 checksum characters.
 */
fun formatBech32mIdentifier(raw: String, mode: Bech32mDisplayMode): String {
    if (mode == Bech32mDisplayMode.FULL) return raw
    val clean = raw.trim()
    if (clean.isEmpty() || clean.contains(' ')) return raw
    val matchedHrp = KNOWN_BECH32M_HRPS.firstOrNull { clean.startsWith(it, ignoreCase = true) }
        ?: return raw
    if (clean.length <= matchedHrp.length + 14) return raw
    val prefixAndHead = clean.substring(0, matchedHrp.length + 6)
    val tail = clean.takeLast(6)
    return "$prefixAndHead···$tail"
}

/**
 * Formats any embedded Bech32m identifiers inside a descriptive sentence (such as role labels or flow descriptions)
 * when [Bech32mDisplayMode.COMPACT] is active, while returning [text] unchanged in [Bech32mDisplayMode.FULL].
 */
fun formatEmbeddedBech32mInText(text: String, mode: Bech32mDisplayMode): String {
    if (mode == Bech32mDisplayMode.FULL || text.isEmpty()) return text
    return EMBEDDED_BECH32M_REGEX.replace(text) { match ->
        formatBech32mIdentifier(match.value, mode)
    }
}

enum class VisualThemeStyleGroup(val displayLabel: String) {
    SYSTEM("System"),
    GLOSSY_ENAMEL("Glossy"),
    LIQUID_GLASS("Glass"),
    JEWEL_PRISM("Jewel"),
    OLED_CHROME("Chrome")
}

enum class AppVisualTheme(
    val displayName: String,
    val shortTag: String,
    val aestheticTagline: String,
    val description: String,
    val shapeSummary: String,
    val fontSummary: String,
    val isLight: Boolean,
    val styleGroup: VisualThemeStyleGroup = VisualThemeStyleGroup.GLOSSY_ENAMEL,
    val followsSystemDarkLight: Boolean = false
) {
    // ==================== 1 SYSTEM DYNAMIC 3D GLASS THEME ====================
    SYSTEM_AUTO(
        displayName = "Dynamic Icon Glass",
        shortTag = "SYSTEM",
        aestheticTagline = "Auto OS Dark/Light • 3D Material Glass",
        description = "Adapts automatically to your Android Dark or Light mode and wallpaper palette with 3D liquid-glass refraction, raised ledges, and sunken wells.",
        shapeSummary = "10dp 3D Bevel • Auto Glass Ledge",
        fontSummary = "Sora + Plus Jakarta Sans",
        isLight = false,
        styleGroup = VisualThemeStyleGroup.SYSTEM,
        followsSystemDarkLight = true
    ),

    // ==================== 13 GLOSSY ENAMEL 3D THEMES (2 LIGHT + 11 DARK) ====================
    PEARL_PORCELAIN_GLOSS(
        displayName = "Pearl Porcelain Gloss",
        shortTag = "PEARL",
        aestheticTagline = "Daylight Pearl Enamel & Ultramarine Shine",
        description = "Lacquered pearl-white 3D beveled slabs with a bright overhead gloss arc, raised physical bottom ledge, sunken inner wells, and ultramarine accents.",
        shapeSummary = "11dp 3D Bevel • 9dp Enamel Ledge",
        fontSummary = "Outfit + Plus Jakarta Sans",
        isLight = true,
        styleGroup = VisualThemeStyleGroup.GLOSSY_ENAMEL
    ),
    MINT_MILK_ENAMEL(
        displayName = "Mint Milk Enamel",
        shortTag = "MILK",
        aestheticTagline = "Glazed Mint Cream & Deep Emerald Dome",
        description = "Smooth mint-cream glazed enamel surfaces crowned with bright white specular arcs, raised 3D thickness ledges, sunken wells, and crisp emerald ink.",
        shapeSummary = "10dp 3D Bevel • 9dp Enamel Ledge",
        fontSummary = "Sora + Plus Jakarta Sans",
        isLight = true,
        styleGroup = VisualThemeStyleGroup.GLOSSY_ENAMEL
    ),
    MINT_ENAMEL_ICON(
        displayName = "Mint Enamel Icon",
        shortTag = "ICON",
        aestheticTagline = "Lacquered Mint-Obsidian & Candy Emerald Shine",
        description = "Sculpted dark mint-obsidian 3D beveled modules with a strong top gloss highlight, glowing Mintlayer emerald crest, and raised bottom ledge.",
        shapeSummary = "11dp 3D Bevel • 10dp Enamel Ledge",
        fontSummary = "Outfit + JetBrains Mono",
        isLight = false,
        styleGroup = VisualThemeStyleGroup.GLOSSY_ENAMEL
    ),
    OBSIDIAN_CANDY_EMERALD(
        displayName = "Obsidian Candy Emerald",
        shortTag = "CANDY",
        aestheticTagline = "Wet-Look Black Jade & Mint Candy Dome",
        description = "Deep black-jade candy shell finish with convex 3D rounded bevel highlights, sunken inner data wells, and Space Grotesk + JetBrains Mono.",
        shapeSummary = "10dp 3D Bevel • 10dp Candy Ledge",
        fontSummary = "Space Grotesk + JetBrains Mono",
        isLight = false,
        styleGroup = VisualThemeStyleGroup.GLOSSY_ENAMEL
    ),
    COBALT_LACQUER_DOME(
        displayName = "Cobalt Lacquer Dome",
        shortTag = "COBALT",
        aestheticTagline = "Royal Cobalt Enamel & Electric Sky Arc",
        description = "Multi-coat royal cobalt lacquer with a bright 3D rounded top bevel, luminous sky-blue rim catchlights, and bold raised bottom thickness.",
        shapeSummary = "11dp 3D Bevel • 12dp Enamel Ledge",
        fontSummary = "Sora + Plus Jakarta Sans",
        isLight = false,
        styleGroup = VisualThemeStyleGroup.GLOSSY_ENAMEL
    ),
    CRIMSON_SUPERCAR_GLOSS(
        displayName = "Crimson Supercar Gloss",
        shortTag = "RACING",
        aestheticTagline = "Showroom Scarlet Clearcoat & Rose Shine",
        description = "Automotive wet-gloss dark crimson enamel with razor-sharp top-half specular highlights, rose-red 3D rounded bevels, and sunken data wells.",
        shapeSummary = "10dp 3D Bevel • 10dp Clearcoat",
        fontSummary = "Syne + IBM Plex Mono",
        isLight = false,
        styleGroup = VisualThemeStyleGroup.GLOSSY_ENAMEL
    ),
    MIDNIGHT_SAPPHIRE_GEL(
        displayName = "Midnight Sapphire Gel",
        shortTag = "GEL",
        aestheticTagline = "Plush Deep-Sapphire Gel & Cyan Lens Dome",
        description = "Deep-navy gel-cast 12dp 3D beveled slabs featuring a luminous convex gloss reflection, raised physical ledges, and Chakra Petch + Sora.",
        shapeSummary = "12dp 3D Bevel • 12dp Gel Ledge",
        fontSummary = "Chakra Petch + Sora",
        isLight = false,
        styleGroup = VisualThemeStyleGroup.GLOSSY_ENAMEL
    ),
    AMBER_RESIN_CAPSULE(
        displayName = "Amber Resin Capsule",
        shortTag = "RESIN",
        aestheticTagline = "Cast Honey-Amber Resin & Molten Gold Arc",
        description = "Warm dark-amber cast resin modules with golden 3D rounded bevel highlights, deep espresso thickness ledges, and Chakra Petch + Space Grotesk.",
        shapeSummary = "10dp 3D Bevel • 9dp Resin Ledge",
        fontSummary = "Chakra Petch + Space Grotesk",
        isLight = false,
        styleGroup = VisualThemeStyleGroup.GLOSSY_ENAMEL
    ),
    ULTRAVIOLET_VINYL(
        displayName = "Ultraviolet Vinyl",
        shortTag = "VINYL",
        aestheticTagline = "Glossy Cosmic Violet Vinyl & Orchid Shine",
        description = "High-shine cosmic plum vinyl finish with sculpted 3D rounded bevels, bright ultraviolet top catchlights, sunken wells, and Syne + Sora.",
        shapeSummary = "11dp 3D Bevel • 10dp Vinyl Ledge",
        fontSummary = "Syne + Sora",
        isLight = false,
        styleGroup = VisualThemeStyleGroup.GLOSSY_ENAMEL
    ),
    JADE_CERAMIC_GLOSS(
        displayName = "Jade Ceramic Gloss",
        shortTag = "JADE",
        aestheticTagline = "Kiln-Glazed Malachite & Mint Gold Rim",
        description = "Kiln-fired dark malachite ceramic glaze with glossy 3D rounded bevels, raised bottom thickness lips, and Lora + JetBrains Mono.",
        shapeSummary = "8dp 3D Bevel • 9dp Ceramic Ledge",
        fontSummary = "Lora + JetBrains Mono",
        isLight = false,
        styleGroup = VisualThemeStyleGroup.GLOSSY_ENAMEL
    ),
    TITANIUM_GLOSS_SHELL(
        displayName = "Titanium Gloss Shell",
        shortTag = "TITAN",
        aestheticTagline = "Clear-Coated Gunmetal & Ice Cyan Bevel",
        description = "Polished clear-coat dark titanium housings with crisp 3D rounded bevel highlights, raised physical ledges, and Space Grotesk + Roboto Mono.",
        shapeSummary = "8dp 3D Bevel • 9dp Alloy Ledge",
        fontSummary = "Space Grotesk + Roboto Mono",
        isLight = false,
        styleGroup = VisualThemeStyleGroup.GLOSSY_ENAMEL
    ),
    CHERRY_ESPRESSO_GLAZE(
        displayName = "Cherry Espresso Glaze",
        shortTag = "GLAZE",
        aestheticTagline = "Dark Cherry Mocha Enamel & Copper Shine",
        description = "Rich espresso-mahogany glazed enamel accented with burnished copper 3D rounded bevels, raised ledges, and Lora + Plus Jakarta Sans.",
        shapeSummary = "10dp 3D Bevel • 9dp Glaze Ledge",
        fontSummary = "Lora + Plus Jakarta Sans",
        isLight = false,
        styleGroup = VisualThemeStyleGroup.GLOSSY_ENAMEL
    ),
    CYBER_LIME_ENAMEL(
        displayName = "Cyber Lime Enamel",
        shortTag = "VOLT",
        aestheticTagline = "Stealth Onyx-Olive Lacquer & Volt Lime Dome",
        description = "High-contrast dark onyx-olive enamel crowned by electric volt-lime 3D rounded bevels, strong top gloss, and Chakra Petch + IBM Plex Mono.",
        shapeSummary = "8dp 3D Bevel • 9dp Volt Ledge",
        fontSummary = "Chakra Petch + IBM Plex Mono",
        isLight = false,
        styleGroup = VisualThemeStyleGroup.GLOSSY_ENAMEL
    ),

    // ==================== 13 LIQUID GLASS 3D THEMES (2 LIGHT + 11 DARK) ====================
    DIAMOND_ICE_CRYSTAL(
        displayName = "Diamond Ice Crystal",
        shortTag = "ICE",
        aestheticTagline = "Daylight Frosted Ice Glass & Glacier Blue",
        description = "Crisp daylight ice-crystal panels with diagonal liquid-glass light refraction, 3D rounded bevel catchlights, and sunken frost wells.",
        shapeSummary = "11dp 3D Glass • 9dp Ice Ledge",
        fontSummary = "Plus Jakarta Sans",
        isLight = true,
        styleGroup = VisualThemeStyleGroup.LIQUID_GLASS
    ),
    CLOUD_FROSTED_ALABASTER(
        displayName = "Cloud Frosted Alabaster",
        shortTag = "CLOUD",
        aestheticTagline = "Soft Sky-Frosted Glass & Deep Ocean Teal",
        description = "Airy frosted-alabaster glass layers with diagonal luminous sheen bands, raised 3D glass thickness ledges, and Outfit + Sora clarity.",
        shapeSummary = "10dp 3D Glass • 9dp Frost Ledge",
        fontSummary = "Outfit + Sora",
        isLight = true,
        styleGroup = VisualThemeStyleGroup.LIQUID_GLASS
    ),
    ARCTIC_LIQUID_GLASS(
        displayName = "Arctic Liquid Glass",
        shortTag = "ARCTIC",
        aestheticTagline = "Polar Midnight Glass & Borealis Cyan Streak",
        description = "Sub-zero midnight frosted glass with strong diagonal refraction streaks, glowing cyan 3D rounded bevels, and Sora + Plus Jakarta Sans.",
        shapeSummary = "11dp 3D Glass • 10dp Frost Ledge",
        fontSummary = "Sora + Plus Jakarta Sans",
        isLight = false,
        styleGroup = VisualThemeStyleGroup.LIQUID_GLASS
    ),
    ABYSSAL_SEA_GLASS(
        displayName = "Abyssal Sea Glass",
        shortTag = "ABYSS",
        aestheticTagline = "Deep Ocean Tinted Glass & Bioluminescent Aqua",
        description = "Tumbled deep-trench sea glass with luminous aqua refraction, sculpted 3D rounded glass bevels, sunken wells, and Outfit + JetBrains Mono.",
        shapeSummary = "10dp 3D Glass • 10dp Sea Ledge",
        fontSummary = "Outfit + JetBrains Mono",
        isLight = false,
        styleGroup = VisualThemeStyleGroup.LIQUID_GLASS
    ),
    AURORA_BOREALIS_PANE(
        displayName = "Aurora Borealis Pane",
        shortTag = "AURORA",
        aestheticTagline = "Dual-Glow Midnight Pane & Emerald-Violet Frost",
        description = "12dp liquid-glass slabs bathed in emerald and aurora-violet 3D bevel refraction with diagonal light streaks and Sora + Plus Jakarta Sans.",
        shapeSummary = "12dp 3D Glass • 12dp Aurora Ledge",
        fontSummary = "Sora + Plus Jakarta Sans",
        isLight = false,
        styleGroup = VisualThemeStyleGroup.LIQUID_GLASS
    ),
    SMOKED_QUARTZ_LENS(
        displayName = "Smoked Quartz Lens",
        shortTag = "QUARTZ",
        aestheticTagline = "Smoked Charcoal Optical Glass & Ice Rim",
        description = "Precision smoked-quartz optical glass with diagonal lens flare streaks, silver-blue 3D rounded bevels, and Space Grotesk + JetBrains Mono.",
        shapeSummary = "8dp 3D Glass • 9dp Quartz Ledge",
        fontSummary = "Space Grotesk + JetBrains Mono",
        isLight = false,
        styleGroup = VisualThemeStyleGroup.LIQUID_GLASS
    ),
    NEBULA_FROSTED_VIOLET(
        displayName = "Nebula Frosted Violet",
        shortTag = "NEBULA",
        aestheticTagline = "Starlight Plum Frosted Glass & Iris Glow",
        description = "Deep-space plum frosted glass featuring diagonal prismatic light bands, raised 3D lavender-cyan bevels, and Outfit + Sora.",
        shapeSummary = "11dp 3D Glass • 10dp Nebula Ledge",
        fontSummary = "Outfit + Sora",
        isLight = false,
        styleGroup = VisualThemeStyleGroup.LIQUID_GLASS
    ),
    GLACIAL_CYAN_DEW(
        displayName = "Glacial Cyan Dew",
        shortTag = "DEW",
        aestheticTagline = "Dew-Lit Slate Glass & Cherenkov Cyan",
        description = "Cool glacial-slate liquid glass with bright top specular arcs, diagonal frost streaks, sunken inner boxes, and Plus Jakarta Sans + Roboto Mono.",
        shapeSummary = "10dp 3D Glass • 9dp Dew Ledge",
        fontSummary = "Plus Jakarta Sans + Roboto Mono",
        isLight = false,
        styleGroup = VisualThemeStyleGroup.LIQUID_GLASS
    ),
    FOREST_MIST_GLASS(
        displayName = "Forest Mist Glass",
        shortTag = "MIST",
        aestheticTagline = "Rain-Washed Pine Glass & Mint Dew Rim",
        description = "Botanical dark-pine frosted glass with rain-mist diagonal refraction, bright mint-emerald 3D rounded bevels, and Lora + JetBrains Mono.",
        shapeSummary = "10dp 3D Glass • 9dp Mist Ledge",
        fontSummary = "Lora + JetBrains Mono",
        isLight = false,
        styleGroup = VisualThemeStyleGroup.LIQUID_GLASS
    ),
    BORDEAUX_WINE_CRYSTAL(
        displayName = "Bordeaux Wine Crystal",
        shortTag = "WINE",
        aestheticTagline = "Decanter Burgundy Crystal & Rose-Gold Rim",
        description = "Cut burgundy crystal glass with diagonal decanter light reflections, warm rose-champagne 3D bevels, and Lora + Plus Jakarta Sans.",
        shapeSummary = "11dp 3D Glass • 10dp Wine Ledge",
        fontSummary = "Lora + Plus Jakarta Sans",
        isLight = false,
        styleGroup = VisualThemeStyleGroup.LIQUID_GLASS
    ),
    RAINDROP_SLATE_GLASS(
        displayName = "Raindrop Slate Glass",
        shortTag = "RAIN",
        aestheticTagline = "Storm-Lit Indigo Glass & Periwinkle Streak",
        description = "Evening rain-slate glass panels with crisp diagonal refraction highlights, raised 3D periwinkle bevels, and Space Grotesk + Sora.",
        shapeSummary = "8dp 3D Glass • 9dp Slate Ledge",
        fontSummary = "Space Grotesk + Sora",
        isLight = false,
        styleGroup = VisualThemeStyleGroup.LIQUID_GLASS
    ),
    STARLIGHT_INDIGO_VAPOR(
        displayName = "Starlight Indigo Vapor",
        shortTag = "VAPOR",
        aestheticTagline = "Midnight Indigo Vapor Glass & Celestial Gold",
        description = "Translucent midnight-indigo glass crowned by starlight gold and cyan 3D rounded bevels, raised bottom ledges, and Syne + Plus Jakarta Sans.",
        shapeSummary = "11dp 3D Glass • 10dp Vapor Ledge",
        fontSummary = "Syne + Plus Jakarta Sans",
        isLight = false,
        styleGroup = VisualThemeStyleGroup.LIQUID_GLASS
    ),
    HORIZON_TEAL_FROST(
        displayName = "Horizon Teal Frost",
        shortTag = "TEAL",
        aestheticTagline = "Pelagic Petrol Glass & Aquamarine Refraction",
        description = "Deep horizon-teal frosted glass with bright aquamarine diagonal refraction bands, 3D bottom thickness ledges, and Chakra Petch + Sora.",
        shapeSummary = "10dp 3D Glass • 9dp Teal Ledge",
        fontSummary = "Chakra Petch + Sora",
        isLight = false,
        styleGroup = VisualThemeStyleGroup.LIQUID_GLASS
    ),

    // ==================== 7 JEWEL PRISM 3D THEMES (1 LIGHT + 6 DARK) ====================
    ROSE_OPAL_CRYSTAL(
        displayName = "Rose Opal Crystal",
        shortTag = "OPAL",
        aestheticTagline = "Blush Iridescent Opal & Berry-Sapphire Prism",
        description = "Luminous daylight blush-opal 3D beveled slabs with dual-tone berry and sapphire prism catchlights, sunken wells, and Outfit + Plus Jakarta Sans.",
        shapeSummary = "11dp 3D Jewel • 9dp Opal Ledge",
        fontSummary = "Outfit + Plus Jakarta Sans",
        isLight = true,
        styleGroup = VisualThemeStyleGroup.JEWEL_PRISM
    ),
    RUBY_FACET_ICON(
        displayName = "Ruby Facet Icon",
        shortTag = "RUBY",
        aestheticTagline = "Gem-Cut Deep Ruby & Coral-Gold Prism",
        description = "Faceted dark-ruby 3D beveled modules combining strong top candy gloss with dual crimson-and-gold prism ledges and Syne + Space Grotesk.",
        shapeSummary = "11dp 3D Jewel • 12dp Ruby Ledge",
        fontSummary = "Syne + Space Grotesk",
        isLight = false,
        styleGroup = VisualThemeStyleGroup.JEWEL_PRISM
    ),
    AMETHYST_GEODE_GLOSS(
        displayName = "Amethyst Geode Gloss",
        shortTag = "GEODE",
        aestheticTagline = "Royal Amethyst Crystal & Magenta-Aqua Rim",
        description = "Crystalline 12dp amethyst geode 3D beveled panels with dual magenta-and-turquoise chromatic ledges, sunken wells, and Chakra Petch + Sora.",
        shapeSummary = "12dp 3D Jewel • 12dp Geode Ledge",
        fontSummary = "Chakra Petch + Sora",
        isLight = false,
        styleGroup = VisualThemeStyleGroup.JEWEL_PRISM
    ),
    TOURMALINE_LAGOON(
        displayName = "Tourmaline Lagoon",
        shortTag = "LAGOON",
        aestheticTagline = "Paraiba Tourmaline Jewel & Neon Mint-Cyan",
        description = "Vibrant Paraiba lagoon-emerald jewel finish with strong 3D top gloss, dual cyan-emerald rounded bevels, and Outfit + JetBrains Mono.",
        shapeSummary = "11dp 3D Jewel • 10dp Lagoon Ledge",
        fontSummary = "Outfit + JetBrains Mono",
        isLight = false,
        styleGroup = VisualThemeStyleGroup.JEWEL_PRISM
    ),
    TOPAZ_SOLAR_GEM(
        displayName = "Topaz Solar Gem",
        shortTag = "TOPAZ",
        aestheticTagline = "Imperial Sunset Topaz & Molten Amber Facet",
        description = "Sculpted dark-topaz jewel modules lit by solar-gold top reflections, fiery amber-coral 3D rounded bevels, and Syne + Roboto Mono.",
        shapeSummary = "10dp 3D Jewel • 10dp Topaz Ledge",
        fontSummary = "Syne + Roboto Mono",
        isLight = false,
        styleGroup = VisualThemeStyleGroup.JEWEL_PRISM
    ),
    TANZANITE_ION_PRISM(
        displayName = "Tanzanite Ion Prism",
        shortTag = "ION",
        aestheticTagline = "Electric Blue-Violet Gem & Cyan Ion Bevel",
        description = "High-voltage tanzanite indigo gem surfaces with dual electric-blue and violet 3D prism bevels, sunken wells, and Space Grotesk + IBM Plex Mono.",
        shapeSummary = "11dp 3D Jewel • 12dp Ion Ledge",
        fontSummary = "Space Grotesk + IBM Plex Mono",
        isLight = false,
        styleGroup = VisualThemeStyleGroup.JEWEL_PRISM
    ),
    DRAGONFRUIT_NEON_GEM(
        displayName = "Dragonfruit Neon Gem",
        shortTag = "NEON",
        aestheticTagline = "Outrun Magenta Jewel & Electric Mint Prism",
        description = "12dp neon dragonfruit-violet 3D beveled finish pairing hot-pink top specular arcs with cyber-mint prism ledges and Chakra Petch + Space Grotesk.",
        shapeSummary = "12dp 3D Jewel • 12dp Neon Ledge",
        fontSummary = "Chakra Petch + Space Grotesk",
        isLight = false,
        styleGroup = VisualThemeStyleGroup.JEWEL_PRISM
    ),

    // ==================== 6 OLED 3D CHROME & MIRROR GLASS THEMES (1 LIGHT + 5 DARK) ====================
    SOLAR_QUARTZ_CHROME(
        displayName = "Solar Quartz Chrome",
        shortTag = "SOLAR",
        aestheticTagline = "Sunlit Ivory Quartz & Cobalt-Gold Chrome Rim",
        description = "Warm sunlit quartz glass framed by polished cobalt-and-gold 3D rounded chrome bevels, raised ledges, and Lora + Sora.",
        shapeSummary = "8dp 3D Chrome • 8dp Quartz Ledge",
        fontSummary = "Lora + Sora",
        isLight = true,
        styleGroup = VisualThemeStyleGroup.OLED_CHROME
    ),
    OLED_MINT_CHROME(
        displayName = "OLED Mint Chrome",
        shortTag = "OLED",
        aestheticTagline = "True #000000 AMOLED Glass & 3D Mint Chrome",
        description = "True #000000 pitch-black AMOLED mirror glass crowned by razor-bright 3D Mintlayer emerald chrome bevels, raised ledges, and JetBrains Mono.",
        shapeSummary = "10dp 3D Chrome • Mint OLED Ledge",
        fontSummary = "JetBrains Mono",
        isLight = false,
        styleGroup = VisualThemeStyleGroup.OLED_CHROME
    ),
    OLED_INFRARED_GLASS(
        displayName = "OLED Infrared Glass",
        shortTag = "NVG",
        aestheticTagline = "True #000000 Night-Ops Glass & Laser Red Rim",
        description = "True #000000 AMOLED dark-adaptation mirror glass with 3D laser-crimson rounded bevels, sunken obsidian wells, and Roboto Mono.",
        shapeSummary = "8dp 3D Chrome • Laser OLED Ledge",
        fontSummary = "Roboto Mono",
        isLight = false,
        styleGroup = VisualThemeStyleGroup.OLED_CHROME
    ),
    OLED_LIQUID_GOLD(
        displayName = "OLED Liquid Gold",
        shortTag = "GOLD",
        aestheticTagline = "True #000000 Bullion Glass & 24K Gold Chrome",
        description = "True #000000 obsidian mirror glass accented with 24-karat liquid-gold 3D rounded bevels, raised bullion keycaps, and Syne + IBM Plex Mono.",
        shapeSummary = "10dp 3D Chrome • 24K Gold Ledge",
        fontSummary = "Syne + IBM Plex Mono",
        isLight = false,
        styleGroup = VisualThemeStyleGroup.OLED_CHROME
    ),
    OLED_CYBER_SAPPHIRE(
        displayName = "OLED Cyber Sapphire",
        shortTag = "CYBER",
        aestheticTagline = "True #000000 Mirror Glass & Ice-Blue Chrome",
        description = "True #000000 pitch-black glass modules with anodized ice-sapphire 3D rounded chrome bevels, refractive keycaps, and Space Grotesk + JetBrains Mono.",
        shapeSummary = "10dp 3D Chrome • Ice Chrome Ledge",
        fontSummary = "Space Grotesk + JetBrains Mono",
        isLight = false,
        styleGroup = VisualThemeStyleGroup.OLED_CHROME
    ),
    OLED_PLATINUM_MERCURY(
        displayName = "OLED Platinum Mercury",
        shortTag = "MERC",
        aestheticTagline = "True #000000 Liquid Mercury & Silver-Mint Rim",
        description = "True #000000 pitch-black core wrapped in liquid-mercury silver 3D rounded bevels, raised chrome ledges, and IBM Plex Mono precision.",
        shapeSummary = "8dp 3D Chrome • Mercury Ledge",
        fontSummary = "IBM Plex Mono",
        isLight = false,
        styleGroup = VisualThemeStyleGroup.OLED_CHROME
    )
}

data class NotificationPreferences(
    val phoneNotificationsEnabled: Boolean = true,
    val trackedWalletsOnly: Boolean = true,
    val minAmountMlThreshold: Double = 0.0,
    val volumeThresholdEnabled: Boolean = true,
    val volumeThresholdMl: Double = 50_000.0,
    val volumeThresholdMode: VolumeThresholdMode = VolumeThresholdMode.SINGLE_TX_VOLUME,
    val enabledTransactionTypes: Set<AlertTransactionType> = AlertTransactionType.entries.toSet(),
    val soundAndVibrate: Boolean = true,
    val cardDisplayMode: CardDisplayMode = CardDisplayMode.RELAXED,
    val priceAlertEnabled: Boolean = false,
    val priceTargetHighUsd: Double = 0.050,
    val priceTargetLowUsd: Double = 0.015,
    val primaryWalletAddress: String = "",
    val smartRefreshEnabled: Boolean = true,
    val bech32mDisplayMode: Bech32mDisplayMode = Bech32mDisplayMode.FULL,
    val walletScopeMode: WalletScopeMode = WalletScopeMode.HD_CLUSTER,
    val floatingMenuXFraction: Float = DEFAULT_FLOATING_MENU_X_FRACTION,
    val floatingMenuYFraction: Float = DEFAULT_FLOATING_MENU_Y_FRACTION,
    val visualTheme: AppVisualTheme = AppVisualTheme.OLED_MINT_CHROME
) {
    companion object {
        const val DEFAULT_FLOATING_MENU_X_FRACTION: Float = 0.96f
        const val DEFAULT_FLOATING_MENU_Y_FRACTION: Float = 0.14f
    }
}

data class SurveillanceAlert(
    val id: String,
    val timestamp: Long,
    val title: String,
    val message: String,
    val walletAddress: String,
    val walletLabel: WalletLabelType = WalletLabelType.RETAIL,
    val amountMl: Double,
    val totalUsd: Double = 0.0,
    val exchange: ExchangeType? = null,
    val isWithdrawal: Boolean,
    val isSavedWallet: Boolean = false,
    val isSearchedWallet: Boolean = false,
    val transactionType: AlertTransactionType = if (isWithdrawal) AlertTransactionType.WITHDRAWING_FROM_EXCHANGE else AlertTransactionType.BUYING_COINS,
    val counterpartyAddress: String? = null,
    val network: NetworkType = NetworkType.MAINNET
)

data class FilterCriteria(
    val selectedExchange: ExchangeType? = null, // null = all
    val selectedVenueId: String? = null, // canonical ID for core or dynamic discovered CEX/DEX venue
    val selectedDexBridgeVenue: DexAndBridgeVenue? = null, // null = all DEXs & Bridges
    val selectedWalletLabel: WalletLabelType? = null, // null = all
    val minAmountMl: Double = 0.0,
    val minAmountUsd: Double = 0.0,
    val flowTypeFilter: FlowType? = null,
    val tradeTypeFilter: TradeType? = null,
    val sideBySideBuysAndSells: Boolean = false,
    val onlySavedWallets: Boolean = false,
    val searchQuery: String = "",
    val mainnetOnly: Boolean = true
)

enum class RoadmapMilestoneStatus(val label: String, val badgeHex: Long) {
    COMPLETED("COMPLETED", 0xFF00E676),
    IN_PROGRESS("IN PROGRESS", 0xFF00E5FF),
    UPCOMING("UPCOMING", 0xFFFFB300)
}

data class RoadmapMilestone(
    val id: String,
    val phaseTag: String,
    val title: String,
    val subtitle: String,
    val status: RoadmapMilestoneStatus,
    val progressPercent: Int,
    val keyDeliverables: List<String>,
    val sourceUrl: String,
    val releaseTag: String? = null,
    val lastUpdatedLabel: String = "VERIFIED LIVE"
)

data class CoreGitCommitItem(
    val sha: String,
    val message: String,
    val authorName: String,
    val dateLabel: String,
    val subsystemTag: String,
    val commitUrl: String
)

data class CoreReleaseHistoryItem(
    val tag: String,
    val title: String,
    val dateLabel: String,
    val isLatest: Boolean = false,
    val changelogPoints: List<String>,
    val releaseUrl: String
)

data class CoreSubsystemProgress(
    val id: String,
    val name: String,
    val subsystemTag: String,
    val progressPercent: Int,
    val statusSummary: String
)

data class CoreDevelopmentItem(
    val id: String,
    val prNumber: String,
    val title: String,
    val statusTag: String,
    val subsystemTag: String,
    val authorHandle: String,
    val updatedLabel: String,
    val summary: String,
    val url: String,
    val progressPercent: Int = 85,
    val pipelineStageLabel: String = "STAGE 3/4 • QA REVIEW"
)

data class CoreNodeReleaseInfo(
    val latestReleaseTag: String,
    val releaseTitle: String,
    val publishedDateLabel: String,
    val latestCommitHash: String,
    val latestCommitMessage: String,
    val releaseNotesSummary: String,
    val githubReleaseUrl: String = "https://github.com/mintlayer/mintlayer-core/releases",
    val officialRoadmapUrl: String = "https://github.com/mintlayer",
    val lastSyncedTimestamp: Long = System.currentTimeMillis(),
    val isLiveSynced: Boolean = true,
    val currentMilestoneTitle: String = "v1.5.0 RBB Lab Atlas MWS, Connect SDK & ZK-Thunder Mainnet",
    val milestoneProgressPercent: Int = 88,
    val milestoneStageIndex: Int = 2, // 0: CORE DEV, 1: QA AUDIT, 2: TESTNET RC, 3: MAINNET
    val milestoneStageLabel: String = "STAGE 3/4 • RBB LAB RC & FINAL QA",
    val mergedPrCount: Int = 21,
    val totalMilestonePrCount: Int = 24,
    val subsystemProgress: List<CoreSubsystemProgress> = emptyList(),
    val recentCommits: List<CoreGitCommitItem> = emptyList(),
    val releaseHistory: List<CoreReleaseHistoryItem> = emptyList(),
    val activeDevelopments: List<CoreDevelopmentItem> = emptyList()
)

data class TeamSocialPost(
    val id: String,
    val dateLabel: String,
    val content: String,
    val postUrl: String,
    val tagLabel: String,
    val isPinned: Boolean = false,
    val threadReplies: List<String> = emptyList(),
    val metricsSummary: String = "VERIFIED X DISPATCH • MAINNET"
)

data class FoundingTeamMemberProfile(
    val id: String,
    val name: String,
    val roleTitle: String,
    val badgeTag: String,
    val xHandle: String,
    val xProfileUrl: String,
    val githubHandle: String? = null,
    val githubUrl: String? = null,
    val websiteUrl: String? = null,
    val bioSummary: String,
    val focusAreas: List<String>,
    val recentPosts: List<TeamSocialPost>,
    val hasMoreArchivePosts: Boolean = true,
    val lastSyncedLabel: String = "LIVE IN-APP STREAM"
)

data class AtomicSwapOrder(
    val id: String,
    val orderIdBech32: String,
    val direction: String, // e.g., "GOLD → ML", "ML → GOLD", "HTLC ESCROW (ML)"
    val mlAmount: Double,
    val btcAmount: Double = 0.0,
    val impliedMlUsdPrice: Double = 0.0,
    val cexSpreadBps: Int = 0,
    val fillPercent: Int = 0,
    val htlcState: String,
    val makerWallet: String,
    val makerLabel: WalletLabelType = WalletLabelType.RETAIL,
    val btcHtlcScriptAddress: String = "",
    val timelockBlocksRemaining: Int = 0,
    val guardrailLine: String = "",
    val timestamp: Long = System.currentTimeMillis(),
    // Protocol-accurate On-Chain DEX Order (mordr1) & Real HTLC UTXO fields
    val giveAssetSymbol: String = "ML",
    val giveTokenId: String = "",
    val giveAmount: Double = 0.0,
    val initiallyGivenAmount: Double = 0.0,
    val askAssetSymbol: String = "ML",
    val askTokenId: String = "",
    val askAmount: Double = 0.0,
    val initiallyAskedAmount: Double = 0.0,
    val lockedMlAmount: Double = 0.0,
    val askedMlAmount: Double = 0.0,
    val counterTokenSymbol: String = "",
    val counterTokenId: String = "",
    val counterTokenDecimals: Int = 11,
    val counterTokenAmount: Double = 0.0,
    val fillProgressPercent: Double = fillPercent.toDouble(),
    val impliedMlPerToken: Double = 0.0,
    val impliedTokenUsdPrice: Double = 0.0,
    val isRealHtlcContract: Boolean = false,
    val htlcSecretHash: String = "",
    val htlcSpendDestination: String = "",
    val htlcRefundDestination: String = "",
    val htlcTimelockSummary: String = "",
    val giveIconUrl: String = "",
    val askIconUrl: String = "",
    val counterTokenIconUrl: String = "",
    val dexOrBridgeVenue: DexAndBridgeVenue = if (isRealHtlcContract) {
        DexAndBridgeVenue.RIOSWAP_HTLC
    } else {
        DexAndBridgeVenue.NATIVE_DEX
    },
    val giveTokenDecimals: Int = if (giveTokenId.isBlank()) 11 else counterTokenDecimals,
    val askTokenDecimals: Int = if (askTokenId.isBlank()) 11 else counterTokenDecimals
)

data class StakingPoolLeaderboardEntry(
    val rank: Int,
    val poolId: String,
    val poolName: String,
    val operatorAddress: String,
    val totalStakedMl: Double,
    val operatorPledgeMl: Double,
    val marginPercent: Double,
    val effectiveApyPercent: Double,
    val saturationPercent: Double,
    val delegatorCount: Int? = null,
    val statusLabel: String,
    val costPerBlockMl: Double = 0.0,
    val delegatedBalanceMl: Double = (totalStakedMl - operatorPledgeMl).coerceAtLeast(0.0),
    val vrfPublicKey: String = "",
    val decommissionDestination: String = operatorAddress,
    val isDecommissioned: Boolean = statusLabel == "DECOMMISSIONED"
)

data class PoolDelegatorItem(
    val delegationId: String,
    val spendDestination: String,
    val stakedAmountMl: Double,
    val poolSharePercent: Double
)

enum class PoolFilterStatus(val shortLabel: String) {
    ALL("ALL POOLS"),
    ACTIVE("ACTIVE"),
    OPTIMAL_YIELD("OPTIMAL YIELD"),
    HIGH_PLEDGE("HIGH PLEDGE"),
    NEAR_SATURATION("NEAR SAT"),
    DECOMMISSIONED("DECOMMISSIONED")
}

enum class PoolSortOption(val shortLabel: String) {
    NET_APY("NET APY"),
    TOTAL_STAKE("TOTAL STAKE"),
    OPERATOR_PLEDGE("PLEDGE"),
    LOWEST_MARGIN("LOW MARGIN"),
    LOWEST_COST_PER_BLOCK("LOW COST/BLK"),
    LOWEST_SATURATION("LOW SAT"),
    MOST_DELEGATORS("DELEGATORS")
}

data class PoolAdvancedFilterCriteria(
    val maxMarginPercent: Double? = null,
    val maxCostPerBlockMl: Double? = null,
    val minOperatorPledgeMl: Double? = null,
    val maxSaturationPercent: Double? = null,
    val minEffectiveApyPercent: Double? = null,
    val minDelegatorsCount: Int? = null,
    val hideDecommissioned: Boolean = false,
    val onlyWatchedPools: Boolean = false
) {
    val activeCount: Int
        get() = listOfNotNull(
            maxMarginPercent,
            maxCostPerBlockMl,
            minOperatorPledgeMl,
            maxSaturationPercent,
            minEffectiveApyPercent,
            minDelegatorsCount
        ).size + (if (hideDecommissioned) 1 else 0) + (if (onlyWatchedPools) 1 else 0)

    val isDefault: Boolean
        get() = activeCount == 0
}

enum class PoolQuickPreset(
    val shortLabel: String,
    val description: String,
    val statusFilter: PoolFilterStatus,
    val sortOption: PoolSortOption,
    val criteria: PoolAdvancedFilterCriteria
) {
    BEST_FOR_DELEGATORS(
        shortLabel = "DELEGATOR PICK",
        description = "Active pools • ≤5% margin • ≤85% saturation • ≥40K ML pledge • sorted by Net APY",
        statusFilter = PoolFilterStatus.ACTIVE,
        sortOption = PoolSortOption.NET_APY,
        criteria = PoolAdvancedFilterCriteria(
            maxMarginPercent = 5.0,
            maxSaturationPercent = 85.0,
            minOperatorPledgeMl = 40_000.0,
            hideDecommissioned = true
        )
    ),
    LOW_FEE_LOW_COST(
        shortLabel = "LOW FEE / COST",
        description = "Active pools • ≤3% margin • ≤20 ML cost/block • sorted by lowest margin",
        statusFilter = PoolFilterStatus.ACTIVE,
        sortOption = PoolSortOption.LOWEST_MARGIN,
        criteria = PoolAdvancedFilterCriteria(
            maxMarginPercent = 3.0,
            maxCostPerBlockMl = 20.0,
            hideDecommissioned = true
        )
    ),
    HIGH_SKIN_IN_GAME(
        shortLabel = "HIGH PLEDGE",
        description = "Active pools • ≥500K ML operator pledge • ≤90% saturation",
        statusFilter = PoolFilterStatus.ACTIVE,
        sortOption = PoolSortOption.OPERATOR_PLEDGE,
        criteria = PoolAdvancedFilterCriteria(
            minOperatorPledgeMl = 500_000.0,
            maxSaturationPercent = 90.0,
            hideDecommissioned = true
        )
    ),
    LOW_SATURATION_HEADROOM(
        shortLabel = "LOW SATURATION",
        description = "Active pools • ≤70% saturation • ≥15% Net APY • sorted by lowest saturation",
        statusFilter = PoolFilterStatus.ACTIVE,
        sortOption = PoolSortOption.LOWEST_SATURATION,
        criteria = PoolAdvancedFilterCriteria(
            maxSaturationPercent = 70.0,
            minEffectiveApyPercent = 15.0,
            hideDecommissioned = true
        )
    )
}

fun List<StakingPoolLeaderboardEntry>.filterAndSortPools(
    query: String,
    statusFilter: PoolFilterStatus,
    sortOption: PoolSortOption,
    advancedCriteria: PoolAdvancedFilterCriteria = PoolAdvancedFilterCriteria(),
    watchedPoolIds: Set<String> = emptySet()
): List<StakingPoolLeaderboardEntry> {
    val cleanQuery = query.trim().lowercase()
    val normalizedWatched = if (watchedPoolIds.isEmpty()) {
        emptySet()
    } else {
        watchedPoolIds.map { it.trim().lowercase() }.filter { it.isNotBlank() }.toSet()
    }

    val filtered = this.filter { pool ->
        val isDecomm = pool.isDecommissioned || pool.statusLabel == "DECOMMISSIONED"
        val matchesStatus = when (statusFilter) {
            PoolFilterStatus.ALL -> true
            PoolFilterStatus.ACTIVE -> !isDecomm
            PoolFilterStatus.OPTIMAL_YIELD -> pool.statusLabel == "OPTIMAL YIELD" && !isDecomm
            PoolFilterStatus.HIGH_PLEDGE -> (pool.statusLabel == "HIGH PLEDGE" || pool.operatorPledgeMl >= 500_000.0) && !isDecomm
            PoolFilterStatus.NEAR_SATURATION -> (pool.statusLabel == "NEAR SATURATION" || pool.saturationPercent >= 80.0) && !isDecomm
            PoolFilterStatus.DECOMMISSIONED -> isDecomm
        }
        val matchesQuery = cleanQuery.isEmpty() ||
            pool.poolName.lowercase().contains(cleanQuery) ||
            pool.poolId.lowercase().contains(cleanQuery) ||
            pool.operatorAddress.lowercase().contains(cleanQuery) ||
            pool.decommissionDestination.lowercase().contains(cleanQuery) ||
            pool.vrfPublicKey.lowercase().contains(cleanQuery) ||
            pool.statusLabel.lowercase().contains(cleanQuery) ||
            "#${pool.rank}".equals(cleanQuery, ignoreCase = true)

        val matchesAdvanced =
            (!advancedCriteria.hideDecommissioned || !isDecomm) &&
            (advancedCriteria.maxMarginPercent == null || pool.marginPercent <= advancedCriteria.maxMarginPercent) &&
            (advancedCriteria.maxCostPerBlockMl == null || pool.costPerBlockMl <= advancedCriteria.maxCostPerBlockMl) &&
            (advancedCriteria.minOperatorPledgeMl == null || pool.operatorPledgeMl >= advancedCriteria.minOperatorPledgeMl) &&
            (advancedCriteria.maxSaturationPercent == null || pool.saturationPercent <= advancedCriteria.maxSaturationPercent) &&
            (advancedCriteria.minEffectiveApyPercent == null || (!isDecomm && pool.effectiveApyPercent >= advancedCriteria.minEffectiveApyPercent)) &&
            (advancedCriteria.minDelegatorsCount == null || (pool.delegatorCount ?: 0) >= advancedCriteria.minDelegatorsCount) &&
            (!advancedCriteria.onlyWatchedPools || pool.poolId.trim().lowercase() in normalizedWatched)

        matchesStatus && matchesQuery && matchesAdvanced
    }

    return when (sortOption) {
        PoolSortOption.NET_APY -> filtered.sortedWith(
            compareBy<StakingPoolLeaderboardEntry> { it.isDecommissioned }
                .thenBy { it.effectiveApyPercent <= 0.0 }
                .thenByDescending { it.effectiveApyPercent }
                .thenByDescending { it.totalStakedMl }
        )
        PoolSortOption.TOTAL_STAKE -> filtered.sortedWith(
            compareBy<StakingPoolLeaderboardEntry> { it.isDecommissioned }
                .thenByDescending { it.totalStakedMl }
        )
        PoolSortOption.OPERATOR_PLEDGE -> filtered.sortedWith(
            compareBy<StakingPoolLeaderboardEntry> { it.isDecommissioned }
                .thenByDescending { it.operatorPledgeMl }
        )
        PoolSortOption.LOWEST_MARGIN -> filtered.sortedWith(
            compareBy<StakingPoolLeaderboardEntry> { it.isDecommissioned }
                .thenBy { it.effectiveApyPercent <= 0.0 }
                .thenBy { it.marginPercent }
                .thenByDescending { it.effectiveApyPercent }
        )
        PoolSortOption.LOWEST_COST_PER_BLOCK -> filtered.sortedWith(
            compareBy<StakingPoolLeaderboardEntry> { it.isDecommissioned }
                .thenBy { it.costPerBlockMl }
                .thenBy { it.marginPercent }
                .thenByDescending { it.effectiveApyPercent }
        )
        PoolSortOption.LOWEST_SATURATION -> filtered.sortedWith(
            compareBy<StakingPoolLeaderboardEntry> { it.isDecommissioned }
                .thenBy { it.saturationPercent }
                .thenByDescending { it.effectiveApyPercent }
        )
        PoolSortOption.MOST_DELEGATORS -> filtered.sortedWith(
            compareBy<StakingPoolLeaderboardEntry> { it.isDecommissioned }
                .thenByDescending { it.delegatorCount ?: -1 }
                .thenByDescending { it.delegatedBalanceMl }
        )
    }
}

data class StakeFlowBucket(
    val label: String,
    val stakingInflowMl: Double,
    val maturityLockOutflowMl: Double,
    val netStakeDeltaMl: Double
)

data class ApyTierBucket(
    val tierLabel: String,
    val poolCount: Int,
    val totalStakeMl: Double,
    val avgApyPercent: Double
)

data class PoolConcentrationItem(
    val rank: Int,
    val poolId: String,
    val poolName: String,
    val stakedMl: Double,
    val networkStakeSharePercent: Double,
    val effectiveApyPercent: Double,
    val saturationPercent: Double,
    val statusLabel: String,
    val isDecommissioned: Boolean
)

data class WalletYieldBenchmark(
    val hasTrackedWallet: Boolean,
    val walletNickname: String,
    val walletAddress: String,
    val walletStakedMl: Double,
    val walletLiquidMl: Double,
    val walletWeightedApyPercent: Double,
    val walletAnnualYieldMl: Double,
    val walletAnnualYieldUsd: Double,
    val networkAvgApyPercent: Double,
    val topOptimalPoolName: String,
    val topOptimalPoolId: String,
    val topOptimalPoolApyPercent: Double,
    val potentialOptimalAnnualMl: Double,
    val potentialExtraAnnualMl: Double,
    val potentialExtraAnnualUsd: Double,
    val decommissionedDelegationCount: Int,
    val benchmarkBadge: String
)

data class StakeAnalyticsSummary(
    val stakedSupplyMl: Double,
    val stakedSupplyUsd: Double,
    val selfCustodyLiquidMl: Double,
    val cexReserveLiquidMl: Double,
    val maturityLockedEstimateMl: Double,
    val burnedSupplyMl: Double,
    val circulatingSupplyMl: Double,
    val stakedShareOfCirculatingPercent: Double,
    val selfCustodyLiquidSharePercent: Double,
    val cexReserveSharePercent: Double,
    val maturityLockedSharePercent: Double,
    val activePoolsCount: Int,
    val decommissionedPoolsCount: Int,
    val nakamoto33Count: Int,
    val nakamoto50Count: Int,
    val top5PoolsSharePercent: Double,
    val decentralizationBadge: String,
    val networkAvgEffectiveApyPercent: Double,
    val avgPoolSaturationPercent: Double,
    val topPoolConcentrations: List<PoolConcentrationItem>,
    val apyTierBuckets: List<ApyTierBucket>,
    val horizonWindow: String,
    val flowBuckets: List<StakeFlowBucket>,
    val windowTotalStakingInflowMl: Double,
    val windowTotalMaturityOutflowMl: Double,
    val windowNetStakeDeltaMl: Double,
    val walletBenchmark: WalletYieldBenchmark
)

fun computeStakeAnalyticsSummary(
    market: MarketOverview,
    pools: List<StakingPoolLeaderboardEntry>,
    focusedWallet: WalletSummary? = null,
    horizonWindow: String = "7D",
    observedFlows: List<ExchangeFlow> = emptyList(),
    nowTimestampMs: Long? = null
): StakeAnalyticsSummary {
    val safePrice = market.price.coerceAtLeast(0.0)
    val circ = market.circulatingSupplyMl.coerceAtLeast(1.0)
    val stakedMl = market.stakedSupplyMl.coerceIn(0.0, circ)
    val cexLiquidMl = market.exchangeLiquidSupplyMl.coerceIn(0.0, (circ - stakedMl).coerceAtLeast(0.0))
    val remainingAfterStakedAndCex = (circ - stakedMl - cexLiquidMl).coerceAtLeast(0.0)

    val wallNowMs = System.currentTimeMillis()
    val latestObservedTs = maxOf(
        observedFlows.maxOfOrNull { it.timestamp } ?: 0L,
        focusedWallet?.liveFlows?.maxOfOrNull { it.timestamp } ?: 0L
    )
    val nowMs = when {
        nowTimestampMs != null && nowTimestampMs > 0L -> nowTimestampMs
        latestObservedTs > 0L && kotlin.math.abs(wallNowMs - latestObservedTs) > 24L * 3_600_000L -> latestObservedTs
        latestObservedTs > wallNowMs -> latestObservedTs
        else -> wallNowMs
    }

    val cooldownWindowMs = 10L * 24L * 3_600_000L // ~7,200 blocks (~10 days at 120s/block)
    val focusedAddressesLower = buildSet {
        if (focusedWallet != null) {
            add(focusedWallet.address.trim().lowercase())
            focusedWallet.derivedAddresses.forEach { add(it.address.trim().lowercase()) }
        }
    }
    val networkObservedCooldownByTx = linkedMapOf<String, Double>()
    observedFlows.forEach { flow ->
        val src = flow.sourceAddress.trim().lowercase()
        val dst = flow.destinationAddress.trim().lowercase()
        val isUnstakeOut = src.startsWith("mdelg1") || src.startsWith("mdlg1") ||
            src.startsWith("mpool1") || src.startsWith("mpo1")
        if (isUnstakeOut &&
            dst !in focusedAddressesLower &&
            flow.timestamp in (nowMs - cooldownWindowMs)..(nowMs + 60_000L)
        ) {
            networkObservedCooldownByTx[flow.txHash.lowercase()] = flow.amount
        }
    }
    val focusedLockedMl = focusedWallet?.lockedBalanceMl?.coerceAtLeast(0.0) ?: 0.0
    val maturityLockEstMl = (focusedLockedMl + networkObservedCooldownByTx.values.sum())
        .coerceIn(0.0, remainingAfterStakedAndCex)
    val selfCustodyLiquidMl = (remainingAfterStakedAndCex - maturityLockEstMl).coerceAtLeast(0.0)

    val stakedSharePct = ((stakedMl / circ) * 100.0).coerceIn(0.0, 100.0)
    val selfLiquidSharePct = ((selfCustodyLiquidMl / circ) * 100.0).coerceIn(0.0, 100.0)
    val cexSharePct = ((cexLiquidMl / circ) * 100.0).coerceIn(0.0, 100.0)
    val maturitySharePct = ((maturityLockEstMl / circ) * 100.0).coerceIn(0.0, 100.0)

    val activePools = pools.filter { !it.isDecommissioned && it.statusLabel != "DECOMMISSIONED" }
    val decommissionedPools = pools.filter { it.isDecommissioned || it.statusLabel == "DECOMMISSIONED" }
    val sortedActiveByStake = activePools.sortedByDescending { it.totalStakedMl }
    val observedActiveStakeSum = sortedActiveByStake.sumOf { it.totalStakedMl }
    val denominatorStake = maxOf(stakedMl, observedActiveStakeSum, 1.0)

    val fullActiveCount = if (sortedActiveByStake.isNotEmpty()) {
        sortedActiveByStake.size
    } else {
        market.activeStakingPools.coerceAtLeast(0)
    }

    val allPoolStakesDesc = sortedActiveByStake.map { it.totalStakedMl }

    var cumulative33 = 0.0
    var nakamoto33 = 0
    val target33 = denominatorStake * (1.0 / 3.0)
    for (s in allPoolStakesDesc) {
        if (cumulative33 >= target33) break
        cumulative33 += s
        nakamoto33++
    }
    if (allPoolStakesDesc.isNotEmpty()) {
        nakamoto33 = nakamoto33.coerceAtLeast(1)
    }

    var cumulative50 = 0.0
    var nakamoto50 = 0
    val target50 = denominatorStake * 0.50
    for (s in allPoolStakesDesc) {
        if (cumulative50 >= target50) break
        cumulative50 += s
        nakamoto50++
    }
    if (allPoolStakesDesc.isNotEmpty()) {
        nakamoto50 = nakamoto50.coerceAtLeast(nakamoto33)
    }

    val top5Stake = sortedActiveByStake.take(5).sumOf { it.totalStakedMl }
    val top5SharePct = if (sortedActiveByStake.isNotEmpty()) {
        ((top5Stake / denominatorStake) * 100.0).coerceIn(0.0, 100.0)
    } else {
        0.0
    }

    val decentralizationBadge = when {
        sortedActiveByStake.isEmpty() -> "SYNCING LIVE POOLS"
        nakamoto33 >= 12 && top5SharePct < 45.0 -> "HIGHLY DECENTRALIZED"
        nakamoto33 >= 5 && top5SharePct < 65.0 -> "BALANCED CONSENSUS"
        else -> "CONCENTRATED TOP POOLS"
    }

    val netAvgApy = if (activePools.isNotEmpty()) {
        activePools.map { it.effectiveApyPercent }.average()
    } else {
        0.0
    }
    val avgSaturation = if (activePools.isNotEmpty()) {
        activePools.map { it.saturationPercent }.average()
    } else {
        0.0
    }

    val topConcentrations = sortedActiveByStake.take(7).map { pool ->
        PoolConcentrationItem(
            rank = pool.rank,
            poolId = pool.poolId,
            poolName = pool.poolName,
            stakedMl = pool.totalStakedMl,
            networkStakeSharePercent = if (denominatorStake > 0.0) {
                ((pool.totalStakedMl / denominatorStake) * 100.0).coerceIn(0.0, 100.0)
            } else {
                0.0
            },
            effectiveApyPercent = pool.effectiveApyPercent,
            saturationPercent = pool.saturationPercent,
            statusLabel = pool.statusLabel,
            isDecommissioned = pool.isDecommissioned
        )
    }

    val tierPrime = activePools.filter { it.effectiveApyPercent >= 19.2 }
    val tierCore = activePools.filter { it.effectiveApyPercent in 18.4..<19.2 }
    val tierSaturated = activePools.filter { it.effectiveApyPercent < 18.4 }
    val apyTiers = buildList {
        add(
            ApyTierBucket(
                tierLabel = "Prime Yield (>= 19.2% Net APY)",
                poolCount = tierPrime.size,
                totalStakeMl = tierPrime.sumOf { it.totalStakedMl },
                avgApyPercent = if (tierPrime.isNotEmpty()) tierPrime.map { it.effectiveApyPercent }.average() else 0.0
            )
        )
        add(
            ApyTierBucket(
                tierLabel = "Standard Active (18.4% - 19.2% APY)",
                poolCount = tierCore.size,
                totalStakeMl = tierCore.sumOf { it.totalStakedMl },
                avgApyPercent = if (tierCore.isNotEmpty()) tierCore.map { it.effectiveApyPercent }.average() else 0.0
            )
        )
        add(
            ApyTierBucket(
                tierLabel = "High Margin / Near Saturation (< 18.4%)",
                poolCount = tierSaturated.size,
                totalStakeMl = tierSaturated.sumOf { it.totalStakedMl },
                avgApyPercent = if (tierSaturated.isNotEmpty()) tierSaturated.map { it.effectiveApyPercent }.average() else 0.0
            )
        )
        if (decommissionedPools.isNotEmpty()) {
            add(
                ApyTierBucket(
                    tierLabel = "Decommissioned Pools (0.0% APY)",
                    poolCount = decommissionedPools.size,
                    totalStakeMl = decommissionedPools.sumOf { it.totalStakedMl },
                    avgApyPercent = 0.0
                )
            )
        }
    }

    // Build 100% Real Observed Staking Inflows vs. Maturity Lock Outflows from live API v2 flows & wallet events
    data class RealStakeEvent(val timestampMs: Long, val amountMl: Double, val isStakeInflow: Boolean)
    val observedEventsByTx = linkedMapOf<String, RealStakeEvent>()

    observedFlows.forEach { flow ->
        val dst = flow.destinationAddress.lowercase()
        val src = flow.sourceAddress.lowercase()
        val isStakeIn = dst.startsWith("mdelg1") || dst.startsWith("mdlg1") || dst.startsWith("mpool1") || dst.startsWith("mpo1")
        val isUnstakeOut = src.startsWith("mdelg1") || src.startsWith("mdlg1") || src.startsWith("mpool1") || src.startsWith("mpo1")
        if (isStakeIn || isUnstakeOut) {
            observedEventsByTx[flow.txHash.lowercase()] = RealStakeEvent(
                timestampMs = flow.timestamp,
                amountMl = flow.amount,
                isStakeInflow = isStakeIn
            )
        }
    }
    focusedWallet?.liveFlows?.forEach { wf ->
        if (wf.flowCategory == WalletFlowCategory.STAKED || wf.flowCategory == WalletFlowCategory.UNSTAKED) {
            observedEventsByTx.putIfAbsent(
                wf.txHash.lowercase(),
                RealStakeEvent(
                    timestampMs = wf.timestamp,
                    amountMl = wf.amountMl,
                    isStakeInflow = wf.flowCategory == WalletFlowCategory.STAKED
                )
            )
        }
    }

    val (bucketCount, totalSpanMs, bucketLabels) = when (horizonWindow.uppercase()) {
        "24H" -> Triple(6, 24L * 3600_000L, listOf("-20h", "-16h", "-12h", "-8h", "-4h", "Now"))
        "30D" -> Triple(5, 30L * 24L * 3600_000L, listOf("Wk 1", "Wk 2", "Wk 3", "Wk 4", "Now"))
        else -> Triple(7, 7L * 24L * 3600_000L, listOf("D-6", "D-5", "D-4", "D-3", "D-2", "D-1", "Today"))
    }
    val stepMs = totalSpanMs / bucketCount
    val startMs = nowMs - totalSpanMs

    val flowBuckets = (0 until bucketCount).map { idx ->
        val bStart = startMs + idx * stepMs
        val bEnd = if (idx == bucketCount - 1) Long.MAX_VALUE else (bStart + stepMs)
        val inBucket = observedEventsByTx.values.filter { it.timestampMs in bStart..<bEnd }
        val inflow = inBucket.filter { it.isStakeInflow }.sumOf { it.amountMl }
        val outflow = inBucket.filter { !it.isStakeInflow }.sumOf { it.amountMl }
        StakeFlowBucket(
            label = bucketLabels[idx],
            stakingInflowMl = inflow,
            maturityLockOutflowMl = outflow,
            netStakeDeltaMl = inflow - outflow
        )
    }

    val totalInflow = flowBuckets.sumOf { it.stakingInflowMl }
    val totalOutflow = flowBuckets.sumOf { it.maturityLockOutflowMl }

    // Benchmark Tracked Wallet against Network Avg & #1 Optimal Yield Live Staking Pool
    val topOptimalPool = activePools
        .filter { it.saturationPercent < 85.0 && it.effectiveApyPercent > 0.0 }
        .maxByOrNull { it.effectiveApyPercent }
        ?: activePools.filter { it.effectiveApyPercent > 0.0 }.maxByOrNull { it.effectiveApyPercent }

    val optimalPoolName = topOptimalPool?.poolName ?: "Syncing Live Mainnet Pools"
    val optimalPoolId = topOptimalPool?.poolId ?: ""
    val optimalPoolApy = topOptimalPool?.effectiveApyPercent ?: 0.0

    val benchmark = if (focusedWallet != null) {
        val wStats = focusedWallet.computeStakingStatusStats(safePrice)
        val baseBenchmarkMl = if (wStats.stakedBalanceMl > 0.0) {
            wStats.stakedBalanceMl
        } else {
            focusedWallet.liquidBalanceMl.coerceAtLeast(0.0)
        }
        val currentAnnualMl = wStats.estimatedAnnualYieldMl
        val optimalAnnualMl = if (optimalPoolApy > 0.0) baseBenchmarkMl * (optimalPoolApy / 100.0) else currentAnnualMl
        val extraMl = (optimalAnnualMl - currentAnnualMl).coerceAtLeast(0.0)
        val badge = when {
            wStats.decommissionedActiveDelegationCount > 0 -> "REDELEGATE NEEDED • DECOMMISSIONED POOL"
            wStats.stakedBalanceMl <= 0.0 && focusedWallet.liquidBalanceMl > 0.0 -> "UNSTAKED LIQUID • DELEGATION OPPORTUNITY"
            optimalPoolApy <= 0.0 -> "AWAITING LIVE POOL LEADERBOARD"
            wStats.effectiveNetApyPercent >= optimalPoolApy - 0.35 -> "OPTIMAL YIELD TIER"
            wStats.effectiveNetApyPercent >= netAvgApy -> "ABOVE NETWORK AVG"
            else -> "YIELD UPGRADE AVAILABLE"
        }
        WalletYieldBenchmark(
            hasTrackedWallet = true,
            walletNickname = focusedWallet.nickname?.takeIf { it.isNotBlank() } ?: "Tracked Wallet",
            walletAddress = focusedWallet.address,
            walletStakedMl = wStats.stakedBalanceMl,
            walletLiquidMl = focusedWallet.liquidBalanceMl,
            walletWeightedApyPercent = wStats.effectiveNetApyPercent,
            walletAnnualYieldMl = currentAnnualMl,
            walletAnnualYieldUsd = wStats.estimatedAnnualYieldUsd,
            networkAvgApyPercent = netAvgApy,
            topOptimalPoolName = optimalPoolName,
            topOptimalPoolId = optimalPoolId,
            topOptimalPoolApyPercent = optimalPoolApy,
            potentialOptimalAnnualMl = optimalAnnualMl,
            potentialExtraAnnualMl = extraMl,
            potentialExtraAnnualUsd = extraMl * safePrice,
            decommissionedDelegationCount = wStats.decommissionedActiveDelegationCount,
            benchmarkBadge = badge
        )
    } else {
        WalletYieldBenchmark(
            hasTrackedWallet = false,
            walletNickname = "No Active Wallet Selected",
            walletAddress = "",
            walletStakedMl = 0.0,
            walletLiquidMl = 0.0,
            walletWeightedApyPercent = 0.0,
            walletAnnualYieldMl = 0.0,
            walletAnnualYieldUsd = 0.0,
            networkAvgApyPercent = netAvgApy,
            topOptimalPoolName = optimalPoolName,
            topOptimalPoolId = optimalPoolId,
            topOptimalPoolApyPercent = optimalPoolApy,
            potentialOptimalAnnualMl = 0.0,
            potentialExtraAnnualMl = 0.0,
            potentialExtraAnnualUsd = 0.0,
            decommissionedDelegationCount = 0,
            benchmarkBadge = "SELECT A WALLET TO BENCHMARK"
        )
    }

    return StakeAnalyticsSummary(
        stakedSupplyMl = stakedMl,
        stakedSupplyUsd = stakedMl * safePrice,
        selfCustodyLiquidMl = selfCustodyLiquidMl,
        cexReserveLiquidMl = cexLiquidMl,
        maturityLockedEstimateMl = maturityLockEstMl,
        burnedSupplyMl = market.burnedSupplyMl,
        circulatingSupplyMl = circ,
        stakedShareOfCirculatingPercent = stakedSharePct,
        selfCustodyLiquidSharePercent = selfLiquidSharePct,
        cexReserveSharePercent = cexSharePct,
        maturityLockedSharePercent = maturitySharePct,
        activePoolsCount = fullActiveCount,
        decommissionedPoolsCount = decommissionedPools.size,
        nakamoto33Count = nakamoto33,
        nakamoto50Count = nakamoto50,
        top5PoolsSharePercent = top5SharePct,
        decentralizationBadge = decentralizationBadge,
        networkAvgEffectiveApyPercent = netAvgApy,
        avgPoolSaturationPercent = avgSaturation,
        topPoolConcentrations = topConcentrations,
        apyTierBuckets = apyTiers,
        horizonWindow = horizonWindow.uppercase(),
        flowBuckets = flowBuckets,
        windowTotalStakingInflowMl = totalInflow,
        windowTotalMaturityOutflowMl = totalOutflow,
        windowNetStakeDeltaMl = totalInflow - totalOutflow,
        walletBenchmark = benchmark
    )
}

data class OrderBookPriceLevel(
    val price: Double,
    val amountMl: Double
)

data class VenueOrderBookDepthSnapshot(
    val exchange: ExchangeType,
    val bids: List<OrderBookPriceLevel>,
    val asks: List<OrderBookPriceLevel>,
    val timestampMs: Long
) {
    val totalVisibleBidMl: Double
        get() = bids.sumOf { it.amountMl.coerceAtLeast(0.0) }

    val totalVisibleAskMl: Double
        get() = asks.sumOf { it.amountMl.coerceAtLeast(0.0) }

    val totalVisibleLiquidityMl: Double
        get() = totalVisibleBidMl + totalVisibleAskMl
}

data class ExchangeCandleBar(
    val exchange: ExchangeType,
    val openTimeMs: Long,
    val intervalMs: Long,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double,
    val baseVolumeMl: Double
) {
    val closeTimeMs: Long
        get() = openTimeMs + intervalMs.coerceAtLeast(60_000L)

    /**
     * OHLC close-location directional buy ratio in [0.15, 0.85] (0.50 when flat).
     */
    val estimatedBuyFraction: Double
        get() {
            val range = high - low
            if (range <= 1e-12) {
                return when {
                    close > open -> 0.62
                    close < open -> 0.38
                    else -> 0.50
                }
            }
            val clv = ((close - low) / range).coerceIn(0.0, 1.0)
            return (0.15 + 0.70 * clv).coerceIn(0.15, 0.85)
        }

    val estimatedBuyVolumeMl: Double
        get() = baseVolumeMl.coerceAtLeast(0.0) * estimatedBuyFraction

    val estimatedSellVolumeMl: Double
        get() = baseVolumeMl.coerceAtLeast(0.0) * (1.0 - estimatedBuyFraction)

    companion object {
        const val MAX_PROTOCOL_SUPPLY_ML = 600_000_000.0

        /**
         * Ensures an epoch timestamp (e.g., ~1.76e12 closeTimeMs) or corrupt upstream value
         * can never masquerade as ML base volume, falling back to quoteVolume / close when valid.
         */
        fun sanitizeCandleBaseVolumeMl(
            rawBaseVolMl: Double,
            quoteVolUsdt: Double = 0.0,
            closePriceUsd: Double = 0.0
        ): Double {
            if (rawBaseVolMl.isFinite() && rawBaseVolMl >= 0.0 && rawBaseVolMl <= MAX_PROTOCOL_SUPPLY_ML) {
                return rawBaseVolMl
            }
            if (quoteVolUsdt.isFinite() && quoteVolUsdt > 0.0 && closePriceUsd > 0.000001) {
                val derived = quoteVolUsdt / closePriceUsd
                if (derived.isFinite() && derived in 0.0..MAX_PROTOCOL_SUPPLY_ML) {
                    return derived
                }
            }
            return 0.0
        }

        /**
         * Parses BingX Spot v2 kline array `[openTimeMs, open, high, low, close, baseVolume, closeTimeMs, quoteVolume]`
         * reading index `[5]` (base ML volume) rather than index `[6]` (`closeTimeMs`).
         */
        fun parseBingxKlineJsonArray(
            rowArr: org.json.JSONArray,
            intervalMs: Long
        ): ExchangeCandleBar? {
            val tsMs = rowArr.optLong(0, 0L)
            val open = rowArr.optString(1, "").toDoubleOrNull() ?: rowArr.optDouble(1, Double.NaN)
            val high = rowArr.optString(2, "").toDoubleOrNull() ?: rowArr.optDouble(2, open)
            val low = rowArr.optString(3, "").toDoubleOrNull() ?: rowArr.optDouble(3, open)
            val close = rowArr.optString(4, "").toDoubleOrNull() ?: rowArr.optDouble(4, open)
            if (tsMs <= 0L || open.isNaN() || close.isNaN()) return null
            val rawVol5 = rowArr.optString(5, "").toDoubleOrNull() ?: rowArr.optDouble(5, 0.0)
            val quoteVol7 = rowArr.optString(7, "").toDoubleOrNull() ?: rowArr.optDouble(7, 0.0)
            val safeVolMl = sanitizeCandleBaseVolumeMl(rawVol5, quoteVol7, close)
            return ExchangeCandleBar(
                exchange = ExchangeType.BINGX,
                openTimeMs = tsMs,
                intervalMs = intervalMs,
                open = open,
                high = high,
                low = low,
                close = close,
                baseVolumeMl = safeVolMl
            )
        }
    }
}

data class ExchangeHistoricalCandleSnapshot(
    val hourlyByExchange: Map<ExchangeType, List<ExchangeCandleBar>> = emptyMap(),
    val dailyByExchange: Map<ExchangeType, List<ExchangeCandleBar>> = emptyMap(),
    val lastUpdatedAtMs: Long = 0L
) {
    val hasAnyCandles: Boolean
        get() = hourlyByExchange.values.any { it.isNotEmpty() } ||
            dailyByExchange.values.any { it.isNotEmpty() }
}

/**
 * Reconciles multi-exchange OHLCV historical candles (1h up to 7D, 1d up to 6M) with live sub-hour
 * spot fills without double-counting, falling back 100% to live trades when candles are absent.
 */
object ExchangeWindowVolumeReconciler {
    fun selectBarsForWindow(
        exchange: ExchangeType,
        candles: ExchangeHistoricalCandleSnapshot,
        windowDurationMs: Long
    ): List<ExchangeCandleBar> {
        val preferHourly = windowDurationMs <= 7L * 24L * 3_600_000L + 60_000L
        val primary = if (preferHourly) {
            candles.hourlyByExchange[exchange].orEmpty()
        } else {
            candles.dailyByExchange[exchange].orEmpty()
        }
        if (primary.isNotEmpty()) return primary
        return if (preferHourly) {
            candles.dailyByExchange[exchange].orEmpty()
        } else {
            candles.hourlyByExchange[exchange].orEmpty()
        }
    }

    fun reconcileVenueSliceBuySellMl(
        exchange: ExchangeType,
        venueSpotTrades: List<Trade>,
        candles: ExchangeHistoricalCandleSnapshot,
        sliceStartMs: Long,
        sliceEndMs: Long,
        totalWindowDurationMs: Long = (sliceEndMs - sliceStartMs).coerceAtLeast(1L)
    ): Pair<Double, Double> {
        if (sliceEndMs <= sliceStartMs) return 0.0 to 0.0
        val bars = selectBarsForWindow(exchange, candles, totalWindowDurationMs)
        val tradesInSlice = venueSpotTrades.filter {
            it.exchange == exchange &&
                it.dexOrBridgeVenue == null &&
                it.exchange != ExchangeType.MINTLAYER_DEX &&
                it.timestamp >= sliceStartMs &&
                it.timestamp < sliceEndMs
        }
        if (bars.isEmpty()) {
            val buy = tradesInSlice.filter { it.type == TradeType.BUY }.sumOf { it.amount }
            val sell = tradesInSlice.filter { it.type == TradeType.SELL }.sumOf { it.amount }
            return buy to sell
        }

        val overlappingBars = bars.filter { bar ->
            bar.closeTimeMs > sliceStartMs && bar.openTimeMs < sliceEndMs && bar.baseVolumeMl > 0.0
        }
        if (overlappingBars.isEmpty()) {
            val buy = tradesInSlice.filter { it.type == TradeType.BUY }.sumOf { it.amount }
            val sell = tradesInSlice.filter { it.type == TradeType.SELL }.sumOf { it.amount }
            return buy to sell
        }

        var totalBuy = 0.0
        var totalSell = 0.0
        val coveredTradeIds = HashSet<String>()

        for (bar in overlappingBars) {
            val effStart = maxOf(bar.openTimeMs, sliceStartMs)
            val effEnd = minOf(bar.closeTimeMs, sliceEndMs)
            if (effEnd <= effStart) continue
            val overlapRatio = ((effEnd - effStart).toDouble() / bar.intervalMs.coerceAtLeast(1L).toDouble())
                .coerceIn(0.0, 1.0)
            val candleSliceVol = bar.baseVolumeMl * overlapRatio

            var liveBarBuy = 0.0
            var liveBarSell = 0.0
            for (t in tradesInSlice) {
                if (t.timestamp in effStart until effEnd && coveredTradeIds.add(t.id)) {
                    if (t.type == TradeType.BUY) liveBarBuy += t.amount else liveBarSell += t.amount
                }
            }
            val liveBarTotal = liveBarBuy + liveBarSell
            if (liveBarTotal >= candleSliceVol) {
                totalBuy += liveBarBuy
                totalSell += liveBarSell
            } else {
                val remainder = candleSliceVol - liveBarTotal
                val buyFrac = bar.estimatedBuyFraction
                totalBuy += liveBarBuy + remainder * buyFrac
                totalSell += liveBarSell + remainder * (1.0 - buyFrac)
            }
        }

        for (t in tradesInSlice) {
            if (coveredTradeIds.add(t.id)) {
                if (t.type == TradeType.BUY) totalBuy += t.amount else totalSell += t.amount
            }
        }

        return totalBuy to totalSell
    }
}



enum class HeatmapDominantSide {
    BUY_BID,
    SELL_ASK,
    NEUTRAL
}

data class OrderBookPriceBand(
    val bandIndex: Int,
    val minPrice: Double,
    val maxPrice: Double,
    val midPrice: Double,
    val zoneRoleLabel: String,
    val compactPriceLabel: String,
    val rangeLabel: String
)

data class OrderBookHeatmapCell(
    val exchange: ExchangeType,
    val bandIndex: Int,
    val executedMl: Double,
    val fillCount: Int,
    val buyExecutedMl: Double,
    val sellExecutedMl: Double,
    val restingBidMl: Double,
    val restingAskMl: Double,
    val totalDensityMl: Double,
    val usdValue: Double,
    val buySharePercent: Int,
    val dominantSide: HeatmapDominantSide,
    val normalizedIntensity: Float
) {
    val restingTotalMl: Double
        get() = restingBidMl + restingAskMl
}

data class BandAggregateSummary(
    val bandIndex: Int,
    val executedMl: Double,
    val fillCount: Int,
    val buyExecutedMl: Double,
    val sellExecutedMl: Double,
    val restingBidMl: Double,
    val restingAskMl: Double,
    val totalDensityMl: Double,
    val usdValue: Double,
    val buySharePercent: Int,
    val dominantSide: HeatmapDominantSide,
    val normalizedIntensity: Float
) {
    val restingTotalMl: Double
        get() = restingBidMl + restingAskMl
}

data class OrderBookHeatmapState(
    val bands: List<OrderBookPriceBand> = emptyList(),
    val venues: List<ExchangeType> = ExchangeType.CORE_VENUES,
    val allAvailableVenues: List<ExchangeType> = ExchangeType.CORE_VENUES,
    val cells: Map<Pair<ExchangeType, Int>, OrderBookHeatmapCell> = emptyMap(),
    val bandSummaries: Map<Int, BandAggregateSummary> = emptyMap(),
    val venueTotalsMl: Map<ExchangeType, Double> = emptyMap(),
    val venueTotalsUsd: Map<ExchangeType, Double> = emptyMap(),
    val venueBuySharePercent: Map<ExchangeType, Int> = emptyMap(),
    val referenceMidPrice: Double = 0.0,
    val totalExecutedMl: Double = 0.0,
    val totalFillCount: Int = 0,
    val totalRestingDepthMl: Double = 0.0,
    val totalDensityUsd: Double = 0.0,
    val overallBuySharePercent: Int = 50,
    val peakCell: OrderBookHeatmapCell? = null,
    val responsiveOrderBookCount: Int = 0
) {
    val totalDensityMl: Double
        get() = totalExecutedMl + totalRestingDepthMl

    fun cellAt(exchange: ExchangeType, bandIndex: Int): OrderBookHeatmapCell? =
        cells[exchange to bandIndex]

    fun bandSummaryAt(bandIndex: Int): BandAggregateSummary? =
        bandSummaries[bandIndex]
}

private fun formatHeatmapCompactPrice(price: Double): String {
    if (price <= 0.0) return "$0.0000"
    return when {
        price >= 1.0 -> String.format(java.util.Locale.US, "$%.3f", price)
        price >= 0.01 -> String.format(java.util.Locale.US, "$%.4f", price)
        else -> String.format(java.util.Locale.US, "$%.5f", price)
    }
}

fun buildNativeDexOrderBookSnapshot(
    atomicSwapOrders: List<AtomicSwapOrder>,
    fallbackSpotPrice: Double
): VenueOrderBookDepthSnapshot? {
    if (atomicSwapOrders.isEmpty()) return null
    val refPx = fallbackSpotPrice.takeIf { it > 0.000001 } ?: 0.04
    val openNativeOrders = atomicSwapOrders.filter { order ->
        !order.isRealHtlcContract &&
            order.dexOrBridgeVenue == DexAndBridgeVenue.NATIVE_DEX &&
            order.mlAmount > 0.0 &&
            order.fillPercent < 100 &&
            !order.htlcState.startsWith("CONCLUDED", ignoreCase = true) &&
            !order.htlcState.equals("FILLED", ignoreCase = true) &&
            !MintlayerNetwork.isTestnetAddress(order.orderIdBech32) &&
            !MintlayerNetwork.isTestnetAddress(order.makerWallet)
    }
    if (openNativeOrders.isEmpty()) return null

    val bids = mutableListOf<OrderBookPriceLevel>()
    val asks = mutableListOf<OrderBookPriceLevel>()
    var latestTs = 0L

    for (order in openNativeOrders) {
        if (order.timestamp > latestTs) latestTs = order.timestamp
        val px = order.impliedMlUsdPrice.takeIf { it > 0.000001 } ?: refPx
        val isBidForMl = (order.askAssetSymbol.equals("ML", ignoreCase = true) &&
            !order.giveAssetSymbol.equals("ML", ignoreCase = true)) ||
            order.direction.endsWith("→ ML")
        if (isBidForMl) {
            val bidMl = order.askedMlAmount.takeIf { it > 0.0 } ?: order.mlAmount
            if (bidMl > 0.0) bids.add(OrderBookPriceLevel(price = px, amountMl = bidMl))
        } else {
            val askMl = order.lockedMlAmount.takeIf { it > 0.0 } ?: order.mlAmount
            if (askMl > 0.0) asks.add(OrderBookPriceLevel(price = px, amountMl = askMl))
        }
    }

    if (bids.isEmpty() && asks.isEmpty()) return null
    return VenueOrderBookDepthSnapshot(
        exchange = ExchangeType.MINTLAYER_DEX,
        bids = bids.sortedByDescending { it.price },
        asks = asks.sortedBy { it.price },
        timestampMs = latestTs.takeIf { it > 0L } ?: System.currentTimeMillis()
    )
}

fun computeOrderBookDensityHeatmap(
    trades: List<Trade>,
    orderBooks: Map<ExchangeType, VenueOrderBookDepthSnapshot>,
    fallbackSpotPrice: Double,
    activeVenues: List<ExchangeType> = ExchangeType.CORE_VENUES,
    atomicSwapOrders: List<AtomicSwapOrder> = emptyList()
): OrderBookHeatmapState {
    val effectiveOrderBooks = LinkedHashMap<ExchangeType, VenueOrderBookDepthSnapshot>(orderBooks)
    val dexRestingSnapshot = buildNativeDexOrderBookSnapshot(
        atomicSwapOrders = atomicSwapOrders,
        fallbackSpotPrice = fallbackSpotPrice
    )
    if (dexRestingSnapshot != null && effectiveOrderBooks[ExchangeType.MINTLAYER_DEX] == null) {
        effectiveOrderBooks[ExchangeType.MINTLAYER_DEX] = dexRestingSnapshot
    }

    val venues = buildList {
        ExchangeType.CORE_VENUES.forEach { add(it) }
        activeVenues.filter { it != ExchangeType.DYNAMIC_LISTING && it !in this }.forEach { add(it) }
        effectiveOrderBooks.keys.filter { it != ExchangeType.DYNAMIC_LISTING && it !in this }.forEach { add(it) }
        trades.asSequence()
            .filter { !it.id.startsWith("dex_htlc_", ignoreCase = true) }
            .map { it.exchange }
            .filter { it != ExchangeType.DYNAMIC_LISTING && it !in this }
            .forEach { add(it) }
    }

    val liveTrades = trades
        .asSequence()
        .filter {
            !it.id.startsWith("dex_htlc_", ignoreCase = true) &&
                it.price > 0.000001 &&
                it.amount > 0.0 &&
                it.exchange in venues
        }
        .take(400)
        .toList()

    val bookMids = effectiveOrderBooks.values.mapNotNull { snap ->
        val bestBid = snap.bids.firstOrNull()?.price ?: 0.0
        val bestAsk = snap.asks.firstOrNull()?.price ?: 0.0
        when {
            bestBid > 0.0 && bestAsk > 0.0 -> (bestBid + bestAsk) * 0.5
            bestBid > 0.0 -> bestBid
            bestAsk > 0.0 -> bestAsk
            else -> null
        }
    }

    val tradeWeightedMid = if (liveTrades.isNotEmpty()) {
        val totalQty = liveTrades.sumOf { it.amount }.coerceAtLeast(1e-6)
        liveTrades.sumOf { it.price * it.amount } / totalQty
    } else {
        null
    }

    val refMid = when {
        bookMids.isNotEmpty() -> bookMids.average()
        tradeWeightedMid != null && tradeWeightedMid > 0.000001 -> tradeWeightedMid
        fallbackSpotPrice > 0.000001 -> fallbackSpotPrice
        else -> 0.0400
    }

    // Gather nearby prices within ±18% of refMid across live streaming trades and live L2 order books
    val candidateDeviations = mutableListOf<Double>()
    liveTrades.forEach { t ->
        val dev = kotlin.math.abs(t.price - refMid)
        if (dev <= refMid * 0.18) candidateDeviations.add(dev)
    }
    effectiveOrderBooks.values.forEach { snap ->
        snap.bids.take(15).forEach { lvl ->
            val dev = kotlin.math.abs(lvl.price - refMid)
            if (dev <= refMid * 0.18) candidateDeviations.add(dev)
        }
        snap.asks.take(15).forEach { lvl ->
            val dev = kotlin.math.abs(lvl.price - refMid)
            if (dev <= refMid * 0.18) candidateDeviations.add(dev)
        }
    }

    val observedMaxDev = candidateDeviations.maxOrNull() ?: (refMid * 0.018)
    val halfSpan = maxOf(refMid * 0.015, observedMaxDev * 1.04)
        .coerceIn(refMid * 0.012, refMid * 0.14)

    val bandCount = 6
    val bandWidth = (halfSpan * 2.0) / bandCount.toDouble()
    val lowestEdge = (refMid - halfSpan).coerceAtLeast(0.000001)
    val roleLabels = listOf(
        "Upper Ask",
        "Near Ask",
        "Mid Ask",
        "Mid Bid",
        "Near Bid",
        "Deep Bid"
    )

    // Band 0 = highest price (top of order book), Band 5 = lowest price (bottom bid floor)
    val bands = (0 until bandCount).map { bandIdx ->
        val invertedIdx = (bandCount - 1) - bandIdx
        val minP = lowestEdge + invertedIdx * bandWidth
        val maxP = minP + bandWidth
        val midP = (minP + maxP) * 0.5
        val minStr = formatHeatmapCompactPrice(minP)
        val maxStr = formatHeatmapCompactPrice(maxP)
        OrderBookPriceBand(
            bandIndex = bandIdx,
            minPrice = minP,
            maxPrice = maxP,
            midPrice = midP,
            zoneRoleLabel = roleLabels[bandIdx],
            compactPriceLabel = formatHeatmapCompactPrice(midP),
            rangeLabel = "$minStr – $maxStr"
        )
    }

    fun resolveBandIndex(price: Double): Int {
        if (bandWidth <= 0.0) return 2
        val offsetFromLow = price - lowestEdge
        val inverted = (offsetFromLow / bandWidth).toInt().coerceIn(0, bandCount - 1)
        return (bandCount - 1) - inverted
    }

    data class MutableBucket(
        var executedMl: Double = 0.0,
        var fillCount: Int = 0,
        var buyExecutedMl: Double = 0.0,
        var sellExecutedMl: Double = 0.0,
        var restingBidMl: Double = 0.0,
        var restingAskMl: Double = 0.0
    )

    val buckets = HashMap<Pair<ExchangeType, Int>, MutableBucket>(venues.size * bandCount)
    for (venue in venues) {
        for (b in 0 until bandCount) {
            buckets[venue to b] = MutableBucket()
        }
    }

    // 1. Bin live streaming spot trades across all active venues
    for (trade in liveTrades) {
        val bIdx = resolveBandIndex(trade.price)
        val bucket = buckets[trade.exchange to bIdx] ?: continue
        bucket.executedMl += trade.amount
        bucket.fillCount += 1
        if (trade.type == TradeType.BUY) {
            bucket.buyExecutedMl += trade.amount
        } else {
            bucket.sellExecutedMl += trade.amount
        }
    }

    // 2. Bin live resting L2 order-book depth across all active venues (including resting Native DEX mordr1 depth)
    for ((venue, snap) in effectiveOrderBooks) {
        if (venue !in venues) continue
        for (bid in snap.bids) {
            if (bid.price <= 0.0 || bid.amountMl <= 0.0) continue
            val bIdx = resolveBandIndex(bid.price)
            buckets[venue to bIdx]?.let { it.restingBidMl += bid.amountMl }
        }
        for (ask in snap.asks) {
            if (ask.price <= 0.0 || ask.amountMl <= 0.0) continue
            val bIdx = resolveBandIndex(ask.price)
            buckets[venue to bIdx]?.let { it.restingAskMl += ask.amountMl }
        }
    }

    fun computeWeightedSignal(b: MutableBucket): Double {
        return (b.executedMl * 1.35) + (b.fillCount * 180.0) + b.restingBidMl + b.restingAskMl
    }

    val maxLogSignal = buckets.values
        .maxOfOrNull { kotlin.math.ln(1.0 + computeWeightedSignal(it)) }
        ?.coerceAtLeast(1e-6) ?: 1.0

    val builtCells = LinkedHashMap<Pair<ExchangeType, Int>, OrderBookHeatmapCell>(venues.size * bandCount)
    val venueTotalsMl = LinkedHashMap<ExchangeType, Double>(venues.size)
    val venueTotalsUsd = LinkedHashMap<ExchangeType, Double>(venues.size)
    val venueBuyShare = LinkedHashMap<ExchangeType, Int>(venues.size)

    var totalExecMl = 0.0
    var totalFills = 0
    var totalRestingMl = 0.0
    var totalDensityUsd = 0.0
    var globalBuySideMl = 0.0
    var globalSellSideMl = 0.0
    var peak: OrderBookHeatmapCell? = null
    var peakScore = -1.0

    for (venue in venues) {
        var vMl = 0.0
        var vUsd = 0.0
        var vBuyMl = 0.0
        var vSellMl = 0.0

        for (bIdx in 0 until bandCount) {
            val b = buckets[venue to bIdx] ?: MutableBucket()
            val bandMid = bands.getOrNull(bIdx)?.midPrice?.takeIf { it > 0.0 } ?: refMid
            val totalCellMl = b.executedMl + b.restingBidMl + b.restingAskMl
            val cellUsd = totalCellMl * bandMid

            totalExecMl += b.executedMl
            totalFills += b.fillCount
            totalRestingMl += (b.restingBidMl + b.restingAskMl)
            totalDensityUsd += cellUsd

            val buySideTotal = b.buyExecutedMl + b.restingBidMl
            val sellSideTotal = b.sellExecutedMl + b.restingAskMl
            val directionalSum = buySideTotal + sellSideTotal

            vMl += totalCellMl
            vUsd += cellUsd
            vBuyMl += buySideTotal
            vSellMl += sellSideTotal
            globalBuySideMl += buySideTotal
            globalSellSideMl += sellSideTotal

            val buyPct = if (directionalSum > 0.0) {
                ((buySideTotal / directionalSum) * 100.0).toInt().coerceIn(0, 100)
            } else {
                50
            }
            val domSide = when {
                directionalSum <= 0.0 -> HeatmapDominantSide.NEUTRAL
                buyPct >= 55 -> HeatmapDominantSide.BUY_BID
                buyPct <= 45 -> HeatmapDominantSide.SELL_ASK
                else -> HeatmapDominantSide.NEUTRAL
            }
            val rawSig = computeWeightedSignal(b)
            val norm = if (rawSig <= 0.0) {
                0f
            } else {
                (kotlin.math.ln(1.0 + rawSig) / maxLogSignal).toFloat().coerceIn(0.08f, 1f)
            }

            val cell = OrderBookHeatmapCell(
                exchange = venue,
                bandIndex = bIdx,
                executedMl = b.executedMl,
                fillCount = b.fillCount,
                buyExecutedMl = b.buyExecutedMl,
                sellExecutedMl = b.sellExecutedMl,
                restingBidMl = b.restingBidMl,
                restingAskMl = b.restingAskMl,
                totalDensityMl = totalCellMl,
                usdValue = cellUsd,
                buySharePercent = buyPct,
                dominantSide = domSide,
                normalizedIntensity = norm
            )
            builtCells[venue to bIdx] = cell
            if (rawSig > peakScore && totalCellMl > 0.0) {
                peakScore = rawSig
                peak = cell
            }
        }

        venueTotalsMl[venue] = vMl
        venueTotalsUsd[venue] = vUsd
        val vDirSum = vBuyMl + vSellMl
        venueBuyShare[venue] = if (vDirSum > 0.0) {
            ((vBuyMl / vDirSum) * 100.0).toInt().coerceIn(0, 100)
        } else {
            50
        }
    }

    // Build cross-market "ALL" summary cell for each of the 6 price bands
    val bandRawBuckets = Array(bandCount) { MutableBucket() }
    for (bIdx in 0 until bandCount) {
        val agg = bandRawBuckets[bIdx]
        for (venue in venues) {
            val b = buckets[venue to bIdx] ?: continue
            agg.executedMl += b.executedMl
            agg.fillCount += b.fillCount
            agg.buyExecutedMl += b.buyExecutedMl
            agg.sellExecutedMl += b.sellExecutedMl
            agg.restingBidMl += b.restingBidMl
            agg.restingAskMl += b.restingAskMl
        }
    }
    val maxBandLogSignal = bandRawBuckets
        .maxOfOrNull { kotlin.math.ln(1.0 + computeWeightedSignal(it)) }
        ?.coerceAtLeast(1e-6) ?: 1.0

    val bandSummaries = LinkedHashMap<Int, BandAggregateSummary>(bandCount)
    for (bIdx in 0 until bandCount) {
        val agg = bandRawBuckets[bIdx]
        val bandMid = bands.getOrNull(bIdx)?.midPrice?.takeIf { it > 0.0 } ?: refMid
        val bandMl = agg.executedMl + agg.restingBidMl + agg.restingAskMl
        val bandUsd = bandMl * bandMid
        val buySide = agg.buyExecutedMl + agg.restingBidMl
        val sellSide = agg.sellExecutedMl + agg.restingAskMl
        val dirSum = buySide + sellSide
        val buyPct = if (dirSum > 0.0) {
            ((buySide / dirSum) * 100.0).toInt().coerceIn(0, 100)
        } else {
            50
        }
        val domSide = when {
            dirSum <= 0.0 -> HeatmapDominantSide.NEUTRAL
            buyPct >= 55 -> HeatmapDominantSide.BUY_BID
            buyPct <= 45 -> HeatmapDominantSide.SELL_ASK
            else -> HeatmapDominantSide.NEUTRAL
        }
        val rawSig = computeWeightedSignal(agg)
        val norm = if (rawSig <= 0.0) {
            0f
        } else {
            (kotlin.math.ln(1.0 + rawSig) / maxBandLogSignal).toFloat().coerceIn(0.08f, 1f)
        }
        bandSummaries[bIdx] = BandAggregateSummary(
            bandIndex = bIdx,
            executedMl = agg.executedMl,
            fillCount = agg.fillCount,
            buyExecutedMl = agg.buyExecutedMl,
            sellExecutedMl = agg.sellExecutedMl,
            restingBidMl = agg.restingBidMl,
            restingAskMl = agg.restingAskMl,
            totalDensityMl = bandMl,
            usdValue = bandUsd,
            buySharePercent = buyPct,
            dominantSide = domSide,
            normalizedIntensity = norm
        )
    }

    val globalDirSum = globalBuySideMl + globalSellSideMl
    val overallBuyPct = if (globalDirSum > 0.0) {
        ((globalBuySideMl / globalDirSum) * 100.0).toInt().coerceIn(0, 100)
    } else {
        50
    }

    return OrderBookHeatmapState(
        bands = bands,
        venues = venues,
        allAvailableVenues = venues,
        cells = builtCells,
        bandSummaries = bandSummaries,
        venueTotalsMl = venueTotalsMl,
        venueTotalsUsd = venueTotalsUsd,
        venueBuySharePercent = venueBuyShare,
        referenceMidPrice = refMid,
        totalExecutedMl = totalExecMl,
        totalFillCount = totalFills,
        totalRestingDepthMl = totalRestingMl,
        totalDensityUsd = totalDensityUsd,
        overallBuySharePercent = overallBuyPct,
        peakCell = peak ?: builtCells[venues.first() to 2],
        responsiveOrderBookCount = effectiveOrderBooks.count { (_, s) -> s.bids.isNotEmpty() || s.asks.isNotEmpty() }
    )
}

data class BridgedEvmDexPoolSnapshot(
    val pairAddress: String,
    val chainId: String,
    val dexId: String,
    val displayName: String,
    val pairLabel: String,
    val tokenAddress: String,
    val priceUsd: Double,
    val liquidityUsd: Double,
    val volume24hUsd: Double,
    val buys24h: Int,
    val sells24h: Int,
    val pairUrl: String = "",
    val updatedAtMs: Long = System.currentTimeMillis()
)

data class DexBridgeVenueMetric(
    val venue: DexAndBridgeVenue,
    val activeOrderOrPoolCount: Int,
    val observedEventCount: Int,
    val volumeMl: Double,
    val liquidityUsd: Double,
    val statusLabel: String
)

data class DexBridgeTelemetrySummary(
    val venueMetrics: List<DexBridgeVenueMetric> = DexAndBridgeVenue.entries.map { v ->
        DexBridgeVenueMetric(
            venue = v,
            activeOrderOrPoolCount = 0,
            observedEventCount = 0,
            volumeMl = 0.0,
            liquidityUsd = 0.0,
            statusLabel = "AWAITING MAINNET EVENTS"
        )
    },
    val activeNativeDexOrders: Int = 0,
    val activeRioSwapHtlcs: Int = 0,
    val activeEvmPoolsCount: Int = 0,
    val totalDecentralizedVolumeMl: Double = 0.0,
    val totalDecentralizedLiquidityUsd: Double = 0.0,
    val decentralizedShareOfTrackedPct: Double = 0.0,
    val evmPools: List<BridgedEvmDexPoolSnapshot> = emptyList()
)

fun computeDexBridgeTelemetrySummary(
    trades: List<Trade>,
    flows: List<ExchangeFlow>,
    atomicSwapOrders: List<AtomicSwapOrder>,
    evmDexPools: List<BridgedEvmDexPoolSnapshot>,
    spotPriceUsd: Double
): DexBridgeTelemetrySummary {
    val safeSpot = spotPriceUsd.takeIf { it > 0.00001 } ?: 0.04
    val nativeOrders = atomicSwapOrders.filter {
        !it.isRealHtlcContract && it.dexOrBridgeVenue == DexAndBridgeVenue.NATIVE_DEX && it.mlAmount > 0.0
    }
    val htlcOrders = atomicSwapOrders.filter {
        (it.isRealHtlcContract || it.dexOrBridgeVenue == DexAndBridgeVenue.RIOSWAP_HTLC) && it.mlAmount > 0.0
    }

    val metrics = DexAndBridgeVenue.entries.map { venue ->
        val venueTrades = trades.filter { it.dexOrBridgeVenue == venue }
        val venueFlows = flows.filter { it.dexOrBridgeVenue == venue }
        when (venue) {
            DexAndBridgeVenue.NATIVE_DEX -> {
                val orderMl = nativeOrders.sumOf { it.mlAmount }
                // Avoid double counting projected mordr1 trades that already match orderIdBech32
                val orderIds = nativeOrders.mapTo(HashSet()) { it.orderIdBech32 }
                val extraTradeMl = venueTrades.filter { it.txHash !in orderIds }.sumOf { it.amount }
                val flowMl = venueFlows.sumOf { it.amount }
                val volMl = orderMl + extraTradeMl + flowMl
                val liqUsd = orderMl * safeSpot
                val events = nativeOrders.size + venueFlows.size
                DexBridgeVenueMetric(
                    venue = venue,
                    activeOrderOrPoolCount = nativeOrders.size,
                    observedEventCount = events,
                    volumeMl = volMl,
                    liquidityUsd = liqUsd,
                    statusLabel = if (events > 0) "${nativeOrders.size} LIVE ORDERS" else "SCANNING /order"
                )
            }
            DexAndBridgeVenue.RIOSWAP_HTLC -> {
                val orderMl = htlcOrders.sumOf { it.mlAmount }
                val orderIds = htlcOrders.mapTo(HashSet()) { it.orderIdBech32 }
                val extraTradeMl = venueTrades.filter { it.txHash !in orderIds }.sumOf { it.amount }
                val flowMl = venueFlows.sumOf { it.amount }
                val volMl = orderMl + extraTradeMl + flowMl
                val liqUsd = orderMl * safeSpot
                val events = htlcOrders.size + venueFlows.size
                DexBridgeVenueMetric(
                    venue = venue,
                    activeOrderOrPoolCount = htlcOrders.size,
                    observedEventCount = events,
                    volumeMl = volMl,
                    liquidityUsd = liqUsd,
                    statusLabel = if (events > 0) "${htlcOrders.size} ACTIVE HTLCs" else "SCANNING HTLC UTXOs"
                )
            }
            DexAndBridgeVenue.EVM_BRIDGE_DEX -> {
                val poolVolMl = evmDexPools.sumOf { p ->
                    val px = p.priceUsd.takeIf { it > 0.00001 } ?: safeSpot
                    p.volume24hUsd / px
                }
                val poolLiqUsd = evmDexPools.sumOf { it.liquidityUsd }
                val poolTxns = evmDexPools.sumOf { it.buys24h + it.sells24h }
                val onChainMl = venueTrades.sumOf { it.amount } + venueFlows.sumOf { it.amount }
                val events = venueFlows.size + venueTrades.size + poolTxns
                DexBridgeVenueMetric(
                    venue = venue,
                    activeOrderOrPoolCount = evmDexPools.size,
                    observedEventCount = events,
                    volumeMl = poolVolMl + onChainMl,
                    liquidityUsd = poolLiqUsd + (venueFlows.sumOf { it.totalUsd }),
                    statusLabel = when {
                        evmDexPools.isNotEmpty() -> "${evmDexPools.size} LIVE EVM POOLS"
                        events > 0 -> "$events MLS-01 BRIDGE TXS"
                        else -> "LEGACY ERC-20 EXCLUDED"
                    }
                )
            }
            DexAndBridgeVenue.ZK_THUNDER_BRIDGE -> {
                val onChainMl = venueTrades.sumOf { it.amount } + venueFlows.sumOf { it.amount }
                val events = venueFlows.size + venueTrades.size
                DexBridgeVenueMetric(
                    venue = venue,
                    activeOrderOrPoolCount = events,
                    observedEventCount = events,
                    volumeMl = onChainMl,
                    liquidityUsd = onChainMl * safeSpot,
                    statusLabel = if (events > 0) "$events L3 ROLLUP TXS" else "MONITORING L3 ANCHORS"
                )
            }
            DexAndBridgeVenue.KYA_AGENT_SETTLEMENT -> {
                val onChainMl = venueTrades.sumOf { it.amount } + venueFlows.sumOf { it.amount }
                val events = venueFlows.size + venueTrades.size
                DexBridgeVenueMetric(
                    venue = venue,
                    activeOrderOrPoolCount = events,
                    observedEventCount = events,
                    volumeMl = onChainMl,
                    liquidityUsd = onChainMl * safeSpot,
                    statusLabel = if (events > 0) "$events KYA AGENT TXS" else "KYA CREDENTIAL HOOK READY"
                )
            }
            DexAndBridgeVenue.AI_COPERNICUS_MWS -> {
                val onChainMl = venueTrades.sumOf { it.amount } + venueFlows.sumOf { it.amount }
                val events = venueFlows.size + venueTrades.size
                DexBridgeVenueMetric(
                    venue = venue,
                    activeOrderOrPoolCount = events,
                    observedEventCount = events,
                    volumeMl = onChainMl,
                    liquidityUsd = onChainMl * safeSpot,
                    statusLabel = if (events > 0) "$events MWS / AI TXS" else "MWS / COPERNICUS READY"
                )
            }
        }
    }

    val totalDecentralizedMl = metrics.sumOf { it.volumeMl }
    val totalDecentralizedLiqUsd = metrics.sumOf { it.liquidityUsd }
    val totalCexMl = trades.filter { it.dexOrBridgeVenue == null }.sumOf { it.amount } +
        flows.filter { it.dexOrBridgeVenue == null }.sumOf { it.amount }
    val denomMl = totalDecentralizedMl + totalCexMl
    val sharePct = if (denomMl > 0.0) ((totalDecentralizedMl / denomMl) * 100.0).coerceIn(0.0, 100.0) else 0.0

    return DexBridgeTelemetrySummary(
        venueMetrics = metrics,
        activeNativeDexOrders = nativeOrders.size,
        activeRioSwapHtlcs = htlcOrders.size,
        activeEvmPoolsCount = evmDexPools.size,
        totalDecentralizedVolumeMl = totalDecentralizedMl,
        totalDecentralizedLiquidityUsd = totalDecentralizedLiqUsd,
        decentralizedShareOfTrackedPct = sharePct,
        evmPools = evmDexPools
    )
}




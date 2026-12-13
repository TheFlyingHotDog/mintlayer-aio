package com.example.wallet

import com.example.data.model.MintlayerNetwork
import java.math.BigDecimal
import java.math.BigInteger

enum class WalletTxConfirmationStatus(val badgeText: String) {
    MEMPOOL("MEMPOOL"),
    CONFIRMED("CONFIRMED")
}

enum class WalletTxActionType(val label: String, val shortTag: String) {
    SENT("Sent ML", "SENT"),
    RECEIVED("Received ML", "RECEIVED"),
    SELF_TRANSFER("Self-Transfer / Consolidate", "SELF"),
    STAKED_DELEGATION("Staked / Delegated (mdelg1)", "STAKED"),
    WITHDRAWN_DELEGATION("Withdrawn from Delegation", "UNSTAKED"),
    DEX_ORDER_CREATE("Native DEX Create Order (mordr1)", "DEX CREATE"),
    DEX_ORDER_FILL("Native DEX Fill Order (mordr1)", "DEX FILL"),
    DEX_ORDER_CONCLUDE("Native DEX Conclude Order (mordr1)", "DEX CLOSE"),
    HTLC_ATOMIC_SWAP("HTLC Atomic Swap", "HTLC SWAP"),
    EVM_BRIDGE("EVM Bridge Transfer", "EVM BRIDGE"),
    TOKEN_TRANSFER("MLS-01 Token / NFT Transfer", "MLS-01"),
    ON_CHAIN_CONTRACT("On-Chain Protocol Tx", "PROTOCOL"),
    BTC_SENT("Sent Bitcoin (BTC)", "BTC SENT"),
    BTC_RECEIVED("Received Bitcoin (BTC)", "BTC RECV"),
    BTC_HTLC_SWAP("Bitcoin HTLC Atomic Swap", "BTC HTLC")
}

data class WalletTxTokenDelta(
    val tokenId: String,
    val symbol: String,
    val decimals: Int,
    val netAtoms: BigInteger
) {
    fun formattedSigned(): String {
        val sign = if (netAtoms >= BigInteger.ZERO) "+" else "-"
        val absStr = WalletAssetHolding.formatAtomsWithDecimals(netAtoms.abs(), decimals)
        return "$sign$absStr ${symbol.ifBlank { tokenId.take(10) }}"
    }
}

data class DecodedTxInputItem(
    val index: Int,
    val inputType: String,
    val sourceOutpoint: String = "",
    val address: String = "",
    val isOwnDerivedAddress: Boolean = false,
    val derivedPathLabel: String? = null,
    val coinAtoms: BigInteger = BigInteger.ZERO,
    val tokenId: String? = null,
    val tokenSymbol: String? = null,
    val tokenAtoms: BigInteger = BigInteger.ZERO,
    val delegationId: String? = null,
    val orderId: String? = null,
    val coinSymbol: String = "ML",
    val coinDecimals: Int = 11,
    val sourceTxId: String = "",
    val sourceVout: Int = -1,
    val sequence: Long = 0xFFFFFFFFL
) {
    val coinMl: Double get() = MintlayerNetwork.atomsBigIntegerToDecimalMl(coinAtoms)

    fun formattedCoinAmount(): String {
        return if (coinSymbol.equals("BTC", ignoreCase = true)) {
            val bd = java.math.BigDecimal(coinAtoms).divide(
                java.math.BigDecimal.TEN.pow(coinDecimals.coerceIn(0, 18)),
                coinDecimals.coerceIn(0, 8),
                java.math.RoundingMode.HALF_UP
            )
            "${bd.toPlainString()} BTC"
        } else {
            "${String.format(java.util.Locale.US, "%,.4f", coinMl)} $coinSymbol"
        }
    }
}

data class DecodedTxOutputItem(
    val index: Int,
    val outputType: String,
    val address: String = "",
    val isOwnDerivedAddress: Boolean = false,
    val derivedPathLabel: String? = null,
    val coinAtoms: BigInteger = BigInteger.ZERO,
    val tokenId: String? = null,
    val tokenSymbol: String? = null,
    val tokenAtoms: BigInteger = BigInteger.ZERO,
    val poolId: String? = null,
    val delegationId: String? = null,
    val orderId: String? = null,
    val lockSummary: String? = null,
    val coinSymbol: String = "ML",
    val coinDecimals: Int = 11,
    val sourceTxId: String = "",
    val sourceVout: Int = -1,
    val sequence: Long = 0xFFFFFFFFL
) {
    val coinMl: Double get() = MintlayerNetwork.atomsBigIntegerToDecimalMl(coinAtoms)

    fun formattedCoinAmount(): String {
        return if (coinSymbol.equals("BTC", ignoreCase = true)) {
            val bd = java.math.BigDecimal(coinAtoms).divide(
                java.math.BigDecimal.TEN.pow(coinDecimals.coerceIn(0, 18)),
                coinDecimals.coerceIn(0, 8),
                java.math.RoundingMode.HALF_UP
            )
            "${bd.toPlainString()} BTC"
        } else {
            "${String.format(java.util.Locale.US, "%,.4f", coinMl)} $coinSymbol"
        }
    }
}

data class DecodedStakingTxMeta(
    val poolId: String = "",
    val delegationId: String = "",
    val actionSummary: String = "",
    val maturityLockNote: String = ""
)

data class DecodedDexTxMeta(
    val orderId: String = "",
    val actionSummary: String = "",
    val giveAssetLabel: String = "",
    val askAssetLabel: String = ""
)

data class BtcRbfMetadata(
    val isRbfSignaled: Boolean = false,
    val vsizeBytes: Long = 0L,
    val feeRateSatPerVb: Double = 0.0,
    val allInputsOwn: Boolean = false,
    val canRbfBump: Boolean = false
)

/**
 * Unified, mobile-first Mintlayer transaction detail record shared directly between:
 *  - Phase 2: Non-Custodial HD Wallet Merged Activity Feed & Transaction Detail Sheet
 *  - Phase 5: Built-In Mobile Block Explorer arbitrary `tx_id` inspection
 */
data class TransactionDetailRecord(
    val txId: String,
    val status: WalletTxConfirmationStatus,
    val confirmations: Long = 0L,
    val blockHeight: Long? = null,
    val blockId: String? = null,
    val timestampMs: Long,
    val actionType: WalletTxActionType,
    val netMlDeltaAtoms: BigInteger,
    val feeAtoms: BigInteger,
    val counterpartyPrimary: String = "",
    val tokenDeltas: List<WalletTxTokenDelta> = emptyList(),
    val inputs: List<DecodedTxInputItem> = emptyList(),
    val outputs: List<DecodedTxOutputItem> = emptyList(),
    val stakingMeta: DecodedStakingTxMeta? = null,
    val dexMeta: DecodedDexTxMeta? = null,
    val memoOrNote: String = "",
    // Dual-Chain Native Bitcoin (BTC) fields (defaulted to ML for backward compatibility)
    val assetSymbol: String = "ML",
    val btcNetSats: Long = 0L,
    val btcFeeSats: Long = 0L,
    val btcRbfMeta: BtcRbfMetadata? = null
) {
    val isBitcoinTx: Boolean get() = assetSymbol.equals("BTC", ignoreCase = true)
    val netMlDelta: Double get() = MintlayerNetwork.atomsBigIntegerToDecimalMl(netMlDeltaAtoms)
    val feeMl: Double get() = MintlayerNetwork.atomsBigIntegerToDecimalMl(feeAtoms)
    val netBtcDelta: Double get() = btcNetSats / 100_000_000.0
    val feeBtc: Double get() = btcFeeSats / 100_000_000.0
    val isPendingMempool: Boolean get() = status == WalletTxConfirmationStatus.MEMPOOL

    fun formattedNetBtcExact(): String {
        val sign = when {
            btcNetSats > 0L -> "+"
            btcNetSats < 0L -> "-"
            else -> ""
        }
        val absBd = BigDecimal(BigInteger.valueOf(btcNetSats).abs()).movePointLeft(8)
        return "$sign${absBd.toPlainString()} BTC"
    }

    fun formattedFeeBtcExact(): String {
        val feeBd = BigDecimal(BigInteger.valueOf(btcFeeSats.coerceAtLeast(0L))).movePointLeft(8)
        return "${feeBd.toPlainString()} BTC"
    }
}

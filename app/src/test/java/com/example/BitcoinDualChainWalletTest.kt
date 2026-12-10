package com.example

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import com.example.ui.components.NonCustodialWalletCard
import com.example.ui.dialogs.BitcoinReceiveBottomSheet
import com.example.ui.dialogs.BitcoinSendBottomSheet
import com.example.ui.theme.MyApplicationTheme
import com.example.wallet.BitcoinAddressType
import com.example.wallet.BitcoinCryptoEngine
import com.example.wallet.BitcoinEsploraPort
import com.example.wallet.BitcoinFeeRecommendations
import com.example.wallet.BitcoinUtxoInputSpec
import com.example.wallet.BitcoinWalletSnapshot
import com.example.wallet.BitcoinWalletSyncAndTxEngine
import com.example.wallet.EsploraAddressStats
import com.example.wallet.EsploraUtxoItem
import com.example.wallet.HdChainType
import com.example.wallet.MintlayerHtlcSwapEngine
import com.example.wallet.NonCustodialVaultProfile
import com.example.wallet.TransactionDetailRecord
import com.example.wallet.WalletTxActionType
import com.example.wallet.WalletTxConfirmationStatus
import java.math.BigInteger
import kotlinx.coroutines.test.runTest
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class BitcoinDualChainWalletTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    // Official BIP-39 / BIP-84 / BIP-49 standard 12-word test vector mnemonic
    private val bipVectorMnemonic =
        "abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon about"

    @Test
    fun `BitcoinCryptoEngine matches official Mojito BIP-84 bc1q and BIP-49 3-prefix Mainnet test vectors`() {
        val derived = BitcoinCryptoEngine.deriveMainnetAccounts(bipVectorMnemonic, passphrase = null)

        // Official BIP-84 Mainnet m/84'/0'/0'/0/0 vector
        assertEquals("bc1qcr8te4kr609gcawutmrza0j4xv80jy8z306fyu", derived.primarySegwitAddress)
        // Official BIP-49 Mainnet m/49'/0'/0'/0/0 vector
        assertEquals("37VucYSaXLCAsxYyAPfbSi9eh4iEcbShgf", derived.primaryNestedSegwitAddress)
        assertTrue(derived.segwitZpub.startsWith("zpub"))
        assertTrue(derived.nestedSegwitYpub.startsWith("ypub"))

        // Verify watch-only xpub derivation matches private derivation identically
        assertEquals(
            derived.primarySegwitAddress,
            BitcoinCryptoEngine.deriveAddressFromAccountXpub(derived.segwitZpub, BitcoinAddressType.NATIVE_SEGWIT_BIP84, HdChainType.EXTERNAL, 0)
        )
        assertEquals(
            derived.primaryNestedSegwitAddress,
            BitcoinCryptoEngine.deriveAddressFromAccountXpub(derived.nestedSegwitYpub, BitcoinAddressType.NESTED_SEGWIT_BIP49, HdChainType.EXTERNAL, 0)
        )

        // Validate sending to bc1q, 3..., and external bc1p Taproot recipients is allowed
        assertTrue(BitcoinCryptoEngine.isValidMainnetAddress(derived.primarySegwitAddress))
        assertTrue(BitcoinCryptoEngine.isValidMainnetAddress(derived.primaryNestedSegwitAddress))
        assertTrue(BitcoinCryptoEngine.isValidMainnetAddress("bc1p5cyxnuxmeuwuvkwfem96lqzszd02n6xdcjrs20cac6yqjjwudpxqkedrcr"))
        assertFalse(BitcoinCryptoEngine.isValidMainnetAddress("mtc1qinvalidbtcaddress"))
    }

    @Test
    fun `BitcoinWalletSyncAndTxEngine scans BIP-84 and BIP-49 with 20-address gap limit and aggregates Mojito 3-prefix balances`() = runTest {
        val derived = BitcoinCryptoEngine.deriveMainnetAccounts(bipVectorMnemonic, passphrase = null)
        // Place funds at BIP-84 external 0/0 AND BIP-49 external 0/2 (testing multi-index 20-gap discovery!)
        val bip84Addr0 = derived.primarySegwitAddress
        val bip49Addr2 = BitcoinCryptoEngine.deriveAddressFromAccountXpub(
            derived.nestedSegwitYpub,
            BitcoinAddressType.NESTED_SEGWIT_BIP49,
            HdChainType.EXTERNAL,
            2
        )
        assertTrue(bip49Addr2.startsWith("3"))

        val fakeEsplora = object : BitcoinEsploraPort {
            override suspend fun fetchAddressStats(address: String): EsploraAddressStats = when (address) {
                bip84Addr0 -> EsploraAddressStats(address, confirmedFundedSats = 200_000L, confirmedTxCount = 1)
                bip49Addr2 -> EsploraAddressStats(address, confirmedFundedSats = 75_000L, confirmedTxCount = 1)
                else -> EsploraAddressStats(address)
            }

            override suspend fun fetchAddressUtxos(address: String): List<EsploraUtxoItem> = when (address) {
                bip84Addr0 -> listOf(EsploraUtxoItem("11".repeat(32), 0, 200_000L, true, 880_000L))
                bip49Addr2 -> listOf(EsploraUtxoItem("22".repeat(32), 1, 75_000L, true, 880_010L))
                else -> emptyList()
            }

            override suspend fun fetchAddressTxsJson(address: String): JSONArray = JSONArray()
            override suspend fun fetchRecommendedFees(): BitcoinFeeRecommendations = BitcoinFeeRecommendations()
            override suspend fun fetchChainTipHeight(): Long = 880_100L
            override suspend fun fetchBtcSpotPriceUsd(): Double = 95_000.0
            override suspend fun broadcastRawTx(rawTxHex: String): Result<String> = Result.success("ff".repeat(32))
        }

        val profile = NonCustodialVaultProfile(
            walletName = "Mojito Parity Vault",
            primaryReceiveAddress = "mtc1qprimaryvaultaddress00000000000000000000",
            accountPubKeyHex = "02".repeat(33),
            wordCount = 12,
            hasPassphrase = false,
            createdAtMs = 1_700_000_000_000L,
            btcSegwitZpub = derived.segwitZpub,
            btcNestedSegwitYpub = derived.nestedSegwitYpub,
            primaryBtcSegwitAddress = derived.primarySegwitAddress,
            primaryBtcNestedSegwitAddress = derived.primaryNestedSegwitAddress,
            primaryBtcSegwitPubKeyHex = derived.primarySegwitPubKeyHex
        )

        val engine = BitcoinWalletSyncAndTxEngine(esplora = fakeEsplora, gapLimit = 20)
        val snap = engine.syncBitcoinWallet(profile)

        // Both BIP-84 (200k) and BIP-49 (75k) detected and combined!
        assertEquals(275_000L, snap.confirmedSats)
        assertEquals(275_000L, snap.totalSats)
        assertEquals(2, snap.spendableUtxos.size)
        assertEquals(1, snap.nextUnusedSegwitReceiveIndex)
        assertEquals(3, snap.nextUnusedNestedSegwitReceiveIndex)
        // Verify 20-gap discovery scanned at least 20 consecutive unused addresses after index 2 on BIP-49 external
        val bip49ExternalScanned = snap.derivedAddresses.count {
            it.addressType == BitcoinAddressType.NESTED_SEGWIT_BIP49 && it.chainType == HdChainType.EXTERNAL
        }
        assertTrue("20-gap discovery must scan >= 23 addresses when index 2 is used, got $bip49ExternalScanned", bip49ExternalScanned >= 23)
    }

    @Test
    fun `BitcoinCryptoEngine signs mixed BIP-84 P2WPKH and BIP-49 P2SH-P2WPKH UTXOs sending to external bc1p Taproot`() {
        val derived = BitcoinCryptoEngine.deriveMainnetAccounts(bipVectorMnemonic, passphrase = null)
        val changeAddr = BitcoinCryptoEngine.deriveAddressFromAccountXpub(
            derived.segwitZpub,
            BitcoinAddressType.NATIVE_SEGWIT_BIP84,
            HdChainType.CHANGE,
            0
        )
        val snap = BitcoinWalletSnapshot(
            primarySegwitAddress = derived.primarySegwitAddress,
            primaryNestedSegwitAddress = derived.primaryNestedSegwitAddress,
            primarySegwitPubKeyHex = derived.primarySegwitPubKeyHex,
            nextUnusedSegwitReceiveAddress = derived.primarySegwitAddress,
            nextUnusedSegwitReceiveIndex = 0,
            nextUnusedNestedSegwitReceiveAddress = derived.primaryNestedSegwitAddress,
            nextUnusedNestedSegwitReceiveIndex = 0,
            nextUnusedSegwitChangeAddress = changeAddr,
            nextUnusedSegwitChangeIndex = 0,
            confirmedSats = 150_000L,
            unconfirmedDeltaSats = 0L,
            chainTipHeight = 880_000L,
            btcSpotPriceUsd = 95_000.0,
            recommendedFees = BitcoinFeeRecommendations(fastestFeeSatPerVb = 20, halfHourFeeSatPerVb = 12, hourFeeSatPerVb = 8, economyFeeSatPerVb = 4),
            derivedAddresses = emptyList(),
            spendableUtxos = listOf(
                BitcoinUtxoInputSpec(
                    txid = "11".repeat(32),
                    vout = 0,
                    valueSats = 100_000L,
                    address = derived.primarySegwitAddress,
                    addressType = BitcoinAddressType.NATIVE_SEGWIT_BIP84,
                    chainType = HdChainType.EXTERNAL,
                    keyIndex = 0,
                    confirmed = true
                ),
                BitcoinUtxoInputSpec(
                    txid = "22".repeat(32),
                    vout = 1,
                    valueSats = 50_000L,
                    address = derived.primaryNestedSegwitAddress,
                    addressType = BitcoinAddressType.NESTED_SEGWIT_BIP49,
                    chainType = HdChainType.EXTERNAL,
                    keyIndex = 0,
                    confirmed = true
                )
            ),
            transactions = emptyList()
        )

        val engine = BitcoinWalletSyncAndTxEngine()
        // Sending 120,000 sats to an external Taproot (bc1p...) recipient spends BOTH BIP-84 and BIP-49 UTXOs!
        val externalTaprootRecipient = "bc1p5cyxnuxmeuwuvkwfem96lqzszd02n6xdcjrs20cac6yqjjwudpxqkedrcr"
        val planRes = engine.prepareBtcSend(
            snapshot = snap,
            recipientAddress = externalTaprootRecipient,
            amountSats = 120_000L,
            feeRateSatPerVb = 10
        )
        assertTrue("BTC send plan to external bc1p should succeed: ${planRes.exceptionOrNull()}", planRes.isSuccess)
        val plan = planRes.getOrThrow()
        assertEquals(2, plan.selectedInputs.size)
        assertEquals(150_000L - 120_000L - plan.feeSats, plan.changeSats)

        val signed = BitcoinCryptoEngine.buildAndSignTransaction(
            mnemonic = bipVectorMnemonic,
            passphrase = null,
            inputs = plan.selectedInputs,
            outputs = plan.outputs
        )
        assertEquals(64, signed.txid.length)
        assertTrue("Signed raw BTC tx hex should be non-empty", signed.rawTxHex.length > 200)
        assertEquals(plan.feeSats, signed.feeSats)
    }

    @Test
    fun `Bitcoin P2WSH HTLC contract builds deterministic bc1q P2WSH and signs both Claim and CSV Refund`() {
        val derived = BitcoinCryptoEngine.deriveMainnetAccounts(bipVectorMnemonic, passphrase = null)
        val secretPair = MintlayerHtlcSwapEngine.generateSwapSecretPair()

        val contract = BitcoinCryptoEngine.buildBtcHtlcContract(
            secretHashHex = secretPair.sha256HashHex,
            spendPubKeyHex = derived.primarySegwitPubKeyHex,
            refundPubKeyHex = derived.primarySegwitPubKeyHex,
            refundCsvBlocks = 72
        )
        assertTrue("P2WSH HTLC address must start with bc1q and be 62 chars", contract.p2wshAddress.startsWith("bc1q") && contract.p2wshAddress.length == 62)
        assertTrue(contract.witnessScriptHex.contains(secretPair.sha256HashHex))

        val claimed = BitcoinCryptoEngine.buildAndSignBtcHtlcClaim(
            mnemonic = bipVectorMnemonic,
            passphrase = null,
            htlcTxid = "aa".repeat(32),
            htlcVout = 0,
            htlcAmountSats = 250_000L,
            witnessScriptHex = contract.witnessScriptHex,
            secretPreimageHex = secretPair.secretPreimageHex,
            signerChainType = HdChainType.EXTERNAL,
            signerKeyIndex = 0,
            destinationAddress = derived.primarySegwitAddress,
            feeSats = 2_000L
        )
        assertEquals(64, claimed.txid.length)
        assertTrue("Claim raw tx must carry the revealed secret preimage in witness", claimed.rawTxHex.contains(secretPair.secretPreimageHex))

        val refunded = BitcoinCryptoEngine.buildAndSignBtcHtlcRefund(
            mnemonic = bipVectorMnemonic,
            passphrase = null,
            htlcTxid = "aa".repeat(32),
            htlcVout = 0,
            htlcAmountSats = 250_000L,
            witnessScriptHex = contract.witnessScriptHex,
            refundCsvBlocks = 72,
            signerChainType = HdChainType.EXTERNAL,
            signerKeyIndex = 0,
            destinationAddress = derived.primarySegwitAddress,
            feeSats = 2_000L
        )
        assertEquals(64, refunded.txid.length)
        assertTrue(refunded.rawTxHex.isNotBlank())
    }

    @Test
    fun `BitcoinReceiveBottomSheet defaults to bc1q BIP-84 with optional 3-prefix BIP-49 toggle and no bc1p`() {
        val derived = BitcoinCryptoEngine.deriveMainnetAccounts(bipVectorMnemonic, passphrase = null)
        composeTestRule.setContent {
            MyApplicationTheme {
                BitcoinReceiveBottomSheet(
                    segwitAddress = derived.primarySegwitAddress,
                    segwitPath = "m/84'/0'/0'/0/0",
                    nestedSegwitAddress = derived.primaryNestedSegwitAddress,
                    nestedSegwitPath = "m/49'/0'/0'/0/0",
                    onDismiss = {}
                )
            }
        }

        // Default is BIP-84 bc1q
        assertTrue(
            composeTestRule.onAllNodesWithText(derived.primarySegwitAddress, substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        )
        // No Taproot bc1p toggle on Receive
        assertTrue(
            composeTestRule.onAllNodesWithText("Taproot", substring = true)
                .fetchSemanticsNodes().isEmpty()
        )
        // Toggle to BIP-49 3... legacy compatibility
        composeTestRule.onNodeWithTag("btc_recv_type_NESTED_SEGWIT_BIP49").performClick()
        assertTrue(
            composeTestRule.onAllNodesWithText(derived.primaryNestedSegwitAddress, substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        )
    }

    @Test
    fun `BitcoinSendBottomSheet supports Mojito Slow-Medium-Fast and Custom sat-vB fee presets`() {
        val derived = BitcoinCryptoEngine.deriveMainnetAccounts(bipVectorMnemonic, passphrase = null)
        val btcSnap = BitcoinWalletSnapshot(
            primarySegwitAddress = derived.primarySegwitAddress,
            primaryNestedSegwitAddress = derived.primaryNestedSegwitAddress,
            primarySegwitPubKeyHex = derived.primarySegwitPubKeyHex,
            nextUnusedSegwitReceiveAddress = derived.primarySegwitAddress,
            nextUnusedSegwitReceiveIndex = 0,
            nextUnusedNestedSegwitReceiveAddress = derived.primaryNestedSegwitAddress,
            nextUnusedNestedSegwitReceiveIndex = 0,
            nextUnusedSegwitChangeAddress = derived.primarySegwitAddress,
            nextUnusedSegwitChangeIndex = 0,
            confirmedSats = 500_000L,
            unconfirmedDeltaSats = 0L,
            chainTipHeight = 880_000L,
            btcSpotPriceUsd = 96_000.0,
            recommendedFees = BitcoinFeeRecommendations(fastestFeeSatPerVb = 22, halfHourFeeSatPerVb = 14, hourFeeSatPerVb = 8, economyFeeSatPerVb = 5),
            derivedAddresses = emptyList(),
            spendableUtxos = listOf(
                BitcoinUtxoInputSpec(
                    txid = "44".repeat(32),
                    vout = 0,
                    valueSats = 500_000L,
                    address = derived.primarySegwitAddress,
                    addressType = BitcoinAddressType.NATIVE_SEGWIT_BIP84,
                    chainType = HdChainType.EXTERNAL,
                    keyIndex = 0,
                    confirmed = true
                )
            ),
            transactions = emptyList()
        )
        val engine = BitcoinWalletSyncAndTxEngine()

        composeTestRule.setContent {
            MyApplicationTheme {
                BitcoinSendBottomSheet(
                    snapshot = btcSnap,
                    onDismiss = {},
                    onPrepareSend = { recip, sats, rate, cb ->
                        cb(engine.prepareBtcSend(btcSnap, recip, sats, rate))
                    },
                    onSignAndBroadcast = { _, _ -> },
                    onInspectBroadcastTx = {}
                )
            }
        }

        // Verify Slow / Medium / Fast / Custom presets are present
        composeTestRule.onNodeWithTag("btc_fee_preset_slow").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("btc_fee_preset_medium").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("btc_fee_preset_fast").performScrollTo().assertIsDisplayed()

        // Test Custom sat/vB input (35 sat/vB)
        composeTestRule.onNodeWithTag("btc_send_recipient_input").performTextInput("bc1p5cyxnuxmeuwuvkwfem96lqzszd02n6xdcjrs20cac6yqjjwudpxqkedrcr")
        composeTestRule.onNodeWithTag("btc_send_amount_input").performTextInput("0.001")
        composeTestRule.onNodeWithTag("btc_fee_preset_custom").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("btc_fee_custom_input").performScrollTo().performTextClearance()
        composeTestRule.onNodeWithTag("btc_fee_custom_input").performTextInput("35")
        composeTestRule.onNodeWithTag("btc_send_prepare_btn").performScrollTo().performClick()

        composeTestRule.onNodeWithTag("btc_send_presign_card").performScrollTo().assertIsDisplayed()
        assertTrue(
            composeTestRule.onAllNodesWithText("35 sat/vB", substring = true).fetchSemanticsNodes().isNotEmpty()
        )
    }

    @Test
    fun `Wallet BTC Asset Card and unified BTC activity filter render accurately`() {
        val derived = BitcoinCryptoEngine.deriveMainnetAccounts(bipVectorMnemonic, passphrase = null)
        val btcSnap = BitcoinWalletSnapshot(
            primarySegwitAddress = derived.primarySegwitAddress,
            primaryNestedSegwitAddress = derived.primaryNestedSegwitAddress,
            primarySegwitPubKeyHex = derived.primarySegwitPubKeyHex,
            nextUnusedSegwitReceiveAddress = derived.primarySegwitAddress,
            nextUnusedSegwitReceiveIndex = 0,
            nextUnusedNestedSegwitReceiveAddress = derived.primaryNestedSegwitAddress,
            nextUnusedNestedSegwitReceiveIndex = 0,
            nextUnusedSegwitChangeAddress = derived.primarySegwitAddress,
            nextUnusedSegwitChangeIndex = 0,
            confirmedSats = 50_000_000L,
            unconfirmedDeltaSats = 100_000L,
            chainTipHeight = 880_000L,
            btcSpotPriceUsd = 96_000.0,
            recommendedFees = BitcoinFeeRecommendations(),
            derivedAddresses = emptyList(),
            spendableUtxos = emptyList(),
            transactions = emptyList()
        )
        val btcTxRow = TransactionDetailRecord(
            txId = "bb".repeat(32),
            status = WalletTxConfirmationStatus.MEMPOOL,
            timestampMs = System.currentTimeMillis(),
            actionType = WalletTxActionType.BTC_RECEIVED,
            netMlDeltaAtoms = BigInteger.ZERO,
            feeAtoms = BigInteger.ZERO,
            counterpartyPrimary = derived.primarySegwitAddress,
            assetSymbol = "BTC",
            btcNetSats = 100_000L,
            btcFeeSats = 1_200L
        )
        val profile = NonCustodialVaultProfile(
            walletName = "Mojito Dual-Chain Vault",
            primaryReceiveAddress = "mtc1qprimaryvaultaddress00000000000000000000",
            accountPubKeyHex = "02".repeat(33),
            wordCount = 12,
            hasPassphrase = false,
            createdAtMs = 1_700_000_000_000L,
            btcSegwitZpub = derived.segwitZpub,
            btcNestedSegwitYpub = derived.nestedSegwitYpub,
            primaryBtcSegwitAddress = derived.primarySegwitAddress,
            primaryBtcNestedSegwitAddress = derived.primaryNestedSegwitAddress
        )

        composeTestRule.setContent {
            MyApplicationTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    NonCustodialWalletCard(
                        profile = profile,
                        snapshot = null,
                        txHistory = listOf(btcTxRow),
                        spotPriceUsd = 0.05,
                        isSyncing = false,
                        statusMessage = null,
                        onOpenCreateWallet = {},
                        onOpenImportWallet = {},
                        onSyncNow = {},
                        onOpenSend = {},
                        onOpenReceive = {},
                        onOpenSecurity = {},
                        onSelectTransaction = {},
                        btcSnapshot = btcSnap
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag("btc_wallet_asset_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("wallet_activity_filter_BTC").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("wallet_tx_row_${"bb".repeat(32)}").performScrollTo().assertIsDisplayed()
    }
}

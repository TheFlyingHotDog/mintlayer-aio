package com.example

import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.SavedAddressFolderStore
import com.example.data.model.MintlayerBech32mCodec
import com.example.ui.screens.WalletExplorerScreen
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.viewmodel.MintlayerSurveillanceViewModel
import com.example.wallet.DerivedAccountKeyMaterial
import com.example.wallet.MintlayerCryptoEngine
import com.example.wallet.SignedTransferTransactionResult
import com.example.wallet.SpendableUtxoInputSpec
import com.example.wallet.TransferOutputSpec
import com.example.wallet.WalletVaultManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.security.MessageDigest

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class MultiAccountAndFoldersTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private class FakeCryptoEngine : MintlayerCryptoEngine {
        override fun deriveMainnetAccount(mnemonic: String, passphrase: String?): DerivedAccountKeyMaterial {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest("$mnemonic|${passphrase.orEmpty()}".toByteArray(Charsets.UTF_8))
            val hex = digest.joinToString("") { "%02x".format(it) }
            return DerivedAccountKeyMaterial(
                accountPrivKeyBlob = digest.copyOf(),
                accountPubKeyBlob = digest.copyOf(),
                primaryReceiveAddress = "mtc1q${hex.take(36)}"
            )
        }

        override fun deriveReceivingAddress(accountPubKeyBlob: ByteArray, index: Int): String =
            "mtc1qrecv$index"

        override fun deriveChangeAddress(accountPubKeyBlob: ByteArray, index: Int): String =
            "mtc1qchg$index"

        override fun estimateTransferSizeBytes(
            inputs: List<SpendableUtxoInputSpec>,
            outputs: List<TransferOutputSpec>
        ): Long = 250L

        override fun buildAndSignTransfer(
            mnemonic: String,
            passphrase: String?,
            inputs: List<SpendableUtxoInputSpec>,
            outputs: List<TransferOutputSpec>,
            inclusionBlockHeight: Long
        ): SignedTransferTransactionResult = SignedTransferTransactionResult("00", "00", 250L)
    }

    private val mnemonicOne =
        "abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon about"
    private val mnemonicTwo =
        "legal winner thank year wave sausage worth useful legal winner thank yellow"

    @Test
    fun multiAccountCreateSwitchRenameDedupeAndRemoveWorksCleanly() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val vault = WalletVaultManager(
            context = context,
            cryptoEngine = FakeCryptoEngine(),
            keyProvider = TestVaultKeyProviders.inMemoryWalletKeyProvider()
        )
        vault.wipeVault()

        val acc1 = vault.createOrImportVault(mnemonicOne, walletName = "Main Account").getOrThrow()
        val acc2 = vault.createOrImportVault(mnemonicTwo, walletName = "Staking Vault").getOrThrow()

        assertNotEquals(acc1.accountId, acc2.accountId)
        assertNotEquals(acc1.primaryReceiveAddress, acc2.primaryReceiveAddress)
        assertEquals(2, vault.listAccounts().size)
        assertEquals(acc2.accountId, vault.getActiveAccountId())

        // Re-importing account 1 updates & activates without creating a 3rd duplicate
        val reimported1 = vault.createOrImportVault(mnemonicOne, walletName = "Primary Wallet").getOrThrow()
        assertEquals(2, vault.listAccounts().size)
        assertEquals(acc1.accountId, reimported1.accountId)
        assertEquals("Primary Wallet", vault.loadProfile()?.walletName)

        // Switching to account 2 switches both watch-only profile AND decrypted mnemonic
        val switched2 = vault.switchActiveAccount(acc2.accountId)
        assertNotNull(switched2)
        assertEquals(acc2.primaryReceiveAddress, vault.loadProfile()?.primaryReceiveAddress)
        val decrypted2 = vault.withDecryptedSecret { m, _ -> m }.getOrThrow()
        assertEquals(mnemonicTwo, decrypted2)

        // Renaming active account persists
        vault.renameAccount(acc2.accountId, "Cold Staking")
        assertEquals("Cold Staking", vault.loadProfile()?.walletName)

        // Removing account 2 falls back to account 1 cleanly
        val fallback = vault.removeAccount(acc2.accountId)
        assertNotNull(fallback)
        assertEquals(acc1.accountId, fallback?.accountId)
        assertEquals(1, vault.listAccounts().size)
        val decrypted1 = vault.withDecryptedSecret { m, _ -> m }.getOrThrow()
        assertEquals(mnemonicOne, decrypted1)
    }

    @Test
    fun savedAddressFoldersCreateAssignRenameAndDeleteWithoutLosingAddresses() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val initialFolders = SavedAddressFolderStore.loadFolders(context)
        assertTrue(initialFolders.any { it.id == SavedAddressFolderStore.FOLDER_ID_PERSONAL })
        assertTrue(initialFolders.any { it.id == SavedAddressFolderStore.FOLDER_ID_STAKING })
        assertTrue(initialFolders.any { it.id == SavedAddressFolderStore.FOLDER_ID_WATCHLIST })

        val custom = SavedAddressFolderStore.createFolder(context, "Cold Storage")
        assertNotNull(custom)
        assertFalse(custom!!.isBuiltIn)

        val testAddr = "mtc1qexamplefolderaddress1234567890"
        SavedAddressFolderStore.assignAddressToFolder(context, testAddr, custom.id)

        val allIds = SavedAddressFolderStore.loadFolders(context).map { it.id }.toSet()
        val assignments = SavedAddressFolderStore.loadAssignments(context)
        assertEquals(
            custom.id,
            SavedAddressFolderStore.resolveFolderId(testAddr, "Personal", assignments, allIds)
        )

        // Rename custom folder
        assertTrue(SavedAddressFolderStore.renameFolder(context, custom.id, "Long-Term Vault"))
        assertTrue(SavedAddressFolderStore.loadFolders(context).any { it.id == custom.id && it.name == "Long-Term Vault" })

        // Built-in folder cannot be deleted
        assertFalse(SavedAddressFolderStore.deleteFolder(context, SavedAddressFolderStore.FOLDER_ID_PERSONAL))

        // Deleting custom folder unassigns address back to category fallback ("Personal")
        assertTrue(SavedAddressFolderStore.deleteFolder(context, custom.id))
        val afterIds = SavedAddressFolderStore.loadFolders(context).map { it.id }.toSet()
        val afterAssignments = SavedAddressFolderStore.loadAssignments(context)
        assertEquals(
            SavedAddressFolderStore.FOLDER_ID_PERSONAL,
            SavedAddressFolderStore.resolveFolderId(testAddr, "Personal", afterAssignments, afterIds)
        )
    }

    @Test
    fun addressBookRendersFlatWithoutFoldersOrDuplicateWalletCardAndFiltersWalletsVsPools() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val viewModel = MintlayerSurveillanceViewModel(app, autoStartNetworkSync = false)
        try {
            val walletAddr = MintlayerBech32mCodec.encode("mtc", ByteArray(21) { idx -> if (idx == 0) 0 else (idx + 7).toByte() })
            val poolAddr = MintlayerBech32mCodec.encode("mpool", ByteArray(32) { 0x41 })

            viewModel.saveTrackedWallet(
                address = walletAddr,
                nickname = "Desktop Mojito",
                category = "Personal",
                notes = "Main desktop wallet",
                alertsEnabled = true
            )
            viewModel.saveTrackedWallet(
                address = poolAddr,
                nickname = "Validator One",
                category = "Staking Pool",
                notes = "",
                alertsEnabled = true
            )

            composeTestRule.setContent {
                MyApplicationTheme {
                    WalletExplorerScreen(viewModel = viewModel)
                }
            }
            val deadline = System.currentTimeMillis() + 5_000L
            while (
                System.currentTimeMillis() < deadline &&
                !(
                    viewModel.trackedWallets.value.any { it.address == walletAddr } &&
                        viewModel.trackedWallets.value.any { it.address == poolAddr }
                    )
            ) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                composeTestRule.mainClock.advanceTimeByFrame()
                Thread.sleep(20L)
            }
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertTrue(
                viewModel.trackedWallets.value.any { it.address == walletAddr } &&
                    viewModel.trackedWallets.value.any { it.address == poolAddr }
            )
            composeTestRule.waitForIdle()

            // No legacy folder bar and no duplicated self-custody wallet card on Address Book
            composeTestRule.onNodeWithTag("saved_folder_create_btn").assertDoesNotExist()
            composeTestRule.onNodeWithTag("non_custodial_wallet_card").assertDoesNotExist()

            // Both saved entries are visible with automatic type filters
            composeTestRule.onNodeWithTag("saved_wallet_card_$walletAddr").assertIsDisplayed()
            composeTestRule.onNodeWithTag("saved_wallet_card_$poolAddr").assertIsDisplayed()
            composeTestRule.onNodeWithTag("address_book_filter_POOLS").assertIsDisplayed().performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("saved_wallet_card_$poolAddr").assertIsDisplayed()
            composeTestRule.onNodeWithTag("saved_wallet_card_$walletAddr").assertDoesNotExist()

            composeTestRule.onNodeWithTag("address_book_filter_WALLETS").performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("saved_wallet_card_$walletAddr").assertIsDisplayed()
            composeTestRule.onNodeWithTag("saved_wallet_card_$poolAddr").assertDoesNotExist()
        } finally {
            viewModel.closeForTest()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
        }
    }
}

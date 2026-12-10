package com.example

import android.app.Application
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import com.example.data.local.TrackedWalletEntity
import com.example.data.model.MintlayerBech32mCodec
import com.example.ui.viewmodel.MintlayerSurveillanceViewModel
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HdDerivedAddressLinkingAuditRobolectricTest {

    private fun validMainnetAddress(seedByte: Int): String {
        val payload = ByteArray(21) { idx ->
            if (idx == 0) 0 else ((seedByte * 31 + idx * 17) and 0xFF).toByte()
        }
        return MintlayerBech32mCodec.encode("mtc", payload)
    }

    private fun pumpMainLooper(rounds: Int = 20, sleepMs: Long = 25L) {
        repeat(rounds) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            if (sleepMs > 0L) {
                Thread.sleep(sleepMs)
            }
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    private fun awaitTrackedWallet(
        app: Application,
        primaryAddress: String,
        predicate: (TrackedWalletEntity) -> Boolean
    ): TrackedWalletEntity? {
        val dao = AppDatabase.getDatabase(app).trackedWalletDao()
        repeat(40) {
            pumpMainLooper(rounds = 3, sleepMs = 30L)
            val match = kotlinx.coroutines.runBlocking {
                withTimeout(5_000L) {
                    dao.getAllTrackedWallets().first().firstOrNull { wallet ->
                        wallet.address.equals(primaryAddress, ignoreCase = true) && predicate(wallet)
                    }
                }
            }
            if (match != null) return match
        }
        return null
    }

    private fun awaitCallbackCompletion(
        successCount: AtomicInteger,
        errorRef: AtomicReference<String?>,
        maxCycles: Int = 400
    ) {
        repeat(maxCycles) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            if (successCount.get() > 0 || errorRef.get() != null) {
                return
            }
            Thread.sleep(50L)
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun `linkDerivedAddressToWalletRejectsBlankAndInvalidBech32mInputs`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val viewModel = MintlayerSurveillanceViewModel(app, autoStartNetworkSync = false)
        try {
            val primaryAddress = validMainnetAddress(11)

            val blankSuccessCount = AtomicInteger(0)
            val blankError = AtomicReference<String?>(null)
            viewModel.linkDerivedAddressToWallet(
                primaryAddress = primaryAddress,
                newDerivedAddress = "   ",
                onSuccess = { blankSuccessCount.incrementAndGet() },
                onError = { blankError.set(it) }
            )
            awaitCallbackCompletion(blankSuccessCount, blankError, maxCycles = 20)

            assertEquals(0, blankSuccessCount.get())
            assertNotNull(blankError.get())

            val invalidAddress = validMainnetAddress(12).dropLast(1) + "q"
            val invalidSuccessCount = AtomicInteger(0)
            val invalidError = AtomicReference<String?>(null)
            viewModel.linkDerivedAddressToWallet(
                primaryAddress = primaryAddress,
                newDerivedAddress = invalidAddress,
                onSuccess = { invalidSuccessCount.incrementAndGet() },
                onError = { invalidError.set(it) }
            )
            awaitCallbackCompletion(invalidSuccessCount, invalidError, maxCycles = 20)

            assertEquals(0, invalidSuccessCount.get())
            assertNotNull(invalidError.get())
        } finally {
            viewModel.closeForTest()
        }
    }

    @Test
    fun `linkDerivedAddressToWalletDeduplicatesAndPersistsHdBracketNoteInRoom`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val viewModel = MintlayerSurveillanceViewModel(app, autoStartNetworkSync = false)
        try {
            val primaryAddress = validMainnetAddress(21)
            val derivedAddress = validMainnetAddress(22)
            val expectedTag = "[HD:$derivedAddress]"

            viewModel.saveTrackedWallet(
                address = primaryAddress,
                nickname = "Primary HD Audit Wallet",
                category = "Retail",
                notes = "Initial note"
            )
            val initialWallet = awaitTrackedWallet(app, primaryAddress) { true }
            assertNotNull(initialWallet)

            val firstSuccess = AtomicInteger(0)
            val firstError = AtomicReference<String?>(null)
            viewModel.linkDerivedAddressToWallet(
                primaryAddress = primaryAddress,
                newDerivedAddress = derivedAddress,
                onSuccess = { firstSuccess.incrementAndGet() },
                onError = { firstError.set(it) }
            )

            val afterFirstLink = awaitTrackedWallet(app, primaryAddress) { wallet ->
                wallet.notes.contains(expectedTag, ignoreCase = true)
            }
            awaitCallbackCompletion(firstSuccess, firstError, maxCycles = 400)

            assertNotNull("Expected [HD:...] tag in persisted Room wallet notes", afterFirstLink)
            assertNull("Unexpected link error: ${firstError.get()}", firstError.get())
            assertEquals("Expected first link callback to succeed (error=${firstError.get()})", 1, firstSuccess.get())

            val secondSuccess = AtomicInteger(0)
            val secondError = AtomicReference<String?>(null)
            viewModel.linkDerivedAddressToWallet(
                primaryAddress = primaryAddress,
                newDerivedAddress = derivedAddress.uppercase(),
                onSuccess = { secondSuccess.incrementAndGet() },
                onError = { secondError.set(it) }
            )
            awaitCallbackCompletion(secondSuccess, secondError, maxCycles = 400)

            assertNull("Unexpected duplicate link error: ${secondError.get()}", secondError.get())
            assertEquals("Expected duplicate link callback to succeed (error=${secondError.get()})", 1, secondSuccess.get())

            val finalWallet = awaitTrackedWallet(app, primaryAddress) { true }
            assertNotNull(finalWallet)

            val notes = finalWallet!!.notes
            val firstIdx = notes.indexOf(expectedTag, ignoreCase = true)
            assertTrue("Expected [HD:...] tag in saved wallet notes: $notes", firstIdx >= 0)

            val secondIdx = notes.indexOf(expectedTag, startIndex = firstIdx + 1, ignoreCase = true)
            assertEquals("Expected [HD:...] tag to appear once without duplicate appending: $notes", -1, secondIdx)
        } finally {
            viewModel.closeForTest()
        }
    }
}
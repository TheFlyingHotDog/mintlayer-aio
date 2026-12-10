package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.ui.components.ChartTimeframe
import com.example.ui.components.buildTradingViewCandles
import com.example.ui.components.computeHeikinAshiBars
import com.example.ui.components.spotPairSymbol
import kotlinx.coroutines.flow.first
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ExampleRobolectricTest {

  @Test
  fun `read string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertEquals("Mintlayer AIO", appName)
  }

  @Test
  fun `verify tracked wallet dao insert and retrieval`() = kotlinx.coroutines.runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val db = androidx.room.Room.inMemoryDatabaseBuilder(
      context,
      com.example.data.local.AppDatabase::class.java
    ).build()

    val dao = db.trackedWalletDao()
    val testWallet = com.example.data.local.TrackedWalletEntity(
      address = "ml1qtestwallet987654321",
      nickname = "Test Whale Sink",
      category = "Whale"
    )
    dao.insertWallet(testWallet)

    val retrieved = dao.getWalletDirect("ml1qtestwallet987654321")
    org.junit.Assert.assertNotNull(retrieved)
    assertEquals("Test Whale Sink", retrieved?.nickname)
    db.close()
  }

  @Test
  fun `verify wallet classification labels factual retail and exchange wallets without bot guessing`() {
    val spotOrderbook = com.example.data.repository.MintlayerRepository.classifyAddressHeuristically(
      "Gate.io Spot Orderbook"
    )
    assertEquals(com.example.data.model.WalletLabelType.EXCHANGE_WALLET, spotOrderbook.labelType)

    val htlcOrder = com.example.data.repository.MintlayerRepository.classifyAddressHeuristically(
      "mordr1qnativehtlcorder00000000000000000000001"
    )
    assertEquals(com.example.data.model.WalletLabelType.RETAIL, htlcOrder.labelType)

    val syntheticMtc = com.example.data.model.MintlayerBech32mCodec.encode(
      "mtc",
      ByteArray(21) { idx -> if (idx == 0) 0 else (idx + 3).toByte() }
    )
    val retailWallet = com.example.data.repository.MintlayerRepository.classifyAddressHeuristically(
      syntheticMtc
    )
    assertEquals(com.example.data.model.WalletLabelType.RETAIL, retailWallet.labelType)

    val savedVault = com.example.data.repository.MintlayerRepository.classifyAddressHeuristically(
      syntheticMtc,
      savedCategory = "Exchange Vault"
    )
    assertEquals(com.example.data.model.WalletLabelType.EXCHANGE_WALLET, savedVault.labelType)
  }

  @Test
  fun `verify Mintlayer testnet addresses are identified and excluded`() {
    val officialTestnetAddr = "tmt1qy7x8w2k3j4h5g6f7d8s9a0b1c2d3e4f5g6h7"
    val testnetTokenId = "tmtr1qtoken987654321"
    val testnetPoolId = "tmpo1qpool987654321"
    val testnetDelegationId = "tmdlg1qdelegation987"
    val legacyTestnetAddr1 = "t1ml1qtestnet987654321"
    val legacyTestnetAddr2 = "tml1qmocktestnet456"
    val genericTestnetAddr = "t199999999999"

    val mainnetMtcAddr = "mtc1q8z97u2c48m7k3p1v0x5w8j9h2g6f5d4s3a2q1w"
    val mainnetMlAddr = "ml1q8z97u2c48m7k3p1v0x5w8j9h2g6f5d4s3a2q1w"

    org.junit.Assert.assertTrue(com.example.data.model.MintlayerNetwork.isTestnetAddress(officialTestnetAddr))
    org.junit.Assert.assertTrue(com.example.data.model.MintlayerNetwork.isTestnetAddress(testnetTokenId))
    org.junit.Assert.assertTrue(com.example.data.model.MintlayerNetwork.isTestnetAddress(testnetPoolId))
    org.junit.Assert.assertTrue(com.example.data.model.MintlayerNetwork.isTestnetAddress(testnetDelegationId))
    org.junit.Assert.assertTrue(com.example.data.model.MintlayerNetwork.isTestnetAddress(legacyTestnetAddr1))
    org.junit.Assert.assertTrue(com.example.data.model.MintlayerNetwork.isTestnetAddress(legacyTestnetAddr2))
    org.junit.Assert.assertTrue(com.example.data.model.MintlayerNetwork.isTestnetAddress(genericTestnetAddr))

    org.junit.Assert.assertFalse(com.example.data.model.MintlayerNetwork.isTestnetAddress(mainnetMtcAddr))
    org.junit.Assert.assertFalse(com.example.data.model.MintlayerNetwork.isTestnetAddress(mainnetMlAddr))

    org.junit.Assert.assertTrue(com.example.data.model.MintlayerNetwork.isMainnetAddress(mainnetMtcAddr))
    org.junit.Assert.assertTrue(com.example.data.model.MintlayerNetwork.isMainnetAddress(mainnetMlAddr))
    org.junit.Assert.assertFalse(com.example.data.model.MintlayerNetwork.isMainnetAddress(officialTestnetAddr))
    org.junit.Assert.assertFalse(com.example.data.model.MintlayerNetwork.isMainnetAddress(legacyTestnetAddr1))
  }

  @Test
  fun `verify repository excludes testnet address in wallet summary and blocks saving and seeds only Mainnet`() = kotlinx.coroutines.runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val db = androidx.room.Room.inMemoryDatabaseBuilder(
      context,
      com.example.data.local.AppDatabase::class.java
    ).build()

    val repoJob = kotlinx.coroutines.SupervisorJob()
    val repoScope = kotlinx.coroutines.CoroutineScope(repoJob + kotlinx.coroutines.Dispatchers.Unconfined)
    val repository = com.example.data.repository.MintlayerRepository(
      trackedWalletDao = db.trackedWalletDao(),
      scope = repoScope,
      autoStartSimulation = false
    )
    try {

    // Verify zero synthetic startup trades, withdrawals, or fake ml1q preset wallets when offline
    val trades = repository.allTrades.value
    val withdrawals = repository.allWithdrawals.value
    val alerts = repository.alerts.value

    org.junit.Assert.assertTrue("Offline init must contain zero simulated trades", trades.isEmpty())
    org.junit.Assert.assertTrue("Offline init must contain zero simulated withdrawals", withdrawals.isEmpty())
    org.junit.Assert.assertTrue("Preset synthetic wallets must be empty", com.example.data.repository.MintlayerRepository.PRESET_MONITORED_WALLETS.isEmpty())
    org.junit.Assert.assertTrue(
      "Every alert must be strictly Mainnet and never Testnet",
      alerts.all { com.example.data.model.MintlayerNetwork.isMainnetAlert(it) }
    )

    val testnetSummary = repository.getWalletSummary("tmt1qtestnetwallet999")
    org.junit.Assert.assertTrue(testnetSummary.isTestnetExcluded)
    assertEquals(com.example.data.model.NetworkType.TESTNET, testnetSummary.network)
    org.junit.Assert.assertNotNull(testnetSummary.testnetWarningMessage)

    var thrown = false
    try {
      repository.saveTrackedWallet("tmt1qtestnetwallet999", "Bad Testnet", "Testnet")
    } catch (e: IllegalArgumentException) {
      thrown = true
    }
    org.junit.Assert.assertTrue("Saving testnet address must throw IllegalArgumentException", thrown)

    // Verify Mainnet wallet summary accounting invariants and manual HD linking
    val whaleAddr = com.example.data.model.MintlayerBech32mCodec.encode(
      "mtc",
      ByteArray(21) { idx -> if (idx == 0) 0 else (idx + 5).toByte() }
    )
    val whaleSummary = repository.getWalletSummary(whaleAddr)
    assertEquals(
      whaleSummary.liquidBalanceMl + whaleSummary.lockedBalanceMl + whaleSummary.stakedBalanceMl,
      whaleSummary.totalControlledMl,
      0.001
    )
    assertEquals(whaleSummary.totalControlledMl, whaleSummary.estimatedBalance, 0.001)
    org.junit.Assert.assertTrue("HD wallet cluster must include at least the seed address", whaleSummary.derivedAddresses.isNotEmpty())
    assertEquals(
      whaleSummary.totalControlledMl,
      whaleSummary.derivedAddresses.sumOf { it.totalControlledMl },
      0.01
    )

    // Verify manual linking of an additional checksum-valid derived HD address resolves to the primary wallet
    val extraDerived = com.example.data.model.MintlayerBech32mCodec.encode(
      "mtc",
      ByteArray(21) { idx -> if (idx == 0) 0 else (idx + 7).toByte() }
    )
    repository.linkDerivedAddressToWallet(whaleAddr, extraDerived)
    assertEquals(whaleAddr, repository.resolvePrimaryWalletAddress(extraDerived))

    // Verify a real user mtc1... wallet is NEVER given fake exchange transactions or fake deterministic balances
    val userMtcWallet = com.example.data.model.MintlayerBech32mCodec.encode(
      "mtc",
      ByteArray(21) { idx -> if (idx == 0) 0 else (idx + 21).toByte() }
    )
    repository.setActiveTrackedSearchAddress(userMtcWallet)
    val userSummary = repository.getWalletSummary(userMtcWallet)
    assertEquals(com.example.data.model.WalletLabelType.RETAIL, userSummary.walletLabel)
    assertEquals(0, userSummary.tradeCount)
    assertEquals(0, userSummary.withdrawalCount)
    assertEquals(0.0, userSummary.totalWithdrawnFromExchanges, 0.001)
    assertEquals(0.0, userSummary.totalDepositedToExchanges, 0.001)
    org.junit.Assert.assertTrue(userSummary.associatedExchanges.isEmpty())
    org.junit.Assert.assertTrue(userSummary.liveFlows.none { it.exchange != null })
    org.junit.Assert.assertTrue("Real user wallet must populate derivedAddresses list", userSummary.derivedAddresses.isNotEmpty())

    // Verify official Mintlayer Mainnet pool (mpool1...) and delegation (mdelg1...) IDs are valid Mainnet
    org.junit.Assert.assertTrue(
      com.example.data.model.MintlayerNetwork.isMainnetAddress(
        "mpool17t35d5nj0acny3tu8q4ajfgduduwcy8gx8gxuu63kd66lcu7cwqqnvjtya"
      )
    )
    org.junit.Assert.assertTrue(
      com.example.data.model.MintlayerNetwork.isMainnetAddress(
        "mdelg1w5und9cqtqv9ly6wexcza5psttgxcadrzxgh9krdad7hl4aj2hnsmqtp56"
      )
    )

    // Verify ExchangeType venues are the 4 real ML/USDT spot exchanges (Gate.io, MEXC, Bitget, BingX)
    val exchangeShortNames = com.example.data.model.ExchangeType.entries.map { it.shortName }
    org.junit.Assert.assertTrue(exchangeShortNames.contains("Gate"))
    org.junit.Assert.assertTrue(exchangeShortNames.contains("MEXC"))
    org.junit.Assert.assertTrue(exchangeShortNames.contains("Bitget"))
    org.junit.Assert.assertTrue(exchangeShortNames.contains("BingX"))
    org.junit.Assert.assertFalse(exchangeShortNames.contains("ML-DEX"))

    // Verify dynamic factual market activity shares sum to ~100%
    val market = repository.marketOverview.value
    assertEquals(
      100.0,
      market.retailVolumeSharePercent + market.exchangeInternalSharePercent,
      0.5
    )

    // Verify user-defined Mintlayer transaction volume threshold push notification logic
    val prefs = com.example.data.model.NotificationPreferences(
      phoneNotificationsEnabled = true,
      trackedWalletsOnly = true,
      volumeThresholdEnabled = true,
      volumeThresholdMl = 35_000.0,
      volumeThresholdMode = com.example.data.model.VolumeThresholdMode.SINGLE_TX_VOLUME
    )
    val volumeBreachAlert = com.example.ui.notifications.MintlayerNotificationHelper.buildSampleTestAlert(
      walletAddress = whaleAddr,
      transactionType = com.example.data.model.AlertTransactionType.VOLUME_THRESHOLD_EXCEEDED,
      currentPrice = market.price,
      volumeThresholdMl = 35_000.0,
      volumeThresholdMode = com.example.data.model.VolumeThresholdMode.SINGLE_TX_VOLUME
    )
    org.junit.Assert.assertTrue(
      "Volume threshold breach alert must trigger push notification when exceeding user-defined threshold",
      com.example.ui.notifications.MintlayerNotificationHelper.shouldSendPhoneNotification(volumeBreachAlert, prefs)
    )

    db.close()
    } finally {
      repoJob.cancel()
      repository.close()
      db.close()
    }
  }

  @Test
  fun `verify unified hubs global search and TradingView chart controls in ViewModel`() {
    val app = ApplicationProvider.getApplicationContext<android.app.Application>()
    val vm = com.example.ui.viewmodel.MintlayerSurveillanceViewModel(app)

    // Default hub is Radar (0)
    assertEquals(0, vm.currentNavIndex.value)

    // Switch TradingView exchange and timeframe
    vm.setChartExchange(com.example.data.model.ExchangeType.MEXC)
    assertEquals(com.example.data.model.ExchangeType.MEXC, vm.selectedChartExchange.value)
    vm.setChartTimeframe("4H")
    assertEquals("4H", vm.selectedChartTimeframe.value)
    vm.setChartTimeframe("1W")
    assertEquals("1W", vm.selectedChartTimeframe.value)
    org.junit.Assert.assertTrue(
      "ChartTimeframe must include 1W weekly timeframe",
      com.example.ui.components.ChartTimeframe.entries.any { it.label == "1W" && it.tvInterval == "W" }
    )

    // Toggle RSI indicator
    vm.toggleChartIndicator("RSI")
    org.junit.Assert.assertTrue("RSI" in vm.activeChartIndicators.value)

    // Global search jumps directly to Wallets Hub (index 2) and Live HD Tracker sub-tab (0)
    val whaleAddr = com.example.data.model.MintlayerBech32mCodec.encode(
      "mtc",
      ByteArray(21) { idx -> if (idx == 0) 0 else (idx + 9).toByte() }
    )
    vm.setGlobalSearchQuery(whaleAddr)
    vm.submitGlobalSearch()
    assertEquals(2, vm.currentNavIndex.value)
    assertEquals(0, vm.walletsHubSubTab.value)
    assertEquals(whaleAddr, vm.focusedWalletAddress.value)

    // Verify Radar Side-by-Side Buy & Sell multi-selection and Whale Size ML/USD filters
    vm.setTradeTypeFilter(com.example.data.model.TradeType.BUY)
    org.junit.Assert.assertFalse(vm.filters.value.sideBySideBuysAndSells)
    assertEquals(com.example.data.model.TradeType.BUY, vm.filters.value.tradeTypeFilter)

    // Selecting SELL while BUY is active enables Side-by-Side Buys & Sells mode
    vm.toggleTradeDirectionSelection(com.example.data.model.TradeType.SELL)
    org.junit.Assert.assertTrue(vm.filters.value.sideBySideBuysAndSells)

    // Toggling BUY off while in Side-by-Side leaves only SELL active
    vm.toggleTradeDirectionSelection(com.example.data.model.TradeType.BUY)
    org.junit.Assert.assertFalse(vm.filters.value.sideBySideBuysAndSells)
    assertEquals(com.example.data.model.TradeType.SELL, vm.filters.value.tradeTypeFilter)

    // Direct 1-tap Split toggle
    vm.setSideBySideBuysAndSells(true)
    org.junit.Assert.assertTrue(vm.filters.value.sideBySideBuysAndSells)

    // Verify Whale Size ML preset and USD threshold filters
    vm.setMinAmountFilter(25_000.0)
    assertEquals(25_000.0, vm.filters.value.minAmountMl, 0.01)
    assertEquals(0.0, vm.filters.value.minAmountUsd, 0.01)

    vm.setMinAmountUsdFilter(1_000.0)
    assertEquals(1_000.0, vm.filters.value.minAmountUsd, 0.01)
    assertEquals(0.0, vm.filters.value.minAmountMl, 0.01)

    // Verify Mintlayer Live Roadmap & Founding Team X Hub state and controls
    vm.setIntelHubSubTab(2)
    assertEquals(2, vm.intelHubSubTab.value)

    org.junit.Assert.assertTrue("Roadmap milestones must be populated", vm.roadmapMilestones.value.size >= 6)
    org.junit.Assert.assertTrue(
      "Roadmap must include Core Node v1.2.0 milestone",
      vm.roadmapMilestones.value.any { it.id == "milestone_core_v1_2_0" }
    )
    org.junit.Assert.assertTrue(
      "Roadmap must include Mintlayer Kotlin & Swift UniFFI Mobile SDK milestone",
      vm.roadmapMilestones.value.any { it.id == "milestone_mobile_sdk_uniffi_2026" }
    )
    vm.setRoadmapFilter(com.example.data.model.RoadmapMilestoneStatus.COMPLETED)
    assertEquals(com.example.data.model.RoadmapMilestoneStatus.COMPLETED, vm.selectedRoadmapFilter.value)
    vm.setRoadmapFilter(null)
    org.junit.Assert.assertNull(vm.selectedRoadmapFilter.value)

    // Verify expanded GitHub Core Node Release, Commit, Milestone Progress & Active Developments Tracker
    val releaseInfo = vm.coreNodeReleaseInfo.value
    org.junit.Assert.assertTrue("Recent commits must be populated", releaseInfo.recentCommits.isNotEmpty())
    org.junit.Assert.assertTrue("Release history must be populated", releaseInfo.releaseHistory.isNotEmpty())
    org.junit.Assert.assertTrue("Active PR developments must be populated", releaseInfo.activeDevelopments.isNotEmpty())
    org.junit.Assert.assertTrue("Milestone progress percent must be valid", releaseInfo.milestoneProgressPercent in 1..100)
    org.junit.Assert.assertTrue("Milestone pipeline stage index must be in 0..3", releaseInfo.milestoneStageIndex in 0..3)
    org.junit.Assert.assertTrue("Merged PR count must be positive", releaseInfo.mergedPrCount > 0)
    org.junit.Assert.assertTrue("Subsystem progress breakdown must include 3 tracks", releaseInfo.subsystemProgress.size >= 3)
    org.junit.Assert.assertTrue(
      "Every active development PR must have a valid progressPercent and pipelineStageLabel",
      releaseInfo.activeDevelopments.all { it.progressPercent in 1..100 && it.pipelineStageLabel.isNotBlank() }
    )

    // Verify Compact vs. Relaxed Card Display Mode, USD Price Target Alert, and Pinned Primary Wallet persistence
    assertEquals(com.example.data.model.CardDisplayMode.RELAXED, vm.notificationPreferences.value.cardDisplayMode)
    vm.setCardDisplayMode(com.example.data.model.CardDisplayMode.COMPACT)
    assertEquals(com.example.data.model.CardDisplayMode.COMPACT, vm.notificationPreferences.value.cardDisplayMode)
    vm.toggleCardDisplayMode()
    assertEquals(com.example.data.model.CardDisplayMode.RELAXED, vm.notificationPreferences.value.cardDisplayMode)

    vm.setPriceAlertEnabled(true)
    vm.setPriceTargetHighUsd(0.100)
    vm.setPriceTargetLowUsd(0.010)
    org.junit.Assert.assertTrue(vm.notificationPreferences.value.priceAlertEnabled)
    assertEquals(0.100, vm.notificationPreferences.value.priceTargetHighUsd, 0.0001)
    assertEquals(0.010, vm.notificationPreferences.value.priceTargetLowUsd, 0.0001)

    val newPrimaryAddr = com.example.data.model.MintlayerBech32mCodec.encode(
      "mtc",
      ByteArray(21) { idx -> if (idx == 0) 0 else (idx + 11).toByte() }
    )
    vm.setPrimaryWalletAddress(newPrimaryAddr)
    assertEquals(newPrimaryAddr, vm.notificationPreferences.value.primaryWalletAddress)

    // Verify Reloading Preferences from SharedPreferences preserves all settings
    val reloaded = com.example.ui.notifications.MintlayerNotificationHelper.loadPreferences(app)
    assertEquals(com.example.data.model.CardDisplayMode.RELAXED, reloaded.cardDisplayMode)
    org.junit.Assert.assertTrue(reloaded.priceAlertEnabled)
    assertEquals(0.100, reloaded.priceTargetHighUsd, 0.0001)
    assertEquals(0.010, reloaded.priceTargetLowUsd, 0.0001)
    assertEquals(newPrimaryAddr, reloaded.primaryWalletAddress)
    vm.closeForTest()
  }

  @Test
  fun `verify chart timeframe wall clock bucket alignment countdown and strict boundary candle rolling`() {
    val tf15m = com.example.ui.components.ChartTimeframe.M15
    val step15m = 900_000L // 15 minutes in ms
    val anchorBucket = 1_762_800_000_000L - (1_762_800_000_000L % step15m)
    val midBucketTime = anchorBucket + 418_000L // 6m 58s elapsed -> 8m 02s remaining

    assertEquals(anchorBucket, tf15m.bucketStartMillis(midBucketTime))
    assertEquals(482_000L, tf15m.remainingMillisInBucket(midBucketTime))
    assertEquals("08:02", tf15m.formatCandleCountdown(midBucketTime))

    val initialCandles = com.example.ui.components.buildTradingViewCandles(
      basePrice = 0.0485,
      sparkline = listOf(0.0470, 0.0475, 0.0480, 0.0485),
      timeframe = tf15m,
      exchange = com.example.data.model.ExchangeType.MEXC,
      volume24hUsd = 420_000.0,
      nowMillis = midBucketTime
    )
    org.junit.Assert.assertEquals(500, initialCandles.size)
    org.junit.Assert.assertTrue(
      "All candle timestamps must align to exact 15m wall-clock bucket boundaries",
      initialCandles.all { it.timestamp % step15m == 0L }
    )
    assertEquals(anchorBucket, initialCandles.last().timestamp)

    // Tick 30 seconds later (still inside the same 15m bucket): must NOT roll a new candle!
    val laterInSameBucket = midBucketTime + 30_000L
    val (inPlaceCandles, didRollMidBucket) = com.example.ui.components.syncOrRollLiveCandle(
      currentCandles = initialCandles,
      liveSpotPrice = 0.0492,
      extraVolumeMl = 1_250.0,
      timeframe = tf15m,
      nowMillis = laterInSameBucket
    )
    org.junit.Assert.assertFalse("Candle must NOT roll before timeframe boundary closes", didRollMidBucket)
    assertEquals(initialCandles.size, inPlaceCandles.size)
    assertEquals(anchorBucket, inPlaceCandles.last().timestamp)
    assertEquals(0.0492, inPlaceCandles.last().close, 1e-6)
    org.junit.Assert.assertTrue(inPlaceCandles.last().high >= 0.0492)

    // Cross into the next 15m wall-clock boundary: MUST roll a single new candle stamped at anchorBucket + step15m
    val nextBucketTime = anchorBucket + step15m + 2_000L
    val (rolledCandles, didRollAtBoundary) = com.example.ui.components.syncOrRollLiveCandle(
      currentCandles = inPlaceCandles,
      liveSpotPrice = 0.0498,
      extraVolumeMl = 0.0,
      timeframe = tf15m,
      nowMillis = nextBucketTime
    )
    org.junit.Assert.assertTrue("Candle MUST roll when wall-clock timeframe boundary is crossed", didRollAtBoundary)
    assertEquals(anchorBucket + step15m, rolledCandles.last().timestamp)
    assertEquals(0.0498, rolledCandles.last().close, 1e-6)
  }

  @Test
  fun `verify wallet totals coin conservation direct hd cluster and staking delegations`() = kotlinx.coroutines.runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val db = androidx.room.Room.inMemoryDatabaseBuilder(
      context,
      com.example.data.local.AppDatabase::class.java
    ).build()

    val repoJob = kotlinx.coroutines.SupervisorJob()
    val repoScope = kotlinx.coroutines.CoroutineScope(repoJob + kotlinx.coroutines.Dispatchers.Unconfined)
    val repository = com.example.data.repository.MintlayerRepository(
      trackedWalletDao = db.trackedWalletDao(),
      scope = repoScope,
      autoStartSimulation = false
    )

    try {

    // 1. Verify coin conservation and zero synthetic fallback on synthetic Mainnet wallet
    val synthRef = com.example.data.model.MintlayerBech32mCodec.encode(
      "mtc",
      ByteArray(21) { idx -> if (idx == 0) 0 else (idx + 13).toByte() }
    )
    val summary = repository.getWalletSummary(synthRef)
    assertEquals(
      summary.liquidBalanceMl + summary.lockedBalanceMl + summary.stakedBalanceMl,
      summary.totalControlledMl,
      0.001
    )
    assertEquals(
      "Sum of per-derived-address controlled ML must match wallet totalControlledMl",
      summary.totalControlledMl,
      summary.derivedAddresses.sumOf { it.totalControlledMl },
      0.01
    )

    // 2. Verify seeding a verified multi-address Mojito HD snapshot indexes both seed and derived change addresses
    val rootAddr = "mtc1qcleanverifiedseedwallet0000000000000001"
    val changeAddr = "mtc1qcleanverifiedchangewallet00000000000002"
    val seeded = com.example.data.model.WalletSummary(
      address = rootAddr,
      clusterRootAddress = rootAddr,
      liquidBalanceMl = 12_450.5,
      lockedBalanceMl = 0.0,
      stakedBalanceMl = 50_000.0,
      totalControlledMl = 62_450.5,
      estimatedBalance = 62_450.5,
      hasStakedCoins = true,
      delegationCount = 1,
      delegatedPoolCount = 1,
      delegations = listOf(
        com.example.data.model.WalletDelegationInfo(
          delegationId = "mdelg1cleanverified01",
          poolId = "mpool1cleanverified01",
          poolName = "Mintlayer Staking Pool",
          stakedAmountMl = 50_000.0,
          spendDestination = changeAddr
        )
      ),
      derivedAddressCount = 2,
      derivedAddresses = listOf(
        com.example.data.model.HdDerivedAddressInfo(
          address = rootAddr,
          roleLabel = "Entered Seed Address (Hop 0)",
          liquidBalanceMl = 2_450.5,
          lockedBalanceMl = 0.0,
          stakedBalanceMl = 0.0,
          totalReceivedMl = 52_450.5,
          totalSentMl = 50_000.0,
          txCount = 2,
          hopDepth = 0,
          discoveryDirection = "SEED"
        ),
        com.example.data.model.HdDerivedAddressInfo(
          address = changeAddr,
          roleLabel = "Derived UTXO Change (Hop 1)",
          liquidBalanceMl = 10_000.0,
          lockedBalanceMl = 0.0,
          stakedBalanceMl = 50_000.0,
          totalReceivedMl = 60_000.0,
          totalSentMl = 0.0,
          txCount = 2,
          hopDepth = 1,
          linkedViaAddress = rootAddr,
          discoveryDirection = "DOWNSTREAM CHANGE"
        )
      ),
      totalReceivedMl = 62_450.5
    )
    repository.seedVerifiedWalletSummarySnapshot(seeded)
    val childLookup = repository.getWalletSummary(changeAddr)
    assertEquals(62_450.5, childLookup.totalControlledMl, 0.01)
    assertEquals(12_450.5, childLookup.liquidBalanceMl, 0.01)
    assertEquals(50_000.0, childLookup.stakedBalanceMl, 0.01)
    } finally {
      repoJob.cancel()
      repoJob.cancel()
      repository.close()
      db.close()
    }
  }

  @Test
  fun `verify hd derived node contribution share sums to 100 percent`() {
    val seedNode = com.example.data.model.HdDerivedAddressInfo(
      address = "mtc1qseedprimary00000000000000000000000002",
      roleLabel = "Primary Seed Address",
      liquidBalanceMl = 180_000.0,
      lockedBalanceMl = 20_000.0,
      stakedBalanceMl = 0.0,
      totalReceivedMl = 380_000.0,
      totalSentMl = 10_000.0,
      txCount = 9,
      hopDepth = 0,
      linkedViaAddress = "",
      discoveryDirection = "SEED"
    )
    val childChangeNode = com.example.data.model.HdDerivedAddressInfo(
      address = "mtc1qchildchange00000000000000000000000003",
      roleLabel = "Derived UTXO Change (Hop 1)",
      liquidBalanceMl = 100_000.0,
      lockedBalanceMl = 0.0,
      stakedBalanceMl = 0.0,
      totalReceivedMl = 180_000.0,
      totalSentMl = 0.0,
      txCount = 3,
      hopDepth = 1,
      linkedViaAddress = "mtc1qseedprimary00000000000000000000000002",
      discoveryDirection = "DOWNSTREAM CHANGE"
    )
    val grandChildStakeNode = com.example.data.model.HdDerivedAddressInfo(
      address = "mtc1qgrandchildstake0000000000000000000004",
      roleLabel = "Staking Delegation Key #1 (Hop 2)",
      liquidBalanceMl = 0.0,
      lockedBalanceMl = 0.0,
      stakedBalanceMl = 100_000.0,
      totalReceivedMl = 100_000.0,
      totalSentMl = 0.0,
      txCount = 2,
      hopDepth = 2,
      linkedViaAddress = "mtc1qchildchange00000000000000000000000003",
      discoveryDirection = "STAKING KEY"
    )

    val allNodes = listOf(seedNode, childChangeNode, grandChildStakeNode)
    val clusterTotalMl = allNodes.sumOf { it.totalControlledMl } // 400,000 ML

    val seedShare = com.example.ui.components.calculateHdNodeClusterSharePct(
      seedNode.totalControlledMl,
      clusterTotalMl,
      allNodes
    )
    val childShare = com.example.ui.components.calculateHdNodeClusterSharePct(
      childChangeNode.totalControlledMl,
      clusterTotalMl,
      allNodes
    )
    val stakeShare = com.example.ui.components.calculateHdNodeClusterSharePct(
      grandChildStakeNode.totalControlledMl,
      clusterTotalMl,
      allNodes
    )
    assertEquals(50.0, seedShare, 0.01)   // 200k / 400k
    assertEquals(25.0, childShare, 0.01)  // 100k / 400k
    assertEquals(25.0, stakeShare, 0.01)  // 100k / 400k
    assertEquals(100.0, seedShare + childShare + stakeShare, 0.01)
  }

  @Test
  fun `verify monotonic cluster snapshot merge and flexible delegation balance retention across wallet and tab switches`() = kotlinx.coroutines.runBlocking {
    val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>()
    val db = androidx.room.Room.inMemoryDatabaseBuilder(
      context,
      com.example.data.local.AppDatabase::class.java
    ).allowMainThreadQueries().build()
    val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Unconfined)
    val repo = com.example.data.repository.MintlayerRepository(
      trackedWalletDao = db.trackedWalletDao(),
      scope = scope,
      autoStartSimulation = false
    )

    try {
      // 1. Verify flexible delegation balance parsing across nested and flat JSON schemas
      val nestedObj = org.json.JSONObject("""{"delegation_id":"mdelg1a","pool_id":"mpool1a","balance":{"atoms":"4500000000000000","decimal":"45000.0"}}""")
      val flatAmountObj = org.json.JSONObject("""{"delegation_id":"mdelg1b","pool_id":"mpool1b","staked_balance":"32500.5"}""")
      val atomsOnlyObj = org.json.JSONObject("""{"delegation_id":"mdelg1c","pool_id":"mpool1c","amount":"1500000000000000"}""")
      assertEquals(45_000.0, com.example.data.repository.MintlayerRepository.parseFlexibleDelegationBalance(nestedObj) ?: 0.0, 0.001)
      assertEquals(32_500.5, com.example.data.repository.MintlayerRepository.parseFlexibleDelegationBalance(flatAmountObj) ?: 0.0, 0.001)
      assertEquals(15_000.0, com.example.data.repository.MintlayerRepository.parseFlexibleDelegationBalance(atomsOnlyObj) ?: 0.0, 0.001)

      // 2. Verify repository mergeClusterSnapshots never loses delegations or derived addresses on a partial refresh
      val walletAddrA = "mtc1qwalletalpha00000000000000000000000001"
      val childStakeAddrA = "mtc1qwalletalphastakebranch000000000000002"
      val dlg1 = com.example.data.model.WalletDelegationInfo(
        delegationId = "mdelg1alpha01",
        poolId = "mpool1validator01",
        poolName = "Mintlayer Mainnet Validator Pool #1",
        stakedAmountMl = 85_000.0,
        spendDestination = walletAddrA,
        historicalStakedMl = 85_000.0,
        historicalUnstakedMl = 0.0,
        isHistoricalUnstaked = false
      )
      val dlg2 = com.example.data.model.WalletDelegationInfo(
        delegationId = "mdelg1alpha02",
        poolId = "mpool1validator02",
        poolName = "Mintlayer Mainnet Validator Pool #2",
        stakedAmountMl = 65_000.0,
        spendDestination = childStakeAddrA,
        historicalStakedMl = 65_000.0,
        historicalUnstakedMl = 0.0,
        isHistoricalUnstaked = false
      )
      val derivedSeed = com.example.data.model.HdDerivedAddressInfo(
        address = walletAddrA,
        roleLabel = "Entered Seed Address (Hop 0)",
        liquidBalanceMl = 40_000.0,
        lockedBalanceMl = 10_000.0,
        stakedBalanceMl = 85_000.0,
        totalReceivedMl = 200_000.0,
        totalSentMl = 0.0,
        txCount = 6,
        hopDepth = 0,
        discoveryDirection = "SEED"
      )
      val derivedChild = com.example.data.model.HdDerivedAddressInfo(
        address = childStakeAddrA,
        roleLabel = "HD Staking Branch",
        liquidBalanceMl = 12_000.0,
        lockedBalanceMl = 0.0,
        stakedBalanceMl = 65_000.0,
        totalReceivedMl = 77_000.0,
        totalSentMl = 0.0,
        txCount = 3,
        hopDepth = 1,
        linkedViaAddress = walletAddrA,
        discoveryDirection = "STAKING / POOL KEY"
      )

      val completeSnapshot = com.example.data.repository.MintlayerRepository.CachedOnChainWalletData(
        timestampMs = 1_000L,
        liquidBalanceMl = 52_000.0,
        lockedBalanceMl = 10_000.0,
        stakedBalanceMl = 150_000.0,
        delegations = listOf(dlg1, dlg2),
        liveFlows = emptyList(),
        derivedAddresses = listOf(derivedSeed, derivedChild),
        totalReceivedMl = 212_000.0,
        totalSentMl = 0.0,
        totalStakedHistoricalMl = 150_000.0,
        totalUnstakedMl = 0.0,
        internalChangeHopsCount = 2,
        lastActiveTimestamp = 1_000L,
        dataSourceLabel = "Mintlayer API v2 HD Cluster (2 Derived Addrs)"
      )

      // Simulate a rate-limited partial refresh that only saw the seed address and returned 0 for dlg1 (without any unstake on-chain)
      val partialRefreshSnapshot = com.example.data.repository.MintlayerRepository.CachedOnChainWalletData(
        timestampMs = 2_000L,
        liquidBalanceMl = 40_000.0,
        lockedBalanceMl = 10_000.0,
        stakedBalanceMl = 0.0,
        delegations = listOf(dlg1.copy(stakedAmountMl = 0.0, isHistoricalUnstaked = true)),
        liveFlows = emptyList(),
        derivedAddresses = listOf(derivedSeed.copy(stakedBalanceMl = 0.0)),
        totalReceivedMl = 50_000.0,
        totalSentMl = 0.0,
        totalStakedHistoricalMl = 85_000.0,
        totalUnstakedMl = 0.0,
        internalChangeHopsCount = 0,
        lastActiveTimestamp = 2_000L,
        dataSourceLabel = "Mintlayer Mainnet Indexer API v2 (Verified)"
      )

      val mergedCluster = repo.mergeClusterSnapshots(
        previous = completeSnapshot,
        fresh = partialRefreshSnapshot,
        searchedAddress = walletAddrA
      )
      assertEquals("Must retain both active delegations across partial refresh", 2, mergedCluster.delegations.size)
      assertEquals("Must retain full 150,000 ML staked total", 150_000.0, mergedCluster.stakedBalanceMl, 0.01)
      assertEquals("Must retain both HD derived addresses", 2, mergedCluster.derivedAddresses.size)
      assertEquals("Must retain full 52,000 ML liquid total across cluster", 52_000.0, mergedCluster.liquidBalanceMl, 0.01)
      assertEquals("Must retain 10,000 ML locked total", 10_000.0, mergedCluster.lockedBalanceMl, 0.01)

      // 3. Verify ViewModel monotonic merge and multi-wallet retention when switching wallets and tabs
      val viewModel = com.example.ui.viewmodel.MintlayerSurveillanceViewModel(context)
      val fullSummaryA = com.example.data.model.WalletSummary(
        address = walletAddrA,
        liquidBalanceMl = 52_000.0,
        lockedBalanceMl = 10_000.0,
        stakedBalanceMl = 150_000.0,
        totalControlledMl = 212_000.0,
        estimatedBalance = 212_000.0,
        hasStakedCoins = true,
        delegationCount = 2,
        delegatedPoolCount = 2,
        delegations = listOf(dlg1, dlg2),
        derivedAddressCount = 2,
        derivedAddresses = listOf(derivedSeed, derivedChild),
        totalReceivedMl = 212_000.0
      )
      val degradedSummaryA = fullSummaryA.copy(
        liquidBalanceMl = 40_000.0,
        stakedBalanceMl = 85_000.0,
        totalControlledMl = 135_000.0,
        delegationCount = 1,
        delegations = listOf(dlg1),
        derivedAddressCount = 1,
        derivedAddresses = listOf(derivedSeed)
      )
      val mergedVmSummary = viewModel.mergeWalletSummariesMonotonically(fullSummaryA, degradedSummaryA)
      assertEquals(212_000.0, mergedVmSummary.totalControlledMl, 0.01)
      assertEquals(150_000.0, mergedVmSummary.stakedBalanceMl, 0.01)
      assertEquals(52_000.0, mergedVmSummary.liquidBalanceMl, 0.01)
      assertEquals(2, mergedVmSummary.delegations.size)
      assertEquals(2, mergedVmSummary.derivedAddresses.size)
    } finally {
      repo.close()
      db.close()
    }
  }

  @Test
  @Config(qualifiers = "w360dp-h780dp-xxhdpi")
  fun testDeepDiveExactFullMlMetricsAndDelegationsBreakdown() = kotlinx.coroutines.runBlocking {
    val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>()
    val db = androidx.room.Room.inMemoryDatabaseBuilder(
      context,
      com.example.data.local.AppDatabase::class.java
    ).allowMainThreadQueries().build()
    val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Unconfined)
    val repo = com.example.data.repository.MintlayerRepository(
      trackedWalletDao = db.trackedWalletDao(),
      scope = scope,
      autoStartSimulation = false
    )
    val viewModel = com.example.ui.viewmodel.MintlayerSurveillanceViewModel(context)

    try {
      val walletAddr = "mtc1qdeepdiveverifiedseedaddress0123456789abc"
      val childAddr = "mtc1qdeepdivechildstakingbranch0123456789xyz"
      val dlg1 = com.example.data.model.WalletDelegationInfo(
        delegationId = "mdelg1deepdive01",
        poolId = "mpool1deepdivepool01",
        poolName = "Mintlayer Mainnet Validator Pool #1",
        stakedAmountMl = 85_000.0,
        spendDestination = walletAddr,
        historicalStakedMl = 85_000.0
      )
      val dlg2 = com.example.data.model.WalletDelegationInfo(
        delegationId = "mdelg1deepdive02",
        poolId = "mpool1deepdivepool02",
        poolName = "Mintlayer Mainnet Validator Pool #2",
        stakedAmountMl = 65_000.0,
        spendDestination = childAddr,
        historicalStakedMl = 65_000.0
      )
      val derived1 = com.example.data.model.HdDerivedAddressInfo(
        address = walletAddr,
        roleLabel = "Entered Seed Address (Hop 0)",
        liquidBalanceMl = 40_000.0,
        lockedBalanceMl = 10_000.0,
        stakedBalanceMl = 85_000.0,
        totalReceivedMl = 135_000.0,
        totalSentMl = 0.0,
        txCount = 5,
        hopDepth = 0,
        discoveryDirection = "SEED"
      )
      val derived2 = com.example.data.model.HdDerivedAddressInfo(
        address = childAddr,
        roleLabel = "HD Staking Branch",
        liquidBalanceMl = 12_500.25,
        lockedBalanceMl = 0.0,
        stakedBalanceMl = 65_000.0,
        totalReceivedMl = 77_500.25,
        totalSentMl = 0.0,
        txCount = 3,
        hopDepth = 1,
        linkedViaAddress = walletAddr,
        discoveryDirection = "STAKING / POOL KEY"
      )
      val summary = com.example.data.model.WalletSummary(
        address = walletAddr,
        nickname = "Deep Dive Staker",
        liquidBalanceMl = 52_500.25,
        lockedBalanceMl = 10_000.0,
        stakedBalanceMl = 150_000.0,
        totalControlledMl = 212_500.25,
        estimatedBalance = 212_500.25,
        hasStakedCoins = true,
        delegationCount = 2,
        delegatedPoolCount = 2,
        delegations = listOf(dlg1, dlg2),
        derivedAddressCount = 2,
        derivedAddresses = listOf(derived1, derived2),
        totalReceivedMl = 212_500.25,
        totalSentMl = 0.0,
        totalStakedHistoricalMl = 150_000.0,
        totalUnstakedMl = 0.0,
        isSaved = true
      )

      // 1. Verify exact Liquid + Locked + Staked = Total Controlled accounting invariant & full ML formatting
      assertEquals(
        summary.totalControlledMl,
        summary.liquidBalanceMl + summary.lockedBalanceMl + summary.stakedBalanceMl,
        0.001
      )
      assertEquals("212,500.25", String.format(java.util.Locale.US, "%,.2f", summary.totalControlledMl))
      assertEquals("52,500.25", String.format(java.util.Locale.US, "%,.2f", summary.liquidBalanceMl))
      assertEquals("10,000.00", String.format(java.util.Locale.US, "%,.2f", summary.lockedBalanceMl))
      assertEquals("150,000.00", String.format(java.util.Locale.US, "%,.2f", summary.stakedBalanceMl))

      // 2. Verify storeAndPersistVerifiedSummary populates verifiedSummariesFlow for both seed and child HD addresses
      viewModel.storeAndPersistVerifiedSummary(walletAddr, summary)
      val watchlistSeed = viewModel.verifiedSummariesFlow.value[walletAddr.lowercase()]
      val watchlistChild = viewModel.verifiedSummariesFlow.value[childAddr.lowercase()]
      org.junit.Assert.assertNotNull("Watchlist flow must contain seed wallet summary", watchlistSeed)
      org.junit.Assert.assertNotNull("Watchlist flow must contain child HD cluster summary", watchlistChild)
      assertEquals(212_500.25, watchlistSeed?.totalControlledMl ?: 0.0, 0.01)
      assertEquals(150_000.0, watchlistSeed?.stakedBalanceMl ?: 0.0, 0.01)
      assertEquals(2, watchlistSeed?.delegations?.size ?: 0)
    } finally {
      repo.close()
      db.close()
    }
  }

  @Test
  fun verifyFactualEntityLabelsExcludeHeuristicBotAndAiGuessing() = kotlinx.coroutines.runBlocking<Unit> {
    assertEquals(
      listOf(
        com.example.data.model.WalletLabelType.RETAIL,
        com.example.data.model.WalletLabelType.EXCHANGE_WALLET
      ),
      com.example.data.model.WalletLabelType.entries
    )
    assertEquals(
      com.example.data.model.WalletLabelType.RETAIL,
      com.example.data.model.WalletLabelType.fromCategoryString("Algo Bot & AI Agent")
    )
    assertEquals(
      com.example.data.model.WalletLabelType.EXCHANGE_WALLET,
      com.example.data.model.WalletLabelType.fromCategoryString("CEX Liquidity Vault")
    )
  }

  @Test
  fun verifyAllFourHubsSpotPairSymbolsAndChartTools() = kotlinx.coroutines.runBlocking<Unit> {
    val app = ApplicationProvider.getApplicationContext<android.app.Application>()
    val vm = com.example.ui.viewmodel.MintlayerSurveillanceViewModel(app)

    // 1. Verify spotPairSymbol() resolves strictly to on-chain DEX label with zero CEX or TradingView branding
    for (venue in com.example.data.model.ExchangeType.entries) {
      val symbol = venue.spotPairSymbol()
      org.junit.Assert.assertTrue("Expected On-Chain DEX symbol for ${venue.name}: $symbol", symbol.contains("On-Chain DEX"))
      org.junit.Assert.assertFalse(
        "Spot pair symbol must never contain TradingView",
        symbol.contains("TradingView", ignoreCase = true)
      )
    }

    // 2. Verify all 4 primary hubs (Radar=0, Chart=1, Wallets=2, Intel=3) + Alerts(4) & Guide(5)
    vm.setNavIndex(0)
    assertEquals(0, vm.currentNavIndex.value)
    for (sub in 0..3) {
      vm.setFeedSubTab(sub)
      assertEquals(sub, vm.feedSubTab.value)
    }

    // Hub 1: Spot Chart (all 4 venues + all timeframes + fullscreen flag)
    vm.setNavIndex(1)
    assertEquals(1, vm.currentNavIndex.value)
    for (venue in com.example.data.model.ExchangeType.entries) {
      vm.setChartExchange(venue)
      assertEquals(venue, vm.selectedChartExchange.value)
    }
    for (tf in com.example.ui.components.ChartTimeframe.entries) {
      vm.setChartTimeframe(tf.label)
      assertEquals(tf.label, vm.selectedChartTimeframe.value)
    }
    vm.setChartFullScreen(true)
    org.junit.Assert.assertTrue(vm.isChartFullScreen.value)
    vm.setChartFullScreen(false)
    org.junit.Assert.assertFalse(vm.isChartFullScreen.value)
    // Entering fullscreen on Chart hub and switching to Wallets hub automatically resets fullscreen chrome
    vm.setChartFullScreen(true)
    org.junit.Assert.assertTrue(vm.isChartFullScreen.value)

    // Hub 2: Wallets (Live Tracker=0, Watchlist=1 + Staking Pool Leaderboard)
    vm.setNavIndex(2)
    org.junit.Assert.assertFalse("Navigating away from Chart hub must exit chart fullscreen", vm.isChartFullScreen.value)
    assertEquals(2, vm.currentNavIndex.value)
    for (tab in 0..1) {
      vm.setWalletsHubSubTab(tab)
      assertEquals(tab, vm.walletsHubSubTab.value)
    }

    // Hub 3: Intel (Analytics=0 across sections 0..3, Forecast=1, Roadmap=2)
    vm.setNavIndex(3)
    assertEquals(3, vm.currentNavIndex.value)
    for (tab in 0..2) {
      vm.setIntelHubSubTab(tab)
      assertEquals(tab, vm.intelHubSubTab.value)
    }
    for (sec in 0..3) {
      vm.setIntelAnalyticsSection(sec)
      assertEquals(sec, vm.intelAnalyticsSection.value)
    }
    org.junit.Assert.assertTrue("Market overview must have positive price", vm.marketOverview.value.price > 0.0)

    // Secondary Header Hubs: Alerts (4) and Guide (5)
    vm.setNavIndex(4)
    assertEquals(4, vm.currentNavIndex.value)
    vm.setNavIndex(5)
    assertEquals(5, vm.currentNavIndex.value)
    org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
    vm.closeForTest()
  }

  @Test
  fun verifyNativeCanvasHeikinAshiAndMaEma20To200Deselection() {
    // 1. Verify ExchangeType entries map to on-chain DEX symbols (zero CEX branding)
    assertEquals("ML/BTC \u2022 On-Chain DEX", com.example.data.model.ExchangeType.MINTLAYER_DEX.spotPairSymbol())
    assertEquals("ML \u2022 On-Chain DEX", com.example.data.model.ExchangeType.GATE_IO.spotPairSymbol())

    // 2. Verify 240-bar warmup computes valid MA 20/50/100/200 and EMA 20/50/100/200 series
    val candles = buildTradingViewCandles(
      basePrice = 0.01485,
      sparkline = listOf(0.0142, 0.0144, 0.0147, 0.01485),
      timeframe = ChartTimeframe.M15,
      exchange = com.example.data.model.ExchangeType.GATE_IO,
      volume24hUsd = 250_000.0
    )
    org.junit.Assert.assertTrue("Expected >= 220 warmed-up bars for MA200/EMA200", candles.size >= 220)
    val latest = candles.last()
    org.junit.Assert.assertTrue(latest.sma20 > 0.0 && latest.sma50 > 0.0 && latest.sma100 > 0.0 && latest.sma200 > 0.0)
    org.junit.Assert.assertTrue(latest.ema20 > 0.0 && latest.ema50 > 0.0 && latest.ema100 > 0.0 && latest.ema200 > 0.0)

    // 3. Verify Heikin Ashi bar math invariants
    val haBars = computeHeikinAshiBars(candles)
    assertEquals(candles.size, haBars.size)
    haBars.forEach { bar ->
      org.junit.Assert.assertTrue(bar.high >= kotlin.math.max(bar.open, bar.close) - 1e-10)
      org.junit.Assert.assertTrue(bar.low <= kotlin.math.min(bar.open, bar.close) + 1e-10)
    }

    // 4. Verify every MA 20/50/100/200 and EMA 20/50/100/200 study toggles ON and OFF cleanly down to emptySet()
    val app = ApplicationProvider.getApplicationContext<android.app.Application>()
    val vm = com.example.ui.viewmodel.MintlayerSurveillanceViewModel(app)
    assertEquals(setOf("MA20", "MA50", "VOL", "MACD"), vm.activeChartIndicators.value)

    // Deselect initial defaults individually
    vm.toggleChartIndicator("MA20")
    vm.toggleChartIndicator("MA50")
    vm.toggleChartIndicator("VOL")
    vm.toggleChartIndicator("MACD")
    assertEquals(emptySet<String>(), vm.activeChartIndicators.value)

    val allMovingAverageKeys = listOf("MA20", "MA50", "MA100", "MA200", "EMA20", "EMA50", "EMA100", "EMA200")
    allMovingAverageKeys.forEach { key ->
      vm.toggleChartIndicator(key)
      org.junit.Assert.assertTrue("$key should be active after selecting", key in vm.activeChartIndicators.value)
    }
    assertEquals(allMovingAverageKeys.toSet(), vm.activeChartIndicators.value)

    allMovingAverageKeys.forEach { key ->
      vm.toggleChartIndicator(key)
      org.junit.Assert.assertFalse("$key should be deselected cleanly", key in vm.activeChartIndicators.value)
    }
    assertEquals(emptySet<String>(), vm.activeChartIndicators.value)

    // 5. Verify isRobolectricUnitTest() triggers in local JVM Robolectric test environment
    org.junit.Assert.assertTrue(com.example.ui.components.isRobolectricUnitTest())
    vm.closeForTest()
  }

  @Test
  fun verifyRadarFiltersResetCleanly() {
    val app = ApplicationProvider.getApplicationContext<android.app.Application>()
    val vm = com.example.ui.viewmodel.MintlayerSurveillanceViewModel(app)

    vm.setFilterWalletLabel(com.example.data.model.WalletLabelType.EXCHANGE_WALLET)
    vm.setMinAmountFilter(25_000.0)
    assertEquals(com.example.data.model.WalletLabelType.EXCHANGE_WALLET, vm.filters.value.selectedWalletLabel)
    assertEquals(25_000.0, vm.filters.value.minAmountMl, 0.01)
    vm.resetFilters()
    org.junit.Assert.assertNull(vm.filters.value.selectedWalletLabel)
    assertEquals(0.0, vm.filters.value.minAmountMl, 0.01)
    vm.closeForTest()
  }

  @Test
  fun verifyStrictVerifiedCexDetectionAndSnapshotVersionV3() = kotlinx.coroutines.runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val db = androidx.room.Room.inMemoryDatabaseBuilder(
      context,
      com.example.data.local.AppDatabase::class.java
    ).allowMainThreadQueries().build()
    val repoJob = kotlinx.coroutines.SupervisorJob()
    val repoScope = kotlinx.coroutines.CoroutineScope(repoJob + kotlinx.coroutines.Dispatchers.Unconfined)
    val repository = com.example.data.repository.MintlayerRepository(
      trackedWalletDao = db.trackedWalletDao(),
      scope = repoScope,
    )
    try {
      // 1. Round (>= 500 ML) and large (>= 10,000 ML) self-custody transfers must NEVER be guessed as CEX
      org.junit.Assert.assertNull(
        repository.detectMainnetCounterpartyExchange("mtc1qselfcustodypeerwallet000000000000001", 500.0)
      )
      org.junit.Assert.assertNull(
        repository.detectMainnetCounterpartyExchange("mtc1qselfcustodypeerwallet000000000000002", 1_000.0)
      )
      org.junit.Assert.assertNull(
        repository.detectMainnetCounterpartyExchange("mtc1qselfcustodystakingwhale000000000003", 250_000.0)
      )

      // 2. Fabricated exchange address map is empty so no arbitrary Mainnet UTXO tx is misattributed to a CEX
      org.junit.Assert.assertTrue(com.example.data.repository.MintlayerRepository.KNOWN_EXCHANGE_WALLETS.isEmpty())

      // 3. Persisted snapshot cache uses schema v7 to invalidate legacy contaminated snapshots
      assertEquals(
        "mintlayer_verified_wallet_snapshots_v3",
        com.example.ui.viewmodel.MintlayerSurveillanceViewModel.VERIFIED_WALLET_SNAPSHOTS_PREFS
      )
      assertEquals(
        7,
        com.example.ui.viewmodel.MintlayerSurveillanceViewModel.CURRENT_SNAPSHOT_SCHEMA_VERSION
      )
    } finally {
      repository.close()
      db.close()
    }
  }
}



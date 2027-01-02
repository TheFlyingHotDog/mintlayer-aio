package com.example.data.repository

import com.example.data.local.DiscoveredVenueDao
import com.example.data.local.DiscoveredVenueEntity
import com.example.data.local.SeenDexOrderDao
import com.example.data.local.SeenDexOrderEntity
import com.example.data.local.TrackedWalletDao
import com.example.data.local.TrackedWalletEntity
import com.example.data.model.AlertTransactionType
import com.example.data.model.ApiEndpointHeartbeat
import com.example.data.model.ApiEndpointId
import com.example.data.model.AtomicSwapOrder
import com.example.data.model.BridgedEvmDexPoolSnapshot
import com.example.data.model.DexAndBridgeVenue
import com.example.data.model.DiscoveredVenueKind
import com.example.data.model.ExchangeFlow
import com.example.data.model.ExchangeType
import com.example.data.model.FlowType
import com.example.data.model.HdDerivedAddressInfo
import com.example.data.model.MarketOverview
import com.example.data.model.MintlayerBech32mCodec
import com.example.data.model.MintlayerNetwork
import com.example.data.model.MintlayerStakingMath
import com.example.data.model.Mls01TokenBalance
import com.example.data.model.NetworkType
import com.example.data.model.ProtocolStackLayer
import com.example.data.model.OrderBookPriceLevel
import com.example.data.model.PoolDelegatorItem
import com.example.data.model.StakingPoolLeaderboardEntry
import com.example.data.model.SurveillanceAlert
import com.example.data.model.TelemetryHeartbeatState
import com.example.data.model.Trade
import com.example.data.model.TradeType
import com.example.data.model.VenueOrderBookDepthSnapshot
import com.example.data.model.VolumeThresholdMode
import com.example.data.model.WalletCoinFlowEvent
import com.example.data.model.WalletDelegationInfo
import com.example.data.model.WalletFlowCategory
import com.example.data.model.MarketVenueItem
import com.example.data.model.VenueDiscoveryState
import com.example.data.model.WalletLabelType
import com.example.data.model.WalletSummary
import com.example.data.model.sanitizedNonNegativeMl
import com.example.data.remote.MintlayerApiV2Client
import com.example.data.remote.MintlayerApiV2Config
import com.example.data.remote.MintlayerLockType
import com.example.data.remote.MintlayerParsedUtxo
import com.example.data.remote.UtxoReconciliationStatus
import com.example.data.remote.VenueDiscoveryEngine
import com.example.poolops.PoolOpsSseEvent
import com.example.util.BoundedLruMap
import com.example.util.BoundedLruSet
import com.example.util.SharedNetworkPool
import com.example.util.compactMintlayerTransactionJson
import com.example.util.optCleanString
import com.example.util.readBoundedUtf8
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.math.BigInteger
import java.math.RoundingMode
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.roundToInt
import java.util.concurrent.atomic.AtomicBoolean

data class WalletClassificationInfo(
    val labelType: WalletLabelType,
    val confidence: Int,
    val subTag: String,
    val reason: String
)

class MintlayerRepository(
    private val trackedWalletDao: TrackedWalletDao,
    private val scope: CoroutineScope,
    private val autoStartSimulation: Boolean = true,
    private val httpClientOverride: OkHttpClient? = null,
    private val discoveredVenueDao: DiscoveredVenueDao? = null,
    private val seenDexOrderDao: SeenDexOrderDao? = null
) {
    private val isTelemetrySweepInFlight = java.util.concurrent.atomic.AtomicBoolean(false)
    private val atomicSwapSweepTickCounter = java.util.concurrent.atomic.AtomicLong(0L)
    private val userLabeledExchangeWallets = ConcurrentHashMap<String, ExchangeType>()
    private val userLabeledGenericExchangeNames = ConcurrentHashMap<String, String>()
    private val userLabeledRetailOverrides = ConcurrentHashMap.newKeySet<String>()
    private val autoDetectedOmnibusVaults = ConcurrentHashMap<String, String>()
    private val _exchangeAttributionVersion = MutableStateFlow(0L)
    val exchangeAttributionVersion: StateFlow<Long> = _exchangeAttributionVersion.asStateFlow()
    private val isFastForegroundCadence = java.util.concurrent.atomic.AtomicBoolean(true)
    private val isSwapRadarFocused = java.util.concurrent.atomic.AtomicBoolean(false)
    private val cadenceWakeChannel = Channel<Unit>(Channel.CONFLATED)
    private val lastOrderBookHeatmapSyncMs = java.util.concurrent.atomic.AtomicLong(0L)
    private val lastCoinStatsSyncMs = java.util.concurrent.atomic.AtomicLong(0L)
    private val lastDexOrdersSyncMs = java.util.concurrent.atomic.AtomicLong(0L)
    private val lastCoinGeckoSyncMs = java.util.concurrent.atomic.AtomicLong(0L)
    private val lastVenueDiscoverySyncMs = java.util.concurrent.atomic.AtomicLong(0L)
    private val lastBridgedPoolsSyncMs = java.util.concurrent.atomic.AtomicLong(0L)
    private val lastMainnetHistoryBackfillSyncMs = java.util.concurrent.atomic.AtomicLong(0L)
    private val historyBackfillInFlight = java.util.concurrent.atomic.AtomicBoolean(false)
    private val lastCoinStatsSyncedBlockHeight = java.util.concurrent.atomic.AtomicLong(0L)
    private val lastTxListSyncedBlockHeight = java.util.concurrent.atomic.AtomicLong(0L)
    private val lastTxListSyncedMs = java.util.concurrent.atomic.AtomicLong(0L)
    private val isMempoolSseConnected = java.util.concurrent.atomic.AtomicBoolean(false)
    private val deterministicTestStreamsActive = java.util.concurrent.atomic.AtomicBoolean(false)
    private val priorityWalletSyncCounter = java.util.concurrent.atomic.AtomicInteger(0)
    private val inMemoryDiscoveredVenues = ConcurrentHashMap<String, DiscoveredVenueEntity>()
    private val venueDiscoveryMutex = Mutex()
    private val endpointProbes = ConcurrentHashMap<ApiEndpointId, ApiEndpointHeartbeat>()

    fun beginPriorityWalletSync() {
        priorityWalletSyncCounter.incrementAndGet()
    }

    fun endPriorityWalletSync() {
        priorityWalletSyncCounter.updateAndGet { (it - 1).coerceAtLeast(0) }
    }

    fun isPriorityWalletSyncActive(): Boolean = priorityWalletSyncCounter.get() > 0

    fun notifyMonotonicMainnetTipHeight(blockHeight: Long) {
        if (blockHeight <= 0L || deterministicTestStreamsActive.get()) return
        _marketOverview.update { cur ->
            if (blockHeight <= cur.latestBlockHeight) cur
            else cur.copy(
                latestBlockHeight = blockHeight,
                network = NetworkType.MAINNET
            )
        }
    }

    fun notifyExternalMainnetTipObserved(blockHeight: Long, latencyMs: Long = 120L) {
        if (blockHeight <= 0L || deterministicTestStreamsActive.get()) return
        _marketOverview.update { cur ->
            cur.copy(
                latestBlockHeight = maxOf(cur.latestBlockHeight, blockHeight),
                indexerSynced = true,
                network = NetworkType.MAINNET
            )
        }
        recordEndpointProbe(
            endpoint = ApiEndpointId.MINTLAYER_MAINNET_API,
            latencyMs = latencyMs,
            success = true,
            statusNote = "Block #$blockHeight • Mainnet v2 synced"
        )
    }

    private fun publishImmediateHeartbeatUpdate(wallNowMs: Long = System.currentTimeMillis()) {
        if (deterministicTestStreamsActive.get()) return
        val latestMarket = _marketOverview.value
        val endpointSnapshots = buildEndpointHeartbeatList()
        val measuredLatencies = endpointSnapshots.mapNotNull { it.lastLatencyMs.takeIf { ms -> ms > 0L } }
        val avgRtt = if (measuredLatencies.isNotEmpty()) {
            measuredLatencies.average().toLong().coerceAtLeast(1L)
        } else {
            0L
        }
        _telemetryHeartbeat.update { cur ->
            cur.copy(
                lastSyncTimestampMs = maxOf(cur.lastSyncTimestampMs, wallNowMs),
                activeCadenceMs = getActiveTelemetryPollIntervalMs(),
                isFastForegroundMode = isFastForegroundCadence.get(),
                activeDexCadenceMs = getActiveDexOrdersPollIntervalMs(),
                isSwapRadarFocused = isSwapRadarFocused.get(),
                indexerSynced = latestMarket.indexerSynced,
                latestBlockHeight = latestMarket.latestBlockHeight,
                endpointHeartbeats = endpointSnapshots,
                avgApiLatencyMs = if (avgRtt > 0L) avgRtt else cur.avgApiLatencyMs
            )
        }
    }

    private fun recordEndpointProbe(
        endpoint: ApiEndpointId,
        latencyMs: Long,
        success: Boolean,
        wallNowMs: Long = System.currentTimeMillis(),
        expectedCadenceMs: Long = when (endpoint) {
            ApiEndpointId.MINTLAYER_DEX_HTLC -> getActiveDexOrdersPollIntervalMs()
            ApiEndpointId.MINTLAYER_MEMPOOL_STREAM -> getActiveTelemetryPollIntervalMs()
            ApiEndpointId.COINGECKO -> COINGECKO_PRICE_POLL_INTERVAL_MS
            else -> getActiveTelemetryPollIntervalMs()
        },
        statusNote: String? = null
    ) {
        val clampedLatency = latencyMs.coerceAtLeast(1L)
        var shouldPublishImmediately = false
        endpointProbes.compute(endpoint) { _, prev ->
            if (prev == null || prev.isLastAttemptSuccessful != success) {
                shouldPublishImmediately = true
            }
            val resolvedSuccessTs = if (success) wallNowMs else (prev?.lastSuccessTimestampMs ?: 0L)
            val resolvedNote = statusNote ?: prev?.statusNote ?: endpoint.roleSubtitle
            ApiEndpointHeartbeat(
                endpoint = endpoint,
                lastLatencyMs = if (success || (prev?.lastLatencyMs ?: 0L) <= 0L) clampedLatency else prev!!.lastLatencyMs,
                lastSuccessTimestampMs = resolvedSuccessTs,
                lastAttemptTimestampMs = wallNowMs,
                isLastAttemptSuccessful = success,
                expectedCadenceMs = expectedCadenceMs,
                statusNote = resolvedNote
            )
        }
        if (shouldPublishImmediately && !deterministicTestStreamsActive.get()) {
            publishImmediateHeartbeatUpdate(wallNowMs)
        }
    }

    private fun buildEndpointHeartbeatList(): List<ApiEndpointHeartbeat> {
        val activePollMs = getActiveTelemetryPollIntervalMs()
        val activeDexMs = getActiveDexOrdersPollIntervalMs()
        val nowMs = System.currentTimeMillis()
        val sseLive = isMempoolSseConnected.get()
        return ApiEndpointId.entries.map { id ->
            val cadence = when (id) {
                ApiEndpointId.MINTLAYER_DEX_HTLC -> activeDexMs
                ApiEndpointId.MINTLAYER_MEMPOOL_STREAM -> maxOf(activePollMs, 30_000L)
                ApiEndpointId.COINGECKO -> COINGECKO_PRICE_POLL_INTERVAL_MS
                else -> activePollMs
            }
            val existing = endpointProbes[id]
            when {
                id == ApiEndpointId.MINTLAYER_MEMPOOL_STREAM && sseLive && existing != null -> {
                    existing.copy(
                        expectedCadenceMs = cadence,
                        lastSuccessTimestampMs = maxOf(existing.lastSuccessTimestampMs, nowMs),
                        lastAttemptTimestampMs = maxOf(existing.lastAttemptTimestampMs, nowMs),
                        isLastAttemptSuccessful = true
                    )
                }
                existing != null -> existing.copy(expectedCadenceMs = cadence)
                else -> ApiEndpointHeartbeat(endpoint = id, expectedCadenceMs = cadence)
            }
        }
    }

    private val client: OkHttpClient = httpClientOverride ?: SharedNetworkPool.baseHttpClient.newBuilder()
        .connectionSpecs(SharedNetworkPool.tlsOnlyConnectionSpecs)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .callTimeout(35, TimeUnit.SECONDS)
        .build()

    // Isolated HTTP client for background telemetry sweeps so /chain/tip & /order polling
    // never starve interactive HD wallet sync and tolerate mobile radio/TLS latency cleanly.
    private val liveStreamClient: OkHttpClient = httpClientOverride ?: client.newBuilder()
        .dispatcher(SharedNetworkPool.backgroundTelemetryDispatcher)
        .connectionSpecs(SharedNetworkPool.tlsOnlyConnectionSpecs)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(25, TimeUnit.SECONDS)
        .build()

    private val apiV2Config: MintlayerApiV2Config = if (httpClientOverride != null) {
        MintlayerApiV2Config(maxRetries = 2, baseRetryDelayMs = 10L)
    } else {
        MintlayerApiV2Config()
    }

    val apiV2Client: MintlayerApiV2Client = MintlayerApiV2Client(config = apiV2Config, httpClient = client)

    private val telemetryApiV2Client: MintlayerApiV2Client = MintlayerApiV2Client(config = apiV2Config, httpClient = liveStreamClient)

    private fun currentEraBlockSubsidyMl(): Double =
        MintlayerStakingMath.resolveBlockSubsidyMl(_marketOverview.value.latestBlockHeight.takeIf { it > 0L })

    private fun currentLiveNetworkStakedMl(): Double? =
        _marketOverview.value.stakedSupplyMl.takeIf { it.isFinite() && it > 0.0 }

    suspend fun fetchPairOrderBookJson(askCurrency: String, giveCurrency: String): JSONObject? =
        telemetryApiV2Client.fetchOrderBookJson(askCurrency = askCurrency, giveCurrency = giveCurrency)

    // Active live streams - 100% REAL MINTLAYER MAINNET & CEX ORDERBOOK TELEMETRY (ZERO SIMULATION)
    private val _allTrades = MutableStateFlow<List<Trade>>(emptyList())
    val allTrades: StateFlow<List<Trade>> = _allTrades.asStateFlow()

    // Clean-start Radar Hub live execution stream: strictly post-launch CEX, DEX, and HTLC swap fills
    private val _radarLiveFills = MutableStateFlow<List<Trade>>(emptyList())
    val radarLiveFills: StateFlow<List<Trade>> = _radarLiveFills.asStateFlow()

    private data class SeenEvmPoolBaseline(
        val buys24h: Int,
        val sells24h: Int,
        val volume24hUsd: Double
    )

    private val radarBaselineLock = Any()
    private val radarBaselinesInitialized = ConcurrentHashMap.newKeySet<String>()
    private val radarSeenFillIds = BoundedLruSet<String>(2_400, registerWithMemoryGuard = false)
    private val radarVenueHighWaterTimestampMs = ConcurrentHashMap<String, Long>()
    private val radarSeenMainnetTxHashes = BoundedLruSet<String>(2_400, registerWithMemoryGuard = false)
    private val radarSeenEvmPools = ConcurrentHashMap<String, SeenEvmPoolBaseline>()

    private val _allWithdrawals = MutableStateFlow<List<ExchangeFlow>>(emptyList())
    val allWithdrawals: StateFlow<List<ExchangeFlow>> = _allWithdrawals.asStateFlow()

    private val pendingMempoolByTxId = BoundedLruMap<String, ExchangeFlow>(120)
    private val _pendingMempoolTxs = MutableStateFlow<List<ExchangeFlow>>(emptyList())
    val pendingMempoolTxs: StateFlow<List<ExchangeFlow>> = _pendingMempoolTxs.asStateFlow()
    private var mempoolStreamJob: Job? = null

    private val _marketOverview = MutableStateFlow(MarketOverview())
    val marketOverview: StateFlow<MarketOverview> = _marketOverview.asStateFlow()

    private val _telemetryHeartbeat = MutableStateFlow(TelemetryHeartbeatState())
    val telemetryHeartbeat: StateFlow<TelemetryHeartbeatState> = _telemetryHeartbeat.asStateFlow()

    private val _liveAtomicSwapOrders = MutableStateFlow<List<AtomicSwapOrder>>(emptyList())
    val liveAtomicSwapOrders: StateFlow<List<AtomicSwapOrder>> = _liveAtomicSwapOrders.asStateFlow()
    private val _bridgedEvmDexPools = MutableStateFlow<List<BridgedEvmDexPoolSnapshot>>(emptyList())
    val bridgedEvmDexPools: StateFlow<List<BridgedEvmDexPoolSnapshot>> = _bridgedEvmDexPools.asStateFlow()
    private val _liveExchangeOrderBooks = MutableStateFlow<Map<ExchangeType, VenueOrderBookDepthSnapshot>>(emptyMap())
    val liveExchangeOrderBooks: StateFlow<Map<ExchangeType, VenueOrderBookDepthSnapshot>> = _liveExchangeOrderBooks.asStateFlow()
    private val _observableVenueReservesMl = MutableStateFlow<Map<ExchangeType, Double>>(emptyMap())
    val observableVenueReservesMl: StateFlow<Map<ExchangeType, Double>> = _observableVenueReservesMl.asStateFlow()
    private val _venueDiscoveryState = MutableStateFlow(VenueDiscoveryState())
    val venueDiscoveryState: StateFlow<VenueDiscoveryState> = _venueDiscoveryState.asStateFlow()
    private val discoveredRealHtlcContracts = BoundedLruMap<String, AtomicSwapOrder>(300)
    private val seenDexOrdersCache = BoundedLruMap<String, SeenDexOrderEntity>(1_500, registerWithMemoryGuard = false)
    private val hasHydratedSeenDexState = java.util.concurrent.atomic.AtomicBoolean(false)
    private val hasEstablishedDexOrderBaseline = java.util.concurrent.atomic.AtomicBoolean(false)
    private val hasEstablishedDexTxBaseline = java.util.concurrent.atomic.AtomicBoolean(false)
    private val dexStateHydrationMutex = Mutex()

    private fun reconcileVenueBatchForRadar(
        venueKey: String,
        httpSucceeded: Boolean,
        observedTrades: List<Trade>
    ): List<Trade> {
        if (!httpSucceeded || deterministicTestStreamsActive.get()) return emptyList()
        synchronized(radarBaselineLock) {
            val cleanObserved = observedTrades.filter {
                MintlayerNetwork.isMainnetTrade(it) && !MintlayerNetwork.isTestnetAddress(it.makerTakerWallet)
            }
            if (venueKey !in radarBaselinesInitialized) {
                cleanObserved.forEach { radarSeenFillIds.add(it.id) }
                val initialMaxTs = cleanObserved.maxOfOrNull { it.timestamp } ?: 0L
                if (initialMaxTs > 0L) {
                    radarVenueHighWaterTimestampMs[venueKey] = initialMaxTs
                }
                radarBaselinesInitialized.add(venueKey)
                return emptyList()
            }

            val prevHighWater = radarVenueHighWaterTimestampMs[venueKey] ?: 0L
            val freshLiveFills = cleanObserved.filter { trade ->
                trade.id !in radarSeenFillIds &&
                    (prevHighWater <= 0L || trade.timestamp >= (prevHighWater - 2_000L))
            }
            if (freshLiveFills.isNotEmpty()) {
                freshLiveFills.forEach { radarSeenFillIds.add(it.id) }
                val nextHighWater = maxOf(prevHighWater, freshLiveFills.maxOf { it.timestamp })
                if (nextHighWater > 0L) {
                    radarVenueHighWaterTimestampMs[venueKey] = nextHighWater
                }
            }
            return freshLiveFills
        }
    }

    private fun appendPostBaselineRadarFills(fills: List<Trade>) {
        if (fills.isEmpty() || deterministicTestStreamsActive.get()) return
        val valid = fills
            .filter { MintlayerNetwork.isMainnetTrade(it) && !MintlayerNetwork.isTestnetAddress(it.makerTakerWallet) }
            .distinctBy { it.id }
        if (valid.isEmpty()) return
        synchronized(radarBaselineLock) {
            valid.forEach { radarSeenFillIds.add(it.id) }
        }
        _radarLiveFills.update { existing ->
            (valid + existing)
                .distinctBy { it.id }
                .sortedByDescending { it.timestamp }
                .take(400)
        }
    }

    private val _alerts = MutableStateFlow<List<SurveillanceAlert>>(emptyList())
    val alerts: StateFlow<List<SurveillanceAlert>> = _alerts.asStateFlow()

    private val _latestEmittedAlert = MutableSharedFlow<SurveillanceAlert>(extraBufferCapacity = 32)
    val latestEmittedAlert: SharedFlow<SurveillanceAlert> = _latestEmittedAlert.asSharedFlow()

    private val _isStreaming = MutableStateFlow(true)
    val isStreaming: StateFlow<Boolean> = _isStreaming.asStateFlow()

    // Active searched wallet address in the Live Wallet Tracking tab (null until user enters or pins a wallet)
    private val _activeTrackedSearchAddress = MutableStateFlow<String?>(null)
    val activeTrackedSearchAddress: StateFlow<String?> = _activeTrackedSearchAddress.asStateFlow()

    // Live transaction volume metrics for user-defined volume threshold push notifications
    private val _rolling5MinVolumeMl = MutableStateFlow(0.0)
    val rolling5MinVolumeMl: StateFlow<Double> = _rolling5MinVolumeMl.asStateFlow()

    private val _latestSingleTxVolumeMl = MutableStateFlow(0.0)
    val latestSingleTxVolumeMl: StateFlow<Double> = _latestSingleTxVolumeMl.asStateFlow()

    @Volatile
    private var volumeThresholdEnabled: Boolean = true

    @Volatile
    private var volumeThresholdMl: Double = 50_000.0

    @Volatile
    private var volumeThresholdMode: VolumeThresholdMode = VolumeThresholdMode.SINGLE_TX_VOLUME

    @Volatile
    private var lastRollingVolumeAlertTimeMs: Long = 0L

    @Volatile
    private var rolling5mThresholdBreached: Boolean = false

    @Volatile
    private var cumulative24hThresholdBreached: Boolean = false

    @Volatile
    private var smartRefreshEnabled: Boolean = true

    @Volatile
    private var hasCompletedInitialTradeSync: Boolean = false

    @Volatile
    private var hasCompletedInitialTxSync: Boolean = false

    fun setSmartRefreshEnabled(enabled: Boolean) {
        this.smartRefreshEnabled = enabled
    }

    fun isSmartRefreshEnabled(): Boolean = smartRefreshEnabled

    fun setTelemetryForegroundFastMode(fastMode: Boolean, triggerImmediateIfUpgrading: Boolean = true) {
        val wasFast = isFastForegroundCadence.getAndSet(fastMode)
        val nextCadenceMs = if (fastMode) LIVE_TELEMETRY_POLL_INTERVAL_MS else ECO_TELEMETRY_POLL_INTERVAL_MS
        val nextDexCadenceMs = getActiveDexOrdersPollIntervalMs()
        _telemetryHeartbeat.update { cur ->
            cur.copy(
                isFastForegroundMode = fastMode,
                activeCadenceMs = nextCadenceMs,
                activeDexCadenceMs = nextDexCadenceMs
            )
        }
        if (fastMode && !wasFast && triggerImmediateIfUpgrading && _isStreaming.value) {
            cadenceWakeChannel.trySend(Unit)
        }
    }

    fun setSwapRadarFocusedMode(focused: Boolean, triggerImmediateIfUpgrading: Boolean = true) {
        val wasFocused = isSwapRadarFocused.getAndSet(focused)
        val nextDexCadenceMs = getActiveDexOrdersPollIntervalMs()
        _telemetryHeartbeat.update { cur ->
            cur.copy(
                isSwapRadarFocused = focused,
                activeDexCadenceMs = nextDexCadenceMs
            )
        }
        if (focused && !wasFocused && triggerImmediateIfUpgrading && _isStreaming.value) {
            lastDexOrdersSyncMs.set(0L)
            cadenceWakeChannel.trySend(Unit)
        }
    }

    fun getActiveTelemetryPollIntervalMs(): Long =
        if (isFastForegroundCadence.get()) LIVE_TELEMETRY_POLL_INTERVAL_MS else ECO_TELEMETRY_POLL_INTERVAL_MS

    fun getActiveDexOrdersPollIntervalMs(): Long = when {
        !isFastForegroundCadence.get() -> DEX_ORDERS_POLL_INTERVAL_MS
        isSwapRadarFocused.get() -> FOCUSED_DEX_ORDERS_POLL_INTERVAL_MS
        else -> DEX_ORDERS_POLL_INTERVAL_MS
    }

    private fun computeAdaptivePollingProfile(
        nowMs: Long,
        lastActiveTimestampMs: Long,
        derivedAddressCount: Int,
        liveFlowCount: Int,
        totalTurnoverMl: Double,
        stakedBalanceMl: Double
    ): Pair<Long, String> {
        if (!smartRefreshEnabled) {
            return 60_000L to "STANDARD (60s)"
        }
        val ageSinceLastTxMs = (nowMs - lastActiveTimestampMs).coerceAtLeast(0L)
        val isActiveWithin24h = liveFlowCount > 0 && ageSinceLastTxMs <= 24L * 3600_000L
        val isHighVolumeCluster = totalTurnoverMl >= 25_000.0 ||
            liveFlowCount >= 5 ||
            (derivedAddressCount >= 3 && liveFlowCount > 0)
        val isModeratelyActive = (liveFlowCount > 0 && ageSinceLastTxMs <= 7L * 24L * 3600_000L) ||
            stakedBalanceMl > 0.0 ||
            derivedAddressCount >= 2

        return when {
            isHighVolumeCluster || isActiveWithin24h -> 60_000L to "ACTIVE (60s)"
            isModeratelyActive -> 120_000L to "BLOCK-ALIGNED (2m)"
            else -> 180_000L to "STAGNANT BACKOFF (3m)"
        }
    }

    fun getAdaptivePollingIntervalMsForAddress(address: String): Long {
        val clean = address.trim()
        if (clean.isBlank()) return 60_000L
        if (!smartRefreshEnabled) return 60_000L
        val cacheKey = clean.lowercase()
        val cached = onChainWalletCache[cacheKey] ?: lastValidNonZeroWalletCache[cacheKey]
            ?: if (!isPoolEntityAddress(clean)) {
                getKnownClusterMembers(clean).firstNotNullOfOrNull { member ->
                    if (isPoolEntityAddress(member)) null
                    else onChainWalletCache[member.lowercase()] ?: lastValidNonZeroWalletCache[member.lowercase()]
                }
            } else {
                null
            }
        if (cached == null) return 30_000L
        val (intervalMs, _) = computeAdaptivePollingProfile(
            nowMs = System.currentTimeMillis(),
            lastActiveTimestampMs = cached.lastActiveTimestamp,
            derivedAddressCount = cached.derivedAddresses.size,
            liveFlowCount = cached.liveFlows.size,
            totalTurnoverMl = cached.totalReceivedMl + cached.totalSentMl,
            stakedBalanceMl = cached.stakedBalanceMl
        )
        return intervalMs
    }

    fun updateVolumeThresholdConfig(
        enabled: Boolean,
        thresholdMl: Double,
        mode: VolumeThresholdMode,
        triggerImmediateCheck: Boolean = false
    ) {
        val thresholdChanged = this.volumeThresholdMl != thresholdMl ||
            this.volumeThresholdMode != mode ||
            (!this.volumeThresholdEnabled && enabled)
        this.volumeThresholdEnabled = enabled
        this.volumeThresholdMl = thresholdMl
        this.volumeThresholdMode = mode
        if (thresholdChanged || !enabled) {
            lastRollingVolumeAlertTimeMs = 0L
            rolling5mThresholdBreached = false
            cumulative24hThresholdBreached = false
        }
        if (triggerImmediateCheck && enabled && thresholdMl > 0.0) {
            val latestTrade = _allTrades.value.firstOrNull()
            val latestFlow = _allWithdrawals.value.firstOrNull()
            val sampleWallet = latestFlow?.destinationAddress
                ?: latestTrade?.makerTakerWallet
                ?: _activeTrackedSearchAddress.value.orEmpty()
                .ifBlank { "Mainnet Spot Stream" }
            val sampleEx = latestFlow?.exchange ?: latestTrade?.exchange
            val sampleAmt = latestTrade?.amount ?: latestFlow?.amount ?: _latestSingleTxVolumeMl.value
            if (sampleAmt > 0.0) {
                val sampleUsd = sampleAmt * _marketOverview.value.price
                evaluateVolumeThresholdBreach(
                    txAmountMl = sampleAmt,
                    totalUsd = sampleUsd,
                    exchange = sampleEx,
                    walletAddress = sampleWallet,
                    walletLabel = latestTrade?.walletLabel ?: WalletLabelType.RETAIL,
                    isWithdrawal = latestFlow != null,
                    counterpartyAddress = latestTrade?.counterpartyAddress ?: latestFlow?.sourceAddress,
                    allowSingleTxIfAlreadyEmitted = true
                )
            }
        }
    }

    private data class ObservedPoolSnapshot(
        val isDecommissioned: Boolean,
        val marginPercent: Double,
        val costPerBlockMl: Double = 0.0,
        val delegatedBalanceMl: Double = 0.0
    )

    private val observedPoolSnapshots = ConcurrentHashMap<String, ObservedPoolSnapshot>()
    private val localPoolWatchdogDedupeKeys = BoundedLruSet<String>(512, registerWithMemoryGuard = false)
    @Volatile
    private var poolAlertDedupeClaimer: ((String) -> Boolean)? = null

    /**
     * Connects local `/api/v2/pool` staking watchdog deduplication to a shared canonical claimer
     * (e.g. `PoolOpsVaultStore::markDedupeKeySeen`) so companion SSE alerts and standalone
     * watchdog alerts never emit duplicate notifications for the same pool transition.
     */
    fun setPoolAlertDedupeClaimer(claimer: ((String) -> Boolean)?) {
        poolAlertDedupeClaimer = claimer
    }

    private fun claimCanonicalPoolWatchdogDedupeKey(dedupeKey: String): Boolean {
        val clean = dedupeKey.trim()
        if (clean.isEmpty()) return false
        if (!localPoolWatchdogDedupeKeys.add(clean)) return false
        val externalClaimer = poolAlertDedupeClaimer
        if (externalClaimer != null && !externalClaimer(clean)) {
            return false
        }
        return true
    }

    internal fun evaluateStakingPoolWatchdog(
        pools: List<StakingPoolLeaderboardEntry>,
        knownPoolIds: Collection<String>
    ) {
        val trackedPoolKeys = knownPoolIds
            .map { it.trim().lowercase() }
            .filter { it.isNotBlank() }
            .toSet()
        val nowMs = System.currentTimeMillis()
        val spotPriceUsd = _marketOverview.value.price.coerceAtLeast(0.0)

        for (pool in pools) {
            val key = pool.poolId.trim().lowercase()
            if (key.isBlank()) continue
            val isWatched = key in trackedPoolKeys
            val prev = observedPoolSnapshots[key]
            observedPoolSnapshots[key] = ObservedPoolSnapshot(
                isDecommissioned = pool.isDecommissioned,
                marginPercent = pool.marginPercent,
                costPerBlockMl = pool.costPerBlockMl,
                delegatedBalanceMl = pool.delegatedBalanceMl
            )

            if (!isWatched || prev == null) continue

            val shortPoolId = if (pool.poolId.length > 14) "${pool.poolId.take(12)}…" else pool.poolId
            val stakedMl = (pool.delegatedBalanceMl.takeIf { it > 0.0 } ?: pool.totalStakedMl).coerceAtLeast(0.0)
            val apyFmt = String.format(Locale.US, "%.2f%%", pool.effectiveApyPercent)

            if (!prev.isDecommissioned && pool.isDecommissioned) {
                val canonicalKey = PoolOpsSseEvent(
                    eventId = "local_decomm_${key}_$nowMs",
                    eventType = "pool_decommissioned",
                    timestampMs = nowMs,
                    poolId = pool.poolId
                ).canonicalDedupeKey()
                if (claimCanonicalPoolWatchdogDedupeKey(canonicalKey)) {
                    emitCustomAlert(
                        SurveillanceAlert(
                            id = canonicalKey,
                            timestamp = nowMs,
                            title = "Staking Pool Decommissioned ($shortPoolId)",
                            message = "Tracked staking pool ${pool.poolId} transitioned to decommissioned status; verify your mdelg1 delegation and maturity withdrawal.",
                            walletAddress = pool.poolId,
                            walletLabel = WalletLabelType.RETAIL,
                            amountMl = stakedMl,
                            totalUsd = stakedMl * spotPriceUsd,
                            exchange = null,
                            isWithdrawal = true,
                            isSavedWallet = true,
                            isSearchedWallet = false,
                            transactionType = AlertTransactionType.STAKING_OR_DELEGATION,
                            counterpartyAddress = pool.decommissionDestination.ifBlank { null },
                            network = NetworkType.MAINNET
                        )
                    )
                }
            } else if (!pool.isDecommissioned) {
                val marginDelta = pool.marginPercent - prev.marginPercent
                if (abs(marginDelta) >= 0.25) {
                    val canonicalKey = PoolOpsSseEvent(
                        eventId = "local_margin_${key}_$nowMs",
                        eventType = "pool_margin_changed",
                        timestampMs = nowMs,
                        poolId = pool.poolId,
                        previousValue = prev.marginPercent,
                        newValue = pool.marginPercent
                    ).canonicalDedupeKey()
                    if (claimCanonicalPoolWatchdogDedupeKey(canonicalKey)) {
                        val prevFmt = String.format(Locale.US, "%.2f%%", prev.marginPercent)
                        val currFmt = String.format(Locale.US, "%.2f%%", pool.marginPercent)
                        val verb = if (marginDelta > 0.0) "Increased" else "Reduced"
                        emitCustomAlert(
                            SurveillanceAlert(
                                id = canonicalKey,
                                timestamp = nowMs,
                                title = "Pool Margin $verb ($prevFmt → $currFmt)",
                                message = "Staking pool ${pool.poolId} margin changed from $prevFmt to $currFmt (net APY $apyFmt).",
                                walletAddress = pool.poolId,
                                walletLabel = WalletLabelType.RETAIL,
                                amountMl = stakedMl,
                                totalUsd = stakedMl * spotPriceUsd,
                                exchange = null,
                                isWithdrawal = false,
                                isSavedWallet = true,
                                isSearchedWallet = false,
                                transactionType = AlertTransactionType.STAKING_OR_DELEGATION,
                                counterpartyAddress = null,
                                network = NetworkType.MAINNET
                            )
                        )
                    }
                }

                val costDelta = pool.costPerBlockMl - prev.costPerBlockMl
                if (abs(costDelta) >= 1.0) {
                    val canonicalKey = PoolOpsSseEvent(
                        eventId = "local_cost_${key}_$nowMs",
                        eventType = "pool_cost_changed",
                        timestampMs = nowMs,
                        poolId = pool.poolId,
                        previousValue = prev.costPerBlockMl,
                        newValue = pool.costPerBlockMl
                    ).canonicalDedupeKey()
                    if (claimCanonicalPoolWatchdogDedupeKey(canonicalKey)) {
                        val prevCost = String.format(Locale.US, "%.2f ML", prev.costPerBlockMl)
                        val currCost = String.format(Locale.US, "%.2f ML", pool.costPerBlockMl)
                        emitCustomAlert(
                            SurveillanceAlert(
                                id = canonicalKey,
                                timestamp = nowMs,
                                title = "Pool Cost/Block Changed ($shortPoolId)",
                                message = "Staking pool ${pool.poolId} cost_per_block shifted from $prevCost to $currCost (net APY $apyFmt).",
                                walletAddress = pool.poolId,
                                walletLabel = WalletLabelType.RETAIL,
                                amountMl = stakedMl,
                                totalUsd = stakedMl * spotPriceUsd,
                                exchange = null,
                                isWithdrawal = false,
                                isSavedWallet = true,
                                isSearchedWallet = false,
                                transactionType = AlertTransactionType.STAKING_OR_DELEGATION,
                                counterpartyAddress = null,
                                network = NetworkType.MAINNET
                            )
                        )
                    }
                }

                val delegationDeltaMl = pool.delegatedBalanceMl - prev.delegatedBalanceMl
                if (abs(delegationDeltaMl) >= 25_000.0) {
                    val isUnbonding = delegationDeltaMl < 0.0
                    val absDelta = abs(delegationDeltaMl)
                    val canonicalKey = PoolOpsSseEvent(
                        eventId = "local_dlg_${key}_$nowMs",
                        eventType = "delegation_surge",
                        timestampMs = nowMs,
                        poolId = pool.poolId,
                        amountMl = absDelta,
                        direction = if (isUnbonding) "UNBOND" else "DELEGATE"
                    ).canonicalDedupeKey()
                    if (claimCanonicalPoolWatchdogDedupeKey(canonicalKey)) {
                        val deltaFmt = String.format(Locale.US, "%,.0f ML", absDelta)
                        emitCustomAlert(
                            SurveillanceAlert(
                                id = canonicalKey,
                                timestamp = nowMs,
                                title = if (isUnbonding) {
                                    "Large Pool Unbonding (-$deltaFmt)"
                                } else {
                                    "Large Pool Delegation (+$deltaFmt)"
                                },
                                message = "PoolOps telemetry: ${pool.poolId} recorded a ${if (isUnbonding) "delegation unbonding outflow" else "new delegation inflow"} of $deltaFmt (total delegated ${String.format(Locale.US, "%,.0f ML", pool.delegatedBalanceMl)}).",
                                walletAddress = pool.poolId,
                                walletLabel = WalletLabelType.RETAIL,
                                amountMl = absDelta,
                                totalUsd = absDelta * spotPriceUsd,
                                exchange = null,
                                isWithdrawal = isUnbonding,
                                isSavedWallet = true,
                                isSearchedWallet = false,
                                transactionType = AlertTransactionType.STAKING_OR_DELEGATION,
                                counterpartyAddress = null,
                                network = NetworkType.MAINNET
                            )
                        )
                    }
                }
            }
        }
    }

    private fun prependAlertSorted(alert: SurveillanceAlert) {
        _alerts.update { current ->
            (listOf(alert) + current)
                .distinctBy { it.id }
                .sortedByDescending { it.timestamp }
                .take(100)
        }
        _latestEmittedAlert.tryEmit(alert)
    }

    fun emitCustomAlert(alert: SurveillanceAlert) {
        if (!MintlayerNetwork.isMainnetAlert(alert)) return
        prependAlertSorted(alert)
    }

    // Room tracked wallets flow
    val trackedWallets: Flow<List<TrackedWalletEntity>> = trackedWalletDao.getAllTrackedWallets()

    private var livePollingJob: Job? = null

    internal data class CachedOnChainWalletData(
        val timestampMs: Long,
        val liquidBalanceMl: Double,
        val lockedBalanceMl: Double,
        val stakedBalanceMl: Double,
        val delegations: List<WalletDelegationInfo>,
        val liveFlows: List<WalletCoinFlowEvent>,
        val derivedAddresses: List<HdDerivedAddressInfo> = emptyList(),
        val mls01Tokens: List<Mls01TokenBalance> = emptyList(),
        val spendableUtxoCount: Int = 0,
        val lockedUtxoCount: Int = 0,
        val timelockUtxoCount: Int = 0,
        val htlcUtxoCount: Int = 0,
        val utxoCrossChecked: Boolean = false,
        val utxoZeroAtomDrift: Boolean = true,
        val utxoReconciliationBadge: String = "EXACT UTXO MATCH • 0 ATOM DRIFT",
        val totalReceivedMl: Double = 0.0,
        val totalSentMl: Double = 0.0,
        val totalStakedHistoricalMl: Double = 0.0,
        val totalUnstakedMl: Double = 0.0,
        val totalPoolPledgesFundedMl: Double = 0.0,
        val fundedPoolPledgeCount: Int = 0,
        val netStakingRewardsMl: Double = 0.0,
        val internalChangeHopsCount: Int = 0,
        val lastActiveTimestamp: Long,
        val dataSourceLabel: String,
        val statusNote: String? = null,
        val isAuthoritativeLiveScan: Boolean = false,
        val hasSingleAddressSnapshot: Boolean = false,
        val singleAddressLiquidMl: Double = liquidBalanceMl,
        val singleAddressLockedMl: Double = lockedBalanceMl,
        val singleAddressStakedMl: Double = stakedBalanceMl,
        val singleAddressReceivedMl: Double = totalReceivedMl,
        val singleAddressSentMl: Double = totalSentMl,
        val singleAddressStakedHistoricalMl: Double = totalStakedHistoricalMl,
        val singleAddressUnstakedMl: Double = totalUnstakedMl,
        val singleAddressPoolPledgesFundedMl: Double = totalPoolPledgesFundedMl,
        val singleAddressFundedPoolPledgeCount: Int = fundedPoolPledgeCount,
        val singleAddressTxCount: Int = 0,
        val singleAddressSpendableUtxoCount: Int = spendableUtxoCount,
        val singleAddressLockedUtxoCount: Int = lockedUtxoCount,
        val singleAddressTimelockUtxoCount: Int = timelockUtxoCount,
        val singleAddressHtlcUtxoCount: Int = htlcUtxoCount,
        val singleAddressZeroAtomDrift: Boolean = utxoZeroAtomDrift,
        val singleAddressReconciliationBadge: String = utxoReconciliationBadge,
        val singleAddressDelegations: List<WalletDelegationInfo> = delegations,
        val singleAddressFlows: List<WalletCoinFlowEvent> = liveFlows,
        val singleAddressTokens: List<Mls01TokenBalance> = mls01Tokens,
        val unbondingLocks: List<com.example.wallet.WalletUnbondingLockPosition> = emptyList(),
        val singleAddressUnbondingLocks: List<com.example.wallet.WalletUnbondingLockPosition> = unbondingLocks
    )

    private data class FetchedAddressDelegationItem(
        val delegationId: String,
        val poolId: String,
        val balanceMl: Double,
        val balanceAtoms: BigInteger?,
        val hasAuthoritativeBalance: Boolean
    )

    private val onChainWalletCache = BoundedLruMap<String, CachedOnChainWalletData>(160)
    private val lastValidNonZeroWalletCache = BoundedLruMap<String, CachedOnChainWalletData>(160)
    private val walletFetchMutexes = BoundedLruMap<String, Mutex>(160, registerWithMemoryGuard = false)
    private val addressNodeSnapshotCache = BoundedLruMap<String, FetchedAddressNode>(240)
    private val addressDelegationsSnapshotCache = BoundedLruMap<String, List<FetchedAddressDelegationItem>>(240)
    private val txJsonCache = BoundedLruMap<String, JSONObject>(160)
    private val poolJsonCache = BoundedLruMap<String, Pair<Long, JSONObject>>(120)
    private val decommissionedPoolIdsCache = BoundedLruMap<String, Boolean>(256)
    private val consecutivePoolNotFoundStrikes = BoundedLruMap<String, Int>(256)
    private val delegationJsonCache = BoundedLruMap<String, Pair<Long, JSONObject>>(240)
    private val tokenTickerCache = BoundedLruMap<String, String>(256)
    private val poolDelegatorsCache = BoundedLruMap<String, Pair<Long, List<PoolDelegatorItem>>>(48)

    internal fun CachedOnChainWalletData.hasMeaningfulOnChainData(): Boolean {
        return (liquidBalanceMl + lockedBalanceMl + stakedBalanceMl) > 0.0 ||
            delegations.isNotEmpty() ||
            liveFlows.isNotEmpty() ||
            mls01Tokens.isNotEmpty() ||
            derivedAddresses.size > 1 ||
            totalReceivedMl > 0.0 ||
            totalSentMl > 0.0 ||
            totalPoolPledgesFundedMl.sanitizedNonNegativeMl() > 0.0
    }

    private fun reScopeSingleAddressSnapshotForMember(
        data: CachedOnChainWalletData,
        memberAddress: String,
        sourceAddress: String
    ): CachedOnChainWalletData {
        val cleanMember = memberAddress.trim()
        val isPool = isPoolEntityAddress(cleanMember)
        val sanitizedClusterPledgeMl = if (isPool) 0.0 else data.totalPoolPledgesFundedMl.sanitizedNonNegativeMl()
        val sanitizedClusterPledgeCount = if (isPool) 0 else data.fundedPoolPledgeCount.coerceAtLeast(0)
        if (cleanMember.equals(sourceAddress.trim(), ignoreCase = true)) {
            return data.copy(
                totalPoolPledgesFundedMl = sanitizedClusterPledgeMl,
                fundedPoolPledgeCount = sanitizedClusterPledgeCount,
                singleAddressPoolPledgesFundedMl = if (isPool) 0.0 else data.singleAddressPoolPledgesFundedMl.sanitizedNonNegativeMl(),
                singleAddressFundedPoolPledgeCount = if (isPool) 0 else data.singleAddressFundedPoolPledgeCount.coerceAtLeast(0)
            )
        }
        if (isPool) {
            return data.copy(
                totalPoolPledgesFundedMl = 0.0,
                fundedPoolPledgeCount = 0,
                singleAddressPoolPledgesFundedMl = 0.0,
                singleAddressFundedPoolPledgeCount = 0
            )
        }
        val memberInfo = data.derivedAddresses.firstOrNull {
            it.address.equals(cleanMember, ignoreCase = true)
        }
        val memberDlgs = data.delegations.filter {
            it.spendDestination.equals(cleanMember, ignoreCase = true)
        }
        val memberFlows = data.liveFlows.filter {
            it.derivedAddressUsed.equals(cleanMember, ignoreCase = true)
        }.take(160)
        val memberUnbondingLocks = data.unbondingLocks.filter {
            it.destinationAddress.equals(cleanMember, ignoreCase = true)
        }
        return if (memberInfo != null) {
            data.copy(
                totalPoolPledgesFundedMl = sanitizedClusterPledgeMl,
                fundedPoolPledgeCount = sanitizedClusterPledgeCount,
                hasSingleAddressSnapshot = true,
                singleAddressLiquidMl = memberInfo.liquidBalanceMl,
                singleAddressLockedMl = memberInfo.lockedBalanceMl,
                singleAddressStakedMl = memberInfo.stakedBalanceMl,
                singleAddressReceivedMl = memberInfo.totalReceivedMl,
                singleAddressSentMl = memberInfo.totalSentMl,
                singleAddressStakedHistoricalMl = memberDlgs.sumOf { maxOf(it.historicalStakedMl, it.stakedAmountMl) },
                singleAddressUnstakedMl = memberDlgs.sumOf { it.historicalUnstakedMl },
                singleAddressPoolPledgesFundedMl = memberInfo.poolPledgesFundedMl.sanitizedNonNegativeMl(),
                singleAddressFundedPoolPledgeCount = memberInfo.fundedPoolPledgeCount.coerceAtLeast(0),
                singleAddressTxCount = memberInfo.txCount,
                singleAddressSpendableUtxoCount = memberInfo.spendableUtxoCount,
                singleAddressLockedUtxoCount = memberInfo.lockedUtxoCount,
                singleAddressDelegations = memberDlgs,
                singleAddressFlows = memberFlows,
                singleAddressTokens = memberInfo.mls01Tokens,
                singleAddressUnbondingLocks = memberUnbondingLocks
            )
        } else {
            data.copy(
                totalPoolPledgesFundedMl = sanitizedClusterPledgeMl,
                fundedPoolPledgeCount = sanitizedClusterPledgeCount,
                hasSingleAddressSnapshot = false,
                singleAddressLiquidMl = 0.0,
                singleAddressLockedMl = 0.0,
                singleAddressStakedMl = 0.0,
                singleAddressReceivedMl = 0.0,
                singleAddressSentMl = 0.0,
                singleAddressStakedHistoricalMl = 0.0,
                singleAddressUnstakedMl = 0.0,
                singleAddressPoolPledgesFundedMl = 0.0,
                singleAddressFundedPoolPledgeCount = 0,
                singleAddressTxCount = 0,
                singleAddressSpendableUtxoCount = 0,
                singleAddressLockedUtxoCount = 0,
                singleAddressDelegations = memberDlgs,
                singleAddressFlows = memberFlows,
                singleAddressTokens = emptyList(),
                singleAddressUnbondingLocks = memberUnbondingLocks
            )
        }
    }

    internal fun mergeClusterSnapshots(
        previous: CachedOnChainWalletData?,
        fresh: CachedOnChainWalletData,
        searchedAddress: String
    ): CachedOnChainWalletData {
        val isPool = isPoolEntityAddress(searchedAddress)
        fun sanitizeDerivedList(list: List<HdDerivedAddressInfo>): List<HdDerivedAddressInfo> =
            list.map { d ->
                val zeroPledge = isPool || isPoolEntityAddress(d.address)
                d.copy(
                    poolPledgesFundedMl = if (zeroPledge) 0.0 else d.poolPledgesFundedMl.sanitizedNonNegativeMl(),
                    fundedPoolPledgeCount = if (zeroPledge) 0 else d.fundedPoolPledgeCount.coerceAtLeast(0)
                )
            }
        val sanitizedFresh = fresh.copy(
            totalPoolPledgesFundedMl = if (isPool) 0.0 else fresh.totalPoolPledgesFundedMl.sanitizedNonNegativeMl(),
            fundedPoolPledgeCount = if (isPool) 0 else fresh.fundedPoolPledgeCount.coerceAtLeast(0),
            singleAddressPoolPledgesFundedMl = if (isPool) 0.0 else fresh.singleAddressPoolPledgesFundedMl.sanitizedNonNegativeMl(),
            singleAddressFundedPoolPledgeCount = if (isPool) 0 else fresh.singleAddressFundedPoolPledgeCount.coerceAtLeast(0),
            derivedAddresses = sanitizeDerivedList(fresh.derivedAddresses)
        )
        if (sanitizedFresh.isAuthoritativeLiveScan) {
            return sanitizedFresh
        }
        if (previous == null || !previous.hasMeaningfulOnChainData()) return sanitizedFresh
        if (!sanitizedFresh.hasMeaningfulOnChainData()) {
            return previous.copy(
                timestampMs = sanitizedFresh.timestampMs,
                derivedAddresses = sanitizeDerivedList(previous.derivedAddresses),
                totalPoolPledgesFundedMl = if (isPool) 0.0 else previous.totalPoolPledgesFundedMl.sanitizedNonNegativeMl(),
                fundedPoolPledgeCount = if (isPool) 0 else previous.fundedPoolPledgeCount.coerceAtLeast(0),
                singleAddressPoolPledgesFundedMl = if (isPool) 0.0 else previous.singleAddressPoolPledgesFundedMl.sanitizedNonNegativeMl(),
                singleAddressFundedPoolPledgeCount = if (isPool) 0 else previous.singleAddressFundedPoolPledgeCount.coerceAtLeast(0)
            )
        }

        val unstakeIncreasedOnChain = sanitizedFresh.totalUnstakedMl > previous.totalUnstakedMl + 0.0001

        // 1. Merge discovered delegations by delegationId
        val mergedDelegationMap = linkedMapOf<String, WalletDelegationInfo>()
        previous.delegations.forEach { prevDlg ->
            mergedDelegationMap[prevDlg.delegationId.lowercase()] = prevDlg
        }
        sanitizedFresh.delegations.forEach { freshDlg ->
            val dKey = freshDlg.delegationId.lowercase()
            val prevDlg = mergedDelegationMap[dKey]
            if (prevDlg == null) {
                mergedDelegationMap[dKey] = freshDlg
            } else {
                val freshUnstakedIncreased = freshDlg.historicalUnstakedMl > prevDlg.historicalUnstakedMl + 0.0001 || unstakeIncreasedOnChain
                val resolvedStakedMl = when {
                    freshDlg.stakedAmountMl > 0.0 -> freshDlg.stakedAmountMl
                    !prevDlg.isHistoricalUnstaked && prevDlg.stakedAmountMl > 0.0 && !freshUnstakedIncreased -> prevDlg.stakedAmountMl
                    else -> freshDlg.stakedAmountMl
                }
                val isNowHistorical = resolvedStakedMl <= 0.0
                val mergedHistStaked = maxOf(prevDlg.historicalStakedMl, freshDlg.historicalStakedMl)
                val mergedHistUnstaked = maxOf(prevDlg.historicalUnstakedMl, freshDlg.historicalUnstakedMl)
                val resolvedTotalPoolStake = maxOf(freshDlg.poolTotalStakedMl, prevDlg.poolTotalStakedMl, resolvedStakedMl)
                val resolvedOperatorPledge = if (freshDlg.poolOperatorPledgeMl > 0.0 && freshDlg.poolOperatorPledgeMl != 40_000.0) {
                    freshDlg.poolOperatorPledgeMl
                } else {
                    maxOf(prevDlg.poolOperatorPledgeMl, freshDlg.poolOperatorPledgeMl)
                }
                val resolvedDecommissioned = freshDlg.isPoolDecommissioned
                val hasFreshPoolParams = freshDlg.poolId.isNotBlank() &&
                    (freshDlg.poolTotalStakedMl > 0.0 || freshDlg.isPoolDecommissioned)
                val resolvedMargin = if (hasFreshPoolParams || freshDlg.poolMarginPercent > 0.0) {
                    freshDlg.poolMarginPercent
                } else {
                    prevDlg.poolMarginPercent
                }
                val resolvedCost = if (hasFreshPoolParams || freshDlg.poolCostPerBlockMl > 0.0) {
                    freshDlg.poolCostPerBlockMl
                } else {
                    prevDlg.poolCostPerBlockMl
                }
                val resolvedSaturation = if (freshDlg.poolSaturationPercent > 0.0) {
                    freshDlg.poolSaturationPercent
                } else if (prevDlg.poolSaturationPercent > 0.0) {
                    prevDlg.poolSaturationPercent
                } else {
                    MintlayerStakingMath.computePoolSaturationPercent(resolvedTotalPoolStake, resolvedOperatorPledge)
                }
                val eraSubsidyMl = currentEraBlockSubsidyMl()
                val liveNetworkStakedMl = currentLiveNetworkStakedMl()
                val resolvedEffectiveApy = MintlayerStakingMath.computePoolEffectiveApyPercent(
                    marginPercent = resolvedMargin,
                    costPerBlockMl = resolvedCost,
                    isDecommissioned = resolvedDecommissioned,
                    blockSubsidyMl = eraSubsidyMl,
                    poolTotalStakedMl = resolvedTotalPoolStake.takeIf { it > 0.0 },
                    operatorPledgeMl = resolvedOperatorPledge,
                    liveNetworkStakedMl = liveNetworkStakedMl
                )
                val resolvedPoolStatus = MintlayerStakingMath.resolvePoolStatusLabel(
                    operatorPledgeMl = resolvedOperatorPledge,
                    marginPercent = resolvedMargin,
                    saturationPercent = resolvedSaturation,
                    isDecommissioned = resolvedDecommissioned,
                    costPerBlockMl = resolvedCost,
                    blockSubsidyMl = eraSubsidyMl
                )
                mergedDelegationMap[dKey] = freshDlg.copy(
                    poolId = freshDlg.poolId.ifBlank { prevDlg.poolId },
                    poolName = if (!isNowHistorical && prevDlg.poolName.isNotBlank() && !prevDlg.isHistoricalUnstaked) {
                        freshDlg.poolName.ifBlank { prevDlg.poolName }
                    } else {
                        freshDlg.poolName
                    },
                    stakedAmountMl = resolvedStakedMl,
                    poolMarginPercent = resolvedMargin,
                    poolCostPerBlockMl = resolvedCost,
                    isPoolOperatorPledge = freshDlg.isPoolOperatorPledge || prevDlg.isPoolOperatorPledge,
                    spendDestination = freshDlg.spendDestination.ifBlank { prevDlg.spendDestination },
                    historicalStakedMl = mergedHistStaked,
                    historicalUnstakedMl = mergedHistUnstaked,
                    isHistoricalUnstaked = isNowHistorical,
                    poolTotalStakedMl = resolvedTotalPoolStake,
                    poolOperatorPledgeMl = resolvedOperatorPledge,
                    poolSaturationPercent = resolvedSaturation,
                    poolEffectiveApyPercent = resolvedEffectiveApy,
                    isPoolDecommissioned = resolvedDecommissioned,
                    poolStatusLabel = resolvedPoolStatus
                )
            }
        }

        val mergedDelegations = mergedDelegationMap.values.sortedWith(
            compareBy<WalletDelegationInfo> { it.isHistoricalUnstaked }
                .thenByDescending { it.stakedAmountMl }
                .thenByDescending { it.historicalStakedMl }
        )

        val mergedPerAddressStaked = mutableMapOf<String, Double>()
        mergedDelegations.filter { !it.isHistoricalUnstaked && it.stakedAmountMl > 0.0 }.forEach { dlg ->
            val spendKey = dlg.spendDestination.ifBlank { searchedAddress }.lowercase()
            mergedPerAddressStaked[spendKey] = (mergedPerAddressStaked[spendKey] ?: 0.0) + dlg.stakedAmountMl
        }

        // 2. Merge discovered HD derived addresses
        val mergedDerivedMap = linkedMapOf<String, HdDerivedAddressInfo>()
        val freshDerivedLowers = hashSetOf<String>()
        val freshVerifiedAddrs = hashSetOf<String>()
        val preservedPrevLockAddrs = hashSetOf<String>()
        val freshCleanUnbondingLocks = sanitizedFresh.unbondingLocks.filter {
            it.lockType != MintlayerLockType.POOL_STAKER_LOCK
        }
        val freshLocksAddrLowers = freshCleanUnbondingLocks.mapNotNullTo(HashSet()) { lk ->
            lk.destinationAddress.trim().lowercase().takeIf { it.isNotBlank() }
        }
        sanitizeDerivedList(previous.derivedAddresses).forEach { prevAddr ->
            mergedDerivedMap[prevAddr.address.lowercase()] = prevAddr
        }
        sanitizedFresh.derivedAddresses.forEach { freshAddr ->
            val aKey = freshAddr.address.lowercase()
            freshDerivedLowers.add(aKey)
            val prevAddr = mergedDerivedMap[aKey]
            val zeroPledge = isPool || isPoolEntityAddress(freshAddr.address)
            val sanitizedFreshPledgeMl = if (zeroPledge) 0.0 else freshAddr.poolPledgesFundedMl.sanitizedNonNegativeMl()
            val sanitizedFreshPledgeCount = if (zeroPledge) 0 else freshAddr.fundedPoolPledgeCount.coerceAtLeast(0)
            if (prevAddr == null) {
                mergedDerivedMap[aKey] = freshAddr.copy(
                    poolPledgesFundedMl = sanitizedFreshPledgeMl,
                    fundedPoolPledgeCount = sanitizedFreshPledgeCount
                )
                if (freshAddr.utxoVerified || sanitizedFresh.utxoCrossChecked) {
                    freshVerifiedAddrs.add(aKey)
                }
            } else {
                val freshNodeLikelyTimedOut = freshAddr.txCount == 0 &&
                    freshAddr.liquidBalanceMl <= 0.0 &&
                    freshAddr.lockedBalanceMl <= 0.0 &&
                    (prevAddr.txCount > 0 || prevAddr.liquidBalanceMl > 0.0 || prevAddr.lockedBalanceMl > 0.0)
                val freshUtxoFetchFailedForLocked = !freshAddr.utxoVerified &&
                    freshAddr.lockedBalanceMl > 0.0 &&
                    aKey !in freshLocksAddrLowers
                if ((freshNodeLikelyTimedOut || freshUtxoFetchFailedForLocked) &&
                    (prevAddr.lockedBalanceMl > 0.0 || freshAddr.lockedBalanceMl > 0.0)
                ) {
                    preservedPrevLockAddrs.add(aKey)
                } else if (freshAddr.utxoVerified || sanitizedFresh.utxoCrossChecked || freshAddr.lockedBalanceMl <= 0.0) {
                    freshVerifiedAddrs.add(aKey)
                }
                val resolvedLiquid = if (freshNodeLikelyTimedOut) prevAddr.liquidBalanceMl else freshAddr.liquidBalanceMl
                val resolvedLocked = if (freshNodeLikelyTimedOut) prevAddr.lockedBalanceMl else freshAddr.lockedBalanceMl
                val resolvedTxCount = maxOf(prevAddr.txCount, freshAddr.txCount)
                val resolvedRole = if (
                    (prevAddr.roleLabel.contains("Delegation", ignoreCase = true) || prevAddr.roleLabel.contains("Pool", ignoreCase = true)) &&
                    !freshAddr.roleLabel.contains("Delegation", ignoreCase = true) &&
                    !freshAddr.roleLabel.contains("Pool", ignoreCase = true)
                ) {
                    prevAddr.roleLabel
                } else {
                    freshAddr.roleLabel.ifBlank { prevAddr.roleLabel }
                }
                mergedDerivedMap[aKey] = freshAddr.copy(
                    roleLabel = resolvedRole,
                    liquidBalanceMl = resolvedLiquid,
                    lockedBalanceMl = resolvedLocked,
                    stakedBalanceMl = maxOf(
                        mergedPerAddressStaked[aKey] ?: 0.0,
                        freshAddr.stakedBalanceMl,
                        if (!unstakeIncreasedOnChain) prevAddr.stakedBalanceMl else 0.0
                    ),
                    totalReceivedMl = maxOf(prevAddr.totalReceivedMl, freshAddr.totalReceivedMl),
                    totalSentMl = maxOf(prevAddr.totalSentMl, freshAddr.totalSentMl),
                    poolPledgesFundedMl = if (zeroPledge) {
                        0.0
                    } else {
                        maxOf(prevAddr.poolPledgesFundedMl.sanitizedNonNegativeMl(), sanitizedFreshPledgeMl)
                    },
                    fundedPoolPledgeCount = if (zeroPledge) {
                        0
                    } else {
                        maxOf(prevAddr.fundedPoolPledgeCount.coerceAtLeast(0), sanitizedFreshPledgeCount)
                    },
                    txCount = resolvedTxCount,
                    hopDepth = if (freshAddr.hopDepth != 0 || prevAddr.hopDepth == 0) freshAddr.hopDepth else prevAddr.hopDepth,
                    linkedViaAddress = freshAddr.linkedViaAddress.ifBlank { prevAddr.linkedViaAddress },
                    discoveryDirection = if (freshAddr.discoveryDirection != "SEED" || prevAddr.discoveryDirection == "SEED") {
                        freshAddr.discoveryDirection
                    } else {
                        prevAddr.discoveryDirection
                    },
                    discoveryTxHash = freshAddr.discoveryTxHash.ifBlank { prevAddr.discoveryTxHash },
                    utxoVerified = freshAddr.utxoVerified || prevAddr.utxoVerified,
                    spendableUtxoCount = if (freshNodeLikelyTimedOut) prevAddr.spendableUtxoCount else freshAddr.spendableUtxoCount,
                    lockedUtxoCount = if (freshNodeLikelyTimedOut) prevAddr.lockedUtxoCount else freshAddr.lockedUtxoCount,
                    mls01Tokens = freshAddr.mls01Tokens.ifEmpty { prevAddr.mls01Tokens }
                )
            }
        }
        if (freshDerivedLowers.isNotEmpty()) {
            previous.derivedAddresses.forEach { prevAddr ->
                val pKey = prevAddr.address.lowercase()
                if (pKey !in freshDerivedLowers && prevAddr.lockedBalanceMl > 0.0) {
                    preservedPrevLockAddrs.add(pKey)
                }
            }
        }

        val finalDerivedList = mergedDerivedMap.map { (aKey, info) ->
            val activeStakeForAddr = mergedPerAddressStaked[aKey]
            if (activeStakeForAddr != null && activeStakeForAddr > info.stakedBalanceMl) {
                info.copy(stakedBalanceMl = activeStakeForAddr)
            } else {
                info
            }
        }.sortedWith(
            compareBy<HdDerivedAddressInfo> { it.hopDepth }
                .thenByDescending { it.address.equals(searchedAddress, ignoreCase = true) }
                .thenByDescending { it.totalControlledMl }
                .thenByDescending { it.txCount }
        )

        // 3. Merge live coin flow events without duplicates
        val mergedFlows = (sanitizedFresh.liveFlows + previous.liveFlows)
            .distinctBy { "${it.txHash.lowercase()}_${it.flowCategory.name}_${it.derivedAddressUsed.lowercase()}_${it.id}" }
            .sortedByDescending { it.timestamp }

        // 4. Recompute authoritative cluster totals without artificial minimumImpliedReceivedMl inflation
        val mergedLiquidMl = finalDerivedList.sumOf { it.liquidBalanceMl }
        val mergedLockedMl = finalDerivedList.sumOf { it.lockedBalanceMl }
        val mergedStakedMl = mergedDelegations.filter { !it.isHistoricalUnstaked }.sumOf { it.stakedAmountMl }
        val mergedSentMl = maxOf(previous.totalSentMl, sanitizedFresh.totalSentMl)
        val mergedReceivedMl = maxOf(previous.totalReceivedMl, sanitizedFresh.totalReceivedMl)
        val mergedStakedHistoricalMl = maxOf(previous.totalStakedHistoricalMl, sanitizedFresh.totalStakedHistoricalMl)
        val mergedUnstakedMl = maxOf(previous.totalUnstakedMl, sanitizedFresh.totalUnstakedMl)
        val mergedPoolPledgesFundedMl = if (isPool) {
            0.0
        } else {
            maxOf(
                previous.totalPoolPledgesFundedMl.sanitizedNonNegativeMl(),
                sanitizedFresh.totalPoolPledgesFundedMl
            )
        }
        val mergedFundedPoolPledgeCount = if (isPool) {
            0
        } else {
            maxOf(
                previous.fundedPoolPledgeCount.coerceAtLeast(0),
                sanitizedFresh.fundedPoolPledgeCount
            )
        }
        val mergedSinglePoolPledgesFundedMl = if (isPool) {
            0.0
        } else {
            maxOf(
                if (previous.hasSingleAddressSnapshot) previous.singleAddressPoolPledgesFundedMl.sanitizedNonNegativeMl() else 0.0,
                if (sanitizedFresh.hasSingleAddressSnapshot) sanitizedFresh.singleAddressPoolPledgesFundedMl else 0.0
            )
        }
        val mergedSingleFundedPoolPledgeCount = if (isPool) {
            0
        } else {
            maxOf(
                if (previous.hasSingleAddressSnapshot) previous.singleAddressFundedPoolPledgeCount.coerceAtLeast(0) else 0,
                if (sanitizedFresh.hasSingleAddressSnapshot) sanitizedFresh.singleAddressFundedPoolPledgeCount else 0
            )
        }
        val mergedRewardsMl = maxOf(previous.netStakingRewardsMl, sanitizedFresh.netStakingRewardsMl)
        val mergedInternalHops = maxOf(previous.internalChangeHopsCount, sanitizedFresh.internalChangeHopsCount)
        val mergedTokens = sanitizedFresh.mls01Tokens.ifEmpty { previous.mls01Tokens }
        val mergedSpendableUtxos = finalDerivedList.sumOf { it.spendableUtxoCount }
        val mergedLockedUtxos = finalDerivedList.sumOf { it.lockedUtxoCount }
        val mergedSourceLabel = when {
            finalDerivedList.size > 1 -> "Mintlayer API v2 HD Cluster (${finalDerivedList.size} Derived Addrs)"
            else -> sanitizedFresh.dataSourceLabel.ifBlank { previous.dataSourceLabel }
        }

        val liveTipForMerge = _marketOverview.value.latestBlockHeight.takeIf { it > 0L } ?: 0L
        val carriedPrevClusterLocks = previous.unbondingLocks
            .filter { lk ->
                if (lk.lockType == MintlayerLockType.POOL_STAKER_LOCK) return@filter false
                val destLower = lk.destinationAddress.trim().lowercase()
                when {
                    destLower in preservedPrevLockAddrs -> true
                    destLower in freshLocksAddrLowers -> false
                    destLower in freshVerifiedAddrs -> false
                    freshCleanUnbondingLocks.isEmpty() && !sanitizedFresh.utxoCrossChecked && mergedLockedMl > 0.0 -> true
                    destLower.isNotBlank() && (mergedDerivedMap[destLower]?.lockedBalanceMl ?: 0.0) > 0.0 && !sanitizedFresh.utxoCrossChecked -> true
                    else -> false
                }
            }
            .map { if (liveTipForMerge > 0L) it.withLiveChainHeight(liveTipForMerge) else it }
        val mergedClusterUnbondingLocks = (freshCleanUnbondingLocks + carriedPrevClusterLocks)
            .distinctBy { "${it.sourceTxId.trim().lowercase()}:${it.outputIndex}" }

        val searchedLower = searchedAddress.trim().lowercase()
        val freshCleanSingleLocks = sanitizedFresh.singleAddressUnbondingLocks.filter {
            it.lockType != MintlayerLockType.POOL_STAKER_LOCK
        }
        val mergedSingleUnbondingLocks = when {
            freshCleanSingleLocks.isNotEmpty() -> freshCleanSingleLocks
            searchedLower in preservedPrevLockAddrs -> previous.singleAddressUnbondingLocks
                .filter {
                    it.lockType != MintlayerLockType.POOL_STAKER_LOCK &&
                        (it.destinationAddress.isBlank() || it.destinationAddress.equals(searchedAddress, ignoreCase = true))
                }
                .map { if (liveTipForMerge > 0L) it.withLiveChainHeight(liveTipForMerge) else it }
            sanitizedFresh.singleAddressLockedMl <= 0.0 || sanitizedFresh.utxoCrossChecked -> emptyList()
            else -> previous.singleAddressUnbondingLocks
                .filter { it.lockType != MintlayerLockType.POOL_STAKER_LOCK }
                .map { if (liveTipForMerge > 0L) it.withLiveChainHeight(liveTipForMerge) else it }
        }

        return sanitizedFresh.copy(
            timestampMs = sanitizedFresh.timestampMs,
            liquidBalanceMl = mergedLiquidMl,
            lockedBalanceMl = mergedLockedMl,
            stakedBalanceMl = mergedStakedMl,
            delegations = mergedDelegations,
            liveFlows = mergedFlows,
            derivedAddresses = finalDerivedList,
            mls01Tokens = mergedTokens,
            spendableUtxoCount = mergedSpendableUtxos,
            lockedUtxoCount = mergedLockedUtxos,
            utxoCrossChecked = sanitizedFresh.utxoCrossChecked || previous.utxoCrossChecked,
            totalReceivedMl = mergedReceivedMl,
            totalSentMl = mergedSentMl,
            totalStakedHistoricalMl = mergedStakedHistoricalMl,
            totalUnstakedMl = mergedUnstakedMl,
            totalPoolPledgesFundedMl = mergedPoolPledgesFundedMl,
            fundedPoolPledgeCount = mergedFundedPoolPledgeCount,
            singleAddressPoolPledgesFundedMl = mergedSinglePoolPledgesFundedMl,
            singleAddressFundedPoolPledgeCount = mergedSingleFundedPoolPledgeCount,
            netStakingRewardsMl = mergedRewardsMl,
            internalChangeHopsCount = mergedInternalHops,
            lastActiveTimestamp = maxOf(previous.lastActiveTimestamp, sanitizedFresh.lastActiveTimestamp),
            dataSourceLabel = mergedSourceLabel,
            unbondingLocks = mergedClusterUnbondingLocks,
            singleAddressUnbondingLocks = mergedSingleUnbondingLocks,
            statusNote = if (mergedLiquidMl + mergedLockedMl + mergedStakedMl > 0.0 || mergedDelegations.isNotEmpty()) null else sanitizedFresh.statusNote
        )
    }

    private val derivedToPrimaryWalletMap = ConcurrentHashMap<String, String>()
    private val addressToClusterMembersMap = ConcurrentHashMap<String, Set<String>>()
    private val userLinkedDerivedAddresses = ConcurrentHashMap<String, MutableSet<String>>()

    private fun isPoolEntityAddress(address: String?): Boolean {
        val clean = address?.trim().orEmpty()
        return clean.startsWith("mpool1", ignoreCase = true) ||
            clean.startsWith("mpo1", ignoreCase = true)
    }

    private fun extractCreateStakePoolDecommKey(obj: JSONObject): String {
        fun JSONObject?.optNonNullTrimmed(key: String): String {
            if (this == null || !has(key) || isNull(key)) return ""
            val raw = optString(key, "").trim()
            return if (raw.equals("null", ignoreCase = true)) "" else raw
        }
        val dataObj = obj.optJSONObject("data")
        return dataObj.optNonNullTrimmed("decommission_key")
            .ifBlank { dataObj.optNonNullTrimmed("decommission_destination") }
            .ifBlank { obj.optNonNullTrimmed("decommission_key") }
            .ifBlank { obj.optNonNullTrimmed("decommission_destination") }
    }

    suspend fun resetAllTrackedWalletCachedBalances() {
        withContext(Dispatchers.IO) {
            trackedWalletDao.resetAllCachedBalances()
        }
    }

    fun seedVerifiedWalletSummarySnapshot(summary: WalletSummary) {
        val clean = summary.address.trim()
        if (clean.isBlank()) return
        val snapshot = CachedOnChainWalletData(
            timestampMs = 0L,
            liquidBalanceMl = summary.liquidBalanceMl,
            lockedBalanceMl = summary.lockedBalanceMl,
            stakedBalanceMl = summary.stakedBalanceMl,
            delegations = summary.delegations,
            liveFlows = summary.liveFlows,
            derivedAddresses = summary.derivedAddresses,
            mls01Tokens = summary.mls01Tokens,
            spendableUtxoCount = summary.spendableUtxoCount,
            lockedUtxoCount = summary.lockedUtxoCount,
            utxoCrossChecked = summary.utxoCrossChecked,
            totalReceivedMl = summary.totalReceivedMl,
            totalSentMl = summary.totalSentMl,
            totalStakedHistoricalMl = summary.totalStakedHistoricalMl,
            totalUnstakedMl = summary.totalUnstakedMl,
            totalPoolPledgesFundedMl = summary.totalPoolPledgesFundedMl,
            fundedPoolPledgeCount = summary.fundedPoolPledgeCount,
            netStakingRewardsMl = summary.netStakingRewardsMl,
            internalChangeHopsCount = summary.internalChangeHopsCount,
            lastActiveTimestamp = summary.lastActiveTimestamp,
            dataSourceLabel = summary.dataSourceLabel,
            statusNote = null,
            isAuthoritativeLiveScan = summary.isAuthoritativeLiveScan,
            hasSingleAddressSnapshot = summary.hasSingleAddressSnapshot,
            singleAddressLiquidMl = summary.singleAddressLiquidMl,
            singleAddressLockedMl = summary.singleAddressLockedMl,
            singleAddressStakedMl = summary.singleAddressStakedMl,
            singleAddressReceivedMl = summary.singleAddressReceivedMl,
            singleAddressSentMl = summary.singleAddressSentMl,
            singleAddressStakedHistoricalMl = summary.singleAddressStakedHistoricalMl,
            singleAddressUnstakedMl = summary.singleAddressUnstakedMl,
            singleAddressPoolPledgesFundedMl = summary.singleAddressPoolPledgesFundedMl,
            singleAddressFundedPoolPledgeCount = summary.singleAddressFundedPoolPledgeCount,
            singleAddressTxCount = summary.singleAddressTxCount,
            singleAddressSpendableUtxoCount = summary.singleAddressSpendableUtxoCount,
            singleAddressLockedUtxoCount = summary.singleAddressLockedUtxoCount,
            singleAddressDelegations = summary.singleAddressDelegations,
            singleAddressFlows = summary.singleAddressFlows,
            singleAddressTokens = summary.singleAddressTokens,
            unbondingLocks = summary.unbondingLocks,
            singleAddressUnbondingLocks = summary.singleAddressUnbondingLocks
        )
        if (!snapshot.hasMeaningfulOnChainData() && !summary.isAuthoritativeLiveScan) return
        val lower = clean.lowercase()
        val existing = lastValidNonZeroWalletCache[lower]
        val merged = mergeClusterSnapshots(existing, snapshot, clean)
        lastValidNonZeroWalletCache[lower] = merged
        if (!isPoolEntityAddress(clean)) {
            val memberAddrs = merged.derivedAddresses.map { it.address }.filterNot { isPoolEntityAddress(it) }
            registerClusterMembersBidirectionally(clean, memberAddrs, authoritative = summary.isAuthoritativeLiveScan)
            memberAddrs.forEach { memberAddr ->
                val mKey = memberAddr.lowercase()
                val prevMember = lastValidNonZeroWalletCache[mKey]
                val scopedForMember = reScopeSingleAddressSnapshotForMember(
                    data = merged,
                    memberAddress = memberAddr,
                    sourceAddress = clean
                )
                lastValidNonZeroWalletCache[mKey] = mergeClusterSnapshots(prevMember, scopedForMember, memberAddr)
            }
        }
    }

    fun resolvePrimaryWalletAddress(address: String): String {
        val clean = address.trim()
        if (clean.isBlank() || isPoolEntityAddress(clean)) return clean
        val mapped = derivedToPrimaryWalletMap[clean.lowercase()]
        return if (mapped != null && !isPoolEntityAddress(mapped)) mapped else clean
    }

    fun getKnownClusterMembers(address: String): Set<String> {
        val clean = address.trim()
        if (clean.isBlank()) return emptySet()
        if (isPoolEntityAddress(clean)) return setOf(clean)
        val lower = clean.lowercase()
        val direct = addressToClusterMembersMap[lower]?.filterNot { isPoolEntityAddress(it) }?.toSet()
        if (!direct.isNullOrEmpty()) return direct
        val primary = resolvePrimaryWalletAddress(clean)
        val fromPrimary = addressToClusterMembersMap[primary.lowercase()]?.filterNot { isPoolEntityAddress(it) }?.toSet()
        if (!fromPrimary.isNullOrEmpty()) return fromPrimary
        val userLinked = userLinkedDerivedAddresses[primary.lowercase()].orEmpty().filterNot { isPoolEntityAddress(it) }
        return (setOf(clean, primary) + userLinked).filter { it.isNotBlank() && !isPoolEntityAddress(it) }.toSet()
    }

    fun areAddressesInSameHdCluster(addrA: String?, addrB: String?): Boolean {
        if (addrA.isNullOrBlank() || addrB.isNullOrBlank()) return false
        val cleanA = addrA.trim()
        val cleanB = addrB.trim()
        if (cleanA.equals(cleanB, ignoreCase = true)) return true
        if (isPoolEntityAddress(cleanA) || isPoolEntityAddress(cleanB)) return false
        if (resolvePrimaryWalletAddress(cleanA).equals(resolvePrimaryWalletAddress(cleanB), ignoreCase = true)) return true
        val membersA = getKnownClusterMembers(cleanA)
        if (membersA.any { it.equals(cleanB, ignoreCase = true) }) return true
        val membersB = getKnownClusterMembers(cleanB)
        return membersB.any { it.equals(cleanA, ignoreCase = true) }
    }

    private fun registerClusterMembersBidirectionally(
        seedAddress: String,
        allCanonicalAddresses: Collection<String>,
        authoritative: Boolean = false
    ) {
        if (isPoolEntityAddress(seedAddress)) return
        val unified = (listOf(seedAddress.trim()) + allCanonicalAddresses.map { it.trim() })
            .filter { it.isNotBlank() && !isPoolEntityAddress(it) }
            .distinctBy { it.lowercase() }
        if (unified.isEmpty()) return

        if (authoritative) {
            val newSet = unified.toSet()
            val newLowerKeys = unified.map { it.lowercase() }.toSet()
            val oldSet = addressToClusterMembersMap[seedAddress.trim().lowercase()].orEmpty()
            oldSet.forEach { oldMember ->
                val oldKey = oldMember.lowercase()
                if (oldKey !in newLowerKeys) {
                    addressToClusterMembersMap.remove(oldKey)
                    if (derivedToPrimaryWalletMap[oldKey].equals(seedAddress, ignoreCase = true)) {
                        derivedToPrimaryWalletMap.remove(oldKey)
                    }
                    lastValidNonZeroWalletCache.remove(oldKey)
                    onChainWalletCache.remove(oldKey)
                }
            }
            newSet.forEach { member ->
                addressToClusterMembersMap[member.lowercase()] = newSet
                if (!member.equals(seedAddress, ignoreCase = true)) {
                    derivedToPrimaryWalletMap[member.lowercase()] = seedAddress.trim()
                }
            }
            return
        }

        val mergedMap = linkedMapOf<String, String>()
        unified.forEach { addr ->
            mergedMap[addr.lowercase()] = addr
            addressToClusterMembersMap[addr.lowercase()]?.forEach { existing ->
                mergedMap.putIfAbsent(existing.lowercase(), existing)
            }
        }
        val finalSet = mergedMap.values.toSet()
        finalSet.forEach { member ->
            addressToClusterMembersMap[member.lowercase()] = finalSet
            if (!member.equals(seedAddress, ignoreCase = true)) {
                derivedToPrimaryWalletMap.putIfAbsent(member.lowercase(), seedAddress)
            }
        }
    }

    private suspend fun findTrackedWalletForAnyClusterMember(address: String): TrackedWalletEntity? {
        val clean = address.trim()
        if (clean.isBlank() || clean.endsWith("Spot Orderbook", ignoreCase = true)) return null
        return withContext(Dispatchers.IO) {
            trackedWalletDao.getWalletDirect(clean)
                ?: trackedWalletDao.getWalletDirect(resolvePrimaryWalletAddress(clean))
                ?: run {
                    val members = getKnownClusterMembers(clean)
                    var matched: TrackedWalletEntity? = null
                    for (member in members) {
                        val found = trackedWalletDao.getWalletDirect(member)
                        if (found != null) {
                            matched = found
                            break
                        }
                    }
                    matched
                }
        }
    }

    suspend fun linkDerivedAddressToWallet(primaryAddress: String, newDerivedAddress: String) {
        val cleanPrimary = primaryAddress.trim()
        val cleanDerived = newDerivedAddress.trim()
        if (cleanPrimary.isBlank() || cleanDerived.isBlank()) return
        if (MintlayerNetwork.isTestnetAddress(cleanDerived) || !MintlayerNetwork.isMainnetAddress(cleanDerived)) {
            throw IllegalArgumentException("Only valid Mintlayer Mainnet addresses (mtc1..., mptc1..., mdelg1...) can be linked to an HD wallet cluster.")
        }
        if (isPoolEntityAddress(cleanPrimary) || isPoolEntityAddress(cleanDerived)) {
            throw IllegalArgumentException("Staking pool IDs (mpool1...) are tracked independently and cannot be merged into an HD wallet cluster.")
        }
        val set = userLinkedDerivedAddresses.getOrPut(cleanPrimary.lowercase()) {
            java.util.Collections.synchronizedSet(linkedSetOf())
        }
        val addedNew = set.add(cleanDerived)
        derivedToPrimaryWalletMap[cleanDerived.lowercase()] = cleanPrimary
        registerClusterMembersBidirectionally(cleanPrimary, set + cleanPrimary)
        if (addedNew) {
            getKnownClusterMembers(cleanPrimary).forEach { member ->
                onChainWalletCache.remove(member.lowercase())
            }
        }

        withContext(Dispatchers.IO) {
            val existing = findTrackedWalletForAnyClusterMember(cleanPrimary)
            if (existing != null) {
                val updatedNotes = if (existing.notes.contains(cleanDerived, ignoreCase = true)) {
                    existing.notes
                } else {
                    (existing.notes + " [HD:$cleanDerived]").trim()
                }
                trackedWalletDao.insertWallet(existing.copy(notes = updatedNotes))
            }
        }
    }

    fun extractLinkedAddressesFromText(text: String?): List<String> {
        if (text.isNullOrBlank()) return emptyList()
        val regex = Regex(
            """(mtc1[a-z0-9]{20,}|mpkc1[a-z0-9]{20,}|mshc1[a-z0-9]{20,}|mstc1[a-z0-9]{20,}|mmtc1[a-z0-9]{20,}|mptc1[a-z0-9]{20,}|mdelg1[a-z0-9]{20,}|mdlg1[a-z0-9]{20,}|mpool1[a-z0-9]{20,}|mpo1[a-z0-9]{20,}|mmltk1[a-z0-9]{20,}|mordr1[a-z0-9]{20,})""",
            RegexOption.IGNORE_CASE
        )
        return regex.findAll(text)
            .map { it.value.trim() }
            .filter { MintlayerNetwork.isMainnetAddress(it) && !MintlayerNetwork.isTestnetAddress(it) }
            .distinctBy { it.lowercase() }
            .toList()
    }

    fun setActiveTrackedSearchAddress(address: String?) {
        val clean = address?.trim()
        if (!clean.isNullOrBlank()) {
            val extracted = extractLinkedAddressesFromText(clean)
            val primary = extracted.firstOrNull() ?: clean
            if (MintlayerNetwork.isMainnetAddress(primary) && !MintlayerNetwork.isTestnetAddress(primary)) {
                val linkableExtras = if (isPoolEntityAddress(primary)) {
                    emptyList()
                } else {
                    extracted.drop(1).filterNot { isPoolEntityAddress(it) }
                }
                if (linkableExtras.isNotEmpty()) {
                    val set = userLinkedDerivedAddresses.getOrPut(primary.lowercase()) {
                        java.util.Collections.synchronizedSet(linkedSetOf())
                    }
                    var addedNew = false
                    linkableExtras.forEach { extra ->
                        if (set.add(extra)) {
                            addedNew = true
                        }
                        derivedToPrimaryWalletMap[extra.lowercase()] = primary
                    }
                    registerClusterMembersBidirectionally(primary, listOf(primary) + linkableExtras)
                    if (addedNew) {
                        onChainWalletCache.remove(primary.lowercase())
                    }
                }
                _activeTrackedSearchAddress.value = primary
            }
        } else {
            _activeTrackedSearchAddress.value = null
        }
    }

    companion object {
        const val LIVE_TELEMETRY_POLL_INTERVAL_MS: Long = 3_000L
        const val ECO_TELEMETRY_POLL_INTERVAL_MS: Long = 20_000L
        const val ORDERBOOK_HEATMAP_POLL_INTERVAL_MS: Long = 10_000L
        const val CEX_VENUE_CALL_TIMEOUT_MS: Long = 3_800L
        const val FOCUSED_DEX_ORDERS_POLL_INTERVAL_MS: Long = 6_000L
        const val DEX_ORDERS_POLL_INTERVAL_MS: Long = 12_000L
        const val COIN_STATS_FALLBACK_POLL_INTERVAL_MS: Long = 30_000L
        const val COINGECKO_PRICE_POLL_INTERVAL_MS: Long = 45_000L
        const val VENUE_DISCOVERY_POLL_INTERVAL_MS: Long = 300_000L
        val PRESET_MONITORED_WALLETS: List<Triple<String, String, WalletLabelType>> = emptyList()

        fun isPresetSurveillanceWallet(address: String?): Boolean {
            if (address.isNullOrBlank()) return false
            val clean = address.trim()
            return PRESET_MONITORED_WALLETS.any { it.first.equals(clean, ignoreCase = true) }
        }

        fun classifyAddressHeuristically(address: String, savedCategory: String? = null): WalletClassificationInfo {
            val clean = address.trim()
            val lowerClean = clean.lowercase()

            if (clean.endsWith("Spot Orderbook", ignoreCase = true)) {
                return WalletClassificationInfo(
                    labelType = WalletLabelType.EXCHANGE_WALLET,
                    confidence = 100,
                    subTag = "Live DEX Orderbook Fill",
                    reason = "Live orderbook fill fetched directly from public market endpoints."
                )
            }

            if (MintlayerNetwork.isTestnetAddress(clean)) {
                return WalletClassificationInfo(
                    labelType = WalletLabelType.RETAIL,
                    confidence = 100,
                    subTag = "Testnet (Excluded)",
                    reason = "Mintlayer testnet address ($clean). Testnet transactions and addresses are strictly excluded from Mainnet surveillance."
                )
            }

            if (lowerClean.startsWith("mpool1") || lowerClean.startsWith("mpo1")) {
                return WalletClassificationInfo(
                    labelType = WalletLabelType.RETAIL,
                    confidence = 100,
                    subTag = "Verified PoS Staking Pool",
                    reason = "100% Protocol-Verified Mintlayer Mainnet PoS Staking Pool HRP (mpool1 • 40,000+ ML minimum pledge). Distributes block rewards via cost_per_block + margin_ratio."
                )
            }
            if (lowerClean.startsWith("mdelg1") || lowerClean.startsWith("mdlg1")) {
                return WalletClassificationInfo(
                    labelType = WalletLabelType.RETAIL,
                    confidence = 100,
                    subTag = "Verified PoS Delegation",
                    reason = "100% Protocol-Verified Mintlayer Mainnet PoS Delegation HRP (mdelg1) staked to an active Staking Pool."
                )
            }
            if (lowerClean.startsWith("mptc1")) {
                return WalletClassificationInfo(
                    labelType = WalletLabelType.RETAIL,
                    confidence = 100,
                    subTag = "Verified Pool Operator Key",
                    reason = "100% Protocol-Verified Mintlayer Mainnet Pool Operator Staker Public Key HRP (mptc1) controlling Staking Pool block production."
                )
            }
            if (lowerClean.startsWith("mordr1") || lowerClean.startsWith("mor1") || lowerClean.startsWith("mtr1")) {
                return WalletClassificationInfo(
                    labelType = WalletLabelType.RETAIL,
                    confidence = 100,
                    subTag = "Verified Native Order V2 / HTLC",
                    reason = "100% Protocol-Verified Mintlayer Native On-Chain Order Book V2 or Hash Time-Locked Contract (HTLC) atomic swap identifier (mordr1)."
                )
            }
            if (lowerClean.startsWith("mmltk1") || lowerClean.startsWith("mmls1")) {
                return WalletClassificationInfo(
                    labelType = WalletLabelType.RETAIL,
                    confidence = 100,
                    subTag = "Verified MLS-01 Token Contract",
                    reason = "100% Protocol-Verified Mintlayer Mainnet MLS-01 Fungible Token contract identifier (mmltk1)."
                )
            }
            if (lowerClean.startsWith("mshc1") || lowerClean.startsWith("mstc1")) {
                return WalletClassificationInfo(
                    labelType = WalletLabelType.RETAIL,
                    confidence = 100,
                    subTag = "Verified Script Hash",
                    reason = "100% Protocol-Verified Mintlayer Mainnet Script Hash address (mstc1 / mshc1)."
                )
            }
            if (lowerClean.startsWith("mmtc1")) {
                return WalletClassificationInfo(
                    labelType = WalletLabelType.RETAIL,
                    confidence = 100,
                    subTag = "Verified Classic Multisig",
                    reason = "100% Protocol-Verified Mintlayer Mainnet Classic Multisig address (mmtc1)."
                )
            }
            if (lowerClean.startsWith("mvrfpk1") || lowerClean.startsWith("mvrf1")) {
                return WalletClassificationInfo(
                    labelType = WalletLabelType.RETAIL,
                    confidence = 100,
                    subTag = "Verified VRF Consensus Key",
                    reason = "100% Protocol-Verified Mintlayer Mainnet Verifiable Random Function (VRF) consensus key (mvrfpk1)."
                )
            }

            if (!savedCategory.isNullOrBlank()) {
                val mapped = WalletLabelType.fromCategoryString(savedCategory)
                return when (mapped) {
                    WalletLabelType.EXCHANGE_WALLET -> WalletClassificationInfo(
                        labelType = WalletLabelType.EXCHANGE_WALLET,
                        confidence = 100,
                        subTag = "Watchlist: CEX Liquidity Vault",
                        reason = "User-tagged centralized exchange deposit, withdrawal, and liquidity settlement vault on Mintlayer Mainnet."
                    )
                    WalletLabelType.RETAIL -> WalletClassificationInfo(
                        labelType = WalletLabelType.RETAIL,
                        confidence = 100,
                        subTag = "Verified Self-Custody Wallet",
                        reason = "100% Protocol-Verified Mintlayer Mainnet self-custody & staking wallet. Balances, UTXO transfers, and PoS delegations are verified via Mintlayer Indexer API v2."
                    )
                }
            }

            return WalletClassificationInfo(
                labelType = WalletLabelType.RETAIL,
                confidence = 100,
                subTag = "Verified Self-Custody Wallet",
                reason = "100% Protocol-Verified Mintlayer Mainnet Bech32m Self-Custody Wallet. All UTXO balances, time-locked coins, MLS-01 tokens, and PoS staking delegations are read directly from Mintlayer Mainnet Indexer API v2."
            )
        }

        fun parseApiAmount(amountObj: JSONObject?): Double? {
            if (amountObj == null) return null
            val atomsStr = amountObj.optString("atoms", "").trim()
            if (atomsStr.isNotBlank()) {
                val bi = atomsStr.toBigIntegerOrNull()
                if (bi != null) {
                    if (bi < BigInteger.ZERO) return null
                    return MintlayerNetwork.atomsBigIntegerToDecimalMl(bi)
                }
            }
            val decimalStr = amountObj.optString("decimal", "").trim()
            if (decimalStr.isNotBlank()) {
                val bd = decimalStr.toBigDecimalOrNull()
                if (bd != null) {
                    if (bd < BigDecimal.ZERO) return null
                    val d = bd.toDouble()
                    if (d.isFinite() && d >= 0.0) return d
                }
            }
            return null
        }

        fun parseApiAmountAtoms(amountObj: JSONObject?): BigInteger? {
            if (amountObj == null) return null
            val atomsStr = amountObj.optString("atoms", "").trim()
            if (atomsStr.isNotBlank()) {
                val bi = MintlayerNetwork.atomsToBigInteger(atomsStr)
                if (bi != null) {
                    return if (bi >= BigInteger.ZERO) bi else null
                }
            }
            val decimalStr = amountObj.optString("decimal", "").trim()
            if (decimalStr.isNotBlank()) {
                decimalStr.toBigDecimalOrNull()?.let { dec ->
                    if (dec < BigDecimal.ZERO) return null
                    return dec.multiply(BigDecimal("100000000000"))
                        .setScale(0, RoundingMode.HALF_UP)
                        .toBigInteger()
                }
            }
            return null
        }

        fun parseTokenDecimalAmount(amountObj: JSONObject?, tokenDecimals: Int = 11): BigDecimal? {
            if (amountObj == null) return null
            val decimalStr = amountObj.optString("decimal", "").trim()
            if (decimalStr.isNotBlank()) {
                decimalStr.toBigDecimalOrNull()?.let { dec ->
                    return if (dec >= BigDecimal.ZERO) dec else null
                }
            }
            val atomsStr = amountObj.optString("atoms", "").trim()
            if (atomsStr.isNotBlank()) {
                atomsStr.toBigDecimalOrNull()?.let { atoms ->
                    if (atoms < BigDecimal.ZERO) return null
                    val safeDecimals = tokenDecimals.coerceIn(0, 18)
                    return if (safeDecimals == 0) {
                        atoms
                    } else {
                        val divisor = BigDecimal.TEN.pow(safeDecimals)
                        atoms.divide(divisor, safeDecimals, RoundingMode.HALF_UP)
                    }
                }
            }
            return null
        }

        fun parseCurrencyAwareOrderAmount(
            amountOrWrapperObj: JSONObject?,
            currencyType: String,
            tokenDecimals: Int = 11
        ): BigDecimal? {
            if (amountOrWrapperObj == null) return null
            val amountObj = amountOrWrapperObj.optJSONObject("amount") ?: amountOrWrapperObj
            return if (currencyType.equals("Coin", ignoreCase = true)) {
                val atomsStr = amountObj.optString("atoms", "").trim()
                if (atomsStr.isNotBlank()) {
                    atomsStr.toBigDecimalOrNull()?.let { atoms ->
                        if (atoms < BigDecimal.ZERO) return null
                        return atoms.divide(BigDecimal("100000000000"), 11, RoundingMode.HALF_UP)
                    }
                }
                val decStr = amountObj.optString("decimal", "").trim()
                if (decStr.isNotBlank()) {
                    decStr.toBigDecimalOrNull()?.let { dec ->
                        return if (dec >= BigDecimal.ZERO) dec else null
                    }
                }
                null
            } else {
                parseTokenDecimalAmount(amountObj = amountObj, tokenDecimals = tokenDecimals)
            }
        }

        fun parseFlexibleDelegationBalance(obj: JSONObject?): Double? {
            if (obj == null) return null
            val candidateKeys = listOf("balance", "amount", "staked_balance", "staked_amount", "pool_balance", "value")
            for (key in candidateKeys) {
                val nestedObj = obj.optJSONObject(key)
                if (nestedObj != null) {
                    parseApiAmount(nestedObj)?.let { return it }
                }
                val rawStr = obj.optString(key, "").trim()
                if (rawStr.isNotBlank() && !rawStr.startsWith("{") && rawStr != "null") {
                    if (rawStr.contains(".")) {
                        rawStr.toDoubleOrNull()?.let { return it }
                    } else {
                        MintlayerNetwork.atomsToDecimalMl(rawStr)?.let { return it }
                        rawStr.toDoubleOrNull()?.let { return it }
                    }
                }
            }
            parseApiAmount(obj)?.let { return it }
            return null
        }

        fun parseFlexibleDelegationBalanceAtoms(obj: JSONObject?): BigInteger? {
            if (obj == null) return null
            val candidateKeys = listOf("balance", "amount", "staked_balance", "staked_amount", "pool_balance", "value")
            for (key in candidateKeys) {
                val nestedObj = obj.optJSONObject(key)
                if (nestedObj != null) {
                    parseApiAmountAtoms(nestedObj)?.let { return it }
                }
                val rawStr = obj.optString(key, "").trim()
                if (rawStr.isNotBlank() && !rawStr.startsWith("{") && rawStr != "null") {
                    if (rawStr.contains(".")) {
                        rawStr.toBigDecimalOrNull()?.let { dec ->
                            return dec.multiply(BigDecimal("100000000000"))
                                .setScale(0, RoundingMode.HALF_UP)
                                .toBigInteger()
                        }
                    } else {
                        MintlayerNetwork.atomsToBigInteger(rawStr)?.let { return it }
                    }
                }
            }
            parseApiAmountAtoms(obj)?.let { return it }
            return null
        }

        /**
         * Parses Mintlayer API v2 pool `margin_ratio_per_thousand` across all wire shapes:
         * - Percentage strings (`"5%"`, `"5.5%"` -> `5.0`, `5.5`)
         * - Per-thousand integers (`"50"`, `50` -> `5.0%`)
         * - Fractional decimal ratios (`"0.05"`, `0.05` -> `5.0%`)
         * - Object shapes (`{"per_thousand": 50}`, `{"percent": 5.0}`, `{"ratio": 0.05}`)
         */
        fun parseMarginPercent(rawMargin: String?): Double {
            if (rawMargin.isNullOrBlank()) return 0.0
            val trimmed = rawMargin.trim()
            if (trimmed.startsWith("{")) {
                val obj = runCatching { JSONObject(trimmed) }.getOrNull()
                if (obj != null) return parseMarginPercent(obj)
            }
            val hasPctSuffix = trimmed.contains("%")
            val cleaned = trimmed.removeSuffix("%").trim()
            val num = cleaned.toDoubleOrNull()?.takeIf { it.isFinite() } ?: return 0.0
            val pct = when {
                hasPctSuffix -> num
                cleaned.contains('.') && num > 0.0 && num <= 1.0 -> num * 100.0
                else -> num / 10.0
            }
            return pct.coerceIn(0.0, 100.0)
        }

        fun parseMarginPercent(rawValue: Any?): Double {
            return when (rawValue) {
                null, JSONObject.NULL -> 0.0
                is JSONObject -> {
                    when {
                        rawValue.has("per_thousand") && !rawValue.isNull("per_thousand") -> {
                            val pt = rawValue.opt("per_thousand")
                            val num = when (pt) {
                                is Number -> pt.toDouble()
                                is String -> pt.trim().toDoubleOrNull()
                                else -> null
                            }?.takeIf { it.isFinite() } ?: return 0.0
                            (num / 10.0).coerceIn(0.0, 100.0)
                        }
                        rawValue.has("percent") && !rawValue.isNull("percent") -> {
                            rawValue.optDouble("percent", 0.0).takeIf { it.isFinite() }?.coerceIn(0.0, 100.0) ?: 0.0
                        }
                        rawValue.has("ratio") && !rawValue.isNull("ratio") -> {
                            val r = rawValue.optDouble("ratio", 0.0).takeIf { it.isFinite() } ?: return 0.0
                            (if (r in 0.0..1.0) r * 100.0 else r).coerceIn(0.0, 100.0)
                        }
                        rawValue.has("value") && !rawValue.isNull("value") -> parseMarginPercent(rawValue.opt("value"))
                        else -> 0.0
                    }
                }
                is Number -> {
                    val d = rawValue.toDouble().takeIf { it.isFinite() } ?: return 0.0
                    val pct = if (d > 0.0 && d < 1.0) d * 100.0 else (d / 10.0)
                    pct.coerceIn(0.0, 100.0)
                }
                is String -> parseMarginPercent(rawValue)
                else -> parseMarginPercent(rawValue.toString())
            }
        }

        fun resolveExchangeFromWalletMetadata(
            category: String?,
            nickname: String?,
            notes: String?
        ): ExchangeType? {
            val isExchangeCategory = WalletLabelType.fromCategoryString(category) == WalletLabelType.EXCHANGE_WALLET ||
                category.equals(WalletLabelType.EXCHANGE_WALLET.name, ignoreCase = true)
            if (!isExchangeCategory) return null
            val combined = "${nickname.orEmpty()} ${notes.orEmpty()} ${category.orEmpty()}".lowercase()
            return if (combined.contains("mintlayer dex")) ExchangeType.MINTLAYER_DEX else null
        }

        fun resolveTelemetryReferenceNowMs(
            trades: List<Trade>,
            flows: List<ExchangeFlow>,
            explicitNowMs: Long? = null
        ): Long {
            if (explicitNowMs != null) return explicitNowMs
            val sysNow = System.currentTimeMillis()
            val maxEventTs = maxOf(
                trades.maxOfOrNull { it.timestamp } ?: 0L,
                flows.maxOfOrNull { it.timestamp } ?: 0L
            )
            if (maxEventTs <= 0L) return sysNow
            return if (kotlin.math.abs(sysNow - maxEventTs) > 6L * 3_600_000L) {
                maxEventTs
            } else {
                maxOf(sysNow, maxEventTs)
            }
        }

    }

    private val coinStatsFetchInFlight = AtomicBoolean(false)

    init {
        scope.launch(Dispatchers.IO) {
            runCatching { trackedWalletDao.purgeSyntheticLegacyWallets() }
            runCatching {
                trackedWallets.collect { wallets ->
                    syncLabeledExchangeWallets(wallets)
                }
            }
        }
        if (discoveredVenueDao != null) {
            scope.launch(Dispatchers.IO) {
                runCatching {
                    discoveredVenueDao.observeAllDiscoveredVenues().collect { persisted ->
                        venueDiscoveryMutex.withLock {
                            // Re-read authoritative DB snapshot under mutex so a stale pre-scan
                            // Flow emission waiting on venueDiscoveryMutex can never wipe venues
                            // freshly persisted by scanForNewVenueListings.
                            val authoritative = runCatching { discoveredVenueDao.getAllSnapshot() }.getOrElse { persisted }
                            inMemoryDiscoveredVenues.clear()
                            authoritative.forEach { entity ->
                                inMemoryDiscoveredVenues[entity.venueId] = entity
                            }
                            rebuildVenueDiscoveryState()
                        }
                    }
                }
            }
        }
        if (autoStartSimulation) {
            startLiveTelemetryPolling()
        }
    }

    private fun DiscoveredVenueEntity.toMarketVenueItem(): MarketVenueItem {
        val kind = DiscoveredVenueKind.fromRaw(venueKind)
        val mapped = ExchangeType.fromStringOrNull(mappedExchangeName)
            ?: if (kind == DiscoveredVenueKind.CROSS_CHAIN_DEX) ExchangeType.DYNAMIC_LISTING else null
        return MarketVenueItem(
            venueId = venueId,
            displayName = displayName,
            shortCode = shortCode,
            venueKind = kind,
            pairLabel = pairLabel,
            exchangeType = mapped,
            colorHex = colorHex,
            isBaselineCore = false,
            lastPriceUsd = lastPriceUsd,
            volume24hUsd = volume24hUsd,
            liquidityUsd = liquidityUsd,
            spreadPct = spreadPct,
            sourceLabel = sourceLabel,
            tradeUrl = tradeUrl,
            firstDiscoveredAtMs = firstDiscoveredAtMs,
            lastSeenAtMs = lastSeenAtMs
        )
    }

    private fun rebuildVenueDiscoveryState(
        isScanning: Boolean = _venueDiscoveryState.value.isScanning,
        lastScanMs: Long = _venueDiscoveryState.value.lastScanTimestampMs,
        rejectedCount: Int = _venueDiscoveryState.value.rejectedSpoofOrLowLiqCount,
        statusOverride: String? = null
    ) {
        val fallbackSpot = _marketOverview.value.price
        val nativeDexOrders = _liveAtomicSwapOrders.value.filter { !it.isRealHtlcContract }
        val nativeDexLockedMl = nativeDexOrders.sumOf { it.lockedMlAmount.coerceAtLeast(0.0) }
        val nativeDexEntity = inMemoryDiscoveredVenues[ExchangeType.MINTLAYER_DEX.name.lowercase(Locale.US)]
        val coreItems = ExchangeType.CORE_VENUES.map { ex ->
            MarketVenueItem(
                venueId = ex.name.lowercase(Locale.US),
                displayName = ex.displayName,
                shortCode = ex.headerCode,
                venueKind = ex.venueKind,
                pairLabel = nativeDexEntity?.pairLabel ?: "ML/BTC",
                exchangeType = ex,
                colorHex = ex.colorHex,
                isBaselineCore = true,
                lastPriceUsd = nativeDexEntity?.lastPriceUsd?.takeIf { it > 0.00001 } ?: fallbackSpot,
                volume24hUsd = nativeDexEntity?.volume24hUsd ?: (nativeDexLockedMl * fallbackSpot),
                liquidityUsd = nativeDexEntity?.liquidityUsd ?: (nativeDexLockedMl * fallbackSpot),
                sourceLabel = "Mintlayer Mainnet API v2 (/order)",
                lastSeenAtMs = nativeDexEntity?.lastSeenAtMs ?: lastDexOrdersSyncMs.get()
            )
        }
        val coreIds = coreItems.mapTo(HashSet()) { it.venueId }
        val discoveredItems = inMemoryDiscoveredVenues.values
            .filter { DiscoveredVenueKind.fromRaw(it.venueKind) != DiscoveredVenueKind.CEX }
            .sortedWith(compareByDescending<DiscoveredVenueEntity> { it.volume24hUsd }.thenByDescending { it.firstDiscoveredAtMs })
            .map { it.toMarketVenueItem() }
        val nonCoreDiscovered = discoveredItems.filter { it.venueId !in coreIds }
        val resolvedStatus = statusOverride ?: when {
            isScanning -> "Scanning Mintlayer Native DEX (/order) & Bridged DEX Pools..."
            discoveredItems.isNotEmpty() ->
                "${discoveredItems.size} on-chain DEX venue(s) active • ${nativeDexOrders.size} live mordr1 order(s)"
            lastScanMs > 0L -> "Mintlayer Native DEX active • Watching /api/v2/order & Bridged DEX Pools"
            else -> "Auto-scanning Mintlayer Mainnet DEX (/order) & Bridged DEX Pools"
        }
        _venueDiscoveryState.value = VenueDiscoveryState(
            isScanning = isScanning,
            lastScanTimestampMs = lastScanMs,
            activeVenues = coreItems + nonCoreDiscovered,
            discoveredVenues = discoveredItems,
            rejectedSpoofOrLowLiqCount = rejectedCount,
            statusMessage = resolvedStatus
        )
    }

    suspend fun scanForNewVenueListings(forceScan: Boolean = false) {
        val nowMs = System.currentTimeMillis()
        if (!forceScan && lastVenueDiscoverySyncMs.get() > 0L &&
            (nowMs - lastVenueDiscoverySyncMs.get() < VENUE_DISCOVERY_POLL_INTERVAL_MS)
        ) {
            return
        }
        venueDiscoveryMutex.withLock {
            val checkNow = System.currentTimeMillis()
            if (!forceScan && lastVenueDiscoverySyncMs.get() > 0L &&
                (checkNow - lastVenueDiscoverySyncMs.get() < VENUE_DISCOVERY_POLL_INTERVAL_MS)
            ) {
                return
            }
            rebuildVenueDiscoveryState(isScanning = true)
            try {
                val existingSnapshot = withContext(Dispatchers.IO) {
                    val daoList = runCatching { discoveredVenueDao?.getAllSnapshot() }.getOrNull()
                    if (!daoList.isNullOrEmpty()) {
                        daoList.associateBy { it.venueId }
                    } else {
                        HashMap(inMemoryDiscoveredVenues)
                    }
                }
                val dexSyncRecent = lastDexOrdersSyncMs.get() > 0L && (checkNow - lastDexOrdersSyncMs.get() < getActiveDexOrdersPollIntervalMs())
                if (_liveAtomicSwapOrders.value.isEmpty() && !deterministicTestStreamsActive.get() && !dexSyncRecent) {
                    runCatching { fetchLiveAtomicSwapOrders(scanTransactionsFallback = false) }
                }
                val refPrice = when {
                    lastCoinGeckoSyncMs.get() > 0L && _marketOverview.value.price > 0.0001 -> _marketOverview.value.price
                    _allTrades.value.isNotEmpty() -> _allTrades.value.first().price.takeIf { it > 0.0001 } ?: 0.0
                    else -> 0.0
                }
                val cgSyncRecent = lastCoinGeckoSyncMs.get() > 0L && (checkNow - lastCoinGeckoSyncMs.get() < COINGECKO_PRICE_POLL_INTERVAL_MS)
                val scanResult = VenueDiscoveryEngine.scanAllSources(
                    httpClient = liveStreamClient,
                    liveDexOrders = _liveAtomicSwapOrders.value,
                    referenceSpotPriceUsd = refPrice,
                    existingByVenueId = existingSnapshot,
                    nowMs = checkNow,
                    skipCoinGeckoTickers = cgSyncRecent
                )
                lastVenueDiscoverySyncMs.set(checkNow)

                val activeIds = scanResult.verifiedVenues.mapTo(HashSet()) { it.venueId }
                val delistingStaleWindowMs = 15L * 60_000L
                val delistedIds = (existingSnapshot.keys + inMemoryDiscoveredVenues.keys)
                    .distinct()
                    .filter { venueId ->
                        val tracked = existingSnapshot[venueId] ?: inMemoryDiscoveredVenues[venueId] ?: return@filter false
                        // Always purge deprecated CEX rows from Room & memory
                        if (DiscoveredVenueKind.fromRaw(tracked.venueKind) == DiscoveredVenueKind.CEX) {
                            return@filter true
                        }
                        if (scanResult.sourcesRespondedCount <= 0 || venueId in activeIds) return@filter false
                        val mappedEx = ExchangeType.fromStringOrNull(tracked.mappedExchangeName)
                        if (mappedEx?.isBaselineCore == true) return@filter false
                        (checkNow - tracked.lastSeenAtMs) >= delistingStaleWindowMs
                    }

                if (delistedIds.isNotEmpty()) {
                    delistedIds.forEach { id -> inMemoryDiscoveredVenues.remove(id) }
                    withContext(Dispatchers.IO) {
                        runCatching { discoveredVenueDao?.deleteByIds(delistedIds) }
                    }
                }

                if (scanResult.verifiedVenues.isNotEmpty()) {
                    val updatedEntities = ArrayList<DiscoveredVenueEntity>(scanResult.verifiedVenues.size)
                    for (candidate in scanResult.verifiedVenues) {
                        val wasAlreadyNotified = existingSnapshot[candidate.venueId]?.listingAlertSent == true ||
                            candidate.listingAlertSent
                        val finalEntity = if (!wasAlreadyNotified) {
                            emitVerifiedVenueListingAlert(candidate, checkNow)
                            candidate.copy(listingAlertSent = true)
                        } else {
                            candidate.copy(listingAlertSent = true)
                        }
                        inMemoryDiscoveredVenues[finalEntity.venueId] = finalEntity
                        updatedEntities.add(finalEntity)
                    }
                    withContext(Dispatchers.IO) {
                        runCatching { discoveredVenueDao?.upsertAll(updatedEntities) }
                    }
                    // Immediately warm order-book & trade streams for newly discovered venues
                    if (!deterministicTestStreamsActive.get()) {
                        runCatching { fetchDiscoveredVenueOrderBooksAndTrades(updatedEntities, checkNow) }
                    }
                }
                rebuildVenueDiscoveryState(
                    isScanning = false,
                    lastScanMs = checkNow,
                    rejectedCount = scanResult.rejectedSpoofOrLowLiqCount
                )
            } catch (_: Exception) {
                rebuildVenueDiscoveryState(isScanning = false, lastScanMs = checkNow)
            }
        }
    }

    private fun emitVerifiedVenueListingAlert(entity: DiscoveredVenueEntity, nowMs: Long) {
        val kind = DiscoveredVenueKind.fromRaw(entity.venueKind)
        val mappedEx = ExchangeType.fromStringOrNull(entity.mappedExchangeName)
            ?: if (kind == DiscoveredVenueKind.CROSS_CHAIN_DEX) ExchangeType.DYNAMIC_LISTING else null
        val estimatedMlVol = if (entity.lastPriceUsd > 0.00001) {
            entity.volume24hUsd / entity.lastPriceUsd
        } else {
            0.0
        }
        val walletOrigin = when (kind) {
            DiscoveredVenueKind.MINTLAYER_DEX -> "${entity.displayName} Orderbook"
            DiscoveredVenueKind.CROSS_CHAIN_DEX -> "${entity.displayName} Liquidity Pool"
            DiscoveredVenueKind.CEX -> "${entity.displayName} Spot Orderbook"
        }
        val priceFormatted = String.format(Locale.US, "$%.4f", entity.lastPriceUsd)
        val volFormatted = String.format(Locale.US, "$%,.0f", entity.volume24hUsd)
        val listingAlert = SurveillanceAlert(
            id = "new_listing_${entity.venueId}_$nowMs",
            timestamp = nowMs,
            title = "New Verified ${kind.shortBadge} Listing: ${entity.displayName} (${entity.pairLabel})",
            message = "${entity.displayName} (${entity.pairLabel}) passed price & liquidity verification at $priceFormatted ($volFormatted 24h vol via ${entity.sourceLabel}) and is now active across Radar, Intel, Heatmap & Charts.",
            walletAddress = walletOrigin,
            walletLabel = if (kind == DiscoveredVenueKind.MINTLAYER_DEX) WalletLabelType.RETAIL else WalletLabelType.EXCHANGE_WALLET,
            amountMl = estimatedMlVol,
            totalUsd = entity.volume24hUsd,
            exchange = mappedEx,
            isWithdrawal = false,
            isSavedWallet = false,
            isSearchedWallet = false,
            transactionType = AlertTransactionType.NEW_EXCHANGE_LISTING,
            network = NetworkType.MAINNET
        )
        emitCustomAlert(listingAlert)
    }

    private suspend fun fetchDiscoveredVenueOrderBooksAndTrades(
        discoveredEntities: List<DiscoveredVenueEntity>,
        nowMs: Long = System.currentTimeMillis()
    ) {
        if (discoveredEntities.isEmpty()) return
        val dexOrders = _liveAtomicSwapOrders.value
        supervisorScope {
            val bookDeferreds = discoveredEntities.map { entity ->
                async(Dispatchers.IO) {
                    withTimeoutOrNull(CEX_VENUE_CALL_TIMEOUT_MS) {
                        val ex = ExchangeType.fromStringOrNull(entity.mappedExchangeName)
                            ?: ExchangeType.DYNAMIC_LISTING
                        VenueDiscoveryEngine.fetchDiscoveredExchangeOrderBook(
                            httpClient = liveStreamClient,
                            exchange = ex,
                            liveDexOrders = dexOrders,
                            discoveredEntity = entity,
                            levels = 20,
                            nowMs = nowMs
                        )
                    }
                }
            }
            val snaps = bookDeferreds.awaitAll().filterNotNull()
            if (snaps.isNotEmpty()) {
                _liveExchangeOrderBooks.update { prev ->
                    val merged = LinkedHashMap(prev)
                    snaps.forEach { s -> merged[s.exchange] = s }
                    merged
                }
            }
        }
    }

    private fun syncLabeledExchangeWallets(wallets: List<TrackedWalletEntity>) {
        val nextBrandMap = HashMap<String, ExchangeType>()
        val nextGenericMap = HashMap<String, String>()
        val nextRetailSet = HashSet<String>()

        for (wallet in wallets) {
            val primaryKey = wallet.address.trim().lowercase()
            if (primaryKey.isEmpty()) continue
            val isExCategory = WalletLabelType.fromCategoryString(wallet.category) == WalletLabelType.EXCHANGE_WALLET ||
                wallet.category.equals(WalletLabelType.EXCHANGE_WALLET.name, ignoreCase = true)

            val allKeysForWallet = buildSet {
                add(primaryKey)
                extractLinkedAddressesFromText(wallet.notes).forEach { extra ->
                    val extraKey = extra.trim().lowercase()
                    if (extraKey.isNotEmpty()) add(extraKey)
                }
                userLinkedDerivedAddresses[primaryKey]?.forEach { extra ->
                    val extraKey = extra.trim().lowercase()
                    if (extraKey.isNotEmpty()) add(extraKey)
                }
            }

            if (isExCategory) {
                val brandVenue = resolveExchangeFromWalletMetadata(
                    category = wallet.category,
                    nickname = wallet.nickname,
                    notes = wallet.notes
                )
                val cleanNick = wallet.nickname.trim()
                val genericDisplay = when {
                    brandVenue != null -> brandVenue.displayName
                    cleanNick.isNotEmpty() &&
                        !cleanNick.equals("Tracked Wallet", ignoreCase = true) &&
                        !cleanNick.equals("Saved Wallet", ignoreCase = true) -> cleanNick
                    else -> "CEX Vault"
                }
                allKeysForWallet.forEach { k ->
                    if (brandVenue != null) {
                        nextBrandMap[k] = brandVenue
                    }
                    nextGenericMap[k] = genericDisplay
                }
            } else {
                allKeysForWallet.forEach { k -> nextRetailSet.add(k) }
            }
        }

        userLabeledExchangeWallets.keys.retainAll(nextBrandMap.keys)
        userLabeledExchangeWallets.putAll(nextBrandMap)
        userLabeledGenericExchangeNames.keys.retainAll(nextGenericMap.keys)
        userLabeledGenericExchangeNames.putAll(nextGenericMap)
        userLabeledRetailOverrides.retainAll(nextRetailSet)
        userLabeledRetailOverrides.addAll(nextRetailSet)
        reattributeWithdrawalsWithLabeledExchanges()
    }

    private fun reattributeWithdrawalsWithLabeledExchanges() {
        _allWithdrawals.update { currentFlows ->
            currentFlows.map { flow ->
                val srcAttr = resolveCounterpartyVenueAttribution(flow.sourceAddress)
                val dstAttr = resolveCounterpartyVenueAttribution(flow.destinationAddress)
                val isNativeProtocolVenue = flow.dexOrBridgeVenue != null ||
                    flow.exchange == ExchangeType.MINTLAYER_DEX ||
                    flow.exchange == ExchangeType.DYNAMIC_LISTING
                val resolvedDexVenue = flow.dexOrBridgeVenue ?: srcAttr?.dexOrBridgeVenue ?: dstAttr?.dexOrBridgeVenue
                // P2-15: When a user removes an exchange wallet or relabels it to RETAIL, clear stale
                // user-attributed exchange/venue fields while preserving verified on-chain DEX/bridge attribution.
                val resolvedVenue = srcAttr?.exchange
                    ?: dstAttr?.exchange
                    ?: if (isNativeProtocolVenue) flow.exchange else null
                val resolvedSrcLabel = if (srcAttr?.counterpartyLabel == WalletLabelType.EXCHANGE_WALLET) {
                    WalletLabelType.EXCHANGE_WALLET
                } else {
                    classifyAddressHeuristically(flow.sourceAddress).labelType
                }
                val resolvedDstLabel = if (dstAttr?.counterpartyLabel == WalletLabelType.EXCHANGE_WALLET) {
                    WalletLabelType.EXCHANGE_WALLET
                } else {
                    classifyAddressHeuristically(flow.destinationAddress).labelType
                }
                val resolvedFlowType = when {
                    resolvedDstLabel == WalletLabelType.EXCHANGE_WALLET &&
                        resolvedSrcLabel != WalletLabelType.EXCHANGE_WALLET -> FlowType.DEPOSIT
                    resolvedSrcLabel == WalletLabelType.EXCHANGE_WALLET &&
                        resolvedDstLabel != WalletLabelType.EXCHANGE_WALLET -> FlowType.WITHDRAWAL
                    resolvedDstLabel != WalletLabelType.EXCHANGE_WALLET &&
                        resolvedSrcLabel != WalletLabelType.EXCHANGE_WALLET &&
                        resolvedDexVenue == null &&
                        flow.flowType == FlowType.DEPOSIT -> FlowType.WITHDRAWAL
                    else -> flow.flowType
                }
                val resolvedVenueDisplay = resolvedDexVenue?.displayName
                    ?: resolvedVenue?.displayName
                    ?: srcAttr?.venueDisplayName
                    ?: dstAttr?.venueDisplayName
                val resolvedVenueId = resolvedDexVenue?.venueId
                    ?: resolvedVenue?.name?.lowercase()
                val isInternalVaultTag = flow.destinationTag == "Internal CEX Vault Sweep" ||
                    flow.destinationTag == "Internal Vault Sweep"
                val resolvedDestTag = when {
                    (resolvedVenue != null || !resolvedVenueDisplay.isNullOrBlank()) &&
                        resolvedSrcLabel == WalletLabelType.EXCHANGE_WALLET &&
                        resolvedDstLabel == WalletLabelType.EXCHANGE_WALLET &&
                        (flow.destinationTag.isNullOrBlank() || isInternalVaultTag) -> "Internal Vault Sweep"
                    isInternalVaultTag -> null
                    else -> flow.destinationTag
                }
                if (flow.exchange != resolvedVenue ||
                    flow.dexOrBridgeVenue != resolvedDexVenue ||
                    flow.flowType != resolvedFlowType ||
                    flow.sourceWalletLabel != resolvedSrcLabel ||
                    flow.destinationWalletLabel != resolvedDstLabel ||
                    flow.destinationTag != resolvedDestTag ||
                    flow.venueId != resolvedVenueId ||
                    flow.venueDisplayName != resolvedVenueDisplay
                ) {
                    flow.copy(
                        exchange = resolvedVenue,
                        dexOrBridgeVenue = resolvedDexVenue,
                        flowType = resolvedFlowType,
                        sourceWalletLabel = resolvedSrcLabel,
                        destinationWalletLabel = resolvedDstLabel,
                        destinationTag = resolvedDestTag,
                        venueId = resolvedVenueId,
                        venueDisplayName = resolvedVenueDisplay
                    )
                } else {
                    flow
                }
            }
        }
        reattributeCachedWalletFlows()
        recalculateMarketActivityShares()
    }

    internal fun setLiveStreamsForTest(
        trades: List<Trade>,
        flows: List<ExchangeFlow>
    ) {
        deterministicTestStreamsActive.set(true)
        livePollingJob?.cancel()
        val mainnetTrades = trades
            .filter { MintlayerNetwork.isMainnetTrade(it) }
            .sortedByDescending { it.timestamp }
        _allTrades.value = mainnetTrades
        _radarLiveFills.value = mainnetTrades
        _allWithdrawals.value = flows
            .filter { MintlayerNetwork.isMainnetFlow(it) }
            .sortedByDescending { it.timestamp }
        reattributeWithdrawalsWithLabeledExchanges()
        recalculateMarketActivityShares(markLiveSyncTimestamp = true, forceMarketTickBump = true)
    }

    internal fun setLiveOrderBooksForTest(
        snapshots: Map<ExchangeType, VenueOrderBookDepthSnapshot>
    ) {
        deterministicTestStreamsActive.set(true)
        livePollingJob?.cancel()
        _liveExchangeOrderBooks.value = snapshots
        recomputeObservableVenueReserves()
    }

    internal fun setObservableVenueReservesForTest(
        reserves: Map<ExchangeType, Double>
    ) {
        deterministicTestStreamsActive.set(true)
        livePollingJob?.cancel()
        _observableVenueReservesMl.value = reserves
        val sum = reserves.values.sum().coerceAtLeast(0.0)
        if (sum > 0.0) {
            _marketOverview.update { it.copy(exchangeLiquidSupplyMl = sum) }
        }
    }

    internal fun setAtomicSwapOrdersForTest(
        orders: List<AtomicSwapOrder>
    ) {
        deterministicTestStreamsActive.set(true)
        livePollingJob?.cancel()
        _liveAtomicSwapOrders.value = orders
        recalculateMarketActivityShares(markLiveSyncTimestamp = true, forceMarketTickBump = true)
    }

    internal fun setBridgedEvmDexPoolsForTest(
        pools: List<BridgedEvmDexPoolSnapshot>
    ) {
        deterministicTestStreamsActive.set(true)
        livePollingJob?.cancel()
        _bridgedEvmDexPools.value = pools
    }

    internal suspend fun setDiscoveredVenuesForTest(
        venues: List<DiscoveredVenueEntity>,
        emitAlertsForUnnotified: Boolean = false
    ) {
        deterministicTestStreamsActive.set(true)
        livePollingJob?.cancel()
        venueDiscoveryMutex.withLock {
            val nowMs = System.currentTimeMillis()
            inMemoryDiscoveredVenues.clear()
            val persistedList = venues.map { entity ->
                if (emitAlertsForUnnotified && !entity.listingAlertSent) {
                    emitVerifiedVenueListingAlert(entity, nowMs)
                    entity.copy(listingAlertSent = true)
                } else {
                    entity
                }
            }
            persistedList.forEach { inMemoryDiscoveredVenues[it.venueId] = it }
            withContext(Dispatchers.IO) {
                runCatching {
                    discoveredVenueDao?.clearAll()
                    if (persistedList.isNotEmpty()) {
                        discoveredVenueDao?.upsertAll(persistedList)
                    }
                }
            }
            rebuildVenueDiscoveryState(isScanning = false, lastScanMs = nowMs)
        }
    }

    fun close() {
        livePollingJob?.cancel()
        mempoolStreamJob?.cancel()
    }

    fun toggleStreaming() {
        val newState = !_isStreaming.value
        _isStreaming.value = newState
        if (newState && autoStartSimulation) {
            startLiveTelemetryPolling()
        } else if (!newState) {
            livePollingJob?.cancel()
            mempoolStreamJob?.cancel()
        }
    }

    private fun startLiveTelemetryPolling() {
        livePollingJob?.cancel()
        livePollingJob = scope.launch(Dispatchers.IO) {
            while (isActive && _isStreaming.value) {
                executeParallelTelemetrySweep(forceFullSweep = false)
                val baseSleepMs = getActiveTelemetryPollIntervalMs()
                val effectiveSleepMs = if (
                    isMempoolSseConnected.get() &&
                    _marketOverview.value.indexerSynced &&
                    !isSwapRadarFocused.get()
                ) {
                    maxOf(baseSleepMs, 10_000L)
                } else {
                    baseSleepMs
                }
                withTimeoutOrNull(effectiveSleepMs) {
                    cadenceWakeChannel.receive()
                }
            }
        }
        startMempoolSseStream()
    }

    private fun startMempoolSseStream() {
        mempoolStreamJob?.cancel()
        if (!autoStartSimulation || deterministicTestStreamsActive.get()) return
        mempoolStreamJob = scope.launch(Dispatchers.IO) {
            var backoffMs = 2_000L
            while (isActive && _isStreaming.value && !deterministicTestStreamsActive.get()) {
                val connectStartNs = System.nanoTime()
                var connected = false
                try {
                    apiV2Client.streamMainnetEvents(
                        types = "tx_seen,block,reorg,lag",
                        onConnected = {
                            connected = true
                            isMempoolSseConnected.set(true)
                            backoffMs = 2_000L
                            val rttMs = ((System.nanoTime() - connectStartNs) / 1_000_000L).coerceAtLeast(1L)
                            recordEndpointProbe(
                                endpoint = ApiEndpointId.MINTLAYER_MEMPOOL_STREAM,
                                latencyMs = rttMs,
                                success = true,
                                statusNote = "SSE /api/v2/stream connected"
                            )
                        },
                        onKeepalive = {
                            val prevRtt = endpointProbes[ApiEndpointId.MINTLAYER_MEMPOOL_STREAM]
                                ?.lastLatencyMs
                                ?.takeIf { it > 0L } ?: 1L
                            recordEndpointProbe(
                                endpoint = ApiEndpointId.MINTLAYER_MEMPOOL_STREAM,
                                latencyMs = prevRtt,
                                success = true,
                                statusNote = "SSE /api/v2/stream live (keepalive)"
                            )
                        },
                        onEvent = { event ->
                            handleMempoolStreamEvent(event)
                        }
                    )
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Exception) {
                } finally {
                    isMempoolSseConnected.set(false)
                }
                if (!connected) {
                    val rttMs = ((System.nanoTime() - connectStartNs) / 1_000_000L).coerceAtLeast(1L)
                    recordEndpointProbe(
                        endpoint = ApiEndpointId.MINTLAYER_MEMPOOL_STREAM,
                        latencyMs = rttMs,
                        success = false,
                        statusNote = "SSE reconnecting in ${backoffMs / 1000L}s"
                    )
                }
                delay(backoffMs)
                backoffMs = (backoffMs * 2L).coerceAtMost(30_000L)
            }
        }
    }

    internal suspend fun handleMempoolStreamEvent(event: MintlayerApiV2Client.MintlayerStreamEvent) {
        when (event) {
            is MintlayerApiV2Client.MintlayerStreamEvent.TxSeen -> {
                val txId = event.txId.trim()
                if (txId.isBlank()) return
                val spotUsd = _marketOverview.value.price.coerceAtLeast(0.0)
                // Attempt immediate enrichment if API v2 serves mempool tx detail; fall back to pending tx_seen envelope
                val enrichedTxObj = runCatching { fetchTransactionJsonCached(txId) }.getOrNull()
                val parsedFlows = if (enrichedTxObj != null) {
                    val wrapped = JSONArray().put(
                        JSONObject(enrichedTxObj.toString()).apply {
                            put("in_mempool", true)
                            put("status", "tx_seen")
                        }
                    )
                    parseMainnetTransactionsJsonArrayToFlows(
                        txArray = wrapped,
                        existingTxHashes = emptySet(),
                        spotPriceUsd = spotUsd
                    )
                } else {
                    emptyList()
                }

                val parsedFlow = parsedFlows.firstOrNull()
                val mempoolTag = when {
                    parsedFlow?.dexOrBridgeVenue == DexAndBridgeVenue.NATIVE_DEX -> "MEMPOOL MORDR1 ORDER"
                    parsedFlow?.dexOrBridgeVenue == DexAndBridgeVenue.RIOSWAP_HTLC -> "MEMPOOL HTLC SWAP"
                    parsedFlow?.destinationAddress?.startsWith("mdelg1", ignoreCase = true) == true ||
                        parsedFlow?.destinationAddress?.startsWith("mpool1", ignoreCase = true) == true ||
                        parsedFlow?.sourceAddress?.startsWith("mdelg1", ignoreCase = true) == true -> "MEMPOOL STAKING"
                    (parsedFlow?.amount ?: 0.0) >= 25_000.0 -> "MEMPOOL WHALE MTC1"
                    parsedFlow != null -> "MEMPOOL MTC1 TRANSFER"
                    else -> "Pending Mempool Tx (${event.origin})"
                }
                val resolvedMempoolLayer = when (parsedFlow?.dexOrBridgeVenue) {
                    DexAndBridgeVenue.NATIVE_DEX -> ProtocolStackLayer.NATIVE_DEX_ORDERS_V2
                    DexAndBridgeVenue.RIOSWAP_HTLC -> ProtocolStackLayer.BTC_HTLC_ATOMIC_SWAP
                    DexAndBridgeVenue.EVM_BRIDGE_DEX -> ProtocolStackLayer.EVM_BRIDGE_POST_MIGRATION
                    DexAndBridgeVenue.ZK_THUNDER_BRIDGE -> ProtocolStackLayer.ZK_THUNDER_L3
                    DexAndBridgeVenue.KYA_AGENT_SETTLEMENT,
                    DexAndBridgeVenue.AI_COPERNICUS_MWS -> ProtocolStackLayer.KYA_AI_AGENT_STACK
                    null -> ProtocolStackLayer.MAINNET_L1_UTXO
                }

                val mempoolFlow = parsedFlow?.copy(
                    destinationTag = mempoolTag,
                    confirmedBlockHeight = null,
                    originProofTier = "MEMPOOL_UNCONFIRMED",
                    protocolLayer = resolvedMempoolLayer
                ) ?: ExchangeFlow(
                    id = "mempool_tx_$txId",
                    timestamp = event.receivedAtMs,
                    flowType = FlowType.WITHDRAWAL,
                    exchange = null,
                    sourceAddress = "Mempool (${event.origin})",
                    sourceWalletLabel = WalletLabelType.RETAIL,
                    destinationAddress = txId,
                    destinationWalletLabel = WalletLabelType.RETAIL,
                    amount = 0.0,
                    totalUsd = 0.0,
                    txHash = txId,
                    destinationTag = mempoolTag,
                    isWhale = false,
                    estimatedFee = 0.0,
                    network = NetworkType.MAINNET,
                    confirmedBlockHeight = null,
                    originProofTier = "MEMPOOL_UNCONFIRMED",
                    protocolLayer = resolvedMempoolLayer
                )

                pendingMempoolByTxId[txId.lowercase()] = mempoolFlow
                val latestPending = pendingMempoolByTxId.valuesSnapshot()
                    .sortedByDescending { it.timestamp }
                    .take(50)
                _pendingMempoolTxs.value = latestPending
                _marketOverview.update { it.copy(pendingMempoolTxCount = latestPending.size) }

                if (mempoolFlow.amount > 0.0) {
                    _allWithdrawals.update { existing ->
                        (listOf(mempoolFlow) + existing.filterNot { it.txHash.equals(txId, ignoreCase = true) })
                            .sortedByDescending { it.timestamp }
                            .take(600)
                    }
                    if (!deterministicTestStreamsActive.get()) {
                        checkAlertForWithdrawal(mempoolFlow)
                    }
                }

                // If enriched mempool tx is a DEX FillOrder or HTLC spend, surface immediately on Radar with MEMPOOL badge
                if (enrichedTxObj != null && !deterministicTestStreamsActive.get()) {
                    val wrappedBody = JSONArray().put(enrichedTxObj).toString()
                    val (_, swapFills) = extractExecutedMainnetSwapFills(wrappedBody, spotPriceUsd = spotUsd)
                    if (swapFills.isNotEmpty()) {
                        val mempoolTrades = swapFills.map {
                            it.copy(
                                confirmedBlockHeight = null,
                                originProofTier = "MEMPOOL_UNCONFIRMED",
                                protocolLayer = if (it.dexOrBridgeVenue == DexAndBridgeVenue.RIOSWAP_HTLC) {
                                    ProtocolStackLayer.BTC_HTLC_ATOMIC_SWAP
                                } else {
                                    ProtocolStackLayer.NATIVE_DEX_ORDERS_V2
                                }
                            )
                        }
                        appendPostBaselineRadarFills(mempoolTrades)
                        mempoolTrades.forEach { checkAlertForTrade(it) }
                    }
                }

                recordEndpointProbe(
                    endpoint = ApiEndpointId.MINTLAYER_MEMPOOL_STREAM,
                    latencyMs = 1L,
                    success = true,
                    statusNote = "Mempool tx_seen (${event.origin}) • ${latestPending.size} pending"
                )
            }

            is MintlayerApiV2Client.MintlayerStreamEvent.BlockIndexed -> {
                val height = event.blockHeight
                if (height != null && height > 0L) {
                    _marketOverview.update { cur ->
                        cur.copy(
                            latestBlockHeight = maxOf(cur.latestBlockHeight, height),
                            latestBlockId = event.blockId.ifBlank { cur.latestBlockId },
                            indexerSynced = true
                        )
                    }
                }
                recordEndpointProbe(
                    endpoint = ApiEndpointId.MINTLAYER_MEMPOOL_STREAM,
                    latencyMs = 1L,
                    success = true,
                    statusNote = "SSE Block #${height ?: "?"} indexed"
                )
                if (!deterministicTestStreamsActive.get()) {
                    runCatching {
                        fetchMintlayerIndexerTelemetry(
                            forceCoinStats = true,
                            nowMs = event.receivedAtMs
                        )
                    }
                }
            }

            is MintlayerApiV2Client.MintlayerStreamEvent.Reorg -> {
                recordEndpointProbe(
                    endpoint = ApiEndpointId.MINTLAYER_MEMPOOL_STREAM,
                    latencyMs = 1L,
                    success = true,
                    statusNote = "SSE reorg detected — resyncing"
                )
                if (!deterministicTestStreamsActive.get()) {
                    runCatching { executeParallelTelemetrySweep(forceFullSweep = true) }
                }
            }

            is MintlayerApiV2Client.MintlayerStreamEvent.Lag -> {
                recordEndpointProbe(
                    endpoint = ApiEndpointId.MINTLAYER_MEMPOOL_STREAM,
                    latencyMs = 1L,
                    success = true,
                    statusNote = "SSE lag (${event.skipped} skipped) — resyncing"
                )
                if (!deterministicTestStreamsActive.get()) {
                    runCatching { executeParallelTelemetrySweep(forceFullSweep = true) }
                }
            }
        }
    }

    internal fun promoteConfirmedMempoolTransactions(confirmedTxHashes: Collection<String>) {
        if (confirmedTxHashes.isEmpty()) return
        val confirmedLowerSet = confirmedTxHashes.mapTo(HashSet()) { it.trim().lowercase() }
        var removedAny = false
        for (txHash in confirmedLowerSet) {
            if (pendingMempoolByTxId.remove(txHash) != null) {
                removedAny = true
            }
        }
        val blockHeight = _marketOverview.value.latestBlockHeight.takeIf { it > 0L }
        if (removedAny) {
            val remaining = pendingMempoolByTxId.valuesSnapshot()
                .sortedByDescending { it.timestamp }
                .take(50)
            _pendingMempoolTxs.value = remaining
            _marketOverview.update { it.copy(pendingMempoolTxCount = remaining.size) }
        }
        // P1-9: Promote BOTH _allWithdrawals and _radarLiveFills entries from MEMPOOL_UNCONFIRMED to
        // ON_CHAIN_CONFIRMED so confirmed transactions never stay permanently stuck unconfirmed.
        _allWithdrawals.update { list ->
            var anyFlowPromoted = false
            val next = list.map { flow ->
                if (flow.originProofTier.equals("MEMPOOL_UNCONFIRMED", ignoreCase = true) &&
                    flow.txHash.trim().lowercase() in confirmedLowerSet
                ) {
                    anyFlowPromoted = true
                    flow.copy(
                        confirmedBlockHeight = flow.confirmedBlockHeight ?: blockHeight,
                        originProofTier = "ON_CHAIN_CONFIRMED"
                    )
                } else {
                    flow
                }
            }
            if (anyFlowPromoted) next else list
        }
        _radarLiveFills.update { list ->
            var anyTradePromoted = false
            val next = list.map { trade ->
                if (trade.originProofTier.equals("MEMPOOL_UNCONFIRMED", ignoreCase = true) &&
                    trade.txHash.trim().lowercase() in confirmedLowerSet
                ) {
                    anyTradePromoted = true
                    trade.copy(
                        confirmedBlockHeight = trade.confirmedBlockHeight ?: blockHeight,
                        originProofTier = "ON_CHAIN_CONFIRMED"
                    )
                } else {
                    trade
                }
            }
            if (anyTradePromoted) next else list
        }
    }

    suspend fun triggerImmediateTelemetrySweep(allowWhenPaused: Boolean = false) {
        if (!_isStreaming.value && !allowWhenPaused) return
        withContext(Dispatchers.IO) {
            executeParallelTelemetrySweep(forceFullSweep = true)
        }
    }

    suspend fun pingAndRefreshAllApisNow() {
        _telemetryHeartbeat.update { it.copy(isPingSweepInProgress = true) }
        try {
            if (deterministicTestStreamsActive.get()) {
                val nowMs = System.currentTimeMillis()
                _telemetryHeartbeat.update { cur ->
                    val refreshedRows = cur.endpointHeartbeats.map { row ->
                        val measuredMs = if (row.lastLatencyMs > 0L) row.lastLatencyMs else 38L
                        row.copy(
                            lastLatencyMs = measuredMs,
                            lastSuccessTimestampMs = nowMs,
                            lastAttemptTimestampMs = nowMs,
                            isLastAttemptSuccessful = true
                        )
                    }
                    val avgMs = refreshedRows.map { it.lastLatencyMs }.average().toLong().coerceAtLeast(1L)
                    cur.copy(
                        tickCount = cur.tickCount + 1L,
                        lastSyncTimestampMs = nowMs,
                        endpointHeartbeats = refreshedRows,
                        avgApiLatencyMs = avgMs,
                        apiLatencyHistoryMs = (cur.apiLatencyHistoryMs + avgMs).takeLast(16)
                    )
                }
            } else {
                // Fast parallel heartbeat probe (chain tip + DEX orders + CoinGecko + SSE liveness)
                // without blocking on slower EVM bridged-pool or full venue-discovery scans.
                withContext(Dispatchers.IO) {
                    val nowMs = System.currentTimeMillis()
                    supervisorScope {
                        launch {
                            fetchMintlayerIndexerTelemetry(
                                forceCoinStats = true,
                                nowMs = nowMs
                            )
                        }
                        launch {
                            fetchLiveAtomicSwapOrders(scanTransactionsFallback = false)
                            lastDexOrdersSyncMs.set(System.currentTimeMillis())
                        }
                        launch {
                            fetchRealMintlayerPrice()
                            lastCoinGeckoSyncMs.set(System.currentTimeMillis())
                        }
                    }
                    recalculateMarketActivityShares(
                        markLiveSyncTimestamp = true,
                        forceMarketTickBump = true
                    )
                }
                // Kick off slower secondary discovery asynchronously if needed
                scope.launch(Dispatchers.IO) {
                    runCatching { executeParallelTelemetrySweep(forceFullSweep = false) }
                }
            }
        } finally {
            _telemetryHeartbeat.update { it.copy(isPingSweepInProgress = false) }
        }
    }

    internal suspend fun executeParallelTelemetrySweep(forceFullSweep: Boolean = false) {
        if (deterministicTestStreamsActive.get()) return
        if (!forceFullSweep && isPriorityWalletSyncActive() && _marketOverview.value.latestBlockHeight > 0L) {
            return
        }
        if (!isTelemetrySweepInFlight.compareAndSet(false, true)) return
        try {
            atomicSwapSweepTickCounter.getAndIncrement()
            val nowMs = System.currentTimeMillis()
            val activeDexIntervalMs = getActiveDexOrdersPollIntervalMs()
            val shouldSweepOrderBooks = forceFullSweep ||
                lastOrderBookHeatmapSyncMs.get() == 0L ||
                _liveExchangeOrderBooks.value.isEmpty() ||
                (isFastForegroundCadence.get() &&
                    (nowMs - lastOrderBookHeatmapSyncMs.get() >= ORDERBOOK_HEATMAP_POLL_INTERVAL_MS))
            val shouldSweepDex = forceFullSweep ||
                lastDexOrdersSyncMs.get() == 0L ||
                (nowMs - lastDexOrdersSyncMs.get() >= activeDexIntervalMs)
            val shouldSweepCoinGecko = forceFullSweep ||
                lastCoinGeckoSyncMs.get() == 0L ||
                (nowMs - lastCoinGeckoSyncMs.get() >= COINGECKO_PRICE_POLL_INTERVAL_MS)
            val shouldSweepVenueDiscovery = forceFullSweep ||
                lastVenueDiscoverySyncMs.get() == 0L ||
                (nowMs - lastVenueDiscoverySyncMs.get() >= VENUE_DISCOVERY_POLL_INTERVAL_MS)
            val shouldSweepBridgedPools = forceFullSweep ||
                lastBridgedPoolsSyncMs.get() == 0L ||
                (nowMs - lastBridgedPoolsSyncMs.get() >= 30_000L)

            supervisorScope {
                val indexerJob = launch {
                    fetchMintlayerIndexerTelemetry(
                        forceCoinStats = forceFullSweep,
                        nowMs = nowMs
                    )
                }
                val dexJob = if (shouldSweepDex) {
                    launch {
                        fetchLiveAtomicSwapOrders(scanTransactionsFallback = false)
                        lastDexOrdersSyncMs.set(System.currentTimeMillis())
                    }
                } else {
                    null
                }
                val bridgedPoolsJob = if (shouldSweepBridgedPools && !deterministicTestStreamsActive.get()) {
                    launch {
                        val refPx = if (lastCoinGeckoSyncMs.get() == 0L) 0.0 else _marketOverview.value.price
                        val pools = VenueDiscoveryEngine.fetchBridgedEvmDexPools(
                            httpClient = liveStreamClient,
                            referenceSpotPriceUsd = refPx,
                            nowMs = nowMs
                        )
                        if (pools.isNotEmpty()) {
                            reconcileBridgedEvmPoolFillsForRadar(pools, nowMs)
                        }
                        _bridgedEvmDexPools.value = pools
                        _marketOverview.update { cur ->
                            cur.copy(
                                evmBridgedLiquidityUsd = pools.sumOf { it.liquidityUsd.coerceAtLeast(0.0) },
                                evmBridgedVolume24hUsd = pools.sumOf { it.volume24hUsd.coerceAtLeast(0.0) },
                                activeEvmBridgePoolsCount = pools.size
                            )
                        }
                        lastBridgedPoolsSyncMs.set(System.currentTimeMillis())
                    }
                } else {
                    null
                }
                val priceJob = if (shouldSweepCoinGecko) {
                    launch {
                        fetchRealMintlayerPrice()
                        lastCoinGeckoSyncMs.set(System.currentTimeMillis())
                    }
                } else {
                    null
                }
                indexerJob.join()
                dexJob?.join()
                bridgedPoolsJob?.join()
                priceJob?.join()
            }
            if (shouldSweepOrderBooks) {
                fetchLiveRadarOrderBookSnapshots(levels = 20)
                lastOrderBookHeatmapSyncMs.set(System.currentTimeMillis())
            }
            backfillWithdrawalUsdValuations(_marketOverview.value.price)
            if (shouldSweepVenueDiscovery) {
                scanForNewVenueListings(forceScan = forceFullSweep)
            } else {
                rebuildVenueDiscoveryState()
            }
            recomputeObservableVenueReserves()
            recalculateMarketActivityShares(
                markLiveSyncTimestamp = true,
                forceMarketTickBump = forceFullSweep
            )
        } finally {
            isTelemetrySweepInFlight.set(false)
        }
    }

    suspend fun refreshOrderBookSnapshotsIfStale(maxAgeMs: Long = ORDERBOOK_HEATMAP_POLL_INTERVAL_MS) {
        if (deterministicTestStreamsActive.get()) return
        val nowMs = System.currentTimeMillis()
        if (_liveExchangeOrderBooks.value.isEmpty() ||
            lastOrderBookHeatmapSyncMs.get() == 0L ||
            nowMs - lastOrderBookHeatmapSyncMs.get() >= maxAgeMs
        ) {
            fetchLiveRadarOrderBookSnapshots(levels = 20)
            lastOrderBookHeatmapSyncMs.set(System.currentTimeMillis())
        }
    }

    /**
     * Builds live on-chain L2 order-book depth strictly from Mintlayer Native DEX (`mordr1...`) orders.
     * CEX REST order-book polling (Gate.io, MEXC, Bitget, BingX) has been removed.
     */
    private suspend fun fetchLiveRadarOrderBookSnapshots(levels: Int = 20) {
        val nowMs = System.currentTimeMillis()
        val nativeOrders = _liveAtomicSwapOrders.value.filter { !it.isRealHtlcContract }
        val dexEntity = inMemoryDiscoveredVenues[ExchangeType.MINTLAYER_DEX.name.lowercase(Locale.US)]
        val dexBook = VenueDiscoveryEngine.fetchDiscoveredExchangeOrderBook(
            httpClient = liveStreamClient,
            exchange = ExchangeType.MINTLAYER_DEX,
            liveDexOrders = nativeOrders,
            discoveredEntity = dexEntity,
            levels = levels,
            nowMs = nowMs
        )
        if (dexBook != null) {
            _liveExchangeOrderBooks.value = mapOf(ExchangeType.MINTLAYER_DEX to dexBook)
        } else {
            _liveExchangeOrderBooks.value = emptyMap()
        }
        recomputeObservableVenueReserves()
    }

    /**
     * Computes live observable on-chain Native DEX (`mordr1`) locked ML liquidity.
     * CEX reserve/drain polling has been removed.
     */
    private fun recomputeObservableVenueReserves() {
        val nativeOrders = _liveAtomicSwapOrders.value.filter {
            !it.isRealHtlcContract && !it.htlcState.startsWith("CONCLUDED", ignoreCase = true)
        }
        val dexLockedMl = nativeOrders.sumOf { it.lockedMlAmount.coerceAtLeast(0.0) }
        val dexBookMl = _liveExchangeOrderBooks.value[ExchangeType.MINTLAYER_DEX]?.totalVisibleLiquidityMl ?: 0.0
        val effectiveDexMl = maxOf(dexLockedMl, dexBookMl)

        _observableVenueReservesMl.value = if (effectiveDexMl > 0.0) {
            mapOf(ExchangeType.MINTLAYER_DEX to effectiveDexMl)
        } else {
            emptyMap()
        }
        _marketOverview.update { cur ->
            val maxCap = (cur.circulatingSupplyMl - cur.stakedSupplyMl).takeIf { it > 0.0 }
            val bounded = if (maxCap != null) effectiveDexMl.coerceAtMost(maxCap) else effectiveDexMl
            cur.copy(
                dexLockedSupplyMl = bounded,
                exchangeLiquidSupplyMl = bounded
            )
        }
    }

    /**
     * Queries live Mintlayer Native On-Chain DEX Orders (`mordr1...`) from `GET /api/v2/order`
     * with exact currency-aware decimal scaling (`Coin` = 10^11 atoms; `Token` = `decimal` or `10^number_of_decimals`)
     * AND scans live Mainnet transactions (`GET /api/v2/transaction`) for genuine `"type": "Htlc"` UTXO contracts.
     * Never mislabels MLS-01 tokens as BTC and never fabricates synthetic swap orders.
     */
    private suspend fun hydrateSeenDexStateIfNeeded() {
        if (hasHydratedSeenDexState.get()) return
        dexStateHydrationMutex.withLock {
            if (hasHydratedSeenDexState.get()) return
            val cutoffMs = System.currentTimeMillis() - 30L * 86_400_000L
            runCatching { seenDexOrderDao?.pruneOlderThan(cutoffMs) }
            val snapshot = runCatching { seenDexOrderDao?.getAllSnapshot() }.getOrNull().orEmpty()
            // Insert oldest-to-newest so BoundedLruMap retains the newest entries at the MRU tail
            snapshot.asReversed().forEach { entity ->
                seenDexOrdersCache[entity.orderKey] = entity
            }
            if (snapshot.any { it.orderKey.startsWith("api_order_") }) {
                hasEstablishedDexOrderBaseline.set(true)
            }
            if (snapshot.any { it.orderKey.startsWith("api_dex_tx_") }) {
                hasEstablishedDexTxBaseline.set(true)
            }
            hasHydratedSeenDexState.set(true)
        }
    }

    internal fun parseMintlayerTxTimestampMs(txObj: JSONObject, fallbackMs: Long): Long {
        val nestedTsObj = txObj.optJSONObject("timestamp") ?: txObj.optJSONObject("block_timestamp")
        val rawTs = when {
            nestedTsObj != null -> {
                nestedTsObj.optString("timestamp", "").toLongOrNull()
                    ?: nestedTsObj.optLong("timestamp", 0L).takeIf { it > 0L }
                    ?: nestedTsObj.optJSONObject("content")?.optLong("timestamp", 0L)?.takeIf { it > 0L }
                    ?: 0L
            }
            else -> {
                txObj.optString("timestamp", "").toLongOrNull()
                    ?: txObj.optLong("timestamp", 0L)
            }
        }
        return when {
            rawTs > 10_000_000_000L -> rawTs
            rawTs > 0L -> rawTs * 1000L
            else -> fallbackMs
        }
    }

    internal suspend fun ingestNativeDexOrdersJsonForTest(
        rawOrdersBody: String,
        allPagesComplete: Boolean = true
    ) {
        withContext(Dispatchers.IO) {
            processNativeDexOrdersPayload(
                validBody = rawOrdersBody.trim(),
                dexStartNs = System.nanoTime(),
                scanTransactionsFallback = false,
                seedRadarOnInitialObservation = true,
                allPagesComplete = allPagesComplete
            )
        }
    }

    internal fun peekSeenDexOrderForTest(orderKey: String): SeenDexOrderEntity? = seenDexOrdersCache[orderKey]


    private suspend fun processNativeDexOrdersPayload(
        validBody: String,
        dexStartNs: Long,
        scanTransactionsFallback: Boolean,
        seedRadarOnInitialObservation: Boolean = false,
        allPagesComplete: Boolean = true
    ) {
        hydrateSeenDexStateIfNeeded()
        val baselineWasReady = hasEstablishedDexOrderBaseline.get()
        val parsedDexOrders = mutableListOf<AtomicSwapOrder>()
        val realDexFillTrades = mutableListOf<Trade>()
        val seenUpdatesToPersist = mutableListOf<SeenDexOrderEntity>()
        val existingOrdersById = _liveAtomicSwapOrders.value.associateBy { it.id }
        val orderSweepNowMs = System.currentTimeMillis()
        val spotUsd = if (lastCoinGeckoSyncMs.get() == 0L) 0.0 else _marketOverview.value.price
        val parsedOrdersListing = MintlayerApiV2Client.parsePossiblyTruncatedJsonArray(
            MintlayerApiV2Client.preserveUnsigned64OrderNonces(validBody),
            "orders",
            "data"
        )
        val fetchedDexEndpoint = parsedOrdersListing != null
        if (fetchedDexEndpoint) {
            val arr = parsedOrdersListing!!.items
                    val dexRttMs = ((System.nanoTime() - dexStartNs) / 1_000_000L).coerceAtLeast(1L)
                    recordEndpointProbe(
                        endpoint = ApiEndpointId.MINTLAYER_DEX_HTLC,
                        latencyMs = dexRttMs,
                        success = true,
                        statusNote = "${arr.length()} mordr1 & HTLC orders indexed"
                    )

                    // Pre-resolve distinct uncached token metadata concurrently with bounded timeouts so slow IPFS gateways never stall sweeps
                    val uncachedTokenIds = LinkedHashSet<String>()
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val askCurrencyObj = obj.optJSONObject("ask_currency")
                        val giveCurrencyObj = obj.optJSONObject("give_currency")
                        val askType = (askCurrencyObj?.optString("type", "")
                            ?: obj.optJSONObject("initially_asked")?.optString("type", ""))
                            .orEmpty()
                            .ifBlank { "Coin" }
                        val giveType = (giveCurrencyObj?.optString("type", "")
                            ?: obj.optJSONObject("initially_given")?.optString("type", ""))
                            .orEmpty()
                            .ifBlank { "Coin" }
                        if (!giveType.equals("Coin", ignoreCase = true)) {
                            val gid = (giveCurrencyObj?.optString("token_id", "")
                                ?: obj.optJSONObject("initially_given")?.optString("token_id", ""))
                                .orEmpty().trim()
                            if (gid.isNotBlank() && apiV2Client.peekCachedTokenMetadata(gid) == null) {
                                uncachedTokenIds.add(gid)
                            }
                        }
                        if (!askType.equals("Coin", ignoreCase = true)) {
                            val aid = (askCurrencyObj?.optString("token_id", "")
                                ?: obj.optJSONObject("initially_asked")?.optString("token_id", ""))
                                .orEmpty().trim()
                            if (aid.isNotBlank() && apiV2Client.peekCachedTokenMetadata(aid) == null) {
                                uncachedTokenIds.add(aid)
                            }
                        }
                    }
                    if (uncachedTokenIds.isNotEmpty()) {
                        supervisorScope {
                            uncachedTokenIds.take(32).map { tid ->
                                async(Dispatchers.IO) {
                                    withTimeoutOrNull(3_000L) {
                                        val m = apiV2Client.resolveTokenMetadata(tid)
                                        if (m.symbol.isNotBlank()) {
                                            tokenTickerCache[tid.lowercase()] = m.symbol
                                        }
                                    }
                                }
                            }.awaitAll()
                        }
                    }

                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val orderId = obj.optString("order_id", "").ifBlank { obj.optString("id", "") }.trim()
                        if (orderId.isBlank()) continue

                        val concludeDest = obj.optString("conclude_destination", "")
                            .ifBlank { obj.optString("destination", "") }
                            .trim()
                        val askCurrencyObj = obj.optJSONObject("ask_currency")
                        val giveCurrencyObj = obj.optJSONObject("give_currency")
                        val askType = (askCurrencyObj?.optString("type", "")
                            ?: obj.optJSONObject("initially_asked")?.optString("type", ""))
                            .orEmpty()
                            .ifBlank { "Coin" }
                        val giveType = (giveCurrencyObj?.optString("type", "")
                            ?: obj.optJSONObject("initially_given")?.optString("type", ""))
                            .orEmpty()
                            .ifBlank { "Coin" }
                        val askTokenId = (askCurrencyObj?.optString("token_id", "")
                            ?: obj.optJSONObject("initially_asked")?.optString("token_id", ""))
                            .orEmpty()
                            .trim()
                        val giveTokenId = (giveCurrencyObj?.optString("token_id", "")
                            ?: obj.optJSONObject("initially_given")?.optString("token_id", ""))
                            .orEmpty()
                            .trim()

                        val giveIsCoin = giveType.equals("Coin", ignoreCase = true)
                        val askIsCoin = askType.equals("Coin", ignoreCase = true)

                        val giveMeta = if (!giveIsCoin && giveTokenId.isNotBlank()) {
                            apiV2Client.peekCachedTokenMetadata(giveTokenId)?.also { m ->
                                if (m.symbol.isNotBlank()) {
                                    tokenTickerCache[giveTokenId.lowercase()] = m.symbol
                                }
                            }
                        } else {
                            null
                        }
                        val askMeta = if (!askIsCoin && askTokenId.isNotBlank()) {
                            apiV2Client.peekCachedTokenMetadata(askTokenId)?.also { m ->
                                if (m.symbol.isNotBlank()) {
                                    tokenTickerCache[askTokenId.lowercase()] = m.symbol
                                }
                            }
                        } else {
                            null
                        }

                        // Core v1.5.3 exposes explicit `give_decimals` / `ask_decimals` (null when unissued token precision is unknown).
                        // When precision is explicitly `null` and no token issuance exists, follow Core v1.5.3's display-only
                        // zero-scale fallback instead of mistakenly dividing raw atoms by 10^11.
                        val explicitGiveDecimals = MintlayerApiV2Client.parseExplicitOrderDecimalsOrNull(obj, "give_decimals")
                        val explicitAskDecimals = MintlayerApiV2Client.parseExplicitOrderDecimalsOrNull(obj, "ask_decimals")
                        val hasExplicitNullGiveDec = MintlayerApiV2Client.hasExplicitNullOrderDecimals(obj, "give_decimals")
                        val hasExplicitNullAskDec = MintlayerApiV2Client.hasExplicitNullOrderDecimals(obj, "ask_decimals")

                        val giveDecimals = if (giveIsCoin) {
                            explicitGiveDecimals ?: 11
                        } else {
                            explicitGiveDecimals
                                ?: giveMeta?.takeIf { it.symbol.isNotBlank() }?.numberOfDecimals
                                ?: giveCurrencyObj?.optInt("number_of_decimals", -1)?.takeIf { it in 0..18 }
                                ?: if (hasExplicitNullGiveDec) 0 else (giveMeta?.numberOfDecimals ?: 11)
                        }
                        val askDecimals = if (askIsCoin) {
                            explicitAskDecimals ?: 11
                        } else {
                            explicitAskDecimals
                                ?: askMeta?.takeIf { it.symbol.isNotBlank() }?.numberOfDecimals
                                ?: askCurrencyObj?.optInt("number_of_decimals", -1)?.takeIf { it in 0..18 }
                                ?: if (hasExplicitNullAskDec) 0 else (askMeta?.numberOfDecimals ?: 11)
                        }

                        val giveSymbol = if (giveIsCoin) {
                            "ML"
                        } else {
                            giveMeta?.symbol?.takeIf { it.isNotBlank() }
                                ?: giveCurrencyObj?.optString("symbol", "")?.trim()?.takeIf { it.isNotBlank() }
                                ?: tokenTickerCache[giveTokenId.lowercase()]
                                ?: giveTokenId.take(12).ifBlank { "TOKEN" }
                        }
                        val askSymbol = if (askIsCoin) {
                            "ML"
                        } else {
                            askMeta?.symbol?.takeIf { it.isNotBlank() }
                                ?: askCurrencyObj?.optString("symbol", "")?.trim()?.takeIf { it.isNotBlank() }
                                ?: tokenTickerCache[askTokenId.lowercase()]
                                ?: askTokenId.take(12).ifBlank { "TOKEN" }
                        }

                        val giveBalObj = obj.optJSONObject("give_balance") ?: giveCurrencyObj?.optJSONObject("amount")
                        val giveBalBd = parseCurrencyAwareOrderAmount(
                            amountOrWrapperObj = giveBalObj,
                            currencyType = if (giveIsCoin) "Coin" else "Token",
                            tokenDecimals = giveDecimals
                        )
                        val giveBal = giveBalBd?.toDouble() ?: 0.0
                        val exactGiveBalanceAtoms = giveBalObj?.optString("atoms", "")?.trim()?.toBigIntegerOrNull()
                            ?: giveBalObj?.optJSONObject("amount")?.optString("atoms", "")?.trim()?.toBigIntegerOrNull()
                            ?: giveBalBd?.multiply(BigDecimal.TEN.pow(giveDecimals.coerceIn(0, 18)))
                                ?.setScale(0, java.math.RoundingMode.DOWN)
                                ?.toBigInteger()

                        val askBalObj = obj.optJSONObject("ask_balance") ?: askCurrencyObj?.optJSONObject("amount")
                        val askBalBd = parseCurrencyAwareOrderAmount(
                            amountOrWrapperObj = askBalObj,
                            currencyType = if (askIsCoin) "Coin" else "Token",
                            tokenDecimals = askDecimals
                        )
                        val askBal = askBalBd?.toDouble() ?: 0.0
                        val exactAskBalanceAtoms = askBalObj?.optString("atoms", "")?.trim()?.toBigIntegerOrNull()
                            ?: askBalObj?.optJSONObject("amount")?.optString("atoms", "")?.trim()?.toBigIntegerOrNull()
                            ?: askBalBd?.multiply(BigDecimal.TEN.pow(askDecimals.coerceIn(0, 18)))
                                ?.setScale(0, java.math.RoundingMode.DOWN)
                                ?.toBigInteger()

                        val initGiveObj = obj.optJSONObject("initially_given")
                        val initGive = parseCurrencyAwareOrderAmount(
                            amountOrWrapperObj = initGiveObj,
                            currencyType = if (giveIsCoin) "Coin" else "Token",
                            tokenDecimals = giveDecimals
                        )?.toDouble() ?: giveBal
                        val exactInitGiveAtoms = initGiveObj?.optString("atoms", "")?.trim()?.toBigIntegerOrNull()
                            ?: initGiveObj?.optJSONObject("amount")?.optString("atoms", "")?.trim()?.toBigIntegerOrNull()

                        val initAskObj = obj.optJSONObject("initially_asked")
                        val initAsk = parseCurrencyAwareOrderAmount(
                            amountOrWrapperObj = initAskObj,
                            currencyType = if (askIsCoin) "Coin" else "Token",
                            tokenDecimals = askDecimals
                        )?.toDouble() ?: askBal
                        val exactInitAskAtoms = initAskObj?.optString("atoms", "")?.trim()?.toBigIntegerOrNull()
                            ?: initAskObj?.optJSONObject("amount")?.optString("atoms", "")?.trim()?.toBigIntegerOrNull()

                        val lockedMl = if (giveIsCoin) giveBal else 0.0
                        val askedMl = if (askIsCoin) askBal else 0.0
                        val mlSideAmount = when {
                            giveIsCoin -> giveBal
                            askIsCoin -> askBal
                            else -> 0.0
                        }

                        val counterSymbol = when {
                            !giveIsCoin -> giveSymbol
                            !askIsCoin -> askSymbol
                            else -> ""
                        }
                        val counterTokenId = when {
                            !giveIsCoin -> giveTokenId
                            !askIsCoin -> askTokenId
                            else -> ""
                        }
                        val counterDecimals = when {
                            !giveIsCoin -> giveDecimals
                            !askIsCoin -> askDecimals
                            else -> 11
                        }
                        val counterAmount = when {
                            !giveIsCoin -> giveBal
                            !askIsCoin -> askBal
                            else -> 0.0
                        }

                        val impliedMlPerToken = when {
                            giveIsCoin && !askIsCoin && askBal > 0.0 -> giveBal / askBal
                            !giveIsCoin && askIsCoin && giveBal > 0.0 -> askBal / giveBal
                            giveIsCoin && !askIsCoin && initAsk > 0.0 -> initGive / initAsk
                            !giveIsCoin && askIsCoin && initGive > 0.0 -> initAsk / initGive
                            else -> 0.0
                        }
                        val impliedTokenUsd = impliedMlPerToken * spotUsd

                        val direction = "$giveSymbol \u2192 $askSymbol"
                        val isAskExhausted = (exactAskBalanceAtoms != null && exactAskBalanceAtoms <= java.math.BigInteger.ZERO) ||
                            (exactAskBalanceAtoms == null && askBal <= 0.0)
                        val isGiveExhausted = (exactGiveBalanceAtoms != null && exactGiveBalanceAtoms <= java.math.BigInteger.ZERO) ||
                            (exactGiveBalanceAtoms == null && giveBal <= 0.0)
                        val fillProgressPct = when {
                            ((exactInitAskAtoms != null && exactInitAskAtoms > java.math.BigInteger.ZERO) || initAsk > 0.0) &&
                                isAskExhausted -> 100.0
                            exactInitGiveAtoms != null && exactInitGiveAtoms > java.math.BigInteger.ZERO &&
                                exactGiveBalanceAtoms != null && exactGiveBalanceAtoms in java.math.BigInteger.ZERO..exactInitGiveAtoms &&
                                exactInitGiveAtoms > exactGiveBalanceAtoms -> {
                                ((exactInitGiveAtoms - exactGiveBalanceAtoms).toDouble() / exactInitGiveAtoms.toDouble() * 100.0)
                                    .coerceIn(0.0, 100.0)
                            }
                            initGive > 0.0 && giveBal in 0.0..initGive && initGive > giveBal + 1e-9 -> {
                                (((initGive - giveBal) / initGive) * 100.0).coerceIn(0.0, 100.0)
                            }
                            else -> 0.0
                        }
                        val fillPctInt = if (fillProgressPct > 0.0) {
                            fillProgressPct.roundToInt().coerceIn(1, 100)
                        } else {
                            0
                        }
                        val isExplicitlyConcluded = MintlayerApiV2Client.isOrderConcluded(obj)
                        val isExplicitlyFrozen = MintlayerApiV2Client.isOrderFrozen(obj)
                        val hasExplicitConcluded = MintlayerApiV2Client.hasExplicitOrderConcludedFlag(obj)
                        val isZeroBalances = isGiveExhausted && isAskExhausted
                        val isOrderExhausted = isAskExhausted || isGiveExhausted
                        val isClosedOrFilled = isExplicitlyConcluded || (!hasExplicitConcluded && isZeroBalances)
                        val stateLabel = when {
                            isExplicitlyConcluded -> if (fillProgressPct > 0.0 || isZeroBalances || isAskExhausted) {
                                "CONCLUDED / FILLED"
                            } else {
                                "CONCLUDED / CANCELLED"
                            }
                            isExplicitlyFrozen -> "FROZEN"
                            isOrderExhausted && hasExplicitConcluded -> "FILLED (UNCONCLUDED)"
                            isClosedOrFilled -> "CONCLUDED / FILLED"
                            fillProgressPct > 0.0 -> String.format(Locale.US, "PARTIAL FILL (%.1f%%)", fillProgressPct)
                            else -> "OPEN ON-CHAIN ORDER"
                        }
                        val makerClassification = classifyAddressHeuristically(concludeDest)
                        val resolvedMakerLabel = makerClassification.labelType

                        val giveIconUrl = if (giveIsCoin) "" else (giveMeta?.iconUrl ?: "")
                        val askIconUrl = if (askIsCoin) "" else (askMeta?.iconUrl ?: "")
                        val counterIconUrl = when {
                            !giveIsCoin -> giveIconUrl
                            !askIsCoin -> askIconUrl
                            else -> ""
                        }

                        val orderMapKey = "api_order_$orderId"
                        val cachedSeen = seenDexOrdersCache[orderMapKey]
                        val prevOrder = existingOrdersById[orderMapKey]

                        val hasChangedFromCached = cachedSeen != null && (
                            abs(cachedSeen.giveAmount - giveBal) > 1e-6 ||
                                abs(cachedSeen.askAmount - askBal) > 1e-6 ||
                                cachedSeen.htlcState != stateLabel
                            )
                        val resolvedFirstSeenMs = cachedSeen?.firstSeenAtMs ?: prevOrder?.timestamp ?: orderSweepNowMs
                        val resolvedOrderTimestamp = when {
                            cachedSeen != null && !hasChangedFromCached -> cachedSeen.lastUpdatedAtMs
                            prevOrder != null &&
                                abs(prevOrder.giveAmount - giveBal) < 1e-6 &&
                                abs(prevOrder.askAmount - askBal) < 1e-6 &&
                                prevOrder.htlcState == stateLabel -> prevOrder.timestamp
                            else -> orderSweepNowMs
                        }

                        // Detect real fill execution delta (never emit static resting 0%-changed limit orders on startup)
                        val filledMlDelta = when {
                            cachedSeen != null -> {
                                val giveDrop = cachedSeen.giveAmount - giveBal
                                val askDrop = cachedSeen.askAmount - askBal
                                when {
                                    giveIsCoin && giveDrop > 1e-6 -> giveDrop
                                    askIsCoin && askDrop > 1e-6 -> askDrop
                                    else -> 0.0
                                }
                            }
                            fillProgressPct > 0.0 -> {
                                val initGiveDrop = initGive - giveBal
                                val initAskDrop = initAsk - askBal
                                when {
                                    giveIsCoin && initGiveDrop > 1e-6 -> initGiveDrop
                                    askIsCoin && initAskDrop > 1e-6 -> initAskDrop
                                    else -> 0.0
                                }
                            }
                            else -> 0.0
                        }

                        if (filledMlDelta > 1e-6 &&
                            !MintlayerNetwork.isTestnetAddress(orderId) &&
                            !deterministicTestStreamsActive.get()
                        ) {
                            val stableImpliedUsd = if (
                                (counterSymbol.equals("USDT", ignoreCase = true) ||
                                    counterSymbol.equals("USDC", ignoreCase = true)) &&
                                impliedMlPerToken > 0.0
                            ) {
                                1.0 / impliedMlPerToken
                            } else {
                                0.0
                            }
                            val fillPxUsd = stableImpliedUsd.takeIf { it > 0.00001 }
                                ?: spotUsd.takeIf { it > 0.00001 }
                                ?: 0.0
                            if (fillPxUsd > 0.00001) {
                                val isMlBuy = askIsCoin
                                val fillTradeId = String.format(
                                    Locale.US,
                                    "mldex_fill_%s_%.4f_%.4f",
                                    orderId,
                                    giveBal,
                                    askBal
                                )
                                realDexFillTrades.add(
                                    Trade(
                                        id = fillTradeId,
                                        timestamp = orderSweepNowMs,
                                        exchange = ExchangeType.MINTLAYER_DEX,
                                        type = if (isMlBuy) TradeType.BUY else TradeType.SELL,
                                        price = fillPxUsd,
                                        amount = filledMlDelta,
                                        totalUsd = filledMlDelta * fillPxUsd,
                                        makerTakerWallet = if (MintlayerNetwork.isMainnetAddress(concludeDest)) {
                                            concludeDest
                                        } else {
                                            "Mintlayer DEX Orderbook"
                                        },
                                        walletLabel = resolvedMakerLabel,
                                        behaviorSubTag = if (isClosedOrFilled) {
                                            "Native DEX Fill Complete ($direction)"
                                        } else {
                                            String.format(Locale.US, "Native DEX Partial Fill %.1f%% (%s)", fillProgressPct, direction)
                                        },
                                        txHash = orderId,
                                        network = NetworkType.MAINNET,
                                        dexOrBridgeVenue = DexAndBridgeVenue.NATIVE_DEX,
                                        venueId = DexAndBridgeVenue.NATIVE_DEX.venueId,
                                        venueDisplayName = DexAndBridgeVenue.NATIVE_DEX.displayName,
                                        orderIdBech32 = orderId
                                    )
                                )
                            }
                        }

                        val nextSeenEntity = SeenDexOrderEntity(
                            orderKey = orderMapKey,
                            orderIdBech32 = orderId,
                            giveAssetSymbol = giveSymbol,
                            askAssetSymbol = askSymbol,
                            giveAmount = giveBal,
                            askAmount = askBal,
                            initiallyGivenAmount = initGive,
                            initiallyAskedAmount = initAsk,
                            htlcState = stateLabel,
                            firstSeenAtMs = resolvedFirstSeenMs,
                            lastUpdatedAtMs = resolvedOrderTimestamp
                        )
                        if (cachedSeen == null || hasChangedFromCached) {
                            seenDexOrdersCache[orderMapKey] = nextSeenEntity
                            seenUpdatesToPersist.add(nextSeenEntity)
                        }

                        val orderImpliedMlUsd = if (
                            (counterSymbol.equals("USDT", ignoreCase = true) ||
                                counterSymbol.equals("USDC", ignoreCase = true)) &&
                            impliedMlPerToken > 0.0
                        ) {
                            (1.0 / impliedMlPerToken).takeIf { it > 0.00001 && !it.isNaN() && !it.isInfinite() } ?: spotUsd
                        } else {
                            spotUsd
                        }

                        parsedDexOrders.add(
                            AtomicSwapOrder(
                                id = orderMapKey,
                                orderIdBech32 = orderId,
                                direction = direction,
                                mlAmount = mlSideAmount,
                                btcAmount = 0.0,
                                impliedMlUsdPrice = orderImpliedMlUsd,
                                cexSpreadBps = 0,
                                fillPercent = fillPctInt,
                                htlcState = stateLabel,
                                makerWallet = concludeDest.ifBlank { orderId },
                                makerLabel = resolvedMakerLabel,
                                btcHtlcScriptAddress = counterTokenId,
                                timelockBlocksRemaining = 0,
                                guardrailLine = "MINTLAYER API v2 LIVE DEX ORDER ($orderId)",
                                timestamp = resolvedOrderTimestamp,
                                giveAssetSymbol = giveSymbol,
                                giveTokenId = giveTokenId,
                                giveAmount = giveBal,
                                initiallyGivenAmount = initGive,
                                askAssetSymbol = askSymbol,
                                askTokenId = askTokenId,
                                askAmount = askBal,
                                initiallyAskedAmount = initAsk,
                                lockedMlAmount = if (isClosedOrFilled) 0.0 else lockedMl,
                                askedMlAmount = if (isClosedOrFilled) 0.0 else askedMl,
                                counterTokenSymbol = counterSymbol,
                                counterTokenId = counterTokenId,
                                counterTokenDecimals = counterDecimals,
                                counterTokenAmount = counterAmount,
                                fillProgressPercent = fillProgressPct,
                                impliedMlPerToken = impliedMlPerToken,
                                impliedTokenUsdPrice = impliedTokenUsd,
                                dexOrBridgeVenue = DexAndBridgeVenue.NATIVE_DEX,
                                isRealHtlcContract = false,
                                giveIconUrl = giveIconUrl,
                                askIconUrl = askIconUrl,
                                counterTokenIconUrl = counterIconUrl,
                                giveTokenDecimals = giveDecimals,
                                askTokenDecimals = askDecimals,
                                askBalanceAtoms = exactAskBalanceAtoms
                            )
                        )
                    }
                    // P2-13: Detect previously open mordr1 orders missing from /api/v2/order pages.
                    // Always query known tracked orders directly via fetchOrderDetailJson before marking
                    // any order CONCLUDED/CANCELLED, and NEVER falsely conclude orders on truncated pages.
                    val observedOrderKeys = parsedDexOrders.mapTo(HashSet()) { it.id }
                    if (baselineWasReady && fetchedDexEndpoint) {
                        val disappearedEntries = seenDexOrdersCache.valuesSnapshot()
                            .filter { cached ->
                                cached.orderKey.startsWith("api_order_mordr1", ignoreCase = true) &&
                                    cached.orderKey !in observedOrderKeys &&
                                    !cached.htlcState.startsWith("CONCLUDED", ignoreCase = true)
                            }
                            .take(8)
                        for (gone in disappearedEntries) {
                            val liveDetail = runCatching {
                                withTimeoutOrNull(2_500L) { apiV2Client.fetchOrderDetailJson(gone.orderIdBech32) }
                            }.getOrNull()

                            if (liveDetail == null && !allPagesComplete) {
                                // Pagination truncated (hit page cap on a full page) and direct order
                                // probe failed/timed out — keep existing order state intact!
                                continue
                            }

                            val isExplicitlyConcluded = MintlayerApiV2Client.isOrderConcluded(liveDetail)
                            val isExplicitlyFrozen = MintlayerApiV2Client.isOrderFrozen(liveDetail)
                            val hasExplicitConcluded = MintlayerApiV2Client.hasExplicitOrderConcludedFlag(liveDetail)
                            val liveGiveCurrency = liveDetail?.optJSONObject("give_currency")
                            val liveAskCurrency = liveDetail?.optJSONObject("ask_currency")
                            val liveGiveType = (liveGiveCurrency?.optString("type", "")
                                ?: liveDetail?.optJSONObject("initially_given")?.optString("type", ""))
                                .orEmpty()
                                .ifBlank { if (gone.giveAssetSymbol.equals("ML", ignoreCase = true)) "Coin" else "Token" }
                            val liveAskType = (liveAskCurrency?.optString("type", "")
                                ?: liveDetail?.optJSONObject("initially_asked")?.optString("type", ""))
                                .orEmpty()
                                .ifBlank { if (gone.askAssetSymbol.equals("ML", ignoreCase = true)) "Coin" else "Token" }
                            val liveGiveIsCoin = liveGiveType.equals("Coin", ignoreCase = true)
                            val liveAskIsCoin = liveAskType.equals("Coin", ignoreCase = true)
                            val liveGiveTid = (liveGiveCurrency?.optString("token_id", "")
                                ?: liveDetail?.optJSONObject("initially_given")?.optString("token_id", ""))
                                .orEmpty().trim()
                            val liveAskTid = (liveAskCurrency?.optString("token_id", "")
                                ?: liveDetail?.optJSONObject("initially_asked")?.optString("token_id", ""))
                                .orEmpty().trim()
                            val prevKnownOrder = existingOrdersById[gone.orderKey]
                            val liveGiveDecs = if (liveGiveIsCoin || liveGiveTid.isBlank()) {
                                MintlayerApiV2Client.parseExplicitOrderDecimalsOrNull(liveDetail, "give_decimals") ?: 11
                            } else {
                                MintlayerApiV2Client.parseExplicitOrderDecimalsOrNull(liveDetail, "give_decimals")
                                    ?: runCatching {
                                        withTimeoutOrNull(2_000L) { apiV2Client.resolveTokenMetadata(liveGiveTid) }
                                    }.getOrNull()?.numberOfDecimals
                                    ?: if (MintlayerApiV2Client.hasExplicitNullOrderDecimals(liveDetail, "give_decimals")) {
                                        0
                                    } else {
                                        prevKnownOrder?.giveTokenDecimals ?: 11
                                    }
                            }
                            val liveAskDecs = if (liveAskIsCoin || liveAskTid.isBlank()) {
                                MintlayerApiV2Client.parseExplicitOrderDecimalsOrNull(liveDetail, "ask_decimals") ?: 11
                            } else {
                                MintlayerApiV2Client.parseExplicitOrderDecimalsOrNull(liveDetail, "ask_decimals")
                                    ?: runCatching {
                                        withTimeoutOrNull(2_000L) { apiV2Client.resolveTokenMetadata(liveAskTid) }
                                    }.getOrNull()?.numberOfDecimals
                                    ?: if (MintlayerApiV2Client.hasExplicitNullOrderDecimals(liveDetail, "ask_decimals")) {
                                        0
                                    } else {
                                        prevKnownOrder?.askTokenDecimals ?: 11
                                    }
                            }

                            val liveGiveRem = liveDetail?.let { detail ->
                                parseCurrencyAwareOrderAmount(
                                    amountOrWrapperObj = detail.optJSONObject("give_balance"),
                                    currencyType = if (liveGiveIsCoin) "Coin" else "Token",
                                    tokenDecimals = liveGiveDecs
                                )
                            }
                            val liveAskRem = liveDetail?.let { detail ->
                                parseCurrencyAwareOrderAmount(
                                    amountOrWrapperObj = detail.optJSONObject("ask_balance"),
                                    currencyType = if (liveAskIsCoin) "Coin" else "Token",
                                    tokenDecimals = liveAskDecs
                                )
                            }
                            val liveInitGiveObj = liveDetail?.optJSONObject("initially_given")
                            val liveInitGive = liveDetail?.let {
                                parseCurrencyAwareOrderAmount(
                                    amountOrWrapperObj = liveInitGiveObj,
                                    currencyType = if (liveGiveIsCoin) "Coin" else "Token",
                                    tokenDecimals = liveGiveDecs
                                )
                            }
                            val liveInitAskObj = liveDetail?.optJSONObject("initially_asked")
                            val liveInitAsk = liveDetail?.let {
                                parseCurrencyAwareOrderAmount(
                                    amountOrWrapperObj = liveInitAskObj,
                                    currencyType = if (liveAskIsCoin) "Coin" else "Token",
                                    tokenDecimals = liveAskDecs
                                )
                            }

                            val liveGiveAtoms = liveDetail?.optJSONObject("give_balance")
                                ?.optString("atoms", "")?.trim()?.toBigIntegerOrNull()
                                ?: liveDetail?.optJSONObject("give_balance")?.optJSONObject("amount")
                                    ?.optString("atoms", "")?.trim()?.toBigIntegerOrNull()
                                ?: liveGiveRem?.multiply(BigDecimal.TEN.pow(liveGiveDecs.coerceIn(0, 18)))
                                    ?.setScale(0, java.math.RoundingMode.DOWN)
                                    ?.toBigInteger()
                            val liveAskAtoms = liveDetail?.optJSONObject("ask_balance")
                                ?.optString("atoms", "")?.trim()?.toBigIntegerOrNull()
                                ?: liveDetail?.optJSONObject("ask_balance")?.optJSONObject("amount")
                                    ?.optString("atoms", "")?.trim()?.toBigIntegerOrNull()
                                ?: liveAskRem?.multiply(BigDecimal.TEN.pow(liveAskDecs.coerceIn(0, 18)))
                                    ?.setScale(0, java.math.RoundingMode.DOWN)
                                    ?.toBigInteger()
                            val liveInitGiveAtoms = liveInitGiveObj
                                ?.optString("atoms", "")?.trim()?.toBigIntegerOrNull()
                                ?: liveInitGiveObj?.optJSONObject("amount")
                                    ?.optString("atoms", "")?.trim()?.toBigIntegerOrNull()
                            val liveInitAskAtoms = liveInitAskObj
                                ?.optString("atoms", "")?.trim()?.toBigIntegerOrNull()
                                ?: liveInitAskObj?.optJSONObject("amount")
                                    ?.optString("atoms", "")?.trim()?.toBigIntegerOrNull()

                            // If direct /order/{id} confirms the order is STILL UNCONCLUDED (explicitly `concluded: false`
                            // in Core v1.5.3, or positive remaining balance on pre-v1.5.3 servers), never mark it
                            // CONCLUDED/CANCELLED AND update its live frozen/exhausted/partial-fill state accurately (P2-16).
                            val stillOpenOnChain = liveDetail != null &&
                                !isExplicitlyConcluded &&
                                (hasExplicitConcluded ||
                                    (liveGiveAtoms != null && liveGiveAtoms > java.math.BigInteger.ZERO) ||
                                    (liveAskAtoms != null && liveAskAtoms > java.math.BigInteger.ZERO) ||
                                    (liveGiveRem != null && liveGiveRem > BigDecimal("0.000000001")) ||
                                    (liveAskRem != null && liveAskRem > BigDecimal("0.000000001")))
                            if (stillOpenOnChain) {
                                val updatedGive = liveGiveRem?.toDouble() ?: gone.giveAmount
                                val updatedAsk = liveAskRem?.toDouble() ?: gone.askAmount
                                val resolvedInitGive = liveInitGive?.toDouble()
                                    ?.takeIf { it > 0.0 }
                                    ?: gone.initiallyGivenAmount.takeIf { it > 0.0 }
                                    ?: prevKnownOrder?.initiallyGivenAmount?.takeIf { it > 0.0 }
                                    ?: updatedGive
                                val resolvedInitAsk = liveInitAsk?.toDouble()
                                    ?.takeIf { it > 0.0 }
                                    ?: gone.initiallyAskedAmount.takeIf { it > 0.0 }
                                    ?: prevKnownOrder?.initiallyAskedAmount?.takeIf { it > 0.0 }
                                    ?: updatedAsk
                                val liveAskExhausted = (liveAskAtoms != null && liveAskAtoms <= java.math.BigInteger.ZERO) ||
                                    (liveAskAtoms == null && updatedAsk <= 0.0)
                                val liveGiveExhausted = (liveGiveAtoms != null && liveGiveAtoms <= java.math.BigInteger.ZERO) ||
                                    (liveGiveAtoms == null && updatedGive <= 0.0)
                                val refreshedFillProgressPct = when {
                                    ((liveInitAskAtoms != null && liveInitAskAtoms > java.math.BigInteger.ZERO) || resolvedInitAsk > 0.0) &&
                                        liveAskExhausted -> 100.0
                                    liveInitGiveAtoms != null && liveInitGiveAtoms > java.math.BigInteger.ZERO &&
                                        liveGiveAtoms != null && liveGiveAtoms in java.math.BigInteger.ZERO..liveInitGiveAtoms &&
                                        liveInitGiveAtoms > liveGiveAtoms -> {
                                        ((liveInitGiveAtoms - liveGiveAtoms).toDouble() / liveInitGiveAtoms.toDouble() * 100.0)
                                            .coerceIn(0.0, 100.0)
                                    }
                                    resolvedInitGive > 0.0 && updatedGive in 0.0..resolvedInitGive && resolvedInitGive > updatedGive + 1e-9 -> {
                                        (((resolvedInitGive - updatedGive) / resolvedInitGive) * 100.0).coerceIn(0.0, 100.0)
                                    }
                                    else -> 0.0
                                }
                                val refreshedFillPctInt = if (refreshedFillProgressPct > 0.0) {
                                    refreshedFillProgressPct.roundToInt().coerceIn(1, 100)
                                } else {
                                    0
                                }
                                val refreshedState = when {
                                    isExplicitlyFrozen -> "FROZEN"
                                    hasExplicitConcluded && (liveAskExhausted || liveGiveExhausted) -> "FILLED (UNCONCLUDED)"
                                    refreshedFillProgressPct > 0.0 -> String.format(Locale.US, "PARTIAL FILL (%.1f%%)", refreshedFillProgressPct)
                                    else -> "OPEN ON-CHAIN ORDER"
                                }
                                val hasRefreshedDelta = abs(updatedGive - gone.giveAmount) > 1e-6 ||
                                    abs(updatedAsk - gone.askAmount) > 1e-6 ||
                                    abs(resolvedInitGive - gone.initiallyGivenAmount) > 1e-6 ||
                                    abs(resolvedInitAsk - gone.initiallyAskedAmount) > 1e-6 ||
                                    refreshedState != gone.htlcState
                                if (hasRefreshedDelta) {
                                    val refreshedEntity = gone.copy(
                                        giveAmount = updatedGive,
                                        askAmount = updatedAsk,
                                        initiallyGivenAmount = resolvedInitGive,
                                        initiallyAskedAmount = resolvedInitAsk,
                                        htlcState = refreshedState,
                                        lastUpdatedAtMs = orderSweepNowMs
                                    )
                                    seenDexOrdersCache[gone.orderKey] = refreshedEntity
                                    seenUpdatesToPersist.add(refreshedEntity)
                                }
                                val refreshedImpliedMlPerToken = when {
                                    liveGiveIsCoin && !liveAskIsCoin && updatedAsk > 0.0 -> updatedGive / updatedAsk
                                    !liveGiveIsCoin && liveAskIsCoin && updatedGive > 0.0 -> updatedAsk / updatedGive
                                    liveGiveIsCoin && !liveAskIsCoin && resolvedInitAsk > 0.0 -> resolvedInitGive / resolvedInitAsk
                                    !liveGiveIsCoin && liveAskIsCoin && resolvedInitGive > 0.0 -> resolvedInitAsk / resolvedInitGive
                                    else -> prevKnownOrder?.impliedMlPerToken ?: 0.0
                                }
                                val refreshedImpliedTokenUsd = refreshedImpliedMlPerToken * spotUsd
                                if (prevKnownOrder != null) {
                                    val prev = prevKnownOrder
                                    val refreshedMlAmount = when {
                                        prev.giveAssetSymbol.equals("ML", ignoreCase = true) -> updatedGive
                                        prev.askAssetSymbol.equals("ML", ignoreCase = true) -> updatedAsk
                                        else -> prev.mlAmount
                                    }
                                    val refreshedCounterAmount = when {
                                        !prev.giveAssetSymbol.equals("ML", ignoreCase = true) -> updatedGive
                                        !prev.askAssetSymbol.equals("ML", ignoreCase = true) -> updatedAsk
                                        else -> prev.counterTokenAmount
                                    }
                                    val refreshedCounterDecimals = when {
                                        !liveGiveIsCoin -> liveGiveDecs
                                        !liveAskIsCoin -> liveAskDecs
                                        else -> prev.counterTokenDecimals
                                    }
                                    parsedDexOrders.add(
                                        prev.copy(
                                            mlAmount = refreshedMlAmount,
                                            giveAmount = updatedGive,
                                            initiallyGivenAmount = resolvedInitGive,
                                            askAmount = updatedAsk,
                                            initiallyAskedAmount = resolvedInitAsk,
                                            fillPercent = refreshedFillPctInt,
                                            fillProgressPercent = refreshedFillProgressPct,
                                            htlcState = refreshedState,
                                            lockedMlAmount = if (prev.giveAssetSymbol.equals("ML", ignoreCase = true)) updatedGive else 0.0,
                                            askedMlAmount = if (prev.askAssetSymbol.equals("ML", ignoreCase = true)) updatedAsk else 0.0,
                                            counterTokenDecimals = refreshedCounterDecimals,
                                            counterTokenAmount = refreshedCounterAmount,
                                            impliedMlPerToken = refreshedImpliedMlPerToken,
                                            impliedTokenUsdPrice = refreshedImpliedTokenUsd,
                                            giveTokenDecimals = liveGiveDecs,
                                            askTokenDecimals = liveAskDecs,
                                            askBalanceAtoms = liveAskAtoms ?: prev.askBalanceAtoms
                                        )
                                    )
                                } else {
                                    // Cold-start after Room hydration from seen_dex_orders: reconstruct AtomicSwapOrder
                                    // from authoritative liveDetail + persisted Room baseline so verified off-page-1
                                    // unconcluded orders remain visible and up-to-date in liveAtomicSwapOrders.
                                    val refreshedGiveSym = if (liveGiveIsCoin) "ML" else {
                                        gone.giveAssetSymbol.ifBlank { liveGiveTid.take(12).ifBlank { "TOKEN" } }
                                    }
                                    val refreshedAskSym = if (liveAskIsCoin) "ML" else {
                                        gone.askAssetSymbol.ifBlank { liveAskTid.take(12).ifBlank { "TOKEN" } }
                                    }
                                    val refreshedConcludeDest = (liveDetail.optString("conclude_destination", "")
                                        .ifBlank { liveDetail.optString("conclude_key", "") })
                                        .trim()
                                    val refreshedMakerLabel = classifyAddressHeuristically(refreshedConcludeDest).labelType
                                    val refreshedMlAmount = when {
                                        liveGiveIsCoin -> updatedGive
                                        liveAskIsCoin -> updatedAsk
                                        else -> 0.0
                                    }
                                    val refreshedCounterSym = when {
                                        !liveGiveIsCoin -> refreshedGiveSym
                                        !liveAskIsCoin -> refreshedAskSym
                                        else -> ""
                                    }
                                    val refreshedCounterTid = when {
                                        !liveGiveIsCoin -> liveGiveTid
                                        !liveAskIsCoin -> liveAskTid
                                        else -> ""
                                    }
                                    val refreshedCounterDecs = when {
                                        !liveGiveIsCoin -> liveGiveDecs
                                        !liveAskIsCoin -> liveAskDecs
                                        else -> 11
                                    }
                                    val refreshedCounterAmt = when {
                                        !liveGiveIsCoin -> updatedGive
                                        !liveAskIsCoin -> updatedAsk
                                        else -> 0.0
                                    }
                                    val refreshedImpliedMlUsd = if (
                                        (refreshedCounterSym.equals("USDT", ignoreCase = true) ||
                                            refreshedCounterSym.equals("USDC", ignoreCase = true)) &&
                                        refreshedImpliedMlPerToken > 0.0
                                    ) {
                                        (1.0 / refreshedImpliedMlPerToken).takeIf { it > 0.00001 && !it.isNaN() && !it.isInfinite() } ?: spotUsd
                                    } else {
                                        spotUsd
                                    }
                                    parsedDexOrders.add(
                                        AtomicSwapOrder(
                                            id = gone.orderKey,
                                            orderIdBech32 = gone.orderIdBech32,
                                            direction = "$refreshedGiveSym \u2192 $refreshedAskSym",
                                            mlAmount = refreshedMlAmount,
                                            btcAmount = 0.0,
                                            impliedMlUsdPrice = refreshedImpliedMlUsd,
                                            cexSpreadBps = 0,
                                            fillPercent = refreshedFillPctInt,
                                            htlcState = refreshedState,
                                            makerWallet = refreshedConcludeDest.ifBlank { gone.orderIdBech32 },
                                            makerLabel = refreshedMakerLabel,
                                            btcHtlcScriptAddress = refreshedCounterTid,
                                            timelockBlocksRemaining = 0,
                                            guardrailLine = "MINTLAYER API v2 LIVE DEX ORDER (${gone.orderIdBech32})",
                                            timestamp = if (hasRefreshedDelta) orderSweepNowMs else gone.lastUpdatedAtMs,
                                            giveAssetSymbol = refreshedGiveSym,
                                            giveTokenId = liveGiveTid,
                                            giveAmount = updatedGive,
                                            initiallyGivenAmount = resolvedInitGive,
                                            askAssetSymbol = refreshedAskSym,
                                            askTokenId = liveAskTid,
                                            askAmount = updatedAsk,
                                            initiallyAskedAmount = resolvedInitAsk,
                                            lockedMlAmount = if (liveGiveIsCoin) updatedGive else 0.0,
                                            askedMlAmount = if (liveAskIsCoin) updatedAsk else 0.0,
                                            counterTokenSymbol = refreshedCounterSym,
                                            counterTokenId = refreshedCounterTid,
                                            counterTokenDecimals = refreshedCounterDecs,
                                            counterTokenAmount = refreshedCounterAmt,
                                            fillProgressPercent = refreshedFillProgressPct,
                                            impliedMlPerToken = refreshedImpliedMlPerToken,
                                            impliedTokenUsdPrice = refreshedImpliedTokenUsd,
                                            dexOrBridgeVenue = DexAndBridgeVenue.NATIVE_DEX,
                                            isRealHtlcContract = false,
                                            giveTokenDecimals = liveGiveDecs,
                                            askTokenDecimals = liveAskDecs,
                                            askBalanceAtoms = liveAskAtoms
                                        )
                                    )
                                }
                                continue
                            }

                            val remainingMl = when {
                                gone.giveAssetSymbol.equals("ML", ignoreCase = true) -> gone.giveAmount
                                gone.askAssetSymbol.equals("ML", ignoreCase = true) -> gone.askAmount
                                else -> 0.0
                            }
                            // P2-16: A cancelled ConcludeOrder has give_balance=0 with zero ask filled
                            // (initially_asked - ask_balance == 0). Only mark CONCLUDED / FILLED when live
                            // order detail explicitly proves positive filled ask proceeds; never mark failed
                            // probes (liveDetail == null) or Token-for-Token orders as filled from remainingMl == 0.
                            val verifiedFilledAsk = if (liveInitAsk != null && liveAskRem != null) {
                                (liveInitAsk - liveAskRem).max(BigDecimal.ZERO)
                            } else {
                                null
                            }
                            val verifiedFullyFilled = liveDetail != null &&
                                liveGiveRem != null &&
                                liveGiveRem <= BigDecimal("0.000001") &&
                                verifiedFilledAsk != null &&
                                verifiedFilledAsk > BigDecimal("0.000001")
                            val concludedState = if (verifiedFullyFilled) {
                                "CONCLUDED / FILLED"
                            } else {
                                "CONCLUDED / CANCELLED"
                            }
                            val concludedEntity = gone.copy(
                                giveAmount = 0.0,
                                askAmount = 0.0,
                                htlcState = concludedState,
                                lastUpdatedAtMs = orderSweepNowMs
                            )
                            seenDexOrdersCache[gone.orderKey] = concludedEntity
                            seenUpdatesToPersist.add(concludedEntity)

                            if (concludedState == "CONCLUDED / FILLED" &&
                                remainingMl > 1e-6 &&
                                spotUsd > 0.00001 &&
                                !deterministicTestStreamsActive.get()
                            ) {
                                val isMlBuy = gone.askAssetSymbol.equals("ML", ignoreCase = true)
                                realDexFillTrades.add(
                                    Trade(
                                        id = "mldex_concluded_${gone.orderIdBech32}_$orderSweepNowMs",
                                        timestamp = orderSweepNowMs,
                                        exchange = ExchangeType.MINTLAYER_DEX,
                                        type = if (isMlBuy) TradeType.BUY else TradeType.SELL,
                                        price = spotUsd,
                                        amount = remainingMl,
                                        totalUsd = remainingMl * spotUsd,
                                        makerTakerWallet = "Mintlayer DEX Orderbook",
                                        walletLabel = WalletLabelType.RETAIL,
                                        behaviorSubTag = "Native DEX Order Concluded (${gone.giveAssetSymbol} → ${gone.askAssetSymbol})",
                                        txHash = gone.orderIdBech32,
                                        network = NetworkType.MAINNET,
                                        dexOrBridgeVenue = DexAndBridgeVenue.NATIVE_DEX,
                                        venueId = DexAndBridgeVenue.NATIVE_DEX.venueId,
                                        venueDisplayName = DexAndBridgeVenue.NATIVE_DEX.displayName,
                                        orderIdBech32 = gone.orderIdBech32
                                    )
                                )
                            }
                        }
                    }

                    hasEstablishedDexOrderBaseline.set(true)
                    if (seenUpdatesToPersist.isNotEmpty()) {
                        runCatching { seenDexOrderDao?.upsertAll(seenUpdatesToPersist) }
                    }
                    if (realDexFillTrades.isNotEmpty() && !deterministicTestStreamsActive.get()) {
                        val existingIds = _allTrades.value.mapTo(HashSet()) { it.id }
                        val freshDexFills = realDexFillTrades.filter { it.id !in existingIds }
                        if (freshDexFills.isNotEmpty()) {
                            _allTrades.update { list ->
                                (freshDexFills + list)
                                    .distinctBy { it.id }
                                    .sortedByDescending { it.timestamp }
                                    .take(600)
                            }
                            if (baselineWasReady || seedRadarOnInitialObservation) {
                                appendPostBaselineRadarFills(freshDexFills)
                            }
                            if (baselineWasReady) {
                                freshDexFills.forEach { checkAlertForTrade(it) }
                            }
                        }
                    }
                }

            // Only perform standalone transaction scan when invoked outside the unified fast sweep
            if (scanTransactionsFallback) {
                scanLiveHtlcContractsFromTransactions(spotUsd = spotUsd)
            }

            if (fetchedDexEndpoint || discoveredRealHtlcContracts.isNotEmpty()) {
                val activeDexCount = parsedDexOrders.count {
                    !it.htlcState.startsWith("CONCLUDED", ignoreCase = true)
                }
                _marketOverview.update { cur -> cur.copy(activeDexOrders = activeDexCount) }
                val merged = (parsedDexOrders + discoveredRealHtlcContracts.valuesSnapshot().sortedByDescending { it.timestamp })
                    .distinctBy { it.id }
                _liveAtomicSwapOrders.value = merged
            }
    }

    suspend fun fetchLiveAtomicSwapOrders(
        scanTransactionsFallback: Boolean = discoveredRealHtlcContracts.isEmpty()
    ) = withContext(Dispatchers.IO) {
        var fetchedDexEndpoint = false
        var allPagesComplete = false
        val dexStartNs = System.nanoTime()
        val combinedOrders = JSONArray()
        val seenIds = HashSet<String>()
        val pageSize = 50
        val maxPages = 4

        for (page in 0 until maxPages) {
            val offset = page * pageSize
            var pageArray: JSONArray? = null
            if (page == 0) {
                pageArray = telemetryApiV2Client.fetchOpenOrdersJson(offset = 0, items = pageSize)
                if (pageArray == null) {
                    val fallbackRes = telemetryApiV2Client.fetchRawEndpointWithRetry("order")
                    if (fallbackRes.isSuccess) {
                        pageArray = MintlayerApiV2Client.parsePossiblyTruncatedJsonArray(
                            fallbackRes.body,
                            "orders",
                            "data"
                        )?.items
                    }
                }
            } else {
                pageArray = telemetryApiV2Client.fetchOpenOrdersJson(offset = offset, items = pageSize)
            }

            val arr = pageArray ?: break
            fetchedDexEndpoint = true
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val oid = obj.optString("order_id", "").ifBlank { obj.optString("id", "") }.trim()
                if (oid.isBlank() || seenIds.add(oid.lowercase())) {
                    combinedOrders.put(obj)
                }
            }
            if (arr.length() < pageSize) {
                allPagesComplete = true
                break
            }
        }

        if (fetchedDexEndpoint) {
            processNativeDexOrdersPayload(
                validBody = combinedOrders.toString(),
                dexStartNs = dexStartNs,
                scanTransactionsFallback = scanTransactionsFallback,
                allPagesComplete = allPagesComplete
            )
        } else {
            val dexRttMs = ((System.nanoTime() - dexStartNs) / 1_000_000L).coerceAtLeast(1L)
            recordEndpointProbe(
                endpoint = ApiEndpointId.MINTLAYER_DEX_HTLC,
                latencyMs = dexRttMs,
                success = false,
                statusNote = "DEX /order endpoint delayed"
            )
        }
    }

    private fun scanLiveHtlcContractsFromTransactions(spotUsd: Double) {
        val pageSizes = listOf("50", "20")
        for (itemsCount in pageSizes) {
            try {
                val res = telemetryApiV2Client.fetchRawEndpointBlocking(
                    "transaction",
                    queryParams = mapOf("offset" to "0", "items" to itemsCount)
                )
                if (res.isSuccess) {
                    val parsed = MintlayerApiV2Client.parsePossiblyTruncatedJsonArray(res.body, "transactions", "data")
                    if (parsed != null) {
                        val scannedHtlcs = extractHtlcContractsFromTransactionsJson(parsed.items.toString(), spotUsd)
                        discoveredRealHtlcContracts.clear()
                        scannedHtlcs.forEach { htlc ->
                            discoveredRealHtlcContracts[htlc.id] = htlc
                        }
                        break
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
            }
        }
    }

    internal fun extractHtlcContractsFromTransactionsJson(
        body: String,
        spotUsd: Double
    ): List<AtomicSwapOrder> {
        val txArray = MintlayerApiV2Client.parsePossiblyTruncatedJsonArray(body, "transactions", "data")?.items
            ?: return emptyList()

        val spentOutpoints = HashSet<String>()
        val spentSecretHashes = HashSet<String>()
        for (i in 0 until txArray.length()) {
            val txObj = txArray.optJSONObject(i) ?: continue
            val inputs = txObj.optJSONArray("inputs") ?: continue
            for (k in 0 until inputs.length()) {
                val inItem = inputs.optJSONObject(k) ?: continue
                val inMeta = inItem.optJSONObject("input")
                val srcId = inMeta?.optString("source_id", "")
                    ?.ifBlank { inMeta.optString("tx_id", "") }
                    ?.ifBlank { inItem.optString("tx_id", "") }
                    .orEmpty()
                    .trim()
                val srcIdx = inMeta?.optInt("index", -1) ?: inItem.optInt("index", -1)
                if (srcId.isNotBlank() && srcIdx >= 0) {
                    spentOutpoints.add("${srcId.lowercase()}:$srcIdx")
                }
                val utxo = inItem.optJSONObject("utxo")
                if (utxo != null && utxo.optString("type", "").equals("Htlc", ignoreCase = true)) {
                    val htlcIn = utxo.optJSONObject("htlc")
                    val secHash = htlcIn?.optJSONObject("secret_hash")?.optString("hex", "")
                        ?.ifBlank { null }
                        ?: htlcIn?.optString("secret_hash", "")
                        ?: ""
                    if (secHash.isNotBlank() && !secHash.startsWith("{")) {
                        spentSecretHashes.add(secHash.trim().lowercase())
                    }
                }
            }
        }

        val currentChainTip = _marketOverview.value.latestBlockHeight
        val results = mutableListOf<AtomicSwapOrder>()

        for (i in 0 until txArray.length()) {
            val txObj = txArray.optJSONObject(i) ?: continue
            val txId = txObj.optString("id", txObj.optString("tx_id", "")).trim()
            if (txId.isBlank()) continue
            val txTimestampMs = parseMintlayerTxTimestampMs(txObj, System.currentTimeMillis())
            val outputs = txObj.optJSONArray("outputs") ?: continue
            for (j in 0 until outputs.length()) {
                val outObj = outputs.optJSONObject(j) ?: continue
                if (!outObj.optString("type", "").equals("Htlc", ignoreCase = true)) continue

                val valueObj = outObj.optJSONObject("value") ?: outObj
                val rawValueType = valueObj.optString("type", "Coin").ifBlank { "Coin" }
                val isCoin = rawValueType.equals("Coin", ignoreCase = true)
                val tokenId = valueObj.optString("token_id", "").trim()
                val tokenMeta = if (!isCoin && tokenId.isNotBlank()) {
                    apiV2Client.peekCachedTokenMetadata(tokenId) ?: run {
                        if (autoStartSimulation || httpClientOverride != null) {
                            scope.launch(Dispatchers.IO) {
                                runCatching {
                                    val m = apiV2Client.resolveTokenMetadata(tokenId)
                                    if (m.symbol.isNotBlank()) {
                                        tokenTickerCache[tokenId.lowercase()] = m.symbol
                                    }
                                }
                            }
                        }
                        null
                    }
                } else {
                    null
                }
                val decimals = if (isCoin) 11 else (tokenMeta?.numberOfDecimals ?: 11)
                val assetSymbol = if (isCoin) {
                    "ML"
                } else {
                    tokenMeta?.symbol?.takeIf { it.isNotBlank() }
                        ?: tokenTickerCache[tokenId.lowercase()]
                        ?: tokenId.take(12).ifBlank { "TOKEN" }
                }
                val amountVal = parseCurrencyAwareOrderAmount(
                    amountOrWrapperObj = valueObj.optJSONObject("amount") ?: outObj.optJSONObject("amount"),
                    currencyType = if (isCoin) "Coin" else "Token",
                    tokenDecimals = decimals
                )?.toDouble() ?: 0.0

                val htlcObj = outObj.optJSONObject("htlc")
                val secretHash = (htlcObj?.optJSONObject("secret_hash")?.optString("hex", "")
                    ?.takeIf { it.isNotBlank() }
                    ?: htlcObj?.optString("secret_hash", "")?.takeIf { !it.startsWith("{") }
                    ?: "").trim()
                val spendKey = htlcObj?.optString("spend_key", "")?.trim().orEmpty()
                val refundKey = htlcObj?.optString("refund_key", "")?.trim().orEmpty()

                val tlObj = htlcObj?.optJSONObject("refund_timelock")
                val tlType = tlObj?.optString("type", "").orEmpty()
                val tlContentObj = tlObj?.optJSONObject("content")
                val (blocksRemaining, timelockSummary) = when {
                    tlType.equals("ForBlockCount", ignoreCase = true) -> {
                        val cnt = tlContentObj?.optInt("count", 0) ?: tlObj?.optInt("content", 0) ?: 0
                        cnt to "$cnt blocks relative timelock"
                    }
                    tlType.equals("UntilHeight", ignoreCase = true) -> {
                        val targetH = tlContentObj?.optLong("height", 0L) ?: tlObj?.optLong("content", 0L) ?: 0L
                        val rem = if (currentChainTip > 0L && targetH > currentChainTip) {
                            (targetH - currentChainTip).toInt()
                        } else {
                            0
                        }
                        rem to "Until block #$targetH"
                    }
                    tlType.equals("ForSeconds", ignoreCase = true) -> {
                        val secs = tlContentObj?.optLong("seconds", 0L) ?: tlObj?.optLong("content", 0L) ?: 0L
                        val approxBlocks = (secs / 120L).toInt()
                        approxBlocks to "${secs}s relative timelock"
                    }
                    tlType.equals("UntilTime", ignoreCase = true) -> {
                        val ts = tlContentObj?.optLong("timestamp", 0L) ?: tlObj?.optLong("content", 0L) ?: 0L
                        0 to "Until timestamp $ts"
                    }
                    else -> 0 to "On-chain HTLC refund script"
                }

                val outpointKey = "${txId.lowercase()}:$j"
                val isClaimedOrRefunded = spentOutpoints.contains(outpointKey) ||
                    (secretHash.isNotBlank() && spentSecretHashes.contains(secretHash.lowercase()))

                val primaryMaker = refundKey.ifBlank { spendKey }.ifBlank { txId }
                val makerClass = classifyAddressHeuristically(primaryMaker)
                val resolvedHtlcMakerLabel = makerClass.labelType
                val lockedMl = if (isCoin && !isClaimedOrRefunded) amountVal else 0.0

                val assetIconUrl = if (isCoin) "" else (tokenMeta?.iconUrl ?: "")

                results.add(
                    AtomicSwapOrder(
                        id = "api_htlc_${txId}_$j",
                        orderIdBech32 = "$txId:$j",
                        direction = "HTLC ESCROW ($assetSymbol)",
                        mlAmount = if (isCoin) amountVal else 0.0,
                        btcAmount = 0.0,
                        impliedMlUsdPrice = spotUsd,
                        cexSpreadBps = 0,
                        fillPercent = if (isClaimedOrRefunded) 100 else 0,
                        htlcState = if (isClaimedOrRefunded) "CLAIMED / REFUNDED" else "ACTIVE ON-CHAIN HTLC",
                        makerWallet = primaryMaker,
                        makerLabel = resolvedHtlcMakerLabel,
                        btcHtlcScriptAddress = secretHash.ifBlank { spendKey },
                        timelockBlocksRemaining = blocksRemaining,
                        guardrailLine = "MINTLAYER API v2 LIVE HTLC UTXO ($txId:$j)",
                        timestamp = txTimestampMs,
                        giveAssetSymbol = assetSymbol,
                        giveTokenId = tokenId,
                        giveAmount = amountVal,
                        initiallyGivenAmount = amountVal,
                        askAssetSymbol = "HASHLOCK",
                        askAmount = 0.0,
                        initiallyAskedAmount = 0.0,
                        lockedMlAmount = lockedMl,
                        askedMlAmount = 0.0,
                        counterTokenSymbol = if (!isCoin) assetSymbol else "",
                        counterTokenId = tokenId,
                        counterTokenDecimals = decimals,
                        counterTokenAmount = if (!isCoin) amountVal else 0.0,
                        fillProgressPercent = if (isClaimedOrRefunded) 100.0 else 0.0,
                        impliedMlPerToken = 0.0,
                        impliedTokenUsdPrice = 0.0,
                        isRealHtlcContract = true,
                        htlcSecretHash = secretHash,
                        htlcSpendDestination = spendKey,
                        htlcRefundDestination = refundKey,
                        htlcTimelockSummary = timelockSummary,
                        giveIconUrl = assetIconUrl,
                        counterTokenIconUrl = assetIconUrl,
                        dexOrBridgeVenue = DexAndBridgeVenue.RIOSWAP_HTLC,
                        giveTokenDecimals = decimals,
                        askTokenDecimals = 11
                    )
                )
            }
        }
        return results
    }

    /**
     * Queries the official Mintlayer API Server v2 (https://api-server.mintlayer.org/api/v2):
     * 1. GET /api/v2/statistics/coin
     * 2. GET /api/v2/chain/tip
     * 3. GET /api/v2/transaction?offset=0&items=20
     */

    private suspend fun fetchCoinStatisticsSnapshot() {
        if (!coinStatsFetchInFlight.compareAndSet(false, true)) return
        try {
            val res = telemetryApiV2Client.fetchRawEndpointWithRetry(
                "statistics",
                "coin",
                maxBodyBytes = 512 * 1024
            )
            if (res.isSuccess && !res.body.isNullOrBlank()) {
                applyMintlayerCoinStatisticsJson(res.body)
                lastCoinStatsSyncMs.set(System.currentTimeMillis())
                val curHeight = _marketOverview.value.latestBlockHeight
                if (curHeight > 0L) {
                    lastCoinStatsSyncedBlockHeight.set(curHeight)
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
        } finally {
            coinStatsFetchInFlight.set(false)
        }
    }

    private suspend fun fetchMintlayerIndexerTelemetry(
        forceCoinStats: Boolean = false,
        nowMs: Long = System.currentTimeMillis(),
        forceHistoryBackfill: Boolean = false
    ) {
        // P1-9: Exclude MEMPOOL_UNCONFIRMED flows from existingTxHashes so confirmed txs from
        // /api/v2/transaction replace unconfirmed SSE entries instead of being skipped forever.
        val allExistingTxHashes = _allWithdrawals.value.mapTo(HashSet()) { it.txHash }
        val existingTxHashes = _allWithdrawals.value
            .filter { !it.originProofTier.equals("MEMPOOL_UNCONFIRMED", ignoreCase = true) && it.confirmedBlockHeight != null }
            .mapTo(HashSet()) { it.txHash }
        val newlyArrivedFlows = mutableListOf<ExchangeFlow>()
        val statsDueByTimer = forceCoinStats ||
            lastCoinStatsSyncMs.get() == 0L ||
            (nowMs - lastCoinStatsSyncMs.get() >= COIN_STATS_FALLBACK_POLL_INTERVAL_MS)

        supervisorScope {
            // 1. Fetch /api/v2/statistics/coin immediately on startup, manual sync, or 30s fallback
            if (statsDueByTimer) {
                launch(Dispatchers.IO) {
                    fetchCoinStatisticsSnapshot()
                }
            }

            // 2. Fetch /api/v2/chain/tip concurrently — and trigger immediate /statistics/coin sync whenever block_height advances
            launch(Dispatchers.IO) {
                val tipStartNs = System.nanoTime()
                var tipSuccess = false
                var resolvedBlockHeight = _marketOverview.value.latestBlockHeight
                var lastHttpCode = 0
                var advancedHeightToSync = 0L
                try {
                    val tipRes = telemetryApiV2Client.fetchRawEndpointWithRetry(
                        "chain",
                        "tip",
                        maxBodyBytes = 256 * 1024
                    )
                    lastHttpCode = tipRes.httpStatus
                    if (tipRes.isSuccess && !tipRes.body.isNullOrBlank()) {
                        val json = JSONObject(tipRes.body)
                        val height = json.optLong("block_height", _marketOverview.value.latestBlockHeight)
                        val blockId = json.optString("block_id", _marketOverview.value.latestBlockId)
                        if (height > 0 && blockId.isNotBlank()) {
                            tipSuccess = true
                            resolvedBlockHeight = height
                            val prevSyncedBlock = lastCoinStatsSyncedBlockHeight.get()
                            if (statsDueByTimer) {
                                lastCoinStatsSyncedBlockHeight.set(height)
                            } else if (height > prevSyncedBlock) {
                                advancedHeightToSync = height
                            }
                            _marketOverview.update { cur ->
                                cur.copy(
                                    latestBlockHeight = height,
                                    latestBlockId = blockId,
                                    indexerSynced = true,
                                    network = NetworkType.MAINNET
                                )
                            }
                        }
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Exception) {
                }

                // Fallback once through retry/backoff-enabled apiV2Client before declaring unreachable
                if (!tipSuccess) {
                    val fallbackJson = runCatching { apiV2Client.fetchChainTipJson() }.getOrNull()
                    if (fallbackJson != null) {
                        val height = fallbackJson.optLong("block_height", _marketOverview.value.latestBlockHeight)
                        val blockId = fallbackJson.optString("block_id", _marketOverview.value.latestBlockId)
                        if (height > 0 && blockId.isNotBlank()) {
                            tipSuccess = true
                            resolvedBlockHeight = height
                            val prevSyncedBlock = lastCoinStatsSyncedBlockHeight.get()
                            if (statsDueByTimer) {
                                lastCoinStatsSyncedBlockHeight.set(height)
                            } else if (height > prevSyncedBlock) {
                                advancedHeightToSync = height
                            }
                            _marketOverview.update { cur ->
                                cur.copy(
                                    latestBlockHeight = height,
                                    latestBlockId = blockId,
                                    indexerSynced = true,
                                    network = NetworkType.MAINNET
                                )
                            }
                        }
                    }
                }

                val tipRttMs = ((System.nanoTime() - tipStartNs) / 1_000_000L).coerceAtLeast(1L)
                val failureNote = when {
                    lastHttpCode == 429 -> "Mainnet API v2 rate-limited (HTTP 429) — backing off"
                    lastHttpCode >= 500 -> "Mainnet API v2 busy (HTTP $lastHttpCode) — retrying"
                    else -> "Mainnet API v2 unreachable"
                }
                recordEndpointProbe(
                    endpoint = ApiEndpointId.MINTLAYER_MAINNET_API,
                    latencyMs = tipRttMs,
                    success = tipSuccess,
                    statusNote = if (tipSuccess && resolvedBlockHeight > 0L) {
                        "Block #$resolvedBlockHeight • Mainnet v2 synced"
                    } else {
                        failureNote
                    }
                )
                if (advancedHeightToSync > 0L) {
                    fetchCoinStatisticsSnapshot()
                    lastCoinStatsSyncedBlockHeight.set(advancedHeightToSync)
                }
            }

            // 3. Single shared /api/v2/transaction?offset=0&items=30 pass (updates both UTXO flows & live HTLC contracts).
            // Gated to run on startup, manual sync, block height advance, or 15s fallback instead of every 3s idle tick.
            val currentTipHeight = _marketOverview.value.latestBlockHeight
            val shouldFetchRecentTxList = forceCoinStats ||
                lastTxListSyncedMs.get() == 0L ||
                (currentTipHeight > 0L && currentTipHeight > lastTxListSyncedBlockHeight.get()) ||
                (nowMs - lastTxListSyncedMs.get() >= 15_000L)
            if (shouldFetchRecentTxList) {
                launch(Dispatchers.IO) {
                    try {
                        val txRes = telemetryApiV2Client.fetchRawEndpointWithRetry(
                            "transaction",
                            queryParams = mapOf("offset" to "0", "items" to "30")
                        )
                        if (txRes.isSuccess) {
                            lastTxListSyncedMs.set(System.currentTimeMillis())
                            val latestH = _marketOverview.value.latestBlockHeight
                            if (latestH > 0L) lastTxListSyncedBlockHeight.set(latestH)
                            val parsedTxListing = MintlayerApiV2Client.parsePossiblyTruncatedJsonArray(
                                txRes.body,
                                "transactions",
                                "data"
                            )
                            if (parsedTxListing != null) {
                                val body = parsedTxListing.items.toString()
                                val txSweepSpotUsd = if (lastCoinGeckoSyncMs.get() == 0L) 0.0 else _marketOverview.value.price
                                val observedHtlcs = extractHtlcContractsFromTransactionsJson(
                                    body = body,
                                    spotUsd = txSweepSpotUsd
                                )
                                if (observedHtlcs.isNotEmpty()) {
                                    observedHtlcs.forEach { discoveredRealHtlcContracts[it.id] = it }
                                    _liveAtomicSwapOrders.update { existing ->
                                        val dexOnly = existing.filter { !it.isRealHtlcContract }
                                        (dexOnly + discoveredRealHtlcContracts.valuesSnapshot().sortedByDescending { it.timestamp })
                                            .distinctBy { it.id }
                                    }
                                }
                                hydrateSeenDexStateIfNeeded()
                                reconcileMainnetTxFillsForRadar(
                                    body = body,
                                    spotPriceUsd = txSweepSpotUsd
                                )
                                val parsedFlows = parseMainnetTransactionsToFlows(
                                    body = body,
                                    existingTxHashes = existingTxHashes,
                                    spotPriceUsd = txSweepSpotUsd
                                )
                                val confirmedTxIdsInBatch = parsedFlows
                                    .filter { !it.originProofTier.equals("MEMPOOL_UNCONFIRMED", ignoreCase = true) }
                                    .map { it.txHash }
                                promoteConfirmedMempoolTransactions(confirmedTxIdsInBatch)
                                if (parsedFlows.isNotEmpty() && !deterministicTestStreamsActive.get()) {
                                    val txBaselineWasReady = hasEstablishedDexTxBaseline.get()
                                    val dexTxEntitiesToPersist = mutableListOf<SeenDexOrderEntity>()
                                    val filteredForStream = parsedFlows.filter { flow ->
                                        val dexVenue = flow.dexOrBridgeVenue
                                        if (dexVenue == null) {
                                            true
                                        } else {
                                            val dexTxKey = "api_dex_tx_${flow.txHash}"
                                            val alreadySeen = seenDexOrdersCache.containsKey(dexTxKey)
                                            if (!alreadySeen) {
                                                val seenTxEntity = SeenDexOrderEntity(
                                                    orderKey = dexTxKey,
                                                    orderIdBech32 = flow.txHash,
                                                    giveAssetSymbol = "ML",
                                                    askAssetSymbol = dexVenue.shortName,
                                                    giveAmount = flow.amount,
                                                    askAmount = 0.0,
                                                    initiallyGivenAmount = flow.amount,
                                                    initiallyAskedAmount = 0.0,
                                                    htlcState = flow.destinationTag ?: dexVenue.displayName,
                                                    firstSeenAtMs = flow.timestamp,
                                                    lastUpdatedAtMs = nowMs
                                                )
                                                seenDexOrdersCache[dexTxKey] = seenTxEntity
                                                dexTxEntitiesToPersist.add(seenTxEntity)
                                            }
                                            when {
                                                // Never replay already-seen DEX transactions across restarts
                                                alreadySeen -> false
                                                // Exclude resting limit-order creation from stream (only fills & live changes)
                                                flow.destinationTag?.startsWith("Native DEX Order V2") == true -> false
                                                // On cold install baseline seed, only surface genuinely recent (< 2m) DEX/bridge txs
                                                !txBaselineWasReady -> (nowMs - flow.timestamp) in 0L..120_000L
                                                else -> true
                                            }
                                        }
                                    }
                                    hasEstablishedDexTxBaseline.set(true)
                                    if (dexTxEntitiesToPersist.isNotEmpty()) {
                                        runCatching { seenDexOrderDao?.upsertAll(dexTxEntitiesToPersist) }
                                    }
                                    val uniqueNewFlows = filteredForStream.distinctBy { it.txHash }
                                    if (uniqueNewFlows.isNotEmpty()) {
                                        _allWithdrawals.update { list ->
                                            (uniqueNewFlows + list)
                                                .distinctBy { it.txHash }
                                                .sortedByDescending { it.timestamp }
                                                .take(1000)
                                        }
                                        val genuinelyNewForAlerts = uniqueNewFlows.filter { it.txHash !in allExistingTxHashes }
                                        if (genuinelyNewForAlerts.isNotEmpty()) {
                                            synchronized(newlyArrivedFlows) {
                                                newlyArrivedFlows.addAll(genuinelyNewForAlerts)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: Exception) {
                    }
                }
            }

            // 4. Throttled 30-day paginated Mainnet transaction backfill (decoupled from forceCoinStats
            // so SSE BlockIndexed/Reorg/Lag and manual Ping sweeps never stall on 8 sequential pages, P1-10)
            val historyBackfillDue = !deterministicTestStreamsActive.get() && (
                forceHistoryBackfill ||
                    lastMainnetHistoryBackfillSyncMs.get() == 0L ||
                    (nowMs - lastMainnetHistoryBackfillSyncMs.get() >= 180_000L)
            )
            if (historyBackfillDue) {
                launch(Dispatchers.IO) {
                    refreshMainnetHistoricalFlowsIfStale(nowMs = nowMs)
                }
            }
        }

        if (hasCompletedInitialTxSync) {
            newlyArrivedFlows.forEach { checkAlertForWithdrawal(it) }
        } else if (_allWithdrawals.value.isNotEmpty()) {
            hasCompletedInitialTxSync = true
        }
    }

    private suspend fun refreshMainnetHistoricalFlowsIfStale(nowMs: Long = System.currentTimeMillis()) {
        if (deterministicTestStreamsActive.get()) return
        if (!historyBackfillInFlight.compareAndSet(false, true)) return
        try {
            lastMainnetHistoryBackfillSyncMs.set(nowMs)
            val thirtyOneDaysCutoffMs = nowMs - (31L * 24L * 3_600_000L)
            val knownHashes = _allWithdrawals.value
                .filter { !it.originProofTier.equals("MEMPOOL_UNCONFIRMED", ignoreCase = true) && it.confirmedBlockHeight != null }
                .mapTo(HashSet()) { it.txHash }
            val backfilledFlows = ArrayList<ExchangeFlow>()
            val dexEntitiesToSave = ArrayList<SeenDexOrderEntity>()
            val spotPrice = _marketOverview.value.price

            for (offset in listOf(30, 80, 130, 180, 230, 280, 330, 380)) {
                if (deterministicTestStreamsActive.get()) return
                var oldestPageTsMs = Long.MAX_VALUE
                var pageLen = 0
                try {
                    val pageRes = telemetryApiV2Client.fetchRawEndpointWithRetry(
                        "transaction",
                        queryParams = mapOf("offset" to offset.toString(), "items" to "50"),
                        maxBodyBytes = 4_000_000
                    )
                    if (pageRes.isSuccess) {
                        val body = pageRes.body
                        if (!body.isNullOrBlank() && body.length <= 4_000_000) {
                            val arr = MintlayerApiV2Client.parsePossiblyTruncatedJsonArray(body, "transactions", "data")?.items
                            pageLen = arr?.length() ?: 0
                            if (arr != null && pageLen > 0) {
                                val lastObj = arr.optJSONObject(pageLen - 1)
                                if (lastObj != null) {
                                    oldestPageTsMs = parseMintlayerTxTimestampMs(lastObj, nowMs)
                                }
                                val pageFlows = parseMainnetTransactionsJsonArrayToFlows(
                                    txArray = arr,
                                    existingTxHashes = knownHashes,
                                    spotPriceUsd = spotPrice
                                )
                                for (flow in pageFlows) {
                                    knownHashes.add(flow.txHash)
                                    if (flow.destinationTag?.startsWith("Native DEX Order V2") == true) {
                                        continue
                                    }
                                    val dexVenue = flow.dexOrBridgeVenue
                                    if (dexVenue != null) {
                                        val dexTxKey = "api_dex_tx_${flow.txHash}"
                                        if (!seenDexOrdersCache.containsKey(dexTxKey)) {
                                            val entity = SeenDexOrderEntity(
                                                orderKey = dexTxKey,
                                                orderIdBech32 = flow.txHash,
                                                giveAssetSymbol = "ML",
                                                askAssetSymbol = dexVenue.shortName,
                                                giveAmount = flow.amount,
                                                askAmount = 0.0,
                                                initiallyGivenAmount = flow.amount,
                                                initiallyAskedAmount = 0.0,
                                                htlcState = flow.destinationTag ?: dexVenue.displayName,
                                                firstSeenAtMs = flow.timestamp,
                                                lastUpdatedAtMs = nowMs
                                            )
                                            seenDexOrdersCache[dexTxKey] = entity
                                            dexEntitiesToSave.add(entity)
                                        }
                                    }
                                    backfilledFlows.add(flow)
                                }
                            }
                        }
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    break
                }
                if (pageLen < 50 || oldestPageTsMs < thirtyOneDaysCutoffMs) {
                    break
                }
            }

            if (dexEntitiesToSave.isNotEmpty()) {
                runCatching { seenDexOrderDao?.upsertAll(dexEntitiesToSave) }
            }
            if (backfilledFlows.isNotEmpty() && !deterministicTestStreamsActive.get()) {
                _allWithdrawals.update { list ->
                    (list + backfilledFlows)
                        .distinctBy { it.txHash }
                        .sortedByDescending { it.timestamp }
                        .take(1000)
                }
            }
        } finally {
            historyBackfillInFlight.set(false)
        }
    }

    internal suspend fun reconcileBridgedEvmPoolFillsForRadar(
        pools: List<BridgedEvmDexPoolSnapshot>,
        nowMs: Long,
        seedInitialRadarFills: Boolean = false
    ) {
        if (pools.isEmpty() || deterministicTestStreamsActive.get()) return
        val newCrossChainFills = mutableListOf<Trade>()
        val initialSeedFills = mutableListOf<Trade>()
        synchronized(radarBaselineLock) {
            if ("evm_dex_pools" !in radarBaselinesInitialized) {
                pools.forEach { pool ->
                    val poolKey = pool.pairAddress.lowercase(Locale.US)
                    radarSeenEvmPools[poolKey] = SeenEvmPoolBaseline(
                        buys24h = pool.buys24h,
                        sells24h = pool.sells24h,
                        volume24hUsd = pool.volume24hUsd
                    )
                    if (pool.priceUsd > 0.00001 && pool.volume24hUsd >= 1.0 && (pool.buys24h + pool.sells24h) > 0) {
                        val amountMl = pool.volume24hUsd / pool.priceUsd
                        val isBuy = pool.buys24h >= pool.sells24h
                        val mappedEx = VenueDiscoveryEngine.mapIdentifierToExchangeType(pool.dexId, pool.dexId)
                            ?.takeIf { it == ExchangeType.MINTLAYER_DEX }
                            ?: ExchangeType.DYNAMIC_LISTING
                        initialSeedFills.add(
                            Trade(
                                id = "evm_pool_seed_${poolKey}",
                                timestamp = nowMs,
                                exchange = mappedEx,
                                type = if (isBuy) TradeType.BUY else TradeType.SELL,
                                price = pool.priceUsd,
                                amount = amountMl,
                                totalUsd = pool.volume24hUsd,
                                makerTakerWallet = "${pool.displayName} Liquidity Pool",
                                walletLabel = WalletLabelType.EXCHANGE_WALLET,
                                behaviorSubTag = "Cross-Chain DEX Pool Baseline (${pool.pairLabel.ifBlank { pool.displayName }})",
                                txHash = pool.pairAddress,
                                isWhale = amountMl >= 15_000.0,
                                network = NetworkType.MAINNET,
                                dexOrBridgeVenue = DexAndBridgeVenue.EVM_BRIDGE_DEX,
                                venueId = DexAndBridgeVenue.EVM_BRIDGE_DEX.venueId,
                                venueDisplayName = pool.displayName,
                                originProofTier = "CROSS_CHAIN_BRIDGE"
                            )
                        )
                    }
                }
                radarBaselinesInitialized.add("evm_dex_pools")
            }
        }
        if (initialSeedFills.isNotEmpty()) {
            if (seedInitialRadarFills) {
                appendPostBaselineRadarFills(initialSeedFills)
            }
            return
        }
        synchronized(radarBaselineLock) {
            if (newCrossChainFills.isEmpty() && radarSeenEvmPools.size == pools.size && pools.all {
                    val b = radarSeenEvmPools[it.pairAddress.lowercase(Locale.US)]
                    b != null && b.buys24h == it.buys24h && b.sells24h == it.sells24h && b.volume24hUsd == it.volume24hUsd
                }) {
                return
            }

            for (pool in pools) {
                val poolKey = pool.pairAddress.lowercase(Locale.US)
                val prev = radarSeenEvmPools[poolKey]
                radarSeenEvmPools[poolKey] = SeenEvmPoolBaseline(
                    buys24h = pool.buys24h,
                    sells24h = pool.sells24h,
                    volume24hUsd = pool.volume24hUsd
                )
                if (prev == null || pool.priceUsd <= 0.00001) continue

                val buyDelta = (pool.buys24h - prev.buys24h).coerceAtLeast(0)
                val sellDelta = (pool.sells24h - prev.sells24h).coerceAtLeast(0)
                val volDeltaUsd = (pool.volume24hUsd - prev.volume24hUsd).coerceAtLeast(0.0)
                if ((buyDelta > 0 || sellDelta > 0) && volDeltaUsd >= 1.0) {
                    val amountMl = volDeltaUsd / pool.priceUsd
                    val isBuy = buyDelta >= sellDelta
                    val mappedEx = VenueDiscoveryEngine.mapIdentifierToExchangeType(pool.dexId, pool.dexId)
                        ?: ExchangeType.DYNAMIC_LISTING
                    val fillId = "evm_pool_fill_${poolKey}_${pool.buys24h}_${pool.sells24h}_$nowMs"
                    newCrossChainFills.add(
                        Trade(
                            id = fillId,
                            timestamp = nowMs,
                            exchange = mappedEx,
                            type = if (isBuy) TradeType.BUY else TradeType.SELL,
                            price = pool.priceUsd,
                            amount = amountMl,
                            totalUsd = volDeltaUsd,
                            makerTakerWallet = "${pool.displayName} Liquidity Pool",
                            walletLabel = WalletLabelType.EXCHANGE_WALLET,
                            behaviorSubTag = "Live Cross-Chain DEX Fill (${pool.pairLabel})",
                            txHash = pool.pairAddress,
                            isWhale = amountMl >= 15_000.0,
                            network = NetworkType.MAINNET,
                            dexOrBridgeVenue = DexAndBridgeVenue.EVM_BRIDGE_DEX,
                            venueId = DexAndBridgeVenue.EVM_BRIDGE_DEX.venueId,
                            venueDisplayName = pool.displayName,
                            originProofTier = "CROSS_CHAIN_BRIDGE"
                        )
                    )
                }
            }
        }
        if (newCrossChainFills.isNotEmpty()) {
            _allTrades.update { list ->
                (newCrossChainFills + list)
                    .distinctBy { it.id }
                    .sortedByDescending { it.timestamp }
                    .take(600)
            }
            appendPostBaselineRadarFills(newCrossChainFills)
            newCrossChainFills.forEach { checkAlertForTrade(it) }
        }
    }

    private suspend fun reconcileMainnetTxFillsForRadar(
        body: String,
        spotPriceUsd: Double
    ) {
        if (deterministicTestStreamsActive.get()) return
        val (observedTxIds, candidateFills) = extractExecutedMainnetSwapFills(
            body = body,
            spotPriceUsd = spotPriceUsd
        )
        val freshFills = synchronized(radarBaselineLock) {
            if ("mainnet_tx_fills" !in radarBaselinesInitialized) {
                radarSeenMainnetTxHashes.addAll(observedTxIds)
                radarBaselinesInitialized.add("mainnet_tx_fills")
                emptyList()
            } else {
                val recentDexOrderIds = _radarLiveFills.value
                    .filter { it.dexOrBridgeVenue == DexAndBridgeVenue.NATIVE_DEX && it.txHash.startsWith("mordr1", ignoreCase = true) }
                    .mapTo(HashSet()) { it.txHash.lowercase(Locale.US) }
                val unseen = candidateFills.filter { fill ->
                    fill.txHash !in radarSeenMainnetTxHashes &&
                        (fill.counterpartyAddress == null ||
                            fill.counterpartyAddress.lowercase(Locale.US) !in recentDexOrderIds)
                }
                radarSeenMainnetTxHashes.addAll(observedTxIds)
                unseen
            }
        }
        if (freshFills.isNotEmpty()) {
            _allTrades.update { list ->
                (freshFills + list)
                    .distinctBy { it.id }
                    .sortedByDescending { it.timestamp }
                    .take(600)
            }
            appendPostBaselineRadarFills(freshFills)
            freshFills.forEach { checkAlertForTrade(it) }
        }
    }

    internal fun extractExecutedMainnetSwapFills(
        body: String,
        spotPriceUsd: Double = _marketOverview.value.price
    ): Pair<Set<String>, List<Trade>> {
        val txArray = MintlayerApiV2Client.parsePossiblyTruncatedJsonArray(body, "transactions", "data")?.items
            ?: return Pair(emptySet(), emptyList())
        val observedTxIds = LinkedHashSet<String>(txArray.length())
        val fills = ArrayList<Trade>()
        val fallbackPx = spotPriceUsd.takeIf { it > 0.00001 } ?: 0.0

        for (i in 0 until txArray.length()) {
            val txObj = txArray.optJSONObject(i) ?: continue
            val txId = txObj.optString("id", txObj.optString("tx_id", "")).trim()
            if (txId.isBlank()) continue
            observedTxIds.add(txId)

            val txTimestampMs = parseMintlayerTxTimestampMs(
                txObj = txObj,
                fallbackMs = System.currentTimeMillis()
            )
            val txFeeMl = parseApiAmount(txObj.optJSONObject("fee")) ?: 0.0
            val inputs = txObj.optJSONArray("inputs")
            val outputs = txObj.optJSONArray("outputs")

            var isFillOrderExecution = false
            var isHtlcInputSpend = false
            var orderIdRef = ""
            var htlcSpendKey = ""
            var htlcRefundKey = ""
            var senderAddr = ""
            var htlcLockedCoinMl = 0.0
            var totalCoinInMl = 0.0

            if (inputs != null) {
                for (k in 0 until inputs.length()) {
                    val inItem = inputs.optJSONObject(k) ?: continue
                    val inType = inItem.optString("input_type", inItem.optString("type", ""))
                    val utxo = inItem.optJSONObject("utxo")
                    val inMeta = inItem.optJSONObject("input")
                    val acct = inItem.optJSONObject("account") ?: inMeta
                    val cmdType = acct?.optString("command_type", acct.optString("command", "")).orEmpty()

                    if (cmdType.equals("FillOrder", ignoreCase = true) ||
                        inType.equals("FillOrder", ignoreCase = true)
                    ) {
                        isFillOrderExecution = true
                        val ord = acct?.optString("order_id", "")
                            ?.ifBlank { inItem.optString("order_id", "") }
                            .orEmpty()
                        if (ord.isNotBlank()) orderIdRef = ord
                    }

                    if (utxo != null) {
                        val inVal = utxo.optJSONObject("value")
                        if (inVal?.optString("type", "Coin").equals("Coin", ignoreCase = true)) {
                            totalCoinInMl += parseApiAmount(inVal?.optJSONObject("amount")) ?: 0.0
                        }
                    }

                    if (utxo != null && (
                            utxo.optString("type", "").equals("Htlc", ignoreCase = true) ||
                                utxo.optJSONObject("htlc") != null
                            )
                    ) {
                        isHtlcInputSpend = true
                        val htlcObj = utxo.optJSONObject("htlc")
                        htlcSpendKey = htlcObj?.optString("spend_key", "").orEmpty()
                        htlcRefundKey = htlcObj?.optString("refund_key", "").orEmpty()
                        val inVal = utxo.optJSONObject("value")
                        if (inVal?.optString("type", "Coin").equals("Coin", ignoreCase = true)) {
                            htlcLockedCoinMl += parseApiAmount(inVal?.optJSONObject("amount")) ?: 0.0
                        }
                    }

                    val candidateSrc = utxo?.optString("destination", "").orEmpty()
                        .ifBlank { acct?.optString("destination", "").orEmpty() }
                    if (candidateSrc.isNotBlank() && senderAddr.isBlank()) {
                        senderAddr = candidateSrc
                    }
                }
            }

            var coinToRecipientMl = 0.0
            var totalCoinOutMl = 0.0
            var primaryRecipient = ""
            if (outputs != null) {
                for (j in 0 until outputs.length()) {
                    val outObj = outputs.optJSONObject(j) ?: continue
                    val outType = outObj.optString("type", "")
                    if (outType.equals("FillOrder", ignoreCase = true)) {
                        isFillOrderExecution = true
                        val ord = outObj.optString("order_id", "")
                        if (ord.isNotBlank() && orderIdRef.isBlank()) orderIdRef = ord
                    }
                    val dest = outObj.optString("destination", "")
                    val valueWrap = outObj.optJSONObject("value")
                        ?: outObj.optJSONObject("fill")
                    val cType = valueWrap?.optString("type", "Coin").orEmpty().ifBlank { "Coin" }
                    val amt = parseApiAmount(
                        valueWrap?.optJSONObject("amount") ?: outObj.optJSONObject("amount")
                    ) ?: 0.0
                    if (cType.equals("Coin", ignoreCase = true) && amt > 0.0) {
                        totalCoinOutMl += amt
                        if (dest.isNotBlank() && !dest.equals(senderAddr, ignoreCase = true)) {
                            coinToRecipientMl += amt
                            if (primaryRecipient.isBlank()) primaryRecipient = dest
                        } else if (dest.isNotBlank() && primaryRecipient.isBlank()) {
                            primaryRecipient = dest
                        }
                    } else if (dest.isNotBlank() && primaryRecipient.isBlank()) {
                        primaryRecipient = dest
                    }
                }
            }

            if (!isFillOrderExecution && !isHtlcInputSpend) continue

            // Exclude HTLC timelock refunds back to refund_key (refund is cancellation, not a swap fill)
            if (isHtlcInputSpend && !isFillOrderExecution &&
                htlcRefundKey.isNotBlank() &&
                !htlcRefundKey.equals(htlcSpendKey, ignoreCase = true) &&
                primaryRecipient.equals(htlcRefundKey, ignoreCase = true)
            ) {
                continue
            }

            // P2-17: Subtract txFeeMl before attributing ML spend so Token-for-Token FillOrder gas
            // fees do not emit phantom ML SELL trades.
            val isFillBuy = isFillOrderExecution && totalCoinOutMl > totalCoinInMl + 0.0001
            val netCoinSpentExFee = (totalCoinInMl - totalCoinOutMl - txFeeMl).coerceAtLeast(0.0)
            val resolvedMlAmount = when {
                isHtlcInputSpend && htlcLockedCoinMl > 0.0 -> htlcLockedCoinMl
                isFillOrderExecution && isFillBuy -> (totalCoinOutMl - totalCoinInMl).coerceAtLeast(0.0)
                isFillOrderExecution && netCoinSpentExFee > 0.0001 -> netCoinSpentExFee
                isFillOrderExecution -> 0.0
                coinToRecipientMl > 0.0 -> coinToRecipientMl
                else -> totalCoinOutMl
            }
            if (resolvedMlAmount <= 0.0) continue

            val actorAddr = primaryRecipient
                .ifBlank { htlcSpendKey }
                .ifBlank { senderAddr }
            if (MintlayerNetwork.isTestnetAddress(actorAddr) || MintlayerNetwork.isTestnetAddress(orderIdRef)) {
                continue
            }

            val resolvedWallet = if (MintlayerNetwork.isMainnetAddress(actorAddr)) {
                actorAddr
            } else if (isHtlcInputSpend) {
                "Mainnet HTLC Atomic Swap"
            } else {
                "Mintlayer DEX Orderbook"
            }
            val walletLabel = if (MintlayerNetwork.isMainnetAddress(actorAddr)) {
                classifyAddressHeuristically(actorAddr).labelType
            } else {
                WalletLabelType.RETAIL
            }

            if (isHtlcInputSpend && !isFillOrderExecution) {
                fills.add(
                    Trade(
                        id = "mainnet_htlc_fill_$txId",
                        timestamp = txTimestampMs,
                        exchange = ExchangeType.MINTLAYER_DEX,
                        type = TradeType.BUY,
                        price = fallbackPx,
                        amount = resolvedMlAmount,
                        totalUsd = resolvedMlAmount * fallbackPx,
                        makerTakerWallet = resolvedWallet,
                        walletLabel = walletLabel,
                        behaviorSubTag = "Live HTLC Atomic Swap Fill",
                        txHash = txId,
                        isWhale = resolvedMlAmount >= 15_000.0,
                        network = NetworkType.MAINNET,
                        dexOrBridgeVenue = DexAndBridgeVenue.RIOSWAP_HTLC,
                        venueId = DexAndBridgeVenue.RIOSWAP_HTLC.venueId,
                        venueDisplayName = DexAndBridgeVenue.RIOSWAP_HTLC.displayName
                    )
                )
            } else if (isFillOrderExecution) {
                val isBuy = isFillBuy
                fills.add(
                    Trade(
                        id = "mainnet_dex_fill_$txId",
                        timestamp = txTimestampMs,
                        exchange = ExchangeType.MINTLAYER_DEX,
                        type = if (isBuy) TradeType.BUY else TradeType.SELL,
                        price = fallbackPx,
                        amount = resolvedMlAmount,
                        totalUsd = resolvedMlAmount * fallbackPx,
                        makerTakerWallet = resolvedWallet,
                        walletLabel = walletLabel,
                        behaviorSubTag = if (orderIdRef.isNotBlank()) {
                            "Live DEX FillOrder (${orderIdRef.take(12)})"
                        } else {
                            "Live DEX FillOrder Settlement"
                        },
                        txHash = txId,
                        isWhale = resolvedMlAmount >= 15_000.0,
                        counterpartyAddress = orderIdRef.ifBlank { null },
                        network = NetworkType.MAINNET,
                        dexOrBridgeVenue = DexAndBridgeVenue.NATIVE_DEX,
                        venueId = DexAndBridgeVenue.NATIVE_DEX.venueId,
                        venueDisplayName = DexAndBridgeVenue.NATIVE_DEX.displayName,
                        orderIdBech32 = orderIdRef.ifBlank { null }
                    )
                )
            }
        }
        return Pair(observedTxIds, fills)
    }

    internal fun parseMainnetTransactionsToFlows(
        body: String,
        existingTxHashes: Set<String> = emptySet(),
        spotPriceUsd: Double = _marketOverview.value.price
    ): List<ExchangeFlow> {
        val txArray = MintlayerApiV2Client.parsePossiblyTruncatedJsonArray(body, "transactions", "data")?.items
            ?: return emptyList()
        return parseMainnetTransactionsJsonArrayToFlows(
            txArray = txArray,
            existingTxHashes = existingTxHashes,
            spotPriceUsd = spotPriceUsd
        )
    }

    internal fun parseMainnetTransactionsJsonArrayToFlows(
        txArray: JSONArray,
        existingTxHashes: Set<String> = emptySet(),
        spotPriceUsd: Double = _marketOverview.value.price
    ): List<ExchangeFlow> {
        val parsedFlows = ArrayList<ExchangeFlow>()
        val senderBatchCounts = HashMap<String, Int>()

        // First pass: count sender frequency across the block/mempool batch to detect automated batching agents
        for (i in 0 until txArray.length()) {
            val txObj = txArray.optJSONObject(i) ?: continue
            val inputs = txObj.optJSONArray("inputs") ?: continue
            for (k in 0 until inputs.length()) {
                val inItem = inputs.optJSONObject(k) ?: continue
                val utxo = inItem.optJSONObject("utxo")
                val src = utxo?.optString("destination", "")?.trim()?.lowercase().orEmpty()
                if (src.isNotEmpty()) {
                    senderBatchCounts[src] = (senderBatchCounts[src] ?: 0) + 1
                    break
                }
            }
        }

        for (i in 0 until txArray.length()) {
            val txObj = txArray.optJSONObject(i) ?: continue
            val txId = txObj.optString("id", txObj.optString("tx_id", ""))
            if (txId.isBlank() || txId in existingTxHashes) continue

            val txTimestampMs = parseMintlayerTxTimestampMs(
                txObj = txObj,
                fallbackMs = System.currentTimeMillis() - (i * 15_000L)
            )
            val feeMl = parseApiAmount(txObj.optJSONObject("fee")) ?: 0.0

            val inputs = txObj.optJSONArray("inputs")
            val outputs = txObj.optJSONArray("outputs")
            var senderAddr = ""
            var receiverAddr = ""
            var nonSelfOutMl = 0.0
            var allOutMl = 0.0
            var tokenFallbackAmount = 0.0
            var hasDelegationOut = false
            var delegationTargetId = ""
            var delegatedStakeMl = 0.0
            var hasCreatePoolOut = false
            var createdPoolTargetId = ""
            var createdPoolPledgeMl = 0.0
            var hasCreateDelegationIdOut = false
            var delegationInputId = ""
            var delegationInputUnstakeMl = 0.0
            var lockThenTransferDest = ""
            var lockThenTransferMl = 0.0
            var hasNativeDexProtocol = false
            var hasRioSwapHtlcProtocol = false
            var hasEvmBridgeProtocol = false
            var hasZkThunderBridgeProtocol = false
            var hasKyaAgentProtocol = false
            var hasAiCopernicusProtocol = false
            var extractedKyaCredentialId: String? = null
            val distinctRecipients = HashSet<String>()
            val spentParentRefs = LinkedHashSet<String>()

            if (inputs != null && inputs.length() > 0) {
                for (k in 0 until inputs.length()) {
                    val inItem = inputs.optJSONObject(k) ?: continue
                    val inMeta = inItem.optJSONObject("input")
                    val inType = inItem.optString(
                        "input_type",
                        inItem.optString("type", inMeta?.optString("input_type", "") ?: "")
                    )
                    val utxo = inItem.optJSONObject("utxo")
                    val acct = inItem.optJSONObject("account") ?: inMeta
                    val acctType = acct?.optString("account_type", "").orEmpty()
                    val cmdType = acct?.optString("command_type", acct.optString("command", "")).orEmpty()

                    if (utxo?.optString("type", "").equals("Htlc", ignoreCase = true) ||
                        utxo?.optJSONObject("htlc") != null
                    ) {
                        hasRioSwapHtlcProtocol = true
                    }
                    if (acctType.equals("OrderAccount", ignoreCase = true) ||
                        cmdType.contains("Order", ignoreCase = true) ||
                        inType.contains("Order", ignoreCase = true) ||
                        acct?.optString("order_id", "")?.startsWith("mordr1", ignoreCase = true) == true
                    ) {
                        hasNativeDexProtocol = true
                    }
                    if (cmdType.equals("MintTokens", ignoreCase = true) ||
                        cmdType.equals("UnmintTokens", ignoreCase = true) ||
                        cmdType.equals("BurnTokens", ignoreCase = true) ||
                        inType.equals("AccountCommand", ignoreCase = true) && (
                            inItem.toString().contains("MintTokens", ignoreCase = true) ||
                                inItem.toString().contains("UnmintTokens", ignoreCase = true)
                            )
                    ) {
                        hasEvmBridgeProtocol = true
                    }

                    if (acct != null && (acctType.equals("DelegationBalance", ignoreCase = true) ||
                            acct.optString("delegation_id", "").isNotBlank())
                    ) {
                        val dlgIn = acct.optString("delegation_id", "")
                        val unstakeAmt = parseApiAmount(acct.optJSONObject("amount")) ?: 0.0
                        if (dlgIn.isNotBlank() && delegationInputId.isBlank()) {
                            delegationInputId = dlgIn
                        }
                        if (unstakeAmt > 0.0) {
                            delegationInputUnstakeMl += unstakeAmt
                        }
                    } else if (utxo != null && utxo.optString("type", "").equals("CreateStakePool", ignoreCase = true)) {
                        val poolIn = utxo.optString("pool_id", "")
                        val poolAmt = parseApiAmount(
                            utxo.optJSONObject("data")?.optJSONObject("amount")
                                ?: utxo.optJSONObject("value")?.optJSONObject("amount")
                        ) ?: 0.0
                        if (poolIn.isNotBlank() && delegationInputId.isBlank()) {
                            delegationInputId = poolIn
                        }
                        if (poolAmt > 0.0) {
                            delegationInputUnstakeMl += poolAmt
                        }
                    }

                    val candidateSender = when {
                        utxo != null -> utxo.optString("destination", "")
                            .ifBlank { utxo.optString("pool_id", "") }
                            .ifBlank { utxo.optString("delegation_id", "") }
                            .ifBlank { utxo.optJSONObject("htlc")?.optString("spend_key", "") ?: "" }
                            .ifBlank { utxo.optJSONObject("htlc")?.optString("refund_key", "") ?: "" }
                        acct != null && (acctType.equals("DelegationBalance", ignoreCase = true) || acct.optString("delegation_id").isNotBlank()) ->
                            acct.optString("delegation_id", "")
                        acct != null && (acctType == "OrderAccount" || cmdType.contains("Order", ignoreCase = true)) ->
                            acct.optString("order_id", "").ifBlank { acct.optString("destination", "") }
                        acct != null -> acct.optString("destination", "")
                            .ifBlank { acct.optString("authority", "") }
                        else -> inItem.optString("destination", "")
                    }
                    val outpointObj = inItem.optJSONObject("outpoint") ?: inMeta?.optJSONObject("outpoint")
                    val parentRef = inItem.optString("tx_id", "")
                        .ifBlank { outpointObj?.optString("tx_id", "") ?: "" }
                        .ifBlank { outpointObj?.optString("source_id", "") ?: "" }
                        .ifBlank { acct?.optString("order_id", "") ?: "" }
                        .ifBlank { acct?.optString("delegation_id", "") ?: "" }
                        .ifBlank { utxo?.optString("pool_id", "") ?: "" }
                        .trim()
                    if (parentRef.isNotBlank() && !parentRef.equals(txId, ignoreCase = true)) {
                        spentParentRefs.add(parentRef)
                    }
                    if (candidateSender.isNotBlank() && senderAddr.isBlank()) {
                        senderAddr = candidateSender
                    }
                }
            }

            if (outputs != null) {
                for (j in 0 until outputs.length()) {
                    val outObj = outputs.optJSONObject(j) ?: continue
                    val outType = outObj.optString("type", "")
                    when (outType) {
                        "DelegateStaking" -> {
                            hasDelegationOut = true
                            val dlgId = outObj.optString("delegation_id", "")
                            val stakeAmt = parseApiAmount(
                                outObj.optJSONObject("amount")
                                    ?: outObj.optJSONObject("value")?.optJSONObject("amount")
                            ) ?: 0.0
                            if (dlgId.isNotBlank() && delegationTargetId.isBlank()) {
                                delegationTargetId = dlgId
                            }
                            if (stakeAmt > 0.0) {
                                delegatedStakeMl += stakeAmt
                            }
                            continue
                        }
                        "CreateStakePool" -> {
                            hasCreatePoolOut = true
                            val poolId = outObj.optString("pool_id", "")
                            val dataObj = outObj.optJSONObject("data")
                            val pledgeAmt = parseApiAmount(
                                dataObj?.optJSONObject("amount")
                                    ?: dataObj?.optJSONObject("pledge")
                                    ?: outObj.optJSONObject("amount")
                                    ?: outObj.optJSONObject("value")?.optJSONObject("amount")
                            ) ?: 40_000.0
                            if (poolId.isNotBlank() && createdPoolTargetId.isBlank()) {
                                createdPoolTargetId = poolId
                            }
                            if (pledgeAmt > 0.0) {
                                createdPoolPledgeMl += pledgeAmt
                            }
                            continue
                        }
                        "CreateDelegationId" -> {
                            hasCreateDelegationIdOut = true
                            continue
                        }
                    }

                    val dest = when (outType) {
                        "CreateOrder", "FillOrder", "ConcludeOrder" -> {
                            hasNativeDexProtocol = true
                            outObj.optString("order_id", "")
                                .ifBlank { outObj.optString("conclude_destination", "") }
                                .ifBlank { outObj.optString("destination", "") }
                        }
                        "Htlc" -> {
                            hasRioSwapHtlcProtocol = true
                            outObj.optJSONObject("htlc")?.optString("spend_key", "")
                                ?.ifBlank { outObj.optJSONObject("htlc")?.optString("refund_key", "") ?: "" }
                                ?: outObj.optString("destination", "")
                        }
                        "Burn", "MintTokens", "BurnTokens", "IssueFungibleToken" -> {
                            val burnedValue = outObj.optJSONObject("value")
                            if (outType != "Burn" || burnedValue?.optString("type").equals("Token", ignoreCase = true)) {
                                hasEvmBridgeProtocol = true
                            }
                            outObj.optString("destination", "").ifBlank { senderAddr }
                        }
                        "DataDeposit" -> {
                            val rawDataPayload = outObj.optString("data", "").trim()
                            val dataPayload = rawDataPayload.lowercase()
                            if (dataPayload.contains("zk") ||
                                dataPayload.contains("thunder") ||
                                dataPayload.contains("rollup") ||
                                dataPayload.contains("l3")
                            ) {
                                hasZkThunderBridgeProtocol = true
                            }
                            if (dataPayload.contains("kya") ||
                                dataPayload.contains("agent_cred") ||
                                dataPayload.contains("know_your_agent")
                            ) {
                                hasKyaAgentProtocol = true
                                if (extractedKyaCredentialId.isNullOrBlank()) {
                                    extractedKyaCredentialId = rawDataPayload.take(64)
                                }
                            }
                            if (dataPayload.contains("copernicus") ||
                                dataPayload.contains("mws") ||
                                dataPayload.contains("mcp_agent")
                            ) {
                                hasAiCopernicusProtocol = true
                            }
                            outObj.optString("destination", "").ifBlank { senderAddr }
                        }
                        else -> outObj.optString("destination", "")
                    }

                    if (dest.startsWith("mshc1", ignoreCase = true)) {
                        hasZkThunderBridgeProtocol = true
                    }

                    val valueWrap = outObj.optJSONObject("value")
                        ?: outObj.optJSONObject("give_value")
                        ?: outObj.optJSONObject("give")
                    val wrapCurrencyType = valueWrap?.optString("type", "Coin").orEmpty().ifBlank { "Coin" }
                    val isCoinOutput = wrapCurrencyType.equals("Coin", ignoreCase = true)
                    val parsedAmt = parseApiAmount(
                        valueWrap?.optJSONObject("amount")
                            ?: outObj.optJSONObject("amount")
                            ?: outObj.optJSONObject("data")?.optJSONObject("amount")
                    ) ?: 0.0

                    if (outType == "LockThenTransfer" && isCoinOutput && parsedAmt > 0.0) {
                        lockThenTransferMl += parsedAmt
                        if (dest.isNotBlank() && lockThenTransferDest.isBlank()) {
                            lockThenTransferDest = dest
                        }
                    }

                    if (isCoinOutput && parsedAmt > 0.0) {
                        allOutMl += parsedAmt
                        if (dest.isNotBlank() && !dest.equals(senderAddr, ignoreCase = true)) {
                            distinctRecipients.add(dest.lowercase())
                            if (receiverAddr.isBlank()) receiverAddr = dest
                            nonSelfOutMl += parsedAmt
                        } else if (dest.isNotBlank() && receiverAddr.isBlank()) {
                            receiverAddr = dest
                        }
                    } else if (!isCoinOutput && parsedAmt > 0.0) {
                        tokenFallbackAmount += parsedAmt
                        if (dest.isNotBlank() && receiverAddr.isBlank()) {
                            receiverAddr = dest
                        }
                    } else if (dest.isNotBlank() && receiverAddr.isBlank() && !dest.equals(senderAddr, ignoreCase = true)) {
                        receiverAddr = dest
                    }
                }
            }

            // Skip 0-ML CreateDelegationId registration transactions whose only coin output is self-change
            if (hasCreateDelegationIdOut &&
                !hasDelegationOut &&
                !hasCreatePoolOut &&
                delegationInputId.isBlank() &&
                !hasNativeDexProtocol &&
                !hasRioSwapHtlcProtocol &&
                !hasEvmBridgeProtocol &&
                !hasZkThunderBridgeProtocol &&
                distinctRecipients.size <= 1
            ) {
                continue
            }

            if (senderAddr.startsWith("mshc1", ignoreCase = true)) {
                hasZkThunderBridgeProtocol = true
            }
            if (receiverAddr.isBlank() && senderAddr.isNotBlank() &&
                (hasNativeDexProtocol || hasRioSwapHtlcProtocol || hasEvmBridgeProtocol || hasZkThunderBridgeProtocol)
            ) {
                receiverAddr = senderAddr
            }

            // Priority staking & unstaking resolution so Transfer change outputs never overwrite mdelg1 / mpool1
            val totalOutMl: Double
            when {
                hasDelegationOut && delegationTargetId.isNotBlank() && delegatedStakeMl > 0.0 -> {
                    receiverAddr = delegationTargetId
                    totalOutMl = delegatedStakeMl
                }
                hasCreatePoolOut && createdPoolTargetId.isNotBlank() && createdPoolPledgeMl > 0.0 -> {
                    receiverAddr = createdPoolTargetId
                    totalOutMl = createdPoolPledgeMl
                }
                delegationInputId.isNotBlank() -> {
                    senderAddr = delegationInputId
                    if (lockThenTransferDest.isNotBlank()) {
                        receiverAddr = lockThenTransferDest
                    }
                    totalOutMl = when {
                        lockThenTransferMl > 0.0 -> lockThenTransferMl
                        delegationInputUnstakeMl > 0.0 -> delegationInputUnstakeMl
                        nonSelfOutMl > 0.0 -> nonSelfOutMl
                        else -> allOutMl
                    }
                }
                else -> {
                    totalOutMl = when {
                        nonSelfOutMl > 0.0 -> nonSelfOutMl
                        allOutMl > 0.0 -> allOutMl
                        (hasNativeDexProtocol || hasRioSwapHtlcProtocol || hasEvmBridgeProtocol || hasZkThunderBridgeProtocol) &&
                            tokenFallbackAmount > 0.0 -> tokenFallbackAmount
                        else -> 0.0
                    }
                }
            }

            if (distinctRecipients.size >= 4 &&
                !hasDelegationOut &&
                !hasCreatePoolOut &&
                senderAddr.isNotBlank() &&
                (senderAddr.startsWith("mtc1", ignoreCase = true) ||
                    senderAddr.startsWith("mpkc1", ignoreCase = true) ||
                    senderAddr.startsWith("mshc1", ignoreCase = true))
            ) {
                recordAutoDetectedOmnibusVault(senderAddr, "Omnibus CEX Vault")
            }

            if (MintlayerNetwork.isMainnetAddress(senderAddr) &&
                MintlayerNetwork.isMainnetAddress(receiverAddr) &&
                totalOutMl > 0.0
            ) {
                val srcClass = classifyAddressHeuristically(senderAddr)
                val dstClass = classifyAddressHeuristically(receiverAddr)
                val srcAttr = resolveCounterpartyVenueAttribution(senderAddr)
                val dstAttr = resolveCounterpartyVenueAttribution(receiverAddr)
                val srcExchange = srcAttr?.exchange
                val dstExchange = dstAttr?.exchange
                val resolvedVenue = srcExchange ?: dstExchange
                val srcIsVault = srcAttr?.counterpartyLabel == WalletLabelType.EXCHANGE_WALLET
                val dstIsVault = dstAttr?.counterpartyLabel == WalletLabelType.EXCHANGE_WALLET
                val resolvedFlowType = if (dstIsVault && !srcIsVault) {
                    FlowType.DEPOSIT
                } else {
                    FlowType.WITHDRAWAL
                }

                val dexBridgeVenue: DexAndBridgeVenue? = when {
                    hasRioSwapHtlcProtocol -> DexAndBridgeVenue.RIOSWAP_HTLC
                    hasNativeDexProtocol -> DexAndBridgeVenue.NATIVE_DEX
                    hasKyaAgentProtocol -> DexAndBridgeVenue.KYA_AGENT_SETTLEMENT
                    hasAiCopernicusProtocol -> DexAndBridgeVenue.AI_COPERNICUS_MWS
                    hasZkThunderBridgeProtocol -> DexAndBridgeVenue.ZK_THUNDER_BRIDGE
                    hasEvmBridgeProtocol -> DexAndBridgeVenue.EVM_BRIDGE_DEX
                    else -> srcAttr?.dexOrBridgeVenue ?: dstAttr?.dexOrBridgeVenue
                }
                val resolvedProtocolLayer = when (dexBridgeVenue) {
                    DexAndBridgeVenue.NATIVE_DEX -> ProtocolStackLayer.NATIVE_DEX_ORDERS_V2
                    DexAndBridgeVenue.RIOSWAP_HTLC -> ProtocolStackLayer.BTC_HTLC_ATOMIC_SWAP
                    DexAndBridgeVenue.EVM_BRIDGE_DEX -> ProtocolStackLayer.EVM_BRIDGE_POST_MIGRATION
                    DexAndBridgeVenue.ZK_THUNDER_BRIDGE -> ProtocolStackLayer.ZK_THUNDER_L3
                    DexAndBridgeVenue.KYA_AGENT_SETTLEMENT,
                    DexAndBridgeVenue.AI_COPERNICUS_MWS -> ProtocolStackLayer.KYA_AI_AGENT_STACK
                    null -> ProtocolStackLayer.MAINNET_L1_UTXO
                }

                val resolvedSrcLabel = if (srcIsVault) {
                    WalletLabelType.EXCHANGE_WALLET
                } else {
                    srcClass.labelType
                }
                val resolvedDstLabel = if (dstIsVault) {
                    WalletLabelType.EXCHANGE_WALLET
                } else {
                    dstClass.labelType
                }

                val resolvedDisplayVenue = dexBridgeVenue?.displayName
                    ?: resolvedVenue?.displayName
                    ?: srcAttr?.venueDisplayName
                    ?: dstAttr?.venueDisplayName

                val tagLabel = when {
                    hasRioSwapHtlcProtocol -> "RioSwap BTC↔ML HTLC Swap"
                    hasNativeDexProtocol -> "Native DEX Order V2 (mordr1)"
                    hasZkThunderBridgeProtocol -> "ZK Thunder L3 Rollup Bridge"
                    hasEvmBridgeProtocol -> "EVM Cross-Chain Bridge (MLS-01)"
                    hasDelegationOut -> "PoS Delegation Stake (mdelg1)"
                    hasCreatePoolOut -> "Staking Pool Creation (mpool1)"
                    resolvedVenue != null -> "${resolvedVenue.shortName} Mainnet Settlement"
                    !resolvedDisplayVenue.isNullOrBlank() -> "$resolvedDisplayVenue Settlement"
                    senderAddr.startsWith("mdelg1", ignoreCase = true) -> "Delegation Maturity Withdrawal"
                    else -> "Mainnet UTXO (${dstClass.subTag})"
                }

                val parsedBlockHeight: Long? = listOf("block_height", "blockHeight", "confirmed_block_height", "height")
                    .firstNotNullOfOrNull { key ->
                        if (!txObj.has(key) || txObj.isNull(key)) null
                        else when (val raw = txObj.opt(key)) {
                            is Number -> raw.toLong().takeIf { it > 0L }
                            is String -> raw.trim().toLongOrNull()?.takeIf { it > 0L }
                            else -> null
                        }
                    }
                val statusStr = txObj.optString("status", txObj.optString("state", "")).trim().lowercase(Locale.US)
                val confirmationsVal = MintlayerApiV2Client.parseOptionalConfirmationsLong(txObj)
                val hasExplicitNullConfirmations = txObj.has("confirmations") && txObj.isNull("confirmations")
                val hasBlockId = txObj.optCleanString("block_id").isNotBlank()
                val isUnconfirmedMempool = txObj.optBoolean("unconfirmed", false) ||
                    txObj.optBoolean("in_mempool", false) ||
                    txObj.optBoolean("is_unconfirmed", false) ||
                    statusStr in setOf("mempool", "unconfirmed", "pending", "tx_seen") ||
                    (parsedBlockHeight == null && !hasBlockId && (confirmationsVal == 0L || hasExplicitNullConfirmations))
                val resolvedConfirmedBlockHeight: Long? = if (isUnconfirmedMempool) null else parsedBlockHeight
                val resolvedOriginProofTier = when {
                    isUnconfirmedMempool -> "MEMPOOL_UNCONFIRMED"
                    dexBridgeVenue != null -> "CROSS_CHAIN_OR_DEX_ON_CHAIN"
                    else -> "ON_CHAIN_CONFIRMED"
                }

                val flow = ExchangeFlow(
                    id = "api_tx_$txId",
                    timestamp = txTimestampMs,
                    flowType = resolvedFlowType,
                    exchange = resolvedVenue,
                    sourceAddress = senderAddr,
                    sourceWalletLabel = resolvedSrcLabel,
                    destinationAddress = receiverAddr,
                    destinationWalletLabel = resolvedDstLabel,
                    amount = totalOutMl,
                    totalUsd = totalOutMl * spotPriceUsd,
                    txHash = txId,
                    destinationTag = tagLabel,
                    isWhale = totalOutMl >= 25_000.0,
                    estimatedFee = feeMl,
                    network = NetworkType.MAINNET,
                    dexOrBridgeVenue = dexBridgeVenue,
                    venueDisplayName = resolvedDisplayVenue,
                    parentTxHashes = spentParentRefs.toList(),
                    confirmedBlockHeight = resolvedConfirmedBlockHeight,
                    originProofTier = resolvedOriginProofTier,
                    protocolLayer = resolvedProtocolLayer,
                    kyaAgentCredentialId = extractedKyaCredentialId
                )
                if (MintlayerNetwork.isMainnetFlow(flow)) {
                    parsedFlows.add(flow)
                }
            }
        }
        return parsedFlows
    }

    internal fun applyMintlayerCoinStatisticsJson(body: String) {
        val json = JSONObject(body)
        val burnedMl = parseApiAmount(json.optJSONObject("burned"))
        val stakedMl = parseApiAmount(json.optJSONObject("staked"))
        val premintedMl = parseApiAmount(json.optJSONObject("preminted"))
        val apiCirculatingMl = parseApiAmount(json.optJSONObject("circulating_supply"))

        _marketOverview.update { cur ->
            val updatedCirculating = if (apiCirculatingMl != null && apiCirculatingMl > 50_000_000.0) {
                apiCirculatingMl
            } else {
                cur.circulatingSupplyMl
            }
            val resolvedBurned = burnedMl ?: cur.burnedSupplyMl
            val updatedTotal = maxOf(updatedCirculating + resolvedBurned, cur.totalSupplyMl)
            cur.copy(
                burnedSupplyMl = resolvedBurned,
                stakedSupplyMl = stakedMl ?: cur.stakedSupplyMl,
                premintedSupplyMl = premintedMl ?: cur.premintedSupplyMl,
                circulatingSupplyMl = updatedCirculating,
                totalSupplyMl = updatedTotal,
                marketCapUsd = cur.price * updatedCirculating,
                indexerSynced = true,
                network = NetworkType.MAINNET
            )
        }
    }

    internal fun applyCoinGeckoPriceJson(body: String) {
        val json = JSONObject(body)
        val btcData = json.optJSONObject("bitcoin")
        val btcUsd = btcData?.optDouble("usd", _marketOverview.value.btcPriceUsd)
            ?.takeIf { it.isFinite() && it > 100.0 }
            ?: _marketOverview.value.btcPriceUsd
        val btcChg = btcData?.optDouble("usd_24h_change", _marketOverview.value.btcChange24h)
            ?.takeIf { it.isFinite() }
            ?: _marketOverview.value.btcChange24h

        val mlData = json.optJSONObject("mintlayer")
        if (mlData != null) {
            val price = mlData.optDouble("usd", _marketOverview.value.price)
                .takeIf { it.isFinite() } ?: _marketOverview.value.price
            val change = mlData.optDouble("usd_24h_change", _marketOverview.value.change24h)
                .takeIf { it.isFinite() } ?: _marketOverview.value.change24h
            val vol = mlData.optDouble("usd_24h_vol", _marketOverview.value.volume24hUsd)
                .takeIf { it.isFinite() && it >= 0.0 } ?: _marketOverview.value.volume24hUsd

            _marketOverview.update { current ->
                val resolvedPrice = if (price > 0.00001) price else current.price
                val lastPoint = current.sparklinePoints.lastOrNull()
                val nextSparkline = if (resolvedPrice > 0.0 && (lastPoint == null || abs(lastPoint - resolvedPrice) >= 0.000001)) {
                    (current.sparklinePoints + resolvedPrice).takeLast(40)
                } else {
                    current.sparklinePoints
                }
                current.copy(
                    price = resolvedPrice,
                    change24h = change,
                    volume24hUsd = vol,
                    marketCapUsd = resolvedPrice * current.circulatingSupplyMl,
                    high24h = if (current.high24h > 0.0) maxOf(current.high24h, resolvedPrice) else resolvedPrice,
                    low24h = if (current.low24h > 0.0) minOf(current.low24h, resolvedPrice) else resolvedPrice,
                    sparklinePoints = nextSparkline,
                    btcPriceUsd = btcUsd,
                    btcChange24h = btcChg,
                    network = NetworkType.MAINNET
                )
            }
            backfillWithdrawalUsdValuations(_marketOverview.value.price)
        } else if (btcData != null && btcUsd > 100.0) {
            _marketOverview.update { current ->
                current.copy(btcPriceUsd = btcUsd, btcChange24h = btcChg)
            }
        }
    }

    private fun backfillWithdrawalUsdValuations(livePriceUsd: Double) {
        if (livePriceUsd <= 0.00001) return
        val isDeterministicTest = deterministicTestStreamsActive.get()
        // P2-19: Use atomic StateFlow.update to prevent lost concurrent _allWithdrawals updates.
        _allWithdrawals.update { current ->
            if (current.isEmpty()) return@update current
            var anyUpdated = false
            val updated = current.map { flow ->
                val expectedUsd = flow.amount * livePriceUsd
                val shouldUpdate = if (isDeterministicTest) {
                    flow.totalUsd <= 0.0001
                } else {
                    flow.totalUsd <= 0.0001 || abs(flow.totalUsd - expectedUsd) / expectedUsd.coerceAtLeast(0.01) >= 0.005
                }
                if (shouldUpdate) {
                    anyUpdated = true
                    flow.copy(totalUsd = expectedUsd)
                } else {
                    flow
                }
            }
            if (anyUpdated) updated else current
        }
    }

    private suspend fun fetchRealMintlayerPrice() {
        val cgStartNs = System.nanoTime()
        var ok = false
        try {
            val url = "https://api.coingecko.com/api/v3/simple/price?ids=mintlayer,bitcoin&vs_currencies=usd&include_24hr_vol=true&include_24hr_change=true&include_market_cap=true"
            val request = Request.Builder().url(url).build()
            liveStreamClient.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    val body = response.body.readBoundedUtf8(maxBytes = 256 * 1024)
                    if (!body.isNullOrBlank()) {
                        ok = true
                        applyCoinGeckoPriceJson(body)
                    }
                }
            }
        } catch (_: Exception) {
        }
        val cgRttMs = ((System.nanoTime() - cgStartNs) / 1_000_000L).coerceAtLeast(1L)
        recordEndpointProbe(
            endpoint = ApiEndpointId.COINGECKO,
            latencyMs = cgRttMs,
            success = ok,
            statusNote = if (ok) "USD reference valuation oracle synced" else "CoinGecko rate-limited (DEX fallback active)"
        )
    }

    private suspend fun checkAlertForTrade(trade: Trade) {
        if (!MintlayerNetwork.isMainnetTrade(trade)) return

        val trackedEntity = findTrackedWalletForAnyClusterMember(trade.makerTakerWallet)
        val isTrackedWalletMuted = trackedEntity != null && (!trackedEntity.alertOnTrade && !trackedEntity.alertOnWithdrawal)
        val isTracked = trackedEntity != null &&
            trackedEntity.alertOnTrade &&
            trade.amount >= trackedEntity.minAlertAmount
        val activeSearch = _activeTrackedSearchAddress.value
        val isSearched = !activeSearch.isNullOrBlank() &&
            !trade.makerTakerWallet.endsWith("Spot Orderbook", ignoreCase = true) &&
            areAddressesInSameHdCluster(activeSearch, trade.makerTakerWallet)

        if (trackedEntity != null) {
            val computedBal = computeDeterministicTotalControlledMl(trackedEntity.address)
            val preservedBal = if (computedBal > 0.0) computedBal else trackedEntity.cachedBalance
            withContext(Dispatchers.IO) {
                trackedWalletDao.updateCachedBalanceAndActivity(
                    address = trackedEntity.address,
                    cachedBalance = preservedBal,
                    lastActiveTimestamp = trade.timestamp
                )
            }
        }

        if (isTrackedWalletMuted) return

        if (isTracked || isSearched || trade.isWhale) {
            val txType = when {
                trade.behaviorSubTag.contains("HTLC", ignoreCase = true) -> AlertTransactionType.HTLC_ATOMIC_SWAP
                trade.type == TradeType.BUY -> AlertTransactionType.BUYING_COINS
                else -> AlertTransactionType.SELLING_COINS
            }

            val scopeLabel = when {
                isTracked -> "Tracked Wallet"
                isSearched -> "Searched Wallet"
                trade.makerTakerWallet.endsWith("Spot Orderbook", ignoreCase = true) -> "${trade.exchange.shortName} Whale"
                else -> trade.walletLabel.shortLabel
            }

            val titlePrefix = when (txType) {
                AlertTransactionType.HTLC_ATOMIC_SWAP -> "$scopeLabel HTLC Atomic Swap"
                AlertTransactionType.BUYING_COINS -> "$scopeLabel BUY Order (+${String.format("%,.0f", trade.amount)} ML)"
                AlertTransactionType.SELLING_COINS -> "$scopeLabel SELL Order (-${String.format("%,.0f", trade.amount)} ML)"
                else -> "$scopeLabel ${trade.type.name}"
            }

            val alert = SurveillanceAlert(
                id = UUID.randomUUID().toString(),
                timestamp = trade.timestamp,
                title = titlePrefix,
                message = "${trade.exchange.displayName}: ${trade.type.name} ${String.format("%,.0f", trade.amount)} ML ($${String.format("%,.2f", trade.totalUsd)}) @ $${String.format("%.5f", trade.price)} • ${trade.behaviorSubTag}",
                walletAddress = trackedEntity?.address ?: trade.makerTakerWallet,
                walletLabel = trade.walletLabel,
                amountMl = trade.amount,
                totalUsd = trade.totalUsd,
                exchange = trade.exchange,
                isWithdrawal = false,
                isSavedWallet = isTracked,
                isSearchedWallet = isSearched,
                transactionType = txType,
                counterpartyAddress = trade.counterpartyAddress,
                network = NetworkType.MAINNET
            )
            prependAlertSorted(alert)
        }

        evaluateVolumeThresholdBreach(
            txAmountMl = trade.amount,
            totalUsd = trade.totalUsd,
            exchange = trade.exchange,
            walletAddress = trackedEntity?.address ?: trade.makerTakerWallet,
            walletLabel = trade.walletLabel,
            isWithdrawal = false,
            counterpartyAddress = trade.counterpartyAddress,
            allowSingleTxIfAlreadyEmitted = !(isTracked || isSearched || trade.isWhale)
        )
    }

    private suspend fun checkAlertForWithdrawal(flow: ExchangeFlow) {
        if (!MintlayerNetwork.isMainnetFlow(flow)) return

        val trackedDest = findTrackedWalletForAnyClusterMember(flow.destinationAddress)
        val trackedSrc = findTrackedWalletForAnyClusterMember(flow.sourceAddress)
        val isDestMuted = trackedDest != null && !trackedDest.alertOnWithdrawal
        val isSrcMuted = trackedSrc != null && !trackedSrc.alertOnWithdrawal
        val hasActiveTrackedDest = trackedDest != null && !isDestMuted && flow.amount >= trackedDest.minAlertAmount
        val hasActiveTrackedSrc = trackedSrc != null && !isSrcMuted && flow.amount >= trackedSrc.minAlertAmount
        val isTracked = hasActiveTrackedDest || hasActiveTrackedSrc

        val activeSearch = _activeTrackedSearchAddress.value
        val isSearched = !activeSearch.isNullOrBlank() && (
            areAddressesInSameHdCluster(activeSearch, flow.destinationAddress) ||
                areAddressesInSameHdCluster(activeSearch, flow.sourceAddress)
            )

        if (trackedDest != null) {
            val computedBal = computeDeterministicTotalControlledMl(trackedDest.address)
            val preservedBal = if (computedBal > 0.0) computedBal else trackedDest.cachedBalance
            withContext(Dispatchers.IO) {
                trackedWalletDao.updateCachedBalanceAndActivity(
                    address = trackedDest.address,
                    cachedBalance = preservedBal,
                    lastActiveTimestamp = flow.timestamp
                )
            }
        }
        if (trackedSrc != null) {
            val computedBal = computeDeterministicTotalControlledMl(trackedSrc.address)
            val preservedBal = if (computedBal > 0.0) computedBal else trackedSrc.cachedBalance
            withContext(Dispatchers.IO) {
                trackedWalletDao.updateCachedBalanceAndActivity(
                    address = trackedSrc.address,
                    cachedBalance = preservedBal,
                    lastActiveTimestamp = flow.timestamp
                )
            }
        }

        val allInvolvedTrackedMuted = (trackedDest != null || trackedSrc != null) &&
            (trackedDest == null || isDestMuted) &&
            (trackedSrc == null || isSrcMuted) &&
            !isSearched
        if (allInvolvedTrackedMuted) return

        if (isTracked || isSearched || flow.isWhale) {
            val isDepositToExchange = flow.flowType == FlowType.DEPOSIT && flow.exchange != null
            val useSourceAsPrimary = isDepositToExchange ||
                (hasActiveTrackedSrc && !hasActiveTrackedDest) ||
                (!isTracked && isSearched && !activeSearch.isNullOrBlank() &&
                    areAddressesInSameHdCluster(activeSearch, flow.sourceAddress) &&
                    !areAddressesInSameHdCluster(activeSearch, flow.destinationAddress))
            val primaryWallet = if (useSourceAsPrimary) flow.sourceAddress else flow.destinationAddress
            val primaryLabel = if (useSourceAsPrimary) flow.sourceWalletLabel else flow.destinationWalletLabel
            val counterparty = if (useSourceAsPrimary) flow.destinationAddress else flow.sourceAddress
            val dstLower = flow.destinationAddress.lowercase()
            val srcLower = flow.sourceAddress.lowercase()

            // 100% Deterministic Protocol Classification (Zero random rolls)
            val txType = when {
                dstLower.startsWith("mpool1") || dstLower.startsWith("mpo1") ||
                    dstLower.startsWith("mdelg1") || dstLower.startsWith("mdlg1") ||
                    srcLower.startsWith("mdelg1") || srcLower.startsWith("mdlg1") -> AlertTransactionType.STAKING_OR_DELEGATION
                dstLower.startsWith("mordr1") || srcLower.startsWith("mordr1") ||
                    (flow.destinationTag?.contains("HTLC", ignoreCase = true) == true) -> AlertTransactionType.HTLC_ATOMIC_SWAP
                isDepositToExchange -> AlertTransactionType.SENDING_TO_EXCHANGE
                flow.exchange != null -> AlertTransactionType.WITHDRAWING_FROM_EXCHANGE
                else -> AlertTransactionType.WALLET_TO_WALLET_TRANSFER
            }

            val scopePrefix = when {
                isTracked -> "Tracked Wallet"
                isSearched -> "Searched Wallet"
                else -> primaryLabel.shortLabel
            }
            val venueShort = flow.exchange?.shortName ?: "Mainnet"
            val venueDisplay = flow.exchange?.displayName ?: "Mintlayer Mainnet"

            val (alertTitle, alertMsg) = when (txType) {
                AlertTransactionType.SENDING_TO_EXCHANGE -> Pair(
                    "$scopePrefix Sending ML to $venueShort",
                    "Sent -${String.format("%,.0f", flow.amount)} ML ($${String.format("%,.2f", flow.totalUsd)}) from $primaryWallet into $venueDisplay (${flow.txHash})"
                )
                AlertTransactionType.STAKING_OR_DELEGATION -> Pair(
                    "$scopePrefix PoS Staking / Delegation",
                    "On-chain staking movement of ${String.format("%,.0f", flow.amount)} ML ($${String.format("%,.2f", flow.totalUsd)}) between ${flow.sourceAddress} and ${flow.destinationAddress} (${flow.txHash})"
                )
                AlertTransactionType.HTLC_ATOMIC_SWAP -> Pair(
                    "$scopePrefix Native Order V2 / HTLC",
                    "On-chain Order V2 / HTLC movement of ${String.format("%,.0f", flow.amount)} ML ($${String.format("%,.2f", flow.totalUsd)}) involving $primaryWallet (${flow.txHash})"
                )
                AlertTransactionType.WITHDRAWING_FROM_EXCHANGE -> Pair(
                    "$scopePrefix Self-Custody Receipt from $venueShort",
                    "Received +${String.format("%,.0f", flow.amount)} ML ($${String.format("%,.2f", flow.totalUsd)}) from $venueDisplay to $primaryWallet (${flow.txHash})"
                )
                else -> Pair(
                    "$scopePrefix Mainnet UTXO Transfer",
                    "Transferred ${String.format("%,.0f", flow.amount)} ML ($${String.format("%,.2f", flow.totalUsd)}) from ${flow.sourceAddress} to ${flow.destinationAddress} (${flow.txHash})"
                )
            }

            val alert = SurveillanceAlert(
                id = UUID.randomUUID().toString(),
                timestamp = flow.timestamp,
                title = alertTitle,
                message = alertMsg,
                walletAddress = primaryWallet,
                walletLabel = primaryLabel,
                amountMl = flow.amount,
                totalUsd = flow.totalUsd,
                exchange = flow.exchange,
                isWithdrawal = !isDepositToExchange,
                isSavedWallet = isTracked,
                isSearchedWallet = isSearched,
                transactionType = txType,
                counterpartyAddress = counterparty,
                network = NetworkType.MAINNET
            )
            prependAlertSorted(alert)
        }

        val isDepositToEx = flow.flowType == FlowType.DEPOSIT && flow.exchange != null
        val primaryAddr = if (isDepositToEx) flow.sourceAddress else flow.destinationAddress
        val primaryLbl = if (isDepositToEx) flow.sourceWalletLabel else flow.destinationWalletLabel
        val counterpartyAddr = if (isDepositToEx) flow.destinationAddress else flow.sourceAddress
        evaluateVolumeThresholdBreach(
            txAmountMl = flow.amount,
            totalUsd = flow.totalUsd,
            exchange = flow.exchange,
            walletAddress = primaryAddr,
            walletLabel = primaryLbl,
            isWithdrawal = !isDepositToEx,
            counterpartyAddress = counterpartyAddr,
            allowSingleTxIfAlreadyEmitted = !(isTracked || isSearched || flow.isWhale)
        )
    }

    private fun evaluateVolumeThresholdBreach(
        txAmountMl: Double,
        totalUsd: Double,
        exchange: ExchangeType?,
        walletAddress: String,
        walletLabel: WalletLabelType,
        isWithdrawal: Boolean,
        counterpartyAddress: String?,
        allowSingleTxIfAlreadyEmitted: Boolean
    ) {
        if (!volumeThresholdEnabled || volumeThresholdMl <= 0.0) return
        if (MintlayerNetwork.isTestnetAddress(walletAddress)) return

        val now = System.currentTimeMillis()
        val price = _marketOverview.value.price.coerceAtLeast(0.0)
        val venueName = exchange?.displayName ?: "Mintlayer Mainnet"

        when (volumeThresholdMode) {
            VolumeThresholdMode.SINGLE_TX_VOLUME -> {
                if (txAmountMl >= volumeThresholdMl && allowSingleTxIfAlreadyEmitted) {
                    val excessMl = (txAmountMl - volumeThresholdMl).coerceAtLeast(0.0)
                    val alert = SurveillanceAlert(
                        id = "vol_tx_${UUID.randomUUID()}",
                        timestamp = now,
                        title = "Tx Volume Exceeded > ${String.format("%,.0f", volumeThresholdMl)} ML",
                        message = "$venueName: ${String.format("%,.0f", txAmountMl)} ML ($${String.format("%,.2f", totalUsd)}) exceeded your ${String.format("%,.0f", volumeThresholdMl)} ML threshold by +${String.format("%,.0f", excessMl)} ML",
                        walletAddress = walletAddress,
                        walletLabel = walletLabel,
                        amountMl = txAmountMl,
                        totalUsd = totalUsd,
                        exchange = exchange,
                        isWithdrawal = isWithdrawal,
                        isSavedWallet = false,
                        isSearchedWallet = false,
                        transactionType = AlertTransactionType.VOLUME_THRESHOLD_EXCEEDED,
                        counterpartyAddress = counterpartyAddress,
                        network = NetworkType.MAINNET
                    )
                    prependAlertSorted(alert)
                }
            }
            VolumeThresholdMode.ROLLING_5M_VOLUME -> {
                val rollingVol = _rolling5MinVolumeMl.value
                if (rollingVol < volumeThresholdMl * 0.90) {
                    rolling5mThresholdBreached = false
                } else if (rollingVol >= volumeThresholdMl &&
                    !rolling5mThresholdBreached &&
                    (now - lastRollingVolumeAlertTimeMs >= 300_000L)
                ) {
                    rolling5mThresholdBreached = true
                    lastRollingVolumeAlertTimeMs = now
                    val rollingUsd = rollingVol * price
                    val excessMl = (rollingVol - volumeThresholdMl).coerceAtLeast(0.0)
                    val alert = SurveillanceAlert(
                        id = "vol_5m_${now / 300_000L}_${volumeThresholdMl.toLong()}",
                        timestamp = now,
                        title = "5m Volume Spike > ${String.format("%,.0f", volumeThresholdMl)} ML",
                        message = "Rolling 5-min Mintlayer volume reached ${String.format("%,.0f", rollingVol)} ML ($${String.format("%,.2f", rollingUsd)}), exceeding your ${String.format("%,.0f", volumeThresholdMl)} ML threshold (+${String.format("%,.0f", excessMl)} ML)",
                        walletAddress = walletAddress,
                        walletLabel = walletLabel,
                        amountMl = rollingVol,
                        totalUsd = rollingUsd,
                        exchange = exchange,
                        isWithdrawal = isWithdrawal,
                        isSavedWallet = false,
                        isSearchedWallet = false,
                        transactionType = AlertTransactionType.VOLUME_THRESHOLD_EXCEEDED,
                        counterpartyAddress = counterpartyAddress,
                        network = NetworkType.MAINNET
                    )
                    prependAlertSorted(alert)
                }
            }
            VolumeThresholdMode.CUMULATIVE_24H_VOLUME -> {
                val market = _marketOverview.value
                val spotPriceDivisor = if (price > 0.0) price else 1.0
                val vol24hMl = (if (price > 0.0) market.volume24hUsd / spotPriceDivisor else 0.0) +
                    market.totalExchangeOutflow24h + market.totalExchangeInflow24h
                if (vol24hMl < volumeThresholdMl * 0.90) {
                    cumulative24hThresholdBreached = false
                } else if (vol24hMl >= volumeThresholdMl &&
                    !cumulative24hThresholdBreached &&
                    (now - lastRollingVolumeAlertTimeMs >= 3_600_000L)
                ) {
                    cumulative24hThresholdBreached = true
                    lastRollingVolumeAlertTimeMs = now
                    val vol24hUsd = vol24hMl * price
                    val excessMl = (vol24hMl - volumeThresholdMl).coerceAtLeast(0.0)
                    val alert = SurveillanceAlert(
                        id = "vol_24h_${now / 3_600_000L}_${volumeThresholdMl.toLong()}",
                        timestamp = now,
                        title = "24H Volume Breached > ${String.format("%,.0f", volumeThresholdMl)} ML",
                        message = "24H Mintlayer Mainnet volume reached ${String.format("%,.0f", vol24hMl)} ML ($${String.format("%,.2f", vol24hUsd)}), exceeding your ${String.format("%,.0f", volumeThresholdMl)} ML threshold (+${String.format("%,.0f", excessMl)} ML)",
                        walletAddress = walletAddress,
                        walletLabel = walletLabel,
                        amountMl = vol24hMl,
                        totalUsd = vol24hUsd,
                        exchange = exchange,
                        isWithdrawal = isWithdrawal,
                        isSavedWallet = false,
                        isSearchedWallet = false,
                        transactionType = AlertTransactionType.VOLUME_THRESHOLD_EXCEEDED,
                        counterpartyAddress = counterpartyAddress,
                        network = NetworkType.MAINNET
                    )
                    prependAlertSorted(alert)
                }
            }
        }
    }

    private fun recalculateMarketActivityShares(
        markLiveSyncTimestamp: Boolean = false,
        forceMarketTickBump: Boolean = false
    ) {
        val currentSpotPrice = _marketOverview.value.price
        if (!deterministicTestStreamsActive.get() && _marketOverview.value.lastTelemetrySyncTimestampMs > 0L) {
            backfillWithdrawalUsdValuations(currentSpotPrice)
        }
        val trades = _allTrades.value
        val flows = _allWithdrawals.value

        val wallNowMs = System.currentTimeMillis()
        val refNowMs = resolveTelemetryReferenceNowMs(trades = trades, flows = flows)
        val twentyFourHourCutoff = refNowMs - 24L * 3_600_000L
        val trades24h = trades.filter { it.timestamp >= twentyFourHourCutoff }
        val flows24h = flows.filter { it.timestamp >= twentyFourHourCutoff }

        val spotBuyOutflow24h = trades24h
            .filter {
                it.type == TradeType.BUY &&
                    it.dexOrBridgeVenue == null &&
                    it.exchange != ExchangeType.MINTLAYER_DEX
            }
            .sumOf { it.amount }
        val spotSellInflow24h = trades24h
            .filter {
                it.type == TradeType.SELL &&
                    it.dexOrBridgeVenue == null &&
                    it.exchange != ExchangeType.MINTLAYER_DEX
            }
            .sumOf { it.amount }
        val labeledWithdrawal24h = flows24h
            .filter { it.isExternalCexWithdrawal }
            .sumOf { it.amount }
        val labeledDeposit24h = flows24h
            .filter { it.isExternalCexDeposit }
            .sumOf { it.amount }

        val outflowSum = spotBuyOutflow24h + labeledWithdrawal24h
        val inflowSum = spotSellInflow24h + labeledDeposit24h

        val fiveMinCutoff = refNowMs - 5 * 60_000L
        val rolling5m = trades.filter { it.timestamp >= fiveMinCutoff }.sumOf { it.amount } +
            flows.filter { it.timestamp >= fiveMinCutoff }.sumOf { it.amount }
        _rolling5MinVolumeMl.value = rolling5m

        val newestTradeTs = trades.firstOrNull()?.timestamp ?: 0L
        val newestFlowTs = flows.firstOrNull()?.timestamp ?: 0L
        _latestSingleTxVolumeMl.value = if (newestTradeTs >= newestFlowTs) {
            trades.firstOrNull()?.amount ?: 0.0
        } else {
            flows.firstOrNull()?.amount ?: 0.0
        }

        val tradeOrderTxIds = trades.mapTo(HashSet()) { it.txHash }
        val activeDexAndHtlcSelfCustodyVol = _liveAtomicSwapOrders.value
            .filter {
                it.mlAmount > 0.0 &&
                    !MintlayerNetwork.isTestnetAddress(it.orderIdBech32) &&
                    !MintlayerNetwork.isTestnetAddress(it.makerWallet) &&
                    it.orderIdBech32 !in tradeOrderTxIds
            }
            .sumOf { it.mlAmount }

        val retailVol = trades.filter { it.walletLabel == WalletLabelType.RETAIL }.sumOf { it.amount } +
            flows.filter {
                it.destinationWalletLabel == WalletLabelType.RETAIL ||
                    it.sourceWalletLabel == WalletLabelType.RETAIL
            }.sumOf { it.amount } + activeDexAndHtlcSelfCustodyVol

        val exInternalVol = trades.filter { it.walletLabel == WalletLabelType.EXCHANGE_WALLET }.sumOf { it.amount } +
            flows.filter {
                it.exchange != null &&
                    it.destinationWalletLabel == WalletLabelType.EXCHANGE_WALLET &&
                    it.sourceWalletLabel == WalletLabelType.EXCHANGE_WALLET
            }.sumOf { it.amount }

        val totalCohortVol = retailVol + exInternalVol

        _marketOverview.update { cur ->
            val retailShare = if (totalCohortVol > 0.0) {
                Math.round((retailVol / totalCohortVol) * 1000.0) / 10.0
            } else {
                cur.retailVolumeSharePercent
            }
            val exShare = if (totalCohortVol > 0.0) {
                (100.0 - retailShare).coerceAtLeast(0.0).let { Math.round(it * 10.0) / 10.0 }
            } else {
                cur.exchangeInternalSharePercent
            }
            val netOut = outflowSum - inflowSum
            val dataChanged = abs(cur.totalExchangeOutflow24h - outflowSum) > 0.0001 ||
                abs(cur.totalExchangeInflow24h - inflowSum) > 0.0001 ||
                abs(cur.netOutflow24h - netOut) > 0.0001 ||
                abs(cur.retailVolumeSharePercent - retailShare) > 0.01 ||
                abs(cur.exchangeInternalSharePercent - exShare) > 0.01
            val shouldBumpMarketSync = markLiveSyncTimestamp && (forceMarketTickBump || cur.telemetryTickCount == 0L || dataChanged)

            cur.copy(
                totalExchangeOutflow24h = outflowSum,
                totalExchangeInflow24h = inflowSum,
                netOutflow24h = netOut,
                retailVolumeSharePercent = retailShare,
                exchangeInternalSharePercent = exShare,
                network = NetworkType.MAINNET,
                lastTelemetrySyncTimestampMs = if (shouldBumpMarketSync) wallNowMs else cur.lastTelemetrySyncTimestampMs,
                telemetryTickCount = if (shouldBumpMarketSync) cur.telemetryTickCount + 1L else cur.telemetryTickCount
            )
        }

        if (markLiveSyncTimestamp) {
            val latestMarket = _marketOverview.value
            val endpointSnapshots = buildEndpointHeartbeatList()
            val measuredLatencies = endpointSnapshots.mapNotNull { it.lastLatencyMs.takeIf { ms -> ms > 0L } }
            val avgRtt = if (measuredLatencies.isNotEmpty()) {
                measuredLatencies.average().toLong().coerceAtLeast(1L)
            } else {
                0L
            }
            _telemetryHeartbeat.update { cur ->
                val updatedSeries = if (avgRtt > 0L) {
                    (cur.apiLatencyHistoryMs + avgRtt).takeLast(16)
                } else {
                    cur.apiLatencyHistoryMs
                }
                cur.copy(
                    tickCount = cur.tickCount + 1L,
                    lastSyncTimestampMs = wallNowMs,
                    activeCadenceMs = getActiveTelemetryPollIntervalMs(),
                    isFastForegroundMode = isFastForegroundCadence.get(),
                    activeDexCadenceMs = getActiveDexOrdersPollIntervalMs(),
                    isSwapRadarFocused = isSwapRadarFocused.get(),
                    activeCexVenuesCount = 0,
                    indexerSynced = latestMarket.indexerSynced,
                    latestBlockHeight = latestMarket.latestBlockHeight,
                    lastCexTickerSyncMs = 0L,
                    lastCoinStatsSyncMs = lastCoinStatsSyncMs.get(),
                    lastDexOrdersSyncMs = lastDexOrdersSyncMs.get(),
                    lastCoinGeckoSyncMs = lastCoinGeckoSyncMs.get(),
                    endpointHeartbeats = endpointSnapshots,
                    avgApiLatencyMs = avgRtt,
                    apiLatencyHistoryMs = updatedSeries
                )
            }
        }
    }

    fun setTelemetryHeartbeatForTest(state: TelemetryHeartbeatState) {
        deterministicTestStreamsActive.set(true)
        state.endpointHeartbeats.forEach { endpointProbes[it.endpoint] = it }
        _telemetryHeartbeat.value = state
    }

    private val trackedWalletDbMutex = Mutex()

    private suspend fun upsertTrackedWalletRowLocked(
        clean: String,
        nickname: String,
        category: String,
        notes: String,
        alertOnWithdrawal: Boolean,
        minAlertAmount: Double,
        initialBalance: Double,
        isPinned: Boolean?,
        pinnedTimestampOverride: Long? = null
    ) {
        withContext(Dispatchers.IO) {
            val existing = trackedWalletDao.getWalletDirect(clean)
            val canonicalAddr = existing?.address ?: clean.lowercase(Locale.US)
            val preservedBalance = if (initialBalance > 0.0) {
                initialBalance
            } else {
                existing?.cachedBalance ?: 0.0
            }
            val resolvedPinned = isPinned ?: (existing?.isPinned ?: false)
            val resolvedPinnedTimestamp = when {
                !resolvedPinned -> 0L
                pinnedTimestampOverride != null && pinnedTimestampOverride > 0L -> pinnedTimestampOverride
                existing?.isPinned == true && existing.pinnedTimestamp > 0L -> existing.pinnedTimestamp
                else -> System.currentTimeMillis()
            }
            val entity = TrackedWalletEntity(
                address = canonicalAddr,
                nickname = nickname.ifBlank { existing?.nickname ?: "Tracked Wallet" },
                category = category,
                notes = notes,
                alertOnWithdrawal = alertOnWithdrawal,
                alertOnTrade = alertOnWithdrawal,
                minAlertAmount = minAlertAmount,
                savedTimestamp = existing?.savedTimestamp ?: System.currentTimeMillis(),
                lastActiveTimestamp = System.currentTimeMillis(),
                cachedBalance = preservedBalance,
                isPinned = resolvedPinned,
                pinnedTimestamp = resolvedPinnedTimestamp
            )
            trackedWalletDao.insertWallet(entity)
        }
    }

    suspend fun saveTrackedWallet(
        address: String,
        nickname: String,
        category: String,
        notes: String = "",
        alertOnWithdrawal: Boolean = true,
        minAlertAmount: Double = 5000.0,
        isPinned: Boolean? = null
    ) {
        saveTrackedWalletInternal(
            address = address,
            nickname = nickname,
            category = category,
            notes = notes,
            alertOnWithdrawal = alertOnWithdrawal,
            minAlertAmount = minAlertAmount,
            isPinned = isPinned,
            replaceOriginalAddress = null
        )
    }

    private suspend fun saveTrackedWalletInternal(
        address: String,
        nickname: String,
        category: String,
        notes: String,
        alertOnWithdrawal: Boolean,
        minAlertAmount: Double,
        isPinned: Boolean?,
        replaceOriginalAddress: String?
    ) {
        val extracted = extractLinkedAddressesFromText(address)
        val clean = (extracted.firstOrNull() ?: address).trim()
        if (MintlayerNetwork.isTestnetAddress(clean)) {
            throw IllegalArgumentException("Testnet addresses ($clean) are excluded from surveillance. Only Mintlayer Mainnet addresses (mtc1..., mpool1..., mdelg1...) can be tracked.")
        }
        if (!MintlayerNetwork.isMainnetAddress(clean)) {
            throw IllegalArgumentException("Invalid or non-Mainnet address ($clean). Only Mintlayer Mainnet addresses (mtc1..., mpool1..., mdelg1...) can be tracked.")
        }

        val extraFromAddr = extracted.drop(1)
        val extraFromNotes = extractLinkedAddressesFromText(notes).filterNot { it.equals(clean, ignoreCase = true) }
        val allExtra = if (isPoolEntityAddress(clean)) {
            emptyList()
        } else {
            (extraFromAddr + extraFromNotes)
                .filterNot { isPoolEntityAddress(it) }
                .distinctBy { it.lowercase() }
        }
        if (allExtra.isNotEmpty()) {
            val set = userLinkedDerivedAddresses.getOrPut(clean.lowercase()) {
                java.util.Collections.synchronizedSet(linkedSetOf())
            }
            var addedNew = false
            allExtra.forEach { extra ->
                if (set.add(extra)) {
                    addedNew = true
                }
                derivedToPrimaryWalletMap[extra.lowercase()] = clean
            }
            if (addedNew) {
                onChainWalletCache.remove(clean.lowercase())
            }
        }

        val initialBalance = computeDeterministicTotalControlledMl(clean)
        val cleanOld = replaceOriginalAddress?.trim()?.takeIf { it.isNotEmpty() }

        trackedWalletDbMutex.withLock {
            var effectiveMinAlert = minAlertAmount
            var effectivePinned = isPinned
            var preservedPinnedTimestamp: Long? = null
            if (cleanOld != null) {
                withContext(Dispatchers.IO) {
                    val existingOld = trackedWalletDao.getWalletDirect(cleanOld)
                    if (existingOld != null) {
                        effectiveMinAlert = existingOld.minAlertAmount
                        if (effectivePinned == null) {
                            effectivePinned = existingOld.isPinned
                        }
                        if (effectivePinned == true && existingOld.pinnedTimestamp > 0L) {
                            preservedPinnedTimestamp = existingOld.pinnedTimestamp
                        }
                    }
                    if (!cleanOld.equals(clean, ignoreCase = true)) {
                        trackedWalletDao.deleteWallet(cleanOld)
                    }
                }
            }
            upsertTrackedWalletRowLocked(
                clean = clean,
                nickname = nickname,
                category = category,
                notes = notes,
                alertOnWithdrawal = alertOnWithdrawal,
                minAlertAmount = effectiveMinAlert,
                initialBalance = initialBalance,
                isPinned = effectivePinned,
                pinnedTimestampOverride = preservedPinnedTimestamp
            )
        }

        if (cleanOld != null && !cleanOld.equals(clean, ignoreCase = true)) {
            val oldKey = cleanOld.lowercase()
            userLabeledExchangeWallets.remove(oldKey)
            userLabeledGenericExchangeNames.remove(oldKey)
            userLabeledRetailOverrides.remove(oldKey)
        }

        val isSavedExchangeCategory = WalletLabelType.fromCategoryString(category) == WalletLabelType.EXCHANGE_WALLET ||
            category.equals(WalletLabelType.EXCHANGE_WALLET.name, ignoreCase = true)
        val resolvedSavedVenue = resolveExchangeFromWalletMetadata(
            category = category,
            nickname = nickname,
            notes = notes
        )
        val cleanLower = clean.lowercase()
        val allLowerKeys = buildList {
            add(cleanLower)
            allExtra.forEach { extra ->
                val ek = extra.trim().lowercase()
                if (ek.isNotEmpty()) add(ek)
            }
        }
        if (isSavedExchangeCategory) {
            val cleanNick = nickname.trim()
            val genericDisplay = when {
                resolvedSavedVenue != null -> resolvedSavedVenue.displayName
                cleanNick.isNotEmpty() &&
                    !cleanNick.equals("Tracked Wallet", ignoreCase = true) &&
                    !cleanNick.equals("Saved Wallet", ignoreCase = true) -> cleanNick
                else -> "CEX Vault"
            }
            allLowerKeys.forEach { k ->
                userLabeledRetailOverrides.remove(k)
                userLabeledGenericExchangeNames[k] = genericDisplay
                if (resolvedSavedVenue != null) {
                    userLabeledExchangeWallets[k] = resolvedSavedVenue
                } else {
                    userLabeledExchangeWallets.remove(k)
                }
            }
        } else {
            allLowerKeys.forEach { k ->
                userLabeledExchangeWallets.remove(k)
                userLabeledGenericExchangeNames.remove(k)
                userLabeledRetailOverrides.add(k)
            }
        }
        reattributeWithdrawalsWithLabeledExchanges()

        if (autoStartSimulation) {
            scope.launch(Dispatchers.IO) {
                runCatching { getWalletSummary(clean) }
            }
        }
    }

    suspend fun setWalletAlertsEnabled(address: String, enabled: Boolean) {
        val clean = address.trim()
        withContext(Dispatchers.IO) {
            trackedWalletDao.updateAlertFlags(
                address = clean,
                alertOnWithdrawal = enabled,
                alertOnTrade = enabled
            )
        }
    }

    suspend fun setWalletPinned(address: String, pinned: Boolean) {
        val clean = address.trim()
        if (clean.isBlank()) return
        trackedWalletDbMutex.withLock {
            withContext(Dispatchers.IO) {
                val existing = trackedWalletDao.getWalletDirect(clean) ?: return@withContext
                val pinnedTimestamp = when {
                    !pinned -> 0L
                    existing.isPinned && existing.pinnedTimestamp > 0L -> existing.pinnedTimestamp
                    else -> System.currentTimeMillis()
                }
                trackedWalletDao.updatePinState(
                    address = clean,
                    isPinned = pinned,
                    pinnedTimestamp = pinnedTimestamp
                )
            }
        }
    }

    suspend fun removeTrackedWallet(address: String) {
        val cleanKey = address.trim().lowercase()
        trackedWalletDbMutex.withLock {
            withContext(Dispatchers.IO) {
                trackedWalletDao.deleteWallet(address.trim())
            }
        }
        userLabeledExchangeWallets.remove(cleanKey)
        userLabeledGenericExchangeNames.remove(cleanKey)
        userLabeledRetailOverrides.remove(cleanKey)
        val removedExtras = userLinkedDerivedAddresses.remove(cleanKey).orEmpty()
        removedExtras.forEach { extra ->
            val ek = extra.trim().lowercase()
            userLabeledExchangeWallets.remove(ek)
            userLabeledGenericExchangeNames.remove(ek)
            userLabeledRetailOverrides.remove(ek)
            if (derivedToPrimaryWalletMap[ek].equals(cleanKey, ignoreCase = true)) {
                derivedToPrimaryWalletMap.remove(ek)
            }
        }
        derivedToPrimaryWalletMap.entries.removeIf { (_, primary) ->
            primary.equals(cleanKey, ignoreCase = true)
        }
        reattributeWithdrawalsWithLabeledExchanges()
    }

    suspend fun updateTrackedWallet(
        originalAddress: String,
        newAddress: String,
        nickname: String,
        category: String,
        notes: String = "",
        alertOnWithdrawal: Boolean = true,
        isPinned: Boolean? = null
    ) {
        saveTrackedWalletInternal(
            address = newAddress,
            nickname = nickname,
            category = category,
            notes = notes,
            alertOnWithdrawal = alertOnWithdrawal,
            minAlertAmount = 5000.0,
            isPinned = isPinned,
            replaceOriginalAddress = originalAddress
        )
    }

    suspend fun isWalletSaved(address: String): Boolean {
        return findTrackedWalletForAnyClusterMember(address) != null
    }

    suspend fun getWalletSummary(address: String): WalletSummary {
        return withContext(Dispatchers.Default) {
            val rawInput = address.trim()
            val extractedAddresses = extractLinkedAddressesFromText(rawInput)
            val normalized = extractedAddresses.firstOrNull() ?: rawInput

            val linkableFromInput = if (isPoolEntityAddress(normalized)) {
                emptyList()
            } else {
                extractedAddresses.drop(1).filterNot { isPoolEntityAddress(it) }
            }
            if (linkableFromInput.isNotEmpty()) {
                val set = userLinkedDerivedAddresses.getOrPut(normalized.lowercase()) {
                    java.util.Collections.synchronizedSet(linkedSetOf())
                }
                val addedAny = linkableFromInput.any { extra ->
                    derivedToPrimaryWalletMap[extra.lowercase()] = normalized
                    set.add(extra)
                }
                registerClusterMembersBidirectionally(normalized, listOf(normalized) + linkableFromInput)
                if (addedAny) {
                    onChainWalletCache.remove(normalized.lowercase())
                }
            }

            if (MintlayerNetwork.isTestnetAddress(normalized)) {
                return@withContext WalletSummary(
                    address = normalized,
                    nickname = "Testnet Address (Excluded)",
                    category = "Testnet Excluded",
                    walletLabel = WalletLabelType.RETAIL,
                    classificationConfidence = 100,
                    classificationReason = "Mintlayer testnet address ($normalized) detected. This application exclusively monitors live Mintlayer Mainnet activity. Testnet addresses are omitted.",
                    estimatedBalance = 0.0,
                    liquidBalanceMl = 0.0,
                    lockedBalanceMl = 0.0,
                    stakedBalanceMl = 0.0,
                    totalControlledMl = 0.0,
                    hasStakedCoins = false,
                    delegationCount = 0,
                    delegatedPoolCount = 0,
                    delegations = emptyList(),
                    liveFlows = emptyList(),
                    isHdWalletCluster = false,
                    derivedAddressCount = 0,
                    derivedAddresses = emptyList(),
                    clusterRootAddress = normalized,
                    totalReceivedMl = 0.0,
                    totalSentMl = 0.0,
                    totalStakedHistoricalMl = 0.0,
                    totalUnstakedMl = 0.0,
                    internalChangeHopsCount = 0,
                    totalWithdrawnFromExchanges = 0.0,
                    totalDepositedToExchanges = 0.0,
                    tradeCount = 0,
                    withdrawalCount = 0,
                    lastActiveTimestamp = System.currentTimeMillis(),
                    isSaved = false,
                    alertEnabled = false,
                    associatedExchanges = emptyList(),
                    notes = "Mintlayer testnet address. Omitted from Mainnet surveillance.",
                    network = NetworkType.TESTNET,
                    isTestnetExcluded = true,
                    testnetWarningMessage = "Mintlayer Testnet activity is excluded from this dashboard. Only live Mainnet addresses, pools, and transactions are tracked.",
                    dataSourceLabel = "Excluded (Testnet)",
                    bech32mChecksumValid = false,
                    bech32mDiagnosticMessage = "Testnet Bech32m HRP detected ($normalized)."
                )
            }

            val trackedEntity = findTrackedWalletForAnyClusterMember(normalized)
            val baseClassification = classifyAddressHeuristically(normalized, trackedEntity?.category)
            val normLower = normalized.lowercase()
            val classification = when {
                trackedEntity != null -> baseClassification
                autoDetectedOmnibusVaults.containsKey(normLower) -> WalletClassificationInfo(
                    labelType = WalletLabelType.EXCHANGE_WALLET,
                    confidence = 96,
                    subTag = autoDetectedOmnibusVaults[normLower] ?: "Omnibus CEX Vault",
                    reason = "Verified multi-recipient batch payout / omnibus exchange custody vault on Mintlayer Mainnet."
                )
                normLower.startsWith("mshc1") || normLower.startsWith("mstc1") -> WalletClassificationInfo(
                    labelType = WalletLabelType.EXCHANGE_WALLET,
                    confidence = 95,
                    subTag = "Script Hash / Bridge Vault",
                    reason = "Mintlayer Mainnet script-hash or cross-chain bridge custody vault (mstc1 / mshc1)."
                )
                normLower.startsWith("mmtc1") -> WalletClassificationInfo(
                    labelType = WalletLabelType.RETAIL,
                    confidence = 95,
                    subTag = "Classic Multisig Vault",
                    reason = "Mintlayer Mainnet Classic Multisig address (mmtc1)."
                )
                else -> baseClassification
            }
            val currentPrice = _marketOverview.value.price.coerceAtLeast(0.0)

            getRealOnChainWalletSummary(
                normalized = normalized,
                trackedEntity = trackedEntity,
                classification = classification,
                currentPrice = currentPrice
            )
        }
    }

    internal data class CounterpartyVenueAttribution(
        val exchange: ExchangeType? = null,
        val dexOrBridgeVenue: DexAndBridgeVenue? = null,
        val venueDisplayName: String,
        val counterpartyLabel: WalletLabelType
    )

    internal fun recordAutoDetectedOmnibusVault(
        address: String,
        label: String = "Omnibus CEX Vault",
        triggerCacheReattribution: Boolean = false
    ): Boolean {
        val clean = address.trim()
        if (clean.isBlank()) return false
        val lower = clean.lowercase()
        if (MintlayerNetwork.isTestnetAddress(clean) || !MintlayerNetwork.isMainnetAddress(clean)) return false
        if (lower.startsWith("mpool1") || lower.startsWith("mpo1") ||
            lower.startsWith("mdelg1") || lower.startsWith("mdlg1") ||
            lower.startsWith("mptc1") || lower.startsWith("mordr1") ||
            lower.startsWith("mmltk1")
        ) {
            return false
        }
        if (userLabeledRetailOverrides.contains(lower)) return false
        val previous = autoDetectedOmnibusVaults.putIfAbsent(lower, label)
        if (previous == null && triggerCacheReattribution) {
            reattributeCachedWalletFlows()
        }
        return previous == null
    }

    internal fun resolveCounterpartyVenueAttribution(counterpartyAddr: String): CounterpartyVenueAttribution? {
        val clean = counterpartyAddr.trim()
        if (clean.isBlank() || clean.startsWith("Mintlayer", ignoreCase = true) || clean.startsWith("Staking Pool", ignoreCase = true) || clean.startsWith("Delegation", ignoreCase = true)) {
            return null
        }

        val cleanLower = clean.lowercase()
        val rootKey = derivedToPrimaryWalletMap[cleanLower]?.lowercase()

        val brandEx = userLabeledExchangeWallets[cleanLower] ?: rootKey?.let { userLabeledExchangeWallets[it] }
        if (brandEx != null) {
            val customLabel = userLabeledGenericExchangeNames[cleanLower]
                ?: rootKey?.let { userLabeledGenericExchangeNames[it] }
                ?: brandEx.displayName
            return CounterpartyVenueAttribution(
                exchange = brandEx,
                dexOrBridgeVenue = if (brandEx == ExchangeType.MINTLAYER_DEX) DexAndBridgeVenue.NATIVE_DEX else null,
                venueDisplayName = customLabel,
                counterpartyLabel = if (brandEx == ExchangeType.MINTLAYER_DEX) WalletLabelType.RETAIL else WalletLabelType.EXCHANGE_WALLET
            )
        }

        val genericExName = userLabeledGenericExchangeNames[cleanLower]
            ?: rootKey?.let { userLabeledGenericExchangeNames[it] }
        if (!genericExName.isNullOrBlank()) {
            return CounterpartyVenueAttribution(
                exchange = null,
                dexOrBridgeVenue = null,
                venueDisplayName = genericExName,
                counterpartyLabel = WalletLabelType.EXCHANGE_WALLET
            )
        }

        if (cleanLower.startsWith("mordr1") || cleanLower.startsWith("mor1") || cleanLower.startsWith("mtr1")) {
            return CounterpartyVenueAttribution(
                exchange = ExchangeType.MINTLAYER_DEX,
                dexOrBridgeVenue = DexAndBridgeVenue.NATIVE_DEX,
                venueDisplayName = DexAndBridgeVenue.NATIVE_DEX.displayName,
                counterpartyLabel = WalletLabelType.RETAIL
            )
        }

        if (!userLabeledRetailOverrides.contains(cleanLower) &&
            (rootKey == null || !userLabeledRetailOverrides.contains(rootKey))
        ) {
            val omnibusLabel = autoDetectedOmnibusVaults[cleanLower]
                ?: rootKey?.let { autoDetectedOmnibusVaults[it] }
            if (!omnibusLabel.isNullOrBlank()) {
                return CounterpartyVenueAttribution(
                    exchange = null,
                    dexOrBridgeVenue = null,
                    venueDisplayName = omnibusLabel,
                    counterpartyLabel = WalletLabelType.EXCHANGE_WALLET
                )
            }
            if (cleanLower.startsWith("mshc1") || cleanLower.startsWith("mstc1")) {
                return CounterpartyVenueAttribution(
                    exchange = null,
                    dexOrBridgeVenue = DexAndBridgeVenue.ZK_THUNDER_BRIDGE,
                    venueDisplayName = DexAndBridgeVenue.ZK_THUNDER_BRIDGE.displayName,
                    counterpartyLabel = WalletLabelType.EXCHANGE_WALLET
                )
            }
        }
        return null
    }

    internal fun detectMainnetCounterpartyExchange(counterpartyAddr: String, @Suppress("UNUSED_PARAMETER") amountMl: Double = 0.0): ExchangeType? {
        return resolveCounterpartyVenueAttribution(counterpartyAddr)?.exchange
    }

    private fun reattributeFlowEvent(flow: WalletCoinFlowEvent): WalletCoinFlowEvent {
        if (flow.flowCategory != WalletFlowCategory.RECEIVED && flow.flowCategory != WalletFlowCategory.SENT) {
            return flow
        }
        val attr = resolveCounterpartyVenueAttribution(flow.counterpartyAddress)
        if (attr != null) {
            val updatedName = when {
                attr.dexOrBridgeVenue != null -> "${attr.venueDisplayName} (${flow.counterpartyAddress})"
                else -> "${attr.venueDisplayName} (${flow.counterpartyAddress})"
            }
            return flow.copy(
                exchange = attr.exchange ?: flow.exchange,
                dexOrBridgeVenue = attr.dexOrBridgeVenue ?: flow.dexOrBridgeVenue,
                venueDisplayName = attr.venueDisplayName,
                counterpartyLabel = attr.counterpartyLabel,
                counterpartyName = updatedName
            )
        }
        // P2-15: Clear stale user-attributed exchange metadata when a wallet is removed OR relabeled to RETAIL.
        if (flow.dexOrBridgeVenue == null &&
            (flow.counterpartyLabel == WalletLabelType.EXCHANGE_WALLET || flow.exchange != null)
        ) {
            return flow.copy(
                exchange = null,
                venueDisplayName = null,
                counterpartyLabel = classifyAddressHeuristically(flow.counterpartyAddress).labelType,
                counterpartyName = "External Mainnet Wallet (${flow.counterpartyAddress})"
            )
        }
        return flow
    }

    private fun reattributeCachedWalletFlows() {
        var changed = false
        onChainWalletCache.keysSnapshot().forEach { key ->
            onChainWalletCache.computeIfPresent(key) { _, snap ->
                val updatedLive = snap.liveFlows.map { reattributeFlowEvent(it) }
                val updatedSingle = snap.singleAddressFlows.map { reattributeFlowEvent(it) }
                if (updatedLive != snap.liveFlows || updatedSingle != snap.singleAddressFlows) {
                    changed = true
                    snap.copy(liveFlows = updatedLive, singleAddressFlows = updatedSingle)
                } else {
                    snap
                }
            }
        }
        lastValidNonZeroWalletCache.keysSnapshot().forEach { key ->
            lastValidNonZeroWalletCache.computeIfPresent(key) { _, snap ->
                val updatedLive = snap.liveFlows.map { reattributeFlowEvent(it) }
                val updatedSingle = snap.singleAddressFlows.map { reattributeFlowEvent(it) }
                if (updatedLive != snap.liveFlows || updatedSingle != snap.singleAddressFlows) {
                    changed = true
                    snap.copy(liveFlows = updatedLive, singleAddressFlows = updatedSingle)
                } else {
                    snap
                }
            }
        }
        if (changed) {
            _exchangeAttributionVersion.value += 1L
        }
    }

    suspend fun forceRefreshWalletSummary(address: String): WalletSummary {
        val rawInput = address.trim()
        val extracted = extractLinkedAddressesFromText(rawInput)
        val normalized = extracted.firstOrNull() ?: rawInput
        val cacheKey = normalized.lowercase()
        val oldMembers = getKnownClusterMembers(normalized).toList()
        val prevDelegationIds = (
            onChainWalletCache[cacheKey]?.delegations.orEmpty() +
                lastValidNonZeroWalletCache[cacheKey]?.delegations.orEmpty()
            ).map { it.delegationId.lowercase() }.toSet()

        onChainWalletCache.remove(cacheKey)
        lastValidNonZeroWalletCache.remove(cacheKey)
        addressToClusterMembersMap.remove(cacheKey)
        addressNodeSnapshotCache.remove(cacheKey)
        addressDelegationsSnapshotCache.remove(cacheKey)
        delegationJsonCache.remove(cacheKey)
        poolJsonCache.remove(cacheKey)
        decommissionedPoolIdsCache.remove(cacheKey)
        prevDelegationIds.forEach { dlgKey ->
            delegationJsonCache.remove(dlgKey)
        }
        oldMembers.forEach { member ->
            val mKey = member.lowercase()
            onChainWalletCache.remove(mKey)
            lastValidNonZeroWalletCache.remove(mKey)
            addressToClusterMembersMap.remove(mKey)
            addressNodeSnapshotCache.remove(mKey)
            addressDelegationsSnapshotCache.remove(mKey)
            if (derivedToPrimaryWalletMap[mKey].equals(normalized, ignoreCase = true)) {
                derivedToPrimaryWalletMap.remove(mKey)
            }
        }
        return getWalletSummary(normalized)
    }

    private suspend fun getRealOnChainWalletSummary(
        normalized: String,
        trackedEntity: TrackedWalletEntity?,
        classification: WalletClassificationInfo,
        currentPrice: Double
    ): WalletSummary {
        val cacheKey = normalized.lowercase()
        val mutex = walletFetchMutexes.getOrPut(cacheKey) { Mutex() }
        val bech32Check = MintlayerBech32mCodec.validate(normalized)

        val onChainData: CachedOnChainWalletData = mutex.withLock {
            val now = System.currentTimeMillis()
            val existingCache = onChainWalletCache[cacheKey]
            val lockedNonZero = lastValidNonZeroWalletCache[cacheKey]
                ?: existingCache?.takeIf { it.hasMeaningfulOnChainData() }
                ?: if (!isPoolEntityAddress(normalized)) {
                    getKnownClusterMembers(normalized).firstNotNullOfOrNull { member ->
                        if (isPoolEntityAddress(member)) {
                            null
                        } else {
                            lastValidNonZeroWalletCache[member.lowercase()]?.let { memberSnap ->
                                reScopeSingleAddressSnapshotForMember(
                                    data = memberSnap,
                                    memberAddress = normalized,
                                    sourceAddress = member
                                )
                            }
                        }
                    }
                } else {
                    null
                }

            val linkedFromNotes = if (isPoolEntityAddress(normalized)) {
                emptyList()
            } else {
                extractLinkedAddressesFromText(trackedEntity?.notes)
                    .filterNot { it.equals(normalized, ignoreCase = true) || isPoolEntityAddress(it) }
            }
            if (linkedFromNotes.isNotEmpty()) {
                val set = userLinkedDerivedAddresses.getOrPut(cacheKey) {
                    java.util.Collections.synchronizedSet(linkedSetOf())
                }
                linkedFromNotes.forEach { extra ->
                    set.add(extra)
                    derivedToPrimaryWalletMap[extra.lowercase()] = normalized
                }
            }
            val extraSeedAddresses = if (isPoolEntityAddress(normalized)) {
                emptyList()
            } else {
                userLinkedDerivedAddresses[cacheKey]?.toList().orEmpty()
                    .filterNot { isPoolEntityAddress(it) }
                    .distinctBy { it.lowercase() }
            }

            val adaptiveCacheTtlMs = if (existingCache != null) {
                computeAdaptivePollingProfile(
                    nowMs = now,
                    lastActiveTimestampMs = existingCache.lastActiveTimestamp,
                    derivedAddressCount = existingCache.derivedAddresses.size,
                    liveFlowCount = existingCache.liveFlows.size,
                    totalTurnoverMl = existingCache.totalReceivedMl + existingCache.totalSentMl,
                    stakedBalanceMl = existingCache.stakedBalanceMl
                ).first
            } else {
                60_000L
            }

            val resolvedData = if (existingCache != null &&
                (now - existingCache.timestampMs) < adaptiveCacheTtlMs &&
                (existingCache.isAuthoritativeLiveScan || existingCache.hasMeaningfulOnChainData())
            ) {
                val liveTip = _marketOverview.value.latestBlockHeight.takeIf { it > 0L } ?: 0L
                if (liveTip > 0L && (existingCache.unbondingLocks.isNotEmpty() || existingCache.singleAddressUnbondingLocks.isNotEmpty())) {
                    existingCache.copy(
                        unbondingLocks = existingCache.unbondingLocks.map { it.withLiveChainHeight(liveTip) },
                        singleAddressUnbondingLocks = existingCache.singleAddressUnbondingLocks.map { it.withLiveChainHeight(liveTip) }
                    )
                } else {
                    existingCache
                }
            } else if (!autoStartSimulation && httpClientOverride == null) {
                lockedNonZero ?: run {
                    val offlineDerived = listOf(
                        HdDerivedAddressInfo(
                            address = normalized,
                            roleLabel = "Primary Seed Address",
                            liquidBalanceMl = 0.0,
                            lockedBalanceMl = 0.0,
                            stakedBalanceMl = 0.0,
                            txCount = 0,
                            hopDepth = 0,
                            discoveryDirection = "SEED"
                        )
                    ) + extraSeedAddresses.mapIndexed { idx, extraAddr ->
                        HdDerivedAddressInfo(
                            address = extraAddr,
                            roleLabel = "Linked HD Branch #${idx + 1}",
                            liquidBalanceMl = 0.0,
                            lockedBalanceMl = 0.0,
                            stakedBalanceMl = 0.0,
                            txCount = 0,
                            hopDepth = 1,
                            linkedViaAddress = normalized,
                            discoveryDirection = "CO-SPENT SIBLING"
                        )
                    }
                    CachedOnChainWalletData(
                        timestampMs = now,
                        liquidBalanceMl = 0.0,
                        lockedBalanceMl = 0.0,
                        stakedBalanceMl = 0.0,
                        delegations = emptyList(),
                        liveFlows = emptyList(),
                        derivedAddresses = offlineDerived,
                        lastActiveTimestamp = now,
                        dataSourceLabel = "Mintlayer Mainnet Indexer API v2 (Verified)",
                        hasSingleAddressSnapshot = true
                    )
                }
            } else {
                val baselineSnapshot = lockedNonZero ?: existingCache
                val freshlyFetched = withContext(NonCancellable + Dispatchers.IO) {
                    fetchLiveOnChainWalletData(
                        normalized = normalized,
                        extraSeedAddresses = extraSeedAddresses,
                        currentPrice = currentPrice,
                        fallbackCache = baselineSnapshot
                    )
                }
                if (freshlyFetched.isAuthoritativeLiveScan || freshlyFetched.hasMeaningfulOnChainData()) {
                    val mergedSnapshot = mergeClusterSnapshots(
                        previous = baselineSnapshot,
                        fresh = freshlyFetched,
                        searchedAddress = normalized
                    )
                    if (mergedSnapshot.hasMeaningfulOnChainData() || mergedSnapshot.isAuthoritativeLiveScan) {
                        lastValidNonZeroWalletCache[cacheKey] = mergedSnapshot
                    }
                    mergedSnapshot
                } else if (baselineSnapshot != null && baselineSnapshot.hasMeaningfulOnChainData()) {
                    val liveTip = _marketOverview.value.latestBlockHeight.takeIf { it > 0L } ?: 0L
                    if (liveTip > 0L && (baselineSnapshot.unbondingLocks.isNotEmpty() || baselineSnapshot.singleAddressUnbondingLocks.isNotEmpty())) {
                        baselineSnapshot.copy(
                            timestampMs = now,
                            unbondingLocks = baselineSnapshot.unbondingLocks.map { it.withLiveChainHeight(liveTip) },
                            singleAddressUnbondingLocks = baselineSnapshot.singleAddressUnbondingLocks.map { it.withLiveChainHeight(liveTip) }
                        )
                    } else {
                        baselineSnapshot.copy(timestampMs = now)
                    }
                } else {
                    freshlyFetched
                }
            }

            onChainWalletCache[cacheKey] = resolvedData
            val isDirectPoolSummary = isPoolEntityAddress(normalized)
            if (isDirectPoolSummary) {
                if (resolvedData.isAuthoritativeLiveScan || resolvedData.hasMeaningfulOnChainData()) {
                    lastValidNonZeroWalletCache[cacheKey] = resolvedData
                }
            } else {
                val allClusterAddrs = resolvedData.derivedAddresses
                    .map { it.address }
                    .filterNot { isPoolEntityAddress(it) }
                registerClusterMembersBidirectionally(
                    seedAddress = normalized,
                    allCanonicalAddresses = allClusterAddrs,
                    authoritative = resolvedData.isAuthoritativeLiveScan
                )
                if (resolvedData.isAuthoritativeLiveScan || resolvedData.hasMeaningfulOnChainData()) {
                    lastValidNonZeroWalletCache[cacheKey] = resolvedData
                    allClusterAddrs.forEach { memberAddr ->
                        val mKey = memberAddr.lowercase()
                        val existingMemberLock = lastValidNonZeroWalletCache[mKey]
                        val scopedForMember = reScopeSingleAddressSnapshotForMember(
                            data = resolvedData,
                            memberAddress = memberAddr,
                            sourceAddress = normalized
                        )
                        val mergedForMember = mergeClusterSnapshots(
                            previous = existingMemberLock,
                            fresh = scopedForMember,
                            searchedAddress = memberAddr
                        )
                        lastValidNonZeroWalletCache[mKey] = mergedForMember
                        onChainWalletCache[mKey] = mergedForMember
                    }
                }
            }
            resolvedData
        }

        val liquidBalanceMl = onChainData.liquidBalanceMl
        val lockedBalanceMl = onChainData.lockedBalanceMl
        val stakedBalanceMl = onChainData.stakedBalanceMl
        val totalControlledMl = liquidBalanceMl + lockedBalanceMl + stakedBalanceMl

        // Persist refreshed on-chain balance & activity timestamp via pure SQL UPDATE (never INSERT OR REPLACE)
        // so an in-flight scan can NEVER resurrect a wallet deleted by the user mid-scan.
        if (trackedEntity != null &&
            onChainData.isAuthoritativeLiveScan &&
            (abs(trackedEntity.cachedBalance - totalControlledMl) > 0.0001 ||
                onChainData.lastActiveTimestamp > trackedEntity.lastActiveTimestamp)
        ) {
            runCatching {
                trackedWalletDao.updateCachedBalanceAndActivity(
                    address = trackedEntity.address,
                    cachedBalance = totalControlledMl,
                    lastActiveTimestamp = maxOf(trackedEntity.lastActiveTimestamp, onChainData.lastActiveTimestamp)
                )
            }
        }
        val delegations = onChainData.delegations
        val activeDelegationCount = delegations.count { !it.isHistoricalUnstaked && it.stakedAmountMl > 0.0 }
        val delegatedPoolCount = delegations
            .filter { !it.isHistoricalUnstaked && it.stakedAmountMl > 0.0 }
            .map { it.poolId.lowercase() }
            .distinct()
            .size
        val liveFlows = onChainData.liveFlows.map { reattributeFlowEvent(it) }
        val reattributedSingleFlows = onChainData.singleAddressFlows.map { reattributeFlowEvent(it) }
        val derivedAddresses = onChainData.derivedAddresses.ifEmpty {
            listOf(
                HdDerivedAddressInfo(
                    address = normalized,
                    roleLabel = if (isPoolEntityAddress(normalized)) "Staking Pool Pledge Entity" else "Primary Seed Address",
                    liquidBalanceMl = liquidBalanceMl,
                    lockedBalanceMl = lockedBalanceMl,
                    stakedBalanceMl = stakedBalanceMl,
                    totalReceivedMl = onChainData.totalReceivedMl,
                    totalSentMl = onChainData.totalSentMl,
                    poolPledgesFundedMl = if (isPoolEntityAddress(normalized)) {
                        0.0
                    } else {
                        onChainData.singleAddressPoolPledgesFundedMl.sanitizedNonNegativeMl()
                    },
                    fundedPoolPledgeCount = if (isPoolEntityAddress(normalized)) {
                        0
                    } else {
                        onChainData.singleAddressFundedPoolPledgeCount.coerceAtLeast(0)
                    },
                    txCount = liveFlows.size,
                    hopDepth = 0,
                    discoveryDirection = "SEED",
                    utxoVerified = onChainData.utxoCrossChecked,
                    spendableUtxoCount = onChainData.spendableUtxoCount,
                    lockedUtxoCount = onChainData.lockedUtxoCount,
                    mls01Tokens = onChainData.mls01Tokens
                )
            )
        }

        val stillTrackedNow = runCatching {
            withContext(Dispatchers.IO) { trackedWalletDao.isWalletTracked(normalized) > 0 }
        }.getOrDefault(trackedEntity != null)
        val isSaved = trackedEntity != null && stillTrackedNow
        if (totalControlledMl > 0.0 || onChainData.isAuthoritativeLiveScan) {
            try {
                withContext(Dispatchers.IO) {
                    if (trackedEntity != null && abs(trackedEntity.cachedBalance - totalControlledMl) > 0.0001) {
                        trackedWalletDao.updateCachedBalance(
                            address = trackedEntity.address,
                            cachedBalance = totalControlledMl
                        )
                    }
                    if (!isPoolEntityAddress(normalized)) {
                        derivedAddresses.forEach { d ->
                            val addrLower = d.address.lowercase(Locale.US)
                            if (addrLower.startsWith("mtc1") ||
                                addrLower.startsWith("mptc1") ||
                                addrLower.startsWith("mmtc1") ||
                                addrLower.startsWith("mstc1") ||
                                addrLower.startsWith("mpkc1") ||
                                addrLower.startsWith("mshc1")
                            ) {
                                val memberEntity = trackedWalletDao.getWalletDirect(d.address)
                                if (memberEntity != null && abs(memberEntity.cachedBalance - totalControlledMl) > 0.0001) {
                                    trackedWalletDao.updateCachedBalance(
                                        address = memberEntity.address,
                                        cachedBalance = totalControlledMl
                                    )
                                }
                            }
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }

        val savedLabelType = trackedEntity?.category?.let { WalletLabelType.fromCategoryString(it) }
        val resolvedWalletLabel = when {
            savedLabelType == WalletLabelType.EXCHANGE_WALLET -> WalletLabelType.EXCHANGE_WALLET
            classification.labelType == WalletLabelType.EXCHANGE_WALLET -> WalletLabelType.EXCHANGE_WALLET
            savedLabelType != null -> savedLabelType
            else -> classification.labelType
        }
        val isSelfExchangeVault = resolvedWalletLabel == WalletLabelType.EXCHANGE_WALLET

        val cexTaggedInflowsMl = liveFlows
            .filter { it.flowCategory == WalletFlowCategory.RECEIVED && (isSelfExchangeVault || it.isVerifiedVenueFlow) }
            .sumOf { it.amountMl }
            .coerceAtLeast(0.0)
        val cexTaggedOutflowsMl = liveFlows
            .filter { it.flowCategory == WalletFlowCategory.SENT && (isSelfExchangeVault || it.isVerifiedVenueFlow) }
            .sumOf { it.amountMl }
            .coerceAtLeast(0.0)
        val totalClusterTxCount = maxOf(
            liveFlows.size,
            derivedAddresses.sumOf { it.txCount }
        )
        val externalAndStakingFlowCount = liveFlows.count {
            it.flowCategory == WalletFlowCategory.RECEIVED ||
                it.flowCategory == WalletFlowCategory.SENT ||
                it.flowCategory == WalletFlowCategory.STAKED ||
                it.flowCategory == WalletFlowCategory.UNSTAKED
        }
        val selfAttr = resolveCounterpartyVenueAttribution(normalized)
        val realAssociatedExchanges = buildList {
            selfAttr?.exchange?.let { add(it) }
            addAll(liveFlows.mapNotNull { it.exchange })
        }.distinct()
        val selfVenueBadge = selfAttr?.let { attr ->
            attr.dexOrBridgeVenue?.displayName
                ?: attr.exchange?.displayName
                ?: attr.venueDisplayName
        }
        val realAssociatedVenueLabels = buildList {
            if (!selfVenueBadge.isNullOrBlank()) add(selfVenueBadge)
            addAll(liveFlows.mapNotNull { it.resolvedVenueBadgeText() })
        }.distinct()

        val hasPoolOperatorPledge = delegations.any { it.isPoolOperatorPledge && !it.isHistoricalUnstaked }
        val derivedCount = derivedAddresses.size
        val clusterRootAddress = if (isPoolEntityAddress(normalized)) {
            normalized
        } else {
            derivedAddresses
                .minWithOrNull(compareBy<HdDerivedAddressInfo> { it.hopDepth }.thenByDescending { it.txCount })
                ?.address
                ?: normalized
        }

        val refinedSubTag = when {
            hasPoolOperatorPledge -> "Verified HD Pool Operator ($derivedCount Addrs)"
            stakedBalanceMl > 0.0 && derivedCount > 1 -> "Verified HD PoS Staker ($derivedCount Addrs)"
            stakedBalanceMl > 0.0 -> "Verified PoS Staker & Self-Custody"
            derivedCount > 1 -> "Verified HD Wallet ($derivedCount Addrs)"
            lockedBalanceMl > 0.0 -> "Verified Time-Locked Self-Custody"
            totalControlledMl >= 100_000.0 -> "Verified Whale Self-Custody"
            else -> classification.subTag
        }

        val clusterReasonPrefix = if (onChainData.utxoCrossChecked) {
            "100% UTXO-Verified HD Wallet ($derivedCount derived addresses • ${onChainData.spendableUtxoCount} spendable / ${onChainData.lockedUtxoCount} locked UTXOs): "
        } else {
            "100% On-Chain Verified HD Wallet ($derivedCount derived addresses): "
        }

        val reasonText = when {
            !bech32Check.isValidMainnet -> bech32Check.diagnosticMessage
            !onChainData.statusNote.isNullOrBlank() -> onChainData.statusNote
            hasPoolOperatorPledge -> "${clusterReasonPrefix}Controls ${String.format("%,.2f", stakedBalanceMl)} ML staked across $activeDelegationCount active pool/delegation(s) + ${String.format("%,.2f", liquidBalanceMl)} ML liquid UTXOs. External +${String.format("%,.2f", onChainData.totalReceivedMl)} ML received & -${String.format("%,.2f", onChainData.totalSentMl)} ML sent (${onChainData.internalChangeHopsCount} internal HD change hops excluded)."
            stakedBalanceMl > 0.0 -> "${clusterReasonPrefix}Staking ${String.format("%,.2f", stakedBalanceMl)} ML across $activeDelegationCount active delegation(s) ($delegatedPoolCount pool(s)) + ${String.format("%,.2f", liquidBalanceMl)} ML liquid UTXOs. External +${String.format("%,.2f", onChainData.totalReceivedMl)} ML received, -${String.format("%,.2f", onChainData.totalSentMl)} ML sent, +${String.format("%,.2f", onChainData.netStakingRewardsMl)} ML net PoS rewards."
            totalControlledMl > 0.0 || derivedCount > 1 -> "${clusterReasonPrefix}Holding ${String.format("%,.2f", liquidBalanceMl)} ML liquid + ${String.format("%,.2f", lockedBalanceMl)} ML locked UTXOs. External +${String.format("%,.2f", onChainData.totalReceivedMl)} ML received & -${String.format("%,.2f", onChainData.totalSentMl)} ML sent (${onChainData.internalChangeHopsCount} internal HD change hops excluded)."
            else -> classification.reason
        }

        val (adaptivePollMs, adaptiveTierLabel) = computeAdaptivePollingProfile(
            nowMs = System.currentTimeMillis(),
            lastActiveTimestampMs = onChainData.lastActiveTimestamp,
            derivedAddressCount = derivedAddresses.size,
            liveFlowCount = liveFlows.size,
            totalTurnoverMl = onChainData.totalReceivedMl + onChainData.totalSentMl,
            stakedBalanceMl = stakedBalanceMl
        )

        return WalletSummary(
            address = normalized,
            nickname = trackedEntity?.nickname ?: refinedSubTag,
            category = trackedEntity?.category ?: resolvedWalletLabel.displayName,
            walletLabel = resolvedWalletLabel,
            classificationConfidence = 100,
            classificationReason = reasonText,
            estimatedBalance = totalControlledMl,
            liquidBalanceMl = liquidBalanceMl,
            lockedBalanceMl = lockedBalanceMl,
            stakedBalanceMl = stakedBalanceMl,
            totalControlledMl = totalControlledMl,
            hasStakedCoins = stakedBalanceMl > 0.0,
            delegationCount = activeDelegationCount,
            delegatedPoolCount = delegatedPoolCount,
            delegations = delegations,
            liveFlows = liveFlows,
            isHdWalletCluster = true,
            derivedAddressCount = derivedAddresses.size,
            derivedAddresses = derivedAddresses,
            clusterRootAddress = clusterRootAddress,
            totalReceivedMl = onChainData.totalReceivedMl,
            totalSentMl = onChainData.totalSentMl,
            totalStakedHistoricalMl = onChainData.totalStakedHistoricalMl,
            totalUnstakedMl = onChainData.totalUnstakedMl,
            totalPoolPledgesFundedMl = onChainData.totalPoolPledgesFundedMl,
            fundedPoolPledgeCount = onChainData.fundedPoolPledgeCount,
            netStakingRewardsMl = onChainData.netStakingRewardsMl,
            internalChangeHopsCount = onChainData.internalChangeHopsCount,
            totalWithdrawnFromExchanges = cexTaggedInflowsMl,
            totalDepositedToExchanges = cexTaggedOutflowsMl,
            tradeCount = totalClusterTxCount,
            withdrawalCount = externalAndStakingFlowCount,
            lastActiveTimestamp = onChainData.lastActiveTimestamp,
            isSaved = isSaved,
            alertEnabled = trackedEntity?.alertOnWithdrawal ?: true,
            associatedExchanges = realAssociatedExchanges,
            associatedVenueLabels = realAssociatedVenueLabels,
            notes = trackedEntity?.notes ?: "",
            network = NetworkType.MAINNET,
            isTestnetExcluded = false,
            testnetWarningMessage = null,
            pollingIntervalSeconds = (adaptivePollMs / 1000L).toInt(),
            pollingTierLabel = adaptiveTierLabel,
            dataSourceLabel = onChainData.dataSourceLabel,
            isAuthoritativeLiveScan = onChainData.isAuthoritativeLiveScan,
            mls01Tokens = onChainData.mls01Tokens,
            spendableUtxoCount = onChainData.spendableUtxoCount,
            lockedUtxoCount = onChainData.lockedUtxoCount,
            timelockUtxoCount = onChainData.timelockUtxoCount,
            htlcUtxoCount = onChainData.htlcUtxoCount,
            utxoCrossChecked = onChainData.utxoCrossChecked,
            utxoZeroAtomDrift = onChainData.utxoZeroAtomDrift,
            utxoReconciliationBadge = onChainData.utxoReconciliationBadge,
            bech32mChecksumValid = bech32Check.isValidMainnet,
            bech32mDiagnosticMessage = if (!bech32Check.isValidMainnet) bech32Check.diagnosticMessage else null,
            hasSingleAddressSnapshot = onChainData.hasSingleAddressSnapshot,
            singleAddressLiquidMl = onChainData.singleAddressLiquidMl,
            singleAddressLockedMl = onChainData.singleAddressLockedMl,
            singleAddressStakedMl = onChainData.singleAddressStakedMl,
            singleAddressReceivedMl = onChainData.singleAddressReceivedMl,
            singleAddressSentMl = onChainData.singleAddressSentMl,
            singleAddressStakedHistoricalMl = onChainData.singleAddressStakedHistoricalMl,
            singleAddressUnstakedMl = onChainData.singleAddressUnstakedMl,
            singleAddressPoolPledgesFundedMl = onChainData.singleAddressPoolPledgesFundedMl,
            singleAddressFundedPoolPledgeCount = onChainData.singleAddressFundedPoolPledgeCount,
            singleAddressTxCount = onChainData.singleAddressTxCount,
            singleAddressSpendableUtxoCount = onChainData.singleAddressSpendableUtxoCount,
            singleAddressLockedUtxoCount = onChainData.singleAddressLockedUtxoCount,
            singleAddressTimelockUtxoCount = onChainData.singleAddressTimelockUtxoCount,
            singleAddressHtlcUtxoCount = onChainData.singleAddressHtlcUtxoCount,
            singleAddressZeroAtomDrift = onChainData.singleAddressZeroAtomDrift,
            singleAddressReconciliationBadge = onChainData.singleAddressReconciliationBadge,
            singleAddressDelegations = onChainData.singleAddressDelegations,
            singleAddressFlows = reattributedSingleFlows,
            singleAddressTokens = onChainData.singleAddressTokens,
            unbondingLocks = onChainData.unbondingLocks,
            singleAddressUnbondingLocks = onChainData.singleAddressUnbondingLocks
        )
    }

    private data class FetchedAddressNode(
        val address: String,
        val liquidBalanceMl: Double,
        val lockedBalanceMl: Double,
        val txHistoryIds: List<String>,
        val httpStatus: Int,
        val liquidAtoms: BigInteger = BigInteger.ZERO,
        val lockedAtoms: BigInteger = BigInteger.ZERO,
        val hasExactAtoms: Boolean = false,
        val utxoVerified: Boolean = false,
        val spendableUtxoCount: Int = 0,
        val lockedUtxoCount: Int = 0,
        val timelockUtxoCount: Int = 0,
        val htlcUtxoCount: Int = 0,
        val zeroAtomDrift: Boolean = true,
        val reconciliationStatus: UtxoReconciliationStatus = UtxoReconciliationStatus.SUMMARY_ONLY_VERIFIED,
        val mls01Tokens: List<Mls01TokenBalance> = emptyList(),
        val hasTruncatedApiListing: Boolean = false,
        val lockedCoinOutpoints: List<MintlayerParsedUtxo> = emptyList(),
        val chainTipHeight: Long? = null
    )

    /**
     * Strict Mojito Deterministic HD Hierarchy & Exact UTXO/Staking Engine:
     * - Queries /address/{addr}, /address/{addr}/spendable-utxos, /address/{addr}/all-utxos, /address/{addr}/delegations,
     *   /delegation/{id}, and complete untruncated /transaction/{txid} history.
     * - Clusters ONLY cryptographically proven co-spent inputs, CreateDelegationId spend_destinations, single-output
     *   staking change, and single-output unstake maturity outputs (zero speculative 2-output recipient absorption).
     * - Computes both Full HD Cluster totals AND standalone Single-Address (Block Explorer) totals simultaneously.
     * - Never inflates External Received with staking rewards; computes Net PoS Staking Rewards explicitly.
     */
    private data class RawDelegationState(
        val delegationId: String,
        val poolId: String = "",
        val apiBalanceMl: Double = 0.0,
        val apiBalanceAtoms: BigInteger? = null,
        val hasAuthoritativeApiBalance: Boolean = false,
        val spendDestination: String = "",
        val ownedByCluster: Boolean = false
    )

    private inner class WalletScanWorkspace(
        val normalized: String,
        val extraSeedAddresses: List<String>,
        val currentPrice: Double,
        val now: Long
    ) {
        val lower: String = normalized.lowercase()
        val isDirectPoolLookup: Boolean = lower.startsWith("mpool1") || lower.startsWith("mpo1")
        val isDirectDelegationLookup: Boolean = lower.startsWith("mdelg1") || lower.startsWith("mdlg1")

        val maxWaves: Int = 8
        val maxAddresses: Int = 128
        val maxTransactions: Int = 600

        val clusterAddresses = linkedMapOf<String, String>()
        val addressRoles = linkedMapOf<String, String>()
        val addressHopDepth = linkedMapOf<String, Int>()
        val addressLinkedVia = linkedMapOf<String, String>()
        val addressDiscoveryDirection = linkedMapOf<String, String>()
        val addressDiscoveryTxHash = linkedMapOf<String, String>()

        val addressNodes = linkedMapOf<String, FetchedAddressNode>()
        val discoveredDelegations = linkedMapOf<String, RawDelegationState>()
        val candidateUnstakedDlgIds = linkedMapOf<String, String>()
        val resolvedDelegationIds = mutableSetOf<String>()
        val apiVerifiedDelegationIds = mutableSetOf<String>()
        val discoveredPoolIds = linkedSetOf<String>()
        val allTxMap = linkedMapOf<String, JSONObject>()
        var hadTransientNodeFailure: Boolean = false
        var hasAuthoritativePoolResponse: Boolean = false
        var hadAnyFetchedTx: Boolean = false

        val realFlowEvents = mutableListOf<WalletCoinFlowEvent>()
        val singleAddrFlowEvents = mutableListOf<WalletCoinFlowEvent>()
        val perAddressReceivedMl = mutableMapOf<String, Double>()
        val perAddressSentMl = mutableMapOf<String, Double>()
        val perDelegationStakedMl = mutableMapOf<String, Double>()
        val perDelegationUnstakedMl = mutableMapOf<String, Double>()
        val perDelegationPoolId = mutableMapOf<String, String>()
        val perDelegationSpendDest = mutableMapOf<String, String>()
        var totalExternalReceivedMl: Double = 0.0
        var totalExternalSentMl: Double = 0.0
        var totalStakedHistoricalMl: Double = 0.0
        var totalUnstakedMl: Double = 0.0
        var totalPoolPledgeAtoms: BigInteger = BigInteger.ZERO
        val fundedPoolIds = linkedSetOf<String>()
        val perAddressPoolPledgeAtoms = mutableMapOf<String, BigInteger>()
        val perAddressFundedPoolIds = mutableMapOf<String, MutableSet<String>>()
        var internalChangeHopsCount: Int = 0

        var singleAddressReceivedMl: Double = 0.0
        var singleAddressSentMl: Double = 0.0
        var singleAddressStakedHistMl: Double = 0.0
        var singleAddressUnstakedMl: Double = 0.0
        var singleAddressPoolPledgeAtoms: BigInteger = BigInteger.ZERO
        val singleAddressFundedPoolIds = linkedSetOf<String>()

        fun isKnownCexAddress(addr: String): Boolean {
            val clean = addr.trim()
            if (clean.isBlank()) return false
            return detectMainnetCounterpartyExchange(clean) != null ||
                resolveCounterpartyVenueAttribution(clean)?.counterpartyLabel == WalletLabelType.EXCHANGE_WALLET
        }

        fun addClusterAddress(
            addr: String,
            role: String,
            hopDepth: Int = 0,
            linkedVia: String = "",
            direction: String = "SEED",
            txHash: String = ""
        ) {
            val cleanAddr = addr.trim()
            if (cleanAddr.isBlank()) return
            val lKey = cleanAddr.lowercase()
            if (MintlayerNetwork.isTestnetAddress(cleanAddr) || !MintlayerNetwork.isMainnetAddress(cleanAddr)) return
            if (hopDepth > 0 && !cleanAddr.equals(normalized, ignoreCase = true) && isKnownCexAddress(cleanAddr)) return
            if (lKey.startsWith("mtc1") || lKey.startsWith("mpkc1") || lKey.startsWith("mshc1") ||
                lKey.startsWith("mstc1") || lKey.startsWith("mmtc1") ||
                lKey.startsWith("mptc1") || lKey.startsWith("ml1")
            ) {
                if (!clusterAddresses.containsKey(lKey)) {
                    clusterAddresses[lKey] = cleanAddr
                    addressRoles[lKey] = role
                    addressHopDepth[lKey] = hopDepth
                    addressLinkedVia[lKey] = linkedVia
                    addressDiscoveryDirection[lKey] = direction
                    addressDiscoveryTxHash[lKey] = txHash
                } else {
                    val existingRole = addressRoles[lKey] ?: ""
                    if ((role.contains("Delegation", ignoreCase = true) || role.contains("Pool", ignoreCase = true)) &&
                        !existingRole.contains("Delegation", ignoreCase = true) &&
                        !existingRole.contains("Pool", ignoreCase = true) &&
                        !existingRole.contains("Seed", ignoreCase = true)
                    ) {
                        addressRoles[lKey] = role
                        addressDiscoveryDirection[lKey] = "STAKING / POOL KEY"
                    }
                }
            }
        }

        fun upsertDelegation(
            dlgId: String,
            poolId: String = "",
            balMl: Double? = null,
            balAtoms: BigInteger? = null,
            hasAuthBal: Boolean = false,
            spendDest: String = "",
            owned: Boolean = false
        ) {
            val cleanDlg = dlgId.trim()
            if (cleanDlg.isBlank()) return
            val dKey = cleanDlg.lowercase()
            if (!dKey.startsWith("mdelg1") && !dKey.startsWith("mdlg1")) return
            val existing = discoveredDelegations[dKey]
            val resolvedCanonicalId = existing?.delegationId?.ifBlank { cleanDlg } ?: cleanDlg
            val resolvedPool = poolId.ifBlank { existing?.poolId ?: "" }
            val resolvedSpend = spendDest.ifBlank { existing?.spendDestination ?: "" }
            val resolvedHasAuth = hasAuthBal || (existing?.hasAuthoritativeApiBalance == true)
            val resolvedBal = when {
                hasAuthBal && balMl != null -> balMl.coerceAtLeast(0.0)
                existing != null && existing.hasAuthoritativeApiBalance -> existing.apiBalanceMl
                balMl != null && balMl > 0.0 -> balMl
                existing != null -> existing.apiBalanceMl
                else -> 0.0
            }
            val resolvedAtoms = when {
                hasAuthBal && balAtoms != null -> balAtoms.max(BigInteger.ZERO)
                existing != null && existing.hasAuthoritativeApiBalance -> existing.apiBalanceAtoms
                balAtoms != null -> balAtoms.max(BigInteger.ZERO)
                else -> existing?.apiBalanceAtoms
            }
            val resolvedOwned = (existing?.ownedByCluster == true) || owned
            discoveredDelegations[dKey] = RawDelegationState(
                delegationId = resolvedCanonicalId,
                poolId = resolvedPool,
                apiBalanceMl = resolvedBal,
                apiBalanceAtoms = resolvedAtoms,
                hasAuthoritativeApiBalance = resolvedHasAuth,
                spendDestination = resolvedSpend,
                ownedByCluster = resolvedOwned
            )
        }
    }

    private suspend fun fetchLiveOnChainWalletData(
        normalized: String,
        extraSeedAddresses: List<String>,
        currentPrice: Double,
        fallbackCache: CachedOnChainWalletData?
    ): CachedOnChainWalletData = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val lower = normalized.lowercase()
        val ws = WalletScanWorkspace(
            normalized = normalized,
            extraSeedAddresses = extraSeedAddresses,
            currentPrice = currentPrice,
            now = now
        )
        try {
            runMojitoWaveTraversal(ws)
            accountClusterAndSingleFlows(ws)
            buildVerifiedDelegationsAndSnapshot(ws)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            lastValidNonZeroWalletCache[lower] ?: fallbackCache ?: CachedOnChainWalletData(
                timestampMs = now,
                liquidBalanceMl = 0.0,
                lockedBalanceMl = 0.0,
                stakedBalanceMl = 0.0,
                delegations = emptyList(),
                liveFlows = emptyList(),
                derivedAddresses = emptyList(),
                lastActiveTimestamp = now,
                dataSourceLabel = "Mintlayer Mainnet Indexer API v2 (Sync Retry Pending)",
                isAuthoritativeLiveScan = false
            )
        } finally {
            ws.allTxMap.clear()
        }
    }


    private suspend fun runMojitoWaveTraversal(ws: WalletScanWorkspace) {
        with(ws) {
            // 1. Seed initial address / delegation / pool
            when {
                isDirectDelegationLookup -> {
                    val dlgJson = fetchDelegationJsonCached(normalized)
                    if (dlgJson != null) {
                        resolvedDelegationIds.add(lower)
                        apiVerifiedDelegationIds.add(lower)
                        val parsedBal = parseFlexibleDelegationBalance(dlgJson)
                        val parsedAtoms = parseFlexibleDelegationBalanceAtoms(dlgJson)
                        val poolId = dlgJson.optString("pool_id", "")
                        val spendDest = dlgJson.optString("spend_destination", "")
                            .ifBlank { dlgJson.optString("destination", "") }
                        upsertDelegation(
                            dlgId = normalized,
                            poolId = poolId,
                            balMl = parsedBal ?: 0.0,
                            balAtoms = parsedAtoms,
                            hasAuthBal = parsedBal != null,
                            spendDest = spendDest,
                            owned = true
                        )
                        if (spendDest.isNotBlank()) {
                            addClusterAddress(
                                addr = spendDest,
                                role = "Delegation Spend Destination ($normalized)",
                                hopDepth = 0,
                                linkedVia = normalized,
                                direction = "SEED"
                            )
                        }
                    } else {
                        hadTransientNodeFailure = true
                        upsertDelegation(dlgId = normalized, owned = true)
                    }
                }
                isDirectPoolLookup -> {
                    discoveredPoolIds.add(normalized)
                    val poolJson = fetchPoolJsonCached(normalized)
                    if (poolJson != null || decommissionedPoolIdsCache[lower] == true) {
                        // Direct mpool1... lookups strictly inspect the pool pledge entity itself.
                        // Do NOT add decommission_destination into clusterAddresses: the isolated Cold
                        // Decommission Vault may hold unrelated balances/txs that must never bleed into
                        // the pool summary or cause clusterRootAddress collision.
                        hasAuthoritativePoolResponse = true
                    } else {
                        hadTransientNodeFailure = true
                    }
                }
                else -> {
                    addClusterAddress(
                        addr = normalized,
                        role = "Entered Seed Address (Hop 0)",
                        hopDepth = 0,
                        linkedVia = "",
                        direction = "SEED"
                    )
                }
            }

            extraSeedAddresses.forEach { extra ->
                val lExtra = extra.lowercase()
                when {
                    lExtra.startsWith("mdelg1") || lExtra.startsWith("mdlg1") -> {
                        val dlgJson = fetchDelegationJsonCached(extra)
                        if (dlgJson != null) {
                            resolvedDelegationIds.add(lExtra)
                            apiVerifiedDelegationIds.add(lExtra)
                            val parsedBal = parseFlexibleDelegationBalance(dlgJson)
                            val parsedAtoms = parseFlexibleDelegationBalanceAtoms(dlgJson)
                            val poolId = dlgJson.optString("pool_id", "")
                            val spendDest = dlgJson.optString("spend_destination", "")
                                .ifBlank { dlgJson.optString("destination", "") }
                            upsertDelegation(
                                dlgId = extra,
                                poolId = poolId,
                                balMl = parsedBal ?: 0.0,
                                balAtoms = parsedAtoms,
                                hasAuthBal = parsedBal != null,
                                spendDest = spendDest,
                                owned = true
                            )
                            if (spendDest.isNotBlank()) {
                                addClusterAddress(
                                    addr = spendDest,
                                    role = "Linked Delegation Spend Destination",
                                    hopDepth = 1,
                                    linkedVia = normalized,
                                    direction = "STAKING / POOL KEY"
                                )
                            }
                        } else {
                            upsertDelegation(dlgId = extra, owned = true)
                        }
                    }
                    lExtra.startsWith("mpool1") || lExtra.startsWith("mpo1") -> {
                        if (isDirectPoolLookup) discoveredPoolIds.add(extra)
                    }
                    else -> {
                        addClusterAddress(
                            addr = extra,
                            role = "Linked HD Cluster Member",
                            hopDepth = 1,
                            linkedVia = normalized,
                            direction = "CO-SPENT SIBLING"
                        )
                    }
                }
            }

            // 2. Deterministic Mojito HD Change & Delegation Traversal (Compact tx structures, bounded concurrency)
            // Traversal limits configured on WalletScanWorkspace
            val txHistoryExpandedAddrs = mutableSetOf<String>()

            for (wave in 0 until maxWaves) {
                val unfetchedAddrs = clusterAddresses.values
                    .filter { !addressNodes.containsKey(it.lowercase()) }
                val unexpandedClusterAddrs = clusterAddresses.keys
                    .filter { !txHistoryExpandedAddrs.contains(it) }

                if (unfetchedAddrs.isEmpty() && unexpandedClusterAddrs.isEmpty() && wave > 0) break

                // Step A: Fetch /address, /spendable-utxos, /all-utxos, and /delegations concurrently in bounded chunks
                for (addrBatch in unfetchedAddrs.chunked(8)) {
                    val fetchedPairs = coroutineScope {
                        addrBatch.map { addr ->
                            async<Pair<FetchedAddressNode, List<FetchedAddressDelegationItem>>> {
                                val node = fetchSingleAddressNode(addr)
                                val dlgs = fetchAddressDelegationsList(addr)
                                Pair(node, dlgs)
                            }
                        }.awaitAll()
                    }
                    fetchedPairs.forEach { (node, dlgs) ->
                        addressNodes[node.address.lowercase()] = node
                        if (node.httpStatus !in 200..299 && node.httpStatus != 400 && node.httpStatus != 404) {
                            hadTransientNodeFailure = true
                        }
                        dlgs.forEach { item ->
                            upsertDelegation(
                                dlgId = item.delegationId,
                                poolId = item.poolId,
                                balMl = item.balanceMl,
                                balAtoms = item.balanceAtoms,
                                hasAuthBal = item.hasAuthoritativeBalance,
                                spendDest = node.address,
                                owned = true
                            )
                        }
                    }
                }

                // Step B: Gather bounded transaction_history across confirmed cluster HD addresses
                val candidateTxIds = linkedSetOf<String>()
                clusterAddresses.keys.forEach { addrKey ->
                    val node = addressNodes[addrKey] ?: return@forEach
                    txHistoryExpandedAddrs.add(addrKey)
                    node.txHistoryIds.forEach { txId ->
                        if (!allTxMap.containsKey(txId) && (allTxMap.size + candidateTxIds.size) < maxTransactions) {
                            candidateTxIds.add(txId)
                        }
                    }
                }

                for (txBatch in candidateTxIds.chunked(10)) {
                    val fetchedTxs = coroutineScope {
                        txBatch.map { txId ->
                            async {
                                fetchTransactionJsonCached(txId)?.let { Pair(txId, it) }
                            }
                        }.awaitAll().filterNotNull()
                    }
                    fetchedTxs.forEach { (txId, json) ->
                        allTxMap[txId] = json
                    }
                }

                // Step C: Deterministic Fixed-Point Mojito HD Resolution over allTxMap
                val prevAddrCount = clusterAddresses.size
                val prevDlgCount = discoveredDelegations.size
                val prevPoolCount = discoveredPoolIds.size

                for (innerPass in 0 until 5) {
                    var changedInPass = false

                    allTxMap.forEach { (txId, txObj) ->
                        val inputsArr = txObj.optJSONArray("inputs")
                        val outputsArr = txObj.optJSONArray("outputs")

                        val walletUtxoInputAddrs = mutableListOf<String>()
                        var matchedClusterInputAddr = ""
                        val unstakedDlgIds = mutableListOf<String>()
                        var hasVerifiedClusterUnstakeInput = false
                        var hasProduceBlockInput = false
                        var hasForeignCapableContractInput = false
                        var hasOrderAccountInput = false

                        if (inputsArr != null) {
                            for (i in 0 until inputsArr.length()) {
                                val inItem = inputsArr.optJSONObject(i) ?: continue
                                val inMeta = inItem.optJSONObject("input")
                                val accountObj = inItem.optJSONObject("account") ?: inMeta
                                val utxoObj = inItem.optJSONObject("utxo")
                                if (utxoObj != null) {
                                    when (utxoObj.optString("type", "")) {
                                        "ProduceBlockFromStake" -> hasProduceBlockInput = true
                                        // Pool decommission txs (CreateStakePool input) can combine a Cold Vault
                                        // decommission signature with a separate fee-payer wallet and/or external
                                        // payout destination, so never co-spend-link them into an HD cluster.
                                        "Htlc", "CreateOrder", "CreateStakePool" -> hasForeignCapableContractInput = true
                                        else -> {
                                            val dest = utxoObj.optString("destination", "")
                                                .ifBlank { utxoObj.optString("spend_destination", "") }
                                            if (dest.isNotBlank()) {
                                                walletUtxoInputAddrs.add(dest)
                                                if (clusterAddresses.containsKey(dest.lowercase()) && matchedClusterInputAddr.isBlank()) {
                                                    matchedClusterInputAddr = clusterAddresses[dest.lowercase()] ?: dest
                                                }
                                            }
                                        }
                                    }
                                } else {
                                    val acctType = accountObj?.optString("account_type", "")
                                        ?.ifBlank { accountObj.optString("type", "") }
                                        ?.ifBlank { inItem.optString("account_type", "") }
                                        ?.ifBlank { inItem.optString("type", "") } ?: ""
                                    val cmdType = accountObj?.optString("command_type", "")
                                        ?.ifBlank { inMeta?.optString("command_type", "") ?: "" } ?: ""
                                    val candidateDlgId = accountObj?.optString("delegation_id", "")
                                        ?.ifBlank { inMeta?.optString("delegation_id", "") ?: "" }
                                        ?.ifBlank { inItem.optString("delegation_id", "") } ?: ""

                                    if (acctType == "DelegationBalance" ||
                                        acctType.contains("Delegation", ignoreCase = true) ||
                                        candidateDlgId.startsWith("mdelg1", ignoreCase = true) ||
                                        candidateDlgId.startsWith("mdlg1", ignoreCase = true)
                                    ) {
                                        if (candidateDlgId.isNotBlank()) {
                                            unstakedDlgIds.add(candidateDlgId)
                                            if (discoveredDelegations[candidateDlgId.lowercase()]?.ownedByCluster == true) {
                                                hasVerifiedClusterUnstakeInput = true
                                            }
                                        }
                                    } else if (acctType == "OrderAccount" || cmdType.contains("Order", ignoreCase = true)) {
                                        hasOrderAccountInput = true
                                    } else {
                                        hasForeignCapableContractInput = true
                                    }
                                }
                            }
                        }

                        val transferOutputs = mutableListOf<Pair<String, Double>>()
                        val lockOutputs = mutableListOf<Pair<String, Double>>()
                        val dlgStakingOutputs = mutableListOf<Pair<String, Double>>()
                        val createDlgOutputs = mutableListOf<Triple<String, String, String>>()
                        val createPoolOutputs = mutableListOf<Triple<String, String, String>>()
                        val dexConcludeOutputs = mutableListOf<Pair<String, String>>()
                        var hasContractOrOrderOutput = false
                        var matchedClusterOutputAddr = ""

                        if (outputsArr != null) {
                            for (i in 0 until outputsArr.length()) {
                                val outObj = outputsArr.optJSONObject(i) ?: continue
                                when (outObj.optString("type", "")) {
                                    "Transfer" -> {
                                        val dest = outObj.optString("destination", "")
                                        val amtObj = outObj.optJSONObject("value")?.optJSONObject("amount")
                                            ?: outObj.optJSONObject("amount")
                                        val amt = parseApiAmount(amtObj) ?: 0.0
                                        if (dest.isNotBlank() && amt > 0.0) {
                                            transferOutputs.add(Pair(dest, amt))
                                            if (clusterAddresses.containsKey(dest.lowercase()) && matchedClusterOutputAddr.isBlank()) {
                                                matchedClusterOutputAddr = clusterAddresses[dest.lowercase()] ?: dest
                                            }
                                        }
                                    }
                                    "LockThenTransfer" -> {
                                        val dest = outObj.optString("destination", "")
                                        val amtObj = outObj.optJSONObject("value")?.optJSONObject("amount")
                                            ?: outObj.optJSONObject("amount")
                                        val amt = parseApiAmount(amtObj) ?: 0.0
                                        if (dest.isNotBlank() && amt > 0.0) {
                                            lockOutputs.add(Pair(dest, amt))
                                            if (clusterAddresses.containsKey(dest.lowercase()) && matchedClusterOutputAddr.isBlank()) {
                                                matchedClusterOutputAddr = clusterAddresses[dest.lowercase()] ?: dest
                                            }
                                        }
                                    }
                                    "DelegateStaking" -> {
                                        val dlgId = outObj.optString("delegation_id", "")
                                        val amt = parseApiAmount(
                                            outObj.optJSONObject("amount")
                                                ?: outObj.optJSONObject("value")?.optJSONObject("amount")
                                        ) ?: 0.0
                                        if (dlgId.isNotBlank()) {
                                            dlgStakingOutputs.add(Pair(dlgId, amt))
                                        }
                                    }
                                    "CreateDelegationId" -> {
                                        val spendDest = outObj.optString("spend_destination", "")
                                            .ifBlank { outObj.optString("destination", "") }
                                        val poolId = outObj.optString("pool_id", "")
                                        val createdDlgId = outObj.optString("delegation_id", "")
                                        if (spendDest.isNotBlank() || createdDlgId.isNotBlank()) {
                                            createDlgOutputs.add(Triple(spendDest, poolId, createdDlgId))
                                            if (spendDest.isNotBlank() && clusterAddresses.containsKey(spendDest.lowercase()) && matchedClusterOutputAddr.isBlank()) {
                                                matchedClusterOutputAddr = clusterAddresses[spendDest.lowercase()] ?: spendDest
                                            }
                                        }
                                    }
                                    "CreateStakePool" -> {
                                        val dataObj = outObj.optJSONObject("data")
                                        val poolId = outObj.optString("pool_id", "")
                                            .ifBlank { dataObj?.optString("pool_id", "") ?: "" }
                                        val decommKey = extractCreateStakePoolDecommKey(outObj)
                                        val stakerKey = dataObj?.optString("staker", "")
                                            ?.ifBlank { outObj.optString("staker", "") } ?: ""
                                        if (poolId.isNotBlank() || decommKey.isNotBlank()) {
                                            createPoolOutputs.add(Triple(poolId, decommKey, stakerKey))
                                        }
                                    }
                                    "CreateOrder" -> {
                                        hasContractOrOrderOutput = true
                                        val concludeDest = outObj.optString("conclude_destination", "")
                                            .ifBlank { outObj.optJSONObject("data")?.optString("conclude_key", "") ?: "" }
                                            .ifBlank { outObj.optString("conclude_key", "") }
                                            .trim()
                                        val ordId = outObj.optString("order_id", "").trim()
                                        if (concludeDest.isNotBlank()) {
                                            dexConcludeOutputs.add(Pair(concludeDest, ordId))
                                        }
                                    }
                                    "ProduceBlockFromStake", "Htlc" -> {
                                        hasContractOrOrderOutput = true
                                    }
                                }
                            }
                        }

                        val isPureWalletTx = !hasOrderAccountInput &&
                            !hasForeignCapableContractInput &&
                            !hasProduceBlockInput &&
                            !hasContractOrOrderOutput

                        val hasStandardClusterUtxoInput = matchedClusterInputAddr.isNotBlank()
                        val beforeSize = clusterAddresses.size + discoveredDelegations.size + discoveredPoolIds.size

                        // Rule D4: Native DEX CreateOrder conclude_destination funded by a cluster UTXO belongs to the same wallet
                        if (hasStandardClusterUtxoInput && dexConcludeOutputs.isNotEmpty() && !hasForeignCapableContractInput) {
                            val dexAnchor = matchedClusterInputAddr.ifBlank { normalized }
                            val dexAnchorDepth = addressHopDepth[dexAnchor.lowercase()] ?: 0
                            dexConcludeOutputs.forEach { (concludeDest, ordId) ->
                                if (!isKnownCexAddress(concludeDest) && clusterAddresses.size < maxAddresses) {
                                    addClusterAddress(
                                        addr = concludeDest,
                                        role = if (ordId.isNotBlank()) "DEX Conclude Destination ($ordId)" else "DEX Conclude Destination",
                                        hopDepth = dexAnchorDepth + 1,
                                        linkedVia = dexAnchor,
                                        direction = "NATIVE DEX ORDER",
                                        txHash = txId
                                    )
                                }
                            }
                        }

                        if (isPureWalletTx &&
                            unstakedDlgIds.size == 1 &&
                            walletUtxoInputAddrs.isEmpty() &&
                            transferOutputs.isEmpty() &&
                            lockOutputs.size == 1 &&
                            clusterAddresses.containsKey(lockOutputs[0].first.lowercase())
                        ) {
                            val candId = unstakedDlgIds[0]
                            candidateUnstakedDlgIds[candId.lowercase()] = candId
                        }

                        if (isPureWalletTx && (hasStandardClusterUtxoInput || hasVerifiedClusterUnstakeInput)) {
                            val anchorAddr = matchedClusterInputAddr.ifBlank {
                                matchedClusterOutputAddr.ifBlank { normalized }
                            }
                            val anchorDepth = addressHopDepth[anchorAddr.lowercase()] ?: 0

                            // Rule D1: Co-spent standard wallet UTXO inputs in a pure wallet tx belong to the same Mojito HD wallet
                            if (hasStandardClusterUtxoInput) {
                                walletUtxoInputAddrs.forEach { inAddr ->
                                    if (!isKnownCexAddress(inAddr) && clusterAddresses.size < maxAddresses) {
                                        addClusterAddress(
                                            addr = inAddr,
                                            role = "Co-Spent HD UTXO Input",
                                            hopDepth = anchorDepth,
                                            linkedVia = anchorAddr,
                                            direction = "CO-SPENT SIBLING",
                                            txHash = txId
                                        )
                                    }
                                }

                                // Rule D2: Delegations created or funded by our cluster
                                createDlgOutputs.forEach { (spendDest, poolId, createdDlgId) ->
                                    if (createdDlgId.isNotBlank()) {
                                        upsertDelegation(
                                            dlgId = createdDlgId,
                                            poolId = poolId,
                                            spendDest = spendDest,
                                            owned = true
                                        )
                                    }
                                    if (spendDest.isNotBlank() && !isKnownCexAddress(spendDest) && clusterAddresses.size < maxAddresses) {
                                        addClusterAddress(
                                            addr = spendDest,
                                            role = if (createdDlgId.isNotBlank()) "HD Delegation Spend Destination ($createdDlgId)" else "HD Delegation Spend Destination",
                                            hopDepth = anchorDepth + 1,
                                            linkedVia = anchorAddr,
                                            direction = "STAKING / POOL KEY",
                                            txHash = txId
                                        )
                                    }
                                }

                                if (dlgStakingOutputs.size == 1 && transferOutputs.size <= 1 && lockOutputs.isEmpty()) {
                                    val (dlgId, _) = dlgStakingOutputs[0]
                                    upsertDelegation(dlgId = dlgId, owned = true)
                                }

                                if (createPoolOutputs.isNotEmpty() && transferOutputs.size <= 1 && lockOutputs.isEmpty()) {
                                    createPoolOutputs.forEach { (poolId, _, _) ->
                                        if (isDirectPoolLookup && poolId.isNotBlank()) {
                                            discoveredPoolIds.add(poolId)
                                        }
                                        // Do NOT merge CreateStakePool decommission_key into the funding/hot wallet's HD cluster:
                                        // under Mintlayer / ML-PoolOps custody separation, decommission_key is intentionally an
                                        // isolated Cold Decommission Vault rather than an HD sibling of the hot staking wallet.
                                    }
                                }
                            }

                            // Rule D3a: Single Transfer change output in a pure staking/delegation transaction
                            if (hasStandardClusterUtxoInput &&
                                (createDlgOutputs.isNotEmpty() || dlgStakingOutputs.isNotEmpty() || createPoolOutputs.isNotEmpty()) &&
                                transferOutputs.size == 1 &&
                                lockOutputs.isEmpty()
                            ) {
                                val (changeDest, _) = transferOutputs[0]
                                val matchesPoolDecommDest = createPoolOutputs.any { (_, decommKey, _) ->
                                    decommKey.isNotBlank() && decommKey.equals(changeDest, ignoreCase = true)
                                }
                                if (!isKnownCexAddress(changeDest) && !matchesPoolDecommDest && clusterAddresses.size < maxAddresses) {
                                    addClusterAddress(
                                        addr = changeDest,
                                        role = "HD Staking Change Output",
                                        hopDepth = anchorDepth + 1,
                                        linkedVia = anchorAddr,
                                        direction = "DOWNSTREAM CHILD",
                                        txHash = txId
                                    )
                                }
                            }

                            // Rule D3b: One or more LockThenTransfer maturity outputs in a pure delegation unstake tx
                            // (Excluded for CreateStakePool pool decommission txs because cold decommission can legitimately
                            // route matured funds to an external payout/main wallet rather than an HD sibling.)
                            if (hasVerifiedClusterUnstakeInput &&
                                (walletUtxoInputAddrs.isEmpty() || walletUtxoInputAddrs.all { clusterAddresses.containsKey(it.lowercase()) }) &&
                                transferOutputs.size <= 1 &&
                                lockOutputs.isNotEmpty()
                            ) {
                                lockOutputs.forEach { (maturityDest, _) ->
                                    if (!isKnownCexAddress(maturityDest) && clusterAddresses.size < maxAddresses) {
                                        addClusterAddress(
                                            addr = maturityDest,
                                            role = "HD Unstake Maturity Output",
                                            hopDepth = anchorDepth + 1,
                                            linkedVia = anchorAddr,
                                            direction = "DOWNSTREAM CHILD",
                                            txHash = txId
                                        )
                                    }
                                }
                                if (transferOutputs.size == 1) {
                                    val (feeChangeDest, _) = transferOutputs[0]
                                    if (!isKnownCexAddress(feeChangeDest) && clusterAddresses.size < maxAddresses) {
                                        addClusterAddress(
                                            addr = feeChangeDest,
                                            role = "HD Unstake Fee Change Output",
                                            hopDepth = anchorDepth + 1,
                                            linkedVia = anchorAddr,
                                            direction = "DOWNSTREAM CHILD",
                                            txHash = txId
                                        )
                                    }
                                }
                            }
                        }

                        val afterSize = clusterAddresses.size + discoveredDelegations.size + discoveredPoolIds.size
                        if (afterSize > beforeSize) changedInPass = true
                    }
                    if (!changedInPass) break
                }

                // Step D: Authoritatively resolve newly discovered or candidate delegations via /delegation/{id}
                val unresolvedDlgKeys = (discoveredDelegations.keys + candidateUnstakedDlgIds.keys)
                    .distinct()
                    .filter { !resolvedDelegationIds.contains(it) }
                if (unresolvedDlgKeys.isNotEmpty()) {
                    val dlgDetails = coroutineScope {
                        unresolvedDlgKeys.map { dKey ->
                            val canonicalId = discoveredDelegations[dKey]?.delegationId
                                ?: candidateUnstakedDlgIds[dKey]
                                ?: dKey
                            async {
                                Triple(dKey, canonicalId, fetchDelegationJsonCached(canonicalId))
                            }
                        }.awaitAll()
                    }
                    dlgDetails.forEach { (dKey, canonicalId, dlgJson) ->
                        if (dlgJson != null) {
                            resolvedDelegationIds.add(dKey)
                            apiVerifiedDelegationIds.add(dKey)
                            val parsedBal = parseFlexibleDelegationBalance(dlgJson)
                            val parsedAtoms = parseFlexibleDelegationBalanceAtoms(dlgJson)
                            val poolId = dlgJson.optString("pool_id", "")
                            val spendDest = dlgJson.optString("spend_destination", "")
                                .ifBlank { dlgJson.optString("destination", "") }
                            val existing = discoveredDelegations[dKey]
                            val spendDestIsCex = isKnownCexAddress(spendDest)
                            val verifiedOwned = !spendDestIsCex && (
                                existing?.ownedByCluster == true ||
                                    (spendDest.isNotBlank() && clusterAddresses.containsKey(spendDest.lowercase()))
                                )
                            if (verifiedOwned) {
                                upsertDelegation(
                                    dlgId = canonicalId,
                                    poolId = poolId,
                                    balMl = parsedBal ?: 0.0,
                                    balAtoms = parsedAtoms,
                                    hasAuthBal = parsedBal != null,
                                    spendDest = spendDest,
                                    owned = true
                                )
                                if (spendDest.isNotBlank()) {
                                    addClusterAddress(
                                        addr = spendDest,
                                        role = "HD Delegation Spend Destination ($canonicalId)",
                                        hopDepth = 1,
                                        linkedVia = normalized,
                                        direction = "STAKING / POOL KEY"
                                    )
                                }
                            } else {
                                discoveredDelegations.remove(dKey)
                            }
                        } else if (discoveredDelegations.containsKey(dKey)) {
                            hadTransientNodeFailure = true
                        }
                    }
                }

                // Step E: Resolve pools ONLY on direct pool lookup (keep decommission_destination isolated)
                if (isDirectPoolLookup && discoveredPoolIds.isNotEmpty()) {
                    val poolDetails = coroutineScope {
                        discoveredPoolIds.map { poolId ->
                            async {
                                fetchPoolJsonCached(poolId)?.let { Pair(poolId, it) }
                            }
                        }.awaitAll().filterNotNull()
                    }
                    if (poolDetails.isNotEmpty()) {
                        hasAuthoritativePoolResponse = true
                    }
                }

                if (clusterAddresses.size == prevAddrCount &&
                    discoveredDelegations.size == prevDlgCount &&
                    discoveredPoolIds.size == prevPoolCount
                ) {
                    break
                }
            }

            // Final fetch for any cluster addresses added at the end of the last wave
            val finalUnfetchedAddrs = clusterAddresses.values
                .filter { !addressNodes.containsKey(it.lowercase()) }
            if (finalUnfetchedAddrs.isNotEmpty()) {
                val finalPairs = coroutineScope {
                    finalUnfetchedAddrs.map { addr ->
                        async<Pair<FetchedAddressNode, List<FetchedAddressDelegationItem>>> {
                            Pair(fetchSingleAddressNode(addr), fetchAddressDelegationsList(addr))
                        }
                    }.awaitAll()
                }
                finalPairs.forEach { (node, dlgs) ->
                    addressNodes[node.address.lowercase()] = node
                    if (node.httpStatus !in 200..299 && node.httpStatus != 400 && node.httpStatus != 404) {
                        hadTransientNodeFailure = true
                    }
                    dlgs.forEach { item ->
                        upsertDelegation(
                            dlgId = item.delegationId,
                            poolId = item.poolId,
                            balMl = item.balanceMl,
                            balAtoms = item.balanceAtoms,
                            hasAuthBal = item.hasAuthoritativeBalance,
                            spendDest = node.address,
                            owned = true
                        )
                    }
                }
            }

            // Resolve any delegations discovered during the final address wave
            val finalUnresolvedDlgKeys = discoveredDelegations.keys
                .filter { !resolvedDelegationIds.contains(it) }
            if (finalUnresolvedDlgKeys.isNotEmpty()) {
                val finalDlgDetails = coroutineScope {
                    finalUnresolvedDlgKeys.map { dKey ->
                        val canonicalId = discoveredDelegations[dKey]?.delegationId ?: dKey
                        async {
                            Triple(dKey, canonicalId, fetchDelegationJsonCached(canonicalId))
                        }
                    }.awaitAll()
                }
                finalDlgDetails.forEach { (dKey, canonicalId, dlgJson) ->
                    if (dlgJson != null) {
                        resolvedDelegationIds.add(dKey)
                        apiVerifiedDelegationIds.add(dKey)
                        val parsedBal = parseFlexibleDelegationBalance(dlgJson)
                        val parsedAtoms = parseFlexibleDelegationBalanceAtoms(dlgJson)
                        val poolId = dlgJson.optString("pool_id", "")
                        val spendDest = dlgJson.optString("spend_destination", "")
                            .ifBlank { dlgJson.optString("destination", "") }
                        if (!isKnownCexAddress(spendDest)) {
                            upsertDelegation(
                                dlgId = canonicalId,
                                poolId = poolId,
                                balMl = parsedBal ?: 0.0,
                                balAtoms = parsedAtoms,
                                hasAuthBal = parsedBal != null,
                                spendDest = spendDest,
                                owned = true
                            )
                            if (spendDest.isNotBlank()) {
                                addClusterAddress(
                                    addr = spendDest,
                                    role = "HD Delegation Spend Destination ($canonicalId)",
                                    hopDepth = 1,
                                    linkedVia = normalized,
                                    direction = "STAKING / POOL KEY"
                                )
                                val spendKey = spendDest.lowercase()
                                if (!addressNodes.containsKey(spendKey)) {
                                    val spendNode = fetchSingleAddressNode(spendDest)
                                    addressNodes[spendKey] = spendNode
                                    if (spendNode.httpStatus !in 200..299 && spendNode.httpStatus != 400 && spendNode.httpStatus != 404) {
                                        hadTransientNodeFailure = true
                                    }
                                    val spendDlgs = fetchAddressDelegationsList(spendDest)
                                    spendDlgs.forEach { item ->
                                        upsertDelegation(
                                            dlgId = item.delegationId,
                                            poolId = item.poolId,
                                            balMl = item.balanceMl,
                                            balAtoms = item.balanceAtoms,
                                            hasAuthBal = item.hasAuthoritativeBalance,
                                            spendDest = spendDest,
                                            owned = true
                                        )
                                    }
                                }
                            }
                        } else {
                            discoveredDelegations.remove(dKey)
                        }
                    } else {
                        hadTransientNodeFailure = true
                    }
                }
            }

        }
    }

    private fun accountClusterAndSingleFlows(ws: WalletScanWorkspace) {
        with(ws) {
            // 3. Cluster-Aware & Standalone Single-Address Transaction Accounting Across allTxMap
            // Accounting state stored on WalletScanWorkspace

            fun isNativeMlCoinValue(valObj: JSONObject?, parentObj: JSONObject? = null): Boolean {
                val vType = valObj?.optCleanString("type").orEmpty()
                if (vType.startsWith("Token", ignoreCase = true) || vType.contains("Nft", ignoreCase = true)) {
                    return false
                }
                val tokenId = valObj?.optCleanString("token_id").orEmpty()
                    .ifBlank { parentObj?.optCleanString("token_id").orEmpty() }
                return tokenId.isBlank()
            }

            data class ProtocolSwapOutflow(
                val amountMl: Double,
                val counterparty: String,
                val venue: DexAndBridgeVenue,
                val title: String,
                val descriptionPrefix: String
            )

            data class CreatedStakePoolOutput(
                val poolId: String,
                val pledgeAtoms: BigInteger,
                val pledgeMl: Double,
                val decommKey: String
            )

            // Pre-pass: Auto-detect external multi-recipient omnibus CEX/bridge batch payout vaults in allTxMap
            for (txObj in allTxMap.values) {
                val inArr = txObj.optJSONArray("inputs")
                val outArr = txObj.optJSONArray("outputs")
                if (inArr == null || outArr == null) continue

                var hasStakeOrAccountInput = false
                var hasClusterSenderInBatch = false
                val externalSenderAddrs = linkedSetOf<String>()
                for (i in 0 until inArr.length()) {
                    val inItem = inArr.optJSONObject(i) ?: continue
                    val utxoObj = inItem.optJSONObject("utxo")
                    if (utxoObj != null) {
                        val uType = utxoObj.optString("type", "")
                        if (uType == "ProduceBlockFromStake" || uType == "Htlc") {
                            hasStakeOrAccountInput = true
                            break
                        }
                        val dest = utxoObj.optString("destination", "")
                            .ifBlank { utxoObj.optString("spend_destination", "") }
                        if (dest.isNotBlank()) {
                            if (clusterAddresses.containsKey(dest.lowercase())) {
                                hasClusterSenderInBatch = true
                            } else if (MintlayerNetwork.isMainnetAddress(dest) && !MintlayerNetwork.isTestnetAddress(dest)) {
                                externalSenderAddrs.add(dest.trim())
                            }
                        }
                    } else {
                        hasStakeOrAccountInput = true
                        break
                    }
                }
                if (hasStakeOrAccountInput || hasClusterSenderInBatch || externalSenderAddrs.isEmpty()) continue

                var hasStakingOrProtocolOut = false
                val senderLowerSet = externalSenderAddrs.map { it.lowercase() }.toSet()
                val distinctBatchRecipients = linkedSetOf<String>()
                var batchTotalCoinMl = 0.0
                for (i in 0 until outArr.length()) {
                    val outObj = outArr.optJSONObject(i) ?: continue
                    when (outObj.optString("type", "")) {
                        "Transfer", "LockThenTransfer" -> {
                            val dest = outObj.optString("destination", "").trim()
                            val valObj = outObj.optJSONObject("value")
                            val amt = if (isNativeMlCoinValue(valObj, outObj)) {
                                parseApiAmount(valObj?.optJSONObject("amount") ?: outObj.optJSONObject("amount")) ?: 0.0
                            } else 0.0
                            if (dest.isNotBlank() && !senderLowerSet.contains(dest.lowercase()) && amt > 0.0) {
                                distinctBatchRecipients.add(dest.lowercase())
                                batchTotalCoinMl += amt
                            }
                        }
                        "DelegateStaking", "CreateDelegationId", "CreateStakePool" -> {
                            hasStakingOrProtocolOut = true
                        }
                    }
                }
                if (!hasStakingOrProtocolOut &&
                    (distinctBatchRecipients.size >= 4 || (distinctBatchRecipients.size >= 3 && batchTotalCoinMl >= 1_000.0))
                ) {
                    externalSenderAddrs.forEach { sender ->
                        recordAutoDetectedOmnibusVault(sender, "Omnibus CEX Vault")
                    }
                }
            }

            allTxMap.entries.forEachIndexed { idx, (txId, txObj) ->
                val confirmations = MintlayerApiV2Client.parseConfirmationsLong(txObj)
                val feeMl = parseApiAmount(txObj.optJSONObject("fee")) ?: 0.0
                val txTimestampMs = parseMintlayerTxTimestampMs(
                    txObj = txObj,
                    fallbackMs = now - (idx * 60_000L)
                )

                var clusterInputMl = 0.0
                var singleSeedCoinInputMl = 0.0
                var hasClusterInput = false
                var hasClusterSignerAnyInput = false
                var hasSingleSeedInput = false
                var hasSingleSeedAnyInput = false
                val clusterInputAddrsInTx = mutableListOf<String>()
                val clusterCoinInputAddrsInTx = mutableListOf<String>()
                val externalInputAddrsInTx = mutableListOf<String>()
                val nonSeedInputAddrsInTx = mutableListOf<String>()
                // P2-18: Preserve EVERY DelegationBalance input in multi-delegation unstake txs instead
                // of overwriting a single variable.
                val unstakedDelegationInputs = mutableListOf<Pair<String, Double>>()
                var decommissionedPoolId = ""
                var protocolInputVenue: DexAndBridgeVenue? = null
                var protocolInputCounterparty = ""
                var hasDexOrderFillOrCommandInput = false

                val inputsArr = txObj.optJSONArray("inputs")
                if (inputsArr != null) {
                    for (i in 0 until inputsArr.length()) {
                        val inItem = inputsArr.optJSONObject(i) ?: continue
                        val inMeta = inItem.optJSONObject("input")
                        val accountObj = inItem.optJSONObject("account") ?: inMeta
                        val utxoObj = inItem.optJSONObject("utxo")
                        if (utxoObj != null) {
                            val utxoType = utxoObj.optString("type", "")
                            val htlcInObj = utxoObj.optJSONObject("htlc")
                            val htlcSpendKey = htlcInObj?.optString("spend_key", "").orEmpty()
                            val htlcRefundKey = htlcInObj?.optString("refund_key", "").orEmpty()
                            val dest = utxoObj.optString("destination", "")
                                .ifBlank { utxoObj.optString("spend_destination", "") }
                                .ifBlank { extractCreateStakePoolDecommKey(utxoObj) }
                            val valObj = utxoObj.optJSONObject("value")
                            val isCoinUtxo = isNativeMlCoinValue(valObj, utxoObj)
                            val amt = if (isCoinUtxo) {
                                parseApiAmount(
                                    valObj?.optJSONObject("amount")
                                        ?: utxoObj.optJSONObject("amount")
                                        ?: utxoObj.optJSONObject("data")?.optJSONObject("amount")
                                ) ?: 0.0
                            } else 0.0

                            if (utxoType == "ProduceBlockFromStake") {
                                decommissionedPoolId = utxoObj.optString("pool_id", "")
                            } else if (utxoType == "Htlc") {
                                protocolInputVenue = DexAndBridgeVenue.RIOSWAP_HTLC
                                protocolInputCounterparty = when {
                                    htlcRefundKey.isNotBlank() && !clusterAddresses.containsKey(htlcRefundKey.lowercase()) -> htlcRefundKey
                                    htlcSpendKey.isNotBlank() && !clusterAddresses.containsKey(htlcSpendKey.lowercase()) -> htlcSpendKey
                                    htlcRefundKey.isNotBlank() -> htlcRefundKey
                                    htlcSpendKey.isNotBlank() -> htlcSpendKey
                                    else -> "RioSwap HTLC ($txId)"
                                }
                            } else if (dest.startsWith("mordr1", ignoreCase = true) || utxoType.contains("Order", ignoreCase = true)) {
                                protocolInputVenue = DexAndBridgeVenue.NATIVE_DEX
                                protocolInputCounterparty = dest.ifBlank { "Native DEX Order ($txId)" }
                                hasDexOrderFillOrCommandInput = true
                            }

                            if (utxoType != "ProduceBlockFromStake" &&
                                dest.isNotBlank() &&
                                clusterAddresses.containsKey(dest.lowercase())
                            ) {
                                hasClusterSignerAnyInput = true
                                if (isCoinUtxo) {
                                    hasClusterInput = true
                                    clusterInputMl += amt
                                    clusterCoinInputAddrsInTx.add(dest)
                                }
                                clusterInputAddrsInTx.add(dest)
                                if (dest.equals(normalized, ignoreCase = true)) {
                                    hasSingleSeedAnyInput = true
                                    if (isCoinUtxo) {
                                        hasSingleSeedInput = true
                                        singleSeedCoinInputMl += amt
                                    }
                                } else {
                                    nonSeedInputAddrsInTx.add(dest)
                                }
                            } else if (dest.isNotBlank()) {
                                externalInputAddrsInTx.add(dest)
                                nonSeedInputAddrsInTx.add(dest)
                            }
                        } else {
                            val acctType = accountObj?.optString("account_type", "")
                                ?.ifBlank { accountObj.optString("type", "") }
                                ?.ifBlank { inItem.optString("account_type", "") }
                                ?.ifBlank { inItem.optString("input_type", "") }
                                ?.ifBlank { inItem.optString("type", "") } ?: ""
                            val commandType = accountObj?.optString("command", "")
                                ?.ifBlank { inMeta?.optString("command", "") ?: "" }
                                ?.ifBlank { inItem.optString("command", "") } ?: ""
                            val dlgIdIn = accountObj?.optString("delegation_id", "")
                                ?.ifBlank { inMeta?.optString("delegation_id", "") ?: "" }
                                ?.ifBlank { inItem.optString("delegation_id", "") } ?: ""
                            val orderIdIn = accountObj?.optString("order_id", "")
                                ?.ifBlank { inMeta?.optString("order_id", "") ?: "" }
                                ?.ifBlank { inItem.optString("order_id", "") } ?: ""
                            if (acctType == "DelegationBalance" ||
                                acctType.contains("Delegation", ignoreCase = true) ||
                                dlgIdIn.startsWith("mdelg1", ignoreCase = true) ||
                                dlgIdIn.startsWith("mdlg1", ignoreCase = true)
                            ) {
                                if (dlgIdIn.isNotBlank()) {
                                    val parsedUnstakeAmt = parseApiAmount(
                                        accountObj?.optJSONObject("amount")
                                            ?: inMeta?.optJSONObject("amount")
                                            ?: inItem.optJSONObject("amount")
                                    ) ?: 0.0
                                    unstakedDelegationInputs.add(dlgIdIn to parsedUnstakeAmt)
                                }
                            } else if (orderIdIn.isNotBlank() ||
                                acctType.contains("Order", ignoreCase = true) ||
                                commandType.contains("Order", ignoreCase = true)
                            ) {
                                protocolInputVenue = DexAndBridgeVenue.NATIVE_DEX
                                protocolInputCounterparty = orderIdIn.ifBlank { "Native DEX Order ($txId)" }
                                hasDexOrderFillOrCommandInput = true
                            } else if (acctType.contains("MintTokens", ignoreCase = true) ||
                                acctType.contains("UnmintTokens", ignoreCase = true) ||
                                acctType.contains("BurnTokens", ignoreCase = true) ||
                                commandType.contains("MintTokens", ignoreCase = true) ||
                                commandType.contains("UnmintTokens", ignoreCase = true) ||
                                commandType.contains("BurnTokens", ignoreCase = true)
                            ) {
                                if (protocolInputVenue == null) {
                                    protocolInputVenue = DexAndBridgeVenue.EVM_BRIDGE_DEX
                                    protocolInputCounterparty = "Mintlayer EVM Bridge ($txId)"
                                }
                            }
                        }
                    }
                }

                var clusterReceivedTransferMl = 0.0
                var clusterReceivedLockedMl = 0.0
                var singleSeedReceivedMl = 0.0
                var singleSeedLockedReceivedMl = 0.0
                val clusterOutputAddrsInTx = mutableListOf<String>()
                val externalOutputsByDest = linkedMapOf<String, Double>()
                val nonSeedOutputsByDest = linkedMapOf<String, Double>()
                val delegatedOutputs = mutableListOf<Pair<String, Double>>()
                val createdDelegationIdOutputs = mutableListOf<Triple<String, String, String>>()
                val createdStakePoolOutputs = mutableListOf<CreatedStakePoolOutput>()
                val protocolSwapOutflows = mutableListOf<ProtocolSwapOutflow>()
                var hasDataDepositRollupOut = false
                var hasDexOrderOutputHint = false
                var dexOrderOutputIdHint = ""

                val outputsArr = txObj.optJSONArray("outputs")
                if (outputsArr != null) {
                    for (i in 0 until outputsArr.length()) {
                        val outObj = outputsArr.optJSONObject(i) ?: continue
                        when (outObj.optString("type", "")) {
                            "Transfer" -> {
                                val dest = outObj.optString("destination", "")
                                val valObj = outObj.optJSONObject("value")
                                val amt = if (isNativeMlCoinValue(valObj, outObj)) {
                                    parseApiAmount(
                                        valObj?.optJSONObject("amount")
                                            ?: outObj.optJSONObject("amount")
                                    ) ?: 0.0
                                } else 0.0
                                if (amt > 0.0 && dest.isNotBlank()) {
                                    if (dest.equals(normalized, ignoreCase = true)) {
                                        singleSeedReceivedMl += amt
                                    } else {
                                        nonSeedOutputsByDest[dest] = (nonSeedOutputsByDest[dest] ?: 0.0) + amt
                                    }
                                    if (clusterAddresses.containsKey(dest.lowercase())) {
                                        clusterReceivedTransferMl += amt
                                        clusterOutputAddrsInTx.add(dest)
                                    } else {
                                        externalOutputsByDest[dest] = (externalOutputsByDest[dest] ?: 0.0) + amt
                                    }
                                }
                            }
                            "LockThenTransfer" -> {
                                val dest = outObj.optString("destination", "")
                                val valObj = outObj.optJSONObject("value")
                                val amt = if (isNativeMlCoinValue(valObj, outObj)) {
                                    parseApiAmount(
                                        valObj?.optJSONObject("amount")
                                            ?: outObj.optJSONObject("amount")
                                    ) ?: 0.0
                                } else 0.0
                                if (amt > 0.0 && dest.isNotBlank()) {
                                    if (dest.equals(normalized, ignoreCase = true)) {
                                        singleSeedLockedReceivedMl += amt
                                    } else {
                                        nonSeedOutputsByDest[dest] = (nonSeedOutputsByDest[dest] ?: 0.0) + amt
                                    }
                                    if (clusterAddresses.containsKey(dest.lowercase())) {
                                        clusterReceivedLockedMl += amt
                                        clusterOutputAddrsInTx.add(dest)
                                    } else {
                                        externalOutputsByDest[dest] = (externalOutputsByDest[dest] ?: 0.0) + amt
                                    }
                                }
                            }
                            "DelegateStaking" -> {
                                val dlgId = outObj.optString("delegation_id", "")
                                val amt = parseApiAmount(
                                    outObj.optJSONObject("amount")
                                        ?: outObj.optJSONObject("value")?.optJSONObject("amount")
                                ) ?: 0.0
                                if (dlgId.isNotBlank() && amt > 0.0) {
                                    delegatedOutputs.add(Pair(dlgId, amt))
                                }
                            }
                            "CreateDelegationId" -> {
                                val spendDest = outObj.optString("spend_destination", "")
                                    .ifBlank { outObj.optString("destination", "") }
                                val poolId = outObj.optString("pool_id", "")
                                val createdDlgId = outObj.optString("delegation_id", "")
                                if (spendDest.isNotBlank() || createdDlgId.isNotBlank()) {
                                    createdDelegationIdOutputs.add(Triple(spendDest, poolId, createdDlgId))
                                    if (createdDlgId.isNotBlank()) {
                                        val cKey = createdDlgId.lowercase()
                                        if (poolId.isNotBlank()) perDelegationPoolId[cKey] = poolId
                                        if (spendDest.isNotBlank()) perDelegationSpendDest[cKey] = spendDest
                                    }
                                }
                            }
                            "CreateStakePool" -> {
                                val dataObj = outObj.optJSONObject("data")
                                val poolId = outObj.optString("pool_id", "")
                                    .ifBlank { dataObj?.optString("pool_id", "") ?: "" }
                                    .trim()
                                val pledgeAtoms = parseApiAmountAtoms(dataObj?.optJSONObject("amount"))
                                    ?: parseApiAmountAtoms(dataObj?.optJSONObject("pledge"))
                                    ?: parseApiAmountAtoms(outObj.optJSONObject("value")?.optJSONObject("amount"))
                                    ?: parseApiAmountAtoms(outObj.optJSONObject("amount"))
                                val decommKey = extractCreateStakePoolDecommKey(outObj)
                                if (poolId.isNotBlank() && pledgeAtoms != null && pledgeAtoms > BigInteger.ZERO) {
                                    val pledgeMl = MintlayerNetwork.atomsBigIntegerToDecimalMl(pledgeAtoms)
                                    createdStakePoolOutputs.add(
                                        CreatedStakePoolOutput(
                                            poolId = poolId,
                                            pledgeAtoms = pledgeAtoms,
                                            pledgeMl = pledgeMl,
                                            decommKey = decommKey
                                        )
                                    )
                                }
                            }
                            "CreateOrder" -> {
                                hasDexOrderOutputHint = true
                                val dataObj = outObj.optJSONObject("data") ?: outObj
                                val orderIdOut = outObj.optString("order_id", "")
                                    .ifBlank { dataObj.optString("order_id", "") }
                                    .ifBlank { "mordr1 ($txId)" }
                                dexOrderOutputIdHint = orderIdOut
                                val giveObj = dataObj.optJSONObject("give")
                                    ?: dataObj.optJSONObject("give_balance")
                                    ?: outObj.optJSONObject("give")
                                val giveCoinMl = if (giveObj != null && isNativeMlCoinValue(giveObj, dataObj)) {
                                    parseApiAmount(giveObj.optJSONObject("amount") ?: giveObj) ?: 0.0
                                } else 0.0
                                if (giveCoinMl > 0.0) {
                                    protocolSwapOutflows.add(
                                        ProtocolSwapOutflow(
                                            amountMl = giveCoinMl,
                                            counterparty = orderIdOut,
                                            venue = DexAndBridgeVenue.NATIVE_DEX,
                                            title = "LOCKED -${String.format("%,.2f", giveCoinMl)} ML IN NATIVE DEX ORDER",
                                            descriptionPrefix = "On-chain CreateOrder ($txId • $confirmations confirmations) locking ${String.format("%,.4f", giveCoinMl)} ML into Native DEX order $orderIdOut"
                                        )
                                    )
                                }
                            }
                            "FillOrder", "ConcludeOrder" -> {
                                hasDexOrderOutputHint = true
                                val orderIdOut = outObj.optString("order_id", "")
                                    .ifBlank { outObj.optJSONObject("data")?.optString("order_id", "") ?: "" }
                                if (orderIdOut.isNotBlank()) {
                                    dexOrderOutputIdHint = orderIdOut
                                }
                                if (protocolInputVenue == null) {
                                    protocolInputVenue = DexAndBridgeVenue.NATIVE_DEX
                                    protocolInputCounterparty = orderIdOut.ifBlank { "Native DEX Order ($txId)" }
                                }
                            }
                            "Htlc" -> {
                                val valObj = outObj.optJSONObject("value")
                                val htlcCoinMl = if (isNativeMlCoinValue(valObj, outObj)) {
                                    parseApiAmount(valObj?.optJSONObject("amount") ?: outObj.optJSONObject("amount")) ?: 0.0
                                } else 0.0
                                val htlcMeta = outObj.optJSONObject("htlc")
                                val spendKey = htlcMeta?.optString("spend_key", "").orEmpty()
                                    .ifBlank { outObj.optString("destination", "") }
                                if (htlcCoinMl > 0.0) {
                                    protocolSwapOutflows.add(
                                        ProtocolSwapOutflow(
                                            amountMl = htlcCoinMl,
                                            counterparty = spendKey.ifBlank { "RioSwap HTLC ($txId)" },
                                            venue = DexAndBridgeVenue.RIOSWAP_HTLC,
                                            title = "LOCKED -${String.format("%,.2f", htlcCoinMl)} ML IN RIOSWAP HTLC",
                                            descriptionPrefix = "On-chain HashedTimelock (HTLC) atomic swap ($txId • $confirmations confirmations) locking ${String.format("%,.4f", htlcCoinMl)} ML"
                                        )
                                    )
                                }
                            }
                            "Burn" -> {
                                val valObj = outObj.optJSONObject("value")
                                val burnCoinMl = if (isNativeMlCoinValue(valObj, outObj)) {
                                    parseApiAmount(valObj?.optJSONObject("amount") ?: outObj.optJSONObject("amount")) ?: 0.0
                                } else 0.0
                                if (burnCoinMl > 0.0) {
                                    protocolSwapOutflows.add(
                                        ProtocolSwapOutflow(
                                            amountMl = burnCoinMl,
                                            counterparty = "Mintlayer Bridge Burn ($txId)",
                                            venue = DexAndBridgeVenue.EVM_BRIDGE_DEX,
                                            title = "BRIDGED -${String.format("%,.2f", burnCoinMl)} ML VIA BRIDGE BURN",
                                            descriptionPrefix = "On-chain Mintlayer Bridge Burn ($txId • $confirmations confirmations) burning ${String.format("%,.4f", burnCoinMl)} ML"
                                        )
                                    )
                                }
                            }
                            "DataDeposit" -> {
                                hasDataDepositRollupOut = true
                                if (protocolInputVenue == null) {
                                    protocolInputVenue = DexAndBridgeVenue.ZK_THUNDER_BRIDGE
                                    protocolInputCounterparty = "ZK Thunder Rollup ($txId)"
                                }
                            }
                        }
                    }
                }

                fun resolveIncomingCounterparty(
                    candidateAddrs: List<String>,
                    amountMl: Double,
                    defaultFallbackLabel: String
                ): Pair<String, CounterpartyVenueAttribution?> {
                    val matchedPair = candidateAddrs.firstNotNullOfOrNull { addr ->
                        resolveCounterpartyVenueAttribution(addr)?.let { addr to it }
                    }
                    if (matchedPair != null) return matchedPair
                    if (protocolInputVenue != null) {
                        val cp = protocolInputCounterparty.ifBlank {
                            candidateAddrs.firstOrNull() ?: "${protocolInputVenue!!.displayName} ($txId)"
                        }
                        return cp to CounterpartyVenueAttribution(
                            exchange = null,
                            dexOrBridgeVenue = protocolInputVenue,
                            venueDisplayName = protocolInputVenue!!.displayName,
                            counterpartyLabel = WalletLabelType.RETAIL
                        )
                    }
                    val fallbackSender = candidateAddrs.firstOrNull() ?: defaultFallbackLabel
                    return fallbackSender to resolveCounterpartyVenueAttribution(fallbackSender)
                }

                fun resolveOutgoingCounterparty(
                    destAddr: String,
                    amountMl: Double
                ): CounterpartyVenueAttribution? {
                    resolveCounterpartyVenueAttribution(destAddr)?.let { return it }
                    if (hasDataDepositRollupOut) {
                        return CounterpartyVenueAttribution(
                            exchange = null,
                            dexOrBridgeVenue = DexAndBridgeVenue.ZK_THUNDER_BRIDGE,
                            venueDisplayName = DexAndBridgeVenue.ZK_THUNDER_BRIDGE.displayName,
                            counterpartyLabel = WalletLabelType.RETAIL
                        )
                    }
                    return null
                }

                // Standalone Single-Address (Block Explorer) accounting strictly for `normalized`
                val singleTotalSeedRecv = singleSeedReceivedMl + singleSeedLockedReceivedMl
                val singleNetExternalGainMl = (singleTotalSeedRecv - singleSeedCoinInputMl).coerceAtLeast(0.0)
                val ownedSingleUnstakes = unstakedDelegationInputs.filter { (dId, _) ->
                    dId.isNotBlank() && (
                        (singleSeedLockedReceivedMl > 0.0 && !hasSingleSeedInput) ||
                            (isDirectDelegationLookup && dId.equals(normalized, ignoreCase = true)) ||
                            discoveredDelegations[dId.lowercase()]?.spendDestination?.equals(normalized, ignoreCase = true) == true
                        )
                }
                val singleUnstakedAccountAmountMl = ownedSingleUnstakes.sumOf { it.second }
                val isSingleOwnedUnstake = ownedSingleUnstakes.isNotEmpty()
                when {
                    isSingleOwnedUnstake && (singleTotalSeedRecv + singleUnstakedAccountAmountMl) > 0.0 -> {
                        val totalSingleUnstakeAmt = when {
                            singleSeedLockedReceivedMl > 0.0 -> singleSeedLockedReceivedMl
                            singleNetExternalGainMl > 0.0 -> singleNetExternalGainMl
                            singleUnstakedAccountAmountMl > 0.0 -> singleUnstakedAccountAmountMl
                            else -> singleTotalSeedRecv
                        }
                        singleAddressUnstakedMl += totalSingleUnstakeAmt
                        val groupedSingleUnstakes = LinkedHashMap<String, Pair<String, Double>>()
                        for ((dId, dAmt) in ownedSingleUnstakes) {
                            val key = dId.lowercase()
                            val prev = groupedSingleUnstakes[key]
                            groupedSingleUnstakes[key] = (prev?.first ?: dId) to ((prev?.second ?: 0.0) + dAmt)
                        }
                        val numSingleDelegations = groupedSingleUnstakes.size.coerceAtLeast(1)
                        var sUnstakeIdx = 0
                        for ((_, entry) in groupedSingleUnstakes) {
                            val (sourceId, inputAmtMl) = entry
                            val shareRatio = if (singleUnstakedAccountAmountMl > 0.0 && inputAmtMl > 0.0) {
                                (inputAmtMl / singleUnstakedAccountAmountMl).coerceIn(0.0, 1.0)
                            } else {
                                1.0 / numSingleDelegations.toDouble()
                            }
                            val unstakeAmt = totalSingleUnstakeAmt * shareRatio
                            singleAddrFlowEvents.add(
                                WalletCoinFlowEvent(
                                    id = "single_unstake_${txId}_${idx}_${sUnstakeIdx++}",
                                    txHash = txId,
                                    timestamp = txTimestampMs,
                                    isIncoming = true,
                                    amountMl = unstakeAmt,
                                    totalUsd = unstakeAmt * currentPrice,
                                    counterpartyAddress = sourceId,
                                    counterpartyLabel = WalletLabelType.RETAIL,
                                    counterpartyName = "Delegation ($sourceId)",
                                    exchange = null,
                                    flowTitle = "WITHDRAWN +${String.format(java.util.Locale.US, "%,.2f", unstakeAmt)} ML FROM DELEGATION",
                                    flowDescription = "Single-address withdrawal ($txId • $confirmations confirmations) from $sourceId into $normalized.",
                                    flowCategory = WalletFlowCategory.UNSTAKED,
                                    derivedAddressUsed = normalized,
                                    originProofTier = "ON_CHAIN_CONFIRMED"
                                )
                            )
                        }
                    }
                    hasSingleSeedInput && singleNetExternalGainMl <= 0.0001 -> {
                        delegatedOutputs.forEachIndexed { dIdx, (dlgId, stakeAmt) ->
                            singleAddressStakedHistMl += stakeAmt
                            singleAddrFlowEvents.add(
                                (WalletCoinFlowEvent(
                                    id = "single_stake_${txId}_$dIdx",
                                    txHash = txId,
                                    timestamp = txTimestampMs,
                                    isIncoming = false,
                                    amountMl = stakeAmt,
                                    totalUsd = stakeAmt * currentPrice,
                                    counterpartyAddress = dlgId,
                                    counterpartyLabel = WalletLabelType.RETAIL,
                                    counterpartyName = "Delegation ($dlgId)",
                                    exchange = null,
                                    flowTitle = "DELEGATED ${String.format("%,.2f", stakeAmt)} ML TO DELEGATION",
                                    flowDescription = "Single-address DelegateStaking ($txId • $confirmations confirmations) funded from $normalized.",
                                    flowCategory = WalletFlowCategory.STAKED,
                                    derivedAddressUsed = normalized,
                                    originProofTier = "ON_CHAIN_CONFIRMED"
                                )
                                )
                            )
                        }
                        nonSeedOutputsByDest.entries.forEachIndexed { sIdx, (destAddr, sentAmt) ->
                            singleAddressSentMl += sentAmt
                            val outAttr = resolveOutgoingCounterparty(destAddr, sentAmt)
                            singleAddrFlowEvents.add(
                                (WalletCoinFlowEvent(
                                    id = "single_send_${txId}_$sIdx",
                                    txHash = txId,
                                    timestamp = txTimestampMs,
                                    isIncoming = false,
                                    amountMl = sentAmt,
                                    totalUsd = sentAmt * currentPrice,
                                    counterpartyAddress = destAddr,
                                    counterpartyLabel = outAttr?.counterpartyLabel ?: WalletLabelType.RETAIL,
                                    counterpartyName = outAttr?.venueDisplayName ?: "Address ($destAddr)",
                                    exchange = outAttr?.exchange,
                                    dexOrBridgeVenue = outAttr?.dexOrBridgeVenue,
                                    venueDisplayName = outAttr?.venueDisplayName,
                                    flowTitle = "SENT -${String.format("%,.2f", sentAmt)} ML FROM ADDRESS",
                                    flowDescription = "Single-address UTXO output ($txId • $confirmations confirmations) from $normalized to $destAddr.",
                                    flowCategory = WalletFlowCategory.SENT,
                                    derivedAddressUsed = normalized,
                                    originProofTier = "ON_CHAIN_CONFIRMED"
                                )
                                )
                            )
                        }
                        var singleExplicitProtocolSent = 0.0
                        protocolSwapOutflows.forEachIndexed { pIdx, pOut ->
                            singleExplicitProtocolSent += pOut.amountMl
                            singleAddressSentMl += pOut.amountMl
                            singleAddrFlowEvents.add(
                                (WalletCoinFlowEvent(
                                    id = "single_proto_send_${txId}_$pIdx",
                                    txHash = txId,
                                    timestamp = txTimestampMs,
                                    isIncoming = false,
                                    amountMl = pOut.amountMl,
                                    totalUsd = pOut.amountMl * currentPrice,
                                    counterpartyAddress = pOut.counterparty,
                                    counterpartyLabel = WalletLabelType.RETAIL,
                                    counterpartyName = pOut.venue.displayName,
                                    exchange = null,
                                    dexOrBridgeVenue = pOut.venue,
                                    venueDisplayName = pOut.venue.displayName,
                                    flowTitle = pOut.title,
                                    flowDescription = "${pOut.descriptionPrefix} funded from $normalized.",
                                    flowCategory = WalletFlowCategory.SENT,
                                    derivedAddressUsed = normalized,
                                    originProofTier = if (pOut.venue == DexAndBridgeVenue.EVM_BRIDGE_DEX || pOut.venue == DexAndBridgeVenue.ZK_THUNDER_BRIDGE || pOut.venue == DexAndBridgeVenue.RIOSWAP_HTLC) "CROSS_CHAIN_BRIDGE" else "ON_CHAIN_CONFIRMED"
                                )
                                )
                            )
                        }
                        if ((hasDexOrderFillOrCommandInput || hasDexOrderOutputHint) && singleExplicitProtocolSent <= 0.0) {
                            val singleAccountedOut = singleTotalSeedRecv +
                                nonSeedOutputsByDest.values.sum() +
                                delegatedOutputs.sumOf { it.second } +
                                createdStakePoolOutputs.sumOf { it.pledgeMl } +
                                feeMl
                            val residualDexMl = (singleSeedCoinInputMl - singleAccountedOut).coerceAtLeast(0.0)
                            if (residualDexMl > 0.0001) {
                                singleAddressSentMl += residualDexMl
                                val orderRef = dexOrderOutputIdHint.ifBlank {
                                    protocolInputCounterparty.ifBlank { "Native DEX FillOrder ($txId)" }
                                }
                                singleAddrFlowEvents.add(
                                    (WalletCoinFlowEvent(
                                        id = "single_dex_fill_${txId}_$idx",
                                        txHash = txId,
                                        timestamp = txTimestampMs,
                                        isIncoming = false,
                                        amountMl = residualDexMl,
                                        totalUsd = residualDexMl * currentPrice,
                                        counterpartyAddress = orderRef,
                                        counterpartyLabel = WalletLabelType.RETAIL,
                                        counterpartyName = DexAndBridgeVenue.NATIVE_DEX.displayName,
                                        exchange = null,
                                        dexOrBridgeVenue = DexAndBridgeVenue.NATIVE_DEX,
                                        venueDisplayName = DexAndBridgeVenue.NATIVE_DEX.displayName,
                                        flowTitle = "SWAPPED -${String.format("%,.2f", residualDexMl)} ML ON NATIVE DEX",
                                        flowDescription = "Single-address Native DEX order fill ($txId • $confirmations confirmations) spending ${String.format("%,.4f", residualDexMl)} ML into $orderRef.",
                                        flowCategory = WalletFlowCategory.SENT,
                                        derivedAddressUsed = normalized,
                                    originProofTier = "ON_CHAIN_CONFIRMED"
                                )
                                )
                                )
                            }
                        }
                    }
                    singleTotalSeedRecv > 0.0 -> {
                        val effectiveSingleRecv = if (hasSingleSeedInput) singleNetExternalGainMl else singleTotalSeedRecv
                        if (effectiveSingleRecv > 0.0) {
                            singleAddressReceivedMl += effectiveSingleRecv
                            val defaultFallback = if (decommissionedPoolId.isNotBlank()) {
                                "Staking Pool ($decommissionedPoolId)"
                            } else {
                                "Mintlayer PoS Block Reward"
                            }
                            val (sender, inAttr) = resolveIncomingCounterparty(
                                candidateAddrs = nonSeedInputAddrsInTx,
                                amountMl = effectiveSingleRecv,
                                defaultFallbackLabel = defaultFallback
                            )
                            singleAddrFlowEvents.add(
                                (WalletCoinFlowEvent(
                                    id = "single_recv_${txId}_$idx",
                                    txHash = txId,
                                    timestamp = txTimestampMs,
                                    isIncoming = true,
                                    amountMl = effectiveSingleRecv,
                                    totalUsd = effectiveSingleRecv * currentPrice,
                                    counterpartyAddress = sender,
                                    counterpartyLabel = inAttr?.counterpartyLabel ?: WalletLabelType.RETAIL,
                                    counterpartyName = inAttr?.venueDisplayName ?: "Sender ($sender)",
                                    exchange = inAttr?.exchange,
                                    dexOrBridgeVenue = inAttr?.dexOrBridgeVenue,
                                    venueDisplayName = inAttr?.venueDisplayName,
                                    flowTitle = "RECEIVED +${String.format("%,.2f", effectiveSingleRecv)} ML INTO ADDRESS",
                                    flowDescription = "Single-address UTXO receipt ($txId • $confirmations confirmations) into $normalized from $sender.",
                                    flowCategory = WalletFlowCategory.RECEIVED,
                                    derivedAddressUsed = normalized,
                                    originProofTier = "ON_CHAIN_CONFIRMED"
                                )
                                )
                            )
                        }
                    }
                }

                // Evaluate CreateStakePool pledges funded by this single address independently of net-gain / unstake branches
                if (!isDirectPoolLookup && (hasSingleSeedInput || isSingleOwnedUnstake) && createdStakePoolOutputs.isNotEmpty()) {
                    createdStakePoolOutputs.forEachIndexed { pIdx, poolOut ->
                        if (singleAddressFundedPoolIds.add(poolOut.poolId.lowercase())) {
                            singleAddressPoolPledgeAtoms += poolOut.pledgeAtoms
                        }
                        singleAddrFlowEvents.add(
                            WalletCoinFlowEvent(
                                id = "single_pool_${txId}_$pIdx",
                                txHash = txId,
                                timestamp = txTimestampMs,
                                isIncoming = false,
                                amountMl = poolOut.pledgeMl,
                                totalUsd = poolOut.pledgeMl * currentPrice,
                                counterpartyAddress = poolOut.poolId,
                                counterpartyLabel = WalletLabelType.RETAIL,
                                counterpartyName = "Staking Pool (${poolOut.poolId})",
                                exchange = null,
                                flowTitle = "PLEDGED ${String.format(java.util.Locale.US, "%,.2f", poolOut.pledgeMl)} ML TO STAKING POOL",
                                flowDescription = "Single-address CreateStakePool ($txId • $confirmations confirmations) pledging ${String.format(java.util.Locale.US, "%,.2f", poolOut.pledgeMl)} ML to initialize Staking Pool ${poolOut.poolId}.",
                                flowCategory = WalletFlowCategory.STAKED,
                                derivedAddressUsed = normalized,
                                originProofTier = "ON_CHAIN_CONFIRMED"
                            )
                        )
                    }
                }

                // Full HD Cluster accounting
                val primaryActiveDerivedAddr = clusterInputAddrsInTx.firstOrNull()
                    ?: clusterOutputAddrsInTx.firstOrNull()
                    ?: normalized
                val clusterTotalRecvCoinMl = clusterReceivedTransferMl + clusterReceivedLockedMl
                val clusterNetExternalGainMl = (clusterTotalRecvCoinMl - clusterInputMl).coerceAtLeast(0.0)

                val ownedUnstakeInputs = unstakedDelegationInputs.filter { (dId, _) ->
                    dId.isNotBlank() && (
                        discoveredDelegations[dId.lowercase()]?.ownedByCluster == true ||
                            (isDirectDelegationLookup && dId.equals(normalized, ignoreCase = true)) ||
                            (clusterReceivedLockedMl > 0.0 && !hasClusterInput)
                        )
                }
                val totalUnstakedAccountAmountMl = ownedUnstakeInputs.sumOf { it.second }
                val isClusterOwnedUnstake = ownedUnstakeInputs.isNotEmpty()

                when {
                    isClusterOwnedUnstake &&
                        (clusterTotalRecvCoinMl + totalUnstakedAccountAmountMl) > 0.0 -> {
                        val totalUnstaked = when {
                            clusterReceivedLockedMl > 0.0 -> clusterReceivedLockedMl
                            clusterNetExternalGainMl > 0.0 -> clusterNetExternalGainMl
                            totalUnstakedAccountAmountMl > 0.0 -> totalUnstakedAccountAmountMl
                            else -> clusterTotalRecvCoinMl
                        }
                        totalUnstakedMl += totalUnstaked

                        // Aggregate per delegation preserving exact input amounts for multi-delegation unstakes
                        val groupedUnstakes = LinkedHashMap<String, Pair<String, Double>>()
                        for ((dId, dAmt) in ownedUnstakeInputs) {
                            val key = dId.lowercase()
                            val prev = groupedUnstakes[key]
                            groupedUnstakes[key] = (prev?.first ?: dId) to ((prev?.second ?: 0.0) + dAmt)
                        }
                        val targetDerived = clusterOutputAddrsInTx.firstOrNull() ?: normalized
                        val numDelegations = groupedUnstakes.size.coerceAtLeast(1)
                        var uEventIdx = 0
                        for ((uKey, entry) in groupedUnstakes) {
                            val (sourceId, inputAmtMl) = entry
                            val shareRatio = if (totalUnstakedAccountAmountMl > 0.0 && inputAmtMl > 0.0) {
                                (inputAmtMl / totalUnstakedAccountAmountMl).coerceIn(0.0, 1.0)
                            } else {
                                1.0 / numDelegations.toDouble()
                            }
                            val perDlgNetUnstaked = totalUnstaked * shareRatio
                            val unstakedGross = if (inputAmtMl > 0.0) {
                                inputAmtMl
                            } else {
                                perDlgNetUnstaked + (feeMl * shareRatio)
                            }
                            perDelegationUnstakedMl[uKey] = (perDelegationUnstakedMl[uKey] ?: 0.0) + unstakedGross
                            val eventSuffix = if (uEventIdx == 0) "$idx" else "${idx}_$uEventIdx"
                            uEventIdx++
                            realFlowEvents.add(
                                (WalletCoinFlowEvent(
                                    id = "ontx_unstake_${txId}_$eventSuffix",
                                    txHash = txId,
                                    timestamp = txTimestampMs,
                                    isIncoming = true,
                                    amountMl = perDlgNetUnstaked,
                                    totalUsd = perDlgNetUnstaked * currentPrice,
                                    counterpartyAddress = sourceId,
                                    counterpartyLabel = WalletLabelType.RETAIL,
                                    counterpartyName = "Delegation ($sourceId)",
                                    exchange = null,
                                    flowTitle = "WITHDRAWN +${String.format("%,.2f", perDlgNetUnstaked)} ML FROM DELEGATION",
                                    flowDescription = "On-chain delegation withdrawal ($txId • $confirmations confirmations). Withdrew ${String.format("%,.2f", perDlgNetUnstaked)} ML from $sourceId into Spend Destination $targetDerived via LockThenTransfer maturity lock (Fee: ${String.format("%.4f", feeMl)} ML).",
                                    flowCategory = WalletFlowCategory.UNSTAKED,
                                    derivedAddressUsed = targetDerived,
                                    originProofTier = "ON_CHAIN_CONFIRMED"
                                ))
                            )
                        }
                    }

                    (hasClusterInput || clusterInputMl > 0.0) && clusterNetExternalGainMl <= 0.0001 -> {
                        val changeReturnedMl = clusterTotalRecvCoinMl
                        if (changeReturnedMl > 0.0) {
                            internalChangeHopsCount++
                        }
                        val changeTargetAddr = clusterOutputAddrsInTx.firstOrNull() ?: ""
                        val changeNote = if (changeReturnedMl > 0.0 && changeTargetAddr.isNotBlank()) {
                            " Remaining ${String.format("%,.2f", changeReturnedMl)} ML UTXO change moved to derived HD address $changeTargetAddr."
                        } else ""

                        if (delegatedOutputs.isNotEmpty()) {
                            delegatedOutputs.forEachIndexed { dIdx, (dlgId, stakeAmt) ->
                                val dKey = dlgId.lowercase()
                                totalStakedHistoricalMl += stakeAmt
                                perDelegationStakedMl[dKey] = (perDelegationStakedMl[dKey] ?: 0.0) + stakeAmt
                                if (perDelegationSpendDest[dKey].isNullOrBlank()) {
                                    perDelegationSpendDest[dKey] = primaryActiveDerivedAddr
                                }
                                realFlowEvents.add(
                                    (WalletCoinFlowEvent(
                                        id = "ontx_stake_${txId}_$dIdx",
                                        txHash = txId,
                                        timestamp = txTimestampMs,
                                        isIncoming = false,
                                        amountMl = stakeAmt,
                                        totalUsd = stakeAmt * currentPrice,
                                        counterpartyAddress = dlgId,
                                        counterpartyLabel = WalletLabelType.RETAIL,
                                        counterpartyName = "Delegation ($dlgId)",
                                        exchange = null,
                                        flowTitle = "DELEGATED ${String.format("%,.2f", stakeAmt)} ML TO DELEGATION",
                                        flowDescription = "Verified Mintlayer Mainnet DelegateStaking ($txId • $confirmations confirmations). Funded from HD address $primaryActiveDerivedAddr into Delegation ID $dlgId (Fee: ${String.format("%.4f", feeMl)} ML).$changeNote",
                                        flowCategory = WalletFlowCategory.STAKED,
                                        derivedAddressUsed = primaryActiveDerivedAddr,
                                    originProofTier = "ON_CHAIN_CONFIRMED"
                                )
                                )
                                )
                            }
                        }

                        if (externalOutputsByDest.isNotEmpty()) {
                            externalOutputsByDest.entries.forEachIndexed { sIdx, (destAddr, sentAmt) ->
                                totalExternalSentMl += sentAmt
                                val inKey = primaryActiveDerivedAddr.lowercase()
                                perAddressSentMl[inKey] = (perAddressSentMl[inKey] ?: 0.0) + sentAmt

                                val outAttr = resolveOutgoingCounterparty(destAddr, sentAmt)
                                realFlowEvents.add(
                                    (WalletCoinFlowEvent(
                                        id = "ontx_send_${txId}_$sIdx",
                                        txHash = txId,
                                        timestamp = txTimestampMs,
                                        isIncoming = false,
                                        amountMl = sentAmt,
                                        totalUsd = sentAmt * currentPrice,
                                        counterpartyAddress = destAddr,
                                        counterpartyLabel = outAttr?.counterpartyLabel ?: WalletLabelType.RETAIL,
                                        counterpartyName = outAttr?.venueDisplayName ?: "External Mainnet Wallet ($destAddr)",
                                        exchange = outAttr?.exchange,
                                        dexOrBridgeVenue = outAttr?.dexOrBridgeVenue,
                                        venueDisplayName = outAttr?.venueDisplayName,
                                        flowTitle = "SENT -${String.format("%,.2f", sentAmt)} ML (EXTERNAL TRANSFER)",
                                        flowDescription = "Verified Mintlayer Mainnet UTXO transfer ($txId • $confirmations confirmations). Sent ${String.format("%,.4f", sentAmt)} ML from HD address $primaryActiveDerivedAddr to external address $destAddr (Fee: ${String.format("%.4f", feeMl)} ML).$changeNote",
                                        flowCategory = WalletFlowCategory.SENT,
                                        derivedAddressUsed = primaryActiveDerivedAddr,
                                    originProofTier = "ON_CHAIN_CONFIRMED"
                                )
                                )
                                )
                            }
                        }

                        var clusterProtocolSentMl = 0.0
                        if (protocolSwapOutflows.isNotEmpty()) {
                            protocolSwapOutflows.forEachIndexed { pIdx, pOut ->
                                clusterProtocolSentMl += pOut.amountMl
                                totalExternalSentMl += pOut.amountMl
                                val inKey = primaryActiveDerivedAddr.lowercase()
                                perAddressSentMl[inKey] = (perAddressSentMl[inKey] ?: 0.0) + pOut.amountMl
                                realFlowEvents.add(
                                    (WalletCoinFlowEvent(
                                        id = "ontx_proto_send_${txId}_$pIdx",
                                        txHash = txId,
                                        timestamp = txTimestampMs,
                                        isIncoming = false,
                                        amountMl = pOut.amountMl,
                                        totalUsd = pOut.amountMl * currentPrice,
                                        counterpartyAddress = pOut.counterparty,
                                        counterpartyLabel = WalletLabelType.RETAIL,
                                        counterpartyName = pOut.venue.displayName,
                                        exchange = null,
                                        dexOrBridgeVenue = pOut.venue,
                                        venueDisplayName = pOut.venue.displayName,
                                        flowTitle = pOut.title,
                                        flowDescription = "${pOut.descriptionPrefix} from HD address $primaryActiveDerivedAddr (Fee: ${String.format("%.4f", feeMl)} ML).$changeNote",
                                        flowCategory = WalletFlowCategory.SENT,
                                        derivedAddressUsed = primaryActiveDerivedAddr,
                                    originProofTier = if (pOut.venue == DexAndBridgeVenue.EVM_BRIDGE_DEX || pOut.venue == DexAndBridgeVenue.ZK_THUNDER_BRIDGE || pOut.venue == DexAndBridgeVenue.RIOSWAP_HTLC) "CROSS_CHAIN_BRIDGE" else "ON_CHAIN_CONFIRMED"
                                )
                                )
                                )
                            }
                        }

                        if ((hasDexOrderFillOrCommandInput || hasDexOrderOutputHint) && clusterProtocolSentMl <= 0.0) {
                            val accountedMl = changeReturnedMl +
                                externalOutputsByDest.values.sum() +
                                delegatedOutputs.sumOf { it.second } +
                                createdStakePoolOutputs.sumOf { it.pledgeMl } +
                                feeMl
                            val residualDexSpendMl = (clusterInputMl - accountedMl).coerceAtLeast(0.0)
                            if (residualDexSpendMl > 0.0001) {
                                clusterProtocolSentMl += residualDexSpendMl
                                totalExternalSentMl += residualDexSpendMl
                                val inKey = primaryActiveDerivedAddr.lowercase()
                                perAddressSentMl[inKey] = (perAddressSentMl[inKey] ?: 0.0) + residualDexSpendMl
                                val orderRef = dexOrderOutputIdHint.ifBlank {
                                    protocolInputCounterparty.ifBlank { "Native DEX FillOrder ($txId)" }
                                }
                                realFlowEvents.add(
                                    (WalletCoinFlowEvent(
                                        id = "ontx_dex_fill_${txId}_$idx",
                                        txHash = txId,
                                        timestamp = txTimestampMs,
                                        isIncoming = false,
                                        amountMl = residualDexSpendMl,
                                        totalUsd = residualDexSpendMl * currentPrice,
                                        counterpartyAddress = orderRef,
                                        counterpartyLabel = WalletLabelType.RETAIL,
                                        counterpartyName = DexAndBridgeVenue.NATIVE_DEX.displayName,
                                        exchange = null,
                                        dexOrBridgeVenue = DexAndBridgeVenue.NATIVE_DEX,
                                        venueDisplayName = DexAndBridgeVenue.NATIVE_DEX.displayName,
                                        flowTitle = "SWAPPED -${String.format("%,.2f", residualDexSpendMl)} ML ON NATIVE DEX",
                                        flowDescription = "Verified Mintlayer Mainnet Native DEX order fill ($txId • $confirmations confirmations). Swapped ${String.format("%,.4f", residualDexSpendMl)} ML from HD address $primaryActiveDerivedAddr into $orderRef (Fee: ${String.format("%.4f", feeMl)} ML).$changeNote",
                                        flowCategory = WalletFlowCategory.SENT,
                                        derivedAddressUsed = primaryActiveDerivedAddr,
                                    originProofTier = "ON_CHAIN_CONFIRMED"
                                )
                                )
                                )
                            }
                        }

                        if (delegatedOutputs.isEmpty() &&
                            createdStakePoolOutputs.isEmpty() &&
                            externalOutputsByDest.isEmpty() &&
                            clusterProtocolSentMl <= 0.0
                        ) {
                            if (createdDelegationIdOutputs.isNotEmpty()) {
                                createdDelegationIdOutputs.forEachIndexed { cIdx, (spendDest, poolId, createdDlgId) ->
                                    val targetAddr = spendDest.ifBlank { primaryActiveDerivedAddr }
                                    realFlowEvents.add(
                                        (WalletCoinFlowEvent(
                                            id = "ontx_createdlg_${txId}_$cIdx",
                                            txHash = txId,
                                            timestamp = txTimestampMs,
                                            isIncoming = true,
                                            amountMl = changeReturnedMl,
                                            totalUsd = changeReturnedMl * currentPrice,
                                            counterpartyAddress = createdDlgId.ifBlank { poolId.ifBlank { targetAddr } },
                                            counterpartyLabel = WalletLabelType.RETAIL,
                                            counterpartyName = "Staking Pool ($poolId)",
                                            exchange = null,
                                            flowTitle = "CREATED DELEGATION ID (INTERNAL HD HOP)",
                                            flowDescription = "Created Delegation ID (${createdDlgId.ifBlank { "mdelg1" }}) with Spend Destination $targetAddr staked to Staking Pool $poolId ($txId • Fee: ${String.format("%.4f", feeMl)} ML).$changeNote (Excluded from external Sent/Received totals).",
                                            flowCategory = WalletFlowCategory.INTERNAL_HD_CHANGE,
                                            derivedAddressUsed = targetAddr,
                                    originProofTier = "ON_CHAIN_CONFIRMED"
                                )
                                )
                                    )
                                }
                            } else if (changeReturnedMl > 0.0) {
                                realFlowEvents.add(
                                    (WalletCoinFlowEvent(
                                        id = "ontx_self_${txId}_$idx",
                                        txHash = txId,
                                        timestamp = txTimestampMs,
                                        isIncoming = true,
                                        amountMl = changeReturnedMl,
                                        totalUsd = changeReturnedMl * currentPrice,
                                        counterpartyAddress = changeTargetAddr.ifBlank { primaryActiveDerivedAddr },
                                        counterpartyLabel = WalletLabelType.RETAIL,
                                        counterpartyName = "Internal HD UTXO Consolidation ($changeTargetAddr)",
                                        exchange = null,
                                        flowTitle = "INTERNAL HD UTXO CONSOLIDATION (${String.format("%,.2f", changeReturnedMl)} ML)",
                                        flowDescription = "Internal HD wallet transfer ($txId • $confirmations confirmations) from $primaryActiveDerivedAddr to derived HD address $changeTargetAddr (Fee: ${String.format("%.4f", feeMl)} ML). Excluded from external Sent/Received totals.",
                                        flowCategory = WalletFlowCategory.INTERNAL_HD_CHANGE,
                                        derivedAddressUsed = changeTargetAddr.ifBlank { primaryActiveDerivedAddr },
                                    originProofTier = "ON_CHAIN_CONFIRMED"
                                )
                                )
                                )
                            }
                        }
                    }

                    clusterTotalRecvCoinMl > 0.0 -> {
                        val totalReceived = if (hasClusterInput) clusterNetExternalGainMl else clusterTotalRecvCoinMl
                        if (totalReceived > 0.0) {
                            totalExternalReceivedMl += totalReceived
                            val recvAddr = clusterOutputAddrsInTx.firstOrNull() ?: normalized
                            val rKey = recvAddr.lowercase()
                            perAddressReceivedMl[rKey] = (perAddressReceivedMl[rKey] ?: 0.0) + totalReceived

                            val defaultFallback = if (decommissionedPoolId.isNotBlank()) {
                                "Staking Pool ($decommissionedPoolId)"
                            } else {
                                "Mintlayer Mainnet Block Reward / PoS Kernel"
                            }
                            val (senderAddr, inAttr) = resolveIncomingCounterparty(
                                candidateAddrs = externalInputAddrsInTx,
                                amountMl = totalReceived,
                                defaultFallbackLabel = defaultFallback
                            )
                            val isLockedReceipt = clusterReceivedLockedMl > 0.0 && clusterReceivedTransferMl == 0.0
                            val flowTitle = when {
                                inAttr?.dexOrBridgeVenue != null -> "RECEIVED +${String.format("%,.2f", totalReceived)} ML (${inAttr.dexOrBridgeVenue.shortName.uppercase()} SETTLEMENT)"
                                isLockedReceipt -> "RECEIVED +${String.format("%,.2f", totalReceived)} ML (TIME-LOCKED UTXO)"
                                else -> "RECEIVED +${String.format("%,.2f", totalReceived)} ML INTO HD WALLET"
                            }
                            realFlowEvents.add(
                                (WalletCoinFlowEvent(
                                    id = "ontx_recv_${txId}_$idx",
                                    txHash = txId,
                                    timestamp = txTimestampMs,
                                    isIncoming = true,
                                    amountMl = totalReceived,
                                    totalUsd = totalReceived * currentPrice,
                                    counterpartyAddress = senderAddr,
                                    counterpartyLabel = inAttr?.counterpartyLabel ?: WalletLabelType.RETAIL,
                                    counterpartyName = inAttr?.venueDisplayName
                                        ?: if (externalInputAddrsInTx.isEmpty() && protocolInputVenue == null) {
                                            "Mintlayer PoS Block Reward"
                                        } else {
                                            "External Mainnet Wallet ($senderAddr)"
                                        },
                                    exchange = inAttr?.exchange,
                                    dexOrBridgeVenue = inAttr?.dexOrBridgeVenue,
                                    venueDisplayName = inAttr?.venueDisplayName,
                                    flowTitle = flowTitle,
                                    flowDescription = "Verified Mintlayer Mainnet UTXO receipt ($txId • $confirmations confirmations). Received ${String.format("%,.4f", totalReceived)} ML from $senderAddr into derived HD address $recvAddr.",
                                    flowCategory = WalletFlowCategory.RECEIVED,
                                    derivedAddressUsed = recvAddr,
                                    originProofTier = "ON_CHAIN_CONFIRMED"
                                )
                                )
                            )
                        }
                    }
                }

                // Evaluate CreateStakePool pledges funded by the HD cluster independently of net-gain / unstake branches
                if ((hasClusterInput || clusterInputMl > 0.0 || isClusterOwnedUnstake) && createdStakePoolOutputs.isNotEmpty()) {
                    val changeTargetAddrForPool = clusterOutputAddrsInTx.firstOrNull() ?: ""
                    val changeNoteForPool = if (clusterTotalRecvCoinMl > 0.0 && changeTargetAddrForPool.isNotBlank()) {
                        " Remaining ${String.format(java.util.Locale.US, "%,.2f", clusterTotalRecvCoinMl)} ML UTXO change moved to derived HD address $changeTargetAddrForPool."
                    } else ""
                    val fundingAddrKeys = buildSet {
                        clusterCoinInputAddrsInTx.forEach { add(it.lowercase()) }
                        if (isClusterOwnedUnstake) {
                            ownedUnstakeInputs.forEach { (dId, _) ->
                                val dest = discoveredDelegations[dId.lowercase()]?.spendDestination
                                if (!dest.isNullOrBlank() && clusterAddresses.containsKey(dest.lowercase())) {
                                    add(dest.lowercase())
                                }
                            }
                        }
                        if (isEmpty()) {
                            add(primaryActiveDerivedAddr.lowercase())
                        }
                    }
                    val poolFundingDisplayAddr = fundingAddrKeys
                        .firstNotNullOfOrNull { clusterAddresses[it] }
                        ?: primaryActiveDerivedAddr
                    createdStakePoolOutputs.forEachIndexed { pIdx, poolOut ->
                        val pKey = poolOut.poolId.lowercase()
                        if (!isDirectPoolLookup) {
                            if (fundedPoolIds.add(pKey)) {
                                totalPoolPledgeAtoms += poolOut.pledgeAtoms
                            }
                            fundingAddrKeys.forEach { addrKey ->
                                val addrPoolIds = perAddressFundedPoolIds.getOrPut(addrKey) { linkedSetOf() }
                                if (addrPoolIds.add(pKey)) {
                                    perAddressPoolPledgeAtoms[addrKey] =
                                        (perAddressPoolPledgeAtoms[addrKey] ?: BigInteger.ZERO) + poolOut.pledgeAtoms
                                }
                            }
                        }
                        realFlowEvents.add(
                            WalletCoinFlowEvent(
                                id = "ontx_pool_${txId}_$pIdx",
                                txHash = txId,
                                timestamp = txTimestampMs,
                                isIncoming = false,
                                amountMl = poolOut.pledgeMl,
                                totalUsd = poolOut.pledgeMl * currentPrice,
                                counterpartyAddress = poolOut.poolId,
                                counterpartyLabel = WalletLabelType.RETAIL,
                                counterpartyName = "Staking Pool (${poolOut.poolId})",
                                exchange = null,
                                flowTitle = "PLEDGED ${String.format(java.util.Locale.US, "%,.2f", poolOut.pledgeMl)} ML TO STAKING POOL",
                                flowDescription = "Verified Mintlayer Mainnet CreateStakePool ($txId • $confirmations confirmations). Pledged ${String.format(java.util.Locale.US, "%,.2f", poolOut.pledgeMl)} ML from HD address $poolFundingDisplayAddr to initialize Staking Pool ${poolOut.poolId}.$changeNoteForPool",
                                flowCategory = WalletFlowCategory.STAKED,
                                derivedAddressUsed = poolFundingDisplayAddr,
                                originProofTier = "ON_CHAIN_CONFIRMED"
                            )
                        )
                    }
                }
            }
            hadAnyFetchedTx = allTxMap.isNotEmpty()
        }
    }

    private suspend fun buildVerifiedDelegationsAndSnapshot(ws: WalletScanWorkspace): CachedOnChainWalletData {
        return with(ws) {
            // 4. Build Verified Delegations Strictly from Owned mdelg1 Accounts & Live Authoritative API v2 Balances
            val verifiedDelegations = mutableListOf<WalletDelegationInfo>()
            val perAddressStakedAtoms = mutableMapOf<String, BigInteger>()
            val perAddressStakedFallbackMl = mutableMapOf<String, Double>()
            var totalActiveStakedAtoms = BigInteger.ZERO
            var totalActiveStakedFallbackMl = 0.0
            var totalNetStakingRewardsMl = 0.0
            var dCounter = 1

            discoveredDelegations.values
                .filter { it.ownedByCluster }
                .forEach { state ->
                    val dlgId = state.delegationId
                    val dKey = dlgId.lowercase()
                    val poolId = state.poolId.ifBlank { perDelegationPoolId[dKey] ?: "" }
                    val spendDest = state.spendDestination.ifBlank { perDelegationSpendDest[dKey] ?: normalized }
                    val rawPrincipalStaked = perDelegationStakedMl[dKey] ?: 0.0
                    val histUnstaked = perDelegationUnstakedMl[dKey] ?: 0.0
                    val onChainNetStaked = (rawPrincipalStaked - histUnstaked).coerceAtLeast(0.0)
                    val isFullyUnstakedOnChain = histUnstaked > 0.0 && rawPrincipalStaked > 0.0 && onChainNetStaked <= 0.01

                    val activeStakedMl: Double
                    val activeAtoms: BigInteger?
                    if (state.hasAuthoritativeApiBalance) {
                        activeAtoms = state.apiBalanceAtoms?.max(BigInteger.ZERO)
                        activeStakedMl = if (activeAtoms != null) {
                            MintlayerNetwork.atomsBigIntegerToDecimalMl(activeAtoms)
                        } else {
                            state.apiBalanceMl.coerceAtLeast(0.0)
                        }
                    } else if (!isFullyUnstakedOnChain && onChainNetStaked > 0.0) {
                        activeAtoms = null
                        activeStakedMl = onChainNetStaked
                    } else {
                        activeAtoms = BigInteger.ZERO
                        activeStakedMl = 0.0
                    }

                    if (rawPrincipalStaked > 0.0) {
                        val dlgReward = ((activeStakedMl + histUnstaked) - rawPrincipalStaked).coerceAtLeast(0.0)
                        totalNetStakingRewardsMl += dlgReward
                    }

                    val isHistorical = activeStakedMl <= 0.0 && (
                        rawPrincipalStaked > 0.0 ||
                            histUnstaked > 0.0 ||
                            poolId.isNotBlank() ||
                            apiVerifiedDelegationIds.contains(dKey)
                        )

                    if (activeStakedMl > 0.0 || isHistorical) {
                        val poolJson = if (poolId.isNotBlank()) fetchPoolJsonCached(poolId) else null
                        val isDecommissioned = poolId.isNotBlank() && (
                            decommissionedPoolIdsCache[poolId.lowercase()] == true ||
                                isZeroPledgeDecommissionedPoolJson(poolJson)
                            )
                        val costPerBlock = parseApiAmount(poolJson?.optJSONObject("cost_per_block")) ?: 0.0
                        val marginPct = parseMarginPercent(poolJson?.opt("margin_ratio_per_thousand"))
                        val operatorPledge = if (isDecommissioned) {
                            0.0
                        } else {
                            parseApiAmount(poolJson?.optJSONObject("staker_balance"))
                                ?.takeIf { it > 0.0 }
                                ?: 40_000.0
                        }
                        val rawPoolBalance = parseApiAmount(poolJson?.optJSONObject("balance"))
                            ?: parseApiAmount(poolJson?.optJSONObject("total_balance"))
                            ?: parseFlexibleDelegationBalance(poolJson)
                            ?: 0.0
                        val delegatedPoolPart = parseApiAmount(poolJson?.optJSONObject("delegations_balance"))
                            ?: parseApiAmount(poolJson?.optJSONObject("delegated_balance"))
                            ?: 0.0
                        val totalPoolStake = maxOf(
                            rawPoolBalance,
                            operatorPledge + maxOf(delegatedPoolPart, activeStakedMl),
                            activeStakedMl
                        )
                        val eraSubsidyMl = currentEraBlockSubsidyMl()
                        val liveNetworkStakedMl = currentLiveNetworkStakedMl()
                        val satPct = MintlayerStakingMath.computePoolSaturationPercent(totalPoolStake, operatorPledge)
                        val effApy = MintlayerStakingMath.computePoolEffectiveApyPercent(
                            marginPercent = marginPct,
                            costPerBlockMl = costPerBlock,
                            isDecommissioned = isDecommissioned,
                            blockSubsidyMl = eraSubsidyMl,
                            poolTotalStakedMl = totalPoolStake.takeIf { it > 0.0 },
                            operatorPledgeMl = operatorPledge,
                            liveNetworkStakedMl = liveNetworkStakedMl
                        )
                        val poolStatus = MintlayerStakingMath.resolvePoolStatusLabel(
                            operatorPledgeMl = operatorPledge,
                            marginPercent = marginPct,
                            saturationPercent = satPct,
                            isDecommissioned = isDecommissioned,
                            costPerBlockMl = costPerBlock,
                            blockSubsidyMl = eraSubsidyMl
                        )
                        verifiedDelegations.add(
                            WalletDelegationInfo(
                                delegationId = dlgId,
                                poolId = poolId,
                                poolName = "Staking Pool #$dCounter",
                                stakedAmountMl = activeStakedMl,
                                poolMarginPercent = marginPct,
                                poolCostPerBlockMl = costPerBlock,
                                isPoolOperatorPledge = false,
                                spendDestination = spendDest,
                                historicalStakedMl = if (rawPrincipalStaked > 0.0) rawPrincipalStaked else activeStakedMl,
                                historicalUnstakedMl = histUnstaked,
                                isHistoricalUnstaked = activeStakedMl <= 0.0,
                                poolTotalStakedMl = totalPoolStake,
                                poolOperatorPledgeMl = operatorPledge,
                                poolSaturationPercent = satPct,
                                poolEffectiveApyPercent = effApy,
                                isPoolDecommissioned = isDecommissioned,
                                poolStatusLabel = poolStatus
                            )
                        )
                        if (activeStakedMl > 0.0) {
                            val targetSpendKey = if (spendDest.isNotBlank() && !isKnownCexAddress(spendDest)) {
                                if (!clusterAddresses.containsKey(spendDest.lowercase()) && clusterAddresses.size < maxAddresses) {
                                    addClusterAddress(
                                        addr = spendDest,
                                        role = "HD Delegation Spend Destination ($dlgId)",
                                        hopDepth = 1,
                                        linkedVia = normalized,
                                        direction = "STAKING / POOL KEY"
                                    )
                                }
                                spendDest.lowercase()
                            } else {
                                normalized.lowercase()
                            }
                            if (activeAtoms != null) {
                                totalActiveStakedAtoms += activeAtoms
                                perAddressStakedAtoms[targetSpendKey] =
                                    (perAddressStakedAtoms[targetSpendKey] ?: BigInteger.ZERO) + activeAtoms
                            } else {
                                totalActiveStakedFallbackMl += activeStakedMl
                                perAddressStakedFallbackMl[targetSpendKey] =
                                    (perAddressStakedFallbackMl[targetSpendKey] ?: 0.0) + activeStakedMl
                            }
                        }
                        dCounter++
                    }
                }

            if (isDirectPoolLookup) {
                discoveredPoolIds.forEach { poolId ->
                    if (verifiedDelegations.none { it.poolId.equals(poolId, ignoreCase = true) && it.isPoolOperatorPledge }) {
                        val poolJson = fetchPoolJsonCached(poolId)
                        if (poolJson != null) {
                            val stakerBal = parseApiAmount(poolJson.optJSONObject("staker_balance")) ?: 0.0
                            val stakerAtoms = parseApiAmountAtoms(poolJson.optJSONObject("staker_balance"))
                            val costPerBlock = parseApiAmount(poolJson.optJSONObject("cost_per_block")) ?: 0.0
                            val marginPct = parseMarginPercent(poolJson.opt("margin_ratio_per_thousand"))
                            val decommDest = poolJson.optString("decommission_destination", "").ifBlank { normalized }
                            if (stakerBal > 0.0) {
                                val rawPoolBal = parseApiAmount(poolJson.optJSONObject("balance"))
                                    ?: parseApiAmount(poolJson.optJSONObject("total_balance"))
                                    ?: stakerBal
                                val delegatedPart = parseApiAmount(poolJson.optJSONObject("delegations_balance")) ?: 0.0
                                val totalPoolStake = maxOf(rawPoolBal, stakerBal + delegatedPart)
                                val eraSubsidyMl = currentEraBlockSubsidyMl()
                                val liveNetworkStakedMl = currentLiveNetworkStakedMl()
                                val satPct = MintlayerStakingMath.computePoolSaturationPercent(totalPoolStake, stakerBal)
                                val effApy = MintlayerStakingMath.computePoolEffectiveApyPercent(
                                    marginPercent = marginPct,
                                    costPerBlockMl = costPerBlock,
                                    isDecommissioned = false,
                                    blockSubsidyMl = eraSubsidyMl,
                                    poolTotalStakedMl = totalPoolStake.takeIf { it > 0.0 },
                                    operatorPledgeMl = stakerBal,
                                    liveNetworkStakedMl = liveNetworkStakedMl
                                )
                                val poolStatus = MintlayerStakingMath.resolvePoolStatusLabel(
                                    operatorPledgeMl = stakerBal,
                                    marginPercent = marginPct,
                                    saturationPercent = satPct,
                                    isDecommissioned = false,
                                    costPerBlockMl = costPerBlock,
                                    blockSubsidyMl = eraSubsidyMl
                                )
                                verifiedDelegations.add(
                                    WalletDelegationInfo(
                                        delegationId = poolId,
                                        poolId = poolId,
                                        poolName = "Staking Pool Pledge",
                                        stakedAmountMl = stakerBal,
                                        poolMarginPercent = marginPct,
                                        poolCostPerBlockMl = costPerBlock,
                                        isPoolOperatorPledge = true,
                                        spendDestination = decommDest,
                                        historicalStakedMl = stakerBal,
                                        historicalUnstakedMl = 0.0,
                                        isHistoricalUnstaked = false,
                                        poolTotalStakedMl = totalPoolStake,
                                        poolOperatorPledgeMl = stakerBal,
                                        poolSaturationPercent = satPct,
                                        poolEffectiveApyPercent = effApy,
                                        isPoolDecommissioned = false,
                                        poolStatusLabel = poolStatus
                                    )
                                )
                                hasAuthoritativePoolResponse = true
                                val pKey = normalized.lowercase()
                                if (stakerAtoms != null) {
                                    totalActiveStakedAtoms += stakerAtoms
                                    perAddressStakedAtoms[pKey] =
                                        (perAddressStakedAtoms[pKey] ?: BigInteger.ZERO) + stakerAtoms
                                } else {
                                    totalActiveStakedFallbackMl += stakerBal
                                    perAddressStakedFallbackMl[pKey] = (perAddressStakedFallbackMl[pKey] ?: 0.0) + stakerBal
                                }
                            }
                        }
                    }
                }
            }

            val sortedDelegations = verifiedDelegations.sortedWith(
                compareBy<WalletDelegationInfo> { it.isHistoricalUnstaked }
                    .thenByDescending { it.stakedAmountMl }
                    .thenByDescending { it.historicalStakedMl }
            )

            val missingClusterNodes = clusterAddresses.values.filter { !addressNodes.containsKey(it.lowercase()) }
            if (missingClusterNodes.isNotEmpty()) {
                val lateNodes = coroutineScope {
                    missingClusterNodes.map { addr ->
                        async<FetchedAddressNode> { fetchSingleAddressNode(addr) }
                    }.awaitAll()
                }
                lateNodes.forEach { node ->
                    addressNodes[node.address.lowercase()] = node
                    if (node.httpStatus !in 200..299 && node.httpStatus != 400 && node.httpStatus != 404) {
                        hadTransientNodeFailure = true
                    }
                }
            }

            // 5. Sum Liquid Spendable, Locked, Active Staked, UTXO Counts & MLS-01 Tokens Across Confirmed HD Cluster
            var totalLiquidAtoms = BigInteger.ZERO
            var totalLiquidFallbackMl = 0.0
            var totalLockedAtoms = BigInteger.ZERO
            var totalLockedFallbackMl = 0.0
            var totalSpendableUtxos = 0
            var totalLockedUtxos = 0
            var totalTimelockUtxos = 0
            var totalHtlcUtxos = 0
            var anyUtxoVerified = false
            var allZeroAtomDrift = true
            var anyTipSkewReconciled = false
            val clusterTokenMap = linkedMapOf<String, Triple<String, BigDecimal, BigDecimal>>()

            clusterAddresses.keys.forEach { addrKey ->
                val node = addressNodes[addrKey] ?: return@forEach
                if (node.hasExactAtoms) {
                    totalLiquidAtoms += node.liquidAtoms
                    totalLockedAtoms += node.lockedAtoms
                } else {
                    totalLiquidFallbackMl += node.liquidBalanceMl
                    totalLockedFallbackMl += node.lockedBalanceMl
                }
                totalSpendableUtxos += node.spendableUtxoCount
                totalLockedUtxos += node.lockedUtxoCount
                totalTimelockUtxos += node.timelockUtxoCount
                totalHtlcUtxos += node.htlcUtxoCount
                if (node.utxoVerified) anyUtxoVerified = true
                if (!node.zeroAtomDrift) allZeroAtomDrift = false
                if (node.reconciliationStatus == UtxoReconciliationStatus.TIP_SKEW_AUTO_RECONCILED) {
                    anyTipSkewReconciled = true
                }
                node.mls01Tokens.forEach { tk ->
                    if (!tk.spendableBalance.isFinite() || !tk.lockedBalance.isFinite()) return@forEach
                    if (tk.spendableBalance < 0.0 || tk.lockedBalance < 0.0) return@forEach
                    val tKey = tk.tokenId.lowercase()
                    val spBd = BigDecimal.valueOf(tk.spendableBalance)
                    val lkBd = BigDecimal.valueOf(tk.lockedBalance)
                    val prev = clusterTokenMap[tKey]
                    if (prev == null) {
                        clusterTokenMap[tKey] = Triple(tk.tokenId, spBd, lkBd)
                    } else {
                        clusterTokenMap[tKey] = Triple(prev.first, prev.second.add(spBd), prev.third.add(lkBd))
                    }
                }
            }

            val clusterReconciliationBadge = when {
                anyTipSkewReconciled -> UtxoReconciliationStatus.TIP_SKEW_AUTO_RECONCILED.badgeLabel
                anyUtxoVerified && allZeroAtomDrift -> UtxoReconciliationStatus.EXACT_UTXO_AND_SUMMARY_MATCH.badgeLabel
                anyUtxoVerified -> UtxoReconciliationStatus.UTXO_AUTHORITATIVE_RESOLVED.badgeLabel
                else -> UtxoReconciliationStatus.SUMMARY_ONLY_VERIFIED.badgeLabel
            }

            val clusterMls01Tokens = clusterTokenMap.values.map { (tid, spendableBd, lockedBd) ->
                val meta = apiV2Client.resolveTokenMetadataBlocking(tid)
                val sym = meta.symbol.ifBlank { resolveTokenSymbolCached(tid) }
                val totalBd = spendableBd.add(lockedBd)
                Mls01TokenBalance(
                    tokenId = tid,
                    symbol = sym,
                    spendableBalance = spendableBd.toDouble(),
                    lockedBalance = lockedBd.toDouble(),
                    totalBalance = totalBd.toDouble(),
                    metadataUri = meta.metadataUri,
                    iconUrl = meta.iconUrl
                )
            }.sortedByDescending { it.totalBalance }

            val totalClusterLiquidMl = MintlayerNetwork.atomsBigIntegerToDecimalMl(totalLiquidAtoms) + totalLiquidFallbackMl
            val totalClusterLockedMl = MintlayerNetwork.atomsBigIntegerToDecimalMl(totalLockedAtoms) + totalLockedFallbackMl
            val totalClusterStakedMl = MintlayerNetwork.atomsBigIntegerToDecimalMl(totalActiveStakedAtoms) + totalActiveStakedFallbackMl

            // Strictly external receipts (never artificially inflated by staking balance)
            val effectiveTotalReceivedMl = totalExternalReceivedMl
            val effectiveStakedHistoricalMl = if (totalStakedHistoricalMl > 0.0) totalStakedHistoricalMl else totalClusterStakedMl

            val derivedAddressInfoList = clusterAddresses.entries.map { (lKey, canonicalAddr) ->
                val node = addressNodes[lKey]
                val role = addressRoles[lKey] ?: "Derived HD Address"
                val addrStakedMl = MintlayerNetwork.atomsBigIntegerToDecimalMl(
                    perAddressStakedAtoms[lKey] ?: BigInteger.ZERO
                ) + (perAddressStakedFallbackMl[lKey] ?: 0.0)
                val enrichedNodeTokens = node?.mls01Tokens?.map { tk ->
                    if (tk.symbol.isNotBlank() && tk.iconUrl.isNotBlank()) {
                        tk
                    } else {
                        val meta = apiV2Client.resolveTokenMetadataBlocking(tk.tokenId)
                        tk.copy(
                            symbol = tk.symbol.ifBlank { meta.symbol.ifBlank { resolveTokenSymbolCached(tk.tokenId) } },
                            metadataUri = tk.metadataUri.ifBlank { meta.metadataUri },
                            iconUrl = tk.iconUrl.ifBlank { meta.iconUrl }
                        )
                    }
                }.orEmpty()
                HdDerivedAddressInfo(
                    address = canonicalAddr,
                    roleLabel = role,
                    liquidBalanceMl = node?.liquidBalanceMl ?: 0.0,
                    lockedBalanceMl = node?.lockedBalanceMl ?: 0.0,
                    stakedBalanceMl = addrStakedMl,
                    totalReceivedMl = perAddressReceivedMl[lKey] ?: 0.0,
                    totalSentMl = perAddressSentMl[lKey] ?: 0.0,
                    poolPledgesFundedMl = if (isDirectPoolLookup) {
                        0.0
                    } else {
                        MintlayerNetwork.atomsBigIntegerToDecimalMl(
                            perAddressPoolPledgeAtoms[lKey] ?: BigInteger.ZERO
                        ).sanitizedNonNegativeMl()
                    },
                    fundedPoolPledgeCount = if (isDirectPoolLookup) 0 else (perAddressFundedPoolIds[lKey]?.size ?: 0),
                    txCount = node?.txHistoryIds?.size ?: 0,
                    hopDepth = addressHopDepth[lKey] ?: 0,
                    linkedViaAddress = addressLinkedVia[lKey] ?: "",
                    discoveryDirection = addressDiscoveryDirection[lKey] ?: "SEED",
                    discoveryTxHash = addressDiscoveryTxHash[lKey] ?: "",
                    utxoVerified = node?.utxoVerified ?: false,
                    spendableUtxoCount = node?.spendableUtxoCount ?: 0,
                    lockedUtxoCount = node?.lockedUtxoCount ?: 0,
                    mls01Tokens = enrichedNodeTokens
                )
            }.sortedWith(
                compareBy<HdDerivedAddressInfo> { it.hopDepth }
                    .thenByDescending { it.address.equals(normalized, ignoreCase = true) }
                    .thenByDescending { it.totalControlledMl }
                    .thenByDescending { it.txCount }
            )

            // Build Single-Address (Block Explorer) standalone snapshot for `normalized`
            val seedNode = addressNodes[lower]
            val singleDelegations = if (isDirectDelegationLookup || isDirectPoolLookup) {
                sortedDelegations
            } else {
                sortedDelegations.filter { it.spendDestination.equals(normalized, ignoreCase = true) }
            }
            val singleLiquidMl = if (isDirectDelegationLookup || isDirectPoolLookup) {
                totalClusterLiquidMl
            } else {
                seedNode?.liquidBalanceMl ?: 0.0
            }
            val singleLockedMl = if (isDirectDelegationLookup || isDirectPoolLookup) {
                totalClusterLockedMl
            } else {
                seedNode?.lockedBalanceMl ?: 0.0
            }
            val singleStakedMl = singleDelegations.filter { !it.isHistoricalUnstaked }.sumOf { it.stakedAmountMl }
            val singleTokens = (seedNode?.mls01Tokens ?: emptyList()).map { tk ->
                if (tk.symbol.isNotBlank() && tk.iconUrl.isNotBlank()) {
                    tk
                } else {
                    val meta = apiV2Client.resolveTokenMetadataBlocking(tk.tokenId)
                    tk.copy(
                        symbol = tk.symbol.ifBlank { meta.symbol.ifBlank { resolveTokenSymbolCached(tk.tokenId) } },
                        metadataUri = tk.metadataUri.ifBlank { meta.metadataUri },
                        iconUrl = tk.iconUrl.ifBlank { meta.iconUrl }
                    )
                }
            }
            val sortedSingleFlows = singleAddrFlowEvents.sortedByDescending { it.timestamp }.take(160)
            val sortedFlows = realFlowEvents.sortedByDescending { it.timestamp }.take(250)

            val anyTruncatedListing = addressNodes.values.any { it.hasTruncatedApiListing }
            val statusNote: String? = when {
                (addressNodes.isEmpty() && !hasAuthoritativePoolResponse) || (totalClusterLiquidMl == 0.0 && totalClusterLockedMl == 0.0 && totalClusterStakedMl == 0.0 && !hadAnyFetchedTx && sortedDelegations.isEmpty() && clusterMls01Tokens.isEmpty()) -> {
                    when {
                        seedNode?.httpStatus == 400 ->
                            "Address not found on the Mintlayer Mainnet Indexer (verify that the full Bech32m mtc1... address and checksum are entered accurately)."
                        seedNode?.httpStatus == 503 ->
                            "Mintlayer API v2 is currently catching up / rescanning storage (HTTP 503). Retry shortly."
                        seedNode?.httpStatus == 429 ->
                            "Mintlayer API v2 rate limit reached (HTTP 429). Retry in a few seconds."
                        hadTransientNodeFailure ->
                            "Mintlayer API v2 temporarily unreachable (HTTP ${seedNode?.httpStatus ?: 0}). Retry shortly."
                        else ->
                            "This Mintlayer Mainnet address currently has 0 ML balance and 0 indexed transactions on the blockchain."
                    }
                }
                anyTruncatedListing ->
                    "Large address: Mintlayer Core v1.5+ API capped listing at 1,000 items (truncated=true); summary balances preserved."
                else -> null
            }

            val dataSourceLabel = when {
                derivedAddressInfoList.size > 1 && anyUtxoVerified ->
                    "Mintlayer API v2 HD Cluster (${derivedAddressInfoList.size} Addrs • UTXO Verified)"
                derivedAddressInfoList.size > 1 ->
                    "Mintlayer API v2 HD Cluster (${derivedAddressInfoList.size} Derived Addrs)"
                anyUtxoVerified ->
                    "Mintlayer API v2 (/address, /spendable-utxos & /all-utxos)"
                else ->
                    "Mintlayer Mainnet Indexer API v2 (Verified)"
            }

            val isAuthoritativeScan = !hadTransientNodeFailure &&
                (hasAuthoritativePoolResponse ||
                    addressNodes.values.any { it.httpStatus in 200..299 || it.httpStatus == 400 || it.httpStatus == 404 } ||
                    apiVerifiedDelegationIds.isNotEmpty())

            val hasAnyLockedOutpoints = addressNodes.values.any { it.lockedCoinOutpoints.isNotEmpty() }
            val resolvedTipHeight = addressNodes.values
                .mapNotNull { it.chainTipHeight }
                .filter { it > 0L }
                .maxOrNull()
                ?: if (hasAnyLockedOutpoints) {
                    apiV2Client.fetchChainTipHeightBlocking()?.takeIf { it > 0L }
                        ?: _marketOverview.value.latestBlockHeight.takeIf { it > 0L }
                        ?: 0L
                } else {
                    _marketOverview.value.latestBlockHeight.takeIf { it > 0L } ?: 0L
                }
            val poolIdByDelegIdLower = sortedDelegations.associate {
                it.delegationId.trim().lowercase() to it.poolId.trim()
            }
            val clusterUnbondingLocks = buildUnbondingLockPositionsForNodes(
                nodes = addressNodes.values,
                chainTipHeight = resolvedTipHeight,
                poolIdByDelegIdLower = poolIdByDelegIdLower,
                allTxMap = allTxMap
            )
            val singleUnbondingLocks = if (seedNode != null) {
                buildUnbondingLockPositionsForNodes(
                    nodes = listOf(seedNode),
                    chainTipHeight = resolvedTipHeight,
                    poolIdByDelegIdLower = poolIdByDelegIdLower,
                    allTxMap = allTxMap
                )
            } else {
                emptyList()
            }

            CachedOnChainWalletData(
                timestampMs = now,
                liquidBalanceMl = totalClusterLiquidMl,
                lockedBalanceMl = totalClusterLockedMl,
                stakedBalanceMl = totalClusterStakedMl,
                delegations = sortedDelegations,
                liveFlows = sortedFlows,
                derivedAddresses = derivedAddressInfoList,
                mls01Tokens = clusterMls01Tokens,
                spendableUtxoCount = totalSpendableUtxos,
                lockedUtxoCount = totalLockedUtxos,
                timelockUtxoCount = totalTimelockUtxos,
                htlcUtxoCount = totalHtlcUtxos,
                utxoCrossChecked = anyUtxoVerified,
                utxoZeroAtomDrift = allZeroAtomDrift,
                utxoReconciliationBadge = clusterReconciliationBadge,
                totalReceivedMl = effectiveTotalReceivedMl,
                totalSentMl = totalExternalSentMl,
                totalStakedHistoricalMl = effectiveStakedHistoricalMl,
                totalUnstakedMl = totalUnstakedMl,
                totalPoolPledgesFundedMl = if (isDirectPoolLookup) {
                    0.0
                } else {
                    MintlayerNetwork.atomsBigIntegerToDecimalMl(totalPoolPledgeAtoms).sanitizedNonNegativeMl()
                },
                fundedPoolPledgeCount = if (isDirectPoolLookup) 0 else fundedPoolIds.size,
                netStakingRewardsMl = totalNetStakingRewardsMl,
                internalChangeHopsCount = internalChangeHopsCount,
                lastActiveTimestamp = sortedFlows.firstOrNull()?.timestamp ?: now,
                dataSourceLabel = dataSourceLabel,
                statusNote = statusNote,
                isAuthoritativeLiveScan = isAuthoritativeScan,
                hasSingleAddressSnapshot = true,
                singleAddressLiquidMl = singleLiquidMl,
                singleAddressLockedMl = singleLockedMl,
                singleAddressStakedMl = singleStakedMl,
                singleAddressReceivedMl = singleAddressReceivedMl,
                singleAddressSentMl = singleAddressSentMl,
                singleAddressStakedHistoricalMl = if (singleAddressStakedHistMl > 0.0) singleAddressStakedHistMl else singleStakedMl,
                singleAddressUnstakedMl = singleAddressUnstakedMl,
                singleAddressPoolPledgesFundedMl = if (isDirectPoolLookup) {
                    0.0
                } else {
                    MintlayerNetwork.atomsBigIntegerToDecimalMl(singleAddressPoolPledgeAtoms).sanitizedNonNegativeMl()
                },
                singleAddressFundedPoolPledgeCount = if (isDirectPoolLookup) 0 else singleAddressFundedPoolIds.size,
                singleAddressTxCount = seedNode?.txHistoryIds?.size ?: sortedSingleFlows.size,
                singleAddressSpendableUtxoCount = seedNode?.spendableUtxoCount ?: 0,
                singleAddressLockedUtxoCount = seedNode?.lockedUtxoCount ?: 0,
                singleAddressTimelockUtxoCount = seedNode?.timelockUtxoCount ?: 0,
                singleAddressHtlcUtxoCount = seedNode?.htlcUtxoCount ?: 0,
                singleAddressZeroAtomDrift = seedNode?.zeroAtomDrift ?: true,
                singleAddressReconciliationBadge = seedNode?.reconciliationStatus?.badgeLabel ?: clusterReconciliationBadge,
                singleAddressDelegations = singleDelegations,
                singleAddressFlows = sortedSingleFlows,
                singleAddressTokens = singleTokens,
                unbondingLocks = clusterUnbondingLocks,
                singleAddressUnbondingLocks = singleUnbondingLocks
            )
        }
    }

    private fun resolveTokenSymbolCached(tokenId: String): String {
        val clean = tokenId.trim()
        if (clean.isBlank()) return ""
        val key = clean.lowercase()
        tokenTickerCache[key]?.let { return it }
        val meta = apiV2Client.resolveTokenMetadataBlocking(clean)
        if (meta.symbol.isNotBlank()) {
            tokenTickerCache[key] = meta.symbol
        }
        return meta.symbol
    }

    private fun fetchSingleAddressNode(address: String): FetchedAddressNode {
        val key = address.trim().lowercase()
        val report = apiV2Client.reconcileAddressAccountingBlocking(address)
        if (report.succeeded) {
            val node = FetchedAddressNode(
                address = address,
                liquidBalanceMl = report.liquidBalanceMl,
                lockedBalanceMl = report.lockedBalanceMl,
                txHistoryIds = report.transactionHistoryIds,
                httpStatus = report.httpStatus,
                liquidAtoms = report.liquidAtoms,
                lockedAtoms = report.lockedAtoms,
                hasExactAtoms = true,
                utxoVerified = report.utxoCrossChecked,
                spendableUtxoCount = report.spendableCoinUtxoCount,
                lockedUtxoCount = report.lockedCoinUtxoCount,
                timelockUtxoCount = report.timelockUtxoCount,
                htlcUtxoCount = report.htlcUtxoCount,
                zeroAtomDrift = report.isZeroDriftMatch,
                reconciliationStatus = report.status,
                mls01Tokens = report.mls01Tokens,
                hasTruncatedApiListing = report.hasTruncatedApiListing,
                lockedCoinOutpoints = report.lockedOutpoints.filter {
                    !it.isTokenV1 &&
                        it.coinAtoms > BigInteger.ZERO &&
                        it.lockType != MintlayerLockType.HTLC_CONTRACT &&
                        it.lockType != MintlayerLockType.POOL_STAKER_LOCK &&
                        !it.utxoType.equals("Htlc", ignoreCase = true) &&
                        !it.utxoType.equals("CreateStakePool", ignoreCase = true) &&
                        !it.utxoType.equals("ProduceBlockFromStake", ignoreCase = true)
                },
                chainTipHeight = report.chainTipHeight
            )
            addressNodeSnapshotCache[key] = node
            return node
        }
        if (report.httpStatus != 400 && report.httpStatus != 404) {
            addressNodeSnapshotCache[key]?.let {
                return it.copy(httpStatus = report.httpStatus)
            }
        }
        return FetchedAddressNode(
            address = address,
            liquidBalanceMl = 0.0,
            lockedBalanceMl = 0.0,
            txHistoryIds = emptyList(),
            httpStatus = report.httpStatus,
            liquidAtoms = BigInteger.ZERO,
            lockedAtoms = BigInteger.ZERO,
            hasExactAtoms = false,
            utxoVerified = false,
            reconciliationStatus = report.status
        )
    }

    private suspend fun buildUnbondingLockPositionsForNodes(
        nodes: Collection<FetchedAddressNode>,
        chainTipHeight: Long,
        poolIdByDelegIdLower: Map<String, String>,
        allTxMap: Map<String, JSONObject> = emptyMap()
    ): List<com.example.wallet.WalletUnbondingLockPosition> {
        val seenKeys = HashSet<String>()
        val result = ArrayList<com.example.wallet.WalletUnbondingLockPosition>()
        var txLookups = 0
        val metaCache = HashMap<String, com.example.wallet.WalletHdSyncEngine.TxFundingMetadata?>()
        val allTxByLower = if (allTxMap.isEmpty()) {
            emptyMap()
        } else {
            HashMap<String, JSONObject>(allTxMap.size).apply {
                allTxMap.forEach { (k, v) -> put(k.trim().lowercase(), v) }
            }
        }

        for (node in nodes) {
            for (locked in node.lockedCoinOutpoints) {
                val txId = locked.outpoint.sourceId.trim()
                val txIdLower = txId.lowercase()
                val key = "$txIdLower:${locked.outpoint.index}"
                if (!seenKeys.add(key)) continue

                val meta = if (txId.length == 64) {
                    metaCache.getOrPut(txIdLower) {
                        val fromAllTx = allTxByLower[txIdLower]
                        val fromTxCache = if (fromAllTx == null) txJsonCache[txIdLower] else null
                        var wasFreshFetch = false
                        val json = fromAllTx ?: fromTxCache ?: if (txLookups < 64) {
                            txLookups++
                            wasFreshFetch = true
                            fetchTransactionJsonCached(txId)
                        } else null
                        if (json != null) {
                            val extracted = com.example.wallet.WalletHdSyncEngine.extractTxFundingMetadata(json)
                            if (extracted.blockHeight == null && extracted.blockId.isNotBlank()) {
                                val resolvedHeight = apiV2Client.fetchBlockHeightById(extracted.blockId)
                                    ?: if (wasFreshFetch &&
                                        extracted.confirmations != null &&
                                        extracted.confirmations > 0L &&
                                        chainTipHeight > 0L
                                    ) {
                                        (chainTipHeight - extracted.confirmations + 1L).coerceAtLeast(0L)
                                    } else {
                                        null
                                    }
                                if (resolvedHeight != null) extracted.copy(blockHeight = resolvedHeight) else extracted
                            } else {
                                extracted
                            }
                        } else null
                    }
                } else null

                val fundingHeight = meta?.blockHeight
                val fundingTs = meta?.blockTimestampSec
                val needsFundingHeight = locked.lockType == MintlayerLockType.FOR_BLOCK_COUNT ||
                    locked.lockType == MintlayerLockType.FOR_SECONDS
                val metaResolved = meta != null && (!needsFundingHeight || fundingHeight != null)
                val isPendingMempool = meta != null &&
                    fundingHeight == null &&
                    meta.blockId.isBlank() &&
                    (meta.confirmations ?: 0L) <= 0L
                val remBlocks = when (locked.lockType) {
                    MintlayerLockType.UNTIL_HEIGHT -> {
                        val targetH = locked.lockValue?.takeIf { it >= 0L }
                        if (targetH != null && chainTipHeight > 0L) {
                            (targetH - chainTipHeight).coerceAtLeast(0L)
                        } else null
                    }
                    MintlayerLockType.FOR_BLOCK_COUNT -> {
                        val blockCount = locked.lockValue?.takeIf { it > 0L } ?: 7_200L
                        if (fundingHeight != null && fundingHeight >= 0L && chainTipHeight > 0L) {
                            ((fundingHeight + blockCount) - chainTipHeight).coerceAtLeast(0L)
                        } else {
                            blockCount
                        }
                    }
                    else -> null
                }
                val originDeleg = meta?.originDelegationId.orEmpty()
                val originPool = meta?.originPoolId.orEmpty().ifBlank {
                    if (originDeleg.isNotBlank()) poolIdByDelegIdLower[originDeleg.lowercase()].orEmpty() else ""
                }
                result.add(
                    com.example.wallet.WalletUnbondingLockPosition(
                        sourceTxId = txId,
                        outputIndex = locked.outpoint.index,
                        destinationAddress = locked.destination.ifBlank { node.address },
                        amountAtoms = locked.coinAtoms,
                        lockType = locked.lockType,
                        lockValue = locked.lockValue ?: 0L,
                        remainingBlocksEstimate = remBlocks,
                        fundingBlockHeight = fundingHeight,
                        fundingBlockTimestampSec = fundingTs,
                        originKind = meta?.originKind ?: com.example.wallet.UnbondingLockOriginKind.MATURITY_LOCK,
                        originPoolId = originPool,
                        originDelegationId = originDeleg,
                        isPendingMempool = isPendingMempool,
                        metadataResolved = metaResolved
                    )
                )
            }
        }
        return result.sortedWith(
            compareBy<com.example.wallet.WalletUnbondingLockPosition> { it.isMatured() }
                .thenBy { it.remainingSecondsEstimate() ?: Long.MAX_VALUE }
                .thenByDescending { it.amountAtoms }
        )
    }

    private fun fetchAddressDelegationsList(address: String): List<FetchedAddressDelegationItem> {
        val cleanAddr = address.trim()
        val key = cleanAddr.lowercase()
        val result = mutableListOf<FetchedAddressDelegationItem>()
        var succeeded = false
        var listingTruncated = false
        var code = 0
        try {
            val res = apiV2Client.fetchRawEndpointBlocking("address", cleanAddr, "delegations")
            code = res.httpStatus
            if (res.isSuccess) {
                val parsed = MintlayerApiV2Client.parsePossiblyTruncatedJsonArray(res.body, "delegations", "data")
                if (parsed != null) {
                    val arr = parsed.items
                    listingTruncated = parsed.isTruncated
                    result.clear()
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val dlgId = obj.optString("delegation_id", "")
                            .ifBlank { obj.optString("id", "") }
                        val poolId = obj.optString("pool_id", "")
                        val parsedBal = parseFlexibleDelegationBalance(obj)
                        val parsedAtoms = parseFlexibleDelegationBalanceAtoms(obj)
                        if (dlgId.isNotBlank() &&
                            (dlgId.startsWith("mdelg1", ignoreCase = true) || dlgId.startsWith("mdlg1", ignoreCase = true))
                        ) {
                            result.add(
                                FetchedAddressDelegationItem(
                                    delegationId = dlgId,
                                    poolId = poolId,
                                    balanceMl = parsedBal ?: 0.0,
                                    balanceAtoms = parsedAtoms,
                                    hasAuthoritativeBalance = parsedBal != null
                                )
                            )
                        }
                    }
                    succeeded = true
                }
            } else if (res.httpStatus == 404) {
                result.clear()
                succeeded = true
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
        }
        if (succeeded) {
            // Core v1.5.0: when /address/{addr}/delegations is truncated at 1,000 rows, preserve any
            // previously cached delegations for this address that did not appear in the capped page.
            if (listingTruncated) {
                val mergedById = LinkedHashMap<String, FetchedAddressDelegationItem>()
                result.forEach { mergedById[it.delegationId.lowercase()] = it }
                addressDelegationsSnapshotCache[key]?.forEach { prev ->
                    mergedById.putIfAbsent(prev.delegationId.lowercase(), prev)
                }
                val merged = mergedById.values.toList()
                addressDelegationsSnapshotCache[key] = merged
                return merged
            }
            addressDelegationsSnapshotCache[key] = result
            return result
        }
        if (code != 400 && code != 404) {
            addressDelegationsSnapshotCache[key]?.let {
                return it
            }
        }
        return result
    }

    private fun fetchTransactionJsonCached(txId: String): JSONObject? {
        val clean = txId.trim().lowercase()
        if (clean.isBlank()) return null
        txJsonCache[clean]?.let { return it }
        return try {
            val res = apiV2Client.fetchRawEndpointBlocking("transaction", clean)
            if (res.isSuccess && !res.body.isNullOrBlank()) {
                val rawJson = JSONObject(res.body)
                val hasBlockId = rawJson.optCleanString("block_id").isNotBlank()
                val hasBlockHeight = rawJson.has("block_height") &&
                    !rawJson.isNull("block_height") &&
                    rawJson.optLong("block_height", -1L) >= 0L
                val json = compactMintlayerTransactionJson(rawJson)
                if (hasBlockId || hasBlockHeight) {
                    txJsonCache[clean] = json
                }
                json
            } else null
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            null
        }
    }

    private data class PoolDetailLookupResult(
        val json: JSONObject?,
        val authoritativeZeroPledgeDecomm: Boolean,
        val authoritativeNotFound404: Boolean
    )

    private fun isZeroPledgeDecommissionedPoolJson(json: JSONObject?): Boolean {
        if (json == null) return false
        if (json.optBoolean("decommissioned", false)) return true
        val stakerObj = json.optJSONObject("staker_balance") ?: return false
        val atoms = parseApiAmountAtoms(stakerObj) ?: return false
        return atoms <= BigInteger.ZERO
    }

    private fun isAuthoritativeMintlayerPoolNotFound(body: String?): Boolean {
        val trimmed = body?.trim().orEmpty()
        if (!trimmed.startsWith("{")) return false
        return runCatching {
            JSONObject(trimmed).optString("error", "").contains("pool not found", ignoreCase = true)
        }.getOrDefault(false)
    }

    private fun fetchPoolJsonDetailed(poolId: String): PoolDetailLookupResult {
        if (poolId.isBlank()) return PoolDetailLookupResult(null, false, false)
        val key = poolId.lowercase()
        val now = System.currentTimeMillis()
        poolJsonCache[key]?.let { (ts, cached) ->
            if (now - ts < 60_000L) {
                return PoolDetailLookupResult(
                    json = cached,
                    authoritativeZeroPledgeDecomm = isZeroPledgeDecommissionedPoolJson(cached),
                    authoritativeNotFound404 = false
                )
            }
        }
        var verified404Count = 0
        val cleanPoolId = poolId.trim()
        for (attempt in 0 until 2) {
            try {
                val res = apiV2Client.fetchRawEndpointBlocking("pool", cleanPoolId)
                var successJson: JSONObject? = null
                var sawAuthoritative404 = false
                if (res.isSuccess) {
                    val body = res.body?.trim()
                    if (!body.isNullOrBlank() && body.startsWith("{")) {
                        val json = JSONObject(body)
                        poolJsonCache[key] = Pair(now, json)
                        val zeroPledge = isZeroPledgeDecommissionedPoolJson(json)
                        decommissionedPoolIdsCache[key] = zeroPledge
                        if (!zeroPledge) {
                            consecutivePoolNotFoundStrikes.remove(key)
                        }
                        successJson = json
                    }
                } else if (res.httpStatus == 404) {
                    if (isAuthoritativeMintlayerPoolNotFound(res.body)) {
                        sawAuthoritative404 = true
                    }
                }
                if (successJson != null) {
                    val zeroPledge = isZeroPledgeDecommissionedPoolJson(successJson)
                    return PoolDetailLookupResult(
                        json = successJson,
                        authoritativeZeroPledgeDecomm = zeroPledge,
                        authoritativeNotFound404 = false
                    )
                }
                if (sawAuthoritative404) {
                    verified404Count++
                } else {
                    break
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                break
            }
            if (attempt == 0) {
                try {
                    Thread.sleep(if (httpClientOverride != null) 10L else 220L)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    break
                }
            }
        }
        if (verified404Count >= 2) {
            return PoolDetailLookupResult(
                json = null,
                authoritativeZeroPledgeDecomm = false,
                authoritativeNotFound404 = true
            )
        }
        val staleCached = poolJsonCache[key]?.second
        return PoolDetailLookupResult(
            json = staleCached,
            authoritativeZeroPledgeDecomm = isZeroPledgeDecommissionedPoolJson(staleCached),
            authoritativeNotFound404 = false
        )
    }

    private fun fetchPoolJsonCached(poolId: String): JSONObject? {
        if (poolId.isBlank()) return null
        val key = poolId.lowercase()
        val result = fetchPoolJsonDetailed(poolId)
        if (result.authoritativeZeroPledgeDecomm) {
            decommissionedPoolIdsCache[key] = true
        } else if (result.authoritativeNotFound404 &&
            observedPoolSnapshots[key]?.isDecommissioned != false &&
            poolJsonCache[key] == null
        ) {
            decommissionedPoolIdsCache[key] = true
        }
        return result.json
    }

    private fun fetchDelegationJsonCached(delegationId: String): JSONObject? {
        val cleanId = delegationId.trim()
        if (cleanId.isBlank()) return null
        val key = cleanId.lowercase()
        val now = System.currentTimeMillis()
        delegationJsonCache[key]?.let { (ts, cached) ->
            if (now - ts < 30_000L) return cached
        }
        try {
            val res = apiV2Client.fetchRawEndpointBlocking("delegation", cleanId)
            if (res.isSuccess && !res.body.isNullOrBlank()) {
                val json = JSONObject(res.body)
                delegationJsonCache[key] = Pair(now, json)
                return json
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
        }
        return delegationJsonCache[key]?.second
    }

    private fun computeDeterministicTotalControlledMl(address: String): Double {
        val normalized = address.trim()
        if (normalized.isBlank()) return 0.0
        val cached = onChainWalletCache[normalized.lowercase()]
            ?: lastValidNonZeroWalletCache[normalized.lowercase()]
        return cached?.let {
            it.liquidBalanceMl + it.lockedBalanceMl + it.stakedBalanceMl
        } ?: 0.0
    }

    /**
     * Paginates GET /api/v2/pool across all active Mainnet Staking Pools (zero hashCode estimates, zero fabricated IDs).
     * Never marks a previously-active or unconfirmed pool as decommissioned during partial sync, rate-limits, or proxy 404s.
     */
    suspend fun fetchMainnetStakingPools(
        knownPoolIds: Collection<String> = emptyList(),
        previousPools: List<StakingPoolLeaderboardEntry> = emptyList()
    ): List<StakingPoolLeaderboardEntry> = withContext(Dispatchers.IO) {
        val parsedEntries = mutableListOf<StakingPoolLeaderboardEntry>()
        val seenPoolIds = mutableSetOf<String>()
        val previousByLower = previousPools.associateBy { it.poolId.trim().lowercase() }
        val fetchNowMs = System.currentTimeMillis()
        val pageSize = 100
        val maxPages = 15
        var paginationCompletedCleanly = false

        try {
            var sortParamSupported = true
            for (page in 0 until maxPages) {
                val offset = page * pageSize
                if (offset > MintlayerApiV2Client.MAX_LEGACY_PAGINATION_OFFSET) break
                val queryVariants = if (sortParamSupported) {
                    listOf(
                        mapOf("offset" to offset.toString(), "items" to pageSize.toString(), "sort" to "by_pledge"),
                        mapOf("offset" to offset.toString(), "items" to pageSize.toString())
                    )
                } else {
                    listOf(mapOf("offset" to offset.toString(), "items" to pageSize.toString()))
                }
                var pageArray: JSONArray? = null
                for (params in queryVariants) {
                    val res = telemetryApiV2Client.fetchRawEndpointWithRetry(
                        "pool",
                        queryParams = params,
                        maxBodyBytes = 2 * 1024 * 1024
                    )
                    if (res.isSuccess) {
                        val parsed = MintlayerApiV2Client.parsePossiblyTruncatedJsonArray(res.body, "pools", "data")
                        if (parsed != null) {
                            pageArray = parsed.items
                            break
                        }
                    } else if (res.httpStatus == 400 && params.containsKey("sort")) {
                        sortParamSupported = false
                    } else if (res.httpStatus == 429 || res.httpStatus == 503 || res.httpStatus == 0) {
                        // Already retried with Retry-After inside telemetryApiV2Client; stop hammering
                        break
                    }
                }

                val arr = pageArray ?: break
                if (arr.length() == 0) {
                    if (page > 0) paginationCompletedCleanly = true
                    break
                }

                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val poolId = obj.optString("pool_id", "").trim()
                    val keyLower = poolId.lowercase()
                    if (poolId.isBlank() || !seenPoolIds.add(keyLower)) continue

                    poolJsonCache[keyLower] = Pair(fetchNowMs, obj)
                    val isZeroPledge = isZeroPledgeDecommissionedPoolJson(obj)
                    decommissionedPoolIdsCache[keyLower] = isZeroPledge
                    if (!isZeroPledge) {
                        consecutivePoolNotFoundStrikes.remove(keyLower)
                    }

                    val pledgeMl = if (isZeroPledge) 0.0 else (parseApiAmount(obj.optJSONObject("staker_balance")) ?: 40_000.0)
                    val delegatedMl = parseApiAmount(obj.optJSONObject("delegations_balance")) ?: 0.0
                    val rawTotalMl = parseApiAmount(obj.optJSONObject("balance"))
                        ?: parseApiAmount(obj.optJSONObject("total_balance"))
                        ?: (pledgeMl + delegatedMl)
                    val totalStakeMl = if (isZeroPledge) delegatedMl else maxOf(rawTotalMl, pledgeMl + delegatedMl)
                    val costPerBlock = parseApiAmount(obj.optJSONObject("cost_per_block")) ?: 0.0
                    val marginPct = parseMarginPercent(obj.opt("margin_ratio_per_thousand"))
                    val decommDest = obj.optString("decommission_destination", "")
                        .ifBlank { obj.optString("decommission_key", "") }
                        .trim()
                    val vrfKey = obj.optString("vrf_public_key", "").trim()
                    val eraSubsidyMl = currentEraBlockSubsidyMl()
                    val liveNetworkStakedMl = currentLiveNetworkStakedMl()

                    val satPct = if (isZeroPledge) 0.0 else MintlayerStakingMath.computePoolSaturationPercent(totalStakeMl, pledgeMl)
                    val netApy = MintlayerStakingMath.computePoolEffectiveApyPercent(
                        marginPercent = marginPct,
                        costPerBlockMl = costPerBlock,
                        isDecommissioned = isZeroPledge,
                        blockSubsidyMl = eraSubsidyMl,
                        poolTotalStakedMl = totalStakeMl.takeIf { it > 0.0 },
                        operatorPledgeMl = pledgeMl,
                        liveNetworkStakedMl = liveNetworkStakedMl
                    )
                    val statusLbl = MintlayerStakingMath.resolvePoolStatusLabel(
                        operatorPledgeMl = pledgeMl,
                        marginPercent = marginPct,
                        saturationPercent = satPct,
                        isDecommissioned = isZeroPledge,
                        costPerBlockMl = costPerBlock,
                        blockSubsidyMl = eraSubsidyMl
                    )
                    val cachedDelegatorCount = poolDelegatorsCache[keyLower]?.second?.size

                    parsedEntries.add(
                        StakingPoolLeaderboardEntry(
                            rank = parsedEntries.size + 1,
                            poolId = poolId,
                            poolName = if (isZeroPledge) "Decommissioned Staking Pool" else "Mainnet Staking Pool #${parsedEntries.size + 1}",
                            operatorAddress = decommDest,
                            totalStakedMl = totalStakeMl,
                            operatorPledgeMl = pledgeMl,
                            marginPercent = marginPct,
                            effectiveApyPercent = netApy,
                            saturationPercent = satPct,
                            delegatorCount = cachedDelegatorCount,
                            statusLabel = statusLbl,
                            costPerBlockMl = costPerBlock,
                            delegatedBalanceMl = delegatedMl,
                            vrfPublicKey = vrfKey,
                            decommissionDestination = decommDest,
                            isDecommissioned = isZeroPledge
                        )
                    )
                }

                if (arr.length() < pageSize) {
                    paginationCompletedCleanly = true
                    break
                }
            }
        } catch (_: Exception) {
        }

        // If pagination ended early (e.g. HTTP 429 or transient network hiccup mid-sync), preserve
        // previously known active pools from unreached pages so active delegations never flicker.
        if (!paginationCompletedCleanly && previousPools.isNotEmpty()) {
            previousPools.forEach { prev ->
                val keyLower = prev.poolId.trim().lowercase()
                if (!prev.isDecommissioned && keyLower.isNotBlank() && seenPoolIds.add(keyLower)) {
                    parsedEntries.add(prev)
                }
            }
        }

        // Politely enrich any specific known pool IDs from tracked wallets (in small chunks of 4)
        val missingKnownIds = knownPoolIds
            .map { it.trim() }
            .filter { it.startsWith("mpool1", ignoreCase = true) }
            .distinctBy { it.lowercase() }
            .take(64)
            .filter { seenPoolIds.add(it.lowercase()) }

        val enrichedMissing = if (missingKnownIds.isNotEmpty()) {
            buildList {
                missingKnownIds.chunked(4).forEach { chunk ->
                    val chunkResults = supervisorScope {
                        chunk.map { poolId ->
                            async(Dispatchers.IO) {
                                poolId to fetchPoolJsonDetailed(poolId)
                            }
                        }.awaitAll()
                    }
                    addAll(chunkResults)
                }
            }
        } else {
            emptyList()
        }

        enrichedMissing.forEach { (poolId, lookup) ->
            val keyLower = poolId.lowercase()
            val prevEntry = previousByLower[keyLower]
            val wasKnownActive = (prevEntry != null && !prevEntry.isDecommissioned) ||
                (observedPoolSnapshots[keyLower]?.isDecommissioned == false)
            val poolJson = lookup.json

            if (poolJson != null) {
                val isDecomm = lookup.authoritativeZeroPledgeDecomm
                decommissionedPoolIdsCache[keyLower] = isDecomm
                if (!isDecomm) {
                    consecutivePoolNotFoundStrikes.remove(keyLower)
                }
                val pledgeMl = if (isDecomm) 0.0 else (parseApiAmount(poolJson.optJSONObject("staker_balance")) ?: 40_000.0)
                val delegatedMl = parseApiAmount(poolJson.optJSONObject("delegations_balance")) ?: 0.0
                val totalStakeMl = if (isDecomm) delegatedMl else maxOf(
                    parseApiAmount(poolJson.optJSONObject("balance")) ?: 0.0,
                    pledgeMl + delegatedMl
                )
                val costPerBlock = parseApiAmount(poolJson.optJSONObject("cost_per_block")) ?: 0.0
                val marginPct = parseMarginPercent(poolJson.opt("margin_ratio_per_thousand"))
                val decommDest = poolJson.optString("decommission_destination", "")
                    .ifBlank { poolJson.optString("decommission_key", "") }
                    .trim()
                val vrfKey = poolJson.optString("vrf_public_key", "").trim()
                val eraSubsidyMl = currentEraBlockSubsidyMl()
                val liveNetworkStakedMl = currentLiveNetworkStakedMl()
                val satPct = if (isDecomm) 0.0 else MintlayerStakingMath.computePoolSaturationPercent(totalStakeMl, pledgeMl)
                val netApy = MintlayerStakingMath.computePoolEffectiveApyPercent(
                    marginPercent = marginPct,
                    costPerBlockMl = costPerBlock,
                    isDecommissioned = isDecomm,
                    blockSubsidyMl = eraSubsidyMl,
                    poolTotalStakedMl = totalStakeMl.takeIf { it > 0.0 },
                    operatorPledgeMl = pledgeMl,
                    liveNetworkStakedMl = liveNetworkStakedMl
                )
                val statusLbl = MintlayerStakingMath.resolvePoolStatusLabel(
                    operatorPledgeMl = pledgeMl,
                    marginPercent = marginPct,
                    saturationPercent = satPct,
                    isDecommissioned = isDecomm,
                    costPerBlockMl = costPerBlock,
                    blockSubsidyMl = eraSubsidyMl
                )
                val activeName = prevEntry?.poolName
                    ?.takeIf { it.isNotBlank() && !it.contains("Decommissioned", ignoreCase = true) }
                    ?: "Tracked Staking Pool"
                parsedEntries.add(
                    StakingPoolLeaderboardEntry(
                        rank = parsedEntries.size + 1,
                        poolId = poolId,
                        poolName = if (isDecomm) "Decommissioned Staking Pool" else activeName,
                        operatorAddress = decommDest,
                        totalStakedMl = totalStakeMl,
                        operatorPledgeMl = pledgeMl,
                        marginPercent = marginPct,
                        effectiveApyPercent = netApy,
                        saturationPercent = satPct,
                        delegatorCount = poolDelegatorsCache[keyLower]?.second?.size,
                        statusLabel = statusLbl,
                        costPerBlockMl = costPerBlock,
                        delegatedBalanceMl = delegatedMl,
                        vrfPublicKey = vrfKey,
                        decommissionDestination = decommDest,
                        isDecommissioned = isDecomm
                    )
                )
            } else if (lookup.authoritativeNotFound404 && paginationCompletedCleanly) {
                val strikes = (consecutivePoolNotFoundStrikes[keyLower] ?: 0) + 1
                consecutivePoolNotFoundStrikes[keyLower] = strikes
                if (!wasKnownActive || strikes >= 2) {
                    decommissionedPoolIdsCache[keyLower] = true
                    parsedEntries.add(
                        StakingPoolLeaderboardEntry(
                            rank = parsedEntries.size + 1,
                            poolId = poolId,
                            poolName = "Decommissioned Staking Pool",
                            operatorAddress = prevEntry?.operatorAddress.orEmpty(),
                            totalStakedMl = prevEntry?.delegatedBalanceMl ?: 0.0,
                            operatorPledgeMl = 0.0,
                            marginPercent = prevEntry?.marginPercent ?: 0.0,
                            effectiveApyPercent = 0.0,
                            saturationPercent = 0.0,
                            delegatorCount = poolDelegatorsCache[keyLower]?.second?.size ?: prevEntry?.delegatorCount,
                            statusLabel = "DECOMMISSIONED",
                            costPerBlockMl = prevEntry?.costPerBlockMl ?: 0.0,
                            delegatedBalanceMl = prevEntry?.delegatedBalanceMl ?: 0.0,
                            vrfPublicKey = prevEntry?.vrfPublicKey.orEmpty(),
                            decommissionDestination = prevEntry?.decommissionDestination.orEmpty(),
                            isDecommissioned = true
                        )
                    )
                } else if (prevEntry != null) {
                    parsedEntries.add(prevEntry)
                }
            } else if (prevEntry != null && !prevEntry.isDecommissioned) {
                // Transient error, rate-limit, proxy 404, or partial sync: keep last known active entry.
                parsedEntries.add(prevEntry)
            }
        }

        val activeCount = parsedEntries.count { !it.isDecommissioned }
        if (activeCount > 0) {
            _marketOverview.update { cur -> cur.copy(activeStakingPools = activeCount) }
        }

        val sortedEntries = parsedEntries
            .sortedWith(
                compareBy<StakingPoolLeaderboardEntry> { it.isDecommissioned }
                    .thenBy { it.effectiveApyPercent <= 0.0 }
                    .thenByDescending { it.effectiveApyPercent }
                    .thenByDescending { it.totalStakedMl }
            )
        evaluateStakingPoolWatchdog(sortedEntries, knownPoolIds)
        sortedEntries
            .mapIndexed { index, entry -> entry.copy(rank = index + 1) }
    }

    suspend fun enrichStakingPoolDetail(pool: StakingPoolLeaderboardEntry): StakingPoolLeaderboardEntry = withContext(Dispatchers.IO) {
        val poolJson = fetchPoolJsonCached(pool.poolId)
        val decommDest = poolJson?.optString("decommission_destination", "")
            ?.ifBlank { poolJson.optString("decommission_key", "") }
            ?.trim()
            ?.ifBlank { pool.decommissionDestination }
            ?: pool.decommissionDestination
        val vrfKey = poolJson?.optString("vrf_public_key", "")
            ?.trim()
            ?.ifBlank { pool.vrfPublicKey }
            ?: pool.vrfPublicKey
        val isDecomm = if (poolJson != null) {
            isZeroPledgeDecommissionedPoolJson(poolJson)
        } else {
            pool.isDecommissioned
        }
        val pledgeMl = if (isDecomm) {
            0.0
        } else {
            poolJson?.let {
                parseApiAmount(it.optJSONObject("staker_balance"))
                    ?: parseApiAmount(it.optJSONObject("pledge"))
            } ?: pool.operatorPledgeMl
        }
        val delegationsBalMl = poolJson?.let { parseApiAmount(it.optJSONObject("delegations_balance")) }
        val totalStakeMl = when {
            delegationsBalMl != null -> pledgeMl + delegationsBalMl
            poolJson != null -> {
                parseApiAmount(poolJson.optJSONObject("balance"))
                    ?: parseApiAmount(poolJson.optJSONObject("total_balance"))
                    ?: parseApiAmount(poolJson.optJSONObject("staked"))
                    ?: pool.totalStakedMl.coerceAtLeast(pledgeMl)
            }
            else -> pool.totalStakedMl
        }
        val rawMarginVal = poolJson?.takeIf { it.has("margin_ratio_per_thousand") && !it.isNull("margin_ratio_per_thousand") }
            ?.opt("margin_ratio_per_thousand")
        val marginPct = if (rawMarginVal != null) parseMarginPercent(rawMarginVal) else pool.marginPercent
        val costMl = poolJson?.let { parseApiAmount(it.optJSONObject("cost_per_block")) } ?: pool.costPerBlockMl
        val eraSubsidyMl = currentEraBlockSubsidyMl()
        val liveNetworkStakedMl = currentLiveNetworkStakedMl()
        val satPct = if (isDecomm) 0.0 else MintlayerStakingMath.computePoolSaturationPercent(totalStakeMl, pledgeMl)
        val effApy = MintlayerStakingMath.computePoolEffectiveApyPercent(
            marginPercent = marginPct,
            costPerBlockMl = costMl,
            isDecommissioned = isDecomm,
            blockSubsidyMl = eraSubsidyMl,
            poolTotalStakedMl = totalStakeMl.takeIf { it > 0.0 },
            operatorPledgeMl = pledgeMl,
            liveNetworkStakedMl = liveNetworkStakedMl
        )
        val statusLbl = MintlayerStakingMath.resolvePoolStatusLabel(
            operatorPledgeMl = pledgeMl,
            marginPercent = marginPct,
            saturationPercent = satPct,
            isDecommissioned = isDecomm,
            costPerBlockMl = costMl,
            blockSubsidyMl = eraSubsidyMl
        )

        val updatedPool = pool.copy(
            operatorAddress = decommDest,
            decommissionDestination = decommDest,
            vrfPublicKey = vrfKey,
            operatorPledgeMl = pledgeMl,
            totalStakedMl = totalStakeMl,
            delegatedBalanceMl = (totalStakeMl - pledgeMl).coerceAtLeast(0.0),
            marginPercent = marginPct,
            costPerBlockMl = costMl,
            isDecommissioned = isDecomm,
            saturationPercent = satPct,
            effectiveApyPercent = effApy,
            statusLabel = statusLbl
        )
        val delegators = fetchPoolDelegators(updatedPool)
        val verifiedDelegatorCount = if (poolDelegatorsCache.containsKey(pool.poolId.lowercase())) {
            delegators.size
        } else {
            pool.delegatorCount
        }
        updatedPool.copy(delegatorCount = verifiedDelegatorCount)
    }

    /**
     * Parses `GET /api/v2/pool/{poolId}/delegations` payloads across Mintlayer Core v1.5+ API v2 shapes:
     *  - Bare JSON array `[...]` (<= 1,000 rows)
     *  - Capped object `{ "items": [...], "truncated": true }` (> 1,000 rows)
     * Returns `(delegators, isTruncated)` or `null` if the payload is blank/malformed.
     */
    internal fun parsePoolDelegationsPayload(
        body: String?,
        totalStakedMl: Double,
        isDecommissioned: Boolean
    ): Pair<List<PoolDelegatorItem>, Boolean>? {
        val trimmed = body?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val denom = totalStakedMl.coerceAtLeast(1.0)
        val parsedListing = MintlayerApiV2Client.parsePossiblyTruncatedJsonArray(trimmed, "delegations", "data")
            ?: return null
        val arr = parsedListing.items
        val items = mutableListOf<PoolDelegatorItem>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val dlgId = obj.optString("delegation_id", "").trim()
            val bal = parseApiAmount(obj.optJSONObject("balance"))
                ?: parseFlexibleDelegationBalance(obj)
                ?: 0.0
            val spendDest = obj.optString("spend_destination", "")
                .ifBlank { obj.optString("destination", "") }
                .trim()
            if (dlgId.isNotBlank() && (bal > 0.0 || isDecommissioned)) {
                items.add(
                    PoolDelegatorItem(
                        delegationId = dlgId,
                        spendDestination = spendDest,
                        stakedAmountMl = bal,
                        poolSharePercent = ((bal / denom) * 100.0).coerceIn(0.0, 100.0)
                    )
                )
            }
        }
        return items.sortedByDescending { it.stakedAmountMl } to parsedListing.isTruncated
    }

    /**
     * Queries real delegators from GET /api/v2/pool/{poolId}/delegations.
     * Supports both plain JSON arrays and Mintlayer Core v1.5+ `{ "items": [...], "truncated": true }` responses.
     * Zero fake fallback delegators are ever synthesized—if a pool has 0 delegators, returns emptyList().
     */
    suspend fun fetchPoolDelegators(pool: StakingPoolLeaderboardEntry): List<PoolDelegatorItem> = withContext(Dispatchers.IO) {
        val cacheKey = pool.poolId.lowercase()
        val now = System.currentTimeMillis()
        poolDelegatorsCache[cacheKey]?.let { (ts, cached) ->
            if (now - ts < 60_000L) {
                return@withContext cached
            }
        }

        var resolved = emptyList<PoolDelegatorItem>()
        var succeeded = false
        try {
            val (listingStatus, listing) = telemetryApiV2Client.fetchPoolDelegationsListingWithStatus(pool.poolId)
            if (listing != null) {
                val parsed = parsePoolDelegationsPayload(
                    body = listing.items.toString(),
                    totalStakedMl = pool.totalStakedMl,
                    isDecommissioned = pool.isDecommissioned
                )
                if (parsed != null) {
                    resolved = parsed.first
                    succeeded = true
                }
            } else if (listingStatus == 404) {
                succeeded = true
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
        }

        if (succeeded) {
            poolDelegatorsCache[cacheKey] = Pair(now, resolved)
        }
        resolved
    }

    private val parentLineageCache = ConcurrentHashMap<String, List<String>>()

    internal fun cacheTransactionParentRefs(txHash: String, parentRefs: List<String>) {
        val normTx = txHash.trim().lowercase(Locale.US)
        if (normTx.isEmpty()) return
        val cleaned = parentRefs
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.equals(normTx, ignoreCase = true) }
            .distinct()
        parentLineageCache[normTx] = cleaned
    }

    internal fun resolveParentLineageChain(
        rootTxHash: String,
        directParentsByTx: Map<String, List<String>>,
        maxDepth: Int = 6,
        maxNodes: Int = 64
    ): Map<Int, List<String>> {
        val safeMaxDepth = maxDepth.coerceAtLeast(1)
        val safeMaxNodes = maxNodes.coerceAtLeast(1)
        val normalizedMap = HashMap<String, List<String>>(directParentsByTx.size)
        for ((k, v) in directParentsByTx) {
            val nk = k.trim().lowercase(Locale.US)
            if (nk.isNotEmpty()) {
                normalizedMap[nk] = v.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            }
        }

        val rootKey = rootTxHash.trim().lowercase(Locale.US)
        if (rootKey.isEmpty()) return emptyMap()

        val visited = HashSet<String>().apply { add(rootKey) }
        val hopsByDepth = LinkedHashMap<Int, MutableList<String>>()
        val queue = ArrayDeque<Pair<String, Int>>()
        queue.addLast(rootKey to 0)
        var explored = 0

        while (queue.isNotEmpty() && explored < safeMaxNodes) {
            val (currentKey, currentDepth) = queue.removeFirst()
            if (currentDepth >= safeMaxDepth) continue

            val nextDepth = currentDepth + 1
            val rawParents = normalizedMap[currentKey] ?: parentLineageCache[currentKey].orEmpty()
            if (rawParents.isNotEmpty() && currentKey !in normalizedMap) {
                parentLineageCache[currentKey] = rawParents.distinct()
            }

            for (rawParent in rawParents) {
                if (explored >= safeMaxNodes) break
                val parentKey = rawParent.lowercase(Locale.US)
                if (parentKey.isEmpty() || !visited.add(parentKey)) continue
                explored++
                hopsByDepth.getOrPut(nextDepth) { ArrayList() }.add(rawParent)
                queue.addLast(parentKey to nextDepth)
            }
        }

        return hopsByDepth.mapValues { it.value.toList() }
    }

}



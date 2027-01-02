package com.example.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.data.local.AppDatabase
import com.example.data.local.OnChainAlertCategory
import com.example.data.local.OnChainAlertRuleStore
import com.example.data.remote.MintlayerApiV2Client
import com.example.data.remote.MintlayerApiV2Config
import com.example.poolops.PoolOpsCompanionClient
import com.example.poolops.PoolOpsCoreUpgradeReadiness
import com.example.poolops.PoolOpsHealthSnapshot
import com.example.poolops.PoolOpsNodeStatus
import com.example.poolops.PoolOpsVaultStore
import com.example.ui.notifications.MintlayerNotificationHelper
import com.example.util.AppUpdateChecker
import com.example.util.SharedNetworkPool
import com.example.util.optCleanString
import com.example.util.readBoundedUtf8
import com.example.wallet.ApiV2WalletHdIndexerPort
import com.example.wallet.NativeMintlayerCryptoEngine
import com.example.wallet.NonCustodialSnapshotCacheStore
import com.example.wallet.WalletHdSyncEngine
import com.example.wallet.WalletVaultManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Battery-friendly WorkManager worker that evaluates saved [OnChainAlertRuleStore] rules
 * against live Mintlayer Indexer v2 and Bitcoin Mempool REST APIs even when the app is closed.
 */
class OnChainBackgroundAlertWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    private val httpClient: OkHttpClient = SharedNetworkPool.baseHttpClient.newBuilder()
        .connectionSpecs(SharedNetworkPool.tlsOnlyConnectionSpecs)
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(7, TimeUnit.SECONDS)
        .callTimeout(10, TimeUnit.SECONDS)
        .build()

    private val apiV2Client: MintlayerApiV2Client = MintlayerApiV2Client(
        config = MintlayerApiV2Config(maxRetries = 2, baseRetryDelayMs = 600L),
        httpClient = httpClient
    )

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        // P2-17: Serialize periodic & immediate worker executions so checkpoints cannot race or clobber.
        checkpointExecutionMutex.withLock {
            doWorkSerialized()
        }
    }

    private suspend fun doWorkSerialized(): Result {
        val context = applicationContext
        val config = OnChainAlertRuleStore.loadBackgroundConfig(context)
        if (!config.backgroundSyncEnabled) {
            OnChainAlertRuleStore.recordBackgroundRunResult(
                context = context,
                status = "Background checks paused",
                triggeredCount = 0
            )
            return Result.success()
        }

        val rules = OnChainAlertRuleStore.loadRules(context)
        val enabledRules = rules.filter { it.enabled }
        val notifPrefs = MintlayerNotificationHelper.loadPreferences(context)
        val inQuietHours = MintlayerNotificationHelper.isInQuietHours(context)
        val allowPushNow = notifPrefs.phoneNotificationsEnabled && !inQuietHours

        val walletWarmNote = try {
            warmNonCustodialWalletCacheFast(context)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            ""
        }
        if (enabledRules.isEmpty()) {
            val poolOpsOnlyNote = try {
                runPoolOpsBackgroundCheck(context, config, allowPushNow)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                ""
            }
            val updateNote = try {
                runAppUpdateBackgroundCheck(context, allowPushNow)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                ""
            }
            val combinedStatus = listOf(walletWarmNote, poolOpsOnlyNote, updateNote)
                .filter { it.isNotBlank() }
                .joinToString(" • ")
                .ifBlank { "No active alert rules enabled" }
            OnChainAlertRuleStore.recordBackgroundRunResult(
                context = context,
                status = combinedStatus,
                triggeredCount = 0
            )
            return Result.success()
        }

        return try {
            val previousCheckpoints = OnChainAlertRuleStore.loadCheckpoints(context)
            val collection = collectLiveSnapshot(context, enabledRules, previousCheckpoints)
            val snapshot = collection.snapshot

            // P2-7: Run paired local LAN / Tailscale ML-PoolOps health check independently of public
            // Mintlayer / Mempool.space explorer availability so a public API outage never aborts
            // critical local node / pool-health notifications.
            val poolOpsNote = runPoolOpsBackgroundCheck(context, config, allowPushNow)
            val updateNote = runAppUpdateBackgroundCheck(context, allowPushNow)

            // P2-17: Never swallow transient network outages as Result.success() or advance empty checkpoints.
            val totalNetworkOutage = collection.transientFailureCount > 0 && collection.successfulCallCount == 0
            val tipUnavailableWithFailure = snapshot.currentTipHeight <= 0L &&
                collection.transientFailureCount > 0 &&
                snapshot.bitcoinTxs.isEmpty() &&
                snapshot.mintlayerTxs.isEmpty()
            if (totalNetworkOutage || tipUnavailableWithFailure) {
                val suffix = if (poolOpsNote.isNotBlank()) " • $poolOpsNote" else ""
                OnChainAlertRuleStore.recordBackgroundRunResult(
                    context = context,
                    status = "Network unreachable (${collection.transientFailureCount} transient error(s)) — retry scheduled$suffix",
                    triggeredCount = 0
                )
                return if (runAttemptCount < MAX_RETRY_ATTEMPTS) Result.retry() else Result.failure()
            }

            if (!previousCheckpoints.initializedBaseline &&
                snapshot.currentTipHeight <= 0L &&
                snapshot.bitcoinTxs.isEmpty()
            ) {
                val suffix = if (poolOpsNote.isNotBlank()) " • $poolOpsNote" else ""
                OnChainAlertRuleStore.recordBackgroundRunResult(
                    context = context,
                    status = "Waiting for network to establish baseline$suffix",
                    triggeredCount = 0
                )
                return if (runAttemptCount < MAX_RETRY_ATTEMPTS) Result.retry() else Result.failure()
            }

            val evaluation = OnChainAlertEvaluator.evaluate(
                rules = enabledRules,
                previous = previousCheckpoints,
                snapshot = snapshot
            )

            OnChainAlertRuleStore.saveCheckpoints(context, evaluation.updatedCheckpoints)

            var postedCount = 0
            if (evaluation.triggeredAlerts.isNotEmpty()) {
                OnChainAlertRuleStore.appendTriggeredHistory(context, evaluation.triggeredAlerts)
                if (allowPushNow) {
                    evaluation.triggeredAlerts.forEach { record ->
                        val soundOn = config.isSoundEnabled(record.category)
                        val vibrateOn = config.isVibrateEnabled(record.category)
                        val posted = MintlayerNotificationHelper.postBackgroundOnChainAlert(
                            context = context,
                            categoryShortBadge = record.category.shortBadge,
                            title = record.title,
                            summary = record.summary,
                            targetIdentifier = record.targetIdentifier,
                            soundEnabled = soundOn,
                            vibrateEnabled = vibrateOn
                        )
                        if (posted) postedCount++
                    }
                }
            }

            val tipText = if (snapshot.currentTipHeight > 0L) "tip #${snapshot.currentTipHeight}" else "live check"
            val quietNote = if (inQuietHours && evaluation.triggeredAlerts.isNotEmpty()) " • quiet hours (saved to history)" else ""
            val statusSummary = buildString {
                append(
                    when {
                        evaluation.baselineEstablished -> "Baseline synced ($tipText • ready for new alerts)"
                        evaluation.triggeredAlerts.isNotEmpty() -> "Triggered ${evaluation.triggeredAlerts.size} alert(s) ($postedCount notified$quietNote • $tipText)"
                        else -> "Up to date ($tipText • 0 new alerts)"
                    }
                )
                if (walletWarmNote.isNotBlank()) {
                    append(" • ")
                    append(walletWarmNote)
                }
                if (poolOpsNote.isNotBlank()) {
                    append(" • ")
                    append(poolOpsNote)
                }
                if (updateNote.isNotBlank()) {
                    append(" • ")
                    append(updateNote)
                }
            }
            OnChainAlertRuleStore.recordBackgroundRunResult(
                context = context,
                status = statusSummary,
                triggeredCount = evaluation.triggeredAlerts.size
            )
            Result.success()
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            OnChainAlertRuleStore.recordBackgroundRunResult(
                context = context,
                status = "Network retry scheduled (${e.javaClass.simpleName})",
                triggeredCount = 0
            )
            if (runAttemptCount < MAX_RETRY_ATTEMPTS) Result.retry() else Result.failure()
        }
    }

    /**
     * Lightweight OS-scheduled Stage 1 fast-path refresh (~8-14 HTTP calls, <1s, zero wake-lock):
     * refreshes cached delegation balances & funded/frontier wallet UTXOs while the app is closed so
     * fresh numbers render instantaneously at 0ms when the user next opens Mintlayer AIO.
     */
    private suspend fun warmNonCustodialWalletCacheFast(context: Context): String {
        val vault = WalletVaultManager(context)
        // Load active account profile atomically so accountId and xpubBytes are guaranteed
        // to come from the same vault account even if the user switches accounts concurrently.
        val profile = vault.loadProfile() ?: return ""
        val accountId = profile.accountId.trim().ifBlank { return "" }
        val accountPubHex = profile.accountPubKeyHex.trim().ifBlank { return "" }
        val xpubBytes = runCatching {
            NativeMintlayerCryptoEngine.hexToBytes(accountPubHex)
        }.getOrNull()?.takeIf { it.isNotEmpty() } ?: return ""
        val cachedSnap = NonCustodialSnapshotCacheStore.loadMlSnapshot(context, accountId) ?: return ""
        if (System.currentTimeMillis() - cachedSnap.syncedAtMs < 4 * 60_000L) {
            return ""
        }
        val fastClient = httpClient.newBuilder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .callTimeout(18, TimeUnit.SECONDS)
            .build()
        val apiClient = MintlayerApiV2Client(httpClient = fastClient)
        val engine = WalletHdSyncEngine(indexer = ApiV2WalletHdIndexerPort(apiClient))
        val updated = engine.refreshFastPath(xpubBytes, cachedSnap) ?: return ""
        NonCustodialSnapshotCacheStore.saveMlSnapshot(context, accountId, updated)
        return if (updated.chainTipHeight > 0L) {
            "Wallet & staking cache updated (tip #${updated.chainTipHeight})"
        } else {
            "Wallet & staking cache updated"
        }
    }

    private data class SnapshotCollectionOutcome(
        val snapshot: BgChainSnapshot,
        val successfulCallCount: Int,
        val transientFailureCount: Int
    )

    private class NetworkCallStats {
        val successes = AtomicInteger(0)
        val transientFailures = AtomicInteger(0)
    }

    private suspend fun collectLiveSnapshot(
        context: Context,
        enabledRules: List<com.example.data.local.OnChainAlertRule>,
        previousCheckpoints: com.example.data.local.BackgroundAlertCheckpoints
    ): SnapshotCollectionOutcome {
        val stats = NetworkCallStats()
        val tipHeight = fetchMintlayerTipHeight(stats)
        val mempoolCount = if (enabledRules.any { it.category == OnChainAlertCategory.NETWORK_EXPLORER }) {
            fetchMintlayerMempoolCount(stats)
        } else 0

        val customRuleMlAddresses = LinkedHashSet<String>()
        val primaryMlAddresses = LinkedHashSet<String>()
        val savedRoomMlAddresses = LinkedHashSet<String>()

        val customRuleBtcAddresses = LinkedHashSet<String>()
        val primaryBtcAddresses = LinkedHashSet<String>()

        val customRuleDelegationIds = LinkedHashSet<String>()
        val primaryDelegationIds = LinkedHashSet<String>()
        val savedRoomDelegationIds = LinkedHashSet<String>()

        fun isMlWalletAddress(addr: String): Boolean {
            val l = addr.lowercase(java.util.Locale.US)
            return l.startsWith("mtc1") ||
                l.startsWith("mptc1") ||
                l.startsWith("mmtc1") ||
                l.startsWith("mstc1") ||
                l.startsWith("mpkc1") ||
                l.startsWith("mshc1")
        }

        // 1. Explicit targets from enabled custom rules FIRST so saved wallets never starve custom rules!
        enabledRules.forEach { rule ->
            val target = rule.targetIdentifier.trim()
            when {
                isMlWalletAddress(target) -> customRuleMlAddresses.add(target)
                target.startsWith("mdelg1", ignoreCase = true) -> customRuleDelegationIds.add(target)
                target.startsWith("bc1", ignoreCase = true) || target.startsWith("3") || target.startsWith("1") ->
                    customRuleBtcAddresses.add(target)
            }
        }

        // 2. Watch-only addresses from local non-custodial vault & cached HD frontier (never decrypts keystore)
        runCatching {
            val profile = WalletVaultManager(context).loadProfile()
            if (profile != null) {
                if (isMlWalletAddress(profile.primaryReceiveAddress)) {
                    primaryMlAddresses.add(profile.primaryReceiveAddress.trim())
                }
                if (profile.primaryBtcSegwitAddress.isNotBlank()) {
                    primaryBtcAddresses.add(profile.primaryBtcSegwitAddress.trim())
                }
                if (profile.primaryBtcNestedSegwitAddress.isNotBlank()) {
                    primaryBtcAddresses.add(profile.primaryBtcNestedSegwitAddress.trim())
                }
                // P1-14: Include active + frontier rotated HD receive/change addresses and delegations
                // from the watch-only snapshot cache so deposits past HD index 0/0 are monitored.
                val cachedMl = NonCustodialSnapshotCacheStore.loadMlSnapshot(context, profile.accountId)
                if (cachedMl != null) {
                    if (isMlWalletAddress(cachedMl.nextUnusedReceiveAddress)) {
                        primaryMlAddresses.add(cachedMl.nextUnusedReceiveAddress.trim())
                    }
                    if (isMlWalletAddress(cachedMl.nextUnusedChangeAddress)) {
                        primaryMlAddresses.add(cachedMl.nextUnusedChangeAddress.trim())
                    }
                    cachedMl.derivedAddresses
                        .filter { it.isUsed }
                        .sortedByDescending { it.index }
                        .take(10)
                        .forEach { d ->
                            if (isMlWalletAddress(d.address)) primaryMlAddresses.add(d.address.trim())
                        }
                    cachedMl.delegations.forEach { del ->
                        if (del.delegationId.startsWith("mdelg1", ignoreCase = true)) {
                            primaryDelegationIds.add(del.delegationId.trim())
                        }
                    }
                }
                val cachedBtc = NonCustodialSnapshotCacheStore.loadBtcSnapshot(context, profile.accountId)
                if (cachedBtc != null) {
                    if (cachedBtc.nextUnusedSegwitReceiveAddress.isNotBlank()) {
                        primaryBtcAddresses.add(cachedBtc.nextUnusedSegwitReceiveAddress.trim())
                    }
                    if (cachedBtc.nextUnusedNestedSegwitReceiveAddress.isNotBlank()) {
                        primaryBtcAddresses.add(cachedBtc.nextUnusedNestedSegwitReceiveAddress.trim())
                    }
                    if (cachedBtc.nextUnusedSegwitChangeAddress.isNotBlank()) {
                        primaryBtcAddresses.add(cachedBtc.nextUnusedSegwitChangeAddress.trim())
                    }
                    cachedBtc.derivedAddresses
                        .filter { it.txCount > 0 || it.confirmedSats > 0L || it.unconfirmedDeltaSats != 0L }
                        .sortedByDescending { it.index }
                        .take(8)
                        .forEach { d ->
                            if (d.address.isNotBlank()) primaryBtcAddresses.add(d.address.trim())
                        }
                }
            }
        }

        // 3. Primary configured address from notification preferences
        val prefsPrimary = MintlayerNotificationHelper.loadPreferences(context).primaryWalletAddress.trim()
        if (isMlWalletAddress(prefsPrimary)) {
            primaryMlAddresses.add(prefsPrimary)
        } else if (prefsPrimary.startsWith("mdelg1", ignoreCase = true)) {
            primaryDelegationIds.add(prefsPrimary)
        }

        // 4. Saved watched addresses from Room database
        runCatching {
            val saved = AppDatabase.getDatabase(context).trackedWalletDao().getAllTrackedWallets().firstOrNull().orEmpty()
            saved.filter { it.alertOnWithdrawal || it.alertOnTrade }.forEach { entity ->
                val addr = entity.address.trim()
                if (isMlWalletAddress(addr)) {
                    savedRoomMlAddresses.add(addr)
                } else if (addr.startsWith("mdelg1", ignoreCase = true)) {
                    savedRoomDelegationIds.add(addr)
                }
            }
        }

        // Fair quota merge: reserve priority slots for explicit custom alert targets first, then
        // primary vault addresses, then saved Room watchlist addresses.
        val prioritizedMlAddresses = selectPrioritizedTargets(
            customRuleTargets = customRuleMlAddresses,
            primaryTargets = primaryMlAddresses,
            savedWalletTargets = savedRoomMlAddresses,
            maxTotal = MAX_POLL_ML_ADDRESSES,
            reservedCustomSlots = RESERVED_CUSTOM_ML_SLOTS
        )
        val prioritizedDelegationIds = selectPrioritizedTargets(
            customRuleTargets = customRuleDelegationIds,
            primaryTargets = primaryDelegationIds,
            savedWalletTargets = savedRoomDelegationIds,
            maxTotal = MAX_POLL_DELEGATIONS,
            reservedCustomSlots = RESERVED_CUSTOM_DELEGATION_SLOTS
        )
        val prioritizedBtcAddresses = selectPrioritizedTargets(
            customRuleTargets = customRuleBtcAddresses,
            primaryTargets = primaryBtcAddresses,
            savedWalletTargets = emptyList(),
            maxTotal = MAX_POLL_BTC_ADDRESSES,
            reservedCustomSlots = RESERVED_CUSTOM_BTC_SLOTS
        )

        val needsWalletOrNet = enabledRules.any {
            it.category == OnChainAlertCategory.WALLET_TX || it.category == OnChainAlertCategory.NETWORK_EXPLORER
        }
        val needsStaking = enabledRules.any { it.category == OnChainAlertCategory.STAKING_REWARDS }
        val needsOrders = enabledRules.any { it.category == OnChainAlertCategory.ORDER_SWAP_BRIDGE }

        val mlTxs = mutableListOf<BgMintlayerTxSample>()
        val delegations = mutableListOf<BgDelegationSnapshot>()
        val btcTxs = mutableListOf<BgBitcoinTxSample>()
        val poolDecommCache = HashMap<String, Boolean>()

        prioritizedMlAddresses.forEach { addr ->
            if (needsWalletOrNet) {
                mlTxs.addAll(
                    fetchMintlayerAddressTxs(
                        address = addr,
                        seenIds = previousCheckpoints.seenMintlayerTxIds,
                        resolveUnseenAmounts = previousCheckpoints.initializedBaseline,
                        stats = stats
                    )
                )
            }
            if (needsStaking) {
                delegations.addAll(fetchMintlayerAddressDelegations(addr, tipHeight, poolDecommCache, stats))
            }
        }
        if (needsStaking && prioritizedDelegationIds.isNotEmpty()) {
            val alreadyFetched = delegations.mapTo(HashSet()) { it.delegationId.lowercase(java.util.Locale.US) }
            prioritizedDelegationIds.forEach { delId ->
                if (delId.lowercase(java.util.Locale.US) !in alreadyFetched) {
                    fetchDirectDelegationSnapshot(delId, poolDecommCache, stats)?.let { delegations.add(it) }
                }
            }
        }

        if (needsWalletOrNet) {
            prioritizedBtcAddresses.forEach { btcAddr ->
                btcTxs.addAll(fetchBitcoinAddressTxs(btcAddr, stats))
            }
        }

        val dexOrders = if (needsOrders) fetchMintlayerDexOrders(stats) else emptyList()

        return SnapshotCollectionOutcome(
            snapshot = BgChainSnapshot(
                currentTipHeight = tipHeight,
                mempoolTxCount = mempoolCount,
                mintlayerTxs = mlTxs,
                bitcoinTxs = btcTxs,
                delegations = delegations,
                dexOrders = dexOrders
            ),
            successfulCallCount = stats.successes.get(),
            transientFailureCount = stats.transientFailures.get()
        )
    }

    private fun buildHttpsUrl(
        baseUrl: String,
        vararg pathSegments: String,
        queryParams: Map<String, String> = emptyMap()
    ): HttpUrl? {
        val base = baseUrl.trim().trimEnd('/').toHttpUrlOrNull() ?: return null
        if (!base.isHttps) return null
        val builder = base.newBuilder()
        for (rawSeg in pathSegments) {
            val seg = rawSeg.trim()
            if (seg.isEmpty() ||
                seg == "." ||
                seg == ".." ||
                seg.contains('/') ||
                seg.contains('\\') ||
                seg.contains('?') ||
                seg.contains('#')
            ) {
                return null
            }
            builder.addPathSegment(seg)
        }
        for ((k, v) in queryParams) {
            builder.addQueryParameter(k, v)
        }
        val built = builder.build()
        return if (built.isHttps) built else null
    }

    private fun getMintlayerApiV2Body(
        vararg pathSegments: String,
        queryParams: Map<String, String> = emptyMap(),
        stats: NetworkCallStats
    ): String? {
        return try {
            val res = apiV2Client.fetchRawEndpointBlocking(*pathSegments, queryParams = queryParams)
            when {
                res.isSuccess -> {
                    stats.successes.incrementAndGet()
                    res.body
                }
                res.httpStatus == 404 -> {
                    stats.successes.incrementAndGet()
                    null
                }
                else -> {
                    if (res.httpStatus == 0 || res.httpStatus == 408 || res.httpStatus == 429 || res.httpStatus in 500..599) {
                        stats.transientFailures.incrementAndGet()
                    }
                    null
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            stats.transientFailures.incrementAndGet()
            null
        }
    }

    private fun getStringBody(url: HttpUrl?, stats: NetworkCallStats): String? {
        if (url == null || !url.isHttps) return null
        val req = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("User-Agent", "MintlayerOnChainAlerts/2.0")
            .build()
        val maxAttempts = 3
        for (attempt in 0 until maxAttempts) {
            try {
                httpClient.newCall(req).execute().use { resp ->
                    when {
                        resp.isSuccessful -> {
                            stats.successes.incrementAndGet()
                            return resp.body.readBoundedUtf8(maxBytes = 2 * 1024 * 1024)
                        }
                        resp.code == 404 -> {
                            // Authoritative unindexed/empty entity on chain (not a network outage)
                            stats.successes.incrementAndGet()
                            return null
                        }
                        resp.code == 408 || resp.code == 429 || resp.code in 500..599 -> {
                            if (attempt < maxAttempts - 1) {
                                val delayMs = parseRetryAfterDelayMs(resp.header("Retry-After"), attempt)
                                try {
                                    Thread.sleep(delayMs)
                                } catch (_: InterruptedException) {
                                    Thread.currentThread().interrupt()
                                    stats.transientFailures.incrementAndGet()
                                    return null
                                }
                            } else {
                                stats.transientFailures.incrementAndGet()
                                return null
                            }
                        }
                        else -> return null
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                if (attempt < maxAttempts - 1) {
                    try {
                        Thread.sleep(parseRetryAfterDelayMs(null, attempt))
                    } catch (_: InterruptedException) {
                        Thread.currentThread().interrupt()
                        stats.transientFailures.incrementAndGet()
                        return null
                    }
                } else {
                    stats.transientFailures.incrementAndGet()
                    return null
                }
            }
        }
        return null
    }

    private fun fetchMintlayerTipHeight(stats: NetworkCallStats): Long {
        val body = getMintlayerApiV2Body("chain", "tip", stats = stats) ?: return 0L
        return runCatching {
            val obj = JSONObject(body)
            obj.optLong("block_height", 0L)
        }.getOrDefault(0L)
    }

    private fun fetchMintlayerMempoolCount(stats: NetworkCallStats): Int {
        val body = getMintlayerApiV2Body("mempool", "transactions", stats = stats) ?: return 0
        return MintlayerApiV2Client.parsePossiblyTruncatedJsonArray(body, "transactions", "data")
            ?.items?.length() ?: 0
    }

    private fun fetchMintlayerAddressTxs(
        address: String,
        seenIds: Set<String> = emptySet(),
        resolveUnseenAmounts: Boolean = false,
        stats: NetworkCallStats
    ): List<BgMintlayerTxSample> {
        val body = getMintlayerApiV2Body("address", address, stats = stats) ?: return emptyList()
        return runCatching {
            val obj = JSONObject(body)
            val txHistory = obj.optJSONArray("transaction_history") ?: return emptyList()
            val txIds = buildList {
                val max = minOf(txHistory.length(), 8)
                for (i in 0 until max) {
                    val txId = txHistory.optString(i).trim()
                    if (txId.isNotEmpty()) add(txId)
                }
            }
            resolveAddressTxSamples(
                address = address,
                txIds = txIds,
                seenIds = seenIds,
                resolveUnseenAmounts = resolveUnseenAmounts,
                maxDetailCalls = MAX_UNSEEN_TX_DETAIL_CALLS_PER_ADDRESS,
                fetchDetail = { txId, addr -> fetchMintlayerTxAmountForAddress(txId, addr, stats) }
            )
        }.getOrDefault(emptyList())
    }

    private fun fetchMintlayerTxAmountForAddress(
        txId: String,
        address: String,
        stats: NetworkCallStats
    ): Pair<Double, String>? {
        val body = getMintlayerApiV2Body("transaction", txId, stats = stats) ?: return null
        return runCatching {
            computeMintlayerTxAmountForAddress(JSONObject(body), address)
        }.getOrNull()
    }

    private fun parseCoinAmountBigDecimal(amtObj: JSONObject?): BigDecimal =
        parseCoinAmountBigDecimalStatic(amtObj)

    private fun parseCoinAmountObj(amtObj: JSONObject?): Double = parseCoinAmountBigDecimal(amtObj).toDouble()

    private fun fetchMintlayerAddressDelegations(
        address: String,
        tipHeight: Long,
        poolDecommCache: MutableMap<String, Boolean>,
        stats: NetworkCallStats
    ): List<BgDelegationSnapshot> {
        val body = getMintlayerApiV2Body("address", address, "delegations", stats = stats)
            ?: return emptyList()
        val unlockHeight = fetchAddressEarliestLockHeight(address, tipHeight, stats)
        return runCatching {
            val arr = MintlayerApiV2Client.parsePossiblyTruncatedJsonArray(body, "delegations", "data")?.items
                ?: return emptyList()
            buildList {
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val delId = item.optString("delegation_id").trim()
                    val poolId = item.optString("pool_id").trim()
                    if (delId.isEmpty()) continue
                    val balObj = item.optJSONObject("balance")
                    val decimalBal = parseCoinAmountObj(balObj)
                    val isDecomm = if (item.has("decommissioned")) {
                        item.optBoolean("decommissioned", false)
                    } else if (poolId.startsWith("mpool1", ignoreCase = true) && poolDecommCache.size < 6) {
                        poolDecommCache.getOrPut(poolId.lowercase(java.util.Locale.US)) {
                            fetchPoolDecommissioned(poolId, stats)
                        }
                    } else false
                    add(
                        BgDelegationSnapshot(
                            delegationId = delId,
                            poolId = poolId,
                            balanceMl = decimalBal,
                            isPoolDecommissioned = isDecomm,
                            unlockBlockHeight = unlockHeight
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun fetchDirectDelegationSnapshot(
        delegationId: String,
        poolDecommCache: MutableMap<String, Boolean>,
        stats: NetworkCallStats
    ): BgDelegationSnapshot? {
        val body = getMintlayerApiV2Body("delegation", delegationId, stats = stats) ?: return null
        return runCatching {
            val obj = JSONObject(body)
            val poolId = obj.optString("pool_id").trim()
            val bal = parseCoinAmountObj(obj.optJSONObject("balance"))
            val isDecomm = if (poolId.startsWith("mpool1", ignoreCase = true)) {
                poolDecommCache.getOrPut(poolId.lowercase(java.util.Locale.US)) { fetchPoolDecommissioned(poolId, stats) }
            } else false
            BgDelegationSnapshot(
                delegationId = delegationId,
                poolId = poolId,
                balanceMl = bal,
                isPoolDecommissioned = isDecomm,
                unlockBlockHeight = null
            )
        }.getOrNull()
    }

    private fun fetchPoolDecommissioned(poolId: String, stats: NetworkCallStats): Boolean {
        val body = getMintlayerApiV2Body("pool", poolId, stats = stats) ?: return false
        return runCatching {
            val obj = JSONObject(body)
            if (obj.optBoolean("decommissioned", false)) return@runCatching true
            val hasPoolId = obj.optString("pool_id", "").isNotBlank()
            val stakerAtoms = obj.optJSONObject("staker_balance")?.optString("atoms", "")?.trim()
            hasPoolId && stakerAtoms == "0"
        }.getOrDefault(false)
    }

    private fun fetchAddressEarliestLockHeight(address: String, tipHeight: Long, stats: NetworkCallStats): Long? {
        if (tipHeight <= 0L) return null
        val body = getMintlayerApiV2Body("address", address, "all-utxos", stats = stats) ?: return null
        val txHeightCache = HashMap<String, Long?>()
        var fundingLookups = 0
        return runCatching {
            val arr = MintlayerApiV2Client.parsePossiblyTruncatedJsonArray(body, "utxos", "data")?.items
                ?: return null
            var earliestHeight: Long? = null
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val u = item.optJSONObject("utxo") ?: item
                if (!u.optString("type").equals("LockThenTransfer", ignoreCase = true)) continue
                val lock = u.optJSONObject("lock") ?: continue
                val lType = lock.optCleanString("type")
                val contentObj = lock.optJSONObject("content")
                val content = contentObj?.optLong("height", -1L)?.takeIf { it > 0L }
                    ?: contentObj?.optLong("block_count", -1L)?.takeIf { it > 0L }
                    ?: contentObj?.optLong("count", -1L)?.takeIf { it > 0L }
                    ?: lock.optLong("content", -1L)
                val targetH = when {
                    lType.equals("UntilHeight", ignoreCase = true) && content > 0L -> content
                    // P1-13: Real Mintlayer 7,200-block unbonding outputs use ForBlockCount relative
                    // to the funding transaction's block height (fundingHeight + lockBlockCount).
                    lType.equals("ForBlockCount", ignoreCase = true) && content > 0L -> {
                        val outpoint = item.optJSONObject("outpoint")
                        val sourceObj = outpoint?.optJSONObject("source_id")
                        val srcContent = sourceObj?.optJSONObject("content")
                        val fundingTxId = srcContent?.optCleanString("tx_id")
                            ?.ifBlank { srcContent.optCleanString("id") }
                            ?: sourceObj?.optCleanString("tx_id")
                                ?.ifBlank { sourceObj.optCleanString("id") }
                            ?: outpoint?.optCleanString("tx_id")
                                ?.ifBlank { outpoint.optCleanString("source_id") }
                            ?: ""
                        val cleanTxId = fundingTxId.trim()
                        if (cleanTxId.isNotEmpty() && !cleanTxId.startsWith("{")) {
                            val fundingHeight = txHeightCache.getOrPut(cleanTxId.lowercase(java.util.Locale.US)) {
                                if (fundingLookups >= 64) {
                                    null
                                } else {
                                    fundingLookups++
                                    fetchTransactionBlockHeight(cleanTxId, stats)
                                }
                            }
                            if (fundingHeight != null && fundingHeight > 0L) fundingHeight + content else null
                        } else {
                            null
                        }
                    }
                    else -> null
                }
                if (targetH != null && (earliestHeight == null || targetH < earliestHeight)) {
                    earliestHeight = targetH
                }
            }
            earliestHeight
        }.getOrNull()
    }

    private fun fetchTransactionBlockHeight(txId: String, stats: NetworkCallStats): Long? {
        val body = getMintlayerApiV2Body("transaction", txId, stats = stats) ?: return null
        return runCatching {
            val obj = JSONObject(body)
            val directHeight = obj.optLong("block_height", -1L).takeIf { it > 0L }
                ?: obj.optJSONObject("block")?.optLong("height", -1L)?.takeIf { it > 0L }
            if (directHeight != null) return@runCatching directHeight
            val blockId = obj.optCleanString("block_id")
                .ifBlank { obj.optJSONObject("block")?.optCleanString("id").orEmpty() }
            if (blockId.isBlank()) return@runCatching null
            val blockBody = getMintlayerApiV2Body("block", blockId, stats = stats) ?: return@runCatching null
            val bObj = JSONObject(blockBody)
            bObj.optLong("height", -1L).takeIf { it > 0L }
                ?: bObj.optLong("block_height", -1L).takeIf { it > 0L }
                ?: bObj.optJSONObject("header")?.optLong("height", -1L)?.takeIf { it > 0L }
        }.getOrNull()
    }

    private fun fetchBitcoinAddressTxs(address: String, stats: NetworkCallStats): List<BgBitcoinTxSample> {
        val body = getStringBody(buildHttpsUrl(MEMPOOL_API, "address", address, "txs"), stats) ?: return emptyList()
        return parseBitcoinAddressTxsJson(address, body)
    }

    private fun fetchMintlayerDexOrders(stats: NetworkCallStats): List<BgDexOrderSample> {
        val body = getMintlayerApiV2Body(
            "order",
            queryParams = mapOf("offset" to "0", "items" to "15"),
            stats = stats
        ) ?: return emptyList()
        val tokenSymbolCache = HashMap<String, String>()
        fun resolveCurrencySymbol(currObj: JSONObject?, defaultSym: String): String {
            if (currObj == null) return defaultSym
            val t = currObj.optString("type").trim()
            if (t.equals("Coin", ignoreCase = true)) return "ML"
            val tid = currObj.optString("token_id").trim()
            if (tid.startsWith("mmltk1", ignoreCase = true)) {
                return tokenSymbolCache.getOrPut(tid.lowercase(java.util.Locale.US)) {
                    if (tokenSymbolCache.size < 6) {
                        val tokBody = getMintlayerApiV2Body("token", tid, stats = stats)
                        val sym = runCatching {
                            val o = JSONObject(tokBody ?: "")
                            o.optJSONObject("token_ticker")?.optString("string", "")
                                ?.ifBlank { o.optString("token_ticker", "") }
                                .orEmpty().trim()
                        }.getOrDefault("")
                        sym.ifBlank { tid.take(10) }
                    } else {
                        tid.take(10)
                    }
                }
            }
            return t.ifBlank { defaultSym }
        }
        return runCatching {
            val arr = MintlayerApiV2Client.parsePossiblyTruncatedJsonArray(body, "orders", "data")?.items
                ?: return emptyList()
            buildList {
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    if (MintlayerApiV2Client.isOrderConcluded(item)) continue
                    val orderId = item.optString("order_id").trim()
                    if (orderId.isEmpty()) continue
                    val giveObj = item.optJSONObject("give_balance")?.let { it.optJSONObject("amount") ?: it }
                    val askObj = item.optJSONObject("ask_balance")?.let { it.optJSONObject("amount") ?: it }
                    val giveAmt = giveObj?.optString("decimal")?.toBigDecimalOrNull()?.takeIf { it >= BigDecimal.ZERO }?.toDouble() ?: 0.0
                    val askAmt = askObj?.optString("decimal")?.toBigDecimalOrNull()?.takeIf { it >= BigDecimal.ZERO }?.toDouble() ?: 0.0
                    val giveSym = resolveCurrencySymbol(item.optJSONObject("give_currency"), "ML")
                    val askSym = resolveCurrencySymbol(item.optJSONObject("ask_currency"), "TOKEN")
                    add(
                        BgDexOrderSample(
                            orderId = orderId,
                            giveSymbol = giveSym,
                            askSymbol = askSym,
                            giveAmount = giveAmt,
                            askAmount = askAmt
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private suspend fun runAppUpdateBackgroundCheck(
        context: Context,
        allowPushNow: Boolean
    ): String {
        val notice = try {
            AppUpdateChecker.checkForUpdate(context, force = false)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            return ""
        } ?: return ""

        if (allowPushNow && !AppUpdateChecker.hasNotifiedVersion(context, notice.latestVersionTag)) {
            val posted = MintlayerNotificationHelper.postAppUpdateNotification(context, notice)
            if (posted) {
                AppUpdateChecker.markVersionNotified(context, notice.latestVersionTag)
            }
        }
        return "App update ${notice.latestVersionTag} available"
    }

    private suspend fun runPoolOpsBackgroundCheck(
        context: Context,
        config: com.example.data.local.BackgroundAlertConfig,
        phoneNotificationsEnabled: Boolean
    ): String {
        val vault = PoolOpsVaultStore(context)
        val pairing = vault.loadConfig() ?: return ""
        val token = vault.loadDecryptedToken() ?: return ""
        val client = PoolOpsCompanionClient()
        val prevStatus = vault.loadLastBackgroundStatus()
        val healthRes = client.fetchHealth(pairing, token)
        return healthRes.fold(
            onSuccess = { health ->
                val curStatus = health.status.name
                vault.saveLastBackgroundStatus(curStatus)
                val isCriticalStatusTransition = prevStatus != curStatus && (
                    health.status == PoolOpsNodeStatus.OFFLINE ||
                        health.status == PoolOpsNodeStatus.STAKING_PAUSED ||
                        health.status == PoolOpsNodeStatus.DEGRADED
                    )
                val lagWindowBucket = System.currentTimeMillis() / 1_800_000L
                val isTipLagAlert = shouldAlertOnSyncLag(health) &&
                    vault.markDedupeKeySeen("bg_lag_${pairing.nodeId}_$lagWindowBucket")
                if ((isCriticalStatusTransition || isTipLagAlert) && phoneNotificationsEnabled) {
                    val alertTitle = if (!isCriticalStatusTransition && isTipLagAlert) {
                        "${pairing.label}: Sync Lag (${health.sync.tipLagSeconds}s)"
                    } else {
                        "${pairing.label}: ${health.status.badgeLabel}"
                    }
                    MintlayerNotificationHelper.postBackgroundOnChainAlert(
                        context = context,
                        categoryShortBadge = "POOLOPS",
                        title = alertTitle,
                        summary = "Height #${health.sync.bestBlockHeight} • Lag ${health.sync.tipLagSeconds}s • Peers ${health.sync.peerCount} • Staking ${if (health.staking.stakingEnabled) "ON" else "PAUSED"}",
                        targetIdentifier = pairing.nodeId,
                        soundEnabled = config.isSoundEnabled(OnChainAlertCategory.STAKING_REWARDS),
                        vibrateEnabled = config.isVibrateEnabled(OnChainAlertCategory.STAKING_REWARDS)
                    )
                }
                val readiness = health.upgradeReadiness
                val dayBucket = System.currentTimeMillis() / 86_400_000L
                val versionKey = health.nodeVersion.trim().ifBlank { "unknown" }
                if (readiness?.daemonVersionSkewCritical == true &&
                    phoneNotificationsEnabled &&
                    vault.markDedupeKeySeen("bg_skew_crit_${pairing.nodeId}_${versionKey}_$dayBucket")
                ) {
                    MintlayerNotificationHelper.postBackgroundOnChainAlert(
                        context = context,
                        categoryShortBadge = "POOLOPS",
                        title = "${pairing.label}: Critical Daemon Version Skew",
                        summary = readiness.headline
                            .ifBlank { readiness.warningMessage }
                            .ifBlank { "node-daemon and wallet-rpc-daemon versions are critically mismatched. Update Mintlayer Core daemons immediately." },
                        targetIdentifier = pairing.nodeId,
                        soundEnabled = config.isSoundEnabled(OnChainAlertCategory.STAKING_REWARDS),
                        vibrateEnabled = config.isVibrateEnabled(OnChainAlertCategory.STAKING_REWARDS)
                    )
                }
                if (readiness?.requiresPoolOpsUpdate == true &&
                    phoneNotificationsEnabled &&
                    vault.markDedupeKeySeen("bg_poolops_update_${pairing.nodeId}_${versionKey}_$dayBucket")
                ) {
                    MintlayerNotificationHelper.postBackgroundOnChainAlert(
                        context = context,
                        categoryShortBadge = "POOLOPS",
                        title = "${pairing.label}: ML-PoolOps Update Required",
                        summary = readiness.headline
                            .ifBlank { readiness.warningMessage }
                            .ifBlank { "Installed Mintlayer Core ($versionKey) exceeds supported range (${readiness.supportedCoreRange}). Update ML-PoolOps." },
                        targetIdentifier = pairing.nodeId,
                        soundEnabled = config.isSoundEnabled(OnChainAlertCategory.STAKING_REWARDS),
                        vibrateEnabled = config.isVibrateEnabled(OnChainAlertCategory.STAKING_REWARDS)
                    )
                }
                if (readiness?.compatibilityStatus.equals(
                        PoolOpsCoreUpgradeReadiness.COMPAT_STATUS_PRERELEASE_BLOCKED,
                        ignoreCase = true
                    ) &&
                    phoneNotificationsEnabled &&
                    vault.markDedupeKeySeen("bg_core_prerelease_${pairing.nodeId}_${versionKey}_$dayBucket")
                ) {
                    val cleanRecVer = PoolOpsCoreUpgradeReadiness.normalizeTargetVersion(
                        readiness?.recommendedVersion.orEmpty().ifBlank { readiness?.targetVersion.orEmpty() }
                    )
                    MintlayerNotificationHelper.postBackgroundOnChainAlert(
                        context = context,
                        categoryShortBadge = "POOLOPS",
                        title = "${pairing.label}: Pre-Release Core Blocked",
                        summary = readiness?.headline.orEmpty()
                            .ifBlank { readiness?.warningMessage.orEmpty() }
                            .ifBlank { "Pre-release Mintlayer Core ($versionKey) is blocked on Mainnet. Install stable Core v$cleanRecVer." },
                        targetIdentifier = pairing.nodeId,
                        soundEnabled = config.isSoundEnabled(OnChainAlertCategory.STAKING_REWARDS),
                        vibrateEnabled = config.isVibrateEnabled(OnChainAlertCategory.STAKING_REWARDS)
                    )
                } else if (readiness?.upgradeRequired == true &&
                    phoneNotificationsEnabled &&
                    vault.markDedupeKeySeen("bg_core_upgrade_req_${pairing.nodeId}_${versionKey}_$dayBucket")
                ) {
                    val cleanRecVer = PoolOpsCoreUpgradeReadiness.normalizeTargetVersion(
                        readiness.recommendedVersion.ifBlank { readiness.targetVersion }
                    )
                    MintlayerNotificationHelper.postBackgroundOnChainAlert(
                        context = context,
                        categoryShortBadge = "POOLOPS",
                        title = "${pairing.label}: Core v$cleanRecVer Upgrade Required",
                        summary = readiness.headline
                            .ifBlank { readiness.warningMessage }
                            .ifBlank {
                                "Upgrade Mintlayer Core ($versionKey) to v$cleanRecVer before Mainnet block #${
                                    String.format(java.util.Locale.US, "%,d", readiness.consensusForkHeight)
                                }."
                            },
                        targetIdentifier = pairing.nodeId,
                        soundEnabled = config.isSoundEnabled(OnChainAlertCategory.STAKING_REWARDS),
                        vibrateEnabled = config.isVibrateEnabled(OnChainAlertCategory.STAKING_REWARDS)
                    )
                }
                "PoolOps ${health.status.badgeLabel}"
            },
            onFailure = { err ->
                if (err is CancellationException) throw err
                val offlineStatus = PoolOpsNodeStatus.OFFLINE.name
                vault.saveLastBackgroundStatus(offlineStatus)
                if (prevStatus != offlineStatus && phoneNotificationsEnabled) {
                    // P2-8: Do not embed raw exception messages (which may include PoolOps LAN/Tailscale hostnames or IPs).
                    MintlayerNotificationHelper.postBackgroundOnChainAlert(
                        context = context,
                        categoryShortBadge = "POOLOPS",
                        title = "${pairing.label}: Node Offline / Unreachable",
                        summary = "PoolOps companion unreachable. Open Mintlayer AIO to inspect node and tunnel connectivity.",
                        targetIdentifier = pairing.nodeId,
                        soundEnabled = config.isSoundEnabled(OnChainAlertCategory.STAKING_REWARDS),
                        vibrateEnabled = config.isVibrateEnabled(OnChainAlertCategory.STAKING_REWARDS)
                    )
                }
                "PoolOps OFFLINE"
            }
        )
    }

    companion object {
        private const val MEMPOOL_API = "https://mempool.space/api"
        private val ATOMS_PER_ML_BD = BigDecimal("100000000000")
        internal const val MAX_RETRY_ATTEMPTS = 3
        internal const val MAX_POLL_ML_ADDRESSES = 18
        internal const val RESERVED_CUSTOM_ML_SLOTS = 6
        internal const val MAX_POLL_DELEGATIONS = 10
        internal const val RESERVED_CUSTOM_DELEGATION_SLOTS = 4
        internal const val MAX_POLL_BTC_ADDRESSES = 12
        internal const val RESERVED_CUSTOM_BTC_SLOTS = 3
        internal const val MAX_UNSEEN_TX_DETAIL_CALLS_PER_ADDRESS = 5

        /**
         * Parses Esplora `/address/{addr}/txs` JSON computing signed net satoshis (`vout - vin.prevout`)
         * so outgoing BTC sweeps report accurate negative sent amounts instead of `0.0 BTC` (P2-6).
         */
        internal fun parseBitcoinAddressTxsJson(address: String, body: String): List<BgBitcoinTxSample> {
            return runCatching {
                val arr = JSONArray(body)
                buildList {
                    val max = minOf(arr.length(), 6)
                    for (i in 0 until max) {
                        val tx = arr.optJSONObject(i) ?: continue
                        val txId = tx.optString("txid").trim()
                        if (txId.isEmpty()) continue
                        val status = tx.optJSONObject("status")
                        val confirmed = status?.optBoolean("confirmed", false) ?: false
                        var receivedSats = 0L
                        val vout = tx.optJSONArray("vout")
                        if (vout != null) {
                            for (j in 0 until vout.length()) {
                                val out = vout.optJSONObject(j) ?: continue
                                if (out.optString("scriptpubkey_address").equals(address, ignoreCase = true)) {
                                    val v = out.optLong("value", 0L)
                                    if (v > 0L) receivedSats += v
                                }
                            }
                        }
                        var spentSats = 0L
                        val vin = tx.optJSONArray("vin")
                        if (vin != null) {
                            for (j in 0 until vin.length()) {
                                val prevout = vin.optJSONObject(j)?.optJSONObject("prevout") ?: continue
                                if (prevout.optString("scriptpubkey_address").equals(address, ignoreCase = true)) {
                                    val v = prevout.optLong("value", 0L)
                                    if (v > 0L) spentSats += v
                                }
                            }
                        }
                        val netSats = receivedSats - spentSats
                        add(
                            BgBitcoinTxSample(
                                txId = txId,
                                address = address,
                                amountBtc = netSats / 100_000_000.0,
                                confirmed = confirmed
                            )
                        )
                    }
                }
            }.getOrDefault(emptyList())
        }

        // Process-wide mutex serializing periodic and immediate runs so checkpoints never race.
        internal val checkpointExecutionMutex = Mutex()

        /**
         * Suppresses false `"Sync Lag"` push alerts while the Mintlayer node is still completing
         * Initial Block Download (`isInitialBlockDownload == true`).
         */
        internal fun shouldAlertOnSyncLag(health: PoolOpsHealthSnapshot): Boolean =
            !health.sync.isInitialBlockDownload && health.sync.tipLagSeconds >= 180L

        internal fun parseRetryAfterDelayMs(retryAfterHeader: String?, attempt: Int): Long {
            val headerMs = retryAfterHeader
                ?.trim()
                ?.toLongOrNull()
                ?.let { (it * 1_000L).coerceIn(500L, 8_000L) }
            if (headerMs != null) return headerMs
            val shift = attempt.coerceIn(0, 3)
            return (750L * (1L shl shift)).coerceAtMost(6_000L)
        }

        /**
         * Fairly prioritizes explicit custom user alert targets ahead of saved Room wallets so
         * custom rules are never starved behind saved wallets at the polling cap.
         */
        internal fun selectPrioritizedTargets(
            customRuleTargets: Collection<String>,
            primaryTargets: Collection<String>,
            savedWalletTargets: Collection<String>,
            maxTotal: Int = MAX_POLL_ML_ADDRESSES,
            reservedCustomSlots: Int = RESERVED_CUSTOM_ML_SLOTS
        ): List<String> {
            val out = ArrayList<String>(maxTotal.coerceAtLeast(0))
            val seenLower = HashSet<String>()
            fun addUnique(raw: String): Boolean {
                val clean = raw.trim()
                if (clean.isEmpty()) return false
                val lower = clean.lowercase(java.util.Locale.US)
                if (!seenLower.add(lower)) return false
                out.add(clean)
                return true
            }

            // 1. Reserve priority slots for custom alert rule targets first
            val customList = customRuleTargets.map { it.trim() }.filter { it.isNotEmpty() }
            var customAdded = 0
            for (target in customList) {
                if (out.size >= maxTotal || customAdded >= reservedCustomSlots) break
                if (addUnique(target)) customAdded++
            }
            // 2. Add vault / primary targets
            for (target in primaryTargets) {
                if (out.size >= maxTotal) break
                addUnique(target)
            }
            // 3. Add saved Room watchlist targets
            for (target in savedWalletTargets) {
                if (out.size >= maxTotal) break
                addUnique(target)
            }
            // 4. Fill any remaining slots with overflow custom rule targets
            for (target in customList) {
                if (out.size >= maxTotal) break
                addUnique(target)
            }
            return out
        }

        /**
         * Resolves Mintlayer transaction samples without ever marking unresolved unseen txs as seen
         * with a fake `0.0` amount:
         * - During baseline initialization (`!resolveUnseenAmounts`), records existing txIds cleanly.
         * - Post-baseline (`resolveUnseenAmounts == true`), only emits unseen txs whose amount was
         *   actually resolved; unseen txs beyond [maxDetailCalls] or whose detail fetch failed are
         *   omitted so they stay unseen and are evaluated with real amounts on the next run.
         */
        internal fun computeMintlayerTxAmountForAddress(
            obj: JSONObject,
            address: String
        ): Pair<Double, String> {
            var inMl = BigDecimal.ZERO
            var outMl = BigDecimal.ZERO
            var totalOutMl = BigDecimal.ZERO
            var referencedOnlyAsPoolDecommKey = false
            val inputs = obj.optJSONArray("inputs")
            if (inputs != null) {
                for (i in 0 until inputs.length()) {
                    val u = inputs.optJSONObject(i)?.optJSONObject("utxo") ?: continue
                    val vObj = u.optJSONObject("value")
                    val vType = vObj?.optCleanString("type", "Coin").orEmpty().ifBlank { "Coin" }
                    if (!vType.equals("Coin", ignoreCase = true)) continue
                    val amt = parseCoinAmountBigDecimalStatic(vObj?.optJSONObject("amount") ?: u.optJSONObject("amount"))
                    if (u.optCleanString("destination").equals(address, ignoreCase = true)) {
                        inMl = inMl.add(amt)
                    }
                }
            }
            val outputs = obj.optJSONArray("outputs")
            if (outputs != null) {
                for (i in 0 until outputs.length()) {
                    val o = outputs.optJSONObject(i) ?: continue
                    if (o.optCleanString("type").equals("CreateStakePool", ignoreCase = true)) {
                        val dataObj = o.optJSONObject("data")
                        val decommKey = dataObj?.optCleanString("decommission_key").orEmpty()
                            .ifBlank { dataObj?.optCleanString("decommission_destination").orEmpty() }
                            .ifBlank { o.optCleanString("decommission_key") }
                            .ifBlank { o.optCleanString("decommission_destination") }
                        if (decommKey.equals(address, ignoreCase = true)) {
                            referencedOnlyAsPoolDecommKey = true
                        }
                    }
                    val vObj = o.optJSONObject("value")
                    val vType = vObj?.optCleanString("type", "Coin").orEmpty().ifBlank { "Coin" }
                    if (!vType.equals("Coin", ignoreCase = true)) continue
                    val amt = parseCoinAmountBigDecimalStatic(vObj?.optJSONObject("amount") ?: o.optJSONObject("amount"))
                    totalOutMl = totalOutMl.add(amt)
                    if (o.optCleanString("destination").equals(address, ignoreCase = true)) {
                        outMl = outMl.add(amt)
                    }
                }
            }
            return when {
                inMl > BigDecimal.ZERO && inMl >= outMl -> inMl.subtract(outMl).max(BigDecimal.ZERO).toDouble() to "Sent"
                outMl > inMl -> outMl.subtract(inMl).toDouble() to "Received"
                referencedOnlyAsPoolDecommKey -> 0.0 to "Pool Decommission Key"
                else -> totalOutMl.toDouble() to "Transaction"
            }
        }

        private fun parseCoinAmountBigDecimalStatic(amtObj: JSONObject?): BigDecimal {
            if (amtObj == null) return BigDecimal.ZERO
            amtObj.optCleanString("decimal").toBigDecimalOrNull()?.let {
                return if (it >= BigDecimal.ZERO) it else BigDecimal.ZERO
            }
            amtObj.optCleanString("atoms").toBigDecimalOrNull()?.let { atoms ->
                if (atoms < BigDecimal.ZERO) return BigDecimal.ZERO
                return atoms.divide(ATOMS_PER_ML_BD, 11, RoundingMode.DOWN)
            }
            return BigDecimal.ZERO
        }

        internal fun resolveAddressTxSamples(
            address: String,
            txIds: List<String>,
            seenIds: Set<String>,
            resolveUnseenAmounts: Boolean,
            maxDetailCalls: Int = MAX_UNSEEN_TX_DETAIL_CALLS_PER_ADDRESS,
            fetchDetail: (txId: String, address: String) -> Pair<Double, String>?
        ): List<BgMintlayerTxSample> {
            var resolvedDetailCalls = 0
            return buildList {
                for (rawId in txIds) {
                    val txId = rawId.trim()
                    if (txId.isEmpty()) continue
                    if (!resolveUnseenAmounts || txId in seenIds) {
                        add(
                            BgMintlayerTxSample(
                                txId = txId,
                                address = address,
                                amountMl = 0.0,
                                directionLabel = "Transaction"
                            )
                        )
                    } else {
                        if (resolvedDetailCalls >= maxDetailCalls) {
                            // Do NOT emit unresolved tx #N with 0.0 — leave unseen for next run!
                            continue
                        }
                        resolvedDetailCalls++
                        val detail = fetchDetail(txId, address) ?: continue
                        add(
                            BgMintlayerTxSample(
                                txId = txId,
                                address = address,
                                amountMl = detail.first,
                                directionLabel = detail.second
                            )
                        )
                    }
                }
            }
        }
    }
}

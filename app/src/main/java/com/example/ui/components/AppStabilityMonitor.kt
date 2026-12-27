package com.example.ui.components

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import android.os.SystemClock
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.ApiEndpointHeartbeat
import com.example.data.model.ApiHealthStatus
import com.example.data.model.TelemetryHeartbeatState
import com.example.ui.theme.AppThemeBorderWidth
import com.example.ui.theme.AppThemeSubCardShape
import com.example.ui.theme.appTheme3dGlossPill
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.FieryRed
import com.example.ui.theme.MintlayerGreen
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.RobotoMonoFontFamily
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.AppThemeFlushCardShape
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WhaleGold
import com.example.ui.theme.appThemeTactileSurface
import com.example.util.MemoryGuardRegistry
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class AppStabilitySnapshot(
    val uiThreadLatencyMs: Long = 4L,
    val peakUiLatencyMs: Long = 11L,
    val sessionUptimeSeconds: Long = 0L,
    val lastClockTickMs: Long = System.currentTimeMillis(),
    val latencyHistoryMs: List<Long> = listOf(5L, 4L, 6L, 5L, 7L, 4L, 5L, 6L, 4L, 5L, 4L, 5L)
)

/**
 * Lightweight on-device Main-Thread UI dispatch latency & crash guard backing the App Latency & API Heartbeat Dashboard.
 */
object AppStabilityMonitor {
    private const val PREFS_NAME = "mintlayer_stability_prefs"
    private const val KEY_CRASH_COUNT = "uncaught_crash_count"
    private const val KEY_LAST_CRASH_MSG = "last_crash_message"

    private val isInstalled = AtomicBoolean(false)
    private val startedActivitiesCount = AtomicInteger(0)
    private val isForegroundActive = MutableStateFlow(true)
    private val startElapsedRealtimeMs = SystemClock.elapsedRealtime()
    private val monitorScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @Volatile
    private var monitorJob: Job? = null
    @Volatile
    private var registeredApp: Application? = null
    @Volatile
    private var registeredLifecycleCallbacks: Application.ActivityLifecycleCallbacks? = null
    @Volatile
    private var previousUncaughtExceptionHandler: Thread.UncaughtExceptionHandler? = null

    private val _snapshot = MutableStateFlow(AppStabilitySnapshot())
    val snapshot: StateFlow<AppStabilitySnapshot> = _snapshot.asStateFlow()

    /**
     * Coarse UI latency flag for the global top-bar dot button so it only recomposes when
     * UI responsiveness genuinely crosses the 250ms threshold rather than on every clock tick.
     */
    private val _isUiLatencyElevated = MutableStateFlow(false)
    val isUiLatencyElevated: StateFlow<Boolean> = _isUiLatencyElevated.asStateFlow()

    /**
     * Explicitly pauses or resumes the periodic Main-thread responsiveness ping when the host
     * activity transitions between foreground (`ON_START`) and background (`ON_STOP`).
     */
    fun setForegroundActive(active: Boolean) {
        isForegroundActive.value = active
    }

    fun install(context: Context) {
        if (!isInstalled.compareAndSet(false, true)) return
        val appContext = context.applicationContext
        MemoryGuardRegistry.installComponentCallbacks(appContext)
        val callbacks = object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityStarted(activity: Activity) {
                if (startedActivitiesCount.incrementAndGet() > 0) {
                    isForegroundActive.value = true
                }
            }
            override fun onActivityResumed(activity: Activity) {
                isForegroundActive.value = true
            }
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) {
                val remaining = startedActivitiesCount.decrementAndGet().coerceAtLeast(0)
                if (remaining == 0) {
                    startedActivitiesCount.set(0)
                    isForegroundActive.value = false
                }
            }
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        }
        (appContext as? Application)?.let { app ->
            registeredApp = app
            registeredLifecycleCallbacks = callbacks
            app.registerActivityLifecycleCallbacks(callbacks)
        }
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        previousUncaughtExceptionHandler = previousHandler
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                if (throwable is OutOfMemoryError) {
                    MemoryGuardRegistry.trimAllSilently(keepFraction = 0.15f)
                }
                val topFrame = throwable.stackTrace.firstOrNull()?.let {
                    val fileOrClass = it.fileName ?: it.className.substringAfterLast('.')
                    "$fileOrClass:${it.lineNumber}"
                } ?: "unknown"
                val summary = "${throwable.javaClass.simpleName} @ $topFrame (${thread.name})"
                prefs.edit()
                    .putInt(KEY_CRASH_COUNT, prefs.getInt(KEY_CRASH_COUNT, 0) + 1)
                    .putString(KEY_LAST_CRASH_MSG, summary)
                    .commit()
            } catch (_: Throwable) {
            } finally {
                previousHandler?.uncaughtException(thread, throwable)
            }
        }

        monitorJob = monitorScope.launch {
            while (isActive) {
                if (!isForegroundActive.value) {
                    isForegroundActive.first { it }
                }
                MemoryGuardRegistry.checkHeapAndAutoTrimIfNeeded()
                val pingStartNs = System.nanoTime()
                withContext(Dispatchers.Main) {
                    // Measure actual Main-thread frame dispatch responsiveness
                }
                val rawLatencyMs = ((System.nanoTime() - pingStartNs) / 1_000_000L).coerceAtLeast(1L)
                val uptimeSec = ((SystemClock.elapsedRealtime() - startElapsedRealtimeMs) / 1_000L).coerceAtLeast(1L)
                val wallNow = System.currentTimeMillis()

                _snapshot.update { prev ->
                    val smoothed = ((prev.uiThreadLatencyMs * 2L) + rawLatencyMs) / 3L
                    val effectiveLatency = smoothed.coerceAtLeast(1L)
                    _isUiLatencyElevated.value = effectiveLatency >= 250L
                    prev.copy(
                        uiThreadLatencyMs = effectiveLatency,
                        peakUiLatencyMs = maxOf(prev.peakUiLatencyMs, rawLatencyMs),
                        sessionUptimeSeconds = uptimeSec,
                        lastClockTickMs = wallNow,
                        latencyHistoryMs = (prev.latencyHistoryMs + rawLatencyMs).takeLast(16)
                    )
                }

                delay(3_000L)
            }
        }
    }

    internal fun resetForTests() {
        monitorJob?.cancel()
        monitorJob = null
        val app = registeredApp
        val cb = registeredLifecycleCallbacks
        if (app != null && cb != null) {
            runCatching { app.unregisterActivityLifecycleCallbacks(cb) }
        }
        registeredApp = null
        registeredLifecycleCallbacks = null
        previousUncaughtExceptionHandler?.let { prev ->
            Thread.setDefaultUncaughtExceptionHandler(prev)
        }
        previousUncaughtExceptionHandler = null
        startedActivitiesCount.set(0)
        isForegroundActive.value = false
        _isUiLatencyElevated.value = false
        _snapshot.value = AppStabilitySnapshot()
        isInstalled.set(false)
    }

    fun runSelfTest() {
        monitorScope.launch {
            val t0 = System.nanoTime()
            withContext(Dispatchers.Main) {
                // Immediate UI responsiveness probe
            }
            val measuredMs = ((System.nanoTime() - t0) / 1_000_000L).coerceAtLeast(1L)
            val uptimeSec = ((SystemClock.elapsedRealtime() - startElapsedRealtimeMs) / 1_000L).coerceAtLeast(1L)
            val wallNow = System.currentTimeMillis()

            _snapshot.update { prev ->
                prev.copy(
                    uiThreadLatencyMs = measuredMs,
                    peakUiLatencyMs = maxOf(prev.peakUiLatencyMs, measuredMs),
                    sessionUptimeSeconds = uptimeSec,
                    lastClockTickMs = wallNow,
                    latencyHistoryMs = (prev.latencyHistoryMs + measuredMs).takeLast(16)
                )
            }
        }
    }
}

fun apiHealthStatusColor(status: ApiHealthStatus): Color = when (status) {
    ApiHealthStatus.LIVE -> MintlayerGreen
    ApiHealthStatus.SLOW -> WhaleGold
    ApiHealthStatus.STALE -> FieryRed
    ApiHealthStatus.WAITING -> NeonCyan
    ApiHealthStatus.PAUSED -> FieryRed
}

private fun overallPostureHeadline(status: ApiHealthStatus): String = when (status) {
    ApiHealthStatus.LIVE -> "LIVE & SYNCED"
    ApiHealthStatus.SLOW -> "ELEVATED LATENCY"
    ApiHealthStatus.STALE -> "STALE FEED WARNING"
    ApiHealthStatus.WAITING -> "INITIALIZING FEEDS"
    ApiHealthStatus.PAUSED -> "STREAM PAUSED"
}

private fun formatSyncAgeLabel(lastSyncMs: Long, nowMs: Long): String {
    if (lastSyncMs <= 0L) return "Awaiting first sync"
    val elapsedSec = ((nowMs - lastSyncMs).coerceAtLeast(0L)) / 1_000L
    return when {
        elapsedSec <= 1L -> "Updated just now"
        elapsedSec < 60L -> "Updated ${elapsedSec}s ago"
        elapsedSec < 3_600L -> {
            val m = elapsedSec / 60L
            val s = elapsedSec % 60L
            "Updated ${m}m ${s}s ago"
        }
        else -> {
            val h = elapsedSec / 3_600L
            val m = (elapsedSec % 3_600L) / 60L
            "Updated ${h}h ${m}m ago"
        }
    }
}

/**
 * Compact Global Top Bar Heartbeat Status Dot Button.
 * Gives at-a-glance live market feed health on every screen without crowding narrow 320dp phone headers,
 * and opens (or closes) the standalone App Latency & API Heartbeat Workspace in one tap.
 */
@Composable
fun TopBarApiHeartbeatDotButton(
    heartbeat: TelemetryHeartbeatState,
    isStreaming: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    nowTimestampMs: Long? = null,
    modifier: Modifier = Modifier
) {
    val isUiElevated by AppStabilityMonitor.isUiLatencyElevated.collectAsState()
    val effectiveNowMs = nowTimestampMs ?: maxOf(
        System.currentTimeMillis(),
        heartbeat.lastSyncTimestampMs
    )
    val healthStatus = heartbeat.overallHealthStatus(
        nowMs = effectiveNowMs,
        isStreaming = isStreaming,
        uiLatencyMs = if (isUiElevated) 260L else 0L
    )
    val rawDotColor = apiHealthStatusColor(healthStatus)
    val dotColor by animateColorAsState(
        targetValue = rawDotColor,
        animationSpec = tween(durationMillis = 220),
        label = "topBarHeartbeatDotColor"
    )
    val statusDescription = "Network Status ${overallPostureHeadline(healthStatus)}. Tap to open Network and API Status."

    val interactionSource = remember { MutableInteractionSource() }
    val pressProgress = rememberTactilePressProgress(interactionSource)
    val slotBackground by animateColorAsState(
        targetValue = if (isSelected) dotColor.copy(alpha = 0.22f) else SurfaceElevated,
        animationSpec = tween(durationMillis = 200),
        label = "topBarHeartbeatSlotBg"
    )

    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .clip(RectangleShape)
            .appTheme3dGlossPill(
                containerColor = slotBackground,
                accentColor = dotColor,
                cornerRadius = 11.dp,
                isSelected = isSelected,
                insetDp = 2.dp,
                pressProgressProvider = { pressProgress.value }
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .semantics { contentDescription = statusDescription }
            .testTag("header_heartbeat_btn"),
        contentAlignment = Alignment.Center
    ) {
        Mintlayer3dIcon(
            kind = Mintlayer3dIconKind.RADAR_EXPLORER,
            size = 21.dp,
            accentColor = dotColor,
            statusDotColor = dotColor
        )

        if (isSelected) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(2.5.dp)
                    .background(dotColor)
            )
        }
    }
}

/**
 * Real-Time App Latency & API Heartbeat Dashboard Card.
 * Opened as a standalone full-height utility workspace directly from the Global Top Bar Heartbeat Dot.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ApiHeartbeatDashboardCard(
    heartbeat: TelemetryHeartbeatState,
    isStreaming: Boolean,
    onPingNow: () -> Unit,
    onResumeStream: (() -> Unit)? = null,
    nowTimestampMs: Long? = null,
    poolOpsConfig: com.example.poolops.PoolOpsPairingConfig? = null,
    poolOpsHealth: com.example.poolops.PoolOpsHealthSnapshot? = null,
    modifier: Modifier = Modifier
) {
    val stability by AppStabilityMonitor.snapshot.collectAsState()
    val spacing = currentCardSpacing()

    val effectiveNowMs = nowTimestampMs ?: maxOf(
        System.currentTimeMillis(),
        stability.lastClockTickMs,
        heartbeat.lastSyncTimestampMs
    )
    val overallStatus = heartbeat.overallHealthStatus(
        nowMs = effectiveNowMs,
        isStreaming = isStreaming,
        uiLatencyMs = stability.uiThreadLatencyMs
    )
    val statusAccent = apiHealthStatusColor(overallStatus)
    val staleCoreFeeds = heartbeat.staleOrOfflineCoreFeeds(effectiveNowMs, isStreaming)
    val slowFeeds = heartbeat.slowEndpoints(effectiveNowMs, isStreaming)
    val healthyCount = heartbeat.healthyEndpointCount(effectiveNowMs, isStreaming)
    val totalEndpoints = heartbeat.endpointHeartbeats.size

    Card(
        modifier = modifier
            .fillMaxWidth()
            .appThemeTactileSurface(shape = AppThemeFlushCardShape)
            .testTag("api_heartbeat_dashboard_card"),
        shape = AppThemeFlushCardShape,
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = CardDefaults.outlinedCardBorder().copy(
            brush = SolidColor(statusAccent.copy(alpha = 0.55f))
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(spacing.cardInternalPadding),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 1. Header FlowRow: Title, Subtitle & Overall Live Status Badge
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(end = 6.dp)
                ) {
                    Mintlayer3dIconBadge(
                        kind = Mintlayer3dIconKind.NETWORK_GEAR,
                        badgeSize = 36.dp,
                        iconSize = 20.dp,
                        accentColor = statusAccent,
                        statusDotColor = statusAccent,
                        contentDescriptionText = "Network and API Status"
                    )
                    Column {
                        Text(
                            text = "NETWORK & API STATUS",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.5.sp,
                            softWrap = true
                        )
                        Text(
                            text = "Mintlayer Mainnet indexer, live mempool stream, and DEX connectivity",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            fontSize = 14.sp,
                            lineHeight = 19.sp,
                            softWrap = true
                        )
                    }
                }

                FlowRow(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(statusAccent.copy(alpha = 0.16f))
                        .border(1.dp, statusAccent.copy(alpha = 0.60f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 9.dp, vertical = 5.dp)
                        .testTag("heartbeat_overall_status_badge"),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.Center
                ) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterVertically)
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(statusAccent)
                    )
                    Text(
                        text = overallPostureHeadline(overallStatus),
                        color = statusAccent,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        softWrap = true,
                        modifier = Modifier.align(Alignment.CenterVertically)
                    )
                }
            }

            // 2. Automatic Stale-Data / Paused / Slow Feed Warning Banner
            val showWarningBanner = !isStreaming || staleCoreFeeds.isNotEmpty() || slowFeeds.isNotEmpty()
            AnimatedVisibility(visible = showWarningBanner) {
                val bannerColor = when {
                    !isStreaming || staleCoreFeeds.isNotEmpty() -> FieryRed
                    else -> WhaleGold
                }
                val warningHeadline = when {
                    !isStreaming -> "LIVE UPDATES PAUSED"
                    staleCoreFeeds.isNotEmpty() -> "CONNECTION DELAY DETECTED"
                    else -> "SLOWER NETWORK RESPONSE"
                }
                val warningBody = when {
                    !isStreaming -> {
                        "Automatic network updates are paused. Resume live updates or tap Refresh Connection Now."
                    }
                    staleCoreFeeds.isNotEmpty() -> {
                        val names = staleCoreFeeds.joinToString(", ") { it.endpoint.displayName }
                        "Delayed or unreachable feed detected on: $names. Tap Refresh Connection Now below to retry."
                    }
                    else -> {
                        val names = slowFeeds.joinToString(", ") { it.endpoint.displayName }
                        "Slower round-trip response detected on: $names. Wallet and staking operations remain active."
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(bannerColor.copy(alpha = 0.12f))
                        .border(1.dp, bannerColor.copy(alpha = 0.65f), RoundedCornerShape(10.dp))
                        .padding(12.dp)
                        .testTag("heartbeat_stale_warning_banner"),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Warning,
                            contentDescription = warningHeadline,
                            tint = bannerColor,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = warningHeadline,
                            color = bannerColor,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            softWrap = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Text(
                        text = warningBody,
                        color = TextPrimary,
                        fontSize = 14.sp,
                        lineHeight = 19.5.sp,
                        softWrap = true
                    )
                    if (!isStreaming && onResumeStream != null) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(MintlayerGreen.copy(alpha = 0.18f))
                                .border(1.dp, MintlayerGreen, RoundedCornerShape(8.dp))
                                .clickable { onResumeStream() }
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                                .testTag("heartbeat_resume_stream_btn"),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = "Resume Live Stream",
                                tint = MintlayerGreen,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "RESUME LIVE STREAM",
                                color = MintlayerGreen,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                softWrap = true
                            )
                        }
                    }
                }
            }

            // 3. Clean 2-Tile Network Summary (Stacked on 320dp compact phones, side-by-side on wider screens)
            val blockHeightValue = if (heartbeat.latestBlockHeight > 0L) {
                "#${String.format(Locale.US, "%,d", heartbeat.latestBlockHeight)}"
            } else {
                "Syncing…"
            }
            val blockHeightSub = formatSyncAgeLabel(heartbeat.lastSyncTimestampMs, effectiveNowMs)
            val servicesSub = if (heartbeat.avgApiLatencyMs > 0L) {
                "Avg ping ${heartbeat.avgApiLatencyMs} ms"
            } else {
                "Checking services…"
            }

            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val useTwoColumns = maxWidth >= 340.dp
                if (useTwoColumns) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        HeartbeatSummaryTile(
                            label = "MAINNET BLOCK",
                            value = blockHeightValue,
                            subtitle = blockHeightSub,
                            accentColor = if (heartbeat.latestBlockHeight > 0L) NeonCyan else WhaleGold,
                            testTag = "heartbeat_tile_block_height",
                            modifier = Modifier.weight(1f)
                        )
                        HeartbeatSummaryTile(
                            label = "SERVICES ONLINE",
                            value = "$healthyCount / $totalEndpoints LIVE",
                            subtitle = servicesSub,
                            accentColor = if (healthyCount >= totalEndpoints - 1 && isStreaming) MintlayerGreen else statusAccent,
                            testTag = "heartbeat_tile_feeds_online",
                            modifier = Modifier.weight(1f)
                        )
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        HeartbeatSummaryTile(
                            label = "MAINNET BLOCK",
                            value = blockHeightValue,
                            subtitle = blockHeightSub,
                            accentColor = if (heartbeat.latestBlockHeight > 0L) NeonCyan else WhaleGold,
                            testTag = "heartbeat_tile_block_height",
                            modifier = Modifier.fillMaxWidth()
                        )
                        HeartbeatSummaryTile(
                            label = "SERVICES ONLINE",
                            value = "$healthyCount / $totalEndpoints LIVE",
                            subtitle = servicesSub,
                            accentColor = if (healthyCount >= totalEndpoints - 1 && isStreaming) MintlayerGreen else statusAccent,
                            testTag = "heartbeat_tile_feeds_online",
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            // 4. 1-Tap Refresh Connection Now Button (>= 48.dp touch target)
            val isPinging = heartbeat.isPingSweepInProgress
            val pingBtnColor = if (isPinging) WhaleGold else NeonCyan
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(pingBtnColor.copy(alpha = 0.16f))
                    .border(1.dp, pingBtnColor, RoundedCornerShape(8.dp))
                    .clickable(enabled = !isPinging) {
                        onPingNow()
                    }
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                    .testTag("heartbeat_ping_now_btn"),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = "Refresh Connection Now",
                    tint = pingBtnColor,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (isPinging) {
                        "CHECKING SERVICES…"
                    } else {
                        "REFRESH CONNECTION NOW"
                    },
                    color = pingBtnColor,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    softWrap = true
                )
            }

            HorizontalDivider(color = BorderSubtle, thickness = 1.dp)

            // 5. Connected Mintlayer Services (plus ML-PoolOps Companion Node when paired)
            Text(
                text = "CONNECTED SERVICES",
                color = NeonCyan,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                softWrap = true
            )

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                heartbeat.endpointHeartbeats.forEach { row ->
                    ApiEndpointHeartbeatRow(
                        row = row,
                        nowMs = effectiveNowMs,
                        isStreaming = isStreaming
                    )
                }
                if (poolOpsConfig != null) {
                    val poolStatus = poolOpsHealth?.status
                    val poolAccent = when (poolStatus) {
                        com.example.poolops.PoolOpsNodeStatus.HEALTHY -> MintlayerGreen
                        com.example.poolops.PoolOpsNodeStatus.SYNCING,
                        com.example.poolops.PoolOpsNodeStatus.DEGRADED,
                        com.example.poolops.PoolOpsNodeStatus.STAKING_PAUSED -> WhaleGold
                        com.example.poolops.PoolOpsNodeStatus.OFFLINE -> FieryRed
                        null -> NeonCyan
                    }
                    val poolBadge = poolStatus?.badgeLabel ?: "PAIRED"
                    val poolHeight = poolOpsHealth?.sync?.bestBlockHeight ?: 0L
                    val poolDetail = if (poolHeight > 0L) {
                        "Pool Operator Companion • Block #${String.format(Locale.US, "%,d", poolHeight)}"
                    } else {
                        "Pool Operator Companion • ${poolOpsConfig.baseUrl}"
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(9.dp))
                            .background(SurfaceElevated)
                            .border(1.dp, poolAccent.copy(alpha = 0.45f), RoundedCornerShape(9.dp))
                            .padding(horizontal = 11.dp, vertical = 9.dp)
                            .testTag("heartbeat_row_poolops_companion"),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(end = 6.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(9.dp)
                                        .clip(CircleShape)
                                        .background(poolAccent)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = poolOpsConfig.label.ifBlank { "ML-PoolOps Node" },
                                    color = TextPrimary,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp,
                                    softWrap = true
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(poolAccent.copy(alpha = 0.16f))
                                    .border(1.dp, poolAccent.copy(alpha = 0.55f), RoundedCornerShape(5.dp))
                                    .padding(horizontal = 7.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = poolBadge,
                                    color = poolAccent,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp
                                )
                            }
                        }
                        Text(
                            text = poolDetail,
                            color = TextSecondary,
                            fontSize = 13.sp,
                            softWrap = true
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HeartbeatSummaryTile(
    label: String,
    value: String,
    subtitle: String,
    accentColor: Color,
    testTag: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(9.dp))
            .background(SurfaceElevated)
            .border(1.dp, BorderSubtle, RoundedCornerShape(9.dp))
            .padding(horizontal = 10.dp, vertical = 9.dp)
            .testTag(testTag),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Text(
            text = label,
            color = TextSecondary,
            fontFamily = RobotoMonoFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 14.sp,
            softWrap = true
        )
        Text(
            text = value,
            color = accentColor,
            fontFamily = RobotoMonoFontFamily,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 16.sp,
            softWrap = true
        )
        Text(
            text = subtitle,
            color = TextSecondary,
            fontSize = 14.sp,
            lineHeight = 18.5.sp,
            softWrap = true
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ApiEndpointHeartbeatRow(
    row: ApiEndpointHeartbeat,
    nowMs: Long,
    isStreaming: Boolean
) {
    val status = row.resolveStatus(nowMs = nowMs, isStreaming = isStreaming)
    val accent = apiHealthStatusColor(status)
    val latencyLabel = if (row.lastLatencyMs > 0L) "${row.lastLatencyMs} ms" else "Pending"
    val ageLabel = formatSyncAgeLabel(row.lastSuccessTimestampMs, nowMs)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(9.dp))
            .background(SurfaceElevated)
            .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(9.dp))
            .padding(horizontal = 11.dp, vertical = 9.dp)
            .testTag("heartbeat_row_${row.endpoint.name.lowercase()}"),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(end = 6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(accent)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = row.endpoint.displayName,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.5.sp,
                    softWrap = true
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = latencyLabel,
                    color = if (row.lastLatencyMs > 0L) TextPrimary else TextSecondary,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    softWrap = true,
                    modifier = Modifier.align(Alignment.CenterVertically)
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterVertically)
                        .clip(RoundedCornerShape(5.dp))
                        .background(accent.copy(alpha = 0.16f))
                        .border(1.dp, accent.copy(alpha = 0.65f), RoundedCornerShape(5.dp))
                        .padding(horizontal = 7.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = status.badgeText,
                        color = accent,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        softWrap = true
                    )
                }
            }
        }

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = row.statusNote,
                color = TextSecondary,
                fontSize = 14.sp,
                lineHeight = 18.5.sp,
                softWrap = true,
                modifier = Modifier.padding(end = 8.dp)
            )
            Text(
                text = ageLabel,
                color = if (status == ApiHealthStatus.STALE) FieryRed else NeonCyan,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
                softWrap = true
            )
        }
    }
}

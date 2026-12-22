package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.LockClock
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.formatBech32mIdentifier
import com.example.data.remote.MintlayerLockType
import com.example.poolops.PoolOpsPoolSnapshot
import com.example.poolops.PoolOpsUnbondingDelegationSnapshot
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.FieryRed
import com.example.ui.theme.MintlayerGreen
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.RobotoMonoFontFamily
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WhaleGold
import com.example.wallet.UnbondingLockOriginKind
import com.example.wallet.WalletUnbondingLockPosition
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun formatUnbondingEtaDuration(remainingSeconds: Long): String {
    if (remainingSeconds <= 0L) return "Matured"
    val days = remainingSeconds / 86_400L
    val hours = (remainingSeconds % 86_400L) / 3_600L
    val mins = (remainingSeconds % 3_600L) / 60L
    return when {
        days > 0L -> "~${days}d ${hours}h ${mins}m"
        hours > 0L -> "~${hours}h ${mins}m"
        mins > 0L -> "~${mins}m"
        else -> "<1m"
    }
}

fun formatEstimatedUnlockDate(
    remainingSeconds: Long,
    nowMs: Long = System.currentTimeMillis()
): String? {
    if (remainingSeconds <= 0L) return null
    val targetMs = nowMs + remainingSeconds * 1000L
    return "Est. ${SimpleDateFormat("MMM dd, HH:mm", Locale.US).format(Date(targetMs))}"
}

fun List<WalletUnbondingLockPosition>.filterEligibleUnbondingLocks(): List<WalletUnbondingLockPosition> =
    filter { it.lockType != MintlayerLockType.POOL_STAKER_LOCK }

const val UNBONDING_AUTO_COLLAPSE_THRESHOLD = 2

@Composable
private fun CollapsibleUnbondingSectionHeader(
    title: String,
    isExpanded: Boolean,
    toggleTestTag: String,
    onToggle: () -> Unit,
    titleFontSizeSp: Float = 12f
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 40.dp)
            .clip(RoundedCornerShape(6.dp))
            .clickable { onToggle() }
            .padding(vertical = 2.dp)
            .testTag(toggleTestTag),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            color = WhaleGold,
            fontFamily = RobotoMonoFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = titleFontSizeSp.sp,
            softWrap = true,
            modifier = Modifier
                .weight(1f)
                .padding(end = 8.dp)
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(WhaleGold.copy(alpha = 0.14f))
                .border(1.dp, WhaleGold.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
                .padding(horizontal = 7.dp, vertical = 4.dp)
        ) {
            Text(
                text = if (isExpanded) "HIDE" else "SHOW",
                color = WhaleGold,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.Black,
                fontSize = 10.5.sp
            )
            Icon(
                imageVector = if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                contentDescription = if (isExpanded) "Collapse unbonding countdowns" else "Expand unbonding countdowns",
                tint = WhaleGold,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CollapsedUnbondingSummaryCard(
    totalAmountMl: Double,
    lockCount: Int,
    allMatured: Boolean,
    nextStatusLine: String,
    spotPriceUsd: Double = 0.0,
    hideBalances: Boolean = false,
    summaryTestTag: String,
    onExpand: () -> Unit
) {
    val accentColor = if (allMatured) MintlayerGreen else WhaleGold
    val countLabel = "$lockCount lock${if (lockCount == 1) "" else "s"}"
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(accentColor.copy(alpha = 0.11f))
            .border(1.dp, accentColor.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
            .clickable { onExpand() }
            .padding(horizontal = 10.dp, vertical = 8.dp)
            .testTag(summaryTestTag),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 6.dp)
            ) {
                Icon(
                    imageVector = if (allMatured) Icons.Default.Verified else Icons.Default.LockClock,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(15.dp)
                )
                Text(
                    text = if (hideBalances) {
                        "•••• ML • $countLabel"
                    } else {
                        "${String.format(Locale.US, "%,.2f", totalAmountMl)} ML • $countLabel"
                    },
                    color = TextPrimary,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.5.sp,
                    softWrap = true
                )
            }
            if (spotPriceUsd > 0.0) {
                Text(
                    text = if (hideBalances) {
                        "$••••"
                    } else {
                        "$${String.format(Locale.US, "%,.2f", totalAmountMl * spotPriceUsd)}"
                    },
                    color = TextSecondary,
                    fontFamily = RobotoMonoFontFamily,
                    fontSize = 11.5.sp
                )
            }
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = nextStatusLine,
                color = accentColor,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp
            )
            Text(
                text = "Tap to expand",
                color = TextMuted,
                fontFamily = RobotoMonoFontFamily,
                fontSize = 10.5.sp
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun UnbondingLocksCountdownSection(
    unbondingLocks: List<WalletUnbondingLockPosition>,
    poolNamesById: Map<String, String> = emptyMap(),
    spotPriceUsd: Double = 0.0,
    hideBalances: Boolean = false,
    headerTitle: String? = null,
    onInspectTxId: ((String) -> Unit)? = null,
    currentChainHeight: Long = 0L,
    observedBlockTimeSec: Double = 120.0,
    initialExpanded: Boolean? = null,
    autoCollapseThreshold: Int = UNBONDING_AUTO_COLLAPSE_THRESHOLD,
    modifier: Modifier = Modifier
) {
    val eligibleLocks = remember(unbondingLocks) {
        unbondingLocks.filterEligibleUnbondingLocks()
    }
    if (eligibleLocks.isEmpty()) return
    val effectiveLocks = remember(eligibleLocks, currentChainHeight) {
        if (currentChainHeight > 0L) {
            eligibleLocks.map { it.withLiveChainHeight(currentChainHeight) }
        } else {
            eligibleLocks
        }
    }
    val safeBlockSec = if (observedBlockTimeSec.isFinite() && observedBlockTimeSec in 30.0..600.0) {
        observedBlockTimeSec
    } else {
        120.0
    }
    val anchorKey = remember(effectiveLocks) {
        effectiveLocks.joinToString("|") {
            "${it.sourceTxId}:${it.outputIndex}:${it.lockType.name}:${it.lockValue}:${it.remainingBlocksEstimate}:${it.fundingBlockTimestampSec}:${it.isPendingMempool}"
        }
    }
    var tickerEnabled by remember { mutableStateOf(effectiveLocks.any { !it.isMatured() }) }
    val liveNowMs = rememberLiveTickerNowMs(intervalMs = 30_000L, enabled = tickerEnabled)
    val hasActive = effectiveLocks.any { !it.isMatured(liveNowMs) }
    if (tickerEnabled != hasActive) {
        SideEffect { tickerEnabled = hasActive }
    }
    val anchorMs = remember(anchorKey) { liveNowMs }
    val elapsedSinceAnchorSec = ((liveNowMs - anchorMs) / 1000L).coerceAtLeast(0L)
    val sortedLocks = effectiveLocks.sortedWith(
        compareBy<WalletUnbondingLockPosition> { it.isMatured(liveNowMs) }
            .thenBy { it.isPendingMempool }
            .thenBy {
                it.remainingSecondsEstimate(
                    nowMs = liveNowMs,
                    blockTimeSec = safeBlockSec,
                    elapsedSinceAnchorSec = elapsedSinceAnchorSec
                ) ?: Long.MAX_VALUE
            }
            .thenByDescending { it.amountAtoms }
    )
    val defaultExpanded = initialExpanded ?: (sortedLocks.size <= autoCollapseThreshold)
    var userExpandedOverride by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val isExpanded = userExpandedOverride ?: defaultExpanded

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("unbonding_locks_countdown_section"),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        CollapsibleUnbondingSectionHeader(
            title = headerTitle ?: "UNBONDING • LOCK PERIOD (${sortedLocks.size})",
            isExpanded = isExpanded,
            toggleTestTag = "unbonding_locks_toggle_btn",
            onToggle = { userExpandedOverride = !isExpanded }
        )
        if (!isExpanded) {
            val maturedCount = sortedLocks.count { it.isMatured(liveNowMs) }
            val nextActive = sortedLocks.firstOrNull { !it.isMatured(liveNowMs) }
            val totalAmountMl = sortedLocks.sumOf { it.amountMl }
            val nextStatusLine = when {
                nextActive == null -> "$maturedCount ready to spend"
                else -> {
                    val etaShort = nextActive.formattedEtaShort(
                        nowMs = liveNowMs,
                        blockTimeSec = safeBlockSec,
                        elapsedSinceAnchorSec = elapsedSinceAnchorSec
                    )
                    val remSec = nextActive.remainingSecondsEstimate(
                        nowMs = liveNowMs,
                        blockTimeSec = safeBlockSec,
                        elapsedSinceAnchorSec = elapsedSinceAnchorSec
                    )
                    val nextLabel = when {
                        nextActive.isPendingMempool -> "Next: MEMPOOL • $etaShort"
                        remSec != null && remSec > 0L -> "Next unlock: $etaShort left"
                        else -> "Next unlock: $etaShort"
                    }
                    val blocksSuffix = nextActive.remainingBlocksEstimate
                        ?.takeIf { !nextActive.isPendingMempool && it > 0L }
                        ?.let { " (${String.format(Locale.US, "%,d", it)} ${if (it == 1L) "blk" else "blks"})" }
                        .orEmpty()
                    if (maturedCount > 0) {
                        "$maturedCount ready • $nextLabel$blocksSuffix"
                    } else {
                        "$nextLabel$blocksSuffix"
                    }
                }
            }
            CollapsedUnbondingSummaryCard(
                totalAmountMl = totalAmountMl,
                lockCount = sortedLocks.size,
                allMatured = maturedCount == sortedLocks.size,
                nextStatusLine = nextStatusLine,
                spotPriceUsd = spotPriceUsd,
                hideBalances = hideBalances,
                summaryTestTag = "unbonding_locks_collapsed_summary",
                onExpand = { userExpandedOverride = true }
            )
        } else {
            sortedLocks.forEach { lock ->
                val poolName = lock.originPoolId
                    .takeIf { it.isNotBlank() }
                    ?.let { poolNamesById[it.trim().lowercase(Locale.US)] }
                UnbondingLockCountdownRowCard(
                    lock = lock,
                    poolName = poolName,
                    spotPriceUsd = spotPriceUsd,
                    hideBalances = hideBalances,
                    nowMs = liveNowMs,
                    elapsedSinceAnchorSec = elapsedSinceAnchorSec,
                    onInspectTxId = onInspectTxId,
                    currentChainHeight = currentChainHeight,
                    observedBlockTimeSec = safeBlockSec,
                    anchorMs = anchorMs
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun UnbondingLockCountdownRowCard(
    lock: WalletUnbondingLockPosition,
    poolName: String? = null,
    spotPriceUsd: Double = 0.0,
    hideBalances: Boolean = false,
    nowMs: Long = System.currentTimeMillis(),
    elapsedSinceAnchorSec: Long = 0L,
    onInspectTxId: ((String) -> Unit)? = null,
    currentChainHeight: Long = 0L,
    observedBlockTimeSec: Double = 120.0,
    anchorMs: Long? = null,
    modifier: Modifier = Modifier
) {
    val bech32mMode = LocalBech32mDisplayMode.current
    val effectiveLock = remember(lock, currentChainHeight) {
        if (currentChainHeight > 0L) lock.withLiveChainHeight(currentChainHeight) else lock
    }
    val safeBlockSec = if (observedBlockTimeSec.isFinite() && observedBlockTimeSec in 30.0..600.0) {
        observedBlockTimeSec
    } else {
        120.0
    }
    val matured = effectiveLock.isMatured(nowMs)
    val accentColor = when {
        matured -> MintlayerGreen
        effectiveLock.originKind == UnbondingLockOriginKind.POOL_DECOMMISSION -> FieryRed
        else -> WhaleGold
    }
    val progress = effectiveLock.progressFraction(nowMs)
    val remSec = effectiveLock.remainingSecondsEstimate(
        nowMs = nowMs,
        blockTimeSec = safeBlockSec,
        elapsedSinceAnchorSec = elapsedSinceAnchorSec
    )
    val etaShort = effectiveLock.formattedEtaShort(
        nowMs = nowMs,
        blockTimeSec = safeBlockSec,
        elapsedSinceAnchorSec = elapsedSinceAnchorSec
    )
    val unlockHeight = effectiveLock.unlockBlockHeight
    val unlockDate = effectiveLock.estimatedUnlockDateLabel(
        nowMs = nowMs,
        blockTimeSec = safeBlockSec,
        elapsedSinceAnchorSec = elapsedSinceAnchorSec,
        anchorMs = anchorMs
    )
    val canTapTx = onInspectTxId != null && effectiveLock.sourceTxId.trim().length == 64

    val rowModifier = modifier
        .fillMaxWidth()
        .clip(RoundedCornerShape(8.dp))
        .background(accentColor.copy(alpha = 0.11f))
        .border(1.dp, accentColor.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
        .let { base ->
            if (canTapTx) base.clickable { onInspectTxId!!.invoke(effectiveLock.sourceTxId) } else base
        }
        .padding(horizontal = 10.dp, vertical = 8.dp)
        .testTag("unbonding_lock_countdown_badge_${effectiveLock.sourceTxId}_${effectiveLock.outputIndex}")

    Column(
        modifier = rowModifier,
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
                modifier = Modifier.weight(1f).padding(end = 6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(accentColor.copy(alpha = 0.2f))
                        .border(1.dp, accentColor.copy(alpha = 0.65f), RoundedCornerShape(4.dp))
                        .padding(horizontal = 5.dp, vertical = 1.dp)
                ) {
                    Text(
                        text = if (matured) "MATURED" else effectiveLock.originKind.badgeLabel,
                        color = accentColor,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Black,
                        fontSize = 10.sp
                    )
                }
                if (!poolName.isNullOrBlank()) {
                    Text(
                        text = poolName,
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.5.sp,
                        softWrap = true
                    )
                } else if (effectiveLock.originDelegationId.isNotBlank()) {
                    Text(
                        text = formatBech32mIdentifier(effectiveLock.originDelegationId, bech32mMode),
                        color = NeonCyan,
                        fontFamily = RobotoMonoFontFamily,
                        fontSize = 10.5.sp
                    )
                } else if (effectiveLock.originPoolId.isNotBlank()) {
                    Text(
                        text = formatBech32mIdentifier(effectiveLock.originPoolId, bech32mMode),
                        color = NeonCyan,
                        fontFamily = RobotoMonoFontFamily,
                        fontSize = 10.5.sp
                    )
                }
            }
            Text(
                text = when {
                    matured -> "READY TO SPEND"
                    effectiveLock.isPendingMempool -> "MEMPOOL • $etaShort"
                    remSec != null && remSec > 0L -> "$etaShort left"
                    else -> etaShort
                },
                color = accentColor,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.Black,
                fontSize = 11.5.sp
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f).padding(end = 6.dp)
            ) {
                Icon(
                    imageVector = if (matured) Icons.Default.Verified else Icons.Default.LockClock,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(16.dp)
                )
                Column {
                    val statusSuffix = if (matured) "Matured" else "Unbonding"
                    Text(
                        text = if (hideBalances) {
                            "•••• ML $statusSuffix"
                        } else {
                            "${String.format(Locale.US, "%,.4f", effectiveLock.amountMl)} ML $statusSuffix"
                        },
                        color = TextPrimary,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    )
                    Text(
                        text = effectiveLock.countdownLabel(
                            nowMs = nowMs,
                            blockTimeSec = safeBlockSec,
                            elapsedSinceAnchorSec = elapsedSinceAnchorSec
                        ),
                        color = accentColor,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.5.sp
                    )
                }
            }
            if (spotPriceUsd > 0.0) {
                Text(
                    text = if (hideBalances) "$••••" else "$${String.format(Locale.US, "%,.2f", effectiveLock.amountMl * spotPriceUsd)}",
                    color = TextSecondary,
                    fontFamily = RobotoMonoFontFamily,
                    fontSize = 12.sp
                )
            }
        }

        if (progress != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(ObsidianBackground)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress.coerceIn(0.02f, 1f))
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(3.dp))
                        .background(accentColor)
                )
            }
        }

        val footerLeft = buildString {
            val total = effectiveLock.totalLockBlocks
            val rem = effectiveLock.remainingBlocksEstimate
            if (total != null && rem != null) {
                append("${String.format(Locale.US, "%,d", rem)} of ${String.format(Locale.US, "%,d", total)} blks left")
            }
            if (progress != null) {
                if (isNotEmpty()) append(" • ")
                append("${String.format(Locale.US, "%.1f", progress * 100f)}%")
            }
        }
        val footerRight = buildString {
            if (unlockHeight != null) {
                append("Unlock #${String.format(Locale.US, "%,d", unlockHeight)}")
            }
            if (!unlockDate.isNullOrBlank()) {
                if (isNotEmpty()) append(" • ")
                append(unlockDate)
            }
        }
        if (footerLeft.isNotBlank() || footerRight.isNotBlank()) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                if (footerLeft.isNotBlank()) {
                    Text(
                        text = footerLeft,
                        color = TextSecondary,
                        fontFamily = RobotoMonoFontFamily,
                        fontSize = 10.5.sp
                    )
                }
                if (footerRight.isNotBlank()) {
                    Text(
                        text = footerRight,
                        color = TextMuted,
                        fontFamily = RobotoMonoFontFamily,
                        fontSize = 10.5.sp
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PoolOpsPoolUnbondingStrip(
    pool: PoolOpsPoolSnapshot,
    currentChainHeight: Long = 0L,
    observedBlockTimeSec: Double = 120.0,
    nowMs: Long = System.currentTimeMillis(),
    elapsedSinceAnchorSec: Long = 0L,
    anchorMs: Long? = null,
    modifier: Modifier = Modifier
) {
    val effectivePool = remember(pool, currentChainHeight) {
        if (currentChainHeight > 0L) pool.withLiveChainHeight(currentChainHeight) else pool
    }
    if (!effectivePool.isUnbonding) return
    val safeBlockSec = if (observedBlockTimeSec.isFinite() && observedBlockTimeSec in 30.0..600.0) {
        observedBlockTimeSec
    } else {
        120.0
    }
    val remBlocks = effectivePool.unbondingBlocksRemaining.coerceAtLeast(0L)
    val totalBlocks = effectivePool.unbondingTotalBlocks.coerceAtLeast(1L)
    val rawEtaSec = when {
        remBlocks > 0L -> (remBlocks * safeBlockSec).toLong()
        effectivePool.unbondingEtaSeconds > 0L -> effectivePool.unbondingEtaSeconds
        else -> 0L
    }
    val clampedElapsed = elapsedSinceAnchorSec.coerceIn(0L, (safeBlockSec.toLong() - 1L).coerceAtLeast(0L))
    val etaSec = if (remBlocks == 0L) 0L else (rawEtaSec - clampedElapsed).coerceAtLeast(1L)
    val progress = effectivePool.unbondingProgressFraction
    val etaShort = formatUnbondingEtaDuration(etaSec)
    val unlockDate = when {
        remBlocks == 0L -> null
        anchorMs != null -> formatEstimatedUnlockDate(rawEtaSec, anchorMs)
        else -> formatEstimatedUnlockDate(etaSec, nowMs)
    }
    val accent = if (remBlocks == 0L) MintlayerGreen else FieryRed

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(7.dp))
            .background(accent.copy(alpha = 0.11f))
            .border(1.dp, accent.copy(alpha = 0.55f), RoundedCornerShape(7.dp))
            .padding(8.dp)
            .testTag("poolops_pool_unbonding_countdown_${effectivePool.poolId}"),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.LockClock,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = "POOL UNBONDING COUNTDOWN",
                    color = accent,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Black,
                    fontSize = 10.5.sp
                )
            }
            Text(
                text = if (remBlocks == 0L) "MATURED" else "$etaShort left",
                color = accent,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.Black,
                fontSize = 11.sp
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(5.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(ObsidianBackground)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(progress.coerceIn(0.02f, 1f))
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(3.dp))
                    .background(accent)
            )
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = "${String.format(Locale.US, "%,d", remBlocks)} of ${String.format(Locale.US, "%,d", totalBlocks)} blks left (${String.format(Locale.US, "%.1f", progress * 100f)}%)",
                color = TextSecondary,
                fontFamily = RobotoMonoFontFamily,
                fontSize = 10.5.sp
            )
            val rightText = buildString {
                effectivePool.unbondingUnlockHeight?.let { append("Unlock #${String.format(Locale.US, "%,d", it)}") }
                if (!unlockDate.isNullOrBlank()) {
                    if (isNotEmpty()) append(" • ")
                    append(unlockDate)
                }
            }
            if (rightText.isNotBlank()) {
                Text(
                    text = rightText,
                    color = TextMuted,
                    fontFamily = RobotoMonoFontFamily,
                    fontSize = 10.5.sp
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PoolOpsUnbondingDelegationCard(
    lock: PoolOpsUnbondingDelegationSnapshot,
    hideBalances: Boolean = false,
    currentChainHeight: Long = 0L,
    observedBlockTimeSec: Double = 120.0,
    nowMs: Long = System.currentTimeMillis(),
    elapsedSinceAnchorSec: Long = 0L,
    anchorMs: Long? = null,
    modifier: Modifier = Modifier
) {
    val bech32mMode = LocalBech32mDisplayMode.current
    val effectiveLock = remember(lock, currentChainHeight) {
        if (currentChainHeight > 0L) lock.withLiveChainHeight(currentChainHeight) else lock
    }
    val safeBlockSec = if (observedBlockTimeSec.isFinite() && observedBlockTimeSec in 30.0..600.0) {
        observedBlockTimeSec
    } else {
        120.0
    }
    val matured = effectiveLock.isMatured
    val isPoolDecomm = effectiveLock.kind.equals("pool_decommission", ignoreCase = true)
    val accent = when {
        matured -> MintlayerGreen
        isPoolDecomm -> FieryRed
        else -> WhaleGold
    }
    val remBlocks = effectiveLock.blocksRemaining.coerceAtLeast(0L)
    val totalBlocks = effectiveLock.totalBlocks.coerceAtLeast(1L)
    val rawEtaSec = when {
        matured -> 0L
        effectiveLock.pendingMempool -> ((if (remBlocks > 0L) remBlocks else totalBlocks) * safeBlockSec).toLong()
        remBlocks > 0L -> (remBlocks * safeBlockSec).toLong()
        effectiveLock.etaSeconds > 0L -> effectiveLock.etaSeconds
        else -> 0L
    }
    val clampedElapsed = if (effectiveLock.pendingMempool) {
        0L
    } else {
        elapsedSinceAnchorSec.coerceIn(0L, (safeBlockSec.toLong() - 1L).coerceAtLeast(0L))
    }
    val etaSec = if (matured) 0L else (rawEtaSec - clampedElapsed).coerceAtLeast(1L)
    val progress = effectiveLock.progressFraction
    val etaShort = formatUnbondingEtaDuration(etaSec)
    val unlockDate = when {
        effectiveLock.pendingMempool || matured -> null
        anchorMs != null -> formatEstimatedUnlockDate(rawEtaSec, anchorMs)
        else -> formatEstimatedUnlockDate(etaSec, nowMs)
    }
    val badgeText = when {
        matured -> "MATURED"
        isPoolDecomm -> "POOL UNBONDING"
        effectiveLock.kind.equals("delegation_unstake", ignoreCase = true) -> "DELEGATION UNSTAKING"
        else -> "DELEGATION HARVEST LOCK"
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(ObsidianBackground)
            .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
            .padding(9.dp)
            .testTag("poolops_delegation_unbonding_countdown_${effectiveLock.id}"),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
                modifier = Modifier.weight(1f).padding(end = 6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(accent.copy(alpha = 0.16f))
                        .border(1.dp, accent.copy(alpha = 0.6f), RoundedCornerShape(4.dp))
                        .padding(horizontal = 5.dp, vertical = 1.dp)
                ) {
                    Text(
                        text = badgeText,
                        color = accent,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Black,
                        fontSize = 10.sp
                    )
                }
                Text(
                    text = effectiveLock.poolLabel.ifBlank { formatBech32mIdentifier(effectiveLock.poolId, bech32mMode) },
                    color = TextPrimary,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.5.sp
                )
            }
            Text(
                text = when {
                    matured -> "SPENDABLE"
                    effectiveLock.pendingMempool -> "MEMPOOL • $etaShort"
                    else -> "$etaShort left"
                },
                color = accent,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.Black,
                fontSize = 11.sp
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (hideBalances) "•••• ML" else "${String.format(Locale.US, "%,.2f", effectiveLock.amountMl)} ML",
                color = TextPrimary,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 12.5.sp
            )
            if (effectiveLock.delegationId.isNotBlank()) {
                Text(
                    text = formatBech32mIdentifier(effectiveLock.delegationId, bech32mMode),
                    color = NeonCyan,
                    fontFamily = RobotoMonoFontFamily,
                    fontSize = 10.5.sp
                )
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(5.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(BorderSubtle.copy(alpha = 0.45f))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(progress.coerceIn(0.02f, 1f))
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(3.dp))
                    .background(accent)
            )
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = if (effectiveLock.pendingMempool) {
                    "Awaiting block confirmation (${String.format(Locale.US, "%,d", totalBlocks)} blks)"
                } else {
                    "${String.format(Locale.US, "%,d", remBlocks)} of ${String.format(Locale.US, "%,d", totalBlocks)} blks left (${String.format(Locale.US, "%.1f", progress * 100f)}%)"
                },
                color = TextSecondary,
                fontFamily = RobotoMonoFontFamily,
                fontSize = 10.5.sp
            )
            val rightText = buildString {
                if (!effectiveLock.pendingMempool && effectiveLock.unlockHeight != null) {
                    append("Unlock #${String.format(Locale.US, "%,d", effectiveLock.unlockHeight)}")
                }
                if (!unlockDate.isNullOrBlank()) {
                    if (isNotEmpty()) append(" • ")
                    append(unlockDate)
                }
            }
            if (rightText.isNotBlank()) {
                Text(
                    text = rightText,
                    color = TextMuted,
                    fontFamily = RobotoMonoFontFamily,
                    fontSize = 10.5.sp
                )
            }
        }
    }
}

@Composable
fun PoolOpsUnbondingDelegationsSection(
    unbondingDelegations: List<PoolOpsUnbondingDelegationSnapshot>,
    hideBalances: Boolean = false,
    currentChainHeight: Long = 0L,
    observedBlockTimeSec: Double = 120.0,
    nowMs: Long = System.currentTimeMillis(),
    elapsedSinceAnchorSec: Long = 0L,
    anchorMs: Long? = null,
    initialExpanded: Boolean? = null,
    autoCollapseThreshold: Int = UNBONDING_AUTO_COLLAPSE_THRESHOLD,
    modifier: Modifier = Modifier
) {
    if (unbondingDelegations.isEmpty()) return
    val safeBlockSec = if (observedBlockTimeSec.isFinite() && observedBlockTimeSec in 30.0..600.0) {
        observedBlockTimeSec
    } else {
        120.0
    }
    val effectiveLocks = remember(unbondingDelegations, currentChainHeight) {
        if (currentChainHeight > 0L) {
            unbondingDelegations.map { it.withLiveChainHeight(currentChainHeight) }
        } else {
            unbondingDelegations
        }
    }
    val defaultExpanded = initialExpanded ?: (effectiveLocks.size <= autoCollapseThreshold)
    var userExpandedOverride by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val isExpanded = userExpandedOverride ?: defaultExpanded

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("poolops_unbonding_delegations_section"),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        CollapsibleUnbondingSectionHeader(
            title = "UNBONDING DELEGATIONS (${effectiveLocks.size})",
            isExpanded = isExpanded,
            toggleTestTag = "poolops_unbonding_delegations_toggle_btn",
            onToggle = { userExpandedOverride = !isExpanded },
            titleFontSizeSp = 11.5f
        )
        if (!isExpanded) {
            val maturedCount = effectiveLocks.count { it.isMatured }
            val nextActive = effectiveLocks
                .filter { !it.isMatured }
                .minWithOrNull(
                    compareBy<PoolOpsUnbondingDelegationSnapshot> { it.pendingMempool }
                        .thenBy { lock ->
                            val remBlocks = lock.blocksRemaining.coerceAtLeast(0L)
                            when {
                                lock.pendingMempool -> ((if (remBlocks > 0L) remBlocks else lock.totalBlocks.coerceAtLeast(1L)) * safeBlockSec).toLong()
                                remBlocks > 0L -> (remBlocks * safeBlockSec).toLong()
                                lock.etaSeconds > 0L -> lock.etaSeconds
                                else -> Long.MAX_VALUE
                            }
                        }
                        .thenByDescending { it.amountMl }
                )
            val totalAmountMl = effectiveLocks.sumOf { it.amountMl }
            val nextStatusLine = when {
                nextActive == null -> "$maturedCount spendable"
                else -> {
                    val remBlocks = nextActive.blocksRemaining.coerceAtLeast(0L)
                    val totalBlocks = nextActive.totalBlocks.coerceAtLeast(1L)
                    val rawEtaSec = when {
                        nextActive.pendingMempool -> ((if (remBlocks > 0L) remBlocks else totalBlocks) * safeBlockSec).toLong()
                        remBlocks > 0L -> (remBlocks * safeBlockSec).toLong()
                        nextActive.etaSeconds > 0L -> nextActive.etaSeconds
                        else -> 0L
                    }
                    val clampedElapsed = if (nextActive.pendingMempool) {
                        0L
                    } else {
                        elapsedSinceAnchorSec.coerceIn(0L, (safeBlockSec.toLong() - 1L).coerceAtLeast(0L))
                    }
                    val etaSec = (rawEtaSec - clampedElapsed).coerceAtLeast(1L)
                    val etaShort = formatUnbondingEtaDuration(etaSec)
                    val nextLabel = if (nextActive.pendingMempool) {
                        "Next: MEMPOOL • $etaShort"
                    } else {
                        "Next unlock: $etaShort left"
                    }
                    val blocksSuffix = if (!nextActive.pendingMempool && remBlocks > 0L) {
                        " (${String.format(Locale.US, "%,d", remBlocks)} ${if (remBlocks == 1L) "blk" else "blks"})"
                    } else {
                        ""
                    }
                    if (maturedCount > 0) {
                        "$maturedCount ready • $nextLabel$blocksSuffix"
                    } else {
                        "$nextLabel$blocksSuffix"
                    }
                }
            }
            CollapsedUnbondingSummaryCard(
                totalAmountMl = totalAmountMl,
                lockCount = effectiveLocks.size,
                allMatured = maturedCount == effectiveLocks.size,
                nextStatusLine = nextStatusLine,
                hideBalances = hideBalances,
                summaryTestTag = "poolops_unbonding_delegations_collapsed_summary",
                onExpand = { userExpandedOverride = true }
            )
        } else {
            effectiveLocks.forEach { delgLock ->
                PoolOpsUnbondingDelegationCard(
                    lock = delgLock,
                    hideBalances = hideBalances,
                    currentChainHeight = currentChainHeight,
                    observedBlockTimeSec = safeBlockSec,
                    nowMs = nowMs,
                    elapsedSinceAnchorSec = elapsedSinceAnchorSec,
                    anchorMs = anchorMs
                )
            }
        }
    }
}

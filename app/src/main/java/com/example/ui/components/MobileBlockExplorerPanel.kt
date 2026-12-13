package com.example.ui.components

import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.ExchangeFlow
import com.example.ui.dialogs.ExplorerEntityDetailSheet
import com.example.ui.dialogs.TransactionDetailBottomSheet
import com.example.ui.theme.AppThemeFlushCardShape
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.FieryRed
import com.example.ui.theme.MintlayerGreen
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.OnAccentPrimary
import com.example.ui.theme.RobotoMonoFontFamily
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WhaleGold
import com.example.ui.theme.appThemeTactileSurface
import com.example.ui.viewmodel.MintlayerSurveillanceViewModel
import com.example.wallet.ExplorerBlockSummary
import com.example.wallet.ExplorerChainPulse
import com.example.wallet.ExplorerEntityResult
import com.example.wallet.ExplorerQueryKind
import com.example.wallet.MobileBlockExplorerEngine
import java.util.Locale

/**
 * Phase 5 Built-In Mobile-First Mintlayer Block Explorer:
 *  - Universal Bech32m & Hash Search Bar (block #, tx_id, mtc1, mpool1, mdelg1, mmltk1, mordr1)
 *    with one-tap Paste & QR Scan trigger
 *  - Live Chain & Supply Pulse Header (/api/v2/chain/tip + /api/v2/statistics/coin + Mempool count)
 *  - Recent Blocks vs. Live Mempool Feed toggle with tappable rows opening entity/tx detail sheets
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MobileBlockExplorerPanel(
    pulse: ExplorerChainPulse,
    recentBlocks: List<ExplorerBlockSummary>,
    mempoolTxs: List<ExchangeFlow>,
    isLoadingPulse: Boolean,
    isSearchingEntity: Boolean,
    searchError: String?,
    onRefreshExplorer: () -> Unit,
    onSubmitLookup: (String) -> Unit,
    onSelectBlock: (ExplorerBlockSummary) -> Unit,
    onSelectMempoolTxId: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val spacing = currentCardSpacing()
    val liveNowMs = rememberLiveTickerNowMs(5_000L)
    var searchInput by rememberSaveable { mutableStateOf("") }
    var feedMode by rememberSaveable { mutableIntStateOf(0) } // 0: Recent Blocks, 1: Live Mempool
    var pendingQrFilePath by rememberSaveable { mutableStateOf<String?>(null) }

    val qrCameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { captured ->
        val path = pendingQrFilePath
        pendingQrFilePath = null
        val file = path?.let { java.io.File(it) }
        if (captured && file != null) {
            scope.launch {
                val decoded = com.example.poolops.PoolOpsLanDiscovery.decodeQrFromFileAndCleanup(file)
                if (!decoded.isNullOrBlank()) {
                    val clean = decoded.trim().removePrefix("mintlayer:").trim()
                    searchInput = clean
                    val cls = MobileBlockExplorerEngine.classifyQuery(clean)
                    if (cls.isValid) {
                        onSubmitLookup(clean)
                    }
                    Toast.makeText(context, "QR code scanned!", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(
                        context,
                        "Could not read QR code clearly. Hold steady or paste the Bech32m identifier.",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        } else {
            file?.delete()
        }
    }

    val classification = remember(searchInput) {
        MobileBlockExplorerEngine.classifyQuery(searchInput)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 6.dp)
            .testTag("mobile_block_explorer_panel"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // =========================================================================
        // 1. UNIVERSAL BECH32M & HASH SEARCH BAR
        // =========================================================================
        Surface(
            color = SurfaceDark,
            shape = AppThemeFlushCardShape,
            border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.55f)),
            modifier = Modifier
                .fillMaxWidth()
                .appThemeTactileSurface(shape = AppThemeFlushCardShape)
        ) {
            Column(modifier = Modifier.padding(spacing.cardInternalPadding), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        Icon(Icons.Default.Explore, contentDescription = null, tint = NeonCyan, modifier = Modifier.size(20.dp))
                        Text(
                            text = "BLOCK EXPLORER",
                            color = TextPrimary,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Black,
                            fontSize = 15.sp
                        )
                    }
                    IconButton(onClick = onRefreshExplorer, enabled = !isLoadingPulse, modifier = Modifier.size(36.dp).testTag("explorer_refresh_btn")) {
                        if (isLoadingPulse) {
                            CircularProgressIndicator(color = NeonCyan, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                        } else {
                            Icon(Icons.Default.Refresh, contentDescription = "Refresh Explorer", tint = NeonCyan, modifier = Modifier.size(18.dp))
                        }
                    }
                }

                OutlinedTextField(
                    value = searchInput,
                    onValueChange = { searchInput = it },
                    placeholder = {
                        Text(
                            "Block #, tx_id, mtc1, mpool1, mdelg1, mmltk1, mordr1…",
                            color = TextMuted,
                            fontSize = 12.sp
                        )
                    },
                    singleLine = true,
                    textStyle = TextStyle(color = TextPrimary, fontFamily = RobotoMonoFontFamily, fontSize = 13.sp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(
                        onSearch = {
                            if (classification.isValid) onSubmitLookup(searchInput)
                        }
                    ),
                    trailingIcon = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = {
                                    val clipText = safeReadClipboardText(context)
                                    if (!clipText.isNullOrBlank()) {
                                        searchInput = clipText
                                    } else {
                                        Toast.makeText(context, "Clipboard is empty", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                modifier = Modifier.testTag("explorer_paste_btn")
                            ) {
                                Icon(Icons.Default.ContentPaste, contentDescription = "Paste", tint = NeonCyan, modifier = Modifier.size(18.dp))
                            }
                            IconButton(
                                onClick = {
                                    runCatching {
                                        val (file, uri) = com.example.poolops.PoolOpsLanDiscovery.createTempQrCaptureTarget(context)
                                        pendingQrFilePath = file.absolutePath
                                        qrCameraLauncher.launch(uri)
                                    }.onFailure {
                                        Toast.makeText(
                                            context,
                                            "Camera unavailable — paste any Bech32m address, tx_id, or order ID with Paste.",
                                            Toast.LENGTH_LONG
                                        ).show()
                                    }
                                },
                                modifier = Modifier.testTag("explorer_qr_scan_btn")
                            ) {
                                Icon(Icons.Default.QrCodeScanner, contentDescription = "QR Scan", tint = WhaleGold, modifier = Modifier.size(18.dp))
                            }
                        }
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = if (searchInput.isBlank() || classification.isValid) NeonCyan else FieryRed,
                        unfocusedBorderColor = BorderSubtle,
                        focusedContainerColor = ObsidianBackground,
                        unfocusedContainerColor = ObsidianBackground
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("explorer_universal_search_input")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (searchInput.isNotBlank()) {
                        val chipColor = if (classification.isValid) MintlayerGreen else FieryRed
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(chipColor.copy(alpha = 0.16f))
                                .border(1.dp, chipColor, RoundedCornerShape(6.dp))
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                                .testTag("explorer_query_kind_chip")
                        ) {
                            Text(
                                text = "${classification.kind.shortBadge} • ${if (classification.isValid) "VALID" else "CHECK FORMAT"}",
                                color = chipColor,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp
                            )
                        }
                    } else {
                        Text(
                            text = "Supports mtc1 • mpool1 • mdelg1 • mmltk1 • mordr1 • tx • block",
                            color = TextMuted,
                            fontSize = 11.sp
                        )
                    }

                    Button(
                        enabled = classification.isValid && !isSearchingEntity,
                        onClick = { onSubmitLookup(searchInput) },
                        colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = OnAccentPrimary),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 42.dp)
                            .testTag("explorer_lookup_btn")
                    ) {
                        if (isSearchingEntity) {
                            CircularProgressIndicator(color = ObsidianBackground, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                        } else {
                            Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("INSPECT", fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Black, fontSize = 12.sp)
                        }
                    }
                }

                searchError?.let { err ->
                    Text(err, color = FieryRed, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        // =========================================================================
        // 2. CHAIN & SUPPLY PULSE HEADER (Tip, Block Age, Mempool, Post-Nov 1 Supply)
        // =========================================================================
        Surface(
            color = SurfaceDark,
            shape = AppThemeFlushCardShape,
            border = BorderStroke(1.dp, MintlayerGreen.copy(alpha = 0.5f)),
            modifier = Modifier
                .fillMaxWidth()
                .appThemeTactileSurface(shape = AppThemeFlushCardShape)
                .testTag("explorer_chain_pulse_card")
        ) {
            Column(modifier = Modifier.padding(spacing.cardInternalPadding), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("NETWORK & SUPPLY PULSE", color = MintlayerGreen, fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Black, fontSize = 13.sp)
                    ProtocolStatusPill(kind = if (mempoolTxs.isNotEmpty()) ProtocolStatusPillKind.MEMPOOL else ProtocolStatusPillKind.CONFIRMED)
                }

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    PulseTile(
                        label = "CHAIN TIP",
                        value = if (pulse.tipHeight > 0L) "#${String.format(Locale.US, "%,d", pulse.tipHeight)}" else "Syncing…",
                        accent = NeonCyan,
                        modifier = Modifier.testTag("explorer_tip_height_value")
                    )
                    PulseTile(
                        label = "LATEST BLOCK",
                        value = if (pulse.latestBlockTimestampMs > 0L) formatTimeAgo(pulse.latestBlockTimestampMs, liveNowMs) else "—",
                        accent = MintlayerGreen
                    )
                    PulseTile(
                        label = "LIVE MEMPOOL",
                        value = "${mempoolTxs.size.coerceAtLeast(pulse.mempoolPendingCount)} pending",
                        accent = WhaleGold
                    )
                }

                // Post-Nov 1, 2026 Native Circulating vs. Staked Supply Progress Bar
                val stakedPct = pulse.stakedPercentOfCirculating
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "Circulating: ${formatShortMl(pulse.circulatingSupplyMl)} ML",
                            color = TextPrimary,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp
                        )
                        Text(
                            text = "Staked: ${formatShortMl(pulse.stakedSupplyMl)} ML (${String.format(Locale.US, "%.1f%%", stakedPct)})",
                            color = MintlayerGreen,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(7.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(ObsidianBackground)
                    ) {
                        val safePct = if (stakedPct.isFinite()) stakedPct else 0.0
                        val ratio = (safePct / 100.0).toFloat().coerceIn(0.04f, 0.96f)
                        Box(Modifier.weight(ratio).fillMaxHeight().background(MintlayerGreen))
                        Box(Modifier.weight(1f - ratio).fillMaxHeight().background(NeonCyan.copy(alpha = 0.25f)))
                    }
                    if (pulse.burnedSupplyMl > 0.0) {
                        Text(
                            text = "Burned: ${String.format(Locale.US, "%,.0f", pulse.burnedSupplyMl)} ML • Mainnet API v2 Live",
                            color = TextMuted,
                            fontFamily = RobotoMonoFontFamily,
                            fontSize = 11.sp
                        )
                    }
                }
            }
        }

        // =========================================================================
        // 3. BLOCKS & LIVE MEMPOOL FEED
        // =========================================================================
        Surface(
            color = SurfaceDark,
            shape = AppThemeFlushCardShape,
            border = BorderStroke(1.dp, BorderSubtle),
            modifier = Modifier
                .fillMaxWidth()
                .appThemeTactileSurface(shape = AppThemeFlushCardShape)
        ) {
            Column(modifier = Modifier.padding(spacing.cardInternalPadding), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    listOf(
                        Triple(0, "RECENT BLOCKS (${recentBlocks.size})", NeonCyan),
                        Triple(1, "LIVE MEMPOOL (${mempoolTxs.size})", WhaleGold)
                    ).forEach { (idx, label, accent) ->
                        val active = feedMode == idx
                        Surface(
                            color = if (active) accent.copy(alpha = 0.22f) else SurfaceElevated,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, if (active) accent else BorderSubtle),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 44.dp)
                                .clickable { feedMode = idx }
                                .testTag(if (idx == 0) "explorer_mode_blocks" else "explorer_mode_mempool")
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(6.dp)) {
                                Text(
                                    text = label,
                                    color = if (active) accent else TextSecondary,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Black,
                                    fontSize = 12.sp
                                )
                            }
                        }
                    }
                }

                if (feedMode == 0) {
                    if (recentBlocks.isEmpty()) {
                        Text(
                            text = if (isLoadingPulse) "Loading latest Mainnet blocks from /api/v2/block…" else "Tap Refresh to fetch latest Mainnet blocks.",
                            color = TextSecondary,
                            fontSize = 13.sp
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            recentBlocks.forEach { block ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 56.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(SurfaceElevated)
                                        .border(1.dp, BorderSubtle, RoundedCornerShape(10.dp))
                                        .clickable { onSelectBlock(block) }
                                        .padding(horizontal = 10.dp, vertical = 8.dp)
                                        .testTag("explorer_block_row_${block.height}"),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.weight(1f)) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Text(
                                                text = "#${String.format(Locale.US, "%,d", block.height)}",
                                                color = NeonCyan,
                                                fontFamily = RobotoMonoFontFamily,
                                                fontWeight = FontWeight.Black,
                                                fontSize = 14.sp
                                            )
                                            ProtocolStatusPill(kind = ProtocolStatusPillKind.CONFIRMED)
                                        }
                                        Text(
                                            text = "Pool: ${if (block.minerPoolId.isNotBlank()) "${block.minerPoolId.take(16)}…" else "Unknown"} • ${formatTimeAgo(block.timestampMs, liveNowMs)}",
                                            color = TextSecondary,
                                            fontFamily = RobotoMonoFontFamily,
                                            fontSize = 11.sp
                                        )
                                    }
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text(
                                            text = "${block.txCount} tx${if (block.txCount == 1) "" else "s"}",
                                            color = TextPrimary,
                                            fontFamily = RobotoMonoFontFamily,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 13.sp
                                        )
                                        Text(
                                            text = "Fee ${String.format(Locale.US, "%.4f", block.totalFeeMl)} ML",
                                            color = WhaleGold,
                                            fontFamily = RobotoMonoFontFamily,
                                            fontSize = 11.sp
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else {
                    if (mempoolTxs.isEmpty()) {
                        Text(
                            text = "No pending mempool transactions right now. New transactions appear automatically.",
                            color = TextSecondary,
                            fontSize = 13.sp
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            mempoolTxs.take(25).forEach { mTx ->
                                val rawTxId = mTx.txHash.ifBlank { mTx.id }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 56.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(SurfaceElevated)
                                        .border(1.dp, WhaleGold.copy(alpha = 0.65f), RoundedCornerShape(10.dp))
                                        .clickable { onSelectMempoolTxId(rawTxId) }
                                        .padding(horizontal = 10.dp, vertical = 8.dp)
                                        .testTag("explorer_mempool_row_$rawTxId"),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.weight(1f)) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            ProtocolStatusPill(kind = ProtocolStatusPillKind.MEMPOOL)
                                            Text(
                                                text = "${rawTxId.take(14)}…",
                                                color = NeonCyan,
                                                fontFamily = RobotoMonoFontFamily,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 12.sp
                                            )
                                        }
                                        Text(
                                            text = "${mTx.destinationAddress.take(18)}… • ${formatTimeAgo(mTx.timestamp, liveNowMs)}",
                                            color = TextSecondary,
                                            fontFamily = RobotoMonoFontFamily,
                                            fontSize = 11.sp
                                        )
                                    }
                                    Text(
                                        text = "${formatShortMl(mTx.amount)} ML",
                                        color = WhaleGold,
                                        fontFamily = RobotoMonoFontFamily,
                                        fontWeight = FontWeight.Black,
                                        fontSize = 13.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PulseTile(
    label: String,
    value: String,
    accent: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(ObsidianBackground)
            .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Text(label, color = TextMuted, fontFamily = RobotoMonoFontFamily, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
        Text(value, color = accent, fontFamily = RobotoMonoFontFamily, fontSize = 13.sp, fontWeight = FontWeight.Black)
    }
}

/**
 * Stateful host connecting [MobileBlockExplorerPanel], [ExplorerEntityDetailSheet], and
 * the shared Phase 2 [TransactionDetailBottomSheet] inside the Explorer / Radar tab.
 */
@Composable
fun MobileBlockExplorerHost(
    viewModel: MintlayerSurveillanceViewModel,
    modifier: Modifier = Modifier
) {
    val pulse by viewModel.explorerChainPulse.collectAsState()
    val recentBlocks by viewModel.explorerRecentBlocks.collectAsState()
    val mempoolTxs by viewModel.pendingMempoolTxs.collectAsState()
    val isLoadingPulse by viewModel.isLoadingExplorerPulse.collectAsState()
    val isSearching by viewModel.isSearchingExplorerEntity.collectAsState()
    val searchError by viewModel.explorerSearchError.collectAsState()
    val activeEntity by viewModel.inspectedExplorerEntity.collectAsState()
    val inspectedTx by viewModel.inspectedTxDetail.collectAsState()
    val market by viewModel.marketOverview.collectAsState()

    LaunchedEffect(Unit) {
        if (pulse.tipHeight == 0L) {
            viewModel.refreshBlockExplorerNow()
        }
    }

    MobileBlockExplorerPanel(
        pulse = pulse,
        recentBlocks = recentBlocks,
        mempoolTxs = mempoolTxs,
        isLoadingPulse = isLoadingPulse,
        isSearchingEntity = isSearching,
        searchError = searchError,
        onRefreshExplorer = { viewModel.refreshBlockExplorerNow() },
        onSubmitLookup = { query -> viewModel.lookupExplorerEntity(query) },
        onSelectBlock = { block -> viewModel.inspectExplorerBlock(block) },
        onSelectMempoolTxId = { txId -> viewModel.lookupExplorerEntity(txId) },
        modifier = modifier
    )

    activeEntity?.let { entity ->
        ExplorerEntityDetailSheet(
            entity = entity,
            onDismiss = { viewModel.dismissExplorerEntity() },
            onInspectTx = { tx ->
                viewModel.dismissExplorerEntity()
                viewModel.inspectTransactionDetail(tx)
            },
            onLookupQuery = { nextQuery ->
                viewModel.lookupExplorerEntity(nextQuery)
            },
            onOpenWalletTracker = { addr ->
                viewModel.dismissExplorerEntity()
                viewModel.openWalletInLiveTracker(addr)
            }
        )
    }

    if (!LocalGlobalModalsMounted.current) {
        val hideBalances by viewModel.hideBalances.collectAsState()
        inspectedTx?.let { detail ->
            TransactionDetailBottomSheet(
                tx = detail,
                spotPriceUsd = market.price,
                hideBalances = hideBalances,
                onDismiss = { viewModel.dismissInspectedTransactionDetail() },
                onInspectAddress = { addr ->
                    viewModel.dismissInspectedTransactionDetail()
                    viewModel.openWalletInLiveTracker(addr)
                }
            )
        }
    }
}

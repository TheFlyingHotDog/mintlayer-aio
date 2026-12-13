package com.example.ui.dialogs

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.example.ui.components.LocalSecureDialogPolicy
import com.example.ui.components.copySensitiveToClipboardSafe
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.FieryRed
import com.example.ui.theme.MintlayerGreen
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.OnAccentPrimary
import com.example.ui.theme.OnAccentSecondary
import com.example.ui.theme.PurpleAccent
import com.example.ui.theme.RobotoMonoFontFamily
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WhaleGold
import com.example.wallet.ActivityCsvAndPortfolioEngine
import com.example.wallet.BitcoinWalletSnapshot
import com.example.wallet.CsvExportScope
import com.example.wallet.NonCustodialWalletSnapshot
import com.example.wallet.PortfolioDateRange
import com.example.wallet.TransactionDetailRecord
import java.util.Locale

private enum class PortfolioModalTab(val label: String) {
    SUMMARY("PORTFOLIO SUMMARY"),
    EXPORT_CSV("EXPORT CSV")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PortfolioSummaryAndExportDialog(
    accountName: String,
    records: List<TransactionDetailRecord>,
    snapshot: NonCustodialWalletSnapshot?,
    btcSnapshot: BitcoinWalletSnapshot?,
    mlSpotUsd: Double,
    hideBalances: Boolean = false,
    initialTabIsExport: Boolean = false,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var activeTab by rememberSaveable {
        mutableStateOf(if (initialTabIsExport) PortfolioModalTab.EXPORT_CSV else PortfolioModalTab.SUMMARY)
    }
    var selectedRange by rememberSaveable { mutableStateOf(PortfolioDateRange.ALL_TIME) }
    var selectedScope by rememberSaveable { mutableStateOf(CsvExportScope.ALL) }

    val summary = remember(records, snapshot, btcSnapshot, mlSpotUsd, selectedRange) {
        ActivityCsvAndPortfolioEngine.computePortfolioSummary(
            records = records,
            snapshot = snapshot,
            btcSnapshot = btcSnapshot,
            mlSpotUsd = mlSpotUsd,
            dateRange = selectedRange
        )
    }
    val exportRecords = remember(records, selectedRange, selectedScope) {
        ActivityCsvAndPortfolioEngine.filterRecords(records, selectedRange, selectedScope)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(securePolicy = LocalSecureDialogPolicy.current),
        containerColor = SurfaceDark,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = if (activeTab == PortfolioModalTab.SUMMARY) Icons.Default.BarChart else Icons.Default.Download,
                        contentDescription = null,
                        tint = if (activeTab == PortfolioModalTab.SUMMARY) NeonCyan else MintlayerGreen,
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text(
                            text = "PORTFOLIO & CSV EXPORT",
                            color = TextPrimary,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Black,
                            fontSize = 15.sp
                        )
                        Text(
                            text = accountName,
                            color = TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    PortfolioModalTab.entries.forEach { tab ->
                        val active = activeTab == tab
                        val accent = if (tab == PortfolioModalTab.SUMMARY) NeonCyan else MintlayerGreen
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 36.dp)
                                .clip(RoundedCornerShape(7.dp))
                                .background(if (active) accent else ObsidianBackground)
                                .border(1.dp, if (active) accent else BorderSubtle, RoundedCornerShape(7.dp))
                                .clickable { activeTab = tab }
                                .padding(horizontal = 6.dp, vertical = 6.dp)
                                .testTag("portfolio_modal_tab_${tab.name.lowercase()}")
                        ) {
                            Text(
                                text = tab.label,
                                color = if (active) OnAccentPrimary else TextSecondary,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Black,
                                fontSize = 11.5.sp,
                                maxLines = Int.MAX_VALUE
                            )
                        }
                    }
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState())
                    .testTag("portfolio_summary_export_body"),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Date Range Selector (shared across Summary & CSV Export)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "DATE RANGE",
                        color = TextSecondary,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        PortfolioDateRange.entries.forEach { range ->
                            val selected = selectedRange == range
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 34.dp)
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(if (selected) NeonCyan.copy(alpha = 0.22f) else SurfaceElevated)
                                    .border(1.dp, if (selected) NeonCyan else BorderSubtle, RoundedCornerShape(7.dp))
                                    .clickable { selectedRange = range }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                                    .testTag("portfolio_range_${range.name}")
                            ) {
                                Text(
                                    text = range.shortLabel,
                                    color = if (selected) NeonCyan else TextSecondary,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = if (selected) FontWeight.Black else FontWeight.SemiBold,
                                    fontSize = 11.5.sp
                                )
                            }
                        }
                    }
                }

                if (activeTab == PortfolioModalTab.SUMMARY) {
                    // Allocation Overview Card
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(ObsidianBackground)
                            .border(1.dp, MintlayerGreen.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = if (hideBalances) "ML ALLOCATION (••••• ML)" else "ML ALLOCATION (${String.format(Locale.US, "%,.2f", summary.totalMlControlled)} ML)",
                            color = MintlayerGreen,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Black,
                            fontSize = 12.sp,
                            softWrap = true
                        )
                        if (summary.estimatedMlUsd > 0.0) {
                            Text(
                                text = if (hideBalances) {
                                    "Estimated Value: $••••• USD • ${summary.activeDelegationCount} Delegation(s) • ${summary.tokenHoldingCount} Token(s)"
                                } else {
                                    "Estimated Value: $${String.format(Locale.US, "%,.2f", summary.estimatedMlUsd)} USD • ${summary.activeDelegationCount} Delegation(s) • ${summary.tokenHoldingCount} Token(s)"
                                },
                                color = TextSecondary,
                                fontSize = 11.5.sp,
                                softWrap = true
                            )
                        }
                        // Horizontal Stacked Allocation Bar
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(10.dp)
                                .clip(RoundedCornerShape(5.dp))
                                .background(SurfaceElevated)
                        ) {
                            if (summary.spendableFraction > 0f) {
                                Box(
                                    modifier = Modifier
                                        .weight(summary.spendableFraction.coerceAtLeast(0.02f))
                                        .fillMaxHeight()
                                        .background(MintlayerGreen)
                                )
                            }
                            if (summary.stakedFraction > 0f) {
                                Box(
                                    modifier = Modifier
                                        .weight(summary.stakedFraction.coerceAtLeast(0.02f))
                                        .fillMaxHeight()
                                        .background(NeonCyan)
                                )
                            }
                            if (summary.unbondingFraction > 0f) {
                                Box(
                                    modifier = Modifier
                                        .weight(summary.unbondingFraction.coerceAtLeast(0.02f))
                                        .fillMaxHeight()
                                        .background(WhaleGold)
                                )
                            }
                            if (summary.dexLockedFraction > 0f) {
                                Box(
                                    modifier = Modifier
                                        .weight(summary.dexLockedFraction.coerceAtLeast(0.02f))
                                        .fillMaxHeight()
                                        .background(PurpleAccent)
                                )
                            }
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            AllocationLegendDot("Spendable", summary.spendableMl, MintlayerGreen, hideBalances)
                            AllocationLegendDot("Staked", summary.stakedMl, NeonCyan, hideBalances)
                            AllocationLegendDot("Unbonding", summary.unbondingMl, WhaleGold, hideBalances)
                            AllocationLegendDot("Orders", summary.dexLockedMl, PurpleAccent, hideBalances)
                        }
                    }

                    // 2-Column Stacked Mintlayer Flow Summary (Zero Clipping)
                    Text(
                        text = "MINTLAYER ACTIVITY (${selectedRange.displayName.uppercase(Locale.US)})",
                        color = TextSecondary,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        SummaryMetricTile(
                            label = "ML RECEIVED",
                            value = if (hideBalances) "+•••• ML" else "+${String.format(Locale.US, "%,.2f", summary.mlInflow)} ML",
                            accent = MintlayerGreen,
                            modifier = Modifier.weight(1f)
                        )
                        SummaryMetricTile(
                            label = "ML SENT",
                            value = if (hideBalances) "-•••• ML" else "-${String.format(Locale.US, "%,.2f", summary.mlOutflow)} ML",
                            accent = FieryRed,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        SummaryMetricTile(
                            label = "NET ML FLOW",
                            value = if (hideBalances) "•••• ML" else "${if (summary.mlNetFlow >= 0.0) "+" else ""}${String.format(Locale.US, "%,.2f", summary.mlNetFlow)} ML",
                            accent = if (summary.mlNetFlow >= 0.0) NeonCyan else FieryRed,
                            modifier = Modifier.weight(1f)
                        )
                        SummaryMetricTile(
                            label = "ML FEES PAID",
                            value = if (hideBalances) "•••• ML" else "${String.format(Locale.US, "%,.4f", summary.mlTotalFees)} ML",
                            accent = WhaleGold,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    // 2-Column Stacked Bitcoin & Activity Count Summary
                    Text(
                        text = "BITCOIN & ACTIVITY BREAKDOWN",
                        color = TextSecondary,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        SummaryMetricTile(
                            label = "BTC RECEIVED / SENT",
                            value = if (hideBalances) "+•••• / -••••" else "+${String.format(Locale.US, "%.5f", summary.btcInflow)} / -${String.format(Locale.US, "%.5f", summary.btcOutflow)}",
                            accent = WhaleGold,
                            modifier = Modifier.weight(1f)
                        )
                        SummaryMetricTile(
                            label = "BTC FEES PAID",
                            value = if (hideBalances) "•••• BTC" else "${String.format(Locale.US, "%.6f", summary.btcTotalFees)} BTC",
                            accent = NeonCyan,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        SummaryMetricTile(
                            label = "TRANSACTIONS",
                            value = "${summary.totalTxCount} (${summary.mintlayerTxCount} ML • ${summary.bitcoinTxCount} BTC)",
                            accent = TextPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        SummaryMetricTile(
                            label = "STAKING / TRADES",
                            value = "${summary.stakingTxCount} Stake • ${summary.tradeSwapBridgeCount} Trade",
                            accent = PurpleAccent,
                            modifier = Modifier.weight(1f)
                        )
                    }
                } else {
                    // EXPORT CSV TAB
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "EXPORT SCOPE",
                            color = TextSecondary,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp
                        )
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            CsvExportScope.entries.forEach { scope ->
                                val selected = selectedScope == scope
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 34.dp)
                                        .clip(RoundedCornerShape(7.dp))
                                        .background(if (selected) MintlayerGreen.copy(alpha = 0.22f) else SurfaceElevated)
                                        .border(1.dp, if (selected) MintlayerGreen else BorderSubtle, RoundedCornerShape(7.dp))
                                        .clickable { selectedScope = scope }
                                        .padding(horizontal = 10.dp, vertical = 6.dp)
                                        .testTag("csv_scope_${scope.name}")
                                ) {
                                    Text(
                                        text = scope.label,
                                        color = if (selected) MintlayerGreen else TextSecondary,
                                        fontFamily = RobotoMonoFontFamily,
                                        fontWeight = if (selected) FontWeight.Black else FontWeight.SemiBold,
                                        fontSize = 11.5.sp
                                    )
                                }
                            }
                        }
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(ObsidianBackground)
                            .border(1.dp, BorderSubtle, RoundedCornerShape(10.dp))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "READY TO EXPORT: ${exportRecords.size} TRANSACTION(S)",
                            color = MintlayerGreen,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Black,
                            fontSize = 12.sp
                        )
                        Text(
                            text = "Includes UTC timestamp, chain (Mintlayer/Bitcoin), confirmation status, action type, signed amount, network fee, token deltas, counterparty, block height, tx ID, staking pool/delegation ID, and order ID.",
                            color = TextSecondary,
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                            softWrap = true
                        )
                    }

                    Button(
                        onClick = {
                            runCatching {
                                val csv = ActivityCsvAndPortfolioEngine.buildActivityCsv(
                                    records = records,
                                    accountName = accountName,
                                    dateRange = selectedRange,
                                    scope = selectedScope
                                )
                                val uri = ActivityCsvAndPortfolioEngine.writeCsvToCacheAndGetUri(
                                    context = context,
                                    csvContent = csv,
                                    accountName = accountName,
                                    dateRange = selectedRange
                                )
                                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/csv"
                                    putExtra(Intent.EXTRA_SUBJECT, "Mintlayer AIO Activity Export (${selectedRange.displayName})")
                                    putExtra(Intent.EXTRA_STREAM, uri)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(
                                    Intent.createChooser(shareIntent, "Share or Save Activity CSV")
                                )
                            }.onFailure { err ->
                                Toast.makeText(
                                    context,
                                    "Export failed: ${err.message ?: "unable to share file"}",
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        },
                        enabled = exportRecords.isNotEmpty(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MintlayerGreen,
                            contentColor = OnAccentSecondary,
                            disabledContainerColor = SurfaceElevated,
                            disabledContentColor = TextMuted
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 46.dp)
                            .testTag("csv_export_share_btn")
                    ) {
                        Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "SHARE / SAVE .CSV FILE",
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Black,
                            fontSize = 12.5.sp
                        )
                    }

                    OutlinedButton(
                        onClick = {
                            val csv = ActivityCsvAndPortfolioEngine.buildActivityCsv(
                                records = records,
                                accountName = accountName,
                                dateRange = selectedRange,
                                scope = selectedScope
                            )
                            val copied = copySensitiveToClipboardSafe(
                                context = context,
                                label = "Mintlayer AIO Activity CSV",
                                secret = csv
                            )
                            Toast.makeText(
                                context,
                                if (copied) {
                                    "Copied ${exportRecords.size} CSV row(s) to clipboard (marked sensitive)"
                                } else {
                                    "CSV too large for clipboard — use SHARE / SAVE .CSV FILE instead."
                                },
                                Toast.LENGTH_LONG
                            ).show()
                        },
                        enabled = exportRecords.isNotEmpty(),
                        border = BorderStroke(1.dp, NeonCyan),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 44.dp)
                            .testTag("csv_export_copy_btn")
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null, tint = NeonCyan, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "COPY CSV TO CLIPBOARD",
                            color = NeonCyan,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", color = TextSecondary, fontWeight = FontWeight.Bold)
            }
        }
    )
}

@Composable
private fun SummaryMetricTile(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(ObsidianBackground)
            .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
            .padding(9.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Text(
            text = label,
            color = TextMuted,
            fontFamily = RobotoMonoFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 11.5.sp,
            softWrap = true
        )
        Text(
            text = value,
            color = accent,
            fontFamily = RobotoMonoFontFamily,
            fontWeight = FontWeight.Black,
            fontSize = 12.sp,
            softWrap = true
        )
    }
}

@Composable
private fun AllocationLegendDot(
    label: String,
    amountMl: Double,
    color: Color,
    hideBalances: Boolean = false
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(color)
        )
        Text(
            text = if (hideBalances) "$label ••••" else "$label ${String.format(Locale.US, "%,.0f", amountMl)}",
            color = TextSecondary,
            fontFamily = RobotoMonoFontFamily,
            fontSize = 11.5.sp
        )
    }
}

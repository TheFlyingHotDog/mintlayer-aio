package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingDown
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.MarketOverview
import com.example.data.model.NotificationPreferences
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
import java.util.Locale

@Composable
fun LivePriceMonitorCard(
    market: MarketOverview,
    activeDexOrdersCount: Int,
    notificationPrefs: NotificationPreferences,
    onRefreshNow: () -> Unit,
    onSavePriceAlert: (enabled: Boolean, highUsd: Double, lowUsd: Double) -> Unit,
    modifier: Modifier = Modifier
) {
    val spacing = currentCardSpacing()
    var showPriceAlertDialog by remember { mutableStateOf(false) }

    val mlPrice = market.price.coerceAtLeast(0.0)
    val mlChange = market.change24h
    val mlPositive = mlChange >= 0.0
    val mlAccent = if (mlPositive) MintlayerGreen else FieryRed

    val btcPrice = market.btcPriceUsd
    val btcChange = market.btcChange24h
    val btcPositive = btcChange >= 0.0
    val mlPerBtc = market.mlPerBtc

    Surface(
        color = SurfaceDark,
        shape = AppThemeFlushCardShape,
        border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.55f)),
        modifier = modifier
            .fillMaxWidth()
            .appThemeTactileSurface(shape = AppThemeFlushCardShape)
            .testTag("live_price_monitor_card")
    ) {
        Column(
            modifier = Modifier.padding(spacing.cardInternalPadding),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Header: Live Price Monitor + Set Price Alert + Refresh
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(MintlayerGreen)
                    )
                    Text(
                        text = "LIVE PRICE MONITOR",
                        color = NeonCyan,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Black,
                        fontSize = 13.sp,
                        softWrap = true
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    val alertActive = notificationPrefs.priceAlertEnabled
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 36.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .background(if (alertActive) WhaleGold.copy(alpha = 0.2f) else SurfaceElevated)
                            .border(1.dp, if (alertActive) WhaleGold else BorderSubtle, RoundedCornerShape(7.dp))
                            .clickable { showPriceAlertDialog = true }
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                            .testTag("price_monitor_alert_btn")
                    ) {
                        Icon(
                            imageVector = if (alertActive) Icons.Default.NotificationsActive else Icons.Default.NotificationsNone,
                            contentDescription = "Set Price Alert",
                            tint = if (alertActive) WhaleGold else TextSecondary,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = if (alertActive) "ALERT ON" else "SET ALERT",
                            color = if (alertActive) WhaleGold else TextSecondary,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.5.sp
                        )
                    }

                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .background(SurfaceElevated)
                            .border(1.dp, NeonCyan.copy(alpha = 0.55f), RoundedCornerShape(7.dp))
                            .clickable { onRefreshNow() }
                            .testTag("price_monitor_refresh_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Refresh live prices",
                            tint = NeonCyan,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }
            }

            // Hero ML / USD Price Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(ObsidianBackground)
                    .border(1.dp, mlAccent.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.weight(1f)) {
                    Text(
                        text = "MINTLAYER (ML / USD)",
                        color = TextSecondary,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp
                    )
                    Text(
                        text = if (mlPrice > 0.0) {
                            "$${String.format(Locale.US, "%.5f", mlPrice)}"
                        } else {
                            "Syncing…"
                        },
                        color = TextPrimary,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Black,
                        fontSize = 24.sp
                    )
                    if (market.marketCapUsd > 0.0) {
                        Text(
                            text = "Market Cap: $${formatCompactUsd(market.marketCapUsd)}",
                            color = TextMuted,
                            fontFamily = RobotoMonoFontFamily,
                            fontSize = 11.sp
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(mlAccent.copy(alpha = 0.18f))
                        .border(1.dp, mlAccent.copy(alpha = 0.65f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 7.dp)
                ) {
                    Icon(
                        imageVector = if (mlPositive) Icons.AutoMirrored.Filled.TrendingUp else Icons.AutoMirrored.Filled.TrendingDown,
                        contentDescription = null,
                        tint = mlAccent,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = String.format(Locale.US, "%+.2f%%", mlChange),
                        color = mlAccent,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Black,
                        fontSize = 13.sp
                    )
                }
            }

            // BTC / USD + ML / BTC Swap Reference Pair (2-Column Stacked, Zero Clipping)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                PriceStatTile(
                    label = "BITCOIN (BTC / USD)",
                    value = if (btcPrice > 0.0) {
                        "$${String.format(Locale.US, "%,.0f", btcPrice)}"
                    } else {
                        "Syncing…"
                    },
                    subtext = if (btcPrice > 0.0) {
                        "24h: ${String.format(Locale.US, "%+.2f%%", btcChange)}"
                    } else {
                        "Live reference"
                    },
                    accent = if (btcPrice > 0.0 && !btcPositive) FieryRed else WhaleGold,
                    modifier = Modifier.weight(1f)
                )
                PriceStatTile(
                    label = "BTC ↔ ML SWAP RATE",
                    value = if (mlPerBtc > 0.0) {
                        "1 BTC ≈ ${formatCompactMl(mlPerBtc)}"
                    } else {
                        "Syncing…"
                    },
                    subtext = if (market.btcPerMl > 0.0) {
                        "1 ML ≈ ${String.format(Locale.US, "%.8f", market.btcPerMl)} BTC"
                    } else {
                        "Spot parity rate"
                    },
                    accent = NeonCyan,
                    modifier = Modifier.weight(1f)
                )
            }

            // 2-Column Market & On-Chain Stats Grid
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val rangeText = if (market.low24h > 0.0 && market.high24h > 0.0) {
                    "$${String.format(Locale.US, "%.5f", market.low24h)} – $${String.format(Locale.US, "%.5f", market.high24h)}"
                } else {
                    "Tracking live"
                }
                PriceStatTile(
                    label = "24H RANGE (USD)",
                    value = rangeText,
                    subtext = "24h Vol: $${formatCompactUsd(market.volume24hUsd)}",
                    accent = TextPrimary,
                    modifier = Modifier.weight(1f)
                )
                PriceStatTile(
                    label = "ON-CHAIN ORDERS & ALERTS",
                    value = "$activeDexOrdersCount Open Order(s)",
                    subtext = if (notificationPrefs.priceAlertEnabled) {
                        "Alert: <$${String.format(Locale.US, "%.4f", notificationPrefs.priceTargetLowUsd)} / >$${String.format(Locale.US, "%.4f", notificationPrefs.priceTargetHighUsd)}"
                    } else {
                        "Price alert OFF • Tap SET ALERT"
                    },
                    accent = MintlayerGreen,
                    onClick = { showPriceAlertDialog = true },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }

    if (showPriceAlertDialog) {
        QuickPriceAlertDialog(
            initialEnabled = notificationPrefs.priceAlertEnabled,
            initialHighUsd = notificationPrefs.priceTargetHighUsd,
            initialLowUsd = notificationPrefs.priceTargetLowUsd,
            currentPriceUsd = mlPrice,
            onDismiss = { showPriceAlertDialog = false },
            onSave = { enabled, high, low ->
                onSavePriceAlert(enabled, high, low)
                showPriceAlertDialog = false
            }
        )
    }
}

@Composable
private fun PriceStatTile(
    label: String,
    value: String,
    subtext: String,
    accent: Color,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(ObsidianBackground)
            .border(1.dp, BorderSubtle, RoundedCornerShape(8.dp))
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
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
            fontSize = 12.5.sp,
            softWrap = true
        )
        Text(
            text = subtext,
            color = TextSecondary,
            fontFamily = RobotoMonoFontFamily,
            fontSize = 11.5.sp,
            softWrap = true
        )
    }
}

@Composable
private fun QuickPriceAlertDialog(
    initialEnabled: Boolean,
    initialHighUsd: Double,
    initialLowUsd: Double,
    currentPriceUsd: Double,
    onDismiss: () -> Unit,
    onSave: (Boolean, Double, Double) -> Unit
) {
    var enabled by remember { mutableStateOf(initialEnabled) }
    var highInput by remember { mutableStateOf(String.format(Locale.US, "%.5f", initialHighUsd)) }
    var lowInput by remember { mutableStateOf(String.format(Locale.US, "%.5f", initialLowUsd)) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceDark,
        title = {
            Text(
                text = "ML PRICE TARGET ALERTS",
                color = WhaleGold,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.Black,
                fontSize = 15.sp
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Current ML Price: $${String.format(Locale.US, "%.5f", currentPriceUsd)} USD",
                    color = NeonCyan,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.5.sp
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Enable Price Target Alerts",
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.5.sp
                    )
                    Switch(
                        checked = enabled,
                        onCheckedChange = { enabled = it },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = OnAccentPrimary,
                            checkedTrackColor = WhaleGold
                        )
                    )
                }
                HorizontalDivider(color = BorderSubtle.copy(alpha = 0.7f))
                OutlinedTextField(
                    value = highInput,
                    onValueChange = { highInput = it },
                    label = { Text("Alert Above (USD)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MintlayerGreen,
                        unfocusedBorderColor = BorderSubtle,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        focusedContainerColor = ObsidianBackground,
                        unfocusedContainerColor = ObsidianBackground
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = lowInput,
                    onValueChange = { lowInput = it },
                    label = { Text("Alert Below (USD)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = FieryRed,
                        unfocusedBorderColor = BorderSubtle,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        focusedContainerColor = ObsidianBackground,
                        unfocusedContainerColor = ObsidianBackground
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val parsedHigh = highInput.toDoubleOrNull()?.takeIf { it > 0.0 } ?: initialHighUsd
                    val parsedLow = lowInput.toDoubleOrNull()?.takeIf { it > 0.0 } ?: initialLowUsd
                    onSave(enabled, parsedHigh, parsedLow)
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = WhaleGold,
                    contentColor = OnAccentPrimary
                )
            ) {
                Text("Save Alert", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = TextMuted)
            }
        }
    )
}

private fun formatCompactUsd(amount: Double): String {
    return when {
        amount >= 1_000_000_000.0 -> String.format(Locale.US, "%.2fB", amount / 1_000_000_000.0)
        amount >= 1_000_000.0 -> String.format(Locale.US, "%.2fM", amount / 1_000_000.0)
        amount >= 1_000.0 -> String.format(Locale.US, "%.1fK", amount / 1_000.0)
        else -> String.format(Locale.US, "%.2f", amount)
    }
}

private fun formatCompactMl(amount: Double): String {
    return when {
        amount >= 1_000_000.0 -> String.format(Locale.US, "%.2fM ML", amount / 1_000_000.0)
        amount >= 1_000.0 -> String.format(Locale.US, "%.1fK ML", amount / 1_000.0)
        else -> String.format(Locale.US, "%,.0f ML", amount)
    }
}

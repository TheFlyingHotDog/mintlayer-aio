package com.example.ui.components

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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.BackgroundAlertConfig
import com.example.data.local.BackgroundAlertRecord
import com.example.data.local.OnChainAlertCategory
import com.example.ui.theme.AppThemeCardShape
import com.example.ui.theme.AppThemeFlushCardShape
import com.example.ui.theme.AppThemeSubCardCornerRadius
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.MintlayerGreen
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.OnAccentSecondary
import com.example.ui.theme.RobotoMonoFontFamily
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.SurfaceRecessed
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WhaleGold
import com.example.ui.theme.appTheme3dSunkenWell
import com.example.ui.theme.appThemeTactileSurface
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BackgroundAlertDeliverySettingsCard(
    config: BackgroundAlertConfig,
    enabledRuleCount: Int,
    recentBackgroundRecords: List<BackgroundAlertRecord>,
    onToggleBackgroundSync: (Boolean) -> Unit,
    onSelectIntervalMinutes: (Int) -> Unit,
    onToggleCategorySound: (OnChainAlertCategory, Boolean) -> Unit,
    onToggleCategoryVibrate: (OnChainAlertCategory, Boolean) -> Unit,
    onCheckNow: () -> Unit,
    isPoolOpsPaired: Boolean = false,
    modifier: Modifier = Modifier
) {
    val spacing = currentCardSpacing()
    val lastCheckText = if (config.lastBackgroundCheckMs > 0L) {
        SimpleDateFormat("MMM d, HH:mm:ss", Locale.US).format(Date(config.lastBackgroundCheckMs))
    } else {
        "Not run yet"
    }

    Surface(
        color = SurfaceDark,
        shape = AppThemeCardShape,
        border = BorderStroke(1.dp, MintlayerGreen.copy(alpha = 0.48f)),
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = 12.dp)
            .appThemeTactileSurface(shape = AppThemeCardShape, accentColor = MintlayerGreen)
            .testTag("bg_alert_delivery_settings_card")
    ) {
        Column(
            modifier = Modifier.padding(spacing.cardInternalPadding),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header + Master Background Check Toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                ) {
                    Mintlayer3dIconBadge(
                        kind = Mintlayer3dIconKind.ALERTS_BELL,
                        badgeSize = 36.dp,
                        iconSize = 20.dp,
                        accentColor = MintlayerGreen,
                        statusDotColor = if (config.backgroundSyncEnabled) MintlayerGreen else null
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "BACKGROUND SYNC & ALERTS",
                            color = TextPrimary,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Black,
                            fontSize = 14.sp,
                            softWrap = true
                        )
                        Text(
                            text = "Wakes briefly while the app is closed so you don't miss alerts or wait on balances",
                            color = TextSecondary,
                            fontSize = 12.sp,
                            softWrap = true
                        )
                    }
                }
                Switch(
                    checked = config.backgroundSyncEnabled,
                    onCheckedChange = onToggleBackgroundSync,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = OnAccentSecondary,
                        checkedTrackColor = MintlayerGreen,
                        uncheckedThumbColor = TextMuted,
                        uncheckedTrackColor = SurfaceElevated
                    ),
                    modifier = Modifier.testTag("bg_sync_master_switch")
                )
            }

            // Plain-English Purpose Summary Recessed Well
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(AppThemeSubCardCornerRadius))
                    .appTheme3dSunkenWell(
                        containerColor = SurfaceRecessed,
                        accentColor = NeonCyan,
                        cornerRadius = AppThemeSubCardCornerRadius
                    )
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    text = "WHAT THIS DOES WHILE CLOSED",
                    color = NeonCyan,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp
                )
                Text(
                    text = "• Push Alerts: Checks your $enabledRuleCount enabled alert toggle(s) for wallet transfers, 7,200-block unlocks, pool changes, and DEX fills.",
                    color = TextSecondary,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    softWrap = true
                )
                Text(
                    text = "• Instant Wallet Load: Refreshes your cached wallet & staking balances so numbers are ready as soon as you open the app.",
                    color = TextSecondary,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    softWrap = true
                )
                Text(
                    text = if (isPoolOpsPaired) {
                        "• ML-PoolOps Watchdog (Paired): Checks your staking node health and notifies you if it goes offline or falls behind."
                    } else {
                        "• ML-PoolOps Watchdog: Automatically checks your staking node health if paired under Stake → Pool Operator."
                    },
                    color = TextSecondary,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    softWrap = true
                )
            }

            // Check Frequency Pills (15 / 30 / 60 min)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "CHECK FREQUENCY",
                    color = TextSecondary,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.5.sp
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(15 to "Every 15 min", 30 to "Every 30 min", 60 to "Every 60 min").forEach { (mins, label) ->
                        val active = config.pollIntervalMinutes == mins
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .defaultMinSize(minHeight = 38.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (active) NeonCyan.copy(alpha = 0.22f) else SurfaceElevated)
                                .border(
                                    1.dp,
                                    if (active) NeonCyan else BorderSubtle,
                                    RoundedCornerShape(8.dp)
                                )
                                .clickable(enabled = config.backgroundSyncEnabled) {
                                    onSelectIntervalMinutes(mins)
                                }
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                                .testTag("bg_interval_${mins}m")
                        ) {
                            Text(
                                text = label,
                                color = if (active) NeonCyan else TextSecondary,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = if (active) FontWeight.Black else FontWeight.SemiBold,
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            }

            // Status Box + Check Now Action
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(ObsidianBackground)
                    .border(1.dp, BorderSubtle, RoundedCornerShape(8.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "LAST CHECK",
                        color = TextMuted,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp
                    )
                    Text(
                        text = lastCheckText,
                        color = NeonCyan,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 11.5.sp
                    )
                }
                Text(
                    text = config.lastBackgroundStatus,
                    color = TextSecondary,
                    fontSize = 12.5.sp,
                    lineHeight = 17.sp,
                    softWrap = true
                )
                Button(
                    onClick = onCheckNow,
                    enabled = config.backgroundSyncEnabled,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MintlayerGreen,
                        contentColor = OnAccentSecondary,
                        disabledContainerColor = SurfaceElevated,
                        disabledContentColor = TextMuted
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 42.dp)
                        .testTag("bg_check_now_btn")
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "RUN BACKGROUND CHECK NOW",
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Black,
                        fontSize = 12.sp,
                        softWrap = true,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                }
            }

            HorizontalDivider(color = BorderSubtle.copy(alpha = 0.7f))

            // Compact Single-Row Per-Category Sound & Vibration Controls
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "SOUND & VIBRATION BY CATEGORY",
                    color = TextSecondary,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.5.sp
                )
                OnChainAlertCategory.entries.forEach { category ->
                    val accent = Color(category.colorHex)
                    val soundOn = config.isSoundEnabled(category)
                    val vibrateOn = config.isVibrateEnabled(category)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(ObsidianBackground)
                            .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = category.displayName,
                            color = TextPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.5.sp,
                            softWrap = true,
                            modifier = Modifier.weight(1f).padding(end = 8.dp)
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 34.dp)
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(if (soundOn) accent.copy(alpha = 0.2f) else SurfaceElevated)
                                    .border(
                                        1.dp,
                                        if (soundOn) accent else BorderSubtle,
                                        RoundedCornerShape(7.dp)
                                    )
                                    .clickable { onToggleCategorySound(category, !soundOn) }
                                    .padding(horizontal = 8.dp, vertical = 5.dp)
                                    .testTag("bg_sound_${category.name}")
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = if (soundOn) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff,
                                        contentDescription = null,
                                        tint = if (soundOn) accent else TextMuted,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = if (soundOn) "Sound" else "Mute",
                                        color = if (soundOn) accent else TextSecondary,
                                        fontFamily = RobotoMonoFontFamily,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 11.sp
                                    )
                                }
                            }
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 34.dp)
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(if (vibrateOn) WhaleGold.copy(alpha = 0.2f) else SurfaceElevated)
                                    .border(
                                        1.dp,
                                        if (vibrateOn) WhaleGold else BorderSubtle,
                                        RoundedCornerShape(7.dp)
                                    )
                                    .clickable { onToggleCategoryVibrate(category, !vibrateOn) }
                                    .padding(horizontal = 8.dp, vertical = 5.dp)
                                    .testTag("bg_vibrate_${category.name}")
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Vibration,
                                        contentDescription = null,
                                        tint = if (vibrateOn) WhaleGold else TextMuted,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = if (vibrateOn) "Vibrate" else "Off",
                                        color = if (vibrateOn) WhaleGold else TextSecondary,
                                        fontFamily = RobotoMonoFontFamily,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 11.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (recentBackgroundRecords.isNotEmpty()) {
                HorizontalDivider(color = BorderSubtle.copy(alpha = 0.7f))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "RECENT BACKGROUND ALERTS (${recentBackgroundRecords.size})",
                        color = WhaleGold,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.5.sp
                    )
                    recentBackgroundRecords.take(5).forEach { rec ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(7.dp))
                                .background(ObsidianBackground)
                                .border(1.dp, BorderSubtle, RoundedCornerShape(7.dp))
                                .padding(8.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "[${rec.category.shortBadge}] ${rec.title}",
                                color = TextPrimary,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.5.sp,
                                softWrap = true
                            )
                            Text(
                                text = rec.summary,
                                color = TextSecondary,
                                fontSize = 12.sp,
                                softWrap = true
                            )
                        }
                    }
                }
            }
        }
    }
}

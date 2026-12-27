package com.example.ui.dialogs

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SignalCellularAlt
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.ui.theme.AppThemeBorderWidth
import com.example.ui.theme.AppThemeCardShape
import com.example.ui.theme.AppThemeChipCornerRadius
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.FieryRed
import com.example.ui.theme.MintlayerGreen
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.OnAccentPrimary
import com.example.ui.theme.OnAccentSecondary
import com.example.ui.theme.RobotoMonoFontFamily
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WhaleGold
import com.example.ui.theme.appThemeTactileSurface
import com.example.util.AppSelfUpdateState
import com.example.util.AppUpdateChecker
import com.example.util.AppUpdateNotice

private fun truncateSha256(sha256: String): String {
    val clean = sha256.trim()
    return if (clean.length > 20) {
        "${clean.take(8)}…${clean.takeLast(8)}"
    } else {
        clean
    }
}

private fun cleanReleaseNotesForDisplay(rawNotes: String, fallbackSummary: String): String {
    val source = rawNotes.ifBlank { fallbackSummary }.trim()
    if (source.isEmpty()) return "A newer stable release of Mintlayer AIO is available on GitHub."
    return source
        .lineSequence()
        .map { line ->
            val trimmed = line.trimStart()
            when {
                trimmed.startsWith("### ") -> trimmed.removePrefix("### ").trim()
                trimmed.startsWith("## ") -> trimmed.removePrefix("## ").trim()
                trimmed.startsWith("# ") -> trimmed.removePrefix("# ").trim()
                trimmed.startsWith("- ") -> "• " + trimmed.removePrefix("- ").replace("**", "").replace("`", "")
                trimmed.startsWith("* ") -> "• " + trimmed.removePrefix("* ").replace("**", "").replace("`", "")
                else -> trimmed.replace("**", "").replace("`", "")
            }
        }
        .joinToString("\n")
        .trim()
}

/**
 * Morphe-style in-app self-update dialog giving users the choice to download, verify, and install
 * the official ABI-matched release APK directly inside Mintlayer AIO or open the release on GitHub.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppSelfUpdateDialog(
    notice: AppUpdateNotice,
    updateState: AppSelfUpdateState,
    deviceAbi: String?,
    onStartDownload: () -> Unit,
    onConfirmMeteredDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onOpenInstallPermissionSettings: () -> Unit,
    onInstallReadyApk: () -> Unit,
    onReopenInstallPrompt: () -> Unit,
    onOpenGitHub: () -> Unit,
    onDismiss: () -> Unit
) {
    val title = when (updateState) {
        AppSelfUpdateState.Idle -> "Update Available"
        is AppSelfUpdateState.MeteredConfirmation -> "Confirm Mobile Data"
        is AppSelfUpdateState.Downloading -> "Downloading Update"
        is AppSelfUpdateState.Verifying -> "Verifying Integrity"
        is AppSelfUpdateState.PermissionRequired -> "Permission Needed"
        is AppSelfUpdateState.ReadyToInstall -> "Ready to Install"
        is AppSelfUpdateState.Installing -> "Installing Update"
        is AppSelfUpdateState.Succeeded -> "Update Installed"
        is AppSelfUpdateState.Failed -> "Update Failed"
    }

    val accentColor = when (updateState) {
        is AppSelfUpdateState.Failed -> FieryRed
        is AppSelfUpdateState.Succeeded,
        is AppSelfUpdateState.ReadyToInstall -> MintlayerGreen
        is AppSelfUpdateState.MeteredConfirmation,
        is AppSelfUpdateState.PermissionRequired -> WhaleGold
        else -> NeonCyan
    }

    val headerIcon = when (updateState) {
        is AppSelfUpdateState.Failed -> Icons.Default.ErrorOutline
        is AppSelfUpdateState.Succeeded -> Icons.Default.CheckCircle
        is AppSelfUpdateState.ReadyToInstall -> Icons.Default.VerifiedUser
        is AppSelfUpdateState.Verifying -> Icons.Default.Security
        is AppSelfUpdateState.PermissionRequired -> Icons.Default.Settings
        is AppSelfUpdateState.MeteredConfirmation -> Icons.Default.SignalCellularAlt
        is AppSelfUpdateState.Downloading -> Icons.Default.Download
        else -> Icons.Default.SystemUpdate
    }

    val sizeLabel = AppUpdateChecker.formatFileSize(notice.apkSizeBytes)
    val cleanAbi = deviceAbi?.trim()?.takeIf { it.isNotEmpty() }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = updateState !is AppSelfUpdateState.Installing
        )
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .appThemeTactileSurface(shape = AppThemeCardShape)
                .border(
                    width = AppThemeBorderWidth,
                    color = accentColor.copy(alpha = 0.55f),
                    shape = AppThemeCardShape
                )
                .testTag("app_update_dialog"),
            shape = AppThemeCardShape,
            color = SurfaceDark
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(accentColor.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = headerIcon,
                            contentDescription = null,
                            tint = accentColor,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = title,
                            color = TextPrimary,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Black,
                            fontSize = 15.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${notice.installedVersion} → ${notice.latestVersionTag}",
                            color = accentColor,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Badges: ABI + APK size
                if (cleanAbi != null || sizeLabel.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (cleanAbi != null) {
                            DialogMetaChip(label = "ABI: $cleanAbi", color = NeonCyan)
                        }
                        if (sizeLabel.isNotEmpty()) {
                            DialogMetaChip(label = sizeLabel, color = TextSecondary)
                        }
                    }
                }

                HorizontalDivider(thickness = 0.5.dp, color = BorderSubtle.copy(alpha = 0.7f))

                // State-specific Body
                when (updateState) {
                    AppSelfUpdateState.Idle -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 260.dp)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = cleanReleaseNotesForDisplay(notice.releaseNotes, notice.summary),
                                color = TextPrimary,
                                fontSize = 13.sp,
                                lineHeight = 19.sp
                            )
                            Surface(
                                color = SurfaceElevated,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(0.5.dp, MintlayerGreen.copy(alpha = 0.4f))
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.VerifiedUser,
                                        contentDescription = null,
                                        tint = MintlayerGreen,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = "Verified over HTTPS with SHA-256 checksum & signing certificate match",
                                        color = TextSecondary,
                                        fontSize = 11.5.sp,
                                        lineHeight = 15.sp
                                    )
                                }
                            }
                            if (!notice.canInstallInApp) {
                                Surface(
                                    color = WhaleGold.copy(alpha = 0.12f),
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(0.5.dp, WhaleGold.copy(alpha = 0.5f))
                                ) {
                                    Text(
                                        text = "No matching APK asset was found for this device ABI. Open GitHub Releases to download manually.",
                                        color = WhaleGold,
                                        fontSize = 12.sp,
                                        lineHeight = 16.sp,
                                        modifier = Modifier.padding(10.dp)
                                    )
                                }
                            }
                        }
                    }

                    is AppSelfUpdateState.MeteredConfirmation -> {
                        Text(
                            text = if (sizeLabel.isNotEmpty()) {
                                "You are on a metered connection (mobile data). Download Mintlayer AIO ${notice.latestVersionTag} ($sizeLabel) now?"
                            } else {
                                "You are on a metered connection (mobile data). Download Mintlayer AIO ${notice.latestVersionTag} now?"
                            },
                            color = TextPrimary,
                            fontSize = 13.sp,
                            lineHeight = 19.sp
                        )
                    }

                    is AppSelfUpdateState.Downloading -> {
                        val frac = updateState.progressFraction
                        val downloadedLabel = AppUpdateChecker.formatFileSize(updateState.downloadedBytes)
                            .ifEmpty { "0 B" }
                        val totalLabel = AppUpdateChecker.formatFileSize(updateState.totalBytes)
                        val percentLabel = frac?.let { "${(it * 100f).toInt()}%" }

                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (frac != null) {
                                LinearProgressIndicator(
                                    progress = { frac },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(3.dp)),
                                    color = NeonCyan,
                                    trackColor = SurfaceElevated
                                )
                            } else {
                                LinearProgressIndicator(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(3.dp)),
                                    color = NeonCyan,
                                    trackColor = SurfaceElevated
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = if (totalLabel.isNotEmpty()) "$downloadedLabel / $totalLabel" else downloadedLabel,
                                    color = TextSecondary,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontSize = 12.sp
                                )
                                if (percentLabel != null) {
                                    Text(
                                        text = percentLabel,
                                        color = NeonCyan,
                                        fontFamily = RobotoMonoFontFamily,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                            Text(
                                text = "You can hide this dialog — the download will continue in the update card.",
                                color = TextMuted,
                                fontSize = 11.5.sp,
                                lineHeight = 15.sp
                            )
                        }
                    }

                    is AppSelfUpdateState.Verifying -> {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            LinearProgressIndicator(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(3.dp)),
                                color = NeonCyan,
                                trackColor = SurfaceElevated
                            )
                            Text(
                                text = "Verifying SHA-256 checksum & signing certificate...",
                                color = TextSecondary,
                                fontSize = 13.sp,
                                lineHeight = 18.sp
                            )
                        }
                    }

                    is AppSelfUpdateState.PermissionRequired -> {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "Android requires a one-time \"Allow from this source\" permission so Mintlayer AIO can install verified updates directly from GitHub Releases.",
                                color = TextPrimary,
                                fontSize = 13.sp,
                                lineHeight = 18.sp
                            )
                            Text(
                                text = "Verified SHA-256: ${truncateSha256(updateState.verifiedSha256)}",
                                color = MintlayerGreen,
                                fontFamily = RobotoMonoFontFamily,
                                fontSize = 11.5.sp
                            )
                        }
                    }

                    is AppSelfUpdateState.ReadyToInstall -> {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "APK downloaded and verified",
                                color = MintlayerGreen,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.5.sp
                            )
                            Text(
                                text = "SHA-256: ${truncateSha256(updateState.verifiedSha256)}",
                                color = TextSecondary,
                                fontFamily = RobotoMonoFontFamily,
                                fontSize = 11.5.sp
                            )
                            Text(
                                text = "Your wallets, keys, and settings stay intact during an in-place update.",
                                color = TextSecondary,
                                fontSize = 12.sp,
                                lineHeight = 16.sp
                            )
                        }
                    }

                    is AppSelfUpdateState.Installing -> {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            LinearProgressIndicator(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(3.dp)),
                                color = NeonCyan,
                                trackColor = SurfaceElevated
                            )
                            Text(
                                text = if (updateState.awaitingUserConfirmation) {
                                    "Confirm the Android system installer prompt to finish updating Mintlayer AIO."
                                } else {
                                    "Handing verified APK to Android PackageInstaller..."
                                },
                                color = TextSecondary,
                                fontSize = 13.sp,
                                lineHeight = 18.sp
                            )
                        }
                    }

                    is AppSelfUpdateState.Succeeded -> {
                        Text(
                            text = "Mintlayer AIO ${updateState.versionTag} installed!",
                            color = MintlayerGreen,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.5.sp
                        )
                    }

                    is AppSelfUpdateState.Failed -> {
                        Surface(
                            color = FieryRed.copy(alpha = 0.12f),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(0.5.dp, FieryRed.copy(alpha = 0.55f))
                        ) {
                            Text(
                                text = updateState.message,
                                color = FieryRed,
                                fontSize = 12.5.sp,
                                lineHeight = 18.sp,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                }

                // Footer Actions
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    when (updateState) {
                        AppSelfUpdateState.Idle -> {
                            Button(
                                onClick = onStartDownload,
                                enabled = notice.canInstallInApp,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = NeonCyan,
                                    contentColor = OnAccentPrimary,
                                    disabledContainerColor = SurfaceElevated,
                                    disabledContentColor = TextMuted
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 44.dp)
                                    .testTag("app_update_dialog_install_btn")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Download,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Install Update",
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = onOpenGitHub,
                                    border = BorderStroke(1.dp, BorderSubtle),
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 42.dp)
                                        .testTag("app_update_dialog_github_btn")
                                ) {
                                    Text(
                                        text = "GitHub",
                                        color = TextPrimary,
                                        fontFamily = RobotoMonoFontFamily,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 12.5.sp
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                        contentDescription = null,
                                        tint = TextPrimary,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                                TextButton(
                                    onClick = onDismiss,
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 42.dp)
                                        .testTag("app_update_dialog_dismiss_btn")
                                ) {
                                    Text(
                                        text = "Later",
                                        color = TextMuted,
                                        fontFamily = RobotoMonoFontFamily,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 12.5.sp
                                    )
                                }
                            }
                        }

                        is AppSelfUpdateState.MeteredConfirmation -> {
                            Button(
                                onClick = onConfirmMeteredDownload,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = WhaleGold,
                                    contentColor = OnAccentPrimary
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 44.dp)
                                    .testTag("app_update_dialog_metered_confirm_btn")
                            ) {
                                Text(
                                    text = "Download Anyway",
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp
                                )
                            }
                            TextButton(
                                onClick = onCancelDownload,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 42.dp)
                                    .testTag("app_update_dialog_cancel_btn")
                            ) {
                                Text(
                                    text = "Cancel",
                                    color = TextMuted,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 12.5.sp
                                )
                            }
                        }

                        is AppSelfUpdateState.Downloading,
                        is AppSelfUpdateState.Verifying -> {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = onCancelDownload,
                                    border = BorderStroke(1.dp, FieryRed.copy(alpha = 0.6f)),
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 42.dp)
                                        .testTag("app_update_dialog_cancel_btn")
                                ) {
                                    Text(
                                        text = "Cancel",
                                        color = FieryRed,
                                        fontFamily = RobotoMonoFontFamily,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 12.5.sp
                                    )
                                }
                                TextButton(
                                    onClick = onDismiss,
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 42.dp)
                                        .testTag("app_update_dialog_dismiss_btn")
                                ) {
                                    Text(
                                        text = "Hide",
                                        color = TextSecondary,
                                        fontFamily = RobotoMonoFontFamily,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 12.5.sp
                                    )
                                }
                            }
                        }

                        is AppSelfUpdateState.PermissionRequired -> {
                            Button(
                                onClick = onOpenInstallPermissionSettings,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = WhaleGold,
                                    contentColor = OnAccentPrimary
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 44.dp)
                                    .testTag("app_update_dialog_permission_btn")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Settings,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Open Settings",
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp
                                )
                            }
                            DialogGitHubAndCloseRow(onOpenGitHub = onOpenGitHub, onDismiss = onDismiss)
                        }

                        is AppSelfUpdateState.ReadyToInstall -> {
                            Button(
                                onClick = onInstallReadyApk,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MintlayerGreen,
                                    contentColor = OnAccentSecondary
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 44.dp)
                                    .testTag("app_update_dialog_install_now_btn")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.SystemUpdate,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Install Now",
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp
                                )
                            }
                            DialogGitHubAndCloseRow(onOpenGitHub = onOpenGitHub, onDismiss = onDismiss)
                        }

                        is AppSelfUpdateState.Installing -> {
                            if (updateState.awaitingUserConfirmation) {
                                Button(
                                    onClick = onReopenInstallPrompt,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = NeonCyan,
                                        contentColor = OnAccentPrimary
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 44.dp)
                                        .testTag("app_update_dialog_reopen_prompt_btn")
                                ) {
                                    Text(
                                        text = "Reopen Prompt",
                                        fontFamily = RobotoMonoFontFamily,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.sp
                                    )
                                }
                                TextButton(
                                    onClick = onDismiss,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 42.dp)
                                        .testTag("app_update_dialog_dismiss_btn")
                                ) {
                                    Text(
                                        text = "Hide",
                                        color = TextSecondary,
                                        fontFamily = RobotoMonoFontFamily,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 12.5.sp
                                    )
                                }
                            }
                        }

                        is AppSelfUpdateState.Succeeded -> {
                            Button(
                                onClick = onDismiss,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MintlayerGreen,
                                    contentColor = OnAccentSecondary
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 44.dp)
                                    .testTag("app_update_dialog_dismiss_btn")
                            ) {
                                Text(
                                    text = "Done",
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp
                                )
                            }
                        }

                        is AppSelfUpdateState.Failed -> {
                            Button(
                                onClick = {
                                    if (updateState.stagedApkPath != null && updateState.verifiedSha256 != null) {
                                        onInstallReadyApk()
                                    } else {
                                        onStartDownload()
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = NeonCyan,
                                    contentColor = OnAccentPrimary
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 44.dp)
                                    .testTag("app_update_dialog_retry_btn")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Retry",
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp
                                )
                            }
                            DialogGitHubAndCloseRow(onOpenGitHub = onOpenGitHub, onDismiss = onDismiss)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DialogGitHubAndCloseRow(
    onOpenGitHub: () -> Unit,
    onDismiss: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        OutlinedButton(
            onClick = onOpenGitHub,
            border = BorderStroke(1.dp, BorderSubtle),
            modifier = Modifier
                .weight(1f)
                .defaultMinSize(minHeight = 42.dp)
                .testTag("app_update_dialog_github_btn")
        ) {
            Text(
                text = "GitHub",
                color = TextPrimary,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 12.5.sp
            )
            Spacer(modifier = Modifier.width(4.dp))
            Icon(
                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                contentDescription = null,
                tint = TextPrimary,
                modifier = Modifier.size(14.dp)
            )
        }
        TextButton(
            onClick = onDismiss,
            modifier = Modifier
                .weight(1f)
                .defaultMinSize(minHeight = 42.dp)
                .testTag("app_update_dialog_dismiss_btn")
        ) {
            Text(
                text = "Close",
                color = TextMuted,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 12.5.sp
            )
        }
    }
}

@Composable
private fun DialogMetaChip(label: String, color: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(AppThemeChipCornerRadius))
            .background(color.copy(alpha = 0.14f))
            .border(0.5.dp, color.copy(alpha = 0.45f), RoundedCornerShape(AppThemeChipCornerRadius))
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(
            text = label,
            color = color,
            fontFamily = RobotoMonoFontFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 11.sp,
            maxLines = 1
        )
    }
}

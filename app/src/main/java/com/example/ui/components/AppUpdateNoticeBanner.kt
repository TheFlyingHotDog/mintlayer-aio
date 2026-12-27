package com.example.ui.components

import android.content.Context
import android.content.Intent
import android.net.Uri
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
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.AppThemeBorderWidth
import com.example.ui.theme.AppThemeChipCornerRadius
import com.example.ui.theme.AppThemeFlushCardShape
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.FieryRed
import com.example.ui.theme.MintlayerGreen
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.OnAccentPrimary
import com.example.ui.theme.RobotoMonoFontFamily
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WhaleGold
import com.example.ui.theme.appTheme3dGlossPill
import com.example.ui.theme.appThemeTactileSurface
import com.example.util.AppSelfUpdateState
import com.example.util.AppUpdateChecker
import com.example.util.AppUpdateNotice

/**
 * Opens a strictly validated Mintlayer AIO GitHub Releases HTTPS URL in the user's browser.
 */
fun openValidatedAppReleaseUrl(context: Context, rawUrl: String): Boolean {
    val safeUrl = AppUpdateChecker.sanitizeReleaseUrl(rawUrl)
    return runCatching {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(safeUrl)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        true
    }.getOrDefault(false)
}

/**
 * Compact, non-blocking Morphe-style Material 3 update card rendered above primary content
 * when a newer stable Mintlayer AIO release is published on GitHub Releases.
 *
 * When [onInstallInApp] is provided and an ABI-matched APK asset is available, offers both direct
 * **Install** and **GitHub** buttons plus live inline progress. Otherwise falls back cleanly to
 * the single **Get Update** GitHub button for backward compatibility.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppUpdateNoticeBanner(
    notice: AppUpdateNotice,
    onOpenRelease: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    deviceAbi: String? = AppUpdateChecker.resolveRecommendedApkAbi(),
    updateState: AppSelfUpdateState = AppSelfUpdateState.Idle,
    onInstallInApp: (() -> Unit)? = null,
    onOpenUpdateDialog: (() -> Unit)? = null
) {
    val safeUrl = AppUpdateChecker.sanitizeReleaseUrl(notice.releaseUrl)
    val cleanAbi = deviceAbi?.trim()?.takeIf { it.isNotEmpty() }
    val showDualActions = onInstallInApp != null && notice.canInstallInApp

    val isDownloadingOrVerifying =
        updateState is AppSelfUpdateState.Downloading || updateState is AppSelfUpdateState.Verifying

    val bannerAccent = when (updateState) {
        is AppSelfUpdateState.Failed -> FieryRed
        is AppSelfUpdateState.ReadyToInstall,
        is AppSelfUpdateState.Succeeded -> MintlayerGreen
        is AppSelfUpdateState.PermissionRequired,
        is AppSelfUpdateState.MeteredConfirmation -> WhaleGold
        else -> NeonCyan
    }

    val primaryActionLabel = when (updateState) {
        is AppSelfUpdateState.Downloading,
        is AppSelfUpdateState.Verifying,
        is AppSelfUpdateState.Installing -> "Details"
        is AppSelfUpdateState.PermissionRequired -> "Allow"
        is AppSelfUpdateState.ReadyToInstall -> "Install"
        is AppSelfUpdateState.Failed -> "Retry"
        is AppSelfUpdateState.Succeeded -> "Done"
        else -> "Install"
    }

    val statusLine = when (updateState) {
        is AppSelfUpdateState.Downloading -> {
            val done = AppUpdateChecker.formatFileSize(updateState.downloadedBytes).ifEmpty { "0 B" }
            val total = AppUpdateChecker.formatFileSize(updateState.totalBytes)
            val pct = updateState.progressFraction?.let { " (${(it * 100f).toInt()}%)" }.orEmpty()
            if (total.isNotEmpty()) "Downloading $done / $total$pct" else "Downloading $done…"
        }
        is AppSelfUpdateState.Verifying -> "Verifying SHA-256 & signing certificate…"
        is AppSelfUpdateState.Installing ->
            if (updateState.awaitingUserConfirmation) "Waiting for install confirmation…" else "Installing update…"
        is AppSelfUpdateState.PermissionRequired -> "Tap Allow to grant install permission"
        is AppSelfUpdateState.ReadyToInstall -> "Verified APK ready to install"
        is AppSelfUpdateState.Failed -> updateState.message
        is AppSelfUpdateState.Succeeded -> "Installed ${updateState.versionTag}"
        else -> null
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .appThemeTactileSurface(shape = AppThemeFlushCardShape, accentColor = bannerAccent)
            .border(
                width = AppThemeBorderWidth,
                color = bannerAccent.copy(alpha = 0.45f),
                shape = AppThemeFlushCardShape
            )
            .testTag("app_update_notice_banner"),
        shape = AppThemeFlushCardShape,
        color = SurfaceDark
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(SurfaceElevated.copy(alpha = 0.72f))
                .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .then(
                            if (onOpenUpdateDialog != null) {
                                Modifier.clickable { onOpenUpdateDialog() }
                            } else {
                                Modifier
                            }
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Download,
                        contentDescription = null,
                        tint = bannerAccent,
                        modifier = Modifier.size(18.dp)
                    )

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "Update Available — Mintlayer AIO ${notice.latestVersionTag}",
                            color = TextPrimary,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.5.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("app_update_banner_title")
                        )
                        Text(
                            text = "Installed: ${notice.installedVersion}",
                            color = TextSecondary,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Medium,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("app_update_banner_installed")
                        )
                        if (cleanAbi != null) {
                            Text(
                                text = "Device ABI: $cleanAbi",
                                color = NeonCyan,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 10.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("app_update_banner_abi")
                            )
                        }
                    }
                }

                if (!showDualActions) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .defaultMinSize(minHeight = 36.dp)
                            .clip(RoundedCornerShape(AppThemeChipCornerRadius))
                            .appTheme3dGlossPill(
                                containerColor = NeonCyan,
                                accentColor = NeonCyan,
                                cornerRadius = AppThemeChipCornerRadius,
                                isSelected = true
                            )
                            .clickable { onOpenRelease(safeUrl) }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                            .testTag("app_update_get_btn")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "Get Update",
                                color = OnAccentPrimary,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.5.sp,
                                maxLines = 1
                            )
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                contentDescription = null,
                                tint = OnAccentPrimary,
                                modifier = Modifier.size(13.dp)
                            )
                        }
                    }
                }

                IconButton(
                    onClick = onDismiss,
                    enabled = updateState !is AppSelfUpdateState.Installing,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("app_update_dismiss_btn")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Dismiss update notice",
                        tint = if (updateState is AppSelfUpdateState.Installing) {
                            TextMuted.copy(alpha = 0.35f)
                        } else {
                            TextMuted
                        },
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            if (isDownloadingOrVerifying) {
                val frac = (updateState as? AppSelfUpdateState.Downloading)?.progressFraction
                if (frac != null) {
                    LinearProgressIndicator(
                        progress = { frac },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(end = 8.dp)
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .testTag("app_update_banner_progress"),
                        color = NeonCyan,
                        trackColor = SurfaceDark
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(end = 8.dp)
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .testTag("app_update_banner_progress"),
                        color = NeonCyan,
                        trackColor = SurfaceDark
                    )
                }
            }

            val displayText = statusLine ?: notice.summary.takeIf { it.isNotBlank() }
            if (displayText != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Spacer(modifier = Modifier.width(26.dp))
                    Text(
                        text = displayText,
                        color = if (updateState is AppSelfUpdateState.Failed) FieryRed else TextSecondary,
                        fontSize = 11.5.sp,
                        lineHeight = 15.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("app_update_banner_summary")
                    )
                }
            }

            if (showDualActions) {
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 26.dp, end = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .defaultMinSize(minHeight = 36.dp)
                            .clip(RoundedCornerShape(AppThemeChipCornerRadius))
                            .appTheme3dGlossPill(
                                containerColor = bannerAccent,
                                accentColor = bannerAccent,
                                cornerRadius = AppThemeChipCornerRadius,
                                isSelected = true
                            )
                            .clickable {
                                if (updateState is AppSelfUpdateState.Downloading ||
                                    updateState is AppSelfUpdateState.Verifying ||
                                    updateState is AppSelfUpdateState.Installing ||
                                    updateState is AppSelfUpdateState.PermissionRequired ||
                                    updateState is AppSelfUpdateState.Succeeded
                                ) {
                                    (onOpenUpdateDialog ?: onInstallInApp).invoke()
                                } else {
                                    onInstallInApp()
                                }
                            }
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                            .testTag("app_update_install_btn")
                    ) {
                        Text(
                            text = primaryActionLabel,
                            color = OnAccentPrimary,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.5.sp,
                            maxLines = 1
                        )
                    }

                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .defaultMinSize(minHeight = 36.dp)
                            .clip(RoundedCornerShape(AppThemeChipCornerRadius))
                            .background(SurfaceDark)
                            .border(
                                width = 1.dp,
                                color = BorderSubtle,
                                shape = RoundedCornerShape(AppThemeChipCornerRadius)
                            )
                            .clickable { onOpenRelease(safeUrl) }
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                            .testTag("app_update_get_btn")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "GitHub",
                                color = TextPrimary,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 11.5.sp,
                                maxLines = 1
                            )
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                contentDescription = null,
                                tint = TextPrimary,
                                modifier = Modifier.size(13.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.OnAccentPrimary
import com.example.ui.theme.RobotoMonoFontFamily
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.appTheme3dGlossPill
import com.example.ui.theme.appThemeTactileSurface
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
 * Compact, non-blocking Material 3 update notice banner rendered above primary content
 * when a newer stable Mintlayer AIO release is published on GitHub Releases.
 */
@Composable
fun AppUpdateNoticeBanner(
    notice: AppUpdateNotice,
    onOpenRelease: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    deviceAbi: String? = AppUpdateChecker.resolveRecommendedApkAbi()
) {
    val safeUrl = AppUpdateChecker.sanitizeReleaseUrl(notice.releaseUrl)
    val cleanAbi = deviceAbi?.trim()?.takeIf { it.isNotEmpty() }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .appThemeTactileSurface(shape = AppThemeFlushCardShape)
            .border(
                width = AppThemeBorderWidth,
                color = NeonCyan.copy(alpha = 0.45f),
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
                Icon(
                    imageVector = Icons.Default.Download,
                    contentDescription = null,
                    tint = NeonCyan,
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

                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("app_update_dismiss_btn")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Dismiss update notice",
                        tint = TextMuted,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            if (notice.summary.isNotBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Spacer(modifier = Modifier.width(26.dp))
                    Text(
                        text = notice.summary,
                        color = TextSecondary,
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
        }
    }
}

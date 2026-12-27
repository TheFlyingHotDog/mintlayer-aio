package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.components.Mintlayer3dIconKind
import com.example.ui.components.MobileBlockExplorerHost
import com.example.ui.components.Tactile3dPill
import com.example.ui.components.currentCardSpacing
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.OnAccentPrimary
import com.example.ui.theme.OnAccentWarning
import com.example.ui.theme.RobotoMonoFontFamily
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.SurfaceRecessed
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WhaleGold
import com.example.ui.theme.appTheme3dSunkenWell
import com.example.ui.viewmodel.MintlayerSurveillanceViewModel

@Composable
fun SurveillanceFeedScreen(
    viewModel: MintlayerSurveillanceViewModel,
    modifier: Modifier = Modifier
) {
    val intelHubSubTab by viewModel.intelHubSubTab.collectAsStateWithLifecycle()
    val explorerMode = if (intelHubSubTab == 2) 2 else 0 // 0: Built-In Block Explorer, 2: Core Releases
    var explorerRbbSection by rememberSaveable { mutableIntStateOf(0) } // 0: Live GitHub & Progress, 2: Protocol Deliverables

    LaunchedEffect(explorerMode) {
        if (explorerMode == 2) {
            viewModel.syncRoadmapAndCoreReleases()
        }
    }

    val spacing = currentCardSpacing()
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Transparent)
            .testTag("surveillance_feed_screen")
    ) {
        // Tactile recessed 3D Explorer mode dock
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp)
                .clip(RoundedCornerShape(14.dp))
                .appTheme3dSunkenWell(
                    containerColor = SurfaceRecessed,
                    accentColor = NeonCyan,
                    cornerRadius = 14.dp
                )
                .padding(horizontal = 6.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            listOf(
                Triple(0, "BLOCK EXPLORER", "feed_explorer_mode_btn" to Mintlayer3dIconKind.RADAR_EXPLORER),
                Triple(2, "CORE RELEASES", "feed_rbb_github_mode_btn" to Mintlayer3dIconKind.NETWORK_GEAR)
            ).forEach { (idx, label, tagAndIcon) ->
                val (tag, iconKind) = tagAndIcon
                val selected = explorerMode == idx
                val (accent, onAccent) = if (idx == 2) WhaleGold to OnAccentWarning else NeonCyan to OnAccentPrimary
                Tactile3dPill(
                    label = label,
                    selected = selected,
                    onClick = { viewModel.setIntelHubSubTab(idx) },
                    accentColor = accent,
                    selectedContentColor = onAccent,
                    unselectedContainerColor = SurfaceDark,
                    cornerRadius = 10.dp,
                    minHeight = 42.dp,
                    fontSize = 12.sp,
                    leadingIcon = iconKind,
                    modifier = Modifier
                        .weight(1f)
                        .testTag(tag)
                )
            }
        }

        if (explorerMode == 2) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 4.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .appTheme3dSunkenWell(
                        containerColor = SurfaceRecessed,
                        accentColor = WhaleGold,
                        cornerRadius = 12.dp
                    )
                    .padding(horizontal = 6.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                listOf(
                    Triple(0, "LIVE GITHUB & PROGRESS", "explorer_rbb_live_btn"),
                    Triple(2, "PROTOCOL DELIVERABLES", "explorer_rbb_deliverables_btn")
                ).forEach { (sec, lbl, tag) ->
                    val active = explorerRbbSection == sec
                    Tactile3dPill(
                        label = lbl,
                        selected = active,
                        onClick = { explorerRbbSection = sec },
                        accentColor = WhaleGold,
                        selectedContentColor = OnAccentWarning,
                        unselectedContainerColor = SurfaceDark,
                        cornerRadius = 8.dp,
                        minHeight = 38.dp,
                        fontSize = 11.sp,
                        modifier = Modifier
                            .weight(1f)
                            .testTag(tag)
                    )
                }
            }
            RoadmapAndTeamScreen(
                viewModel = viewModel,
                selectedSection = explorerRbbSection,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = spacing.listContentPadding, vertical = 2.dp)
                    .testTag("explorer_tab_scroll_container")
            ) {
                MobileBlockExplorerHost(viewModel = viewModel)
                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
}

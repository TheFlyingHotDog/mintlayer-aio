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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.components.MobileBlockExplorerHost
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.OnAccentPrimary
import com.example.ui.theme.RobotoMonoFontFamily
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WhaleGold
import com.example.ui.viewmodel.MintlayerSurveillanceViewModel

@Composable
fun SurveillanceFeedScreen(
    viewModel: MintlayerSurveillanceViewModel,
    modifier: Modifier = Modifier
) {
    val intelHubSubTab by viewModel.intelHubSubTab.collectAsStateWithLifecycle()
    var explorerMode by rememberSaveable { mutableIntStateOf(0) } // 0: Built-In Block Explorer, 2: Core Releases
    var explorerRbbSection by rememberSaveable { mutableIntStateOf(0) } // 0: Live GitHub & Progress, 2: Protocol Deliverables

    LaunchedEffect(intelHubSubTab) {
        if (intelHubSubTab == 2) {
            explorerMode = 2
            viewModel.setIntelHubSubTab(0)
        }
    }

    LaunchedEffect(explorerMode) {
        if (explorerMode == 2) {
            viewModel.syncRoadmapAndCoreReleases()
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBackground)
            .testTag("surveillance_feed_screen")
    ) {
        // Clean 2-tab inline mode bar matching MY WALLET | ADDRESS BOOK and DELEGATE & POOLS | POOL OPERATOR
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(SurfaceElevated)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            listOf(
                Triple(0, "BLOCK EXPLORER", "feed_explorer_mode_btn"),
                Triple(2, "CORE RELEASES", "feed_rbb_github_mode_btn")
            ).forEach { (idx, label, tag) ->
                val selected = explorerMode == idx
                val accent = if (idx == 2) WhaleGold else NeonCyan
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 42.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (selected) accent else SurfaceDark)
                        .border(
                            width = 1.dp,
                            color = if (selected) accent else BorderSubtle,
                            shape = RoundedCornerShape(8.dp)
                        )
                        .clickable { explorerMode = idx }
                        .padding(horizontal = 8.dp, vertical = 8.dp)
                        .testTag(tag)
                ) {
                    Text(
                        text = label,
                        color = if (selected) OnAccentPrimary else TextSecondary,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Black,
                        fontSize = 12.sp,
                        softWrap = true
                    )
                }
            }
        }
        HorizontalDivider(thickness = 0.5.dp, color = BorderSubtle.copy(alpha = 0.7f))

        if (explorerMode == 2) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(SurfaceDark)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                listOf(
                    Triple(0, "LIVE GITHUB & PROGRESS", "explorer_rbb_live_btn"),
                    Triple(2, "PROTOCOL DELIVERABLES", "explorer_rbb_deliverables_btn")
                ).forEach { (sec, lbl, tag) ->
                    val active = explorerRbbSection == sec
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 38.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .background(if (active) WhaleGold.copy(alpha = 0.22f) else SurfaceElevated)
                            .border(
                                width = 1.dp,
                                color = if (active) WhaleGold else BorderSubtle,
                                shape = RoundedCornerShape(7.dp)
                            )
                            .clickable { explorerRbbSection = sec }
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                            .testTag(tag)
                    ) {
                        Text(
                            text = lbl,
                            color = if (active) WhaleGold else TextSecondary,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = if (active) FontWeight.Black else FontWeight.Bold,
                            fontSize = 11.sp,
                            maxLines = Int.MAX_VALUE
                        )
                    }
                }
            }
            HorizontalDivider(thickness = 0.5.dp, color = BorderSubtle.copy(alpha = 0.6f))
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
                    .padding(horizontal = 10.dp, vertical = 8.dp)
                    .testTag("explorer_tab_scroll_container")
            ) {
                MobileBlockExplorerHost(viewModel = viewModel)
                Spacer(modifier = Modifier.height(18.dp))
            }
        }
    }
}

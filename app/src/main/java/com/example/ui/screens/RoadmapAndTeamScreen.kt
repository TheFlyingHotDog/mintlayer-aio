package com.example.ui.screens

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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Commit
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.automirrored.filled.MergeType
import androidx.compose.material.icons.filled.NewReleases
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.CoreDevelopmentItem
import com.example.data.model.CoreGitCommitItem
import com.example.data.model.CoreNodeReleaseInfo
import com.example.data.model.CoreReleaseHistoryItem
import com.example.data.model.CoreSubsystemProgress
import com.example.data.model.RoadmapMilestone
import com.example.data.model.RoadmapMilestoneStatus
import com.example.ui.components.DropdownMenu
import com.example.ui.components.DropdownMenuItem
import com.example.ui.components.TapToCopyIdentifier
import com.example.ui.components.currentCardSpacing
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.MintlayerGreen
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.PurpleAccent
import com.example.ui.theme.RobotoMonoFontFamily
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.AppThemeFlushCardShape
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WhaleGold
import com.example.ui.theme.appThemeTactileSurface
import com.example.ui.viewmodel.MintlayerSurveillanceViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class OfficialEcosystemChannel(
    val id: String,
    val title: String,
    val handleOrTag: String,
    val description: String,
    val httpsUrl: String
)

private val OFFICIAL_ECOSYSTEM_CHANNELS: List<OfficialEcosystemChannel> = listOf(
    OfficialEcosystemChannel(
        id = "x_mintlayer",
        title = "Mintlayer Official",
        handleOrTag = "@mintlayer • X",
        description = "Official protocol announcements, Core releases, and Mainnet updates.",
        httpsUrl = "https://x.com/mintlayer"
    ),
    OfficialEcosystemChannel(
        id = "x_rbblab",
        title = "RBB Lab",
        handleOrTag = "@rbblab • X",
        description = "Core engineering studio maintaining mintlayer-core, SDKs, and Explorer v2.",
        httpsUrl = "https://x.com/rbblab"
    ),
    OfficialEcosystemChannel(
        id = "x_enrico",
        title = "Enrico Rubboli",
        handleOrTag = "@enricorubboli • X",
        description = "Founder & CEO of Mintlayer and RBB Lab.",
        httpsUrl = "https://x.com/enricorubboli"
    ),
    OfficialEcosystemChannel(
        id = "x_anna",
        title = "Anna A. MacMillan",
        handleOrTag = "@AnnaMacMillan • X",
        description = "Co-Founder & COO of Mintlayer and RBB Lab.",
        httpsUrl = "https://x.com/AnnaMacMillan"
    ),
    OfficialEcosystemChannel(
        id = "gh_mintlayer",
        title = "Mintlayer GitHub Organization",
        handleOrTag = "github.com/mintlayer",
        description = "Source code, releases, and engineering issue trackers.",
        httpsUrl = "https://github.com/mintlayer"
    ),
    OfficialEcosystemChannel(
        id = "docs_mintlayer",
        title = "Mintlayer Developer Docs",
        handleOrTag = "docs.mintlayer.org",
        description = "Protocol documentation, SDKs, and API specifications.",
        httpsUrl = "https://docs.mintlayer.org"
    )
)

internal fun isSafeExternalHttpsUrl(rawUrl: String?): Boolean {
    val trimmed = rawUrl?.trim().orEmpty()
    if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() || it.code < 0x20 || it.code == 0x7F }) {
        return false
    }
    val parsed = runCatching { Uri.parse(trimmed) }.getOrNull() ?: return false
    if (!parsed.scheme.equals("https", ignoreCase = true)) return false
    val host = parsed.host?.trim().orEmpty()
    if (host.isEmpty() || !parsed.userInfo.isNullOrEmpty()) return false
    return true
}

@Composable
fun RoadmapAndTeamScreen(
    viewModel: MintlayerSurveillanceViewModel,
    selectedSection: Int = 0,
    modifier: Modifier = Modifier
) {
    val milestones by viewModel.roadmapMilestones.collectAsStateWithLifecycle()
    val selectedFilter by viewModel.selectedRoadmapFilter.collectAsStateWithLifecycle()
    val coreReleaseInfo by viewModel.coreNodeReleaseInfo.collectAsStateWithLifecycle()
    val isSyncing by viewModel.isSyncingRoadmap.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current

    var inAppWebModalTitle by rememberSaveable { mutableStateOf<String?>(null) }
    var inAppWebModalUrl by rememberSaveable { mutableStateOf<String?>(null) }
    var inAppWebModalIsChannels by rememberSaveable { mutableStateOf(false) }

    val openInAppViewer: (String, String, Boolean) -> Unit = { title, url, isChannels ->
        inAppWebModalTitle = title
        inAppWebModalUrl = url
        inAppWebModalIsChannels = isChannels
    }

    val openExternalUrl: (String) -> Unit = { url ->
        val safeUrl = url.trim()
        if (isSafeExternalHttpsUrl(safeUrl)) {
            runCatching {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(safeUrl)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
            }.onFailure {
                runCatching { uriHandler.openUri(safeUrl) }
            }
        }
    }

    val filteredMilestones = remember(milestones, selectedFilter) {
        if (selectedFilter == null) {
            milestones
        } else {
            milestones.filter { it.status == selectedFilter }
        }
    }

    val completedCount = remember(milestones) {
        milestones.count { it.status == RoadmapMilestoneStatus.COMPLETED }
    }
    val inProgressCount = remember(milestones) {
        milestones.count { it.status == RoadmapMilestoneStatus.IN_PROGRESS }
    }
    val upcomingCount = remember(milestones) {
        milestones.count { it.status == RoadmapMilestoneStatus.UPCOMING }
    }

    val spacing = currentCardSpacing()

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Transparent)
            .testTag("roadmap_and_team_screen"),
        contentPadding = PaddingValues(
            start = spacing.listContentPadding,
            end = spacing.listContentPadding,
            top = 4.dp,
            bottom = 28.dp
        ),
        verticalArrangement = Arrangement.spacedBy(spacing.cardVerticalGap)
    ) {
        if (selectedSection == 0) {
            // Section 0: RBB Lab Core Node, Engineering Stack & Live GitHub Tracker
            item(key = "roadmap_sync_header_card") {
                RoadmapLiveSyncHeaderCard(
                    coreReleaseInfo = coreReleaseInfo,
                    isSyncing = isSyncing,
                    onSyncNow = { viewModel.syncRoadmapAndCoreReleases() },
                    onPreviewOfficialRoadmapInApp = {
                        openInAppViewer(
                            "RBB LAB & MINTLAYER GITHUB ECOSYSTEM",
                            coreReleaseInfo.officialRoadmapUrl,
                            false
                        )
                    },
                    onOpenOfficialChannels = {
                        openInAppViewer(
                            "OFFICIAL X & ECOSYSTEM CHANNELS",
                            "https://x.com/mintlayer",
                            true
                        )
                    }
                )
            }

            item(key = "rbblab_engineering_matrix_card") {
                RbbLabEngineeringMatrixCard(
                    latestReleaseTag = coreReleaseInfo.latestReleaseTag,
                    onOpenRepoInApp = { title, url ->
                        openInAppViewer(title, url, false)
                    }
                )
            }

            item(key = "core_node_release_tracker_card") {
                CoreNodeReleaseTrackerCard(
                    releaseInfo = coreReleaseInfo,
                    isSyncing = isSyncing,
                    onSyncNow = { viewModel.syncRoadmapAndCoreReleases() },
                    onOpenInAppUrl = { title, url ->
                        openInAppViewer(title, url, false)
                    }
                )
            }
        }

        if (selectedSection == 2) {
            // Section 2: RBB Lab Deliverables & Protocol Log with Dropdown Status Filter
            item(key = "roadmap_timeline_header_and_filters") {
                RoadmapTimelineFilterBar(
                    totalCount = milestones.size,
                    completedCount = completedCount,
                    inProgressCount = inProgressCount,
                    upcomingCount = upcomingCount,
                    selectedFilter = selectedFilter,
                    onSelectFilter = { viewModel.setRoadmapFilter(it) }
                )
            }

            items(filteredMilestones, key = { it.id }) { milestone ->
                RoadmapMilestoneCard(
                    milestone = milestone,
                    onOpenSourceInApp = {
                        openInAppViewer(
                            milestone.title,
                            milestone.sourceUrl,
                            false
                        )
                    }
                )
            }
        }
    }

    if (inAppWebModalUrl != null && inAppWebModalTitle != null) {
        InAppWebPreviewDialog(
            title = inAppWebModalTitle!!,
            url = inAppWebModalUrl!!,
            isOfficialChannelsMode = inAppWebModalIsChannels,
            coreReleaseInfo = coreReleaseInfo,
            onSyncReleases = { viewModel.syncRoadmapAndCoreReleases() },
            onSwitchUrl = { newTitle, newUrl, isChannels ->
                inAppWebModalTitle = newTitle
                inAppWebModalUrl = newUrl
                inAppWebModalIsChannels = isChannels
            },
            onOpenExternalUrl = { targetUrl -> openExternalUrl(targetUrl) },
            onDismiss = {
                inAppWebModalTitle = null
                inAppWebModalUrl = null
                inAppWebModalIsChannels = false
            }
        )
    }
}

@Composable
private fun RoadmapLiveSyncHeaderCard(
    coreReleaseInfo: CoreNodeReleaseInfo,
    isSyncing: Boolean,
    onSyncNow: () -> Unit,
    onPreviewOfficialRoadmapInApp: () -> Unit,
    onOpenOfficialChannels: () -> Unit
) {
    val formattedSyncTime = remember(coreReleaseInfo.lastSyncedTimestamp) {
        SimpleDateFormat("MMM dd, HH:mm:ss", Locale.US).format(Date(coreReleaseInfo.lastSyncedTimestamp))
    }

    val spacing = currentCardSpacing()

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .appThemeTactileSurface(shape = AppThemeFlushCardShape)
            .testTag("roadmap_live_sync_banner"),
        shape = AppThemeFlushCardShape,
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = CardDefaults.outlinedCardBorder().copy(
            brush = SolidColor(NeonCyan.copy(alpha = 0.55f))
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(spacing.cardInternalPadding),
            verticalArrangement = Arrangement.spacedBy(spacing.sectionSpacing)
        ) {
            // Stacked Header Title + Status Badge (Zero horizontal collision)
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.Default.Timeline,
                        contentDescription = null,
                        tint = NeonCyan,
                        modifier = Modifier.size(19.dp)
                    )
                    Text(
                        text = "RBB LAB CORE & TEAM X HUB",
                        color = NeonCyan,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        softWrap = true,
                        modifier = Modifier.weight(1f)
                    )
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(MintlayerGreen.copy(alpha = 0.16f))
                        .border(1.dp, MintlayerGreen.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = if (isSyncing) "STATUS: SYNCING..." else "STATUS: RBB LAB GITHUB LIVE",
                        color = MintlayerGreen,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        softWrap = true
                    )
                }
            }

            // Website Roadmap Retirement Notice + RBB Lab Transition Banner
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(WhaleGold.copy(alpha = 0.12f))
                    .border(1.dp, WhaleGold.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "WEBSITE ROADMAP RETIRED -> RBB LAB GITHUB TRACKING",
                    color = WhaleGold,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    softWrap = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = "mintlayer.org retired its static website roadmap after Core Milestones #1–#4 (Mainnet, Staking, MLS-01, Atomic Swaps & Orders V2) launched on-chain and the ERC-20 migration portal closed (Nov 1, 2026). All active RBB Lab (rbblab.com) engineering now tracks live via github.com/mintlayer (${coreReleaseInfo.latestReleaseTag}).",
                    color = TextPrimary,
                    fontSize = 14.sp,
                    lineHeight = 19.sp
                )
            }

            // Stacked Sync Timestamp + Release SHA Summary Box
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(SurfaceElevated)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (isSyncing) WhaleGold else MintlayerGreen)
                    )
                    Text(
                        text = "LAST SYNC: $formattedSyncTime",
                        color = TextPrimary,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp,
                        softWrap = true,
                        modifier = Modifier.weight(1f)
                    )
                }

                TapToCopyIdentifier(
                    rawValue = coreReleaseInfo.latestCommitHash,
                    displayValue = "RELEASE: ${coreReleaseInfo.latestReleaseTag} • HEAD #${coreReleaseInfo.latestCommitHash}",
                    copyLabel = "HEAD Commit SHA",
                    color = NeonCyan,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    isBech32m = false,
                    modifier = Modifier.testTag("copy_roadmap_header_commit_sha")
                )
            }

            // Consolidated Quick Actions & Inspector Dropdown Menu (Replaces 3-row button stack)
            var showActionsDropdown by remember { mutableStateOf(false) }
            Box(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 42.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(NeonCyan.copy(alpha = 0.16f))
                        .border(1.dp, NeonCyan, RoundedCornerShape(8.dp))
                        .clickable { showActionsDropdown = true }
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                        .testTag("roadmap_actions_dropdown_btn"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = if (isSyncing) "SYNCING RBB LAB & CORE..." else "RBB LAB & GITHUB QUICK ACTIONS",
                        color = NeonCyan,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        softWrap = true,
                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                    )
                    Icon(
                        imageVector = Icons.Default.ExpandMore,
                        contentDescription = "Expand Actions",
                        tint = NeonCyan,
                        modifier = Modifier.size(18.dp)
                    )
                }

                DropdownMenu(
                    expanded = showActionsDropdown,
                    onDismissRequest = { showActionsDropdown = false },
                    modifier = Modifier
                        .widthIn(min = 288.dp, max = 364.dp)
                        .background(SurfaceElevated)
                        .border(1.dp, BorderSubtle, RoundedCornerShape(10.dp))
                ) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = if (isSyncing) "SYNCING RBB LAB & CORE..." else "SYNC RBB LAB & CORE RELEASES",
                                color = NeonCyan,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                softWrap = true
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = null,
                                tint = NeonCyan,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        onClick = {
                            showActionsDropdown = false
                            onSyncNow()
                        },
                        modifier = Modifier.testTag("roadmap_sync_now_btn")
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = "OPEN RBB LAB & GITHUB INSPECTOR",
                                color = WhaleGold,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                softWrap = true
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.Language,
                                contentDescription = null,
                                tint = WhaleGold,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        onClick = {
                            showActionsDropdown = false
                            onPreviewOfficialRoadmapInApp()
                        },
                        modifier = Modifier.testTag("roadmap_in_app_preview_btn")
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = "OFFICIAL X & ECOSYSTEM LINKS",
                                color = PurpleAccent,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                softWrap = true
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.Forum,
                                contentDescription = null,
                                tint = PurpleAccent,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        onClick = {
                            showActionsDropdown = false
                            onOpenOfficialChannels()
                        },
                        modifier = Modifier.testTag("roadmap_in_app_x_hub_btn")
                    )
                }
            }
        }
    }
}

private data class RbbLabRepoSpec(
    val repoName: String,
    val badge: String,
    val summary: String,
    val url: String
)

@Composable
private fun RbbLabEngineeringMatrixCard(
    latestReleaseTag: String,
    onOpenRepoInApp: (String, String) -> Unit
) {
    val spacing = currentCardSpacing()
    val repos = remember(latestReleaseTag) {
        listOf(
            RbbLabRepoSpec(
                repoName = "mintlayer/mintlayer-core",
                badge = "RUST NODE • $latestReleaseTag",
                summary = "Core Bitcoin-interoperable PoS node, Orders V2 DEX, HTLC atomic swaps, Ledger Hardware Wallet Beta, wallet-cli MCP AI server (#1521) & mempool cluster limits.",
                url = "https://github.com/mintlayer/mintlayer-core"
            ),
            RbbLabRepoSpec(
                repoName = "Mintlayer MCP & AI Agent Stack",
                badge = "MCP SERVERS & LLMS.TXT",
                summary = "Hosted Docs MCP (docs.mintlayer.org/mcp: list_docs, search_docs, get_doc_page), llms.txt & wallet-cli stdio MCP server powering accountable AI agents.",
                url = "https://docs.mintlayer.org/mcp"
            ),
            RbbLabRepoSpec(
                repoName = "mintlayer/mintlayer-connect-sdk",
                badge = "DEX & HTLC SDK",
                summary = "TypeScript dApp & DEX SDK powering 1-to-1 Native BTC <-> ML HTLC atomic swaps, Orderbook fills, and AI agent tool execution.",
                url = "https://github.com/mintlayer/mintlayer-connect-sdk"
            ),
            RbbLabRepoSpec(
                repoName = "mintlayer/go-sdk • rust-sdk • python-sdk",
                badge = "MULTI-LANG SDKS",
                summary = "CGO-free Go SDK, native Rust FFI bindings, and Python wheels for custody, exchange nodes, and automated market-making agents.",
                url = "https://github.com/mintlayer/go-sdk"
            ),
            RbbLabRepoSpec(
                repoName = "mintlayer/explorer & API Server v2",
                badge = "NEXT.JS + POSTGRES",
                summary = "Modernized Mainnet & Testnet Block Explorers + api-server.mintlayer.org/api/v2 indexer verified with live mtc1/mordr1/mshc1 telemetry.",
                url = "https://github.com/mintlayer/explorer"
            ),
            RbbLabRepoSpec(
                repoName = "mintlayer/rust-sdk (UniFFI Mobile Bindings)",
                badge = "KOTLIN & SWIFT SDK",
                summary = "Native Android (.aar) and iOS (.xcframework) UniFFI bindings generated directly from Rust SDK for keys, Bech32m addresses, and signing.",
                url = "https://docs.mintlayer.org/docs/build/sdks/mobile-bindings/"
            )
        )
    }

    var selectedRepoIndex by rememberSaveable { mutableIntStateOf(0) }
    var showRepoDropdown by remember { mutableStateOf(false) }
    val activeRepo = repos.getOrElse(selectedRepoIndex) { repos.first() }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .appThemeTactileSurface(shape = AppThemeFlushCardShape)
            .testTag("rbblab_engineering_matrix_card"),
        shape = AppThemeFlushCardShape,
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = CardDefaults.outlinedCardBorder().copy(
            brush = SolidColor(MintlayerGreen.copy(alpha = 0.55f))
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(spacing.cardInternalPadding),
            verticalArrangement = Arrangement.spacedBy(spacing.sectionSpacing)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Default.Verified,
                    contentDescription = null,
                    tint = MintlayerGreen,
                    modifier = Modifier.size(19.dp)
                )
                Text(
                    text = "RBB LAB (RBBLAB.COM) ENGINEERING STACK",
                    color = MintlayerGreen,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    softWrap = true,
                    modifier = Modifier.weight(1f)
                )
            }

            // Repository Dropdown Selector
            Box(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 42.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(SurfaceElevated)
                        .border(1.dp, MintlayerGreen.copy(alpha = 0.65f), RoundedCornerShape(8.dp))
                        .clickable { showRepoDropdown = true }
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                        .testTag("rbblab_repo_dropdown_btn"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "REPO: ${activeRepo.repoName}",
                        color = NeonCyan,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        softWrap = true,
                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                    )
                    Icon(
                        imageVector = Icons.Default.ExpandMore,
                        contentDescription = "Select RBB Lab Repository",
                        tint = MintlayerGreen,
                        modifier = Modifier.size(18.dp)
                    )
                }

                DropdownMenu(
                    expanded = showRepoDropdown,
                    onDismissRequest = { showRepoDropdown = false },
                    modifier = Modifier
                        .widthIn(min = 288.dp, max = 364.dp)
                        .background(SurfaceElevated)
                        .border(1.dp, BorderSubtle, RoundedCornerShape(10.dp))
                ) {
                    repos.forEachIndexed { idx, repo ->
                        val isSelected = selectedRepoIndex == idx
                        DropdownMenuItem(
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = repo.repoName,
                                        color = if (isSelected) NeonCyan else TextPrimary,
                                        fontFamily = RobotoMonoFontFamily,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp,
                                        softWrap = true
                                    )
                                    Text(
                                        text = repo.badge,
                                        color = MintlayerGreen,
                                        fontFamily = RobotoMonoFontFamily,
                                        fontSize = 14.sp,
                                        softWrap = true
                                    )
                                }
                            },
                            trailingIcon = if (isSelected) {
                                {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = null,
                                        tint = NeonCyan,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            } else null,
                            onClick = {
                                selectedRepoIndex = idx
                                showRepoDropdown = false
                            }
                        )
                    }
                }
            }

            // Focused Active Repository Detail Card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(SurfaceElevated)
                    .border(1.dp, BorderSubtle, RoundedCornerShape(8.dp))
                    .clickable { onOpenRepoInApp(activeRepo.repoName.uppercase(), activeRepo.url) }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                @OptIn(ExperimentalLayoutApi::class)
                FlowRow(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = activeRepo.repoName,
                        color = NeonCyan,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        softWrap = true
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(MintlayerGreen.copy(alpha = 0.16f))
                            .padding(horizontal = 7.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = activeRepo.badge,
                            color = MintlayerGreen,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            softWrap = true
                        )
                    }
                }
                Text(
                    text = activeRepo.summary,
                    color = TextPrimary,
                    fontSize = 14.sp,
                    lineHeight = 19.sp
                )
                Text(
                    text = "TAP TO INSPECT REPOSITORY IN-APP",
                    color = MintlayerGreen,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
            }
        }
    }
}

@Composable
private fun CoreNodeReleaseTrackerCard(
    releaseInfo: CoreNodeReleaseInfo,
    isSyncing: Boolean,
    onSyncNow: () -> Unit,
    onOpenInAppUrl: (String, String) -> Unit
) {
    // 0: COMMITS, 1: RELEASES, 2: PRs & DEV, 3: REPO VIEW
    var selectedDevTab by rememberSaveable { mutableIntStateOf(0) }
    var inlineRepoUrl by rememberSaveable {
        mutableStateOf("https://github.com/mintlayer/mintlayer-core/commits/master")
    }

    val spacing = currentCardSpacing()

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .appThemeTactileSurface(shape = AppThemeFlushCardShape)
            .testTag("core_node_release_tracker_card"),
        shape = AppThemeFlushCardShape,
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = CardDefaults.outlinedCardBorder().copy(
            brush = SolidColor(MintlayerGreen.copy(alpha = 0.55f))
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(spacing.cardInternalPadding),
            verticalArrangement = Arrangement.spacedBy(spacing.sectionSpacing)
        ) {
            // Card Header Stacked Above Release Badge (Zero horizontal collision)
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.Default.NewReleases,
                        contentDescription = null,
                        tint = MintlayerGreen,
                        modifier = Modifier.size(19.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "CORE NODE RELEASE TRACKER",
                            color = MintlayerGreen,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            softWrap = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            text = "mintlayer-core • Commits, Releases & PRs",
                            color = TextSecondary,
                            fontSize = 14.sp
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(MintlayerGreen.copy(alpha = 0.16f))
                        .border(1.dp, MintlayerGreen, RoundedCornerShape(6.dp))
                        .clickable { onSyncNow() }
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = if (isSyncing) "SYNCING..." else "TAG: ${releaseInfo.latestReleaseTag} (TAP TO SYNC)",
                        color = MintlayerGreen,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        softWrap = true
                    )
                }
            }

            // Full-Width Stacked Metric Pills (Label Stacked Above Value)
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                UniformReleaseMetricPill(
                    label = "LATEST MAINNET RELEASE",
                    value = releaseInfo.latestReleaseTag,
                    valueColor = MintlayerGreen,
                    modifier = Modifier.fillMaxWidth()
                )
                UniformReleaseMetricPill(
                    label = "RELEASE PUBLISHED DATE",
                    value = releaseInfo.publishedDateLabel,
                    valueColor = NeonCyan,
                    modifier = Modifier.fillMaxWidth()
                )
                UniformReleaseMetricPill(
                    label = "MASTER BRANCH HEAD SHA",
                    value = "#${releaseInfo.latestCommitHash}",
                    valueColor = WhaleGold,
                    modifier = Modifier.fillMaxWidth()
                )
                UniformReleaseMetricPill(
                    label = "ACTIVE ENGINEERING PRs",
                    value = "${releaseInfo.activeDevelopments.size} Active PRs",
                    valueColor = PurpleAccent,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // Headline Release + Head Commit Summary Box (Natural multi-line wrap)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(SurfaceElevated)
                    .border(1.dp, BorderSubtle, RoundedCornerShape(8.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = releaseInfo.releaseTitle,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    lineHeight = 20.sp
                )
                Text(
                    text = releaseInfo.releaseNotesSummary,
                    color = TextSecondary,
                    fontSize = 14.sp,
                    lineHeight = 19.sp
                )
                Spacer(modifier = Modifier.height(2.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Code,
                        contentDescription = null,
                        tint = WhaleGold,
                        modifier = Modifier
                            .padding(top = 2.dp)
                            .size(16.dp)
                    )
                    Text(
                        text = "HEAD (${releaseInfo.latestCommitHash}): ${releaseInfo.latestCommitMessage}",
                        color = WhaleGold,
                        fontFamily = RobotoMonoFontFamily,
                        fontSize = 14.sp,
                        lineHeight = 18.sp,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Visual Milestone Progress Bar & 4-Stage Release Pipeline Timeline Indicator
            CoreMilestoneProgressAndPipelineBanner(
                releaseInfo = releaseInfo,
                isExpandedInPrTab = selectedDevTab == 2,
                onClickInspectDevelopments = { selectedDevTab = 2 }
            )

            // Consolidated Core Engineering View Dropdown Menu (Replaces 4-row stacked chip block)
            var showDevViewDropdown by remember { mutableStateOf(false) }
            val devViewOptions = listOf(
                Triple("RECENT MASTER COMMITS (${releaseInfo.recentCommits.size})", WhaleGold, "core_tracker_tab_commits"),
                Triple("RELEASE HISTORY & TAGS (${releaseInfo.releaseHistory.size})", MintlayerGreen, "core_tracker_tab_releases"),
                Triple("ACTIVE PRs & DEVELOPMENTS (${releaseInfo.activeDevelopments.size})", PurpleAccent, "core_tracker_tab_prs"),
                Triple("INLINE GITHUB REPO INSPECTOR", NeonCyan, "core_tracker_tab_repo")
            )
            val (activeDevLabel, activeDevColor, _) = devViewOptions.getOrElse(selectedDevTab) { devViewOptions.first() }

            Box(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 42.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(activeDevColor.copy(alpha = 0.18f))
                        .border(1.dp, activeDevColor, RoundedCornerShape(8.dp))
                        .clickable { showDevViewDropdown = true }
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                        .testTag("core_tracker_view_dropdown_btn"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "VIEW: $activeDevLabel",
                        color = activeDevColor,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        softWrap = true,
                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                    )
                    Icon(
                        imageVector = Icons.Default.ExpandMore,
                        contentDescription = "Switch Core Tracker View",
                        tint = activeDevColor,
                        modifier = Modifier.size(18.dp)
                    )
                }

                DropdownMenu(
                    expanded = showDevViewDropdown,
                    onDismissRequest = { showDevViewDropdown = false },
                    modifier = Modifier
                        .widthIn(min = 288.dp, max = 364.dp)
                        .background(SurfaceElevated)
                        .border(1.dp, BorderSubtle, RoundedCornerShape(10.dp))
                ) {
                    devViewOptions.forEachIndexed { idx, (label, color, tag) ->
                        val isSelected = selectedDevTab == idx
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = label,
                                    color = if (isSelected) color else TextPrimary,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                    fontSize = 14.sp,
                                    softWrap = true
                                )
                            },
                            trailingIcon = if (isSelected) {
                                {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = null,
                                        tint = color,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            } else null,
                            onClick = {
                                selectedDevTab = idx
                                showDevViewDropdown = false
                            },
                            modifier = Modifier.testTag(tag)
                        )
                    }
                }
            }

            // Sub-Tab Content Window
            when (selectedDevTab) {
                0 -> {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        releaseInfo.recentCommits.forEach { commit ->
                            CoreCommitRowCard(
                                commit = commit,
                                onInspectCommitInApp = {
                                    inlineRepoUrl = commit.commitUrl
                                    onOpenInAppUrl(
                                        "COMMIT #${commit.sha} • ${commit.subsystemTag}",
                                        commit.commitUrl
                                    )
                                }
                            )
                        }
                    }
                }
                1 -> {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        releaseInfo.releaseHistory.forEach { release ->
                            CoreReleaseHistoryCard(
                                item = release,
                                onInspectReleaseInApp = {
                                    inlineRepoUrl = release.releaseUrl
                                    onOpenInAppUrl(
                                        "RELEASE ${release.tag} CHANGELOG",
                                        release.releaseUrl
                                    )
                                }
                            )
                        }
                    }
                }
                2 -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("core_active_developments_tab_content"),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (releaseInfo.subsystemProgress.isNotEmpty()) {
                            CoreSubsystemProgressBreakdownCard(
                                subsystems = releaseInfo.subsystemProgress
                            )
                        }

                        releaseInfo.activeDevelopments.forEach { dev ->
                            CoreActiveDevelopmentCard(
                                item = dev,
                                onInspectDevInApp = {
                                    inlineRepoUrl = dev.url
                                    onOpenInAppUrl(
                                        "${dev.prNumber} • ${dev.subsystemTag}",
                                        dev.url
                                    )
                                }
                            )
                        }
                    }
                }
                else -> {
                    InlineGithubRepoWebViewSection(
                        currentUrl = inlineRepoUrl,
                        releaseInfo = releaseInfo,
                        onSelectQuickUrl = { inlineRepoUrl = it },
                        onOpenItemInApp = { itemTitle, itemUrl ->
                            inlineRepoUrl = itemUrl
                            onOpenInAppUrl(itemTitle, itemUrl)
                        },
                        onExpandFullScreen = {
                            onOpenInAppUrl(
                                "MINTLAYER-CORE GITHUB REPOSITORY",
                                inlineRepoUrl
                            )
                        }
                    )
                }
            }

            // Bottom Action Button: Open Live GitHub Releases / Repo In-App
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(MintlayerGreen.copy(alpha = 0.14f))
                    .border(1.dp, MintlayerGreen.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                    .clickable {
                        onOpenInAppUrl(
                            "MINTLAYER-CORE RELEASES & COMMITS",
                            releaseInfo.githubReleaseUrl.ifBlank { "https://github.com/mintlayer/mintlayer-core/releases" }
                        )
                    }
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                    .testTag("open_github_releases_btn"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "OPEN FULL GITHUB VIEWER",
                    color = MintlayerGreen,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    softWrap = true,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Icon(
                    imageVector = Icons.Default.Fullscreen,
                    contentDescription = "Open GitHub Viewer In-App",
                    tint = MintlayerGreen,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun CoreDevSubTabChip(
    label: String,
    isSelected: Boolean,
    activeColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (isSelected) activeColor.copy(alpha = 0.20f) else SurfaceElevated)
            .border(
                width = 1.dp,
                color = if (isSelected) activeColor else BorderSubtle,
                shape = RoundedCornerShape(8.dp)
            )
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 9.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Text(
            text = label,
            color = if (isSelected) activeColor else TextSecondary,
            fontFamily = RobotoMonoFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 14.sp,
            softWrap = true,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CoreCommitRowCard(
    commit: CoreGitCommitItem,
    onInspectCommitInApp: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(SurfaceElevated)
            .border(1.dp, BorderSubtle, RoundedCornerShape(8.dp))
            .clickable { onInspectCommitInApp() }
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // Wrapped Commit Header: SHA + Subsystem Tag (never squeezes tag vertically)
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Commit,
                    contentDescription = null,
                    tint = WhaleGold,
                    modifier = Modifier.size(16.dp)
                )
                TapToCopyIdentifier(
                    rawValue = commit.sha,
                    displayValue = "COMMIT #${commit.sha}",
                    copyLabel = "Commit SHA",
                    color = WhaleGold,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Bold,
                    isBech32m = false,
                    fillWidth = false,
                    modifier = Modifier.testTag("copy_commit_sha_${commit.sha}")
                )
            }

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(5.dp))
                    .background(NeonCyan.copy(alpha = 0.14f))
                    .border(1.dp, NeonCyan.copy(alpha = 0.5f), RoundedCornerShape(5.dp))
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            ) {
                Text(
                    text = commit.subsystemTag,
                    color = NeonCyan,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.5.sp,
                    softWrap = true
                )
            }
        }

        Text(
            text = "${commit.authorName} • ${commit.dateLabel}",
            color = TextSecondary,
            fontFamily = RobotoMonoFontFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 14.sp
        )

        Text(
            text = commit.message,
            color = TextPrimary,
            fontSize = 14.sp,
            lineHeight = 19.sp
        )

        Text(
            text = "TAP TO VIEW COMMIT DIFF IN-APP",
            color = NeonCyan,
            fontFamily = RobotoMonoFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 14.sp
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CoreReleaseHistoryCard(
    item: CoreReleaseHistoryItem,
    onInspectReleaseInApp: () -> Unit
) {
    val badgeColor = if (item.isLatest) MintlayerGreen else NeonCyan
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(SurfaceElevated)
            .border(1.dp, badgeColor.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
            .clickable { onInspectReleaseInApp() }
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = "${item.tag} • ${item.dateLabel}",
                color = badgeColor,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                softWrap = true,
                modifier = Modifier.padding(end = 8.dp)
            )

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(5.dp))
                    .background(badgeColor.copy(alpha = 0.16f))
                    .border(1.dp, badgeColor, RoundedCornerShape(5.dp))
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            ) {
                Text(
                    text = if (item.isLatest) "LATEST" else "ARCHIVED",
                    color = badgeColor,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.5.sp,
                    softWrap = true
                )
            }
        }

        Text(
            text = item.title,
            color = TextPrimary,
            fontWeight = FontWeight.Bold,
            fontSize = 14.5.sp,
            lineHeight = 20.sp
        )

        item.changelogPoints.forEach { bullet ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top
            ) {
                Box(
                    modifier = Modifier
                        .padding(top = 7.dp)
                        .size(5.dp)
                        .clip(CircleShape)
                        .background(badgeColor)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = bullet,
                    color = TextSecondary,
                    fontSize = 14.sp,
                    lineHeight = 19.sp,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CoreMilestoneProgressAndPipelineBanner(
    releaseInfo: CoreNodeReleaseInfo,
    isExpandedInPrTab: Boolean,
    onClickInspectDevelopments: () -> Unit
) {
    val stages = remember {
        listOf(
            "1. CORE DEV",
            "2. QA AUDIT",
            "3. TESTNET RC",
            "4. MAINNET"
        )
    }
    val clampedProgress = releaseInfo.milestoneProgressPercent.coerceIn(5, 100)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(SurfaceElevated)
            .border(
                width = 1.dp,
                color = if (isExpandedInPrTab) PurpleAccent.copy(alpha = 0.75f) else NeonCyan.copy(alpha = 0.55f),
                shape = RoundedCornerShape(10.dp)
            )
            .clickable { onClickInspectDevelopments() }
            .padding(12.dp)
            .testTag("core_milestone_progress_banner"),
        verticalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        // Stacked Milestone Title Above Progress Badge (Zero horizontal collision)
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Default.Timeline,
                    contentDescription = null,
                    tint = NeonCyan,
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .size(18.dp)
                )
                Text(
                    text = "MILESTONE: ${releaseInfo.currentMilestoneTitle}",
                    color = TextPrimary,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    lineHeight = 19.sp,
                    modifier = Modifier.weight(1f)
                )
            }

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(MintlayerGreen.copy(alpha = 0.18f))
                    .border(1.dp, MintlayerGreen, RoundedCornerShape(6.dp))
                    .padding(horizontal = 10.dp, vertical = 4.dp)
                    .testTag("core_milestone_progress_percent_badge")
            ) {
                Text(
                    text = "$clampedProgress% COMPLETE • ${releaseInfo.mergedPrCount}/${releaseInfo.totalMilestonePrCount} PRs MERGED",
                    color = MintlayerGreen,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    softWrap = true
                )
            }
        }

        // Row 2: Visual Milestone Progress Bar with Segmented Fill
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(10.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(ObsidianBackground)
                .border(1.dp, BorderSubtle, RoundedCornerShape(5.dp))
                .testTag("core_milestone_progress_bar")
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction = clampedProgress / 100f)
                    .height(10.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(
                        if (clampedProgress >= 95) MintlayerGreen else NeonCyan
                    )
            )
        }

        // Row 3: 4-Stage Release Pipeline Timeline Indicator Stacked in Full-Width Single-Column Rows
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("core_milestone_pipeline_timeline"),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            stages.forEachIndexed { idx, stageTitle ->
                val isCompleted = idx < releaseInfo.milestoneStageIndex
                val isCurrent = idx == releaseInfo.milestoneStageIndex
                val stageColor = when {
                    isCompleted -> MintlayerGreen
                    isCurrent -> NeonCyan
                    else -> WhaleGold
                }
                val stageBg = when {
                    isCompleted -> MintlayerGreen.copy(alpha = 0.15f)
                    isCurrent -> NeonCyan.copy(alpha = 0.22f)
                    else -> ObsidianBackground
                }
                val statusPrefix = when {
                    isCompleted -> "✓ "
                    isCurrent -> "● "
                    else -> "○ "
                }
                val statusLabel = when {
                    isCompleted -> "COMPLETED"
                    isCurrent -> "ACTIVE STAGE"
                    else -> "UPCOMING"
                }

                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(stageBg)
                        .border(
                            width = 1.dp,
                            color = if (isCompleted || isCurrent) stageColor else BorderSubtle,
                            shape = RoundedCornerShape(8.dp)
                        )
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "$statusPrefix$stageTitle",
                        color = if (isCompleted || isCurrent) stageColor else TextPrimary,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.5.sp,
                        softWrap = true,
                        modifier = Modifier.padding(end = 8.dp)
                    )
                    Text(
                        text = statusLabel,
                        color = if (isCompleted || isCurrent) stageColor else TextSecondary,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.5.sp,
                        softWrap = true
                    )
                }
            }
        }

        // Stacked Active Stage Status Label + Interactive Hint (Zero horizontal collision)
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = "STAGE: ${releaseInfo.milestoneStageLabel}",
                color = NeonCyan,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                lineHeight = 18.sp
            )
            Text(
                text = if (isExpandedInPrTab) "PRs & TRACKS DISPLAYED BELOW" else "TAP BANNER FOR PR BREAKDOWN",
                color = PurpleAccent,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CoreSubsystemProgressBreakdownCard(
    subsystems: List<CoreSubsystemProgress>
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(ObsidianBackground)
            .border(1.dp, PurpleAccent.copy(alpha = 0.50f), RoundedCornerShape(8.dp))
            .padding(12.dp)
            .testTag("core_subsystem_progress_breakdown_card"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = "SUBSYSTEM COMPLETION BREAKDOWN",
                color = PurpleAccent,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp
            )
            Text(
                text = "${subsystems.size} ENGINEERING TRACKS MONITORED",
                color = NeonCyan,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp
            )
        }

        subsystems.forEach { sub ->
            val trackColor = when {
                sub.progressPercent >= 90 -> MintlayerGreen
                sub.progressPercent >= 80 -> NeonCyan
                else -> PurpleAccent
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp))
                    .background(SurfaceElevated)
                    .border(1.dp, BorderSubtle, RoundedCornerShape(6.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = sub.subsystemTag,
                        color = trackColor,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.5.sp,
                        softWrap = true,
                        modifier = Modifier.padding(end = 8.dp)
                    )
                    Text(
                        text = "${sub.progressPercent}% DONE",
                        color = trackColor,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        softWrap = true
                    )
                }

                Text(
                    text = sub.name,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    lineHeight = 19.sp
                )

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(7.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(ObsidianBackground)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(fraction = (sub.progressPercent / 100f).coerceIn(0.05f, 1f))
                            .height(7.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(trackColor)
                    )
                }

                Text(
                    text = sub.statusSummary,
                    color = TextSecondary,
                    fontFamily = RobotoMonoFontFamily,
                    fontSize = 14.sp,
                    lineHeight = 18.sp
                )
            }
        }
    }
}

@Composable
private fun CoreActiveDevelopmentCard(
    item: CoreDevelopmentItem,
    onInspectDevInApp: () -> Unit
) {
    val isMerged = item.statusTag.contains("MERGED") || item.progressPercent >= 100
    val statusColor = when {
        isMerged -> MintlayerGreen
        item.progressPercent >= 85 -> NeonCyan
        else -> PurpleAccent
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(SurfaceElevated)
            .border(1.dp, statusColor.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
            .clickable { onInspectDevInApp() }
            .padding(12.dp)
            .testTag("core_active_dev_card_${item.id}"),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        // Stacked PR Metadata + Status Tag (Zero horizontal collision)
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.MergeType,
                    contentDescription = null,
                    tint = statusColor,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = "${item.prNumber} • ${item.authorHandle} • ${item.updatedLabel}",
                    color = statusColor,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    softWrap = true,
                    modifier = Modifier.weight(1f)
                )
            }

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(5.dp))
                    .background(statusColor.copy(alpha = 0.16f))
                    .border(1.dp, statusColor, RoundedCornerShape(5.dp))
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            ) {
                Text(
                    text = "${item.statusTag} • ${item.subsystemTag}",
                    color = statusColor,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    softWrap = true
                )
            }
        }

        Text(
            text = item.title,
            color = TextPrimary,
            fontWeight = FontWeight.Bold,
            fontSize = 14.5.sp,
            lineHeight = 20.sp
        )

        // Individual PR Progress Bar & Timeline Stage Indicator (Stacked label + percent)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(6.dp))
                .background(ObsidianBackground)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Text(
                text = item.pipelineStageLabel,
                color = statusColor,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                lineHeight = 18.sp
            )
            Text(
                text = "${item.progressPercent}% COMPLETE",
                color = TextPrimary,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(7.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(SurfaceElevated)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction = (item.progressPercent / 100f).coerceIn(0.05f, 1f))
                        .height(7.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(statusColor)
                )
            }
        }

        Text(
            text = item.summary,
            color = TextSecondary,
            fontSize = 14.sp,
            lineHeight = 19.sp
        )
    }
}

@Composable
private fun InlineGithubRepoWebViewSection(
    currentUrl: String,
    releaseInfo: CoreNodeReleaseInfo,
    onSelectQuickUrl: (String) -> Unit,
    onOpenItemInApp: (String, String) -> Unit,
    onExpandFullScreen: () -> Unit
) {
    val isReleases = currentUrl.contains("/releases")
    val isPulls = currentUrl.contains("/pulls") || currentUrl.contains("/pull/")

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(SurfaceElevated)
            .border(1.dp, NeonCyan.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            CoreDevSubTabChip(
                label = "VIEW MASTER BRANCH COMMITS",
                isSelected = !isReleases && !isPulls,
                activeColor = NeonCyan,
                onClick = { onSelectQuickUrl("https://github.com/mintlayer/mintlayer-core/commits/master") },
                modifier = Modifier.fillMaxWidth()
            )
            CoreDevSubTabChip(
                label = "VIEW CORE NODE RELEASES",
                isSelected = isReleases,
                activeColor = MintlayerGreen,
                onClick = { onSelectQuickUrl("https://github.com/mintlayer/mintlayer-core/releases") },
                modifier = Modifier.fillMaxWidth()
            )
            CoreDevSubTabChip(
                label = "VIEW ACTIVE PULL REQUESTS",
                isSelected = isPulls,
                activeColor = PurpleAccent,
                onClick = { onSelectQuickUrl("https://github.com/mintlayer/mintlayer-core/pulls") },
                modifier = Modifier.fillMaxWidth()
            )
            CoreDevSubTabChip(
                label = "EXPAND FULL-SCREEN REPO INSPECTOR",
                isSelected = false,
                activeColor = WhaleGold,
                onClick = onExpandFullScreen,
                modifier = Modifier.fillMaxWidth()
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(6.dp))
                .background(ObsidianBackground)
                .border(1.dp, BorderSubtle, RoundedCornerShape(6.dp))
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp))
                    .background(SurfaceDark)
                    .border(1.dp, NeonCyan.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = "MINTLAYER-CORE LIVE INSPECTOR",
                    color = NeonCyan,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
                Text(
                    text = "LATEST TAG: ${releaseInfo.latestReleaseTag}",
                    color = MintlayerGreen,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
            }

            when {
                isReleases -> {
                    releaseInfo.releaseHistory.forEach { rel ->
                        CoreReleaseHistoryCard(
                            item = rel,
                            onInspectReleaseInApp = {
                                onOpenItemInApp("RELEASE ${rel.tag} CHANGELOG", rel.releaseUrl)
                            }
                        )
                    }
                }
                isPulls -> {
                    releaseInfo.activeDevelopments.forEach { dev ->
                        CoreActiveDevelopmentCard(
                            item = dev,
                            onInspectDevInApp = {
                                onOpenItemInApp("${dev.prNumber} • ${dev.subsystemTag}", dev.url)
                            }
                        )
                    }
                }
                else -> {
                    releaseInfo.recentCommits.forEach { commit ->
                        CoreCommitRowCard(
                            commit = commit,
                            onInspectCommitInApp = {
                                onOpenItemInApp("COMMIT ${commit.sha} • ${commit.authorName}", commit.commitUrl)
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun UniformReleaseMetricPill(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(SurfaceElevated)
            .border(1.dp, BorderSubtle, RoundedCornerShape(8.dp))
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Text(
            text = label,
            color = TextSecondary,
            fontFamily = RobotoMonoFontFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 14.sp
        )
        Text(
            text = value,
            color = valueColor,
            fontFamily = RobotoMonoFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 15.sp
        )
    }
}


@Composable
private fun RoadmapTimelineFilterBar(
    totalCount: Int,
    completedCount: Int,
    inProgressCount: Int,
    upcomingCount: Int,
    selectedFilter: RoadmapMilestoneStatus?,
    onSelectFilter: (RoadmapMilestoneStatus?) -> Unit
) {
    val spacing = currentCardSpacing()
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .appThemeTactileSurface(shape = AppThemeFlushCardShape)
            .testTag("mintlayer_roadmap_timeline_section"),
        shape = AppThemeFlushCardShape,
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = CardDefaults.outlinedCardBorder().copy(
            brush = SolidColor(WhaleGold.copy(alpha = 0.50f))
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(spacing.cardInternalPadding),
            verticalArrangement = Arrangement.spacedBy(spacing.sectionSpacing)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.Default.AccountTree,
                        contentDescription = null,
                        tint = WhaleGold,
                        modifier = Modifier.size(19.dp)
                    )
                    Text(
                        text = "RBB LAB DELIVERABLES & PROTOCOL LOG",
                        color = WhaleGold,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        softWrap = true,
                        modifier = Modifier.weight(1f)
                    )
                }

                Text(
                    text = "$completedCount OF $totalCount PROTOCOL DELIVERABLES LIVE ON MAINNET",
                    color = MintlayerGreen,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
            }

            // Consolidated Deliverable Status Dropdown Filter (Replaces 4-row stacked chip block)
            var showDeliverableFilterDropdown by remember { mutableStateOf(false) }
            val activeFilterLabel = when (selectedFilter) {
                null -> "FILTER: ALL PROTOCOL DELIVERABLES ($totalCount)"
                RoadmapMilestoneStatus.COMPLETED -> "FILTER: COMPLETED ON-CHAIN ($completedCount)"
                RoadmapMilestoneStatus.IN_PROGRESS -> "FILTER: ACTIVE RBB LAB TRACKS ($inProgressCount)"
                RoadmapMilestoneStatus.UPCOMING -> "FILTER: NEXT PROTOCOL TRACKS ($upcomingCount)"
            }
            val activeFilterColor = when (selectedFilter) {
                null -> NeonCyan
                RoadmapMilestoneStatus.COMPLETED -> MintlayerGreen
                RoadmapMilestoneStatus.IN_PROGRESS -> NeonCyan
                RoadmapMilestoneStatus.UPCOMING -> WhaleGold
            }

            Box(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 42.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(activeFilterColor.copy(alpha = 0.18f))
                        .border(1.dp, activeFilterColor, RoundedCornerShape(8.dp))
                        .clickable { showDeliverableFilterDropdown = true }
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                        .testTag("roadmap_status_dropdown_btn"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = activeFilterLabel,
                        color = activeFilterColor,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        softWrap = true,
                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                    )
                    Icon(
                        imageVector = Icons.Default.ExpandMore,
                        contentDescription = "Expand Deliverable Status Filter",
                        tint = activeFilterColor,
                        modifier = Modifier.size(18.dp)
                    )
                }

                DropdownMenu(
                    expanded = showDeliverableFilterDropdown,
                    onDismissRequest = { showDeliverableFilterDropdown = false },
                    modifier = Modifier
                        .widthIn(min = 288.dp, max = 364.dp)
                        .background(SurfaceElevated)
                        .border(1.dp, BorderSubtle, RoundedCornerShape(10.dp))
                ) {
                    val filterOptions = listOf(
                        Triple(null, "ALL PROTOCOL DELIVERABLES ($totalCount)", NeonCyan to "roadmap_filter_all"),
                        Triple(RoadmapMilestoneStatus.COMPLETED, "COMPLETED ON-CHAIN DELIVERABLES ($completedCount)", MintlayerGreen to "roadmap_filter_completed"),
                        Triple(RoadmapMilestoneStatus.IN_PROGRESS, "ACTIVE RBB LAB ENGINEERING TRACKS ($inProgressCount)", NeonCyan to "roadmap_filter_in_progress"),
                        Triple(RoadmapMilestoneStatus.UPCOMING, "NEXT PROTOCOL & R&D TRACKS ($upcomingCount)", WhaleGold to "roadmap_filter_upcoming")
                    )
                    filterOptions.forEach { (statusOption, label, colorAndTag) ->
                        val (itemColor, tag) = colorAndTag
                        val isSelected = selectedFilter == statusOption
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = label,
                                    color = if (isSelected) itemColor else TextPrimary,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                    fontSize = 14.sp,
                                    softWrap = true
                                )
                            },
                            trailingIcon = if (isSelected) {
                                {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = null,
                                        tint = itemColor,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            } else null,
                            onClick = {
                                onSelectFilter(statusOption)
                                showDeliverableFilterDropdown = false
                            },
                            modifier = Modifier.testTag(tag)
                        )
                    }
                }
            }
        }
    }
}


@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RoadmapMilestoneCard(
    milestone: RoadmapMilestone,
    onOpenSourceInApp: () -> Unit
) {
    val statusColor = Color(milestone.status.badgeHex)
    val statusIcon = when (milestone.status) {
        RoadmapMilestoneStatus.COMPLETED -> Icons.Default.CheckCircle
        RoadmapMilestoneStatus.IN_PROGRESS -> Icons.Default.Refresh
        RoadmapMilestoneStatus.UPCOMING -> Icons.Default.Schedule
    }

    val spacing = currentCardSpacing()

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .appThemeTactileSurface(shape = AppThemeFlushCardShape)
            .testTag("roadmap_milestone_card_${milestone.id}"),
        shape = AppThemeFlushCardShape,
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = CardDefaults.outlinedCardBorder().copy(
            brush = SolidColor(statusColor.copy(alpha = 0.50f))
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(spacing.cardInternalPadding),
            verticalArrangement = Arrangement.spacedBy(spacing.sectionSpacing)
        ) {
            // Stacked Phase Tag + Release Tag Above Completion Badge (Zero horizontal collision)
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = milestone.phaseTag,
                        color = statusColor,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        softWrap = true
                    )
                    if (!milestone.releaseTag.isNullOrBlank()) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(5.dp))
                                .background(SurfaceElevated)
                                .border(1.dp, BorderSubtle, RoundedCornerShape(5.dp))
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = milestone.releaseTag,
                                color = TextPrimary,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.5.sp,
                                softWrap = true
                            )
                        }
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(statusColor.copy(alpha = 0.16f))
                        .border(1.dp, statusColor.copy(alpha = 0.65f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 9.dp, vertical = 4.dp)
                ) {
                    Icon(
                        imageVector = statusIcon,
                        contentDescription = null,
                        tint = statusColor,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = "${milestone.status.label} (${milestone.progressPercent}%)",
                        color = statusColor,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        softWrap = true
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = milestone.title,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.5.sp,
                    lineHeight = 20.sp
                )
                Text(
                    text = milestone.subtitle,
                    color = NeonCyan,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Medium,
                    fontSize = 14.sp,
                    lineHeight = 19.sp
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(SurfaceElevated)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction = (milestone.progressPercent / 100f).coerceIn(0.05f, 1f))
                        .height(8.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(statusColor)
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(SurfaceElevated)
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                milestone.keyDeliverables.forEach { item ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top
                    ) {
                        Box(
                            modifier = Modifier
                                .padding(top = 7.dp)
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(statusColor)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = item,
                            color = TextPrimary,
                            fontSize = 14.sp,
                            lineHeight = 19.sp,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // Stacked Status Timestamp + Full-Width View In-App Button
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "STATUS: ${milestone.lastUpdatedLabel}",
                    color = TextSecondary,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp,
                    lineHeight = 18.sp
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(SurfaceElevated)
                        .border(1.dp, statusColor.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
                        .clickable { onOpenSourceInApp() }
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "VIEW MILESTONE SOURCE IN-APP",
                        color = statusColor,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                    Icon(
                        imageVector = Icons.Default.Fullscreen,
                        contentDescription = "Verify Source In-App",
                        tint = statusColor,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}


@Composable
private fun InAppWebPreviewDialog(
    title: String,
    url: String,
    isOfficialChannelsMode: Boolean,
    coreReleaseInfo: CoreNodeReleaseInfo,
    onSyncReleases: () -> Unit,
    onSwitchUrl: (String, String, Boolean) -> Unit,
    onOpenExternalUrl: (String) -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .background(ObsidianBackground)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .testTag("roadmap_in_app_web_modal"),
            color = ObsidianBackground
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Top Bar with Back, Title, Reload, External Open, and Close
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(SurfaceDark)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f).padding(end = 8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(SurfaceElevated)
                                    .border(1.dp, BorderSubtle, RoundedCornerShape(8.dp))
                                    .clickable { onDismiss() },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "Back",
                                    tint = NeonCyan,
                                    modifier = Modifier.size(19.dp)
                                )
                            }

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = title,
                                    color = NeonCyan,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp,
                                    softWrap = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Text(
                                    text = if (isOfficialChannelsMode) "DIRECT OFFICIAL HTTPS LINKS" else "LIVE GITHUB INSPECTOR",
                                    color = TextSecondary,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontSize = 12.sp
                                )
                            }
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (!isOfficialChannelsMode) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(SurfaceElevated)
                                        .border(1.dp, BorderSubtle, RoundedCornerShape(8.dp))
                                        .clickable { onSyncReleases() },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Refresh,
                                        contentDescription = "Reload",
                                        tint = MintlayerGreen,
                                        modifier = Modifier.size(19.dp)
                                    )
                                }
                            }

                            if (isSafeExternalHttpsUrl(url)) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(SurfaceElevated)
                                        .border(1.dp, BorderSubtle, RoundedCornerShape(8.dp))
                                        .clickable { onOpenExternalUrl(url) },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                        contentDescription = "Open External HTTPS Link",
                                        tint = TextSecondary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }

                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(SurfaceElevated)
                                    .border(1.dp, BorderSubtle, RoundedCornerShape(8.dp))
                                    .clickable { onDismiss() }
                                    .testTag("close_roadmap_web_modal_btn"),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Close",
                                    tint = TextPrimary,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                        }
                    }
                }

                HorizontalDivider(color = BorderSubtle)

                InAppNativeLiveContentInspector(
                    url = url,
                    isOfficialChannelsMode = isOfficialChannelsMode,
                    coreReleaseInfo = coreReleaseInfo,
                    onSelectUrl = { newTitle, newUrl, isChannels ->
                        onSwitchUrl(newTitle, newUrl, isChannels)
                    },
                    onOpenExternalUrl = onOpenExternalUrl,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun InAppNativeLiveContentInspector(
    url: String,
    isOfficialChannelsMode: Boolean,
    coreReleaseInfo: CoreNodeReleaseInfo,
    onSelectUrl: (String, String, Boolean) -> Unit,
    onOpenExternalUrl: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val isXContext = isOfficialChannelsMode ||
        url.contains("x.com/", ignoreCase = true) ||
        url.contains("twitter.com/", ignoreCase = true)

    LazyColumn(
        modifier = modifier
            .background(ObsidianBackground)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (isXContext) {
            item(key = "official_channels_header") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(SurfaceDark)
                        .border(1.dp, NeonCyan.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "OFFICIAL MINTLAYER & RBB LAB CHANNELS",
                        color = NeonCyan,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                    Text(
                        text = "Open verified official X profiles, GitHub repositories, and documentation directly in your browser over HTTPS.",
                        color = TextSecondary,
                        fontSize = 13.5.sp,
                        lineHeight = 19.sp
                    )
                }
            }

            items(OFFICIAL_ECOSYSTEM_CHANNELS, key = { it.id }) { channel ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(SurfaceDark)
                        .border(1.dp, BorderSubtle, RoundedCornerShape(10.dp))
                        .clickable { onOpenExternalUrl(channel.httpsUrl) }
                        .padding(12.dp)
                        .testTag("official_channel_${channel.id}"),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                text = channel.title,
                                color = TextPrimary,
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp,
                                softWrap = true
                            )
                            Text(
                                text = channel.handleOrTag,
                                color = NeonCyan,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp,
                                softWrap = true
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(MintlayerGreen.copy(alpha = 0.16f))
                                .border(1.dp, MintlayerGreen.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
                                .padding(horizontal = 8.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = "OPEN",
                                color = MintlayerGreen,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp
                            )
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                contentDescription = "Open ${channel.title}",
                                tint = MintlayerGreen,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                    Text(
                        text = channel.description,
                        color = TextSecondary,
                        fontSize = 13.5.sp,
                        lineHeight = 19.sp
                    )
                    Text(
                        text = channel.httpsUrl,
                        color = PurpleAccent,
                        fontFamily = RobotoMonoFontFamily,
                        fontSize = 12.sp,
                        softWrap = true
                    )
                }
            }
        } else {
            // In-App GitHub Core Node Release, Commit, PR & Roadmap Inspector
            item(key = "native_gh_header") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(SurfaceDark)
                        .border(1.dp, MintlayerGreen.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "RBB LAB & MINTLAYER-CORE GITHUB INSPECTOR",
                        color = MintlayerGreen,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        lineHeight = 19.sp
                    )
                    Text(
                        text = "LATEST RELEASE: ${coreReleaseInfo.latestReleaseTag} • ${coreReleaseInfo.releaseTitle}",
                        color = NeonCyan,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        lineHeight = 19.sp
                    )
                    Text(
                        text = coreReleaseInfo.releaseNotesSummary,
                        color = TextPrimary,
                        fontSize = 14.sp,
                        lineHeight = 19.sp
                    )
                }
            }

            // P2-22: Highlight the exact commit, release, or PR matching the clicked URL
            val matchedCommit = coreReleaseInfo.recentCommits.firstOrNull {
                it.commitUrl.equals(url, ignoreCase = true) ||
                    (it.sha.isNotBlank() && url.contains(it.sha, ignoreCase = true))
            }
            val matchedRelease = coreReleaseInfo.releaseHistory.firstOrNull {
                it.releaseUrl.equals(url, ignoreCase = true) ||
                    (it.tag.isNotBlank() && url.contains("/tag/${it.tag}", ignoreCase = true))
            }
            val matchedDev = coreReleaseInfo.activeDevelopments.firstOrNull {
                it.url.equals(url, ignoreCase = true) ||
                    (it.prNumber.isNotBlank() && url.contains("/pull/${it.prNumber.removePrefix("#")}", ignoreCase = true))
            }
            if (matchedCommit != null || matchedRelease != null || matchedDev != null) {
                item(key = "native_gh_selected_focus_card") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(SurfaceDark)
                            .border(1.5.dp, WhaleGold, RoundedCornerShape(10.dp))
                            .padding(12.dp)
                            .testTag("github_selected_item_detail_card"),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = when {
                                matchedCommit != null -> "SELECTED COMMIT (${matchedCommit.sha})"
                                matchedRelease != null -> "SELECTED RELEASE (${matchedRelease.tag})"
                                else -> "SELECTED PULL REQUEST (${matchedDev!!.prNumber})"
                            },
                            color = WhaleGold,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Black,
                            fontSize = 12.sp
                        )
                        Text(
                            text = when {
                                matchedCommit != null -> matchedCommit.message
                                matchedRelease != null -> matchedRelease.title.ifBlank { matchedRelease.tag }
                                else -> matchedDev!!.title
                            },
                            color = TextPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            lineHeight = 19.sp
                        )
                        Text(
                            text = when {
                                matchedCommit != null -> "Author: ${matchedCommit.authorName} • ${matchedCommit.dateLabel}"
                                matchedRelease != null -> buildString {
                                    append("Published: ${matchedRelease.dateLabel}")
                                    if (matchedRelease.changelogPoints.isNotEmpty()) {
                                        append("\n• ")
                                        append(matchedRelease.changelogPoints.take(3).joinToString("\n• "))
                                    }
                                }
                                else -> "Subsystem: ${matchedDev!!.subsystemTag} • Status: ${matchedDev.statusTag} • Updated ${matchedDev.updatedLabel}"
                            },
                            color = TextSecondary,
                            fontSize = 13.sp,
                            lineHeight = 18.sp
                        )
                        if (isSafeExternalHttpsUrl(url)) {
                            Text(
                                text = "OPEN SELECTED ITEM ON GITHUB ↗",
                                color = NeonCyan,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(NeonCyan.copy(alpha = 0.14f))
                                    .border(1.dp, NeonCyan.copy(alpha = 0.5f), RoundedCornerShape(6.dp))
                                    .clickable { onOpenExternalUrl(url) }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }

            item(key = "native_gh_commits_title") {
                Text(
                    text = "RECENT MASTER COMMITS (${coreReleaseInfo.recentCommits.size})",
                    color = NeonCyan,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            items(coreReleaseInfo.recentCommits, key = { "modal_commit_${it.sha}" }) { commit ->
                CoreCommitRowCard(
                    commit = commit,
                    onInspectCommitInApp = {
                        onSelectUrl(
                            "COMMIT ${commit.sha} • ${commit.authorName}",
                            commit.commitUrl,
                            false
                        )
                    }
                )
            }

            item(key = "native_gh_releases_title") {
                Text(
                    text = "CORE NODE RELEASE HISTORY (${coreReleaseInfo.releaseHistory.size})",
                    color = MintlayerGreen,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            items(coreReleaseInfo.releaseHistory, key = { "modal_rel_${it.tag}" }) { release ->
                CoreReleaseHistoryCard(
                    item = release,
                    onInspectReleaseInApp = {
                        onSelectUrl(
                            "RELEASE ${release.tag} CHANGELOG",
                            release.releaseUrl,
                            false
                        )
                    }
                )
            }

            item(key = "native_gh_milestone_progress") {
                CoreMilestoneProgressAndPipelineBanner(
                    releaseInfo = coreReleaseInfo,
                    isExpandedInPrTab = true,
                    onClickInspectDevelopments = {
                        onSelectUrl(
                            "ACTIVE ENGINEERING PULL REQUESTS",
                            "https://github.com/mintlayer/mintlayer-core/pulls",
                            false
                        )
                    }
                )
            }

            if (coreReleaseInfo.subsystemProgress.isNotEmpty()) {
                item(key = "native_gh_subsystems") {
                    CoreSubsystemProgressBreakdownCard(
                        subsystems = coreReleaseInfo.subsystemProgress
                    )
                }
            }

            item(key = "native_gh_devs_title") {
                Text(
                    text = "ACTIVE ENGINEERING DEVELOPMENTS & PRS (${coreReleaseInfo.activeDevelopments.size})",
                    color = PurpleAccent,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    lineHeight = 19.sp,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            items(coreReleaseInfo.activeDevelopments, key = { "modal_dev_${it.id}" }) { dev ->
                CoreActiveDevelopmentCard(
                    item = dev,
                    onInspectDevInApp = {
                        onSelectUrl(
                            "${dev.prNumber} • ${dev.subsystemTag}",
                            dev.url,
                            false
                        )
                    }
                )
            }
        }
    }
}

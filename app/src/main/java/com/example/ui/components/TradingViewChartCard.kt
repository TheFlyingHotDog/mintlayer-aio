package com.example.ui.components

import android.os.Build
import android.widget.Toast
import androidx.compose.ui.platform.LocalContext
import com.example.ui.dialogs.ActiveTradeSheetRequest
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CloseFullscreen
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.ExchangeType
import com.example.ui.theme.AppThemeFlushCardShape
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.RobotoMonoFontFamily
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WhaleGold
import com.example.ui.theme.appTheme3dGlossPill
import com.example.ui.theme.appTheme3dSunkenWell
import com.example.ui.theme.appThemeTactileSurface
import com.example.ui.viewmodel.MintlayerSurveillanceViewModel
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

internal fun isRobolectricUnitTest(): Boolean {
    return Build.FINGERPRINT.contains("robolectric", ignoreCase = true)
}

private data class NativeChartSlotState(
    val venueKey: String,
    val selectedExchange: ExchangeType,
    val venueDisplayLabel: String,
    val spotPriceUsd: Double,
    val sparkline: List<Double>,
    val volume24hUsd: Double,
    val selectedStyle: CanvasChartSeriesStyle,
    val selectedTimeframeLabel: String,
    val activeIndicators: Set<String>,
    val manualReloadNonce: Int,
    val reserveTopRightFloatingSpace: Boolean,
    val onChainTrades: List<com.example.data.model.Trade> = emptyList()
)

private enum class ChartWorkspacePanelMode(
    val shortLabel: String,
    val menuLabel: String,
    val testTag: String
) {
    CHART_ONLY(
        shortLabel = "Chart Only",
        menuLabel = "On-Chain Price Chart Only",
        testTag = "chart_panel_none"
    ),
    ORDER_BOOK(
        shortLabel = "+mordr1 Book",
        menuLabel = "Chart + Native DEX Order Book (mordr1)",
        testTag = "mexc_bottom_tab_0"
    ),
    DEPTH_CURVE(
        shortLabel = "+DEX Depth",
        menuLabel = "Chart + On-Chain DEX Depth Curve",
        testTag = "mexc_bottom_tab_1"
    ),
    SPOT_TRADES(
        shortLabel = "+DEX Fills",
        menuLabel = "Chart + Live On-Chain Swap Fills",
        testTag = "mexc_bottom_tab_2"
    ),
    EXCHANGE_MATRIX(
        shortLabel = "+DEX Venues",
        menuLabel = "Chart + On-Chain DEX & Swap Venues",
        testTag = "mexc_bottom_tab_3"
    )
}

@Composable
fun TradingViewChartHubScreen(
    viewModel: MintlayerSurveillanceViewModel,
    modifier: Modifier = Modifier
) {
    val market by viewModel.marketOverview.collectAsState()
    val allTrades by viewModel.radarCombinedFeedItems.collectAsState()
    val dexOrders by viewModel.atomicSwapOrders.collectAsState()
    val liveOrderBooks by viewModel.liveExchangeOrderBooks.collectAsState()
    val notificationPrefs by viewModel.notificationPreferences.collectAsState()
    val vaultProfile by viewModel.nonCustodialVaultProfile.collectAsState()
    val vaultSnapshot by viewModel.nonCustodialSnapshot.collectAsState()

    var panelMode by remember { mutableStateOf(ChartWorkspacePanelMode.ORDER_BOOK) }
    val scrollState = rememberScrollState()
    val tradeContext = LocalContext.current

    val spotPriceUsd = market.price.coerceAtLeast(0.0001)
    val nativeDexOrderBook = liveOrderBooks[ExchangeType.MINTLAYER_DEX]

    LaunchedEffect(Unit) {
        viewModel.setChartFullScreen(false)
        viewModel.ensureOrderBookHeatmapFresh()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MexcBgDark)
            .verticalScroll(scrollState)
            .padding(horizontal = 10.dp, vertical = 8.dp)
            .testTag("tradingview_chart_hub_screen"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // 1. Clean Live Price Monitor (replaces candlestick chart: ML/USD, BTC/USD, BTC <-> ML rate, 24h stats & quick price alerts)
        LivePriceMonitorCard(
            market = market,
            activeDexOrdersCount = dexOrders.size,
            notificationPrefs = notificationPrefs,
            onRefreshNow = {
                viewModel.ensureOrderBookHeatmapFresh()
                viewModel.syncNonCustodialWalletNow()
                Toast.makeText(tradeContext, "Refreshing live prices & on-chain orders…", Toast.LENGTH_SHORT).show()
            },
            onSavePriceAlert = { enabled, highUsd, lowUsd ->
                viewModel.setPriceAlertEnabled(enabled)
                viewModel.setPriceTargetHighUsd(highUsd)
                viewModel.setPriceTargetLowUsd(lowUsd)
                Toast.makeText(
                    tradeContext,
                    if (enabled) "Price target alert enabled" else "Price target alert paused",
                    Toast.LENGTH_SHORT
                ).show()
            }
        )

        // 2. Trade Execution Desk: On-Chain Limit Orders (mordr1), BTC <-> ML Swaps & EVM Bridge
        TradeExecutionDeskHost(
            viewModel = viewModel,
            spotPriceUsd = spotPriceUsd
        )

        // 3. Clean Inline Market Book Switcher: ORDER BOOK | DEPTH | RECENT FILLS
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(9.dp))
                .background(SurfaceElevated)
                .border(1.dp, BorderSubtle, RoundedCornerShape(9.dp))
                .padding(6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            listOf(
                Triple(ChartWorkspacePanelMode.ORDER_BOOK, "ORDER BOOK", "trade_panel_order_book"),
                Triple(ChartWorkspacePanelMode.DEPTH_CURVE, "DEPTH", "trade_panel_depth"),
                Triple(ChartWorkspacePanelMode.SPOT_TRADES, "RECENT FILLS", "trade_panel_trades")
            ).forEach { (mode, label, tag) ->
                val active = panelMode == mode
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 38.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(if (active) MexcBullGreen.copy(alpha = 0.22f) else SurfaceDark)
                        .border(
                            1.dp,
                            if (active) MexcBullGreen else BorderSubtle,
                            RoundedCornerShape(7.dp)
                        )
                        .clickable {
                            panelMode = mode
                            if (mode == ChartWorkspacePanelMode.ORDER_BOOK || mode == ChartWorkspacePanelMode.DEPTH_CURVE) {
                                viewModel.ensureOrderBookHeatmapFresh()
                            }
                        }
                        .padding(horizontal = 6.dp, vertical = 6.dp)
                        .testTag(tag)
                ) {
                    Text(
                        text = label,
                        color = if (active) MexcBullGreen else TextSecondary,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = if (active) FontWeight.Black else FontWeight.Bold,
                        fontSize = 11.sp,
                        maxLines = Int.MAX_VALUE
                    )
                }
            }
        }

        when (panelMode) {
            ChartWorkspacePanelMode.ORDER_BOOK -> NativeDexOrderBookSection(
                dexOrders = dexOrders,
                dexOrderBook = nativeDexOrderBook,
                spotPriceUsd = spotPriceUsd,
                onFillOrder = { order ->
                    if (vaultProfile == null) {
                        Toast.makeText(
                            tradeContext,
                            "Create or import a wallet in the Wallet tab to fill open orders.",
                            Toast.LENGTH_LONG
                        ).show()
                    } else if (vaultSnapshot == null) {
                        viewModel.syncNonCustodialWalletNow()
                        Toast.makeText(
                            tradeContext,
                            "Syncing wallet balances… tap Fill again in a moment.",
                            Toast.LENGTH_SHORT
                        ).show()
                    } else {
                        viewModel.openTradeSheet(ActiveTradeSheetRequest.FillDexOrder(order))
                    }
                }
            )
            ChartWorkspacePanelMode.DEPTH_CURVE -> NativeDexDepthSection(
                dexOrderBook = nativeDexOrderBook,
                spotPriceUsd = spotPriceUsd
            )
            else -> NativeDexRecentFillsSection(
                trades = allTrades
            )
        }

        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
private fun NativeSpotChartWorkspaceBox(
    venueKey: String,
    selectedExchange: ExchangeType,
    venueDisplayLabel: String,
    spotPriceUsd: Double,
    sparkline: List<Double>,
    volume24hUsd: Double,
    selectedStyle: CanvasChartSeriesStyle,
    selectedTimeframeLabel: String,
    activeIndicators: Set<String>,
    manualReloadNonce: Int,
    reserveTopRightFloatingSpace: Boolean,
    onSelectStyle: (CanvasChartSeriesStyle) -> Unit,
    onSelectTimeframe: (String) -> Unit,
    onToggleIndicator: (String) -> Unit,
    onChainTrades: List<com.example.data.model.Trade> = emptyList(),
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .background(MexcBgDark)
            .testTag("spot_chart_canvas_box")
    ) {
        NativeSpotChartTerminal(
            venueKey = venueKey,
            selectedExchange = selectedExchange,
            venueDisplayLabel = venueDisplayLabel,
            spotPriceUsd = spotPriceUsd,
            sparkline = sparkline,
            volume24hUsd = volume24hUsd,
            selectedStyle = selectedStyle,
            selectedTimeframeLabel = selectedTimeframeLabel,
            activeIndicators = activeIndicators,
            manualReloadNonce = manualReloadNonce,
            reserveTopRightFloatingSpace = reserveTopRightFloatingSpace,
            onSelectStyle = onSelectStyle,
            onSelectTimeframe = onSelectTimeframe,
            onToggleIndicator = onToggleIndicator,
            onChainTrades = onChainTrades,
            modifier = Modifier.fillMaxSize()
        )
    }
}

@Composable
private fun FullscreenCompactChartTopBar(
    selectedExchange: ExchangeType,
    selectedVenueItem: com.example.data.model.MarketVenueItem?,
    activeVenues: List<com.example.data.model.MarketVenueItem>,
    onSelectVenue: (com.example.data.model.MarketVenueItem) -> Unit,
    venueSpotPrice: Double,
    tfChangePct: Double,
    isLandscape: Boolean,
    onReloadWidget: () -> Unit,
    onExitFullScreen: () -> Unit
) {
    var showFsVenueDropdown by remember { mutableStateOf(false) }
    val isPositive = tfChangePct >= 0.0
    val trendColor = if (isPositive) MexcBullGreen else MexcBearRed
    val pillMinHeight = if (isLandscape) 38.dp else 42.dp
    val barVerticalPad = if (isLandscape) 2.dp else 3.dp

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .appThemeTactileSurface(shape = AppThemeFlushCardShape)
            .background(MexcSurfaceCard)
            .testTag("tradingview_fullscreen_top_bar")
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = barVerticalPad)
        ) {
            // Top-Left Pinned: Exchange Switcher (+ inline price only in narrow Portrait)
            Row(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .let { mod ->
                        if (isLandscape) mod else mod.fillMaxWidth(0.68f)
                    },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box {
                    Row(
                        modifier = Modifier
                            .heightIn(min = pillMinHeight)
                            .clip(RoundedCornerShape(6.dp))
                            .appTheme3dGlossPill(
                                containerColor = MexcSurfaceElevated,
                                accentColor = MexcBullGreen,
                                cornerRadius = 6.dp,
                                isSelected = true
                            )
                            .clickable { showFsVenueDropdown = true }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                            .testTag("fullscreen_exchange_switcher"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AssetPairIconBadge(
                            primarySymbol = "ML",
                            secondarySymbol = "USDT",
                            iconSize = 17.dp,
                            modifier = Modifier.testTag("chart_fullscreen_pair_icons")
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = "${selectedVenueItem?.pairLabel ?: "ML/USDT"} • ${selectedVenueItem?.shortCode ?: selectedExchange.shortName}",
                            color = MexcBullGreen,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 14.sp,
                            softWrap = true
                        )
                        Icon(
                            imageVector = Icons.Default.ArrowDropDown,
                            contentDescription = "Switch Exchange Venue",
                            tint = TextSecondary,
                            modifier = Modifier.size(17.dp)
                        )
                    }

                    ExchangeVenueSelectorDropdown(
                        expanded = showFsVenueDropdown,
                        onDismiss = { showFsVenueDropdown = false },
                        selectedExchange = selectedExchange,
                        selectedVenueItem = selectedVenueItem,
                        activeVenues = activeVenues,
                        onSelectVenue = {
                            onSelectVenue(it)
                            showFsVenueDropdown = false
                        },
                        tagPrefix = "fs_tv_exchange"
                    )
                }

                if (!isLandscape) {
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "$${String.format(Locale.US, "%.5f", venueSpotPrice)} (${if (isPositive) "+" else ""}${String.format(Locale.US, "%.2f", tfChangePct)}%)",
                        color = trendColor,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        softWrap = true,
                        modifier = Modifier
                            .weight(1f)
                    )
                }
            }

            // Center Live Spot Price Readout in Landscape (carved 3D sunken well)
            if (isLandscape) {
                Row(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .clip(RoundedCornerShape(6.dp))
                        .appTheme3dSunkenWell(
                            containerColor = MexcBgDark,
                            accentColor = trendColor,
                            cornerRadius = 6.dp
                        )
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "$${String.format(Locale.US, "%.5f", venueSpotPrice)}",
                        color = trendColor,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 14.sp,
                        softWrap = true
                    )
                    Text(
                        text = "${if (isPositive) "+" else ""}${String.format(Locale.US, "%.2f", tfChangePct)}%",
                        color = trendColor,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        softWrap = true
                    )
                }
            }

            // Top-Right Pinned: Reload + Exit Fullscreen 3D Keycaps
            Row(
                modifier = Modifier.align(Alignment.CenterEnd),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(pillMinHeight)
                        .clip(RoundedCornerShape(6.dp))
                        .appTheme3dGlossPill(
                            containerColor = MexcSurfaceElevated,
                            accentColor = NeonCyan,
                            cornerRadius = 6.dp,
                            isSelected = false
                        )
                        .clickable { onReloadWidget() }
                        .testTag("tv_fullscreen_reload_btn"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "Refresh Spot Chart Data",
                        tint = TextSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                }

                Row(
                    modifier = Modifier
                        .heightIn(min = pillMinHeight)
                        .clip(RoundedCornerShape(6.dp))
                        .appTheme3dGlossPill(
                            containerColor = MexcBearRed.copy(alpha = 0.24f),
                            accentColor = MexcBearRed,
                            cornerRadius = 6.dp,
                            isSelected = true
                        )
                        .clickable { onExitFullScreen() }
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                        .testTag("tv_exit_fullscreen_btn"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.CloseFullscreen,
                        contentDescription = "Exit Full Screen",
                        tint = MexcBearRed,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = "EXIT",
                        color = MexcBearRed,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        softWrap = true
                    )
                }
            }
        }
        HorizontalDivider(color = MexcPanelBorder, thickness = 1.dp)
    }
}

@Composable
private fun ExchangeVenueSelectorDropdown(
    expanded: Boolean,
    onDismiss: () -> Unit,
    selectedExchange: ExchangeType,
    selectedVenueItem: com.example.data.model.MarketVenueItem?,
    activeVenues: List<com.example.data.model.MarketVenueItem>,
    onSelectVenue: (com.example.data.model.MarketVenueItem) -> Unit,
    tagPrefix: String
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        modifier = Modifier
            .widthIn(min = 280.dp, max = 364.dp)
            .background(MexcSurfaceElevated)
            .border(1.dp, MexcBullGreen.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                AssetPairIconBadge(
                    primarySymbol = "ML",
                    secondarySymbol = "USDT",
                    iconSize = 17.dp
                )
                Text(
                    text = "ON-CHAIN DEX FEEDS (${activeVenues.size})",
                    color = MexcBullGreen,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            activeVenues.forEach { item ->
                val mappedEx = item.exchangeType
                val isSelected = if (selectedVenueItem != null) {
                    selectedVenueItem.venueId == item.venueId
                } else {
                    mappedEx != null && mappedEx != ExchangeType.DYNAMIC_LISTING && mappedEx == selectedExchange
                }
                val itemTag = if (mappedEx != null && mappedEx != ExchangeType.DYNAMIC_LISTING) {
                    "${tagPrefix}_${mappedEx.name.lowercase()}"
                } else {
                    "${tagPrefix}_${item.venueId}"
                }
                val itemLabel = if (item.isBaselineCore && mappedEx != null) {
                    "${item.displayName} (${item.pairLabel})"
                } else {
                    "${item.displayName} (${item.pairLabel} • ${item.venueKind.shortBadge} NEW)"
                }
                val venueRowModifier = if (isSelected) {
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .padding(vertical = 3.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .appTheme3dGlossPill(
                            containerColor = MexcBullGreen.copy(alpha = 0.22f),
                            accentColor = MexcBullGreen,
                            cornerRadius = 6.dp,
                            isSelected = true
                        )
                } else {
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .padding(vertical = 3.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .appTheme3dSunkenWell(
                            containerColor = MexcBgDark,
                            accentColor = MexcBullGreen,
                            cornerRadius = 6.dp
                        )
                }
                Row(
                    modifier = venueRowModifier
                        .clickable { onSelectVenue(item) }
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                        .testTag(itemTag),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = itemLabel,
                        color = if (isSelected) MexcBullGreen else TextPrimary,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        fontSize = 14.sp,
                        softWrap = true,
                        modifier = Modifier.weight(1f).padding(end = 6.dp)
                    )
                    if (isSelected) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = null,
                            tint = MexcBullGreen,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
    }
}

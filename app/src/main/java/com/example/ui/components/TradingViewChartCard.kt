package com.example.ui.components

import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import com.example.data.model.ExchangeType
import com.example.ui.dialogs.ActiveTradeSheetRequest
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.MintlayerGreen
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.OnAccentSecondary
import com.example.ui.theme.RobotoMonoFontFamily
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.SurfaceRecessed
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.appTheme3dSunkenWell
import com.example.ui.viewmodel.MintlayerSurveillanceViewModel

internal val MexcBgDark: Color get() = ObsidianBackground
internal val MexcBullGreen: Color get() = MintlayerGreen

internal fun isRobolectricUnitTest(): Boolean {
    return Build.FINGERPRINT.contains("robolectric", ignoreCase = true)
}

private enum class ChartWorkspacePanelMode(
    val shortLabel: String,
    val menuLabel: String,
    val testTag: String
) {
    ORDER_BOOK(
        shortLabel = "+mordr1 Book",
        menuLabel = "Native DEX Order Book (mordr1)",
        testTag = "mexc_bottom_tab_0"
    ),
    DEPTH_CURVE(
        shortLabel = "+DEX Depth",
        menuLabel = "On-Chain DEX Depth Curve",
        testTag = "mexc_bottom_tab_1"
    ),
    SPOT_TRADES(
        shortLabel = "+DEX Fills",
        menuLabel = "Live On-Chain Swap Fills",
        testTag = "mexc_bottom_tab_2"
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

    val spacing = currentCardSpacing()
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Transparent)
            .verticalScroll(scrollState)
            .padding(horizontal = spacing.listContentPadding, vertical = spacing.listContentPadding)
            .testTag("tradingview_chart_hub_screen"),
        verticalArrangement = Arrangement.spacedBy(spacing.cardVerticalGap)
    ) {
        // 1. Clean Live Price Monitor (ML/USD, BTC/USD, BTC <-> ML rate, 24h stats & quick price alerts)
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

        // 3. Recessed 3D Market Book Switcher: ORDER BOOK | DEPTH | RECENT FILLS
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(13.dp))
                .appTheme3dSunkenWell(
                    containerColor = SurfaceRecessed,
                    accentColor = MintlayerGreen,
                    cornerRadius = 13.dp
                )
                .padding(6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            listOf(
                Triple(ChartWorkspacePanelMode.ORDER_BOOK, "ORDER BOOK", "trade_panel_order_book" to Mintlayer3dIconKind.DEX_NATIVE_ORDERBOOK),
                Triple(ChartWorkspacePanelMode.DEPTH_CURVE, "DEPTH", "trade_panel_depth" to Mintlayer3dIconKind.DEPTH_HEATMAP),
                Triple(ChartWorkspacePanelMode.SPOT_TRADES, "RECENT FILLS", "trade_panel_trades" to Mintlayer3dIconKind.DEX_SWAP_BRIDGE)
            ).forEach { (mode, label, tagAndIcon) ->
                val (tag, iconKind) = tagAndIcon
                val active = panelMode == mode
                Tactile3dPill(
                    label = label,
                    selected = active,
                    onClick = {
                        panelMode = mode
                        if (mode == ChartWorkspacePanelMode.ORDER_BOOK || mode == ChartWorkspacePanelMode.DEPTH_CURVE) {
                            viewModel.ensureOrderBookHeatmapFresh()
                        }
                    },
                    accentColor = MexcBullGreen,
                    selectedContentColor = OnAccentSecondary,
                    unselectedContainerColor = SurfaceDark,
                    cornerRadius = 9.dp,
                    minHeight = 40.dp,
                    fontSize = 11.5.sp,
                    leadingIcon = iconKind,
                    modifier = Modifier
                        .weight(1f)
                        .testTag(tag)
                )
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

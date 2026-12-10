package com.example

import android.app.Application
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.ChartPreferencesStorage
import com.example.data.model.ExchangeType
import com.example.ui.components.CanvasChartSeriesStyle
import com.example.ui.components.CanvasViewportGeometry
import com.example.ui.components.ChartTimeframe
import com.example.ui.components.DropdownOverlayHost
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.example.ui.components.TradingViewChartHubScreen
import com.example.ui.components.axisContrastColorsForBackdrop
import com.example.ui.components.buildTradingViewCandles
import com.example.ui.components.formatCompactYAxisUsd
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.viewmodel.MintlayerSurveillanceViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w800dp-h360dp-land-xxhdpi")
class LandscapeFullscreenChartRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()


    @Test
    fun canvasViewportGeometryProvidesContinuousSubPixelPanAndSkinnyPinchSpacing() {
        val candles = buildTradingViewCandles(
            basePrice = 0.01485,
            sparkline = listOf(0.0141, 0.0144, 0.0146, 0.01485),
            timeframe = ChartTimeframe.M15,
            exchange = ExchangeType.GATE_IO,
            volume24hUsd = 250_000.0
        )
        assertTrue("Expected 500-bar deep kline history", candles.size >= 450)

        val baseGeo = CanvasViewportGeometry(
            allCandles = candles,
            stepMillis = ChartTimeframe.M15.stepMillis,
            plotWidthPx = 600f,
            plotTopPx = 10f,
            plotBottomPx = 300f,
            visibleBarsFloat = 50f, // 12px per bar slot
            rightOffsetBars = 0f,
            minPrice = 0.013,
            maxPrice = 0.016
        )
        assertEquals(12f, baseGeo.slotWidthPx, 0.001f)
        val xBefore = baseGeo.globalIndexToX(candles.lastIndex)

        // Sub-pixel pan of +0.25 bars (+3.0px) shifts candle X by exact +3.0px instead of snapping 1 bar at a time!
        val subPixelPannedGeo = CanvasViewportGeometry(
            allCandles = candles,
            stepMillis = ChartTimeframe.M15.stepMillis,
            plotWidthPx = 600f,
            plotTopPx = 10f,
            plotBottomPx = 300f,
            visibleBarsFloat = 50f,
            rightOffsetBars = 0.25f,
            minPrice = 0.013,
            maxPrice = 0.016
        )
        val xAfter = subPixelPannedGeo.globalIndexToX(candles.lastIndex)
        assertEquals(3.0f, xAfter - xBefore, 0.01f)

        // Pinching out to 300 visible bars shrinks slotWidthPx continuously down to skinny 2.0px TradingView bars!
        val skinnyGeo = CanvasViewportGeometry(
            allCandles = candles,
            stepMillis = ChartTimeframe.M15.stepMillis,
            plotWidthPx = 600f,
            plotTopPx = 10f,
            plotBottomPx = 300f,
            visibleBarsFloat = 300f,
            rightOffsetBars = 0f,
            minPrice = 0.013,
            maxPrice = 0.016
        )
        assertEquals(2.0f, skinnyGeo.slotWidthPx, 0.01f)
    }


}



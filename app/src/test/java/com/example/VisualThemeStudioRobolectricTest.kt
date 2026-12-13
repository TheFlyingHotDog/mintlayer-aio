package com.example

import android.app.Application
import android.content.Context
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.AppVisualTheme
import com.example.data.model.VisualThemeStyleGroup
import com.example.ui.notifications.MintlayerNotificationHelper
import com.example.ui.screens.MainScreen
import com.example.ui.theme.ActiveVisualThemeState
import com.example.ui.theme.AppThemeBorderWidth
import com.example.ui.theme.AppThemeCardCornerRadius
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.BundledChakraPetchFontFamily
import com.example.ui.theme.BundledIbmPlexMonoFontFamily
import com.example.ui.theme.BundledJetBrainsMonoFontFamily
import com.example.ui.theme.BundledLoraFontFamily
import com.example.ui.theme.BundledOutfitFontFamily
import com.example.ui.theme.BundledPlusJakartaSansFontFamily
import com.example.ui.theme.BundledRobotoMonoFontFamily
import com.example.ui.theme.BundledSoraFontFamily
import com.example.ui.theme.BundledSpaceGroteskFontFamily
import com.example.ui.theme.BundledSyneFontFamily
import com.example.ui.theme.ChartGridLineColor
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.OnAccentPrimary
import com.example.ui.theme.PurpleAccent
import com.example.ui.theme.RobotoMonoFontFamily
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.TactileFinishMode
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.buildAppTypography
import com.example.ui.theme.effectiveIsLight
import com.example.ui.theme.geometry
import com.example.ui.theme.palette
import com.example.ui.theme.primaryFontFamily
import com.example.ui.theme.tactileSpec
import com.example.ui.viewmodel.MintlayerSurveillanceViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w320dp-h640dp-mdpi")
class VisualThemeStudioRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun fortyThreeDGlossyAndLiquidGlassThemesWorkOnCompactPhone() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = MintlayerSurveillanceViewModel(app)
        val systemDarkOverride = mutableStateOf(true)
        try {
            if (vm.isStreaming.value) {
                vm.toggleStream()
            }
            vm.setVisualTheme(AppVisualTheme.OLED_MINT_CHROME)

            // 1. Verify 50 total 3D themes: 1 System + 13 Glossy Enamel + 13 Liquid Glass + 7 Jewel Prism + 6 OLED Chrome + 10 Chromostereopsis
            assertEquals(50, AppVisualTheme.entries.size)
            assertEquals(1, AppVisualTheme.entries.count { it.styleGroup == VisualThemeStyleGroup.SYSTEM })
            assertEquals(13, AppVisualTheme.entries.count { it.styleGroup == VisualThemeStyleGroup.GLOSSY_ENAMEL })
            assertEquals(13, AppVisualTheme.entries.count { it.styleGroup == VisualThemeStyleGroup.LIQUID_GLASS })
            assertEquals(7, AppVisualTheme.entries.count { it.styleGroup == VisualThemeStyleGroup.JEWEL_PRISM })
            assertEquals(6, AppVisualTheme.entries.count { it.styleGroup == VisualThemeStyleGroup.OLED_CHROME })
            assertEquals(10, AppVisualTheme.entries.count { it.styleGroup == VisualThemeStyleGroup.CHROMOSTEREOPSIS })
            assertEquals("3D Depth (Chromo)", VisualThemeStyleGroup.CHROMOSTEREOPSIS.displayLabel)

            // Verify exact posture breakdown: 1 System Dynamic + 6 Light + 43 Dark = 50
            assertEquals(1, AppVisualTheme.entries.count { it.followsSystemDarkLight })
            assertEquals(AppVisualTheme.SYSTEM_AUTO, AppVisualTheme.entries.single { it.followsSystemDarkLight })
            assertEquals(
                setOf(
                    AppVisualTheme.PEARL_PORCELAIN_GLOSS,
                    AppVisualTheme.MINT_MILK_ENAMEL,
                    AppVisualTheme.DIAMOND_ICE_CRYSTAL,
                    AppVisualTheme.CLOUD_FROSTED_ALABASTER,
                    AppVisualTheme.ROSE_OPAL_CRYSTAL,
                    AppVisualTheme.SOLAR_QUARTZ_CHROME
                ),
                AppVisualTheme.entries.filter { it.isLight }.toSet()
            )
            assertEquals(43, AppVisualTheme.entries.count { !it.isLight && !it.followsSystemDarkLight })

            // Verify legacy saved SharedPreferences enum keys migrate cleanly to 40-theme 3D equivalents
            val rawPrefs = app.getSharedPreferences("mintlayer_phone_notification_prefs", Context.MODE_PRIVATE)
            rawPrefs.edit().putString("visual_theme", "LIMESTONE_SOLID").commit()
            assertEquals(AppVisualTheme.DIAMOND_ICE_CRYSTAL, MintlayerNotificationHelper.loadPreferences(app).visualTheme)
            rawPrefs.edit().putString("visual_theme", "PORCELAIN_ATELIER").commit()
            assertEquals(AppVisualTheme.PEARL_PORCELAIN_GLOSS, MintlayerNotificationHelper.loadPreferences(app).visualTheme)
            rawPrefs.edit().putString("visual_theme", "VELVET_CRIMSON").commit()
            assertEquals(AppVisualTheme.RUBY_FACET_ICON, MintlayerNotificationHelper.loadPreferences(app).visualTheme)
            rawPrefs.edit().putString("visual_theme", "PITCH_OLED_MINT").commit()
            assertEquals(AppVisualTheme.OLED_MINT_CHROME, MintlayerNotificationHelper.loadPreferences(app).visualTheme)

            // Verify zero squircle terminology across all 40 themes and verify physical 3D ledge depth
            AppVisualTheme.entries.forEach { theme ->
                assertFalse(
                    "Theme ${theme.name} shapeSummary must not use squircle terminology: ${theme.shapeSummary}",
                    theme.shapeSummary.contains("squircle", ignoreCase = true)
                )
                assertFalse(
                    "Theme ${theme.name} description must not use squircle terminology: ${theme.description}",
                    theme.description.contains("squircle", ignoreCase = true)
                )
                assertTrue(
                    "Theme ${theme.name} must define a bold 3D extruded ledge >= 3.4dp",
                    theme.tactileSpec().ledgeHeightDp >= 3.4.dp
                )
            }

            // Verify 3D tactile finish physics across all 4 finish families
            AppVisualTheme.entries.filter { it.styleGroup == VisualThemeStyleGroup.GLOSSY_ENAMEL }.forEach { glossyTheme ->
                val spec = glossyTheme.tactileSpec()
                assertEquals(TactileFinishMode.GLOSSY_ENAMEL, spec.finishMode)
                assertTrue("Glossy theme ${glossyTheme.name} must have 3D shadow >= 9dp", spec.shadowElevation >= 9.dp)
                assertTrue("Glossy theme ${glossyTheme.name} must have strong top specular rim", spec.topRimAlpha >= 0.70f)
                assertTrue(
                    "Glossy theme ${glossyTheme.name} must have calibrated medium top dome sheen",
                    spec.innerSheenAlpha in 0.15f..0.24f
                )
                assertTrue("Glossy theme ${glossyTheme.name} must have cushioned bottom bevel", spec.bottomBevelAlpha >= 0.40f)
            }

            AppVisualTheme.entries.filter { it.styleGroup == VisualThemeStyleGroup.LIQUID_GLASS }.forEach { glassTheme ->
                val spec = glassTheme.tactileSpec()
                assertEquals(TactileFinishMode.LIQUID_GLASS, spec.finishMode)
                assertTrue("Glass theme ${glassTheme.name} must have floating shadow >= 9dp", spec.shadowElevation >= 9.dp)
                assertTrue(
                    "Glass theme ${glassTheme.name} must have calibrated medium diagonal glass refraction",
                    spec.glassRefractionAlpha in 0.14f..0.21f
                )
                assertTrue(
                    "Glass theme ${glassTheme.name} must have calibrated medium top sheen",
                    spec.innerSheenAlpha in 0.15f..0.23f
                )
                assertTrue("Glass theme ${glassTheme.name} must have frost rim catchlight", spec.topRimAlpha >= 0.65f)
            }

            AppVisualTheme.entries.filter { it.styleGroup == VisualThemeStyleGroup.JEWEL_PRISM }.forEach { jewelTheme ->
                val spec = jewelTheme.tactileSpec()
                assertEquals(TactileFinishMode.JEWEL_PRISM, spec.finishMode)
                assertTrue("Jewel theme ${jewelTheme.name} must have deep shadow >= 9dp", spec.shadowElevation >= 9.dp)
                assertTrue("Jewel theme ${jewelTheme.name} must have gem prism bounce", spec.prismBounceAlpha >= 0.40f)
                assertTrue("Jewel theme ${jewelTheme.name} must have facet rim light", spec.topRimAlpha >= 0.75f)
            }

            AppVisualTheme.entries.filter { it.styleGroup == VisualThemeStyleGroup.OLED_CHROME }.forEach { chromeTheme ->
                val spec = chromeTheme.tactileSpec()
                assertEquals(TactileFinishMode.CHROME_MIRROR, spec.finishMode)
                assertEquals(8.dp, spec.shadowElevation)
                assertTrue("Chrome theme ${chromeTheme.name} must have metallic mirror rim", spec.topRimAlpha >= 0.80f)
                if (!chromeTheme.isLight) {
                    assertEquals(
                        "Dark OLED Chrome theme ${chromeTheme.name} must have true #000000 background",
                        Color(0xFF000000),
                        chromeTheme.palette().background
                    )
                }
            }

            // Verify all 10 Chromostereopsis (3D Optical Depth) palettes, roles, guardrails & restart persistence
            val expectedChromoSpecs = listOf(
                Triple(AppVisualTheme.CHROMO_CLASSIC_RED_BLUE, "Chromo: Classic Red/Blue", Color(0xFFFF1E27) to Color(0xFF1A4BFF)),
                Triple(AppVisualTheme.CHROMO_CRIMSON_ABYSS, "Chromo: Crimson Abyss", Color(0xFFFF003C) to Color(0xFF3B00FF)),
                Triple(AppVisualTheme.CHROMO_SOLAR_ULTRAVIOLET, "Chromo: Solar Ultraviolet", Color(0xFFFF7A00) to Color(0xFF6A00FF)),
                Triple(AppVisualTheme.CHROMO_NEON_CYBER, "Chromo: Neon Cyber", Color(0xFFFF007F) to Color(0xFF0044FF)),
                Triple(AppVisualTheme.CHROMO_BLOOD_AND_ICE, "Chromo: Blood & Ice", Color(0xFFFF2A00) to Color(0xFF00C8FF)),
                Triple(AppVisualTheme.CHROMO_INFERNO_DEPTH, "Chromo: Inferno Depth", Color(0xFFFF5500) to Color(0xFF142BFF)),
                Triple(AppVisualTheme.CHROMO_LASER_RUBY, "Chromo: Laser Ruby", Color(0xFFE60026) to Color(0xFF0066FF)),
                Triple(AppVisualTheme.CHROMO_PLASMA_GOLD, "Chromo: Plasma Gold", Color(0xFFFFB800) to Color(0xFF5500FF)),
                Triple(AppVisualTheme.CHROMO_CORAL_TRENCH, "Chromo: Coral Trench", Color(0xFFFF3B30) to Color(0xFF007AFF)),
                Triple(AppVisualTheme.CHROMO_INFRARED_VOID, "Chromo: Infrared Void", Color(0xFFD90429) to Color(0xFF480CA8))
            )
            assertEquals(
                expectedChromoSpecs.map { it.first },
                AppVisualTheme.entries.filter { it.styleGroup == VisualThemeStyleGroup.CHROMOSTEREOPSIS }
            )
            expectedChromoSpecs.forEach { (theme, expectedName, popAndRecede) ->
                val (expectedPop, expectedRecede) = popAndRecede
                val p = theme.palette()
                val g = theme.geometry()
                val spec = theme.tactileSpec()

                assertEquals(expectedName, theme.displayName)
                assertFalse("Chromo theme ${theme.name} must be dark", theme.isLight)
                assertEquals(TactileFinishMode.CHROMOSTEREOPSIS, spec.finishMode)
                assertEquals(1.dp, g.borderWidth)

                assertEquals(Color(0xFF000000), p.background)
                assertEquals(Color(0xFF050508), p.surface)
                assertEquals(Color(0xFFFFFFFF), p.textPrimary)
                assertEquals(Color(0xFFB8C0CC), p.textSecondary)

                assertEquals(expectedPop, p.primaryAccent)
                assertEquals(expectedRecede, p.borderSubtle)
                assertEquals(expectedRecede, p.chartGridLine)
                assertEquals(expectedRecede, p.purpleAccent)

                // Readability guardrails: Pop text never on Recede background and vice versa
                assertTrue(
                    "onPrimaryAccent for ${theme.name} must be pure white or black",
                    p.onPrimaryAccent == Color(0xFFFFFFFF) || p.onPrimaryAccent == Color(0xFF000000)
                )
                assertNotEquals(p.primarySubdued, expectedRecede)
                assertNotEquals(p.surfaceElevated, expectedRecede)
                assertNotEquals(p.primaryAccent, expectedRecede)

                // Verify persistence across simulated app restart
                vm.setVisualTheme(theme)
                assertEquals(theme, MintlayerNotificationHelper.loadPreferences(app).visualTheme)
            }

            // Verify non-squircle 3D rounded bevel radii (8dp–12dp) and all 10 bundled Google Fonts across the 40 themes
            vm.setVisualTheme(AppVisualTheme.OLED_MINT_CHROME)
            assertEquals(Color(0xFF000000), ObsidianBackground)
            assertEquals(10.dp, AppThemeCardCornerRadius)
            assertEquals(1.35.dp, AppThemeBorderWidth)
            assertEquals(8.dp, ActiveVisualThemeState.currentTheme.tactileSpec().shadowElevation)
            assertEquals(BundledJetBrainsMonoFontFamily, AppVisualTheme.OLED_MINT_CHROME.primaryFontFamily())
            assertEquals(BundledJetBrainsMonoFontFamily, RobotoMonoFontFamily)

            vm.setVisualTheme(AppVisualTheme.OLED_INFRARED_GLASS)
            assertEquals(Color(0xFF000000), ObsidianBackground)
            assertEquals(8.dp, AppThemeCardCornerRadius)
            assertEquals(BundledRobotoMonoFontFamily, RobotoMonoFontFamily)

            vm.setVisualTheme(AppVisualTheme.OLED_PLATINUM_MERCURY)
            assertEquals(BundledIbmPlexMonoFontFamily, AppVisualTheme.OLED_PLATINUM_MERCURY.primaryFontFamily())
            assertEquals(BundledIbmPlexMonoFontFamily, RobotoMonoFontFamily)

            vm.setVisualTheme(AppVisualTheme.MIDNIGHT_SAPPHIRE_GEL)
            assertEquals(12.dp, AppThemeCardCornerRadius)
            assertEquals(12.dp, ActiveVisualThemeState.currentTheme.tactileSpec().shadowElevation)
            assertEquals(BundledChakraPetchFontFamily, AppVisualTheme.MIDNIGHT_SAPPHIRE_GEL.primaryFontFamily())
            assertEquals(BundledSoraFontFamily, RobotoMonoFontFamily)

            vm.setVisualTheme(AppVisualTheme.MINT_ENAMEL_ICON)
            assertEquals(11.dp, AppThemeCardCornerRadius)
            assertEquals(10.dp, ActiveVisualThemeState.currentTheme.tactileSpec().shadowElevation)
            assertEquals(BundledOutfitFontFamily, AppVisualTheme.MINT_ENAMEL_ICON.primaryFontFamily())

            vm.setVisualTheme(AppVisualTheme.DIAMOND_ICE_CRYSTAL)
            assertTrue(AppVisualTheme.DIAMOND_ICE_CRYSTAL.effectiveIsLight())
            assertEquals(11.dp, AppThemeCardCornerRadius)
            assertEquals(BundledPlusJakartaSansFontFamily, AppVisualTheme.DIAMOND_ICE_CRYSTAL.primaryFontFamily())

            vm.setVisualTheme(AppVisualTheme.TITANIUM_GLOSS_SHELL)
            assertEquals(8.dp, AppThemeCardCornerRadius)
            assertEquals(BundledSpaceGroteskFontFamily, AppVisualTheme.TITANIUM_GLOSS_SHELL.primaryFontFamily())

            vm.setVisualTheme(AppVisualTheme.RUBY_FACET_ICON)
            assertEquals(11.dp, AppThemeCardCornerRadius)
            assertEquals(12.dp, ActiveVisualThemeState.currentTheme.tactileSpec().shadowElevation)
            assertEquals(BundledSyneFontFamily, AppVisualTheme.RUBY_FACET_ICON.primaryFontFamily())

            vm.setVisualTheme(AppVisualTheme.SOLAR_QUARTZ_CHROME)
            assertTrue(AppVisualTheme.SOLAR_QUARTZ_CHROME.effectiveIsLight())
            assertEquals(Color(0xFFFFFFFF), OnAccentPrimary)
            assertEquals(BundledLoraFontFamily, AppVisualTheme.SOLAR_QUARTZ_CHROME.primaryFontFamily())
            assertEquals(BundledSoraFontFamily, RobotoMonoFontFamily)

            // Every typography style across all 40 themes must remain >= 14sp
            AppVisualTheme.entries.forEach { theme ->
                val typo = buildAppTypography(theme)
                listOf(
                    typo.displayLarge,
                    typo.headlineMedium,
                    typo.headlineSmall,
                    typo.titleLarge,
                    typo.titleMedium,
                    typo.titleSmall,
                    typo.bodyLarge,
                    typo.bodyMedium,
                    typo.bodySmall,
                    typo.labelLarge,
                    typo.labelMedium,
                    typo.labelSmall
                ).forEach { style ->
                    assertTrue(
                        "Expected fontSize >= 14sp for ${theme.name}, got ${style.fontSize}",
                        style.fontSize >= 14.sp
                    )
                }
            }

            vm.setVisualTheme(AppVisualTheme.OLED_MINT_CHROME)

            composeTestRule.setContent {
                val prefs by vm.notificationPreferences.collectAsState()
                MyApplicationTheme(
                    visualTheme = prefs.visualTheme,
                    isSystemDarkOverride = systemDarkOverride.value
                ) {
                    MainScreen(viewModel = vm)
                }
            }
            composeTestRule.waitForIdle()

            // 2. Verify Top Bar 3D slots remain flush edge-to-edge with zero gaps on 320dp phone
            val heartbeatBounds = composeTestRule.onNodeWithTag("header_heartbeat_btn").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            val alertsBounds = composeTestRule.onNodeWithTag("nav_alerts").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            val themeBounds = composeTestRule.onNodeWithTag("nav_theme_studio").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            val guideBounds = composeTestRule.onNodeWithTag("nav_guide").assertIsDisplayed().fetchSemanticsNode().boundsInRoot

            val minTouchPx = with(composeTestRule.density) { 47.5.dp.toPx() }
            val screenWidthPx = with(composeTestRule.density) { 320.dp.toPx() }
            val hubSlotBounds = listOf(heartbeatBounds, alertsBounds, themeBounds, guideBounds)
            assertEquals("Top Bar must start flush at left edge (0px)", 0f, hubSlotBounds.first().left, 1f)
            assertEquals("Top Bar must end flush at right edge (320dp)", screenWidthPx, hubSlotBounds.last().right, 1.5f)
            hubSlotBounds.forEachIndexed { idx, bounds ->
                assertTrue("Slot $idx touch width must be >= 48dp", bounds.width >= minTouchPx)
                assertTrue("Slot $idx touch height must be >= 48dp", bounds.height >= minTouchPx)
                if (idx < hubSlotBounds.lastIndex) {
                    assertEquals(
                        "Expected zero gap between Top Bar slot $idx and ${idx + 1}",
                        bounds.right,
                        hubSlotBounds[idx + 1].left,
                        1.5f
                    )
                }
            }

            // 3. Open full-screen Theme Studio from dedicated Top Bar Palette icon
            composeTestRule.onNodeWithTag("nav_theme_studio").performClick()
            composeTestRule.waitForIdle()
            assertEquals(7, vm.currentNavIndex.value)
            composeTestRule.onNodeWithTag("theme_studio_screen").assertIsDisplayed()
            composeTestRule.onNodeWithTag("theme_studio_active_hero").assertIsDisplayed()

            // Verify all 9 3D filter capsules (All, System, Glossy, Glass, Jewel, Chrome, 3D Depth (Chromo), Dark, Light) exist with >= 48dp height
            listOf(
                "ALL",
                "SYSTEM",
                "GLOSSY_ENAMEL",
                "LIQUID_GLASS",
                "JEWEL_PRISM",
                "OLED_CHROME",
                "CHROMOSTEREOPSIS",
                "DARK",
                "LIGHT"
            ).forEach { filterName ->
                val filterNode = composeTestRule.onNodeWithTag("theme_filter_$filterName")
                    .assertIsDisplayed()
                    .fetchSemanticsNode()
                assertTrue(
                    "Filter pill $filterName height must be >= 48dp",
                    filterNode.boundsInRoot.height >= minTouchPx
                )
            }

            // Verify "3D Depth (Chromo)" section header renders cleanly
            composeTestRule.onNodeWithTag("theme_studio_screen")
                .performScrollToNode(hasTestTag("theme_section_chromostereopsis"))
            composeTestRule.onNodeWithTag("theme_section_chromostereopsis").assertIsDisplayed()

            // Verify all 50 3D theme cards scroll into view on 320dp phone with zero ellipsis truncation
            AppVisualTheme.entries.forEach { theme ->
                composeTestRule.onNodeWithTag("theme_studio_screen")
                    .performScrollToNode(hasTestTag("theme_option_${theme.name}"))
                composeTestRule.onNodeWithTag("theme_option_${theme.name}")
                    .assertIsDisplayed()

                val cardTexts = mutableListOf<String>()
                fun collectTexts(node: androidx.compose.ui.semantics.SemanticsNode) {
                    node.config.getOrNull(SemanticsProperties.Text)?.forEach { cardTexts.add(it.text) }
                    node.children.forEach { collectTexts(it) }
                }
                collectTexts(composeTestRule.onNodeWithTag("theme_option_${theme.name}", useUnmergedTree = true).fetchSemanticsNode())
                cardTexts.forEach { txt ->
                    assertFalse("Truncated text detected in ${theme.name}: $txt", txt.contains("...") || txt.contains("…"))
                }
            }

            // Test System filter pill and verify SYSTEM_AUTO flips live between Dark and Light when OS night mode changes
            composeTestRule.onNodeWithTag("theme_studio_screen")
                .performScrollToNode(hasTestTag("theme_filter_SYSTEM"))
            composeTestRule.onNodeWithTag("theme_filter_SYSTEM").performClick()
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithTag("theme_option_SYSTEM_AUTO").assertIsDisplayed().performClick()
            composeTestRule.waitForIdle()
            assertEquals(AppVisualTheme.SYSTEM_AUTO, vm.notificationPreferences.value.visualTheme)
            assertFalse("SYSTEM_AUTO should be Dark when OS is in Dark mode", AppVisualTheme.SYSTEM_AUTO.effectiveIsLight())
            val darkSystemBg = ObsidianBackground

            systemDarkOverride.value = false
            composeTestRule.waitForIdle()
            assertTrue("SYSTEM_AUTO should flip to Light when OS switches to Light mode", AppVisualTheme.SYSTEM_AUTO.effectiveIsLight())
            val lightSystemBg = ObsidianBackground
            assertNotEquals("SYSTEM_AUTO background must change between OS Dark and OS Light", darkSystemBg, lightSystemBg)

            // Test Glossy, Glass, Jewel, and Chrome filter pills & live selection persistence
            composeTestRule.onNodeWithTag("theme_studio_screen")
                .performScrollToNode(hasTestTag("theme_filter_GLOSSY_ENAMEL"))
            composeTestRule.onNodeWithTag("theme_filter_GLOSSY_ENAMEL").performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("theme_studio_screen")
                .performScrollToNode(hasTestTag("theme_option_COBALT_LACQUER_DOME"))
            composeTestRule.onNodeWithTag("theme_option_COBALT_LACQUER_DOME").performClick()
            composeTestRule.waitForIdle()
            assertEquals(AppVisualTheme.COBALT_LACQUER_DOME, ActiveVisualThemeState.currentTheme)
            assertEquals(12.dp, ActiveVisualThemeState.currentTheme.tactileSpec().shadowElevation)

            composeTestRule.onNodeWithTag("theme_studio_screen")
                .performScrollToNode(hasTestTag("theme_filter_LIQUID_GLASS"))
            composeTestRule.onNodeWithTag("theme_filter_LIQUID_GLASS").performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("theme_studio_screen")
                .performScrollToNode(hasTestTag("theme_option_AURORA_BOREALIS_PANE"))
            composeTestRule.onNodeWithTag("theme_option_AURORA_BOREALIS_PANE").performClick()
            composeTestRule.waitForIdle()
            assertEquals(AppVisualTheme.AURORA_BOREALIS_PANE, ActiveVisualThemeState.currentTheme)
            assertEquals(12.dp, AppThemeCardCornerRadius)

            composeTestRule.onNodeWithTag("theme_studio_screen")
                .performScrollToNode(hasTestTag("theme_filter_JEWEL_PRISM"))
            composeTestRule.onNodeWithTag("theme_filter_JEWEL_PRISM").performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("theme_studio_screen")
                .performScrollToNode(hasTestTag("theme_option_DRAGONFRUIT_NEON_GEM"))
            composeTestRule.onNodeWithTag("theme_option_DRAGONFRUIT_NEON_GEM").performClick()
            composeTestRule.waitForIdle()
            assertEquals(AppVisualTheme.DRAGONFRUIT_NEON_GEM, ActiveVisualThemeState.currentTheme)
            assertEquals(AppVisualTheme.DRAGONFRUIT_NEON_GEM, MintlayerNotificationHelper.loadPreferences(app).visualTheme)
            composeTestRule.onNodeWithTag("theme_option_DRAGONFRUIT_NEON_GEM").assertIsSelected()
            assertEquals(Color(0xFFFF2E93), NeonCyan)

            composeTestRule.onNodeWithTag("theme_studio_screen")
                .performScrollToNode(hasTestTag("theme_filter_OLED_CHROME"))
            composeTestRule.onNodeWithTag("theme_filter_OLED_CHROME").performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("theme_studio_screen")
                .performScrollToNode(hasTestTag("theme_option_OLED_LIQUID_GOLD"))
            composeTestRule.onNodeWithTag("theme_option_OLED_LIQUID_GOLD").performClick()
            composeTestRule.waitForIdle()
            assertEquals(AppVisualTheme.OLED_LIQUID_GOLD, ActiveVisualThemeState.currentTheme)
            assertEquals(Color(0xFF000000), ObsidianBackground)

            // Test 3D Depth (Chromo) filter pill, live optical palette activation, and persistence
            composeTestRule.onNodeWithTag("theme_studio_screen")
                .performScrollToNode(hasTestTag("theme_filter_CHROMOSTEREOPSIS"))
            composeTestRule.onNodeWithTag("theme_filter_CHROMOSTEREOPSIS").performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("theme_section_chromostereopsis").assertIsDisplayed()
            composeTestRule.onNodeWithTag("theme_studio_screen")
                .performScrollToNode(hasTestTag("theme_option_CHROMO_CLASSIC_RED_BLUE"))
            composeTestRule.onNodeWithTag("theme_option_CHROMO_CLASSIC_RED_BLUE").performClick()
            composeTestRule.waitForIdle()
            assertEquals(AppVisualTheme.CHROMO_CLASSIC_RED_BLUE, ActiveVisualThemeState.currentTheme)
            assertEquals(AppVisualTheme.CHROMO_CLASSIC_RED_BLUE, MintlayerNotificationHelper.loadPreferences(app).visualTheme)
            composeTestRule.onNodeWithTag("theme_option_CHROMO_CLASSIC_RED_BLUE").assertIsSelected()
            assertEquals(Color(0xFF000000), ObsidianBackground)
            assertEquals(Color(0xFF050508), SurfaceDark)
            assertEquals(1.dp, AppThemeBorderWidth)
            assertEquals(Color(0xFFFF1E27), NeonCyan)
            assertEquals(Color(0xFF1A4BFF), BorderSubtle)
            assertEquals(Color(0xFF1A4BFF), ChartGridLineColor)
            assertEquals(Color(0xFF1A4BFF), PurpleAccent)
            assertEquals(Color(0xFFFFFFFF), TextPrimary)
            assertEquals(Color(0xFFB8C0CC), TextSecondary)

            composeTestRule.onNodeWithTag("theme_studio_screen")
                .performScrollToNode(hasTestTag("theme_option_CHROMO_INFRARED_VOID"))
            composeTestRule.onNodeWithTag("theme_option_CHROMO_INFRARED_VOID").performClick()
            composeTestRule.waitForIdle()
            assertEquals(AppVisualTheme.CHROMO_INFRARED_VOID, ActiveVisualThemeState.currentTheme)
            assertEquals(AppVisualTheme.CHROMO_INFRARED_VOID, MintlayerNotificationHelper.loadPreferences(app).visualTheme)
            assertEquals(Color(0xFFD90429), NeonCyan)
            assertEquals(Color(0xFF480CA8), BorderSubtle)

            // Tap flush Top Bar Back button to return cleanly to Radar Hub
            composeTestRule.onNodeWithTag("header_back_to_hub_btn").assertIsDisplayed().performClick()
            composeTestRule.waitForIdle()
            assertEquals(0, vm.currentNavIndex.value)
        } finally {
            systemDarkOverride.value = true
            vm.setVisualTheme(AppVisualTheme.OLED_MINT_CHROME)
            if (vm.isStreaming.value) {
                vm.toggleStream()
            }
        }
    }

    @Test
    fun allFiftyThemesAndBitcoinButtonPassWcagContrastSweep() {
        fun linearChannel(c: Float): Double =
            if (c <= 0.03928f) c / 12.92 else Math.pow((c + 0.055) / 1.055, 2.4)

        fun relativeLuminance(color: Color): Double =
            0.2126 * linearChannel(color.red) +
                0.7152 * linearChannel(color.green) +
                0.0722 * linearChannel(color.blue)

        fun contrastRatio(fg: Color, bg: Color): Double {
            val l1 = relativeLuminance(fg)
            val l2 = relativeLuminance(bg)
            return (maxOf(l1, l2) + 0.05) / (minOf(l1, l2) + 0.05)
        }

        val failures = mutableListOf<String>()
        fun check(label: String, fg: Color, bg: Color, minRatio: Double = 4.5) {
            val ratio = contrastRatio(fg, bg)
            if (ratio < minRatio) {
                failures.add("$label contrast=${String.format(java.util.Locale.US, "%.2f", ratio)}:1 (< ${minRatio}:1)")
            }
        }

        // P1-16: Bitcoin orange card CTA ink contrast on #F7931A (WCAG AAA >= 7.0:1; #0A0A0F achieves 8.60:1)
        check("BitcoinOnOrangeInk on #F7931A", com.example.ui.theme.BitcoinOnOrangeInk, Color(0xFFF7931A), 7.0)

        // Sweep all 50 themes (including both OS Dark and OS Light for SYSTEM_AUTO)
        val cases = buildList {
            AppVisualTheme.entries.forEach { theme ->
                if (theme.followsSystemDarkLight) {
                    add("${theme.name}(Dark)" to theme.palette(isSystemDark = true))
                    add("${theme.name}(Light)" to theme.palette(isSystemDark = false))
                } else {
                    add(theme.name to theme.palette(isSystemDark = !theme.isLight))
                }
            }
        }

        cases.forEach { (label, p) ->
            val isChromo = label.startsWith("CHROMO_")
            check("$label textPrimary/bg", p.textPrimary, p.background)
            check("$label textPrimary/surface", p.textPrimary, p.surface)
            check("$label textPrimary/surfaceElevated", p.textPrimary, p.surfaceElevated)
            check("$label textSecondary/bg", p.textSecondary, p.background)
            check("$label textSecondary/surface", p.textSecondary, p.surface)
            check("$label onPrimary/primary", p.onPrimaryAccent, p.primaryAccent)
            check("$label onPositive/positive", p.onPositiveGreen, p.positiveGreen)
            check("$label onWarning/warning", p.onWarningGold, p.warningGold)
            if (!isChromo) {
                check("$label primary/surface", p.primaryAccent, p.surface)
                check("$label positive/surface", p.positiveGreen, p.surface)
                check("$label warning/surface", p.warningGold, p.surface)
                check("$label negative/surface", p.negativeRed, p.surface)
                check("$label purple/surface", p.purpleAccent, p.surface)
            }
        }

        assertTrue(
            "WCAG 2.1 contrast failures detected:\n${failures.joinToString("\n")}",
            failures.isEmpty()
        )
    }
}

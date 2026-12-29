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
import com.example.data.model.Bech32mDisplayMode
import com.example.data.model.VisualThemeStyleGroup
import com.example.ui.components.Elevated3dCard
import com.example.ui.components.Mintlayer3dIcon
import com.example.ui.components.Mintlayer3dIconBadge
import com.example.ui.components.Mintlayer3dIconKind
import com.example.ui.components.ProtocolStatusPill
import com.example.ui.components.ProtocolStatusPillKind
import com.example.ui.components.Recessed3dWell
import com.example.ui.components.Tactile3dButton
import com.example.ui.components.Tactile3dPill
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.example.ui.notifications.MintlayerNotificationHelper
import com.example.ui.screens.MainScreen
import com.example.ui.theme.ActiveVisualThemeState
import com.example.ui.theme.AppThemeBorderWidth
import com.example.ui.theme.AppThemeCardCornerRadius
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.BundledChakraPetchFontFamily
import com.example.ui.theme.BundledIbmPlexMonoFontFamily
import com.example.ui.theme.BundledJetBrainsMonoFontFamily
import com.example.ui.theme.BundledPlusJakartaSansFontFamily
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
import com.example.ui.theme.TABULAR_NUMERALS_FEATURE_SETTINGS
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
    fun curatedTopTenThemesAndSafeMigrationWorkOnCompactPhone() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = MintlayerSurveillanceViewModel(app, autoStartNetworkSync = false)
        val systemDarkOverride = mutableStateOf(true)
        try {
            if (vm.isStreaming.value) {
                vm.toggleStream()
            }
            vm.setVisualTheme(AppVisualTheme.OLED_MINT_CHROME)

            // 1. Verify exactly 10 curated 3D themes spanning all 6 finish families
            assertEquals(10, AppVisualTheme.entries.size)
            assertEquals(1, AppVisualTheme.entries.count { it.styleGroup == VisualThemeStyleGroup.SYSTEM })
            assertEquals(2, AppVisualTheme.entries.count { it.styleGroup == VisualThemeStyleGroup.OLED_CHROME })
            assertEquals(2, AppVisualTheme.entries.count { it.styleGroup == VisualThemeStyleGroup.LIQUID_GLASS })
            assertEquals(2, AppVisualTheme.entries.count { it.styleGroup == VisualThemeStyleGroup.GLOSSY_ENAMEL })
            assertEquals(1, AppVisualTheme.entries.count { it.styleGroup == VisualThemeStyleGroup.JEWEL_PRISM })
            assertEquals(2, AppVisualTheme.entries.count { it.styleGroup == VisualThemeStyleGroup.CHROMOSTEREOPSIS })
            assertEquals("3D Depth (Chromo)", VisualThemeStyleGroup.CHROMOSTEREOPSIS.displayLabel)

            // Exact posture breakdown: 1 System Dynamic + 2 Light + 7 Dark = 10
            assertEquals(1, AppVisualTheme.entries.count { it.followsSystemDarkLight })
            assertEquals(AppVisualTheme.SYSTEM_AUTO, AppVisualTheme.entries.single { it.followsSystemDarkLight })
            assertEquals(
                setOf(
                    AppVisualTheme.DIAMOND_ICE_CRYSTAL,
                    AppVisualTheme.MINT_MILK_ENAMEL
                ),
                AppVisualTheme.entries.filter { it.isLight }.toSet()
            )
            assertEquals(7, AppVisualTheme.entries.count { !it.isLight && !it.followsSystemDarkLight })

            // 2. Verify safe silent migration for ALL 40 removed themes, legacy v1 keys & invalid values
            // while preserving all other saved NotificationPreferences intact
            val rawPrefs = app.getSharedPreferences("mintlayer_phone_notification_prefs", Context.MODE_PRIVATE)
            rawPrefs.edit()
                .putBoolean("phone_notifications_enabled", false)
                .putBoolean("price_alert_enabled", true)
                .putString("bech32m_display_mode", Bech32mDisplayMode.COMPACT.name)
                .commit()

            val removedAndLegacyKeys = listOf(
                // 40 removed v2 theme keys
                "PEARL_PORCELAIN_GLOSS", "MINT_ENAMEL_ICON", "OBSIDIAN_CANDY_EMERALD",
                "CRIMSON_SUPERCAR_GLOSS", "MIDNIGHT_SAPPHIRE_GEL", "AMBER_RESIN_CAPSULE",
                "ULTRAVIOLET_VINYL", "JADE_CERAMIC_GLOSS", "TITANIUM_GLOSS_SHELL",
                "CHERRY_ESPRESSO_GLAZE", "CYBER_LIME_ENAMEL", "CLOUD_FROSTED_ALABASTER",
                "ARCTIC_LIQUID_GLASS", "ABYSSAL_SEA_GLASS", "SMOKED_QUARTZ_LENS",
                "NEBULA_FROSTED_VIOLET", "GLACIAL_CYAN_DEW", "FOREST_MIST_GLASS",
                "BORDEAUX_WINE_CRYSTAL", "RAINDROP_SLATE_GLASS", "STARLIGHT_INDIGO_VAPOR",
                "HORIZON_TEAL_FROST", "ROSE_OPAL_CRYSTAL", "RUBY_FACET_ICON",
                "TOURMALINE_LAGOON", "TOPAZ_SOLAR_GEM", "TANZANITE_ION_PRISM",
                "DRAGONFRUIT_NEON_GEM", "SOLAR_QUARTZ_CHROME", "OLED_INFRARED_GLASS",
                "OLED_CYBER_SAPPHIRE", "OLED_PLATINUM_MERCURY", "CHROMO_CRIMSON_ABYSS",
                "CHROMO_NEON_CYBER", "CHROMO_BLOOD_AND_ICE", "CHROMO_INFERNO_DEPTH",
                "CHROMO_LASER_RUBY", "CHROMO_PLASMA_GOLD", "CHROMO_CORAL_TRENCH",
                "CHROMO_INFRARED_VOID",
                // Legacy v1 keys + edge cases
                "LIMESTONE_SOLID", "PORCELAIN_ATELIER", "VELVET_CRIMSON", "PITCH_OLED_MINT",
                "", "   ", "UNKNOWN_CORRUPTED_THEME_KEY"
            )
            removedAndLegacyKeys.forEach { retiredKey ->
                rawPrefs.edit().putString("visual_theme", retiredKey).commit()
                val loaded = MintlayerNotificationHelper.loadPreferences(app)
                assertEquals(
                    "Retired/unknown theme '$retiredKey' must silently fall back to OLED_MINT_CHROME",
                    AppVisualTheme.OLED_MINT_CHROME,
                    loaded.visualTheme
                )
                assertFalse("Other prefs (phoneNotificationsEnabled) must not be lost", loaded.phoneNotificationsEnabled)
                assertTrue("Other prefs (priceAlertEnabled) must not be lost", loaded.priceAlertEnabled)
                assertEquals("Other prefs (bech32mDisplayMode) must not be lost", Bech32mDisplayMode.COMPACT, loaded.bech32mDisplayMode)
            }
            // Reset test prefs cleanly
            rawPrefs.edit()
                .putBoolean("phone_notifications_enabled", true)
                .putBoolean("price_alert_enabled", false)
                .putString("bech32m_display_mode", Bech32mDisplayMode.FULL.name)
                .commit()

            // 3. Verify zero squircle terminology and physical 3D ledge depth across all 10 themes
            AppVisualTheme.entries.forEach { theme ->
                assertFalse(
                    "Theme ${theme.name} shapeSummary must not use squircle terminology",
                    theme.shapeSummary.contains("squircle", ignoreCase = true)
                )
                assertFalse(
                    "Theme ${theme.name} description must not use squircle terminology",
                    theme.description.contains("squircle", ignoreCase = true)
                )
                assertTrue(
                    "Theme ${theme.name} must define a bold 3D extruded ledge >= 3.5dp",
                    theme.tactileSpec().ledgeHeightDp >= 3.5.dp
                )
            }

            // 4. Verify 3D tactile finish physics across all finish families
            AppVisualTheme.entries.filter { it.styleGroup == VisualThemeStyleGroup.GLOSSY_ENAMEL }.forEach { glossy ->
                val spec = glossy.tactileSpec()
                assertEquals(TactileFinishMode.GLOSSY_ENAMEL, spec.finishMode)
                assertTrue(spec.shadowElevation >= 9.dp)
                assertTrue(spec.topRimAlpha >= 0.78f)
                assertTrue(spec.innerSheenAlpha in 0.15f..0.24f)
                assertTrue(spec.bottomBevelAlpha >= 0.44f)
            }

            AppVisualTheme.entries.filter { it.styleGroup == VisualThemeStyleGroup.LIQUID_GLASS }.forEach { glass ->
                val spec = glass.tactileSpec()
                assertEquals(TactileFinishMode.LIQUID_GLASS, spec.finishMode)
                assertTrue(spec.shadowElevation >= 9.dp)
                assertTrue(spec.glassRefractionAlpha in 0.15f..0.21f)
                assertTrue(spec.innerSheenAlpha in 0.15f..0.23f)
                assertTrue(spec.topRimAlpha >= 0.75f)
            }

            AppVisualTheme.entries.filter { it.styleGroup == VisualThemeStyleGroup.JEWEL_PRISM }.forEach { jewel ->
                val spec = jewel.tactileSpec()
                assertEquals(TactileFinishMode.JEWEL_PRISM, spec.finishMode)
                assertTrue(spec.shadowElevation >= 12.dp)
                assertTrue(spec.prismBounceAlpha >= 0.45f)
                assertTrue(spec.topRimAlpha >= 0.80f)
            }

            AppVisualTheme.entries.filter { it.styleGroup == VisualThemeStyleGroup.OLED_CHROME }.forEach { chrome ->
                val spec = chrome.tactileSpec()
                assertEquals(TactileFinishMode.CHROME_MIRROR, spec.finishMode)
                assertEquals(8.dp, spec.shadowElevation)
                assertTrue(spec.topRimAlpha >= 0.80f)
                assertEquals(Color(0xFF000000), chrome.palette().background)
            }

            // 5. Verify curated Chromostereopsis 3D Optical Depth themes & restart persistence
            val expectedChromoSpecs = listOf(
                Triple(AppVisualTheme.CHROMO_CLASSIC_RED_BLUE, "Chromo: Classic Red/Blue", Color(0xFFFF1E27) to Color(0xFF1A4BFF)),
                Triple(AppVisualTheme.CHROMO_SOLAR_ULTRAVIOLET, "Chromo: Solar Ultraviolet", Color(0xFFFF7A00) to Color(0xFF6A00FF))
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
                assertFalse(theme.isLight)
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
                assertNotEquals(p.primarySubdued, expectedRecede)

                vm.setVisualTheme(theme)
                assertEquals(theme, MintlayerNotificationHelper.loadPreferences(app).visualTheme)
            }

            // 6. Verify reactive tokens, ProtocolStatusPill dynamic colors & typography >= 14sp + tabular numerals
            vm.setVisualTheme(AppVisualTheme.OLED_MINT_CHROME)
            val oledStakedColor = ProtocolStatusPillKind.STAKED.color
            assertEquals(Color(0xFF000000), ObsidianBackground)
            assertEquals(12.dp, AppThemeCardCornerRadius)
            assertEquals(1.35.dp, AppThemeBorderWidth)
            assertEquals(BundledJetBrainsMonoFontFamily, AppVisualTheme.OLED_MINT_CHROME.primaryFontFamily())
            assertEquals(BundledJetBrainsMonoFontFamily, RobotoMonoFontFamily)

            vm.setVisualTheme(AppVisualTheme.OLED_LIQUID_GOLD)
            assertNotEquals("ProtocolStatusPillKind.color must react dynamically to theme changes", oledStakedColor, ProtocolStatusPillKind.STAKED.color)
            assertEquals(BundledSyneFontFamily, AppVisualTheme.OLED_LIQUID_GOLD.primaryFontFamily())
            assertEquals(BundledIbmPlexMonoFontFamily, RobotoMonoFontFamily)

            vm.setVisualTheme(AppVisualTheme.AMETHYST_GEODE_GLOSS)
            assertEquals(14.dp, AppThemeCardCornerRadius)
            assertEquals(BundledChakraPetchFontFamily, AppVisualTheme.AMETHYST_GEODE_GLOSS.primaryFontFamily())
            assertEquals(BundledSoraFontFamily, RobotoMonoFontFamily)

            vm.setVisualTheme(AppVisualTheme.DIAMOND_ICE_CRYSTAL)
            assertTrue(AppVisualTheme.DIAMOND_ICE_CRYSTAL.effectiveIsLight())
            assertEquals(13.dp, AppThemeCardCornerRadius)
            assertEquals(BundledPlusJakartaSansFontFamily, AppVisualTheme.DIAMOND_ICE_CRYSTAL.primaryFontFamily())

            vm.setVisualTheme(AppVisualTheme.CHROMO_CLASSIC_RED_BLUE)
            assertEquals(BundledSpaceGroteskFontFamily, AppVisualTheme.CHROMO_CLASSIC_RED_BLUE.primaryFontFamily())

            AppVisualTheme.entries.forEach { theme ->
                val typo = buildAppTypography(theme)
                assertEquals(TABULAR_NUMERALS_FEATURE_SETTINGS, typo.displayLarge.fontFeatureSettings)
                assertEquals(TABULAR_NUMERALS_FEATURE_SETTINGS, typo.headlineMedium.fontFeatureSettings)
                listOf(
                    typo.displayLarge, typo.headlineMedium, typo.headlineSmall,
                    typo.titleLarge, typo.titleMedium, typo.titleSmall,
                    typo.bodyLarge, typo.bodyMedium, typo.bodySmall,
                    typo.labelLarge, typo.labelMedium, typo.labelSmall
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

            // 7. Verify Top Bar 3D slots remain flush edge-to-edge with zero gaps on 320dp phone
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

            // Verify Pill-Shaped 3D Bottom Navigation Bar tabs are displayed and >= 48dp touch height
            composeTestRule.onNodeWithTag("main_bottom_nav").assertIsDisplayed()
            listOf("nav_wallets", "nav_chart", "nav_staking", "nav_feed").forEach { navTag ->
                val navBounds = composeTestRule.onNodeWithTag(navTag).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
                assertTrue("Bottom nav $navTag touch height must be >= 48dp", navBounds.height >= minTouchPx)
            }

            // 8. Open full-screen Theme Studio from Top Bar Faceted Gem icon
            composeTestRule.onNodeWithTag("nav_theme_studio").performClick()
            composeTestRule.waitForIdle()
            assertEquals(7, vm.currentNavIndex.value)
            composeTestRule.onNodeWithTag("theme_studio_screen").assertIsDisplayed()
            composeTestRule.onNodeWithTag("theme_studio_active_hero").assertIsDisplayed()

            // Verify all 9 3D filter pills exist with >= 48dp height
            listOf(
                "ALL", "OLED_CHROME", "LIQUID_GLASS", "GLOSSY_ENAMEL",
                "JEWEL_PRISM", "CHROMOSTEREOPSIS", "SYSTEM", "DARK", "LIGHT"
            ).forEach { filterName ->
                val filterNode = composeTestRule.onNodeWithTag("theme_filter_$filterName")
                    .assertIsDisplayed()
                    .fetchSemanticsNode()
                assertTrue(
                    "Filter pill $filterName height must be >= 48dp",
                    filterNode.boundsInRoot.height >= minTouchPx
                )
            }

            // Verify Chromostereopsis section header & all 10 live 3D preview cards scroll cleanly with zero ellipsis truncation
            composeTestRule.onNodeWithTag("theme_studio_screen")
                .performScrollToNode(hasTestTag("theme_section_chromostereopsis"))
            composeTestRule.onNodeWithTag("theme_section_chromostereopsis").assertIsDisplayed()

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

            // 9. Test live switching across System Auto, Glossy, Glass, Jewel, Chrome, and Chromostereopsis
            composeTestRule.onNodeWithTag("theme_studio_screen")
                .performScrollToNode(hasTestTag("theme_filter_SYSTEM"))
            composeTestRule.onNodeWithTag("theme_filter_SYSTEM").performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("theme_option_SYSTEM_AUTO").assertIsDisplayed().performClick()
            composeTestRule.waitForIdle()
            assertEquals(AppVisualTheme.SYSTEM_AUTO, vm.notificationPreferences.value.visualTheme)
            assertFalse(AppVisualTheme.SYSTEM_AUTO.effectiveIsLight())
            val darkSystemBg = ObsidianBackground

            systemDarkOverride.value = false
            composeTestRule.waitForIdle()
            assertTrue(AppVisualTheme.SYSTEM_AUTO.effectiveIsLight())
            assertNotEquals(darkSystemBg, ObsidianBackground)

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
            assertEquals(14.dp, AppThemeCardCornerRadius)

            composeTestRule.onNodeWithTag("theme_studio_screen")
                .performScrollToNode(hasTestTag("theme_filter_JEWEL_PRISM"))
            composeTestRule.onNodeWithTag("theme_filter_JEWEL_PRISM").performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("theme_studio_screen")
                .performScrollToNode(hasTestTag("theme_option_AMETHYST_GEODE_GLOSS"))
            composeTestRule.onNodeWithTag("theme_option_AMETHYST_GEODE_GLOSS").performClick()
            composeTestRule.waitForIdle()
            assertEquals(AppVisualTheme.AMETHYST_GEODE_GLOSS, ActiveVisualThemeState.currentTheme)
            assertEquals(AppVisualTheme.AMETHYST_GEODE_GLOSS, MintlayerNotificationHelper.loadPreferences(app).visualTheme)
            composeTestRule.onNodeWithTag("theme_option_AMETHYST_GEODE_GLOSS").assertIsSelected()
            assertEquals(Color(0xFFE879F9), NeonCyan)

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
                .performScrollToNode(hasTestTag("theme_option_CHROMO_SOLAR_ULTRAVIOLET"))
            composeTestRule.onNodeWithTag("theme_option_CHROMO_SOLAR_ULTRAVIOLET").performClick()
            composeTestRule.waitForIdle()
            assertEquals(AppVisualTheme.CHROMO_SOLAR_ULTRAVIOLET, ActiveVisualThemeState.currentTheme)
            assertEquals(Color(0xFFFF7A00), NeonCyan)
            assertEquals(Color(0xFF6A00FF), BorderSubtle)

            // Tap flush Top Bar Back button to return cleanly to Hub
            composeTestRule.onNodeWithTag("header_back_to_hub_btn").assertIsDisplayed().performClick()
            composeTestRule.waitForIdle()
            assertEquals(0, vm.currentNavIndex.value)
        } finally {
            systemDarkOverride.value = true
            vm.setVisualTheme(AppVisualTheme.OLED_MINT_CHROME)
            if (vm.isStreaming.value) {
                vm.toggleStream()
            }
            vm.closeForTest()
        }
    }

    @Test
    fun allTenCuratedThemesAndBitcoinButtonPassWcagContrastSweep() {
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

        // P1-16: Bitcoin orange card CTA ink contrast on #F7931A (WCAG AAA >= 7.0:1)
        check("BitcoinOnOrangeInk on #F7931A", com.example.ui.theme.BitcoinOnOrangeInk, Color(0xFFF7931A), 7.0)

        // Sweep all 10 curated themes (including both OS Dark and OS Light for SYSTEM_AUTO)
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
            check("$label textPrimary/surfaceRecessed", p.textPrimary, p.surfaceRecessed)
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

    @Test
    fun allCustom3dSectionIconsAndTactilePrimitivesRenderAcrossAllTenThemes() {
        val activeThemeState = mutableStateOf(AppVisualTheme.OLED_MINT_CHROME)
        var buttonClicks = 0
        var pillClicks = 0

        composeTestRule.setContent {
            MyApplicationTheme(visualTheme = activeThemeState.value) {
                Column(
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .testTag("audit_3d_showcase_column")
                ) {
                    Elevated3dCard(modifier = Modifier.testTag("audit_elevated_3d_card")) {
                        Recessed3dWell(modifier = Modifier.testTag("audit_recessed_3d_well")) {
                            Row {
                                ProtocolStatusPill(kind = ProtocolStatusPillKind.CONFIRMED)
                                ProtocolStatusPill(kind = ProtocolStatusPillKind.STAKED)
                            }
                        }
                        Tactile3dButton(
                            onClick = { buttonClicks++ },
                            modifier = Modifier.testTag("audit_tactile_3d_btn")
                        ) {
                            Text("PRESS 3D")
                        }
                        Tactile3dPill(
                            label = "PILL",
                            selected = true,
                            onClick = { pillClicks++ },
                            leadingIcon = Mintlayer3dIconKind.WALLET_VAULT,
                            modifier = Modifier.testTag("audit_tactile_3d_pill")
                        )
                        Mintlayer3dIconKind.entries.forEach { kind ->
                            Row {
                                Mintlayer3dIcon(
                                    kind = kind,
                                    statusDotColor = if (kind == Mintlayer3dIconKind.ALERTS_BELL) NeonCyan else null,
                                    modifier = Modifier.testTag("audit_icon_${kind.name}")
                                )
                                Mintlayer3dIconBadge(
                                    kind = kind,
                                    modifier = Modifier.testTag("audit_badge_${kind.name}")
                                )
                            }
                        }
                    }
                }
            }
        }

        AppVisualTheme.entries.forEach { theme ->
            activeThemeState.value = theme
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("audit_elevated_3d_card").assertIsDisplayed()
            composeTestRule.onNodeWithTag("audit_tactile_3d_btn").performClick()
            composeTestRule.onNodeWithTag("audit_tactile_3d_pill").performClick()
        }

        assertEquals(10, buttonClicks)
        assertEquals(10, pillClicks)
    }
}

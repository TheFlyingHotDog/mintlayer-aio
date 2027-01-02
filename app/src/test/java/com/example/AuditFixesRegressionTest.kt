package com.example

import android.app.Application
import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.MintlayerStakingMath
import com.example.data.remote.MintlayerApiV2Client
import com.example.poolops.PoolOpsCompanionClient
import com.example.poolops.PoolOpsCoreUpgradeReadiness
import com.example.poolops.PoolOpsPairingConfig
import com.example.poolops.PoolOpsTransportGuard
import com.example.ui.components.AppUpdateNoticeBanner
import com.example.ui.components.buildHardenedTokenIconOkHttpClient
import com.example.ui.screens.isSafeExternalHttpsUrl
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.viewmodel.MintlayerSurveillanceViewModel
import com.example.util.AppUpdateChecker
import com.example.util.AppUpdateNotice
import com.example.wallet.BridgeDirection
import com.example.wallet.BridgeSettlementStage
import com.example.wallet.BridgeTransferPersistenceStore
import com.example.wallet.HtlcSwapChainLeg
import com.example.wallet.HtlcSwapLifecycleStatus
import com.example.wallet.HtlcSwapPersistenceStore
import com.example.wallet.HtlcSwapRole
import com.example.wallet.PersistedHtlcSwapRecord
import com.example.wallet.TrackedBridgeTransfer
import java.io.BufferedReader
import java.io.IOException
import java.io.Reader
import java.io.StringReader
import java.math.BigDecimal
import java.math.BigInteger
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.BufferedSource
import okio.Source
import okio.Timeout
import okio.buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AuditFixesRegressionTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    // ───────────────────────────────────────────────────────────────────────────
    // 1. AppUpdateChecker & AppUpdateNoticeBanner
    // ───────────────────────────────────────────────────────────────────────────

    @Test
    fun appUpdateChecker_parsesHighestStableReleaseSkipsDraftsAndPrereleasesAndSanitizesUrls() {
        assertTrue(AppUpdateChecker.isRemoteVersionNewer("v2.2.0", "2.1.4"))
        assertTrue(AppUpdateChecker.isRemoteVersionNewer("2.1.5", "v2.1.4"))
        assertTrue(AppUpdateChecker.isRemoteVersionNewer("v3.0.0", "2.9.9"))
        assertFalse(AppUpdateChecker.isRemoteVersionNewer("v2.1.4", "2.1.4"))
        assertFalse(AppUpdateChecker.isRemoteVersionNewer("v2.1.3", "2.1.4"))
        assertFalse(AppUpdateChecker.isRemoteVersionNewer("v2.2.0-rc1", "2.1.4"))
        assertFalse(AppUpdateChecker.isRemoteVersionNewer("2.3.0-beta.1", "2.1.4"))
        assertFalse(AppUpdateChecker.isRemoteVersionNewer("not-a-semver", "2.1.4"))

        // URL sanitization: allowlist strictly https://github.com/TheFlyingHotDog/mintlayer-aio/releases/...
        val validTagUrl = "https://github.com/TheFlyingHotDog/mintlayer-aio/releases/tag/v2.2.0"
        assertEquals(validTagUrl, AppUpdateChecker.sanitizeReleaseUrl(validTagUrl))
        assertEquals(
            AppUpdateChecker.RELEASES_PAGE_FALLBACK_URL,
            AppUpdateChecker.sanitizeReleaseUrl("http://github.com/TheFlyingHotDog/mintlayer-aio/releases/tag/v2.2.0")
        )
        assertEquals(
            AppUpdateChecker.RELEASES_PAGE_FALLBACK_URL,
            AppUpdateChecker.sanitizeReleaseUrl("https://evil.example/TheFlyingHotDog/mintlayer-aio/releases/tag/v2.2.0")
        )
        assertEquals(
            AppUpdateChecker.RELEASES_PAGE_FALLBACK_URL,
            AppUpdateChecker.sanitizeReleaseUrl("https://github.com/OtherUser/mintlayer-aio/releases/tag/v2.2.0")
        )
        assertEquals(
            AppUpdateChecker.RELEASES_PAGE_FALLBACK_URL,
            AppUpdateChecker.sanitizeReleaseUrl("https://user:pass@github.com/TheFlyingHotDog/mintlayer-aio/releases/tag/v2.2.0")
        )
        assertEquals(
            AppUpdateChecker.RELEASES_PAGE_FALLBACK_URL,
            AppUpdateChecker.sanitizeReleaseUrl("javascript:alert(1)")
        )

        val releasesJson = """
            [
              {
                "tag_name": "v2.5.0",
                "name": "Draft Release",
                "draft": true,
                "prerelease": false,
                "html_url": "https://github.com/TheFlyingHotDog/mintlayer-aio/releases/tag/v2.5.0",
                "body": "Should be skipped because draft=true"
              },
              {
                "tag_name": "v2.4.0",
                "name": "Flagged Prerelease",
                "draft": false,
                "prerelease": true,
                "html_url": "https://github.com/TheFlyingHotDog/mintlayer-aio/releases/tag/v2.4.0",
                "body": "Should be skipped because prerelease=true"
              },
              {
                "tag_name": "v2.3.0-rc1",
                "name": "Unflagged RC Suffix",
                "draft": false,
                "prerelease": false,
                "html_url": "https://github.com/TheFlyingHotDog/mintlayer-aio/releases/tag/v2.3.0-rc1",
                "body": "Should be skipped due to -rc1 suffix even if prerelease flag is false"
              },
              {
                "tag_name": "v2.1.6",
                "name": "Mintlayer AIO v2.1.6",
                "draft": false,
                "prerelease": false,
                "html_url": "https://github.com/TheFlyingHotDog/mintlayer-aio/releases/tag/v2.1.6",
                "body": "Smaller patch release"
              },
              {
                "tag_name": "v2.2.0",
                "name": "Mintlayer AIO v2.2.0",
                "draft": false,
                "prerelease": false,
                "html_url": "https://evil.example/hijack",
                "published_at": "2026-12-01T12:00:00Z",
                "body": "## Highlights\n- Hardware KeyMint CryptoObject support and Core v1.5.0 hardening"
              },
              {
                "tag_name": "v2.1.4",
                "name": "Current Installed",
                "draft": false,
                "prerelease": false,
                "html_url": "https://github.com/TheFlyingHotDog/mintlayer-aio/releases/tag/v2.1.4",
                "body": "Already installed"
              }
            ]
        """.trimIndent()

        val notice = AppUpdateChecker.parseLatestStableAppReleaseJson(releasesJson, currentVersion = "2.1.4")
        assertNotNull(notice)
        assertEquals("v2.2.0", notice!!.latestVersionTag)
        assertEquals("v2.1.4", notice.installedVersion)
        assertEquals(
            "Foreign html_url must fall back to official GitHub releases URL",
            AppUpdateChecker.RELEASES_PAGE_FALLBACK_URL,
            notice.releaseUrl
        )
        assertTrue(notice.summary.contains("Highlights") || notice.summary.contains("Hardware KeyMint"))
        assertEquals("2026-12-01T12:00:00Z", notice.publishedAtIso)

        // When already on v2.2.0, returns null
        assertNull(AppUpdateChecker.parseLatestStableAppReleaseJson(releasesJson, currentVersion = "2.2.0"))
    }

    @Test
    fun appUpdateChecker_persistsPerVersionDismissAndBannerTriggersCallbacks(): Unit = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        AppUpdateChecker.clearDismissed(ctx)

        assertFalse(AppUpdateChecker.isDismissed(ctx, "v2.2.0"))
        AppUpdateChecker.dismissVersion(ctx, "v2.2.0")
        assertTrue(AppUpdateChecker.isDismissed(ctx, "v2.2.0"))
        assertTrue(AppUpdateChecker.isDismissed(ctx, "2.2.0"))
        assertFalse("Newer version must not be suppressed by prior dismiss", AppUpdateChecker.isDismissed(ctx, "v2.2.1"))

        val mockHttp = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val body = """
                    [
                      {
                        "tag_name": "v9.9.0",
                        "name": "Mintlayer AIO v9.9.0",
                        "draft": false,
                        "prerelease": false,
                        "html_url": "https://github.com/TheFlyingHotDog/mintlayer-aio/releases/tag/v9.9.0",
                        "body": "Major mainnet release"
                      }
                    ]
                """.trimIndent()
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

        val found = AppUpdateChecker.checkForUpdate(ctx, force = true, httpClient = mockHttp, nowMs = 1_800_000_000_000L)
        assertNotNull(found)
        assertEquals("v9.9.0", found!!.latestVersionTag)

        AppUpdateChecker.dismissVersion(ctx, "v9.9.0")
        assertNull(
            "Dismissed version must return null on cached check",
            AppUpdateChecker.checkForUpdate(ctx, force = false, httpClient = mockHttp, nowMs = 1_800_000_060_000L)
        )
        assertNotNull(
            "ignoreDismissed=true must still expose cached update notice",
            AppUpdateChecker.loadCachedNotice(ctx, ignoreDismissed = true)
        )

        var openedUrl: String? = null
        var dismissed = false
        composeTestRule.setContent {
            MyApplicationTheme {
                AppUpdateNoticeBanner(
                    notice = AppUpdateNotice(
                        latestVersionTag = "v9.9.0",
                        installedVersion = "v2.1.4",
                        summary = "Major mainnet release",
                        releaseUrl = "https://github.com/TheFlyingHotDog/mintlayer-aio/releases/tag/v9.9.0"
                    ),
                    onOpenRelease = { openedUrl = it },
                    onDismiss = { dismissed = true }
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("app_update_notice_banner").assertIsDisplayed()
        composeTestRule.onNodeWithText("Update Available — Mintlayer AIO v9.9.0").assertIsDisplayed()
        composeTestRule.onNodeWithTag("app_update_get_btn").performClick()
        assertEquals("https://github.com/TheFlyingHotDog/mintlayer-aio/releases/tag/v9.9.0", openedUrl)
        composeTestRule.onNodeWithTag("app_update_dismiss_btn").performClick()
        assertTrue(dismissed)

        AppUpdateChecker.clearDismissed(ctx)
    }

    @Test
    fun appUpdateChecker_resolvesRecommendedApkAbiAndBannerDisplaysIt() {
        assertEquals("arm64-v8a", AppUpdateChecker.resolveRecommendedApkAbi(arrayOf("arm64-v8a", "armeabi-v7a")))
        assertEquals("arm64-v8a", AppUpdateChecker.resolveRecommendedApkAbi(arrayOf(" ARM64-V8A ")))
        assertEquals("armeabi-v7a", AppUpdateChecker.resolveRecommendedApkAbi(arrayOf("armeabi-v7a", "armeabi")))
        assertEquals("arm64-v8a", AppUpdateChecker.resolveRecommendedApkAbi(arrayOf("x86_64", "arm64-v8a")))
        assertEquals("armeabi-v7a", AppUpdateChecker.resolveRecommendedApkAbi(arrayOf("x86", "armeabi-v7a")))
        assertNull(AppUpdateChecker.resolveRecommendedApkAbi(arrayOf("x86_64", "x86")))
        assertNull(AppUpdateChecker.resolveRecommendedApkAbi(emptyArray()))

        composeTestRule.setContent {
            MyApplicationTheme {
                AppUpdateNoticeBanner(
                    notice = AppUpdateNotice(
                        latestVersionTag = "v2.2.0",
                        installedVersion = "v2.1.5",
                        summary = "Smaller per-ABI APKs",
                        releaseUrl = "https://github.com/TheFlyingHotDog/mintlayer-aio/releases/tag/v2.2.0"
                    ),
                    onOpenRelease = {},
                    onDismiss = {},
                    deviceAbi = "arm64-v8a"
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("app_update_banner_installed").assertIsDisplayed()
        composeTestRule.onNodeWithText("Installed: v2.1.5").assertIsDisplayed()
        composeTestRule.onNodeWithTag("app_update_banner_abi").assertIsDisplayed()
        composeTestRule.onNodeWithText("Device ABI: arm64-v8a").assertIsDisplayed()
    }

    @Test
    fun appUpdateNoticeBanner_hidesAbiRowWhenDeviceAbiIsNull() {
        composeTestRule.setContent {
            MyApplicationTheme {
                AppUpdateNoticeBanner(
                    notice = AppUpdateNotice(
                        latestVersionTag = "v2.2.0",
                        installedVersion = "v2.1.5",
                        summary = "Smaller per-ABI APKs",
                        releaseUrl = "https://github.com/TheFlyingHotDog/mintlayer-aio/releases/tag/v2.2.0"
                    ),
                    onOpenRelease = {},
                    onDismiss = {},
                    deviceAbi = null
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Installed: v2.1.5").assertIsDisplayed()
        composeTestRule.onNodeWithTag("app_update_banner_abi").assertDoesNotExist()
    }

    // ───────────────────────────────────────────────────────────────────────────
    // 2. PoolOpsCoreUpgradeReadiness & PoolOpsCompanionClient.parseHealthJson
    // ───────────────────────────────────────────────────────────────────────────

    @Test
    fun poolOpsCoreUpgradeReadiness_handlesRbbVersionStringNewerCorePrereleaseSkewAndNoDoubleV() {
        assertEquals(true, PoolOpsCoreUpgradeReadiness.isVersionAtLeast("mintlayer-core v1.5.0 (RBB Lab Official)"))
        assertEquals(true, PoolOpsCoreUpgradeReadiness.isVersionAtLeast("mintlayer-core v1.5.1 (RBB Lab Official)"))
        assertEquals(true, PoolOpsCoreUpgradeReadiness.isVersionAtLeast("mintlayer-core v1.5.2 (RBB Lab Official)"))
        assertEquals(true, PoolOpsCoreUpgradeReadiness.isVersionAtLeast("mintlayer-core v1.5.3 (RBB Lab Official)"))
        assertEquals(false, PoolOpsCoreUpgradeReadiness.isVersionAtLeast("mintlayer-core v1.5.4 (RBB Lab Official)"))
        assertEquals(
            PoolOpsCoreUpgradeReadiness.COMPAT_STATUS_UNSUPPORTED_NEWER,
            PoolOpsCoreUpgradeReadiness.classifyCoreCompatibility("mintlayer-core v1.5.4 (RBB Lab Official)")
        )
        assertEquals(false, PoolOpsCoreUpgradeReadiness.isVersionAtLeast("v1.5.1-rc1"))
        assertEquals(false, PoolOpsCoreUpgradeReadiness.isVersionAtLeast("1.6.0"))
        assertEquals(false, PoolOpsCoreUpgradeReadiness.isVersionAtLeast("1.4.5"))
        assertTrue(PoolOpsCoreUpgradeReadiness.SUPPORTED_CORE_RANGE.contains(">=1.5.0 <=1.5.3"))
        assertEquals("1.5.0", PoolOpsCoreUpgradeReadiness.normalizeTargetVersion("vv1.5.0"))
        assertEquals("1.5.0", PoolOpsCoreUpgradeReadiness.normalizeTargetVersion("v1.5.0"))
        assertEquals("1.5.3", PoolOpsCoreUpgradeReadiness.normalizeTargetVersion(""))
        assertEquals("1.5.3", PoolOpsCoreUpgradeReadiness.normalizeTargetVersion("vv1.5.3"))

        // 1. Compatible RBB Lab Official v1.5.0 + double-v target_version normalized cleanly
        // Must NOT falsely claim "CORE v1.5.2 READY" on a v1.5.0 node, and must NOT duplicate headline into warningMessage.
        val okJson = """
            {
              "schema_version": 1,
              "node_id": "poolops-1",
              "network": "mainnet",
              "node_version": "mintlayer-core v1.5.0 (RBB Lab Official)",
              "status": "HEALTHY",
              "sync": { "is_synced": true, "best_block_height": 805000 },
              "telemetry": {
                "core_upgrade": {
                  "node_daemon_version": "1.5.0",
                  "wallet_daemon_version": "1.5.0",
                  "target_version": "vv1.5.0",
                  "recommended_version": "v1.5.2",
                  "activation_block_height": 806500,
                  "is_core_v150_compatible": true,
                  "headline": "Mintlayer Core v1.5.0 ready for Mainnet fork"
                }
              }
            }
        """.trimIndent()
        val okSnap = PoolOpsCompanionClient.parseHealthJson(okJson)
        val okReady = okSnap.upgradeReadiness!!
        assertTrue(okReady.isNodeReady)
        assertFalse(okReady.upgradeRequired)
        assertFalse(okReady.requiresPoolOpsUpdate)
        assertEquals("1.5.0", okReady.targetVersion)
        assertEquals("1.5.2", okReady.recommendedVersion)
        assertEquals("1.5.0", okReady.nodeDaemonVersion)
        assertEquals("1.5.0", okReady.walletDaemonVersion)
        assertFalse("Status label must never contain double-v: ${okReady.statusLabel}", okReady.statusLabel.contains("vv", ignoreCase = true))
        assertEquals("CORE v1.5.0 COMPATIBLE (v1.5.2 AVAILABLE)", okReady.statusLabel)
        assertEquals(806_500L, okReady.consensusForkHeight)
        assertEquals(1_500L, okReady.blocksRemaining)
        assertEquals("Mintlayer Core v1.5.0 ready for Mainnet fork", okReady.headline)
        assertEquals("warningMessage must not duplicate headline when warning/detail absent", "", okReady.warningMessage)
        assertEquals(PoolOpsCoreUpgradeReadiness.COMPAT_STATUS_COMPATIBLE, okReady.compatibilityStatus)

        // 1b. Installed v1.5.1 with recommended v1.5.2 -> "CORE v1.5.1 COMPATIBLE (v1.5.2 AVAILABLE)"
        val v151Json = """
            {
              "schema_version": 1,
              "node_id": "poolops-151",
              "network": "mainnet",
              "node_version": "mintlayer-core v1.5.1 (RBB Lab Official)",
              "status": "HEALTHY",
              "sync": { "is_synced": true, "best_block_height": 805000 },
              "telemetry": {
                "core_upgrade": {
                  "installed_version": "v1.5.1",
                  "node_daemon_version": "1.5.1",
                  "wallet_daemon_version": "1.5.1",
                  "target_version": "v1.5.1",
                  "recommended_version": "v1.5.2",
                  "activation_block_height": 806500,
                  "is_core_v150_compatible": true,
                  "headline": "Mintlayer Core v1.5.1 ready for Block #806,500 activation (v1.5.2 available)",
                  "detail": "Running compatible Core v1.5.1; v1.5.2 recommended."
                }
              }
            }
        """.trimIndent()
        val v151Ready = PoolOpsCompanionClient.parseHealthJson(v151Json).upgradeReadiness!!
        assertTrue(v151Ready.isNodeReady)
        assertEquals("CORE v1.5.1 COMPATIBLE (v1.5.2 AVAILABLE)", v151Ready.statusLabel)
        assertEquals("Running compatible Core v1.5.1; v1.5.2 recommended.", v151Ready.detail)
        assertEquals("Running compatible Core v1.5.1; v1.5.2 recommended.", v151Ready.warningMessage)

        // 1b2. Installed v1.5.2 with recommended v1.5.3 -> "CORE v1.5.2 COMPATIBLE (v1.5.3 AVAILABLE)"
        val v152Json = """
            {
              "schema_version": 1,
              "node_id": "poolops-152",
              "network": "mainnet",
              "node_version": "mintlayer-core v1.5.2 (RBB Lab Official)",
              "status": "HEALTHY",
              "sync": { "is_synced": true, "best_block_height": 805000 },
              "telemetry": {
                "core_upgrade": {
                  "installed_version": "v1.5.2",
                  "node_daemon_version": "1.5.2",
                  "wallet_daemon_version": "1.5.2",
                  "target_version": "v1.5.2",
                  "recommended_version": "v1.5.3",
                  "activation_block_height": 806500,
                  "is_core_v150_compatible": true,
                  "headline": "Mintlayer Core v1.5.2 ready for Block #806,500 activation (v1.5.3 available)",
                  "detail": "Running compatible Core v1.5.2; v1.5.3 recommended."
                }
              }
            }
        """.trimIndent()
        val v152Ready = PoolOpsCompanionClient.parseHealthJson(v152Json).upgradeReadiness!!
        assertTrue(v152Ready.isNodeReady)
        assertEquals("CORE v1.5.2 COMPATIBLE (v1.5.3 AVAILABLE)", v152Ready.statusLabel)
        assertEquals("Running compatible Core v1.5.2; v1.5.3 recommended.", v152Ready.detail)
        assertEquals("Running compatible Core v1.5.2; v1.5.3 recommended.", v152Ready.warningMessage)

        // 1b3. Installed v1.5.3 with recommended v1.5.3 -> "CORE v1.5.3 READY"
        val v153ReadyJson = """
            {
              "schema_version": 1,
              "node_id": "poolops-153",
              "network": "mainnet",
              "node_version": "mintlayer-core v1.5.3 (RBB Lab Official)",
              "status": "HEALTHY",
              "sync": { "is_synced": true, "best_block_height": 805000 },
              "telemetry": {
                "core_upgrade": {
                  "installed_version": "v1.5.3",
                  "node_daemon_version": "1.5.3",
                  "wallet_daemon_version": "1.5.3",
                  "target_version": "v1.5.3",
                  "recommended_version": "v1.5.3",
                  "activation_block_height": 806500,
                  "is_core_v150_compatible": true,
                  "headline": "Mintlayer Core v1.5.3 ready for Block #806,500 activation",
                  "detail": "Running recommended stable Core v1.5.3."
                }
              }
            }
        """.trimIndent()
        val v153Ready = PoolOpsCompanionClient.parseHealthJson(v153ReadyJson).upgradeReadiness!!
        assertTrue(v153Ready.isNodeReady)
        assertEquals("CORE v1.5.3 READY", v153Ready.statusLabel)
        assertEquals("Running recommended stable Core v1.5.3.", v153Ready.detail)
        assertEquals("Running recommended stable Core v1.5.3.", v153Ready.warningMessage)

        // 1c. Core release-notes parser strips GitHub download/Docker/SHA-256 boilerplate and preserves curated notes
        val boilerplateBody = """
            Release version 1.5.3

            Please download the appropriate package for your system.

            Docker Images
            Find docker images in the docker hub:
            https://hub.docker.com/u/mintlayer

            File Hashes (SHA256):
            ```
            64d4b02251d7b658cd8eba3298fad450ba581e5f83d03c64cac088d32005679d  Mintlayer_Node_win_1.5.3.zip
            ```
        """.trimIndent()
        val curatedFallback = listOf("Wallet node RPC auto-reconnect without request replay and API v2 unconcluded order owner discovery.")
        val extractedNotes = MintlayerSurveillanceViewModel.extractSubstantiveCoreReleaseNotes(
            rawBody = boilerplateBody,
            tag = "v1.5.3",
            curatedFallback = curatedFallback
        )
        assertEquals(curatedFallback, extractedNotes)

        // 2a. Unaudited next-patch Core v1.5.4 -> unsupported_newer_core & requiresPoolOpsUpdate == true
        val v154Json = """
            {
              "schema_version": 1,
              "node_id": "poolops-v154",
              "network": "mainnet",
              "node_version": "mintlayer-core v1.5.4 (RBB Lab Official)",
              "status": "DEGRADED",
              "sync": { "is_synced": true, "best_block_height": 850000 }
            }
        """.trimIndent()
        val v154Ready = PoolOpsCompanionClient.parseHealthJson(v154Json).upgradeReadiness!!
        assertFalse(v154Ready.isNodeReady)
        assertTrue(v154Ready.requiresPoolOpsUpdate)
        assertEquals(PoolOpsCoreUpgradeReadiness.COMPAT_STATUS_UNSUPPORTED_NEWER, v154Ready.compatibilityStatus)
        assertEquals("POOLOPS UPDATE REQUIRED", v154Ready.statusLabel)

        // 2b. Unsupported newer Core v1.6.0 -> unsupported_newer_core & requiresPoolOpsUpdate == true
        val v16Json = """
            {
              "schema_version": 1,
              "node_id": "poolops-v16",
              "network": "mainnet",
              "node_version": "mintlayer-core v1.6.0 (RBB Lab Official)",
              "status": "DEGRADED",
              "sync": { "is_synced": true, "best_block_height": 900000 }
            }
        """.trimIndent()
        val v16Ready = PoolOpsCompanionClient.parseHealthJson(v16Json).upgradeReadiness!!
        assertFalse(v16Ready.isNodeReady)
        assertTrue(v16Ready.requiresPoolOpsUpdate)
        assertEquals(PoolOpsCoreUpgradeReadiness.COMPAT_STATUS_UNSUPPORTED_NEWER, v16Ready.compatibilityStatus)

        // 3. Prerelease Core v1.5.1-rc1 -> prerelease_blocked, requiresPoolOpsUpdate == true & distinct status label
        val rcJson = """
            {
              "schema_version": 1,
              "node_id": "poolops-rc",
              "network": "mainnet",
              "node_version": "v1.5.1-rc1",
              "status": "DEGRADED",
              "sync": { "is_synced": true, "best_block_height": 807000 }
            }
        """.trimIndent()
        val rcReady = PoolOpsCompanionClient.parseHealthJson(rcJson).upgradeReadiness!!
        assertFalse(rcReady.isNodeReady)
        assertTrue(rcReady.requiresPoolOpsUpdate)
        assertEquals(PoolOpsCoreUpgradeReadiness.COMPAT_STATUS_PRERELEASE_BLOCKED, rcReady.compatibilityStatus)
        assertEquals("PRERELEASE CORE BLOCKED", rcReady.statusLabel)

        // 4. daemon_version_skew_critical overrides compatible node version and forces isNodeReady == false
        val skewJson = """
            {
              "schema_version": 1,
              "node_id": "poolops-skew",
              "network": "mainnet",
              "node_version": "mintlayer-core v1.5.0 (RBB Lab Official)",
              "status": "DEGRADED",
              "sync": { "is_synced": true, "best_block_height": 806600 },
              "telemetry": {
                "core_upgrade": {
                  "target_version": "v1.5.0",
                  "activation_block_height": 806500,
                  "is_core_v150_compatible": true,
                  "daemon_version_skew": true,
                  "daemon_version_skew_critical": true,
                  "headline": "node-daemon v1.5.0 and wallet-rpc-daemon v1.4.5 mismatch"
                }
              }
            }
        """.trimIndent()
        val skewReady = PoolOpsCompanionClient.parseHealthJson(skewJson).upgradeReadiness!!
        assertFalse("Critical daemon skew must force isNodeReady=false", skewReady.isNodeReady)
        assertTrue(skewReady.daemonVersionSkew)
        assertTrue(skewReady.daemonVersionSkewCritical)
        assertTrue(skewReady.statusLabel.contains("SKEW", ignoreCase = true))
        assertEquals("node-daemon v1.5.0 and wallet-rpc-daemon v1.4.5 mismatch", skewReady.headline)
    }

    // ───────────────────────────────────────────────────────────────────────────
    // 3. PoolOpsTransportGuard.resolveColdDecommissionCallbackUrl
    // ───────────────────────────────────────────────────────────────────────────

    @Test
    fun poolOpsTransportGuard_allowsLanTailscaleFallbackAndFailsClosedOnUntrustedPublicHosts() {
        val lanPaired = PoolOpsPairingConfig(
            nodeId = "poolops-home",
            label = "Home Node",
            baseUrl = "https://192.168.1.50:3001",
            certFingerprintSha256 = "a".repeat(64)
        )
        val tailscalePaired = PoolOpsPairingConfig(
            nodeId = "poolops-ts",
            label = "Tailscale Node",
            baseUrl = "https://poolops-pc.tail9a8b7.ts.net",
            certFingerprintSha256 = ""
        )

        // LAN paired + Tailscale callback_url -> safely routes via paired LAN baseUrl
        val lanToTs = PoolOpsTransportGuard.resolveColdDecommissionCallbackUrl(
            callbackUrl = "https://poolops-pc.tail9a8b7.ts.net/api/poolops/v1/cold-decommission/broadcast",
            pairedConfig = lanPaired
        )
        assertTrue(lanToTs.isSuccess)
        assertTrue(lanToTs.getOrThrow().usedPairedBaseUrlFallback)
        assertEquals(
            "https://192.168.1.50:3001/api/poolops/v1/cold-decommission/broadcast",
            lanToTs.getOrThrow().targetBroadcastUrl
        )

        // Tailscale paired + LAN callback_url -> safely routes via paired Tailscale baseUrl
        val tsToLan = PoolOpsTransportGuard.resolveColdDecommissionCallbackUrl(
            callbackUrl = "https://192.168.1.50:3001/api/poolops/v1/cold-decommission/broadcast",
            pairedConfig = tailscalePaired
        )
        assertTrue(tsToLan.isSuccess)
        assertTrue(tsToLan.getOrThrow().usedPairedBaseUrlFallback)
        assertEquals(
            "https://poolops-pc.tail9a8b7.ts.net/api/poolops/v1/cold-decommission/broadcast",
            tsToLan.getOrThrow().targetBroadcastUrl
        )

        // Exact same-origin succeeds without fallback
        val sameOrigin = PoolOpsTransportGuard.resolveColdDecommissionCallbackUrl(
            callbackUrl = "https://192.168.1.50:3001/api/poolops/v1/cold-decommission/broadcast",
            pairedConfig = lanPaired
        )
        assertTrue(sameOrigin.isSuccess)
        assertFalse(sameOrigin.getOrThrow().usedPairedBaseUrlFallback)

        // Untrusted public host MUST fail closed!
        val publicHost = PoolOpsTransportGuard.resolveColdDecommissionCallbackUrl(
            callbackUrl = "https://attacker.example.com/api/poolops/v1/cold-decommission/broadcast",
            pairedConfig = lanPaired
        )
        assertTrue("Public external host must fail closed", publicHost.isFailure)

        // Cleartext HTTP, wrong path, credentials, query params, and unpaired config MUST fail closed!
        assertTrue(
            PoolOpsTransportGuard.resolveColdDecommissionCallbackUrl(
                "http://192.168.1.50:3001/api/poolops/v1/cold-decommission/broadcast",
                lanPaired
            ).isFailure
        )
        assertTrue(
            PoolOpsTransportGuard.resolveColdDecommissionCallbackUrl(
                "https://poolops-pc.tail9a8b7.ts.net/api/poolops/v1/other-endpoint",
                lanPaired
            ).isFailure
        )
        assertTrue(
            PoolOpsTransportGuard.resolveColdDecommissionCallbackUrl(
                "https://poolops-pc.tail9a8b7.ts.net/api/poolops/v1/cold-decommission/broadcast?redirect=evil",
                lanPaired
            ).isFailure
        )
        assertTrue(
            PoolOpsTransportGuard.resolveColdDecommissionCallbackUrl(
                "https://192.168.1.50:3001/api/poolops/v1/cold-decommission/broadcast",
                null
            ).isFailure
        )
    }

    // ───────────────────────────────────────────────────────────────────────────
    // 4. PoolOpsCompanionClient SSE Bounded Line Cap & Last-Event-ID Sanitization
    // ───────────────────────────────────────────────────────────────────────────

    @Test
    fun poolOpsCompanionClient_sanitizesLastEventIdAndEnforcesBoundedSseLineCaps() {
        assertEquals("", PoolOpsCompanionClient.sanitizeSseLastEventId(null))
        assertEquals("", PoolOpsCompanionClient.sanitizeSseLastEventId("   \r\n\t  "))
        assertEquals(
            "evt_42X-Injected:1",
            PoolOpsCompanionClient.sanitizeSseLastEventId("evt_42\r\nX-Injected: 1\u0000\u007F🚀")
        )
        val longId = "a".repeat(400)
        assertEquals(256, PoolOpsCompanionClient.sanitizeSseLastEventId(longId).length)

        // Normal SSE line reads intact without truncation
        val normalReader = BufferedReader(StringReader("data: {\"ok\":true}\nid: evt_1\n"))
        val line1 = PoolOpsCompanionClient.readBoundedSseLine(normalReader, maxChars = 64)
        assertNotNull(line1)
        assertEquals("data: {\"ok\":true}", line1!!.line)
        assertFalse(line1.truncated)
        val line2 = PoolOpsCompanionClient.readBoundedSseLine(normalReader, maxChars = 64)
        assertEquals("id: evt_1", line2!!.line)
        assertFalse(line2.truncated)

        // Line longer than maxChars is bounded and marked truncated while preserving stream framing
        val oversized = "data: " + "x".repeat(200) + "\ndata: next\n"
        val boundedReader = BufferedReader(StringReader(oversized))
        val first = PoolOpsCompanionClient.readBoundedSseLine(boundedReader, maxChars = 64)!!
        assertTrue(first.truncated)
        assertEquals(64, first.line.length)
        val second = PoolOpsCompanionClient.readBoundedSseLine(boundedReader, maxChars = 64)!!
        assertFalse(second.truncated)
        assertEquals("data: next", second.line)

        // Infinite stream without newline throws IOException at hard drain cap
        val endlessNoNewlineReader = BufferedReader(
            object : Reader() {
                override fun read(cbuf: CharArray, off: Int, len: Int): Int {
                    for (i in 0 until len) cbuf[off + i] = 'A'
                    return len
                }

                override fun close() = Unit
            }
        )
        var threwIo = false
        try {
            PoolOpsCompanionClient.readBoundedSseLine(endlessNoNewlineReader, maxChars = 64)
        } catch (_: IOException) {
            threwIo = true
        }
        assertTrue("Endless SSE line without newline must throw IOException at hard safety cap", threwIo)
    }

    // ───────────────────────────────────────────────────────────────────────────
    // 5. Fail-Closed Decrypt for HtlcSwapPersistenceStore & BridgeTransferPersistenceStore
    // ───────────────────────────────────────────────────────────────────────────

    @Test
    fun htlcAndBridgePersistenceStores_failClosedOnCorruptCiphertextWithoutOverwritingDisk() {
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        val keyA = SecretKeySpec(ByteArray(32) { (it + 1).toByte() }, "AES")
        val keyB = SecretKeySpec(ByteArray(32) { (it + 99).toByte() }, "AES")

        // --- A. HtlcSwapPersistenceStore ---
        val htlcPrefsName = "test_htlc_fail_closed_prefs"
        val htlcPrefs = ctx.getSharedPreferences(htlcPrefsName, Context.MODE_PRIVATE)
        htlcPrefs.edit().clear().commit()

        val htlcStore = HtlcSwapPersistenceStore(ctx, prefsName = htlcPrefsName, testSecretKey = keyA)
        val rec1 = PersistedHtlcSwapRecord(
            swapId = "ml_swap_01",
            chainLeg = HtlcSwapChainLeg.MINTLAYER,
            role = HtlcSwapRole.INITIATOR,
            status = HtlcSwapLifecycleStatus.BROADCAST_MEMPOOL,
            secretPreimageHex = "11".repeat(32),
            secretHashHex = "22".repeat(32),
            fundingTxId = "aa".repeat(32)
        )
        assertTrue(htlcStore.upsertBeforeBroadcast(rec1).isSuccess)
        assertTrue(htlcStore.hasEncryptedData())
        assertEquals(1, htlcStore.listAllResult().getOrThrow().size)

        // Open same prefs with unreadable/wrong key (simulating locked/corrupted Keystore ciphertext)
        val wrongKeyHtlcStore = HtlcSwapPersistenceStore(ctx, prefsName = htlcPrefsName, testSecretKey = keyB)
        val ivBeforeHtlc = htlcPrefs.getString("htlc_blob_iv", null)
        val ctBeforeHtlc = htlcPrefs.getString("htlc_blob_ct", null)
        assertNotNull(ivBeforeHtlc)
        assertNotNull(ctBeforeHtlc)

        val readResHtlc = wrongKeyHtlcStore.listAllResult()
        assertTrue("Corrupt/wrong-key HTLC read must fail closed", readResHtlc.isFailure)
        assertTrue(readResHtlc.exceptionOrNull() is SecurityException)

        // Subsequent write / status update / reconcile MUST fail closed and NEVER overwrite disk ciphertext!
        val rec2 = rec1.copy(swapId = "ml_swap_02", secretHashHex = "33".repeat(32))
        assertTrue(wrongKeyHtlcStore.upsertBeforeBroadcast(rec2).isFailure)
        assertTrue(wrongKeyHtlcStore.updateStatus("ml_swap_01", HtlcSwapLifecycleStatus.FUNDED_CONFIRMED).isFailure)
        assertTrue(wrongKeyHtlcStore.reconcileWithConfirmedTxsResult(setOf("aa".repeat(32))).isFailure)
        assertFalse(wrongKeyHtlcStore.removeIfConfirmedTerminal("ml_swap_01"))

        assertEquals("Stored HTLC IV must remain untouched", ivBeforeHtlc, htlcPrefs.getString("htlc_blob_iv", null))
        assertEquals("Stored HTLC ciphertext must remain untouched", ctBeforeHtlc, htlcPrefs.getString("htlc_blob_ct", null))

        // Original key still recovers original record intact!
        val recoveredHtlc = htlcStore.listAllResult().getOrThrow()
        assertEquals(1, recoveredHtlc.size)
        assertEquals("11".repeat(32), recoveredHtlc.single().secretPreimageHex)

        // --- B. BridgeTransferPersistenceStore ---
        val bridgePrefsName = "test_bridge_fail_closed_prefs"
        val bridgePrefs = ctx.getSharedPreferences(bridgePrefsName, Context.MODE_PRIVATE)
        bridgePrefs.edit().clear().commit()

        val bridgeStore = BridgeTransferPersistenceStore(ctx, prefsName = bridgePrefsName, testSecretKey = keyA)
        val tr1 = TrackedBridgeTransfer(
            requestUuid = "uuid-bridge-001",
            direction = BridgeDirection.MINTLAYER_TO_EVM,
            assetSymbol = "ML",
            amountDecimal = 1000.0,
            amountAfterFeesDecimal = 995.0,
            receiverAddress = "0x1111111111111111111111111111111111111111",
            depositAddress = "mtc1qbridge000000000000000000000000000001",
            sourceTxId = "bb".repeat(32),
            stage = BridgeSettlementStage.PENDING_DEPOSIT,
            amountBigDecimal = BigDecimal("1000"),
            amountAfterFeesBigDecimal = BigDecimal("995")
        )
        assertTrue(bridgeStore.upsert(tr1).isSuccess)
        assertTrue(bridgeStore.hasEncryptedData())

        val ivBeforeBridge = bridgePrefs.getString("bridge_blob_iv", null)
        val ctBeforeBridge = bridgePrefs.getString("bridge_blob_ct", null)
        assertNotNull(ivBeforeBridge)
        assertNotNull(ctBeforeBridge)

        val wrongKeyBridgeStore = BridgeTransferPersistenceStore(ctx, prefsName = bridgePrefsName, testSecretKey = keyB)
        val readResBridge = wrongKeyBridgeStore.listAllResult()
        assertTrue("Corrupt/wrong-key Bridge read must fail closed", readResBridge.isFailure)
        assertTrue(readResBridge.exceptionOrNull() is SecurityException)

        // Subsequent writes/removes MUST fail closed and preserve original ciphertext untouched!
        val tr2 = tr1.copy(requestUuid = "uuid-bridge-002")
        assertTrue(wrongKeyBridgeStore.upsert(tr2).isFailure)
        assertTrue(wrongKeyBridgeStore.updateFromStatus(tr1.copy(stage = BridgeSettlementStage.COMPLETED)).isFailure)
        assertTrue(wrongKeyBridgeStore.removeResult("uuid-bridge-001").isFailure)

        assertEquals("Stored Bridge IV must remain untouched", ivBeforeBridge, bridgePrefs.getString("bridge_blob_iv", null))
        assertEquals("Stored Bridge ciphertext must remain untouched", ctBeforeBridge, bridgePrefs.getString("bridge_blob_ct", null))

        // Original key still recovers intact bridge transfer!
        val recoveredBridge = bridgeStore.listAllResult().getOrThrow()
        assertEquals(1, recoveredBridge.size)
        assertEquals("uuid-bridge-001", recoveredBridge.single().requestUuid)
    }

    // ───────────────────────────────────────────────────────────────────────────
    // 6. MintlayerStakingMath (Year 3 / Year 4 / Live Staked Supply / Oversaturation)
    // ───────────────────────────────────────────────────────────────────────────

    @Test
    fun mintlayerStakingMath_computesAccurateYear3Year4LiveSupplyOversaturationAndZeroYield() {
        // Year 3 = 113 ML (blocks 525,600..788,399); Year 4 = 85 ML (blocks 788,400..1,051,199)
        assertEquals(113.0, MintlayerStakingMath.CURRENT_ERA_BLOCK_SUBSIDY_ML, 0.0001)
        assertEquals(113.0, MintlayerStakingMath.resolveBlockSubsidyMl(null), 0.0001)
        assertEquals(113.0, MintlayerStakingMath.blockSubsidyMlForHeight(525_600L), 0.0001)
        assertEquals(113.0, MintlayerStakingMath.blockSubsidyMlForHeight(788_399L), 0.0001)
        assertEquals(85.0, MintlayerStakingMath.blockSubsidyMlForHeight(788_400L), 0.0001)
        assertEquals(85.0, MintlayerStakingMath.resolveBlockSubsidyMl(806_500L), 0.0001)

        // Live staked-supply APY math: (subsidy * 262,800) / liveNetworkStakedMl * 100
        val expectedLiveYear3 = ((113.0 * 262_800.0) / 150_000_000.0) * 100.0
        assertEquals(
            expectedLiveYear3,
            MintlayerStakingMath.computeGrossNetworkApyPercent(113.0, liveNetworkStakedMl = 150_000_000.0),
            1e-6
        )
        val expectedLiveYear4 = ((85.0 * 262_800.0) / 180_000_000.0) * 100.0
        assertEquals(
            expectedLiveYear4,
            MintlayerStakingMath.computeGrossNetworkApyPercentForHeight(788_400L, liveNetworkStakedMl = 180_000_000.0),
            1e-6
        )

        // Oversaturation dilution: 2x saturation cap halves effective APY
        val capApy = MintlayerStakingMath.computePoolEffectiveApyPercent(
            marginPercent = 2.0,
            costPerBlockMl = 5.0,
            blockSubsidyMl = 85.0,
            poolTotalStakedMl = MintlayerStakingMath.OPTIMAL_POOL_SATURATION_CAP_ML,
            operatorPledgeMl = 40_000.0,
            liveNetworkStakedMl = 180_000_000.0
        )
        val overSatApy = MintlayerStakingMath.computePoolEffectiveApyPercent(
            marginPercent = 2.0,
            costPerBlockMl = 5.0,
            blockSubsidyMl = 85.0,
            poolTotalStakedMl = MintlayerStakingMath.OPTIMAL_POOL_SATURATION_CAP_ML * 2.0,
            operatorPledgeMl = 40_000.0,
            liveNetworkStakedMl = 180_000_000.0
        )
        assertEquals(capApy / 2.0, overSatApy, 0.02)

        // Year 4 (85 ML subsidy) with cost_per_block = 100 ML -> 0% APY & ZERO YIELD!
        val year4Subsidy = MintlayerStakingMath.blockSubsidyMlForHeight(788_400L)
        assertEquals(
            0.0,
            MintlayerStakingMath.computePoolEffectiveApyPercent(
                marginPercent = 0.0,
                costPerBlockMl = 100.0,
                blockSubsidyMl = year4Subsidy,
                liveNetworkStakedMl = 180_000_000.0
            ),
            1e-9
        )
        assertEquals(
            "ZERO YIELD",
            MintlayerStakingMath.resolvePoolStatusLabel(
                operatorPledgeMl = 500_000.0,
                marginPercent = 0.0,
                saturationPercent = 20.0,
                isDecommissioned = false,
                costPerBlockMl = 100.0,
                blockSubsidyMl = year4Subsidy
            )
        )
    }

    // ───────────────────────────────────────────────────────────────────────────
    // 7. MintlayerApiV2Client: amount_per_kb fee-rate parsing
    // ───────────────────────────────────────────────────────────────────────────

    @Test
    fun mintlayerApiV2Client_parsesAmountPerKbFeeRateFormatsCleanly(): Unit = runBlocking {
        fun clientReturning(body: String): MintlayerApiV2Client {
            val http = OkHttpClient.Builder()
                .addInterceptor { chain ->
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(body.toResponseBody("application/json".toMediaType()))
                        .build()
                }
                .build()
            return MintlayerApiV2Client(httpClient = http)
        }

        // 1. Nested { amount_per_kb: { atoms: "..." } }
        assertEquals(
            BigInteger("12345678901"),
            clientReturning("""{"amount_per_kb":{"atoms":"12345678901"}}""").fetchFeeRateAtomsPerKb()
        )
        // 2. Nested { amount_per_kb: { decimal: "0.25" } } -> 0.25 ML = 25,000,000,000 atoms
        assertEquals(
            BigInteger("25000000000"),
            clientReturning("""{"amount_per_kb":{"decimal":"0.25"}}""").fetchFeeRateAtomsPerKb()
        )
        // 3. Nested { amount_per_kb: { amount: { atoms: "..." } } }
        assertEquals(
            BigInteger("42000000000"),
            clientReturning("""{"amount_per_kb":{"amount":{"atoms":"42000000000"}}}""").fetchFeeRateAtomsPerKb()
        )
        // 4. Direct string/number { amount_per_kb: "15000000000" }
        assertEquals(
            BigInteger("15000000000"),
            clientReturning("""{"amount_per_kb":"15000000000"}""").fetchFeeRateAtomsPerKb()
        )
        // 5. Malformed response falls back safely to DEFAULT_FALLBACK_FEERATE_ATOMS_PER_KB
        assertEquals(
            MintlayerApiV2Client.DEFAULT_FALLBACK_FEERATE_ATOMS_PER_KB,
            clientReturning("""{"amount_per_kb":"not_a_number"}""").fetchFeeRateAtomsPerKb()
        )
    }

    // ───────────────────────────────────────────────────────────────────────────
    // 8. isSafeExternalHttpsUrl
    // ───────────────────────────────────────────────────────────────────────────

    @Test
    fun isSafeExternalHttpsUrl_blocksUnsafeSchemesCredentialsAndWhitespaceAndAcceptsCleanHttps() {
        assertTrue(isSafeExternalHttpsUrl("https://github.com/mintlayer"))
        assertTrue(isSafeExternalHttpsUrl("https://docs.mintlayer.org/section?q=1#anchor"))
        assertTrue(isSafeExternalHttpsUrl("https://x.com/mintlayer"))

        assertFalse(isSafeExternalHttpsUrl("http://github.com/mintlayer"))
        assertFalse(isSafeExternalHttpsUrl("javascript:alert(1)"))
        assertFalse(isSafeExternalHttpsUrl("file:///etc/passwd"))
        assertFalse(isSafeExternalHttpsUrl("https://user:pass@github.com/mintlayer"))
        assertFalse(isSafeExternalHttpsUrl("https://github.com/mintlayer extra"))
        assertFalse(isSafeExternalHttpsUrl("https://github.com/mintlayer\nhttps://evil.example"))
        assertFalse(isSafeExternalHttpsUrl(""))
        assertFalse(isSafeExternalHttpsUrl(null))
        assertFalse(isSafeExternalHttpsUrl("https://"))
    }

    // ───────────────────────────────────────────────────────────────────────────
    // 9. CoinAndTokenIcons chunked-transfer 2 MB cap (contentLength == -1L)
    // ───────────────────────────────────────────────────────────────────────────

    @Test
    fun coinAndTokenIcons_enforces2MbCapOnChunkedResponsesWithUnknownContentLength() {
        fun chunkedResponseBody(totalBytes: Long): ResponseBody = object : ResponseBody() {
            override fun contentType(): MediaType = "image/png".toMediaType()
            override fun contentLength(): Long = -1L // Simulates Transfer-Encoding: chunked
            override fun source(): BufferedSource {
                val rawSource = object : Source {
                    private var remaining = totalBytes
                    override fun read(sink: Buffer, byteCount: Long): Long {
                        if (remaining <= 0L) return -1L
                        val toWrite = minOf(remaining, byteCount, 16_384L).toInt()
                        sink.write(ByteArray(toWrite) { 0x5A })
                        remaining -= toWrite
                        return toWrite.toLong()
                    }

                    override fun timeout(): Timeout = Timeout.NONE
                    override fun close() = Unit
                }
                return rawSource.buffer()
            }
        }

        // Mock downstream interceptor appended AFTER CoinAndTokenIcons's security interceptor
        fun clientWithMockChunkedPayload(payloadBytes: Long): OkHttpClient {
            return buildHardenedTokenIconOkHttpClient().newBuilder()
                .addInterceptor(
                    Interceptor { chain ->
                        Response.Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body(chunkedResponseBody(payloadBytes))
                            .build()
                    }
                )
                .build()
        }

        // 1. Chunked 128 KB payload (contentLength == -1L) succeeds cleanly
        val okClient = clientWithMockChunkedPayload(128L * 1024L)
        okClient.newCall(Request.Builder().url("https://cdn.example.com/icon.png").build()).execute().use { resp ->
            assertEquals(-1L, resp.body!!.contentLength())
            val bytes = resp.body!!.bytes()
            assertEquals(128 * 1024, bytes.size)
        }

        // 2. Chunked 2 MB + 4 KB payload (contentLength == -1L) MUST throw IOException at 2 MB cap!
        val oversizedClient = clientWithMockChunkedPayload((2L * 1024L * 1024L) + 4_096L)
        var capTriggered = false
        try {
            oversizedClient.newCall(Request.Builder().url("https://cdn.example.com/huge.png").build()).execute().use { resp ->
                resp.body!!.bytes()
            }
        } catch (ioe: IOException) {
            capTriggered = ioe.message.orEmpty().contains("exceeded maximum allowed size", ignoreCase = true)
        }
        assertTrue("Chunked token icon > 2 MB must fail closed with IOException", capTriggered)

        // 3. Private LAN host & HTTP scheme are still blocked upfront
        var blockedLan = false
        try {
            okClient.newCall(Request.Builder().url("https://192.168.1.50/icon.png").build()).execute().close()
        } catch (_: IOException) {
            blockedLan = true
        }
        assertTrue("Private LAN token icon request must be blocked", blockedLan)
    }
}

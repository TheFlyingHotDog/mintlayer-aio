package com.example

import android.app.Application
import android.app.Notification
import android.content.Intent
import android.os.Looper
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppPrivacyAndLockStore
import com.example.ui.components.AppUpdateNoticeBanner
import com.example.ui.components.InAppAuthPromptGuard
import com.example.ui.dialogs.AppSelfUpdateDialog
import com.example.ui.notifications.MintlayerNotificationHelper
import com.example.ui.screens.HeartbeatDashboardScreen
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.viewmodel.MintlayerSurveillanceViewModel
import com.example.util.ApkMetadataValidationResult
import com.example.util.AppSelfUpdateState
import com.example.util.AppSelfUpdater
import com.example.util.AppUpdateCheckOutcome
import com.example.util.AppUpdateChecker
import com.example.util.AppUpdateNotice
import com.example.util.ExpectedSha256Result
import com.example.util.SelfInstallResult
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AppSelfUpdaterTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun buildMinimalValidZipBytes(entryContent: String = "mintlayer-aio-apk-payload"): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zos ->
            zos.putNextEntry(ZipEntry("AndroidManifest.xml"))
            zos.write(entryContent.toByteArray(Charsets.UTF_8))
            zos.closeEntry()
        }
        return out.toByteArray()
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    @Test
    fun sanitizeReleaseDownloadUrl_enforcesOfficialRepoDownloadPrefixAndHttps() {
        val validApk =
            "https://github.com/TheFlyingHotDog/mintlayer-aio/releases/download/v2.2.0/Mintlayer-AIO-v2.2.0-arm64-v8a-Mainnet.apk"
        assertEquals(validApk, AppUpdateChecker.sanitizeReleaseDownloadUrl(validApk))

        assertNull(
            "Cleartext HTTP must be rejected",
            AppUpdateChecker.sanitizeReleaseDownloadUrl(
                "http://github.com/TheFlyingHotDog/mintlayer-aio/releases/download/v2.2.0/app.apk"
            )
        )
        assertNull(
            "Foreign host must be rejected",
            AppUpdateChecker.sanitizeReleaseDownloadUrl(
                "https://evil.example/TheFlyingHotDog/mintlayer-aio/releases/download/v2.2.0/app.apk"
            )
        )
        assertNull(
            "Different repository must be rejected",
            AppUpdateChecker.sanitizeReleaseDownloadUrl(
                "https://github.com/OtherOrg/mintlayer-aio/releases/download/v2.2.0/app.apk"
            )
        )
        assertNull(
            "HTML release tag page is not a binary download URL",
            AppUpdateChecker.sanitizeReleaseDownloadUrl(
                "https://github.com/TheFlyingHotDog/mintlayer-aio/releases/tag/v2.2.0"
            )
        )
        assertNull(
            "Embedded userinfo credentials must be rejected",
            AppUpdateChecker.sanitizeReleaseDownloadUrl(
                "https://user:pass@github.com/TheFlyingHotDog/mintlayer-aio/releases/download/v2.2.0/app.apk"
            )
        )
        assertNull(
            "Control characters must be rejected",
            AppUpdateChecker.sanitizeReleaseDownloadUrl("$validApk\r\nX-Injected: 1")
        )
    }

    @Test
    fun isAllowedAssetRedirectUrl_allowsOnlyOfficialGitHubAssetHostsOverHttps() {
        assertTrue(
            AppUpdateChecker.isAllowedAssetRedirectUrl(
                "https://release-assets.githubusercontent.com/github-production-release-asset/1490647567/abc?sig=1"
            )
        )
        assertTrue(
            AppUpdateChecker.isAllowedAssetRedirectUrl(
                "https://objects.githubusercontent.com/github-production-release-asset-2e65be/123"
            )
        )
        assertTrue(
            AppUpdateChecker.isAllowedAssetRedirectUrl(
                "https://github-releases.githubusercontent.com/12345/asset.apk"
            )
        )
        assertTrue(
            AppUpdateChecker.isAllowedAssetRedirectUrl(
                "https://github.com/TheFlyingHotDog/mintlayer-aio/releases/download/v2.2.0/app.apk"
            )
        )

        assertFalse(
            AppUpdateChecker.isAllowedAssetRedirectUrl(
                "http://release-assets.githubusercontent.com/asset.apk"
            )
        )
        assertFalse(
            AppUpdateChecker.isAllowedAssetRedirectUrl(
                "https://release-assets.githubusercontent.com.evil.example/asset.apk"
            )
        )
        assertFalse(
            AppUpdateChecker.isAllowedAssetRedirectUrl(
                "https://evil.example/asset.apk"
            )
        )
        assertFalse(
            AppUpdateChecker.isAllowedAssetRedirectUrl(
                "https://user@objects.githubusercontent.com/asset.apk"
            )
        )
    }

    @Test
    fun parseSha256SumsFile_matchesExactAssetFilenameAndNormalizesHex() {
        val arm64Hash = "818f0811379ee84c88a27df3c3c212d973cd3c6c4d37196d26d97d938e29ef51"
        val armv7Hash = "B3CE3B876DACB85CA41AB929F583F76839430860FB9F2D8DBD8C0A6F624C24F8"
        val sumsText = """
            # Release checksums
            $arm64Hash  Mintlayer-AIO-v2.1.20-arm64-v8a-Mainnet.apk
            $armv7Hash *./Mintlayer-AIO-v2.1.20-armeabi-v7a-Mainnet.apk
            not-a-valid-hash  Mintlayer-AIO-v2.1.20-broken.apk
        """.trimIndent()

        assertEquals(
            arm64Hash,
            AppUpdateChecker.parseSha256SumsFile(sumsText, "Mintlayer-AIO-v2.1.20-arm64-v8a-Mainnet.apk")
        )
        assertEquals(
            armv7Hash.lowercase(),
            AppUpdateChecker.parseSha256SumsFile(sumsText, "Mintlayer-AIO-v2.1.20-armeabi-v7a-Mainnet.apk")
        )
        assertNull(
            AppUpdateChecker.parseSha256SumsFile(sumsText, "Mintlayer-AIO-v2.1.20-broken.apk")
        )
        assertNull(
            AppUpdateChecker.parseSha256SumsFile(sumsText, "Mintlayer-AIO-v2.1.20-x86_64-Mainnet.apk")
        )
    }

    @Test
    fun parseLatestStableAppReleaseJson_extractsAbiMatchedAssetDigestChecksumsAndReleaseNotes() {
        val arm64Hash = "818f0811379ee84c88a27df3c3c212d973cd3c6c4d37196d26d97d938e29ef51"
        val armv7Hash = "b3ce3b876dacb85ca41ab929f583f76839430860fb9f2d8dbd8c0a6f624c24f8"
        val releasesJson = """
            [
              {
                "tag_name": "v2.2.0",
                "name": "Mintlayer AIO v2.2.0",
                "draft": false,
                "prerelease": false,
                "html_url": "https://github.com/TheFlyingHotDog/mintlayer-aio/releases/tag/v2.2.0",
                "published_at": "2026-12-27T12:00:00Z",
                "body": "## Mintlayer AIO v2.2.0\n\n### Highlights\n- In-app self-updater with SHA-256 verification\n- Signing certificate integrity check",
                "assets": [
                  {
                    "name": "Mintlayer-AIO-v2.2.0-arm64-v8a-Mainnet.apk",
                    "size": 15292757,
                    "digest": "sha256:$arm64Hash",
                    "browser_download_url": "https://github.com/TheFlyingHotDog/mintlayer-aio/releases/download/v2.2.0/Mintlayer-AIO-v2.2.0-arm64-v8a-Mainnet.apk"
                  },
                  {
                    "name": "Mintlayer-AIO-v2.2.0-armeabi-v7a-Mainnet.apk",
                    "size": 13730077,
                    "digest": "sha256:$armv7Hash",
                    "browser_download_url": "https://github.com/TheFlyingHotDog/mintlayer-aio/releases/download/v2.2.0/Mintlayer-AIO-v2.2.0-armeabi-v7a-Mainnet.apk"
                  },
                  {
                    "name": "SHA256SUMS.txt",
                    "size": 222,
                    "browser_download_url": "https://github.com/TheFlyingHotDog/mintlayer-aio/releases/download/v2.2.0/SHA256SUMS.txt"
                  }
                ]
              }
            ]
        """.trimIndent()

        val arm64Notice = AppUpdateChecker.parseLatestStableAppReleaseJson(
            jsonBody = releasesJson,
            currentVersion = "2.1.20",
            deviceAbi = "arm64-v8a"
        )
        assertNotNull(arm64Notice)
        assertEquals("Mintlayer-AIO-v2.2.0-arm64-v8a-Mainnet.apk", arm64Notice!!.apkAssetName)
        assertEquals(
            "https://github.com/TheFlyingHotDog/mintlayer-aio/releases/download/v2.2.0/Mintlayer-AIO-v2.2.0-arm64-v8a-Mainnet.apk",
            arm64Notice.apkDownloadUrl
        )
        assertEquals(15292757L, arm64Notice.apkSizeBytes)
        assertEquals(arm64Hash, arm64Notice.apkSha256)
        assertEquals(
            "https://github.com/TheFlyingHotDog/mintlayer-aio/releases/download/v2.2.0/SHA256SUMS.txt",
            arm64Notice.checksumsUrl
        )
        assertTrue(arm64Notice.canInstallInApp)
        assertTrue(arm64Notice.releaseNotes.contains("Signing certificate integrity check"))

        val armv7Notice = AppUpdateChecker.parseLatestStableAppReleaseJson(
            jsonBody = releasesJson,
            currentVersion = "2.1.20",
            deviceAbi = "armeabi-v7a"
        )
        assertNotNull(armv7Notice)
        assertEquals("Mintlayer-AIO-v2.2.0-armeabi-v7a-Mainnet.apk", armv7Notice!!.apkAssetName)
        assertEquals(armv7Hash, armv7Notice.apkSha256)

        val unsupportedAbiNotice = AppUpdateChecker.parseLatestStableAppReleaseJson(
            jsonBody = releasesJson,
            currentVersion = "2.1.20",
            deviceAbi = null
        )
        assertNotNull(unsupportedAbiNotice)
        assertNull(unsupportedAbiNotice!!.apkDownloadUrl)
        assertFalse(unsupportedAbiNotice.canInstallInApp)
    }

    @Test
    fun parseLatestStableAppReleaseJson_dropsUntrustedForeignAssetDownloadUrl() {
        val releasesJson = """
            [
              {
                "tag_name": "v2.2.0",
                "name": "Mintlayer AIO v2.2.0",
                "draft": false,
                "prerelease": false,
                "html_url": "https://github.com/TheFlyingHotDog/mintlayer-aio/releases/tag/v2.2.0",
                "body": "Security test release",
                "assets": [
                  {
                    "name": "Mintlayer-AIO-v2.2.0-arm64-v8a-Mainnet.apk",
                    "size": 15292757,
                    "digest": "sha256:818f0811379ee84c88a27df3c3c212d973cd3c6c4d37196d26d97d938e29ef51",
                    "browser_download_url": "https://evil.example/Mintlayer-AIO-v2.2.0-arm64-v8a-Mainnet.apk"
                  }
                ]
              }
            ]
        """.trimIndent()

        val notice = AppUpdateChecker.parseLatestStableAppReleaseJson(
            jsonBody = releasesJson,
            currentVersion = "2.1.20",
            deviceAbi = "arm64-v8a"
        )
        assertNotNull(notice)
        assertNull("Foreign asset download URL must be discarded", notice!!.apkDownloadUrl)
        assertFalse(notice.canInstallInApp)
    }

    @Test
    fun checkForUpdate_cachesAndRestoresAssetMetadataAndLastCheckedTimestamp(): Unit = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        AppUpdateChecker.clearDismissed(ctx)
        val arm64Hash = "818f0811379ee84c88a27df3c3c212d973cd3c6c4d37196d26d97d938e29ef51"
        val mockHttp = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val body = """
                    [
                      {
                        "tag_name": "v9.9.1",
                        "name": "Mintlayer AIO v9.9.1",
                        "draft": false,
                        "prerelease": false,
                        "html_url": "https://github.com/TheFlyingHotDog/mintlayer-aio/releases/tag/v9.9.1",
                        "body": "Full release notes line 1\n- Added Morphe-style updater",
                        "assets": [
                          {
                            "name": "Mintlayer-AIO-v9.9.1-arm64-v8a-Mainnet.apk",
                            "size": 15000000,
                            "digest": "sha256:$arm64Hash",
                            "browser_download_url": "https://github.com/TheFlyingHotDog/mintlayer-aio/releases/download/v9.9.1/Mintlayer-AIO-v9.9.1-arm64-v8a-Mainnet.apk"
                          },
                          {
                            "name": "SHA256SUMS.txt",
                            "size": 120,
                            "browser_download_url": "https://github.com/TheFlyingHotDog/mintlayer-aio/releases/download/v9.9.1/SHA256SUMS.txt"
                          }
                        ]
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

        val nowMs = 1_800_000_123_000L
        val checked = AppUpdateChecker.checkForUpdate(
            context = ctx,
            force = true,
            httpClient = mockHttp,
            nowMs = nowMs,
            deviceAbi = "arm64-v8a"
        )
        assertNotNull(checked)
        assertEquals(nowMs, AppUpdateChecker.getLastCheckedAtMs(ctx))

        val reloaded = AppUpdateChecker.loadCachedNotice(ctx, ignoreDismissed = true)
        assertNotNull(reloaded)
        assertEquals("Mintlayer-AIO-v9.9.1-arm64-v8a-Mainnet.apk", reloaded!!.apkAssetName)
        assertEquals(
            "https://github.com/TheFlyingHotDog/mintlayer-aio/releases/download/v9.9.1/Mintlayer-AIO-v9.9.1-arm64-v8a-Mainnet.apk",
            reloaded.apkDownloadUrl
        )
        assertEquals(15000000L, reloaded.apkSizeBytes)
        assertEquals(arm64Hash, reloaded.apkSha256)
        assertEquals(
            "https://github.com/TheFlyingHotDog/mintlayer-aio/releases/download/v9.9.1/SHA256SUMS.txt",
            reloaded.checksumsUrl
        )
        assertTrue(reloaded.releaseNotes.contains("Added Morphe-style updater"))
    }

    @Test
    fun resolveExpectedSha256_enforcesCrossCheckAndFailsClosedWhenMissingOrMismatched() {
        val hashA = "818f0811379ee84c88a27df3c3c212d973cd3c6c4d37196d26d97d938e29ef51"
        val hashB = "b3ce3b876dacb85ca41ab929f583f76839430860fb9f2d8dbd8c0a6f624c24f8"
        val asset = "Mintlayer-AIO-v2.2.0-arm64-v8a-Mainnet.apk"

        assertEquals(
            ExpectedSha256Result.Verified(hashA),
            AppSelfUpdater.resolveExpectedSha256(
                apiDigest = hashA,
                sha256SumsContent = "$hashA  $asset",
                assetName = asset
            )
        )
        assertEquals(
            ExpectedSha256Result.Verified(hashA),
            AppSelfUpdater.resolveExpectedSha256(
                apiDigest = null,
                sha256SumsContent = "$hashA  $asset",
                assetName = asset
            )
        )
        assertEquals(
            ExpectedSha256Result.Verified(hashA),
            AppSelfUpdater.resolveExpectedSha256(
                apiDigest = "sha256:$hashA",
                sha256SumsContent = null,
                assetName = asset
            )
        )
        assertTrue(
            AppSelfUpdater.resolveExpectedSha256(
                apiDigest = hashA,
                sha256SumsContent = "$hashB  $asset",
                assetName = asset
            ) is ExpectedSha256Result.Mismatch
        )
        assertTrue(
            AppSelfUpdater.resolveExpectedSha256(
                apiDigest = null,
                sha256SumsContent = null,
                assetName = asset
            ) is ExpectedSha256Result.Missing
        )
    }

    @Test
    fun allowsSilentSelfUpdate_respectsAndroid12BoundaryAndUpdateOwnership() {
        val self = "com.aistudio.mlsurveillance.qwnxkr"
        val play = "com.android.vending"

        assertFalse(
            "Android 11 never allows silent self-update",
            AppSelfUpdater.allowsSilentSelfUpdate(
                sdkInt = 30,
                installedTargetSdk = 36,
                installerPackageName = self,
                updateOwnerPackageName = self,
                selfPackageName = self
            )
        )
        assertFalse(
            "Apps targeting below Android 12 require confirmation dialog",
            AppSelfUpdater.allowsSilentSelfUpdate(
                sdkInt = 34,
                installedTargetSdk = 30,
                installerPackageName = self,
                updateOwnerPackageName = self,
                selfPackageName = self
            )
        )
        assertTrue(
            "Self as update owner on Android 12+ is eligible",
            AppSelfUpdater.allowsSilentSelfUpdate(
                sdkInt = 34,
                installedTargetSdk = 36,
                installerPackageName = play,
                updateOwnerPackageName = self,
                selfPackageName = self
            )
        )
        assertFalse(
            "Foreign update owner outranks installer package",
            AppSelfUpdater.allowsSilentSelfUpdate(
                sdkInt = 34,
                installedTargetSdk = 36,
                installerPackageName = self,
                updateOwnerPackageName = play,
                selfPackageName = self
            )
        )
        assertTrue(
            "Self as installer when no update owner is claimed is eligible",
            AppSelfUpdater.allowsSilentSelfUpdate(
                sdkInt = 31,
                installedTargetSdk = 31,
                installerPackageName = self,
                updateOwnerPackageName = null,
                selfPackageName = self
            )
        )
        assertFalse(
            "Unclaimed manual sideload requires first-time confirmation",
            AppSelfUpdater.allowsSilentSelfUpdate(
                sdkInt = 34,
                installedTargetSdk = 36,
                installerPackageName = null,
                updateOwnerPackageName = null,
                selfPackageName = self
            )
        )
    }

    @Test
    fun validateApkMetadata_blocksPackageMismatchDowngradeAndSigningMismatch() {
        val pkg = "com.aistudio.mlsurveillance.qwnxkr"
        val certA = setOf("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa")
        val certB = setOf("bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb")

        assertEquals(
            ApkMetadataValidationResult.Valid,
            AppSelfUpdater.validateApkMetadata(
                installedPackageName = pkg,
                installedVersionCode = 32L,
                installedSignerDigests = certA,
                archivePackageName = pkg,
                archiveVersionCode = 33L,
                archiveSignerDigests = certA
            )
        )
        assertTrue(
            AppSelfUpdater.validateApkMetadata(
                installedPackageName = pkg,
                installedVersionCode = 32L,
                installedSignerDigests = certA,
                archivePackageName = "com.evil.spoof",
                archiveVersionCode = 33L,
                archiveSignerDigests = certA
            ) is ApkMetadataValidationResult.PackageMismatch
        )
        assertTrue(
            AppSelfUpdater.validateApkMetadata(
                installedPackageName = pkg,
                installedVersionCode = 32L,
                installedSignerDigests = certA,
                archivePackageName = pkg,
                archiveVersionCode = 32L,
                archiveSignerDigests = certA
            ) is ApkMetadataValidationResult.VersionNotNewer
        )
        assertTrue(
            AppSelfUpdater.validateApkMetadata(
                installedPackageName = pkg,
                installedVersionCode = 32L,
                installedSignerDigests = certA,
                archivePackageName = pkg,
                archiveVersionCode = 33L,
                archiveSignerDigests = certB
            ) is ApkMetadataValidationResult.SigningMismatch
        )
        assertTrue(
            AppSelfUpdater.validateApkMetadata(
                installedPackageName = pkg,
                installedVersionCode = 32L,
                installedSignerDigests = certA,
                archivePackageName = pkg,
                archiveVersionCode = 33L,
                archiveSignerDigests = emptySet()
            ) is ApkMetadataValidationResult.SigningMismatch
        )
    }

    @Test
    fun downloadAndVerifyUpdateApk_followsAllowedGitHubRedirectAndVerifiesIntegrity(): Unit = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        val apkBytes = buildMinimalValidZipBytes("valid-release-apk-v2.2.0")
        val apkHash = sha256Hex(apkBytes)
        val assetName = "Mintlayer-AIO-v2.2.0-arm64-v8a-Mainnet.apk"
        val apkUrl =
            "https://github.com/TheFlyingHotDog/mintlayer-aio/releases/download/v2.2.0/$assetName"
        val cdnUrl =
            "https://release-assets.githubusercontent.com/github-production-release-asset/123/$assetName"
        val sumsUrl =
            "https://github.com/TheFlyingHotDog/mintlayer-aio/releases/download/v2.2.0/SHA256SUMS.txt"

        val mockHttp = OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .addInterceptor { chain ->
                val url = chain.request().url.toString()
                when (url) {
                    sumsUrl -> Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body("$apkHash  $assetName\n".toResponseBody("text/plain".toMediaType()))
                        .build()
                    apkUrl -> Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(302)
                        .message("Found")
                        .header("Location", cdnUrl)
                        .body("".toResponseBody("text/plain".toMediaType()))
                        .build()
                    cdnUrl -> Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .header("Content-Length", apkBytes.size.toString())
                        .body(apkBytes.toResponseBody("application/vnd.android.package-archive".toMediaType()))
                        .build()
                    else -> error("Unexpected URL requested: $url")
                }
            }
            .build()

        val notice = AppUpdateNotice(
            latestVersionTag = "v2.2.0",
            installedVersion = "v2.1.20",
            apkAssetName = assetName,
            apkDownloadUrl = apkUrl,
            apkSizeBytes = apkBytes.size.toLong(),
            apkSha256 = apkHash,
            checksumsUrl = sumsUrl
        )
        val progressEvents = mutableListOf<Pair<Long, Long>>()
        val result = AppSelfUpdater.downloadAndVerifyUpdateApk(
            context = ctx,
            notice = notice,
            httpClient = mockHttp,
            archiveVerifier = { _, _ -> ApkMetadataValidationResult.Valid },
            onProgress = { read, total -> progressEvents.add(read to total) }
        )

        assertTrue("Expected success, got $result", result.isSuccess)
        val staged = result.getOrThrow()
        assertEquals(apkHash, staged.verifiedSha256)
        assertTrue(staged.apkFile.isFile)
        assertEquals(apkBytes.size.toLong(), staged.apkFile.length())
        assertTrue("Progress callbacks should have been emitted", progressEvents.isNotEmpty())
        assertEquals(apkBytes.size.toLong(), progressEvents.last().first)
        assertFalse(
            "Temporary .part file must not remain after successful atomic move",
            File(staged.apkFile.parentFile, "${staged.apkFile.name}.part").exists()
        )
    }

    @Test
    fun downloadAndVerifyUpdateApk_rejectsForeignRedirectTamperedHashAndOversizedPayload(): Unit = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        val apkBytes = buildMinimalValidZipBytes("legit-payload")
        val apkHash = sha256Hex(apkBytes)
        val assetName = "Mintlayer-AIO-v2.2.0-arm64-v8a-Mainnet.apk"
        val apkUrl =
            "https://github.com/TheFlyingHotDog/mintlayer-aio/releases/download/v2.2.0/$assetName"

        val baseNotice = AppUpdateNotice(
            latestVersionTag = "v2.2.0",
            installedVersion = "v2.1.20",
            apkAssetName = assetName,
            apkDownloadUrl = apkUrl,
            apkSizeBytes = apkBytes.size.toLong(),
            apkSha256 = apkHash
        )

        // 1. Foreign redirect must be blocked
        val foreignRedirectClient = OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(302)
                    .message("Found")
                    .header("Location", "https://evil.example/hijacked.apk")
                    .body("".toResponseBody("text/plain".toMediaType()))
                    .build()
            }
            .build()
        val redirectResult = AppSelfUpdater.downloadAndVerifyUpdateApk(
            context = ctx,
            notice = baseNotice,
            httpClient = foreignRedirectClient,
            archiveVerifier = { _, _ -> ApkMetadataValidationResult.Valid }
        )
        assertTrue("Foreign redirect must fail", redirectResult.isFailure)

        // 2. Tampered APK bytes must fail SHA-256 verification and leave no staged file
        val tamperedBytes = buildMinimalValidZipBytes("tampered-malicious-payload")
        val tamperedClient = OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(tamperedBytes.toResponseBody("application/octet-stream".toMediaType()))
                    .build()
            }
            .build()
        val tamperedResult = AppSelfUpdater.downloadAndVerifyUpdateApk(
            context = ctx,
            notice = baseNotice,
            httpClient = tamperedClient,
            archiveVerifier = { _, _ -> ApkMetadataValidationResult.Valid }
        )
        assertTrue("Tampered SHA-256 must fail", tamperedResult.isFailure)
        assertTrue(tamperedResult.exceptionOrNull()?.message.orEmpty().contains("SHA-256", ignoreCase = true))

        // 3. Payload exceeding maxApkBytes ceiling must be aborted
        val oversizedResult = AppSelfUpdater.downloadAndVerifyUpdateApk(
            context = ctx,
            notice = baseNotice,
            httpClient = tamperedClient,
            maxApkBytes = 32L,
            archiveVerifier = { _, _ -> ApkMetadataValidationResult.Valid }
        )
        assertTrue("Oversized payload must fail", oversizedResult.isFailure)
    }

    @Test
    fun purgeStagedUpdateApks_removesOrphanPartFilesAndExpiredApks() {
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        val dir = AppSelfUpdater.updatesCacheDir(ctx).apply { mkdirs() }
        val partFile = File(dir, "mintlayer-aio-update.apk.part").apply { writeText("partial") }
        val expiredApk = File(dir, "old.apk").apply {
            writeText("stale")
            setLastModified(System.currentTimeMillis() - 48L * 60L * 60L * 1000L)
        }

        AppSelfUpdater.purgeStagedUpdateApks(ctx)

        assertFalse("Orphan .part file must be deleted", partFile.exists())
        assertFalse("Expired APK older than 24h must be deleted", expiredApk.exists())
    }

    @Test
    fun verifyFileSha256_validatesMatchingDigestAndRejectsTamperedOrMissingFile() {
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        val bytes = buildMinimalValidZipBytes("clean-apk-bytes")
        val expectedHash = sha256Hex(bytes)
        val file = File(AppSelfUpdater.updatesCacheDir(ctx).apply { mkdirs() }, "verify-test.apk").apply {
            writeBytes(bytes)
        }

        assertTrue(AppSelfUpdater.verifyFileSha256(file, expectedHash))
        assertTrue(AppSelfUpdater.verifyFileSha256(file, "sha256:${expectedHash.uppercase()}"))
        assertFalse(AppSelfUpdater.verifyFileSha256(file, "0".repeat(64)))
        assertFalse(AppSelfUpdater.verifyFileSha256(file, "not-a-hash"))

        file.appendBytes("x".toByteArray())
        assertFalse("Tampered file must fail SHA-256 re-verification", AppSelfUpdater.verifyFileSha256(file, expectedHash))

        file.delete()
        assertFalse("Missing file must fail SHA-256 verification", AppSelfUpdater.verifyFileSha256(file, expectedHash))
    }

    @Test
    fun installVerifiedApkViaSession_failsClosedWhenStagedFileTamperedBeforeInstall(): Unit = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        val originalBytes = buildMinimalValidZipBytes("original-verified-apk")
        val expectedHash = sha256Hex(originalBytes)
        val apkFile = File(AppSelfUpdater.updatesCacheDir(ctx).apply { mkdirs() }, "toctou.apk").apply {
            writeBytes(buildMinimalValidZipBytes("tampered-after-download"))
        }

        val result = AppSelfUpdater.installVerifiedApkViaSession(
            context = ctx,
            apkFile = apkFile,
            expectedSha256 = expectedHash,
            onPendingUserAction = {}
        )
        assertTrue("Expected Failure on TOCTOU hash mismatch, got $result", result is SelfInstallResult.Failure)
        val msg = (result as SelfInstallResult.Failure).message.orEmpty()
        assertTrue("Failure message should mention checksum/SHA-256: $msg", msg.contains("SHA-256", ignoreCase = true) || msg.contains("checksum", ignoreCase = true))
    }

    @Test
    fun checkForUpdateDetailed_distinguishesUpdateAvailableUpToDateAndNetworkError(): Unit = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        AppUpdateChecker.clearDismissed(ctx)

        val availableClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val body = """
                    [
                      {
                        "tag_name": "v9.9.2",
                        "name": "Mintlayer AIO v9.9.2",
                        "draft": false,
                        "prerelease": false,
                        "html_url": "https://github.com/TheFlyingHotDog/mintlayer-aio/releases/tag/v9.9.2",
                        "body": "Detailed update available"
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
        val available = AppUpdateChecker.checkForUpdateDetailed(
            context = ctx,
            force = true,
            httpClient = availableClient,
            nowMs = 1_800_000_400_000L
        )
        assertTrue("Expected UpdateAvailable, got $available", available is AppUpdateCheckOutcome.UpdateAvailable)
        assertEquals("v9.9.2", (available as AppUpdateCheckOutcome.UpdateAvailable).notice.latestVersionTag)

        val upToDateClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("[]".toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()
        val upToDate = AppUpdateChecker.checkForUpdateDetailed(
            context = ctx,
            force = true,
            httpClient = upToDateClient,
            nowMs = 1_800_000_500_000L
        )
        assertTrue("Expected UpToDate, got $upToDate", upToDate is AppUpdateCheckOutcome.UpToDate)

        val errorClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(503)
                    .message("Service Unavailable")
                    .body("{}".toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()
        val errorOutcome = AppUpdateChecker.checkForUpdateDetailed(
            context = ctx,
            force = true,
            httpClient = errorClient,
            nowMs = 1_800_000_600_000L
        )
        assertTrue("Expected NetworkError, got $errorOutcome", errorOutcome is AppUpdateCheckOutcome.NetworkError)
    }

    @Test
    fun appUpdateNoticeBanner_showsInstallAndGitHubButtonsProgressAndFallback() {
        val notice = AppUpdateNotice(
            latestVersionTag = "v2.2.0",
            installedVersion = "v2.1.20",
            summary = "In-app self-update with SHA-256 verification",
            releaseUrl = "https://github.com/TheFlyingHotDog/mintlayer-aio/releases/tag/v2.2.0",
            apkAssetName = "Mintlayer-AIO-v2.2.0-arm64-v8a-Mainnet.apk",
            apkDownloadUrl = "https://github.com/TheFlyingHotDog/mintlayer-aio/releases/download/v2.2.0/Mintlayer-AIO-v2.2.0-arm64-v8a-Mainnet.apk",
            apkSizeBytes = 15_292_757L,
            apkSha256 = "818f0811379ee84c88a27df3c3c212d973cd3c6c4d37196d26d97d938e29ef51"
        )
        var installClicked = false
        var githubUrl: String? = null
        var dialogOpened = false

        composeTestRule.setContent {
            MyApplicationTheme {
                AppUpdateNoticeBanner(
                    notice = notice,
                    onOpenRelease = { githubUrl = it },
                    onDismiss = {},
                    deviceAbi = "arm64-v8a",
                    updateState = AppSelfUpdateState.Idle,
                    onInstallInApp = { installClicked = true },
                    onOpenUpdateDialog = { dialogOpened = true }
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("app_update_install_btn").assertIsDisplayed().performClick()
        assertTrue("Direct Install button must invoke onInstallInApp", installClicked)
        composeTestRule.onNodeWithTag("app_update_get_btn").assertIsDisplayed().performClick()
        assertEquals(notice.releaseUrl, githubUrl)
        composeTestRule.onNodeWithTag("app_update_banner_title", useUnmergedTree = true).performClick()
        assertTrue("Tapping update card must open Morphe-style update dialog", dialogOpened)
    }

    @Test
    fun appUpdateNoticeBanner_showsProgressBarWhenDownloadingAndFallsBackWhenNoApkAsset() {
        val downloadableNotice = AppUpdateNotice(
            latestVersionTag = "v2.2.0",
            installedVersion = "v2.1.20",
            releaseUrl = "https://github.com/TheFlyingHotDog/mintlayer-aio/releases/tag/v2.2.0",
            apkAssetName = "Mintlayer-AIO-v2.2.0-arm64-v8a-Mainnet.apk",
            apkDownloadUrl = "https://github.com/TheFlyingHotDog/mintlayer-aio/releases/download/v2.2.0/Mintlayer-AIO-v2.2.0-arm64-v8a-Mainnet.apk",
            apkSizeBytes = 1000L
        )
        val noAssetNotice = AppUpdateNotice(
            latestVersionTag = "v2.2.0",
            installedVersion = "v2.1.20",
            releaseUrl = "https://github.com/TheFlyingHotDog/mintlayer-aio/releases/tag/v2.2.0"
        )
        val stateHolder = androidx.compose.runtime.mutableStateOf<Pair<AppUpdateNotice, AppSelfUpdateState>>(
            downloadableNotice to AppSelfUpdateState.Downloading(downloadableNotice, 500L, 1000L)
        )
        composeTestRule.setContent {
            MyApplicationTheme {
                AppUpdateNoticeBanner(
                    notice = stateHolder.value.first,
                    onOpenRelease = {},
                    onDismiss = {},
                    deviceAbi = "arm64-v8a",
                    updateState = stateHolder.value.second,
                    onInstallInApp = {},
                    onOpenUpdateDialog = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("app_update_banner_progress").assertIsDisplayed()

        composeTestRule.runOnIdle {
            stateHolder.value = noAssetNotice to AppSelfUpdateState.Idle
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("app_update_install_btn").assertDoesNotExist()
        composeTestRule.onNodeWithTag("app_update_get_btn").assertIsDisplayed()
    }

    @Test
    fun appSelfUpdateDialog_rendersAllMorpheStyleStatesAndCallbacks() {
        val notice = AppUpdateNotice(
            latestVersionTag = "v2.2.0",
            installedVersion = "v2.1.20",
            summary = "In-app self-update",
            releaseNotes = "## What's New\n- Direct in-app APK updater\n- SHA-256 & signing certificate checks",
            releaseUrl = "https://github.com/TheFlyingHotDog/mintlayer-aio/releases/tag/v2.2.0",
            apkAssetName = "Mintlayer-AIO-v2.2.0-arm64-v8a-Mainnet.apk",
            apkDownloadUrl = "https://github.com/TheFlyingHotDog/mintlayer-aio/releases/download/v2.2.0/Mintlayer-AIO-v2.2.0-arm64-v8a-Mainnet.apk",
            apkSizeBytes = 15_292_757L,
            apkSha256 = "818f0811379ee84c88a27df3c3c212d973cd3c6c4d37196d26d97d938e29ef51"
        )
        val sha = "818f0811379ee84c88a27df3c3c212d973cd3c6c4d37196d26d97d938e29ef51"
        val currentState = androidx.compose.runtime.mutableStateOf<AppSelfUpdateState>(AppSelfUpdateState.Idle)
        var started = false
        var meteredConfirmed = false
        var cancelled = false
        var openedPerm = false
        var installedReady = false
        var reopenedPrompt = false
        var openedGitHub = false
        var dismissed = false

        composeTestRule.setContent {
            MyApplicationTheme {
                AppSelfUpdateDialog(
                    notice = notice,
                    updateState = currentState.value,
                    deviceAbi = "arm64-v8a",
                    onStartDownload = { started = true },
                    onConfirmMeteredDownload = { meteredConfirmed = true },
                    onCancelDownload = { cancelled = true },
                    onOpenInstallPermissionSettings = { openedPerm = true },
                    onInstallReadyApk = { installedReady = true },
                    onReopenInstallPrompt = { reopenedPrompt = true },
                    onOpenGitHub = { openedGitHub = true },
                    onDismiss = { dismissed = true }
                )
            }
        }

        // Idle
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("app_update_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithText("Direct in-app APK updater", substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("app_update_dialog_install_btn").performClick()
        assertTrue(started)
        composeTestRule.onNodeWithTag("app_update_dialog_github_btn").performClick()
        assertTrue(openedGitHub)
        composeTestRule.onNodeWithTag("app_update_dialog_dismiss_btn").performClick()
        assertTrue(dismissed)

        // MeteredConfirmation
        composeTestRule.runOnIdle { currentState.value = AppSelfUpdateState.MeteredConfirmation(notice) }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("app_update_dialog_metered_confirm_btn").assertIsDisplayed().performClick()
        assertTrue(meteredConfirmed)

        // Downloading
        composeTestRule.runOnIdle {
            currentState.value = AppSelfUpdateState.Downloading(notice, 500_000L, 1_000_000L)
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("app_update_dialog_cancel_btn").assertIsDisplayed().performClick()
        assertTrue(cancelled)

        // PermissionRequired
        composeTestRule.runOnIdle {
            currentState.value = AppSelfUpdateState.PermissionRequired(notice, "/tmp/u.apk", sha)
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("app_update_dialog_permission_btn").assertIsDisplayed().performClick()
        assertTrue(openedPerm)

        // ReadyToInstall
        composeTestRule.runOnIdle {
            currentState.value = AppSelfUpdateState.ReadyToInstall(notice, "/tmp/u.apk", sha)
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("app_update_dialog_install_now_btn").assertIsDisplayed().performClick()
        assertTrue(installedReady)

        // Installing awaiting user confirmation
        composeTestRule.runOnIdle {
            currentState.value = AppSelfUpdateState.Installing(notice, awaitingUserConfirmation = true)
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("app_update_dialog_reopen_prompt_btn").assertIsDisplayed().performClick()
        assertTrue(reopenedPrompt)

        // Failed
        started = false
        composeTestRule.runOnIdle {
            currentState.value = AppSelfUpdateState.Failed(notice, "Network dropped")
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Network dropped", substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("app_update_dialog_retry_btn").assertIsDisplayed().performClick()
        assertTrue(started)
    }

    @Test
    fun appUpdateNotification_usesDedicatedPublicChannelWithoutWalletSecrets() {
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        val notice = AppUpdateNotice(
            latestVersionTag = "v2.2.0",
            installedVersion = "v2.1.20",
            summary = "Self-updater & stability fixes"
        )
        val notification = MintlayerNotificationHelper.buildAppUpdateNotification(
            context = ctx,
            notice = notice
        )
        assertEquals(Notification.VISIBILITY_PUBLIC, notification.visibility)
        assertEquals(MintlayerNotificationHelper.CHANNEL_ID_APP_UPDATES, notification.channelId)
        val title = notification.extras.getString(Notification.EXTRA_TITLE).orEmpty()
        assertTrue("Notification title should mention version tag: $title", title.contains("v2.2.0"))
        assertFalse("Update notification must never leak seed/mnemonic terminology", title.contains("seed", ignoreCase = true))
    }

    @Test
    fun mainActivity_defersOpenAppUpdateDialogIntentWhileAppLockPending() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        AppPrivacyAndLockStore.setAppLockEnabled(app, true)
        val controller = Robolectric.buildActivity(MainActivity::class.java).create().start().resume()
        try {
            val activity = controller.get()
            val vm = ViewModelProvider(activity)[MintlayerSurveillanceViewModel::class.java]
            vm.unlockApp()
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            InAppAuthPromptGuard.begin()
            assertTrue(InAppAuthPromptGuard.onHostStoppedWhileAppLockEnabled())

            val incoming = Intent(app, MainActivity::class.java).apply {
                putExtra(MainActivity.EXTRA_OPEN_APP_UPDATE_DIALOG, true)
            }
            controller.newIntent(incoming)
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            assertFalse("App Lock pending must NOT open update dialog immediately", vm.isAppUpdateDialogOpen.value)
            val deferred = vm.consumeDeferredLockedIntent()
            assertNotNull("Update dialog intent must be queued for post-unlock replay", deferred)
            assertTrue(deferred!!.getBooleanExtra(MainActivity.EXTRA_OPEN_APP_UPDATE_DIALOG, false))
        } finally {
            InAppAuthPromptGuard.resetForTests()
            AppPrivacyAndLockStore.setAppLockEnabled(app, false)
            runCatching { controller.pause().stop() }
            runCatching { controller.destroy() }
            Shadows.shadowOf(Looper.getMainLooper()).idle()
        }
    }

    @Test
    fun heartbeatDashboard_rendersAppUpdatesCardWithCheckNowAction() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = MintlayerSurveillanceViewModel(application = app, autoStartNetworkSync = false)
        try {
            composeTestRule.setContent {
                MyApplicationTheme {
                    HeartbeatDashboardScreen(viewModel = vm)
                }
            }
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("app_updates_settings_card").performScrollTo().assertIsDisplayed()
            composeTestRule.onNodeWithTag("app_updates_check_now_btn").performScrollTo().assertIsDisplayed()
        } finally {
            vm.closeForTest()
        }
    }

    @Test
    fun parseSha256SumsFile_failsClosedOnConflictingDuplicateEntries() {
        val asset = "Mintlayer-AIO-v2.2.0-arm64-v8a-Mainnet.apk"
        val hashA = "818f0811379ee84c88a27df3c3c212d973cd3c6c4d37196d26d97d938e29ef51"
        val hashB = "b3ce3b876dacb85ca41ab929f583f76839430860fb9f2d8dbd8c0a6f624c24f8"

        val conflicting = """
            $hashA  $asset
            $hashB  $asset
        """.trimIndent()
        assertNull(
            "Conflicting duplicate entries in SHA256SUMS.txt must fail closed",
            AppUpdateChecker.parseSha256SumsFile(conflicting, asset)
        )

        val identical = """
            $hashA  $asset
            $hashA *./$asset
        """.trimIndent()
        assertEquals(
            hashA,
            AppUpdateChecker.parseSha256SumsFile(identical, asset)
        )
    }

    @Test
    fun installVerifiedApkViaSession_deletesTamperedApkAndRejectsPathOutsideCacheDir(): Unit = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        val originalBytes = buildMinimalValidZipBytes("original-apk-bytes")
        val expectedHash = sha256Hex(originalBytes)

        // 1. Tampered APK inside updatesCacheDir must be deleted and marked stagedApkInvalid = true
        val tamperedFile = File(AppSelfUpdater.updatesCacheDir(ctx).apply { mkdirs() }, "toctou-delete.apk").apply {
            writeBytes(buildMinimalValidZipBytes("tampered-apk-bytes"))
        }
        val tamperedRes = AppSelfUpdater.installVerifiedApkViaSession(
            context = ctx,
            apkFile = tamperedFile,
            expectedSha256 = expectedHash,
            onPendingUserAction = {}
        )
        assertTrue("Expected Failure on TOCTOU mismatch, got $tamperedRes", tamperedRes is SelfInstallResult.Failure)
        assertTrue(
            "Failure must flag stagedApkInvalid = true",
            (tamperedRes as SelfInstallResult.Failure).stagedApkInvalid
        )
        assertFalse("Tampered staged APK must be deleted", tamperedFile.exists())

        // 2. APK outside updatesCacheDir must be refused without deleting arbitrary caller files
        val outsideFile = File(ctx.filesDir, "outside-cache.apk").apply {
            writeBytes(originalBytes)
        }
        try {
            val outsideRes = AppSelfUpdater.installVerifiedApkViaSession(
                context = ctx,
                apkFile = outsideFile,
                expectedSha256 = expectedHash,
                onPendingUserAction = {}
            )
            assertTrue("Expected Failure for path outside updatesCacheDir, got $outsideRes", outsideRes is SelfInstallResult.Failure)
            assertTrue((outsideRes as SelfInstallResult.Failure).stagedApkInvalid)
            assertTrue(
                "Error message should note outside cache dir: ${outsideRes.message}",
                outsideRes.message.orEmpty().contains("cache", ignoreCase = true)
            )
        } finally {
            outsideFile.delete()
        }
    }

    @Test
    fun viewModel_guardsPermissionResumeBehindAppLockAndDismissResetsUpdaterState() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        AppPrivacyAndLockStore.setAppLockEnabled(app, true)
        val vm = MintlayerSurveillanceViewModel(application = app, autoStartNetworkSync = false)
        try {
            val notice = AppUpdateNotice(
                latestVersionTag = "v9.9.9",
                installedVersion = "v2.1.20",
                apkAssetName = "Mintlayer-AIO-v9.9.9-arm64-v8a-Mainnet.apk",
                apkDownloadUrl = "https://github.com/TheFlyingHotDog/mintlayer-aio/releases/download/v9.9.9/Mintlayer-AIO-v9.9.9-arm64-v8a-Mainnet.apk"
            )
            val stagedPath = File(AppSelfUpdater.updatesCacheDir(app), "dummy.apk").absolutePath
            val sha = "a".repeat(64)
            vm.setAppSelfUpdateStateForTest(
                AppSelfUpdateState.PermissionRequired(notice, stagedPath, sha)
            )
            vm.lockAppIfEnabled()
            assertTrue(vm.isAppLocked.value)

            // Even if permission resume fires while locked, state must remain PermissionRequired.
            vm.onResumeAfterInstallPermissionCheck()
            assertTrue(
                "onResumeAfterInstallPermissionCheck must be a no-op while App Lock is active",
                vm.appSelfUpdateState.value is AppSelfUpdateState.PermissionRequired
            )

            // Dismissing the update notice must close the dialog and reset updater state to Idle.
            vm.openAppUpdateDialog()
            vm.dismissAppUpdateNotice(notice.latestVersionTag)
            assertFalse(vm.isAppUpdateDialogOpen.value)
            assertEquals(AppSelfUpdateState.Idle, vm.appSelfUpdateState.value)
        } finally {
            AppPrivacyAndLockStore.setAppLockEnabled(app, false)
            AppUpdateChecker.clearDismissed(app)
            vm.closeForTest()
        }
    }
}

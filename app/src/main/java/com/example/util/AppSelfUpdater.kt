package com.example.util

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.provider.Settings
import androidx.core.content.pm.PackageInfoCompat
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipFile
import kotlin.coroutines.coroutineContext
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

sealed interface ExpectedSha256Result {
    data class Verified(val sha256: String) : ExpectedSha256Result
    data class Mismatch(val apiSha256: String, val sumsSha256: String) : ExpectedSha256Result
    data object Missing : ExpectedSha256Result
}

sealed interface ApkMetadataValidationResult {
    data object Valid : ApkMetadataValidationResult
    data class UnreadableArchive(val reason: String) : ApkMetadataValidationResult
    data class PackageMismatch(val expected: String, val actual: String?) : ApkMetadataValidationResult
    data class VersionNotNewer(val installed: Long, val archive: Long?) : ApkMetadataValidationResult
    data class SigningMismatch(val reason: String) : ApkMetadataValidationResult
}

data class StagedUpdateApk(
    val apkFile: File,
    val verifiedSha256: String,
    val versionTag: String
)

sealed interface AppSelfUpdateState {
    data object Idle : AppSelfUpdateState
    data class MeteredConfirmation(val notice: AppUpdateNotice) : AppSelfUpdateState
    data class Downloading(
        val notice: AppUpdateNotice,
        val downloadedBytes: Long,
        val totalBytes: Long
    ) : AppSelfUpdateState {
        val progressFraction: Float?
            get() = if (totalBytes > 0L) {
                (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
            } else {
                null
            }
    }

    data class Verifying(val notice: AppUpdateNotice) : AppSelfUpdateState
    data class PermissionRequired(
        val notice: AppUpdateNotice,
        val stagedApkPath: String,
        val verifiedSha256: String
    ) : AppSelfUpdateState

    data class ReadyToInstall(
        val notice: AppUpdateNotice,
        val stagedApkPath: String,
        val verifiedSha256: String
    ) : AppSelfUpdateState

    data class Installing(
        val notice: AppUpdateNotice,
        val awaitingUserConfirmation: Boolean = false
    ) : AppSelfUpdateState

    data class Succeeded(val versionTag: String) : AppSelfUpdateState
    data class Failed(
        val notice: AppUpdateNotice,
        val message: String,
        val stagedApkPath: String? = null,
        val verifiedSha256: String? = null
    ) : AppSelfUpdateState
}

sealed interface SelfInstallResult {
    data object Success : SelfInstallResult
    data object Cancelled : SelfInstallResult
    data class Conflict(val message: String?) : SelfInstallResult
    data class Failure(
        val message: String?,
        val stagedApkInvalid: Boolean = false
    ) : SelfInstallResult
}

/**
 * Hardened in-app self-updater for Mintlayer AIO modeled after Morphe Manager's self-update flow:
 * - Downloads ABI-matched APKs exclusively from `https://github.com/TheFlyingHotDog/mintlayer-aio/releases/download/...`
 *   with manual redirect allowlisting to official GitHub release asset CDN hosts over TLS 1.2/1.3
 *   and SSRF-hardened [SharedNetworkPool.publicOnlyDns].
 * - Fails closed unless SHA-256 matches GitHub's release digest and/or `SHA256SUMS.txt` (and both
 *   agree whenever both are present), ZIP structure is valid, package name matches, `versionCode`
 *   is strictly newer (anti-downgrade), and the APK signing certificate matches the installed app.
 * - Installs directly via Android's [PackageInstaller.Session], attempting Android 12+ waiver
 *   (`USER_ACTION_NOT_REQUIRED`) when Mintlayer AIO already owns its own updates and gracefully
 *   falling back to the system install prompt (`USER_ACTION_REQUIRED`) when required.
 */
object AppSelfUpdater {
    const val MAX_APK_BYTES: Long = 100L * 1024L * 1024L // 100 MB hard ceiling
    private const val MAX_CHECKSUMS_BYTES: Int = 32 * 1024
    private const val MAX_REDIRECT_HOPS: Int = 4
    private const val STALE_APK_MAX_AGE_MS: Long = 24L * 60L * 60L * 1000L
    private const val UPDATES_CACHE_DIR_NAME = "app_updates"
    private const val STAGED_APK_FILE_NAME = "mintlayer-aio-update.apk"
    private const val PROGRESS_EMIT_INTERVAL_MS = 80L
    private const val SESSION_GONE_GRACE_MS = 2_000L
    private const val SESSION_POLL_INTERVAL_MS = 500L

    internal const val EXTRA_SESSION_ID = "com.example.extra.APP_SELF_UPDATE_SESSION_ID"

    private val nextRequestCode = AtomicInteger(41_000)
    private val silentUpdatesRefusedByPlatform = AtomicBoolean(false)
    private val sessionResultListeners = ConcurrentHashMap<Int, (Intent) -> Unit>()

    @Volatile
    private var activePendingConfirmationIntent: Intent? = null

    internal fun dispatchInstallStatusBroadcast(intent: Intent) {
        val sessionId = intent.getIntExtra(EXTRA_SESSION_ID, -1)
            .takeIf { it >= 0 }
            ?: intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
        if (sessionId < 0) return
        sessionResultListeners[sessionId]?.invoke(intent)
    }

    private val downloadHttpClient: OkHttpClient by lazy {
        SharedNetworkPool.baseHttpClient.newBuilder()
            .dns(SharedNetworkPool.publicOnlyDns)
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(15L, TimeUnit.SECONDS)
            .readTimeout(45L, TimeUnit.SECONDS)
            .writeTimeout(15L, TimeUnit.SECONDS)
            .build()
    }

    fun updatesCacheDir(context: Context): File =
        File(context.applicationContext.cacheDir, UPDATES_CACHE_DIR_NAME)

    internal fun isInsideUpdatesCacheDir(context: Context, file: File): Boolean = runCatching {
        file.canonicalFile.parentFile == updatesCacheDir(context).canonicalFile
    }.getOrDefault(false)

    fun stagedApkFile(context: Context): File =
        File(updatesCacheDir(context), STAGED_APK_FILE_NAME)

    fun isMeteredNetwork(context: Context): Boolean {
        return runCatching {
            val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            cm?.isActiveNetworkMetered == true
        }.getOrDefault(false)
    }

    fun canRequestPackageInstalls(context: Context): Boolean {
        return runCatching {
            context.applicationContext.packageManager.canRequestPackageInstalls()
        }.getOrDefault(false)
    }

    fun createInstallUnknownAppsIntent(packageName: String): Intent {
        return Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.fromParts("package", packageName, null)
        )
    }

    /**
     * Reconciles GitHub API's asset `digest` with the release's `SHA256SUMS.txt` entry.
     * Fails closed if neither source provides a valid 64-hex digest or if the two disagree.
     */
    fun resolveExpectedSha256(
        apiDigest: String?,
        sha256SumsContent: String?,
        assetName: String
    ): ExpectedSha256Result {
        val normalizedApi = AppUpdateChecker.normalizeSha256Digest(apiDigest)
        val normalizedSums = sha256SumsContent
            ?.takeIf { it.isNotBlank() }
            ?.let { AppUpdateChecker.parseSha256SumsFile(it, assetName) }

        return when {
            normalizedApi != null && normalizedSums != null -> {
                if (constantTimeEqualsAscii(normalizedApi, normalizedSums)) {
                    ExpectedSha256Result.Verified(normalizedApi)
                } else {
                    ExpectedSha256Result.Mismatch(
                        apiSha256 = normalizedApi,
                        sumsSha256 = normalizedSums
                    )
                }
            }
            normalizedSums != null -> ExpectedSha256Result.Verified(normalizedSums)
            normalizedApi != null -> ExpectedSha256Result.Verified(normalizedApi)
            else -> ExpectedSha256Result.Missing
        }
    }

    /**
     * Pure Android 12+ (`API 31+`) silent self-update eligibility rule matching Morphe Manager:
     * Android waives the system confirmation dialog only when the running OS and installed target
     * SDK are >= 31 and this app is the update owner (or installer of record when unowned).
     */
    fun allowsSilentSelfUpdate(
        sdkInt: Int,
        installedTargetSdk: Int?,
        installerPackageName: String?,
        updateOwnerPackageName: String?,
        selfPackageName: String
    ): Boolean {
        if (sdkInt < Build.VERSION_CODES.S) return false
        if (installedTargetSdk == null || installedTargetSdk < Build.VERSION_CODES.S) return false
        return updateOwnerPackageName?.let { it == selfPackageName }
            ?: (installerPackageName == selfPackageName)
    }

    fun isSilentSelfUpdateEligible(context: Context): Boolean {
        if (silentUpdatesRefusedByPlatform.get()) return false
        return runCatching {
            val appContext = context.applicationContext
            val pm = appContext.packageManager
            val pkgName = appContext.packageName
            val appInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getApplicationInfo(pkgName, PackageManager.ApplicationInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getApplicationInfo(pkgName, 0)
            }
            val sourceInfo = pm.getInstallSourceInfo(pkgName)
            val installerPkg = sourceInfo.installingPackageName
            val updateOwnerPkg = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                sourceInfo.updateOwnerPackageName
            } else {
                null
            }
            allowsSilentSelfUpdate(
                sdkInt = Build.VERSION.SDK_INT,
                installedTargetSdk = appInfo.targetSdkVersion,
                installerPackageName = installerPkg,
                updateOwnerPackageName = updateOwnerPkg,
                selfPackageName = pkgName
            )
        }.getOrDefault(false)
    }

    /**
     * Pure metadata & signing-certificate validation contract checked before handing any APK to
     * Android's [PackageInstaller].
     */
    fun validateApkMetadata(
        installedPackageName: String,
        installedVersionCode: Long,
        installedSignerDigests: Set<String>,
        archivePackageName: String?,
        archiveVersionCode: Long?,
        archiveSignerDigests: Set<String>
    ): ApkMetadataValidationResult {
        if (archivePackageName.isNullOrBlank()) {
            return ApkMetadataValidationResult.UnreadableArchive(
                "Downloaded APK manifest could not be parsed."
            )
        }
        if (archivePackageName != installedPackageName) {
            return ApkMetadataValidationResult.PackageMismatch(
                expected = installedPackageName,
                actual = archivePackageName
            )
        }
        if (archiveVersionCode == null || archiveVersionCode <= installedVersionCode) {
            return ApkMetadataValidationResult.VersionNotNewer(
                installed = installedVersionCode,
                archive = archiveVersionCode
            )
        }
        if (installedSignerDigests.isEmpty() || archiveSignerDigests.isEmpty() ||
            installedSignerDigests != archiveSignerDigests
        ) {
            return ApkMetadataValidationResult.SigningMismatch(
                "Downloaded APK signing certificate does not match this installed build " +
                    "(e.g., debug build vs. official signed release). Use GitHub Releases if switching signing keys."
            )
        }
        return ApkMetadataValidationResult.Valid
    }

    private fun extractSignerSha256Digests(packageInfo: PackageInfo?): Set<String> {
        val signingInfo = packageInfo?.signingInfo ?: return emptySet()
        val signatures = signingInfo.apkContentsSigners ?: return emptySet()
        return signatures.mapNotNullTo(LinkedHashSet()) { sig ->
            runCatching {
                MessageDigest.getInstance("SHA-256")
                    .digest(sig.toByteArray())
                    .joinToString("") { "%02x".format(it) }
            }.getOrNull()
        }
    }

    fun verifyStagedApkArchive(context: Context, apkFile: File): ApkMetadataValidationResult {
        if (!apkFile.isFile || apkFile.length() <= 0L) {
            return ApkMetadataValidationResult.UnreadableArchive("Staged APK file is missing or empty.")
        }
        return runCatching {
            val appContext = context.applicationContext
            val pm = appContext.packageManager
            val flags = PackageManager.GET_SIGNING_CERTIFICATES

            val installedInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(
                    appContext.packageName,
                    PackageManager.PackageInfoFlags.of(flags.toLong())
                )
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(appContext.packageName, flags)
            }

            val archiveInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageArchiveInfo(
                    apkFile.absolutePath,
                    PackageManager.PackageInfoFlags.of(flags.toLong())
                )
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageArchiveInfo(apkFile.absolutePath, flags)
            } ?: return ApkMetadataValidationResult.UnreadableArchive(
                "Android PackageManager could not read the downloaded APK."
            )

            validateApkMetadata(
                installedPackageName = appContext.packageName,
                installedVersionCode = PackageInfoCompat.getLongVersionCode(installedInfo),
                installedSignerDigests = extractSignerSha256Digests(installedInfo),
                archivePackageName = archiveInfo.packageName,
                archiveVersionCode = PackageInfoCompat.getLongVersionCode(archiveInfo),
                archiveSignerDigests = extractSignerSha256Digests(archiveInfo)
            )
        }.getOrElse { err ->
            ApkMetadataValidationResult.UnreadableArchive(
                "Failed to inspect downloaded APK: ${err.message ?: err.javaClass.simpleName}"
            )
        }
    }

    /**
     * Deletes orphaned `.part` downloads and stale/already-installed staged APKs from
     * `cacheDir/app_updates/`.
     */
    fun purgeStagedUpdateApks(context: Context, nowMs: Long = System.currentTimeMillis()) {
        runCatching {
            val dir = updatesCacheDir(context)
            if (!dir.isDirectory) return
            val files = dir.listFiles() ?: return
            val installedVersionCode = runCatching {
                val appContext = context.applicationContext
                val pm = appContext.packageManager
                val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageInfo(appContext.packageName, PackageManager.PackageInfoFlags.of(0L))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(appContext.packageName, 0)
                }
                PackageInfoCompat.getLongVersionCode(info)
            }.getOrNull()

            for (file in files) {
                val isPart = file.name.endsWith(".part", ignoreCase = true)
                val isExpired = (nowMs - file.lastModified()) > STALE_APK_MAX_AGE_MS
                val isNotNewerApk = if (!isPart && file.name.endsWith(".apk", ignoreCase = true) && installedVersionCode != null) {
                    runCatching {
                        val pm = context.applicationContext.packageManager
                        val archiveInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            pm.getPackageArchiveInfo(file.absolutePath, PackageManager.PackageInfoFlags.of(0L))
                        } else {
                            @Suppress("DEPRECATION")
                            pm.getPackageArchiveInfo(file.absolutePath, 0)
                        }
                        archiveInfo == null || PackageInfoCompat.getLongVersionCode(archiveInfo) <= installedVersionCode
                    }.getOrDefault(false)
                } else {
                    false
                }
                if (isPart || isExpired || isNotNewerApk) {
                    file.delete()
                }
            }
        }
    }

    /**
     * Executes an HTTPS GET against a strictly validated GitHub Releases asset URL, following
     * at most [MAX_REDIRECT_HOPS] redirects ONLY to allowlisted GitHub asset CDN hosts.
     */
    private suspend fun <T> executeValidatedAssetRequest(
        client: OkHttpClient,
        initialUrl: String,
        installedVersion: String,
        block: (Response) -> T
    ): T {
        val safeInitial = AppUpdateChecker.sanitizeReleaseDownloadUrl(initialUrl)
            ?: throw SecurityException("Blocked untrusted release asset URL.")

        val noRedirectClient = if (client.followRedirects || client.followSslRedirects) {
            client.newBuilder()
                .followRedirects(false)
                .followSslRedirects(false)
                .build()
        } else {
            client
        }

        var currentUrl: HttpUrl = safeInitial.toHttpUrlOrNull()
            ?: throw SecurityException("Invalid release asset URL.")

        for (hop in 0..MAX_REDIRECT_HOPS) {
            coroutineContext.ensureActive()
            val request = Request.Builder()
                .url(currentUrl)
                .header("User-Agent", "Mintlayer-AIO-Android/${installedVersion.ifEmpty { "2.1.21" }}")
                .get()
                .build()

            val call = noRedirectClient.newCall(request)
            val cancelHandle = coroutineContext[Job]?.invokeOnCompletion { cause ->
                if (cause is CancellationException) {
                    call.cancel()
                }
            }
            val response = try {
                call.execute()
            } catch (e: IOException) {
                coroutineContext.ensureActive()
                throw e
            } finally {
                cancelHandle?.dispose()
            }
            val code = response.code
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                val location = response.header("Location")?.trim().orEmpty()
                response.close()
                if (location.isEmpty()) {
                    throw IOException("Release download redirect missing Location header (HTTP $code).")
                }
                if (hop >= MAX_REDIRECT_HOPS) {
                    throw IOException("Too many redirects while downloading release asset.")
                }
                val resolved = currentUrl.resolve(location)
                    ?: throw SecurityException("Malformed redirect target during release download.")
                if (!AppUpdateChecker.isAllowedAssetRedirectUrl(resolved.toString())) {
                    throw SecurityException(
                        "Blocked redirect to untrusted host '${resolved.host}' during release download."
                    )
                }
                currentUrl = resolved
                continue
            }

            val streamCancelHandle = coroutineContext[Job]?.invokeOnCompletion { cause ->
                if (cause is CancellationException) {
                    call.cancel()
                }
            }
            return try {
                response.use(block)
            } catch (e: IOException) {
                coroutineContext.ensureActive()
                throw e
            } finally {
                streamCancelHandle?.dispose()
            }
        }

        throw IOException("Release asset download exceeded redirect limit.")
    }

    /**
     * Downloads the ABI-matched APK for [notice] into app-private cache, verifies its SHA-256
     * checksum against GitHub's digest and/or `SHA256SUMS.txt`, validates ZIP structure, and
     * verifies package ID, anti-downgrade `versionCode`, and signing certificate match.
     */
    suspend fun downloadAndVerifyUpdateApk(
        context: Context,
        notice: AppUpdateNotice,
        httpClient: OkHttpClient? = null,
        maxApkBytes: Long = MAX_APK_BYTES,
        archiveVerifier: (Context, File) -> ApkMetadataValidationResult = ::verifyStagedApkArchive,
        onPhaseVerifying: () -> Unit = {},
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> }
    ): Result<StagedUpdateApk> = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val apkUrl = AppUpdateChecker.sanitizeReleaseDownloadUrl(notice.apkDownloadUrl)
            ?: return@withContext Result.failure(
                IllegalStateException("No compatible official APK download URL is available for this device ABI.")
            )
        val assetName = notice.apkAssetName?.trim()?.takeIf { it.isNotEmpty() }
            ?: return@withContext Result.failure(
                IllegalStateException("Release APK asset filename is missing.")
            )

        val client = httpClient ?: downloadHttpClient
        val installedVersion = AppUpdateChecker.resolveInstalledVersionName(appContext)
        val cacheDir = updatesCacheDir(appContext).apply { mkdirs() }
        val finalFile = File(cacheDir, STAGED_APK_FILE_NAME)
        val partFile = File(cacheDir, "$STAGED_APK_FILE_NAME.part")

        try {
            // 1. Resolve and cross-check expected SHA-256 BEFORE trusting any downloaded bytes.
            val sumsText = notice.checksumsUrl?.let { rawSumsUrl ->
                runCatching {
                    executeValidatedAssetRequest(client, rawSumsUrl, installedVersion) { resp ->
                        if (!resp.isSuccessful) null
                        else resp.body.readBoundedUtf8(MAX_CHECKSUMS_BYTES)
                    }
                }.onFailure { err ->
                    if (err is CancellationException || err is SecurityException) throw err
                }.getOrNull()
            }

            val expectedSha256 = when (val resolved = resolveExpectedSha256(notice.apkSha256, sumsText, assetName)) {
                is ExpectedSha256Result.Verified -> resolved.sha256
                is ExpectedSha256Result.Mismatch -> {
                    return@withContext Result.failure(
                        SecurityException(
                            "Release SHA-256 mismatch between GitHub API digest and SHA256SUMS.txt — aborting update."
                        )
                    )
                }
                ExpectedSha256Result.Missing -> {
                    return@withContext Result.failure(
                        SecurityException(
                            "Could not obtain an official SHA-256 checksum for $assetName — refusing unverified install."
                        )
                    )
                }
            }

            // 2. Stream APK into temporary .part file with hard byte cap & incremental SHA-256.
            partFile.delete()
            val actualSha256 = executeValidatedAssetRequest(client, apkUrl, installedVersion) { resp ->
                if (!resp.isSuccessful) {
                    throw IOException("Failed to download APK (HTTP ${resp.code}).")
                }
                val body = resp.body ?: throw IOException("Empty APK response body.")
                val contentLength = body.contentLength().takeIf { it > 0L }
                    ?: notice.apkSizeBytes?.takeIf { it > 0L }
                    ?: -1L
                if (contentLength > maxApkBytes) {
                    throw SecurityException("Release APK exceeds maximum allowed size (${maxApkBytes / (1024 * 1024)} MB).")
                }

                val digest = MessageDigest.getInstance("SHA-256")
                var totalRead = 0L
                var lastEmitMs = 0L
                val buf = ByteArray(16 * 1024)

                onProgress(0L, contentLength)
                body.byteStream().use { input ->
                    FileOutputStream(partFile).use { output ->
                        while (true) {
                            ensureActive()
                            val n = input.read(buf)
                            if (n < 0) break
                            if (n == 0) continue
                            totalRead += n
                            if (totalRead > maxApkBytes) {
                                throw SecurityException("Downloaded APK exceeded maximum allowed size.")
                            }
                            digest.update(buf, 0, n)
                            output.write(buf, 0, n)
                            val now = System.currentTimeMillis()
                            if (now - lastEmitMs >= PROGRESS_EMIT_INTERVAL_MS) {
                                lastEmitMs = now
                                onProgress(totalRead, contentLength)
                            }
                        }
                        output.fd.sync()
                    }
                }
                onProgress(totalRead, if (contentLength > 0L) contentLength else totalRead)
                if (totalRead <= 0L) {
                    throw IOException("Downloaded APK is empty.")
                }
                digest.digest().joinToString("") { "%02x".format(it) }
            }

            // 3. Verify cryptographic SHA-256 digest, ZIP container, and APK metadata/signature.
            onPhaseVerifying()
            if (!constantTimeEqualsAscii(actualSha256, expectedSha256)) {
                throw SecurityException(
                    "SHA-256 checksum verification failed — downloaded file may be corrupted or tampered with."
                )
            }

            verifyCompleteApkZip(partFile)

            when (val meta = archiveVerifier(appContext, partFile)) {
                ApkMetadataValidationResult.Valid -> Unit
                is ApkMetadataValidationResult.UnreadableArchive ->
                    throw SecurityException(meta.reason)
                is ApkMetadataValidationResult.PackageMismatch ->
                    throw SecurityException("Downloaded APK package '${meta.actual}' does not match '${meta.expected}'.")
                is ApkMetadataValidationResult.VersionNotNewer ->
                    throw SecurityException(
                        "Downloaded APK versionCode (${meta.archive}) is not newer than installed (${meta.installed})."
                    )
                is ApkMetadataValidationResult.SigningMismatch ->
                    throw SecurityException(meta.reason)
            }

            // 4. Atomically promote verified .part file to staged APK path.
            if (finalFile.exists()) {
                finalFile.delete()
            }
            if (!partFile.renameTo(finalFile)) {
                partFile.copyTo(finalFile, overwrite = true)
                partFile.delete()
            }

            Result.success(
                StagedUpdateApk(
                    apkFile = finalFile,
                    verifiedSha256 = actualSha256,
                    versionTag = notice.latestVersionTag
                )
            )
        } catch (ce: CancellationException) {
            partFile.delete()
            throw ce
        } catch (e: Exception) {
            partFile.delete()
            Result.failure(e)
        }
    }

    private fun verifyCompleteApkZip(file: File) {
        if (file.length() < 4L) {
            throw IOException("Downloaded APK is truncated.")
        }
        val magic = ByteArray(4)
        file.inputStream().use { input ->
            if (input.read(magic) != 4 ||
                magic[0] != 0x50.toByte() ||
                magic[1] != 0x4B.toByte() ||
                magic[2] != 0x03.toByte() ||
                magic[3] != 0x04.toByte()
            ) {
                throw IOException("Downloaded file is not a valid APK/ZIP archive.")
            }
        }
        ZipFile(file).use { zip ->
            if (zip.getEntry("AndroidManifest.xml") == null) {
                throw IOException("Downloaded archive is missing AndroidManifest.xml.")
            }
        }
    }

    /**
     * Computes the streaming SHA-256 digest of [file] and verifies it matches [expectedSha256]
     * in constant time. Returns `false` if the file is missing, unreadable, or the expected hash
     * is invalid.
     */
    fun verifyFileSha256(file: File, expectedSha256: String): Boolean {
        val normalizedExpected = AppUpdateChecker.normalizeSha256Digest(expectedSha256) ?: return false
        if (!file.isFile || file.length() <= 0L) return false
        return runCatching {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val read = input.read(buf)
                    if (read < 0) break
                    if (read > 0) digest.update(buf, 0, read)
                }
            }
            val actualHex = digest.digest().joinToString("") { "%02x".format(it) }
            constantTimeEqualsAscii(actualHex, normalizedExpected)
        }.getOrDefault(false)
    }

    private fun constantTimeEqualsAscii(a: String, b: String): Boolean {
        return MessageDigest.isEqual(
            a.lowercase(Locale.ROOT).toByteArray(Charsets.US_ASCII),
            b.lowercase(Locale.ROOT).toByteArray(Charsets.US_ASCII)
        )
    }

    /**
     * Reopens the pending Android system install confirmation dialog if the session is still
     * waiting on user confirmation.
     */
    fun reopenPendingInstallConfirmation(context: Context): Boolean {
        val pending = activePendingConfirmationIntent ?: return false
        return runCatching {
            context.startActivity(Intent(pending).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        }.getOrDefault(false)
    }

    /**
     * Installs a verified staged APK via Android's [PackageInstaller.Session], re-verifying
     * SHA-256 and archive signature/version integrity on [Dispatchers.IO] immediately before session
     * creation (eliminating TOCTOU tampering). Matches Morphe Manager's session lifecycle (silent
     * Android 12+ self-update waiver when eligible, automatic fallback to `USER_ACTION_REQUIRED`
     * if the OEM/platform refuses silent update, and session-gone watchdog so OEM-killed
     * confirmation sheets never hang the UI).
     */
    suspend fun installVerifiedApkViaSession(
        context: Context,
        apkFile: File,
        expectedSha256: String,
        onPendingUserAction: (Intent) -> Unit
    ): SelfInstallResult {
        val appContext = context.applicationContext
        val precheckFailure: SelfInstallResult.Failure? = withContext(Dispatchers.IO) {
            if (!apkFile.isFile || apkFile.length() <= 0L) {
                return@withContext SelfInstallResult.Failure(
                    message = "Staged update APK is missing. Please download again.",
                    stagedApkInvalid = true
                )
            }
            if (!isInsideUpdatesCacheDir(appContext, apkFile)) {
                return@withContext SelfInstallResult.Failure(
                    message = "Refused staged APK outside app-private update cache.",
                    stagedApkInvalid = true
                )
            }
            if (!verifyFileSha256(apkFile, expectedSha256)) {
                runCatching { apkFile.delete() }
                return@withContext SelfInstallResult.Failure(
                    message = "Staged APK SHA-256 checksum verification failed before install. Please download again.",
                    stagedApkInvalid = true
                )
            }
            when (val meta = verifyStagedApkArchive(appContext, apkFile)) {
                ApkMetadataValidationResult.Valid -> null
                is ApkMetadataValidationResult.UnreadableArchive -> {
                    runCatching { apkFile.delete() }
                    SelfInstallResult.Failure(meta.reason, stagedApkInvalid = true)
                }
                is ApkMetadataValidationResult.PackageMismatch -> {
                    runCatching { apkFile.delete() }
                    SelfInstallResult.Failure(
                        "Staged APK package '${meta.actual}' does not match '${meta.expected}'.",
                        stagedApkInvalid = true
                    )
                }
                is ApkMetadataValidationResult.VersionNotNewer -> {
                    runCatching { apkFile.delete() }
                    SelfInstallResult.Failure(
                        "Staged APK versionCode (${meta.archive}) is not newer than installed (${meta.installed}).",
                        stagedApkInvalid = true
                    )
                }
                is ApkMetadataValidationResult.SigningMismatch -> {
                    runCatching { apkFile.delete() }
                    SelfInstallResult.Failure(meta.reason, stagedApkInvalid = true)
                }
            }
        }
        if (precheckFailure != null) {
            return precheckFailure
        }

        val silentEligible = isSilentSelfUpdateEligible(appContext)
        if (!silentEligible) {
            return commitInstallSession(
                appContext = appContext,
                apkFile = apkFile,
                requireUserAction = true,
                onPendingUserAction = onPendingUserAction
            )
        }

        return try {
            commitInstallSession(
                appContext = appContext,
                apkFile = apkFile,
                requireUserAction = false,
                onPendingUserAction = onPendingUserAction
            )
        } catch (_: SilentInstallRefusedException) {
            silentUpdatesRefusedByPlatform.set(true)
            commitInstallSession(
                appContext = appContext,
                apkFile = apkFile,
                requireUserAction = true,
                onPendingUserAction = onPendingUserAction
            )
        }
    }

    private class SilentInstallRefusedException : Exception("Silent self-update refused by platform")

    @SuppressLint("RequestInstallPackagesPolicy")
    private suspend fun commitInstallSession(
        appContext: Context,
        apkFile: File,
        requireUserAction: Boolean,
        onPendingUserAction: (Intent) -> Unit
    ): SelfInstallResult {
        var userActionShown = requireUserAction
        val installer = appContext.packageManager.packageInstaller
        val sessionId = withContext(Dispatchers.IO) {
            val fileLength = apkFile.length()
            val params = PackageInstaller.SessionParams(
                PackageInstaller.SessionParams.MODE_FULL_INSTALL
            ).apply {
                setOriginatingUid(Process.myUid())
                setAppPackageName(appContext.packageName)
                setSize(fileLength)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    setRequestUpdateOwnership(true)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    setPackageSource(PackageInstaller.PACKAGE_SOURCE_LOCAL_FILE)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    setRequireUserAction(
                        if (requireUserAction) {
                            PackageInstaller.SessionParams.USER_ACTION_REQUIRED
                        } else {
                            PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED
                        }
                    )
                }
            }

            val createdSessionId = installer.createSession(params)
            try {
                installer.openSession(createdSessionId).use { session ->
                    apkFile.inputStream().use { input ->
                        session.openWrite(STAGED_APK_FILE_NAME, 0L, fileLength).use { out ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                ensureActive()
                                val read = input.read(buf)
                                if (read < 0) break
                                if (read > 0) out.write(buf, 0, read)
                            }
                            session.fsync(out)
                        }
                    }
                }
                createdSessionId
            } catch (t: Throwable) {
                runCatching { installer.abandonSession(createdSessionId) }
                throw t
            }
        }

        val acceptanceCallback = object : PackageInstaller.SessionCallback() {
            override fun onActiveChanged(id: Int, active: Boolean) {
                if (id == sessionId && active) {
                    activePendingConfirmationIntent = null
                }
            }

            override fun onCreated(id: Int) = Unit
            override fun onBadgingChanged(id: Int) = Unit
            override fun onProgressChanged(id: Int, progress: Float) = Unit
            override fun onFinished(id: Int, success: Boolean) = Unit
        }
        installer.registerSessionCallback(acceptanceCallback, Handler(Looper.getMainLooper()))

        return try {
            coroutineScope {
                val sessionCompleted = AtomicBoolean(false)

                suspendCancellableCoroutine { cont ->
                    fun finish(res: SelfInstallResult) {
                        if (!sessionCompleted.compareAndSet(false, true)) return
                        activePendingConfirmationIntent = null
                        sessionResultListeners.remove(sessionId)
                        if (cont.isActive) {
                            cont.resume(res)
                        }
                    }

                    val watchdogJob = launch {
                        while (!sessionCompleted.get()) {
                            delay(SESSION_POLL_INTERVAL_MS)
                            val info = runCatching { installer.getSessionInfo(sessionId) }.getOrNull()
                            if (info == null) {
                                delay(SESSION_GONE_GRACE_MS)
                                if (!sessionCompleted.get()) {
                                    finish(SelfInstallResult.Cancelled)
                                }
                                break
                            }
                        }
                    }

                    sessionResultListeners[sessionId] = { intent ->
                        val status = intent.getIntExtra(
                            PackageInstaller.EXTRA_STATUS,
                            PackageInstaller.STATUS_FAILURE
                        )
                        val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)

                        when (status) {
                            PackageInstaller.STATUS_SUCCESS -> {
                                watchdogJob.cancel()
                                finish(SelfInstallResult.Success)
                            }

                            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                                userActionShown = true
                                @Suppress("DEPRECATION")
                                val confirmIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                                } else {
                                    intent.getParcelableExtra(Intent.EXTRA_INTENT)
                                }
                                if (confirmIntent == null) {
                                    watchdogJob.cancel()
                                    finish(
                                        SelfInstallResult.Failure(
                                            "Android PackageInstaller did not provide a confirmation dialog."
                                        )
                                    )
                                } else {
                                    val launchIntent = Intent(confirmIntent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    activePendingConfirmationIntent = launchIntent
                                    onPendingUserAction(launchIntent)
                                }
                            }

                            PackageInstaller.STATUS_FAILURE_ABORTED -> {
                                watchdogJob.cancel()
                                if (!userActionShown) {
                                    if (sessionCompleted.compareAndSet(false, true)) {
                                        activePendingConfirmationIntent = null
                                        sessionResultListeners.remove(sessionId)
                                        if (cont.isActive) {
                                            cont.resumeWith(Result.failure(SilentInstallRefusedException()))
                                        }
                                    }
                                } else {
                                    finish(SelfInstallResult.Cancelled)
                                }
                            }

                            PackageInstaller.STATUS_FAILURE_CONFLICT -> {
                                watchdogJob.cancel()
                                finish(
                                    SelfInstallResult.Conflict(
                                        message ?: "Package signature conflict with currently installed build."
                                    )
                                )
                            }

                            else -> {
                                watchdogJob.cancel()
                                finish(
                                    SelfInstallResult.Failure(
                                        message?.takeIf { it.isNotBlank() }
                                            ?: "Installation failed (status code $status)."
                                    )
                                )
                            }
                        }
                    }

                    val requestCode = nextRequestCode.incrementAndGet()
                    // Explicit non-exported BroadcastReceiver target satisfies Android 14+ FLAG_MUTABLE rule.
                    val statusIntent = Intent(appContext, AppUpdateInstallStatusReceiver::class.java).apply {
                        putExtra(EXTRA_SESSION_ID, sessionId)
                    }
                    val pendingIntent = PendingIntent.getBroadcast(
                        appContext,
                        requestCode,
                        statusIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                    )

                    cont.invokeOnCancellation {
                        watchdogJob.cancel()
                        activePendingConfirmationIntent = null
                        sessionResultListeners.remove(sessionId)
                        runCatching { installer.abandonSession(sessionId) }
                    }

                    try {
                        installer.openSession(sessionId).use { session ->
                            session.commit(pendingIntent.intentSender)
                        }
                    } catch (e: Exception) {
                        watchdogJob.cancel()
                        runCatching { installer.abandonSession(sessionId) }
                        finish(
                            SelfInstallResult.Failure(
                                e.message ?: "Unable to commit Android PackageInstaller session."
                            )
                        )
                    }
                }
            }
        } finally {
            activePendingConfirmationIntent = null
            sessionResultListeners.remove(sessionId)
            runCatching { installer.unregisterSessionCallback(acceptanceCallback) }
        }
    }
}

/**
 * Non-exported explicit [BroadcastReceiver] receiving Android [PackageInstaller] session commit
 * results for Mintlayer AIO self-updates.
 */
class AppUpdateInstallStatusReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        AppSelfUpdater.dispatchInstallStatusBroadcast(intent)
    }
}

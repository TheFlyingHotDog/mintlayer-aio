package com.example.util

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.example.BuildConfig
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

data class AppUpdateNotice(
    val latestVersionTag: String,
    val installedVersion: String,
    val releaseName: String = "",
    val summary: String = "",
    val releaseUrl: String = AppUpdateChecker.RELEASES_PAGE_FALLBACK_URL,
    val publishedAtIso: String? = null,
    val releaseNotes: String = "",
    val apkAssetName: String? = null,
    val apkDownloadUrl: String? = null,
    val apkSizeBytes: Long? = null,
    val apkSha256: String? = null,
    val checksumsUrl: String? = null
) {
    val canInstallInApp: Boolean
        get() = !apkDownloadUrl.isNullOrBlank() && !apkAssetName.isNullOrBlank()
}

sealed interface AppUpdateCheckOutcome {
    data class UpdateAvailable(val notice: AppUpdateNotice) : AppUpdateCheckOutcome
    data class UpToDate(val installedVersion: String, val checkedAtMs: Long) : AppUpdateCheckOutcome
    data class NetworkError(val reason: String, val cachedNotice: AppUpdateNotice? = null) : AppUpdateCheckOutcome
}

/**
 * Lightweight, fail-closed GitHub Releases update checker for Mintlayer AIO
 * (`TheFlyingHotDog/mintlayer-aio`).
 *
 * Security & privacy invariants:
 * - Queries only `https://api.github.com/repos/TheFlyingHotDog/mintlayer-aio/releases?per_page=8`
 *   over TLS with SSRF-hardened [SharedNetworkPool.publicOnlyDns], bounded response reads,
 *   no redirects, and NO `Origin` header.
 * - Ignores `draft == true`, `prerelease == true`, and tags carrying pre-release suffixes (`-rc1`, etc.).
 * - Strictly validates release URLs to `https://github.com/TheFlyingHotDog/mintlayer-aio/releases/...`
 *   and asset download URLs to `https://github.com/TheFlyingHotDog/mintlayer-aio/releases/download/...`.
 * - Never auto-downloads or auto-installs APKs silently without user initiation; in-app updates
 *   require explicit user confirmation, SHA-256 verification, and matching APK signing certificate.
 */
object AppUpdateChecker {
    const val GITHUB_REPO_SLUG = "TheFlyingHotDog/mintlayer-aio"
    const val RELEASES_API_URL =
        "https://api.github.com/repos/TheFlyingHotDog/mintlayer-aio/releases?per_page=8"
    const val RELEASES_PAGE_FALLBACK_URL =
        "https://github.com/TheFlyingHotDog/mintlayer-aio/releases"
    const val RELEASES_URL_PREFIX =
        "https://github.com/TheFlyingHotDog/mintlayer-aio/releases/"
    const val RELEASES_DOWNLOAD_URL_PREFIX =
        "https://github.com/TheFlyingHotDog/mintlayer-aio/releases/download/"
    val ALLOWED_ASSET_REDIRECT_HOSTS: Set<String> = setOf(
        "github.com",
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com",
        "github-releases.githubusercontent.com"
    )
    const val CHECK_THROTTLE_MS = 6L * 60L * 60L * 1000L // 6 hours
    val SUPPORTED_RELEASE_APK_ABIS: List<String> = listOf("arm64-v8a", "armeabi-v7a")
    private const val MAX_RESPONSE_BYTES = 256 * 1024
    private const val MAX_RELEASE_NOTES_CHARS = 8_000

    private const val PREFS_NAME = "mintlayer_aio_app_update_prefs"
    private const val KEY_LAST_CHECKED_MS = "last_checked_ms"
    private const val KEY_DISMISSED_TAG = "dismissed_tag"
    private const val KEY_NOTIFIED_TAG = "notified_tag"
    private const val KEY_CACHED_TAG = "cached_tag"
    private const val KEY_CACHED_INSTALLED = "cached_installed"
    private const val KEY_CACHED_NAME = "cached_name"
    private const val KEY_CACHED_SUMMARY = "cached_summary"
    private const val KEY_CACHED_URL = "cached_url"
    private const val KEY_CACHED_PUBLISHED = "cached_published"
    private const val KEY_CACHED_RELEASE_NOTES = "cached_release_notes"
    private const val KEY_CACHED_APK_NAME = "cached_apk_name"
    private const val KEY_CACHED_APK_URL = "cached_apk_url"
    private const val KEY_CACHED_APK_SIZE = "cached_apk_size"
    private const val KEY_CACHED_APK_SHA256 = "cached_apk_sha256"
    private const val KEY_CACHED_CHECKSUMS_URL = "cached_checksums_url"

    private val STRICT_STABLE_SEMVER_RE = Regex("^v?(\\d+)\\.(\\d+)\\.(\\d+)$", RegexOption.IGNORE_CASE)
    private val INSTALLED_SEMVER_PREFIX_RE = Regex("^v?(\\d+)\\.(\\d+)\\.(\\d+)(?:[-+].*)?$", RegexOption.IGNORE_CASE)
    private val MARKDOWN_PREFIX_RE = Regex("^[#*\\->`\\s]+")
    private val WHITESPACE_COLLAPSE_RE = Regex("\\s+")
    private val SHA256_HEX_RE = Regex("^[0-9a-fA-F]{64}$")
    private val SHA256_SUMS_LINE_RE = Regex("^([0-9a-fA-F]{64})\\s+\\*?(.+)$")

    private val updateHttpClient: OkHttpClient by lazy {
        SharedNetworkPool.baseHttpClient.newBuilder()
            .dns(SharedNetworkPool.publicOnlyDns)
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(8L, TimeUnit.SECONDS)
            .readTimeout(12L, TimeUnit.SECONDS)
            .writeTimeout(8L, TimeUnit.SECONDS)
            .build()
    }

    private data class SemverTriple(val major: Int, val minor: Int, val patch: Int) : Comparable<SemverTriple> {
        override fun compareTo(other: SemverTriple): Int {
            if (major != other.major) return major.compareTo(other.major)
            if (minor != other.minor) return minor.compareTo(other.minor)
            return patch.compareTo(other.patch)
        }
    }

    private data class SelectedReleaseAssets(
        val apkAssetName: String? = null,
        val apkDownloadUrl: String? = null,
        val apkSizeBytes: Long? = null,
        val apkSha256: String? = null,
        val checksumsUrl: String? = null
    )

    private fun parseStableRemoteSemver(raw: String?): SemverTriple? {
        val clean = raw?.trim().orEmpty()
        if (clean.isEmpty() || clean.contains('-')) return null
        val match = STRICT_STABLE_SEMVER_RE.matchEntire(clean) ?: return null
        val major = match.groupValues[1].toIntOrNull() ?: return null
        val minor = match.groupValues[2].toIntOrNull() ?: return null
        val patch = match.groupValues[3].toIntOrNull() ?: return null
        return SemverTriple(major, minor, patch)
    }

    private fun parseInstalledSemver(raw: String?): SemverTriple? {
        val clean = raw?.trim().orEmpty()
        if (clean.isEmpty()) return null
        val match = INSTALLED_SEMVER_PREFIX_RE.matchEntire(clean) ?: return null
        val major = match.groupValues[1].toIntOrNull() ?: return null
        val minor = match.groupValues[2].toIntOrNull() ?: return null
        val patch = match.groupValues[3].toIntOrNull() ?: return null
        return SemverTriple(major, minor, patch)
    }

    fun normalizeVersionTag(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        return if (trimmed.startsWith("v", ignoreCase = true)) {
            "v${trimmed.substring(1)}"
        } else {
            "v$trimmed"
        }
    }

    /**
     * Returns `true` iff [remoteTag] is a valid **stable** semver (`v?X.Y.Z`, with no pre-release
     * `-...` suffix) strictly newer than [currentVersion].
     */
    fun isRemoteVersionNewer(remoteTag: String, currentVersion: String): Boolean {
        val remote = parseStableRemoteSemver(remoteTag) ?: return false
        val current = parseInstalledSemver(currentVersion) ?: return false
        return remote > current
    }

    /**
     * Strictly constrains release links to `https://github.com/TheFlyingHotDog/mintlayer-aio/releases/...`.
     */
    fun sanitizeReleaseUrl(rawUrl: String?): String {
        val candidate = rawUrl?.trim().orEmpty()
        if (candidate.isEmpty() || candidate.any { it.isWhitespace() || it.code < 0x20 || it.code == 0x7F }) {
            return RELEASES_PAGE_FALLBACK_URL
        }
        val parsed = candidate.toHttpUrlOrNull() ?: return RELEASES_PAGE_FALLBACK_URL
        if (!parsed.isHttps || parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) {
            return RELEASES_PAGE_FALLBACK_URL
        }
        val canonical = parsed.toString()
        return if (canonical == RELEASES_PAGE_FALLBACK_URL || canonical.startsWith(RELEASES_URL_PREFIX)) {
            canonical
        } else {
            RELEASES_PAGE_FALLBACK_URL
        }
    }

    /**
     * Strictly constrains binary/checksum asset download URLs to
     * `https://github.com/TheFlyingHotDog/mintlayer-aio/releases/download/...`.
     */
    fun sanitizeReleaseDownloadUrl(rawUrl: String?): String? {
        val candidate = rawUrl?.trim().orEmpty()
        if (candidate.isEmpty() || candidate.any { it.isWhitespace() || it.code < 0x20 || it.code == 0x7F }) {
            return null
        }
        val parsed = candidate.toHttpUrlOrNull() ?: return null
        if (!parsed.isHttps || parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) {
            return null
        }
        val canonical = parsed.toString()
        return if (canonical.startsWith(RELEASES_DOWNLOAD_URL_PREFIX) && canonical.length > RELEASES_DOWNLOAD_URL_PREFIX.length) {
            canonical
        } else {
            null
        }
    }

    /**
     * Strictly validates redirect targets when downloading GitHub release assets so an open
     * redirect or cleartext downgrade can never leak requests to non-GitHub hosts.
     */
    fun isAllowedAssetRedirectUrl(rawUrl: String?): Boolean {
        val candidate = rawUrl?.trim().orEmpty()
        if (candidate.isEmpty() || candidate.any { it.isWhitespace() || it.code < 0x20 || it.code == 0x7F }) {
            return false
        }
        val parsed = candidate.toHttpUrlOrNull() ?: return false
        if (!parsed.isHttps || parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) {
            return false
        }
        val host = parsed.host.lowercase(Locale.ROOT)
        if (host !in ALLOWED_ASSET_REDIRECT_HOSTS) return false
        if (host == "github.com") {
            return parsed.toString().startsWith(RELEASES_DOWNLOAD_URL_PREFIX)
        }
        return true
    }

    /**
     * Normalizes an optional `"sha256:<hex>"` or raw 64-character hex digest into lowercase hex.
     */
    fun normalizeSha256Digest(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val withoutPrefix = if (trimmed.startsWith("sha256:", ignoreCase = true)) {
            trimmed.substring("sha256:".length).trim()
        } else {
            trimmed
        }
        return if (SHA256_HEX_RE.matches(withoutPrefix)) {
            withoutPrefix.lowercase(Locale.ROOT)
        } else {
            null
        }
    }

    /**
     * Parses a standard `SHA256SUMS.txt` file and returns the normalized 64-char lowercase hex
     * digest for [targetAssetName], or `null` if absent or malformed.
     */
    fun parseSha256SumsFile(content: String, targetAssetName: String): String? {
        val expectedFile = targetAssetName.trim().substringAfterLast('/')
        if (expectedFile.isEmpty()) return null
        var matchedDigest: String? = null
        for (rawLine in content.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            val match = SHA256_SUMS_LINE_RE.matchEntire(line) ?: continue
            val digest = match.groupValues[1].lowercase(Locale.ROOT)
            val fileToken = match.groupValues[2].trim()
                .removePrefix("*")
                .removePrefix("./")
                .substringAfterLast('/')
            if (fileToken == expectedFile) {
                if (matchedDigest != null && matchedDigest != digest) {
                    return null
                }
                matchedDigest = digest
            }
        }
        return matchedDigest
    }

    fun formatFileSize(bytes: Long?): String {
        val safe = bytes?.takeIf { it > 0L } ?: return ""
        return when {
            safe >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", safe / (1024.0 * 1024.0))
            safe >= 1024L -> String.format(Locale.US, "%.0f KB", safe / 1024.0)
            else -> "$safe B"
        }
    }

    private fun selectReleaseAssetsForAbi(
        assetsArray: JSONArray?,
        deviceAbi: String?
    ): SelectedReleaseAssets {
        if (assetsArray == null || assetsArray.length() == 0) return SelectedReleaseAssets()
        val cleanAbi = deviceAbi?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }
        var apkName: String? = null
        var apkUrl: String? = null
        var apkSize: Long? = null
        var apkSha256: String? = null
        var checksumsUrl: String? = null

        for (i in 0 until assetsArray.length()) {
            val asset = assetsArray.optJSONObject(i) ?: continue
            val name = asset.optCleanString("name")
            if (name.isEmpty()) continue
            val downloadUrl = sanitizeReleaseDownloadUrl(asset.optCleanString("browser_download_url"))
                ?: continue

            if (checksumsUrl == null && name.equals("SHA256SUMS.txt", ignoreCase = true)) {
                checksumsUrl = downloadUrl
                continue
            }

            if (apkUrl == null && cleanAbi != null) {
                val lowerName = name.lowercase(Locale.ROOT)
                if (lowerName.endsWith(".apk") && lowerName.contains("-$cleanAbi")) {
                    apkName = name
                    apkUrl = downloadUrl
                    apkSize = asset.optLong("size", -1L).takeIf { it > 0L }
                    apkSha256 = normalizeSha256Digest(asset.optCleanString("digest"))
                }
            }
        }

        return SelectedReleaseAssets(
            apkAssetName = apkName,
            apkDownloadUrl = apkUrl,
            apkSizeBytes = apkSize,
            apkSha256 = apkSha256,
            checksumsUrl = checksumsUrl
        )
    }

    private fun extractOneLineSummary(body: String, releaseName: String, tag: String): String {
        val fromBody = body
            .lineSequence()
            .map { it.replace(MARKDOWN_PREFIX_RE, "").replace("`", "").trim() }
            .firstOrNull { line ->
                line.length >= 12 &&
                    !line.startsWith("http://", ignoreCase = true) &&
                    !line.startsWith("https://", ignoreCase = true) &&
                    !line.startsWith("|")
            }
        val chosen = fromBody
            ?: releaseName.trim().takeIf {
                it.isNotEmpty() && !it.equals(tag, ignoreCase = true) && !it.equals(tag.removePrefix("v"), ignoreCase = true)
            }
            ?: ""
        return chosen.replace(WHITESPACE_COLLAPSE_RE, " ").trim().take(140)
    }

    /**
     * Parses a GitHub `/releases` JSON array (or single release object) and returns an [AppUpdateNotice]
     * for the highest stable non-draft, non-prerelease version strictly newer than [currentVersion].
     */
    fun parseLatestStableAppReleaseJson(
        jsonBody: String,
        currentVersion: String,
        deviceAbi: String? = resolveRecommendedApkAbi()
    ): AppUpdateNotice? {
        val trimmed = jsonBody.trim()
        if (trimmed.isEmpty()) return null
        val releases = when {
            trimmed.startsWith("[") -> runCatching { JSONArray(trimmed) }.getOrNull() ?: return null
            trimmed.startsWith("{") -> runCatching { JSONArray().put(JSONObject(trimmed)) }.getOrNull() ?: return null
            else -> return null
        }

        val installedNormalized = normalizeVersionTag(currentVersion).ifEmpty { currentVersion.trim() }
        var bestTriple: SemverTriple? = null
        var bestNotice: AppUpdateNotice? = null

        for (i in 0 until releases.length()) {
            val obj = releases.optJSONObject(i) ?: continue
            if (obj.optBoolean("draft", false)) continue
            if (obj.optBoolean("prerelease", false)) continue

            val rawTag = obj.optCleanString("tag_name")
            if (rawTag.isEmpty()) continue
            if (!isRemoteVersionNewer(rawTag, currentVersion)) continue

            val triple = parseStableRemoteSemver(rawTag) ?: continue
            if (bestTriple == null || triple > bestTriple) {
                val normalizedTag = normalizeVersionTag(rawTag)
                val name = obj.optCleanString("name")
                val body = obj.optCleanString("body")
                val htmlUrl = sanitizeReleaseUrl(obj.optCleanString("html_url"))
                val publishedAt = obj.optCleanString("published_at").ifEmpty { null }
                val assets = selectReleaseAssetsForAbi(obj.optJSONArray("assets"), deviceAbi)

                bestTriple = triple
                bestNotice = AppUpdateNotice(
                    latestVersionTag = normalizedTag,
                    installedVersion = installedNormalized,
                    releaseName = name.ifEmpty { "Mintlayer AIO $normalizedTag" },
                    summary = extractOneLineSummary(body, name, normalizedTag),
                    releaseUrl = htmlUrl,
                    publishedAtIso = publishedAt,
                    releaseNotes = body.trim().take(MAX_RELEASE_NOTES_CHARS),
                    apkAssetName = assets.apkAssetName,
                    apkDownloadUrl = assets.apkDownloadUrl,
                    apkSizeBytes = assets.apkSizeBytes,
                    apkSha256 = assets.apkSha256,
                    checksumsUrl = assets.checksumsUrl
                )
            }
        }
        return bestNotice
    }

    fun resolveInstalledVersionName(context: Context): String {
        val fromPm = runCatching {
            val pm = context.packageManager
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(context.packageName, 0)
            }
            info.versionName?.trim().orEmpty()
        }.getOrDefault("")
        return fromPm.ifEmpty { BuildConfig.VERSION_NAME.trim() }
    }

    /**
     * Resolves the highest-priority shipped Mintlayer AIO release APK ABI supported by this device
     * (`arm64-v8a` or `armeabi-v7a`), or `null` if none match.
     */
    fun resolveRecommendedApkAbi(
        supportedAbis: Array<String> = Build.SUPPORTED_ABIS ?: emptyArray()
    ): String? {
        for (rawAbi in supportedAbis) {
            val normalized = rawAbi.trim().lowercase(Locale.ROOT)
            val match = SUPPORTED_RELEASE_APK_ABIS.firstOrNull { it == normalized }
            if (match != null) return match
        }
        return null
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getLastCheckedAtMs(context: Context): Long =
        prefs(context).getLong(KEY_LAST_CHECKED_MS, 0L)

    fun isDismissed(context: Context, versionTag: String): Boolean {
        val normalized = normalizeVersionTag(versionTag)
        if (normalized.isEmpty()) return false
        val saved = prefs(context).getString(KEY_DISMISSED_TAG, null)?.trim().orEmpty()
        return saved.isNotEmpty() && saved.equals(normalized, ignoreCase = true)
    }

    fun dismissVersion(context: Context, versionTag: String) {
        val normalized = normalizeVersionTag(versionTag)
        if (normalized.isEmpty()) return
        prefs(context).edit()
            .putString(KEY_DISMISSED_TAG, normalized)
            .apply()
    }

    fun clearDismissed(context: Context) {
        prefs(context).edit()
            .remove(KEY_DISMISSED_TAG)
            .apply()
    }

    fun hasNotifiedVersion(context: Context, versionTag: String): Boolean {
        val normalized = normalizeVersionTag(versionTag)
        if (normalized.isEmpty()) return false
        val saved = prefs(context).getString(KEY_NOTIFIED_TAG, null)?.trim().orEmpty()
        return saved.isNotEmpty() && saved.equals(normalized, ignoreCase = true)
    }

    fun markVersionNotified(context: Context, versionTag: String) {
        val normalized = normalizeVersionTag(versionTag)
        if (normalized.isEmpty()) return
        prefs(context).edit()
            .putString(KEY_NOTIFIED_TAG, normalized)
            .apply()
    }

    fun loadCachedNotice(context: Context, ignoreDismissed: Boolean = false): AppUpdateNotice? {
        val p = prefs(context)
        val cachedTag = p.getString(KEY_CACHED_TAG, null)?.trim().orEmpty()
        if (cachedTag.isEmpty()) return null

        val installedRaw = resolveInstalledVersionName(context)
        if (!isRemoteVersionNewer(cachedTag, installedRaw)) {
            clearCachedNotice(context)
            return null
        }
        if (!ignoreDismissed && isDismissed(context, cachedTag)) {
            return null
        }

        val normalizedTag = normalizeVersionTag(cachedTag)
        val installedNormalized = normalizeVersionTag(installedRaw).ifEmpty { installedRaw }
        val apkName = p.getString(KEY_CACHED_APK_NAME, null)?.trim()?.ifEmpty { null }
        val apkUrl = sanitizeReleaseDownloadUrl(p.getString(KEY_CACHED_APK_URL, null))
        val apkSize = p.getLong(KEY_CACHED_APK_SIZE, -1L).takeIf { it > 0L }
        val apkSha256 = normalizeSha256Digest(p.getString(KEY_CACHED_APK_SHA256, null))
        val checksumsUrl = sanitizeReleaseDownloadUrl(p.getString(KEY_CACHED_CHECKSUMS_URL, null))

        return AppUpdateNotice(
            latestVersionTag = normalizedTag,
            installedVersion = installedNormalized,
            releaseName = p.getString(KEY_CACHED_NAME, null)?.trim().orEmpty()
                .ifEmpty { "Mintlayer AIO $normalizedTag" },
            summary = p.getString(KEY_CACHED_SUMMARY, null)?.trim().orEmpty(),
            releaseUrl = sanitizeReleaseUrl(p.getString(KEY_CACHED_URL, null)),
            publishedAtIso = p.getString(KEY_CACHED_PUBLISHED, null)?.trim()?.ifEmpty { null },
            releaseNotes = p.getString(KEY_CACHED_RELEASE_NOTES, null)?.trim().orEmpty(),
            apkAssetName = if (apkUrl != null) apkName else null,
            apkDownloadUrl = apkUrl,
            apkSizeBytes = if (apkUrl != null) apkSize else null,
            apkSha256 = if (apkUrl != null) apkSha256 else null,
            checksumsUrl = checksumsUrl
        )
    }

    private fun saveCachedNotice(context: Context, notice: AppUpdateNotice, checkedAtMs: Long) {
        prefs(context).edit()
            .putLong(KEY_LAST_CHECKED_MS, checkedAtMs)
            .putString(KEY_CACHED_TAG, notice.latestVersionTag)
            .putString(KEY_CACHED_INSTALLED, notice.installedVersion)
            .putString(KEY_CACHED_NAME, notice.releaseName)
            .putString(KEY_CACHED_SUMMARY, notice.summary)
            .putString(KEY_CACHED_URL, sanitizeReleaseUrl(notice.releaseUrl))
            .putString(KEY_CACHED_PUBLISHED, notice.publishedAtIso.orEmpty())
            .putString(KEY_CACHED_RELEASE_NOTES, notice.releaseNotes.take(MAX_RELEASE_NOTES_CHARS))
            .putString(KEY_CACHED_APK_NAME, notice.apkAssetName.orEmpty())
            .putString(KEY_CACHED_APK_URL, sanitizeReleaseDownloadUrl(notice.apkDownloadUrl).orEmpty())
            .putLong(KEY_CACHED_APK_SIZE, notice.apkSizeBytes ?: -1L)
            .putString(KEY_CACHED_APK_SHA256, normalizeSha256Digest(notice.apkSha256).orEmpty())
            .putString(KEY_CACHED_CHECKSUMS_URL, sanitizeReleaseDownloadUrl(notice.checksumsUrl).orEmpty())
            .apply()
    }

    private fun clearCachedNotice(context: Context, checkedAtMs: Long? = null) {
        val editor = prefs(context).edit()
            .remove(KEY_CACHED_TAG)
            .remove(KEY_CACHED_INSTALLED)
            .remove(KEY_CACHED_NAME)
            .remove(KEY_CACHED_SUMMARY)
            .remove(KEY_CACHED_URL)
            .remove(KEY_CACHED_PUBLISHED)
            .remove(KEY_CACHED_RELEASE_NOTES)
            .remove(KEY_CACHED_APK_NAME)
            .remove(KEY_CACHED_APK_URL)
            .remove(KEY_CACHED_APK_SIZE)
            .remove(KEY_CACHED_APK_SHA256)
            .remove(KEY_CACHED_CHECKSUMS_URL)
        if (checkedAtMs != null) {
            editor.putLong(KEY_LAST_CHECKED_MS, checkedAtMs)
        }
        editor.apply()
    }

    /**
     * Checks GitHub Releases for a newer stable version of Mintlayer AIO and distinguishes
     * [AppUpdateCheckOutcome.UpdateAvailable], [AppUpdateCheckOutcome.UpToDate], and
     * [AppUpdateCheckOutcome.NetworkError].
     * Throttled to once per [CHECK_THROTTLE_MS] (6 hours) unless [force] is `true`.
     */
    suspend fun checkForUpdateDetailed(
        context: Context,
        force: Boolean = false,
        ignoreDismissed: Boolean = false,
        httpClient: OkHttpClient? = null,
        nowMs: Long = System.currentTimeMillis(),
        deviceAbi: String? = resolveRecommendedApkAbi()
    ): AppUpdateCheckOutcome {
        val appContext = context.applicationContext
        val p = prefs(appContext)
        val lastCheckedMs = p.getLong(KEY_LAST_CHECKED_MS, 0L)
        val installedVersion = resolveInstalledVersionName(appContext)
        val installedNormalized = normalizeVersionTag(installedVersion).ifEmpty { installedVersion }

        if (!force && lastCheckedMs > 0L && (nowMs - lastCheckedMs) in 0L until CHECK_THROTTLE_MS) {
            val cached = loadCachedNotice(appContext, ignoreDismissed = ignoreDismissed)
            return if (cached != null) {
                AppUpdateCheckOutcome.UpdateAvailable(cached)
            } else {
                AppUpdateCheckOutcome.UpToDate(installedNormalized, lastCheckedMs)
            }
        }

        val client = httpClient ?: updateHttpClient

        return withContext(Dispatchers.IO) {
            try {
                val request = Request.Builder()
                    .url(RELEASES_API_URL)
                    .header("Accept", "application/vnd.github+json")
                    .header("User-Agent", "Mintlayer-AIO-Android/${installedVersion.ifEmpty { "2.1.21" }}")
                    .get()
                    .build()

                client.newCall(request).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        if (resp.code == 403 || resp.code == 429) {
                            p.edit().putLong(KEY_LAST_CHECKED_MS, nowMs).apply()
                        }
                        return@withContext AppUpdateCheckOutcome.NetworkError(
                            reason = "GitHub Releases returned HTTP ${resp.code}.",
                            cachedNotice = loadCachedNotice(appContext, ignoreDismissed = ignoreDismissed)
                        )
                    }
                    val body = resp.body.readBoundedUtf8(MAX_RESPONSE_BYTES).orEmpty()
                    val parsed = parseLatestStableAppReleaseJson(
                        jsonBody = body,
                        currentVersion = installedVersion,
                        deviceAbi = deviceAbi
                    )
                    if (parsed != null) {
                        saveCachedNotice(appContext, parsed, nowMs)
                        if (!ignoreDismissed && isDismissed(appContext, parsed.latestVersionTag)) {
                            AppUpdateCheckOutcome.UpToDate(installedNormalized, nowMs)
                        } else {
                            AppUpdateCheckOutcome.UpdateAvailable(parsed)
                        }
                    } else {
                        clearCachedNotice(appContext, checkedAtMs = nowMs)
                        AppUpdateCheckOutcome.UpToDate(installedNormalized, nowMs)
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                AppUpdateCheckOutcome.NetworkError(
                    reason = e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName,
                    cachedNotice = loadCachedNotice(appContext, ignoreDismissed = ignoreDismissed)
                )
            }
        }
    }

    /**
     * Checks GitHub Releases for a newer stable version of Mintlayer AIO.
     * Throttled to once per [CHECK_THROTTLE_MS] (6 hours) unless [force] is `true`.
     * Returns `null` when up to date, offline without cache, or the newest release tag is dismissed.
     */
    suspend fun checkForUpdate(
        context: Context,
        force: Boolean = false,
        ignoreDismissed: Boolean = false,
        httpClient: OkHttpClient? = null,
        nowMs: Long = System.currentTimeMillis(),
        deviceAbi: String? = resolveRecommendedApkAbi()
    ): AppUpdateNotice? {
        return when (
            val outcome = checkForUpdateDetailed(
                context = context,
                force = force,
                ignoreDismissed = ignoreDismissed,
                httpClient = httpClient,
                nowMs = nowMs,
                deviceAbi = deviceAbi
            )
        ) {
            is AppUpdateCheckOutcome.UpdateAvailable -> outcome.notice
            is AppUpdateCheckOutcome.NetworkError -> outcome.cachedNotice
            is AppUpdateCheckOutcome.UpToDate -> null
        }
    }
}

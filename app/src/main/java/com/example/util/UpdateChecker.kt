package com.example.util

import com.example.BuildConfig
import com.example.model.AppUpdateInfo
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Checks GitHub Releases at https://github.com/Gol-pesar/PVPN/releases for newer versions.
 */
object UpdateChecker {
    const val RELEASES_PAGE_URL = "https://github.com/Gol-pesar/PVPN/releases"
    private const val LATEST_RELEASE_API = "https://api.github.com/repos/Gol-pesar/PVPN/releases/latest"
    private const val RELEASES_LIST_API = "https://api.github.com/repos/Gol-pesar/PVPN/releases?per_page=1"

    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    fun checkForUpdate(
        currentVersionName: String = BuildConfig.VERSION_NAME,
        currentVersionCode: Int = BuildConfig.VERSION_CODE
    ): Result<AppUpdateInfo?> {
        return try {
            val releaseObj = fetchLatestReleaseJson()
                ?: return Result.success(null)

            val tagName = releaseObj.optString("tag_name").trim()
            val releaseName = releaseObj.optString("name").trim().ifEmpty { tagName }
            val htmlUrl = releaseObj.optString("html_url").trim().ifEmpty { RELEASES_PAGE_URL }
            val body = releaseObj.optString("body").trim()

            if (tagName.isEmpty()) return Result.success(null)

            var apkUrl: String? = null
            val assets = releaseObj.optJSONArray("assets")
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val asset = assets.optJSONObject(i) ?: continue
                    val name = asset.optString("name")
                    val dl = asset.optString("browser_download_url")
                    if (name.endsWith(".apk", ignoreCase = true) && dl.isNotBlank()) {
                        apkUrl = dl
                        break
                    }
                }
            }

            if (isRemoteNewer(tagName, currentVersionName, currentVersionCode)) {
                Result.success(
                    AppUpdateInfo(
                        latestVersion = releaseName.ifEmpty { tagName },
                        tagName = tagName,
                        releaseNotes = body,
                        releaseUrl = htmlUrl,
                        apkDownloadUrl = apkUrl
                    )
                )
            } else {
                Result.success(null)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun fetchLatestReleaseJson(): JSONObject? {
        val latestReq = Request.Builder()
            .url(LATEST_RELEASE_API)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "PNG-Android/${BuildConfig.VERSION_NAME}")
            .get()
            .build()

        httpClient.newCall(latestReq).execute().use { resp ->
            if (resp.isSuccessful) {
                val raw = resp.body?.string()?.trim().orEmpty()
                if (raw.startsWith("{")) return JSONObject(raw)
            }
        }

        // Fallback to first entry in releases list (handles prereleases / non-latest tags)
        val listReq = Request.Builder()
            .url(RELEASES_LIST_API)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "PNG-Android/${BuildConfig.VERSION_NAME}")
            .get()
            .build()

        httpClient.newCall(listReq).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val raw = resp.body?.string()?.trim().orEmpty()
            if (raw.startsWith("[")) {
                val arr = JSONArray(raw)
                if (arr.length() > 0) return arr.optJSONObject(0)
            }
        }
        return null
    }

    /**
     * Compares GitHub release tag (e.g. "v1.1.12", "1.2.0", "debug-apk-build-14-1")
     * against the installed versionName and versionCode.
     */
    fun isRemoteNewer(
        remoteTag: String,
        localVersionName: String,
        localVersionCode: Int
    ): Boolean {
        val cleanRemote = remoteTag.trim().removePrefix("v").removePrefix("V")
        val cleanLocal = localVersionName.trim().removePrefix("v").removePrefix("V")

        if (cleanRemote.equals(cleanLocal, ignoreCase = true)) return false

        val semverRegex = Regex("^(\\d+)(?:\\.(\\d+))?(?:\\.(\\d+))?(?:\\.(\\d+))?")
        val remoteSemver = semverRegex.find(cleanRemote)
        val localSemver = semverRegex.find(cleanLocal)

        if (remoteSemver != null && localSemver != null) {
            for (g in 1..4) {
                val r = remoteSemver.groupValues[g].toIntOrNull() ?: 0
                val l = localSemver.groupValues[g].toIntOrNull() ?: 0
                if (r != l) return r > l
            }
            return false
        }

        // Handle CI build tags like "debug-apk-build-24-1"
        val buildNumMatch = Regex("build[-_]?(\\d+)", RegexOption.IGNORE_CASE).find(cleanRemote)
        if (buildNumMatch != null) {
            val remoteBuild = buildNumMatch.groupValues[1].toIntOrNull() ?: return false
            val localBuild = if (localVersionCode >= 100) localVersionCode - 100 else localVersionCode
            return remoteBuild > localBuild
        }

        return false
    }
}

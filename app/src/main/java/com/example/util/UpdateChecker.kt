package com.example.util

import com.example.BuildConfig
import com.example.model.AppUpdateInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object UpdateChecker {
    const val RELEASES_PAGE_URL = "https://github.com/Gol-pesar/PVPN/releases"
    private const val LATEST_API = "https://api.github.com/repos/Gol-pesar/PVPN/releases/latest"
    private const val LIST_API = "https://api.github.com/repos/Gol-pesar/PVPN/releases?per_page=1"

    suspend fun checkForUpdate(
        currentVersionName: String = BuildConfig.VERSION_NAME,
        currentVersionCode: Int = BuildConfig.VERSION_CODE
    ): Result<AppUpdateInfo?> = withContext(Dispatchers.IO) {
        runCatching {
            val json = fetchReleaseJson(LATEST_API) ?: fetchFirstReleaseFromList()
                ?: return@runCatching null
            val tag = json.optString("tag_name").trim()
            if (tag.isEmpty()) return@runCatching null
            if (!isRemoteNewer(tag, currentVersionName, currentVersionCode)) {
                return@runCatching null
            }
            var apkUrl: String? = null
            val assets = json.optJSONArray("assets")
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val a = assets.optJSONObject(i) ?: continue
                    val name = a.optString("name")
                    val dl = a.optString("browser_download_url")
                    if (name.endsWith(".apk", ignoreCase = true) && dl.startsWith("https://")) {
                        apkUrl = dl
                        break
                    }
                }
            }
            AppUpdateInfo(
                tagName = tag,
                title = json.optString("name").trim().ifEmpty { "PNG $tag" },
                notes = json.optString("body").trim(),
                releaseUrl = json.optString("html_url").trim().ifEmpty { RELEASES_PAGE_URL },
                apkDownloadUrl = apkUrl
            )
        }
    }

    internal fun isRemoteNewer(remoteTag: String, localVersionName: String, localVersionCode: Int): Boolean {
        val remoteParts = extractNumbers(remoteTag)
        val localParts = extractNumbers(localVersionName)
        if (remoteTag.startsWith("debug-apk-build-", ignoreCase = true) && remoteParts.isNotEmpty()) {
            val runNum = remoteParts[0]
            val localRun = (localVersionCode - 100).coerceAtLeast(0)
            return runNum > localRun
        }
        val maxLen = maxOf(remoteParts.size, localParts.size)
        for (i in 0 until maxLen) {
            val r = remoteParts.getOrElse(i) { 0 }
            val l = localParts.getOrElse(i) { 0 }
            if (r != l) return r > l
        }
        return false
    }

    private fun extractNumbers(raw: String): List<Int> =
        Regex("\\d+").findAll(raw).mapNotNull { it.value.toIntOrNull() }.toList()

    private fun fetchReleaseJson(endpoint: String): JSONObject? {
        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8_000
            readTimeout = 8_000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "PNG-VPN-Android/${BuildConfig.VERSION_NAME}")
        }
        return try {
            if (conn.responseCode in 200..299) {
                JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            } else null
        } finally {
            conn.disconnect()
        }
    }

    private fun fetchFirstReleaseFromList(): JSONObject? {
        val conn = (URL(LIST_API).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8_000
            readTimeout = 8_000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "PNG-VPN-Android/${BuildConfig.VERSION_NAME}")
        }
        return try {
            if (conn.responseCode in 200..299) {
                val arr = JSONArray(conn.inputStream.bufferedReader().use { it.readText() })
                if (arr.length() > 0) arr.optJSONObject(0) else null
            } else null
        } finally {
            conn.disconnect()
        }
    }
}

package com.example.model

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * Codec for AMIR protocol URIs:
 * amir://<uuid>?<workerUrl>&<cleanIp>#<profileName>
 */
object AmirConfigCodec {
    const val SCHEME = "amir://"

    fun encode(profile: VpnProfile): String {
        val uuid = profile.uuid.trim()
        val workerUrl = normalizeWorkerUrl(profile.workerUrl, profile.workerHost)
        val cleanIp = if (profile.useCleanIp) profile.cleanIp.trim() else ""
        val encodedName = URLEncoder.encode(profile.name.trim().ifEmpty { "PalaNG" }, "UTF-8")
            .replace("+", "%20")
        return "$SCHEME$uuid?$workerUrl&$cleanIp#$encodedName"
    }

    fun decode(rawInput: String): Result<VpnProfile> {
        val line = rawInput.trim()
        if (!line.startsWith(SCHEME, ignoreCase = true)) {
            return Result.failure(IllegalArgumentException("Invalid AMIR link (must start with amir://)"))
        }
        val body = line.substring(SCHEME.length)
        val hashIdx = body.lastIndexOf('#')
        val mainPart = if (hashIdx >= 0) body.substring(0, hashIdx) else body
        val rawName = if (hashIdx >= 0) body.substring(hashIdx + 1) else ""
        val profileName = runCatching {
            URLDecoder.decode(rawName.replace("+", "%2B"), "UTF-8")
        }.getOrDefault(rawName).trim().ifEmpty { "AMIR Config" }

        val qIdx = mainPart.indexOf('?')
        if (qIdx <= 0) {
            return Result.failure(IllegalArgumentException("Missing '?' separator after UUID"))
        }
        val uuid = mainPart.substring(0, qIdx).trim()
        if (uuid.isEmpty()) {
            return Result.failure(IllegalArgumentException("UUID cannot be empty"))
        }

        val queryPart = mainPart.substring(qIdx + 1).trim()
        val ampIdx = queryPart.indexOf('&')
        val rawWorker = (if (ampIdx >= 0) queryPart.substring(0, ampIdx) else queryPart).trim()
        val cleanIp = (if (ampIdx >= 0) queryPart.substring(ampIdx + 1) else "").trim()
        if (rawWorker.isEmpty()) {
            return Result.failure(IllegalArgumentException("Worker URL cannot be empty"))
        }

        val workerUrl = normalizeWorkerUrl(rawWorker, "")
        val workerHost = extractHost(workerUrl)
        if (workerHost.isEmpty()) {
            return Result.failure(IllegalArgumentException("Could not parse Worker host"))
        }

        return Result.success(
            VpnProfile(
                name = profileName,
                uuid = uuid,
                workerHost = workerHost,
                workerUrl = workerUrl,
                cleanIp = cleanIp,
                useCleanIp = cleanIp.isNotEmpty()
            )
        )
    }

    fun decodeMany(text: String): List<VpnProfile> {
        return text.lineSequence()
            .map { it.trim() }
            .filter { it.startsWith(SCHEME, ignoreCase = true) }
            .mapNotNull { decode(it).getOrNull() }
            .toList()
    }

    fun normalizeWorkerUrl(rawUrl: String, fallbackHost: String): String {
        val trimmed = rawUrl.trim()
        if (trimmed.startsWith("wss://", true) ||
            trimmed.startsWith("ws://", true) ||
            trimmed.startsWith("https://", true) ||
            trimmed.startsWith("http://", true)
        ) {
            return trimmed
        }
        val host = trimmed.ifEmpty { fallbackHost.trim() }
        return if (host.contains('/')) "wss://$host" else "wss://$host/"
    }

    fun extractHost(rawUrl: String): String {
        val normalized = normalizeWorkerUrl(rawUrl, "")
        return runCatching {
            URI(normalized).host.orEmpty().trim()
        }.getOrDefault("").ifEmpty {
            normalized
                .removePrefix("wss://")
                .removePrefix("ws://")
                .removePrefix("https://")
                .removePrefix("http://")
                .substringBefore('/')
                .substringBefore(':')
                .trim()
        }
    }
}

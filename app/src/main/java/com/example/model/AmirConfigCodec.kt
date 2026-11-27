package com.example.model

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.UUID

/**
 * Encoder and parser for the AMIR protocol URI format:
 *   amir://Uuid?workerurl&cleanip#profilename
 */
object AmirConfigCodec {
    const val SCHEME = "amir://"

    fun encode(profile: VpnProfile): String {
        val uuid = profile.uuid.trim()
        val workerUrl = normalizeWorkerUrl(profile.workerUrl, profile.workerHost)
        val cleanIp = if (profile.useCleanIp) profile.cleanIp.trim() else ""
        val encodedName = URLEncoder.encode(profile.name.trim().ifEmpty { "AMIR Profile" }, "UTF-8")
            .replace("+", "%20")
        return "$SCHEME$uuid?$workerUrl&$cleanIp#$encodedName"
    }

    fun decode(rawInput: String): Result<VpnProfile> {
        val trimmed = rawInput.trim()
        if (!trimmed.startsWith(SCHEME, ignoreCase = true)) {
            return Result.failure(IllegalArgumentException("Invalid AMIR link: must start with $SCHEME"))
        }

        val withoutScheme = trimmed.substring(SCHEME.length)
        val hashIndex = withoutScheme.indexOf('#')
        val mainPart = if (hashIndex >= 0) withoutScheme.substring(0, hashIndex) else withoutScheme
        val rawFragment = if (hashIndex >= 0) withoutScheme.substring(hashIndex + 1) else ""

        val queryIndex = mainPart.indexOf('?')
        if (queryIndex <= 0) {
            return Result.failure(IllegalArgumentException("Invalid AMIR link: missing '?' separating UUID and worker URL"))
        }

        val uuid = mainPart.substring(0, queryIndex).trim()
        if (uuid.isEmpty()) {
            return Result.failure(IllegalArgumentException("Invalid AMIR link: UUID is empty"))
        }

        val queryPart = mainPart.substring(queryIndex + 1).trim()
        if (queryPart.isEmpty()) {
            return Result.failure(IllegalArgumentException("Invalid AMIR link: worker URL is empty"))
        }

        val ampIndex = queryPart.indexOf('&')
        val rawWorkerPart = (if (ampIndex >= 0) queryPart.substring(0, ampIndex) else queryPart)
            .trim()
            .removePrefix("workerurl=")
            .removePrefix("url=")
            .let { safeUrlDecode(it) }
            .trim()

        val rawCleanIpPart = (if (ampIndex >= 0) queryPart.substring(ampIndex + 1) else "")
            .trim()
            .removePrefix("cleanip=")
            .removePrefix("ip=")
            .let { safeUrlDecode(it) }
            .trim()

        if (rawWorkerPart.isEmpty()) {
            return Result.failure(IllegalArgumentException("Invalid AMIR link: worker URL is empty"))
        }

        val normalizedUrl = normalizeWorkerUrl(rawWorkerPart, "")
        val extractedHost = extractHost(normalizedUrl)
            ?: return Result.failure(IllegalArgumentException("Invalid worker URL: $rawWorkerPart"))

        val profileName = safeUrlDecode(rawFragment).trim().ifEmpty {
            "AMIR (${extractedHost.substringBefore('.')})"
        }

        return Result.success(
            VpnProfile(
                id = "amir-${UUID.randomUUID().toString().take(8)}",
                name = profileName,
                uuid = uuid,
                workerHost = extractedHost,
                workerUrl = normalizedUrl,
                cleanIp = rawCleanIpPart,
                useCleanIp = rawCleanIpPart.isNotEmpty(),
                subprotocol = VpnProfile.DEFAULT_SUBPROTO,
                socksPort = VpnProfile.DEFAULT_SOCKS_PORT,
                dnsServer = VpnProfile.DEFAULT_DNS_SERVER
            )
        )
    }

    fun decodeMany(rawText: String): List<VpnProfile> {
        val regex = Regex("amir://\\S+", RegexOption.IGNORE_CASE)
        val matches = regex.findAll(rawText).map { it.value }.toList()
        if (matches.isEmpty()) {
            return decode(rawText).getOrNull()?.let { listOf(it) } ?: emptyList()
        }
        return matches.mapNotNull { decode(it).getOrNull() }
    }

    private fun normalizeWorkerUrl(rawUrl: String, fallbackHost: String): String {
        val trimmed = rawUrl.trim()
        if (trimmed.startsWith("wss://", ignoreCase = true) ||
            trimmed.startsWith("ws://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true) ||
            trimmed.startsWith("http://", ignoreCase = true)
        ) {
            return trimmed
        }
        val host = trimmed.ifEmpty { fallbackHost.trim() }
        return "wss://$host/"
    }

    private fun extractHost(url: String): String? {
        return try {
            val uri = URI(url)
            uri.host?.takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }
    }

    private fun safeUrlDecode(input: String): String {
        if (input.isEmpty()) return ""
        return try {
            URLDecoder.decode(input, "UTF-8")
        } catch (_: Exception) {
            input
        }
    }
}

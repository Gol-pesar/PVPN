package com.example.model

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * Codec for AMIR, AMIR2, AMIR2.1, and AMIR4 protocol URIs:
 * - AMIR:    amir://<uuid>?<workerUrl>&<cleanIp>#<profileName>
 * - AMIR2:   amir2://<secret>?<workerUrl>&<cleanIp>&proxy=<proxyIp>&domain=<proxyDomain>#<profileName>
 * - AMIR2.1: amir2.1://<secret>?<workerUrl>&<cleanIp>&proxy=<proxyIp>&domain=<proxyDomain>#<profileName>
 * - AMIR4:   amir4://<secret>?<workerUrl>&<cleanIp>&proxy=<proxyIp>&domain=<proxyDomain>#<profileName>
 */
object AmirConfigCodec {
    const val SCHEME = "amir://"
    const val SCHEME_V2 = "amir2://"
    const val SCHEME_V2_1 = "amir2.1://"
    const val SCHEME_V4 = "amir4://"
    private const val SCHEME_V2_1_ALIAS = "amir21://"

    fun encode(profile: VpnProfile): String {
        val secret = profile.uuid.trim()
        val workerUrl = normalizeWorkerUrl(profile.workerUrl, profile.workerHost)
        val cleanIp = if (profile.useCleanIp) profile.cleanIp.trim() else ""
        val encodedName = URLEncoder.encode(profile.name.trim().ifEmpty { "PalaNG" }, "UTF-8")
            .replace("+", "%20")
        return if (profile.protocol.isV2Family) {
            val scheme = when (profile.protocol) {
                AmirProtocolType.AMIR4 -> SCHEME_V4
                AmirProtocolType.AMIR2_1 -> SCHEME_V2_1
                else -> SCHEME_V2
            }
            val extra = buildString {
                if (profile.proxyIp.trim().isNotEmpty()) {
                    append("&proxy=").append(URLEncoder.encode(profile.proxyIp.trim(), "UTF-8"))
                }
                val dom = profile.proxyDomain.trim()
                if (dom.isNotEmpty() && dom != VpnProfile.DEFAULT_PROXY_DOMAIN) {
                    append("&domain=").append(URLEncoder.encode(dom, "UTF-8"))
                }
                val extraHosts = profile.allWorkerHosts.drop(1)
                if (extraHosts.isNotEmpty()) {
                    val encodedWorkers = extraHosts.joinToString(",") { URLEncoder.encode(it, "UTF-8") }
                    append("&workers=").append(encodedWorkers)
                }
            }
            "$scheme$secret?$workerUrl&$cleanIp$extra#$encodedName"
        } else {
            val extraHosts = profile.allWorkerHosts.drop(1)
            val workersSuffix = if (extraHosts.isNotEmpty()) {
                "&workers=" + extraHosts.joinToString(",") { URLEncoder.encode(it, "UTF-8") }
            } else {
                ""
            }
            "$SCHEME$secret?$workerUrl&$cleanIp$workersSuffix#$encodedName"
        }
    }

    fun decode(rawInput: String): Result<VpnProfile> {
        val line = rawInput.trim()
        val (protocol, schemeLen) = when {
            line.startsWith(SCHEME_V4, ignoreCase = true) -> AmirProtocolType.AMIR4 to SCHEME_V4.length
            line.startsWith(SCHEME_V2_1, ignoreCase = true) -> AmirProtocolType.AMIR2_1 to SCHEME_V2_1.length
            line.startsWith(SCHEME_V2_1_ALIAS, ignoreCase = true) -> AmirProtocolType.AMIR2_1 to SCHEME_V2_1_ALIAS.length
            line.startsWith(SCHEME_V2, ignoreCase = true) -> AmirProtocolType.AMIR2 to SCHEME_V2.length
            line.startsWith(SCHEME, ignoreCase = true) -> AmirProtocolType.AMIR to SCHEME.length
            else -> return Result.failure(
                IllegalArgumentException("Invalid link (must start with amir://, amir2://, amir2.1://, or amir4://)")
            )
        }
        val body = line.substring(schemeLen)
        val hashIdx = body.lastIndexOf('#')
        val mainPart = if (hashIdx >= 0) body.substring(0, hashIdx) else body
        val rawName = if (hashIdx >= 0) body.substring(hashIdx + 1) else ""
        val profileName = runCatching {
            URLDecoder.decode(rawName.replace("+", "%2B"), "UTF-8")
        }.getOrDefault(rawName).trim().ifEmpty { "${protocol.displayName} Config" }

        val qIdx = mainPart.indexOf('?')
        if (qIdx <= 0) {
            return Result.failure(IllegalArgumentException("Missing '?' separator after secret/UUID"))
        }
        val uuid = mainPart.substring(0, qIdx).trim()
        if (uuid.isEmpty()) {
            return Result.failure(IllegalArgumentException("UUID/Secret cannot be empty"))
        }

        val queryPart = mainPart.substring(qIdx + 1).trim()
        val segments = queryPart.split('&')
        val rawWorker = segments.firstOrNull().orEmpty().trim()
        if (rawWorker.isEmpty()) {
            return Result.failure(IllegalArgumentException("Worker URL cannot be empty"))
        }

        var cleanIp = ""
        var proxyIp = ""
        var proxyDomain = VpnProfile.DEFAULT_PROXY_DOMAIN
        var nat64Prefix = ""
        var parsedProto = protocol
        val parsedExtraWorkers = ArrayList<String>()

        for (i in 1 until segments.size) {
            val seg = segments[i].trim()
            if (seg.isEmpty()) continue
            val eqIdx = seg.indexOf('=')
            if (eqIdx > 0) {
                val key = seg.substring(0, eqIdx).trim().lowercase()
                val rawVal = seg.substring(eqIdx + 1).trim()
                val decodedVal = runCatching {
                    URLDecoder.decode(rawVal.replace("+", "%2B"), "UTF-8")
                }.getOrDefault(rawVal).trim()
                when (key) {
                    "proxy", "proxyip", "proxy_ip" -> proxyIp = decodedVal
                    "domain", "proxydomain", "proxy_domain" -> if (decodedVal.isNotEmpty()) proxyDomain = decodedVal
                    "nat64", "nat64prefix", "nat64_prefix" -> nat64Prefix = decodedVal
                    "proto", "protocol" -> parsedProto = AmirProtocolType.fromId(decodedVal)
                    "cleanip", "clean_ip" -> cleanIp = decodedVal
                    "workers", "worker_hosts", "hosts" -> {
                        decodedVal.split(',', ';', '|', '\n', '\r', ' ')
                            .map { extractHost(it).ifEmpty { it.trim() } }
                            .filter { it.isNotEmpty() }
                            .forEach { parsedExtraWorkers.add(it) }
                    }
                }
            } else if (i == 1) {
                cleanIp = seg
            }
        }

        val workerUrl = normalizeWorkerUrl(rawWorker, "")
        val workerHost = extractHost(workerUrl)
        if (workerHost.isEmpty()) {
            return Result.failure(IllegalArgumentException("Could not parse Worker host"))
        }

        val dedupExtraWorkers = buildList {
            val seen = HashSet<String>()
            seen.add(workerHost.lowercase())
            for (h in parsedExtraWorkers) {
                if (seen.add(h.lowercase())) add(h)
            }
        }

        return Result.success(
            VpnProfile(
                name = profileName,
                uuid = uuid,
                workerHost = workerHost,
                workerUrl = workerUrl,
                cleanIp = cleanIp,
                useCleanIp = cleanIp.isNotEmpty(),
                protocol = parsedProto,
                proxyIp = proxyIp,
                proxyDomain = proxyDomain,
                nat64Prefix = nat64Prefix,
                workerHosts = dedupExtraWorkers
            )
        )
    }

    fun decodeMany(text: String): List<VpnProfile> {
        return text.lineSequence()
            .map { it.trim() }
            .filter {
                it.startsWith(SCHEME, ignoreCase = true) ||
                    it.startsWith(SCHEME_V2, ignoreCase = true) ||
                    it.startsWith(SCHEME_V2_1, ignoreCase = true) ||
                    it.startsWith(SCHEME_V2_1_ALIAS, ignoreCase = true) ||
                    it.startsWith(SCHEME_V4, ignoreCase = true)
            }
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

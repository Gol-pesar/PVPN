package com.example.vpn

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

enum class DeployPreset(val id: String) {
    AMIR1("AMIR1"),
    AMIR2("AMIR2"),
    AMIR2_1("AMIR2.1"),
    AMIR4("AMIR4"),
    CUSTOM("CUSTOM");

    val usesAmir2Worker: Boolean
        get() = this == AMIR2 || this == AMIR2_1 || this == AMIR4

    val supportsWorkerNat64: Boolean
        get() = this == AMIR2_1 || this == AMIR4

    val deploysWorkerCluster: Boolean
        get() = this == AMIR4

    val workerDeployCount: Int
        get() = if (deploysWorkerCluster) CloudflareDeployer.AMIR4_CLUSTER_SIZE else 1
}

data class AzureRegion(
    val code: String,
    val nameFa: String,
    val nameEn: String
)

data class CfAccount(
    val id: String,
    val name: String
)

data class VerifiedAccount(
    val accountId: String,
    val accountName: String,
    val tokenStatus: String,
    val accounts: List<CfAccount> = emptyList()
)

enum class DeployStage {
    VERIFYING_TOKEN,
    FETCHING_SCRIPT,
    PREPARING_SUBDOMAIN,
    DEPLOYING_WORKER,
    ENABLING_SUBDOMAIN
}

data class DeployResult(
    val preset: DeployPreset,
    val workerName: String,
    val workerUrl: String,
    val accountId: String,
    val placement: String,
    val authValue: String,
    val configKey: String,
    val nat64Prefix: String = "",
    val workerNames: List<String> = listOf(workerName),
    val workerHosts: List<String> = emptyList()
) {
    val isCluster: Boolean
        get() = workerHosts.size > 1
}

data class PatchedWorkerScript(
    val code: String,
    val envBindings: Map<String, String> = emptyMap()
)

object CloudflareDeployer {
    const val CF_API = "https://api.cloudflare.com/client/v4"

    const val CF_TOKEN_URL =
        "https://dash.cloudflare.com/profile/api-tokens?permissionGroupKeys=" +
            "%5B%7B%22key%22%3A%22workers_scripts%22%2C%22type%22%3A%22edit%22%7D%2C" +
            "%7B%22key%22%3A%22workers_kv_storage%22%2C%22type%22%3A%22edit%22%7D%2C" +
            "%7B%22key%22%3A%22account_settings%22%2C%22type%22%3A%22read%22%7D%2C" +
            "%7B%22key%22%3A%22workers_subdomain%22%2C%22type%22%3A%22edit%22%7D%2C" +
            "%7B%22key%22%3A%22account_analytics%22%2C%22type%22%3A%22read%22%7D%2C" +
            "%7B%22key%22%3A%22user_details%22%2C%22type%22%3A%22read%22%7D%2C" +
            "%7B%22key%22%3A%22page%22%2C%22type%22%3A%22edit%22%7D%5D" +
            "&accountId=*&zoneId=all&name=PalaNG-Deployer-Token"

    const val CF_SIGNUP_URL = "https://dash.cloudflare.com/sign-up"

    const val DEFAULT_PROXY_IP = "140.82.34.205"
    const val DEFAULT_AZURE_REGION = "germanywestcentral"
    const val DEFAULT_WORKER_NAME = "my-worker"
    const val DEFAULT_AMIR2_SECRET = "1234"
    const val AMIR4_CLUSTER_SIZE = 10
    private const val CLUSTER_DEPLOY_CONCURRENCY = 4

    val PRESET_URLS: Map<DeployPreset, String> = mapOf(
        DeployPreset.AMIR1 to "https://github.com/Gol-pesar/AmirProtocol/blob/main/worker.js",
        DeployPreset.AMIR2 to "https://github.com/Gol-pesar/AMIR2/blob/main/worker.js",
        DeployPreset.AMIR2_1 to "https://github.com/Gol-pesar/AMIR2.1/blob/main/worker.js",
        DeployPreset.AMIR4 to "https://github.com/Gol-pesar/AMIR4/blob/main/worker.js"
    )

    val AZURE_REGIONS: List<AzureRegion> = listOf(
        AzureRegion("australiacentral", "استرالیا مرکزی (کانبرا)", "Australia Central (Canberra)"),
        AzureRegion("australiacentral2", "استرالیا مرکزی ۲ (کانبرا)", "Australia Central 2 (Canberra)"),
        AzureRegion("australiaeast", "استرالیا شرقی (سیدنی)", "Australia East (New South Wales)"),
        AzureRegion("australiasoutheast", "استرالیا جنوب‌شرقی (ملبورن)", "Australia Southeast (Victoria)"),
        AzureRegion("austriaeast", "اتریش شرقی (وین)", "Austria East (Vienna)"),
        AzureRegion("belgiumcentral", "بلژیک مرکزی (بروکسل)", "Belgium Central (Brussels)"),
        AzureRegion("brazilsouth", "برزیل جنوبی (سائوپائولو)", "Brazil South (Sao Paulo State)"),
        AzureRegion("brazilsoutheast", "برزیل جنوب‌شرقی (ریو)", "Brazil Southeast (Rio)"),
        AzureRegion("canadacentral", "کانادا مرکزی (تورنتو)", "Canada Central (Toronto)"),
        AzureRegion("canadaeast", "کانادا شرقی (کبک)", "Canada East (Quebec)"),
        AzureRegion("centralindia", "هند مرکزی (پونا)", "Central India (Pune)"),
        AzureRegion("centralus", "آمریکا مرکزی (آیووا)", "Central US (Iowa)"),
        AzureRegion("chilecentral", "شیلی مرکزی (سانتیاگو)", "Chile Central (Santiago)"),
        AzureRegion("eastasia", "آسیای شرقی (هنگ‌کنگ)", "East Asia (Hong Kong)"),
        AzureRegion("eastus", "آمریکا شرقی (ویرجینیا)", "East US (Virginia)"),
        AzureRegion("eastus2", "آمریکا شرقی ۲ (ویرجینیا)", "East US 2 (Virginia)"),
        AzureRegion("francecentral", "فرانسه مرکزی (پاریس)", "France Central (Paris)"),
        AzureRegion("francesouth", "فرانسه جنوبی (مارسی)", "France South (Marseille)"),
        AzureRegion("germanynorth", "آلمان شمالی (برلین)", "Germany North (Berlin)"),
        AzureRegion("germanywestcentral", "آلمان غربی مرکزی (فرانکفورت)", "Germany West Central (Frankfurt)"),
        AzureRegion("indonesiacentral", "اندونزی مرکزی (جاکارتا)", "Indonesia Central (Jakarta)"),
        AzureRegion("israelcentral", "اسرائیل مرکزی (تل‌آویو)", "Israel Central (Tel Aviv)"),
        AzureRegion("italynorth", "ایتالیای شمالی (میلان)", "Italy North (Milan)"),
        AzureRegion("japaneast", "ژاپن شرقی (توکیو)", "Japan East (Tokyo, Saitama)"),
        AzureRegion("japanwest", "ژاپن غربی (اوساکا)", "Japan West (Osaka)"),
        AzureRegion("koreacentral", "کره مرکزی (سئول)", "Korea Central (Seoul)"),
        AzureRegion("koreasouth", "کره جنوبی (بوسان)", "Korea South (Busan)"),
        AzureRegion("malaysiawest", "مالزی غربی (کوالالامپور)", "Malaysia West (Kuala Lumpur)"),
        AzureRegion("mexicocentral", "مکزیک مرکزی (کرتارو)", "Mexico Central (Queretaro)"),
        AzureRegion("newzealandnorth", "نیوزیلند شمالی (اوکلند)", "New Zealand North (Auckland)"),
        AzureRegion("northcentralus", "آمریکا شمال مرکزی (ایلینوی)", "North Central US (Illinois)"),
        AzureRegion("northeurope", "اروپای شمالی (ایرلند)", "North Europe (Ireland)"),
        AzureRegion("norwayeast", "نروژ شرقی (اسلو)", "Norway East (Norway)"),
        AzureRegion("norwaywest", "نروژ غربی (استاوانگر)", "Norway West (Norway)"),
        AzureRegion("polandcentral", "لهستان مرکزی (ورشو)", "Poland Central (Warsaw)"),
        AzureRegion("qatarcentral", "قطر مرکزی (دوحه)", "Qatar Central (Doha)"),
        AzureRegion("southafricanorth", "آفریقای جنوبی شمالی (ژوهانسبورگ)", "South Africa North (Johannesburg)"),
        AzureRegion("southafricawest", "آفریقای جنوبی غربی (کیپ‌تاون)", "South Africa West (Cape Town)"),
        AzureRegion("southcentralus", "آمریکا جنوب مرکزی (تگزاس)", "South Central US (Texas)"),
        AzureRegion("southeastasia", "آسیای جنوب‌شرقی (سنگاپور)", "Southeast Asia (Singapore)"),
        AzureRegion("southindia", "هند جنوبی (چنای)", "South India (Chennai)"),
        AzureRegion("spaincentral", "اسپانیا مرکزی (مادرید)", "Spain Central (Madrid)"),
        AzureRegion("swedencentral", "سوئد مرکزی (یوله)", "Sweden Central (Gavle)"),
        AzureRegion("switzerlandnorth", "سوئیس شمالی (زوریخ)", "Switzerland North (Zurich)"),
        AzureRegion("switzerlandwest", "سوئیس غربی (ژنو)", "Switzerland West (Geneva)"),
        AzureRegion("uaecentral", "امارات مرکزی (ابوظبی)", "UAE Central (Abu Dhabi)"),
        AzureRegion("uaenorth", "امارات شمالی (دبی)", "UAE North (Dubai)"),
        AzureRegion("uksouth", "بریتانیا جنوبی (لندن)", "UK South (London)"),
        AzureRegion("ukwest", "بریتانیا غربی (کاردیف)", "UK West (Cardiff)"),
        AzureRegion("westcentralus", "آمریکا غرب مرکزی (وایومینگ)", "West Central US (Wyoming)"),
        AzureRegion("westeurope", "اروپای غربی (هلند)", "West Europe (Netherlands)"),
        AzureRegion("westindia", "هند غربی (بمبئی)", "West India (Mumbai)"),
        AzureRegion("westus", "آمریکا غربی (کالیفرنیا)", "West US (California)"),
        AzureRegion("westus2", "آمریکا غربی ۲ (واشینگتن)", "West US 2 (Washington)"),
        AzureRegion("westus3", "آمریکا غربی ۳ (آریزونا)", "West US 3 (Arizona)")
    )

    private val AMIR2_SECRET_REGEX = Regex("""^[0-9A-Za-z_-]{1,64}$""")
    private val AZURE_REGION_REGEX = Regex("""^[a-z0-9_-]{2,40}$""")
    private val PROXY_IP_REGEX = Regex("""^[0-9A-Za-z.:\-\[\]]{1,128}$""")
    private const val PRIMARY_SECRET_NAMES =
        """SECRET_DEFAULT|DEFAULT_SECRET|AMIR_SECRET|WORKER_SECRET|AUTH_SECRET|SECRET_KEY|SECRET_TOKEN|SECRET_PASS|SECRET"""
    private const val SECONDARY_SECRET_NAMES =
        """PASSWORD_DEFAULT|DEFAULT_PASSWORD|PASS_DEFAULT|DEFAULT_PASS|TOKEN_DEFAULT|DEFAULT_TOKEN|KEY_DEFAULT|DEFAULT_KEY|PASSWORD|PASS|AUTH_KEY|AUTH_TOKEN|ACCESS_TOKEN|TOKEN|UUID_DEFAULT|DEFAULT_UUID|UUID|USER_ID|USERID"""
    private const val ALL_ENV_SECRET_NAMES =
        """$PRIMARY_SECRET_NAMES|$SECONDARY_SECRET_NAMES"""

    // Tier 1: direct string/template literal assignment to primary secret identifier (handles BOM, minified, export, destructuring defaults, multiline)
    private val AMIR2_PRIMARY_DIRECT_REGEX = Regex(
        pattern = """(\b(?:$PRIMARY_SECRET_NAMES)\s*(?<![=!<>])=(?!=)\s*)(['"`])([^'"`\r\n]*?)(\2)""",
        option = RegexOption.IGNORE_CASE
    )
    // Tier 2: env.<SECRET> || 'default' or env.<SECRET> ?? 'default' (dot or bracket access)
    private val AMIR2_ENV_FALLBACK_REGEX = Regex(
        pattern = """(\benv(?:(?:\?\.|\.)(?:$ALL_ENV_SECRET_NAMES)|(?:\?\.)?\[\s*['"](?:$ALL_ENV_SECRET_NAMES)['"]\s*])(?:\?\.trim\(\)|\.trim\(\))?\s*(?:\|\||\?\?)\s*)(['"`])([^'"`\r\n]*?)(\2)""",
        option = RegexOption.IGNORE_CASE
    )
    // Tier 3: primary secret declaration/assignment with expression on same statement (e.g. String(env?.SECRET || '1234'), new TextEncoder().encode('1234'))
    private val AMIR2_PRIMARY_EXPR_REGEX = Regex(
        pattern = """(\b(?:$PRIMARY_SECRET_NAMES)\s*(?<![=!<>])=(?!=)\s*(?:(?!//)[^;,\r\n])*)(['"`])([^'"`\r\n]*?)(\2)""",
        option = RegexOption.IGNORE_CASE
    )
    // Tier 4: secondary auth variable direct or expression assignment (e.g. const PASSWORD = '1234', const TOKEN = env.TOKEN || '1234', const KEY = '1234')
    private val AMIR2_SECONDARY_DIRECT_REGEX = Regex(
        pattern = """((?:const|let|var)\s+(?:$SECONDARY_SECRET_NAMES|AUTH|KEY)\s*(?<![=!<>])=(?!=)\s*)(['"`])([^'"`\r\n]*?)(\2)""",
        option = RegexOption.IGNORE_CASE
    )
    private val AMIR2_SECONDARY_EXPR_REGEX = Regex(
        pattern = """((?:const|let|var)\s+(?:$SECONDARY_SECRET_NAMES)\s*(?<![=!<>])=(?!=)\s*(?:(?!//)[^;,\r\n])*)(['"`])([^'"`\r\n]*?)(\2)""",
        option = RegexOption.IGNORE_CASE
    )
    // Tier 5: object property literal (e.g. const CONFIG = { SECRET_DEFAULT: '1234' } or "SECRET": "1234")
    private val AMIR2_OBJECT_PROP_REGEX = Regex(
        pattern = """((?:['"])?\b(?:$PRIMARY_SECRET_NAMES|PASSWORD|UUID|USER_ID)\b(?:['"])?\s*:\s*)(['"`])([^'"`\r\n]*?)(\2)""",
        option = RegexOption.IGNORE_CASE
    )
    // Tier 6: unquoted numeric secret literal (e.g. const SECRET_DEFAULT = 1234;)
    private val AMIR2_NUMERIC_SECRET_REGEX = Regex(
        pattern = """(\b(?:$PRIMARY_SECRET_NAMES)\s*(?:(?<![=!<>])=(?!=)|:)\s*)(\d+)(\b)""",
        option = RegexOption.IGNORE_CASE
    )
    // Tier 7: Cloudflare Worker env bindings (env.SECRET, env?.SECRET_DEFAULT, env["SECRET"], const { SECRET } = env)
    private val AMIR2_ENV_DOT_REGEX = Regex(
        pattern = """\benv(?:\?\.|\.)($ALL_ENV_SECRET_NAMES)\b""",
        option = RegexOption.IGNORE_CASE
    )
    private val AMIR2_ENV_BRACKET_REGEX = Regex(
        pattern = """\benv\s*\[\s*['"]($ALL_ENV_SECRET_NAMES)['"]\s*]""",
        option = RegexOption.IGNORE_CASE
    )
    private val AMIR2_ENV_DESTRUCTURE_REGEX = Regex(
        pattern = """\{[^}\r\n]*\b($ALL_ENV_SECRET_NAMES)\b[^}\r\n]*\}\s*=\s*env\b""",
        option = RegexOption.IGNORE_CASE
    )
    private val AMIR1_UUID_LINE_REGEX = Regex(
        pattern = """((?:const|let|var)\s+(?:uuid|user_?id|id)\s*=\s*["'])([^"']+)(["'])""",
        option = RegexOption.IGNORE_CASE
    )
    private const val NAT64_VAR_NAMES =
        """NAT64_PREFIX_DEFAULT|DEFAULT_NAT64_PREFIX|NAT64_PREFIX|NAT64_DEFAULT|DEFAULT_NAT64|NAT64_CIDR|NAT64_NET|NAT64_ADDR|NAT64_HOST|NAT64_IP|NAT64_V6|NAT64_GATEWAY|NAT64_SERVER|NAT64"""
    private val NAT64_DIRECT_REGEX = Regex(
        pattern = """(\b(?:$NAT64_VAR_NAMES)\s*(?<![=!<>])=(?!=)\s*)(['"`])([^'"`\r\n]*?)(\2)""",
        option = RegexOption.IGNORE_CASE
    )
    private val NAT64_ENV_FALLBACK_REGEX = Regex(
        pattern = """(\benv(?:(?:\?\.|\.)(?:$NAT64_VAR_NAMES)|(?:\?\.)?\[\s*['"](?:$NAT64_VAR_NAMES)['"]\s*])(?:\?\.trim\(\)|\.trim\(\))?\s*(?:\|\||\?\?)\s*)(['"`])([^'"`\r\n]*?)(\2)""",
        option = RegexOption.IGNORE_CASE
    )
    private val NAT64_EXPR_REGEX = Regex(
        pattern = """(\b(?:$NAT64_VAR_NAMES)\s*(?<![=!<>])=(?!=)\s*(?:(?!//)[^;,\r\n])*)(['"`])([^'"`\r\n]*?)(\2)""",
        option = RegexOption.IGNORE_CASE
    )
    private val NAT64_OBJECT_PROP_REGEX = Regex(
        pattern = """((?:['"])?\b(?:$NAT64_VAR_NAMES)\b(?:['"])?\s*:\s*)(['"`])([^'"`\r\n]*?)(\2)""",
        option = RegexOption.IGNORE_CASE
    )
    private val NAT64_LITERAL_IPV6_REGEX = Regex(
        pattern = """()(['"`])((?:2a02:898:146:64::|2602:fc59:b0:64::|2602:fc59:11:64::|2001:67c:2b0::|2001:67c:2960:6464::|2a00:1098:2b::|2a00:1098:2c::|2a01:4f8:c2c:123f:64::|2a01:4f9:c010:3f02:64::|64:ff9b::|[0-9a-f]{1,4}(?::[0-9a-f]{1,4}){1,5}:64::)(?:/96)?|[0-9a-f:]+::/96)(\2)""",
        option = RegexOption.IGNORE_CASE
    )
    private val NAT64_ENV_DOT_REGEX = Regex(
        pattern = """\benv(?:\?\.|\.)($NAT64_VAR_NAMES)\b""",
        option = RegexOption.IGNORE_CASE
    )
    private val NAT64_ENV_BRACKET_REGEX = Regex(
        pattern = """\benv\s*\[\s*['"]($NAT64_VAR_NAMES)['"]\s*]""",
        option = RegexOption.IGNORE_CASE
    )
    private val NAT64_ENV_DESTRUCTURE_REGEX = Regex(
        pattern = """\{[^}\r\n]*\b($NAT64_VAR_NAMES)\b[^}\r\n]*\}\s*=\s*env\b""",
        option = RegexOption.IGNORE_CASE
    )
    private val SANITIZE_WORKER_REGEX = Regex("""[^a-zA-Z0-9_-]""")
    private val SANITIZE_SUBDOMAIN_REGEX = Regex("""[^a-z0-9-]""")
    private const val MAX_SCRIPT_BYTES = 2 * 1024 * 1024 // 2 MB cap

    fun toRawGitHubUrl(url: String): String {
        val trimmed = url.trim()
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return trimmed
        if (uri.host.equals("github.com", ignoreCase = true)) {
            val parts = (uri.path ?: "").split("/").filter { it.isNotEmpty() }
            if (parts.size >= 5 && parts[2] == "blob") {
                val rest = parts.drop(4).joinToString("/")
                return "https://raw.githubusercontent.com/${parts[0]}/${parts[1]}/${parts[3]}/$rest"
            }
        }
        return trimmed
    }

    fun validateRemoteScriptUrl(rawUrl: String, isFa: Boolean = false): String {
        fun checkUri(u: String): URI {
            val uri = runCatching { URI(u.trim()) }.getOrNull()
                ?: throw IllegalArgumentException(
                    if (isFa) "لینک فایل ورکر معتبر نیست." else "Invalid worker script URL."
                )
            if (!uri.scheme.equals("https", ignoreCase = true)) {
                throw IllegalArgumentException(
                    if (isFa) "فقط لینک‌های امن HTTPS پشتیبانی می‌شوند." else "Only HTTPS script URLs are allowed."
                )
            }
            if (!uri.userInfo.isNullOrEmpty()) {
                throw IllegalArgumentException(
                    if (isFa) "لینک فایل ورکر معتبر نیست." else "Invalid worker script URL."
                )
            }
            val host = uri.host?.lowercase()?.trim()?.trimEnd('.')
                ?: throw IllegalArgumentException(
                    if (isFa) "دامنه لینک فایل ورکر معتبر نیست." else "Missing host in worker script URL."
                )
            if (isBlockedHost(host)) {
                throw IllegalArgumentException(
                    if (isFa) "آدرس محلی یا خصوصی برای دریافت اسکریپت مجاز نیست." else "Local or private script URLs are not allowed."
                )
            }
            return uri
        }
        checkUri(rawUrl)
        val converted = toRawGitHubUrl(rawUrl)
        checkUri(converted)
        return converted
    }

    private fun isBlockedHost(host: String): Boolean {
        if (host == "localhost" || host.endsWith(".localhost") ||
            host.endsWith(".local") || host.endsWith(".internal")
        ) {
            return true
        }
        val stripped = host.removePrefix("[").removeSuffix("]")
        val isLiteralIp = stripped.all { it.isDigit() || it == '.' } || stripped.contains(':')
        if (!isLiteralIp) return false
        val addr = runCatching { InetAddress.getByName(stripped) }.getOrNull() ?: return true
        return addr.isAnyLocalAddress ||
            addr.isLoopbackAddress ||
            addr.isLinkLocalAddress ||
            addr.isSiteLocalAddress ||
            addr.isMulticastAddress
    }

    fun sanitizeWorkerName(rawName: String, isFa: Boolean = false): String {
        val cleaned = rawName.trim()
            .replace(SANITIZE_WORKER_REGEX, "-")
            .trim('-')
            .take(63)
        if (cleaned.isEmpty()) {
            throw IllegalArgumentException(
                if (isFa) "نام ورکر معتبر نیست." else "Invalid worker name."
            )
        }
        return cleaned
    }

    /**
     * Generates [count] distinct, Cloudflare-compliant worker names (<= 63 chars each)
     * sharing [baseName] as prefix: e.g. `my-worker-1` .. `my-worker-10`.
     */
    fun generateClusterWorkerNames(
        baseName: String,
        count: Int = AMIR4_CLUSTER_SIZE,
        isFa: Boolean = false
    ): List<String> {
        val cleanBase = sanitizeWorkerName(baseName, isFa)
        val safeCount = count.coerceAtLeast(1)
        if (safeCount == 1) return listOf(cleanBase)
        val suffixReserve = 1 + safeCount.toString().length
        val maxPrefixLen = (63 - suffixReserve).coerceAtLeast(1)
        val prefix = cleanBase.take(maxPrefixLen).trimEnd('-').ifEmpty { "w" }
        return (1..safeCount).map { idx -> "$prefix-$idx" }
    }

    private fun findFirstActiveMatch(regex: Regex, code: String): MatchResult? {
        return regex.findAll(code).firstOrNull { match ->
            val lineStart = code.lastIndexOf('\n', match.range.first).let { if (it < 0) 0 else it + 1 }
            val beforeOnLine = code.substring(lineStart, match.range.first)
            val trimmed = beforeOnLine.trimStart()
            !trimmed.startsWith("//") &&
                !trimmed.startsWith("*") &&
                !trimmed.startsWith("/*") &&
                !beforeOnLine.contains("//")
        }
    }

    private fun replaceQuotedMatch(code: String, match: MatchResult, value: String): String {
        val replacement = "${match.groupValues[1]}${match.groupValues[2]}$value${match.groupValues[4]}"
        return code.replaceRange(match.range, replacement)
    }

    fun injectAuth(code: String, preset: DeployPreset, value: String, isFa: Boolean = false): String {
        return injectAuthWithBindings(code, preset, value, isFa).code
    }

    fun injectAuthWithBindings(
        code: String,
        preset: DeployPreset,
        value: String,
        isFa: Boolean = false
    ): PatchedWorkerScript {
        if (value.isEmpty()) return PatchedWorkerScript(code)
        if (preset.usesAmir2Worker) {
            val quotedTiers = listOf(
                AMIR2_PRIMARY_DIRECT_REGEX,
                AMIR2_ENV_FALLBACK_REGEX,
                AMIR2_PRIMARY_EXPR_REGEX,
                AMIR2_SECONDARY_DIRECT_REGEX,
                AMIR2_SECONDARY_EXPR_REGEX,
                AMIR2_OBJECT_PROP_REGEX
            )
            for (regex in quotedTiers) {
                val match = findFirstActiveMatch(regex, code)
                if (match != null) {
                    return PatchedWorkerScript(code = replaceQuotedMatch(code, match, value))
                }
            }

            val numericMatch = findFirstActiveMatch(AMIR2_NUMERIC_SECRET_REGEX, code)
            if (numericMatch != null) {
                val literal = if (value.all { it.isDigit() }) value else "'$value'"
                val replacement = "${numericMatch.groupValues[1]}$literal${numericMatch.groupValues[3]}"
                return PatchedWorkerScript(code = code.replaceRange(numericMatch.range, replacement))
            }

            val envNames = linkedSetOf<String>()
            for (regex in listOf(AMIR2_ENV_DOT_REGEX, AMIR2_ENV_BRACKET_REGEX, AMIR2_ENV_DESTRUCTURE_REGEX)) {
                regex.findAll(code).forEach { m ->
                    val name = m.groupValues[1].trim()
                    if (name.isNotEmpty()) envNames.add(name)
                }
            }
            if (envNames.isNotEmpty()) {
                return PatchedWorkerScript(
                    code = code,
                    envBindings = envNames.associateWith { value }
                )
            }

            throw IllegalStateException(
                if (isFa) "مقدار SECRET_DEFAULT یا SECRET در اسکریپت ورکر ${preset.id} پیدا نشد."
                else "SECRET_DEFAULT or SECRET not found in ${preset.id} worker script."
            )
        }

        val match = AMIR1_UUID_LINE_REGEX.find(code)
        val patched = if (match != null) {
            val replacement = "${match.groupValues[1]}$value${match.groupValues[3]}"
            code.replaceRange(match.range, replacement)
        } else {
            "const UUID = \"$value\";\n$code"
        }
        return PatchedWorkerScript(code = patched)
    }

    /**
     * Patches the selected NAT64 (/96) prefix directly into the AMIR2.1 worker script
     * (or binds env.NAT64_PREFIX if the script reads it exclusively from Cloudflare env).
     * Preserves any `/96` CIDR suffix if the original worker literal included `/96`.
     */
    fun injectNat64Prefix(
        script: PatchedWorkerScript,
        nat64Prefix: String
    ): PatchedWorkerScript {
        val rawPrefix = nat64Prefix.trim()
        if (rawPrefix.isEmpty()) return script
        val basePrefix = if (rawPrefix.endsWith("/96", ignoreCase = true)) {
            rawPrefix.dropLast(3).trim()
        } else {
            rawPrefix
        }
        if (basePrefix.isEmpty()) return script

        val code = script.code
        fun formatReplacement(originalInner: String): String {
            return if (originalInner.trim().endsWith("/96", ignoreCase = true)) {
                "$basePrefix/96"
            } else {
                basePrefix
            }
        }

        val tiers = listOf(
            NAT64_DIRECT_REGEX,
            NAT64_ENV_FALLBACK_REGEX,
            NAT64_EXPR_REGEX,
            NAT64_OBJECT_PROP_REGEX,
            NAT64_LITERAL_IPV6_REGEX
        )
        for (regex in tiers) {
            val match = findFirstActiveMatch(regex, code)
            if (match != null) {
                val formatted = formatReplacement(match.groupValues[3])
                return script.copy(code = replaceQuotedMatch(code, match, formatted))
            }
        }

        val envNames = linkedSetOf<String>()
        for (regex in listOf(NAT64_ENV_DOT_REGEX, NAT64_ENV_BRACKET_REGEX, NAT64_ENV_DESTRUCTURE_REGEX)) {
            regex.findAll(code).forEach { m ->
                val name = m.groupValues[1].trim()
                if (name.isNotEmpty()) envNames.add(name)
            }
        }
        if (envNames.isNotEmpty()) {
            val merged = LinkedHashMap(script.envBindings)
            envNames.forEach { merged[it] = basePrefix }
            return script.copy(envBindings = merged)
        }

        return script
    }

    fun makeConfigKey(
        preset: DeployPreset,
        authValue: String,
        host: String,
        workerName: String,
        proxyIp: String,
        nat64Prefix: String = "",
        extraHosts: List<String> = emptyList()
    ): String {
        val dedupExtras = buildList {
            val seen = HashSet<String>()
            seen.add(host.trim().lowercase())
            for (h in extraHosts) {
                val cleaned = h.trim()
                if (cleaned.isNotEmpty() && seen.add(cleaned.lowercase())) {
                    add(cleaned)
                }
            }
        }
        val workersParam = if (dedupExtras.isNotEmpty()) {
            "&workers=" + dedupExtras.joinToString(",") { URLEncoder.encode(it, "UTF-8") }
        } else {
            ""
        }
        if (preset.usesAmir2Worker) {
            val ip = proxyIp.trim().ifEmpty { DEFAULT_PROXY_IP }
            val encodedTag = URLEncoder.encode("$workerName Config", "UTF-8").replace("+", "%20")
            val scheme = when (preset) {
                DeployPreset.AMIR4 -> "amir4://"
                DeployPreset.AMIR2_1 -> "amir2.1://"
                else -> "amir2://"
            }
            return "$scheme$authValue?wss://$host/&&proxy=$ip$workersParam#$encodedTag"
        }
        return "amir://$authValue?wss://$host/&$workersParam#$workerName"
    }

    fun looksLikeCloudflareToken(candidate: String): Boolean {
        val trimmed = candidate.trim()
        if (trimmed.length !in 24..160) return false
        if (trimmed.any { it.isWhitespace() }) return false
        if (trimmed.contains("://")) return false
        return trimmed.all { it.isLetterOrDigit() || it == '_' || it == '-' }
    }

    fun verifyToken(token: String, isFa: Boolean): Result<VerifiedAccount> = runCatching {
        val cleanToken = token.trim()
        if (cleanToken.isEmpty()) {
            throw IllegalArgumentException(
                if (isFa) "توکن کلودفلر را وارد کنید." else "Please enter your Cloudflare API Token."
            )
        }

        val verifyJson = cfJsonRequest("GET", "$CF_API/user/tokens/verify", cleanToken, null)
        if (!verifyJson.optBoolean("success", false)) {
            throw IOException(formatCfError(if (isFa) "توکن نامعتبر است" else "Token invalid", verifyJson))
        }
        val status = verifyJson.optJSONObject("result")?.optString("status").orEmpty().ifBlank { "active" }

        val accJson = cfJsonRequest("GET", "$CF_API/accounts", cleanToken, null)
        val resultArr = accJson.optJSONArray("result")
        if (!accJson.optBoolean("success", false) || resultArr == null || resultArr.length() == 0) {
            throw IOException(formatCfError(if (isFa) "خطا در دریافت اکانت کلودفلر" else "Account error", accJson))
        }

        val accounts = buildList {
            for (i in 0 until resultArr.length()) {
                val obj = resultArr.optJSONObject(i) ?: continue
                val id = obj.optString("id").trim()
                val name = obj.optString("name").trim().ifBlank { "Cloudflare" }
                if (id.isNotEmpty()) add(CfAccount(id = id, name = name))
            }
        }
        val primary = accounts.firstOrNull()
            ?: throw IOException(if (isFa) "اکانت کلودفلر یافت نشد." else "No Cloudflare account found.")

        VerifiedAccount(
            accountId = primary.id,
            accountName = primary.name,
            tokenStatus = status,
            accounts = accounts
        )
    }

    fun deployWorker(
        token: String,
        preferredAccountId: String,
        preset: DeployPreset,
        workerName: String,
        workerUrl: String,
        authValue: String,
        proxyIp: String,
        azureRegion: String,
        isFa: Boolean,
        nat64Prefix: String = "",
        onStage: (DeployStage) -> Unit = {},
        onWorkerProgress: (completed: Int, total: Int, currentWorkerName: String) -> Unit = { _, _, _ -> }
    ): Result<DeployResult> = runCatching {
        val cleanToken = token.trim()
        if (cleanToken.isEmpty()) {
            throw IllegalArgumentException(
                if (isFa) "ابتدا API Token کلودفلر را وارد کنید." else "Enter your Cloudflare API Token first."
            )
        }

        onStage(DeployStage.VERIFYING_TOKEN)
        val verified = verifyToken(cleanToken, isFa).getOrThrow()
        val accountId = verified.accounts.firstOrNull { it.id == preferredAccountId }?.id
            ?: verified.accountId

        val cleanName = sanitizeWorkerName(workerName, isFa)

        val resolvedAuth = if (preset.usesAmir2Worker) {
            val secret = authValue.trim().ifEmpty { DEFAULT_AMIR2_SECRET }
            if (!AMIR2_SECRET_REGEX.matches(secret)) {
                throw IllegalArgumentException(
                    if (isFa) "رمز معتبر (۱ تا ۶۴ کاراکتر عدد یا حروف انگلیسی) برای ${preset.id} وارد کنید."
                    else "Enter a valid ${preset.id} secret (1-64 alphanumeric characters)."
                )
            }
            secret
        } else {
            val rawUuid = authValue.trim().ifEmpty { UUID.randomUUID().toString() }
            runCatching { UUID.fromString(rawUuid).toString() }.getOrElse {
                throw IllegalArgumentException(
                    if (isFa) "فرمت UUID معتبر نیست." else "Invalid UUID format."
                )
            }
        }

        val cleanProxyIp = proxyIp.trim().ifEmpty { DEFAULT_PROXY_IP }
        if (preset.usesAmir2Worker && !PROXY_IP_REGEX.matches(cleanProxyIp)) {
            throw IllegalArgumentException(
                if (isFa) "آی‌پی پروکسی معتبر نیست." else "Invalid Proxy IP."
            )
        }

        val cleanNat64 = if (preset.supportsWorkerNat64) nat64Prefix.trim() else ""
        if (cleanNat64.isNotEmpty() && AmirProtocol.parseNat64Prefix96(cleanNat64) == null) {
            throw IllegalArgumentException(
                if (isFa) "پیشوند NAT64 (/96) معتبر نیست." else "Invalid NAT64 (/96) prefix."
            )
        }

        val cleanRegion = azureRegion.trim().lowercase()
        if (!AZURE_REGION_REGEX.matches(cleanRegion)) {
            throw IllegalArgumentException(
                if (isFa) "نام منطقه Azure معتبر نیست." else "Invalid Azure region."
            )
        }

        val targetScriptUrl = workerUrl.trim().ifEmpty {
            PRESET_URLS[preset].orEmpty()
        }
        val safeRawUrl = validateRemoteScriptUrl(targetScriptUrl, isFa)

        onStage(DeployStage.FETCHING_SCRIPT)
        val rawScript = fetchTextScript(safeRawUrl, isFa)
        val authPatched = injectAuthWithBindings(rawScript, preset, resolvedAuth, isFa)
        val patched = if (preset.supportsWorkerNat64 && cleanNat64.isNotEmpty()) {
            injectNat64Prefix(authPatched, cleanNat64)
        } else {
            authPatched
        }

        onStage(DeployStage.PREPARING_SUBDOMAIN)
        val subdomain = ensureSubdomain(accountId, cleanToken)

        if (preset.deploysWorkerCluster) {
            val clusterNames = generateClusterWorkerNames(cleanName, AMIR4_CLUSTER_SIZE, isFa)
            val total = clusterNames.size
            val completed = AtomicInteger(0)

            onStage(DeployStage.DEPLOYING_WORKER)
            onWorkerProgress(0, total, clusterNames.first())

            val executor = Executors.newFixedThreadPool(minOf(CLUSTER_DEPLOY_CONCURRENCY, total))
            try {
                val futures = clusterNames.map { targetName ->
                    executor.submit(Callable<String> {
                        uploadWorkerModuleWithRetry(
                            accountId = accountId,
                            token = cleanToken,
                            workerName = targetName,
                            scriptCode = patched.code,
                            azureRegion = cleanRegion,
                            isFa = isFa,
                            envBindings = patched.envBindings
                        )
                        enableWorkerSubdomainWithRetry(accountId, cleanToken, targetName)
                        val done = completed.incrementAndGet()
                        onWorkerProgress(done, total, targetName)
                        "$targetName.$subdomain.workers.dev"
                    })
                }
                val deployedHosts = futures.mapIndexed { idx, future ->
                    try {
                        future.get()
                    } catch (e: Exception) {
                        val cause = (e as? java.util.concurrent.ExecutionException)?.cause ?: e
                        val wName = clusterNames[idx]
                        throw IOException(
                            if (isFa) "خطا در دیپلوی ورکر $wName: ${cause.message}"
                            else "Failed deploying worker $wName: ${cause.message}",
                            cause
                        )
                    }
                }

                onStage(DeployStage.ENABLING_SUBDOMAIN)
                val primaryHost = deployedHosts.first()
                val configKey = makeConfigKey(
                    preset = preset,
                    authValue = resolvedAuth,
                    host = primaryHost,
                    workerName = cleanName,
                    proxyIp = cleanProxyIp,
                    nat64Prefix = cleanNat64,
                    extraHosts = deployedHosts.drop(1)
                )

                return@runCatching DeployResult(
                    preset = preset,
                    workerName = cleanName,
                    workerUrl = "https://$primaryHost/",
                    accountId = accountId,
                    placement = "azure:$cleanRegion",
                    authValue = resolvedAuth,
                    configKey = configKey,
                    nat64Prefix = cleanNat64,
                    workerNames = clusterNames,
                    workerHosts = deployedHosts
                )
            } finally {
                executor.shutdownNow()
            }
        }

        val workerHost = "$cleanName.$subdomain.workers.dev"

        onStage(DeployStage.DEPLOYING_WORKER)
        onWorkerProgress(0, 1, cleanName)
        uploadWorkerModuleWithRetry(
            accountId = accountId,
            token = cleanToken,
            workerName = cleanName,
            scriptCode = patched.code,
            azureRegion = cleanRegion,
            isFa = isFa,
            envBindings = patched.envBindings
        )

        onStage(DeployStage.ENABLING_SUBDOMAIN)
        enableWorkerSubdomainWithRetry(accountId, cleanToken, cleanName)
        onWorkerProgress(1, 1, cleanName)

        val configKey = makeConfigKey(
            preset = preset,
            authValue = resolvedAuth,
            host = workerHost,
            workerName = cleanName,
            proxyIp = cleanProxyIp,
            nat64Prefix = cleanNat64
        )

        DeployResult(
            preset = preset,
            workerName = cleanName,
            workerUrl = "https://$workerHost/",
            accountId = accountId,
            placement = "azure:$cleanRegion",
            authValue = resolvedAuth,
            configKey = configKey,
            nat64Prefix = cleanNat64,
            workerNames = listOf(cleanName),
            workerHosts = listOf(workerHost)
        )
    }

    private fun uploadWorkerModuleWithRetry(
        accountId: String,
        token: String,
        workerName: String,
        scriptCode: String,
        azureRegion: String,
        isFa: Boolean,
        envBindings: Map<String, String> = emptyMap(),
        maxAttempts: Int = 3
    ) {
        var lastError: Exception? = null
        for (attempt in 1..maxAttempts) {
            try {
                uploadWorkerModule(
                    accountId = accountId,
                    token = token,
                    workerName = workerName,
                    scriptCode = scriptCode,
                    azureRegion = azureRegion,
                    isFa = isFa,
                    envBindings = envBindings
                )
                return
            } catch (e: Exception) {
                lastError = e
                if (attempt < maxAttempts) {
                    runCatching { Thread.sleep(450L * attempt) }
                }
            }
        }
        throw lastError ?: IOException(if (isFa) "خطا در آپلود ورکر $workerName" else "Failed to upload worker $workerName")
    }

    private fun enableWorkerSubdomainWithRetry(
        accountId: String,
        token: String,
        workerName: String,
        maxAttempts: Int = 2
    ) {
        for (attempt in 1..maxAttempts) {
            val ok = runCatching {
                val body = JSONObject().put("enabled", true).toString()
                val res = cfJsonRequest(
                    "POST",
                    "$CF_API/accounts/$accountId/workers/scripts/$workerName/subdomain",
                    token,
                    body
                )
                res.optBoolean("success", false)
            }.getOrDefault(false)
            if (ok) return
            if (attempt < maxAttempts) {
                runCatching { Thread.sleep(350L * attempt) }
            }
        }
    }

    private fun ensureSubdomain(accountId: String, token: String): String {
        val getJson = cfJsonRequest("GET", "$CF_API/accounts/$accountId/workers/subdomain", token, null)
        val existing = getJson.optJSONObject("result")?.optString("subdomain").orEmpty().trim()
        if (getJson.optBoolean("success", false) && existing.isNotEmpty()) {
            return existing
        }
        val fallbackSub = "w-${accountId.take(10).lowercase()}".replace(SANITIZE_SUBDOMAIN_REGEX, "")
        val payload = JSONObject().put("subdomain", fallbackSub).toString()
        val putJson = cfJsonRequest("PUT", "$CF_API/accounts/$accountId/workers/subdomain", token, payload)
        return putJson.optJSONObject("result")?.optString("subdomain").orEmpty().trim().ifEmpty { fallbackSub }
    }

    private fun uploadWorkerModule(
        accountId: String,
        token: String,
        workerName: String,
        scriptCode: String,
        azureRegion: String,
        isFa: Boolean,
        envBindings: Map<String, String> = emptyMap()
    ) {
        val metadataObj = JSONObject()
            .put("main_module", "worker.js")
            .put("compatibility_date", "2025-05-01")
            .put("placement", JSONObject().put("region", "azure:$azureRegion"))
        if (envBindings.isNotEmpty()) {
            val bindingsArr = JSONArray()
            envBindings.forEach { (k, v) ->
                bindingsArr.put(
                    JSONObject()
                        .put("type", "plain_text")
                        .put("name", k)
                        .put("text", v)
                )
            }
            metadataObj.put("bindings", bindingsArr)
        }
        val metadataJson = metadataObj.toString()

        val boundary = "----PalaNGCFBoundary${UUID.randomUUID().toString().replace("-", "")}"
        val bodyBytes = ByteArrayOutputStream().apply {
            write("--$boundary\r\n".toByteArray(Charsets.UTF_8))
            write("Content-Disposition: form-data; name=\"metadata\"\r\n".toByteArray(Charsets.UTF_8))
            write("Content-Type: application/json\r\n\r\n".toByteArray(Charsets.UTF_8))
            write(metadataJson.toByteArray(Charsets.UTF_8))
            write("\r\n".toByteArray(Charsets.UTF_8))

            write("--$boundary\r\n".toByteArray(Charsets.UTF_8))
            write("Content-Disposition: form-data; name=\"worker.js\"; filename=\"worker.js\"\r\n".toByteArray(Charsets.UTF_8))
            write("Content-Type: application/javascript+module\r\n\r\n".toByteArray(Charsets.UTF_8))
            write(scriptCode.toByteArray(Charsets.UTF_8))
            write("\r\n--$boundary--\r\n".toByteArray(Charsets.UTF_8))
        }.toByteArray()

        val conn = (URL("$CF_API/accounts/$accountId/workers/scripts/$workerName").openConnection() as HttpURLConnection)
        try {
            conn.requestMethod = "PUT"
            conn.connectTimeout = 20_000
            conn.readTimeout = 35_000
            conn.doOutput = true
            conn.instanceFollowRedirects = false
            conn.setRequestProperty("Authorization", "Bearer $token")
            conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            conn.setFixedLengthStreamingMode(bodyBytes.size)
            conn.outputStream.use { it.write(bodyBytes) }

            val responseText = readHttpBody(conn)
            val json = runCatching { JSONObject(responseText) }.getOrNull()
                ?: throw IOException(
                    if (isFa) "پاسخ نامعتبر از کلودفلر (کد ${conn.responseCode})"
                    else "Invalid Cloudflare response (HTTP ${conn.responseCode})"
                )
            if (!json.optBoolean("success", false)) {
                throw IOException(formatCfError(if (isFa) "خطا در دیپلوی ورکر" else "Deploy failed", json))
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun enableWorkerSubdomain(accountId: String, token: String, workerName: String) {
        val body = JSONObject().put("enabled", true).toString()
        runCatching {
            cfJsonRequest("POST", "$CF_API/accounts/$accountId/workers/scripts/$workerName/subdomain", token, body)
        }
    }

    private fun cfJsonRequest(method: String, urlStr: String, token: String, jsonBody: String?): JSONObject {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection)
        try {
            conn.requestMethod = method
            conn.connectTimeout = 20_000
            conn.readTimeout = 25_000
            conn.instanceFollowRedirects = false
            conn.setRequestProperty("Authorization", "Bearer $token")
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("Accept", "application/json")
            if (jsonBody != null) {
                conn.doOutput = true
                val bytes = jsonBody.toByteArray(Charsets.UTF_8)
                conn.setFixedLengthStreamingMode(bytes.size)
                conn.outputStream.use { it.write(bytes) }
            }
            val text = readHttpBody(conn)
            return runCatching { JSONObject(text) }.getOrElse {
                throw IOException("Cloudflare API error (HTTP ${conn.responseCode})")
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun fetchTextScript(urlStr: String, isFa: Boolean): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection)
        try {
            conn.requestMethod = "GET"
            conn.connectTimeout = 20_000
            conn.readTimeout = 25_000
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("Accept", "text/plain, application/javascript, */*")
            conn.setRequestProperty("User-Agent", "PalaNG-Android/1.0")
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IOException(
                    if (isFa) "خطا در دریافت فایل ورکر از گیت‌هاب (کد $code)"
                    else "Failed to fetch worker script (HTTP $code)"
                )
            }
            val finalUri = runCatching { conn.url.toURI() }.getOrNull()
            if (finalUri == null || !finalUri.scheme.equals("https", ignoreCase = true) ||
                finalUri.host.isNullOrBlank() || isBlockedHost(finalUri.host.lowercase())
            ) {
                throw IOException(
                    if (isFa) "تغییر مسیر ناامن در دریافت فایل ورکر مسدود شد."
                    else "Blocked unsafe redirect while fetching script."
                )
            }
            val bytes = conn.inputStream.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var total = 0
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    total += n
                    if (total > MAX_SCRIPT_BYTES) {
                        throw IOException(
                            if (isFa) "حجم فایل ورکر بیش از حد مجاز است."
                            else "Worker script exceeds maximum allowed size."
                        )
                    }
                    out.write(buf, 0, n)
                }
                out.toByteArray()
            }
            val script = bytes.toString(Charsets.UTF_8)
            if (script.isBlank()) {
                throw IOException(
                    if (isFa) "فایل ورکر خالی است." else "Fetched worker script is empty."
                )
            }
            return script
        } finally {
            conn.disconnect()
        }
    }

    private fun readHttpBody(conn: HttpURLConnection): String {
        val stream = if (conn.responseCode in 200..399) conn.inputStream else (conn.errorStream ?: conn.inputStream)
        return stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
    }

    private fun formatCfError(prefix: String, json: JSONObject): String {
        val errors: JSONArray? = json.optJSONArray("errors")
        if (errors == null || errors.length() == 0) return prefix
        val details = buildList {
            for (i in 0 until errors.length()) {
                val obj = errors.optJSONObject(i)
                val msg = obj?.optString("message").orEmpty().trim()
                val code = obj?.optInt("code", 0) ?: 0
                if (msg.isNotEmpty()) {
                    add(if (code != 0) "[$code] $msg" else msg)
                }
            }
        }.joinToString(" • ")
        return if (details.isNotEmpty()) "$prefix: $details" else prefix
    }
}

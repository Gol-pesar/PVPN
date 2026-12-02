package com.example.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.AmirProtocolType
import com.example.model.AppColorTheme
import com.example.model.AppLang
import com.example.model.GeoCacheState
import com.example.model.GeoLocationInfo
import com.example.model.PerAppMode
import com.example.model.SubscriptionGroup
import com.example.model.ThemePref
import com.example.model.TunnelMode
import com.example.model.UpstreamProxyConfig
import com.example.model.UpstreamProxyType
import com.example.model.VpnProfile
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.vpnPrefsDataStore by preferencesDataStore(name = "palang_vpn_fresh_v1")

data class StoredSettings(
    val profiles: List<VpnProfile> = emptyList(),
    val subscriptions: List<SubscriptionGroup> = emptyList(),
    val activeProfileId: String = "",
    val tunnelMode: TunnelMode = TunnelMode.VPN_AND_SOCKS5,
    val allowLan: Boolean = false,
    val upstreamProxy: UpstreamProxyConfig = UpstreamProxyConfig(),
    val perAppMode: PerAppMode = PerAppMode.ALL,
    val perAppPackages: Set<String> = emptySet(),
    val themePref: ThemePref = ThemePref.SYSTEM,
    val colorTheme: AppColorTheme = AppColorTheme.PUMPKIN,
    val lang: AppLang = AppLang.FA
) {
    val activeProfile: VpnProfile?
        get() = profiles.firstOrNull { it.id == activeProfileId } ?: profiles.firstOrNull()
}

class VpnPrefsRepo(private val context: Context) {

    private object Keys {
        val PROFILES_JSON = stringPreferencesKey("profiles_json")
        val SUBSCRIPTIONS_JSON = stringPreferencesKey("subscriptions_json")
        val ACTIVE_PROFILE_ID = stringPreferencesKey("active_profile_id")
        val TUNNEL_MODE = stringPreferencesKey("tunnel_mode")
        val ALLOW_LAN = booleanPreferencesKey("allow_lan")
        val UPSTREAM_ENABLED = booleanPreferencesKey("upstream_enabled")
        val UPSTREAM_TYPE = stringPreferencesKey("upstream_type")
        val UPSTREAM_HOST = stringPreferencesKey("upstream_host")
        val UPSTREAM_PORT = intPreferencesKey("upstream_port")
        val UPSTREAM_USERNAME = stringPreferencesKey("upstream_username")
        val UPSTREAM_PASSWORD = stringPreferencesKey("upstream_password")
        val UPSTREAM_HTTP_RELAY = booleanPreferencesKey("upstream_http_relay")
        val UPSTREAM_ALLOW_INSECURE_TLS = booleanPreferencesKey("upstream_allow_insecure_tls")
        val PER_APP_MODE = stringPreferencesKey("per_app_mode")
        val PER_APP_PACKAGES = stringPreferencesKey("per_app_packages")
        val THEME_PREF = stringPreferencesKey("theme_pref")
        val COLOR_THEME = stringPreferencesKey("color_theme")
        val LANG = stringPreferencesKey("lang")
        val GEO_CACHE_JSON = stringPreferencesKey("geo_cache_json")
    }

    val settingsFlow: Flow<StoredSettings> = context.vpnPrefsDataStore.data.map { decode(it) }

    suspend fun getCurrentSettings(): StoredSettings = settingsFlow.first()

    suspend fun saveProfile(profile: VpnProfile, setActive: Boolean = true) {
        context.vpnPrefsDataStore.edit { prefs ->
            val current = decode(prefs)
            val list = current.profiles.toMutableList()
            val idx = list.indexOfFirst { it.id == profile.id }
            if (idx >= 0) list[idx] = profile else list.add(0, profile)
            prefs[Keys.PROFILES_JSON] = encodeProfiles(list)
            if (setActive || current.activeProfileId.isBlank()) {
                prefs[Keys.ACTIVE_PROFILE_ID] = profile.id
            }
        }
    }

    suspend fun setProfileUseCleanIp(profileId: String, useCleanIp: Boolean) {
        context.vpnPrefsDataStore.edit { prefs ->
            val current = decode(prefs)
            val list = current.profiles.map { p ->
                if (p.id == profileId) {
                    val ensuredCleanIp = if (useCleanIp && p.cleanIp.isBlank()) {
                        VpnProfile.DEFAULT_CLEAN_IP
                    } else {
                        p.cleanIp
                    }
                    p.copy(useCleanIp = useCleanIp, cleanIp = ensuredCleanIp)
                } else {
                    p
                }
            }
            prefs[Keys.PROFILES_JSON] = encodeProfiles(list)
        }
    }

    suspend fun setProfileProxyIp(profileId: String, proxyIp: String, proxyDomain: String? = null) {
        context.vpnPrefsDataStore.edit { prefs ->
            val current = decode(prefs)
            val list = current.profiles.map { p ->
                if (p.id == profileId) {
                    p.copy(
                        proxyIp = proxyIp.trim(),
                        proxyDomain = proxyDomain?.trim()?.ifBlank { p.proxyDomain } ?: p.proxyDomain
                    )
                } else {
                    p
                }
            }
            prefs[Keys.PROFILES_JSON] = encodeProfiles(list)
        }
    }

    suspend fun importProfiles(imported: List<VpnProfile>, subscriptionId: String = "") {
        if (imported.isEmpty()) return
        context.vpnPrefsDataStore.edit { prefs ->
            val current = decode(prefs)
            val list = current.profiles.toMutableList()
            val tagged = if (subscriptionId.isNotBlank()) {
                imported.map { it.copy(subscriptionId = subscriptionId) }
            } else {
                imported
            }
            for (p in tagged) {
                list.add(0, p)
            }
            prefs[Keys.PROFILES_JSON] = encodeProfiles(list)
            prefs[Keys.ACTIVE_PROFILE_ID] = tagged.first().id
        }
    }

    suspend fun saveSubscription(subscription: SubscriptionGroup) {
        context.vpnPrefsDataStore.edit { prefs ->
            val current = decode(prefs)
            val list = current.subscriptions.toMutableList()
            val idx = list.indexOfFirst { it.id == subscription.id }
            if (idx >= 0) list[idx] = subscription else list.add(0, subscription)
            prefs[Keys.SUBSCRIPTIONS_JSON] = encodeSubscriptions(list)
        }
    }

    suspend fun createSubscriptionWithProfiles(
        subscription: SubscriptionGroup,
        profiles: List<VpnProfile>,
        setActive: Boolean = true
    ) {
        context.vpnPrefsDataStore.edit { prefs ->
            val current = decode(prefs)
            val subs = current.subscriptions.toMutableList()
            val subIdx = subs.indexOfFirst { it.id == subscription.id }
            if (subIdx >= 0) subs[subIdx] = subscription else subs.add(0, subscription)
            prefs[Keys.SUBSCRIPTIONS_JSON] = encodeSubscriptions(subs)

            if (profiles.isNotEmpty()) {
                val list = current.profiles.toMutableList()
                val tagged = profiles.map { it.copy(subscriptionId = subscription.id) }
                for (p in tagged.asReversed()) {
                    list.add(0, p)
                }
                prefs[Keys.PROFILES_JSON] = encodeProfiles(list)
                if (setActive || current.activeProfileId.isBlank()) {
                    prefs[Keys.ACTIVE_PROFILE_ID] = tagged.first().id
                }
            }
        }
    }

    suspend fun replaceSubscriptionProfiles(
        subscription: SubscriptionGroup,
        profiles: List<VpnProfile>
    ) {
        context.vpnPrefsDataStore.edit { prefs ->
            val current = decode(prefs)
            val subs = current.subscriptions.toMutableList()
            val subIdx = subs.indexOfFirst { it.id == subscription.id }
            if (subIdx >= 0) subs[subIdx] = subscription else subs.add(0, subscription)
            prefs[Keys.SUBSCRIPTIONS_JSON] = encodeSubscriptions(subs)

            val remaining = current.profiles.filterNot { it.subscriptionId == subscription.id }.toMutableList()
            val tagged = profiles.map { it.copy(subscriptionId = subscription.id) }
            for (p in tagged.asReversed()) {
                remaining.add(0, p)
            }
            prefs[Keys.PROFILES_JSON] = encodeProfiles(remaining)
            if (remaining.none { it.id == current.activeProfileId }) {
                prefs[Keys.ACTIVE_PROFILE_ID] = tagged.firstOrNull()?.id ?: remaining.firstOrNull()?.id.orEmpty()
            }
        }
    }

    suspend fun deleteSubscription(subscriptionId: String, deleteProfiles: Boolean = false) {
        context.vpnPrefsDataStore.edit { prefs ->
            val current = decode(prefs)
            val subs = current.subscriptions.filterNot { it.id == subscriptionId }
            prefs[Keys.SUBSCRIPTIONS_JSON] = encodeSubscriptions(subs)
            val updatedProfiles = if (deleteProfiles) {
                current.profiles.filterNot { it.subscriptionId == subscriptionId }
            } else {
                current.profiles.map { p ->
                    if (p.subscriptionId == subscriptionId) p.copy(subscriptionId = "") else p
                }
            }
            prefs[Keys.PROFILES_JSON] = encodeProfiles(updatedProfiles)
            if (updatedProfiles.none { it.id == current.activeProfileId }) {
                prefs[Keys.ACTIVE_PROFILE_ID] = updatedProfiles.firstOrNull()?.id.orEmpty()
            }
        }
    }

    suspend fun deleteProfile(profileId: String) {
        context.vpnPrefsDataStore.edit { prefs ->
            val current = decode(prefs)
            val remaining = current.profiles.filterNot { it.id == profileId }
            prefs[Keys.PROFILES_JSON] = encodeProfiles(remaining)
            if (current.activeProfileId == profileId) {
                prefs[Keys.ACTIVE_PROFILE_ID] = remaining.firstOrNull()?.id.orEmpty()
            }
        }
    }

    suspend fun setActiveProfile(profileId: String) {
        context.vpnPrefsDataStore.edit { prefs ->
            prefs[Keys.ACTIVE_PROFILE_ID] = profileId
        }
    }

    suspend fun setTunnelMode(mode: TunnelMode) {
        context.vpnPrefsDataStore.edit { prefs ->
            prefs[Keys.TUNNEL_MODE] = mode.id
        }
    }

    suspend fun setAllowLan(allowLan: Boolean) {
        context.vpnPrefsDataStore.edit { prefs ->
            prefs[Keys.ALLOW_LAN] = allowLan
        }
    }

    suspend fun setUpstreamProxy(config: UpstreamProxyConfig) {
        context.vpnPrefsDataStore.edit { prefs ->
            prefs[Keys.UPSTREAM_ENABLED] = config.enabled
            prefs[Keys.UPSTREAM_TYPE] = config.type.id
            prefs[Keys.UPSTREAM_HOST] = config.host.trim()
            prefs[Keys.UPSTREAM_PORT] = config.port.coerceIn(1, 65535)
            prefs[Keys.UPSTREAM_USERNAME] = config.username
            prefs[Keys.UPSTREAM_PASSWORD] = config.password
            prefs[Keys.UPSTREAM_HTTP_RELAY] = config.httpRelayMode
            prefs[Keys.UPSTREAM_ALLOW_INSECURE_TLS] = config.allowInsecureTls
        }
    }

    suspend fun setUpstreamProxyEnabled(enabled: Boolean) {
        context.vpnPrefsDataStore.edit { prefs ->
            prefs[Keys.UPSTREAM_ENABLED] = enabled
        }
    }

    suspend fun setPerAppProxy(mode: PerAppMode, packages: Set<String>) {
        context.vpnPrefsDataStore.edit { prefs ->
            prefs[Keys.PER_APP_MODE] = mode.id
            prefs[Keys.PER_APP_PACKAGES] = JSONArray(packages.sorted()).toString()
        }
    }

    suspend fun setTheme(theme: ThemePref) {
        context.vpnPrefsDataStore.edit { prefs ->
            prefs[Keys.THEME_PREF] = theme.id
        }
    }

    suspend fun setColorTheme(colorTheme: AppColorTheme) {
        context.vpnPrefsDataStore.edit { prefs ->
            prefs[Keys.COLOR_THEME] = colorTheme.id
        }
    }

    suspend fun setLang(lang: AppLang) {
        context.vpnPrefsDataStore.edit { prefs ->
            prefs[Keys.LANG] = lang.id
        }
    }

    suspend fun loadGeoCache(): GeoCacheState {
        val prefs = context.vpnPrefsDataStore.data.first()
        return decodeGeoCache(prefs[Keys.GEO_CACHE_JSON])
    }

    suspend fun saveGeoCache(state: GeoCacheState) {
        context.vpnPrefsDataStore.edit { prefs ->
            prefs[Keys.GEO_CACHE_JSON] = encodeGeoCache(state)
        }
    }

    private fun encodeGeoCache(state: GeoCacheState): String {
        val root = JSONObject()
        root.put("lastExitIp", state.lastExitIp)
        val byIpObj = JSONObject()
        for ((ip, info) in state.byIp.entries.take(64)) {
            byIpObj.put(ip, encodeGeoInfo(info))
        }
        val byRouteObj = JSONObject()
        for ((route, info) in state.byRoute.entries.take(64)) {
            byRouteObj.put(route, encodeGeoInfo(info))
        }
        root.put("byIp", byIpObj)
        root.put("byRoute", byRouteObj)
        return root.toString()
    }

    private fun encodeGeoInfo(info: GeoLocationInfo, depth: Int = 0): JSONObject = JSONObject().apply {
        put("countryCode", info.countryCode)
        put("countryNameEn", info.countryNameEn)
        put("countryNameFa", info.countryNameFa)
        put("flagEmoji", info.flagEmoji)
        put("city", info.city)
        put("ip", info.ip)
        if (info.colo.isNotBlank()) put("colo", info.colo)
        if (depth == 0 && info.secondary != null) {
            put("secondary", encodeGeoInfo(info.secondary, depth + 1))
        }
    }

    private fun decodeGeoCache(raw: String?): GeoCacheState {
        if (raw.isNullOrBlank()) return GeoCacheState()
        return runCatching {
            val root = JSONObject(raw)
            val lastExitIp = root.optString("lastExitIp").trim()
            val byIp = LinkedHashMap<String, GeoLocationInfo>()
            root.optJSONObject("byIp")?.let { obj ->
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val entry = obj.optJSONObject(k)?.let { decodeGeoInfo(it) }
                    if (entry != null) byIp[k] = entry
                }
            }
            val byRoute = LinkedHashMap<String, GeoLocationInfo>()
            root.optJSONObject("byRoute")?.let { obj ->
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val entry = obj.optJSONObject(k)?.let { decodeGeoInfo(it) }
                    if (entry != null) byRoute[k] = entry
                }
            }
            GeoCacheState(byIp = byIp, byRoute = byRoute, lastExitIp = lastExitIp)
        }.getOrDefault(GeoCacheState())
    }

    private fun decodeGeoInfo(obj: JSONObject, depth: Int = 0): GeoLocationInfo? {
        val code = obj.optString("countryCode").trim()
        if (code.length != 2) return null
        val secondary = if (depth == 0) {
            obj.optJSONObject("secondary")?.let { decodeGeoInfo(it, depth + 1) }
        } else {
            null
        }
        return GeoLocationInfo(
            countryCode = code,
            countryNameEn = obj.optString("countryNameEn").trim(),
            countryNameFa = obj.optString("countryNameFa").trim(),
            flagEmoji = obj.optString("flagEmoji").ifBlank { "🌐" },
            city = obj.optString("city").trim(),
            ip = obj.optString("ip").trim(),
            colo = obj.optString("colo").trim(),
            secondary = secondary
        )
    }

    private fun decode(prefs: Preferences): StoredSettings {
        val rawProfiles = prefs[Keys.PROFILES_JSON]
        val profiles = if (rawProfiles == null) {
            emptyList()
        } else {
            decodeProfiles(rawProfiles)
        }
        val subscriptions = decodeSubscriptions(prefs[Keys.SUBSCRIPTIONS_JSON])
        val storedActiveId = prefs[Keys.ACTIVE_PROFILE_ID].orEmpty()
        val activeId = if (profiles.any { it.id == storedActiveId }) {
            storedActiveId
        } else {
            profiles.firstOrNull()?.id.orEmpty()
        }
        val rawPkgs = prefs[Keys.PER_APP_PACKAGES]
        val pkgSet = buildSet {
            if (!rawPkgs.isNullOrBlank()) {
                runCatching {
                    val arr = JSONArray(rawPkgs)
                    for (i in 0 until arr.length()) {
                        val s = arr.optString(i).trim()
                        if (s.isNotEmpty()) add(s)
                    }
                }
            }
        }
        val upstreamType = UpstreamProxyType.fromId(prefs[Keys.UPSTREAM_TYPE])
        val defaultUpstreamPort = if (upstreamType == UpstreamProxyType.SOCKS5) {
            UpstreamProxyConfig.DEFAULT_SOCKS_UPSTREAM_PORT
        } else {
            UpstreamProxyConfig.DEFAULT_HTTP_UPSTREAM_PORT
        }
        val upstreamConfig = UpstreamProxyConfig(
            enabled = prefs[Keys.UPSTREAM_ENABLED] ?: false,
            type = upstreamType,
            host = prefs[Keys.UPSTREAM_HOST].orEmpty().trim(),
            port = (prefs[Keys.UPSTREAM_PORT] ?: defaultUpstreamPort).coerceIn(1, 65535),
            username = prefs[Keys.UPSTREAM_USERNAME].orEmpty(),
            password = prefs[Keys.UPSTREAM_PASSWORD].orEmpty(),
            httpRelayMode = prefs[Keys.UPSTREAM_HTTP_RELAY] ?: false,
            allowInsecureTls = prefs[Keys.UPSTREAM_ALLOW_INSECURE_TLS] ?: false
        )
        return StoredSettings(
            profiles = profiles,
            subscriptions = subscriptions,
            activeProfileId = activeId,
            tunnelMode = TunnelMode.fromId(prefs[Keys.TUNNEL_MODE]),
            allowLan = prefs[Keys.ALLOW_LAN] ?: false,
            upstreamProxy = upstreamConfig,
            perAppMode = PerAppMode.fromId(prefs[Keys.PER_APP_MODE]),
            perAppPackages = pkgSet,
            themePref = ThemePref.fromId(prefs[Keys.THEME_PREF]),
            colorTheme = AppColorTheme.fromId(prefs[Keys.COLOR_THEME]),
            lang = AppLang.fromId(prefs[Keys.LANG])
        )
    }

    private fun encodeSubscriptions(subscriptions: List<SubscriptionGroup>): String {
        val arr = JSONArray()
        for (s in subscriptions) {
            arr.put(
                JSONObject().apply {
                    put("id", s.id)
                    put("name", s.name)
                    put("url", s.url)
                    put("lastUpdatedMs", s.lastUpdatedMs)
                }
            )
        }
        return arr.toString()
    }

    private fun decodeSubscriptions(raw: String?): List<SubscriptionGroup> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id").trim()
                    val name = obj.optString("name").trim()
                    if (id.isEmpty() || name.isEmpty()) continue
                    add(
                        SubscriptionGroup(
                            id = id,
                            name = name,
                            url = obj.optString("url").trim(),
                            lastUpdatedMs = obj.optLong("lastUpdatedMs", 0L)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun encodeProfiles(profiles: List<VpnProfile>): String {
        val arr = JSONArray()
        for (p in profiles) {
            arr.put(
                JSONObject().apply {
                    put("id", p.id)
                    put("name", p.name)
                    put("uuid", p.uuid)
                    put("workerHost", p.workerHost)
                    put("workerUrl", p.workerUrl)
                    put("cleanIp", p.cleanIp)
                    put("useCleanIp", p.useCleanIp)
                    put("socksPort", p.socksPort)
                    put("subprotocol", p.subprotocol)
                    put("dnsServer", p.dnsServer)
                    put("protocol", p.protocol.id)
                    put("proxyIp", p.proxyIp)
                    put("proxyDomain", p.proxyDomain)
                    put("subscriptionId", p.subscriptionId)
                }
            )
        }
        return arr.toString()
    }

    private fun decodeProfiles(raw: String): List<VpnProfile> {
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id").ifBlank { java.util.UUID.randomUUID().toString() }
                    if (id == VpnProfile.LEGACY_DEFAULT_ID) continue
                    val host = obj.optString("workerHost").trim()
                    val url = obj.optString("workerUrl").trim()
                    val uuid = obj.optString("uuid").trim()
                    if (uuid.isEmpty() || (host.isEmpty() && url.isEmpty())) continue
                    val protocol = AmirProtocolType.fromId(obj.optString("protocol"))
                    add(
                        VpnProfile(
                            id = id,
                            name = obj.optString("name").ifBlank { "${protocol.displayName} Config" },
                            uuid = uuid,
                            workerHost = host.ifEmpty { com.example.model.AmirConfigCodec.extractHost(url) },
                            workerUrl = url.ifEmpty { "wss://$host/" },
                            cleanIp = obj.optString("cleanIp").trim(),
                            useCleanIp = obj.optBoolean("useCleanIp", true),
                            socksPort = obj.optInt("socksPort", VpnProfile.DEFAULT_SOCKS_PORT).coerceIn(1024, 65535),
                            subprotocol = obj.optString("subprotocol").ifBlank { VpnProfile.DEFAULT_SUBPROTO },
                            dnsServer = obj.optString("dnsServer").ifBlank { VpnProfile.DEFAULT_DNS },
                            protocol = protocol,
                            proxyIp = obj.optString("proxyIp").trim(),
                            proxyDomain = obj.optString("proxyDomain").trim().ifBlank { VpnProfile.DEFAULT_PROXY_DOMAIN },
                            subscriptionId = obj.optString("subscriptionId").trim()
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }
}

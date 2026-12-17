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
import com.example.model.TlsFragmentConfig
import com.example.model.TlsFragmentMode
import com.example.model.TunnelMode
import com.example.model.UpstreamProxyConfig
import com.example.model.UpstreamProxyType
import com.example.model.VpnProfile
import com.example.model.WebCamouflageConfig
import com.example.model.WebCamouflageLevel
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
    val localSocksPort: Int = VpnProfile.DEFAULT_SOCKS_PORT,
    val localHttpPort: Int = VpnProfile.DEFAULT_HTTP_PORT,
    val allowLan: Boolean = false,
    val bypassIran: Boolean = false,
    val autoReconnect: Boolean = true,
    val autoFailover: Boolean = false,
    val upstreamProxy: UpstreamProxyConfig = UpstreamProxyConfig(),
    val tlsFragment: TlsFragmentConfig = TlsFragmentConfig(),
    val webCamouflage: WebCamouflageConfig = WebCamouflageConfig(),
    val perAppMode: PerAppMode = PerAppMode.ALL,
    val perAppPackages: Set<String> = emptySet(),
    val themePref: ThemePref = ThemePref.SYSTEM,
    val colorTheme: AppColorTheme = AppColorTheme.PUMPKIN,
    val lang: AppLang = AppLang.FA
) {
    val activeProfile: VpnProfile?
        get() = profiles.firstOrNull { it.id == activeProfileId } ?: profiles.firstOrNull()
}

data class BackupRestoreSummary(
    val profileCount: Int,
    val subscriptionCount: Int
)

class VpnPrefsRepo(private val context: Context) {

    private object Keys {
        val PROFILES_JSON = stringPreferencesKey("profiles_json")
        val SUBSCRIPTIONS_JSON = stringPreferencesKey("subscriptions_json")
        val ACTIVE_PROFILE_ID = stringPreferencesKey("active_profile_id")
        val TUNNEL_MODE = stringPreferencesKey("tunnel_mode")
        val LOCAL_SOCKS_PORT = intPreferencesKey("local_socks_port")
        val LOCAL_HTTP_PORT = intPreferencesKey("local_http_port")
        val ALLOW_LAN = booleanPreferencesKey("allow_lan")
        val BYPASS_IRAN = booleanPreferencesKey("bypass_iran")
        val AUTO_RECONNECT = booleanPreferencesKey("auto_reconnect")
        val AUTO_FAILOVER = booleanPreferencesKey("auto_failover")
        val UPSTREAM_ENABLED = booleanPreferencesKey("upstream_enabled")
        val UPSTREAM_TYPE = stringPreferencesKey("upstream_type")
        val UPSTREAM_HOST = stringPreferencesKey("upstream_host")
        val UPSTREAM_PORT = intPreferencesKey("upstream_port")
        val UPSTREAM_USERNAME = stringPreferencesKey("upstream_username")
        val UPSTREAM_PASSWORD = stringPreferencesKey("upstream_password")
        val TLS_FRAGMENT_ENABLED = booleanPreferencesKey("tls_fragment_enabled")
        val TLS_FRAGMENT_MODE = stringPreferencesKey("tls_fragment_mode")
        val TLS_FRAGMENT_LEN_MIN = intPreferencesKey("tls_fragment_len_min")
        val TLS_FRAGMENT_LEN_MAX = intPreferencesKey("tls_fragment_len_max")
        val TLS_FRAGMENT_INT_MIN = intPreferencesKey("tls_fragment_int_min")
        val TLS_FRAGMENT_INT_MAX = intPreferencesKey("tls_fragment_int_max")
        val WEB_CAMO_ENABLED = booleanPreferencesKey("web_camo_enabled")
        val WEB_CAMO_LEVEL = stringPreferencesKey("web_camo_level")
        val WEB_CAMO_COVER_TRAFFIC = booleanPreferencesKey("web_camo_cover_traffic")
        val WEB_CAMO_SHAPE_PACKETS = booleanPreferencesKey("web_camo_shape_packets")
        val WEB_CAMO_RECYCLE_POOL = booleanPreferencesKey("web_camo_recycle_pool")
        val WEB_CAMO_COVER_PATH = stringPreferencesKey("web_camo_cover_path")
        val WEB_CAMO_SNI_SPLIT = booleanPreferencesKey("web_camo_sni_split")
        val WEB_CAMO_HEDGED_RACE = booleanPreferencesKey("web_camo_hedged_race")
        val WEB_CAMO_SUBNET_DIVERSITY = booleanPreferencesKey("web_camo_subnet_diversity")
        val WEB_CAMO_IPV6_ESCAPE = booleanPreferencesKey("web_camo_ipv6_escape")
        val WEB_CAMO_FORCE_SNI_SPLIT = booleanPreferencesKey("web_camo_force_sni_split")
        val WEB_CAMO_ADAPTIVE_QUARANTINE = booleanPreferencesKey("web_camo_adaptive_quarantine")
        val WEB_CAMO_HYDRA_STRIPING = booleanPreferencesKey("web_camo_hydra_striping")
        val WEB_CAMO_MSS_UPLOAD_SHIELD = booleanPreferencesKey("web_camo_mss_upload_shield")
        val WEB_CAMO_SAME_SOCKET_PRELUDE = booleanPreferencesKey("web_camo_same_socket_prelude")
        val WEB_CAMO_GHOST_MORPHING = booleanPreferencesKey("web_camo_ghost_morphing")
        val WEB_CAMO_ZAPRET_BYTE1 = booleanPreferencesKey("web_camo_zapret_byte1")
        val WEB_CAMO_CF_MULTI_PORT_HOP = booleanPreferencesKey("web_camo_cf_multi_port_hop")
        val WEB_CAMO_NOVA_H2_STREAM = booleanPreferencesKey("web_camo_nova_h2_stream")
        val WEB_CAMO_HYBRID_TCP_DESYNC = booleanPreferencesKey("web_camo_hybrid_tcp_desync")
        val WEB_CAMO_SPEEDTEST_TLS_MIMIC = booleanPreferencesKey("web_camo_speedtest_tls_mimic")
        val WEB_CAMO_CASE_MUTATED_SNI = booleanPreferencesKey("web_camo_case_mutated_sni")
        val WEB_CAMO_DIRECT_FRONTING = booleanPreferencesKey("web_camo_direct_fronting")
        val WEB_CAMO_FRONTING_SNI = stringPreferencesKey("web_camo_fronting_sni")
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

    suspend fun setProfileNat64Prefix(profileId: String, nat64Prefix: String) {
        context.vpnPrefsDataStore.edit { prefs ->
            val current = decode(prefs)
            val list = current.profiles.map { p ->
                if (p.id == profileId) {
                    p.copy(nat64Prefix = nat64Prefix.trim())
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

    suspend fun deleteProfiles(profileIds: Set<String>) {
        if (profileIds.isEmpty()) return
        context.vpnPrefsDataStore.edit { prefs ->
            val current = decode(prefs)
            val remaining = current.profiles.filterNot { it.id in profileIds }
            prefs[Keys.PROFILES_JSON] = encodeProfiles(remaining)
            if (current.activeProfileId in profileIds || remaining.none { it.id == current.activeProfileId }) {
                prefs[Keys.ACTIVE_PROFILE_ID] = remaining.firstOrNull()?.id.orEmpty()
            }
        }
    }

    suspend fun reorderProfiles(orderedIds: List<String>) {
        if (orderedIds.isEmpty()) return
        context.vpnPrefsDataStore.edit { prefs ->
            val current = decode(prefs)
            val byId = current.profiles.associateBy { it.id }
            val ordered = ArrayList<VpnProfile>(current.profiles.size)
            val seen = HashSet<String>(current.profiles.size)
            for (id in orderedIds) {
                val p = byId[id] ?: continue
                if (seen.add(id)) ordered.add(p)
            }
            for (p in current.profiles) {
                if (seen.add(p.id)) ordered.add(p)
            }
            prefs[Keys.PROFILES_JSON] = encodeProfiles(ordered)
        }
    }

    suspend fun applyCleanIp(cleanIp: String, targetProfileIds: Set<String>?) {
        val trimmed = cleanIp.trim()
        if (trimmed.isEmpty()) return
        context.vpnPrefsDataStore.edit { prefs ->
            val current = decode(prefs)
            val updated = current.profiles.map { p ->
                if (targetProfileIds == null || p.id in targetProfileIds) {
                    p.copy(cleanIp = trimmed, useCleanIp = true)
                } else {
                    p
                }
            }
            prefs[Keys.PROFILES_JSON] = encodeProfiles(updated)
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

    suspend fun setLocalPorts(socksPort: Int, httpPort: Int) {
        val safeSocks = socksPort.coerceIn(1024, 65535)
        var safeHttp = httpPort.coerceIn(1024, 65535)
        if (safeHttp == safeSocks) {
            safeHttp = if (safeSocks > 1024) safeSocks - 1 else safeSocks + 1
        }
        context.vpnPrefsDataStore.edit { prefs ->
            prefs[Keys.LOCAL_SOCKS_PORT] = safeSocks
            prefs[Keys.LOCAL_HTTP_PORT] = safeHttp
        }
    }

    suspend fun setAllowLan(allowLan: Boolean) {
        context.vpnPrefsDataStore.edit { prefs ->
            prefs[Keys.ALLOW_LAN] = allowLan
        }
    }

    suspend fun setBypassIran(bypassIran: Boolean) {
        context.vpnPrefsDataStore.edit { prefs ->
            prefs[Keys.BYPASS_IRAN] = bypassIran
        }
    }

    suspend fun setAutoReconnect(autoReconnect: Boolean) {
        context.vpnPrefsDataStore.edit { prefs ->
            prefs[Keys.AUTO_RECONNECT] = autoReconnect
        }
    }

    suspend fun setAutoFailover(autoFailover: Boolean) {
        context.vpnPrefsDataStore.edit { prefs ->
            prefs[Keys.AUTO_FAILOVER] = autoFailover
        }
    }

    suspend fun exportBackupJson(): String {
        val current = getCurrentSettings()
        return encodeBackup(current)
    }

    suspend fun importBackupJson(rawJson: String): Result<BackupRestoreSummary> {
        val decoded = decodeBackup(rawJson).getOrElse { return Result.failure(it) }
        context.vpnPrefsDataStore.edit { prefs ->
            prefs[Keys.PROFILES_JSON] = encodeProfiles(decoded.profiles)
            prefs[Keys.SUBSCRIPTIONS_JSON] = encodeSubscriptions(decoded.subscriptions)
            prefs[Keys.ACTIVE_PROFILE_ID] = decoded.activeProfileId
            prefs[Keys.TUNNEL_MODE] = decoded.tunnelMode.id
            prefs[Keys.LOCAL_SOCKS_PORT] = decoded.localSocksPort.coerceIn(1024, 65535)
            prefs[Keys.LOCAL_HTTP_PORT] = decoded.localHttpPort.coerceIn(1024, 65535)
            prefs[Keys.ALLOW_LAN] = decoded.allowLan
            prefs[Keys.BYPASS_IRAN] = decoded.bypassIran
            prefs[Keys.AUTO_RECONNECT] = decoded.autoReconnect
            prefs[Keys.AUTO_FAILOVER] = decoded.autoFailover
            prefs[Keys.UPSTREAM_ENABLED] = decoded.upstreamProxy.enabled
            prefs[Keys.UPSTREAM_TYPE] = decoded.upstreamProxy.type.id
            prefs[Keys.UPSTREAM_HOST] = decoded.upstreamProxy.host.trim()
            prefs[Keys.UPSTREAM_PORT] = decoded.upstreamProxy.port.coerceIn(1, 65535)
            prefs[Keys.UPSTREAM_USERNAME] = decoded.upstreamProxy.username
            prefs[Keys.UPSTREAM_PASSWORD] = decoded.upstreamProxy.password
            val normFrag = decoded.tlsFragment.normalized()
            prefs[Keys.TLS_FRAGMENT_ENABLED] = normFrag.enabled
            prefs[Keys.TLS_FRAGMENT_MODE] = normFrag.mode.id
            prefs[Keys.TLS_FRAGMENT_LEN_MIN] = normFrag.lengthMin
            prefs[Keys.TLS_FRAGMENT_LEN_MAX] = normFrag.lengthMax
            prefs[Keys.TLS_FRAGMENT_INT_MIN] = normFrag.intervalMinMs
            prefs[Keys.TLS_FRAGMENT_INT_MAX] = normFrag.intervalMaxMs
            val camo = decoded.webCamouflage
            prefs[Keys.WEB_CAMO_ENABLED] = camo.enabled
            prefs[Keys.WEB_CAMO_LEVEL] = camo.level.id
            prefs[Keys.WEB_CAMO_COVER_TRAFFIC] = camo.sendCoverTraffic
            prefs[Keys.WEB_CAMO_SHAPE_PACKETS] = camo.shapePackets
            prefs[Keys.WEB_CAMO_RECYCLE_POOL] = camo.recycleIdlePool
            prefs[Keys.WEB_CAMO_COVER_PATH] = camo.normalizedCoverPath()
            prefs[Keys.WEB_CAMO_SNI_SPLIT] = camo.sniSurgicalSplit
            prefs[Keys.WEB_CAMO_HEDGED_RACE] = camo.hedgedRace
            prefs[Keys.WEB_CAMO_SUBNET_DIVERSITY] = camo.subnetDiversity
            prefs[Keys.WEB_CAMO_IPV6_ESCAPE] = camo.ipv6Escape
            prefs[Keys.WEB_CAMO_FORCE_SNI_SPLIT] = camo.forceSniSplit
            prefs[Keys.WEB_CAMO_ADAPTIVE_QUARANTINE] = camo.adaptiveIpQuarantine
            prefs[Keys.WEB_CAMO_HYDRA_STRIPING] = camo.hydraEdgeStriping
            prefs[Keys.WEB_CAMO_MSS_UPLOAD_SHIELD] = camo.mssUploadShield
            prefs[Keys.WEB_CAMO_SAME_SOCKET_PRELUDE] = camo.sameSocketWebPrelude
            prefs[Keys.WEB_CAMO_GHOST_MORPHING] = camo.ghostTlsMorphing
            prefs[Keys.WEB_CAMO_ZAPRET_BYTE1] = camo.zapretByte1Split
            prefs[Keys.WEB_CAMO_CF_MULTI_PORT_HOP] = camo.cfMultiPortHop
            prefs[Keys.WEB_CAMO_NOVA_H2_STREAM] = camo.novaHttp2Stream
            prefs[Keys.WEB_CAMO_HYBRID_TCP_DESYNC] = camo.hybridTcpDesync
            prefs[Keys.WEB_CAMO_SPEEDTEST_TLS_MIMIC] = camo.speedtestTlsMimic
            prefs[Keys.WEB_CAMO_CASE_MUTATED_SNI] = camo.caseMutatedSni
            prefs[Keys.WEB_CAMO_DIRECT_FRONTING] = camo.enableDirectFronting
            prefs[Keys.WEB_CAMO_FRONTING_SNI] = camo.frontingSni.trim()
            prefs[Keys.PER_APP_MODE] = decoded.perAppMode.id
            prefs[Keys.PER_APP_PACKAGES] = JSONArray(decoded.perAppPackages.sorted()).toString()
            prefs[Keys.THEME_PREF] = decoded.themePref.id
            prefs[Keys.COLOR_THEME] = decoded.colorTheme.id
            prefs[Keys.LANG] = decoded.lang.id
        }
        return Result.success(
            BackupRestoreSummary(
                profileCount = decoded.profiles.size,
                subscriptionCount = decoded.subscriptions.size
            )
        )
    }

    suspend fun setUpstreamProxy(config: UpstreamProxyConfig) {
        context.vpnPrefsDataStore.edit { prefs ->
            prefs[Keys.UPSTREAM_ENABLED] = config.enabled
            prefs[Keys.UPSTREAM_TYPE] = config.type.id
            prefs[Keys.UPSTREAM_HOST] = config.host.trim()
            prefs[Keys.UPSTREAM_PORT] = config.port.coerceIn(1, 65535)
            prefs[Keys.UPSTREAM_USERNAME] = config.username
            prefs[Keys.UPSTREAM_PASSWORD] = config.password
        }
    }

    suspend fun setUpstreamProxyEnabled(enabled: Boolean) {
        context.vpnPrefsDataStore.edit { prefs ->
            prefs[Keys.UPSTREAM_ENABLED] = enabled
        }
    }

    suspend fun setTlsFragment(config: TlsFragmentConfig) {
        val norm = config.normalized()
        context.vpnPrefsDataStore.edit { prefs ->
            prefs[Keys.TLS_FRAGMENT_ENABLED] = norm.enabled
            prefs[Keys.TLS_FRAGMENT_MODE] = norm.mode.id
            prefs[Keys.TLS_FRAGMENT_LEN_MIN] = norm.lengthMin
            prefs[Keys.TLS_FRAGMENT_LEN_MAX] = norm.lengthMax
            prefs[Keys.TLS_FRAGMENT_INT_MIN] = norm.intervalMinMs
            prefs[Keys.TLS_FRAGMENT_INT_MAX] = norm.intervalMaxMs
        }
    }

    suspend fun setTlsFragmentEnabled(enabled: Boolean) {
        context.vpnPrefsDataStore.edit { prefs ->
            prefs[Keys.TLS_FRAGMENT_ENABLED] = enabled
        }
    }

    suspend fun setWebCamouflage(config: WebCamouflageConfig) {
        context.vpnPrefsDataStore.edit { prefs ->
            prefs[Keys.WEB_CAMO_ENABLED] = config.enabled
            prefs[Keys.WEB_CAMO_LEVEL] = config.level.id
            prefs[Keys.WEB_CAMO_COVER_TRAFFIC] = config.sendCoverTraffic
            prefs[Keys.WEB_CAMO_SHAPE_PACKETS] = config.shapePackets
            prefs[Keys.WEB_CAMO_RECYCLE_POOL] = config.recycleIdlePool
            prefs[Keys.WEB_CAMO_COVER_PATH] = config.normalizedCoverPath()
            prefs[Keys.WEB_CAMO_SNI_SPLIT] = config.sniSurgicalSplit
            prefs[Keys.WEB_CAMO_HEDGED_RACE] = config.hedgedRace
            prefs[Keys.WEB_CAMO_SUBNET_DIVERSITY] = config.subnetDiversity
            prefs[Keys.WEB_CAMO_IPV6_ESCAPE] = config.ipv6Escape
            prefs[Keys.WEB_CAMO_FORCE_SNI_SPLIT] = config.forceSniSplit
            prefs[Keys.WEB_CAMO_ADAPTIVE_QUARANTINE] = config.adaptiveIpQuarantine
            prefs[Keys.WEB_CAMO_HYDRA_STRIPING] = config.hydraEdgeStriping
            prefs[Keys.WEB_CAMO_MSS_UPLOAD_SHIELD] = config.mssUploadShield
            prefs[Keys.WEB_CAMO_SAME_SOCKET_PRELUDE] = config.sameSocketWebPrelude
            prefs[Keys.WEB_CAMO_GHOST_MORPHING] = config.ghostTlsMorphing
            prefs[Keys.WEB_CAMO_ZAPRET_BYTE1] = config.zapretByte1Split
            prefs[Keys.WEB_CAMO_CF_MULTI_PORT_HOP] = config.cfMultiPortHop
            prefs[Keys.WEB_CAMO_NOVA_H2_STREAM] = config.novaHttp2Stream
            prefs[Keys.WEB_CAMO_HYBRID_TCP_DESYNC] = config.hybridTcpDesync
            prefs[Keys.WEB_CAMO_SPEEDTEST_TLS_MIMIC] = config.speedtestTlsMimic
            prefs[Keys.WEB_CAMO_CASE_MUTATED_SNI] = config.caseMutatedSni
            prefs[Keys.WEB_CAMO_DIRECT_FRONTING] = config.enableDirectFronting
            prefs[Keys.WEB_CAMO_FRONTING_SNI] = config.frontingSni.trim()
        }
    }

    suspend fun setWebCamouflageEnabled(enabled: Boolean) {
        context.vpnPrefsDataStore.edit { prefs ->
            prefs[Keys.WEB_CAMO_ENABLED] = enabled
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
            password = prefs[Keys.UPSTREAM_PASSWORD].orEmpty()
        )
        val tlsFragmentConfig = TlsFragmentConfig(
            enabled = prefs[Keys.TLS_FRAGMENT_ENABLED] ?: false,
            mode = TlsFragmentMode.fromId(prefs[Keys.TLS_FRAGMENT_MODE]),
            lengthMin = prefs[Keys.TLS_FRAGMENT_LEN_MIN] ?: TlsFragmentConfig.DEFAULT_LENGTH_MIN,
            lengthMax = prefs[Keys.TLS_FRAGMENT_LEN_MAX] ?: TlsFragmentConfig.DEFAULT_LENGTH_MAX,
            intervalMinMs = prefs[Keys.TLS_FRAGMENT_INT_MIN] ?: TlsFragmentConfig.DEFAULT_INTERVAL_MIN_MS,
            intervalMaxMs = prefs[Keys.TLS_FRAGMENT_INT_MAX] ?: TlsFragmentConfig.DEFAULT_INTERVAL_MAX_MS
        ).normalized()
        val webCamoConfig = WebCamouflageConfig(
            enabled = prefs[Keys.WEB_CAMO_ENABLED] ?: false,
            level = prefs[Keys.WEB_CAMO_LEVEL]?.let { WebCamouflageLevel.fromId(it) } ?: WebCamouflageLevel.AUTO,
            sendCoverTraffic = prefs[Keys.WEB_CAMO_COVER_TRAFFIC] ?: false,
            shapePackets = prefs[Keys.WEB_CAMO_SHAPE_PACKETS] ?: true,
            recycleIdlePool = prefs[Keys.WEB_CAMO_RECYCLE_POOL] ?: true,
            customCoverPath = prefs[Keys.WEB_CAMO_COVER_PATH].orEmpty(),
            sniSurgicalSplit = prefs[Keys.WEB_CAMO_SNI_SPLIT] ?: true,
            hedgedRace = prefs[Keys.WEB_CAMO_HEDGED_RACE] ?: true,
            subnetDiversity = prefs[Keys.WEB_CAMO_SUBNET_DIVERSITY] ?: true,
            ipv6Escape = prefs[Keys.WEB_CAMO_IPV6_ESCAPE] ?: true,
            adaptiveIpQuarantine = prefs[Keys.WEB_CAMO_ADAPTIVE_QUARANTINE] ?: true,
            forceSniSplit = prefs[Keys.WEB_CAMO_FORCE_SNI_SPLIT] ?: false,
            hydraEdgeStriping = prefs[Keys.WEB_CAMO_HYDRA_STRIPING] ?: true,
            mssUploadShield = prefs[Keys.WEB_CAMO_MSS_UPLOAD_SHIELD] ?: false,
            sameSocketWebPrelude = prefs[Keys.WEB_CAMO_SAME_SOCKET_PRELUDE] ?: true,
            ghostTlsMorphing = prefs[Keys.WEB_CAMO_GHOST_MORPHING] ?: true,
            zapretByte1Split = prefs[Keys.WEB_CAMO_ZAPRET_BYTE1] ?: false,
            cfMultiPortHop = prefs[Keys.WEB_CAMO_CF_MULTI_PORT_HOP] ?: true,
            novaHttp2Stream = prefs[Keys.WEB_CAMO_NOVA_H2_STREAM] ?: false,
            hybridTcpDesync = prefs[Keys.WEB_CAMO_HYBRID_TCP_DESYNC] ?: false,
            speedtestTlsMimic = prefs[Keys.WEB_CAMO_SPEEDTEST_TLS_MIMIC] ?: true,
            caseMutatedSni = prefs[Keys.WEB_CAMO_CASE_MUTATED_SNI] ?: true,
            enableDirectFronting = prefs[Keys.WEB_CAMO_DIRECT_FRONTING] ?: false,
            frontingSni = prefs[Keys.WEB_CAMO_FRONTING_SNI].orEmpty()
        )
        val rawSocks = (prefs[Keys.LOCAL_SOCKS_PORT] ?: VpnProfile.DEFAULT_SOCKS_PORT).coerceIn(1024, 65535)
        val rawHttp = (prefs[Keys.LOCAL_HTTP_PORT] ?: VpnProfile.DEFAULT_HTTP_PORT).coerceIn(1024, 65535)
        val safeHttp = if (rawHttp == rawSocks) {
            if (rawSocks > 1024) rawSocks - 1 else rawSocks + 1
        } else {
            rawHttp
        }
        return StoredSettings(
            profiles = profiles,
            subscriptions = subscriptions,
            activeProfileId = activeId,
            tunnelMode = TunnelMode.fromId(prefs[Keys.TUNNEL_MODE]),
            localSocksPort = rawSocks,
            localHttpPort = safeHttp,
            allowLan = prefs[Keys.ALLOW_LAN] ?: false,
            bypassIran = prefs[Keys.BYPASS_IRAN] ?: false,
            autoReconnect = prefs[Keys.AUTO_RECONNECT] ?: true,
            autoFailover = prefs[Keys.AUTO_FAILOVER] ?: false,
            upstreamProxy = upstreamConfig,
            tlsFragment = tlsFragmentConfig,
            webCamouflage = webCamoConfig,
            perAppMode = PerAppMode.fromId(prefs[Keys.PER_APP_MODE]),
            perAppPackages = pkgSet,
            themePref = ThemePref.fromId(prefs[Keys.THEME_PREF]),
            colorTheme = AppColorTheme.fromId(prefs[Keys.COLOR_THEME]),
            lang = AppLang.fromId(prefs[Keys.LANG])
        )
    }

    companion object {
        private const val BACKUP_FORMAT_VERSION = 1

        fun encodeBackup(settings: StoredSettings): String {
            val root = JSONObject()
            root.put("app", "PalaNG")
            root.put("version", BACKUP_FORMAT_VERSION)
            root.put("exportedAtMs", System.currentTimeMillis())
            root.put("activeProfileId", settings.activeProfileId)
            root.put("tunnelMode", settings.tunnelMode.id)
            root.put("localSocksPort", settings.localSocksPort)
            root.put("localHttpPort", settings.localHttpPort)
            root.put("allowLan", settings.allowLan)
            root.put("bypassIran", settings.bypassIran)
            root.put("autoReconnect", settings.autoReconnect)
            root.put("autoFailover", settings.autoFailover)
            root.put("perAppMode", settings.perAppMode.id)
            root.put("perAppPackages", JSONArray(settings.perAppPackages.sorted()))
            root.put("themePref", settings.themePref.id)
            root.put("colorTheme", settings.colorTheme.id)
            root.put("lang", settings.lang.id)
            root.put(
                "upstreamProxy",
                JSONObject().apply {
                    put("enabled", settings.upstreamProxy.enabled)
                    put("type", settings.upstreamProxy.type.id)
                    put("host", settings.upstreamProxy.host)
                    put("port", settings.upstreamProxy.port)
                    put("username", settings.upstreamProxy.username)
                    put("password", settings.upstreamProxy.password)
                }
            )
            val normFrag = settings.tlsFragment.normalized()
            root.put(
                "tlsFragment",
                JSONObject().apply {
                    put("enabled", normFrag.enabled)
                    put("mode", normFrag.mode.id)
                    put("lengthMin", normFrag.lengthMin)
                    put("lengthMax", normFrag.lengthMax)
                    put("intervalMinMs", normFrag.intervalMinMs)
                    put("intervalMaxMs", normFrag.intervalMaxMs)
                }
            )
            root.put(
                "webCamouflage",
                JSONObject().apply {
                    put("enabled", settings.webCamouflage.enabled)
                    put("level", settings.webCamouflage.level.id)
                    put("sendCoverTraffic", settings.webCamouflage.sendCoverTraffic)
                    put("shapePackets", settings.webCamouflage.shapePackets)
                    put("recycleIdlePool", settings.webCamouflage.recycleIdlePool)
                    put("customCoverPath", settings.webCamouflage.normalizedCoverPath())
                    put("sniSurgicalSplit", settings.webCamouflage.sniSurgicalSplit)
                    put("hedgedRace", settings.webCamouflage.hedgedRace)
                    put("subnetDiversity", settings.webCamouflage.subnetDiversity)
                    put("ipv6Escape", settings.webCamouflage.ipv6Escape)
                    put("forceSniSplit", settings.webCamouflage.forceSniSplit)
                    put("adaptiveIpQuarantine", settings.webCamouflage.adaptiveIpQuarantine)
                    put("hydraEdgeStriping", settings.webCamouflage.hydraEdgeStriping)
                    put("mssUploadShield", settings.webCamouflage.mssUploadShield)
                    put("sameSocketWebPrelude", settings.webCamouflage.sameSocketWebPrelude)
                    put("ghostTlsMorphing", settings.webCamouflage.ghostTlsMorphing)
                    put("zapretByte1Split", settings.webCamouflage.zapretByte1Split)
                    put("cfMultiPortHop", settings.webCamouflage.cfMultiPortHop)
                    put("novaHttp2Stream", settings.webCamouflage.novaHttp2Stream)
                    put("hybridTcpDesync", settings.webCamouflage.hybridTcpDesync)
                    put("speedtestTlsMimic", settings.webCamouflage.speedtestTlsMimic)
                    put("caseMutatedSni", settings.webCamouflage.caseMutatedSni)
                    put("enableDirectFronting", settings.webCamouflage.enableDirectFronting)
                    put("frontingSni", settings.webCamouflage.frontingSni.trim())
                }
            )
            root.put("subscriptions", JSONArray(encodeSubscriptions(settings.subscriptions)))
            root.put("profiles", JSONArray(encodeProfiles(settings.profiles)))
            return root.toString(2)
        }

        fun decodeBackup(rawJson: String): Result<StoredSettings> = runCatching {
            val trimmed = rawJson.trim()
            require(trimmed.startsWith("{")) { "Invalid backup file format" }
            val root = JSONObject(trimmed)
            val profilesArr = root.optJSONArray("profiles")
                ?: throw IllegalArgumentException("Backup file does not contain profiles")
            val profiles = decodeProfiles(profilesArr.toString())
            val subscriptions = root.optJSONArray("subscriptions")
                ?.let { decodeSubscriptions(it.toString()) }
                ?: emptyList()
            val storedActiveId = root.optString("activeProfileId").trim()
            val activeId = if (profiles.any { it.id == storedActiveId }) {
                storedActiveId
            } else {
                profiles.firstOrNull()?.id.orEmpty()
            }
            val pkgSet = buildSet {
                root.optJSONArray("perAppPackages")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val s = arr.optString(i).trim()
                        if (s.isNotEmpty()) add(s)
                    }
                }
            }
            val upObj = root.optJSONObject("upstreamProxy")
            val upType = UpstreamProxyType.fromId(upObj?.optString("type"))
            val defaultUpPort = if (upType == UpstreamProxyType.SOCKS5) {
                UpstreamProxyConfig.DEFAULT_SOCKS_UPSTREAM_PORT
            } else {
                UpstreamProxyConfig.DEFAULT_HTTP_UPSTREAM_PORT
            }
            val upstream = UpstreamProxyConfig(
                enabled = upObj?.optBoolean("enabled", false) ?: false,
                type = upType,
                host = upObj?.optString("host").orEmpty().trim(),
                port = (upObj?.optInt("port", defaultUpPort) ?: defaultUpPort).coerceIn(1, 65535),
                username = upObj?.optString("username").orEmpty(),
                password = upObj?.optString("password").orEmpty()
            )
            val fragObj = root.optJSONObject("tlsFragment")
            val restoredFrag = TlsFragmentConfig(
                enabled = fragObj?.optBoolean("enabled", false) ?: false,
                mode = TlsFragmentMode.fromId(fragObj?.optString("mode")),
                lengthMin = fragObj?.optInt("lengthMin", TlsFragmentConfig.DEFAULT_LENGTH_MIN)
                    ?: TlsFragmentConfig.DEFAULT_LENGTH_MIN,
                lengthMax = fragObj?.optInt("lengthMax", TlsFragmentConfig.DEFAULT_LENGTH_MAX)
                    ?: TlsFragmentConfig.DEFAULT_LENGTH_MAX,
                intervalMinMs = fragObj?.optInt("intervalMinMs", TlsFragmentConfig.DEFAULT_INTERVAL_MIN_MS)
                    ?: TlsFragmentConfig.DEFAULT_INTERVAL_MIN_MS,
                intervalMaxMs = fragObj?.optInt("intervalMaxMs", TlsFragmentConfig.DEFAULT_INTERVAL_MAX_MS)
                    ?: TlsFragmentConfig.DEFAULT_INTERVAL_MAX_MS
            ).normalized()
            val camoObj = root.optJSONObject("webCamouflage")
            val restoredCamo = WebCamouflageConfig(
                enabled = camoObj?.optBoolean("enabled", false) ?: false,
                level = camoObj?.optString("level")?.takeIf { it.isNotBlank() }
                    ?.let { WebCamouflageLevel.fromId(it) }
                    ?: WebCamouflageLevel.AUTO,
                sendCoverTraffic = camoObj?.optBoolean("sendCoverTraffic", false) ?: false,
                shapePackets = camoObj?.optBoolean("shapePackets", true) ?: true,
                recycleIdlePool = camoObj?.optBoolean("recycleIdlePool", true) ?: true,
                customCoverPath = camoObj?.optString("customCoverPath").orEmpty(),
                sniSurgicalSplit = camoObj?.optBoolean("sniSurgicalSplit", true) ?: true,
                hedgedRace = camoObj?.optBoolean("hedgedRace", true) ?: true,
                subnetDiversity = camoObj?.optBoolean("subnetDiversity", true) ?: true,
                ipv6Escape = camoObj?.optBoolean("ipv6Escape", true) ?: true,
                adaptiveIpQuarantine = camoObj?.optBoolean("adaptiveIpQuarantine", true) ?: true,
                forceSniSplit = camoObj?.optBoolean("forceSniSplit", false) ?: false,
                hydraEdgeStriping = camoObj?.optBoolean("hydraEdgeStriping", true) ?: true,
                mssUploadShield = camoObj?.optBoolean("mssUploadShield", false) ?: false,
                sameSocketWebPrelude = camoObj?.optBoolean("sameSocketWebPrelude", true) ?: true,
                ghostTlsMorphing = camoObj?.optBoolean("ghostTlsMorphing", true) ?: true,
                zapretByte1Split = camoObj?.optBoolean("zapretByte1Split", false) ?: false,
                cfMultiPortHop = camoObj?.optBoolean("cfMultiPortHop", true) ?: true,
                novaHttp2Stream = camoObj?.optBoolean("novaHttp2Stream", false) ?: false,
                hybridTcpDesync = camoObj?.optBoolean("hybridTcpDesync", false) ?: false,
                speedtestTlsMimic = camoObj?.optBoolean("speedtestTlsMimic", true) ?: true,
                caseMutatedSni = camoObj?.optBoolean("caseMutatedSni", true) ?: true,
                enableDirectFronting = camoObj?.optBoolean("enableDirectFronting", false) ?: false,
                frontingSni = camoObj?.optString("frontingSni").orEmpty()
            )
            val restoredSocks = root.optInt("localSocksPort", VpnProfile.DEFAULT_SOCKS_PORT).coerceIn(1024, 65535)
            val rawRestoredHttp = root.optInt("localHttpPort", VpnProfile.DEFAULT_HTTP_PORT).coerceIn(1024, 65535)
            val restoredHttp = if (rawRestoredHttp == restoredSocks) {
                if (restoredSocks > 1024) restoredSocks - 1 else restoredSocks + 1
            } else {
                rawRestoredHttp
            }
            StoredSettings(
                profiles = profiles,
                subscriptions = subscriptions,
                activeProfileId = activeId,
                tunnelMode = TunnelMode.fromId(root.optString("tunnelMode")),
                localSocksPort = restoredSocks,
                localHttpPort = restoredHttp,
                allowLan = root.optBoolean("allowLan", false),
                bypassIran = root.optBoolean("bypassIran", false),
                autoReconnect = root.optBoolean("autoReconnect", true),
                autoFailover = root.optBoolean("autoFailover", false),
                upstreamProxy = upstream,
                tlsFragment = restoredFrag,
                webCamouflage = restoredCamo,
                perAppMode = PerAppMode.fromId(root.optString("perAppMode")),
                perAppPackages = pkgSet,
                themePref = ThemePref.fromId(root.optString("themePref")),
                colorTheme = AppColorTheme.fromId(root.optString("colorTheme")),
                lang = AppLang.fromId(root.optString("lang"))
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
                        put("nat64Prefix", p.nat64Prefix)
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
                                nat64Prefix = obj.optString("nat64Prefix").trim(),
                                subscriptionId = obj.optString("subscriptionId").trim()
                            )
                        )
                    }
                }
            }.getOrDefault(emptyList())
        }
    }

}

package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.AppLanguage
import com.example.model.AppThemeMode
import com.example.model.PerAppProxyMode
import com.example.model.TunnelMode
import com.example.model.VpnProfile
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.vpnDataStore: DataStore<Preferences> by preferencesDataStore(name = "png_vpn_prefs_v2")

data class StoredVpnSettings(
    val profiles: List<VpnProfile> = emptyList(),
    val selectedProfileId: String = "",
    val tunnelMode: TunnelMode = TunnelMode.VPN_AND_SOCKS5,
    val language: AppLanguage = AppLanguage.PERSIAN,
    val themeMode: AppThemeMode = AppThemeMode.LIGHT,
    val perAppMode: PerAppProxyMode = PerAppProxyMode.ALL,
    val perAppPackages: Set<String> = emptySet()
) {
    val activeProfile: VpnProfile?
        get() = profiles.firstOrNull { it.id == selectedProfileId } ?: profiles.firstOrNull()
}

class VpnPreferencesRepository(private val context: Context) {

    private object Keys {
        val PROFILES_JSON = stringPreferencesKey("profiles_json")
        val SELECTED_PROFILE_ID = stringPreferencesKey("selected_profile_id")
        val TUNNEL_MODE = stringPreferencesKey("tunnel_mode")
        val APP_LANGUAGE = stringPreferencesKey("app_language")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val PER_APP_MODE = stringPreferencesKey("per_app_mode")
        val PER_APP_PACKAGES = stringSetPreferencesKey("per_app_packages")
    }

    val settingsFlow: Flow<StoredVpnSettings> = context.vpnDataStore.data.map { prefs ->
        val profiles = parseProfiles(prefs[Keys.PROFILES_JSON])
        val selectedId = prefs[Keys.SELECTED_PROFILE_ID].orEmpty()
        val resolvedSelectedId = if (profiles.any { it.id == selectedId }) {
            selectedId
        } else {
            profiles.firstOrNull()?.id.orEmpty()
        }
        StoredVpnSettings(
            profiles = profiles,
            selectedProfileId = resolvedSelectedId,
            tunnelMode = TunnelMode.fromId(prefs[Keys.TUNNEL_MODE]),
            language = AppLanguage.fromCode(prefs[Keys.APP_LANGUAGE]),
            themeMode = AppThemeMode.fromId(prefs[Keys.THEME_MODE]),
            perAppMode = PerAppProxyMode.fromId(prefs[Keys.PER_APP_MODE]),
            perAppPackages = prefs[Keys.PER_APP_PACKAGES] ?: emptySet()
        )
    }

    suspend fun getCurrentSettings(): StoredVpnSettings = settingsFlow.first()

    suspend fun selectProfile(profileId: String) {
        context.vpnDataStore.edit { prefs ->
            prefs[Keys.SELECTED_PROFILE_ID] = profileId
        }
    }

    suspend fun saveProfile(profile: VpnProfile) {
        context.vpnDataStore.edit { prefs ->
            val current = parseProfiles(prefs[Keys.PROFILES_JSON]).toMutableList()
            val idx = current.indexOfFirst { it.id == profile.id }
            if (idx >= 0) {
                current[idx] = profile
            } else {
                current.add(profile)
            }
            prefs[Keys.PROFILES_JSON] = encodeProfiles(current)
            prefs[Keys.SELECTED_PROFILE_ID] = profile.id
        }
    }

    suspend fun addProfiles(newProfiles: List<VpnProfile>) {
        if (newProfiles.isEmpty()) return
        context.vpnDataStore.edit { prefs ->
            val current = parseProfiles(prefs[Keys.PROFILES_JSON]).toMutableList()
            for (p in newProfiles) {
                current.add(p)
            }
            prefs[Keys.PROFILES_JSON] = encodeProfiles(current)
            prefs[Keys.SELECTED_PROFILE_ID] = newProfiles.last().id
        }
    }

    suspend fun deleteProfile(profileId: String) {
        context.vpnDataStore.edit { prefs ->
            val current = parseProfiles(prefs[Keys.PROFILES_JSON]).toMutableList()
            current.removeAll { it.id == profileId }
            prefs[Keys.PROFILES_JSON] = encodeProfiles(current)
            if (prefs[Keys.SELECTED_PROFILE_ID] == profileId) {
                prefs[Keys.SELECTED_PROFILE_ID] = current.firstOrNull()?.id.orEmpty()
            }
        }
    }

    suspend fun setTunnelMode(mode: TunnelMode) {
        context.vpnDataStore.edit { prefs ->
            prefs[Keys.TUNNEL_MODE] = mode.id
        }
    }

    suspend fun setLanguage(language: AppLanguage) {
        context.vpnDataStore.edit { prefs ->
            prefs[Keys.APP_LANGUAGE] = language.code
        }
    }

    suspend fun setThemeMode(themeMode: AppThemeMode) {
        context.vpnDataStore.edit { prefs ->
            prefs[Keys.THEME_MODE] = themeMode.id
        }
    }

    suspend fun setPerAppProxy(mode: PerAppProxyMode, packages: Set<String>) {
        context.vpnDataStore.edit { prefs ->
            prefs[Keys.PER_APP_MODE] = mode.id
            prefs[Keys.PER_APP_PACKAGES] = packages
        }
    }

    private fun parseProfiles(json: String?): List<VpnProfile> {
        if (json.isNullOrBlank()) return emptyList()
        return try {
            val array = JSONArray(json)
            val list = mutableListOf<VpnProfile>()
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                val uuid = obj.optString("uuid").trim()
                val host = obj.optString("workerHost").trim()
                if (uuid.isEmpty() || host.isEmpty()) continue
                list.add(
                    VpnProfile(
                        id = obj.optString("id").ifBlank { "amir-$i" },
                        name = obj.optString("name", "AMIR Profile").ifBlank { "AMIR Profile" },
                        uuid = uuid,
                        workerHost = host,
                        workerUrl = obj.optString("workerUrl").ifBlank { "wss://$host/" },
                        cleanIp = obj.optString("cleanIp", "").trim(),
                        useCleanIp = obj.optBoolean("useCleanIp", false),
                        subprotocol = obj.optString("subprotocol", VpnProfile.DEFAULT_SUBPROTO)
                            .ifBlank { VpnProfile.DEFAULT_SUBPROTO },
                        socksPort = obj.optInt("socksPort", VpnProfile.DEFAULT_SOCKS_PORT)
                            .coerceIn(1024, 65535),
                        dnsServer = obj.optString("dnsServer", VpnProfile.DEFAULT_DNS_SERVER)
                            .ifBlank { VpnProfile.DEFAULT_DNS_SERVER }
                    )
                )
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun encodeProfiles(profiles: List<VpnProfile>): String {
        val array = JSONArray()
        for (p in profiles) {
            val obj = JSONObject().apply {
                put("id", p.id)
                put("name", p.name)
                put("uuid", p.uuid)
                put("workerHost", p.workerHost)
                put("workerUrl", p.workerUrl)
                put("cleanIp", p.cleanIp)
                put("useCleanIp", p.useCleanIp)
                put("subprotocol", p.subprotocol)
                put("socksPort", p.socksPort)
                put("dnsServer", p.dnsServer)
            }
            array.put(obj)
        }
        return array.toString()
    }
}

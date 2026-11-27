package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.AppLanguage
import com.example.model.AppThemeMode
import com.example.model.TunnelMode
import com.example.model.VpnProfile
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.vpnDataStore: DataStore<Preferences> by preferencesDataStore(name = "png_vpn_prefs")

data class StoredVpnSettings(
    val profiles: List<VpnProfile> = listOf(VpnProfile.DEFAULT),
    val selectedProfileId: String = VpnProfile.DEFAULT_ID,
    val tunnelMode: TunnelMode = TunnelMode.VPN_AND_SOCKS5,
    val language: AppLanguage = AppLanguage.PERSIAN,
    val themeMode: AppThemeMode = AppThemeMode.LIGHT
) {
    val activeProfile: VpnProfile
        get() = profiles.firstOrNull { it.id == selectedProfileId } ?: profiles.firstOrNull() ?: VpnProfile.DEFAULT
}

class VpnPreferencesRepository(private val context: Context) {

    private object Keys {
        val PROFILES_JSON = stringPreferencesKey("profiles_json")
        val SELECTED_PROFILE_ID = stringPreferencesKey("selected_profile_id")
        val TUNNEL_MODE = stringPreferencesKey("tunnel_mode")
        val APP_LANGUAGE = stringPreferencesKey("app_language")
        val THEME_MODE = stringPreferencesKey("theme_mode")
    }

    val settingsFlow: Flow<StoredVpnSettings> = context.vpnDataStore.data.map { prefs ->
        val profiles = parseProfiles(prefs[Keys.PROFILES_JSON])
        val selectedId = prefs[Keys.SELECTED_PROFILE_ID] ?: VpnProfile.DEFAULT_ID
        val resolvedSelectedId = if (profiles.any { it.id == selectedId }) selectedId else profiles.first().id
        StoredVpnSettings(
            profiles = profiles,
            selectedProfileId = resolvedSelectedId,
            tunnelMode = TunnelMode.fromId(prefs[Keys.TUNNEL_MODE]),
            language = AppLanguage.fromCode(prefs[Keys.APP_LANGUAGE]),
            themeMode = AppThemeMode.fromId(prefs[Keys.THEME_MODE])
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
            if (current.size <= 1) return@edit
            current.removeAll { it.id == profileId }
            if (current.isEmpty()) current.add(VpnProfile.DEFAULT)
            prefs[Keys.PROFILES_JSON] = encodeProfiles(current)
            if (prefs[Keys.SELECTED_PROFILE_ID] == profileId) {
                prefs[Keys.SELECTED_PROFILE_ID] = current.first().id
            }
        }
    }

    suspend fun resetDefaultProfile() {
        context.vpnDataStore.edit { prefs ->
            val current = parseProfiles(prefs[Keys.PROFILES_JSON]).toMutableList()
            val idx = current.indexOfFirst { it.id == VpnProfile.DEFAULT_ID }
            if (idx >= 0) {
                current[idx] = VpnProfile.DEFAULT
            } else {
                current.add(0, VpnProfile.DEFAULT)
            }
            prefs[Keys.PROFILES_JSON] = encodeProfiles(current)
            prefs[Keys.SELECTED_PROFILE_ID] = VpnProfile.DEFAULT_ID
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

    private fun parseProfiles(json: String?): List<VpnProfile> {
        if (json.isNullOrBlank()) return listOf(VpnProfile.DEFAULT)
        return try {
            val array = JSONArray(json)
            val list = mutableListOf<VpnProfile>()
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                list.add(
                    VpnProfile(
                        id = obj.optString("id").ifBlank { "amir-$i" },
                        name = obj.optString("name", "AMIR Profile"),
                        uuid = obj.optString("uuid", VpnProfile.DEFAULT_UUID),
                        workerHost = obj.optString("workerHost", VpnProfile.DEFAULT_WORKER_HOST),
                        workerUrl = obj.optString("workerUrl", VpnProfile.DEFAULT_WORKER_URL),
                        cleanIp = obj.optString("cleanIp", VpnProfile.DEFAULT_CLEAN_IP),
                        useCleanIp = obj.optBoolean("useCleanIp", true),
                        subprotocol = obj.optString("subprotocol", VpnProfile.DEFAULT_SUBPROTO),
                        socksPort = obj.optInt("socksPort", VpnProfile.DEFAULT_SOCKS_PORT).coerceIn(1024, 65535),
                        dnsServer = obj.optString("dnsServer", VpnProfile.DEFAULT_DNS_SERVER)
                    )
                )
            }
            if (list.isEmpty()) listOf(VpnProfile.DEFAULT) else list
        } catch (_: Exception) {
            listOf(VpnProfile.DEFAULT)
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

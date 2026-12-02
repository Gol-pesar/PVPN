package com.example.vpn

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.data.VpnPrefsRepo
import com.example.data.VpnStateStore
import com.example.model.TunnelMode
import com.example.model.VpnState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Android Quick Settings Tile for 1-tap connect/disconnect from the notification shade.
 */
class PalangTileService : TileService() {

    private val tileScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartListening() {
        super.onStartListening()
        refreshTileVisuals()
    }

    override fun onClick() {
        super.onClick()
        val state = VpnStateStore.state.value
        if (state is VpnState.Connected || state is VpnState.Connecting) {
            runCatching {
                startService(WorkerVpnService.createDisconnectIntent(applicationContext))
            }
            refreshTileVisuals()
            return
        }

        tileScope.launch {
            val settings = runCatching { VpnPrefsRepo(applicationContext).getCurrentSettings() }.getOrNull()
            val profile = settings?.activeProfile
            if (profile == null) {
                launchMainActivity(autoConnect = false)
                return@launch
            }
            val mode = settings.tunnelMode
            val needsVpnConsent = mode == TunnelMode.VPN_AND_SOCKS5 &&
                runCatching { VpnService.prepare(applicationContext) != null }.getOrDefault(true)
            if (needsVpnConsent) {
                launchMainActivity(autoConnect = true)
            } else {
                runCatching {
                    ContextCompat.startForegroundService(
                        applicationContext,
                        WorkerVpnService.createConnectIntent(applicationContext, mode)
                    )
                }.onFailure {
                    launchMainActivity(autoConnect = true)
                }
            }
        }
    }

    override fun onDestroy() {
        tileScope.cancel()
        super.onDestroy()
    }

    private fun launchMainActivity(autoConnect: Boolean) {
        val intent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_AUTO_CONNECT, autoConnect)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val pending = PendingIntent.getActivity(
                    applicationContext,
                    40449,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                startActivityAndCollapse(pending)
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(intent)
            }
        }
    }

    private fun refreshTileVisuals() {
        val tile = qsTile ?: return
        val state = VpnStateStore.state.value
        when (state) {
            is VpnState.Connected -> {
                tile.state = Tile.STATE_ACTIVE
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    tile.subtitle = state.profileName
                }
            }
            is VpnState.Connecting -> {
                tile.state = Tile.STATE_ACTIVE
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    tile.subtitle = "..."
                }
            }
            is VpnState.Disconnected, is VpnState.Error -> {
                tile.state = Tile.STATE_INACTIVE
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    tile.subtitle = null
                }
            }
        }
        runCatching { tile.updateTile() }
    }

    companion object {
        const val EXTRA_AUTO_CONNECT = "com.example.EXTRA_AUTO_CONNECT"

        fun requestTileSync(context: Context) {
            runCatching {
                requestListeningState(
                    context.applicationContext,
                    ComponentName(context.applicationContext, PalangTileService::class.java)
                )
            }
        }
    }
}

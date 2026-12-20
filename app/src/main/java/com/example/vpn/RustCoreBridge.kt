package com.example.vpn

import android.net.VpnService

object RustCoreBridge {
    val isAvailable: Boolean = try {
        System.loadLibrary("palang_rust")
        true
    } catch (_: UnsatisfiedLinkError) {
        false
    } catch (_: SecurityException) {
        false
    }

    @JvmStatic
    external fun nativeStart(
        vpnService: VpnService?,
        tunFd: Int,
        uuid: String,
        workerHost: String,
        workerUrl: String,
        cleanIp: String,
        useCleanIp: Boolean,
        socksPort: Int,
        subprotocol: String,
        isAmir2: Boolean,
        proxyIp: String,
        nat64Prefix: String,
        allowLan: Boolean,
        upstreamEnabled: Boolean,
        upstreamType: String,
        upstreamHost: String,
        upstreamPort: Int,
        upstreamUser: String,
        upstreamPass: String,
        sniSpoofEnabled: Boolean,
        sniSpoofHost: String
    ): String

    @JvmStatic
    external fun nativeStop()

    @JvmStatic
    external fun nativePing(
        vpnService: VpnService?,
        uuid: String,
        workerHost: String,
        workerUrl: String,
        cleanIp: String,
        useCleanIp: Boolean,
        subprotocol: String,
        isAmir2: Boolean,
        proxyIp: String,
        nat64Prefix: String,
        upstreamEnabled: Boolean,
        upstreamType: String,
        upstreamHost: String,
        upstreamPort: Int,
        upstreamUser: String,
        upstreamPass: String,
        sniSpoofEnabled: Boolean,
        sniSpoofHost: String
    ): Long

    @JvmStatic
    external fun nativeClearSniCache()

    @JvmStatic
    external fun nativeGetStats(): LongArray

    fun clearSniCacheSafe() {
        if (isAvailable) {
            runCatching { nativeClearSniCache() }
        }
    }
}

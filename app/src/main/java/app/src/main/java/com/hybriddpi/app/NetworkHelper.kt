package com.hybriddpi.app

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.net.Inet4Address
import java.net.NetworkInterface

object NetworkHelper {
    const val NET_WIFI = "WIFI"
    const val NET_MOBILE = "MOBILE"

    fun currentNetworkType(ctx: Context): String {
        return try {
            val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val active = cm.activeNetwork ?: return NET_WIFI
            val caps = cm.getNetworkCapabilities(active) ?: return NET_WIFI
            when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> NET_WIFI
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> NET_MOBILE
                else -> NET_WIFI
            }
        } catch (_: Throwable) {
            NET_WIFI
        }
    }

    fun networkLabel(type: String): String {
        return if (type == NET_MOBILE) "Мобильная сеть (4G/5G)" else "Wi-Fi"
    }

    fun getLocalLanIp(): String? {
        return try {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
            for (iface in interfaces) {
                if (!iface.isUp || iface.isLoopback) continue
                val name = iface.name.lowercase()
                if (name.startsWith("tun") || name.startsWith("rmnet")) continue
                for (addr in iface.inetAddresses) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val ip = addr.hostAddress
                        if (ip != null && !ip.startsWith("10.1.10.")) return ip
                    }
                }
            }
            null
        } catch (_: Throwable) {
            null
        }
    }
}

package com.hybriddpi.app

import android.content.Context

object Prefs {
    private const val NAME = "hybriddpi_prefs"

    const val MODE_VPN = 0
    const val MODE_PROXY = 1

    const val FILTER_EXCLUDE = 0
    const val FILTER_INCLUDE = 1

    const val DNS_CLOUDFLARE = "1.1.1.1"
    const val DNS_GOOGLE = "8.8.8.8"
    const val DNS_QUAD9 = "9.9.9.9"
    const val DNS_ADGUARD = "94.140.14.14"
    const val DNS_SYSTEM = ""

    private fun sp(ctx: Context) = ctx.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    fun getRunMode(ctx: Context): Int = sp(ctx).getInt("run_mode", MODE_VPN)
    fun setRunMode(ctx: Context, mode: Int) = sp(ctx).edit().putInt("run_mode", mode).apply()

    fun getProxyPort(ctx: Context): Int = sp(ctx).getInt("proxy_port", 10808).coerceIn(1024, 65535)
    fun setProxyPort(ctx: Context, port: Int) = sp(ctx).edit().putInt("proxy_port", port.coerceIn(1024, 65535)).apply()

    fun isLanAccess(ctx: Context): Boolean = sp(ctx).getBoolean("lan_access", false)
    fun setLanAccess(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean("lan_access", v).apply()

    fun isAutoDesync(ctx: Context): Boolean = sp(ctx).getBoolean("auto_desync", true)
    fun setAutoDesync(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean("auto_desync", v).apply()

    fun isUdpDesync(ctx: Context): Boolean = sp(ctx).getBoolean("udp_desync", true)
    fun setUdpDesync(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean("udp_desync", v).apply()

    fun isNetworkAutoSwitch(ctx: Context): Boolean = sp(ctx).getBoolean("net_auto_switch", true)
    fun setNetworkAutoSwitch(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean("net_auto_switch", v).apply()

    fun isAutostart(ctx: Context): Boolean = sp(ctx).getBoolean("autostart", false)
    fun setAutostart(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean("autostart", v).apply()

    fun isExpertMode(ctx: Context): Boolean = sp(ctx).getBoolean("expert_mode", false)
    fun setExpertMode(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean("expert_mode", v).apply()

    fun getDnsServer(ctx: Context): String = sp(ctx).getString("dns_server", DNS_CLOUDFLARE) ?: DNS_CLOUDFLARE
    fun setDnsServer(ctx: Context, ip: String) = sp(ctx).edit().putString("dns_server", ip).apply()

    fun getStrategyId(ctx: Context, netType: String): String {
        val key = if (netType == NetworkHelper.NET_MOBILE) "strategy_mobile" else "strategy_wifi"
        return sp(ctx).getString(key, Strategies.DEFAULT_ID) ?: Strategies.DEFAULT_ID
    }

    fun setStrategyId(ctx: Context, netType: String, id: String) {
        val key = if (netType == NetworkHelper.NET_MOBILE) "strategy_mobile" else "strategy_wifi"
        sp(ctx).edit().putString(key, id).apply()
    }

    fun getCustomArgs(ctx: Context): String = sp(ctx).getString("custom_args", "")?.trim() ?: ""
    fun setCustomArgs(ctx: Context, args: String) = sp(ctx).edit().putString("custom_args", args.trim()).apply()

    fun getAppFilterMode(ctx: Context): Int = sp(ctx).getInt("app_filter_mode", FILTER_EXCLUDE)
    fun setAppFilterMode(ctx: Context, mode: Int) = sp(ctx).edit().putInt("app_filter_mode", mode).apply()

    fun getSelectedApps(ctx: Context): MutableSet<String> {
        return sp(ctx).getStringSet("selected_apps", emptySet())?.toMutableSet() ?: mutableSetOf()
    }

    fun setSelectedApps(ctx: Context, apps: Set<String>) {
        sp(ctx).edit().putStringSet("selected_apps", apps.toSet()).apply()
    }

    fun getLastAutopilotInfo(ctx: Context, netType: String): String {
        val key = if (netType == NetworkHelper.NET_MOBILE) "autopilot_mobile" else "autopilot_wifi"
        return sp(ctx).getString(key, "") ?: ""
    }

    fun setLastAutopilotInfo(ctx: Context, netType: String, info: String) {
        val key = if (netType == NetworkHelper.NET_MOBILE) "autopilot_mobile" else "autopilot_wifi"
        sp(ctx).edit().putString(key, info).apply()
    }

    fun getLastCrash(ctx: Context): String = sp(ctx).getString("last_crash", "") ?: ""
    fun setLastCrash(ctx: Context, text: String) = sp(ctx).edit().putString("last_crash", text).commit()
}

package com.hybriddpi.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        if (!Prefs.isAutostart(context)) return

        if (Prefs.getRunMode(context) == Prefs.MODE_PROXY) {
            HybridProxyService.start(context)
        } else if (VpnService.prepare(context) == null) {
            HybridVpnService.start(context)
        }
    }
}

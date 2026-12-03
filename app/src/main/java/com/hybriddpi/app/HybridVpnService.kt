package com.hybriddpi.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.net.ConnectivityManager
import android.net.Network
import android.net.VpnService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import hev.htproxy.TProxyService
import java.io.File
import java.util.Locale

class HybridVpnService : VpnService() {

    companion object {
        const val ACTION_START = "com.hybriddpi.app.VPN_START"
        const val ACTION_STOP = "com.hybriddpi.app.VPN_STOP"
        const val ACTION_RELOAD = "com.hybriddpi.app.VPN_RELOAD"
        private const val CHANNEL_ID = "hybriddpi_vpn"
        private const val NOTIF_ID = 2001

        fun start(ctx: Context) {
            val intent = Intent(ctx, HybridVpnService::class.java).apply { action = ACTION_START }
            ctx.startForegroundService(intent)
        }

        fun stop(ctx: Context) {
            val intent = Intent(ctx, HybridVpnService::class.java).apply { action = ACTION_STOP }
            ctx.startService(intent)
        }

        fun reload(ctx: Context) {
            val intent = Intent(ctx, HybridVpnService::class.java).apply { action = ACTION_RELOAD }
            ctx.startService(intent)
        }
    }

    private var tunPfd: ParcelFileDescriptor? = null
    private lateinit var ciadpi: CiadpiProcess
    private var netCallback: ConnectivityManager.NetworkCallback? = null
    private val handler = Handler(Looper.getMainLooper())
    private var currentNetType: String = NetworkHelper.NET_WIFI
    private var statsRunnable: Runnable? = null
    private var watchdogCounter = 0

    override fun onCreate() {
        super.onCreate()
        ciadpi = CiadpiProcess(this)
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopAll()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_RELOAD -> {
                if (AppState.status == AppState.Status.RUNNING) {
                    Thread { restartCiadpiForCurrentNetwork() }.start()
                }
                return START_STICKY
            }
            else -> {
                startForegroundCompat(buildNotification("Запуск VPN..."))
                Thread { startVpnInternal() }.start()
                return START_STICKY
            }
        }
    }

    private fun startVpnInternal() {
        AppState.status = AppState.Status.STARTING
        AppState.activeMode = Prefs.MODE_VPN
        AppState.lastError = ""
        AppState.notifyChanged()

        val netType = NetworkHelper.currentNetworkType(this)
        currentNetType = netType
        AppState.activeNetworkType = netType

        val strategy = Strategies.byId(Prefs.getStrategyId(this, netType))
        val args = Strategies.buildArgsFor(this, strategy)
        val listenIp = if (Prefs.isLanAccess(this)) "0.0.0.0" else "127.0.0.1"
        val port = Prefs.getProxyPort(this)

        if (!ciadpi.start(listenIp, port, args)) {
            AppState.status = AppState.Status.ERROR
            AppState.lastError = "Не удалось запустить C-ядро ciadpi"
            AppState.notifyChanged()
            stopSelf()
            return
        }

        try {
            val builder = Builder()
                .setSession("HybridDPI")
                .setMtu(8500)
                .addAddress("10.1.10.1", 32)
                .addRoute("0.0.0.0", 0)

            val dns = Prefs.getDnsServer(this)
            if (dns.isNotEmpty()) {
                builder.addDnsServer(dns)
            }

            // Always exclude our own app so libciadpi.so outgoing sockets bypass TUN (no routing loop)
            val filterMode = Prefs.getAppFilterMode(this)
            val selectedApps = Prefs.getSelectedApps(this)
            if (filterMode == Prefs.FILTER_INCLUDE && selectedApps.isNotEmpty()) {
                for (pkg in selectedApps) {
                    if (pkg != packageName) {
                        try { builder.addAllowedApplication(pkg) } catch (_: Exception) {}
                    }
                }
            } else {
                try { builder.addDisallowedApplication(packageName) } catch (_: Exception) {}
                for (pkg in selectedApps) {
                    if (pkg != packageName) {
                        try { builder.addDisallowedApplication(pkg) } catch (_: Exception) {}
                    }
                }
            }

            val pfd = builder.establish()
            if (pfd == null) {
                AppState.status = AppState.Status.ERROR
                AppState.lastError = "Нет разрешения Android на запуск VPN"
                AppState.log(AppState.lastError)
                ciadpi.stop()
                AppState.notifyChanged()
                stopSelf()
                return
            }
            tunPfd = pfd

            val confFile = File(cacheDir, "tproxy.conf")
            val conf = buildString {
                appendLine("tunnel:")
                appendLine("  mtu: 8500")
                appendLine("  ipv4: 10.1.10.1")
                appendLine("socks5:")
                appendLine("  port: $port")
                appendLine("  address: 127.0.0.1")
                appendLine("  udp: 'udp'")
                appendLine("misc:")
                appendLine("  task-stack-size: 81920")
            }
            confFile.writeText(conf)

            TProxyService.TProxyStartService(confFile.absolutePath, pfd.fd)

            AppState.activeStrategyTitle = if (Prefs.isExpertMode(this) && Prefs.getCustomArgs(this).isNotEmpty()) {
                "Свои аргументы"
            } else {
                strategy.title
            }
            AppState.status = AppState.Status.RUNNING
            AppState.log("VPN запущен • ${NetworkHelper.networkLabel(netType)} • ${AppState.activeStrategyTitle}")
            AppState.notifyChanged()

            registerNetworkMonitor()
            startStatsLoop()
            updateNotification()
        } catch (e: Exception) {
            AppState.status = AppState.Status.ERROR
            AppState.lastError = "Ошибка VPN: ${e.message}"
            AppState.log(AppState.lastError)
            stopAll()
            stopSelf()
        }
    }

    private fun restartCiadpiForCurrentNetwork() {
        val netType = NetworkHelper.currentNetworkType(this)
        currentNetType = netType
        AppState.activeNetworkType = netType
        val strategy = Strategies.byId(Prefs.getStrategyId(this, netType))
        val args = Strategies.buildArgsFor(this, strategy)
        val listenIp = if (Prefs.isLanAccess(this)) "0.0.0.0" else "127.0.0.1"
        val port = Prefs.getProxyPort(this)

        if (ciadpi.start(listenIp, port, args)) {
            AppState.activeStrategyTitle = if (Prefs.isExpertMode(this) && Prefs.getCustomArgs(this).isNotEmpty()) {
                "Свои аргументы"
            } else {
                strategy.title
            }
            AppState.log("Переключено под ${NetworkHelper.networkLabel(netType)}: ${AppState.activeStrategyTitle}")
            AppState.notifyChanged()
            updateNotification()
        }
    }

    private fun registerNetworkMonitor() {
        unregisterNetworkMonitor()
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                if (!Prefs.isNetworkAutoSwitch(this@HybridVpnService)) return
                val newType = NetworkHelper.currentNetworkType(this@HybridVpnService)
                if (newType != currentNetType && AppState.status == AppState.Status.RUNNING) {
                    Thread { restartCiadpiForCurrentNetwork() }.start()
                }
            }
        }
        netCallback = cb
        try { cm.registerDefaultNetworkCallback(cb) } catch (_: Exception) {}
    }

    private fun unregisterNetworkMonitor() {
        val cb = netCallback ?: return
        netCallback = null
        try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            cm.unregisterNetworkCallback(cb)
        } catch (_: Exception) {}
    }

    private fun startStatsLoop() {
        stopStatsLoop()
        val r = object : Runnable {
            override fun run() {
                if (AppState.status != AppState.Status.RUNNING) return
                try {
                    val stats = TProxyService.TProxyGetStats()
                    if (stats != null && stats.size >= 4) {
                        AppState.txBytes = stats[1]
                        AppState.rxBytes = stats[3]
                        AppState.notifyChanged()
                    }
                } catch (_: Exception) {}

                watchdogCounter++
                if (watchdogCounter >= 10) {
                    watchdogCounter = 0
                    if (!ciadpi.isAlive()) {
                        AppState.log("Watchdog: перезапуск ядра ciadpi...")
                        Thread { restartCiadpiForCurrentNetwork() }.start()
                    }
                    updateNotification()
                }
                handler.postDelayed(this, 1500)
            }
        }
        statsRunnable = r
        handler.postDelayed(r, 1500)
    }

    private fun stopStatsLoop() {
        statsRunnable?.let { handler.removeCallbacks(it) }
        statsRunnable = null
    }

    private fun stopAll() {
        stopStatsLoop()
        unregisterNetworkMonitor()
        try { TProxyService.TProxyStopService() } catch (_: Exception) {}
        try { tunPfd?.close() } catch (_: Exception) {}
        tunPfd = null
        ciadpi.stop()
        AppState.status = AppState.Status.STOPPED
        AppState.rxBytes = 0L
        AppState.txBytes = 0L
        AppState.log("VPN остановлен")
        AppState.notifyChanged()
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    override fun onRevoke() {
        stopAll()
        stopSelf()
        super.onRevoke()
    }

    override fun onDestroy() {
        stopAll()
        super.onDestroy()
    }

    private fun ensureChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val ch = NotificationChannel(
            CHANNEL_ID,
            "Статус HybridDPI VPN",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            setShowBadge(false)
            enableLights(false)
            enableVibration(false)
        }
        nm.createNotificationChannel(ch)
    }

    private fun buildNotification(text: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).apply { flags = Intent.FLAG_ACTIVITY_SINGLE_TOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this, 1,
            Intent(this, HybridVpnService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopAction = Notification.Action.Builder(null as Icon?, "Отключить", stopIntent).build()
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_shield)
            .setContentTitle("HybridDPI активен")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openIntent)
            .addAction(stopAction)
            .build()
    }

    private fun updateNotification() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val text = "${AppState.activeStrategyTitle} • ↓${formatBytes(AppState.rxBytes)} ↑${formatBytes(AppState.txBytes)}"
        nm.notify(NOTIF_ID, buildNotification(text))
    }

    private fun startForegroundCompat(notif: Notification) {
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, notif)
        }
    }

    private fun formatBytes(bytes: Long): String {
        return when {
            bytes < 1024 -> "$bytes Б"
            bytes < 1024 * 1024 -> String.format(Locale.US, "%.1f КБ", bytes / 1024.0)
            bytes < 1024L * 1024 * 1024 -> String.format(Locale.US, "%.1f МБ", bytes / (1024.0 * 1024.0))
            else -> String.format(Locale.US, "%.2f ГБ", bytes / (1024.0 * 1024.0 * 1024.0))
        }
    }
}

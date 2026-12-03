package com.hybriddpi.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.Build
import android.os.IBinder

class HybridProxyService : Service() {

    companion object {
        const val ACTION_START = "com.hybriddpi.app.PROXY_START"
        const val ACTION_STOP = "com.hybriddpi.app.PROXY_STOP"
        private const val CHANNEL_ID = "hybriddpi_proxy"
        private const val NOTIF_ID = 2002

        fun start(ctx: Context) {
            val intent = Intent(ctx, HybridProxyService::class.java).apply { action = ACTION_START }
            ctx.startForegroundService(intent)
        }

        fun stop(ctx: Context) {
            val intent = Intent(ctx, HybridProxyService::class.java).apply { action = ACTION_STOP }
            ctx.startService(intent)
        }
    }

    private lateinit var ciadpi: CiadpiProcess

    override fun onCreate() {
        super.onCreate()
        ciadpi = CiadpiProcess(this)
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Статус HybridDPI Прокси", NotificationManager.IMPORTANCE_LOW).apply {
                setShowBadge(false)
            }
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopProxy()
            stopSelf()
            return START_NOT_STICKY
        }

        try {
            val notif = buildNotification("Запуск прокси...")
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(NOTIF_ID, notif)
            }
        } catch (t: Throwable) {
            AppState.status = AppState.Status.ERROR
            AppState.lastError = "Ошибка сервиса прокси: ${t.message}"
            AppState.notifyChanged()
            stopSelf()
            return START_NOT_STICKY
        }

        Thread {
            try {
                AppState.status = AppState.Status.STARTING
                AppState.activeMode = Prefs.MODE_PROXY
                AppState.lastError = ""
                AppState.notifyChanged()

                val netType = NetworkHelper.currentNetworkType(this)
                AppState.activeNetworkType = netType
                val strategy = Strategies.byId(Prefs.getStrategyId(this, netType))
                val args = Strategies.buildArgsFor(this, strategy)
                val listenIp = if (Prefs.isLanAccess(this)) "0.0.0.0" else "127.0.0.1"
                val port = Prefs.getProxyPort(this)

                if (ciadpi.start(listenIp, port, args)) {
                    AppState.activeStrategyTitle = strategy.title
                    AppState.status = AppState.Status.RUNNING
                    AppState.log("Прокси запущен на $listenIp:$port • ${strategy.title}")
                    val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                    nm.notify(NOTIF_ID, buildNotification("SOCKS5/HTTP $listenIp:$port"))
                    AppState.notifyChanged()
                } else {
                    AppState.status = AppState.Status.ERROR
                    if (AppState.lastError.isEmpty()) {
                        AppState.lastError = "Не удалось запустить прокси на порту $port"
                    }
                    AppState.notifyChanged()
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            } catch (t: Throwable) {
                AppState.status = AppState.Status.ERROR
                AppState.lastError = "Ошибка прокси: ${t.message}"
                AppState.notifyChanged()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }.start()

        return START_STICKY
    }

    private fun stopProxy() {
        ciadpi.stop()
        if (AppState.status != AppState.Status.ERROR) {
            AppState.status = AppState.Status.STOPPED
        }
        AppState.log("Прокси остановлен")
        AppState.notifyChanged()
        try { stopForeground(STOP_FOREGROUND_REMOVE) } catch (_: Throwable) {}
    }

    override fun onDestroy() {
        stopProxy()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun buildNotification(text: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).apply { flags = Intent.FLAG_ACTIVITY_SINGLE_TOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this, 2,
            Intent(this, HybridProxyService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val actionIcon = Icon.createWithResource(this, R.drawable.ic_stat_shield)
        val stopAction = Notification.Action.Builder(actionIcon, "Отключить", stopIntent).build()
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_shield)
            .setContentTitle("HybridDPI Прокси")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openIntent)
            .addAction(stopAction)
            .build()
    }
}

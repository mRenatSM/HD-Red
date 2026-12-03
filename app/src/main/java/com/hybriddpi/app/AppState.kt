package com.hybriddpi.app

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList

object AppState {
    enum class Status { STOPPED, STARTING, RUNNING, ERROR }

    @Volatile var status: Status = Status.STOPPED
    @Volatile var activeMode: Int = Prefs.MODE_VPN
    @Volatile var activeStrategyTitle: String = ""
    @Volatile var activeNetworkType: String = NetworkHelper.NET_WIFI
    @Volatile var lastError: String = ""
    @Volatile var rxBytes: Long = 0L
    @Volatile var txBytes: Long = 0L

    private val logs = ArrayDeque<String>()
    private val listeners = CopyOnWriteArrayList<() -> Unit>()
    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.US)

    fun addListener(l: () -> Unit) {
        listeners.add(l)
    }

    fun removeListener(l: () -> Unit) {
        listeners.remove(l)
    }

    fun notifyChanged() {
        for (l in listeners) {
            try { l() } catch (_: Exception) {}
        }
    }

    @Synchronized
    fun log(msg: String) {
        val line = "[${timeFmt.format(Date())}] $msg"
        if (logs.size >= 180) logs.removeFirst()
        logs.addLast(line)
        notifyChanged()
    }

    @Synchronized
    fun getLogsText(): String = logs.joinToString("\n")

    @Synchronized
    fun clearLogs() {
        logs.clear()
        notifyChanged()
    }
}

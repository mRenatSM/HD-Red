package com.hybriddpi.app

import android.content.Context
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.InetSocketAddress
import java.net.Socket

class CiadpiProcess(private val ctx: Context) {
    private var process: Process? = null
    private var logThread: Thread? = null

    fun binaryFile(): File = File(ctx.applicationInfo.nativeLibraryDir, "libciadpi.so")

    @Synchronized
    fun start(listenIp: String, port: Int, strategyArgs: List<String>, logOutput: Boolean = true): Boolean {
        stop()
        val bin = binaryFile()
        if (!bin.exists()) {
            val msg = "Не найден нативный модуль libciadpi.so (${bin.absolutePath})"
            AppState.lastError = msg
            AppState.log("Ошибка: $msg")
            return false
        }
        val cmd = mutableListOf(bin.absolutePath, "-i", listenIp, "-p", port.toString())
        cmd.addAll(strategyArgs)

        if (logOutput) {
            AppState.log("Запуск ядра C: ciadpi -i $listenIp -p $port ${strategyArgs.joinToString(" ")}")
        }

        return try {
            val pb = ProcessBuilder(cmd).redirectErrorStream(true)
            val proc = pb.start()
            process = proc

            logThread = Thread {
                try {
                    BufferedReader(InputStreamReader(proc.inputStream)).use { br ->
                        var line: String?
                        while (br.readLine().also { line = it } != null) {
                            if (logOutput && !line.isNullOrBlank()) {
                                AppState.log("ciadpi: $line")
                            }
                        }
                    }
                } catch (_: Throwable) {
                }
            }.apply {
                isDaemon = true
                start()
            }

            waitForPort("127.0.0.1", port, 1800)
        } catch (t: Throwable) {
            val msg = "Ошибка запуска ciadpi: ${t.javaClass.simpleName}: ${t.message}"
            AppState.lastError = msg
            AppState.log(msg)
            stop()
            false
        }
    }

    private fun waitForPort(host: String, port: Int, timeoutMs: Int): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val p = process ?: return false
            if (!p.isAlive) return false
            try {
                Socket().use { s ->
                    s.connect(InetSocketAddress(host, port), 150)
                    return true
                }
            } catch (_: Throwable) {
                try { Thread.sleep(60) } catch (_: Throwable) {}
            }
        }
        return process?.isAlive == true
    }

    @Synchronized
    fun isAlive(): Boolean = try { process?.isAlive == true } catch (_: Throwable) { false }

    @Synchronized
    fun stop() {
        val p = process
        process = null
        if (p != null) {
            try {
                p.destroy()
                if (p.isAlive) {
                    Thread.sleep(80)
                    p.destroyForcibly()
                }
            } catch (_: Throwable) {
            }
        }
        try { logThread?.interrupt() } catch (_: Throwable) {}
        logThread = null
    }
}

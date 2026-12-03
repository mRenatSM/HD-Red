package com.hybriddpi.app

import android.content.Context
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

data class StrategyResult(
    val strategy: Strategy,
    val passed: Int,
    val total: Int,
    val avgMs: Long
) {
    val percent: Int get() = if (total == 0) 0 else (passed * 100 / total)
}

class StrategyTester(private val ctx: Context) {
    @Volatile private var cancelled = false

    private val testDomains = listOf(
        "youtube.com",
        "googlevideo.com",
        "discord.com",
        "telegram.org",
        "instagram.com",
        "x.com"
    )

    fun cancel() {
        cancelled = true
    }

    fun runAutopilot(
        onProgress: (index: Int, total: Int, current: Strategy, results: List<StrategyResult>) -> Unit,
        onComplete: (best: StrategyResult?, all: List<StrategyResult>, netType: String) -> Unit
    ) {
        cancelled = false
        val netType = NetworkHelper.currentNetworkType(ctx)
        val testPort = 10809
        val proc = CiadpiProcess(ctx)
        val results = mutableListOf<StrategyResult>()
        val pool = Executors.newFixedThreadPool(4)

        try {
            val all = Strategies.ALL
            for ((idx, strategy) in all.withIndex()) {
                if (cancelled) break
                onProgress(idx + 1, all.size, strategy, results.toList())

                val args = Strategies.buildArgsFor(ctx, strategy, forceAutoDesync = false)
                val started = proc.start("127.0.0.1", testPort, args, logOutput = false)
                if (!started) {
                    results.add(StrategyResult(strategy, 0, testDomains.size, 9999))
                    continue
                }

                val tasks = testDomains.map { host ->
                    Callable { probeTlsOverSocks(host, testPort, 3200) }
                }

                var ok = 0
                var sumMs = 0L
                try {
                    val futures = pool.invokeAll(tasks, 4500, TimeUnit.MILLISECONDS)
                    for (f in futures) {
                        if (!f.isCancelled) {
                            val ms = try { f.get() } catch (_: Throwable) { -1L }
                            if (ms >= 0L) {
                                ok++
                                sumMs += ms
                            }
                        }
                    }
                } catch (_: Throwable) {
                }

                proc.stop()
                val avg = if (ok > 0) sumMs / ok else 9999L
                results.add(StrategyResult(strategy, ok, testDomains.size, avg))
                onProgress(idx + 1, all.size, strategy, results.toList())
            }

            val sorted = results.sortedWith(
                compareByDescending<StrategyResult> { it.passed }.thenBy { it.avgMs }
            )
            val best = sorted.firstOrNull { it.passed > 0 }
            if (best != null && !cancelled) {
                Prefs.setStrategyId(ctx, netType, best.strategy.id)
                Prefs.setLastAutopilotInfo(
                    ctx,
                    netType,
                    "${best.strategy.title} (${best.passed}/${best.total}, ~${best.avgMs} мс)"
                )
                AppState.log("Автопилот [${NetworkHelper.networkLabel(netType)}]: выбрана '${best.strategy.title}' (${best.passed}/${best.total}, ${best.avgMs} мс)")
            }
            onComplete(best, sorted, netType)
        } finally {
            proc.stop()
            pool.shutdownNow()
        }
    }

    private fun probeTlsOverSocks(host: String, port: Int, timeoutMs: Int): Long {
        val t0 = System.currentTimeMillis()
        var raw: Socket? = null
        var ssl: SSLSocket? = null
        return try {
            val proxy = Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", port))
            raw = Socket(proxy)
            raw.soTimeout = timeoutMs
            raw.connect(InetSocketAddress.createUnresolved(host, 443), timeoutMs)
            val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
            ssl = factory.createSocket(raw, host, 443, true) as SSLSocket
            ssl.soTimeout = timeoutMs
            ssl.startHandshake()
            System.currentTimeMillis() - t0
        } catch (_: Throwable) {
            -1L
        } finally {
            try { ssl?.close() } catch (_: Throwable) {}
            try { raw?.close() } catch (_: Throwable) {}
        }
    }
}

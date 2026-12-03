package com.hybriddpi.app

import android.content.Context

data class Strategy(
    val id: String,
    val title: String,
    val desc: String,
    val args: List<String>,
    val supportsAutoPrefix: Boolean = true
)

object Strategies {
    const val DEFAULT_ID = "smart_oob_tls"

    val ALL: List<Strategy> = listOf(
        Strategy(
            id = "smart_oob_tls",
            title = "Умный OOB + TLS-разрыв",
            desc = "Сбалансированный метод для большинства провайдеров",
            args = listOf("-o1", "-r1+s")
        ),
        Strategy(
            id = "disorder_tls",
            title = "Disorder + TLS (стиль NoDPI)",
            desc = "Фрагментация ClientHello вокруг SNI в обратном порядке",
            args = listOf("-d1", "-r1+s")
        ),
        Strategy(
            id = "oob_sni",
            title = "OOB-сдвиг по SNI",
            desc = "Разделение пакета с внеполосным байтом в зоне домена",
            args = listOf("-o1+s", "-r1+s")
        ),
        Strategy(
            id = "disoob_sack",
            title = "DisOOB + Drop SACK",
            desc = "Комбинация Disorder + OOB с отключением SACK",
            args = listOf("-q1", "-r1+s", "-Y")
        ),
        Strategy(
            id = "fake_ttl4",
            title = "Фейк-пакет (TTL 4) + TLS",
            desc = "Ложный пакет с малым временем жизни для обмана DPI",
            args = listOf("-f-1", "-t4", "-r1+s")
        ),
        Strategy(
            id = "fake_ttl6_disorder",
            title = "Фейк-пакет (TTL 6) + Disorder",
            desc = "Фейковый пакет и перемешивание фрагментов",
            args = listOf("-f-1", "-t6", "-d1", "-r1+s")
        ),
        Strategy(
            id = "fake_ttl8_oob",
            title = "Фейк-пакет (TTL 8) + OOB",
            desc = "Увеличенный TTL для мобильных сетей (4G/5G)",
            args = listOf("-f-1", "-t8", "-o1", "-r1+s")
        ),
        Strategy(
            id = "split_sni",
            title = "Классический Split по SNI",
            desc = "Максимально мягкое разделение без фейковых пакетов",
            args = listOf("-s1+s", "-r1+s")
        ),
        Strategy(
            id = "split_double",
            title = "Двойной Split + OOB",
            desc = "Разделение в двух точках + разрыв TLS-записи",
            args = listOf("-s1", "-o1+s", "-r2+s")
        ),
        Strategy(
            id = "cascade_hard",
            title = "Усиленный каскад",
            desc = "Если первый метод дал таймаут, включается фейк + Disorder",
            args = listOf("-o1", "-r1+s", "-Y", "-At", "-f-1", "-t5", "-d1", "-r1+s"),
            supportsAutoPrefix = false
        ),
        Strategy(
            id = "disorder_sni2",
            title = "Глубокий Disorder (SNI+2)",
            desc = "Эффективен против строгих фильтров видеохостингов",
            args = listOf("-d2+s", "-r2+s", "-Y")
        ),
        Strategy(
            id = "full_http_tls",
            title = "Полный (HTTP + TLS + OOB)",
            desc = "Модификация HTTP-заголовков + обход HTTPS",
            args = listOf("-M", "r,h,d", "-o1", "-r1+s", "-Y")
        )
    )

    fun byId(id: String): Strategy = ALL.firstOrNull { it.id == id } ?: ALL.first()

    fun buildArgsFor(ctx: Context, strategy: Strategy, forceAutoDesync: Boolean? = null): List<String> {
        val custom = Prefs.getCustomArgs(ctx)
        if (Prefs.isExpertMode(ctx) && custom.isNotEmpty() && forceAutoDesync == null) {
            return splitCommandLine(custom)
        }
        val out = mutableListOf<String>()
        val useAuto = forceAutoDesync ?: Prefs.isAutoDesync(ctx)
        if (useAuto && strategy.supportsAutoPrefix) {
            // Direct for clean/Cloudflare sites; automatic desync on DPI timeout or RST
            out.add("-A")
            out.add("torst")
        }
        out.addAll(strategy.args)
        if (Prefs.isUdpDesync(ctx) && out.none { it.startsWith("-a") }) {
            out.add("-a1")
        }
        return out
    }

    fun splitCommandLine(raw: String): List<String> {
        val list = mutableListOf<String>()
        val sb = StringBuilder()
        var inQuotes = false
        for (ch in raw.trim()) {
            when {
                ch == '"' -> inQuotes = !inQuotes
                ch.isWhitespace() && !inQuotes -> {
                    if (sb.isNotEmpty()) {
                        list.add(sb.toString())
                        sb.setLength(0)
                    }
                }
                else -> sb.append(ch)
            }
        }
        if (sb.isNotEmpty()) list.add(sb.toString())
        return list
    }
}

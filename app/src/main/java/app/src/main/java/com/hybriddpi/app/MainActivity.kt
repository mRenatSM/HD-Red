package com.hybriddpi.app

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.*
import java.io.PrintWriter
import java.io.StringWriter
import java.util.Locale

class MainActivity : Activity() {

    companion object {
        private const val REQ_VPN = 1001
        private const val REQ_NOTIF = 1002
    }

    private val uiHandler = Handler(Looper.getMainLooper())
    private var currentTab = 0

    // Root containers
    private lateinit var contentFrame: FrameLayout
    private lateinit var tabHomeBtn: TextView
    private lateinit var tabAppsBtn: TextView
    private lateinit var tabSettingsBtn: TextView

    // Home views
    private lateinit var powerBtn: TextView
    private lateinit var statusBadge: TextView
    private lateinit var netBadge: TextView
    private lateinit var strategySummary: TextView
    private lateinit var proxyHint: TextView
    private lateinit var statsSummary: TextView
    private lateinit var errorBanner: TextView

    // Apps tab cache
    private data class AppEntry(val label: String, val pkg: String, val icon: Drawable?)
    private var installedApps: List<AppEntry> = emptyList()
    private var appsLoaded = false

    private val stateListener: () -> Unit = {
        uiHandler.post { refreshHomeState() }
    }

    // Palette
    private val colBg = Color.parseColor("#0B1120")
    private val colCard = Color.parseColor("#131C31")
    private val colCardAlt = Color.parseColor("#1B263E")
    private val colPrimary = Color.parseColor("#2563EB")
    private val colGreen = Color.parseColor("#10B981")
    private val colAmber = Color.parseColor("#F59E0B")
    private val colRed = Color.parseColor("#EF4444")
    private val colText = Color.parseColor("#F8FAFC")
    private val colMuted = Color.parseColor("#94A3B8")

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        installCrashHandler()
        requestNotifPermissionIfNeeded()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(colBg)
        }

        // Top bar
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(12))
        }
        val appTitle = TextView(this).apply {
            text = "HybridDPI"
            textSize = 21f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(colText)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val versionPill = TextView(this).apply {
            text = "C-ядро • v1.0.1"
            textSize = 11f
            setTextColor(Color.parseColor("#93C5FD"))
            setPadding(dp(10), dp(4), dp(10), dp(4))
            background = roundRect(Color.parseColor("#1E3A8A"), 20)
        }
        topBar.addView(appTitle)
        topBar.addView(versionPill)
        root.addView(topBar)

        contentFrame = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            )
        }
        root.addView(contentFrame)

        // Bottom navigation bar
        val navBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Color.parseColor("#0F172A"))
            setPadding(dp(8), dp(8), dp(8), dp(12))
        }
        tabHomeBtn = makeNavTab("Главная") { switchTab(0) }
        tabAppsBtn = makeNavTab("Приложения") { switchTab(1) }
        tabSettingsBtn = makeNavTab("Настройки") { switchTab(2) }
        navBar.addView(tabHomeBtn)
        navBar.addView(tabAppsBtn)
        navBar.addView(tabSettingsBtn)
        root.addView(navBar)

        setContentView(root)
        switchTab(0)
        checkPreviousCrash()
    }

    private fun installCrashHandler() {
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                val sw = StringWriter()
                throwable.printStackTrace(PrintWriter(sw))
                Prefs.setLastCrash(applicationContext, sw.toString().take(3500))
            } catch (_: Throwable) {}
            prev?.uncaughtException(thread, throwable)
        }
    }

    private fun checkPreviousCrash() {
        val crash = Prefs.getLastCrash(this)
        if (crash.isNotEmpty()) {
            Prefs.setLastCrash(this, "")
            AppState.log("Предыдущий сбой:\n$crash")
            AlertDialog.Builder(this)
                .setTitle("Отчёт о предыдущем сбое")
                .setMessage(crash)
                .setPositiveButton("Копировать") { _, _ ->
                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("HybridDPI Crash", crash))
                }
                .setNegativeButton("Закрыть", null)
                .show()
        }
    }

    override fun onStart() {
        super.onStart()
        AppState.addListener(stateListener)
        refreshHomeState()
    }

    override fun onStop() {
        AppState.removeListener(stateListener)
        super.onStop()
    }

    private fun switchTab(tab: Int) {
        currentTab = tab
        updateNavStyles()
        contentFrame.removeAllViews()
        when (tab) {
            0 -> contentFrame.addView(buildHomeTab())
            1 -> contentFrame.addView(buildAppsTab())
            2 -> contentFrame.addView(buildSettingsTab())
        }
        if (tab == 0) refreshHomeState()
    }

    private fun updateNavStyles() {
        val tabs = listOf(tabHomeBtn, tabAppsBtn, tabSettingsBtn)
        tabs.forEachIndexed { idx, tv ->
            val active = idx == currentTab
            tv.setTextColor(if (active) Color.WHITE else colMuted)
            tv.typeface = if (active) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            tv.background = if (active) roundRect(colPrimary, 14) else null
        }
    }

    // ==================== TAB 1: HOME ====================
    private fun buildHomeTab(): View {
        val scroll = ScrollView(this)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(8), dp(18), dp(24))
            gravity = Gravity.CENTER_HORIZONTAL
        }
        scroll.addView(col)

        // Big Power Button
        powerBtn = TextView(this).apply {
            text = "ПОДКЛЮЧИТЬ"
            textSize = 18f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(186), dp(186)).apply {
                topMargin = dp(10)
                bottomMargin = dp(16)
            }
            setOnClickListener { toggleConnection() }
        }
        col.addView(powerBtn)

        statusBadge = TextView(this).apply {
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(14), dp(6), dp(14), dp(6))
        }
        col.addView(statusBadge)

        errorBanner = TextView(this).apply {
            textSize = 13f
            setTextColor(Color.parseColor("#FCA5A5"))
            background = roundRect(Color.parseColor("#450A0A"), 12)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12) }
        }
        col.addView(errorBanner)

        // Info Card
        val infoCard = makeCard().apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(16) }
        }

        netBadge = TextView(this).apply {
            textSize = 13f
            setTextColor(Color.parseColor("#93C5FD"))
            typeface = Typeface.DEFAULT_BOLD
        }
        strategySummary = TextView(this).apply {
            textSize = 15f
            setTextColor(colText)
            setPadding(0, dp(6), 0, dp(4))
        }
        proxyHint = TextView(this).apply {
            textSize = 12f
            setTextColor(colMuted)
        }
        statsSummary = TextView(this).apply {
            textSize = 13f
            setTextColor(colGreen)
            setPadding(0, dp(8), 0, 0)
        }

        infoCard.addView(netBadge)
        infoCard.addView(strategySummary)
        infoCard.addView(proxyHint)
        infoCard.addView(statsSummary)
        col.addView(infoCard)

        // Autopilot button
        val autopilotBtn = makePrimaryButton("⚡ Автоподбор лучшей стратегии", colPrimary) {
            openAutopilotDialog()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(14) }
        }
        col.addView(autopilotBtn)

        // Quick Beginner Toggles Card
        val quickCard = makeCard().apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(14) }
        }
        quickCard.addView(makeSwitchRow(
            "Умный авто-обход (как NoDPI)",
            "Обычные сайты и Cloudflare идут напрямую; обход включается только при блокировке",
            Prefs.isAutoDesync(this)
        ) { checked ->
            Prefs.setAutoDesync(this, checked)
            reloadIfRunning()
        })
        quickCard.addView(makeDivider())
        quickCard.addView(makeSwitchRow(
            "Обход UDP / QUIC (YouTube, звонки)",
            "Добавляет фейк-пакеты UDP для стабильной загрузки видео и голоса",
            Prefs.isUdpDesync(this)
        ) { checked ->
            Prefs.setUdpDesync(this, checked)
            reloadIfRunning()
        })
        col.addView(quickCard)

        return scroll
    }

    private fun refreshHomeState() {
        if (currentTab != 0 || !::powerBtn.isInitialized) return
        val netType = NetworkHelper.currentNetworkType(this)
        val strat = Strategies.byId(Prefs.getStrategyId(this, netType))
        val mode = Prefs.getRunMode(this)

        when (AppState.status) {
            AppState.Status.STOPPED -> {
                powerBtn.text = "ПОДКЛЮЧИТЬ"
                powerBtn.background = circleDrawable(colCardAlt, colPrimary, 4)
                statusBadge.text = "Отключено"
                statusBadge.setTextColor(colMuted)
                statusBadge.background = roundRect(colCard, 20)
            }
            AppState.Status.STARTING -> {
                powerBtn.text = "ЗАПУСК..."
                powerBtn.background = circleDrawable(Color.parseColor("#1E3A8A"), colAmber, 4)
                statusBadge.text = "Подключение..."
                statusBadge.setTextColor(colAmber)
                statusBadge.background = roundRect(colCard, 20)
            }
            AppState.Status.RUNNING -> {
                powerBtn.text = "АКТИВНО\n(нажмите стоп)"
                powerBtn.background = circleDrawable(Color.parseColor("#064E3B"), colGreen, 5)
                statusBadge.text = if (AppState.activeMode == Prefs.MODE_PROXY) "Работает (Прокси)" else "Работает (VPN)"
                statusBadge.setTextColor(colGreen)
                statusBadge.background = roundRect(Color.parseColor("#022C22"), 20)
            }
            AppState.Status.ERROR -> {
                powerBtn.text = "ПОВТОРИТЬ"
                powerBtn.background = circleDrawable(Color.parseColor("#450A0A"), colRed, 4)
                statusBadge.text = "Ошибка запуска"
                statusBadge.setTextColor(colRed)
                statusBadge.background = roundRect(colCard, 20)
            }
        }

        if (AppState.lastError.isNotEmpty()) {
            errorBanner.text = AppState.lastError
            errorBanner.visibility = View.VISIBLE
        } else {
            errorBanner.visibility = View.GONE
        }

        netBadge.text = "Сеть: ${NetworkHelper.networkLabel(netType)}"
        val title = if (Prefs.isExpertMode(this) && Prefs.getCustomArgs(this).isNotEmpty()) {
            "Свои аргументы: ${Prefs.getCustomArgs(this)}"
        } else {
            strat.title
        }
        val autoInfo = Prefs.getLastAutopilotInfo(this, netType)
        strategySummary.text = "Стратегия: $title" + if (autoInfo.isNotEmpty()) "\nАвтопилот: $autoInfo" else ""

        val port = Prefs.getProxyPort(this)
        val lan = if (Prefs.isLanAccess(this)) NetworkHelper.getLocalLanIp() else null
        proxyHint.text = if (mode == Prefs.MODE_PROXY) {
            "Режим: Локальный прокси 127.0.0.1:$port" + (if (lan != null) " • Wi-Fi: $lan:$port" else "")
        } else {
            "Режим: Системный VPN (1 клик) • DNS: ${dnsName(Prefs.getDnsServer(this))}" +
                (if (lan != null) "\nРаздача по Wi-Fi: $lan:$port" else "")
        }

        statsSummary.text = if (AppState.status == AppState.Status.RUNNING && AppState.activeMode == Prefs.MODE_VPN) {
            "Трафик: ↓ ${fmtBytes(AppState.rxBytes)}   ↑ ${fmtBytes(AppState.txBytes)}"
        } else {
            "IP-адрес не меняется • трафик идёт напрямую через C-ядро"
        }
    }

    private fun toggleConnection() {
        try {
            if (AppState.status == AppState.Status.RUNNING || AppState.status == AppState.Status.STARTING) {
                if (AppState.activeMode == Prefs.MODE_PROXY) {
                    HybridProxyService.stop(this)
                } else {
                    HybridVpnService.stop(this)
                }
                return
            }

            if (Prefs.getRunMode(this) == Prefs.MODE_PROXY) {
                HybridProxyService.start(this)
            } else {
                val intent = VpnService.prepare(this)
                if (intent != null) {
                    startActivityForResult(intent, REQ_VPN)
                } else {
                    HybridVpnService.start(this)
                }
            }
        } catch (t: Throwable) {
            AppState.status = AppState.Status.ERROR
            AppState.lastError = "Ошибка запуска: ${t.javaClass.simpleName}: ${t.message}"
            AppState.log(AppState.lastError)
            refreshHomeState()
        }
    }

    private fun reloadIfRunning() {
        if (AppState.status == AppState.Status.RUNNING) {
            if (AppState.activeMode == Prefs.MODE_VPN) {
                HybridVpnService.reload(this)
            } else {
                HybridProxyService.stop(this)
                uiHandler.postDelayed({ HybridProxyService.start(this) }, 250)
            }
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_VPN && resultCode == RESULT_OK) {
            try {
                HybridVpnService.start(this)
            } catch (t: Throwable) {
                AppState.status = AppState.Status.ERROR
                AppState.lastError = "Ошибка старта VPN: ${t.message}"
                refreshHomeState()
            }
        }
    }

    // ==================== AUTOPILOT DIALOG ====================
    private fun openAutopilotDialog() {
        val tester = StrategyTester(this)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(12))
            setBackgroundColor(colCard)
        }
        val statusTv = TextView(this).apply {
            text = "Подготовка к проверке стратегий..."
            textSize = 14f
            setTextColor(colText)
            typeface = Typeface.DEFAULT_BOLD
        }
        val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = Strategies.ALL.size
            progress = 0
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10); bottomMargin = dp(10) }
        }
        val listTv = TextView(this).apply {
            textSize = 12f
            setTextColor(colMuted)
            typeface = Typeface.MONOSPACE
        }
        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(220)
            )
            addView(listTv)
        }
        box.addView(statusTv)
        box.addView(bar)
        box.addView(scroll)

        val dlg = AlertDialog.Builder(this)
            .setTitle("Автоподбор стратегии")
            .setView(box)
            .setCancelable(false)
            .setNegativeButton("Отмена") { d, _ ->
                tester.cancel()
                d.dismiss()
            }
            .create()
        dlg.show()

        Thread {
            tester.runAutopilot(
                onProgress = { idx, total, cur, results ->
                    uiHandler.post {
                        statusTv.text = "Тест $idx/$total: ${cur.title}"
                        bar.progress = idx
                        listTv.text = results.joinToString("\n") { r ->
                            val mark = if (r.passed == r.total) "✅" else if (r.passed > 0) "🟡" else "❌"
                            "$mark ${r.passed}/${r.total} (${if (r.passed > 0) "${r.avgMs}мс" else "—"})  ${r.strategy.title}"
                        }
                    }
                },
                onComplete = { best, sorted, netType ->
                    uiHandler.post {
                        if (!dlg.isShowing) return@post
                        bar.progress = Strategies.ALL.size
                        listTv.text = sorted.joinToString("\n") { r ->
                            val mark = if (r.passed == r.total) "✅" else if (r.passed > 0) "🟡" else "❌"
                            "$mark ${r.passed}/${r.total} (${if (r.passed > 0) "${r.avgMs}мс" else "—"})  ${r.strategy.title}"
                        }
                        if (best != null) {
                            statusTv.text = "Лучшая для ${NetworkHelper.networkLabel(netType)}: ${best.strategy.title} (${best.passed}/${best.total})"
                            statusTv.setTextColor(colGreen)
                            refreshHomeState()
                            reloadIfRunning()
                        } else {
                            statusTv.text = "Ни одна стратегия не прошла тест. Попробуйте сменить DNS в настройках."
                            statusTv.setTextColor(colAmber)
                        }
                        dlg.getButton(AlertDialog.BUTTON_NEGATIVE)?.text = "Готово"
                    }
                }
            )
        }.start()
    }

    // ==================== TAB 2: APPS (SPLIT TUNNELING) ====================
    private fun buildAppsTab(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(8))
        }

        val modeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
        }

        val btnExclude = TextView(this)
        val btnInclude = TextView(this)

        fun styleModes() {
            val m = Prefs.getAppFilterMode(this)
            btnExclude.text = "Все, кроме выбранных"
            btnExclude.gravity = Gravity.CENTER
            btnExclude.setPadding(dp(8), dp(10), dp(8), dp(10))
            btnExclude.setTextColor(if (m == Prefs.FILTER_EXCLUDE) Color.WHITE else colMuted)
            btnExclude.background = roundRect(if (m == Prefs.FILTER_EXCLUDE) colPrimary else colCard, 12)
            btnExclude.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(6) }

            btnInclude.text = "Только выбранные"
            btnInclude.gravity = Gravity.CENTER
            btnInclude.setPadding(dp(8), dp(10), dp(8), dp(10))
            btnInclude.setTextColor(if (m == Prefs.FILTER_INCLUDE) Color.WHITE else colMuted)
            btnInclude.background = roundRect(if (m == Prefs.FILTER_INCLUDE) colPrimary else colCard, 12)
            btnInclude.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp(6) }
        }
        styleModes()

        btnExclude.setOnClickListener {
            Prefs.setAppFilterMode(this, Prefs.FILTER_EXCLUDE)
            styleModes()
        }
        btnInclude.setOnClickListener {
            Prefs.setAppFilterMode(this, Prefs.FILTER_INCLUDE)
            styleModes()
        }
        modeRow.addView(btnExclude)
        modeRow.addView(btnInclude)
        root.addView(modeRow)

        val searchBox = EditText(this).apply {
            hint = "Поиск приложения..."
            setHintTextColor(colMuted)
            setTextColor(colText)
            textSize = 14f
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = roundRect(colCard, 12)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        }
        root.addView(searchBox)

        val listContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        fun renderList(query: String) {
            listContainer.removeAllViews()
            val selected = Prefs.getSelectedApps(this)
            val q = query.trim().lowercase()
            val filtered = installedApps.filter {
                q.isEmpty() || it.label.lowercase().contains(q) || it.pkg.lowercase().contains(q)
            }.sortedWith(compareByDescending<AppEntry> { selected.contains(it.pkg) }.thenBy { it.label.lowercase() })

            for (app in filtered) {
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(12), dp(10), dp(12), dp(10))
                    background = roundRect(colCard, 12)
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(6) }
                }
                val iconView = ImageView(this).apply {
                    setImageDrawable(app.icon)
                    layoutParams = LinearLayout.LayoutParams(dp(34), dp(34)).apply { rightMargin = dp(12) }
                }
                val txtCol = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
                txtCol.addView(TextView(this).apply {
                    text = app.label
                    textSize = 14f
                    setTextColor(colText)
                })
                txtCol.addView(TextView(this).apply {
                    text = app.pkg
                    textSize = 11f
                    setTextColor(colMuted)
                })
                val cb = CheckBox(this).apply {
                    isChecked = selected.contains(app.pkg)
                    setOnCheckedChangeListener { _, checked ->
                        val cur = Prefs.getSelectedApps(this@MainActivity)
                        if (checked) cur.add(app.pkg) else cur.remove(app.pkg)
                        Prefs.setSelectedApps(this@MainActivity, cur)
                    }
                }
                row.setOnClickListener { cb.isChecked = !cb.isChecked }
                row.addView(iconView)
                row.addView(txtCol)
                row.addView(cb)
                listContainer.addView(row)
            }
        }

        // Quick preset button for RU banks & gov services
        val bankBtn = makePrimaryButton("🛡️ Авто-выбор банков и гос-сервисов (РФ)", colCardAlt) {
            val keywords = listOf(
                "sberbank", "tinkoff", "vtb", "alfabank", "gazprombank", "raiffeisen",
                "gosuslugi", "ozon", "wildberries", "yandex", "vkontakte", "vk.im",
                "megafon", "mts.", "beeline", "tele2", "pochtabank", "sovcombank", "nalog"
            )
            val cur = Prefs.getSelectedApps(this)
            var added = 0
            for (app in installedApps) {
                if (keywords.any { app.pkg.lowercase().contains(it) }) {
                    if (cur.add(app.pkg)) added++
                }
            }
            Prefs.setAppFilterMode(this, Prefs.FILTER_EXCLUDE)
            Prefs.setSelectedApps(this, cur)
            styleModes()
            renderList(searchBox.text.toString())
            Toast.makeText(this, "Добавлено в исключения: $added", Toast.LENGTH_SHORT).show()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        }
        root.addView(bankBtn)

        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
            addView(listContainer)
        }
        root.addView(scroll)

        searchBox.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                renderList(s?.toString() ?: "")
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        if (!appsLoaded) {
            listContainer.addView(TextView(this).apply {
                text = "Загрузка списка приложений..."
                setTextColor(colMuted)
                gravity = Gravity.CENTER
                setPadding(0, dp(32), 0, dp(32))
            })
            Thread {
                val pm = packageManager
                val apps = pm.getInstalledApplications(PackageManager.GET_META_DATA)
                    .filter { it.packageName != packageName && pm.getLaunchIntentForPackage(it.packageName) != null }
                    .map {
                        AppEntry(
                            label = pm.getApplicationLabel(it).toString(),
                            pkg = it.packageName,
                            icon = try { pm.getApplicationIcon(it) } catch (_: Throwable) { null }
                        )
                    }
                installedApps = apps
                appsLoaded = true
                uiHandler.post {
                    if (currentTab == 1) renderList(searchBox.text.toString())
                }
            }.start()
        } else {
            renderList("")
        }

        return root
    }

    // ==================== TAB 3: SETTINGS ====================
    private fun buildSettingsTab(): View {
        val scroll = ScrollView(this)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(28))
        }
        scroll.addView(col)

        // General card
        val genCard = makeCard()
        genCard.addView(makeSectionTitle("ОСНОВНЫЕ НАСТРОЙКИ"))

        val modeVal = if (Prefs.getRunMode(this) == Prefs.MODE_PROXY) "Локальный прокси" else "VPN (в 1 клик)"
        genCard.addView(makeActionRow("Режим работы", modeVal) {
            val items = arrayOf("VPN в 1 клик (рекомендуется)", "Локальный прокси (без VPN-слота, как NoDPI)")
            AlertDialog.Builder(this)
                .setTitle("Выберите режим")
                .setItems(items) { _, which ->
                    Prefs.setRunMode(this, which)
                    switchTab(2)
                }.show()
        })
        genCard.addView(makeDivider())

        genCard.addView(makeActionRow("DNS-сервер в VPN", dnsName(Prefs.getDnsServer(this))) {
            val labels = arrayOf("Cloudflare (1.1.1.1)", "Google (8.8.8.8)", "Quad9 (9.9.9.9)", "AdGuard (94.140.14.14)", "Системный DNS")
            val values = arrayOf(Prefs.DNS_CLOUDFLARE, Prefs.DNS_GOOGLE, Prefs.DNS_QUAD9, Prefs.DNS_ADGUARD, Prefs.DNS_SYSTEM)
            AlertDialog.Builder(this)
                .setTitle("DNS-сервер")
                .setItems(labels) { _, which ->
                    Prefs.setDnsServer(this, values[which])
                    switchTab(2)
                }.show()
        })
        genCard.addView(makeDivider())

        genCard.addView(makeActionRow("Шифрованный DNS Android (Private DNS)", "Открыть системные настройки сети") {
            try {
                startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS))
            } catch (_: Throwable) {
                startActivity(Intent(Settings.ACTION_SETTINGS))
            }
        })
        genCard.addView(makeDivider())

        genCard.addView(makeSwitchRow(
            "Автосмена стратегии Wi-Fi ↔ 4G/5G",
            "Отдельная сохранённая стратегия для дома и мобильной сети",
            Prefs.isNetworkAutoSwitch(this)
        ) { Prefs.setNetworkAutoSwitch(this, it) })
        genCard.addView(makeDivider())

        genCard.addView(makeSwitchRow(
            "Раздача прокси по Wi-Fi (0.0.0.0)",
            "Позволяет подключать ПК, ТВ и iPad через ваш телефон",
            Prefs.isLanAccess(this)
        ) {
            Prefs.setLanAccess(this, it)
            reloadIfRunning()
        })
        genCard.addView(makeDivider())

        genCard.addView(makeSwitchRow(
            "Автозапуск при включении телефона",
            "Запускает обход в фоне после перезагрузки устройства",
            Prefs.isAutostart(this)
        ) { Prefs.setAutostart(this, it) })
        genCard.addView(makeDivider())

        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        val unrestricted = pm.isIgnoringBatteryOptimizations(packageName)
        genCard.addView(makeActionRow(
            "Фоновая работа (батарея)",
            if (unrestricted) "Без ограничений (отлично)" else "Ограничено системой — нажмите, чтобы разрешить"
        ) {
            try {
                val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                    data = Uri.parse("package:$packageName")
                }
                startActivity(intent)
            } catch (_: Throwable) {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }
        })
        col.addView(genCard)

        // Expert card
        val expCard = makeCard().apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(14) }
        }
        expCard.addView(makeSwitchRow(
            "🔧 Режим эксперта",
            "Ручной выбор пресетов, свои CLI-аргументы ciadpi и порт",
            Prefs.isExpertMode(this)
        ) {
            Prefs.setExpertMode(this, it)
            switchTab(2)
        })

        if (Prefs.isExpertMode(this)) {
            val netType = NetworkHelper.currentNetworkType(this)
            val currentStrat = Strategies.byId(Prefs.getStrategyId(this, netType))
            expCard.addView(makeDivider())
            expCard.addView(makeActionRow(
                "Стратегия (${NetworkHelper.networkLabel(netType)})",
                "${currentStrat.title}  [${currentStrat.args.joinToString(" ")}]"
            ) {
                val titles = Strategies.ALL.map { "${it.title}\n${it.args.joinToString(" ")}" }.toTypedArray()
                AlertDialog.Builder(this)
                    .setTitle("Выбор стратегии")
                    .setItems(titles) { _, which ->
                        Prefs.setStrategyId(this, netType, Strategies.ALL[which].id)
                        reloadIfRunning()
                        switchTab(2)
                    }.show()
            })
            expCard.addView(makeDivider())
            expCard.addView(makeActionRow(
                "Свои аргументы ciadpi",
                Prefs.getCustomArgs(this).ifEmpty { "Не заданы (используется выбранный пресет)" }
            ) {
                val input = EditText(this).apply {
                    setText(Prefs.getCustomArgs(this@MainActivity))
                    hint = "Например: -A torst -o1 -r1+s -a1"
                }
                AlertDialog.Builder(this)
                    .setTitle("Аргументы ciadpi")
                    .setView(input)
                    .setPositiveButton("Сохранить") { _, _ ->
                        Prefs.setCustomArgs(this, input.text.toString())
                        reloadIfRunning()
                        switchTab(2)
                    }
                    .setNeutralButton("Сбросить") { _, _ ->
                        Prefs.setCustomArgs(this, "")
                        reloadIfRunning()
                        switchTab(2)
                    }
                    .setNegativeButton("Отмена", null)
                    .show()
            })
            expCard.addView(makeDivider())
            expCard.addView(makeActionRow("Порт прокси", Prefs.getProxyPort(this).toString()) {
                val input = EditText(this).apply {
                    inputType = InputType.TYPE_CLASS_NUMBER
                    setText(Prefs.getProxyPort(this@MainActivity).toString())
                }
                AlertDialog.Builder(this)
                    .setTitle("Порт локального прокси")
                    .setView(input)
                    .setPositiveButton("Сохранить") { _, _ ->
                        input.text.toString().toIntOrNull()?.let { Prefs.setProxyPort(this, it) }
                        switchTab(2)
                    }
                    .setNegativeButton("Отмена", null)
                    .show()
            })
        }
        col.addView(expCard)

        // Diagnostics / Logs button
        val logBtn = makePrimaryButton("📋 Показать журнал работы (логи)", colCardAlt) {
            val txt = AppState.getLogsText().ifEmpty { "Журнал пока пуст." }
            AlertDialog.Builder(this)
                .setTitle("Журнал HybridDPI")
                .setMessage(txt)
                .setPositiveButton("Копировать") { _, _ ->
                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("HybridDPI Logs", txt))
                    Toast.makeText(this, "Логи скопированы", Toast.LENGTH_SHORT).show()
                }
                .setNeutralButton("Очистить") { _, _ -> AppState.clearLogs() }
                .setNegativeButton("Закрыть", null)
                .show()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(14) }
        }
        col.addView(logBtn)

        return scroll
    }

    // ==================== UI HELPERS ====================
    private fun makeNavTab(label: String, onClick: () -> Unit) = TextView(this).apply {
        text = label
        textSize = 13f
        gravity = Gravity.CENTER
        setPadding(dp(8), dp(11), dp(8), dp(11))
        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            leftMargin = dp(4); rightMargin = dp(4)
        }
        setOnClickListener { onClick() }
    }

    private fun makeCard() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(14), dp(16), dp(14))
        background = roundRect(colCard, 16)
    }

    private fun makeSectionTitle(title: String) = TextView(this).apply {
        text = title
        textSize = 11f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(Color.parseColor("#60A5FA"))
        setPadding(0, 0, 0, dp(8))
    }

    private fun makeSwitchRow(title: String, subtitle: String, checked: Boolean, onToggle: (Boolean) -> Unit): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(6), 0, dp(6))
        }
        val textCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                rightMargin = dp(12)
            }
        }
        textCol.addView(TextView(this).apply {
            text = title
            textSize = 14f
            setTextColor(colText)
        })
        textCol.addView(TextView(this).apply {
            text = subtitle
            textSize = 12f
            setTextColor(colMuted)
        })
        val sw = Switch(this).apply {
            isChecked = checked
            setOnCheckedChangeListener { _, isChecked -> onToggle(isChecked) }
        }
        row.setOnClickListener { sw.isChecked = !sw.isChecked }
        row.addView(textCol)
        row.addView(sw)
        return row
    }

    private fun makeActionRow(title: String, subtitle: String, onClick: () -> Unit): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, dp(8))
            setOnClickListener { onClick() }
        }
        row.addView(TextView(this).apply {
            text = title
            textSize = 14f
            setTextColor(colText)
        })
        row.addView(TextView(this).apply {
            text = subtitle
            textSize = 12f
            setTextColor(colMuted)
        })
        return row
    }

    private fun makePrimaryButton(label: String, bgColor: Int, onClick: () -> Unit) = TextView(this).apply {
        text = label
        textSize = 14f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER
        setPadding(dp(16), dp(14), dp(16), dp(14))
        background = roundRect(bgColor, 14)
        setOnClickListener { onClick() }
    }

    private fun makeDivider() = View(this).apply {
        setBackgroundColor(Color.parseColor("#1E293B"))
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1)).apply {
            topMargin = dp(4); bottomMargin = dp(4)
        }
    }

    private fun roundRect(color: Int, radiusDp: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radiusDp).toFloat()
    }

    private fun circleDrawable(fill: Int, strokeColor: Int, strokeDp: Int) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(fill)
        setStroke(dp(strokeDp), strokeColor)
    }

    private fun dnsName(ip: String): String = when (ip) {
        Prefs.DNS_CLOUDFLARE -> "Cloudflare (1.1.1.1)"
        Prefs.DNS_GOOGLE -> "Google (8.8.8.8)"
        Prefs.DNS_QUAD9 -> "Quad9 (9.9.9.9)"
        Prefs.DNS_ADGUARD -> "AdGuard (94.140.14.14)"
        else -> "Системный"
    }

    private fun fmtBytes(bytes: Long): String = when {
        bytes < 1024 -> "$bytes Б"
        bytes < 1024 * 1024 -> String.format(Locale.US, "%.1f КБ", bytes / 1024.0)
        bytes < 1024L * 1024 * 1024 -> String.format(Locale.US, "%.1f МБ", bytes / (1024.0 * 1024.0))
        else -> String.format(Locale.US, "%.2f ГБ", bytes / (1024.0 * 1024.0 * 1024.0))
    }

    private fun requestNotifPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33) {
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIF)
            }
        }
    }
}

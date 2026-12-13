package com.mikan3nd.winbrowser

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.app.DownloadManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.net.http.SslError
import android.os.Bundle
import android.content.res.Configuration
import android.os.Environment
import android.os.Message
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.SslErrorHandler
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject

class MainActivity : Activity() {
    companion object {
        private const val HOME_URL = "https://www.google.com"
        private const val NEW_TAB_URL = "about:winbrowser-newtab"
        private const val NEW_TAB_BASE_URL = "https://winbrowser.local/"
        private const val FILE_CHOOSER_REQUEST = 4101
        private const val SESSION_KEY = "open_tabs"
        private const val MAX_RESTORED_TABS = 8
        private const val MAX_RECENTLY_CLOSED_TABS = 10
        private val SEARCH_ENGINES = listOf("Google", "Bing", "DuckDuckGo", "Yahoo! JAPAN")
        private val SEARCH_ENGINE_IDS = listOf("google", "bing", "duckduckgo", "yahoo")
    }

    private data class BrowserTab(
        val webView: WebView,
        var title: String = "新しいタブ",
        var url: String = HOME_URL,
        var isNewTab: Boolean = false
    )

    private data class ClosedTab(val url: String, val title: String, val isNewTab: Boolean)

    private lateinit var root: FrameLayout
    private lateinit var appLayout: LinearLayout
    private lateinit var addressRow: LinearLayout
    private lateinit var toolbarScroll: HorizontalScrollView
    private lateinit var settingsScroll: HorizontalScrollView
    private lateinit var addressBar: EditText
    private lateinit var progressBar: ProgressBar
    private lateinit var webContainer: FrameLayout

    private val tabs = mutableListOf<BrowserTab>()
    private val recentlyClosedTabs = mutableListOf<ClosedTab>()
    private var currentTabIndex = -1
    private var pendingFileCallback: ValueCallback<Array<Uri>>? = null
    private var fullscreenView: View? = null
    private var fullscreenCallback: WebChromeClient.CustomViewCallback? = null
    private var desktopMode = true
    private var windowsUA = true
    private var javascriptEnabled = true
    private var cookiesEnabled = true
    private var fullscreen = false
    private var searchEngine = "google"
    private var defaultTextZoom = 100

    private val prefs by lazy {
        getSharedPreferences("winbrowser_settings", Context.MODE_PRIVATE)
    }
    private val currentTab: BrowserTab? get() = tabs.getOrNull(currentTabIndex)
    private val currentWebView: WebView? get() = currentTab?.webView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        desktopMode = prefs.getBoolean("desktop", true)
        windowsUA = prefs.getBoolean("windows_ua", true)
        javascriptEnabled = prefs.getBoolean("javascript", true)
        cookiesEnabled = prefs.getBoolean("cookies", true)
        searchEngine = prefs.getString("search_engine", "google")
            ?.takeIf { it in SEARCH_ENGINE_IDS } ?: "google"
        defaultTextZoom = prefs.getInt("text_zoom", 100).coerceIn(60, 200)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        try {
            buildInterface()
            restoreSessionOrOpenHome()
        } catch (error: Throwable) {
            showStartupError(error)
        }
    }

    private fun showStartupError(error: Throwable) {
        val details = android.util.Log.getStackTraceString(error)
        android.util.Log.e("WinBrowser", "Startup failed", error)
        val message = android.widget.TextView(this).apply {
            text = "WinBrowserを起動できませんでした。\n\n" +
                error.javaClass.simpleName + ": " + (error.message ?: "詳細なし") +
                "\n\n開発者にこの画面の内容を送ってください。\n\n" + details
            textSize = 14f
            setTextIsSelectable(true)
            setPadding(dp(24), dp(32), dp(24), dp(32))
        }
        setContentView(android.widget.ScrollView(this).apply {
            addView(message)
        })
    }

    private fun buildInterface() {
        root = FrameLayout(this)
        appLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(android.graphics.Color.rgb(246, 248, 252))
        }
        progressBar = ProgressBar(this, null,
            android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            visibility = View.GONE
            progressTintList = android.content.res.ColorStateList.valueOf(
                android.graphics.Color.rgb(65, 119, 221)
            )
        }

        // Chrome-like desktop tab strip.
        val tabStrip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(3), dp(8), dp(3))
            setBackgroundColor(android.graphics.Color.rgb(25, 34, 52))
        }
        addButton(tabStrip, "＋") { openNewTab(NEW_TAB_URL) }
        toolbarScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(tabStrip)
        }

        addressBar = EditText(this).apply {
            setSingleLine(true)
            textSize = 15f
            hint = "Google で検索または URL を入力"
            imeOptions = EditorInfo.IME_ACTION_GO
            setPadding(dp(13), 0, dp(10), 0)
            setSelectAllOnFocus(true)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_VARIATION_URI
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(android.graphics.Color.rgb(246, 248, 252))
                cornerRadius = dp(18).toFloat()
                setStroke(1, android.graphics.Color.rgb(224, 230, 240))
            }
            setOnEditorActionListener { _, actionId, event ->
                if (actionId == EditorInfo.IME_ACTION_GO ||
                    event?.keyCode == KeyEvent.KEYCODE_ENTER) {
                    navigate()
                    true
                } else false
            }
            onFocusChangeListener = View.OnFocusChangeListener { view, focused ->
                (view.background as? android.graphics.drawable.GradientDrawable)?.setStroke(
                    1,
                    if (focused) android.graphics.Color.rgb(100, 148, 235)
                    else android.graphics.Color.rgb(224, 230, 240)
                )
            }
        }

        addressRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(5), dp(5), dp(5), dp(5))
            setBackgroundColor(android.graphics.Color.WHITE)
            addButton(this, "‹") {
                currentWebView?.let { if (it.canGoBack()) it.goBack() }
            }
            addView(addressBar, LinearLayout.LayoutParams(0, dp(40), 1f).apply {
                setMargins(dp(3), 0, dp(3), 0)
            })
            addButton(this, "↻") { currentWebView?.reload() }
            addButton(this, "⋮") { showMenu() }
            elevation = dp(2).toFloat()
        }

        // Retain advanced controls in the menu instead of crowding the toolbar.
        val settings = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        addButton(settings, "PC表示") {
            desktopMode = !desktopMode
            saveSettings()
            applySettings()
            currentWebView?.reload()
            toast("PC表示: " + if (desktopMode) "ON" else "OFF")
        }
        addButton(settings, "UA切替") { showUaDialog() }
        addButton(settings, "JS切替") {
            javascriptEnabled = !javascriptEnabled
            saveSettings()
            applySettings()
            currentWebView?.reload()
            toast("JavaScript: " + if (javascriptEnabled) "ON" else "OFF")
        }
        addButton(settings, "全画面") { toggleFullscreen() }
        addButton(settings, "検索") { showFindDialog() }
        addButton(settings, "共有") { sharePage() }
        settingsScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            visibility = View.GONE
            addView(settings)
        }

        webContainer = FrameLayout(this)
        appLayout.addView(toolbarScroll,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(42)))
        appLayout.addView(addressRow,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(54)))
        appLayout.addView(progressBar)
        appLayout.addView(settingsScroll)
        appLayout.addView(webContainer,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(appLayout, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ))
        setContentView(root)
        // Android 15+ enforces edge-to-edge for apps targeting API 35.
        // Keep browser controls below the status bar and above the navigation bar.
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            root.setOnApplyWindowInsetsListener { view, insets ->
                val safeInsets = insets.getInsets(
                    WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
                )
                val top = if (fullscreen || fullscreenView != null) 0 else safeInsets.top
                val bottom = if (fullscreen || fullscreenView != null) 0 else safeInsets.bottom
                view.setPadding(safeInsets.left, top, safeInsets.right, bottom)
                insets
            }
            root.requestApplyInsets()
        }
        updateLayoutForOrientation(resources.configuration.orientation)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        updateLayoutForOrientation(newConfig.orientation)
    }

    private fun updateLayoutForOrientation(orientation: Int) {
        val landscape = orientation == Configuration.ORIENTATION_LANDSCAPE
        addressRow.visibility = if (fullscreen) View.GONE else View.VISIBLE
        toolbarScroll.visibility = if (fullscreen) View.GONE else View.VISIBLE
        settingsScroll.visibility = View.GONE
        toolbarScroll.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(if (landscape) 36 else 42)
        )
        addressRow.setPadding(dp(6), dp(if (landscape) 2 else 5),
            dp(6), dp(if (landscape) 2 else 5))
        addressBar.textSize = if (landscape) 13f else 14f
    }

    private fun addButton(parent: LinearLayout, label: String, action: () -> Unit) {
        val button = Button(this).apply {
            text = label
            textSize = if (label.length > 3) 10f else 17f
            isAllCaps = false
            minWidth = dp(40)
            minimumWidth = dp(40)
            minHeight = dp(38)
            setPadding(dp(3), 0, dp(3), 0)
            gravity = Gravity.CENTER
            includeFontPadding = false
            setTextColor(android.graphics.Color.rgb(48, 63, 86))
            val buttonShape = android.graphics.drawable.GradientDrawable().apply {
                setColor(android.graphics.Color.rgb(239, 243, 250))
                cornerRadius = dp(13).toFloat()
            }
            background = android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(android.graphics.Color.rgb(213, 226, 249)),
                buttonShape,
                null
            )
            contentDescription = when (label) {
                "‹" -> "戻る"
                "›" -> "進む"
                "↻" -> "再読み込み"
                "★" -> "ブックマーク"
                "⋮" -> "メニュー"
                else -> label
            }
            setOnClickListener { action() }
        }
        parent.addView(button, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)
        ))
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density + 0.5f).toInt()

    @SuppressLint("SetJavaScriptEnabled")
    private fun openNewTab(url: String) {
        val view = try {
            WebView(this)
        } catch (error: Throwable) {
            showStartupError(error)
            return
        }
        configureWebView(view)
        val isNewTab = url == NEW_TAB_URL
        tabs.add(BrowserTab(view, isNewTab = isNewTab))
        switchToTab(tabs.lastIndex)
        if (isNewTab) {
            loadNewTabPage(view)
        } else {
            view.loadUrl(url)
        }
        renderTabStrip()
    }

    private fun loadNewTabPage(view: WebView) {
        view.loadDataWithBaseURL(
            NEW_TAB_BASE_URL,
            newTabHtml(),
            "text/html",
            "UTF-8",
            null
        )
    }

    private fun newTabHtml(): String = """
        <!doctype html>
        <html lang="ja">
        <head>
          <meta charset="utf-8">
          <meta name="viewport" content="width=device-width, initial-scale=1">
          <title>新しいタブ - WinBrowser</title>
          <style>
            * { box-sizing: border-box; }
            html { min-width: 0; overflow-x: hidden; }
            body {
              margin: 0; min-height: 100vh; min-height: 100dvh; color: #172033;
              font-family: Inter, Arial, "Noto Sans JP", sans-serif;
              background: radial-gradient(ellipse at 50% 0%, #e6efff 0, #f7f9fd 48%, #f7f9fd 100%);
            }
            .page { width: 100%; max-width: 980px; margin: 0 auto;
              min-height: 100vh; min-height: 100dvh;
              padding: clamp(24px, 7vh, 72px) clamp(16px, 5vw, 40px) 32px; }
            .brand { text-align: center; font-size: clamp(30px, 7vw, 48px); font-weight: 650;
              letter-spacing: -1.8px; margin: 0 0 9px; color: #1d2a43; }
            .brand span { color: #3978e8; }
            .tagline { max-width: 100%; padding: 0 8px; text-align: center; margin: 0 0 20px; color: #71809a;
              font-size: 13px; letter-spacing: .15px; }
            .clock { display: flex; align-items: center; justify-content: center;
              flex-wrap: wrap; max-width: 100%; gap: 6px 9px; margin: 0 0 22px;
              color: #7888a2; font-size: 12px; text-align: center; }
            .clock-time { flex: 0 0 auto; white-space: nowrap;
              color: #34435d; font-size: 14px; font-weight: 650; }
            #local-date { min-width: 0; max-width: 100%; overflow-wrap: anywhere; }
            form { width: 100%; max-width: 690px; margin: 0 auto; }
            .search {
              display: flex; align-items: center; gap: 12px; background: rgba(255,255,255,.94);
              border: 1px solid #e0e7f2; border-radius: 20px; padding: 0 17px;
              height: 58px; box-shadow: 0 8px 28px #27436d12;
            }
            .search:focus-within { border-color: #8bb2ff; box-shadow: 0 8px 30px #3978e826; }
            input { border: 0; outline: 0; flex: 1; min-width: 0;
              font-size: 16px; background: transparent; color: #172033; }
            .search-icon { display: grid; place-items: center; color: #7486a2; }
            .search-icon svg { width: 19px; height: 19px; }
            .search-action { width: 36px; height: 36px; border: 0; border-radius: 12px;
              display: grid; place-items: center; color: white; background: #3978e8; }
            .search-action svg { width: 17px; height: 17px; }
            .section-title { display: flex; align-items: center; justify-content: space-between;
              width: 100%; max-width: 690px; min-width: 0; margin: 30px auto 0;
              color: #34435d; font-size: 13px; font-weight: 650; }
            .shortcuts { display: grid; grid-template-columns: repeat(3,minmax(0,1fr));
              gap: 8px; margin: 10px auto 0; max-width: 690px; }
            a.shortcut { min-width: 0; padding: 12px 4px; text-align: center;
              text-decoration: none; color: #44516a; border-radius: 16px; transition: background .15s, transform .15s; }
            a.shortcut:hover { background: #eaf0fa; transform: translateY(-2px); }
            .bubble { width: 46px; height: 46px; border-radius: 15px;
              display: grid; place-items: center; margin: 0 auto 9px;
              background: linear-gradient(145deg,#e7efff,#dbe8ff); color: #2865c6; font-size: 20px; font-weight: 650; }
            .shortcut:nth-child(1) .bubble { color: #4285f4; background: #fff; border: 1px solid #e6eaf1; }
            .shortcut:nth-child(2) .bubble { color: #fff; background: #252b36; font-size: 14px; }
            .shortcut:nth-child(3) .bubble { color: #fff; background: #7b49d8; }
            .shortcut:nth-child(4) .bubble { color: #fff; background: #f06c44; }
            .shortcut:nth-child(5) .bubble { color: #fff; background: #131a24; }
            .shortcut:nth-child(6) .bubble { color: #fff; background: #526b9a; }
            .name { display: block; font-size: 12px; line-height: 1.35; overflow-wrap: anywhere; }
            .section { margin: 42px auto 0; max-width: 690px; color: #71809a;
              font-size: 13px; }
            .cards { display: grid; grid-template-columns: repeat(auto-fit,minmax(210px,1fr));
              gap: 12px; margin-top: 13px; }
            .card { background: rgba(255,255,255,.86); border: 1px solid #e5eaf3;
              border-radius: 16px; padding: 17px; min-height: 88px; line-height: 1.55; }
            .card b { display: block; color: #34435d; margin-bottom: 5px; }
            @media (min-width: 520px) { .shortcuts { grid-template-columns: repeat(6,minmax(0,1fr)); } }
            @media (max-width: 360px) {
              .page { padding: 22px 12px 24px; }
              .tagline { margin-bottom: 15px; }
              .clock { display: grid; grid-template-columns: minmax(0,1fr); gap: 2px; margin-bottom: 17px; }
              .clock > [aria-hidden="true"] { display: none; }
              #local-date { justify-self: center; text-align: center; }
              .section-title { margin-top: 22px; }
              .section { margin-top: 28px; }
              .search { height: 52px; padding: 0 13px; }
              .bubble { width: 42px; height: 42px; }
            }
            @media (orientation: landscape) and (max-height: 500px) {
              .page { padding-top: 12px; padding-bottom: 18px; }
              .brand { font-size: clamp(26px, 5vw, 36px); margin-bottom: 4px; }
              .tagline { margin-bottom: 10px; }
              .clock { gap: 4px 8px; margin-bottom: 12px; }
              .section-title { margin-top: 16px; }
              .section { margin-top: 18px; }
              .cards { gap: 8px; margin-top: 8px; }
              .card { min-height: 0; padding: 12px; }
            }
            @media (prefers-color-scheme: dark) {
              body { color: #e7ecf5; background: radial-gradient(ellipse at 50% 0%, #1d2a42, #111827 70%); }
              .brand { color: #eef3fc; } .tagline,.section,.clock { color: #a5b1c5; }
              .search,.card { background: #1b2638; border-color: #344157; }
              input { color: #eff4fc; } .name { color: #d3dcec; }
              .clock-time,.section-title { color: #e1e9f5; }
              a.shortcut:hover { background: #26344a; } .card b { color: #e1e9f5; }
            }
          </style>
        </head>
        <body>
          <main class="page">
            <h1 class="brand"><span>W</span>inBrowser</h1>
            <p class="tagline">PCサイトを、スマートフォンでも快適に。</p>
            <div class="clock" aria-label="現在日時">
              <span class="clock-time" id="local-time">--:--</span>
              <span aria-hidden="true">·</span>
              <span id="local-date">日付を表示</span>
            </div>
            <form onsubmit="event.preventDefault(); const q=this.q.value.trim(); if(!q)return; const looksLikeUrl=/^(https?:\/\/)?(localhost|(?:\d{1,3}\.){3}\d{1,3}|[\w-]+(?:\.[\w-]+)+)(:\d+)?(?:[\/?#].*)?$/i.test(q); location.href=looksLikeUrl?(q.match(/^https?:\/\//i)?q:'https://'+q):'https://www.google.com/search?q='+encodeURIComponent(q);">
              <div class="search"><span class="search-icon" aria-hidden="true"><svg viewBox="0 0 24 24" fill="none"><circle cx="10.8" cy="10.8" r="6.8" stroke="currentColor" stroke-width="1.8"/><path d="m16 16 4.2 4.2" stroke="currentColor" stroke-width="1.8" stroke-linecap="round"/></svg></span>
                <input name="q" type="search" autocomplete="off"
                  placeholder="Google で検索または URL を入力" aria-label="検索">
                <button class="search-action" type="submit" aria-label="検索"><svg viewBox="0 0 24 24" fill="none"><path d="M5 12h13m-5-5 5 5-5 5" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/></svg></button>
              </div>
            </form>
            <div class="section-title"><span>よく見るサイト</span><span style="font-size:11px;font-weight:400;color:#8290a7">クイックアクセス</span></div>
            <nav class="shortcuts" aria-label="ショートカット">
              <a class="shortcut" href="https://www.google.com/"><span class="bubble">G</span><span class="name">Google</span></a>
              <a class="shortcut" href="https://github.com/"><span class="bubble">GH</span><span class="name">GitHub</span></a>
              <a class="shortcut" href="https://www.yahoo.co.jp/"><span class="bubble">Y</span><span class="name">Yahoo! JAPAN</span></a>
              <a class="shortcut" href="https://tver.jp/"><span class="bubble">T</span><span class="name">TVer</span></a>
              <a class="shortcut" href="https://x.com/"><span class="bubble">X</span><span class="name">X</span></a>
              <a class="shortcut" href="https://www.wikipedia.org/"><span class="bubble">W</span><span class="name">Wikipedia</span></a>
            </nav>
            <section class="section">
              <b>WinBrowser</b>
              <div class="cards">
                <div class="card"><b>デスクトップ表示</b>PC向けレイアウトでWebサイトを表示します。</div>
                <div class="card"><b>プライベートな設定</b>Cookieや閲覧データはメニューから管理できます。</div>
              </div>
            </section>
          </main>
          <script>
            const updateClock = () => {
              const now = new Date();
              document.getElementById('local-time').textContent = now.toLocaleTimeString('ja-JP', {hour:'2-digit', minute:'2-digit'});
              document.getElementById('local-date').textContent = now.toLocaleDateString('ja-JP', {year:'numeric', month:'long', day:'numeric', weekday:'short'});
            };
            updateClock(); setInterval(updateClock, 60000);
          </script>
        </body>
        </html>
    """.trimIndent()
        .replace("https://www.google.com/search?q=", searchUrlPrefix())
        .replace("Google で検索または URL を入力", "${searchEngineName()} で検索または URL を入力")

    private fun renderTabStrip() {
        val strip = (toolbarScroll.getChildAt(0) as? LinearLayout) ?: return
        strip.removeAllViews()
        tabs.forEachIndexed { index, tab ->
            val label = (tab.title.takeIf { !tab.isNewTab && it.isNotBlank() } ?: "新しいタブ")
                .take(18)
            val item = Button(this).apply {
                text = label
                textSize = 11f
                isAllCaps = false
                isSingleLine = true
                ellipsize = android.text.TextUtils.TruncateAt.END
                minWidth = dp(100)
                setTextColor(if (index == currentTabIndex) android.graphics.Color.WHITE
                    else android.graphics.Color.rgb(218, 226, 239))
                setPadding(dp(10), 0, dp(10), 0)
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(if (index == currentTabIndex) android.graphics.Color.rgb(65, 119, 221)
                        else android.graphics.Color.rgb(43, 54, 75))
                    cornerRadius = dp(12).toFloat()
                }
                setOnClickListener { switchToTab(index) }
                setOnLongClickListener {
                    if (tabs.size > 1) {
                        currentTabIndex = index
                        closeCurrentTab()
                        renderTabStrip()
                    }
                    true
                }
            }
            strip.addView(item, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(36)
            ).apply { setMargins(dp(2), 0, dp(2), 0) })
        }
        val plus = Button(this).apply {
            text = "+"
            textSize = 21f
            isAllCaps = false
            setTextColor(android.graphics.Color.WHITE)
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(android.graphics.Color.rgb(43, 54, 75))
                cornerRadius = dp(12).toFloat()
            }
            setOnClickListener { openNewTab(NEW_TAB_URL) }
        }
        strip.addView(plus, LinearLayout.LayoutParams(dp(44), dp(36)))
        strip.post {
            strip.getChildAt(currentTabIndex)?.let { toolbarScroll.smoothScrollTo(it.left, 0) }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureWebView(view: WebView) {
        view.settings.apply {
            userAgentString = if (windowsUA) buildWindowsUserAgent()
                else WebSettings.getDefaultUserAgent(this@MainActivity)
            javaScriptEnabled = javascriptEnabled
            textZoom = defaultTextZoom
            domStorageEnabled = true
            databaseEnabled = true
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = false
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            useWideViewPort = desktopMode
            loadWithOverviewMode = desktopMode
            allowFileAccess = false
            allowContentAccess = true
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            if (android.os.Build.VERSION.SDK_INT >= 26) safeBrowsingEnabled = true
        }
        CookieManager.getInstance().apply {
            setAcceptCookie(cookiesEnabled)
            setAcceptThirdPartyCookies(view, cookiesEnabled)
        }

        view.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView, request: WebResourceRequest
            ): Boolean = handleUrl(request.url)

            @Suppress("DEPRECATION")
            override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean =
                handleUrl(Uri.parse(url))

            override fun onPageStarted(
                view: WebView, url: String, favicon: android.graphics.Bitmap?
            ) {
                updateTab(view, url, view.title)
                if (view == currentWebView) {
                    addressBar.setText(if (tabs.firstOrNull { it.webView == view }?.isNewTab == true) "" else url)
                    progressBar.visibility = View.VISIBLE
                }
            }

            override fun onPageFinished(view: WebView, url: String) {
                updateTab(view, url, view.title)
                if (view == currentWebView) {
                    addressBar.setText(if (tabs.firstOrNull { it.webView == view }?.isNewTab == true) "" else url)
                    progressBar.visibility = View.GONE
                }
                if (javascriptEnabled && windowsUA) injectWindowsProperties(view)
                if (tabs.firstOrNull { it.webView == view }?.isNewTab != true && !url.contains("winbrowser.local")) {
                    addHistory(view.title ?: url, url)
                }
                renderTabStrip()
            }

            override fun onReceivedSslError(
                view: WebView, handler: SslErrorHandler, error: SslError
            ) {
                handler.cancel()
                toast("安全な接続を確認できないため中止しました")
            }

            override fun onReceivedError(
                view: WebView, request: WebResourceRequest, error: WebResourceError
            ) {
                if (request.isForMainFrame) toast("ページを読み込めませんでした")
            }
        }

        view.setOnLongClickListener {
            val hit = view.hitTestResult
            if (hit.type != WebView.HitTestResult.SRC_ANCHOR_TYPE &&
                hit.type != WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE) {
                return@setOnLongClickListener false
            }
            val link = hit.extra?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
                ?: return@setOnLongClickListener false
            AlertDialog.Builder(this)
                .setItems(arrayOf("新しいタブで開く", "リンクをコピー")) { _, which ->
                    if (which == 0) openNewTab(link) else {
                        val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText("URL", link))
                        toast("リンクをコピーしました")
                    }
                }
                .show()
            true
        }

        view.webChromeClient = object : WebChromeClient() {
            override fun onCreateWindow(
                view: WebView?, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message?
            ): Boolean {
                if (!isUserGesture || resultMsg == null) return false
                val transport = resultMsg.obj as? WebView.WebViewTransport ?: return false
                val popup = WebView(this@MainActivity)
                configureWebView(popup)
                tabs.add(BrowserTab(popup, title = "新しいタブ", url = ""))
                switchToTab(tabs.lastIndex)
                transport.webView = popup
                resultMsg.sendToTarget()
                renderTabStrip()
                return true
            }

            override fun onProgressChanged(view: WebView?, progress: Int) {
                if (view == currentWebView) {
                    progressBar.progress = progress
                    progressBar.visibility =
                        if (progress >= 100) View.GONE else View.VISIBLE
                    title = view?.title ?: "WinBrowser"
                }
            }

            override fun onReceivedTitle(view: WebView?, pageTitle: String?) {
                if (view != null) updateTab(view, view.url, pageTitle)
            }

            override fun onShowFileChooser(
                webView: WebView?,
                callback: ValueCallback<Array<Uri>>?,
                params: FileChooserParams?
            ): Boolean {
                pendingFileCallback?.onReceiveValue(null)
                pendingFileCallback = callback
                val intent = try { params?.createIntent() } catch (_: Exception) { null }
                    ?: Intent(Intent.ACTION_GET_CONTENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                }
                if (params?.mode == FileChooserParams.MODE_OPEN_MULTIPLE) {
                    intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                }
                return try {
                    startActivityForResult(intent, FILE_CHOOSER_REQUEST)
                    true
                } catch (_: Exception) {
                    pendingFileCallback?.onReceiveValue(null)
                    pendingFileCallback = null
                    false
                }
            }

            override fun onShowCustomView(
                view: View?, callback: CustomViewCallback?
            ) {
                if (view == null || fullscreenView != null) {
                    callback?.onCustomViewHidden()
                    return
                }
                fullscreenView = view
                fullscreenCallback = callback
                appLayout.visibility = View.GONE
                root.addView(view, FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                ))
                setImmersive(true)
            }

            override fun onHideCustomView() { hideVideoFullscreen() }
        }

        view.setDownloadListener(DownloadListener { url, ua, disposition, mime, _ ->
            startDownload(url, ua, disposition, mime)
        })
    }

    private fun switchToTab(index: Int) {
        if (index !in tabs.indices) return
        currentTabIndex = index
        webContainer.removeAllViews()
        val view = tabs[index].webView
        (view.parent as? ViewGroup)?.removeView(view)
        webContainer.addView(view, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ))
        addressBar.setText(if (tabs[index].isNewTab) "" else (view.url ?: ""))
        addressBar.hint = if (tabs[index].isNewTab) "Google で検索または URL を入力" else ""
        renderTabStrip()
        title = view.title ?: "WinBrowser"
        progressBar.visibility = View.GONE
    }

    private fun updateTab(view: WebView, url: String?, titleText: String?) {
        val tab = tabs.firstOrNull { it.webView == view } ?: return
        if (tab.isNewTab && url?.startsWith("http") == true && !url.startsWith(NEW_TAB_BASE_URL)) {
            tab.isNewTab = false
        }
        tab.url = url ?: tab.url
        tab.title = titleText?.takeIf { it.isNotBlank() } ?: tab.url
    }

    private fun restoreSessionOrOpenHome() {
        val saved = try { JSONArray(prefs.getString(SESSION_KEY, "[]")) }
            catch (_: Exception) { JSONArray() }
        if (saved.length() == 0) {
            openNewTab(HOME_URL)
            return
        }
        val start = (saved.length() - MAX_RESTORED_TABS).coerceAtLeast(0)
        val restoredActive = (prefs.getInt("session_active", 0) - start)
            .coerceIn(0, saved.length() - start - 1)
        for (i in start until saved.length()) {
            val item = saved.optJSONObject(i) ?: continue
            val url = item.optString("url", HOME_URL)
            openNewTab(if (url == NEW_TAB_URL) NEW_TAB_URL else url)
        }
        if (tabs.isEmpty()) openNewTab(HOME_URL)
        else switchToTab(restoredActive.coerceIn(0, tabs.lastIndex))
    }

    private fun saveSession() {
        if (tabs.isEmpty()) return
        val start = (tabs.size - MAX_RESTORED_TABS).coerceAtLeast(0)
        val saved = JSONArray()
        for (i in start until tabs.size) {
            val tab = tabs[i]
            val pageUrl = if (tab.isNewTab) NEW_TAB_URL else
                (tab.webView.url?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
                    ?: tab.url.takeIf { it.startsWith("http://") || it.startsWith("https://") }
                    ?: HOME_URL)
            saved.put(JSONObject().put("url", pageUrl).put("title", tab.title))
        }
        prefs.edit()
            .putString(SESSION_KEY, saved.toString())
            .putInt("session_active", (currentTabIndex - start).coerceIn(0, saved.length() - 1))
            .commit()
    }

    private fun showTabsDialog() {
        if (tabs.isEmpty()) return
        val labels = tabs.mapIndexed { i, tab -> (i + 1).toString() + ". " + tab.title }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("タブ (" + tabs.size + ")")
            .setItems(labels) { _, which -> switchToTab(which) }
            .setPositiveButton("新しいタブ") { _, _ -> openNewTab(NEW_TAB_URL) }
            .setNeutralButton("現在のタブを閉じる") { _, _ -> closeCurrentTab() }
            .setNegativeButton("閉じる", null)
            .show()
    }

    private fun closeCurrentTab() {
        if (tabs.isEmpty()) return
        val currentIndex = currentTabIndex.coerceIn(0, tabs.lastIndex)
        val removed = tabs[currentIndex]
        rememberClosedTab(removed)
        tabs.removeAt(currentIndex)
        webContainer.removeView(removed.webView)
        removed.webView.stopLoading()
        removed.webView.destroy()
        if (tabs.isEmpty()) {
            currentTabIndex = -1
            openNewTab(NEW_TAB_URL)
        } else switchToTab((currentIndex - 1).coerceAtLeast(0))
    }

    private fun rememberClosedTab(tab: BrowserTab) {
        val url = if (tab.isNewTab) NEW_TAB_URL else
            (tab.webView.url?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
                ?: tab.url.takeIf { it.startsWith("http://") || it.startsWith("https://") }
                ?: HOME_URL)
        recentlyClosedTabs.add(0, ClosedTab(url, tab.title, tab.isNewTab))
        while (recentlyClosedTabs.size > MAX_RECENTLY_CLOSED_TABS) {
            recentlyClosedTabs.removeAt(recentlyClosedTabs.lastIndex)
        }
    }

    private fun showRecentlyClosedTabs() {
        if (recentlyClosedTabs.isEmpty()) {
            toast("閉じたタブはありません")
            return
        }
        val labels = recentlyClosedTabs.mapIndexed { index, tab ->
            "${index + 1}. " + (tab.title.takeIf { it.isNotBlank() } ?: tab.url)
        }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("最近閉じたタブ")
            .setItems(labels) { _, which ->
                val tab = recentlyClosedTabs.removeAt(which)
                openNewTab(if (tab.isNewTab) NEW_TAB_URL else tab.url)
            }
            .setNeutralButton("履歴を消去") { _, _ -> recentlyClosedTabs.clear() }
            .setNegativeButton("閉じる", null)
            .show()
    }

    private fun confirmCloseAllTabs() {
        AlertDialog.Builder(this)
            .setTitle("すべてのタブを閉じる")
            .setMessage("開いているタブをすべて閉じて、新しいタブを開きます。")
            .setPositiveButton("すべて閉じる") { _, _ ->
                tabs.filterIndexed { index, _ -> index != currentTabIndex }
                    .forEach(::rememberClosedTab)
                currentTab?.let(::rememberClosedTab)
                webContainer.removeAllViews()
                tabs.forEach {
                    it.webView.stopLoading()
                    (it.webView.parent as? ViewGroup)?.removeView(it.webView)
                    it.webView.destroy()
                }
                tabs.clear()
                currentTabIndex = -1
                openNewTab(NEW_TAB_URL)
            }
            .setNegativeButton("キャンセル", null)
            .show()
    }

    private fun handleUrl(uri: Uri): Boolean {
        val scheme = uri.scheme?.lowercase()
        return when (scheme) {
            "http", "https" -> false
            "mailto", "tel", "sms", "smsto", "geo" -> {
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, uri))
                } catch (_: Exception) {
                    toast("このリンクを開けるアプリがありません")
                }
                true
            }
            else -> {
                toast("外部アプリへの移動はブロックしました")
                true
            }
        }
    }

    private fun navigate() {
        val input = addressBar.text.toString().trim()
        if (input.isBlank()) return
        val isHttpUrl = input.startsWith("https://", true) || input.startsWith("http://", true)
        val addressPart = input.substringBefore('/')
        val isIpAddress = addressPart.matches(Regex("^\\d{1,3}(\\.\\d{1,3}){3}(:\\d+)?$"))
        val isUrl = isHttpUrl || (!input.contains(" ") &&
            (input.contains(".") || addressPart.startsWith("localhost", true) || isIpAddress))
        val target = if (isUrl) {
            if (input.startsWith("http://", true) ||
                input.startsWith("https://", true)) input else "https://" + input
        } else searchUrlPrefix() + Uri.encode(input)
        currentWebView?.loadUrl(target)
        addressBar.clearFocus()
    }

    private fun searchUrlPrefix(): String = when (searchEngine) {
        "bing" -> "https://www.bing.com/search?q="
        "duckduckgo" -> "https://duckduckgo.com/?q="
        "yahoo" -> "https://search.yahoo.co.jp/search?p="
        else -> "https://www.google.com/search?q="
    }

    private fun searchEngineName(): String {
        val index = SEARCH_ENGINE_IDS.indexOf(searchEngine).coerceAtLeast(0)
        return SEARCH_ENGINES[index]
    }

    private fun showSearchEngineDialog() {
        val selected = SEARCH_ENGINE_IDS.indexOf(searchEngine).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle("検索エンジン")
            .setSingleChoiceItems(SEARCH_ENGINES.toTypedArray(), selected) { dialog, which ->
                searchEngine = SEARCH_ENGINE_IDS[which]
                saveSettings()
                currentTab?.takeIf { it.isNewTab }?.let { loadNewTabPage(it.webView) }
                dialog.dismiss()
                toast("検索エンジン: ${searchEngineName()}")
            }
            .setNegativeButton("閉じる", null)
            .show()
    }

    private fun applySettings() {
        tabs.forEach { tab ->
            tab.webView.settings.apply {
                userAgentString = if (windowsUA) buildWindowsUserAgent()
                    else WebSettings.getDefaultUserAgent(this@MainActivity)
                javaScriptEnabled = javascriptEnabled
                useWideViewPort = desktopMode
                loadWithOverviewMode = desktopMode
            }
        }
        CookieManager.getInstance().apply {
            setAcceptCookie(cookiesEnabled)
            tabs.forEach { setAcceptThirdPartyCookies(it.webView, cookiesEnabled) }
        }
    }

    private fun buildWindowsUserAgent(): String {
        val actual = WebSettings.getDefaultUserAgent(this)
        return actual.replaceFirst(
            Regex("^Mozilla/5\\.0 \\([^)]*\\)"),
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64)"
        ).replace("Version/4.0 ", "").replace(" Mobile", "")
    }

    private fun saveSettings() {
        prefs.edit()
            .putBoolean("desktop", desktopMode)
            .putBoolean("windows_ua", windowsUA)
            .putBoolean("javascript", javascriptEnabled)
            .putBoolean("cookies", cookiesEnabled)
            .putString("search_engine", searchEngine)
            .putInt("text_zoom", defaultTextZoom)
            .apply()
    }

    private fun injectWindowsProperties(view: WebView) {
        val js = """
            (() => {
              try {
                Object.defineProperty(Navigator.prototype, 'platform', {
                  get: () => 'Win32', configurable: true
                });
                Object.defineProperty(Navigator.prototype, 'maxTouchPoints', {
                  get: () => 0, configurable: true
                });
              } catch (e) {}
            })();
        """.trimIndent()
        view.evaluateJavascript(js, null)
    }

    private fun showUaDialog() {
        val options = arrayOf("Windows版 Chrome", "Android標準 WebView")
        AlertDialog.Builder(this)
            .setTitle("User-Agent切り替え")
            .setSingleChoiceItems(options, if (windowsUA) 0 else 1) { dialog, which ->
                windowsUA = which == 0
                saveSettings()
                applySettings()
                currentWebView?.reload()
                dialog.dismiss()
            }
            .setNegativeButton("キャンセル", null)
            .show()
    }

    private fun addBookmark() {
        val view = currentWebView ?: return
        val url = view.url ?: return
        val data = readArray("bookmarks")
        val exists = (0 until data.length()).any {
            data.optJSONObject(it)?.optString("url") == url
        }
        if (!exists) {
            data.put(JSONObject().put("title", view.title?.takeIf { it.isNotBlank() } ?: url).put("url", url))
            writeArray("bookmarks", data)
        }
        toast("ブックマークに保存しました")
    }

    private fun showBookmarks() {
        val data = readArray("bookmarks")
        if (data.length() == 0) { toast("ブックマークはありません"); return }
        val entries = (0 until data.length()).mapNotNull { index ->
            data.optJSONObject(index)?.let { index to it }
        }
        AlertDialog.Builder(this)
            .setTitle("ブックマーク")
            .setItems(entries.map { it.second.optString("title") }.toTypedArray()) { _, which ->
                currentWebView?.loadUrl(entries[which].second.optString("url"))
            }
            .setNeutralButton("全削除") { _, _ ->
                AlertDialog.Builder(this)
                    .setTitle("ブックマークをすべて削除")
                    .setMessage("保存したブックマークをすべて削除します。")
                    .setPositiveButton("削除") { _, _ ->
                        writeArray("bookmarks", JSONArray())
                        toast("ブックマークを削除しました")
                    }
                    .setNegativeButton("キャンセル", null)
                    .show()
            }
            .setPositiveButton("管理") { _, _ -> showBookmarkManager() }
            .setNegativeButton("閉じる", null)
            .show()
    }

    private fun showBookmarkManager() {
        val data = readArray("bookmarks")
        val entries = (0 until data.length()).mapNotNull { index ->
            data.optJSONObject(index)?.let { index to it }
        }
        if (entries.isEmpty()) { toast("ブックマークはありません"); return }
        AlertDialog.Builder(this)
            .setTitle("管理するブックマークを選択")
            .setItems(entries.map { it.second.optString("title") }.toTypedArray()) { _, which ->
                showBookmarkActions(entries[which].first)
            }
            .setNegativeButton("閉じる", null)
            .show()
    }

    private fun showBookmarkActions(index: Int) {
        val item = readArray("bookmarks").optJSONObject(index) ?: return
        val title = item.optString("title", item.optString("url"))
        AlertDialog.Builder(this)
            .setTitle(title)
            .setItems(arrayOf("開く", "名前を変更", "削除")) { _, which ->
                when (which) {
                    0 -> currentWebView?.loadUrl(item.optString("url"))
                    1 -> renameBookmark(index, title)
                    2 -> confirmDeleteBookmark(index, title)
                }
            }
            .setNegativeButton("キャンセル", null)
            .show()
    }

    private fun renameBookmark(index: Int, oldTitle: String) {
        val input = EditText(this).apply {
            setSingleLine(true)
            setText(oldTitle)
            selectAll()
        }
        AlertDialog.Builder(this)
            .setTitle("ブックマーク名を変更")
            .setView(input)
            .setPositiveButton("保存") { _, _ ->
                val data = readArray("bookmarks")
                data.optJSONObject(index)?.put("title", input.text.toString().trim().ifBlank { oldTitle })
                writeArray("bookmarks", data)
                toast("名前を更新しました")
            }
            .setNegativeButton("キャンセル", null)
            .show()
    }

    private fun confirmDeleteBookmark(index: Int, title: String) {
        AlertDialog.Builder(this)
            .setTitle("ブックマークを削除")
            .setMessage("「$title」を削除しますか？")
            .setPositiveButton("削除") { _, _ ->
                val data = readArray("bookmarks")
                val updated = JSONArray()
                for (i in 0 until data.length()) {
                    if (i != index) data.optJSONObject(i)?.let { updated.put(it) }
                }
                writeArray("bookmarks", updated)
                toast("ブックマークを削除しました")
            }
            .setNegativeButton("キャンセル", null)
            .show()
    }

    private fun addHistory(pageTitle: String, url: String) {
        if (!url.startsWith("http")) return
        val old = readArray("history")
        val updated = JSONArray()
        updated.put(JSONObject().put("title", pageTitle).put("url", url))
        for (i in 0 until old.length()) {
            val item = old.optJSONObject(i) ?: continue
            if (item.optString("url") != url && updated.length() < 200) updated.put(item)
        }
        writeArray("history", updated)
    }

    private fun showHistory() {
        val data = readArray("history")
        if (data.length() == 0) { toast("閲覧履歴はありません"); return }
        val entries = (0 until data.length()).mapNotNull { data.optJSONObject(it) }
        AlertDialog.Builder(this)
            .setTitle("閲覧履歴")
            .setItems(entries.map { it.optString("title") }.toTypedArray()) { _, which ->
                currentWebView?.loadUrl(entries[which].optString("url"))
            }
            .setNeutralButton("履歴を削除") { _, _ ->
                writeArray("history", JSONArray())
                toast("履歴を削除しました")
            }
            .setNegativeButton("閉じる", null)
            .show()
    }

    private fun readArray(key: String): JSONArray = try {
        JSONArray(prefs.getString(key, "[]"))
    } catch (_: Exception) { JSONArray() }

    private fun writeArray(key: String, value: JSONArray) {
        prefs.edit().putString(key, value.toString()).apply()
    }

    private fun showFindDialog() {
        val input = EditText(this).apply { hint = "ページ内の検索文字" }
        AlertDialog.Builder(this)
            .setTitle("ページ内検索")
            .setView(input)
            .setPositiveButton("検索") { _, _ ->
                val query = input.text.toString()
                if (query.isNotBlank()) currentWebView?.findAllAsync(query)
            }
            .setNeutralButton("検索解除") { _, _ -> currentWebView?.clearMatches() }
            .setNegativeButton("閉じる", null)
            .show()
    }

    private fun sharePage() {
        val url = currentWebView?.url ?: return
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, url)
        }
        startActivity(Intent.createChooser(intent, "ページを共有"))
    }

    private fun adjustTextZoom(delta: Int) {
        val zoom = (defaultTextZoom + delta).coerceIn(60, 200)
        defaultTextZoom = zoom
        tabs.forEach { it.webView.settings.textZoom = zoom }
        prefs.edit().putInt("text_zoom", zoom).apply()
        toast("文字サイズ: ${zoom}%")
    }

    private fun resetTextZoom() {
        defaultTextZoom = 100
        tabs.forEach { it.webView.settings.textZoom = 100 }
        prefs.edit().putInt("text_zoom", 100).apply()
        toast("文字サイズを標準に戻しました")
    }

    private fun printCurrentPage() {
        val view = currentWebView ?: return
        try {
            val manager = getSystemService(Context.PRINT_SERVICE) as android.print.PrintManager
            val title = (view.title?.takeIf { it.isNotBlank() } ?: "WinBrowser").take(80)
            manager.print(
                title,
                view.createPrintDocumentAdapter(title),
                android.print.PrintAttributes.Builder().build()
            )
        } catch (_: Exception) {
            toast("印刷を開始できませんでした")
        }
    }

    private fun clearBrowsingHistory() {
        writeArray("history", JSONArray())
        toast("閲覧履歴を削除しました")
    }

    private fun showPageActionsMenu() {
        val actions = arrayOf(
            "ページ内検索", "次の一致箇所", "前の一致箇所", "検索解除",
            "文字サイズを拡大", "文字サイズを縮小", "文字サイズを標準に戻す",
            "印刷", "共有", "進む", "再読み込み", "URLをコピー", "全画面表示"
        )
        AlertDialog.Builder(this)
            .setTitle("ページ操作")
            .setItems(actions) { _, which ->
                when (which) {
                    0 -> showFindDialog()
                    1 -> currentWebView?.findNext(true)
                    2 -> currentWebView?.findNext(false)
                    3 -> currentWebView?.clearMatches()
                    4 -> adjustTextZoom(10)
                    5 -> adjustTextZoom(-10)
                    6 -> resetTextZoom()
                    7 -> printCurrentPage()
                    8 -> sharePage()
                    9 -> currentWebView?.let {
                        if (it.canGoForward()) it.goForward() else toast("次のページはありません")
                    }
                    10 -> currentWebView?.reload()
                    11 -> copyUrl()
                    12 -> toggleFullscreen()
                }
            }
            .setNegativeButton("閉じる", null)
            .show()
    }

    private fun showBrowserSettingsMenu() {
        val items = arrayOf(
            "PC表示: " + if (desktopMode) "オン" else "オフ",
            "User-Agentを切り替え",
            "JavaScript: " + if (javascriptEnabled) "オン" else "オフ",
            "検索エンジン: ${searchEngineName()}"
        )
        AlertDialog.Builder(this)
            .setTitle("表示・ブラウザ設定")
            .setItems(items) { _, which ->
                when (which) {
                    0 -> {
                        desktopMode = !desktopMode
                        saveSettings()
                        applySettings()
                        currentWebView?.reload()
                        toast("PC表示: " + if (desktopMode) "ON" else "OFF")
                    }
                    1 -> showUaDialog()
                    2 -> {
                        javascriptEnabled = !javascriptEnabled
                        saveSettings()
                        applySettings()
                        currentWebView?.reload()
                        toast("JavaScript: " + if (javascriptEnabled) "ON" else "OFF")
                    }
                    3 -> showSearchEngineDialog()
                }
            }
            .setNegativeButton("閉じる", null)
            .show()
    }

    private fun showPrivacyMenu() {
        val items = arrayOf(
            "Cookieの許可: " + if (cookiesEnabled) "オン" else "オフ",
            "キャッシュ削除", "Cookie・サイトデータ削除", "閲覧履歴を削除"
        )
        AlertDialog.Builder(this)
            .setTitle("プライバシーとデータ")
            .setItems(items) { _, which ->
                when (which) {
                    0 -> {
                        cookiesEnabled = !cookiesEnabled
                        CookieManager.getInstance().apply {
                            setAcceptCookie(cookiesEnabled)
                            tabs.forEach { setAcceptThirdPartyCookies(it.webView, cookiesEnabled) }
                        }
                        saveSettings()
                        toast("Cookie: " + if (cookiesEnabled) "許可" else "拒否")
                    }
                    1 -> {
                        tabs.forEach { it.webView.clearCache(true) }
                        toast("キャッシュを削除しました")
                    }
                    2 -> confirmClearSiteData()
                    3 -> clearBrowsingHistory()
                }
            }
            .setNegativeButton("閉じる", null)
            .show()
    }

    private fun showMenu() {
        val items = arrayOf(
            "新しいタブ", "タブ一覧 (${tabs.size})", "最近閉じたタブ",
            "ブックマーク", "閲覧履歴", "ページ操作", "表示・ブラウザ設定",
            "プライバシーとデータ", "ダウンロード一覧", "ホームページ",
            "すべてのタブを閉じる", "WinBrowserについて"
        )
        AlertDialog.Builder(this)
            .setTitle("WinBrowser")
            .setItems(items) { _, which ->
                when (which) {
                    0 -> openNewTab(NEW_TAB_URL)
                    1 -> showTabsDialog()
                    2 -> showRecentlyClosedTabs()
                    3 -> showBookmarks()
                    4 -> showHistory()
                    5 -> showPageActionsMenu()
                    6 -> showBrowserSettingsMenu()
                    7 -> showPrivacyMenu()
                    8 -> openDownloads()
                    9 -> currentWebView?.loadUrl(HOME_URL)
                    10 -> confirmCloseAllTabs()
                    11 -> AlertDialog.Builder(this)
                        .setTitle("WinBrowserについて")
                        .setMessage("WinBrowser\n開発者: mikan3nd\nパッケージ: com.mikan3nd.winbrowser")
                        .setPositiveButton("閉じる", null)
                        .show()
                }
            }
            .setNegativeButton("閉じる", null)
            .show()
    }

    private fun copyUrl() {
        val url = currentWebView?.url ?: return
        val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("URL", url))
        toast("URLをコピーしました")
    }

    private fun confirmClearSiteData() {
        AlertDialog.Builder(this)
            .setTitle("サイトデータを削除")
            .setMessage("Cookie、キャッシュ、フォームデータ、Web Storageを削除します。ログイン状態が解除される場合があります。")
            .setPositiveButton("削除") { _, _ ->
                CookieManager.getInstance().removeAllCookies {
                    CookieManager.getInstance().flush()
                    android.webkit.WebStorage.getInstance().deleteAllData()
                    runOnUiThread { toast("サイトデータを削除しました") }
                }
                tabs.forEach {
                    it.webView.clearCache(true)
                    it.webView.clearFormData()
                }
            }
            .setNegativeButton("キャンセル", null)
            .show()
    }

    private fun startDownload(
        url: String, userAgent: String?, disposition: String?, mimeType: String?
    ) {
        try {
            val filename = URLUtil.guessFileName(url, disposition, mimeType)
            val request = DownloadManager.Request(Uri.parse(url))
            request.setTitle(filename)
            request.setMimeType(mimeType)
            userAgent?.let { request.addRequestHeader("User-Agent", it) }
            CookieManager.getInstance().getCookie(url)?.let {
                request.addRequestHeader("Cookie", it)
            }
            request.setNotificationVisibility(
                DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED
            )
            request.setDestinationInExternalPublicDir(
                Environment.DIRECTORY_DOWNLOADS, filename
            )
            (getSystemService(DOWNLOAD_SERVICE) as DownloadManager).enqueue(request)
            toast("ダウンロードを開始しました")
        } catch (_: Exception) { toast("ダウンロードを開始できませんでした") }
    }

    private fun openDownloads() {
        try {
            startActivity(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS))
        } catch (_: Exception) { toast("一覧を開けませんでした") }
    }

    private fun toggleFullscreen() {
        fullscreen = !fullscreen
        addressRow.visibility = if (fullscreen) View.GONE else View.VISIBLE
        toolbarScroll.visibility = if (fullscreen) View.GONE else View.VISIBLE
        settingsScroll.visibility = View.GONE
        progressBar.visibility = if (fullscreen) View.GONE else View.VISIBLE
        applyFullscreenSystemUi(fullscreen)
    }

    private fun applyFullscreenSystemUi(enabled: Boolean) {
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = if (enabled) {
            View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        } else View.SYSTEM_UI_FLAG_VISIBLE
    }

    private fun hideVideoFullscreen() {
        val view = fullscreenView ?: return
        root.removeView(view)
        fullscreenView = null
        fullscreenCallback?.onCustomViewHidden()
        fullscreenCallback = null
        appLayout.visibility = View.VISIBLE
        applyFullscreenSystemUi(false)
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    @Deprecated("Deprecated in Android API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == FILE_CHOOSER_REQUEST) {
            val callback = pendingFileCallback
            pendingFileCallback = null
            if (callback != null) {
                val uris = if (resultCode == RESULT_OK && data != null) {
                    val clip = data.clipData
                    if (clip != null) Array(clip.itemCount) { clip.getItemAt(it).uri }
                    else data.data?.let { arrayOf(it) }
                } else null
                callback.onReceiveValue(uris)
            }
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            if (event.isCtrlPressed) {
                if (event.isShiftPressed && event.keyCode == KeyEvent.KEYCODE_T) {
                    showRecentlyClosedTabs()
                    return true
                }
                when (event.keyCode) {
                    KeyEvent.KEYCODE_L -> {
                        addressBar.requestFocus()
                        addressBar.selectAll()
                        (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager)
                            .showSoftInput(addressBar, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
                        return true
                    }
                    KeyEvent.KEYCODE_T -> { openNewTab(NEW_TAB_URL); return true }
                    KeyEvent.KEYCODE_W -> { if (tabs.size > 1) closeCurrentTab(); return true }
                    KeyEvent.KEYCODE_R -> { currentWebView?.reload(); return true }
                    KeyEvent.KEYCODE_F -> { showFindDialog(); return true }
                    KeyEvent.KEYCODE_D -> { addBookmark(); return true }
                    KeyEvent.KEYCODE_G -> {
                        currentWebView?.findNext(!event.isShiftPressed)
                        return true
                    }
                    KeyEvent.KEYCODE_P -> { printCurrentPage(); return true }
                    KeyEvent.KEYCODE_PLUS, KeyEvent.KEYCODE_EQUALS -> {
                        adjustTextZoom(10); return true
                    }
                    KeyEvent.KEYCODE_MINUS -> { adjustTextZoom(-10); return true }
                    KeyEvent.KEYCODE_0 -> { resetTextZoom(); return true }
                }
            }
            if (event.isAltPressed && event.keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                currentWebView?.let { if (it.canGoBack()) it.goBack() }
                return true
            }
            if (event.isAltPressed && event.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                currentWebView?.let { if (it.canGoForward()) it.goForward() }
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (fullscreenView != null) { hideVideoFullscreen(); return }
        if (fullscreen) {
            fullscreen = false
            addressRow.visibility = View.VISIBLE
            toolbarScroll.visibility = View.VISIBLE
            settingsScroll.visibility = View.GONE
            progressBar.visibility = View.GONE
            applyFullscreenSystemUi(false)
            return
        }
        val view = currentWebView
        if (view?.canGoBack() == true) view.goBack()
        else if (tabs.size > 1) closeCurrentTab()
        else super.onBackPressed()
    }

    override fun onStop() {
        saveSession()
        super.onStop()
    }

    override fun onDestroy() {
        pendingFileCallback?.onReceiveValue(null)
        pendingFileCallback = null
        if (::webContainer.isInitialized) webContainer.removeAllViews()
        tabs.forEach {
            it.webView.stopLoading()
            (it.webView.parent as? ViewGroup)?.removeView(it.webView)
            it.webView.destroy()
        }
        tabs.clear()
        super.onDestroy()
    }
}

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
        private const val WINDOWS_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) " +
            "AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/131.0.0.0 Safari/537.36"
        private const val FILE_CHOOSER_REQUEST = 4101
    }

    private data class BrowserTab(
        val webView: WebView,
        var title: String = "新しいタブ",
        var url: String = HOME_URL,
        var isNewTab: Boolean = false
    )

    private lateinit var root: FrameLayout
    private lateinit var appLayout: LinearLayout
    private lateinit var addressRow: LinearLayout
    private lateinit var toolbarScroll: HorizontalScrollView
    private lateinit var settingsScroll: HorizontalScrollView
    private lateinit var addressBar: EditText
    private lateinit var progressBar: ProgressBar
    private lateinit var webContainer: FrameLayout

    private val tabs = mutableListOf<BrowserTab>()
    private var currentTabIndex = -1
    private var pendingFileCallback: ValueCallback<Array<Uri>>? = null
    private var fullscreenView: View? = null
    private var fullscreenCallback: WebChromeClient.CustomViewCallback? = null
    private var desktopMode = true
    private var windowsUA = true
    private var javascriptEnabled = true
    private var cookiesEnabled = true
    private var fullscreen = false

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
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        try {
            buildInterface()
            openNewTab(HOME_URL)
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
            setPadding(24, 32, 24, 32)
        }
        setContentView(android.widget.ScrollView(this).apply {
            addView(message)
        })
    }

    private fun buildInterface() {
        root = FrameLayout(this)
        appLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(android.graphics.Color.rgb(241, 243, 249))
        }
        progressBar = ProgressBar(this, null,
            android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            visibility = View.GONE
        }

        // Chrome-like desktop tab strip.
        val tabStrip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(8, 4, 8, 2)
            setBackgroundColor(android.graphics.Color.rgb(222, 227, 238))
        }
        addButton(tabStrip, "＋") { openNewTab(NEW_TAB_URL) }
        toolbarScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(tabStrip)
        }

        addressBar = EditText(this).apply {
            setSingleLine(true)
            textSize = 14f
            hint = "Google で検索または URL を入力"
            imeOptions = EditorInfo.IME_ACTION_GO
            setPadding(14, 0, 14, 0)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_VARIATION_URI
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(android.graphics.Color.WHITE)
                cornerRadius = 28f
                setStroke(1, android.graphics.Color.rgb(210, 216, 228))
            }
            setOnEditorActionListener { _, actionId, event ->
                if (actionId == EditorInfo.IME_ACTION_GO ||
                    event?.keyCode == KeyEvent.KEYCODE_ENTER) {
                    navigate()
                    true
                } else false
            }
        }

        addressRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(8, 5, 8, 5)
            setBackgroundColor(android.graphics.Color.rgb(232, 236, 245))
            addButton(this, "‹") {
                currentWebView?.let { if (it.canGoBack()) it.goBack() }
            }
            addButton(this, "›") {
                currentWebView?.let { if (it.canGoForward()) it.goForward() }
            }
            addButton(this, "↻") { currentWebView?.reload() }
            addView(addressBar, LinearLayout.LayoutParams(0, 42, 1f).apply {
                setMargins(6, 0, 6, 0)
            })
            addButton(this, "★") { addBookmark() }
            addButton(this, "⋮") { showMenu() }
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
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 42))
        appLayout.addView(addressRow,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 54))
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
            ViewGroup.LayoutParams.MATCH_PARENT, if (landscape) 36 else 42
        )
        addressRow.setPadding(6, if (landscape) 2 else 5, 6, if (landscape) 2 else 5)
        addressBar.textSize = if (landscape) 13f else 14f
    }

    private fun addButton(parent: LinearLayout, label: String, action: () -> Unit) {
        val button = Button(this).apply {
            text = label
            textSize = 11f
            minWidth = 48
            minimumWidth = 48
            minHeight = 40
            setPadding(5, 0, 5, 0)
            setOnClickListener { action() }
        }
        parent.addView(button, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, 42
        ))
    }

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
            view.loadDataWithBaseURL(
                "https://winbrowser.local/",
                newTabHtml(),
                "text/html",
                "UTF-8",
                null
            )
        } else {
            view.loadUrl(url)
        }
        renderTabStrip()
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
            body {
              margin: 0; min-height: 100vh; color: #202124;
              font-family: Arial, "Noto Sans JP", sans-serif;
              background: #f8fafd;
            }
            .page { max-width: 1050px; margin: 0 auto; padding: 9vh 28px 50px; }
            .brand { text-align: center; font-size: 34px; font-weight: 500;
              letter-spacing: -1.5px; margin: 0 0 34px; color: #3c4043; }
            .brand span { color: #4285f4; }
            form { max-width: 680px; margin: 0 auto; }
            .search {
              display: flex; align-items: center; gap: 12px; background: white;
              border: 1px solid #dfe3eb; border-radius: 32px; padding: 0 22px;
              height: 58px; box-shadow: 0 2px 8px #20212412;
            }
            .search:focus-within { box-shadow: 0 2px 12px #20212424; }
            input { border: 0; outline: 0; flex: 1; min-width: 0;
              font-size: 16px; background: transparent; color: #202124; }
            .shortcuts { display: flex; justify-content: center; flex-wrap: wrap;
              gap: 18px; margin: 38px auto 0; max-width: 760px; }
            a.shortcut { width: 112px; padding: 14px 8px; text-align: center;
              text-decoration: none; color: #3c4043; border-radius: 12px; }
            a.shortcut:hover { background: #edf1f8; }
            .bubble { width: 48px; height: 48px; border-radius: 50%;
              display: grid; place-items: center; margin: 0 auto 9px;
              background: #e8eefb; color: #1a73e8; font-size: 21px; font-weight: 600; }
            .name { font-size: 13px; overflow-wrap: anywhere; }
            .section { margin: 58px auto 0; max-width: 760px; color: #5f6368;
              font-size: 14px; }
            .cards { display: grid; grid-template-columns: repeat(auto-fit,minmax(210px,1fr));
              gap: 14px; margin-top: 14px; }
            .card { background: white; border: 1px solid #e5e8ef;
              border-radius: 14px; padding: 18px; min-height: 90px; }
            .card b { display: block; color: #3c4043; margin-bottom: 7px; }
            @media (max-width: 600px) {
              .page { padding: 9vh 16px 30px; }
              .brand { font-size: 29px; margin-bottom: 28px; }
              .shortcuts { gap: 6px; margin-top: 24px; }
              a.shortcut { width: 92px; }
              .section { margin-top: 34px; }
            }
          </style>
        </head>
        <body>
          <main class="page">
            <h1 class="brand"><span>W</span>inBrowser</h1>
            <form onsubmit="event.preventDefault(); const q=this.q.value.trim(); if(q) location.href='https://www.google.com/search?q='+encodeURIComponent(q);">
              <div class="search"><span>⌕</span>
                <input name="q" type="search" autocomplete="off"
                  placeholder="Google で検索または URL を入力" aria-label="検索">
                <span>⌕</span>
              </div>
            </form>
            <nav class="shortcuts" aria-label="ショートカット">
              <a class="shortcut" href="https://www.google.com/"><span class="bubble">G</span><span class="name">Google</span></a>
              <a class="shortcut" href="https://github.com/"><span class="bubble">⌘</span><span class="name">GitHub</span></a>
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
        </body>
        </html>
    """.trimIndent()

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
                minWidth = 100
                setPadding(10, 0, 10, 0)
                setBackgroundColor(
                    if (index == currentTabIndex) android.graphics.Color.WHITE
                    else android.graphics.Color.rgb(210, 217, 231)
                )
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
                ViewGroup.LayoutParams.WRAP_CONTENT, 36
            ).apply { setMargins(2, 0, 2, 0) })
        }
        val plus = Button(this).apply {
            text = "+"
            textSize = 18f
            setOnClickListener { openNewTab(NEW_TAB_URL) }
        }
        strip.addView(plus, LinearLayout.LayoutParams(44, 36))
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureWebView(view: WebView) {
        view.settings.apply {
            userAgentString = if (windowsUA) WINDOWS_UA
                else WebSettings.getDefaultUserAgent(this@MainActivity)
            javaScriptEnabled = javascriptEnabled
            domStorageEnabled = true
            databaseEnabled = true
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
        CookieManager.getInstance().setAcceptCookie(cookiesEnabled)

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

        view.webChromeClient = object : WebChromeClient() {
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
                val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                    putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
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
        tab.url = url ?: tab.url
        tab.title = titleText?.takeIf { it.isNotBlank() } ?: tab.url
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
        val removed = tabs.removeAt(currentTabIndex)
        webContainer.removeView(removed.webView)
        removed.webView.stopLoading()
        removed.webView.destroy()
        if (tabs.isEmpty()) {
            currentTabIndex = -1
            openNewTab(HOME_URL)
        } else switchToTab((currentTabIndex - 1).coerceAtLeast(0))
    }

    // Keep all website navigation inside this WebView. Never hand links to Android apps.
    private fun handleUrl(uri: Uri): Boolean {
        val scheme = uri.scheme?.lowercase()
        return when (scheme) {
            "http", "https" -> false
            else -> {
                // Blocks intent://, market://, tel:, mailto:, app-specific schemes,
                // and any other external protocol instead of launching another app.
                toast("外部アプリへの移動はブロックしました")
                true
            }
        }
    }

    private fun navigate() {
        val input = addressBar.text.toString().trim()
        if (input.isBlank()) return
        val isUrl = input.startsWith("https://", true) ||
            input.startsWith("http://", true) ||
            (!input.contains(" ") && input.contains("."))
        val target = if (isUrl) {
            if (input.startsWith("http://", true) ||
                input.startsWith("https://", true)) input else "https://" + input
        } else "https://www.google.com/search?q=" + Uri.encode(input)
        currentWebView?.loadUrl(target)
        addressBar.clearFocus()
    }

    private fun applySettings() {
        tabs.forEach { tab ->
            tab.webView.settings.apply {
                userAgentString = if (windowsUA) WINDOWS_UA
                    else WebSettings.getDefaultUserAgent(this@MainActivity)
                javaScriptEnabled = javascriptEnabled
                useWideViewPort = desktopMode
                loadWithOverviewMode = desktopMode
            }
        }
        CookieManager.getInstance().setAcceptCookie(cookiesEnabled)
    }

    private fun saveSettings() {
        prefs.edit()
            .putBoolean("desktop", desktopMode)
            .putBoolean("windows_ua", windowsUA)
            .putBoolean("javascript", javascriptEnabled)
            .putBoolean("cookies", cookiesEnabled)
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
            data.put(JSONObject().put("title", view.title ?: url).put("url", url))
            writeArray("bookmarks", data)
        }
        toast("ブックマークに保存しました")
    }

    private fun showBookmarks() {
        val data = readArray("bookmarks")
        if (data.length() == 0) { toast("ブックマークはありません"); return }
        val entries = (0 until data.length()).mapNotNull { data.optJSONObject(it) }
        AlertDialog.Builder(this)
            .setTitle("ブックマーク")
            .setItems(entries.map { it.optString("title") }.toTypedArray()) { _, which ->
                currentWebView?.loadUrl(entries[which].optString("url"))
            }
            .setNeutralButton("全削除") { _, _ ->
                writeArray("bookmarks", JSONArray())
                toast("ブックマークを削除しました")
            }
            .setNegativeButton("閉じる", null)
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

    private fun showMenu() {
        val items = arrayOf(
            "新しいタブ", "ブックマーク", "閲覧履歴", "URLをコピー",
            "PC表示の切り替え", "User-Agent切り替え", "JavaScript切り替え",
            "ページ内検索", "共有", "全画面表示",
            "Cookieの許可切り替え", "キャッシュ削除",
            "Cookie・サイトデータ削除", "ダウンロード一覧", "ホームページ", "WinBrowserについて"
        )
        AlertDialog.Builder(this)
            .setTitle("WinBrowser")
            .setItems(items) { _, which ->
                when (which) {
                    0 -> openNewTab(NEW_TAB_URL)
                    1 -> showBookmarks()
                    2 -> showHistory()
                    3 -> copyUrl()
                    4 -> {
                        desktopMode = !desktopMode; saveSettings(); applySettings(); currentWebView?.reload()
                        toast("PC表示: " + if (desktopMode) "ON" else "OFF")
                    }
                    5 -> showUaDialog()
                    6 -> { javascriptEnabled = !javascriptEnabled; saveSettings(); applySettings(); currentWebView?.reload() }
                    7 -> showFindDialog()
                    8 -> sharePage()
                    9 -> toggleFullscreen()
                    10 -> {
                        cookiesEnabled = !cookiesEnabled
                        CookieManager.getInstance().setAcceptCookie(cookiesEnabled)
                        saveSettings()
                        toast("Cookie: " + if (cookiesEnabled) "許可" else "拒否")
                    }
                    11 -> {
                        tabs.forEach { it.webView.clearCache(true) }
                        toast("キャッシュを削除しました")
                    }
                    12 -> confirmClearSiteData()
                    13 -> openDownloads()
                    14 -> currentWebView?.loadUrl(HOME_URL)
                    15 -> AlertDialog.Builder(this)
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
            .setMessage("Cookieとキャッシュを削除します。ログイン状態が解除される場合があります。")
            .setPositiveButton("削除") { _, _ ->
                CookieManager.getInstance().removeAllCookies {
                    CookieManager.getInstance().flush()
                }
                tabs.forEach {
                    it.webView.clearCache(true)
                    it.webView.clearFormData()
                }
                toast("サイトデータを削除しました")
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

    override fun onDestroy() {
        pendingFileCallback?.onReceiveValue(null)
        pendingFileCallback = null
        tabs.forEach {
            it.webView.stopLoading()
            it.webView.destroy()
        }
        tabs.clear()
        super.onDestroy()
    }
}

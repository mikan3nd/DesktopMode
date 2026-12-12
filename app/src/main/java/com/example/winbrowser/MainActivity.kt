package com.example.winbrowser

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
        private const val HOME_URL = "https://whatismybrowser.com"
        private const val WINDOWS_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) " +
            "AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/131.0.0.0 Safari/537.36"
        private const val FILE_CHOOSER_REQUEST = 4101
    }

    private data class BrowserTab(
        val webView: WebView,
        var title: String = "新しいタブ",
        var url: String = HOME_URL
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
        buildInterface()
        openNewTab(HOME_URL)
    }

    private fun buildInterface() {
        root = FrameLayout(this)
        appLayout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        progressBar = ProgressBar(this, null,
            android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            visibility = View.GONE
        }

        addressBar = EditText(this).apply {
            setSingleLine(true)
            textSize = 14f
            hint = "URLまたは検索ワード"
            imeOptions = EditorInfo.IME_ACTION_GO
            setPadding(12, 0, 12, 0)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_VARIATION_URI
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
            setPadding(6, 3, 6, 3)
            addView(addressBar, LinearLayout.LayoutParams(0, 48, 1f))
            addButton(this, "開く") { navigate() }
        }

        val toolbar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        addButton(toolbar, "戻る") {
            currentWebView?.let { if (it.canGoBack()) it.goBack() }
        }
        addButton(toolbar, "進む") {
            currentWebView?.let { if (it.canGoForward()) it.goForward() }
        }
        addButton(toolbar, "ホーム") { currentWebView?.loadUrl(HOME_URL) }
        addButton(toolbar, "更新") { currentWebView?.reload() }
        addButton(toolbar, "停止") { currentWebView?.stopLoading() }
        addButton(toolbar, "タブ") { showTabsDialog() }
        addButton(toolbar, "＋") { openNewTab(HOME_URL) }
        addButton(toolbar, "★") { addBookmark() }

        toolbarScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(toolbar)
        }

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
        addButton(settings, "メニュー") { showMenu() }

        settingsScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(settings)
        }
        webContainer = FrameLayout(this)

        appLayout.addView(progressBar)
        appLayout.addView(addressRow)
        appLayout.addView(toolbarScroll,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 44))
        appLayout.addView(settingsScroll)
        appLayout.addView(webContainer,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(appLayout, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ))
        setContentView(root)
        updateLayoutForOrientation(resources.configuration.orientation)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        updateLayoutForOrientation(newConfig.orientation)
    }

    private fun updateLayoutForOrientation(orientation: Int) {
        val landscape = orientation == Configuration.ORIENTATION_LANDSCAPE
        // Keep the address bar available in both orientations. In landscape,
        // remove the secondary settings strip to give the webpage more height.
        addressRow.visibility = if (fullscreen) View.GONE else View.VISIBLE
        settingsScroll.visibility =
            if (fullscreen || landscape) View.GONE else View.VISIBLE
        toolbarScroll.visibility = if (fullscreen) View.GONE else View.VISIBLE

        val addressHeight = if (landscape) 40 else 48
        val addressParams = addressBar.layoutParams as LinearLayout.LayoutParams
        addressParams.height = addressHeight
        addressBar.layoutParams = addressParams

        addressRow.setPadding(4, if (landscape) 1 else 3, 4, if (landscape) 1 else 3)
        toolbarScroll.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            if (landscape) 38 else 44
        )
        settingsScroll.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            if (landscape) 0 else ViewGroup.LayoutParams.WRAP_CONTENT
        )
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
        val view = WebView(this)
        configureWebView(view)
        tabs.add(BrowserTab(view))
        switchToTab(tabs.lastIndex)
        view.loadUrl(url)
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
                    addressBar.setText(url)
                    progressBar.visibility = View.VISIBLE
                }
            }

            override fun onPageFinished(view: WebView, url: String) {
                updateTab(view, url, view.title)
                if (view == currentWebView) {
                    addressBar.setText(url)
                    progressBar.visibility = View.GONE
                }
                if (javascriptEnabled && windowsUA) injectWindowsProperties(view)
                addHistory(view.title ?: url, url)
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
        addressBar.setText(view.url ?: "")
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
            .setPositiveButton("新しいタブ") { _, _ -> openNewTab(HOME_URL) }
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
            "ブックマーク", "閲覧履歴", "URLをコピー",
            "Cookieの許可切り替え", "キャッシュ削除",
            "Cookie・サイトデータ削除", "ダウンロード一覧",
            "ホームページ"
        )
        AlertDialog.Builder(this)
            .setTitle("WinBrowser")
            .setItems(items) { _, which ->
                when (which) {
                    0 -> showBookmarks()
                    1 -> showHistory()
                    2 -> copyUrl()
                    3 -> {
                        cookiesEnabled = !cookiesEnabled
                        CookieManager.getInstance().setAcceptCookie(cookiesEnabled)
                        saveSettings()
                        toast("Cookie: " + if (cookiesEnabled) "許可" else "拒否")
                    }
                    4 -> {
                        tabs.forEach { it.webView.clearCache(true) }
                        toast("キャッシュを削除しました")
                    }
                    5 -> confirmClearSiteData()
                    6 -> openDownloads()
                    7 -> currentWebView?.loadUrl(HOME_URL)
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
        settingsScroll.visibility = if (fullscreen) View.GONE else View.VISIBLE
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
            settingsScroll.visibility = View.VISIBLE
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

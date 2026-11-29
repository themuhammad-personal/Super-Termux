package com.termux.zerocore.ai.web

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.LayoutInflater
import android.view.Menu
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import com.termux.R
import com.termux.zerocore.dialog.SwitchDialog

/**
 * Web Chat tab of the right-hand AI sidebar: the *official* ChatGPT / DeepSeek / Gemini /
 * Claude websites (plus user supplied HTTPS sites) inside one Android WebView.
 *
 * This is a plain, user-operated browser surface and is completely independent from the API
 * based Agent (no tools, no provider configuration, no shared state). Security rules:
 *  - HTTPS and approved hosts only ([ZtAiWebUrlPolicy]); everything else goes to a Custom Tab.
 *  - No JavaScript bridge (no addJavascriptInterface), no DOM scraping, no cookie reading,
 *    no script injection and no SSL error bypass.
 *  - The WebView keeps its normal on-disk cookie jar, which is what makes the login survive app
 *    restarts; the cookies are only flushed to disk, never read.
 *
 * The WebView is created lazily, released on memory pressure / renderer crash and always
 * destroyed together with the host Activity.
 */
class ZtAiWebChatController(
    private val activity: Activity,
    private val container: FrameLayout
) {

    private class Ui(val root: View) {
        val providerScroll: HorizontalScrollView = root.findViewById(R.id.ai_web_provider_scroll)
        val providerList: LinearLayout = root.findViewById(R.id.ai_web_provider_list)
        val back: ImageView = root.findViewById(R.id.ai_web_back)
        val forward: ImageView = root.findViewById(R.id.ai_web_forward)
        val reload: ImageView = root.findViewById(R.id.ai_web_reload)
        val host: TextView = root.findViewById(R.id.ai_web_host)
        val secureTab: ImageView = root.findViewById(R.id.ai_web_secure_tab)
        val more: ImageView = root.findViewById(R.id.ai_web_more)
        val progress: ProgressBar = root.findViewById(R.id.ai_web_progress)
        val webHost: FrameLayout = root.findViewById(R.id.ai_web_view_host)
        val error: View = root.findViewById(R.id.ai_web_error)
        val errorMessage: TextView = root.findViewById(R.id.ai_web_error_message)
        val errorRetry: View = root.findViewById(R.id.ai_web_error_retry)
        val errorSecureTab: View = root.findViewById(R.id.ai_web_error_secure_tab)
    }

    private val registry = ZtAiWebProviderRegistry(activity)
    private val downloads = ZtAiWebDownloadHelper(activity)
    private val fileChooser = ZtAiWebFileChooser(activity)
    private val mainHandler = Handler(Looper.getMainLooper())

    /** Back/forward history of providers that are not currently on screen (in memory only). */
    private val savedStates = HashMap<String, Bundle>()
    private val openDialogs = ArrayList<Dialog>()

    private var ui: Ui? = null
    private var webView: WebView? = null
    private var provider: ZtAiWebProvider = registry.selected()
    private var panelVisible = false
    private var hostResumed = true
    private var isLoading = false
    private var failedUrl: String? = null
    private var clearHistoryAfterLoad = false
    private var lastCrashAt = 0L
    private var crashStreak = 0

    /** Whether the sidebar should open on Web Chat (persisted separately from Agent data). */
    var isWebModeSelected: Boolean
        get() = registry.isWebMode
        set(value) {
            registry.isWebMode = value
        }

    // ---------------------------------------------------------------- lifecycle

    /** Sidebar switched to Web Chat (or the AI tab became visible while in Web Chat). */
    fun onShown() {
        panelVisible = true
        ensureUi()
        val view = ensureWebView()
        if (hostResumed) view?.onResume()
    }

    /** Web Chat is no longer on screen. The page keeps its state; only bookkeeping happens. */
    fun onHidden() {
        panelVisible = false
        persistCurrentPage()
        flushCookies()
    }

    /** Host Activity paused: stop page work and make sure the login cookies hit the disk. */
    fun onHostPause() {
        hostResumed = false
        webView?.onPause()
        persistCurrentPage()
        flushCookies()
    }

    fun onHostResume() {
        hostResumed = true
        webView?.onResume()
    }

    /** Free the WebView when the system is short on memory and the user is not looking at it. */
    fun onTrimMemory(level: Int) {
        val severe = level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND ||
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL
        if (severe && webView != null && (!panelVisible || !hostResumed)) {
            releaseWebView(saveState = true)
        }
    }

    /** Back key while the sidebar shows Web Chat. @return true if the page history consumed it. */
    fun handleBackPressed(): Boolean {
        val view = webView ?: return false
        if (view.canGoBack()) {
            view.goBack()
            return true
        }
        return false
    }

    /** Host Activity is going away: release everything (login data stays on disk). */
    fun onDestroy() {
        panelVisible = false
        persistCurrentPage()
        releaseWebView(saveState = false)
        openDialogs.forEach { runCatching { it.dismiss() } }
        openDialogs.clear()
        fileChooser.release()
        savedStates.clear()
        mainHandler.removeCallbacksAndMessages(null)
        container.removeAllViews()
        ui = null
    }

    // ---------------------------------------------------------------- UI

    private fun ensureUi(): Ui {
        ui?.let { return it }
        val root = LayoutInflater.from(activity).inflate(R.layout.view_ai_web_chat, container, false)
        container.removeAllViews()
        container.addView(root)
        val u = Ui(root)
        ui = u
        u.back.setOnClickListener { webView?.let { if (it.canGoBack()) it.goBack() } }
        u.forward.setOnClickListener { webView?.let { if (it.canGoForward()) it.goForward() } }
        u.reload.setOnClickListener { onReloadClicked() }
        u.secureTab.setOnClickListener { openCurrentInSecureTab() }
        u.more.setOnClickListener { showMenu(it) }
        u.errorRetry.setOnClickListener { retry() }
        u.errorSecureTab.setOnClickListener { openCurrentInSecureTab() }
        renderProviders(u)
        updateNavState()
        updateHostLabel(null)
        updateReloadIcon()
        return u
    }

    private fun renderProviders(u: Ui) {
        u.providerList.removeAllViews()
        val inflater = LayoutInflater.from(activity)
        var selectedChip: View? = null
        registry.all().forEach { item ->
            val chip = inflater.inflate(R.layout.item_ai_web_provider_chip, u.providerList, false) as TextView
            chip.text = item.label
            chip.isSelected = item.id == provider.id
            chip.setOnClickListener { switchProvider(item) }
            if (!item.builtIn) {
                chip.setOnLongClickListener {
                    confirmRemove(item)
                    true
                }
            }
            u.providerList.addView(chip)
            if (chip.isSelected) selectedChip = chip
        }
        val add = inflater.inflate(R.layout.item_ai_web_provider_chip, u.providerList, false) as TextView
        add.text = "+"
        add.textSize = 16f
        add.minWidth = dp(40)
        add.setPadding(dp(10), 0, dp(10), 0)
        add.contentDescription = activity.getString(R.string.zt_ai_web_menu_add_site)
        add.setOnClickListener { showAddSiteDialog() }
        u.providerList.addView(add)
        selectedChip?.let { chip ->
            u.providerScroll.post {
                u.providerScroll.smoothScrollTo((chip.left - dp(24)).coerceAtLeast(0), 0)
            }
        }
    }

    private fun updateNavState() {
        val u = ui ?: return
        val view = webView
        val canBack = view?.canGoBack() == true
        val canForward = view?.canGoForward() == true
        u.back.isEnabled = canBack
        u.back.alpha = if (canBack) 1f else 0.35f
        u.forward.isEnabled = canForward
        u.forward.alpha = if (canForward) 1f else 0.35f
    }

    private fun updateReloadIcon() {
        ui?.reload?.setImageResource(if (isLoading) R.drawable.ic_ai_web_stop else R.drawable.ic_ai_web_refresh)
    }

    private fun updateHostLabel(url: String?) {
        val u = ui ?: return
        val shown = url ?: webView?.url
        val host = ZtAiWebUrlPolicy.normalizeHost(
            try {
                Uri.parse(shown ?: provider.homeUrl).host
            } catch (_: Exception) {
                null
            }
        )
        u.host.text = host.ifEmpty { Uri.parse(provider.homeUrl).host.orEmpty() }
    }

    private fun onProgress(percent: Int) {
        val bar = ui?.progress ?: return
        if (percent in 1..99) {
            bar.progress = percent
            bar.visibility = View.VISIBLE
            isLoading = true
        } else {
            bar.visibility = View.INVISIBLE
            isLoading = false
        }
        updateReloadIcon()
    }

    private fun showError(message: String, url: String?) {
        val u = ui ?: return
        failedUrl = url
        u.errorMessage.text = message
        u.error.visibility = View.VISIBLE
        u.progress.visibility = View.INVISIBLE
        isLoading = false
        updateReloadIcon()
    }

    private fun hideError() {
        failedUrl = null
        ui?.error?.visibility = View.GONE
    }

    private fun describeError(code: Int): String = when (code) {
        WebViewClient.ERROR_HOST_LOOKUP,
        WebViewClient.ERROR_CONNECT,
        WebViewClient.ERROR_TIMEOUT,
        WebViewClient.ERROR_IO -> activity.getString(R.string.zt_ai_web_error_offline)
        WebViewClient.ERROR_FAILED_SSL_HANDSHAKE -> activity.getString(R.string.zt_ai_web_error_ssl)
        else -> activity.getString(R.string.zt_ai_web_error_generic)
    }

    // ---------------------------------------------------------------- WebView

    private fun ensureWebView(): WebView? {
        webView?.let { return it }
        val u = ensureUi()
        val view = try {
            WebView(activity)
        } catch (_: Throwable) {
            showError(activity.getString(R.string.zt_ai_web_error_unavailable), null)
            return null
        }
        configure(view)
        u.webHost.addView(
            view, 0,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        webView = view
        if (!hostResumed) view.onPause()
        hideError()
        loadProvider(view, provider)
        updateNavState()
        return view
    }

    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    @Suppress("DEPRECATION")
    private fun configure(view: WebView) {
        view.setBackgroundColor(Color.parseColor("#1E1E1E"))
        view.settings.apply {
            // The AI chat apps are JavaScript single page apps.
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            cacheMode = WebSettings.LOAD_DEFAULT
            useWideViewPort = true
            builtInZoomControls = false
            displayZoomControls = false
            mediaPlaybackRequiresUserGesture = true
            // Hardening: no local files, no mixed content, no popups, no location, no autofill.
            allowFileAccess = false
            allowContentAccess = false
            allowFileAccessFromFileURLs = false
            allowUniversalAccessFromFileURLs = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            setGeolocationEnabled(false)
            saveFormData = false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                safeBrowsingEnabled = true
            }
        }
        // Persistent (on-disk) cookie jar = login survives restarts. Third-party cookies are
        // required by the providers' own sign-in / bot-check flows.
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(view, true)
        }
        // IMPORTANT: never call addJavascriptInterface() here - these are third-party pages.
        view.webViewClient = ChatWebViewClient()
        view.webChromeClient = ChatWebChromeClient()
        view.setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            downloads.enqueue(provider, url, userAgent, contentDisposition, mimeType)
        }
        // Let the page scroll horizontally (code blocks, tables) without the sidebar drawer
        // stealing the gesture.
        view.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> v.parent?.requestDisallowInterceptTouchEvent(true)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                    v.parent?.requestDisallowInterceptTouchEvent(false)
            }
            false
        }
    }

    private inner class ChatWebChromeClient : WebChromeClient() {
        override fun onProgressChanged(view: WebView?, newProgress: Int) {
            onProgress(newProgress)
        }

        override fun onShowFileChooser(
            webView: WebView?,
            filePathCallback: ValueCallback<Array<Uri>>?,
            fileChooserParams: WebChromeClient.FileChooserParams?
        ): Boolean {
            if (filePathCallback == null || fileChooserParams == null) return false
            if (!fileChooser.open(fileChooserParams, filePathCallback)) {
                filePathCallback.onReceiveValue(null)
                toast(activity.getString(R.string.zt_ai_web_file_chooser_failed))
            }
            return true
        }

        // Camera / microphone / location are intentionally not granted to web pages.
        override fun onPermissionRequest(request: PermissionRequest?) {
            request?.deny()
        }

        override fun onGeolocationPermissionsShowPrompt(
            origin: String?,
            callback: GeolocationPermissions.Callback?
        ) {
            callback?.invoke(origin, false, false)
        }
    }

    private inner class ChatWebViewClient : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            // Only top-level navigation is policed; embedded frames (captcha etc.) are left alone.
            if (!request.isForMainFrame) return false
            return handleNavigation(request.url)
        }

        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
            hideError()
            isLoading = true
            ui?.progress?.apply {
                progress = 5
                visibility = View.VISIBLE
            }
            updateReloadIcon()
            updateHostLabel(url)
        }

        override fun onPageFinished(view: WebView, url: String?) {
            if (clearHistoryAfterLoad) {
                clearHistoryAfterLoad = false
                view.clearHistory()
            }
            isLoading = false
            ui?.progress?.visibility = View.INVISIBLE
            updateReloadIcon()
            updateNavState()
            updateHostLabel(url)
            registry.saveLastUrl(provider, url)
            flushCookies()
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
            updateNavState()
            updateHostLabel(url)
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (!request.isForMainFrame) return
            showError(describeError(error.errorCode), request.url.toString())
        }

        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
            // Never proceed(): certificate problems are not bypassable.
            handler.cancel()
            showError(activity.getString(R.string.zt_ai_web_error_ssl), error.url)
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            // Returning true keeps the app alive; the dead WebView must be destroyed.
            mainHandler.post { recoverFromRendererCrash(view) }
            return true
        }
    }

    private fun recoverFromRendererCrash(crashed: WebView) {
        if (webView !== crashed) return
        val now = SystemClock.elapsedRealtime()
        crashStreak = if (now - lastCrashAt < CRASH_WINDOW_MS) crashStreak + 1 else 1
        lastCrashAt = now
        releaseWebView(saveState = false)
        if (crashStreak >= MAX_CRASH_RETRIES) {
            showError(activity.getString(R.string.zt_ai_web_error_generic), null)
            return
        }
        if (panelVisible) ensureWebView()
    }

    private fun releaseWebView(saveState: Boolean) {
        val view = webView ?: return
        webView = null
        if (saveState) snapshot(view)
        flushCookies()
        fileChooser.cancelPending()
        try {
            (view.parent as? ViewGroup)?.removeView(view)
            view.stopLoading()
            view.setDownloadListener(null)
            view.setOnTouchListener(null)
            view.webChromeClient = WebChromeClient()
            view.webViewClient = WebViewClient()
            view.removeAllViews()
            view.destroy()
        } catch (_: Exception) {
            // Already torn down by the system.
        }
        isLoading = false
        ui?.progress?.visibility = View.INVISIBLE
        updateReloadIcon()
        updateNavState()
    }

    // ---------------------------------------------------------------- navigation

    private fun handleNavigation(uri: Uri): Boolean {
        return when (ZtAiWebUrlPolicy.decide(provider, uri)) {
            ZtAiWebUrlPolicy.Decision.ALLOW_IN_APP -> false
            ZtAiWebUrlPolicy.Decision.OPEN_EXTERNAL -> {
                openSecureTab(uri)
                true
            }
            ZtAiWebUrlPolicy.Decision.NEEDS_SECURE_TAB -> {
                confirmGoogleOAuth(uri)
                true
            }
            ZtAiWebUrlPolicy.Decision.BLOCK_INSECURE -> {
                toast(activity.getString(R.string.zt_ai_web_blocked_insecure))
                true
            }
            ZtAiWebUrlPolicy.Decision.BLOCK_INVALID -> {
                toast(activity.getString(R.string.zt_ai_web_blocked_invalid))
                true
            }
        }
    }

    private fun openSecureTab(uri: Uri) {
        if (!ZtAiWebSecureTab.open(activity, uri)) {
            toast(activity.getString(R.string.zt_ai_web_no_browser))
        }
    }

    /** Login fallback: open the current page (or the site's home page) in a Custom Tab. */
    private fun openCurrentInSecureTab() {
        val candidate = failedUrl ?: webView?.url
        val parsed = candidate?.let { Uri.parse(it) }
        val target = if (parsed != null && ZtAiWebUrlPolicy.isPlainHttps(parsed)) {
            parsed
        } else {
            Uri.parse(provider.homeUrl)
        }
        openSecureTab(target)
    }

    private fun confirmGoogleOAuth(uri: Uri) {
        val dialog = SwitchDialog(activity)
        dialog.createSwitchDialog(activity.getString(R.string.zt_ai_web_google_oauth_message))
        dialog.title?.text = activity.getString(R.string.zt_ai_web_google_oauth_title)
        dialog.ok?.text = activity.getString(R.string.zt_ai_web_google_oauth_open)
        dialog.ok?.setOnClickListener {
            openSecureTab(uri)
            dialog.dismiss()
        }
        showTracked(dialog)
    }

    private fun onReloadClicked() {
        val view = webView
        if (view == null) {
            ensureWebView()
            return
        }
        if (isLoading) {
            view.stopLoading()
            isLoading = false
            ui?.progress?.visibility = View.INVISIBLE
            updateReloadIcon()
        } else {
            view.reload()
        }
    }

    private fun retry() {
        val target = failedUrl
        hideError()
        val view = webView ?: run {
            ensureWebView()
            return
        }
        val allowed = target != null &&
            ZtAiWebUrlPolicy.decide(provider, Uri.parse(target)) == ZtAiWebUrlPolicy.Decision.ALLOW_IN_APP
        view.loadUrl(if (allowed) target!! else registry.lastUrl(provider) ?: provider.homeUrl)
    }

    // ---------------------------------------------------------------- providers

    private fun switchProvider(target: ZtAiWebProvider) {
        if (target.id == provider.id && webView != null) return
        webView?.let { snapshot(it) }
        provider = target
        registry.selectedId = target.id
        ui?.let { renderProviders(it) }
        hideError()
        val view = webView
        if (view == null) {
            if (panelVisible) ensureWebView()
        } else {
            loadProvider(view, target)
            updateNavState()
        }
    }

    private fun loadProvider(view: WebView, target: ZtAiWebProvider) {
        val state = savedStates.remove(target.id)
        if (state != null) {
            val restored = try {
                view.restoreState(state)
            } catch (_: Exception) {
                null
            }
            if (restored != null) {
                clearHistoryAfterLoad = false
                return
            }
        }
        // A fresh load must not keep the previous website in the back stack.
        clearHistoryAfterLoad = true
        view.loadUrl(registry.lastUrl(target) ?: target.homeUrl)
    }

    private fun snapshot(view: WebView) {
        try {
            val state = Bundle()
            if (view.saveState(state) != null) savedStates[provider.id] = state
            registry.saveLastUrl(provider, view.url)
        } catch (_: Exception) {
            // Best effort only.
        }
    }

    private fun persistCurrentPage() {
        webView?.let { registry.saveLastUrl(provider, it.url) }
    }

    // ---------------------------------------------------------------- menu & dialogs

    private fun showMenu(anchor: View) {
        val popup = PopupMenu(activity, anchor)
        popup.menu.add(Menu.NONE, MENU_COPY_LINK, 0, R.string.zt_ai_web_menu_copy_link)
        popup.menu.add(Menu.NONE, MENU_ADD_SITE, 1, R.string.zt_ai_web_menu_add_site)
        if (!provider.builtIn) {
            popup.menu.add(Menu.NONE, MENU_REMOVE_SITE, 2, R.string.zt_ai_web_menu_remove_site)
        }
        popup.menu.add(Menu.NONE, MENU_CLEAR_DATA, 3, R.string.zt_ai_web_menu_clear_data)
        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                MENU_COPY_LINK -> copyPageLink()
                MENU_ADD_SITE -> showAddSiteDialog()
                MENU_REMOVE_SITE -> confirmRemove(provider)
                MENU_CLEAR_DATA -> confirmClearData()
            }
            true
        }
        popup.show()
    }

    private fun copyPageLink() {
        val url = webView?.url ?: return
        if (!ZtAiWebUrlPolicy.isPlainHttps(Uri.parse(url))) return
        val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        clipboard.setPrimaryClip(ClipData.newPlainText("url", url))
        toast(activity.getString(R.string.zt_ai_web_link_copied))
    }

    private fun showAddSiteDialog() {
        val dialog = ZtAiWebAddSiteDialog.show(activity, registry) { added ->
            ui?.let { renderProviders(it) }
            switchProvider(added)
        }
        trackDialog(dialog)
    }

    private fun confirmRemove(target: ZtAiWebProvider) {
        if (target.builtIn) return
        val dialog = SwitchDialog(activity)
        dialog.createSwitchDialog(activity.getString(R.string.zt_ai_web_remove_message, target.label))
        dialog.title?.text = activity.getString(R.string.zt_ai_web_remove_title)
        dialog.ok?.setOnClickListener {
            if (provider.id == target.id) {
                webView?.stopLoading()
                switchProvider(ZtAiWebProviderRegistry.BUILT_IN.first())
            }
            registry.removeCustom(target.id)
            savedStates.remove(target.id)
            ui?.let { renderProviders(it) }
            dialog.dismiss()
        }
        showTracked(dialog)
    }

    private fun confirmClearData() {
        val dialog = SwitchDialog(activity)
        dialog.createSwitchDialog(activity.getString(R.string.zt_ai_web_clear_message))
        dialog.title?.text = activity.getString(R.string.zt_ai_web_clear_title)
        dialog.ok?.setOnClickListener {
            clearWebData()
            dialog.dismiss()
        }
        showTracked(dialog)
    }

    /** Explicit, user-requested sign-out: removes cookies, site storage and caches. */
    @Suppress("DEPRECATION")
    private fun clearWebData() {
        val cookies = CookieManager.getInstance()
        cookies.removeAllCookies {
            cookies.flush()
            WebStorage.getInstance().deleteAllData()
            savedStates.clear()
            registry.clearLastUrls()
            webView?.let { view ->
                view.clearCache(true)
                view.clearFormData()
                hideError()
                clearHistoryAfterLoad = true
                view.loadUrl(provider.homeUrl)
            }
            toast(activity.getString(R.string.zt_ai_web_clear_done))
        }
    }

    private fun showTracked(dialog: SwitchDialog) {
        trackDialog(dialog)
        dialog.show()
    }

    private fun trackDialog(dialog: Dialog) {
        openDialogs.removeAll { !it.isShowing }
        openDialogs.add(dialog)
    }

    // ---------------------------------------------------------------- helpers

    private fun flushCookies() {
        try {
            CookieManager.getInstance().flush()
        } catch (_: Exception) {
            // WebView provider may be unavailable.
        }
    }

    private fun toast(text: String) {
        Toast.makeText(activity, text, Toast.LENGTH_SHORT).show()
    }

    private fun dp(value: Int): Int =
        (value * activity.resources.displayMetrics.density + 0.5f).toInt()

    private companion object {
        const val MENU_COPY_LINK = 1
        const val MENU_ADD_SITE = 2
        const val MENU_REMOVE_SITE = 3
        const val MENU_CLEAR_DATA = 4
        const val CRASH_WINDOW_MS = 5_000L
        const val MAX_CRASH_RETRIES = 3
    }
}

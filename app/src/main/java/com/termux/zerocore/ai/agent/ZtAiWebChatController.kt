package com.termux.zerocore.ai.agent

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import android.net.http.SslError

/**
 * Embedded, user-operated AI websites for the right-side AI panel.
 *
 * Important: this is a normal website browser, not an API adapter. It deliberately
 * exposes no JavaScript bridge and never reads page DOM, prompts, cookies or tokens.
 */
class ZtAiWebChatController(
    private val context: Context,
    private val container: FrameLayout
) {
    private data class Provider(val id: String, val label: String, val url: String)

    private val providers = listOf(
        Provider("chatgpt", "ChatGPT", "https://chatgpt.com/"),
        Provider("deepseek", "DeepSeek", "https://chat.deepseek.com/"),
        Provider("gemini", "Gemini", "https://gemini.google.com/"),
        Provider("claude", "Claude", "https://claude.ai/")
    )
    private val preferences = context.getSharedPreferences("zt_ai_web_chat", Context.MODE_PRIVATE)
    private var selectedId = preferences.getString("provider", "chatgpt") ?: "chatgpt"
    private val providerButtons = mutableMapOf<String, TextView>()
    private lateinit var webView: WebView
    private lateinit var progress: TextView
    private var initialized = false

    fun initialize() {
        if (initialized) return
        initialized = true
        container.removeAllViews()

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.TRANSPARENT)
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        val toolbar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        providers.forEach { provider ->
            val button = TextView(context).apply {
                text = provider.label
                textSize = 12f
                gravity = Gravity.CENTER
                setPadding(dp(9), dp(8), dp(9), dp(8))
                isClickable = true
                isFocusable = true
                setOnClickListener { selectProvider(provider) }
            }
            providerButtons[provider.id] = button
            toolbar.addView(button, LinearLayout.LayoutParams(0, dp(38), 1f))
        }
        addToolbarAction(toolbar, "‹", "Go back") { if (webView.canGoBack()) webView.goBack() }
        addToolbarAction(toolbar, "›", "Go forward") { if (webView.canGoForward()) webView.goForward() }
        addToolbarAction(toolbar, "↻", "Reload page") { webView.reload() }
        addToolbarAction(toolbar, "Clear", "Clear web login session") { clearSession() }
        root.addView(toolbar, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))

        progress = TextView(context).apply {
            text = "Loading AI website…"
            textSize = 12f
            gravity = Gravity.CENTER
            visibility = View.GONE
        }
        root.addView(progress, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(28)
        ))

        webView = WebView(context)
        configureWebView(webView)
        root.addView(webView, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
        ))
        container.addView(root)
        updateProviderButtons()
        val provider = providers.firstOrNull { it.id == selectedId } ?: providers.first()
        webView.loadUrl(provider.url)
    }

    fun onShown() {
        if (!initialized) initialize()
        webView.onResume()
        webView.resumeTimers()
    }

    fun onHidden() {
        if (initialized) webView.onPause()
    }

    fun onDestroy() {
        if (!initialized) return
        webView.stopLoading()
        webView.loadUrl("about:blank")
        webView.removeAllViews()
        webView.destroy()
        initialized = false
    }

    private fun configureWebView(view: WebView) {
        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            loadsImagesAutomatically = true
            loadWithOverviewMode = true
            useWideViewPort = true
            cacheMode = WebSettings.LOAD_DEFAULT
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            allowFileAccess = false
            allowContentAccess = false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) safeBrowsingEnabled = true
        }
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                setAcceptThirdPartyCookies(view, true)
            }
        }
        view.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                progress.visibility = if (newProgress in 1..99) View.VISIBLE else View.GONE
            }
        }
        view.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                return routeUrl(request.url)
            }

            @Suppress("DEPRECATION")
            override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean {
                return routeUrl(Uri.parse(url))
            }

            override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, error: SslError?) {
                handler?.cancel()
                Toast.makeText(context, "Secure connection failed; page blocked.", Toast.LENGTH_LONG).show()
            }
        }
        // No addJavascriptInterface(): third-party pages must not receive native capabilities.
    }

    private fun routeUrl(uri: Uri): Boolean {
        if (uri.scheme != "https") {
            if (uri.scheme == "http") {
                Toast.makeText(context, "Only secure HTTPS pages are allowed.", Toast.LENGTH_SHORT).show()
                return true
            }
            return true
        }
        val host = uri.host?.lowercase().orEmpty()
        if (isAllowedHost(host)) return false
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE))
        } catch (_: Exception) {
            Toast.makeText(context, "No browser available for this link.", Toast.LENGTH_SHORT).show()
        }
        return true
    }

    private fun isAllowedHost(host: String): Boolean {
        val allowed = listOf(
            "chatgpt.com", "openai.com", "auth.openai.com", "auth0.openai.com",
            "deepseek.com", "gemini.google.com", "google.com", "googleusercontent.com",
            "gstatic.com", "claude.ai", "anthropic.com", "cloudflare.com",
            "challenges.cloudflare.com", "appleid.apple.com", "microsoftonline.com"
        )
        return allowed.any { host == it || host.endsWith(".$it") }
    }

    private fun selectProvider(provider: Provider) {
        if (selectedId == provider.id && initialized) return
        selectedId = provider.id
        preferences.edit().putString("provider", selectedId).apply()
        updateProviderButtons()
        if (initialized) webView.loadUrl(provider.url)
    }

    private fun updateProviderButtons() {
        providerButtons.forEach { (id, button) ->
            val selected = id == selectedId
            button.setTextColor(if (selected) Color.WHITE else 0xFFB0B0B0.toInt())
            button.setBackgroundColor(if (selected) 0xFF315F88.toInt() else Color.TRANSPARENT)
        }
    }

    private fun clearSession() {
        CookieManager.getInstance().removeAllCookies {
            CookieManager.getInstance().flush()
            webView.clearCache(true)
            webView.clearHistory()
            webView.clearFormData()
            webView.loadUrl(providers.firstOrNull { it.id == selectedId }?.url ?: providers.first().url)
            Toast.makeText(context, "Web login session cleared.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun addToolbarAction(toolbar: LinearLayout, label: String, description: String, action: () -> Unit) {
        val button = TextView(context).apply {
            text = label
            textSize = if (label.length == 1) 20f else 10f
            gravity = Gravity.CENTER
            contentDescription = description
            setPadding(dp(5), 0, dp(5), 0)
            isClickable = true
            isFocusable = true
            setOnClickListener { action() }
        }
        toolbar.addView(button, LinearLayout.LayoutParams(
            if (label == "Clear") dp(42) else dp(30), dp(38)
        ))
    }

    private fun dp(value: Int): Int =
        (value * context.resources.displayMetrics.density + 0.5f).toInt()
}

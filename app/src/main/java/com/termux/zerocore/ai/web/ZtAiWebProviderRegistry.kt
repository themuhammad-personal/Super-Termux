package com.termux.zerocore.ai.web

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject

/**
 * Catalogue of AI websites (built-in + user supplied) and the small amount of UI state that
 * belongs to the Web Chat tab. Stored in its own SharedPreferences file, completely separate
 * from the API based agent configuration.
 *
 * To ship a new built-in website add one entry to [BUILT_IN].
 */
class ZtAiWebProviderRegistry(context: Context) {

    sealed class AddResult {
        data class Added(val provider: ZtAiWebProvider) : AddResult()
        data class Rejected(val reason: Reason) : AddResult()
    }

    enum class Reason { NAME_EMPTY, URL_INVALID, NOT_HTTPS, LIMIT_REACHED, DUPLICATE }

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Whether the sidebar was last left on the Web Chat tab. */
    var isWebMode: Boolean
        get() = prefs.getBoolean(KEY_WEB_MODE, false)
        set(value) {
            prefs.edit().putBoolean(KEY_WEB_MODE, value).apply()
        }

    var selectedId: String
        get() = prefs.getString(KEY_SELECTED, null) ?: BUILT_IN.first().id
        set(value) {
            prefs.edit().putString(KEY_SELECTED, value).apply()
        }

    fun all(): List<ZtAiWebProvider> = BUILT_IN + loadCustom()

    fun find(id: String): ZtAiWebProvider? = all().firstOrNull { it.id == id }

    fun selected(): ZtAiWebProvider = find(selectedId) ?: BUILT_IN.first()

    fun addCustom(rawName: String, rawUrl: String): AddResult {
        val name = rawName.trim().take(MAX_NAME_LENGTH)
        if (name.isEmpty()) return AddResult.Rejected(Reason.NAME_EMPTY)

        var input = rawUrl.trim()
        if (input.isEmpty()) return AddResult.Rejected(Reason.URL_INVALID)
        if (input.startsWith("http://", ignoreCase = true)) {
            return AddResult.Rejected(Reason.NOT_HTTPS)
        }
        if (!input.contains("://")) input = "https://$input"

        val uri = try {
            Uri.parse(input)
        } catch (_: Exception) {
            return AddResult.Rejected(Reason.URL_INVALID)
        }
        if (!"https".equals(uri.scheme, ignoreCase = true)) {
            return AddResult.Rejected(Reason.NOT_HTTPS)
        }
        val host = ZtAiWebUrlPolicy.normalizeHost(uri.host)
        if (!HOST_REGEX.matches(host) || IPV4_REGEX.matches(host)) {
            return AddResult.Rejected(Reason.URL_INVALID)
        }
        if (!ZtAiWebUrlPolicy.isPlainHttps(uri)) return AddResult.Rejected(Reason.URL_INVALID)

        val existing = all()
        if (existing.count { !it.builtIn } >= MAX_CUSTOM) {
            return AddResult.Rejected(Reason.LIMIT_REACHED)
        }
        val id = "custom_" + host.replace('.', '_')
        if (existing.any { it.id == id || it.allowedHosts.contains(host) }) {
            return AddResult.Rejected(Reason.DUPLICATE)
        }
        val path = uri.encodedPath?.takeIf { it.startsWith("/") } ?: "/"
        val provider = ZtAiWebProvider(
            id = id,
            label = name,
            homeUrl = "https://$host$path",
            allowedHosts = listOf(host),
            builtIn = false
        )
        saveCustom(loadCustom() + provider)
        return AddResult.Added(provider)
    }

    fun removeCustom(id: String) {
        saveCustom(loadCustom().filter { it.id != id })
        prefs.edit().remove(KEY_LAST_URL + id).apply()
        if (selectedId == id) selectedId = BUILT_IN.first().id
    }

    /** Last page of a provider, so the sidebar reopens the conversation the user was reading. */
    fun lastUrl(provider: ZtAiWebProvider): String? {
        val url = prefs.getString(KEY_LAST_URL + provider.id, null) ?: return null
        return if (ZtAiWebUrlPolicy.isProviderPage(provider, url)) url else null
    }

    fun saveLastUrl(provider: ZtAiWebProvider, url: String?) {
        if (!ZtAiWebUrlPolicy.isProviderPage(provider, url)) return
        prefs.edit().putString(KEY_LAST_URL + provider.id, url).apply()
    }

    fun clearLastUrls() {
        val editor = prefs.edit()
        prefs.all.keys.filter { it.startsWith(KEY_LAST_URL) }.forEach { editor.remove(it) }
        editor.apply()
    }

    private fun loadCustom(): List<ZtAiWebProvider> {
        val json = prefs.getString(KEY_CUSTOM, null) ?: return emptyList()
        return try {
            val array = JSONArray(json)
            val list = ArrayList<ZtAiWebProvider>()
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val host = ZtAiWebUrlPolicy.normalizeHost(item.optString("host"))
                val label = item.optString("label")
                val home = item.optString("url")
                val id = item.optString("id")
                // Re-validate on every load so tampered preferences cannot widen the allow-list.
                if (id.isEmpty() || label.isEmpty() || !HOST_REGEX.matches(host)) continue
                if (!ZtAiWebUrlPolicy.isPlainHttps(Uri.parse(home))) continue
                if (ZtAiWebUrlPolicy.normalizeHost(Uri.parse(home).host) != host) continue
                list.add(ZtAiWebProvider(id, label, home, listOf(host), builtIn = false))
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun saveCustom(list: List<ZtAiWebProvider>) {
        val array = JSONArray()
        list.forEach {
            array.put(
                JSONObject()
                    .put("id", it.id)
                    .put("label", it.label)
                    .put("url", it.homeUrl)
                    .put("host", it.allowedHosts.firstOrNull().orEmpty())
            )
        }
        prefs.edit().putString(KEY_CUSTOM, array.toString()).apply()
    }

    companion object {
        const val PREFS = "zt_ai_web_chat"
        const val MAX_CUSTOM = 8
        private const val MAX_NAME_LENGTH = 16
        private const val KEY_WEB_MODE = "web_mode"
        private const val KEY_SELECTED = "provider"
        private const val KEY_CUSTOM = "custom_providers"
        private const val KEY_LAST_URL = "last_url_"

        private val HOST_REGEX =
            Regex("^[a-z0-9]([a-z0-9-]*[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)+$")
        private val IPV4_REGEX = Regex("^\\d+(\\.\\d+){3}$")

        /** Official websites shipped with the app. */
        val BUILT_IN: List<ZtAiWebProvider> = listOf(
            ZtAiWebProvider(
                id = "chatgpt",
                label = "ChatGPT",
                homeUrl = "https://chatgpt.com/",
                allowedHosts = listOf(
                    "chatgpt.com", "openai.com", "oaistatic.com", "oaiusercontent.com"
                )
            ),
            ZtAiWebProvider(
                id = "deepseek",
                label = "DeepSeek",
                homeUrl = "https://chat.deepseek.com/",
                allowedHosts = listOf("deepseek.com")
            ),
            ZtAiWebProvider(
                id = "gemini",
                label = "Gemini",
                homeUrl = "https://gemini.google.com/app",
                allowedHosts = listOf(
                    "gemini.google.com", "myaccount.google.com", "consent.google.com",
                    "googleusercontent.com"
                )
            ),
            ZtAiWebProvider(
                id = "claude",
                label = "Claude",
                homeUrl = "https://claude.ai/",
                allowedHosts = listOf("claude.ai", "claudeusercontent.com")
            )
        )
    }
}

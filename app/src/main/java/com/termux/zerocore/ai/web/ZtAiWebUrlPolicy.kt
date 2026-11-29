package com.termux.zerocore.ai.web

import android.net.Uri

/**
 * Single place that decides what the embedded AI browser may load.
 *
 * Rules: HTTPS only, default port only, no user-info, host must belong to the selected
 * provider (or to a well-known identity provider used for sign-in). Nothing here inspects page
 * content, cookies or tokens.
 */
object ZtAiWebUrlPolicy {

    enum class Decision {
        /** Load inside the embedded WebView. */
        ALLOW_IN_APP,

        /** HTTPS link to a site that is not approved for this provider: open in a Custom Tab. */
        OPEN_EXTERNAL,

        /** Google OAuth endpoints refuse embedded browsers (disallowed_useragent). */
        NEEDS_SECURE_TAB,

        /** Insecure or unsupported URL: never loaded. */
        BLOCK_INSECURE,

        /** Malformed URL. */
        BLOCK_INVALID
    }

    /** Sign-in providers that AI websites redirect to. Only valid while logging in. */
    val SHARED_IDENTITY_HOSTS: List<String> = listOf(
        "accounts.google.com",
        "accounts.youtube.com",
        "appleid.apple.com",
        "login.microsoftonline.com",
        "login.live.com",
        "challenges.cloudflare.com"
    )

    fun normalizeHost(host: String?): String =
        host.orEmpty().trim().trimEnd('.').lowercase()

    fun hostMatches(host: String, entry: String): Boolean =
        host == entry || host.endsWith(".$entry")

    fun isProviderHost(provider: ZtAiWebProvider, host: String): Boolean =
        provider.allowedHosts.any { hostMatches(host, it) }

    fun isSharedIdentityHost(host: String): Boolean =
        SHARED_IDENTITY_HOSTS.any { hostMatches(host, it) }

    /** True for a plain, well-formed https URL (no credentials, default port). */
    fun isPlainHttps(uri: Uri): Boolean {
        if (!"https".equals(uri.scheme, ignoreCase = true)) return false
        if (normalizeHost(uri.host).isEmpty()) return false
        if (!uri.userInfo.isNullOrEmpty()) return false
        return uri.port == -1 || uri.port == 443
    }

    private fun isGoogleOAuthEndpoint(host: String, path: String?): Boolean {
        if (host != "accounts.google.com") return false
        val p = path.orEmpty()
        return p.startsWith("/o/oauth2") || p.startsWith("/signin/oauth")
    }

    fun decide(provider: ZtAiWebProvider, uri: Uri): Decision {
        val scheme = uri.scheme?.lowercase()
        if (scheme == null) return Decision.BLOCK_INVALID
        if (scheme != "https") return Decision.BLOCK_INSECURE
        if (!isPlainHttps(uri)) return Decision.BLOCK_INVALID
        val host = normalizeHost(uri.host)
        val providerIsGoogle = provider.allowedHosts.any { hostMatches("gemini.google.com", it) }
        if (!providerIsGoogle && isGoogleOAuthEndpoint(host, uri.path)) {
            return Decision.NEEDS_SECURE_TAB
        }
        if (isProviderHost(provider, host) || isSharedIdentityHost(host)) {
            return Decision.ALLOW_IN_APP
        }
        return Decision.OPEN_EXTERNAL
    }

    /** True when [url] belongs to the provider itself (used before remembering a URL). */
    fun isProviderPage(provider: ZtAiWebProvider, url: String?): Boolean {
        if (url.isNullOrEmpty()) return false
        val uri = Uri.parse(url)
        return isPlainHttps(uri) && isProviderHost(provider, normalizeHost(uri.host))
    }
}

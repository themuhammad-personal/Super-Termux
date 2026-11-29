package com.termux.zerocore.ai.agent

import android.content.Context
import java.net.URI

/**
 * Security and configuration helpers for the Google Cloud Vertex AI OAuth provider.
 */
object ZtAgentAiGoogleOAuthHelper {
    const val CLOUD_PLATFORM_SCOPE = "https://www.googleapis.com/auth/cloud-platform"

    private const val VERTEX_HOST = "aiplatform.googleapis.com"
    private const val VERTEX_PATH_PATTERN =
        "^/v1/projects/[a-z][a-z0-9-]{4,28}[a-z0-9]/locations/global/endpoints/openapi/chat/completions$"

    fun isValidVertexEndpoint(endpoint: String): Boolean {
        return try {
            val uri = URI(endpoint.trim())
            uri.scheme.equals("https", ignoreCase = true) &&
                uri.host.equals(VERTEX_HOST, ignoreCase = true) &&
                (uri.port == -1 || uri.port == 443) &&
                uri.userInfo == null &&
                uri.query == null &&
                uri.fragment == null &&
                Regex(VERTEX_PATH_PATTERN).matches(uri.path.orEmpty())
        } catch (_: Exception) {
            false
        }
    }

    fun accessToken(context: Context): String? =
        ZtAgentAiOAuthTokenStore.getValidAccessToken(context)

    fun isConnected(context: Context): Boolean =
        ZtAgentAiOAuthTokenStore.hasValidAccessToken(context)
}

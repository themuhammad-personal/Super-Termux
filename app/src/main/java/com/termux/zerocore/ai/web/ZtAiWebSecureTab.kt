package com.termux.zerocore.ai.web

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.browser.customtabs.CustomTabColorSchemeParams
import androidx.browser.customtabs.CustomTabsIntent

/**
 * Opens a page in a Chrome Custom Tab (the user's own browser, with a visible address bar).
 * Used for external links and as the login fallback for sites that refuse embedded browsers.
 * The Custom Tab keeps its own cookies; this app never reads them.
 */
object ZtAiWebSecureTab {

    private const val TOOLBAR_COLOR = 0xFF2B2B2B.toInt()

    /** @return true if a browser was launched. Only plain https URLs are accepted. */
    fun open(context: Context, uri: Uri): Boolean {
        if (!ZtAiWebUrlPolicy.isPlainHttps(uri)) return false
        return try {
            val tabs = CustomTabsIntent.Builder()
                .setShowTitle(true)
                .setDefaultColorSchemeParams(
                    CustomTabColorSchemeParams.Builder()
                        .setToolbarColor(TOOLBAR_COLOR)
                        .build()
                )
                .build()
            if (context !is Activity) tabs.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            tabs.launchUrl(context, uri)
            true
        } catch (_: ActivityNotFoundException) {
            openWithBrowserIntent(context, uri)
        } catch (_: Exception) {
            false
        }
    }

    private fun openWithBrowserIntent(context: Context, uri: Uri): Boolean = try {
        val intent = Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE)
        if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        true
    } catch (_: Exception) {
        false
    }
}

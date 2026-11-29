package com.termux.zerocore.ai.web

import android.Manifest
import android.app.DownloadManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.webkit.URLUtil
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.termux.R

/**
 * Hands user-initiated downloads from the AI website to the system DownloadManager.
 *
 * Only https URLs on approved hosts are accepted. No cookies or tokens are read or forwarded, so
 * downloads that need the web session are not possible from here (the toast tells the user).
 */
class ZtAiWebDownloadHelper(private val context: Context) {

    fun enqueue(
        provider: ZtAiWebProvider,
        url: String?,
        userAgent: String?,
        contentDisposition: String?,
        mimeType: String?
    ) {
        if (url.isNullOrEmpty()) return
        val uri = Uri.parse(url)
        val scheme = uri.scheme?.lowercase()
        if (scheme == "blob" || scheme == "data") {
            toast(context.getString(R.string.zt_ai_web_download_unsupported))
            return
        }
        if (ZtAiWebUrlPolicy.decide(provider, uri) != ZtAiWebUrlPolicy.Decision.ALLOW_IN_APP) {
            toast(context.getString(R.string.zt_ai_web_download_blocked))
            return
        }
        val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager
        if (manager == null) {
            toast(context.getString(R.string.zt_ai_web_download_failed))
            return
        }
        val fileName = sanitize(URLUtil.guessFileName(url, contentDisposition, mimeType))
        try {
            manager.enqueue(buildRequest(uri, fileName, userAgent, mimeType, publicDir = canUsePublicDir()))
        } catch (_: Exception) {
            try {
                manager.enqueue(buildRequest(uri, fileName, userAgent, mimeType, publicDir = false))
            } catch (_: Exception) {
                toast(context.getString(R.string.zt_ai_web_download_failed))
                return
            }
        }
        toast(context.getString(R.string.zt_ai_web_download_started, fileName))
    }

    private fun buildRequest(
        uri: Uri,
        fileName: String,
        userAgent: String?,
        mimeType: String?,
        publicDir: Boolean
    ): DownloadManager.Request {
        val request = DownloadManager.Request(uri)
            .setTitle(fileName)
            .setDescription(uri.host.orEmpty())
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
        if (!mimeType.isNullOrBlank()) request.setMimeType(mimeType)
        if (!userAgent.isNullOrBlank()) request.addRequestHeader("User-Agent", userAgent)
        if (publicDir) {
            request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
        } else {
            request.setDestinationInExternalFilesDir(context, Environment.DIRECTORY_DOWNLOADS, fileName)
        }
        return request
    }

    private fun canUsePublicDir(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) return true
        return ContextCompat.checkSelfPermission(
            context, Manifest.permission.WRITE_EXTERNAL_STORAGE
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun sanitize(name: String): String {
        val cleaned = name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim().trim('.')
        return cleaned.ifEmpty { "download" }.take(120)
    }

    private fun toast(text: String) {
        Toast.makeText(context, text, Toast.LENGTH_LONG).show()
    }
}

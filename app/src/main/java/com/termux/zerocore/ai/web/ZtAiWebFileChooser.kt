package com.termux.zerocore.ai.web

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts

/**
 * File upload support (<input type="file">) for the embedded AI website.
 *
 * Uses the Activity Result registry directly so it can be created at any time (the sidebar is
 * built after the Activity has already started) and releases its launcher on destroy.
 */
class ZtAiWebFileChooser(private val activity: Activity) {

    private var launcher: ActivityResultLauncher<Intent>? = null
    private var pending: ValueCallback<Array<Uri>>? = null

    /** @return false if the picker could not be launched (caller must answer the callback). */
    fun open(
        params: WebChromeClient.FileChooserParams,
        callback: ValueCallback<Array<Uri>>
    ): Boolean {
        val host = activity as? ComponentActivity ?: return false
        cancelPending()
        return try {
            val resultLauncher = launcher ?: host.activityResultRegistry.register(
                REGISTRY_KEY,
                ActivityResultContracts.StartActivityForResult()
            ) { result ->
                val cb = pending
                pending = null
                cb?.onReceiveValue(
                    WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data)
                )
            }.also { launcher = it }
            pending = callback
            resultLauncher.launch(params.createIntent())
            true
        } catch (_: Exception) {
            pending = null
            false
        }
    }

    /** A WebView must always get an answer, otherwise further uploads stop working. */
    fun cancelPending() {
        val cb = pending
        pending = null
        cb?.onReceiveValue(null)
    }

    fun release() {
        cancelPending()
        launcher?.unregister()
        launcher = null
    }

    private companion object {
        const val REGISTRY_KEY = "zt_ai_web_chat_file_chooser"
    }
}

package com.termux.zerocore.ai.web

import android.app.Activity
import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.TextView
import com.termux.R

/** Small dialog that lets the user register another HTTPS AI website. */
object ZtAiWebAddSiteDialog {

    fun show(
        activity: Activity,
        registry: ZtAiWebProviderRegistry,
        onAdded: (ZtAiWebProvider) -> Unit
    ): Dialog {
        val view = LayoutInflater.from(activity).inflate(R.layout.dialog_ai_web_add_site, null)
        val nameInput = view.findViewById<EditText>(R.id.ai_web_add_name)
        val urlInput = view.findViewById<EditText>(R.id.ai_web_add_url)
        val errorView = view.findViewById<TextView>(R.id.ai_web_add_error)

        val dialog = Dialog(activity)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(view)

        fun submit() {
            when (val result = registry.addCustom(nameInput.text.toString(), urlInput.text.toString())) {
                is ZtAiWebProviderRegistry.AddResult.Added -> {
                    dialog.dismiss()
                    onAdded(result.provider)
                }
                is ZtAiWebProviderRegistry.AddResult.Rejected -> {
                    errorView.text = activity.getString(messageFor(result.reason))
                    errorView.visibility = View.VISIBLE
                }
            }
        }

        view.findViewById<View>(R.id.ai_web_add_cancel).setOnClickListener { dialog.dismiss() }
        view.findViewById<View>(R.id.ai_web_add_confirm).setOnClickListener { submit() }
        urlInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                submit()
                true
            } else {
                false
            }
        }

        dialog.show()
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(
                (activity.resources.displayMetrics.widthPixels * 0.9f).toInt(),
                WindowManager.LayoutParams.WRAP_CONTENT
            )
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
        return dialog
    }

    private fun messageFor(reason: ZtAiWebProviderRegistry.Reason): Int = when (reason) {
        ZtAiWebProviderRegistry.Reason.NAME_EMPTY -> R.string.zt_ai_web_add_err_name
        ZtAiWebProviderRegistry.Reason.URL_INVALID -> R.string.zt_ai_web_add_err_url
        ZtAiWebProviderRegistry.Reason.NOT_HTTPS -> R.string.zt_ai_web_add_err_https
        ZtAiWebProviderRegistry.Reason.LIMIT_REACHED -> R.string.zt_ai_web_add_err_limit
        ZtAiWebProviderRegistry.Reason.DUPLICATE -> R.string.zt_ai_web_add_err_duplicate
    }
}

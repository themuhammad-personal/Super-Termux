package com.termux.zerocore.ai.agent

import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.text.method.PasswordTransformationMethod
import android.text.method.SingleLineTransformationMethod
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.widget.SwitchCompat
import androidx.cardview.widget.CardView
import com.example.xh_lib.utils.UUtils
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.auth.api.identity.RevokeAccessRequest
import com.google.android.gms.common.api.Scope
import com.termux.R
import com.termux.zerocore.settings.BaseTitleActivity

class ZtAgentAiSettingsActivity : BaseTitleActivity() {

    private val statusView by lazy { findViewById<TextView>(R.id.agent_ai_status) }
    private val providerDeepSeek by lazy { findViewById<CardView>(R.id.agent_provider_deepseek) }
    private val providerOpenAi by lazy { findViewById<CardView>(R.id.agent_provider_openai) }
    private val providerGoogle by lazy { findViewById<CardView>(R.id.agent_provider_google) }
    private val providerGoogleVertex by lazy { findViewById<CardView>(R.id.agent_provider_google_vertex) }
    private val vertexOAuthSection by lazy { findViewById<CardView>(R.id.agent_ai_vertex_oauth_section) }
    private val vertexOAuthStatus by lazy { findViewById<TextView>(R.id.agent_ai_vertex_oauth_status) }
    private val vertexOAuthConnect by lazy { findViewById<Button>(R.id.agent_ai_vertex_oauth_connect) }
    private val vertexOAuthDisconnect by lazy { findViewById<Button>(R.id.agent_ai_vertex_oauth_disconnect) }
    private val providerCustom by lazy { findViewById<CardView>(R.id.agent_provider_custom) }
    private val apiUrlEdit by lazy { findViewById<EditText>(R.id.agent_ai_api_url) }
    private val apiKeyCard by lazy { findViewById<CardView>(R.id.agent_ai_api_key_card) }
    private val apiKeyEdit by lazy { findViewById<EditText>(R.id.agent_ai_api_key) }
    private val apiKeyToggle by lazy { findViewById<ImageButton>(R.id.agent_ai_api_key_toggle) }
    private val modelEdit by lazy { findViewById<EditText>(R.id.agent_ai_model) }
    private val systemPromptEdit by lazy { findViewById<EditText>(R.id.agent_ai_system_prompt) }
    private val terminalSwitch by lazy { findViewById<SwitchCompat>(R.id.agent_ai_terminal_switch) }
    private val ztControlSwitch by lazy { findViewById<SwitchCompat>(R.id.agent_ai_zt_control_switch) }
    private val filesystemSwitch by lazy { findViewById<SwitchCompat>(R.id.agent_ai_filesystem_switch) }
    private val toolRoundCards by lazy {
        ZtAgentAiConfigHelper.toolRoundOptions().associateWith { rounds ->
            findViewById<CardView>(toolRoundCardId(rounds))
        }
    }
    private val resetCard by lazy { findViewById<CardView>(R.id.agent_ai_reset_card) }
    private val skillsEntry by lazy { findViewById<CardView>(R.id.agent_ai_skills_entry) }

    private var suppressSave = false
    private var apiKeyVisible = false
    private lateinit var vertexOAuthLauncher: ActivityResultLauncher<IntentSenderRequest>

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_zt_agent_ai_settings)
        setBaseTitle(UUtils.getString(R.string.zt_agent_ai_settings_title))
        vertexOAuthLauncher = registerForActivityResult(
            ActivityResultContracts.StartIntentSenderForResult()
        ) { result ->
            if (result.resultCode == RESULT_OK && result.data != null) {
                try {
                    val authorizationResult =
                        Identity.getAuthorizationClient(this).getAuthorizationResultFromIntent(result.data!!)
                    saveGoogleAuthorization(authorizationResult)
                } catch (e: Exception) {
                    showGoogleAuthorizationError(e.localizedMessage ?: "Authorization was cancelled")
                }
            } else {
                showGoogleAuthorizationError("Authorization was cancelled")
            }
        }
        initProviderCards()
        initVertexOAuthControls()
        initApiKeyVisibilityToggle()
        initTerminalSwitch()
        initZtControlSwitch()
        initFilesystemSwitch()
        initToolRoundCards()
        initResetEntry()
        skillsEntry.setOnClickListener {
            startActivity(Intent(this, ZtAgentAiSkillsActivity::class.java))
        }
        loadFieldsFromConfig()
        bindAutoSave()
        refreshProviderHighlight()
        refreshStatus()
    }

    private fun initApiKeyVisibilityToggle() {
        updateApiKeyVisibility(false)
        apiKeyToggle.setOnClickListener {
            updateApiKeyVisibility(!apiKeyVisible)
        }
    }

    private fun updateApiKeyVisibility(visible: Boolean) {
        apiKeyVisible = visible
        val selection = apiKeyEdit.selectionEnd
        if (visible) {
            apiKeyEdit.transformationMethod = SingleLineTransformationMethod.getInstance()
            apiKeyToggle.setImageResource(R.drawable.ic_agent_eye_off)
        } else {
            apiKeyEdit.transformationMethod = PasswordTransformationMethod.getInstance()
            apiKeyToggle.setImageResource(R.drawable.ic_agent_eye_on)
        }
        apiKeyEdit.setSelection(selection.coerceAtLeast(0).coerceAtMost(apiKeyEdit.text?.length ?: 0))
    }

    private fun initProviderCards() {
        providerDeepSeek.setOnClickListener { selectProvider(ZtAgentAiProvider.DEEPSEEK) }
        providerOpenAi.setOnClickListener { selectProvider(ZtAgentAiProvider.OPENAI) }
        providerGoogle.setOnClickListener { selectProvider(ZtAgentAiProvider.GOOGLE) }
        providerGoogleVertex.setOnClickListener { selectProvider(ZtAgentAiProvider.GOOGLE_VERTEX) }
        providerCustom.setOnClickListener { selectProvider(ZtAgentAiProvider.CUSTOM) }
    }

    private fun initVertexOAuthControls() {
        vertexOAuthConnect.setOnClickListener { connectGoogleCloudVertex() }
        vertexOAuthDisconnect.setOnClickListener { disconnectGoogleCloudVertex() }
        refreshVertexOAuthUi()
    }

    private fun connectGoogleCloudVertex() {
        if (ZtAgentAiConfigHelper.activeProvider() != ZtAgentAiProvider.GOOGLE_VERTEX) {
            selectProvider(ZtAgentAiProvider.GOOGLE_VERTEX)
        }
        persistFields()
        val endpoint = apiUrlEdit.text?.toString().orEmpty()
        if (!ZtAgentAiGoogleOAuthHelper.isValidVertexEndpoint(endpoint)) {
            Toast.makeText(
                this,
                R.string.zt_agent_ai_vertex_oauth_invalid_endpoint,
                Toast.LENGTH_LONG
            ).show()
            apiUrlEdit.requestFocus()
            return
        }

        val request = AuthorizationRequest.builder()
            .setRequestedScopes(listOf(Scope(ZtAgentAiGoogleOAuthHelper.CLOUD_PLATFORM_SCOPE)))
            .build()
        Identity.getAuthorizationClient(this)
            .authorize(request)
            .addOnSuccessListener { result ->
                if (result.hasResolution()) {
                    val pendingIntent = result.pendingIntent
                    if (pendingIntent == null) {
                        showGoogleAuthorizationError("Google did not return an authorization prompt")
                    } else {
                        vertexOAuthLauncher.launch(
                            IntentSenderRequest.Builder(pendingIntent.intentSender).build()
                        )
                    }
                } else {
                    saveGoogleAuthorization(result)
                }
            }
            .addOnFailureListener { error ->
                showGoogleAuthorizationError(error.localizedMessage ?: "Google Play services is unavailable")
            }
    }

    private fun saveGoogleAuthorization(result: com.google.android.gms.auth.api.identity.AuthorizationResult) {
        val scope = ZtAgentAiGoogleOAuthHelper.CLOUD_PLATFORM_SCOPE
        if (!result.grantedScopes.contains(scope)) {
            showGoogleAuthorizationError("The required Google Cloud Platform permission was not granted")
            return
        }
        val token = result.accessToken.orEmpty()
        if (token.isBlank()) {
            showGoogleAuthorizationError("Google returned an empty access token")
            return
        }
        val expiryValue = result.tokenResponseParams?.get("expires_in")
        val expiresIn = (expiryValue as? Number)?.toLong()
            ?: expiryValue?.toString()?.toLongOrNull()
            ?: 3600L
        try {
            ZtAgentAiOAuthTokenStore.save(applicationContext, token, expiresIn)
            refreshVertexOAuthUi()
            refreshStatus()
            Toast.makeText(this, R.string.zt_agent_ai_vertex_oauth_connected_toast, Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            showGoogleAuthorizationError(e.localizedMessage ?: "Could not securely store the access token")
        }
    }

    private fun disconnectGoogleCloudVertex() {
        val request = RevokeAccessRequest.builder()
            .setScopes(listOf(Scope(ZtAgentAiGoogleOAuthHelper.CLOUD_PLATFORM_SCOPE)))
            .build()
        try {
            Identity.getAuthorizationClient(this)
                .revokeAccess(request)
                .addOnCompleteListener { task ->
                    ZtAgentAiOAuthTokenStore.clear(applicationContext)
                    refreshVertexOAuthUi()
                    refreshStatus()
                    if (task.isSuccessful) {
                        Toast.makeText(this, R.string.zt_agent_ai_vertex_oauth_disconnected_toast, Toast.LENGTH_LONG).show()
                    } else {
                        Toast.makeText(
                            this,
                            "Local token cleared; Google revocation could not be confirmed.",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
        } catch (e: Exception) {
            ZtAgentAiOAuthTokenStore.clear(applicationContext)
            refreshVertexOAuthUi()
            refreshStatus()
            showGoogleAuthorizationError(e.localizedMessage ?: "Could not revoke Google authorization")
        }
    }

    private fun refreshVertexOAuthUi() {
        val selected = ZtAgentAiConfigHelper.activeProvider() == ZtAgentAiProvider.GOOGLE_VERTEX
        vertexOAuthSection.visibility = if (selected) android.view.View.VISIBLE else android.view.View.GONE
        if (!selected) return
        val connected = ZtAgentAiGoogleOAuthHelper.isConnected(applicationContext)
        vertexOAuthStatus.setText(
            if (connected) {
                R.string.zt_agent_ai_vertex_oauth_status_connected
            } else {
                R.string.zt_agent_ai_vertex_oauth_status_disconnected
            }
        )
        vertexOAuthConnect.isEnabled = true
        vertexOAuthDisconnect.visibility = if (connected) android.view.View.VISIBLE else android.view.View.GONE
    }

    private fun showGoogleAuthorizationError(message: String) {
        Toast.makeText(
            this,
            getString(R.string.zt_agent_ai_vertex_oauth_failed, message),
            Toast.LENGTH_LONG
        ).show()
        refreshVertexOAuthUi()
        refreshStatus()
    }

    private fun selectProvider(provider: String) {
        if (provider == ZtAgentAiConfigHelper.activeProvider()) {
            refreshProviderHighlight()
            return
        }
        persistFields()
        ZtAgentAiConfigHelper.switchProvider(provider)
        loadFieldsFromConfig()
        refreshProviderHighlight()
        refreshStatus()
    }

    private fun initTerminalSwitch() {
        terminalSwitch.setOnCheckedChangeListener { _, isChecked ->
            ZtAgentAiConfigHelper.saveTerminalEnabled(isChecked)
        }
    }

    private fun initZtControlSwitch() {
        ztControlSwitch.setOnCheckedChangeListener { _, isChecked ->
            ZtAgentAiConfigHelper.saveZtControlEnabled(isChecked)
        }
    }

    private fun initFilesystemSwitch() {
        filesystemSwitch.setOnCheckedChangeListener { _, isChecked ->
            ZtAgentAiConfigHelper.saveFilesystemEnabled(isChecked)
        }
    }

    private fun initToolRoundCards() {
        toolRoundCards.forEach { (rounds, card) ->
            card.setOnClickListener { selectToolRounds(rounds) }
        }
        refreshToolRoundHighlight()
    }

    private fun toolRoundCardId(rounds: Int): Int = when (rounds) {
        10 -> R.id.agent_tool_rounds_10
        20 -> R.id.agent_tool_rounds_20
        40 -> R.id.agent_tool_rounds_40
        60 -> R.id.agent_tool_rounds_60
        80 -> R.id.agent_tool_rounds_80
        100 -> R.id.agent_tool_rounds_100
        else -> R.id.agent_tool_rounds_40
    }

    private fun selectToolRounds(rounds: Int) {
        if (rounds == ZtAgentAiConfigHelper.maxToolRounds()) {
            refreshToolRoundHighlight()
            return
        }
        ZtAgentAiConfigHelper.saveMaxToolRounds(rounds)
        refreshToolRoundHighlight()
    }

    private fun refreshToolRoundHighlight() {
        val active = ZtAgentAiConfigHelper.maxToolRounds()
        val normal = getColor(R.color.color_55000000)
        val selected = getColor(R.color.color_5548baf3)
        toolRoundCards.forEach { (rounds, card) ->
            card.setCardBackgroundColor(if (active == rounds) selected else normal)
        }
    }

    private fun initResetEntry() {
        resetCard.setOnClickListener {
            ZtAgentAiResetHelper.showResetConfirmDialog(this) {
                loadFieldsFromConfig()
                refreshStatus()
            }
        }
    }

    private fun loadFieldsFromConfig() {
        suppressSave = true
        val config = ZtAgentAiConfigHelper.loadActiveConfig()
        apiUrlEdit.setText(config.apiUrl)
        apiKeyEdit.setText(config.apiKey)
        apiKeyCard.visibility = if (config.provider == ZtAgentAiProvider.GOOGLE_VERTEX) {
            android.view.View.GONE
        } else {
            android.view.View.VISIBLE
        }
        modelEdit.setText(config.model)
        systemPromptEdit.setText(config.systemPrompt)
        terminalSwitch.isChecked = ZtAgentAiConfigHelper.isTerminalEnabled()
        ztControlSwitch.isChecked = ZtAgentAiConfigHelper.isZtControlEnabled()
        filesystemSwitch.isChecked = ZtAgentAiConfigHelper.isFilesystemEnabled()
        suppressSave = false
        refreshVertexOAuthUi()
    }

    private fun bindAutoSave() {
        val watcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (suppressSave) return
                persistFields()
                refreshStatus()
            }
        }
        apiUrlEdit.addTextChangedListener(watcher)
        apiKeyEdit.addTextChangedListener(watcher)
        modelEdit.addTextChangedListener(watcher)
        systemPromptEdit.addTextChangedListener(watcher)
    }

    private fun persistFields() {
        ZtAgentAiConfigHelper.saveActiveFields(
            apiUrl = apiUrlEdit.text?.toString().orEmpty(),
            apiKey = apiKeyEdit.text?.toString().orEmpty(),
            model = modelEdit.text?.toString().orEmpty(),
            systemPrompt = systemPromptEdit.text?.toString().orEmpty()
        )
    }

    private fun refreshProviderHighlight() {
        val active = ZtAgentAiConfigHelper.activeProvider()
        val normal = getColor(R.color.color_55000000)
        val selected = getColor(R.color.color_5548baf3)
        providerDeepSeek.setCardBackgroundColor(
            if (active == ZtAgentAiProvider.DEEPSEEK) selected else normal
        )
        providerOpenAi.setCardBackgroundColor(
            if (active == ZtAgentAiProvider.OPENAI) selected else normal
        )
        providerGoogle.setCardBackgroundColor(
            if (active == ZtAgentAiProvider.GOOGLE) selected else normal
        )
        providerCustom.setCardBackgroundColor(
            if (active == ZtAgentAiProvider.CUSTOM) selected else normal
        )
        providerGoogleVertex.setCardBackgroundColor(
            if (active == ZtAgentAiProvider.GOOGLE_VERTEX) selected else normal
        )
        refreshVertexOAuthUi()
    }

    private fun refreshStatus() {
        val config = ZtAgentAiConfigHelper.loadActiveConfig()
        val providerLabel = providerLabel(config.provider)
        if (config.provider == ZtAgentAiProvider.GOOGLE_VERTEX) {
            statusView.text = when {
                !ZtAgentAiGoogleOAuthHelper.isValidVertexEndpoint(config.apiUrl) ->
                    getString(R.string.zt_agent_ai_vertex_oauth_invalid_endpoint)
                !ZtAgentAiConfigHelper.isConfigured() ->
                    getString(R.string.zt_agent_ai_vertex_oauth_status_disconnected)
                else -> getString(
                    R.string.zt_agent_ai_status_configured,
                    providerLabel,
                    config.model
                )
            }
            return
        }
        statusView.text = if (ZtAgentAiConfigHelper.isConfigured()) {
            getString(
                R.string.zt_agent_ai_status_configured,
                providerLabel,
                config.model
            )
        } else {
            getString(R.string.zt_agent_ai_status_incomplete)
        }
    }

    private fun providerLabel(provider: String): String = when (provider) {
        ZtAgentAiProvider.OPENAI -> UUtils.getString(R.string.zt_agent_ai_provider_openai)
        ZtAgentAiProvider.GOOGLE -> UUtils.getString(R.string.zt_agent_ai_provider_google)
        ZtAgentAiProvider.GOOGLE_VERTEX -> UUtils.getString(R.string.zt_agent_ai_provider_google_vertex)
        ZtAgentAiProvider.CUSTOM -> UUtils.getString(R.string.zt_agent_ai_provider_custom)
        else -> UUtils.getString(R.string.zt_agent_ai_provider_deepseek)
    }
}

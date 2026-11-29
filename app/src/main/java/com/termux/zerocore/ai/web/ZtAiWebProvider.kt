package com.termux.zerocore.ai.web

/**
 * One official AI website that can be opened in the Web Chat tab.
 *
 * @property allowedHosts hosts (and their sub-domains) that may be loaded inside the embedded
 * browser while this provider is selected. Everything else is opened in a Custom Tab or blocked.
 * @property builtIn false for sites the user added themselves.
 */
data class ZtAiWebProvider(
    val id: String,
    val label: String,
    val homeUrl: String,
    val allowedHosts: List<String>,
    val builtIn: Boolean = true
)

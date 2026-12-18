package com.f0x1d.logfox.feature.mcp.server

import android.os.Bundle
import android.view.View
import androidx.preference.EditTextPreference
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import androidx.preference.SwitchPreferenceCompat
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * Settings entry for the embedded MCP endpoint, hosted as a normal fragment so
 * any settings graph can add it.
 */
@AndroidEntryPoint
class McpPreferencesFragment : PreferenceFragmentCompat() {

    @Inject
    lateinit var settings: McpSettingsRepository

    @Inject
    lateinit var controller: McpServiceController

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.mcp_preferences, rootKey)

        findPreference<SwitchPreferenceCompat>(KEY_ENABLED)?.apply {
            isChecked = settings.isEnabled()
            setOnPreferenceChangeListener { _, newValue ->
                val enabled = newValue as Boolean
                settings.setEnabled(enabled)

                if (enabled) {
                    val started = controller.startServer()
                    if (started) {
                        McpService.start(requireContext())
                    } else {
                        settings.setEnabled(false)
                        isChecked = false
                    }
                } else {
                    McpService.stop(requireContext())
                    controller.stopServer()
                }

                updateSummaries()
                enabled
            }
        }

        findPreference<EditTextPreference>(KEY_PORT)?.apply {
            setOnPreferenceChangeListener { _, newValue ->
                val port = (newValue as? String)?.trim()?.toIntOrNull()
                if (port == null || !McpServerConfig.isValidPort(port)) {
                    false
                } else {
                    settings.setPort(port)
                    if (controller.isRunning) controller.restartServer()
                    updateSummaries()
                    true
                }
            }
        }

        findPreference<Preference>(KEY_TOKEN)?.apply {
            setOnPreferenceClickListener {
                settings.regenerateToken()
                if (controller.isRunning) controller.restartServer()
                updateSummaries()
                true
            }
        }

        findPreference<Preference>(KEY_ENDPOINT)?.setOnPreferenceClickListener {
            copyToClipboard(it.summary?.toString().orEmpty())
            true
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        updateSummaries()
    }

    private fun updateSummaries() {
        val config = settings.config()

        findPreference<SwitchPreferenceCompat>(KEY_ENABLED)?.summary =
            if (controller.isRunning) {
                getString(R.string.mcp_running, config.port)
            } else {
                getString(R.string.mcp_stopped)
            }

        findPreference<EditTextPreference>(KEY_PORT)?.apply {
            text = config.port.toString()
            summary = config.port.toString()
        }

        findPreference<Preference>(KEY_TOKEN)?.summary = config.token

        findPreference<Preference>(KEY_ENDPOINT)?.summary =
            getString(R.string.mcp_endpoint_value, config.port)
    }

    private fun copyToClipboard(text: String) {
        val clipboard = requireContext().getSystemService(android.content.ClipboardManager::class.java)
        clipboard?.setPrimaryClip(android.content.ClipData.newPlainText("MCP endpoint", text))
    }

    private companion object {
        const val KEY_ENABLED = "pref_mcp_enabled"
        const val KEY_PORT = "pref_mcp_port"
        const val KEY_TOKEN = "pref_mcp_token"
        const val KEY_ENDPOINT = "pref_mcp_endpoint"
    }
}

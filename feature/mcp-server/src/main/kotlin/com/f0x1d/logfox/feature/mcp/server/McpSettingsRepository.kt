package com.f0x1d.logfox.feature.mcp.server

import android.content.Context
import android.content.SharedPreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Persists the endpoint configuration in the app default preferences, matching
 * how the rest of LogFox stores its settings.
 */
@Singleton
class McpSettingsRepository @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    private val preferences: SharedPreferences
        get() = androidx.preference.PreferenceManager.getDefaultSharedPreferences(context)

    fun config(): McpServerConfig {
        val port = preferences.getInt(KEY_PORT, McpServerConfig.DEFAULT_PORT)
            .takeIf(McpServerConfig::isValidPort)
            ?: McpServerConfig.DEFAULT_PORT

        return McpServerConfig(
            port = port,
            host = McpServerConfig.DEFAULT_HOST,
            token = token(),
        )
    }

    fun token(): String {
        preferences.getString(KEY_TOKEN, null)?.takeIf { it.isNotBlank() }?.let { return it }
        return regenerateToken()
    }

    fun regenerateToken(): String {
        val token = UUID.randomUUID().toString().replace("-", "")
        preferences.edit().putString(KEY_TOKEN, token).apply()
        return token
    }

    fun setPort(port: Int): Boolean {
        if (!McpServerConfig.isValidPort(port)) return false
        preferences.edit().putInt(KEY_PORT, port).apply()
        return true
    }

    fun isEnabled(): Boolean = preferences.getBoolean(KEY_ENABLED, false)

    fun setEnabled(enabled: Boolean) {
        preferences.edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    private companion object {
        const val KEY_PORT = "pref_mcp_port"
        const val KEY_TOKEN = "pref_mcp_token"
        const val KEY_ENABLED = "pref_mcp_enabled"
    }
}

/**
 * Supplies the current config to the server factory without a context round trip.
 */
interface McpConfigProvider {
    fun current(): McpServerConfig
}

@Singleton
class McpConfigProviderImpl @Inject constructor(
    private val settings: McpSettingsRepository,
) : McpConfigProvider {
    override fun current(): McpServerConfig = settings.config()
}

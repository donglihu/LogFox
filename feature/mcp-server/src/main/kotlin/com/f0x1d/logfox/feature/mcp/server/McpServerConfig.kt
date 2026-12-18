package com.f0x1d.logfox.feature.mcp.server

/**
 * Runtime configuration of the embedded MCP endpoint.
 */
data class McpServerConfig(
    val port: Int = DEFAULT_PORT,
    val host: String = DEFAULT_HOST,
    val token: String,
    /** Bind on all interfaces so the host machine / IDE can reach the phone. */
    val allowLan: Boolean = true,
) {
    companion object {
        const val DEFAULT_PORT = 8736
        const val DEFAULT_HOST = "0.0.0.0"

        const val MIN_PORT = 1024
        const val MAX_PORT = 65535

        fun isValidPort(port: Int): Boolean = port in MIN_PORT..MAX_PORT
    }
}

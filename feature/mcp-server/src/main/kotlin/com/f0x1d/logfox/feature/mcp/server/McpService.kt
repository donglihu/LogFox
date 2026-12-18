package com.f0x1d.logfox.feature.mcp.server

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import com.f0x1d.logfox.core.mcp.McpProtocol
import com.f0x1d.logfox.core.mcp.McpServer
import dagger.hilt.android.AndroidEntryPoint
import timber.log.Timber
import javax.inject.Inject

/**
 * Foreground service owning the lifecycle of the MCP endpoint, so an AI client
 * can reach LogFox while the UI is not in front.
 */
@AndroidEntryPoint
class McpService : Service() {

    @Inject
    lateinit var controller: McpServiceController

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        controller.startForeground(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        controller.startForeground(this)
        controller.startServer()
        return START_STICKY
    }

    override fun onDestroy() {
        controller.stopServer()
        controller.detach()
        super.onDestroy()
    }

    companion object {
        fun start(context: Context) {
            val intent = Intent(context, McpService::class.java)
            runCatching { context.startForegroundService(intent) }
                .onFailure { Timber.w(it, "Unable to start MCP service") }
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, McpService::class.java)) }
        }
    }
}

/**
 * Builds the MCP server for the current configuration. Shared by the service and
 * by the settings screen, so both observe the same state.
 */
class McpServerFactory @Inject constructor(
    private val tools: LogFoxMcpTools,
    private val configProvider: McpConfigProvider,
) {

    fun create(config: McpServerConfig = configProvider.current()): McpEndpoint = McpEndpoint(
        config = config,
        server = McpServer(
            serverName = "logfox",
            serverVersion = McpProtocol.VERSION,
            instructions = INSTRUCTIONS,
            toolsProvider = tools::tools,
        ),
    )

    private companion object {
        const val INSTRUCTIONS = "LogFox exposes the Android logcat stream it currently holds. " +
            "Start with get_logs and a small limit, narrow down with filters or search_logs, " +
            "and call get_server_info to confirm which privileged terminal is active."
    }
}

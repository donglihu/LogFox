package com.f0x1d.logfox.feature.mcp.server

import android.app.Notification
import android.app.Service
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Owns the single [McpEndpoint] instance for the process plus the foreground
 * notification that keeps it alive.
 */
@Singleton
class McpServiceController @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: McpSettingsRepository,
    private val factory: McpServerFactory,
) {

    private var endpoint: McpEndpoint? = null
    private var foregroundStarted = false

    val isRunning: Boolean get() = endpoint?.isRunning == true

    val port: Int get() = settings.config().port

    fun detach() {
        foregroundStarted = false
    }

    fun startForeground(service: Service) {
        if (foregroundStarted) return

        runCatching {
            ensureChannel()
            val notification = buildNotification()

            // startForeground(id, notification, type) exists since API 29, but
            // the specialUse type constant only since API 34.
            if (Build.VERSION.SDK_INT >= 34) {
                service.startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
                )
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                service.startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_NONE,
                )
            } else {
                service.startForeground(NOTIFICATION_ID, notification)
            }

            foregroundStarted = true
        }.onFailure { throwable ->
            Timber.w(throwable, "Unable to enter foreground")
        }
    }

    /** Returns true only when a socket is actually listening on [McpServerConfig.port]. */
    fun startServer(): Boolean {
        if (isRunning) return true

        val config = settings.config()
        val created = factory.create(config)

        if (!runCatching { created.start() }.getOrDefault(false)) {
            runCatching { created.stop() }
            Timber.e("Unable to bind MCP endpoint on port %d", config.port)
            return false
        }

        endpoint = created
        Timber.d("MCP endpoint listening on port %d", config.port)
        return true
    }

    fun stopServer() {
        endpoint?.let { runCatching { it.stop() } }
        endpoint = null
    }

    fun restartServer(): Boolean {
        stopServer()
        return startServer()
    }

    private fun ensureChannel() {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return

        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                CHANNEL_NAME,
                NotificationManager.IMPORTANCE_MIN,
            ).apply {
                setShowBadge(false)
                setSound(null, null)
                enableVibration(false)
            },
        )
    }

    private fun buildNotification(): Notification {
        val launchIntent = context.packageManager
            .getLaunchIntentForPackage(context.packageName)
            ?.let { PendingIntent.getActivity(context, 0, it, PENDING_INTENT_FLAGS) }

        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle("LogFox MCP")
            .setContentText("Listening on port $port")
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setShowWhen(false)
            .apply { launchIntent?.let(::setContentIntent) }
            .build()
    }

    private companion object {
        const val CHANNEL_ID = "mcp_server_status"
        const val CHANNEL_NAME = "MCP server"
        const val NOTIFICATION_ID = 0x1F0
        const val PENDING_INTENT_FLAGS =
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    }
}

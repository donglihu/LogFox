package com.f0x1d.logfox.feature.mcp.server

import com.f0x1d.logfox.feature.logging.api.data.LogLineParser
import com.f0x1d.logfox.feature.logging.api.model.LogLine
import com.f0x1d.logfox.feature.terminals.api.domain.GetSelectedTerminalUseCase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Reads logcat directly instead of relying on the UI log service.
 *
 * The in-memory buffer only fills while the app's logging service runs, so an AI
 * client asking for logs while LogFox sits in the background would otherwise get
 * an empty result. This source runs `logcat -d` through the same privileged
 * terminal the UI uses and parses it with the same parser.
 */
@Singleton
class LogcatSource @Inject constructor(
    private val getSelectedTerminalUseCase: GetSelectedTerminalUseCase,
    private val logLineParser: LogLineParser,
) {

    suspend fun dump(limit: Int = MAX_LINES): List<LogLine> = withContext(Dispatchers.IO) {
        val terminal = runCatching { getSelectedTerminalUseCase() }.getOrNull() ?: return@withContext emptyList()

        if (runCatching { terminal.isSupported() }.getOrDefault(false).not()) {
            return@withContext emptyList()
        }

        val result = runCatching { terminal.executeNow(*COMMAND) }.getOrNull()
            ?: return@withContext emptyList()

        if (result.exitCode != 0 && result.output.isBlank()) {
            return@withContext emptyList()
        }

        result.output
            .lineSequence()
            .filter { it.isNotBlank() }
            .mapIndexedNotNull { index, raw -> logLineParser.parse(index.toLong(), raw) }
            .toList()
            .takeLast(limit)
    }

    private companion object {
        // Same format the app's own logging pipeline uses, so the shared parser
        // understands the output.
        val COMMAND = arrayOf("logcat", "-v", "uid", "-v", "epoch", "-d", "-t", "5000")
        const val MAX_LINES = 5_000
    }
}

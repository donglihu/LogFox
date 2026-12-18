package com.f0x1d.logfox.feature.mcp.server

import com.f0x1d.logfox.feature.filters.api.data.FiltersRepository
import com.f0x1d.logfox.feature.logging.api.domain.ClearLogsUseCase
import com.f0x1d.logfox.feature.logging.api.domain.GetLogsSnapshotUseCase
import com.f0x1d.logfox.feature.terminals.api.domain.GetSelectedTerminalUseCase
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Bridges the MCP tools to LogFox. No business logic lives here, so tool
 * behaviour matches what the UI would show for the same data.
 */
@Singleton
class LogFoxMcpToolsDependencies @Inject constructor(
    private val getLogsSnapshotUseCase: GetLogsSnapshotUseCase,
    private val clearLogsUseCase: ClearLogsUseCase,
    private val filtersRepository: FiltersRepository,
    private val getSelectedTerminalUseCase: GetSelectedTerminalUseCase,
    private val logcatSource: LogcatSource,
) : LogFoxMcpTools.Dependencies {

    override suspend fun logsSnapshot(): List<com.f0x1d.logfox.feature.logging.api.model.LogLine> {
        val buffered = getLogsSnapshotUseCase()

        // The in-memory buffer only fills while the app's logging service runs.
        // Fall back to a live logcat dump so an AI client still gets data while
        // LogFox sits in the background.
        return buffered.ifEmpty { logcatSource.dump() }
    }

    override suspend fun bufferedCount(): Int = getLogsSnapshotUseCase().size

    override suspend fun filters() = filtersRepository.getAll()

    override suspend fun clearLogs() = clearLogsUseCase()

    override suspend fun terminalDescription(): String {
        val terminal = runCatching { getSelectedTerminalUseCase() }.getOrNull()
            ?: return "terminal=unknown"

        val supported = runCatching { terminal.isSupported() }.getOrDefault(false)
        return "terminal=${terminal.type.key} supported=$supported"
    }
}

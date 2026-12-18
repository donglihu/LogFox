package com.f0x1d.logfox.feature.mcp.server

import com.f0x1d.logfox.core.mcp.McpSchemas
import com.f0x1d.logfox.core.mcp.McpTool
import com.f0x1d.logfox.core.mcp.McpToolResult
import com.f0x1d.logfox.core.mcp.boolOrNull
import com.f0x1d.logfox.core.mcp.intOrNull
import com.f0x1d.logfox.core.mcp.stringOrNull
import com.f0x1d.logfox.feature.filters.api.model.UserFilter
import com.f0x1d.logfox.feature.filters.api.model.suits
import com.f0x1d.logfox.feature.logging.api.model.LogLevel
import com.f0x1d.logfox.feature.logging.api.model.LogLine
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Builds the MCP tool catalogue on top of the same use cases the UI uses, so an
 * AI client and the app always observe identical log data.
 */
class LogFoxMcpTools(
    private val dependencies: Dependencies,
) {

    interface Dependencies {
        suspend fun logsSnapshot(): List<LogLine>
        suspend fun bufferedCount(): Int
        suspend fun filters(): List<UserFilter>
        suspend fun clearLogs()
        suspend fun terminalDescription(): String
    }

    fun tools(): List<McpTool> = listOf(
        getLogsTool(),
        searchLogsTool(),
        listFiltersTool(),
        clearLogsTool(),
        serverInfoTool(),
    )

    private fun getLogsTool() = McpTool(
        name = "get_logs",
        title = "Get logs",
        description = "Returns the log lines LogFox currently holds in memory. " +
            "Supports filtering by level, package, tag, free text and time range, plus paging. " +
            "Set useAppFilters=true to apply the filters enabled inside the app.",
        inputSchema = McpSchemas.objectSchema {
            string("level", "Minimum level: verbose, debug, info, warning, error or fatal")
            array("levels", "Exact levels to include, overrides 'level'")
            string("packageName", "Exact package name match, for example com.example.app")
            string("tag", "Tag substring match, case insensitive")
            string("query", "Substring to look for in tag or message, case insensitive")
            integer("since", "Only logs at or after this epoch milliseconds timestamp")
            integer("until", "Only logs at or before this epoch milliseconds timestamp")
            integer("limit", "Maximum number of lines to return", minimum = 1, maximum = 2000)
            integer("offset", "Number of matching lines to skip, for paging", minimum = 0)
            string("format", "Output format: text or json", enum = listOf("text", "json"))
            boolean("useAppFilters", "Apply the filters enabled inside the app", default = false)
            boolean("reverse", "Return newest lines first", default = true)
        },
        handler = { arguments -> getLogs(arguments) },
    )

    private fun searchLogsTool() = McpTool(
        name = "search_logs",
        title = "Search logs",
        description = "Searches the in-memory log buffer with a plain text or regex pattern " +
            "and returns matching lines, optionally with surrounding context.",
        inputSchema = McpSchemas.objectSchema {
            string("pattern", "Text or regular expression to search for", required = true)
            boolean("regex", "Treat pattern as a regular expression", default = false)
            boolean("caseSensitive", "Case sensitive matching", default = false)
            integer("context", "Context lines before and after each match", minimum = 0, maximum = 20)
            integer("limit", "Maximum number of lines to return", minimum = 1, maximum = 500)
        },
        handler = { arguments -> searchLogs(arguments) },
    )

    private fun listFiltersTool() = McpTool(
        name = "list_filters",
        title = "List filters",
        description = "Lists the filters configured in LogFox, including whether each one is " +
            "enabled and which log levels it allows.",
        inputSchema = McpSchemas.objectSchema { },
        handler = { listFilters() },
    )

    private fun clearLogsTool() = McpTool(
        name = "clear_logs",
        title = "Clear logs",
        description = "Clears the in-memory log buffer. Device logcat buffers are untouched.",
        readOnly = false,
        inputSchema = McpSchemas.objectSchema { },
        handler = { clearLogs() },
    )

    private fun serverInfoTool() = McpTool(
        name = "get_server_info",
        title = "Get server info",
        description = "Returns which privileged terminal LogFox uses and how many lines are buffered.",
        inputSchema = McpSchemas.objectSchema { },
        handler = { serverInfo() },
    )

    private suspend fun getLogs(arguments: JsonObject): McpToolResult {
        var lines = dependencies.logsSnapshot().asSequence()

        if (arguments.boolOrNull("useAppFilters") == true) {
            val filters = dependencies.filters()
            if (filters.isNotEmpty()) {
                lines = lines.filter { line -> line.suits(filters) }
            }
        }

        parseLevels(arguments)?.let { levels ->
            lines = lines.filter { it.level in levels }
        }

        arguments.stringOrNull("level")?.let { rawLevel ->
            parseLevel(rawLevel)?.let { minLevel ->
                lines = lines.filter { it.level.ordinal >= minLevel.ordinal }
            }
        }

        arguments.stringOrNull("packageName")?.let { packageName ->
            lines = lines.filter { it.packageName == packageName }
        }

        arguments.stringOrNull("tag")?.let { tag ->
            lines = lines.filter { it.tag.contains(tag, ignoreCase = true) }
        }

        arguments.stringOrNull("query")?.let { query ->
            lines = lines.filter {
                it.tag.contains(query, ignoreCase = true) ||
                    it.content.contains(query, ignoreCase = true)
            }
        }

        arguments.intOrNull("since")?.let { since ->
            lines = lines.filter { it.dateAndTime >= since }
        }

        arguments.intOrNull("until")?.let { until ->
            lines = lines.filter { it.dateAndTime <= until }
        }

        val reverse = arguments.boolOrNull("reverse") ?: true
        val ordered = lines.toList().let { if (reverse) it.asReversed() else it }

        val offset = (arguments.intOrNull("offset") ?: 0).coerceAtLeast(0)
        val limit = (arguments.intOrNull("limit") ?: DEFAULT_LIMIT).coerceIn(1, MAX_LIMIT)

        val page = ordered.drop(offset).take(limit)
        val format = arguments.stringOrNull("format") ?: FORMAT_TEXT

        val payload = if (format == FORMAT_JSON) renderJson(page) else renderText(page)

        return McpToolResult.text(
            text = "total=${ordered.size} offset=$offset returned=${page.size}\n$payload",
            structured = structuredLogs(page, ordered.size, offset),
        )
    }

    private suspend fun searchLogs(arguments: JsonObject): McpToolResult {
        val pattern = arguments.stringOrNull("pattern")
            ?: return McpToolResult.error("Missing required argument: pattern")

        val regexMode = arguments.boolOrNull("regex") ?: false
        val caseSensitive = arguments.boolOrNull("caseSensitive") ?: false
        val context = (arguments.intOrNull("context") ?: 0).coerceIn(0, MAX_CONTEXT)
        val limit = (arguments.intOrNull("limit") ?: DEFAULT_LIMIT).coerceIn(1, MAX_LIMIT)

        val regex = runCatching {
            val options = if (caseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE)
            if (regexMode) Regex(pattern, options) else Regex(Regex.escape(pattern), options)
        }.getOrElse { throwable ->
            return McpToolResult.error("Invalid pattern: ${throwable.message}")
        }

        val logs = dependencies.logsSnapshot()
        val matchedIndices = logs.indices.filter { index ->
            val line = logs[index]
            regex.containsMatchIn(line.content) || regex.containsMatchIn(line.tag)
        }

        val selected = LinkedHashSet<Int>()
        matchedIndices.forEach { index ->
            for (i in (index - context)..(index + context)) {
                if (i in logs.indices) selected.add(i)
            }
        }

        val lines = selected.sorted().take(limit).map { logs[it] }

        return McpToolResult.text(
            text = "matches=${matchedIndices.size} returned=${lines.size}\n${renderText(lines)}",
            structured = structuredLogs(lines, matchedIndices.size, 0),
        )
    }

    private suspend fun listFilters(): McpToolResult {
        val filters = dependencies.filters()
        if (filters.isEmpty()) {
            return McpToolResult.text("No filters configured.")
        }

        val text = filters.joinToString("\n") { filter ->
            buildString {
                append(if (filter.including) "[+]" else "[-]")
                append(if (filter.enabled) " on  " else " off ")
                append(filter.name ?: "(unnamed)")
                append(" levels=")
                append(filter.allowedLevels.joinToString("") { it.letter }.ifEmpty { "*" })
                filter.packageName?.let { append(" pkg=$it") }
                filter.tag?.let { append(" tag=$it") }
                filter.content?.let { append(" content~$it") }
            }
        }

        return McpToolResult.text(
            text = text,
            structured = JsonObject().apply {
                add("filters", JsonArray().apply {
                    filters.forEach { filter ->
                        add(JsonObject().apply {
                            addProperty("name", filter.name ?: "")
                            addProperty("including", filter.including)
                            addProperty("enabled", filter.enabled)
                            add("levels", JsonArray().apply {
                                filter.allowedLevels.forEach { add(it.letter) }
                            })
                            filter.uid?.let { addProperty("uid", it) }
                            filter.pid?.let { addProperty("pid", it) }
                            filter.tid?.let { addProperty("tid", it) }
                            filter.packageName?.let { addProperty("packageName", it) }
                            filter.tag?.let { addProperty("tag", it) }
                            filter.content?.let { addProperty("content", it) }
                        })
                    }
                })
            },
        )
    }

    private suspend fun clearLogs(): McpToolResult {
        dependencies.clearLogs()
        return McpToolResult.text("Log buffer cleared.")
    }

    private suspend fun serverInfo(): McpToolResult {
        val buffered = dependencies.bufferedCount()
        val terminal = dependencies.terminalDescription()

        return McpToolResult.text(
            text = "$terminal bufferedLines=$buffered",
            structured = JsonObject().apply {
                addProperty("terminal", terminal)
                addProperty("bufferedLines", buffered)
            },
        )
    }

    private fun parseLevels(arguments: JsonObject): List<LogLevel>? {
        val array = arguments.get("levels")?.takeIf { it.isJsonArray }?.asJsonArray ?: return null
        if (array.size() == 0) return null

        return array.mapNotNull { element ->
            element.takeIf { it.isJsonPrimitive }?.asString?.let(::parseLevel)
        }.ifEmpty { null }
    }

    private fun parseLevel(raw: String): LogLevel? = when (raw.lowercase(Locale.ROOT)) {
        "verbose", "v" -> LogLevel.VERBOSE
        "debug", "d" -> LogLevel.DEBUG
        "info", "i" -> LogLevel.INFO
        "warning", "warn", "w" -> LogLevel.WARNING
        "error", "e" -> LogLevel.ERROR
        "fatal", "assert", "f" -> LogLevel.FATAL
        else -> null
    }

    private fun renderText(lines: List<LogLine>): String {
        if (lines.isEmpty()) return "(no matching log lines)"

        val formatter = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US)

        return lines.joinToString("\n") { line ->
            buildString {
                append(formatter.format(Date(line.dateAndTime)))
                append(' ')
                append(line.level.letter)
                append('/')
                append(line.tag)
                append('(')
                append(line.pid)
                line.packageName?.let {
                    append(' ')
                    append(it)
                }
                append("): ")
                append(line.content)
            }
        }
    }

    private fun renderJson(lines: List<LogLine>): String =
        structuredLogs(lines, lines.size, 0).toString()

    private fun structuredLogs(
        lines: List<LogLine>,
        total: Int,
        offset: Int,
    ): JsonElement = JsonObject().apply {
        addProperty("total", total)
        addProperty("offset", offset)
        addProperty("returned", lines.size)
        add("lines", JsonArray().apply {
            lines.forEach { line ->
                add(JsonObject().apply {
                    addProperty("time", line.dateAndTime)
                    addProperty("level", line.level.letter)
                    addProperty("tag", line.tag)
                    addProperty("pid", line.pid)
                    addProperty("tid", line.tid)
                    addProperty("uid", line.uid)
                    line.packageName?.let { addProperty("packageName", it) }
                    addProperty("message", line.content)
                })
            }
        })
    }

    private companion object {
        const val DEFAULT_LIMIT = 200
        const val MAX_LIMIT = 2000
        const val MAX_CONTEXT = 20
        const val FORMAT_TEXT = "text"
        const val FORMAT_JSON = "json"
    }
}

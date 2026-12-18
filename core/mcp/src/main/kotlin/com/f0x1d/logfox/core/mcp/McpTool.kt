package com.f0x1d.logfox.core.mcp

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject

/**
 * A single MCP tool exposed to a client.
 *
 * [inputSchema] must already be a JSON-Schema object, see [McpSchemas].
 */
class McpTool(
    val name: String,
    val title: String,
    val description: String,
    val inputSchema: JsonObject = McpSchemas.emptyObject(),
    /**
     * Marks tools that change device state. Clients usually keep them behind
     * an extra confirmation, our transport just reports them back in
     * `tools/list` through [annotations].
     */
    val readOnly: Boolean = true,
    val handler: suspend (JsonObject) -> McpToolResult,
) {
    fun toJson(): JsonObject = JsonObject().apply {
        addProperty("name", name)
        addProperty("title", title)
        addProperty("description", description)
        add("inputSchema", inputSchema)
        add("annotations", JsonObject().apply {
            addProperty("title", title)
            addProperty("readOnlyHint", readOnly)
            addProperty("destructiveHint", !readOnly)
            addProperty("idempotentHint", true)
            addProperty("openWorldHint", false)
        })
    }
}

/**
 * A tool invocation result. [isError] is the protocol level "the tool ran but
 * the operation failed" flag, transport stays successful in that case.
 */
class McpToolResult private constructor(
    val content: JsonArray,
    val isError: Boolean,
    val structured: JsonElement?,
) {
    fun toJson(): JsonObject = JsonObject().apply {
        add("content", content)
        addProperty("isError", isError)
        structured?.let { add("structuredContent", it) }
    }

    companion object {
        fun text(
            text: String,
            isError: Boolean = false,
            structured: JsonElement? = null,
        ): McpToolResult = McpToolResult(
            content = JsonArray().apply {
                add(JsonObject().apply {
                    addProperty("type", "text")
                    addProperty("text", text)
                })
            },
            isError = isError,
            structured = structured,
        )

        fun error(message: String): McpToolResult = text(message, isError = true)
    }
}

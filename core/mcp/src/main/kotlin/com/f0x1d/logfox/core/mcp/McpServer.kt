package com.f0x1d.logfox.core.mcp

import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.util.logging.Level
import java.util.logging.Logger

/**
 * Transport-independent MCP server core.
 *
 * Owns `initialize`, `tools/list`, `tools/call` and `ping`. Every transport
 * (HTTP, stdio, ...) only has to move [String] payloads in and out, which keeps
 * the wire format logic in one place and unit testable.
 */
class McpServer(
    private val serverName: String,
    private val serverVersion: String,
    private val instructions: String? = null,
    private val toolsProvider: () -> List<McpTool>,
    private val gson: Gson = Gson(),
) {

    private val logger = Logger.getLogger("McpServer")

    @Volatile
    var initialized: Boolean = false
        private set

    /**
     * Handles one JSON-RPC payload. Returns the serialized response, or `null`
     * for purely notifying payloads that must not be answered.
     */
    suspend fun handle(payload: String): String? = runCatching {
        val parsed = JsonParser.parseString(payload)
        when {
            parsed.isJsonArray -> parsed.asJsonArray
                .mapNotNull { handleSingle(it) }
                .takeIf { it.isNotEmpty() }
                ?.let { responses -> gson.toJson(JsonArray().apply { responses.forEach { add(it) } }) }

            parsed.isJsonObject -> handleSingle(parsed)?.let { gson.toJson(it) }

            else -> gson.toJson(errorResponse(null, McpProtocol.ERROR_INVALID_REQUEST, "Payload is not an object or array"))
        }
    }.getOrElse { throwable ->
        logger.log(Level.WARNING, "Failed to handle MCP payload", throwable)
        gson.toJson(errorResponse(null, McpProtocol.ERROR_PARSE, "Parse error: ${throwable.message}"))
    }

    private suspend fun handleSingle(element: JsonElement): JsonObject? {
        if (!element.isJsonObject) {
            return errorResponse(null, McpProtocol.ERROR_INVALID_REQUEST, "Request is not an object")
        }

        val request = element.asJsonObject
        val id = request.get("id")?.takeUnless { it.isJsonNull }
        val method = request.stringOrNull("method")

        if (request.stringOrNull("jsonrpc") != McpProtocol.JSON_RPC_VERSION) {
            return errorResponse(id, McpProtocol.ERROR_INVALID_REQUEST, "Unsupported jsonrpc version")
        }

        // Notification: no id, no response, but side effects still happen.
        if (id == null) {
            method?.let { name ->
                runCatching { dispatch(name, paramsOf(request)) }
                    .onFailure { logger.log(Level.FINE, "Notification event failed: $name", it) }
            }
            return null
        }

        if (method == null) {
            return errorResponse(id, McpProtocol.ERROR_INVALID_REQUEST, "Missing method")
        }

        return runCatching {
            successResponse(id, dispatch(method, paramsOf(request)))
        }.getOrElse { throwable ->
            logger.log(Level.WARNING, "MCP method failed: $method", throwable)
            if (throwable is McpException) {
                errorResponse(id, throwable.code, throwable.text)
            } else {
                errorResponse(id, McpProtocol.ERROR_INTERNAL, throwable.message ?: "Internal error")
            }
        }
    }

    private suspend fun dispatch(method: String, params: JsonObject): JsonElement = when (method) {
        McpProtocol.Methods.INITIALIZE -> initialize(params)
        McpProtocol.Methods.PING -> JsonObject()
        McpProtocol.Methods.TOOLS_LIST -> toolsList()
        McpProtocol.Methods.TOOLS_CALL -> toolsCall(params)
        McpProtocol.Methods.RESOURCES_LIST -> JsonObject().apply { add("resources", JsonArray()) }
        McpProtocol.Methods.PROMPTS_LIST -> JsonObject().apply { add("prompts", JsonArray()) }
        McpProtocol.Methods.LOGGING_SET_LEVEL -> JsonObject()
        else -> throw McpException(McpProtocol.ERROR_METHOD_NOT_FOUND, "Method not found: $method")
    }

    private fun initialize(params: JsonObject): JsonElement {
        initialized = true

        // Echo the client version only when we actually implement it, otherwise
        // fall back to our own so the client can downgrade explicitly.
        val requestedVersion = params.stringOrNull("protocolVersion")
            ?.takeIf { it in McpProtocol.SUPPORTED_VERSION_LIST }

        return JsonObject().apply {
            addProperty("protocolVersion", requestedVersion ?: McpProtocol.VERSION)
            add("capabilities", JsonObject().apply {
                add("tools", JsonObject().apply { addProperty("listChanged", false) })
                add("resources", JsonObject())
                add("prompts", JsonObject())
            })
            add("serverInfo", JsonObject().apply {
                addProperty("name", serverName)
                addProperty("version", serverVersion)
            })
            instructions?.let { addProperty("instructions", it) }
        }
    }

    private fun toolsList(): JsonElement = JsonObject().apply {
        add("tools", JsonArray().apply {
            toolsProvider().forEach { tool -> add(tool.toJson()) }
        })
    }

    private suspend fun toolsCall(params: JsonObject): JsonElement {
        val name = params.stringOrNull("name")

        if (name.isNullOrBlank()) {
            throw McpException(McpProtocol.ERROR_INVALID_PARAMS, "Missing tool name")
        }

        val tool = toolsProvider().firstOrNull { it.name == name }
            ?: throw McpException(McpProtocol.ERROR_INVALID_PARAMS, "Unknown tool: $name")

        val arguments = params.objectOrNull("arguments") ?: JsonObject()

        val result = runCatching { tool.handler(arguments) }
            .getOrElse { throwable ->
                logger.log(Level.WARNING, "Tool threw: $name", throwable)
                McpToolResult.error(
                    "Tool $name failed: ${throwable::class.simpleName}: ${throwable.message}",
                )
            }

        return result.toJson()
    }

    private fun paramsOf(request: JsonObject): JsonObject = request.objectOrNull("params") ?: JsonObject()

    private fun successResponse(id: JsonElement, result: JsonElement): JsonObject = JsonObject().apply {
        addProperty("jsonrpc", McpProtocol.JSON_RPC_VERSION)
        add("id", id)
        add("result", result)
    }

    private fun errorResponse(id: JsonElement?, code: Int, message: String): JsonObject = JsonObject().apply {
        addProperty("jsonrpc", McpProtocol.JSON_RPC_VERSION)
        if (id == null) {
            add("id", com.google.gson.JsonNull.INSTANCE)
        } else {
            add("id", id)
        }
        add("error", JsonObject().apply {
            addProperty("code", code)
            addProperty("message", message)
        })
    }
}

class McpException(val code: Int, val text: String) : Exception(text)

internal fun JsonObject.stringOrNull(name: String): String? =
    get(name)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString

internal fun JsonObject.objectOrNull(name: String): JsonObject? =
    get(name)?.takeIf { it.isJsonObject }?.asJsonObject

internal fun JsonObject.intOrNull(name: String): Int? =
    get(name)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asInt

internal fun JsonObject.boolOrNull(name: String): Boolean? =
    get(name)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean }?.asBoolean

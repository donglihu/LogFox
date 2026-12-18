package com.f0x1d.logfox.core.mcp

/**
 * Protocol constants of the Model Context Protocol revision we implement.
 *
 * @see <a href="https://modelcontextprotocol.io/specification">MCP specification</a>
 */
object McpProtocol {
    const val VERSION = "2025-06-18"

    val SUPPORTED_VERSION_LIST = listOf("2024-11-05", "2025-03-26", "2025-06-18")

    const val JSON_RPC_VERSION = "2.0"

    // JSON-RPC error codes
    const val ERROR_PARSE = -32700
    const val ERROR_INVALID_REQUEST = -32600
    const val ERROR_METHOD_NOT_FOUND = -32601
    const val ERROR_INVALID_PARAMS = -32602
    const val ERROR_INTERNAL = -32603

    // MCP specific error codes
    const val ERROR_RESOURCE_NOT_FOUND = -32002

    object Methods {
        const val INITIALIZE = "initialize"
        const val PING = "ping"
        const val TOOLS_LIST = "tools/list"
        const val TOOLS_CALL = "tools/call"
        const val RESOURCES_LIST = "resources/list"
        const val RESOURCES_READ = "resources/read"
        const val PROMPTS_LIST = "prompts/list"
        const val LOGGING_SET_LEVEL = "logging/setLevel"
    }
}

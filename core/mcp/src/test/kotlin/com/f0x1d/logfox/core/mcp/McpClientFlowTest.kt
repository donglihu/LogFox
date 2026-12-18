package com.f0x1d.logfox.core.mcp

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Simulates the exact call sequence an MCP client performs: initialize, then
 * notifications/initialized, then tools/list, then tools/call.
 */
class McpClientFlowTest {

    private fun server() = McpServer(
        serverName = "logfox",
        serverVersion = McpProtocol.VERSION,
        instructions = "logs",
        toolsProvider = {
            listOf(
                McpTool(
                    name = "get_logs",
                    title = "Get logs",
                    description = "returns logs",
                    inputSchema = McpSchemas.objectSchema {
                        integer("limit", "max lines", minimum = 1)
                    },
                    handler = { args ->
                        val limit = args.get("limit")?.asInt ?: 10
                        McpToolResult.text("returned=${minOf(limit, 3)}")
                    },
                ),
            )
        },
    )

    private fun parse(response: String?): JsonObject =
        JsonParser.parseString(response!!).asJsonObject

    @Test
    fun `full client handshake sequence succeeds`() = runBlocking {
        val server = server()

        // 1. initialize
        val init = parse(
            server.handle(
                """{"jsonrpc":"2.0","id":0,"method":"initialize","params":{"protocolVersion":"2025-06-18","capabilities":{},"clientInfo":{"name":"test","version":"1"}}}""",
            ),
        )
        val initResult = init.getAsJsonObject("result")
        assertEquals(McpProtocol.VERSION, initResult.get("protocolVersion").asString)
        assertTrue(initResult.getAsJsonObject("capabilities").has("tools"))
        assertTrue(initResult.getAsJsonObject("serverInfo").get("name").asString == "logfox")

        // 2. initialized notification must not produce a body
        assertEquals(null, server.handle("""{"jsonrpc":"2.0","method":"notifications/initialized"}"""))

        // 3. tools/list
        val list = parse(server.handle("""{"jsonrpc":"2.0","id":1,"method":"tools/list"}"""))
        val tools = list.getAsJsonObject("result").getAsJsonArray("tools")
        assertEquals(1, tools.size())
        assertEquals("get_logs", tools[0].asJsonObject.get("name").asString)

        // 4. tools/call
        val call = parse(
            server.handle(
                """{"jsonrpc":"2.0","id":2,"method":"tools/call","params":{"name":"get_logs","arguments":{"limit":2}}}""",
            ),
        )
        val content = call.getAsJsonObject("result").getAsJsonArray("content")
        assertEquals("returned=2", content[0].asJsonObject.get("text").asString)
    }

    @Test
    fun `tool annotations mark read only tools`() {
        val tool = McpTool(
            name = "clear_logs",
            title = "Clear",
            description = "clears",
            readOnly = false,
            handler = { McpToolResult.text("ok") },
        )

        val annotations = tool.toJson().getAsJsonObject("annotations")
        assertEquals(false, annotations.get("readOnlyHint").asBoolean)
        assertEquals(true, annotations.get("destructiveHint").asBoolean)
    }

    @Test
    fun `empty tool list is valid`() = runBlocking {
        val empty = McpServer(
            serverName = "x",
            serverVersion = "1",
            toolsProvider = { emptyList() },
        )
        val list = parse(empty.handle("""{"jsonrpc":"2.0","id":1,"method":"tools/list"}"""))
        assertEquals(0, list.getAsJsonObject("result").getAsJsonArray("tools").size())
    }
}

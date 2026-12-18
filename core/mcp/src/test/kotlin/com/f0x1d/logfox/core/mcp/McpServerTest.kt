package com.f0x1d.logfox.core.mcp

import com.google.gson.JsonObject
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class McpServerTest {

    private fun server(
        tools: List<McpTool> = listOf(sampleTool()),
        instructions: String? = "test instructions",
    ) = McpServer(
        serverName = "logfox-test",
        serverVersion = "1.0.0",
        instructions = instructions,
        toolsProvider = { tools },
    )

    private fun sampleTool(result: String = "ok") = McpTool(
        name = "echo",
        title = "Echo",
        description = "Echoes the message back",
        inputSchema = McpSchemas.objectSchema {
            string("message", "Message to echo", required = true)
        },
        handler = { arguments ->
            McpToolResult.text(arguments.get("message").asString + ":" + result)
        },
    )

    @Test
    fun `initialize returns server info and negotiated version`() = runBlocking {
        val response = server().handle(
            """{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-03-26","capabilities":{}}}""",
        )

        assertNotNull(response)
        val json = com.google.gson.JsonParser.parseString(response!!).asJsonObject
        assertEquals("2025-03-26", json.getAsJsonObject("result").get("protocolVersion").asString)
        assertEquals(
            "logfox-test",
            json.getAsJsonObject("result").getAsJsonObject("serverInfo").get("name").asString,
        )
    }

    @Test
    fun `initialize without version falls back to current protocol`() = runBlocking {
        val response = server().handle("""{"jsonrpc":"2.0","id":1,"method":"initialize","params":{}}""")
        val json = com.google.gson.JsonParser.parseString(response!!).asJsonObject

        assertEquals(
            McpProtocol.VERSION,
            json.getAsJsonObject("result").get("protocolVersion").asString,
        )
    }

    @Test
    fun `tools list advertises registered tools with schema`() = runBlocking {
        val response = server().handle("""{"jsonrpc":"2.0","id":2,"method":"tools/list"}""")
        val json = com.google.gson.JsonParser.parseString(response!!).asJsonObject
        val tools = json.getAsJsonObject("result").getAsJsonArray("tools")

        assertEquals(1, tools.size())
        val tool = tools[0].asJsonObject
        assertEquals("echo", tool.get("name").asString)
        assertTrue(tool.getAsJsonObject("inputSchema").getAsJsonObject("properties").has("message"))
    }

    @Test
    fun `tools call dispatches to handler`() = runBlocking {
        val response = server().handle(
            """{"jsonrpc":"2.0","id":3,"method":"tools/call","params":{"name":"echo","arguments":{"message":"hi"}}}""",
        )
        val json = com.google.gson.JsonParser.parseString(response!!).asJsonObject
        val result = json.getAsJsonObject("result")

        assertEquals(false, result.get("isError").asBoolean)
        assertEquals(
            "hi:ok",
            result.getAsJsonArray("content")[0].asJsonObject.get("text").asString,
        )
    }

    @Test
    fun `unknown tool returns invalid params error`() = runBlocking {
        val response = server().handle(
            """{"jsonrpc":"2.0","id":4,"method":"tools/call","params":{"name":"nope","arguments":{}}}""",
        )
        val json = com.google.gson.JsonParser.parseString(response!!).asJsonObject

        assertEquals(
            McpProtocol.ERROR_INVALID_PARAMS,
            json.getAsJsonObject("error").get("code").asInt,
        )
    }

    @Test
    fun `throwing handler becomes tool level error not transport error`() = runBlocking {
        val throwing = McpTool(
            name = "boom",
            title = "Boom",
            description = "throws",
            handler = { error("kaboom") },
        )

        val response = server(tools = listOf(throwing)).handle(
            """{"jsonrpc":"2.0","id":5,"method":"tools/call","params":{"name":"boom","arguments":{}}}""",
        )
        val json = com.google.gson.JsonParser.parseString(response!!).asJsonObject
        val result = json.getAsJsonObject("result")

        assertEquals(true, result.get("isError").asBoolean)
        assertTrue(
            result.getAsJsonArray("content")[0].asJsonObject.get("text").asString.contains("kaboom"),
        )
    }

    @Test
    fun `notification produces no response`() = runBlocking {
        val response = server().handle("""{"jsonrpc":"2.0","method":"notifications/initialized"}""")
        assertNull(response)
    }

    @Test
    fun `unknown method returns method not found`() = runBlocking {
        val response = server().handle("""{"jsonrpc":"2.0","id":6,"method":"does/not/exist"}""")
        val json = com.google.gson.JsonParser.parseString(response!!).asJsonObject

        assertEquals(
            McpProtocol.ERROR_METHOD_NOT_FOUND,
            json.getAsJsonObject("error").get("code").asInt,
        )
    }

    @Test
    fun `batch payload returns array of responses`() = runBlocking {
        val response = server().handle(
            """[{"jsonrpc":"2.0","id":7,"method":"ping"},{"jsonrpc":"2.0","id":8,"method":"tools/list"}]""",
        )
        val json = com.google.gson.JsonParser.parseString(response!!).asJsonArray

        assertEquals(2, json.size())
    }

    @Test
    fun `malformed json returns parse error`() = runBlocking {
        val response = server().handle("{not json")
        val json = com.google.gson.JsonParser.parseString(response!!).asJsonObject

        assertEquals(
            McpProtocol.ERROR_PARSE,
            json.getAsJsonObject("error").get("code").asInt,
        )
    }

    @Test
    fun `ping returns empty result object`() = runBlocking {
        val response = server().handle("""{"jsonrpc":"2.0","id":9,"method":"ping"}""")
        val json = com.google.gson.JsonParser.parseString(response!!).asJsonObject

        assertTrue(json.getAsJsonObject("result").entrySet().isEmpty())
    }

    @Test
    fun `schema builder marks required fields`() {
        val schema: JsonObject = McpSchemas.objectSchema {
            string("a", "first", required = true)
            integer("b", "second", minimum = 1, maximum = 5, default = 3)
            array("c", "third")
        }

        assertEquals(1, schema.getAsJsonArray("required").size())
        assertEquals("a", schema.getAsJsonArray("required")[0].asString)
        assertEquals(3, schema.getAsJsonObject("properties").getAsJsonObject("b").get("default").asInt)
    }
}

package com.f0x1d.logfox.core.mcp

import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * End-to-end checks for [HttpParser], [HttpResponse] and a real socket round trip
 * through [HttpConnection], using the JVM's own [HttpURLConnection] as client so
 * the parser is validated against an independent implementation.
 */
class McpHttpTest {

    @Test
    fun `parser reads method target headers and body`() {
        val raw = "POST /mcp HTTP/1.1\r\nHost: localhost\r\nContent-Length: 2\r\n\r\n{}"
        val request = HttpParser.read(raw.toByteArray().inputStream())

        assertEquals("POST", request!!.method)
        assertEquals("/mcp", request.path)
        assertEquals("2", request.header("content-length"))
        assertEquals("{}", request.bodyAsText())
    }

    @Test
    fun `parser handles query strings`() {
        val target = "/mcp?token=" + "abc" + "&other=1"
        val request = HttpParser.read(
            ("GET " + target + " HTTP/1.1\r\nHost: x\r\n\r\n").toByteArray().inputStream(),
        )

        assertEquals("/mcp", request!!.path)
        assertEquals("abc", request.query["token"])
        assertEquals("1", request.query["other"])
    }

    @Test
    fun `response serializes content length`() {
        val response = HttpResponse.json("""{"ok":true}""")
        val text = response.toBytes().toString(Charsets.ISO_8859_1)

        assertTrue(text.startsWith("HTTP/1.1 200 OK"))
        assertTrue(text.contains("Content-Length: 11"))
        assertTrue(text.contains("application/json"))
    }

    @Test
    fun `real socket round trip serves json`() {
        val server = java.net.ServerSocket(0)
        val port = server.localPort

        val thread = Thread {
            val socket = server.accept()
            HttpConnection(socket) { request ->
                HttpResponse.json(
                    com.google.gson.JsonObject().apply {
                        addProperty("echo", request.bodyAsText())
                    }.toString(),
                )
            }.serve()
        }.apply { isDaemon = true }

        thread.start()

        val connection = URL("http://127.0.0.1:$port/mcp").openConnection() as HttpURLConnection
        connection.requestMethod = "POST"
        connection.doOutput = true
        connection.setRequestProperty("Content-Type", "application/json")
        connection.outputStream.use { it.write("""{"jsonrpc":"2.0","id":1,"method":"ping"}""".toByteArray()) }

        assertEquals(200, connection.responseCode)
        val body = connection.inputStream.readBytes().toString(Charsets.UTF_8)
        val json = JsonParser.parseString(body).asJsonObject

        assertTrue(json.get("echo").asString.contains("ping"))

        connection.disconnect()
        server.close()
    }

    @Test
    fun `real socket handles missing content length`() {
        val server = java.net.ServerSocket(0)
        val port = server.localPort

        Thread {
            HttpConnection(server.accept()) { HttpResponse.json("""{"ok":true}""") }.serve()
        }.apply { isDaemon = true }.start()

        val connection = URL("http://127.0.0.1:$port/mcp").openConnection() as HttpURLConnection
        connection.requestMethod = "GET"

        assertEquals(200, connection.responseCode)
        assertEquals("""{"ok":true}""", connection.inputStream.readBytes().toString(Charsets.UTF_8))

        connection.disconnect()
        server.close()
    }

    private fun ByteArray.inputStream(): InputStream = java.io.ByteArrayInputStream(this)
}

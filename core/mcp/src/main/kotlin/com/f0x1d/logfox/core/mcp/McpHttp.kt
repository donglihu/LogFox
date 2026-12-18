package com.f0x1d.logfox.core.mcp

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.Socket
import java.nio.charset.StandardCharsets

/**
 * Minimal HTTP/1.1 request/response pair.
 *
 * We deliberately avoid a full HTTP server dependency: the MCP endpoint needs a
 * tiny subset (POST with a JSON body, plus GET for health checks) and keeping it
 * hand rolled means no extra artifacts, no reflection, no Android-only APIs.
 */
class HttpRequest(
    val method: String,
    val target: String,
    val headers: Map<String, String>,
    val body: ByteArray,
) {
    val path: String get() = target.substringBefore('?')

    val query: Map<String, String> by lazy {
        target.substringAfter('?', "")
            .split('&')
            .filter { it.isNotBlank() }
            .associate { pair ->
                val key = pair.substringBefore('=')
                val value = pair.substringAfter('=', "")
                decode(key) to decode(value)
            }
    }

    fun header(name: String): String? = headers.entries
        .firstOrNull { it.key.equals(name, ignoreCase = true) }
        ?.value

    fun bodyAsText(): String = body.toString(StandardCharsets.UTF_8)

    private fun decode(value: String): String = java.net.URLDecoder.decode(value, "UTF-8")
}

class HttpResponse(
    val status: Int,
    val reason: String,
    val headers: Map<String, String> = emptyMap(),
    val body: ByteArray = ByteArray(0),
) {
    fun toBytes(): ByteArray {
        val head = buildString {
            append("HTTP/1.1 $status $reason\r\n")
            headers.forEach { (key, value) -> append("$key: $value\r\n") }
            append("Content-Length: ${body.size}\r\n")
            append("Connection: keep-alive\r\n")
            append("\r\n")
        }.toByteArray(StandardCharsets.ISO_8859_1)

        return head + body
    }

    companion object {
        fun json(json: String, status: Int = 200): HttpResponse = HttpResponse(
            status = status,
            reason = reasonOf(status),
            headers = mapOf("Content-Type" to "application/json; charset=utf-8"),
            body = json.toByteArray(StandardCharsets.UTF_8),
        )

        fun text(
            text: String,
            status: Int = 200,
            contentType: String = "text/plain; charset=utf-8",
        ): HttpResponse = HttpResponse(
            status = status,
            reason = reasonOf(status),
            headers = mapOf("Content-Type" to contentType),
            body = text.toByteArray(StandardCharsets.UTF_8),
        )

        fun empty(status: Int): HttpResponse = HttpResponse(status, reasonOf(status))

        fun reasonOf(status: Int): String = when (status) {
            200 -> "OK"
            202 -> "Accepted"
            204 -> "No Content"
            400 -> "Bad Request"
            401 -> "Unauthorized"
            403 -> "Forbidden"
            404 -> "Not Found"
            405 -> "Method Not Allowed"
            413 -> "Payload Too Large"
            500 -> "Internal Server Error"
            else -> "Unknown"
        }
    }
}

/**
 * Blocking HTTP/1.1 reader. Reads exactly one request per call and never blocks
 * on keep-alive idle connections longer than the socket timeout.
 */
object HttpParser {

    private const val MAX_HEADER_BYTES = 16 * 1024
    private const val MAX_BODY_BYTES = 8 * 1024 * 1024

    @Throws(IOException::class)
    fun read(input: InputStream): HttpRequest? {
        val headerBytes = readUntilDoubleCrlf(input) ?: return null
        val headerText = headerBytes.toString(StandardCharsets.ISO_8859_1)
        val lines = headerText.split("\r\n").filter { it.isNotEmpty() }

        if (lines.isEmpty()) return null

        val requestLine = lines.first().split(' ')
        if (requestLine.size < 2) throw IOException("Malformed request line")

        val headers = lines.drop(1)
            .mapNotNull { line ->
                val index = line.indexOf(':')
                if (index <= 0) return@mapNotNull null
                line.substring(0, index).trim() to line.substring(index + 1).trim()
            }
            .toMap()

        val contentLength = headers.entries
            .firstOrNull { it.key.equals("Content-Length", ignoreCase = true) }
            ?.value
            ?.trim()
            ?.toIntOrNull()
            ?: 0

        if (contentLength > MAX_BODY_BYTES) throw IOException("Body too large: $contentLength")

        val body = if (contentLength > 0) readExactly(input, contentLength) else ByteArray(0)

        return HttpRequest(
            method = requestLine[0].uppercase(),
            target = requestLine[1],
            headers = headers,
            body = body,
        )
    }

    private fun readUntilDoubleCrlf(input: InputStream): ByteArray? {
        val buffer = ByteArrayOutputStream()
        var state = 0
        while (true) {
            val byte = input.read()
            if (byte == -1) return buffer.takeIf { it.size() > 0 }?.toByteArray()
            buffer.write(byte)

            state = when {
                byte == '\r'.code && (state == 0 || state == 2) -> state + 1
                byte == '\n'.code && (state == 1 || state == 3) -> state + 1
                else -> if (byte == '\r'.code) 1 else 0
            }

            if (state == 4) {
                val bytes = buffer.toByteArray()
                return bytes.copyOfRange(0, bytes.size - 4)
            }

            if (buffer.size() > MAX_HEADER_BYTES) throw IOException("Headers too large")
        }
    }

    private fun readExactly(input: InputStream, count: Int): ByteArray {
        val data = ByteArray(count)
        var offset = 0
        while (offset < count) {
            val read = input.read(data, offset, count - offset)
            if (read == -1) throw IOException("Unexpected end of stream")
            offset += read
        }
        return data
    }
}

/**
 * Blocking HTTP server loop bound to a [Socket]. One connection is served at a
 * time per thread, the caller decides how many threads it wants.
 */
class HttpConnection(
    private val socket: Socket,
    private val handler: (HttpRequest) -> HttpResponse,
) {
    @Throws(IOException::class)
    fun serve() {
        socket.use {
            it.soTimeout = SOCKET_TIMEOUT_MS
            val input = BufferedInputStream(it.getInputStream())
            val output: OutputStream = it.getOutputStream()

            while (!it.isClosed) {
                val request = runCatching { HttpParser.read(input) }
                    .getOrElse { return }

                if (request == null) return

                val response = runCatching { handler(request) }
                    .getOrElse { throwable ->
                        HttpResponse.text(
                            text = "Internal error: ${throwable.message}",
                            status = 500,
                        )
                    }

                output.write(response.toBytes())
                output.flush()

                if (request.header("Connection")?.equals("close", ignoreCase = true) == true) {
                    return
                }
            }
        }
    }

    private companion object {
        const val SOCKET_TIMEOUT_MS = 60_000
    }
}

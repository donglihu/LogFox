package com.f0x1d.logfox.feature.mcp.server

import com.f0x1d.logfox.core.mcp.HttpConnection
import com.f0x1d.logfox.core.mcp.HttpRequest
import com.f0x1d.logfox.core.mcp.HttpResponse
import com.f0x1d.logfox.core.mcp.McpProtocol
import com.f0x1d.logfox.core.mcp.McpServer
import kotlinx.coroutines.runBlocking
import timber.log.Timber
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * Blocking HTTP transport for [McpServer].
 *
 * Implements the "streamable HTTP" MCP transport shape: one POST endpoint that
 * accepts JSON-RPC payloads and answers synchronously. GET on the same path
 * returns a small status document so clients and users can verify the endpoint
 * before wiring it into an AI client.
 */
class McpEndpoint(
    private val config: McpServerConfig,
    private val server: McpServer,
) {

    private val authorizer = McpRequestAuthorizer(config.token)

    private val running = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null

    // Recreated on every start(), otherwise a stop/start cycle would hand work
    // to a pool that was already shut down.
    private var workers: ExecutorService? = null

    val isRunning: Boolean get() = running.get()

    val endpointPath: String get() = PATH_MCP

    fun start(): Boolean {
        if (running.get()) return true

        val socket = runCatching {
            ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(config.host, config.port))
            }
        }.getOrElse { throwable ->
            Timber.e(throwable, "Unable to bind %s:%d", config.host, config.port)
            return false
        }

        workers = Executors.newFixedThreadPool(WORKER_COUNT) { runnable ->
            Thread(runnable, "logfox-mcp-worker").apply { isDaemon = true }
        }

        serverSocket = socket
        running.set(true)
        Timber.d("MCP endpoint listening on %s:%d%s", config.host, config.port, PATH_MCP)

        acceptThread = thread(name = "logfox-mcp-accept", isDaemon = true) {
            while (running.get()) {
                val client = runCatching { socket.accept() }
                    .getOrElse { throwable ->
                        if (running.get()) Timber.w(throwable, "Accept failed")
                        break
                    }

                val pool = workers
                runCatching {
                    pool?.execute { handle(client) } ?: client.closeQuietly()
                }.onFailure {
                    client.closeQuietly()
                }
            }
        }

        return true
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) return

        runCatching { serverSocket?.close() }
        serverSocket = null

        runCatching { acceptThread?.join(1_000) }
        acceptThread = null

        workers?.shutdownNow()
        workers = null
    }

    private fun handle(client: Socket) {
        runCatching { HttpConnection(client) { request -> route(request) }.serve() }
            .onFailure { throwable ->
                Timber.d(throwable, "MCP connection closed")
                client.closeQuietly()
            }
    }

    private fun route(request: HttpRequest): HttpResponse {
        val token = request.header("Authorization")

        // Preflight is answered without auth so browser based clients work.
        if (request.method == "OPTIONS") {
            return HttpResponse(
                status = 204,
                reason = "No Content",
                headers = cacheHeaders(),
            )
        }

        if (request.path != PATH_MCP) {
            return authorizer.notFound()
        }

        if (!authorizer.isAuthorized(token)) {
            return authorizer.unauthorized()
        }

        return when (request.method) {
            "GET" -> HttpResponse.json(statusDocument())
            "POST" -> handleRpc(request)
            else -> HttpResponse.text(
                text = """{"error":"method not allowed"}""",
                status = 405,
                contentType = "application/json; charset=utf-8",
            )
        }
    }

    private fun handleRpc(request: HttpRequest): HttpResponse {
        val body = request.bodyAsText()
        if (body.isBlank()) {
            return HttpResponse.text(
                text = """{"jsonrpc":"2.0","id":null,"error":{"code":${McpProtocol.ERROR_PARSE},"message":"Empty body"}}""",
                status = 400,
                contentType = "application/json; charset=utf-8",
            )
        }

        val response = runBlocking { server.handle(body) }

        // Notifications and client responses get an empty 202 per spec.
        if (response == null) {
            return HttpResponse.empty(202)
        }

        return HttpResponse.json(response)
    }

    private fun statusDocument(): String = buildString {
        append("""{"name":"logfox-mcp","protocolVersion":"${McpProtocol.VERSION}","""")
        append(""""endpoint":"$PATH_MCP","running":$isRunning,""")
        append(""""initialized":${server.initialized}}""")
    }

    private fun cacheHeaders(): Map<String, String> = mapOf(
        "Access-Control-Allow-Origin" to "*",
        "Access-Control-Allow-Headers" to "Authorization, Content-Type, Mcp-Session-Id",
        "Access-Control-Allow-Methods" to "GET, POST, OPTIONS",
    )

    private fun Socket.closeQuietly() = runCatching { close() }

    companion object {
        const val PATH_MCP = "/mcp"

        private const val WORKER_COUNT = 4
    }
}

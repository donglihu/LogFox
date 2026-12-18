package com.f0x1d.logfox.feature.mcp.server

import com.f0x1d.logfox.core.mcp.HttpResponse
import java.security.MessageDigest

/**
 * Token and origin checks for the embedded endpoint.
 *
 * The endpoint is reachable from the local network, so a token is mandatory and
 * compared in constant time. Requests without a matching token never reach the
 * MCP core.
 */
internal class McpRequestAuthorizer(
    private val token: String,
) {

    fun isAuthorized(headerToken: String?): Boolean {
        if (token.isEmpty() || headerToken.isNullOrEmpty()) return false
        return MessageDigest.isEqual(
            token.toByteArray(Charsets.UTF_8),
            headerToken.trim().removePrefix("Bearer ").toByteArray(Charsets.UTF_8),
        )
    }

    fun unauthorized(): HttpResponse = HttpResponse.text(
        text = """{"error":"unauthorized","hint":"send Authorization: Bearer <token>"}""",
        status = 401,
        contentType = JSON,
    )

    fun notFound(): HttpResponse = HttpResponse.text(
        text = """{"error":"not found"}""",
        status = 404,
        contentType = JSON,
    )

    private companion object {
        const val JSON = "application/json; charset=utf-8"
    }
}

/**
 * Generates the persistent token used by [McpEndpoint]. Not meant to be
 * cryptographic grade, it only has to be unguessable on a LAN.
 */
internal object McpTokenFactory {

    fun newToken(length: Int = 32): String {
        val alphabet = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
        val random = java.security.SecureRandom()
        return buildString {
            repeat(length) {
                append(alphabet[random.nextInt(alphabet.length)])
            }
        }
    }
}

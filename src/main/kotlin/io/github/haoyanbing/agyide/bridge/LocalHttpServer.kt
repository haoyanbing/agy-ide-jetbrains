package io.github.haoyanbing.agyide.bridge

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import io.github.haoyanbing.agyide.model.HealthResponse
import io.github.haoyanbing.agyide.model.SelectionResponse
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.concurrent.Executors

class LocalHttpServer(
    private val authToken: String,
    private val healthProvider: () -> HealthResponse,
    private val selectionProvider: (projectBasePath: String?) -> SelectionResponse,
) {
    private val gson: Gson = GsonBuilder().disableHtmlEscaping().serializeNulls().create()
    private val tokenBytes: ByteArray = authToken.toByteArray(StandardCharsets.UTF_8)

    @Volatile
    private var server: HttpServer? = null

    val port: Int
        get() = server?.address?.port ?: -1

    val isRunning: Boolean
        get() = server != null

    @Synchronized
    fun start(): Int {
        server?.let { return it.address.port }

        val address = InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0)
        val httpServer = HttpServer.create(address, 0)
        httpServer.executor = Executors.newCachedThreadPool { runnable ->
            Thread(runnable, "agy-ide-http").apply { isDaemon = true }
        }

        httpServer.createContext("/health") { exchange ->
            handleRequest(exchange) {
                writeJson(exchange, 200, healthProvider())
            }
        }

        httpServer.createContext("/selection") { exchange ->
            handleRequest(exchange) {
                val projectParam = parseQueryParam(exchange.requestURI.rawQuery, "project")
                writeJson(exchange, 200, selectionProvider(projectParam))
            }
        }

        httpServer.start()
        server = httpServer
        return httpServer.address.port
    }

    @Synchronized
    fun stop() {
        server?.stop(0)
        server = null
    }

    private fun handleRequest(exchange: HttpExchange, handler: () -> Unit) {
        try {
            if (!"GET".equals(exchange.requestMethod, ignoreCase = true)) {
                writeJson(exchange, 405, mapOf("error" to "method_not_allowed"))
                return
            }
            if (!isAuthorized(exchange)) {
                writeJson(exchange, 401, mapOf("error" to "unauthorized"))
                return
            }
            handler()
        } catch (e: Exception) {
            writeJson(exchange, 500, mapOf("error" to (e.message ?: "internal_error")))
        } finally {
            exchange.close()
        }
    }

    private fun isAuthorized(exchange: HttpExchange): Boolean {
        val header = exchange.requestHeaders.getFirst("X-Auth-Token") ?: return false
        return MessageDigest.isEqual(header.toByteArray(StandardCharsets.UTF_8), tokenBytes)
    }

    private fun writeJson(exchange: HttpExchange, statusCode: Int, payload: Any) {
        val bytes = gson.toJson(payload).toByteArray(StandardCharsets.UTF_8)
        exchange.responseHeaders.set("Content-Type", "application/json; charset=utf-8")
        exchange.responseHeaders.set("Cache-Control", "no-store")
        exchange.sendResponseHeaders(statusCode, bytes.size.toLong())
        exchange.responseBody.use { it.write(bytes) }
    }

    companion object {
        fun parseQueryParam(rawQuery: String?, key: String): String? {
            if (rawQuery.isNullOrBlank()) return null
            for (pair in rawQuery.split('&')) {
                val idx = pair.indexOf('=')
                if (idx <= 0) continue
                val k = URLDecoder.decode(pair.substring(0, idx), StandardCharsets.UTF_8)
                if (k == key) {
                    return URLDecoder.decode(pair.substring(idx + 1), StandardCharsets.UTF_8)
                }
            }
            return null
        }
    }
}

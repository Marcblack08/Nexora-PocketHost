package com.nexora.pockethost

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.net.BindException
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Read-only static HTTP server. Default is IPv4 loopback; an authorized LAN
 * session may select a single private IPv4 address with a peer allow policy.
 * It never executes server-side code from an imported ZIP.
 */
class LocalWebServer(
    private val id: String,
    private val root: File,
    private val port: Int,
    maxWorkers: Int = (Runtime.getRuntime().availableProcessors().coerceIn(1, 4)),
    private val bindHost: String = "127.0.0.1",
    private val peerAllowed: (java.net.InetAddress) -> Boolean = { it.isLoopbackAddress },
    private val publicData: (() -> String)? = null
) {
    private val running = AtomicBoolean(false)
    private val clients = java.util.concurrent.ConcurrentHashMap.newKeySet<Socket>()
    private val workers = ThreadPoolExecutor(
        1,
        maxWorkers.coerceIn(1, 4),
        30L,
        TimeUnit.SECONDS,
        ArrayBlockingQueue(48),
        { task -> Thread(task, "PocketHost-worker-$port").apply { isDaemon = true } },
        ThreadPoolExecutor.AbortPolicy()
    )

    @Volatile private var socket: ServerSocket? = null

    internal fun boundAddress() = socket?.localSocketAddress as? InetSocketAddress

    fun isRunning(): Boolean =
        running.get() && socket?.isBound == true && socket?.isClosed == false

    fun start(onStarted: () -> Unit, onError: (String) -> Unit) {
        if (!running.compareAndSet(false, true)) return
        Thread({
            try {
                require(root.isDirectory && File(root, "index.html").isFile) {
                    "No se encontró index.html en la carpeta del sitio."
                }
                val server = ServerSocket()
                server.reuseAddress = true
                val bindAddress = java.net.InetAddress.getByName(bindHost)
                require(bindAddress.hostAddress == bindHost && (bindAddress.isLoopbackAddress || LanPolicy.isPrivate(bindAddress))) {
                    "Solo se admite una dirección IPv4 local explícita."
                }
                server.bind(InetSocketAddress(bindAddress, port), 64)
                socket = server
                if (!running.get()) { server.close(); return@Thread }
                HostingStats.serverStarted(id)
                onStarted()

                while (running.get()) {
                    val client = server.accept()
                    if (!peerAllowed(client.inetAddress)) { client.close(); continue }
                    clients.add(client)
                    if (!running.get()) { clients.remove(client); client.close(); break }
                    try {
                        workers.execute { try { handle(client) } finally { clients.remove(client) } }
                    } catch (_: java.util.concurrent.RejectedExecutionException) {
                        HostingStats.overloaded(id)
                        try { writeBusyAndClose(client) } finally { clients.remove(client) }
                    }
                }
            } catch (e: Exception) {
                if (running.get()) {
                    running.set(false)
                    val message = when (e) {
                        is BindException -> "El puerto $port está ocupado. Cierra el otro servidor o cambia el puerto."
                        is SecurityException -> "Android bloqueó el servidor: ${e.message ?: "permiso denegado"}"
                        else -> e.message ?: "Error al iniciar el servidor."
                    }
                    onError(message)
                }
            } finally {
                running.set(false)
                try { socket?.close() } catch (_: Exception) {}
                socket = null
                closeClients()
                workers.shutdownNow()
                HostingRegistry.onServerStopped(id, this)
            }
        }, "PocketHost-accept-$port").apply { isDaemon = true }.start()
    }

    private fun handle(client: Socket) {
        HostingStats.connectionOpened(id)
        client.use { connection ->
            try {
                if (!peerAllowed(connection.inetAddress)) return
                connection.soTimeout = 10_000
                val input = BufferedInputStream(connection.getInputStream())
                val output = BufferedOutputStream(connection.getOutputStream())
                val requestLine = readLine(input) ?: return
                val parts = requestLine.split(' ', limit = 3)
                if (parts.size < 2) {
                    sendText(output, 400, "Bad Request", "Solicitud HTTP no válida")
                    return
                }

                val method = parts[0]
                if (method != "GET" && method != "HEAD") {
                    sendText(output, 405, "Method Not Allowed", "Solo se permiten GET y HEAD")
                    HostingStats.response(id, connection.inetAddress?.hostAddress, "/", 405, 0)
                    return
                }

                val encodedPath = parts[1].substringBefore('?').ifBlank { "/" }
                val decodedPath = try {
                    URLDecoder.decode(encodedPath.replace("+", "%2B"), "UTF-8")
                } catch (_: Exception) {
                    sendText(output, 400, "Bad Request", "Ruta no válida")
                    HostingStats.response(id, connection.inetAddress?.hostAddress, "/", 400, 0)
                    return
                }

                if (decodedPath == "/_pockethost" || decodedPath.startsWith("/_pockethost/")) {
                    if (decodedPath != "/_pockethost/data" || publicData == null ||
                        !running.get() || !peerAllowed(connection.inetAddress)) {
                        sendText(output, 404, "Not Found", "Recurso no encontrado")
                        return
                    }
                    val body = try { publicData.invoke().toByteArray(Charsets.UTF_8) }
                    catch (_: Exception) {
                        sendText(output, 503, "Service Unavailable", "Datos no disponibles")
                        return
                    }
                    if (!running.get() || !peerAllowed(connection.inetAddress)) return
                    val header = "HTTP/1.1 200 OK\r\nContent-Type: application/json; charset=utf-8\r\n" +
                        "Content-Length: ${body.size}\r\nConnection: close\r\nCache-Control: no-store\r\n" +
                        "X-Content-Type-Options: nosniff\r\nCross-Origin-Resource-Policy: same-origin\r\n\r\n"
                    output.write(header.toByteArray(Charsets.US_ASCII))
                    if (method == "GET") output.write(body)
                    output.flush()
                    HostingStats.response(id, connection.inetAddress?.hostAddress, decodedPath, 200,
                        if (method == "GET") body.size.toLong() else 0L)
                    return
                }
                val relativePath = decodedPath.removePrefix("/").ifBlank { "index.html" }
                val segments = relativePath.split('/')
                if (segments.any { it == ".." || it == "." }) {
                    sendText(output, 403, "Forbidden", "Acceso denegado")
                    HostingStats.response(id, connection.inetAddress?.hostAddress, decodedPath, 403, 0)
                    return
                }
                if (segments.any { segment ->
                        segment.startsWith(".") ||
                        segment.equals("node_modules", true) ||
                        segment.equals("__MACOSX", true)
                    }) {
                    sendText(output, 404, "Not Found", "Recurso no encontrado")
                    HostingStats.response(id, connection.inetAddress?.hostAddress, decodedPath, 404, 0)
                    return
                }

                val base = root.canonicalFile
                var file = File(base, relativePath).canonicalFile
                if (file.path != base.path && !file.path.startsWith(base.path + File.separator)) {
                    sendText(output, 403, "Forbidden", "Acceso denegado")
                    HostingStats.response(id, connection.inetAddress?.hostAddress, decodedPath, 403, 0)
                    return
                }
                if (file.isDirectory) file = File(file, "index.html").canonicalFile
                if (!file.isFile || !file.path.startsWith(base.path + File.separator)) {
                    sendText(output, 404, "Not Found", "Recurso no encontrado")
                    HostingStats.response(id, connection.inetAddress?.hostAddress, decodedPath, 404, 0)
                    return
                }

                if (!running.get() || !peerAllowed(connection.inetAddress)) return
                if (file.extension.lowercase(java.util.Locale.ROOT) in setOf("db", "sqlite", "sqlite3", "sql") ||
                    file.name.lowercase(java.util.Locale.ROOT).endsWith("-wal") ||
                    file.name.lowercase(java.util.Locale.ROOT).endsWith("-shm")) {
                    sendText(output, 404, "Not Found", "Recurso no encontrado")
                    return
                }
                val contentType = mime(file.extension)
                val header = "HTTP/1.1 200 OK\r\n" +
                    "Content-Type: $contentType\r\n" +
                    "Content-Length: ${file.length()}\r\n" +
                    "Connection: close\r\n" +
                    "X-Content-Type-Options: nosniff\r\n" +
                    "Referrer-Policy: strict-origin-when-cross-origin\r\n" +
                    "Cache-Control: no-cache\r\n\r\n"
                output.write(header.toByteArray(Charsets.US_ASCII))
                var sent = 0L
                if (method == "GET") {
                    file.inputStream().buffered().use { source ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val count = source.read(buffer)
                            if (count < 0) break
                            output.write(buffer, 0, count)
                            sent += count
                        }
                    }
                }
                output.flush()
                HostingStats.response(id, connection.inetAddress?.hostAddress, decodedPath, 200, sent)
            } catch (_: java.net.SocketTimeoutException) {
                // A slow or idle client is closed without keeping a worker forever.
            } catch (_: Exception) {
                // Broken clients are isolated; the accept loop remains alive.
            } finally {
                HostingStats.connectionClosed(id)
            }
        }
    }

    private fun readLine(input: BufferedInputStream): String? {
        val bytes = ArrayList<Byte>(128)
        var terminated = false
        while (bytes.size < 8192) {
            val value = input.read()
            if (value < 0) {
                terminated = true
                break
            }
            if (value == 10) {
                terminated = true
                break
            }
            if (value != 13) bytes.add(value.toByte())
        }
        if (!terminated) return null
        return if (bytes.isEmpty()) null else bytes.toByteArray().toString(Charsets.UTF_8)
    }

    private fun sendText(
        output: BufferedOutputStream,
        code: Int,
        reason: String,
        bodyText: String
    ) {
        val body = bodyText.toByteArray(Charsets.UTF_8)
        val header = "HTTP/1.1 $code $reason\r\n" +
            "Content-Type: text/plain; charset=utf-8\r\n" +
            "Content-Length: ${body.size}\r\n" +
            "Connection: close\r\n" +
            "X-Content-Type-Options: nosniff\r\n\r\n"
        output.write(header.toByteArray(Charsets.US_ASCII))
        output.write(body)
        output.flush()
    }

    private fun writeBusyAndClose(client: Socket) {
        try {
            client.use {
                val output = BufferedOutputStream(it.getOutputStream())
                sendText(output, 503, "Service Unavailable", "Servidor ocupado. Intenta de nuevo.")
            }
        } catch (_: Exception) {}
    }

    private fun mime(extension: String) = when (extension.lowercase()) {
        "html", "htm" -> "text/html; charset=utf-8"
        "css" -> "text/css; charset=utf-8"
        "js", "mjs" -> "text/javascript; charset=utf-8"
        "json" -> "application/json; charset=utf-8"
        "svg" -> "image/svg+xml"
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        "ico" -> "image/x-icon"
        "woff" -> "font/woff"
        "woff2" -> "font/woff2"
        "ttf" -> "font/ttf"
        "pdf" -> "application/pdf"
        "txt" -> "text/plain; charset=utf-8"
        "mp4" -> "video/mp4"
        "webm" -> "video/webm"
        "mp3" -> "audio/mpeg"
        "ogg" -> "audio/ogg"
        else -> "application/octet-stream"
    }

    private fun closeClients() {
        clients.forEach { try { it.close() } catch (_: Exception) {} }
        clients.clear()
    }

    fun stop() {
        running.set(false)
        try { socket?.close() } catch (_: Exception) {}
        closeClients()
        workers.shutdownNow()
    }
}
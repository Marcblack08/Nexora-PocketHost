package com.nexora.pockethost

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.net.BindException
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class LocalWebServer(private val id: String, private val root: File, private val port: Int) {
    private val running = AtomicBoolean(false)
    private val workers = Executors.newCachedThreadPool()
    @Volatile private var socket: ServerSocket? = null

    fun isRunning(): Boolean = running.get() && socket?.isBound == true && socket?.isClosed == false

    fun start(onStarted: () -> Unit, onError: (String) -> Unit) {
        if (!running.compareAndSet(false, true)) return
        Thread({
            try {
                if (!root.isDirectory || !File(root, "index.html").isFile) {
                    throw IllegalStateException("No se encontró index.html en la carpeta del sitio.")
                }
                val server = ServerSocket(port)
                socket = server
                onStarted()
                while (running.get()) handle(server.accept())
            } catch (e: Exception) {
                if (running.get()) {
                    running.set(false)
                    val message = when (e) {
                        is BindException -> "El puerto $port está ocupado. Detén el otro servidor o vuelve a intentarlo."
                        is SecurityException -> "Android bloqueó el servidor: ${e.message ?: "permiso denegado"}"
                        else -> e.message ?: "Error desconocido al iniciar el servidor."
                    }
                    onError(message)
                }
            } finally {
                running.set(false)
                try { socket?.close() } catch (_: Exception) {}
                socket = null
                workers.shutdownNow()
                HostingRegistry.onServerStopped(id)
            }
        }, "PocketHost-$port").start()
    }

    private fun handle(client: Socket) {
        workers.execute {
            client.use { c ->
                try {
                    c.soTimeout = 8000
                    val input = BufferedInputStream(c.getInputStream())
                    val output = BufferedOutputStream(c.getOutputStream())
                    val line = readLine(input) ?: return@execute
                    val parts = line.split(" ")
                    if (parts.size < 2) return@execute
                    if (parts[0] != "GET" && parts[0] != "HEAD") {
                        response(output, 405, "Method Not Allowed", "text/plain", "Método no permitido".toByteArray()); return@execute
                    }
                    val path = URLDecoder.decode(parts[1].substringBefore('?'), "UTF-8").ifBlank { "/" }
                    val relative = path.removePrefix("/").ifBlank { "index.html" }
                    val base = root.canonicalFile
                    var file = File(base, relative).canonicalFile
                    if (file.path != base.path && !file.path.startsWith(base.path + File.separator)) {
                        response(output, 403, "Forbidden", "text/plain", "Acceso denegado".toByteArray()); return@execute
                    }
                    if (file.isDirectory) file = File(file, "index.html").canonicalFile
                    if (!file.isFile || !file.path.startsWith(base.path)) {
                        response(output, 404, "Not Found", "text/plain; charset=utf-8", "Archivo no encontrado".toByteArray()); return@execute
                    }
                    output.write("HTTP/1.1 200 OK\r\nContent-Type: ${mime(file.extension)}\r\nContent-Length: ${file.length()}\r\nConnection: close\r\nX-Content-Type-Options: nosniff\r\n\r\n".toByteArray())
                    if (parts[0] == "GET") file.inputStream().use { it.copyTo(output) }
                    output.flush()
                } catch (_: Exception) {}
            }
        }
    }

    private fun readLine(input: BufferedInputStream): String? {
        val bytes = ArrayList<Byte>()
        while (bytes.size < 8192) {
            val b = input.read(); if (b < 0 || b == 10) break
            if (b != 13) bytes.add(b.toByte())
        }
        return if (bytes.isEmpty()) null else bytes.toByteArray().toString(Charsets.UTF_8)
    }
    private fun response(out: BufferedOutputStream, code: Int, reason: String, type: String, body: ByteArray) {
        out.write("HTTP/1.1 $code $reason\r\nContent-Type: $type\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray())
        out.write(body); out.flush()
    }
    private fun mime(ext: String) = when (ext.lowercase()) {
        "html", "htm" -> "text/html; charset=utf-8"
        "css" -> "text/css; charset=utf-8"
        "js", "mjs" -> "text/javascript; charset=utf-8"
        "json" -> "application/json"
        "svg" -> "image/svg+xml"
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        "ico" -> "image/x-icon"
        "woff" -> "font/woff"
        "woff2" -> "font/woff2"
        "pdf" -> "application/pdf"
        "txt" -> "text/plain; charset=utf-8"
        else -> "application/octet-stream"
    }

    fun stop() {
        running.set(false)
        try { socket?.close() } catch (_: Exception) {}
        workers.shutdownNow()
    }
}
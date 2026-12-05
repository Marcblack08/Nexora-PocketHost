package com.nexora.pockethost

import java.io.File
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.*
import org.junit.Test

class LocalWebServerTest {
    @Test
    fun servesIndexAndTracksRequests() {
        val root = Files.createTempDirectory("pockethost-test").toFile()
        File(root, "index.html").writeText("<h1>PocketHost test</h1>")
        val port = ServerSocket(0).use { it.localPort }
        val server = LocalWebServer("ci-test-home", root, port, 2)
        val started = CountDownLatch(1)
        val startupError = AtomicReference<String?>(null)

        try {
            server.start(
                onStarted = { started.countDown() },
                onError = { startupError.set(it); started.countDown() }
            )
            assertTrue("Server did not start in time", started.await(5, TimeUnit.SECONDS))
            assertNull("Server startup failed: " + startupError.get(), startupError.get())

            val response = request(port, "GET / HTTP/1.1")
            assertTrue(response.contains("200 OK"))
            assertTrue(response.contains("PocketHost test"))

            val stats = HostingStats.snapshot("ci-test-home")
            assertEquals(1L, stats.totalRequests)
            assertEquals(1, stats.uniqueClients)
            assertTrue(stats.bytesServed > 0)
        } finally {
            server.stop()
            root.deleteRecursively()
        }
    }

    @Test
    fun blocksHiddenFilesAndTraversal() {
        val root = Files.createTempDirectory("pockethost-security-test").toFile()
        File(root, "index.html").writeText("home")
        File(root, ".env").writeText("SECRET=should-not-leak")
        val outside = File(root.parentFile, "pockethost-outside-secret.txt")
        outside.writeText("outside-secret")
        val port = ServerSocket(0).use { it.localPort }
        val server = LocalWebServer("ci-test-security", root, port, 2)
        val started = CountDownLatch(1)
        val startupError = AtomicReference<String?>(null)

        try {
            server.start(
                onStarted = { started.countDown() },
                onError = { startupError.set(it); started.countDown() }
            )
            assertTrue(started.await(5, TimeUnit.SECONDS))
            assertNull(startupError.get())

            val hidden = request(port, "GET /.env HTTP/1.1")
            assertTrue(hidden.contains("404 Not Found"))
            assertFalse(hidden.contains("SECRET=should-not-leak"))

            val traversal = request(port, "GET /../pockethost-outside-secret.txt HTTP/1.1")
            assertTrue(traversal.contains("403 Forbidden"))
            assertFalse(traversal.contains("outside-secret"))
        } finally {
            server.stop()
            root.deleteRecursively()
            outside.delete()
        }
    }

    private fun request(port: Int, firstLine: String): String {
        return Socket("127.0.0.1", port).use { socket ->
            socket.soTimeout = 5000
            socket.getOutputStream().write((firstLine + "\r\nHost: localhost\r\nConnection: close\r\n\r\n").toByteArray(StandardCharsets.US_ASCII))
            socket.getOutputStream().flush()
            socket.getInputStream().readBytes().toString(StandardCharsets.UTF_8)
        }
    }
}
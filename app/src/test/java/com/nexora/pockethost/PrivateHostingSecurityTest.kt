package com.nexora.pockethost

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class PrivateHostingSecurityTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun serverBindsOnlyToLoopbackAndServesStaticPage() {
        val root = folder.newFolder()
        root.resolve("index.html").writeText("private-preview")
        val port = ServerSocket(0).use { it.localPort }
        val started = CountDownLatch(1)
        val server = LocalWebServer("security-test-preview", root, port)
        try {
            server.start({ started.countDown() }, {})
            assertTrue("Server did not start", started.await(5, TimeUnit.SECONDS))
            val address = server.boundAddress()
            assertNotNull(address)
            assertTrue(address!!.address.isLoopbackAddress)
            assertEquals("127.0.0.1", address.address.hostAddress)
            Socket("127.0.0.1", port).use { client ->
                client.soTimeout = 3000
                client.getOutputStream().write("GET / HTTP/1.1\r\nHost: localhost\r\n\r\n".toByteArray())
                val response = client.getInputStream().bufferedReader().readText()
                assertTrue(response.startsWith("HTTP/1.1 200"))
                assertTrue(response.contains("private-preview"))
            }
        } finally {
            server.stop()
        }
    }

    @Test fun stoppingServerClosesIdleClient() {
        val root = folder.newFolder()
        root.resolve("index.html").writeText("private-preview")
        val port = ServerSocket(0).use { it.localPort }
        val id = "security-test-stop"
        val started = CountDownLatch(1)
        val server = LocalWebServer(id, root, port)
        try {
            server.start({ started.countDown() }, {})
            assertTrue(started.await(5, TimeUnit.SECONDS))
            Socket("127.0.0.1", port).use { client ->
                client.soTimeout = 3000
                val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
                while (HostingStats.snapshot(id).activeConnections == 0 && System.nanoTime() < deadline) {
                    Thread.sleep(10)
                }
                assertTrue(HostingStats.snapshot(id).activeConnections > 0)
                server.stop()
                try {
                    assertEquals(-1, client.getInputStream().read())
                } catch (_: SocketException) {
                    // A TCP reset also confirms the accepted socket was closed.
                }
                assertFalse(server.isRunning())
            }
        } finally {
            server.stop()
        }
    }
}

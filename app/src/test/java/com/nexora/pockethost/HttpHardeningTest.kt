package com.nexora.pockethost

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class HttpHardeningTest {
    @get:Rule val folder = TemporaryFolder()
    @Test fun validatesHostAndRejectsAmbiguousRequests() {
        val root = folder.newFolder()
        root.resolve("index.html").writeText("hello")
        val latch = CountDownLatch(1)
        val server = LocalWebServer("http-security", root, 0)
        try {
            server.start({ latch.countDown() }, {})
            assertTrue(latch.await(5, TimeUnit.SECONDS))
            val port = server.boundAddress()!!.port
            fun request(raw: String): String = Socket("127.0.0.1", port).use {
                it.soTimeout = 3000
                it.getOutputStream().write(raw.toByteArray(Charsets.US_ASCII))
                it.getInputStream().bufferedReader().readText()
            }
            assertTrue(request("GET / HTTP/1.1\r\nHost: 127.0.0.1:$port\r\n\r\n").startsWith("HTTP/1.1 200"))
            assertTrue(request("GET / HTTP/1.1\r\nHost: evil.example\r\n\r\n").startsWith("HTTP/1.1 400"))
            assertTrue(request("GET / HTTP/1.1\r\nHost: localhost\r\nContent-Length: 7\r\n\r\n").startsWith("HTTP/1.1 400"))
            assertFalse(request("GET / HTTP/1.1\r\nHost: localhost\r\nHost: evil.example\r\n\r\n").contains("hello"))
            assertTrue(request("GET /%00 HTTP/1.1\r\nHost: localhost\r\n\r\n").startsWith("HTTP/1.1 403"))
        } finally { server.stop() }
    }
    @Test fun tlsHostnamePolicyRejectsWildcardsAndUrlSyntax() {
        assertEquals("site.example.com", TlsIdentity.normalizeHost(" SITE.EXAMPLE.COM "))
        for (raw in listOf("*.example.com", "https://example.com", "example.com:443", "127.0.0.1", "bad..example.com")) {
            try { TlsIdentity.normalizeHost(raw); fail("accepted $raw") }
            catch (_: IllegalArgumentException) {}
        }
    }
}

package com.nexora.pockethost

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class ProjectDatabaseSecurityTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun inputPolicyRejectsTraversalSqlKeysAndOversizedValues() {
        assertTrue(ProjectDataPolicy.validProject("12345678-abcd-1234-abcd-123456789012"))
        assertFalse(ProjectDataPolicy.validProject("../other"))
        assertTrue(ProjectDataPolicy.validKey("product_1"))
        assertFalse(ProjectDataPolicy.validKey("' OR 1=1 --"))
        assertFalse(ProjectDataPolicy.validKey("a".repeat(65)))
        assertTrue(ProjectDataPolicy.validValue("a".repeat(4096)))
        assertFalse(ProjectDataPolicy.validValue("é".repeat(2049)))
    }

    @Test fun serverExposesOnlyReadOnlyReservedApiAndBlocksDatabaseFiles() {
        val root = folder.newFolder()
        root.resolve("index.html").writeText("test")
        root.resolve("secret.db").writeText("private-secret")
        root.resolve("_pockethost").mkdir()
        root.resolve("_pockethost/data").writeText("fake endpoint")
        val started = CountDownLatch(1)
        val json = "{\"records\":[{\"key\":\"title\",\"value\":\"hello\"}]}"
        val server = LocalWebServer("data-test", root, 0, publicData = { json })
        try {
            server.start({ started.countDown() }, {})
            assertTrue(started.await(5, TimeUnit.SECONDS))
            val port = server.boundAddress()!!.port
            fun request(method: String, path: String): String = Socket("127.0.0.1", port).use {
                it.soTimeout = 3000
                it.getOutputStream().write("$method $path HTTP/1.1\r\nHost: localhost\r\n\r\n".toByteArray())
                it.getInputStream().bufferedReader().readText()
            }
            val response = request("GET", "/_pockethost/data")
            assertTrue(response.startsWith("HTTP/1.1 200"))
            assertTrue(response.contains("application/json"))
            assertTrue(response.contains("Cache-Control: no-store"))
            assertTrue(response.endsWith(json))
            assertFalse(response.contains("fake endpoint"))
            assertTrue(request("POST", "/_pockethost/data").startsWith("HTTP/1.1 405"))
            assertTrue(request("GET", "/_pockethost/admin").startsWith("HTTP/1.1 404"))
            assertFalse(request("HEAD", "/_pockethost/data").contains(json))
            val blocked = request("GET", "/secret.db")
            assertTrue(blocked.startsWith("HTTP/1.1 404"))
            assertFalse(blocked.contains("private-secret"))
        } finally {
            server.stop()
        }
    }
}

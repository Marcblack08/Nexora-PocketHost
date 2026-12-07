package com.nexora.pockethost

import org.junit.Assert.*
import org.junit.Test
import java.net.InetAddress

class LanPolicyTest {
    private fun ip(value: String) = InetAddress.getByName(value)
    private fun permits(peer: String, prefix: Int = 24, gateway: String = "192.168.1.1") =
        LanPolicy.permits(ip("192.168.1.10"), prefix, ip(gateway), ip(peer))

    @Test fun acceptsPrivatePeersInAuthorizedSubnet() {
        assertTrue(permits("192.168.1.20"))
        assertTrue(permits("192.168.1.10"))
        assertTrue(LanPolicy.permits(ip("10.0.0.2"), 16, ip("10.0.0.1"), ip("10.0.8.4")))
    }

    @Test fun rejectsPublicForeignAndSpecialPeers() {
        listOf("8.8.8.8", "192.168.2.20", "192.168.1.1", "192.168.1.0",
            "192.168.1.255", "127.0.0.1", "100.64.1.2", "::1", "2001:db8::1").forEach {
            assertFalse(it, permits(it))
        }
    }

    @Test fun rejectsUntrustedGatewayOrBroadPrefix() {
        assertFalse(permits("192.168.1.20", 8))
        assertFalse(permits("192.168.1.20", 31))
        assertFalse(permits("192.168.1.20", gateway = "192.168.2.1"))
        assertFalse(permits("192.168.1.20", gateway = "192.168.1.255"))
        assertFalse(permits("192.168.1.20", gateway = "8.8.8.8"))
    }
}

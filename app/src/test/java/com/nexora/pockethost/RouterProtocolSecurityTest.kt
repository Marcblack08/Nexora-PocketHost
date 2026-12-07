package com.nexora.pockethost

import org.junit.Assert.*
import org.junit.Test
import java.net.InetAddress
import java.nio.ByteBuffer

class RouterProtocolSecurityTest {
    private val router = InetAddress.getByName("192.168.1.1")
    private fun reply(port: Int = 50000, external: Int = 51000, lease: Int = 900,
                      version: Int = 0, opcode: Int = 130, result: Int = 0): ByteArray =
        ByteBuffer.allocate(16).put(version.toByte()).put(opcode.toByte()).putShort(result.toShort())
            .putInt(100).putShort(port.toShort()).putShort(external.toShort()).putInt(lease).array()

    @Test fun natPmpValidatesActualGrantAndDeletion() {
        val grant = NatPmpCodec.mapping(reply(), 50000, 900)
        assertEquals(51000, grant!!.externalPort)
        assertEquals(900L, grant.lifetime)
        assertNull(NatPmpCodec.mapping(reply(lease = 901), 50000, 900))
        assertNull(NatPmpCodec.mapping(reply(lease = -1), 50000, 900))
        assertNull(NatPmpCodec.mapping(reply(port = 50001), 50000, 900))
        assertNull(NatPmpCodec.mapping(reply(version = 1), 50000, 900))
        assertNull(NatPmpCodec.mapping(reply(opcode = 129), 50000, 900))
        assertNull(NatPmpCodec.mapping(reply(result = 2), 50000, 900))
        assertNull(NatPmpCodec.mapping(reply().copyOf(15), 50000, 900))
        assertNull(NatPmpCodec.mapping(reply(lease = 0), 50000, 900))
        assertNotNull(NatPmpCodec.mapping(reply(external = 0, lease = 0), 50000, 0))
        assertNull(NatPmpCodec.mapping(reply(external = 51000, lease = 0), 50000, 0))
        assertTrue(NatPmpCodec.epochConsistent(100, 110, 10))
        assertFalse(NatPmpCodec.epochConsistent(100, 1, 10))
        assertFalse(NatPmpCodec.epochConsistent(100, 300, 10))
        val external = ByteBuffer.allocate(12).put(0).put(128.toByte()).putShort(0)
            .putInt(100).put(byteArrayOf(1, 2, 3, 4)).array()
        assertEquals("1.2.3.4", NatPmpCodec.external(external)?.address)
        external[3] = 2
        assertNull(NatPmpCodec.external(external))
    }

    private fun ssdp(location: String, extra: String = "") = ("HTTP/1.1 200 OK\r\n" +
        "ST: urn:schemas-upnp-org:device:InternetGatewayDevice:1\r\n" +
        "LOCATION: $location\r\n" + extra + "\r\n").toByteArray()

    @Test fun ssdpRejectsUntrustedEndpointsAndDuplicates() {
        assertNotNull(IgdCodec.ssdp(ssdp("http://192.168.1.1:8080/igd.xml"), router, router))
        assertNull(IgdCodec.ssdp(ssdp("http://192.168.1.2/igd.xml"), router, router))
        assertNull(IgdCodec.ssdp(ssdp("http://example.com/igd.xml"), router, router))
        assertNull(IgdCodec.ssdp(ssdp("http://user@192.168.1.1/igd.xml"), router, router))
        assertNull(IgdCodec.ssdp(ssdp("http://192.168.1.1/igd.xml", "LOCATION: http://192.168.1.1/other\r\n"), router, router))
        assertNull(IgdCodec.ssdp(ssdp("http://192.168.1.1/igd.xml"), InetAddress.getByName("192.168.1.2"), router))
        assertNull(IgdCodec.ssdp(ByteArray(8192), router, router))
    }

    @Test fun upnpRejectsExternalControlAndDtd() {
        val base = java.net.URI("http://192.168.1.1/igd.xml")
        val type = "urn:schemas-upnp-org:service:WANIPConnection:1"
        fun xml(control: String) = "<root><service><serviceType>$type</serviceType><controlURL>$control</controlURL></service></root>".toByteArray()
        assertNotNull(IgdCodec.service(xml("/control"), base, router))
        assertNull(IgdCodec.service(xml("http://192.168.1.2/control"), base, router))
        assertNull(IgdCodec.service("<!DOCTYPE root [<!ENTITY x SYSTEM 'file:///etc/passwd'>]><root>&x;</root>".toByteArray(), base, router))
        assertNull(IgdCodec.service(ByteArray(IgdCodec.MAX_XML + 1), base, router))
    }

    @Test fun cleanupRequiresExactRuleIdentityAndLiveGrant() {
        val net = LanNetwork("network", InetAddress.getByName("192.168.1.10") as java.net.Inet4Address, 24, router as java.net.Inet4Address)
        val record = MappingRecord("project", "network", "192.168.1.1", "192.168.1.10",
            MappingProtocol.UPNP, 50000, 51000, 51000, 900, 0, 0, null, "unique", MappingState.ACTIVE)
        val entry = IgdCodec.Entry(record.client, 50000, true, record.description, 100)
        assertTrue(SecurePortMappingManager.ownsUpnp(record, net, 51000, entry))
        assertFalse(SecurePortMappingManager.ownsUpnp(record, net, 51000, entry.copy(description = "other")))
        assertFalse(SecurePortMappingManager.ownsUpnp(record, net, 51000, entry.copy(lease = 0)))
        assertFalse(SecurePortMappingManager.ownsUpnp(record, net.copy(identity = "different"), 51000, entry))
        val nat = record.copy(protocol = MappingProtocol.NAT_PMP, epoch = 100)
        assertTrue(SecurePortMappingManager.eligibleNatPmpCleanup(nat, net, 10, 110, true))
        assertFalse(SecurePortMappingManager.eligibleNatPmpCleanup(nat, net, 10, 110, false))
        assertFalse(SecurePortMappingManager.eligibleNatPmpCleanup(nat, net, 900, 1000, true))
        assertFalse(SecurePortMappingManager.eligibleNatPmpCleanup(nat, net, 10, 1, true))
        assertFalse(SecurePortMappingManager.PUBLIC_MAPPING_ENABLED)
    }
}

package com.nexora.pockethost

import org.junit.Assert.*
import org.junit.Test

class PublicationDiagnosticsTest {
    @Test fun distinguishesWanCandidatesAndSharedAddresses() {
        val k = WanAddressPolicy.Kind.PUBLIC_CANDIDATE
        assertEquals(k, WanAddressPolicy.classify("8.8.8.8"))
        assertEquals(WanAddressPolicy.Kind.CGNAT, WanAddressPolicy.classify("100.64.0.1"))
        assertEquals(WanAddressPolicy.Kind.CGNAT, WanAddressPolicy.classify("100.127.255.254"))
        assertEquals(k, WanAddressPolicy.classify("100.128.0.1"))
        for (ip in listOf("192.168.1.1", "10.0.0.1", "172.31.1.1")) {
            assertEquals(WanAddressPolicy.Kind.PRIVATE, WanAddressPolicy.classify(ip))
        }
        for (ip in listOf("192.0.2.1", "198.51.100.1", "203.0.113.1", "127.0.0.1", "169.254.1.1", "0.0.0.0")) {
            assertEquals(WanAddressPolicy.Kind.SPECIAL, WanAddressPolicy.classify(ip))
        }
        assertEquals(WanAddressPolicy.Kind.UNKNOWN, WanAddressPolicy.classify("256.0.0.1"))
        assertEquals(WanAddressPolicy.Kind.UNKNOWN, WanAddressPolicy.classify(null))
    }

    @Test fun parsesOnlyMatchingReadOnlySoapAction() {
        val type = "urn:schemas-upnp-org:service:WANIPConnection:1"
        fun response(address: String, service: String = type, action: String = "GetExternalIPAddressResponse") =
            """<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/"><s:Body><u:$action xmlns:u="$service"><NewExternalIPAddress>$address</NewExternalIPAddress></u:$action></s:Body></s:Envelope>""".toByteArray()
        assertEquals("100.64.0.1", IgdCodec.externalAddress(response("100.64.0.1"), type))
        assertNull(IgdCodec.externalAddress(response("bad"), type))
        assertNull(IgdCodec.externalAddress(response("8.8.8.8", action = "OtherResponse"), type))
        assertNull(IgdCodec.externalAddress(response("8.8.8.8", service = "urn:wrong"), type))
    }
}

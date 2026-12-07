package com.nexora.pockethost

import org.junit.Assert.*
import org.junit.Test

class RouterHttpCodecTest {
    private fun read(raw: String) = RouterHttpCodec.readDescription(raw.toByteArray(Charsets.US_ASCII).inputStream())
    private fun rejected(raw: String) {
        try {
            read(raw)
            fail("Malformed response accepted")
        } catch (_: IllegalArgumentException) {}
    }

    @Test fun acceptsExplicitLengthAndCloseFraming() {
        assertEquals("<root/>", read("HTTP/1.1 200 OK\r\nContent-Length: 7\r\n\r\n<root/>").toString(Charsets.US_ASCII))
        assertEquals("<root/>", read("HTTP/1.0 200 OK\r\nConnection: close\r\n\r\n<root/>").toString(Charsets.US_ASCII))
    }

    @Test fun rejectsRedirectsAndAmbiguousFraming() {
        rejected("HTTP/1.1 302 Found\r\nLocation: http://example.com\r\n\r\n")
        rejected("HTTP/1.1 200 OK\r\nContent-Length: 7\r\ncontent-length: 9\r\n\r\n<root/>")
        rejected("HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\nContent-Length: 7\r\n\r\n<root/>")
        rejected("HTTP/1.1 200 OK\r\nContent-Encoding: gzip\r\nContent-Length: 7\r\n\r\n<root/>")
        rejected("HTTP/1.1 200 OK\r\n\r\n<root/>")
    }

    @Test fun rejectsTruncatedAndOversizedBodies() {
        rejected("HTTP/1.1 200 OK\r\nContent-Length: 8\r\n\r\n<root/>")
        rejected("HTTP/1.1 200 OK\r\nContent-Length: 262145\r\n\r\n")
        rejected("HTTP/1.1 200 OK\r\nX-Large: " + "x".repeat(4097) + "\r\n\r\n")
        rejected("HTTP/1.0 200 OK\r\nConnection: close\r\n\r\n" + "x".repeat(262145))
    }
}

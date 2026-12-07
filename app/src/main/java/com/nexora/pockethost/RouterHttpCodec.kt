package com.nexora.pockethost

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.Locale

/** Conservative HTTP response subset for legacy, local-only IGD descriptions.
 * No redirects, compression or ambiguous framing. Unsupported routers fail closed. */
internal object RouterHttpCodec {
    private const val HEADER_LIMIT = 16384
    private const val LINE_LIMIT = 4096

    fun readDescription(input: InputStream): ByteArray {
        var total = 0
        fun line(): String {
            val out = ByteArrayOutputStream()
            while (true) {
                val b = input.read()
                require(b >= 0 && ++total <= HEADER_LIMIT) { "Incomplete or oversized HTTP header" }
                if (b == 13) {
                    require(input.read() == 10 && ++total <= HEADER_LIMIT) { "Invalid CRLF" }
                    return out.toString("US-ASCII")
                }
                require(b in 32..126 || b == 9) { "Invalid header byte" }
                require(out.size() < LINE_LIMIT)
                out.write(b)
            }
        }
        require(Regex("HTTP/1\\.[01] 200(?: .*)?").matches(line())) { "Only HTTP 200 is accepted" }
        val headers = mutableMapOf<String, String>()
        while (true) {
            val l = line()
            if (l.isEmpty()) break
            val i = l.indexOf(':')
            require(i > 0)
            val key = l.substring(0, i).lowercase(Locale.ROOT)
            require(key.matches(Regex("[a-z0-9-]+")) && !headers.containsKey(key)) { "Ambiguous HTTP headers" }
            headers[key] = l.substring(i + 1).trim()
        }
        require(headers["transfer-encoding"] == null) { "Unsupported transfer encoding" }
        require(headers["content-encoding"].let { it == null || it.equals("identity", true) })
        val length = headers["content-length"]?.let {
            require(it.matches(Regex("[0-9]+")))
            requireNotNull(it.toIntOrNull())
        }
        if (length == null) {
            require(headers["connection"]?.equals("close", true) == true) { "Unframed HTTP response" }
            return IgdCodec.boundedRead(input)
        }
        require(length in 1..IgdCodec.MAX_XML)
        val body = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val n = input.read(body, offset, length - offset)
            require(n > 0) { "Truncated HTTP body" }
            offset += n
        }
        return body
    }
}

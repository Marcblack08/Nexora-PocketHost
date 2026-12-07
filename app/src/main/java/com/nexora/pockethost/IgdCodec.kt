package com.nexora.pockethost

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.URI
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

/** Untrusted SSDP and SOAP data is parsed without redirects, DNS or external XML entities. */
internal object IgdCodec {
    const val MAX_XML = 256 * 1024
    const val MAX_SSDP = 8192
    private val servicePattern = Regex("urn:schemas-upnp-org:service:WAN(IP|PPP)Connection:[12]")
    private val targetPattern = Regex("urn:schemas-upnp-org:device:InternetGatewayDevice:[12]")
    data class Service(val control: URI, val type: String)
    data class Entry(val client: String, val port: Int, val enabled: Boolean, val description: String, val lease: Long)

    fun gatewayUri(value: String, gateway: InetAddress): URI? = try {
        val uri = URI(value)
        if (value.length > 2048 || uri.scheme != "http" || uri.host != gateway.hostAddress ||
            uri.rawUserInfo != null || uri.rawFragment != null ||
            (uri.port != -1 && uri.port !in 1..65535) || !LanPolicy.isPrivate(gateway)) null else uri
    } catch (_: Exception) { null }

    fun ssdp(bytes: ByteArray, sender: InetAddress, gateway: InetAddress): URI? {
        if (sender != gateway || bytes.isEmpty() || bytes.size >= MAX_SSDP ||
            bytes.any { val n = it.toInt() and 255; n !in 32..126 && n != 13 && n != 10 && n != 9 }) return null
        val raw = bytes.toString(Charsets.US_ASCII)
        if (!raw.endsWith("\r\n\r\n")) return null
        val lines = raw.removeSuffix("\r\n\r\n").split("\r\n")
        if (lines.size > 64 || !Regex("HTTP/1\\.[01] 200(?: .*)?").matches(lines.first())) return null
        val headers = mutableMapOf<String, String>()
        for (line in lines.drop(1)) {
            val split = line.indexOf(':')
            if (split <= 0) return null
            val key = line.substring(0, split).lowercase(java.util.Locale.ROOT)
            if (!key.matches(Regex("[a-z0-9-]+")) || headers.containsKey(key)) return null
            headers[key] = line.substring(split + 1).trim()
        }
        if (!targetPattern.matches(headers["st"] ?: "")) return null
        return gatewayUri(headers["location"] ?: return null, gateway)
    }

    fun boundedRead(input: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            if (n == 0) throw IllegalArgumentException("Empty read")
            require(out.size() + n <= MAX_XML) { "XML too large" }
            out.write(buffer, 0, n)
        }
        return out.toByteArray()
    }

    private fun parse(bytes: ByteArray): Element {
        require(bytes.size in 1..MAX_XML)
        // Strict UTF-8 for the supported router profile; reject DTD/entity declarations before parsing.
        val xml = Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString()
        require(!xml.contains("<!DOCTYPE", true) && !xml.contains("<!ENTITY", true))
        require(!xml.contains('\u0000'))
        val factory = DocumentBuilderFactory.newInstance()
        factory.isNamespaceAware = true
        factory.isExpandEntityReferences = false
        factory.setFeature("http://xml.org/sax/features/external-general-entities", false)
        factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false)
        return factory.newDocumentBuilder().apply {
            setEntityResolver { _, _ -> throw org.xml.sax.SAXException("External entity prohibited") }
        }.parse(org.xml.sax.InputSource(java.io.StringReader(xml))).documentElement
    }

    private fun Element.children(name: String): List<Element> = (0 until childNodes.length)
        .mapNotNull { childNodes.item(it) as? Element }.filter { it.localName == name }

    private fun Element.field(name: String): String? = children(name).singleOrNull()?.let {
        if ((0 until it.childNodes.length).any { i -> it.childNodes.item(i) is Element }) null
        else it.textContent.trim()
    }

    fun service(bytes: ByteArray, description: URI, gateway: InetAddress): Service? = try {
        val root = parse(bytes)
        val nodes = root.getElementsByTagNameNS("*", "service")
        val matches = (0 until nodes.length).mapNotNull { i ->
            val node = nodes.item(i) as? Element ?: return@mapNotNull null
            val type = node.field("serviceType") ?: return@mapNotNull null
            if (!servicePattern.matches(type)) return@mapNotNull null
            val control = node.field("controlURL") ?: return@mapNotNull null
            val url = gatewayUri(description.resolve(control).toString(), gateway) ?: return@mapNotNull null
            Service(url, type)
        }.distinct()
        matches.singleOrNull()
    } catch (_: Exception) { null }

    fun externalAddress(bytes: ByteArray, type: String): String? = try {
        val root = parse(bytes)
        require(root.localName == "Envelope" && root.namespaceURI == "http://schemas.xmlsoap.org/soap/envelope/")
        val body = root.children("Body").single()
        require(body.namespaceURI == root.namespaceURI && body.children("Fault").isEmpty())
        val response = body.children("GetExternalIPAddressResponse").single()
        require(response.namespaceURI == type && servicePattern.matches(type))
        val value = response.field("NewExternalIPAddress") ?: error("Missing address")
        value.takeIf { WanAddressPolicy.classify(it) != WanAddressPolicy.Kind.UNKNOWN }
    } catch (_: Exception) { null }

    fun entry(bytes: ByteArray, type: String): Entry? = try {
        val root = parse(bytes)
        require(root.localName == "Envelope" && root.namespaceURI == "http://schemas.xmlsoap.org/soap/envelope/")
        val body = root.children("Body").single()
        require(body.namespaceURI == root.namespaceURI && body.children("Fault").isEmpty())
        val response = body.children("GetSpecificPortMappingEntryResponse").single()
        require(response.namespaceURI == type && servicePattern.matches(type))
        val client = response.field("NewInternalClient") ?: error("Missing client")
        val port = response.field("NewInternalPort")?.toIntOrNull() ?: error("Missing port")
        val enabled = response.field("NewEnabled")
        val description = response.field("NewPortMappingDescription") ?: error("Missing description")
        val lease = response.field("NewLeaseDuration")?.toLongOrNull() ?: error("Missing lease")
        require(port in 1..65535 && lease in 0..0xffffffffL && enabled in listOf("0", "1", "true", "false"))
        Entry(client, port, enabled == "1" || enabled == "true", description, lease)
    } catch (_: Exception) { null }
}

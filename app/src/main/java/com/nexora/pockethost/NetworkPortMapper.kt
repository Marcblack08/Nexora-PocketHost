package com.nexora.pockethost

import android.content.Context
import android.net.wifi.WifiManager
import android.text.format.Formatter
import org.w3c.dom.Element
import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.net.HttpURLConnection
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Best-effort direct router port mapping.
 *
 * UPnP IGD and NAT-PMP are LAN-only router protocols. They do not bypass CGNAT,
 * carrier firewalls, or upstream NAT. Mapping is opt-in and must be removed by
 * the caller when hosting stops.
 */
object NetworkPortMapper {
    data class MappingResult(
        val success: Boolean,
        val protocol: String,
        val gateway: String?,
        val localAddress: String?,
        val externalAddress: String?,
        val externalPort: Int?,
        val message: String
    )

    private data class IgdService(val controlUrl: URL, val serviceType: String)

    // Deliberately fail closed until TLS and ownership-aware lifecycle are implemented.
    @Suppress("UNUSED_PARAMETER")
    fun mapTcpPort(context: Context, port: Int, leaseSeconds: Int = 900): MappingResult =
        failure("Publicación pública bloqueada por seguridad. Solo está disponible la vista local.")

    @Suppress("UNUSED_PARAMETER")
    fun removeTcpPort(context: Context, port: Int): MappingResult =
        failure("No se puede verificar la titularidad de reglas antiguas. Revisa el panel de tu router.")

    // Retained for the next phase; not reachable from the public API.
    private fun legacyMapTcpPort(context: Context, port: Int, leaseSeconds: Int = 900): MappingResult {
        require(port in 1..65535) { "Puerto TCP no válido." }
        val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            ?: return failure("No se pudo acceder al servicio Wi-Fi.")
        @Suppress("DEPRECATION")
        val dhcp = wifi.dhcpInfo ?: return failure("Conecta el teléfono a una red Wi-Fi con DHCP para detectar el router.")
        val gatewayInt = dhcp.gateway
        val localInt = dhcp.ipAddress
        if (gatewayInt == 0 || localInt == 0) return failure("No se detectó la puerta de enlace Wi-Fi.")
        val gateway = intToAddress(gatewayInt)
        val local = intToAddress(localInt).hostAddress ?: return failure("No se detectó la IP local.")

        val lock = wifi.createMulticastLock("NexoraPocketHost-SSDP")
        return try {
            lock.setReferenceCounted(false)
            lock.acquire()
            val igd = discoverIgd(gateway)
            if (igd != null) {
                val external = addUpnpMapping(igd, local, port, leaseSeconds)
                if (!external.isNullOrBlank()) {
                    MappingResult(true, "UPnP IGD", gateway.hostAddress, local, external, port,
                        "El router aceptó la regla TCP $port. Esto no confirma que el puerto sea accesible desde Internet.")
                } else {
                    mapNatPmp(gateway, local, port, leaseSeconds)
                }
            } else {
                mapNatPmp(gateway, local, port, leaseSeconds)
            }
        } catch (e: Exception) {
            failure(e.message ?: "No se pudo solicitar la apertura del puerto.", gateway.hostAddress, local)
        } finally {
            try { if (lock.isHeld) lock.release() } catch (_: Exception) {}
        }
    }

    private fun legacyRemoveTcpPort(context: Context, port: Int): MappingResult {
        require(port in 1..65535) { "Puerto TCP no válido." }
        val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            ?: return failure("No se pudo acceder al servicio Wi-Fi.")
        @Suppress("DEPRECATION")
        val dhcp = wifi.dhcpInfo ?: return failure("No se detectó el router Wi-Fi.")
        if (dhcp.gateway == 0 || dhcp.ipAddress == 0) return failure("No se detectó la puerta de enlace.")
        val gateway = intToAddress(dhcp.gateway)
        val local = intToAddress(dhcp.ipAddress).hostAddress ?: return failure("No se detectó la IP local.")
        val lock = wifi.createMulticastLock("NexoraPocketHost-SSDP-delete")
        return try {
            lock.setReferenceCounted(false)
            lock.acquire()
            val igd = discoverIgd(gateway)
            if (igd != null && deleteUpnpMapping(igd, port)) {
                MappingResult(true, "UPnP IGD", gateway.hostAddress, local, null, port, "Regla UPnP eliminada.")
            } else {
                val removed = deleteNatPmp(gateway, port)
                if (removed) MappingResult(true, "NAT-PMP", gateway.hostAddress, local, null, port, "Regla NAT-PMP eliminada.")
                else failure("El router no confirmó la eliminación. Revisa su panel de administración.", gateway.hostAddress, local)
            }
        } catch (e: Exception) {
            failure(e.message ?: "No se pudo eliminar la regla.", gateway.hostAddress, local)
        } finally {
            try { if (lock.isHeld) lock.release() } catch (_: Exception) {}
        }
    }

    private fun discoverIgd(gateway: InetAddress): IgdService? {
        val group = InetAddress.getByName("239.255.255.250")
        DatagramSocket().use { socket ->
            socket.soTimeout = 1200
            socket.broadcast = true
            val request = ("M-SEARCH * HTTP/1.1\r\n" +
                "HOST: 239.255.255.250:1900\r\n" +
                "MAN: \"ssdp:discover\"\r\nMX: 1\r\n" +
                "ST: urn:schemas-upnp-org:device:InternetGatewayDevice:1\r\n\r\n").toByteArray()
            socket.send(DatagramPacket(request, request.size, group, 1900))
            val buffer = ByteArray(8192)
            val packet = DatagramPacket(buffer, buffer.size)
            try {
                socket.receive(packet)
                val headers = String(packet.data, 0, packet.length)
                val location = headers.lineSequence().firstOrNull { it.startsWith("LOCATION:", true) }
                    ?.substringAfter(':')?.trim() ?: return null
                if (packet.address != gateway) return null
                val descriptionUrl = URL(location)
                if (!isGatewayUrl(descriptionUrl, gateway)) return null
                val xml = readUrl(descriptionUrl)
                val factory = DocumentBuilderFactory.newInstance()
                factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
                factory.setFeature("http://xml.org/sax/features/external-general-entities", false)
                factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false)
                val doc = factory.newDocumentBuilder().parse(xml.byteInputStream())
                val services = doc.getElementsByTagName("service")
                for (i in 0 until services.length) {
                    val element = services.item(i) as? Element ?: continue
                    val type = element.getElementsByTagName("serviceType").item(0)?.textContent ?: continue
                    if (!type.contains("WANIPConnection") && !type.contains("WANPPPConnection")) continue
                    val control = element.getElementsByTagName("controlURL").item(0)?.textContent ?: continue
                    val resolved = URL(descriptionUrl, control)
                    if (!isGatewayUrl(resolved, gateway)) continue
                    if (!Regex("urn:schemas-upnp-org:service:WAN(IP|PPP)Connection:[12]").matches(type.trim())) continue
                    return IgdService(resolved, type.trim())
                }
            } catch (_: java.net.SocketTimeoutException) {
                return null
            }
        }
        return null
    }

    private fun addUpnpMapping(service: IgdService, local: String, port: Int, lease: Int): String? {
        val body = """<u:AddPortMapping xmlns:u="${service.serviceType}">
<NewRemoteHost></NewRemoteHost><NewExternalPort>$port</NewExternalPort><NewProtocol>TCP</NewProtocol>
<NewInternalPort>$port</NewInternalPort><NewInternalClient>$local</NewInternalClient>
<NewEnabled>1</NewEnabled><NewPortMappingDescription>Nexora PocketHost</NewPortMappingDescription>
<NewLeaseDuration>$lease</NewLeaseDuration></u:AddPortMapping>"""
        val response = soap(service, "AddPortMapping", body) ?: return null
        if (response.contains("errorCode")) return null
        return externalAddress(service) ?: "Dirección externa no informada"
    }

    private fun deleteUpnpMapping(service: IgdService, port: Int): Boolean {
        val body = """<u:DeletePortMapping xmlns:u="${service.serviceType}">
<NewRemoteHost></NewRemoteHost><NewExternalPort>$port</NewExternalPort><NewProtocol>TCP</NewProtocol>
</u:DeletePortMapping>"""
        return soap(service, "DeletePortMapping", body) != null
    }

    private fun externalAddress(service: IgdService): String? {
        val body = """<u:GetExternalIPAddress xmlns:u="${service.serviceType}"></u:GetExternalIPAddress>"""
        val response = soap(service, "GetExternalIPAddress", body) ?: return null
        val match = Regex("<NewExternalIPAddress>([^<]+)</NewExternalIPAddress>").find(response)
        return match?.groupValues?.getOrNull(1)
    }

    private fun soap(service: IgdService, action: String, body: String): String? {
        val connection = service.controlUrl.openConnection() as HttpURLConnection
        return try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 2500
            connection.readTimeout = 2500
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "text/xml; charset=\"utf-8\"")
            connection.setRequestProperty("SOAPAction", "\"${service.serviceType}#$action\"")
            val envelope = """<?xml version="1.0"?>
<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">
<s:Body>$body</s:Body></s:Envelope>"""
            connection.outputStream.use { it.write(envelope.toByteArray(Charsets.UTF_8)) }
            val stream = if (connection.responseCode in 200..299) connection.inputStream else return null
            stream?.bufferedReader()?.use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    private fun mapNatPmp(gateway: InetAddress, local: String, port: Int, lease: Int): MappingResult {
        DatagramSocket().use { socket ->
            socket.soTimeout = 2500
            socket.connect(gateway, 5351)
            val request = ByteBuffer.allocate(12).order(ByteOrder.BIG_ENDIAN)
                .put(0.toByte()).put(2.toByte()).putShort(0).putShort(port.toShort())
                .putShort(port.toShort()).putInt(lease).array()
            socket.send(DatagramPacket(request, request.size, gateway, 5351))
            val bytes = ByteArray(32)
            val packet = DatagramPacket(bytes, bytes.size)
            socket.receive(packet)
            if (packet.length < 16 || bytes[0].toInt() != 0 || (bytes[1].toInt() and 0xff) != 130) {
                return failure("El router no respondió a NAT-PMP.", gateway.hostAddress, local)
            }
            val b = ByteBuffer.wrap(bytes, 0, packet.length).order(ByteOrder.BIG_ENDIAN)
            b.position(2)
            val resultCode = b.short.toInt() and 0xffff
            b.int // epoch
            val privatePort = b.short.toInt() and 0xffff
            val publicPort = b.short.toInt() and 0xffff
            if (resultCode != 0 || privatePort != port || publicPort == 0) return failure("NAT-PMP rechazó la regla (código $resultCode).", gateway.hostAddress, local)
            val external = try { getNatPmpExternalAddress(gateway, socket) } catch (_: Exception) { null }
            return MappingResult(true, "NAT-PMP", gateway.hostAddress, local, external, publicPort,
                "El router aceptó el mapeo TCP. La accesibilidad desde Internet todavía debe probarse.")
        }
    }

    private fun getNatPmpExternalAddress(gateway: InetAddress, socket: DatagramSocket): String? {
        val request = byteArrayOf(0, 0)
        socket.send(DatagramPacket(request, request.size, gateway, 5351))
        val bytes = ByteArray(32)
        val packet = DatagramPacket(bytes, bytes.size)
        socket.receive(packet)
        if (packet.length < 12 || (bytes[1].toInt() and 0xff) != 128) return null
        return InetAddress.getByAddress(bytes.copyOfRange(8, 12)).hostAddress
    }

    private fun deleteNatPmp(gateway: InetAddress, port: Int): Boolean {
        DatagramSocket().use { socket ->
            socket.soTimeout = 1800
            socket.connect(gateway, 5351)
            val request = ByteBuffer.allocate(12).order(ByteOrder.BIG_ENDIAN)
                .put(0.toByte()).put(2.toByte()).putShort(0).putShort(port.toShort())
                .putShort(0).putInt(0).array()
            socket.send(DatagramPacket(request, request.size, gateway, 5351))
            val bytes = ByteArray(32)
            val packet = DatagramPacket(bytes, bytes.size)
            socket.receive(packet)
            return packet.length >= 16 && (bytes[1].toInt() and 0xff) == 130 && bytes[2].toInt() == 0 && bytes[3].toInt() == 0
        }
    }

    private fun isGatewayUrl(url: URL, gateway: InetAddress): Boolean =
        url.protocol == "http" && url.userInfo == null && url.host == gateway.hostAddress

    private fun readUrl(url: URL): String {
        val connection = url.openConnection() as HttpURLConnection
        return try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 2500
            connection.readTimeout = 2500
            connection.getInputStream().bufferedReader().use { it.readText() }
        } finally { connection.disconnect() }
    }

    private fun intToAddress(value: Int): InetAddress =
        InetAddress.getByAddress(byteArrayOf(value.toByte(), (value shr 8).toByte(), (value shr 16).toByte(), (value shr 24).toByte()))

    private fun failure(message: String, gateway: String? = null, local: String? = null) =
        MappingResult(false, "No disponible", gateway, local, null, null, message)
}

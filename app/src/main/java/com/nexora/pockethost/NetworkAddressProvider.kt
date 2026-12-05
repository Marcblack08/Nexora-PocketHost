package com.nexora.pockethost

import java.net.Inet4Address
import java.net.Inet6Address
import java.net.NetworkInterface
import java.util.Collections

data class NetworkAddress(
    val address: String,
    val label: String,
    val isPublicRoutable: Boolean,
    val interfaceName: String = "red",
    val networkType: String = "Desconocida",
    val recommendation: String = ""
) {
    fun url(port: Int): String =
        if (address.contains(":")) "http://[$address]:$port" else "http://$address:$port"
}

object NetworkAddressProvider {
    fun addresses(): List<NetworkAddress> {
        return try {
            val interfaces = Collections.list(NetworkInterface.getNetworkInterfaces() ?: return emptyList())
            interfaces.asSequence()
                .filter { network -> try { network.isUp && !network.isLoopback } catch (_: Exception) { false } }
                .flatMap { network ->
                    val type = when {
                        network.name.startsWith("wlan", true) || network.name.startsWith("wifi", true) -> "Wi-Fi"
                        network.name.startsWith("rmnet", true) || network.name.startsWith("ccmni", true) || network.name.startsWith("pdp", true) -> "Datos móviles"
                        network.name.startsWith("eth", true) -> "Ethernet / USB"
                        else -> "Otra interfaz"
                    }
                    Collections.list(network.inetAddresses).asSequence().mapNotNull { ip ->
                        if (ip.isLoopbackAddress || ip.isLinkLocalAddress || ip.isMulticastAddress) return@mapNotNull null
                        val host = ip.hostAddress?.substringBefore('%') ?: return@mapNotNull null
                        when (ip) {
                            is Inet4Address -> {
                                val b = ip.address.map { it.toInt() and 0xff }
                                val cgnat = b[0] == 100 && b[1] in 64..127
                                val private = b[0] == 10 ||
                                    (b[0] == 172 && b[1] in 16..31) ||
                                    (b[0] == 192 && b[1] == 168)
                                val special = b[0] == 0 || b[0] == 127 || b[0] >= 224 ||
                                    (b[0] == 169 && b[1] == 254) ||
                                    (b[0] == 192 && b[1] == 0) ||
                                    (b[0] == 192 && b[1] == 0 && b[2] == 2) ||
                                    (b[0] == 198 && b[1] in 18..19) ||
                                    (b[0] == 198 && b[1] == 51 && b[2] == 100) ||
                                    (b[0] == 203 && b[1] == 0 && b[2] == 113)
                                val public = !cgnat && !private && !special && !ip.isSiteLocalAddress
                                val label = when {
                                    cgnat -> "IPv4 · CGNAT probable (100.64.0.0/10)"
                                    private -> "IPv4 · Privada (LAN)"
                                    public -> "IPv4 · Pública global asignada"
                                    else -> "IPv4 · Especial / no enrutable"
                                }
                                val advice = when {
                                    cgnat -> "El operador debe retirar CGNAT o asignar IPv4 pública. No se puede resolver desde la app."
                                    private -> "En Wi-Fi, configura reserva DHCP y reenvío del puerto TCP hacia esta IP."
                                    public -> "Candidato a acceso directo. Aún debes comprobar firewall y puerto entrante."
                                    else -> "No utilices esta dirección para publicar el sitio en Internet."
                                }
                                NetworkAddress(host, label, public, network.name, type, advice)
                            }
                            is Inet6Address -> {
                                val first = ip.address[0].toInt() and 0xff
                                val globalUnicast = (first and 0xe0) == 0x20 // 2000::/3
                                val ula = (first and 0xfe) == 0xfc // fc00::/7
                                val public = globalUnicast && !ip.isSiteLocalAddress
                                val label = when {
                                    public -> "IPv6 · Global unicast"
                                    ula -> "IPv6 · ULA privada (fc00::/7)"
                                    else -> "IPv6 · No global / especial"
                                }
                                val advice = if (public)
                                    "Candidato a acceso directo IPv6. El firewall del teléfono, router y operador debe permitir TCP."
                                else
                                    "No es una IPv6 pública enrutable desde Internet."
                                NetworkAddress(host, label, public, network.name, type, advice)
                            }
                            else -> null
                        }
                    }
                }
                .distinctBy { it.address }
                .sortedWith(compareBy<NetworkAddress> { !it.isPublicRoutable }.thenBy { it.networkType }.thenBy { it.address })
                .toList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun lanUrls(port: Int): List<String> =
        addresses().filter { !it.isPublicRoutable }.map { it.url(port) }

    fun publicUrls(port: Int): List<String> =
        addresses().filter { it.isPublicRoutable }.map { it.url(port) }
}

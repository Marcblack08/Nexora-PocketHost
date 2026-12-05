package com.nexora.pockethost

import java.net.Inet4Address
import java.net.Inet6Address
import java.net.NetworkInterface
import java.util.Collections

data class NetworkAddress(
    val address: String,
    val label: String,
    val isPublicRoutable: Boolean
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
                    Collections.list(network.inetAddresses).asSequence().mapNotNull { ip ->
                        if (ip.isLoopbackAddress || ip.isLinkLocalAddress || ip.isMulticastAddress) return@mapNotNull null
                        when (ip) {
                            is Inet4Address -> {
                                val bytes = ip.address.map { it.toInt() and 0xff }
                                val carrierNat = bytes[0] == 100 && bytes[1] in 64..127
                                val isPrivate = ip.isSiteLocalAddress || carrierNat
                                val label = when {
                                    carrierNat -> "IPv4 · Rango compartido / CGNAT probable"
                                    isPrivate -> "IPv4 · Red privada local"
                                    else -> "IPv4 · Pública asignada a la interfaz"
                                }
                                NetworkAddress(ip.hostAddress ?: return@mapNotNull null, label, !isPrivate)
                            }
                            is Inet6Address -> {
                                val host = ip.hostAddress?.substringBefore('%') ?: return@mapNotNull null
                                val global = !ip.isSiteLocalAddress && !host.startsWith("fc", true) && !host.startsWith("fd", true)
                                NetworkAddress(host, if (global) "IPv6 · Dirección global asignada (firewall pendiente)" else "IPv6 · Red privada", global)
                            }
                            else -> null
                        }
                    }
                }
                .distinctBy { it.address }
                .sortedWith(compareBy<NetworkAddress> { !it.isPublicRoutable }.thenBy { it.address })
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
package com.nexora.pockethost

import java.net.Inet4Address
import java.net.Inet6Address
import java.net.NetworkInterface
import java.util.Collections

data class NetworkAddress(
    val address: String,
    val label: String,
    val isGlobalIpv6: Boolean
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
                            is Inet4Address -> NetworkAddress(ip.hostAddress ?: return@mapNotNull null, "IPv4 · Red local", false)
                            is Inet6Address -> {
                                val host = ip.hostAddress?.substringBefore('%') ?: return@mapNotNull null
                                val global = !ip.isSiteLocalAddress && !host.startsWith("fc", true) && !host.startsWith("fd", true)
                                NetworkAddress(host, if (global) "IPv6 · Dirección global asignada" else "IPv6 · Red privada", global)
                            }
                            else -> null
                        }
                    }
                }
                .distinctBy { it.address }
                .sortedWith(compareBy<NetworkAddress> { !it.isGlobalIpv6 }.thenBy { it.address })
                .toList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun lanUrls(port: Int): List<String> =
        addresses().filter { !it.isGlobalIpv6 }.map { it.url(port) }

    fun globalIpv6Urls(port: Int): List<String> =
        addresses().filter { it.isGlobalIpv6 }.map { it.url(port) }
}

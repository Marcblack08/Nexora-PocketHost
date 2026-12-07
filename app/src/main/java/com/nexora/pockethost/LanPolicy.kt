package com.nexora.pockethost

import java.net.Inet4Address
import java.net.InetAddress

/** Pure IPv4 policy; no DNS lookup is performed on untrusted client addresses. */
internal object LanPolicy {
    fun isPrivate(ip: InetAddress): Boolean {
        if (ip !is Inet4Address) return false
        val b = ip.address.map { it.toInt() and 255 }
        return b[0] == 10 || (b[0] == 172 && b[1] in 16..31) ||
            (b[0] == 192 && b[1] == 168)
    }

    private fun number(ip: InetAddress): Long =
        ip.address.fold(0L) { acc, b -> (acc shl 8) or (b.toLong() and 255L) }

    fun permits(local: InetAddress, prefix: Int, gateway: InetAddress, peer: InetAddress): Boolean {
        if (prefix !in 16..30 || !isPrivate(local) || !isPrivate(gateway) || !isPrivate(peer)) return false
        val mask = (0xffffffffL shl (32 - prefix)) and 0xffffffffL
        val network = number(local) and mask
        val broadcast = network or (mask xor 0xffffffffL)
        val router = number(gateway)
        val address = number(peer)
        if (router <= network || router >= broadcast || (router and mask) != network) return false
        // Block the router itself (including common hairpin/SNAT paths), network and broadcast.
        return address > network && address < broadcast && (address and mask) == network && peer != gateway
    }
}

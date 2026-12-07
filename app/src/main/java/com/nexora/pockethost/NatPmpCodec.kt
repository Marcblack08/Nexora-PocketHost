package com.nexora.pockethost

import java.net.InetAddress
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Strict RFC 6886 TCP-only codec. No network I/O here. */
internal object NatPmpCodec {
    data class Grant(val internalPort: Int, val externalPort: Int, val lifetime: Long, val epoch: Long)
    data class External(val address: String, val epoch: Long)

    fun request(port: Int, externalPort: Int, lifetime: Int): ByteArray {
        require(port in 1024..65535 && lifetime in 0..900)
        require(if (lifetime == 0) externalPort == 0 else externalPort in 1024..65535)
        return ByteBuffer.allocate(12).order(ByteOrder.BIG_ENDIAN)
            .put(0).put(2).putShort(0).putShort(port.toShort())
            .putShort(externalPort.toShort()).putInt(lifetime).array()
    }

    fun mapping(bytes: ByteArray, port: Int, requestedLifetime: Int): Grant? {
        if (bytes.size != 16 || port !in 1024..65535 || requestedLifetime !in 0..900) return null
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
        if (b.get().toInt() != 0 || (b.get().toInt() and 255) != 130 || b.short.toInt() != 0) return null
        val epoch = b.int.toLong() and 0xffffffffL
        val internal = b.short.toInt() and 65535
        val external = b.short.toInt() and 65535
        val lifetime = b.int.toLong() and 0xffffffffL
        if (internal != port) return null
        if (requestedLifetime == 0) {
            if (external != 0 || lifetime != 0L) return null
        } else if (external < 1024 || lifetime !in 1L..requestedLifetime.toLong()) return null
        return Grant(internal, external, lifetime, epoch)
    }

    fun external(bytes: ByteArray): External? {
        if (bytes.size != 12) return null
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
        if (b.get().toInt() != 0 || (b.get().toInt() and 255) != 128 || b.short.toInt() != 0) return null
        val epoch = b.int.toLong() and 0xffffffffL
        val address = InetAddress.getByAddress(bytes.copyOfRange(8, 12))
        if (address.isAnyLocalAddress || address.isLoopbackAddress || address.isMulticastAddress ||
            address.isLinkLocalAddress || (address.address[0].toInt() and 255) >= 224) return null
        return External(address.hostAddress ?: return null, epoch)
    }

    // Conservative: reboot/epoch regression or a mismatched time base requires manual reconciliation.
    fun epochConsistent(previous: Long, current: Long, elapsedSeconds: Long): Boolean =
        previous in 0..0xffffffffL && current in previous..0xffffffffL &&
            elapsedSeconds in 0..900 && kotlin.math.abs((current - previous) - elapsedSeconds) <= 5L
}

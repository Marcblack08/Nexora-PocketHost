package com.nexora.pockethost

import java.io.ByteArrayInputStream
import java.security.KeyStore
import java.security.PrivateKey
import java.security.cert.X509Certificate
import java.util.Locale
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/** No generated self-signed certificate or trust bypass. Credentials remain in process memory. */
internal class TlsIdentity private constructor(
    val host: String, val context: SSLContext, val expiresAt: Long
) {
    fun validNow() = System.currentTimeMillis() < expiresAt

    companion object {
        const val MAX_BYTES = 1024 * 1024
        fun normalizeHost(raw: String): String {
            val host = raw.trim().lowercase(Locale.ROOT)
            require(host.length in 4..253 && host.contains('.') &&
                host.split('.').all { it.length in 1..63 && it.matches(Regex("[a-z0-9](?:[a-z0-9-]*[a-z0-9])?")) } &&
                host.substringAfterLast('.').any { it in 'a'..'z' }) {
                "Introduce el dominio DNS exacto, sin protocolo ni puerto."
            }
            return host
        }

        fun load(bytes: ByteArray, password: CharArray, rawHost: String): TlsIdentity {
            try {
                val host = normalizeHost(rawHost)
                require(bytes.size in 1..MAX_BYTES)
                val store = KeyStore.getInstance("PKCS12")
                ByteArrayInputStream(bytes).use { store.load(it, password) }
                val aliases = java.util.Collections.list(store.aliases()).filter { store.isKeyEntry(it) }
                require(aliases.size == 1) { "El PKCS12 debe contener una sola identidad de servidor." }
                val alias = aliases.single()
                val key = store.getKey(alias, password) as? PrivateKey ?: error("Falta clave privada.")
                val chain = store.getCertificateChain(alias)?.map { it as X509Certificate }?.toTypedArray()
                    ?: error("Falta cadena de certificados.")
                require(chain.isNotEmpty() && chain.size <= 8)
                chain.forEach { it.checkValidity() }
                val leaf = chain.first()
                require(leaf.basicConstraints == -1 && key.algorithm in listOf("RSA", "EC"))
                val pub = leaf.publicKey
                require(pub.algorithm == key.algorithm)
                when (pub) {
                    is java.security.interfaces.RSAPublicKey -> require(pub.modulus.bitLength() >= 2048)
                    is java.security.interfaces.ECPublicKey -> require(pub.params.curve.field.fieldSize >= 256)
                    else -> error("Tipo de clave no compatible.")
                }
                val signature = java.security.Signature.getInstance(if (key.algorithm == "EC") "SHA256withECDSA" else "SHA256withRSA")
                val challenge = ByteArray(32).also { java.security.SecureRandom().nextBytes(it) }
                signature.initSign(key)
                signature.update(challenge)
                val proof = signature.sign()
                signature.initVerify(pub)
                signature.update(challenge)
                require(signature.verify(proof)) { "La clave privada no corresponde al certificado." }
                require(leaf.subjectAlternativeNames?.any {
                    it.size >= 2 && it[0] == 2 && (it[1] as? String)?.equals(host, true) == true
                } == true) { "El certificado no contiene el dominio DNS exacto." }
                require(leaf.extendedKeyUsage?.let { "1.3.6.1.5.5.7.3.1" in it } != false) {
                    "El certificado no permite TLS de servidor."
                }
                val trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
                trust.init(null as KeyStore?)
                val verifier = trust.trustManagers.filterIsInstance<X509TrustManager>().first()
                verifier.checkServerTrusted(chain, if (key.algorithm == "EC") "ECDHE_ECDSA" else "RSA")
                val km = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
                km.init(store, password)
                val ssl = SSLContext.getInstance("TLS")
                ssl.init(km.keyManagers, null, java.security.SecureRandom())
                return TlsIdentity(host, ssl, chain.minOf { it.notAfter.time })
            } finally {
                password.fill('\u0000')
                bytes.fill(0)
            }
        }
    }
}

/** Single-use launch tickets; no keys/passwords in Intents or persistent settings. */
internal object TlsLaunchTickets {
    private data class Ticket(val project: String, val network: String, val identity: TlsIdentity, val until: Long)
    private val pending = mutableMapOf<String, Ticket>()

    @Synchronized
    fun issue(project: String, network: String, identity: TlsIdentity): String {
        val now = android.os.SystemClock.elapsedRealtime()
        pending.entries.removeAll { it.value.until <= now || it.value.project == project }
        val token = java.util.UUID.randomUUID().toString()
        pending[token] = Ticket(project, network, identity, now + 30000L)
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ synchronized(this) { pending.remove(token) } }, 30000L)
        return token
    }

    @Synchronized
    fun consume(token: String, project: String, network: String): TlsIdentity? {
        val ticket = pending.remove(token) ?: return null
        return ticket.identity.takeIf {
            ticket.project == project && ticket.network == network &&
                android.os.SystemClock.elapsedRealtime() < ticket.until && it.validNow()
        }
    }
}

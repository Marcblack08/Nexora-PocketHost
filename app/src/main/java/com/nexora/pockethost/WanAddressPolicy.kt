package com.nexora.pockethost

/** Numeric IPv4 classification without DNS or claims of reachability. */
internal object WanAddressPolicy {
    enum class Kind { PUBLIC_CANDIDATE, CGNAT, PRIVATE, SPECIAL, UNKNOWN }

    fun classify(value: String?): Kind {
        val parts = value?.split('.') ?: return Kind.UNKNOWN
        if (parts.size != 4 || parts.any { !it.matches(Regex("0|[1-9][0-9]{0,2}")) }) return Kind.UNKNOWN
        val bytes = parts.map { it.toInt() }
        if (bytes.any { it !in 0..255 }) return Kind.UNKNOWN
        val (a, b, c, _) = bytes
        return when {
            a == 100 && b in 64..127 -> Kind.CGNAT
            a == 10 || a == 172 && b in 16..31 || a == 192 && b == 168 -> Kind.PRIVATE
            a == 0 || a == 127 || a >= 224 || a == 169 && b == 254 ||
                a == 192 && b == 0 && c in listOf(0, 2) ||
                a == 192 && b == 88 && c == 99 ||
                a == 198 && b in 18..19 || a == 198 && b == 51 && c == 100 ||
                a == 203 && b == 0 && c == 113 -> Kind.SPECIAL
            else -> Kind.PUBLIC_CANDIDATE
        }
    }

    fun advice(value: String?): String = when (classify(value)) {
        Kind.CGNAT -> "WAN compartida 100.64/10: posible CGNAT. Consulta al operador; el reenvío doméstico no basta."
        Kind.PRIVATE -> "WAN privada: posible doble NAT o CGNAT. Revisa el equipo anterior al router."
        Kind.SPECIAL -> "Dirección WAN especial o no enrutable. No usar para publicación."
        Kind.UNKNOWN -> "WAN desconocida. Consulta la IP WAN en el panel del router."
        Kind.PUBLIC_CANDIDATE -> "WAN candidata a pública. Comprueba DNS, firewall y acceso real desde otra red."
    }
}

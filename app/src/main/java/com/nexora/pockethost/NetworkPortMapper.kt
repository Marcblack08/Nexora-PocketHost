package com.nexora.pockethost

import android.content.Context

/** Public facade stays fail-closed until the HTTPS endpoint and router transport are integrated. */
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

    @Suppress("UNUSED_PARAMETER")
    fun mapTcpPort(context: Context, port: Int, leaseSeconds: Int = 900): MappingResult =
        blocked("Publicación pública bloqueada: HTTPS y transporte seguro aún no habilitados.")

    @Suppress("UNUSED_PARAMETER")
    fun removeTcpPort(context: Context, port: Int): MappingResult =
        blocked("No se eliminan reglas sin verificar su titularidad. Revisa el panel del router.")

    private fun blocked(message: String) = MappingResult(false, "Bloqueado", null, null, null, null, message)
}

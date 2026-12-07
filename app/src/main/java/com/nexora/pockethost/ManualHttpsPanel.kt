package com.nexora.pockethost

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun ManualHttpsPanel(project: SiteProject) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var open by remember(project.id) { mutableStateOf(false) }
    var selected by remember(project.id) { mutableStateOf<LanNetwork?>(null) }
    var file by remember(project.id) { mutableStateOf<Uri?>(null) }
    var domain by remember(project.id) { mutableStateOf("") }
    var password by remember(project.id) { mutableStateOf("") }
    var confirmed by remember(project.id) { mutableStateOf(false) }
    var busy by remember(project.id) { mutableStateOf(false) }
    var status by remember(project.id) { mutableStateOf("") }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> file = uri }

    fun reset() { password = ""; file = null; confirmed = false; selected = null; open = false }

    OutlinedButton(enabled = !HostingRegistry.hasServer(project.id) && !busy,
        onClick = {
            selected = LanSession.current(context)
            domain = ""; password = ""; confirmed = false; file = null
            status = if (selected == null) "Conecta una Wi-Fi privada compatible sin VPN." else ""
            open = true
        }, modifier = Modifier.fillMaxWidth()) { Text("HTTPS MANUAL · EXPERIMENTAL") }

    if (open) AlertDialog(
        onDismissRequest = { if (!busy) reset() },
        title = { Text("Publicación HTTPS manual") },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Modo experimental de 30 minutos. Cualquier visitante que llegue al puerto podrá leer el sitio y los registros publicados. No se modifica automáticamente el router.")
                Text("Configura DNS hacia tu IP pública y reenvía únicamente TCP 443 externo a ${selected?.local?.hostAddress ?: "IP del teléfono"}:${project.port + 1000}. El certificado PKCS12 debe ser válido y de confianza para el dominio exacto.")
                Text("No funciona detrás de CGNAT sin conectividad entrante. No habilites DMZ. Retira el reenvío al terminar. La aplicación no verifica acceso externo.")
                OutlinedTextField(value = domain, onValueChange = { domain = it.take(253) },
                    label = { Text("Dominio DNS") }, singleLine = true, enabled = !busy)
                OutlinedButton(onClick = { picker.launch(arrayOf("application/x-pkcs12", "application/octet-stream", "*/*")) },
                    enabled = !busy) { Text(if (file == null) "SELECCIONAR P12 / PFX" else "CERTIFICADO SELECCIONADO") }
                OutlinedTextField(value = password, onValueChange = { password = it.take(256) },
                    label = { Text("Contraseña del certificado") }, visualTransformation = PasswordVisualTransformation(),
                    singleLine = true, enabled = !busy)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = confirmed, onCheckedChange = { confirmed = it }, enabled = !busy)
                    Text("Autorizo publicar estos archivos y revisé las reglas del router. No hay datos sensibles en el sitio.")
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (status.isNotBlank()) Text(status)
            }
        },
        confirmButton = { TextButton(enabled = !busy && confirmed && file != null && selected != null && domain.isNotBlank(),
            onClick = {
                val uri = file ?: return@TextButton
                val network = selected ?: return@TextButton
                val host = domain
                val pass = password.toCharArray()
                password = ""
                busy = true
                scope.launch {
                    try {
                        val identity = withContext(Dispatchers.IO) {
                            try {
                                val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
                                    val output = java.io.ByteArrayOutputStream()
                                    val buffer = ByteArray(8192)
                                    while (true) {
                                        val n = input.read(buffer)
                                        if (n < 0) break
                                        require(n > 0 && output.size() + n <= TlsIdentity.MAX_BYTES) { "Certificado demasiado grande." }
                                        output.write(buffer, 0, n)
                                    }
                                    output.toByteArray()
                                } ?: error("No se pudo leer el certificado.")
                                TlsIdentity.load(bytes, pass, host)
                            } finally { pass.fill('\u0000') }
                        }
                        require(!HostingRegistry.hasServer(project.id)) { "Detén el servidor actual." }
                        require(LanSession.current(context)?.identity == network.identity) { "La Wi-Fi cambió." }
                        val token = TlsLaunchTickets.issue(project.id, network.identity, identity)
                        context.startForegroundService(Intent(context, HostingService::class.java).apply {
                            action = HostingService.START
                            putExtra(HostingService.EXTRA_ID, project.id)
                            putExtra(HostingService.EXTRA_NAME, project.name)
                            putExtra(HostingService.EXTRA_PORT, project.port)
                            putExtra(HostingService.EXTRA_LAN_IDENTITY, network.identity)
                            putExtra(HostingService.EXTRA_TLS_TICKET, token)
                        })
                        reset()
                    } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                    catch (_: Exception) { status = "No se pudo validar el certificado, dominio o red. Revisa la cadena de confianza, contraseña y Wi-Fi." }
                    finally { pass.fill('\u0000'); busy = false }
                }
            }) { Text("AUTORIZAR HTTPS") } },
        dismissButton = { TextButton(enabled = !busy, onClick = { reset() }) { Text("CANCELAR") } }
    )
}

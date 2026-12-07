package com.nexora.pockethost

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
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun ProjectDatabasePanel(project: SiteProject) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var open by remember(project.id) { mutableStateOf(false) }
    var rows by remember(project.id) { mutableStateOf(emptyList<DataEntry>()) }
    var key by remember(project.id) { mutableStateOf("") }
    var value by remember(project.id) { mutableStateOf("") }
    var publish by remember(project.id) { mutableStateOf(false) }
    var pendingDelete by remember(project.id) { mutableStateOf<String?>(null) }
    var busy by remember(project.id) { mutableStateOf(false) }
    var status by remember(project.id) { mutableStateOf("") }

    fun runOperation(action: () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                rows = withContext(Dispatchers.IO) {
                    action()
                    ProjectDatabase.entries(context, project.id)
                }
                status = "Datos actualizados."
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { status = e.message ?: "No se pudo acceder a la base de datos." }
            finally { busy = false }
        }
    }

    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) runOperation {
            val data = ProjectDatabase.backupJson(context, project.id)
            context.contentResolver.openOutputStream(uri, "wt")?.use {
                it.write(data.toByteArray(Charsets.UTF_8))
            } ?: error("No se pudo guardar el archivo.")
        }
    }

    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runOperation {
            val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    require(n > 0 && output.size() + n <= 3 * 1024 * 1024) { "Respaldo demasiado grande." }
                    output.write(buffer, 0, n)
                }
                output.toByteArray()
            } ?: error("No se pudo leer el respaldo.")
            ProjectDatabase.restore(context, project.id, bytes)
        }
    }

    OutlinedButton(onClick = {
        open = true; key = ""; value = ""; publish = false; status = ""; rows = emptyList()
        runOperation {}
    }, modifier = Modifier.fillMaxWidth(), enabled = !busy) { Text("BASE DE DATOS LOCAL") }

    if (open) AlertDialog(
        onDismissRequest = { if (!busy) open = false },
        title = { Text("SQLite · ${project.name}") },
        text = {
            Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Los registros se guardan en el teléfono. Solo los marcados como públicos se entregan en /_pockethost/data; no publiques datos personales ni secretos.")
                Text("Registros: ${rows.size}/${ProjectDataPolicy.MAX_ENTRIES}")
                OutlinedTextField(value = key, onValueChange = { key = it.take(64) },
                    label = { Text("Clave") }, singleLine = true, enabled = !busy)
                OutlinedTextField(value = value, onValueChange = { value = it.take(4096) },
                    label = { Text("Valor (texto o JSON)") }, minLines = 2, maxLines = 4, enabled = !busy)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = publish, onCheckedChange = { publish = it }, enabled = !busy)
                    Text("Publicar este registro en la web (lectura)")
                }
                Button(enabled = !busy && ProjectDataPolicy.validKey(key) && ProjectDataPolicy.validValue(value),
                    onClick = {
                        val k = key; val v = value; val p = publish
                        runOperation { ProjectDatabase.put(context, project.id, k, v, p) }
                        key = ""; value = ""; publish = false
                    }) { Text("GUARDAR REGISTRO") }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (status.isNotBlank()) Text(status)
                rows.forEach { entry ->
                    HorizontalDivider()
                    Text(entry.key + if (entry.published) " · Público" else " · Privado")
                    Text(entry.value.take(120))
                    Row {
                        TextButton(enabled = !busy, onClick = {
                            key = entry.key; value = entry.value; publish = entry.published
                        }) { Text("Editar") }
                        TextButton(enabled = !busy, onClick = { pendingDelete = entry.key }) { Text("Eliminar") }
                    }
                }
                OutlinedButton(enabled = !busy, onClick = { exporter.launch("pockethost-${project.id.take(8)}-backup.json") }) {
                    Text("EXPORTAR JSON")
                }
                OutlinedButton(enabled = !busy && rows.isEmpty(), onClick = { importer.launch(arrayOf("application/json", "application/octet-stream", "text/plain")) }) {
                    Text("RESTAURAR JSON EN BASE VACÍA")
                }
                Text("El respaldo contiene datos privados sin cifrar. La restauración solo admite bases vacías y deja todos los registros privados.")
            }
        },
        confirmButton = { TextButton(enabled = !busy, onClick = { open = false }) { Text("CERRAR") } }
    )
    pendingDelete?.let { selected ->
        AlertDialog(onDismissRequest = { pendingDelete = null }, title = { Text("Eliminar registro") },
            text = { Text("Se eliminará $selected de SQLite.") },
            confirmButton = { TextButton(onClick = {
                pendingDelete = null
                runOperation { ProjectDatabase.remove(context, project.id, selected) }
            }) { Text("ELIMINAR") } },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("CANCELAR") } })
    }
}

package com.nexora.pockethost

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private val Navy = Color(0xFF0B1220)
private val Panel = Color(0xFF141F32)
private val Blue = Color(0xFF2F80ED)
private val Muted = Color(0xFF9AA9BD)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { PocketHostApp() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PocketHostApp() {
    val context = LocalContext.current
    val store = remember { ProjectStore(context) }
    val scope = rememberCoroutineScope()
    var projects by remember { mutableStateOf(store.load()) }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }

    DisposableEffect(Unit) {
        val mainHandler = Handler(Looper.getMainLooper())
        HostingRegistry.setListener { mainHandler.post { refresh++ } }
        onDispose { HostingRegistry.setListener(null) }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) scope.launch {
            busy = true
            try {
                val project = withContext(Dispatchers.IO) {
                    ZipSiteImporter.import(context, uri, "sitio-${System.currentTimeMillis()}.zip")
                }
                projects = projects + project
                store.save(projects)
                message = "Página importada correctamente."
            } catch (e: Exception) {
                message = e.message ?: "No se pudo importar el ZIP."
            } finally { busy = false }
        }
    }

    MaterialTheme(colorScheme = darkColorScheme(primary = Blue, background = Navy, surface = Panel)) {
        Scaffold(containerColor = Navy) { padding ->
            Column(
                Modifier.fillMaxSize().padding(padding).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("NEXORA", color = Muted, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp)
                        Text("PocketHost", color = Color.White, fontSize = 29.sp, fontWeight = FontWeight.Bold)
                        Text("Tu teléfono. Tu servidor web.", color = Muted, fontSize = 13.sp)
                    }
                    Surface(color = Panel, shape = RoundedCornerShape(16.dp)) {
                        Icon(Icons.Default.Language, null, tint = Blue, modifier = Modifier.padding(15.dp).size(30.dp))
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Metric("PROYECTOS", projects.size.toString(), Modifier.weight(1f))
                    Metric("ACTIVOS", projects.count { HostingRegistry.isRunning(it.id) }.toString(), Modifier.weight(1f))
                }
                Button(
                    onClick = { picker.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) },
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth().height(54.dp),
                    shape = RoundedCornerShape(15.dp)
                ) {
                    Icon(Icons.Default.Add, null); Spacer(Modifier.width(8.dp))
                    Text(if (busy) "IMPORTANDO..." else "IMPORTAR PÁGINA WEB (ZIP)")
                }
                Text("MIS PROYECTOS", color = Muted, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                if (projects.isEmpty()) {
                    Surface(color = Panel, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Default.Language, null, tint = Blue, modifier = Modifier.size(38.dp))
                            Spacer(Modifier.height(10.dp))
                            Text("Todavía no tienes páginas", color = Color.White, fontWeight = FontWeight.SemiBold)
                            Text("Importa un ZIP que contenga index.html", color = Muted, fontSize = 12.sp)
                        }
                    }
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(projects, key = { it.id }) { project ->
                            val running = HostingRegistry.isRunning(project.id)
                            val error = HostingRegistry.error(project.id)
                            ProjectCard(
                                project, running, error,
                                onStart = {
                                    val intent = Intent(context, HostingService::class.java).apply {
                                        action = HostingService.START
                                        putExtra(HostingService.EXTRA_ID, project.id)
                                        putExtra(HostingService.EXTRA_NAME, project.name)
                                        putExtra(HostingService.EXTRA_PORT, project.port)
                                    }
                                    if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent) else context.startService(intent)
                                    refresh++
                                },
                                onStop = {
                                    context.startService(Intent(context, HostingService::class.java).apply {
                                        action = HostingService.STOP
                                        putExtra(HostingService.EXTRA_ID, project.id)
                                    })
                                    refresh++
                                },
                                onDelete = {
                                    HostingRegistry.stop(project.id)
                                    File(context.filesDir, "sites/${project.id}").deleteRecursively()
                                    projects = projects.filterNot { it.id == project.id }
                                    store.save(projects)
                                    refresh++
                                }
                            )
                        }
                    }
                }
                Spacer(Modifier.weight(1f))
                Text("FASE 1 · SERVIDOR LOCAL · PUBLICACIÓN INTERNET EN FASE 2", color = Muted, fontSize = 10.sp)
            }
        }
        if (refresh >= 0) { /* fuerza recomposición del estado de servidores */ }
        message?.let { msg ->
            AlertDialog(
                onDismissRequest = { message = null },
                confirmButton = { TextButton(onClick = { message = null }) { Text("ACEPTAR") } },
                title = { Text("Nexora PocketHost") },
                text = { Text(msg) }
            )
        }
    }
}

@Composable
private fun Metric(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(color = Panel, shape = RoundedCornerShape(16.dp), modifier = modifier) {
        Column(Modifier.padding(16.dp)) {
            Text(label, color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            Text(value, color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun ProjectCard(
    project: SiteProject,
    running: Boolean,
    error: String?,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(color = Panel, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(color = Color(0xFF1D3554), shape = RoundedCornerShape(12.dp)) {
                    Icon(Icons.Default.Language, null, tint = Blue, modifier = Modifier.padding(11.dp))
                }
                Spacer(Modifier.width(11.dp))
                Column(Modifier.weight(1f)) {
                    Text(project.name, color = Color.White, fontWeight = FontWeight.SemiBold)
                    Text("Puerto ${project.port}", color = Muted, fontSize = 11.sp)
                }
                Text(if (running) "EN LÍNEA" else "DETENIDO",
                    color = if (running) Color(0xFF65D6A5) else Color(0xFFFFBE83),
                    fontSize = 9.sp, fontWeight = FontWeight.Bold)
            }
            Text("http://127.0.0.1:${project.port}", color = Muted, fontSize = 12.sp)
            if (error != null) Text(error, color = Color(0xFFFF8585), fontSize = 11.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = if (running) onStop else onStart, modifier = Modifier.weight(1f)) {
                    Icon(if (running) Icons.Default.Stop else Icons.Default.PlayArrow, null)
                    Spacer(Modifier.width(5.dp)); Text(if (running) "DETENER" else "INICIAR")
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Default.Delete, contentDescription = "Eliminar proyecto", tint = Color(0xFFFF8585))
                }
            }
        }
    }
}

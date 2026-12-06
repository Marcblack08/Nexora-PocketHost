package com.nexora.pockethost

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private val Bg = Color(0xFF080D18)
private val Panel = Color(0xFF131C2C)
private val PanelAlt = Color(0xFF1C2940)
private val Purple = Color(0xFF7651D1)
private val Cyan = Color(0xFF57DEF1)
private val Muted = Color(0xFFB5C3D8)
private val Green = Color(0xFF6EE7B7)
private val Danger = Color(0xFFFF8585)

private enum class Screen(val label: String) {
    HOME("Inicio"), PROJECTS("Proyectos"), NETWORK("Red"), STATS("Estadísticas"), SETTINGS("Ajustes")
}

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
    var screen by rememberSaveable { mutableStateOf(Screen.HOME) }
    BackHandler(enabled = screen != Screen.HOME) { screen = Screen.HOME }
    val intro = remember { Animatable(0.94f) }
    LaunchedEffect(Unit) { intro.animateTo(1f, tween(420, easing = FastOutSlowInEasing)) }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    var deleteTarget by remember { mutableStateOf<SiteProject?>(null) }
    var projectNameInput by remember { mutableStateOf("") }
    var showNameDialog by remember { mutableStateOf(false) }
    var externalHost by remember { mutableStateOf(DirectAccessSettingsStore.loadHost(context)) }
    var hostDraft by remember { mutableStateOf(externalHost) }
    var portMappingMessage by remember { mutableStateOf<String?>(null) }
    var mappingBusy by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        val handler = Handler(Looper.getMainLooper())
        HostingRegistry.setListener { handler.post { refresh++ } }
        onDispose { HostingRegistry.setListener(null) }
    }
    LaunchedEffect(screen) {
        while (true) {
            if (screen != Screen.SETTINGS) refresh++
            delay(2000L)
        }
    }

    val addresses by produceState(initialValue = emptyList<NetworkAddress>(), context) {
        while (true) {
            value = withContext(Dispatchers.IO) { NetworkAddressProvider.addresses() }
            delay(8000L)
        }
    }
    val profile by produceState(initialValue = remember { DeviceProfileProvider.read(context) }, context) {
        while (true) {
            value = withContext(Dispatchers.IO) { DeviceProfileProvider.read(context) }
            delay(8000L)
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) scope.launch {
            busy = true
            try {
                val project = withContext(Dispatchers.IO) {
                    ZipSiteImporter.import(context, uri, projectNameInput)
                }
                projects = projects + project
                store.save(projects)
                projectNameInput = ""
                screen = Screen.PROJECTS
                message = "Proyecto importado. Pulsa INICIAR para servirlo desde este teléfono. La dirección LAN aparece en la tarjeta."
            } catch (e: Exception) {
                message = e.message ?: "No se pudo importar el ZIP."
            } finally {
                busy = false
            }
        }
    }

    fun importZip() {
        projectNameInput = ""
        showNameDialog = true
    }

    fun startProject(project: SiteProject) {
        val intent = Intent(context, HostingService::class.java).apply {
            action = HostingService.START
            putExtra(HostingService.EXTRA_ID, project.id)
            putExtra(HostingService.EXTRA_NAME, project.name)
            putExtra(HostingService.EXTRA_PORT, project.port)
        }
        try {
            if (android.os.Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent)
            else context.startService(intent)
        } catch (e: Exception) {
            message = e.message ?: "No se pudo iniciar el servidor."
        }
    }

    fun stopProject(project: SiteProject) {
        context.startService(Intent(context, HostingService::class.java).apply {
            action = HostingService.STOP
            putExtra(HostingService.EXTRA_ID, project.id)
        })
    }

    fun openLocal(project: SiteProject) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("http://127.0.0.1:" + project.port)))
        } catch (_: Exception) {
            message = "No se encontró un navegador."
        }
    }

    fun directLink(project: SiteProject): String? {
        DirectAccessSettingsStore.directUrl(project, externalHost)?.let { return it }
        return addresses.firstOrNull { it.isPublicRoutable }?.url(project.port)
    }

    fun shareProject(project: SiteProject) {
        val link = directLink(project)
        if (link == null) {
            message = "No hay una IP pública disponible. Revisa la pestaña Red. Para IPv4 debes configurar una IP pública y abrir el puerto en el router; si tu operador usa CGNAT no se podrá entrar directamente."
            return
        }
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, project.name)
            putExtra(Intent.EXTRA_TEXT, link)
        }
        context.startActivity(Intent.createChooser(send, "Compartir dirección directa"))
    }

    fun removeProject(project: SiteProject) {
        HostingRegistry.stop(project.id)
        File(context.filesDir, "sites/" + project.id).deleteRecursively()
        projects = projects.filterNot { it.id == project.id }
        store.save(projects)
        deleteTarget = null
        refresh++
    }

    MaterialTheme(colorScheme = darkColorScheme(
        primary = Purple, secondary = Cyan, background = Bg, surface = Panel,
        onPrimary = Color.White, onBackground = Color.White, onSurface = Color.White
    )) {
        Scaffold(
            containerColor = Bg,
            bottomBar = {
                NavigationBar(containerColor = Color(0xFF101827), contentColor = Muted) {
                    listOf(Screen.HOME, Screen.PROJECTS, Screen.NETWORK, Screen.STATS, Screen.SETTINGS).forEach { item ->
                        val icon = when (item) {
                            Screen.HOME -> Icons.Default.Home
                            Screen.PROJECTS -> Icons.Default.Folder
                            Screen.NETWORK -> Icons.Default.Wifi
                            Screen.STATS -> Icons.Default.BarChart
                            Screen.SETTINGS -> Icons.Default.Settings
                        }
                        NavigationBarItem(
                            selected = screen == item,
                            onClick = { screen = item },
                            icon = { Icon(icon, item.label) },
                            label = { Text(item.label, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = Cyan, selectedTextColor = Color(0xFFE9D5FF),
                                indicatorColor = PanelAlt, unselectedIconColor = Muted, unselectedTextColor = Muted
                            )
                        )
                    }
                }
            }
        ) { padding ->
            Column(
                Modifier.fillMaxSize().padding(padding)
                    .background(Brush.verticalGradient(listOf(Color(0xFF101C32), Bg, Bg)))
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("NEXORA DIGITAL", color = Cyan, fontSize = 11.sp, letterSpacing = 2.sp, fontWeight = FontWeight.Bold)
                        Text("PocketHost", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.graphicsLayer { scaleX = intro.value; scaleY = intro.value; alpha = intro.value })
                    }
                    Surface(onClick = { screen = Screen.NETWORK }, color = PanelAlt, shape = CircleShape) {
                        Icon(Icons.Default.WifiTethering, "Diagnóstico de red", tint = Cyan, modifier = Modifier.padding(14.dp).size(22.dp))
                    }
                }

                Crossfade(targetState = screen, animationSpec = tween(140), modifier = Modifier.weight(1f), label = "screen") { destination ->
                when (destination) {
                    Screen.HOME -> HomeScreen(
                        projects, addresses, profile, externalHost, busy, refresh,
                        ::importZip, { screen = Screen.PROJECTS }, ::startProject, ::stopProject,
                        { deleteTarget = it }, ::openLocal, ::shareProject, { screen = Screen.NETWORK }
                    )
                    Screen.PROJECTS -> ProjectsScreen(
                        projects, addresses, externalHost, busy, refresh, ::importZip,
                        ::startProject, ::stopProject, { deleteTarget = it }, ::openLocal, ::shareProject
                    )
                    Screen.NETWORK -> NetworkScreen(
                        addresses, externalHost, projects, mappingBusy, portMappingMessage, refresh,
                        { screen = Screen.SETTINGS },
                        { project ->
                            if (!HostingRegistry.isRunning(project.id)) {
                                portMappingMessage = "Primero inicia el proyecto para que el puerto TCP tenga un servicio escuchando."
                            } else {
                                mappingBusy = true
                                portMappingMessage = "Buscando router UPnP/NAT-PMP y solicitando el mapeo TCP..."
                                scope.launch {
                                    val result = withContext(Dispatchers.IO) {
                                        NetworkPortMapper.mapTcpPort(context, project.port, 3600)
                                    }
                                    mappingBusy = false
                                    portMappingMessage = buildString {
                                        append(result.message)
                                        append("\nProtocolo: ").append(result.protocol)
                                        result.gateway?.let { append("\nRouter: ").append(it) }
                                        result.localAddress?.let { append("\nTeléfono: ").append(it) }
                                        result.externalAddress?.let { append("\nIP externa: ").append(it) }
                                        result.externalPort?.let { append("\nPuerto externo TCP: ").append(it) }
                                        append("\nLa regla tiene una duración solicitada de 1 hora. Comprueba el acceso desde otra red.")
                                    }
                                }
                            }
                        },
                        { project ->
                            mappingBusy = true
                            scope.launch {
                                val result = withContext(Dispatchers.IO) {
                                    NetworkPortMapper.removeTcpPort(context, project.port)
                                }
                                mappingBusy = false
                                portMappingMessage = result.message
                            }
                        }
                    )
                    Screen.STATS -> StatsScreen(projects, refresh)
                    Screen.SETTINGS -> SettingsScreen(
                        hostDraft, { hostDraft = it }, {
                            try {
                                DirectAccessSettingsStore.saveHost(context, hostDraft)
                                externalHost = DirectAccessSettingsStore.loadHost(context)
                                hostDraft = externalHost
                                message = "Configuración de dirección directa guardada."
                            } catch (e: Exception) {
                                message = e.message ?: "Dirección no válida."
                            }
                        }, profile
                    )
                }
                }
            }
        }

        deleteTarget?.let { project ->
            AlertDialog(
                onDismissRequest = { deleteTarget = null },
                title = { Text("Eliminar proyecto") },
                text = { Text("Se borrarán los archivos de " + project.name + ". Esta acción no se puede deshacer.") },
                confirmButton = { TextButton(onClick = { removeProject(project) }) { Text("ELIMINAR", color = Danger) } },
                dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("CANCELAR") } },
                containerColor = Panel
            )
        }

        if (showNameDialog) {
            AlertDialog(
                onDismissRequest = { showNameDialog = false },
                title = { Text("Nombre de tu página") },
                text = {
                    Column {
                        Text("Elige cómo se llamará el proyecto en PocketHost. La app asignará un puerto y un alias interno.", color = Muted, fontSize = 12.sp)
                        Spacer(Modifier.height(9.dp))
                        OutlinedTextField(
                            value = projectNameInput,
                            onValueChange = { projectNameInput = it.take(60) },
                            singleLine = true,
                            label = { Text("Nombre del proyecto") },
                            placeholder = { Text("Ej. Mi tienda online") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (projectNameInput.isNotBlank()) {
                            Text(
                                ProjectAddress.internalAlias(ProjectAddress.slugify(projectNameInput)),
                                color = Cyan, fontWeight = FontWeight.Bold, fontSize = 12.sp
                            )
                            Text("Alias local; no es un dominio de Internet.", color = Muted, fontSize = 9.sp)
                        }
                    }
                },
                confirmButton = {
                    TextButton(
                        enabled = projectNameInput.isNotBlank(),
                        onClick = {
                            showNameDialog = false
                            picker.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream"))
                        }
                    ) { Text("SELECCIONAR ZIP") }
                },
                dismissButton = { TextButton(onClick = { showNameDialog = false }) { Text("CANCELAR") } },
                containerColor = Panel
            )
        }

        message?.let { msg ->
            AlertDialog(
                onDismissRequest = { message = null },
                confirmButton = { TextButton(onClick = { message = null }) { Text("ACEPTAR") } },
                title = { Text("Nexora PocketHost") }, text = { Text(msg) }, containerColor = Panel
            )
        }
    }
}

@Composable
private fun HomeScreen(
    projects: List<SiteProject>,
    addresses: List<NetworkAddress>,
    profile: DeviceProfile,
    externalHost: String,
    busy: Boolean,
    refresh: Int,
    onImport: () -> Unit,
    onProjects: () -> Unit,
    onStart: (SiteProject) -> Unit,
    onStop: (SiteProject) -> Unit,
    onDelete: (SiteProject) -> Unit,
    onOpen: (SiteProject) -> Unit,
    onShare: (SiteProject) -> Unit,
    onNetwork: () -> Unit
) {
    val online = projects.count { HostingRegistry.isRunning(it.id) }
    val active = projects.sumOf { HostingStats.snapshot(it.id).activeConnections }
    val requests = projects.sumOf { HostingStats.snapshot(it.id).totalRequests }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 17.dp, vertical = 5.dp)) {
        HeroCard(online)
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Metric("PROYECTOS", projects.size.toString(), Icons.Default.Folder, Modifier.weight(1f))
            Metric("EN LÍNEA", online.toString(), Icons.Default.Dns, Modifier.weight(1f))
            Metric("CONEXIONES", active.toString(), Icons.Default.People, Modifier.weight(1f))
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Metric("SOLICITUDES", requests.toString(), Icons.Default.BarChart, Modifier.weight(1f))
            Metric("RAM LIBRE", profile.availableMemoryMb.toString() + " MB", Icons.Default.Memory, Modifier.weight(1f))
        }
        Spacer(Modifier.height(13.dp))
        Surface(
            onClick = onImport, enabled = !busy, color = PanelAlt,
            shape = RoundedCornerShape(18.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF8055AD)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(Modifier.padding(15.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(46.dp).clip(RoundedCornerShape(14.dp)).background(Brush.linearGradient(listOf(Purple, Cyan))), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.FolderZip, null, tint = Bg, modifier = Modifier.size(26.dp))
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(if (busy) "IMPORTANDO ZIP..." else "IMPORTAR PÁGINA WEB", fontWeight = FontWeight.Bold)
                    Text("Nombre del proyecto · ZIP · alojamiento local", color = Muted, fontSize = 9.sp)
                }
                Icon(Icons.Default.AddCircle, null, tint = Cyan, modifier = Modifier.size(25.dp))
            }
        }
        Section("MIS PROYECTOS", "VER TODOS", onProjects)
        if (projects.isEmpty()) EmptyProjects()
        projects.take(2).forEach { p ->
            ProjectCard(p, addresses, externalHost, HostingRegistry.isRunning(p.id), HostingRegistry.error(p.id),
                { onStart(p) }, { onStop(p) }, { onDelete(p) }, { onOpen(p) }, { onShare(p) })
        }
        NetworkSummary(addresses, externalHost, onNetwork)
        DeviceSummary(profile)
        Spacer(Modifier.height(15.dp))
    }
}

@Composable
private fun HeroCard(online: Int? = null) {
    val shape = RoundedCornerShape(26.dp)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = shape,
        color = Panel,
        border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF344A68))
    ) {
        Row(
            Modifier.background(Brush.linearGradient(listOf(Color(0xFF25264D), Color(0xFF152C46), Color(0xFF10333E))))
                .padding(horizontal = 20.dp, vertical = 24.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(if ((online ?: 0) > 0) Green else Cyan))
                    Text(if (online == null) "INFRAESTRUCTURA LOCAL" else if (online > 0) "$online SITIOS ACTIVOS" else "SERVIDOR LISTO", color = Cyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
                Text("Tu teléfono.\nTu servidor.", color = Color.White, fontSize = 29.sp, lineHeight = 32.sp, fontWeight = FontWeight.ExtraBold)
                Text("Alojamiento directo, bajo tu control.", color = Muted, fontSize = 13.sp, lineHeight = 18.sp)
            }
            Nexo(Modifier.width(100.dp).height(120.dp))
        }
    }
}

@Composable
private fun Nexo(modifier: Modifier = Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Box(Modifier.size(98.dp).clip(CircleShape).background(Brush.radialGradient(listOf(Color(0x6655DDF7), Color.Transparent))))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(9.dp).height(34.dp).clip(RoundedCornerShape(8.dp)).background(Cyan))
            Spacer(Modifier.width(3.dp))
            Box(
                Modifier.width(80.dp).height(98.dp).shadow(9.dp, RoundedCornerShape(26.dp))
                    .background(Brush.linearGradient(listOf(Color.White, Color(0xFFB9C4E8), Color(0xFF777CA8))), RoundedCornerShape(26.dp))
                    .padding(9.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(Modifier.fillMaxSize().clip(RoundedCornerShape(20.dp)).background(Brush.linearGradient(listOf(Color(0xFF070B20), Color(0xFF1B2147))))) {
                    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(10.dp, 15.dp).clip(CircleShape).background(Cyan))
                        Spacer(Modifier.width(14.dp))
                        Box(Modifier.size(10.dp, 15.dp).clip(CircleShape).background(Cyan))
                    }
                    Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 11.dp).width(18.dp).height(4.dp).clip(CircleShape).background(Purple))
                }
            }
            Spacer(Modifier.width(3.dp))
            Box(Modifier.width(9.dp).height(34.dp).clip(RoundedCornerShape(8.dp)).background(Brush.verticalGradient(listOf(Cyan, Purple))))
        }
    }
}

@Composable
private fun Metric(label: String, value: String, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier = Modifier) {
    Surface(color = Panel, shape = RoundedCornerShape(15.dp), border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF302A50)), modifier = modifier) {
        Column(Modifier.padding(10.dp)) {
            Icon(icon, null, tint = Cyan, modifier = Modifier.size(18.dp))
            Spacer(Modifier.height(5.dp))
            Text(value, color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(label, color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Medium, maxLines = 2)
        }
    }
}

@Composable
private fun Section(title: String, action: String? = null, onAction: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = Color(0xFFE6E0F7), fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.weight(1f))
        if (action != null && onAction != null) Text(action, color = Cyan, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clickable(onClick = onAction).padding(vertical = 12.dp, horizontal = 4.dp))
    }
}

@Composable
private fun ProjectCard(
    project: SiteProject,
    addresses: List<NetworkAddress>,
    externalHost: String,
    running: Boolean,
    error: String?,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onDelete: () -> Unit,
    onOpen: () -> Unit,
    onShare: () -> Unit
) {
    val lan = addresses.firstOrNull { !it.isPublicRoutable }
    val direct = DirectAccessSettingsStore.directUrl(project, externalHost)
        ?: addresses.firstOrNull { it.isPublicRoutable }?.url(project.port)
    Surface(color = Panel, shape = RoundedCornerShape(18.dp), border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF302A50)), modifier = Modifier.fillMaxWidth().padding(bottom = 9.dp)) {
        Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Language, null, tint = Cyan, modifier = Modifier.size(27.dp))
                Spacer(Modifier.width(9.dp))
                Column(Modifier.weight(1f)) {
                    Text(project.name, color = Color.White, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(ProjectAddress.internalAlias(project.slug) + " · Puerto " + project.port, color = Muted, fontSize = 9.sp)
                }
                Surface(color = if (running) Color(0xFF123B35) else Color(0xFF382447), shape = CircleShape) {
                    Text(if (running) "ACTIVO" else "DETENIDO", color = if (running) Green else Color(0xFFE9B9FF), fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
                }
            }
            SmallUrl("Este teléfono", "http://127.0.0.1:" + project.port, Purple)
            if (lan != null) SmallUrl("Otros equipos en la misma red", lan.url(project.port), Cyan)
            if (direct != null) SmallUrl("Acceso directo externo · sin verificar", direct, Green)
            else Text("Internet mundial: no hay IP pública directa configurada.", color = Muted, fontSize = 9.sp)
            if (error != null) Text(error, color = Danger, fontSize = 10.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = if (running) onStop else onStart, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = if (running) Color(0xFF4A315F) else Purple), shape = RoundedCornerShape(11.dp), contentPadding = PaddingValues(horizontal = 7.dp)) {
                    Icon(if (running) Icons.Default.Stop else Icons.Default.PlayArrow, null)
                    Spacer(Modifier.width(3.dp))
                    Text(if (running) "DETENER" else "INICIAR", fontSize = 10.sp)
                }
                IconButton(onClick = onOpen, enabled = running) { Icon(Icons.Default.OpenInBrowser, "Abrir sitio local") }
                if (direct != null) IconButton(onClick = onShare, enabled = running) { Icon(Icons.Default.Share, "Compartir dirección externa", tint = if (running) Cyan else Muted) }
                IconButton(onClick = onDelete) { Icon(Icons.Default.DeleteOutline, "Eliminar", tint = Danger) }
            }
        }
    }
}

@Composable
private fun SmallUrl(label: String, url: String, color: Color) {
    val clipboard = LocalClipboardManager.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(label, color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Medium)
            Text(url, color = color, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        IconButton(onClick = { clipboard.setText(AnnotatedString(url)) }) {
            Icon(Icons.Default.ContentCopy, "Copiar dirección", tint = Muted, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun ProjectsScreen(
    projects: List<SiteProject>,
    addresses: List<NetworkAddress>,
    externalHost: String,
    busy: Boolean,
    refresh: Int,
    onImport: () -> Unit,
    onStart: (SiteProject) -> Unit,
    onStop: (SiteProject) -> Unit,
    onDelete: (SiteProject) -> Unit,
    onOpen: (SiteProject) -> Unit,
    onShare: (SiteProject) -> Unit
) {
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Section("TODOS MIS PROYECTOS")
        Button(onClick = onImport, enabled = !busy, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Purple)) {
            Icon(Icons.Default.Add, null)
            Spacer(Modifier.width(6.dp))
            Text(if (busy) "IMPORTANDO..." else "IMPORTAR ARCHIVO ZIP")
        }
        Spacer(Modifier.height(9.dp))
        if (projects.isEmpty()) EmptyProjects()
        else LazyColumn(verticalArrangement = Arrangement.spacedBy(7.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
            items(projects, key = { it.id }) { project ->
                ProjectCard(
                    project, addresses, externalHost, HostingRegistry.isRunning(project.id), HostingRegistry.error(project.id),
                    { onStart(project) }, { onStop(project) }, { onDelete(project) }, { onOpen(project) }, { onShare(project) }
                )
            }
        }
    }
}

@Composable
private fun NetworkScreen(
    addresses: List<NetworkAddress>,
    externalHost: String,
    projects: List<SiteProject>,
    mappingBusy: Boolean,
    mappingMessage: String?,
    refresh: Int,
    onSettings: () -> Unit,
    onMapPort: (SiteProject) -> Unit,
    onRemovePort: (SiteProject) -> Unit
) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(17.dp)) {
        HeroCard()
        Section("DIRECCIONES DEL TELÉFONO")
        if (addresses.isEmpty()) InfoCard("Sin direcciones de red", "Conecta el teléfono a Wi-Fi o datos móviles y vuelve a esta pantalla.")
        addresses.forEach { address ->
            Surface(color = Panel, shape = RoundedCornerShape(13.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 7.dp)) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(address.label, color = Muted, fontSize = 9.sp)
                    Text(address.address, color = if (address.isPublicRoutable) Green else Cyan, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Text("Interfaz: " + address.interfaceName + " · " + address.networkType, color = Muted, fontSize = 9.sp)
                    Text(address.recommendation, color = Color(0xFFE9D5FF), fontSize = 10.sp)
                }
            }
        }
        Section("MAPEO AUTOMÁTICO DEL ROUTER")
        InfoCard("UPnP IGD / NAT-PMP", "Solo se usa en Wi-Fi y únicamente después de pulsar el botón. Solicita al router una regla TCP temporal de 1 hora. No se contacta con servidores externos ni se crea un túnel. Algunos routers desactivan estas funciones.")
        projects.forEach { project ->
            Surface(color = Panel, shape = RoundedCornerShape(13.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text(project.name + " · TCP " + project.port, color = Color.White, fontWeight = FontWeight.Bold)
                    Text(if (HostingRegistry.isRunning(project.id)) "Servidor activo" else "Servidor detenido: inicia el proyecto antes de abrir el puerto.", color = Muted, fontSize = 10.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { onMapPort(project) }, enabled = !mappingBusy && HostingRegistry.isRunning(project.id), modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = Purple)) {
                            Text("ABRIR TCP EN ROUTER", fontSize = 9.sp)
                        }
                        OutlinedButton(onClick = { onRemovePort(project) }, enabled = !mappingBusy, modifier = Modifier.weight(1f)) {
                            Text("CERRAR REGLA", fontSize = 9.sp)
                        }
                    }
                }
            }
        }
        if (mappingBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
        mappingMessage?.let { InfoCard("Resultado del router", it) }
        Section("ACCESO DESDE OTROS PAÍSES")
        InfoCard("IPv4 pública", "Si el router tiene IPv4 pública y acepta la regla TCP, el acceso directo puede funcionar. Si la WAN del router está en 10/8, 172.16/12, 192.168/16 o 100.64/10, puede existir doble NAT o CGNAT.")
        InfoCard("IPv6 global", "Usa una IPv6 global unicast y permite el puerto TCP en el firewall IPv6 del router y del operador. UPnP/NAT-PMP IPv4 no abre automáticamente el firewall IPv6.")
        InfoCard("CGNAT", "El mapeo del router doméstico no atraviesa el CGNAT del operador. Solicita IPv4 pública o conectividad IPv6 entrante a tu proveedor.")
        InfoCard("Prueba real", "La respuesta UPnP/NAT-PMP solo confirma que el router aceptó la regla. No demuestra que el puerto sea accesible desde Internet. Prueba desde otro teléfono usando datos móviles de otro operador.")
        Button(onClick = onSettings, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Purple)) {
            Icon(Icons.Default.Settings, null)
            Spacer(Modifier.width(6.dp))
            Text("CONFIGURAR DIRECCIÓN EXTERNA")
        }
        Spacer(Modifier.height(9.dp))
        Text("Conexión directa únicamente: sin nube, proxy, túnel ni hosting de terceros.", color = Muted, fontSize = 10.sp)
    }
}

@Composable
private fun StatsScreen(projects: List<SiteProject>, refresh: Int) {
    val snapshots = projects.map { it to HostingStats.snapshot(it.id) }
    val totalActive = snapshots.sumOf { it.second.activeConnections }
    val totalRequests = snapshots.sumOf { it.second.totalRequests }
    val totalClients = snapshots.sumOf { it.second.uniqueClients }
    val totalBytes = snapshots.sumOf { it.second.bytesServed }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(17.dp)) {
        HeroCard()
        Section("ESTADÍSTICAS EN VIVO")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Metric("EN CURSO", totalActive.toString(), Icons.Default.People, Modifier.weight(1f))
            Metric("SOLICITUDES", totalRequests.toString(), Icons.Default.BarChart, Modifier.weight(1f))
        }
        Spacer(Modifier.height(7.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Metric("IP ÚNICAS*", totalClients.toString(), Icons.Default.Public, Modifier.weight(1f))
            Metric("TRANSFERENCIA", formatBytes(totalBytes), Icons.Default.DataUsage, Modifier.weight(1f))
        }
        Text("* IP distintas durante esta sesión; no representa necesariamente personas únicas.", color = Muted, fontSize = 9.sp)
        Section("POR PROYECTO")
        if (snapshots.isEmpty()) EmptyProjects()
        snapshots.forEach { (project, stats) ->
            Surface(color = Panel, shape = RoundedCornerShape(15.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(project.name, fontWeight = FontWeight.Bold, color = Color.White)
                    Text(stats.activeConnections.toString() + " conexiones activas · " + stats.totalRequests + " solicitudes", color = Cyan, fontSize = 10.sp)
                    Text(stats.uniqueClients.toString() + " IP distintas · " + formatBytes(stats.bytesServed) + " transferidos", color = Muted, fontSize = 10.sp)
                    Text(String.format(java.util.Locale.US, "%.2f", stats.requestsPerSecond) + " solicitudes/seg · 404: " + stats.notFoundResponses + " · rechazadas por carga: " + stats.overloadResponses, color = Muted, fontSize = 9.sp)
                    if (stats.topPaths.isNotEmpty()) {
                        Text("PÁGINAS MÁS SOLICITADAS", color = Color(0xFFD8B4FE), fontSize = 8.sp, fontWeight = FontWeight.Bold)
                        stats.topPaths.forEach { item ->
                            Row(Modifier.fillMaxWidth()) {
                                Text(item.first, color = Muted, fontSize = 9.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(item.second.toString(), color = Cyan, fontSize = 9.sp)
                            }
                        }
                    }
                    Text("Activo: " + (stats.uptimeSeconds / 60) + " min", color = Muted, fontSize = 8.sp)
                }
            }
        }
        Text("Los contadores se guardan en memoria mientras el servidor está ejecutándose; se reinician al detenerlo o reiniciar la app.", color = Muted, fontSize = 9.sp)
    }
}

@Composable
private fun SettingsScreen(
    hostDraft: String,
    onHostChange: (String) -> Unit,
    onSave: () -> Unit,
    profile: DeviceProfile
) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(17.dp)) {
        Section("IP PÚBLICA / HOST EXTERNO")
        Surface(color = Panel, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text("IPv4 pública, IPv6 o host (opcional)", color = Color.White, fontWeight = FontWeight.Bold)
                Text("Introduce una IPv4 pública sin protocolo ni puerto. También puedes dejarlo vacío. La app no consulta servicios externos para descubrir tu IP.", color = Muted, fontSize = 10.sp)
                OutlinedTextField(
                    value = hostDraft,
                    onValueChange = onHostChange,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("IP pública o host") },
                    placeholder = { Text("Ej. 203.0.113.10") }
                )
                Button(onClick = onSave, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Purple)) {
                    Icon(Icons.Default.Save, null)
                    Spacer(Modifier.width(6.dp))
                    Text("GUARDAR DIRECCIÓN")
                }
            }
        }
        Section("CAPACIDAD DEL DISPOSITIVO")
        Surface(color = Panel, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                InfoValue("Perfil", if (profile.lowRamDevice) "RAM reducida" else "Estándar")
                InfoValue("RAM total", profile.totalMemoryMb.toString() + " MB")
                InfoValue("RAM disponible", profile.availableMemoryMb.toString() + " MB")
                InfoValue("CPU lógica", profile.processors.toString())
                InfoValue("Conexiones de trabajo por sitio", profile.recommendedConnections.toString())
                InfoValue("Sitios simultáneos recomendados", profile.recommendedSites.toString())
                InfoValue("Batería", profile.batteryPercent?.let { it.toString() + "%" } ?: "No disponible")
            }
        }
        Section("SEGURIDAD Y LIMITACIONES")
        InfoCard("Solo sitios estáticos", "HTML, CSS, JavaScript, imágenes, fuentes y documentos. No se ejecuta PHP, Node.js ni bases de datos.")
        InfoCard("HTTP sin cifrado", "No publiques contraseñas, formularios privados ni información sensible. HTTPS público confiable requiere dominio y certificado; esta versión no depende de un tercero para servir los archivos.")
        InfoCard("El teléfono debe permanecer encendido", "El servidor utiliza CPU, RAM, batería y datos. Android puede detener servicios por ahorro de energía. El modo ligero limita las conexiones para proteger equipos antiguos.")
        InfoCard("Acceso mundial no garantizado", "CGNAT, firewall del operador, router y reglas de IPv6 pueden bloquear las conexiones entrantes aunque el servidor muestre EN LÍNEA.")
    }
}

@Composable
private fun NetworkSummary(addresses: List<NetworkAddress>, externalHost: String, onClick: () -> Unit) {
    Surface(color = Color(0xFF14243A), shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().padding(top = 8.dp).clickable(onClick = onClick)) {
        Column(Modifier.padding(13.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Wifi, null, tint = Cyan)
                Spacer(Modifier.width(8.dp))
                Text("RED DEL TELÉFONO", color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text("VER →", color = Cyan, fontSize = 9.sp)
            }
            Text(addresses.firstOrNull()?.address ?: "No se detectó dirección de red", color = Muted, fontSize = 10.sp)
            Text(if (externalHost.isBlank()) "Internet: requiere IP pública accesible" else "Host externo: " + externalHost, color = Color(0xFFE9D5FF), fontSize = 9.sp)
        }
    }
}

@Composable
private fun DeviceSummary(profile: DeviceProfile) {
    Surface(color = Panel, shape = RoundedCornerShape(15.dp), modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Column(Modifier.padding(12.dp)) {
            Text("RENDIMIENTO ADAPTABLE", color = Color(0xFFD8B4FE), fontSize = 9.sp, fontWeight = FontWeight.Bold)
            Text((if (profile.lowRamDevice) "Modo ligero" else "Modo estándar") + " · " + profile.recommendedConnections + " conexiones máximas por sitio", color = Muted, fontSize = 10.sp)
        }
    }
}

@Composable
private fun InfoCard(title: String, body: String) {
    Surface(color = Panel, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        Column(Modifier.padding(12.dp)) {
            Text(title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(3.dp))
            Text(body, color = Muted, fontSize = 13.sp, lineHeight = 19.sp)
        }
    }
}

@Composable
private fun InfoValue(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Muted, fontSize = 12.sp, modifier = Modifier.weight(1f))
        Text(value, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun EmptyProjects() {
    Surface(color = Panel, shape = RoundedCornerShape(17.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Default.FolderOff, null, tint = Purple, modifier = Modifier.size(34.dp))
            Spacer(Modifier.height(8.dp))
            Text("Todavía no tienes páginas", color = Color.White, fontWeight = FontWeight.SemiBold)
            Text("Importa un ZIP con index.html en la raíz.", color = Muted, fontSize = 13.sp)
        }
    }
}

package com.nexora.pockethost

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private val Bg = Color(0xFF090817)
private val Panel = Color(0xFF17162E)
private val PanelAlt = Color(0xFF211A3B)
private val Purple = Color(0xFFA855F7)
private val Cyan = Color(0xFF22D3EE)
private val Muted = Color(0xFFAAA8C8)
private val Green = Color(0xFF6EE7B7)
private val Danger = Color(0xFFFF8585)

private enum class Screen(val label: String) {
    HOME("Inicio"), PROJECTS("Proyectos"), SERVER("Servidor"), PUBLISH("Publicar"), SETTINGS("Ajustes")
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
    var screen by remember { mutableStateOf(Screen.HOME) }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    var deleteTarget by remember { mutableStateOf<SiteProject?>(null) }
    var projectNameInput by remember { mutableStateOf("") }
    var showNameDialog by remember { mutableStateOf(false) }
    var cloudflareTokenInput by remember { mutableStateOf("") }
    var hasCloudflareToken by remember { mutableStateOf(CloudflareTokenStore.hasToken(context)) }
    var publishingProjectId by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
        HostingRegistry.setListener { mainHandler.post { refresh++ } }
        onDispose { HostingRegistry.setListener(null) }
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
                screen = Screen.PROJECTS
                projectNameInput = ""
                message = "Proyecto importado. Se generó su dirección pública; publícalo en Cloudflare para que otras personas puedan verlo."
            } catch (e: Exception) {
                message = e.message ?: "No se pudo importar el ZIP."
            } finally { busy = false }
        }
    }

    fun importZip() {
        projectNameInput = ""
        showNameDialog = true
    }

    fun publishProject(project: SiteProject) {
        val token = CloudflareTokenStore.load(context)
        if (token.isNullOrBlank()) {
            screen = Screen.SETTINGS
            message = "Configura primero tu token de Cloudflare en Ajustes."
            return
        }
        scope.launch {
            publishingProjectId = project.id
            try {
                val url = withContext(Dispatchers.IO) {
                    CloudflarePublisher.publish(
                        project,
                        File(context.filesDir, "sites/${project.id}"),
                        token
                    )
                }
                projects = projects.map { item ->
                    if (item.id == project.id) item.copy(published = true) else item
                }
                store.save(projects)
                message = "Página publicada correctamente.\\n$url"
            } catch (e: Exception) {
                message = e.message ?: "No se pudo publicar el proyecto en Cloudflare."
            } finally {
                publishingProjectId = null
            }
        }
    }

    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Purple, secondary = Cyan, background = Bg, surface = Panel,
            onPrimary = Color.White, onBackground = Color.White, onSurface = Color.White
        )
    ) {
        Scaffold(
            containerColor = Bg,
            bottomBar = {
                NavigationBar(containerColor = Color(0xFF111025), contentColor = Muted) {
                    listOf(Screen.HOME, Screen.PROJECTS, Screen.SERVER, Screen.PUBLISH, Screen.SETTINGS).forEach { item ->
                        val icon = when (item) {
                            Screen.HOME -> Icons.Default.Home
                            Screen.PROJECTS -> Icons.Default.Folder
                            Screen.SERVER -> Icons.Default.Dns
                            Screen.PUBLISH -> Icons.Default.CloudUpload
                            else -> Icons.Default.Settings
                        }
                        NavigationBarItem(
                            selected = screen == item,
                            onClick = { screen = item },
                            icon = { Icon(icon, contentDescription = item.label) },
                            label = { Text(item.label, fontSize = 10.sp) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = Cyan, selectedTextColor = Color(0xFFE9D5FF),
                                indicatorColor = PanelAlt, unselectedIconColor = Muted, unselectedTextColor = Muted
                            )
                        )
                    }
                }
            },
            snackbarHost = { SnackbarHost(remember { SnackbarHostState() }) }
        ) { padding ->
            Column(
                Modifier.fillMaxSize().padding(padding)
                    .background(Brush.verticalGradient(listOf(Color(0xFF17102C), Bg, Bg)))
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("N E X O R A", color = Color(0xFFD8B4FE), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        Text("PocketHost", color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.ExtraBold)
                    }
                    Surface(color = PanelAlt, shape = CircleShape) {
                        Icon(Icons.Default.WifiTethering, null, tint = Cyan, modifier = Modifier.padding(11.dp).size(21.dp))
                    }
                }

                when (screen) {
                    Screen.HOME -> HomeScreen(
                        projects = projects, refresh = refresh, busy = busy,
                        onImport = ::importZip, onProjects = { screen = Screen.PROJECTS },
                        onServer = { screen = Screen.SERVER },
                        onStart = { startProject(context, it); refresh++ },
                        onStop = { stopProject(context, it); refresh++ },
                        onDelete = { deleteTarget = it },
                        onOpen = { openLocalSite(context, it) },
                        onPublish = { publishProject(it) },
                        onOpenPublic = { openPublicSite(context, it) },
                        onSharePublic = { sharePublicSite(context, it) },
                        publishingProjectId = publishingProjectId
                    )
                    Screen.PROJECTS -> ProjectsScreen(
                        projects = projects, refresh = refresh, busy = busy,
                        onImport = ::importZip,
                        onStart = { startProject(context, it); refresh++ },
                        onStop = { stopProject(context, it); refresh++ },
                        onDelete = { deleteTarget = it },
                        onOpen = { openLocalSite(context, it) },
                        onPublish = { publishProject(it) },
                        onOpenPublic = { openPublicSite(context, it) },
                        onSharePublic = { sharePublicSite(context, it) },
                        publishingProjectId = publishingProjectId
                    )
                    Screen.SERVER -> ServerScreen(projects, refresh,
                        onStart = { startProject(context, it); refresh++ },
                        onStop = { stopProject(context, it); refresh++ },
                        onOpen = { openLocalSite(context, it) })
                    Screen.PUBLISH -> PublishScreen(
                        projects = projects,
                        hasCloudflareToken = hasCloudflareToken,
                        publishingProjectId = publishingProjectId,
                        onPublish = { publishProject(it) },
                        onOpenPublic = { openPublicSite(context, it) },
                        onSharePublic = { sharePublicSite(context, it) },
                        onGoSettings = { screen = Screen.SETTINGS }
                    )
                    Screen.SETTINGS -> SettingsScreen(
                        tokenSaved = hasCloudflareToken,
                        tokenValue = cloudflareTokenInput,
                        onTokenChange = { cloudflareTokenInput = it },
                        onSaveToken = {
                            try {
                                CloudflareTokenStore.save(context, cloudflareTokenInput)
                                cloudflareTokenInput = ""
                                hasCloudflareToken = true
                                message = "Token guardado cifrado en este dispositivo."
                            } catch (e: Exception) {
                                message = e.message ?: "No se pudo guardar el token."
                            }
                        },
                        onRemoveToken = {
                            CloudflareTokenStore.clear(context)
                            hasCloudflareToken = false
                            cloudflareTokenInput = ""
                            message = "Token de Cloudflare eliminado del dispositivo."
                        }
                    )
                }
            }
        }

        if (deleteTarget != null) {
            AlertDialog(
                onDismissRequest = { deleteTarget = null },
                title = { Text("Eliminar proyecto") },
                text = { Text("Se eliminarán los archivos importados de ${deleteTarget?.name}. Esta acción no se puede deshacer.") },
                confirmButton = {
                    TextButton(onClick = {
                        val target = deleteTarget!!
                        HostingRegistry.stop(target.id)
                        File(context.filesDir, "sites/${target.id}").deleteRecursively()
                        projects = projects.filterNot { it.id == target.id }
                        store.save(projects)
                        deleteTarget = null
                        refresh++
                    }) { Text("ELIMINAR", color = Danger) }
                },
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
                        Text(
                            "Escribe el nombre del proyecto. Nexora generará automáticamente la dirección pública.",
                            color = Muted,
                            fontSize = 12.sp
                        )
                        Spacer(Modifier.height(10.dp))
                        OutlinedTextField(
                            value = projectNameInput,
                            onValueChange = { projectNameInput = it.take(60) },
                            singleLine = true,
                            label = { Text("Nombre del proyecto") },
                            placeholder = { Text("Ej. Mi tienda online") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (projectNameInput.isNotBlank()) {
                            val slug = ProjectAddress.slugify(projectNameInput).take(50)
                            Text(
                                "https://nexora-$slug-xxxx.${ProjectAddress.ACCOUNT_SUBDOMAIN}.workers.dev",
                                color = Cyan,
                                fontSize = 10.sp
                            )
                            Text("El código final se genera automáticamente al importar.", color = Muted, fontSize = 9.sp)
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
                    ) { Text("CONTINUAR") }
                },
                dismissButton = {
                    TextButton(onClick = { showNameDialog = false }) { Text("CANCELAR") }
                },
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

private fun startProject(context: android.content.Context, project: SiteProject) {
    val intent = Intent(context, HostingService::class.java).apply {
        action = HostingService.START
        putExtra(HostingService.EXTRA_ID, project.id)
        putExtra(HostingService.EXTRA_NAME, project.name)
        putExtra(HostingService.EXTRA_PORT, project.port)
    }
    try {
        context.startForegroundService(intent)
    } catch (e: Exception) {
        Toast.makeText(context, e.message ?: "No se pudo iniciar el servidor", Toast.LENGTH_LONG).show()
    }
}

private fun stopProject(context: android.content.Context, project: SiteProject) {
    context.startService(Intent(context, HostingService::class.java).apply {
        action = HostingService.STOP
        putExtra(HostingService.EXTRA_ID, project.id)
    })
}

private fun openLocalSite(context: android.content.Context, project: SiteProject) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("http://127.0.0.1:${project.port}")))
    } catch (_: Exception) {
        Toast.makeText(context, "No hay navegador disponible", Toast.LENGTH_SHORT).show()
    }
}
private fun openPublicSite(context: android.content.Context, project: SiteProject) {
    if (!project.published) {
        Toast.makeText(context, "Primero publica el proyecto en Cloudflare.", Toast.LENGTH_LONG).show()
        return
    }
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(project.publicUrl)))
    } catch (_: Exception) {
        Toast.makeText(context, "No hay navegador disponible", Toast.LENGTH_SHORT).show()
    }
}

private fun sharePublicSite(context: android.content.Context, project: SiteProject) {
    if (!project.published) {
        Toast.makeText(context, "Primero publica el proyecto en Cloudflare.", Toast.LENGTH_LONG).show()
        return
    }
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, project.name)
        putExtra(Intent.EXTRA_TEXT, project.publicUrl)
    }
    context.startActivity(Intent.createChooser(send, "Compartir página web"))
}

@Composable
private fun HomeScreen(
    projects: List<SiteProject>, refresh: Int, busy: Boolean,
    onImport: () -> Unit, onProjects: () -> Unit, onServer: () -> Unit,
    onStart: (SiteProject) -> Unit, onStop: (SiteProject) -> Unit,
    onDelete: (SiteProject) -> Unit, onOpen: (SiteProject) -> Unit,
    onPublish: (SiteProject) -> Unit, onOpenPublic: (SiteProject) -> Unit,
    onSharePublic: (SiteProject) -> Unit, publishingProjectId: String?
) {
    val active = projects.count { HostingRegistry.isRunning(it.id) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 5.dp)) {
        HeroCard()
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MetricCard("PROYECTOS", projects.size.toString(), Icons.Default.Folder, Modifier.weight(1f))
            MetricCard("EN LÍNEA", active.toString(), Icons.Default.Wifi, Modifier.weight(1f))
            MetricCard("PUBLICADOS", projects.count { it.published }.toString(), Icons.Default.CloudDone, Modifier.weight(1f))
        }
        Spacer(Modifier.height(15.dp))
        Surface(
            onClick = onImport, enabled = !busy,
            color = PanelAlt, shape = RoundedCornerShape(18.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF8055AD)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)).background(Brush.linearGradient(listOf(Purple, Cyan))), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.FolderZip, null, tint = Bg, modifier = Modifier.size(27.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(if (busy) "Importando ZIP..." else "Importar página web", fontWeight = FontWeight.Bold)
                    Text("Ponle nombre y Nexora genera su dirección", color = Muted, fontSize = 10.sp)
                }
                Icon(Icons.Default.AddCircle, null, tint = Cyan, modifier = Modifier.size(27.dp))
            }
        }
        SectionHeader("MIS PROYECTOS", "VER TODOS", onProjects)
        if (projects.isEmpty()) EmptyProjects()
        else projects.take(2).forEach { project ->
            ProjectCard(
                project, HostingRegistry.isRunning(project.id), HostingRegistry.error(project.id),
                onStart = { onStart(project) }, onStop = { onStop(project) },
                onDelete = { onDelete(project) }, onOpen = { onOpen(project) },
                onPublish = { onPublish(project) }, onOpenPublic = { onOpenPublic(project) },
                onSharePublic = { onSharePublic(project) },
                publishing = publishingProjectId == project.id
            )
        }
        Surface(color = Color(0xFF14243A), shape = RoundedCornerShape(17.dp), modifier = Modifier.fillMaxWidth().padding(top = 7.dp, bottom = 20.dp)) {
            Row(Modifier.padding(15.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.CloudQueue, null, tint = Cyan, modifier = Modifier.size(26.dp))
                Spacer(Modifier.width(11.dp))
                Column {
                    Text("Direcciones públicas Nexora", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Text("Copia estática servida desde Cloudflare · HTTPS", color = Muted, fontSize = 11.sp)
                }
            }
        }
    }
}

@Composable
private fun HeroCard() {
    Row(
        Modifier.fillMaxWidth().shadow(10.dp, RoundedCornerShape(25.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF351A52), Color(0xFF1C2042), Color(0xFF10364A))), RoundedCornerShape(25.dp))
            .padding(start = 18.dp, top = 20.dp, bottom = 18.dp, end = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text("TU SERVIDOR, EN TU BOLSILLO", color = Color(0xFFE9D5FF), fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
            Text("Nexora\nPocketHost", color = Color.White, fontSize = 28.sp, lineHeight = 31.sp, fontWeight = FontWeight.ExtraBold)
            Text("Tu teléfono. Tu servidor web.", color = Color(0xFFD0CBE4), fontSize = 11.sp)
            Spacer(Modifier.height(9.dp))
            Surface(color = Color(0x664B2C69), shape = CircleShape) {
                Text("PURPLE NEBULA", color = Color(0xFFE9D5FF), fontSize = 8.sp, modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp), fontWeight = FontWeight.Bold)
            }
        }
        NexoMascot(Modifier.width(112.dp).height(126.dp))
    }
}

@Composable
private fun NexoMascot(modifier: Modifier = Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Box(Modifier.size(105.dp).clip(CircleShape).background(Brush.radialGradient(listOf(Color(0x6655DDF7), Color.Transparent))))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(10.dp).height(37.dp).clip(RoundedCornerShape(8.dp)).background(Cyan))
            Spacer(Modifier.width(3.dp))
            Box(
                Modifier.width(83.dp).height(104.dp).shadow(12.dp, RoundedCornerShape(29.dp))
                    .background(Brush.linearGradient(listOf(Color.White, Color(0xFFB9C4E8), Color(0xFF777CA8))), RoundedCornerShape(29.dp))
                    .padding(9.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(Modifier.fillMaxSize().clip(RoundedCornerShape(22.dp)).background(Brush.linearGradient(listOf(Color(0xFF070B20), Color(0xFF1B2147))))) {
                    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(width = 10.dp, height = 16.dp).clip(CircleShape).background(Cyan).shadow(5.dp, CircleShape))
                        Spacer(Modifier.width(14.dp))
                        Box(Modifier.size(width = 10.dp, height = 16.dp).clip(CircleShape).background(Cyan).shadow(5.dp, CircleShape))
                    }
                    Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 13.dp).width(18.dp).height(4.dp).clip(CircleShape).background(Purple))
                }
            }
            Spacer(Modifier.width(3.dp))
            Box(Modifier.width(10.dp).height(37.dp).clip(RoundedCornerShape(8.dp)).background(Brush.verticalGradient(listOf(Cyan, Purple))))
        }
    }
}

@Composable
private fun MetricCard(label: String, value: String, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier = Modifier) {
    Surface(color = Panel, shape = RoundedCornerShape(17.dp), border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF302A50)), modifier = modifier) {
        Column(Modifier.padding(12.dp)) {
            Icon(icon, null, tint = Cyan, modifier = Modifier.size(19.dp))
            Spacer(Modifier.height(8.dp))
            Text(value, color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.ExtraBold)
            Text(label, color = Muted, fontSize = 8.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }
}

@Composable
private fun SectionHeader(title: String, action: String? = null, onAction: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(top = 21.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = Color(0xFFE6E0F7), fontWeight = FontWeight.Bold, fontSize = 12.sp, letterSpacing = 1.sp, modifier = Modifier.weight(1f))
        if (action != null && onAction != null) Text(action, color = Cyan, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clickable(onClick = onAction))
    }
}

@Composable
private fun ProjectsScreen(
    projects: List<SiteProject>, refresh: Int, busy: Boolean, onImport: () -> Unit,
    onStart: (SiteProject) -> Unit, onStop: (SiteProject) -> Unit,
    onDelete: (SiteProject) -> Unit, onOpen: (SiteProject) -> Unit,
    onPublish: (SiteProject) -> Unit, onOpenPublic: (SiteProject) -> Unit,
    onSharePublic: (SiteProject) -> Unit, publishingProjectId: String?
) {
    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp)) {
        SectionHeader("TODOS MIS PROYECTOS")
        Button(onClick = onImport, enabled = !busy, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Purple), shape = RoundedCornerShape(14.dp)) {
            Icon(Icons.Default.Add, null); Spacer(Modifier.width(7.dp)); Text(if (busy) "IMPORTANDO..." else "IMPORTAR ARCHIVO ZIP")
        }
        Spacer(Modifier.height(12.dp))
        if (projects.isEmpty()) EmptyProjects()
        else LazyColumn(verticalArrangement = Arrangement.spacedBy(11.dp), contentPadding = PaddingValues(bottom = 20.dp)) {
            items(projects, key = { it.id }) { project ->
                ProjectCard(
                    project, HostingRegistry.isRunning(project.id), HostingRegistry.error(project.id),
                    onStart = { onStart(project) }, onStop = { onStop(project) },
                    onDelete = { onDelete(project) }, onOpen = { onOpen(project) },
                    onPublish = { onPublish(project) }, onOpenPublic = { onOpenPublic(project) },
                    onSharePublic = { onSharePublic(project) },
                    publishing = publishingProjectId == project.id
                )
            }
        }
    }
}

@Composable
private fun ProjectCard(
    project: SiteProject, running: Boolean, error: String?,
    onStart: () -> Unit, onStop: () -> Unit, onDelete: (() -> Unit)?,
    onOpen: () -> Unit, onPublish: (() -> Unit)? = null,
    onOpenPublic: (() -> Unit)? = null, onSharePublic: (() -> Unit)? = null,
    publishing: Boolean = false
) {
    Surface(color = Panel, shape = RoundedCornerShape(19.dp), border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF302A50)), modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)).background(Brush.linearGradient(listOf(Color(0xFF1A426A), Color(0xFF57317C)))), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Language, null, tint = Cyan, modifier = Modifier.size(26.dp))
                }
                Spacer(Modifier.width(11.dp))
                Column(Modifier.weight(1f)) {
                    Text(project.name, color = Color.White, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("Puerto local ${project.port} · ${project.slug}", color = Muted, fontSize = 10.sp)
                }
                Surface(color = if (running) Color(0xFF123B35) else Color(0xFF382447), shape = CircleShape) {
                    Text(if (running) "LOCAL EN LÍNEA" else "LOCAL DETENIDO", color = if (running) Green else Color(0xFFE9B9FF), fontSize = 7.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 7.dp, vertical = 5.dp))
                }
            }
            Text("Local: http://127.0.0.1:${project.port}", color = Muted, fontSize = 10.sp)
            Text(project.publicUrl, color = if (project.published) Cyan else Muted, fontSize = 10.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                if (project.published) "PUBLICADO EN CLOUDFLARE" else "DIRECCIÓN ASIGNADA · PENDIENTE DE PUBLICAR",
                color = if (project.published) Green else Color(0xFFE9B9FF),
                fontSize = 8.sp,
                fontWeight = FontWeight.Bold
            )
            if (error != null) Text(error, color = Danger, fontSize = 11.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = if (running) onStop else onStart, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = if (running) Color(0xFF4A315F) else Purple), shape = RoundedCornerShape(12.dp), contentPadding = PaddingValues(horizontal = 9.dp)) {
                    Icon(if (running) Icons.Default.Stop else Icons.Default.PlayArrow, null)
                    Spacer(Modifier.width(4.dp))
                    Text(if (running) "DETENER" else "INICIAR", fontSize = 11.sp)
                }
                OutlinedButton(onClick = onOpen, shape = RoundedCornerShape(12.dp), contentPadding = PaddingValues(horizontal = 9.dp)) {
                    Icon(Icons.Default.OpenInBrowser, null)
                }
                if (onDelete != null) IconButton(onClick = onDelete) {
                    Icon(Icons.Default.DeleteOutline, "Eliminar", tint = Danger)
                }
            }
            if (onPublish != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(
                        onClick = onPublish,
                        enabled = !publishing,
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = if (project.published) Color(0xFF4A315F) else Cyan, contentColor = Bg),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(if (publishing) Icons.Default.HourglassTop else Icons.Default.CloudUpload, null)
                        Spacer(Modifier.width(5.dp))
                        Text(
                            when {
                                publishing -> "PUBLICANDO..."
                                project.published -> "ACTUALIZAR WEB"
                                else -> "PUBLICAR EN INTERNET"
                            },
                            fontSize = 10.sp
                        )
                    }
                    if (project.published && onOpenPublic != null) {
                        OutlinedButton(onClick = onOpenPublic, shape = RoundedCornerShape(12.dp), contentPadding = PaddingValues(horizontal = 10.dp)) {
                            Icon(Icons.Default.Language, null, tint = Cyan)
                        }
                    }
                    if (project.published && onSharePublic != null) {
                        OutlinedButton(onClick = onSharePublic, shape = RoundedCornerShape(12.dp), contentPadding = PaddingValues(horizontal = 10.dp)) {
                            Icon(Icons.Default.Share, null, tint = Cyan)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ServerScreen(projects: List<SiteProject>, refresh: Int, onStart: (SiteProject) -> Unit, onStop: (SiteProject) -> Unit, onOpen: (SiteProject) -> Unit) {
    val active = projects.filter { HostingRegistry.isRunning(it.id) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp)) {
        HeroCard()
        SectionHeader("CENTRO DE SERVIDOR")
        Surface(color = Panel, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text(if (active.isEmpty()) "SERVIDOR DETENIDO" else "${active.size} SERVIDOR(ES) EN LÍNEA", color = if (active.isEmpty()) Color(0xFFE9B9FF) else Green, fontWeight = FontWeight.Bold)
                Text("Los servidores funcionan localmente en este teléfono.", color = Muted, fontSize = 12.sp)
                Spacer(Modifier.height(10.dp))
                Text("Dirección local: http://127.0.0.1", color = Cyan, fontSize = 12.sp)
            }
        }
        SectionHeader("PROYECTOS ALOJADOS")
        if (projects.isEmpty()) EmptyProjects() else projects.forEach { p ->
            ProjectCard(p, HostingRegistry.isRunning(p.id), HostingRegistry.error(p.id),
                onStart = { onStart(p) }, onStop = { onStop(p) }, onDelete = null, onOpen = { onOpen(p) })
        }
    }
}

@Composable
private fun PublishScreen(
    projects: List<SiteProject>,
    hasCloudflareToken: Boolean,
    publishingProjectId: String?,
    onPublish: (SiteProject) -> Unit,
    onOpenPublic: (SiteProject) -> Unit,
    onSharePublic: (SiteProject) -> Unit,
    onGoSettings: () -> Unit
) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp)) {
        HeroCard()
        SectionHeader("PUBLICACIÓN EN INTERNET")
        Surface(color = Panel, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(17.dp)) {
                Icon(Icons.Default.CloudDone, null, tint = Cyan, modifier = Modifier.size(32.dp))
                Spacer(Modifier.height(10.dp))
                Text("Direcciones públicas Nexora", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                Text(
                    "Cada proyecto se publica como un sitio estático independiente en la red global de Cloudflare. El servidor local del teléfono sigue disponible por separado.",
                    color = Muted, fontSize = 12.sp
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    if (hasCloudflareToken) "CLOUDFlare CONECTADO · TOKEN GUARDADO" else "FALTA CONFIGURAR EL TOKEN DE CLOUDFLARE",
                    color = if (hasCloudflareToken) Green else Color(0xFFE9B9FF),
                    fontSize = 9.sp, fontWeight = FontWeight.Bold
                )
                if (!hasCloudflareToken) {
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = onGoSettings, colors = ButtonDefaults.buttonColors(containerColor = Purple)) {
                        Text("CONFIGURAR EN AJUSTES")
                    }
                }
            }
        }
        SectionHeader("TUS PÁGINAS")
        if (projects.isEmpty()) {
            EmptyProjects()
        } else {
            projects.forEach { project ->
                Surface(
                    color = Panel,
                    shape = RoundedCornerShape(17.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF302A50)),
                    modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Language, null, tint = Cyan)
                            Spacer(Modifier.width(9.dp))
                            Text(project.name, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            Text(if (project.published) "PUBLICADO" else "PENDIENTE", color = if (project.published) Green else Muted, fontSize = 8.sp, fontWeight = FontWeight.Bold)
                        }
                        Text(project.publicUrl, color = Cyan, fontSize = 10.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { onPublish(project) },
                                enabled = publishingProjectId != project.id && hasCloudflareToken,
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.buttonColors(containerColor = if (project.published) Color(0xFF4A315F) else Purple),
                                shape = RoundedCornerShape(11.dp)
                            ) {
                                Text(
                                    when {
                                        publishingProjectId == project.id -> "PUBLICANDO..."
                                        project.published -> "ACTUALIZAR"
                                        else -> "PUBLICAR"
                                    },
                                    fontSize = 11.sp
                                )
                            }
                            if (project.published) {
                                OutlinedButton(onClick = { onOpenPublic(project) }, shape = RoundedCornerShape(11.dp)) {
                                    Icon(Icons.Default.OpenInBrowser, null, tint = Cyan)
                                }
                                OutlinedButton(onClick = { onSharePublic(project) }, shape = RoundedCornerShape(11.dp)) {
                                    Icon(Icons.Default.Share, null, tint = Cyan)
                                }
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "Nota: la versión pública es una copia estática desplegada en Cloudflare. No requiere que el teléfono permanezca encendido. Los cambios del ZIP se publican al pulsar ACTUALIZAR.",
            color = Muted, fontSize = 11.sp
        )
    }
}

@Composable
private fun SettingsScreen(
    tokenSaved: Boolean,
    tokenValue: String,
    onTokenChange: (String) -> Unit,
    onSaveToken: () -> Unit,
    onRemoveToken: () -> Unit
) {
    val context = LocalContext.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp)) {
        SectionHeader("AJUSTES")
        Surface(color = Panel, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                SettingRow("Apariencia", "Purple Nebula · Oscuro", Icons.Default.DarkMode)
                HorizontalDivider(color = Color(0xFF302A50))
                SettingRow("Mascota", "Nexo · Asistente visual", Icons.Default.SmartToy)
                HorizontalDivider(color = Color(0xFF302A50))
                SettingRow("Seguridad", "Permisos y protección local", Icons.Default.Security)
                HorizontalDivider(color = Color(0xFF302A50))
                SettingRow("Versión", "0.3.0 · Publicación Cloudflare", Icons.Default.Info)
            }
        }
        SectionHeader("CLOUDFLARE · PUBLICACIÓN")
        Surface(color = Panel, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.CloudDone, null, tint = Cyan)
                    Spacer(Modifier.width(9.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Cuenta de publicación", fontWeight = FontWeight.Bold)
                        Text(
                            if (tokenSaved) "Token cifrado guardado en Android" else "Todavía no hay token configurado",
                            color = if (tokenSaved) Green else Muted,
                            fontSize = 10.sp
                        )
                    }
                }
                Text(
                    "Crea un API Token en Cloudflare con permiso de cuenta Workers Scripts: Edit. Limítalo a tu cuenta. No uses la Global API Key.",
                    color = Muted, fontSize = 11.sp
                )
                OutlinedButton(
                    onClick = {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://dash.cloudflare.com/profile/api-tokens")))
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.OpenInBrowser, null)
                    Spacer(Modifier.width(7.dp))
                    Text("ABRIR API TOKENS DE CLOUDFLARE")
                }
                OutlinedTextField(
                    value = tokenValue,
                    onValueChange = onTokenChange,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("API Token de Cloudflare") },
                    placeholder = { Text("Pega aquí el token") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
                )
                Button(
                    onClick = onSaveToken,
                    enabled = tokenValue.isNotBlank(),
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = Purple)
                ) {
                    Icon(Icons.Default.Lock, null)
                    Spacer(Modifier.width(7.dp))
                    Text("GUARDAR TOKEN CIFRADO")
                }
                if (tokenSaved) {
                    TextButton(onClick = onRemoveToken) {
                        Text("ELIMINAR TOKEN GUARDADO", color = Danger)
                    }
                }
            }
        }
        Spacer(Modifier.height(18.dp))
        Text("NEXORA DIGITAL", color = Color(0xFFD8B4FE), fontWeight = FontWeight.Bold, letterSpacing = 2.sp, fontSize = 10.sp)
        Text("Tu teléfono. Tu servidor web.", color = Muted, fontSize = 11.sp)
    }
}

@Composable
private fun SettingRow(title: String, subtitle: String, icon: androidx.compose.ui.graphics.vector.ImageVector) {
    Row(Modifier.fillMaxWidth().padding(vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = Cyan, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(12.dp))
        Column {
            Text(title, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            Text(subtitle, color = Muted, fontSize = 10.sp)
        }
    }
}

@Composable
private fun EmptyProjects() {
    Surface(color = Panel, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Default.FolderOff, null, tint = Purple, modifier = Modifier.size(36.dp))
            Spacer(Modifier.height(9.dp))
            Text("Todavía no tienes páginas", color = Color.White, fontWeight = FontWeight.SemiBold)
            Text("Importa un ZIP que contenga index.html en la raíz.", color = Muted, fontSize = 11.sp)
        }
    }
}

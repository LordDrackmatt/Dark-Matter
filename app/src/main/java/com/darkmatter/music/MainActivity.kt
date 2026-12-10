package com.darkmatter.music

import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import org.json.JSONArray

private val Background = Color(0xFF090B12)
private val SurfaceDark = Color(0xFF151925)
private val Accent = Color(0xFF9B6CFF)
private val Muted = Color(0xFF9AA3B5)
private const val PREFS_NAME = "dark_matter_project"
private const val KEY_PROJECT = "project_name"
private const val KEY_TRACKS = "track_uris"

private data class AudioTrack(val name: String, val uri: Uri)

class MainActivity : ComponentActivity() {
    private var mediaPlayer: MediaPlayer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            DarkMatterApp(
                onPlay = { uri ->
                    runCatching {
                        stopPlayer()
                        mediaPlayer = MediaPlayer().apply {
                            setDataSource(this@MainActivity, uri)
                            prepare()
                            start()
                        }
                    }
                },
                onStop = { stopPlayer() }
            )
        }
    }

    private fun stopPlayer() {
        mediaPlayer?.let {
            runCatching { if (it.isPlaying) it.stop() }
            runCatching { it.release() }
        }
        mediaPlayer = null
    }

    override fun onDestroy() {
        stopPlayer()
        super.onDestroy()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DarkMatterApp(onPlay: (Uri) -> Unit, onStop: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences(PREFS_NAME, android.content.Context.MODE_PRIVATE) }
    var selectedPage by remember { mutableStateOf("Inicio") }
    var projectName by remember { mutableStateOf(prefs.getString(KEY_PROJECT, "Mi primer proyecto") ?: "Mi primer proyecto") }
    var showProjectDialog by remember { mutableStateOf(false) }
    var projectDraft by remember { mutableStateOf("") }
    val tracks = remember {
        mutableStateListOf<AudioTrack>().apply {
            val saved = runCatching { JSONArray(prefs.getString(KEY_TRACKS, "[]") ?: "[]") }.getOrNull()
            if (saved != null) {
                for (i in 0 until saved.length()) {
                    val uriText = saved.optString(i)
                    val uri = runCatching { Uri.parse(uriText) }.getOrNull()
                    if (uri != null) add(AudioTrack(uri.lastPathSegment?.substringAfterLast('/') ?: "Audio importado", uri))
                }
            }
        }
    }

    fun saveProject() {
        val array = JSONArray()
        tracks.forEach { array.put(it.uri.toString()) }
        prefs.edit().putString(KEY_PROJECT, projectName).putString(KEY_TRACKS, array.toString()).apply()
    }

    LaunchedEffect(projectName, tracks.size, tracks.map { it.uri.toString() }) { saveProject() }

    val audioPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { selectedUris ->
        selectedUris.forEach { uri ->
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            if (tracks.none { it.uri == uri }) {
                tracks.add(AudioTrack(uri.lastPathSegment?.substringAfterLast('/') ?: "Audio importado", uri))
            }
        }
        if (selectedUris.isNotEmpty()) selectedPage = "Editor"
    }

    MaterialTheme(
        colorScheme = darkColorScheme(primary = Accent, background = Background, surface = SurfaceDark,
            onBackground = Color.White, onSurface = Color.White)
    ) {
        Scaffold(
            containerColor = Background,
            topBar = {
                TopAppBar(title = {
                    Column {
                        Text("DARK MATTER", fontWeight = FontWeight.Black, letterSpacing = 2.sp)
                        Text("MUSIC STUDIO", color = Muted, fontSize = 10.sp, letterSpacing = 2.sp)
                    }
                }, colors = TopAppBarDefaults.topAppBarColors(containerColor = Background, titleContentColor = Color.White))
            },
            bottomBar = {
                NavigationBar(containerColor = SurfaceDark) {
                    listOf("Inicio", "Editor", "IA", "Biblioteca").forEach { page ->
                        val icon = when (page) {
                            "Inicio" -> Icons.Default.Home
                            "Editor" -> Icons.Default.GraphicEq
                            "IA" -> Icons.Default.AutoAwesome
                            else -> Icons.Default.Folder
                        }
                        NavigationBarItem(selected = selectedPage == page, onClick = { selectedPage = page },
                            icon = { Icon(icon, contentDescription = page) }, label = { Text(page) },
                            colors = NavigationBarItemDefaults.colors(selectedIconColor = Accent,
                                indicatorColor = Accent.copy(alpha = 0.18f), selectedTextColor = Color.White,
                                unselectedTextColor = Muted))
                    }
                }
            }
        ) { innerPadding ->
            when (selectedPage) {
                "Inicio" -> HomePage(Modifier.padding(innerPadding), projectName, tracks.size,
                    onNewProject = { projectDraft = projectName; showProjectDialog = true },
                    onImport = { audioPicker.launch(arrayOf("audio/*")) }, onOpenEditor = { selectedPage = "Editor" })
                "Editor" -> EditorPage(Modifier.padding(innerPadding), projectName, tracks,
                    onImport = { audioPicker.launch(arrayOf("audio/*")) }, onPlay = onPlay, onStop = onStop,
                    onRemove = { track -> tracks.remove(track); saveProject() })
                "IA" -> AiPage(Modifier.padding(innerPadding))
                else -> LibraryPage(Modifier.padding(innerPadding), projectName, tracks.size)
            }
        }

        if (showProjectDialog) {
            AlertDialog(onDismissRequest = { showProjectDialog = false }, title = { Text("Nombre del proyecto") },
                text = { OutlinedTextField(value = projectDraft, onValueChange = { projectDraft = it },
                    label = { Text("Nombre") }, singleLine = true) },
                confirmButton = { TextButton(onClick = {
                    if (projectDraft.isNotBlank()) projectName = projectDraft.trim()
                    showProjectDialog = false; selectedPage = "Editor"; saveProject()
                }) { Text("Guardar") } },
                dismissButton = { TextButton(onClick = { showProjectDialog = false }) { Text("Cancelar") } })
        }
    }
}

@Composable
private fun HomePage(modifier: Modifier, projectName: String, trackCount: Int,
    onNewProject: () -> Unit, onImport: () -> Unit, onOpenEditor: () -> Unit) {
    LazyColumn(modifier.fillMaxSize().padding(18.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item {
            Text("CREA SIN LÍMITES CREATIVOS", color = Accent, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
            Text("Tu música.\nTu universo.", fontSize = 34.sp, lineHeight = 39.sp, fontWeight = FontWeight.Black)
            Text("Un estudio musical en tu bolsillo.", color = Muted)
        }
        item { Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ActionCard("Proyecto", "Crear o cambiar nombre", Icons.Default.Add, Modifier.weight(1f), onNewProject)
            ActionCard("Importar audio", "Añade tus archivos", Icons.Default.UploadFile, Modifier.weight(1f), onImport)
        } }
        item { SectionHeading("CONTINUAR")
            Card(Modifier.fillMaxWidth().clickable(onClick = onOpenEditor), colors = CardDefaults.cardColors(containerColor = SurfaceDark), shape = RoundedCornerShape(18.dp)) {
                Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.GraphicEq, null, tint = Accent, modifier = Modifier.size(36.dp)); Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) { Text(projectName, fontWeight = FontWeight.Bold); Text("$trackCount pistas guardadas", color = Muted, fontSize = 12.sp) }
                    Icon(Icons.Default.ChevronRight, null, tint = Muted)
                }
            }
        }
        item { SectionHeading("HERRAMIENTAS DEL ESTUDIO")
            FeatureRow(Icons.Default.AutoAwesome, "Generación musical IA", "Canciones, voces, instrumentales, extensión y remix")
            FeatureRow(Icons.Default.GraphicEq, "Separación de instrumentos", "Voz, batería, bajo, guitarras, teclados y más")
            FeatureRow(Icons.Default.Piano, "MIDI con sonido de referencia", "Adapta grabaciones musicales a las notas MIDI")
            FeatureRow(Icons.Default.Tune, "Mezcla y exportación", "WAV, MP3 y pistas independientes")
        }
    }
}

@Composable
private fun ActionCard(title: String, subtitle: String, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier, onClick: () -> Unit) {
    Card(modifier.clickable(onClick = onClick), colors = CardDefaults.cardColors(containerColor = SurfaceDark), shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(icon, null, tint = Accent, modifier = Modifier.size(28.dp)); Text(title, fontWeight = FontWeight.Bold); Text(subtitle, color = Muted, fontSize = 11.sp)
        }
    }
}

@Composable
private fun SectionHeading(text: String) {
    Text(text, color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp, modifier = Modifier.padding(bottom = 9.dp))
}

@Composable
private fun FeatureRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, detail: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        Surface(color = Accent.copy(alpha = 0.15f), shape = RoundedCornerShape(12.dp)) { Icon(icon, null, tint = Accent, modifier = Modifier.padding(11.dp).size(22.dp)) }
        Spacer(Modifier.width(12.dp)); Column { Text(title, fontWeight = FontWeight.SemiBold); Text(detail, color = Muted, fontSize = 11.sp) }
    }
}

@Composable
private fun EditorPage(modifier: Modifier, projectName: String, tracks: List<AudioTrack>, onImport: () -> Unit,
    onPlay: (Uri) -> Unit, onStop: () -> Unit, onRemove: (AudioTrack) -> Unit) {
    Column(modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text("EDITOR MULTIPISTA", color = Accent, fontSize = 11.sp, fontWeight = FontWeight.Bold); Text(projectName, fontSize = 23.sp, fontWeight = FontWeight.Bold) }
            FilledTonalButton(onClick = onImport) { Icon(Icons.Default.Add, null); Text(" Importar") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = { tracks.firstOrNull()?.let { onPlay(it.uri) } }, enabled = tracks.isNotEmpty()) { Icon(Icons.Default.PlayArrow, null); Text(" Reproducir") }
            OutlinedButton(onClick = onStop) { Icon(Icons.Default.Stop, null); Text(" Parar") }
        }
        Text("PISTAS DE AUDIO · ${tracks.size}", color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        if (tracks.isEmpty()) {
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Default.AudioFile, null, tint = Muted, modifier = Modifier.size(52.dp)); Text("Tu sesión está vacía", fontWeight = FontWeight.Bold)
                    Text("Importa audio para empezar.", color = Muted, fontSize = 12.sp); Spacer(Modifier.height(12.dp)); Button(onClick = onImport) { Text("Importar archivos de audio") }
                }
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                items(tracks, key = { it.uri.toString() }) { track ->
                    Card(colors = CardDefaults.cardColors(containerColor = SurfaceDark), shape = RoundedCornerShape(14.dp)) {
                        Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.GraphicEq, null, tint = Accent); Spacer(Modifier.width(10.dp)); Text(track.name, Modifier.weight(1f), maxLines = 2)
                            IconButton(onClick = { onPlay(track.uri) }) { Icon(Icons.Default.PlayArrow, contentDescription = "Reproducir") }
                            IconButton(onClick = { onRemove(track) }) { Icon(Icons.Default.DeleteOutline, contentDescription = "Eliminar pista", tint = Muted) }
                        }
                    }
                }
            }
        }
        Text("Esta fase guarda el proyecto y sus archivos importados en el dispositivo. La reproducción sincronizada, edición de clips, mezcla y exportación se incorporarán después.", color = Muted, fontSize = 11.sp)
    }
}

@Composable
private fun AiPage(modifier: Modifier) {
    Column(modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("ESTUDIO IA", color = Accent, fontWeight = FontWeight.Bold, fontSize = 11.sp); Text("Dale forma a tus ideas", fontSize = 27.sp, fontWeight = FontWeight.Black)
        Text("La generación se conectará a servicios remotos para procesar proyectos largos sin bloquear el móvil.", color = Muted)
        listOf("Crear canción completa", "Generar instrumental o voz", "Ampliar una canción", "Remix y transformación", "Separar instrumentos (stems)", "Convertir MIDI con grabación de referencia").forEach { feature ->
            Card(colors = CardDefaults.cardColors(containerColor = SurfaceDark), shape = RoundedCornerShape(14.dp)) {
                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.AutoAwesome, null, tint = Accent); Spacer(Modifier.width(12.dp)); Text(feature, fontWeight = FontWeight.SemiBold); Spacer(Modifier.weight(1f)); Text("En desarrollo", color = Muted, fontSize = 10.sp)
                }
            }
        }
    }
}

@Composable
private fun LibraryPage(modifier: Modifier, projectName: String, trackCount: Int) {
    Column(modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("BIBLIOTECA", color = Accent, fontSize = 11.sp, fontWeight = FontWeight.Bold); Text("Tus proyectos", fontSize = 27.sp, fontWeight = FontWeight.Black)
        Card(colors = CardDefaults.cardColors(containerColor = SurfaceDark), shape = RoundedCornerShape(16.dp)) {
            Column(Modifier.fillMaxWidth().padding(16.dp)) { Text(projectName, fontWeight = FontWeight.Bold); Text("$trackCount archivos guardados en este proyecto", color = Muted, fontSize = 12.sp) }
        }
        Text("El proyecto se recupera al volver a abrir la aplicación. La gestión de varios proyectos se añadirá en una fase posterior.", color = Muted, fontSize = 12.sp)
    }
}

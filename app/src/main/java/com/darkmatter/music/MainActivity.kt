package com.darkmatter.music

import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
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
private data class TrackMix(val volume: Float = 0.8f, val muted: Boolean = false, val solo: Boolean = false)

class MainActivity : ComponentActivity() {
    private val players = linkedMapOf<String, MediaPlayer>()
    private var isPlaying by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            DarkMatterApp(
                isPlaying = isPlaying,
                onPlayAll = { tracks -> playTracks(tracks) },
                onStop = { stopPlayers() },
                onUpdateMix = { volumes -> updateMix(volumes) }
            )
        }
    }

    private fun playTracks(tracks: List<Pair<Uri, Float>>) {
        stopPlayers()
        tracks.forEach { (uri, volume) ->
            val key = uri.toString()
            runCatching {
                val player = MediaPlayer()
                player.setDataSource(this, uri)
                player.setVolume(volume, volume)
                player.setOnCompletionListener { finished ->
                    runCatching { finished.release() }
                    players.remove(key)
                    isPlaying = players.isNotEmpty()
                }
                player.prepare()
                players[key] = player
            }
        }
        // All players are prepared first; start calls are issued consecutively.
        players.values.toList().forEach { player -> runCatching { player.start() } }
        isPlaying = players.values.any { player -> runCatching { player.isPlaying }.getOrDefault(false) }
    }

    private fun updateMix(volumes: Map<String, Float>) {
        players.forEach { (key, player) ->
            val volume = (volumes[key] ?: 0f).coerceIn(0f, 1f)
            runCatching { player.setVolume(volume, volume) }
        }
    }

    private fun stopPlayers() {
        players.values.toList().forEach { player ->
            runCatching { if (player.isPlaying) player.stop() }
            runCatching { player.release() }
        }
        players.clear()
        isPlaying = false
    }

    override fun onDestroy() {
        stopPlayers()
        super.onDestroy()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DarkMatterApp(
    isPlaying: Boolean,
    onPlayAll: (List<Pair<Uri, Float>>) -> Unit,
    onStop: () -> Unit,
    onUpdateMix: (Map<String, Float>) -> Unit
) {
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
                context.contentResolver.takePersistableUriPermission(
                    uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            if (tracks.none { it.uri == uri }) {
                tracks.add(AudioTrack(uri.lastPathSegment?.substringAfterLast('/') ?: "Audio importado", uri))
            }
        }
        if (selectedUris.isNotEmpty()) selectedPage = "Editor"
    }

    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Accent, background = Background, surface = SurfaceDark,
            onBackground = Color.White, onSurface = Color.White
        )
    ) {
        Scaffold(
            containerColor = Background,
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text("DARK MATTER", fontWeight = FontWeight.Black, letterSpacing = 2.sp)
                            Text("MUSIC STUDIO", color = Muted, fontSize = 10.sp, letterSpacing = 2.sp)
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Background, titleContentColor = Color.White
                    )
                )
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
                        NavigationBarItem(
                            selected = selectedPage == page,
                            onClick = { selectedPage = page },
                            icon = { Icon(icon, contentDescription = page) },
                            label = { Text(page) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = Accent,
                                indicatorColor = Accent.copy(alpha = 0.18f),
                                selectedTextColor = Color.White,
                                unselectedTextColor = Muted
                            )
                        )
                    }
                }
            }
        ) { innerPadding ->
            when (selectedPage) {
                "Inicio" -> HomePage(
                    Modifier.padding(innerPadding), projectName, tracks.size,
                    onNewProject = { projectDraft = projectName; showProjectDialog = true },
                    onImport = { audioPicker.launch(arrayOf("audio/*")) },
                    onOpenEditor = { selectedPage = "Editor" }
                )
                "Editor" -> EditorPage(
                    Modifier.padding(innerPadding), projectName, tracks, isPlaying,
                    onImport = { audioPicker.launch(arrayOf("audio/*")) },
                    onPlayAll = onPlayAll, onStop = onStop, onUpdateMix = onUpdateMix,
                    onRemove = { track -> tracks.remove(track); saveProject() }
                )
                "IA" -> AiPage(Modifier.padding(innerPadding))
                else -> LibraryPage(Modifier.padding(innerPadding), projectName, tracks.size)
            }
        }

        if (showProjectDialog) {
            AlertDialog(
                onDismissRequest = { showProjectDialog = false },
                title = { Text("Nombre del proyecto") },
                text = {
                    OutlinedTextField(
                        value = projectDraft, onValueChange = { projectDraft = it },
                        label = { Text("Nombre") }, singleLine = true
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        if (projectDraft.isNotBlank()) projectName = projectDraft.trim()
                        showProjectDialog = false
                        selectedPage = "Editor"
                        saveProject()
                    }) { Text("Guardar") }
                },
                dismissButton = {
                    TextButton(onClick = { showProjectDialog = false }) { Text("Cancelar") }
                }
            )
        }
    }
}

@Composable
private fun HomePage(
    modifier: Modifier, projectName: String, trackCount: Int,
    onNewProject: () -> Unit, onImport: () -> Unit, onOpenEditor: () -> Unit
) {
    LazyColumn(
        modifier.fillMaxSize().padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Text("CREA SIN LÍMITES CREATIVOS", color = Accent, fontSize = 11.sp,
                fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
            Text("Tu música.\nTu universo.", fontSize = 34.sp, lineHeight = 39.sp,
                fontWeight = FontWeight.Black)
            Text("Un estudio musical en tu bolsillo.", color = Muted)
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ActionCard("Proyecto", "Crear o cambiar nombre", Icons.Default.Add,
                    Modifier.weight(1f), onNewProject)
                ActionCard("Importar audio", "Añade tus archivos", Icons.Default.UploadFile,
                    Modifier.weight(1f), onImport)
            }
        }
        item {
            SectionHeading("CONTINUAR")
            Card(
                Modifier.fillMaxWidth().clickable(onClick = onOpenEditor),
                colors = CardDefaults.cardColors(containerColor = SurfaceDark),
                shape = RoundedCornerShape(18.dp)
            ) {
                Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.GraphicEq, null, tint = Accent, modifier = Modifier.size(36.dp))
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(projectName, fontWeight = FontWeight.Bold)
                        Text("$trackCount pistas guardadas", color = Muted, fontSize = 12.sp)
                    }
                    Icon(Icons.Default.ChevronRight, null, tint = Muted)
                }
            }
        }
        item {
            SectionHeading("HERRAMIENTAS DEL ESTUDIO")
            FeatureRow(Icons.Default.AutoAwesome, "Generación musical IA",
                "Canciones, voces, instrumentales, extensión y remix")
            FeatureRow(Icons.Default.GraphicEq, "Separación de instrumentos",
                "Voz, batería, bajo, guitarras, teclados y más")
            FeatureRow(Icons.Default.Piano, "MIDI con sonido de referencia",
                "Adapta grabaciones musicales a las notas MIDI")
            FeatureRow(Icons.Default.Tune, "Mezcla y exportación",
                "WAV, MP3 y pistas independientes")
        }
    }
}

@Composable
private fun ActionCard(
    title: String, subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    modifier: Modifier, onClick: () -> Unit
) {
    Card(
        modifier.clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        shape = RoundedCornerShape(18.dp)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(icon, null, tint = Accent, modifier = Modifier.size(28.dp))
            Text(title, fontWeight = FontWeight.Bold)
            Text(subtitle, color = Muted, fontSize = 11.sp)
        }
    }
}

@Composable
private fun SectionHeading(text: String) {
    Text(text, color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold,
        letterSpacing = 1.5.sp, modifier = Modifier.padding(bottom = 9.dp))
}

@Composable
private fun FeatureRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, detail: String
) {
    Row(Modifier.fillMaxWidth().padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        Surface(color = Accent.copy(alpha = 0.15f), shape = RoundedCornerShape(12.dp)) {
            Icon(icon, null, tint = Accent, modifier = Modifier.padding(11.dp).size(22.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column {
            Text(title, fontWeight = FontWeight.SemiBold)
            Text(detail, color = Muted, fontSize = 11.sp)
        }
    }
}

@Composable
private fun EditorPage(
    modifier: Modifier, projectName: String, tracks: List<AudioTrack>, isPlaying: Boolean,
    onImport: () -> Unit, onPlayAll: (List<Pair<Uri, Float>>) -> Unit, onStop: () -> Unit,
    onUpdateMix: (Map<String, Float>) -> Unit, onRemove: (AudioTrack) -> Unit
) {
    val mix = remember { mutableStateMapOf<String, TrackMix>() }
    val anySolo = tracks.any { mix[it.uri.toString()]?.solo == true }

    fun currentVolumes(): Map<String, Float> = tracks.associate { track ->
        val settings = mix[track.uri.toString()] ?: TrackMix()
        val audible = if (anySolo) settings.solo else !settings.muted
        track.uri.toString() to if (audible) settings.volume else 0f
    }

    fun applyMix() {
        onUpdateMix(currentVolumes())
    }

    Column(
        modifier.fillMaxSize().padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("EDITOR MULTIPISTA", color = Accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Text(projectName, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            }
            FilledTonalButton(onClick = onImport) {
                Icon(Icons.Default.Add, null)
                Text(" Importar")
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    val volumes = currentVolumes()
                    onPlayAll(tracks.map { track -> track.uri to (volumes[track.uri.toString()] ?: 0f) })
                },
                enabled = tracks.isNotEmpty() && !isPlaying
            ) {
                Icon(Icons.Default.PlayArrow, null)
                Text(" Reproducir todo")
            }
            OutlinedButton(onClick = onStop, enabled = isPlaying) {
                Icon(Icons.Default.Stop, null)
                Text(" Parar")
            }
            Surface(
                color = if (isPlaying) Color(0xFF174B35) else Color(0xFF292D38),
                shape = RoundedCornerShape(20.dp)
            ) {
                Row(Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(7.dp).background(
                        if (isPlaying) Color(0xFF45E08A) else Muted, RoundedCornerShape(50)))
                    Spacer(Modifier.width(6.dp))
                    Text(if (isPlaying) "REPRODUCIENDO" else "DETENIDO",
                        color = if (isPlaying) Color(0xFF75E8A6) else Muted,
                        fontSize = 9.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        Text("LÍNEA DE TIEMPO · VISTA DE PISTAS", color = Muted,
            fontSize = 10.sp, fontWeight = FontWeight.Bold)

        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(22.dp)
        ) {
            listOf("00:00", "00:10", "00:20", "00:30", "00:40", "00:50").forEach {
                Text(it, color = Muted, fontSize = 10.sp)
            }
        }

        if (tracks.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Default.AudioFile, null, tint = Muted, modifier = Modifier.size(52.dp))
                    Text("Tu sesión está vacía", fontWeight = FontWeight.Bold)
                    Text("Importa audio para empezar.", color = Muted, fontSize = 12.sp)
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = onImport) { Text("Importar archivos de audio") }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(tracks, key = { it.uri.toString() }) { track ->
                    val key = track.uri.toString()
                    val settings = mix[key] ?: TrackMix()
                    Card(
                        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Column(Modifier.fillMaxWidth().padding(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.GraphicEq, null, tint = Accent)
                                Spacer(Modifier.width(8.dp))
                                Text(track.name, Modifier.weight(1f), maxLines = 1,
                                    fontWeight = FontWeight.SemiBold)
                                IconButton(onClick = {
                                    mix[key] = settings.copy(muted = !settings.muted)
                                    applyMix()
                                }) {
                                    Icon(
                                        if (settings.muted) Icons.Default.VolumeOff else Icons.Default.VolumeUp,
                                        contentDescription = if (settings.muted) "Activar sonido" else "Silenciar",
                                        tint = if (settings.muted) Accent else Muted
                                    )
                                }
                                TextButton(onClick = {
                                    mix[key] = settings.copy(solo = !settings.solo)
                                    applyMix()
                                }) {
                                    Text(if (settings.solo) "SOLO" else "Solo",
                                        color = if (settings.solo) Accent else Muted)
                                }
                                IconButton(onClick = { onRemove(track); mix.remove(key); applyMix() }) {
                                    Icon(Icons.Default.DeleteOutline, contentDescription = "Eliminar",
                                        tint = Muted)
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Vol", color = Muted, fontSize = 11.sp)
                                Slider(
                                    value = settings.volume,
                                    onValueChange = {
                                        mix[key] = settings.copy(volume = it)
                                        applyMix()
                                    },
                                    modifier = Modifier.weight(1f),
                                    valueRange = 0f..1f
                                )
                                Text("${(settings.volume * 100).toInt()}%",
                                    color = Muted, fontSize = 11.sp)
                            }
                            Box(
                                Modifier.fillMaxWidth().height(22.dp)
                                    .background(Color(0xFF242039), RoundedCornerShape(6.dp))
                            ) {
                                Box(
                                    Modifier.fillMaxWidth(0.72f).fillMaxHeight()
                                        .background(Accent.copy(alpha = 0.65f), RoundedCornerShape(6.dp))
                                )
                            }
                        }
                    }
                }
            }
            Text(
                "El volumen, silencio y Solo se actualizan durante la reproducción. La sincronía entre pistas sigue siendo aproximada; aún faltan formas de onda y edición de clips.",
                color = Muted, fontSize = 10.sp
            )
        }
    }
}

@Composable
private fun AiPage(modifier: Modifier) {
    Column(modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("ESTUDIO IA", color = Accent, fontWeight = FontWeight.Bold, fontSize = 11.sp)
        Text("Dale forma a tus ideas", fontSize = 27.sp, fontWeight = FontWeight.Black)
        Text("La generación se conectará a servicios remotos para procesar proyectos largos sin bloquear el móvil.",
            color = Muted)
        listOf(
            "Crear canción completa", "Generar instrumental o voz", "Ampliar una canción",
            "Remix y transformación", "Separar instrumentos (stems)",
            "Convertir MIDI con grabación de referencia"
        ).forEach { feature ->
            Card(colors = CardDefaults.cardColors(containerColor = SurfaceDark),
                shape = RoundedCornerShape(14.dp)) {
                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.AutoAwesome, null, tint = Accent)
                    Spacer(Modifier.width(12.dp))
                    Text(feature, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.weight(1f))
                    Text("En desarrollo", color = Muted, fontSize = 10.sp)
                }
            }
        }
    }
}

@Composable
private fun LibraryPage(modifier: Modifier, projectName: String, trackCount: Int) {
    Column(modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("BIBLIOTECA", color = Accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        Text("Tus proyectos", fontSize = 27.sp, fontWeight = FontWeight.Black)
        Card(colors = CardDefaults.cardColors(containerColor = SurfaceDark),
            shape = RoundedCornerShape(16.dp)) {
            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                Text(projectName, fontWeight = FontWeight.Bold)
                Text("$trackCount archivos guardados en este proyecto", color = Muted, fontSize = 12.sp)
            }
        }
        Text("El proyecto se recupera al volver a abrir la aplicación. La gestión de varios proyectos se añadirá en una fase posterior.",
            color = Muted, fontSize = 12.sp)
    }
}

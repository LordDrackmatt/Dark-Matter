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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File

private val Bg = Color(0xFF090B12)
private val Panel = Color(0xFF151925)
private val Purple = Color(0xFF9B6CFF)
private val Grey = Color(0xFF9AA3B5)

private const val PREFS = "dark_matter_projects_v4"
private const val PROJECTS = "projects_json"
private const val ACTIVE = "active_project"

private data class Track(val name: String, val uri: Uri, val midi: Boolean = false)
private data class Mix(val volume: Float = .8f, val muted: Boolean = false, val solo: Boolean = false)

class MainActivity : ComponentActivity() {
    private val players = linkedMapOf<String, MediaPlayer>()
    private var playing by mutableStateOf(false)
    private var playPosition by mutableLongStateOf(0L)
    private var totalDuration by mutableLongStateOf(0L)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            DarkMatterApp(
                playing, playPosition, totalDuration,
                { list, from -> startTracks(list, from) },
                { stopTracks() },
                { seekTracks(it) },
                { updateMix(it) },
                { readPosition() },
                { p, d ->
                    playPosition = p
                    if (d > totalDuration) totalDuration = d
                }
            )
        }
    }

    private fun startTracks(tracks: List<Pair<Uri, Float>>, from: Long) {
        stopTracks()
        totalDuration = 0L

        tracks.forEach { (uri, volume) ->
            runCatching {
                val mp = MediaPlayer()
                mp.setDataSource(this, uri)
                mp.setVolume(volume, volume)
                players[uri.toString()] = mp

                mp.setOnPreparedListener { player ->
                    val d = player.duration.toLong()
                    if (d > totalDuration) totalDuration = d

                    if (from > 0) {
                        runCatching {
                            player.seekTo(from.coerceAtMost(d).toInt())
                        }
                    }

                    runCatching { player.start() }
                    playing = players.values.any {
                        runCatching { it.isPlaying }.getOrDefault(false)
                    }
                }

                mp.setOnCompletionListener { player ->
                    runCatching { player.release() }
                    players.remove(uri.toString())
                    playing = players.values.any {
                        runCatching { it.isPlaying }.getOrDefault(false)
                    }
                }

                mp.prepareAsync()
            }
        }
    }

    private fun readPosition(): Long =
        players.values.firstNotNullOfOrNull {
            runCatching { it.currentPosition.toLong() }.getOrNull()
        } ?: 0L

    private fun updateMix(volumes: Map<String, Float>) {
        players.forEach { (key, player) ->
            val v = (volumes[key] ?: 0f).coerceIn(0f, 1f)
            runCatching { player.setVolume(v, v) }
        }
    }

    private fun seekTracks(position: Long) {
        playPosition = position.coerceAtLeast(0)
        players.values.forEach {
            runCatching { it.seekTo(playPosition.toInt()) }
        }
    }

    private fun stopTracks() {
        players.values.toList().forEach {
            runCatching { if (it.isPlaying) it.stop() }
            runCatching { it.release() }
        }
        players.clear()
        playing = false
        playPosition = 0L
    }

    override fun onDestroy() {
        stopTracks()
        super.onDestroy()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DarkMatterApp(
    playing: Boolean,
    position: Long,
    duration: Long,
    onPlay: (List<Pair<Uri, Float>>, Long) -> Unit,
    onStop: () -> Unit,
    onSeek: (Long) -> Unit,
    onMix: (Map<String, Float>) -> Unit,
    onReadPosition: () -> Long,
    onPosition: (Long, Long) -> Unit
) {
    val context = LocalContext.current
    val prefs = remember {
        context.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE)
    }

    var page by remember { mutableStateOf("Inicio") }

    val projectMap = remember {
        mutableStateMapOf<String, MutableList<Track>>().apply {
            prefs.getString(PROJECTS, null)?.let { raw ->
                runCatching {
                    val obj = JSONObject(raw)
                    obj.keys().forEach { name ->
                        val a = obj.getJSONArray(name)
                        this[name] = MutableList(a.length()) { i ->
                            val x = a.getJSONObject(i)
                            Track(
                                x.getString("name"),
                                Uri.parse(x.getString("uri")),
                                x.optBoolean("midi")
                            )
                        }
                    }
                }
            }
            if (isEmpty()) this["Mi primer proyecto"] = mutableListOf()
        }
    }

    var active by remember {
        mutableStateOf(
            prefs.getString(ACTIVE, projectMap.keys.first())
                ?: projectMap.keys.first()
        )
    }

    if (!projectMap.containsKey(active)) active = projectMap.keys.first()

    val tracks = remember(active) {
        mutableStateListOf<Track>().apply {
            addAll(projectMap[active].orEmpty())
        }
    }

    var showNew by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf("") }
    var showProjects by remember { mutableStateOf(false) }
    var mixRefresh by remember { mutableIntStateOf(0) }

    fun persist() {
        val root = JSONObject()
        projectMap.forEach { (name, list) ->
            root.put(name, JSONArray().apply {
                list.forEach { t ->
                    put(
                        JSONObject()
                            .put("name", t.name)
                            .put("uri", t.uri.toString())
                            .put("midi", t.midi)
                    )
                }
            })
        }
        prefs.edit()
            .putString(PROJECTS, root.toString())
            .putString(ACTIVE, active)
            .apply()
    }

    fun saveTracks() {
        projectMap[active] = tracks.toMutableList()
        persist()
    }

    val audioPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        uris.forEach { uri ->
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }

            if (tracks.none { it.uri == uri }) {
                tracks.add(
                    Track(
                        uri.lastPathSegment?.substringAfterLast('/')
                            ?: "Audio importado",
                        uri
                    )
                )
            }
        }

        saveTracks()
        if (uris.isNotEmpty()) page = "Editor"
    }

    val midiPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }

            val parts = runCatching {
                val bytes = context.contentResolver.openInputStream(uri)!!.use {
                    it.readBytes()
                }

                splitMidiByChannel(
                    bytes,
                    File(context.filesDir, "midi_parts").apply { mkdirs() }
                )
            }.getOrElse { emptyList() }

            if (parts.isEmpty()) {
                tracks.add(
                    Track(
                        "MIDI sin separar · ${uri.lastPathSegment ?: "archivo"}",
                        uri,
                        true
                    )
                )
            } else {
                parts.forEach {
                    tracks.add(Track(it.first, Uri.fromFile(it.second), true))
                }
            }

            saveTracks()
            page = "Editor"
        }
    }

    LaunchedEffect(playing) {
        while (playing) {
            onPosition(onReadPosition(), duration)
            delay(180)
        }
    }

    LaunchedEffect(tracks.size, active, mixRefresh) {
        saveTracks()
    }

    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Purple,
            background = Bg,
            surface = Panel,
            onBackground = Color.White,
            onSurface = Color.White
        )
    ) {
        Scaffold(
            containerColor = Bg,

            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text(
                                "DARK MATTER",
                                fontWeight = FontWeight.Black,
                                letterSpacing = 2.sp
                            )
                            Text(
                                "MUSIC STUDIO",
                                color = Grey,
                                fontSize = 10.sp,
                                letterSpacing = 2.sp
                            )
                        }
                    },
                    actions = {
                        IconButton(onClick = { showProjects = true }) {
                            Icon(Icons.Default.FolderOpen, "Proyectos")
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Bg,
                        titleContentColor = Color.White
                    )
                )
            },

            bottomBar = {
                NavigationBar(containerColor = Panel) {
                    listOf("Inicio", "Editor", "IA", "Biblioteca").forEach { p ->
                        val icon = when (p) {
                            "Inicio" -> Icons.Default.Home
                            "Editor" -> Icons.Default.GraphicEq
                            "IA" -> Icons.Default.AutoAwesome
                            else -> Icons.Default.Folder
                        }

                        NavigationBarItem(
                            selected = page == p,
                            onClick = { page = p },
                            icon = { Icon(icon, contentDescription = p) },
                            label = { Text(p) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = Purple,
                                indicatorColor = Purple.copy(alpha = 0.18f),
                                selectedTextColor = Color.White,
                                unselectedTextColor = Grey
                            )
                        )
                    }
                }
            }
        ) { padding ->

            when (page) {
                "Inicio" -> StudioHomePage(
                    Modifier.padding(padding),
                    active,
                    tracks.size,
                    onNewProject = {
                        draft = ""
                        showNew = true
                    },
                    onImportAudio = {
                        audioPicker.launch(arrayOf("audio/*"))
                    },
                    onImportMidi = {
                        midiPicker.launch(
                            arrayOf(
                                "audio/midi",
                                "audio/x-midi",
                                "application/octet-stream"
                            )
                        )
                    },
                    onOpenEditor = {
                        page = "Editor"
                    }
                )

                "Editor" -> Editor(
                    Modifier.padding(padding),
                    active,
                    tracks,
                    playing,
                    position,
                    duration,
                    { audioPicker.launch(arrayOf("audio/*")) },
                    {
                        midiPicker.launch(
                            arrayOf(
                                "audio/midi",
                                "audio/x-midi",
                                "application/octet-stream"
                            )
                        )
                    },
                    { from, vols ->
                        onPlay(
                            tracks.filterNot { it.midi }.map {
                                it.uri to (vols[it.uri.toString()] ?: 0f)
                            },
                            from
                        )
                    },
                    onStop,
                    onSeek,
                    onMix,
                    { t ->
                        tracks.remove(t)
                        saveTracks()
                    },
                    { mixRefresh++ }
                )

                "IA" -> Column(
                    Modifier.padding(padding).fillMaxSize().padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        "ESTUDIO IA",
                        color = Purple,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "Procesamiento remoto",
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Black
                    )
                    Text(
                        "La generación musical, separación de stems y conversión avanzada MIDI requieren conectar servicios. Todavía no están activados en esta versión.",
                        color = Grey
                    )

                    listOf(
                        "Crear canciones completas",
                        "Generar voz e instrumentos",
                        "Separar instrumentos",
                        "Adaptar grabaciones a MIDI"
                    ).forEach {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = Panel)
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Default.AutoAwesome,
                                    null,
                                    tint = Purple
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(it, Modifier.weight(1f))
                                Text("Pendiente", color = Grey, fontSize = 10.sp)
                            }
                        }
                    }
                }

                else -> Column(
                    Modifier.padding(padding).fillMaxSize().padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        "BIBLIOTECA",
                        color = Purple,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    )
                    Text(
                        "Tus proyectos",
                        fontSize = 27.sp,
                        fontWeight = FontWeight.Black
                    )

                    projectMap.keys.toList().forEach { name ->
                        Card(
                            Modifier.fillMaxWidth().clickable {
                                saveTracks()
                                active = name
                                prefs.edit().putString(ACTIVE, name).apply()
                                page = "Editor"
                            },
                            colors = CardDefaults.cardColors(containerColor = Panel)
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.Folder, null, tint = Purple)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(name, fontWeight = FontWeight.Bold)
                                    Text(
                                        "${projectMap[name]?.size ?: 0} pistas",
                                        color = Grey,
                                        fontSize = 11.sp
                                    )
                                }
                                if (name == active) {
                                    Text("ACTUAL", color = Purple, fontSize = 10.sp)
                                }
                            }
                        }
                    }

                    Button(onClick = {
                        draft = ""
                        showNew = true
                    }) {
                        Text("Crear proyecto")
                    }
                }
            }
        }

        if (showNew) {
            AlertDialog(
                onDismissRequest = { showNew = false },
                title = { Text("Nuevo proyecto") },
                text = {
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        label = { Text("Nombre del proyecto") }
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        val name = draft.trim()
                        if (name.isNotEmpty()) {
                            saveTracks()
                            if (!projectMap.containsKey(name)) {
                                projectMap[name] = mutableListOf()
                            }
                            active = name
                            page = "Editor"
                            persist()
                        }
                        showNew = false
                    }) {
                        Text("Crear")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showNew = false }) {
                        Text("Cancelar")
                    }
                }
            )
        }

        if (showProjects) {
            AlertDialog(
                onDismissRequest = { showProjects = false },
                title = { Text("Cambiar de proyecto") },
                text = {
                    Column {
                        projectMap.keys.forEach { name ->
                            TextButton(onClick = {
                                saveTracks()
                                active = name
                                showProjects = false
                                page = "Editor"
                            }) {
                                Text(name)
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showProjects = false }) {
                        Text("Cerrar")
                    }
                }
            )
        }
    }
}

@Composable
private fun StudioHomePage(
    modifier: Modifier,
    projectName: String,
    trackCount: Int,
    onNewProject: () -> Unit,
    onImportAudio: () -> Unit,
    onImportMidi: () -> Unit,
    onOpenEditor: () -> Unit
) {
    LazyColumn(
        modifier.fillMaxSize().padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Text(
                "CREA SIN LÍMITES CREATIVOS",
                color = Purple,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.5.sp
            )
            Text(
                "Tu música.\nTu universo.",
                fontSize = 34.sp,
                lineHeight = 39.sp,
                fontWeight = FontWeight.Black
            )
            Text(
                "Un estudio musical en tu bolsillo.",
                color = Grey
            )
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StudioActionCard(
                    "Proyecto",
                    "Crear o cambiar proyecto",
                    Icons.Default.Add,
                    Modifier.weight(1f),
                    onNewProject
                )
                StudioActionCard(
                    "Importar audio",
                    "Añade tus archivos",
                    Icons.Default.UploadFile,
                    Modifier.weight(1f),
                    onImportAudio
                )
            }
        }

        item {
            StudioActionCard(
                "Importar MIDI",
                "Separar instrumentos por canales",
                Icons.Default.Piano,
                Modifier.fillMaxWidth(),
                onImportMidi
            )
        }

        item {
            StudioSectionHeading("CONTINUAR")

            Card(
                Modifier.fillMaxWidth().clickable(onClick = onOpenEditor),
                colors = CardDefaults.cardColors(containerColor = Panel),
                shape = RoundedCornerShape(18.dp)
            ) {
                Row(
                    Modifier.padding(18.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Default.GraphicEq,
                        null,
                        tint = Purple,
                        modifier = Modifier.size(36.dp)
                    )
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(projectName, fontWeight = FontWeight.Bold)
                        Text(
                            "$trackCount pistas guardadas",
                            color = Grey,
                            fontSize = 12.sp
                        )
                    }
                    Icon(
                        Icons.Default.ChevronRight,
                        null,
                        tint = Grey
                    )
                }
            }
        }

        item {
            StudioSectionHeading("HERRAMIENTAS DEL ESTUDIO")

            StudioFeatureRow(
                Icons.Default.AutoAwesome,
                "Generación musical IA",
                "Canciones, voces, instrumentales, extensión y remix"
            )
            StudioFeatureRow(
                Icons.Default.GraphicEq,
                "Editor multipista",
                "Trabaja con tus instrumentos y grabaciones"
            )
            StudioFeatureRow(
                Icons.Default.Piano,
                "Importación MIDI",
                "Importa y separa los instrumentos por canales"
            )
            StudioFeatureRow(
                Icons.Default.Tune,
                "Mezcla y reproducción",
                "Control de volumen, silencio y Solo"
            )
        }
    }
}

@Composable
private fun StudioActionCard(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    modifier: Modifier,
    onClick: () -> Unit
) {
    Card(
        modifier.clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = Panel),
        shape = RoundedCornerShape(18.dp)
    ) {
        Column(
            Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                icon,
                null,
                tint = Purple,
                modifier = Modifier.size(28.dp)
            )
            Text(title, fontWeight = FontWeight.Bold)
            Text(subtitle, color = Grey, fontSize = 11.sp)
        }
    }
}

@Composable
private fun StudioSectionHeading(text: String) {
    Text(
        text,
        color = Grey,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 1.5.sp,
        modifier = Modifier.padding(bottom = 9.dp)
    )
}

@Composable
private fun StudioFeatureRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    detail: String
) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            color = Purple.copy(alpha = 0.15f),
            shape = RoundedCornerShape(12.dp)
        ) {
            Icon(
                icon,
                null,
                tint = Purple,
                modifier = Modifier.padding(11.dp).size(22.dp)
            )
        }
        Spacer(Modifier.width(12.dp))
        Column {
            Text(title, fontWeight = FontWeight.SemiBold)
            Text(detail, color = Grey, fontSize = 11.sp)
        }
    }
}

@Composable
private fun Editor(
    modifier: Modifier,
    project: String,
    tracks: List<Track>,
    playing: Boolean,
    position: Long,
    duration: Long,
    onImport: () -> Unit,
    onImportMidi: () -> Unit,
    onPlay: (Long, Map<String, Float>) -> Unit,
    onStop: () -> Unit,
    onSeek: (Long) -> Unit,
    onMix: (Map<String, Float>) -> Unit,
    onRemove: (Track) -> Unit,
    onMixChanged: () -> Unit
) {
    val mix = remember { mutableStateMapOf<String, Mix>() }
    val anySolo = tracks.any { mix[it.uri.toString()]?.solo == true }

    fun volumes(): Map<String, Float> =
        tracks.filterNot { it.midi }.associate { t ->
            val m = mix[t.uri.toString()] ?: Mix()
            t.uri.toString() to
                if ((anySolo && m.solo) || (!anySolo && !m.muted)) {
                    m.volume
                } else {
                    0f
                }
        }

    LaunchedEffect(mix.toMap(), tracks.size) {
        onMix(volumes())
    }

    fun time(ms: Long) =
        "%02d:%02d".format(ms / 60000, (ms / 1000) % 60)

    Column(
        modifier.fillMaxSize().padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    "EDITOR MULTIPISTA",
                    color = Purple,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    project,
                    fontSize = 21.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            FilledTonalButton(onClick = onImport) {
                Icon(Icons.Default.Add, null)
                Text(" Audio")
            }
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Button(
                onClick = { onPlay(position, volumes()) },
                enabled = tracks.any { !it.midi } && !playing
            ) {
                Icon(Icons.Default.PlayArrow, null)
                Text(" Play")
            }

            OutlinedButton(onClick = onStop, enabled = playing) {
                Icon(Icons.Default.Stop, null)
                Text(" Stop")
            }

            Text(
                if (playing) "EN MARCHA" else "PARADO",
                color = if (playing) Color(0xFF45E08A) else Grey,
                fontSize = 10.sp
            )
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = Panel),
            shape = RoundedCornerShape(14.dp)
        ) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 7.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(time(position), fontWeight = FontWeight.Bold)
                    Spacer(Modifier.weight(1f))
                    Text(time(duration), color = Grey)
                }

                Slider(
                    value = if (duration > 0) {
                        position.toFloat().coerceIn(0f, duration.toFloat())
                    } else {
                        0f
                    },
                    onValueChange = { onSeek(it.toLong()) },
                    valueRange = 0f..duration.coerceAtLeast(1L).toFloat(),
                    enabled = duration > 0
                )

                Text(
                    "Barra de reproducción · arrastra para elegir la posición",
                    color = Grey,
                    fontSize = 10.sp
                )
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "PISTAS",
                color = Grey,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onImportMidi) {
                Icon(Icons.Default.Piano, null)
                Text("Importar MIDI")
            }
        }

        if (tracks.isEmpty()) {
            Box(
                Modifier.weight(1f).fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        Icons.Default.AudioFile,
                        null,
                        tint = Grey,
                        modifier = Modifier.size(48.dp)
                    )
                    Text("Sesión vacía", fontWeight = FontWeight.Bold)
                    Text(
                        "Importa audio o MIDI para comenzar.",
                        color = Grey,
                        fontSize = 12.sp
                    )
                }
            }
        } else {
            LazyColumn(
                Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(tracks, key = { it.uri.toString() }) { track ->
                    val key = track.uri.toString()
                    val m = mix[key] ?: Mix()

                    Card(
                        colors = CardDefaults.cardColors(containerColor = Panel),
                        shape = RoundedCornerShape(13.dp)
                    ) {
                        Column(
                            Modifier.fillMaxWidth().padding(10.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    if (track.midi) Icons.Default.Piano
                                    else Icons.Default.GraphicEq,
                                    null,
                                    tint = Purple
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    track.name,
                                    Modifier.weight(1f),
                                    maxLines = 1,
                                    fontWeight = FontWeight.SemiBold
                                )

                                if (!track.midi) {
                                    IconButton(onClick = {
                                        mix[key] = m.copy(muted = !m.muted)
                                        onMixChanged()
                                    }) {
                                        Icon(
                                            if (m.muted) Icons.Default.VolumeOff
                                            else Icons.Default.VolumeUp,
                                            null,
                                            tint = if (m.muted) Purple else Grey
                                        )
                                    }

                                    TextButton(onClick = {
                                        mix[key] = m.copy(solo = !m.solo)
                                        onMixChanged()
                                    }) {
                                        Text(
                                            if (m.solo) "SOLO" else "Solo",
                                            color = if (m.solo) Purple else Grey
                                        )
                                    }
                                }

                                IconButton(onClick = {
                                    onRemove(track)
                                    mix.remove(key)
                                    onMixChanged()
                                }) {
                                    Icon(
                                        Icons.Default.DeleteOutline,
                                        null,
                                        tint = Grey
                                    )
                                }
                            }

                            if (track.midi) {
                                Text(
                                    "Parte MIDI separada por canal · necesita un sintetizador para sonar",
                                    color = Grey,
                                    fontSize = 10.sp
                                )
                            } else {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("Vol", color = Grey, fontSize = 11.sp)
                                    Slider(
                                        value = m.volume,
                                        onValueChange = {
                                            mix[key] = m.copy(volume = it)
                                            onMixChanged()
                                        },
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        "${(m.volume * 100).toInt()}%",
                                        color = Grey,
                                        fontSize = 10.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private data class MidiEvent(
    val tick: Long,
    val bytes: ByteArray,
    val order: Int
)

private fun splitMidiByChannel(
    data: ByteArray,
    folder: File
): List<Pair<String, File>> {
    var p = 0

    fun u8() = data[p++].toInt() and 255
    fun u32() = (u8() shl 24) or (u8() shl 16) or (u8() shl 8) or u8()

    fun vlq(): Long {
        var v = 0L
        var b: Int
        do {
            b = u8()
            v = (v shl 7) or (b and 127).toLong()
        } while (b and 128 != 0)
        return v
    }

    if (data.size < 14 || String(data, 0, 4) != "MThd") {
        return emptyList()
    }

    p = 4
    val header = u32()
    if (header < 6 || p + header > data.size) return emptyList()

    u8()
    u8()

    val trackCount = (u8() shl 8) or u8()
    val division = (u8() shl 8) or u8()
    p = 8 + header

    val channels = (0..15).associateWith { mutableListOf<MidiEvent>() }
    val programs = IntArray(16)
    val globals = mutableListOf<MidiEvent>()
    var order = 0

    repeat(trackCount) {
        if (p + 8 > data.size || String(data, p, 4) != "MTrk") {
            return@repeat
        }

        p += 4
        val end = (p + u32()).coerceAtMost(data.size)
        var tick = 0L
        var running = 0

        while (p < end) {
            tick += vlq()
            var status = u8()

            if (status < 128) {
                if (running == 0) break
                p--
                status = running
            } else if (status < 240) {
                running = status
            }

            when {
                status == 255 -> {
                    val type = u8()
                    val n = vlq().toInt()
                    if (n < 0 || p + n > end) break

                    val payload = data.copyOfRange(p, p + n)
                    p += n

                    if (type == 0x51 || type == 0x58 || type == 0x59) {
                        globals.add(
                            MidiEvent(
                                tick,
                                byteArrayOf(255.toByte(), type.toByte()) +
                                    encodeVlq(n.toLong()) + payload,
                                order++
                            )
                        )
                    }

                    if (type == 0x2F) break
                }

                status == 240 || status == 247 -> {
                    val n = vlq().toInt()
                    p = (p + n).coerceAtMost(end)
                }

                status in 128..239 -> {
                    val kind = status and 240
                    val n = if (kind == 0xC0 || kind == 0xD0) 1 else 2
                    if (p + n > end) break

                    val bytes = ByteArray(n) { u8().toByte() }
                    val ch = status and 15

                    if (kind == 0xC0) {
                        programs[ch] = bytes[0].toInt() and 127
                    }

                    channels.getValue(ch).add(
                        MidiEvent(
                            tick,
                            byteArrayOf(status.toByte()) + bytes,
                            order++
                        )
                    )
                }

                else -> break
            }
        }

        p = end
    }

    val gm = listOf(
        "Piano", "Bright Piano", "Electric Piano", "Honky-tonk Piano",
        "Electric Piano 2", "Harpsichord", "Clavinet", "Celesta",
        "Glockenspiel", "Music Box", "Vibraphone", "Marimba",
        "Xylophone", "Tubular Bells", "Dulcimer", "Drawbar Organ",
        "Percussive Organ", "Rock Organ", "Church Organ", "Reed Organ",
        "Accordion", "Harmonica", "Tango Accordion", "Nylon Guitar",
        "Steel Guitar", "Jazz Guitar", "Clean Guitar", "Muted Guitar",
        "Overdriven Guitar", "Distortion Guitar", "Guitar Harmonics",
        "Acoustic Bass", "Finger Bass", "Pick Bass", "Fretless Bass",
        "Slap Bass 1", "Slap Bass 2", "Synth Bass 1", "Synth Bass 2",
        "Violin", "Viola", "Cello", "Contrabass", "Tremolo Strings",
        "Pizzicato Strings", "Harp", "Timpani", "Strings",
        "Synth Strings", "Choir", "Voice", "Trumpet", "Trombone",
        "Tuba", "Muted Trumpet", "French Horn", "Brass Section",
        "Synth Brass", "Soprano Sax", "Alto Sax", "Tenor Sax",
        "Baritone Sax", "Oboe", "English Horn", "Bassoon", "Clarinet",
        "Piccolo", "Flute", "Recorder", "Pan Flute", "Blown Bottle",
        "Shakuhachi", "Whistle", "Ocarina"
    )

    val result = mutableListOf<Pair<String, File>>()

    channels.forEach { (ch, events) ->
        if (events.isNotEmpty()) {
            val all = (globals + events)
                .sortedWith(compareBy<MidiEvent> { it.tick }.thenBy { it.order })
                .toMutableList()

            all.add(
                MidiEvent(
                    (all.maxOfOrNull { it.tick } ?: 0L) + 1,
                    byteArrayOf(255.toByte(), 0x2F, 0),
                    Int.MAX_VALUE
                )
            )

            val trackOut = ByteArrayOutputStream()
            var previous = 0L

            all.forEach { e ->
                trackOut.write(encodeVlq((e.tick - previous).coerceAtLeast(0)))
                trackOut.write(e.bytes)
                previous = e.tick
            }

            val body = trackOut.toByteArray()
            val out = ByteArrayOutputStream()

            out.write("MThd".toByteArray())
            out.write(int32(6))
            out.write(
                byteArrayOf(
                    0, 0, 0, 1,
                    (division shr 8).toByte(),
                    division.toByte()
                )
            )
            out.write("MTrk".toByteArray())
            out.write(int32(body.size))
            out.write(body)

            val instrument = if (ch == 9) {
                "Batería"
            } else {
                gm.getOrNull(programs[ch]) ?: "Instrumento ${programs[ch] + 1}"
            }

            val file = File(folder, "midi_${ch}_${System.nanoTime()}.mid")
            file.writeBytes(out.toByteArray())
            result.add("$instrument · canal ${ch + 1}" to file)
        }
    }

    return result
}

private fun encodeVlq(value: Long): ByteArray {
    var v = value.coerceAtLeast(0)
    val b = ByteArray(5)
    var i = 4
    b[i] = (v and 127).toByte()
    v = v shr 7

    while (v > 0 && i > 0) {
        i--
        b[i] = ((v and 127) or 128).toByte()
        v = v shr 7
    }

    return b.copyOfRange(i, 5)
}

private fun int32(v: Int) = byteArrayOf(
    (v ushr 24).toByte(),
    (v ushr 16).toByte(),
    (v ushr 8).toByte(),
    v.toByte()
)

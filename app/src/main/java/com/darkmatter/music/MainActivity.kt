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
private const val SAMPLES = "sample_library_v1"

private data class Track(val name: String, val uri: Uri, val midi: Boolean = false)
private data class Sample(val name: String, val uri: Uri)
private data class Mix(val volume: Float = .8f, val muted: Boolean = false, val solo: Boolean = false)

class MainActivity : ComponentActivity() {
    private val players = linkedMapOf<String, MediaPlayer>()
    private var midiEngine: FluidSynthEngine? = null
    private var playing by mutableStateOf(false)
    private var playPosition by mutableLongStateOf(0L)
    private var totalDuration by mutableLongStateOf(0L)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            DarkMatterApp(
                playing, playPosition, totalDuration,
                { list, from, sf2 -> startTracks(list, from, sf2) },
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

    private fun startTracks(tracks: List<Triple<Uri, Float, Boolean>>, from: Long, sf2Path: String?) {
        stopTracks()
        totalDuration = 0L
        if (tracks.isEmpty()) return
        val midiFiles = tracks.filter { it.third }.map { File(it.first.path ?: "") }.filter { it.isFile }
        val audioFiles = tracks.filterNot { it.third }
        if (midiFiles.isNotEmpty()) {
            if (sf2Path.isNullOrBlank() || !File(sf2Path).isFile) {
                playing = false
            } else {
                runCatching {
                    val master = mergeMidiFiles(midiFiles, File(cacheDir, "midi_master_${System.nanoTime()}.mid"))
                    val engine = FluidSynthEngine()
                    check(engine.initialize(sf2Path)) { "No se pudo cargar el SoundFont seleccionado." }
                    check(engine.loadMidi(master.absolutePath)) { "No se pudo cargar el MIDI." }
                    midiEngine = engine
                    check(engine.play()) { "No se pudo iniciar FluidSynth." }
                    playing = true
                }.onFailure { android.util.Log.e("DarkMatter", "Error reproduciendo MIDI", it) }
            }
        }
        audioFiles.forEach { (uri, volume, _) ->
            runCatching {
                val mp = MediaPlayer()
                mp.setDataSource(this, uri)
                mp.setVolume(volume, volume)
                players[uri.toString()] = mp
                mp.setOnPreparedListener { player ->
                    val d = player.duration.toLong()
                    if (d > totalDuration) totalDuration = d
                    if (from > 0) runCatching { player.seekTo(from.coerceAtMost(d).toInt()) }
                    runCatching { player.start() }
                    playing = (midiEngine != null) || players.values.any { runCatching { it.isPlaying }.getOrDefault(false) }
                }
                mp.setOnCompletionListener { player ->
                    runCatching { player.release() }
                    players.remove(uri.toString())
                    playing = (midiEngine != null) || players.values.any { runCatching { it.isPlaying }.getOrDefault(false) }
                }
                mp.setOnErrorListener { player, _, _ ->
                    runCatching { player.release() }
                    players.remove(uri.toString())
                    playing = (midiEngine != null) || players.values.any { runCatching { it.isPlaying }.getOrDefault(false) }
                    true
                }
                mp.prepareAsync()
            }
        }
        if (audioFiles.isNotEmpty() && players.isNotEmpty()) playing = true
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
        players.values.forEach { runCatching { it.seekTo(playPosition.toInt()) } }
    }

    private fun stopTracks() {
        players.values.toList().forEach {
            runCatching { if (it.isPlaying) it.stop() }
            runCatching { it.release() }
        }
        players.clear()
        runCatching { midiEngine?.close() }
        midiEngine = null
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
    onPlay: (List<Triple<Uri, Float, Boolean>>, Long, String?) -> Unit,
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
    var midiError by remember { mutableStateOf<String?>(null) }
    var soundFontPath by remember { mutableStateOf(prefs.getString("selected_sf2_path", null)) }
    val soundFontPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                rememberPermission(uri)
                val target = File(context.filesDir, "soundfonts").apply { mkdirs() }
                    .resolve("selected_${System.currentTimeMillis()}.sf2")
                context.contentResolver.openInputStream(uri)?.use { input -> target.outputStream().use { output -> input.copyTo(output) } }
                    ?: error("No se pudo leer el SoundFont.")
                soundFontPath = target.absolutePath
                prefs.edit().putString("selected_sf2_path", target.absolutePath).apply()
            }.onFailure { midiError = it.message ?: "No se pudo importar el SoundFont." }
        }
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
                            Track(x.getString("name"), Uri.parse(x.getString("uri")), x.optBoolean("midi"))
                        }
                    }
                }
            }
        }
    }
    var active by remember {
        mutableStateOf(prefs.getString(ACTIVE, null)?.takeIf { projectMap.containsKey(it) })
    }
    val tracks = remember(active) {
        mutableStateListOf<Track>().apply { active?.let { addAll(projectMap[it].orEmpty()) } }
    }

    val sampleList = remember {
        mutableStateListOf<Sample>().apply {
            prefs.getString(SAMPLES, null)?.let { raw ->
                runCatching {
                    val a = JSONArray(raw)
                    for (i in 0 until a.length()) {
                        val x = a.getJSONObject(i)
                        add(Sample(x.getString("name"), Uri.parse(x.getString("uri"))))
                    }
                }
            }
        }
    }

    var showNew by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf("") }
    var showProjects by remember { mutableStateOf(false) }
    var editingProject by remember { mutableStateOf<String?>(null) }
    var renamingDraft by remember { mutableStateOf("") }
    var deletingProject by remember { mutableStateOf<String?>(null) }
    var mixRefresh by remember { mutableIntStateOf(0) }

    fun persist() {
        val root = JSONObject()
        projectMap.forEach { (name, list) ->
            root.put(name, JSONArray().apply {
                list.forEach { t ->
                    put(JSONObject().put("name", t.name).put("uri", t.uri.toString()).put("midi", t.midi))
                }
            })
        }
        val editor = prefs.edit().putString(PROJECTS, root.toString())
        if (active == null) editor.remove(ACTIVE) else editor.putString(ACTIVE, active)
        editor.apply()
    }

    fun saveTracks() {
        val current = active ?: return
        projectMap[current] = tracks.toMutableList()
        persist()
    }

    fun persistSamples() {
        val a = JSONArray()
        sampleList.forEach { s ->
            a.put(JSONObject().put("name", s.name).put("uri", s.uri.toString()))
        }
        prefs.edit().putString(SAMPLES, a.toString()).apply()
    }

    fun rememberPermission(uri: Uri) {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
    }

    val audioPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (active != null) {
            uris.forEach { uri ->
                rememberPermission(uri)
                if (tracks.none { it.uri == uri }) {
                    tracks.add(Track(uri.lastPathSegment?.substringAfterLast('/') ?: "Audio importado", uri))
                }
            }
            saveTracks()
            if (uris.isNotEmpty()) page = "Editor"
        } else if (uris.isNotEmpty()) {
            midiError = "Primero crea o abre un proyecto para añadir pistas."
        }
    }

    val samplePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        uris.forEach { uri ->
            rememberPermission(uri)
            if (sampleList.none { it.uri == uri }) {
                sampleList.add(Sample(uri.lastPathSegment?.substringAfterLast('/') ?: "Muestra de audio", uri))
            }
        }
        persistSamples()
    }

    val midiPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            if (active == null) {
                midiError = "Primero crea o abre un proyecto para importar un MIDI."
            } else {
                rememberPermission(uri)
                val parsed = runCatching {
                    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: error("No se pudo leer el archivo.")
                    require(bytes.size >= 14 && String(bytes, 0, 4) == "MThd") {
                        "El archivo elegido no contiene una cabecera MIDI válida."
                    }
                    val parts = splitMidiByOriginalTrack(
                        bytes, File(context.filesDir, "midi_parts").apply { mkdirs() }
                    )
                    bytes to parts
                }
                parsed.onSuccess { (bytes, parts) ->
                    if (parts.isEmpty()) {
                        val local = File(context.filesDir, "midi_parts").apply { mkdirs() }
                            .resolve("midi_original_${System.nanoTime()}.mid")
                        local.writeBytes(bytes)
                        tracks.add(Track("MIDI original · ${uri.lastPathSegment ?: "archivo"}", Uri.fromFile(local), true))
                    } else {
                        parts.forEach { tracks.add(Track(it.first, Uri.fromFile(it.second), true)) }
                    }
                    saveTracks()
                    page = "Editor"
                }.onFailure {
                    midiError = it.message ?: "No se pudo importar el archivo MIDI."
                }
            }
        }
    }

    LaunchedEffect(playing) {
        while (playing) {
            onPosition(onReadPosition(), duration)
            delay(180)
        }
    }
    LaunchedEffect(tracks.size, active, mixRefresh) { saveTracks() }

    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Purple, background = Bg, surface = Panel,
            onBackground = Color.White, onSurface = Color.White
        )
    ) {
        Scaffold(
            containerColor = Bg,
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text("DARK MATTER", fontWeight = FontWeight.Black, letterSpacing = 2.sp)
                            Text("MUSIC STUDIO", color = Grey, fontSize = 10.sp, letterSpacing = 2.sp)
                        }
                    },
                    actions = {
                        IconButton(onClick = { showProjects = true }) {
                            Icon(Icons.Default.FolderOpen, "Proyectos")
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Bg, titleContentColor = Color.White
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
                            selected = page == p, onClick = { page = p },
                            icon = { Icon(icon, contentDescription = p) }, label = { Text(p) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = Purple, indicatorColor = Purple.copy(alpha = .18f),
                                selectedTextColor = Color.White, unselectedTextColor = Grey
                            )
                        )
                    }
                }
            }
        ) { padding ->
            when (page) {
                "Inicio" -> StudioHomePage(
                    Modifier.padding(padding),
                    active ?: "Ningún proyecto abierto",
                    if (active == null) 0 else tracks.size,
                    onNewProject = { draft = ""; showNew = true },
                    onImportAudio = {
                        if (active == null) midiError = "Primero crea o abre un proyecto."
                        else audioPicker.launch(arrayOf("audio/*"))
                    },
                    onImportMidi = {
                        if (active == null) midiError = "Primero crea o abre un proyecto."
                        else midiPicker.launch(arrayOf("*/*"))
                    },
                    onOpenEditor = { if (active != null) page = "Editor" else page = "Biblioteca" }
                )

                "Editor" -> {
                    if (active == null) {
                        EmptyProject(Modifier.padding(padding)) { page = "Biblioteca" }
                    } else {
                        Editor(
                            Modifier.padding(padding), active!!, tracks, playing, position, duration,
                            { audioPicker.launch(arrayOf("audio/*")) },
                            { midiPicker.launch(arrayOf("*/*")) },
                            { from, vols ->
                                if (tracks.any { it.midi } && (soundFontPath.isNullOrBlank() || !File(soundFontPath!!).isFile)) {
                                    midiError = "Selecciona primero un SoundFont SF2 con el botón Elegir SF2."
                                } else {
                                    onPlay(
                                        tracks.map { Triple(it.uri, vols[it.uri.toString()] ?: 0f, it.midi) },
                                        from,
                                        soundFontPath
                                    )
                                }
                            },
                            { soundFontPicker.launch(arrayOf("*/*")) },
                            soundFontPath != null,
                            onStop, onSeek, onMix,
                            { t -> tracks.remove(t); saveTracks() },
                            { mixRefresh++ }
                        )
                    }
                }

                "IA" -> Column(
                    Modifier.padding(padding).fillMaxSize().padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("ESTUDIO IA", color = Purple, fontWeight = FontWeight.Bold)
                    Text("Procesamiento inteligente", fontSize = 26.sp, fontWeight = FontWeight.Black)
                    Text(
                        "La generación musical, separación de stems y conversión avanzada MIDI requieren conectar servicios externos. Esta sección se irá activando por fases.",
                        color = Grey
                    )
                    listOf(
                        "Crear canciones completas", "Generar voz e instrumentos",
                        "Separar instrumentos", "Adaptar grabaciones a MIDI"
                    ).forEach {
                        Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
                            Row(
                                Modifier.fillMaxWidth().padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.AutoAwesome, null, tint = Purple)
                                Spacer(Modifier.width(10.dp))
                                Text(it, Modifier.weight(1f))
                                Text("En desarrollo", color = Grey, fontSize = 10.sp)
                            }
                        }
                    }
                    Text("MUESTRAS PARA INSTRUMENTOS", color = Purple, fontWeight = FontWeight.Bold)
                    Text(
                        "Importa grabaciones que después podremos convertir en instrumentos personalizados. En esta fase se guardan en tu biblioteca; aún no reproducen notas MIDI.",
                        color = Grey
                    )
                    Button(onClick = { samplePicker.launch(arrayOf("audio/*")) }) {
                        Icon(Icons.Default.Add, null)
                        Text(" Importar muestras")
                    }
                    sampleList.forEach { sample ->
                        Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
                            Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.AudioFile, null, tint = Purple)
                                Spacer(Modifier.width(10.dp))
                                Text(sample.name, Modifier.weight(1f), maxLines = 1)
                                IconButton(onClick = {
                                    sampleList.remove(sample)
                                    persistSamples()
                                }) { Icon(Icons.Default.DeleteOutline, "Eliminar muestra", tint = Grey) }
                            }
                        }
                    }
                }

                else -> Column(
                    Modifier.padding(padding).fillMaxSize().padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("BIBLIOTECA", color = Purple, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    Text("Tus proyectos", fontSize = 27.sp, fontWeight = FontWeight.Black)
                    if (projectMap.isEmpty()) {
                        Text("No hay proyectos. Crea uno o importa uno nuevo desde aquí.", color = Grey)
                    }
                    projectMap.keys.toList().forEach { name ->
                        Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(16.dp)) {
                            Column(Modifier.fillMaxWidth().padding(12.dp)) {
                                Row(
                                    Modifier.fillMaxWidth().clickable {
                                        active = name
                                        prefs.edit().putString(ACTIVE, name).apply()
                                        page = "Editor"
                                    },
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Default.Folder, null, tint = Purple)
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(name, fontWeight = FontWeight.Bold)
                                        Text("${projectMap[name]?.size ?: 0} pistas", color = Grey, fontSize = 11.sp)
                                    }
                                    if (name == active) Text("ABIERTO", color = Purple, fontSize = 10.sp)
                                    Icon(Icons.Default.ChevronRight, null, tint = Grey)
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                    TextButton(onClick = {
                                        editingProject = name
                                        renamingDraft = name
                                    }) {
                                        Icon(Icons.Default.Edit, null)
                                        Text(" Renombrar")
                                    }
                                    TextButton(onClick = { deletingProject = name }) {
                                        Icon(Icons.Default.DeleteOutline, null, tint = Color(0xFFFF7777))
                                        Text(" Eliminar", color = Color(0xFFFF7777))
                                    }
                                }
                            }
                        }
                    }
                    Button(onClick = { draft = ""; showNew = true }) {
                        Icon(Icons.Default.Add, null)
                        Text(" Crear proyecto")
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
                        value = draft, onValueChange = { draft = it },
                        label = { Text("Nombre del proyecto") }, singleLine = true
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        val name = draft.trim()
                        if (name.isNotEmpty() && !projectMap.containsKey(name)) {
                            saveTracks()
                            projectMap[name] = mutableListOf()
                            active = name
                            page = "Editor"
                            persist()
                            showNew = false
                        } else if (projectMap.containsKey(name)) {
                            midiError = "Ya existe un proyecto con ese nombre."
                        }
                    }) { Text("Crear") }
                },
                dismissButton = { TextButton(onClick = { showNew = false }) { Text("Cancelar") } }
            )
        }

        editingProject?.let { oldName ->
            AlertDialog(
                onDismissRequest = { editingProject = null },
                title = { Text("Renombrar proyecto") },
                text = {
                    OutlinedTextField(
                        value = renamingDraft, onValueChange = { renamingDraft = it },
                        label = { Text("Nuevo nombre") }, singleLine = true
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        val newName = renamingDraft.trim()
                        if (newName.isNotEmpty() && newName != oldName && !projectMap.containsKey(newName)) {
                            if (active == oldName) saveTracks()
                            val savedTracks = projectMap.remove(oldName) ?: mutableListOf()
                            projectMap[newName] = savedTracks
                            if (active == oldName) {
                                active = newName
                                prefs.edit().putString(ACTIVE, newName).apply()
                            }
                            persist()
                            editingProject = null
                        } else if (newName == oldName) {
                            editingProject = null
                        } else {
                            midiError = if (newName.isBlank()) "Escribe un nombre." else "Ya existe un proyecto con ese nombre."
                        }
                    }) { Text("Guardar") }
                },
                dismissButton = { TextButton(onClick = { editingProject = null }) { Text("Cancelar") } }
            )
        }

        deletingProject?.let { target ->
            AlertDialog(
                onDismissRequest = { deletingProject = null },
                title = { Text("Eliminar proyecto") },
                text = { Text("¿Seguro que quieres eliminar «$target»? Esta acción no se puede deshacer.") },
                confirmButton = {
                    TextButton(onClick = {
                        if (active == target) saveTracks()
                        projectMap.remove(target)
                        if (active == target) {
                            active = null
                            page = "Biblioteca"
                        }
                        persist()
                        deletingProject = null
                    }) { Text("Eliminar", color = Color(0xFFFF7777)) }
                },
                dismissButton = { TextButton(onClick = { deletingProject = null }) { Text("Cancelar") } }
            )
        }

        if (showProjects) {
            AlertDialog(
                onDismissRequest = { showProjects = false },
                title = { Text("Abrir proyecto") },
                text = {
                    Column {
                        if (projectMap.isEmpty()) Text("No hay proyectos guardados.")
                        projectMap.keys.forEach { name ->
                            TextButton(onClick = {
                                active = name
                                prefs.edit().putString(ACTIVE, name).apply()
                                showProjects = false
                                page = "Editor"
                            }) { Text(name) }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { showProjects = false }) { Text("Cerrar") } }
            )
        }

        midiError?.let { message ->
            AlertDialog(
                onDismissRequest = { midiError = null },
                title = { Text("Dark Matter") },
                text = { Text(message) },
                confirmButton = { TextButton(onClick = { midiError = null }) { Text("Aceptar") } }
            )
        }
    }
}

@Composable
private fun EmptyProject(modifier: Modifier, onLibrary: () -> Unit) {
    Column(
        modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(Icons.Default.FolderOpen, null, tint = Purple, modifier = Modifier.size(48.dp))
        Spacer(Modifier.height(12.dp))
        Text("No hay ningún proyecto abierto", fontWeight = FontWeight.Bold)
        Text("Elige uno de la biblioteca o crea uno nuevo.", color = Grey)
        Spacer(Modifier.height(16.dp))
        Button(onClick = onLibrary) { Text("Ir a la biblioteca") }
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
            Text("CREA SIN LÍMITES CREATIVOS", color = Purple, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
            Text("Tu música.\nTu universo.", fontSize = 34.sp, lineHeight = 39.sp, fontWeight = FontWeight.Black)
            Text("Un estudio musical en tu bolsillo.", color = Grey)
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StudioActionCard("Proyecto", "Crear o cambiar proyecto", Icons.Default.Add, Modifier.weight(1f), onNewProject)
                StudioActionCard("Importar audio", "Añade tus archivos", Icons.Default.UploadFile, Modifier.weight(1f), onImportAudio)
            }
        }
        item {
            StudioActionCard("Importar MIDI", "Separar instrumentos por canales", Icons.Default.Piano, Modifier.fillMaxWidth(), onImportMidi)
        }
        item {
            StudioSectionHeading("CONTINUAR")
            Card(
                Modifier.fillMaxWidth().clickable(onClick = onOpenEditor),
                colors = CardDefaults.cardColors(containerColor = Panel),
                shape = RoundedCornerShape(18.dp)
            ) {
                Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.GraphicEq, null, tint = Purple, modifier = Modifier.size(36.dp))
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(projectName, fontWeight = FontWeight.Bold)
                        Text("$trackCount pistas guardadas", color = Grey, fontSize = 12.sp)
                    }
                    Icon(Icons.Default.ChevronRight, null, tint = Grey)
                }
            }
        }
        item {
            StudioSectionHeading("HERRAMIENTAS DEL ESTUDIO")
            StudioFeatureRow(Icons.Default.AutoAwesome, "Generación musical IA", "Canciones, voces, instrumentales, extensión y remix")
            StudioFeatureRow(Icons.Default.GraphicEq, "Editor multipista", "Trabaja con tus instrumentos y grabaciones")
            StudioFeatureRow(Icons.Default.Piano, "Importación MIDI", "Importa y separa los instrumentos por canales")
            StudioFeatureRow(Icons.Default.Tune, "Mezcla y reproducción", "Control de volumen, silencio y Solo")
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
    Card(modifier.clickable(onClick = onClick), colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(icon, null, tint = Purple, modifier = Modifier.size(28.dp))
            Text(title, fontWeight = FontWeight.Bold)
            Text(subtitle, color = Grey, fontSize = 11.sp)
        }
    }
}

@Composable
private fun StudioSectionHeading(text: String) {
    Text(text, color = Grey, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp, modifier = Modifier.padding(bottom = 9.dp))
}

@Composable
private fun StudioFeatureRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, detail: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        Surface(color = Purple.copy(alpha = .15f), shape = RoundedCornerShape(12.dp)) {
            Icon(icon, null, tint = Purple, modifier = Modifier.padding(11.dp).size(22.dp))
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
    onChooseSoundFont: () -> Unit,
    hasSoundFont: Boolean,
    onStop: () -> Unit,
    onSeek: (Long) -> Unit,
    onMix: (Map<String, Float>) -> Unit,
    onRemove: (Track) -> Unit,
    onMixChanged: () -> Unit
) {
    val mix = remember { mutableStateMapOf<String, Mix>() }
    val anySolo = tracks.any { mix[it.uri.toString()]?.solo == true }
    fun volumes(): Map<String, Float> = tracks.associate { t ->
        val m = mix[t.uri.toString()] ?: Mix()
        t.uri.toString() to if ((anySolo && m.solo) || (!anySolo && !m.muted)) m.volume else 0f
    }
    LaunchedEffect(mix.toMap(), tracks.size) { onMix(volumes()) }
    fun time(ms: Long) = "%02d:%02d".format(ms / 60000, (ms / 1000) % 60)

    Column(modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("EDITOR MULTIPISTA", color = Purple, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Text(project, fontSize = 21.sp, fontWeight = FontWeight.Bold)
            }
            FilledTonalButton(onClick = onImport) {
                Icon(Icons.Default.Add, null)
                Text(" Audio")
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = { onPlay(position, volumes()) }, enabled = tracks.isNotEmpty() && !playing) {
                Icon(Icons.Default.PlayArrow, null)
                Text(" Play")
            }
            OutlinedButton(onClick = onStop, enabled = playing) {
                Icon(Icons.Default.Stop, null)
                Text(" Stop")
            }
            Text(if (playing) "EN MARCHA" else "PARADO", color = if (playing) Color(0xFF45E08A) else Grey, fontSize = 10.sp)
        }
        Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(14.dp)) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 7.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(time(position), fontWeight = FontWeight.Bold)
                    Spacer(Modifier.weight(1f))
                    Text(time(duration), color = Grey)
                }
                Slider(
                    value = if (duration > 0) position.toFloat().coerceIn(0f, duration.toFloat()) else 0f,
                    onValueChange = { onSeek(it.toLong()) },
                    valueRange = 0f..duration.coerceAtLeast(1L).toFloat(),
                    enabled = duration > 0
                )
                Text("Barra de reproducción · arrastra para elegir la posición", color = Grey, fontSize = 10.sp)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("PISTAS", color = Grey, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            TextButton(onClick = onImportMidi) {
                Icon(Icons.Default.Piano, null)
                Text("Importar MIDI")
            }
            TextButton(onClick = onChooseSoundFont) {
                Icon(Icons.Default.LibraryMusic, null)
                Text(if (hasSoundFont) "SF2 ✓" else "Elegir SF2")
            }
        }
        if (tracks.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Default.AudioFile, null, tint = Grey, modifier = Modifier.size(48.dp))
                    Text("Sesión vacía", fontWeight = FontWeight.Bold)
                    Text("Importa audio o MIDI para comenzar.", color = Grey, fontSize = 12.sp)
                }
            }
        } else {
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(tracks, key = { it.uri.toString() }) { track ->
                    val key = track.uri.toString()
                    val m = mix[key] ?: Mix()
                    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(13.dp)) {
                        Column(Modifier.fillMaxWidth().padding(10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(if (track.midi) Icons.Default.Piano else Icons.Default.GraphicEq, null, tint = Purple)
                                Spacer(Modifier.width(8.dp))
                                Text(track.name, Modifier.weight(1f), maxLines = 1, fontWeight = FontWeight.SemiBold)
                                IconButton(onClick = { mix[key] = m.copy(muted = !m.muted); onMixChanged() }) {
                                    Icon(if (m.muted) Icons.Default.VolumeOff else Icons.Default.VolumeUp, null, tint = if (m.muted) Purple else Grey)
                                }
                                TextButton(onClick = { mix[key] = m.copy(solo = !m.solo); onMixChanged() }) {
                                    Text(if (m.solo) "SOLO" else "Solo", color = if (m.solo) Purple else Grey)
                                }
                                IconButton(onClick = { onRemove(track); mix.remove(key); onMixChanged() }) {
                                    Icon(Icons.Default.DeleteOutline, null, tint = Grey)
                                }
                            }
                            if (track.midi) {
                                Text("Pista MIDI · reproducción mediante el sintetizador de Android", color = Grey, fontSize = 10.sp)
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Vol", color = Grey, fontSize = 11.sp)
                                Slider(value = m.volume, onValueChange = { mix[key] = m.copy(volume = it); onMixChanged() }, modifier = Modifier.weight(1f))
                                Text("${(m.volume * 100).toInt()}%", color = Grey, fontSize = 10.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

private data class MidiEvent(val tick: Long, val bytes: ByteArray, val order: Int)

private data class ParsedMidiTrack(
    val sourceIndex: Int,
    val name: String?,
    val events: MutableList<MidiEvent>,
    val hasChannelEvents: Boolean
)

/**
 * Splits a Standard MIDI File by its original MTrk chunks, not by MIDI channel.
 * This is important because separate musical tracks are allowed to share a channel.
 * Track names are read across the complete source track before output is written,
 * so a name meta-event appearing after the first notes is still retained.
 */
private fun mergeMidiFiles(files: List<File>, output: File): File {
    require(files.isNotEmpty()) { "No hay pistas MIDI para reproducir." }
    val chunks = mutableListOf<ByteArray>()
    var division = 480
    files.forEach { file ->
        val bytes = file.readBytes()
        require(bytes.size >= 14 && String(bytes, 0, 4, Charsets.US_ASCII) == "MThd") { "MIDI no válido: ${file.name}" }
        val headerLength = ((bytes[4].toInt() and 255) shl 24) or ((bytes[5].toInt() and 255) shl 16) or ((bytes[6].toInt() and 255) shl 8) or (bytes[7].toInt() and 255)
        require(headerLength >= 6 && bytes.size >= 8 + headerLength + 8) { "Cabecera MIDI truncada." }
        division = ((bytes[12].toInt() and 255) shl 8) or (bytes[13].toInt() and 255)
        var pos = 8 + headerLength
        while (pos + 8 <= bytes.size) {
            val tag = String(bytes, pos, 4, Charsets.US_ASCII)
            val len = ((bytes[pos+4].toInt() and 255) shl 24) or ((bytes[pos+5].toInt() and 255) shl 16) or ((bytes[pos+6].toInt() and 255) shl 8) or (bytes[pos+7].toInt() and 255)
            require(tag == "MTrk" && len >= 0 && pos.toLong() + 8L + len <= bytes.size.toLong()) { "Bloque de pista MIDI dañado." }
            chunks.add(bytes.copyOfRange(pos, pos + 8 + len))
            pos += 8 + len
        }
    }
    require(chunks.isNotEmpty() && chunks.size <= 65535) { "El MIDI no contiene pistas reproducibles." }
    val out = ByteArrayOutputStream()
    out.write("MThd".toByteArray(Charsets.US_ASCII)); out.write(int32(6))
    out.write(byteArrayOf(0, 1, (chunks.size shr 8).toByte(), chunks.size.toByte(), (division shr 8).toByte(), division.toByte()))
    chunks.forEach { out.write(it) }
    output.parentFile?.mkdirs(); output.writeBytes(out.toByteArray())
    return output
}

private fun splitMidiByOriginalTrack(data: ByteArray, folder: File): List<Pair<String, File>> {
    var p = 0

    fun u8(): Int {
        require(p < data.size) { "Archivo MIDI truncado." }
        return data[p++].toInt() and 0xFF
    }

    fun u32(): Int {
        return (u8() shl 24) or (u8() shl 16) or (u8() shl 8) or u8()
    }

    fun vlq(): Long {
        var value = 0L
        var count = 0
        var byte: Int
        do {
            byte = u8()
            value = (value shl 7) or (byte and 0x7F).toLong()
            count++
            require(count <= 4) { "Valor MIDI no válido." }
        } while ((byte and 0x80) != 0)
        return value
    }

    require(data.size >= 14 && String(data, 0, 4, Charsets.US_ASCII) == "MThd") {
        "El archivo elegido no contiene una cabecera MIDI válida."
    }

    p = 4
    val headerLength = u32()
    require(headerLength >= 6 && p + headerLength <= data.size) {
        "La cabecera MIDI está dañada."
    }

    val format = (u8() shl 8) or u8()
    require(format == 0 || format == 1 || format == 2) { "Formato MIDI no compatible." }
    val trackCount = (u8() shl 8) or u8()
    val division = (u8() shl 8) or u8()
    require(division != 0) { "La resolución temporal del MIDI no es válida." }
    p = 8 + headerLength

    val parsedTracks = mutableListOf<ParsedMidiTrack>()
    val globalEvents = mutableListOf<MidiEvent>()
    var eventOrder = 0

    repeat(trackCount) { sourceTrackIndex ->
        require(p + 8 <= data.size) { "Falta una pista MIDI o está truncada." }
        require(String(data, p, 4, Charsets.US_ASCII) == "MTrk") {
            "La estructura de la pista MIDI ${sourceTrackIndex + 1} no es válida."
        }
        p += 4

        val chunkLength = u32()
        require(chunkLength >= 0 && p.toLong() + chunkLength <= data.size.toLong()) {
            "La pista MIDI ${sourceTrackIndex + 1} está truncada."
        }
        val end = p + chunkLength

        var tick = 0L
        var runningStatus = 0
        var trackName: String? = null
        var hasChannelEvents = false
        val trackEvents = mutableListOf<MidiEvent>()

        while (p < end) {
            tick += vlq()
            require(p < end) { "Evento MIDI incompleto." }

            var status = u8()
            if (status < 0x80) {
                require(runningStatus in 0x80..0xEF) {
                    "Estado MIDI continuo no válido en la pista ${sourceTrackIndex + 1}."
                }
                p--
                status = runningStatus
            } else if (status in 0x80..0xEF) {
                runningStatus = status
            } else if (status < 0xF8) {
                runningStatus = 0
            }

            when {
                status == 0xFF -> {
                    val type = u8()
                    val length = vlq().toInt()
                    require(length >= 0 && p + length <= end) { "Evento de metadatos MIDI truncado." }
                    val payload = data.copyOfRange(p, p + length)
                    p += length

                    when (type) {
                        0x03 -> {
                            val decoded = runCatching {
                                String(payload, Charsets.UTF_8).trim('\u0000', ' ', '\t', '\r', '\n')
                            }.getOrNull()
                            if (!decoded.isNullOrBlank()) trackName = decoded
                        }
                        0x2F -> {
                            // End-of-track is regenerated for each output file.
                        }
                        0x51, 0x58, 0x59 -> {
                            val encoded = byteArrayOf(0xFF.toByte(), type.toByte()) +
                                encodeVlq(length.toLong()) + payload
                            globalEvents.add(MidiEvent(tick, encoded, eventOrder++))
                        }
                        else -> {
                            val encoded = byteArrayOf(0xFF.toByte(), type.toByte()) +
                                encodeVlq(length.toLong()) + payload
                            trackEvents.add(MidiEvent(tick, encoded, eventOrder++))
                        }
                    }
                }

                status == 0xF0 || status == 0xF7 -> {
                    val length = vlq().toInt()
                    require(length >= 0 && p + length <= end) { "Evento SysEx MIDI truncado." }
                    val payload = data.copyOfRange(p, p + length)
                    p += length
                    val encoded = byteArrayOf(status.toByte()) + encodeVlq(length.toLong()) + payload
                    trackEvents.add(MidiEvent(tick, encoded, eventOrder++))
                }

                status in 0x80..0xEF -> {
                    val command = status and 0xF0
                    val dataLength = if (command == 0xC0 || command == 0xD0) 1 else 2
                    require(p + dataLength <= end) { "Evento de nota o instrumento MIDI truncado." }
                    val payload = ByteArray(dataLength) { u8().toByte() }
                    trackEvents.add(
                        MidiEvent(tick, byteArrayOf(status.toByte()) + payload, eventOrder++)
                    )
                    hasChannelEvents = true
                }

                else -> {
                    throw IllegalArgumentException(
                        "Se ha encontrado un evento MIDI no compatible en la pista ${sourceTrackIndex + 1}."
                    )
                }
            }
        }

        require(p == end) { "La pista MIDI ${sourceTrackIndex + 1} tiene una longitud incorrecta." }
        parsedTracks.add(
            ParsedMidiTrack(sourceTrackIndex, trackName, trackEvents, hasChannelEvents)
        )
    }

    val result = mutableListOf<Pair<String, File>>()

    parsedTracks.filter { it.hasChannelEvents }.forEach { sourceTrack ->
        val displayName = sourceTrack.name
            ?.takeIf { it.isNotBlank() }
            ?: "Pista MIDI ${sourceTrack.sourceIndex + 1}"

        val nameBytes = displayName.toByteArray(Charsets.UTF_8)
        val nameEvent = byteArrayOf(0xFF.toByte(), 0x03) +
            encodeVlq(nameBytes.size.toLong()) + nameBytes

        val allEvents = (globalEvents +
            sourceTrack.events +
            MidiEvent(0L, nameEvent, -1))
            .sortedWith(compareBy<MidiEvent> { it.tick }.thenBy { it.order })
            .toMutableList()

        val endTick = (allEvents.maxOfOrNull { it.tick } ?: 0L) + 1L
        allEvents.add(
            MidiEvent(endTick, byteArrayOf(0xFF.toByte(), 0x2F, 0x00), Int.MAX_VALUE)
        )

        val trackOutput = ByteArrayOutputStream()
        var previousTick = 0L
        allEvents.forEach { event ->
            trackOutput.write(encodeVlq((event.tick - previousTick).coerceAtLeast(0L)))
            trackOutput.write(event.bytes)
            previousTick = event.tick
        }

        val body = trackOutput.toByteArray()
        val output = ByteArrayOutputStream()
        output.write("MThd".toByteArray(Charsets.US_ASCII))
        output.write(int32(6))
        output.write(byteArrayOf(
            0, 0, // Format 0: one output track
            0, 1, // One MTrk chunk
            (division shr 8).toByte(), division.toByte()
        ))
        output.write("MTrk".toByteArray(Charsets.US_ASCII))
        output.write(int32(body.size))
        output.write(body)

        val safeIndex = sourceTrack.sourceIndex + 1
        val file = File(folder, "midi_track_${safeIndex}_${System.nanoTime()}.mid")
        file.writeBytes(output.toByteArray())
        result.add(displayName to file)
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
    (v ushr 24).toByte(), (v ushr 16).toByte(), (v ushr 8).toByte(), v.toByte()
)

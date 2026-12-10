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

private val Background = Color(0xFF090B12)
private val SurfaceDark = Color(0xFF151925)
private val Accent = Color(0xFF9B6CFF)
private val Muted = Color(0xFF9AA3B5)

private data class AudioTrack(val name: String, val uri: Uri)

class MainActivity : ComponentActivity() {
    private var mediaPlayer: MediaPlayer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            DarkMatterApp(
                onPlay = { uri ->
                    runCatching {
                        mediaPlayer?.release()
                        mediaPlayer = MediaPlayer().apply {
                            setDataSource(this@MainActivity, uri)
                            prepare()
                            start()
                        }
                    }
                },
                onStop = {
                    mediaPlayer?.let {
                        runCatching { if (it.isPlaying) it.stop() }
                        it.release()
                    }
                    mediaPlayer = null
                }
            )
        }
    }

    override fun onDestroy() {
        mediaPlayer?.release()
        mediaPlayer = null
        super.onDestroy()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DarkMatterApp(onPlay: (Uri) -> Unit, onStop: () -> Unit) {
    var selectedPage by remember { mutableStateOf("Inicio") }
    var projectName by remember { mutableStateOf("Mi primer proyecto") }
    var showProjectDialog by remember { mutableStateOf(false) }
    var projectDraft by remember { mutableStateOf("") }
    val tracks = remember { mutableStateListOf<AudioTrack>() }

    val audioPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { selectedUris ->
        selectedUris.forEach { uri ->
            runCatching {
                // Conserva el permiso de lectura para poder volver a abrir el documento.
                // Si el proveedor no permite persistirlo, el archivo seguirá disponible en esta sesión.
                tracks.add(
                    AudioTrack(
                        name = uri.lastPathSegment?.substringAfterLast('/') ?: "Audio importado",
                        uri = uri
                    )
                )
            }
        }
        if (selectedUris.isNotEmpty()) selectedPage = "Editor"
    }

    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Accent,
            background = Background,
            surface = SurfaceDark,
            onBackground = Color.White,
            onSurface = Color.White
        )
    ) {
        Scaffold(
            containerColor = Background,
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
                                color = Muted,
                                fontSize = 10.sp,
                                letterSpacing = 2.sp
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Background,
                        titleContentColor = Color.White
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
                    modifier = Modifier.padding(innerPadding),
                    projectName = projectName,
                    trackCount = tracks.size,
                    onNewProject = {
                        projectDraft = ""
                        showProjectDialog = true
                    },
                    onImport = { audioPicker.launch(arrayOf("audio/*")) },
                    onOpenEditor = { selectedPage = "Editor" }
                )

                "Editor" -> EditorPage(
                    modifier = Modifier.padding(innerPadding),
                    projectName = projectName,
                    tracks = tracks,
                    onImport = { audioPicker.launch(arrayOf("audio/*")) },
                    onPlay = onPlay,
                    onStop = onStop
                )

                "IA" -> AiPage(Modifier.padding(innerPadding))
                else -> LibraryPage(
                    modifier = Modifier.padding(innerPadding),
                    projectName = projectName,
                    trackCount = tracks.size
                )
            }
        }

        if (showProjectDialog) {
            AlertDialog(
                onDismissRequest = { showProjectDialog = false },
                title = { Text("Nuevo proyecto") },
                text = {
                    OutlinedTextField(
                        value = projectDraft,
                        onValueChange = { projectDraft = it },
                        label = { Text("Nombre del proyecto") },
                        singleLine = true
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        if (projectDraft.isNotBlank()) projectName = projectDraft.trim()
                        showProjectDialog = false
                        selectedPage = "Editor"
                    }) { Text("Crear") }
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
    modifier: Modifier,
    projectName: String,
    trackCount: Int,
    onNewProject: () -> Unit,
    onImport: () -> Unit,
    onOpenEditor: () -> Unit
) {
    LazyColumn(
        modifier = modifier.fillMaxSize().padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Text(
                "CREA SIN LÍMITES CREATIVOS",
                color = Accent,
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
            Text("Un estudio musical en tu bolsillo.", color = Muted)
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ActionCard(
                    "Nuevo proyecto", "Empieza desde cero", Icons.Default.Add,
                    Modifier.weight(1f), onNewProject
                )
                ActionCard(
                    "Importar audio", "Añade tus archivos", Icons.Default.UploadFile,
                    Modifier.weight(1f), onImport
                )
            }
        }
        item {
            SectionHeading("CONTINUAR")
            Card(
                modifier = Modifier.fillMaxWidth().clickable(onClick = onOpenEditor),
                colors = CardDefaults.cardColors(containerColor = SurfaceDark),
                shape = RoundedCornerShape(18.dp)
            ) {
                Row(
                    Modifier.padding(18.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Default.GraphicEq,
                        contentDescription = null,
                        tint = Accent,
                        modifier = Modifier.size(36.dp)
                    )
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(projectName, fontWeight = FontWeight.Bold)
                        Text(
                            "$trackCount archivos importados · Editor multipista",
                            color = Muted,
                            fontSize = 12.sp
                        )
                    }
                    Icon(Icons.Default.ChevronRight, contentDescription = null, tint = Muted)
                }
            }
        }
        item {
            SectionHeading("HERRAMIENTAS DEL ESTUDIO")
            FeatureRow(
                Icons.Default.AutoAwesome,
                "Generación musical IA",
                "Canciones, voces, instrumentales, extensión y remix"
            )
            FeatureRow(
                Icons.Default.GraphicEq,
                "Separación de instrumentos",
                "Voz, batería, bajo, guitarras, teclados y más"
            )
            FeatureRow(
                Icons.Default.Piano,
                "MIDI con sonido de referencia",
                "Adapta grabaciones musicales a las notas MIDI"
            )
            FeatureRow(
                Icons.Default.Tune,
                "Mezcla y exportación",
                "WAV, MP3 y pistas independientes"
            )
        }
    }
}

@Composable
private fun ActionCard(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    modifier: Modifier,
    onClick: () -> Unit
) {
    Card(
        modifier = modifier.clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        shape = RoundedCornerShape(18.dp)
    ) {
        Column(
            Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(icon, contentDescription = null, tint = Accent, modifier = Modifier.size(28.dp))
            Text(title, fontWeight = FontWeight.Bold)
            Text(subtitle, color = Muted, fontSize = 11.sp)
        }
    }
}

@Composable
private fun SectionHeading(text: String) {
    Text(
        text,
        color = Muted,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 1.5.sp,
        modifier = Modifier.padding(bottom = 9.dp)
    )
}

@Composable
private fun FeatureRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    detail: String
) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(color = Accent.copy(alpha = 0.15f), shape = RoundedCornerShape(12.dp)) {
            Icon(
                icon,
                contentDescription = null,
                tint = Accent,
                modifier = Modifier.padding(11.dp).size(22.dp)
            )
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
    modifier: Modifier,
    projectName: String,
    tracks: List<AudioTrack>,
    onImport: () -> Unit,
    onPlay: (Uri) -> Unit,
    onStop: () -> Unit
) {
    Column(
        modifier = modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("EDITOR MULTIPISTA", color = Accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Text(projectName, fontSize = 23.sp, fontWeight = FontWeight.Bold)
            }
            FilledTonalButton(onClick = onImport) {
                Icon(Icons.Default.Add, contentDescription = null)
                Text(" Importar")
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(
                onClick = { tracks.firstOrNull()?.let { onPlay(it.uri) } },
                enabled = tracks.isNotEmpty()
            ) {
                Icon(Icons.Default.PlayArrow, contentDescription = null)
                Text(" Reproducir")
            }
            OutlinedButton(onClick = onStop) {
                Icon(Icons.Default.Stop, contentDescription = null)
                Text(" Parar")
            }
        }

        Text(
            "ARCHIVOS DE AUDIO · ${tracks.size}",
            color = Muted,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold
        )

        if (tracks.isEmpty()) {
            Box(
                Modifier.fillMaxWidth().weight(1f),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        Icons.Default.AudioFile,
                        contentDescription = null,
                        tint = Muted,
                        modifier = Modifier.size(52.dp)
                    )
                    Text("Tu sesión está vacía", fontWeight = FontWeight.Bold)
                    Text("Importa audio para empezar.", color = Muted, fontSize = 12.sp)
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = onImport) { Text("Importar archivos de audio") }
                }
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                items(tracks) { track ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.GraphicEq, contentDescription = null, tint = Accent)
                            Spacer(Modifier.width(10.dp))
                            Text(track.name, Modifier.weight(1f), maxLines = 2)
                            IconButton(onClick = { onPlay(track.uri) }) {
                                Icon(Icons.Default.PlayArrow, contentDescription = "Reproducir")
                            }
                        }
                    }
                }
            }
        }

        Text(
            "Base inicial: importar y reproducir audio. La edición multipista avanzada y la exportación se implementarán en las siguientes fases.",
            color = Muted,
            fontSize = 11.sp
        )
    }
}

@Composable
private fun AiPage(modifier: Modifier) {
    Column(
        modifier.fillMaxSize().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("ESTUDIO IA", color = Accent, fontWeight = FontWeight.Bold, fontSize = 11.sp)
        Text("Dale forma a tus ideas", fontSize = 27.sp, fontWeight = FontWeight.Black)
        Text(
            "La generación se conectará a servicios remotos para procesar proyectos largos sin bloquear el móvil.",
            color = Muted
        )
        listOf(
            "Crear canción completa",
            "Generar instrumental o voz",
            "Ampliar una canción",
            "Remix y transformación",
            "Separar instrumentos (stems)",
            "Convertir MIDI con grabación de referencia"
        ).forEach { feature ->
            Card(
                colors = CardDefaults.cardColors(containerColor = SurfaceDark),
                shape = RoundedCornerShape(14.dp)
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = Accent)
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
    Column(
        modifier.fillMaxSize().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("BIBLIOTECA", color = Accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        Text("Tus proyectos", fontSize = 27.sp, fontWeight = FontWeight.Black)
        Card(
            colors = CardDefaults.cardColors(containerColor = SurfaceDark),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                Text(projectName, fontWeight = FontWeight.Bold)
                Text("$trackCount archivos en la sesión actual", color = Muted, fontSize = 12.sp)
            }
        }
        Text(
            "El guardado persistente de proyectos y la biblioteca local quedan para la siguiente fase.",
            color = Muted,
            fontSize = 12.sp
        )
    }
}

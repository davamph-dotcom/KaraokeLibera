package com.davide.karaokelibera.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.davide.karaokelibera.AppState
import com.davide.karaokelibera.core.LiveEngine
import com.davide.karaokelibera.core.PhoneBrowse
import com.davide.karaokelibera.core.PhoneMusic
import com.davide.karaokelibera.core.PhoneMusicLogic
import com.davide.karaokelibera.core.PhoneSort
import com.davide.karaokelibera.core.PlaybackController
import com.davide.karaokelibera.core.Song
import com.davide.karaokelibera.core.Store
import com.davide.karaokelibera.core.VideoEngine
import com.davide.karaokelibera.core.mediaSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Scheda "Telefono": tutti i brani già presenti sul telefono
 * (MediaStore audio + video musicali), senza copia dei file.
 * Tap = parte subito con tonalità/tempo realtime; la lista filtrata
 * diventa la coda Successivo/Precedente. In Live si cambia brano
 * senza uscire, e semitoni/tempo si applicano in ascolto.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PhoneMusicScreen(
    ui: UiState,
    message: (String) -> Unit,
    selectAndPlay: (Song, List<String>?, String) -> Unit,
    prefs: Prefs,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val tracks by PhoneMusic.tracks.collectAsState()
    val scanning by PhoneMusic.scanning.collectAsState()
    val lastScan by PhoneMusic.lastScan.collectAsState()
    val globalSemi by PhoneMusic.globalSemitones.collectAsState()
    val globalTempo by PhoneMusic.globalTempo.collectAsState()
    val engine by LiveEngine.state.collectAsState()
    val video by VideoEngine.state.collectAsState()

    var search by remember { mutableStateOf("") }
    var sortBy by remember { mutableStateOf(PhoneSort.RECENTI) }
    var browse by remember { mutableStateOf(PhoneBrowse.BRANI) }
    var onlyAudio by remember { mutableStateOf(false) }
    var onlyVideo by remember { mutableStateOf(false) }
    var excludeShort by remember {
        mutableStateOf(prefs.excludeShortRecordings)
    }
    var groupField by remember { mutableStateOf<PhoneBrowse?>(null) }
    var groupValue by remember { mutableStateOf<String?>(null) }
    var permissionTick by remember { mutableStateOf(0) }

    val audioGranted = remember(permissionTick, lastScan) {
        PhoneMusic.hasAudioPermission(ctx)
    }
    val videoGranted = remember(permissionTick, lastScan) {
        PhoneMusic.hasVideoPermission(ctx)
    }

    fun rescan() {
        scope.launch {
            val result = withContext(Dispatchers.IO) { PhoneMusic.scan(ctx) }
            permissionTick++
            when {
                result.error != null -> {
                    ui.lastError = result.error
                    message(result.error)
                }
                result.total == 0 && (result.audioGranted ||
                    result.videoGranted) ->
                    message("Nessun brano trovato sul telefono: i file " +
                        "offline delle app di streaming (DRM) non sono " +
                        "accessibili, servono file veri in Music/Download")
                else -> message("Telefono: ${result.total} brani " +
                    "(${result.audio} audio, ${result.video} video), " +
                    "nessuna copia")
            }
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        permissionTick++
        AppState.addLog("Musica telefono permessi: " +
            grants.entries.joinToString { "${it.key.substringAfterLast('.')}=${it.value}" })
        if (grants.values.any { it }) rescan()
        else message("Permesso negato: senza, KaraokeLibera non può " +
            "vedere i brani del telefono. Puoi riprovare quando vuoi.")
    }

    LaunchedEffect(Unit) {
        PhoneMusic.init(ctx)
        if (PhoneMusic.hasAnyPermission(ctx) && tracks.isEmpty()) rescan()
    }

    fun applyToCurrentIfNeeded(updated: Song?) {
        val current = updated ?: return
        ui.selectedSong = current
        if (engine.playing && engine.songId == current.id) {
            LiveEngine.setPitchTempo(current, current.mediaSource(), null,
                current.semitones, current.tempoPercent)
        }
        if (current.isVideo && video.playing && video.songId == current.id)
            VideoEngine.setSpeed(current.tempoPercent / 100f)
    }

    val baseFiltered = remember(tracks, search, onlyAudio, onlyVideo,
        excludeShort) {
        PhoneMusicLogic.filter(tracks, search, onlyAudio, onlyVideo,
            excludeShort, null, null)
    }
    val filtered = remember(baseFiltered, groupField, groupValue, sortBy) {
        PhoneMusicLogic.sort(
            PhoneMusicLogic.filter(baseFiltered, "", false, false, false,
                groupField, groupValue),
            sortBy)
    }
    val groups = remember(baseFiltered, browse) {
        if (browse == PhoneBrowse.BRANI) emptyList()
        else PhoneMusicLogic.groups(baseFiltered, browse)
    }
    val currentPhone = tracks.firstOrNull {
        it.id == ui.selectedId && (engine.playing || video.playing)
    }
    val isPlaying = (engine.playing && !engine.paused) ||
        (video.playing && !video.paused && !engine.playing)

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            GlassCard {
                Text("Musica sul telefono",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold)
                Text("Tutti i brani già presenti sul telefono, audio e " +
                    "video musicali, senza importarli e senza copiarli: " +
                    "tocca un brano e parte subito, con cambio tonalità " +
                    "e velocità in tempo reale anche mentre suona. " +
                    "In Live cambi brano senza uscire dalla schermata.",
                    style = MaterialTheme.typography.bodyMedium)
                Text("Limite onesto: i brani offline dentro Amazon " +
                    "Music/Spotify/YouTube Music sono protetti (DRM) e " +
                    "non sono file accessibili: qui compaiono i file veri " +
                    "sul telefono (Music, Download, cartelle tue).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    "Permessi: audio ${if (audioGranted) "sì" else "no"} · " +
                        "video ${if (videoGranted) "sì" else "no"}" +
                        (lastScan?.let {
                            " · ultima scansione ${it.total} brani " +
                                "(${it.audio} audio, ${it.video} video)"
                        } ?: ""),
                    style = MaterialTheme.typography.bodyMedium)
                if (scanning) LinearProgressIndicator(
                    Modifier.fillMaxWidth())
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!audioGranted || !videoGranted) Button(onClick = {
                        permissionLauncher.launch(
                            PhoneMusic.permissionsToRequest())
                    }) {
                        Text("Consenti accesso alla musica",
                            maxLines = 1, softWrap = false)
                    }
                    OutlinedButton(onClick = { rescan() },
                        enabled = !scanning &&
                            (audioGranted || videoGranted)) {
                        Icon(Icons.Filled.Refresh, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text(if (scanning) "Scansiono…" else "Aggiorna scansione",
                            maxLines = 1, softWrap = false)
                    }
                    OutlinedButton(onClick = { ui.tab = Tab.LIVE }) {
                        Text("Apri Live", maxLines = 1, softWrap = false)
                    }
                }
            }
        }

        if (currentPhone != null) item {
            GlassCard {
                Text("In riproduzione dal telefono",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CoverThumb(currentPhone, 52)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(currentPhone.title,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Bold)
                        Text(listOfNotNull(
                            currentPhone.artist.takeIf { it.isNotBlank() },
                            "${if (currentPhone.semitones > 0) "+" else ""}" +
                                "${currentPhone.semitones} st",
                            "${currentPhone.tempoPercent}%",
                            if (ui.phoneQueueIds.isNotEmpty())
                                "coda ${ui.phoneQueueIndex + 1}/" +
                                    ui.phoneQueueIds.size else null,
                        ).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme
                                .onSurfaceVariant)
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        if (!PlaybackController.let {
                                ui.phoneQueueIds.isNotEmpty() })
                            message("Coda vuota")
                        else if (ui.phoneQueueIndex > 0) {
                            val prev = PhoneMusic.songById(
                                ui.phoneQueueIds[ui.phoneQueueIndex - 1])
                            if (prev != null) selectAndPlay(prev,
                                ui.phoneQueueIds.toList(), ui.currentSinger)
                        } else message("Sei al primo brano della coda")
                    }) {
                        Icon(Icons.Filled.SkipPrevious,
                            contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("Precedente", maxLines = 1, softWrap = false)
                    }
                    Button(onClick = {
                        if (isPlaying) PlaybackController.pause()
                        else PlaybackController.resume()
                    }) {
                        Icon(if (isPlaying) Icons.Filled.Pause
                            else Icons.Filled.PlayArrow,
                            contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text(if (isPlaying) "Pausa" else "Play",
                            maxLines = 1, softWrap = false)
                    }
                    OutlinedButton(onClick = {
                        val next = ui.phoneQueueIds
                            .getOrNull(ui.phoneQueueIndex + 1)
                            ?.let { PhoneMusic.songById(it) }
                        if (next != null) selectAndPlay(next,
                            ui.phoneQueueIds.toList(), ui.currentSinger)
                        else message("Nessun successivo in coda")
                    }) {
                        Icon(Icons.Filled.SkipNext, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("Successivo", maxLines = 1, softWrap = false)
                    }
                    OutlinedButton(onClick = { ui.tab = Tab.LIVE }) {
                        Text("Live: tonalità/tempo", maxLines = 1,
                            softWrap = false)
                    }
                }
            }
        }

        item {
            GlassCard {
                Text("Preferenze globali",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold)
                Text("Tonalità/tempo di partenza per tutti i brani del " +
                    "telefono. Se regoli un singolo brano in Live, quello " +
                    "ricorda le sue preferenze e le globali non lo toccano.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Stepper("Semitoni globali",
                    (if (globalSemi > 0) "+" else "") + globalSemi,
                    onMinus = {
                        PhoneMusic.setGlobal(globalSemi - 1, globalTempo)
                        val cur = PhoneMusic.songById(ui.selectedId)
                        if (cur != null && !PhoneMusic.hasCustomPrefs(cur.id))
                            applyToCurrentIfNeeded(cur)
                    },
                    onPlus = {
                        PhoneMusic.setGlobal(globalSemi + 1, globalTempo)
                        val cur = PhoneMusic.songById(ui.selectedId)
                        if (cur != null && !PhoneMusic.hasCustomPrefs(cur.id))
                            applyToCurrentIfNeeded(cur)
                    },
                    onReset = {
                        PhoneMusic.setGlobal(0, globalTempo)
                        val cur = PhoneMusic.songById(ui.selectedId)
                        if (cur != null && !PhoneMusic.hasCustomPrefs(cur.id))
                            applyToCurrentIfNeeded(cur)
                    })
                Stepper("Tempo globale", "$globalTempo%",
                    onMinus = {
                        PhoneMusic.setGlobal(globalSemi, globalTempo - 5)
                        val cur = PhoneMusic.songById(ui.selectedId)
                        if (cur != null && !PhoneMusic.hasCustomPrefs(cur.id))
                            applyToCurrentIfNeeded(cur)
                    },
                    onPlus = {
                        PhoneMusic.setGlobal(globalSemi, globalTempo + 5)
                        val cur = PhoneMusic.songById(ui.selectedId)
                        if (cur != null && !PhoneMusic.hasCustomPrefs(cur.id))
                            applyToCurrentIfNeeded(cur)
                    },
                    onReset = {
                        PhoneMusic.setGlobal(globalSemi, 100)
                        val cur = PhoneMusic.songById(ui.selectedId)
                        if (cur != null && !PhoneMusic.hasCustomPrefs(cur.id))
                            applyToCurrentIfNeeded(cur)
                    })
                OutlinedButton(onClick = {
                    PhoneMusic.setGlobal(0, 100)
                    val cur = PhoneMusic.songById(ui.selectedId)
                    if (cur != null && !PhoneMusic.hasCustomPrefs(cur.id))
                        applyToCurrentIfNeeded(cur)
                    message("Preferenze globali azzerate")
                }) {
                    Icon(Icons.Filled.Refresh, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Reset globali", maxLines = 1, softWrap = false)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Escludi registrazioni brevi",
                            style = MaterialTheme.typography.bodyLarge)
                        Text("Note vocali e registrazioni sotto i 30 s " +
                            "(o non-musica brevi) fuori dalla lista.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme
                                .onSurfaceVariant)
                    }
                    Switch(checked = excludeShort, onCheckedChange = {
                        excludeShort = it
                        prefs.excludeShortRecordings = it
                    })
                }
            }
        }

        item {
            GlassCard {
                OutlinedTextField(value = search,
                    onValueChange = { search = it },
                    label = { Text("Cerca titolo, artista, album, cartella") },
                    leadingIcon = { Icon(Icons.Filled.Search,
                        contentDescription = null) },
                    modifier = Modifier.fillMaxWidth(), singleLine = true)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = !onlyAudio && !onlyVideo,
                        onClick = { onlyAudio = false; onlyVideo = false },
                        label = { Text("Tutti", maxLines = 1,
                            softWrap = false) })
                    FilterChip(selected = onlyAudio,
                        onClick = { onlyAudio = true; onlyVideo = false },
                        label = { Text("Solo audio", maxLines = 1,
                            softWrap = false) })
                    FilterChip(selected = onlyVideo,
                        onClick = { onlyVideo = true; onlyAudio = false },
                        label = { Text("Solo video", maxLines = 1,
                            softWrap = false) })
                    PhoneBrowse.entries.forEach { option ->
                        FilterChip(selected = browse == option,
                            onClick = { browse = option },
                            label = { Text(option.label, maxLines = 1,
                                softWrap = false) })
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PhoneSort.entries.forEach { option ->
                        FilterChip(selected = sortBy == option,
                            onClick = { sortBy = option },
                            label = { Text(option.label, maxLines = 1,
                                softWrap = false) })
                    }
                }
                if (groupField != null && groupValue != null) {
                    FlowRow(horizontalArrangement =
                        Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = true,
                            onClick = {
                                groupField = null; groupValue = null
                            },
                            label = { Text(
                                "${groupField!!.label}: $groupValue ✕",
                                maxLines = 1, softWrap = false) })
                    }
                }
                Text("${filtered.size} brani mostrati su ${tracks.size}" +
                    if (excludeShort) " (registrazioni brevi escluse)"
                    else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(value = ui.singerInput,
                    onValueChange = { ui.singerInput = it },
                    label = { Text("Nome cantante per la coda cantanti") },
                    modifier = Modifier.fillMaxWidth(), singleLine = true)
            }
        }

        if (tracks.isEmpty()) item {
            GlassCard {
                Text(when {
                    !audioGranted && !videoGranted ->
                        "Consenti l'accesso alla musica e qui compaiono " +
                            "tutti i brani del telefono, pronti da cantare " +
                            "con tonalità e velocità regolabili."
                    scanning -> "Scansione in corso…"
                    else -> "Nessun brano trovato. Se la musica è solo " +
                        "dentro Amazon Music/Spotify offline, è protetta " +
                        "(DRM) e non può comparire: servono file veri " +
                        "sul telefono."
                }, style = MaterialTheme.typography.bodyLarge)
            }
        } else if (browse != PhoneBrowse.BRANI) {
            if (groups.isEmpty()) item {
                GlassCard {
                    Text("Nessun gruppo per questi filtri.",
                        style = MaterialTheme.typography.bodyLarge)
                }
            }
            items(groups, key = { browse.name + ":" + it.first }) { group ->
                GlassCard {
                    Row(Modifier.fillMaxWidth().clickable {
                        groupField = browse
                        groupValue = group.first
                        browse = PhoneBrowse.BRANI
                    }, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(group.first,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold)
                            Text("${group.second} brani",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme
                                    .onSurfaceVariant)
                        }
                        Text("Apri ›", style =
                            MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        } else {
            if (filtered.isEmpty()) item {
                GlassCard {
                    Text("Nessun brano per questi filtri/ricerca.",
                        style = MaterialTheme.typography.bodyLarge)
                }
            }
            items(filtered, key = { it.id }) { song ->
                val custom = PhoneMusic.hasCustomPrefs(song.id)
                GlassCard {
                    Row(Modifier.fillMaxWidth().clickable {
                        selectAndPlay(song, filtered.map { it.id },
                            ui.singerInput.ifBlank { ui.currentSinger })
                    }, verticalAlignment = Alignment.CenterVertically) {
                        CoverThumb(song, 52)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(song.title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold)
                            Text(listOfNotNull(
                                song.artist.takeIf { it.isNotBlank() },
                                song.album.takeIf { it.isNotBlank() },
                                song.folder.takeIf { it.isNotBlank() },
                                fmtMs(song.durationMs),
                                if (song.isVideo) "video" else "audio",
                                if (song.sizeBytes > 0)
                                    "%.1f MB".format(
                                        song.sizeBytes / 1048576.0)
                                else null,
                                if (custom) "preferenze proprie" else null,
                                if (song.semitones != 0)
                                    "${if (song.semitones > 0) "+" else ""}" +
                                        "${song.semitones} st" else null,
                                if (song.tempoPercent != 100)
                                    "${song.tempoPercent}%" else null,
                            ).joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme
                                    .onSurfaceVariant)
                        }
                        if (song.id == ui.selectedId &&
                            (engine.playing || video.playing))
                            Text(if (isPlaying) "▶" else "⏸",
                                style = MaterialTheme.typography.titleLarge)
                    }
                    FlowRow(horizontalArrangement =
                        Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            selectAndPlay(song, filtered.map { it.id },
                                ui.singerInput.ifBlank { ui.currentSinger })
                        }) {
                            Icon(Icons.Filled.PlayArrow,
                                contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text("Play subito", maxLines = 1,
                                softWrap = false)
                        }
                        OutlinedButton(onClick = {
                            selectAndPlay(song, filtered.map { it.id },
                                ui.singerInput.ifBlank { ui.currentSinger })
                            ui.tab = Tab.LIVE
                        }) {
                            Text("Play in Live", maxLines = 1,
                                softWrap = false)
                        }
                        OutlinedButton(onClick = {
                            if (ui.phoneQueueIds.isEmpty() &&
                                ui.selectedId != null &&
                                ui.selectedId != song.id) {
                                ui.phoneQueueIds.add(ui.selectedId!!)
                                ui.phoneQueueIndex = 0
                            }
                            if (song.id !in ui.phoneQueueIds)
                                ui.phoneQueueIds.add(song.id)
                            message("In coda di riproduzione: ${song.title} " +
                                "(${ui.phoneQueueIds.size} brani)")
                        }) {
                            Icon(Icons.Filled.Add, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text("Coda", maxLines = 1, softWrap = false)
                        }
                        OutlinedButton(onClick = {
                            Store.enqueue(ui.singerInput, song)
                            message("In coda cantanti: " +
                                ui.singerInput.ifBlank { "Cantante" } +
                                " → ${song.title}")
                        }) {
                            Icon(Icons.AutoMirrored.Filled.QueueMusic,
                                contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text("Cantante", maxLines = 1, softWrap = false)
                        }
                        if (custom) OutlinedButton(onClick = {
                            val reset = PhoneMusic.resetTrack(song.id)
                            if (ui.selectedId == song.id)
                                applyToCurrentIfNeeded(reset)
                            message("Preferenze di \"${song.title}\" " +
                                "azzerate (globali)")
                        }) {
                            Icon(Icons.Filled.Refresh,
                                contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text("Reset", maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

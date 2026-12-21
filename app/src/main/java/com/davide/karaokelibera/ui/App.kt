package com.davide.karaokelibera.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.Settings
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.OndemandVideo
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.davide.karaokelibera.AppState
import com.davide.karaokelibera.IncomingShare
import com.davide.karaokelibera.IncomingYouTube
import com.davide.karaokelibera.core.LibraryLogic
import com.davide.karaokelibera.core.LiveEngine
import com.davide.karaokelibera.core.MetaHints
import com.davide.karaokelibera.core.SongSort
import com.davide.karaokelibera.core.MicEngine
import com.davide.karaokelibera.core.Outputs
import com.davide.karaokelibera.core.MediaSource
import com.davide.karaokelibera.core.PhoneMusic
import com.davide.karaokelibera.core.YtPhase
import com.davide.karaokelibera.core.YtResult
import com.davide.karaokelibera.core.YouTubeEngine
import com.davide.karaokelibera.core.YouTubeLogic
import com.davide.karaokelibera.core.YouTubeStore
import com.davide.karaokelibera.core.mediaSource
import com.davide.karaokelibera.core.PlaybackController
import com.davide.karaokelibera.core.PlaybackService
import com.davide.karaokelibera.core.VideoEngine
import com.davide.karaokelibera.core.QueueEntry
import com.davide.karaokelibera.core.QueueLogic
import com.davide.karaokelibera.core.ServerState
import com.davide.karaokelibera.core.Song
import com.davide.karaokelibera.core.Store
import com.davide.karaokelibera.core.mimeForFile
import com.davide.karaokelibera.core.soapPause
import com.davide.karaokelibera.core.soapPlay
import com.davide.karaokelibera.core.soapStop
import com.davide.karaokelibera.media.LrcLib
import com.davide.karaokelibera.media.LrcResult
import com.davide.karaokelibera.media.LyricLine
import com.davide.karaokelibera.media.parseLrc
import com.davide.karaokelibera.media.plainToLines
import com.davide.karaokelibera.ui.theme.AppPalette
import com.davide.karaokelibera.ui.theme.BackgroundStyle
import com.davide.karaokelibera.ui.theme.KaraokeLiberaTheme
import com.davide.karaokelibera.ui.theme.ThemeMode
import com.davide.karaokelibera.ui.theme.isDarkTheme
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("karaokelibera", Context.MODE_PRIVATE)
    var background: BackgroundStyle
        get() = runCatching { BackgroundStyle.valueOf(
            sp.getString("bg", BackgroundStyle.CERCHI.name)!!) }
            .getOrDefault(BackgroundStyle.CERCHI)
        set(v) = sp.edit().putString("bg", v.name).apply()
    var themeMode: ThemeMode
        get() = runCatching { ThemeMode.valueOf(
            sp.getString("theme", ThemeMode.SISTEMA.name)!!) }
            .getOrDefault(ThemeMode.SISTEMA)
        set(v) = sp.edit().putString("theme", v.name).apply()
    var palette: AppPalette
        get() = runCatching { AppPalette.valueOf(
            sp.getString("palette", AppPalette.DYNAMIC.name)!!) }
            .getOrDefault(AppPalette.DYNAMIC)
        set(v) = sp.edit().putString("palette", v.name).apply()
    var animated: Boolean
        get() = sp.getBoolean("animated", true)
        set(v) = sp.edit().putBoolean("animated", v).apply()
    var glass: Float
        get() = sp.getFloat("glass", 0.85f)
        set(v) = sp.edit().putFloat("glass", v).apply()
    var excludeShortRecordings: Boolean
        get() = sp.getBoolean("phone_exclude_short", true)
        set(v) = sp.edit().putBoolean("phone_exclude_short", v).apply()
}

/**
 * Categorie sorgenti (v1.3.0, ordine Davide): Telefono, Basi divise,
 * YouTube, Live, Coda; Uscite (TV/DLNA/QR) resta in fondo.
 */
enum class Tab(val label: String) {
    TELEFONO("Telefono"), BASI("Basi divise"), YOUTUBE("YouTube"),
    LIVE("Live"), CODA("Coda"), USCITE("Uscite")
}

/** Stato UI condiviso tra le schede. */
class UiState {
    var tab by mutableStateOf(Tab.LIVE)
    var selectedId by mutableStateOf<String?>(null)
    /** Brano selezionato anche se del telefono (non in Store.songs). */
    var selectedSong by mutableStateOf<Song?>(null)
    /** Coda di riproduzione Musica sul telefono (id phone:...). */
    val phoneQueueIds = mutableStateListOf<String>()
    var phoneQueueIndex by mutableStateOf(-1)
    var currentSinger by mutableStateOf("")
    var singerInput by mutableStateOf("")
    var lyricsText by mutableStateOf("")
    var lyricLines by mutableStateOf<List<LyricLine>>(emptyList())
    var busy by mutableStateOf<String?>(null)
    var lastError by mutableStateOf<String?>(null)
    val lrcResults = mutableStateListOf<LrcResult>()
    /** Ultimi risultati YouTube: cambio base immediato anche da Live. */
    val ytResults = mutableStateListOf<YtResult>()
    var ytQuery by mutableStateOf("")
    var ytKaraokeOnly by mutableStateOf(true)
}

fun fmtMs(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(s / 60, s % 60)
}

@Composable
fun KaraokeLiberaApp(incoming: IncomingShare?,
                     incomingYouTube: IncomingYouTube? = null) {
    val ctx = LocalContext.current
    val prefs = remember { Prefs(ctx) }
    var background by remember { mutableStateOf(prefs.background) }
    var themeMode by remember { mutableStateOf(prefs.themeMode) }
    var palette by remember { mutableStateOf(prefs.palette) }
    var animated by remember { mutableStateOf(prefs.animated) }
    var glass by remember { mutableStateOf(prefs.glass) }
    var showAppearance by remember { mutableStateOf(false) }
    var confirmExit by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val ui = remember { UiState() }
    val songs by Store.songs.collectAsState()
    val phoneTracks by PhoneMusic.tracks.collectAsState()
    val queue by Store.queue.collectAsState()
    val engine by LiveEngine.state.collectAsState()
    val videoEngine by VideoEngine.state.collectAsState()
    val micRunning by MicEngine.running.collectAsState()
    val serverRunning by Outputs.serverRunning.collectAsState()

    fun message(m: String) { scope.launch { snackbar.showSnackbar(m) } }
    fun selected(): Song? =
        PhoneMusic.songById(ui.selectedId)
            ?: YouTubeStore.songById(ui.selectedId)
            ?: ui.selectedSong?.takeIf { it.id == ui.selectedId }
            ?: Store.songById(ui.selectedId)

    fun refreshServerState() {
        val song = selected()
        val next = QueueLogic.next(queue)
        Outputs.currentState = ServerState(
            title = song?.title ?: "",
            artist = song?.artist ?: "",
            singer = ui.currentSinger,
            nextSinger = next?.singer ?: "",
            isVideo = song?.isVideo == true && !song.isPhoneTrack &&
                Outputs.preparedFile.value == null,
            lyricsLrc = ui.lyricsText,
            offsetMs = song?.lyricsOffsetMs ?: 0L,
            semitones = song?.semitones ?: 0,
            tempoPercent = song?.tempoPercent ?: 100,
            prepared = Outputs.preparedFile.value != null,
            stamp = System.nanoTime(),
        )
        Outputs.currentMedia = when {
            Outputs.preparedFile.value != null ->
                Outputs.preparedFile.value!! to "audio/wav"
            // Base YouTube: verso TV solo cache completa o file
            // trasposto preparato; mai lo stream parziale.
            song != null && song.isYouTubeTrack ->
                YouTubeEngine.completeCacheFile(ctx, song)?.let { f ->
                    f to if (f.extension == "webm") "audio/webm"
                        else "audio/mp4"
                }
            // Brano del telefono senza copia: verso TV va il file
            // trasposto preparato in Uscite, non l'URI MediaStore.
            song != null && !song.isPhoneTrack -> Store.fileOf(song) to
                mimeForFile(Store.fileOf(song), song.isVideo)
            else -> null
        }
    }

    fun loadLyrics(song: Song) {
        val f = Store.lyricsFile(song)
        ui.lyricsText = if (f.exists()) runCatching { f.readText() }.getOrDefault("") else ""
        ui.lyricLines = parseLrc(ui.lyricsText)
            .ifEmpty { plainToLines(ui.lyricsText) }
        ui.lrcResults.clear()
    }

    fun selectSong(song: Song, singer: String = ui.currentSinger) {
        ui.selectedId = song.id
        ui.selectedSong = song
        ui.currentSinger = singer
        LiveEngine.guideGain = song.guideGain
        Outputs.preparedFile.value = null
        Outputs.preparedLabel.value = null
        loadLyrics(song)
        refreshServerState()
        AppState.addLog("Selezionato \"${song.title}\" (${song.semitones} st, ${song.tempoPercent}%)")
    }

    // --- Riproduzione centrale: Live, Telefono, coda, cuffie ---
    var notifAsked by remember { mutableStateOf(false) }
    fun startServiceNow() {
        runCatching {
            ContextCompat.startForegroundService(
                ctx, Intent(ctx, PlaybackService::class.java))
        }.onFailure {
            AppState.addLog("Servizio riproduzione non avviato: ${it.message}")
        }
    }
    val notifPerm = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startServiceNow()
        else message("Senza permesso notifiche la riproduzione continua " +
            "con controlli da schermata di blocco e cuffie, ma senza " +
            "notifica: puoi concederlo dalle impostazioni Android")
    }
    fun startService() {
        if (android.os.Build.VERSION.SDK_INT >= 33 && !notifAsked &&
            ContextCompat.checkSelfPermission(ctx,
                Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED) {
            notifAsked = true
            notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        startServiceNow()
    }
    /**
     * Base YouTube: analisi + cache progressiva in background, poi
     * LiveEngine parte SENZA aspettare il download completo (buffering
     * dichiarato in Live/YouTube e in notifica). Cambio immediato:
     * un nuovo tap invalida la preparazione precedente.
     */
    fun playYouTube(song: Song, queueIds: List<String>? = null,
                    singer: String = ui.currentSinger,
                    startMs: Long = 0L, goLive: Boolean = false) {
        PlaybackController.stop()
        val generation = YouTubeEngine.nextGeneration()
        selectSong(song, singer)
        if (queueIds != null) {
            ui.phoneQueueIds.clear()
            ui.phoneQueueIds.addAll(queueIds)
            ui.phoneQueueIndex = queueIds.indexOf(song.id)
        }
        if (goLive) ui.tab = Tab.LIVE
        message("YouTube: preparo \"${song.title}\" (streaming progressivo)…")
        scope.launch {
            try {
                val (updated, source) = withContext(Dispatchers.IO) {
                    YouTubeEngine.prepare(ctx, song, generation)
                }
                if (!YouTubeEngine.isCurrent(generation)) return@launch
                selectSong(updated, singer)
                PlaybackController.playAudio(updated, source, null,
                    updated.semitones, updated.tempoPercent, startMs,
                    bufferingInitially = true)
                startService()
                refreshServerState()
                AppState.addLog("YouTube: riproduzione avviata " +
                    "\"${updated.title}\" da ${startMs}ms " +
                    "(${updated.semitones} st, ${updated.tempoPercent}%)")
            } catch (e: Exception) {
                if (!YouTubeEngine.isCurrent(generation)) return@launch
                val msg = e.message ?: "errore sconosciuto"
                YouTubeEngine.noteError(song.id, msg)
                ui.lastError = "YouTube: $msg"
                AppState.addLog("YouTube preparazione fallita: $msg")
                message("YouTube: $msg")
            }
        }
    }
    fun playSong(song: Song, startMs: Long = 0L) {
        if (song.isYouTubeTrack) {
            playYouTube(song, startMs = startMs)
            return
        }
        YouTubeEngine.cancelActive()
        PlaybackController.playSong(song, startMs)
        startService()
        refreshServerState()
    }
    /** Tap su un brano: cambio IMMEDIATO, senza uscire dalla scheda. */
    fun selectAndPlay(song: Song, queueIds: List<String>? = null,
                      singer: String = ui.currentSinger) {
        if (song.isYouTubeTrack) {
            playYouTube(song, queueIds, singer)
            return
        }
        selectSong(song, singer)
        if (queueIds != null) {
            ui.phoneQueueIds.clear()
            ui.phoneQueueIds.addAll(queueIds)
            ui.phoneQueueIndex = queueIds.indexOf(song.id)
        }
        playSong(song)
        AppState.addLog("Cambio brano immediato: \"${song.title}\" " +
            "(${song.semitones} st, ${song.tempoPercent}%)")
    }
    fun phoneNext(): Boolean {
        val ids = ui.phoneQueueIds.toList()
        if (ids.isEmpty()) return false
        var idx = ui.phoneQueueIndex
        if (idx !in ids.indices || ids[idx] != ui.selectedId)
            idx = ids.indexOf(ui.selectedId)
        val nextId = ids.getOrNull(idx + 1) ?: return false
        val next = PhoneMusic.songById(nextId)
            ?: YouTubeStore.songById(nextId)
            ?: Store.songById(nextId) ?: return false
        selectAndPlay(next, ids)
        message("▶ Successivo: ${next.title}")
        return true
    }
    fun phonePrevious(): Boolean {
        val ids = ui.phoneQueueIds.toList()
        if (ids.isEmpty()) return false
        val pos = PlaybackController.activeState().positionMs
        val current = selected()
        if (pos > 3000 && current != null && !current.isYouTubeTrack) {
            playSong(current)
            return true
        }
        var idx = ui.phoneQueueIndex
        if (idx !in ids.indices || ids[idx] != ui.selectedId)
            idx = ids.indexOf(ui.selectedId)
        val prevId = ids.getOrNull(idx - 1) ?: return false
        val prev = PhoneMusic.songById(prevId)
            ?: YouTubeStore.songById(prevId)
            ?: Store.songById(prevId) ?: return false
        selectAndPlay(prev, ids)
        message("▶ Precedente: ${prev.title}")
        return true
    }
    SideEffect {
        PlaybackController.onSkipNext = { phoneNext() }
        PlaybackController.onSkipPrevious = { phonePrevious() }
    }
    // Fine brano: successivo della coda telefono in automatico.
    var handledEndedStamp by remember { mutableStateOf(0L) }
    LaunchedEffect(engine.endedStamp, videoEngine.endedStamp) {
        val stamp = maxOf(engine.endedStamp, videoEngine.endedStamp)
        if (stamp != 0L && stamp != handledEndedStamp) {
            handledEndedStamp = stamp
            if (!phoneNext())
                message("Brano finito: chiama il prossimo dalla Coda")
        }
    }
    // Scansione automatica se il permesso c'e' gia' (niente richiesta
    // a sorpresa: il permesso si chiede solo nella scheda Telefono).
    LaunchedEffect(Unit) {
        PhoneMusic.init(ctx)
        if (PhoneMusic.hasAnyPermission(ctx) &&
            PhoneMusic.tracks.value.isEmpty()) {
            withContext(Dispatchers.IO) { PhoneMusic.scan(ctx) }
        }
    }

    // Handoff suite / condivisione: copia in streaming in libreria.
    LaunchedEffect(incoming?.stamp) {
        val inc = incoming ?: return@LaunchedEffect
        ui.busy = "Importazione in corso…"
        ui.lastError = null
        try {
            val imported = withContext(Dispatchers.IO) {
                inc.uris.mapIndexed { i, uri ->
                    Store.importUri(
                        ctx, uri,
                        titleHint = if (i == 0) inc.title else null,
                        artistHint = if (i == 0) inc.artist else null,
                        durationHintMs = if (i == 0) inc.durationMs else 0L,
                        origin = inc.origin ?: "condivisione",
                        guideUri = if (i == 0) inc.guideUri else null,
                        hints = if (i == 0) MetaHints(
                            album = inc.album, year = inc.year,
                            track = inc.track, genre = inc.genre,
                            coverUri = inc.coverUri,
                        ) else MetaHints(),
                    )
                }
            }
            imported.firstOrNull()?.let { selectSong(it) }
            ui.tab = Tab.LIVE
            message("Ricevuto: ${imported.firstOrNull()?.title ?: ""} — pronto in Live")
        } catch (e: Exception) {
            AppState.addLog("Import handoff fallito: ${e.javaClass.simpleName}: ${e.message}")
            ui.lastError = "File non importato: ${e.message}"
            message("File non importato: ${e.message}")
        } finally { ui.busy = null }
    }

    // Link YouTube aperto/condiviso: parte in Live con pitch/tempo.
    LaunchedEffect(incomingYouTube?.stamp) {
        val inc = incomingYouTube ?: return@LaunchedEffect
        val song = YouTubeStore.songById("yt:${inc.videoId}")
            ?: YtResult(inc.videoId, "Base YouTube", "", 0, null).toSong()
        playYouTube(song, goLive = true)
    }

    LaunchedEffect(songs.size) {
        if (ui.selectedId == null) songs.firstOrNull()?.let { selectSong(it) }
    }
    LaunchedEffect(queue, ui.currentSinger, ui.lyricsText) { refreshServerState() }

    val activity = ctx as? android.app.Activity
    BackHandler {
        when {
            showAppearance -> showAppearance = false
            ui.tab != Tab.LIVE -> ui.tab = Tab.LIVE
            else -> confirmExit = true
        }
    }

    KaraokeLiberaTheme(background, themeMode, palette, glass) {
        Box(Modifier.fillMaxSize()) {
            AppBackground(background, isDarkTheme(themeMode),
                animated && ui.busy == null && !engine.playing)
            if (showAppearance) {
                AppearanceScreen(
                    background, { background = it; prefs.background = it },
                    themeMode, { themeMode = it; prefs.themeMode = it },
                    palette, { palette = it; prefs.palette = it },
                    animated, { animated = it; prefs.animated = it },
                    glass, { glass = it; prefs.glass = it },
                    onBack = { showAppearance = false },
                    onMessage = ::message,
                )
            } else {
                val insets = WindowInsets.systemBars.union(
                    WindowInsets.displayCutout).asPaddingValues()
                Column(Modifier.fillMaxSize().padding(
                    top = insets.calculateTopPadding(),
                    bottom = insets.calculateBottomPadding())) {
                    Row(Modifier.fillMaxWidth().padding(
                        start = 16.dp, end = 8.dp, top = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("KaraokeLibera",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1, softWrap = false)
                            Text("Telefono · Basi divise · YouTube · Live · Coda",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1, softWrap = false)
                        }
                        IconButton(onClick = { showAppearance = true }) {
                            Icon(Icons.Filled.Settings,
                                contentDescription = "Impostazioni aspetto",
                                modifier = Modifier.size(26.dp))
                        }
                    }
                    CrashBanner(onMessage = ::message)
                    ui.busy?.let { b ->
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            LinearProgressIndicator(Modifier.weight(1f))
                            Spacer(Modifier.width(10.dp))
                            Text(b, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    ui.lastError?.let { err ->
                        Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer)) {
                            Row(Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Text(err, Modifier.weight(1f),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onErrorContainer)
                                IconButton(onClick = { ui.lastError = null }) {
                                    Icon(Icons.Filled.Close, contentDescription = "Chiudi errore")
                                }
                            }
                        }
                    }
                    @OptIn(ExperimentalLayoutApi::class)
                    FlowRow(Modifier.fillMaxWidth().padding(
                        horizontal = 16.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Tab.entries.forEach { t ->
                            FilterChip(selected = ui.tab == t,
                                onClick = { ui.tab = t },
                                label = { Text(
                                    if (t == Tab.CODA && queue.any { !it.done })
                                        "${t.label} (${queue.count { !it.done }})"
                                    else t.label,
                                    maxLines = 1, softWrap = false) },
                                leadingIcon = {
                                    Icon(when (t) {
                                        Tab.TELEFONO -> Icons.Filled.PhoneAndroid
                                        Tab.BASI -> Icons.Filled.LibraryMusic
                                        Tab.YOUTUBE -> Icons.Filled.OndemandVideo
                                        Tab.LIVE -> Icons.Filled.Mic
                                        Tab.CODA -> Icons.AutoMirrored.Filled.QueueMusic
                                        Tab.USCITE -> Icons.Filled.Tv
                                    }, contentDescription = null, Modifier.size(18.dp))
                                })
                        }
                    }
                    Box(Modifier.weight(1f)) {
                        when (ui.tab) {
                            Tab.LIVE -> LiveScreen(ui, ::message, ::selectSong,
                                ::refreshServerState, ::playSong,
                                ::selectAndPlay, ::phoneNext, ::phonePrevious)
                            Tab.TELEFONO -> PhoneMusicScreen(ui, ::message,
                                ::selectAndPlay, prefs)
                            Tab.BASI -> LibraryScreen(ui, ::message,
                                ::selectSong, ::selectAndPlay)
                            Tab.YOUTUBE -> YouTubeScreen(ui, ::message,
                                ::selectAndPlay)
                            Tab.CODA -> QueueScreen(ui, ::message, ::selectSong,
                                ::selectAndPlay)
                            Tab.USCITE -> OutputsScreen(ui, ::message,
                                ::refreshServerState)
                        }
                    }
                }
            }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter)
                .padding(16.dp))
        }
        if (confirmExit) {
            val active = buildList {
                if (engine.playing) add("la base sta suonando")
                if (videoEngine.playing) add("il video sta suonando")
                if (micRunning) add("il microfono è acceso")
                if (serverRunning) add("il server TV è attivo")
            }
            AlertDialog(
                onDismissRequest = { confirmExit = false },
                title = { Text("Uscire da KaraokeLibera?") },
                text = { Text(if (active.isEmpty())
                    "Libreria e coda restano salvate sul telefono."
                    else "Attenzione: ${active.joinToString(", ")}. " +
                        "Uscendo tutto viene fermato.") },
                confirmButton = {
                    Button(onClick = {
                        confirmExit = false
                        PlaybackController.stop(); MicEngine.stop()
                        Outputs.stopServer()
                        activity?.finish()
                    }) { Text("Esci") }
                },
                dismissButton = {
                    TextButton(onClick = { confirmExit = false }) {
                        Text("Resta") }
                },
            )
        }
    }
}

@Composable
private fun CrashBanner(onMessage: (String) -> Unit) {
    val ctx = LocalContext.current
    val crash by AppState.lastCrash.collectAsState()
    if (crash == null) return
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer)) {
        Column(Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("KaraokeLibera si è chiusa per un errore",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onErrorContainer)
            Text("Il dettaglio è salvato nel log: copialo e invialo, " +
                "così capiamo cosa correggere.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onErrorContainer)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE)
                        as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText(
                        "KaraokeLibera log", AppState.fullLogText()))
                    onMessage("Log copiato")
                }) { Text("Copia log", maxLines = 1, softWrap = false) }
                OutlinedButton(onClick = {
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, "KaraokeLibera log errore")
                        putExtra(Intent.EXTRA_TEXT, AppState.fullLogText())
                    }
                    runCatching {
                        ctx.startActivity(Intent.createChooser(send, "Invia log"))
                    }.onFailure { onMessage("Condivisione fallita: ${it.message}") }
                }) { Text("Condividi log", maxLines = 1, softWrap = false) }
                TextButton(onClick = { AppState.dismissCrash() }) {
                    Text("Chiudi", maxLines = 1, softWrap = false) }
            }
        }
    }
}

@Composable
fun GlassCard(content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) { content() }
    }
}

/** Copertina piccola da file libreria, o icona nota/video se manca. */
@Composable
fun CoverThumb(song: Song, sizeDp: Int = 52) {
    val ctx = LocalContext.current
    val coverFile = Store.coverOf(song)
    var bmp by remember(song.id, coverFile?.absolutePath,
        coverFile?.lastModified()) {
        mutableStateOf(coverFile?.let {
            runCatching { BitmapFactory.decodeFile(it.absolutePath) }
                .getOrNull()
        })
    }
    LaunchedEffect(song.id, song.externalUri) {
        if (song.isPhoneTrack && bmp == null) {
            bmp = withContext(Dispatchers.IO) {
                PhoneMusic.thumbnail(ctx, song)
            }
        }
    }
    LaunchedEffect(song.id, song.thumbnailUrl) {
        val url = song.thumbnailUrl
        if (song.isYouTubeTrack && url != null && bmp == null) {
            bmp = withContext(Dispatchers.IO) {
                runCatching {
                    java.net.URL(url).openStream().use {
                        BitmapFactory.decodeStream(it)
                    }
                }.getOrNull()
            }
        }
    }
    Box(
        Modifier.size(sizeDp.dp).clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        val shown = bmp
        if (shown != null) {
            Image(shown.asImageBitmap(), contentDescription = "Copertina",
                modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            Icon(if (song.isYouTubeTrack) Icons.Filled.OndemandVideo
                else if (song.isVideo) Icons.Filled.Tv
                else Icons.Filled.MusicNote,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size((sizeDp / 2).dp))
        }
    }
}

@Composable
fun Stepper(label: String, valueText: String, enabled: Boolean = true,
            onMinus: () -> Unit, onPlus: () -> Unit, onReset: (() -> Unit)? = null) {
    Row(verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        OutlinedButton(onClick = onMinus, enabled = enabled,
            contentPadding = PaddingValues(horizontal = 12.dp)) {
            Text("−", fontSize = 18.sp) }
        Text(valueText, Modifier.width(64.dp),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
            maxLines = 1, softWrap = false)
        OutlinedButton(onClick = onPlus, enabled = enabled,
            contentPadding = PaddingValues(horizontal = 12.dp)) {
            Text("+", fontSize = 18.sp) }
        if (onReset != null) TextButton(onClick = onReset, enabled = enabled) {
            Text("Reset", maxLines = 1, softWrap = false) }
    }
}

// ------------------------------------------------------------------ LIVE

@Composable
fun LiveScreen(
    ui: UiState,
    message: (String) -> Unit,
    selectSong: (Song, String) -> Unit,
    refreshServerState: () -> Unit,
    playSong: (Song, Long) -> Unit,
    selectAndPlay: (Song, List<String>?, String) -> Unit,
    phoneNext: () -> Boolean,
    phonePrevious: () -> Boolean,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val songs by Store.songs.collectAsState()
    val queue by Store.queue.collectAsState()
    val engine by LiveEngine.state.collectAsState()
    val phoneTracks by PhoneMusic.tracks.collectAsState()
    val song = PhoneMusic.songById(ui.selectedId)
        ?: YouTubeStore.songById(ui.selectedId)
        ?: ui.selectedSong?.takeIf { it.id == ui.selectedId }
        ?: Store.songById(ui.selectedId)

    // Video dal VideoEngine (stessa media session della base audio:
    // notifica/blocco/cuffie -10 Play/Pausa +10 Stop). La UI presta
    // solo la Surface; posizione/stato arrivano dal motore.
    val video by VideoEngine.state.collectAsState()
    val videoThis = song?.isVideo == true && video.playing &&
        video.songId == song?.id
    val audioThis = engine.playing && engine.songId == song?.id
    LaunchedEffect(engine.error) {
        engine.error?.let { ui.lastError = it }
    }
    LaunchedEffect(video.error) {
        video.error?.let { ui.lastError = it }
    }

    fun updateSongParams(updated: Song) {
        Store.updateSong(updated)
        ui.selectedSong = updated
        if (engine.playing && engine.songId == updated.id) {
            LiveEngine.guideGain = updated.guideGain
            LiveEngine.setPitchTempo(updated, updated.mediaSource(),
                Store.guideOf(updated), updated.semitones,
                updated.tempoPercent)
        }
        if (updated.isVideo && video.playing && video.songId == updated.id)
            VideoEngine.setSpeed(updated.tempoPercent / 100f)
        refreshServerState()
    }
    fun playNow(s: Song, startMs: Long = 0L) = playSong(s, startMs)

    val positionMs = when {
        audioThis -> engine.positionMs
        videoThis -> video.positionMs
        else -> 0L
    }
    val durationMs = when {
        audioThis && engine.durationMs > 0 -> engine.durationMs
        videoThis && video.durationMs > 0 -> video.durationMs
        else -> song?.durationMs ?: 0L
    }
    val offset = song?.lyricsOffsetMs ?: 0L
    val lines = ui.lyricLines
    val curIdx = remember(lines, positionMs, offset) {
        var idx = -1
        for (i in lines.indices) {
            if (lines[i].startMs in 0..(positionMs - offset)) idx = i else break
        }
        idx
    }
    val nextEntry = QueueLogic.next(queue)

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
        .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {

        if (song == null) {
            GlassCard {
                Text("Nessun brano selezionato",
                    style = MaterialTheme.typography.titleLarge)
                Text("Scegli la sorgente: Telefono (brani già sul " +
                    "telefono), Basi divise (importate o da VoceLibera), " +
                    "YouTube (basi karaoke in streaming progressivo). " +
                    "Poi qui canti con tonalità regolabile, testo " +
                    "grande e microfono.",
                    style = MaterialTheme.typography.bodyMedium)
                Button(onClick = { ui.tab = Tab.YOUTUBE }) {
                    Text("Cerca base su YouTube") }
                OutlinedButton(onClick = { ui.tab = Tab.TELEFONO }) {
                    Text("Musica sul telefono") }
                OutlinedButton(onClick = { ui.tab = Tab.BASI }) {
                    Text("Basi divise") }
            }
        } else {
            // Testo grande corrente/successiva (o video)
            GlassCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CoverThumb(song, 64)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(song.title, style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold)
                        val sub = listOfNotNull(
                            song.artist.takeIf { it.isNotBlank() },
                            song.meta().detailLine().takeIf { it.isNotBlank() },
                            ui.currentSinger.takeIf { it.isNotBlank() }
                                ?.let { "🎤 $it" },
                            nextEntry?.let { "dopo: ${it.singer}" },
                        ).joinToString("  ·  ")
                        if (sub.isNotBlank()) Text(sub,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (song.isVideo) {
                    Box(Modifier.fillMaxWidth().heightIn(min = 200.dp, max = 340.dp)) {
                        AndroidView(factory = { c ->
                            SurfaceView(c).apply {
                                holder.addCallback(object : SurfaceHolder.Callback {
                                    override fun surfaceCreated(h: SurfaceHolder) {
                                        VideoEngine.attachSurface(h.surface)
                                    }
                                    override fun surfaceChanged(h: SurfaceHolder,
                                        f: Int, w: Int, ht: Int) {}
                                    override fun surfaceDestroyed(h: SurfaceHolder) {
                                        // Solo la Surface se ne va: il
                                        // video continua in background.
                                        VideoEngine.detachSurface(h.surface)
                                    }
                                })
                            }
                        }, modifier = Modifier.fillMaxSize())
                    }
                    Text("File video: audio con tonalità/tempo realtime " +
                        "(motore Live), immagini alla velocità del tempo. " +
                        "Per la TV prepara il file trasposto in Uscite.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(
                    when {
                        lines.isEmpty() -> "♪ Nessun testo: cercalo su LRCLIB o " +
                            "importa un .lrc qui sotto ♪"
                        curIdx >= 0 -> lines[curIdx].text.ifBlank { "♪ ♪ ♪" }
                        else -> "♪ ♪ ♪"
                    },
                    fontSize = 34.sp, lineHeight = 40.sp,
                    fontWeight = FontWeight.ExtraBold)
                if (curIdx + 1 in lines.indices) Text(lines[curIdx + 1].text,
                    fontSize = 22.sp, lineHeight = 28.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("${fmtMs(positionMs)} / ${fmtMs(durationMs)}" +
                    if (song.tempoPercent != 100 && !song.isVideo)
                        "  ·  durata reale ≈ ${fmtMs(durationMs * 100 / song.tempoPercent)}"
                    else "",
                    style = MaterialTheme.typography.bodyMedium)
                if (durationMs > 0) {
                    var scrub by remember(song.id) { mutableStateOf<Float?>(null) }
                    Slider(
                        value = scrub ?: (positionMs.toFloat() / durationMs)
                            .coerceIn(0f, 1f),
                        onValueChange = { scrub = it },
                        onValueChangeFinished = {
                            val target = ((scrub ?: 0f) * durationMs).toLong()
                            scrub = null
                            if (audioThis || videoThis)
                                PlaybackController.seekTo(target)
                            else if (song.isVideo) playNow(song, target)
                            else if (engine.playing) LiveEngine.seekTo(target)
                            else playNow(song, target)
                        },
                        valueRange = 0f..1f)
                }
                @OptIn(ExperimentalLayoutApi::class)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    // Stessi controlli di notifica/blocco/cuffie:
                    // -10s / Play-Pausa / +10s / Stop, audio e video.
                    val isActiveThis = videoThis || audioThis
                    val isPlayingThis = (audioThis && !engine.paused) ||
                        (videoThis && !video.paused && !audioThis)
                    OutlinedButton(
                        onClick = { PlaybackController.seekBy(-10_000L) },
                        enabled = isActiveThis) {
                        Icon(Icons.Filled.Replay10, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("-10s", maxLines = 1, softWrap = false)
                    }
                    Button(onClick = {
                        when {
                            isPlayingThis -> PlaybackController.pause()
                            isActiveThis -> PlaybackController.resume()
                            else -> playNow(song)
                        }
                    }) {
                        Icon(if (isPlayingThis) Icons.Filled.Pause
                            else Icons.Filled.PlayArrow, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text(if (isPlayingThis) "Pausa" else "Play",
                            maxLines = 1, softWrap = false)
                    }
                    OutlinedButton(
                        onClick = { PlaybackController.seekBy(10_000L) },
                        enabled = isActiveThis) {
                        Icon(Icons.Filled.Forward10, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("+10s", maxLines = 1, softWrap = false)
                    }
                    OutlinedButton(onClick = { PlaybackController.stop() }) {
                        Icon(Icons.Filled.Stop, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Stop", maxLines = 1, softWrap = false)
                    }
                    OutlinedButton(onClick = {
                        if (!phonePrevious())
                            message("Nessun brano precedente in coda: " +
                                "scegline uno qui sotto o in Telefono")
                    }, enabled = ui.phoneQueueIds.isNotEmpty()) {
                        Icon(Icons.Filled.SkipPrevious,
                            contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("Precedente", maxLines = 1, softWrap = false)
                    }
                    OutlinedButton(onClick = {
                        if (!phoneNext())
                            message("Nessun brano successivo in coda: " +
                                "scegline uno qui sotto o in Telefono")
                    }, enabled = ui.phoneQueueIds.isNotEmpty()) {
                        Icon(Icons.Filled.SkipNext, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("Successivo", maxLines = 1, softWrap = false)
                    }
                    OutlinedButton(onClick = {
                        val next = QueueLogic.next(queue)
                        if (next == null) {
                            message("Coda vuota: aggiungi cantanti dalla Libreria o dalla Coda")
                        } else {
                            val ns = PhoneMusic.songById(next.songId)
                                ?: YouTubeStore.songById(next.songId)
                                ?: Store.songById(next.songId)
                            if (ns == null) {
                                message("Brano del prossimo cantante non in libreria")
                            } else {
                                Store.setQueue(QueueLogic.markDone(queue, next.id))
                                val tuned = ns.copy(semitones = next.semitones,
                                    tempoPercent = next.tempoPercent)
                                Store.updateSong(tuned)
                                selectAndPlay(tuned, null, next.singer)
                                message("🎤 Tocca a ${next.singer}: ${tuned.title}")
                            }
                        }
                    }) {
                        Icon(Icons.Filled.SkipNext, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Chiama il prossimo", maxLines = 1, softWrap = false)
                    }
                }
            }

            // Tonalità / tempo / voce guida
            GlassCard {
                Text("Tonalità e tempo (live)",
                    style = MaterialTheme.typography.titleLarge)
                if (song.isVideo) Text(
                    "Anche sui video: l'audio cambia tonalità in tempo " +
                        "reale, le immagini seguono la velocità del tempo.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Stepper("Semitoni",
                    (if (song.semitones > 0) "+" else "") + song.semitones,
                    onMinus = { updateSongParams(song.copy(
                        semitones = (song.semitones - 1).coerceAtLeast(-12))) },
                    onPlus = { updateSongParams(song.copy(
                        semitones = (song.semitones + 1).coerceAtMost(12))) },
                    onReset = { updateSongParams(song.copy(semitones = 0)) })
                Stepper("Tempo", "${song.tempoPercent}%",
                    onMinus = { updateSongParams(song.copy(
                        tempoPercent = (song.tempoPercent - 5).coerceAtLeast(50))) },
                    onPlus = { updateSongParams(song.copy(
                        tempoPercent = (song.tempoPercent + 5).coerceAtMost(150))) },
                    onReset = { updateSongParams(song.copy(tempoPercent = 100)) })
                Text("Cambio ISTANTANEO in ascolto, senza riavvio e " +
                    "senza eco: entra entro il buffer in uscita (~200 ms). " +
                    "Oltre ±7 semitoni possibili artefatti/grana (motore " +
                    "WSOLA originale). Valori salvati per brano" +
                    (if (song.isPhoneTrack) " del telefono (preferenze " +
                        "proprie o globali in Telefono)." else
                        " e per cantante in coda."),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedButton(onClick = {
                    if (song.isYouTubeTrack) {
                        updateSongParams(song.copy(
                            semitones = 0, tempoPercent = 100))
                    } else if (song.isPhoneTrack) {
                        val reset = PhoneMusic.resetTrack(song.id)
                        if (reset != null) updateSongParams(reset)
                    } else updateSongParams(song.copy(
                        semitones = 0, tempoPercent = 100))
                    message("Tonalità e tempo azzerati" +
                        if (song.isPhoneTrack) " (preferenze globali)" else "")
                }) {
                    Icon(Icons.Filled.Refresh, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Reset tonalità + tempo", maxLines = 1,
                        softWrap = false)
                }
                if (song.guideFileName != null) {
                    Text("Voce guida: ${(song.guideGain * 100).toInt()}%",
                        style = MaterialTheme.typography.bodyLarge)
                    Slider(value = song.guideGain,
                        onValueChange = {
                            LiveEngine.guideGain = it
                            val upd = song.copy(guideGain = it)
                            Store.updateSong(upd)
                            ui.selectedSong = upd
                        },
                        valueRange = 0f..1f)
                } else Text(if (song.isYouTubeTrack)
                    "Base YouTube: nessuna voce guida separata (la " +
                        "guida, se c'è, è già nel video)."
                    else "Nessuna voce guida per questo brano: attaccala " +
                        "da Basi divise o invia base+guida da VoceLibera.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        if (phoneTracks.isNotEmpty()) {
            var quickSearch by remember { mutableStateOf("") }
            val quick = remember(phoneTracks, quickSearch) {
                com.davide.karaokelibera.core.PhoneMusicLogic.sort(
                    com.davide.karaokelibera.core.PhoneMusicLogic.filter(
                        phoneTracks, quickSearch, false, false,
                        true, null, null),
                    com.davide.karaokelibera.core.PhoneSort.RECENTI)
            }
            GlassCard {
                Text("Cambia brano subito (telefono)",
                    style = MaterialTheme.typography.titleLarge)
                Text("Tocca un brano e parte immediatamente qui in Live, " +
                    "con la sua tonalità/tempo. La lista diventa la coda: " +
                    "Successivo/Precedente e fine brano la seguono.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (ui.phoneQueueIds.isNotEmpty()) Text(
                    "Coda: ${ui.phoneQueueIndex + 1}/${ui.phoneQueueIds.size}" +
                        (ui.phoneQueueIds.getOrNull(ui.phoneQueueIndex + 1)
                            ?.let { PhoneMusic.songById(it)?.title }
                            ?.let { " · dopo: $it" } ?: ""),
                    style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(value = quickSearch,
                    onValueChange = { quickSearch = it },
                    label = { Text("Cerca nel telefono") },
                    leadingIcon = { Icon(Icons.Filled.Search,
                        contentDescription = null) },
                    modifier = Modifier.fillMaxWidth(), singleLine = true)
                quick.take(20).forEach { track ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CoverThumb(track, 44)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(track.title,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = if (track.id == ui.selectedId)
                                    FontWeight.Bold else FontWeight.Normal)
                            Text(listOfNotNull(
                                track.artist.takeIf { it.isNotBlank() },
                                fmtMs(track.durationMs),
                                if (track.isVideo) "video" else null,
                                if (track.semitones != 0)
                                    "${if (track.semitones > 0) "+" else ""}${track.semitones} st"
                                else null,
                                if (track.tempoPercent != 100)
                                    "${track.tempoPercent}%" else null,
                            ).joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme
                                    .onSurfaceVariant)
                        }
                        Button(onClick = {
                            selectAndPlay(track, quick.map { it.id },
                                ui.currentSinger)
                        }) {
                            Icon(Icons.Filled.PlayArrow,
                                contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text("Play", maxLines = 1, softWrap = false)
                        }
                    }
                }
                if (quick.size > 20) Text(
                    "…e altri ${quick.size - 20}: cerca o apri Telefono.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        val ytLiveSong = song?.takeIf { it.isYouTubeTrack }
        if (ytLiveSong != null) {
            val ytState by YouTubeEngine.state.collectAsState()
            GlassCard {
                Text("YouTube: streaming progressivo",
                    style = MaterialTheme.typography.titleLarge)
                val phaseText = when {
                    ytState.songId != ytLiveSong.id ->
                        "Tocca Play: analisi e primi blocchi, poi parte " +
                            "senza aspettare il download completo."
                    ytState.phase == YtPhase.ANALISI ->
                        "Analisi del video e scelta audio in corso…"
                    ytState.phase == YtPhase.BUFFERING ->
                        "Buffering: scarico i primi blocchi in cache " +
                            "temporanea, la musica parte appena possibile."
                    ytState.phase == YtPhase.STREAMING ->
                        "In riproduzione mentre il resto arriva in " +
                            "background nella cache temporanea."
                    ytState.phase == YtPhase.COMPLETA ->
                        "Cache temporanea completa: seek istantaneo " +
                            "ovunque, anche offline finché resta in cache."
                    ytState.phase == YtPhase.ERRORE ->
                        "Errore: ${ytState.error ?: "sconosciuto"}"
                    else -> "Pronto."
                }
                Text(phaseText, style = MaterialTheme.typography.bodyMedium)
                if (ytState.songId == ytLiveSong.id && ytState.totalBytes > 0) {
                    LinearProgressIndicator(
                        progress = { ytState.percent / 100f },
                        modifier = Modifier.fillMaxWidth())
                    Text("Cache ${ytState.percent}% · " +
                        "%.1f".format(ytState.downloadedBytes / 1048576.0) +
                        " MB su " +
                        "%.1f".format(ytState.totalBytes / 1048576.0) +
                        " MB" +
                        (if (ytState.formatLabel.isNotBlank())
                            " · ${ytState.formatLabel}" else "") +
                        (if (ytState.bytesPerSec > 0 && !ytState.complete)
                            " · ${ytState.bytesPerSec / 1024} KB/s" else ""),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text("Non è un download in libreria: cache temporanea " +
                    "(max ~500 MB, svuotabile in YouTube). Semitoni e " +
                    "tempo qui sopra valgono in tempo reale anche su " +
                    "questa base. Seek fuori dalla parte scaricata: " +
                    "breve buffering mentre arriva quel blocco.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                @OptIn(ExperimentalLayoutApi::class)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { ui.tab = Tab.YOUTUBE }) {
                        Icon(Icons.Filled.OndemandVideo,
                            contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Altra base YouTube", maxLines = 1,
                            softWrap = false)
                    }
                    OutlinedButton(onClick = {
                        scope.launch(Dispatchers.IO) {
                            YouTubeEngine.clearCache(ctx)
                        }
                        message("Cache YouTube svuotata (tranne quella in uso)")
                    }) { Text("Svuota cache", maxLines = 1, softWrap = false) }
                }
            }
        }

        if (ui.ytResults.isNotEmpty()) {
            GlassCard {
                Text("Cambia base YouTube subito",
                    style = MaterialTheme.typography.titleLarge)
                Text("Tocca Play e parte immediatamente qui in Live, " +
                    "con buffering dichiarato. La lista diventa la " +
                    "coda: Successivo/Precedente la seguono.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                ui.ytResults.take(8).forEach { result ->
                    val ytSong = YouTubeStore.songById("yt:${result.videoId}")
                        ?: result.toSong()
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CoverThumb(ytSong, 44)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(result.title,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = if (ytSong.id == ui.selectedId)
                                    FontWeight.Bold else FontWeight.Normal)
                            Text(listOfNotNull(
                                result.channel.takeIf { it.isNotBlank() },
                                if (result.durationSec > 0)
                                    fmtMs(result.durationSec * 1000) else null,
                            ).joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme
                                    .onSurfaceVariant)
                        }
                        Button(onClick = {
                            selectAndPlay(ytSong,
                                ui.ytResults.map { "yt:${it.videoId}" },
                                ui.currentSinger)
                        }) {
                            Icon(Icons.Filled.PlayArrow,
                                contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text("Play", maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
        }

        MicCard(message)
        if (song != null) LyricsCard(ui, song, message, refreshServerState)
        Spacer(Modifier.height(24.dp))
    }
}

// -------------------------------------------------------------- MICROFONO

@Composable
fun MicCard(message: (String) -> Unit) {
    val ctx = LocalContext.current
    val running by MicEngine.running.collectAsState()
    val muted by MicEngine.muted.collectAsState()
    val level by MicEngine.level.collectAsState()
    var gain by remember { mutableStateOf(MicEngine.gain) }
    var reverb by remember { mutableStateOf(MicEngine.reverbAmount) }
    var speakerRoute by remember { mutableStateOf(MicEngine.checkRoute(ctx)) }

    val micPerm = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            speakerRoute = MicEngine.checkRoute(ctx)
            MicEngine.start(ctx)?.let { message(it) }
                ?: message("Microfono acceso")
        } else message("Permesso microfono negato: senza, niente voce live")
    }

    GlassCard {
        Text("Microfono + riverbero", style = MaterialTheme.typography.titleLarge)
        Text(if (running) "● Microfono ACCESO" else "○ Microfono spento (default)",
            style = MaterialTheme.typography.bodyLarge,
            color = if (running) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            if (speakerRoute)
                "⚠ Uscita dalle casse del telefono: rischio fischio/feedback " +
                    "reale. Guadagno limitato e limiter attivo, ma cuffie o " +
                    "cassa esterna sono fortemente consigliate."
            else "Uscita cuffie/esterna rilevata: rischio feedback basso.",
            style = MaterialTheme.typography.bodyMedium,
            color = if (speakerRoute) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.onSurfaceVariant)
        Text("Latenza stimata ${if (MicEngine.latencyMs > 0) "~${MicEngine.latencyMs} ms"
            else "60–180 ms a seconda del telefono"}: effetto sala, non " +
            "monitor professionale. Il microfono NON entra nello stream TV/DLNA.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (running) {
            LinearProgressIndicator(progress = { level.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth())
        }
        @OptIn(ExperimentalLayoutApi::class)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                if (running) MicEngine.stop()
                else if (ContextCompat.checkSelfPermission(ctx,
                        Manifest.permission.RECORD_AUDIO)
                    == PackageManager.PERMISSION_GRANTED) {
                    speakerRoute = MicEngine.checkRoute(ctx)
                    MicEngine.start(ctx)?.let { message(it) }
                        ?: message("Microfono acceso")
                } else micPerm.launch(Manifest.permission.RECORD_AUDIO)
            }) {
                Icon(if (running) Icons.Filled.MicOff else Icons.Filled.Mic,
                    contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text(if (running) "Spegni microfono" else "Accendi microfono",
                    maxLines = 1, softWrap = false)
            }
            OutlinedButton(onClick = {
                MicEngine.muted.value = !muted
                AppState.addLog("Microfono: mute=${!muted}")
            }, enabled = running) {
                Icon(Icons.Filled.MicOff, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text(if (muted) "Riattiva voce" else "Mute rapido",
                    maxLines = 1, softWrap = false)
            }
            OutlinedButton(onClick = {
                speakerRoute = MicEngine.checkRoute(ctx)
                message(if (speakerRoute) "Uscita: casse del telefono"
                    else "Uscita: cuffie/esterna")
            }) { Text("Ricontrolla uscita", maxLines = 1, softWrap = false) }
        }
        Text("Guadagno voce: ${(gain * 100).toInt()}%" +
            if (speakerRoute) " (cappato al 70% con casse telefono)" else "",
            style = MaterialTheme.typography.bodyLarge)
        Slider(value = gain, onValueChange = { gain = it; MicEngine.gain = it },
            valueRange = 0f..1.5f)
        var reverbOn by remember { mutableStateOf(MicEngine.reverbEnabled) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Riverbero (default spento: niente eco)",
                Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Switch(checked = reverbOn, onCheckedChange = {
                reverbOn = it; MicEngine.reverbEnabled = it
                AppState.addLog("Microfono: riverbero=${if (it) "on" else "off"}")
            })
        }
        Text("Quantità riverbero: ${(reverb * 100).toInt()}%",
            style = MaterialTheme.typography.bodyLarge)
        Slider(value = reverb, enabled = reverbOn,
            onValueChange = { reverb = it; MicEngine.reverbAmount = it },
            valueRange = 0f..0.8f)
    }
}

// ----------------------------------------------------------------- TESTO

@Composable
fun LyricsCard(ui: UiState, song: Song, message: (String) -> Unit,
               refreshServerState: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var showEditor by remember(song.id) { mutableStateOf(false) }
    var editorText by remember(song.id) { mutableStateOf(ui.lyricsText) }
    var searching by remember { mutableStateOf(false) }

    fun applyLyrics(text: String, source: String) {
        ui.lyricsText = text
        ui.lyricLines = parseLrc(text).ifEmpty { plainToLines(text) }
        editorText = text
        scope.launch(Dispatchers.IO) {
            runCatching { Store.lyricsFile(song).writeText(text) }
                .onFailure { AppState.addLog("Salvataggio testo fallito: ${it.message}") }
        }
        val timed = ui.lyricLines.count { it.startMs >= 0 }
        AppState.addLog("Testo \"$source\" per \"${song.title}\": " +
            "${ui.lyricLines.size} righe, $timed sincronizzate")
        message("Testo applicato: ${ui.lyricLines.size} righe" +
            if (timed == 0) " (senza tempi: scorrerà solo a mano)" else " sincronizzate")
        refreshServerState()
    }

    val lrcPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            try {
                val text = withContext(Dispatchers.IO) {
                    ctx.contentResolver.openInputStream(uri)?.bufferedReader()
                        ?.use { it.readText() }
                        ?: throw IllegalStateException("file illeggibile")
                }
                applyLyrics(text, "import .lrc/.txt")
            } catch (e: Exception) {
                ui.lastError = "Testo non importato: ${e.message}"
                AppState.addLog("Import testo fallito: ${e.message}")
            }
        }
    }

    GlassCard {
        Text("Testo sincronizzato", style = MaterialTheme.typography.titleLarge)
        Text("Fonte LRCLIB (gratuito, senza chiave, scaricato su richiesta) " +
            "o file .lrc/.txt tuo. Musixmatch non incluso (chiave/licenza " +
            "personale). I testi sono dei rispettivi autori/editori.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        @OptIn(ExperimentalLayoutApi::class)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                searching = true
                scope.launch {
                    try {
                        val (qTitle, qArtist) = if (song.isYouTubeTrack)
                            YouTubeLogic.lyricsQuery(song)
                            else song.title to song.artist
                        val results = withContext(Dispatchers.IO) {
                            LrcLib.search(qTitle, qArtist)
                        }
                        ui.lrcResults.clear(); ui.lrcResults.addAll(results)
                        if (results.isEmpty())
                            message("LRCLIB: nessun risultato per \"${song.title}\"")
                    } catch (e: Exception) {
                        ui.lastError = "LRCLIB non raggiungibile: ${e.message}"
                        AppState.addLog("LRCLIB errore: ${e.message}")
                    } finally { searching = false }
                }
            }, enabled = !searching) {
                Icon(Icons.Filled.Search, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text(if (searching) "Cerco…" else "Cerca su LRCLIB",
                    maxLines = 1, softWrap = false)
            }
            OutlinedButton(onClick = {
                lrcPicker.launch(arrayOf("text/*", "application/octet-stream", "*/*"))
            }) { Text("Importa .lrc/.txt", maxLines = 1, softWrap = false) }
            OutlinedButton(onClick = {
                showEditor = !showEditor
                editorText = ui.lyricsText
            }) { Text(if (showEditor) "Chiudi editor" else "Editor testo",
                maxLines = 1, softWrap = false) }
        }
        ui.lrcResults.take(8).forEach { r ->
            val durDiff = if (song.durationMs > 0 && r.durationSec > 0)
                kotlin.math.abs(r.durationSec - song.durationMs / 1000.0) else 0.0
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("${r.trackName} — ${r.artistName}",
                        style = MaterialTheme.typography.bodyLarge)
                    Text("${if (r.hasSync) "sincronizzato" else "solo testo"} · " +
                        "${r.durationSec.toInt()}s" +
                        if (durDiff > 8) " · ⚠ durata diversa dalla base " +
                            "(${song.durationMs / 1000}s): possibile versione diversa"
                        else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (durDiff > 8) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Button(onClick = {
                    val text = r.syncedLyrics ?: r.plainLyrics ?: ""
                    if (text.isBlank()) message("Risultato senza testo")
                    else applyLyrics(text, "LRCLIB")
                }) { Text("Usa", maxLines = 1, softWrap = false) }
            }
        }
        Stepper("Offset testo", "${song.lyricsOffsetMs} ms",
            onMinus = {
                val upd = song.copy(
                    lyricsOffsetMs = (song.lyricsOffsetMs - 100).coerceAtLeast(-5000))
                Store.updateSong(upd); ui.selectedSong = upd
                refreshServerState()
            },
            onPlus = {
                val upd = song.copy(
                    lyricsOffsetMs = (song.lyricsOffsetMs + 100).coerceAtMost(5000))
                Store.updateSong(upd); ui.selectedSong = upd
                refreshServerState()
            },
            onReset = {
                val upd = song.copy(lyricsOffsetMs = 0)
                Store.updateSong(upd); ui.selectedSong = upd
                refreshServerState()
            })
        Text("Offset positivo = testo in ritardo rispetto alla base " +
            "(correggi a passi di 100 ms mentre canti).",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (showEditor) {
            OutlinedTextField(value = editorText,
                onValueChange = { editorText = it },
                label = { Text("Testo LRC ([mm:ss.xx] riga) o semplice") },
                modifier = Modifier.fillMaxWidth().heightIn(min = 160.dp, max = 320.dp))
            Button(onClick = { applyLyrics(editorText, "editor") }) {
                Text("Applica testo") }
        }
    }
}

// -------------------------------------------------------------- LIBRERIA

@Composable
fun LibraryScreen(ui: UiState, message: (String) -> Unit,
                  selectSong: (Song, String) -> Unit,
                  selectAndPlay: (Song, List<String>?, String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val songs by Store.songs.collectAsState()
    var search by remember { mutableStateOf("") }
    var sortBy by remember { mutableStateOf(SongSort.RECENTI) }
    var deleteTarget by remember { mutableStateOf<Song?>(null) }
    var guideTarget by remember { mutableStateOf<Song?>(null) }
    var editTarget by remember { mutableStateOf<Song?>(null) }

    val importPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        ui.busy = "Importazione ${uris.size} file…"
        scope.launch {
            var ok = 0
            var first: Song? = null
            for (uri in uris) {
                try {
                    val s = withContext(Dispatchers.IO) {
                        Store.importUri(ctx, uri, null, null, 0L,
                            "file locale", null)
                    }
                    if (first == null) first = s
                    ok++
                } catch (e: Exception) {
                    AppState.addLog("Import file fallito: ${e.message}")
                    ui.lastError = "Un file non è stato importato: ${e.message}"
                }
            }
            ui.busy = null
            message("Importati $ok/${uris.size} brani in Basi divise")
            if (ui.selectedId == null) first?.let { selectSong(it, ui.currentSinger) }
        }
    }
    val guidePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        val target = guideTarget
        if (uri == null || target == null) return@rememberLauncherForActivityResult
        scope.launch {
            try {
                val updated = withContext(Dispatchers.IO) {
                    Store.attachGuide(ctx, target, uri)
                }
                if (ui.selectedId == updated.id) selectSong(updated, ui.currentSinger)
                message("Voce guida attaccata a \"${updated.title}\"")
            } catch (e: Exception) {
                ui.lastError = "Voce guida non importata: ${e.message}"
                AppState.addLog("Attach guida fallito: ${e.message}")
            }
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
        .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        GlassCard {
            Text("Basi divise", style = MaterialTheme.typography.titleLarge)
            Text("Basi già separate/importate: da VoceLibera " +
                "(\"Canta in KaraokeLibera\"), da VideoLibera o da file. " +
                "Copiate sul telefono in streaming (niente RAM piena " +
                "con file grandi), disponibili offline, con voce " +
                "guida e metadati.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button(onClick = {
                importPicker.launch(arrayOf("audio/*", "video/*",
                    "application/ogg", "application/octet-stream"))
            }) {
                Icon(Icons.Filled.Add, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("Importa basi/video", maxLines = 1, softWrap = false)
            }
            OutlinedTextField(value = search, onValueChange = { search = it },
                label = { Text("Cerca artista, titolo, album, genere") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                modifier = Modifier.fillMaxWidth(), singleLine = true)
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SongSort.entries.forEach { option ->
                    FilterChip(selected = sortBy == option,
                        onClick = { sortBy = option },
                        label = { Text(option.label, maxLines = 1, softWrap = false) })
                }
            }
            OutlinedTextField(value = ui.singerInput,
                onValueChange = { ui.singerInput = it },
                label = { Text("Nome cantante per la coda") },
                modifier = Modifier.fillMaxWidth(), singleLine = true)
        }
        val filtered = LibraryLogic.sort(
            LibraryLogic.search(songs, search), sortBy)
        if (filtered.isEmpty()) GlassCard {
            Text(if (songs.isEmpty()) "Nessuna base divisa: importa la prima o inviala da VoceLibera."
                else "Nessun brano per \"$search\".",
                style = MaterialTheme.typography.bodyLarge)
        }
        filtered.forEach { song ->
            GlassCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CoverThumb(song, 52)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(song.title, style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold)
                        Text(listOfNotNull(
                            song.artist.takeIf { it.isNotBlank() },
                            song.album.takeIf { it.isNotBlank() },
                            song.year.takeIf { it.isNotBlank() },
                            song.genre.takeIf { it.isNotBlank() },
                            song.track.takeIf { it.isNotBlank() }
                                ?.let { "traccia $it" },
                            fmtMs(song.durationMs),
                            if (song.isVideo) "video" else "audio",
                            if (song.guideFileName != null) "voce guida" else null,
                            if (song.semitones != 0)
                                "${if (song.semitones > 0) "+" else ""}${song.semitones} st"
                            else null,
                            song.origin.takeIf { it.isNotBlank() },
                        ).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (ui.selectedId == song.id)
                        Icon(Icons.Filled.Check, contentDescription = "Selezionato",
                            tint = MaterialTheme.colorScheme.primary)
                }
                @OptIn(ExperimentalLayoutApi::class)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        selectAndPlay(song, null,
                            ui.singerInput.ifBlank { ui.currentSinger })
                        ui.tab = Tab.LIVE
                    }) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("Canta ora", maxLines = 1, softWrap = false)
                    }
                    OutlinedButton(onClick = {
                        Store.enqueue(ui.singerInput, song)
                        message("In coda: ${ui.singerInput.ifBlank { "Cantante" }} " +
                            "→ ${song.title}")
                    }) {
                        Icon(Icons.AutoMirrored.Filled.QueueMusic,
                            contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("In coda", maxLines = 1, softWrap = false)
                    }
                    OutlinedButton(onClick = {
                        guideTarget = song
                        guidePicker.launch(arrayOf("audio/*"))
                    }) { Text("Voce guida…", maxLines = 1, softWrap = false) }
                    OutlinedButton(onClick = { editTarget = song }) {
                        Text("Metadati", maxLines = 1, softWrap = false) }
                    OutlinedButton(onClick = { deleteTarget = song }) {
                        Icon(Icons.Filled.Delete, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("Elimina", maxLines = 1, softWrap = false)
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }

    deleteTarget?.let { song ->
        AlertDialog(onDismissRequest = { deleteTarget = null },
            title = { Text("Eliminare \"${song.title}\"?") },
            text = { Text("Vengono rimossi base, voce guida, testo e le " +
                "voci in coda di questo brano. Il file originale fuori " +
                "dall'app non viene toccato.") },
            confirmButton = {
                Button(onClick = {
                    if (ui.selectedId == song.id) {
                        PlaybackController.stop(); ui.selectedId = null; ui.selectedSong = null
                    }
                    Store.deleteSong(song)
                    deleteTarget = null
                    message("Eliminato \"${song.title}\"")
                }) { Text("Elimina") }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("Annulla") }
            })
    }
    editTarget?.let { song ->
        var title by remember(song.id) { mutableStateOf(song.title) }
        var artist by remember(song.id) { mutableStateOf(song.artist) }
        var album by remember(song.id) { mutableStateOf(song.album) }
        var year by remember(song.id) { mutableStateOf(song.year) }
        var track by remember(song.id) { mutableStateOf(song.track) }
        var genre by remember(song.id) { mutableStateOf(song.genre) }
        AlertDialog(onDismissRequest = { editTarget = null },
            title = { Text("Metadati del brano") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = title, onValueChange = { title = it },
                        label = { Text("Titolo") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = artist, onValueChange = { artist = it },
                        label = { Text("Artista (per LRCLIB)") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = album, onValueChange = { album = it },
                        label = { Text("Album") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = year, onValueChange = { year = it },
                            label = { Text("Anno") }, singleLine = true,
                            modifier = Modifier.weight(1f))
                        OutlinedTextField(value = track, onValueChange = { track = it },
                            label = { Text("Traccia") }, singleLine = true,
                            modifier = Modifier.weight(1f))
                    }
                    OutlinedTextField(value = genre, onValueChange = { genre = it },
                        label = { Text("Genere") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                Button(onClick = {
                    val updated = song.copy(
                        title = title.ifBlank { song.title },
                        artist = artist.trim(), album = album.trim(),
                        year = year.trim(), track = track.trim(),
                        genre = genre.trim())
                    Store.updateSong(updated)
                    AppState.addLog("Metadati aggiornati: \"${updated.title}\" · " +
                        updated.meta().detailLine())
                    if (ui.selectedId == updated.id)
                        selectSong(updated, ui.currentSinger)
                    editTarget = null
                }) { Text("Salva") }
            },
            dismissButton = {
                TextButton(onClick = { editTarget = null }) { Text("Annulla") }
            })
    }
}

// ------------------------------------------------------------------ CODA

@Composable
fun QueueScreen(ui: UiState, message: (String) -> Unit,
                selectSong: (Song, String) -> Unit,
                selectAndPlay: (Song, List<String>?, String) -> Unit) {
    val queue by Store.queue.collectAsState()
    val songs by Store.songs.collectAsState()
    val phoneTracks by PhoneMusic.tracks.collectAsState()

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
        .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        GlassCard {
            Text("Coda cantanti", style = MaterialTheme.typography.titleLarge)
            Text("Ogni cantante ha il suo brano con semitoni e tempo suoi: " +
                "quando lo chiami, tonalità e tempo si applicano da soli. " +
                "Riordina con ↑ ↓, segna chi ha già cantato.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedTextField(value = ui.singerInput,
                onValueChange = { ui.singerInput = it },
                label = { Text("Nome cantante") },
                modifier = Modifier.fillMaxWidth(), singleLine = true)
            if (songs.isEmpty() && phoneTracks.isEmpty() &&
                ui.ytResults.isEmpty())
                Text("Nessuna base: apri Telefono, Basi divise o YouTube.",
                style = MaterialTheme.typography.bodyMedium)
            songs.take(30).forEach { song ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CoverThumb(song, 40)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(song.title, style = MaterialTheme.typography.bodyLarge)
                        val sub = listOfNotNull(
                            song.artist.takeIf { it.isNotBlank() },
                            song.album.takeIf { it.isNotBlank() },
                        ).joinToString(" · ")
                        if (sub.isNotBlank()) Text(sub,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    OutlinedButton(onClick = {
                        Store.enqueue(ui.singerInput, song)
                        message("In coda: ${ui.singerInput.ifBlank { "Cantante" }} " +
                            "→ ${song.title}")
                    }) {
                        Icon(Icons.Filled.Add, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("Aggiungi", maxLines = 1, softWrap = false)
                    }
                }
            }
            if (phoneTracks.isNotEmpty()) {
                Text("Dal telefono (primi 30 recenti, cerca in Telefono " +
                    "per gli altri):", style = MaterialTheme.typography.bodyMedium)
                phoneTracks.take(30).forEach { song ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CoverThumb(song, 40)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(song.title,
                                style = MaterialTheme.typography.bodyLarge)
                            Text(listOfNotNull(
                                song.artist.takeIf { it.isNotBlank() },
                                song.folder.takeIf { it.isNotBlank() },
                                if (song.isVideo) "video" else null,
                            ).joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme
                                    .onSurfaceVariant)
                        }
                        OutlinedButton(onClick = {
                            Store.enqueue(ui.singerInput, song)
                            message("In coda: " +
                                ui.singerInput.ifBlank { "Cantante" } +
                                " → ${song.title}")
                        }) {
                            Icon(Icons.Filled.Add, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text("Aggiungi", maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
            if (ui.ytResults.isNotEmpty()) {
                Text("Da YouTube (ultimi risultati):",
                    style = MaterialTheme.typography.bodyMedium)
                ui.ytResults.take(20).forEach { result ->
                    val ytSong = YouTubeStore.songById("yt:${result.videoId}")
                        ?: result.toSong()
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CoverThumb(ytSong, 40)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(result.title,
                                style = MaterialTheme.typography.bodyLarge)
                            Text(listOfNotNull(
                                result.channel.takeIf { it.isNotBlank() },
                                if (result.durationSec > 0)
                                    fmtMs(result.durationSec * 1000) else null,
                            ).joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme
                                    .onSurfaceVariant)
                        }
                        OutlinedButton(onClick = {
                            val registered = YouTubeStore.remember(result)
                            Store.enqueue(ui.singerInput, registered)
                            message("In coda: " +
                                ui.singerInput.ifBlank { "Cantante" } +
                                " → ${registered.title}")
                        }) {
                            Icon(Icons.Filled.Add, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text("Aggiungi", maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    Store.setQueue(queue.map { it.copy(done = false) })
                    message("Coda riaperta: tutti da ricantare")
                }, enabled = queue.any { it.done }) {
                    Text("Riapri tutti", maxLines = 1, softWrap = false) }
                OutlinedButton(onClick = {
                    Store.setQueue(queue.filter { !it.done })
                    message("Rimossi chi ha già cantato")
                }, enabled = queue.any { it.done }) {
                    Text("Pulisci fatti", maxLines = 1, softWrap = false) }
                OutlinedButton(onClick = {
                    Store.setQueue(emptyList())
                    message("Coda svuotata")
                }, enabled = queue.isNotEmpty()) {
                    Text("Svuota coda", maxLines = 1, softWrap = false) }
            }
        }
        if (queue.isEmpty()) GlassCard {
            Text("Coda vuota: aggiungi il primo cantante qui sopra, da Telefono, Basi divise o YouTube.",
                style = MaterialTheme.typography.bodyLarge)
        }
        queue.forEachIndexed { index, entry ->
            val song = PhoneMusic.songById(entry.songId)
                ?: YouTubeStore.songById(entry.songId)
                        ?: Store.songById(entry.songId)
            GlassCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${index + 1}.", style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(10.dp))
                    if (song != null) {
                        CoverThumb(song, 44)
                        Spacer(Modifier.width(10.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(entry.singer + if (entry.done) " ✓ già cantato" else "",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (entry.done)
                                MaterialTheme.colorScheme.onSurfaceVariant
                            else MaterialTheme.colorScheme.onSurface)
                        Text(listOfNotNull(
                            song?.title ?: "(brano eliminato)",
                            song?.artist?.takeIf { it.isNotBlank() },
                            song?.album?.takeIf { it.isNotBlank() },
                        ).joinToString(" · "),
                            style = MaterialTheme.typography.bodyMedium)
                    }
                    IconButton(onClick = {
                        Store.setQueue(QueueLogic.move(queue, entry.id, -1))
                    }, enabled = index > 0) {
                        Icon(Icons.Filled.ArrowUpward, contentDescription = "Sposta su")
                    }
                    IconButton(onClick = {
                        Store.setQueue(QueueLogic.move(queue, entry.id, 1))
                    }, enabled = index < queue.lastIndex) {
                        Icon(Icons.Filled.ArrowDownward,
                            contentDescription = "Sposta giù")
                    }
                }
                Stepper("Semitoni",
                    (if (entry.semitones > 0) "+" else "") + entry.semitones,
                    onMinus = { Store.setQueue(queue.map {
                        if (it.id == entry.id) it.copy(
                            semitones = (it.semitones - 1).coerceAtLeast(-12)) else it }) },
                    onPlus = { Store.setQueue(queue.map {
                        if (it.id == entry.id) it.copy(
                            semitones = (it.semitones + 1).coerceAtMost(12)) else it }) })
                Stepper("Tempo", "${entry.tempoPercent}%",
                    onMinus = { Store.setQueue(queue.map {
                        if (it.id == entry.id) it.copy(
                            tempoPercent = (it.tempoPercent - 5).coerceAtLeast(50))
                        else it }) },
                    onPlus = { Store.setQueue(queue.map {
                        if (it.id == entry.id) it.copy(
                            tempoPercent = (it.tempoPercent + 5).coerceAtMost(150))
                        else it }) })
                @OptIn(ExperimentalLayoutApi::class)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        if (song == null) {
                            message("Brano non più disponibile")
                        } else {
                            Store.setQueue(QueueLogic.markDone(queue, entry.id))
                            val tuned = song.copy(semitones = entry.semitones,
                                tempoPercent = entry.tempoPercent)
                            Store.updateSong(tuned)
                            selectAndPlay(tuned, null, entry.singer)
                            ui.tab = Tab.LIVE
                            message("🎤 Tocca a ${entry.singer}: ${tuned.title}")
                        }
                    }, enabled = song != null) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("Canta ora", maxLines = 1, softWrap = false)
                    }
                    OutlinedButton(onClick = {
                        Store.setQueue(queue.map {
                            if (it.id == entry.id) it.copy(done = !it.done) else it })
                    }) { Text(if (entry.done) "Da ricantare" else "Segna fatto",
                        maxLines = 1, softWrap = false) }
                    OutlinedButton(onClick = {
                        Store.setQueue(queue.filter { it.id != entry.id })
                    }) {
                        Icon(Icons.Filled.Delete, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("Rimuovi", maxLines = 1, softWrap = false)
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

// ---------------------------------------------------------------- USCITE

fun qrBitmap(text: String, size: Int = 512): Bitmap? = runCatching {
    val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size)
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    for (x in 0 until size) for (y in 0 until size)
        bmp.setPixel(x, y, if (matrix[x, y]) android.graphics.Color.BLACK
            else android.graphics.Color.WHITE)
    bmp
}.getOrNull()

@Composable
fun OutputsScreen(ui: UiState, message: (String) -> Unit,
                  refreshServerState: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val phoneTracks by PhoneMusic.tracks.collectAsState()
    val song = PhoneMusic.songById(ui.selectedId)
        ?: YouTubeStore.songById(ui.selectedId)
        ?: ui.selectedSong?.takeIf { it.id == ui.selectedId }
        ?: Store.songById(ui.selectedId)
    val serverRunning by Outputs.serverRunning.collectAsState()
    val serverUrl by Outputs.serverUrl.collectAsState()
    val renderers by Outputs.renderers.collectAsState()
    val discovering by Outputs.discovering.collectAsState()
    val prepared by Outputs.preparedFile.collectAsState()
    val preparedLabel by Outputs.preparedLabel.collectAsState()
    var prepareProgress by remember { mutableStateOf<Float?>(null) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
        .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {

        GlassCard {
            Text("Uscita TV: come funziona davvero",
                style = MaterialTheme.typography.titleLarge)
            Text("• Server locale QR: la TV/PC apre una pagina dal telefono " +
                "(stessa Wi-Fi) con brano + testo sincronizzato. Buffer " +
                "1–5 s a seconda della TV.\n" +
                "• DLNA/UPnP: il telefono manda il file alla smart TV " +
                "(es. Hisense VIDAA) e le dice Play. Buffer 2–8 s.\n" +
                "• Google Cast: NON incluso in v1 (SDK Cast non disponibile " +
                "nell'ambiente di build): usa pagina QR nel browser TV, " +
                "DLNA, mirroring di sistema o HDMI.\n" +
                "• Tonalità: sulle basi audio live è realtime sul telefono; " +
                "verso TV/DLNA il pitch va nel file preparato qui sotto " +
                "(trasposto sul telefono prima dello stream).\n" +
                "• Il microfono resta sul telefono e non entra nello " +
                "stream: la TV fa da schermo/cassa della base, la voce " +
                "esce dal telefono o da una cassa collegata al telefono.\n" +
                "• Nessuna sincronia perfetta promessa: testo e audio TV " +
                "seguono l'orologio del lettore TV.",
                style = MaterialTheme.typography.bodyMedium)
        }

        // File trasposto preparato
        GlassCard {
            Text("File per la TV (pitch applicato)",
                style = MaterialTheme.typography.titleLarge)
            if (song == null) Text("Seleziona un brano in Live/Libreria.",
                style = MaterialTheme.typography.bodyMedium)
            else {
                Text("Brano: ${song.title} · ${song.semitones} semitoni · " +
                    "${song.tempoPercent}% tempo" +
                    if (song.isVideo) " · video: verrà preparato solo l'audio trasposto"
                    else "",
                    style = MaterialTheme.typography.bodyMedium)
                if (prepared != null) Text("✓ ${preparedLabel ?: "File preparato"} " +
                    "(${(prepared!!.length() / 1024 / 1024.0).let {
                        "%.1f".format(it) }} MB WAV): server e DLNA servono questo.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary)
                prepareProgress?.let { p ->
                    LinearProgressIndicator(progress = { p.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth())
                    Text("Preparazione ${(p * 100).toInt()}%…",
                        style = MaterialTheme.typography.bodySmall)
                }
                @OptIn(ExperimentalLayoutApi::class)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        prepareProgress = 0f
                        scope.launch {
                            try {
                                val out = File(ctx.cacheDir,
                                    "karaoke-tv-${song.id}.wav")
                                withContext(Dispatchers.IO) {
                                    // YouTube: prima completa la cache
                                    // temporanea (dichiarato), poi
                                    // traspone dal file completo.
                                    val source = if (song.isYouTubeTrack)
                                        MediaSource.FileSource(
                                            YouTubeEngine.ensureComplete(
                                                ctx, song) { p ->
                                                scope.launch {
                                                    prepareProgress = p * 0.5f
                                                }
                                            })
                                    else song.mediaSource()
                                    LiveEngine.prepareTransposed(
                                        song, source,
                                        Store.guideOf(song),
                                        song.semitones, song.tempoPercent, out) { p ->
                                        scope.launch { prepareProgress = p }
                                    }
                                }
                                Outputs.preparedFile.value = out
                                Outputs.preparedLabel.value =
                                    "\"${song.title}\" ${song.semitones} st, " +
                                        "${song.tempoPercent}%"
                                refreshServerState()
                                message("File TV pronto: server/DLNA lo servono già")
                            } catch (e: Exception) {
                                ui.lastError = "Preparazione fallita: ${e.message}"
                                AppState.addLog("Preparazione TV fallita: ${e.message}")
                            } finally { prepareProgress = null }
                        }
                    }, enabled = prepareProgress == null) {
                        Text("Prepara file trasposto per TV",
                            maxLines = 1, softWrap = false)
                    }
                    if (prepared != null) OutlinedButton(onClick = {
                        Outputs.preparedFile.value = null
                        Outputs.preparedLabel.value = null
                        refreshServerState()
                        message("Torno al file originale per server/DLNA")
                    }) { Text("Usa originale", maxLines = 1, softWrap = false) }
                }
                if (song.isYouTubeTrack) Text(
                    "Base YouTube in cache temporanea: verso TV/DLNA " +
                        "va il file trasposto preparato qui (se la cache " +
                        "non è completa, viene completata prima, con " +
                        "progresso). Il microfono resta sul telefono.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (song.isPhoneTrack) Text(
                    "Brano del telefono senza copia: verso TV/DLNA va " +
                        "questo file trasposto preparato (l'URI MediaStore " +
                        "non si serve in rete). Preparalo qui sotto.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("Il WAV è grande (~10 MB/minuto): è il prezzo del pitch " +
                    "già applicato senza ricompressione. Su Wi-Fi locale va bene.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        // Server locale QR
        GlassCard {
            Text("Server locale con QR (browser TV/PC)",
                style = MaterialTheme.typography.titleLarge)
            Text("Stessa Wi-Fi del telefono. Nessuna password: chi è sulla " +
                "rete può aprire la pagina finché il server è attivo.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (serverRunning && serverUrl != null) {
                val bmp = remember(serverUrl) { qrBitmap(serverUrl!!) }
                if (bmp != null) Image(bitmap = bmp.asImageBitmap(),
                    contentDescription = "QR indirizzo server locale",
                    modifier = Modifier.size(220.dp).align(Alignment.CenterHorizontally))
                Text(serverUrl!!, style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold)
                Text("Inquadra il QR col telefono della TV, oppure digita " +
                    "l'indirizzo nel browser della TV/PC. Se il browser " +
                    "blocca l'autoplay, premi Play sulla pagina.",
                    style = MaterialTheme.typography.bodyMedium)
            }
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    if (serverRunning) {
                        Outputs.stopServer()
                        message("Server locale fermato")
                    } else {
                        refreshServerState()
                        val url = Outputs.startServer()
                        if (url == null) {
                            ui.lastError = "Server non avviato: controlla di " +
                                "essere su Wi-Fi locale (log in Aspetto)"
                        } else message("Server attivo: $url")
                    }
                }) {
                    Icon(Icons.Filled.Tv, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(if (serverRunning) "Ferma server" else "Avvia server QR",
                        maxLines = 1, softWrap = false)
                }
                if (serverUrl != null) {
                    OutlinedButton(onClick = {
                        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE)
                            as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText(
                            "KaraokeLibera TV", serverUrl))
                        message("Indirizzo copiato")
                    }) {
                        Icon(Icons.Filled.ContentCopy, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("Copia indirizzo", maxLines = 1, softWrap = false)
                    }
                    OutlinedButton(onClick = {
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT,
                                "KaraokeLibera TV: $serverUrl")
                        }
                        runCatching {
                            ctx.startActivity(Intent.createChooser(
                                send, "Invia indirizzo TV"))
                        }.onFailure { message("Condivisione fallita: ${it.message}") }
                    }) {
                        Icon(Icons.Filled.Share, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("Condividi", maxLines = 1, softWrap = false)
                    }
                }
            }
        }

        // DLNA
        GlassCard {
            Text("DLNA / UPnP (smart TV, Hisense VIDAA)",
                style = MaterialTheme.typography.titleLarge)
            Text("La TV deve essere accesa, sulla stessa Wi-Fi, con " +
                "DLNA/UPnP attivo (su VIDAA spesso in Impostazioni → " +
                "Rete/Condivisione). Il server locale deve essere attivo: " +
                "la TV scarica il file dal telefono.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button(onClick = {
                scope.launch {
                    val found = withContext(Dispatchers.IO) { Outputs.discover(ctx) }
                    if (found.isEmpty()) message(
                        "Nessuna TV DLNA trovata: accesa? stessa Wi-Fi? " +
                            "DLNA attivo? Dettagli nel log (Aspetto)")
                    else message("Trovate ${found.size} TV/renderer DLNA")
                }
            }, enabled = !discovering) {
                Icon(Icons.Filled.Refresh, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text(if (discovering) "Cerco TV…" else "Cerca TV DLNA",
                    maxLines = 1, softWrap = false)
            }
            renderers.forEach { r ->
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(r.name, style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold)
                    Text(listOf(r.manufacturer, r.model)
                        .filter { it.isNotBlank() }.joinToString(" "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    @OptIn(ExperimentalLayoutApi::class)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            if (song == null) {
                                message("Seleziona prima un brano")
                                return@Button
                            }
                            if (!serverRunning) {
                                refreshServerState()
                                if (Outputs.startServer() == null) {
                                    ui.lastError = "Server locale non avviabile " +
                                        "(Wi-Fi?): DLNA ne ha bisogno"
                                    return@Button
                                }
                            }
                            refreshServerState()
                            scope.launch {
                                val err = withContext(Dispatchers.IO) {
                                    Outputs.pushToRenderer(r, song.title,
                                        song.artist,
                                        song.isVideo && prepared == null)
                                }
                                if (err == null) message(
                                    "Inviato a ${r.name}: buffer TV qualche secondo")
                                else {
                                    ui.lastError = err
                                    AppState.addLog("DLNA push: $err")
                                }
                            }
                        }) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text("Manda brano e Play", maxLines = 1, softWrap = false)
                        }
                        OutlinedButton(onClick = {
                            scope.launch {
                                val err = withContext(Dispatchers.IO) {
                                    Outputs.soapAction(r, "Pause", soapPause())
                                }
                                message(err ?: "Pausa inviata a ${r.name}")
                            }
                        }) { Text("Pausa TV", maxLines = 1, softWrap = false) }
                        OutlinedButton(onClick = {
                            scope.launch {
                                val err = withContext(Dispatchers.IO) {
                                    Outputs.soapAction(r, "Play", soapPlay())
                                }
                                message(err ?: "Play inviato a ${r.name}")
                            }
                        }) { Text("Play TV", maxLines = 1, softWrap = false) }
                        OutlinedButton(onClick = {
                            scope.launch {
                                val err = withContext(Dispatchers.IO) {
                                    Outputs.soapAction(r, "Stop", soapStop())
                                }
                                message(err ?: "Stop inviato a ${r.name}")
                            }
                        }) { Text("Stop TV", maxLines = 1, softWrap = false) }
                    }
                }
            }
        }

        // Cast / mirroring / HDMI
        GlassCard {
            Text("Google Cast, mirroring, HDMI",
                style = MaterialTheme.typography.titleLarge)
            Text("Google Cast non è incluso in v1: l'SDK Cast non è " +
                "disponibile nell'ambiente di build e richiede i servizi " +
                "Google. Alternative che funzionano già: pagina QR nel " +
                "browser della TV (anche Google TV), DLNA qui sopra, " +
                "mirroring dello schermo di sistema (se telefono e TV lo " +
                "supportano: latenza 100–500 ms, testo e audio insieme), " +
                "oppure cavo/adattatore HDMI (latenza minima, sync migliore).",
                style = MaterialTheme.typography.bodyMedium)
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    val intents = listOf(
                        Intent(Settings.ACTION_CAST_SETTINGS),
                        Intent(Settings.ACTION_DISPLAY_SETTINGS),
                    )
                    var opened = false
                    for (i in intents) {
                        if (runCatching { ctx.startActivity(i) }.isSuccess) {
                            opened = true; break
                        }
                    }
                    if (!opened) message("Impostazioni Cast non apribili su " +
                        "questo telefono: cerca \"Trasmetti\" nelle impostazioni")
                    else AppState.addLog("Aperte impostazioni Cast/mirroring di sistema")
                }) {
                    Icon(Icons.Filled.Cast, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Mirroring/Cast di sistema", maxLines = 1, softWrap = false)
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

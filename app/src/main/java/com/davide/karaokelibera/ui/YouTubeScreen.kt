package com.davide.karaokelibera.ui

import android.content.ClipboardManager
import android.content.Context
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.OndemandVideo
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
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
import com.davide.karaokelibera.core.Song
import com.davide.karaokelibera.core.Store
import com.davide.karaokelibera.core.YtPhase
import com.davide.karaokelibera.core.YtResult
import com.davide.karaokelibera.core.YouTubeEngine
import com.davide.karaokelibera.core.YouTubeLogic
import com.davide.karaokelibera.core.YouTubeStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Scheda YouTube (v1.3.0): cerca basi karaoke, incolla/apri/condividi
 * un link, tocca Play e canti in Live con semitoni/tempo realtime.
 * Disclaimer sempre visibile in testa alla scheda.
 */
@Composable
fun YouTubeScreen(
    ui: UiState,
    message: (String) -> Unit,
    selectAndPlay: (Song, List<String>?, String) -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val ytState by YouTubeEngine.state.collectAsState()
    val known by YouTubeStore.songs.collectAsState()
    var link by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var cacheBytes by remember {
        mutableStateOf(YouTubeEngine.cacheSizeBytes(ctx))
    }

    fun playResult(result: YtResult, queueFromResults: Boolean) {
        if (result.isLive) {
            message("È una diretta: scegli la base già pubblicata, " +
                "tonalità/tempo non vanno sul live")
            return
        }
        val song = YouTubeStore.remember(result)
        val ids = if (queueFromResults && ui.ytResults.isNotEmpty())
            ui.ytResults.map { "yt:${it.videoId}" } else null
        selectAndPlay(song, ids, ui.singerInput.ifBlank { ui.currentSinger })
        ui.tab = Tab.LIVE
    }

    fun doSearch() {
        val text = ui.ytQuery.trim()
        if (text.isBlank()) {
            message("Scrivi titolo/artista da cercare")
            return
        }
        // Se è un link, aprilo direttamente invece di cercare.
        YouTubeLogic.extractVideoId(text)?.let { id ->
            playResult(YtResult(id, "Base YouTube", "", 0, null), false)
            return
        }
        val query = YouTubeLogic.buildSearchQuery(text, ui.ytKaraokeOnly)
        searching = true
        ui.lastError = null
        scope.launch {
            try {
                val results = withContext(Dispatchers.IO) {
                    YouTubeEngine.search(query)
                }
                ui.ytResults.clear()
                ui.ytResults.addAll(results)
                if (results.isEmpty())
                    message("YouTube: nessun risultato per \"$text\"")
                else message("YouTube: ${results.size} basi trovate")
            } catch (e: Exception) {
                ui.lastError = "YouTube: ${e.message}"
                message("YouTube: ${e.message}")
            } finally { searching = false }
        }
    }

    fun openLink(raw: String) {
        val id = YouTubeLogic.extractVideoId(raw)
        if (id == null) {
            message("Link YouTube non riconosciuto: incolla un link " +
                "youtube.com/watch, youtu.be o shorts")
            return
        }
        playResult(YtResult(id, "Base YouTube", "", 0, null), false)
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
        .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {

        // Disclaimer sempre visibile (richiesta Davide).
        GlassCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.OndemandVideo, contentDescription = null,
                    modifier = Modifier.size(28.dp),
                    tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(10.dp))
                Text("Basi karaoke da YouTube",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold)
            }
            Text("⚠ Uso personale: riproduci solo contenuti tuoi o " +
                "con licenza e rispetta i termini di YouTube e i " +
                "diritti degli autori. Nessun account, nessun cookie, " +
                "nessun bypass DRM/età/regione/Premium: se YouTube " +
                "chiede login o verifica, l'errore viene mostrato. " +
                "L'estrattore (NewPipeExtractor) può smettere di " +
                "funzionare se YouTube cambia le sue firme: in quel " +
                "caso servirà un aggiornamento dell'app.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error)
            Text("Come suona davvero: streaming progressivo in cache " +
                "temporanea a blocchi — parte dopo i primi blocchi, " +
                "senza aspettare il download completo; il resto arriva " +
                "in background. Non è un download in libreria: cache " +
                "max ~500 MB, svuotabile qui sotto. Semitoni e tempo " +
                "in tempo reale in Live, seek con breve buffering " +
                "fuori dalla parte già scaricata.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        GlassCard {
            Text("Cerca una base", style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(value = ui.ytQuery,
                onValueChange = { ui.ytQuery = it },
                label = { Text("Titolo e/o artista") },
                leadingIcon = { Icon(Icons.Filled.Search,
                    contentDescription = null) },
                modifier = Modifier.fillMaxWidth(), singleLine = true)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Solo basi karaoke",
                        style = MaterialTheme.typography.bodyLarge)
                    Text("Aggiunge \"karaoke base strumentale\" alla ricerca",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = ui.ytKaraokeOnly, onCheckedChange = {
                    ui.ytKaraokeOnly = it
                })
            }
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { doSearch() }, enabled = !searching) {
                    Icon(Icons.Filled.Search, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(if (searching) "Cerco…" else "Cerca su YouTube",
                        maxLines = 1, softWrap = false)
                }
                listOf("karaoke", "base strumentale", "karaoke con testo")
                    .forEach { suggestion ->
                        FilterChip(selected = false, onClick = {
                            ui.ytQuery = (ui.ytQuery.trim() + " " +
                                suggestion).trim()
                        }, label = {
                            Text("+ $suggestion", maxLines = 1,
                                softWrap = false)
                        })
                    }
            }
            if (searching) LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = ui.singerInput,
                onValueChange = { ui.singerInput = it },
                label = { Text("Nome cantante per la coda") },
                modifier = Modifier.fillMaxWidth(), singleLine = true)
        }

        GlassCard {
            Text("Oppure apri un link",
                style = MaterialTheme.typography.titleLarge)
            Text("Incolla un link YouTube, oppure condividilo a " +
                "KaraokeLibera dall'app YouTube/browser: parte in Live " +
                "con tonalità e tempo regolabili.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedTextField(value = link,
                onValueChange = { link = it },
                label = { Text("Link YouTube") },
                modifier = Modifier.fillMaxWidth(), singleLine = true)
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { openLink(link) },
                    enabled = link.isNotBlank()) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Apri e canta", maxLines = 1, softWrap = false)
                }
                OutlinedButton(onClick = {
                    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE)
                        as ClipboardManager
                    val text = cm.primaryClip
                        ?.takeIf { it.itemCount > 0 }
                        ?.getItemAt(0)?.coerceToText(ctx)?.toString()
                    if (text.isNullOrBlank()) {
                        message("Appunti vuoti: copia prima il link")
                    } else {
                        link = text
                        openLink(text)
                    }
                }) {
                    Icon(Icons.Filled.ContentPaste, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Incolla dagli appunti", maxLines = 1,
                        softWrap = false)
                }
            }
        }

        // Stato streaming/cache della base corrente.
        if (ytState.songId != null) {
            GlassCard {
                Text("Streaming in corso",
                    style = MaterialTheme.typography.titleLarge)
                Text(when (ytState.phase) {
                    YtPhase.ANALISI -> "Analisi video e scelta audio…"
                    YtPhase.BUFFERING ->
                        "Buffering: primi blocchi in cache temporanea…"
                    YtPhase.STREAMING ->
                        "In riproduzione, resto in arrivo in background."
                    YtPhase.COMPLETA -> "Cache temporanea completa."
                    YtPhase.ERRORE -> "Errore: ${ytState.error ?: ""}"
                    null -> ""
                }, style = MaterialTheme.typography.bodyMedium)
                if (ytState.totalBytes > 0) {
                    LinearProgressIndicator(
                        progress = { ytState.percent / 100f },
                        modifier = Modifier.fillMaxWidth())
                    Text("Cache ${ytState.percent}% · " +
                        "%.1f".format(ytState.downloadedBytes / 1048576.0) +
                        " MB su " +
                        "%.1f".format(ytState.totalBytes / 1048576.0) +
                        " MB" +
                        (if (ytState.formatLabel.isNotBlank())
                            " · ${ytState.formatLabel}" else ""),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                OutlinedButton(onClick = { ui.tab = Tab.LIVE }) {
                    Text("Vai in Live (tonalità/tempo/testo)",
                        maxLines = 1, softWrap = false)
                }
            }
        }

        if (ui.ytResults.isNotEmpty()) {
            Text("Risultati (${ui.ytResults.size})",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold)
            ui.ytResults.forEach { result ->
                val song = YouTubeStore.songById("yt:${result.videoId}")
                    ?: result.toSong()
                GlassCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CoverThumb(song, 64)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(result.title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold)
                            Text(listOfNotNull(
                                result.channel.takeIf { it.isNotBlank() },
                                if (result.durationSec > 0)
                                    fmtMs(result.durationSec * 1000)
                                else null,
                                if (result.isLive) "DIRETTA" else null,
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
                    }
                    @OptIn(ExperimentalLayoutApi::class)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { playResult(result, true) },
                            enabled = !result.isLive) {
                            Icon(Icons.Filled.PlayArrow,
                                contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Canta ora", maxLines = 1, softWrap = false)
                        }
                        OutlinedButton(onClick = {
                            val registered = YouTubeStore.remember(result)
                            Store.enqueue(ui.singerInput, registered)
                            message("In coda: " +
                                ui.singerInput.ifBlank { "Cantante" } +
                                " → ${registered.title}")
                        }, enabled = !result.isLive) {
                            Icon(Icons.AutoMirrored.Filled.QueueMusic,
                                contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("In coda", maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
        } else if (known.isNotEmpty()) {
            Text("Basi YouTube già usate",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold)
            known.take(20).forEach { song ->
                GlassCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CoverThumb(song, 52)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(song.title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold)
                            Text(listOfNotNull(
                                song.artist.takeIf { it.isNotBlank() },
                                if (song.durationMs > 0)
                                    fmtMs(song.durationMs) else null,
                                if (song.semitones != 0)
                                    "${if (song.semitones > 0) "+" else ""}" +
                                        "${song.semitones} st" else null,
                            ).joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme
                                    .onSurfaceVariant)
                        }
                    }
                    @OptIn(ExperimentalLayoutApi::class)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            selectAndPlay(song, null,
                                ui.singerInput.ifBlank { ui.currentSinger })
                            ui.tab = Tab.LIVE
                        }) {
                            Icon(Icons.Filled.PlayArrow,
                                contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Canta ora", maxLines = 1, softWrap = false)
                        }
                        OutlinedButton(onClick = {
                            Store.enqueue(ui.singerInput, song)
                            message("In coda: " +
                                ui.singerInput.ifBlank { "Cantante" } +
                                " → ${song.title}")
                        }) {
                            Icon(Icons.AutoMirrored.Filled.QueueMusic,
                                contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("In coda", maxLines = 1, softWrap = false)
                        }
                        OutlinedButton(onClick = {
                            Store.deleteSong(song)
                            message("Dimenticata \"${song.title}\" " +
                                "(cache temporanea a parte)")
                        }) {
                            Icon(Icons.Filled.Delete,
                                contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Dimentica", maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
        }

        GlassCard {
            Text("Cache temporanea",
                style = MaterialTheme.typography.titleLarge)
            Text("Audio YouTube in cache: " +
                "%.1f".format(cacheBytes / 1048576.0) +
                " MB (tetto ~500 MB, le più vecchie vengono rimosse " +
                "da sole). Non è una libreria permanente e Android " +
                "può svuotarla: le basi restano su YouTube.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton(onClick = {
                scope.launch {
                    val freed = withContext(Dispatchers.IO) {
                        YouTubeEngine.clearCache(ctx)
                    }
                    cacheBytes = YouTubeEngine.cacheSizeBytes(ctx)
                    message("Cache svuotata: " +
                        "%.1f".format(freed / 1048576.0) +
                        " MB liberati (tranne quella in uso)")
                }
            }) {
                Icon(Icons.Filled.Delete, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("Svuota cache YouTube", maxLines = 1, softWrap = false)
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

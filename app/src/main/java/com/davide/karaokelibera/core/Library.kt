package com.davide.karaokelibera.core

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.davide.karaokelibera.AppState
import com.davide.karaokelibera.meta.MetaReader
import com.davide.karaokelibera.meta.MusicMeta
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** Brano in libreria: base audio o video karaoke, copiato in locale. */
data class Song(
    val id: String,
    val title: String,
    val artist: String,
    val fileName: String,          // dentro filesDir/library
    val guideFileName: String?,    // voce guida opzionale
    val isVideo: Boolean,
    val durationMs: Long,
    val origin: String,
    val lyricsOffsetMs: Long = 0L,
    val semitones: Int = 0,
    val tempoPercent: Int = 100,
    val guideGain: Float = 0.25f,
    // Metadati musicali v1.1.0 (tag file / handoff suite / nome file).
    val album: String = "",
    val year: String = "",
    val track: String = "",
    val genre: String = "",
    val coverFileName: String? = null,  // dentro filesDir/library
    val addedAtMs: Long = 0L,           // per ordinamento "Recenti"
    // Musica sul telefono v1.2.0: riferimento MediaStore, NESSUNA copia.
    // fileName resta vuoto; si suona dall'URI content:// originale.
    val externalUri: String? = null,
    val folder: String = "",
    val sizeBytes: Long = 0L,
    val modifiedMs: Long = 0L,
    val mimeType: String = "",
    val isMusic: Boolean = true,
    val albumId: Long = 0L,
    // YouTube karaoke v1.3.0: nessuna copia in libreria, audio solo in
    // cache temporanea progressiva (vedi core/YouTube.kt).
    val youtubeId: String? = null,
    val thumbnailUrl: String? = null,
) {
    val isPhoneTrack: Boolean get() = externalUri != null
    val isYouTubeTrack: Boolean get() = youtubeId != null
    fun meta(): MusicMeta = MusicMeta(title, artist, album, year, track, genre)
}

/** Metadati suggeriti dall'handoff suite (extra opzionali, v1.1.0). */
data class MetaHints(
    val album: String? = null,
    val year: String? = null,
    val track: String? = null,
    val genre: String? = null,
    val coverUri: Uri? = null,
)

/** Ordinamenti libreria (logica pura, testabile off-phone). */
enum class SongSort(val label: String) {
    RECENTI("Recenti"), ARTISTA("Artista"), TITOLO("Titolo"),
    ALBUM("Album"), ANNO("Anno"),
}

object LibraryLogic {
    fun sort(songs: List<Song>, by: SongSort): List<Song> = when (by) {
        SongSort.RECENTI -> songs.sortedByDescending { it.addedAtMs }
        SongSort.ARTISTA -> songs.sortedWith(
            compareBy({ it.artist.lowercase().ifBlank { "\uFFFF" } },
                { it.title.lowercase() }))
        SongSort.TITOLO -> songs.sortedBy { it.title.lowercase() }
        SongSort.ALBUM -> songs.sortedWith(
            compareBy({ it.album.lowercase().ifBlank { "\uFFFF" } },
                { it.track.toIntOrNull() ?: Int.MAX_VALUE },
                { it.title.lowercase() }))
        SongSort.ANNO -> songs.sortedWith(
            compareByDescending<Song> { it.year.toIntOrNull() ?: -1 }
                .thenBy { it.title.lowercase() })
    }

    /** Ricerca su artista/titolo/album/genere/anno (tutti i termini). */
    fun search(songs: List<Song>, query: String): List<Song> {
        val terms = query.lowercase().split(Regex("\\s+"))
            .filter { it.isNotBlank() }
        if (terms.isEmpty()) return songs
        return songs.filter { song ->
            val hay = listOf(song.title, song.artist, song.album,
                song.genre, song.year).joinToString(" ").lowercase()
            val words = hay.split(Regex("[^\\p{L}\\p{N}]+"))
                .filter { it.isNotBlank() }
            // Ogni termine: prefisso di una parola, oppure sottostringa
            // se è lungo almeno 4 caratteri (niente falsi positivi da
            // termini di una lettera, es. "album b").
            terms.all { term ->
                words.any { it.startsWith(term) } ||
                    (term.length >= 4 && hay.contains(term))
            }
        }
    }
}

/** Voce della coda cantanti: chi canta, cosa, con che tonalità/tempo. */
data class QueueEntry(
    val id: String,
    val singer: String,
    val songId: String,
    val semitones: Int = 0,
    val tempoPercent: Int = 100,
    val done: Boolean = false,
)

/** Logica pura della coda (testabile off-phone). */
object QueueLogic {
    fun move(list: List<QueueEntry>, id: String, delta: Int): List<QueueEntry> {
        val i = list.indexOfFirst { it.id == id }
        if (i < 0) return list
        val j = (i + delta).coerceIn(0, list.lastIndex)
        if (i == j) return list
        val out = list.toMutableList()
        val e = out.removeAt(i); out.add(j, e)
        return out
    }
    /** Prossimo da cantare: prima voce non fatta. */
    fun next(list: List<QueueEntry>): QueueEntry? = list.firstOrNull { !it.done }
    fun markDone(list: List<QueueEntry>, id: String): List<QueueEntry> =
        list.map { if (it.id == id) it.copy(done = true) else it }
}

/**
 * Libreria + coda persistenti (JSON in filesDir). I file vengono copiati
 * in streaming in filesDir/library: niente caricamento intero in RAM,
 * niente dipendenza dai permessi URI dopo l'importazione.
 */
object Store {
    val songs = MutableStateFlow<List<Song>>(emptyList())
    val queue = MutableStateFlow<List<QueueEntry>>(emptyList())
    private lateinit var libDir: File
    private lateinit var storeFile: File
    private var ready = false

    @Synchronized
    fun init(ctx: Context) {
        if (ready) return
        ready = true
        libDir = File(ctx.filesDir, "library").apply { mkdirs() }
        storeFile = File(ctx.filesDir, "karaokelibera_store.json")
        runCatching {
            if (storeFile.exists()) {
                val root = JSONObject(storeFile.readText())
                val sa = root.optJSONArray("songs") ?: JSONArray()
                songs.value = (0 until sa.length()).map { i ->
                    val o = sa.getJSONObject(i)
                    Song(
                        id = o.getString("id"), title = o.optString("title"),
                        artist = o.optString("artist"),
                        fileName = o.getString("file"),
                        guideFileName = o.optString("guide").ifBlank { null },
                        isVideo = o.optBoolean("video"),
                        durationMs = o.optLong("durationMs"),
                        origin = o.optString("origin"),
                        lyricsOffsetMs = o.optLong("offsetMs"),
                        semitones = o.optInt("semitones"),
                        tempoPercent = o.optInt("tempo", 100),
                        guideGain = o.optDouble("guideGain", 0.25).toFloat(),
                        album = o.optString("album"),
                        year = o.optString("year"),
                        track = o.optString("track"),
                        genre = o.optString("genre"),
                        coverFileName = o.optString("cover").ifBlank { null },
                        // Brani vecchi senza addedAt: data del file locale.
                        addedAtMs = o.optLong("addedAt").takeIf { it > 0 }
                            ?: File(libDir, o.getString("file")).lastModified(),
                    )
                }.filter { File(libDir, it.fileName).exists() }
                val qa = root.optJSONArray("queue") ?: JSONArray()
                queue.value = (0 until qa.length()).map { i ->
                    val o = qa.getJSONObject(i)
                    QueueEntry(
                        id = o.getString("id"), singer = o.optString("singer"),
                        songId = o.getString("songId"),
                        semitones = o.optInt("semitones"),
                        tempoPercent = o.optInt("tempo", 100),
                        done = o.optBoolean("done"),
                    )
                }.filter { e -> songs.value.any { it.id == e.songId } ||
                    // Coda cantanti con brani del telefono: restano anche
                    // prima della scansione MediaStore (permesso/tab).
                    // Idem basi YouTube (registro YouTubeStore).
                    e.songId.startsWith("phone:") ||
                    e.songId.startsWith("yt:") }
            }
            AppState.addLog("Libreria: ${songs.value.size} brani, coda ${queue.value.size} voci")
        }.onFailure { AppState.addLog("Lettura libreria fallita: ${it.message}") }
    }

    fun fileOf(song: Song): File =
        if (song.isPhoneTrack) File(libDir, "__telefono_senza_copia__")
        else if (song.isYouTubeTrack) File(libDir, "__youtube_cache_temporanea__")
        else File(libDir, song.fileName)
    fun guideOf(song: Song): File? = song.guideFileName?.let { File(libDir, it) }
    fun coverOf(song: Song): File? =
        song.coverFileName?.let { File(libDir, it) }?.takeIf { it.exists() }
    fun lyricsFile(song: Song): File = File(libDir,
        song.id.replace(Regex("[^A-Za-z0-9._-]"), "_") + ".lrc")
    fun songById(id: String?): Song? = songs.value.firstOrNull { it.id == id }

    @Synchronized
    private fun persist() {
        runCatching {
            val root = JSONObject()
            root.put("songs", JSONArray().apply {
                songs.value.forEach { s ->
                    put(JSONObject().apply {
                        put("id", s.id); put("title", s.title); put("artist", s.artist)
                        put("file", s.fileName); put("guide", s.guideFileName ?: "")
                        put("video", s.isVideo); put("durationMs", s.durationMs)
                        put("origin", s.origin); put("offsetMs", s.lyricsOffsetMs)
                        put("semitones", s.semitones); put("tempo", s.tempoPercent)
                        put("guideGain", s.guideGain.toDouble())
                        put("album", s.album); put("year", s.year)
                        put("track", s.track); put("genre", s.genre)
                        put("cover", s.coverFileName ?: "")
                        put("addedAt", s.addedAtMs)
                    })
                }
            })
            root.put("queue", JSONArray().apply {
                queue.value.forEach { e ->
                    put(JSONObject().apply {
                        put("id", e.id); put("singer", e.singer); put("songId", e.songId)
                        put("semitones", e.semitones); put("tempo", e.tempoPercent)
                        put("done", e.done)
                    })
                }
            })
            val tmp = File(storeFile.parentFile, "store.tmp")
            tmp.writeText(root.toString())
            tmp.renameTo(storeFile)
        }.onFailure { AppState.addLog("Salvataggio libreria fallito: ${it.message}") }
    }

    fun updateSong(song: Song) {
        if (song.isYouTubeTrack) {
            // Preferenze base YouTube: registro dedicato, niente
            // copia in libreria (audio solo in cache temporanea).
            YouTubeStore.update(song)
            return
        }
        if (song.isPhoneTrack) {
            // Preferenze per-brano del telefono: niente copia, niente
            // riscrittura dell'intera libreria importata.
            PhoneMusic.updateTrack(song)
            return
        }
        songs.value = songs.value.map { if (it.id == song.id) song else it }
        persist()
    }

    fun deleteSong(song: Song) {
        if (song.isYouTubeTrack) {
            YouTubeStore.forget(song.id)
            runCatching { lyricsFile(song).delete() }
            queue.value = queue.value.filter { it.songId != song.id }
            persist()
            AppState.addLog("YouTube: dimenticata base \"${song.title}\" (cache temporanea a parte)")
            return
        }
        if (song.isPhoneTrack) {
            // Mai cancellare il file originale del telefono da qui:
            // si rimuovono solo preferenze/testo/coda locali.
            PhoneMusic.forgetTrack(song.id)
            runCatching { lyricsFile(song).delete() }
            queue.value = queue.value.filter { it.songId != song.id }
            persist()
            AppState.addLog("Telefono: dimenticate preferenze di \"${song.title}\" (file originale intatto)")
            return
        }
        runCatching { fileOf(song).delete() }
        runCatching { guideOf(song)?.delete() }
        runCatching { song.coverFileName?.let { File(libDir, it).delete() } }
        runCatching { lyricsFile(song).delete() }
        songs.value = songs.value.filter { it.id != song.id }
        queue.value = queue.value.filter { it.songId != song.id }
        persist()
        AppState.addLog("Libreria: eliminato \"${song.title}\"")
    }

    fun setQueue(list: List<QueueEntry>) { queue.value = list; persist() }

    fun enqueue(singer: String, song: Song) {
        val e = QueueEntry(
            id = UUID.randomUUID().toString(),
            singer = singer.ifBlank { "Cantante" },
            songId = song.id, semitones = song.semitones,
            tempoPercent = song.tempoPercent,
        )
        setQueue(queue.value + e)
        AppState.addLog("Coda: ${e.singer} → \"${song.title}\" (${e.semitones} st, ${e.tempoPercent}%)")
    }

    /**
     * Importa un URI (file picker o handoff suite) copiandolo in
     * streaming. Errori mai silenziosi: eccezione con messaggio chiaro.
     * Da chiamare su dispatcher IO.
     */
    fun importUri(
        ctx: Context, uri: Uri, titleHint: String?, artistHint: String?,
        durationHintMs: Long, origin: String, guideUri: Uri?,
        hints: MetaHints = MetaHints(),
    ): Song {
        val displayName = queryName(ctx, uri)
        val mime = ctx.contentResolver.getType(uri) ?: ""
        val ext = displayName.substringAfterLast('.', "")
            .lowercase().takeIf { it.length in 2..5 }
            ?: when {
                mime.contains("mp4") -> "mp4"; mime.contains("mpeg") -> "mp3"
                mime.contains("wav") -> "wav"; mime.contains("ogg") -> "ogg"
                mime.contains("flac") -> "flac"; mime.startsWith("video") -> "mp4"
                else -> "audio"
            }
        val id = UUID.randomUUID().toString()
        val dest = File(libDir, "$id.$ext")
        copyStreaming(ctx, uri, dest)
        var guideName: String? = null
        if (guideUri != null) {
            val gExt = queryName(ctx, guideUri).substringAfterLast('.', "wav")
                .lowercase().takeIf { it.length in 2..5 } ?: "wav"
            val gDest = File(libDir, "$id-guide.$gExt")
            try {
                copyStreaming(ctx, guideUri, gDest)
                guideName = gDest.name
            } catch (e: Exception) {
                // Guida non fatale, ma mai silenziosa (lezione VideoLibera v1.0).
                AppState.addLog("Voce guida non importata (${e.message}): base importata senza guida")
                runCatching { gDest.delete() }
            }
        }
        // Metadati v1.1.0 dal file copiato (niente permessi URI residui):
        // tag ID3/Vorbis/MP4/WAV + retriever Android + fallback nome file.
        var duration = durationHintMs
        var isVideo = mime.startsWith("video")
        runCatching {
            val r = android.media.MediaMetadataRetriever()
            r.setDataSource(dest.absolutePath)
            val d = r.extractMetadata(
                android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            if (d > 0) duration = d
            if (r.extractMetadata(
                    android.media.MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) == "yes")
                isVideo = true
            r.release()
        }.onFailure { AppState.addLog("Durata non leggibile per $displayName: ${it.message}") }
        val fromFile = MetaReader.readFromFile(dest, displayName)
        // Priorità: extra handoff suite > tag del file > nome file.
        val hintMeta = MusicMeta(
            title = titleHint.orEmpty(), artist = artistHint.orEmpty(),
            album = hints.album.orEmpty(), year = hints.year.orEmpty(),
            track = hints.track.orEmpty(), genre = hints.genre.orEmpty(),
        )
        val meta = hintMeta.mergedOver(fromFile.meta)
        val finalTitle = meta.title.ifBlank {
            displayName.substringBeforeLast('.').trim() }
        // Copertina: extra COVER_URI dell'handoff, altrimenti incorporata.
        var coverName: String? = null
        if (hints.coverUri != null) {
            runCatching {
                val tmp = File(libDir, "$id-cover.tmp")
                copyStreaming(ctx, hints.coverUri, tmp)
                val bytes = tmp.readBytes()
                tmp.delete()
                val (shrunk, shrunkMime) = MetaReader.shrinkCover(
                    bytes, MetaReader.sniffImageMime(bytes))
                val saved = MetaReader.saveCover(libDir, shrunk, shrunkMime)
                // saveCover usa cover.jpg: rinomina per-brano in libreria.
                if (saved != null) {
                    val target = File(libDir, "$id-cover." +
                        saved.name.substringAfterLast('.'))
                    saved.renameTo(target)
                    coverName = target.name
                }
            }.onFailure {
                AppState.addLog("Copertina handoff non importata: ${it.message}")
            }
        }
        if (coverName == null && fromFile.cover != null) {
            val saved = MetaReader.saveCover(
                libDir, fromFile.cover, fromFile.coverMime)
            if (saved != null) {
                val target = File(libDir, "$id-cover." +
                    saved.name.substringAfterLast('.'))
                saved.renameTo(target)
                coverName = target.name
            }
        }
        val song = Song(
            id = id, title = finalTitle, artist = meta.artist,
            fileName = dest.name,
            guideFileName = guideName, isVideo = isVideo, durationMs = duration,
            origin = origin,
            album = meta.album, year = meta.year, track = meta.track,
            genre = meta.genre, coverFileName = coverName,
            addedAtMs = System.currentTimeMillis(),
        )
        songs.value = songs.value + song
        persist()
        AppState.addLog(
            "Importato \"${song.title}\"${if (meta.artist.isNotBlank()) " — ${meta.artist}" else ""} " +
                "(${if (isVideo) "video" else "audio"}, ${duration / 1000}s, " +
                "${dest.length() / 1024} KB, guida=${if (guideName != null) "sì" else "no"}, " +
                "metadati: ${fromFile.source}" +
                (meta.detailLine().takeIf { it.isNotBlank() }?.let { " · $it" } ?: "") +
                ", copertina=${if (coverName != null) "sì" else "no"}, da $origin)")
        return song
    }

    /** Attacca/sostituisce la voce guida di un brano già in libreria. */
    fun attachGuide(ctx: Context, song: Song, guideUri: Uri): Song {
        val gExt = queryName(ctx, guideUri).substringAfterLast('.', "wav")
            .lowercase().takeIf { it.length in 2..5 } ?: "wav"
        val gDest = File(libDir, "${song.id}-guide.$gExt")
        copyStreaming(ctx, guideUri, gDest)
        val updated = song.copy(guideFileName = gDest.name)
        updateSong(updated)
        AppState.addLog("Voce guida attaccata a \"${song.title}\"")
        return updated
    }

    private fun copyStreaming(ctx: Context, uri: Uri, dest: File) {
        val input = ctx.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("impossibile aprire il file (permesso URI scaduto?)")
        input.buffered(64 * 1024).use { ins ->
            dest.outputStream().buffered(64 * 1024).use { out ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = ins.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                }
            }
        }
        if (dest.length() == 0L) {
            dest.delete()
            throw IllegalStateException("file vuoto o illeggibile")
        }
    }

    private fun queryName(ctx: Context, uri: Uri): String {
        runCatching {
            ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
                val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (i >= 0 && c.moveToFirst()) c.getString(i)?.let { return it }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "brano"
    }
}

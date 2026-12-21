package com.davide.karaokelibera.core

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Size
import androidx.core.content.ContextCompat
import com.davide.karaokelibera.AppState
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject
import java.io.File
import java.text.Normalizer
import java.util.concurrent.ConcurrentHashMap

/** Ordinamenti della sezione "Musica sul telefono". */
enum class PhoneSort(val label: String) {
    RECENTI("Recenti"), ARTISTA("Artista"), TITOLO("Titolo"),
    ALBUM("Album"), CARTELLA("Cartella"), DURATA("Durata"),
}

enum class PhoneBrowse(val label: String) {
    BRANI("Brani"), ARTISTI("Artisti"), ALBUM("Album"), CARTELLE("Cartelle"),
}

data class PhoneScanResult(
    val audio: Int = 0,
    val video: Int = 0,
    val audioGranted: Boolean = false,
    val videoGranted: Boolean = false,
    val error: String? = null,
) {
    val total: Int get() = audio + video
}

/** Logica pura filtro/ricerca/ordinamento/gruppi (testabile off-phone). */
object PhoneMusicLogic {
    fun normalize(s: String): String = Normalizer.normalize(
        s.lowercase(), Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "")

    fun isLikelyShortRecording(song: Song): Boolean {
        if (song.isVideo) return false
        val folder = normalize(song.folder)
        val recordingFolder = listOf(
            "recording", "registraz", "voice recorder", "voicerecorder",
            "whatsapp voice", "note vocali", "audio recorder",
        ).any { folder.contains(it) }
        return when {
            song.durationMs in 1 until 30_000 -> true
            !song.isMusic && song.durationMs in 1 until 120_000 -> true
            recordingFolder && song.durationMs in 1 until 180_000 -> true
            else -> false
        }
    }

    fun filter(
        tracks: List<Song>,
        query: String,
        onlyAudio: Boolean,
        onlyVideo: Boolean,
        excludeShortRecordings: Boolean,
        groupField: PhoneBrowse?,
        groupValue: String?,
    ): List<Song> {
        val terms = normalize(query).split(Regex("\\s+"))
            .filter { it.isNotBlank() }
        return tracks.filter { song ->
            if (onlyAudio && song.isVideo) return@filter false
            if (onlyVideo && !song.isVideo) return@filter false
            if (excludeShortRecordings && isLikelyShortRecording(song))
                return@filter false
            if (groupField != null && !groupValue.isNullOrBlank()) {
                val value = groupValueOf(song, groupField)
                if (!value.equals(groupValue, ignoreCase = true))
                    return@filter false
            }
            if (terms.isEmpty()) true else {
                val hay = normalize(listOf(
                    song.title, song.artist, song.album, song.folder,
                    song.genre, song.year,
                    if (song.isVideo) "video" else "audio",
                ).joinToString(" "))
                terms.all { hay.contains(it) }
            }
        }
    }

    fun sort(tracks: List<Song>, by: PhoneSort): List<Song> = when (by) {
        PhoneSort.RECENTI -> tracks.sortedWith(
            compareByDescending<Song> { maxOf(it.modifiedMs, it.addedAtMs) }
                .thenBy { normalize(it.title) })
        PhoneSort.ARTISTA -> tracks.sortedWith(compareBy(
            { normalize(it.artist).ifBlank { "\uFFFF" } },
            { normalize(it.album) },
            { it.track.toIntOrNull() ?: Int.MAX_VALUE },
            { normalize(it.title) }))
        PhoneSort.TITOLO -> tracks.sortedBy { normalize(it.title) }
        PhoneSort.ALBUM -> tracks.sortedWith(compareBy(
            { normalize(it.album).ifBlank { "\uFFFF" } },
            { it.track.toIntOrNull() ?: Int.MAX_VALUE },
            { normalize(it.title) }))
        PhoneSort.CARTELLA -> tracks.sortedWith(compareBy(
            { normalize(it.folder).ifBlank { "\uFFFF" } },
            { normalize(it.title) }))
        PhoneSort.DURATA -> tracks.sortedByDescending { it.durationMs }
    }

    fun groupValueOf(song: Song, field: PhoneBrowse): String = when (field) {
        PhoneBrowse.ARTISTI -> song.artist.ifBlank { "Artista sconosciuto" }
        PhoneBrowse.ALBUM -> song.album.ifBlank { "Album sconosciuto" }
        PhoneBrowse.CARTELLE -> song.folder.ifBlank { "Cartella sconosciuta" }
        PhoneBrowse.BRANI -> song.title
    }

    /** Gruppi con conteggio, ordinati per nome. */
    fun groups(tracks: List<Song>, field: PhoneBrowse): List<Pair<String, Int>> =
        tracks.groupingBy { groupValueOf(it, field) }.eachCount()
            .entries.sortedBy { normalize(it.key) }
            .map { it.key to it.value }
}

/**
 * Musica già presente sul telefono (v1.2.0): scansione MediaStore di
 * audio e video musicali con permesso in contesto. NESSUNA copia dei
 * file: si suona dall'URI content:// originale, quindi niente spazio
 * duplicato e le modifiche esterne si vedono alla nuova scansione.
 *
 * Limite onesto: i brani offline dentro app di streaming (Amazon
 * Music, Spotify, YouTube Music...) sono protetti da DRM e NON sono
 * file MediaStore: non compaiono e non possono essere aperti da qui.
 * Compaiono i file veri sul telefono: MP3/FLAC/M4A/OGG/WAV, video
 * karaoke scaricati, basi in Download/Music ecc.
 *
 * Preferenze: globali (semitoni/tempo di partenza per tutti) + per
 * brano (salvate solo per i brani personalizzati, per URI MediaStore).
 */
object PhoneMusic {
    val tracks = MutableStateFlow<List<Song>>(emptyList())
    val scanning = MutableStateFlow(false)
    val lastScan = MutableStateFlow<PhoneScanResult?>(null)
    val globalSemitones = MutableStateFlow(0)
    val globalTempo = MutableStateFlow(100)

    private var prefsFile: File? = null
    private var appCtx: Context? = null
    private var initialized = false
    // id -> [semitoni, tempo, offsetMs, guideGain*100]
    private val customPrefs = ConcurrentHashMap<String, IntArray>()
    private val thumbCache = ConcurrentHashMap<String, Bitmap>()

    @Synchronized
    fun init(ctx: Context) {
        if (initialized) return
        initialized = true
        val app = ctx.applicationContext
        appCtx = app
        prefsFile = File(app.filesDir, "phone_music_prefs.json")
        val sp = app.getSharedPreferences("karaokelibera_phone",
            Context.MODE_PRIVATE)
        globalSemitones.value = sp.getInt("global_semitones", 0)
            .coerceIn(-12, 12)
        globalTempo.value = sp.getInt("global_tempo", 100).coerceIn(50, 150)
        runCatching {
            val f = prefsFile!!
            if (f.exists()) {
                val root = JSONObject(f.readText())
                root.keys().forEach { id ->
                    val a = root.getJSONArray(id)
                    customPrefs[id] = intArrayOf(
                        a.optInt(0), a.optInt(1, 100),
                        a.optInt(2), a.optInt(3, 25))
                }
            }
        }.onFailure {
            AppState.addLog("Preferenze musica telefono illeggibili: ${it.message}")
        }
        AppState.addLog("Musica telefono: ${customPrefs.size} brani con " +
            "preferenze proprie, globali ${globalSemitones.value} st/" +
            "${globalTempo.value}%")
    }

    fun permissionsToRequest(): Array<String> =
        if (Build.VERSION.SDK_INT >= 33) arrayOf(
            Manifest.permission.READ_MEDIA_AUDIO,
            Manifest.permission.READ_MEDIA_VIDEO,
        ) else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)

    fun hasAudioPermission(ctx: Context): Boolean =
        if (Build.VERSION.SDK_INT >= 33) granted(ctx,
            Manifest.permission.READ_MEDIA_AUDIO)
        else granted(ctx, Manifest.permission.READ_EXTERNAL_STORAGE)

    fun hasVideoPermission(ctx: Context): Boolean =
        if (Build.VERSION.SDK_INT >= 33) granted(ctx,
            Manifest.permission.READ_MEDIA_VIDEO) ||
            (Build.VERSION.SDK_INT >= 34 && granted(ctx,
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED))
        else granted(ctx, Manifest.permission.READ_EXTERNAL_STORAGE)

    fun hasAnyPermission(ctx: Context): Boolean =
        hasAudioPermission(ctx) || hasVideoPermission(ctx)

    private fun granted(ctx: Context, perm: String): Boolean =
        ContextCompat.checkSelfPermission(ctx, perm) ==
            PackageManager.PERMISSION_GRANTED

    fun songById(id: String?): Song? =
        tracks.value.firstOrNull { it.id == id }

    fun hasCustomPrefs(id: String): Boolean = customPrefs.containsKey(id)

    private fun applyPrefs(song: Song): Song {
        val p = customPrefs[song.id]
        return if (p != null) song.copy(
            semitones = p[0].coerceIn(-12, 12),
            tempoPercent = p[1].coerceIn(50, 150),
            lyricsOffsetMs = p[2].toLong().coerceIn(-5000, 5000),
            guideGain = (p[3] / 100f).coerceIn(0f, 1f),
        ) else song.copy(
            semitones = globalSemitones.value,
            tempoPercent = globalTempo.value,
        )
    }

    /** Aggiorna un brano del telefono e salva le sue preferenze. */
    @Synchronized
    fun updateTrack(song: Song) {
        customPrefs[song.id] = intArrayOf(
            song.semitones, song.tempoPercent,
            song.lyricsOffsetMs.toInt(), (song.guideGain * 100).toInt())
        tracks.value = tracks.value.map {
            if (it.id == song.id) song else it
        }
        persistPrefs()
    }

    /** Torna alle preferenze globali per questo brano. */
    @Synchronized
    fun resetTrack(id: String): Song? {
        customPrefs.remove(id)
        persistPrefs()
        var out: Song? = null
        tracks.value = tracks.value.map {
            if (it.id == id) applyPrefs(it.copy(lyricsOffsetMs = 0))
                .also { s -> out = s }
            else it
        }
        AppState.addLog("Musica telefono: reset preferenze brano $id " +
            "(globali ${globalSemitones.value} st/${globalTempo.value}%)")
        return out
    }

    @Synchronized
    fun forgetTrack(id: String) {
        customPrefs.remove(id)
        persistPrefs()
        tracks.value = tracks.value.map {
            if (it.id == id) applyPrefs(it) else it
        }
    }

    /** Preferenze globali: valgono per i brani senza preferenze proprie. */
    @Synchronized
    fun setGlobal(semitones: Int, tempoPercent: Int) {
        globalSemitones.value = semitones.coerceIn(-12, 12)
        globalTempo.value = tempoPercent.coerceIn(50, 150)
        appCtx?.getSharedPreferences("karaokelibera_phone",
            Context.MODE_PRIVATE)?.edit()
            ?.putInt("global_semitones", globalSemitones.value)
            ?.putInt("global_tempo", globalTempo.value)?.apply()
        tracks.value = tracks.value.map {
            if (customPrefs.containsKey(it.id)) it else applyPrefs(it)
        }
        AppState.addLog("Musica telefono: globali " +
            "${globalSemitones.value} st/${globalTempo.value}% " +
            "(brani personalizzati invariati)")
    }

    @Synchronized
    private fun persistPrefs() {
        runCatching {
            val root = JSONObject()
            customPrefs.forEach { (id, p) ->
                root.put(id, org.json.JSONArray(p.toList()))
            }
            val f = prefsFile ?: return
            val tmp = File(f.parentFile, "phone_prefs.tmp")
            tmp.writeText(root.toString())
            tmp.renameTo(f)
        }.onFailure {
            AppState.addLog("Salvataggio preferenze telefono fallito: ${it.message}")
        }
    }

    /**
     * Scansione MediaStore. Da IO. Solo collezioni con permesso
     * concesso: audio e/o video possono arrivare separatamente
     * (Android 13+ permessi distinti, accesso parziale video su 14+).
     */
    fun scan(ctx: Context): PhoneScanResult {
        init(ctx)
        if (scanning.value) return lastScan.value ?: PhoneScanResult()
        scanning.value = true
        val started = System.currentTimeMillis()
        try {
            val audioGranted = hasAudioPermission(ctx)
            val videoGranted = hasVideoPermission(ctx)
            val found = ArrayList<Song>()
            var audioCount = 0
            var videoCount = 0
            var error: String? = null
            if (audioGranted) {
                runCatching { queryAudio(ctx, found) }
                    .onSuccess { audioCount = it }
                    .onFailure {
                        error = "Audio non leggibile: ${it.message}"
                        AppState.addLog("Musica telefono audio: ${it.message}")
                    }
            }
            if (videoGranted) {
                runCatching { queryVideo(ctx, found) }
                    .onSuccess { videoCount = it }
                    .onFailure {
                        error = (error?.plus(" · ") ?: "") +
                            "Video non leggibili: ${it.message}"
                        AppState.addLog("Musica telefono video: ${it.message}")
                    }
            }
            val withPrefs = found.map { applyPrefs(it) }
            tracks.value = withPrefs
            val result = PhoneScanResult(
                audio = audioCount, video = videoCount,
                audioGranted = audioGranted, videoGranted = videoGranted,
                error = error)
            lastScan.value = result
            AppState.addLog("Musica telefono: scansione ${result.total} " +
                "brani ($audioCount audio, $videoCount video) in " +
                "${System.currentTimeMillis() - started}ms, nessuna copia; " +
                "permessi audio=$audioGranted video=$videoGranted" +
                (error?.let { ", errore: $it" } ?: ""))
            return result
        } finally {
            scanning.value = false
        }
    }

    private fun queryAudio(ctx: Context, out: MutableList<Song>): Int {
        val sdk = Build.VERSION.SDK_INT
        val cols = mutableListOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.DATE_MODIFIED,
            MediaStore.Audio.Media.DATE_ADDED,
            MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.MIME_TYPE,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.YEAR,
            MediaStore.Audio.Media.TRACK,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.IS_MUSIC,
        )
        if (sdk >= 29) {
            cols += MediaStore.MediaColumns.RELATIVE_PATH
            cols += MediaStore.MediaColumns.BUCKET_DISPLAY_NAME
        } else {
            @Suppress("DEPRECATION")
            cols += MediaStore.MediaColumns.DATA
        }
        if (sdk >= 30) cols += "genre"
        var count = 0
        ctx.contentResolver.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            cols.toTypedArray(), null, null,
            MediaStore.Audio.Media.DATE_MODIFIED + " DESC",
        )?.use { c ->
            fun idx(name: String) = c.getColumnIndex(name)
            val iId = idx(MediaStore.Audio.Media._ID)
            val iTitle = idx(MediaStore.Audio.Media.TITLE)
            val iArtist = idx(MediaStore.Audio.Media.ARTIST)
            val iAlbum = idx(MediaStore.Audio.Media.ALBUM)
            val iDur = idx(MediaStore.Audio.Media.DURATION)
            val iMod = idx(MediaStore.Audio.Media.DATE_MODIFIED)
            val iAdded = idx(MediaStore.Audio.Media.DATE_ADDED)
            val iSize = idx(MediaStore.Audio.Media.SIZE)
            val iMime = idx(MediaStore.Audio.Media.MIME_TYPE)
            val iName = idx(MediaStore.Audio.Media.DISPLAY_NAME)
            val iYear = idx(MediaStore.Audio.Media.YEAR)
            val iTrack = idx(MediaStore.Audio.Media.TRACK)
            val iAlbumId = idx(MediaStore.Audio.Media.ALBUM_ID)
            val iMusic = idx(MediaStore.Audio.Media.IS_MUSIC)
            val iRel = idx(MediaStore.MediaColumns.RELATIVE_PATH)
            val iBucket = idx(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME)
            @Suppress("DEPRECATION")
            val iData = idx(MediaStore.MediaColumns.DATA)
            val iGenre = idx("genre")
            fun str(i: Int): String =
                if (i >= 0 && !c.isNull(i)) c.getString(i)?.trim().orEmpty()
                else ""
            fun lng(i: Int): Long =
                if (i >= 0 && !c.isNull(i)) c.getLong(i) else 0L
            while (c.moveToNext()) {
                val id = lng(iId)
                if (id <= 0) continue
                val display = str(iName)
                val title = cleanMeta(str(iTitle)).ifBlank {
                    display.substringBeforeLast('.').trim()
                        .ifBlank { "Brano senza titolo" }
                }
                val uri = ContentUris.withAppendedId(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
                out += Song(
                    id = "phone:audio:$id",
                    title = title,
                    artist = cleanMeta(str(iArtist)),
                    fileName = "",
                    guideFileName = null,
                    isVideo = false,
                    durationMs = lng(iDur).coerceAtLeast(0),
                    origin = "Telefono",
                    album = cleanMeta(str(iAlbum)),
                    year = lng(iYear).takeIf { it in 1900..2100 }
                        ?.toString().orEmpty(),
                    track = lng(iTrack).takeIf { it > 0 }
                        ?.let { (it % 1000).toString() }.orEmpty(),
                    genre = cleanMeta(str(iGenre)),
                    addedAtMs = lng(iAdded) * 1000,
                    externalUri = uri.toString(),
                    folder = folderOf(str(iRel), str(iBucket), str(iData)),
                    sizeBytes = lng(iSize),
                    modifiedMs = lng(iMod) * 1000,
                    mimeType = str(iMime),
                    isMusic = lng(iMusic) != 0L,
                    albumId = lng(iAlbumId),
                )
                count++
            }
        }
        return count
    }

    private fun queryVideo(ctx: Context, out: MutableList<Song>): Int {
        val sdk = Build.VERSION.SDK_INT
        val cols = mutableListOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.TITLE,
            MediaStore.Video.Media.ARTIST,
            MediaStore.Video.Media.ALBUM,
            MediaStore.Video.Media.DURATION,
            MediaStore.Video.Media.DATE_MODIFIED,
            MediaStore.Video.Media.DATE_ADDED,
            MediaStore.Video.Media.SIZE,
            MediaStore.Video.Media.MIME_TYPE,
            MediaStore.Video.Media.DISPLAY_NAME,
        )
        if (sdk >= 29) {
            cols += MediaStore.MediaColumns.RELATIVE_PATH
            cols += MediaStore.MediaColumns.BUCKET_DISPLAY_NAME
        } else {
            @Suppress("DEPRECATION")
            cols += MediaStore.MediaColumns.DATA
        }
        var count = 0
        ctx.contentResolver.query(
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            cols.toTypedArray(), null, null,
            MediaStore.Video.Media.DATE_MODIFIED + " DESC",
        )?.use { c ->
            fun idx(name: String) = c.getColumnIndex(name)
            val iId = idx(MediaStore.Video.Media._ID)
            val iTitle = idx(MediaStore.Video.Media.TITLE)
            val iArtist = idx(MediaStore.Video.Media.ARTIST)
            val iAlbum = idx(MediaStore.Video.Media.ALBUM)
            val iDur = idx(MediaStore.Video.Media.DURATION)
            val iMod = idx(MediaStore.Video.Media.DATE_MODIFIED)
            val iAdded = idx(MediaStore.Video.Media.DATE_ADDED)
            val iSize = idx(MediaStore.Video.Media.SIZE)
            val iMime = idx(MediaStore.Video.Media.MIME_TYPE)
            val iName = idx(MediaStore.Video.Media.DISPLAY_NAME)
            val iRel = idx(MediaStore.MediaColumns.RELATIVE_PATH)
            val iBucket = idx(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME)
            @Suppress("DEPRECATION")
            val iData = idx(MediaStore.MediaColumns.DATA)
            fun str(i: Int): String =
                if (i >= 0 && !c.isNull(i)) c.getString(i)?.trim().orEmpty()
                else ""
            fun lng(i: Int): Long =
                if (i >= 0 && !c.isNull(i)) c.getLong(i) else 0L
            while (c.moveToNext()) {
                val id = lng(iId)
                if (id <= 0) continue
                val display = str(iName)
                val title = cleanMeta(str(iTitle)).ifBlank {
                    display.substringBeforeLast('.').trim()
                        .ifBlank { "Video senza titolo" }
                }
                val uri = ContentUris.withAppendedId(
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id)
                out += Song(
                    id = "phone:video:$id",
                    title = title,
                    artist = cleanMeta(str(iArtist)),
                    fileName = "",
                    guideFileName = null,
                    isVideo = true,
                    durationMs = lng(iDur).coerceAtLeast(0),
                    origin = "Telefono",
                    album = cleanMeta(str(iAlbum)),
                    addedAtMs = lng(iAdded) * 1000,
                    externalUri = uri.toString(),
                    folder = folderOf(str(iRel), str(iBucket), str(iData)),
                    sizeBytes = lng(iSize),
                    modifiedMs = lng(iMod) * 1000,
                    mimeType = str(iMime),
                    isMusic = true,
                )
                count++
            }
        }
        return count
    }

    private fun cleanMeta(s: String): String =
        if (s.equals("<unknown>", ignoreCase = true)) "" else s

    private fun folderOf(relative: String, bucket: String, data: String): String {
        val rel = relative.trim().trim('/')
        if (rel.isNotBlank()) return rel
        if (bucket.isNotBlank()) return bucket
        val parent = data.substringBeforeLast('/', "")
        return parent.substringAfterLast('/').ifBlank { parent }
    }

    /**
     * Copertina/miniatura senza copiare il brano: loadThumbnail di
     * sistema (API 29+) o album art MediaStore. Cache piccola in RAM.
     * Da IO.
     */
    fun thumbnail(ctx: Context, song: Song, sizePx: Int = 160): Bitmap? {
        val uriText = song.externalUri ?: return null
        thumbCache[song.id]?.let { return it }
        val uri = Uri.parse(uriText)
        val bmp = runCatching {
            if (Build.VERSION.SDK_INT >= 29) {
                ctx.contentResolver.loadThumbnail(
                    uri, Size(sizePx, sizePx), null)
            } else if (!song.isVideo && song.albumId > 0) {
                val art = ContentUris.withAppendedId(
                    Uri.parse("content://media/external/audio/albumart"),
                    song.albumId)
                ctx.contentResolver.openInputStream(art)?.use {
                    android.graphics.BitmapFactory.decodeStream(it)
                }
            } else null
        }.getOrNull()
        if (bmp != null) {
            if (thumbCache.size > 240) thumbCache.clear()
            thumbCache[song.id] = bmp
        }
        return bmp
    }
}

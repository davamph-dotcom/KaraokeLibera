package com.davide.karaokelibera.core

import android.content.Context
import android.media.MediaDataSource
import com.davide.karaokelibera.AppState
import kotlinx.coroutines.flow.MutableStateFlow
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request as NpRequest
import org.schabi.newpipe.extractor.downloader.Response as NpResponse
import org.schabi.newpipe.extractor.exceptions.AgeRestrictedContentException
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.GeographicRestrictionException
import org.schabi.newpipe.extractor.exceptions.HttpResponseException
import org.schabi.newpipe.extractor.exceptions.PaidContentException
import org.schabi.newpipe.extractor.exceptions.PrivateContentException
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.exceptions.SignInConfirmNotBotException
import org.schabi.newpipe.extractor.exceptions.YoutubeMusicPremiumContentException
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.concurrent.TimeUnit

/**
 * YouTube karaoke (v1.3.0) tramite NewPipeExtractor (GPL-3.0, stessa
 * licenza dell'app; stessa libreria di VideoLibera) + OkHttp.
 *
 * Onestà sul funzionamento: NON è un download permanente in libreria e
 * NON finge uno streaming istantaneo. L'audio scelto (AAC/M4A se
 * disponibile, altrimenti Opus/WebM) viene scaricato in una CACHE
 * TEMPORANEA a blocchi da 256 KB con richieste Range: la riproduzione
 * parte appena i primi blocchi (e quelli chiesti dal decoder) ci sono,
 * molto prima della fine del download; il resto arriva in background.
 * Seek anche fuori dalla parte già scaricata: il blocco mancante viene
 * chiesto subito con una Range dedicata ("restart range"), con
 * indicatore di buffering. La cache si riprende tra un ascolto e
 * l'altro (bitmap dei blocchi), è cappata (~500 MB, pulizia LRU) e si
 * può svuotare dalla scheda YouTube.
 *
 * Nessun account, nessun cookie, nessun bypass DRM/età/regione/Premium:
 * se YouTube chiede login o verifica, l'errore viene mostrato com'è.
 * Uso personale, contenuti propri o con licenza, rispetto dei termini
 * YouTube e dei diritti: disclaimer sempre visibile in scheda YouTube.
 * Le firme/client di YouTube cambiano: l'estrattore può smettere di
 * funzionare e servire un aggiornamento dell'app (dichiarato in UI).
 */

// ---------------------------------------------------------- logica pura

/** Risultato di ricerca YouTube (o video aperto da link). */
data class YtResult(
    val videoId: String,
    val title: String,
    val channel: String,
    val durationSec: Long,
    val thumbnailUrl: String?,
    val viewCount: Long = -1L,
    val isLive: Boolean = false,
) {
    fun toSong(existing: Song? = null): Song = Song(
        id = "yt:$videoId",
        title = title.ifBlank { existing?.title ?: "Base YouTube" },
        artist = channel.ifBlank { existing?.artist ?: "" },
        fileName = "",
        guideFileName = null,
        isVideo = false,
        durationMs = if (durationSec > 0) durationSec * 1000
            else existing?.durationMs ?: 0L,
        origin = "YouTube",
        lyricsOffsetMs = existing?.lyricsOffsetMs ?: 0L,
        semitones = existing?.semitones ?: 0,
        tempoPercent = existing?.tempoPercent ?: 100,
        addedAtMs = existing?.addedAtMs ?: System.currentTimeMillis(),
        youtubeId = videoId,
        thumbnailUrl = thumbnailUrl ?: existing?.thumbnailUrl,
    )
}

/** Formato audio progressivo restituito dall'estrattore. */
data class YtAudioFormat(
    val itag: Int,
    val url: String,
    val codec: String?,
    val bitrateBps: Int,
    val sizeBytes: Long,          // 0 = sconosciuta (si scopre con Range)
    val trackName: String?,
    val localeLabel: String?,
) {
    val family: String get() = YouTubeLogic.codecFamily(codec)
    val codecLabel: String get() = YouTubeLogic.codecLabel(codec)
    val extension: String get() = when (family) {
        "aac" -> "m4a"; "opus", "vorbis" -> "webm"; else -> "audio"
    }
    val label: String get() = "$codecLabel" +
        (if (bitrateBps > 0) " ${bitrateBps / 1000} kbps" else "") +
        " (itag $itag)"
}

class YtException(message: String, cause: Throwable? = null) :
    Exception(message, cause)

object YouTubeLogic {
    private val ID_RE = Regex("^[A-Za-z0-9_-]{11}$")
    private val URL_RE = Regex("""https?://[^\s<>"']+""",
        RegexOption.IGNORE_CASE)
    private val HOSTS = setOf(
        "youtube.com", "www.youtube.com", "m.youtube.com",
        "music.youtube.com", "youtube-nocookie.com",
        "www.youtube-nocookie.com", "youtu.be", "www.youtu.be")

    /** Estrae l'ID video da link o testo condiviso (titolo + link). */
    fun extractVideoId(text: String?): String? {
        if (text.isNullOrBlank()) return null
        val candidates = URL_RE.findAll(text)
            .map { it.value.trimEnd('.', ',', ')', ']', '"', '\'') }
            .toList().ifEmpty { listOf(text.trim()) }
        for (c in candidates) idFromUrl(c)?.let { return it }
        return null
    }

    fun idFromUrl(url: String): String? {
        val noScheme = url.substringAfter("://", url)
        val host = noScheme.substringBefore('/').substringBefore('?')
            .substringBefore(':').lowercase()
        if (host !in HOSTS) return null
        val rest = noScheme.substringAfter('/', "")
        val path = rest.substringBefore('?').substringBefore('#')
        val query = rest.substringAfter('?', "").substringBefore('#')
        val segments = path.split('/').filter { it.isNotEmpty() }
        val id: String? = when {
            host.endsWith("youtu.be") -> segments.firstOrNull()
            segments.firstOrNull() == "watch" ->
                query.split('&').firstNotNullOfOrNull { p ->
                    if (p.startsWith("v=")) p.substring(2) else null
                }
            segments.firstOrNull() in
                setOf("shorts", "live", "embed", "v", "clip") ->
                segments.getOrNull(1)
            else -> null
        }
        val clean = id?.substringBefore('&')?.substringBefore('?')
            ?.substringBefore('#')?.trim()
        return clean?.takeIf { ID_RE.matches(it) }
    }

    fun canonicalUrl(videoId: String): String =
        "https://www.youtube.com/watch?v=$videoId"

    /**
     * Query di ricerca: con l'interruttore "solo basi karaoke" aggiunge
     * "karaoke base strumentale" se non già presente (niente doppioni).
     */
    fun buildSearchQuery(text: String, karaokeOnly: Boolean): String {
        val q = text.trim().replace(Regex("\\s+"), " ")
        if (!karaokeOnly || q.isBlank()) return q
        val lower = q.lowercase()
        return if ("karaoke" in lower || "strumentale" in lower ||
            "instrumental" in lower) q
        else "$q karaoke base strumentale"
    }

    fun codecFamily(codec: String?): String {
        val c = codec?.lowercase().orEmpty()
        return when {
            c.startsWith("mp4a") || c == "aac" -> "aac"
            c.startsWith("opus") -> "opus"
            c.startsWith("vorbis") -> "vorbis"
            else -> c.substringBefore('.')
        }
    }

    fun codecLabel(codec: String?): String = when (codecFamily(codec)) {
        "aac" -> "AAC/M4A"
        "opus" -> "Opus/WebM"
        "vorbis" -> "Vorbis/WebM"
        else -> codec?.takeIf { it.isNotBlank() } ?: "codec sconosciuto"
    }

    /**
     * Audio migliore per il decoder Android + pitch/tempo:
     * AAC/M4A preferito (MediaExtractor/seek più affidabili) se almeno
     * ~96 kbps; altrimenti Opus migliore; poi Vorbis; poi il resto.
     * A parità: traccia originale, poi italiana, poi bitrate.
     */
    fun chooseBestAudio(formats: List<YtAudioFormat>): YtAudioFormat? {
        if (formats.isEmpty()) return null
        fun trackScore(f: YtAudioFormat): Int {
            val n = (f.trackName ?: "").lowercase()
            return when {
                "original" in n || "originale" in n -> 2
                f.localeLabel?.contains("ital", true) == true -> 1
                else -> 0
            }
        }
        val byQuality = compareBy<YtAudioFormat> { trackScore(it) }
            .thenBy { it.bitrateBps }
        val aac = formats.filter { it.family == "aac" }
            .maxWithOrNull(byQuality)
        if (aac != null && (aac.bitrateBps >= 90_000 ||
                formats.none { it.family == "opus" })) return aac
        val opus = formats.filter { it.family == "opus" }
            .maxWithOrNull(byQuality)
        if (opus != null) return opus
        if (aac != null) return aac
        val vorbis = formats.filter { it.family == "vorbis" }
            .maxWithOrNull(byQuality)
        return vorbis ?: formats.maxWithOrNull(byQuality)
    }

    /**
     * Titolo ripulito per LRCLIB: via [Karaoke], (base strumentale),
     * "karaoke version", emoji e simili; "Artista - Titolo" spezzato.
     * Ritorna (titolo, artista) da cercare; artista = canale se manca.
     */
    fun lyricsQuery(song: Song): Pair<String, String> {
        var t = song.title
        t = t.replace(Regex("""\[[^\]]*]"""), " ")
            .replace(Regex("""\([^)]*(karaoke|strumental|instrumental|base|backing|lyrics?|testo|cover)[^)]*\)""",
                RegexOption.IGNORE_CASE), " ")
            .replace(Regex("""\b(karaoke|base strumentale|strumentale|instrumental|backing track|con testo|lyrics?)\b""",
                RegexOption.IGNORE_CASE), " ")
            .replace(Regex("[🎤🎵🎶♪|•·]+"), " ")
            .replace(Regex("\\s+"), " ").trim(' ', '-', '–', '—', ':')
        val parts = t.split(Regex("\\s+[-–—]\\s+"), limit = 2)
        return if (parts.size == 2 && parts[0].isNotBlank() &&
            parts[1].isNotBlank()) {
            parts[1].trim() to parts[0].trim()
        } else {
            t.ifBlank { song.title } to song.artist
        }
    }

    // --- Matematica cache a blocchi (pura, testabile off-phone) ---
    const val CHUNK_BYTES = 256 * 1024

    fun chunkCount(total: Long, chunk: Int = CHUNK_BYTES): Int =
        if (total <= 0) 0 else ((total + chunk - 1) / chunk).toInt()

    /** [start, endIncluso] del blocco i. */
    fun chunkRange(i: Int, total: Long, chunk: Int = CHUNK_BYTES):
        Pair<Long, Long> {
        val start = i.toLong() * chunk
        return start to minOf(start + chunk, total) - 1
    }

    fun chunkIndexAt(position: Long, chunk: Int = CHUNK_BYTES): Int =
        (position / chunk).toInt()

    /** Bitmap blocchi -> hex compatto per il meta JSON. */
    fun encodeBitmap(done: BooleanArray): String {
        val sb = StringBuilder((done.size + 3) / 4)
        var i = 0
        while (i < done.size) {
            var nibble = 0
            for (b in 0..3) {
                if (i + b < done.size && done[i + b])
                    nibble = nibble or (1 shl b)
            }
            sb.append("0123456789abcdef"[nibble])
            i += 4
        }
        return sb.toString()
    }

    fun decodeBitmap(hex: String, count: Int): BooleanArray {
        val out = BooleanArray(count)
        for (i in 0 until count) {
            val c = hex.getOrNull(i / 4) ?: break
            val nibble = Character.digit(c, 16)
            if (nibble >= 0 && (nibble and (1 shl (i % 4))) != 0)
                out[i] = true
        }
        return out
    }

    /** Byte scaricati reali dai blocchi fatti (ultimo blocco parziale). */
    fun downloadedBytes(done: BooleanArray, total: Long,
                        chunk: Int = CHUNK_BYTES): Long {
        var sum = 0L
        for (i in done.indices) if (done[i]) {
            val (s, e) = chunkRange(i, total, chunk)
            sum += (e - s + 1).coerceAtLeast(0)
        }
        return sum
    }

    /** Byte contigui dall'inizio (quanto si può suonare senza buchi). */
    fun contiguousBytes(done: BooleanArray, total: Long,
                        chunk: Int = CHUNK_BYTES): Long {
        var sum = 0L
        for (i in done.indices) {
            if (!done[i]) break
            val (s, e) = chunkRange(i, total, chunk)
            sum += (e - s + 1).coerceAtLeast(0)
        }
        return sum
    }
}

// ------------------------------------------------ registro brani YouTube

/**
 * Brani YouTube conosciuti (risultati aperti/messi in coda): titolo,
 * canale, durata, miniatura e preferenze semitoni/tempo/offset testo.
 * Persistenti, così la coda cantanti li ritrova anche dopo il riavvio.
 * NON contiene audio: quello sta solo nella cache temporanea.
 */
object YouTubeStore {
    val songs = MutableStateFlow<List<Song>>(emptyList())
    private var storeFile: File? = null
    private var ready = false

    @Synchronized
    fun init(ctx: Context) {
        if (ready) return
        ready = true
        storeFile = File(ctx.filesDir, "karaokelibera_youtube.json")
        runCatching {
            val f = storeFile!!
            if (f.exists()) {
                val arr = JSONArray(f.readText())
                songs.value = (0 until arr.length()).map { i ->
                    val o = arr.getJSONObject(i)
                    Song(
                        id = o.getString("id"),
                        title = o.optString("title"),
                        artist = o.optString("artist"),
                        fileName = "", guideFileName = null,
                        isVideo = false,
                        durationMs = o.optLong("durationMs"),
                        origin = "YouTube",
                        lyricsOffsetMs = o.optLong("offsetMs"),
                        semitones = o.optInt("semitones"),
                        tempoPercent = o.optInt("tempo", 100),
                        addedAtMs = o.optLong("addedAt"),
                        youtubeId = o.optString("youtubeId")
                            .ifBlank { null },
                        thumbnailUrl = o.optString("thumbnail")
                            .ifBlank { null },
                    )
                }.filter { it.youtubeId != null }
            }
            AppState.addLog("YouTube: ${songs.value.size} basi conosciute")
        }.onFailure {
            AppState.addLog("Lettura registro YouTube fallita: ${it.message}")
        }
    }

    fun songById(id: String?): Song? =
        songs.value.firstOrNull { it.id == id }

    /** Registra/aggiorna e ritorna il brano con le preferenze salvate. */
    @Synchronized
    fun remember(result: YtResult): Song {
        val song = result.toSong(songById("yt:${result.videoId}"))
        songs.value = listOf(song) +
            songs.value.filter { it.id != song.id }
        persist()
        return song
    }

    @Synchronized
    fun update(song: Song) {
        if (song.youtubeId == null) return
        songs.value = if (songs.value.any { it.id == song.id })
            songs.value.map { if (it.id == song.id) song else it }
        else listOf(song) + songs.value
        persist()
    }

    @Synchronized
    fun forget(id: String) {
        songs.value = songs.value.filter { it.id != id }
        persist()
    }

    private fun persist() {
        runCatching {
            val arr = JSONArray()
            songs.value.take(200).forEach { s ->
                arr.put(JSONObject().apply {
                    put("id", s.id); put("title", s.title)
                    put("artist", s.artist)
                    put("durationMs", s.durationMs)
                    put("offsetMs", s.lyricsOffsetMs)
                    put("semitones", s.semitones)
                    put("tempo", s.tempoPercent)
                    put("addedAt", s.addedAtMs)
                    put("youtubeId", s.youtubeId ?: "")
                    put("thumbnail", s.thumbnailUrl ?: "")
                })
            }
            val f = storeFile ?: return
            val tmp = File(f.parentFile, "youtube.tmp")
            tmp.writeText(arr.toString())
            tmp.renameTo(f)
        }.onFailure {
            AppState.addLog("Salvataggio registro YouTube fallito: ${it.message}")
        }
    }
}

// ------------------------------------------------------------ stato cache

enum class YtPhase { ANALISI, BUFFERING, STREAMING, COMPLETA, ERRORE }

data class YtPlaybackState(
    val songId: String? = null,
    val phase: YtPhase? = null,
    val formatLabel: String = "",
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val bytesPerSec: Long = 0L,
    val error: String? = null,
) {
    val percent: Int get() = if (totalBytes > 0)
        (downloadedBytes * 100 / totalBytes).toInt().coerceIn(0, 100) else 0
    val complete: Boolean get() =
        totalBytes > 0 && downloadedBytes >= totalBytes
}

/** Cache progressiva a blocchi di un singolo audio YouTube. */
class ProgressiveCache(
    val songId: String,
    private val format: YtAudioFormat,
    val file: File,
    private val metaFile: File,
    totalBytes: Long,
    initialDone: BooleanArray,
    private val onUpdate: (ProgressiveCache) -> Unit,
) {
    val total: Long = totalBytes
    val formatLabel: String = format.label
    private val chunkCount = YouTubeLogic.chunkCount(total)
    // 0 mancante, 1 in corso, 2 fatto
    private val states = IntArray(chunkCount) {
        if (initialDone.getOrElse(it) { false }) 2 else 0
    }
    private val lock = Object()
    private val fileLock = Object()
    private val raf = RandomAccessFile(file, "rw")
    @Volatile var cancelled = false; private set
    @Volatile var lastError: String? = null; private set
    private var filler: Thread? = null
    private val activeCalls =
        java.util.Collections.synchronizedSet(mutableSetOf<okhttp3.Call>())
    private var lastMetaSaveMs = 0L
    private var speedEma = 0.0
    private var lastSpeedAtMs = System.currentTimeMillis()
    private var lastSpeedBytes = downloadedBytes()

    init {
        synchronized(fileLock) {
            if (raf.length() != total) raf.setLength(total)
        }
    }

    fun downloadedBytes(): Long = synchronized(lock) {
        YouTubeLogic.downloadedBytes(
            BooleanArray(chunkCount) { states[it] == 2 }, total)
    }

    fun isComplete(): Boolean = synchronized(lock) {
        states.all { it == 2 }
    }

    fun bytesPerSec(): Long = speedEma.toLong()

    private fun noteProgress() {
        val now = System.currentTimeMillis()
        val done = downloadedBytes()
        val dt = (now - lastSpeedAtMs) / 1000.0
        if (dt > 0.25) {
            val inst = (done - lastSpeedBytes) / dt
            speedEma = if (speedEma == 0.0) inst
                else speedEma * 0.7 + inst * 0.3
            lastSpeedAtMs = now; lastSpeedBytes = done
        }
        if (now - lastMetaSaveMs > 1500 || isComplete()) saveMeta()
        onUpdate(this)
    }

    @Synchronized
    fun saveMeta() {
        lastMetaSaveMs = System.currentTimeMillis()
        runCatching {
            val done = synchronized(lock) {
                BooleanArray(chunkCount) { states[it] == 2 }
            }
            metaFile.writeText(JSONObject().apply {
                put("total", total)
                put("chunk", YouTubeLogic.CHUNK_BYTES)
                put("itag", format.itag)
                put("bitmap", YouTubeLogic.encodeBitmap(done))
            }.toString())
        }
    }

    /** Riempimento sequenziale in background (ripresa inclusa). */
    fun startFiller() {
        if (filler?.isAlive == true || isComplete()) return
        filler = Thread({
            var failures = 0
            while (!cancelled && !isComplete()) {
                val next = synchronized(lock) {
                    states.indexOfFirst { it == 0 }
                }
                if (next < 0) {
                    // Tutti in corso: aspetta che qualcuno finisca.
                    synchronized(lock) { lock.wait(300) }
                    continue
                }
                try {
                    fetchChunk(next)
                    failures = 0
                } catch (e: Exception) {
                    if (cancelled) break
                    failures++
                    lastError = e.message
                    AppState.addLog("Cache YouTube: blocco $next " +
                        "fallito ($failures): ${e.message}")
                    if (failures >= 5) {
                        AppState.addLog("Cache YouTube: riempimento " +
                            "in pausa dopo 5 errori; i blocchi mancanti " +
                            "vengono richiesti al bisogno in riproduzione")
                        break
                    }
                    Thread.sleep(1200L * failures)
                }
            }
            saveMeta()
            onUpdate(this)
        }, "karaoke-yt-cache").apply { isDaemon = true; start() }
    }

    fun cancel() {
        cancelled = true
        synchronized(activeCalls) { activeCalls.forEach {
            runCatching { it.cancel() } } }
        synchronized(lock) { lock.notifyAll() }
        saveMeta()
    }

    /**
     * Scarica un blocco con Range (o aspetta chi lo sta scaricando).
     * Bloccante: chiamato dal filler e, al bisogno, dal decoder.
     */
    fun fetchChunk(index: Int) {
        while (true) {
            if (cancelled) throw IOException("cache YouTube annullata")
            val claim = synchronized(lock) {
                when (states[index]) {
                    2 -> return
                    1 -> false
                    else -> { states[index] = 1; true }
                }
            }
            if (!claim) {
                synchronized(lock) { lock.wait(250) }
                continue
            }
            try {
                downloadChunk(index)
                synchronized(lock) {
                    states[index] = 2; lock.notifyAll()
                }
                lastError = null
                noteProgress()
                return
            } catch (e: Exception) {
                synchronized(lock) {
                    if (states[index] == 1) states[index] = 0
                    lock.notifyAll()
                }
                throw e
            }
        }
    }

    private fun downloadChunk(index: Int) {
        val (start, end) = YouTubeLogic.chunkRange(index, total)
        val expected = (end - start + 1).toInt()
        val req = Request.Builder().url(format.url)
            .header("User-Agent", YouTubeEngine.USER_AGENT)
            .header("Range", "bytes=$start-$end")
            .build()
        val call = YouTubeEngine.client.newCall(req)
        activeCalls.add(call)
        try {
            call.execute().use { resp ->
                when {
                    resp.code == 403 || resp.code == 401 ->
                        throw IOException("HTTP ${resp.code}: link audio " +
                            "scaduto o rifiutato. Tocca di nuovo il " +
                            "risultato per un link fresco.")
                    resp.code == 429 -> throw IOException(
                        "HTTP 429: YouTube sta limitando le richieste. " +
                        "Aspetta qualche minuto e riprova.")
                    resp.code == 200 && start > 0 -> throw IOException(
                        "Il server non ha accettato la richiesta a " +
                        "blocchi (Range): riprova toccando il risultato.")
                    !resp.isSuccessful -> throw IOException(
                        "HTTP ${resp.code} ${resp.message} dal server audio")
                }
                val body = resp.body ?: throw IOException("Risposta vuota")
                val bytes = body.bytes()
                if (bytes.size < expected) throw IOException(
                    "Blocco incompleto: ${bytes.size}/$expected byte " +
                    "(connessione instabile?)")
                synchronized(fileLock) {
                    raf.seek(start)
                    raf.write(bytes, 0, expected)
                }
            }
        } finally {
            activeCalls.remove(call)
        }
    }

    /** Lettura per MediaExtractor: scarica al bisogno i blocchi mancanti. */
    fun readAt(position: Long, buffer: ByteArray, offset: Int,
               size: Int): Int {
        if (position >= total) return -1
        val wanted = minOf(size.toLong(), total - position).toInt()
        if (wanted <= 0) return -1
        var copied = 0
        val startedAt = System.currentTimeMillis()
        var bufferingNotified = false
        while (copied < wanted) {
            val pos = position + copied
            val idx = YouTubeLogic.chunkIndexAt(pos)
            val done = synchronized(lock) { states[idx] == 2 }
            if (!done) {
                if (!bufferingNotified &&
                    System.currentTimeMillis() - startedAt > 600) {
                    bufferingNotified = true
                    LiveEngine.setBuffering(true)
                }
                // Seek fuori dal già scaricato: Range dedicata subito.
                var attempt = 0
                while (true) {
                    try { fetchChunk(idx); break }
                    catch (e: IOException) {
                        attempt++
                        if (cancelled || attempt >= 3) throw e
                        Thread.sleep(700L * attempt)
                    }
                }
            }
            val chunkEnd = minOf(
                (idx.toLong() + 1) * YouTubeLogic.CHUNK_BYTES, total)
            val take = minOf(wanted - copied, (chunkEnd - pos).toInt())
            synchronized(fileLock) {
                raf.seek(pos)
                raf.readFully(buffer, offset + copied, take)
            }
            copied += take
        }
        if (bufferingNotified) LiveEngine.setBuffering(false)
        return copied
    }

    fun dataSource(): MediaDataSource = object : MediaDataSource() {
        override fun readAt(position: Long, buffer: ByteArray,
                            offset: Int, size: Int): Int =
            this@ProgressiveCache.readAt(position, buffer, offset, size)
        override fun getSize(): Long = total
        override fun close() { /* la cache resta per ripresa/TV */ }
    }
}

// ------------------------------------------------------------- motore YT

object YouTubeEngine {
    const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36"
    const val CACHE_CAP_BYTES = 500L * 1024 * 1024

    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    val state = MutableStateFlow(YtPlaybackState())
    @Volatile private var initialized = false
    @Volatile private var activeCache: ProgressiveCache? = null
    @Volatile private var prepareGeneration = 0L

    private fun ensureInit() {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            NewPipe.init(OkHttpDownloader(),
                Localization("it", "IT"), ContentCountry("IT"))
            initialized = true
            AppState.addLog("NewPipeExtractor v0.27.1 inizializzato " +
                "(GPL-3.0, ricerca/analisi YouTube)")
        }
    }

    /** Ricerca basi karaoke. Bloccante: chiamare da IO. */
    fun search(query: String): List<YtResult> {
        ensureInit()
        AppState.addLog("YouTube: ricerca \"$query\"")
        val extractor = try {
            ServiceList.YouTube.getSearchExtractor(
                query, listOf("videos"), "")
        } catch (e: Exception) { throw mapError(e, "ricerca") }
        val page = try {
            extractor.fetchPage()
            extractor.initialPage
        } catch (e: Exception) { throw mapError(e, "ricerca") }
        val results = page.items.filterIsInstance<StreamInfoItem>()
            .mapNotNull { item ->
                val id = YouTubeLogic.extractVideoId(item.url)
                    ?: return@mapNotNull null
                YtResult(
                    videoId = id,
                    title = item.name ?: "Video YouTube",
                    channel = item.uploaderName ?: "",
                    durationSec = item.duration,
                    thumbnailUrl = item.thumbnails
                        .maxByOrNull { it.width }?.url,
                    viewCount = item.viewCount,
                    isLive = item.streamType == StreamType.LIVE_STREAM ||
                        item.streamType == StreamType.AUDIO_LIVE_STREAM,
                )
            }
        AppState.addLog("YouTube: ${results.size} risultati per \"$query\"")
        return results
    }

    data class Analyzed(val result: YtResult, val format: YtAudioFormat,
                        val allFormats: List<YtAudioFormat>)

    /** Analisi formati audio reali. Bloccante: chiamare da IO. */
    fun analyze(videoId: String): Analyzed {
        ensureInit()
        val url = YouTubeLogic.canonicalUrl(videoId)
        AppState.addLog("YouTube: analisi id=$videoId")
        val info = try {
            StreamInfo.getInfo(url)
        } catch (e: Exception) { throw mapError(e, "analisi") }
        if (info.streamType == StreamType.LIVE_STREAM ||
            info.streamType == StreamType.AUDIO_LIVE_STREAM) {
            throw YtException("È una diretta in corso: tonalità/tempo " +
                "e seek non sono possibili su uno stream live. " +
                "Scegli la registrazione/base già pubblicata.")
        }
        val formats = info.audioStreams.mapNotNull { audioFormat(it) }
            .distinctBy { it.itag to (it.trackName ?: "") }
            .sortedByDescending { it.bitrateBps }
        val best = YouTubeLogic.chooseBestAudio(formats)
            ?: throw YtException(
                "YouTube non ha restituito audio scaricabile per questo " +
                "video (contenuto protetto, diretta o formato non " +
                "supportato). Prova un'altra base.")
        val result = YtResult(
            videoId = videoId,
            title = info.name ?: "Video YouTube",
            channel = info.uploaderName ?: "",
            durationSec = info.duration,
            thumbnailUrl = info.thumbnails.maxByOrNull { it.width }?.url,
            viewCount = info.viewCount,
        )
        AppState.addLog("YouTube: \"${result.title.take(60)}\" " +
            "${result.durationSec}s, audio=${formats.size} formati, " +
            "scelto ${best.label}" +
            if (best.sizeBytes > 0) " ${best.sizeBytes / 1024} KB" else "")
        return Analyzed(result, best, formats)
    }

    private fun audioFormat(s: AudioStream): YtAudioFormat? {
        if (!s.isUrl || s.content.isNullOrBlank()) return null
        if (s.deliveryMethod != DeliveryMethod.PROGRESSIVE_HTTP)
            return null
        val bps = when {
            s.bitrate > 1000 -> s.bitrate
            s.averageBitrate > 0 -> s.averageBitrate * 1000
            else -> s.bitrate
        }
        val size = s.itagItem?.contentLength ?: -1L
        return YtAudioFormat(
            itag = s.itag, url = s.content, codec = s.codec,
            bitrateBps = bps,
            sizeBytes = if (size > 0) size else 0L,
            trackName = s.audioTrackName,
            localeLabel = s.audioLocale?.displayLanguage,
        )
    }

    private fun mapError(e: Exception, what: String): YtException {
        val msg = when (e) {
            is AgeRestrictedContentException ->
                "Video con limite di età: YouTube richiede login e " +
                "verifica dell'età. KaraokeLibera non usa account né " +
                "cookie, quindi non può riprodurlo."
            is PrivateContentException ->
                "Video privato: serve l'account proprietario. " +
                "KaraokeLibera non usa account né cookie."
            is PaidContentException,
            is YoutubeMusicPremiumContentException ->
                "Contenuto a pagamento/Premium: non riproducibile qui."
            is GeographicRestrictionException ->
                "Video non disponibile in questo paese (restrizione " +
                "geografica di YouTube)."
            is SignInConfirmNotBotException, is ReCaptchaException ->
                "YouTube chiede conferma anti-bot/login per questa " +
                "rete. KaraokeLibera non usa account né cookie: " +
                "riprova più tardi o con un'altra connessione."
            is ContentNotAvailableException ->
                "Video non disponibile: " +
                (e.message ?: "rimosso o non accessibile")
            is HttpResponseException ->
                "YouTube ha risposto con un errore HTTP" +
                (e.message?.let { " (${it.take(80)})" } ?: "") +
                ". Riprova tra qualche minuto."
            is YtException -> e.message ?: "Errore YouTube"
            else -> "YouTube $what fallita: ${e.javaClass.simpleName}" +
                (e.message?.let { ": ${it.take(200)}" } ?: "") +
                ". Se succede con tutti i video, YouTube potrebbe " +
                "aver cambiato le sue firme: servirà un aggiornamento " +
                "dell'app (l'estrattore può rompersi)."
        }
        AppState.addLog("YouTube $what fallita: " +
            "${e.javaClass.simpleName}: ${e.message?.take(200)}")
        return YtException(msg, e)
    }

    // ------------------------------------------------------------ cache

    fun cacheDir(ctx: Context): File =
        File(ctx.cacheDir, "youtube").apply { mkdirs() }

    fun cacheSizeBytes(ctx: Context): Long =
        cacheDir(ctx).listFiles()
            ?.filter { it.isFile && !it.name.endsWith(".json") }
            ?.sumOf { it.length() } ?: 0L

    /** Svuota la cache temporanea (non quella in riproduzione). */
    fun clearCache(ctx: Context): Long {
        val active = activeCache?.file?.absolutePath
        var freed = 0L
        cacheDir(ctx).listFiles()?.forEach { f ->
            if (f.absolutePath != active &&
                f.absolutePath != active?.plus(".json")) {
                freed += f.length()
                runCatching { f.delete() }
            }
        }
        AppState.addLog("Cache YouTube svuotata: ${freed / 1024} KB liberati")
        return freed
    }

    private fun trimCache(ctx: Context, keep: File) {
        val files = cacheDir(ctx).listFiles()
            ?.filter { it.isFile && !it.name.endsWith(".json") }
            ?.sortedBy { it.lastModified() } ?: return
        var total = files.sumOf { it.length() }
        for (f in files) {
            if (total <= CACHE_CAP_BYTES) break
            if (f.absolutePath == keep.absolutePath) continue
            total -= f.length()
            runCatching { f.delete() }
            runCatching { File(f.absolutePath + ".json").delete() }
            AppState.addLog("Cache YouTube: rimossa vecchia ${f.name} " +
                "(tetto ~500 MB)")
        }
    }

    /** File cache completo per TV/DLNA, se già scaricato tutto. */
    fun completeCacheFile(ctx: Context, song: Song): File? {
        val id = song.youtubeId ?: return null
        val dir = cacheDir(ctx)
        val candidates = dir.listFiles()
            ?.filter { it.name.startsWith("${id}_") &&
                !it.name.endsWith(".json") } ?: return null
        for (f in candidates) {
            val meta = runCatching {
                JSONObject(File(f.absolutePath + ".json").readText())
            }.getOrNull() ?: continue
            val total = meta.optLong("total")
            val done = YouTubeLogic.decodeBitmap(
                meta.optString("bitmap"),
                YouTubeLogic.chunkCount(total))
            if (total > 0 && done.all { it } && f.length() == total)
                return f
        }
        return null
    }

    /**
     * Prepara la riproduzione: analisi, scelta formato, apertura cache
     * (ripresa se esiste), primi blocchi, filler in background.
     * Ritorna brano aggiornato + sorgente per LiveEngine; la musica
     * parte senza aspettare il download completo. Bloccante: IO.
     * [generation] invalida preparazioni superate da un altro tap.
     */
    fun prepare(ctx: Context, song: Song, generation: Long):
        Pair<Song, MediaSource> {
        val videoId = song.youtubeId
            ?: throw YtException("Brano senza ID YouTube")
        state.value = YtPlaybackState(song.id, YtPhase.ANALISI)
        val analyzed = analyze(videoId)
        if (generation != prepareGeneration)
            throw YtException("Preparazione superata da un altro brano")
        val updated = YouTubeStore.remember(analyzed.result)
            .copy(semitones = song.semitones,
                tempoPercent = song.tempoPercent,
                lyricsOffsetMs = song.lyricsOffsetMs)
        YouTubeStore.update(updated)
        val format = analyzed.format
        val dir = cacheDir(ctx)
        val file = File(dir, "${videoId}_${format.itag}.${format.extension}")
        val metaFile = File(file.absolutePath + ".json")

        var total = format.sizeBytes
        var initialDone = BooleanArray(0)
        if (metaFile.exists() && file.exists()) {
            runCatching {
                val meta = JSONObject(metaFile.readText())
                val metaTotal = meta.optLong("total")
                if (metaTotal > 0 && (total == 0L || metaTotal == total) &&
                    file.length() == metaTotal) {
                    total = metaTotal
                    initialDone = YouTubeLogic.decodeBitmap(
                        meta.optString("bitmap"),
                        YouTubeLogic.chunkCount(total))
                }
            }.onFailure {
                AppState.addLog("Meta cache YouTube illeggibile: ${it.message}")
            }
        }
        if (total <= 0) {
            // Dimensione ignota: sonda Range sul primo blocco, il
            // Content-Range dichiara il totale reale.
            total = probeTotal(format)
            if (total <= 0) throw YtException(
                "Dimensione audio sconosciuta e server senza Range: " +
                "non posso partire in streaming progressivo. " +
                "Prova un'altra base.")
            initialDone = BooleanArray(YouTubeLogic.chunkCount(total))
        }
        if (initialDone.size != YouTubeLogic.chunkCount(total))
            initialDone = BooleanArray(YouTubeLogic.chunkCount(total))

        // Cambio brano immediato: la vecchia cache smette di scaricare.
        activeCache?.takeIf { it.songId != song.id }?.cancel()
        val cache = ProgressiveCache(song.id, format, file, metaFile,
            total, initialDone) { c -> publishCacheState(c) }
        activeCache = cache
        trimCache(ctx, file)
        publishCacheState(cache, buffering = true)
        // Primi blocchi subito (header + inizio audio): poi si parte,
        // il resto arriva col filler mentre canti.
        val prefetch = minOf(2, YouTubeLogic.chunkCount(total))
        for (i in 0 until prefetch) {
            if (generation != prepareGeneration) {
                cache.cancel()
                throw YtException("Preparazione superata da un altro brano")
            }
            cache.fetchChunk(i)
        }
        cache.startFiller()
        publishCacheState(cache, buffering = !cache.isComplete())
        AppState.addLog("YouTube streaming progressivo: " +
            "\"${updated.title}\" ${format.label}, cache " +
            "${cache.downloadedBytes() / 1024}/${total / 1024} KB " +
            "(${state.value.percent}%), parte ora senza aspettare il " +
            "download completo")
        val source = MediaSource.GrowingSource(
            factory = { cache.dataSource() },
            label = "YouTube ${format.label}")
        return updated to source
    }

    private fun probeTotal(format: YtAudioFormat): Long {
        val req = Request.Builder().url(format.url)
            .header("User-Agent", USER_AGENT)
            .header("Range", "bytes=0-0").build()
        client.newCall(req).execute().use { resp ->
            if (resp.code == 206) {
                val cr = resp.header("Content-Range") ?: return 0L
                return cr.substringAfter('/').toLongOrNull() ?: 0L
            }
            if (resp.isSuccessful) {
                val len = resp.body?.contentLength() ?: -1L
                return if (len > 1) len else 0L
            }
            throw YtException("Server audio: HTTP ${resp.code} " +
                "alla sonda iniziale. Riprova tra qualche minuto.")
        }
    }

    private fun publishCacheState(cache: ProgressiveCache,
                                  buffering: Boolean = false) {
        if (activeCache !== cache) return
        state.value = YtPlaybackState(
            songId = cache.songId,
            phase = when {
                cache.isComplete() -> YtPhase.COMPLETA
                buffering -> YtPhase.BUFFERING
                else -> YtPhase.STREAMING
            },
            formatLabel = cache.formatLabel,
            downloadedBytes = cache.downloadedBytes(),
            totalBytes = cache.total,
            bytesPerSec = cache.bytesPerSec(),
            error = cache.lastError,
        )
    }

    /** Nuova preparazione: invalida le precedenti non ancora partite. */
    fun nextGeneration(): Long = ++prepareGeneration

    fun isCurrent(generation: Long): Boolean =
        generation == prepareGeneration

    /** Stop utente/cambio sorgente: ferma il download, cache resta. */
    fun cancelActive() {
        prepareGeneration++
        activeCache?.cancel()
        activeCache = null
        state.value = YtPlaybackState()
    }

    fun noteError(songId: String?, message: String) {
        state.value = state.value.copy(
            songId = songId ?: state.value.songId,
            phase = YtPhase.ERRORE, error = message)
    }

    /**
     * Assicura cache completa (per file TV trasposto): prepara se
     * serve e aspetta il filler. Bloccante: IO, con progresso 0..1.
     */
    fun ensureComplete(ctx: Context, song: Song,
                       onProgress: (Float) -> Unit): File {
        completeCacheFile(ctx, song)?.let {
            onProgress(1f); return it
        }
        val gen = nextGeneration()
        val (_, _) = prepare(ctx, song, gen)
        val cache = activeCache
            ?: throw YtException("Cache YouTube non avviata")
        cache.startFiller()
        val deadline = System.currentTimeMillis() + 10 * 60_000L
        while (!cache.isComplete()) {
            if (cache.cancelled)
                throw YtException("Download cache annullato")
            if (System.currentTimeMillis() > deadline)
                throw YtException("Cache YouTube troppo lenta: " +
                    "riprova con una connessione migliore")
            onProgress(if (cache.total > 0)
                cache.downloadedBytes().toFloat() / cache.total else 0f)
            Thread.sleep(300)
            // Se il filler si è arreso per errori, riprova i mancanti.
            cache.startFiller()
        }
        onProgress(1f)
        return cache.file
    }

    private class OkHttpDownloader : Downloader() {
        override fun execute(request: NpRequest): NpResponse {
            val rb = Request.Builder().url(request.url())
            for ((k, values) in request.headers())
                for (v in values) rb.addHeader(k, v)
            val data = request.dataToSend()
            if (data != null) {
                val ct = request.headers().entries
                    .firstOrNull { it.key.equals("Content-Type", true) }
                    ?.value?.firstOrNull()?.toMediaTypeOrNull()
                rb.method(request.httpMethod(), data.toRequestBody(ct))
            } else {
                rb.method(request.httpMethod(), null)
            }
            client.newCall(rb.build()).execute().use { r ->
                val headers = HashMap<String, List<String>>()
                for (name in r.headers.names()) headers[name] = r.headers(name)
                val body = r.body?.string() ?: ""
                return NpResponse(r.code, r.message, headers, body,
                    r.request.url.toString())
            }
        }
    }
}

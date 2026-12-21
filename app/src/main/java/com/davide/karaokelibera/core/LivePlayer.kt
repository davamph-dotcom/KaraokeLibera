package com.davide.karaokelibera.core

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaRecorder
import android.net.Uri
import com.davide.karaokelibera.AppState
import com.davide.karaokelibera.media.PitchTempo
import com.davide.karaokelibera.media.PitchTempoStream
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File
import java.io.RandomAccessFile
import kotlin.math.abs
import kotlin.math.tanh

/**
 * Sorgente media senza copia obbligata: file in libreria oppure URI
 * MediaStore del telefono (Musica sul telefono v1.2.0).
 */
sealed interface MediaSource {
    data class FileSource(val file: File) : MediaSource
    data class UriSource(val uri: Uri) : MediaSource
    /**
     * Sorgente in crescita (cache progressiva YouTube v1.3.0): il
     * decoder legge da un MediaDataSource che scarica al bisogno i
     * blocchi mancanti con Range; seek anche fuori dal già scaricato.
     */
    class GrowingSource(
        val factory: () -> android.media.MediaDataSource,
        val label: String,
    ) : MediaSource
}

fun Song.mediaSource(): MediaSource =
    externalUri?.let { MediaSource.UriSource(Uri.parse(it)) }
        ?: MediaSource.FileSource(Store.fileOf(this))

/** Buffer circolare semplice di frame stereo interleaved. */
private class FrameBuffer {
    private var buf = FloatArray(65536 * 2)
    private var head = 0
    var frames = 0; private set
    fun append(src: FloatArray, srcFrames: Int) {
        ensure(frames + srcFrames)
        System.arraycopy(src, 0, buf, (head + frames) * 2, srcFrames * 2)
        frames += srcFrames
    }
    fun peekFrame(i: Int, ch: Int): Float = buf[(head + i) * 2 + ch]
    fun drop(n: Int) {
        val d = minOf(n, frames)
        head += d; frames -= d
        if (head > 32768) {
            System.arraycopy(buf, head * 2, buf, 0, frames * 2)
            head = 0
        }
    }
    private fun ensure(needFrames: Int) {
        if ((head + needFrames) * 2 <= buf.size) return
        if (needFrames * 2 <= buf.size) {
            System.arraycopy(buf, head * 2, buf, 0, frames * 2); head = 0; return
        }
        var cap = buf.size / 2
        while (cap < needFrames) cap *= 2
        val nb = FloatArray(cap * 2)
        System.arraycopy(buf, head * 2, nb, 0, frames * 2)
        buf = nb; head = 0
    }
}

/**
 * Decoder audio in streaming (MediaExtractor+MediaCodec): niente file
 * intero in RAM. Encoding/canali/sample-rate reali letti da
 * INFO_OUTPUT_FORMAT_CHANGED (lezione AudioLibera v1.2.3: mai assumere
 * float). Uscita sempre stereo float, resample lineare se serve.
 */
class PcmDecoder(private val source: MediaSource) {
    private var extractor: MediaExtractor? = null
    private var codec: MediaCodec? = null
    var sampleRate = 44100; private set
    private var channels = 2
    private var pcmEncoding = AudioFormat.ENCODING_PCM_16BIT
    private var inputDone = false
    private var outputDone = false
    private val buffer = FrameBuffer()
    private var resamplePos = 0.0

    fun open(startMs: Long): Boolean {
        return try {
            val ex = MediaExtractor()
            when (source) {
                is MediaSource.FileSource ->
                    ex.setDataSource(source.file.absolutePath)
                is MediaSource.UriSource -> {
                    val ctx = AppState.appContext
                        ?: throw IllegalStateException("context non pronto")
                    ex.setDataSource(ctx, source.uri, null)
                }
                is MediaSource.GrowingSource ->
                    ex.setDataSource(source.factory())
            }
            var track = -1
            var format: MediaFormat? = null
            for (i in 0 until ex.trackCount) {
                val f = ex.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME) ?: ""
                if (mime.startsWith("audio/")) { track = i; format = f; break }
            }
            if (track < 0 || format == null) {
                ex.release()
                AppState.addLog("Decoder: nessuna traccia audio nella sorgente")
                return false
            }
            ex.selectTrack(track)
            if (startMs > 0) ex.seekTo(startMs * 1000, MediaExtractor.SEEK_TO_PREVIOUS_SYNC) // mai saltare avanti
            sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            channels = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT))
                format.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else 2
            val mime = format.getString(MediaFormat.KEY_MIME)!!
            val c = MediaCodec.createDecoderByType(mime)
            c.configure(format, null, null, 0)
            c.start()
            extractor = ex; codec = c
            true
        } catch (e: Exception) {
            AppState.addLog("Decoder: apertura sorgente fallita: ${e.message}")
            close()
            false
        }
    }

    private fun pumpOnce(): Boolean {
        val ex = extractor ?: return false
        val c = codec ?: return false
        var progressed = false
        if (!inputDone) {
            val idx = c.dequeueInputBuffer(5000)
            if (idx >= 0) {
                val ib = c.getInputBuffer(idx)!!
                val n = ex.readSampleData(ib, 0)
                if (n < 0) {
                    c.queueInputBuffer(idx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    inputDone = true
                } else {
                    c.queueInputBuffer(idx, 0, n, ex.sampleTime, 0)
                    ex.advance()
                }
                progressed = true
            }
        }
        val info = MediaCodec.BufferInfo()
        val outIdx = c.dequeueOutputBuffer(info, 5000)
        when {
            outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                val f = c.outputFormat
                if (f.containsKey(MediaFormat.KEY_SAMPLE_RATE))
                    sampleRate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                if (f.containsKey(MediaFormat.KEY_CHANNEL_COUNT))
                    channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                pcmEncoding = if (f.containsKey(MediaFormat.KEY_PCM_ENCODING))
                    f.getInteger(MediaFormat.KEY_PCM_ENCODING)
                else AudioFormat.ENCODING_PCM_16BIT
                AppState.addLog("Decoder: formato reale SR=$sampleRate canali=$channels " +
                    "encoding=${if (pcmEncoding == AudioFormat.ENCODING_PCM_FLOAT) "float" else "PCM16"}")
                progressed = true
            }
            outIdx >= 0 -> {
                val ob = c.getOutputBuffer(outIdx)
                if (ob != null && info.size > 0) {
                    ob.position(info.offset); ob.limit(info.offset + info.size)
                    val bytesPerSample =
                        if (pcmEncoding == AudioFormat.ENCODING_PCM_FLOAT) 4 else 2
                    val frames = info.size / (bytesPerSample * channels.coerceAtLeast(1))
                    val out = FloatArray(frames * 2)
                    for (f in 0 until frames) {
                        var l = 0f; var r = 0f
                        for (ch in 0 until channels) {
                            var v = if (pcmEncoding == AudioFormat.ENCODING_PCM_FLOAT)
                                ob.float else ob.short / 32768f
                            if (v.isNaN() || v.isInfinite()) v = 0f
                            if (ch == 0) l = v
                            if (ch == 1) r = v
                        }
                        if (channels == 1) r = l
                        out[f * 2] = l; out[f * 2 + 1] = r
                    }
                    buffer.append(out, frames)
                }
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0)
                    outputDone = true
                c.releaseOutputBuffer(outIdx, false)
                progressed = true
            }
        }
        return progressed
    }

    /**
     * Riempie [dst] con [frames] frame stereo a [targetSr]; ritorna i
     * frame reali (0 = fine flusso). Zeri oltre la fine non contano.
     */
    fun pull(dst: FloatArray, frames: Int, targetSr: Int): Int {
        val step = sampleRate.toDouble() / targetSr
        var produced = 0
        var guard = 0
        while (produced < frames) {
            val needNative = ((frames - produced) * step + 2).toInt()
            while (buffer.frames < needNative && !outputDone && guard < 200) {
                if (!pumpOnce()) break
                guard++
            }
            if (buffer.frames == 0) break
            // Quanti frame in uscita posso fare con il buffer attuale.
            val availOut = if (outputDone)
                ((buffer.frames - resamplePos) / step).toInt().coerceAtLeast(0)
            else ((buffer.frames - 1 - resamplePos) / step).toInt().coerceAtLeast(0)
            val take = minOf(frames - produced, availOut)
            if (take <= 0) {
                if (outputDone) break
                if (!pumpOnce()) break
                continue
            }
            for (i in 0 until take) {
                val pos = resamplePos + i * step
                val i0 = pos.toInt().coerceIn(0, buffer.frames - 1)
                val i1 = minOf(i0 + 1, buffer.frames - 1)
                val frac = (pos - i0).toFloat()
                for (ch in 0..1) {
                    val a = buffer.peekFrame(i0, ch)
                    val b = buffer.peekFrame(i1, ch)
                    dst[(produced + i) * 2 + ch] = a + (b - a) * frac
                }
            }
            resamplePos += take * step
            val drop = resamplePos.toInt()
            if (drop > 0) { buffer.drop(drop); resamplePos -= drop }
            produced += take
            if (outputDone && buffer.frames <= 1) break
        }
        return produced
    }

    fun close() {
        runCatching { codec?.stop() }
        runCatching { codec?.release() }
        runCatching { extractor?.release() }
        codec = null; extractor = null
    }
}

data class EngineState(
    val playing: Boolean = false,
    val paused: Boolean = false,
    /** Video in preparazione (prepareAsync): sessione in BUFFERING. */
    val buffering: Boolean = false,
    val songId: String? = null,
    val title: String = "",
    val artist: String = "",
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val semitones: Int = 0,
    val tempoPercent: Int = 100,
    val error: String? = null,
    val endedStamp: Long = 0L,
)

/**
 * Motore live: base (+ voce guida) → PitchTempoStream → AudioTrack.
 * Cambio tonalità/tempo o seek = breve ripresa dal punto corrente
 * (dichiarato in UI). Posizione in tempo-brano originale.
 */
object LiveEngine {
    val state = MutableStateFlow(EngineState())
    @Volatile private var thread: Thread? = null
    // Generazione stream: ogni play/stop la incrementa. Un thread vecchio
    // NON può mai "resuscitare" (bug v1.0.0: stopFlag rimesso a false da
    // play() prima che il vecchio thread morisse -> doppio stream, eco
    // e posizione che saltava a ogni cambio tempo/semitoni).
    @Volatile private var generation = 0L
    @Volatile private var currentTrack: AudioTrack? = null
    @Volatile private var pauseFlag = false
    @Volatile private var restartAtMs: Long? = null
    @Volatile var guideGain: Float = 0.25f
    // Cambio semitoni/tempo istantaneo: applicato dal loop di
    // riproduzione allo stream esistente, senza restart/seek/eco.
    @Volatile private var pendingParams: Pair<Int, Int>? = null
    private var currentSong: Song? = null
    private var currentGuide: File? = null
    @Volatile private var sourcePosMs: Long = 0L
    var onStateChanged: (() -> Unit)? = null

    fun play(song: Song, baseSource: MediaSource, guideFile: File?,
             semitones: Int, tempoPercent: Int, startMs: Long = 0L,
             bufferingInitially: Boolean = false) {
        val gen = stopInternal()
        pendingParams = null
        currentSong = song; currentGuide = guideFile
        pauseFlag = false; restartAtMs = null
        sourcePosMs = startMs
        state.value = EngineState(
            playing = true, buffering = bufferingInitially,
            songId = song.id, title = song.title,
            artist = song.artist,
            positionMs = startMs, durationMs = song.durationMs,
            semitones = semitones, tempoPercent = tempoPercent)
        AppState.addLog("Live: play \"${song.title}\" da ${startMs}ms, " +
            "$semitones st, $tempoPercent%, guida=${if (guideFile != null) "sì" else "no"}")
        thread = Thread({ runLoop(gen, song, baseSource, guideFile, semitones, tempoPercent, startMs) },
            "karaoke-live").apply { isDaemon = true; start() }
        onStateChanged?.invoke()
    }

    /** Buffering rete (cache YouTube): sessione/notifica lo mostrano. */
    fun setBuffering(buffering: Boolean) {
        val s = state.value
        if (s.playing && s.buffering != buffering) {
            state.value = s.copy(buffering = buffering)
            onStateChanged?.invoke()
        }
    }

    fun pause() {
        if (!state.value.playing || state.value.paused) return
        pauseFlag = true
        // Posizione congelata sull'ultimo frame davvero suonato:
        // la sessione la pubblica con velocità 0, niente avanzamento
        // fantasma sulla schermata di blocco mentre sei in pausa.
        state.value = state.value.copy(paused = true, positionMs = sourcePosMs)
        AppState.addLog("Live: pausa a ${sourcePosMs}ms")
        onStateChanged?.invoke()
    }

    fun resume() {
        if (!state.value.playing || !state.value.paused) return
        pauseFlag = false
        state.value = state.value.copy(paused = false, positionMs = sourcePosMs)
        AppState.addLog("Live: ripresa da ${sourcePosMs}ms")
        onStateChanged?.invoke()
    }

    fun seekTo(ms: Long) {
        val s = state.value
        if (!s.playing) return
        val target = ms.coerceAtLeast(0L)
            .let { if (s.durationMs > 0) it.coerceAtMost(s.durationMs) else it }
        // Posizione aggiornata subito (UI/notifica/lockscreen non
        // aspettano la ripresa del thread) e sourcePosMs allineato:
        // il runLoop non deve ripubblicare la vecchia posizione.
        sourcePosMs = target
        restartAtMs = target
        state.value = s.copy(positionMs = target)
        AppState.addLog("Live: seek a ${target}ms")
        onStateChanged?.invoke()
    }

    /** -10s/+10s da notifica, lockscreen e cuffie (e pulsanti Live). */
    fun seekBy(deltaMs: Long) {
        if (!state.value.playing) return
        seekTo(sourcePosMs + deltaMs)
    }

    /**
     * Cambio pitch/tempo ISTANTANEO in ascolto (v1.2.0): niente
     * restart del decoder, niente seek, niente doppio stream/eco.
     * Il loop applica i nuovi parametri allo stream WSOLA esistente
     * (continuita' di fase); si sente entro il buffer gia' in uscita
     * (~200 ms), anche in pausa vale dalla ripresa.
     */
    fun setPitchTempo(song: Song, baseSource: MediaSource, guideFile: File?,
                      semitones: Int, tempoPercent: Int) {
        state.value = state.value.copy(
            semitones = semitones, tempoPercent = tempoPercent)
        if (state.value.playing && state.value.songId == song.id) {
            pendingParams = semitones to tempoPercent
            AppState.addLog("Live: cambio istantaneo $semitones st/" +
                "$tempoPercent% senza restart")
        }
        onStateChanged?.invoke()
    }

    fun stop() {
        pendingParams = null
        stopInternal()
        state.value = EngineState(
            semitones = state.value.semitones,
            tempoPercent = state.value.tempoPercent)
        AppState.addLog("Live: stop")
        onStateChanged?.invoke()
    }

    /** Invalida lo stream corrente e ritorna la nuova generazione. */
    private fun stopInternal(): Long {
        val gen = ++generation
        pauseFlag = false
        // Sblocca un eventuale write bloccante del vecchio thread.
        runCatching { currentTrack?.pause(); currentTrack?.flush() }
        val old = thread
        if (old != null && old !== Thread.currentThread()) old.join(800)
        thread = null
        return gen
    }

    private fun runLoop(gen: Long, song: Song, baseSource: MediaSource, guideFile: File?,
                        semitones: Int, tempoPercent: Int, startMs: Long) {
        fun alive() = gen == generation
        var posMs = startMs
        var st = semitones
        var tempo = tempoPercent
        while (alive()) {
            val decoder = PcmDecoder(baseSource)
            if (!decoder.open(posMs)) {
                state.value = state.value.copy(playing = false, paused = false,
                    error = "Impossibile decodificare la base \"${song.title}\"")
                onStateChanged?.invoke()
                return
            }
            val sr = decoder.sampleRate
            val guide = guideFile?.let { gf ->
                PcmDecoder(MediaSource.FileSource(gf)).also { if (!it.open(posMs)) {
                    AppState.addLog("Live: voce guida non decodificabile, continuo senza")
                } }
            }
            val minBuf = AudioTrack.getMinBufferSize(
                sr, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_FLOAT)
            val track = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(AudioFormat.Builder()
                    .setSampleRate(sr)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                    .setEncoding(AudioFormat.ENCODING_PCM_FLOAT).build())
                .setBufferSizeInBytes(maxOf(minBuf, sr / 5 * 4 * 2)) // ~200ms: posizione onesta
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
            val stream = PitchTempoStream(2, sr, st, tempo / 100.0)
            val chunk = 4096
            val inBuf = FloatArray(chunk * 2)
            val guideBuf = FloatArray(chunk * 2)
            val outBuf = FloatArray(chunk * 2)
            var fedFrames = 0L
            var writtenFrames = 0L
            var fadeInLeft = sr * 30 / 1000 // crossfade pulito 30ms a ogni ripresa
            var ended = false
            // Mappa posizione a tratti: a ogni cambio tempo istantaneo
            // un nuovo tratto parte dal frame di uscita gia' generato,
            // cosi' la posizione non salta e non deriva.
            data class PosSegment(val outputStart: Long,
                                  val sourceStartMs: Double,
                                  val tempoPercent: Int)
            val segments = mutableListOf(
                PosSegment(0L, posMs + PitchTempo.latencyMs(sr).toDouble(), tempo))
            fun sourceAt(head: Long): Double {
                val seg = segments.lastOrNull { head >= it.outputStart }
                    ?: segments.first()
                return seg.sourceStartMs +
                    (head - seg.outputStart) * 1000.0 / sr *
                    seg.tempoPercent / 100.0 -
                    PitchTempo.latencyMs(sr)
            }
            fun applyPendingParams() {
                val p = pendingParams ?: return
                pendingParams = null
                if (p.first == st && p.second == tempo) return
                // Confine = uscita gia' generata: cio' che e' nel
                // buffer suona ancora coi vecchi parametri, il nuovo
                // tratto mappa la posizione da li' in poi.
                val boundarySource = sourceAt(writtenFrames) +
                    PitchTempo.latencyMs(sr)
                stream.updateParams(p.first, p.second / 100.0)
                st = p.first; tempo = p.second
                segments += PosSegment(writtenFrames, boundarySource, tempo)
                AppState.addLog("Live: parametri applicati in corsa " +
                    "$st st/$tempo% al frame $writtenFrames")
            }
            currentTrack = track
            var flushed = false
            track.play()
            try {
                while (alive() && restartAtMs == null) {
                    applyPendingParams()
                    if (pauseFlag) {
                        track.pause()
                        while (pauseFlag && alive() && restartAtMs == null) {
                            applyPendingParams()
                            Thread.sleep(60)
                        }
                        if (alive() && restartAtMs == null) track.play()
                        continue
                    }
                    if (!ended) {
                        val got = decoder.pull(inBuf, chunk, sr)
                        if (got == 0) {
                            ended = true
                            stream.flush(); flushed = true
                        } else {
                            if (guide != null && guideGain > 0.001f) {
                                val gg = guide.pull(guideBuf, got, sr)
                                val g = guideGain
                                for (i in 0 until gg * 2)
                                    inBuf[i] += guideBuf[i] * g
                            }
                            // Soft-clip anti saturazione del mix.
                            for (i in 0 until got * 2) {
                                val v = inBuf[i]
                                if (v > 0.95f || v < -0.95f)
                                    inBuf[i] = (tanh(v.toDouble()) ).toFloat()
                            }
                            stream.feed(inBuf, 0, got)
                            fedFrames += got
                        }
                    }
                    var wroteAny = false
                    while (alive()) {
                        val n = stream.pull(outBuf, chunk)
                        if (n == 0) break
                        if (fadeInLeft > 0) {
                            val total = sr * 30 / 1000
                            for (i in 0 until n) {
                                val g = if (fadeInLeft > 0)
                                    1f - fadeInLeft.toFloat() / total else 1f
                                outBuf[i * 2] *= g; outBuf[i * 2 + 1] *= g
                                if (fadeInLeft > 0) fadeInLeft--
                            }
                        }
                        var off = 0
                        while (off < n && alive()) {
                            val w = track.write(outBuf, off * 2, (n - off) * 2,
                                AudioTrack.WRITE_BLOCKING)
                            if (w < 0) break
                            off += w / 2
                        }
                        writtenFrames += off
                        wroteAny = true
                        if (state.value.buffering && gen == generation)
                            setBuffering(false)
                        if (n < chunk) break
                    }
                    // Posizione sorgente da frame DAVVERO riprodotti
                    // (playback head), non da quelli decodificati in anticipo:
                    // sorgente = inizio + uscita_suonata * tempo.
                    // restartAtMs != null: seek in corso, la posizione
                    // è già quella nuova (seekTo): non ripubblicare
                    // quella vecchia del tratto appena abbandonato.
                    if (alive() && !pauseFlag && restartAtMs == null) {
                        val head = track.playbackHeadPosition.toLong() and 0xFFFFFFFFL
                        val played = minOf(head, writtenFrames)
                        val src = sourceAt(played).toLong()
                        val mono = maxOf(sourcePosMs, src).coerceAtLeast(posMs)
                        if (mono - sourcePosMs >= 90 || sourcePosMs < posMs) {
                            sourcePosMs = mono
                            state.value = state.value.copy(positionMs = mono)
                        }
                    }
                    if (ended && flushed && !wroteAny) break
                    if (ended && flushed) {
                        // Drena il buffer AudioTrack prima di dichiarare fine.
                        Thread.sleep(120)
                        break
                    }
                }
            } catch (e: Exception) {
                AppState.addLog("Live: errore riproduzione: ${e.message}")
                state.value = state.value.copy(error = "Errore riproduzione: ${e.message}")
            } finally {
                runCatching { track.pause(); track.flush(); track.release() }
                if (currentTrack === track) currentTrack = null
                decoder.close()
                guide?.close()
            }
            val restart = restartAtMs
            if (restart != null && alive()) {
                restartAtMs = null
                posMs = restart
                sourcePosMs = restart
                state.value = state.value.copy(positionMs = restart)
                continue
            }
            break
        }
        if (alive()) {
            state.value = state.value.copy(playing = false, paused = false,
                endedStamp = System.nanoTime())
            AppState.addLog("Live: brano finito")
            onStateChanged?.invoke()
        }
    }

    /**
     * Prepara il file trasposto per TV/DLNA/server: decode in streaming →
     * PitchTempo → WAV 16-bit in cache. Pitch applicato sul telefono
     * prima dello stream. Da IO, con progresso 0..1.
     */
    fun prepareTransposed(
        song: Song, baseSource: MediaSource, guideFile: File?,
        semitones: Int, tempoPercent: Int, outFile: File,
        onProgress: (Float) -> Unit,
    ): File {
        val decoder = PcmDecoder(baseSource)
        if (!decoder.open(0L))
            throw IllegalStateException("base non decodificabile per la preparazione")
        val sr = decoder.sampleRate
        val guide = guideFile?.let { PcmDecoder(MediaSource.FileSource(it)).also { d -> d.open(0L) } }
        val stream = PitchTempoStream(2, sr, semitones, tempoPercent / 100.0)
        val chunk = 16384
        val inBuf = FloatArray(chunk * 2)
        val guideBuf = FloatArray(chunk * 2)
        val outBuf = FloatArray(chunk * 2)
        var fed = 0L
        var writtenFrames = 0L
        RandomAccessFile(outFile, "rw").use { raf ->
            raf.setLength(0)
            raf.write(ByteArray(44)) // header WAV, riempito alla fine
            val pcm = ByteArray(chunk * 2 * 2)
            fun writeOut(frames: Int) {
                for (i in 0 until frames * 2) {
                    val v = (outBuf[i].coerceIn(-1f, 1f) * 32767f).toInt()
                    pcm[i * 2] = (v and 0xFF).toByte()
                    pcm[i * 2 + 1] = ((v shr 8) and 0xFF).toByte()
                }
                raf.write(pcm, 0, frames * 4)
                writtenFrames += frames
            }
            while (true) {
                val got = decoder.pull(inBuf, chunk, sr)
                if (got == 0) break
                if (guide != null && guideGain > 0.001f) {
                    val gg = guide.pull(guideBuf, got, sr)
                    for (i in 0 until gg * 2) inBuf[i] += guideBuf[i] * guideGain
                }
                for (i in 0 until got * 2) {
                    val v = inBuf[i]
                    if (v > 0.95f || v < -0.95f) inBuf[i] = tanh(v.toDouble()).toFloat()
                }
                stream.feed(inBuf, 0, got)
                fed += got
                while (true) {
                    val n = stream.pull(outBuf, chunk)
                    if (n == 0) break
                    writeOut(n)
                    if (n < chunk) break
                }
                if (song.durationMs > 0)
                    onProgress((fed * 1000 / sr).toFloat() / song.durationMs)
            }
            stream.flush()
            while (true) {
                val n = stream.pull(outBuf, chunk)
                if (n == 0) break
                writeOut(n)
            }
            // Header WAV 16-bit stereo.
            val dataBytes = writtenFrames * 4
            raf.seek(0)
            fun wStr(s: String) = raf.write(s.toByteArray(Charsets.US_ASCII))
            fun w32(v: Long) { for (i in 0..3) raf.write(((v shr (8 * i)) and 0xFF).toInt()) }
            fun w16(v: Int) { raf.write(v and 0xFF); raf.write((v shr 8) and 0xFF) }
            wStr("RIFF"); w32(36 + dataBytes); wStr("WAVE")
            wStr("fmt "); w32(16); w16(1); w16(2); w32(sr.toLong())
            w32(sr * 4L); w16(4); w16(16)
            wStr("data"); w32(dataBytes)
        }
        decoder.close(); guide?.close()
        AppState.addLog("Preparato file trasposto ${outFile.name}: " +
            "${outFile.length() / 1024} KB, $semitones st, $tempoPercent%")
        onProgress(1f)
        return outFile
    }
}

/**
 * Microfono live con riverbero semplice (Schroeder originale: 4 comb +
 * 2 allpass), limiter anti-feedback e mute rapido. Latenza dichiarata:
 * buffer in + buffer out, tipicamente 60–180 ms a seconda del telefono:
 * per cantare è un effetto "eco da sala", non un monitor professionale.
 */
object MicEngine {
    val running = MutableStateFlow(false)
    val muted = MutableStateFlow(false)
    val level = MutableStateFlow(0f)
    @Volatile var gain: Float = 0.8f
    @Volatile var reverbAmount: Float = 0.35f
    /** Riverbero SOLO se attivato esplicitamente (default OFF: niente eco). */
    @Volatile var reverbEnabled: Boolean = false
    @Volatile private var micGeneration = 0L
    private var thread: Thread? = null
    @Volatile var latencyMs: Int = 0; private set
    @Volatile var speakerRoute: Boolean = true; private set

    fun checkRoute(ctx: Context): Boolean {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val outs = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val external = outs.any {
            it.type == android.media.AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                it.type == android.media.AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                it.type == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                it.type == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                it.type == android.media.AudioDeviceInfo.TYPE_USB_HEADSET ||
                it.type == android.media.AudioDeviceInfo.TYPE_HDMI
        }
        speakerRoute = !external
        return speakerRoute
    }

    fun start(ctx: Context): String? {
        if (running.value) return null
        checkRoute(ctx)
        val sr = 48000
        val minIn = AudioRecord.getMinBufferSize(
            sr, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT)
        val minOut = AudioTrack.getMinBufferSize(
            sr, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_FLOAT)
        if (minIn <= 0 || minOut <= 0) return "Microfono non disponibile su questo telefono"
        val rec = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION, sr,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT,
                maxOf(minIn, sr / 10 * 4))
        } catch (e: Exception) {
            return "Microfono non avviabile: ${e.message} (permesso concesso?)"
        }
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            rec.release()
            return "Microfono non inizializzato (permesso negato o in uso da un'altra app)"
        }
        val track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(sr)
                .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                .setEncoding(AudioFormat.ENCODING_PCM_FLOAT).build())
            .setBufferSizeInBytes(maxOf(minOut, sr / 10 * 4 * 2))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            .build()
        latencyMs = (maxOf(minIn, sr / 10 * 4) / 4 + maxOf(minOut, sr / 10 * 4 * 2) / 8) * 1000 / sr
        val gen = ++micGeneration
        running.value = true
        AppState.addLog("Microfono: avviato, latenza stimata ~${latencyMs}ms, " +
            "uscita=${if (speakerRoute) "casse telefono (rischio feedback)" else "cuffie/esterna"}")
        thread = Thread({
            // Riverbero Schroeder originale.
            val combDelays = intArrayOf(1557, 1617, 1491, 1422)
            val combs = combDelays.map { FloatArray(it * sr / 44100) }
            val combIdx = IntArray(combs.size)
            val combLp = FloatArray(combs.size)
            val apDelays = intArrayOf(225, 556)
            val allpass = apDelays.map { FloatArray(it * sr / 44100) }
            val apIdx = IntArray(allpass.size)
            val inBuf = FloatArray(1024)
            val outBuf = FloatArray(1024 * 2)
            try {
                rec.startRecording()
                track.play()
                while (gen == micGeneration) {
                    val n = rec.read(inBuf, 0, inBuf.size, AudioRecord.READ_BLOCKING)
                    if (n <= 0) continue
                    var peak = 0f
                    // Feedback guard: con casse del telefono guadagno cappato.
                    val g = if (muted.value) 0f
                        else gain.coerceAtMost(if (speakerRoute) 0.7f else 1.5f)
                    val wet = if (reverbEnabled) reverbAmount.coerceIn(0f, 0.8f) else 0f
                    for (i in 0 until n) {
                        val dry = inBuf[i] * g
                        var verb = 0f
                        for (c in combs.indices) {
                            val buf = combs[c]
                            val idx = combIdx[c]
                            val y = buf[idx]
                            combLp[c] = y * 0.7f + combLp[c] * 0.3f
                            buf[idx] = dry + combLp[c] * 0.78f
                            combIdx[c] = (idx + 1) % buf.size
                            verb += y
                        }
                        verb *= 0.25f
                        for (a in allpass.indices) {
                            val buf = allpass[a]
                            val idx = apIdx[a]
                            val buffered = buf[idx]
                            val y = -verb + buffered
                            buf[idx] = verb + buffered * 0.5f
                            apIdx[a] = (idx + 1) % buf.size
                            verb = y
                        }
                        var v = dry * (1f - wet * 0.6f) + verb * wet
                        // Limiter anti-feedback/saturazione.
                        if (abs(v) > 0.85f) v = (tanh(v.toDouble() * 1.2) * 0.92).toFloat()
                        outBuf[i * 2] = v; outBuf[i * 2 + 1] = v
                        if (abs(v) > peak) peak = abs(v)
                    }
                    level.value = peak
                    var off = 0
                    while (off < n && gen == micGeneration) {
                        val w = track.write(outBuf, off * 2, (n - off) * 2,
                            AudioTrack.WRITE_BLOCKING)
                        if (w < 0) break
                        off += w / 2
                    }
                }
            } catch (e: Exception) {
                AppState.addLog("Microfono: errore: ${e.message}")
            } finally {
                runCatching { rec.stop(); rec.release() }
                runCatching { track.pause(); track.flush(); track.release() }
                if (gen == micGeneration) running.value = false
                level.value = 0f
                AppState.addLog("Microfono: fermato")
            }
        }, "karaoke-mic").apply { isDaemon = true; start() }
        return null
    }

    fun stop() {
        micGeneration++
        thread?.join(1200)
        thread = null
        running.value = false
    }
}

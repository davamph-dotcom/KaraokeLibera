package com.davide.karaokelibera.core

import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.view.Surface
import com.davide.karaokelibera.AppState
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Motore video karaoke: il MediaPlayer NON vive più nella UI (prima era
 * fuori da media session/notifica: niente controlli da blocco/cuffie,
 * niente audio focus, e moriva con la schermata Live). Ora è un motore
 * come LiveEngine, con lo stesso EngineState, pilotato da
 * PlaybackController e quindi da PlaybackService (notifica -10/
 * Play/Pausa/+10/Stop, lockscreen, cuffie Bluetooth).
 *
 * Tutte le chiamate al MediaPlayer avvengono sul main thread (i
 * callback di sessione/notifica/UI sono già lì; da altri thread si
 * posta sul main handler). La Surface è prestata dalla UI quando la
 * schermata Live è visibile: senza Surface il video continua in
 * background come solo audio, e la riprende al ritorno in Live.
 */
object VideoEngine {
    val state = MutableStateFlow(EngineState())
    var onStateChanged: (() -> Unit)? = null

    private val main = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null
    private var surface: Surface? = null
    private var prepared = false
    private var pausedFlag = false
    private var pendingSeekMs: Long? = null
    // Video compagno muto: l'audio (con pitch/tempo realtime) lo fa
    // LiveEngine dalla stessa sorgente, il video mostra solo le
    // immagini alla velocita' del tempo. Cosi' anche i video musicali
    // del telefono cambiano tonalita'/velocita' in tempo reale.
    @Volatile var companionMuted: Boolean = false
        private set
    private var speedFactor: Float = 1f
    // Generazione: callback di un play precedente (prepared/completion
    // tardivi dopo stop o nuovo brano) vengono ignorati.
    @Volatile private var generation = 0L

    private val ticker = object : Runnable {
        override fun run() {
            val s = state.value
            if (!s.playing || s.paused || !prepared) return
            val pos = runCatching { player?.currentPosition?.toLong() }
                .getOrNull()
            if (pos != null && pos != s.positionMs)
                state.value = s.copy(positionMs = pos)
            main.postDelayed(this, 250L)
        }
    }

    private fun onMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block()
        else main.post(block)
    }

    private fun startTicker() {
        main.removeCallbacks(ticker)
        main.postDelayed(ticker, 250L)
    }

    private fun stopTicker() = main.removeCallbacks(ticker)

    /** Surface prestata dalla UI (schermata Live visibile). */
    fun attachSurface(s: Surface?) = onMain {
        surface = s
        runCatching { player?.setSurface(s) }
    }

    /** La UI se ne va: sgancia solo se è ancora la sua Surface. */
    fun detachSurface(s: Surface?) = onMain {
        if (surface === s) {
            surface = null
            runCatching { player?.setSurface(null) }
        }
    }

    fun play(song: Song, source: MediaSource, startMs: Long = 0L,
             muted: Boolean = false, speed: Float = 1f) = onMain {
        val gen = ++generation
        stopTicker()
        runCatching { player?.release() }
        player = null
        prepared = false
        pausedFlag = false
        companionMuted = muted
        speedFactor = speed.coerceIn(0.5f, 1.5f)
        pendingSeekMs = startMs.takeIf { it > 0 }
        state.value = EngineState(
            playing = true, buffering = true, songId = song.id,
            title = song.title, artist = song.artist,
            positionMs = startMs, durationMs = song.durationMs,
            semitones = song.semitones, tempoPercent = song.tempoPercent)
        val mp = MediaPlayer()
        player = mp
        try {
            mp.setAudioAttributes(AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build())
            // WAKE_LOCK è già nel manifest: a schermo spento l'audio
            // del video non deve addormentarsi col telefono.
            AppState.appContext?.let {
                mp.setWakeMode(it, PowerManager.PARTIAL_WAKE_LOCK)
            }
            surface?.takeIf { it.isValid }?.let { mp.setSurface(it) }
            if (muted) mp.setVolume(0f, 0f)
            when (source) {
                is MediaSource.FileSource ->
                    mp.setDataSource(source.file.absolutePath)
                is MediaSource.UriSource -> {
                    val ctx = AppState.appContext
                        ?: throw IllegalStateException("context non pronto")
                    mp.setDataSource(ctx, source.uri)
                }
                is MediaSource.GrowingSource ->
                    mp.setDataSource(source.factory())
            }
            mp.setOnPreparedListener {
                if (gen != generation) return@setOnPreparedListener
                prepared = true
                val dur = runCatching { it.duration.toLong() }
                    .getOrDefault(0L)
                pendingSeekMs?.let { target ->
                    runCatching { it.seekTo(target.toInt()) }
                }
                pendingSeekMs = null
                state.value = state.value.copy(
                    buffering = false, paused = pausedFlag,
                    durationMs = if (dur > 0) dur else state.value.durationMs)
                // Velocita' solo da sveglio: setPlaybackParams con
                // speed>0 su player in pausa puo' farlo ripartire.
                if (!pausedFlag) runCatching {
                    it.playbackParams = it.playbackParams.setSpeed(speedFactor)
                }
                if (!pausedFlag) {
                    it.start()
                    startTicker()
                }
                onStateChanged?.invoke()
            }
            mp.setOnCompletionListener {
                if (gen != generation) return@setOnCompletionListener
                finish(error = null)
            }
            mp.setOnErrorListener { _, what, extra ->
                if (gen == generation) {
                    AppState.addLog("Video errore what=$what extra=$extra")
                    finish(error = "Errore video (what=$what extra=$extra)")
                }
                true
            }
            mp.prepareAsync()
            AppState.addLog("Live video: \"${song.title}\" " +
                (if (muted) "immagini mute, audio pitch/tempo da LiveEngine"
                 else "originale") + ", da ${startMs}ms, velocita' $speedFactor")
        } catch (e: Exception) {
            AppState.addLog("Video non avviabile: ${e.message}")
            finish(error = "Video non avviabile: ${e.message}")
            return@onMain
        }
        onStateChanged?.invoke()
    }

    private fun finish(error: String?) {
        stopTicker()
        generation++
        runCatching { player?.release() }
        player = null
        prepared = false
        pausedFlag = false
        pendingSeekMs = null
        state.value = state.value.copy(
            playing = false, paused = false, buffering = false,
            positionMs = if (error == null) state.value.durationMs
                else state.value.positionMs,
            error = if (companionMuted && LiveEngine.state.value.playing)
                null else error,
            endedStamp = if (error == null && !companionMuted)
                System.nanoTime() else state.value.endedStamp)
        if (error == null) AppState.addLog("Live video: finito")
        onStateChanged?.invoke()
    }

    fun pause() = onMain {
        val s = state.value
        if (!s.playing || s.paused) return@onMain
        pausedFlag = true
        stopTicker()
        if (prepared) runCatching { player?.pause() }
        val pos = if (prepared)
            runCatching { player?.currentPosition?.toLong() }.getOrNull()
                ?: s.positionMs
        else s.positionMs
        state.value = s.copy(paused = true, positionMs = pos)
        AppState.addLog("Live video: pausa a ${pos}ms")
        onStateChanged?.invoke()
    }

    fun resume() = onMain {
        val s = state.value
        if (!s.playing || !s.paused) return@onMain
        pausedFlag = false
        state.value = s.copy(paused = false)
        if (prepared) {
            runCatching {
                player?.playbackParams =
                    player!!.playbackParams.setSpeed(speedFactor)
                player?.start()
            }
            startTicker()
        }
        AppState.addLog("Live video: ripresa da ${s.positionMs}ms")
        onStateChanged?.invoke()
    }

    fun seekTo(ms: Long) = onMain {
        val s = state.value
        if (!s.playing) return@onMain
        val target = ms.coerceAtLeast(0L)
            .let { if (s.durationMs > 0) it.coerceAtMost(s.durationMs) else it }
        if (prepared) runCatching { player?.seekTo(target.toInt()) }
        else pendingSeekMs = target
        state.value = s.copy(positionMs = target)
        AppState.addLog("Live video: seek a ${target}ms")
        onStateChanged?.invoke()
    }

    fun seekBy(deltaMs: Long) {
        val s = state.value
        if (!s.playing) return
        val cur = if (prepared)
            runCatching { player?.currentPosition?.toLong() }.getOrNull()
                ?: s.positionMs
        else s.positionMs
        seekTo(cur + deltaMs)
    }

    /** Velocita' immagini = tempo scelto (audio muto: pitch non conta). */
    fun setSpeed(speed: Float) = onMain {
        speedFactor = speed.coerceIn(0.5f, 1.5f)
        if (prepared && !pausedFlag) runCatching {
            player?.playbackParams =
                player!!.playbackParams.setSpeed(speedFactor)
        }
    }

    /** Riallinea le immagini alla posizione audio se derivano. */
    fun syncTo(positionMs: Long) = onMain {
        if (!companionMuted || !prepared || pausedFlag) return@onMain
        val cur = runCatching { player?.currentPosition?.toLong() }
            .getOrNull() ?: return@onMain
        if (kotlin.math.abs(cur - positionMs) > 450) {
            runCatching { player?.seekTo(positionMs.toInt()) }
            AppState.addLog("Live video: riallineo immagini " +
                "${cur}ms -> ${positionMs}ms")
        }
    }

    fun stop() = onMain {
        if (!state.value.playing && player == null) return@onMain
        stopTicker()
        generation++
        runCatching { player?.release() }
        player = null
        prepared = false
        pausedFlag = false
        pendingSeekMs = null
        companionMuted = false
        state.value = EngineState(
            semitones = state.value.semitones,
            tempoPercent = state.value.tempoPercent)
        AppState.addLog("Live video: stop")
        onStateChanged?.invoke()
    }
}

/**
 * Unico punto di comando per base audio (LiveEngine) e video
 * (VideoEngine): PlaybackService, notifica, lockscreen e cuffie
 * parlano solo con questo, così audio e video stanno nella stessa
 * media session con gli stessi controlli. Un solo motore attivo per
 * volta: avviarne uno ferma l'altro senza far lampeggiare il
 * servizio (notifiche di stato soppresse durante il cambio).
 */
object PlaybackController {
    enum class Kind { AUDIO, VIDEO }

    @Volatile var lastKind: Kind = Kind.AUDIO
        private set
    @Volatile private var suppressDepth = 0
    var onStateChanged: (() -> Unit)? = null

    init {
        val forward = { if (suppressDepth == 0) onStateChanged?.invoke() }
        LiveEngine.onStateChanged = forward
        VideoEngine.onStateChanged = forward
    }

    private fun notifyChanged() {
        if (suppressDepth == 0) onStateChanged?.invoke()
    }

    private fun <T> suppressed(block: () -> T): T {
        suppressDepth++
        try {
            return block()
        } finally {
            suppressDepth--
        }
    }

    /** Stato del motore attivo (o dell'ultimo usato, se fermo). */
    fun activeState(): EngineState = when {
        // Col video compagno muto la verita' posizione/tempo e'
        // LiveEngine (audio pitch/tempo), non il MediaPlayer video.
        LiveEngine.state.value.playing -> LiveEngine.state.value
        VideoEngine.state.value.playing -> VideoEngine.state.value
        lastKind == Kind.VIDEO -> VideoEngine.state.value
        else -> LiveEngine.state.value
    }

    fun activeKind(): Kind = when {
        VideoEngine.state.value.playing -> Kind.VIDEO
        LiveEngine.state.value.playing -> Kind.AUDIO
        else -> lastKind
    }

    fun isActive(): Boolean =
        LiveEngine.state.value.playing || VideoEngine.state.value.playing

    /** Velocità posizione in tempo-brano: il tempo % conta sull'audio. */
    fun playbackSpeed(): Float {
        val s = activeState()
        if (!s.playing || s.paused) return 0f
        return if (LiveEngine.state.value.playing)
            (s.tempoPercent / 100f).coerceIn(0.5f, 1.5f) else 1f
    }

    fun playAudio(song: Song, baseSource: MediaSource, guideFile: java.io.File?,
                  semitones: Int, tempoPercent: Int, startMs: Long = 0L,
                  bufferingInitially: Boolean = false) {
        suppressed {
            VideoEngine.stop()
            lastKind = Kind.AUDIO
            LiveEngine.play(song, baseSource, guideFile,
                semitones, tempoPercent, startMs, bufferingInitially)
        }
        notifyChanged()
    }

    /**
     * Video con tonalita'/tempo realtime: audio decodificato da
     * LiveEngine (pitch/tempo istantanei) + immagini mute del
     * MediaPlayer alla velocita' del tempo, riallineate dal ticker
     * del servizio. Se il video non ha traccia audio, LiveEngine
     * segnala errore e resta il video originale muto: la UI lo dichiara.
     */
    fun playVideo(song: Song, source: MediaSource, startMs: Long = 0L) {
        suppressed {
            lastKind = Kind.VIDEO
            VideoEngine.play(song, source, startMs, muted = true,
                speed = song.tempoPercent / 100f)
            LiveEngine.guideGain = song.guideGain
            LiveEngine.play(song, source, null,
                song.semitones, song.tempoPercent, startMs)
        }
        notifyChanged()
    }

    /** Unico ingresso play: audio o video, libreria o telefono. */
    fun playSong(song: Song, startMs: Long = 0L) {
        if (song.isVideo) playVideo(song, song.mediaSource(), startMs)
        else playAudio(song, song.mediaSource(), Store.guideOf(song),
            song.semitones, song.tempoPercent, startMs)
    }

    // Coda Musica sul telefono: successivo/precedente da Live,
    // notifica e cuffie. Senza coda, avanti/indietro = +10/-10s.
    @Volatile var onSkipNext: (() -> Boolean)? = null
    @Volatile var onSkipPrevious: (() -> Boolean)? = null

    fun skipNext() {
        if (onSkipNext?.invoke() != true) seekBy(10_000L)
    }

    fun skipPrevious() {
        if (onSkipPrevious?.invoke() != true) seekBy(-10_000L)
    }

    /** Ticker servizio: immagini video allineate all'audio pitchato. */
    fun syncCompanionVideo() {
        val audio = LiveEngine.state.value
        if (audio.playing && VideoEngine.companionMuted &&
            VideoEngine.state.value.playing) {
            VideoEngine.setSpeed(audio.tempoPercent / 100f)
            VideoEngine.syncTo(audio.positionMs)
        }
    }

    fun pause() {
        // Audio e video compagno insieme, sempre.
        if (LiveEngine.state.value.playing) LiveEngine.pause()
        if (VideoEngine.state.value.playing) VideoEngine.pause()
    }

    fun resume() {
        if (LiveEngine.state.value.playing) LiveEngine.resume()
        if (VideoEngine.state.value.playing) VideoEngine.resume()
    }

    fun toggle() {
        val s = activeState()
        if (!s.playing) return
        if (s.paused) resume() else pause()
    }

    fun stop() {
        // Stop utente: anche il download cache YouTube si ferma
        // (la cache resta per la ripresa, non è una libreria).
        YouTubeEngine.cancelActive()
        suppressed {
            LiveEngine.stop()
            VideoEngine.stop()
        }
        notifyChanged()
    }

    fun seekTo(ms: Long) {
        if (LiveEngine.state.value.playing) LiveEngine.seekTo(ms)
        if (VideoEngine.state.value.playing) VideoEngine.seekTo(ms)
    }

    fun seekBy(deltaMs: Long) {
        val s = activeState()
        if (!s.playing) return
        seekTo(s.positionMs + deltaMs)
    }
}

package com.davide.karaokelibera.core

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import androidx.core.content.ContextCompat
import com.davide.karaokelibera.AppState
import com.davide.karaokelibera.MainActivity

/**
 * Foreground service mediaPlayback + MediaSession di sistema, unico
 * per base audio E video (PlaybackController): notifica e schermata
 * di blocco con -10s / Play-Pausa / +10s / Stop, pulsanti cuffie e
 * Bluetooth (play/pausa, avanti/indietro = +10/-10, stop).
 *
 * In più, rispetto alla base v1.1.0:
 * - audio focus: pausa su perdita transitoria (chiamata, navigatore)
 *   con ripresa automatica al ritorno, pausa definitiva su perdita
 *   permanente, niente ducking (la base non si abbassa sotto le
 *   indicazioni vocali: si ferma e riparte);
 * - ACTION_AUDIO_BECOMING_NOISY: cuffie scollegate = pausa immediata;
 * - ticker posizione (1s): la sessione ripubblica posizione/velocità
 *   reali (tempo % incluso), così lockscreen e cuffie non derivano;
 * - stopWithTask nel manifest + onTaskRemoved: via dalla lista
 *   recenti = riproduzione fermata, niente audio zombie;
 * - timeout pausa (10 min) e START_NOT_STICKY: servizio in pausa
 *   dimenticato o riavviato dal sistema senza brano si chiude da
 *   solo invece di restare appeso;
 * - refresh sempre sul main thread (i motori notificano anche dai
 *   loro thread di riproduzione);
 * - permesso notifiche negato: il servizio parte comunque (sessione,
 *   lockscreen e cuffie funzionano), la notifica semplicemente non
 *   viene mostrata finché il permesso non viene concesso.
 */
class PlaybackService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private var session: MediaSession? = null
    private var destroyed = false
    private var shuttingDown = false

    // Audio focus
    private var audioManager: AudioManager? = null
    private var focusRequest: AudioFocusRequest? = null
    private var focusHeld = false
    private var hasFocus = false
    private var focusPaused = false
    private var resumeOnFocusGain = false

    // Ticker / timeout pausa / dedupe refresh
    private var pausedSinceMs = 0L
    private var lastMetadataKey: String? = null
    private var lastNotificationKey: String? = null
    private var notifDisabledLogged = false
    private var refreshing = false
    // Grazia fine brano: la coda telefono fa partire il successivo
    // subito; chiudere il servizio all'istante rischierebbe che
    // onDestroy fermi il brano appena partito.
    private val pendingShutdown = Runnable {
        if (!destroyed && !PlaybackController.isActive()) shutdown()
    }
    private var refreshPending = false
    private var forcePending = false

    private val ticker = object : Runnable {
        override fun run() {
            if (destroyed || shuttingDown) return
            val s = PlaybackController.activeState()
            if (!s.playing) {
                refresh() // zombie: chiudi il servizio
                return
            }
            PlaybackController.syncCompanionVideo()
            publishSession(s)
            if (s.paused && pausedSinceMs > 0 &&
                SystemClock.elapsedRealtime() - pausedSinceMs >= PAUSED_TIMEOUT_MS) {
                AppState.addLog("Servizio: pausa da oltre " +
                    "${PAUSED_TIMEOUT_MS / 60000} min, fermo tutto (niente zombie)")
                stopByUser()
                return
            }
            main.postDelayed(this, if (s.paused) 5_000L else 1_000L)
        }
    }

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != AudioManager.ACTION_AUDIO_BECOMING_NOISY)
                return
            val s = PlaybackController.activeState()
            if (s.playing && !s.paused) {
                AppState.addLog("Cuffie/uscita scollegata (noisy): pausa")
                pauseByUser()
            }
        }
    }

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_GAIN -> {
                hasFocus = true
                if (resumeOnFocusGain) {
                    resumeOnFocusGain = false
                    focusPaused = false
                    val s = PlaybackController.activeState()
                    if (s.playing && s.paused) {
                        AppState.addLog("Audio focus tornato: ripresa automatica")
                        PlaybackController.resume()
                    }
                }
                refresh()
            }
            AudioManager.AUDIOFOCUS_LOSS -> {
                hasFocus = false
                resumeOnFocusGain = false
                focusPaused = false
                val s = PlaybackController.activeState()
                if (s.playing && !s.paused) {
                    AppState.addLog("Audio focus perso (definitivo): pausa")
                    PlaybackController.pause()
                }
                abandonAudioFocus()
                refresh()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                // Niente ducking per una base karaoke: pausa e ripresa
                // automatica quando il focus torna. La richiesta resta
                // attiva, altrimenti il GAIN non arriverebbe mai.
                hasFocus = false
                val s = PlaybackController.activeState()
                if (s.playing && !s.paused) {
                    resumeOnFocusGain = true
                    focusPaused = true
                    AppState.addLog("Audio focus interrotto (chiamata/" +
                        "navigatore): pausa, riprendo da solo")
                    PlaybackController.pause()
                }
                refresh()
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        audioManager = getSystemService(AudioManager::class.java)
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(
            CHANNEL, "Riproduzione karaoke",
            NotificationManager.IMPORTANCE_LOW).apply {
            description = "Controlli base/video karaoke: -10s, " +
                "Play/Pausa, +10s, Stop"
            setShowBadge(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        })
        if (!nm.areNotificationsEnabled() && !notifDisabledLogged) {
            notifDisabledLogged = true
            AppState.addLog("Permesso notifiche negato: riproduzione e " +
                "controlli da blocco/cuffie attivi, notifica non mostrata")
        }
        session = MediaSession(this, "KaraokeLibera").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = resumeByUser()
                override fun onPause() = pauseByUser()
                override fun onStop() = stopByUser()
                override fun onSeekTo(pos: Long) {
                    PlaybackController.seekTo(pos); refresh()
                }
                override fun onRewind() = seekByUser(-SEEK_STEP_MS)
                override fun onFastForward() = seekByUser(SEEK_STEP_MS)
                // Cuffie BT: avanti/indietro = brano successivo/
                // precedente della coda telefono; senza coda +10/-10s.
                override fun onSkipToNext() {
                    PlaybackController.skipNext(); refresh()
                }
                override fun onSkipToPrevious() {
                    PlaybackController.skipPrevious(); refresh()
                }
                override fun onMediaButtonEvent(
                    mediaButtonIntent: Intent): Boolean {
                    val event = keyEventOf(mediaButtonIntent)
                    return if (event != null && handleMediaKey(event)) true
                    else super.onMediaButtonEvent(mediaButtonIntent)
                }
            }, main)
            @Suppress("DEPRECATION")
            setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS or
                MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS)
            setMediaButtonReceiver(PendingIntent.getService(
                this@PlaybackService, 10,
                Intent(this@PlaybackService, PlaybackService::class.java)
                    .setAction(Intent.ACTION_MEDIA_BUTTON),
                PendingIntent.FLAG_IMMUTABLE or
                    PendingIntent.FLAG_UPDATE_CURRENT))
            isActive = true
        }
        PlaybackController.onStateChanged = { refresh() }
        ContextCompat.registerReceiver(
            this, noisyReceiver,
            IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
            ContextCompat.RECEIVER_NOT_EXPORTED)
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIF_ID, buildNotification(),
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            } else {
                startForeground(NOTIF_ID, buildNotification())
            }
        } catch (e: Exception) {
            // Avvio foreground rifiutato dal sistema: niente crash e
            // niente audio senza controlli, onDestroy ferma tutto.
            AppState.addLog("Servizio riproduzione: startForeground " +
                "rifiutato: ${e.message}")
            stopSelf()
            return
        }
        AppState.addLog("Servizio riproduzione avviato " +
            "(audio+video, -10/Play-Pausa/+10/Stop, focus, noisy)")
        startTicker()
        refresh(forceNotification = true)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            Intent.ACTION_MEDIA_BUTTON -> {
                keyEventOf(intent)?.let { handleMediaKey(it) }
                refresh()
            }
            ACTION_PAUSE -> pauseByUser()
            ACTION_RESUME -> resumeByUser()
            ACTION_REWIND_10 -> seekByUser(-SEEK_STEP_MS)
            ACTION_FORWARD_10 -> seekByUser(SEEK_STEP_MS)
            ACTION_STOP -> stopByUser()
            else -> {
                // Avvio dalla UI (o riavvio sistema con intent null):
                // se non sta suonando niente è uno zombie, chiudi.
                if (!PlaybackController.isActive()) {
                    AppState.addLog("Servizio avviato senza riproduzione " +
                        "attiva: mi chiudo (niente zombie)")
                    shutdown()
                } else refresh(forceNotification = true)
            }
        }
        // Mai sticky: se il sistema uccide il processo non deve
        // resuscitare un servizio senza brano.
        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // stopWithTask="true" nel manifest fa già il grosso; qui
        // fermiamo anche i motori, così l'audio non resta zombie.
        AppState.addLog("App rimossa dalle recenti: fermo la riproduzione")
        PlaybackController.stop()
        shutdown()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        destroyed = true
        main.removeCallbacks(ticker)
        main.removeCallbacks(pendingShutdown)
        runCatching { unregisterReceiver(noisyReceiver) }
        PlaybackController.onStateChanged = null
        // shuttingDown = chiusura nostra a riproduzione ferma: un
        // eventuale successivo gia' partito non va fermato.
        if (!shuttingDown && PlaybackController.isActive())
            PlaybackController.stop()
        abandonAudioFocus()
        session?.isActive = false
        session?.release()
        session = null
        AppState.addLog("Servizio riproduzione fermato")
        super.onDestroy()
    }

    // ------------------------------------------------------------ azioni

    private fun pauseByUser() {
        // Pausa voluta: niente ripresa automatica, focus rilasciato.
        resumeOnFocusGain = false
        focusPaused = false
        PlaybackController.pause()
        refresh()
    }

    private fun resumeByUser() {
        resumeOnFocusGain = false
        focusPaused = false
        PlaybackController.resume()
        refresh() // richiede l'audio focus; se negato/delayed, ripausa
    }

    private fun stopByUser() {
        resumeOnFocusGain = false
        focusPaused = false
        PlaybackController.stop()
        refresh() // !playing -> shutdown
    }

    private fun seekByUser(deltaMs: Long) {
        PlaybackController.seekBy(deltaMs)
        // Seek in pausa = utente presente: il timeout riparte da ora.
        if (PlaybackController.activeState().paused)
            pausedSinceMs = SystemClock.elapsedRealtime()
        refresh()
    }

    private fun handleMediaKey(event: KeyEvent): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN || event.repeatCount > 0)
            return false
        return when (event.keyCode) {
            KeyEvent.KEYCODE_MEDIA_PLAY -> { resumeByUser(); true }
            KeyEvent.KEYCODE_MEDIA_PAUSE -> { pauseByUser(); true }
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            KeyEvent.KEYCODE_HEADSETHOOK -> {
                val s = PlaybackController.activeState()
                if (s.playing && s.paused) resumeByUser() else pauseByUser()
                true
            }
            KeyEvent.KEYCODE_MEDIA_STOP -> { stopByUser(); true }
            KeyEvent.KEYCODE_MEDIA_REWIND -> {
                seekByUser(-SEEK_STEP_MS); true
            }
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                PlaybackController.skipPrevious(); refresh(); true
            }
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                seekByUser(SEEK_STEP_MS); true
            }
            KeyEvent.KEYCODE_MEDIA_NEXT -> {
                PlaybackController.skipNext(); refresh(); true
            }
            else -> false
        }
    }

    private fun keyEventOf(intent: Intent): KeyEvent? =
        if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT) as? KeyEvent
        }

    // --------------------------------------------------------- audio focus

    /** True se possiamo suonare; se no, mette in pausa da solo. */
    private fun ensureAudioFocus(): Boolean {
        if (hasFocus) return true
        val am = audioManager ?: return true
        val request = focusRequest ?: AudioFocusRequest.Builder(
            AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build())
            .setOnAudioFocusChangeListener(focusListener, main)
            .setWillPauseWhenDucked(true)
            .setAcceptsDelayedFocusGain(true)
            .build()
            .also { focusRequest = it }
        return when (am.requestAudioFocus(request)) {
            AudioManager.AUDIOFOCUS_REQUEST_GRANTED -> {
                focusHeld = true
                hasFocus = true
                true
            }
            AudioManager.AUDIOFOCUS_REQUEST_DELAYED -> {
                focusHeld = true
                hasFocus = false
                val s = PlaybackController.activeState()
                if (s.playing && !s.paused) {
                    resumeOnFocusGain = true
                    focusPaused = true
                    AppState.addLog("Audio focus in attesa (altra app/" +
                        "chiamata): pausa finché non si libera")
                    PlaybackController.pause()
                }
                false
            }
            else -> {
                focusHeld = false
                hasFocus = false
                resumeOnFocusGain = false
                focusPaused = false
                val s = PlaybackController.activeState()
                if (s.playing && !s.paused) {
                    AppState.addLog("Audio focus negato: pausa")
                    PlaybackController.pause()
                }
                false
            }
        }
    }

    private fun abandonAudioFocus() {
        if (focusHeld) {
            focusRequest?.let {
                runCatching { audioManager?.abandonAudioFocusRequest(it) }
            }
        }
        focusHeld = false
        hasFocus = false
    }

    // ------------------------------------------------------------- refresh

    /**
     * Sempre sul main thread, anche quando a chiamare è il thread di
     * riproduzione di LiveEngine (fine brano/errore decoder).
     */
    private fun refresh(forceNotification: Boolean = false) {
        if (destroyed) return
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post { refresh(forceNotification) }
            return
        }
        if (refreshing) {
            refreshPending = true
            forcePending = forcePending || forceNotification
            return
        }
        refreshing = true
        try {
            var force = forceNotification
            do {
                refreshPending = false
                val f = force || forcePending
                forcePending = false
                force = false
                refreshOnMain(f)
            } while (refreshPending && !destroyed)
        } finally {
            refreshing = false
        }
    }

    private fun refreshOnMain(forceNotification: Boolean) {
        var s = PlaybackController.activeState()
        if (!s.playing) {
            publishSession(s)
            main.removeCallbacks(pendingShutdown)
            main.postDelayed(pendingShutdown, 700L)
            return
        }
        main.removeCallbacks(pendingShutdown)
        if (!s.paused) {
            ensureAudioFocus() // se fallisce, ha già messo in pausa
            s = PlaybackController.activeState()
        } else if (!focusPaused && focusHeld) {
            // Pausa voluta dall'utente (anche da UI): libera il focus
            // per le altre app. Se è pausa da focus, la richiesta
            // resta attiva per ricevere il GAIN.
            abandonAudioFocus()
        }
        publishSession(s)
        notifyIfNeeded(s, forceNotification)
        startTicker()
    }

    /** Metadati + stato/posizione/velocità alla sessione di sistema. */
    private fun publishSession(s: EngineState) {
        if (s.playing && s.paused) {
            if (pausedSinceMs == 0L)
                pausedSinceMs = SystemClock.elapsedRealtime()
        } else {
            pausedSinceMs = 0L
        }
        val kind = PlaybackController.activeKind()
        val metadataKey = "${s.title}|${s.artist}|${s.durationMs}|$kind"
        if (metadataKey != lastMetadataKey) {
            lastMetadataKey = metadataKey
            session?.setMetadata(MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE,
                    s.title.ifBlank { "KaraokeLibera" })
                .putString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE,
                    s.title.ifBlank { "KaraokeLibera" })
                .putString(MediaMetadata.METADATA_KEY_ARTIST,
                    s.artist.ifBlank { "KaraokeLibera live" })
                .putString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE,
                    s.artist.ifBlank {
                        if (kind == PlaybackController.Kind.VIDEO)
                            "Video karaoke" else "Base karaoke"
                    })
                .putLong(MediaMetadata.METADATA_KEY_DURATION, s.durationMs)
                .build())
        }
        session?.setPlaybackState(PlaybackState.Builder()
            .setState(
                when {
                    !s.playing -> PlaybackState.STATE_STOPPED
                    s.buffering && !s.paused -> PlaybackState.STATE_BUFFERING
                    s.paused -> PlaybackState.STATE_PAUSED
                    else -> PlaybackState.STATE_PLAYING
                },
                s.positionMs,
                // Velocità reale in tempo-brano (tempo % sull'audio,
                // 0 in pausa): la lockscreen estrapola senza derivare.
                PlaybackController.playbackSpeed(),
                SystemClock.elapsedRealtime())
            .setActions(
                PlaybackState.ACTION_PLAY or
                    PlaybackState.ACTION_PAUSE or
                    PlaybackState.ACTION_PLAY_PAUSE or
                    PlaybackState.ACTION_STOP or
                    PlaybackState.ACTION_SEEK_TO or
                    PlaybackState.ACTION_REWIND or
                    PlaybackState.ACTION_FAST_FORWARD or
                    PlaybackState.ACTION_SKIP_TO_NEXT or
                    PlaybackState.ACTION_SKIP_TO_PREVIOUS)
            .build())
    }

    private fun notifyIfNeeded(s: EngineState, force: Boolean) {
        val kind = PlaybackController.activeKind()
        val key = "${s.title}|${s.artist}|${s.paused}|${s.buffering}|$kind"
        if (!force && key == lastNotificationKey) return
        val nm = getSystemService(NotificationManager::class.java)
        if (!nm.areNotificationsEnabled()) {
            // Permesso negato: niente notify a vuoto, e la chiave non
            // viene segnata, così al primo refresh dopo la concessione
            // la notifica compare.
            if (!notifDisabledLogged) {
                notifDisabledLogged = true
                AppState.addLog("Permesso notifiche negato: controlli " +
                    "da blocco/cuffie attivi, notifica non mostrata")
            }
            return
        }
        lastNotificationKey = key
        nm.notify(NOTIF_ID, buildNotification())
    }

    private fun startTicker() {
        if (destroyed || shuttingDown) return
        main.removeCallbacks(ticker)
        main.postDelayed(ticker, 1_000L)
    }

    private fun shutdown() {
        if (shuttingDown || destroyed) return
        shuttingDown = true
        main.removeCallbacks(ticker)
        main.removeCallbacks(pendingShutdown)
        abandonAudioFocus()
        session?.isActive = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun buildNotification(): Notification {
        val s = PlaybackController.activeState()
        val isVideo = PlaybackController.activeKind() ==
            PlaybackController.Kind.VIDEO
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        fun action(act: String, code: Int) = PendingIntent.getService(
            this, code,
            Intent(this, PlaybackService::class.java).setAction(act),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        fun notifAction(iconRes: Int, label: String, act: String, code: Int) =
            Notification.Action.Builder(
                Icon.createWithResource(this, iconRes), label,
                action(act, code)).build()
        val builder = Notification.Builder(this, CHANNEL)
            .setContentTitle(s.title.ifBlank { "KaraokeLibera" })
            .setContentText(when {
                s.paused -> "In pausa — tocca per tornare alla serata"
                s.buffering -> "Preparazione video…"
                isVideo -> "Video karaoke in riproduzione"
                else -> "Base karaoke in riproduzione"
            })
            .setSubText(s.artist.ifBlank {
                if (isVideo) "KaraokeLibera · video" else "KaraokeLibera · live"
            })
            .setSmallIcon(
                if (s.paused) android.R.drawable.ic_media_play
                else android.R.drawable.ic_media_pause)
            .setContentIntent(open)
            // Swipe via in pausa = Stop (deleteIntent): niente
            // servizio appeso senza notifica.
            .setDeleteIntent(action(ACTION_STOP, 9))
            .setOngoing(s.playing && !s.paused)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(Notification.CATEGORY_TRANSPORT)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
        // Ordine richiesto: -10s / Play-Pausa / +10s / Stop.
        builder.addAction(notifAction(
            android.R.drawable.ic_media_rew, "-10s", ACTION_REWIND_10, 4))
        if (s.paused) builder.addAction(notifAction(
            android.R.drawable.ic_media_play, "Play", ACTION_RESUME, 1))
        else builder.addAction(notifAction(
            android.R.drawable.ic_media_pause, "Pausa", ACTION_PAUSE, 2))
        builder.addAction(notifAction(
            android.R.drawable.ic_media_ff, "+10s", ACTION_FORWARD_10, 5))
        builder.addAction(notifAction(
            android.R.drawable.ic_menu_close_clear_cancel, "Stop",
            ACTION_STOP, 3))
        session?.sessionToken?.let {
            builder.setStyle(Notification.MediaStyle().setMediaSession(it)
                .setShowActionsInCompactView(0, 1, 2))
        }
        return builder.build()
    }

    companion object {
        private const val CHANNEL = "karaoke_playback"
        private const val NOTIF_ID = 42
        private const val SEEK_STEP_MS = 10_000L
        private const val PAUSED_TIMEOUT_MS = 10 * 60_000L
        const val ACTION_PAUSE = "com.davide.karaokelibera.PAUSE"
        const val ACTION_RESUME = "com.davide.karaokelibera.RESUME"
        const val ACTION_REWIND_10 = "com.davide.karaokelibera.REWIND_10"
        const val ACTION_FORWARD_10 = "com.davide.karaokelibera.FORWARD_10"
        const val ACTION_STOP = "com.davide.karaokelibera.STOP"
    }
}

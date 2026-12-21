package com.davide.karaokelibera

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableStateOf
import com.davide.karaokelibera.core.PhoneMusic
import com.davide.karaokelibera.core.Store
import com.davide.karaokelibera.core.YouTubeLogic
import com.davide.karaokelibera.core.YouTubeStore
import com.davide.karaokelibera.ui.KaraokeLiberaApp

/**
 * Contratto suite: extra standard per origine/titolo, più artista,
 * durata e traccia guida per i ponti VoceLibera/VideoLibera.
 * - ORIGIN: package/nome dell'app mittente
 * - TITLE / ARTIST: titolo e artista per ricerca testo LRCLIB
 * - DURATION_MS: durata attesa, per avviso versione incompatibile
 * - GUIDE_URI: voce guida opzionale (deve stare anche in ClipData,
 *   altrimenti il grant di lettura non la copre)
 * - MODE: "karaoke" / "live" apre la scheda Live
 * - ALBUM / YEAR / TRACK / GENRE / COVER_URI (v1.1.0, opzionali):
 *   metadati estesi da VoceLibera; COVER_URI deve stare anche in
 *   ClipData per il grant. Mittenti vecchi senza questi extra
 *   continuano a funzionare: i metadati si leggono dal file.
 */
object SuiteContract {
    const val EXTRA_ORIGIN = "com.davide.suite.ORIGIN"
    const val EXTRA_TITLE = "com.davide.suite.TITLE"
    const val EXTRA_ARTIST = "com.davide.suite.ARTIST"
    const val EXTRA_DURATION_MS = "com.davide.suite.DURATION_MS"
    const val EXTRA_GUIDE_URI = "com.davide.suite.GUIDE_URI"
    const val EXTRA_MODE = "com.davide.suite.MODE"
    const val EXTRA_ALBUM = "com.davide.suite.ALBUM"
    const val EXTRA_YEAR = "com.davide.suite.YEAR"
    const val EXTRA_TRACK = "com.davide.suite.TRACK"
    const val EXTRA_GENRE = "com.davide.suite.GENRE"
    const val EXTRA_COVER_URI = "com.davide.suite.COVER_URI"
}

data class IncomingShare(
    val uris: List<Uri>,
    val origin: String?,
    val title: String?,
    val artist: String?,
    val durationMs: Long,
    val guideUri: Uri?,
    val mode: String?,
    val album: String? = null,
    val year: String? = null,
    val track: String? = null,
    val genre: String? = null,
    val coverUri: Uri? = null,
    val stamp: Long = System.nanoTime(),
)

/** Link YouTube aperto/condiviso verso KaraokeLibera (v1.3.0). */
data class IncomingYouTube(val videoId: String, val stamp: Long = System.nanoTime())

class MainActivity : ComponentActivity() {
    private val incoming = mutableStateOf<IncomingShare?>(null)
    private val incomingYouTube = mutableStateOf<IncomingYouTube?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppState.init(applicationContext)
        Store.init(applicationContext)
        PhoneMusic.init(applicationContext)
        YouTubeStore.init(applicationContext)
        handleIntent(intent)
        setContent { KaraokeLiberaApp(incoming.value, incomingYouTube.value) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        // Link YouTube (VIEW https o SEND text/plain): scheda YouTube,
        // analisi e riproduzione con pitch/tempo. Niente account.
        val ytId = YouTubeLogic.extractVideoId(intent?.dataString)
            ?: YouTubeLogic.extractVideoId(
                intent?.getStringExtra(Intent.EXTRA_TEXT))
        if (ytId != null) {
            AppState.addLog("Handoff YouTube: id=$ytId action=${intent?.action}")
            incomingYouTube.value = IncomingYouTube(ytId)
            return
        }
        runCatching { extract(intent) }
            .onFailure { AppState.addLog("Intent ingresso illeggibile: ${it.message}") }
            .getOrNull()?.let { incoming.value = it }
    }

    private fun extract(intent: Intent?): IncomingShare? {
        if (intent == null) return null
        val uris = when (intent.action) {
            Intent.ACTION_VIEW -> listOfNotNull(intent.data)
            Intent.ACTION_SEND -> listOfNotNull(
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri)
            Intent.ACTION_SEND_MULTIPLE ->
                @Suppress("DEPRECATION")
                (intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)
                    ?: emptyList())
            else -> emptyList()
        }
        if (uris.isEmpty()) return null
        return IncomingShare(
            uris = uris,
            origin = intent.getStringExtra(SuiteContract.EXTRA_ORIGIN),
            title = intent.getStringExtra(SuiteContract.EXTRA_TITLE)
                ?: intent.getStringExtra(Intent.EXTRA_TITLE)
                ?: intent.getStringExtra(Intent.EXTRA_SUBJECT),
            artist = intent.getStringExtra(SuiteContract.EXTRA_ARTIST),
            durationMs = intent.getLongExtra(SuiteContract.EXTRA_DURATION_MS, 0L),
            guideUri = (@Suppress("DEPRECATION")
                intent.getParcelableExtra(SuiteContract.EXTRA_GUIDE_URI) as? Uri)
                ?: intent.clipData?.let { cd ->
                    if (cd.itemCount > 1) cd.getItemAt(1).uri else null
                },
            mode = intent.getStringExtra(SuiteContract.EXTRA_MODE),
            album = intent.getStringExtra(SuiteContract.EXTRA_ALBUM),
            year = intent.getStringExtra(SuiteContract.EXTRA_YEAR),
            track = intent.getStringExtra(SuiteContract.EXTRA_TRACK),
            genre = intent.getStringExtra(SuiteContract.EXTRA_GENRE),
            coverUri = @Suppress("DEPRECATION")
                intent.getParcelableExtra(SuiteContract.EXTRA_COVER_URI) as? Uri,
        ).also {
            AppState.addLog("Handoff: action=${intent.action} mode=${it.mode ?: "-"} " +
                "origin=${it.origin ?: "-"} stream=${it.uris.size} " +
                "guida=${if (it.guideUri != null) "sì" else "no"} " +
                "album=${it.album ?: "-"} copertina=${if (it.coverUri != null) "sì" else "no"} " +
                "durataMs=${it.durationMs} clipItems=${intent.clipData?.itemCount ?: 0}")
        }
    }
}

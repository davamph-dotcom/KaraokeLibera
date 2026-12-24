package com.davide.karaokelibera.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.material3.IconButton
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.davide.karaokelibera.AppState
import com.davide.karaokelibera.ui.theme.AppPalette
import com.davide.karaokelibera.ui.theme.BackgroundStyle
import com.davide.karaokelibera.ui.theme.ThemeMode
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Schermate comuni della suite (v1.2), aperte dall'ingranaggio flottante:
 * Aspetto (stessi sfondi/temi/palette di TrascriviLibera), Le tue app,
 * Condividi KaraokeLibera (v1.1.2, APK base+split/QR locale come
 * VoceLibera v2.0.2), Info/limiti/licenze e log tecnico copiabile.
 */

@Composable
private fun SuiteCard(content: @Composable () -> Unit) {
    Card(
        Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) { Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { content() } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppearanceScreen(
    background: BackgroundStyle, onBackground: (BackgroundStyle) -> Unit,
    themeMode: ThemeMode, onThemeMode: (ThemeMode) -> Unit,
    palette: AppPalette, onPalette: (AppPalette) -> Unit,
    animated: Boolean, onAnimated: (Boolean) -> Unit,
    glassIntensity: Float, onGlassIntensity: (Float) -> Unit,
    onBack: () -> Unit, onMessage: (String) -> Unit,
) {
    val insets = WindowInsets.systemBars.union(WindowInsets.displayCutout).asPaddingValues()
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(
            PaddingValues(start = 16.dp, end = 16.dp,
                top = insets.calculateTopPadding() + 12.dp,
                bottom = insets.calculateBottomPadding() + 32.dp)),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Indietro",
                    tint = MaterialTheme.colorScheme.onSurface)
            }
            Column {
                Text("Aspetto", style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                Text("Sfondo, tema, colori e le tue app",
                    style = MaterialTheme.typography.bodySmall, maxLines = 1, softWrap = false)
            }
        }
        SuiteCard {
            Text("Sfondo", style = MaterialTheme.typography.titleLarge)
            BackgroundStyle.entries.forEach { style ->
                val selected = background == style
                Row(
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .border(
                            if (selected) 2.dp else 1.dp,
                            if (selected) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.outlineVariant,
                            RoundedCornerShape(20.dp),
                        )
                        .clickable { onBackground(style) }
                        .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BackgroundPreview(style)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(style.label, style = MaterialTheme.typography.titleMedium, maxLines = 1, softWrap = false)
                        Text(
                            style.desc, style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (selected) Text("✓", style = MaterialTheme.typography.titleLarge)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Animazione sfondo", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "Si mette in pausa da sola durante elaborazioni ed export",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = animated, onCheckedChange = onAnimated)
            }
            if (background != BackgroundStyle.MINIMALE) {
                Text("Intensità vetro: ${(glassIntensity * 100).toInt()}%", style = MaterialTheme.typography.bodyLarge)
                Slider(
                    value = glassIntensity,
                    onValueChange = onGlassIntensity,
                    valueRange = 0f..1f,
                    thumb = {
                        Box(
                            Modifier.size(22.dp).clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary)
                                .border(2.dp, MaterialTheme.colorScheme.onPrimary, CircleShape)
                        )
                    },
                )
            }
        }
        SuiteCard {
            Text("Tema", style = MaterialTheme.typography.titleLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ThemeMode.entries.forEach { mode ->
                    FilterChip(
                        selected = themeMode == mode,
                        onClick = { onThemeMode(mode) },
                        label = { Text(mode.label, maxLines = 1, softWrap = false) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            Text("Colori", style = MaterialTheme.typography.titleLarge)
            Text(
                "\"Sistema\" segue i colori Material You del telefono; cerchi e forme " +
                    "geometriche seguono la palette scelta.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            AppPalette.entries.chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    row.forEach { entry ->
                        FilterChip(
                            selected = palette == entry,
                            onClick = { onPalette(entry) },
                            label = { Text(entry.label, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
                            leadingIcon = { Box(Modifier.size(12.dp).clip(CircleShape).background(entry.seed)) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
        SuiteAppsCard(onMessage)
        SuiteUpdateCard(onMessage)
        ShareAppCard(onMessage)
        InfoCard()
        LogCard(onMessage)
        Spacer(Modifier.height(8.dp))
    }
}

private data class SuiteApp(val name: String, val desc: String, val pkg: String)

private val suiteApps = listOf(
    SuiteApp("GuidedDebloat", "Debloat guidato senza root", "com.example.guideddebloat"),
    SuiteApp("All the Way Transfer", "Trasferimento dati Android → Android", "com.davide.allthewaytransfer"),
    SuiteApp("VoceLibera", "Voce e base separate sul telefono", "com.davide.vocelibera"),
    SuiteApp("TrascriviLibera", "Trascrizione offline con interlocutori", "com.davide.trascrivilibera"),
    SuiteApp("AudioLibera", "Editor audio fine sul telefono", "com.davide.audiolibera"),
    SuiteApp("VideoLibera", "Convertitore e video karaoke", "com.davide.videolibera"),
)

@Composable
private fun SuiteAppsCard(onMessage: (String) -> Unit) {
    val ctx = LocalContext.current
    // Le tre app della suite sono dichiarate in <queries> nel manifest:
    // rilevamento affidabile senza QUERY_ALL_PACKAGES.
    val installed = remember {
        suiteApps.associate { it.pkg to (ctx.packageManager.getLaunchIntentForPackage(it.pkg) != null) }
    }
    SuiteCard {
        Text("Le tue app", style = MaterialTheme.typography.titleLarge)
        Text(
            "La suite: stesso aspetto e stesso ingranaggio in ogni app.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        suiteApps.forEach { app ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(app.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, softWrap = false)
                    Text(
                        app.desc, style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (installed[app.pkg] == true) {
                    Button(onClick = {
                        val intent = ctx.packageManager.getLaunchIntentForPackage(app.pkg)
                        if (intent != null) {
                            AppState.addLog("Suite: apro ${app.name}")
                            ctx.startActivity(intent)
                        } else onMessage("${app.name} non avviabile")
                    }) { Text("Apri", maxLines = 1, softWrap = false) }
                } else {
                    Text(
                        "Non installata", style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, softWrap = false,
                    )
                }
            }
        }
    }
}

@Composable
private fun InfoCard() {
    SuiteCard {
        Text("Info, limiti e licenze", style = MaterialTheme.typography.titleLarge)
        Text(
            "• KaraokeLibera v1.3.0: serata karaoke live sul telefono — " +
                "sorgenti Telefono / Basi divise / YouTube, Live e " +
                "coda cantanti con tonalità per " +
                "cantante, testo sincronizzato grande, microfono con " +
                "riverbero e uscite TV. Codice originale, senza account " +
                "né pubblicità.\n" +
                "• Tonalità ±12 semitoni e tempo 50–150% in tempo reale " +
                "sulle basi audio (motore WSOLA originale della suite, " +
                "latenza ~60 ms + buffer): artefatti possibili oltre " +
                "±7 semitoni. Cambio semitoni/tempo ISTANTANEO in " +
                "ascolto, senza riavvio né eco. Anche sui video: audio " +
                "pitchato in realtime e immagini alla velocità del " +
                "tempo; per la TV prepara il file trasposto in Uscite.\n" +
                "• Musica sul telefono (v1.2.0, scheda Telefono): tutti " +
                "i brani audio/video già sul telefono da MediaStore, " +
                "senza copia dei file, con ricerca, filtri, artisti/" +
                "album/cartelle, coda successivo/precedente e cambio " +
                "brano immediato anche da Live. Preferenze globali + " +
                "per brano con reset. I brani offline delle app di " +
                "streaming (Amazon Music/Spotify, DRM) NON sono " +
                "accessibili e non compaiono.\n" +
                "• YouTube (v1.3.0, scheda YouTube): cerca basi " +
                "karaoke o apri/condividi un link; streaming " +
                "progressivo in cache temporanea a blocchi (parte " +
                "prima del download completo, seek con buffering " +
                "fuori dal già scaricato, cache max ~500 MB " +
                "svuotabile, NON una libreria permanente), semitoni/" +
                "tempo realtime in Live, testo LRCLIB dal titolo " +
                "ripulito. Uso personale, contenuti propri o con " +
                "licenza, rispetto di termini YouTube e diritti; " +
                "nessun account/cookie/bypass DRM/età/regione/" +
                "Premium. Estrattore NewPipeExtractor GPL-3.0: può " +
                "rompersi se YouTube cambia le firme.\n" +
                "• Controlli riproduzione (v1.1.1): base audio e video " +
                "nella stessa media session — notifica e schermata di " +
                "blocco con -10s / Play-Pausa / +10s / Stop, pulsanti " +
                "cuffie/Bluetooth (avanti/indietro = brano successivo/" +
                "precedente in coda, altrimenti +10/-10s), pausa " +
                "automatica a cuffie scollegate o chiamata in arrivo " +
                "con ripresa da sola, e stop rimuovendo l'app dalle " +
                "recenti. Senza permesso notifiche restano blocco e " +
                "cuffie, manca solo la notifica.\n" +
                "• Uscite: server locale con QR (pagina browser per TV/PC " +
                "sulla stessa Wi-Fi), DLNA/UPnP verso smart TV (es. " +
                "Hisense VIDAA) con file servito dal telefono. Google " +
                "Cast NON è incluso in v1: l'SDK Cast non è disponibile " +
                "nell'ambiente di build e richiede servizi Google; " +
                "alternative reali: pagina QR nel browser della TV, " +
                "DLNA, mirroring di sistema, HDMI. Buffer TV 1–5 s: " +
                "mai sincronia perfetta promessa; il microfono resta " +
                "sul telefono e non entra nello stream.\n" +
                "• Microfono: riverbero semplice locale, limiter anti-" +
                "feedback e mute rapido; con le casse del telefono il " +
                "rischio fischio è reale: cuffie o cassa esterna " +
                "consigliate, latenza dichiarata in Live.\n" +
                "• Testi da LRCLIB (gratuito, senza chiave, su richiesta, " +
                "fonte attribuita) o importati .lrc/.txt; Musixmatch non " +
                "incluso (chiave/licenza personale, futuro). I testi " +
                "sono dei rispettivi autori/editori.\n" +
                "• Metadati musicali (v1.1.0): artista/album/titolo/anno/" +
                "traccia/genere e copertina letti dai tag dei file importati " +
                "(ID3, Vorbis FLAC/OGG, MP4/M4A, WAV LIST INFO/id3), dagli " +
                "extra suite di VoceLibera (ALBUM/YEAR/TRACK/GENRE/COVER_URI) " +
                "o dal nome file \"Artista - Titolo\"; mostrati in libreria, " +
                "coda e Live, con ricerca su artista/titolo/album/genere e " +
                "ordinamento recenti/artista/titolo/album/anno. Limiti: tag " +
                "molto grandi o commenti OGG spezzati possono essere letti " +
                "solo in parte; i video mostrano i metadati se il contenitore " +
                "li espone.\n" +
                "• Condividi KaraokeLibera (v1.1.2, qui sopra): invia l'APK " +
                "installato (base + eventuali split, con SHA-256) a un telefono " +
                "che non ha l'app, dal menu di sistema (Quick Share/Bluetooth/" +
                "Wi-Fi Direct quando disponibili), salvandolo in " +
                "Download/KaraokeLibera (ZIP con LEGGIMI e SHA256SUMS se ci " +
                "sono split) o con QR locale temporaneo (token, 10 minuti, " +
                "stessa Wi-Fi o hotspot di sistema, porta effimera distinta " +
                "dal server TV 8765). Il ricevente deve essere Android 8.0+; " +
                "al primo avvio la libreria è vuota.\n" +
                "• Licenze: KaraokeLibera GPL-3.0; NewPipeExtractor " +
                "GPL-3.0 (YouTube); OkHttp Apache-2.0; desugar JDK " +
                "libs GPL-2.0 con eccezione classpath; ZXing " +
                "Apache-2.0 (QR); Jetpack Compose/Material3 " +
                "Apache-2.0; testi " +
                "LRCLIB (lrclib.net). Sfondi Tech e Stile PS2 nerd " +
                "disegni originali, nessun asset Sony.",
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun LogCard(onMessage: (String) -> Unit) {
    val ctx = LocalContext.current
    val entries by AppState.log.collectAsState()
    val crash by AppState.lastCrash.collectAsState()
    // Log completo persistente (sopravvive a crash/chiusura), non solo
    // le righe della sessione corrente.
    val logText = remember(entries, crash) { AppState.fullLogText() }
    SuiteCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Log tecnico", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            OutlinedButton(onClick = {
                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("KaraokeLibera log", logText))
                onMessage("Log copiato")
            }) {
                Icon(Icons.Filled.ContentCopy, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("Copia log", maxLines = 1, softWrap = false)
            }
        }
        Box(Modifier.fillMaxWidth().heightIn(max = 260.dp).verticalScroll(rememberScrollState())) {
            Text(
                logText.ifBlank { "—" },
                style = MaterialTheme.typography.bodyMedium,
                fontFamily = FontFamily.Monospace, fontSize = 11.sp,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                val send = android.content.Intent(
                    android.content.Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(android.content.Intent.EXTRA_SUBJECT,
                        "KaraokeLibera log")
                    putExtra(android.content.Intent.EXTRA_TEXT, logText)
                }
                runCatching {
                    ctx.startActivity(android.content.Intent.createChooser(
                        send, "Invia log"))
                }.onFailure { onMessage("Condivisione fallita: ${it.message}") }
            }) { Text("Condividi log", maxLines = 1, softWrap = false) }
            if (logText.isNotEmpty()) {
                OutlinedButton(onClick = { AppState.clearLog() }) {
                    Text("Svuota log", maxLines = 1, softWrap = false)
                }
            }
        }
    }
}

@Composable
private fun BackgroundPreview(style: BackgroundStyle) {
    Box(
        Modifier.size(width = 72.dp, height = 52.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(
                when (style) {
                    BackgroundStyle.MINIMALE -> Brush.verticalGradient(
                        listOf(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.surfaceContainer))
                    BackgroundStyle.CERCHI -> Brush.linearGradient(
                        listOf(Color(0xFF1D2B64), Color(0xFF3A1C71), Color(0xFF0E4D45)))
                    BackgroundStyle.TECH -> Brush.verticalGradient(
                        listOf(Color(0xFF02040F), Color(0xFF0A1B4D)))
                    BackgroundStyle.PS2NERD -> Brush.radialGradient(
                        listOf(Color(0xFF12307E), Color(0xFF02040F)))
                }
            )
    ) {
        Canvas(Modifier.fillMaxSize()) {
            when (style) {
                BackgroundStyle.MINIMALE -> {
                    drawRoundRect(
                        color = Color.White.copy(alpha = 0.9f),
                        topLeft = Offset(size.width * 0.15f, size.height * 0.25f),
                        size = Size(size.width * 0.7f, size.height * 0.22f),
                        cornerRadius = CornerRadius(8f, 8f),
                    )
                    drawRoundRect(
                        color = Color.White.copy(alpha = 0.7f),
                        topLeft = Offset(size.width * 0.15f, size.height * 0.58f),
                        size = Size(size.width * 0.5f, size.height * 0.22f),
                        cornerRadius = CornerRadius(8f, 8f),
                    )
                }
                BackgroundStyle.CERCHI -> {
                    drawCircle(Color(0xFF4D7CFE).copy(alpha = 0.75f), size.width * 0.34f,
                        Offset(size.width * 0.24f, size.height * 0.38f))
                    drawCircle(Color(0xFFB388FF).copy(alpha = 0.70f), size.width * 0.38f,
                        Offset(size.width * 0.80f, size.height * 0.68f))
                    drawCircle(Color(0xFF2EE6A8).copy(alpha = 0.60f), size.width * 0.27f,
                        Offset(size.width * 0.56f, size.height * 0.14f))
                    drawRoundRect(
                        color = Color.White.copy(alpha = 0.28f),
                        topLeft = Offset(size.width * 0.14f, size.height * 0.30f),
                        size = Size(size.width * 0.72f, size.height * 0.42f),
                        cornerRadius = CornerRadius(10f, 10f),
                    )
                }
                BackgroundStyle.TECH -> {
                    drawCircle(
                        brush = Brush.radialGradient(
                            listOf(Color(0xFF4D7CFE).copy(alpha = 0.55f), Color.Transparent),
                            center = Offset(size.width * 0.5f, size.height * 0.45f),
                            radius = size.width * 0.55f,
                        ),
                        radius = size.width * 0.55f,
                        center = Offset(size.width * 0.5f, size.height * 0.45f),
                    )
                    val horizon = size.height * 0.84f
                    val towerColors = listOf(
                        Color(0xFF4D7CFE), Color(0xFFB388FF), Color(0xFF2EE6A8), Color(0xFF4DD0E1))
                    listOf(0.16f to 0.42f, 0.38f to 0.72f, 0.60f to 0.52f, 0.82f to 0.64f)
                        .forEachIndexed { i, (x, hgt) ->
                            val tw = size.width * 0.15f
                            val x0 = size.width * x - tw / 2
                            val yTop = horizon - size.height * hgt
                            val dx = tw * 0.42f; val dy = -tw * 0.32f
                            val color = towerColors[i % towerColors.size]
                            val front = Path().apply {
                                moveTo(x0, horizon); lineTo(x0, yTop)
                                lineTo(x0 + tw, yTop); lineTo(x0 + tw, horizon); close()
                            }
                            val top = Path().apply {
                                moveTo(x0, yTop); lineTo(x0 + dx, yTop + dy)
                                lineTo(x0 + tw + dx, yTop + dy); lineTo(x0 + tw, yTop); close()
                            }
                            val side = Path().apply {
                                moveTo(x0 + tw, yTop); lineTo(x0 + tw + dx, yTop + dy)
                                lineTo(x0 + tw + dx, horizon + dy); lineTo(x0 + tw, horizon); close()
                            }
                            drawPath(front, Brush.verticalGradient(
                                listOf(color.copy(alpha = 0.75f), color.copy(alpha = 0.22f)),
                                startY = yTop, endY = horizon))
                            drawPath(side, color.copy(alpha = 0.30f))
                            drawPath(top, Color.White.copy(alpha = 0.55f))
                            drawPath(front, Color.White.copy(alpha = 0.85f), style = Stroke(1.4f))
                            drawPath(top, Color.White.copy(alpha = 0.9f), style = Stroke(1.4f))
                        }
                    for (i in 0 until 16) {
                        drawCircle(Color.White.copy(alpha = 0.85f), 1.6f,
                            Offset(size.width * ((i * 37) % 100) / 100f,
                                size.height * ((i * 53) % 75) / 100f))
                    }
                }
                BackgroundStyle.PS2NERD -> {
                    val cx = size.width * 0.5f
                    val cy = size.height * 0.56f
                    drawCircle(
                        brush = Brush.radialGradient(
                            listOf(Color.White.copy(alpha = 0.85f),
                                Color(0xFF4D7CFE).copy(alpha = 0.45f), Color.Transparent),
                            center = Offset(cx, cy), radius = size.width * 0.42f),
                        radius = size.width * 0.42f, center = Offset(cx, cy))
                    val ringColors = listOf(
                        Color(0xFF4D7CFE), Color(0xFFB388FF),
                        Color(0xFF2EE6A8), Color(0xFF4DD0E1))
                    for (ring in 0..2) {
                        val r = size.width * (0.16f + ring * 0.13f)
                        drawOval(
                            color = ringColors[ring].copy(alpha = 0.75f),
                            topLeft = Offset(cx - r, cy - r * 0.42f),
                            size = Size(r * 2f, r * 0.84f),
                            style = Stroke(1.4f))
                        val count = 6 + ring * 4
                        for (i in 0 until count) {
                            val a = i.toFloat() / count * 2f * PI.toFloat() + ring * 0.4f
                            val bx = cx + cos(a) * r
                            val by = cy + sin(a) * r * 0.42f
                            val tw = size.width * 0.055f
                            val th = size.height * (0.52f - ring * 0.13f) *
                                (0.75f + ((i * 37) % 10) / 40f)
                            val color = ringColors[(i + ring) % ringColors.size]
                            val front = Path().apply {
                                moveTo(bx - tw / 2, by); lineTo(bx - tw / 2, by - th)
                                lineTo(bx + tw / 2, by - th); lineTo(bx + tw / 2, by); close()
                            }
                            drawPath(front, Brush.verticalGradient(
                                listOf(color.copy(alpha = 0.80f), color.copy(alpha = 0.20f)),
                                startY = by - th, endY = by))
                            drawPath(front, Color.White.copy(alpha = 0.85f), style = Stroke(1.1f))
                        }
                    }
                    val tw = size.width * 0.07f
                    val th = size.height * 0.72f
                    val front = Path().apply {
                        moveTo(cx - tw / 2, cy); lineTo(cx - tw / 2, cy - th)
                        lineTo(cx + tw / 2, cy - th); lineTo(cx + tw / 2, cy); close()
                    }
                    drawPath(front, Brush.verticalGradient(
                        listOf(Color.White.copy(alpha = 0.95f),
                            Color(0xFF4D7CFE).copy(alpha = 0.35f)),
                        startY = cy - th, endY = cy))
                    drawPath(front, Color.White, style = Stroke(1.4f))
                    for (i in 0 until 14) {
                        drawCircle(Color.White.copy(alpha = 0.85f), 1.5f,
                            Offset(size.width * ((i * 41) % 100) / 100f,
                                size.height * ((i * 59) % 70) / 100f))
                    }
                }
            }
        }
    }
}

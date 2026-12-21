# KaraokeLibera

Settima app della suite Android di Davide: serata karaoke live sul telefono.
Codice originale, licenza GPL-3.0 (vedi LICENSE e NOTICE).

## Funzioni v1.3.0
- Sorgenti in categorie: Telefono / Basi divise / YouTube / Live /
  Coda (+ Uscite TV).
- YouTube karaoke (v1.3.0, scheda YouTube): ricerca basi (interruttore
  "solo basi karaoke" che aggiunge "karaoke base strumentale"),
  incolla/apri/condividi link YouTube (anche SEND text/plain e VIEW
  youtube.com/youtu.be), risultati con titolo/canale/durata/miniatura,
  Canta ora / In coda cantanti, cambio base immediato da YouTube e da
  Live, Successivo/Precedente sui risultati, media session/notifica/
  cuffie come le altre sorgenti. Streaming progressivo onesto: audio
  AAC/M4A preferito (altrimenti Opus/WebM) in cache temporanea a
  blocchi da 256 KB con Range/ripresa (bitmap persistente), parte
  dopo i primi blocchi senza aspettare il download completo, resto in
  background, seek fuori dal gia' scaricato con Range dedicata e
  buffering dichiarato; cache max ~500 MB con pulizia LRU e pulsante
  svuota, NON una libreria permanente. Semitoni/tempo realtime
  (LiveEngine), testo LRCLIB dal titolo ripulito, offset per base,
  preferenze e coda persistenti. NewPipeExtractor v0.27.1 GPL-3.0 +
  OkHttp + desugar NIO. Nessun account/cookie/bypass
  DRM/eta'/regione/Premium, dirette live rifiutate con motivo,
  disclaimer sempre visibile: uso personale, contenuti propri o con
  licenza, rispetto termini YouTube/diritti, estrattore puo'
  rompersi se YouTube cambia le firme. Verso TV/DLNA: file trasposto
  preparato in Uscite (cache completata prima, dichiarato).
- Basi divise (libreria) audio/video (import in streaming, copia locale) + ricezione
  da VoceLibera/VideoLibera (ACTION_SEND, extra suite
  ORIGIN/TITLE/ARTIST/DURATION_MS/GUIDE_URI/MODE e, da v1.1.0,
  ALBUM/YEAR/TRACK/GENRE/COVER_URI opzionali, ClipData completo).
- Metadati musicali (v1.1.0): artista/album/titolo/anno/traccia/genere e
  copertina dai tag (ID3, Vorbis FLAC/OGG, MP4/M4A, WAV LIST INFO/id3),
  dagli extra suite o dal nome file "Artista - Titolo"; copertine in
  libreria/coda/Live, ricerca artista/titolo/album/genere, ordinamento
  recenti/artista/titolo/album/anno, scheda metadati editabile.
- Coda cantanti: nome, brano, semitoni/tempo per cantante, riordino, prossimo.
- Testo sincronizzato LRC (import .lrc/.txt, editor, offset) e LRCLIB
  on-demand; anteprima grande riga corrente/successiva.
- Musica sul telefono (v1.2.0, scheda Telefono): scansione MediaStore di
  tutti i brani audio/video già sul telefono (permessi READ_MEDIA_AUDIO/
  VIDEO, legacy storage Android 8-12), nessuna copia dei file, metadati/
  copertine/cartelle, ricerca, filtri audio/video, esclusione registrazioni
  brevi, navigazione artisti/album/cartelle, ordinamenti, preferenze
  globali + per brano con reset. I brani offline delle app di streaming
  (DRM) non sono accessibili e non compaiono.
- Riproduzione live: pitch ±12 semitoni e tempo 50–150% realtime con
  cambio ISTANTANEO in ascolto senza restart/eco (motore WSOLA originale
  PitchTempo a parametri variabili), voce guida, seek, media session.
  Anche sui video: audio pitchato in realtime, immagini alla velocità del
  tempo. Cambio brano immediato da Telefono e da Live (lista rapida),
  coda successivo/precedente con auto-avanzamento a fine brano.
- Controlli (v1.1.1): audio e video nella stessa media session —
  notifica/lockscreen -10s / Play-Pausa / +10s / Stop, cuffie/Bluetooth
  (avanti/indietro = successivo/precedente in coda, altrimenti +10/-10s), audio focus con pausa/ripresa su
  chiamata o navigatore, pausa a cuffie scollegate (noisy), ticker
  posizione con velocità reale (tempo %), stopWithTask, timeout pausa
  10 min e niente servizio zombie; permesso notifiche negato non
  blocca sessione/blocco/cuffie.
- Microfono + riverbero semplice locale, limiter anti-feedback, mute rapido,
  avviso cuffie/casse, latenza dichiarata.
- Uscite TV: server locale HTTP con QR (pagina browser TV/PC con testo sync,
  Range/seek), DLNA/UPnP (discovery SSDP + SetAVTransportURI/Play SOAP,
  es. Hisense VIDAA) con file servito dal telefono, file trasposto preparato
  sul telefono prima dello stream. Google Cast non incluso in v1 (SDK non
  disponibile): alternative pagina QR, DLNA, mirroring di sistema, HDMI.
  Buffer/latenza dichiarati per uscita; microfono non entra nello stream.
- Condividi KaraokeLibera (v1.1.2, in Aspetto/Info): APK installato
  base+split con SHA-256, chooser di sistema (Quick Share/Bluetooth/
  Wi-Fi Direct quando disponibili), salvataggio in Download/KaraokeLibera
  (ZIP con LEGGIMI+SHA256SUMS se split), QR locale con token 10 minuti
  (stessa Wi-Fi/hotspot, Ferma/Aggiorna, conteggio download, Range).
- Suite: 4 sfondi/temi/palette, gear in header, Le tue app, back coerente,
  log persistente + crash handler.

## Build
Progetto Gradle Kotlin/Compose, minSdk 26 targetSdk 35. La firma release usa
una keystore stabile fuori dal sorgente (una cartella privata fuori dal repository): chi compila da
questo sorgente deve usare la propria chiave.

## Pubblicazione GitHub

- Versione corrente: **1.3.0**
- Storico delle versioni: [CHANGELOG.md](CHANGELOG.md)
- Licenza: [GPL-3.0](LICENSE). Chi riusa o modifica il codice deve mantenere il progetto open source secondo i termini della licenza.
- La chiave di firma e le sue password non sono incluse: per compilare una release occorre configurare una propria firma in `keystore.properties` (file escluso da Git).
- Alcuni asset binari non sono inclusi nello snapshot sorgente: vedi [ASSETS.md](ASSETS.md).

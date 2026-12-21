package com.davide.karaokelibera.core

import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.concurrent.Executors
import kotlin.concurrent.thread

/**
 * Nucleo di rete puro (java.net, nessuna dipendenza Android: testabile
 * off-phone): server HTTP locale per la pagina TV/PC, parsing SSDP e
 * costruzione/parsing SOAP DLNA/UPnP. Codice originale.
 */

// ---------------------------------------------------------------- SSDP

data class SsdpResponse(
    val location: String, val usn: String, val st: String, val server: String,
)

/** Parsa una risposta SSDP M-SEARCH (header HTTP-like). Null se non valida. */
fun parseSsdpResponse(text: String): SsdpResponse? {
    val headers = HashMap<String, String>()
    for (line in text.lineSequence().drop(1)) {
        val i = line.indexOf(':')
        if (i <= 0) continue
        headers[line.substring(0, i).trim().lowercase()] =
            line.substring(i + 1).trim()
    }
    val location = headers["location"]?.takeIf { it.startsWith("http") } ?: return null
    return SsdpResponse(
        location = location,
        usn = headers["usn"] ?: "",
        st = headers["st"] ?: "",
        server = headers["server"] ?: "",
    )
}

fun ssdpSearchRequest(st: String): String =
    "M-SEARCH * HTTP/1.1\r\n" +
        "HOST: 239.255.255.250:1900\r\n" +
        "MAN: \"ssdp:discover\"\r\n" +
        "MX: 2\r\n" +
        "ST: $st\r\n\r\n"

// ---------------------------------------------------------------- DLNA

data class DlnaRenderer(
    val name: String,
    val location: String,
    val avTransportControlUrl: String,
    val manufacturer: String = "",
    val model: String = "",
)

private fun xmlTag(xml: String, tag: String): String? {
    val re = Regex(
        "<(?:[A-Za-z0-9_-]+:)?$tag[^>]*>(.*?)</(?:[A-Za-z0-9_-]+:)?$tag>",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    return re.find(xml)?.groupValues?.get(1)?.trim()
        ?.replace("&amp;", "&")?.replace("&lt;", "<")?.replace("&gt;", ">")
        ?.replace("&quot;", "\"")?.replace("&apos;", "'")
}

/** Risolve un controlURL relativo rispetto alla LOCATION del device. */
fun resolveUrl(base: String, rel: String): String {
    if (rel.startsWith("http://") || rel.startsWith("https://")) return rel
    val m = Regex("^(https?://[^/]+)(/.*)?$").find(base) ?: return rel
    val origin = m.groupValues[1]
    return if (rel.startsWith("/")) origin + rel
    else origin + (m.groupValues[2].substringBeforeLast('/', "") + "/" + rel)
}

/**
 * Parsa la device description UPnP e trova il servizio AVTransport.
 * Ritorna null se il device non è un renderer con AVTransport.
 */
fun parseDeviceDescription(xml: String, location: String): DlnaRenderer? {
    val name = xmlTag(xml, "friendlyName") ?: return null
    // Ogni <service>...</service>: cerca quello AVTransport.
    val serviceRe = Regex(
        "<(?:[A-Za-z0-9_-]+:)?service>(.*?)</(?:[A-Za-z0-9_-]+:)?service>",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    for (m in serviceRe.findAll(xml)) {
        val block = m.groupValues[1]
        val type = xmlTag(block, "serviceType") ?: continue
        if (!type.contains("AVTransport", ignoreCase = true)) continue
        val control = xmlTag(block, "controlURL") ?: continue
        return DlnaRenderer(
            name = name,
            location = location,
            avTransportControlUrl = resolveUrl(location, control),
            manufacturer = xmlTag(xml, "manufacturer") ?: "",
            model = xmlTag(xml, "modelName") ?: "",
        )
    }
    return null
}

fun xmlEscape(s: String): String = s
    .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    .replace("\"", "&quot;").replace("'", "&apos;")

/** DIDL-Lite minimo per SetAVTransportURI (audio o video). */
fun didlLite(url: String, title: String, artist: String, mime: String, isVideo: Boolean): String {
    val cls = if (isVideo) "object.item.videoItem" else "object.item.audioItem.musicTrack"
    val proto = "http-get:*:$mime:DLNA.ORG_OP=01;DLNA.ORG_CI=0;DLNA.ORG_FLAGS=01700000000000000000000000000000"
    return "<DIDL-Lite xmlns=\"urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/\" " +
        "xmlns:dc=\"http://purl.org/dc/elements/1.1/\" " +
        "xmlns:upnp=\"urn:schemas-upnp-org:metadata-1-0/upnp/\">" +
        "<item id=\"karaokelibera-1\" parentID=\"0\" restricted=\"1\">" +
        "<dc:title>${xmlEscape(title)}</dc:title>" +
        (if (artist.isNotBlank()) "<upnp:artist>${xmlEscape(artist)}</upnp:artist>" else "") +
        "<upnp:class>$cls</upnp:class>" +
        "<res protocolInfo=\"${xmlEscape(proto)}\">${xmlEscape(url)}</res>" +
        "</item></DIDL-Lite>"
}

fun soapEnvelope(action: String, inner: String): String =
    "<?xml version=\"1.0\" encoding=\"utf-8\"?>" +
        "<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" " +
        "s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\">" +
        "<s:Body><u:$action xmlns:u=\"urn:schemas-upnp-org:service:AVTransport:1\">" +
        inner +
        "</u:$action></s:Body></s:Envelope>"

fun soapSetAvTransportUri(url: String, metadata: String): String =
    soapEnvelope("SetAVTransportURI",
        "<InstanceID>0</InstanceID><CurrentURI>${xmlEscape(url)}</CurrentURI>" +
            "<CurrentURIMetaData>${xmlEscape(metadata)}</CurrentURIMetaData>")

fun soapPlay(): String = soapEnvelope("Play", "<InstanceID>0</InstanceID><Speed>1</Speed>")
fun soapPause(): String = soapEnvelope("Pause", "<InstanceID>0</InstanceID>")
fun soapStop(): String = soapEnvelope("Stop", "<InstanceID>0</InstanceID>")

/** Estrae l'errore UPnP da una risposta SOAP Fault, se presente. */
fun parseSoapFault(xml: String): String? {
    if (!xml.contains("Fault", ignoreCase = true)) return null
    val desc = xmlTag(xml, "errorDescription")
    val code = xmlTag(xml, "errorCode")
    val fault = xmlTag(xml, "faultstring")
    return listOfNotNull(
        code?.let { "codice $it" }, desc, fault).joinToString(" — ")
        .ifBlank { "errore SOAP senza dettaglio" }
}

// ------------------------------------------------------- Server locale

/** Stato condiviso con la pagina browser TV/PC. */
data class ServerState(
    val title: String = "",
    val artist: String = "",
    val singer: String = "",
    val nextSinger: String = "",
    val isVideo: Boolean = false,
    val mediaUrl: String = "/media",
    val lyricsLrc: String = "",
    val offsetMs: Long = 0L,
    val semitones: Int = 0,
    val tempoPercent: Int = 100,
    val prepared: Boolean = false,
    val stamp: Long = 0L,
)

fun serverStateJson(s: ServerState): String {
    fun esc(v: String) = v.replace("\\", "\\\\").replace("\"", "\\\"")
        .replace("\n", "\\n").replace("\r", "")
    return "{" +
        "\"title\":\"${esc(s.title)}\",\"artist\":\"${esc(s.artist)}\"," +
        "\"singer\":\"${esc(s.singer)}\",\"nextSinger\":\"${esc(s.nextSinger)}\"," +
        "\"isVideo\":${s.isVideo},\"mediaUrl\":\"${esc(s.mediaUrl)}\"," +
        "\"lyrics\":\"${esc(s.lyricsLrc)}\",\"offsetMs\":${s.offsetMs}," +
        "\"semitones\":${s.semitones},\"tempoPercent\":${s.tempoPercent}," +
        "\"prepared\":${s.prepared},\"stamp\":${s.stamp}}"
}

/** Pagina TV/PC: riproduce il media servito dal telefono + testo sync. */
fun tvPageHtml(): String = """<!DOCTYPE html>
<html lang="it"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>KaraokeLibera — TV</title>
<style>
 body{background:#12081f;color:#fff;font-family:system-ui,sans-serif;margin:0;
  display:flex;flex-direction:column;align-items:center;min-height:100vh}
 h1{font-size:4vw;margin:2vh 0 0;text-align:center}
 #artist{font-size:2vw;opacity:.75;margin:.5vh 0}
 #singer{font-size:2.4vw;color:#ffd54f;margin:.5vh 0}
 video,audio{width:92vw;max-height:52vh;background:#000;border-radius:16px}
 #cur{font-size:5.2vw;font-weight:800;text-align:center;margin:3vh 4vw 0;
  line-height:1.25;min-height:2.6em}
 #next{font-size:3vw;opacity:.55;text-align:center;margin:1vh 4vw}
 #note{font-size:1.6vw;opacity:.6;text-align:center;margin:2vh 6vw}
 button{font-size:2.4vw;padding:1.2vh 4vw;border-radius:999px;border:0;
  background:#7c4dff;color:#fff;margin:1vh}
</style></head><body>
<h1 id="title">KaraokeLibera</h1><div id="artist"></div><div id="singer"></div>
<div id="player"></div>
<button id="playBtn" onclick="togglePlay()">▶ Play / Pausa</button>
<div id="cur">In attesa del brano dal telefono…</div><div id="next"></div>
<div id="note">Pagina servita dal telefono sulla rete locale. Il buffer della TV
può aggiungere 1–5 s di ritardo: il testo segue l'orologio del lettore di
questa pagina. Il microfono resta sul telefono e non entra in questo stream.
Se il browser blocca l'autoplay, premi Play qui o col telecomando.</div>
<script>
let state=null, lines=[], media=null, lastStamp=0;
function parseLrc(t){const out=[];const re=/\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?\]/g;
 for(const raw of t.split('\n')){let m;re.lastIndex=0;const stamps=[];
  while((m=re.exec(raw))!==null){const f=m[3]?parseInt((m[3]+'00').slice(0,3)):0;
   stamps.push((parseInt(m[1])*60+parseInt(m[2]))*1000+f);}
  const txt=raw.replace(re,'').trim();
  for(const s of stamps)out.push({t:s,txt});}
 return out.sort((a,b)=>a.t-b.t);}
async function poll(){try{const r=await fetch('/state.json');const s=await r.json();
 if(s.stamp!==lastStamp){lastStamp=s.stamp;state=s;apply();}}catch(e){}}
function apply(){document.getElementById('title').textContent=state.title||'KaraokeLibera';
 document.getElementById('artist').textContent=state.artist||'';
 document.getElementById('singer').textContent=
  (state.singer?'🎤 '+state.singer:'')+(state.nextSinger?'   ·   dopo: '+state.nextSinger:'')+
  (state.semitones?'   ·   '+(state.semitones>0?'+':'')+state.semitones+' semitoni':'')+
  (state.prepared?' (file preparato trasposto)':'');
 lines=parseLrc(state.lyrics||'');
 const p=document.getElementById('player');p.innerHTML='';
 media=document.createElement(state.isVideo?'video':'audio');
 media.src=state.mediaUrl+'?v='+state.stamp;media.controls=true;
 media.setAttribute('playsinline','');p.appendChild(media);
 media.play().catch(()=>{});}
function togglePlay(){if(!media)return;if(media.paused)media.play();else media.pause();}
setInterval(()=>{if(!media||!lines.length)return;
 const now=media.currentTime*1000-(state?state.offsetMs:0);
 let idx=-1;for(let i=0;i<lines.length;i++){if(lines[i].t<=now)idx=i;else break;}
 document.getElementById('cur').textContent=idx>=0?lines[idx].txt:'♪ ♪ ♪';
 document.getElementById('next').textContent=
  idx+1<lines.length?lines[idx+1].txt:'';},200);
setInterval(poll,1500);poll();
</script></body></html>"""

/**
 * Server HTTP locale minimale e onesto: pagina TV, stato JSON e media
 * con supporto Range (seek del browser/TV). Solo rete locale: nessuna
 * autenticazione, dichiarata in UI (chi è sulla Wi-Fi può aprire la pagina).
 */
class LocalHttpServer(
    private val port: Int,
    private val stateProvider: () -> ServerState,
    private val mediaProvider: () -> Pair<File, String>?,
    private val log: (String) -> Unit,
) {
    @Volatile private var running = false
    private var socket: ServerSocket? = null
    private val pool = Executors.newCachedThreadPool { r ->
        Thread(r, "karaoke-http").apply { isDaemon = true }
    }
    val actualPort: Int get() = socket?.localPort ?: port
    val isRunning: Boolean get() = running

    fun start() {
        if (running) return
        socket = ServerSocket(port)
        running = true
        thread(name = "karaoke-http-accept", isDaemon = true) {
            while (running) {
                try {
                    val client = socket!!.accept()
                    pool.execute { runCatching { handle(client) }
                        .onFailure { log("Server locale: richiesta fallita: ${it.message}") } }
                } catch (e: Exception) {
                    if (running) log("Server locale: accept fallita: ${e.message}")
                }
            }
        }
        log("Server locale avviato su porta $actualPort")
    }

    fun stop() {
        running = false
        runCatching { socket?.close() }
        socket = null
        log("Server locale fermato")
    }

    private fun handle(client: Socket) {
        client.use { c ->
            c.soTimeout = 15000
            handleRequest(c.getInputStream(), c.getOutputStream())
        }
    }

    /** Gestione richiesta separata dal socket: testabile off-phone. */
    fun handleRequest(input: java.io.InputStream, output: OutputStream) {
            val reader = BufferedReader(InputStreamReader(input, "ISO-8859-1"))
            val requestLine = reader.readLine() ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) return
            val method = parts[0].uppercase()
            val rawPath = parts[1].substringBefore('?')
            val path = URLDecoder.decode(rawPath, "UTF-8")
            val headers = HashMap<String, String>()
            while (true) {
                val line = reader.readLine() ?: break
                if (line.isEmpty()) break
                val i = line.indexOf(':')
                if (i > 0) headers[line.substring(0, i).trim().lowercase()] =
                    line.substring(i + 1).trim()
            }
            val out = output
            when {
                path == "/" || path == "/index.html" ->
                    respond(out, 200, "text/html; charset=utf-8",
                        tvPageHtml().toByteArray(Charsets.UTF_8), method == "HEAD")
                path == "/state.json" ->
                    respond(out, 200, "application/json; charset=utf-8",
                        serverStateJson(stateProvider()).toByteArray(Charsets.UTF_8),
                        method == "HEAD")
                path == "/media" -> serveMedia(out, headers["range"], method == "HEAD")
                path == "/favicon.ico" -> respond(out, 404, "text/plain",
                    ByteArray(0), false)
                else -> respond(out, 404, "text/plain; charset=utf-8",
                    "Non trovato".toByteArray(), method == "HEAD")
            }
            out.flush()
    }

    private fun respond(out: OutputStream, code: Int, type: String,
                        body: ByteArray, headOnly: Boolean) {
        val reason = when (code) { 200 -> "OK"; 206 -> "Partial Content"
            404 -> "Not Found"; 416 -> "Range Not Satisfiable"; else -> "OK" }
        val head = "HTTP/1.1 $code $reason\r\nContent-Type: $type\r\n" +
            "Content-Length: ${body.size}\r\nCache-Control: no-store\r\n" +
            "Connection: close\r\n\r\n"
        out.write(head.toByteArray(Charsets.ISO_8859_1))
        if (!headOnly) out.write(body)
    }

    private fun serveMedia(out: OutputStream, range: String?, headOnly: Boolean) {
        val (file, mime) = mediaProvider() ?: run {
            respond(out, 404, "text/plain; charset=utf-8",
                "Nessun brano selezionato sul telefono".toByteArray(), headOnly)
            return
        }
        if (!file.exists()) {
            respond(out, 404, "text/plain; charset=utf-8",
                "File non trovato sul telefono".toByteArray(), headOnly)
            return
        }
        val total = file.length()
        var start = 0L
        var end = total - 1
        var partial = false
        if (range != null && range.startsWith("bytes=")) {
            val spec = range.removePrefix("bytes=").substringBefore(',')
            val a = spec.substringBefore('-').trim()
            val b = spec.substringAfter('-', "").trim()
            when {
                a.isNotEmpty() -> {
                    start = a.toLongOrNull() ?: 0L
                    end = b.toLongOrNull()?.coerceAtMost(total - 1) ?: (total - 1)
                }
                b.isNotEmpty() -> { // suffix range: ultimi N byte
                    val n = b.toLongOrNull() ?: 0L
                    start = (total - n).coerceAtLeast(0L)
                }
            }
            partial = true
            if (start > end || start >= total) {
                val head = "HTTP/1.1 416 Range Not Satisfiable\r\n" +
                    "Content-Range: bytes */$total\r\nContent-Length: 0\r\n" +
                    "Connection: close\r\n\r\n"
                out.write(head.toByteArray(Charsets.ISO_8859_1))
                return
            }
        }
        val len = end - start + 1
        val head = buildString {
            append("HTTP/1.1 ${if (partial) 206 else 200} ${if (partial) "Partial Content" else "OK"}\r\n")
            append("Content-Type: $mime\r\n")
            append("Content-Length: $len\r\n")
            append("Accept-Ranges: bytes\r\n")
            if (partial) append("Content-Range: bytes $start-$end/$total\r\n")
            append("Cache-Control: no-store\r\nConnection: close\r\n\r\n")
        }
        out.write(head.toByteArray(Charsets.ISO_8859_1))
        if (headOnly) return
        file.inputStream().buffered(64 * 1024).use { ins ->
            var toSkip = start
            while (toSkip > 0) {
                val skipped = ins.skip(toSkip)
                if (skipped <= 0) break
                toSkip -= skipped
            }
            val buf = ByteArray(64 * 1024)
            var remaining = len
            while (remaining > 0) {
                val n = ins.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
                if (n < 0) break
                out.write(buf, 0, n)
                remaining -= n
            }
        }
    }
}

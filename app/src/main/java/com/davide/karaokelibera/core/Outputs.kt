package com.davide.karaokelibera.core

import android.content.Context
import android.net.wifi.WifiManager
import com.davide.karaokelibera.AppState
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File
import java.net.DatagramPacket
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.net.URL

/**
 * Uscite TV: server locale HTTP con QR, scoperta DLNA/UPnP via SSDP e
 * push verso renderer (SetAVTransportURI/Play SOAP) servendo il file dal
 * server locale. Google Cast non incluso in v1 (SDK non disponibile
 * nell'ambiente di build): dichiarato in UI con alternative reali.
 */
object Outputs {
    const val PORT = 8765
    val serverRunning = MutableStateFlow(false)
    val serverUrl = MutableStateFlow<String?>(null)
    val renderers = MutableStateFlow<List<DlnaRenderer>>(emptyList())
    val discovering = MutableStateFlow(false)
    val preparedFile = MutableStateFlow<File?>(null)
    val preparedLabel = MutableStateFlow<String?>(null)

    @Volatile var currentState: ServerState = ServerState()
    @Volatile var currentMedia: Pair<File, String>? = null

    private var server: LocalHttpServer? = null

    fun localIp(): String? {
        runCatching {
            val ifaces = NetworkInterface.getNetworkInterfaces() ?: return null
            for (iface in ifaces) {
                if (!iface.isUp || iface.isLoopback) continue
                for (addr in iface.inetAddresses) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress &&
                        (addr.isSiteLocalAddress)) return addr.hostAddress
                }
            }
        }
        return null
    }

    fun startServer(): String? {
        val ip = localIp()
        if (ip == null) {
            AppState.addLog("Server locale: nessuna rete Wi-Fi locale trovata")
            return null
        }
        if (server?.isRunning != true) {
            server = LocalHttpServer(PORT, { currentState }, { currentMedia }) {
                AppState.addLog(it)
            }
            try {
                server!!.start()
            } catch (e: Exception) {
                AppState.addLog("Server locale: avvio fallito: ${e.message}")
                server = null
                return null
            }
        }
        val url = "http://$ip:${server!!.actualPort}/"
        serverRunning.value = true
        serverUrl.value = url
        AppState.addLog("Server locale attivo: $url (stessa Wi-Fi, nessuna password: chi è in rete può aprire la pagina)")
        return url
    }

    fun stopServer() {
        server?.stop()
        server = null
        serverRunning.value = false
        serverUrl.value = null
    }

    fun mediaUrl(): String? = serverUrl.value?.let { it + "media" }

    /**
     * Scoperta SSDP dei MediaRenderer (timeout ~3,5 s). Da IO.
     * Hisense VIDAA e molte smart TV rispondono come MediaRenderer:1.
     */
    fun discover(ctx: Context): List<DlnaRenderer> {
        discovering.value = true
        val found = LinkedHashMap<String, DlnaRenderer>()
        var lock: WifiManager.MulticastLock? = null
        try {
            val wifi = ctx.applicationContext
                .getSystemService(Context.WIFI_SERVICE) as? WifiManager
            lock = wifi?.createMulticastLock("karaokelibera-ssdp")?.apply {
                setReferenceCounted(false); acquire()
            }
            val locations = LinkedHashSet<String>()
            for (st in listOf(
                "urn:schemas-upnp-org:device:MediaRenderer:1",
                "urn:schemas-upnp-org:service:AVTransport:1",
            )) {
                runCatching {
                    MulticastSocket().use { sock ->
                        sock.soTimeout = 1800
                        val group = InetAddress.getByName("239.255.255.250")
                        val data = ssdpSearchRequest(st).toByteArray(Charsets.UTF_8)
                        repeat(2) {
                            sock.send(DatagramPacket(data, data.size, group, 1900))
                        }
                        val buf = ByteArray(8192)
                        val deadline = System.currentTimeMillis() + 1800
                        while (System.currentTimeMillis() < deadline) {
                            try {
                                val pkt = DatagramPacket(buf, buf.size)
                                sock.receive(pkt)
                                val text = String(pkt.data, 0, pkt.length, Charsets.UTF_8)
                                parseSsdpResponse(text)?.let { locations.add(it.location) }
                            } catch (e: Exception) {
                                break // timeout socket: fine finestra
                            }
                        }
                    }
                }.onFailure { AppState.addLog("SSDP $st: ${it.message}") }
            }
            AppState.addLog("SSDP: ${locations.size} descrizioni device da leggere")
            for (loc in locations) {
                runCatching {
                    val xml = httpGet(loc)
                    parseDeviceDescription(xml, loc)?.let { r ->
                        found[r.avTransportControlUrl] = r
                        AppState.addLog("DLNA trovato: ${r.name} (${r.manufacturer} ${r.model})")
                    }
                }.onFailure { AppState.addLog("Descrizione DLNA illeggibile ($loc): ${it.message}") }
            }
        } finally {
            runCatching { lock?.release() }
            discovering.value = false
        }
        renderers.value = found.values.toList()
        if (found.isEmpty())
            AppState.addLog("DLNA: nessun renderer trovato (TV accesa? stessa Wi-Fi? DLNA/UPnP attivo nelle impostazioni TV?)")
        return renderers.value
    }

    private fun httpGet(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 4000; conn.readTimeout = 4000
        conn.setRequestProperty("User-Agent", "KaraokeLibera/1.0 (DLNA control point)")
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw IllegalStateException("HTTP $code")
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally { conn.disconnect() }
    }

    /** Invia un'azione SOAP AVTransport; ritorna errore leggibile o null. Da IO. */
    fun soapAction(renderer: DlnaRenderer, action: String, body: String): String? {
        return try {
            val conn = URL(renderer.avTransportControlUrl)
                .openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.connectTimeout = 5000; conn.readTimeout = 8000
            conn.setRequestProperty("Content-Type", "text/xml; charset=\"utf-8\"")
            conn.setRequestProperty(
                "SOAPACTION",
                "\"urn:schemas-upnp-org:service:AVTransport:1#$action\"")
            conn.setRequestProperty("User-Agent", "KaraokeLibera/1.0 (DLNA control point)")
            val bytes = body.toByteArray(Charsets.UTF_8)
            conn.setRequestProperty("Content-Length", bytes.size.toString())
            conn.outputStream.use { it.write(bytes) }
            val code = conn.responseCode
            val resp = runCatching {
                (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader()?.use { it.readText() } ?: ""
            }.getOrDefault("")
            conn.disconnect()
            val fault = parseSoapFault(resp)
            when {
                fault != null -> "La TV ha rifiutato $action: $fault"
                code !in 200..299 -> "La TV ha risposto HTTP $code a $action"
                else -> null
            }
        } catch (e: Exception) {
            "$action verso ${renderer.name} fallita: ${e.message}"
        }
    }

    /**
     * Manda il brano corrente al renderer: SetAVTransportURI con l'URL del
     * server locale + Play. Il file servito è quello originale oppure il
     * file trasposto preparato (pitch già applicato sul telefono).
     */
    fun pushToRenderer(
        renderer: DlnaRenderer, title: String, artist: String, isVideo: Boolean,
    ): String? {
        val url = mediaUrl() ?: return "Server locale non attivo: avvialo prima in Uscite"
        val mime = currentMedia?.second ?: return "Nessun brano selezionato"
        AppState.addLog("DLNA → ${renderer.name}: SetAVTransportURI $url ($mime)")
        val meta = didlLite(url, title, artist, mime, isVideo)
        soapAction(renderer, "SetAVTransportURI", soapSetAvTransportUri(url, meta))
            ?.let { return it }
        // Alcune TV (VIDAA inclusa) vogliono un attimo per caricare.
        Thread.sleep(600)
        soapAction(renderer, "Play", soapPlay())?.let { return it }
        AppState.addLog("DLNA → ${renderer.name}: Play inviato (buffer TV 1–5 s, sync non garantita)")
        return null
    }
}

fun mimeForFile(file: File, isVideo: Boolean): String =
    when (file.extension.lowercase()) {
        "mp3" -> "audio/mpeg"
        "wav" -> "audio/wav"
        "m4a", "aac" -> "audio/mp4"
        "ogg", "opus" -> "audio/ogg"
        "flac" -> "audio/flac"
        "mp4", "m4v" -> "video/mp4"
        "webm" -> "video/webm"
        "mkv" -> "video/x-matroska"
        "mov" -> "video/quicktime"
        else -> if (isVideo) "video/mp4" else "audio/mpeg"
    }

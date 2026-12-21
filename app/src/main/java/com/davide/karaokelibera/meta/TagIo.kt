package com.davide.karaokelibera.meta

import java.io.BufferedOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.util.Base64

/**
 * Parser e scrittori di tag musicali, codice originale senza librerie.
 *
 * Lettura (supplemento a MediaMetadataRetriever, che resta la fonte
 * principale su Android):
 * - MP3/WAV: ID3v2.2/2.3/2.4 (TIT2/TPE1/TALB/TYER-TDRC/TRCK/TCON/APIC)
 * - FLAC: Vorbis comment + blocco PICTURE
 * - OGG Vorbis/Opus: comment header (+ METADATA_BLOCK_PICTURE base64);
 *   limite: se il commento è spezzato tra pagine OGG lontane può non
 *   essere letto tutto (il retriever Android copre il caso comune)
 * - M4A/MP4: atomi moov/udta/meta/ilst (©nam/©ART/©alb/©day/trkn/©gen/covr);
 *   da flusso serve moov all'inizio (faststart), da file locale si cerca
 *   in tutto il file
 * - WAV: LIST INFO (INAM/IART/IPRD/ICRD/ITRK/IGNR) + chunk id3
 *
 * Scrittura export WAV: chunk LIST INFO + chunk "id3 " con ID3v2.3
 * completo di copertina APIC. La copertina in WAV non ha uno standard
 * universale: LIST INFO non la prevede, il chunk id3 è quello che
 * leggono ffprobe/ffmpeg e molti player desktop; alcuni player Android
 * la ignorano (dichiarato in UI/Info). In VoceLibera export solo WAV:
 * niente FLAC/MP3 da taggare qui.
 */
object TagParsers {

    /** Annusa il formato dai primi byte e parsa i tag presenti. */
    fun parseHead(bytes: ByteArray): MetaWithCover? {
        if (bytes.size < 12) return null
        return when {
            bytes.startsWith("ID3") -> Id3.parse(bytes, 0)
            bytes.startsWith("fLaC") -> parseFlac(bytes)
            bytes.startsWith("OggS") -> parseOgg(bytes)
            bytes.startsWith("RIFF") && bytes.regionEquals(8, "WAVE") ->
                parseWav(bytes)
            bytes.regionEquals(4, "ftyp") -> parseMp4(bytes, null)
            else -> null
        }
    }

    /** Come [parseHead] ma da file locale: per MP4 cerca moov ovunque. */
    fun parseFile(file: File): MetaWithCover? {
        if (!file.exists() || file.length() < 12) return null
        RandomAccessFile(file, "r").use { raf ->
            val headLen = minOf(raf.length(), HEAD_BYTES.toLong()).toInt()
            val head = ByteArray(headLen)
            raf.readFully(head)
            if (head.regionEquals(4, "ftyp")) return parseMp4(head, raf)
            return parseHead(head)
        }
    }

    const val HEAD_BYTES = 8 * 1024 * 1024

    // ---------------- FLAC ----------------

    private fun parseFlac(b: ByteArray): MetaWithCover? {
        var pos = 4
        var meta = MusicMeta()
        var cover: ByteArray? = null
        var coverMime: String? = null
        while (pos + 4 <= b.size) {
            val last = b[pos].toInt() and 0x80 != 0
            val type = b[pos].toInt() and 0x7F
            val len = ((b[pos + 1].toInt() and 0xFF) shl 16) or
                ((b[pos + 2].toInt() and 0xFF) shl 8) or (b[pos + 3].toInt() and 0xFF)
            val start = pos + 4
            val end = minOf(b.size, start + len)
            when (type) {
                4 -> meta = parseVorbisComment(b, start, end)
                6 -> parseFlacPicture(b, start, end)?.let {
                    cover = it.first; coverMime = it.second
                }
            }
            pos = start + len
            if (last || pos >= b.size) break
        }
        if (meta.isBlank() && cover == null) return null
        return MetaWithCover(meta, cover, coverMime, "tag Vorbis (FLAC)")
    }

    /** Struttura commento Vorbis: vendor, conteggio, coppie KEY=valore (LE). */
    private fun parseVorbisComment(b: ByteArray, start: Int, end: Int): MusicMeta {
        var p = start
        fun u32le(): Int {
            if (p + 4 > end) return -1
            val v = (b[p].toInt() and 0xFF) or ((b[p + 1].toInt() and 0xFF) shl 8) or
                ((b[p + 2].toInt() and 0xFF) shl 16) or ((b[p + 3].toInt() and 0xFF) shl 24)
            p += 4
            return v
        }
        val vendorLen = u32le(); if (vendorLen < 0) return MusicMeta()
        p += vendorLen
        val count = u32le(); if (count < 0 || count > 10000) return MusicMeta()
        var title = ""; var artist = ""; var album = ""
        var year = ""; var track = ""; var genre = ""
        repeat(count) {
            val len = u32le()
            if (len < 0 || p + len > end) return MusicMeta(
                title, artist, album, year, track, genre)
            val entry = String(b, p, len, Charsets.UTF_8)
            p += len
            val eq = entry.indexOf('=')
            if (eq > 0) {
                val key = entry.substring(0, eq).uppercase()
                val value = entry.substring(eq + 1).trim()
                when (key) {
                    "TITLE" -> if (title.isBlank()) title = value
                    "ARTIST", "PERFORMER" -> if (artist.isBlank()) artist = value
                    "ALBUM" -> if (album.isBlank()) album = value
                    "DATE", "YEAR" -> if (year.isBlank()) year = normalizeYear(value)
                    "TRACKNUMBER" -> if (track.isBlank()) track = normalizeTrack(value)
                    "GENRE" -> if (genre.isBlank()) genre = normalizeGenre(value)
                }
            }
        }
        return MusicMeta(title, artist, album, year, track, genre)
    }

    /** Blocco PICTURE FLAC (anche dentro METADATA_BLOCK_PICTURE base64). */
    fun parseFlacPicture(b: ByteArray, start: Int, end: Int): Pair<ByteArray, String>? {
        var p = start
        fun u32be(): Int {
            if (p + 4 > end) return -1
            val v = ((b[p].toInt() and 0xFF) shl 24) or ((b[p + 1].toInt() and 0xFF) shl 16) or
                ((b[p + 2].toInt() and 0xFF) shl 8) or (b[p + 3].toInt() and 0xFF)
            p += 4
            return v
        }
        if (u32be() < 0) return null // tipo immagine
        val mimeLen = u32be(); if (mimeLen < 0 || p + mimeLen > end) return null
        val mime = String(b, p, mimeLen, Charsets.US_ASCII); p += mimeLen
        val descLen = u32be(); if (descLen < 0) return null
        p += descLen + 16 // descrizione + larghezza/altezza/profondità/colori
        val dataLen = u32be(); if (dataLen <= 0 || p + dataLen > end) return null
        return b.copyOfRange(p, p + dataLen) to mime.ifBlank { "image/jpeg" }
    }

    // ---------------- OGG Vorbis / Opus ----------------

    private fun parseOgg(b: ByteArray): MetaWithCover? {
        // Cerca l'header commento nei primi byte: "\x03vorbis" oppure "OpusTags".
        val vorbisAt = indexOf(b, byteArrayOf(3) + "vorbis".toByteArray(), 0, 65536)
        val opusAt = indexOf(b, "OpusTags".toByteArray(), 0, 65536)
        val (magicEnd, label) = when {
            vorbisAt >= 0 -> (vorbisAt + 7) to "tag Vorbis (OGG)"
            opusAt >= 0 -> (opusAt + 8) to "tag Vorbis (Opus)"
            else -> return null
        }
        var meta = parseVorbisComment(b, magicEnd, b.size)
        var cover: ByteArray? = null
        var coverMime: String? = null
        // Copertina OGG: METADATA_BLOCK_PICTURE=<base64 del blocco FLAC>.
        val picKey = "METADATA_BLOCK_PICTURE="
        val picAt = indexOf(b, picKey.toByteArray(), magicEnd, b.size)
        if (picAt >= 0) {
            val from = picAt + picKey.length
            var to = from
            while (to < b.size && (b[to].toInt().toChar().isLetterOrDigit() ||
                    b[to].toInt().toChar() in "+/=")) to++
            runCatching {
                val raw = Base64.getDecoder().decode(
                    String(b, from, to - from, Charsets.US_ASCII))
                parseFlacPicture(raw, 0, raw.size)?.let {
                    cover = it.first; coverMime = it.second
                }
            }
        }
        if (meta.isBlank() && cover == null) return null
        if (meta.genre.isNotBlank()) meta = meta.copy(genre = normalizeGenre(meta.genre))
        return MetaWithCover(meta, cover, coverMime, label)
    }

    // ---------------- WAV LIST INFO + id3 ----------------

    private fun parseWav(b: ByteArray): MetaWithCover? {
        var meta = MusicMeta()
        var cover: ByteArray? = null
        var coverMime: String? = null
        var source = ""
        var pos = 12
        while (pos + 8 <= b.size) {
            val id = String(b, pos, 4, Charsets.US_ASCII)
            val size = u32leAt(b, pos + 4)
            val start = pos + 8
            val end = minOf(b.size.toLong(), start + size).toInt()
            when {
                id == "LIST" && end - start >= 4 &&
                    b.regionEquals(start, "INFO") -> {
                    var p = start + 4
                    var title = ""; var artist = ""; var album = ""
                    var year = ""; var track = ""; var genre = ""
                    while (p + 8 <= end) {
                        val sub = String(b, p, 4, Charsets.US_ASCII)
                        val subSize = u32leAt(b, p + 4).toInt()
                        val s = p + 8
                        val e = minOf(end, s + subSize)
                        val value = String(b, s, maxOf(0, e - s), Charsets.UTF_8)
                            .trimEnd('\u0000').trim()
                        when (sub) {
                            "INAM" -> title = value
                            "IART" -> artist = value
                            "IPRD" -> album = value
                            "ICRD" -> year = normalizeYear(value)
                            "ITRK", "IPRT" -> track = normalizeTrack(value)
                            "IGNR" -> genre = normalizeGenre(value)
                        }
                        p = s + subSize + (subSize and 1)
                    }
                    meta = MusicMeta(title, artist, album, year, track, genre)
                        .mergedOver(meta)
                    source = "tag LIST INFO (WAV)"
                }
                id.equals("id3 ", true) || id.equals("ID3 ", true) -> {
                    Id3.parse(b, start)?.let { parsed ->
                        meta = parsed.meta.mergedOver(meta)
                        if (cover == null) {
                            cover = parsed.cover; coverMime = parsed.coverMime
                        }
                        source = "tag ID3 in WAV"
                    }
                }
                id == "data" -> break
            }
            if (size < 0) break
            pos = (start + size + (size and 1)).toInt()
        }
        if (meta.isBlank() && cover == null) return null
        return MetaWithCover(meta, cover, coverMime, source.ifBlank { "tag WAV" })
    }

    // ---------------- MP4 / M4A ----------------

    private fun parseMp4(head: ByteArray, raf: RandomAccessFile?): MetaWithCover? {
        // Trova moov: nella testa letta, oppure camminando i box del file.
        var moov: ByteArray? = null
        if (raf != null) {
            var pos = 0L
            val total = raf.length()
            while (pos + 8 <= total) {
                raf.seek(pos)
                val hdr = ByteArray(16)
                val read = raf.read(hdr)
                if (read < 8) break
                var size = u32beAt(hdr, 0)
                val type = String(hdr, 4, 4, Charsets.ISO_8859_1)
                var headerLen = 8L
                if (size == 1L && read >= 16) { size = u64beAt(hdr, 8); headerLen = 16 }
                if (size == 0L) size = total - pos
                if (type == "moov") {
                    val len = minOf(size, 32L * 1024 * 1024).toInt()
                    moov = ByteArray(len)
                    raf.seek(pos)
                    raf.readFully(moov)
                    break
                }
                if (size < headerLen) break
                pos += size
            }
        }
        val data = moov ?: head
        val ilst = findBox(data, 0, data.size, listOf("moov", "udta", "meta", "ilst"))
            ?: findBox(data, 0, data.size, listOf("udta", "meta", "ilst"))
            ?: return null
        var title = ""; var artist = ""; var album = ""
        var year = ""; var track = ""; var genre = ""
        var cover: ByteArray? = null
        var coverMime: String? = null
        var p = ilst.first
        while (p + 8 <= ilst.second) {
            val size = u32beAt(data, p).toInt()
            if (size < 8 || p + size > ilst.second + 8) break
            val type = String(data, p + 4, 4, Charsets.ISO_8859_1)
            // Dentro ogni item c'è un box "data": flags(4)+locale(4)+payload.
            val dataBox = findBox(data, p + 8, minOf(ilst.second, p + size),
                listOf("data"))
            if (dataBox != null && dataBox.second - dataBox.first >= 8) {
                val flags = u32beAt(data, dataBox.first).toInt()
                val payloadStart = dataBox.first + 8
                val payloadEnd = dataBox.second
                fun text(): String =
                    String(data, payloadStart, payloadEnd - payloadStart,
                        Charsets.UTF_8).trim()
                when (type) {
                    "\u00A9nam" -> title = text()
                    "\u00A9ART", "aART" -> if (artist.isBlank()) artist = text()
                    "\u00A9alb" -> album = text()
                    "\u00A9day" -> year = normalizeYear(text())
                    "\u00A9gen" -> genre = normalizeGenre(text())
                    "gnre" -> {
                        if (payloadEnd - payloadStart >= 2) {
                            val idx = ((data[payloadStart].toInt() and 0xFF) shl 8) or
                                (data[payloadStart + 1].toInt() and 0xFF)
                            // gnre è 1-based sull'elenco ID3v1.
                            if (idx - 1 in ID3_GENRES.indices) genre = ID3_GENRES[idx - 1]
                        }
                    }
                    "trkn" -> {
                        if (payloadEnd - payloadStart >= 6) {
                            val n = ((data[payloadStart + 2].toInt() and 0xFF) shl 8) or
                                (data[payloadStart + 3].toInt() and 0xFF)
                            val tot = ((data[payloadStart + 4].toInt() and 0xFF) shl 8) or
                                (data[payloadStart + 5].toInt() and 0xFF)
                            track = if (tot > 0) "$n/$tot" else "$n"
                        }
                    }
                    "covr" -> {
                        cover = data.copyOfRange(payloadStart, payloadEnd)
                        coverMime = when (flags) {
                            14 -> "image/png"
                            else -> "image/jpeg"
                        }
                    }
                }
            }
            p += size
        }
        val meta = MusicMeta(title, artist, album, year, track, genre)
        if (meta.isBlank() && cover == null) return null
        return MetaWithCover(meta, cover, coverMime, "tag MP4/M4A")
    }

    /** Cerca un percorso di box annidati; ritorna (inizio payload, fine). */
    private fun findBox(
        b: ByteArray, from: Int, to: Int, path: List<String>,
    ): Pair<Int, Int>? {
        if (path.isEmpty()) return from to to
        var p = from
        while (p + 8 <= to) {
            var size = u32beAt(b, p)
            val type = String(b, p + 4, 4, Charsets.ISO_8859_1)
            var headerLen = 8
            if (size == 1L && p + 16 <= to) { size = u64beAt(b, p + 8); headerLen = 16 }
            if (size == 0L) size = (to - p).toLong()
            if (size < headerLen) return null
            val payloadStart = p + headerLen
            val payloadEnd = minOf(to.toLong(), p + size).toInt()
            if (type == path[0]) {
                // meta ha 4 byte version/flags prima dei box figli.
                val childFrom = if (type == "meta") payloadStart + 4 else payloadStart
                return if (path.size == 1) payloadStart to payloadEnd
                else findBox(b, childFrom, payloadEnd, path.drop(1))
            }
            p = (p + size).toInt()
        }
        return null
    }
}

// ---------------- ID3v2 lettura/scrittura ----------------

object Id3 {

    fun parse(b: ByteArray, offset: Int): MetaWithCover? {
        if (offset + 10 > b.size || !b.regionEquals(offset, "ID3")) return null
        val major = b[offset + 3].toInt() and 0xFF
        val tagSize = synchsafe(b, offset + 6)
        val end = minOf(b.size, offset + 10 + tagSize)
        var p = offset + 10
        // Extended header v2.3/v2.4: saltalo se presente.
        val flags = b[offset + 5].toInt() and 0xFF
        if (flags and 0x40 != 0 && major >= 3 && p + 4 <= end) {
            val extSize = if (major == 4) synchsafe(b, p)
            else u32beAt(b, p).toInt() + 4
            p += extSize
        }
        var title = ""; var artist = ""; var album = ""
        var year = ""; var track = ""; var genre = ""
        var cover: ByteArray? = null
        var coverMime: String? = null
        while (true) {
            if (major == 2) {
                if (p + 6 > end) break
                val id = String(b, p, 3, Charsets.US_ASCII)
                if (id[0] == '\u0000') break
                val size = ((b[p + 3].toInt() and 0xFF) shl 16) or
                    ((b[p + 4].toInt() and 0xFF) shl 8) or (b[p + 5].toInt() and 0xFF)
                val s = p + 6
                val e = minOf(end, s + size)
                when (id) {
                    "TT2" -> title = decodeText(b, s, e)
                    "TP1" -> artist = decodeText(b, s, e)
                    "TAL" -> album = decodeText(b, s, e)
                    "TYE" -> year = normalizeYear(decodeText(b, s, e))
                    "TRK" -> track = normalizeTrack(decodeText(b, s, e))
                    "TCO" -> genre = normalizeGenre(decodeText(b, s, e))
                    "PIC" -> parseApic(b, s, e, v22 = true)?.let {
                        cover = it.first; coverMime = it.second
                    }
                }
                p = s + size
            } else {
                if (p + 10 > end) break
                val id = String(b, p, 4, Charsets.US_ASCII)
                if (id[0] == '\u0000') break
                val size = if (major == 4) synchsafe(b, p + 4)
                else u32beAt(b, p + 4).toInt()
                if (size < 0) break
                val s = p + 10
                val e = minOf(end, s + size)
                when (id) {
                    "TIT2" -> title = decodeText(b, s, e)
                    "TPE1" -> artist = decodeText(b, s, e)
                    "TALB" -> album = decodeText(b, s, e)
                    "TYER", "TDRC", "TDOR" ->
                        if (year.isBlank()) year = normalizeYear(decodeText(b, s, e))
                    "TRCK" -> track = normalizeTrack(decodeText(b, s, e))
                    "TCON" -> genre = normalizeGenre(decodeText(b, s, e))
                    "APIC" -> parseApic(b, s, e, v22 = false)?.let {
                        cover = it.first; coverMime = it.second
                    }
                }
                p = s + size
            }
        }
        val meta = MusicMeta(title, artist, album, year, track, genre)
        if (meta.isBlank() && cover == null) return null
        return MetaWithCover(meta, cover, coverMime, "tag ID3v2.$major")
    }

    private fun decodeText(b: ByteArray, start: Int, end: Int): String {
        if (start >= end) return ""
        val enc = b[start].toInt() and 0xFF
        val charset = when (enc) {
            1 -> Charsets.UTF_16
            2 -> Charsets.UTF_16BE
            3 -> Charsets.UTF_8
            else -> Charsets.ISO_8859_1
        }
        return String(b, start + 1, end - start - 1, charset)
            .trimEnd('\u0000').trim()
            .substringBefore('\u0000').trim()
    }

    private fun parseApic(
        b: ByteArray, start: Int, end: Int, v22: Boolean,
    ): Pair<ByteArray, String>? {
        if (start >= end) return null
        val enc = b[start].toInt() and 0xFF
        var p = start + 1
        val mime: String
        if (v22) {
            if (p + 3 > end) return null
            val fmt = String(b, p, 3, Charsets.US_ASCII).uppercase()
            mime = if (fmt == "PNG") "image/png" else "image/jpeg"
            p += 3
        } else {
            val mimeEnd = indexOfByte(b, 0, p, end)
            if (mimeEnd < 0) return null
            mime = String(b, p, mimeEnd - p, Charsets.US_ASCII)
                .ifBlank { "image/jpeg" }
            p = mimeEnd + 1
        }
        if (p >= end) return null
        p++ // tipo immagine (3 = copertina frontale)
        // Descrizione terminata da 0 (o doppio 0 in UTF-16).
        if (enc == 1 || enc == 2) {
            var q = p
            while (q + 1 < end && !(b[q].toInt() == 0 && b[q + 1].toInt() == 0)) q += 2
            p = q + 2
        } else {
            val descEnd = indexOfByte(b, 0, p, end)
            if (descEnd < 0) return null
            p = descEnd + 1
        }
        if (p >= end) return null
        return b.copyOfRange(p, end) to mime
    }

    /** ID3v2.3 completo: testi UTF-16 con BOM, APIC se c'è la copertina. */
    fun build(meta: MusicMeta, cover: ByteArray?, coverMime: String?): ByteArray {
        val frames = mutableListOf<ByteArray>()
        fun textFrame(id: String, value: String) {
            if (value.isBlank()) return
            val payload = byteArrayOf(1) + value.toByteArray(Charsets.UTF_16)
            frames += frame(id, payload)
        }
        textFrame("TIT2", meta.title)
        textFrame("TPE1", meta.artist)
        textFrame("TALB", meta.album)
        textFrame("TYER", meta.year)
        textFrame("TRCK", meta.track)
        textFrame("TCON", meta.genre)
        if (cover != null && cover.isNotEmpty()) {
            val mime = (coverMime ?: "image/jpeg").toByteArray(Charsets.US_ASCII)
            val payload = byteArrayOf(0) + mime + byteArrayOf(0, 3, 0) + cover
            frames += frame("APIC", payload)
        }
        val body = frames.fold(ByteArray(0)) { acc, f -> acc + f }
        val header = ByteArray(10)
        "ID3".toByteArray(Charsets.US_ASCII).copyInto(header)
        header[3] = 3 // v2.3: la più compatibile coi lettori
        header[4] = 0
        header[5] = 0
        writeSynchsafe(header, 6, body.size)
        return header + body
    }

    private fun frame(id: String, payload: ByteArray): ByteArray {
        val out = ByteArray(10 + payload.size)
        id.toByteArray(Charsets.US_ASCII).copyInto(out)
        out[4] = (payload.size ushr 24).toByte()
        out[5] = (payload.size ushr 16).toByte()
        out[6] = (payload.size ushr 8).toByte()
        out[7] = payload.size.toByte()
        payload.copyInto(out, 10)
        return out
    }
}

// ---------------- Scrittura WAV con metadati ----------------

data class WavTagResult(
    val listInfo: Boolean,
    val id3Chunk: Boolean,
    val coverInId3: Boolean,
)

object WavTagWriter {

    /**
     * Copia un WAV PCM in [out] inserendo LIST INFO + chunk id3 (con
     * copertina APIC) prima dei dati audio. Streaming: il file audio non
     * viene caricato in RAM. Chunk sconosciuti del sorgente (tranne fmt/
     * fact/data) vengono scartati: i nostri WAV interni sono semplici.
     */
    fun writeTaggedWav(
        src: File, out: File, meta: MusicMeta,
        cover: ByteArray?, coverMime: String?, software: String = "KaraokeLibera",
    ): WavTagResult {
        RandomAccessFile(src, "r").use { raf ->
            val head = ByteArray(12)
            raf.readFully(head)
            require(head.startsWith("RIFF") && head.regionEquals(8, "WAVE")) {
                "Il file sorgente non è un WAV"
            }
            // Prima passata: individua fmt/fact/data.
            var fmt: ByteArray? = null
            var fact: ByteArray? = null
            var dataStart = -1L
            var dataSize = 0L
            var pos = 12L
            val total = raf.length()
            while (pos + 8 <= total) {
                raf.seek(pos)
                val ch = ByteArray(8)
                raf.readFully(ch)
                val id = String(ch, 0, 4, Charsets.US_ASCII)
                val size = u32leAt(ch, 4)
                when (id) {
                    "fmt " -> {
                        fmt = ByteArray(size.toInt())
                        raf.seek(pos + 8); raf.readFully(fmt)
                    }
                    "fact" -> {
                        fact = ByteArray(size.toInt())
                        raf.seek(pos + 8); raf.readFully(fact)
                    }
                    "data" -> {
                        dataStart = pos + 8
                        dataSize = minOf(size, total - dataStart)
                        break
                    }
                }
                if (size < 0) break
                pos += 8 + size + (size and 1)
            }
            val fmtBytes = fmt ?: throw IllegalStateException("WAV senza chunk fmt")
            require(dataStart >= 0) { "WAV senza dati audio" }

            val info = buildListInfo(meta, software)
            val id3 = Id3.build(meta, cover, coverMime)
            val riffSize = 4 +
                (8 + fmtBytes.size + (fmtBytes.size and 1)) +
                (fact?.let { 8 + it.size + (it.size and 1) } ?: 0) +
                (8 + info.size + (info.size and 1)) +
                (8 + id3.size + (id3.size and 1)) +
                (8 + dataSize + (dataSize and 1))

            BufferedOutputStream(out.outputStream(), 64 * 1024).use { os ->
                os.write("RIFF".toByteArray(Charsets.US_ASCII))
                os.write(u32le(riffSize))
                os.write("WAVE".toByteArray(Charsets.US_ASCII))
                writeChunk(os, "fmt ", fmtBytes)
                fact?.let { writeChunk(os, "fact", it) }
                writeChunk(os, "LIST", info)
                writeChunk(os, "id3 ", id3)
                os.write("data".toByteArray(Charsets.US_ASCII))
                os.write(u32le(dataSize))
                raf.seek(dataStart)
                val buf = ByteArray(64 * 1024)
                var remaining = dataSize
                while (remaining > 0) {
                    val n = raf.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
                    if (n < 0) break
                    os.write(buf, 0, n)
                    remaining -= n
                }
                if (dataSize and 1L == 1L) os.write(0)
            }
            return WavTagResult(
                listInfo = true, id3Chunk = true,
                coverInId3 = cover != null && cover.isNotEmpty(),
            )
        }
    }

    /** LIST INFO: valori UTF-8 terminati da NUL (ffprobe li legge così). */
    private fun buildListInfo(meta: MusicMeta, software: String): ByteArray {
        val subs = mutableListOf<ByteArray>()
        fun sub(id: String, value: String) {
            if (value.isBlank()) return
            val payload = value.toByteArray(Charsets.UTF_8) + byteArrayOf(0)
            val chunk = ByteArray(8 + payload.size + (payload.size and 1))
            id.toByteArray(Charsets.US_ASCII).copyInto(chunk)
            u32le(payload.size.toLong()).copyInto(chunk, 4)
            payload.copyInto(chunk, 8)
            subs += chunk
        }
        sub("INAM", meta.title)
        sub("IART", meta.artist)
        sub("IPRD", meta.album)
        sub("ICRD", meta.year)
        sub("ITRK", meta.track)
        sub("IPRT", meta.track) // alias usato da ffmpeg/alcuni lettori
        sub("IGNR", meta.genre)
        sub("ISFT", software)
        return "INFO".toByteArray(Charsets.US_ASCII) +
            subs.fold(ByteArray(0)) { acc, c -> acc + c }
    }

    private fun writeChunk(os: BufferedOutputStream, id: String, payload: ByteArray) {
        os.write(id.toByteArray(Charsets.US_ASCII))
        os.write(u32le(payload.size.toLong()))
        os.write(payload)
        if (payload.size and 1 == 1) os.write(0)
    }
}

// ---------------- Utilità byte ----------------

internal fun ByteArray.startsWith(s: String): Boolean =
    regionEquals(0, s)

internal fun ByteArray.regionEquals(offset: Int, s: String): Boolean {
    if (offset + s.length > size) return false
    for (i in s.indices) if (this[offset + i] != s[i].code.toByte()) return false
    return true
}

internal fun u32leAt(b: ByteArray, off: Int): Long =
    (b[off].toLong() and 0xFF) or ((b[off + 1].toLong() and 0xFF) shl 8) or
        ((b[off + 2].toLong() and 0xFF) shl 16) or ((b[off + 3].toLong() and 0xFF) shl 24)

internal fun u32beAt(b: ByteArray, off: Int): Long =
    ((b[off].toLong() and 0xFF) shl 24) or ((b[off + 1].toLong() and 0xFF) shl 16) or
        ((b[off + 2].toLong() and 0xFF) shl 8) or (b[off + 3].toLong() and 0xFF)

internal fun u64beAt(b: ByteArray, off: Int): Long =
    (u32beAt(b, off) shl 32) or u32beAt(b, off + 4)

internal fun u32le(v: Long): ByteArray = byteArrayOf(
    (v and 0xFF).toByte(), ((v ushr 8) and 0xFF).toByte(),
    ((v ushr 16) and 0xFF).toByte(), ((v ushr 24) and 0xFF).toByte(),
)

internal fun synchsafe(b: ByteArray, off: Int): Int =
    ((b[off].toInt() and 0x7F) shl 21) or ((b[off + 1].toInt() and 0x7F) shl 14) or
        ((b[off + 2].toInt() and 0x7F) shl 7) or (b[off + 3].toInt() and 0x7F)

internal fun writeSynchsafe(b: ByteArray, off: Int, v: Int) {
    b[off] = ((v ushr 21) and 0x7F).toByte()
    b[off + 1] = ((v ushr 14) and 0x7F).toByte()
    b[off + 2] = ((v ushr 7) and 0x7F).toByte()
    b[off + 3] = (v and 0x7F).toByte()
}

internal fun indexOf(b: ByteArray, needle: ByteArray, from: Int, to: Int): Int {
    val limit = minOf(to, b.size) - needle.size
    var i = maxOf(0, from)
    while (i <= limit) {
        var ok = true
        for (j in needle.indices) if (b[i + j] != needle[j]) { ok = false; break }
        if (ok) return i
        i++
    }
    return -1
}

internal fun indexOfByte(b: ByteArray, value: Int, from: Int, to: Int): Int {
    var i = from
    val limit = minOf(to, b.size)
    while (i < limit) {
        if ((b[i].toInt() and 0xFF) == value) return i
        i++
    }
    return -1
}

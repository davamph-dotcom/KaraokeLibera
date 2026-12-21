package com.davide.karaokelibera.meta

/**
 * Metadati musicali (v1.1.0): codice originale, nessuna libreria esterna.
 * Questo file è Kotlin puro (niente Android): fallback da nome file,
 * serializzazione JSON semplice e nomi file di export. I parser/scrittori
 * di tag veri stanno in TagIo.kt, la lettura Android (MediaMetadataRetriever)
 * in MetaReader.kt. Lo stesso modulo vive in VoceLibera (pacchetto suo),
 * così le due app leggono/scrivono gli stessi campi allo stesso modo.
 */
data class MusicMeta(
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val year: String = "",
    val track: String = "",
    val genre: String = "",
) {
    fun isBlank(): Boolean =
        title.isBlank() && artist.isBlank() && album.isBlank() &&
            year.isBlank() && track.isBlank() && genre.isBlank()

    /** Riempie i campi vuoti con quelli di [fallback] (tag > nome file). */
    fun mergedOver(fallback: MusicMeta): MusicMeta = MusicMeta(
        title = title.ifBlank { fallback.title },
        artist = artist.ifBlank { fallback.artist },
        album = album.ifBlank { fallback.album },
        year = year.ifBlank { fallback.year },
        track = track.ifBlank { fallback.track },
        genre = genre.ifBlank { fallback.genre },
    )

    /** "Artista - Titolo", o solo titolo se l'artista manca. */
    fun displayTitle(): String = when {
        artist.isNotBlank() && title.isNotBlank() -> "$artist - $title"
        title.isNotBlank() -> title
        artist.isNotBlank() -> artist
        else -> ""
    }

    /** Riga secondaria per libreria/mixer: album · anno · traccia · genere. */
    fun detailLine(): String = listOfNotNull(
        album.takeIf { it.isNotBlank() },
        year.takeIf { it.isNotBlank() },
        track.takeIf { it.isNotBlank() }?.let { "traccia $it" },
        genre.takeIf { it.isNotBlank() },
    ).joinToString(" · ")

    /** Copia con titolo marcato per l'export: "Teorema (base)". */
    fun withTitleSuffix(suffix: String): MusicMeta =
        if (title.isBlank() || suffix.isBlank()) this
        else copy(title = "$title ($suffix)")
}

/** Metadati + copertina incorporata (byte grezzi JPEG/PNG/WebP). */
class MetaWithCover(
    val meta: MusicMeta,
    val cover: ByteArray? = null,
    val coverMime: String? = null,
    /** Da dove arrivano i dati, per il log: "tag ID3v2", "nome file"... */
    val source: String = "",
)

/**
 * Fallback dal nome file quando i tag mancano: "Artista - Titolo" con
 * varianti di trattino (–, —, -) e underscore, numero traccia iniziale
 * ("01 - ...", "01. ...") e rimozione dei suffissi karaoke/base/voce
 * SOLO quando sono chiaramente separati (parentesi, quadre, " - ",
 * underscore finale): un titolo che finisce davvero con quelle parole
 * senza separatore non viene toccato.
 */
object FilenameMeta {
    private val safeSuffixes = listOf(
        "karaoke", "base", "strumentale", "instrumental", "backing track",
        "voce guida", "voce", "vocal", "vocals", "guida",
    )
    private val extRegex = Regex(
        "\\.(mp3|m4a|aac|flac|wav|wave|ogg|oga|opus|mp4|mkv|webm|wma|aiff?)$",
        RegexOption.IGNORE_CASE)

    fun parse(fileName: String): MusicMeta {
        var name = fileName.substringAfterLast('/').substringAfterLast('\\')
        name = name.replace(extRegex, "").trim()
        if (name.isBlank()) return MusicMeta()

        // Suffissi sicuri in coda, anche ripetuti: "Teorema (karaoke) [base]".
        var changed = true
        while (changed) {
            changed = false
            val lower = name.lowercase()
            for (suf in safeSuffixes) {
                for (sep in listOf(" ($suf)", " [$suf]", " - $suf", " – $suf",
                    " — $suf", "_$suf", " ($suf version)", " ($suf version)")) {
                    if (lower.endsWith(sep) && name.length > sep.length + 1) {
                        name = name.dropLast(sep.length).trim()
                            .trimEnd('-', '–', '—', '_', ' ').trim()
                        changed = true
                        break
                    }
                }
                if (changed) break
            }
        }
        // Prefisso tra parentesi: "[Karaoke] Teorema", "(Base) Teorema".
        val prefix = Regex("^\\[(karaoke|base|strumentale)]\\s*", RegexOption.IGNORE_CASE)
        name = name.replace(prefix, "").trim()
        if (name.isBlank()) return MusicMeta()

        // Underscore come separatore: "Artista_-_Titolo", "Artista_Titolo".
        // Solo se non ci sono già trattini spaziati (evita di rovinare
        // titoli con underscore veri quando il trattino c'è già).
        val hasDashSep = Regex("\\s[-–—]\\s").containsMatchIn(name)
        if (!hasDashSep && name.contains('_')) {
            val underParts = name.split('_').map { it.trim() }
                .filter { it.isNotBlank() }
            name = when {
                // "Artista_Titolo" (spazi dentro le parti): separatore unico.
                underParts.size == 2 && !name.contains('-') ->
                    "${underParts[0]} - ${underParts[1]}"
                else -> {
                    // "Artista_-_Titolo": underscore = spazi, il - separa.
                    name.replace('_', ' ').replace(Regex("\\s+"), " ").trim()
                        .replace(Regex("\\s*-\\s*"), " - ").trim()
                }
            }
        }

        // Numero traccia iniziale: "01 - ...", "01. ...", "1) ...".
        var track = ""
        val trackMatch = Regex("^(\\d{1,3})\\s*[-.)]\\s+(.+)$").find(name)
        if (trackMatch != null) {
            track = trackMatch.groupValues[1].trimStart('0').ifBlank { "0" }
            name = trackMatch.groupValues[2].trim()
        }

        val parts = name.split(Regex("\\s+[-–—]\\s+"))
            .map { it.trim() }.filter { it.isNotBlank() }
        // Primo segmento = parola di servizio ("Karaoke - Artista - Titolo"):
        // si scarta solo se restano almeno artista e titolo.
        val usable = if (parts.size >= 3 &&
            parts[0].lowercase() in safeSuffixes) parts.drop(1) else parts
        return when {
            usable.size >= 2 -> MusicMeta(
                artist = usable[0],
                // "Artista - Album - Titolo": il titolo tiene il resto unito,
                // non inventiamo un album dal nome file.
                title = usable.drop(1).joinToString(" - "),
                track = track,
            )
            usable.size == 1 -> MusicMeta(title = usable[0], track = track)
            else -> MusicMeta(title = name, track = track)
        }
    }
}

/** Nome file export: "Artista - Titolo (base).wav", ripulito dai caratteri vietati. */
fun exportFileName(meta: MusicMeta, suffix: String, ext: String = "wav"): String {
    val base = meta.displayTitle().ifBlank { "Canzone" }
    val withSuffix = if (suffix.isBlank()) base else "$base ($suffix)"
    val safe = withSuffix.replace(Regex("[\\\\/:*?\"<>|]"), "_")
        .replace(Regex("\\s+"), " ").trim().trim('.')
        .ifBlank { "Canzone" }.take(120)
    return "$safe.$ext"
}

// ---- JSON piatto (solo stringhe): persistenza metadati senza dipendenze ----

fun metaToJson(meta: MusicMeta): String {
    fun esc(s: String): String = buildString {
        for (c in s) when (c) {
            '"' -> append("\\\"")
            '\\' -> append("\\\\")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            else -> if (c.code < 0x20) append("\\u%04x".format(c.code)) else append(c)
        }
    }
    return "{\"title\":\"${esc(meta.title)}\",\"artist\":\"${esc(meta.artist)}\"," +
        "\"album\":\"${esc(meta.album)}\",\"year\":\"${esc(meta.year)}\"," +
        "\"track\":\"${esc(meta.track)}\",\"genre\":\"${esc(meta.genre)}\"}"
}

/** Parser tollerante del JSON piatto scritto da [metaToJson] (e simili). */
fun metaFromJson(json: String): MusicMeta? {
    fun field(key: String): String {
        val m = Regex("\"$key\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"").find(json)
            ?: return ""
        val raw = m.groupValues[1]
        val sb = StringBuilder()
        var i = 0
        while (i < raw.length) {
            val c = raw[i]
            if (c == '\\' && i + 1 < raw.length) {
                when (raw[i + 1]) {
                    'n' -> { sb.append('\n'); i += 2 }
                    'r' -> { sb.append('\r'); i += 2 }
                    't' -> { sb.append('\t'); i += 2 }
                    'u' -> {
                        val hex = raw.substring(i + 2, minOf(i + 6, raw.length))
                        sb.append(hex.toIntOrNull(16)?.toChar() ?: '?')
                        i += 6
                    }
                    else -> { sb.append(raw[i + 1]); i += 2 }
                }
            } else {
                sb.append(c)
                i++
            }
        }
        return sb.toString()
    }
    val meta = MusicMeta(
        title = field("title"), artist = field("artist"),
        album = field("album"), year = field("year"),
        track = field("track"), genre = field("genre"),
    )
    return if (meta.isBlank() && !json.contains("title")) null else meta
}

/** Generi ID3v1 standard (indice = codice numerico nei tag vecchi). */
val ID3_GENRES: List<String> = (
    "Blues,Classic Rock,Country,Dance,Disco,Funk,Grunge,Hip-Hop,Jazz,Metal," +
        "New Age,Oldies,Other,Pop,R&B,Rap,Reggae,Rock,Techno,Industrial," +
        "Alternative,Ska,Death Metal,Pranks,Soundtrack,Euro-Techno,Ambient," +
        "Trip-Hop,Vocal,Jazz+Funk,Fusion,Trance,Classical,Instrumental,Acid," +
        "House,Game,Sound Clip,Gospel,Noise,AlternRock,Bass,Soul,Punk,Space," +
        "Meditative,Instrumental Pop,Instrumental Rock,Ethnic,Gothic,Darkwave," +
        "Techno-Industrial,Electronic,Pop-Folk,Eurodance,Dream,Southern Rock," +
        "Comedy,Cult,Gangsta,Top 40,Christian Rap,Pop/Funk,Jungle,Native American," +
        "Cabaret,New Wave,Psychadelic,Rave,Showtunes,Trailer,Lo-Fi,Tribal," +
        "Acid Punk,Acid Jazz,Polka,Retro,Musical,Rock & Roll,Hard Rock,Folk," +
        "Folk-Rock,National Folk,Swing,Fast Fusion,Bebob,Latin,Revival,Celtic," +
        "Bluegrass,Avantgarde,Gothic Rock,Progressive Rock,Psychedelic Rock," +
        "Symphonic Rock,Slow Rock,Big Band,Chorus,Easy Listening,Acoustic," +
        "Humour,Speech,Chanson,Opera,Chamber Music,Sonata,Symphony,Booty Bass," +
        "Primus,Porn Groove,Satire,Slow Jam,Club,Tango,Samba,Folklore,Ballad," +
        "Power Ballad,Rhythmic Soul,Freestyle,Duet,Punk Rock,Drum Solo,Acapella," +
        "Euro-House,Dance Hall,Goa,Drum & Bass,Club-House,Hardcore,Terror," +
        "Indie,BritPop,Negerpunk,Polsk Punk,Beat,Gangsta Rap,Heavy Metal," +
        "Black Metal,Crossover,Contemporary Christian,Christian Rock,Merengue," +
        "Salsa,Thrash Metal,Anime,JPop,Synthpop"
    ).split(",")

/** "(17)" o "17" -> "Rock"; testo normale invariato. */
fun normalizeGenre(raw: String): String {
    val t = raw.trim()
    val m = Regex("^\\((\\d{1,3})\\)\\s*(.*)$").find(t)
    if (m != null) {
        val idx = m.groupValues[1].toIntOrNull()
        val rest = m.groupValues[2].trim()
        if (rest.isNotBlank()) return rest
        if (idx != null && idx in ID3_GENRES.indices) return ID3_GENRES[idx]
        return ""
    }
    return t
}

/** "1984-05-01" / "01/05/1984" / "1984" -> "1984" se riconoscibile. */
fun normalizeYear(raw: String): String {
    val t = raw.trim()
    Regex("(19|20)\\d{2}").find(t)?.let { return it.value }
    return t.take(10)
}

/** "3/12" resta "3/12"; "03" -> "3". */
fun normalizeTrack(raw: String): String {
    val t = raw.trim()
    val m = Regex("^(\\d{1,3})(\\s*/\\s*\\d{1,3})?$").find(t) ?: return t
    val n = m.groupValues[1].trimStart('0').ifBlank { "0" }
    val total = m.groupValues[2].replace(Regex("\\s"), "")
    return n + total
}

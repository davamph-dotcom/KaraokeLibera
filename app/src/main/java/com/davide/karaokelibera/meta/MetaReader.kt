package com.davide.karaokelibera.meta

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Lettura metadati su Android: MediaMetadataRetriever è la fonte
 * principale (copre i formati che Android sa aprire), i parser originali
 * di TagIo.kt riempiono i buchi (album/anno/traccia/genere/copertina che
 * il retriever a volte non restituisce, es. FLAC/OGG), e il nome file
 * "Artista - Titolo" è il fallback finale. Mai eccezioni verso l'UI:
 * nel peggiore dei casi torna il fallback da nome file.
 */
object MetaReader {

    /** Da URI (file picker / handoff): testa del file per i parser tag. */
    fun readFromUri(ctx: Context, uri: Uri, displayName: String): MetaWithCover {
        var fromRetriever = MetaWithCover(MusicMeta())
        runCatching {
            val r = MediaMetadataRetriever()
            try {
                r.setDataSource(ctx, uri)
                fromRetriever = fromRetriever(r)
            } finally {
                r.release()
            }
        }
        var fromTags: MetaWithCover? = null
        runCatching {
            ctx.contentResolver.openInputStream(uri)?.use { input ->
                val head = readUpTo(input, TagParsers.HEAD_BYTES)
                fromTags = TagParsers.parseHead(head)
            }
        }
        return combine(fromRetriever, fromTags, displayName)
    }

    /** Da file locale (libreria): i parser possono cercare in tutto il file. */
    fun readFromFile(file: File, displayName: String): MetaWithCover {
        var fromRetriever = MetaWithCover(MusicMeta())
        runCatching {
            val r = MediaMetadataRetriever()
            try {
                r.setDataSource(file.absolutePath)
                fromRetriever = fromRetriever(r)
            } finally {
                r.release()
            }
        }
        val fromTags = runCatching { TagParsers.parseFile(file) }.getOrNull()
        return combine(fromRetriever, fromTags, displayName)
    }

    private fun combine(
        retriever: MetaWithCover,
        tags: MetaWithCover?,
        displayName: String,
    ): MetaWithCover {
        val fallback = FilenameMeta.parse(displayName)
        // Priorità: tag del file > retriever > nome file. I tag originali
        // sono più completi (traccia/genere/copertina), il retriever copre
        // i formati che i parser non conoscono (es. WMA, video).
        var meta = (tags?.meta ?: MusicMeta())
            .mergedOver(retriever.meta)
            .mergedOver(fallback)
        // Se il "titolo" del retriever è in realtà il nome file intero e il
        // fallback ha separato artista/titolo, preferisci la separazione.
        if (meta.artist.isBlank() && fallback.artist.isNotBlank() &&
            meta.title.contains(fallback.artist, ignoreCase = true)
        ) {
            meta = meta.copy(title = fallback.title, artist = fallback.artist)
        }
        val cover = tags?.cover ?: retriever.cover
        val coverMime = tags?.coverMime ?: retriever.coverMime
        val source = when {
            tags != null && !tags.meta.isBlank() -> tags.source
            !retriever.meta.isBlank() -> "metadati Android"
            fallback.artist.isNotBlank() -> "nome file (Artista - Titolo)"
            else -> "nome file"
        }
        val (shrunkCover, shrunkMime) = shrinkCover(cover, coverMime)
        return MetaWithCover(meta, shrunkCover, shrunkMime, source)
    }

    private fun fromRetriever(r: MediaMetadataRetriever): MetaWithCover {
        fun key(k: Int): String = r.extractMetadata(k)?.trim().orEmpty()
        val meta = MusicMeta(
            title = key(MediaMetadataRetriever.METADATA_KEY_TITLE),
            artist = key(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                .ifBlank { key(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST) },
            album = key(MediaMetadataRetriever.METADATA_KEY_ALBUM),
            year = normalizeYear(
                key(MediaMetadataRetriever.METADATA_KEY_YEAR)
                    .ifBlank { key(MediaMetadataRetriever.METADATA_KEY_DATE) }),
            track = normalizeTrack(
                key(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER)),
            genre = normalizeGenre(key(MediaMetadataRetriever.METADATA_KEY_GENRE)),
        )
        val picture = runCatching { r.embeddedPicture }.getOrNull()
        return MetaWithCover(meta, picture, picture?.let { sniffImageMime(it) })
    }

    private fun readUpTo(input: java.io.InputStream, max: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(64 * 1024)
        while (out.size() < max) {
            val n = input.read(buf, 0, minOf(buf.size, max - out.size()))
            if (n < 0) break
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    /** Riconosce JPEG/PNG/WebP dai magic byte; null se non è un'immagine nota. */
    fun sniffImageMime(b: ByteArray): String? = when {
        b.size >= 3 && b[0] == 0xFF.toByte() && b[1] == 0xD8.toByte() ->
            "image/jpeg"
        b.size >= 8 && b[0] == 0x89.toByte() && b[1] == 0x50.toByte() ->
            "image/png"
        b.size >= 12 && b.regionEquals(0, "RIFF") && b.regionEquals(8, "WEBP") ->
            "image/webp"
        else -> null
    }

    /**
     * Copertina troppo grande (>1024px o >1,5 MB): ridimensiona a JPEG,
     * così libreria/export/handoff restano leggeri. Se non decodificabile
     * o non è un'immagine nota, la scarta (mai file corrotti in libreria).
     */
    fun shrinkCover(cover: ByteArray?, mime: String?): Pair<ByteArray?, String?> {
        if (cover == null || cover.isEmpty()) return null to null
        val realMime = sniffImageMime(cover) ?: return null to null
        if (cover.size <= 1_500_000) {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(cover, 0, cover.size, bounds)
            if (bounds.outWidth in 1..1024 && bounds.outHeight in 1..1024) {
                return cover to realMime
            }
            if (bounds.outWidth <= 0) return null to null
        }
        return runCatching {
            val bmp = BitmapFactory.decodeByteArray(cover, 0, cover.size)
                ?: return null to null
            val scale = 1024f / maxOf(bmp.width, bmp.height)
            val scaled = if (scale < 1f) Bitmap.createScaledBitmap(
                bmp, (bmp.width * scale).toInt().coerceAtLeast(1),
                (bmp.height * scale).toInt().coerceAtLeast(1), true) else bmp
            val out = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, 85, out)
            out.toByteArray() to "image/jpeg"
        }.getOrDefault(null to null)
    }

    /** Salva la copertina in [dir] come cover.jpg/png; ritorna il file. */
    fun saveCover(dir: File, cover: ByteArray?, mime: String?): File? {
        if (cover == null || cover.isEmpty()) return null
        val ext = if (mime == "image/png") "png" else "jpg"
        // Via le vecchie copertine con altra estensione.
        File(dir, "cover.jpg").takeIf { ext != "jpg" }?.delete()
        File(dir, "cover.png").takeIf { ext != "png" }?.delete()
        val out = File(dir, "cover.$ext")
        runCatching { out.writeBytes(cover) }.getOrElse { return null }
        return out
    }

    /** File copertina già salvato in [dir], se esiste. */
    fun coverFileIn(dir: File): File? =
        listOf("cover.jpg", "cover.png").map { File(dir, it) }
            .firstOrNull { it.exists() && it.length() > 0 }
}

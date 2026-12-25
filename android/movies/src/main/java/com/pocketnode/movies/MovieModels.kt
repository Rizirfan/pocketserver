package com.pocketnode.movies

import android.content.Context
import java.net.URLEncoder

data class MovieItem(
    val name: String,
    val rawTitle: String,
    val ext: String,
    val sizeBytes: Long,
    val mtimeMs: Long,
    val cleanTitle: String,
    val year: Int?,
    val badges: List<String>,
    val language: String?,
) {
    fun streamUrl(baseServerUrl: String): String {
        val base = baseServerUrl.trimEnd('/')
        val encoded = URLEncoder.encode(name, "UTF-8").replace("+", "%20")
        return "$base/api/v1/movies/stream?name=$encoded"
    }

    fun thumbUrl(baseServerUrl: String): String {
        val base = baseServerUrl.trimEnd('/')
        val encoded = URLEncoder.encode(name, "UTF-8").replace("+", "%20")
        return "$base/api/v1/movies/thumb?name=$encoded"
    }
}

data class MovieProgress(
    val positionMs: Long,
    val durationMs: Long,
    val updatedAtMs: Long,
) {
    val fraction: Float
        get() = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
}

/**
 * Extracts a clean Netflix-style display title, year, language, and technical
 * badges (`1080P`, `DD5.1`, `AAC`, `x264`, `ESub`, `MKV`) from messy filenames.
 */
object MovieMetadataParser {
    private val sitePrefixRegex = Regex("""^(www\.[a-z0-9.-]+|[a-z0-9-]+\.(com|de|org|net|cc|to|mx|in|ws))[\s._-]+""", RegexOption.IGNORE_CASE)
    private val yearRegex = Regex("""\b(19\d{2}|20\d{2})\b""")
    private val noiseCutRegex = Regex(
        """\b(1080p|720p|480p|2160p|4k|hdr10\+?|hdrip|web-?dl|webrip|bluray|brrip|dvdrip|hq|hd|x264|x265|hevc|h\.?264|h\.?265|avc|10bit|dd5\.?1|ddp5\.?1|ac3|eac3|dts|aac|esub|sub|multi|dual|\d+kbps|\d+(\.\d+)?gb|\d+mb)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val languageRegex = Regex(
        """\b(Tamil|Telugu|Hindi|Malayalam|Kannada|English|Korean|Japanese|Spanish|French)\b""",
        RegexOption.IGNORE_CASE,
    )

    fun parse(name: String, fallbackTitle: String, ext: String, sizeBytes: Long, mtimeMs: Long): MovieItem {
        val base = name.substringBeforeLast('.')
            .replace(sitePrefixRegex, "")
            .replace(Regex("""[._-]+"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()

        val yearMatch = yearRegex.find(base)
        val year = yearMatch?.groupValues?.get(1)?.toIntOrNull()
        val lang = languageRegex.find(base)?.groupValues?.get(1)
            ?.replaceFirstChar { it.uppercaseChar() }

        var title = base
        if (yearMatch != null && yearMatch.range.first > 1) {
            title = base.substring(0, yearMatch.range.first).trim()
        } else {
            val noiseMatch = noiseCutRegex.find(base)
            if (noiseMatch != null && noiseMatch.range.first > 1) {
                title = base.substring(0, noiseMatch.range.first).trim()
            }
        }
        title = title.trim(' ', '-', '(', ')', '[', ']')
            .ifBlank { fallbackTitle.ifBlank { base.ifBlank { name } } }

        val lower = name.lowercase()
        val badges = buildList {
            when {
                "2160p" in lower || "4k" in lower -> add("4K")
                "1080p" in lower -> add("1080P")
                "720p" in lower -> add("720P")
                "480p" in lower -> add("480P")
            }
            if (ext.isNotBlank()) add(ext.uppercase())
            when {
                "ddp5" in lower || "eac3" in lower -> add("DD+ 5.1")
                "dd5" in lower || "ac3" in lower -> add("DD 5.1")
                "dts" in lower -> add("DTS")
            }
            if ("aac" in lower) add("AAC")
            when {
                "hevc" in lower || "x265" in lower || "h265" in lower -> add("HEVC")
                "x264" in lower || "h264" in lower -> add("x264")
            }
            if ("esub" in lower || "sub" in lower) add("ESub")
        }.distinct()

        return MovieItem(
            name = name,
            rawTitle = fallbackTitle,
            ext = ext.lowercase(),
            sizeBytes = sizeBytes,
            mtimeMs = mtimeMs,
            cleanTitle = title,
            year = year,
            badges = badges,
            language = lang,
        )
    }
}

class MovieProgressStore(context: Context) {
    private val prefs = context.getSharedPreferences("pocketnode_movies_progress", Context.MODE_PRIVATE)

    fun save(movieName: String, positionMs: Long, durationMs: Long) {
        if (movieName.isBlank() || durationMs <= 0L) return
        val key = keyOf(movieName)
        // If movie is >95% finished or barely started (<5s), clear resume point.
        if (positionMs < 5_000L || positionMs > (durationMs * 0.95f).toLong()) {
            prefs.edit().remove(key).apply()
            return
        }
        val now = System.currentTimeMillis()
        prefs.edit().putString(key, "$positionMs|$durationMs|$now").apply()
    }

    fun get(movieName: String): MovieProgress? {
        val raw = prefs.getString(keyOf(movieName), null) ?: return null
        val parts = raw.split("|")
        if (parts.size < 3) return null
        val pos = parts[0].toLongOrNull() ?: return null
        val dur = parts[1].toLongOrNull() ?: return null
        val upd = parts[2].toLongOrNull() ?: 0L
        return MovieProgress(pos, dur, upd)
    }

    fun loadAll(names: List<String>): Map<String, MovieProgress> = buildMap {
        names.forEach { n -> get(n)?.let { put(n, it) } }
    }

    private fun keyOf(name: String): String = "pos_${name.hashCode()}"
}

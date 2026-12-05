package us.dannyhand.ipabackup.sync

import us.dannyhand.ipabackup.plist.BinaryPlistWriter
import java.util.Date

/**
 * Operation files for a Music sync: a binary plist of operations the device imports itself.
 *
 *     revision:   <next Media anchor>
 *     timestamp:  <date>
 *     operations:
 *       - {operation: update_db_info, pid: <database>, db_info: {primary_container_pid}}
 *       - {operation: insert_track, pid, item: {...}, item_stats: {...}, avformat_info: {...}, location: {kind}}
 *
 * Staged in /iTunes_Control/Sync/Media with its signature (see [Grappa]). Before iOS 7 there's one file,
 * named after the revision: "Sync_<revision as 8 hex digits>.plist". The keys follow rustunes' write-up of
 * the protocol (MIT, © 2026 Feim Biba); betterTunes used the same on iOS 6.1.3.
 */
object SyncOps {
    const val STAGING_DIR = "/iTunes_Control/Sync/Media"
    /** Where song files wait before the device asks for them, then are renamed to the asset ID. */
    const val AIRLOCK = "/Airlock/Media"

    fun fileName(revision: Long) = "Sync_%08X.plist".format(revision)

    class Track(
        val pid: Long,
        val title: String,
        val artist: String?,
        val album: String?,
        val albumArtist: String?,
        val composer: String?,
        val genre: String?,
        val trackNumber: Int,
        val trackCount: Int,
        val discNumber: Int,
        val discCount: Int,
        val year: Int,
        val durationMs: Long,
        /** 301 MP3, 502 AAC, 601 Apple Lossless. */
        val audioFormat: Int,
        /** "MPEG audio file", "AAC audio file"… */
        val kind: String,
        val bitRateKbps: Int,
        val sampleRate: Int,
        /**
         * A cover sent with the song: a host-chosen image ID above every one the device has, and the JPEG's size.
         * iOS 6 doesn't read covers embedded in the file; only one registered this way shows.
         */
        val artworkCacheId: Long = 0,
        val artworkSize: Long = 0,
    )

    fun Track.withArtwork(cacheId: Long, jpegSize: Long) = Track(pid, title, artist, album, albumArtist, composer, genre,
        trackNumber, trackCount, discNumber, discCount, year, durationMs, audioFormat, kind, bitRateKbps, sampleRate, cacheId, jpegSize)

    /**
     * How the device should describe a song file, from its tags, or null if it can't be sent this way: only
     * MP3, AAC and Apple Lossless with a known length. Text tags are trimmed; empty ones are left out.
     */
    fun trackFrom(info: us.dannyhand.ipabackup.util.AudioInfo.Info, fallbackTitle: String, pid: Long): Track? {
        if (info.durationMs <= 0) return null
        val rate = if (info.sampleRate in 8_000..192_000) info.sampleRate else 44_100
        val (format, kind) = when (info.format) {
            us.dannyhand.ipabackup.util.AudioInfo.Format.MP3 ->
                (if (rate >= 32_000) 301 else if (rate >= 16_000) 302 else 303) to "MPEG audio file"
            us.dannyhand.ipabackup.util.AudioInfo.Format.AAC -> 502 to "AAC audio file"
            us.dannyhand.ipabackup.util.AudioInfo.Format.ALAC -> 601 to "Apple Lossless audio file"
            else -> return null
        }
        fun clean(s: String?) = s?.replace(Regex("[\\u0000-\\u001F\\u007F]"), " ")?.trim()?.takeIf { it.isNotEmpty() }
        return Track(
            pid = pid,
            title = clean(info.title) ?: clean(fallbackTitle) ?: "Untitled",
            artist = clean(info.artist) ?: clean(info.albumArtist),
            album = clean(info.album),
            albumArtist = clean(info.albumArtist),
            composer = clean(info.composer),
            genre = clean(info.genre),
            trackNumber = info.track.coerceIn(0, 9999), trackCount = info.trackCount.coerceIn(0, 9999),
            discNumber = info.disc.coerceIn(0, 999), discCount = info.discCount.coerceIn(0, 999),
            year = info.year.takeIf { it in 1000..9999 } ?: 0,
            durationMs = info.durationMs,
            audioFormat = format,
            kind = kind,
            bitRateKbps = info.bitrateKbps.coerceIn(0, 100_000),
            sampleRate = rate,
        )
    }

    /** Repeats the device's own database identity; always the first operation. */
    fun updateDbInfo(dbPid: Long, primaryContainerPid: Long) = linkedMapOf(
        "operation" to "update_db_info",
        "pid" to dbPid,
        "db_info" to linkedMapOf("primary_container_pid" to primaryContainerPid),
    )

    fun insertTrack(t: Track, now: Date): Map<String, Any> {
        val item = linkedMapOf<String, Any>()
        fun text(key: String, sortKey: String?, value: String?) {
            if (value.isNullOrEmpty()) return
            item[key] = value
            if (sortKey != null) item[sortKey] = sortName(value)
        }
        text("title", "sort_name", t.title)
        text("artist", "sort_artist", t.artist)
        text("album", "sort_album", t.album)
        text("album_artist", "sort_album_artist", t.albumArtist)
        text("composer", "sort_composer", t.composer)
        text("genre", null, t.genre)
        val groupArtist = t.albumArtist ?: t.artist ?: ""
        item["album_pid"] = nameId("album", groupArtist, t.album ?: "")
        item["artist_pid"] = nameId("artist", groupArtist)
        fun number(key: String, v: Int) { if (v > 0) item[key] = v.toLong() }
        number("track_number", t.trackNumber)
        number("track_count", t.trackCount)
        number("disc_number", t.discNumber)
        number("disc_count", t.discCount)
        number("year", t.year)
        item["total_time_ms"] = t.durationMs
        item["is_song"] = true
        item["remember_bookmark"] = false
        item["date_created"] = now
        item["date_modified"] = now
        // Always present; 0 without a registered cover. It's a size, not a digest: the image plus its container
        // (17 bytes for an MP4 cover, which is what iTunes and betterTunes send for any JPEG).
        if (t.artworkCacheId > 0 && t.artworkSize > 0) {
            item["artwork_checksum"] = t.artworkSize + 17
            item["artwork_cache_id"] = t.artworkCacheId
        } else item["artwork_checksum"] = 0L

        val stats = linkedMapOf<String, Any>(
            "play_count_user" to 0L, "skip_count_user" to 0L,
            "play_count_recent" to 0L, "skip_count_recent" to 0L, "has_been_played" to false,
        )
        val av = linkedMapOf<String, Any>(
            "audio_format" to t.audioFormat.toLong(),
            "sample_rate" to t.sampleRate.toDouble(),
            "bit_rate" to t.bitRateKbps.toLong(),
            // In samples; must be positive.
            "duration" to t.durationMs * t.sampleRate / 1000,
        )
        if (t.audioFormat in 301..303) av["channels"] = 2L
        return linkedMapOf(
            "operation" to "insert_track",
            "pid" to t.pid,
            "item" to item,
            "item_stats" to stats,
            "avformat_info" to av,
            "location" to linkedMapOf("kind" to t.kind),
        )
    }

    /**
     * A new cover for a song already in the library: only the cover fields change. The device then asks for
     * the image alone (asset part 2), staged at Airlock/Media/Artwork/<asset ID> and completed with an empty path.
     */
    fun updateTrackArtwork(pid: Long, cacheId: Long, jpegSize: Long): Map<String, Any> {
        require(cacheId >= 100 && jpegSize > 0)
        return linkedMapOf(
            "operation" to "update_track",
            "pid" to pid,
            "item" to linkedMapOf<String, Any>("artwork_cache_id" to cacheId, "artwork_checksum" to jpegSize + 17),
        )
    }

    fun operationFile(revision: Long, operations: List<Map<String, Any>>, now: Date): ByteArray =
        BinaryPlistWriter.write(linkedMapOf("revision" to revision, "timestamp" to now, "operations" to operations))

    /** The name without a leading article, as iTunes sorts it. */
    fun sortName(s: String): String {
        for (article in listOf("The ", "A ", "An ")) if (s.length > article.length && s.startsWith(article, ignoreCase = true)) return s.substring(article.length)
        return s
    }

    /** Album and artist IDs only have to be stable (the device groups by name): FNV-1a over the lowercased names. */
    fun nameId(vararg parts: String): Long {
        var h = -0x340d631b7bdddcdbL // 0xcbf29ce484222325
        for (p in parts) for (b in p.lowercase().toByteArray(Charsets.UTF_8) + 0) {
            h = h xor (b.toLong() and 0xFF)
            h *= 0x100000001b3L
        }
        return h
    }

    /**
     * The library identity in iTunesPrefs: the library's persistent ID XOR the host's user ID, as 16 hex
     * digits. Null if no iTunes library owns the device.
     */
    fun libraryId(prefs: ByteArray): String? {
        if (prefs.size < 0x1C || String(prefs, 0, 4, Charsets.US_ASCII) != "frpd") return null
        fun u64(at: Int) = java.nio.ByteBuffer.wrap(prefs, at, 8).order(java.nio.ByteOrder.LITTLE_ENDIAN).long
        val library = u64(0x0C)
        if (library == 0L) return null
        return "%016X".format(library xor u64(0x14))
    }
}

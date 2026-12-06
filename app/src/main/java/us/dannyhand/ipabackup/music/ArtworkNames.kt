package us.dannyhand.ipabackup.music

import java.security.MessageDigest

/**
 * Where iOS 6 keeps each cover: iTunes_Control/iTunes/Artwork/<folder>/<name>_<format>.<ext>, where for the
 * artwork_info cache_id (as text, e.g. "10164" or "-1058644199443743911-0") h = SHA-1(cache_id):
 *   folder = h[0] as two hex digits ("1a")
 *   name   = h[1..8], each byte in hex WITHOUT a leading zero (so names are 8 to 16 characters)
 * Worked out from a device's files and its database (every file in the sample matched).
 */
object ArtworkNames {
    data class Location(val folder: Int, val name: String)

    fun of(cacheId: String): Location {
        val h = MessageDigest.getInstance("SHA-1").digest(cacheId.toByteArray(Charsets.UTF_8))
        return Location(h[0].toInt() and 0xFF, (1..8).joinToString("") { Integer.toHexString(h[it].toInt() and 0xFF) })
    }

    /**
     * The library row a cache_id belongs to: the cache_id itself for plain numbers, or the leading number of
     * "<pid>-<n>" IDs (chapter and time-based art of an item). Used to tell whether anything still uses it.
     */
    fun owner(cacheId: String): String {
        val dash = cacheId.indexOf('-', 1)
        return if (dash > 0) cacheId.substring(0, dash) else cacheId
    }
}

package us.dannyhand.ipabackup.jailbreak

import java.io.ByteArrayInputStream
import java.io.InputStream
import java.util.zip.GZIPInputStream

/**
 * Reads the control fields (Package, Name, Version, Architecture, Depends, Conflicts…) of a Debian package.
 * A .deb is an "ar" archive holding debian-binary, control.tar.* and data.tar.*; only control.tar.gz and an
 * uncompressed control.tar are read (Cydia-era packages use gzip). Returns null if it isn't a readable .deb.
 */
object DebInfo {
    fun read(deb: ByteArray): Map<String, String>? {
        if (deb.size < 8 || String(deb, 0, 8, Charsets.US_ASCII) != "!<arch>\n") return null
        var off = 8
        while (off + 60 <= deb.size) {
            val name = String(deb, off, 16, Charsets.US_ASCII).trim().removeSuffix("/")
            val size = String(deb, off + 48, 10, Charsets.US_ASCII).trim().toIntOrNull() ?: return null
            val start = off + 60
            if (start + size > deb.size) return null
            if (name.startsWith("control.tar")) {
                val raw: InputStream = ByteArrayInputStream(deb, start, size)
                val tar = when {
                    name == "control.tar" -> raw
                    name == "control.tar.gz" -> GZIPInputStream(raw)
                    else -> return null
                }
                return tar.use { controlFrom(it.readBytes()) }
            }
            off = start + size + (size and 1) // members are 2-byte aligned
        }
        return null
    }

    /** Finds ./control in a tar and parses it. */
    private fun controlFrom(tar: ByteArray): Map<String, String>? {
        var off = 0
        while (off + 512 <= tar.size) {
            val name = String(tar, off, 100, Charsets.UTF_8).substringBefore('\u0000')
            if (name.isEmpty()) return null
            val size = String(tar, off + 124, 12, Charsets.US_ASCII).substringBefore('\u0000').trim().toLongOrNull(8)?.toInt() ?: return null
            if (name.removePrefix("./") == "control") return parse(String(tar, off + 512, size, Charsets.UTF_8))
            off += 512 + (size + 511) / 512 * 512
        }
        return null
    }

    fun parse(text: String): Map<String, String> {
        val f = LinkedHashMap<String, String>()
        var last: String? = null
        for (line in text.lines()) {
            if (line.startsWith(" ") || line.startsWith("\t")) { last?.let { f[it] = f[it] + "\n" + line.trim() }; continue }
            val c = line.indexOf(':')
            if (c <= 0) continue
            last = line.substring(0, c)
            val value = line.substring(c + 1).trim()
            // A field given twice (some packages repeat Pre-Depends) keeps both, as a list.
            f[last] = f[last]?.let { "$it, $value" } ?: value
        }
        return f
    }

    /** Package ids named in a Depends/Conflicts field ("a (>= 1), b | c" → a, b, c). */
    fun ids(field: String?): List<String> =
        field.orEmpty().split(',', '|').map { it.substringBefore('(').trim() }.filter { it.isNotEmpty() }
}

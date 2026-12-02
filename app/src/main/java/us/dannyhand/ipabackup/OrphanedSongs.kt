package us.dannyhand.ipabackup

import android.hardware.usb.UsbDevice
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import us.dannyhand.ipabackup.afc.AfcClient
import us.dannyhand.ipabackup.util.AudioInfo
import java.io.IOException

// Song files in iTunes_Control/Music that no library entry points to (left by a library restore, a failed sync,
// or an earlier way of adding songs). The Music app can't see or play them; they only take space.

internal class OrphanFile(val path: String, val size: Long)

/**
 * A library entry's file as a path from the media root, lowercased (the device's filesystem ignores case):
 * base "iTunes_Control/Music/F26" (or written in full, /var/mobile/Media/…) + location "JXWR.mp3".
 */
internal fun libraryFileKey(base: String, location: String): String {
    var b = "/" + base.trim().trim('/')
    for (root in listOf("/private/var/mobile/Media", "/var/mobile/Media")) if (b.startsWith(root, ignoreCase = true)) b = b.substring(root.length)
    return (b.trimEnd('/') + "/" + location.trim().trimStart('/')).lowercase()
}

internal fun mediaFileKey(path: String) = path.lowercase()

internal fun MainActivity.startOrphanedSongs(device: UsbDevice) {
    log("\nLooking for song files the music library doesn't list…")
    var orphans: List<OrphanFile>? = null
    var total = 0
    runOnDevice(device, after = { orphans?.let { o -> runOnUiThread { showOrphans(device, o, total) } } }) { mux, lockdown ->
        withService(mux, lockdown, AfcClient.SERVICE) { s ->
            val afc = AfcClient(s)
            val dbPath = "$LIB_DIR/MediaLibrary.sqlitedb"
            log("Reading the library database (${humanSize(runCatching { afc.stat(dbPath).size }.getOrDefault(0L))})…")
            val dbFile = copySqlite(afc, dbPath, "orphans") ?: throw IOException("Can't read MediaLibrary.sqlitedb (iOS 5 or later is needed)")
            val listed = HashSet<String>()
            var items = 0
            try {
                android.database.sqlite.SQLiteDatabase.openDatabase(dbFile.path, null,
                    android.database.sqlite.SQLiteDatabase.OPEN_READONLY or android.database.sqlite.SQLiteDatabase.NO_LOCALIZED_COLLATORS).use { db ->
                    db.rawQuery("SELECT COUNT(*) FROM item", null).use { c -> if (c.moveToFirst()) items = c.getInt(0) }
                    db.rawQuery("SELECT b.path, e.location FROM item_extra e JOIN item i USING (item_pid) " +
                        "JOIN base_location b USING (base_location_id) WHERE e.location IS NOT NULL AND e.location != ''", null).use { c ->
                        // The device's filesystem ignores case, so the comparison does too.
                        while (c.moveToNext()) listed += libraryFileKey(c.getString(0), c.getString(1))
                    }
                }
            } finally {
                dbFile.parentFile?.deleteRecursively()
            }
            // An empty or unreadable list would make every file look orphaned.
            if (listed.isEmpty() || items == 0) throw IOException("The library lists no song files; not checking (nothing deleted).")
            log("The library lists ${listed.size} files.")

            val root = "/iTunes_Control/Music"
            val folders = runCatching { afc.readDir(root) }.getOrDefault(emptyList()).sorted()
            val found = ArrayList<OrphanFile>()
            for ((i, f) in folders.withIndex()) {
                progress(i.toLong(), folders.size.toLong(), "Checking folders")
                val dir = "$root/$f"
                val e = runCatching { afc.stat(dir) }.getOrNull() ?: continue
                if (!e.isDir) continue
                for (name in runCatching { afc.readDir(dir) }.getOrDefault(emptyList())) {
                    if (name.startsWith(".")) continue
                    total++
                    val p = "$dir/$name"
                    if (mediaFileKey(p) !in listed) found += OrphanFile(p, runCatching { afc.stat(p).size }.getOrDefault(0L))
                }
            }
            log("$total files in ${folders.size} folders; ${found.size} not in the library (${humanSize(found.sumOf { it.size })}).")
            orphans = found
        }
    }
}

internal fun MainActivity.showOrphans(device: UsbDevice, orphans: List<OrphanFile>, total: Int) {
    if (orphans.isEmpty()) {
        MaterialAlertDialogBuilder(this).setTitle("Orphaned Songs").setMessage("Every one of the $total song files is in the music library.")
            .setPositiveButton("OK", null).show()
        return
    }
    val pad = (20 * resources.displayMetrics.density).toInt()
    val keep = MaterialCheckBox(this).apply { text = "Save copies to this phone first (Music/Orphaned Songs)"; isChecked = true }
    val body = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(pad, pad / 2, pad, 0)
        addView(TextView(this@showOrphans).apply {
            textSize = 14f
            text = "${orphans.size} of $total song files (${humanSize(orphans.sumOf { it.size })}) aren't in the music library, " +
                "so the Music app can't play them.\n\n" +
                orphans.take(8).joinToString("\n") { "• " + it.path.removePrefix("/iTunes_Control/Music/") + "  (" + humanSize(it.size) + ")" } +
                (if (orphans.size > 8) "\n• …and ${orphans.size - 8} more" else "") +
                (if (orphans.size * 2 > total) "\n\n⚠ That's more than half of them, which is unusual. If the library was just restored " +
                    "or synced, check Music first." else "")
        })
        addView(keep)
    }
    MaterialAlertDialogBuilder(this)
        .setTitle("Orphaned Songs")
        .setView(body)
        .setPositiveButton("Delete ${orphans.size}") { _, _ -> runDeleteOrphans(device, orphans, keep.isChecked) }
        .setNegativeButton("Cancel", null)
        .show()
}

internal fun MainActivity.runDeleteOrphans(device: UsbDevice, orphans: List<OrphanFile>, saveFirst: Boolean) {
    log("\n" + (if (saveFirst) "Saving and deleting" else "Deleting") + " ${orphans.size} orphaned song file(s)…")
    runOnDevice(device) { mux, lockdown ->
        withService(mux, lockdown, AfcClient.SERVICE) { s ->
            val afc = AfcClient(s)
            val folder = "$MUSIC_SUBFOLDER/Orphaned Songs-${fileStamp()}"
            var deleted = 0
            var freed = 0L
            for ((i, o) in orphans.withIndex()) {
                progress(i.toLong(), orphans.size.toLong(), if (saveFirst) "Saving and deleting" else "Deleting")
                val name = o.path.substringAfterLast('/')
                if (saveFirst) {
                    // Named from its tags where it has them: "Artist - Title (MZYV).mp3".
                    val tmp = java.io.File.createTempFile("orphan", "." + name.substringAfterLast('.', "mp3"), cacheDir)
                    try {
                        java.io.FileOutputStream(tmp).use { afc.copyFile(o.path, it) }
                        val info = runCatching { AudioInfo.read(tmp) }.getOrNull()
                        val label = listOfNotNull(info?.artist, info?.title).joinToString(" - ").ifEmpty { null }
                        val saveName = IpaSaver.clean(if (label != null) "$label (${name.substringBeforeLast('.')})" else name.substringBeforeLast('.')) +
                            "." + name.substringAfterLast('.', "mp3")
                        val t = IpaSaver(this).create(saveName, folder)
                        try {
                            tmp.inputStream().use { it.copyTo(t.stream) }
                            t.commit()
                        } catch (e: Exception) { t.discard(); throw e }
                    } finally {
                        tmp.delete()
                    }
                }
                afc.remove(o.path)
                deleted++
                freed += o.size
                log("  ✓ ${o.path.removePrefix("/iTunes_Control/Music/")}")
            }
            log("Deleted $deleted file(s), freeing ${humanSize(freed)} ✓" + if (saveFirst) " Copies: Download/${IpaSaver.FOLDER}/$folder" else "")
        }
    }
}

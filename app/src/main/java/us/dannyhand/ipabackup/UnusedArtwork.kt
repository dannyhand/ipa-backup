package us.dannyhand.ipabackup

import android.hardware.usb.UsbDevice
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import us.dannyhand.ipabackup.afc.AfcClient
import us.dannyhand.ipabackup.afc.AfcZipper
import us.dannyhand.ipabackup.music.ArtworkNames

// Album Art › Find unused artwork: cover files on the device that nothing uses, to back up and delete.
// Each artwork_info cache_id has its files at a name derived from it (ArtworkNames), so every file can be
// matched to its row. Two kinds come up:
//   • not listed: no artwork_info row at all (left behind when a cover was replaced or a song removed)
//   • unused: listed, but no song, album, album artist or composer points at it any more
// Only the files go; the database is never written (rows of "unused" covers stay, pointing at nothing).

internal class UnusedCover(val folder: String, val base: String, val files: List<Pair<String, Long>>) {
    val size get() = files.sumOf { it.second }
}

internal fun MainActivity.startUnusedArtwork(device: UsbDevice) {
    log("\nLooking for unused artwork…")
    var notListed = emptyList<UnusedCover>()
    var unused = emptyList<UnusedCover>()
    var totalCovers = 0
    var ok = false
    runOnDevice(device, after = { if (ok) runOnUiThread { showUnusedArtwork(device, notListed, unused, totalCovers) } }) { mux, lockdown ->
        withService(mux, lockdown, AfcClient.SERVICE) { s ->
            val afc = AfcClient(s)
            val dbFile = libraryCopy(afc, "unusedart") ?: run { log("No music library found on the device."); return@withService }
            val listed = HashMap<Pair<Int, String>, String>() // (folder byte, name) → cache_id
            val used = HashSet<String>()
            var elsewhere: Map<String, String> = emptyMap() // number → first "table.column" holding it
            var songRefsRead = false // whether the songs' own cover references (item_extra) could be read
            // Diagnostics: where each referenced number comes from, and how artwork_info stores each entry.
            val sources = HashMap<String, String>() // number → "song" / "album" / "album artist" / "composer" / "item pid"
            val songNames = HashMap<String, String>() // song cover number → "Artist - Album - Title"
            val storage = HashMap<String, String>() // cache_id → "format:length@offset, …"
            try {
                android.database.sqlite.SQLiteDatabase.openDatabase(dbFile.path, null, // our private copy
                    android.database.sqlite.SQLiteDatabase.OPEN_READWRITE or android.database.sqlite.SQLiteDatabase.NO_LOCALIZED_COLLATORS).use { db ->
                    db.rawQuery("SELECT DISTINCT cache_id FROM artwork_info", null).use { c ->
                        while (c.moveToNext()) {
                            val id = c.getString(0) ?: continue
                            val loc = ArtworkNames.of(id)
                            listed[loc.folder to loc.name] = id
                        }
                    }
                    for ((t, label) in listOf("item_extra" to "song", "album" to "album", "album_artist" to "album artist", "composer" to "composer")) runCatching {
                        db.rawQuery("SELECT DISTINCT artwork_cache_id FROM $t WHERE artwork_cache_id <> 0", null).use { c ->
                            while (c.moveToNext()) { val v = c.getLong(0).toString(); used += v; sources.putIfAbsent(v, label) }
                        }
                        if (t == "item_extra") songRefsRead = true
                    }
                    db.rawQuery("SELECT item_pid FROM item", null).use { c ->
                        while (c.moveToNext()) { val v = c.getLong(0).toString(); used += v; sources.putIfAbsent(v, "item pid") }
                    }
                    runCatching {
                        db.rawQuery("SELECT e.artwork_cache_id, e.title, a.album, ar.item_artist FROM item_extra e JOIN item i USING (item_pid) " +
                            "LEFT JOIN album a ON a.album_pid = i.album_pid LEFT JOIN item_artist ar ON ar.item_artist_pid = i.item_artist_pid " +
                            "WHERE e.artwork_cache_id <> 0", null).use { c ->
                            while (c.moveToNext()) songNames.putIfAbsent(c.getLong(0).toString(),
                                listOf(c.getString(3), c.getString(2), c.getString(1)).filter { !it.isNullOrBlank() }.joinToString(" - "))
                        }
                    }
                    runCatching {
                        db.rawQuery("SELECT cache_id, format_id, length, offset FROM artwork_info", null).use { c ->
                            while (c.moveToNext()) {
                                val id = c.getString(0) ?: continue
                                val part = "${c.getLong(1)}:${c.getLong(2)}@${c.getLong(3)}"
                                storage[id] = storage[id]?.let { "$it, $part" } ?: part
                            }
                        }
                    }
                    // Anything else in the database that holds a cover's number (albums, playlists, chapters…):
                    // a cover only counts as unused when its number turns up nowhere else at all.
                    elsewhere = numbersElsewhere(db)
                }
            } finally {
                dbFile.parentFile?.deleteRecursively()
            }
            if (listed.isEmpty()) { log("The library lists no artwork, so nothing can be checked against it. Stopping."); return@withService }
            // Without the songs' own cover references, "unused" can't be judged: only look for files that aren't listed.
            val judgeUnused = songRefsRead
            if (!songRefsRead) log("Couldn't read which covers the songs use; only checking for files the library doesn't list.")

            val folders = runCatching { afc.readDir(LIB_ART_DIR) }.getOrDefault(emptyList()).sorted()
            val onDisk = HashSet<Pair<Int, String>>()
            val keptBy = HashMap<String, Int>() // covers kept only because some other table mentions their number
            val a = ArrayList<UnusedCover>()
            val b = ArrayList<UnusedCover>()
            for ((i, folder) in folders.withIndex()) {
                progress(i.toLong(), folders.size.toLong(), "Checking folders")
                val byte = folder.toIntOrNull(16)?.takeIf { it in 0..255 } ?: continue
                val dir = "$LIB_ART_DIR/$folder"
                val names = runCatching { afc.readDir(dir) }.getOrDefault(emptyList())
                for ((base, files) in names.filter { '_' in it && !it.endsWith(us.dannyhand.ipabackup.afc.AfcSafeRestore.BACKUP_SUFFIX) }.groupBy { it.substringBefore('_') }) {
                    totalCovers++
                    onDisk += byte to base
                    val id = listed[byte to base]
                    val kind = when {
                        id == null -> a
                        judgeUnused && ArtworkNames.owner(id) !in used -> {
                            val where = elsewhere[ArtworkNames.owner(id)] ?: elsewhere[id]
                            if (where != null) { keptBy.merge(where, 1, Int::plus); continue }
                            b
                        }
                        else -> continue
                    }
                    val sized = files.map { f -> "$dir/$f" to (runCatching { afc.stat("$dir/$f").size }.getOrDefault(0L)) }
                    kind += UnusedCover(folder, base, sized)
                }
            }
            // The check that matters after a delete: covers the library still uses must still have their files.
            if (judgeUnused) {
                // What shows in Music: songs still on the iPod whose cover has no file. (Entries of deleted songs,
                // which only linger in play-count, chapter and lyrics tables, have no files by design.)
                val missing = listed.entries.filter { (loc, id) -> loc !in onDisk && sources[ArtworkNames.owner(id)].let { it == "song" || it == "item pid" } }
                log("Songs on the iPod whose cover file is missing: ${missing.size}" + if (missing.isEmpty()) " ✓" else "")
                val other = listed.entries.count { (loc, id) -> loc !in onDisk && sources[ArtworkNames.owner(id)].let { it != "song" && it != "item pid" } }
                if (other > 0) log("  ($other other entries have no files either: album and composer entries, and covers of songs no longer on the iPod. Normal.)")
                // A report to check by eye, only when a song is missing its cover file (the case worth looking into).
                if (missing.isNotEmpty()) runCatching {
                    val sb = StringBuilder("Artwork diagnostics, ${fileStamp()} (${lockdown.deviceName})\n")
                    sb.append("Covers on the iPod: $totalCovers; listed in artwork_info: ${listed.size}; referenced numbers: ${used.size}\n")
                    sb.append("artwork_info storage as format:length@offset\n\n")
                    sb.append("In use, but no file under the expected name (first 40):\n")
                    for ((loc, id) in missing.take(40)) sb.append("  cache_id $id (${sources[ArtworkNames.owner(id)] ?: elsewhere[ArtworkNames.owner(id)] ?: "?"})" +
                        " ${songNames[id] ?: ""} — expected ${"%02x".format(loc.first)}/${loc.second}_* — ${storage[id] ?: "?"}\n")
                    sb.append("\nOn the iPod, listed, but nothing found using them (first 40):\n")
                    for (cv in b.take(40)) {
                        val id = listed[cv.folder.toInt(16) to cv.base] ?: "?"
                        sb.append("  cache_id $id — ${cv.folder}/${cv.base} (${cv.files.size} files, ${humanSize(cv.size)}) — ${storage[id] ?: "?"}\n")
                    }
                    val t = IpaSaver(this).create(IpaSaver.clean("Artwork Diagnostics (${lockdown.deviceName})-${fileStamp()}") + ".txt", LISTS_SUBFOLDER)
                    try { t.stream.write(sb.toString().toByteArray()); t.commit(); log("Details saved: ${t.location}") }
                    catch (e: Exception) { t.discard(); throw e }
                }.onFailure { log("(couldn't save the details: ${it.message})") }
            }
            if (keptBy.isNotEmpty()) log("Kept as in use (their numbers appear elsewhere in the library): " +
                keptBy.entries.sortedByDescending { it.value }.joinToString { "${it.value} in ${it.key}" })
            notListed = a
            unused = b
            log("$totalCovers covers in ${folders.size} folders: ${a.size} not listed in the library (${humanSize(a.sumOf { it.size })}), " +
                "${b.size} listed but unused (${humanSize(b.sumOf { it.size })}).")
            ok = true
        }
    }
}

private fun MainActivity.showUnusedArtwork(device: UsbDevice, notListed: List<UnusedCover>, unused: List<UnusedCover>, total: Int) {
    if (notListed.isEmpty() && unused.isEmpty()) {
        MaterialAlertDialogBuilder(this).setTitle("Unused Artwork").setMessage("All $total covers are in use.")
            .setPositiveButton("OK", null).show()
        return
    }
    val pad = (20 * resources.displayMetrics.density).toInt()
    fun files(list: List<UnusedCover>) = list.sumOf { it.files.size }
    val boxA = MaterialCheckBox(this).apply {
        text = "Not listed in the music library: ${notListed.size} covers, ${files(notListed)} files (${humanSize(notListed.sumOf { it.size })})"
        isChecked = notListed.isNotEmpty(); isEnabled = notListed.isNotEmpty()
    }
    val boxB = MaterialCheckBox(this).apply {
        text = "Listed, but no song or album uses them: ${unused.size} covers, ${files(unused)} files (${humanSize(unused.sumOf { it.size })})"
        isChecked = false; isEnabled = unused.isNotEmpty()
    }
    val keep = MaterialCheckBox(this).apply { text = "Back up to this phone first (Music Library Backups)"; isChecked = true }
    val warn = (notListed.size + unused.size) * 2 > total
    val body = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(pad, pad / 2, pad, 0)
        addView(TextView(this@showUnusedArtwork).apply {
            textSize = 14f
            text = "Of $total covers on the iPod, these aren't shown with any song. \"Not listed\" files are leftovers the " +
                "library doesn't know about. \"Listed\" ones still have a library entry that nothing on the iPod uses, usually " +
                "covers of songs that were deleted or replaced; iOS leaves those behind. Deleting the files leaves the entry " +
                "pointing at nothing, the same as for the deleted songs' other covers. The log line \"Songs on the iPod whose " +
                "cover file is missing\" should read 0 before and after." +
                (if (warn) "\n\n⚠ That's more than half of them, which is unusual. If the library was just restored or synced, " +
                    "check Music first." else "")
        })
        addView(boxA)
        addView(boxB)
        addView(keep)
    }
    fun chosen() = (if (boxA.isChecked) notListed else emptyList()) + (if (boxB.isChecked) unused else emptyList())
    val dialog = MaterialAlertDialogBuilder(this)
        .setTitle("Unused Artwork")
        .setView(android.widget.ScrollView(this).apply { addView(body) })
        .setPositiveButton("Delete", null)
        .setNeutralButton("Back up only", null)
        .setNegativeButton("Cancel", null)
        .create()
    dialog.setOnShowListener {
        dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener {
            val c = chosen()
            if (c.isEmpty()) return@setOnClickListener
            dialog.dismiss()
            runUnusedArtwork(device, c, backup = keep.isChecked, delete = true)
        }
        dialog.getButton(android.content.DialogInterface.BUTTON_NEUTRAL).setOnClickListener {
            val c = chosen()
            if (c.isEmpty()) return@setOnClickListener
            dialog.dismiss()
            runUnusedArtwork(device, c, backup = true, delete = false)
        }
    }
    dialog.show()
}

private fun MainActivity.runUnusedArtwork(device: UsbDevice, covers: List<UnusedCover>, backup: Boolean, delete: Boolean) {
    val files = covers.flatMap { it.files }
    log("\n" + listOfNotNull(if (backup) "Backing up" else null, if (delete) "deleting" else null).joinToString(" and ")
        .replaceFirstChar { it.uppercase() } + " ${covers.size} unused cover(s) (${files.size} files, ${humanSize(files.sumOf { it.second })})…")
    runOnDevice(device) { mux, lockdown ->
        withService(mux, lockdown, AfcClient.SERVICE) { s ->
            val afc = AfcClient(s)
            if (backup) {
                // Same layout as an artwork backup, so Album Art › Restore artwork only can put them back.
                val stamp = fileStamp()
                val t = IpaSaver(this).create(IpaSaver.clean("Unused Artwork (${lockdown.deviceName})-$stamp") + ".zip", MUSICLIB_SUBFOLDER)
                try {
                    val zos = java.util.zip.ZipOutputStream(java.io.BufferedOutputStream(t.stream, 1 shl 16))
                    zos.setLevel(java.util.zip.Deflater.BEST_SPEED)
                    val z = AfcZipper(afc, zos)
                    z.addStoredBytes(("Unused album artwork saved by IPA Backup on $stamp from ${lockdown.deviceName}.\n" +
                        "Put it back with Library › Album Art › Restore artwork only.\n").toByteArray(), "README.txt")
                    for ((i, f) in files.withIndex()) {
                        progress(i.toLong(), files.size.toLong(), "Backing up")
                        z.addFileIfExists(f.first, f.first.trimStart('/'))
                    }
                    zos.finish(); zos.flush()
                    t.commit()
                    log("Saved ${t.location} (${z.files} files, ${humanSize(z.bytes)}) ✓")
                } catch (e: Exception) {
                    t.discard()
                    throw e
                }
            }
            if (delete) {
                var deleted = 0
                var freed = 0L
                for ((i, f) in files.withIndex()) {
                    progress(i.toLong(), files.size.toLong(), "Deleting")
                    if (runCatching { afc.remove(f.first) }.isSuccess) { deleted++; freed += f.second }
                }
                log("Deleted $deleted of ${files.size} file(s), freeing ${humanSize(freed)} ✓")
            }
        }
    }
}

/**
 * Every ID stored in the library outside the artwork tables (columns named like pid, *_id, artwork, cache, token),
 * with the first table.column it was seen in. Short all-digit text counts too (some IDs are stored as text).
 */
private fun numbersElsewhere(db: android.database.sqlite.SQLiteDatabase): Map<String, String> {
    val out = HashMap<String, String>()
    val skip = setOf("artwork_info", "artwork_conversion", "artwork_free_list", "entity_revision")
    val tables = db.rawQuery("SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%'", null).use { c ->
        generateSequence { if (c.moveToNext()) c.getString(0) else null }.toList()
    }.filter { it !in skip && !it.startsWith("item_search") }
    val number = Regex("-?\\d{1,20}")
    val idColumn = Regex("(?i)(pid|artwork|cache|token|_id$|^id$)")
    for (t in tables) {
        val cols = runCatching {
            db.rawQuery("PRAGMA table_info(\"$t\")", null).use { c -> generateSequence { if (c.moveToNext()) c.getString(1) else null }.toList() }
        }.getOrDefault(emptyList())
        // Only columns that hold IDs: plain numbers (years, track numbers, counts) would match small cover numbers by chance.
        for (col in cols.filter { idColumn.containsMatchIn(it) }) runCatching {
            db.rawQuery("SELECT DISTINCT \"$col\" FROM \"$t\" WHERE typeof(\"$col\") IN ('integer', 'text')", null).use { c ->
                while (c.moveToNext()) {
                    val v = c.getString(0) ?: continue
                    if (v.length <= 21 && number.matches(v) && v != "0") out.putIfAbsent(v, "$t.$col")
                }
            }
        }
    }
    return out
}

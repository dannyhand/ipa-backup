package us.dannyhand.ipabackup
import android.app.Activity
import androidx.appcompat.app.AlertDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.checkbox.MaterialCheckBox
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Typeface
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Bundle
import android.util.TypedValue
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.ArrayAdapter
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import us.dannyhand.ipabackup.afc.AfcClient
import us.dannyhand.ipabackup.afc.AfcException
import us.dannyhand.ipabackup.certs.McInstall
import us.dannyhand.ipabackup.device.DeviceReport
import us.dannyhand.ipabackup.device.HomeScreen
import us.dannyhand.ipabackup.diag.DiagnosticsRelay
import us.dannyhand.ipabackup.jailbreak.Dpkg
import us.dannyhand.ipabackup.util.CpBitmap
import us.dannyhand.ipabackup.util.CgbiPng
import us.dannyhand.ipabackup.certs.FileServer
import us.dannyhand.ipabackup.media.BookImport
import us.dannyhand.ipabackup.springboard.NotificationProxy
import us.dannyhand.ipabackup.afc.unzipInto
import us.dannyhand.ipabackup.afc.AfcSafeRestore
import us.dannyhand.ipabackup.certs.RootProfile
import us.dannyhand.ipabackup.afc.AfcZipper
import us.dannyhand.ipabackup.afc.CancelledException
import us.dannyhand.ipabackup.afc.TreeSize
import us.dannyhand.ipabackup.afc.measureTree
import us.dannyhand.ipabackup.housearrest.HouseArrest
import us.dannyhand.ipabackup.instproxy.InstallationProxy
import us.dannyhand.ipabackup.lockdown.LockdownClient
import us.dannyhand.ipabackup.lockdown.LockdownException
import us.dannyhand.ipabackup.mux.MuxStream
import us.dannyhand.ipabackup.mux.UsbMux
import us.dannyhand.ipabackup.pairing.PairRecord
import us.dannyhand.ipabackup.pairing.PairRecordStore
import us.dannyhand.ipabackup.springboard.SpringBoardServices
import us.dannyhand.ipabackup.music.AndroidSqlDb
import us.dannyhand.ipabackup.music.ITunesDb
import us.dannyhand.ipabackup.music.ItlpLibrary
import us.dannyhand.ipabackup.music.MusicLibrary
import us.dannyhand.ipabackup.music.LibrarySample
import us.dannyhand.ipabackup.music.Playlist
import us.dannyhand.ipabackup.music.Playlists
import us.dannyhand.ipabackup.util.AudioTagger
import us.dannyhand.ipabackup.util.ExifThumb
import us.dannyhand.ipabackup.util.IpaInfo
import us.dannyhand.ipabackup.afc.unzipInto
import us.dannyhand.ipabackup.photos.CameraRoll
import us.dannyhand.ipabackup.media.BooksLibrary
import us.dannyhand.ipabackup.media.VoiceMemos
import us.dannyhand.ipabackup.personal.AddressBook
import us.dannyhand.ipabackup.personal.CalendarDb
import us.dannyhand.ipabackup.personal.ContactNames
import us.dannyhand.ipabackup.personal.Ics
import us.dannyhand.ipabackup.personal.MessagesDb
import us.dannyhand.ipabackup.personal.MessagesHtml
import us.dannyhand.ipabackup.personal.BookmarksHtml
import us.dannyhand.ipabackup.personal.NotesDb
import us.dannyhand.ipabackup.personal.NotesExport
import us.dannyhand.ipabackup.personal.SafariBookmarks
import us.dannyhand.ipabackup.personal.VCard
import us.dannyhand.ipabackup.personal.SafariHistory
import us.dannyhand.ipabackup.personal.CallHistory
import us.dannyhand.ipabackup.personal.CallHistoryHtml
import us.dannyhand.ipabackup.plist.Plist
import us.dannyhand.ipabackup.usb.AppleUsbTransport
import us.dannyhand.ipabackup.ui.Feature
import us.dannyhand.ipabackup.ui.IpaBackupTheme
import us.dannyhand.ipabackup.ui.MainScreen
import us.dannyhand.ipabackup.ui.UiState
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.Contacts
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.InstallMobile
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Podcasts
import java.io.IOException
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import us.dannyhand.ipabackup.MainActivity.DeviceSession
import us.dannyhand.ipabackup.MainActivity.StopMode
import us.dannyhand.ipabackup.MainActivity.StopNowException
import us.dannyhand.ipabackup.MainActivity.BrowserItem
import us.dannyhand.ipabackup.MainActivity.BrowserCmd
import us.dannyhand.ipabackup.MainActivity.BrowserEntry
import us.dannyhand.ipabackup.MainActivity.MusicCmd
import us.dannyhand.ipabackup.MainActivity.PhotoCmd
import us.dannyhand.ipabackup.MainActivity.SquareFrame
import us.dannyhand.ipabackup.MainActivity.Pick
import us.dannyhand.ipabackup.MainActivity.PickCmd
import us.dannyhand.ipabackup.MainActivity.RestoreItem
import us.dannyhand.ipabackup.MainActivity.NewBook
import us.dannyhand.ipabackup.MainActivity.Leftover

// Album artwork on iOS 6: back up or restore just the artwork, and shrink oversized covers.
//
// Layout (iTunes_Control/iTunes/Artwork): 256 two-character folders, each file "<id>_<format>.<ext>":
//   _268500717.jpg  the original cover as synced (mostly 500–600 px, up to ~500 KB)
//   _24510838.jpg   a 176×176 thumbnail (~6–23 KB)
//   _286261520.blob pre-rendered pixels (~30 KB, not a JPEG)
// MediaLibrary.sqlitedb's artwork_info records each file's byte length. The file names are a hash that
// can't be mapped back to those rows, so compressing can't update the lengths; whether iOS minds is
// what the compress test checks.

/** Covers over this many bytes are recompressed (75 KB). */
internal const val ARTWORK_MAX_BYTES = 75 * 1024
internal const val ARTWORK_ORIGINAL_SUFFIX = "_268500717.jpg"

internal fun MainActivity.showArtworkMenu(device: UsbDevice, artSize: Long?) {
    val actions = listOf(
        "Add or replace covers…" to { startCovers(device) },
        "Find unused artwork…" to { startUnusedArtwork(device) },
        "Back up artwork only" + (artSize?.let { " (${humanSize(it)})" } ?: "") to { runArtworkBackup(device) },
        "Restore artwork only…" to { pendingArtworkOnly = true; pendingLibDevice = device; pickLibZip.launch(arrayOf("application/zip", "*/*")) },
        "Compress covers over ${ARTWORK_MAX_BYTES / 1024} KB" to { confirmArtworkCompress(device, limit = null) },
    )
    MaterialAlertDialogBuilder(this)
        .setTitle("Album Art")
        .setItems(actions.map { it.first }.toTypedArray()) { _, which -> actions[which].second() }
        .setNegativeButton("Back", null)
        .show()
}

/** Zips both artwork folders (no library database) to the phone. Returns where it was saved. */
internal fun MainActivity.zipArtwork(afc: AfcClient, owner: String, label: String): String {
    val stamp = fileStamp()
    val t = IpaSaver(this).create(IpaSaver.clean("Artwork$label ($owner)-$stamp") + ".zip", MUSICLIB_SUBFOLDER)
    try {
        val zos = java.util.zip.ZipOutputStream(java.io.BufferedOutputStream(t.stream, 1 shl 16))
        // Cover images are already JPEG-compressed, so heavy deflating would only cost time.
        zos.setLevel(java.util.zip.Deflater.BEST_SPEED)
        val z = AfcZipper(afc, zos)
        z.addStoredBytes(("Album artwork backup made by IPA Backup on $stamp from $owner (no library database).\n" +
            "Restore it with Library › Album Art › Restore artwork only.\n").toByteArray(), "README.txt")
        addArtworkTrees(afc, z)
        zos.finish()
        zos.flush()
        t.commit()
        log("Saved ${t.location} (${z.files} files, ${humanSize(z.bytes)}) ✓")
        return t.location
    } catch (e: Exception) {
        t.discard()
        throw e
    }
}

internal fun MainActivity.runArtworkBackup(device: UsbDevice) {
    log("\nBacking up the artwork…")
    runOnDevice(device) { mux, lockdown ->
        withService(mux, lockdown, AfcClient.SERVICE) { s -> zipArtwork(AfcClient(s), lockdown.deviceName, "") }
    }
}

internal fun MainActivity.confirmArtworkRestore(device: UsbDevice, uri: android.net.Uri) {
    val names = runCatching {
        contentResolver.openInputStream(uri)!!.use { java.util.zip.ZipInputStream(it).use { z ->
            generateSequence { z.nextEntry }.filter { !it.isDirectory }.map { it.name }.toList()
        } }
    }.getOrDefault(emptyList())
    val art = names.filter(::isArtworkEntry).filter { !it.endsWith(AfcSafeRestore.BACKUP_SUFFIX) }
    if (art.isEmpty()) { log("That zip has no artwork in it (pick an Artwork backup, or a Music Library backup made with artwork)."); return }
    val pad = (20 * resources.displayMetrics.density).toInt()
    val backup = MaterialCheckBox(this).apply { text = "Back up the current artwork to this phone first"; isChecked = true }
    val body = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(pad, pad / 2, pad, 0)
        addView(TextView(this@confirmArtworkRestore).apply {
            textSize = 14f
            text = "Puts back ${art.size} artwork files from this backup. The library database isn't changed." +
                (if (names.any { isLibraryDbEntry(it) }) "\n\n(This is a full library backup; only its artwork is used.)" else "") +
                "\n\nClose the Music app first; the device restarts afterwards."
        })
        addView(backup)
    }
    MaterialAlertDialogBuilder(this)
        .setTitle("Restore artwork?")
        .setView(body)
        .setPositiveButton("Restore") { _, _ -> runArtworkRestore(device, uri, art.size.toLong(), backup.isChecked) }
        .setNegativeButton("Cancel", null)
        .show()
}

private fun isLibraryDbEntry(name: String) = name.startsWith(LIB_DIR.trimStart('/') + "/") && !isArtworkEntry(name)

internal fun MainActivity.runArtworkRestore(device: UsbDevice, uri: android.net.Uri, total: Long, backupFirst: Boolean = true) {
    log("\nRestoring artwork…")
    runOnDevice(device) { mux, lockdown ->
        var ok = false
        withService(mux, lockdown, AfcClient.SERVICE) { s ->
            val afc = AfcClient(s)
            if (backupFirst) {
                log("Backing up the current artwork first…")
                zipArtwork(afc, lockdown.deviceName, " (before artwork restore)")
            } else log("Skipping the backup of the current artwork (unticked).")
            log("Copying the artwork to the device under temporary names…")
            var copied = 0L
            val r = contentResolver.openInputStream(uri)!!.use {
                AfcSafeRestore.restore(afc, it, allowedTop = setOf("iTunes_Control"),
                    include = { n -> isArtworkEntry(n) && !n.endsWith(AfcSafeRestore.BACKUP_SUFFIX) },
                    onFile = { progress(++copied, total, "Copying") },
                    onSwap = { d, n -> if (n > 50) progress(d.toLong(), n.toLong(), "Swapping in") })
            }
            val old = artworkBackupCopies(afc)
            for ((i, p) in old.withIndex()) {
                runCatching { afc.remove(p) }
                if (old.size > 50) progress(i + 1L, old.size.toLong(), "Removing old copies")
            }
            log("Restored ${r.files} artwork files ✓ (${r.replaced} replaced" + (if (backupFirst) "; the previous ones are in the \"before artwork restore\" backup on this phone" else "") + ")")
            ok = true
        }
        if (ok) restartForMusic(mux, lockdown)
    }
}

internal fun MainActivity.restartForMusic(mux: UsbMux, lockdown: DeviceSession) {
    runCatching { withService(mux, lockdown, DiagnosticsRelay.SERVICE) { DiagnosticsRelay(it).restart() } }
        .onSuccess { log("Restarting the device so the Music app reloads.") }
        .onFailure { log("Couldn't restart (${it.message}); restart the device yourself before opening Music.") }
}

/** Adds both artwork folders to [z], one cover folder at a time so the progress bar moves. Skips swap leftovers. */
internal fun MainActivity.addArtworkTrees(afc: AfcClient, z: AfcZipper) {
    val before = z.exclude
    z.exclude = { before(it) || it.endsWith(AfcSafeRestore.BACKUP_SUFFIX) || it.endsWith(AfcSafeRestore.NEW_SUFFIX) }
    if (runCatching { afc.stat(ART_DIR) }.isSuccess) z.addTree(ART_DIR, ART_DIR.trimStart('/') + "/")
    val subs = runCatching { afc.readDir(LIB_ART_DIR) }.getOrDefault(emptyList()).sorted()
    val prefix = LIB_ART_DIR.trimStart('/') + "/"
    for ((i, sub) in subs.withIndex()) {
        progress(i.toLong(), subs.size.toLong(), "Artwork")
        z.addTree(LIB_ART_DIR, prefix) { it == sub }
    }
    z.exclude = before
}

// ---------------------------------------------------------------- compress

internal fun MainActivity.confirmArtworkCompress(device: UsbDevice, limit: Int?) {
    val test = limit != null
    MaterialAlertDialogBuilder(this)
        .setTitle(if (test) "Compress test" else "Compress artwork")
        .setMessage((if (test) "Shrinks only the $limit largest album covers to ${ARTWORK_MAX_BYTES / 1024} KB or less, to check the Music app still shows them. " +
                "A copy of each cover (before and after) is saved to this phone so you can tell which albums they are."
            else "Shrinks every album cover over ${ARTWORK_MAX_BYTES / 1024} KB to ${ARTWORK_MAX_BYTES / 1024} KB or less. Smaller ones and the thumbnails are left alone.") +
            "\n\nBack up the artwork first? (Recommended: it's the only way to get the original covers back.)\n\nClose the Music app first; the device restarts afterwards.")
        .setPositiveButton("Back up, then compress") { _, _ -> runArtworkCompress(device, limit, backupFirst = true) }
        .setNeutralButton("Compress without backup") { _, _ -> runArtworkCompress(device, limit, backupFirst = false) }
        .setNegativeButton("Cancel", null)
        .show()
}

/**
 * Recompresses [bytes] (a JPEG) to at most [max] bytes: same size in pixels at falling JPEG quality,
 * and only if quality 40 isn't enough, scaled down in 15% steps. Null if it can't be decoded.
 */
/** Covers are never scaled below this many pixels on their shorter side (smaller ones keep their size). */
internal const val ARTWORK_MIN_SIDE = 600

/**
 * Re-encodes a cover to at most [max] bytes: lower JPEG quality first, then smaller in steps, but never below
 * [ARTWORK_MIN_SIDE] px on the shorter side (a cover already under that is never scaled at all). The whole image
 * is kept (scaled, never cropped). If [max] can't be reached at that size, returns the smallest version made
 * there, as long as it's smaller than the original; null if nothing smaller came out (the cover is left alone).
 */
internal fun shrinkJpeg(bytes: ByteArray, max: Int): ByteArray? {
    var bmp = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
    var best: ByteArray? = null
    try {
        while (true) {
            for (q in intArrayOf(90, 85, 80, 75, 70, 65, 60, 55, 50, 45, 40)) {
                val out = java.io.ByteArrayOutputStream()
                bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, q, out)
                if (out.size() <= max) return out.toByteArray()
                if (best == null || out.size() < best.size) best = out.toByteArray()
            }
            val side = minOf(bmp.width, bmp.height)
            if (side <= ARTWORK_MIN_SIDE) break
            // 85% each step, stopping exactly at the minimum instead of going under it.
            val scale = maxOf(0.85, ARTWORK_MIN_SIDE.toDouble() / side)
            val smaller = android.graphics.Bitmap.createScaledBitmap(bmp,
                maxOf(1, Math.round(bmp.width * scale).toInt()), maxOf(1, Math.round(bmp.height * scale).toInt()), true)
            bmp.recycle()
            bmp = smaller
        }
    } finally {
        bmp.recycle()
    }
    return best?.takeIf { it.size < bytes.size }
}

internal fun MainActivity.runArtworkCompress(device: UsbDevice, limit: Int?, backupFirst: Boolean) {
    log("\n" + (if (limit != null) "Compress test: the $limit largest covers…" else "Compressing album covers over ${ARTWORK_MAX_BYTES / 1024} KB…"))
    runOnDevice(device) { mux, lockdown ->
        var changed = 0
        withService(mux, lockdown, AfcClient.SERVICE) { s ->
            val afc = AfcClient(s)
            if (backupFirst) { log("Backing up the artwork first…"); zipArtwork(afc, lockdown.deviceName, " (before compress)") }
            // Which song or album each cover belongs to, so the list of changed covers names them.
            val owners = runCatching { coverOwners(afc) }.onFailure { log("(couldn't read the library to name the covers: ${it.message})") }
                .getOrDefault(emptyMap())
            val report = ArrayList<String>()
            fun dims(b: ByteArray): String {
                val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                android.graphics.BitmapFactory.decodeByteArray(b, 0, b.size, o)
                return "${o.outWidth}×${o.outHeight}"
            }
            fun ownerOf(path: String): String {
                val folder = path.substringBeforeLast('/').substringAfterLast('/').toIntOrNull(16) ?: -1
                val base = path.substringAfterLast('/').substringBefore('_')
                return owners[folder to base] ?: path.substringAfterLast('/')
            }
            log("Finding large covers…")
            val big = ArrayList<Pair<String, Long>>()
            var seen = 0
            val subs = runCatching { afc.readDir(LIB_ART_DIR) }.getOrDefault(emptyList())
            for ((si, sub) in subs.withIndex()) {
                progress(si.toLong(), subs.size.toLong(), "Finding large covers")
                val dir = "$LIB_ART_DIR/$sub"
                for (n in runCatching { afc.readDir(dir) }.getOrDefault(emptyList())) {
                    if (!n.endsWith(ARTWORK_ORIGINAL_SUFFIX)) continue
                    val size = runCatching { afc.stat("$dir/$n").size }.getOrDefault(0L)
                    seen++
                    if (size > ARTWORK_MAX_BYTES) big += "$dir/$n" to size
                }
            }
            big.sortByDescending { it.second }
            val todo = if (limit != null) big.take(limit) else big
            log("$seen covers; ${big.size} over ${ARTWORK_MAX_BYTES / 1024} KB (${humanSize(big.sumOf { it.second })}).")
            if (todo.isEmpty()) return@withService
            val stamp = fileStamp()
            val testFolder = "$MUSICLIB_SUBFOLDER/Artwork compress test-$stamp"
            var before = 0L
            var after = 0L
            val replacements = ArrayList<Pair<String, ByteArray>>()
            fun flush() {
                if (replacements.isEmpty()) return
                AfcSafeRestore.replaceFiles(afc, replacements.map { (p, b) -> p to { b.inputStream() } })
                changed += replacements.size
                replacements.forEach { (p, _) -> runCatching { afc.remove(p + AfcSafeRestore.BACKUP_SUFFIX) } }
                replacements.clear()
            }
            // The same cover is often stored once per album or song (identical files under different names):
            // compress each distinct image once.
            val done = HashMap<String, ByteArray>()
            for ((i, item) in todo.withIndex()) {
                val (path, size) = item
                val name = path.substringAfterLast('/')
                val orig = java.io.ByteArrayOutputStream().also { afc.copyFile(path, it) }.toByteArray()
                if (orig.size < 2 || orig[0] != 0xFF.toByte() || orig[1] != 0xD8.toByte()) { log("  skipped $name: not a JPEG"); continue }
                val key = java.security.MessageDigest.getInstance("MD5").digest(orig).joinToString("") { "%02x".format(it) }
                val small = done[key] ?: shrinkJpeg(orig, ARTWORK_MAX_BYTES)?.also { done[key] = it }
                if (small == null) {
                    log("  left ${ownerOf(path)} as it is (it couldn't be decoded, or can't get smaller without going under ${ARTWORK_MIN_SIDE}×$ARTWORK_MIN_SIDE)")
                    report += "LEFT AS IS\t${ownerOf(path)}\t${runCatching { dims(orig) }.getOrDefault("?")}\t${humanSize(size)}\t$path"
                    continue
                }
                report += "${ownerOf(path)}\t${runCatching { dims(orig) }.getOrDefault("?")} → ${runCatching { dims(small) }.getOrDefault("?")}\t" +
                    "${humanSize(size)} → ${humanSize(small.size.toLong())}\t$path"
                if (report.size <= 15) log("  ${ownerOf(path)}: ${humanSize(size)} → ${humanSize(small.size.toLong())}")
                if (limit != null) {
                    runCatching { saveBytes("${i + 1} before - $name", testFolder, orig) }
                    runCatching { saveBytes("${i + 1} after - $name", testFolder, small) }
                    log("  ${i + 1}. $name: ${humanSize(size)} → ${humanSize(small.size.toLong())}")
                }
                progress(i.toLong(), todo.size.toLong(), "Compressing")
                before += size
                after += small.size
                replacements += path to small
                // Write in batches so memory stays small; each batch is swapped in with the safe rename.
                if (replacements.size >= 50) flush()
            }
            // The last batch (written here even when the last cover was skipped).
            flush()
            log("Compressed $changed cover${if (changed == 1) "" else "s"}: ${humanSize(before)} → ${humanSize(after)} (saved ${humanSize(before - after)}) ✓")
            if (report.isNotEmpty()) runCatching {
                val body = "Covers changed by IPA Backup's compress on $stamp (${lockdown.deviceName}).\n" +
                    "Song or album\tSize in pixels\tFile size\tFile on the iPod\n" + report.joinToString("\n") + "\n"
                val t = IpaSaver(this).create(IpaSaver.clean("Compressed Covers (${lockdown.deviceName})-$stamp") + ".txt", LISTS_SUBFOLDER)
                try { t.stream.write(body.toByteArray()); t.commit(); log("The full list of changed covers: ${t.location}") }
                catch (e: Exception) { t.discard(); throw e }
            }.onFailure { log("(couldn't save the list of changed covers: ${it.message})") }
            if (limit != null) log("Before/after copies: Download/${IpaSaver.FOLDER}/$testFolder")
        }
        if (changed > 0) {
            restartForMusic(mux, lockdown)
            if (limit != null) log("Then open those albums in Music (album list and Now Playing) and check the covers still show.")
        }
    }
}

/**
 * Cover file location (folder byte, name) → the first song using it ("Artist - Album - Song"), or the album
 * ("Album (album cover)") when only an album points at it. From the music library (the loaded copy if current).
 */
internal fun MainActivity.coverOwners(afc: AfcClient): Map<Pair<Int, String>, String> {
    val dbFile = libraryCopy(afc, "covernames") ?: return emptyMap()
    val byId = HashMap<String, String>()
    try {
        android.database.sqlite.SQLiteDatabase.openDatabase(dbFile.path, null,
            android.database.sqlite.SQLiteDatabase.OPEN_READWRITE or android.database.sqlite.SQLiteDatabase.NO_LOCALIZED_COLLATORS).use { db ->
            db.rawQuery("SELECT e.artwork_cache_id, e.title, a.album, ar.item_artist FROM item_extra e JOIN item i USING (item_pid) " +
                "LEFT JOIN album a ON a.album_pid = i.album_pid LEFT JOIN item_artist ar ON ar.item_artist_pid = i.item_artist_pid " +
                "WHERE e.artwork_cache_id <> 0", null).use { c ->
                while (c.moveToNext()) byId.putIfAbsent(c.getLong(0).toString(),
                    listOf(c.getString(3), c.getString(2), c.getString(1)).filter { !it.isNullOrBlank() }.joinToString(" - "))
            }
            runCatching {
                db.rawQuery("SELECT artwork_cache_id, album FROM album WHERE artwork_cache_id <> 0", null).use { c ->
                    while (c.moveToNext()) byId.putIfAbsent(c.getLong(0).toString(), "${c.getString(1)} (album cover)")
                }
            }
        }
    } finally {
        dbFile.parentFile?.deleteRecursively()
    }
    return byId.entries.associate { (id, name) -> us.dannyhand.ipabackup.music.ArtworkNames.of(id).let { it.folder to it.name } to name }
}

package us.dannyhand.ipabackup

import android.hardware.usb.UsbDevice
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import us.dannyhand.ipabackup.MainActivity.DeviceSession
import us.dannyhand.ipabackup.MainActivity.StopMode
import us.dannyhand.ipabackup.MainActivity.StopNowException
import us.dannyhand.ipabackup.afc.AfcClient
import us.dannyhand.ipabackup.mux.UsbMux
import us.dannyhand.ipabackup.music.AndroidSqlDb
import us.dannyhand.ipabackup.music.MusicLibrary
import us.dannyhand.ipabackup.sync.Atc
import us.dannyhand.ipabackup.sync.SyncOps
import us.dannyhand.ipabackup.util.AudioInfo
import java.io.File
import java.io.IOException
import java.util.Date
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

// Album Art › Add or replace covers: a new cover for songs already on the device, sent through the device's
// sync service like added songs. Each song gets an update_track carrying only a new cover ID and size; the
// device then asks for the image alone and makes its own artwork files from it. (Same route as rustunes'
// artwork update, MIT, © 2026 Feim Biba.)

/** An album as the cover list shows it: its songs and how many of them have a cover. */
internal class CoverAlbum(val title: String, val artist: String, val tracks: List<MusicLibrary.Track>)

internal sealed class CoverCmd {
    object Show : CoverCmd()
    data class Image(val album: CoverAlbum, val uri: android.net.Uri) : CoverCmd()
    data class Embedded(val album: CoverAlbum) : CoverCmd()
    data class Apply(val album: CoverAlbum, val covers: Map<Long, File>, val backupFirst: Boolean) : CoverCmd()
    object Close : CoverCmd()
}

private var coverQuery = ""
private var coverMissingOnly = false

internal fun MainActivity.startCovers(device: UsbDevice) {
    log("\nLoading the music library for covers…")
    val cmds = LinkedBlockingQueue<CoverCmd>()
    coverQuery = ""
    coverMissingOnly = false
    runOnDevice(device, after = { setStopButtonVisible(false); stopMode = StopMode.NONE }) { mux, lockdown ->
        val ios = lockdown.value("ProductVersion", null) as? String ?: "0"
        val major = ios.substringBefore('.').toIntOrNull() ?: 0
        if (major < 5) { log("Changing covers needs iOS 5 or later (this device has $ios)."); return@runOnDevice }
        withService(mux, lockdown, AfcClient.SERVICE) { s ->
            val afc = AfcClient(s)
            val dbFile = libraryCopy(afc, "covers") ?: run { log("No music library found on the device."); return@withService }
            val covered = HashSet<Long>()
            val tracks: List<MusicLibrary.Track>
            val lib: SyncLibrary
            try {
                android.database.sqlite.SQLiteDatabase.openDatabase(dbFile.path, null,   // our private copy
                    android.database.sqlite.SQLiteDatabase.OPEN_READWRITE or android.database.sqlite.SQLiteDatabase.NO_LOCALIZED_COLLATORS).use { db ->
                    tracks = MusicLibrary(AndroidSqlDb(db)).load().filter { it.kind == MusicLibrary.Kind.MUSIC }
                    runCatching {
                        db.rawQuery("SELECT item_pid FROM item_extra WHERE artwork_cache_id > 0", null).use { c ->
                            while (c.moveToNext()) covered += c.getLong(0)
                        }
                    }
                    lib = readSyncLibrary(db)
                }
            } finally {
                dbFile.parentFile?.deleteRecursively()
            }
            if (tracks.isEmpty()) { log("The library has no songs."); return@withService }
            val albums = tracks.groupBy { (it.album.lowercase()) to (it.albumArtist ?: it.artist).lowercase() }
                .map { (_, ts) -> CoverAlbum(ts.first().album, ts.first().albumArtist ?: ts.first().artist,
                    ts.sortedWith(compareBy({ it.discNumber }, { it.trackNumber }, { it.title.lowercase() }))) }
                .sortedWith(compareBy({ it.artist.lowercase() }, { it.title.lowercase() }))
            log("${tracks.size} songs in ${albums.size} albums; ${tracks.count { it.pid in covered }} songs have a cover.")
            val libraryId = syncLibraryId(afc)

            cmds.offer(CoverCmd.Show)
            while (true) {
                val cmd = cmds.poll(15, TimeUnit.MINUTES) ?: break
                when (cmd) {
                    is CoverCmd.Close -> break
                    is CoverCmd.Show -> runOnUiThread { showCoverAlbums(albums, covered, cmds) }
                    is CoverCmd.Image -> {
                        val bytes = runCatching { contentResolver.openInputStream(cmd.uri)?.use { it.readBytes() } }.getOrNull()
                        val jpeg = bytes?.let { b ->
                            runCatching { coverFromImage(b, File(cacheDir, "covers/picked.jpg").apply { parentFile?.mkdirs() }) }.getOrNull()
                        }
                        if (jpeg == null) { log("Couldn't open that image."); cmds.offer(CoverCmd.Show) }
                        else runOnUiThread { confirmCovers(cmd.album, cmd.album.tracks.associate { it.pid to jpeg }, jpeg, covered, cmds) }
                    }
                    is CoverCmd.Embedded -> {
                        val found = embeddedCovers(afc, cmd.album)
                        if (found.isEmpty()) { log("None of these songs has a cover in its file."); cmds.offer(CoverCmd.Show) }
                        else runOnUiThread { confirmCovers(cmd.album, found, found.values.first(), covered, cmds) }
                    }
                    is CoverCmd.Apply -> {
                        var syncing = false
                        try {
                            // A fresh file connection for the backup and the sync: the browsing one may have sat idle
                            // for a long time while the lists were open.
                            withService(mux, lockdown, AfcClient.SERVICE) { s2 ->
                                val work = AfcClient(s2)
                                if (cmd.backupFirst) {
                                    log("Backing up the music library and artwork first…")
                                    zipMusicLibrary(work, lockdown.deviceName, artwork = true, label = " (before changing covers)")
                                }
                                val targets = cmd.album.tracks.mapNotNull { t -> cmd.covers[t.pid]?.let { t to it } }
                                syncing = true
                                runCoverSync(mux, lockdown, work, lib, libraryId, major, targets)
                                covered += targets.map { it.first.pid }
                            }
                        } catch (e: StopNowException) {
                            throw e
                        } catch (e: Exception) {
                            if (stopMode == StopMode.NOW) throw e
                            log("ERROR: ${e.message}")
                            if (!syncing) log("The backup didn't finish, so nothing was changed on the device. Choose the album again to retry" +
                                (if (cmd.backupFirst) " (or back up with Album Art › Back up artwork only, then untick the backup box)." else "."))
                        }
                        File(cacheDir, "covers").deleteRecursively()
                        cmds.offer(CoverCmd.Show)
                    }
                }
            }
        }
        File(cacheDir, "covers").deleteRecursively()
        log("Covers closed.")
    }
}

/** Sends new covers for [targets] (song → JPEG) in one sync. Updates [lib]'s anchor and cover IDs as it goes. */
internal fun MainActivity.runCoverSync(mux: UsbMux, lockdown: DeviceSession, afc: AfcClient, lib: SyncLibrary, libraryId: String,
                                       iosMajor: Int, targets: List<Pair<MusicLibrary.Track, File>>) {
    if (targets.isEmpty()) return
    log("Setting covers on ${targets.size} song(s) through the device's sync service…")
    prepareSyncStaging(afc)
    class Target(val track: MusicLibrary.Track, val jpeg: File, val cacheId: Long) {
        val id get() = track.pid.toString()
    }
    val byAsset = targets.associate { (t, jpeg) -> t.pid.toString() to Target(t, jpeg, lib.nextArtwork++) }
    var finished = false
    var metadataSent = false
    var staged = emptyList<String>()
    try {
        runCatching { afc.makeDir("/Airlock") }
        runCatching { afc.makeDir(SyncOps.AIRLOCK) }
        runCatching { afc.makeDir("${SyncOps.AIRLOCK}/Artwork") }
        withService(mux, lockdown, Atc.SERVICE) { conn ->
            val atc = Atc(conn) { if (debugSync) log("  $it") }
            val signer = startSync(atc, libraryId, lib.anchor)
            val now = Date()
            val ops = listOf(SyncOps.updateDbInfo(lib.dbPid, lib.primary)) +
                byAsset.values.map { SyncOps.updateTrackArtwork(it.track.pid, it.cacheId, it.jpeg.length()) }
            val revision = (lib.anchor.toLongOrNull() ?: 0L) + 1
            staged = stageOperations(afc, signer, iosMajor, revision, ops, now)
            AfcClient.checkStop() // the last point where stopping leaves the library untouched
            AfcClient.unstoppable {
                atc.finishedMetadata(revision.toString())
                metadataSent = true
                var sent = 0
                loop@ while (true) {
                    when (val e = atc.nextEvent()) {
                        is Atc.Event.Progress -> runOnUiThread { ui.progress = e.fraction.toFloat().coerceIn(0f, 1f) }
                        is Atc.Event.Finished -> { finished = true; break@loop }
                        is Atc.Event.Failed -> throw IOException("The device stopped the sync (error ${e.code}).")
                        is Atc.Event.Manifest -> for (a in e.assets) {
                            val t = byAsset[a.id]
                            if (t == null) { atc.fileError(a.id, Atc.ERROR_UNAVAILABLE); continue }
                            if (a.wantsArtwork) t.jpeg.inputStream().use {
                                afc.writeFile("${SyncOps.AIRLOCK}/Artwork/${a.id}", it, t.jpeg.length())
                            }
                            if (a.wantsAudio) {
                                // Not expected for a cover change, but if the device asks for the song's file, give it
                                // back the same file at the same path rather than refusing (which could drop the song).
                                val tmp = File(cacheDir, "covers/audio.tmp").apply { parentFile?.mkdirs() }
                                java.io.FileOutputStream(tmp).use { afc.copyFile(t.track.devicePath, it) }
                                tmp.inputStream().use { afc.writeFile("${SyncOps.AIRLOCK}/${a.id}", it, tmp.length()) }
                                tmp.delete()
                                atc.fileComplete(a.id, t.track.devicePath.trimStart('/'))
                                log("  (the device asked for ${t.track.title}'s file too; sent it back unchanged)")
                            } else atc.fileComplete(a.id, "")
                            sent++
                            log("  ${t.track.artist} - ${t.track.title} ✓")
                        }
                    }
                }
                lib.anchor = revision.toString()
                val missed = byAsset.size - sent
                log("Set $sent cover(s) ✓" + (if (missed > 0) " ($missed the device didn't ask for)" else "") +
                    " Open Music on the device to see them.")
            }
        }
    } finally {
        AfcClient.unstoppable {
            if (!finished) for (t in byAsset.values) {
                runCatching { afc.remove("${SyncOps.AIRLOCK}/Artwork/${t.id}") }
                runCatching { afc.remove("${SyncOps.AIRLOCK}/${t.id}") }
            }
            if (!metadataSent) for (p in staged) runCatching { afc.remove(p) }
        }
        if (!finished) log("The sync didn't finish. Nothing should have changed if it stopped before the import; " +
            "Library › Music Library › Restore puts back the backup otherwise.")
    }
}

/** Covers embedded in the album's song files on the device (copied over one by one), as JPEGs by song. */
private fun MainActivity.embeddedCovers(afc: AfcClient, album: CoverAlbum): Map<Long, File> {
    log("Looking for covers inside ${album.tracks.size} song file(s)…")
    val dir = File(cacheDir, "covers").apply { mkdirs() }
    val tmp = File(dir, "song.tmp")
    val found = LinkedHashMap<Long, File>()
    for ((i, t) in album.tracks.withIndex()) {
        AfcClient.checkStop()
        progress(i.toLong(), album.tracks.size.toLong(), "Reading songs")
        runCatching {
            java.io.FileOutputStream(tmp).use { afc.copyFile(t.devicePath, it) }
            AudioInfo.read(tmp)?.cover?.let { coverFromImage(it, File(dir, "${t.pid}.jpg")) }
        }.getOrNull()?.let { found[t.pid] = it }
    }
    tmp.delete()
    log("${found.size} of ${album.tracks.size} song(s) have a cover in the file.")
    return found
}

/**
 * Any image as a cover: square (the middle of a wider or taller picture), at most 600×600, JPEG. Null if
 * Android can't decode it. Large photos are decoded at a reduced size so they don't run out of memory.
 */
internal fun coverFromImage(bytes: ByteArray, out: File): File? {
    val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
    android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (minOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 600) sample *= 2
    val bmp = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size,
        android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
    val side = minOf(bmp.width, bmp.height)
    val square = if (bmp.width != bmp.height)
        android.graphics.Bitmap.createBitmap(bmp, (bmp.width - side) / 2, (bmp.height - side) / 2, side, side) else bmp
    val scaled = if (side > 600) android.graphics.Bitmap.createScaledBitmap(square, 600, 600, true) else square
    out.outputStream().use { scaled.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, it) }
    return out.takeIf { it.length() > 0 }
}

/** Searchable album list; tap an album to choose its cover. */
private fun MainActivity.showCoverAlbums(albums: List<CoverAlbum>, covered: Set<Long>, cmds: LinkedBlockingQueue<CoverCmd>) {
    if (isFinishing) { cmds.offer(CoverCmd.Close); return }
    val density = resources.displayMetrics.density
    val pad = (16 * density).toInt()
    var visible: List<CoverAlbum> = emptyList()
    fun count(a: CoverAlbum) = a.tracks.count { it.pid in covered }
    fun matches(a: CoverAlbum, q: String) = q.isBlank() || q.trim().split(Regex("\\s+")).all { w ->
        a.title.contains(w, true) || a.artist.contains(w, true) || a.tracks.any { it.title.contains(w, true) }
    }
    val search = android.widget.EditText(this).apply {
        hint = "Search artist, album or song"
        setSingleLine()
        setText(coverQuery)
    }
    val hintView = TextView(this).apply { textSize = 12f; alpha = 0.7f; setPadding(pad / 4, 0, pad / 4, pad / 4) }
    val adapter = object : BaseAdapter() {
        override fun getCount() = visible.size
        override fun getItem(position: Int) = visible[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val tv = convertView as? TextView ?: TextView(this@showCoverAlbums).apply {
                val v = (10 * density).toInt()
                setPadding(pad / 2, v, pad / 2, v)
                textSize = 15f
            }
            val a = visible[position]
            val n = count(a)
            val state = when (n) { 0 -> "no cover"; a.tracks.size -> "cover ✓"; else -> "cover on $n of ${a.tracks.size}" }
            tv.text = "${a.title}\n      ${a.artist} · ${a.tracks.size} song${if (a.tracks.size == 1) "" else "s"} · $state"
            return tv
        }
    }
    val list = ListView(this).apply { this.adapter = adapter; isFastScrollEnabled = true }
    val container = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(pad, pad / 2, pad, 0)
        addView(search)
        addView(hintView)
        addView(list, LinearLayout.LayoutParams(-1, (resources.displayMetrics.heightPixels * 0.55).toInt()))
    }
    val dialog = MaterialAlertDialogBuilder(this)
        .setTitle("Add or Replace Covers")
        .setView(container)
        .setNeutralButton("Missing only", null)
        .setNegativeButton("Close", null)
        .create()
    var handled = false
    fun refresh() {
        visible = albums.filter { matches(it, coverQuery) && (!coverMissingOnly || count(it) < it.tracks.size) }
        adapter.notifyDataSetChanged()
        hintView.text = "${visible.size} album${if (visible.size == 1) "" else "s"} shown" +
            (if (coverMissingOnly) " (missing a cover)" else "") + " · tap one to choose its cover"
        dialog.getButton(android.content.DialogInterface.BUTTON_NEUTRAL)?.text = if (coverMissingOnly) "Show all" else "Missing only"
    }
    search.addTextChangedListener(object : android.text.TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        override fun afterTextChanged(s: android.text.Editable?) { coverQuery = s?.toString().orEmpty(); refresh() }
    })
    list.setOnItemClickListener { _, _, position, _ ->
        handled = true
        dialog.dismiss()
        chooseCoverSource(visible[position], covered, cmds)
    }
    dialog.setOnShowListener {
        dialog.getButton(android.content.DialogInterface.BUTTON_NEUTRAL).setOnClickListener {
            coverMissingOnly = !coverMissingOnly
            refresh()
        }
        dialog.getButton(android.content.DialogInterface.BUTTON_NEGATIVE).setOnClickListener {
            handled = true; cmds.offer(CoverCmd.Close); dialog.dismiss()
        }
        refresh()
    }
    dialog.setOnCancelListener { if (!handled) { handled = true; cmds.offer(CoverCmd.Close) } }
    dialog.show()
}

private fun MainActivity.chooseCoverSource(album: CoverAlbum, covered: Set<Long>, cmds: LinkedBlockingQueue<CoverCmd>) {
    val n = album.tracks.count { it.pid in covered }
    val actions = listOf(
        "Choose an image…" to {
            pendingCover = cmds to album
            pickCoverImage.launch(arrayOf("image/*"))
        },
        "Use the covers inside the song files" to { cmds.offer(CoverCmd.Embedded(album)); Unit },
    )
    var handled = false
    MaterialAlertDialogBuilder(this)
        .setTitle("${album.title} — ${album.artist} (${album.tracks.size} songs, $n with a cover)")
        .setItems(actions.map { it.first }.toTypedArray()) { _, which -> handled = true; actions[which].second() }
        .setNegativeButton("Back") { _, _ -> handled = true; cmds.offer(CoverCmd.Show) }
        .setOnDismissListener { if (!handled) { handled = true; cmds.offer(CoverCmd.Show) } }
        .show()
}

private fun MainActivity.confirmCovers(album: CoverAlbum, covers: Map<Long, File>, preview: File, covered: Set<Long>,
                                       cmds: LinkedBlockingQueue<CoverCmd>) {
    if (isFinishing) { cmds.offer(CoverCmd.Close); return }
    val density = resources.displayMetrics.density
    val pad = (20 * density).toInt()
    val songs = album.tracks.filter { it.pid in covers }
    val replacing = songs.count { it.pid in covered }
    val distinct = covers.values.map { it.path }.toSet().size
    val image = android.widget.ImageView(this).apply {
        adjustViewBounds = true
        maxHeight = (200 * density).toInt()
        setImageBitmap(android.graphics.BitmapFactory.decodeFile(preview.path))
    }
    val message = TextView(this).apply {
        setPadding(0, pad / 2, 0, 0)
        text = (if (distinct == 1) "Set this cover on " else "Set each song's own cover (first one shown) on ") +
            "${songs.size} song${if (songs.size == 1) "" else "s"} of “${album.title}”?" +
            (if (replacing > 0) " $replacing already have a cover; it gets replaced." else "") +
            (if (songs.size < album.tracks.size) " ${album.tracks.size - songs.size} without a cover in their file stay as they are." else "")
    }
    val backup = android.widget.CheckBox(this).apply {
        text = "Back up the music library and artwork first"
        isChecked = true
    }
    val view = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(pad, pad / 2, pad, 0)
        addView(image, LinearLayout.LayoutParams(-1, -2))
        addView(message)
        addView(backup)
    }
    var handled = false
    MaterialAlertDialogBuilder(this)
        .setTitle("Set Cover")
        .setView(view)
        .setPositiveButton("Set") { _, _ -> handled = true; cmds.offer(CoverCmd.Apply(album, covers, backup.isChecked)) }
        .setNegativeButton("Back") { _, _ -> handled = true; cmds.offer(CoverCmd.Show) }
        .setOnDismissListener { if (!handled) { handled = true; cmds.offer(CoverCmd.Show) } }
        .show()
}

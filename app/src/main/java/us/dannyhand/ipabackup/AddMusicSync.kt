package us.dannyhand.ipabackup

import android.hardware.usb.UsbDevice
import us.dannyhand.ipabackup.afc.AfcClient
import us.dannyhand.ipabackup.sync.Atc
import us.dannyhand.ipabackup.sync.Grappa
import us.dannyhand.ipabackup.sync.SyncOps
import java.io.IOException
import java.util.Date

// Adding songs the way iTunes does: through the device's own sync service (com.apple.atc). The app stages the
// files and a signed list of operations; the device imports them itself, so it writes the library entries,
// the per-song integrity value included. Writing MediaLibrary.sqlitedb directly (AddMusic.kt) can't make
// that value, and iOS 6 won't play songs without it.

private const val PREF_LIBRARY_ID = "atc_library_id"

/** Asset ID (the track's persistent ID as a signed decimal) → the staged song. */
internal fun MainActivity.runAddSongsSync(device: UsbDevice, songs: List<StagedSong>, backupFirst: Boolean) {
    log("\nAdding ${songs.size} song(s) through the device's sync service…")
    runOnDevice(device) { mux, lockdown ->
        val ios = lockdown.value("ProductVersion", null) as? String ?: "0"
        val major = ios.substringBefore('.').toIntOrNull() ?: 0
        if (major < 5) { log("Adding songs this way needs iOS 5 or later (this device has $ios)."); return@runOnDevice }
        withService(mux, lockdown, AfcClient.SERVICE) { s ->
            val afc = AfcClient(s)
            if (backupFirst) {
                log("Backing up the music library database first…")
                zipMusicLibrary(afc, lockdown.deviceName, artwork = false, label = " (before adding songs)")
            }

            val dbPath = "$LIB_DIR/MediaLibrary.sqlitedb"
            log("Reading the library database (${humanSize(runCatching { afc.stat(dbPath).size }.getOrDefault(0L))})…")
            val dbFile = copySqlite(afc, dbPath, "atcsync") ?: throw IOException("Can't read MediaLibrary.sqlitedb")
            val lib = try { openReadOnly(dbFile).use { readSyncLibrary(it) } } finally { dbFile.parentFile?.deleteRecursively() }
            val anchor = lib.anchor
            val usedPids = lib.usedPids
            val usedPaths = lib.usedPaths
            log("Library anchor $anchor, ${usedPids.size} items.")
            val libraryId = syncLibraryId(afc)
            prepareSyncStaging(afc)

            // Describe each song and give it a persistent ID; copy the files over before the session starts,
            // because the device gives up on a session that goes quiet.
            val rnd = java.security.SecureRandom()
            class Upload(val song: StagedSong, val track: SyncOps.Track, val ext: String) {
                val staged get() = "${SyncOps.AIRLOCK}/ipab-${track.pid}.$ext"
                val cover get() = song.coverJpeg?.takeIf { track.artworkCacheId > 0 }
            }
            val uploads = songs.mapNotNull { st ->
                val info = st.candidate.info
                var pid: Long
                do { pid = rnd.nextLong() and Long.MAX_VALUE } while (pid == 0L || pid in usedPids)
                val cover = st.coverJpeg?.takeIf { it.isFile && it.length() > 0 }
                val track = info?.let { SyncOps.trackFrom(it, st.candidate.title, pid) }
                    ?.let { t -> if (cover != null) with(SyncOps) { t.withArtwork(lib.nextArtwork++, cover.length()) } else t }
                if (info == null || track == null) {
                    log("  skipped ${st.candidate.title}: only MP3, AAC and Apple Lossless with a readable length can be added this way")
                    return@mapNotNull null
                }
                usedPids += pid
                // The extension follows what the file really is, not what it was called (an MP3 named .m4a, say).
                Upload(st, track, info.format.ext)
            }
            if (uploads.isEmpty()) { log("Nothing to add."); return@withService }
            var finished = false
            var staged = emptyList<String>()   // operation files, removed unless the device took them
            var metadataSent = false
            try {
                runCatching { afc.makeDir("/Airlock") }
                runCatching { afc.makeDir(SyncOps.AIRLOCK) }
                log("Copying ${uploads.size} song file(s) to the device…")
                for ((i, u) in uploads.withIndex()) {
                    progress(i.toLong(), uploads.size.toLong(), "Copying")
                    u.song.file.inputStream().use { afc.writeFile(u.staged, it, u.song.file.length()) }
                    log("  ${u.track.artist ?: "Unknown Artist"} - ${u.track.title}" + (if (u.cover != null) " (with cover)" else "") + " ✓")
                }
                withService(mux, lockdown, Atc.SERVICE) { conn ->
                    val atc = Atc(conn) { if (debugSync) log("  $it") }
                    val signer = startSync(atc, libraryId, anchor)

                    val now = Date()
                    val ops = listOf(SyncOps.updateDbInfo(lib.dbPid, lib.primary)) + uploads.map { SyncOps.insertTrack(it.track, now) }
                    val revision = (anchor.toLongOrNull() ?: 0L) + 1
                    staged = stageOperations(afc, signer, major, revision, ops, now)
                    log("Sent ${uploads.size} song(s) for import; the device imports them now…")
                    AfcClient.checkStop() // the last point where stopping leaves the library untouched
                    // From here the device has the songs' entries and waits for their files, so Stop waits for the end.
                    AfcClient.unstoppable {
                    atc.finishedMetadata(revision.toString())
                    metadataSent = true

                    val byAsset = uploads.associateBy { it.track.pid.toString() }
                    val rng = java.util.Random()
                    var sent = 0
                    loop@ while (true) {
                        when (val e = atc.nextEvent()) {
                            is Atc.Event.Progress -> runOnUiThread { ui.progress = e.fraction.toFloat().coerceIn(0f, 1f) }
                            is Atc.Event.Finished -> { finished = true; break@loop }
                            is Atc.Event.Failed -> throw IOException("The device stopped the sync (error ${e.code}).")
                            is Atc.Event.Manifest -> for (a in e.assets) {
                                val u = byAsset[a.id]
                                if (u == null) { atc.fileError(a.id, Atc.ERROR_UNAVAILABLE); continue }
                                // The cover goes first, to its own staging folder; one FileComplete then covers both parts.
                                if (a.wantsArtwork) u.cover?.let { jpeg ->
                                    runCatching { afc.makeDir("${SyncOps.AIRLOCK}/Artwork") }
                                    jpeg.inputStream().use { afc.writeFile("${SyncOps.AIRLOCK}/Artwork/${a.id}", it, jpeg.length()) }
                                }
                                if (!a.wantsAudio) { atc.fileComplete(a.id, ""); continue } // a cover only
                                // The staged file gets the name the device expects; the device moves it to the path given.
                                afc.rename(u.staged, "${SyncOps.AIRLOCK}/${a.id}")
                                var path: String
                                do {
                                    val name = (1..4).map { 'A' + rng.nextInt(26) }.joinToString("")
                                    path = "iTunes_Control/Music/F%02d/%s.%s".format(rng.nextInt(50), name, u.ext)
                                } while (path in usedPaths || runCatching { afc.stat("/$path") }.isSuccess)
                                usedPaths += path
                                atc.fileComplete(a.id, path)
                                sent++
                                log("  ${u.track.title} → $path")
                            }
                        }
                    }
                    log("Added $sent song(s) ✓ Open Music on the device to see them.")
                    }
                }
            } finally {
                // Cleanup runs even after Stop (AFC requests would otherwise refuse).
                AfcClient.unstoppable {
                    // Files staged for songs the device didn't ask for, or left when the sync didn't finish.
                    for (u in uploads) {
                        runCatching { afc.remove(u.staged) }
                        if (!finished) {
                            runCatching { afc.remove("${SyncOps.AIRLOCK}/${u.track.pid}") }
                            runCatching { afc.remove("${SyncOps.AIRLOCK}/Artwork/${u.track.pid}") }
                        }
                    }
                    // Operation files the device was never told about would block the next sync.
                    if (!metadataSent) for (p in staged) runCatching { afc.remove(p) }
                }
                if (!finished) log("The sync didn't finish. Nothing should have changed if it stopped before the import; " +
                    "Library › Music Library › Restore puts back the backup otherwise.")
            }
        }
    }
}

/** Log every sync message (for working out problems). */
internal val debugSync = true

// ---------------------------------------------------------------- steps shared by every sync

/** What a sync needs to know about the device's library: identity, anchor, and the IDs and paths in use. */
internal class SyncLibrary(
    val dbPid: Long,
    val primary: Long,
    /** The Media sync anchor; each sync's revision is this plus one, and it becomes the new anchor. */
    var anchor: String,
    /** The next free cover ID (above every one the device has). */
    var nextArtwork: Long,
    val usedPids: HashSet<Long>,
    val usedPaths: HashSet<String>,
)

internal fun openReadOnly(file: java.io.File): android.database.sqlite.SQLiteDatabase =
    android.database.sqlite.SQLiteDatabase.openDatabase(file.path, null,
        android.database.sqlite.SQLiteDatabase.OPEN_READONLY or android.database.sqlite.SQLiteDatabase.NO_LOCALIZED_COLLATORS)

internal fun readSyncLibrary(db: android.database.sqlite.SQLiteDatabase): SyncLibrary {
    var dbPid = 0L; var primary = 0L; var anchor = "0"
    var maxArtwork = 0L
    val usedPids = HashSet<Long>()
    val usedPaths = HashSet<String>()
    db.rawQuery("SELECT db_pid, primary_container_pid FROM db_info LIMIT 1", null).use { c ->
        if (c.moveToFirst()) { dbPid = c.getLong(0); primary = c.getLong(1) }
    }
    runCatching {
        db.rawQuery("SELECT value FROM _MLDatabaseProperties WHERE key = 'MLSyncClientSyncAnchor'", null).use { c ->
            if (c.moveToFirst()) anchor = c.getString(0).trim()
        }
    }
    db.rawQuery("SELECT item_pid FROM item", null).use { c -> while (c.moveToNext()) usedPids += c.getLong(0) }
    // Cover IDs in use (iOS 6: item_extra and artwork_info; later: artwork_token), to pick new ones above.
    for (q in listOf("SELECT MAX(artwork_cache_id) FROM item_extra",
            "SELECT MAX(CAST(cache_id AS INTEGER)) FROM artwork_info WHERE CAST(cache_id AS INTEGER) BETWEEN 1 AND 4294967295",
            "SELECT MAX(CAST(artwork_token AS INTEGER)) FROM artwork_token WHERE artwork_source_type = 300"))
        runCatching { db.rawQuery(q, null).use { c -> if (c.moveToFirst() && !c.isNull(0)) maxArtwork = maxOf(maxArtwork, c.getLong(0)) } }
    runCatching {
        db.rawQuery("SELECT b.path || '/' || e.location FROM item_extra e JOIN item i USING (item_pid) " +
            "JOIN base_location b USING (base_location_id)", null).use { c -> while (c.moveToNext()) usedPaths += c.getString(0) }
    }
    if (dbPid == 0L) throw IOException("The library database has no identity (db_info)")
    return SyncLibrary(dbPid, primary, anchor, maxOf(maxArtwork, 99L) + 1, usedPids, usedPaths)
}

/** The library identity to sync as: the iTunes library that owns the device, so it stays the owner. */
internal fun MainActivity.syncLibraryId(afc: AfcClient): String {
    val prefs = runCatching { java.io.ByteArrayOutputStream().also { afc.copyFile("$LIB_DIR/iTunesPrefs", it) }.toByteArray() }.getOrNull()
    val owner = prefs?.let(SyncOps::libraryId)
    val id = owner ?: (this.prefs.getString(PREF_LIBRARY_ID, null) ?: run {
        val id = "%016X".format(java.security.SecureRandom().nextLong())
        this.prefs.edit().putString(PREF_LIBRARY_ID, id).apply()
        id
    })
    log("Syncing as library $id" + if (owner != null) " (the iTunes library that owns the device)" else "")
    return id
}

/** Makes the staging folder; refuses when another sync left files there (they'd be imported along with ours). */
internal fun prepareSyncStaging(afc: AfcClient) {
    runCatching { afc.makeDir("/iTunes_Control/Sync") }
    runCatching { afc.makeDir(SyncOps.STAGING_DIR) }
    val leftovers = runCatching { afc.readDir(SyncOps.STAGING_DIR) }.getOrDefault(emptyList())
    val orphans = leftovers.filter { it.endsWith(".cig") && it.removeSuffix(".cig") !in leftovers }
    orphans.forEach { runCatching { afc.remove("${SyncOps.STAGING_DIR}/$it") } }
    val others = leftovers - orphans.toSet()
    if (others.isNotEmpty()) throw IOException("Another sync left files in the device's staging folder (${others.joinToString()}). " +
        "Sync with iTunes once, or delete them in Files (iTunes_Control/Sync/Media).")
}

/** Handshake and sync request; returns the signer for this session's operation files. */
internal fun MainActivity.startSync(atc: Atc, libraryId: String, anchor: String): Grappa.Signer {
    log("Starting the sync…")
    atc.handshake()
    AfcClient.checkStop()
    val ready = atc.requestSync(libraryId, "IPA Backup (${android.os.Build.MODEL})", anchor)
    AfcClient.checkStop()
    if (ready.anchor.trim() != anchor) throw IOException(
        "The device's library changed while preparing (anchor ${ready.anchor}, expected $anchor); try again.")
    return Grappa.Signer(ready.grappa)
}

/** Writes the signed operation files; returns their paths (to remove if the device is never told about them). */
internal fun stageOperations(afc: AfcClient, signer: Grappa.Signer, iosMajor: Int, revision: Long,
                             ops: List<Map<String, Any>>, now: Date): List<String> {
    // Before iOS 7: one file named after the revision. Later: numbered files of up to 500 operations.
    val files = if (iosMajor < 7) listOf(SyncOps.fileName(revision) to ops)
        else ops.chunked(500).mapIndexed { i, chunk -> SyncOps.fileName(i.toLong()) to chunk }
    val staged = ArrayList<String>()
    for ((name, chunk) in files) {
        val bytes = SyncOps.operationFile(revision, chunk, now)
        val path = "${SyncOps.STAGING_DIR}/$name"
        afc.writeFile(path, bytes.inputStream(), bytes.size.toLong())
        staged += path; staged += "$path.cig"
        val cig = signer.sign(bytes)
        afc.writeFile("$path.cig", cig.inputStream(), cig.size.toLong())
    }
    return staged
}

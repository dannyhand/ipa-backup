package us.dannyhand.ipabackup

import us.dannyhand.ipabackup.afc.AfcClient
import us.dannyhand.ipabackup.music.MusicLibrary
import java.io.File
import java.util.Properties

// The music library, loaded once. MediaLibrary.sqlitedb is around 180 MB on a full iPod, and every Music and
// Library task used to copy it over again. Now one copy is kept on the phone (it survives restarting the app)
// and reused while the device's database is unchanged: before each use the app compares the size and
// modification time of the device's database and its write-ahead log (two quick stats) with the ones the copy
// was taken from. Any change on the device (a sync, our own adds and covers, even a play count) makes the
// next task read it again. Changes are never made to the copy: they go through the device's sync service.

private const val META = "meta.properties"
private val DB_NAME = MusicLibrary.DB_PATH.substringAfterLast('/')

private val MainActivity.libraryCacheDir get() = File(filesDir, "libcache")

/** The device database's fingerprint: size and time of the database and its -wal. Null if there's no library. */
private fun libraryStamp(afc: AfcClient): String? {
    val db = runCatching { afc.stat(MusicLibrary.DB_PATH) }.getOrNull() ?: return null
    val wal = runCatching { afc.stat(MusicLibrary.DB_PATH + "-wal") }.getOrNull()
    return "${db.size}:${db.mtimeMs}|" + (wal?.let { "${it.size}:${it.mtimeMs}" } ?: "-")
}

private fun MainActivity.readMeta(): Properties? {
    val f = File(libraryCacheDir, META)
    if (!f.isFile || !File(libraryCacheDir, DB_NAME).isFile) return null
    return runCatching { Properties().apply { f.inputStream().use { load(it) } } }.getOrNull()
}

/**
 * A private working copy of the device's music library for one task (in cache/db/[tag]; the caller deletes
 * it), from the loaded copy when that's still current, otherwise read from the device first. Null if the
 * device has no MediaLibrary.sqlitedb. [force] reads it from the device even when the loaded copy is current.
 */
internal fun MainActivity.libraryCopy(afc: AfcClient, tag: String, force: Boolean = false): File? {
    val stamp = libraryStamp(afc) ?: return null
    val udid = currentUdid
    val meta = readMeta()
    val current = !force && meta != null && udid != null && meta.getProperty("udid") == udid && meta.getProperty("stamp") == stamp
    if (current) {
        log("Using the loaded music library (read ${shortTime(meta!!.getProperty("readAt")?.toLongOrNull() ?: 0L)}; unchanged on the device).")
    } else {
        val size = runCatching { afc.stat(MusicLibrary.DB_PATH).size }.getOrDefault(0L)
        log(if (meta != null && !force) "The music library changed on the device; reading it again (${humanSize(size)})…"
            else "Reading the music library database (${humanSize(size)})…")
        val fresh = copySqlite(afc, MusicLibrary.DB_PATH, "libcache-dl") ?: return null
        val dir = libraryCacheDir
        dir.deleteRecursively()
        if (!fresh.parentFile!!.renameTo(dir)) {
            dir.mkdirs()
            fresh.parentFile!!.listFiles()?.forEach { it.copyTo(File(dir, it.name), overwrite = true) }
            fresh.parentFile!!.deleteRecursively()
        }
        val items = runCatching {
            android.database.sqlite.SQLiteDatabase.openDatabase(File(dir, DB_NAME).path, null,
                android.database.sqlite.SQLiteDatabase.OPEN_READWRITE or android.database.sqlite.SQLiteDatabase.NO_LOCALIZED_COLLATORS).use { db ->
                db.rawQuery("SELECT COUNT(*) FROM item", null).use { c -> if (c.moveToFirst()) c.getLong(0) else 0L }
            }
        }.getOrDefault(0L)
        Properties().apply {
            setProperty("udid", udid ?: "")
            setProperty("stamp", stamp)
            setProperty("readAt", System.currentTimeMillis().toString())
            setProperty("items", items.toString())
            setProperty("device", ui.device?.substringBefore(" · ") ?: "")
            File(dir, META).outputStream().use { store(it, null) }
        }
    }
    updateLibraryStatus()
    // The task gets its own copy: tasks open it read-write (SQLite may checkpoint the -wal into it).
    val work = File(cacheDir, "db/$tag").apply { deleteRecursively(); mkdirs() }
    libraryCacheDir.listFiles()?.filter { it.name != META }?.forEach { it.copyTo(File(work, it.name), overwrite = true) }
    return File(work, DB_NAME)
}

/** Home screen › Library: Load / Reload. */
internal fun MainActivity.loadLibraryNow() = withDevice { device ->
    log("\nLoading the music library…")
    runOnDevice(device) { mux, lockdown ->
        withService(mux, lockdown, AfcClient.SERVICE) { s ->
            val copy = libraryCopy(AfcClient(s), "load", force = true)
            if (copy == null) log("No music library found on the device (it needs iOS 5 or later).")
            else { copy.parentFile?.deleteRecursively(); log("Music library loaded ✓ Music and Library tasks use it until it changes on the device.") }
        }
    }
}

/** Home screen › Library: Clear. */
internal fun MainActivity.clearLoadedLibrary() {
    libraryCacheDir.deleteRecursively()
    updateLibraryStatus()
    log("\nCleared the loaded music library.")
}

/** The line under the Library header. */
internal fun MainActivity.updateLibraryStatus() {
    val meta = readMeta()
    ui.library = meta?.let {
        val items = it.getProperty("items")?.toLongOrNull() ?: 0L
        val device = it.getProperty("device").orEmpty().ifBlank { "the iPod" }
        val size = File(libraryCacheDir, DB_NAME).length() + File(libraryCacheDir, "$DB_NAME-wal").length()
        "Music library loaded: ${"%,d".format(items)} items from $device, read ${shortTime(it.getProperty("readAt")?.toLongOrNull() ?: 0L)} (${humanSize(size)})"
    }
}

private fun shortTime(ms: Long): String {
    val today = android.text.format.DateUtils.isToday(ms)
    return if (today) java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(ms))
    else java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT).format(java.util.Date(ms))
}

/** With no device connected: a working copy of the loaded library (cache/db/[tag]), or null if none is loaded. */
internal fun MainActivity.loadedLibraryCopyOffline(tag: String): File? {
    val meta = readMeta() ?: return null
    log("Using the loaded music library from ${meta.getProperty("device").orEmpty().ifBlank { "the iPod" }} " +
        "(read ${shortTime(meta.getProperty("readAt")?.toLongOrNull() ?: 0L)}; the iPod isn't connected, so it may be out of date).")
    val work = File(cacheDir, "db/$tag").apply { deleteRecursively(); mkdirs() }
    libraryCacheDir.listFiles()?.filter { it.name != META }?.forEach { it.copyTo(File(work, it.name), overwrite = true) }
    return File(work, DB_NAME)
}

/** The device name the loaded library came from (for file names when no device is connected). */
internal fun MainActivity.loadedLibraryDevice(): String? = readMeta()?.getProperty("device")?.ifBlank { null }

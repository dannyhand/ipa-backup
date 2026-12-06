package us.dannyhand.ipabackup

import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.Spinner
import android.widget.TextView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import us.dannyhand.ipabackup.usb.AppleUsbTransport
import us.dannyhand.ipabackup.afc.AfcClient
import us.dannyhand.ipabackup.music.AndroidSqlDb
import us.dannyhand.ipabackup.music.MusicLibrary
import us.dannyhand.ipabackup.music.MusicLists
import us.dannyhand.ipabackup.music.MusicLists.Field
import java.io.File

// Library › List: saves the music library as a list (text and CSV) of artists, albums and songs in any order,
// e.g. "Artist - Album" for the albums missing their covers. Works from the loaded library copy too, so it
// runs without the iPod connected once the library has been loaded.

internal const val LISTS_SUBFOLDER = "Lists"

private const val PREF_LIST = "musicList."

internal fun MainActivity.startMusicList() {
    if (busy) { log("Busy, please wait for the current operation to finish."); return }
    val density = resources.displayMetrics.density
    val pad = (20 * density).toInt()
    val names = listOf("—") + Field.values().map { it.label }
    fun spinner(choices: List<String>, selected: Int) = Spinner(this).apply {
        adapter = ArrayAdapter(this@startMusicList, android.R.layout.simple_spinner_dropdown_item, choices)
        setSelection(selected.coerceIn(0, choices.size - 1))
    }
    // Saved choices: field positions (1-3 in names; 0 = none), year, order, art, album artist.
    val p = prefs
    val first = spinner(names.drop(1), p.getInt(PREF_LIST + "f1", 1) - 1)
    val second = spinner(names, p.getInt(PREF_LIST + "f2", 2))
    val third = spinner(names, p.getInt(PREF_LIST + "f3", 0))
    val preview = TextView(this).apply { textSize = 15f; setPadding(0, pad / 3, 0, pad / 3) }
    val year = CheckBox(this).apply { text = "Add (Year) after album titles"; isChecked = p.getBoolean(PREF_LIST + "year", false) }
    val albumArtist = CheckBox(this).apply {
        text = "Use the album artist when a song has one (keeps \"feat.\" songs with their album)"
        isChecked = p.getBoolean(PREF_LIST + "albumArtist", true)
    }
    fun label(s: String) = TextView(this).apply { text = s; setPadding(0, pad / 2, 0, 0); alpha = 0.8f }
    val alpha = RadioButton(this).apply { id = android.view.View.generateViewId(); text = "Alphabetically" }
    val track = RadioButton(this).apply { id = android.view.View.generateViewId(); text = "In track order" }
    val order = RadioGroup(this).apply {
        orientation = RadioGroup.HORIZONTAL
        addView(alpha); addView(track)
        check(if (p.getBoolean(PREF_LIST + "trackOrder", false)) track.id else alpha.id)
    }
    val artButtons = MusicLists.Art.values().map { a ->
        RadioButton(this).apply { id = android.view.View.generateViewId(); text = when (a) {
            MusicLists.Art.ALL -> "All songs"
            MusicLists.Art.WITH -> "Only songs with album art"
            MusicLists.Art.WITHOUT -> "Only songs missing album art"
        } }
    }
    val art = RadioGroup(this).apply {
        artButtons.forEach { addView(it) }
        val saved = p.getString(PREF_LIST + "art", null)?.let { s -> MusicLists.Art.values().firstOrNull { it.name == s } } ?: MusicLists.Art.ALL
        check(artButtons[saved.ordinal].id)
    }
    fun fields(): List<Field>? {
        val picked = listOf(first.selectedItemPosition + 1, second.selectedItemPosition, third.selectedItemPosition)
            .filter { it > 0 }.map { Field.values()[it - 1] }
        return picked.takeIf { it.toSet().size == it.size }
    }
    fun refresh() {
        val f = fields()
        preview.text = if (f == null) "Each of Artist, Album and Song can only be used once." else "Each line: " + f.joinToString(" - ") {
            if (it == Field.ALBUM && year.isChecked) "Album (Year)" else it.label
        }
        val songs = f?.contains(Field.SONG) == true
        alpha.isEnabled = songs; track.isEnabled = songs
        year.isEnabled = f?.contains(Field.ALBUM) == true
    }
    val listener = object : android.widget.AdapterView.OnItemSelectedListener {
        override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: android.view.View?, position: Int, id: Long) = refresh()
        override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = refresh()
    }
    first.onItemSelectedListener = listener; second.onItemSelectedListener = listener; third.onItemSelectedListener = listener
    year.setOnCheckedChangeListener { _, _ -> refresh() }
    val row = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        listOf(first, second, third).forEach { addView(it, LinearLayout.LayoutParams(0, -2, 1f)) }
    }
    val view = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(pad, pad / 2, pad, 0)
        addView(label("Columns, in order"))
        addView(row)
        addView(preview)
        addView(year)
        addView(albumArtist)
        addView(label("Songs"))
        addView(order)
        addView(label("Include"))
        addView(art)
        addView(label("Saved as a .txt and a .csv in Download/IPA Backup/$LISTS_SUBFOLDER/."))
    }
    val dialog = MaterialAlertDialogBuilder(this)
        .setTitle("List")
        .setView(android.widget.ScrollView(this).apply { addView(view) })
        .setPositiveButton("Save", null)
        .setNegativeButton("Cancel", null)
        .create()
    dialog.setOnShowListener {
        refresh()
        dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener {
            val f = fields() ?: return@setOnClickListener
            val artChoice = MusicLists.Art.values()[artButtons.indexOfFirst { it.id == art.checkedRadioButtonId }.coerceAtLeast(0)]
            val o = MusicLists.Options(f, year = year.isChecked && Field.ALBUM in f, trackOrder = order.checkedRadioButtonId == track.id,
                art = artChoice, albumArtist = albumArtist.isChecked)
            p.edit()
                .putInt(PREF_LIST + "f1", first.selectedItemPosition + 1)
                .putInt(PREF_LIST + "f2", second.selectedItemPosition)
                .putInt(PREF_LIST + "f3", third.selectedItemPosition)
                .putBoolean(PREF_LIST + "year", year.isChecked)
                .putBoolean(PREF_LIST + "trackOrder", o.trackOrder)
                .putString(PREF_LIST + "art", o.art.name)
                .putBoolean(PREF_LIST + "albumArtist", o.albumArtist)
                .apply()
            dialog.dismiss()
            runMusicList(o)
        }
    }
    dialog.show()
}

private fun MainActivity.runMusicList(o: MusicLists.Options) {
    log("\nMaking a list: ${o.format}" + (if (o.art != MusicLists.Art.ALL) ", ${o.art.label}" else "") + "…")
    val connected = usbManager.deviceList.values.any { AppleUsbTransport.isApple(it) && AppleUsbTransport.findMuxInterface(it) != null }
    if (connected) withDevice { device ->
        runOnDevice(device) { mux, lockdown ->
            withService(mux, lockdown, AfcClient.SERVICE) { s ->
                val db = libraryCopy(AfcClient(s), "list") ?: run { log("No music library found on the device."); return@withService }
                writeMusicList(db, o, lockdown.deviceName)
            }
        }
    } else {
        if (loadedLibraryDevice() == null && !java.io.File(filesDir, "libcache").isDirectory) {
            log("Connect the iPod, or load the music library first (Load, under the Library header)."); return
        }
        busy = true
        Thread {
            try {
                // Copying the ~180 MB loaded library takes a moment: off the main thread.
                val db = loadedLibraryCopyOffline("list")
                if (db == null) log("Connect the iPod, or load the music library first (Load, under the Library header).")
                else writeMusicList(db, o, loadedLibraryDevice() ?: "iPod")
            } catch (e: Exception) {
                log("ERROR: ${e.javaClass.simpleName}: ${e.message}")
            } finally {
                runOnUiThread { busy = false }
            }
        }.start()
    }
}

private fun MainActivity.writeMusicList(dbFile: File, o: MusicLists.Options, device: String) {
    val covered = HashSet<Long>()
    val tracks: List<MusicLibrary.Track>
    try {
        android.database.sqlite.SQLiteDatabase.openDatabase(dbFile.path, null, // our private copy
            android.database.sqlite.SQLiteDatabase.OPEN_READWRITE or android.database.sqlite.SQLiteDatabase.NO_LOCALIZED_COLLATORS).use { db ->
            tracks = MusicLibrary(AndroidSqlDb(db)).load().filter { it.kind == MusicLibrary.Kind.MUSIC }
            if (o.art != MusicLists.Art.ALL) db.rawQuery("SELECT item_pid FROM item_extra WHERE artwork_cache_id > 0", null).use { c ->
                while (c.moveToNext()) covered += c.getLong(0)
            }
        }
    } finally {
        dbFile.parentFile?.deleteRecursively()
    }
    val result = MusicLists.build(tracks, covered, o)
    if (result.rows.isEmpty()) { log("Nothing to list (${tracks.size} songs, none ${o.art.label})."); return }
    val what = o.format + when (o.art) {
        MusicLists.Art.ALL -> ""
        MusicLists.Art.WITH -> ", with art"
        MusicLists.Art.WITHOUT -> ", missing art"
    }
    val base = IpaSaver.clean("Music List ($what) ($device)-${fileStamp()}")
    val saver = IpaSaver(this)
    for ((ext, body) in listOf("txt" to result.text(), "csv" to result.csv())) {
        val t = saver.create("$base.$ext", LISTS_SUBFOLDER)
        try {
            t.stream.write(body.toByteArray(Charsets.UTF_8))
            t.commit()
            log("Saved ${t.location} ✓")
        } catch (e: Exception) {
            t.discard()
            throw e
        }
    }
    log("${"%,d".format(result.rows.size)} line${if (result.rows.size == 1) "" else "s"} from ${"%,d".format(tracks.size)} songs.")
}

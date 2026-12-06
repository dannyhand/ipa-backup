package us.dannyhand.ipabackup

import android.hardware.usb.UsbDevice
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import us.dannyhand.ipabackup.afc.AfcClient
import us.dannyhand.ipabackup.housearrest.HouseArrest
import us.dannyhand.ipabackup.instproxy.InstallationProxy
import us.dannyhand.ipabackup.music.AppLists
import us.dannyhand.ipabackup.music.AppLists.Field
import us.dannyhand.ipabackup.plist.Plist

// Back Up Apps › Save a list of these apps: title, publisher, version and package name in any order, as .txt
// and .csv. The publisher is the App Store's "artistName" in each app's iTunesMetadata.plist, read only when
// that column is chosen (over AFC2 when the device is jailbroken, otherwise through each app's container).

private const val PREF_APPLIST = "appList."

internal fun MainActivity.startAppList(device: UsbDevice, apps: List<InstallationProxy.App>) {
    val density = resources.displayMetrics.density
    val pad = (20 * density).toInt()
    val names = listOf("—") + Field.values().map { it.label }
    val p = prefs
    val defaults = intArrayOf(1, 3, 0, 0) // Title - Version
    val spinners = (0 until 4).map { i ->
        val choices = if (i == 0) names.drop(1) else names
        Spinner(this).apply {
            adapter = ArrayAdapter(this@startAppList, android.R.layout.simple_spinner_dropdown_item, choices)
            val saved = p.getInt(PREF_APPLIST + "f$i", defaults[i])
            setSelection((if (i == 0) saved - 1 else saved).coerceIn(0, choices.size - 1))
        }
    }
    val preview = TextView(this).apply { textSize = 15f; setPadding(0, pad / 3, 0, pad / 3) }
    fun position(i: Int) = if (i == 0) spinners[0].selectedItemPosition + 1 else spinners[i].selectedItemPosition
    fun fields(): List<Field>? {
        val picked = (0 until 4).map(::position).filter { it > 0 }.map { Field.values()[it - 1] }
        return picked.takeIf { it.toSet().size == it.size }
    }
    fun refresh() {
        val f = fields()
        preview.text = if (f == null) "Each column can only be used once." else "Each line: " + f.joinToString(" - ") { it.label }
    }
    val listener = object : android.widget.AdapterView.OnItemSelectedListener {
        override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: android.view.View?, position: Int, id: Long) = refresh()
        override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = refresh()
    }
    spinners.forEach { it.onItemSelectedListener = listener }
    fun note(s: String) = TextView(this).apply { text = s; setPadding(0, pad / 2, 0, 0); alpha = 0.8f }
    val view = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(pad, pad / 2, pad, 0)
        addView(note("Columns, in order"))
        // Two rows of two: the labels are too long for four across.
        for (pair in spinners.chunked(2)) addView(LinearLayout(this@startAppList).apply {
            orientation = LinearLayout.HORIZONTAL
            pair.forEach { addView(it, LinearLayout.LayoutParams(0, -2, 1f)) }
        })
        addView(preview)
        addView(note("${apps.size} apps. Publisher is read from each app's App Store information, which takes a little longer. " +
            "Saved as a .txt and a .csv in Download/IPA Backup/$LISTS_SUBFOLDER/."))
    }
    val dialog = MaterialAlertDialogBuilder(this)
        .setTitle("List Apps")
        .setView(view)
        .setPositiveButton("Save", null)
        .setNegativeButton("Back") { _, _ -> showPicker(device, apps) }
        .create()
    dialog.setOnShowListener {
        refresh()
        dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener {
            val f = fields() ?: return@setOnClickListener
            p.edit().apply { (0 until 4).forEach { putInt(PREF_APPLIST + "f$it", position(it)) } }.apply()
            dialog.dismiss()
            saveAppList(device, apps, AppLists.Options(f))
        }
    }
    dialog.show()
}

private fun MainActivity.saveAppList(device: UsbDevice, apps: List<InstallationProxy.App>, o: AppLists.Options) {
    log("\nMaking a list of ${apps.size} apps: ${o.format}…")
    fun write(publishers: Map<String, String>, deviceName: String) {
        val rows = apps.map { AppLists.App(it.name, publishers[it.bundleId], it.version, it.bundleId) }
        val result = AppLists.build(rows, o)
        val base = IpaSaver.clean("App List (${o.format}) ($deviceName)-${fileStamp()}")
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
        log("${result.rows.size} apps listed.")
    }
    if (Field.PUBLISHER !in o.fields) {
        Thread {
            try { write(emptyMap(), ui.device?.substringBefore(" · ")?.ifBlank { null } ?: "iPod") }
            catch (e: Exception) { log("ERROR: ${e.javaClass.simpleName}: ${e.message}") }
        }.start()
        return
    }
    runOnDevice(device) { mux, lockdown ->
        write(readPublishers(mux, lockdown, apps), lockdown.deviceName)
    }
}

/** Publisher (iTunesMetadata.plist "artistName") by bundle ID, for the apps that have App Store information. */
private fun MainActivity.readPublishers(mux: us.dannyhand.ipabackup.mux.UsbMux, lockdown: MainActivity.DeviceSession,
                                        apps: List<InstallationProxy.App>): Map<String, String> {
    log("Reading each app's publisher…")
    val out = HashMap<String, String>()
    fun publisherOf(bytes: ByteArray?): String? = bytes?.let {
        runCatching { (Plist.parse(it) as? Map<*, *>)?.get("artistName") as? String }.getOrNull()?.trim()?.ifEmpty { null }
    }
    // Jailbroken: read each app folder's iTunesMetadata.plist directly.
    val afc2 = tryAfc2(mux, lockdown)
    if (afc2 != null) afc2.use {
        val afc = AfcClient(afc2)
        for ((i, a) in apps.withIndex()) {
            progress(i.toLong(), apps.size.toLong(), "Publishers")
            val dir = a.container ?: continue
            val bytes = runCatching { java.io.ByteArrayOutputStream().also { afc.copyFile("$dir/iTunesMetadata.plist", it) }.toByteArray() }.getOrNull()
            publisherOf(bytes)?.let { out[a.bundleId] = it }
        }
        log("Found the publisher of ${out.size} of ${apps.size} apps (the rest have no App Store information).")
        return out
    }
    // Otherwise each app's own container, one connection each.
    for ((i, a) in apps.withIndex()) {
        progress(i.toLong(), apps.size.toLong(), "Publishers")
        val bytes = runCatching {
            withService(mux, lockdown, HouseArrest.SERVICE) { s ->
                HouseArrest.vendContainer(s, a.bundleId)
                java.io.ByteArrayOutputStream().also { AfcClient(s).copyFile("/iTunesMetadata.plist", it) }.toByteArray()
            }
        }.getOrNull()
        publisherOf(bytes)?.let { out[a.bundleId] = it }
    }
    log("Found the publisher of ${out.size} of ${apps.size} apps (the rest have no App Store information).")
    return out
}

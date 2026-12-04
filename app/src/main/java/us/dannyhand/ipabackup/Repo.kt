package us.dannyhand.ipabackup

import android.hardware.usb.UsbDevice
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import us.dannyhand.ipabackup.afc.AfcClient

// Tools › Add Moist Repo. Nothing over USB can open Safari on the device, so instead of the repo's web page this
// adds the repo to Cydia directly: an APT source file of its own in /etc/apt/sources.list.d (over AFC2). Cydia
// lists sources from every file there and only rewrites its own cydia.list, so the entry stays until removed here.

internal const val MOIST_REPO_URL = "http://cydia.dannyhand.us/"
private const val SOURCES_DIR = "/private/etc/apt/sources.list.d"
private const val MOIST_LIST = "$SOURCES_DIR/moist.list"

internal fun MainActivity.startAddRepo(device: UsbDevice) {
    log("\nAdding the Moist repo to Cydia…")
    var offerRemove = false
    runOnDevice(device, after = { if (offerRemove) runOnUiThread { confirmRemoveRepo(device) } }) { mux, lockdown ->
        val stream = tryAfc2(mux, lockdown) ?: run {
            log("This needs a jailbroken device with AFC2 (\"Apple File Conduit 2\" from Cydia).")
            return@runOnDevice
        }
        stream.use {
            val afc = AfcClient(stream)
            fun exists(p: String) = runCatching { afc.stat(p) }.isSuccess
            if (!exists("/Applications/Cydia.app")) { log("Cydia isn't installed on this device."); return@runOnDevice }
            if (exists(MOIST_LIST)) {
                log("The Moist repo is already in Cydia's sources.")
                offerRemove = true
                return@runOnDevice
            }
            // Already added by hand in Cydia (it keeps those in cydia.list)?
            val lists = runCatching { afc.readDir(SOURCES_DIR) }.getOrDefault(emptyList()).filter { it.endsWith(".list") }
            for (name in lists) {
                val text = runCatching {
                    java.io.ByteArrayOutputStream().also { afc.copyFile("$SOURCES_DIR/$name", it) }.toString(Charsets.UTF_8.name())
                }.getOrDefault("")
                if (text.contains("cydia.dannyhand.us", ignoreCase = true)) {
                    log("The Moist repo is already in Cydia's sources (in $name). Nothing to do.")
                    return@runOnDevice
                }
            }
            runCatching { afc.makeDir(SOURCES_DIR) }
            val line = "deb $MOIST_REPO_URL ./\n".toByteArray()
            afc.writeFile(MOIST_LIST, line.inputStream(), line.size.toLong())
            log("Added ✓ Open Cydia and go to Sources › Refresh (or pull down to refresh) to load the Moist repo's packages.")
        }
    }
}

private fun MainActivity.confirmRemoveRepo(device: UsbDevice) {
    MaterialAlertDialogBuilder(this)
        .setTitle("Moist Repo")
        .setMessage("The Moist repo is already in Cydia's sources. Remove it?")
        .setPositiveButton("Remove") { _, _ -> runRemoveRepo(device) }
        .setNegativeButton("Keep", null)
        .show()
}

private fun MainActivity.runRemoveRepo(device: UsbDevice) {
    log("\nRemoving the Moist repo from Cydia…")
    runOnDevice(device) { mux, lockdown ->
        val stream = tryAfc2(mux, lockdown) ?: run { log("AFC2 isn't available."); return@runOnDevice }
        stream.use {
            AfcClient(stream).remove(MOIST_LIST)
            log("Removed ✓ Cydia drops it at the next refresh.")
        }
    }
}

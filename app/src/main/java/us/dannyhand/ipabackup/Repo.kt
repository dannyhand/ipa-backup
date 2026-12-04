package us.dannyhand.ipabackup

import android.hardware.usb.UsbDevice
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import us.dannyhand.ipabackup.afc.AfcClient

// Tools › Moist Repo: add the repo to Cydia or remove it again. Nothing over USB can open Safari on the device,
// so instead of the repo's web page this adds the repo to Cydia directly: an APT source file of its own in
// /etc/apt/sources.list.d (over AFC2). Cydia lists sources from every file there and only rewrites its own
// cydia.list, so the entry stays until removed here.

internal const val MOIST_REPO_URL = "http://cydia.dannyhand.us/"
private const val SOURCES_DIR = "/private/etc/apt/sources.list.d"
private const val MOIST_LIST = "$SOURCES_DIR/moist.list"

internal fun MainActivity.showRepoMenu(device: UsbDevice) {
    val actions = listOf(
        "Add Moist Repo to Cydia" to { startAddRepo(device) },
        "Remove Moist Repo from Cydia" to { runRemoveRepo(device) },
    )
    MaterialAlertDialogBuilder(this)
        .setTitle("Moist Repo")
        .setItems(actions.map { it.first }.toTypedArray()) { _, which -> actions[which].second() }
        .setNegativeButton("Cancel", null)
        .show()
}

/** The other source files (besides ours) that list the repo, e.g. cydia.list when it was added in Cydia. */
private fun otherListsWithRepo(afc: AfcClient): List<String> =
    runCatching { afc.readDir(SOURCES_DIR) }.getOrDefault(emptyList())
        .filter { it.endsWith(".list") && "$SOURCES_DIR/$it" != MOIST_LIST }
        .filter { name ->
            runCatching {
                java.io.ByteArrayOutputStream().also { afc.copyFile("$SOURCES_DIR/$name", it) }.toString(Charsets.UTF_8.name())
            }.getOrDefault("").contains("cydia.dannyhand.us", ignoreCase = true)
        }

private fun MainActivity.startAddRepo(device: UsbDevice) {
    log("\nAdding the Moist repo to Cydia…")
    runOnDevice(device) { mux, lockdown ->
        val stream = tryAfc2(mux, lockdown) ?: run {
            log("This needs a jailbroken device with AFC2 (\"Apple File Conduit 2\" from Cydia).")
            return@runOnDevice
        }
        stream.use {
            val afc = AfcClient(stream)
            fun exists(p: String) = runCatching { afc.stat(p) }.isSuccess
            if (!exists("/Applications/Cydia.app")) { log("Cydia isn't installed on this device."); return@runOnDevice }
            if (exists(MOIST_LIST)) { log("The Moist repo is already in Cydia's sources. Nothing to do."); return@runOnDevice }
            val others = otherListsWithRepo(afc)
            if (others.isNotEmpty()) {
                log("The Moist repo is already in Cydia's sources (in ${others.joinToString()}). Nothing to do.")
                return@runOnDevice
            }
            runCatching { afc.makeDir(SOURCES_DIR) }
            val line = "deb $MOIST_REPO_URL ./\n".toByteArray()
            afc.writeFile(MOIST_LIST, line.inputStream(), line.size.toLong())
            log("Added ✓ Open Cydia and go to Sources › Refresh (or pull down to refresh) to load the Moist repo's packages.")
        }
    }
}

private fun MainActivity.runRemoveRepo(device: UsbDevice) {
    log("\nRemoving the Moist repo from Cydia…")
    runOnDevice(device) { mux, lockdown ->
        val stream = tryAfc2(mux, lockdown) ?: run {
            log("This needs a jailbroken device with AFC2 (\"Apple File Conduit 2\" from Cydia).")
            return@runOnDevice
        }
        stream.use {
            val afc = AfcClient(stream)
            val ours = runCatching { afc.stat(MOIST_LIST) }.isSuccess
            if (ours) {
                afc.remove(MOIST_LIST)
                log("Removed ✓ Open Cydia and refresh Sources; the Moist repo and its packages drop off the list " +
                    "(packages already installed stay installed).")
            }
            val others = otherListsWithRepo(afc)
            if (others.isNotEmpty()) log("The Moist repo is also listed in ${others.joinToString()}, which Cydia manages itself " +
                "(it was added in Cydia). Remove that one in Cydia: Sources › Edit, then delete it.")
            else if (!ours) log("The Moist repo isn't in Cydia's sources. Nothing to do.")
        }
    }
}

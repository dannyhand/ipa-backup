package us.dannyhand.ipabackup

import android.hardware.usb.UsbDevice
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import us.dannyhand.ipabackup.afc.AfcClient
import us.dannyhand.ipabackup.diag.DiagnosticsRelay
import us.dannyhand.ipabackup.jailbreak.DebInfo
import us.dannyhand.ipabackup.jailbreak.Dpkg

// Installing Cydia packages (.deb) on a jailbroken device, AppSync Unified included.
//
// There's no shell over USB, so the app uses Cydia's own AutoInstall: a .deb copied (over AFC2) into
// /var/root/Media/Cydia/AutoInstall is installed with dpkg when the device starts up, including its install
// scripts, and then shows in Cydia like any other package. Rootless jailbreaks (iOS 15+, /var/jb) use Sileo/
// Zebra without AutoInstall, so only classic "rootful" (iphoneos-arm) packages are supported.

internal const val AUTOINSTALL_DIR = "/var/root/Media/Cydia/AutoInstall"
internal const val APPSYNC_ASSET = "appsync/ai.akemi.appsyncunified_116.0_iphoneos-arm.deb"
internal const val APPSYNC_ID = "ai.akemi.appsyncunified"

/** A package that comes with the app (in assets/). */
internal class BundledPackage(val id: String, val name: String, val version: String, val asset: String)

/** What the device has, read before offering an install. */
internal class PackageState(
    val ios: String,
    val installed: Map<String, Dpkg.Package>,
    val pending: List<String>,
    val problem: String?,
)

internal fun MainActivity.startPackages(device: UsbDevice) {
    log("\nChecking Cydia packages on the device…")
    var state: PackageState? = null
    runOnDevice(device, after = { state?.let { s -> runOnUiThread { showPackagesMenu(device, s) } } }) { mux, lockdown ->
        val ios = lockdown.value("ProductVersion", null) as? String ?: "?"
        val stream = tryAfc2(mux, lockdown) ?: run {
            log("Installing packages needs a jailbroken device with AFC2 (\"Apple File Conduit 2\" from Cydia).")
            return@runOnDevice
        }
        stream.use {
            val afc = AfcClient(stream)
            fun exists(p: String) = runCatching { afc.stat(p) }.isSuccess
            val problem = when {
                exists("/var/jb") && !exists("/Applications/Cydia.app") ->
                    "This device uses a rootless jailbreak, which has no Cydia AutoInstall. Install packages with Sileo or Zebra instead."
                !exists("/Applications/Cydia.app") -> "Cydia isn't installed on this device."
                else -> null
            }
            val status = runCatching {
                java.io.ByteArrayOutputStream().also { afc.copyFile(Dpkg.STATUS, it) }.toString("UTF-8")
            }.getOrDefault("")
            val installed = Dpkg.parseStatus(status).associateBy { it.id }
            val pending = runCatching { afc.readDir(AUTOINSTALL_DIR) }.getOrDefault(emptyList()).filter { it.endsWith(".deb") }
            state = PackageState(ios, installed, pending, problem)
            installed[APPSYNC_ID]?.let { log("AppSync Unified ${it.version} is installed ✓") }
            if (pending.isNotEmpty()) log("Waiting to be installed at the next restart: ${pending.joinToString()}")
        }
    }
}

internal fun MainActivity.showPackagesMenu(device: UsbDevice, s: PackageState) {
    if (s.problem != null) {
        MaterialAlertDialogBuilder(this).setTitle("Install Packages").setMessage(s.problem).setPositiveButton("OK", null).show()
        return
    }
    // Packages bundled with the app, newest first in the menu after AppSync.
    val bundled = listOf(
        BundledPackage(APPSYNC_ID, "AppSync Unified", "116.0", APPSYNC_ASSET),
        BundledPackage("mobileterminal-applesdk", "MobileTerminal", "520-2", "mobileterminal/MobileTerminal_520-2_iphoneos-arm.deb"),
    )
    val asu = s.installed[APPSYNC_ID]
    val actions = bundled.map { b ->
        val cur = s.installed[b.id]
        val label = when {
            cur == null -> "Install ${b.name} ${b.version}"
            versionOk(cur.version, ">>", b.version) -> "Install ${b.name} ${b.version} (older than the installed ${cur.version})"
            else -> "Reinstall ${b.name} ${b.version} (installed: ${cur.version})"
        }
        label to {
            val bytes = assets.open(b.asset).use { it.readBytes() }
            confirmPackage(device, s, b.asset.substringAfterLast('/'), bytes)
        }
    } + listOf(
        "Install a .deb from this phone…" to { pendingDebDevice = device to s; pickDeb.launch(arrayOf("application/vnd.debian.binary-package", "application/octet-stream", "*/*")) },
    )
    // A message and a list can't share an AlertDialog (the message hides the list), so this is a custom view.
    val pad = (24 * resources.displayMetrics.density).toInt()
    lateinit var dialog: androidx.appcompat.app.AlertDialog
    val body = android.widget.LinearLayout(this).apply {
        orientation = android.widget.LinearLayout.VERTICAL
        setPadding(pad, pad / 3, pad, 0)
        addView(android.widget.TextView(this@showPackagesMenu).apply {
            textSize = 14f
            text = "Packages are copied to Cydia's AutoInstall folder and installed when the device restarts." +
                (if (asu != null) "\n\nInstalled now: AppSync Unified ${asu.version}." else "") +
                (s.installed["mobileterminal-applesdk"]?.let { "\nInstalled now: MobileTerminal ${it.version}." } ?: "") +
                (if (s.pending.isNotEmpty()) "\n\nAlready waiting for a restart: ${s.pending.joinToString()}" else "")
            setPadding(0, 0, 0, pad / 3)
        })
        for ((label, action) in actions) addView(com.google.android.material.button.MaterialButton(
            this@showPackagesMenu, null, com.google.android.material.R.attr.borderlessButtonStyle).apply {
            text = label
            isAllCaps = false
            gravity = android.view.Gravity.START or android.view.Gravity.CENTER_VERTICAL
            setOnClickListener { dialog.dismiss(); action() }
        })
    }
    dialog = MaterialAlertDialogBuilder(this)
        .setTitle("Install Packages")
        .setView(body)
        .setNegativeButton("Close", null)
        .show()
}

/** Shows what the package is and anything that would stop dpkg installing it, then copies it over. */
internal fun MainActivity.confirmPackage(device: UsbDevice, s: PackageState, fileName: String, deb: ByteArray) {
    val info = DebInfo.read(deb)
    if (info == null) {
        log("$fileName doesn't look like a Cydia package (.deb).")
        return
    }
    val id = info["Package"] ?: "?"
    val name = info["Name"] ?: id
    val version = info["Version"] ?: "?"
    val warnings = ArrayList<String>()
    val arch = info["Architecture"]
    if (arch == "iphoneos-arm64") warnings += "This is a rootless (iphoneos-arm64) package for iOS 15+ jailbreaks; it won't install with Cydia on this device."
    else if (arch != null && arch != "iphoneos-arm" && arch != "all") warnings += "Architecture \"$arch\" isn't for iOS devices."
    s.installed[id]?.let { cur ->
        if (versionOk(cur.version, ">>", version)) warnings += "Version ${cur.version} is installed now, which is newer; this replaces it with $version."
    }
    val conflicts = DebInfo.ids(info["Conflicts"]).filter { it in s.installed && it != id }
    if (conflicts.isNotEmpty()) warnings += "Conflicts with installed ${conflicts.joinToString { s.installed[it]!!.name }}: remove ${if (conflicts.size == 1) "it" else "them"} in Cydia first, or the install fails."
    // Depends: each comma group needs one alternative installed. "firmware" is a virtual package for the iOS version.
    val missing = (info["Pre-Depends"].orEmpty() + "," + info["Depends"].orEmpty()).split(',').map { g -> DebInfo.ids(g) }.filter { alts ->
        alts.isNotEmpty() && alts.none { it in s.installed || it == "firmware" }
    }.map { it.first() }
    if (missing.isNotEmpty()) warnings += "Needs ${missing.joinToString()}, which ${if (missing.size == 1) "isn't" else "aren't"} installed; install from Cydia first or this one won't install."
    val firmware = Regex("""firmware \((>=|<=|<<|>>|=)\s*([0-9.]+)\)""").findAll(info["Pre-Depends"].orEmpty() + "," + info["Depends"].orEmpty())
        .filter { m -> !versionOk(s.ios, m.groupValues[1], m.groupValues[2]) }.map { it.value }.toList()
    if (firmware.isNotEmpty()) warnings += "Made for other iOS versions (${firmware.joinToString()}); this device has iOS ${s.ios}."
    MaterialAlertDialogBuilder(this)
        .setTitle("Install $name $version?")
        .setMessage((info["Description"]?.lineSequence()?.firstOrNull()?.let { "$it\n\n" } ?: "") +
            (if (warnings.isNotEmpty()) warnings.joinToString("\n\n") { "⚠ $it" } + "\n\n" else "") +
            "It's copied to Cydia's AutoInstall folder and installed when the device restarts. " +
            "Then it shows in Cydia, where it can be removed like any other package.")
        .setPositiveButton("Copy and restart") { _, _ -> runInstallPackage(device, fileName, deb, name, restart = true) }
        .setNeutralButton("Copy only") { _, _ -> runInstallPackage(device, fileName, deb, name, restart = false) }
        .setNegativeButton("Cancel", null)
        .show()
}

/** Compares dotted version numbers for a firmware (iOS version) dependency. */
internal fun versionOk(have: String, op: String, want: String): Boolean {
    fun parts(v: String) = v.split(Regex("[^0-9]+")).filter { it.isNotEmpty() }.map { it.toIntOrNull() ?: 0 }
    val a = parts(have); val b = parts(want)
    var c = 0
    for (i in 0 until maxOf(a.size, b.size)) { c = (a.getOrElse(i) { 0 }).compareTo(b.getOrElse(i) { 0 }); if (c != 0) break }
    return when (op) { ">=" -> c >= 0; "<=" -> c <= 0; ">>" -> c > 0; "<<" -> c < 0; else -> c == 0 }
}

internal fun MainActivity.runInstallPackage(device: UsbDevice, fileName: String, deb: ByteArray, name: String, restart: Boolean) {
    log("\nCopying $name to Cydia's AutoInstall folder…")
    runOnDevice(device) { mux, lockdown ->
        val stream = tryAfc2(mux, lockdown) ?: run { log("AFC2 isn't available."); return@runOnDevice }
        stream.use {
            val afc = AfcClient(stream)
            afc.makeDir(AUTOINSTALL_DIR)
            val safe = fileName.replace('/', '_').let { if (it.endsWith(".deb")) it else "$it.deb" }
            afc.writeFile("$AUTOINSTALL_DIR/$safe", deb.inputStream(), deb.size.toLong())
            log("Copied to $AUTOINSTALL_DIR/$safe ✓")
        }
        if (!restart) { log("It's installed the next time the device restarts."); return@runOnDevice }
        runCatching { withService(mux, lockdown, DiagnosticsRelay.SERVICE) { DiagnosticsRelay(it).restart() } }
            .onSuccess { log("Restarting. Cydia installs it during startup. Open Install Packages again afterwards to check " +
                "(if it isn't installed yet, restart once more: sometimes it takes two).") }
            .onFailure { log("Couldn't restart (${it.message}); restart the device to install it.") }
    }
}

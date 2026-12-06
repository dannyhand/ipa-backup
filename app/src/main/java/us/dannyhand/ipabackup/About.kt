package us.dannyhand.ipabackup

import android.text.method.LinkMovementMethod
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.text.HtmlCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder

internal const val AUTHOR_URL = "https://dannyhand.us"
internal const val REPO_URL = "https://github.com/dannyhand/ipa-backup"

/** About: version, author with a link to dannyhand.us, and the GitHub repository. */
internal fun MainActivity.showAbout() {
    val version = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull() ?: ""
    val pad = (24 * resources.displayMetrics.density).toInt()
    fun line(html: String, size: Float, top: Int = 0) = TextView(this).apply {
        text = HtmlCompat.fromHtml(html, HtmlCompat.FROM_HTML_MODE_COMPACT)
        textSize = size
        movementMethod = LinkMovementMethod.getInstance()
        setPadding(0, top, 0, 0)
    }
    val body = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(pad, pad / 2, pad, 0)
        addView(line("Version $version", 14f))
        addView(line("by Danny Hand", 16f, pad / 2))
        addView(line("<a href=\"$AUTHOR_URL\">dannyhand.us</a>", 15f, pad / 6))
        addView(line("<a href=\"$REPO_URL\">github.com/dannyhand/ipa-backup</a>", 15f, pad / 2))
        val status = line("", 14f, pad / 6).apply { visibility = android.view.View.GONE }
        addView(com.google.android.material.button.MaterialButton(this@showAbout, null,
                com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = "Check for Updates"
            layoutParams = LinearLayout.LayoutParams(-2, -2).apply { topMargin = pad / 2 }
            setOnClickListener { btn -> checkForUpdates(version, status, btn) }
        })
        addView(status)
    }
    MaterialAlertDialogBuilder(this)
        .setTitle("IPA Backup")
        .setView(body)
        .setPositiveButton("OK", null)
        .show()
}

private const val RELEASES_API = "https://api.github.com/repos/dannyhand/ipa-backup/releases"

/** Asks GitHub for the newest release; if it's newer than [current], offers to open its page. */
private fun MainActivity.checkForUpdates(current: String, status: TextView, button: android.view.View) {
    button.isEnabled = false
    status.visibility = android.view.View.VISIBLE
    status.text = "Checking…"
    Thread {
        val result = runCatching { newestRelease() }
        runOnUiThread {
            button.isEnabled = true
            if (isFinishing) return@runOnUiThread
            result.onFailure { status.text = "Couldn't check: ${it.message ?: it.javaClass.simpleName}" }
            result.onSuccess { r ->
                when {
                    r == null -> status.text = "No releases found on GitHub."
                    us.dannyhand.ipabackup.util.Versions.isNewer(r.first, current) -> {
                        status.text = "${r.first} is available."
                        MaterialAlertDialogBuilder(this)
                            .setTitle("Update Available")
                            .setMessage("${r.first.removePrefix("v")} is available (you have $current). Open the release page to download it?")
                            .setPositiveButton("Open") { _, _ ->
                                runCatching { startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(r.second))) }
                            }
                            .setNegativeButton("Later", null)
                            .show()
                    }
                    else -> status.text = "You have the latest version (newest release: ${r.first.removePrefix("v")})."
                }
            }
        }
    }.start()
}

/** (tag, release page) of the newest published release, ignoring drafts and pre-releases; null if there's none. */
private fun newestRelease(): Pair<String, String>? {
    val conn = (java.net.URL("$RELEASES_API?per_page=30").openConnection() as java.net.HttpURLConnection).apply {
        connectTimeout = 10_000
        readTimeout = 10_000
        setRequestProperty("Accept", "application/vnd.github+json")
        setRequestProperty("User-Agent", "IPA-Backup-Android")
    }
    try {
        if (conn.responseCode != 200) throw java.io.IOException("GitHub answered ${conn.responseCode}")
        val arr = org.json.JSONArray(conn.inputStream.bufferedReader().use { it.readText() })
        var best: Pair<String, String>? = null
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            if (o.optBoolean("draft") || o.optBoolean("prerelease")) continue
            val tag = o.optString("tag_name")
            if (tag.isBlank()) continue
            if (us.dannyhand.ipabackup.util.Versions.compare(tag, "0") == null) continue
            if (best == null || us.dannyhand.ipabackup.util.Versions.isNewer(tag, best.first)) best = tag to o.optString("html_url", "$REPO_URL/releases")
        }
        return best
    } finally {
        conn.disconnect()
    }
}

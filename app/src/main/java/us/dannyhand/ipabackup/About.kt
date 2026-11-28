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
    }
    MaterialAlertDialogBuilder(this)
        .setTitle("IPA Backup")
        .setView(body)
        .setPositiveButton("OK", null)
        .show()
}

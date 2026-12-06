package us.dannyhand.ipabackup.music

/** Back Up Apps › List: installed apps as text lines and CSV, columns in any order. Pure (no Android). */
object AppLists {
    enum class Field(val label: String) { TITLE("Title"), PUBLISHER("Publisher"), VERSION("Version"), PACKAGE("Package Name") }

    /** One app; [publisher] is null when the app has no App Store information (e.g. installed from Cydia). */
    data class App(val title: String, val publisher: String?, val version: String, val packageName: String)

    data class Options(val fields: List<Field>, val separator: String = " - ") {
        init { require(fields.isNotEmpty() && fields.size <= 4 && fields.toSet().size == fields.size) }
        val format get() = fields.joinToString(separator) { it.label }
    }

    class Result(val rows: List<List<String>>, val options: Options) {
        fun text(): String = rows.joinToString("\n", postfix = if (rows.isEmpty()) "" else "\n") { it.joinToString(options.separator) }
        fun csv(): String {
            val sb = StringBuilder("\uFEFF")
            sb.append(options.fields.joinToString(",") { MusicLists.csvCell(it.label) }).append("\r\n")
            for (r in rows) sb.append(r.joinToString(",") { MusicLists.csvCell(it) }).append("\r\n")
            return sb.toString()
        }
    }

    fun build(apps: List<App>, o: Options): Result {
        val rows = apps.map { a ->
            o.fields.map { f ->
                when (f) {
                    Field.TITLE -> MusicLists.clean(a.title, a.packageName)
                    Field.PUBLISHER -> MusicLists.clean(a.publisher ?: "", "Unknown Publisher")
                    Field.VERSION -> MusicLists.clean(a.version, "?")
                    Field.PACKAGE -> MusicLists.clean(a.packageName, "?")
                }
            }
        }
        var cmp: Comparator<List<String>> = compareBy { it[0].lowercase() }
        for (i in 1 until o.fields.size) cmp = cmp.thenBy { it[i].lowercase() }
        val seen = HashSet<List<String>>()
        return Result(rows.sortedWith(cmp).filter { r -> seen.add(r.map { it.lowercase() }) }, o)
    }
}

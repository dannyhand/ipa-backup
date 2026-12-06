package us.dannyhand.ipabackup.music

/**
 * Library › List: the music library as a plain list of artists, albums and songs in any combination and order
 * ("Artist - Album", "Song - Artist - Album", …), as text lines and as CSV. Pure (no Android) so it's testable.
 */
object MusicLists {
    enum class Field(val label: String) { ARTIST("Artist"), ALBUM("Album"), SONG("Song") }
    enum class Art(val label: String) { ALL("all songs"), WITH("with album art"), WITHOUT("missing album art") }

    data class Options(
        /** One to three fields, no repeats, in the order they're written. */
        val fields: List<Field>,
        /** "(Year)" after album titles (and a Year column in the CSV). */
        val year: Boolean = false,
        /** Songs in track order within their album instead of alphabetically. */
        val trackOrder: Boolean = false,
        val art: Art = Art.ALL,
        /** Use the album artist (when set) as the artist, so "feat." songs don't split an album over several artists. */
        val albumArtist: Boolean = true,
        val separator: String = " - ",
    ) {
        init {
            require(fields.isNotEmpty() && fields.size <= 3 && fields.toSet().size == fields.size)
        }
        /** e.g. "Artist - Album" */
        val format get() = fields.joinToString(separator) { it.label }
    }

    /** One line of the list. [year] is the album's year (0 if unknown or not wanted). */
    data class Row(val values: Map<Field, String>, val year: Int)

    class Result(val rows: List<Row>, val options: Options) {
        fun text(): String = rows.joinToString("\n", postfix = if (rows.isEmpty()) "" else "\n") { r ->
            options.fields.joinToString(options.separator) { f ->
                val v = r.values.getValue(f)
                if (f == Field.ALBUM && options.year && r.year > 0) "$v (${r.year})" else v
            }
        }

        fun csv(): String {
            val headers = options.fields.flatMap { if (it == Field.ALBUM && options.year) listOf(it.label, "Year") else listOf(it.label) }
            val sb = StringBuilder("\uFEFF") // so Excel reads it as UTF-8
            sb.append(headers.joinToString(",") { csvCell(it) }).append("\r\n")
            for (r in rows) {
                val cells = options.fields.flatMap { f ->
                    val v = r.values.getValue(f)
                    if (f == Field.ALBUM && options.year) listOf(v, if (r.year > 0) r.year.toString() else "") else listOf(v)
                }
                sb.append(cells.joinToString(",") { csvCell(it) }).append("\r\n")
            }
            return sb.toString()
        }
    }

    /**
     * One CSV cell. Commas, quotes and spaces at the ends are quoted. A value starting with = + - or @ gets a
     * leading apostrophe: spreadsheets would otherwise run it as a formula (Excel and Sheets hide the apostrophe).
     */
    fun csvCell(s: String): String {
        val v = if (s.isNotEmpty() && s[0] in "=+-@") "'$s" else s
        return if (v.any { it == ',' || it == '"' || it == '\n' || it == '\r' } || v != v.trim()) "\"" + v.replace("\"", "\"\"") + "\"" else v
    }

    /**
     * A tag as one clean line: line breaks, tabs and other control characters become spaces (a line break in a
     * title would otherwise split it over two lines of the .txt), runs of spaces collapse, and the ends are trimmed.
     * Letters of any language, accents, symbols and emoji are kept as they are (the files are UTF-8).
     */
    fun clean(s: String, fallback: String): String =
        s.map { if (Character.isISOControl(it) || it == '\u2028' || it == '\u2029') ' ' else it }.joinToString("")
            .replace(Regex(" {2,}"), " ").trim().ifEmpty { fallback }

    /** Builds the list from the library's songs; [covered] holds the songs that have album art. */
    fun build(tracks: List<MusicLibrary.Track>, covered: Set<Long>, o: Options): Result {
        fun artistOf(t: MusicLibrary.Track) = (if (o.albumArtist) t.albumArtist?.takeIf { it.isNotBlank() } else null) ?: t.artist
        // An album is its title plus its album artist (or artist): two "Greatest Hits" stay apart.
        fun albumKey(t: MusicLibrary.Track) = t.album.lowercase() + "\u0000" + (t.albumArtist?.takeIf { it.isNotBlank() } ?: t.artist).lowercase()
        // The album's year: the latest year among its songs, so one album doesn't show up twice with two years.
        val albumYear = HashMap<String, Int>()
        for (t in tracks) if (t.year > 0) albumYear.merge(albumKey(t), t.year, ::maxOf)

        val chosen = tracks.filter {
            when (o.art) {
                Art.ALL -> true
                Art.WITH -> it.pid in covered
                Art.WITHOUT -> it.pid !in covered
            }
        }
        // Names as they're written (cleaned, blanks as "Unknown …"), so sorting matches what's on each line.
        val shown = chosen.associateWith { t ->
            mapOf(
                Field.ARTIST to clean(artistOf(t), MusicLibrary.UNKNOWN_ARTIST),
                Field.ALBUM to clean(t.album, MusicLibrary.UNKNOWN_ALBUM),
                Field.SONG to clean(t.title, "(no title)"),
            )
        }
        fun key(t: MusicLibrary.Track, f: Field) = shown.getValue(t).getValue(f).lowercase()
        val byField: Map<Field, Comparator<MusicLibrary.Track>> = mapOf(
            Field.ARTIST to compareBy { key(it, Field.ARTIST) },
            Field.ALBUM to compareBy<MusicLibrary.Track> { key(it, Field.ALBUM) }.thenBy { albumKey(it) },
            Field.SONG to if (o.trackOrder)
                compareBy<MusicLibrary.Track> { albumKey(it) }.thenBy { it.discNumber }.thenBy { it.trackNumber }.thenBy { key(it, Field.SONG) }
            else compareBy { key(it, Field.SONG) },
        )
        var cmp: Comparator<MusicLibrary.Track> = byField.getValue(o.fields.first())
        for (f in o.fields.drop(1)) cmp = cmp.then(byField.getValue(f))
        // Track order without the album in the list still groups each album's songs together in disc/track order.
        if (o.trackOrder) cmp = cmp.then(byField.getValue(Field.SONG))

        val seen = HashSet<List<String>>()
        val rows = ArrayList<Row>()
        for (t in chosen.sortedWith(cmp)) {
            val values = o.fields.associateWith { shown.getValue(t).getValue(it) }
            val year = if (o.year && Field.ALBUM in o.fields) albumYear[albumKey(t)] ?: 0 else 0
            // Same line twice (e.g. one per song for "Artist - Album") is written once.
            if (seen.add(o.fields.map { values.getValue(it).lowercase() } + year.toString())) rows += Row(values, year)
        }
        return Result(rows, o)
    }
}

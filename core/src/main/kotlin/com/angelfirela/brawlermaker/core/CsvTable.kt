package com.angelfirela.brawlermaker.core

/**
 * One of the game's CSV tables: a header row, a row of column types, then data.
 *
 * The original bytes are never rewritten. New rows are only ever appended, using the newline style
 * and quoting style the file already has, because the game's tables mix CRLF/LF and quoted/unquoted cells.
 */
class CsvTable(private val original: ByteArray) {
    val columns: List<String>
    val rows: List<CsvRow>
    private val index: Map<String, Int>
    private val newline: String
    /** Columns whose cells get quotes even when they don't need them: the text ones, in files that do so. */
    private val quoted: List<Boolean>
    private val appended = StringBuilder()

    /** How many rows there are, with the new ones. */
    var size: Int
        private set

    init {
        val text = original.toString(Charsets.UTF_8).removePrefix("\uFEFF")
        newline = if (text.contains("\r\n")) "\r\n" else "\n"
        val parsed = parseCsv(text)
        columns = parsed.firstOrNull().orEmpty()
        index = columns.withIndex().associate { (i, name) -> name to i }
        quoted = if (text.startsWith('"')) parsed.getOrNull(1).orEmpty().map { !it.equals("int", ignoreCase = true) } else emptyList()
        rows = parsed.drop(2).filter { cells -> cells.any(String::isNotEmpty) }.map { CsvRow(index, it) }
        size = rows.size
    }

    fun has(column: String) = column in index

    /** Adds a row that copies [template] and then overrides the given columns. Unknown columns are skipped. */
    fun append(template: CsvRow?, values: Map<String, String>) {
        val cells = MutableList(columns.size) { template?.cells?.getOrNull(it).orEmpty() }
        for ((column, value) in values) index[column]?.let { cells[it] = value }
        appendCells(cells)
    }

    fun appendCells(cells: List<String>) {
        cells.withIndex().joinTo(appended, ",") { (i, cell) -> escape(cell, quoted.getOrElse(i) { false }) }
        appended.append(newline)
        size++
    }

    fun toBytes(): ByteArray {
        if (appended.isEmpty()) return original
        // skins.csv ships without a final newline; appending straight away would merge two rows.
        val needsNewline = original.isNotEmpty() && original.last() != '\n'.code.toByte()
        return original + ((if (needsNewline) newline else "") + appended).toByteArray(Charsets.UTF_8)
    }

    private fun escape(cell: String, quote: Boolean): String =
        if ((quote && cell.isNotEmpty()) || cell.any { it == ',' || it == '"' || it == '\n' || it == '\r' } || cell != cell.trim()) {
            "\"" + cell.replace("\"", "\"\"") + "\""
        } else cell
}

class CsvRow(private val index: Map<String, Int>, val cells: List<String>) {
    operator fun get(column: String): String = index[column]?.let(cells::getOrNull).orEmpty()
    fun int(column: String, default: Int = 0): Int = this[column].toIntOrNull() ?: default
    val name: String get() = cells.firstOrNull().orEmpty()
    val columns: Set<String> get() = index.keys
}

internal fun parseCsv(text: String): List<List<String>> {
    val rows = ArrayList<List<String>>()
    var row = ArrayList<String>()
    val cell = StringBuilder()
    var quoted = false
    var i = 0
    fun endRow() {
        row.add(cell.toString())
        cell.setLength(0)
        rows.add(row)
        row = ArrayList(row.size)
    }
    while (i < text.length) {
        val c = text[i]
        when {
            quoted && c == '"' && text.getOrNull(i + 1) == '"' -> { cell.append('"'); i++ }
            c == '"' -> quoted = !quoted
            quoted -> cell.append(c)
            c == ',' -> { row.add(cell.toString()); cell.setLength(0) }
            c == '\n' -> endRow()
            c == '\r' -> Unit
            else -> cell.append(c)
        }
        i++
    }
    if (cell.isNotEmpty() || row.isNotEmpty()) endRow()
    return rows
}

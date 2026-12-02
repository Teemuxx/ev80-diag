package io.github.ev80diag.backup

import java.io.Reader
import java.io.StringReader

/** The CSV dialect [io.github.ev80diag.export.ProfileExport] writes: fields with , " or a newline are quoted, quotes doubled. */
object Csv {
    fun parseLine(line: String): List<String> = records(StringReader(line)).firstOrNull() ?: emptyList()

    /** One list of fields per record; a quoted field may span lines. Blank lines are skipped. */
    fun records(input: Reader): Sequence<List<String>> = sequence {
        // read() per character: unbuffered, a big backup took minutes to restore
        val reader = if (input is java.io.BufferedReader) input else input.buffered()
        val fields = ArrayList<String>()
        val cur = StringBuilder()
        var quoted = false
        var any = false
        var c = reader.read()
        while (c != -1) {
            val ch = c.toChar()
            when {
                quoted && ch == '"' -> {
                    val next = reader.read()
                    if (next == '"'.code) cur.append('"') else { quoted = false; c = next; continue }
                }
                quoted -> cur.append(ch)
                ch == '"' -> { quoted = true; any = true }
                ch == ',' -> { fields.add(cur.toString()); cur.setLength(0); any = true }
                ch == '\n' || ch == '\r' -> {
                    if (any || cur.isNotEmpty()) { fields.add(cur.toString()); yield(ArrayList(fields)) }
                    fields.clear(); cur.setLength(0); any = false
                }
                else -> { cur.append(ch); any = true }
            }
            c = reader.read()
        }
        if (any || cur.isNotEmpty()) { fields.add(cur.toString()); yield(ArrayList(fields)) }
    }
}

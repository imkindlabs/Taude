// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

package app.bleep.text

/** A table out of a text file, the way spreadsheets write them. */
class Cells(val head: List<String>, val rows: List<List<String>>, val more: Boolean) {
    /** Columns of numbers stand to the right, so that their digits line up. */
    val numbers: List<Boolean> = head.indices.map { c ->
        val some = rows.asSequence().take(200).map { it.getOrElse(c) { "" }.trim() }.filter { it.isNotEmpty() }.toList()
        some.isNotEmpty() && some.all { NUMBER.matches(it) }
    }

    /** How many letters each column needs: its longest cell, but a long one does not push the others off the screen. */
    val widths: List<Int> = head.indices.map { c ->
        maxOf(head[c].length, rows.asSequence().take(200).maxOfOrNull { it.getOrElse(c) { "" }.lineSequence().first().length } ?: 0).coerceIn(3, 28)
    }

    companion object {
        private val NUMBER = Regex("[-+(]?[$€£₹]? ?[-+]?\\d[\\d.,' ]*(?:[eE][-+]?\\d+)? ?[%€)]?")
        const val MOST_ROWS = 5_000
        private const val MOST_COLUMNS = 100

        fun read(text: String, ending: String = "csv", most: Int = MOST_ROWS): Cells? {
            val clean = text.removePrefix("\uFEFF")
            val by = if (ending == "tsv") '\t' else divider(clean)
            val all = ArrayList<List<String>>()
            var row = ArrayList<String>()
            val cell = StringBuilder()
            var quoted = false
            var more = false
            var i = 0
            fun endCell() { if (row.size < MOST_COLUMNS) row += cell.toString(); cell.setLength(0) }
            fun endRow() { endCell(); if (row.size > 1 || row[0].isNotBlank()) all += row; row = ArrayList() }
            while (i < clean.length) {
                val c = clean[i]
                when {
                    quoted -> if (c != '"') cell.append(c) else if (clean.getOrNull(i + 1) == '"') { cell.append('"'); i++ } else quoted = false
                    c == '"' && cell.isBlank() -> { cell.setLength(0); quoted = true }
                    c == by -> endCell()
                    c == '\n' -> { endRow(); if (all.size > most) { more = true; break } }
                    c != '\r' -> cell.append(c)
                }
                i++
            }
            if (!more && (cell.isNotEmpty() || row.isNotEmpty())) endRow()
            if (all.isEmpty()) return null
            val columns = all.maxOf { it.size }
            val head = List(columns) { all[0].getOrElse(it) { "" } }
            return Cells(head, all.subList(1, minOf(all.size, most + 1)), more)
        }

        /** Half of Europe writes numbers with a comma and so divides its cells with something else. */
        private fun divider(text: String): Char {
            val first = text.lineSequence().firstOrNull { it.isNotBlank() } ?: return ','
            var quoted = false
            val seen = HashMap<Char, Int>()
            first.forEach { c -> if (c == '"') quoted = !quoted else if (!quoted && c in ",;\t|") seen.merge(c, 1, Int::plus) }
            return seen.maxByOrNull { it.value }?.key ?: ','
        }
    }
}

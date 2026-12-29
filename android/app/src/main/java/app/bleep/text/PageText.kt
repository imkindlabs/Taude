// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

package app.bleep.text

/** Reads the words out of a web page: what a person would read there, without menus, buttons and what is hidden. */
object PageText {
    fun of(html: String): String {
        // Most pages say where their own words are. A page that says it wrongly is read as a whole.
        for (name in listOf("main", "article")) {
            val from = html.indexOf("<$name", ignoreCase = true)
            val to = html.lastIndexOf("</$name", ignoreCase = true)
            if (from in 0 until to) words(html.substring(from, to)).let { if (it.length >= ENOUGH) return it }
        }
        return words(html)
    }

    private fun words(html: String): String {
        val out = StringBuilder()
        val open = HashSet<String>()
        var pre = 0
        var at = 0
        fun line() { if (out.isNotEmpty() && out.last() != '\n') out.append('\n') }
        fun say(text: String) {
            if (pre > 0) { out.append(plain(text)); return }
            plain(text).forEach { letter ->
                if (!letter.isWhitespace() && letter != '\u00a0') out.append(letter)
                else if (out.isNotEmpty() && !out.last().isWhitespace()) out.append(' ')
            }
        }
        while (at < html.length) {
            val mark = html.indexOf('<', at)
            if (mark < 0) { say(html.substring(at)); break }
            if (mark > at) say(html.substring(at, mark))
            if (html.startsWith("<!--", mark)) {
                at = html.indexOf("-->", mark + 4).let { if (it < 0) html.length else it + 3 }
                continue
            }
            val first = html.getOrNull(mark + 1)
            if (first == null || !(first.isLetter() || first == '/' || first == '!' || first == '?')) {
                say("<")
                at = mark + 1
                continue
            }
            val end = endOf(html, mark)
            val closing = first == '/'
            val from = mark + if (closing) 2 else 1
            var to = from
            while (to < end && (html[to].isLetterOrDigit() || html[to] == '-')) to++
            val name = html.substring(from, to).lowercase()
            at = (end + 1).coerceAtMost(html.length)
            if (!closing && name !in SINGLE && name !in open && (name in GONE || HIDDEN.containsMatchIn(html.substring(to, end)))) {
                val after = behind(html, at, name)
                // A script that never ends was cut off with the page. Anything else without an end hides nothing, and is not looked for a second time.
                if (after >= 0) at = after else if (name in RAW) at = html.length else open += name
                continue
            }
            when {
                name == "pre" -> { line(); pre = (pre + if (closing) -1 else 1).coerceAtLeast(0) }
                name in LINES -> { line(); if (name == "li" && !closing) out.append("- ") }
                (name == "td" || name == "th") && !closing && out.isNotEmpty() && out.last() != '\n' -> out.append(" | ")
            }
        }
        return out.lineSequence().map { it.trimEnd() }.filter { it.isNotBlank() && it.trim() != "-" }.joinToString("\n")
    }

    /** Where a tag ends. A bracket inside quotes belongs to what is quoted. */
    private fun endOf(html: String, from: Int): Int {
        var quote = '\u0000'
        for (i in from + 1 until html.length) {
            val letter = html[i]
            when {
                quote != '\u0000' -> if (letter == quote) quote = '\u0000'
                (letter == '"' || letter == '\'') && html[i - 1] == '=' -> quote = letter
                letter == '>' -> return i
            }
        }
        return html.length
    }

    /** The place behind the end of the element [name] that began before [from], or -1. */
    private fun behind(html: String, from: Int, name: String): Int {
        var deep = 1
        var at = from
        // Nothing begins inside a script, whatever it looks like.
        var again = if (name in RAW) -1 else html.indexOf("<$name", at, ignoreCase = true)
        while (true) {
            val end = html.indexOf("</$name", at, ignoreCase = true)
            if (end < 0) return -1
            while (again in 0 until end) {
                if (html.getOrNull(again + name.length + 1)?.isLetterOrDigit() == false) deep++
                again = html.indexOf("<$name", again + 1, ignoreCase = true)
            }
            at = html.indexOf('>', end).let { if (it < 0) html.length else it + 1 }
            if (--deep == 0) return at
        }
    }

    /** Signs written as &amp;name; or by their number. */
    fun plain(text: String): String = if ('&' !in text) text else SIGN.replace(text) { found ->
        val name = found.groupValues[1]
        when {
            name.startsWith("#x", true) -> letter(name.drop(2).toIntOrNull(16))
            name.startsWith("#") -> letter(name.drop(1).toIntOrNull())
            else -> SIGNS[name] ?: SIGNS[name.replaceFirstChar { it.lowercase() }]?.takeIf { name[0].isUpperCase() && it[0].isLetter() }?.uppercase()
        } ?: found.value
    }

    private fun letter(code: Int?): String? = code?.takeIf { it in 1..0x10ffff && it !in 0xd800..0xdfff }?.let { String(Character.toChars(it)) }

    /**
     * The parts of [text] that have to do with [about], as many as fit into [room] letters, in the order they stand
     * there. A small model gets the few sentences that matter instead of the beginning of a long page.
     */
    fun about(text: String, about: String, room: Int): String {
        if (text.length <= room) return text
        val pieces = text.split('\n').flatMap { if (it.length > LONG) it.chunkedAtSentences() else listOf(it) }
        val asked = terms(about)
        // A word that stands everywhere on the page says little about where the answer is.
        val rare = asked.associateWith { term -> 1.0 / (1 + pieces.count { it.contains(term, ignoreCase = true) }) }
        val worth = pieces.mapIndexed { i, piece ->
            val hits = asked.sumOf { term -> if (piece.contains(term, ignoreCase = true)) 0.2 + rare.getValue(term) else 0.0 }
            // Of two that say as much, the earlier one. A lone word is a heading or a leftover of a menu.
            hits * (if (piece.length < 40) 0.5 else 1.0) - i * 1e-6
        }
        val chosen = java.util.TreeSet<Int>()
        var left = room
        for (i in pieces.indices.sortedByDescending { worth[it] }) {
            // What comes right after a good one often goes on with it.
            for (at in i..i + 1) {
                val piece = pieces.getOrNull(at) ?: continue
                if (at in chosen || piece.length + 3 > left) continue
                chosen += at
                left -= piece.length + 3
            }
            if (left < 60) break
        }
        if (chosen.isEmpty()) return text.take(room)
        return buildString {
            var before = -1
            for (i in chosen) {
                if (isNotEmpty()) append(if (i == before + 1) "\n" else "\n…\n")
                append(pieces[i])
                before = i
            }
        }.take(room)
    }

    private fun terms(about: String): List<String> = WORD.findAll(about).map { it.value }.flatMap { word ->
        // Chinese and Japanese put no spaces between their words.
        if (word.length > 2 && word.any { it.code in 0x3040..0x9fff }) word.windowed(2) else listOf(word)
    }.filter { it.length > 2 || it.any { letter -> letter.isDigit() || letter.code > 0x2e80 } }.distinctBy { it.lowercase() }.toList()

    private fun String.chunkedAtSentences(): List<String> {
        val out = ArrayList<String>()
        var from = 0
        while (length - from > LONG) {
            val end = (from + LONG downTo from + LONG / 3).firstOrNull { this[it - 1] in ".!?。！？" } ?: (from + LONG)
            out += substring(from, end).trim()
            from = end
        }
        return out + substring(from).trim()
    }

    private const val ENOUGH = 400
    private const val LONG = 420
    private val WORD = Regex("""[\p{L}\p{N}]+""")
    private val SIGN = Regex("""&(#\d{1,7}|#[xX][0-9a-fA-F]{1,6}|[A-Za-z]{2,8}\d{0,2});""")
    private val HIDDEN = Regex("""\shidden(?=[\s=/]|$)|display\s*:\s*none|aria-hidden\s*=\s*["']?true""", RegexOption.IGNORE_CASE)
    private val RAW = setOf("script", "style", "textarea")
    private val GONE = RAW + setOf("noscript", "svg", "template", "iframe", "head", "nav", "footer", "aside", "button", "select", "canvas", "dialog", "menu", "object")
    /** They have no end of their own. */
    private val SINGLE = setOf("area", "base", "br", "col", "embed", "hr", "img", "input", "link", "meta", "source", "track", "wbr", "html", "body")
    private val LINES = setOf(
        "p", "div", "section", "article", "main", "br", "hr", "li", "ul", "ol", "tr", "table", "caption", "h1", "h2", "h3", "h4", "h5", "h6",
        "blockquote", "dl", "dt", "dd", "figure", "figcaption", "header", "address", "details", "summary",
    )
    private val SIGNS = mapOf(
        "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ", "ndash" to "–", "mdash" to "—", "hellip" to "…",
        "laquo" to "«", "raquo" to "»", "lsquo" to "‘", "rsquo" to "’", "sbquo" to "‚", "ldquo" to "“", "rdquo" to "”", "bdquo" to "„", "bull" to "•",
        "middot" to "·", "copy" to "©", "reg" to "®", "trade" to "™", "deg" to "°", "times" to "×", "divide" to "÷", "minus" to "−", "plusmn" to "±",
        "euro" to "€", "pound" to "£", "yen" to "¥", "cent" to "¢", "sect" to "§", "para" to "¶", "frac12" to "½", "frac14" to "¼", "frac34" to "¾",
        "sup2" to "²", "sup3" to "³", "micro" to "µ", "larr" to "←", "rarr" to "→", "ensp" to " ", "emsp" to " ", "thinsp" to " ", "shy" to "", "zwnj" to "", "zwj" to "",
        "auml" to "ä", "ouml" to "ö", "uuml" to "ü", "szlig" to "ß", "aacute" to "á", "agrave" to "à", "acirc" to "â", "atilde" to "ã", "aring" to "å", "aelig" to "æ",
        "ccedil" to "ç", "eacute" to "é", "egrave" to "è", "ecirc" to "ê", "euml" to "ë", "iacute" to "í", "igrave" to "ì", "icirc" to "î", "iuml" to "ï",
        "ntilde" to "ñ", "oacute" to "ó", "ograve" to "ò", "ocirc" to "ô", "otilde" to "õ", "oslash" to "ø", "uacute" to "ú", "ugrave" to "ù", "ucirc" to "û",
        "yacute" to "ý", "yuml" to "ÿ", "oelig" to "œ", "scaron" to "š",
    )
}

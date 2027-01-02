// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.text

/** Text with marks on parts of it. Colours come later, so this can be read and tested without a screen. */
data class Rich(val text: String, val marks: List<Mark> = emptyList())

enum class Kind { BOLD, ITALIC, STRIKE, CODE, LINK, MATHS }

/** [link] is where a link goes, and for a formula how it was written. */
data class Mark(val kind: Kind, val start: Int, val end: Int, val link: String = "")

sealed interface Block {
    data class Para(val text: Rich) : Block
    data class Head(val level: Int, val text: Rich) : Block
    data class Code(val language: String, val text: String, val open: Boolean) : Block
    data class Maths(val text: String) : Block
    data class Items(val items: List<Item>, val loose: Boolean) : Block
    data class Quote(val blocks: List<Block>) : Block
    data class Table(val head: List<Rich>, val sides: List<Side>, val rows: List<List<Rich>>) : Block
    data object Rule : Block
}

enum class Side { START, MIDDLE, END }

/** [number] is null for a dot; [done] is null when it is not a tick box. */
data class Item(val number: Int?, val done: Boolean?, val blocks: List<Block>)

/**
 * The Markdown that models write. It reads half-written text too: an open code block is shown as one, and
 * an open bold runs to the end instead of showing its stars.
 */
object Markdown {
    private val STARTS = Regex("^\\s*(?:#{1,6}|[-*+]|\\d+[.)]|>)\\s+")

    /** The start of [text] as one line of words without any marks, for places that only hint at it. */
    fun plain(text: String, most: Int = 600): String =
        text.take(most).lines().filter { it.isNotBlank() && !it.trimStart().startsWith("```") }.joinToString(" ") { inline(it.replace(STARTS, "")).text.trim() }

    private val SENTENCES = Regex("(?<=[.!?])\\s+")

    /** What a notification shows of a response: its beginning and the question at its end, which is what gets a reply. */
    fun glance(text: String, room: Int = 400): String {
        val words = plain(text, 8 * room)
        if (words.length <= room && text.length <= 8 * room) return words
        val last = plain(text.takeLast(room)).split(SENTENCES).last()
        val end = if (last.length <= room / 2 && last.lastOrNull() in setOf('?', '？', '؟')) " … $last" else "…"
        return words.take(room - end.length).substringBeforeLast(' ').trimEnd(' ', ',', ';', ':', '.') + end
    }

    fun read(text: String, writing: Boolean = false): List<Block> = Reader(text.replace("\r\n", "\n").split("\n"), writing).blocks()

    private val HEAD = Regex("^ {0,3}(#{1,6})(?:\\s+(.*?))?(?:\\s+#+)?\\s*$")
    private val RULE = Regex("^ {0,3}([-*_])(?:\\s*\\1){2,}\\s*$")
    private val FENCE = Regex("^( {0,3})(`{3,}|~{3,})\\s*([^`]*)$")
    private val ITEM = Regex("^(\\s*)([-*+•]|\\d{1,9}[.)])(\\s+)(.*)$")
    private val TICK = Regex("^\\[([ xX])]\\s+(.*)$")
    private val TABLE_LINE = Regex("^\\s*\\|?\\s*:?-+:?\\s*(\\|\\s*:?-+:?\\s*)*\\|?\\s*$")

    private class Reader(private val lines: List<String>, private val writing: Boolean) {
        private var at = 0

        fun blocks(): List<Block> {
            val out = ArrayList<Block>()
            while (at < lines.size) {
                val line = lines[at]
                if (line.isBlank()) {
                    at++
                    continue
                }
                out += fence(line) ?: maths(line) ?: heading(line) ?: rule(line) ?: quote(line) ?: items(line) ?: table(line) ?: para()
            }
            return out
        }

        private fun fence(line: String): Block? {
            val match = FENCE.find(line) ?: return null
            val (indent, mark, language) = match.destructured
            val body = ArrayList<String>()
            at++
            while (at < lines.size) {
                val now = lines[at++]
                val bare = now.trim()
                if (bare.length >= mark.length && bare.all { it == mark[0] }) return Block.Code(language.trim().substringBefore(' '), body.joinToString("\n"), false)
                body += now.dropIndent(indent.length)
            }
            // Its name may still be growing: "p" is not a language yet.
            val named = if (writing && body.isEmpty()) "" else language.trim().substringBefore(' ')
            return Block.Code(named, body.joinToString("\n"), writing)
        }

        private fun maths(line: String): Block? {
            val bare = line.trim()
            val (start, end) = when {
                bare.startsWith("$$") -> "$$" to "$$"
                bare.startsWith("\\[") -> "\\[" to "\\]"
                else -> return null
            }
            val first = bare.substring(2)
            if (first.endsWith(end) && first.length >= 2) {
                at++
                return Block.Maths(first.dropLast(2).trim())
            }
            if (first.contains(end)) return null
            val body = arrayListOf(first)
            var look = at + 1
            while (look < lines.size) {
                val now = lines[look++]
                if (now.trimEnd().endsWith(end)) {
                    body += now.trimEnd().dropLast(2)
                    at = look
                    return Block.Maths(body.joinToString("\n").trim())
                }
                if (now.isBlank() && start == "$$") break
                body += now
            }
            if (!writing) return null
            at = lines.size
            return Block.Maths(body.joinToString("\n").trim())
        }

        private fun heading(line: String): Block? {
            val match = HEAD.find(line) ?: return null
            at++
            return Block.Head(match.groupValues[1].length, inline(match.groupValues[2], writing && at >= lines.size))
        }

        private fun rule(line: String): Block? = if (RULE.matches(line)) Block.Rule.also { at++ } else null

        private fun quote(line: String): Block? {
            if (!line.trimStart().startsWith(">")) return null
            val inner = ArrayList<String>()
            while (at < lines.size && lines[at].isNotBlank()) {
                val now = lines[at].trimStart()
                if (now.startsWith(">")) inner += now.drop(1).removePrefix(" ")
                else if (starts(lines[at])) break
                else inner += now
                at++
            }
            return Block.Quote(Reader(inner, writing && at >= lines.size).blocks())
        }

        private fun items(line: String): Block? {
            val first = ITEM.find(line)?.takeIf { it.groupValues[1].length < 4 } ?: return null
            val ordered = first.groupValues[2][0].isDigit()
            val items = ArrayList<Item>()
            var loose = false
            while (at < lines.size) {
                val match = ITEM.find(lines[at]) ?: break
                if (match.groupValues[2][0].isDigit() != ordered || match.groupValues[1].length >= first.groupValues[1].length + 2) break
                if (RULE.matches(lines[at])) break
                val inset = match.groupValues[1].length + match.groupValues[2].length + minOf(match.groupValues[3].length, 4)
                val inner = arrayListOf(match.groupValues[4])
                at++
                var gap = false
                while (at < lines.size) {
                    val now = lines[at]
                    if (now.isBlank()) {
                        gap = true
                        inner += ""
                        at++
                        continue
                    }
                    val indent = now.length - now.trimStart().length
                    // Models indent nested lists by two even under "1.", so two is enough to be inside.
                    if (indent >= inset || indent >= match.groupValues[1].length + 2) inner += now.dropIndent(minOf(indent, inset))
                    else if (gap || starts(now) || ITEM.containsMatchIn(now)) break
                    else inner += now.trimStart()
                    if (gap) loose = loose || indent >= match.groupValues[1].length + 2
                    gap = false
                    at++
                }
                val more = at < lines.size && gap && ITEM.find(lines[at])?.let { it.groupValues[2][0].isDigit() == ordered } == true
                if (more) loose = true
                val tick = TICK.find(inner[0])
                if (tick != null) inner[0] = tick.groupValues[2]
                items += Item(
                    if (ordered) match.groupValues[2].dropLast(1).toIntOrNull() else null,
                    tick?.let { it.groupValues[1] != " " },
                    Reader(inner, writing && at >= lines.size).blocks(),
                )
                if (gap && !more) break
            }
            return Block.Items(items, loose)
        }

        private fun table(line: String): Block? {
            if ('|' !in line || at + 1 >= lines.size || !TABLE_LINE.matches(lines[at + 1]) || '-' !in lines[at + 1]) return null
            val head = cells(line)
            val marks = cells(lines[at + 1])
            if (head.size != marks.size) return null
            val sides = marks.map {
                when {
                    it.startsWith(":") && it.endsWith(":") -> Side.MIDDLE
                    it.endsWith(":") -> Side.END
                    else -> Side.START
                }
            }
            at += 2
            val rows = ArrayList<List<Rich>>()
            while (at < lines.size && lines[at].isNotBlank() && '|' in lines[at]) {
                val row = cells(lines[at++])
                rows += List(head.size) { inline(row.getOrElse(it) { "" }, writing && at >= lines.size) }
            }
            return Block.Table(head.map { inline(it, false) }, sides, rows)
        }

        private fun para(): Block {
            val body = ArrayList<String>()
            while (at < lines.size && lines[at].isNotBlank() && (body.isEmpty() || !starts(lines[at]))) {
                if (body.isNotEmpty() && '|' in lines[at] && at + 1 < lines.size && TABLE_LINE.matches(lines[at + 1]) && cells(lines[at]).size == cells(lines[at + 1]).size) break
                body += lines[at++]
            }
            val text = buildString {
                body.forEachIndexed { i, line ->
                    val hard = line.endsWith("  ") || line.endsWith("\\")
                    append(line.trim().removeSuffix("\\").trimEnd())
                    if (i < body.lastIndex) append(if (hard) "\n" else BREAK)
                }
            }
            return Block.Para(inline(text, writing && at >= lines.size))
        }

        private fun starts(line: String) = FENCE.containsMatchIn(line) || HEAD.matches(line) || RULE.matches(line) ||
            line.trimStart().startsWith(">") || line.trim().startsWith("$$") || line.trim().startsWith("\\[") ||
            ITEM.find(line)?.let { it.groupValues[4].isNotBlank() && (!it.groupValues[2][0].isDigit() || it.groupValues[2].dropLast(1) == "1") } == true

        // Chat text breaks a line where its writer did, unlike a printed page.
        private val BREAK = "\n"
    }

    private fun String.dropIndent(most: Int): String {
        var n = 0
        while (n < most && n < length && this[n] == ' ') n++
        return if (n == 0 && startsWith("\t") && most > 0) drop(1) else drop(n)
    }

    private fun cells(line: String): List<String> {
        val bare = line.trim().removePrefix("|").let { if (it.endsWith("|") && !it.endsWith("\\|")) it.dropLast(1) else it }
        val out = ArrayList<String>()
        val now = StringBuilder()
        var code = false
        var i = 0
        while (i < bare.length) {
            val c = bare[i]
            when {
                c == '\\' && bare.getOrNull(i + 1) == '|' -> { now.append('|'); i++ }
                c == '`' -> { code = !code; now.append(c) }
                c == '|' && !code -> { out += now.toString().trim(); now.clear() }
                else -> now.append(c)
            }
            i++
        }
        return out + now.toString().trim()
    }

    // --- Inside a line -------------------------------------------------------------------------------

    private val URL = Regex("^https?://[^\\s<>\"')\\]]+[^\\s<>\"')\\].,;:!?*_]")

    fun inline(source: String, writing: Boolean = false): Rich {
        val out = StringBuilder()
        val marks = ArrayList<Mark>()
        inline(source, writing, out, marks, 0)
        return Rich(out.toString(), marks)
    }

    private fun inline(s: String, writing: Boolean, out: StringBuilder, marks: MutableList<Mark>, depth: Int) {
        var i = 0
        fun mark(kind: Kind, inner: String, open: Boolean = false, link: String = "") {
            val start = out.length
            if (kind == Kind.CODE || kind == Kind.MATHS || depth > 6) out.append(inner) else inline(inner, writing && open, out, marks, depth + 1)
            if (out.length > start) marks += Mark(kind, start, out.length, link)
        }
        while (i < s.length) {
            val c = s[i]
            when {
                c == '\\' && s.startsWith("\\(", i) -> {
                    val end = s.indexOf("\\)", i + 2)
                    if (end > 0) { s.substring(i + 2, end).let { mark(Kind.MATHS, inOnePiece(Tex.plain(it)), link = it) }; i = end + 2; continue }
                }
                c == '\\' && i + 1 < s.length && s[i + 1] in "\\`*_{}[]()#+-.!|~$<>\"'" -> { out.append(s[i + 1]); i += 2; continue }
                c == '`' -> {
                    val run = s.runAt(i)
                    val end = s.indexOfRun('`', run, i + run)
                    if (end >= 0) {
                        var inner = s.substring(i + run, end)
                        if (inner.length > 2 && inner.startsWith(" ") && inner.endsWith(" ") && inner.isNotBlank()) inner = inner.substring(1, inner.length - 1)
                        mark(Kind.CODE, inner); i = end + run; continue
                    }
                    if (writing && run == 1) { mark(Kind.CODE, s.substring(i + 1)); return }
                    out.append("`".repeat(run)); i += run; continue
                }
                c == '$' && i + 1 < s.length && !s[i + 1].isWhitespace() && s[i + 1] != '$' -> {
                    val end = s.indexOf('$', i + 1)
                    // "$5 or $10" is money: maths ends on a mark that touches its text and no number follows.
                    if (end > i + 1 && !s[end - 1].isWhitespace() && s.getOrNull(end + 1)?.isDigit() != true && '\n' !in s.substring(i, end)) {
                        s.substring(i + 1, end).let { mark(Kind.MATHS, inOnePiece(Tex.plain(it)), link = it) }; i = end + 1; continue
                    }
                }
                c == '~' && s.startsWith("~~", i) -> {
                    val end = s.indexOf("~~", i + 2)
                    if (end > i + 2) { mark(Kind.STRIKE, s.substring(i + 2, end)); i = end + 2; continue }
                }
                c == '*' || c == '_' -> {
                    val run = s.runAt(i)
                    val after = s.getOrNull(i + run)
                    val before = s.getOrNull(i - 1)
                    val opens = after != null && !after.isWhitespace() && (c == '*' || before == null || !before.isLetterOrDigit())
                    if (opens) {
                        val size = minOf(run, 3)
                        val end = s.closing(c, size, i + run)
                        val rest = if (end >= 0) s.substring(i + run, end) else null
                        if (rest != null || (writing && run <= 3)) {
                            val inner = rest ?: s.substring(i + run).trimEnd('*', '_')
                            val start = out.length
                            inline(inner, writing && rest == null, out, marks, depth + 1)
                            if (out.length > start) {
                                if (size != 1) marks += Mark(Kind.BOLD, start, out.length)
                                if (size != 2) marks += Mark(Kind.ITALIC, start, out.length)
                            }
                            if (rest == null) return
                            i = end + size; continue
                        }
                        // Half a mark at the very end of growing text is about to become one.
                    } else if (writing && after == null) return
                    out.append(s, i, i + run); i += run; continue
                }
                c == '!' && s.startsWith("![", i) -> {
                    val link = s.linkAt(i + 1)
                    if (link != null) { mark(Kind.LINK, link.text.ifBlank { "Image" }, link = link.url); i = link.end; continue }
                }
                c == '[' -> {
                    val link = s.linkAt(i)
                    if (link != null) { mark(Kind.LINK, link.text, link = link.url); i = link.end; continue }
                    if (writing && Regex("^\\[[^\\]]*](\\([^)]*)?$").matches(s.substring(i))) {
                        inline(s.substring(i + 1).substringBefore(']'), false, out, marks, depth + 1); return
                    }
                }
                c == '<' -> {
                    val end = s.indexOf('>', i)
                    if (end > 0) {
                        val tag = s.substring(i + 1, end)
                        if (tag.startsWith("http://") || tag.startsWith("https://")) {
                            val start = out.length
                            out.append(tag); marks += Mark(Kind.LINK, start, out.length, tag); i = end + 1; continue
                        }
                        if (tag.trim().trimEnd('/').trim().equals("br", true)) { out.append('\n'); i = end + 1; continue }
                    }
                }
                c == 'h' && (i == 0 || !s[i - 1].isLetterOrDigit()) -> {
                    val url = URL.find(s.substring(i, minOf(s.length, i + 2000)))?.value
                    if (url != null) {
                        val start = out.length
                        out.append(url); marks += Mark(Kind.LINK, start, out.length, url); i += url.length; continue
                    }
                }
            }
            out.append(c)
            i++
        }
    }

    private class Link(val text: String, val url: String, val end: Int)

    private fun String.linkAt(at: Int): Link? {
        var deep = 0
        var close = -1
        for (i in at until length) {
            when (this[i]) {
                '[' -> deep++
                ']' -> if (--deep == 0) { close = i; break }
                '\n' -> if (i > at + 400) return null
            }
        }
        if (close < 0 || getOrNull(close + 1) != '(') return null
        deep = 0
        for (i in close + 1 until length) {
            when (this[i]) {
                '(' -> deep++
                ')' -> if (--deep == 0) {
                    val url = substring(close + 2, i).trim().substringBefore(" \"").trim('<', '>')
                    return Link(substring(at + 1, close), url, i + 1)
                }
            }
        }
        return null
    }

    private fun String.runAt(at: Int): Int {
        var n = at
        while (n < length && this[n] == this[at]) n++
        return n - at
    }

    private fun String.indexOfRun(mark: Char, size: Int, from: Int): Int {
        var i = from
        while (i < length) {
            if (this[i] != mark) { i++; continue }
            val run = runAt(i)
            if (run == size) return i
            i += run
        }
        return -1
    }

    private fun String.closing(mark: Char, size: Int, from: Int): Int {
        var i = from
        while (i < length) {
            if (this[i] == '`') {
                val run = runAt(i)
                val end = indexOfRun('`', run, i + run)
                i = if (end >= 0) end + run else i + run
                continue
            }
            if (this[i] == '\\') { i += 2; continue }
            if (this[i] != mark) { i++; continue }
            val run = runAt(i)
            val touches = i > 0 && !this[i - 1].isWhitespace()
            val ends = mark == '*' || getOrNull(i + run)?.isLetterOrDigit() != true
            if (run >= size && touches && ends && (run == size || size != 1)) return i + run - size
            i += run
        }
        return -1
    }
}

/** A short formula never breaks over two lines. */
private fun inOnePiece(maths: String) = if (maths.length <= 24) maths.replace(' ', '\u00A0') else maths

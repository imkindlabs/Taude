// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

package app.bleep.text

/**
 * An answer the way somebody would read it out, one sentence at a time, while it is still being written.
 * [next] always gets the whole answer so far.
 */
class Sentences(private val code: String = "") {
    private var taken = 0

    /** Going by the last sentence that was long enough to tell. A formula has no language. */
    private var english = true

    fun next(text: String, done: Boolean): List<String> {
        val out = ArrayList<String>()
        while (taken < text.length) {
            val end = end(text, done) ?: break
            val piece = text.substring(taken, end)
            taken = end
            val said = if (FENCE.containsMatchIn(piece)) code else say(piece)
            // A line that ends without a stop would run into the next one.
            if (said.isNotBlank()) out += if (piece.endsWith('\n') && said.last().let { it.isLetterOrDigit() || it == ')' }) "$said." else said
        }
        return out
    }

    private fun say(piece: String): String {
        val formula = FORMULA.matchEntire(piece.trim())?.let { it.groupValues[1] + it.groupValues[2] }
        if (formula != null) {
            val shown = Markdown.plain("$" + formula.replace(Regex("\\s+"), " ").trim() + "$", Int.MAX_VALUE)
            return if (english) Spoken.signs(shown, formula = true) else shown
        }
        spokenLanguage(piece)?.let { english = it == "en" }
        val said = plain(piece)
        return if (english) Spoken.signs(said) else said
    }

    /** Where the sentence that begins at [taken] ends, or null while that can't be known. */
    private fun end(text: String, done: Boolean): Int? {
        var at = taken
        while (at < text.length && text[at].isWhitespace()) at++
        if (at == text.length) return if (done) at else null
        if (text.startsWith("```", at)) {
            val close = text.indexOf("\n```", at + 3)
            if (close < 0) return if (done) text.length else null
            val line = text.indexOf('\n', close + 4)
            return if (line >= 0) line + 1 else if (done) text.length else null
        }
        // A formula on lines of its own is one thing, with all its stops and line ends.
        for ((open, shut) in FORMULAS) if (text.startsWith(open, at)) {
            val close = text.indexOf(shut, at + 2)
            if (close < 0) return if (done) text.length else null
            val line = text.indexOf('\n', close)
            return if (line >= 0) line + 1 else if (done) text.length else null
        }
        if (!done && text.length - at < 2 && text[at] in "$\\") return null
        // Half of a fence must not be read out as a sentence.
        if (!done && text.length - at < 3 && text.substring(at).all { it == '`' }) return null
        val start = at
        while (at < text.length) {
            val c = text[at]
            if (c == '\n') return at + 1
            if (c in WIDE) return at + 1
            if (c in ENDS) {
                var after = at + 1
                while (after < text.length && (text[after] in ENDS || text[after] in CLOSERS)) after++
                if (after == text.length) return if (done) after else null
                if (text[after].isWhitespace() && !(c == '.' && short(text, start, at))) return after
                at = after
                continue
            }
            // A long first part is said before the rest is written, or everybody waits for the end of it.
            if (at - start > LONG && c in ",;:" && at + 1 < text.length && text[at + 1] == ' ') return at + 1
            at++
        }
        return if (done) at else null
    }

    /** A full stop that ends no sentence: "e.g.", "Dr.", the "1." of a list, the initial of a name. */
    private fun short(text: String, start: Int, at: Int): Boolean {
        val word = text.substring(start, at).takeLastWhile { !it.isWhitespace() && it != '(' }
        if (word.length == 1 && word[0].isLetter() && word != "I") return true
        if (word.all { it.isDigit() } && word.length < 3 && text.substring(start, at).trim() == word) return true
        return word.lowercase() in SHORT
    }

    companion object {
        private const val LONG = 140
        private const val ENDS = ".!?…।"
        private const val WIDE = "。！？"
        private const val CLOSERS = "\"'”’)]*_"
        private val FENCE = Regex("^\\s*```")
        private val SHORT = setOf("e.g", "i.e", "dr", "mr", "mrs", "ms", "st", "vs", "etc", "approx", "no", "fig", "z.b", "bzw")
        private val FORMULAS = listOf("$$" to "$$", "\\[" to "\\]")
        private val FORMULA = Regex("\\$\\$(.*)\\$\\$|\\\\\\[(.*)\\\\]", RegexOption.DOT_MATCHES_ALL)
        private val CODE = Regex("`([^`\\n]+)`")
        private val TICK = Regex("^(\\s*(?:[-*+]|\\d+[.)])\\s+)\\[[ xX]]\\s+")
        private val RULE = Regex("^\\s*\\|?[\\s:|-]*-{3,}[\\s:|-]*$")
        private val PICTURE = Regex("[\\x{1F000}-\\x{1FAFF}\\x{2600}-\\x{27BF}\\x{FE0F}\\x{200D}]")
        private val LEFT = Regex("[*_`#]+")

        /** One line without its marks. */
        fun plain(line: String): String {
            if (RULE.matches(line)) return ""
            val cells = if (line.trim().startsWith("|")) line.trim().trim('|').split('|').joinToString(", ") { it.trim() } else line
            val words = cells.replace(TICK, "$1").replace(CODE) { Spoken.code(it.groupValues[1]) }
            return Spoken.links(Markdown.plain(words, Int.MAX_VALUE)).replace(PICTURE, "").replace(LEFT, "").replace(Regex("\\s+"), " ").trim()
        }
    }
}

/**
 * Notices when somebody has finished speaking. What counts as quiet goes by the room: the quietest moment
 * of the last two seconds is what the room sounds like without the voice.
 */
class Finished(private val pause: Int = 1_100) {
    private val lately = ArrayDeque<Pair<Double, Int>>()
    private var span = 0
    private var spoken = 0

    /** Milliseconds of quiet since the last loud moment. */
    @Volatile var quiet = 0
        private set

    /** Somebody has begun to speak. */
    @Volatile var talking = false
        private set

    /** [volume] is how loud the last [ms] milliseconds were. True when what was being said is over. */
    fun heard(volume: Double, ms: Int): Boolean {
        lately.addLast(volume to ms)
        span += ms
        while (span - lately.first().second >= WINDOW) span -= lately.removeFirst().second
        val room = lately.minOf { it.first }
        if (volume > maxOf(QUIET, room * 2.2)) {
            spoken += ms
            quiet = 0
            if (spoken >= FEWEST) talking = true
        } else {
            quiet += ms
            // A door or a cough is no beginning.
            if (!talking && quiet >= 400) spoken = 0
        }
        return talking && quiet >= pause
    }

    private companion object {
        const val WINDOW = 2_000
        const val QUIET = 350.0
        const val FEWEST = 180
    }
}

// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.text

/** What a formula is made of. Reading one never fails: what is not known is shown as it was written. */
sealed interface Term {
    /** A letter or a sign. */
    data class Sign(val text: String, val role: Role = Role.LETTER, val face: Face = Face.UPRIGHT) : Term
    data class Line(val all: List<Term>) : Term
    data class Raised(val base: Term, val up: Term?, val down: Term?) : Term
    data class Part(val top: Term, val bottom: Term, val line: Boolean = true) : Term
    data class Root(val body: Term, val index: Term?) : Term
    data class Fence(val open: String, val body: Term, val close: String) : Term
    data class Grid(val rows: List<List<Term>>, val sides: String) : Term
    /** Something over or under: a hat, a bar, an arrow. */
    data class Marked(val body: Term, val mark: String, val under: Boolean = false) : Term
    /** One thing centred above or below another. */
    data class Stacked(val base: Term, val over: Term?, val under: Term?) : Term
    data class Framed(val body: Term) : Term
    data class Gap(val em: Float) : Term
}

enum class Role { LETTER, BIG, INTEGRAL, NAME, OPERATOR, RELATION, COMMA, OPEN, CLOSE }

enum class Face { UPRIGHT, SLANTED, HEAVY }

object Formula {
    private val RELATIONS = "=<>≤≥≠≈≡∼∝≪≫∈∉⊂⊆⊃→←⇒⇐⇔↦⊥∥:∣⊇∋≅≃≺≻⟶⟵⟹⟺⊢⊨".toSet()
    private val OPERATORS = "+−×·÷±∓∗∪∩∧∨⊕⊗∘⋆∖•⊖".toSet()
    private val BIG = mapOf(
        "sum" to "∑", "prod" to "∏", "coprod" to "∐", "bigcup" to "⋃", "bigcap" to "⋂", "bigoplus" to "⨁", "bigotimes" to "⨂", "bigvee" to "⋁", "bigwedge" to "⋀",
    )
    private val INTEGRALS = mapOf("int" to "∫", "iint" to "∬", "iiint" to "∭", "oint" to "∮")
    private val NAMED = setOf(
        "sin", "cos", "tan", "cot", "sec", "csc", "arcsin", "arccos", "arctan", "sinh", "cosh", "tanh", "log", "ln", "lg", "exp", "det", "dim", "ker", "deg", "gcd", "arg", "hom", "Pr",
    )
    private val LIMITED = setOf("lim", "max", "min", "sup", "inf", "limsup", "liminf", "argmax", "argmin")
    private val MARKS = mapOf(
        "hat" to "^", "widehat" to "^", "bar" to "-", "overline" to "-", "vec" to ">", "overrightarrow" to ">", "dot" to ".", "ddot" to "..", "tilde" to "~", "widetilde" to "~",
        "overbrace" to "{", "check" to "v", "acute" to "'", "grave" to "`",
    )
    private val MORE = mapOf(
        "setminus" to "∖", "supseteq" to "⊇", "ni" to "∋", "cong" to "≅", "simeq" to "≃", "longrightarrow" to "⟶", "longleftarrow" to "⟵", "Longrightarrow" to "⟹", "Longleftrightarrow" to "⟺",
        "uparrow" to "↑", "downarrow" to "↓", "leftrightarrow" to "↔", "aleph" to "ℵ", "Re" to "ℜ", "Im" to "ℑ", "top" to "⊤", "bot" to "⊥", "vdash" to "⊢", "models" to "⊨", "triangle" to "△", "square" to "□",
        "blacksquare" to "■", "checkmark" to "✓", "dagger" to "†", "colon" to ":", "vert" to "|", "lvert" to "|", "rvert" to "|", "Vert" to "‖", "lVert" to "‖", "rVert" to "‖", "backslash" to "\\", "therefore" to "∴",
        "because" to "∵", "leqslant" to "≤", "geqslant" to "≥", "gets" to "←", "nexists" to "∄", "complement" to "∁", "ddots" to "⋱", "dotsc" to "…", "dotsb" to "⋯", "lbrace" to "{", "rbrace" to "}", "lbrack" to "[", "rbrack" to "]",
        "varepsilon" to "ε", "epsilon" to "ϵ", "varphi" to "φ", "phi" to "ϕ", "vartheta" to "ϑ", "varrho" to "ϱ", "varsigma" to "ς", "upsilon" to "υ", "Upsilon" to "Υ", "imath" to "ı", "jmath" to "ȷ",
    )
    private val GAPS = mapOf("," to 0.17f, ":" to 0.22f, ";" to 0.28f, "!" to -0.17f, " " to 0.3f, "quad" to 1f, "qquad" to 2f, "enspace" to 0.5f, "thinspace" to 0.17f)
    private val QUIET = setOf("displaystyle", "textstyle", "scriptstyle", "limits", "nolimits", "nonumber", "notag", "hfill", "allowbreak", "nobreak", "bigl", "bigr", "Bigl", "Bigr", "biggl", "biggr", "big", "Big", "bigg", "Bigg", "bigm", "middle", "mathstrut", "strut", "rm", "it", "centering", "hline")
    private val FENCED = mapOf("pmatrix" to ("(" to ")"), "bmatrix" to ("[" to "]"), "Bmatrix" to ("{" to "}"), "vmatrix" to ("|" to "|"), "Vmatrix" to ("‖" to "‖"), "cases" to ("{" to ""), "dcases" to ("{" to ""), "rcases" to ("" to "}"))

    fun read(tex: String): Term = Reader(tex.trim()).whole()

    /** Whether letters with small raised and lowered ones are enough to write it inside a sentence. */
    fun isFlat(bit: Term): Boolean = when (bit) {
        is Term.Sign, is Term.Gap -> true
        is Term.Line -> bit.all.all(::isFlat)
        is Term.Raised -> (bit.base as? Term.Sign)?.role != Role.BIG && listOfNotNull(bit.base, bit.up, bit.down).all(::isFlat) && (bit.up == null || bit.down == null) && listOfNotNull(bit.up, bit.down).none(::hasScripts)
        is Term.Marked -> false
        else -> false
    }

    private fun hasScripts(bit: Term): Boolean = bit is Term.Raised || bit is Term.Line && bit.all.any(::hasScripts)

    private fun wrap(all: List<Term>): Term = all.singleOrNull() ?: Term.Line(all)

    private class Reader(private val s: String) {
        private var i = 0
        private var depth = 0

        /** Lines outside any table stand under each other. */
        fun whole(): Term {
            val rows = ArrayList<List<Term>>()
            do {
                rows += listOf(until("\\\\"))
                if (i < s.length && s.startsWith("\\\\", i)) i += 2 else if (i < s.length) i++
            } while (i < s.length)
            return if (rows.size == 1) rows[0][0] else Term.Grid(rows, "c")
        }

        /** Reads on until [end], or whatever else closes something further out, and leaves it where it is. */
        private fun until(end: String): Term {
            val out = ArrayList<Term>()
            if (++depth > 40) {
                // Nobody writes this deep; a model that got stuck does.
                depth--
                val rest = s.substring(i)
                i = s.length
                return Term.Sign(rest)
            }
            while (i < s.length) {
                val c = s[i]
                if (c == '}' || c == '&' || s.startsWith("\\\\", i) || s.startsWith("\\right", i) && !s.startsWith("\\rightarrow", i) && !s.startsWith("\\rightharpoon", i) || s.startsWith("\\end", i)) {
                    if (c == '}' && end == "\\\\") { i++; continue }
                    if (c == '&' && end == "\\\\") { i++; continue }
                    break
                }
                if (c == ']' && end == "]") break
                if (c == ' ' || c == '\n' || c == '\t' || c == '\r') { i++; continue }
                if (c == '^' || c == '_') { scripts(out); continue }
                if (c == '\'') {
                    var n = 0
                    while (i < s.length && s[i] == '\'') { i++; n++ }
                    val before = out.removeLastOrNull() ?: Term.Gap(0f)
                    val primes = Term.Sign("′".repeat(n))
                    out += if (before is Term.Raised && before.up == null) before.copy(up = primes) else Term.Raised(before, primes, null)
                    continue
                }
                next()?.let { out += it }
            }
            depth--
            return wrap(out)
        }

        private fun scripts(out: ArrayList<Term>) {
            val up = s[i++] == '^'
            val small = one()
            val base = out.removeLastOrNull() ?: Term.Gap(0f)
            out += when {
                base is Term.Stacked && base.base is Term.Marked -> if (up) base.copy(over = small) else base.copy(under = small)
                base is Term.Marked && base.mark == "{" -> if (base.under) Term.Stacked(base, null, small) else Term.Stacked(base, small, null)
                base is Term.Raised && up && base.up == null -> base.copy(up = small)
                base is Term.Raised && up && base.up is Term.Sign && base.up.text.startsWith("′") -> base.copy(up = Term.Line(listOf(base.up, small)))
                base is Term.Raised && !up && base.down == null -> base.copy(down = small)
                else -> Term.Raised(base, if (up) small else null, if (up) null else small)
            }
        }

        /** One thing: a letter, a command with what belongs to it, or everything in braces. */
        private fun one(): Term {
            while (i < s.length && s[i].isWhitespace()) i++
            if (i >= s.length) return Term.Gap(0f)
            return next(single = true) ?: Term.Gap(0f)
        }

        private fun next(single: Boolean = false): Term? {
            val c = s[i]
            return when {
                c == '{' -> {
                    i++
                    val body = until("}")
                    if (i < s.length && s[i] == '}') i++
                    body
                }
                c == '\\' -> command()
                c == '~' -> { i++; Term.Gap(0.3f) }
                c.isDigit() && !single -> {
                    val from = i
                    while (i < s.length && (s[i].isDigit() || (s[i] == '.' || s[i] == ',') && i + 1 < s.length && s[i + 1].isDigit() && s[i - 1].isDigit() && (s[i] == '.' || thousands(i)))) i++
                    Term.Sign(s.substring(from, i))
                }
                else -> { i++; sign(c) }
            }
        }

        private fun thousands(at: Int) = (1..3).all { at + it < s.length && s[at + it].isDigit() } && (at + 4 >= s.length || !s[at + 4].isDigit())

        private fun sign(c: Char): Term = when {
            c == '-' -> Term.Sign("−", Role.OPERATOR)
            c == '*' -> Term.Sign("∗", Role.OPERATOR)
            c in RELATIONS -> Term.Sign(c.toString(), Role.RELATION)
            c in OPERATORS || c == '+' -> Term.Sign(c.toString(), Role.OPERATOR)
            c == ',' || c == ';' -> Term.Sign(c.toString(), Role.COMMA)
            c == '(' || c == '[' || c == '⟨' -> Term.Sign(c.toString(), Role.OPEN)
            c == ')' || c == ']' || c == '⟩' -> Term.Sign(c.toString(), Role.CLOSE)
            c.isLetter() && c.code < 0x250 -> Term.Sign(c.toString(), face = Face.SLANTED)
            else -> Term.Sign(c.toString())
        }

        /** The words in braces, not as a formula. */
        private fun words(): String {
            while (i < s.length && s[i] == ' ') i++
            if (i >= s.length) return ""
            if (s[i] != '{') return s[i++].toString()
            var open = 0
            val from = i + 1
            while (i < s.length) {
                if (s[i] == '\\') { i += 2; continue }
                if (s[i] == '{') open++
                if (s[i] == '}' && --open == 0) return s.substring(from, i++)
                i++
            }
            i = s.length
            return s.substring(minOf(from, s.length))
        }

        private fun fence(): String {
            while (i < s.length && s[i] == ' ') i++
            if (i >= s.length) return ""
            if (s[i] != '\\') return s[i++].toString().let { if (it == ".") "" else it }
            val name = name()
            return when (name) {
                "{" -> "{"
                "}" -> "}"
                "|" -> "‖"
                else -> known(name) ?: ""
            }
        }

        private fun name(): String {
            i++
            if (i >= s.length) return ""
            if (!s[i].isLetter()) return s[i++].toString()
            val from = i
            while (i < s.length && s[i].isLetter()) i++
            return s.substring(from, i).also { if (i < s.length && s[i] == '*') i++ }
        }

        private fun known(name: String): String? = MORE[name] ?: Tex.sign(name)

        private fun faced(bit: Term, face: Face): Term = when (bit) {
            is Term.Sign -> if (bit.role == Role.LETTER) bit.copy(face = face) else bit
            is Term.Line -> Term.Line(bit.all.map { faced(it, face) })
            is Term.Raised -> bit.copy(base = faced(bit.base, face))
            else -> bit
        }

        private fun command(): Term? {
            val name = name()
            GAPS[name]?.let { return Term.Gap(it) }
            BIG[name]?.let { return Term.Sign(it, Role.BIG) }
            INTEGRALS[name]?.let { return Term.Sign(it, Role.INTEGRAL) }
            MARKS[name]?.let { return Term.Marked(one(), it) }
            if (name in NAMED) return Term.Sign(name, Role.NAME)
            if (name in LIMITED) return Term.Sign(when (name) { "limsup" -> "lim sup"; "liminf" -> "lim inf"; "argmax" -> "arg max"; "argmin" -> "arg min"; else -> name }, Role.BIG)
            if (name in QUIET) return null
            return when (name) {
                "" -> null
                "frac", "dfrac", "tfrac", "cfrac" -> Term.Part(one(), one())
                "binom", "dbinom", "tbinom" -> Term.Fence("(", Term.Part(one(), one(), line = false), ")")
                "sqrt" -> {
                    while (i < s.length && s[i] == ' ') i++
                    val index = if (i < s.length && s[i] == '[') {
                        i++
                        until("]").also { if (i < s.length && s[i] == ']') i++ }
                    } else null
                    Term.Root(one(), index)
                }
                "left" -> {
                    val open = fence()
                    val body = until("right")
                    val close = if (s.startsWith("\\right", i)) { i += 6; fence() } else ""
                    Term.Fence(open, body, close)
                }
                "underline" -> Term.Marked(one(), "-", under = true)
                "underbrace" -> Term.Marked(one(), "{", under = true)
                "overset", "stackrel" -> { val over = one(); Term.Stacked(one(), over, null) }
                "underset" -> { val under = one(); Term.Stacked(one(), null, under) }
                "substack" -> one()
                "boxed", "fbox" -> Term.Framed(one())
                "text", "mathrm", "textrm", "operatorname", "mbox", "mathsf", "texttt", "mathtt", "textsf", "textnormal" -> {
                    val words = words()
                    // Words may hold formulas of their own: \\text{$n$ terms}.
                    if (words.count { it == '$' } == 2) Term.Line(words.split('$').mapIndexed { n, part -> if (n == 1) read(part) else Term.Sign(part) })
                    else if (name == "operatorname") Term.Sign(words, Role.NAME) else if (name.startsWith("math") && ('\\' in words || '^' in words || '_' in words)) faced(read(words), Face.UPRIGHT) else Term.Sign(words.replace("\\", ""))
                }
                "textit", "mathit", "emph" -> Term.Sign(words(), face = Face.SLANTED)
                "mathbf", "boldsymbol", "bm", "textbf", "bold", "pmb" -> faced(one(), Face.HEAVY)
                "mathbb" -> Term.Sign(words().map { Tex.set(it) }.joinToString(""))
                "mathcal", "mathscr", "mathfrak" -> faced(one(), Face.SLANTED)
                "not" -> {
                    val next = one()
                    if (next is Term.Sign) next.copy(text = when (next.text) { "=" -> "≠"; "∈" -> "∉"; "∃" -> "∄"; else -> next.text + "̸" }) else next
                }
                "pmod" -> Term.Line(listOf(Term.Gap(0.5f), Term.Sign("("), Term.Sign("mod", Role.NAME), Term.Gap(0.2f), one(), Term.Sign(")")))
                "bmod", "mod" -> Term.Sign("mod", Role.OPERATOR)
                "color", "textcolor", "tag", "label", "hspace", "vspace", "phantom" -> { words(); null }
                "begin" -> grid(words())
                else -> known(name)?.let { said ->
                    val c = said.singleOrNull()
                    if (c != null && (c in RELATIONS || c in OPERATORS || c in "⟨⟩,;")) sign(c)
                    else Term.Sign(said, if (said == "⌊" || said == "⌈") Role.OPEN else if (said == "⌋" || said == "⌉") Role.CLOSE else Role.LETTER, if (c != null && c in 'α'..'ω') Face.SLANTED else Face.UPRIGHT)
                } ?: Term.Sign(name, Role.NAME)
            }
        }

        private fun grid(kind: String): Term {
            val plain = kind.removeSuffix("*")
            val sides = if (plain == "array") words().filter { it in "lcr" }.ifEmpty { "c" } else when (plain) {
                "cases", "dcases", "rcases" -> "l"
                "aligned", "align", "split", "alignat", "eqnarray" -> "rl"
                else -> "c"
            }
            val rows = ArrayList<List<Term>>()
            var row = ArrayList<Term>()
            while (true) {
                row += until("&")
                if (i >= s.length) break
                if (s[i] == '&') { i++; continue }
                if (s.startsWith("\\\\", i)) {
                    i += 2
                    if (i < s.length && s[i] == '[') i = (s.indexOf(']', i) + 1).takeIf { it > 0 } ?: s.length
                    rows += row
                    row = ArrayList()
                    continue
                }
                if (s.startsWith("\\end", i)) { i += 4; words(); break }
                // A brace or a \right that belongs to nothing.
                if (s.startsWith("\\right", i)) { i += 6; fence() } else i++
            }
            if (row.any { it != Term.Line(emptyList()) }) rows += row
            val body = if (rows.size == 1 && rows[0].size == 1) rows[0][0] else Term.Grid(rows, sides)
            val (open, close) = FENCED[plain] ?: return body
            return Term.Fence(open, body, close)
        }
    }
}

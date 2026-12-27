// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

package app.bleep.text

/** Formulas as ordinary letters: `\frac{r}{100}` becomes `r/100`, `x^2` becomes `x²`. */
object Tex {
    private val NAMES = mapOf(
        "alpha" to "α", "beta" to "β", "gamma" to "γ", "delta" to "δ", "epsilon" to "ε", "varepsilon" to "ε", "zeta" to "ζ", "eta" to "η",
        "theta" to "θ", "iota" to "ι", "kappa" to "κ", "lambda" to "λ", "mu" to "μ", "nu" to "ν", "xi" to "ξ", "pi" to "π", "rho" to "ρ",
        "sigma" to "σ", "tau" to "τ", "phi" to "φ", "varphi" to "φ", "chi" to "χ", "psi" to "ψ", "omega" to "ω",
        "Gamma" to "Γ", "Delta" to "Δ", "Theta" to "Θ", "Lambda" to "Λ", "Xi" to "Ξ", "Pi" to "Π", "Sigma" to "Σ", "Phi" to "Φ", "Psi" to "Ψ", "Omega" to "Ω",
        "times" to "×", "cdot" to "·", "div" to "÷", "pm" to "±", "mp" to "∓", "ast" to "∗", "star" to "⋆", "circ" to "∘", "bullet" to "•",
        "le" to "≤", "leq" to "≤", "ge" to "≥", "geq" to "≥", "ne" to "≠", "neq" to "≠", "approx" to "≈", "equiv" to "≡", "sim" to "∼", "propto" to "∝", "ll" to "≪", "gg" to "≫",
        "infty" to "∞", "partial" to "∂", "nabla" to "∇", "sum" to "∑", "prod" to "∏", "int" to "∫", "oint" to "∮", "sqrt" to "√",
        "in" to "∈", "notin" to "∉", "subset" to "⊂", "subseteq" to "⊆", "supset" to "⊃", "cup" to "∪", "cap" to "∩", "emptyset" to "∅", "varnothing" to "∅",
        "forall" to "∀", "exists" to "∃", "neg" to "¬", "land" to "∧", "wedge" to "∧", "lor" to "∨", "vee" to "∨", "oplus" to "⊕", "otimes" to "⊗",
        "to" to "→", "rightarrow" to "→", "leftarrow" to "←", "Rightarrow" to "⇒", "Leftarrow" to "⇐", "iff" to "⇔", "Leftrightarrow" to "⇔", "implies" to "⇒", "mapsto" to "↦",
        "ldots" to "…", "dots" to "…", "cdots" to "⋯", "vdots" to "⋮", "angle" to "∠", "perp" to "⊥", "parallel" to "∥", "degree" to "°", "prime" to "′", "hbar" to "ℏ", "ell" to "ℓ",
        "langle" to "⟨", "rangle" to "⟩", "lfloor" to "⌊", "rfloor" to "⌋", "lceil" to "⌈", "rceil" to "⌉", "mid" to "|", "quad" to "  ", "qquad" to "    ",
        "," to " ", ";" to " ", ":" to " ", "!" to "", " " to " ", "%" to "%", "$" to "$", "#" to "#", "&" to "&", "_" to "_", "{" to "{", "}" to "}", "|" to "‖",
    )
    private val SETS = mapOf('R' to "ℝ", 'N' to "ℕ", 'Z' to "ℤ", 'Q' to "ℚ", 'C' to "ℂ", 'P' to "ℙ", 'E' to "𝔼")
    private const val DOWN_FROM = "0123456789+-=()aehijklmnoprstuvx"
    private const val DOWN_TO = "₀₁₂₃₄₅₆₇₈₉₊₋₌₍₎ₐₑₕᵢⱼₖₗₘₙₒₚᵣₛₜᵤᵥₓ"
    private const val UP_FROM = "0123456789+-=()abcdefghijklmnoprstuvwxyzABDEGHIJKLMNOPRTUVW"
    private const val UP_TO = "⁰¹²³⁴⁵⁶⁷⁸⁹⁺⁻⁼⁽⁾ᵃᵇᶜᵈᵉᶠᵍʰⁱʲᵏˡᵐⁿᵒᵖʳˢᵗᵘᵛʷˣʸᶻᴬᴮᴰᴱᴳᴴᴵᴶᴷᴸᴹᴺᴼᴾᴿᵀᵁⱽᵂ"

    fun sign(name: String): String? = NAMES[name]

    /** A letter as the sign of a set: R becomes ℝ. */
    fun set(letter: Char): String = SETS[letter] ?: letter.toString()

    fun plain(tex: String): String = Reader(tex).all().replace(Regex(" {3,}"), "  ").trim()

    private class Reader(private val s: String) {
        private var i = 0

        fun all(): String = until(null)

        private fun until(end: Char?): String {
            val out = StringBuilder()
            while (i < s.length) {
                val c = s[i]
                if (c == end) { i++; break }
                when (c) {
                    '{' -> { i++; out.append(until('}')) }
                    '\\' -> out.append(command())
                    '^' -> { i++; out.append(raised(one(), UP_FROM, UP_TO, '^')) }
                    '_' -> { i++; out.append(raised(one(), DOWN_FROM, DOWN_TO, '_')) }
                    '&', '~' -> { i++; out.append(' ') }
                    else -> { i++; out.append(c) }
                }
            }
            return out.toString()
        }

        private fun one(): String {
            while (i < s.length && s[i] == ' ') i++
            if (i >= s.length) return ""
            return when (s[i]) {
                '{' -> { i++; until('}') }
                '\\' -> command()
                else -> s[i++].toString()
            }
        }

        private fun raised(text: String, from: String, to: String, mark: Char): String {
            if (text.isEmpty()) return ""
            if (text == "∘") return "°"
            if (text == "′") return text
            if (text.all { it in from }) return text.map { to[from.indexOf(it)] }.joinToString("")
            return if (text.length == 1) "$mark$text" else "$mark($text)"
        }

        private fun wrapped(text: String): String =
            if (text.length <= 1 || text.all { it.isLetterOrDigit() || it == '.' }) text else "($text)"

        private fun command(): String {
            i++
            if (i >= s.length) return "\\"
            if (!s[i].isLetter()) {
                val sign = s[i++].toString()
                return if (sign == "\\") "\n" else NAMES[sign] ?: sign
            }
            val start = i
            while (i < s.length && s[i].isLetter()) i++
            return when (val name = s.substring(start, i)) {
                "frac", "dfrac", "tfrac", "cfrac" -> "${wrapped(one())}/${wrapped(one())}"
                "binom" -> "(${one()} over ${one()})"
                "sqrt" -> {
                    val root = if (s.getOrNull(i) == '[') { i++; until(']') } else ""
                    raised(root, UP_FROM, UP_TO, '^') + "√" + wrapped(one())
                }
                "text", "mathrm", "mathbf", "mathit", "textbf", "textit", "operatorname", "boldsymbol", "mathcal", "boxed", "mathsf", "texttt", "vec" -> one()
                "hat" -> one() + "̂"
                "bar", "overline" -> one() + "̄"
                "mathbb" -> one().map { SETS[it] ?: it.toString() }.joinToString("")
                "left", "right", "big", "Big", "bigg", "Bigg", "displaystyle", "limits", "nolimits" -> if (s.getOrNull(i) == '.') { i++; "" } else ""
                "begin", "end" -> { one(); if (name == "begin" && s.getOrNull(i) == '{') one(); "" }
                else -> {
                    val sign = NAMES[name] ?: name
                    // A named function needs air after it: "sin x", not "sinx".
                    if (sign == name && s.getOrNull(i)?.isLetterOrDigit() == true) "$sign " else sign
                }
            }
        }
    }
}

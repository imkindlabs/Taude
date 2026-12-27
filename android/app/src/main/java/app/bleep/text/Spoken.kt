// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

package app.bleep.text

/** Turns what is written for the eye into what somebody would say who tells you about it, as the desktop does. */
internal object Spoken {
    private val HASH = Regex("(?=.*\\d)(?=.*[a-f])[\\da-f]{7,40}")
    private val PLACE = Regex("(?::\\d+(?:-\\d+)?){1,2}$")
    private val PATH = Regex("(?:[a-zA-Z]:)?[^\\s:]*[\\\\/][^\\s:]+")
    private val HUMP = Regex("([a-z\\d])([A-Z])")
    private val JOINT = Regex("(?<=[\\p{L}\\d])[_-]+(?=[\\p{L}\\d])")
    private val MARKS = Regex("[()\\[\\]{}<>;$\"'|]+")
    private val SPACED = Regex("\\s+([,.])")
    private val MANY = Regex("\\s+")
    private val LINK = Regex("https?://(?:www\\.)?([^\\s/:?#)]+)[^\\s)]*")
    private val HOLLOW = Regex("\\((?:\\s|,)*\\)")

    private fun name(text: String) = text.replace(HUMP) { "${it.groupValues[1]} ${it.groupValues[2].lowercase()}" }.replace(JOINT, " ")

    /** A piece of code inside a sentence: the file without its folders, the function without its brackets. */
    fun code(written: String): String {
        val text = written.trim().replace(PLACE, "")
        if (HASH.matches(text)) return ""
        if (PATH.matches(text) && !Regex("/\\w+").matches(text)) return name(text.split('/', '\\').lastOrNull(String::isNotEmpty).orEmpty())
        return name(text).replace(MARKS, " ").replace(SPACED, "$1").replace(MANY, " ").trim()
    }

    private val UNITS = listOf(
        // cart.py, github.com; not e.g. or 2.7.3.
        Regex("(\\w{2,})\\.(?=[a-z]{2,5}\\b)") to "$1 dot ",
        Regex("(\\d)\\s?tok(?:ens)?/s\\b") to "$1 tokens per second",
        Regex("(\\d)\\s?ms\\b") to "$1 milliseconds",
        Regex("(\\d)\\s?KB\\b") to "$1 kilobytes",
        Regex("(\\d)\\s?MB\\b") to "$1 megabytes",
        Regex("(\\d)\\s?GB\\b") to "$1 gigabytes",
        Regex("->|=>") to "→",
        Regex("[~≈]\\s?(?=\\d)") to "about ",
    )

    private val SIGNS = mapOf(
        '·' to "times", '×' to "times", '∗' to "times", '÷' to "divided by", '±' to "plus or minus", '−' to "minus", '≤' to "at most", '≥' to "at least",
        '≠' to "is not", '≈' to "is about", '≡' to "is the same as", '∝' to "is proportional to", '→' to "to", '⇒' to "so", '⇔' to "if and only if",
        '∈' to "in", '∉' to "not in", '∀' to "for all", '∃' to "there is", '∪' to "and", '∩' to "also in", '√' to "the square root of", '∞' to "infinity",
        '∂' to "d", 'π' to "pi", 'α' to "alpha", 'β' to "beta", 'γ' to "gamma", 'δ' to "delta", 'Δ' to "delta", 'ε' to "epsilon", 'θ' to "theta", 'λ' to "lambda",
        'μ' to "mu", 'σ' to "sigma", 'Σ' to "sigma", 'τ' to "tau", 'φ' to "phi", 'ω' to "omega", 'Ω' to "omega",
    )
    /** In a sentence these stay as they are unless they stand alone; "and/or" and "well-known" are words. */
    private val ALONE = mapOf("=" to "equals", "+" to "plus", "-" to "minus", "<" to "is less than", ">" to "is more than")
    private val WIDE = mapOf('∫' to "the integral", '∑' to "the sum", '∏' to "the product")

    private const val HIGH = "⁰¹²³⁴⁵⁶⁷⁸⁹⁺⁻⁼⁽⁾ᵃᵇᶜᵈᵉᶠᵍʰⁱʲᵏˡᵐⁿᵒᵖʳˢᵗᵘᵛʷˣʸᶻ"
    private const val HIGH_AS = "0123456789+-=()abcdefghijklmnoprstuvwxyz"
    private const val LOW = "₀₁₂₃₄₅₆₇₈₉₊₋₌₍₎ₐₑₕᵢⱼₖₗₘₙₒₚᵣₛₜᵤᵥₓ"
    private const val LOW_AS = "0123456789+-=()aehijklmnoprstuvx"
    private val BIG = Regex("([∫∑∏])([$LOW]*)([$HIGH]*)")
    private val RAISED = Regex("[$HIGH]+")
    private val LOWERED = Regex("[$LOW]+")
    private val POWER = Regex("\\^(?:\\(([^()]*)\\)|(\\w+))")

    private fun flat(text: String) = text.map { c -> HIGH.indexOf(c).takeIf { it >= 0 }?.let(HIGH_AS::get) ?: LOW.indexOf(c).takeIf { it >= 0 }?.let(LOW_AS::get) ?: c }.joinToString("").replace("=", " equals ").replace("+", " plus ").replace("-", " minus ")

    private fun power(of: String) = when (of) {
        "2" -> " squared "
        "3" -> " cubed "
        else -> " to the power of $of "
    }

    /** Signs and formulas as words. Only for English: the words are. */
    fun signs(text: String, formula: Boolean = false): String {
        // Formulas are set with spaces that no line breaks at.
        var said = UNITS.fold(text.replace('\u00a0', ' ')) { now, (sign, words) -> now.replace(sign, words) }
        said = said.replace(BIG) { found ->
            val (sign, from, to) = found.destructured
            " ${WIDE.getValue(sign[0])}${if (from.isEmpty()) "" else " from ${flat(from)}"}${if (to.isEmpty()) "" else " to ${flat(to)}"} of "
        }
        said = said.replace(RAISED) { power(flat(it.value)) }.replace(POWER) { power(it.groupValues[1] + it.groupValues[2]) }.replace(LOWERED) { " ${flat(it.value)} " }
        if (formula) said = said.replace("/", " / ").replace(Regex("[-+=<>]"), " $0 ")
        said = said.map { SIGNS[it]?.let { word -> " $word " } ?: it.toString() }.joinToString("")
        return said.split(' ').filter(String::isNotEmpty).joinToString(" ") { ALONE[it] ?: if (formula && it == "/") "over" else it }.replace(SPACED, "$1").replace("( ", "(").replace(" )", ")")
    }

    /** The finished words: addresses by their site, nothing in empty brackets. */
    fun links(text: String) = text.replace(LINK, "$1").replace(HOLLOW, "")
}

// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

package app.bleep.text

/** A coloured part of some code. */
data class Tint(val kind: TintKind, val start: Int, val end: Int)

enum class TintKind { KEY, TEXT, NUMBER, NOTE, NAME, ADDED, REMOVED }

/** Colours code by its shape: words, texts, numbers and notes. Not a parser, so it is quick and never fails. */
object Tints {
    private val WORDS = setOf(
        "abstract", "and", "as", "assert", "async", "await", "break", "case", "catch", "class", "const", "continue", "crate", "def", "default", "defer", "del", "delete",
        "do", "elif", "else", "enum", "except", "export", "extends", "extern", "final", "finally", "fn", "for", "foreach", "from", "fun", "func", "function", "global", "go",
        "goto", "if", "impl", "implements", "import", "in", "inline", "instanceof", "interface", "is", "lambda", "let", "loop", "match", "mod", "module", "mut", "namespace", "new",
        "nonlocal", "not", "object", "of", "operator", "or", "override", "package", "pass", "private", "protected", "pub", "public", "raise", "readonly", "ref", "return", "sealed",
        "select", "static", "struct", "super", "suspend", "switch", "synchronized", "template", "this", "self", "throw", "throws", "trait", "try", "type", "typedef", "typeof", "union",
        "unsafe", "use", "using", "val", "var", "virtual", "void", "volatile", "when", "where", "while", "with", "yield", "then", "fi", "done", "esac", "echo", "export", "local",
        "true", "false", "null", "None", "True", "False", "nil", "undefined", "int", "float", "double", "bool", "boolean", "string", "str", "char", "long", "byte", "number", "any",
    )
    private val SQL = setOf(
        "select", "from", "where", "insert", "into", "values", "update", "set", "delete", "create", "table", "index", "view", "drop", "alter", "add", "column", "join", "left", "right",
        "inner", "outer", "on", "group", "by", "order", "having", "limit", "offset", "union", "all", "distinct", "as", "and", "or", "not", "null", "primary", "key", "foreign",
        "references", "default", "unique", "case", "when", "then", "else", "end", "in", "is", "like", "between", "exists", "with", "asc", "desc", "count", "sum", "avg", "min", "max",
    )
    private val HASH = setOf("py", "python", "sh", "bash", "zsh", "shell", "yaml", "yml", "toml", "rb", "ruby", "r", "perl", "make", "makefile", "dockerfile", "ini", "conf", "powershell", "ps1", "elixir", "nix", "cmake")
    private val PLAIN = setOf("", "text", "txt", "plain", "plaintext", "output", "log", "markdown", "md")

    fun of(code: String, language: String): List<Tint> {
        val name = language.lowercase()
        if (code.length > 60_000) return emptyList()
        return when (name) {
            in PLAIN -> emptyList()
            "diff", "patch" -> lines(code)
            else -> read(code, name)
        }
    }

    private fun lines(code: String): List<Tint> {
        val out = ArrayList<Tint>()
        var at = 0
        for (line in code.split("\n")) {
            val kind = when {
                line.startsWith("+++") || line.startsWith("---") || line.startsWith("diff ") || line.startsWith("index ") -> TintKind.NOTE
                line.startsWith("@@") -> TintKind.NUMBER
                line.startsWith("+") -> TintKind.ADDED
                line.startsWith("-") -> TintKind.REMOVED
                else -> null
            }
            if (kind != null) out += Tint(kind, at, at + line.length)
            at += line.length + 1
        }
        return out
    }

    private fun read(s: String, name: String): List<Tint> {
        val out = ArrayList<Tint>()
        val sql = name == "sql" || name == "postgresql" || name == "sqlite"
        val hash = name in HASH
        val markup = name in setOf("html", "xml", "svg", "vue", "astro")
        val css = name in setOf("css", "scss", "less")
        val json = name.startsWith("json")
        val slashes = !hash && !sql && !markup && !json
        var i = 0
        while (i < s.length) {
            val c = s[i]
            val start = i
            when {
                markup && s.startsWith("<!--", i) -> { i = s.end("-->", i + 4); out += Tint(TintKind.NOTE, start, i) }
                slashes && s.startsWith("/*", i) -> { i = s.end("*/", i + 2); out += Tint(TintKind.NOTE, start, i) }
                (slashes && !css && s.startsWith("//", i)) || (hash && c == '#' && (i == 0 || s[i - 1].isWhitespace())) || (sql && s.startsWith("--", i)) -> {
                    i = s.lineEnd(i); out += Tint(TintKind.NOTE, start, i)
                }
                s.startsWith("\"\"\"", i) || s.startsWith("'''", i) -> { i = s.end(s.substring(i, i + 3), i + 3); out += Tint(TintKind.TEXT, start, i) }
                c == '"' || c == '`' || (c == '\'' && (i == 0 || !s[i - 1].isLetterOrDigit())) -> {
                    i = s.quoteEnd(i)
                    val label = json && s.drop1(i)?.let { it == ':' } == true
                    out += Tint(if (label) TintKind.NAME else TintKind.TEXT, start, i)
                }
                c.isDigit() && (i == 0 || !(s[i - 1].isLetterOrDigit() || s[i - 1] == '_')) -> {
                    while (i < s.length && (s[i].isLetterOrDigit() || s[i] == '.' || s[i] == '_') && !(s[i] == '.' && s.getOrNull(i + 1) == '.')) i++
                    out += Tint(TintKind.NUMBER, start, i)
                }
                c.isLetter() || c == '_' || c == '@' || c == '$' -> {
                    i++
                    while (i < s.length && (s[i].isLetterOrDigit() || s[i] == '_' || (css && s[i] == '-'))) i++
                    val word = s.substring(start, i)
                    val before = s.getOrNull(start - 1)
                    when {
                        markup && (before == '<' || (before == '/' && s.getOrNull(start - 2) == '<')) -> out += Tint(TintKind.KEY, start, i)
                        css && s.drop1(i) == ':' -> out += Tint(TintKind.NAME, start, i)
                        c == '@' -> out += Tint(TintKind.NAME, start, i)
                        sql && word.lowercase() in SQL -> out += Tint(TintKind.KEY, start, i)
                        !sql && !css && !markup && word in WORDS && before != '.' -> out += Tint(TintKind.KEY, start, i)
                        s.getOrNull(i) == '(' && !markup -> out += Tint(TintKind.NAME, start, i)
                    }
                }
                else -> i++
            }
        }
        return out
    }

    private fun String.drop1(at: Int): Char? {
        var i = at
        while (i < length && this[i] == ' ') i++
        return getOrNull(i)
    }

    private fun String.end(mark: String, from: Int): Int = indexOf(mark, from).let { if (it < 0) length else it + mark.length }
    private fun String.lineEnd(from: Int): Int = indexOf('\n', from).let { if (it < 0) length else it }

    private fun String.quoteEnd(at: Int): Int {
        val mark = this[at]
        var i = at + 1
        while (i < length) {
            when (this[i]) {
                '\\' -> i++
                mark -> return i + 1
                '\n' -> if (mark != '`') return i
            }
            i++
        }
        return length
    }
}

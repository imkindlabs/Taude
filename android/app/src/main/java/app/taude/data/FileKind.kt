// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.data

/** What a file is: that decides its sign, where it is filed, and how it opens. */
enum class FileKind { PICTURE, VIDEO, SOUND, PDF, TABLE, SLIDES, WRITING, WEB, CODE, OTHER;

    companion object {
        private val ENDINGS = mapOf(
            PICTURE to "png jpg jpeg webp gif bmp heic heif avif",
            VIDEO to "mp4 mov webm mkv m4v 3gp",
            SOUND to "mp3 wav ogg oga opus flac m4a aac",
            PDF to "pdf",
            TABLE to "csv tsv xls xlsx xlsm ods",
            SLIDES to "ppt pptx odp key",
            WRITING to "md markdown txt text log rtf doc docx odt tex rst srt vtt",
            // A drawing in lines is a page to the phone: it has no other way to show one.
            WEB to "html htm xhtml svg",
            CODE to "py js mjs cjs ts tsx jsx json jsonl sh bash bat cmd ps1 css scss less sql yaml yml toml ini cfg conf env xml java kt kts c h cc cpp hpp cs go rs rb php swift dart lua r pl scala vue svelte gradle properties lock diff patch ipynb",
        ).flatMap { (kind, all) -> all.split(' ').map { it to kind } }.toMap()

        fun endings(kind: FileKind): Set<String> = ENDINGS.filterValues { it == kind }.keys

        /** The name says more than the type: a computer calls half of all files "octet-stream". */
        fun of(name: String, type: String = ""): FileKind {
            ENDINGS[ending(name)]?.let { return it }
            val plain = type.substringBefore(';').trim().lowercase()
            return when {
                plain == "image/svg+xml" || plain == "text/html" -> WEB
                plain.startsWith("image/") -> PICTURE
                plain.startsWith("video/") -> VIDEO
                plain.startsWith("audio/") -> SOUND
                plain == "application/pdf" -> PDF
                "spreadsheet" in plain || "ms-excel" in plain || plain == "text/csv" || plain == "text/tab-separated-values" -> TABLE
                "presentation" in plain || "powerpoint" in plain -> SLIDES
                "wordprocessing" in plain || plain == "application/msword" || plain == "text/plain" || plain == "text/markdown" -> WRITING
                plain == "application/json" || plain == "application/xml" || plain.startsWith("text/") -> CODE
                else -> OTHER
            }
        }

        /** Nothing for a name that only begins with a dot, or that has no ending. */
        fun ending(name: String): String {
            val at = name.lastIndexOf('.')
            return if (at <= 0 || at == name.lastIndex) "" else name.substring(at + 1).lowercase()
        }
    }
}

/** The drawers of the Files page. */
enum class Drawer(val title: String, private vararg val kinds: FileKind) {
    PICTURES("Pictures", FileKind.PICTURE, FileKind.VIDEO),
    DOCUMENTS("Documents", FileKind.PDF, FileKind.TABLE, FileKind.SLIDES, FileKind.WRITING),
    CODE("Code", FileKind.CODE, FileKind.WEB),
    SOUND("Sound", FileKind.SOUND);

    fun has(kind: FileKind) = kind in kinds
}

val LibraryItem.kind get() = FileKind.of(fileName.ifBlank { name }, contentType)

/** With an ending, whatever it was renamed to: other apps go by that. */
val LibraryItem.fullName: String get() {
    val shown = name.ifBlank { fileName }
    val ending = FileKind.ending(fileName)
    return if (ending.isEmpty() || FileKind.ending(shown) == ending) shown else "$shown.$ending"
}

/** What the computer hands out. Of a document whose words were all that was kept, that is a text; a table or some code is itself one. */
val LibraryItem.handedName: String get() = if (!textOnly || FileKind.ending(fullName) in LETTERS) fullName else "$fullName.txt"

private val LETTERS = "csv tsv md markdown txt text log tex rst srt vtt html htm xhtml svg".split(' ') + FileKind.endings(FileKind.CODE)

/** Every word somewhere in the name or in the name of the chat, in any order. */
fun LibraryItem.answers(words: String): Boolean =
    words.split(' ').all { it.isEmpty() || fullName.contains(it, ignoreCase = true) || threadTitle.orEmpty().contains(it, ignoreCase = true) }

/** A name that any phone can store, with its ending. */
fun safeName(name: String): String {
    val clean = name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim().trimStart('.').trimEnd('.', ' ')
    if (clean.isEmpty()) return "file"
    if (clean.length <= 80) return clean
    val ending = FileKind.ending(clean).takeIf { it.length in 1..10 }
    return if (ending == null) clean.take(80) else clean.take(79 - ending.length).trimEnd() + "." + ending
}

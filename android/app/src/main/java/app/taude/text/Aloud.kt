// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.text

/** A piece of speech as the computer sends it: plain samples of 16 bits. */
class Sound(val rate: Int, val channels: Int, val samples: ByteArray) {
    val frames get() = samples.size / (2 * channels)
}

/** What is in a WAV [file], or null when it is something this phone can't play as it is. */
fun soundOf(file: ByteArray): Sound? {
    fun two(at: Int) = (file[at].toInt() and 0xff) or (file[at + 1].toInt() and 0xff shl 8)
    fun four(at: Int) = two(at).toLong() or (two(at + 2).toLong() shl 16)
    fun name(at: Int) = String(file, at, 4, Charsets.ISO_8859_1)
    if (file.size < 12 || name(0) != "RIFF" || name(8) != "WAVE") return null
    var at = 12
    var rate = 0
    var channels = 0
    var plain = false
    while (at + 8 <= file.size) {
        val kind = name(at)
        val size = four(at + 4)
        val from = at + 8
        if (kind == "fmt " && from + 16 <= file.size) {
            plain = two(from) in listOf(1, 0xfffe) && two(from + 14) == 16
            channels = two(from + 2)
            rate = four(from + 4).toInt()
        }
        if (kind == "data") {
            if (!plain || channels !in 1..2 || rate !in 4_000..192_000) return null
            // Sound that was sent while it was made names a length that isn't there.
            val end = minOf(from + size, file.size.toLong()).toInt()
            return Sound(rate, channels, file.copyOfRange(from, end - (end - from) % (2 * channels)))
        }
        val next = from + size + size % 2
        if (next > file.size) return null
        at = next.toInt()
    }
    return null
}

private const val FEWEST_LETTERS = 60
private const val MOST_LETTERS = 300

/**
 * How many of the [waiting] sentences are asked for together. A piece has to be there before the one before it, of
 * [before] letters, has been said: the first is short, so it is heard soon, and the next ones grow.
 */
fun together(waiting: List<String>, before: Int): Int {
    val most = (before * 5 / 2).coerceIn(FEWEST_LETTERS, MOST_LETTERS)
    var letters = 0
    waiting.forEachIndexed { at, sentence ->
        letters += sentence.length + 1
        if (at > 0 && letters > most) return at
    }
    return waiting.size
}

/** A sentence without an end, cut between words into parts that can be asked for. */
fun parts(sentence: String): List<String> {
    if (sentence.length <= MOST_LETTERS * 2) return listOf(sentence)
    val cut = sentence.lastIndexOf(' ', MOST_LETTERS).takeIf { it > 0 } ?: MOST_LETTERS
    return listOf(sentence.take(cut)) + parts(sentence.drop(cut).trimStart())
}

/** Letters only one language, or nearly only one, is written with. Looked at in this order. */
private val SCRIPTS = listOf(
    "ja" to "\\u3040-\\u30ff", "ko" to "\\uac00-\\ud7af", "zh" to "\\u4e00-\\u9fff", "th" to "\\u0e00-\\u0e7f", "he" to "\\u0590-\\u05ff",
    "hi" to "\\u0900-\\u097f", "el" to "\\u0370-\\u03ff", "fa" to "\\u067e\\u0686\\u0698\\u06af\\u06cc", "ar" to "\\u0600-\\u06ff",
    "uk" to "\\u0456\\u0457\\u0454\\u0491\\u0406\\u0407\\u0404\\u0490", "ru" to "\\u0400-\\u04ff",
).map { (code, letters) -> code to Regex("[$letters]") }

/** Small words that turn up in nearly every sentence; the same ones the desktop goes by. */
private val SMALL = mapOf(
    "en" to "the and is are to of in it that this with for you was not have on be can i",
    "de" to "der die das und ist nicht ein eine ich du mit für auf den dem zu es auch sich wird sind",
    "fr" to "le la les des est et une un pas que dans pour vous je ce sur avec au qui sont",
    "es" to "el la los las es y una un no que en para con por se del lo está como más",
    "it" to "il la che è di un una non per con sono del della le gli si questo nel ho più",
    "pt" to "o a os as é e um uma não que em para com por do da se está você mais",
    "nl" to "de het een en is niet van ik je dat op te met voor zijn er maar ook wordt aan",
    "pl" to "i w nie na się to jest z że do jak o co ale po tak czy są dla przez",
    "sv" to "och är det att en ett som på inte jag för med av den har till om kan du var",
    "tr" to "ve bir bu için ile de da çok ne var değil gibi daha olarak ben sen o ama kadar mı",
    "cs" to "a je se na to že v s není jsem pro jako ale do tak co jsou by už nebo",
    "id" to "yang dan di ini itu untuk dengan tidak dari ke pada adalah saya anda akan bisa ada juga atau sudah",
    "vi" to "và là của không có được cho một này trong với người bạn các tôi đã những để khi thì",
).mapValues { (_, words) -> words.split(' ').toSet() }

private val WORD = Regex("[\\p{L}\\p{M}]+")

/** The language [text] is most likely written in; null when there is too little to tell. */
fun spokenLanguage(text: String): String? {
    val start = text.take(4_000)
    val letters = start.count { it.isLetter() }
    if (letters == 0) return null
    for ((code, script) in SCRIPTS) {
        // Japanese, Persian and Ukrainian share most of their letters with a neighbour; a few of their own tell.
        val enough = if (code == "ja" || code == "fa" || code == "uk") 0.03 else 0.3
        if (script.findAll(start).count().toDouble() / letters >= enough) return code
    }
    val words = WORD.findAll(start.lowercase()).map { it.value }.toList()
    val hits = SMALL.map { (code, list) -> code to words.count { it in list } }.sortedByDescending { it.second }
    return hits[0].first.takeIf { hits[0].second >= 2 && hits[0].second > hits[1].second }
}

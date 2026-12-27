// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

package app.bleep.ui

import app.bleep.data.Message
import app.bleep.data.Part
import app.bleep.text.Markdown

private val OFFERS = listOf(
    Regex("""(?:^|[^\w])(?:do you |would you )?(?:want|like) me to (.+)\?$""", RegexOption.IGNORE_CASE),
    Regex("""(?:^|[^\w])(?:should|shall|can|may) I (?:also |now |just |go ahead and )?(.+)\?$""", RegexOption.IGNORE_CASE),
)
private val WORD = Regex("""[A-Za-z]+(?:['’][a-z]+)?""")
private const val LONGEST = 64

/**
 * What a person would most likely say to the offer an answer ends with: "Want me to open it?" becomes
 * "Yes, open it". It is read from the words that are there, so it is instant, free and the same on every model.
 */
fun nextWords(answer: String): String? {
    val last = answer.trim().split(Regex("""\n\s*\n""")).lastOrNull()?.let { Markdown.plain(it) }?.replace(Regex("""\s+"""), " ")?.trim() ?: return null
    if (!last.endsWith('?')) return null
    // Only the last sentence: what stands before it is not the question.
    val sentence = last.split(Regex("""(?<=[.!?:])\s+(?=[A-Z"“])""")).last()
    val offer = OFFERS.firstNotNullOfOrNull { it.find(sentence)?.groupValues?.get(1) }?.trim() ?: return null
    // "This or that?" is a choice, and yes is no answer to it.
    if (Regex("""\bor\b""", RegexOption.IGNORE_CASE).containsMatchIn(offer) || offer.length > LONGEST) return null
    val turned = WORD.replace(offer) {
        when (it.value.lowercase()) {
            "your" -> "my"
            "you" -> "me"
            "yours" -> "mine"
            "my" -> "your"
            "me" -> "you"
            "you're" -> "I'm"
            "i" -> "you"
            else -> it.value
        }
    }
    return "Yes, $turned"
}

/** The words to offer after the last message, or nothing. */
fun nextFor(messages: List<Message>): String? {
    val last = messages.lastOrNull()?.takeIf { it.role == "assistant" && it.info?.incomplete == null } ?: return null
    return nextWords(last.parts.lastOrNull { it.t == Part.TEXT && it.x.isNotBlank() }?.x ?: return null)
}

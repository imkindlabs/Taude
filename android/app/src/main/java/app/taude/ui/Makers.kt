// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors

package app.taude.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.taude.R
import app.taude.data.Model

/** Who made a model, or who answers for it. The pictures are the ones the desktop shows. */
enum class Maker(val picture: Int, val fills: Boolean = false, val plain: Boolean = false) {
    NVIDIA(R.drawable.maker_nvidia), DEEPSEEK(R.drawable.maker_deepseek), MICROSOFT(R.drawable.maker_microsoft), QWEN(R.drawable.maker_qwen),
    MOONSHOT(R.drawable.maker_moonshot, fills = true), ZAI(R.drawable.maker_zai, fills = true), XAI(R.drawable.maker_xai), MINIMAX(R.drawable.maker_minimax),
    LIQUID(R.drawable.maker_liquid), THINKING(R.drawable.maker_thinkingmachines, fills = true), FOREST(R.drawable.maker_blackforest, fills = true),
    LTX(R.drawable.maker_ltx, fills = true), OPENMOSS(R.drawable.maker_openmoss), ORNITH(R.drawable.maker_ornith, fills = true),
    RECURSIVE(R.drawable.maker_recursivesi, plain = true), HUGGINGFACE(R.drawable.maker_huggingface), IBM(R.drawable.maker_ibm, fills = true),
    COHERE(R.drawable.maker_cohere), OPENAI(R.drawable.maker_openai), GOOGLE(R.drawable.maker_google), MISTRAL(R.drawable.maker_mistral), META(R.drawable.maker_meta),
    GEMINI(R.drawable.maker_gemini), CLAUDE(R.drawable.maker_claude), PERPLEXITY(R.drawable.maker_perplexity),
    OPENROUTER(R.drawable.maker_openrouter), VLLM(R.drawable.maker_vllm), SGLANG(R.drawable.maker_sglang), OLLAMA(R.drawable.maker_ollama),
    LLAMACPP(R.drawable.maker_llamacpp), OPENCODE(R.drawable.maker_opencode), BEDROCK(R.drawable.maker_bedrock), VERTEX(R.drawable.maker_vertex), VERCEL(R.drawable.maker_vercel),
}

/** First match wins: "Llama-3.3-Nemotron" is NVIDIA's and "DeepSeek-R1-Distill-Qwen" is DeepSeek's. */
private val NAMES = listOf(
    Maker.NVIDIA to "nemotron|minitron|mistral-nemo|opencodereasoning|cosmos",
    Maker.DEEPSEEK to "deepseek|mai-ds",
    Maker.ORNITH to "ornith", Maker.RECURSIVE to "flint",
    Maker.QWEN to "qwen|qwq|qvq", Maker.MOONSHOT to "kimi|moonlight", Maker.ZAI to "glm|chatglm|codegeex",
    Maker.OPENAI to "gpt|chatgpt|o[134]|codex", Maker.CLAUDE to "claude", Maker.GEMINI to "gemini",
    Maker.GOOGLE to "(?:code|recurrent|shield|med|function|translate|t5|embedding|tx|pali)?gemma|alphagenome|videoprism|bert",
    Maker.MISTRAL to "mistral|mixtral|codestral|pixtral|devstral|ministral|voxtral|magistral",
    Maker.XAI to "grok", Maker.MINIMAX to "minimax", Maker.LIQUID to "lfm", Maker.THINKING to "inkling", Maker.FOREST to "flux", Maker.LTX to "ltx",
    Maker.OPENMOSS to "moss", Maker.HUGGINGFACE to "smollm|smolvlm", Maker.IBM to "granite|granitelib", Maker.COHERE to "c4ai|command|aya",
    Maker.PERPLEXITY to "sonar", Maker.MICROSOFT to "phi|nextcoder",
    Maker.META to "(?:meta-|code)?llama|llamaguard|muse",
).map { (maker, names) -> maker to Regex("(?:^|[-_. /])(?:$names)(?![a-z])", RegexOption.IGNORE_CASE) }

private val CONNECTIONS = mapOf(
    "openai" to Maker.OPENAI, "openai_codex" to Maker.OPENAI, "mistral" to Maker.MISTRAL, "deepseek" to Maker.DEEPSEEK, "huggingface" to Maker.HUGGINGFACE,
    "qwen" to Maker.QWEN, "qwencloud" to Maker.QWEN, "minimax" to Maker.MINIMAX, "xai" to Maker.XAI, "nvidia" to Maker.NVIDIA, "cohere" to Maker.COHERE,
    "azure" to Maker.MICROSOFT, "gemini" to Maker.GEMINI, "anthropic" to Maker.CLAUDE, "claude_agent" to Maker.CLAUDE, "openrouter" to Maker.OPENROUTER,
    "vllm" to Maker.VLLM, "sglang" to Maker.SGLANG, "ollama" to Maker.OLLAMA, "llama_cpp" to Maker.LLAMACPP, "liquid" to Maker.LIQUID,
    "opencode" to Maker.OPENCODE, "opencode_go" to Maker.OPENCODE, "zai" to Maker.ZAI, "kimi" to Maker.MOONSHOT, "vertex" to Maker.VERTEX,
    "bedrock" to Maker.BEDROCK, "perplexity" to Maker.PERPLEXITY, "vercel" to Maker.VERCEL,
)

fun makerOf(name: String): Maker? {
    // A folder's or an uploader's name says nothing about who made the model.
    val own = name.replace('\\', '/').trimEnd('/').substringAfterLast('/')
    return NAMES.firstOrNull { (_, pattern) -> pattern.containsMatchIn(own) }?.first
}

fun connectionMaker(kind: String?): Maker? = CONNECTIONS[kind]

fun makerOf(model: Model): Maker? = makerOf(model.name.ifBlank { model.id }) ?: connectionMaker(model.kind)

/** A maker's logo on a small tile, or the first letter where nobody is known. */
@Composable
fun Logo(maker: Maker?, name: String, modifier: Modifier = Modifier, size: Dp = 26.dp) {
    val shape = RoundedCornerShape(percent = 30)
    if (maker == null) {
        Box(modifier.size(size).clip(shape).background(look.pressed), Alignment.Center) { Words(name.trim().take(1).uppercase(), style = Type.note, color = look.soft) }
        return
    }
    Box(modifier.size(size).clip(shape).background(Color.White)) {
        Image(
            painterResource(maker.picture), null, Modifier.fillMaxSize().padding(if (maker.fills) 0.dp else size * 0.13f),
            colorFilter = if (maker.plain) ColorFilter.tint(Color.Black) else null,
        )
    }
}

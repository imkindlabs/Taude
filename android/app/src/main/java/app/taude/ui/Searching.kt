// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.taude.Hub
import app.taude.data.Settings
import app.taude.phone.Finder
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Who searches for the chats on this phone. */
@Composable
fun SearchingPage(app: Hub, settings: Settings) {
    val web = app.phone.web
    val now by web.finding.collectAsStateWithLifecycle()
    val linked = app.remote.collectAsStateWithLifecycle().value != null
    Group {
        SwitchLine("Search in new chats", settings.search, { on -> app.set { it.copy(search = on) } }, "Change it in any chat, behind the plus", Icons.Globe)
    }
    Group(
        title = if (linked) "Who searches for chats on this phone" else "Who searches",
        note = "Before a model answers, Taude searches, opens the first pages and hands it what they say. What it searches for goes to the one you choose here, and the pages it opens see a visit from your phone." +
            if (linked) " Chats with your computer search the way it is set up there." else "",
    ) {
        Finder.entries.forEach { finder ->
            val ready = now.ready(finder)
            Line(finder.title, detail = finder.about, onClick = {
                if (ready) app.act { web.use(finder) } else app.stage.open { FinderSheet(app, it, finder) }
            }, end = {
                if (finder == now.finder) Sign(Icons.Tick, Modifier.semantics { contentDescription = "Chosen" }, look.blue, 18.dp)
                if (ready && finder != Finder.FREE) IconButton(Icons.Pencil, if (finder.keyed) "Change the key for ${finder.title}" else "Change the address", { app.stage.open { FinderSheet(app, it, finder) } }, color = look.soft)
            })
        }
    }
}

/** Takes a key or an address and tries it with a real search before it is kept. */
@Composable
private fun FinderSheet(app: Hub, layer: Layer, finder: Finder) {
    val context = LocalContext.current
    val web = app.phone.web
    val now by web.finding.collectAsStateWithLifecycle()
    val known = now.ready(finder)
    val text = remember { TextFieldState(if (finder.keyed) "" else now.address) }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val ready = !busy && text.text.isNotBlank()
    fun connect() {
        if (!ready) return
        busy = true
        problem = null
        app.scope.launch {
            try {
                web.use(finder, text.text.toString(), text.text.toString())
                layer.close()
                app.stage.say("${finder.title} searches from now on")
            } catch (gone: CancellationException) {
                throw gone
            } catch (no: IOException) {
                problem = no.message ?: "That didn't work."
            } finally {
                busy = false
            }
        }
    }
    Sheet(layer, finder.title) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(12.dp)) {
            if (finder.keyed) Field(text, if (known) "Paste another key" else "Paste your key", Modifier.fillMaxWidth(), icon = Icons.Key, secret = true, onDone = { connect() })
            else Field(
                text, "Address, such as 192.168.1.20:8888", Modifier.fillMaxWidth(),
                options = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Uri), onDone = { connect() },
            )
            problem?.let { Words(it, style = Type.small, color = look.warn) }
            Words(
                if (finder.keyed) "The key is kept in this phone's own safe and goes only to ${finder.title}, which may charge you for searches. It is tried with one search first."
                else "Your phone asks it directly. In its settings.yml, json has to be among the formats under search.",
                style = Type.note, color = look.soft,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (known) WideButton("Remove", { app.act { web.forget(finder); layer.close(); app.stage.say("Removed") } }, Modifier.weight(1f), icon = Icons.Bin)
                else if (finder.keyed) WideButton("Get a key", { openLink(context, finder.keys) }, Modifier.weight(1f), icon = Icons.Globe)
                WideButton(if (busy) "Trying it" else "Connect", { connect() }, Modifier.weight(1f), Look3.MAIN, ready)
            }
        }
        SheetEnd()
    }
}

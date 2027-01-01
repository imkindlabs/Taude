// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import app.taude.data.Settings
import app.taude.line.Line
import app.taude.ui.Corners
import java.io.File
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class CornersTest {
    private fun stored(text: String) = Corners.of(Line.json.decodeFromString<Settings>(text).corners)

    @Test
    fun `Boxy until somebody chooses, also on a phone that stored its settings before there was a choice`() {
        assertSame(Corners.BOXY, Corners.of(Settings().corners))
        assertSame(Corners.BOXY, stored("""{"look":"dark"}"""))
    }

    @Test
    fun `the choice is stored`() {
        assertSame(Corners.MIXED, stored(Line.json.encodeToString(Settings(corners = "mixed"))))
        assertSame(Corners.ROUND, stored(Line.json.encodeToString(Settings(corners = "round"))))
        assertSame(Corners.BOXY, stored(Line.json.encodeToString(Settings(corners = "boxy"))))
    }

    @Test
    fun `a word nobody knows is Boxy`() {
        for (word in listOf("bulgy", "", "Round")) assertSame(Corners.BOXY, Corners.of(word))
        assertSame(Corners.BOXY, stored("""{"corners":"bulgy"}"""))
    }

    @Test
    fun `Boxy has no pill, no circle and no extra room`() {
        val boxy = Corners.BOXY
        assertEquals(RoundedCornerShape(12.dp), boxy.pill)
        assertEquals(boxy.pill, boxy.small)
        assertEquals(boxy.pill, boxy.chip)
        assertEquals(boxy.pill, boxy.option)
        assertEquals(boxy.box, boxy.picture)
        assertEquals(5.dp, boxy.orFull(5.dp))
        assertEquals(0.dp, boxy.ends + boxy.chipEnds)
    }

    @Test
    fun `no screen asks which of the three it is`() {
        val asks = Regex("Corners\\.(BOXY|MIXED|ROUND)|corners ==")
        val who = File("src/main/java/app/taude").walk().filter { it.extension == "kt" && it.name != "Corners.kt" && asks.containsMatchIn(it.readText()) }
        assertEquals(emptyList<String>(), who.map { it.name }.toList())
    }
}

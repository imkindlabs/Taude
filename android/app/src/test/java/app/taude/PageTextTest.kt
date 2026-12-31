// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude

import app.taude.text.PageText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PageTextTest {
    @Test fun `what a person reads stays, the rest goes`() {
        val html = """<!DOCTYPE html><html><head><title>Bread</title><style>p{color:red}</style></head><body class="js-hidden">
            <nav><ul><li>Home</li><li><nav>Shop</nav></li></ul></nav><script>if (a < b) { document.write("<p>no</p>") }</script>
            <!-- <p>not this</p> --><h1>Rye&nbsp;bread</h1><p>Mix   the <b>flour</b>
            &amp; water &#8211; 5 &lt; 6 &Uuml;ber &eacute;t&eacute; &unknown;.</p><div hidden>secret</div><div style="display: none">gone</div>
            <img alt="a > b" src=x><ul><li>Salt<li>Yeast</ul><table><tr><th>Time</th><th>Heat</th></tr><tr><td>1 h</td><td>220 °C</td></tr></table>
            <pre>a  b
  c</pre><footer>Imprint</footer></body></html>"""
        assertEquals(
            "Rye bread\nMix the flour & water – 5 < 6 Über été &unknown;.\n- Salt\n- Yeast\nTime | Heat\n1 h | 220 °C\na  b\n  c",
            PageText.of(html),
        )
    }

    @Test fun `the page's own part is enough when it is long enough`() {
        val long = "The oven must be hot. ".repeat(30)
        assertEquals(long.trim(), PageText.of("<div>Cookies!</div><main><p>$long</p></main><div>More</div>"))
        assertEquals("Cookies!\nshort\nMore", PageText.of("<div>Cookies!</div><main><p>short</p></main><div>More</div>"))
    }

    @Test fun `broken pages are read as far as they go`() {
        assertEquals("a < b", PageText.of("a < b"))
        assertEquals("Hello", PageText.of("<p>Hello<script>x"))
        assertEquals("one\ntwo", PageText.of("<nav><p>one<p>two"))
        assertEquals("", PageText.of("<div class=\"x"))
        assertEquals("", PageText.of(""))
        // Many that never end must not take for ever.
        val start = System.nanoTime()
        PageText.of("<nav>x".repeat(60_000))
        PageText.of("<aside><b>x".repeat(60_000) + "</aside>".repeat(60_000))
        PageText.of("<!--".repeat(100_000))
        assertTrue((System.nanoTime() - start) / 1_000_000 < 4_000)
    }

    @Test fun `of a long page only what matters is kept, in its order`() {
        val page = (1..200).joinToString("\n") { if (it == 120) "The bridge was opened in 1932 by the governor of the state." else if (it == 60) "A bridge needs paint every few years, and this one is no exception." else "Sentence number $it talks about something else entirely, on and on." }
        val told = PageText.about(page, "When was the bridge opened?", 400)
        assertTrue(told, told.length <= 400)
        assertTrue(told.indexOf("needs paint") in 0 until told.indexOf("1932"))
        assertTrue("…" in told)
        assertEquals("short", PageText.about("short", "x", 400))
        assertEquals(300, PageText.about("x".repeat(5_000), "nothing here", 300).length)
        assertTrue("橋は1932年" in PageText.about("関係ない文章です。".repeat(80) + "\n橋は1932年に開通しました。\n" + "関係ない文章です。".repeat(80), "橋の開通はいつ", 200))
        assertFalse("\n…\n…" in told)
    }
}

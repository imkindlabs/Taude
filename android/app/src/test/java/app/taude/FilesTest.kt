// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude

import app.taude.data.Drawer
import app.taude.data.FileKind
import app.taude.data.LibraryItem
import app.taude.data.answers
import app.taude.data.fullName
import app.taude.data.handedName
import app.taude.data.safeName
import app.taude.text.Cells
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FilesTest {
    @Test fun `the ending says what a file is, and the type helps where there is none`() {
        assertEquals(FileKind.PICTURE, FileKind.of("Beach.JPG", "application/octet-stream"))
        assertEquals(FileKind.TABLE, FileKind.of("sales.csv", "text/plain"))
        assertEquals(FileKind.WEB, FileKind.of("logo.svg", "image/svg+xml"))
        assertEquals(FileKind.PICTURE, FileKind.of("Pasted picture", "image/png"))
        assertEquals(FileKind.WRITING, FileKind.of("letter", "application/vnd.openxmlformats-officedocument.wordprocessingml.document"))
        assertEquals(FileKind.PDF, FileKind.of("scan", "application/pdf; charset=binary"))
        assertEquals(FileKind.OTHER, FileKind.of("backup.zip", "application/zip"))
        assertEquals("", FileKind.ending(".gitignore"))
        assertEquals("", FileKind.ending("ends with."))
    }

    @Test fun `every kind but the unknown has one drawer`() {
        FileKind.entries.forEach { kind -> assertEquals("$kind", if (kind == FileKind.OTHER) 0 else 1, Drawer.entries.count { it.has(kind) }) }
    }

    @Test fun `a renamed file keeps its ending for other apps`() {
        assertEquals("Invoice May.pdf", LibraryItem("1", name = "Invoice May", fileName = "x7.pdf").fullName)
        assertEquals("notes.md", LibraryItem("1", name = "notes.md", fileName = "notes.md").fullName)
        assertEquals("Budget v1.2.xlsx", LibraryItem("1", name = "Budget v1.2", fileName = "b.xlsx").fullName)
    }

    @Test fun `a document that was only read is a text, a table still a table`() {
        fun handed(name: String, textOnly: Boolean = true) = LibraryItem("1", name = name, fileName = name, textOnly = textOnly).handedName
        assertEquals("prices.csv", handed("prices.csv"))
        assertEquals("cleanup.py", handed("cleanup.py"))
        assertEquals("notes.txt", handed("notes.txt"))
        assertEquals("lease.docx.txt", handed("lease.docx"))
        assertEquals("plan.pdf.txt", handed("plan.pdf"))
        assertEquals("plan.pdf", handed("plan.pdf", textOnly = false))
    }

    @Test fun `every word has to be somewhere`() {
        val file = LibraryItem("1", name = "sales.csv", fileName = "sales.csv", threadTitle = "Numbers of May")
        assertTrue(file.answers("may SALES"))
        assertTrue(file.answers(""))
        assertFalse(file.answers("sales june"))
    }

    @Test fun `names are made safe to store`() {
        assertEquals("a_b_c.txt", safeName("a/b:c.txt"))
        assertEquals("file", safeName(" ... "))
        assertEquals("_.._etc_passwd", safeName("/../etc/passwd"))
        val long = safeName("x".repeat(300) + ".docx")
        assertEquals(80, long.length)
        assertTrue(long.endsWith(".docx"))
    }

    @Test fun `a table is read with quotes, line breaks in cells and short rows`() {
        val table = Cells.read("\uFEFFName,Note,Price\r\n\"Lee, Ann\",\"said \"\"hi\"\"\nand left\",12.50\r\nBob\r\n\r\n")!!
        assertEquals(listOf("Name", "Note", "Price"), table.head)
        assertEquals(listOf("Lee, Ann", "said \"hi\"\nand left", "12.50"), table.rows[0])
        assertEquals(2, table.rows.size)
        assertEquals(listOf(false, false, true), table.numbers)
        assertFalse(table.more)
    }

    @Test fun `a table finds out what divides its cells`() {
        assertEquals(listOf("1,5", "2"), Cells.read("a;b\n1,5;2")!!.rows[0])
        assertEquals(listOf("1", "2"), Cells.read("a\tb\n1\t2", "tsv")!!.rows[0])
        assertEquals(1, Cells.read("only one column\nand a row")!!.head.size)
        assertNull(Cells.read("\n\n"))
    }

    @Test fun `a long table stops and says so`() {
        val table = Cells.read("n\n" + (1..50).joinToString("\n"), most = 10)!!
        assertEquals(10, table.rows.size)
        assertEquals("10", table.rows.last()[0])
        assertTrue(table.more)
        assertFalse(Cells.read("n\n" + (1..10).joinToString("\n"), most = 10)!!.more)
    }
}

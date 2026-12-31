// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

package app.taude

import app.taude.data.Home
import app.taude.data.Project
import app.taude.data.Settings
import app.taude.data.Tabs
import app.taude.nav.Place
import app.taude.ui.nothingIn
import app.taude.ui.workIn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StartingTest {
    private val home = Home(projects = listOf(
        Project("notes", "Notes", code = false, at = 90), Project("shop", "Shop", code = true, at = 10), Project("game", "Game", code = true, at = 50),
    ))
    private val page = Place(Tabs.CODE)

    @Test
    fun `a new session works in the last chosen project, else in the newest with a folder`() {
        assertEquals("shop", workIn(home, page, Settings(project = "shop"))?.id)
        assertEquals("game", workIn(home, page, Settings())?.id)
        // It was deleted, or it is one without a folder.
        assertEquals("game", workIn(home, page, Settings(project = "gone"))?.id)
        assertEquals("game", workIn(home, page, Settings(project = "notes"))?.id)
        assertNull(workIn(Home(projects = home.projects.take(1)), page, Settings()))
    }

    @Test
    fun `on a project's own page it is that one`() {
        assertEquals("shop", workIn(home, Place(Tabs.CODE, Place.PROJECT, "shop"), Settings(project = "game"))?.id)
    }

    @Test
    fun `git's folder alone doesn't make a project full`() {
        assertTrue(nothingIn(emptyList()))
        assertTrue(nothingIn(listOf(".git", ".gitignore")))
        assertFalse(nothingIn(listOf(".git", "index.html")))
    }
}

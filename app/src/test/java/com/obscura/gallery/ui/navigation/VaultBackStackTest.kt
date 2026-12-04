package com.obscura.gallery.ui.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VaultBackStackTest {

    @Test
    fun pushPopAndTabSwitchingMaintainPredictableHistory() {
        val nav = BackStackController(Screen.Gallery)
        assertEquals(Screen.Gallery, nav.current)
        assertFalse(nav.canPop)

        nav.switchTab(Screen.Albums)
        assertEquals(Screen.Albums, nav.current)
        assertTrue(nav.canPop)

        nav.navigate(Screen.AlbumDetail("album-1"))
        nav.navigate(Screen.Viewer(mediaId = "m-9", albumId = "album-1", orderedIds = listOf("m-9")))
        assertEquals(4, nav.entries.size)

        // Editor pushes over Viewer; popping Editor then replacing Viewer keeps clean back target
        nav.navigate(Screen.Editor("m-9"))
        assertTrue(nav.pop())
        nav.replaceTop(Screen.Viewer(mediaId = "m-9-copy"))
        assertEquals(Screen.Viewer(mediaId = "m-9-copy"), nav.current)

        assertTrue(nav.pop())
        assertEquals(Screen.AlbumDetail("album-1"), nav.current)

        // Switching to Search clears nested album history back to [Gallery, Search]
        nav.switchTab(Screen.Search)
        assertEquals(listOf(Screen.Gallery, Screen.Search), nav.entries)

        assertTrue(nav.pop())
        assertEquals(Screen.Gallery, nav.current)
        assertFalse(nav.pop())
    }
}

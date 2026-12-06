package com.gululu.aamediamate.localhttp

import org.junit.Assert.*
import org.junit.Test

class MediaSourceObserverTest {
    private data class Source(val name: String, val playing: Boolean, val hasMedia: Boolean = true)
    private fun select(sources: List<Source>, current: Source? = null) =
        MediaSourceObserver.selectPreferredSource(sources, current, { it.playing }, { it.hasMedia })

    @Test fun `playing source wins over a paused source`() {
        val paused = Source("paused", false)
        val playing = Source("playing", true)
        assertEquals(playing, select(listOf(paused, playing), paused))
    }

    @Test fun `retains current playing source if another source also reports playing`() {
        val current = Source("current", true)
        assertEquals(current, select(listOf(Source("other", true), current), current))
    }

    @Test fun `pause does not switch to an unrelated paused session`() {
        val current = Source("current", false)
        assertEquals(current, select(listOf(Source("other", false), current), current))
    }

    @Test fun `destroyed source falls back to a session with metadata`() {
        val removed = Source("removed", false)
        val next = Source("next", false)
        assertEquals(next, select(listOf(Source("empty", false, false), next), removed))
        assertNull(select(emptyList(), removed))
    }
}

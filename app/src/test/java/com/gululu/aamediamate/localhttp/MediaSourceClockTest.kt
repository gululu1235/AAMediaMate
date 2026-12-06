package com.gululu.aamediamate.localhttp

import com.gululu.aamediamate.models.MediaInfo
import org.junit.Assert.assertEquals
import org.junit.Test

class MediaSourceClockTest {
    private fun info(title: String, position: Long, now: Long, stateAt: Long = now) = MediaInfo(
        "music", "Music", title, "Artist", "Album", 180000, position, true, null, null,
        playbackStateUpdateTimeMs = stateAt, retrievedAtElapsedRealtimeMs = now
    )

    @Test fun `carried position is corrected until source reports the new track position`() {
        val clock = MediaSourceClock()
        clock.normalize(info("old", 120000, 10000), 0)
        assertEquals(0L, clock.normalize(info("new", 121000, 11000, 10000), 11000).position)
        assertEquals(1000L, clock.normalize(info("new", 122000, 12000, 10000), 11000).position)
        assertEquals(1500L, clock.normalize(info("new", 1500, 12500), 11000).position)
        assertEquals(70000L, clock.normalize(info("new", 70000, 13000), 11000).position)
    }

    @Test fun `switching sources and small seeks preserve actual position`() {
        val clock = MediaSourceClock()
        clock.normalize(info("song", 30000, 10000), 0)
        assertEquals(30200L, clock.normalize(info("song", 30200, 11000), 0).position)
        clock.clear()
        assertEquals(90000L, clock.normalize(info("other", 90000, 12000), 12000).position)
    }

    @Test fun `a fresh seek ends stale position correction immediately`() {
        val clock = MediaSourceClock()
        clock.normalize(info("old", 120000, 10000), 0)
        assertEquals(0L, clock.normalize(info("new", 121000, 11000, 10000), 11000).position)
        assertEquals(70000L, clock.normalize(info("new", 70000, 12000, 12000), 11000).position)
    }
}

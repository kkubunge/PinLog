package com.kkubunge.pinlog

import com.kkubunge.pinlog.location.MediaMetadataExtractor
import com.kkubunge.pinlog.util.TripDurationUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class MediaMetadataExtractorTest {

    @Test
    fun parsesVideoIso6709Location() {
        val pos = MediaMetadataExtractor.parseIso6709Location("+37.7956+128.8965/")
        assertNotNull(pos)
        assertEquals(37.7956, pos!!.first, 0.0001)
        assertEquals(128.8965, pos.second, 0.0001)

        val withAlt = MediaMetadataExtractor.parseIso6709Location("+33.4584+126.9425+012.34/")
        assertNotNull(withAlt)
        assertEquals(33.4584, withAlt!!.first, 0.0001)
        assertEquals(126.9425, withAlt.second, 0.0001)

        assertNull(MediaMetadataExtractor.parseIso6709Location("+0.0000+0.0000/"))
        assertNull(MediaMetadataExtractor.parseIso6709Location("invalid"))
        assertNull(MediaMetadataExtractor.parseIso6709Location(null))
    }

    @Test
    fun parsesExifAndVideoDates() {
        val exifMs = MediaMetadataExtractor.parseExifDateMillis("2025:08:15 14:30:00")
        assertNotNull(exifMs)
        assertEquals("2025-08-15", MediaMetadataExtractor.formatEpochToDateString(exifMs!!))

        val videoMs = MediaMetadataExtractor.parseVideoDateMillis("20251003T013000.000Z")
        assertNotNull(videoMs)
        assertEquals("2025-10-03", MediaMetadataExtractor.formatEpochToDateString(videoMs!!))
    }

    @Test
    fun formatsTripDurationCorrectly() {
        assertEquals("당일치기", TripDurationUtils.formatDurationLabel("2025-08-15", "2025-08-15"))
        assertEquals("1박 2일", TripDurationUtils.formatDurationLabel("2025-08-15", "2025-08-16"))
        assertEquals("2박 3일", TripDurationUtils.formatDurationLabel("2025-08-15", "2025-08-17"))
        assertEquals("3박 4일", TripDurationUtils.formatDurationLabel("2025-08-30", "2025-09-02"))
        assertEquals("당일치기", TripDurationUtils.formatDurationLabel("2025-08-15", "2025-08-10"))
    }
}

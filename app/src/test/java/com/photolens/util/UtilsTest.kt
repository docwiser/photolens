package com.photolens.util

import org.junit.Assert.assertEquals
import org.junit.Test

class UtilsTest {
    @Test fun sanitizeFileNameStripsPaths() {
        assertEquals("passwd", sanitizeFileName("../../etc/passwd"))
        assertEquals("evil.jpg", sanitizeFileName("C:\\temp\\evil.jpg"))
        assertEquals("hidden.png", sanitizeFileName("..hidden.png"))
        assertEquals("a_b.jpg", sanitizeFileName("a\u0000b.jpg"))
    }

    @Test fun sanitizeFileNameFallsBack() {
        assertEquals("image", sanitizeFileName(null))
        assertEquals("image", sanitizeFileName("..."))
        assertEquals("x", sanitizeFileName("", fallback = "x"))
    }

    @Test fun sanitizeFileNameBoundsLength() {
        assertEquals(100, sanitizeFileName("a".repeat(500)).length)
    }

    @Test fun sanitizeAlbumName() {
        assertEquals("a_b", sanitizeAlbumName("a/b"))
        assertEquals("Album", sanitizeAlbumName("   "))
        assertEquals("trip", sanitizeAlbumName(".trip"))
    }
}

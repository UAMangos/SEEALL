package com.invisible.app.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ParsingTest {
    private val kyiv = 50.45 to 30.52

    @Test fun acceptedFormats() {
        listOf(
            "50.45 30.52", "50.45, 30.52", "50.45,30.52", "50,45 30,52", "50,45; 30,52",
            "50,45, 30,52", "50.45° N 30.52° E", "50.45N, 30.52E", "N50.45 E30.52", "n 50.45 e 30.52"
        ).forEach { assertEquals(it, kyiv, parseCoordinates(it)) }
    }

    @Test fun integersAndHemispheres() {
        assertEquals(50.0 to 30.0, parseCoordinates("50,30"))
        assertEquals(-33.9 to -70.6, parseCoordinates("33.9S 70.6W"))
        assertEquals(-33.9 to 151.2, parseCoordinates("-33.9 151.2"))
    }

    @Test fun rejected() {
        listOf("", "50.45", "Киев", "91 30", "50 181", "50 27 30 31").forEach { assertNull(it, parseCoordinates(it)) }
    }

    @Test fun tvNameFilter() {
        assertFalse(Banned.containsMatchIn("Crimea TV"))
        assertTrue(Banned.containsMatchIn("Crime + Investigation"))
        assertTrue(Banned.containsMatchIn("True Crimes"))
        assertTrue(Banned.containsMatchIn("Криминальная Россия"))
    }

    @Test fun duplicates() {
        assertEquals(channelKey("Россия 1"), channelKey("Россия 1 HD +2 (Орёл) [Geo-blocked]"))
        assertEquals(stationKey("Radio ROKS"), stationKey("Radio ROKS (128k)"))
        assertEquals(stationKey("Radio ROKS"), stationKey("Radio ROKS 64 kbps AAC+"))
        assertFalse(stationKey("Radio 1") == stationKey("Radio 2"))
    }
}

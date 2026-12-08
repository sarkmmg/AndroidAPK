package com.teslakey.companion

import com.teslakey.companion.ble.VinUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VinUtilsTest {

    @Test
    fun `vinToBleLocalName computes deterministic S plus 16 hex chars plus C`() {
        val name = VinUtils.vinToBleLocalName("5YJ3E1EA1NF000001")
        assertTrue(VinUtils.isTeslaBleName(name))
        assertEquals(18, name.length)
        assertTrue(name.startsWith("S"))
        assertTrue(name.endsWith("C"))
        // Lowercase normalization check
        assertEquals(name, VinUtils.vinToBleLocalName(" 5yj3e1ea1nf000001 "))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `vinToBleLocalName rejects invalid short VIN`() {
        VinUtils.vinToBleLocalName("5YJ3E1EA")
    }

    @Test
    fun `isTeslaBleName validates advertisement format`() {
        assertTrue(VinUtils.isTeslaBleName("S0123456789abcdefC"))
        assertFalse(VinUtils.isTeslaBleName("Model3"))
        assertFalse(VinUtils.isTeslaBleName(null))
    }
}

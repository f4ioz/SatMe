package fr.f4ioz.satcombo.demo

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EmeDistanceAffichageTest {
    /** The Moon's distance is told in whole kilometres (« 402 137 km »), not cut to « 402 km » by a string joined to the wrong end. */
    @Test fun `la distance de la Lune s'ecrit en kilometres entiers`() {
        assertTrue(OngletEmePc.JS.contains("Math.round(m.dist).toLocaleString('fr-FR') + ' km'"))
        assertFalse(OngletEmePc.JS.contains("' 000 km'.replace"))
    }
}

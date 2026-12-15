package fr.f4ioz.satcombo.pc

import org.junit.Assert.assertEquals
import org.junit.Test

class ListeFt8SatelliteTest {
    @Test
    fun laListeRepartAZeroAuChangementDeSatellite() {
        val l = ListeFt8Satellite()
        assertEquals("au démarrage, tout est gardé", 0L, l.depuis(44909, 1_000L))
        assertEquals("même satellite : rien ne change", 0L, l.depuis(44909, 2_000L))
        assertEquals("autre satellite : on repart de là", 3_000L, l.depuis(43017, 3_000L))
        assertEquals(3_000L, l.depuis(43017, 9_000L))
        assertEquals("plus de satellite suivi : aussi un changement", 10_000L, l.depuis(null, 10_000L))
    }
}

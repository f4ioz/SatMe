package fr.f4ioz.satcombo.pc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class Ft8CalageTest {
    private val t0 = 1_800_000_000_000L - 1_800_000_000_000L % 7_500L

    @Test fun `un son qui arrive 0,5 s trop tard se lit dans le DT`() {
        // Eight stations in two slots, all read at 1.0 s: the nominal start is 0.5 s, so the listening is 0.5 s late.
        val l = (0 until 8).map { (t0 + (it % 2) * 7_500L + 15_000L) to 1.0 + (it % 3) * 0.02 }
        val m = Ft8Pc.calageMesure(l, t0 + 40_000L)!!
        assertEquals(510.0, m.toDouble(), 30.0)
    }

    @Test fun `un son juste ne donne rien a caler`() {
        val l = (0 until 8).map { (t0 + (it % 2) * 7_500L + 15_000L) to 0.5 }
        assertEquals(0L, Ft8Pc.calageMesure(l, t0 + 40_000L))
    }

    @Test fun `des stations en desaccord ou trop peu ne donnent aucun calage`() {
        val l = (0 until 8).map { (t0 + (it % 2) * 7_500L + 15_000L) to (if (it % 2 == 0) 0.1 else 1.6) }
        assertNull(Ft8Pc.calageMesure(l, t0 + 40_000L))
        assertNull(Ft8Pc.calageMesure(l.take(3), t0 + 40_000L))
    }

    @Test fun `le calage reste dans ses bornes et la jauge des tranches le suit`() {
        val maintenant = t0 + 1_000L
        val f = Ft8Pc { maintenant }
        f.calageMs = 9_999_999L
        assertEquals(Ft8Pc.CALAGE_MAX_MS, f.calageMs)
        f.calageMs = 0L
        val avant = f.avancement()
        f.calageMs = 500L
        // Cut 0.5 s later: the slot is 0.5 s less advanced.
        assertEquals(avant - 500f / 7_500f, f.avancement(), 0.001f)
    }
}

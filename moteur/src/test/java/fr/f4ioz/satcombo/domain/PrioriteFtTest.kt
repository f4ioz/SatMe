package fr.f4ioz.satcombo.domain

import fr.f4ioz.satcombo.data.Observer
import fr.f4ioz.satcombo.data.TleEntry
import fr.f4ioz.satcombo.location.Maidenhead
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PrioriteFtTest {
    private val iss = TleEntry("ISS (ZARYA)",
        "1 25544U 98067A   08264.51782528 -.00002182  00000-0 -11606-4 0  2927",
        "2 25544  51.6416 247.4627 0006703 130.5360 325.0288 15.72125391563537")
    // 21 September 2008, 12:30 UTC: a few hours after the elements' epoch.
    private val t = 1_221_999_000_000L

    private fun sousSat(ms: Long): String {
        val p = PassPredictor().positionAt(iss, Observer(0.0, 0.0), ms)
        return Maidenhead.fromLatLon(p.latDeg, p.lonDeg).take(6)
    }

    @Test fun `une station sous le satellite le voit, avec le temps qui lui reste avant son LOS`() {
        val v = PrioriteFt().vue(iss, sousSat(t), t)!!
        assertTrue(v.visible(t))
        val reste = v.restantS(t)!!
        // An ISS pass lasts at most about ten minutes.
        assertTrue("reste $reste s", reste in 1L..700L)
        // The time left falls with the clock, and it is gone at the LOS.
        assertEquals((reste - 60).toDouble(), v.restantS(t + 60_000L)!!.toDouble(), 1.0)
        assertNull(v.restantS(v.losMs!! + 1))
        assertFalse(v.visible(v.losMs!! + 1))
    }

    @Test fun `une station de l'autre cote de la Terre ne le voit pas, il se leve dans un temps connu`() {
        val p = PassPredictor().positionAt(iss, Observer(0.0, 0.0), t)
        val loc = Maidenhead.fromLatLon(-p.latDeg, if (p.lonDeg > 0) p.lonDeg - 180 else p.lonDeg + 180).take(6)
        val v = PrioriteFt().vue(iss, loc, t)!!
        assertFalse(v.visible(t)); assertNull(v.restantS(t))
        val leve = v.leveS(t)
        assertNotNull("un passage dans la journée", leve)
        assertTrue(leve!! in 1L..86_400L)
    }

    @Test fun `un locator qui n'en est pas un ne donne rien`() {
        assertNull(PrioriteFt().vue(iss, "pas un locator", t))
        assertNull(PrioriteFt().vue(iss, "", t))
    }

    @Test fun `une station connue n'est pas recalculee et le budget borne le travail`() {
        val pr = PrioriteFt()
        val loc = sousSat(t)
        val a = pr.vue(iss, loc, t)!!
        // Known: answered without a new search, also for the same square in lower case.
        assertEquals(a, pr.vue(iss, loc.lowercase(), t + 5_000L, calcule = false))
        // Six stations, a budget of two: only two are searched, the known one always comes.
        val locs = linkedMapOf("A" to loc, "B" to "JN18du", "C" to "FN31pr", "D" to "IO91wm", "E" to "PM95", "F" to "QF22")
        val m = pr.vues(iss, locs, t, budget = 2)
        assertTrue(m.containsKey("A")); assertEquals(3, m.size)
        // The next call goes on with the others.
        assertTrue(pr.vues(iss, locs, t, budget = 2).size >= 5)
    }

    @Test fun `la propre vue de la station sert de repere`() {
        val p = PassPredictor().positionAt(iss, Observer(0.0, 0.0), t)
        val v = PrioriteFt().moi(iss, Observer(p.latDeg, p.lonDeg), t)!!
        assertTrue(v.visible(t))
    }
}

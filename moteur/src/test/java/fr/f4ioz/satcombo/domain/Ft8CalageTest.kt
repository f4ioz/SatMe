package fr.f4ioz.satcombo.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Ft8CalageTest {
    private val min = Ft8Calage.min(Ft8Qso.DEBUT_MS, 150L)

    /** The station's real figures (14–15 Nov 2026, RS-44): our DT 0.8–1.0 s, the others' 0.3–0.6 s. */
    private val reels = listOf(
        Ft8Calage.Mesure(1L, 0.8, Ft8Calage.reference(listOf(0.5, 0.6, 0.4))),
        Ft8Calage.Mesure(2L, 0.9, Ft8Calage.reference(listOf(0.6, 0.5, 0.6))),
        Ft8Calage.Mesure(3L, 1.0, Ft8Calage.reference(listOf(0.8, 0.6, 0.4, 0.5, 0.4))),
        Ft8Calage.Mesure(4L, 0.8, Ft8Calage.reference(listOf(0.4, 0.4, 0.3, 0.4))),
        Ft8Calage.Mesure(5L, 0.9, Ft8Calage.reference(listOf(0.5, 0.6, 0.5, 0.5, 0.3))),
    )

    @Test fun `les chiffres reels donnent un retard d'environ 0,4 s et la cible est bornee a -350 ms`() {
        val b = Ft8Calage.bilan(reels)!!
        assertTrue(b.coherent)
        assertEquals(0.4, b.ecartS, 0.1)
        assertEquals(0.4, b.latenceS, 0.1)
        // The target is bounded by what the key allows (it stays in our slot): −350 ms.
        assertEquals(-350L, Ft8Calage.cible(b, min))
        // Fast: the first update already goes the whole way (a gap of 350 ms is under 400), no 70 % step any more.
        assertEquals(-350L, Ft8Calage.correction(0L, reels, min))
    }

    @Test fun `la mesure du passage du 16-11 une seule mesure suffit`() {
        // /api/ft8/tx: our DT 0.79, the group 0.36, planned −89 ms: the chain's latency is 0.52 s. The old rule left it (dispersion 415 ms, coherent:false).
        val m = Ft8Calage.Mesure(1L, 0.79, 0.36, planifieS = -0.089)
        assertEquals(0.519, m.latenceS, 1e-9)
        assertEquals(-350L, Ft8Calage.correction(-89L, listOf(m), min))
    }

    @Test fun `un retour a 1,5 s converge en un ou deux messages vers la reference`() {
        // A chain that is 0.30 s late, a first message heard at DT 1.5 s all the same (the card opened late: +0.7 s, once).
        val reference = 0.36; val latence = 0.30
        var courant = 0L; var vues = emptyList<Ft8Calage.Mesure>()
        val dts = ArrayList<Double>()
        for (k in 1..3) {
            val dt = reference + latence + courant / 1000.0 + (if (k == 1) 0.7 else 0.0)
            dts.add(dt)
            vues = vues + Ft8Calage.Mesure(k.toLong(), dt, reference, courant / 1000.0)
            courant = Ft8Calage.correction(courant, vues, min)
            vues = emptyList()                   // the caller counts only the messages sent after the last change
        }
        // First: DT 1.36 s, late by 1.0 s → the floor (−350 ms) at once. Second (the 0.7 s gone): within 0.1 s of the reference. Third: the same.
        assertEquals(1.36, dts[0], 1e-9)
        assertEquals(reference, dts[1], 0.1)
        assertEquals(reference, dts[2], 0.1)
        assertEquals(-350L, courant)
    }

    @Test fun `un grand ecart passe par 70 pour cent au-dela de 400 ms et un petit ecart ne bouge pas`() {
        val tot = listOf(Ft8Calage.Mesure(1L, 0.36, 0.36, planifieS = 0.0), Ft8Calage.Mesure(2L, 0.36, 0.36, planifieS = 0.0))
        val l = listOf(Ft8Calage.Mesure(1L, 0.36, 0.36 + 0.5))   // heard 0.5 s EARLY: ask +500 ms
        assertEquals(500L, Ft8Calage.cibleRapide(l, min))
        assertEquals(350L, Ft8Calage.correction(0L, l, min))      // 70 % of 500
        assertEquals(500L, Ft8Calage.correction(100L, l, min))    // 400 ms away: whole
        // Under 120 ms: untouched (the measure's own noise).
        val bruit = listOf(Ft8Calage.Mesure(1L, 0.46, 0.36))      // 100 ms late
        assertEquals(0L, Ft8Calage.correction(0L, bruit, min))
        assertEquals(0L, Ft8Calage.correction(0L, tot, min))
        // Median of the last three: one wild measure among three does not move it.
        val trois = listOf(Ft8Calage.Mesure(1L, 0.66, 0.36), Ft8Calage.Mesure(2L, 1.4, 0.36), Ft8Calage.Mesure(3L, 0.66, 0.36))
        assertEquals(-300L, Ft8Calage.cibleRapide(trois, min))
        assertNull(Ft8Calage.cibleRapide(emptyList(), min))
        assertEquals(42L, Ft8Calage.correction(42L, emptyList(), min))
    }

    @Test fun `la latence ne depend pas du calage deja applique`() {
        // Sent 250 ms early on purpose: heard 0.15 s late instead of 0.40, the chain's latency stays 0.40.
        val m = Ft8Calage.Mesure(1L, 0.5 + 0.15, 0.5, planifieS = -0.25)
        assertEquals(0.15, m.ecartS, 1e-9)
        assertEquals(0.40, m.latenceS, 1e-9)
    }

    @Test fun `la mesure fine pour le bouton reste reservee aux mesures coherentes`() {
        // The page's « Appliquer » still wants a steady measure (3 over 2 slots); the automatic correction no longer waits for one.
        assertNull(Ft8Calage.bilan(emptyList()))
        val deux = Ft8Calage.bilan(reels.take(2))!!
        assertFalse(deux.coherent); assertNull(Ft8Calage.cible(deux, min))
        val diverge = Ft8Calage.bilan(listOf(Ft8Calage.Mesure(1L, 0.5, 0.5), Ft8Calage.Mesure(2L, 1.3, 0.5), Ft8Calage.Mesure(3L, 0.9, 0.5)))!!
        assertFalse(diverge.coherent)
    }

    @Test fun `a l'heure rien ne bouge, et le calage reste dans ses bornes`() {
        val juste = (1L..4L).map { Ft8Calage.Mesure(it, 0.52, 0.5) }
        assertEquals(0L, Ft8Calage.correction(0L, juste, min))
        // Far too late: the bound, never earlier than the key can be pressed in our slot.
        val tard = (1L..4L).map { Ft8Calage.Mesure(it, 1.8, 0.5) }
        assertEquals(min, Ft8Calage.cibleRapide(tard, min)); assertEquals(-350L, min)
        // Too early: later, up to the upper bound (the sound then starts at 1.3 s, the latest a transmission may).
        val tot = (1L..4L).map { Ft8Calage.Mesure(it, 0.1, 0.5) }
        assertEquals(400L, Ft8Calage.cibleRapide(tot, min))
        assertEquals(800L, Ft8Calage.MAX_MS); assertEquals(1_300L, Ft8Qso.DEBUT_MS + Ft8Calage.MAX_MS)
        assertEquals(Ft8Calage.MAX_MS, Ft8Calage.borne(5_000L, min)); assertEquals(min, Ft8Calage.borne(-5_000L, min))
    }

    @Test fun `seul dans le creneau la reference est le depart nominal et l'horloge de reception`() {
        assertEquals(0.5, Ft8Calage.reference(emptyList()), 1e-9)
        assertEquals(0.7, Ft8Calage.reference(emptyList(), 0.2), 1e-9)
        assertEquals(0.55, Ft8Calage.reference(listOf(0.5, 0.6, 0.9, 0.4)), 1e-9)
    }

    @Test fun `un message est le meme message malgre la casse et les chevrons`() {
        assertTrue(Ft8Calage.memeMessage("TA2ZNX F4IOZ R-05", "ta2znx  f4ioz r-05"))
        assertTrue(Ft8Calage.memeMessage("<TA2ZNX> F4IOZ 73", "TA2ZNX F4IOZ 73"))
        assertFalse(Ft8Calage.memeMessage("TA2ZNX F4IOZ R-05", "TA2ZNX F4IOZ 73"))
    }
}

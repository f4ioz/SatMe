package fr.f4ioz.satcombo.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class EmePlanificateurTest {
    private fun ms(iso: String) = Instant.parse(iso).toEpochMilli()
    private val lat = 48.77; private val lon = 2.46
    private fun jours(d: Long, n: Int) = (0 until n).map { d + it * 86_400_000L }

    @Test fun les_parts_vont_de_0_a_1_et_le_score_de_0_a_100() {
        val P = EmePlanificateur
        assertEquals(0.0, P.partElevation(2.0), 0.0); assertEquals(1.0, P.partElevation(60.0), 0.0)
        assertEquals(1.0, P.partDegradation(0.0), 0.0); assertTrue(P.partDegradation(2.4) < 0.1)
        assertEquals(0.0, P.partSoleil(2.0), 0.0); assertEquals(1.0, P.partSoleil(90.0), 0.0)
        // Sgr A* matters at 144 MHz, half at 432, not at all at 1296.
        assertEquals(0.0, P.partSgr(2.0, 144.0), 0.0); assertEquals(0.5, P.partSgr(2.0, 432.0), 1e-9); assertEquals(1.0, P.partSgr(2.0, 1296.0), 0.0)
        assertEquals(1.0, P.partDoppler(0.1e-6), 0.0); assertEquals(0.0, P.partDoppler(3e-6), 0.0)
        assertEquals(100, EmePlanificateur.Parts(1.0, 1.0, 1.0, 1.0, 1.0, null).score())
        assertEquals(100, EmePlanificateur.Parts(1.0, 1.0, 1.0, 1.0, 1.0, 1.0).score())
        assertEquals(0, EmePlanificateur.Parts(0.0, 0.0, 0.0, 0.0, 0.0, 0.0).score())
        EmePlanificateur.POIDS.values.forEach { assertEquals(1.0, it.values.sum(), 1e-9) }
    }

    @Test fun un_plan_de_30_jours_seul_classe_ses_fenetres_et_colore_chaque_jour() {
        val d = ms("2026-03-01T00:00:00Z")
        val p = EmePlanificateur.calcule(lat, lon, 80.0, null, jours(d, 30), 10.0, 144.0)
        assertFalse(p.annule); assertFalse(p.commun)
        assertEquals(30, p.jours.size)
        assertTrue(p.classees.size in 25..32)
        // Ranked best first.
        assertTrue(p.classees.zipWithNext().all { (a, b) -> a.score >= b.score })
        assertTrue(p.classees.all { it.score in 0..100 && it.elMoi >= 10.0 - 0.01 && it.elDx == null && it.perteDb == null })
        // Days without a window above 10° (low declination) get 0, the others their best window's score.
        p.jours.filter { it.nb > 0 }.forEach { j -> assertEquals(j.meilleure!!.score, j.score) }
        // Perigees and phases are put on their day.
        assertTrue(p.jours.any { "perigee" in it.evenements }); assertTrue(p.jours.any { "pleine" in it.evenements })
        // The spreads at 144 MHz are a few hertz.
        assertTrue(p.classees.all { it.largeurHz in 0.0..30.0 })
    }

    @Test fun le_doppler_typique_ne_sature_pas_la_part() {
        val d = ms("2026-03-01T00:00:00Z")
        val p = EmePlanificateur.calcule(lat, lon, 80.0, null, jours(d, 30), 0.0, 1296.0)
        val parts = p.classees.map { it.parts.doppler }
        // Not all 0, not all 1: the part tells windows apart.
        assertTrue(parts.toString(), parts.any { it in 0.05..0.95 })
    }

    @Test fun avec_un_correspondant_les_fenetres_sont_communes_et_portent_la_polarisation() {
        val d = ms("2026-03-01T00:00:00Z")
        val fn42 = 42.5 to -71.0
        val p = EmePlanificateur.calcule(lat, lon, 80.0, fn42, jours(d, 14), 10.0, 144.0)
        assertTrue(p.commun)
        assertTrue(p.classees.isNotEmpty())
        p.classees.forEach { w ->
            assertTrue(w.elDx!! >= 10.0 - 0.05); assertTrue(w.elMoi >= 10.0 - 0.05)
            assertTrue(w.perteDb != null && w.decalageDeg != null && w.parts.polarisation != null)
        }
        // A common window is inside one of mine.
        val seul = EmePlanificateur.calcule(lat, lon, 80.0, null, jours(d, 14), 10.0, 144.0).classees
        p.classees.forEach { w -> assertTrue(seul.any { it.debut <= w.debut + 1_000 && it.fin >= w.fin - 1_000 }) }
    }

    @Test fun le_bilan_de_liaison_donne_un_echo_attendu_quand_la_station_est_connue() {
        val d = ms("2026-03-01T00:00:00Z")
        val st = EmePlanificateur.Station(500.0, 20.0, 20.0, 300.0, 1.0)
        val p = EmePlanificateur.calcule(lat, lon, 80.0, null, jours(d, 14), 10.0, 144.0, st)
        p.classees.forEach { w -> assertTrue(w.snrEchoDb!! in -45.0..0.0) }
        // The best and worst path losses differ by about their degradations.
        val a = p.classees.minBy { it.degradeDb }; val b = p.classees.maxBy { it.degradeDb }
        assertEquals(b.degradeDb - a.degradeDb, a.snrEchoDb!! - b.snrEchoDb!!, 0.05)
    }

    @Test fun un_plan_de_90_jours_se_calcule_vite_et_s_annule() {
        val d = ms("2026-03-01T00:00:00Z")
        val t0 = System.nanoTime()
        val p = EmePlanificateur.calcule(lat, lon, 80.0, 42.5 to -71.0, jours(d, 90), 10.0, 432.0)
        val s = (System.nanoTime() - t0) / 1e9
        assertEquals(90, p.jours.size)
        assertTrue("90 days took $s s", s < 20.0)
        var n = 0
        val q = EmePlanificateur.calcule(lat, lon, 80.0, null, jours(d, 90), 10.0, 432.0) { ++n > 3 }
        assertTrue(q.annule)
    }
}

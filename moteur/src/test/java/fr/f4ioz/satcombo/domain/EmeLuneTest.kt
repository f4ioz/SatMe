package fr.f4ioz.satcombo.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class EmeLuneTest {
    private fun ms(iso: String) = Instant.parse(iso).toEpochMilli()
    private val lat = 48.77; private val lon = 2.46

    @Test fun la_pleine_lune_de_janvier_2026_est_trouvee_a_deux_heures_pres() {
        val ev = EmeLune.evenements(ms("2025-12-28T00:00:00Z"), 14)
        val pleine = ev.first { it.genre == "pleine" }
        // Real: 2026-01-03 10:03 UTC.
        assertEquals(ms("2026-01-03T10:03:00Z").toDouble(), pleine.t.toDouble(), 2 * 3_600_000.0)
        // Last quarter 2026-01-10 15:48 UTC.
        assertEquals(ms("2026-01-10T15:48:00Z").toDouble(), ev.first { it.genre == "dernier" }.t.toDouble(), 2 * 3_600_000.0)
    }

    @Test fun perigee_et_apogee_ont_les_bonnes_distances_et_la_degradation_va_de_0_a_2_4_db() {
        val ev = EmeLune.evenements(ms("2026-01-01T00:00:00Z"), 30)
        val per = ev.filter { it.genre == "perigee" }; val apo = ev.filter { it.genre == "apogee" }
        assertTrue(per.isNotEmpty() && apo.isNotEmpty())
        assertTrue(per.first().distKm.toString(), per.first().distKm in 354_000.0..370_500.0)
        assertTrue(apo.first().distKm.toString(), apo.first().distKm in 404_000.0..407_500.0)
        assertEquals(0.0, EmeLune.degrade(EmeLune.PERIGEE_KM), 1e-9)
        assertEquals(2.29, EmeLune.degrade(406_700.0), 0.05)
    }

    @Test fun le_doppler_de_l_echo_a_144_mhz_reste_sous_500_hz_et_change_de_signe() {
        val s = EmeLune.serie(lat, lon, 80.0, ms("2026-03-10T00:00:00Z"), ms("2026-03-11T00:00:00Z"), 600_000L, 144.0)
        assertTrue(s.all { abs(it.dopplerHz) < 500 })
        assertTrue(s.any { it.dopplerHz > 5 } && s.any { it.dopplerHz < -5 })
        // Proportional to the frequency.
        val a = EmeLune.point(lat, lon, 80.0, ms("2026-03-10T05:00:00Z"), 144.0).dopplerHz
        val b = EmeLune.point(lat, lon, 80.0, ms("2026-03-10T05:00:00Z"), 1296.0).dopplerHz
        assertEquals(9.0, b / a, 1e-6)
    }

    @Test fun les_fenetres_sont_ordonnees_et_leur_pic_depasse_le_minimum() {
        val f = EmeLune.fenetres(lat, lon, 80.0, ms("2026-03-10T00:00:00Z"), 10, 10.0)
        assertTrue(f.size in 8..11)
        for (w in f) { assertTrue(w.elMax >= 10.0 && w.elMax <= 90.0); assertTrue(w.fin >= w.debut); assertTrue(w.tElMax in w.debut..w.fin) }
        assertTrue(f.zipWithNext().all { (a, b) -> b.debut > a.fin })
    }

    @Test fun l_illumination_va_de_0_a_1_sur_un_mois() {
        val l = (0 until 30).map { EmeLune.illumination(ms("2026-03-01T00:00:00Z") + it * 86_400_000L) }
        assertTrue(l.min() < 0.05 && l.max() > 0.95)
    }

    private fun abs(x: Double) = kotlin.math.abs(x)
}

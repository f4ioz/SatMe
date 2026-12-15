package fr.f4ioz.satcombo.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class LuneVisibiliteTest {
    private fun ms(iso: String) = Instant.parse(iso).toEpochMilli()
    private val lat = 48.77; private val lon = 2.46

    /** Brute force: the windows by a 20 s scan, for comparison. */
    private fun brut(la: Double, lo: Double, d: Long, f: Long, elMin: Double): List<Pair<Long, Long>> {
        val out = ArrayList<Pair<Long, Long>>(); var t = d; var debut: Long? = null
        while (t <= f) {
            val h = LuneVisibilite.elevation(la, lo, 0.0, t) >= elMin
            if (h && debut == null) debut = t
            if (!h && debut != null) { out += debut to t; debut = null }
            t += 20_000L
        }
        return out
    }

    @Test fun levers_et_couchers_a_la_seconde_pres_du_balayage_fin() {
        val d = ms("2026-03-10T00:00:00Z"); val f = ms("2026-03-14T00:00:00Z")
        val l = LuneVisibilite.fenetres(lat, lon, 80.0, d, f, 0.0)
        // Fully inside the range: compared to a 20 s scan (the first may have started before d).
        val b = brut(lat, lon, d, f, 0.0).filter { it.first > d + 60_000 }
        val dedans = l.filter { it.lever > d + 60_000 && it.coucher < f }
        assertEquals(b.size, dedans.size)
        dedans.zip(b).forEach { (w, r) ->
            assertEquals(r.first.toDouble(), w.lever.toDouble(), 25_000.0)
            assertEquals(r.second.toDouble(), w.coucher.toDouble(), 25_000.0)
            assertTrue(w.tPic in w.lever..w.coucher)
            assertTrue(w.dureeMs in 6 * 3_600_000L..20 * 3_600_000L)
        }
    }

    @Test fun une_lune_deja_levee_garde_son_vrai_lever_son_vrai_coucher_et_son_pic() {
        val d = ms("2026-03-10T00:00:00Z")
        val tot = LuneVisibilite.fenetres(lat, lon, 80.0, d, d + 3 * 86_400_000L, 0.0)
        val w = tot[1]
        // Asked in the middle of the window, after its peak: the same rise, set and peak.
        val milieu = w.tPic + 30 * 60_000L
        val tard = LuneVisibilite.fenetres(lat, lon, 80.0, milieu, milieu + 3_600_000L, 0.0)
        assertEquals(1, tard.size)
        val x = tard[0]
        assertTrue(x.lever < milieu)
        assertEquals(w.lever.toDouble(), x.lever.toDouble(), 2_000.0)
        assertEquals(w.coucher.toDouble(), x.coucher.toDouble(), 2_000.0)
        assertEquals(w.tPic.toDouble(), x.tPic.toDouble(), 60_000.0)
        assertEquals(w.elPic, x.elPic, 0.01)
    }

    @Test fun une_fenetre_courte_entre_deux_echantillons_est_trouvee() {
        val d = ms("2026-03-10T00:00:00Z")
        val w = LuneVisibilite.fenetres(lat, lon, 80.0, d, d + 2 * 86_400_000L, 0.0).first { it.lever > d }
        // A limit a tenth of a degree under the peak: a window of a few minutes, missed by a one-hour sampling without the search.
        val l = LuneVisibilite.fenetres(lat, lon, 80.0, w.lever, w.coucher, w.elPic - 0.1, pasMs = 3_600_000L)
        assertEquals(1, l.size)
        assertTrue(l[0].dureeMs in 60_000L..3_600_000L)
        assertTrue(w.tPic in l[0].lever..l[0].coucher)
        // Above the peak: nothing.
        assertTrue(LuneVisibilite.fenetres(lat, lon, 80.0, w.lever, w.coucher, w.elPic + 0.2, pasMs = 3_600_000L).isEmpty())
    }

    @Test fun pres_du_pole_une_breve_plongee_sous_la_limite_coupe_la_fenetre() {
        // At 75° N with a high Moon it never sets: its lowest point is the lower culmination.
        val la = 75.0; val lo = 20.0
        val d = ms("2026-03-01T00:00:00Z")
        var t = d; var bas = 90.0; var tBas = d
        while (t < d + 20 * 86_400_000L) { val e = LuneVisibilite.elevation(la, lo, 0.0, t); if (e > 0 && e < bas && LuneVisibilite.elevation(la, lo, 0.0, t - 3_600_000L) > e && LuneVisibilite.elevation(la, lo, 0.0, t + 3_600_000L) > e) { bas = e; tBas = t }; t += 600_000L }
        assertTrue("no lower culmination above the horizon found", bas < 90.0)
        val lim = bas + 0.1
        val l = LuneVisibilite.fenetres(la, lo, 0.0, tBas - 6 * 3_600_000L, tBas + 6 * 3_600_000L, lim, pasMs = 3_600_000L)
        // The dip cuts the time around tBas: one window ends before it, another starts after.
        assertTrue(l.any { it.coucher in tBas - 3_600_000L..tBas })
        assertTrue(l.any { it.lever in tBas..tBas + 3_600_000L })
    }

    @Test fun les_fenetres_communes_sont_les_recouvrements() {
        fun f(a: Long, b: Long) = LuneVisibilite.Fenetre(a, b, (a + b) / 2, 30.0, 90.0, 270.0)
        val c = LuneVisibilite.communes(listOf(f(0, 10), f(20, 30)), listOf(f(5, 25), f(28, 40)))
        assertEquals(listOf(5L to 10L, 20L to 25L, 28L to 30L), c)
        assertTrue(LuneVisibilite.communes(listOf(f(0, 10)), listOf(f(10, 20))).isEmpty())
    }
}

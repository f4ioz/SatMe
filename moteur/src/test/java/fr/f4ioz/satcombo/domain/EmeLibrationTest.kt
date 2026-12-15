package fr.f4ioz.satcombo.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class EmeLibrationTest {
    private val t0 = Instant.parse("2026-03-10T00:00:00Z").toEpochMilli()

    /** Over a day at a station: the apparent libration rate stays of the order of a micro-radian per second (the Earth's rotation carries the line of sight). */
    @Test fun le_taux_de_libration_est_de_l_ordre_du_microradian_par_seconde() {
        val taux = (0 until 48).map { EmeLibration.tauxRadS(48.8, 2.3, 80.0, t0 + it * 1_800_000L) }
        assertTrue("max ${taux.max()}", taux.max() in 3e-7..1.8e-6)
        assertTrue(taux.min() >= 0.0)
    }

    /** The spread is proportional to the frequency, and of a few hertz at 144 MHz, tens at 1296 MHz, hundreds at 10 GHz (K1JT 2010, the order of size). */
    @Test fun la_largeur_doppler_suit_la_frequence() {
        val w = (0 until 48).map { EmeLibration.tauxRadS(48.8, 2.3, 80.0, t0 + it * 1_800_000L) }.max()
        val l144 = EmeLibration.largeurHz(144.0, w); val l1296 = EmeLibration.largeurHz(1296.0, w); val l10 = EmeLibration.largeurHz(10368.0, w)
        assertEquals(9.0, l1296 / l144, 1e-9); assertEquals(72.0, l10 / l144, 1e-9)
        assertTrue("144 MHz $l144", l144 in 0.5..8.0)
        assertTrue("1296 MHz $l1296", l1296 in 5.0..70.0)
        assertTrue("10 GHz $l10", l10 in 40.0..600.0)
    }

    /** Carried round more slowly near the pole, a station turns less against the Moon than one at the equator. */
    @Test fun pres_du_pole_la_libration_apparente_est_plus_faible() {
        fun moyenne(lat: Double) = (0 until 48).map { EmeLibration.tauxRadS(lat, 10.0, 0.0, t0 + it * 1_800_000L) }.average()
        assertTrue(moyenne(75.0) < moyenne(10.0))
    }

    /** One place against itself: no relative libration, and the pair's spread is its own. */
    @Test fun deux_stations_au_meme_endroit_n_ont_pas_de_libration_relative() {
        val a = EmeLibration.rotationApparente(48.8, 2.3, 80.0, t0 + 3_600_000L); val b = EmeLibration.rotationApparente(48.8, 2.3, 80.0, t0 + 3_600_000L)
        assertEquals(0.0, EmeLibration.relatifRadS(a, b), 1e-15)
        assertEquals(EmeLibration.largeurHz(1296.0, EmeLibration.norme3(a)), EmeLibration.largeurPaireHz(1296.0, a, b), 1e-9)
        // Two far-apart stations differ.
        val c = EmeLibration.rotationApparente(-33.9, 151.2, 20.0, t0 + 3_600_000L)
        assertTrue(EmeLibration.relatifRadS(a, c) > 1e-8)
    }

    /** Sagittarius A* at J2000 is where the catalogues put it, and the precession carries it by about 0.43° in right ascension by 2026. */
    @Test fun sgr_a_est_a_sa_place_et_la_precession_le_deplace() {
        val j2000 = EmeLune.sgrAAuJour(946_728_000_000L)
        assertEquals(266.41684, j2000.first, 1e-3); assertEquals(-29.00781, j2000.second, 1e-3)
        val auj = EmeLune.sgrAAuJour(Instant.parse("2026-11-15T12:00:00Z").toEpochMilli())
        assertTrue("RA ${auj.first}", auj.first in 266.80..266.90); assertTrue("Dec ${auj.second}", auj.second in -29.03..-29.00)
    }

    /** Seen from the station, the Moon–Sgr A* angle is the geocentric one within the Moon's parallax (about a degree). */
    @Test fun l_ecart_lune_sgr_a_est_l_ecart_geocentrique_a_la_parallaxe_pres() {
        for (k in 0 until 20) {
            val t = t0 + k * 86_400_000L
            val e = Lune.equatoriale(t); val (sa, sd) = EmeLune.sgrAAuJour(t)
            val geo = Math.toDegrees(Math.acos((Math.sin(Math.toRadians(e[1])) * Math.sin(Math.toRadians(sd)) +
                Math.cos(Math.toRadians(e[1])) * Math.cos(Math.toRadians(sd)) * Math.cos(Math.toRadians(e[0] - sa))).coerceIn(-1.0, 1.0)))
            val topo = EmeLune.sepSgrA(48.8, 2.3, 80.0, t)
            assertTrue("jour $k : $geo / $topo", Math.abs(geo - topo) < 1.3)
        }
    }

    /** At a new Moon the Sun and the Moon are in the same place (the 2024-04-08 eclipse seen from Texas), at a full Moon opposite. */
    @Test fun l_ecart_lune_soleil_vaut_zero_a_la_nouvelle_lune_et_180_a_la_pleine() {
        val nouvelle = EmeLune.point(32.78, -96.8, 150.0, Instant.parse("2024-04-08T18:42:00Z").toEpochMilli(), 144.0)
        assertTrue("nouvelle ${nouvelle.sepSoleilDeg}", nouvelle.sepSoleilDeg < 1.5)
        val pleine = EmeLune.point(48.8, 2.3, 80.0, Instant.parse("2024-04-23T23:49:00Z").toEpochMilli(), 144.0)
        assertTrue("pleine ${pleine.sepSoleilDeg}", pleine.sepSoleilDeg > 175.0)
    }
}

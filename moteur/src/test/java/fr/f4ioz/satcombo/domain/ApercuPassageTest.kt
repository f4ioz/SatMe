/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.domain

import fr.f4ioz.satcombo.data.Observer
import fr.f4ioz.satcombo.data.SatPass
import fr.f4ioz.satcombo.data.SatPass.Eclairage
import fr.f4ioz.satcombo.data.TleEntry
import fr.f4ioz.satcombo.data.Transmitter
import fr.f4ioz.satcombo.demo.ApiStation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** A pass to come looked at before it happens: its timed path, its culmination, the Doppler, the word on what it is worth. */
class ApercuPassageTest {

    private val iss = TleEntry("ISS (ZARYA)",
        "1 25544U 98067A   24001.50000000  .00016717  00000-0  30777-3 0  9990",
        "2 25544  51.6416 247.4627 0006703 130.5360 325.0288 15.49512407430303")
    private val paris = Observer(48.80, 2.48, 50.0, "JN18FS")
    private val p = PassPredictor()
    private val t0 = 1704110400000L // 2024-01-01 12:00 UTC, the elements' epoch

    private fun passages() = p.upcomingPasses(iss, paris, t0, 36, 10.0)

    @Test fun la_trace_d_un_passage_futur_va_de_l_aos_au_los() {
        // The last pass of the day after: some twenty hours and more ahead.
        val pass = passages().last()
        assertTrue(pass.aosEpochMs - t0 > 20 * 3_600_000L)
        val a = ApercuPassage.calcule(p, iss, paris, pass)!!
        assertEquals(pass.aosEpochMs, a.points.first().tMs)
        assertEquals(pass.losEpochMs, a.points.last().tMs)
        assertEquals(91, a.points.size)
        assertTrue(a.points.zipWithNext().all { (x, y) -> y.tMs > x.tMs })
        // Above the horizon all along, the ends on it.
        assertTrue(a.points.all { it.elDeg > -0.5 })
        assertTrue(abs(a.points.first().elDeg) < 0.5 && abs(a.points.last().elDeg) < 0.5)
        assertEquals(pass.aosAzimuthDeg, a.points.first().azDeg, 1.0)
        assertEquals(pass.losAzimuthDeg, a.points.last().azDeg, 1.0)
    }

    @Test fun la_culmination_est_le_point_le_plus_haut_a_la_seconde() {
        for (pass in passages()) {
            val a = ApercuPassage.calcule(p, iss, paris, pass)!!
            val c = a.culmination
            assertTrue(c.tMs in pass.aosEpochMs..pass.losEpochMs)
            assertTrue(a.points.all { it.elDeg <= c.elDeg })
            // At least as high as the list's (coarser steps), and never far from it.
            assertTrue(c.elDeg >= pass.maxElevationDeg - 0.05)
            assertEquals(pass.maxElevationDeg, c.elDeg, 1.5)
            // A second either side is lower: the top, not a sample near it.
            val autour = p.samplePositions(iss, paris, listOf(c.tMs - 3000, c.tMs + 3000))
            assertTrue(autour.all { it.elevationDeg <= c.elDeg + 1e-6 })
            // The closest approach is at the culmination, or seconds from it.
            assertTrue(abs(a.proche.tMs - c.tMs) < 20_000L)
            assertTrue(a.points.all { it.distanceKm >= a.proche.distanceKm })
            assertTrue(a.proche.distanceKm in 380.0..2000.0)
        }
    }

    @Test fun le_doppler_max_vient_de_la_vitesse_la_plus_grande() {
        val pass = passages().maxByOrNull { it.maxElevationDeg }!!
        val a = ApercuPassage.calcule(p, iss, paris, pass)!!
        // A low orbit seen from the ground: some kilometres per second at the ends of a good pass.
        assertTrue(a.vitesseMaxKmS in 3.0..7.7)
        assertEquals(a.points.maxOf { abs(it.vitesseKmS) }, a.vitesseMaxKmS, 0.05)
        val hz = ApercuPassage.dopplerMaxHz(145_800_000L, a.vitesseMaxKmS)
        assertEquals(145_800_000.0 * a.vitesseMaxKmS / 299_792.458, hz.toDouble(), 2.0)
        assertTrue(hz in 1_400L..3_800L)
        // Either way, and nothing at rest.
        assertEquals(hz, ApercuPassage.dopplerMaxHz(145_800_000L, -a.vitesseMaxKmS))
        assertEquals(0L, ApercuPassage.dopplerMaxHz(145_800_000L, 0.0))
    }

    @Test fun un_passage_vide_n_a_pas_d_apercu() {
        assertNull(ApercuPassage.calcule(1000L, 1000L, paris) { emptyList() })
        assertTrue(ApercuPassage.instants(5000L, 1000L).isEmpty())
        assertEquals(listOf(0L, 500L, 1000L), ApercuPassage.instants(0L, 1000L, 2))
    }

    @Test fun l_appreciation_tient_en_un_mot_et_dit_ses_raisons() {
        fun mot(el: Double) = ApercuPassage.appreciation(el, 600, Eclairage.SOLEIL, 30.0).mot
        assertEquals("zénithal", mot(82.0))
        assertEquals("haut", mot(55.0))
        assertEquals("haut", mot(40.0))
        assertEquals("moyen", mot(25.0))
        assertEquals("bas", mot(12.0))
        assertEquals("rasant", mot(6.0))
        // By day, in the sun, no mask: the height and the duration, nothing made up.
        assertEquals("culmine à 55°, 10 min au-dessus de l’horizon", ApercuPassage.appreciation(55.2, 600, Eclairage.SOLEIL, 30.0).raison)
        // Night only under civil twilight; the shadow and the mask only when they are there.
        assertFalse(ApercuPassage.appreciation(55.0, 600, Eclairage.SOLEIL, -3.0).raison.contains("nuit"))
        val nuit = ApercuPassage.appreciation(8.0, 240, Eclairage.ECLIPSE, -20.0, masque = true)
        assertEquals("rasant", nuit.mot)
        assertEquals("culmine à 8°, 4 min au-dessus de l’horizon, de nuit, satellite dans l’ombre de la Terre, raccourci par les obstacles", nuit.raison)
        assertTrue(ApercuPassage.appreciation(30.0, 500, Eclairage.PARTIEL, 10.0).raison.endsWith("satellite en partie dans l’ombre"))
        assertTrue(ApercuPassage.appreciation(3.0, 20, Eclairage.SOLEIL, 10.0).raison.contains("moins d’une minute"))
    }

    @Test fun le_passage_est_retrouve_par_son_satellite_et_son_heure() {
        val l = passages()
        val v = l[1]
        assertEquals(v, ApercuPassage.retrouve(l, 25544, v.aosEpochMs))
        // The lists are worked out again now and then: a few seconds off is the same pass, another satellite or another orbit is not.
        assertEquals(v, ApercuPassage.retrouve(l, 25544, v.aosEpochMs + 45_000L))
        assertNull(ApercuPassage.retrouve(l, 25544, v.aosEpochMs + 10 * 60_000L))
        assertNull(ApercuPassage.retrouve(l, 7530, v.aosEpochMs))
    }

    @Test fun la_reponse_de_l_api_porte_le_trace_et_les_chiffres() {
        val pass = passages().maxByOrNull { it.maxElevationDeg }!!
        val a = ApercuPassage.calcule(p, iss, paris, pass)!!
        val fm = Transmitter("FM voice", "FM", 145_990_000L, null, 145_800_000L, null, false, true, "Transceiver")
        val j = ApiStation.apercuPassage(pass, a, fm, horizon = listOf(0.0, 12.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0))
        assertTrue(j.getBoolean("ok"))
        assertEquals(25544, j.getInt("catnum"))
        assertEquals(pass.aosEpochMs, j.getLong("aos"))
        // [t, az, el, lit]: the whole path, timed.
        val tr = j.getJSONArray("trace")
        assertEquals(91, tr.length())
        assertEquals(4, tr.getJSONArray(0).length())
        assertEquals(pass.aosEpochMs, tr.getJSONArray(0).getLong(0))
        assertEquals(a.culmination.tMs, j.getJSONObject("culmination").getLong("t"))
        assertEquals(a.culmination.elDeg, j.getDouble("elMax"), 0.06)
        assertEquals(Math.round(a.proche.distanceKm), j.getJSONObject("proche").getLong("km"))
        assertEquals(145_800_000L, j.getJSONObject("doppler").getLong("repos"))
        assertEquals(ApercuPassage.dopplerMaxHz(145_800_000L, a.vitesseMaxKmS), j.getJSONObject("doppler").getLong("hz"))
        assertEquals(a.nuit, j.getJSONObject("soleil").getBoolean("nuit"))
        assertEquals(8, j.getJSONArray("horizon").length())
        assertNotNull(j.getJSONObject("appreciation").getString("mot"))
        assertEquals(0, j.getJSONArray("skedsListe").length())
        // No downlink known: no Doppler made up; no mask: no horizon.
        val sans = ApiStation.apercuPassage(pass, a)
        assertFalse(sans.has("doppler"))
        assertFalse(sans.has("horizon"))
    }

    @Test fun le_soleil_de_la_station_dit_la_nuit() {
        val jour = SatPass("X", 1, t0, t0 + 600_000L, 40.0, 10.0, 100.0, sunlit = true, nightAtObserver = false)
        // Noon UTC in Paris on the first of January: the Sun is up, low in the south.
        val a = ApercuPassage.calcule(p, iss, paris, jour)!!
        assertTrue(a.soleilElDeg in 5.0..20.0)
        assertTrue(a.soleilAzDeg in 150.0..210.0)
        assertFalse(a.nuit)
        val minuit = jour.copy(aosEpochMs = t0 + 12 * 3_600_000L, losEpochMs = t0 + 12 * 3_600_000L + 600_000L, geoAosEpochMs = t0 + 12 * 3_600_000L, geoLosEpochMs = t0 + 12 * 3_600_000L + 600_000L)
        assertTrue(ApercuPassage.calcule(p, iss, paris, minuit)!!.nuit)
    }
}

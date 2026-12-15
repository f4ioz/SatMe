/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo

import fr.f4ioz.satcombo.data.Observer
import fr.f4ioz.satcombo.data.TleEntry
import fr.f4ioz.satcombo.data.Transmitter
import fr.f4ioz.satcombo.domain.PassPredictor
import fr.f4ioz.satcombo.domain.PlanningDemo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

/** The demo planning: window, minimum elevation, choice of satellites, order, overlaps, text. */
class PlanningDemoTest {

    private val iss = TleEntry("ISS (ZARYA)",
        "1 25544U 98067A   24001.50000000  .00016717  00000-0  30777-3 0  9990",
        "2 25544  51.6416 247.4627 0006703 130.5360 325.0288 15.49512407430303")
    private val fo29 = TleEntry("FO-29",
        "1 24278U 96046B   24001.50000000  .00000010  00000-0  00000-0 0  9990",
        "2 24278  98.5000 200.0000 0350000  30.0000 330.0000 13.53000000 24000")
    private val qo100 = TleEntry("QO-100",
        "1 43700U 18090A   24001.50000000  .00000100  00000-0  00000-0 0  9990",
        "2 43700   0.0200  95.0000 0002000 250.0000 110.0000  1.00271000 24000")
    private val paris = Observer(48.80, 2.48, 50.0, "JN18FS")
    private val p = PassPredictor()
    private val t0 = 1704110400000L
    private val h = 3_600_000L

    private fun plan(sats: List<TleEntry>, de: Long = t0, a: Long = t0 + 24 * h, min: Double = 10.0,
                     em: Map<Int, List<Transmitter>> = emptyMap()) = PlanningDemo.calcule(p, paris, sats, de, a, min, em)

    @Test fun les_passages_sont_dans_la_fenetre_et_au_dessus_du_minimum() {
        val de = t0 + 3 * h; val a = t0 + 15 * h
        val l = plan(listOf(iss, fo29), de, a, 20.0)
        assertTrue(l.isNotEmpty())
        for (c in l) {
            assertTrue(c.pass.losEpochMs > de && c.pass.aosEpochMs < a)
            assertTrue(c.pass.maxElevationDeg >= 20.0)
            assertTrue(c.tcaMs in c.pass.aosEpochMs..c.pass.losEpochMs)
            assertEquals(c.pass.maxElevationDeg, p.positionAt(if (c.catnum == 25544) iss else fo29, paris, c.tcaMs).elevationDeg, 1.0)
        }
    }

    @Test fun une_elevation_plus_haute_garde_moins_de_passages() {
        val bas = plan(listOf(iss, fo29), min = 0.0)
        val haut = plan(listOf(iss, fo29), min = 40.0)
        assertTrue(bas.size > haut.size)
        assertTrue(haut.all { it.pass.maxElevationDeg >= 40.0 })
    }

    @Test fun seuls_les_satellites_choisis_sont_calcules() {
        val l = plan(listOf(fo29))
        assertTrue(l.isNotEmpty())
        assertTrue(l.all { it.satName == "FO-29" })
        assertTrue(plan(emptyList()).isEmpty())
    }

    @Test fun les_passages_sont_en_ordre_chronologique() {
        val l = plan(listOf(iss, fo29), min = 0.0)
        assertEquals(l.map { it.pass.aosEpochMs }.sorted(), l.map { it.pass.aosEpochMs })
        assertTrue(l.map { it.satName }.toSet().size == 2)
    }

    @Test fun une_fenetre_vide_ou_a_l_envers_ne_donne_rien() {
        assertTrue(plan(listOf(iss), t0 + h, t0 + h).isEmpty())
        assertTrue(plan(listOf(iss), t0 + 2 * h, t0 + h).isEmpty())
    }

    @Test fun un_geostationnaire_n_a_pas_de_passage() {
        assertTrue(plan(listOf(qo100), min = 0.0).isEmpty())
    }

    @Test fun les_chevauchements_sont_signales_des_deux_cotes() {
        val l = plan(listOf(iss, fo29), min = 0.0, a = t0 + 72 * h)
        val avec = l.filter { it.chevauche.isNotEmpty() }
        assertTrue("some overlap expected over 3 days", avec.isNotEmpty())
        for (c in avec) for (o in c.chevauche) {
            assertTrue(o.satName != c.satName)
            assertTrue(o.aMs > o.deMs)
            val autre = l.first { it.satName == o.satName && it.pass.aosEpochMs < c.pass.losEpochMs && it.pass.losEpochMs > c.pass.aosEpochMs }
            assertTrue(autre.chevauche.any { it.satName == c.satName })
        }
        // And those that do not overlap anyone say nothing.
        for (c in l - avec.toSet()) assertTrue(l.none { o -> o !== c && o.pass.aosEpochMs < c.pass.losEpochMs && o.pass.losEpochMs > c.pass.aosEpochMs })
    }

    @Test fun le_texte_donne_heure_locale_et_utc_et_les_frequences() {
        val fm = Transmitter("FM voice", "FM", 145_990_000L, null, 145_800_000L, null, false, true, "Transceiver")
        val l = plan(listOf(iss), em = mapOf(25544 to listOf(fm)))
        val t = PlanningDemo.texte(l, t0, t0 + 24 * h, 10.0, listOf("ISS (ZARYA)"), ZoneId.of("Europe/Paris"), "F4IOZ", "JN18FS")
        assertTrue(t.contains("F4IOZ"))
        assertTrue(t.contains("Europe/Paris"))
        assertTrue(t.contains("UTC"))
        assertTrue(t.contains("${l.size} passage(s)"))
        assertTrue(t.contains("FM ↓145.8 ↑145.99 MHz"))
        // Paris is one hour ahead of UTC in January: the first pass's two clocks differ by one hour.
        val x = l.first().pass
        val fmtH = { ms: Long, z: String -> java.time.format.DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.of(z)).format(java.time.Instant.ofEpochMilli(ms)) }
        assertTrue(t.contains(fmtH(x.aosEpochMs, "Europe/Paris") + " → " + fmtH(x.losEpochMs, "Europe/Paris")))
        assertTrue(t.contains(fmtH(x.aosEpochMs, "UTC") + " → " + fmtH(x.losEpochMs, "UTC") + " UTC"))
    }

    @Test fun un_transpondeur_lineaire_ne_montre_pas_de_mode() {
        val lin = Transmitter("Linear", "FM", 435_000_000L, 435_050_000L, 145_900_000L, 145_950_000L, true, true, "Transponder")
        assertEquals("linéaire inversé ↓145.9-145.95 ↑435-435.05 MHz (centre ↓145.925)", PlanningDemo.frequences(lin))
    }
}

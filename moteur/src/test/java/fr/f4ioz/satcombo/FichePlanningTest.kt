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
import fr.f4ioz.satcombo.domain.FichePlanning
import fr.f4ioz.satcombo.domain.FichePlanning.Niveau
import fr.f4ioz.satcombo.domain.PassPredictor
import fr.f4ioz.satcombo.domain.PlanningDemo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

/** The planning sheet: window beyond 10 days, age of the elements and its warning, curves, texts to share. */
class FichePlanningTest {

    private val iss = TleEntry("ISS (ZARYA)",
        "1 25544U 98067A   24001.50000000  .00016717  00000-0  30777-3 0  9990",
        "2 25544  51.6416 247.4627 0006703 130.5360 325.0288 15.49512407430303")
    private val fo29 = TleEntry("FO-29",
        "1 24278U 96046B   24001.50000000  .00000010  00000-0  00000-0 0  9990",
        "2 24278  98.5000 200.0000 0350000  30.0000 330.0000 13.53000000 24000")
    private val paris = Observer(48.80, 2.48, 50.0, "JN18FS")
    private val p = PassPredictor()
    private val t0 = 1704110400000L // 2024-01-01 12:00 UTC, the elements' epoch
    private val jour = 86_400_000L
    private val fm = Transmitter("FM voice", "FM", 145_990_000L, null, 145_800_000L, null, false, true, "Transceiver")
    private val zone = ZoneId.of("Europe/Paris")

    private fun fiche(sats: List<TleEntry> = listOf(iss, fo29), de: Long = t0, jours: Int = 1, now: Long = t0 - jour / 2): FichePlanning.Donnees {
        val a = de + jours * jour
        val l = PlanningDemo.calcule(p, paris, sats, de, a, 10.0, mapOf(25544 to listOf(fm)))
        return FichePlanning.construit(p, paris, sats, l, de, PlanningDemo.finEffective(de, a), 10.0, zone, now, "F4IOZ", "JN18FS", tronque = a > PlanningDemo.finEffective(de, a))
    }

    @Test fun la_fenetre_depasse_dix_jours_et_garde_un_plafond() {
        assertTrue(PlanningDemo.JOURS_MAX > 10)
        val l = PlanningDemo.calcule(p, paris, listOf(fo29), t0, t0 + 20 * jour, 10.0)
        assertTrue("passes expected on day 12 and after", l.any { it.pass.aosEpochMs > t0 + 12 * jour })
        assertTrue(l.all { it.pass.aosEpochMs < t0 + 20 * jour })
        val trop = PlanningDemo.calcule(p, paris, listOf(fo29), t0, t0 + 90 * jour, 10.0)
        assertTrue(trop.all { it.pass.aosEpochMs < t0 + PlanningDemo.JOURS_MAX * jour })
        assertEquals(t0 + PlanningDemo.JOURS_MAX * jour, PlanningDemo.finEffective(t0, t0 + 90 * jour))
    }

    @Test fun l_age_des_elements_se_compte_a_maintenant_et_a_la_fin_de_la_fenetre() {
        val a = FichePlanning.ages(listOf(iss), t0 + 2 * jour, t0 + 20 * jour).single()
        assertEquals(2.0, a.ageMaintenantJ!!, 0.01)
        assertEquals(20.0, a.ageFinJ!!, 0.01)
        assertEquals(Niveau.VIEUX, a.niveau)
        assertEquals(Niveau.BON, FichePlanning.niveauPour(3.0))
        assertEquals(Niveau.ATTENTION, FichePlanning.niveauPour(10.0))
        assertEquals(Niveau.VIEUX, FichePlanning.niveauPour(30.0))
        assertEquals(Niveau.VIEUX, FichePlanning.niveauPour(null))
    }

    @Test fun un_avertissement_n_apparait_que_si_les_elements_vieillissent() {
        assertNull(FichePlanning.avertissement(fiche()))
        val vieux = fiche(jours = 25)
        val m = FichePlanning.avertissement(vieux)
        assertNotNull(m)
        assertTrue(m!!.contains("TLE") && m.contains("jours") && m.contains("Rafraîchis"))
        assertEquals(Niveau.VIEUX, vieux.niveau)
        assertTrue(FichePlanning.avertissement(fiche(jours = 40))!!.contains("limitée à ${PlanningDemo.JOURS_MAX}"))
        assertTrue(FichePlanning.texteWhatsApp(vieux).contains("TLE"))
        assertTrue(FichePlanning.texteX(vieux).contains("TLE"))
    }

    @Test fun un_passage_a_son_trace_dans_le_ciel_et_sa_courbe_doppler() {
        val f = fiche()
        assertTrue(f.details.isNotEmpty())
        val d = f.details.first { it.creneau.catnum == 25544 }
        assertFalse(d.exemple)
        assertEquals(145_800_000L, d.refHz)
        assertTrue(d.points.size > 10)
        assertEquals(0, d.points.first().tS)
        assertEquals((d.creneau.pass.losEpochMs - d.creneau.pass.aosEpochMs) / 1000, d.points.last().tS.toLong())
        assertEquals(d.creneau.pass.maxElevationDeg, d.points.maxOf { it.el }, 1.5)
        // Approaching then receding: the shift goes from positive to negative, by a few kHz at 145.8 MHz.
        assertTrue(d.points.first().dopplerHz > 0 && d.points.last().dopplerHz < 0)
        assertTrue(d.points.maxOf { Math.abs(it.dopplerHz) } in 1_000L..8_000L)
        // No known downlink: a stand-in, said so.
        assertTrue(f.details.first { it.creneau.catnum == 24278 }.exemple)
    }

    @Test fun le_texte_pour_x_tient_en_280_caracteres() {
        for (f in listOf(fiche(), fiche(jours = 25), fiche(sats = listOf(iss)), fiche(sats = listOf(fo29), jours = 7))) {
            val x = FichePlanning.texteX(f)
            assertTrue("${x.length} : $x", x.length <= FichePlanning.LIMITE_X)
            assertTrue(x.contains("F4IOZ"))
        }
        val x = FichePlanning.texteX(fiche())
        assertTrue(x.contains("°") && x.contains(":"))
        assertTrue(FichePlanning.texteX(fiche(sats = emptyList())).length <= 280)
    }

    @Test fun le_texte_whatsapp_liste_les_plus_beaux_passages_et_les_liens_sont_encodes() {
        val f = fiche(jours = 3)
        val t = FichePlanning.texteWhatsApp(f, max = 4)
        assertTrue(t.contains("*Planning satellites*") && t.contains("F4IOZ") && t.contains("UTC") && t.contains("SatMe-PC"))
        assertTrue(t.lines().count { it.startsWith("• ") } in 1..4)
        assertTrue(t.contains("↓145.8 MHz"))
        val w = FichePlanning.lienWhatsApp("A B & é")
        assertEquals("https://wa.me/?text=A%20B%20%26%20%C3%A9", w)
        assertTrue(FichePlanning.lienX("x").startsWith("https://twitter.com/intent/tweet?text="))
    }

    @Test fun le_doppler_d_un_lineaire_se_regle_au_centre_de_sa_bande_avant_une_balise() {
        val balise = Transmitter("Beacon", "CW", null, null, 435_100_000L, null, false, true, "Beacon")
        val lin = Transmitter("Linear", "SSB", 432_000_000L, 432_050_000L, 145_900_000L, 145_950_000L, true, true, "Transponder")
        val (ref, _, exemple) = FichePlanning.referenceDescendante(listOf(balise, lin))
        assertEquals(145_925_000L, ref)
        assertFalse(exemple)
        assertEquals(435_100_000L, FichePlanning.referenceDescendante(listOf(balise)).first)
        assertTrue(PlanningDemo.frequences(lin).contains("centre ↓145.925"))
    }
}

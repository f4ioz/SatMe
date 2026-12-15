/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo

import fr.f4ioz.satcombo.data.AgendaStore
import fr.f4ioz.satcombo.data.Observer
import fr.f4ioz.satcombo.data.TleEntry
import fr.f4ioz.satcombo.data.Transmitter
import fr.f4ioz.satcombo.demo.ApiCalculs
import fr.f4ioz.satcombo.domain.FichePlanning
import fr.f4ioz.satcombo.domain.PassPredictor
import fr.f4ioz.satcombo.domain.PlanningDemo
import fr.f4ioz.satcombo.domain.PlanningSked
import fr.f4ioz.satcombo.plateforme.StockageMemoire
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

/** Skeds planned like the Planning: several satellites, a period, one window in full, the sheet, the calendar, the agenda. */
class PlanningSkedTest {

    private val iss = TleEntry("ISS (ZARYA)",
        "1 25544U 98067A   24001.50000000  .00016717  00000-0  30777-3 0  9990",
        "2 25544  51.6416 247.4627 0006703 130.5360 325.0288 15.49512407430303")
    private val fo29 = TleEntry("FO-29",
        "1 24278U 96046B   24001.50000000  .00000010  00000-0  00000-0 0  9990",
        "2 24278  98.5000 200.0000 0350000  30.0000 330.0000 13.53000000 24000")
    private val paris = Observer(48.80, 2.48, 50.0, "JN18FS")
    private val lui = PlanningSked.correspondant("in80", "f1abc")!!
    private val p = PassPredictor()
    private val t0 = 1704110400000L // 2024-01-01 12:00 UTC, the elements' epoch
    private val h = 3_600_000L
    private val fm = Transmitter("FM voice", "FM", 145_990_000L, null, 145_800_000L, null, false, true, "Transceiver")
    private val zone = ZoneId.of("Europe/Paris")

    /** The same window found from another scan start: its times agree to a few seconds (the predictor's step). */
    private fun meme(a: List<Pair<Int, Long>>, b: List<Pair<Int, Long>>) =
        a.size == b.size && a.zip(b).all { (x, y) -> x.first == y.first && kotlin.math.abs(x.second - y.second) < 5_000L }

    private fun deux() = PlanningSked.fenetres(p, listOf(iss, fo29), paris, lui.obs, 0.0, 0.0, t0)

    @Test fun le_correspondant_est_son_carre_et_son_indicatif() {
        assertEquals("IN80", lui.locator); assertEquals("F1ABC", lui.indicatif); assertEquals("F1ABC (IN80)", lui.etiquette)
        assertNull(PlanningSked.correspondant("pas un carré"))
    }

    @Test fun plusieurs_satellites_donnent_les_fenetres_de_chacun_dans_l_ordre() {
        val l = deux()
        assertTrue(l.any { it.catnum == 25544 }); assertTrue(l.any { it.catnum == 24278 })
        assertEquals(l.map { it.deMs }.sorted(), l.map { it.deMs })
        for (f in l) {
            assertTrue(f.dureeMs >= PlanningSked.MIN_MS)
            // The common part lies within both passes.
            assertTrue(f.deMs >= f.moi.aosEpochMs && f.aMs <= f.moi.losEpochMs)
            assertTrue(f.deMs >= f.lui.aosEpochMs && f.aMs <= f.lui.losEpochMs)
            assertTrue(f.aMs <= t0 + PlanningSked.HEURES * h + 3 * h)
        }
        // Each satellite's windows are the ones it gets asked alone (the single-satellite answer of the tab, unchanged).
        for (s in listOf(iss, fo29)) {
            val seul = ApiCalculs.sked(p, s, paris, "IN80", 0.0, 0.0, t0)!!
            assertEquals(seul.map { it.deMs to it.aMs }, l.filter { it.catnum == s.catalogNumber }.map { it.deMs to it.aMs })
        }
        val j = ApiCalculs.skedJson(ApiCalculs.skeds(p, listOf(iss, fo29), paris, "IN80", 0.0, 0.0, t0))
        assertEquals(l.size, j.getJSONArray("fenetres").length())
        assertTrue(j.getJSONArray("fenetres").getJSONObject(0).has("sat"))
        assertNull(ApiCalculs.skeds(p, listOf(iss), paris, "zz", 0.0, 0.0, t0))
    }

    @Test fun la_periode_borne_la_recherche_pour_tous_les_satellites() {
        val de = t0 + 6 * h; val a = t0 + 18 * h
        val l = PlanningSked.fenetresPeriode(p, listOf(iss, fo29), paris, lui.obs, 0.0, 0.0, de, a)
        assertTrue(l.isNotEmpty())
        assertTrue(l.all { it.aMs > de && it.deMs < a })
        // The same windows as over 48 h, kept to the period.
        val tout = deux().filter { it.aMs > de && it.deMs < a && it.deMs >= de + 60_000L }
        assertTrue(tout.isNotEmpty())
        val manque = tout.filter { w -> l.none { it.catnum == w.catnum && kotlin.math.abs(it.deMs - w.deMs) < 5_000L } }
        assertTrue(manque.joinToString { "${it.catnum} ${(it.deMs - de) / 60000} ${(it.aMs - it.deMs) / 1000} moi ${(it.moi.aosEpochMs - de) / 60000} lui ${(it.lui.aosEpochMs - de) / 60000}" } + " / " +
            l.joinToString { "${it.catnum} ${(it.deMs - de) / 60000} ${(it.aMs - it.deMs) / 1000}" }, manque.isEmpty())
        // Beyond 48 h when asked (the Planning's bound: 30 days at most).
        val loin = PlanningSked.fenetresPeriode(p, listOf(fo29), paris, lui.obs, 0.0, 0.0, t0 + 60 * h, t0 + 80 * h)
        assertTrue(loin.isNotEmpty() && loin.all { it.deMs >= t0 + 59 * h })
        val trop = PlanningSked.fenetresPeriode(p, listOf(fo29), paris, lui.obs, 0.0, 0.0, t0, t0 + 60 * 24 * h)
        assertTrue(trop.all { it.deMs < PlanningDemo.finEffective(t0, t0 + 60 * 24 * h) })
        assertTrue(PlanningSked.fenetresPeriode(p, listOf(fo29), paris, lui.obs, 0.0, 0.0, a, de).isEmpty())
        // Through the page's call too.
        val j = ApiCalculs.skeds(p, listOf(iss, fo29), paris, "IN80", 0.0, 0.0, t0, de, a)!!
        assertEquals(l.map { it.deMs }, j.map { it.deMs })
        assertTrue(PlanningSked.libellePeriode(de to a, zone).startsWith("Période : "))
    }

    @Test fun un_choix_de_la_page_retrouve_sa_fenetre() {
        val l = deux()
        val q = l.take(3).joinToString(",") { "${it.catnum}:${it.deMs}:${it.aMs}" } + ",nimporte,1:5:2"
        val c = PlanningSked.lisChoix(q)
        assertEquals(3, c.size)
        val r = PlanningSked.retrouve(p, listOf(iss, fo29), paris, lui.obs, c)
        assertTrue(meme(l.take(3).map { it.catnum to it.deMs }, r.map { it.catnum to it.deMs }))
        assertNull(PlanningSked.retrouve(p, iss, paris, lui.obs, PlanningSked.Choix(24278, t0, t0 + h)))
    }

    @Test fun une_fenetre_dite_en_entier() {
        val f = deux().first { it.catnum == 25544 }
        val d = PlanningSked.detail(p, f, paris, lui, listOf(fm))
        for (c in listOf(d.moi, d.luiCote, d.commune)) assertTrue(c.aosMs <= c.tcaMs && c.tcaMs <= c.losMs)
        assertEquals(f.moi.aosEpochMs, d.moi.aosMs); assertEquals(f.lui.losEpochMs, d.luiCote.losMs)
        assertEquals(f.deMs, d.commune.aosMs); assertEquals(f.aMs, d.commune.losMs)
        assertTrue(d.elMaxMoiFenetre <= d.moi.elMax + 0.5)
        // Paris – IN80 (Madrid): about a thousand kilometres.
        assertTrue(d.distanceKm in 900.0..1300.0)
        assertEquals(145_800_000L, d.refHz); assertFalse(d.exemple); assertEquals(145_990_000L, d.refMonteeHz)
        assertEquals(3, d.doppler.size)
        assertTrue("Doppler of a LEO: a few kHz", d.doppler.all { kotlin.math.abs(it.descenteMoiHz) < 5_000 })
        assertTrue(d.frequences.isNotEmpty() && d.cielMoi.size > 5 && d.cielLui.size > 5 && d.courbe.size > 5)
        val j = ApiCalculs.detailSkedJson(d)
        assertTrue(j.getBoolean("ok")); assertEquals("F1ABC", j.getJSONObject("lui").getString("indicatif"))
        assertFalse(ApiCalculs.detailSkedJson(null).getBoolean("ok"))
    }

    @Test fun la_fiche_du_planning_porte_le_cote_du_correspondant() {
        val l = deux().take(4)
        val d = PlanningSked.fiche(p, paris, lui, l, mapOf(25544 to listOf(fm)), zone, t0, "F4IOZ", "JN18FS", note = "FM 145.990", periode = t0 to t0 + 48 * h)
        val k = d.sked!!
        assertEquals("F1ABC (IN80)", k.etiquette); assertEquals("FM 145.990", k.note)
        assertEquals(4, d.creneaux.size)
        assertEquals(t0, d.deMs); assertEquals(t0 + 48 * h, d.aMs)
        d.creneaux.forEachIndexed { i, c ->
            assertEquals(l[i].deMs, c.pass.aosEpochMs); assertEquals(l[i].aMs, c.pass.losEpochMs)
            assertTrue(k.court[c]!!.startsWith("lui ")); assertTrue(k.long[c]!!.startsWith("F1ABC (IN80)"))
        }
        // Each window's card: my sky and Doppler while he sees it too.
        assertEquals(4, d.details.size)
        assertTrue(d.details.all { it.points.first().tS == 0 })
    }

    @Test fun textes_et_agenda_ics() {
        val l = deux().take(3)
        val t = PlanningSked.texte(l, lui, zone, "F4IOZ", "JN18FS", 1050.0, mapOf(25544 to listOf(fm)), "FM", t0 to t0 + 12 * h)
        assertTrue(t.contains("F1ABC (IN80)") && t.contains("1050 km") && t.contains("Période : ") && t.contains("Note : FM") && t.contains("UTC"))
        assertTrue(PlanningSked.texteWhatsApp(l, lui, zone, "F4IOZ", "JN18FS", 1050.0, emptyMap()).contains("*Skeds satellites*"))
        val x = PlanningSked.texteX(deux(), lui, zone, "F4IOZ")
        assertTrue(x.length <= FichePlanning.LIMITE_X && x.contains("F1ABC"))
        val ics = PlanningSked.ics(l, lui, t0, "FM 145.990")
        assertEquals(3, Regex("BEGIN:VEVENT").findAll(ics).count())
        assertEquals(3, Regex("BEGIN:VALARM").findAll(ics).count())
        assertTrue(ics.contains("TRIGGER:-PT10M") && ics.contains("SUMMARY:Sked F1ABC (IN80) · "))
        assertTrue(ics.lines().all { it.toByteArray().size <= 76 })
        assertTrue(ics.contains(PlanningSked.uid(l[0], lui)))
        // Exported again: the same ids (the calendar updates its events).
        assertEquals(ics.lines().filter { it.startsWith("UID:") }, PlanningSked.ics(l, lui, t0 + h, "FM 145.990").lines().filter { it.startsWith("UID:") })
    }

    @Test fun planifier_plusieurs_skeds_les_met_a_l_agenda_une_fois() {
        val s = StockageMemoire()
        val l = deux().take(3).map { Triple(it.sat, it.deMs, it.aMs) }
        assertEquals(3, ApiCalculs.skedsAgenda(s, AgendaStore.load(s), l, "in80", "f1abc", "FM 145.990", 15, t0))
        val a = AgendaStore.load(s)
        assertEquals(3, a.size)
        assertTrue(a.all { it.kind == "SKED" && it.title == "Sked F1ABC (IN80)" && it.note == "FM 145.990" && it.leadMin == 15 })
        assertEquals(l.map { it.second }.sorted(), a.map { it.timeMs }.sorted())
        assertEquals(3, a.map { it.id }.distinct().size)
        // Asked again: nothing doubled.
        assertEquals(0, ApiCalculs.skedsAgenda(s, AgendaStore.load(s), l, "IN80", "F1ABC", "", 10, t0))
        assertEquals(3, AgendaStore.load(s).size)
        // The single sked as before when no callsign is given.
        val s2 = StockageMemoire()
        ApiCalculs.skedAgenda(s2, iss, "in80", t0, t0 + 300_000L, t0)
        assertEquals("Sked IN80", AgendaStore.load(s2).single().title)
        assertEquals(10, AgendaStore.load(s2).single().leadMin)
    }
}

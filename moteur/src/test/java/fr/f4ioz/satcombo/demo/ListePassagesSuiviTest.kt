/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.demo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Suivi tab's pass list: a pass already over leaves it, and the list is reloaded while the page stays open. */
class ListePassagesSuiviTest {
    private val page = PagePc.HTML

    @Test fun un_passage_fini_quitte_la_liste() {
        val dessine = page.substringAfter("function dessinePassages() {").substringBefore("g('passages').innerHTML")
        assertTrue(dessine.contains("(P || []).filter(p => p.los > n &&"))
    }

    @Test fun la_liste_ne_montre_que_la_duree_choisie_six_heures_au_depart() {
        val dessine = page.substringAfter("function dessinePassages() {").substringBefore("g('passages').innerHTML")
        assertTrue(dessine.contains("const fin = n + SUV.heures * 3600000;"))
        assertTrue(dessine.contains("p.los > n && p.aos < fin"))
        assertTrue(page.contains("var SUV = { heures: 6, groupe: false, max: 30, tout: false"))
        // The first rows only, the rest behind « Montrer la suite ».
        assertTrue(dessine.contains("rangees = toutes.slice(0, SUV.tout ? 150 : SUV.max)"))
        assertTrue(page.contains("<button type=\"button\" onclick=\"suvTout()\""))
        // The three spans, in the card's title; the calendar file follows the span shown.
        listOf(6, 12, 24).forEach { assertTrue(page.contains("data-h=\"$it\" onclick=\"suvDuree($it)\"")) }
        assertTrue(page.contains("'&heures=' + SUV.heures"))
        assertFalse(page.contains("Prochains passages (24 h)"))
    }

    @Test fun un_par_satellite_range_les_passages_suivants_derriere_un_plus() {
        assertTrue(page.contains("id=\"suv-groupe\" onchange=\"suvGroupe(this.checked)\""))
        val dessine = page.substringAfter("function dessinePassages() {").substringBefore("g('passages').innerHTML")
        assertTrue(dessine.contains("const toutes = suvRangees(ps)"))
        assertTrue(dessine.contains("suvHtmlPlus(r)"))
    }

    @Test fun les_elements_vieux_ne_sont_dits_qu_une_fois_par_satellite() {
        val dessine = page.substringAfter("function dessinePassages() {").substringBefore("g('passages').innerHTML")
        assertTrue(dessine.contains("tle = p.tle && !tleVu.has(p.catnum)"))
        assertTrue(dessine.contains("(tle ? ' <span class=\"tle-vieux"))
        assertFalse(dessine.contains("(p.tle ? ' <span class=\"tle-vieux"))
    }

    @Test fun soleil_ou_eclipse_et_passages_a_ne_pas_manquer_sont_marques() {
        val dessine = page.substringAfter("function dessinePassages() {").substringBefore("g('passages').innerHTML")
        assertTrue(dessine.contains("suvHtmlLum(p) + suvHtmlReco(p)"))
        listOf("SOLEIL", "PARTIEL", "ECLIPSE").forEach { assertTrue(SuiviPagePc.SCRIPT.contains("$it: ['")) }
        val p = fr.f4ioz.satcombo.data.SatPass("ISS", 25544, 0L, 600_000L, 40.0, 10.0, 100.0, sunlit = true, nightAtObserver = false, eclipsed = true)
        assertEquals("PARTIEL", ApiStation.passage(p).getString("lum"))
        assertFalse(ApiStation.passage(p).has("reco"))
        assertEquals("locator nouveau JN05 (F1AAA)", ApiStation.passage(p, reco = listOf("locator nouveau JN05 (F1AAA)")).getJSONArray("reco").getString(0))
    }

    @Test fun pret_pour_le_passage_lit_sans_rien_lancer() {
        val pret = page.substringAfter("async function suvPret() {").substringBefore("suvMarque();")
        // One GET, no POST: the card tells, it starts nothing.
        assertTrue(pret.contains("fetch('api/passage/pret')"))
        assertFalse(pret.contains("post("))
        assertFalse(pret.contains("method"))
        assertTrue(page.contains("<details class=\"suv-pret\" id=\"suv-pret\" hidden>"))
        val j = ApiStation.pret("ISS", fr.f4ioz.satcombo.domain.FichePret.lignes(fr.f4ioz.satcombo.domain.FichePret.Station(posteConnecte = false)))
        assertEquals(3, j.getInt("manque"))
        assertEquals(5, j.getJSONArray("lignes").length())
        assertEquals("MANQUE", j.getJSONArray("lignes").getJSONObject(0).getString("etat"))
        // No satellite followed: nothing to say.
        assertEquals("", ApiStation.pret("", emptyList()).getString("resume"))
    }

    @Test fun un_clic_sur_un_passage_ouvre_son_apercu_sans_rien_suivre() {
        // « Ses prochains passages »: the whole row; the general list: the small sky of the row (the row itself still follows).
        assertTrue(page.contains("<tr class=\"apc-l\" tabindex=\"0\" data-apc=\"' + apcCle(p) + '\""))
        assertTrue(page.contains("onclick=\"apcOuvre(' + p.catnum + ',' + p.aos + ',\\'suivants\\',event)\""))
        assertTrue(page.contains("<td class=\"rosace apc-r\""))
        assertTrue(page.contains("onclick=\"apcOuvre(' + p.catnum + ',' + p.aos + ',\\'liste\\',event)\""))
        // The preview lives in the sky's frame, with its way back.
        val ecran = page.substringAfter("<div class=\"ecran\" id=\"s-ecran\"").substringBefore("id=\"infos-passage\"")
        assertTrue(ecran.contains("<div id=\"apc\" hidden"))
        assertTrue(ecran.contains("onclick=\"apcFerme()\""))
        // Read only: one GET, no POST, no « suivre », nothing tuned nor turned.
        val apercu = SuiviPagePc.SCRIPT.substringAfter("var APC = {").substringBefore("async function apcAgenda()")
        assertTrue(apercu.contains("fetch('api/passage/apercu?catnum=' + APC.catnum + '&aos=' + APC.aos)"))
        listOf("post(", "method", "suivre(", "api/rotor", "api/cat", "preparePassage").forEach { assertFalse(it, apercu.contains(it)) }
        // The live sky's own grid and zones, not a second drawing.
        assertTrue(apercu.contains("let s = grilleCiel();"))
        assertTrue(apercu.contains("zoneSvg("))
        // Back to the live sky when a followed pass begins; the arrows walk the list.
        assertTrue(SuiviPagePc.SCRIPT.contains("if (enCours && !APC.suiviEnCours) { apcFerme('Le passage suivi commence : retour au ciel en direct'); return; }"))
        assertTrue(SuiviPagePc.SCRIPT.contains("apcPas(ev.key === 'ArrowDown' ? 1 : -1)"))
        assertTrue(page.contains("  apcTic();"))
    }

    @Test fun la_liste_est_rechargee_et_redessinee_sans_recharger_la_page() {
        assertTrue(page.contains("setInterval(chargeListe, 120000);"))
        assertTrue(page.contains("setInterval(() => { if (P && P.length) dessinePassages(); }, 30000);"))
    }
}

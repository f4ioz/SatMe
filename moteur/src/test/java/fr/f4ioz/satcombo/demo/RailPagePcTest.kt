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
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * The rail by groups and the lighter header strip (RailPagePc): the tabs kept
 * and the ones folded as the page is served, a « +n » per group, the script on
 * every page that has the rail, and what must never change — the transmission
 * light, Escape, the phone's own pages.
 */
class RailPagePcTest {
    private val h = PagePc.HTML

    @Test fun les_onglets_gardes_existent_et_les_autres_sont_replies() {
        assertTrue(PagePc.TOUS.containsAll(RailPagePc.EPINGLES))
        assertTrue("station" in RailPagePc.EPINGLES && "reglages" in RailPagePc.EPINGLES && "carnet" in RailPagePc.EPINGLES)
        // The journal and the sheet are links (pages of their own), the others buttons.
        PagePc.TOUS.filter { it !in setOf("journal", "planche") }.forEach { o ->
            val m = Regex("<button data-v=\"$o\" title=\"[^\"]*\" class=\"[^\"]*\"( data-r)?").find(h)
            assertTrue(o, m != null)
            assertEquals(o, o !in RailPagePc.EPINGLES, m!!.groupValues[1].isNotEmpty())
        }
        assertTrue(Regex("<a class=\"ui-c\" href=\"journal\" title=\"[^\"]*\" data-r>").containsMatchIn(h))
        // On its own page the journal's tab is marked folded too: shown there because it is the page.
        assertTrue(Regex("<a class=\"actif ui-c\" aria-current=\"page\" href=\"journal\" title=\"[^\"]*\" data-r>").containsMatchIn(PagePc.barre("journal")))
    }

    /** Folded at 48 px wide in a 900 px window: 32 px a tab, the groups' names, the « +n » rows, the foot. */
    @Test fun le_rail_servi_tient_dans_900_px() {
        val onglets = RailPagePc.EPINGLES.size * 32
        val reste = 34 + 4 * 18 + 4 * 20 + 6 * 9 + 101 + 12
        assertTrue("${onglets + reste} px", onglets + reste <= 880)
    }

    @Test fun un_plus_par_groupe_et_le_script_sur_chaque_page() {
        assertEquals(6, Regex("class=\"ws-p\"").findAll(h).count())
        assertEquals(6, Regex("class=\"ws-p\"").findAll(PagePc.barre("planche")).count())
        // The phone's wrapper rewrites every bare <script>: this one carries an id, and stays the only one added.
        assertEquals(1, Regex("<script id=\"rail-groupes\">").findAll(h).count())
        assertEquals(1, Regex("<script>").findAll(h).count())
        assertTrue(h.indexOf("<script id=\"rail-groupes\">") in h.indexOf("</nav>") until h.indexOf("<header id=\"tete\">"))
        assertTrue(PagePc.SCRIPT_BARRE.contains("rail-epingles"))
        assertTrue(PagePc.STYLE_CADRE.contains("body.cadre-n #onglets .ws-l > [data-r]:not(.actif) { display:none; }"))
        assertTrue(PagePc.STYLE_BARRE.contains("body.cadre-n"))
    }

    /**
     * « Écouter ici » (the station's sound in this browser) keeps its words while the strip tightens: they leave at the last
     * level only. Tightened at level 3, the button was a bare pair of headphones on any screen: « the listen button is gone ».
     */
    @Test fun ecouter_ici_garde_ses_mots_jusqu_au_dernier_niveau() {
        assertTrue(Regex("<button id=\"ec-btn\" class=\"h-cmd\"[^>]*>.*?<span>Écouter ici</span></button>").containsMatchIn(h))
        val regles = Regex("#tete\\.serre-(\\d)([^{}]*)\\{ display:none; \\}").findAll(RailPagePc.STYLE)
            .flatMap { m -> m.value.substringBefore('{').split(',').map { (Regex("serre-(\\d)").find(it)?.groupValues?.get(1)?.toInt() ?: 0) to it.trim() } }.toList()
        assertTrue(regles.size >= 8)
        // Its own rule: the last level, no sooner.
        assertEquals(listOf(8), regles.filter { "#ec-btn" in it.second && ":not(#ec-btn)" !in it.second }.map { it.first })
        // No rule for every header command (.h-cmd) may take its words on the way.
        regles.filter { it.second.endsWith(".h-cmd span") }.forEach { assertTrue(it.second, false) }
        assertTrue(regles.any { it.first == 4 && it.second.endsWith(".h-cmd:not(#ec-btn) span") })
    }

    @Test fun rien_ne_touche_a_l_emission_ni_au_telephone() {
        // No rule on the transmission light (h-tx), only on the word of the « Émettre » chip (h-txf).
        assertFalse(Regex("[.#]h-tx(?!f)").containsMatchIn(RailPagePc.STYLE))
        assertTrue(h.contains("<button id=\"h-tx\" class=\"h-tx\" hidden onclick=\"arretEmissions()\""))
        // Escape closes the menu and goes on to the page (it stops a transmission there).
        assertTrue(RailPagePc.SCRIPT.contains("if (e.key === 'Escape') ferme(); }"))
        assertFalse(Regex("keydown[^\\n]*(preventDefault|stopPropagation)").containsMatchIn(RailPagePc.SCRIPT))
        // The phone's own pages keep their frame: every new rule hangs on the class the script gives back there.
        assertTrue(RailPagePc.SCRIPT.contains("if (window.SATME_TELEPHONE) corps.classList.remove('cadre-n')"))
        RailPagePc.STYLE.lines().map { it.trim() }.filter { it.startsWith("#tete") || it.startsWith("header#tete") || it.startsWith("#onglets .ws-t") }
            .forEach { assertTrue(it, false) }
        // The two clocks' box is nothing without the class.
        assertTrue(RailPagePc.STYLE.contains(".h-heures { display:contents; }"))
        assertTrue(h.contains("<span class=\"h-heures\"><span id=\"heure\"></span><span id=\"h-utc\""))
    }

    @Test fun le_script_des_pages_a_part_est_syntaxiquement_correct() {
        val node = try { ProcessBuilder("node", "--version").start().also { it.waitFor() }.exitValue() == 0 } catch (e: Exception) { false }
        assumeTrue("node absent", node)
        val f = File.createTempFile("satme-barre", ".js")
        try {
            f.writeText(PagePc.SCRIPT_BARRE)
            val p = ProcessBuilder("node", "--check", f.path).redirectErrorStream(true).start()
            val sortie = p.inputStream.bufferedReader().readText()
            assertTrue(sortie.take(600), p.waitFor() == 0)
        } finally { f.delete() }
    }
}

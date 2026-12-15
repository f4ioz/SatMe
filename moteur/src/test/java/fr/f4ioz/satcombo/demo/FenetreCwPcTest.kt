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
 * The floating « QSO CW » window: in the page, made like the FT4/FT8 QSO window (centred at 18vh, moved within the screen,
 * its place kept, double-click to put it back), every button the CW tab's own function, and nothing sent by itself.
 */
class FenetreCwPcTest {
    private val page = PagePc.HTML
    private val js = FenetreCwPc.JS
    private fun node(): Boolean = try { ProcessBuilder("node", "--version").start().also { it.waitFor() }.exitValue() == 0 } catch (e: Exception) { false }

    @Test fun dans_la_page_avec_son_bouton_dans_l_onglet() {
        listOf("cwq", "cwq-tete", "cwq-ind", "cwq-sous", "cwq-texte", "cwq-tampon", "cwq-parti", "cwq-reste", "cwq-mem", "cwq-meme-v", "cwq-cale",
            "cwq-echo", "cwq-stop", "cw2-q-ouvre").forEach { assertTrue(it, page.contains("id=\"$it\"")) }
        assertTrue(page.contains("function cwqRend(") && page.contains("function cw2TexteLui("))
        // The tab's button opens it; the tab's rendering feeds it.
        assertTrue(page.contains("onclick=\"cwqOuvre()\""))
        assertTrue(OngletCwPc.JS.contains("if (typeof cwqRend === 'function') cwqRend();"))
    }

    @Test fun faite_comme_la_fenetre_qso_ft() {
        val css = Regex("""\.cwq \{ position:fixed;[^}]*\}""").find(page)!!.value
        assertTrue(css.contains("top:18vh") && css.contains("left:calc(50% - min(220px, 50vw - 10px))"))
        assertTrue(js.contains("satme-cwq-pos") && js.contains("pointercancel") && js.contains("dblclick") && js.contains("setPointerCapture"))
        assertTrue("localStorage protégé", js.contains("try { CWQ_POS = cwqLit(localStorage.getItem") && js.contains("try { if (CWQ_POS) localStorage.setItem"))
        assertTrue(page.contains("onclick=\"cwqFerme()\"") && page.contains("aria-label=\"Fermer\""))
    }

    @Test fun rien_n_emet_tout_seul_et_aucune_nouvelle_route() {
        // No route of its own: the CW tab's functions only.
        assertFalse(js.contains("fetch(") || js.contains("api/") || js.contains("X-SatMe-Geste") || js.contains("post("))
        assertTrue(js.contains("cw2EnvoieMemoire(+x.dataset.n)"))
        assertTrue(page.contains("onclick=\"cw2Stop()\"") && page.contains("onclick=\"cw2MemeVitesse()\""))
        assertTrue(js.contains("cw2Cale(ch.hz)") && js.contains("cw2CaleMode()"))
        // Its one timer only hides it.
        assertEquals(1, Regex("""setInterval\(""").findAll(js).count())
        val minuterie = js.substringAfter("setInterval(")
        assertFalse(minuterie.contains("cw2Envoie") || minuterie.contains("cw2Geste") || minuterie.contains("click"))
        assertTrue(minuterie.contains("ov.hidden = true"))
        // Alt+1..6: a click on the window's own memory button, never from the QO-100 panel (its own Alt keys).
        val touches = js.substringAfter("document.addEventListener('keydown'").substringBefore("});")
        assertTrue(touches.contains("Digit[1-6]") && touches.contains("b.click()") && touches.contains("closest('#btx')"))
        assertFalse(touches.contains("cw2EnvoieMemoire"))
        // The render never sends: building the buttons only.
        val rend = js.substringAfter("function cwqRend()").substringBefore("document.addEventListener")
        assertEquals("one memory send, the button's own click", 1, Regex(Regex.escape("cw2EnvoieMemoire(")).findAll(js).count())
        assertTrue(rend.contains("x.onclick = function () { cw2EnvoieMemoire(+x.dataset.n); }"))
        assertFalse(rend.contains(".click()") || rend.contains("cw2Stop(") || rend.contains("cw2Cale("))
    }

    @Test fun les_textes_sont_en_francais_et_en_anglais() {
        val textes = ApparencePagePc.SOURCE.getJSONObject("textes")
        val src = FenetreCwPc.HTML + FenetreCwPc.JS
        val cles = Regex("""data-apt[tp]?="(cw_[a-z0-9_]+)"""").findAll(src).map { it.groupValues[1] }.toMutableSet()
        cles += Regex("""cw2T\('([a-z0-9_]+)'""").findAll(src).map { "cw_" + it.groupValues[1] }
        assertTrue(cles.size >= 10)
        cles.forEach { k ->
            assertTrue("texte absent : $k", textes.has(k))
            assertTrue("$k en", textes.getJSONObject(k).getString("en").isNotBlank())
        }
    }

    @Test fun fonctions_pures_sous_node() {
        assumeTrue("node absent", node())
        val d = File.createTempFile("satme-cwq", "").let { it.delete(); File(it.path).apply { mkdirs() } }
        try {
            val script = File(d, "essai.js")
            script.writeText(FenetreCwPc.PURES + """
var assert = require('assert');
// Kept within the screen for its own size.
assert.deepStrictEqual(cwqBorne({ x: 100, y: 200 }, 440, 300, 1400, 900), { x: 100, y: 200 });
assert.deepStrictEqual(cwqBorne({ x: 1300, y: 850 }, 440, 300, 1400, 900), { x: 960, y: 600 });
assert.deepStrictEqual(cwqBorne({ x: -50, y: -9 }, 440, 300, 1400, 900), { x: 0, y: 0 });
assert.deepStrictEqual(cwqBorne({ x: 'a', y: null }, 440, 300, 1400, 900), { x: 0, y: 0 });
// What localStorage kept: a place, else the centred default.
assert.deepStrictEqual(cwqLit('{"x":12,"y":34}'), { x: 12, y: 34 });
assert.strictEqual(cwqLit(null), null); assert.strictEqual(cwqLit('{pas du json'), null); assert.strictEqual(cwqLit('{"x":"a","y":3}'), null);
// The message going out: gone and waiting.
assert.deepStrictEqual(cwqTampon('CQ CQ DE F4IOZ K', 'CQ CQ D'), { partis: 'CQ CQ D', restants: 'E F4IOZ K' });
assert.deepStrictEqual(cwqTampon('CQ K', ''), { partis: '', restants: 'CQ K' });
assert.deepStrictEqual(cwqTampon('CQ K', 'CQ K'), { partis: 'CQ K', restants: '' });
assert.deepStrictEqual(cwqTampon('', 'X'), { partis: '', restants: '' });
assert.deepStrictEqual(cwqTampon('ABC', 'XY'), { partis: 'XY', restants: '' });
// Opening: the first look opens nothing (a page reloaded), a new callsign opens, × holds for the same contact.
var E = { cle: null, ferme: true };
E = cwqEtat(E, 'dl1abc'); assert.deepStrictEqual(E, { cle: 'DL1ABC', ferme: true });
E = cwqEtat(E, 'DL1ABC'); assert.strictEqual(E.ferme, true);
E = cwqEtat(E, 'G4XYZ'); assert.deepStrictEqual(E, { cle: 'G4XYZ', ferme: false });
E.ferme = true; E = cwqEtat(E, 'G4XYZ'); assert.strictEqual(E.ferme, true);
E = cwqEtat(E, ''); assert.deepStrictEqual(E, { cle: '', ferme: true });
E = cwqEtat(E, 'G4XYZ'); assert.strictEqual(E.ferme, false, 'the same callsign typed again after a blank: a new contact');
// Opened by the button with no callsign: stays open while nothing changes.
E = cwqEtat({ cle: '', ferme: false }, ''); assert.strictEqual(E.ferme, false);
console.log('ok');
""")
            val pr = ProcessBuilder("node", script.path).redirectErrorStream(true).start()
            val sortie = pr.inputStream.bufferedReader().readText()
            assertEquals(sortie, 0, pr.waitFor())
            assertTrue(sortie, sortie.trim().endsWith("ok"))
        } finally { d.deleteRecursively() }
    }
}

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

/** The FT8/FT4 tab, second pass: it follows the theme, a second call on the same pass is asked first, the centre is blocks and pills. */
class FtVisuel2PageTest {
    private val html = PagePc.HTML
    private fun node(): Boolean = try { ProcessBuilder("node", "--version").start().also { it.waitFor() }.exitValue() == 0 } catch (e: Exception) { false }

    // ------------------------------------------------------------------ the light theme

    private fun theme(nom: String): Map<String, IntArray> {
        val bloc = Regex("""\[data-theme="$nom"\][^{]*\{([^}]*)\}""").find(ApparencePagePc.THEMES)!!.groupValues[1]
        return Regex("""--([a-z0-9-]+):\s*#([0-9A-Fa-f]{6})""").findAll(bloc).associate { m ->
            val h = m.groupValues[2]; m.groupValues[1] to intArrayOf(h.substring(0, 2).toInt(16), h.substring(2, 4).toInt(16), h.substring(4, 6).toInt(16))
        }
    }
    private fun lum(c: IntArray): Double { fun f(v: Int): Double { val x = v / 255.0; return if (x <= 0.03928) x / 12.92 else Math.pow((x + 0.055) / 1.055, 2.4) }; return 0.2126 * f(c[0]) + 0.7152 * f(c[1]) + 0.0722 * f(c[2]) }
    private fun contraste(a: IntArray, b: IntArray): Double { val x = lum(a); val y = lum(b); return (maxOf(x, y) + 0.05) / (minOf(x, y) + 0.05) }

    @Test fun chaque_theme_garde_le_texte_et_les_couleurs_de_l_onglet_lisibles() {
        for (nom in listOf("sombre", "clair", "aurore", "phosphore", "sable")) {
            val t = theme(nom)
            for (fond in listOf("s1", "s2", "creux")) {
                for (c in listOf("texte", "texte-2")) assertTrue("$nom $c sur $fond", contraste(t[c]!!, t[fond]!!) >= 4.5)
                // The colours the tab paints with (callsigns, tags, bars, the TX band): readable, as large or bold text.
                for (c in listOf("ok", "warn", "danger", "rx", "tx", "mark", "sat", "texte-3")) assertTrue("$nom $c sur $fond : " + contraste(t[c]!!, t[fond]!!), contraste(t[c]!!, t[fond]!!) >= 3.0)
            }
        }
    }

    @Test fun les_cadres_et_les_canvas_lisent_les_variables_du_theme() {
        // The frames no longer carry a fixed dark colour.
        assertFalse(html.contains("border-radius:var(--r2); background:#05070D; cursor:crosshair;"))
        assertFalse(html.contains("background:radial-gradient(circle closest-side,#0B1A24"))
        assertFalse("la bulle de droite n'est plus codée en sombre", html.contains("background:#12302D"))
        assertTrue(FtVisuelJs.CSS.contains(".f8-cascade { background:var(--creux)") && FtVisuelJs.CSS.contains(".f8-radar { background:radial-gradient(circle closest-side, color-mix(in srgb, var(--rx) 9%, var(--creux))"))
        // The canvases read the variables and redraw at a change of theme.
        for (f in listOf("function ftvCol(", "function ftvLit(", "function ftvClair(", "function ftvPaletteCascade(", "function ftvTheme(", "new MutationObserver(ftvTheme)"))
            assertTrue(f, html.contains(f))
        val cascade = html.substringAfter("function dessineCascade() {").substringBefore("g('8-cascade').addEventListener('click'")
        assertFalse("la cascade n'écrit plus de fond sombre", cascade.contains("'#05070D'"))
        assertTrue(cascade.contains("ftvPaletteCascade()") && cascade.contains("ftvCol('s2'"))
        val radar = html.substringAfter("function dessineRadar() {").substringBefore("setInterval(() => { if (!g('v-ft8').hidden && H && !f8Carte) dessineRadar(); }, 120);")
        assertFalse(radar.contains("rgba(232,240,247") || radar.contains("'#E8F0F7'") || radar.contains("rgba(63,224,200"))
        assertTrue(html.substringAfter("function dessineCarte8() {").substringBefore("function ").let { it.contains("F8V.clair = ftvClair()") })
        // The strip's own pieces too.
        assertFalse(FtVisuelJs.JS.contains("rgba(6,19,26") || FtVisuelJs.JS.contains("'#3FE0C8'"))
    }

    // ------------------------------------------------------------------ already worked on this pass

    @Test fun la_page_pose_la_question_avant_un_deuxieme_appel_et_ne_part_que_du_bouton() {
        for (id in listOf("ftv-dbl", "ftv-dbl-msg", "ftv-dbl-non", "ftv-dbl-oui")) assertTrue(id, html.contains("id=\"$id\""))
        assertTrue(html.indexOf("id=\"ftv-dbl\"") > html.indexOf("id=\"v-ft8\""))
        // Every start goes through f8txDemarre, which asks first; only the dialog's second button comes back with the question skipped.
        val dem = html.substringAfter("async function f8txDemarre(q, sansQuestion) {").substringBefore("function f8txCq()")
        assertTrue(dem.contains("ftvGardeDoublon(q)") && dem.indexOf("ftvGardeDoublon(q)") < dem.indexOf("f8txPost(q)"))
        assertTrue(FtVisuelJs.JS.contains("function ftvDblAppelle() { const d = FTV_DBL; ftvDblFerme(); if (d) f8txDemarre(d.q, true); }"))
        // The sound test calls no station: it skips the question too, and nothing else does.
        assertEquals("seuls ftvDblAppelle et le test du son sautent la question", listOf("'testeSon=1'", "d.q"),
            Regex("f8txDemarre\\(([^)]*), true\\)").findAll(html).map { it.groupValues[1] }.toList().sorted())
        // Cancel and Escape never call.
        assertTrue(FtVisuelJs.HTML_OVERLAY.contains("onclick=\"ftvDblFerme()\"") && FtVisuelJs.HTML_OVERLAY.contains("onclick=\"ftvDblAppelle()\""))
        // The tags: « ✓ déjà ce passage » (this pass) is not « ✓ déjà » (another day).
        assertTrue(html.contains("'✓ déjà ce passage'") && html.contains("'✓ déjà'"))
        // Nothing new goes out by itself: no post, no auto flag set from the new code.
        val js = FtVisuelJs.JS + FtVisuelJs.PURES
        assertFalse(js.contains("fetch(") || js.contains("f8txPost(") || js.contains("auto=1") || js.contains("ar=1"))
    }

    @Test fun les_fonctions_pures_du_doublon_et_du_theme() {
        assumeTrue("node absent", node())
        val d = File.createTempFile("satme-ftv2", "").let { it.delete(); File(it.path).apply { mkdirs() } }
        try {
            val script = File(d, "essai.js")
            script.writeText(FtVisuelJs.PURES + """
var assert = require('assert');
// ---- the bare callsign
assert.strictEqual(ftvBase('F4XYZ'), 'F4XYZ');
assert.strictEqual(ftvBase('f4xyz/p'), 'F4XYZ');
assert.strictEqual(ftvBase('F4XYZ/MM'), 'F4XYZ');
assert.strictEqual(ftvBase('DL/F4XYZ'), 'F4XYZ');
assert.strictEqual(ftvBase('<F4XYZ>'), 'F4XYZ');
assert.strictEqual(ftvBase(''), ''); assert.strictEqual(ftvBase(null), '');
// ---- already worked on this pass: the list the server sends for the pass (or the last 30 minutes)
var L = [{ c: 'F4XYZ', t: 1000, rapport: '-08', via: 'carnet' }, { c: 'DL1ABC', t: 900, rapport: '', via: 'appel' }, { c: 'F4XYZ', t: 2000, rapport: '-05', via: 'carnet' }];
assert.strictEqual(ftvDejaPassage('F4XYZ', L).t, 2000, 'the latest');
assert.strictEqual(ftvDejaPassage('F4XYZ/P', L).t, 2000, 'with a suffix it is the same station');
assert.strictEqual(ftvDejaPassage('f4xyz', L).c, 'F4XYZ');
assert.strictEqual(ftvDejaPassage('F4XYY', L), null, 'another callsign');
assert.strictEqual(ftvDejaPassage('DL1ABC', L).via, 'appel');
assert.strictEqual(ftvDejaPassage('F4XYZ', L, 3000), null, 'older than the start of the pass: another pass');
assert.strictEqual(ftvDejaPassage('F4XYZ', L, 1500).t, 2000);
assert.strictEqual(ftvDejaPassage('F4XYZ', [], 0), null); assert.strictEqual(ftvDejaPassage('F4XYZ', null), null); assert.strictEqual(ftvDejaPassage('', L), null);
// ---- which request is a call to a station
assert.strictEqual(ftvCibleAppel('repond=CQ%20F4XYZ%20JN18&de=F4XYZ&a=&loc=JN18&db=-8&hz=1500&t=1'), 'F4XYZ');
assert.strictEqual(ftvCibleAppel('appelle=F4XYZ%2FP&loc='), 'F4XYZ/P');
assert.strictEqual(ftvCibleAppel('cq=1'), ''); assert.strictEqual(ftvCibleAppel('actif=1'), ''); assert.strictEqual(ftvCibleAppel('suivant=1'), ''); assert.strictEqual(ftvCibleAppel('tune=1'), '');
// ---- the words
assert.strictEqual(ftvTexteDoublon('F4XYZ', { via: 'carnet', rapport: '-08' }, '14:32 UTC', false), 'F4XYZ déjà contacté sur ce passage (14:32 UTC, report \u221208) \u2014 Appeler quand même ?');
assert.strictEqual(ftvTexteDoublon('F4XYZ', { via: 'carnet', rapport: '' }, '14:32 UTC', false), 'F4XYZ déjà contacté sur ce passage (14:32 UTC) \u2014 Appeler quand même ?');
assert.strictEqual(ftvTexteDoublon('F4XYZ', { via: 'appel' }, '14:32 UTC', false), 'F4XYZ déjà appelé sur ce passage (14:32 UTC) \u2014 Appeler quand même ?');
assert.ok(ftvTexteDoublon('F4XYZ', { via: 'carnet', rapport: '+03' }, '14:32 UTC', true).indexOf('dans les 30 dernières minutes') > 0);
// ---- the waterfall's two colour tables
var S = ftvTable(FTV_STOPS_SOMBRE), C = ftvTable(FTV_STOPS_CLAIR);
assert.strictEqual(S.length, 256); assert.strictEqual(C.length, 256);
assert.deepStrictEqual(S[0], [5, 7, 13]); assert.deepStrictEqual(S[255], [255, 255, 230]);
assert.deepStrictEqual(C[0], [236, 241, 246]); assert.deepStrictEqual(C[255], [74, 34, 8]);
// light: the quiet floor is the lightest, a strong line the darkest (it stands out on the paper)
function l(c) { return 0.2126 * c[0] + 0.7152 * c[1] + 0.0722 * c[2]; }
assert.ok(l(C[0]) > 200 && l(C[255]) < 70 && l(C[128]) < l(C[40]));
// the contrast ratio
assert.ok(Math.abs(ftvContraste([0, 0, 0], [255, 255, 255]) - 21) < 0.01);
assert.ok(ftvContraste([19, 32, 42], [255, 255, 255]) > 12);
console.log('ok');
""")
            val p = ProcessBuilder("node", script.path).redirectErrorStream(true).start()
            val out = p.inputStream.bufferedReader().readText(); p.waitFor()
            assertEquals(out, 0, p.exitValue()); assertTrue(out, out.trim().endsWith("ok"))
        } finally { d.deleteRecursively() }
    }

    // ------------------------------------------------------------------ the centre

    @Test fun le_centre_est_en_blocs_avec_pictogrammes_et_aucune_fonction_perdue() {
        val h = Ft8EmissionJs.HTML
        // Blocks with a title and a pictogram.
        assertTrue(Regex("""class="ftv-bloc[^"]*"[^>]* aria-label""").findAll(h).count() >= 4)
        assertTrue(Regex("""<(?:div|summary) class="ftv-bt"><span class="ftv-bi" data-ico""").findAll(h).count() >= 3)
        // The ids of before are all there.
        val ids = listOf("f8tx", "f8tx-pastille", "f8tx-simple", "f8tx-cq", "f8tx-actif", "f8tx-stop", "f8tx-statut", "f8tx-barre", "f8tx-progres", "f8tx-qso", "f8q-carte", "f8q-pile",
            "f8tx-moi", "f8tx-noter", "f8tx-horloge", "f8tx-ou", "f8tx-mode", "f8tx-echo", "f8tx-los", "f8tx-son", "f8tx-o-msg", "f8tx-o-auto", "f8tx-o-son", "f8tx-p-msg", "f8tx-dx", "f8tx-dxl",
            "f8tx-msgs", "f8tx-hz", "f8tx-tient", "f8tx-rrr", "f8tx-pair", "f8tx-auto", "f8tx-reglages", "f8tx-niv", "f8tx-calage", "f8tx-donnees", "f8tx-dev", "f8tx-tune", "f8tx-ar", "f8tx-ae", "f8tx-guet")
        for (id in ids) assertTrue(id, h.contains("id=\"$id\""))
        for (f in listOf("f8txCq()", "f8txActive()", "f8txArret()", "f8txDx()", "f8txLibre()", "f8txBasculeSimple()", "f8txOnglet('msg')")) assertTrue(f, h.contains(f))
        // The six messages are the pills of the sequence: CQ, call, report, R+report, RR73, 73; the typed texts stay, in a folded box.
        assertTrue(h.contains("id=\"ftv-pastilles\"") && h.contains("id=\"ftv-cur\"") && h.contains("Modifier les textes"))
        assertTrue(FtVisuelJs.JS.contains("var FTV_ORDRE = [[6, 'cq', 'CQ'], [1, 'appel', 'Appel'], [2, 'rapport', 'Report'], [3, 'rrapport', 'R+report'], [4, 'rr73', 'RR73'], [5, 'fin73', '73']]"))
        assertTrue(Ft8EmissionJs.CODE.contains("ftvPastillesTx(X)"))
        // One radio group only (the pills'): the typed rows no longer carry radios.
        assertFalse(Ft8EmissionJs.CODE.contains("<input type=\"radio\" name=\"f8tx-n\""))
        // On a computer the page does not scroll as a whole; the phone stacks.
        assertTrue(FtVisuelJs.CSS.contains("@media (max-width:700px) { .ftv-pastilles { grid-template-columns:repeat(3"))
    }

    @Test fun les_icones_du_centre_existent() {
        val js = FtVisuelJs.JS
        val dans = Regex("""data-ico="([a-z0-9]+)"""").findAll(Ft8EmissionJs.HTML + html.substringAfter("id=\"v-ft8\"").take(20000)).map { it.groupValues[1] }.toSet()
        assertTrue(dans.isNotEmpty())
        for (n in dans) assertTrue("pictogramme $n", Regex("""\b$n:\s*'<""").containsMatchIn(js))
        for (n in listOf("cq", "appel", "rapport", "rrapport", "rr73", "fin73", "doublon", "annule", "stop")) assertTrue(n, Regex("""\b$n:\s*'<""").containsMatchIn(js))
    }

    @Test fun le_javascript_se_lit() {
        assumeTrue("node absent", node())
        val d = File.createTempFile("satme-ftv2", "").let { it.delete(); File(it.path).apply { mkdirs() } }
        try {
            val f = File(d, "ftv.js"); f.writeText(FtVisuelJs.PURES + FtVisuelJs.JS)
            val p = ProcessBuilder("node", "--check", f.path).redirectErrorStream(true).start()
            val out = p.inputStream.bufferedReader().readText(); p.waitFor()
            assertEquals(out, 0, p.exitValue())
        } finally { d.deleteRecursively() }
    }
}

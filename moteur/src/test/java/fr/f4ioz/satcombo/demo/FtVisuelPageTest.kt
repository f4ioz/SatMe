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

/** The FT8/FT4 tab made visual: the page carries the pieces, and the pure functions (steps of the contact, framing of the map) run under node. */
class FtVisuelPageTest {
    private val html = PagePc.HTML
    private fun node(): Boolean = try { ProcessBuilder("node", "--version").start().also { it.waitFor() }.exitValue() == 0 } catch (e: Exception) { false }

    @Test fun la_page_porte_la_fenetre_la_bande_et_les_fonctions() {
        for (id in listOf("ftv-ov", "ftv-frise", "ftv-seq", "ftv-per", "ftv-etat", "ftv-cq", "ftv-appel", "ftv-stop", "8-recadre", "ftv-stop-g")) assertTrue(id, html.contains("id=\"$id\""))
        for (f in listOf("function ftvEtapes(", "function ftvCadre(", "function ftvType(", "function ftvOverlay(", "function ftvCadreCarte(", "ftvCarteQso(m, x, moi, vus)", "ftvPicto(e)", "ftvSignal(e.db)"))
            assertTrue(f, html.contains(f))
        // The window is inside the FT8 tab (hidden with it) and its buttons are the existing ones.
        assertTrue(html.indexOf("id=\"ftv-ov\"") > html.indexOf("id=\"v-ft8\""))
        assertTrue(FtVisuelJs.HTML_OVERLAY.contains("f8txArret()") && FtVisuelJs.HTML_SEQ.contains("f8txCq()"))
    }

    @Test fun rien_ne_part_tout_seul() {
        val js = FtVisuelJs.JS + FtVisuelJs.PURES
        assertFalse("pas d'envoi : seuls les boutons existants", js.contains("fetch(") || js.contains("post(") || js.contains("f8txPost("))
        // The only start is the second button of the « déjà contacté sur ce passage » question (the operator's click, FtVisuel2PageTest).
        assertEquals(1, Regex("f8txDemarre\\(").findAll(js).count())
        assertTrue(js.contains("function ftvDblAppelle() { const d = FTV_DBL; ftvDblFerme(); if (d) f8txDemarre(d.q, true); }"))
        // Appeler only calls what the operator's click already called (answer to the best caller, or the typed station).
        assertTrue(FtVisuelJs.JS.contains("f8qSuivant(); return;") && FtVisuelJs.JS.contains("f8txDx(); return;"))
        assertFalse(FtVisuelJs.JS.contains("checked = true"))
    }

    @Test fun les_fonctions_pures() {
        assumeTrue("node absent", node())
        val d = File.createTempFile("satme-ftv", "").let { it.delete(); File(it.path).apply { mkdirs() } }
        try {
            val script = File(d, "essai.js")
            script.writeText(FtVisuelJs.PURES + """
var assert = require('assert');
// ---- the kind of a line
assert.strictEqual(ftvType({ texte: 'CQ QF1ABE IN88' }), 'cq');
assert.strictEqual(ftvType({ texte: 'CQ POTA F4IOZ JN03', cq: true }), 'cq');
assert.strictEqual(ftvType({ texte: 'F4IOZ QF1ABE -12' }), 'rapport');
assert.strictEqual(ftvType({ texte: 'F4IOZ QF1ABE R+03' }), 'rapport');
assert.strictEqual(ftvType({ texte: 'F4IOZ QF1ABE RR73' }), 'rr73');
assert.strictEqual(ftvType({ texte: 'F4IOZ QF1ABE RRR' }), 'rr73');
assert.strictEqual(ftvType({ texte: 'F4IOZ QF1ABE 73' }), 'fin');
assert.strictEqual(ftvType({ texte: 'F4IOZ QF1ABE IN88' }), 'appel');
assert.strictEqual(ftvType({ texte: 'TNX FER QSO' }), 'autre');
assert.strictEqual(ftvType(null), 'autre');
// ---- the signal in bars
assert.deepStrictEqual([0, -8, -15, -22, null].map(ftvBarres), [4, 3, 2, 1, 0]);
// ---- the steps: I call (Tx1 to send)
function et(R) { return R.etapes.map(function (e) { return e.etat; }).join(','); }
function co(R) { return R.etapes.map(function (e) { return e.cote; }).join(','); }
assert.strictEqual(ftvEtapes(null).actif, false);
assert.strictEqual(ftvEtapes({ etape: 'REPOS', partenaire: '' }).actif, false);
var R = ftvEtapes({ etape: 'APPEL', partenaire: 'QF1ABE', initiative: 'moi', sonCarre: 'IN88', qsoDebutMs: 1000, essais: 1 });
assert.strictEqual(R.actif, true); assert.strictEqual(R.attenteCq, false);
assert.strictEqual(et(R), 'cours,avenir,avenir,avenir,avenir,avenir');
assert.strictEqual(co(R), 'moi,lui,moi,lui,moi,');
assert.strictEqual(R.etapes[0].titre, 'Appel envoyé'); assert.strictEqual(R.etapes[1].titre, 'Report reçu'); assert.strictEqual(R.etapes[2].titre, 'R+report envoyé');
assert.strictEqual(R.essais, 1); assert.strictEqual(R.cle, 'QF1ABE|1000'); assert.strictEqual(R.courant, 0); assert.strictEqual(R.faits, 0);
// he answered with a report: I send R+report
R = ftvEtapes({ etape: 'R_RAPPORT', partenaire: 'QF1ABE', initiative: 'moi', rapportRecu: '-08', rapportEnvoye: '-12', qsoDebutMs: 1000 });
assert.strictEqual(et(R), 'fait,fait,cours,avenir,avenir,avenir'); assert.strictEqual(R.etapes[1].detail, '-08'); assert.strictEqual(R.etapes[2].detail, 'R-12'); assert.strictEqual(R.faits, 2);
// RR73 received, my 73 to send
R = ftvEtapes({ etape: 'FIN73', partenaire: 'QF1ABE', initiative: 'moi', rapportRecu: '-08', rapportEnvoye: '-12' });
assert.strictEqual(et(R), 'fait,fait,fait,fait,cours,avenir'); assert.strictEqual(R.termine, false);
// over, to be noted: the log step is under way
R = ftvEtapes({ etape: 'FINI', partenaire: 'QF1ABE', initiative: 'moi', aNoter: { indicatif: 'QF1ABE' } });
assert.strictEqual(et(R), 'fait,fait,fait,fait,fait,cours'); assert.strictEqual(R.termine, false);
// noted: all done
R = ftvEtapes({ etape: 'FINI', partenaire: 'QF1ABE', initiative: 'moi', aNoter: null, dernierNote: 'QF1ABE noté au carnet (FT8)' });
assert.strictEqual(et(R), 'fait,fait,fait,fait,fait,fait'); assert.strictEqual(R.termine, true); assert.strictEqual(R.notee, true);
// over but dismissed without a note: the last step is dashed, not green
R = ftvEtapes({ etape: 'FINI', partenaire: 'QF1ABE', initiative: 'moi', aNoter: null, dernierNote: 'QG4ABC noté au carnet (FT8)' });
assert.strictEqual(R.etapes[5].etat, 'ignore'); assert.strictEqual(R.termine, true); assert.strictEqual(R.notee, false);
// he answered my CQ: sides are the other way round
R = ftvEtapes({ etape: 'RAPPORT', partenaire: 'QG4ABC', initiative: 'lui', sonCarre: 'IO91' });
assert.strictEqual(et(R), 'fait,cours,avenir,avenir,avenir,avenir'); assert.strictEqual(co(R), 'lui,moi,lui,moi,lui,');
assert.strictEqual(R.etapes[0].titre, 'Appel reçu'); assert.strictEqual(R.etapes[1].titre, 'Report envoyé'); assert.strictEqual(R.etapes[3].titre, 'RR73 / RRR envoyé');
// a CQ nobody answered: no contact window yet
R = ftvEtapes({ etape: 'CQ', partenaire: '', initiative: 'lui' });
assert.strictEqual(R.actif, true); assert.strictEqual(R.attenteCq, true);
// ---- the framing
var c = ftvCadre([[48.85, 2.35]], 600, 400, { marge: 40 });
assert.strictEqual(c.z, 5); assert.ok(Math.abs(c.cx - ftvWx(2.35)) < 1e-9);
c = ftvCadre([[48.85, 2.35], [51.5, -0.12]], 600, 400, { marge: 40 });
assert.ok(c.z > 5 && c.z <= 9, String(c.z));
var c2 = ftvCadre([[48.85, 2.35], [40.7, -74.0]], 600, 400, { marge: 40, lonRef: 2.35 });
assert.ok(c2.z < c.z && c2.z >= 1.5);
// the box holds every point inside the margin
[[48.85, 2.35], [40.7, -74.0]].forEach(function (p) {
  var k = 256 * Math.pow(2, c2.z), px = 300 + (ftvWx(p[1]) - c2.cx) * k, py = 200 + (ftvWy(p[0]) - c2.cy) * k;
  assert.ok(px >= 39.5 && px <= 560.5 && py >= 39.5 && py <= 360.5, px + ' ' + py);
});
// across the antimeridian (Fiji 178 E, Samoa 172 W) with the station at 178 E: a small box, not the whole world
var c3 = ftvCadre([[-18, 178], [-13.8, -172]], 600, 400, { marge: 40, lonRef: 178 });
assert.ok(c3.z > 4, String(c3.z));
// limits
assert.strictEqual(ftvCadre([[0, -170], [0, 170]], 600, 400, { marge: 40, lonRef: 0, zmin: 1.5 }).z >= 1.5, true);
assert.strictEqual(ftvCadre([[48.85, 2.35], [48.8501, 2.3501]], 600, 400, { zmax: 7 }).z, 5);
assert.strictEqual(ftvCadre([], 600, 400), null);
// ---- no jump at every slot: a small change leaves the view alone
var cur = { cx: c.cx, cy: c.cy, z: c.z };
assert.strictEqual(ftvDoitRecadrer(cur, { cx: c.cx + 0.0005, cy: c.cy, z: c.z + 0.2 }, 600, 400), false);
assert.strictEqual(ftvDoitRecadrer(cur, { cx: c.cx, cy: c.cy, z: c.z - 0.5 }, 600, 400), true);   // a far station: zoom out at once
assert.strictEqual(ftvDoitRecadrer(cur, { cx: c.cx, cy: c.cy, z: c.z + 1 }, 600, 400), true);     // a lot of room wasted: zoom in
assert.strictEqual(ftvDoitRecadrer(cur, { cx: c.cx + 0.2, cy: c.cy, z: c.z }, 600, 400), true);   // the centre moved a lot
assert.strictEqual(ftvDoitRecadrer(null, c, 600, 400), true);
// the soft step reaches the target
var v = { cx: 0.5, cy: 0.35, z: 2 }, n = 0;
while (!v.fini && n++ < 200) v = ftvPas(v, c, 0.22);
assert.ok(v.fini && n < 100 && v.z === c.z, n + '');
// ---- the recent stations only
var pts = ftvPointsRecents([{ de: 'A', lat: 1, lon: 2, t: 1000000 }, { de: 'A', lat: 1, lon: 2, t: 999000 }, { de: 'B', lat: 3, lon: 4, t: 1000000 - 4 * 60000 }, { de: 'C', lat: null, lon: 0, t: 1000000 }], 1000000 + 1000, 3);
assert.deepStrictEqual(pts, [[1, 2]]);
// ---- distance
assert.ok(Math.abs(ftvKm([48.85, 2.35], [51.5, -0.12]) - 340) < 8);
console.log('ok');
""")
            val p = ProcessBuilder("node", script.path).redirectErrorStream(true).start()
            val out = p.inputStream.bufferedReader().readText(); p.waitFor()
            assertEquals(out, 0, p.exitValue()); assertTrue(out, out.trim().endsWith("ok"))
        } finally { d.deleteRecursively() }
    }

    @Test fun le_javascript_de_la_page_se_lit() {
        assumeTrue("node absent", node())
        val d = File.createTempFile("satme-ftv", "").let { it.delete(); File(it.path).apply { mkdirs() } }
        try {
            val f = File(d, "ftv.js"); f.writeText(FtVisuelJs.PURES + FtVisuelJs.JS)
            val p = ProcessBuilder("node", "--check", f.path).redirectErrorStream(true).start()
            val out = p.inputStream.bufferedReader().readText(); p.waitFor()
            assertEquals(out, 0, p.exitValue())
        } finally { d.deleteRecursively() }
    }
}

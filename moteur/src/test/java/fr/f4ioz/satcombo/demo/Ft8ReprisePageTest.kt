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

/** « Reprendre le QSO »: a contact left before its end is offered again; the click is the double-click on the station's last line, never more. */
class Ft8ReprisePageTest {
    private val html = PagePc.HTML
    private fun node(): Boolean = try { ProcessBuilder("node", "--version").start().also { it.waitFor() }.exitValue() == 0 } catch (e: Exception) { false }

    @Test fun le_bouton_est_dans_l_onglet_contact_et_dans_la_fenetre_qso() {
        val pan = html.indexOf("id=\"f8tx-p-contact\"")
        val fin = html.indexOf("id=\"f8tx-p-msg\"")
        assertTrue(html.indexOf("id=\"f8tx-reprise\"") in pan until fin)
        assertTrue(html.indexOf("id=\"f8tx-reprise\"") < html.indexOf("id=\"f8tx-qso\""))
        assertTrue(FtVisuelJs.HTML_OVERLAY.contains("id=\"ftv-reprise\"") && FtVisuelJs.HTML_OVERLAY.contains("onclick=\"f8txReprend()\""))
        assertTrue(html.contains("id=\"f8tx-reprise-b\" onclick=\"f8txReprend()\""))
        assertTrue(html.contains("onclick=\"f8txRepriseFerme()\""))
    }

    @Test fun le_clic_est_le_double_clic_et_rien_ne_part_tout_seul() {
        val code = Ft8EmissionJs.CODE
        // The click answers the line exactly as the double-click (f8txRepond), no other way to send.
        assertTrue(code.contains("function f8txReprend() { const r = f8txReprise; if (r && r.ligne) f8txRepond(r.ligne); }"))
        // f8txReprend is called only from the two buttons' onclick, never from the code.
        assertEquals(1, Regex("f8txReprend\\(").findAll(code).count())
        val rend = code.substringAfter("function f8txRepriseRend(X) {").substringBefore("\nfunction f8txReprend()")
        assertFalse(rend.contains("f8txRepond") || rend.contains("f8txPost") || rend.contains("f8txDemarre") || rend.contains("fetch("))
        val pure = FtVisuelJs.PURES.substringAfter("function ftvReprise(").substringBefore("\n// Great-circle")
        assertFalse(pure.contains("f8tx") || pure.contains("fetch("))
    }

    @Test fun la_reprise_d_apres_un_cas_reel() {
        assumeTrue("node absent", node())
        val d = File.createTempFile("satme-reprise", "").let { it.delete(); File(it.path).apply { mkdirs() } }
        try {
            val script = File(d, "essai.js")
            script.writeText(FtVisuelJs.PURES + """
var assert = require('assert');
// RS-44, FT4, 8 Dec 2026: UA9APA sends me his report, I answer R-16, then a CQ by mistake.
var t0 = 1796753700000, D = 7500;
var lui = { t: t0, texte: 'F4IOZ UA9APA -16', de: 'UA9APA', a: 'F4IOZ', moi: true, db: -8, hz: 900 };
var autres = [{ t: t0 - D, texte: 'CQ SV1IW KM18', de: 'SV1IW', a: '', moi: false, cq: true }, { t: t0 + 4 * D, texte: 'F4IOZ R5AO KN96', de: 'R5AO', a: 'F4IOZ', moi: true }];
var envois = [{ tranche: t0 + D, texte: 'UA9APA F4IOZ R-16', partenaire: 'UA9APA' }, { tranche: t0 + 3 * D, texte: 'UA9APA F4IOZ R-16', partenaire: 'UA9APA' }];
var cq = { moi: 'F4IOZ', partenaire: '', etape: 'CQ', arme: true, emet: false, dureeMs: D, envoisRecents: envois.concat([{ tranche: t0 + 5 * D, texte: 'CQ F4IOZ JN18', partenaire: '' }]) };
var r = ftvReprise([lui].concat(autres), cq, t0 + 6 * D, {});
assert.ok(r, 'a CQ after his report: offered');
assert.strictEqual(r.de, 'UA9APA'); assert.strictEqual(r.ligne, lui); assert.strictEqual(r.type, 'rapport');
// A grid call to me is not a contact under way (the « on m'appelle » list has it).
assert.strictEqual(ftvReprise(autres, cq, t0 + 6 * D, {}), null);
// RR73 sent to him after his line: the contact is over.
var fini = Object.assign({}, cq, { envoisRecents: envois.concat([{ tranche: t0 + 4 * D, texte: 'UA9APA F4IOZ RR73', partenaire: 'UA9APA' }]) });
assert.strictEqual(ftvReprise([lui], fini, t0 + 6 * D, {}), null);
// His RR73 to me: offered (my 73 is still due) — and his 73: over.
var rr = Object.assign({}, lui, { t: t0 + 2 * D, texte: 'F4IOZ UA9APA RR73' });
assert.strictEqual(ftvReprise([lui, rr], cq, t0 + 6 * D, {}).type, 'rr73');
assert.strictEqual(ftvReprise([lui, Object.assign({}, lui, { t: t0 + 2 * D, texte: 'F4IOZ UA9APA 73' })], cq, t0 + 6 * D, {}), null);
// Still my partner and armed (or sending, or the automation running): not interrupted.
var avec = { moi: 'F4IOZ', partenaire: 'UA9APA', etape: 'R_RAPPORT', arme: true, dureeMs: D, envoisRecents: envois };
assert.strictEqual(ftvReprise([lui], avec, t0 + 4 * D, {}), null);
assert.strictEqual(ftvReprise([lui], Object.assign({}, avec, { arme: false, auto: { marche: true, pause: false } }), t0 + 20 * D, {}), null);
// My partner, nothing sent any more: offered once 4 slots passed after my last message to him.
var inerte = Object.assign({}, avec, { arme: false });
assert.strictEqual(ftvReprise([lui], inerte, t0 + 5 * D, {}), null);
assert.ok(ftvReprise([lui], inerte, t0 + 8 * D, {}));
assert.strictEqual(ftvReprise([lui], Object.assign({}, inerte, { etape: 'FINI' }), t0 + 8 * D, {}), null);
// Closed by the operator: not offered again for that line; a newer line from him comes back.
var ferme = {}; ferme[r.cle] = true;
assert.strictEqual(ftvReprise([lui], cq, t0 + 6 * D, ferme), null);
var encore = Object.assign({}, lui, { t: t0 + 5 * D, texte: 'F4IOZ UA9APA -12' });
assert.strictEqual(ftvReprise([lui, encore], cq, t0 + 6 * D, ferme).ligne, encore);
// Too old (15 min), an empty list (a new satellite), my own line: nothing.
assert.strictEqual(ftvReprise([lui], cq, t0 + 16 * 60000, {}), null);
assert.strictEqual(ftvReprise([], cq, t0, {}), null);
assert.strictEqual(ftvReprise([Object.assign({}, lui, { de: 'F4IOZ' })], cq, t0 + 6 * D, {}), null);
console.log('ok');
""")
            val p = ProcessBuilder("node", script.path).redirectErrorStream(true).start()
            val out = p.inputStream.bufferedReader().readText(); p.waitFor()
            assertEquals(out, 0, p.exitValue())
            assertTrue(out, out.contains("ok"))
        } finally { d.deleteRecursively() }
    }
}

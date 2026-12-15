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

/** QO-100 tab: the floating « Phonie → texte » window — in the page, kept inside the screen (pure JS tested under node). */
class PhonieFlottanteTest {
    private val html = PagePc.HTML
    private val js = PhonieFlottanteJs.CODE
    private fun node(): Boolean = try { ProcessBuilder("node", "--version").start().also { it.waitFor() }.exitValue() == 0 } catch (e: Exception) { false }

    @Test fun dans_la_page() {
        listOf("phf", "phf-barre", "phf-fil", "phf-msg", "phf-reduit", "tq-phf-b", "o-pano-bulle", "tq-tout").forEach { assertTrue(it, html.contains("id=\"$it\"")) }
        assertTrue(html.contains("function phfBorne(") && html.contains(".phf-barre {"))
        assertTrue("une seule table des drapeaux", Regex("PH_DRAPEAU = \\{").findAll(html).count() == 1)
        assertTrue("localStorage protégé", js.contains("try { localStorage.setItem(PHF_CLE"))
        assertFalse("pas de modèle Kotlin", js.contains("$" + "{"))
        assertFalse("rien n'est émis", js.contains("ptt") || js.contains("api/emission"))
    }

    @Test fun position_et_bornage() {
        assumeTrue("node absent", node())
        val d = File.createTempFile("satme-phf", "").let { it.delete(); File(it.path).apply { mkdirs() } }
        try {
            val pur = js.substringBefore("(function () {\n  var pal = g('phf-pal')")
            val script = File(d, "essai.js")
            script.writeText("var window = { innerWidth: 1400, innerHeight: 900 }; function g() { return null; }\n" + pur + """
var assert = require('assert');
// Inside: unchanged.
assert.deepStrictEqual(phfBorne({ x: 100, y: 200, w: 400, h: 250 }, 1400, 900), { x: 100, y: 200, w: 400, h: 250, reduite: false, fermee: false });
// Dragged out to the right and below: brought back whole.
var p = phfBorne({ x: 1300, y: 850, w: 400, h: 250 }, 1400, 900);
assert.strictEqual(p.x, 1400 - 400 - 4); assert.strictEqual(p.y, 900 - 250 - 4);
// Out to the left and above.
p = phfBorne({ x: -300, y: -50, w: 400, h: 250 }, 1400, 900);
assert.strictEqual(p.x, 4); assert.strictEqual(p.y, 4);
// The browser shrinks to a phone: never wider or taller than the screen.
p = phfBorne({ x: 900, y: 600, w: 400, h: 250 }, 360, 640);
assert.ok(p.x >= 4 && p.x + p.w <= 356, JSON.stringify(p)); assert.ok(p.y >= 4 && p.y + p.h <= 636, JSON.stringify(p));
p = phfBorne({ x: 0, y: 0, w: 900, h: 900 }, 360, 300);
assert.strictEqual(p.w, 352); assert.strictEqual(p.h, 292);
// Too small: the minimum.
p = phfBorne({ x: 10, y: 10, w: 20, h: 10 }, 1400, 900);
assert.strictEqual(p.w, PHF_MIN_L); assert.strictEqual(p.h, PHF_MIN_H);
// Reduced: only its bar has to stay in, it may sit at the very bottom.
p = phfBorne({ x: 10, y: 890, w: 400, h: 250, reduite: true }, 1400, 900);
assert.strictEqual(p.y, 900 - PHF_BARRE - 4); assert.strictEqual(p.h, 250); assert.ok(p.reduite);
// What localStorage kept: broken, missing, absurd — always a place on the screen.
assert.deepStrictEqual(phfLit(null, 1400, 900), phfDefaut(1400, 900));
assert.deepStrictEqual(phfLit('{pas du json', 1400, 900), phfDefaut(1400, 900));
assert.deepStrictEqual(phfLit('{"x":"a","y":3}', 1400, 900), phfDefaut(1400, 900));
p = phfLit('{"x":5000,"y":5000,"w":500,"h":300,"fermee":true}', 1400, 900);
assert.strictEqual(p.x, 1400 - 500 - 4); assert.strictEqual(p.y, 900 - 300 - 4); assert.ok(p.fermee);
var dp = phfDefaut(1400, 900); assert.ok(dp.x + dp.w <= 1400 && dp.y + dp.h <= 900);
// The language's flag: its country when sure, none (« ? ») when not.
assert.deepStrictEqual(phfDrapeau('fr', 0.95), { code: 'FR', sur: true, langue: 'fr' });
assert.deepStrictEqual(phfDrapeau('en', 0.3), { code: '', sur: false, langue: 'en' });
assert.deepStrictEqual(phfDrapeau('~de', 0.9), { code: 'DE', sur: true, langue: 'de' });
assert.strictEqual(phfDrapeau('xx', 0.99).sur, false);
assert.strictEqual(phfDrapeau('', 1).sur, false);
// The overs of the frequency listened to (those without a frequency kept), the last ones.
var b = [{ id: 1, freq: 10489700000 }, { id: 2, freq: 10489750000 }, { id: 3, freq: null }, { id: 4, freq: 10489702000 }];
assert.deepStrictEqual(phfLignes(b, 10489700000, 10).map(function (x) { return x.id; }), [1, 3, 4]);
assert.deepStrictEqual(phfLignes(b, 10489700000, 2).map(function (x) { return x.id; }), [3, 4]);
assert.strictEqual(phfLignes(b, 0, 10).length, 4);
console.log('ok');
""")
            val pr = ProcessBuilder("node", script.path).redirectErrorStream(true).start()
            val sortie = pr.inputStream.bufferedReader().readText()
            assertEquals(sortie, 0, pr.waitFor())
            assertTrue(sortie, sortie.trim().endsWith("ok"))
        } finally { d.deleteRecursively() }
    }

    /** The look (transparency, size, colour) and the warning when another frequency than the one listened to is transcribed. */
    @Test fun reglages_et_avertissement_de_frequence() {
        assumeTrue("node absent", node())
        assertTrue(html.contains("id=\"phf-reg\"") && html.contains("id=\"phf-regb\"") && html.contains("id=\"phf-suit\"") && html.contains("id=\"phf-r-direct\""))
        assertTrue("localStorage protégé", js.contains("try { localStorage.setItem(PHF_REG_CLE"))
        assertTrue("réception seule : la route regle", js.contains("regle?id="))
        val d = File.createTempFile("satme-phfr", "").let { it.delete(); File(it.path).apply { mkdirs() } }
        try {
            val pur = js.substringBefore("(function () {\n  var b = g('phf-barre')").substringBefore("var PHF = null")
            val script = File(d, "essai.js")
            val debut = js.indexOf("var PHF_REG_CLE")
            val morceau = js.substring(debut, js.indexOf("var PHF = null"))
            script.writeText("function g() { return null; }\n" + morceau + """
var assert = require('assert');
// Bounds: transparency 0..80, size 12..40, anything else brought back.
assert.deepStrictEqual(phfRegBorne({ fond: 95, taille: 5, coul: 'rouge' }), { fond: 80, taille: 12, coul: 'auto' });
assert.deepStrictEqual(phfRegBorne({ fond: -3, taille: 99, coul: '#ffd166' }), { fond: 0, taille: 40, coul: '#FFD166' });
assert.deepStrictEqual(phfRegBorne(null), { fond: 0, taille: 14, coul: 'auto' });
assert.deepStrictEqual(phfRegBorne({ fond: 'abc', taille: NaN }), { fond: 0, taille: 14, coul: 'auto' });
assert.deepStrictEqual(phfRegBorne({ fond: 40.4, taille: 22.6 }), { fond: 40, taille: 23, coul: 'auto' });
// What was kept, even broken.
assert.deepStrictEqual(phfRegLit('{pas du json'), { fond: 0, taille: 14, coul: 'auto' });
assert.deepStrictEqual(phfRegLit('{"fond":50,"taille":30,"coul":"#6EC6FF"}'), { fond: 50, taille: 30, coul: '#6EC6FF' });
// Applied: opaque = nothing to add; transparent = translucent and a shadow; auto = the theme's colour.
var s = phfRegStyle({ fond: 0, taille: 14, coul: 'auto' });
assert.deepStrictEqual(s, { op: '100%', fs: '14px', couleur: '', ombre: '' });
s = phfRegStyle({ fond: 60, taille: 28, coul: '#FFD166' });
assert.strictEqual(s.op, '40%'); assert.strictEqual(s.fs, '28px'); assert.strictEqual(s.couleur, '#FFD166'); assert.ok(s.ombre.length > 0);
// Every colour of the palette is accepted as such.
PHF_COULEURS.forEach(function (c) { assert.strictEqual(phfRegBorne({ coul: c }).coul, c); });
// The frequency.
assert.strictEqual(phfMHz(10489733000), '10 489,733');
var e = phfEcart(10489733000, 10489809000);
assert.strictEqual(e.alerte, true); assert.strictEqual(e.texte, '⚠ transcrit 10 489,733, tu écoutes 10 489,809');
e = phfEcart(10489733000, 10489735000); assert.strictEqual(e.alerte, false); assert.strictEqual(e.texte, '10 489,733 MHz');
e = phfEcart(10489733000, 10489736000); assert.strictEqual(e.alerte, false);
e = phfEcart(10489733000, 10489736001); assert.strictEqual(e.alerte, true);
e = phfEcart(0, 10489809000); assert.strictEqual(e.alerte, false); assert.strictEqual(e.canal, false); assert.strictEqual(e.texte, '10 489,809 MHz');
e = phfEcart(0, 0); assert.strictEqual(e.texte, '');
console.log('ok');
""")
            val pr = ProcessBuilder("node", script.path).redirectErrorStream(true).start()
            val sortie = pr.inputStream.bufferedReader().readText()
            assertEquals(sortie, 0, pr.waitFor())
            assertTrue(sortie, sortie.trim().endsWith("ok"))
        } finally { d.deleteRecursively() }
    }

    /** Newest line on top (asked 07/12), the reader's scroll kept when he reads older lines. */
    @org.junit.Test fun le_plus_recent_en_haut() {
        val js = PhonieFlottanteJs.CODE
        org.junit.Assert.assertTrue(js.contains("l.slice().reverse().map(phfLigne)"))
        org.junit.Assert.assertTrue(js.contains("if (haut) f.scrollTop = 0;"))
    }
}

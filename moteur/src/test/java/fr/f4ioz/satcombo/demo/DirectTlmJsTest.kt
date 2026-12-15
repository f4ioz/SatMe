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
import java.util.concurrent.TimeUnit

/** Telemetry › Direct: in the page (first sub-tab, Facile too), French and English, no Kotlin template in the script. */
class DirectTlmJsTest {

    @Test
    fun le_panneau_est_dans_la_page() {
        val h = PagePc.HTML
        assertTrue(h.contains("id=\"tl-p-direct\""))
        assertTrue("premier sous-onglet", h.indexOf("data-p=\"tl-p-direct\"") < h.indexOf("data-p=\"tl-p-paq\""))
        assertTrue(h.contains("function tdTic("))
        assertTrue(h.contains("fetch('api/telemesure/direct')"))
        assertTrue(h.contains("id=\"fd-t-live\""))
        assertTrue(FacileDecodeurPc.ADRESSES.contains("api/telemesure/direct"))
        assertFalse(Regex("\\$[{A-Za-z]").containsMatchIn(DirectTlmJs.JS))
        assertFalse(DirectTlmJs.JS.contains("`"))
        // Only while the tab is open and the browser tab visible; a slow rhythm outside a pass.
        assertTrue(DirectTlmJs.JS.contains("document.hidden || g('v-tlm').hidden"))
        assertTrue(DirectTlmJs.JS.contains("tdTours++ % 5"))
        // Scrolls inside its frames: the grid fills the height.
        assertTrue(DirectTlmJs.CSS.contains("height:100%") && DirectTlmJs.CSS.contains("overflow:auto"))
    }

    @Test
    fun francais_et_anglais_ont_les_memes_cles() {
        val node = node()
        assumeTrue("node absent", node != null)
        val d = File(System.getProperty("java.io.tmpdir"), "satme-tdr-" + System.nanoTime()).apply { mkdirs() }
        try {
            val pur = DirectTlmJs.JS.substringBefore("let TD = null")
            File(d, "p.js").writeText("const esc = x => String(x==null?'':x), hm = ms => 'HH', g = () => null; var localStorage = { getItem: () => (global.L || '') }; var navigator = { language: 'fr-FR' };\n" +
                pur + "\nmodule.exports = { TDT, td, tdSec, tdCourbe, tdLigne, tdSigne };\n")
            File(d, "t.js").writeText("""
const m = require(process.argv[2]); const assert = require('assert');
const fr = Object.keys(m.TDT.fr).sort(), en = Object.keys(m.TDT.en).sort();
assert.deepStrictEqual(fr, en);
assert.strictEqual(m.tdSec(5), '5 s'); assert.strictEqual(m.tdSec(185), '3 min 05 s'); assert.strictEqual(m.tdSigne(350), '+350'); assert.strictEqual(m.tdSigne(-20), '-20');
assert.strictEqual(m.td('e.silence', '12 s'), 'Silence depuis 12 s');
global.L = 'en'; assert.strictEqual(m.td('e.silence', '12 s'), 'Silent for 12 s'); assert.strictEqual(m.td('inconnu'), 'inconnu');
assert.ok(m.tdLigne({ t: 1, k: 'calage', a: '40', b: '120', c: '' }).includes('Auto tuning +40 Hz (total +120 Hz)'));
global.L = 'fr';
assert.ok(m.tdLigne({ t: 1, k: 'voix', a: 'HADES', b: '4.04', c: '10' }).includes('Message vocal CODEC2 reçu (4 s, 10 paquets)'));
assert.ok(m.tdLigne({ t: 1, k: 'image', a: '144', b: '', c: '' }).includes('Image n° 144 complète'));
// Curves: a gap splits the line; empty gives an empty box.
assert.strictEqual((m.tdCourbe([1, 2, null, 3, 4], false).match(/<polyline/g) || []).length, 2);
assert.ok(!m.tdCourbe([null, null], true).includes('polyline'));
console.log('ok');
""")
            val p = ProcessBuilder(node, File(d, "t.js").path, File(d, "p.js").path).redirectErrorStream(true).start()
            val sortie = p.inputStream.bufferedReader().readText()
            assertTrue(p.waitFor(60, TimeUnit.SECONDS))
            assertEquals(sortie, 0, p.exitValue())
        } finally { d.deleteRecursively() }
    }

    private fun node(): String? = listOf("node", "nodejs").firstOrNull {
        runCatching { ProcessBuilder(it, "--version").redirectErrorStream(true).start().also { p -> p.inputStream.readBytes(); p.waitFor() }.exitValue() == 0 }.getOrDefault(false)
    }
}

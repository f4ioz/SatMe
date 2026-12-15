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

/** The half-empty tabs ([OngletsCreuxPagePc]): what they offer is in the page, and the passes read off a timeline row are right. */
class OngletsCreuxPageTest {

    @Test
    fun les_blocs_sont_dans_la_page() {
        val h = PagePc.HTML
        // Timeline: four visible spans, the select kept as the one value, the summary and the pointer's read-out.
        assertTrue(h.contains("id=\"f-durees\"") && h.contains("onclick=\"cxDuree(48)\""))
        assertTrue(Regex("<select id=\"f-h\" hidden").containsMatchIn(h))
        assertTrue(h.contains("id=\"f-resume\"") && h.contains("id=\"f-bulle\"") && h.contains("id=\"f-zone\""))
        assertTrue(h.contains("ligneH = cxFriseLigne(n, haut)") && h.contains("cxFriseDessinee({"))
        // Empty states with something to do, static (never inside a body rebuilt each second).
        for (id in listOf("av-vide", "ai-vide", "m-vide")) assertTrue(id, h.contains("class=\"cx-vide\" id=\"$id\" hidden"))
        assertFalse(Regex("id=\"a[vi]-liste\">[^<]*<div class=\"cx-vide\"").containsMatchIn(h))
        assertTrue(h.contains("cxAvions(j);") && h.contains("cxNavires(j);") && h.contains("cxMeteor(m);"))
        // Telemetry: a decoder off leads to the sub-tabs that start one. The rig: the meters ride with the group shown.
        assertTrue(h.contains("id=\"td-coupe\"") && h.contains("function tdVers("))
        assertTrue(h.contains("id=\"fp-mes\"") && h.contains("',mesures'"))
        assertFalse(Regex("\\$[{A-Za-z]").containsMatchIn(OngletsCreuxPagePc.SCRIPT))
        assertFalse(OngletsCreuxPagePc.SCRIPT.contains("`"))
    }

    /** Nothing here asks the server to transmit: the only requests are the reception's own. */
    @Test
    fun rien_n_emet() {
        val s = OngletsCreuxPagePc.SCRIPT
        assertFalse(Regex("ptt|emission|emet|/tx", RegexOption.IGNORE_CASE).containsMatchIn(s))
        assertFalse(s.contains("post(") || s.contains("fetch("))
    }

    @Test
    fun les_passages_d_une_ligne() {
        val node = listOf("node", "nodejs").firstOrNull {
            runCatching { ProcessBuilder(it, "--version").redirectErrorStream(true).start().also { p -> p.inputStream.readBytes(); p.waitFor() }.exitValue() == 0 }.getOrDefault(false)
        }
        assumeTrue("node absent", node != null)
        val d = File(System.getProperty("java.io.tmpdir"), "satme-creux-" + System.nanoTime()).apply { mkdirs() }
        try {
            val pur = "function cxPassages" + OngletsCreuxPagePc.SCRIPT.substringAfter("function cxPassages").substringBefore("let cxGeo")
            File(d, "p.js").writeText(pur + "\nmodule.exports = { cxPassages };\n")
            File(d, "t.js").writeText("""
const m = require(process.argv[2]); const assert = require('assert');
// Two passes, the second cut by the end of the span; below the horizon is 0 or negative.
const p = m.cxPassages([{ nom: 'A', catnum: 7, el: [0, 0, 5, 30, 12, 0, -3, 0, 8, 20] }]);
assert.strictEqual(p.length, 2);
assert.deepStrictEqual([p[0].k0, p[0].k1, p[0].kTop, p[0].top, p[0].fixe], [2, 5, 3, 30, false]);
assert.deepStrictEqual([p[1].k0, p[1].k1, p[1].kTop, p[1].top, p[1].fixe, p[1].catnum], [8, 10, 9, 20, false, 7]);
// A geostationary satellite is up the whole span: not a pass to count. A pass under way at the start is one.
assert.strictEqual(m.cxPassages([{ nom: 'G', catnum: 1, el: [33, 33, 33] }])[0].fixe, true);
assert.strictEqual(m.cxPassages([{ nom: 'B', catnum: 2, el: [9, 4, 0, 0] }])[0].fixe, false);
assert.strictEqual(m.cxPassages([{ nom: 'C', catnum: 3, el: [0, 0, 0] }, { nom: 'D', catnum: 4, el: [] }]).length, 0);
console.log('ok');
""")
            val p = ProcessBuilder(node, File(d, "t.js").path, File(d, "p.js").path).redirectErrorStream(true).start()
            val sortie = p.inputStream.bufferedReader().readText()
            assertTrue(p.waitFor(60, TimeUnit.SECONDS))
            assertEquals(sortie, 0, p.exitValue())
        } finally { d.deleteRecursively() }
    }
}

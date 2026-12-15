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
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * « AUTO EN PAUSE » (14/12, DF0FHK): the box ticked while the automation was paused said nothing. The pause is now said in large next to
 * the box (the command bar and the Auto tab) with « Reprendre l'auto »; Échap is a stop only while something is on the air or armed.
 */
class Ft8PauseAutoPageTest {
    private val js = Ft8EmissionJs.CODE

    @Test fun la_pause_est_dite_pres_des_deux_cases_avec_reprendre() {
        for ((html, id) in listOf(Ft8EmissionJs.BARRE to "f8cb", Ft8EmissionJs.HTML to "f8tx")) {
            val caseI = html.indexOf("onchange=\"f8txAuto(this.checked)\"")
            val pause = html.indexOf("id=\"$id-pause\"")
            assertTrue(id, caseI >= 0 && pause > caseI)
            val bloc = html.substring(pause, html.indexOf("</button>", pause))
            assertTrue(bloc, bloc.contains("AUTO EN PAUSE") && bloc.contains("onclick=\"f8txAutoReprend()\"") && bloc.contains("Reprendre l'auto"))
        }
        // « Reprendre l'auto » is the box ticked again (this PC's page only, the server says so), nothing else.
        assertTrue(js.contains("function f8txAutoReprend() { f8txPost('auto=1')"))
    }

    private fun node(): String? = listOf("/usr/bin/node", "/usr/local/bin/node").firstOrNull { File(it).canExecute() }

    private fun fonction(nom: String): String {
        val i = js.indexOf("function $nom(")
        val j = js.indexOf("\n}\n", i)
        return js.substring(i, j + 2)
    }

    @Test fun echap_et_texte_de_pause_dans_node() {
        val n = node()
        assumeTrue("node absent", n != null)
        val f = File.createTempFile("ft8pause", ".js")
        try {
            f.writeText("""
const assert = require('assert');
let dialogue = null;
const document = { querySelector: s => s === 'dialog[open]' ? dialogue : null };
${fonction("f8txEchapArrete")}
${fonction("f8txPauseTexte")}
const echap = { key: 'Escape', defaultPrevented: false };
// The box ticked, nothing armed: Échap (closing a menu, a popup) is no stop. That paused the automation silently on 14/12.
assert.strictEqual(f8txEchapArrete(echap, { auto: { marche: true } }), false);
// A message armed or on the air: Échap is STOP.
assert.strictEqual(f8txEchapArrete(echap, { arme: true, auto: { marche: true } }), true);
assert.strictEqual(f8txEchapArrete(echap, { emet: true }), true);
// A window open: its Échap closes it, nothing more (but the level setting and the test, which run inside the sound window, stop).
dialogue = {};
assert.strictEqual(f8txEchapArrete(echap, { arme: true }), false);
assert.strictEqual(f8txEchapArrete(echap, { reglageNiveau: { actif: true } }), true);
dialogue = null;
assert.strictEqual(f8txEchapArrete({ key: 'Escape', defaultPrevented: true }, { arme: true }), false);
assert.strictEqual(f8txEchapArrete({ key: 'Enter' }, { arme: true }), false);
// The pause's line: why and since when; nothing when running or unticked.
assert.strictEqual(f8txPauseTexte({ auto: { marche: true, pause: false } }), '');
assert.strictEqual(f8txPauseTexte({ auto: { marche: false, pause: true } }), '');
assert.strictEqual(f8txPauseTexte({ auto: { marche: true, pause: true, pauseRaison: 'arrêt demandé', pauseMs: 1797275500000 } }),
  'arrêt demandé · depuis 19:11:40 UTC — rien ne part tout seul');
""")
            val p = ProcessBuilder(n, f.path).redirectErrorStream(true).start()
            val sortie = p.inputStream.bufferedReader().readText()
            assertTrue("node trop long", p.waitFor(60, TimeUnit.SECONDS))
            assertEquals(sortie, 0, p.exitValue())
        } finally { f.delete() }
    }
}

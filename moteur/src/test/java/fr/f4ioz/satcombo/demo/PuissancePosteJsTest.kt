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

/** The rig's power on the page (PuissancePosteJs): nothing shown for a rig that cannot say it, the message and the button when over the limit. */
class PuissancePosteJsTest {

    private fun node(): String? = listOf("/usr/bin/node", "/usr/local/bin/node").firstOrNull { File(it).canExecute() }
        ?: runCatching { ProcessBuilder("which", "node").start().inputStream.bufferedReader().readText().trim() }.getOrNull()?.takeIf { it.isNotEmpty() }

    private fun lance(code: String) {
        val n = node()
        assumeTrue("node absent", n != null)
        val f = File.createTempFile("puissance", ".js")
        try {
            f.writeText(code)
            val p = ProcessBuilder(n, f.path).redirectErrorStream(true).start()
            val sortie = p.inputStream.bufferedReader().readText()
            assertTrue("node trop long", p.waitFor(60, TimeUnit.SECONDS))
            assertEquals(sortie, 0, p.exitValue())
        } finally { f.delete() }
    }

    @Test fun `rien n'est affiche pour un poste qui ne dit pas sa puissance, et les cas affiches`() {
        lance(PuissancePosteJs.CODE + BandeauEtatJs.CODE + """
            const assert = require('assert');
            assert.strictEqual(pwCourt(null), null);
            assert.strictEqual(pwCourt({ etat: 'libre', lisible: false }), null);
            assert.strictEqual(pwHtml({ etat: 'libre', lisible: false }, true), '');
            // Read, no limit: shown (about, for an Icom).
            let c = pwCourt({ etat: 'libre', texte: 'environ 50 W', pct: 50, brut: '128/255' });
            assert.strictEqual(c.texte, 'P environ 50 W'); assert.strictEqual(c.cls, '');
            // Over the limit: the message and the button that brings the rig back.
            const d = { etat: 'depasse', texte: 'environ 100 W', pct: 100, limite: 50, maxW: 100, message: 'émission bloquée : puissance du poste environ 100 W > max 50 W' };
            assert.strictEqual(pwCourt(d).cls, 'pw-depasse');
            const h = pwHtml(d, true);
            assert.ok(h.indexOf('Ramener le poste à 50 W') > 0); assert.ok(h.indexOf('émission bloquée') > 0); assert.ok(h.indexOf('<s style="left:50%">') > 0);
            // Unverifiable: a warning, no number invented.
            const u = { etat: 'inverifiable', limite: 20, message: 'puissance non vérifiable (max 20 W) : ce poste ne dit pas sa puissance' };
            assert.strictEqual(pwCourt(u).texte, 'P ?'); assert.strictEqual(pwHtml(u, true).indexOf('pw-v'), -1);
            assert.strictEqual(pwW(0.5), '0,5 W'); assert.strictEqual(pwW(50), '50 W');
            // The strip reads it from the state's cat.puissance.
            assert.deepStrictEqual(beDonnees({ cat: { connecte: true, puissance: d } }, 0, null).puissance, d);
            assert.strictEqual(beDonnees({ cat: { connecte: false, puissance: d } }, 0, null).puissance, null);
        """)
    }

    @Test fun `le code passe node --check et reste sans dollar`() {
        val code = PuissancePosteJs.CODE + PuissancePosteJs.PAGE
        assertFalse(code.contains("$"))
        val n = node(); assumeTrue("node absent", n != null)
        val f = File.createTempFile("puissance", ".js")
        try {
            f.writeText(code)
            val p = ProcessBuilder(n, "--check", f.path).redirectErrorStream(true).start()
            val sortie = p.inputStream.bufferedReader().readText()
            assertEquals(sortie, 0, p.waitFor())
        } finally { f.delete() }
        assertTrue(PagePc.HTML.contains("id=\"pw-carte\"")); assertTrue(PagePc.HTML.contains("pwRend();"))
    }
}

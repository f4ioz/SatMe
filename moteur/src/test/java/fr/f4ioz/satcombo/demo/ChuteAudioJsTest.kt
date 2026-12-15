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

/** The shared audio waterfall (ChuteAudioJs): the pure functions run by node, and the guarantee that a click never does more than put a mark. */
class ChuteAudioJsTest {

    private fun node(): String? = listOf("/usr/bin/node", "/usr/local/bin/node").firstOrNull { File(it).canExecute() }
        ?: runCatching { ProcessBuilder("which", "node").start().inputStream.bufferedReader().readText().trim() }.getOrNull()?.takeIf { it.isNotEmpty() }

    private fun lance(code: String, check: Boolean = false) {
        val n = node()
        assumeTrue("node absent", n != null)
        val f = File.createTempFile("chute", ".js")
        try {
            f.writeText(code)
            val p = ProcessBuilder(listOfNotNull(n, if (check) "--check" else null, f.path)).redirectErrorStream(true).start()
            val sortie = p.inputStream.bufferedReader().readText()
            assertTrue("node trop long", p.waitFor(60, TimeUnit.SECONDS))
            assertEquals(sortie, 0, p.exitValue())
        } finally { f.delete() }
    }

    private fun essai(js: String) = lance(ChuteAudioJs.CODE + "\nconst assert = require('assert');\n" + js)

    @Test fun `le code passe node --check, et il est dans la page, aux bons endroits`() {
        lance(ChuteAudioJs.CODE + ChuteAudioJs.PAGE, check = true)
        val h = PagePc.HTML
        assertTrue(h.contains("function caMonte(el, o)"))
        for (m in listOf("sstv", "aprs", "tlm", "cw", "son")) assertTrue("créneau $m", h.contains("class=\"ca-slot\" data-ca-mode=\"$m\""))
        assertTrue(FacileDecodeurPc.HTML.contains("id=\"fd-chute\""))
        assertTrue(h.contains("caAuto(document, { texte: APT, source: caSource"))
        assertTrue(h.contains(".ca-zone {"))
    }

    @Test fun `un clic pose un repere et rien d autre, jamais d accord ni d emission`() {
        val p = ChuteAudioJs.PAGE
        // The only network call is the GET of the rows; no POST, no tuning, no transmit address.
        assertEquals(1, Regex("fetch\\(").findAll(p).count())
        assertFalse(p.contains("POST")); assertFalse(p.contains("post("))
        for (mot in listOf("api/cat", "accord", "api/poste", "emission", "ptt", "api/rotor", "api/ft8", "method")) assertFalse("« $mot » dans la chute", p.contains(mot, ignoreCase = true))
        // The click handler only calls marque().
        val clic = p.substring(p.indexOf("zone.addEventListener('click'"), p.indexOf("zone.addEventListener('dblclick'"))
        assertTrue(clic.contains("inst.marque("))
        assertFalse(clic.contains("fetch"))
    }

    @Test fun `la chute faite dans la page retrouve la frequence d un son`() {
        essai("""
            const a = caAnalyse();
            const rate = 48000, pcm = new Float32Array(rate * 2);
            for (let i = 0; i < pcm.length; i++) pcm[i] = 0.5 * Math.sin(2 * Math.PI * 1200 * i / rate);
            let rows = []; for (let o = 0; o < pcm.length; o += 960) rows = rows.concat(a.pousse(pcm.subarray(o, o + 960), rate));
            assert.ok(rows.length >= 18 && rows.length <= 21, 'lignes ' + rows.length);
            const r = rows[rows.length - 1];
            let pic = 0; for (let i = 1; i < r.length; i++) if (r[i] > r[pic]) pic = i;
            assert.ok(Math.abs(pic * a.pas() - 1200) < a.pas() * 1.5, 'pic ' + pic * a.pas());
            assert.ok(r[pic] > 230);
            assert.ok(Math.abs(r.length * a.pas() - 4000) < 40);
        """)
    }

    @Test fun `les reperes de chaque mode, l axe, l echelle`() {
        essai("""
            const hz = (m, o) => caRepere(m, o).map(x => x.hz + (x.hz2 ? '-' + x.hz2 : '')).join(',');
            assert.strictEqual(hz('aprs'), '1200,2200');
            assert.strictEqual(hz('sstv'), '1100-2300,1200,1500,2300');
            assert.strictEqual(hz('ft8'), '200-3000');
            assert.strictEqual(hz('ft4'), '200-3000');
            assert.strictEqual(hz('cw', { ton: 650 }), '550-750,650');
            assert.strictEqual(caRepere('son').length, 0);
            assert.deepStrictEqual(caTicks(0, 3000, 6).map(t => t.hz), [0, 500, 1000, 1500, 2000, 2500, 3000]);
            assert.strictEqual(caTicks(0, 3000, 6)[2].texte, '1k');
            assert.strictEqual(caX(1500, 0, 3000, 300), 150);
            assert.strictEqual(caX(3500, 0, 3000, 300), -1);
            assert.strictEqual(caHz(150, 0, 3000, 300), 1500);
            assert.deepStrictEqual(caPortee('cw'), [0, 2000]);
            const e = caEchelle({ contraste: 0.5, plancher: 0.2 });
            assert.ok(e.bas > 0.2 && e.haut > e.bas);
            assert.ok(caEchelle({ contraste: 1, plancher: 0.2 }).haut - caEchelle({ contraste: 1, plancher: 0.2 }).bas < caEchelle({ contraste: 0, plancher: 0.2 }).haut - caEchelle({ contraste: 0, plancher: 0.2 }).bas);
            // The floor follows the quiet part.
            assert.ok(Math.abs(caPlancher([40, 40, 40, 40, 200, 200, 200, 200]) - 40 / 255) < 1e-9);
            // Dark below the floor, bright above the top.
            const c0 = caCouleur(0, e), c1 = caCouleur(255, e);
            assert.ok(c0[0] + c0[1] + c0[2] < 60); assert.ok(c1[0] + c1[1] + c1[2] > 700);
            const rgba = caLigneRgba([0, 128, 255], 0, 2, e);
            assert.strictEqual(rgba.length, 12); assert.strictEqual(rgba[3], 255);
            assert.deepStrictEqual(Array.from(caDecode('AQL/')), [1, 2, 255]);
        """)
    }
}

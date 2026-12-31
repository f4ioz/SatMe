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
            assert.strictEqual(hz('sstv'), '1500-2300,1200,1500,2300');
            assert.deepStrictEqual(caRepere('sstv').filter(x => x.tirets).map(x => x.hz), [1500, 2300]);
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

    @Test fun `la palette va du noir au blanc par le bleu nuit, le bleu, le cyan, le jaune et le rouge`() {
        essai("""
            const p = caPalette();
            assert.strictEqual(p.length, 256);
            assert.deepStrictEqual(p[0], [0, 0, 0]); assert.deepStrictEqual(p[255], [255, 255, 255]);
            const a = x => p[Math.round(x * 255)];
            const nuit = a(0.14), bleu = a(0.32), cyan = a(0.5), jaune = a(0.68), rouge = a(0.86);
            assert.ok(nuit[2] > nuit[0] + 30 && nuit[0] + nuit[1] + nuit[2] < 110, 'bleu nuit ' + nuit);
            assert.ok(bleu[2] > 180 && bleu[0] < 60, 'bleu ' + bleu);
            assert.ok(cyan[1] > 180 && cyan[2] > 180 && cyan[0] < 40, 'cyan ' + cyan);
            assert.ok(jaune[0] > 220 && jaune[1] > 200 && jaune[2] < 80, 'jaune ' + jaune);
            assert.ok(rouge[0] > 200 && rouge[1] < 80 && rouge[2] < 80, 'rouge ' + rouge);
            // The noise (the first tenth) stays near black.
            for (let i = 0; i < 26; i++) assert.ok(p[i][0] + p[i][1] + p[i][2] < 70, 'bruit ' + i + ' ' + p[i]);
            // Not a dull ramp: every tenth of the scale moves the colour a lot.
            const d = (u, v) => Math.abs(u[0] - v[0]) + Math.abs(u[1] - v[1]) + Math.abs(u[2] - v[2]);
            for (let i = 26; i + 26 < 256; i += 26) assert.ok(d(p[i], p[i + 26]) > 60, 'pas ' + i + ' ' + p[i] + ' ' + p[i + 26]);
        """)
    }

    @Test fun `le niveau automatique pose le noir sur le bruit et le blanc 25 a 45 dB plus haut`() {
        essai("""
            // 100 dB in the byte range: 0.01 of it is a dB.
            assert.strictEqual(caDynamique(0.5), 35); assert.strictEqual(caDynamique(0), 45); assert.strictEqual(caDynamique(1), 25);
            const e = caEchelle({ contraste: 0.5, plancher: 0.3 });
            assert.ok(Math.abs(e.bas - 0.34) < 1e-9, 'bas ' + e.bas);
            assert.ok(Math.abs((e.haut - e.bas) - 0.35) < 1e-9, 'plage ' + (e.haut - e.bas));
            assert.ok(Math.abs(caEchelle({ plancher: 0.3, decalage: -10 }).bas - 0.2) < 1e-9);
            assert.ok(Math.abs(caEchelle({ plancher: 0.3, decalage: 99 }).bas - 0.5) < 1e-9, 'décalage borné à +20 dB');
            // The floor is a low percentile of the bins shown, not of the whole row.
            const row = new Uint8Array(200);
            for (let i = 0; i < 200; i++) row[i] = i < 100 ? 80 + (i % 5) : 10;
            for (let i = 40; i < 50; i++) row[i] = 220;
            assert.strictEqual(caPercentile(row, 0.2, 0, 99), 81);
            assert.ok(Math.abs(caPlancher(row, null, 0, 99) - 81 / 255) < 1e-9);
            assert.ok(caPlancher(row, null) < 0.05, 'toute la rangée : tiré vers le bas par la bande muette');
            // It rises slowly (a picture filling the band) and falls fast.
            const haut = caPlancher(new Uint8Array(50).fill(200), 0.3), bas = caPlancher(new Uint8Array(50).fill(10), 0.3);
            assert.ok(haut - 0.3 < 0.03 && haut > 0.3, 'monte ' + haut);
            assert.ok(0.3 - bas > 0.05, 'descend ' + bas);
            // Pure noise around the floor stays dark; a signal 20 dB over it is bright and coloured.
            const pl = caPlancher(row, null, 0, 99), ech = caEchelle({ contraste: 0.5, plancher: pl });
            const bruit = caCouleur(83, ech), sig = caCouleur(81 + 20 * 2.55, ech);
            assert.ok(bruit[0] + bruit[1] + bruit[2] < 60, 'bruit ' + bruit);
            assert.ok(sig[0] + sig[1] + sig[2] > 300, 'signal ' + sig);
        """)
    }

    @Test fun `la rangee est dessinee a la taille reelle du canevas, au moins un pixel pour 4 Hz`() {
        essai("""
            // 900..2600 Hz on 700 CSS px at devicePixelRatio 2: 1400 device pixels, 1.2 Hz a pixel.
            const pas = 23.4375, c = caCarte(1400, 900, 2600, pas);
            assert.strictEqual(c.length, 1400);
            assert.ok((2600 - 900) / c.length <= 4);
            assert.ok(Math.abs(c[0] * pas - 900) < 1 && Math.abs(c[1399] * pas - 2600) < 1.5);
            const row = new Uint8Array(171); row[51] = 255; // 1195 Hz
            const ech = caEchelle({ contraste: 0.5, plancher: 0.05 });
            const px = caLignePixels(row, c, ech);
            assert.strictEqual(px.length, 1400 * 4);
            // The brightest pixels (white, saturated) are centred on the bin.
            const som = x => px[4 * x] + px[4 * x + 1] + px[4 * x + 2];
            let m = 0; for (let x = 0; x < 1400; x++) m = Math.max(m, som(x));
            let n = 0, sx = 0; for (let x = 0; x < 1400; x++) if (som(x) === m) { n++; sx += x; }
            const mx = Math.round(sx / n);
            assert.ok(Math.abs(900 + (mx + 0.5) / 1400 * 1700 - 51 * pas) < 3, 'pic à ' + mx);
            // Interpolated, not blocks: the pixels between two bins change smoothly.
            let distinct = new Set(); for (let x = mx; x < mx + 40; x++) distinct.add(px[4 * x] + ',' + px[4 * x + 1] + ',' + px[4 * x + 2]);
            assert.ok(distinct.size > 6, 'dégradé ' + distinct.size);
            for (let x = 0; x < 1400; x++) assert.strictEqual(px[4 * x + 3], 255);
        """)
    }

    @Test fun `les deux glissieres sont gardees et le dessin suit la densite de pixels`() {
        val p = ChuteAudioJs.PAGE
        assertTrue(p.contains("class=\"ca-contraste\"")); assertTrue(p.contains("class=\"ca-plancher\""))
        assertTrue(p.contains("JSON.stringify({ contraste: c, plancher: d })") && p.contains("function caRegleTous(c, d)"))
        assertTrue(p.contains("window.devicePixelRatio"))
        assertTrue(p.contains("co.setTransform(dpr, 0, 0, dpr, 0, 0)"))
        assertTrue(p.contains("caLignePixels(") && p.contains("caCarte("))
        // The axis ink no longer comes from the page's theme (dark text on the dark strip in the light theme).
        assertFalse(p.contains("getPropertyValue('--texte-2')"))
    }
}

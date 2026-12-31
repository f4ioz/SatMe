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

/** The SSTV reception aid: the state line, the level meter, the identifier kept in view (pure functions run by node), and its place in the page. */
class SstvSpectreJsTest {

    private fun node(): String? = listOf("/usr/bin/node", "/usr/local/bin/node").firstOrNull { File(it).canExecute() }
        ?: runCatching { ProcessBuilder("which", "node").start().inputStream.bufferedReader().readText().trim() }.getOrNull()?.takeIf { it.isNotEmpty() }

    private fun lance(code: String, check: Boolean = false) {
        val n = node()
        assumeTrue("node absent", n != null)
        val f = File.createTempFile("sstvspectre", ".js")
        try {
            f.writeText(code)
            val p = ProcessBuilder(listOfNotNull(n, if (check) "--check" else null, f.path)).redirectErrorStream(true).start()
            val sortie = p.inputStream.bufferedReader().readText()
            assertTrue("node trop long", p.waitFor(60, TimeUnit.SECONDS))
            assertEquals(sortie, 0, p.exitValue())
        } finally { f.delete() }
    }

    private fun essai(js: String) = lance(SstvSpectreJs.CODE + "\nconst assert = require('assert');\n" + js)

    @Test fun `le code passe node --check et la page le contient`() {
        lance(SstvSpectreJs.CODE + SstvSpectreJs.PAGE, check = true)
        val h = PagePc.HTML
        assertTrue(h.contains("function sstvVoyant(D, c)"))
        assertTrue(h.contains("function sstvCascade(D)"))
        assertTrue(h.contains("id=\"sstv-casc\"")); assertTrue(h.contains("id=\"sstv-voyant\"")); assertTrue(h.contains("id=\"sstv-vu\""))
        assertFalse("l'ancienne courbe est partie", h.contains("id=\"sstv-spectre\""))
        assertTrue(h.contains("class=\"sx-idfin\" id=\"sstv-idfin\""))
    }

    @Test fun `le voyant dit les etats en mots simples`() {
        essai("""
            const base = { sourceActive: 'carte son', niveau: 0.3, ecartSyncHz: null, decodage: false, progres: 0, idEnCours: false, afc: null };
            const v = (d, c) => sstvVoyant(Object.assign({}, base, d), c || { actif: true });
            assert.strictEqual(v({ niveau: 0.001 }).texte, 'rien dans la bande');
            assert.strictEqual(v({ niveau: 0.2 }).texte, 'signal, pas de synchro');
            assert.strictEqual(v({ ecartSyncHz: 40 }).texte, 'synchro trouvée, +40 Hz');
            assert.strictEqual(v({ ecartSyncHz: 40 }).classe, 'ok');
            assert.strictEqual(v({ ecartSyncHz: -120 }).classe, 'warn');
            assert.strictEqual(v({ ecartSyncHz: 180 }).classe, 'danger');
            assert.strictEqual(v({ decodage: true, progres: 0 }, { actif: true, mode: 'Martin M1' }).texte, 'en-tête Martin M1 reçu');
            assert.strictEqual(v({ decodage: true, progres: 0.39 }, { actif: true, mode: 'Martin M1' }).texte, 'image en cours 39 % · Martin M1');
            assert.strictEqual(v({ afc: { actif: true, applique: true, mesureHz: 300, totalHz: 612 } }).texte, 'l’AFC recale (+612 Hz)');
            assert.strictEqual(v({ afc: { actif: true, applique: true, mesureHz: 3, totalHz: 612 } }).texte, 'signal, pas de synchro');
            assert.strictEqual(v({ idEnCours: true, decodage: true, progres: 0.99 }).texte, 'identifiant de fin en cours…');
            assert.strictEqual(v({ niveau: 0.001 }, { actif: true, idFin: 'UW8SM' }).texte, 'ID de fin : UW8SM');
            assert.strictEqual(v({ ecartSyncHz: 40 }, { actif: true, idFin: 'UW8SM' }).texte, 'synchro trouvée, +40 Hz · ID de fin : UW8SM');
            assert.strictEqual(v({ sourceActive: '' }).texte, 'pas de son');
            assert.strictEqual(v({}, { actif: false }).texte, 'décodage coupé');
        """)
    }

    @Test fun `le niveau est trop faible, bon ou sature, et l ecart a ses seuils`() {
        essai("""
            assert.strictEqual(sstvVu(0.005).etat, 'faible');
            assert.strictEqual(sstvVu(0.3).etat, 'bon');
            assert.strictEqual(sstvVu(0.97).etat, 'sature');
            assert.ok(sstvVu(0.5).pos > sstvVu(0.05).pos && sstvVu(1).pos <= 1 && sstvVu(0).pos === 0);
            assert.strictEqual(sstvEcartClasse(49), 'ok'); assert.strictEqual(sstvEcartClasse(-50), 'warn');
            assert.strictEqual(sstvEcartClasse(149), 'warn'); assert.strictEqual(sstvEcartClasse(150), 'danger');
            assert.strictEqual(sstvHz(40), '+40 Hz'); assert.strictEqual(sstvHz(-612), '−612 Hz');
            const r = sstvRepere().map(m => m.hz);
            assert.deepStrictEqual(r, [1100, 1200, 1300, 1500, 1900, 2300]);
        """)
    }

    @Test fun `l identifiant reste a cote de la derniere image jusqu a la suivante`() {
        essai("""
            const imgs = [{ nom: 'b.png', t: 2000, idFin: 'UW8SM' }, { nom: 'a.png', t: 1000 }];
            // From the picture's own file, though the decoder has forgotten it.
            let m = sstvIdFin({ idFin: '' }, imgs, null);
            assert.strictEqual(m.texte, 'UW8SM'); assert.strictEqual(m.nom, 'b.png');
            // Live, before the picture is kept: kept in memory while no newer picture comes.
            m = sstvIdFin({ idFin: 'F4IOZ', idFinImage: '' }, [{ nom: 'a.png', t: 1000 }], null);
            assert.strictEqual(m.texte, 'F4IOZ');
            assert.strictEqual(sstvIdFin({ idFin: '' }, [{ nom: 'a.png', t: 1000 }], m).texte, 'F4IOZ');
            // The next picture is kept, without one: gone.
            assert.strictEqual(sstvIdFin({ idFin: '' }, [{ nom: 'c.png', t: 3000 }, { nom: 'a.png', t: 1000 }], m), null);
            // A test picture does not count as the newest.
            assert.strictEqual(sstvIdFin({ idFin: '' }, [{ nom: 'e.png', t: 9000, source: 'essai' }, { nom: 'b.png', t: 2000, idFin: 'UW8SM' }], null).texte, 'UW8SM');
        """)
    }

    @Test fun `la page ne fait que lire, aucune emission ni accord`() {
        val p = SstvSpectreJs.PAGE + SstvSpectreJs.CODE
        assertFalse(p.contains("fetch(")); assertFalse(p.contains("post("))
        for (mot in listOf("api/cat", "api/poste", "emission", "ptt", "api/rotor", "method")) assertFalse("« $mot »", p.contains(mot, ignoreCase = true))
    }

    @Test fun `la synchro est un trait plein, le noir et le blanc des pointilles, la zone image a peine teintee`() {
        essai("""
            const t = {}; sstvRepere().forEach(m => t[m.hz] = m.trait);
            assert.strictEqual(t[1200], 'plein'); assert.strictEqual(t[1500], 'tirets'); assert.strictEqual(t[2300], 'tirets');
            assert.strictEqual(t[1100], 'tic'); assert.strictEqual(t[1900], 'tic');
        """)
        val p = SstvSpectreJs.PAGE
        assertTrue(p.contains("co.setLineDash(tirets ? [4, 3] : [])"))
        assertTrue("teinte légère", p.contains("co.globalAlpha = 0.05; co.fillRect(x1, 0, x2 - x1, hb)"))
        assertFalse("plus de voile à 14 %", p.contains("co.globalAlpha = 0.14"))
    }
}

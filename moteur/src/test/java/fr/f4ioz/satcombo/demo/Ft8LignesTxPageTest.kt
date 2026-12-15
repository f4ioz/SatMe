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

/** Terrestrial FT8/FT4: our own messages (never decoded back) shown in the decoded list, as WSJT-X does; display only. */
class Ft8LignesTxPageTest {
    private fun node(): String? = listOf("/usr/bin/node", "/usr/local/bin/node").firstOrNull { File(it).canExecute() }

    @Test fun les_lignes_tx_ne_vont_que_dans_la_liste_affichee() {
        val liste = PagePc.HTML.substringAfter("function listeFt8() {").substringBefore("\n// The waterfall")
        assertTrue(liste.contains("ftvLignesTx(") && liste.contains("tr class=\"f8-tx"))
        // Never added to the lines heard: no pile, no map, no statistics, no « déjà contacté » (they all read H.entendus).
        assertFalse(liste.contains("H.entendus.push") || liste.contains("H.entendus =") || liste.contains("H.entendus.unshift"))
        // A TX row has no data-i (no double-click answer) and no button.
        val tx = liste.substringAfter("if (e.tx) {").substringBefore("const cl =")
        assertFalse(tx.contains("data-i") || tx.contains("<button"))
        assertTrue(tx.contains(">TX<"))
    }

    @Test fun ftv_lignes_tx_dans_node() {
        val n = node()
        assumeTrue("node absent", n != null)
        val f = File.createTempFile("ft8tx", ".js")
        try {
            f.writeText(FtVisuelJs.PURES + """
const assert = require('assert');
// 14/12, 144.174 MHz: our Tx1 and R-21 to DF0FHK, at 1904 Hz.
const t0 = 1797275445000, D = 15000;
const envois = [{ tranche: t0, texte: 'DF0FHK F4IOZ JN18', partenaire: 'DF0FHK', hz: 1893, mode: 'FT8' },
                { tranche: t0 + 10 * D, texte: 'DF0FHK F4IOZ R-21', partenaire: 'DF0FHK', hz: 1904, mode: 'FT8' }];
const entendus = [{ t: t0 + 9 * D, texte: 'F4IOZ DF0FHK -18', de: 'DF0FHK', db: -21, hz: 1889 }];
// Terrestrial: both shown, in their slot, at our frequency, marked as ours.
let l = ftvLignesTx(envois, entendus, true, 'FT8');
assert.deepStrictEqual(l.map(e => [e.t, e.texte, e.hz, e.tx]), [[t0, 'DF0FHK F4IOZ JN18', 1893, true], [t0 + 10 * D, 'DF0FHK F4IOZ R-21', 1904, true]]);
// On a satellite (our return is decoded): nothing added.
assert.deepStrictEqual(ftvLignesTx(envois, entendus, false, 'FT8'), []);
// Our return decoded all the same (same slot, same text): not twice.
l = ftvLignesTx(envois, entendus.concat([{ t: t0, texte: 'DF0FHK  F4IOZ JN18', de: 'F4IOZ', db: 5, hz: 1893 }]), true, 'FT8');
assert.deepStrictEqual(l.map(e => e.texte), ['DF0FHK F4IOZ R-21']);
// Another mode's messages: not in this list.
assert.deepStrictEqual(ftvLignesTx(envois, [], true, 'FT4'), []);
// The lines heard are not touched.
assert.strictEqual(entendus.length, 1);
""")
            val p = ProcessBuilder(n, f.path).redirectErrorStream(true).start()
            val sortie = p.inputStream.bufferedReader().readText()
            assertTrue("node trop long", p.waitFor(60, TimeUnit.SECONDS))
            assertEquals(sortie, 0, p.exitValue())
        } finally { f.delete() }
    }
}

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

/**
 * « Direct (sans satellite) » on the page: one band in each of the three modules' tabs (hidden until the mode is on), the
 * button where the operator looks for it, and the band's drawing played in node on a tiny stand-in for the page.
 */
class ModeDirectJsTest {
    private fun node(): Boolean = try { ProcessBuilder("node", "--version").start().also { it.waitFor() }.exitValue() == 0 } catch (e: Exception) { false }

    @Test fun la_page_porte_un_bandeau_par_module_et_le_bouton() {
        val h = PagePc.HTML
        for (m in listOf("cw", "ft", "aprs")) assertEquals(m, 1, Regex("<div class=\"drc-b\" data-drc=\"$m\" role=\"status\" hidden></div>").findAll(h).count())
        // The « Suivi » tab (next to « Doppler en pause »), the dial of the « Poste » tab, the CW tab's header, FT8/FT4's options.
        assertEquals(5, Regex("class=\"drc-bouton\"").findAll(h).count())
        assertTrue(h.contains("Doppler en pause</label><button type=\"button\" class=\"drc-bouton\""))
        assertTrue(h.contains("function drcBascule()") && h.contains("drcEtat(c.direct)"))
        assertFalse("no Kotlin template in the script", ModeDirectJs.SCRIPT.contains('$') || ModeDirectJs.STYLE.contains('$'))
    }

    @Test fun le_bandeau_dit_la_frequence_les_raccourcis_le_passage_et_la_sortie() {
        assumeTrue("node absent", node())
        val essai = """
const document = { hidden: false, activeElement: null, addEventListener() {}, getElementById() { return null; }, querySelectorAll() { return []; } };
""" + ModeDirectJs.SCRIPT + """
const E = { direct: true, connecte: true, hz: 144050000, mode: 'CW', motFiltre: 'Le skimmer ne voit que ce que le filtre du poste laisse passer.', son: 'carte',
  cheminAprs: 'WIDE1-1,WIDE2-1', refusAprs: '', aprsEcoute: true,
  avis: { texte: 'RS-44 se lève dans 3 min : quitter le mode direct ?', urgent: true, enCours: false },
  raccourcis: { cw: [{ nom: 'CW 2 m', hz: 144050000, mode: 'CW', quoi: 'appel CW' }], ft: [{ nom: 'FT8 2 m', hz: 144174000, mode: 'USB-D', quoi: 'FT8' }], aprs: [{ nom: 'APRS 2 m', hz: 144800000, mode: 'FM', quoi: 'APRS' }] } };
const cw = drcCorps('cw', E), ft = drcCorps('ft', E), aprs = drcCorps('aprs', E);
function veut(c, quoi) { if (!c) { console.log('MANQUE ' + quoi); process.exit(1); } }
veut(drcMhz(144050000) === '144,050 00', 'mhz ' + drcMhz(144050000));
veut(cw.includes('MODE DIRECT') && cw.includes('144,050 00 MHz · CW'), 'fréquence et mode');
veut(cw.includes('data-drc-hz="144050000" data-drc-mode="CW"') && cw.includes('CW 2 m<b>144,050</b>'), 'raccourci CW');
veut(cw.includes('data-drc-cadran="1"') && cw.includes('data-drc-quitte="1"'), 'cadran et sortie');
veut(cw.includes('class="drc-l urgent"') && cw.includes('RS-44 se lève dans 3 min : quitter le mode direct ?'), 'avis du passage');
veut(cw.includes('filtre du poste') && !cw.includes('drc-chemin'), 'mot du filtre');
veut(ft.includes('data-drc-hz="144174000" data-drc-mode="USB-D"') && ft.includes('sans satellite') && ft.includes('dans l’heure'), 'FT');
veut(aprs.includes('id="drc-chemin"') && aprs.includes('value="WIDE1-1,WIDE2-1"') && aprs.includes('data-drc-aprs="message"') && aprs.includes('aucune balise automatique'), 'APRS');
veut(!aprs.includes('data-drc-ecoute'), 'écoute APRS déjà lancée');
E.refusAprs = 'le poste est en USB'; E.aprsEcoute = false; E.alerte = 'Le poste est encore en mode satellite'; E.hz = null;
const a2 = drcCorps('aprs', E);
veut(a2.includes('Émission APRS : le poste est en USB') && a2.includes('data-drc-ecoute') && a2.includes('drc-l alerte') && a2.includes('fréquence non lue'), 'refus et alerte');
DRC.note = { hz: 950, vers: 144050250, ton: 700 };
veut(drcCorps('cw', E).includes('Régler le poste sur 144,050 25 MHz') && !drcCorps('ft', E).includes('Régler le poste'), 'note cliquée');
DRC.prop = { module: 'cw', pour: '2 m', hz: 144050000, mode: 'CW', liste: [{ m: 'echange', texte: 'Échanger MAIN ⇄ SUB' }] };
veut(drcCorps('cw', E).includes('data-drc-prop="0">Échanger MAIN ⇄ SUB') && !drcCorps('aprs', E).includes('data-drc-prop'), 'manœuvre proposée');
console.log('OK');
"""
        val f = File.createTempFile("satme-direct", ".js")
        try {
            f.writeText(essai)
            val p = ProcessBuilder("node", f.path).redirectErrorStream(true).start()
            val sortie = p.inputStream.bufferedReader().readText()
            assertTrue(sortie.take(800), p.waitFor() == 0 && sortie.trim().endsWith("OK"))
        } finally { f.delete() }
    }
}

/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.demo

import fr.f4ioz.satcombo.domain.PanadapterQo100
import fr.f4ioz.satcombo.domain.PanoramaQo100
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.Base64

/** The QO-100 analyser on the page (AnalyseurQo100Js): its pixel ↔ frequency mapping run by node, the server's line read back, nothing sent but a tuning. */
class AnalyseurQo100JsTest {
    private fun node(): Boolean = try { ProcessBuilder("node", "--version").start().also { it.waitFor() }.exitValue() == 0 } catch (e: Exception) { false }

    private fun lanceNode(code: String): String {
        val f = File.createTempFile("satme-qa", ".js")
        try {
            f.writeText(AnalyseurQo100Js.PUR + "\n" + code)
            val p = ProcessBuilder("node", f.path).redirectErrorStream(true).start()
            val sortie = p.inputStream.bufferedReader().readText()
            assertEquals(sortie.take(800), 0, p.waitFor())
            return sortie.trim()
        } finally { f.delete() }
    }

    @Test fun pixel_et_frequence_se_correspondent_a_chaque_zoom() {
        assumeTrue("node absent", node())
        val sortie = lanceNode("""
            const B = 10489500000, T = 10490000000;
            for (const span of [500000, 200000, 50000, 20000, 5000]) for (const w of [390, 1003, 1400, 2560]) {
              const b = Math.max(B, Math.min(T - span, 10489750000 - span / 3)), t = b + span;
              if (qaX(b, b, t, w) !== 4 || Math.abs(qaX(t, b, t, w) - (w - 4)) > 1e-6) throw new Error('bords ' + span + ' ' + w);
              for (let k = 0; k <= 20; k++) {
                const f = b + span * k / 20, px = qaX(f, b, t, w);
                if (Math.abs(qaHz(px, b, t, w) - f) > 1e-3) throw new Error('aller-retour ' + span + ' ' + w + ' ' + f);
              }
              // One pixel is span / (w − 8) Hz, at every zoom.
              if (Math.abs((qaHz(105, b, t, w) - qaHz(104, b, t, w)) - span / (w - 8)) > 1e-3) throw new Error('pas ' + span);
              // The axis' step: finer as the zoom narrows, its labels never crowded.
              const p = qaPas(span, w, 60);
              if ((w - 8) * p / span < 74 && p < 200000) throw new Error('serré ' + span + ' ' + w + ' ' + p);
            }
            if (!(qaPas(5000, 1400, 60) < qaPas(500000, 1400, 60))) throw new Error('pas du zoom');
            console.log(qaEtiquette(10489750000, 1000) + ' ' + qaEtiquette(10489750500, 100) + ' ' + qaEtiquette(10489750050, 50));
        """)
        assertEquals("10489,750 10489,7505 10489,75005", sortie)
    }

    @Test fun la_ligne_du_serveur_se_relit_dans_la_page() {
        assumeTrue("node absent", node())
        val cols = floatArrayOf(-100f, -80f, PanoramaQo100.HORS, -60.5f)
        val b = PanadapterQo100.ligne(7, 10_489_700_000.0, 10_489_720_000.0, -101.5f, 32768, cols, inverse = true)
        val sortie = lanceNode("""
            const s = Buffer.from('${Base64.getEncoder().encodeToString(b)}', 'base64');
            const l = qaLit(s.buffer.slice(s.byteOffset, s.byteOffset + s.length));
            console.log([l.num, l.b, l.t, l.fft, l.inv, l.pl.toFixed(1), Array.from(l.v).map(v => v !== v ? 'x' : v.toFixed(1)).join(';')].join(' '));
            console.log(qaLit(new ArrayBuffer(10)) === null);
        """)
        assertEquals("7 10489700000 10489720000 32768 true -101.5 -100.0;-80.0;x;-60.5\ntrue", sortie)
    }

    @Test fun le_module_est_dans_la_vue_qo100_et_n_emet_rien() {
        val page = PagePc.HTML
        val debut = page.indexOf("id=\"v-qo100\""); val fin = page.indexOf("id=\"v-montage\"")
        for (id in listOf("o-spectre", "qa-zone", "qa-reg", "qa-b-plein", "o-pano")) assertTrue(id, page.indexOf("id=\"$id\"") in debut until fin)
        assertTrue(page.contains("<script id=\"qa-analyseur\">"))
        val s = AnalyseurQo100Js.SCRIPT
        // Only the reception's route: a tuning. Nothing about transmitting.
        assertEquals(listOf("api/qo100/zones", "api/qo100/accorde?clic=1&hz="), Regex("api/[a-z0-9/]+(\\?[a-z0-9=&]*)?").findAll(s).map { it.value }.filter { !it.startsWith("api/qo100/analyseur") }.toList())
        // The zones are only read (a GET); a click on a channel goes through the existing « Écouter ce canal ».
        assertTrue(s.contains("await fetch('api/qo100/zones')") && s.contains("csvEcoute(z.id)"))
        assertTrue(page.contains("id=\"qa-zones\"") && s.contains("zones: true"))
        for (interdit in listOf("ptt", "PTT", "emission", "emet(", "api/be", "api/poste", "montee", "armer")) assertFalse(interdit, s.contains(interdit))
        // The picture is shifted by a copy, not made again at each line.
        assertTrue(s.contains("x.drawImage(QA.chute, 0, 0, W, H - rh, 0, rh, W, H - rh)"))
    }

    @Test fun les_zones_se_placent_s_etiquettent_et_s_effacent() {
        assumeTrue("node absent", node())
        val sortie = lanceNode("""
            const b = 10489600000, t = 10489650000, w = 1008;   // 50 Hz a pixel
            const p = qzPlace(b + 10300, b + 12700, b, t, w);
            if (Math.abs(p[0] - (4 + 206)) > 1e-6 || Math.abs(p[1] - (4 + 254)) > 1e-6) throw new Error('place ' + p);
            // Out of view: none; at an edge: held inside; narrower than 3 px: widened around its middle.
            if (qzPlace(t + 10, t + 2000, b, t, w) !== null || qzPlace(b - 5000, b - 10, b, t, w) !== null) throw new Error('hors vue');
            const e = qzPlace(b - 3000, b + 1000, b, t, w); if (e[0] !== 4 || Math.abs(e[1] - 24) > 1e-6) throw new Error('bord ' + e);
            const n = qzPlace(b + 1000, b + 1050, b, t, w); if (Math.abs(n[1] - n[0] - 3) > 1e-9) throw new Error('étroite ' + n);
            // The label: the full one when it fits (or in 150 px), else the short one.
            const mes = s => s.length * 6;
            const lg = 'SSTV · Martin M1 · 42 %';
            console.log([qzTexte(lg, 'SSTV', 200, mes, 0), qzTexte(lg, 'SSTV', 20, mes, 150), qzTexte(lg, 'SSTV', 20, mes, 0), qzTexte('FT8', '', 2, mes, 0)].join('|'));
            // Rows: two labels side by side on one row, a third on top of them goes to the next, a fourth has no room.
            const r = []; console.log([qzRang(r, 10, 60, 2), qzRang(r, 70, 120, 2), qzRang(r, 30, 90, 2), qzRang(r, 40, 80, 2)].join(','));
            // The pulse stays within 0..1; the find full until 90 s, half at 105 s, gone at 120 s.
            for (let ms = 0; ms < 4000; ms += 37) { const v = qzPouls(ms); if (v < 0 || v > 1) throw new Error('pouls'); }
            console.log([qzFondu(0, 120), qzFondu(90, 120), qzFondu(105, 120), qzFondu(120, 120), qzFondu(NaN, 120)].join(','));
            // Colours: checked, darkened in the light theme.
            console.log([qzCouleur('#FFB454', false), qzCouleur('#FFB454', true), qzCouleur('red;x', false)].join(' '));
            // Under the pointer: the narrowest band (a channel inside the skimmer's), with 3 px of tolerance.
            const l = [{ type: 'skimmer', bas: b, haut: t }, { type: 'canal', id: 2, bas: b + 10000, haut: b + 11200 }];
            console.log([qzA(l, qaX(b + 10600, b, t, w), b, t, w).type, qzA(l, qaX(b + 30000, b, t, w), b, t, w).type,
              qzA(l.slice(1), qaX(b + 11200, b, t, w) + 2.5, b, t, w).id, String(qzA(l.slice(1), qaX(b + 11200, b, t, w) + 4, b, t, w))].join(','));
            // The bubble's words.
            console.log(qzMots({ nom: 'Canal SSTV 2', mode: 'PD 50', enCours: true, lignes: 124, hauteur: 496, progres: 25, note: 71 }).join(' · '));
            console.log(qzMots({ nom: 'Décodeurs multiples · FT8', mode: 'BLU', ecoute: true }).join(' · '));
        """)
        assertEquals(listOf(
            "SSTV · Martin M1 · 42 %|SSTV · Martin M1 · 42 %|SSTV|FT8",
            "0,0,1,-1",
            "1,1,0.5,0,0",
            "#FFB454 rgb(153,108,50) #9AA7B4",
            "canal,skimmer,2,null",
            "Canal SSTV 2 · PD 50 · 124/496 lignes (25 %) · note 71/100",
            "Décodeurs multiples · FT8 · BLU · son de ce canal au haut-parleur",
        ).joinToString("\n"), sortie)
    }
}

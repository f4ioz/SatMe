/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.demo

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** The PTT in the log (button, space bar) and the microphone meter of the two PTT panels. */
class PttCarnetPageTest {
    private val page = PagePc.HTML

    private fun node(): Boolean = try { ProcessBuilder("node", "--version").start().waitFor() == 0 } catch (e: Exception) { false }

    @Test fun le_panneau_ptt_a_sa_place_dans_le_carnet() {
        val v = page.indexOf("id=\"v-carnet\""); val fin = page.indexOf("id=\"v-qo100\"")
        assertTrue(v > 0)
        val slot = page.indexOf("id=\"ptx-slot-carnet\"")
        assertTrue(slot in v until fin)
        assertEquals(1, Regex("id=\"ptx-ptt\"").findAll(page).count())
        assertTrue(page.contains("n === 'carnet' ? 'ptx-slot-carnet'"))
    }

    @Test fun le_ptt_et_d_autres_blocs_se_cachent_par_reglage() {
        for (id in listOf("ptx-slot-st", "ptx-slot-carnet", "ptx-slot-qo", "btx"))
            assertTrue(id, Regex("id=\"$id\" data-bloc=\"ptt\"").containsMatchIn(page))
        // Every block of the settings: marked in the page, with its rule, and its text in both languages.
        val a = page.indexOf("var BLOCS = ["); val blocs = Regex("\\{ k: '([a-z]+)'").findAll(page.substring(a, page.indexOf("];", a))).map { it.groupValues[1] }.toList()
        assertEquals(6, blocs.size)
        val textes = javaClass.getResource("/fr/f4ioz/satcombo/demo/apparence-pc.json")!!.readText()
        for (k in blocs) {
            assertTrue(k, page.contains("data-bloc=\"$k\""))
            assertTrue(k, page.contains("html[data-sans~=\"$k\"] .vue [data-bloc=\"$k\"]"))
            assertTrue(k, textes.contains("\"bl_$k\""))
        }
        // Hidden, the panel no longer answers the space bar; the TX light and its STOP are never a block.
        assertTrue(page.contains("panneau: !g('ptx').hidden && !blocCache('ptt')"))
        assertTrue(page.contains("<button id=\"h-tx\" class=\"h-tx\" hidden onclick=\"arretEmissions()\""))
    }

    @Test fun la_puissance_en_option_la_cascade_agrandie_et_l_arret_du_bouton() {
        for (k in listOf("pft", "pcar")) {
            assertEquals(k, 1, Regex("class=\"pw-regle absent\" data-plus=\"$k\"").findAll(page).count())
            assertTrue(k, page.contains("html[data-avec~=\"$k\"] .pw-regle[data-plus=\"$k\"]") && page.contains("{ k: '$k'"))
        }
        // The strip only sets the power: never a key.
        val pose = page.substring(page.indexOf("async function pwPose("), page.indexOf("function pwReglagesRend("))
        assertTrue(pose.contains("emission/reglage?") && !pose.contains("demarre"))
        assertTrue(page.contains("id=\"8-grand\"") && page.contains("f8Grand(!F8G.on)"))
        // Only the card's own button may leave the automation on; Échap and the TX light send the plain stop.
        assertEquals(1, Regex("arret=1&bouton=1").findAll(page).count())
        val tout = page.substring(page.indexOf("async function arretEmissions()")).take(700)
        assertTrue(tout.contains("api/ft8/tx?arret=1&client=") && !tout.contains("bouton"))
    }

    @Test fun la_ligne_rx_tx_du_carnet_est_la_et_son_script_est_valide() {
        val v = page.indexOf("id=\"v-carnet\""); val fin = page.indexOf("id=\"v-qo100\"")
        assertTrue(page.indexOf("id=\"c-freq\"") in v until fin)
        assertEquals(1, Regex("id=\"c-freq-rx\"").findAll(page).count())
        assertEquals(1, Regex("id=\"c-freq-tx\"").findAll(page).count())
        assertTrue(page.contains("txt('cat-dl', mhz(c.dl)); txt('cat-ul', mhz(c.ul)); carnetFreq();"))
        assumeTrue(node())
        val a = page.indexOf("/** A frequency in Hz as"); val b = page.indexOf("function mhz(hz)")
        val js = page.substring(a, b) + "\nconsole.log(frqGroupe(145852300) + '|' + frqGroupe(435880000) + '|' + frqGroupe(0));"
        val f = File.createTempFile("frq", ".js"); f.writeText(js)
        try {
            val p = ProcessBuilder("node", f.path).redirectErrorStream(true).start()
            val out = p.inputStream.bufferedReader().readText().trim(); p.waitFor()
            assertEquals("145,852.300|435,880.000|—", out)
        } finally { f.delete() }
    }

    @Test fun le_vu_metre_a_ses_zones_la_crete_et_la_saturation() {
        for (id in listOf("ptx-vu", "ptx-vu-pic", "ptx-sat", "ptx-mic-act", "ptx-src", "btx-vu", "btx-vu-pic", "btx-sat", "btx-mic-act"))
            assertEquals(id, 1, Regex("id=\"$id\"").findAll(page).count())
        assertTrue(page.contains("function vuMicDessine(") && page.contains("requestAnimationFrame(function vuPx()") && page.contains("requestAnimationFrame(function vuBx()"))
        assertTrue(page.contains("micro du navigateur") && page.contains("micro de la station") && page.contains("RX · prêt"))
        // The meter shows the voice before the first PTT: the microphone opens by itself once allowed.
        assertTrue(page.contains("micAutorise()"))
    }

    @Test fun la_barre_d_espace_relache_sur_blur_et_visibilite_et_ignore_la_repetition() {
        assertTrue(page.contains("pxEspaceVaut(ev, ev.target"))
        assertTrue(page.contains("if (ev.repeat || pxEspace) return;"))
        assertTrue(page.contains("window.addEventListener('blur', () => { if (pxTenu) pxRelache(); });"))
        assertTrue(page.contains("document.addEventListener('visibilitychange', () => { if (document.hidden && pxTenu) pxRelache(); });"))
    }

    private fun scriptRegle(): String {
        val a = page.indexOf("function pxEspaceVaut(")
        val b = page.indexOf("async function pxAppuie()")
        val c = page.indexOf("function vuMicDb(")
        val d = page.indexOf("/** Draws a microphone meter")
        return page.substring(a, b) + page.substring(c, d)
    }

    @Test fun regles_de_la_barre_d_espace_et_zones_du_vu_metre() {
        assumeTrue(node())
        val js = scriptRegle() + """
const ok = { carnet: true, panneau: true, dialogue: false };
const sp = (o) => Object.assign({ code: 'Space', key: ' ' }, o || {});
const el = (tag, ed) => ({ tagName: tag, isContentEditable: !!ed });
const r = [
  pxEspaceVaut(sp(), el('BODY'), ok), pxEspaceVaut(sp(), el('DIV'), ok),
  pxEspaceVaut(sp(), el('INPUT'), ok), pxEspaceVaut(sp(), el('TEXTAREA'), ok), pxEspaceVaut(sp(), el('SELECT'), ok),
  pxEspaceVaut(sp(), el('DIV', true), ok), pxEspaceVaut(sp(), el('BUTTON'), ok),
  pxEspaceVaut(sp(), el('BODY'), { carnet: false, panneau: true, dialogue: false }),
  pxEspaceVaut(sp(), el('BODY'), { carnet: true, panneau: false, dialogue: false }),
  pxEspaceVaut(sp(), el('BODY'), { carnet: true, panneau: true, dialogue: true }),
  pxEspaceVaut(sp({ ctrlKey: true }), el('BODY'), ok), pxEspaceVaut({ code: 'KeyA', key: 'a' }, el('BODY'), ok),
  vuMicZone(-30), vuMicZone(-12), vuMicZone(-3), vuMicDb(1) === 0, vuMicDb(0)
];
console.log(JSON.stringify(r));
"""
        val f = File.createTempFile("ptt", ".js"); f.writeText(js)
        try {
            val p = ProcessBuilder("node", f.path).redirectErrorStream(true).start()
            val out = p.inputStream.bufferedReader().readText().trim(); p.waitFor()
            assertEquals("[true,true,false,false,false,false,false,false,false,false,false,false,\"ok\",\"warn\",\"danger\",true,-99]", out)
        } finally { f.delete() }
    }

    @Test fun les_fleches_tournent_le_vfo_par_la_route_de_la_molette() {
        assertTrue(page.contains("fetch('api/molette/tourne?poste=1&n=' + k + '&ctx=' + enc(molVue())"))
        assertTrue(page.contains("vfoFlecheVaut(ev, ev.target"))
        assertTrue(page.contains("Math.max(0, 50 - (Date.now() - vfoDernier))"))
        assertTrue(page.contains("← → : VFO"))
        // Arrow keys: not stopped when they are not ours (preventDefault only after the rule says yes).
        assertTrue(page.contains("if (!n) return;\n    ev.preventDefault(); vfoPousse(n);"))
    }

    @Test fun regles_des_fleches() {
        assumeTrue(node())
        val a = page.indexOf("function vfoFlecheVaut("); val b = page.indexOf("/** Arrow steps sent to the knob")
        assertTrue(a > 0 && b > a)
        val js = page.substring(a, b) + """
const ok = { carnet: true, suivi: false, relie: true, dialogue: false, panneau: t => t.id === 'ptx' || t.id === 'ptx-ptt' };
const k = (key, o) => Object.assign({ key }, o || {});
const el = (tag, o) => Object.assign({ tagName: tag }, o || {});
const L = 'ArrowLeft', R = 'ArrowRight';
const r = [
  vfoFlecheVaut(k(L), el('BODY'), ok), vfoFlecheVaut(k(R), el('BODY'), ok), vfoFlecheVaut(k(R, { shiftKey: true }), el('BODY'), ok),
  vfoFlecheVaut(k(L, { shiftKey: true }), el('BODY'), ok),
  vfoFlecheVaut(k(R), el('DIV', { id: 'ptx' }), ok), vfoFlecheVaut(k(R), el('BUTTON', { id: 'ptx-ptt' }), ok),
  vfoFlecheVaut(k(R), el('INPUT'), ok), vfoFlecheVaut(k(R), el('TEXTAREA'), ok), vfoFlecheVaut(k(R), el('SELECT'), ok),
  vfoFlecheVaut(k(R), el('BUTTON'), ok), vfoFlecheVaut(k(R), el('DIV', { isContentEditable: true }), ok), vfoFlecheVaut(k(R), el('CANVAS'), ok),
  vfoFlecheVaut(k(R, { ctrlKey: true }), el('BODY'), ok), vfoFlecheVaut(k(R, { altKey: true }), el('BODY'), ok), vfoFlecheVaut(k(R, { metaKey: true }), el('BODY'), ok),
  vfoFlecheVaut(k(R), el('BODY'), Object.assign({}, ok, { dialogue: true })),
  vfoFlecheVaut(k(R), el('BODY'), Object.assign({}, ok, { relie: false })),
  vfoFlecheVaut(k(R), el('BODY'), Object.assign({}, ok, { carnet: false })),
  vfoFlecheVaut(k(R), el('BODY'), Object.assign({}, ok, { carnet: false, suivi: true })),
  vfoFlecheVaut(k('ArrowUp'), el('BODY'), ok)
];
console.log(JSON.stringify(r));
"""
        val f = File.createTempFile("fleches", ".js"); f.writeText(js)
        try {
            val p = ProcessBuilder("node", f.path).redirectErrorStream(true).start()
            val out = p.inputStream.bufferedReader().readText().trim(); p.waitFor()
            assertEquals("[-1,1,10,-10,1,1,0,0,0,0,0,0,0,0,0,0,0,0,1,0]", out)
        } finally { f.delete() }
    }

    @Test fun le_panneau_garde_sa_hauteur_entre_reception_et_emission() {
        for (r in listOf("#ptx .pw-aff, #ptx .pw-aff:empty", "#ptx .ptx-etat { flex:none; min-width:92px", "#ptx-info { min-height:2.6em; max-height:2.6em", "#tete > #h-tx:not([hidden]) { position:absolute"))
            assertTrue(r, page.contains(r))
    }

    @Test fun les_scripts_de_la_page_restent_valides() {
        assumeTrue(node())
        val scripts = Regex("<script[^>]*>([\\s\\S]*?)</script>").findAll(page).map { it.groupValues[1] }.filter { it.isNotBlank() }.toList()
        assertTrue(scripts.isNotEmpty())
        for ((i, js) in scripts.withIndex()) {
            val f = File.createTempFile("page$i", ".js"); f.writeText(js)
            try {
                val p = ProcessBuilder("node", "--check", f.path).redirectErrorStream(true).start()
                val out = p.inputStream.bufferedReader().readText(); val code = p.waitFor()
                assertEquals("script $i : $out", 0, code)
            } finally { f.delete() }
        }
    }
}

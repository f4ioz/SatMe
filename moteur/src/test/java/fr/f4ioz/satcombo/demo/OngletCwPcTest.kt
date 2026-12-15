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
import org.junit.Test

/** The CW tab: in the Modes workspace, in two languages, and nothing on it transmits by itself. */
class OngletCwPcTest {
    private val page = PagePc.HTML
    private val js = OngletCwPc.JS

    @Test fun l_onglet_est_dans_l_espace_des_modes_a_cote_de_ft8() {
        assertTrue(page.contains("id=\"v-cw\"") && page.contains("data-v=\"cw\""))
        assertTrue("cw" in PagePc.TOUS)
        val b = page.indexOf("data-v=\"ft8\""); val c = page.indexOf("data-v=\"cw\""); val t = page.indexOf("data-v=\"tlm\"")
        assertTrue("l'ordre : FT8, CW, télémesure", b in 1 until c && c < t)
        assertTrue(page.contains("INDICATIF MANQUANT") && page.contains("id=\"cw2-stop\"") && page.contains("data-ca-mode=\"cw\""))
    }

    @Test fun les_textes_sont_en_francais_et_en_anglais() {
        val textes = ApparencePagePc.SOURCE.getJSONObject("textes")
        val src = OngletCwPc.HTML + OngletCwPc.JS
        val cles = Regex("""data-apt[tp]?="(cw_[a-z0-9_]+)"""").findAll(src).map { it.groupValues[1] }.toMutableSet()
        cles += Regex("""cw2T\('([a-z0-9_]+)'""").findAll(src).map { "cw_" + it.groupValues[1] }
        assertTrue(cles.size > 40)
        cles.forEach { k ->
            assertTrue("texte absent : $k", textes.has(k))
            assertTrue("$k fr", textes.getJSONObject(k).getString("fr").isNotBlank())
            assertTrue("$k en", textes.getJSONObject(k).getString("en").isNotBlank())
        }
        val etats = listOf("cw_e_armee", "cw_e_desarmee", "cw_e_emission")
        etats.forEach { assertTrue(it, textes.getJSONObject(it).getString("en") != textes.getJSONObject(it).getString("fr")) }
    }

    @Test fun rien_n_emet_tout_seul_dans_la_page() {
        // The only timer reads; everything that keys goes through the gesture marker, from a click or a key of the operator.
        // Two timers, both only reading: the page's state and the keying read from the rig (the key's own tick sends nothing).
        assertEquals(2, Regex("""setInterval\(""").findAll(js).count())
        assertTrue(js.contains("setInterval(cw2Tic, 1200)") && js.contains("setInterval(cw2CleTic, 700)"))
        val cle = js.substringAfter("async function cw2CleTic()").substringBefore("function cw2CleRend")
        assertFalse(cle.contains("cw2Geste") || cle.contains("cw/tx/") || cle.contains("method: 'POST'"))
        val corps = js.substringAfter("async function cw2Tic()").substringBefore("function cw2Traces")
        assertFalse(corps.contains("cw/tx/envoie") || corps.contains("cw2Geste"))
        assertFalse("plus de route d'armement", js.contains("api/cw/tx/arme") || js.contains("api/cw/tx/desarme") || js.contains("ARMER"))
        // Sending: two places only, the memory's button and the free text's (confirmed).
        assertEquals(2, Regex(Regex.escape("api/cw/tx/envoie")).findAll(js).count())
        assertTrue(js.substringAfter("async function cw2EnvoieMemoire").substringBefore("async function cw2EnvoieLibre").contains("api/cw/tx/envoie?m="))
        // Each is inside a function a button or a key calls, and goes with the marker.
        assertTrue(js.contains("await cw2Geste('api/cw/tx/envoie"))
        assertFalse("pas d'envoi en boucle", js.contains("setTimeout(cw2Envoie") || js.contains("setInterval(cw2Envoie"))
        // The macros keys are the operator's keys: a key = one click on one button.
        assertTrue(js.contains("b.click()"))
        // STOP: a button and Escape (the page's own handler lists the route).
        assertTrue(page.contains("'api/cw/tx/stop'"))
        // The click sends: no box before the free text nor the memory (leaving the simulation keeps its own).
        assertFalse(js.substringAfter("async function cw2EnvoieLibre").substringBefore("function cw2ApresEnvoi").contains("confirm("))
        assertFalse(js.substringAfter("async function cw2EnvoieMemoire").substringBefore("async function cw2EnvoieLibre").contains("confirm("))
        assertTrue(js.contains("msgDemande(cw2T('c_reel'"))
    }

    @Test fun les_modes_de_voie_et_la_simulation_sont_dits() {
        assertTrue(page.contains("id=\"cw2-sim\"") && page.contains("checked"))
        assertTrue(js.contains("cw2Sim(") && js.contains("c_reel"))
    }

    @Test fun la_note_part_de_la_prise_par_le_poste_en_entier_et_se_regle() {
        // Played only once the rig took the message, from that instant; never cut at its start (shifted instead), nothing after 2 s.
        assertTrue(js.contains("msg.depuisPriseMs != null"))
        val side = js.substringAfter("function cw2Side(plan").substringBefore("function cw2SideStop")
        assertTrue(side.contains("ecoule > 2000"))
        assertFalse(side.contains("t + d > now"))
        assertTrue(side.contains("cw2NoteDecalage()"))
        assertTrue(page.contains("id=\"cw2-note-ms\""))
    }
}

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

/** CW transmitting in Facile: the same server routes and guards as the CW tab, nothing of its own, nothing by itself. */
class FacileCwEmissionPcTest {
    private val js = FacileCwEmissionPc.JS
    private val page = PagePc.HTML

    @Test fun le_volet_cw_de_facile_emet_par_les_memes_routes_serveur() {
        assertTrue(page.contains("id=\"fe\"") && page.contains("id=\"fe-stop\"") && page.contains("INDICATIF MANQUANT"))
        assertFalse("l'ancien texte « écoute seulement »", page.contains("Ici on écoute seulement"))
        val adresses = Regex("""['"](api/[a-z0-9/_-]+)""").findAll(js).map { it.groupValues[1].trimEnd('/') }.toSet()
        assertEquals(setOf("api/cw/tx", "api/cw/tx/reglage", "api/cw/tx/stop", "api/cw/tx/envoie"), adresses)
    }

    @Test fun rien_n_part_tout_seul_et_chaque_envoi_est_un_geste_confirme() {
        assertEquals(1, Regex("""setInterval\(""").findAll(js).count()); assertTrue(js.contains("setInterval(feTic, 1200)"))
        val tic = js.substringAfter("async function feTic()").substringBefore("async function feRegle")
        assertFalse(tic.contains("feGeste") || tic.contains("envoie") || tic.contains("arme"))
        assertFalse("plus de route d'armement", js.contains("api/cw/tx/arme") || js.contains("api/cw/tx/desarme") || js.contains("ARMER"))
        assertEquals(2, Regex(Regex.escape("api/cw/tx/envoie")).findAll(js).count())
        // Posts only with the gesture marker, except STOP (always accepted).
        assertEquals(1, Regex("""method: 'POST'""").findAll(js).count() - 1) // feGeste and feStop
        assertTrue(js.contains("'X-SatMe-Geste': 'clic'"))
        // Free text goes at the click (no box); leaving the simulation stays confirmed.
        assertFalse(js.substringAfter("async function feEnvoieLibre").substringBefore("function feApres").contains("confirm("))
        assertFalse(js.substringAfter("async function feEnvoieMemoire").substringBefore("async function feEnvoieLibre").contains("confirm("))
        assertTrue(js.contains("confirm(feT('c_reel'"))
        // The simulation is ticked by default.
        assertTrue(FacileCwEmissionPc.HTML.contains("id=\"fe-sim\"") && FacileCwEmissionPc.HTML.contains("checked"))
        // Echap is the page's own handler, which lists every STOP (the automatic APRS's included).
        assertTrue(page.contains("'api/cw/tx/stop', 'api/eme/tx?action=stop'") && page.contains("'api/aprs/auto?arret=1'"))
    }

    @Test fun deux_langues_pour_l_etat_et_les_boutons() {
        val textes = ApparencePagePc.SOURCE.getJSONObject("textes")
        val src = FacileCwEmissionPc.HTML + FacileCwEmissionPc.JS
        val cles = Regex("""data-apt="(fe_[a-z0-9_]+)"""").findAll(src).map { it.groupValues[1] }.toMutableSet()
        cles += Regex("""feT\('([a-z0-9_]+)'""").findAll(src).map { "fe_" + it.groupValues[1] }
        assertTrue(cles.size > 15)
        cles.forEach { k -> assertTrue(k, textes.has(k)); assertTrue(k, textes.getJSONObject(k).getString("en").isNotBlank()) }
        assertTrue(textes.getJSONObject("fe_e_desarmee").getString("en") != textes.getJSONObject("fe_e_desarmee").getString("fr"))
        assertFalse(textes.has("fd_cw_tx"))
    }
}

/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.demo

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LibererCarteSonTest {
    private val page = PagePc.HTML

    @Test fun connecter_et_deconnecter_comme_le_poste_hors_du_bloc_cache_sans_poste() {
        val carte = page.substringAfter("<div class=\"carte\" id=\"sp-carte\"").substringBefore("<div class=\"sp-2\">")
        assertTrue(carte.contains("id=\"sp-pastille\" class=\"pastille coupe\""))
        assertTrue(carte.contains("class=\"primaire\" id=\"sp-co\" data-marche=\"sonposte\" onclick=\"spConnecte()\""))
        assertTrue(carte.contains("id=\"sp-deco\" class=\"arret\" data-arret=\"sonposte\" hidden onclick=\"spLibere()\""))
        assertFalse(carte.contains("sp-act"))
    }

    @Test fun l_etat_est_rendu_avant_le_mode_memoire() {
        val f = page.substringAfter("function spRend() {").substringBefore("\n}")
        assertTrue(f.indexOf("spCoRend()") in 0 until f.indexOf("const mem = spMemoire()"))
        assertTrue(page.contains("etatMarche('sonposte', on, 'sp-pastille')"))
    }

    @Test fun le_bandeau_son_ne_pilote_plus_la_carte() {
        val f = page.substringAfter("function hsPopRend() {").substringBefore("\n}")
        assertFalse(f.contains("data-src="))
        assertFalse(f.contains("hsRepare()"))
    }

    @Test fun il_arrete_l_ecoute_puis_demande_au_serveur() {
        val f = page.substringAfter("async function spLibere() {").substringBefore("\n}")
        assertTrue(f.indexOf("arreteEcoute()") in 0 until f.indexOf("post('api/son/libere')"))
        assertTrue(f.contains("g('sp-libre')"))
    }
}

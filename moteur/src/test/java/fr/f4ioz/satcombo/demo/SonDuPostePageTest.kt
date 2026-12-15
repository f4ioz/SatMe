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

/** « Son du poste »: one section for the input (the Son chip's source) and the output (the rig's card), the same stored keys. */
class SonDuPostePageTest {
    private val html = PagePc.HTML

    @Test fun la_section_est_dans_reglages_poste_et_rotor() {
        assertTrue(html.contains("id=\"sp-carte\""))
        assertTrue(html.contains("cartes: ['Poste', 'Son du poste',"))
        assertTrue(html.contains("id=\"sp-entree\"") && html.contains("id=\"sp-meme\"") && html.contains("id=\"sp-vu\"") && html.contains("id=\"sp-ecoute\""))
        assertTrue("Place réservée aux menus du poste", html.contains("id=\"sp-menus-poste\" data-place=\"menus-poste\""))
    }

    @Test fun la_sortie_garde_son_identifiant_et_donc_sa_cle_carte() {
        assertEquals(1, Regex("id=\"ptxr-carte-son\"").findAll(html).count())
        assertTrue(html.indexOf("id=\"ptxr-carte-son\"") > html.indexOf("id=\"sp-carte\""))
        assertTrue(html.contains("onchange=\"spSortie(this.value)\"") && html.contains("pxRegle('carte=' + enc(nom))"))
        assertTrue(html.contains("Régler dans Son du poste"))
    }

    @Test fun le_choix_af_fi_est_dans_son_du_poste_et_plus_dans_poste() {
        val son = html.indexOf("id=\"sp-carte\"")
        val choix = html.indexOf("id=\"cat-son-fi\"")
        assertEquals(1, Regex("id=\"cat-son-fi\"").findAll(html).count())
        assertTrue("sous Entrée, dans la carte Son du poste", choix > html.indexOf("id=\"sp-entree\"") && choix > son)
        assertTrue("avant les menus lus au poste", choix < html.indexOf("id=\"sp-menus-poste\""))
        assertTrue(html.contains("Ce que le poste envoie") && html.contains("FI (12 kHz, démodulée par SatMe)"))
        // La carte Poste n'a plus qu'une ligne de lecture.
        assertTrue(html.indexOf("id=\"cat-son-lecture\"") < son)
        assertTrue(html.contains("régler dans Son du poste"))
        // Même clé, même appel serveur.
        assertTrue(html.contains("api/icomreseau/reglage?sonFi="))
    }

    @Test fun la_puce_ne_choisit_plus_la_carte() {
        assertTrue(html.contains("Connecter, déconnecter, régler : Réglages › Poste › Son du poste"))
        assertFalse("plus de liste de cartes dans la puce", html.contains("// Each card by its name, the receiver, and stop."))
    }

    @Test fun un_seul_bloc_de_son_dans_la_page() {
        assertFalse("l'ancien bloc est supprimé", html.contains("Carte son de ce poste"))
        assertFalse(html.contains("id=\"cat-assoc\"") || html.contains("id=\"ca-entree\"") || html.contains("onclick=\"catAssocie()\""))
        assertEquals(1, Regex("id=\"sp-carte\"").findAll(html).count())
        assertTrue(html.contains("id=\"sp-titre-poste\"") && html.contains("Retenu pour ce poste ✓") && html.contains("<summary>Autres postes</summary>"))
        assertTrue("la mémoire reste appelée par Son du poste", html.contains("api/poste/son?modele="))
    }

    // ---- One place per gesture (lot « son et décodeurs »).
    private val ongletSon = html.substring(html.indexOf("id=\"v-son\""), html.indexOf("id=\"v-sstv\""))

    @Test fun l_onglet_son_montre_l_etat_et_renvoie_a_son_du_poste() {
        assertTrue(ongletSon.contains("id=\"s-pastille\"") && ongletSon.contains("id=\"s-vers-sp\" onclick=\"spOuvre()\""))
        // Démarrer / Arrêter : seulement pour la page servie par le téléphone (pas de Son du poste), cachés sinon.
        val tel = ongletSon.indexOf("<span id=\"s-tel\" hidden>")
        assertTrue(tel > 0)
        assertFalse(ongletSon.substring(0, tel).contains("carteSon("))
        assertTrue(ongletSon.indexOf("data-marche=\"son\"") > tel && ongletSon.indexOf("data-arret=\"son\"") > tel)
        assertTrue(html.contains("['s-tel', 's-tel-dec'].forEach") && html.contains("if (!window.SATME_TELEPHONE) return;"))
    }

    @Test fun les_decodeurs_se_lancent_dans_la_tuile_a_l_ecoute_partagee() {
        assertEquals("la même tuile dans Suivi et dans Son", 2, Regex("class=\"carte ec-tuile\"").findAll(html).count())
        assertTrue(html.indexOf("id=\"st-ecoute\"") < html.indexOf("id=\"v-son\"") && ongletSon.contains("id=\"so-ecoute\""))
        assertTrue(html.contains("function ecBascule(d, on)") && html.contains("function ecQui(s, court)"))
        assertFalse("l'ancienne tuile en lecture seule", html.contains("function steRend()") || html.contains("id=\"ste-decs\""))
        // Les cases de l'onglet Son ne restent que pour le téléphone, cachées sur le PC.
        val dec = ongletSon.indexOf("<div id=\"s-tel-dec\" hidden>")
        assertTrue(dec > 0 && ongletSon.indexOf("id=\"s-aprs\"") > dec && ongletSon.indexOf("id=\"s-sstv\"") > dec)
    }

    @Test fun couper_a_la_fin_du_passage_n_existe_que_dans_l_onglet_son() {
        assertTrue(ongletSon.contains("class=\"rec-los\""))
        assertEquals("une seule case dans toute la page", 1, Regex("class=\"rec-los\"").findAll(html).count())
    }

    @Test fun la_puce_son_et_l_onglet_sstv_montrent_l_etat_sans_piloter_les_decodeurs() {
        // The header's chip: who listens, and the way to the tile; no decoder switch of its own.
        val pop = html.substring(html.indexOf("id=\"hs-pop\""), html.indexOf("id=\"hs-passage\""))
        assertTrue(pop.contains("id=\"hs-qui\"") && pop.contains("vue('son')"))
        assertFalse(pop.contains("data-d=\"SSTV\"") || html.contains("g('hs-decs').addEventListener"))
        // The SSTV tab: the state in words, no second tick box.
        assertFalse(html.contains("type=\"checkbox\" id=\"sstv-actif\""))
        assertTrue(html.contains("<b id=\"sstv-actif\">") && html.contains("txt('sstv-actif', S.sstv ?"))
    }

    @Test fun le_script_de_la_tuile_n_est_pas_pris_par_l_enveloppe_du_telephone() {
        // PagesPcTelephone remplace chaque « <script> » nu : celui de la tuile porte un identifiant.
        assertTrue(html.contains("<script id=\"son-ecoute\">"))
        assertEquals(1, Regex("<script>").findAll(html).count())
    }
}

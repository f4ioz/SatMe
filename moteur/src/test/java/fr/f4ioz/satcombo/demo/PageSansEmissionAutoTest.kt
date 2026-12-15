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

/** The page of SatMe-PC: no APRS beacon, no position unless chosen; FT8/FT4 and APRS automatic transmitting by their own « Émission automatique » box, unticked at the start, no unlocking step. */
class PageSansEmissionAutoTest {

    private val page = PagePc.HTML

    @Test fun plus_de_balise_ni_de_sequence_automatique_dans_la_page() {
        for (mort in listOf("kiss-balise", "kiss-floue", "f8tx-chien", "leoBalise", "leo-bal-", "Séq. auto", "Balise ISS pour ce passage",
            "Armer pour ce passage", "se répète jusqu")) assertFalse(mort, page.contains(mort))
    }

    @Test fun la_position_est_aucune_par_defaut_pour_chaque_trame() {
        for (id in listOf("kiss-pos", "leo-aprs-pos")) {
            val i = page.indexOf("id=\"$id\"")
            assertTrue(id, i > 0)
            val select = page.substring(i, page.indexOf("</select>", i))
            assertTrue(id, select.contains("<option value=\"aucune\" selected>"))
            assertTrue(id, select.contains("value=\"floue\"") && select.contains("value=\"exacte\""))
        }
        // The choice goes back to « aucune » after each frame.
        assertTrue(page.contains("g('kiss-pos').value = 'aucune'"))
        assertTrue(page.contains("g('leo-aprs-pos').value = 'aucune'"))
    }

    @Test fun l_emission_kiss_ne_demande_plus_d_armement_et_marque_le_geste() {
        assertFalse(page.contains("kArme()") || page.contains("kiss-arme-mot") || page.contains("taper ARMER"))
        assertTrue(page.contains("X-SatMe-Geste"))
        assertTrue(page.contains("un clic, une trame") || page.contains("Un clic, une trame"))
    }

    @Test fun l_emission_automatique_ft8_ft4_a_sa_propre_case_decochee_sans_deverrouillage_et_ses_options_cachees() {
        val i = page.indexOf("id=\"f8tx-dev\"")
        assertTrue(i > 0)
        val balise = page.substring(page.lastIndexOf("<input", i), page.indexOf(">", i))
        assertFalse(balise, Regex("\\schecked([\\s>=]|$)").containsMatchIn(balise))
        // Its options are hidden until the box is ticked, and every automatic setting goes through the server.
        // The advanced options are folded away (a <details>), the one visible switch is « Dérouler automatiquement ».
        assertTrue(page.contains("<details id=\"f8tx-auto-opts\">") && page.contains("Dérouler automatiquement"))
        for (cle in listOf("'auto='", "'ar='", "'ae='", "'cqr='", "guet=", "tune=1")) assertTrue(cle, page.contains(cle))
        // No unlocking step left on the page: no general switch, no unlock at start-up, no watch, no word to type.
        for (mort in listOf("Déverrouiller l'émission", "Tout déverrouiller", "toutBascule", "api/emission/tout", "f8tx-dev-dem", "f8tx-veille", "id=\"h-tout\"", "tout-case", "txAide"))
            assertFalse(mort, page.contains(mort))
    }

    @Test fun la_carte_ft8_ft4_montre_qui_m_appelle_l_echo_le_los_et_une_vue_simple() {
        for (cle in listOf("id=\"f8tx-moi\"", "f8tx-echo", "f8tx-los", "f8txBasculeSimple", "f8txDx()", "appelle=", "e.altKey")) assertTrue(cle, page.contains(cle))
    }

    @Test fun l_onglet_aprs_a_sa_carte_d_emission_qui_ne_part_que_sur_clic() {
        for (cle in listOf("id=\"ae-carte\"", "api/aprs/emission", "aeEmet()", "ANSRVR", "APRSPH", "numéroté (accusé)")) assertTrue(cle, page.contains(cle))
        // It sends through the way that is there (their own guards), by one click: no timer calls the send.
        assertFalse(page.contains("setInterval(aeEmet"))
        assertFalse(page.contains("setTimeout(aeEmet"))
    }

    @Test fun l_aprs_automatique_a_sa_propre_case_decochee_et_ses_options_cachees() {
        val i = page.indexOf("id=\"aa-dev\"")
        assertTrue(i > 0)
        val balise = page.substring(page.lastIndexOf("<input", i), page.indexOf(">", i))
        assertFalse(balise, Regex("\\schecked([\\s>=]|$)").containsMatchIn(balise))
        assertTrue(page.contains("id=\"aa-opts\" hidden"))
        for (cle in listOf("api/aprs/auto", "'marche='", "'ack='", "'jeudi='", "arret=1")) assertTrue(cle, page.contains(cle))
        assertFalse(page.contains("aa-veille") || page.contains("deverrouille="))
    }
}

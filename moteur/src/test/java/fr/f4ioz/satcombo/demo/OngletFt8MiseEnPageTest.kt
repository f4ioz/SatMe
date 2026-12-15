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

/**
 * The FT8/FT4 tab's layout: the transmit card in tabs (Messages · Automatique · Réglages son), what must always be in sight kept outside
 * the tabs, the automatic transmission's lock left as it was (unticked, its options hidden) and its tab red as soon as it is unlocked.
 */
class OngletFt8MiseEnPageTest {
    private val page = PagePc.HTML

    @Test fun les_trois_onglets_et_leurs_panneaux_existent() {
        for (id in listOf("f8tx-o-msg", "f8tx-o-auto", "f8tx-o-son", "f8tx-p-msg", "f8tx-auto", "f8tx-reglages")) assertTrue(id, page.contains("id=\"$id\""))
        assertTrue(page.contains("role=\"tablist\"") && page.contains("f8txOnglet('auto')") && page.contains("satme-f8tx-onglet"))
        // Only the messages panel is shown at first; the other two wait for their tab.
        assertTrue(page.contains("id=\"f8tx-auto\" role=\"tabpanel\" aria-labelledby=\"f8tx-o-auto\" hidden"))
        assertTrue(page.contains("id=\"f8tx-reglages\" role=\"tabpanel\" aria-labelledby=\"f8tx-o-son\" hidden"))
    }

    @Test fun l_arret_le_contact_a_noter_et_l_etat_restent_hors_des_onglets() {
        val corps = page.indexOf("class=\"f8tx-corps\"")
        assertTrue(corps > 0)
        for (id in listOf("f8tx-stop", "f8tx-statut", "f8tx-noter", "f8tx-cq", "f8tx-actif")) {
            val i = page.indexOf("id=\"$id\"")
            assertTrue(id, i in 1 until corps)
        }
        // Échap still stops every transmission, on whatever tab.
        assertTrue(page.contains("f8txArret()"))
    }

    @Test fun la_case_emission_automatique_reste_decochee_dans_son_onglet_et_l_onglet_rougit_quand_elle_est_cochee() {
        val corps = page.indexOf("class=\"f8tx-corps\"")
        val i = page.indexOf("id=\"f8tx-dev\"")
        assertTrue(i > corps)
        val balise = page.substring(page.lastIndexOf("<input", i), page.indexOf(">", i))
        assertFalse(balise, Regex("\\schecked([\\s>=]|$)").containsMatchIn(balise))
        assertTrue(page.contains("<details id=\"f8tx-auto-opts\">"))
        // The tab shows the running state by itself, opened or not.
        assertTrue(page.contains("oa.classList.toggle('actif-tx', auto && !A.pause)") && page.contains(".f8tx-onglets button.actif-tx"))
    }

    @Test fun la_mise_en_page_ne_coche_jamais_la_case() {
        val js = Ft8EmissionJs.CODE
        assertFalse(js.contains("f8tx-dev').checked = true"))
        assertTrue(js.contains("g('f8tx-dev').checked = auto"))
    }

    @Test fun l_onglet_contact_est_le_premier_et_porte_le_contact_et_la_file() {
        val corps = page.indexOf("class=\"f8tx-corps\"")
        val pan = page.indexOf("id=\"f8tx-p-contact\"")
        assertTrue(pan > corps)
        assertTrue(page.indexOf("id=\"f8tx-o-contact\"") < page.indexOf("id=\"f8tx-o-msg\""))
        assertTrue(pan < page.indexOf("id=\"f8tx-p-msg\""))
        for (id in listOf("f8tx-qso", "f8tx-moi", "f8q-carte", "f8q-pile", "f8q-lignes")) assertTrue(id, page.indexOf("id=\"$id\"") in pan until page.indexOf("id=\"f8tx-p-msg\""))
        assertTrue(Ft8EmissionJs.CODE.contains("contact: 'f8tx-p-contact'") && Ft8EmissionJs.CODE.contains("f8txContactAuto(X)") && Ft8EmissionJs.CODE.contains("> 20000"))
    }

    @Test fun une_seule_ligne_d_etat_et_deux_blocs_replies() {
        assertEquals(1, Regex("class=\"petit f8tx-etat\"").findAll(page).count())
        assertFalse(page.contains("<div class=\"f8tx-barre\" id=\"f8tx-barre\" hidden></div>\n  </section>"))
        for (id in listOf("f8tx-d-station", "f8tx-d-freq")) assertTrue(id, page.contains("<details class=\"ftv-bloc f8tx-detail f8tx-repli\" id=\"$id\""))
        assertTrue(Ft8EmissionJs.CODE.contains("satme-f8tx-d-"))
        assertEquals(1, Regex("class=\"carte f8-tete\"").findAll(page).count())
        assertFalse(page.contains("f8-ligne2\">"))
    }
}

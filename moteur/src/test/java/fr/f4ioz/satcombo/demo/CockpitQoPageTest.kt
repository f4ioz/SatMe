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

/** The QO-100 cockpit's column on one screen, and the small scrollbars removed (CockpitQoPagePc). */
class CockpitQoPageTest {
    private val page = PagePc.HTML

    @Test fun le_bloc_est_dans_la_vue_qo100_une_seule_fois() {
        val debut = page.indexOf("id=\"v-qo100\""); val fin = page.indexOf("id=\"v-montage\"")
        assertTrue(debut in 1 until fin)
        assertEquals(1, Regex("QO-100 cockpit: the right column on one screen").findAll(page).count())
        assertTrue(page.indexOf("QO-100 cockpit: the right column on one screen") in debut until fin)
        // The page's own script stays the only bare one (PagesPcTelephone replaces each bare « <script> »).
        assertTrue(page.contains("<script id=\"tqc-colonne\">"))
        assertEquals(1, Regex("<script>").findAll(page).count())
    }

    @Test fun le_pliage_ne_demande_rien_au_serveur_et_n_emet_rien() {
        val s = CockpitQoPagePc.SCRIPT
        for (interdit in listOf("post(", "fetch(", "api/", "ptt", "PTT.click", ".click()")) assertFalse(interdit, s.contains(interdit))
    }

    @Test fun un_panneau_qui_emet_n_est_jamais_replie() {
        val s = CockpitQoPagePc.SCRIPT
        assertTrue(s.contains("function plie(k) { return !emet(k) &&"))
        assertTrue(s.contains("PX.emet") && s.contains("BX.emet"))
        // Folded by itself: never the card that holds the keyboard, nor the one just opened.
        assertTrue(s.contains("k !== dernier") && s.contains("e.contains(a)"))
    }

    @Test fun les_cartes_de_la_colonne_et_la_saisie_du_carnet_sont_la() {
        for (id in listOf("tq-carnet-slot", "ptx-slot-qo", "btx", "vara-carte", "c-saisie")) assertTrue(id, page.contains("id=\"$id\""))
        assertTrue(page.contains("tqcOuvre('c-saisie')"))
    }

    @Test fun plus_d_ascenseur_minuscule_ni_de_texte_de_chantier() {
        assertFalse(OngletHamDrmPc.CSS.contains("max-height:84px"))
        assertFalse(OngletSked.CSS.contains("max-height:126px"))
        assertFalse(page.contains("Planning de démo : tous les passages possibles dans une fenêtre, à remettre"))
        assertTrue(page.contains("class=\"dq-plus\""))
    }
}

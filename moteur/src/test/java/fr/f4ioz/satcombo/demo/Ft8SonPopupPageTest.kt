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

/** The sound sent on the FT8/FT4 card: the compact bargraph on the one status line, the Son tab, the « Réglage du son d'émission » dialog. */
class Ft8SonPopupPageTest {
    private val page = PagePc.HTML
    private val js = Ft8EmissionJs.CODE

    @Test fun le_bargraphe_compact_est_dans_la_ligne_d_etat_sans_ligne_de_plus() {
        val etat = page.indexOf("class=\"petit f8tx-etat\"")
        val fin = page.indexOf("</div>", etat)
        val i = page.indexOf("id=\"f8niv\"")
        assertTrue(i in etat until fin)
        assertEquals(1, Regex("class=\"petit f8tx-etat\"").findAll(page).count())
        // No span inside it: the status line's « · » separators apply to spans only.
        val b = page.substring(i, page.indexOf("</span>", i))
        assertFalse(b, b.contains("<span"))
    }

    @Test fun zones_de_couleur_par_variables_du_theme() {
        val css = Ft8EmissionJs.CSS
        for (v in listOf("--niv-bon:var(--vert)", "--niv-fort:var(--ambre)", "--niv-trop:var(--rose)", "--niv-fond:var(--s3)")) assertTrue(v, css.contains(v))
        assertFalse(Regex("\\.f8niv[^{]*\\{[^}]*#[0-9A-Fa-f]{3,6}").containsMatchIn(css))
    }

    @Test fun le_dialogue_a_stop_verifier_tester_remettre() {
        for (id in listOf("f8son-dlg", "f8son-stop", "f8son-test", "f8son-remet", "f8son-liste", "f8son-journal", "f8niv-d", "f8niv-t", "f8son-ouvre")) assertTrue(id, page.contains("id=\"$id\""))
        assertTrue(page.contains("<dialog class=\"f8son\" id=\"f8son-dlg\""))
        assertTrue(page.indexOf("id=\"f8son-ouvre\"") < page.indexOf("class=\"f8tx-corps\""))
    }

    @Test fun l_emission_seulement_apres_confirmation_et_la_verification_ne_fait_que_lire() {
        val teste = js.substring(js.indexOf("function f8sonTeste()"), js.indexOf("function f8sonCorrige("))
        assertTrue(teste.indexOf("confirm(") in 0 until teste.indexOf("testeSon=1"))
        assertTrue(js.contains("function f8sonVerifie() { f8txPost('verifieSon=1'); }"))
        // Opening the dialog reads, it never keys.
        val ouvre = js.substring(js.indexOf("function f8sonOuvre()"), js.indexOf("function f8sonFerme()"))
        assertFalse(ouvre.contains("testeSon")); assertFalse(ouvre.contains("tune"))
        // The dialog sits in the FT8 view: opened from Réglages that view is hidden, so it moves to <body> first.
        assertTrue(ouvre.indexOf("document.body.appendChild(d)") in 0 until ouvre.indexOf("showModal()"))
        // Échap stops the test as it stops everything on the air, inside the sound window too; the box merely ticked is no reason (14/12).
        val echap = js.substring(js.indexOf("function f8txEchapArrete("), js.indexOf("document.addEventListener('keydown', e => { if (f8txEchapArrete("))
        assertTrue(echap.contains("X.sonTx.testSon.actif") && echap.contains("if (document.querySelector('dialog[open]')) return reglage;"))
        assertFalse(echap.contains("auto"))
    }

    @Test fun le_niveau_n_est_demande_que_pendant_une_emission() {
        val tic = js.substring(js.indexOf("async function f8nivTic()"), js.indexOf("setInterval(f8nivTic, 100);"))
        assertTrue(tic.contains("if (!actif && !F8NIV) return;"))
        assertTrue(tic.contains("api/ft8/tx?niv=1"))
    }
}

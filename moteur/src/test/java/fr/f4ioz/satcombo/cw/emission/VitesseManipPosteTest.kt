/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.cw.emission

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VitesseManipPosteTest {
    @Test fun a_la_connexion_la_vitesse_est_ecrite() = assertTrue(VitesseManipPoste.aEcrire(true, 20, null))
    @Test fun la_meme_vitesse_n_est_pas_reecrite() = assertFalse(VitesseManipPoste.aEcrire(true, 20, 20))
    @Test fun un_changement_de_l_operateur_est_ecrit() = assertTrue(VitesseManipPoste.aEcrire(true, 25, 20))
    @Test fun une_vitesse_hors_bornes_est_comparee_une_fois_bornee() {
        assertFalse(VitesseManipPoste.aEcrire(true, 90, RegleCw.WPM_MAX))
        assertTrue(VitesseManipPoste.aEcrire(true, 90, 20))
    }
    @Test fun manipulateur_desactive_rien_n_est_ecrit() {
        assertFalse(VitesseManipPoste.aEcrire(false, 20, null))
        assertFalse(VitesseManipPoste.aEcrire(false, 25, 20))
    }
}

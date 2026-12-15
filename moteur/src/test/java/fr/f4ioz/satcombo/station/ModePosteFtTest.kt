/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.station

import fr.f4ioz.satcombo.station.ModePosteFt.Action
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ModePosteFtTest {
    private fun d(lineaire: Boolean = true, pilote: Boolean = true, emission: Boolean = false, tenue: Boolean = false,
                  descente: String? = "USB", montee: String? = "LSB") =
        ModePosteFt.auDemarrage(lineaire, pilote, emission, tenue, descente, montee, "USB", "FT4")

    @Test fun rien_quand_rien_n_est_en_cw_ou_hors_transpondeur_lineaire() {
        assertEquals(Action.RIEN, d().action)
        assertEquals(Action.RIEN, d(descente = "USB-D", montee = null).action)
        assertEquals(Action.RIEN, d(lineaire = false, descente = "CW", tenue = true).action)
    }

    @Test fun remis_quand_satme_pilote() {
        assertEquals(ModePosteFt.Decision(Action.REMET, "poste remis en USB pour le FT4"), d(tenue = true))
        assertEquals(Action.REMET, d(montee = "CW").action)
        assertEquals(Action.REMET, d(descente = "CW-R").action)
    }

    @Test fun rien_d_ecrit_pendant_une_emission_ni_quand_l_operateur_tient_le_poste() {
        val e = d(emission = true, tenue = true)
        assertEquals(Action.AVERTIT, e.action); assertTrue(e.texte!!, e.texte!!.startsWith("le poste émet"))
        val m = d(pilote = false, descente = "CW")
        assertEquals(Action.AVERTIT, m.action)
        assertEquals("le poste est en CW (filtre CW : le FT4/FT8 ne passe pas) : repasse-le en USB, ou rends la main au pilote", m.texte)
    }

    @Test fun avertissement_seulement_quand_le_decodeur_tourne_et_que_le_poste_reste_en_cw() {
        assertNull(ModePosteFt.avertissement(false, true, true, "CW", null, "USB"))
        assertNull(ModePosteFt.avertissement(true, true, false, "USB-D", "LSB", "USB"))
        assertNull(ModePosteFt.avertissement(true, false, true, "CW", null, "USB"))
        assertTrue(ModePosteFt.avertissement(true, true, true, "USB", null, "USB")!!.startsWith("la montée est tenue en CW"))
        assertTrue(ModePosteFt.avertissement(true, true, false, "USB", "CW", "USB")!!.startsWith("la montée du poste est en CW"))
    }
}

/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class ReposPasseBandeTest {
    private val bas = 435_640_000L - 30_000L
    private val haut = 435_640_000L + 30_000L

    @Test fun un_decalage_part_du_milieu_quand_le_repos_est_inconnu() {
        assertEquals(435_642_500L, ReposPasseBande.deplace(bas, haut, null, 2_500L))
    }

    @Test fun un_decalage_part_de_la_ou_il_est_et_reste_dans_la_bande() {
        assertEquals(haut, ReposPasseBande.deplace(bas, haut, haut - 100L, 5_000L))
        assertEquals(bas, ReposPasseBande.deplace(bas, haut, bas + 100L, -5_000L))
    }

    @Test fun un_accord_absolu_ne_s_empile_pas_sur_l_ancien_repos() {
        // Whatever the rest was, the slider's target is where it lands (clamped to the edges).
        assertEquals(435_650_000L, ReposPasseBande.vers(bas, haut, 435_650_000L))
        assertEquals(haut, ReposPasseBande.vers(bas, haut, 500_000_000L))
        assertEquals(bas, ReposPasseBande.vers(bas, haut, 1L))
    }

    @Test fun la_montee_suit_le_repos_dans_le_meme_sens_ou_a_l_envers() {
        val ulBas = 145_900_000L; val ulHaut = 145_960_000L
        val r = ReposPasseBande.vers(bas, haut, bas + 15_000L)   // a quarter of the way up
        val normal = Doppler.transponderUplinkRest(r, bas, haut, ulBas, ulHaut, invert = false)
        val inverse = Doppler.transponderUplinkRest(r, bas, haut, ulBas, ulHaut, invert = true)
        assertEquals(ulBas + 15_000L, normal)
        assertEquals(ulHaut - 15_000L, inverse)
        // One more kHz up on the downlink: the uplink goes the same way (normal) or the other way (inverting).
        val r2 = ReposPasseBande.deplace(bas, haut, r, 1_000L)
        assertEquals(normal + 1_000L, Doppler.transponderUplinkRest(r2, bas, haut, ulBas, ulHaut, invert = false))
        assertEquals(inverse - 1_000L, Doppler.transponderUplinkRest(r2, bas, haut, ulBas, ulHaut, invert = true))
    }
}

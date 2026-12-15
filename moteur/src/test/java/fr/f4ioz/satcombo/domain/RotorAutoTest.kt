/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.domain

import fr.f4ioz.satcombo.domain.RotorAuto.Decision
import org.junit.Assert.assertEquals
import org.junit.Test

class RotorAutoTest {
    private fun d(case: Boolean = true, conf: Boolean = true, co: Boolean = false, cours: Boolean = false, echec: Long = 0, now: Long = 1_000_000) =
        RotorAuto.decide(case, conf, co, cours, echec, now)

    @Test fun connecte_quand_regle_et_pas_connecte() = assertEquals(Decision.CONNECTER, d())
    @Test fun case_decochee_ne_fait_rien() = assertEquals(Decision.CASE_DECOCHEE, d(case = false))
    @Test fun non_configure_ne_fait_rien() = assertEquals(Decision.NON_CONFIGURE, d(conf = false))
    @Test fun deja_connecte_ne_fait_rien() = assertEquals(Decision.DEJA_CONNECTE, d(co = true))
    @Test fun connexion_en_cours_pas_de_doublon() = assertEquals(Decision.EN_COURS, d(cours = true))
    @Test fun pas_de_boucle_apres_echec() {
        assertEquals(Decision.PAUSE, d(echec = 990_000, now = 1_000_000))
        assertEquals(Decision.CONNECTER, d(echec = 900_000, now = 1_000_000))
    }
}

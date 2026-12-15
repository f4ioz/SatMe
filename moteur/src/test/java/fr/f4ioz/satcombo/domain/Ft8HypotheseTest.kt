/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Ft8HypotheseTest {
    private val aos = 1_797_149_340_000L
    private val los = 1_797_151_680_000L

    @Test fun pendant_le_passage_et_peu_apres_le_dernier_message_lu() {
        val lu = los - 60_000L
        assertTrue(Ft8Hypothese.permise(lu + 7_500L, true, lu, "RS-44", aos, los))
        assertTrue(Ft8Hypothese.permise(lu + 9 * 7_500L, true, lu, "RS-44", aos, los))
        assertFalse("au-delà de 8 créneaux", Ft8Hypothese.permise(lu + 10 * 7_500L, true, lu, "RS-44", aos, los))
        assertFalse("rien lu par le code", Ft8Hypothese.permise(lu, true, null, "RS-44", aos, los))
    }

    @Test fun jamais_apres_le_los_ni_sans_passage_connu() {
        assertTrue(Ft8Hypothese.passageOuvert(los + 7_500L, true, "RS-44", aos, los))
        assertFalse(Ft8Hypothese.passageOuvert(los + 7_501L, true, "RS-44", aos, los))
        assertFalse(Ft8Hypothese.passageOuvert(aos - 1L, true, "RS-44", aos, los))
        assertFalse(Ft8Hypothese.passageOuvert(aos, true, "RS-44", null, null))
        // The next pass already announced: still not now.
        assertFalse(Ft8Hypothese.passageOuvert(los + 3_600_000L, false, "RS-44", los + 5_000_000L, los + 6_000_000L))
    }

    @Test fun en_terrestre_et_sur_qo100_la_borne_en_temps_seule() {
        assertTrue(Ft8Hypothese.passageOuvert(los + 3_600_000L, false, null, null, null))
        assertTrue(Ft8Hypothese.passageOuvert(los + 3_600_000L, true, "QO-100", null, null))
        val lu = los + 3_600_000L
        assertTrue(Ft8Hypothese.permise(lu + 8 * 15_000L, false, lu, null, null, null))
        assertFalse(Ft8Hypothese.permise(lu + 10 * 15_000L, false, lu, null, null, null))
    }
}

/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.data.SatPass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PassagesPrioritairesTest {
    private fun p(cat: Int, aos: Long) = SatPass("S$cat", cat, aos, aos + 600_000L, 40.0, 0.0, 0.0, false, false)

    @Test fun les_passages_des_favoris_restent_meme_loin_dans_la_journee() {
        // 1000 passes of other satellites, one every minute, and a favourite's pass at the end of the day.
        val autres = (0 until 1000).map { p(1000 + it, it * 60_000L) }
        val fav = p(44909, 20 * 3_600_000L)
        val l = JsonPc.gardePrioritaires(autres + fav, 300) { it.catalogNumber == 44909 }
        assertEquals(300, l.size)
        assertTrue(l.contains(fav))
        assertEquals(l.sortedBy { it.aosEpochMs }, l)
        // The soonest of the others fill the rest.
        assertEquals(299, l.count { it.catalogNumber != 44909 && it.aosEpochMs < 299 * 60_000L })
    }

    @Test fun peu_de_passages_rien_n_est_retire_et_trop_de_favoris_tous_gardes() {
        val peu = (0 until 10).map { p(it, it * 1000L) }
        assertEquals(peu, JsonPc.gardePrioritaires(peu, 300) { false })
        val tous = (0 until 400).map { p(it, it * 1000L) }
        assertEquals(400, JsonPc.gardePrioritaires(tous, 300) { true }.size)
    }
}

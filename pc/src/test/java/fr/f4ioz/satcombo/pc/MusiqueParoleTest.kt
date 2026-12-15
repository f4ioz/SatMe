/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.i18n.EN
import fr.f4ioz.satcombo.i18n.FR
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The music in full where there is no speech, lowered under it: the zones, the mix, the words. */
class MusiqueParoleTest {
    @Test fun les_zones_viennent_des_repliques_puis_des_voix_puis_de_la_phonie() {
        val z = MusiqueFilmPc.zonesParole(listOf(10_000L..12_000L, 12_500L..14_000L, 30_000L..31_000L), listOf(50_000L..51_000L), listOf(0L..90_000L))
        assertEquals(3, z.size)
        assertEquals(9_400L..14_600L, z[0])
        assertEquals(listOf(0L..90_000L).map { (it.first - 600)..(it.last + 600) }, MusiqueFilmPc.zonesParole(emptyList(), emptyList(), listOf(0L..90_000L)))
        assertTrue(MusiqueFilmPc.zonesParole(emptyList(), emptyList(), emptyList()).isEmpty())
    }

    @Test fun la_musique_est_pleine_hors_parole_et_baissee_sous_la_parole() {
        val rate = 8000; val fps = 1; val total = 20L * rate
        // No recording here: only the zones decide.
        val musique = ShortArray(rate) { 10000 }
        val parole = BooleanArray(20) { it in 5..9 }
        val r = MusiqueFilmPc.Reglage(File("x"), 1f, true, null, parole, fps)
        val s2 = MusiqueFilmPc.mixe(null, rate, musique, r, total); val all = ShortArray(total.toInt()); var m = 0
        while (m < all.size) { val t = ShortArray(minOf(4096, all.size - m)); val k = s2.lis(t); if (k <= 0) break; System.arraycopy(t, 0, all, m, k); m += k }
        fun moy(a: Int, c: Int) = (a * rate until c * rate).map { Math.abs(all[it].toInt()) }.average()
        val dehors = moy(12, 18); val dessous = moy(7, 9)
        assertTrue("hors parole $dehors", dehors > 9000)
        assertTrue("sous la parole $dessous", dessous < 3500)
    }

    @Test fun les_mots_existent_en_francais_et_en_anglais() {
        assertTrue(FR["pj_mus_parole"].orEmpty().isNotBlank()); assertTrue(EN["pj_mus_parole"].orEmpty().isNotBlank())
        assertTrue(fr.f4ioz.satcombo.demo.PageJournal.html().contains("function paroleDessine"))
    }
}

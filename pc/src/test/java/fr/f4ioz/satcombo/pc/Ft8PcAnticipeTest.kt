/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.domain.Ft8Onde
import fr.f4ioz.satcombo.domain.Ft8Signal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The early decode of an FT4 slot through the PC's sound card: a CQ on time is on the list before its slot ends, and only once after it. */
class Ft8PcAnticipeTest {
    private val rate = 48_000
    private val texte = "CQ F0GOW IN96"

    /** Feeds a cut slot, then the CQ's slot up to [jusquaS], waits [attendMs] for the decoder, then the rest and the start of the next. */
    private fun joue(anticipe: Boolean, apres: (Ft8Pc, Long) -> Unit): Ft8Pc {
        val debut = (1_797_150_600_000L / 7_500L) * 7_500L
        var verses = 0L
        val f = Ft8Pc { debut - 1_000L + verses * 1000L / rate }
        f.demarre("FT4")
        f.anticipe = anticipe
        val onde = Ft8Onde.onde(Ft8Onde.tons(texte, true)!!, Ft8Signal.FT4, 1200.0, rate.toDouble(), 0.4)
        val bloc = ShortArray(2048)
        var pos = 0
        fun verse(n: Int) {
            var i = 0
            while (i < n) {
                val k = minOf(bloc.size, n - i)
                // The CQ starts 0.5 s into its slot, which begins one second into the sound fed.
                for (j in 0 until k) { val x = pos + j - (rate + rate / 2); bloc[j] = if (x >= 0 && x < onde.size) (onde[x] * 32767).toInt().toShort() else 0 }
                pos += k; verses += k
                f.ecoute(bloc, k, rate)
                i += k
            }
        }
        verse(rate)                      // the end of a slot, dropped
        verse((6.4 * rate).toInt())      // 6.4 s of the CQ's slot: past the early decode's instant
        val fin = System.currentTimeMillis() + (if (anticipe) 20_000 else 1_500)
        while (f.entendus.isEmpty() && System.currentTimeMillis() < fin) Thread.sleep(50)
        apres(f, debut)
        verse((1.1 * rate).toInt() + 4096)   // the rest of the slot and the start of the next one
        val fin2 = System.currentTimeMillis() + 20_000
        while (f.derniereTrancheDecodee < debut && System.currentTimeMillis() < fin2) Thread.sleep(50)
        return f
    }

    @Test fun le_cq_est_lu_avant_la_fin_de_son_creneau_et_une_seule_fois() {
        var debutVu = 0L
        val f = joue(true) { p, debut ->
            debutVu = debut
            assertEquals("lu avant la fin du créneau", listOf(texte), p.entendus.map { it.texte })
            assertEquals(debut, p.entendus[0].tranche)
            assertEquals("le créneau n'est pas encore « décodé » pour la séquence", debut, p.trancheAnticipee)
            assertTrue(p.derniereTrancheDecodee < debut)
        }
        assertEquals(debutVu, f.derniereTrancheDecodee)
        assertEquals(-1L, f.trancheAnticipee)
        assertEquals("pas de doublon après la passe entière", 1, f.entendus.count { it.texte == texte })
        assertEquals(1, f.tranches)
    }

    @Test fun sans_la_case_rien_n_est_lu_avant_la_fin_du_creneau() {
        val f = joue(false) { p, _ -> assertTrue(p.entendus.isEmpty()); assertEquals(-1L, p.trancheAnticipee) }
        assertEquals(listOf(texte), f.entendus.map { it.texte })
    }
}

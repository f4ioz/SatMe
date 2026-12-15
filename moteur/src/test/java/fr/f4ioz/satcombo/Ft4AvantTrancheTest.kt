/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo

import fr.f4ioz.satcombo.domain.Ft8Decodeur
import fr.f4ioz.satcombo.domain.Ft8Signal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * FT4 through a satellite: a copy may begin up to 0.9 s before WSJT-X's DT 0 (0.5 s into the slot), i.e. 0.4 s before the slot itself
 * (RS-44 at the start of a pass). The decoder is given the tail of the slot before ([Ft8Decodeur.AVANT_FT4_SAT_S]).
 */
class Ft4AvantTrancheTest {
    private val mode = Ft8Signal.FT4
    private val avant = Ft8Decodeur.AVANT_FT4_SAT_S

    /** A slot (7.5 s) of noise with one CQ whose start is [dtS] on WSJT-X's scale, preceded by [avantS] of the slot before. */
    private fun creneau(dtS: Double, avantS: Double): FloatArray {
        val m = Ft8Banc.message("CQ", "F4IOZ", "IN77")
        val n = ((7.5 + avantS) * mode.cadenceHz).toInt()
        val alea = java.util.Random(5)
        val s = FloatArray(n) { (0.04 * alea.nextGaussian()).toFloat() }
        val sig = Ft8Signal.synthetise(Ft8Banc.tons(m, mode), mode, 1000.0, decalageS = avantS + 0.5 + dtS,
            dureeTotaleS = 7.5 + avantS, amplitude = 0.25f)
        for (i in s.indices) if (i < sig.size) s[i] += sig[i]
        return s
    }

    @Test fun une_copie_en_avance_de_0_9_s_est_lue_avec_la_fin_du_creneau_d_avant() {
        val a = creneau(-0.9, avant)
        val l = Ft8Decodeur.decode(a, mode.cadenceHz, mode, 800.0, 1200.0, avantS = avant)
        assertEquals(listOf("CQ F4IOZ IN77"), l.map { it.message.brut })
        // The instant is the slot's own, from its start: 0.4 s before it (DT −0.9 plus the 0.5 s nominal).
        assertEquals(-0.4, l.single().instantS, 0.05)
    }

    @Test fun une_copie_a_l_heure_ou_en_retard_est_lue_comme_avant() {
        for (dt in listOf(0.0, 0.3, -0.5)) {
            val l = Ft8Decodeur.decode(creneau(dt, avant), mode.cadenceHz, mode, 800.0, 1200.0, avantS = avant)
            assertEquals("dt $dt", listOf("CQ F4IOZ IN77"), l.map { it.message.brut })
            assertEquals("dt $dt", 0.5 + dt, l.single().instantS, 0.05)
        }
    }

    @Test fun sans_la_fin_du_creneau_d_avant_la_copie_en_avance_est_coupee() {
        // The same audio without its first 0.4 s: what the decoder used to be given.
        val a = creneau(-0.9, avant)
        val coupe = a.copyOfRange((avant * mode.cadenceHz).toInt(), a.size)
        val l = Ft8Decodeur.decode(coupe, mode.cadenceHz, mode, 800.0, 1200.0)
        assertTrue("the cut copy was read: " + l.map { it.message.brut }, l.none { it.message.brut == "CQ F4IOZ IN77" })
    }

    @Test fun le_plancher_est_a_0_4_s_avant_le_creneau() {
        assertEquals(0.4, Ft8Decodeur.AVANT_FT4_SAT_S, 0.0)
        // On WSJT-X's scale: 0.4 s before the slot is DT −0.9; the known false decode (−1.0) is further than that.
        assertEquals(-0.9, 0.0 - avant - 0.5, 1e-9)
    }
}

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
import org.junit.Assert.assertNull
import org.junit.Test

/** Who is in a contact with whom, from the lines heard (FT4, 7.5 s slots). */
class Ft8OccupationTest {
    private val d = 7_500L
    private val t0 = 1_797_150_600_000L
    /** A line of [de] to [a] in slot [n]. */
    private fun l(n: Int, texte: String): Ft8Qso.Recu {
        val m = texte.split(" ")
        val cq = m[0] == "CQ"
        return Ft8Qso.Recu(texte, if (cq) m[1] else m[1], if (cq) null else m[0], m.getOrNull(2)?.takeIf { Regex("[A-R]{2}\\d\\d").matches(it) && it != "RR73" }, -10, 1000, t0 + n * d, n % 2 == 0)
    }
    /** As of the middle of slot [n]. */
    private fun avec(lignes: List<Ft8Qso.Recu>, n: Int, cible: String = "IZ1ERR") = Ft8Occupation.contact(lignes, cible, "F4IOZ", t0 + n * d + 3_000, d)?.avec

    @Test fun un_cq_ou_rien_d_entendu_la_station_est_libre() {
        assertNull(avec(emptyList(), 1))
        assertNull(avec(listOf(l(0, "CQ IZ1ERR JN35")), 1))
        // Several stations calling it are not a contact.
        assertNull(avec(listOf(l(0, "CQ IZ1ERR JN35"), l(1, "IZ1ERR DL1ABC JO31"), l(1, "IZ1ERR SM3ULU")), 2))
    }

    @Test fun son_rapport_a_un_autre_ou_le_rapport_d_un_autre_vers_elle_elle_est_occupee() {
        assertEquals("DL1ABC", avec(listOf(l(0, "CQ IZ1ERR JN35"), l(1, "IZ1ERR DL1ABC JO31"), l(2, "DL1ABC IZ1ERR -12")), 3))
        assertEquals("DL1ABC", avec(listOf(l(2, "DL1ABC IZ1ERR -12"), l(3, "IZ1ERR DL1ABC R-08")), 4))
        // Only the other side is heard.
        assertEquals("DL1ABC", avec(listOf(l(3, "IZ1ERR DL1ABC R-08")), 4))
        // It answers another station's CQ.
        assertEquals("SM3ULU", avec(listOf(l(2, "SM3ULU IZ1ERR JN35")), 3))
    }

    @Test fun son_rr73_ou_son_73_la_libere_au_creneau_suivant() {
        val debut = listOf(l(2, "DL1ABC IZ1ERR -12"), l(3, "IZ1ERR DL1ABC R-08"))
        assertNull(avec(debut + l(4, "DL1ABC IZ1ERR RR73"), 4))
        assertNull(avec(debut + l(4, "DL1ABC IZ1ERR RR73"), 5))
        assertNull(avec(debut + l(4, "DL1ABC IZ1ERR 73"), 5))
        assertNull(avec(debut + l(4, "DL1ABC IZ1ERR RRR"), 5))
    }

    @Test fun le_rr73_de_l_autre_la_tient_un_creneau_de_plus_son_73_la_libere() {
        val l = listOf(l(2, "IZ1ERR DL1ABC -12"), l(3, "DL1ABC IZ1ERR R-08"), l(4, "IZ1ERR DL1ABC RR73"))
        assertEquals("DL1ABC", avec(l, 4))
        assertEquals("DL1ABC", avec(l, 5))
        // Its own 73 not heard: free once its slot is over.
        assertNull(avec(l, 6))
        assertNull(avec(l + l(5, "DL1ABC IZ1ERR 73"), 5))
        // The other's 73 frees it at once.
        assertNull(avec(listOf(l(4, "IZ1ERR DL1ABC 73")), 5))
    }

    @Test fun un_nouveau_cq_ou_le_silence_la_liberent() {
        val l = listOf(l(2, "DL1ABC IZ1ERR -12"), l(3, "IZ1ERR DL1ABC R-08"))
        assertNull(avec(l + l(6, "CQ IZ1ERR JN35"), 7))
        // Slots 4 to 7 silent: still held during them, free in the fifth.
        assertEquals("DL1ABC", avec(l, 7))
        assertNull(avec(l, 8))
    }

    @Test fun mon_propre_contact_n_est_pas_un_contact_avec_un_autre() {
        assertNull(avec(listOf(l(2, "F4IOZ IZ1ERR -12"), l(3, "IZ1ERR F4IOZ R-08")), 4))
        // It left me for another station.
        assertEquals("DL1ABC", avec(listOf(l(2, "F4IOZ IZ1ERR -12"), l(4, "DL1ABC IZ1ERR -05")), 5))
    }

    @Test fun les_stations_occupees_d_un_coup() {
        val l = listOf(l(2, "DL1ABC IZ1ERR -12"), l(3, "IZ1ERR DL1ABC R-08"), l(3, "CQ SM3ULU JP81"), l(2, "CQ F0GOW/P IN96"))
        assertEquals(mapOf("DL1ABC" to "IZ1ERR", "IZ1ERR" to "DL1ABC"), Ft8Occupation.occupees(l, "F4IOZ", t0 + 4 * d + 1_000, d))
    }
}

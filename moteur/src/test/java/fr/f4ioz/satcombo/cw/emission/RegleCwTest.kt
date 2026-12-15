/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.cw.emission

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RegleCwTest {
    @Test fun la_duree_suit_le_texte_et_la_vitesse() {
        // PARIS at 20 wpm is 50 units of 60 ms = 3 s; plus the letter gap and the rig's tail.
        val d = RegleCw.dureeMs("PARIS", 20)
        assertTrue(d.toString(), d in 2_800L..3_900L)
        assertTrue(RegleCw.dureeMs("PARIS", 10) > 1.8 * RegleCw.dureeMs("PARIS", 20) - 600)
        assertEquals(0L, RegleCw.dureeMs("", 20))
    }

    @Test fun la_vitesse_est_bornee() {
        assertEquals(RegleCw.WPM_MIN, RegleCw.wpm(1)); assertEquals(RegleCw.WPM_MAX, RegleCw.wpm(500)); assertEquals(18, RegleCw.wpm(18))
    }

    @Test fun les_morceaux_tiennent_dans_un_message_civ() {
        val t = "CQ CQ CQ DE F4IOZ F4IOZ F4IOZ PSE K QRZ? DE F4IOZ K"
        val m = RegleCw.morceaux(t)
        assertTrue(m.all { it.length <= RegleCw.CIV_MAX }); assertEquals(t, m.joinToString(" "))
        assertEquals(listOf("A".repeat(30), "A".repeat(10)), RegleCw.morceaux("A".repeat(40)))
        assertTrue(RegleCw.morceaux("   ").isEmpty())
    }

    @Test fun la_vitesse_civ_va_de_0_a_255_en_bcd() {
        assertEquals("0000", RegleCw.civVitesse(6).joinToString("") { "%02x".format(it) })
        assertEquals("0255", RegleCw.civVitesse(48).joinToString("") { "%02x".format(it) })
        assertEquals("0000", RegleCw.civVitesse(1).joinToString("") { "%02x".format(it) })
    }

    @Test fun seules_les_bandes_du_poste_passent() {
        assertNull(RegleCw.refusFrequence(144_050_000)); assertNull(RegleCw.refusFrequence(432_200_000)); assertNull(RegleCw.refusFrequence(1_296_050_000))
        assertNotNull(RegleCw.refusFrequence(7_030_000)); assertNotNull(RegleCw.refusFrequence(100_000_000))
        assertNotNull(RegleCw.refusFrequence(null)); assertNull(RegleCw.refusFrequence(null, inconnuePermise = true))
    }
}

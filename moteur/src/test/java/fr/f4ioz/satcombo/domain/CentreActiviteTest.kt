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

class CentreActiviteTest {
    private val t = 1_000_000L
    private fun d(c: String?, hz: Int, age: Long = 10_000L) = CentreActivite.Decode(c, t - age, hz)
    private fun six(vararg hz: Int) = hz.mapIndexed { i, h -> d("S$i", h) }
    private fun calc(l: List<CentreActivite.Decode>) = CentreActivite.calcule(l, "F4IOZ", t, 200, 2_900)

    @Test fun pas_assez_de_stations_pas_de_centre() {
        assertNull(calc(six(500, 600, 700, 800, 900).plus(d("S0", 1_000))))   // 5 stations, 6 decodes
        assertNull(calc(emptyList()))
    }

    @Test fun nos_lignes_et_les_trop_vieilles_sont_ignorees() {
        val l = six(1_000, 1_100, 1_200, 1_300, 1_400) + d("F4IOZ", 2_800) + d("F4IOZ/P", 2_800) + d("X1", 2_000, 7 * 60_000L) + d(null, 2_000)
        assertNull(calc(l))
        val m = calc(l + d("S9", 1_500))!!
        assertEquals(6, m.n); assertEquals(1_250, m.medianeHz); assertEquals(1_550, m.centreFenetreHz)
    }

    @Test fun un_doppler_qui_derive_compte_une_fois_avec_sa_derniere_frequence() {
        val l = six(1_500, 1_500, 1_500, 1_500, 1_500, 1_500) + (1..5).map { CentreActivite.Decode("S0", t - 200_000L + it * 30_000L, 1_000 + it * 10) } // S0 drifts, latest 1_500 kept
        val c = calc(l)!!
        assertEquals(6, c.n); assertEquals(1_500, c.medianeHz); assertEquals(1_500, c.q1); assertEquals(1_500, c.q3)
    }

    @Test fun quartiles_et_seuils_de_couleur() {
        val c = calc(six(500, 700, 900, 1_100, 1_300, 1_500))!!       // median 1000, window middle 1550
        assertEquals(1_000, c.medianeHz); assertEquals(750, c.q1); assertEquals(1_250, c.q3); assertEquals(-550, c.ecartHz); assertEquals("orange", c.couleur)
        assertEquals("vert", CentreActivite.Centre(1_850, 0, 0, 6, 1_550).couleur)     // +300
        assertEquals("orange", CentreActivite.Centre(1_851, 0, 0, 6, 1_550).couleur)
        assertEquals("orange", CentreActivite.Centre(950, 0, 0, 6, 1_550).couleur)     // -600
        assertEquals("rouge", CentreActivite.Centre(949, 0, 0, 6, 1_550).couleur)
    }
}

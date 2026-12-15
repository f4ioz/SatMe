/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.aprs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The regulars of a pass, from the passes already heard. */
class QuiSeraLaTest {

    private val t0 = 1_795_000_000_000L
    private val h = 3_600_000L
    private val iss = listOf(Adresse("RS0ISS", repete = true))
    private fun st(de: String, t: Long) = Aprs.lit(Trame(Adresse("APRS"), Adresse.de(de), iss, "=4808.00N/01134.00E-via ISS".toByteArray()), t)

    // Passes at t0 (east), t0+5h (west), t0+10h (east), t0+15h (west): the azimuth at their middle.
    private fun az(t: Long): Double = if (((t - t0) / (5 * h)) % 2 == 0L) 90.0 else 270.0
    private val journal = listOf(
        st("DL1EST", t0), st("F1PARTOUT", t0 + 60_000),
        st("EA1OUEST", t0 + 5 * h), st("F1PARTOUT", t0 + 5 * h + 60_000), st("CT1UNEFOIS", t0 + 5 * h + 90_000),
        st("DL1EST-9", t0 + 10 * h), st("F1PARTOUT", t0 + 10 * h + 60_000),
        st("EA1OUEST", t0 + 15 * h), st("F4IOZ-7", t0 + 15 * h + 30_000),
    )
    private fun attendus(azProchain: Double?) = QuiSeraLa.attendus(journal, "F4IOZ", 48.8, 2.3, t0 + 20 * h, azProchain, ::az)

    @Test fun `seules les stations entendues sur plusieurs passages sont attendues et jamais moi`() {
        val l = attendus(null)
        assertEquals(setOf("F1PARTOUT", "DL1EST", "EA1OUEST"), l.map { it.indicatif }.toSet())
        assertEquals("F1PARTOUT", l[0].indicatif); assertEquals(3, l[0].passages)
        assertTrue(l.all { it.memeCote == 0 })
    }

    @Test fun `un passage a l est met en tete les habituees de l est`() {
        val l = attendus(80.0)
        assertEquals(listOf("F1PARTOUT", "DL1EST", "EA1OUEST"), l.map { it.indicatif })
        assertEquals(listOf(2, 2, 0), l.map { it.memeCote })
        assertEquals("JN58", l[1].carre); assertTrue(l[1].km!! in 650.0..720.0)
    }

    @Test fun `un passage a l ouest met en tete celles de l ouest - autour du nord aussi`() {
        assertEquals("EA1OUEST", attendus(275.0)[0].indicatif)
        // 350° et 20° sont du même côté : l'écart se compte autour du cercle.
        val nord = QuiSeraLa.attendus(journal, "F4IOZ", 48.8, 2.3, t0 + 20 * h, 350.0, { 20.0 })
        assertTrue(nord.all { it.memeCote == it.passages })
    }

    @Test fun `un passage trop ancien ne dit plus de quel cote`() {
        val l = QuiSeraLa.attendus(journal, "F4IOZ", 48.8, 2.3, t0 + 20 * 24 * h, 90.0, ::az)
        assertTrue(l.isNotEmpty()); assertTrue(l.all { it.memeCote == 0 })
    }
}

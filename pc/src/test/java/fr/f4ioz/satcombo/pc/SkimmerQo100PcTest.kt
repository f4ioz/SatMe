/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.sdr.Dsp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** The CW segment's front end: the receiver's raw IQ brought down to 66.15 kHz around the segment, the rest of the transponder kept out. */
class SkimmerQo100PcTest {

    /** A tone [decalageHz] from the segment's middle, the PLL [centre] away: its level after the front end (1 = untouched). */
    private fun niveau(decalageHz: Double, miroir: Boolean = false): Double {
        val centre = SkimmerQo100Pc.MILIEU_HZ + 120_000.0
        val f = SkimmerQo100Pc.MILIEU_HZ + decalageHz - centre
        val n = Dsp.RTL_RATE / 5
        val b = ShortArray(2 * n)
        for (k in 0 until n) { val p = 2 * PI * f * k / Dsp.RTL_RATE; b[2 * k] = (8000 * cos(p)).toInt().toShort(); b[2 * k + 1] = ((if (miroir) -1 else 1) * 8000 * sin(p)).toInt().toShort() }
        val fr = SkimmerQo100Pc.Frontal()
        fr.pousse(null, b, b.size, centre, miroir)
        val (iq, m) = fr.prend()!!
        assertTrue("$m", kotlin.math.abs(m - n / 16) <= 2)
        // The level over the second half (the filter settled), against the input's.
        var s = 0.0; var c = 0
        for (k in m / 2 until m) { s += hypot(iq[2 * k].toDouble(), iq[2 * k + 1].toDouble()); c++ }
        return s / c / (8000 * 256.0)
    }

    @Test fun `le segment passe, le reste du transpondeur non`() {
        assertEquals(1.0, niveau(0.0), 0.05)
        assertEquals(1.0, niveau(15_000.0), 0.1)
        assertEquals(1.0, niveau(-15_000.0), 0.1)
        assertEquals("derrière un convertisseur qui inverse", 1.0, niveau(10_000.0, miroir = true), 0.1)
        // The narrow digital segment and beyond: down by 30 dB at least once folded.
        assertTrue(niveau(60_000.0) < 0.03)
        assertTrue(niveau(-120_000.0) < 0.03)
    }
}

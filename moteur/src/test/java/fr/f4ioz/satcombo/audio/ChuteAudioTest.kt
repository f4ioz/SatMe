/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class ChuteAudioTest {

    private fun sinus(hz: Double, rate: Int, n: Int, amp: Double = 0.5) = ShortArray(n) { (sin(2 * PI * hz * it / rate) * amp * 32767).toInt().toShort() }

    @Test fun `un son de 1500 Hz fait un pic a 1500 Hz, dix lignes par seconde au plus`() {
        val c = ChuteAudio()
        val rate = 48_000
        // Two seconds, in blocks of 20 ms as a card gives them.
        repeat(100) { c.pousse(sinus(1500.0, rate, 960), 960, rate, 1_000L + it * 20L) }
        val l = c.depuis(0, 1000)
        assertTrue("lignes : ${l.size}", l.size in 18..21)
        val derniere = l.last().octets
        val pic = derniere.indices.maxByOrNull { derniere[it].toInt() and 255 }!!
        assertEquals(1500.0, pic * c.pasHz(), c.pasHz() * 1.5)
        // The scale: -6 dBFS (a half-scale sine) reads about (104/100)*255, i.e. near the top; the far bins are quiet.
        assertTrue((derniere[pic].toInt() and 255) > 230)
        assertTrue((derniere[(3500 / c.pasHz()).toInt()].toInt() and 255) < 80)
        assertEquals(4000.0, c.json(0, 3_000L).getInt("haut").toDouble(), 30.0)
    }

    @Test fun `le silence est dit, les lignes se redemandent par numero`() {
        val c = ChuteAudio()
        repeat(30) { c.pousse(ShortArray(960), 960, 48_000, 100L + it * 20L) }
        val j = c.json(0, 700L)
        assertTrue(j.getBoolean("actif"))
        assertTrue(!c.json(0, 9_000L).getBoolean("actif"))
        val seq = j.getLong("seq")
        assertEquals(0, c.json(seq, 700L).getJSONArray("lignes").length())
        assertTrue(c.depuis(seq - 2).size == 2)
    }

    @Test fun `un son en retard de plusieurs secondes ne fait pas une rafale de lignes`() {
        val c = ChuteAudio()
        c.pousse(sinus(1000.0, 44_100, 44_100 * 5), 44_100 * 5, 44_100, 0L)
        assertTrue(c.depuis(0, 1000).size <= 8)
    }

    @Test fun `la charge reste faible, une FFT par ligne`() {
        val c = ChuteAudio()
        val rate = 48_000
        val bloc = sinus(900.0, rate, 960)
        val t0 = System.nanoTime()
        repeat(50 * 60) { c.pousse(bloc, 960, rate, it * 20L) }   // 60 s of sound
        val ms = (System.nanoTime() - t0) / 1_000_000.0
        // Sixty seconds of sound in far less than a second of CPU: well under 2 % of one core, even on a cold JVM.
        assertTrue("60 s de son en $ms ms", ms < 1200.0)
    }
}

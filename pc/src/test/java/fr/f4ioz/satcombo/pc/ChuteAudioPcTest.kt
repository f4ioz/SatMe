/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class ChuteAudioPcTest {

    private fun sinus(hz: Double, rate: Int, n: Int) = ShortArray(n) { (sin(2 * PI * hz * it / rate) * 16000).toInt().toShort() }

    @Test fun `la chute regarde le son sans le faire ecouter, et se retire quand plus personne ne la demande`() {
        val d = DiffusionSon()
        var t = 1_000L
        val c = ChuteAudioPc(d) { t }
        assertEquals("carte", c.source(null)); assertEquals("sdr", c.source("sdr")); assertNull(c.source("datv")); assertNull(c.source("../etc"))
        assertEquals(0, c.nombre())
        // Nobody asks: the sound goes by and nothing is made of it.
        d.ajoute("carte", sinus(1000.0, 48_000, 960), 960, 48_000)
        // A page asks: watched from now on; it does not count as a listener.
        val vide = c.repond("carte", 0)
        assertEquals(0, vide.getJSONArray("lignes").length())
        assertEquals(1, c.nombre())
        assertFalse(d.ecoute("carte")); assertEquals(0, d.nombre())
        repeat(100) { d.ajoute("carte", sinus(1000.0, 48_000, 960), 960, 48_000) }
        val j = c.repond("carte", 0)
        assertTrue(j.getBoolean("ok")); assertTrue(j.getJSONArray("lignes").length() > 0)
        assertEquals("carte", j.getString("source"))
        // The other source is not fed by this one.
        assertEquals(0, c.repond("sdr", 0).getJSONArray("lignes").length())
        // Nobody asks for 7 s: let go (the checker wakes every 2 s).
        t += ChuteAudioPc.SILENCE_MS + 1
        val fin = System.currentTimeMillis() + 6000
        while (c.nombre() > 0 && System.currentTimeMillis() < fin) Thread.sleep(100)
        assertEquals(0, c.nombre())
        // Letting go is real: the sound is no longer handed to anyone.
        d.ajoute("carte", sinus(1000.0, 48_000, 960), 960, 48_000)
    }
}

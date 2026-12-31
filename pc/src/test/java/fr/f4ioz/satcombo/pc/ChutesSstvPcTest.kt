/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.audio.ChuteAudio
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.management.ManagementFactory
import java.util.Base64
import kotlin.math.PI
import kotlin.math.sin

/** Each SSTV stream's waterfall (`/api/sstv/chutes`): set only while asked, let go after, five rows a second, cheap. */
class ChutesSstvPcTest {
    private class Faux : ChutesSstvPc.Flux { override var chute: ChuteAudio? = null }

    private var t = 1_800_000_000_000L

    /** [s] seconds of a [hz] tone at 11 025 Hz, in blocks of 0.1 s, as a channel's decoder hears it. */
    private fun joue(c: ChuteAudio, s: Double, hz: Double) {
        val fs = 11_025; val b = ShortArray(1_103); var k = 0L
        repeat((s * 10).toInt()) {
            for (i in b.indices) b[i] = (8000 * sin(2 * PI * hz * (k++) / fs)).toInt().toShort()
            t += 100; c.pousse(b, b.size, fs, t)
        }
    }

    @Test fun `every stream answers at once, five rows a second, the tone where it is, a stream gone let go`() {
        val p = Faux(); val c1 = Faux(); var l = listOf<Pair<String, ChutesSstvPc.Flux>>("p" to p, "1" to c1)
        val ch = ChutesSstvPc({ l }, { t })
        var j = ch.repond(emptyMap())
        assertEquals(ChutesSstvPc.CADENCE_MS, j.getInt("cadenceMs"))
        assertNotNull(p.chute); assertNotNull(c1.chute); assertEquals(2, ch.nombre())
        joue(c1.chute!!, 4.0, 1500.0)
        j = ch.repond(mapOf("1" to 0L))
        val f = j.getJSONObject("flux").getJSONObject("1")
        val n = f.getJSONArray("lignes").length()
        assertTrue("$n rows in 4 s", n in 17..21)
        val pas = f.getDouble("pas")
        val o = Base64.getDecoder().decode(f.getJSONArray("lignes").getJSONObject(n - 1).getString("d"))
        val pic = o.indices.maxByOrNull { o[it].toInt() and 0xFF }!!
        assertEquals(1500.0, pic * pas, 2 * pas)
        assertTrue(f.getInt("haut") >= 2600)
        // Only the rows after the one already seen.
        val s = f.getLong("seq")
        assertEquals(0, ch.repond(mapOf("1" to s)).getJSONObject("flux").getJSONObject("1").getJSONArray("lignes").length())
        // The channel closed: its waterfall let go at once; nobody asking any more: all let go.
        l = listOf("p" to p)
        ch.repond(emptyMap())
        assertNull(c1.chute); assertNotNull(p.chute)
        t += ChutesSstvPc.SILENCE_MS + 1
        ch.menage()
        assertNull(p.chute); assertEquals(0, ch.nombre())
    }

    @Test fun `the CPU one stream's waterfall costs`() {
        val c = ChuteAudio(ChutesSstvPc.MAX_HZ, ChutesSstvPc.CADENCE_MS)
        joue(c, 5.0, 1200.0)
        val mx = ManagementFactory.getThreadMXBean()
        val s = 120.0
        val t0 = mx.currentThreadCpuTime
        joue(c, s, 1900.0)
        val ms = (mx.currentThreadCpuTime - t0) / 1e6
        // The tone's making is counted in: the waterfall itself costs less still.
        println("chute SSTV d'un flux : %.2f ms de CPU par seconde de son (%.3f %% d'un cœur)".format(ms / s, ms / s / 10))
        assertTrue("${ms / s} ms/s", ms / s < 5.0)
    }
}

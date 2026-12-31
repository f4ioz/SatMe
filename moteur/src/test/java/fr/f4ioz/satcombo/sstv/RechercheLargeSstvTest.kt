/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.sstv

import fr.f4ioz.satcombo.domain.ScenesQo100
import fr.f4ioz.satcombo.sdr.Dsp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * The wide search for an SSTV signal, on synthetic transponder IQ: a picture
 * mistuned by +4 and −7 kHz is found and confirmed; noise, beacons, a steady
 * carrier, CW and voice never are.
 */
class RechercheLargeSstvTest {

    private val martin = SstvMode.byName("Martin M1")!!

    /** One search a second over [sc] listened at [dial] (Hz in the stream), as SatMe-PC runs it; each second's result. */
    private fun recherche(sc: ScenesQo100, dial: Double, sens: Int = 1, largeur: Double = 10_000.0,
                          interdites: List<ClosedFloatingPointRange<Double>> = emptyList(), q: FloatArray = sc.q): List<RechercheLargeSstv.Trouvaille?> {
        val d = DecimateurIq(ScenesQo100.CADENCE)
        val r = RechercheLargeSstv(d.cadence, d::gain)
        val bloc = 4096
        val oi = FloatArray(bloc / d.facteur + 1); val oq = FloatArray(bloc / d.facteur + 1)
        val out = ArrayList<RechercheLargeSstv.Trouvaille?>()
        var k = 0; var seconde = 1
        while (k < sc.n) {
            val c = minOf(bloc, sc.n - k)
            val m = d.pousse(sc.i.copyOfRange(k, k + c), q.copyOfRange(k, k + c), null, null, c, dial, sens, oi, oq)
            r.ajoute(oi, oq, m)
            k += c
            if (k >= seconde * ScenesQo100.CADENCE) { seconde++; out += r.cherche(largeur, interdites) }
        }
        return out
    }

    /** What the confirmation lets through: the first offset two searches agree on. */
    private fun confirme(l: List<RechercheLargeSstv.Trouvaille?>): RechercheLargeSstv.Trouvaille? {
        val c = RechercheLargeSstv.Confirmation()
        return l.firstNotNullOfOrNull { c.observe(it) }
    }

    @Test fun `a picture 4 kHz up in the noise is found and confirmed`() {
        val sc = ScenesQo100(12.0, 11)
        sc.sstv(2_000.0 + 4_000.0, 12.0, martin)
        val l = recherche(sc, 2_000.0)
        println("SSTV +4 kHz : " + l.map { it?.let { t -> "%+.0f %s %d".format(t.decalageHz, t.mode, t.tops) } ?: "—" })
        val t = confirme(l)
        assertNotNull(t)
        assertEquals(4_000.0, t!!.decalageHz, 60.0)
        assertEquals("Martin M1", t.mode)
    }

    @Test fun `a picture 7 kHz down among beacon, carrier, CW and voice is found`() {
        val sc = ScenesQo100(12.0, 12)
        val dial = -1_500.0
        sc.sstv(dial - 7_000.0, 12.0, SstvMode.byName("Robot 36")!!)
        sc.porteuse(dial + 2_500.0, 25.0)
        sc.bpsk(dial + 6_500.0, 20.0, baud = 400.0)
        sc.cw(dial - 3_000.0, 20.0, wpm = 25)
        sc.blu(dial + 800.0, 18.0)
        sc.blu(dial - 11_000.0, 15.0)
        val l = recherche(sc, dial)
        println("SSTV −7 kHz parmi d'autres : " + l.map { it?.let { t -> "%+.0f %s %d".format(t.decalageHz, t.mode, t.tops) } ?: "—" })
        val t = confirme(l)
        assertNotNull(t)
        assertEquals(-7_000.0, t!!.decalageHz, 60.0)
        assertEquals("Robot 36", t.mode)
        // Never anything else in between.
        assertTrue(l.filterNotNull().all { abs(it.decalageHz + 7_000.0) < 100.0 })
    }

    @Test fun `noise, beacon, carrier, CW and voice alone are never found`() {
        for (graine in 21L..32L) {
            val sc = ScenesQo100(12.0, graine)
            // The same kinds of stations, moved by a few kHz from one seed to the next.
            val r = java.util.Random(graine)
            fun ou(hz: Double) = hz + (r.nextDouble() - 0.5) * 3_000.0
            sc.porteuse(ou(1_200.0), 25.0)
            sc.porteuse(ou(-4_000.0), 10.0)
            sc.bpsk(ou(5_000.0), 20.0, baud = 400.0)
            sc.cw(ou(-2_000.0), 20.0, wpm = 18)
            sc.cw(ou(8_000.0), 15.0, wpm = 30, texte = "EEEE TTTT EEEE")
            sc.blu(ou(-8_000.0), 18.0)
            sc.blu(ou(2_500.0), 12.0)
            sc.rtty(ou(-6_500.0), 15.0)
            sc.bpsk(ou(10_000.0), 15.0)
            val l = recherche(sc, 0.0)
            println("sans SSTV ($graine) : " + l.map { it?.let { t -> "%+.0f %s %d".format(t.decalageHz, t.mode, t.tops) } ?: "—" })
            // Never twice in a row, so never moved; a lone chance train at most.
            assertTrue("seed $graine: $l", l.count { it != null } <= 1)
            assertNull(confirme(l))
        }
    }

    @Test fun `a weak picture is still found`() {
        for ((nom, snr) in listOf("Martin M2" to 6.0, "PD 90" to 4.0)) {
            val sc = ScenesQo100(14.0, 17)
            sc.sstv(-5_200.0, snr, SstvMode.byName(nom)!!)
            sc.blu(3_000.0, 15.0)
            val l = recherche(sc, 0.0)
            println("$nom faible ($snr dB) : " + l.map { it?.let { t -> "%+.0f %s %d".format(t.decalageHz, t.mode, t.tops) } ?: "—" })
            val t = confirme(l)
            assertNotNull(nom, t)
            assertEquals(nom, -5_200.0, t!!.decalageHz, 60.0)
        }
    }

    @Test fun `LSB or a spectrum turned over gives the same offset in the sound`() {
        val sc = ScenesQo100(12.0, 13)
        sc.sstv(2_000.0 + 4_000.0, 12.0, martin)
        // The stream turned over: the picture now in LSB below −2 kHz.
        val q = FloatArray(sc.n) { -sc.q[it] }
        val t = confirme(recherche(sc, -2_000.0, sens = -1, q = q))
        assertNotNull(t)
        assertEquals(4_000.0, t!!.decalageHz, 60.0)
    }

    @Test fun `other modes by their own cadence`() {
        for ((nom, off) in listOf("Scottie S1" to -4_000.0, "PD 120" to 5_500.0, "Robot 72" to 9_000.0)) {
            val sc = ScenesQo100(12.0, 14)
            sc.sstv(off, 10.0, SstvMode.byName(nom)!!)
            val l = recherche(sc, 0.0)
            println("$nom à $off : " + l.map { it?.let { t -> "%+.0f %s %d".format(t.decalageHz, t.mode, t.tops) } ?: "—" })
            val t = confirme(l)
            assertNotNull(nom, t)
            assertEquals(nom, off, t!!.decalageHz, 60.0)
            assertEquals(nom, t.mode)
        }
    }

    @Test fun `beyond the width asked, or on a beacon's place, nothing`() {
        val sc = ScenesQo100(10.0, 15)
        sc.sstv(7_000.0, 12.0, martin)
        assertTrue(recherche(sc, 0.0, largeur = 5_000.0).all { it == null })
        assertTrue(recherche(sc, 0.0, interdites = listOf(7_500.0..8_500.0)).all { it == null })
    }

    @Test fun `a picture already in the sound band moves nothing`() {
        val sc = ScenesQo100(10.0, 16)
        sc.sstv(150.0, 12.0, martin)
        val l = recherche(sc, 0.0)
        assertTrue(l.filterNotNull().isNotEmpty())
        assertTrue(l.filterNotNull().all { abs(it.decalageHz - 150.0) < 60.0 })
        assertNull(confirme(l))
    }

    @Test fun `at the receiver rate a tone lands where it should, in either sense, at a low cost`() {
        val fs = Dsp.RTL_RATE.toDouble()
        val n = (4.0 * fs).toInt()
        val rnd = java.util.Random(5)
        for (sens in listOf(1, -1)) {
            val dial = 20_000.0
            val ton = dial + sens * 3_000.0
            val i = FloatArray(n); val q = FloatArray(n)
            for (k in 0 until n) { val ph = 2 * PI * ton * k / fs; i[k] = (0.1 * cos(ph) + 0.01 * rnd.nextGaussian()).toFloat(); q[k] = (0.1 * sin(ph) + 0.01 * rnd.nextGaussian()).toFloat() }
            val d = DecimateurIq(fs)
            assertEquals(32, d.facteur)
            val r = RechercheLargeSstv(d.cadence, d::gain)
            val bloc = 16_384
            val oi = FloatArray(bloc / d.facteur + 1); val oq = FloatArray(bloc / d.facteur + 1)
            val t0 = System.nanoTime()
            var k = 0
            var hors = 0
            while (k < n) {
                val c = minOf(bloc, n - k)
                // As the receiver gives it: 16-bit pairs.
                val b16 = ShortArray(2 * c) { j -> ((if (j % 2 == 0) i[k + j / 2] else q[k + j / 2]) * 32767).toInt().toShort() }
                val m = d.pousse(null, null, b16, null, c, dial, sens, oi, oq)
                r.ajoute(oi, oq, m)
                k += c
                hors += m
            }
            val t1 = System.nanoTime()
            r.cherche(10_000.0)
            val t2 = System.nanoTime()
            println("débit réel (sens $sens) : décimation et spectre %.0f ms pour 4 s, une recherche %.0f ms".format((t1 - t0) / 1e6, (t2 - t1) / 1e6))
            assertEquals(n / 32, hors)
            // The tone's frequency in the decimated stream: from the phase's mean step.
            val d2 = DecimateurIq(fs)
            val ci = FloatArray(n / 32 + 1); val cq = FloatArray(n / 32 + 1)
            val m = d2.pousse(i, q, null, null, n, dial, sens, ci, cq)
            var acc = 0.0
            for (j in 1000 until m) acc += Math.atan2((cq[j] * ci[j - 1] - ci[j] * cq[j - 1]).toDouble(), (ci[j] * ci[j - 1] + cq[j] * cq[j - 1]).toDouble())
            val f = acc / (m - 1000) * d2.cadence / (2 * PI)
            assertEquals(3_000.0, f, 2.0)
            assertTrue("cost ${(t1 - t0) / 1e6} ms", (t1 - t0) / 1e6 < 1600.0)
            assertTrue("search ${(t2 - t1) / 1e6} ms", (t2 - t1) / 1e6 < 300.0)
        }
    }
}

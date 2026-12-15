/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.cw.emission

import fr.f4ioz.satcombo.cw.DecodeurCw
import fr.f4ioz.satcombo.sdr.Fft
import fr.f4ioz.satcombo.sdr.ManipulateurCw
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.sin

/** The CW tone's shape: no discontinuity, a bounded rise, a clean spectrum, the weight kept in time. */
class FormeCwTest {
    private val debit = 48_000
    private val ton = 700.0

    /** [texte] keyed through [ManipulateurCw] at [wpm], with [rampe] ms edges and [poids]; until it is all out. */
    private fun manipule(texte: String, wpm: Int, rampe: Double, poids: Int = 50): DoubleArray {
        val m = ManipulateurCw(debit, wpm, ton, 0.9, rampe, poids)
        m.envoie(texte)
        val l = ArrayList<Short>()
        val b = ShortArray(480)
        var n = 0
        while ((m.occupe || n < 4) && n < 2000) { m(b); b.forEach { l += it }; n++ }
        repeat(4) { m(b); b.forEach { l += it } }
        return DoubleArray(l.size) { l[it] / 32767.0 }
    }

    @Test fun `bornes des reglages`() {
        assertEquals(2.0, FormeCw.rampe(0.5), 0.0); assertEquals(10.0, FormeCw.rampe(40.0), 0.0); assertEquals(5.0, FormeCw.rampe(Double.NaN), 0.0)
        assertEquals(30, FormeCw.poids(10)); assertEquals(70, FormeCw.poids(99))
        assertEquals(1.0, FormeCw.rapport(50), 1e-9); assertEquals(1.5, FormeCw.rapport(60), 1e-9)
    }

    @Test fun `pas de discontinuite`() {
        for (r in listOf(2.0, 5.0, 10.0)) {
            val x = manipule("PARIS PARIS", 30, r)
            // A full-scale sine at 700 Hz moves at most 2π·700/48000 per sample; the envelope adds a little on its edges.
            val pente = 0.9 * 2 * PI * ton / debit
            var max = 0.0
            for (i in 1 until x.size) max = maxOf(max, abs(x[i] - x[i - 1]))
            assertTrue("rampe $r : saut $max", max <= pente * 1.15)
            // It starts and ends in silence.
            assertEquals(0.0, x.first(), 1e-4); assertEquals(0.0, x.last(), 1e-4)
        }
    }

    @Test fun `montee bornee et reglable`() {
        for (r in listOf(2.0, 5.0, 10.0)) {
            val e = FormeCw.Enveloppe(debit, r)
            val n = (r * debit / 1000).toInt()
            var k = 0; var g = 0.0; var pasMax = 0.0
            while (g < 1.0 && k < 10 * n) { val g2 = e.suivant(true); pasMax = maxOf(pasMax, g2 - g); g = g2; k++ }
            // Full gain after the ramp's samples, not before, and never a step larger than the raised cosine's steepest.
            assertTrue("rampe $r : $k échantillons pour $n", abs(k - n) <= 1)
            assertTrue(pasMax <= PI / 2 / n * 1.01)
            // And down again the same way.
            var j = 0; while (g > 0.0 && j < 10 * n) { g = e.suivant(false); j++ }
            assertTrue(abs(j - n) <= 1)
        }
    }

    /** Power spectrum (dB, Hann window) of [x] and the line spacing. */
    private fun spectre(x: DoubleArray): Pair<DoubleArray, Double> {
        var n = 1; while (n < x.size) n *= 2
        val re = DoubleArray(n); val im = DoubleArray(n)
        for (i in x.indices) re[i] = x[i] * (0.5 - 0.5 * cos(2 * PI * i / (x.size - 1)))
        Fft.transform(re, im)
        return DoubleArray(n / 2) { 10 * log10(re[it] * re[it] + im[it] * im[it] + 1e-30) } to debit.toDouble() / n
    }

    /** The strongest line farther than [ecartHz] from the tone, relative to the strongest line (dB). */
    private fun horsBande(x: DoubleArray, ecartHz: Double): Double {
        val (s, pas) = spectre(x)
        val pic = s.max()
        var hors = -300.0
        for (k in s.indices) if (abs(k * pas - ton) > ecartHz) hors = maxOf(hors, s[k])
        return hors - pic
    }

    @Test fun `spectre propre, bien mieux qu une manipulation sans fronts`() {
        val propre = manipule("EEEEEEEEEE TEST", 30, 5.0)
        // The same keying with hard edges: the tone switched on and off at once.
        val plan = DecodeurCw.manipulation("EEEEEEEEEE TEST", 30)
        val dur = DoubleArray(propre.size)
        var t = 0.0
        for ((bas, ms) in plan) {
            val i0 = (t * debit / 1000).toInt(); val i1 = minOf(dur.size, ((t + ms) * debit / 1000).toInt())
            if (bas) for (i in i0 until i1) dur[i] = 0.9 * sin(2 * PI * ton * i / debit)
            t += ms
        }
        val p = horsBande(propre, 400.0); val d = horsBande(dur, 400.0)
        assertTrue("fronts adoucis : $p dB hors ±400 Hz", p < -50)
        assertTrue("sans fronts $d dB, avec $p dB", d - p > 15)
        // Longer edges, cleaner still.
        assertTrue(horsBande(manipule("EEEEEEEEEE TEST", 30, 10.0), 400.0) < p)
    }

    @Test fun `le poids allonge les signes sans changer la vitesse`() {
        val plan = DecodeurCw.manipulation("PARIS", 20)
        val lourd = FormeCw.pondere(plan + (false to 180.0), 20, 60)
        assertEquals(plan.sumOf { it.second } + 180.0, lourd.sumOf { it.second }, 1e-6)
        // A dot of 60 ms at 50 %: 72 ms at 60 %, its space 48 ms (1.5 to 1).
        assertEquals(72.0, lourd[0].second, 1e-9); assertEquals(48.0, lourd[1].second, 1e-9)
        assertEquals(plan, FormeCw.pondere(plan, 20, 50))
        val leger = FormeCw.pondere(plan, 20, 40)
        assertEquals(48.0, leger[0].second, 1e-9)
        // Through the keyer: the marks weigh more, the length stays.
        fun allume(x: DoubleArray) = x.count { abs(it) > 0.05 }
        val a = manipule("PARIS", 20, 5.0, 50); val b = manipule("PARIS", 20, 5.0, 65)
        assertTrue(allume(b) > allume(a) * 1.1)
        assertTrue(abs(a.size - b.size) <= 480)
    }
}

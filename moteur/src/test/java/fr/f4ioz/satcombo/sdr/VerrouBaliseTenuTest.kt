/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.sdr

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The beacon lock under an SSTV picture (QO-100, 27/12/2026): its reference
 * moved at second 14 of each slot, stepping the whole stream by the LNB's
 * drift since the last one (20 to 40 Hz) — the picture's colours jumped.
 * Held ([VerrouBalise.tenu]), the correction only follows the beacon.
 */
class VerrouBaliseTenuTest {

    private val rate = Dsp.RTL_RATE.toDouble()
    private val baliseHz = 100_000.0

    /** The largest change of the correction from one 50 ms block to the next, after [depuisS], the lock [tenu] from then. */
    private fun plusGrandPas(tenu: Boolean, deriveHzS: Double, dureeS: Double, depuisS: Double = 3.0): Double {
        val v = VerrouBalise(rate)
        v.actif = true
        v.decalageHz = baliseHz - 150.0
        val debut = 1_792_603_530_000L
        var i = 0L
        v.horloge = { debut + (i / rate * 1000).toLong() }
        val alea = java.util.Random(3)
        val sigma = 0.02
        val aBalise = sqrt(2 * sigma * sigma * 2_400 / rate * Math.pow(10.0, 1.7))
        val bits = IntArray(((dureeS + 1) * 400).toInt()) { if (alea.nextBoolean()) 1 else -1 }
        val bloc = 52_920
        val re = FloatArray(bloc); val im = FloatArray(bloc)
        var phase = 0.0
        var avant = Double.NaN
        var pire = 0.0
        val n = (dureeS * rate).toLong()
        while (i < n) {
            val k = minOf(bloc.toLong(), n - i).toInt()
            for (j in 0 until k) {
                val t = (i + j) / rate
                phase += 2 * PI * (baliseHz + deriveHzS * t) / rate
                if (phase > PI) phase -= 2 * PI
                val u = t * 400; val s = u.toInt(); val f = u - s
                val amp = bits[maxOf(0, s - 1)] + (bits[s] - bits[maxOf(0, s - 1)]) * (1 - cos(PI * f)) / 2
                re[j] = (aBalise * amp * cos(phase) + sigma * alea.nextGaussian()).toFloat()
                im[j] = (aBalise * amp * sin(phase) + sigma * alea.nextGaussian()).toFloat()
            }
            v.tenu = tenu && i / rate >= depuisS
            v.process(re, im, k)
            i += k
            if (i / rate >= depuisS) {
                if (!avant.isNaN()) pire = maxOf(pire, abs(v.correctionHz - avant))
                avant = v.correctionHz
            }
        }
        assertTrue("locked", v.verrouille)
        return pire
    }

    @Test
    fun tenu_sous_une_image_la_reference_ne_saute_pas() {
        // An LNB drifting 3 Hz/s, 34 s (two slot ends crossed): free, each one steps the stream by ~45 Hz.
        val libre = plusGrandPas(tenu = false, deriveHzS = 3.0, dureeS = 34.0)
        val tenu = plusGrandPas(tenu = true, deriveHzS = 3.0, dureeS = 34.0)
        println("Verrou balise, dérive 3 Hz/s : plus grand pas de la correction libre %.1f Hz, tenu %.1f Hz".format(libre, tenu))
        assertTrue("free: $libre", libre > 25.0)
        assertTrue("held: $tenu", tenu < 5.0)
    }
}

/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.hamdrm

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * TEST ONLY: builds a HamDRM-like sound (pilots, FAC, random data) to check
 * the receiver in closed loop. Lives in src/test, is never part of the
 * application and has no route to any transmitter.
 *
 * Shares the receiver's reading of the format, so it proves the code is
 * self-consistent, not that it is right: the real recordings do that.
 */
object ModulateurTestHamDrm {

    /** A 40-bit FAC payload for frame [t]: identity cycles 11, 01, 10; callsign by thirds. */
    fun facDonnees(t: Int, mode: ModeHamDrm, occ: Int, indicatif: String): IntArray {
        val id = intArrayOf(3, 1, 2)[t % 3]
        val b = IntArray(40)
        b[0] = id shr 1; b[1] = id and 1; b[2] = occ
        val m = if (mode == ModeHamDrm.A) 0 else 1
        b[3] = m shr 1; b[4] = m and 1; b[6] = 1
        val rang = intArrayOf(0, 3, 6)[t % 3]
        for (i in 0 until 3) {
            val c = indicatif.getOrElse(rang + i) { '\u0000' }.code
            for (j in 0 until 7) b[10 + 7 * i + j] = (c shr (6 - j)) and 1
        }
        if (t % 2 == 1) { b[35] = 1; b[38] = 1 }
        return b
    }

    /**
     * [trames] frames of [mode]/[occ] as 12 kHz audio, DC carrier at [dcHz],
     * white noise for [snrDb] (per cell, in band), starting [silence] samples in.
     */
    fun son(
        mode: ModeHamDrm, occ: Int, trames: Int, dcHz: Double = 350.0, snrDb: Double = 30.0,
        indicatif: String = "F4IOZ", silence: Int = 777, graine: Int = 1,
        /** MSC cells of frame t as sent (N_MUX, map order), or null for random 16-QAM. */
        msc: ((Int) -> Pair<FloatArray, FloatArray>?)? = null,
    ): FloatArray {
        val rnd = Random(graine)
        val kr = TablesHamDrm.porteuses(mode, occ)
        val fac = TablesHamDrm.cellulesFac(mode)
        val carte = TablesHamDrm.cellulesMsc(mode, occ).withIndex().associate { (i, sk) -> sk to i }
        val tu = mode.tu; val tg = mode.tg; val ts = mode.ts
        val n = silence + trames * 15 * ts + silence
        val out = FloatArray(n)
        val a = 1 / sqrt(2.0)
        var t0 = silence
        for (t in 0 until trames) {
            val cells = FacHamDrm.cellules(FacHamDrm.avecCrc(facDonnees(t, mode, occ, indicatif)))
            val zm = msc?.invoke(t)
            for (s in 0 until 15) {
                val cr = DoubleArray(kr.last + 1); val ci = DoubleArray(kr.last + 1)
                for (k in kr) {
                    val pf = mode.phaseFreq(k)
                    when {
                        pf >= 0 -> { val th = 2 * PI * pf / 1024; cr[k] = sqrt(2.0) * cos(th); ci[k] = sqrt(2.0) * sin(th) }
                        mode.estGain(s, k, kr.first, kr.last) -> {
                            val th = 2 * PI * mode.phaseGain(s, k) / 1024; val g = TablesHamDrm.amplitudeGain(mode, kr, k)
                            cr[k] = g * cos(th); ci[k] = g * sin(th)
                        }
                        else -> {
                            val i = fac.indexOf(s to k)
                            val im = carte[s to k]
                            if (i >= 0) { cr[k] = cells[2 * i] * a; ci[k] = cells[2 * i + 1] * a }
                            else if (zm != null && im != null) { cr[k] = zm.first[im].toDouble(); ci[k] = zm.second[im].toDouble() }
                            else { // random 16-QAM
                                val l = doubleArrayOf(-3.0, -1.0, 1.0, 3.0)
                                cr[k] = l[rnd.nextInt(4)] / sqrt(10.0); ci[k] = l[rnd.nextInt(4)] / sqrt(10.0)
                            }
                        }
                    }
                }
                for (i in 0 until ts) {
                    var ur = 0.0; var ui = 0.0
                    val tt = (i - tg).toDouble() / tu
                    for (k in kr) { val ph = 2 * PI * k * tt; ur += cr[k] * cos(ph) - ci[k] * sin(ph); ui += cr[k] * sin(ph) + ci[k] * cos(ph) }
                    val idx = t0 + i
                    val w = 2 * PI * dcHz * idx / TablesHamDrm.FE
                    out[idx] = (ur * cos(w) - ui * sin(w)).toFloat()
                }
                t0 += ts
            }
        }
        // Noise: per-cell SNR over the band's carriers.
        var p = 0.0; for (v in out) p += v * v; p /= (n - 2 * silence)
        val nCar = kr.last - kr.first + 1
        val sigCell = p / nCar * TablesHamDrm.FE / mode.ecart / 2 // power per carrier bin
        val sigma = sqrt(p / Math.pow(10.0, snrDb / 10) * (TablesHamDrm.FE / 2.0) / (nCar * mode.ecart))
        if (sigCell > 0) for (i in out.indices) out[i] += (rnd.nextGaussianCompat() * sigma).toFloat()
        val m = out.maxOf { kotlin.math.abs(it) }
        for (i in out.indices) out[i] = out[i] / m * 0.5f
        return out
    }

    private fun Random.nextGaussianCompat(): Double {
        var u = 0.0; while (u == 0.0) u = nextDouble()
        return sqrt(-2 * kotlin.math.ln(u)) * cos(2 * PI * nextDouble())
    }
}

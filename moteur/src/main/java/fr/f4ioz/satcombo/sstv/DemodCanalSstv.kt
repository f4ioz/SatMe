/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.sstv

import fr.f4ioz.satcombo.sdr.AudioAgc
import fr.f4ioz.satcombo.sdr.ComplexBandpass
import fr.f4ioz.satcombo.sdr.ComplexDecimator
import fr.f4ioz.satcombo.sdr.Dsp
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * One QO-100 SSTV channel's receiver: a USB channel of 3 kHz taken from the
 * whole transponder's stream ([RechercheTransponderSstv]'s, [cadence] S/s
 * centred on [RechercheTransponderSstv.CENTRE_HZ], in the sky's sense) and
 * brought down to the sound an SSTV decoder hears:
 *
 *   mixed by −[decalageHz] (the dial on 0 Hz)  /[d1] → 44 100  /4 → 11 025
 *   then the upper side 200..3 000 Hz (a complex band-pass), levelled.
 *
 * The selectivity happens at 11 025 S/s where a sharp filter is cheap. No
 * allocation per block once warmed up. Receive only.
 */
class DemodCanalSstv(val cadence: Double = RechercheTransponderSstv.decimateur(Dsp.RTL_RATE.toDouble()).cadence) {

    private val d1 = maxOf(1, Math.round(cadence / 44_100.0).toInt())
    private val cadence1 = cadence / d1
    /** The sound's rate (11 025 S/s from the receiver's 1 058 400). */
    val cadenceSon: Int = Math.round(cadence1 / D2).toInt()

    /** The channel's dial from the stream's centre (Hz, sky sense), read on every block. */
    @Volatile var decalageHz: Double = 0.0

    // Down to 44 100: flat to 3 kHz, what folds back from ±40 kHz away rejected.
    private val dec1 = ComplexDecimator(Dsp.lowPass(TAPS_1, 8_000.0, cadence), d1)
    private val dec2 = ComplexDecimator(Dsp.lowPass(55, 4_500.0, cadence1), D2)
    private val bande = ComplexBandpass(191, 1_600.0, 2_800.0, cadenceSon.toDouble())
    private val agc = AudioAgc(rate = cadenceSon.toDouble())

    private var c = 1.0
    private var s = 0.0
    private var vu = Double.NaN
    private var pr = 1.0
    private var pi = 0.0
    private var mI = FloatArray(0); private var mQ = FloatArray(0)
    private var aI = FloatArray(0); private var aQ = FloatArray(0)
    private var bI = FloatArray(0); private var bQ = FloatArray(0)
    private var fl = FloatArray(0)

    /** Sound samples at most for [n] samples in. */
    fun maxSortie(n: Int): Int = n / (d1 * D2) + 4

    fun reinitialise() { dec1.reset(); dec2.reset(); bande.reset(); agc.reset(); c = 1.0; s = 0.0 }

    /** [n] samples of the stream ([i]/[q]); the sound written into [out] (room for [maxSortie]), its count returned. */
    fun traite(i: FloatArray, q: FloatArray, n: Int, out: ShortArray): Int {
        val nb = base(i, q, n)
        if (nb <= 0) return 0
        if (fl.size < nb) fl = FloatArray(nb)
        bande.process(bI, bQ, nb, fl)
        val m = minOf(nb, out.size)
        agc.process(fl, m, out)
        return m
    }

    /**
     * [n] samples of the stream brought down to the channel's baseband, complex at [cadenceSon] (±4.5 kHz around
     * its dial), written into [oI]/[oQ] (room for [maxSortie]); its count. What [son] makes a sound of later, at
     * any dial near this one: a picture kept so can be heard again at the frequency found at its end.
     */
    fun traiteBase(i: FloatArray, q: FloatArray, n: Int, oI: FloatArray, oQ: FloatArray): Int {
        val nb = base(i, q, n)
        if (nb <= 0) return 0
        val m = minOf(nb, oI.size, oQ.size)
        System.arraycopy(bI, 0, oI, 0, m); System.arraycopy(bQ, 0, oQ, 0, m)
        return m
    }

    private fun base(i: FloatArray, q: FloatArray, n: Int): Int {
        if (n <= 0) return 0
        val d = decalageHz
        if (d != vu) { vu = d; val w = -2.0 * Math.PI * d / cadence; pr = cos(w); pi = sin(w) }
        if (mI.size < n) { mI = FloatArray(n); mQ = FloatArray(n) }
        var cc = c; var ss = s
        for (k in 0 until n) {
            val x = i[k]; val y = q[k]
            val cf = cc.toFloat(); val sf = ss.toFloat()
            mI[k] = x * cf - y * sf
            mQ[k] = x * sf + y * cf
            val nc = cc * pr - ss * pi
            ss = cc * pi + ss * pr
            cc = nc
        }
        val g = 1.0 / sqrt(cc * cc + ss * ss)
        c = cc * g; s = ss * g
        val ma = dec1.maxOut(n)
        if (aI.size < ma) { aI = FloatArray(ma); aQ = FloatArray(ma) }
        val na = dec1.process(mI, mQ, n, aI, aQ)
        if (na <= 0) return 0
        val mb = dec2.maxOut(na)
        if (bI.size < mb) { bI = FloatArray(mb); bQ = FloatArray(mb) }
        return dec2.process(aI, aQ, na, bI, bQ)
    }

    companion object {
        private const val D2 = 4

        /**
         * The sound of a baseband kept by [traiteBase] ([n] samples at [rate], its dial at 0 Hz), heard [decalageHz]
         * higher (the dial found at the picture's end less the one it was kept at): the upper side 200..3 000 Hz,
         * levelled, as [traite] gives it live. With [debuts], piece by piece: from sample debuts[j], [decalages][j]
         * (the stream itself moved by a new calibration: followed).
         */
        fun son(bI: FloatArray, bQ: FloatArray, n: Int, rate: Int, decalageHz: Double,
                debuts: IntArray = IntArray(0), decalages: DoubleArray = DoubleArray(0)): ShortArray {
            val mI = FloatArray(n); val mQ = FloatArray(n)
            var w = -2.0 * Math.PI * decalageHz / rate
            var pr = cos(w); var pi = sin(w)
            var cc = 1.0; var ss = 0.0
            var j = 0
            for (k in 0 until n) {
                while (j < debuts.size && debuts[j] <= k) {
                    w = -2.0 * Math.PI * decalages[j] / rate; pr = cos(w); pi = sin(w); j++
                }
                val x = bI[k]; val y = bQ[k]
                mI[k] = (x * cc - y * ss).toFloat(); mQ[k] = (x * ss + y * cc).toFloat()
                val nc = cc * pr - ss * pi; ss = cc * pi + ss * pr; cc = nc
                if ((k and 1023) == 1023) { val g = 1.0 / sqrt(cc * cc + ss * ss); cc *= g; ss *= g }
            }
            val fl = FloatArray(n)
            ComplexBandpass(191, 1_600.0, 2_800.0, rate.toDouble()).process(mI, mQ, n, fl)
            val out = ShortArray(n)
            AudioAgc(rate = rate.toDouble()).process(fl, n, out)
            return out
        }
        private const val TAPS_1 = 63
    }
}

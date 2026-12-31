/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.sstv

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * The SSTV sound's band-pass, 1000–2500 Hz, before the demodulator.
 *
 * Every SSTV tone lies between 1200 Hz (sync) and 2300 Hz (white): what the
 * radio's audio carries outside is noise (rumble, hiss, the FM receiver's
 * high-frequency noise) the demodulator would turn into speckle. Measured by
 * (Nov. 2026, the owner's recordings):
 *  - decoding again 194 pictures with the real [RedecodageSstv]: mean mark 86.0 → 87.1, the 26 under 70
 *    48.3 → 53.5, none losing more than 3; a first test on 7 pictures with a 1100–2300 Hz order-8 filter: 75.1 → 79.8;
 *  - live, 168 pictures through [SstvDecoder]: 85.6 → 87.2 (the 18 under 70: 41.1 → 46.2), none losing more than 3;
 *  - the edges count little (1100–2300, 1000–2500, 900–2700 all within 0.3); 1000–2500 rounds a clean
 *    picture's hard edges least (the white tone, 2300 Hz, sits at the 1100–2300 filter's cut-off).
 * On a perfect, noise-free signal the filter rounds hard edges a little: that is its price.
 *
 * **Live, [BAS_DIRECT]–[HAUT_DIRECT]**: the decoder takes a header ±250 Hz off tune, but 1000 Hz cut a station
 * heard 170 Hz low — its 1100 Hz data bits at 930, its sync at 1030 — on the slope: its next headers were missed, its
 * pictures joined late, their tops grey (QO-100, 27/12/2026 16:28–16:35, OM4ATC on a channel left on PA5DJ's dial).
 * The real sound of those pictures, its tones moved further down: headers read whole to −250 Hz with 850–2500, lost
 * from −200 Hz with 1000–2500 (`EnteteDecaleReelTest`). [BAS_DIRECT] while a header is hunted; in a picture the
 * decoder moves [BAS] down only by its tuning error (a clean Robot 36 marked 2 points lower with 850 throughout).
 *
 * A Butterworth high-pass at [BAS] and low-pass at [HAUT], [ORDRE] poles each,
 * as biquads in cascade. Offline ([zeroPhase]) the sound goes through it
 * forward then backward: no phase shift, twice the slope. Live ([Causal]) it
 * goes once: the delay (a few samples, near constant over the tones' band)
 * moves every pulse and every pixel alike, and the line's own sync recentres.
 */
object BandePasseSstv {

    const val BAS = 1000.0
    const val HAUT = 2500.0
    const val ORDRE = 4
    /** The live band: [BAS] lowered by 150 Hz, a station 250 Hz low within it (its high side kept: an FM receiver's hiss rises with the frequency, the ISS pass simulated lost its header with 2650). */
    const val BAS_DIRECT = 850.0
    const val HAUT_DIRECT = 2500.0

    /** One biquad, direct form II transposed. */
    private class Biquad(val b0: Double, val b1: Double, val b2: Double, val a1: Double, val a2: Double) {
        var z1 = 0.0; var z2 = 0.0
        fun pas(x: Double): Double {
            val y = b0 * x + z1
            z1 = b1 * x - a1 * y + z2
            z2 = b2 * x - a2 * y
            return y
        }
    }

    private fun sections(rate: Int, bas: Double, haut: Double, ordre: Int): List<Biquad> {
        val liste = ArrayList<Biquad>()
        for (passeHaut in listOf(true, false)) {
            val fc = (if (passeHaut) bas else haut).coerceAtMost(rate * 0.45)
            val w0 = 2 * PI * fc / rate
            val c = cos(w0)
            for (k in 0 until ordre / 2) {
                val q = 1.0 / (2 * sin((2 * k + 1) * PI / (2.0 * ordre)))
                val alpha = sin(w0) / (2 * q)
                val a0 = 1 + alpha
                val b0 = (if (passeHaut) 1 + c else 1 - c) / 2
                val b1 = if (passeHaut) -(1 + c) else 1 - c
                liste += Biquad(b0 / a0, b1 / a0, b0 / a0, -2 * c / a0, (1 - alpha) / a0)
            }
        }
        return liste
    }

    private fun court(v: Double): Short = Math.round(v).coerceIn(-32768, 32767).toInt().toShort()

    /** [pcm] filtered forward and backward (no phase shift); a new array, [pcm] untouched. */
    fun zeroPhase(pcm: ShortArray, rate: Int, bas: Double = BAS, haut: Double = HAUT, ordre: Int = ORDRE): ShortArray {
        val x = DoubleArray(pcm.size) { pcm[it].toDouble() }
        for (passe in 0..1) {
            val s = sections(rate, bas, haut, ordre)
            if (passe == 0) for (i in x.indices) { var v = x[i]; for (b in s) v = b.pas(v); x[i] = v }
            else for (i in x.indices.reversed()) { var v = x[i]; for (b in s) v = b.pas(v); x[i] = v }
        }
        return ShortArray(pcm.size) { court(x[it]) }
    }

    /** The same band-pass run once, sample after sample, for the live sound: keeps its state from one call to the next. */
    class Causal(rate: Int, bas: Double = BAS_DIRECT, haut: Double = HAUT_DIRECT, ordre: Int = ORDRE) {
        private val s = sections(rate, bas, haut, ordre)

        /** The first [count] samples of [pcm] filtered in place. */
        fun traite(pcm: ShortArray, count: Int) {
            for (i in 0 until count) { var v = pcm[i].toDouble(); for (b in s) v = b.pas(v); pcm[i] = court(v) }
        }
    }
}

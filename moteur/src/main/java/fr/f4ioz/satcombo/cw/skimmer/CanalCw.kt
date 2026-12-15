/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.cw.skimmer

/**
 * One trace's narrow channel, after the channeliser ([CanaliseurCw]): its
 * complex samples at [fs] (3 kHz) through a running mean over
 * [longueur] samples (a low-pass of about [fs]/[longueur] Hz, matched to
 * a fraction of the dot), then the mean power of every [TRAME_MS] ms — the
 * frames the decoders read.
 */
class CanalCw(val fs: Int = CanaliseurCw.DEBIT_CANAL) {
    private val re = FloatArray(MAX)
    private val im = FloatArray(MAX)
    private var pos = 0
    private var sRe = 0.0
    private var sIm = 0.0
    private val parTrame = fs * TRAME_MS.toInt() / 1000
    private var acc = 0.0
    private var nAcc = 0
    private var depuisCalcul = 0
    /** Frames given (for the tests). */
    var trames = 0L; private set

    /** The running mean's length (samples, 6 to [MAX]): 0.4 of a dot. */
    var longueur: Int = 48
        set(v) {
            val n = v.coerceIn(6, MAX)
            if (n == field) return
            field = n
            // The sums made again over the new length.
            sRe = 0.0; sIm = 0.0
            for (k in 1..n) { val j = (pos - k + MAX) % MAX; sRe += re[j]; sIm += im[j] }
        }

    /**
     * Sets the mean's length from the decoder's dot (frames of [TRAME_MS] ms): 0.4 of it — shorter than a gap, so a
     * gap still reaches the noise; at most 16 ms until the decoder is [verrouille] (a 50 WPM sender must be seen first).
     */
    fun suisPoint(pointTrames: Double, verrouille: Boolean = true) {
        val ms = pointTrames * TRAME_MS * 0.4
        val l = ((if (verrouille) ms else minOf(ms, 16.0)) * fs / 1000.0).toInt()
        // Changed only for a real change of speed: each change moves the noise's level in the frames, which the
        // decoders measure over seconds.
        if (l < longueur * 0.75 || l > longueur * 1.33) longueur = l
    }

    /** [n] complex samples ([x] I, Q interleaved from [de]); each finished frame's power to [trame]. */
    fun echantillons(x: FloatArray, de: Int, n: Int, trame: (Float) -> Unit) {
        val l = longueur
        for (i in 0 until n) {
            val a = x[de + 2 * i]; val b = x[de + 2 * i + 1]
            val j = (pos - l + MAX) % MAX
            sRe += a - re[j]; sIm += b - im[j]
            re[pos] = a; im[pos] = b
            pos = (pos + 1) % MAX
            acc += sRe * sRe + sIm * sIm
            // Now and then the sums made again: no rounding drift over hours.
            if (++depuisCalcul >= 60_000) { depuisCalcul = 0; sRe = 0.0; sIm = 0.0; for (k in 1..l) { val q = (pos - k + MAX) % MAX; sRe += re[q]; sIm += im[q] } }
            if (++nAcc == parTrame) {
                trame((acc / (nAcc.toDouble() * l * l)).toFloat())
                acc = 0.0; nAcc = 0; trames++
            }
        }
    }

    companion object {
        /** A frame: 4 ms (12 samples at 3 kHz). */
        const val TRAME_MS = 4.0
        const val MAX = 400
    }
}

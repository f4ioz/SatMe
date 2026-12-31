/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.sstv

/**
 * The SSTV sync pulses (1200 Hz, a few ms) found in a sound, without decoding
 * any picture: what tells that a picture was sent where none came out.
 * Fed block by block, the same sound the decoder hears; a pulse is a run
 * below 1350 Hz of 3.5 to 26 ms (a gap shorter than 0.4 ms does not cut it).
 */
class TopsSstv(private val rate: Int) {

    /** A pulse: where it ended (ms from the first sample) and how long it was. */
    data class Top(val finMs: Long, val dureeMs: Double)

    private val demod = Demodulator(rate)
    private val freq = FloatArray(4096)
    private val freqN = FloatArray(4096)
    private var lus = 0L
    private var debut = -1L
    private var trou = 0
    private val trouMax = (rate * 0.0004).toInt().coerceAtLeast(1)
    private val liste = ArrayList<Top>()

    /** The pulses found so far (capped: a sound of pure noise gives none worth keeping). */
    val tops: List<Top> get() = liste

    fun ajoute(pcm: ShortArray, n: Int) {
        var fait = 0
        while (fait < n) {
            val k = minOf(freq.size, n - fait)
            val bloc = if (fait == 0 && k == pcm.size) pcm else pcm.copyOfRange(fait, fait + k)
            demod.process(bloc, k, freq, freqN)
            for (i in 0 until k) {
                val pos = lus + i
                if (freqN[i] < SYNC_MAX) { if (debut < 0) debut = pos; trou = 0 }
                else if (debut >= 0) {
                    if (++trou > trouMax) { ferme(pos - trou + 1) }
                }
            }
            lus += k; fait += k
        }
    }

    private fun ferme(fin: Long) {
        val d = (fin - debut) * 1000.0 / rate
        debut = -1; trou = 0
        if (d >= 3.5 && d <= 26.0 && liste.size < MAX_TOPS) liste += Top(fin * 1000L / rate, d)
    }

    companion object {
        private const val SYNC_MAX = 1350f
        const val MAX_TOPS = 400_000
    }
}

/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.cw.emission

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min

/**
 * The shape of CW keyed as a tone (the « sound » way: a sound card into an SSB transmitter, an SDR), generic and pure:
 *  - **the edges**: raised cosine over [rampe] ms (2 to 10, 5 by default): no clicks, the spectrum stays narrow; the ramp starts on
 *    the key's edge, so the length of each element at half amplitude is kept;
 *  - **the weight**: the share of a dot-and-space pair given to the dot ([poids], 50 = the standard 1:1); heavier marks take their
 *    time from the space that follows, so the speed is unchanged.
 * It only shapes; keying and every transmitter guard stay the caller's.
 */
object FormeCw {
    const val RAMPE_MIN_MS = 2.0
    const val RAMPE_MAX_MS = 10.0
    const val RAMPE_DEFAUT_MS = 5.0
    const val POIDS_MIN = 30
    const val POIDS_MAX = 70
    const val POIDS_DEFAUT = 50

    fun rampe(ms: Double): Double = if (ms.isNaN()) RAMPE_DEFAUT_MS else ms.coerceIn(RAMPE_MIN_MS, RAMPE_MAX_MS)
    fun poids(p: Int): Int = p.coerceIn(POIDS_MIN, POIDS_MAX)

    /** The gain for the ramp's progress [x] (0 to 1): a raised cosine, flat at both ends. */
    fun gain(x: Double): Double = 0.5 - 0.5 * cos(PI * x.coerceIn(0.0, 1.0))

    /**
     * [elements] (marks and spaces in ms, as [fr.f4ioz.satcombo.cw.DecodeurCw.manipulation] gives them) weighted at [poids] for [wpm]:
     * each mark lengthened by `(poids − 50) / 50` of a dot, the space after it shortened by as much (never below a tenth of a dot).
     */
    fun pondere(elements: List<Pair<Boolean, Double>>, wpm: Int, poids: Int): List<Pair<Boolean, Double>> {
        val p = poids(poids)
        if (p == POIDS_DEFAUT || elements.isEmpty()) return elements
        val u = 1200.0 / wpm.coerceAtLeast(1)
        val d = (p - POIDS_DEFAUT) / 50.0 * u
        var dette = 0.0
        return elements.map { (bas, ms) ->
            if (bas) { dette = d; true to ms + d }
            else { val r = false to max(0.1 * u, ms - dette); dette = 0.0; r }
        }
    }

    /** The point-to-space ratio of a dot at [poids] (1.0 at 50). */
    fun rapport(poids: Int): Double = poids(poids).toDouble() / (100 - poids(poids))

    /** The envelope sample by sample: toward 1 while the key is down, toward 0 when up, along a raised cosine of [rampeMs]. */
    class Enveloppe(private val debit: Int, rampeMs: Double = RAMPE_DEFAUT_MS) {
        @Volatile var rampeMs: Double = rampe(rampeMs)
            set(v) { field = rampe(v) }
        private var lin = 0.0

        /** The gain of the next sample, the key being [bas]. */
        fun suivant(bas: Boolean): Double {
            val pas = 1.0 / (rampeMs * debit / 1000.0)
            lin = if (bas) min(1.0, lin + pas) else max(0.0, lin - pas)
            return gain(lin)
        }

        /** The envelope is not closed yet (rising, up, or still falling). */
        val ouverte: Boolean get() = lin > 0.0

        fun remet() { lin = 0.0 }
    }
}

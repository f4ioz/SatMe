/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.domain

/**
 * The shape of a recording for the audio explorer: a few thousand (min, max) pairs instead of the
 * samples, so the browser draws a whole pass without ever receiving its WAV. Fed block by block,
 * over the whole recording or over a window of it (a zoom asks the same recording again, finer).
 */
object EnveloppeAudio {

    /** The pairs, each a 16-bit sample scaled to -128..127; a case holding no sample reads 0/0. */
    class Resultat(val min: IntArray, val max: IntArray) {
        val cases: Int get() = min.size
    }

    /**
     * Measures the window [deMs, aMs) of a recording at [rate] Hz, cut into [cases] cases. [ajoute] takes
     * the blocks in order and says false once the window is over (the reader can stop).
     */
    class Mesure(private val rate: Int, deMs: Long, aMs: Long, private val cases: Int) {
        private val de = deMs.coerceAtLeast(0L) * rate / 1000L
        private val a = maxOf(aMs * rate / 1000L, de + 1L)
        private val mini = IntArray(cases.coerceAtLeast(1)) { Int.MAX_VALUE }
        private val maxi = IntArray(cases.coerceAtLeast(1)) { Int.MIN_VALUE }
        private var pos = 0L

        fun ajoute(pcm: ShortArray, n: Int): Boolean {
            val nb = mini.size.toLong(); val largeur = a - de
            for (i in 0 until n) {
                val s = pos + i
                if (s < de) continue
                if (s >= a) { pos += n; return false }
                val c = ((s - de) * nb / largeur).toInt().coerceIn(0, mini.size - 1)
                val v = pcm[i].toInt() shr 8
                if (v < mini[c]) mini[c] = v
                if (v > maxi[c]) maxi[c] = v
            }
            pos += n
            return pos < a
        }

        fun resultat(): Resultat = Resultat(
            IntArray(mini.size) { if (mini[it] == Int.MAX_VALUE) 0 else mini[it] },
            IntArray(maxi.size) { if (maxi[it] == Int.MIN_VALUE) 0 else maxi[it] })
    }

    /** The pairs as the page reads them: { "min": [...], "max": [...] }. */
    fun json(r: Resultat): String = "\"min\":" + r.min.joinToString(",", "[", "]") + ",\"max\":" + r.max.joinToString(",", "[", "]")
}

/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

/**
 * Speech found in a recording's sound itself (the last resort of [MusiqueFilmPc.zonesParole], when there are no subtitles,
 * no voice messages and no voice zones). Raw energy cannot say: an FM receiver with its squelch open gives a loud, steady
 * noise (and a voice makes it quieter, as the carrier quiets the noise), SSTV or packet tones are steady too. What a voice
 * has, and neither has, is the syllables: the level of the 300-3400 Hz band moves by several dB within half a second.
 *
 * Per block of 20 ms: the band's level (dB; two high-pass and two low-pass biquads). A block is speech when the level's spread
 * (standard deviation) over 0.6 s around it is above [SEUIL_ON_DB] (until it falls under [SEUIL_OFF_DB]: hysteresis) and the level
 * left the local reference (the median of the last and next 10 s: the adaptive noise floor) by at least [ECART_DB] somewhere in
 * those 0.6 s; runs shorter than [DUREE_MIN_MS] are dropped. The caller pads them and joins the near ones.
 */
object ParoleSignalPc {
    const val SEUIL_ON_DB = 3.0
    const val SEUIL_OFF_DB = 2.0
    const val ECART_DB = 6.0
    const val DUREE_MIN_MS = 300L
    private const val BLOC_MS = 20
    private const val DEMI_FENETRE = 15      // blocks each side: 0.6 s
    private const val DEMI_REFERENCE = 500   // blocks each side: 10 s

    /** Fed with the recording's samples as they are read. */
    class Mesure(private val rate: Int) {
        private val hp = Array(2) { Biquad.passeHaut(300.0, rate) }
        private val lp = Array(2) { Biquad.passeBas(minOf(3400.0, rate * 0.45), rate) }
        private val bloc = maxOf(1, rate * BLOC_MS / 1000)
        private var acc = 0.0; private var n = 0
        val niveaux = ArrayList<Float>()

        fun ajoute(pcm: ShortArray, count: Int) {
            for (i in 0 until count) {
                var y = pcm[i] / 32768.0
                for (f in hp) y = f.pas(y)
                for (f in lp) y = f.pas(y)
                acc += y * y
                if (++n == bloc) { niveaux += (10 * Math.log10(acc / bloc + 1e-12)).toFloat(); acc = 0.0; n = 0 }
            }
        }

        /** The speech runs (ms from the recording's start). */
        fun plages(): List<LongRange> = detecte(niveaux.toFloatArray())
    }

    /** The speech runs (ms) in the band levels [e] (dB, one per 20 ms). */
    fun detecte(e: FloatArray): List<LongRange> {
        val nb = e.size
        if (nb < 2 * DEMI_FENETRE) return emptyList()
        val s = DoubleArray(nb + 1); val s2 = DoubleArray(nb + 1)
        for (k in 0 until nb) { s[k + 1] = s[k] + e[k]; s2[k + 1] = s2[k] + e[k].toDouble() * e[k] }
        // The reference level: the median over ±10 s, worked out every 25 blocks (0.5 s) and held between.
        val ref = FloatArray(nb)
        var k0 = 0
        while (k0 < nb) {
            val a = maxOf(0, k0 - DEMI_REFERENCE); val b = minOf(nb, k0 + DEMI_REFERENCE + 25)
            val t = e.copyOfRange(a, b); t.sort()
            val m = t[t.size / 2]
            for (k in k0 until minOf(nb, k0 + 25)) ref[k] = m
            k0 += 25
        }
        val on = BooleanArray(nb)
        var etat = false
        for (k in 0 until nb) {
            val a = maxOf(0, k - DEMI_FENETRE); val b = minOf(nb - 1, k + DEMI_FENETRE)
            val c = (b - a + 1).toDouble(); val m = (s[b + 1] - s[a]) / c
            val sd = Math.sqrt(maxOf(0.0, (s2[b + 1] - s2[a]) / c - m * m))
            if (!etat && sd > SEUIL_ON_DB) {
                var ecart = 0.0; for (i in a..b) ecart = maxOf(ecart, Math.abs(e[i] - ref[k]).toDouble())
                if (ecart >= ECART_DB) etat = true
            } else if (etat && sd < SEUIL_OFF_DB) etat = false
            on[k] = etat
        }
        val out = ArrayList<LongRange>()
        var k = 0
        while (k < nb) {
            if (!on[k]) { k++; continue }
            var j = k; while (j < nb && on[j]) j++
            val d = k.toLong() * BLOC_MS; val f = j.toLong() * BLOC_MS
            if (f - d >= DUREE_MIN_MS) out += d..f
            k = j
        }
        return out
    }

    /** [l] without what [exclus] (digital zones: tones, packets) covers. */
    fun sans(l: List<LongRange>, exclus: List<LongRange>): List<LongRange> {
        var cur = l
        for (x in exclus.sortedBy { it.first }) cur = cur.flatMap { r ->
            if (r.last < x.first || r.first > x.last) listOf(r)
            else listOfNotNull(if (r.first < x.first) r.first..x.first else null, if (r.last > x.last) x.last..r.last else null)
        }
        return cur.filter { it.last - it.first >= DUREE_MIN_MS }
    }

    private class Biquad(val b0: Double, val b1: Double, val b2: Double, val a1: Double, val a2: Double) {
        private var x1 = 0.0; private var x2 = 0.0; private var y1 = 0.0; private var y2 = 0.0
        fun pas(x: Double): Double {
            val y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
            x2 = x1; x1 = x; y2 = y1; y1 = y
            return y
        }
        companion object {
            private fun fait(haut: Boolean, f0: Double, rate: Int): Biquad {
                val w = 2 * Math.PI * f0 / rate; val c = Math.cos(w); val sn = Math.sin(w) / (2 * 0.7071)
                val b0 = if (haut) (1 + c) / 2 else (1 - c) / 2
                val b1 = if (haut) -(1 + c) else 1 - c
                val a0 = 1 + sn
                return Biquad(b0 / a0, b1 / a0, b0 / a0, -2 * c / a0, (1 - sn) / a0)
            }
            fun passeHaut(f0: Double, rate: Int) = fait(true, f0, rate)
            fun passeBas(f0: Double, rate: Int) = fait(false, f0, rate)
        }
    }
}

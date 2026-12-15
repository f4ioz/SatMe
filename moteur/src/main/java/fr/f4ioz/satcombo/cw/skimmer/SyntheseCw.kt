/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.cw.skimmer

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Made-up CW, for the tests and the simulation: the keying of a text at a
 * speed and a weight, by a machine or by a hand. A « hand » ([main] > 0)
 * stretches and shrinks every element and gap at random (a fraction of
 * its length, Gaussian), keeps its own dash ratio and spacing, and drifts
 * in speed — what a straight key or a bug sounds like.
 */
class SyntheseCw(
    val wpm: Double,
    /** 50: the standard 1:1 mark/space; more lengthens the marks by what it takes from the gaps. */
    val poids: Double = 50.0,
    /** The hand's irregularity: 0 a keyer; 0.1–0.25 an operator on a straight key. */
    val main: Double = 0.0,
    /** Dash length in dots (3 standard; a hand often 3.3–3.8). */
    val ratioTrait: Double = 3.0,
    /** Gaps between letters and words stretched by this factor (Farnsworth-like spacing; 1 standard). */
    val espacement: Double = 1.0,
    graine: Long = 1L,
    /**
     * Word gaps (7 dots) stretched or shrunk by this factor on top of [espacement] (1 standard; 0.6–0.8 an operator
     * who runs his words together; the letter gaps are untouched: the word space must be told from a long letter gap).
     */
    val espacementMot: Double = 1.0,
) {
    private val alea = java.util.Random(graine)
    private fun bruit(): Double = if (main <= 0) 1.0 else (1.0 + main * alea.nextGaussian()).coerceIn(0.45, 1.8)

    /** The keying of [texte]: (key down?, ms), starting with a mark. Prosigns between angle brackets run together. */
    fun elements(texte: String): List<Pair<Boolean, Double>> {
        val u = 1200.0 / wpm
        val d = (poids - 50.0) / 50.0 * u
        val r = ArrayList<Pair<Boolean, Double>>()
        // A slow drift of the hand's speed over the text (±main/2).
        var derive = 1.0
        for ((marque, unites) in Morse.unites(texte)) {
            if (main > 0) derive = (derive + 0.02 * main * alea.nextGaussian()).coerceIn(1 - main, 1 + main)
            val base = if (marque) (if (unites == 1) u else ratioTrait * u) + d
                else when (unites) { 1 -> u - d; 3 -> 3 * u * espacement - d; else -> unites * u * espacement * espacementMot - d }
            r += marque to (base * derive * bruit()).coerceAtLeast(u * 0.3)
        }
        return r
    }

    /** Total length of [texte] (ms). */
    fun dureeMs(texte: String): Double = elements(texte).sumOf { it.second }

    companion object {
        /**
         * The envelope of [elements] at [fs] samples a second (0..1), with
         * raised-cosine edges of [frontsMs]; [silenceAvantMs] of silence
         * first and [silenceApresMs] after.
         */
        fun enveloppe(elements: List<Pair<Boolean, Double>>, fs: Int, frontsMs: Double = 5.0,
                      silenceAvantMs: Double = 0.0, silenceApresMs: Double = 0.0): FloatArray {
            val total = silenceAvantMs + elements.sumOf { it.second } + silenceApresMs
            val n = (total * fs / 1000.0).toInt() + 1
            val cle = BooleanArray(n)
            var t = silenceAvantMs
            for ((m, ms) in elements) {
                if (m) { val a = (t * fs / 1000).toInt(); val b = ((t + ms) * fs / 1000).toInt().coerceAtMost(n); for (i in a until b) cle[i] = true }
                t += ms
            }
            val e = FloatArray(n)
            val pas = 1.0 / (frontsMs * fs / 1000.0).coerceAtLeast(1.0)
            var p = 0.0
            for (i in 0 until n) { p = if (cle[i]) minOf(1.0, p + pas) else maxOf(0.0, p - pas); e[i] = (0.5 - 0.5 * cos(PI * p)).toFloat() }
            return e
        }

        /**
         * Complex baseband (I, Q interleaved) at [fs]: the envelope [env] on a
         * carrier [decalageHz] off, amplitude 1, plus complex white noise so
         * that the SNR **in 2500 Hz** is [snrDb] (noise power 2σ²·2500/fs).
         * [qsbHz] > 0: a slow fading of [qsbDb] dB peak to trough.
         */
        fun bande(env: FloatArray, fs: Int, decalageHz: Double, snrDb: Double, graine: Long = 3L,
                  qsbHz: Double = 0.0, qsbDb: Double = 0.0): FloatArray {
            val alea = java.util.Random(graine)
            val sigma = sqrt(fs / (2.0 * 2500.0) / Math.pow(10.0, snrDb / 10.0))
            val x = FloatArray(2 * env.size)
            var ph = alea.nextDouble() * 2 * PI
            val w = 2 * PI * decalageHz / fs
            for (i in env.indices) {
                val g = if (qsbHz > 0) Math.pow(10.0, -qsbDb / 20.0 * (0.5 - 0.5 * cos(2 * PI * qsbHz * i / fs))) else 1.0
                val a = env[i] * g
                x[2 * i] = (a * cos(ph) + sigma * alea.nextGaussian()).toFloat()
                x[2 * i + 1] = (a * sin(ph) + sigma * alea.nextGaussian()).toFloat()
                ph += w
            }
            return x
        }
    }
}

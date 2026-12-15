/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.cw

import fr.f4ioz.satcombo.sdr.Fft
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.roundToInt

/**
 * « Écho de soi »: my own CW heard again in the received audio. Pure: it keys nothing and writes nothing.
 *
 * A tone that happens to sit near my note is not enough: the echo must be **keyed like my message**. So the audio is cut into short
 * frames, and for each pitch near the expected one and each delay (the way through the satellite, the sound card's latency) the
 * frames that fall in my marks are compared with those that fall in my spaces. The pitch and delay that make the strongest contrast
 * win; another station (keyed otherwise) or a steady carrier gives no contrast and is not taken for my echo.
 */
object EchoCw {
    /**
     * What was found: [recu] when the contrast is at least [CONTRASTE_MIN_DB]; [hz] the pitch heard, [decalageHz] its distance from
     * the expected pitch, [contrasteDb] the marks over the spaces at that pitch (≈ the echo over the noise), [delaiMs] the delay.
     */
    data class Resultat(val recu: Boolean, val hz: Double, val decalageHz: Double, val contrasteDb: Double, val delaiMs: Int, val trames: Int)

    /** Marks over spaces needed to say « écho reçu » (dB). */
    const val CONTRASTE_MIN_DB = 6.0
    /** Under this contrast an echo heard is said to be weak (dB). */
    const val FAIBLE_DB = 10.0
    /** How far from the expected pitch the echo is searched (Hz, each side). */
    const val FENETRE_DEFAUT_HZ = 1_500.0
    /** The longest delay searched (ms): a geostationary hop plus the sound card. */
    const val DELAI_MAX_MS = 1_000

    /**
     * Searches [pcm] ([n] samples at [rate] Hz) for the echo of a message keyed as [plan] (marks and spaces in ms, as
     * [DecodeurCw.manipulation] gives them) that began [debutS] seconds after the first sample (negative: before the audio kept),
     * around [attenduHz] ± [fenetreHz], with a delay of 0 to [delaiMaxMs].
     */
    fun cherche(pcm: FloatArray, n: Int, rate: Int, plan: List<Pair<Boolean, Double>>, debutS: Double, attenduHz: Double,
                fenetreHz: Double = FENETRE_DEFAUT_HZ, delaiMaxMs: Int = DELAI_MAX_MS): Resultat {
        val rien = Resultat(false, attenduHz, 0.0, 0.0, 0, 0)
        if (rate <= 0 || n <= 0 || plan.none { it.first }) return rien
        var taille = 64
        while (taille * 2 <= rate * 0.03) taille *= 2
        if (n < taille * 4) return rien
        val saut = taille / 2
        val bin = rate.toDouble() / taille
        val b0 = ((attenduHz - fenetreHz) / bin).roundToInt().coerceAtLeast(2)
        val b1 = ((attenduHz + fenetreHz) / bin).roundToInt().coerceAtMost(taille / 2 - 2)
        if (b1 - b0 < 2) return rien
        val nb = b1 - b0 + 1
        // The power of each frame in the band searched.
        val nTrames = (minOf(n, pcm.size) - taille) / saut + 1
        val p = Array(nTrames) { FloatArray(nb) }
        val fen = DoubleArray(taille) { 0.5 - 0.5 * cos(2 * PI * it / (taille - 1)) }
        val re = DoubleArray(taille); val im = DoubleArray(taille)
        for (f in 0 until nTrames) {
            val d = f * saut
            for (i in 0 until taille) { re[i] = pcm[d + i] * fen[i]; im[i] = 0.0 }
            Fft.transform(re, im)
            for (k in 0 until nb) { val kk = b0 + k; p[f][k] = (re[kk] * re[kk] + im[kk] * im[kk]).toFloat() }
        }
        // The marks of the plan, in seconds from its start.
        val marques = ArrayList<DoubleArray>()
        var t = 0.0
        for ((bas, ms) in plan) { val s = ms / 1000.0; if (bas) marques += doubleArrayOf(t, t + s); t += s }
        val demi = taille / 2.0 / rate
        // A frame counts as a mark (1), a space (0), or neither (-1: too near an edge, half in each).
        fun etat(x: Double): Int {
            for (m in marques) {
                if (x < m[0] - demi) return 0
                if (x <= m[0] + demi) return -1
                if (x < m[1] - demi) return 1
                if (x <= m[1] + demi) return -1
            }
            return 0
        }
        val pasMs = (saut * 1000.0 / rate).coerceAtLeast(1.0)
        val sOn = DoubleArray(nb); val sOff = DoubleArray(nb)
        var meilleur = -1.0; var kMeilleur = -1; var dMeilleur = 0; var trames = 0
        var dMs = 0.0
        while (dMs <= delaiMaxMs) {
            sOn.fill(0.0); sOff.fill(0.0)
            var nOn = 0; var nOff = 0
            for (f in 0 until nTrames) {
                val centre = (f * saut + taille / 2.0) / rate
                when (etat(centre - debutS - dMs / 1000.0)) {
                    1 -> { nOn++; val l = p[f]; for (k in 0 until nb) sOn[k] += l[k] }
                    0 -> { nOff++; val l = p[f]; for (k in 0 until nb) sOff[k] += l[k] }
                }
            }
            if (nOn >= 3 && nOff >= 3) {
                for (k in 0 until nb) {
                    val r = (sOn[k] / nOn + 1e-12) / (sOff[k] / nOff + 1e-12)
                    if (r > meilleur) { meilleur = r; kMeilleur = k; dMeilleur = dMs.roundToInt(); trames = nOn }
                }
            }
            dMs += pasMs
        }
        if (kMeilleur < 0 || meilleur <= 0.0) return rien
        // The pitch refined on the marks' mean spectrum (parabola on the log of the three lines around the peak).
        var hz = (b0 + kMeilleur) * bin
        if (kMeilleur in 1 until nb - 1) {
            val moy = DoubleArray(3)
            for (f in 0 until nTrames) {
                val centre = (f * saut + taille / 2.0) / rate
                if (etat(centre - debutS - dMeilleur / 1000.0) == 1) for (j in 0..2) moy[j] += p[f][kMeilleur - 1 + j].toDouble()
            }
            val a = ln(moy[0] + 1e-30); val b = ln(moy[1] + 1e-30); val c = ln(moy[2] + 1e-30)
            val den = a - 2 * b + c
            if (den < -1e-12) hz += (0.5 * (a - c) / den).coerceIn(-0.5, 0.5) * bin
        }
        val db = 10.0 * log10(meilleur)
        return Resultat(db >= CONTRASTE_MIN_DB, hz, hz - attenduHz, db, dMeilleur, trames)
    }

    /** The result in words, for the page: « écho reçu, 18 dB, décalé de +35 Hz » or « pas d'écho ». */
    fun texte(r: Resultat?): String = when {
        r == null -> "pas encore mesuré"
        !r.recu -> "pas d'écho"
        else -> "écho reçu, " + r.contrasteDb.roundToInt() + " dB, décalé de " + signe(r.decalageHz.roundToInt()) + " Hz"
    }

    /** Weak: heard, but under [FAIBLE_DB]. */
    fun faible(r: Resultat): Boolean = r.recu && r.contrasteDb < FAIBLE_DB

    private fun signe(v: Int) = (if (v > 0) "+" else if (v < 0) "−" else "") + abs(v)
}

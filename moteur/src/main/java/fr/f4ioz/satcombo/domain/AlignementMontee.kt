/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.domain

import fr.f4ioz.satcombo.sdr.Fft
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Aligning the uplink on a linear transponder from our own signal heard again on the downlink (« l'écho »).
 *
 * Two pure pieces, which key nothing and write nothing:
 *  - [mesure]: the pitch of a tone found in some audio (the echo), with how sure it is;
 *  - [evalue]: the uplink shift that would bring the echo onto the pitch aimed at, kept under a ceiling, proposed and never applied.
 *
 * **Sign.** The return follows the uplink in RF terms (a non-inverting transponder: both move together; an inverting one: they move
 * opposite ways), and the audio follows the downlink by the receive sideband (USB or CW: +1, LSB or CW-R: −1). An echo [e] Hz above its
 * target (in audio) is `signe × e` Hz too high in RF on the downlink, and the uplink is moved by minus that (non-inverting) or plus
 * that (inverting).
 */
object AlignementMontee {
    /** Below this gap (Hz) between the echo and its target the uplink is left alone. */
    const val ZONE_MORTE_HZ = 10.0
    /** The ceiling of a proposed shift (Hz): default, and the bounds of the setting. */
    const val PLAFOND_DEFAUT_HZ = 1500
    const val PLAFOND_MIN_HZ = 200
    const val PLAFOND_MAX_HZ = 2500
    /** The audio searched for an echo, whatever the ceiling (so that an echo far off is said to exceed it, not to be missing). */
    const val RECHERCHE_BAS_HZ = 200.0
    const val RECHERCHE_HAUT_HZ = 3_200.0

    fun plafond(v: Int): Int = v.coerceIn(PLAFOND_MIN_HZ, PLAFOND_MAX_HZ)

    /** +1 for USB and CW, −1 for LSB and CW-R, null for any other mode (never guessed). */
    fun signeReception(mode: String?): Int? = when (mode?.trim()?.uppercase()?.replace("-", "")?.replace(" ", "")) {
        "USB", "CW", "CWU" -> 1
        "LSB", "CWR", "CWL" -> -1
        else -> null
    }

    // ------------------------------------------------------------------------------------------ measure

    /** A tone found: its pitch (Hz), the frames that agree out of those that held a tone, and its strength over the noise (dB). */
    data class Echo(val hz: Double, val trames: Int, val trouvees: Int, val snrDb: Double)

    /** Why no echo was read: nothing there, or several tones that do not agree. */
    enum class Absence { RIEN, AMBIGU }

    /** [echo] when one was read, else [absence]. */
    data class Mesure(val echo: Echo?, val absence: Absence?)

    /** Minimum strength of a frame's peak over the median of the searched band (dB). */
    const val SNR_MIN_DB = 15.0
    /** At least this many frames must agree. */
    const val TRAMES_MIN = 4
    /** Frames agree within this many Hz of the median. */
    const val ACCORD_HZ = 15.0
    /** This share of the frames holding a tone must agree. */
    const val PART_ACCORD = 0.6

    /**
     * The pitch of the tone in [pcm] ([n] samples at [rate] Hz), searched between [basHz] and [hautHz]. Overlapping frames of about
     * 0.17 s are read; a frame counts when its strongest line stands [SNR_MIN_DB] over the median of the band. A keyed tone (CW) is found
     * in the frames that hold a dot or a dash. The answer is the median of the frames that agree: at least [TRAMES_MIN] of them, and
     * [PART_ACCORD] of the frames that held a tone, else [Absence.AMBIGU] (several tones) or [Absence.RIEN].
     */
    fun mesure(pcm: FloatArray, n: Int, rate: Int, basHz: Double = RECHERCHE_BAS_HZ, hautHz: Double = RECHERCHE_HAUT_HZ): Mesure {
        if (rate <= 0 || n <= 0) return Mesure(null, Absence.RIEN)
        var taille = 256
        while (taille * 2 <= rate * 0.2 + 1) taille *= 2
        if (n < taille) return Mesure(null, Absence.RIEN)
        val bin = rate.toDouble() / taille
        val b0 = (basHz / bin).roundToInt().coerceAtLeast(2)
        val b1 = (minOf(hautHz, rate / 2.0 - 2 * bin) / bin).roundToInt().coerceAtMost(taille / 2 - 2)
        if (b1 - b0 < 8) return Mesure(null, Absence.RIEN)
        val fenetre = DoubleArray(taille) { 0.5 - 0.5 * cos(2 * PI * it / (taille - 1)) }
        val re = DoubleArray(taille); val im = DoubleArray(taille)
        val puiss = DoubleArray(taille / 2)
        val trouves = ArrayList<Pair<Double, Double>>()   // (pitch, snr dB)
        var debut = 0
        val saut = taille / 2
        while (debut + taille <= n) {
            for (i in 0 until taille) { re[i] = pcm[debut + i] * fenetre[i]; im[i] = 0.0 }
            Fft.transform(re, im)
            for (k in 0 until taille / 2) puiss[k] = re[k] * re[k] + im[k] * im[k]
            var kMax = b0; var pMax = 0.0
            for (k in b0..b1) if (puiss[k] > pMax) { pMax = puiss[k]; kMax = k }
            val bande = DoubleArray(b1 - b0 + 1) { puiss[b0 + it] }.also { it.sort() }
            val mediane = bande[bande.size / 2]
            if (mediane > 0.0 && pMax > 0.0) {
                val snr = 10.0 * log10(pMax / mediane)
                if (snr >= SNR_MIN_DB && kMax > b0 && kMax < b1) {
                    // Parabolic interpolation on the log magnitude of the three lines around the peak.
                    val a = ln(puiss[kMax - 1] + 1e-30); val b = ln(pMax); val c = ln(puiss[kMax + 1] + 1e-30)
                    val den = a - 2 * b + c
                    val delta = if (den < -1e-12) (0.5 * (a - c) / den).coerceIn(-0.5, 0.5) else 0.0
                    trouves += (kMax + delta) * bin to snr
                }
            }
            debut += saut
        }
        if (trouves.isEmpty()) return Mesure(null, Absence.RIEN)
        val hzTries = trouves.map { it.first }.sorted()
        val mediane = hzTries[hzTries.size / 2]
        val accord = trouves.filter { abs(it.first - mediane) <= ACCORD_HZ }
        if (accord.size < TRAMES_MIN) return Mesure(null, if (trouves.size >= TRAMES_MIN) Absence.AMBIGU else Absence.RIEN)
        if (accord.size < PART_ACCORD * trouves.size) return Mesure(null, Absence.AMBIGU)
        val hz = accord.map { it.first }.sorted().let { it[it.size / 2] }
        return Mesure(Echo(hz, accord.size, trouves.size, accord.map { it.second }.average()), null)
    }

    // ------------------------------------------------------------------------------------------ propose

    enum class Decision {
        /** A shift is proposed (to be applied by the operator, never by itself). */
        PROPOSE,
        /** The echo is already on its target (within [ZONE_MORTE_HZ]). */
        DEJA_ALIGNE,
        /** The shift needed is above the ceiling: nothing proposed. */
        DEPASSE_PLAFOND,
        /** Something is missing (the sense of the transponder, the receive mode, the figures): nothing proposed. */
        INVALIDE
    }

    /**
     * What to do about an echo at [echoHz] when it should be at [cibleHz]: [inverse] the transponder inverts, [signeRx] from
     * [signeReception], [txActuelHz] the uplink shift in force (Hz, the satellite's), [plafondHz] the ceiling of the shift.
     */
    data class Evaluation(val decision: Decision, val ecartEchoHz: Double, val deltaHz: Long, val nouveauTxHz: Long, val plafondHz: Int)

    fun evalue(echoHz: Double, cibleHz: Double, inverse: Boolean?, signeRx: Int?, txActuelHz: Long, plafondHz: Int): Evaluation {
        val plafond = plafond(plafondHz)
        if (inverse == null || signeRx == null || signeRx == 0 || !echoHz.isFinite() || !cibleHz.isFinite())
            return Evaluation(Decision.INVALIDE, 0.0, 0L, txActuelHz, plafond)
        val ecart = echoHz - cibleHz
        val delta = ((if (inverse) 1 else -1) * signeRx * ecart).roundToLong()
        return when {
            abs(ecart) < ZONE_MORTE_HZ -> Evaluation(Decision.DEJA_ALIGNE, ecart, 0L, txActuelHz, plafond)
            abs(delta) > plafond -> Evaluation(Decision.DEPASSE_PLAFOND, ecart, delta, txActuelHz, plafond)
            else -> Evaluation(Decision.PROPOSE, ecart, delta, txActuelHz + delta, plafond)
        }
    }
}

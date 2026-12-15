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
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * **Following one trace's note** through drift (a satellite's residual Doppler, a VFO that slides), the skimmer's
 * and the bench's one way of doing it.
 *
 * - The note is **measured only while the key is down**: a peak near the note standing well over its bin's noise and
 *   within [SOUS_MARQUE_DB] of the trace's own marks. Between letters and words nothing moves it: the old follower
 *   crept towards the loudest hiss around (on a satellite's audio, towards the louder side of the passband) and was
 *   gone when the sender came back.
 * - **A bounded slope**: a measure may move the note only as far as a drift of [VITESSE_HZ_S] could have since it was
 *   last heard (plus [TOLERANCE_HZ] of measuring noise), so a neighbour a little further is not jumped to — it is
 *   another signal, for another trace. A step of the note (a rig's Doppler correction) is found again once the
 *   window has widened; taking a step at once in the middle of an over was tried on the real corpus (twice, with and
 *   without a second look to confirm it): clearly worse, a neighbour came in.
 * - **After a fade** the window widens with the time gone (to [FENETRE_MAX_HZ]) and the level asked of the note
 *   comes down ([REPRISE_DB_S]), so the sender is found again.
 *
 * [regarde] every few blocks with the short level and the noise of every bin of the shared FFT ([CanaliseurCw]).
 */
class SuiviNoteCw(
    hz: Double,
    private val binHz: Double = CanaliseurCw.BIN_HZ,
    /** The search before the note was first heard (a note given roughly, as by a click or the bench's list). */
    private val premierHz: Double = PREMIER_HZ,
    /** How fast the window widens while the note is silent (Hz/s). */
    private val vitesseHzS: Double = VITESSE_HZ_S,
) {
    /** The note now (Hz, same reference as the spectrum's centre given to [regarde]). */
    @Volatile var hz: Double = hz; private set
    /** When the note was last heard (ms; −1: not yet). */
    var vuMs: Long = -1L; private set
    /** The trace's marks over their noise (dB, followed). */
    var niveauDb: Double = Double.NaN; private set

    /**
     * One look at [m] ms. [court] / [plancher]: each bin's short power and noise (linear, the FFT's bins in order of
     * frequency, the centre at index size / 2 standing for [centreHz]); only bins [de] until [a] are looked at.
     * True when the note was heard (and followed) this time.
     */
    fun regarde(m: Long, court: FloatArray, plancher: FloatArray, centreHz: Double, de: Int = 0, a: Int = court.size): Boolean {
        val n = court.size
        val silenceS = if (vuMs < 0) 0.0 else (m - vuMs) / 1000.0
        // Not heard yet (a note given roughly): a wider search.
        val permis = if (vuMs < 0) premierHz else min(FENETRE_MAX_HZ, TOLERANCE_HZ + vitesseHzS * silenceS)
        // The first time, only a clear mark (a hiss peak taken first would hold the note away from the sender).
        val seuilDb = if (niveauDb.isNaN()) PREMIER_DB else max(PRESENT_DB, niveauDb - SOUS_MARQUE_DB - REPRISE_DB_S * silenceS)
        val seuil = Math.pow(10.0, seuilDb / 10).toFloat()
        val kc = n / 2 + (hz - centreHz) / binHz
        val k1 = max(max(de, 1), floor(kc - permis / binHz).toInt())
        val k2 = min(min(a, n) - 2, ceil(kc + permis / binHz).toInt())
        var fMeilleur = Double.NaN; var rMeilleur = 0f; var dMeilleur = Double.MAX_VALUE
        for (k in k1..k2) {
            val b = plancher[k]
            if (b <= 0f) continue
            val y1 = court[k]
            if (y1 < seuil * b || y1 < court[k - 1] || y1 < court[k + 1]) continue
            // The peak between bins: a parabola through the three levels in dB.
            val l0 = log10(max(court[k - 1], 1e-30f)); val l1 = log10(y1); val l2 = log10(max(court[k + 1], 1e-30f))
            val den = l0 - 2 * l1 + l2
            val d = if (den < 0f) (0.5f * (l0 - l2) / den).coerceIn(-0.5f, 0.5f) else 0f
            val f = centreHz + (k + d - n / 2) * binHz
            val ecart = abs(f - hz)
            if (ecart > permis) continue
            // The nearest peak is the note; another one further is a neighbour (its own trace).
            if (ecart < dMeilleur) { dMeilleur = ecart; fMeilleur = f; rMeilleur = y1 / b }
        }
        if (fMeilleur.isNaN()) return false
        // Found again further than a measure's noise (after a silence, a fade): taken at once — moved only a share of
        // the way, it would stand outside the next look's narrow window.
        hz = if (dMeilleur > TOLERANCE_HZ) fMeilleur else hz + ALPHA * (fMeilleur - hz)
        val rDb = 10 * log10(rMeilleur.toDouble())
        niveauDb = if (niveauDb.isNaN()) rDb else 0.9 * niveauDb + 0.1 * rDb
        vuMs = m
        return true
    }

    /** The note moved by hand or by the radio (a new frequency): followed from there. */
    fun place(hz: Double) { this.hz = hz }

    /**
     * The narrow channel's fine tuning: the channeliser cuts it on a whole bin (23.4 Hz apart), this turns it by
     * what is left so the note sits on 0 Hz, phase-continuous from block to block.
     */
    class Decaleur(private val fs: Int = CanaliseurCw.DEBIT_CANAL) {
        private var phase = 0.0

        /** [n] complex samples of [x] (I, Q interleaved) turned by −[hz] Hz, in place. */
        fun decale(x: FloatArray, n: Int, hz: Double) {
            val pas = -2 * PI * hz / fs
            var c = cos(phase); var s = sin(phase)
            val cp = cos(pas); val sp = sin(pas)
            for (i in 0 until n) {
                val re = x[2 * i]; val im = x[2 * i + 1]
                x[2 * i] = (re * c - im * s).toFloat(); x[2 * i + 1] = (re * s + im * c).toFloat()
                val c2 = c * cp - s * sp; s = s * cp + c * sp; c = c2
            }
            phase = (phase + n * pas) % (2 * PI)
        }

        companion object {
            /** What is left of [decalageHz] once cut on the nearest bin of [binHz]. */
            fun reste(decalageHz: Double, binHz: Double = CanaliseurCw.BIN_HZ): Double = decalageHz - Math.round(decalageHz / binHz) * binHz
        }
    }

    companion object {
        /** A peak this far over its bin's noise may be the key down. */
        const val PRESENT_DB = 10.0
        /** The first mark heard must stand this far over its noise. */
        const val PREMIER_DB = 15.0
        /** …and within this of the trace's marks (a strong note's silence is not taken for its hiss). */
        const val SOUS_MARQUE_DB = 10.0
        /** After a fade the level asked comes down by so much a second (the sender comes back weaker). */
        const val REPRISE_DB_S = 1.0
        /** A measure's own noise (Hz). */
        const val TOLERANCE_HZ = 14.0
        /**
         * How fast the window widens while the note is silent (Hz/s): a satellite's drift after the Doppler correction
         * (up to about 8 Hz/s) and the rig's correction steps; 8, 14 and 20 were measured on the real corpus, 14 kept.
         */
        const val VITESSE_HZ_S = 14.0
        /** The search before the note was first heard (Hz). */
        const val PREMIER_HZ = 50.0
        /** The widest search, after a long fade (Hz). */
        const val FENETRE_MAX_HZ = 90.0
        /** A measure moves the note by this share of the way. */
        const val ALPHA = 0.25
    }
}

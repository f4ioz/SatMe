/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.phonie

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Cuts the voice out of a 16 kHz stream: what is said between two silences,
 * one piece per over, for the speech recogniser.
 *
 * Per 20 ms frame: the energy against a noise floor followed from below
 * (falls at once, climbs 0.5 dB/s), and the speech band (300–3400 Hz)
 * against the hiss above 4 kHz. Voice opens a piece (with 300 ms before
 * it), 800 ms without voice closes it. A piece shorter than [minS], or
 * that is only noise (too few voiced frames, no syllables: a flat level),
 * is dropped; one longer than [maxS] is cut at its quietest frame of the
 * last 4 s, or last quarter when shorter (the rest begins the next piece, marked [Segment.suite]). A
 * closed squelch is silence, and does not move the floor. The piece still
 * open can be read as it grows ([enCours]: a live, provisional transcript).
 *
 * « Traduction parlée » wants the phrase sooner than the over: with [pausePhraseS] (0: off, the usual cut), a shorter pause
 * closes a piece already [minPhraseS] long, at the end of its phrase; the next piece, begun within [SUITE_S], is marked
 * [Segment.suite] (the same over). With [voisement], the pause is told by the voice itself: no voiced sound (a pitch: the
 * speech band's normalised autocorrelation over 40 ms above [VOISEMENT] at a lag of 2.5 to 14 ms) for [pausePhraseS]. On an
 * FM downlink with the squelch open, the hiss between phrases is louder than the voice that quietens it and the receiver's
 * filter takes away what lies above 4 kHz: the level says nothing there, the pitch does (bench of 2026-12-07 on ISS, FO-29
 * and UNNE-1B passes). A piece with too little voiced sound in it ([VOISE_MIN_S]) is then dropped as noise; one at its longest
 * is cut in its longest unvoiced stretch.
 */
class DecoupeVoix(
    val rate: Int = 16_000,
    private val minS: Double = 1.0,
    private val maxS: Double = 25.0,
    /** dB above the floor to open; to stay open. */
    private val seuilOuvreDb: Double = 7.0,
    private val seuilTientDb: Double = 4.0,
    /** A pause this long (s) ends a phrase long enough ([minPhraseS]); 0: only the usual 800 ms ends a piece. */
    private val pausePhraseS: Double = 0.0,
    private val minPhraseS: Double = 1.5,
    /** The pause told by the pitch (see above). */
    private val voisement: Boolean = false,
) {
    /**
     * A piece of voice: its first sample (counted from the stream's start), its samples, how it sounded; [suite]: it goes on
     * from a piece cut at [maxS] (the same over).
     */
    class Segment(val debut: Long, val pcm: FloatArray, val voixDb: Double, val fractionVoisee: Double, val suite: Boolean = false) {
        val dureeS: Double get() = pcm.size / 16_000.0
    }

    private val trame = rate / 50
    private val avant = 15          // frames kept before the voice (300 ms)
    private val tenue = 40          // frames of silence that close (800 ms)

    private var bruitDb = Double.NaN
    private var lu = 0L             // samples taken in so far
    private val cours = FloatArray(trame)
    private var nCours = 0

    // The piece being cut.
    private var ouvert = false
    private var pieceDebut = 0L
    private var pieceSuite = false
    private val trames = ArrayList<FloatArray>()
    private val energies = ArrayList<Double>()
    private val voisees = ArrayList<Boolean>()
    private var silence = 0
    private val passe = ArrayDeque<FloatArray>()
    /** Frames of pause that end a phrase (0: off). */
    private val tenuePhrase = if (pausePhraseS > 0) Math.round(pausePhraseS * 50).toInt().coerceIn(5, tenue) else 0
    /** The last frame (stream count) of the last piece closed at a phrase's end, −1 when none. */
    private var finPhrase = -1L
    /** Per frame of the piece: voiced (a pitch), for [voisement]. */
    private val periodiques = ArrayList<Boolean>()
    /** Frames since the last voiced one. */
    private var sansVoisement = 0
    /** The speech band of this frame and the one before (the pitch is looked for over both). */
    private var bande = FloatArray(trame)
    private var bandeAvant = FloatArray(trame)

    // Speech band and hiss band, second-order sections.
    private val passeHaut300 = Biquad.passeHaut(300.0, rate)
    private val passeBas3400 = Biquad.passeBas(3400.0, rate)
    private val passeHaut4000 = Biquad.passeHaut(4000.0, rate)

    /** The noise floor now (dBFS), NaN before the first frame. */
    val bruit: Double get() = bruitDb

    /** True while a piece is open. */
    val enVoix: Boolean get() = ouvert

    /** The open piece's first sample, −1 when none. */
    val debutEnCours: Long get() = if (ouvert) pieceDebut else -1L

    /**
     * Feeds [x] (16 kHz, −1…1). [squelch]: the receiver's gate when known
     * (false = closed: silence). Returns the pieces closed meanwhile.
     */
    fun pousse(x: FloatArray, n: Int = x.size, squelch: Boolean? = null): List<Segment> {
        var sortis: MutableList<Segment>? = null
        var i = 0
        while (i < n) {
            val k = minOf(trame - nCours, n - i)
            System.arraycopy(x, i, cours, nCours, k)
            nCours += k; i += k
            if (nCours == trame) {
                nCours = 0
                trameEntiere(cours.copyOf(), squelch)?.let { (sortis ?: ArrayList<Segment>().also { l -> sortis = l }).add(it) }
            }
        }
        return sortis ?: emptyList()
    }

    /**
     * The piece open now, as far as it goes (a copy; nothing closed or changed), or null: none, shorter than [minS], or
     * not yet half a second of voice in it. For a provisional transcript: the closed piece, its final one, may differ.
     */
    fun enCours(): Segment? {
        if (!ouvert || trames.size * trame < minS * rate) return null
        val nVoix = voisees.count { it }
        if (nVoix * trame < 0.5 * rate) return null
        val pcm = FloatArray(trames.size * trame)
        for (j in trames.indices) System.arraycopy(trames[j], 0, pcm, j * trame, trame)
        return Segment(pieceDebut, pcm, 0.0, nVoix.toDouble() / trames.size, pieceSuite)
    }

    /** Closes the piece in progress (the source stopping). */
    fun vide(): Segment? = if (ouvert) ferme(trames.size) else null

    /** Forgets everything (a new source). */
    fun reinitialise() {
        bruitDb = Double.NaN; ouvert = false; trames.clear(); energies.clear(); voisees.clear(); passe.clear(); silence = 0; nCours = 0
        finPhrase = -1L; periodiques.clear(); sansVoisement = 0; bande.fill(0f); bandeAvant.fill(0f)
        passeHaut300.reset(); passeBas3400.reset(); passeHaut4000.reset()
    }

    private fun trameEntiere(t: FloatArray, squelch: Boolean?): Segment? {
        val debut = lu
        lu += trame
        var e = 0.0; var eVoix = 0.0; var eHaut = 0.0
        val b = bandeAvant; bandeAvant = bande; bande = b
        for ((k, s) in t.withIndex()) {
            e += s * s
            val v = passeBas3400.f(passeHaut300.f(s.toDouble()))
            bande[k] = v.toFloat()
            eVoix += v * v
            val h = passeHaut4000.f(s.toDouble())
            eHaut += h * h
        }
        val db = 10 * log10(e / trame + 1e-12)
        val ferme = squelch == false
        // Digital silence or a closed squelch says nothing of the noise.
        if (!ferme && db > -100) {
            bruitDb = when {
                bruitDb.isNaN() -> db
                db < bruitDb -> bruitDb + (db - bruitDb) * 0.3
                else -> bruitDb + 0.01
            }
        }
        val dessus = if (ferme || bruitDb.isNaN()) -99.0 else db - bruitDb
        // Hiss louder than the speech band is not a voice (FM noise, a squelch tail).
        val bandeOk = 10 * log10(eVoix + 1e-15) > 10 * log10(eHaut + 1e-15) + 3
        val voix = bandeOk && dessus > (if (ouvert) seuilTientDb else seuilOuvreDb)
        val periodique = voisement && !ferme && voise()
        sansVoisement = if (periodique) 0 else sansVoisement + 1
        if (!ouvert) {
            passe.addLast(t)
            if (passe.size > avant) passe.removeFirst()
            if (!voix) return null
            ouvert = true; silence = 0
            // Begun right after a phrase closed: the same over going on.
            pieceSuite = finPhrase >= 0 && debut / trame - finPhrase <= Math.round(SUITE_S * 50)
            pieceDebut = debut - (passe.size - 1) * trame
            for (p in passe) { trames += p; energies += -99.0; voisees += false; periodiques += false }
            energies[energies.size - 1] = dessus; voisees[voisees.size - 1] = true; periodiques[periodiques.size - 1] = periodique
            passe.clear()
            return null
        }
        trames += t; energies += dessus; voisees += voix; periodiques += periodique
        silence = if (voix) 0 else silence + 1
        if (silence >= tenue) return ferme(trames.size - (tenue - avant).coerceAtLeast(0))
        // The end of a phrase: a shorter pause (no voice, or no pitch), the piece long enough; 200 ms of the pause kept (a last
        // unvoiced consonant, and Whisper hears the phrase end).
        val pause = if (voisement) sansVoisement else silence
        if (tenuePhrase in 1..pause && (trames.size - pause) * trame >= minPhraseS * rate) {
            finPhrase = debut / trame
            return ferme(trames.size - pause + minOf(pause, 10))
        }
        if (voisement && trames.size * trame >= maxS * rate) {
            // At its longest: in the longest unvoiced stretch of the last 4 s (its middle), the rest kept for the next piece.
            val de = (trames.size - minOf(200, (maxS * 50 / 4).toInt())).coerceAtLeast(trames.size / 2)
            var meilleur = 0; var coupe = trames.size; var run = 0
            for (j in de until trames.size) {
                run = if (periodiques[j]) 0 else run + 1
                if (run > meilleur) { meilleur = run; coupe = j + 1 - run / 2 }
            }
            return ferme(coupe, garde = true)
        }
        if (trames.size * trame >= maxS * rate) {
            // At the quietest frame of the last 4 s (of the last quarter for short pieces: less left over, its text sooner), the rest kept for the next piece.
            val de = (trames.size - minOf(200, (maxS * 50 / 4).toInt())).coerceAtLeast(trames.size / 2)
            var coupe = trames.size
            var min = Double.MAX_VALUE
            for (j in de until trames.size) if (energies[j] < min) { min = energies[j]; coupe = j + 1 }
            return ferme(coupe, garde = true)
        }
        return null
    }

    /**
     * Whether the last 40 ms of the speech band hold a pitch: the normalised autocorrelation's best peak at a lag of 2.5 ms
     * (400 Hz) to 14 ms (70 Hz) reaches [VOISEMENT]. Hiss stays far under it; a vowel is well above.
     */
    private fun voise(): Boolean {
        val n = 2 * trame
        val x = FloatArray(n)
        bandeAvant.copyInto(x, 0); bande.copyInto(x, trame)
        var e = 0.0
        for (v in x) e += v * v
        if (e < 1e-9) return false
        val lMin = rate / 400; val lMax = minOf(rate * 14 / 1000, n / 2)
        var meilleur = 0.0
        for (l in lMin..lMax) {
            var c = 0.0; var e1 = 0.0; var e2 = 0.0
            var i = 0
            while (i + l < n) { val a = x[i]; val b = x[i + l]; c += a * b; e1 += a * a; e2 += b * b; i++ }
            if (c > 0) { val r = c / sqrt(e1 * e2 + 1e-12); if (r > meilleur) meilleur = r }
        }
        return meilleur >= VOISEMENT
    }

    /** Closes the piece after its first [nb] frames; [garde]: the rest begins the next one. */
    private fun ferme(nb: Int, garde: Boolean = false): Segment? {
        val nbT = nb.coerceIn(0, trames.size)
        val pcm = FloatArray(nbT * trame)
        for (j in 0 until nbT) System.arraycopy(trames[j], 0, pcm, j * trame, trame)
        val nVoix = (0 until nbT).count { voisees[it] }
        val nPeriodiques = (0 until nbT).count { periodiques[it] }
        val niveauxVoises = (0 until nbT).filter { periodiques[it] }.map { energies[it] }
        val niveaux = (0 until nbT).filter { voisees[it] }.map { energies[it] }
        val debut = pieceDebut
        val suite = pieceSuite
        if (garde && nbT < trames.size) {
            val reste = trames.subList(nbT, trames.size).toList()
            val re = energies.subList(nbT, energies.size).toList()
            val rv = voisees.subList(nbT, voisees.size).toList()
            val rp = periodiques.subList(nbT, periodiques.size).toList()
            trames.clear(); energies.clear(); voisees.clear(); periodiques.clear()
            trames += reste; energies += re; voisees += rv; periodiques += rp
            pieceDebut = debut + nbT.toLong() * trame
            pieceSuite = true
            silence = 0
        } else {
            trames.clear(); energies.clear(); voisees.clear(); periodiques.clear(); ouvert = false; silence = 0
        }
        val duree = pcm.size.toDouble() / rate
        if (duree < minS || nVoix * trame < 0.5 * rate) return null
        // Told by the pitch: too little voiced sound is no phrase (hiss, a squelch tail); a level that stays flat may be the
        // quietened FM carrier under the voice, so only the pitch judges.
        if (voisement) {
            if (nPeriodiques * trame < VOISE_MIN_S * rate) return null
            // A steady tone (a carrier, a whistle) is voiced all along at one level: no phrase either.
            // (frame to frame its level hardly moves: under 0.3 dB for most frames, where syllables move it by several)
            val pas = niveauxVoises.zipWithNext { x, y -> Math.abs(y - x) }.sorted()
            if (nPeriodiques > 0.9 * nbT && pas.isNotEmpty() && pas[pas.size / 2] < 0.3) return null
            return Segment(debut, pcm, 0.0, nVoix.toDouble() / nbT, suite)
        }
        val moyenne = niveaux.average()
        val ecart = sqrt(niveaux.sumOf { (it - moyenne) * (it - moyenne) } / niveaux.size)
        // A flat level (a carrier, steady hiss) has no syllables.
        if (ecart < 2.0) return null
        val haut = niveaux.sorted()[(niveaux.size * 9) / 10]
        if (haut < 10.0) return null
        return Segment(debut, pcm, haut, nVoix.toDouble() / nbT, suite)
    }

    /** One RBJ second-order section. */
    private class Biquad(val b0: Double, val b1: Double, val b2: Double, val a1: Double, val a2: Double) {
        private var x1 = 0.0; private var x2 = 0.0; private var y1 = 0.0; private var y2 = 0.0
        fun f(x: Double): Double {
            val y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
            x2 = x1; x1 = x; y2 = y1; y1 = y
            return y
        }
        fun reset() { x1 = 0.0; x2 = 0.0; y1 = 0.0; y2 = 0.0 }

        companion object {
            private const val Q = 0.7071
            fun passeBas(f: Double, rate: Int): Biquad {
                val w = 2 * PI * f / rate; val a = sin(w) / (2 * Q); val c = cos(w); val a0 = 1 + a
                return Biquad((1 - c) / 2 / a0, (1 - c) / a0, (1 - c) / 2 / a0, -2 * c / a0, (1 - a) / a0)
            }
            fun passeHaut(f: Double, rate: Int): Biquad {
                val w = 2 * PI * f / rate; val a = sin(w) / (2 * Q); val c = cos(w); val a0 = 1 + a
                return Biquad((1 + c) / 2 / a0, -(1 + c) / a0, (1 + c) / 2 / a0, -2 * c / a0, (1 - a) / a0)
            }
        }
    }

    companion object {
        /** A piece begun this soon (s) after a phrase closed goes on from it ([Segment.suite]). */
        const val SUITE_S = 1.5
        /** The autocorrelation peak that makes a frame voiced. */
        const val VOISEMENT = 0.55
        /** A piece with less voiced sound than this (s) is no phrase ([voisement]). */
        const val VOISE_MIN_S = 0.3

        /** The cutter for « Traduction parlée »: phrases ended by a 0.4 s pause without pitch, 12 s at most. */
        fun parPhrase(maxS: Double = 12.0, pauseS: Double = 0.4): DecoupeVoix = DecoupeVoix(maxS = maxS, pausePhraseS = pauseS, minPhraseS = 1.2, voisement = true)

        /** Brings a piece to about −20 dBFS RMS (at most +30 dB, never clipping). */
        fun normalise(x: FloatArray): FloatArray {
            if (x.isEmpty()) return x
            var e = 0.0; var crete = 0f
            for (s in x) { e += s * s; crete = maxOf(crete, Math.abs(s)) }
            val rms = sqrt(e / x.size)
            if (rms < 1e-9 || crete < 1e-9) return x
            val g = minOf(0.1 / rms, 31.6, 0.99 / crete)
            return FloatArray(x.size) { (x[it] * g).toFloat() }
        }
    }
}

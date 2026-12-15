/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.station

/**
 * The level SatMe itself sends to the rig (FT8/FT4, Tune, « Régler le niveau »): peak and RMS, in dBFS, of the samples handed to the
 * sound path, closed every [fenetreMs] (about ten readings a second). Idle (nothing pushed for [reposMs]): no reading.
 * Also keeps the highest peak and the samples counted since [debut] (one over), for the « no modulation » diagnosis.
 */
class NiveauEmis(private val fenetreMs: Long = 100L, private val reposMs: Long = 600L) {

    data class Lecture(val creteDb: Double, val rmsDb: Double, val t: Long)

    private var debutFenetre = Long.MIN_VALUE
    private var crete = 0.0
    private var somme = 0.0
    private var n = 0L
    @Volatile private var derniere: Lecture? = null
    @Volatile var creteMaxOver: Double = 0.0; private set
    @Volatile var echantillonsOver: Long = 0L; private set

    /** A new over: its maximum and its count start again. */
    @Synchronized fun debut() { creteMaxOver = 0.0; echantillonsOver = 0L }

    /** [k] samples of [pcm] handed to the sound path at [t]. */
    @Synchronized fun pousse(pcm: ShortArray, k: Int, t: Long) {
        if (debutFenetre == Long.MIN_VALUE || t - debutFenetre > reposMs) { debutFenetre = t; crete = 0.0; somme = 0.0; n = 0 }
        for (i in 0 until minOf(k, pcm.size)) {
            val a = pcm[i] / 32768.0
            val m = kotlin.math.abs(a)
            if (m > crete) crete = m
            somme += a * a
        }
        n += minOf(k, pcm.size)
        echantillonsOver += minOf(k, pcm.size)
        if (crete > creteMaxOver) creteMaxOver = crete
        if (t - debutFenetre >= fenetreMs && n > 0) {
            derniere = Lecture(dbfs(crete), dbfs(Math.sqrt(somme / n)), t)
            debutFenetre = t; crete = 0.0; somme = 0.0; n = 0
        }
    }

    /** The last closed window, null when idle. */
    fun lecture(t: Long): Lecture? = derniere?.takeIf { t - it.t < reposMs }

    /** The highest peak of the over, dBFS (−∞ when silent or nothing pushed). */
    val creteMaxOverDb: Double get() = dbfs(creteMaxOver)

    companion object {
        /** dBFS of a linear amplitude (full scale = 1), −∞ for silence. */
        fun dbfs(a: Double): Double = if (a <= 0.0) Double.NEGATIVE_INFINITY else 20 * Math.log10(a)

        /** Peak and RMS (linear, full scale = 1) of the first [k] samples. */
        fun mesure(pcm: ShortArray, k: Int = pcm.size): Pair<Double, Double> {
            var c = 0.0; var s = 0.0
            val m = minOf(k, pcm.size)
            for (i in 0 until m) { val a = pcm[i] / 32768.0; if (kotlin.math.abs(a) > c) c = kotlin.math.abs(a); s += a * a }
            return c to (if (m == 0) 0.0 else Math.sqrt(s / m))
        }

        /** A dBFS value for the page: one decimal, null for −∞. */
        fun arrondi(db: Double): Double? = if (db.isInfinite() || db.isNaN()) null else Math.round(db * 10) / 10.0
    }
}

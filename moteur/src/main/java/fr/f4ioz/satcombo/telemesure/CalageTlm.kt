/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.telemesure

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Automatic tuning of the receiver for telemetry (receive only), on the model of the SSTV one:
 * the carrier's offset measured on each **valid** frame is filtered (median of the last few) and
 * the receiver is nudged slowly, by bounded steps, never beyond [plafondHz] in all.
 *
 * - nothing moves without [minValides] valid frames since the last move (the measures taken
 *   before a move are stale: they are dropped);
 * - nothing moves in a silence (no valid frame for [silenceMs]) or when the signal is lost:
 *   the window is emptied, the correction held where it is;
 * - a dead zone ([zoneMorteHz]) leaves a small offset alone;
 * - [remet] (new pass, new satellite) gives the correction back.
 *
 * Pure logic: the caller feeds [mesure] and calls [pas] about once a second, then applies the
 * returned Hz to the receiver's RX fine tuning (never a TX frequency).
 */
class CalageTlm(
    /** The most the correction may add up to (Hz, either way). */
    val plafondHz: Int,
    private val pasMaxHz: Int = 60,
    private val minValides: Int = 3,
    private val fenetre: Int = 9,
    private val zoneMorteHz: Int = 40,
    private val silenceMs: Long = 20_000L,
) {
    private val mesures = ArrayList<Double>()
    private var derniereValideMs = Long.MIN_VALUE / 2
    private var depuisDernierPas = 0

    /** What was added to the receiver since the last [remet] (Hz). */
    @Volatile var cumulHz = 0; private set
    /** The offset still seen after filtering, the last time (Hz); NaN before any. */
    @Volatile var residuHz = Double.NaN; private set
    @Volatile var etat = Etat.ATTENTE; private set

    enum class Etat { ATTENTE, MESURE, CALE, SILENCE, PLAFOND }

    /** A valid frame's measured offset ([ecartHz]: the carrier above the listened frequency, positive) at [tMs]. */
    @Synchronized
    fun mesure(ecartHz: Double, tMs: Long) {
        if (ecartHz.isNaN() || ecartHz.isInfinite()) return
        mesures.add(ecartHz.coerceIn(-4.0 * plafondHz, 4.0 * plafondHz))
        while (mesures.size > fenetre) mesures.removeAt(0)
        derniereValideMs = tMs
        depuisDernierPas++
    }

    /** The move to make now (Hz, receiver; 0 most of the time). */
    @Synchronized
    fun pas(tMs: Long, signal: Boolean): Int {
        if (!signal || tMs - derniereValideMs > silenceMs) {
            // The measures are old: dropped. What is applied stays.
            mesures.clear(); depuisDernierPas = 0
            if (derniereValideMs > Long.MIN_VALUE / 4) etat = Etat.SILENCE
            return 0
        }
        if (depuisDernierPas < minValides || mesures.size < minValides) { etat = if (cumulHz != 0) Etat.CALE else Etat.MESURE; return 0 }
        val tri = mesures.sorted()
        val med = if (tri.size % 2 == 1) tri[tri.size / 2] else (tri[tri.size / 2 - 1] + tri[tri.size / 2]) / 2
        residuHz = med
        if (abs(med) <= zoneMorteHz) { etat = Etat.CALE; return 0 }
        // Half of the offset, bounded: the next frames tell how it went.
        var d = (med / 2).roundToInt().coerceIn(-pasMaxHz, pasMaxHz)
        val futur = (cumulHz + d).coerceIn(-plafondHz, plafondHz)
        d = futur - cumulHz
        if (d == 0) { etat = Etat.PLAFOND; return 0 }
        cumulHz = futur
        mesures.clear(); depuisDernierPas = 0
        etat = if (abs(cumulHz) >= plafondHz) Etat.PLAFOND else Etat.CALE
        return d
    }

    /** A new pass or satellite: the window is emptied; the caller takes the cumulated Hz back from the receiver. */
    @Synchronized
    fun remet(): Int {
        val c = cumulHz
        mesures.clear(); cumulHz = 0; depuisDernierPas = 0; residuHz = Double.NaN; etat = Etat.ATTENTE
        derniereValideMs = Long.MIN_VALUE / 2
        return c
    }

    companion object {
        /** The ceiling by mode (Hz): what a Doppler loop's calibration error may be, not what a drifting rig may cause. */
        fun plafondPour(mode: String): Int = when (mode) {
            "paquets" -> 3_000
            "bpsk" -> 1_000
            "afsk" -> 1_000
            "genesis" -> 600
            else -> 500
        }
    }
}

/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.domain

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * The PC-clock instant of every sample of a sound that comes in blocks: each block's arrival time smoothed by a second-order
 * delay-locked loop (the classic audio "DLL time filter"), which also follows the card's real rate. A block's arrival is late by a
 * few ms that change from block to block (the reading thread, the other listeners before), and the card's crystal is not the
 * PC's (−50 ppm measured on the IC-9700's codec, 12/12/2026: 60 ms over 20 minutes when samples are just counted). The loop
 * keeps both out: a few ms of noise at most, no drift.
 *
 * Instants are those of arrival (the sound's own lateness, a constant, is not removed). A jump larger than [sautMaxMs] (a
 * cut in the sound, a clock set, the decoders far behind) starts the loop again from that block.
 */
class HorlogeSon(
    cadenceNominale: Double,
    /** The loop's bandwidth: its arrival noise averaged over some seconds, a change of rate followed in about a minute. */
    private val bandeHz: Double = BANDE_HZ,
    private val sautMaxMs: Double = SAUT_MAX_MS,
) {
    /** Samples counted so far: the next sample's index. */
    var compte = 0L
        private set
    /** The estimated instant (ms) of sample [compte], i.e. just after the last block; NaN before any block. */
    private var finMs = Double.NaN
    private var msParEchantillon = 1000.0 / cadenceNominale
    /** Times the loop was started again on a jump. */
    var reprises = 0
        private set

    /** The card's rate as the loop measures it against the PC's clock. */
    val cadenceMesuree: Double get() = 1000.0 / msParEchantillon

    /** A block of [n] samples has just come, at [arriveeMs] on the PC's clock. */
    fun bloc(n: Int, arriveeMs: Long) {
        if (n <= 0) return
        val prevu = if (finMs.isNaN()) Double.NaN else finMs + n * msParEchantillon
        compte += n
        val e = arriveeMs - prevu
        if (prevu.isNaN() || abs(e) > sautMaxMs) {
            if (!prevu.isNaN()) reprises++
            finMs = arriveeMs.toDouble()
            return
        }
        // Adriaensen's DLL: the phase pulled by b·e, the period by c·e, with ω = 2π·B·(block's duration).
        val w = 2.0 * PI * bandeHz * n * msParEchantillon / 1000.0
        finMs = prevu + sqrt(2.0) * w * e
        msParEchantillon += w * w * e / n
    }

    /** The instant (PC ms) of sample [index] (counted as [bloc] counts them); null before any block. */
    fun instantMs(index: Long): Double? = if (finMs.isNaN()) null else finMs - (compte - index) * msParEchantillon

    companion object {
        const val BANDE_HZ = 0.05
        const val SAUT_MAX_MS = 250.0
    }
}

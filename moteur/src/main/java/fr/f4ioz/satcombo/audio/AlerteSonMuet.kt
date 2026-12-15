/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.audio

/**
 * « Carte son muette »: the listened input has been giving blocks for [dureeMs] but
 * none whose peak reached [seuilDbfs]. A receiver's hiss sits far above −60 dBFS, so
 * a peak under it that long means the card is not the radio's audio interface (the
 * system's default device picked by mistake, a microphone input left unplugged, the
 * AF level at zero) — not a quiet band. The alert goes at the first block that
 * rises above the threshold. Pure: the time is handed in, nothing is opened.
 */
class AlerteSonMuet(val seuilDbfs: Double = -60.0, val dureeMs: Long = 10_000L) {
    /** The threshold as a sample value (16 bits). */
    private val seuilCrete = (32768.0 * Math.pow(10.0, seuilDbfs / 20.0)).toInt().coerceAtLeast(1)

    @Volatile private var debutMs = 0L
    @Volatile private var dernierSonMs = 0L
    @Volatile private var dernierBlocMs = 0L

    /** The listening starts (or starts over: another card) at [t]. */
    fun demarre(t: Long) { debutMs = t; dernierSonMs = t; dernierBlocMs = 0L }

    /** Nothing listened any more. */
    fun arrete() { debutMs = 0L; dernierSonMs = 0L; dernierBlocMs = 0L }

    /** A block of peak [crete] (0..32768) arrived at [t]. */
    fun bloc(crete: Int, t: Long) {
        if (debutMs == 0L) debutMs = t.also { dernierSonMs = it }
        dernierBlocMs = t
        if (crete >= seuilCrete) dernierSonMs = t
    }

    /**
     * Mute at [t]? Only while blocks keep coming (a card that sends nothing is
     * [RepriseCarte]'s case, not this one) and nothing rose above the threshold for [dureeMs].
     */
    fun muet(t: Long): Boolean = debutMs != 0L && dernierBlocMs != 0L && t - dernierBlocMs < 3_000L && t - dernierSonMs >= dureeMs

    /** How long it has been mute (ms), 0 when not. */
    fun silenceMs(t: Long): Long = if (muet(t)) t - dernierSonMs else 0L
}

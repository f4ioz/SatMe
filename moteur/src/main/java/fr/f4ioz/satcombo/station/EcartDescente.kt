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
 * The gap, at each instant of the last minute, between the downlink really written to the rig and the ideal one (the Doppler of
 * that very instant): what the CAT's steps leave in the audio. The Doppler loop notes the ideal each round ([ancre]: a value and
 * its slope, the curve between two rounds is a straight line) and each write ([ecrit]); the FT8/FT4 decoder asks [ecartHz] for
 * the instants of its slot and takes that gap back out of its own copy of the sound (`DecalageAudio`).
 *
 * Unknown (null) when nothing was noted near the instant asked: the operator holding the dial, no fresh Doppler, another satellite.
 * Thread-safe: the loop writes, the decoder's thread reads.
 */
class EcartDescente(private val gardeMs: Long = GARDE_MS) {

    private class Ancre(val tMs: Long, val idealeHz: Double, val penteHzS: Double, val signe: Int)
    private class Ecrit(val tMs: Long, val hz: Long)

    private val ancres = ArrayDeque<Ancre>()
    private val ecrits = ArrayDeque<Ecrit>()

    /**
     * The ideal downlink at [tMs] (sky Hz, offsets included) and how fast it moves (Hz/s). [signe]: how the audio moves when the
     * dial goes up (−1 in USB, the signal goes down; +1 in LSB), times the converter's sense.
     */
    @Synchronized fun ancre(tMs: Long, idealeHz: Double, penteHzS: Double, signe: Int) {
        ancres.addLast(Ancre(tMs, idealeHz, penteHzS, signe)); purge(tMs)
    }

    /** The loop wrote [hz] (sky) to the rig; [tMs]: when the rig had it. */
    @Synchronized fun ecrit(tMs: Long, hz: Long) { ecrits.addLast(Ecrit(tMs, hz)); purge(tMs) }

    /** Nothing noted stands any more (the operator's hand, the fine Doppler off, another satellite). */
    @Synchronized fun oublie() { ancres.clear(); ecrits.clear() }

    /**
     * Written − ideal at [tMs], in sky Hz, with the audio's sign: the Hz to ADD to the audio at that instant so that the decoder
     * hears the signal where perfect tracking would have put it. Null when no anchor is within [TROU_MAX_MS] before [tMs] or
     * nothing was written before it.
     */
    @Synchronized fun ecartHz(tMs: Long): Double? {
        val a = ancres.lastOrNull { it.tMs <= tMs } ?: return null
        if (tMs - a.tMs > TROU_MAX_MS) return null
        val w = ecrits.lastOrNull { it.tMs <= tMs } ?: return null
        val ideale = a.idealeHz + a.penteHzS * (tMs - a.tMs) / 1000.0
        // The audio moves against the dial in USB: a dial written above the ideal puts the signal below where it should be.
        return -a.signe * (w.hz - ideale)
    }

    private fun purge(maintenant: Long) {
        while (ancres.size > 1 && ancres.first().tMs < maintenant - gardeMs) ancres.removeFirst()
        // The last write before the window stays: it holds the dial at the window's start.
        while (ecrits.size > 1 && ecrits[1].tMs < maintenant - gardeMs) ecrits.removeFirst()
    }

    companion object {
        /** Kept this long: a FT8 slot (15 s) and its FT4 lead-in, decoded a little after it closed. */
        const val GARDE_MS = 60_000L
        /** Beyond this without a round, the loop stopped or let go: the gap is no longer known. */
        const val TROU_MAX_MS = 3_000L
    }
}

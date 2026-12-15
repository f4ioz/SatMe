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
 * A USB sound card that drops out (cable knocked, a hub that sleeps, the rig
 * switched off with its card) and comes back: the decision alone — when to try to
 * open the same device again — so it can be tested with a clock in hand. The
 * caller reopens (by the card's identity, [memeCarte]), says how it went, and
 * writes the log.
 *
 * - **Watching** only while a card is wanted (the operator started it) and it is
 *   alive: its capture runs and blocks keep coming.
 * - **Dropped.** The first try comes at once; then the waits of [delaisMs] (2, 5,
 *   10, 30 s, the last repeating). It never gives up: a card unplugged for an hour
 *   is taken again when it is plugged back.
 * - **Back.** The first successful opening: the counters say how long and how many tries.
 */
class RepriseCarte(
    /** No block for this long though the capture runs: a stuck line, as dropped as a closed one. */
    val figeMs: Long = 5_000L,
    val delaisMs: List<Long> = listOf(2_000L, 5_000L, 10_000L, 30_000L),
) {
    enum class Geste { RIEN, ROUVRE }

    /** Dropped since (ms), null while alive. */
    @Volatile var decrocheDepuisMs: Long? = null; private set
    @Volatile var essais: Int = 0; private set
    @Volatile private var prochainMs = 0L
    /** Last return: when (ms, 0: never), after how long, how many tries. */
    @Volatile var reprisMs: Long = 0L; private set
    @Volatile var reprisApresMs: Long = 0L; private set
    @Volatile var reprisEssais: Int = 0; private set
    /** How many times a card came back. */
    @Volatile var reprises: Int = 0; private set

    val decrochee: Boolean get() = decrocheDepuisMs != null

    /**
     * What to do at [t]. [voulue]: a card is wanted; [capture]: its capture thread still runs;
     * [dernierBlocMs]: when the last block arrived (0: none yet); [demarreMs]: when the capture was started.
     */
    fun decide(t: Long, voulue: Boolean, capture: Boolean, dernierBlocMs: Long, demarreMs: Long): Geste {
        if (!voulue) { decrocheDepuisMs = null; essais = 0; return Geste.RIEN }
        val ref = maxOf(dernierBlocMs, demarreMs)
        val vivante = capture && t - ref < figeMs
        if (decrocheDepuisMs == null) {
            if (vivante) return Geste.RIEN
            decrocheDepuisMs = t; essais = 0; prochainMs = t
        }
        return if (t >= prochainMs) Geste.ROUVRE else Geste.RIEN
    }

    /** The reopening asked by [decide] ended at [t]; true when the card is back. */
    fun resultat(t: Long, ouvert: Boolean): Boolean {
        val depuis = decrocheDepuisMs ?: return ouvert
        essais++
        if (ouvert) {
            reprisMs = t; reprisApresMs = t - depuis; reprisEssais = essais; reprises++
            decrocheDepuisMs = null; essais = 0
            return true
        }
        prochainMs = t + delaisMs[minOf(essais - 1, delaisMs.size - 1)]
        return false
    }

    /** In how many ms the next try (0: now). */
    fun dansMs(t: Long): Long = (prochainMs - t).coerceAtLeast(0L)

    companion object {
        /**
         * The same card, whatever the number the system gives it after a replug: the names are equal, or equal once the
         * bracketed hardware part is dropped (« CODEC [plughw:2,0] » and « CODEC [plughw:3,0] »). Two cards of the same
         * model are told apart only by the exact name.
         */
        fun memeCarte(voulue: String, candidate: String): Boolean {
            if (voulue == candidate) return true
            fun base(s: String) = s.replace(Regex("\\s*\\[[^]]*]\\s*$"), "").trim()
            return base(voulue).isNotEmpty() && base(voulue) == base(candidate)
        }

        /** Of [noms], the one for [voulue]: the exact name first, else the only one with the same base name; null when none or ambiguous. */
        fun retrouve(voulue: String, noms: List<String>): String? {
            noms.firstOrNull { it == voulue }?.let { return it }
            val l = noms.filter { memeCarte(voulue, it) }
            return l.singleOrNull()
        }
    }
}

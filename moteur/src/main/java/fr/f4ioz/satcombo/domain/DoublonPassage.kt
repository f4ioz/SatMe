/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.domain

/**
 * « Already worked on this pass »: pure logic, nothing is sent from here.
 *
 * The pass is the satellite pass under way (from its AOS to its LOS). Off a pass (QO-100, a terrestrial frequency, a satellite
 * not up yet or already gone) the window is the last [FENETRE_HORS_PASSAGE_MS] (30 minutes): long enough not to call the same
 * station twice in a row, short enough that it can be worked again later in the day.
 *
 * Callsigns are compared bare ([Pileup.base]: no /P, /M, /MM, no portable prefix, no brackets): F4XYZ/P and F4XYZ are the same
 * operator, so a contact with one counts for the other (our choice: the point is not to call the same person twice).
 */
object DoublonPassage {
    /** Off a pass: how far back a contact (or a call) still counts. */
    const val FENETRE_HORS_PASSAGE_MS = 30 * 60_000L

    /**
     * The instant from which a contact counts as « on this pass »: the AOS when the pass is under way
     * ([aosMs] <= [maintenantMs] < [losMs]), else [FENETRE_HORS_PASSAGE_MS] before now.
     */
    fun depuis(maintenantMs: Long, aosMs: Long?, losMs: Long?): Long =
        if (aosMs != null && losMs != null && aosMs <= maintenantMs && maintenantMs < losMs) aosMs else maintenantMs - FENETRE_HORS_PASSAGE_MS

    /**
     * When [indicatif] was last worked (or called) since [depuisMs], among [vus] (callsign → when, UTC ms; a callsign may come
     * several times, the latest counts); null when not. A time in the future by more than a minute is a clock error and does not count.
     */
    fun quand(indicatif: String, vus: Iterable<Pair<String, Long>>, depuisMs: Long, maintenantMs: Long): Long? {
        val b = Pileup.base(indicatif.trim().uppercase())
        if (b.isBlank()) return null
        var r: Long? = null
        for ((c, t) in vus) {
            if (t < depuisMs || t > maintenantMs + 60_000L) continue
            if (Pileup.base(c.trim().uppercase()) == b && t > (r ?: Long.MIN_VALUE)) r = t
        }
        return r
    }

    /** The start (UTC ms) of the UTC day holding [maintenantMs]: terrestrial, a station is worked once a day per band (the operator's rule, 14/12). */
    fun debutJourUtc(maintenantMs: Long): Long = Math.floorDiv(maintenantMs, 86_400_000L) * 86_400_000L

    /** Whether [indicatif] was already worked (or called) on this pass: [quand] with the window of [depuis]. */
    fun deja(indicatif: String, vus: Iterable<Pair<String, Long>>, maintenantMs: Long, aosMs: Long?, losMs: Long?): Boolean =
        quand(indicatif, vus, depuis(maintenantMs, aosMs, losMs), maintenantMs) != null
}

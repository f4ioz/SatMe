/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.domain

import fr.f4ioz.satcombo.data.SatPass

/**
 * The followed satellite's passes of the next 3 days, grouped by calendar day of the viewer
 * (day 0 = today, 1 = tomorrow, 2 = the day after, …). Read only; the passes themselves are
 * already worked out (and already filtered by the operator's minimum elevation).
 */
object PassagesSuiviJours {
    const val HEURES = 72
    private const val JOUR_MS = 86_400_000L

    data class Jour(val indice: Int, val passages: List<SatPass>)

    /** The day of [tMs] counted from the day of [maintenantMs], in a zone [decalageMs] from UTC (local = UTC + decalage). */
    fun indiceJour(tMs: Long, maintenantMs: Long, decalageMs: Long): Int =
        (Math.floorDiv(tMs + decalageMs, JOUR_MS) - Math.floorDiv(maintenantMs + decalageMs, JOUR_MS)).toInt()

    /** The passes not over yet and starting within 72 h, in time order, by day; a pass running now is in day 0. */
    fun groupe(passes: List<SatPass>, maintenantMs: Long, decalageMs: Long): List<Jour> {
        val fin = maintenantMs + HEURES * 3_600_000L
        return passes.filter { it.losEpochMs >= maintenantMs && it.aosEpochMs <= fin }
            .sortedBy { it.aosEpochMs }
            .groupBy { maxOf(0, indiceJour(it.aosEpochMs, maintenantMs, decalageMs)) }
            .map { (i, l) -> Jour(i, l) }.sortedBy { it.indice }
    }
}

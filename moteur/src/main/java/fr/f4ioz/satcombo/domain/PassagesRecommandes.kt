/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.domain

import fr.f4ioz.satcombo.data.LogEntry
import fr.f4ioz.satcombo.data.SkedAlert

/**
 * The passes worth a mark in the list: a station announced on it (a sked)
 * operates from a square, or from a country, that the log does not hold yet.
 *
 * Only what is known is said: no announcement, no mark. Nothing is guessed
 * from the footprint.
 */
object PassagesRecommandes {

    /** What the log already holds: the big squares (4 characters) and the countries (DXCC entities' names). */
    class Acquis(val carres: Set<String>, val pays: Set<String>)

    private fun carre(s: String): String? = s.trim().uppercase().take(4).takeIf { Regex("[A-R]{2}[0-9]{2}").matches(it) }

    fun acquis(carnet: List<LogEntry>): Acquis = Acquis(
        carnet.mapNotNull { carre(it.theirLocator) }.toSet(),
        carnet.mapNotNull { e -> e.callsign.takeIf { it.isNotBlank() }?.let { Dxcc.entite(it)?.nom } }.toSet())

    /**
     * Why this pass is worth it, one reason per new thing, the squares first:
     * « locator nouveau JN05 (F4ABC) », « pays nouveau : Espagne (EA1ABC) ».
     * [moi]: my own callsign, whose announcements say nothing new.
     */
    fun raisons(skeds: List<SkedAlert>, acquis: Acquis, moi: String = ""): List<String> {
        val autres = skeds.filter { it.callsign.isNotBlank() && !it.callsign.trim().equals(moi.trim(), ignoreCase = true) }
        val vus = HashSet<String>()
        val carres = autres.flatMap { s -> s.grids.mapNotNull { carre(it) }.filter { it !in acquis.carres && vus.add(it) }
            .map { "locator nouveau $it (${s.callsign.trim().uppercase()})" } }
        val pays = autres.mapNotNull { s -> Dxcc.entite(s.callsign)?.nom?.takeIf { it !in acquis.pays && vus.add("pays:$it") }
            ?.let { "pays nouveau : $it (${s.callsign.trim().uppercase()})" } }
        return carres + pays
    }
}

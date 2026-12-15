/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.aprs

import kotlin.math.abs

/**
 * « Qui sera là ? »: before a pass, the stations this station usually
 * hears through the satellite — those heard on several passes, first the
 * ones heard when the satellite went by on the same side of the sky (a pass
 * to the west brings Spain and Portugal, one to the east Germany and
 * Poland). A guess from the journal alone: nothing is asked of anyone.
 */
object QuiSeraLa {

    /** Two passes are « on the same side » when the satellite's azimuth at their middle differs by less than this. */
    const val MEME_COTE_DEG = 60.0
    /** Beyond this age the orbit worked out backwards is no longer a side to trust. */
    const val COTE_FIABLE_MS = 14 * 86_400_000L

    data class Attendu(
        val indicatif: String,
        /** The passes it was heard on, and those of them on the coming pass's side. */
        val passages: Int,
        val memeCote: Int,
        val dernier: Long,
        val km: Double?,
        val carre: String?,
    )

    private fun ecart(a: Double, b: Double): Double = abs(((a - b) % 360.0 + 540.0) % 360.0 - 180.0)

    /**
     * The regulars for the pass starting at [debut], whose middle the
     * satellite spends at azimuth [azProchain] (null: unknown, no side);
     * [azimut]: where the satellite was at a past time, or null.
     */
    fun attendus(paquets: List<Paquet>, moi: String, lat: Double?, lon: Double?, debut: Long, azProchain: Double?,
                 azimut: (Long) -> Double?, max: Int = 8): List<Attendu> {
        val L = DefisPassage.lit(paquets, moi, lat, lon)
        val passes = L.passages.filter { it.fin < debut }
        class Compte(var passages: Int = 0, var cote: Int = 0, var dernier: Long = 0L, var km: Double? = null, var carre: String? = null)
        val comptes = HashMap<String, Compte>()
        for (p in passes) {
            val memeCote = azProchain != null && debut - p.debut <= COTE_FIABLE_MS &&
                azimut((p.debut + p.fin) / 2)?.let { ecart(it, azProchain) < MEME_COTE_DEG } == true
            val la = L.ecoutes.filter { it.quand in p.debut..p.fin }
            for ((base, l) in la.groupBy { it.base }) {
                val c = comptes.getOrPut(base) { Compte() }
                c.passages++; if (memeCote) c.cote++
                c.dernier = maxOf(c.dernier, l.maxOf { it.quand })
                l.lastOrNull { it.km != null }?.let { c.km = it.km; c.carre = it.carre }
            }
        }
        return comptes.filter { it.value.passages >= 2 }
            .map { (b, c) -> Attendu(b, c.passages, c.cote, c.dernier, c.km, c.carre) }
            .sortedWith(compareByDescending<Attendu> { it.memeCote }.thenByDescending { it.passages }.thenByDescending { it.dernier })
            .take(max)
    }
}

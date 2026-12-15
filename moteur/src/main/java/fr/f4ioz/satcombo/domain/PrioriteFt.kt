/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.domain

import fr.f4ioz.satcombo.data.Observer
import fr.f4ioz.satcombo.data.TleEntry
import fr.f4ioz.satcombo.location.Maidenhead

/**
 * Who to call first on a satellite in FT4 or FT8: a station heard with its locator sees the satellite for a while still,
 * or will not, and the one who is about to lose it comes first. Worked out for each station from the locator's centre, the
 * horizon at 0° (nothing is known of its surroundings), from the elements already loaded: the time left to its LOS when it sees the
 * satellite now, else when it rises (within 24 h).
 *
 * One search per station: the times kept are absolute (UTC ms), good until that LOS or AOS, so a hundred stations cost
 * nothing once they are known; the answer is read against the clock.
 */
class PrioriteFt(private val predicteur: PassPredictor = PassPredictor()) {

    /** What a station has with the satellite: [losMs] when it sees it now, [aosMs] when it will within a day, [permanent] for a satellite that never sets for it (QO-100). */
    data class Vue(val losMs: Long?, val aosMs: Long?, val permanent: Boolean = false) {
        fun visible(maintenant: Long) = permanent || (losMs != null && maintenant < losMs)
        /** Seconds left before its LOS (null: it does not see the satellite, or always does). */
        fun restantS(maintenant: Long): Long? = if (permanent || losMs == null || maintenant >= losMs) null else (losMs - maintenant) / 1000
        /** Seconds before it rises (null: it sees it now, or no pass within the day). */
        fun leveS(maintenant: Long): Long? = if (visible(maintenant) || aosMs == null || maintenant >= aosMs) null else (aosMs - maintenant) / 1000
    }

    private class Garde(val vue: Vue, val calculeMs: Long)
    private val cache = HashMap<String, Garde>()

    /** Beyond this the satellite does not set for the station: a geostationary one. */
    private val PERMANENT_MS = 6 * 3_600_000L

    private fun cle(e: TleEntry, loc: String) = e.catalogNumber.toString() + "|" + e.line1.drop(18).take(14) + "|" + loc.trim().uppercase().take(6)

    /** The pass of the satellite for the station at [loc]; null when the locator is not one. Kept until the LOS (seen), the AOS (to come), or ten minutes (nothing within the day). */
    @Synchronized fun vue(e: TleEntry, loc: String, maintenant: Long, calcule: Boolean = true): Vue? {
        val k = cle(e, loc)
        cache[k]?.let { g ->
            val v = g.vue
            val bon = when {
                v.permanent -> maintenant - g.calculeMs < PERMANENT_MS
                v.losMs != null -> maintenant < v.losMs
                v.aosMs != null -> maintenant < v.aosMs
                else -> maintenant - g.calculeMs < 600_000L
            }
            if (bon) return v
        }
        if (!calcule) return null
        val (lat, lon) = Maidenhead.centre(loc.trim()) ?: return null
        val o = Observer(lat, lon, 0.0, "x")
        val v = runCatching { cherche(e, o, maintenant) }.getOrNull() ?: return null
        cache[k] = Garde(v, maintenant)
        if (cache.size > 4000) cache.entries.removeIf { maintenant - it.value.calculeMs > 3_600_000L }
        return v
    }

    private fun cherche(e: TleEntry, o: Observer, maintenant: Long): Vue {
        predicteur.currentPass(e, o, maintenant, maxHeures = 2)?.let { (_, los) ->
            return if (los - maintenant > PERMANENT_MS / 3) Vue(null, null, permanent = true) else Vue(los, null)
        }
        val prochain = predicteur.upcomingPasses(e, o, maintenant, hours = 24, minElDeg = 0.0).firstOrNull()
        return Vue(null, prochain?.aosEpochMs)
    }

    /**
     * The views of many stations ([locators]: callsign → locator) at once: at most [budget] searches per call, the others
     * kept for the next (the page asks again every second or two). Callsigns without a locator that reads are left out.
     */
    fun vues(e: TleEntry, locators: Map<String, String>, maintenant: Long, budget: Int = 40): Map<String, Vue> {
        val m = LinkedHashMap<String, Vue>()
        var reste = budget
        for ((indicatif, loc) in locators) {
            val v = vue(e, loc, maintenant, calcule = false) ?: if (reste > 0) { reste--; vue(e, loc, maintenant) } else null
            if (v != null) m[indicatif] = v
        }
        return m
    }

    /** The station's own view of the satellite (its QTH, to the square of six characters: the same cache as the others). */
    fun moi(e: TleEntry, o: Observer, maintenant: Long): Vue? = vue(e, Maidenhead.fromLatLon(o.latDeg, o.lonDeg).take(6), maintenant)

    companion object {
        /** Under this many seconds left, a station is about to be lost: urgent. */
        const val URGENT_S = 30L
    }
}

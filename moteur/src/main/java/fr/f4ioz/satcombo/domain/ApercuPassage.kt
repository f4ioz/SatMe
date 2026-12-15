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
import fr.f4ioz.satcombo.data.SatPass
import fr.f4ioz.satcombo.data.SatPosition
import fr.f4ioz.satcombo.data.TleEntry
import java.util.Date
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * One pass to come, looked at before it happens: its timed path over the
 * sky, where it culminates, how close the satellite comes, how fast it goes
 * (the Doppler), where the Sun stands meanwhile, and one word on what it is
 * worth. Read only: nothing here follows, tunes or moves anything.
 */
object ApercuPassage {

    /** The satellite at one instant of the pass. */
    data class Point(val tMs: Long, val azDeg: Double, val elDeg: Double, val distanceKm: Double, val vitesseKmS: Double, val soleil: Boolean)

    /**
     * [points] in time order over the pass; [culmination] the highest
     * instant and [proche] the closest, both to the second; [vitesseMaxKmS]
     * the fastest range rate, either way; the Sun from the station at the
     * culmination.
     */
    data class Apercu(val points: List<Point>, val culmination: Point, val proche: Point, val vitesseMaxKmS: Double,
                      val soleilAzDeg: Double, val soleilElDeg: Double) {
        /** Dark sky at the station (the Sun under civil twilight) at the culmination. */
        val nuit: Boolean get() = soleilElDeg < NUIT_EL_DEG
    }

    /** One word on the pass and the facts it comes from. */
    data class Appreciation(val mot: String, val raison: String)

    /** The Sun under this elevation: night at the station (civil twilight). */
    const val NUIT_EL_DEG = -6.0

    /** The instants sampled over [aosMs]..[losMs]: both ends, and [n] steps between. */
    fun instants(aosMs: Long, losMs: Long, n: Int = 90): List<Long> {
        if (losMs <= aosMs || n <= 0) return emptyList()
        return (0..n).map { aosMs + (losMs - aosMs) * it / n }.distinct()
    }

    /**
     * The pass between [aosMs] and [losMs], [positions] giving the satellite
     * at a list of instants: a first sweep over the whole pass, then one a
     * second apart round its highest sample, so that the culmination and the
     * closest approach are right to the second. Null for an empty span.
     */
    fun calcule(aosMs: Long, losMs: Long, obs: Observer, positions: (List<Long>) -> List<SatPosition>): Apercu? {
        val ts = instants(aosMs, losMs)
        if (ts.size < 2) return null
        fun points(l: List<Long>) = l.zip(positions(l)).map { (t, p) -> Point(t, p.azimuthDeg, p.elevationDeg, p.rangeKm, p.rangeRateKmS, p.sunlit) }
        val large = points(ts)
        if (large.size < 2) return null
        val haut = large.maxByOrNull { it.elDeg } ?: return null
        val pas = (losMs - aosMs) / (ts.size - 1)
        val autour = (maxOf(aosMs, haut.tMs - pas)..minOf(losMs, haut.tMs + pas) step 1000L).toList()
        val fin = if (autour.size > 1) points(autour) else emptyList()
        val tous = large + fin
        val culmination = tous.maxByOrNull { it.elDeg } ?: haut
        val soleil = SunCalc.azElDeg(obs.latDeg, obs.lonDeg, Date(culmination.tMs))
        return Apercu(large, culmination, tous.minByOrNull { it.distanceKm } ?: haut, tous.maxOf { abs(it.vitesseKmS) }, soleil[0], soleil[1])
    }

    /** The pass [p] of the satellite [tle], over its geometric span (the part a horizon mask hides is in it too). */
    fun calcule(predicteur: PassPredictor, tle: TleEntry, obs: Observer, p: SatPass): Apercu? =
        calcule(p.geoAosEpochMs, p.geoLosEpochMs, obs) { ts -> predicteur.samplePositions(tle, obs, ts) }

    /** The largest Doppler shift (Hz, either way) of a downlink at [reposHz] when the satellite goes at [vitesseKmS] at most. */
    fun dopplerMaxHz(reposHz: Long, vitesseKmS: Double): Long = abs(Doppler.downlink(reposHz, abs(vitesseKmS)) - reposHz)

    /**
     * What the pass is worth in one word, from its height alone, and the
     * facts behind it: the height, the time above the horizon, then only
     * what is known — night at the station ([soleilElDeg], the Sun's
     * elevation there at the culmination), the satellite in the Earth's
     * shadow, a pass shortened by the horizon mask.
     */
    fun appreciation(elMaxDeg: Double, dureeS: Long, eclairage: SatPass.Eclairage, soleilElDeg: Double, masque: Boolean = false): Appreciation {
        val mot = when {
            elMaxDeg >= 70.0 -> "zénithal"
            elMaxDeg >= 40.0 -> "haut"
            elMaxDeg >= 20.0 -> "moyen"
            elMaxDeg >= 10.0 -> "bas"
            else -> "rasant"
        }
        val minutes = (dureeS / 60.0).roundToInt()
        val faits = ArrayList<String>()
        faits += "culmine à " + elMaxDeg.roundToInt() + "°"
        faits += if (minutes >= 1) "$minutes min au-dessus de l’horizon" else "moins d’une minute au-dessus de l’horizon"
        if (soleilElDeg < NUIT_EL_DEG) faits += "de nuit"
        when (eclairage) {
            SatPass.Eclairage.ECLIPSE -> faits += "satellite dans l’ombre de la Terre"
            SatPass.Eclairage.PARTIEL -> faits += "satellite en partie dans l’ombre"
            SatPass.Eclairage.SOLEIL -> {}
        }
        if (masque) faits += "raccourci par les obstacles"
        return Appreciation(mot, faits.joinToString(", "))
    }

    /** The pass of [catnum] that began at [aosMs] among [passes] — the nearest within two minutes, the lists being worked out again now and then. */
    fun retrouve(passes: List<SatPass>, catnum: Int, aosMs: Long): SatPass? =
        passes.filter { it.catalogNumber == catnum && abs(it.aosEpochMs - aosMs) <= 120_000L }.minByOrNull { abs(it.aosEpochMs - aosMs) }
}

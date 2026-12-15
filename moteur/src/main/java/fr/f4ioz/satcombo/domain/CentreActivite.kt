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
 * Where the traffic sits in the audio band: the median (and quartiles) of the stations' frequencies, against the middle of the window.
 * On a satellite passband the stations spread over the whole window; all of them far to one side means the rig is tuned off (the VFO
 * moved by hand). Display only: nothing here ever commands the rig.
 */
object CentreActivite {
    const val MIN_STATIONS = 6
    const val FENETRE_MS = 6 * 60_000L
    const val VERT_HZ = 300
    const val ORANGE_HZ = 600

    /** One decode: the station (callsign sending, null: unknown), the slot's start and the audio Hz. */
    data class Decode(val station: String?, val tranche: Long, val hz: Int)

    data class Centre(val medianeHz: Int, val q1: Int, val q3: Int, val n: Int, val centreFenetreHz: Int) {
        val ecartHz: Int get() = medianeHz - centreFenetreHz
        /** « vert », « orange » or « rouge ». */
        val couleur: String get() = Math.abs(ecartHz).let { if (it <= VERT_HZ) "vert" else if (it <= ORANGE_HZ) "orange" else "rouge" }
    }

    private fun quantile(tri: List<Int>, q: Double): Int {
        val p = q * (tri.size - 1); val i = p.toInt(); val f = p - i
        return Math.round(tri[i] + (if (i + 1 < tri.size) (tri[i + 1] - tri[i]) * f else 0.0)).toInt()
    }

    /**
     * [decodes] of the current mode (the caller leaves ours and our returns out: [moi] is dropped here too), those of the last [FENETRE_MS]
     * before [t]; one value per station (its latest: a drifting Doppler counts once). Null below [MIN_STATIONS] stations.
     */
    fun calcule(decodes: List<Decode>, moi: String, t: Long, basHz: Int, hautHz: Int): Centre? {
        val m = Ft8Qso.base(moi)
        val parStation = decodes.filter { it.station != null && t - it.tranche < FENETRE_MS && Ft8Qso.base(it.station) != m }
            .groupBy { Ft8Qso.base(it.station!!) }.map { (_, l) -> l.maxByOrNull { it.tranche }!!.hz }
        if (parStation.size < MIN_STATIONS) return null
        val tri = parStation.sorted()
        return Centre(quantile(tri, 0.5), quantile(tri, 0.25), quantile(tri, 0.75), tri.size, (basHz + hautHz) / 2)
    }
}

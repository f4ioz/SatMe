/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.aprs

/**
 * The ISS digipeater's own beacon (RS0ISS, « ARISS-International Space Station ») announces a **fixed dummy point** near
 * 0°N 0°E (locator JJ00xx) whatever the station's real position. Shown as is, the map put the ISS in the Gulf of Guinea and
 * its distance and bearing were those of that point. Here the position is worked out from the orbit at the time the frame was heard.
 */
object AprsIss {
    /** The stations of the ISS (and its alias) whose beacon carries the dummy point. */
    val STATIONS = setOf("RS0ISS", "NA1SS", "OR4ISS", "DP0ISS")

    /** True for a frame of the ISS itself placed at the dummy point (within 3° of 0°N 0°E), not yet worked out. */
    fun fictive(p: Paquet): Boolean {
        val lat = p.lat ?: return false
        val lon = p.lon ?: return false
        return !p.emis && !p.posCalculee && AprsJeu.base(p.source) in STATIONS && kotlin.math.abs(lat) < 3.0 && kotlin.math.abs(lon) < 3.0
    }

    /** [p] with the ISS's real position at the time it was heard ([position]: time → latitude, longitude), or [p] as it is. */
    fun corrige(p: Paquet, position: (Long) -> Pair<Double, Double>?): Paquet {
        if (!fictive(p)) return p
        val (lat, lon) = position(p.quand) ?: return p
        return p.copy(lat = lat, lon = lon, posCalculee = true)
    }
}

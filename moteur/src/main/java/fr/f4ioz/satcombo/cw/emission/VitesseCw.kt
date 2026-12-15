/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.cw.emission

import kotlin.math.roundToInt

/**
 * « Même vitesse »: my sending speed taken from the speed measured on the station I answer (good practice: answer at the speed you
 * are called). Pure and generic (any band, any rig): it only gives a number; setting it is the caller's, on the operator's click.
 */
object VitesseCw {
    /** A measure outside this range is not a speed (a decoder still searching, a burst of noise). */
    const val MESURE_MIN = 4.0
    const val MESURE_MAX = 70.0

    /** The speed to send at for a station measured at [wpmMesure]: rounded, kept within [min]..[max]; null when it is no measure. */
    fun memeVitesse(wpmMesure: Double?, min: Int = RegleCw.WPM_MIN, max: Int = RegleCw.WPM_MAX): Int? {
        if (wpmMesure == null || !wpmMesure.isFinite() || wpmMesure < MESURE_MIN || wpmMesure > MESURE_MAX) return null
        return wpmMesure.roundToInt().coerceIn(min, max)
    }

    /** The button's words: « même vitesse (N WPM) », or null when there is nothing to take. */
    fun libelle(wpmMesure: Double?, min: Int = RegleCw.WPM_MIN, max: Int = RegleCw.WPM_MAX): String? =
        memeVitesse(wpmMesure, min, max)?.let { "même vitesse ($it WPM)" }
}

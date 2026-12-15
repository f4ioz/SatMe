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
 * How long a guess about a partner (the decoder's a priori, [Ft8Decodeur.Apriori]) is worth making.
 *
 * The guess turns a few dozen expected messages into a test strong enough to read a partner below what the code reads alone; made
 * with nobody there, it reads the noise into those messages now and then (RS-44, 13/12: « F4IOZ HG1DBQ R-25 », « +28 »… for 1 h 30
 * after the LOS, from an unfinished contact). So it is only made:
 *
 * - while the partner was **read by the code alone** (not by a guess) in the last [CRENEAUX] slots: FT4 60 s, FT8 2 min. A guessed
 *   line never keeps it alive;
 * - on a satellite (other than a geostationary one), **while the pass lasts**: from the AOS to one slot after the LOS. Off the pass,
 *   or with no pass known, nothing is guessed. Terrestrial (no satellite worked lately): the time bound alone.
 */
object Ft8Hypothese {
    /** Slots after the partner's last message read by the code during which it may still be guessed. */
    const val CRENEAUX = 8

    /** Satellites always above the horizon: the time bound alone. */
    private val GEOSTATIONNAIRES = setOf("QO-100", "ES'HAIL-2", "ESHAIL-2")

    fun geostationnaire(satellite: String?): Boolean = satellite != null && satellite.trim().uppercase() in GEOSTATIONNAIRES

    /**
     * True when a guess may be made at [t] (UTC ms). [dernierLuMs]: the start of the slot of the partner's newest line read by the
     * code (null: none, or no partner); [satellite]: the satellite worked (or worked in the last minutes), null terrestrial;
     * [aos], [los]: the followed pass, null when none.
     */
    fun permise(t: Long, ft4: Boolean, dernierLuMs: Long?, satellite: String?, aos: Long?, los: Long?): Boolean =
        dernierLuMs != null && t - dernierLuMs <= (CRENEAUX + 1) * duree(ft4) && passageOuvert(t, ft4, satellite, aos, los)

    /** No satellite to wait for (terrestrial, geostationary), or the pass under way: a guess may be made, as far as the satellite goes. */
    fun passageOuvert(t: Long, ft4: Boolean, satellite: String?, aos: Long?, los: Long?): Boolean =
        satellite == null || geostationnaire(satellite) || (aos != null && los != null && t >= aos && t <= los + duree(ft4))

    fun duree(ft4: Boolean) = if (ft4) 7_500L else 15_000L
}

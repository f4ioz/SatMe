/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

/**
 * Why the programmed passes (automatic mode, appointments) must wait before
 * another satellite is followed: a transmission on the air or just over (a
 * contact goes on between two overs), a picture coming in from the satellite
 * followed, the SSTV auto-pilot's pass. [tic] once a second.
 */
class RetientSuiviPc(
    /** SatMe-PC (or the operator's own PTT) transmits now. */
    private val emet: () -> Boolean,
    /** An SSTV picture comes in while the satellite followed is up. */
    private val image: () -> Boolean,
    /** The SSTV auto-pilot's pass under way (its name), null when none. */
    private val campagne: () -> String?,
    private val horloge: () -> Long = System::currentTimeMillis,
) {
    @Volatile private var emissionMs = Long.MIN_VALUE / 2

    fun tic() { if (runCatching { emet() }.getOrDefault(false)) emissionMs = horloge() }

    fun raison(): String? {
        tic()
        val depuis = horloge() - emissionMs
        return when {
            depuis < 1_500L -> "émission en cours"
            depuis < CONTACT_MS -> "contact en cours (dernière émission il y a moins de " + CONTACT_MS / 60_000L + " min)"
            else -> runCatching { campagne() }.getOrNull()?.let { "auto-pilote SSTV : $it" }
                ?: if (runCatching { image() }.getOrDefault(false)) "image SSTV en cours de réception" else null
        }
    }

    companion object {
        /** A contact is held to be going on this long after the last transmission. */
        const val CONTACT_MS = 2 * 60_000L
    }
}

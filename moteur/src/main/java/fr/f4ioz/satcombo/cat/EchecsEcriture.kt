/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.cat

/**
 * Writes that failed one after the other on a serial port (the port refused
 * the bytes: cable pulled, handle gone stale, another program holding the
 * line). After [seuil] in a row the port is closed so that the link is opened
 * again cleanly — by [RepriseCat] on the very same USB adapter ([GardeLiaisonCat]
 * then asks for the reopening at once), never on another port.
 *
 * A rig that refuses a command (CI-V NAK, Kenwood `?;`) has answered: that is
 * not a write failure. A rig that stays silent is [GardeLiaisonCat]'s case.
 */
class EchecsEcriture(val seuil: Int = SEUIL) {
    @Volatile var consecutifs: Int = 0; private set
    /** How many times the threshold was reached since the start. */
    @Volatile var fermetures: Int = 0; private set

    /** A write went out ([ok]) or not. True when the threshold has just been reached: close the port now. */
    fun note(ok: Boolean): Boolean {
        if (ok) { consecutifs = 0; return false }
        consecutifs++
        if (consecutifs < seuil) return false
        consecutifs = 0; fermetures++
        return true
    }

    fun remet() { consecutifs = 0 }

    companion object { const val SEUIL = 3 }
}

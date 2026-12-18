/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.cw.emission

/**
 * When the speed of the rig's own keyer is written to it. A setting the operator owns, so SatMe writes it **only** when it must:
 * at the connection (the rig is brought to the speed chosen) and when the operator changes it — never again by itself, not before
 * each message after a while, not in a loop — and **never** when the rig's keyer is not enabled here (the rig's own knob rules).
 * Pure: nothing here keys a rig.
 */
object VitesseManipPoste {
    /**
     * True when [voulue] (WPM) must be written: the rig's keyer is [actif] here, and the speed SatMe last wrote on this connection
     * ([ecrite], null just after a connection, or after a refused write) is not already [voulue].
     */
    fun aEcrire(actif: Boolean, voulue: Int, ecrite: Int?): Boolean = actif && ecrite != RegleCw.wpm(voulue)
}

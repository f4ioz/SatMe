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
 * Where the rest (the downlink in the satellite's frame) goes inside a linear transponder's passband, for the buttons, the
 * on-screen slider and any script. The uplink is not computed here: it follows the rest through the Doppler loop, normal
 * transponder (both legs move the same way) or inverting one (opposite ways), exactly as for the dial. A setting of
 * frequencies only: nothing here keys a rig.
 */
object ReposPasseBande {
    /** The slider's step (Hz). */
    const val PAS_HZ = 10L

    /** The rest after a shift of [dHz] from [ici] (the passband's middle when null), kept inside the passband. */
    fun deplace(basHz: Long, hautHz: Long, ici: Long?, dHz: Long): Long =
        borne(basHz, hautHz, (ici ?: (basHz + hautHz) / 2) + dHz)

    /** The rest set at [cibleHz], kept inside the passband (an absolute tune: it never stacks on a shift still in flight). */
    fun vers(basHz: Long, hautHz: Long, cibleHz: Long): Long = borne(basHz, hautHz, cibleHz)

    private fun borne(basHz: Long, hautHz: Long, v: Long): Long = v.coerceIn(minOf(basHz, hautHz), maxOf(basHz, hautHz))
}

/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.sstv

/**
 * When the AI reading ([LectureIaFile]) must wait: a vision model on the
 * processor takes most of it, and a SSTV picture is torn if the decoder
 * starves. It waits
 *  - [avantMs] before a pass begins (AOS) and until [apresMs] after its end (LOS),
 *    any pass of [fenetres] (the series' satellite, the followed one);
 *  - while the station is held by something ([occupation] non-empty: the auto-pilot, the rig, the rotor);
 *  - while the SSTV decoder is receiving ([decodeurActif]);
 *  - while the machine is already loaded ([charge], load per processor, above [chargeMax]).
 * [raison] says why ("" free to read).
 */
class PauseIa(
    private val horloge: () -> Long = System::currentTimeMillis,
    private val fenetres: () -> List<Pair<Long, Long>> = { emptyList() },
    private val occupation: () -> String = { "" },
    private val decodeurActif: () -> Boolean = { false },
    private val charge: () -> Double = { 0.0 },
    private val avantMs: Long = 10 * 60_000L,
    private val apresMs: Long = 2 * 60_000L,
    private val chargeMax: Double = 0.4,
) {
    fun raison(): String {
        val t = horloge()
        if (fenetres().any { (aos, los) -> t >= aos - avantMs && t <= los + apresMs }) return "passage"
        occupation().takeIf { it.isNotBlank() }?.let { return "occupation: $it" }
        if (decodeurActif()) return "decodeur"
        if (charge() > chargeMax) return "charge"
        return ""
    }

    fun enPause(): Boolean = raison().isNotEmpty()
}

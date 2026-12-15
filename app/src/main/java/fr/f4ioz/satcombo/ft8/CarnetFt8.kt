/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.ft8

import fr.f4ioz.satcombo.data.LogEntry
import fr.f4ioz.satcombo.data.LogStore
import fr.f4ioz.satcombo.domain.Ft8Qso
import fr.f4ioz.satcombo.domain.JournalPassage
import fr.f4ioz.satcombo.domain.LocatorPartenaire

/**
 * Logs the FT8/FT4 contacts the transmit core finishes, on Android, in the same
 * file and format as the other contacts (`qso_log.json`). Like SatMe-PC's
 * terrestrial case: no satellite, the mode FT4/FT8, the locator found by the
 * core (message, flux, log) or "INCONNU". The core guarantees one note per contact.
 */
class CarnetFt8(
    private val store: LogStore,
    private val monLocator: () -> String,
    private val mesCarres: () -> String = { "" },
    private val frequenceHz: () -> Long? = { null },
    private val horloge: () -> Long = System::currentTimeMillis,
    /** Called after each note (the screens reload the log). */
    private val apres: () -> Unit = {},
) {
    /** The core's `noteur`: null when noted, else why not. */
    fun note(f: Ft8Qso.Fin, mode: String, note: String, origineLocator: String?): String? {
        val call = f.indicatif.trim().uppercase()
        if (call.isEmpty()) return "il faut un indicatif"
        val base = JournalPassage.indicatifDeBase(call)
        val passes = store.load().filter { JournalPassage.indicatifDeBase(it.callsign) == base }.sortedByDescending { it.timeMs }
        val hz = frequenceHz() ?: 0L
        store.add(LogEntry(
            timeMs = horloge(), satName = "", catnum = 0, azimuthDeg = 0.0, elevationDeg = 0.0,
            myLocator = monLocator(), myGrids = mesCarres(), callsign = call, theirLocator = f.carre.trim().uppercase(),
            rstSent = f.rapportEnvoye.trim(), rstRcvd = f.rapportRecu.trim(), note = note.trim(),
            locatorOrigine = if (f.carre.isBlank()) "INCONNU" else origineLocator ?: "SAISI", mode = mode,
            downlinkMhz = hz / 1e6, uplinkMhz = hz / 1e6,
            nom = passes.firstOrNull { it.nom.isNotBlank() }?.nom.orEmpty(),
            qth = passes.firstOrNull { it.qth.isNotBlank() }?.qth.orEmpty()))
        apres()
        return null
    }

    /** A locator the log holds for [indicatif] or its bare callsign (the newest), null when none valid. */
    fun locatorConnu(indicatif: String): String? {
        val b = LocatorPartenaire.base(indicatif)
        return store.load().filter { LocatorPartenaire.base(it.callsign) == b && LocatorPartenaire.valide(it.theirLocator) }
            .maxByOrNull { it.timeMs }?.theirLocator?.trim()?.uppercase()
    }
}

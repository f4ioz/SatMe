/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.domain

import fr.f4ioz.satcombo.data.LogEntry

/**
 * A contact logged by itself (FT8, FT4: no form was typed) completed with
 * what the callsign directory says of the station, as a contact typed in
 * phone is: the name, the town, the e-mail, and the locator when none was
 * heard. **Only what is empty is filled**: what the operator or the
 * messages gave is never replaced.
 */
object ComplementQrz {

    /** Is there something the directory could add to [e]? (No query is spent otherwise.) */
    fun incomplet(e: LogEntry): Boolean = e.nom.isBlank() || e.qth.isBlank() || e.theirLocator.isBlank()

    /** [e] with its empty fields filled from [f]; [e] itself when nothing was added. */
    fun complete(e: LogEntry, f: QrzReponse.Fiche): LogEntry {
        val carre = f.carre.trim().uppercase()
        val poseCarre = e.theirLocator.isBlank() && LocatorPartenaire.valide(carre)
        val r = e.copy(
            nom = e.nom.ifBlank { f.nom.trim() },
            qth = e.qth.ifBlank { f.qth.trim() },
            courriel = e.courriel.ifBlank { f.courriel.trim() },
            theirLocator = if (poseCarre) carre else e.theirLocator,
            locatorOrigine = if (poseCarre) LocatorPartenaire.origineQrz(e.callsign) else e.locatorOrigine,
        )
        return if (r == e) e else r
    }
}

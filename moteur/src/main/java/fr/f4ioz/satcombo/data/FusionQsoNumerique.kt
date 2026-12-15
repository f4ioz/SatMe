/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.data

/**
 * One FT8/FT4 contact is logged once. The sequence offers a contact to the log each time our RR73 goes out, and a partner who did not
 * hear it repeats his R-report: the RR73 is sent again, and the same contact was offered twice (MM9SQL, RS-44, 17/11: two entries 44 s apart).
 * Same callsign, same mode, same satellite, within [FENETRE_MS], and no other station logged in between: the same contact, completed rather
 * than doubled (the entry already there is the reference; only its empty fields are filled).
 */
object FusionQsoNumerique {
    const val FENETRE_MS = 10 * 60_000L

    private fun base(c: String) = c.trim().uppercase().substringBefore('/').let { if (it.length < 3) c.trim().uppercase() else it }
    private fun numerique(m: String) = m.equals("FT4", true) || m.equals("FT8", true)

    /** The entry of [log] (newest first) that [nouveau] repeats, or null. */
    fun doublonDe(log: List<LogEntry>, nouveau: LogEntry): LogEntry? {
        if (!numerique(nouveau.mode)) return null
        // Only the newest entry can be the one repeated: any other station logged since stands between.
        val e = log.maxByOrNull { it.timeMs } ?: return null
        if (base(e.callsign) != base(nouveau.callsign)) return null
        if (nouveau.timeMs - e.timeMs !in 0..FENETRE_MS) return null
        return e.takeIf { it.mode.equals(nouveau.mode, true) && it.catnum == nouveau.catnum }
    }

    /** [ancien] completed by [nouveau]: its own values kept, the empty ones filled. */
    fun fusionne(ancien: LogEntry, nouveau: LogEntry): LogEntry {
        val loc = ancien.theirLocator.isBlank() && nouveau.theirLocator.isNotBlank()
        return ancien.copy(
            theirLocator = if (loc) nouveau.theirLocator else ancien.theirLocator,
            locatorOrigine = if (loc) nouveau.locatorOrigine else ancien.locatorOrigine,
            rstSent = ancien.rstSent.ifBlank { nouveau.rstSent }, rstRcvd = ancien.rstRcvd.ifBlank { nouveau.rstRcvd },
            note = ancien.note.ifBlank { nouveau.note },
            nom = ancien.nom.ifBlank { nouveau.nom }, qth = ancien.qth.ifBlank { nouveau.qth }, courriel = ancien.courriel.ifBlank { nouveau.courriel })
    }
}

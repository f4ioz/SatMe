/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.aprs

/**
 * « Preuve d'écoute »: which ground station heard my frame and passed it on
 * to the Internet (APRS-IS). Read from the server's lines, asked for my own
 * callsign only: a frame of mine that comes back with « qAR,F5ZZZ-10 » was
 * heard on the air by F5ZZZ-10 — after the satellite repeated it, when its
 * path says so. Pure rules; the connection is the PC's.
 */
object PreuveEcoute {

    /** One proof: [igate] heard [info] on the air at about [quandMs] (when the server's line came). */
    class Preuve(val quandMs: Long, val source: String, val igate: String, val q: String, val satellite: String?, val info: String) {
        /** The same frame as [p], sent a little before the proof came. */
        fun pour(p: Paquet): Boolean = p.emis && AprsJeu.base(p.source) == AprsJeu.base(source) &&
            quandMs >= p.quand - 5_000L && quandMs <= p.quand + 180_000L && info.trimEnd() == p.trame.texte.trimEnd()
    }

    /** The server's filter for my callsign with any SSID (« b/F4IOZ/F4IOZ-* »), null without a usable callsign. */
    fun filtre(moi: String): String? {
        val b = AprsJeu.base(moi)
        if (!Regex("[A-Z0-9]{3,9}").matches(b)) return null
        return "b/$b/$b-*"
    }

    /** The login line: read only (« pass -1 »: nothing can be sent with it), with the filter. */
    fun connexion(moi: String, logiciel: String, version: String): String? {
        val f = filtre(moi) ?: return null
        return IGate.connexion(AprsJeu.base(moi), "-1", logiciel, version) + " filter " + f
    }

    /**
     * A line from the server: the proof it carries, or null (a comment, somebody else's frame, a frame that
     * entered the network otherwise than off the air: « qAC », « qAS »… say a client or a server sent it).
     */
    fun lit(ligne: String, moi: String, quandMs: Long): Preuve? {
        if (ligne.isEmpty() || ligne.startsWith("#")) return null
        val entete = ligne.substringBefore(':', "")
        if (entete.isEmpty() || !ligne.contains(':')) return null
        val source = entete.substringBefore('>', "").trim().uppercase()
        if (source.isEmpty() || AprsJeu.base(source) != AprsJeu.base(moi) || AprsJeu.base(moi).isEmpty()) return null
        val chemin = entete.substringAfter('>').split(',').drop(1)
        val i = chemin.indexOfFirst { it.length == 3 && it.startsWith("qA") }
        if (i < 0 || i + 1 >= chemin.size) return null
        val q = chemin[i]
        // Heard on the air by an iGate: R (verified), O and o (receive-only or unverified).
        if (q != "qAR" && q != "qAO" && q != "qAo") return null
        val sat = chemin.take(i).firstNotNullOfOrNull { e -> if (e.endsWith("*")) StationsAprs.SATELLITES[e.removeSuffix("*").substringBefore('-').uppercase()] else null }
        return Preuve(quandMs, source, chemin[i + 1].trim().uppercase(), q, sat, ligne.substringAfter(':'))
    }
}

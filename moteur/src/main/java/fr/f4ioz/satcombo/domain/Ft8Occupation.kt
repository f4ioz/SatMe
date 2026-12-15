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
 * Whether a station heard in FT8/FT4 is in the middle of a contact with someone else, from the lines decoded: a station exchanging
 * reports with another is not called over its contact; it is called in the slot that follows its sign-off. Pure logic, the time given.
 *
 * What counts, from the newest line that says something about the station:
 * - **its own line**: a CQ, or its RR73 / RRR / 73: free (it is done, or calling everybody); anything else addressed to another
 *   station (its call, its report, its R-report): busy with that station;
 * - **a line of another station to it** carrying a report or an R-report: busy with that station (the exchange is under way); its 73:
 *   free; its RR73 / RRR: busy for one more slot (the station's own 73), then free. A mere call to it (a locator, nothing) is not a
 *   contact: several stations may be calling it;
 * - nothing of the pair for [SILENCE] whole slots: free (the contact was dropped, or one side is no longer heard).
 */
object Ft8Occupation {

    /** Whole slots without a line of the pair after which the contact is taken as over. */
    const val SILENCE = 4

    /** [avec]: the other station of the contact; [tranche]: the slot's start of the newest line of it. */
    data class Contact(val avec: String, val tranche: Long)

    private fun base(c: String) = Pileup.base(c)

    /** The station a line is addressed to: the decoder's, else its first word (not a CQ). */
    private fun appele(r: Ft8Qso.Recu): String? {
        r.appele?.takeIf { it.isNotBlank() }?.let { return it }
        val mots = r.texte.trim().uppercase().split(Regex("\\s+"))
        if (mots.size < 2 || mots[0] == "CQ") return null
        return mots[0].removePrefix("<").removeSuffix(">").takeIf { it.isNotBlank() && it != "..." }
    }

    private fun estCq(r: Ft8Qso.Recu) = r.texte.trim().uppercase().let { it == "CQ" || it.startsWith("CQ ") }

    /**
     * The contact [cible] is in with another station than [moi], or null when it is free, as of [maintenantMs]. [lignes]: the lines
     * heard lately, any order (those of [cible] with [moi] say nothing here: that contact is mine).
     */
    fun contact(lignes: List<Ft8Qso.Recu>, cible: String, moi: String, maintenantMs: Long, dureeMs: Long, silence: Int = SILENCE): Contact? {
        val c = base(cible); val m = base(moi)
        if (c.isBlank()) return null
        // The newest line that says something: one of the station's own, or another's report or sign-off to it.
        var r: Ft8Qso.Recu? = null
        for (l in lignes) {
            val de = l.appelant?.let { base(it) } ?: continue
            val dit = if (de == c) true else {
                val a = appele(l)?.let { base(it) }
                a == c && de != m && Ft8Qso.bout(l.texte).let { it is Ft8Qso.Bout.Rapport || it is Ft8Qso.Bout.RRapport || it is Ft8Qso.Bout.Accuse }
            }
            if (dit && (r == null || l.tranche > r.tranche || (l.tranche == r.tranche && de == c))) r = l
        }
        r ?: return null
        // Whole slots gone by since that line's own slot ended.
        val passees = (maintenantMs - (r.tranche + dureeMs)) / dureeMs
        if (maintenantMs - r.tranche < 0 || passees >= silence) return null
        val b = Ft8Qso.bout(r.texte)
        if (base(r.appelant!!) == c) {
            if (estCq(r) || b is Ft8Qso.Bout.Accuse) return null
            val autre = appele(r) ?: return null
            if (base(autre) == m || base(autre) == c) return null
            return Contact(autre, r.tranche)
        }
        // Another station's line to it.
        if (b is Ft8Qso.Bout.Accuse) {
            if (b.mot == "73") return null
            // Its RR73 or RRR: the station's own 73 comes in the next slot; free once that slot is over.
            if (passees >= 1) return null
        }
        return Contact(r.appelant, r.tranche)
    }

    /** Every station of [lignes] that is in a contact with another one than [moi] now: bare callsign → the other station. */
    fun occupees(lignes: List<Ft8Qso.Recu>, moi: String, maintenantMs: Long, dureeMs: Long, silence: Int = SILENCE): Map<String, String> {
        val m = base(moi)
        val stations = LinkedHashSet<String>()
        for (l in lignes) {
            l.appelant?.let { stations += base(it) }
            appele(l)?.let { stations += base(it) }
        }
        val sortie = LinkedHashMap<String, String>()
        for (s in stations) {
            if (s.isBlank() || s == m) continue
            contact(lignes, s, moi, maintenantMs, dureeMs, silence)?.let { sortie[s] = it.avec }
        }
        return sortie
    }
}

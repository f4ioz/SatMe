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
 * The FT4/FT8 stations of a pass put on the journal's map and globe: each station where its locator says (the middle of its square), named,
 * from the moment it was decoded and fading when it is heard no more — one presence per spell of being heard, not one per message, so a
 * station calling every slot is one label, not forty. The same list serves the page, the video and the pictures.
 */
object StationsFt {
    /** A station heard from [deMs] to [finMs] (UTC ms; the last message's end plus the time it stays), at [lat], [lon]. */
    data class Presence(val deMs: Long, val finMs: Long, val lat: Double, val lon: Double, val indicatif: String, val locator: String, val genre: String)

    /** How long a station stays after its last message, and the last stretch over which it fades. */
    const val RESTE_MS = 45_000L
    const val RESTE_QSO_MS = 120_000L
    const val FONDU_MS = 10_000L
    /** Two messages of a station closer than this are one spell. */
    const val FUSION_MS = 60_000L
    /** Never more than this many labels for a pass (the contacts, mine and the CQs first). */
    const val MAX = 400

    /** What a presence is, for its colour: « moi » (it called me), « qso » (a contact of the pass), « cq », else « x ». */
    const val MOI = "moi"; const val QSO = "qso"; const val CQ = "cq"; const val AUTRE = "x"

    /**
     * The spells of every station that has a locator: the locator it gave in any of its messages of the pass (the latest wins),
     * placed by [centre] (the middle of the square; null: not a locator). Stations without one are not placed.
     */
    fun presences(l: List<JournalFt.Decode>, moi: String, qsos: Collection<String>, centre: (String) -> Pair<Double, Double>?): List<Presence> {
        val parQui = l.filter { !it.appelant.isNullOrBlank() }.groupBy { it.appelant!!.trim().uppercase() }
        val sortie = ArrayList<Presence>()
        for ((qui, ds) in parQui) {
            val tries = ds.sortedBy { it.tMs }
            val loc = tries.lastOrNull { !it.locator.isNullOrBlank() && centre(it.locator!!) != null }?.locator ?: continue
            val c = centre(loc) ?: continue
            var debut = JournalFt.instant(tries[0]); var fin = debut; var genre = AUTRE
            fun ferme() {
                val reste = if (genre == QSO || genre == MOI) RESTE_QSO_MS else RESTE_MS
                sortie += Presence(debut, fin + reste, c.first, c.second, qui, loc, genre)
            }
            for (d in tries) {
                val i = JournalFt.instant(d)
                if (i - fin > FUSION_MS) { ferme(); debut = i; genre = AUTRE }
                fin = i
                val g = when {
                    JournalFt.pourMoi(d, moi) -> MOI
                    JournalFt.avecQso(d, qsos) -> QSO
                    JournalFt.estCq(d) -> CQ
                    else -> AUTRE
                }
                if (rang(g) > rang(genre)) genre = g
            }
            ferme()
        }
        val tries = sortie.sortedBy { it.deMs }
        if (tries.size <= MAX) return tries
        return tries.sortedWith(compareByDescending<Presence> { rang(it.genre) }.thenByDescending { it.deMs }).take(MAX).sortedBy { it.deMs }
    }

    private fun rang(g: String) = when (g) { MOI -> 3; QSO -> 2; CQ -> 1; else -> 0 }

    /** How visible a presence is at [t]: 0 before it and after it, 1 while it stays, fading over its last [FONDU_MS]. */
    fun alpha(p: Presence, t: Long): Double = when {
        t < p.deMs || t > p.finMs -> 0.0
        p.finMs - t >= FONDU_MS -> 1.0
        else -> ((p.finMs - t).toDouble() / FONDU_MS).coerceIn(0.0, 1.0)
    }

    /** The label for a display mode: « indicatif », « locator » or « les deux » (« indicatif · locator »). */
    fun libelle(p: Presence, mode: String): String = when (mode) {
        "locator" -> p.locator
        "les-deux" -> p.indicatif + " · " + p.locator
        else -> p.indicatif
    }

    /** The presences showing at [t] (alpha > 0). */
    fun visibles(l: List<Presence>, t: Long): List<Presence> = l.filter { alpha(it, t) > 0.0 }
}

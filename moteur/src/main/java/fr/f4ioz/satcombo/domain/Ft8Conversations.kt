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
 * The decoded messages grouped by conversation: one group per pair of stations (unordered, A ⇄ B, the base callsigns), the general
 * calls (CQ…) in one group « CQ ». Pure: the page only displays it.
 *
 * Each group says when it was last active, whether it is under way or closed (its last message is RR73, RRR or 73), and whether it is
 * mine (I am one of the two). Mine first (the one with [partenaire] on top), then by last activity, newest first.
 */
object Ft8Conversations {
    data class Ligne(val tMs: Long, val de: String?, val a: String?, val texte: String)

    enum class Etat { EN_COURS, TERMINE }

    data class Conversation(val cle: String, val a: String, val b: String, val derniereMs: Long, val etat: Etat, val miene: Boolean, val lignes: List<Ligne>)

    const val CLE_CQ = "CQ"

    private fun cq(l: Ligne) = l.texte.trim().uppercase().let { it == "CQ" || it.startsWith("CQ ") }

    /** The unordered key of a pair of stations (base callsigns), or [CLE_CQ] for a general call, or the lone station's. */
    fun cle(l: Ligne): String {
        if (cq(l)) return CLE_CQ
        val x = l.de?.let { Ft8Qso.base(it) }.orEmpty(); val y = l.a?.let { Ft8Qso.base(it) }.orEmpty()
        return if (y.isEmpty()) x else listOf(x, y).sorted().joinToString("⇄")
    }

    fun termine(texte: String): Boolean = Ft8Qso.bout(texte).let { it is Ft8Qso.Bout.Accuse }

    /**
     * [lignes] in any order; [moi] my callsign; [partenaire] the contact under way (kept on top among mine); [seulementMiens] keeps mine only.
     */
    fun groupe(lignes: List<Ligne>, moi: String, partenaire: String? = null, seulementMiens: Boolean = false): List<Conversation> {
        val moiB = Ft8Qso.base(moi)
        val parB = partenaire?.let { Ft8Qso.base(it) }
        val groupes = lignes.groupBy { cle(it) }.map { (k, l) ->
            val tri = l.sortedBy { it.tMs }
            val cqG = k == CLE_CQ
            val noms = if (cqG) listOf(CLE_CQ, "") else k.split("⇄").let { if (it.size == 1) listOf(it[0], "") else it }
            val miene = !cqG && moiB.isNotBlank() && (noms[0] == moiB || noms[1] == moiB)
            Conversation(k, noms[0], noms[1], tri.last().tMs, if (!cqG && termine(tri.last().texte)) Etat.TERMINE else Etat.EN_COURS, miene, tri)
        }.filter { !seulementMiens || it.miene }
        fun rang(c: Conversation) = when {
            c.miene && parB != null && (c.a == parB || c.b == parB) -> 0
            c.miene -> 1
            else -> 2
        }
        return groupes.sortedWith(compareBy<Conversation> { rang(it) }.thenByDescending { it.derniereMs })
    }
}

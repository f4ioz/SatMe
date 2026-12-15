/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.phonie

import java.text.Normalizer

/**
 * The smart part of « spelling in letters » (pure functions, no I/O), around [LangageOm]'s runs:
 *
 * - [avant], before the runs are read: the engine often glues what is spelt (« DELTA-MIKE9EchoEchoCQSATILITE »)
 *   or mishears a name (« Delsa » for Delta) — words glued are cut back into words ([deColle]), and a word one
 *   letter off a name of the alphabet, next to a word of the alphabet or a figure, is put right ([flou]);
 * - [apres], once the callsigns are written: one that is one letter off a callsign of the log (or the station's)
 *   gets that one proposed, with a « ? » — « DM9EED (DM9EE ?) »; the heard form is always kept, nothing invented;
 * - [reperes]: where the callsigns and grid squares are in a text (to show them in colour).
 *
 * Text only: nothing heard is ever an order.
 */
object EpellationRadio {

    /** What is known of the station and its log, to make a doubtful reading surer. [connus]: callsigns (any form, their base is used). */
    data class Contexte(val moi: String = "", val connus: Set<String> = emptySet())

    enum class Genre { INDICATIF, CARRE }
    class Repere(val debut: Int, val fin: Int, val genre: Genre)

    private val NOMS = listOf("Alfa", "Bravo", "Charlie", "Delta", "Echo", "Foxtrot", "Golf", "Hotel", "India", "Juliett", "Kilo",
        "Lima", "Mike", "November", "Oscar", "Papa", "Quebec", "Romeo", "Sierra", "Tango", "Uniform", "Victor", "Whiskey", "Xray",
        "Yankee", "Zulu")

    /** [Contexte]'s whole job on [t], in the order [LangageOm.corrige] needs: before the runs ([avant]) and after ([apres]). */
    fun corrige(t: String, ctx: Contexte): String = apres(avant(t), ctx)

    // ------------------------------------------------------------------ before: glued and misheard words

    fun avant(t: String): String = flou(deColle(t))

    private fun norme(s: String): String =
        Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")

    /** A word of the alphabet or a figure (long enough not to be found inside any word), its writing; null otherwise. */
    private fun piece(n: String): Pair<String, Boolean>? {
        if (n == "cq") return "CQ" to false
        AnalysePhonie.otan(n)?.let { if (n.length >= 4 || n == "fox") return NOMS[it - 'A'] to true }
        if (n.length >= 3) AnalysePhonie.chiffre(n, "")?.let { return it.toString() to false }
        return null
    }

    private val CHUNK = Regex("[\\p{L}\\p{Nd}]{6,}")
    private val SORTES = Regex("\\p{Nd}+|[^\\p{Nd}]+")

    /** « DeltaMike9EchoEchoCQ » → « Delta Mike 9 Echo Echo CQ »: only a run of two names or more (or one name and figures). */
    fun deColle(t: String): String = CHUNK.replace(t) { m -> segmente(m.value) ?: m.value }

    private fun segmente(s: String): String? {
        val n = norme(s)
        if (n.length != s.length) return null
        val sorties = ArrayList<String>()
        var noms = 0; var chiffres = 0; var pieces = 0
        var residu = ""
        val sequences = SORTES.findAll(s).toList()
        for ((idx, q) in sequences.withIndex()) {
            val dernier = idx == sequences.lastIndex
            if (q.value[0].isDigit()) {
                if (residu.isNotEmpty()) return null
                q.value.forEach { sorties += it.toString(); chiffres++; pieces++ }
                continue
            }
            if (residu.isNotEmpty()) return null
            val sq = norme(q.value)
            val (dedans, reste) = decoupe(sq, q.value, dernier) ?: return null
            dedans.forEach { (txt, nato) -> sorties += txt; pieces++; if (nato) noms++ }
            residu = reste
        }
        val bon = noms >= 2 || (noms >= 1 && chiffres >= 1 && pieces >= 3)
        if (!bon) return null
        return (sorties + listOfNotNull(residu.ifEmpty { null })).joinToString(" ")
    }

    /** [n] (normalised, [brut] as heard) cut into words: its pieces and what is left at its end (only when [finOk]); fewest leftovers, then fewest pieces. */
    private fun decoupe(n: String, brut: String, finOk: Boolean): Pair<List<Pair<String, Boolean>>, String>? {
        val m = n.length
        // best[i]: the pieces covering n[0, i) exactly, or null.
        val best = arrayOfNulls<List<Pair<String, Boolean>>>(m + 1)
        best[0] = emptyList()
        for (i in 0 until m) {
            val b = best[i] ?: continue
            for (j in i + 1..minOf(m, i + 8)) {
                val p = piece(n.substring(i, j)) ?: continue
                val c = b + p
                val e = best[j]
                if (e == null || c.size < e.size) best[j] = c
            }
        }
        best[m]?.let { return it to "" }
        if (!finOk) return null
        for (i in m - 1 downTo 1) best[i]?.let { if (it.isNotEmpty()) return it to brut.substring(i) }
        return null
    }

    // ------------------------------------------------------------------ before: a name one letter off

    private val MOT = Regex("[\\p{L}]+")
    private val LIEN_FLOU = Regex("[\\s,\\-.]*")

    /** A word one letter off a name of the alphabet (same first letter, 5 letters or more) next to a name or a figure: the name. */
    fun flou(t: String): String {
        val mots = MOT.findAll(t).toList()
        if (mots.size < 2) return t
        val valeurs = mots.map { it.value }.toMutableList()
        val change = BooleanArray(mots.size)
        fun ancre(k: Int): Boolean {
            val v = norme(valeurs[k])
            return piece(v)?.let { it.second || it.first[0].isDigit() } == true || (v.length == 1 && v[0].isDigit())
        }
        for (k in mots.indices) {
            val v = norme(valeurs[k])
            if (v.length < 5 || piece(v) != null) continue
            if (AnalysePhonie.lettre(v, "") != null) continue
            val voisin = (k - 1).takeIf { it >= 0 && t.substring(mots[it].range.last + 1, mots[k].range.first).matches(LIEN_FLOU) && ancre(it) }
                ?: (k + 1).takeIf { it < mots.size && t.substring(mots[k].range.last + 1, mots[it].range.first).matches(LIEN_FLOU) && ancre(it) }
            if (voisin == null) continue
            val proches = NOMS.filter { it[0].lowercaseChar() == v[0] && distance(v, norme(it)) <= 1 }
            if (proches.size == 1) { valeurs[k] = proches[0]; change[k] = true }
        }
        if (change.none { it }) return t
        val sb = StringBuilder(t)
        for (k in mots.indices.reversed()) if (change[k]) sb.replace(mots[k].range.first, mots[k].range.last + 1, valeurs[k])
        return sb.toString()
    }

    /** Edit distance (insertion, deletion, substitution). */
    fun distance(a: String, b: String): Int {
        var prec = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val cur = IntArray(b.length + 1); cur[0] = i
            for (j in 1..b.length) cur[j] = minOf(prec[j] + 1, cur[j - 1] + 1, prec[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            prec = cur
        }
        return prec[b.length]
    }

    // ------------------------------------------------------------------ after: callsigns against the log

    private val INDICATIF = Regex("(?<![\\p{L}\\p{Nd}/])((?:[A-Z0-9]{1,3}/)?[A-Z0-9]{1,3}[0-9][A-Z]{1,4}(?:/[A-Z0-9]{1,4})?)(?![\\p{L}\\p{Nd}/])")

    /** A callsign written that the log (or the station) does not know but one letter off one it does: « DM9EED (DM9EE ?) ». */
    fun apres(t: String, ctx: Contexte): String {
        val connus = (ctx.connus + ctx.moi).map { AnalysePhonie.base(it.uppercase().trim()) }.filter { it.length >= 5 }.toSet()
        if (connus.isEmpty()) return t
        return INDICATIF.replace(t) { m ->
            val c = m.groupValues[1]
            if (c in connus || AnalysePhonie.base(c) in connus || t.startsWith(" (", m.range.last + 1) || !AnalysePhonie.plausible(c) { true }) return@replace m.value
            val proches = connus.filter { k -> k[0] == c[0] && Math.abs(k.length - c.length) <= 1 && distance(k, c) == 1 }
            if (proches.size == 1) "${m.value} (${proches[0]} ?)" else m.value
        }
    }

    // ------------------------------------------------------------------ where they are

    private val CARRE = Regex("(?<![\\p{L}\\p{Nd}])([A-R]{2}[0-9]{2}(?:[A-X]{2})?)(?![\\p{L}\\p{Nd}])")

    /** Callsigns (written in capitals, with a country) and grid squares of [t], in order. */
    fun reperes(t: String): List<Repere> {
        val l = ArrayList<Repere>()
        val carres = CARRE.findAll(t).map { it.range }.toList()
        // « JN18FS » is a grid square before it is a Japanese callsign.
        for (m in INDICATIF.findAll(t)) if (m.range !in carres && AnalysePhonie.plausible(m.groupValues[1]) { true }) l += Repere(m.range.first, m.range.last + 1, Genre.INDICATIF)
        for (r in carres) l += Repere(r.first, r.last + 1, Genre.CARRE)
        return l.sortedBy { it.debut }
    }

    /** The callsigns of [t] (written), each once, in order. */
    fun indicatifs(t: String): List<String> =
        reperes(t).filter { it.genre == Genre.INDICATIF }.map { t.substring(it.debut, it.fin) }.distinct()
}

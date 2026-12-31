/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.sstv

import fr.f4ioz.satcombo.cw.AnalyseCw
import fr.f4ioz.satcombo.datv.IndicatifsImage
import fr.f4ioz.satcombo.domain.Dxcc

/**
 * What the lines read in a picture ([LecteurTexte]) say of it: who sent it,
 * to whom, the grid squares, the report. The sender is the callsign after
 * « DE », in MMSSTV's band at the top, or the only one not called; with
 * two and nothing to part them, the lower one, as nearly every operator
 * lays a reply out (the other's callsign above, his own below) — then only
 * likely.
 */
object ElementsImage {

    /** How sure the sender is. */
    enum class Surete(val code: String) { AUCUNE(""), PROBABLE("probable"), SUR("sur"), FSK("fsk") }

    data class Elements(
        val emetteur: String = "", val surete: Surete = Surete.AUCUNE, val correspondants: List<String> = emptyList(),
        val locators: List<String> = emptyList(), val report: String = "", val texte: String = "",
        /** The sender comes from the other copies of the same picture. */
        val parCopies: Boolean = false,
    ) {
        val vide get() = emetteur.isEmpty() && correspondants.isEmpty() && locators.isEmpty() && report.isEmpty() && texte.isEmpty()
    }

    /** A callsign read: where, how sure of its letters, what stands around it. */
    private class Vu(val call: String, val sur: Boolean, val y: Int, val h: Int, var de: Boolean, var appele: Boolean, val bandeau: Boolean, val vue: Int)

    private val CARRE6 = Regex("^[A-R]{2}[0-9]{2}[A-X]{2}$")
    private val CARRE4 = Regex("^[A-R]{2}[0-9]{2}$")
    private val REPORT = Regex("^[1-5][1-9][1-9]$")
    private val RST = setOf("RST", "RSV", "RS", "UR")
    private val DE = setOf("DE", "FROM")
    private val SOSIES = HashSet<String>().apply {
        for (p in listOf("4A", "0O", "1I", "1L", "1J", "5S", "8B", "2Z", "6G", "7T", "0Q", "0D", "38", "3B", "OD", "OQ", "UV", "MN", "VY", "CG", "EF", "PR", "8S", "0U", "0C", "IL", "4H", "7Z", "0G", "OG", "UJ", "XK", "9G")) { add(p); add(p.reversed()) }
    }

    fun base(call: String): String = AnalyseCw.base(call) ?: call

    /** One sign wrong (swapped, missing or added) between [a] and [b]: 1 when a look-alike or the edge lost, 2 when any other; else 9. */
    internal fun ecart(a: String, b: String): Int {
        if (a == b) return 0
        if (a.length == b.length) {
            val d = a.indices.filter { a[it] != b[it] }
            val s = d.count { "${a[it]}${b[it]}" in SOSIES }
            return when { d.size == 1 -> 2 - s; d.size == 2 && s == 2 -> 2; else -> 9 }
        }
        val (c, l) = if (a.length < b.length) a to b else b to a
        if (l.length != c.length + 1) return 9
        if (l.drop(1) == c || l.dropLast(1) == c) return 1
        return if (l.indices.any { l.removeRange(it, it + 1) == c }) 2 else 9
    }

    private fun bon(c: String): Boolean = IndicatifsImage.plausible(c) != null && base(c).let { b ->
        val k = b.indexOfLast { it.isDigit() }
        b.length - k - 1 in 1..4 && b.length in 4..7 && b.count { it.isDigit() } <= 2 && (Dxcc.prefixe(b.substring(0, k)) || Dxcc.prefixe(b.substring(0, k + 1))) &&
            Regex("^(?:[A-Z]{1,2}|[A-Z][0-9]|[0-9][A-Z])[0-9][A-Z]{1,4}$").matches(b)
    }

    /**
     * One word as a callsign and whether its letters are sure; [connus] the
     * callsigns already read or heard with the pictures and how many times,
     * [carnet] says one is in the log.
     */
    private fun indicatif(mot: String, score: Float, deux: Boolean, seul: Boolean, connus: Map<String, Int>, carnet: (String) -> Boolean): Pair<String, Boolean>? {
        if (carre(mot) != null || mot.length !in 4..11 || (mot.length == 4 && mot.none { it.isDigit() }) || mot.none { it.isLetter() } || CARRE6.matches(mot) || CARRE4.matches(mot)) return null
        val soi = connus[base(mot)] ?: 0
        val proche = if (mot.length < 4) emptyList() else connus.entries.filter { it.value >= maxOf(2, 4 * soi) && it.key.length >= 5 }
            .map { it to ecart(base(mot), it.key) }.filter { it.second <= 2 }.sortedWith(compareBy({ it.second }, { -it.first.value }))
        val p = proche.firstOrNull()?.takeIf { a -> proche.count { it.second == a.second } == 1 }
        val lettre = mot.length > 1 && base(mot).takeLastWhile { it.isLetter() }.length > 1
        if (bon(mot)) {
            if (carnet(base(mot))) return mot to true
            // Its letters well read: another callsign, unless one look-alike away from one much heard.
            if (p != null && (p.second == 1 || (!deux && score < 0.93f) || connus.getValue(p.first.key) >= 10 * maxOf(1, soi))) return p.first.key to false
            // One letter after the digit: often a longer one cut short.
            return mot to (soi >= 1 || (lettre && (deux && score >= 0.8f || score >= 0.95f)))
        }
        if (p != null && (mot.any { it.isDigit() } || p.second == 1 || mot.length >= 5 && deux)) return p.first.key to false
        return if (seul || mot.any { it.isDigit() }) repare(mot, deux)?.let { it to false } else null
    }

    /**
     * A word with a letter where the area digit goes (DGOCSG, PASDJ, UWBSM):
     * the callsign it makes; its suffix without a vowel, or the word read by
     * both looks — else a word is only a word.
     */
    private fun repare(mot: String, deux: Boolean): String? {
        if (mot.length !in 5..6 || mot in ANGLAIS) return null
        if (mot.any { it.isDigit() }) return IndicatifsImage.lis(mot).firstOrNull()?.takeIf { it.corrections > 0 && bon(it.indicatif) }?.indicatif
        if (mot.drop(3).any { it in "AEIOU" } && !(deux && mot[2] != 'O' && mot.drop(3).none { it in "EIOU" })) return null
        val c = when (mot[2]) { 'O' -> '0'; 'S' -> '5'; 'B' -> '8'; 'Z' -> '2'; 'A' -> '4'; else -> return null }
        return (mot.take(2) + c + mot.drop(3)).takeIf { bon(it) }
    }

    private fun carre(mot: String): String? {
        if (CARRE6.matches(mot)) return mot
        if (mot.length != 6) return null
        val c = mot.toCharArray()
        for (i in intArrayOf(2, 3)) c[i] = when (c[i]) { 'O', 'Q', 'D' -> '0'; 'I', 'L' -> '1'; 'S' -> '5'; 'B' -> '8'; 'Z' -> '2'; 'A' -> '4'; else -> c[i] }
        for (i in intArrayOf(0, 1, 4, 5)) c[i] = when (c[i]) { '0' -> 'O'; '1' -> 'I'; '5' -> 'S'; '8' -> 'B'; else -> c[i] }
        // At least one true digit, two true letters in front: a square, not a word.
        return String(c).takeIf { CARRE6.matches(it) && mot.substring(2, 4).any { d -> d.isDigit() } && mot.take(2).all { d -> d.isLetter() } && (!bon(mot) || mot[3] == 'Q') }
    }

    /** « CQSSTV », « CQ5STV » in one word, MMSSTV's own name in its band. */
    private val CQ_COLLE = Regex("\\bC[QO]-?[S58]{1,2}TV\\b")
    private val MMSSTV = Regex("\\bMM[S58]+[T1I]*[VYI]+\\b.*$")
    /** Words with a callsign's look once a letter is turned into a digit. */
    private val ANGLAIS = setOf("YEARS", "CLASS", "GLASS", "GRASS", "LASTS", "TESTS", "HASTY", "TASTY", "PASTY")

    private fun mots(t: String): List<String> = t.uppercase().replace(MMSSTV, "").replace(CQ_COLLE, "CQ SSTV").replace(Regex("^\\W*C[OG]\\b(?=\\W*(SSTV|CQ|DE|[A-Z0-9]{4,7}\\b))"), "CQ").replace('Ø', '0').split(Regex("[^A-Z0-9/]+")).map { it.trim('/') }.filter { it.isNotEmpty() }

    /** [lignes] of a picture [h] pixels high; [idFin] the callsign heard in FSK after it, [moi] ours. */
    fun lis(lignes: List<LecteurTexte.Ligne>, h: Int, idFin: String = "", moi: String = "", connus: Map<String, Int> = emptyMap(), entiere: Boolean = true, carnet: (String) -> Boolean = { false }): Elements {
        val bonnes = lignes.filter { it.score >= 0.55f }
        val par = HashMap<String, HashSet<Int>>()
        for (l in bonnes) for (m in mots(l.texte)) par.getOrPut(m) { HashSet() } += l.vue
        val vus = ArrayList<Vu>(); val carres = ArrayList<Pair<String, Int>>(); var report = ""; var cq = false
        for (vue in bonnes.map { it.vue }.distinct()) {
            // The boxes of one row, left to right, read as one line.
            val reste = bonnes.filter { it.vue == vue }.sortedBy { it.y0 }.toMutableList()
            while (reste.isNotEmpty()) {
                val a = reste.removeAt(0); val rang = arrayListOf(a)
                reste.removeAll { b -> (minOf(a.y1, b.y1) - maxOf(a.y0, b.y0) > 0.6 * minOf(a.h, b.h) && maxOf(a.h, b.h) < 2 * minOf(a.h, b.h)).also { if (it) rang += b } }
                val suite = rang.sortedBy { it.x0 }.flatMap { l -> colle(mots(l.texte), connus).map { it to l } }
                if (suite.any { it.first.startsWith("CQ") }) cq = true
                val ici = ArrayList<Pair<Int, Vu>>()
                for ((i, x) in suite.withIndex()) {
                    val (m, l) = x
                    val avant = suite.getOrNull(i - 1)?.first.orEmpty(); val apres = suite.getOrNull(i + 1)?.first.orEmpty()
                    carre(m)?.let { carres += it to l.h }
                    if (CARRE4.matches(m) && !bon(m) && l.score >= 0.8f && (avant.startsWith("LOC") || suite.size == 1 || ici.isNotEmpty())) carres += m to l.h
                    if (REPORT.matches(m) && l.score >= 0.7f && (avant in RST || suite.size <= 2 || ici.isNotEmpty())) { if (report.isEmpty()) report = m }
                    val (c, sur) = indicatif(m, l.score, (par[m]?.size ?: 0) > 1, suite.size == 1 || l.y1 <= h * 0.085 || avant in DE, connus, carnet) ?: continue
                    val v = Vu(c, sur, (l.y0 + l.y1) / 2, l.h, avant in DE, avant == "TO" || apres in DE || apres in RST || REPORT.matches(apres),
                        l.y1 <= h * 0.085 && l.x0 <= 12, vue)
                    // « DE » alone on the row above.
                    ici += i to v
                }
                vus += ici.map { it.second }
            }
        }
        // « DE » on its own line, the callsign right under it.
        for (l in bonnes) if (mots(l.texte) == listOf("DE")) vus.filter { it.vue == l.vue && it.y > l.y1 }.minByOrNull { it.y }?.takeIf { it.y - l.y1 < 3 * l.h }?.let { it.de = true }
        val texte = texte(bonnes)
        val fsk = idFin.trim().uppercase().takeIf { bon(it) }
        val grp = vus.groupBy { base(it.call) }
        // What the picture spells as heard in FSK: that one. An FSK callsign one sign off from one read surely and known: the picture's.
        val tous = grp.keys.toList()
        fun sur(c: String) = grp.getValue(c).any { it.sur }
        fun nom(c: String) = grp.getValue(c).groupingBy { it.call }.eachCount().maxByOrNull { it.value }!!.key
        var emetteur = ""; var surete = Surete.AUCUNE
        if (fsk != null) {
            val f = base(fsk)
            val lu = tous.firstOrNull { it == f } ?: tous.filter { sur(it) && (connus[it] ?: 0) > (connus[f] ?: 0) && (ecart(it, f) <= 2 ||
                // Its first signs lost in the noise (SM8ABC for 3B8ABC), the picture signed « de ».
                ((connus[f] ?: 0) == 0 && it.length == f.length && it.takeLast(3) == f.takeLast(3) && grp.getValue(it).any { v -> v.de })) }.singleOrNull()
            if (lu != null && lu != f) { emetteur = nom(lu); surete = Surete.SUR } else { emetteur = fsk; surete = Surete.FSK }
        } else {
            val de = tous.filter { c -> grp.getValue(c).any { it.de } }
            val bandeau = tous.filter { c -> grp.getValue(c).any { it.bandeau && it.sur } }
            val libres = tous.filter { c -> grp.getValue(c).none { it.appele } && c != base(moi.uppercase()) }.ifEmpty { tous.filter { c -> grp.getValue(c).none { it.appele } } }
            val e = de.singleOrNull() ?: bandeau.singleOrNull()?.takeIf { it in libres }
            if (e != null) { emetteur = nom(e); surete = if (sur(e)) Surete.SUR else Surete.PROBABLE }
            // Alone, neither « CQ » nor « DE »: a whole picture's sender signs it, a report beside it says it is the one answered.
            else if (libres.size == 1 && tous.size == 1 && !cq && report.isNotEmpty()) grp.getValue(libres[0]).forEach { it.appele = true }
            else if (libres.size == 1) { emetteur = nom(libres[0]); surete = if (sur(libres[0]) && (cq || tous.size > 1 || entiere)) Surete.SUR else Surete.PROBABLE }
            else if (libres.size > 1) { emetteur = nom(libres.maxByOrNull { c -> grp.getValue(c).maxOf { it.y } }!!); surete = Surete.PROBABLE }
        }
        val autres = tous.filter { it != base(emetteur) && ecart(it, base(emetteur)) > 2 && (sur(it) || grp.getValue(it).any { v -> v.appele || v.de }) }.map { nom(it) }
        return Elements(emetteur, surete, autres.take(3), carres(carres), report.takeIf { emetteur.isNotEmpty() || autres.isNotEmpty() || cq }.orEmpty(), texte)
    }

    /** Words glued or cut by the reader: « DEDO4ABC », « CQSSTVDEDJ9ABC », « OK2 DGB ». */
    private fun colle(m: List<String>, connus: Map<String, Int>): List<String> {
        val r = ArrayList<String>()
        var i = 0
        while (i < m.size) {
            val a = m[i]
            val deux = if (i + 1 < m.size) a + m[i + 1] else ""
            if (deux.length in 4..7 && !bon(a) && !bon(m[i + 1]) && a !in DE && !a.startsWith("CQ") && a.any { it.isDigit() } && m[i + 1].all { it.isLetter() } && m[i + 1] !in DE && deux in connus) { r += deux; i += 2; continue }
            if (!bon(a) && !CARRE6.matches(a)) {
                val k = a.indices.firstOrNull { k -> a.startsWith("DE", k) && k + 2 < a.length && bon(a.substring(k + 2)) && (k == 0 || bon(a.substring(0, k)) || a.startsWith("CQ")) }
                if (k != null) { if (k > 0) r += a.substring(0, k); r += "DE"; r += a.substring(k + 2); i++; continue }
            }
            r += a; i++
        }
        return r
    }

    /** The squares, the largest written first; « JO52 » said by « JO52TG » dropped. */
    private fun carres(l: List<Pair<String, Int>>): List<String> {
        val g = l.groupBy { it.first }.map { (c, v) -> Triple(c, v.maxOf { it.second }, v.size) }.sortedByDescending { it.second * (if (it.third > 1) 2 else 1) }.map { it.first }
        return g.filter { c -> c.length == 6 || g.none { it.length == 6 && it.startsWith(c) } }.take(2)
    }

    /** The readable lines, for the search: each once, in the first look that read it best. */
    private fun texte(l: List<LecteurTexte.Ligne>): String {
        val r = ArrayList<LecteurTexte.Ligne>()
        for (x in l.filter { it.score >= 0.75f && it.texte.count { c -> c.isLetterOrDigit() } >= 2 }.sortedByDescending { it.score }) {
            if (r.none { y -> minOf(x.x1, y.x1) - maxOf(x.x0, y.x0) > 0.5 * minOf(x.x1 - x.x0, y.x1 - y.x0) && minOf(x.y1, y.y1) - maxOf(x.y0, y.y0) > 0.5 * minOf(x.h, y.h) }) r += x
        }
        return r.sortedWith(compareBy({ it.y0 / 12 }, { it.x0 })).joinToString(" · ") { it.texte.replace(Regex("\\s+"), " ").trim() }.take(400)
    }
}

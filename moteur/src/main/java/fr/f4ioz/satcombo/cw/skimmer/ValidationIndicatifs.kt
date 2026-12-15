/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.cw.skimmer

import fr.f4ioz.satcombo.domain.Dxcc

/**
 * Which callsigns a trace's text really holds — what a skimmer gets wrong
 * too often (« busted » calls: S53BV read SH3BV, G0BQV read G0BQVK). Written
 * here from the idea only (a call is believed once it was read the same way
 * twice; a call one letter away from a call already believed is that call):
 *
 * - **words run together are taken apart first** ([detache]): « CQ », « DE »,
 *   « TU », « TEST », « CWT », « 5NN », « 599 »… before or after a call
 *   (« DEN4ZR », « G0BQVK » → « G0BQV » + « K », « 5NN5NN » → « 5NN 5NN »);
 *   a single letter (« TN4ZR » of « CWT N4ZR ») only when the call without it
 *   is known (MASTER.SCP, the logbook) or already read on the trace;
 * - a word becomes a call only with a call's shape ([forme]), a prefix of a
 *   DXCC entity ([entite]) and nothing of a report in it (« 5NN5NN »,
 *   « H7N57N » are not calls);
 * - **one letter off** ([distance1]: one letter changed, added or missing) a
 *   call of the same trace read more often — or known when it is not — it is
 *   **merged** into it ([Lecture.variantes]): no label of its own; with
 *   MASTER.SCP loaded, a word it does not know with exactly one known
 *   neighbour one letter off is read as that neighbour ([Lecture.corrigeDe]);
 * - **believed** ([Statut.VALIDE]) only after **two readings that agree**
 *   (three when MASTER.SCP is loaded and does not know it), more often than
 *   any variant merged into it; or **known and read once cleanly** (a
 *   confidence of [NETTE] at least, not mended). A prefix that exists
 *   (cty) is never enough alone: such a call stays shown, pale (« douteux »).
 *
 * The skimmer ([SkimmerCw]) merges in the same way a doubtful call one letter
 * off a believed one within ±200 Hz on another trace.
 */
class ValidationIndicatifs(
    /** The callsign's entity name, or null (no known prefix). */
    val entite: (String) -> String? = { c -> Dxcc.entite(c)?.nom },
    /** Calls known to be real (MASTER.SCP, the logbook, the cluster): null when no list is loaded. */
    private val connus: () -> ((String) -> Boolean)? = { null },
) {
    enum class Statut { DOUTEUX, VALIDE }

    /** The list of known calls now (null: none loaded). */
    fun liste(): ((String) -> Boolean)? = connus()

    /** A call read on a trace: how often, how surely, in what context, which variants were merged into it. */
    class Lecture(val indicatif: String) {
        /** Its own readings (the variants merged into it are counted in [absorbe]). */
        var fois = 0; private set
        var confiance = 0.0; private set
        /** Readings with a confidence of [NETTE] at least, as read (not mended from another word). */
        var nettes = 0; private set
        /** Readings mended from another word (a known neighbour, a cut). */
        var corrigees = 0; private set
        var apresDe = false; private set
        var autourCq = false; private set
        var derniereMs = 0L; private set
        /** The word it was read as before being mended (« TN4ZR », « SH3BV »), or "". */
        var corrigeDe = ""
        /** Readings of the variants merged into it (one letter off, see [ValidationIndicatifs]). */
        var absorbe = 0; internal set
        /** The variants merged into it. */
        val variantes = LinkedHashSet<String>()
        /** The readings of its most read variant. */
        var variantePlus = 0; internal set
        fun vue(conf: Double, de: Boolean, cq: Boolean, ms: Long, corrige: Boolean = false) {
            fois++; confiance = (confiance * (fois - 1) + conf) / fois; apresDe = apresDe || de; autourCq = autourCq || cq; derniereMs = ms
            if (corrige) corrigees++ else if (conf >= NETTE) nettes++
        }
        /** Everything read of it: its own readings and its variants'. */
        val total: Int get() = fois + absorbe
        /** The call of the same trace it is merged into (one letter off, stronger), or null: it stands alone. */
        var maitre: String? = null; internal set
    }

    /** One trace's reading: the words as they come, the calls found in them. */
    inner class Trace {
        /** Every call read (merged ones too: see [Lecture.maitre]), in the order first read. */
        val lectures = LinkedHashMap<String, Lecture>()
        private val mots = ArrayDeque<Pair<String, Double>>()
        private val mot = StringBuilder()
        private var confMot = 1.0
        /** The gap before each letter of the word under way (dots, the fine decoder's; NaN: unknown). */
        private val ecarts = ArrayList<Double>()
        var cqMs = 0L; private set
        var qrlMs = 0L; private set
        var rapportMs = 0L; private set

        /**
         * One character as the decoder gives it (" " ends a word), with its confidence; [ms] its time; [ecart] the
         * silence before it in dots when the decoder knows it (the fine one), else NaN.
         */
        fun caractere(c: String, conf: Float, ms: Long, ecart: Double = Double.NaN) {
            if (c == " ") { finMot(ms); return }
            if (mot.length > 16) { mot.setLength(0); ecarts.clear(); confMot = 1.0 }
            mot.append(c); repeat(c.length) { ecarts += ecart }; confMot = minOf(confMot, conf.toDouble())
        }

        /** Ends the word under way (a long silence counts as a word gap). */
        fun finMot(ms: Long) {
            if (mot.isEmpty()) return
            val brut = mot.toString(); val conf = confMot
            val gaps = ecarts.toDoubleArray()
            mot.setLength(0); ecarts.clear(); confMot = 1.0
            // Words run together taken apart: the known words around; else the language model's cut, helped by the gaps.
            val d = detache(brut) { c -> c in lectures }
            if (d.size > 1) for (p in d) motLu(p, conf, ms, de = brut, coupe = false)
            else { val l = DecoupeMots.decoupe(brut, gaps); for (p in l) motLu(p, conf, ms, de = if (l.size > 1) brut else "", coupe = l.size > 1) }
        }

        private fun motLu(m: String, conf: Double, ms: Long, de: String, coupe: Boolean) {
            mots.addLast(m to conf); while (mots.size > 6) mots.removeFirst()
            when {
                m == "CQ" || m == "TEST" -> cqMs = ms
                m == "QRL?" || m == "QRL" -> qrlMs = ms
                RAPPORT.matches(m) -> rapportMs = ms
            }
            val avant = mots.getOrNull(mots.size - 2)?.first
            val avant2 = mots.getOrNull(mots.size - 3)?.first
            val cq = avant == "CQ" || avant == "TEST" || avant2 == "CQ" || avant2 == "TEST" || ms - cqMs < 8_000
            for (cand in candidats(m)) {
                val l = lectures.getOrPut(cand.first) { Lecture(cand.first) }
                val lu = cand.second.ifEmpty { de }
                if (lu.isNotEmpty() && lu != cand.first && l.corrigeDe.isEmpty()) l.corrigeDe = lu
                l.vue(conf, avant == "DE", cq, ms, corrige = cand.second.isNotEmpty() || coupe)
            }
            while (lectures.size > 32) lectures.remove(lectures.keys.first())
            regroupe()
        }

        /**
         * The calls one letter apart merged: each goes into the strongest of its neighbours stronger than itself (known
         * when it is not, then read more often, then more surely, then read first); two known calls stay apart.
         * Worked out again after every word — nothing is lost: a variant read more often later takes the lead.
         */
        private fun regroupe() {
            val liste = connus()
            val l = lectures.values.toList()
            val connu = l.map { liste?.invoke(it.indicatif) == true }
            fun plusFort(i: Int, j: Int): Boolean = when {
                connu[i] != connu[j] -> connu[i]
                l[i].fois != l[j].fois -> l[i].fois > l[j].fois
                l[i].confiance != l[j].confiance -> l[i].confiance > l[j].confiance
                else -> i < j
            }
            val parent = IntArray(l.size) { -1 }
            for (j in l.indices) {
                var best = -1
                for (i in l.indices) {
                    if (i == j || (connu[i] && connu[j]) || !distance1(l[i].indicatif, l[j].indicatif) || !plusFort(i, j)) continue
                    if (best < 0 || plusFort(i, best)) best = i
                }
                parent[j] = best
            }
            for (x in l) { x.absorbe = 0; x.variantePlus = 0; x.variantes.clear(); x.maitre = null }
            for (j in l.indices) {
                var r = j; var n = 0
                while (parent[r] >= 0 && n++ < l.size) r = parent[r]
                if (r == j) continue
                l[j].maitre = l[r].indicatif
                l[r].absorbe += l[j].fois; l[r].variantes += l[j].indicatif; l[r].variantePlus = maxOf(l[r].variantePlus, l[j].fois)
            }
        }

        /** The calls standing alone (the merged ones left out). */
        fun seules(): List<Lecture> = lectures.values.filter { it.maitre == null }

        /** The call this trace's station uses: the one read most (after « DE » and around « CQ » counting double), valid first. */
        fun indicatif(): Lecture? = seules().maxByOrNull { (if (statut(it) == Statut.VALIDE) 1000 else 0) + it.total + (if (it.apresDe || it.autourCq) 2 else 0) }

        fun statut(l: Lecture): Statut = this@ValidationIndicatifs.statut(l)
    }

    /**
     * A word taken apart where known words were run into it (see [ValidationIndicatifs]): the pieces in order.
     * [deja]: a call already read (this trace), a reason enough to take a single letter off.
     */
    fun detache(mot: String, deja: (String) -> Boolean = { false }): List<String> {
        val m = mot.trim().uppercase()
        if (m.length < 3) return listOf(m)
        val liste = connus()
        fun sur(c: String) = forme(c) && entite(c) != null && !rejete(c)
        fun connu(c: String) = liste?.invoke(c) == true || deja(c)
        val seul = sur(m)
        val mConnu = connu(m)
        // A word made of known words only (« 5NN5NN », « TU5NN », « CQTEST »).
        mots(m)?.let { if (it.size > 1 && !mConnu) return it }
        for (p in COLLES_AVANT) {
            if (!m.startsWith(p) || m.length - p.length < 3) continue
            val r = m.substring(p.length)
            val reste = mots(r)?.takeIf { !sur(r) } ?: if (sur(r)) detache(r, deja) else null
            if (reste != null && (!seul || (connu(r) && !mConnu) || (p.length > 1 && !mConnu && sur(r)))) return listOf(p) + reste
        }
        for (s in COLLES_APRES) {
            if (!m.endsWith(s) || m.length - s.length < 3) continue
            val r = m.dropLast(s.length)
            if (!sur(r)) continue
            // After a four-letter suffix (« G0BQVK », « DL1ABCKN »): a call's suffix is three letters at most but for a few.
            val long = (SUFFIXE.find(m)?.groupValues?.get(1)?.length ?: 0) >= 4
            if (!seul || (connu(r) && !mConnu) || (long && !mConnu)) return listOf(r, s)
        }
        // A single letter before (« TN4ZR » of « CWT N4ZR », « RF5SIM »): only when the call without it is known.
        for (p in UNE_LETTRE_AVANT) {
            if (!m.startsWith(p) || m.length - 1 < 3) continue
            val r = m.substring(1)
            if (sur(r) && connu(r) && !mConnu) return listOf(p, r)
        }
        return listOf(m)
    }

    /** [m] made of known words only, cut so; else null. */
    private fun mots(m: String): List<String>? {
        if (m.isEmpty()) return emptyList()
        if (m in COLLABLES) return listOf(m)
        for (w in COLLABLES_LONGS) if (m.startsWith(w) && m.length > w.length) mots(m.substring(w.length))?.let { return listOf(w) + it }
        return null
    }

    /**
     * The calls a word may be: itself when it has a call's shape; mended run-togethers (« TN4ZR » → « N4ZR »,
     * « DEN4ZR » → « N4ZR », « N4ZRK » → « N4ZR ») when the mended one is known and the word is not; with MASTER.SCP,
     * its only known neighbour one letter off when it is not known itself. Pairs of (call, what it was read as when
     * mended).
     */
    fun candidats(mot: String): List<Pair<String, String>> {
        val m = mot.trim().uppercase()
        if (m.length < 3 || m.length > 14) return emptyList()
        val liste = connus()
        val r = ArrayList<Pair<String, String>>()
        val essais = ArrayList<String>()
        if (m.startsWith("DE") && m.length > 4) essais += m.substring(2)
        if (m.endsWith("K") && m.length > 4) essais += m.dropLast(1)
        if (m.endsWith("KN") && m.length > 5) essais += m.dropLast(2)
        if (m.length > 4) { essais += m.substring(1); essais += m.dropLast(1) }
        if (m.length > 5) essais += m.substring(2)
        val seul = forme(m) && entite(m) != null && !rejete(m)
        if (liste != null && !liste(m)) {
            val mieux = essais.firstOrNull { forme(it) && liste(it) && entite(it) != null }
            if (mieux != null) { r += mieux to m; return r }
            if (seul) voisinConnu(m, liste)?.let { r += it to m; return r }
        } else if (liste == null && !seul) {
            // No list: only « DE » or « K » run into a call are taken off (they are never part of one).
            val mieux = essais.take(3).firstOrNull { forme(it) && entite(it) != null && !rejete(it) && (m.startsWith("DE") || m.endsWith("K")) }
            if (mieux != null) { r += mieux to m; return r }
        }
        if (seul) r += m to ""
        return r
    }

    /** The one call of [liste] one letter off [m] (changed, added, missing), or null (none, or several). */
    fun voisinConnu(m: String, liste: (String) -> Boolean): String? {
        var trouve: String? = null
        for (v in voisins(m)) {
            if (!liste(v) || !forme(v) || entite(v) == null) continue
            if (trouve != null && trouve != v) return null
            trouve = v
        }
        return trouve
    }

    fun statut(l: Lecture): Statut {
        val liste = connus()
        val connu = liste?.invoke(l.indicatif) == true
        val ok = when {
            entite(l.indicatif) == null || rejete(l.indicatif) -> false
            // Letters of noise only (« E5E », « HH5H »), or a base of one or two characters: never a station, unless a list knows it.
            !connu && QualiteCw.indicatifDeBruit(l.indicatif) -> false
            l.maitre != null -> false
            l.confiance < 0.35 && l.fois < OCCURRENCES + 1 -> false
            // Known: read once cleanly, or twice as such, or three times mended (a neighbour of a known call is not proof).
            connu -> l.nettes >= 1 || l.fois - l.corrigees >= OCCURRENCES || l.fois >= OCCURRENCES + 1
            // Unknown: read the same way twice (three times when the list does not know it), more than any variant.
            l.fois <= l.variantePlus -> false
            // Stricter than before: one more reading, and a CQ or a DE around it (or said again and again).
            l.fois < (if (liste == null) OCCURRENCES + 1 else OCCURRENCES + 2) -> false
            else -> l.apresDe || l.autourCq || l.fois >= OCCURRENCES + 4
        }
        return if (ok) Statut.VALIDE else Statut.DOUTEUX
    }

    companion object {
        /** Readings before a call is believed (one more when the list does not know it). */
        const val OCCURRENCES = 2
        /** A clean reading: the decoder's confidence at least. */
        const val NETTE = 0.6
        /** A call's shape: an optional prefix part, a prefix with a figure, a suffix of 1 to 4 letters, an optional portable part. */
        private val FORME = Regex("""^(?:[A-Z0-9]{1,4}/)?(?:[A-Z]{1,2}|[0-9][A-Z]{1,2}|[A-Z][0-9][A-Z]?)[0-9]{1,2}[A-Z]{1,4}(?:/(?:[A-Z0-9]{1,4}))?$""")
        /** The suffix (the letters after the last figure, before a portable part). */
        private val SUFFIXE = Regex("""[0-9]([A-Z]{1,5})(?:/[A-Z0-9]{1,4})?$""")
        private val RAPPORT = Regex("""^[1-5][1-9N][1-9N]$|^5NN[0-9]*$|^599[0-9]*$""")
        private val MOTS = setOf("CQ", "DE", "TEST", "TU", "QRZ", "QRL", "QSL", "QSO", "QTH", "RST", "AGN", "PSE", "TNX", "FER", "UR", "ES", "GL", "73")
        /** Words often run into a call before it, and after it. */
        private val COLLES_AVANT = listOf("TEST", "CWT", "5NN", "599", "QRZ", "CQ", "DE", "TU")
        private val COLLES_APRES = listOf("K", "KN", "BK", "TU", "SK", "AR", "DE", "5NN", "599", "TEST")
        private val UNE_LETTRE_AVANT = listOf("T", "R", "E")
        /** Words that are never calls, for a word made of them only. */
        private val COLLABLES = setOf("CQ", "DE", "TU", "TEST", "CWT", "5NN", "599", "K", "KN", "BK", "AR", "SK", "R", "QRZ", "TNX", "73", "EE", "NR")
        private val COLLABLES_LONGS = COLLABLES.sortedByDescending { it.length }
        /** No call holds a report, nor a prefix letter-figure-letter then two figures (« H7N57N »). */
        private val NON_APPEL = Regex("""5NN|^[A-Z][0-9][A-Z][0-9]{2}""")
        private val SYMBOLES = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789/"

        fun forme(c: String): Boolean = c !in MOTS && FORME.matches(c) && c.count { it.isDigit() } <= 3 && !rejete(c)
        /** Read as a call's shape but holding a report or a run of figures no call has. */
        fun rejete(c: String): Boolean = NON_APPEL.containsMatchIn(c)
        /** A report: 599, 5NN, 579… (the « 599 » marker). */
        fun rapport(m: String): Boolean = RAPPORT.matches(m)

        /** [a] and [b] one letter apart: one changed, one added or one missing (not equal). */
        fun distance1(a: String, b: String): Boolean {
            if (a == b) return false
            val la = a.length; val lb = b.length
            if (kotlin.math.abs(la - lb) > 1) return false
            if (la == lb) return a.indices.count { a[it] != b[it] } == 1
            val (c, l) = if (la < lb) a to b else b to a
            var i = 0
            while (i < c.length && c[i] == l[i]) i++
            return c.substring(i) == l.substring(i + 1)
        }

        /** Every string one letter off [m]. */
        fun voisins(m: String): Sequence<String> = sequence {
            for (i in m.indices) {
                yield(m.removeRange(i, i + 1))
                for (c in SYMBOLES) if (c != m[i]) yield(m.substring(0, i) + c + m.substring(i + 1))
            }
            for (i in 0..m.length) for (c in SYMBOLES) yield(m.substring(0, i) + c + m.substring(i))
        }
    }
}

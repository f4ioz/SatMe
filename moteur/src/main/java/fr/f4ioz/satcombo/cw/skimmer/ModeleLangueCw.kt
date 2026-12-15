/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.cw.skimmer

import java.util.Random
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.ln

/**
 * A small **language model of CW characters** (an n-gram over the neural
 * stage's classes, [ModeleCw.ALPHABET]): how likely a character is after
 * the four before it, in radio-amateur traffic. Built when first needed
 * from [CorpusCw] — QSOs, contests and calls made up here from templates
 * written for TellusMe and random calls of a callsign's shape: no corpus
 * of anyone else. Witten–Bell smoothing (each order mixed with the one
 * below by how many different characters followed the context).
 *
 * Used by the CTC beam search ([FaisceauCtc]) and to put back the word
 * gaps a decoder missed ([DecoupeMots]). Plain Kotlin, no state but a
 * cache: shared by every trace and thread.
 */
class ModeleLangueCw private constructor(private val ordre: Int, private val comptes: TableLongInt, private val totaux: TableLongInt) {

    private val cache = ConcurrentHashMap<Long, FloatArray>()

    /** The context of no character (the start of a text: as after a word gap). */
    val debut: Long get() = suivant(0L, ESPACE)

    /** The context after [ctx] and class [c]: the last [ordre] − 1 classes. */
    fun suivant(ctx: Long, c: Int): Long {
        val n = minOf(((ctx ushr 40).toInt()) + 1, ordre - 1)
        val bits = (((ctx and MASQUE) shl 6) or c.toLong()) and ((1L shl (6 * n)) - 1)
        return (n.toLong() shl 40) or bits
    }

    /** ln P(class [c] | [ctx]) (c ≥ 1: the blank has no place here). */
    fun logp(ctx: Long, c: Int): Float = vecteur(ctx)[c]

    /** ln P(· | [ctx]) for every class (index 0, the blank, unused). */
    fun vecteur(ctx: Long): FloatArray {
        cache[ctx]?.let { return it }
        val v = FloatArray(K)
        // A floor (a character never seen in the texts stays possible: the network decides there).
        for (c in 1 until K) v[c] = ln((1 - PLANCHER) * p(ctx, c) + PLANCHER / (K - 1)).toFloat()
        if (cache.size > 200_000) cache.clear()
        cache[ctx] = v
        return v
    }

    private fun p(ctx: Long, c: Int): Double {
        val n = (ctx ushr 40).toInt()
        val bas = if (n == 0) 1.0 / (K - 1) else p(raccourci(ctx), c)
        val tot = totaux.get(ctx * 2)
        if (tot <= 0) return bas
        val types = totaux.get(ctx * 2 + 1)
        return (comptes.get(ctx * 64 + c) + types * bas) / (tot + types)
    }

    /** The same context, its oldest class dropped. */
    private fun raccourci(ctx: Long): Long {
        val n = (ctx ushr 40).toInt() - 1
        return (n.toLong() shl 40) or ((ctx and MASQUE) and ((1L shl (6 * n)) - 1))
    }

    /** ln P of [texte] after a word gap (its characters, spaces included). */
    fun score(texte: String, ctx0: Long = debut): Double {
        var ctx = ctx0; var s = 0.0
        for (c in classes(texte)) { s += logp(ctx, c); ctx = suivant(ctx, c) }
        return s
    }

    companion object {
        val K = ModeleCw.ALPHABET.size
        const val ESPACE = 1
        /** The share of a uniform model mixed in. */
        const val PLANCHER = 0.03
        private const val MASQUE = (1L shl 40) - 1
        private val INDEX: Map<String, Int> = ModeleCw.ALPHABET.withIndex().filter { it.value.isNotEmpty() }.associate { it.value to it.index }

        /** A text's classes (« <SK> » one class; a character outside the alphabet skipped). */
        fun classes(t: String): IntArray {
            val r = ArrayList<Int>(t.length)
            var i = 0
            while (i < t.length) {
                if (t[i] == '<') { val j = t.indexOf('>', i); if (j > i) { INDEX[t.substring(i, j + 1)]?.let { r += it }; i = j + 1; continue } }
                INDEX[t[i].toString()]?.let { r += it }
                i++
            }
            return r.toIntArray()
        }

        /** Built from [textes] (each one a run of words), of order [ordre] (the character and the ones before it). */
        fun construit(textes: Sequence<String>, ordre: Int = 5): ModeleLangueCw {
            require(ordre in 2..9)
            val comptes = TableLongInt(1 shl 16); val totaux = TableLongInt(1 shl 15)
            val tmp = ModeleLangueCw(ordre, comptes, totaux)
            for (t in textes) {
                var ctx = tmp.debut
                for (c in classes(t.trim() + " ")) {
                    // Every order: the context and its shorter tails.
                    var h = ctx
                    while (true) {
                        if (comptes.ajoute(h * 64 + c, 1) == 1) totaux.ajoute(h * 2 + 1, 1)
                        totaux.ajoute(h * 2, 1)
                        if ((h ushr 40) == 0L) break
                        h = tmp.raccourci(h)
                    }
                    ctx = tmp.suivant(ctx, c)
                }
            }
            return tmp
        }

        @Volatile private var standard: ModeleLangueCw? = null

        /** The model of [CorpusCw] (built once, about a third of a second). */
        fun standard(): ModeleLangueCw = standard ?: synchronized(this) { standard ?: construit(CorpusCw.textes()).also { standard = it } }
    }
}

/** A map of long keys to int values, open addressing (the n-gram's counts: no boxing). */
class TableLongInt(capacite: Int) {
    private var cles = LongArray(capacite) { VIDE }
    private var vals = IntArray(capacite)
    var taille = 0; private set

    fun get(k: Long): Int {
        var i = place(k, cles.size)
        while (true) { val c = cles[i]; if (c == VIDE) return 0; if (c == k) return vals[i]; i = (i + 1) and (cles.size - 1) }
    }

    /** Adds [d] to [k]'s value: the new value. */
    fun ajoute(k: Long, d: Int): Int {
        if (taille * 2 >= cles.size) agrandit()
        var i = place(k, cles.size)
        while (true) {
            val c = cles[i]
            if (c == VIDE) { cles[i] = k; vals[i] = d; taille++; return d }
            if (c == k) { vals[i] += d; return vals[i] }
            i = (i + 1) and (cles.size - 1)
        }
    }

    private fun agrandit() {
        val ac = cles; val av = vals
        cles = LongArray(ac.size * 2) { VIDE }; vals = IntArray(ac.size * 2); taille = 0
        for (i in ac.indices) if (ac[i] != VIDE) ajoute(ac[i], av[i])
    }

    private fun place(k: Long, n: Int): Int { var h = k * -0x61c8864680b583ebL; h = h xor (h ushr 29); return (h.toInt()) and (n - 1) }

    companion object { private const val VIDE = Long.MIN_VALUE }
}

/**
 * The texts the language model learns from: radio-amateur traffic made
 * up here — calls (CQ, contests, answers), contest exchanges, QSOs with
 * their report, name, QTH, rig, weather, the ends of QSOs — from
 * templates written for TellusMe, with calls drawn with a callsign's
 * shape (a prefix of one or two letters, a figure and a letter, a letter
 * and a figure; a figure; one to three letters) and names and places of
 * our own lists. Fixed seed: the same model every time.
 */
object CorpusCw {
    private val NOMS = listOf("JEAN", "PIERRE", "PAUL", "MARC", "ALAIN", "LUC", "ERIC", "YVES", "GUY", "ANDRE", "MICHEL", "PHIL", "JOHN", "BOB", "BILL", "JIM",
        "TOM", "MIKE", "DAVE", "STEVE", "CHRIS", "PETER", "HANS", "KLAUS", "JAN", "PIOTR", "IVAN", "IGOR", "SERGE", "LUIS", "JOSE", "MARIO", "LUCA", "ANNA",
        "MARIE", "EVA", "SUE", "ANN", "KEN", "RON", "AL", "ED", "JO", "OLI", "FRED", "TONY", "RICK", "DAN", "GEORGE", "FRANK", "KARL", "OTTO", "LARS", "OLE")
    private val QTHS = listOf("PARIS", "LYON", "NANTES", "LILLE", "BREST", "NICE", "METZ", "DIJON", "TOURS", "ROUEN", "BERN", "BONN", "KOLN", "WIEN", "PRAHA",
        "ROMA", "MADRID", "OSLO", "RIGA", "LONDON", "LEEDS", "BOSTON", "DALLAS", "OHIO", "TEXAS", "NR", "NEAR", "CITY", "VILLAGE", "HILLS")
    private val RIGS = listOf("IC7300", "IC7610", "IC706", "TS590", "TS2000", "TS480", "FT991", "FT817", "FT857", "FT1000", "K3", "KX3", "K2", "HOMEBREW", "QRP")
    private val ANTS = listOf("DIPOLE", "INV V", "VERT", "GP", "YAGI", "3 EL YAGI", "LOOP", "LW", "EFHW", "BEAM", "WINDOM", "DELTA LOOP", "G5RV")
    private val WX = listOf("SUNNY", "CLOUDY", "RAIN", "SNOW", "FOG", "WINDY", "WARM", "COLD", "FINE", "OVC", "CLR")
    private val ETATS = listOf("MA", "NY", "CA", "TX", "OH", "FL", "WA", "ON", "QC", "BC", "PA", "VA", "NC", "GA", "MI", "IL")
    private val ZONES = listOf("14", "15", "16", "5", "3", "4", "20", "25", "28", "27", "33", "17", "18")
    private val LETTRES = "ABCDEFGHIJKLMNOPRSTUVWXYZ"
    /** TellusMe's words of CW traffic ([VocabulaireCw]) and a few more, for stretches of plain words. */
    private val VOCABULAIRE: List<String> = (VocabulaireCw.SENS.keys.filter { !it.contains(' ') } +
        listOf("ZONE", "FINE", "TEMP", "PWR", "ANT", "RIG", "WX", "QSB", "QRM", "QRN", "UP", "DWN", "NW", "OK", "HI", "SOLID", "COPY", "BEST", "VY", "GD", "DX",
            "(", ")", ".", ",", "=", "/", "+", "-", "<AR>", "<SK>", "<KN>", "<BT>", "<AS>", "<KA>")).distinct()

    /** A made-up call of a callsign's shape. */
    fun indicatif(a: Random): String {
        fun l() = LETTRES[a.nextInt(LETTRES.length)]
        val prefixe = when (a.nextInt(20)) {
            in 0..6 -> "${l()}"
            in 7..17 -> "${l()}${l()}"
            18 -> "${a.nextInt(9) + 1}${l()}"
            else -> "${l()}${a.nextInt(10)}"
        }
        val suffixe = buildString { repeat(when (a.nextInt(10)) { 0 -> 1; 1, 2, 3 -> 2; else -> 3 }) { append(l()) } }
        val c = prefixe + a.nextInt(10) + suffixe
        return when (a.nextInt(25)) { 0 -> "$c/P"; 1 -> "$c/M"; 2 -> "$c/QRP"; 3 -> "$c/${a.nextInt(10)}"; else -> c }
    }

    private fun <T> Random.de(l: List<T>): T = l[nextInt(l.size)]
    private fun rst(a: Random) = a.de(listOf("599", "5NN", "579", "589", "559", "569", "449", "339", "57N", "58N"))
    private fun nr(a: Random): String = when (a.nextInt(4)) {
        0 -> (1 + a.nextInt(9)).toString()
        1 -> (10 + a.nextInt(90)).toString()
        2 -> (100 + a.nextInt(900)).toString()
        else -> (1 + a.nextInt(300)).toString().padStart(3, '0').replace('0', if (a.nextBoolean()) 'T' else '0')
    }

    /** One stretch of traffic. */
    fun phrase(a: Random): String {
        val c = indicatif(a); val d = indicatif(a)
        val n = a.de(NOMS); val q = a.de(QTHS)
        return when (a.nextInt(44)) {
            0, 1 -> "CQ CQ DE $c $c K"
            2 -> "CQ CQ CQ DE $c $c $c AR"
            3 -> "CQ DX DE $c $c ${a.de(listOf("K", "<KN>", "BK", "PSE K"))}"
            4, 5 -> "CQ TEST $c ${if (a.nextBoolean()) c else "TEST"}"
            6 -> "$c TEST"
            7 -> "TEST $c $c"
            8 -> "TU $c ${a.de(listOf("TEST", "CQ", "QRZ?", "UP", ""))}"
            9, 10 -> "$c 5NN ${a.de(ZONES)}"
            11 -> "${a.de(listOf("R", "TU", "R TU", "QSL", "5NN TU"))} ${rst(a)} ${nr(a)}"
            12 -> "$c ${rst(a)} ${nr(a)}"
            13 -> "${a.de(listOf("5NN", "599"))} ${a.de(ETATS + listOf("KW", "100", "500", "DL", "F", "EA"))} TU"
            14 -> "CQ CWT $c"
            15 -> "$c $n ${nr(a)}"
            16 -> "TU $n ${nr(a)} $c"
            17 -> "CQ ${a.de(listOf("POTA", "SOTA", "WWFF", "IOTA"))} DE $c $c K"
            18 -> "$d DE $c ${a.de(listOf("GM", "GA", "GE"))} ${a.de(listOf("OM", "DR OM", n, "DR $n"))} ES TNX FER CALL"
            19 -> "UR RST ${rst(a)} ${rst(a)} = NAME ${if (a.nextBoolean()) "HR IS " else ""}$n $n = QTH $q $q = HW?"
            20 -> "$d DE $c ${a.de(listOf("KN", "<KN>", "K", "<AR>", "BK", "<SK>"))}"
            21 -> "R R FB $n TNX FER RPT ES QSO"
            22 -> "MY RIG ${a.de(listOf("HR IS ", "", "IS "))}${a.de(RIGS)} PWR ${a.de(listOf("5", "10", "50", "100", "400"))} W"
            23 -> "ANT ${a.de(listOf("IS ", ""))}${a.de(ANTS)} UP ${5 + a.nextInt(20)} M"
            24 -> "WX ${a.de(listOf("HR ", "IS ", ""))}${a.de(WX)} TEMP ${a.nextInt(30)} C"
            25 -> "TNX FER NICE QSO $n ${a.de(listOf("73", "VY 73", "BEST 73"))} ${a.de(listOf("GL", "ES GL", "CUAGN", "CUL", "HPE CUAGN"))} $d DE $c ${a.de(listOf("<SK>", "SK", "TU", "EE"))}"
            26 -> "QRL?"
            27 -> "QRZ? DE $c"
            28 -> "${a.de(listOf("AGN", "AGN?", "?"))} ${a.de(listOf("?", "PSE", "NR?", "CALL?", "UR CALL?", "CL?", "QRZ?"))}"
            29 -> "QSL ${a.de(listOf("VIA BURO", "VIA LOTW", "DIRECT", "OK"))} ${a.de(listOf("PSE", "TNX", ""))}"
            30 -> "$c $c"
            31 -> "$d $c ${rst(a)}"
            32 -> "TU 73 $n ${a.de(listOf("GL", "GD DX", "CUL"))} <SK> EE"
            33 -> "SRI ${a.de(listOf("QRM", "QRN", "QSB", "QRS PSE", "PSE QRS"))} ${a.de(listOf("AGN", "PSE RPT", ""))}"
            34 -> "OP $n $n QTH $q"
            35 -> "$d DE $c R UR ${rst(a)} OP $n"
            36 -> "GM ${a.de(listOf("OM", "DR OM", n))} TNX ${a.de(listOf("FER CALL", "FER RPT", "QSO"))}"
            37 -> "$c DE $d ${rst(a)} ${rst(a)} TU"
            38 -> "${a.de(listOf("NR", "NR?"))} ${nr(a)} ${nr(a)}"
            39, 40, 41 -> List(2 + a.nextInt(5)) { a.de(VOCABULAIRE) }.joinToString(" ")
            42 -> List(2 + a.nextInt(4)) { if (a.nextInt(3) == 0) indicatif(a) else a.de(VOCABULAIRE) }.joinToString(" ")
            else -> "HW CPY? $d DE $c KN"
        }.replace(Regex("\\s+"), " ").trim()
    }

    /** The training texts: [n] stretches of [par] phrases, from a fixed seed. */
    fun textes(n: Int = 3000, par: Int = 3, graine: Long = 7_319): Sequence<String> = sequence {
        val a = Random(graine)
        repeat(n) { yield(List(par) { phrase(a) }.joinToString(" ")) }
    }

    /** The words of the templates and lists (not the calls): a word of traffic, for [DecoupeMots]. */
    val MOTS: Set<String> by lazy {
        val a = Random(11)
        val s = HashSet<String>()
        repeat(4000) { for (w in phrase(a).split(' ')) if (!ValidationIndicatifs.forme(w) && w.isNotEmpty()) s += w }
        s + NOMS + QTHS
    }
    /** The names and places of the templates (free values: one of them may stand in a cut). */
    val NOMS_LIEUX: Set<String> = (NOMS + QTHS).toSet()
}

/**
 * **Word gaps put back**: a word that is no word (« DROMCHRIS », « TU73 »,
 * « 5NN5NN ») cut where the language model ([ModeleLangueCw]) finds the
 * cut far likelier than the whole, into words of traffic, reports,
 * numbers and calls — one piece may be free (a name, a town) beside a word
 * that brings one (NAME, QTH, OP, DR OM, GM…). The silence
 * the fine decoder heard before each letter ([decoupe]'s `ecarts`, in
 * dots) helps: a gap of four dots or more is a word gap read short (the
 * cut earns), a plain letter gap (three dots) makes the cut cost more — an
 * operator may run his words together. A word of a call's shape or a known
 * word is never cut.
 */
object DecoupeMots {
    /** A cut must beat the whole word by this much (ln). */
    const val MARGE = 2.5
    /** A cut's own cost (ln). */
    const val COUT = 1.5

    fun decoupe(mot: String, ecarts: DoubleArray? = null, lm: ModeleLangueCw = ModeleLangueCw.standard()): List<String> {
        val w = mot.trim().uppercase()
        if (w.length < 4 || w.length > 16 || entier(w)) return listOf(w)
        val n = w.length
        // Best cut of w[i..]: (pieces, score). One free piece at most.
        val memo = HashMap<Int, Pair<List<String>, Double>?>()
        fun coupe(i: Int, libre: Int): Pair<List<String>, Double>? {
            if (i == n) return emptyList<String>() to 0.0
            val cle = i * 2 + libre
            if (memo.containsKey(cle)) return memo[cle]
            var best: Pair<List<String>, Double>? = null
            for (j in i + 1..n) {
                if (i == 0 && j == n) continue
                val x = w.substring(i, j)
                val ok = mot(x)
                val l = if (ok) libre else libre - 1
                if (l < 0 || (!ok && (x.length < 3 || x.any(Char::isDigit)))) continue
                // The gap the fine decoder heard before the cut.
                var g = 0.0
                if (j < n) {
                    val e = ecarts?.getOrNull(j) ?: Double.NaN
                    if (!e.isNaN()) g = when { e >= 5.0 -> 3.0; e >= 4.0 -> 1.5; e < 3.5 -> -1.0; else -> 0.0 }
                }
                val reste = coupe(j, l) ?: continue
                if (reste.first.size >= 4) continue
                val s = reste.second + (if (j < n) g - COUT else 0.0) + (if (ok) 0.0 else -2.0)
                if (best == null || s > best.second) best = (listOf(x) + reste.first) to s
            }
            memo[cle] = best
            return best
        }
        val (parts, bonus) = coupe(0, 1) ?: return listOf(w)
        // A free piece (a name, a town) only beside a word that brings one (« DR OM … », « QTH … », « GM … »).
        if (parts.any { !mot(it) } && parts.none { it in PIVOTS }) return listOf(w)
        val sCoupe = lm.score(parts.joinToString(" ") + " ") + bonus
        val sEntier = lm.score("$w ")
        return if (sCoupe > sEntier + MARGE) parts else listOf(w)
    }

    /**
     * A whole text cut so, word by word ([conf]: a confidence digit per character, [ecarts] the silence before each
     * character in dots or NaN): the text and its confidences, a space added where a word was cut.
     */
    fun texte(t: String, conf: String, ecarts: DoubleArray? = null): Pair<String, String> {
        val rt = StringBuilder(t.length + 8); val rc = StringBuilder(t.length + 8)
        var i = 0
        while (i < t.length) {
            if (t[i] == ' ') { rt.append(' '); rc.append(conf.getOrElse(i) { '9' }); i++; continue }
            var j = i
            while (j < t.length && t[j] != ' ') j++
            val w = t.substring(i, j)
            val parts = if (w.length >= 4 && !w.contains('<')) runCatching { decoupe(w, ecarts?.let { e -> DoubleArray(w.length) { e.getOrElse(i + it) { Double.NaN } } }) }.getOrDefault(listOf(w)) else listOf(w)
            var k = i
            for ((n, p) in parts.withIndex()) {
                if (n > 0) { rt.append(' '); rc.append('9') }
                rt.append(p); for (x in p.indices) rc.append(conf.getOrElse(k + x) { '9' })
                k += p.length
            }
            i = j
        }
        return rt.toString() to rc.toString()
    }

    /** The words a free value follows. */
    private val PIVOTS = VocabulaireCw.CHAMPS + setOf("GM", "GE", "GA", "GN", "DR", "OM", "FB", "TNX", "TU", "HR", "UR", "ES", "DE", "YL")

    /** Never cut: a known word, a call's shape, a report or a number. */
    private fun entier(w: String) = mot(w) || ValidationIndicatifs.forme(w)

    /** A piece that stands as a word: of traffic, a report, a number, a call's shape. */
    private fun mot(x: String): Boolean = (x in CorpusCw.MOTS || VocabulaireCw.connu(x)) && (x.length >= 2 || x == "R" || x == "K") ||
        ValidationIndicatifs.rapport(x) || x.all(Char::isDigit) && x.length <= 4 || x.length >= 4 && ValidationIndicatifs.forme(x)
}

/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.phonie

/**
 * Ham radio's words kept out of the translator's hands, and said as hams say them.
 *
 * A general translator turns « QSL » into nonsense, « 73 » into « soixante-treize ans », a callsign into a word, and the
 * pivot through English does it twice. Before the translation ([protege]), each callsign, grid square, report, Q code, « 73 »,
 * « 88 », « CQ » and satellite name becomes a mark the translator leaves alone (« XQ1 », measured on Argos's pairs: kept 11
 * times in 12, better than brackets or symbols); after it ([restaure]) the marks are the words again — a mark the translator
 * lost is put back at the end rather than lost. Then [pourParole] writes them for the voice of the target language: a callsign or
 * a square spelt with the ITU alphabet (its figures read in that language), a code letter by letter, « 5 9 » for a report;
 * « 73 » stays « 73 ». [propre] puts the punctuation and capitals right, [phrases] cuts the text where the voice may breathe.
 */
object GlossaireRadio {

    /** A text ready for the translator: its marks and the words they stand for. */
    data class Protege(val texte: String, val jetons: List<String>)

    /** The mark of the [i]-th word kept (from 1). */
    fun marque(i: Int) = "XQ$i"

    private val MARQUE = Regex("(?i)\\bX\\s?Q\\s?(\\d{1,2})\\b")

    private const val AVANT = "(?<![\\p{L}\\p{Nd}/])"
    private const val APRES = "(?![\\p{L}\\p{Nd}/])"

    /** Words kept whole, whatever the language (upper case as [LangageOm.corrige] writes them). */
    private val FIXES = listOf(
        Regex(AVANT + "(?:Q[A-Z]{2})" + APRES),                       // the Q code (QSL, QTH, QRZ…) — checked against [LangageOm.CODES_Q]
        Regex(AVANT + "(?:73|88|99)" + APRES),
        Regex(AVANT + "CQ(?:\\s?SAT)?" + APRES, RegexOption.IGNORE_CASE),
        Regex(AVANT + "(?:[1-5]\\s?[/\\-]\\s?[1-9]|5[5-9]9?)" + APRES),  // reports: 5/9, 5-9, 59, 599
        Regex(AVANT + "(?:AO|SO|FO|RS|IO|PO|LO|TO|HO|JO|XW|CAS|EO|UO|DO|NO|MO|GO|QO)-?\\d{1,3}" + APRES),
        Regex(AVANT + "[A-R]{2}\\d{2}(?:[A-X]{2})?" + APRES),          // grid squares
        Regex(AVANT + "(?=[A-Z0-9/]*\\d)(?=[A-Z0-9/]*[A-Z])[A-Z0-9]{1,3}\\d[A-Z]{1,4}(?:/[A-Z0-9]{1,4})?" + APRES),  // callsigns as written
    )

    /**
     * [texte] (in [langue]) with ham radio's words replaced by marks: those of [elements] (what [AnalysePhonie] found, spelt
     * words included: « Fox quatre India Oscar Zoulou » is one callsign) and those written as such.
     */
    fun protege(texte: String, langue: String = "", elements: List<AnalysePhonie.Element>? = null): Protege {
        val e = elements ?: runCatching { AnalysePhonie.analyse(texte, langue) }.getOrDefault(emptyList())
        val zones = ArrayList<Triple<Int, Int, String>>()
        e.filter { it.debut in 0..it.fin && it.fin <= texte.length }.forEach { zones += Triple(it.debut, it.fin, it.valeur) }
        for (r in FIXES) for (m in r.findAll(texte)) {
            val v = m.value
            if (v.startsWith("Q") && v.length == 3 && v.uppercase() !in LangageOm.CODES_Q) continue
            if (zones.none { m.range.first < it.second && m.range.last + 1 > it.first }) zones += Triple(m.range.first, m.range.last + 1, v)
        }
        if (zones.isEmpty()) return Protege(texte, emptyList())
        zones.sortBy { it.first }
        val jetons = ArrayList<String>()
        val sb = StringBuilder()
        var p = 0
        for ((a, b, v) in zones) {
            if (a < p) continue
            sb.append(texte, p, a)
            // The same word twice: one mark.
            val k = jetons.indexOf(v).let { if (it >= 0) it else { jetons += v; jetons.size - 1 } }
            sb.append(marque(k + 1))
            p = b
        }
        sb.append(texte.substring(p))
        return Protege(sb.toString(), jetons)
    }

    /** The translation of a [Protege]'s text, its marks made words again; a word whose mark was lost is added at the end. */
    fun restaure(traduit: String, jetons: List<String>): String {
        if (jetons.isEmpty()) return traduit
        val vus = HashSet<Int>()
        var t = MARQUE.replace(traduit) { m ->
            val i = m.groupValues[1].toInt() - 1
            if (i in jetons.indices) { vus += i; jetons[i] } else m.value
        }
        val manquent = jetons.indices.filter { it !in vus }.map { jetons[it] }
        if (manquent.isNotEmpty()) t = t.trimEnd().trimEnd('.') + (if (t.isBlank()) "" else ", ") + manquent.joinToString(", ") + "."
        return t
    }

    /**
     * [texte] in [langue] written for a synthetic voice: callsigns and grid squares spelt the radio way (« Foxtrot 4 India
     * Oscar Zulu »: the ITU alphabet, the figures left to the voice, which reads them in its language), the Q code and « CQ »
     * letter by letter, a report as two figures (« 5 9 »). « 73 » and « 88 » stay as they are: hams say them as numbers.
     */
    fun pourParole(texte: String, langue: String = "fr", elements: List<AnalysePhonie.Element>? = null): String {
        if (texte.isBlank()) return texte
        val e = (elements ?: runCatching { AnalysePhonie.analyse(texte, langue) }.getOrDefault(emptyList()))
            .filter { it.genre != AnalysePhonie.Genre.REPORT && it.debut in 0..it.fin && it.fin <= texte.length }.sortedBy { it.debut }
        val sb = StringBuilder()
        var p = 0
        for (x in e) {
            if (x.debut < p) continue
            sb.append(texte, p, x.debut).append(epelle(x.valeur, langue))
            p = x.fin
        }
        var t = sb.append(texte.substring(p)).toString()
        t = Regex(AVANT + "CQ(\\s?SAT)?" + APRES, RegexOption.IGNORE_CASE).replace(t) { m -> "C Q" + if (m.groupValues[1].isNotEmpty()) " SAT" else "" }
        t = Regex(AVANT + "Q[A-Z]{2}" + APRES).replace(t) { m -> if (m.value in LangageOm.CODES_Q) m.value.toCharArray().joinToString(" ") else m.value }
        t = Regex(AVANT + "([1-5])\\s?[/\\-]\\s?([1-9])" + APRES).replace(t, "$1 $2")
        // « 59 », « 599 » (not any number: « 35 degrés » stays a number).
        t = Regex(AVANT + "(5)([5-9])(9)?" + APRES).replace(t) { m -> m.groupValues.drop(1).filter { it.isNotEmpty() }.joinToString(" ") }
        // Callsigns and squares written but not found by the analysis (no country's prefix): spelt too.
        t = Regex(AVANT + "[A-R]{2}\\d{2}(?:[A-X]{2})?" + APRES).replace(t) { epelle(it.value, langue) }
        t = Regex(AVANT + "(?=[A-Z0-9/]*\\d)(?=[A-Z0-9/]*[A-Z])[A-Z0-9]{1,3}\\d[A-Z]{1,4}(?:/[A-Z0-9]{1,4})?" + APRES).replace(t) { epelle(it.value, langue) }
        return t
    }

    /** A callsign or a square the radio way: the ITU alphabet, figures left as figures (one by one), « / » said. */
    fun epelle(mot: String, langue: String = "fr"): String = mot.uppercase().mapNotNull { c ->
        when {
            c in 'A'..'Z' -> OTAN[c - 'A']
            c in '0'..'9' -> c.toString()
            c == '/' -> BARRE[langue] ?: "stroke"
            else -> null
        }
    }.joinToString(" ")

    private val OTAN = listOf("Alfa", "Bravo", "Charlie", "Delta", "Echo", "Foxtrot", "Golf", "Hotel", "India", "Juliett", "Kilo", "Lima", "Mike",
        "November", "Oscar", "Papa", "Quebec", "Romeo", "Sierra", "Tango", "Uniform", "Victor", "Whiskey", "X-ray", "Yankee", "Zulu")
    private val BARRE = mapOf("fr" to "barre", "en" to "stroke", "de" to "Strich", "es" to "barra", "it" to "barra", "nl" to "streep", "pl" to "łamane", "pt" to "barra")

    // ------------------------------------------------------------------ punctuation, capitals, phrases

    /**
     * [texte] tidied for the voice and the eye: spaces around punctuation, no doubled marks, « ... » made « … », a capital at
     * each sentence's start, a full stop at the end when nothing ends it. Words are left alone (the case of callsigns too).
     */
    fun propre(texte: String): String {
        var t = texte.replace(Regex("\\s+"), " ").trim()
        if (t.isEmpty()) return t
        t = t.replace("...", "…").replace(Regex("…+"), "…")
        t = t.replace(Regex("\\s+([,.;:!?…])"), "$1")
        t = t.replace(Regex("([,;:])(?=[^\\s\\d])"), "$1 ")
        t = t.replace(Regex("([.!?])(?=\\p{L})"), "$1 ")
        t = t.replace(Regex(",{2,}"), ",").replace(Regex("\\.{2,}"), ".").replace(Regex("([!?]){2,}"), "$1")
        t = t.replace(Regex("[,;:]\\s*([.!?…])"), "$1")
        t = t.trimStart(',', ';', ':', '.', ' ', '-')
        if (t.isEmpty()) return t
        // Capitals: the first letter, and after a sentence's end.
        t = Regex("(^|[.!?…]\\s+)(\\p{Ll})").replace(t) { it.groupValues[1] + it.groupValues[2].uppercase() }
        if (t.last() !in ".!?…") t = t.trimEnd(',', ';', ':', ' ') + "."
        return t
    }

    /** [texte] cut into sentences (where the voice breathes), each with its end mark; a long sentence cut at its commas. */
    fun phrases(texte: String, maxCar: Int = 160): List<String> {
        val l = Regex("(?<=[.!?…])\\s+").split(texte.trim()).map { it.trim() }.filter { it.isNotEmpty() }
        return l.flatMap { p ->
            if (p.length <= maxCar) return@flatMap listOf(p)
            val sortie = ArrayList<String>()
            val sb = StringBuilder()
            for (m in p.split(Regex("(?<=,)\\s+"))) {
                if (sb.isNotEmpty() && sb.length + m.length > maxCar) { sortie += sb.toString().trim(); sb.clear() }
                sb.append(m).append(' ')
            }
            if (sb.isNotBlank()) sortie += sb.toString().trim()
            sortie
        }
    }
}

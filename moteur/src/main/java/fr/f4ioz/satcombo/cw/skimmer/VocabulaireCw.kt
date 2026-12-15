/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.cw.skimmer

import kotlin.math.min

/**
 * The words of CW traffic — a small language model for the skimmer: the
 * abbreviations and Q codes operators really send, with what they mean
 * (French and English, for the page's hover help), and the tools to mend
 * a word read wrong from its context:
 *
 * - **Morse distance** ([distanceMorse]): two words are close when their
 *   dots and dashes are (« TNK » and « TNX » differ by one dot; « 5NM »
 *   and « 5NN » by one element) — the mistakes a decoder really makes,
 *   unlike a spelling distance;
 * - **mending** ([corrige]): a word that is no word, read with an unsure
 *   letter, becomes the known word (or the call already sure in the
 *   conversation) one element away; run-together words are split
 *   (« TU73 », « UR5NN »). Free text (a name, a QTH, a rig) is never
 *   mended into a word.
 */
object VocabulaireCw {
    /** The words, and what each means: (French, English). */
    val SENS: Map<String, Pair<String, String>> = linkedMapOf(
        "CQ" to ("appel général : qui veut me contacter ?" to "general call: anyone to contact me?"),
        "DE" to ("« de la part de » : l'indicatif qui suit est celui qui émet" to "\"from\": the call after it is the one sending"),
        "K" to ("à vous (n'importe qui peut répondre)" to "over (anyone may answer)"),
        "KN" to ("à vous seul : seul le correspondant doit répondre" to "over, only you: only the station worked should answer"),
        "<KN>" to ("à vous seul : seul le correspondant doit répondre" to "over, only you: only the station worked should answer"),
        "BK" to ("break : à vous, rapidement" to "break: over to you, quickly"),
        "AR" to ("fin du message" to "end of message"), "<AR>" to ("fin du message" to "end of message"),
        "SK" to ("fin du contact" to "end of contact"), "<SK>" to ("fin du contact" to "end of contact"),
        "BT" to ("séparation (=)" to "separator (=)"), "=" to ("séparation" to "separator"),
        "R" to ("reçu, bien copié" to "received, copied"), "RR" to ("bien reçu" to "received"),
        "TEST" to ("concours" to "contest"), "DX" to ("station lointaine" to "distant station"),
        "GM" to ("bonjour (le matin)" to "good morning"), "GA" to ("bon après-midi" to "good afternoon"),
        "GE" to ("bonsoir" to "good evening"), "GN" to ("bonne nuit" to "good night"),
        "FB" to ("très bien, excellent (fine business)" to "fine business: excellent"),
        "OM" to ("l'opérateur (old man)" to "old man: the operator"), "YL" to ("une opératrice" to "a lady operator"),
        "XYL" to ("l'épouse" to "the wife"), "OP" to ("l'opérateur : son prénom suit" to "operator: the name follows"),
        "UR" to ("votre, vous êtes" to "your, you are"), "U" to ("vous" to "you"),
        "RST" to ("le report : lisibilité (1–5), force (1–9), tonalité (1–9)" to "the report: readability (1–5), strength (1–9), tone (1–9)"),
        "5NN" to ("599 en abrégé (N = 9)" to "599 shortened (N = 9)"),
        "QTH" to ("le lieu de la station : la ville suit" to "the station's location: the town follows"),
        "NAME" to ("le prénom suit" to "the name follows"), "HR" to ("ici" to "here"), "ES" to ("et" to "and"),
        "TNX" to ("merci" to "thanks"), "TKS" to ("merci" to "thanks"), "TU" to ("merci (thank you)" to "thank you"),
        "CUL" to ("à plus tard (see you later)" to "see you later"), "CUAGN" to ("au revoir, à une autre fois" to "see you again"),
        "73" to ("amitiés, salutations" to "best regards"), "88" to ("grosses bises" to "love and kisses"),
        "PSE" to ("s'il vous plaît" to "please"), "AGN" to ("encore, répétez" to "again, repeat"),
        "AGN?" to ("pouvez-vous répéter ?" to "please repeat?"), "?" to ("répétez ? (question)" to "repeat? (question)"),
        "QRZ" to ("qui m'appelle ?" to "who is calling me?"), "QRZ?" to ("qui m'appelle ?" to "who is calling me?"),
        "QRL" to ("la fréquence est occupée" to "the frequency is in use"),
        "QRL?" to ("la fréquence est-elle occupée ?" to "is this frequency in use?"),
        "HW" to ("comment me copiez-vous ?" to "how do you copy?"), "HW?" to ("comment me copiez-vous ?" to "how do you copy?"),
        "WX" to ("la météo suit" to "the weather follows"), "RIG" to ("le poste suit" to "the rig follows"),
        "PWR" to ("la puissance suit" to "the power follows"), "ANT" to ("l'antenne suit" to "the antenna follows"),
        "AGE" to ("l'âge suit" to "the age follows"), "LOC" to ("le locator suit" to "the locator follows"),
        "QRA" to ("le locator (ou le nom de la station)" to "the locator (or the station's name)"),
        "QSB" to ("fading : le signal varie" to "fading: the signal varies"), "QRM" to ("brouillage par d'autres stations" to "interference from other stations"),
        "QRN" to ("parasites atmosphériques" to "static noise"), "QRS" to ("ralentissez" to "send slower"), "QRQ" to ("accélérez" to "send faster"),
        "QSY" to ("changez de fréquence" to "change frequency"), "QSL" to ("accusé de réception, carte QSL" to "acknowledged, QSL card"),
        "QSO" to ("le contact" to "the contact"), "QRP" to ("petite puissance (5 W ou moins)" to "low power (5 W or less)"),
        "QRO" to ("forte puissance" to "high power"), "QRT" to ("je cesse d'émettre" to "closing the station"),
        "QRX" to ("attendez" to "wait"), "QRV" to ("je suis prêt" to "I am ready"), "QSK" to ("j'écoute entre les signes" to "full break-in"),
        "QSX" to ("j'écoute sur… (la fréquence suit)" to "I listen on… (the frequency follows)"),
        "UP" to ("j'écoute plus haut (de 1 kHz, ou du nombre qui suit)" to "listening higher (1 kHz, or the number that follows)"),
        "DWN" to ("j'écoute plus bas" to "listening lower"), "LSN" to ("j'écoute" to "listening"),
        "FER" to ("pour" to "for"), "CALL" to ("l'appel, l'indicatif" to "the call"), "RPT" to ("report, ou répétez" to "report, or repeat"),
        "GL" to ("bonne chance" to "good luck"), "GB" to ("au revoir (good bye)" to "good bye"), "VY" to ("très" to "very"),
        "NR" to ("numéro, ou près de" to "number, or near"), "SRI" to ("désolé" to "sorry"), "WID" to ("avec" to "with"),
        "ABT" to ("environ" to "about"), "HPE" to ("j'espère" to "I hope"), "NW" to ("maintenant" to "now"),
        "OK" to ("d'accord" to "okay"), "SOLID" to ("copie parfaite" to "solid copy"), "CPY" to ("copie, je copie" to "copy"),
        "HI" to ("rire" to "laughter"), "DR" to ("cher" to "dear"), "GUD" to ("bon" to "good"), "MNI" to ("beaucoup" to "many"),
        "CFM" to ("je confirme" to "I confirm"), "WKD" to ("contacté" to "worked"), "INFO" to ("les informations" to "the information"),
        "TEMP" to ("la température suit" to "the temperature follows"), "EE" to ("dit dit : le salut final" to "dit dit: the final goodbye"),
        "VVV" to ("essai, balise" to "test, beacon"), "BCN" to ("balise" to "beacon"), "IS" to ("est" to "is"),
        "ALL" to ("tout" to "all"), "BURO" to ("par le bureau QSL" to "via the QSL bureau"), "PSE K" to ("à vous, s'il vous plaît" to "over to you please"),
    )

    /** Words that may be sent but mean nothing alone (kept from being mended). */
    private val AUTRES = setOf("THE", "AND", "MY", "IN", "ON", "NIL", "YES", "NO", "FOR", "QSP", "WARM", "SUNNY", "RAIN", "CLOUDY", "COLD", "SNOW", "FINE",
        "DIPOLE", "YAGI", "VERT", "GP", "LW", "EFHW", "BEAM", "LOOP", "W", "C", "WPM", "HERE", "MY", "NICE", "FIRST", "TIME", "JUST", "BTU", "AS", "TO", "OF",
        "AT", "UP", "TEST", "ZONE")

    /** A word of the language (an abbreviation, a Q code, a usual word). */
    fun connu(m: String): Boolean = m in SENS || m in AUTRES

    /** A word that starts something else (a keyword, a Q code): a free value (a name, a town, the weather) stops before it. */
    fun motCle(m: String): Boolean = m in SENS && m !in setOf("NR", "W", "C", "OK", "HI", "SOLID")

    /** The keywords whose next word is free text (a name, a town, a rig…), never mended. */
    val CHAMPS = setOf("NAME", "OP", "QTH", "RIG", "ANT", "WX", "AGE", "PWR", "LOC", "QRA", "TEMP", "NR")

    private val MORSE: Map<Char, String> = Morse.TABLE

    /** A word as dots and dashes, its letters apart (« TU » → "-|..-"); null when a letter is not Morse. */
    fun morse(m: String): String? {
        val b = StringBuilder()
        for ((i, c) in m.withIndex()) {
            if (c == '<' || c == '>') continue
            val code = MORSE[c] ?: return null
            if (i > 0 && b.isNotEmpty()) b.append('|')
            b.append(code)
        }
        return b.toString()
    }

    /** The edit distance between two words' dots and dashes (letters apart counted too): the mistakes a decoder makes. */
    fun distanceMorse(a: String, b: String, max: Int = 3): Int {
        val x = morse(a) ?: return max + 1
        val y = morse(b) ?: return max + 1
        if (kotlin.math.abs(x.length - y.length) > max) return max + 1
        val d = IntArray(y.length + 1) { it }
        for (i in 1..x.length) {
            var p = d[0]; d[0] = i
            var mini = d[0]
            for (j in 1..y.length) {
                val t = d[j]
                d[j] = min(min(d[j] + 1, d[j - 1] + 1), p + if (x[i - 1] == y[j - 1]) 0 else 1)
                p = t; mini = min(mini, d[j])
            }
            if (mini > max) return max + 1
        }
        return d[y.length]
    }

    private val MOTS_MORSE: List<String> = (SENS.keys + AUTRES).filter { it.length >= 2 && morse(it) != null && !it.contains(' ') }

    /** A report (599, 5NN, 579…). */
    fun rapport(m: String): Boolean = ValidationIndicatifs.rapport(m)

    /** A number as sent in contests, cut figures read (T = 0, O = 0, N = 9, A = 1): "TT5" → "005"; null when it is none. */
    fun numero(m: String): String? {
        if (m.isEmpty() || m.length > 5) return null
        if (!m.any { it.isDigit() } && !(m.length >= 2 && m.all { it == 'T' || it == 'N' || it == 'O' })) return null
        val s = m.map { when (it) { 'T', 'O' -> '0'; 'N' -> '9'; 'A' -> '1'; else -> it } }.joinToString("")
        return s.takeIf { it.all(Char::isDigit) }
    }

    /** One word as read: its text, its letters' confidence (0–9), and what it was read as before being mended ("" if not). */
    data class Mot(val texte: String, val conf: String, val lu: String = "", val main: Boolean = false) {
        val sur: Boolean get() = conf.all { it >= '7' }
    }

    /**
     * The words of an over mended from their context: [appels] the calls already sure around (the conversation's,
     * the band's), [estAppel] whether a word has a callsign's shape and a known prefix. A word after a free-text
     * keyword (NAME, QTH, RIG…) is left as read.
     */
    fun corrige(mots: List<Mot>, appels: Collection<String>, estAppel: (String) -> Boolean): List<Mot> {
        val r = ArrayList<Mot>(mots.size + 2)
        for ((i, m) in mots.withIndex()) {
            val w = m.texte
            val libre = (1..2).any { k -> mots.getOrNull(i - k)?.texte?.let { it in CHAMPS } == true } && w !in appels && !connu(w)
            // A free value run into the keyword after it (« MUNICHHW? »): the value, then the keyword.
            val colle = if (libre) segmente(w, appels, estAppel)?.takeIf { it.size == 2 && !connu(it[0]) && motCle(it[1]) && it[1].length >= 2 } else null
            when {
                w.isEmpty() -> {}
                colle != null -> { r += Mot(colle[0], m.conf.take(colle[0].length), w); r += Mot(colle[1], m.conf.drop(colle[0].length), w) }
                libre || connu(w) || w in appels || rapport(w) || numero(w) != null && w.any(Char::isDigit) -> r += m
                else -> r += mende(m, appels, estAppel)
            }
        }
        return r
    }

    private fun mende(m: Mot, appels: Collection<String>, estAppel: (String) -> Boolean): List<Mot> {
        val w = m.texte
        val doute = !m.sur
        // A call of the conversation one or two elements away (same length): « QB9ZK » for QB9ZZ when its letter was unsure.
        val proche = appels.filter { it.length == w.length && it != w }.map { it to distanceMorse(w, it, 2) }.minByOrNull { it.second }
        if (proche != null && (proche.second <= 1 && (doute || !estAppel(w)) || proche.second == 2 && doute && !estAppel(w))) return listOf(Mot(proche.first, m.conf, w))
        // A call sent twice, its first copy cut (« 2JKQH2JK » for QH2JK QH2JK), or run into its own beginning.
        for (k in 2 until w.length - 3) {
            val x = w.substring(0, k); val y = w.substring(k)
            if (estAppel(y) && y.length > x.length && y.endsWith(x)) return listOf(Mot(y, "0".repeat(y.length - x.length) + m.conf.take(k), w), Mot(y, m.conf.drop(k), w))
            val x2 = w.substring(0, w.length - k); val y2 = w.substring(w.length - k)
            if (estAppel(x2) && x2.length > y2.length && x2.startsWith(y2)) return listOf(Mot(x2, m.conf.take(w.length - k), w), Mot(x2, m.conf.drop(w.length - k) + "0".repeat(x2.length - y2.length), w))
        }
        // A call whose first letters were lost (the over began before the decoder caught it, or read as « * »): « 5SIM »,
        // « *SIM » for F5SIM.
        val fin = w.trimStart('*')
        if (fin.length >= 3 && (fin.any(Char::isDigit) || fin.length < w.length) && !estAppel(w))
            appels.filter { it.length > fin.length && it.endsWith(fin) }.singleOrNull()?.let { return listOf(Mot(it, "0".repeat(it.length - fin.length) + m.conf.takeLast(fin.length), w)) }
        // Words run together (a word gap read too short): « TU73 », « UR5NN », « QE5ABDE », « RFBJANRIG ». A word and a
        // report split even when the whole has a call's shape (« UR5NN »): a report is far likelier there than a call
        // nobody else sent.
        segmente(w, appels, estAppel)?.let { parts ->
            var i = 0
            return parts.map { p -> Mot(p, m.conf.substring(i, i + p.length), w).also { i += p.length } }
        }
        if (estAppel(w)) return listOf(m)
        // A word of the language one element away (a letter unsure, or a word of three letters or more).
        if (w.length >= 2 && (doute || w.length >= 3)) {
            val best = MOTS_MORSE.filter { kotlin.math.abs(it.length - w.length) <= 1 }.map { it to distanceMorse(w, it, 1) }.filter { it.second <= 1 }
                .minByOrNull { it.second }
            if (best != null) return listOf(Mot(best.first, m.conf, w))
        }
        // A report read with one element off (« 5NM », « 59N »).
        if (w.length == 3 && w[0] == '5') for (c in listOf("5NN", "599")) if (distanceMorse(w, c, 1) <= 1) return listOf(Mot(c, m.conf, w))
        return listOf(m)
    }

    private val SALUTS = setOf("GM", "GE", "GA", "GN", "FB", "DR", "OM", "NAME", "OP", "QTH", "RIG", "ANT", "WX", "TNX", "TU", "HR")

    /**
     * [w] cut into words of the language, calls and numbers (at most five pieces, the fewest), or null. One piece may be
     * unknown (a name, a town) when the word is long and the known pieces carry a keyword (« RFBJANRIG » → R FB JAN RIG,
     * « QTHGDANSK » → QTH GDANSK, « GMOLI » → GM OLI); a short word with an unknown piece stays whole (« TOMAS »).
     */
    fun segmente(w: String, appels: Collection<String>, estAppel: (String) -> Boolean): List<String>? {
        if (w.length < 3 || w.length > 24) return null
        fun connue(x: String) = connu(x) && (x.length >= 2 || x == "R" || x == "K") || rapport(x) || x in appels ||
            x.length >= 4 && estAppel(x) || x.all(Char::isDigit) && x.length <= 3
        val callEntier = estAppel(w)
        // Best cut of w[i..] with at most [libre] unknown pieces: (pieces, unknown pieces, cost). Each piece costs 1; an
        // unknown one 3 more and a point a letter, so known words win wherever they fit. A word of one or two letters
        // never just follows an unknown piece: a name or a town often ends like one (« GDANSK » is not « GDAN SK »).
        val memo = HashMap<Int, Triple<List<String>, Int, Double>?>()
        fun coupe(i: Int, libre: Int, apres: Boolean): Triple<List<String>, Int, Double>? {
            if (i == w.length) return Triple(emptyList(), 0, 0.0)
            val cle = i * 4 + libre * 2 + if (apres) 1 else 0
            if (memo.containsKey(cle)) return memo[cle]
            var best: Triple<List<String>, Int, Double>? = null
            for (j in i + 1..w.length) {
                // At least two pieces: the whole word is not a cut of itself.
                if (i == 0 && j == w.length) continue
                val x = w.substring(i, j)
                val inconnu = !connue(x)
                if (inconnu && (libre == 0 || x.length < 2 || x.any(Char::isDigit) && !estAppel(x))) continue
                if (!inconnu && apres && x.length <= 2) continue
                val reste = coupe(j, if (inconnu) libre - 1 else libre, inconnu) ?: continue
                if (reste.first.size >= 5) continue
                val cout = reste.third + 1 + if (inconnu) 3.0 + x.length else 0.0
                if (best == null || cout < best.third) best = Triple(listOf(x) + reste.first, reste.second + if (inconnu) 1 else 0, cout)
            }
            memo[cle] = best
            return best
        }
        val (parts, inconnus) = coupe(0, 1, false)?.let { it.first to it.second } ?: return null
        if (parts.size < 2) return null
        // A word with a call's shape is cut only for a report or a call already heard (« QH2JK » stays whole; « QE5ABDE »
        // is cut once QE5AB is known).
        if (inconnus == 0) return if (!callEntier || parts.any { rapport(it) || it in appels }) parts else null
        // One unknown piece: a long word, a keyword in the known pieces, enough of it known.
        val connues = parts.filter { connue(it) }
        if (callEntier || w.length < 5 || connues.none { it in SALUTS || it in CHAMPS || it.length >= 3 && it in SENS }) return null
        if (w.length < 6 && parts.size != 2) return null
        return parts.takeIf { connues.sumOf { it.length } * 10 >= w.length * 3 }
    }

    /** The words of [texte] with their confidence ([conf]: one digit per character, spaces included). */
    fun mots(texte: String, conf: String): List<Mot> {
        val r = ArrayList<Mot>()
        var i = 0
        while (i < texte.length) {
            if (texte[i] == ' ') { i++; continue }
            var j = i
            while (j < texte.length && texte[j] != ' ') j++
            r += Mot(texte.substring(i, j), conf.substring(min(i, conf.length), min(j, conf.length)).padEnd(j - i, '9'))
            i = j
        }
        return r
    }
}

/** What an over does: calls, answers, gives a report, a name, ends… */
enum class ActeCw { CQ, TEST, QRZ, QRL, APPEL, RAPPORT, NUMERO, NOM, QTH, RIG, PWR, ANT, WX, AGE, LOC, FIN, MERCI, RECU, PASSE, AGN, UP, BALISE }

/**
 * One over understood: who sends it ([de]), to whom ([a]), what it does
 * ([actes]) and what it gives ([champs]: rst, nr, nom, qth, rig, pwr, ant,
 * wx, age, loc, up), each value with how many times it was repeated
 * ([fois]: a word sent twice is confirmed).
 */
class AnalyseTourCw(val de: String, val a: String, val actes: Set<ActeCw>, val champs: Map<String, String>, val fois: Map<String, Int>, val appels: List<String>) {
    companion object {
        private val PASSE = setOf("K", "KN", "<KN>", "BK", "<BK>", "AR", "<AR>", "PSE K")
        private val FIN = setOf("73", "SK", "<SK>", "GB", "CUL", "CUAGN", "EE", "88", "QRT")
        private val MERCI = setOf("TU", "TNX", "TKS")
        private val VIDES = setOf("IS", "HR", "HERE", "=", "BT", "<BT>", "MY", "ES", ":")
        private val LOCATOR = Regex("^[A-R]{2}[0-9]{2}([A-X]{2})?$")
        /** A report as people send it in a QSO (tone 9): after another report, it is the report again, not a number. */
        private val RST_USUEL = Regex("^[3-5][1-9][9N]$")

        /**
         * [mots] the over's words (already mended); [estAppel] whether a word is a callsign. Grammar of real
         * traffic: « A DE B » (B sends to A), « CQ … DE B » / « CQ TEST B », a bare call (an answer to a CQ),
         * « A 5NN 14 » (a run station giving A his report), « TU B TEST » / « B UP 2 » (the run station signs).
         */
        fun analyse(mots: List<String>, estAppel: (String) -> Boolean): AnalyseTourCw {
            val actes = java.util.EnumSet.noneOf(ActeCw::class.java)
            val champs = LinkedHashMap<String, String>()
            val fois = HashMap<String, Int>()
            val appels = mots.filter(estAppel)
            fun champ(k: String, v: String, n: Int = 1) {
                if (v.isEmpty()) return
                val avant = champs[k]
                if (avant == null) { champs[k] = v; fois[k] = n }
                else if (avant == v || k != "rst" && k != "nr" && VocabulaireCw.distanceMorse(avant, v, 1) <= 1) fois[k] = (fois[k] ?: 1) + n
            }
            fun pareil(a: String, b: String) = a == b || a.length >= 3 && VocabulaireCw.distanceMorse(a, b, 1) <= 1
            /**
             * The free words after the keyword at [i] (skipping « IS », « HR »…), at most [n], up to a keyword; and how
             * many times they were sent (a value sent twice — « LYON LYON » — is one value, confirmed).
             */
            fun valeur(i: Int, n: Int, garde: (String) -> Boolean = { true }): Pair<List<String>, Int> {
                var j = i + 1
                while (j < mots.size && mots[j] in VIDES) j++
                val r = ArrayList<String>()
                while (j < mots.size && r.size < n) {
                    val w = mots[j]
                    if (VocabulaireCw.motCle(w) || estAppel(w) || VocabulaireCw.rapport(w) || !garde(w)) break
                    if (r.isNotEmpty() && (pareil(w, r.first()) || w.length > r.first().length && w.startsWith(r.first()))) break
                    r += w; j++
                }
                val deux = r.isNotEmpty() && r.indices.all { k -> mots.getOrNull(j + k)?.let { pareil(it, r[k]) } == true }
                return r to if (deux) 2 else 1
            }
            for ((i, w) in mots.withIndex()) {
                when (w) {
                    "CQ" -> actes += ActeCw.CQ
                    "TEST" -> actes += ActeCw.TEST
                    "QRZ", "QRZ?" -> actes += ActeCw.QRZ
                    "QRL", "QRL?" -> actes += ActeCw.QRL
                    "AGN", "AGN?", "?", "RPT?" -> actes += ActeCw.AGN
                    "VVV", "BCN" -> actes += ActeCw.BALISE
                    "R", "RR" -> if (i == 0 || i > 0 && estAppel(mots[i - 1]) || mots.getOrNull(i - 1) == "DE" || i <= 3) actes += ActeCw.RECU
                    "UP", "QSX" -> {
                        actes += ActeCw.UP
                        // « UP 2 »: how far up (kHz); a bare « UP » says only that it still listens up.
                        val n = mots.getOrNull(i + 1)?.takeIf { it.all(Char::isDigit) && it.length <= 2 }
                        if (w == "UP" && n != null) champ("up", n) else if (w == "QSX") champ("qsx", mots.getOrNull(i + 1).orEmpty())
                    }
                    "NAME", "OP" -> valeur(i, 1) { it.all(Char::isLetter) }.let { (v, n) -> v.firstOrNull()?.let { actes += ActeCw.NOM; champ("nom", it, n) } }
                    "QTH" -> valeur(i, 2).let { (v, n) -> if (v.isNotEmpty()) { actes += ActeCw.QTH; champ("qth", v.joinToString(" "), n) } }
                    "RIG" -> valeur(i, 2).let { (v, n) -> if (v.isNotEmpty()) { actes += ActeCw.RIG; champ("rig", v.joinToString(" "), n) } }
                    "ANT" -> valeur(i, 3).let { (v, n) -> if (v.isNotEmpty()) { actes += ActeCw.ANT; champ("ant", v.joinToString(" "), n) } }
                    "WX" -> valeur(i, 3).let { (v, n) -> if (v.isNotEmpty()) { actes += ActeCw.WX; champ("wx", v.joinToString(" "), n) } }
                    "PWR" -> valeur(i, 2) { it.any(Char::isDigit) || it == "W" || it == "QRP" }.let { (v, n) -> if (v.isNotEmpty()) { actes += ActeCw.PWR; champ("pwr", v.joinToString(" ").replace(" W", "W"), n) } }
                    "AGE" -> valeur(i, 1) { it.all(Char::isDigit) }.let { (v, n) -> v.firstOrNull()?.let { actes += ActeCw.AGE; champ("age", it, n) } }
                    "LOC", "QRA", "GRID" -> mots.getOrNull(i + 1)?.takeIf { LOCATOR.matches(it) }?.let { actes += ActeCw.LOC; champ("loc", it) }
                }
                if (w in PASSE) actes += ActeCw.PASSE
                if (w in FIN || w == "E" && mots.getOrNull(i + 1) == "E" && i + 2 >= mots.size) actes += ActeCw.FIN
                if (w in MERCI) actes += ActeCw.MERCI
                if (VocabulaireCw.rapport(w)) {
                    actes += ActeCw.RAPPORT
                    val rst = w.take(3).replace('N', '9')
                    champ("rst", rst)
                    // A contest exchange: the number after the report (« 5NN 14 », « 599 TT8 »), or run into it (« 5NN14 »).
                    // (Not the report sent twice: « 579 579 ».)
                    val nr = if (w.length > 3) VocabulaireCw.numero(w.drop(3))
                        else mots.getOrNull(i + 1)?.takeIf { it != w && !(RST_USUEL.matches(it) && !w.contains('N')) }?.let { VocabulaireCw.numero(it) }
                    if (nr != null) { actes += ActeCw.NUMERO; champ("nr", nr) }
                }
            }
            // Who sends, to whom.
            var de = ""; var a = ""
            val iDe = mots.indexOf("DE")
            if (iDe >= 0) {
                de = (iDe + 1..minOf(iDe + 2, mots.size - 1)).map { mots[it] }.firstOrNull(estAppel).orEmpty()
                a = (maxOf(0, iDe - 2) until iDe).map { mots[it] }.lastOrNull { estAppel(it) && it != de }.orEmpty()
            }
            if (de.isEmpty() && (ActeCw.CQ in actes || ActeCw.TEST in actes || ActeCw.QRZ in actes)) {
                val i = maxOf(mots.indexOf("CQ"), mots.indexOf("TEST"), mots.indexOf("QRZ"), mots.indexOf("QRZ?"))
                de = mots.drop(i + 1).firstOrNull(estAppel) ?: mots.firstOrNull(estAppel).orEmpty()
            }
            if (de.isEmpty() && a.isEmpty() && appels.isNotEmpty()) {
                val c = appels.first()
                val i = mots.indexOf(c)
                val suite = mots.drop(i + 1).filter { it != c }
                when {
                    // « QA2BC 5NN 14 », « QA2BC R 599 »: a report given to that call.
                    suite.take(2).any { VocabulaireCw.rapport(it) } -> a = c
                    // « TU QD1XY TEST », « QH2JK UP 2 », « QX7SIM QRZ? »: the run station signs.
                    mots.getOrNull(i - 1) in MERCI || suite.firstOrNull() in setOf("UP", "TEST", "QRZ?", "QRZ", "QSX") -> de = c
                    // A bare call, maybe twice, maybe with « K »: an answer to a CQ.
                    suite.all { it in PASSE || it == "?" || it == c } -> { de = c; actes += ActeCw.APPEL }
                    // A partial call sent back with a question mark is somebody asking again: to that call.
                    else -> de = c
                }
            }
            if (a.isNotEmpty()) actes += ActeCw.APPEL
            if (ActeCw.APPEL in actes && a.isEmpty() && (ActeCw.CQ in actes)) actes -= ActeCw.APPEL
            return AnalyseTourCw(de, a, actes, champs, fois, appels)
        }
    }
}

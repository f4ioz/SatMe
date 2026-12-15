/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.phonie

import fr.f4ioz.satcombo.domain.Dxcc
import org.json.JSONObject
import java.text.Normalizer
import kotlin.math.abs

/**
 * The callsigns of « Phonie → texte », read exactly and said how sure (first written as TellusMe's layer over this engine,
 * 24/11/2026; now the engine's own, for SatMe-PC and TellusMe alike):
 *
 * - [prepare], on the recogniser's text **before** the spelling runs are read ([LangageOm.corrige] calls it): what a speech
 *   engine typically gets wrong inside a spelling — « Golf for Alpha » for four, « ate » for eight, « Zed », « Zède », « Zeta »,
 *   a « euh » in the middle — only between words of a spelling, so a sentence is left alone;
 * - [juge], on each callsign found: **how sure** — said again in the over or the ones around it, known to the station on that
 *   frequency, in the logbook or a callsign base: sure; a real shape and a country, said once: likely but **not confirmed**
 *   (shown with a « ? »); taken back by the speaker (« euh non »), an odd shape, or one letter off a reading better
 *   supported: doubtful, with that other reading **proposed beside it** — the heard one is never replaced, nothing is invented;
 * - [dits]: what was actually said for each callsign (« Foxtrot quatre India Oscar Zoulou »), to show beside its written form;
 * - [lectures]: the three together, one [Lecture] an element — what a page or a subtitle shows.
 *
 * Pure functions, portable Kotlin: text in, text out. Nothing heard is ever an order.
 */
object IndicatifsPhonie {

    enum class Certitude(val cle: String) { SUR("sur"), PROBABLE("probable"), INCERTAIN("incertain") }

    /**
     * What the station already knows, to confirm a reading (never to replace one): the callsigns on the frequency listened to
     * ([frequence]: the station's own, spots near it — their base), the logbook's ([carnet], their base), a callsign base ([scp]).
     */
    class Savoir(val frequence: Set<String> = emptySet(), val carnet: Set<String> = emptySet(), val scp: (String) -> Boolean = { false })

    /** A callsign's judgement: how sure, another reading proposed (null: none), why (`repete`, `frequence`, `carnet`, `scp`, `repris`, `forme`, `vote`). */
    class Jugement(val certitude: Certitude, val propose: String?, val raisons: List<String>)

    /** One thing found in an over, as it is shown: the element, how sure a callsign is (null: no callsign), what was said for it. */
    class Lecture(val element: AnalysePhonie.Element, val jugement: Jugement?, val dit: String?) {
        /** The element's JSON with, for a callsign, `c` (`sur`, `probable`, `incertain`), `p` (another reading proposed) and `dit`. */
        fun json(): JSONObject = element.json().also { j ->
            jugement?.let { g -> j.put("c", g.certitude.cle); g.propose?.let { j.put("p", it) }
                // `r`: what calls for a look (the language does not match the country, the prefix was added, a figure is doubtful…).
                g.raisons.filter { it in IndicatifsLangue.A_VERIFIER }.distinct().takeIf { it.isNotEmpty() }?.let { r -> j.put("r", org.json.JSONArray(r)) } }
            dit?.let { j.put("dit", it) }
        }
    }

    // ------------------------------------------------------------------ before the runs are read: the recogniser's usual mistakes

    private fun norme(s: String): String = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")

    /** The spelling alphabet's words (ITU, and how they are heard), enough to know a spelling is going on. */
    private val ALPHABET = ("alfa alpha bravo charlie charly delta echo eco foxtrot fox golf hotel india juliett juliet juliette julieta kilo lima mike november " +
        "novembre noviembre oscar papa quebec romeo sierra tango uniform uniforme victor whiskey whisky xray yankee zulu zoulou " +
        "italie italia italy santiago kappa").split(' ').toSet()
    private val CHIFFRES = ("zero one two three four five six seven eight nine niner un deux trois quatre cinq sept huit neuf null eins zwei zwo drei vier funf " +
        "sechs sieben acht neun cero uno dos tres cuatro cinco seis siete ocho nueve due tre quattro cinque sei sette otto nove").split(' ').toSet()

    /** A word of a spelling: of the alphabet, a figure said or written, or a lone capital (« F 4 I O Z »; « à », « y », « e » are words). */
    private fun epele(n: String?, brut: String?): Boolean = n != null && brut != null &&
        (n in ALPHABET || n in CHIFFRES || (n.length <= 2 && n.all { it.isDigit() }) || (brut.length == 1 && brut[0] in 'A'..'Z'))
    private fun suite(n: String?): Boolean = n != null && (n in ALPHABET || n in CHIFFRES || (n.length <= 2 && n.all { it.isDigit() }))

    /** English figures written as the words they sound like. */
    private val HOMOPHONES = mapOf("for" to "four", "fore" to "four", "to" to "two", "too" to "two", "ate" to "eight", "won" to "one", "free" to "three")
    private val Z = setOf("zed", "zede", "zeta", "zet", "zett")
    private val FOXTROT = setOf("foxtrote", "foxtrotte", "foxtrod", "foxtrop", "foxtrott", "foxtrotte", "focstrot", "foxtro", "foxtrat", "fostrot", "foxtort", "fockstrot", "foxtrotl")
    private val HESITATIONS = setOf("uh", "um", "er", "euh", "heu", "hum", "ah", "ahm", "eh", "ehm", "hm")
    private val MOT = Regex("[\\p{L}\\p{Nd}]+")

    /**
     * [brut] with the recogniser's usual mistakes inside a spelling put right, **only there**: a word is touched when the word
     * before it and the word after it belong to a spelling (or, for « Zed », one of them).
     */
    fun prepare(brut: String): String {
        val mots = MOT.findAll(brut).toList()
        if (mots.size < 2) return brut
        val n = mots.map { norme(it.value) }
        val sb = StringBuilder(brut)
        for (k in mots.indices.reversed()) {
            val avant = n.getOrNull(k - 1); val apres = n.getOrNull(k + 1)
            val avantEpele = epele(avant, mots.getOrNull(k - 1)?.value); val apresEpele = epele(apres, mots.getOrNull(k + 1)?.value)
            val r = mots[k].range
            fun remplace(par: String) { sb.replace(r.first, r.last + 1, par) }
            /** The word out, with the comma or the spaces that followed it. */
            fun ote() { var f = r.last + 1; while (f < sb.length && (sb[f] == ',' || sb[f] == ' ' || sb[f] == '.' && sb.getOrNull(f + 1) == '.')) f++; sb.delete(r.first, f) }
            when {
                n[k] in HESITATIONS && avantEpele && apresEpele -> ote()
                // « Golf for Alpha Bravo »: between two words of the alphabet, with a third word of the spelling right beside them
                // (« a hotel for Mike » and « Romeo, for Charlie too » are sentences).
                n[k] in HOMOPHONES && avant in ALPHABET && apres in ALPHABET && (suite(n.getOrNull(k - 2)) || suite(n.getOrNull(k + 2))) -> remplace(HOMOPHONES.getValue(n[k]))
                n[k] in Z && (avantEpele || apresEpele) -> remplace("Zulu")
                // « Foxtrote », « Fox-trott », « Focstrot » before a figure said: the F of a French or German callsign, badly written.
                n[k] != "foxtrot" && n[k].length in 5..9 && n[k] in FOXTROT && apres != null && (apres in CHIFFRES || (apres.length <= 2 && apres.all { it.isDigit() })) -> remplace("Foxtrot")
            }
        }
        return sb.toString()
    }

    // ------------------------------------------------------------------ how sure a callsign is

    /** A callsign's usual shape: a prefix with at most one figure inside, one figure, one to three letters. */
    private val FORME_USUELLE = Regex("^(?:[A-Z]{1,2}|[0-9][A-Z]|[A-Z][0-9][A-Z]?)[0-9][A-Z]{1,3}$")
    private val COLLE = Regex("^(.+/[PM])[0-9]{2,3}$")
    private val REPRIS = Regex("^[\\s,;.:!…-]*(?:(?:euh|heu|uh|um)[\\s,]+)?(?:non\\b|no\\b|nein\\b|pardon\\b|sorry\\b|correction\\b|korrektur\\b|rectification\\b|perd[oó]n\\b|scusa\\b|falsch\\b|je corrige\\b)",
        RegexOption.IGNORE_CASE)

    /** One edit apart, or one the other with a letter more or less at its end. */
    private fun voisins(a: String, b: String): Boolean = a != b && abs(a.length - b.length) <= 1 && EpellationRadio.distance(a, b) == 1

    /**
     * Each element of [elements] judged (null for what is no callsign). [texte]: the over's text they were found in;
     * [autour]: the callsigns read in the overs around it on the same frequency (their base, **each time one was read**);
     * [savoir]: what the station knows; [fictif]: a made-up callsign of a simulation (no country to check).
     */
    fun juge(elements: List<AnalysePhonie.Element>, texte: String, autour: List<String> = emptyList(), savoir: Savoir = Savoir(),
             fictif: (String) -> Boolean = { false }, langue: String = ""): List<Jugement?> =
        jugeBrut(elements, texte, autour, savoir, fictif).mapIndexed { i, g ->
            if (g == null) return@mapIndexed null
            val e = elements[i]
            val b = AnalysePhonie.base(e.valeur)
            val connu = b in savoir.carnet || b in savoir.frequence || runCatching { savoir.scp(b) }.getOrDefault(false)
            val plus = IndicatifsLangue.alertes(e.valeur, langue, e.devine.isNotEmpty(), connu, fictif(b)).filter { it !in g.raisons }
            val chiffre = if (g.propose != null && IndicatifsLangue.memeSaufChiffre(g.propose, b) || g.raisons.contains("vote") && elements.any { o -> o !== e && IndicatifsLangue.memeSaufChiffre(AnalysePhonie.base(o.valeur), b) }) listOf("chiffre") else emptyList()
            val forme = if (g.certitude == Certitude.INCERTAIN && "forme" !in g.raisons && !FORME_USUELLE.matches(b)) listOf("forme") else emptyList()
            if (plus.isEmpty() && chiffre.isEmpty() && forme.isEmpty()) g else Jugement(g.certitude, g.propose, g.raisons + plus + chiffre + forme)
        }

    private fun jugeBrut(elements: List<AnalysePhonie.Element>, texte: String, autour: List<String>, savoir: Savoir, fictif: (String) -> Boolean): List<Jugement?> {
        val ici = elements.filter { it.genre == AnalysePhonie.Genre.INDICATIF }.map { AnalysePhonie.base(it.valeur) }
        // How many times each reading was made, here and around; what the station knows on the frequency counts as one more.
        val voix = HashMap<String, Int>()
        for (b in ici + autour) voix[b] = (voix[b] ?: 0) + 1
        for (b in savoir.frequence) voix[b] = (voix[b] ?: 0) + 1
        return elements.map { e ->
            if (e.genre != AnalysePhonie.Genre.INDICATIF) return@map null
            val b = AnalysePhonie.base(e.valeur)
            val raisons = ArrayList<String>()
            if ((ici + autour).count { it == b } >= 2) raisons += "repete"
            if (b in savoir.frequence) raisons += "frequence"
            if (b in savoir.carnet) raisons += "carnet"
            if (runCatching { savoir.scp(b) }.getOrDefault(false)) raisons += "scp"
            val confirme = raisons.isNotEmpty()
            // Taken back by the speaker right after (« F40IO, euh non, F4IOZ »): doubtful whatever else.
            if (REPRIS.containsMatchIn(texte.substring(e.fin.coerceIn(0, texte.length)).take(24))) return@map Jugement(Certitude.INCERTAIN, null, raisons + "repris")
            // « EA4ZK/P59 »: a report read into the callsign after « portable » — doubtful, the callsign without it proposed.
            COLLE.find(e.valeur)?.let { m -> return@map Jugement(Certitude.INCERTAIN, m.groupValues[1], raisons + "forme") }
            // Another reading one letter off, better supported: this one is doubtful and the other is proposed — never put in its place.
            val mien = voix[b] ?: 1
            val meilleurs = voix.filter { (k, v) -> voisins(k, b) && (v > mien || (k in savoir.frequence && b !in savoir.frequence)) }.keys
            // … unless this one was itself read twice or is known there: then they are two stations (F5ABC and F0ABC), not one misread.
            if (meilleurs.isNotEmpty() && b !in savoir.frequence && (ici + autour).count { it == b } < 2) return@map Jugement(Certitude.INCERTAIN, meilleurs.singleOrNull(), raisons + "vote")
            if (confirme) return@map Jugement(Certitude.SUR, null, raisons)
            // Not confirmed. An unusual shape (two figures running, a long suffix) or no country: doubtful; else likely, still to be confirmed.
            val usuelle = FORME_USUELLE.matches(b) && (fictif(b) || runCatching { Dxcc.entite(b) }.getOrNull() != null)
            if (!usuelle) return@map Jugement(Certitude.INCERTAIN, null, listOf("forme"))
            // One letter off exactly one callsign the station knows (logbook, frequency): that one is proposed, with its « ? ».
            val proches = (savoir.carnet + savoir.frequence).filter { it.length >= 4 && voisins(it, b) }
            Jugement(Certitude.PROBABLE, proches.singleOrNull(), emptyList())
        }
    }

    // ------------------------------------------------------------------ what was said

    /**
     * For each element of [elements] (found in the written text), the words it was said with in [brut] (the recogniser's text,
     * its usual mistakes put right) — « Foxtrot quatre India Oscar Zoulou » for F4IOZ; null when it was said as it is written,
     * or cannot be placed.
     */
    fun dits(elements: List<AnalysePhonie.Element>, brut: String, langue: String): List<String?> {
        if (brut.isBlank() || elements.none { it.genre == AnalysePhonie.Genre.INDICATIF }) return elements.map { null }
        val b = runCatching { prepare(brut) }.getOrDefault(brut)
        val dans = runCatching { AnalysePhonie.analyse(b, langue) }.getOrDefault(emptyList()).filter { it.genre == AnalysePhonie.Genre.INDICATIF }.toMutableList()
        return elements.map { e ->
            if (e.genre != AnalysePhonie.Genre.INDICATIF) return@map null
            val k = dans.indexOfFirst { it.valeur == e.valeur }
            if (k < 0) return@map null
            val x = dans.removeAt(k)
            b.substring(x.debut.coerceIn(0, b.length), x.fin.coerceIn(0, b.length)).replace(Regex("\\s+"), " ").trim().take(DIT_MAX)
                .takeIf { it.isNotEmpty() && !it.replace(" ", "").equals(e.valeur, ignoreCase = true) }
        }
    }
    const val DIT_MAX = 80

    /**
     * An over's [elements] as they are shown: each callsign judged ([juge]) with what was said for it ([dits]). [texte]: the
     * over's written text, [brut]: the recogniser's ("" when the same), the rest as [juge].
     */
    fun lectures(elements: List<AnalysePhonie.Element>, texte: String, brut: String, langue: String, autour: List<String> = emptyList(),
                 savoir: Savoir = Savoir(), fictif: (String) -> Boolean = { false }): List<Lecture> {
        if (elements.none { it.genre == AnalysePhonie.Genre.INDICATIF }) return elements.map { Lecture(it, null, null) }
        val j = juge(elements, texte, autour, savoir, fictif, langue)
        val d = dits(elements, brut, langue)
        return elements.indices.map { Lecture(elements[it], j[it], d[it]) }
    }
}

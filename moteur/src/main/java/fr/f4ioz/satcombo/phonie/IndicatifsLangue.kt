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

/**
 * The spoken language as a hint for callsigns (30/11/2026: « si la parole est en français et que l'indicatif n'est pas exactement
 * compris, il y a des chances que ce soit un indicatif d'un pays où l'on parle français »):
 *
 * - [devine]: a callsign heard without its prefix (« quatre Alpha Bravo Charlie », « 4ABC ») in a language whose usual prefix is
 *   known (French: F) is completed (F4ABC) — marked as guessed, never presented as heard; a callsign already known to the station
 *   (log, frequency, overs around) that ends the same way is preferred to the usual prefix, in any language;
 * - [pays] / [drapeauLangue]: the countries where a language is spoken and the flag standing for the language itself;
 * - [alertes]: what to check in a callsign read: the language and the country do not match, the prefix was added, a figure
 *   is doubtful. Only a mark, never a refusal; English is the language of the bands and is never held against a country.
 *
 * Pure functions, portable Kotlin.
 */
object IndicatifsLangue {

    /** Countries (ISO 3166 codes, as [Dxcc.Entite.iso]) where a language is spoken: a callsign from there is no surprise. */
    private val PAYS: Map<String, Set<String>> = mapOf(
        "fr" to set("FR BE CH LU MC CA GP MQ GF RE PM PF NC WF YT BL MF TF SN CI CM ML BF NE TG BJ GA CG CD MG DJ DZ MA TN MR TD CF GN BI RW KM SC HT VU LB AD"),
        "de" to set("DE AT CH LI LU"),
        "es" to set("ES AD AR BO CL CO CR CU DO EC SV GT HN MX NI PA PY PE PR UY VE GQ"),
        "it" to set("IT CH SM VA MT"),
        "pt" to set("PT BR AO MZ CV ST GW TL"),
        "nl" to set("NL BE SR AW CW SX BQ"),
        "pl" to set("PL"),
        "ru" to set("RU BY KZ KG UA TJ UZ TM MD AM AZ GE"),
        "uk" to set("UA"), "cs" to set("CZ SK"), "sk" to set("SK CZ"), "sv" to set("SE FI"), "da" to set("DK GL FO"), "no" to set("NO"), "nb" to set("NO"),
        "fi" to set("FI"), "hu" to set("HU"), "ro" to set("RO MD"), "bg" to set("BG"), "sl" to set("SI"), "hr" to set("HR BA"), "sr" to set("RS BA ME"),
        "el" to set("GR CY"), "tr" to set("TR CY"), "ja" to set("JP"), "zh" to set("CN TW HK MO SG"), "lt" to set("LT"), "lv" to set("LV"), "et" to set("EE"),
        "he" to set("IL"), "ar" to set("SA EG AE JO LB SY IQ KW QA BH OM YE LY TN DZ MA SD"))
    private fun set(s: String) = s.split(' ').toSet()

    /**
     * The prefixes a callsign heard without its own is tried with, a language's most likely first (« F » for French: the most
     * frequent by far; the others are only taken when a callsign known to the station says so, see [devine]).
     */
    private val PREFIXES: Map<String, List<String>> = mapOf(
        "fr" to listOf("F", "ON", "LX", "TK", "VE", "HB", "OO", "OR", "OT"),
        "de" to listOf("DL", "DK", "DJ", "DH", "OE", "HB"), "es" to listOf("EA", "EB", "EC", "ED"), "it" to listOf("I", "IZ", "IK", "IW"),
        "pl" to listOf("SP", "SQ", "SO", "SN"), "pt" to listOf("CT", "CS"), "nl" to listOf("PA", "PD", "PE"), "sv" to listOf("SM", "SA"),
        "da" to listOf("OZ"), "cs" to listOf("OK", "OL"), "hu" to listOf("HA"), "ru" to listOf("RA", "UA"))

    /** The prefix that takes only some figures (« HB3 », « HB9 »). */
    private val CHIFFRES_DU_PREFIXE = mapOf("HB" to "39", "VE" to "123456789", "LX" to "0123456789")

    /** The countries a language is spoken in (ISO codes); empty when not known. */
    fun pays(langue: String): Set<String> = PAYS[code(langue)].orEmpty()

    private fun code(langue: String): String = langue.lowercase().let { if (it.startsWith("nb")) "nb" else it.take(2) }

    /** The language's flag (an emoji) and its main country's name, or null: the country of the language, not of the station. */
    fun drapeauLangue(langue: String): Pair<String, String>? = DRAPEAUX[code(langue)]?.let { (c, n) -> emoji(c) to n }

    private val DRAPEAUX = mapOf("fr" to ("FR" to "France"), "en" to ("GB" to "Royaume-Uni"), "de" to ("DE" to "Allemagne"), "es" to ("ES" to "Espagne"),
        "it" to ("IT" to "Italie"), "pt" to ("PT" to "Portugal"), "nl" to ("NL" to "Pays-Bas"), "pl" to ("PL" to "Pologne"), "ru" to ("RU" to "Russie"),
        "uk" to ("UA" to "Ukraine"), "cs" to ("CZ" to "Tchéquie"), "sk" to ("SK" to "Slovaquie"), "sv" to ("SE" to "Suède"), "da" to ("DK" to "Danemark"),
        "no" to ("NO" to "Norvège"), "nb" to ("NO" to "Norvège"), "fi" to ("FI" to "Finlande"), "hu" to ("HU" to "Hongrie"), "ro" to ("RO" to "Roumanie"),
        "bg" to ("BG" to "Bulgarie"), "sl" to ("SI" to "Slovénie"), "hr" to ("HR" to "Croatie"), "sr" to ("RS" to "Serbie"), "el" to ("GR" to "Grèce"),
        "tr" to ("TR" to "Turquie"), "ja" to ("JP" to "Japon"), "zh" to ("CN" to "Chine"), "ca" to ("ES" to "Catalogne (Espagne)"), "lt" to ("LT" to "Lituanie"),
        "lv" to ("LV" to "Lettonie"), "et" to ("EE" to "Estonie"), "he" to ("IL" to "Israël"), "ar" to ("SA" to "Arabie"))

    private fun emoji(c: String) = String(Character.toChars(0x1F1E6 + c[0].code - 'A'.code)) + String(Character.toChars(0x1F1E6 + c[1].code - 'A'.code))

    // ------------------------------------------------------------------ a callsign heard without its prefix

    /** A callsign without its prefix: a figure, then two or three letters (« 4ABC »). */
    val SANS_PREFIXE = Regex("^[0-9][A-Z]{2,3}$")

    /** What was guessed: the callsign completed, and why (`prefixe`: the language's usual one; `connu`: one the station knows). */
    class Devine(val indicatif: String, val raison: String)

    /**
     * [reste] (« 4ABC ») completed with a prefix, or null. [savoir]: the callsigns the station knows (bases); the first that ends
     * with [reste], whatever the language, wins; otherwise the language's prefixes, the most likely first, the first that
     * is a real callsign of a country where the language is spoken.
     */
    fun devine(reste: String, langue: String, savoir: Collection<String> = emptyList()): Devine? {
        if (!SANS_PREFIXE.matches(reste)) return null
        savoir.firstOrNull { it.length in reste.length + 1..reste.length + 3 && it.endsWith(reste) && it.dropLast(reste.length).all { c -> c.isLetter() || c.isDigit() } &&
            it.dropLast(reste.length).any { c -> c.isLetter() } && AnalysePhonie.plausible(it) }?.let { return Devine(it, "connu") }
        val chez = pays(langue)
        for (p in PREFIXES[code(langue)].orEmpty()) {
            if (CHIFFRES_DU_PREFIXE[p]?.let { reste[0] !in it } == true) continue
            val c = p + reste
            if (!AnalysePhonie.plausible(c)) continue
            val e = Dxcc.entite(c) ?: continue
            if (chez.isEmpty() || e.iso in chez) return Devine(c, "prefixe")
        }
        return null
    }

    // ------------------------------------------------------------------ what to check

    /** The marks (the raisons the page turns into a « à vérifier »): the ones that call for a look. */
    val A_VERIFIER = setOf("langue", "devine", "forme", "chiffre", "repris", "vote", "court")

    /**
     * What is odd about [indicatif] read in an over spoken in [langue]: `langue` (the country is none of those where the language is
     * spoken: French speech, a Japanese callsign), `devine` (its prefix was added, [devine]). Nothing for English, nor for a
     * language with no country known, nor for a callsign the station knows ([connu]).
     */
    fun alertes(indicatif: String, langue: String, devine: Boolean, connu: Boolean = false, fictif: Boolean = false): List<String> {
        val l = ArrayList<String>()
        if (devine) l += "devine"
        val c = code(langue)
        if (!connu && !fictif && c != "en" && c.isNotEmpty()) {
            val chez = PAYS[c]
            val e = runCatching { Dxcc.entite(indicatif) }.getOrNull()
            if (chez != null && e != null && e.iso !in chez) l += "langue"
        }
        return l
    }

    /** Two callsigns one figure apart (« F4IOZ », « F5IOZ »): the figure is the doubt. */
    fun memeSaufChiffre(a: String, b: String): Boolean =
        a.length == b.length && a.indices.count { a[it] != b[it] } == 1 && a.indices.first { a[it] != b[it] }.let { a[it].isDigit() && b[it].isDigit() }
}

/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.aprs

/**
 * The APRS digipeaters in orbit, each with the path it answers and its
 * frequency: what a frame sent through the satellite followed must carry.
 * The table follows AMSAT's « Live Digipeater Satellites » page (as updated
 * on 2 March 2026); the operator may set another path for a satellite, and
 * what was really heard (the digipeaters marked as having repeated, during
 * each satellite's passes) is shown beside it. An unknown satellite keeps
 * « ARISS », the usual alias.
 */
object CheminsSatellite {

    data class Entree(
        val cle: String,
        val nom: String,
        /** How the satellite may be named by the catalogue (upper case, matched on whole words). */
        val noms: List<String>,
        /** The digipeater's own callsign: what repeated frames carry. */
        val digi: String,
        val chemin: List<String>,
        val frequenceHz: Long,
        val note: String,
    )

    val DEFAUT = listOf("ARISS")

    val TABLE: List<Entree> = listOf(
        Entree("ISS", "ISS", listOf("ISS", "ZARYA", "ARISS"), "RS0ISS", listOf("ARISS"), 145_825_000L,
            "Répond aussi à RS0ISS et NA1SS. Coupé pendant certaines activités de la station. " +
                "La page d'état d'ARISS du 4 novembre 2026 annonçait l'APRS actif sur 437,825 MHz pendant des essais : vérifier ariss.org avant un passage."),
        Entree("NO-44", "PCSAT (NO-44)", listOf("NO-44", "PCSAT", "PCSAT-1"), "W3ADO-1", listOf("W3ADO-1"), 145_827_000L,
            "Ne fonctionne qu'au soleil, peu actif. Sur 145,827 MHz."),
        Entree("SONATE-2", "SONATE-2", listOf("SONATE-2", "SONATE 2"), "DP0SNX", listOf("DP0SNX"), 145_825_000L,
            "Digipeater ouvert seulement aux périodes annoncées par son équipe (université de Wurtzbourg)."),
        Entree("IO-86", "LAPAN-A2 (IO-86)", listOf("IO-86", "LAPAN-A2", "LAPAN A2"), "YB0X", listOf("YB0X"), 145_825_000L,
            "Orbite équatoriale : ne passe pas au-dessus de la France. Répond aussi à ARISS."),
    )

    private fun mot(nom: String, m: String): Boolean =
        Regex("(?<![A-Z0-9])" + Regex.escape(m) + "(?![A-Z0-9])").containsMatchIn(nom.uppercase())

    /** The table's entry for a satellite as the catalogue names it ("ISS (ZARYA)", "NO-44"…), or null. */
    fun pour(nom: String): Entree? = if (nom.isBlank()) null else TABLE.firstOrNull { e -> e.noms.any { mot(nom, it) } }

    fun parCle(cle: String): Entree? = TABLE.firstOrNull { it.cle.equals(cle.trim(), true) }

    private val ADRESSE = Regex("[A-Z0-9]{1,6}(-(1[0-5]|[0-9]))?")

    /** A path typed by the operator ("ARISS", "W3ADO-1,WIDE2-1"): one or two valid addresses, upper case; null when it is not one. */
    fun valide(texte: String): List<String>? {
        val l = texte.uppercase().split(',', ' ').map { it.trim() }.filter { it.isNotEmpty() }
        if (l.isEmpty() || l.size > 2 || l.any { !ADRESSE.matches(it) }) return null
        return l
    }

    /** The path for [nom]: the operator's ([perso], by the entry's key) when valid, the table's, else « ARISS ». */
    fun chemin(nom: String, perso: (String) -> String?): List<String> {
        val e = pour(nom) ?: return DEFAUT
        return perso(e.cle)?.let { valide(it) } ?: e.chemin
    }

    data class Observation(val digi: String, val nombre: Int, val dernier: Long)

    /**
     * What was heard: for each entry's key, the digipeaters that repeated
     * frames (ground relays and generic aliases left out) while SatMe
     * followed that satellite, or that are the entry's own.
     */
    fun observes(paquets: List<Paquet>): Map<String, List<Observation>> {
        val r = HashMap<String, HashMap<String, Observation>>()
        for (p in paquets) {
            val suivi = pour(p.satellite)
            for (a in p.trame.relais) {
                if (!a.repete) continue
                val d = a.copy(repete = false).toString().uppercase()
                val e = TABLE.firstOrNull { it.digi.substringBefore('-') == d.substringBefore('-') }
                    ?: suivi?.takeIf { StationsAprs.satellite(a) != null } ?: continue
                val m = r.getOrPut(e.cle) { HashMap() }
                val o = m[d]
                m[d] = Observation(d, (o?.nombre ?: 0) + 1, maxOf(o?.dernier ?: 0L, p.quand))
            }
        }
        return r.mapValues { it.value.values.sortedByDescending { o -> o.nombre } }
    }
}

/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.aprs

import fr.f4ioz.satcombo.domain.Dxcc
import fr.f4ioz.satcombo.location.Maidenhead
import fr.f4ioz.satcombo.sonde.Geo

/**
 * « Défis de passage »: three small goals for a satellite pass, drawn from
 * what the station has already heard through satellites (a square never
 * received, a station farther than usual, more stations than usual…), and
 * what became of them once the frames came. A game on the reception: it is
 * worked out from the frames alone, sends nothing, and gives the same goals
 * before and after the pass (they depend only on what was heard before it).
 */
object DefisPassage {

    enum class Sorte { CARRE, NOUVELLE, PAYS, LOIN, NOMBRE, BALISE, MESSAGE, ECHO }

    data class Defi(
        val sorte: Sorte,
        val titre: String,
        val detail: String,
        val objectif: Int,
        val valeur: Int,
        /** What made the count: callsigns, squares, countries. */
        val exemples: List<String>,
    ) {
        val fait: Boolean get() = valeur >= objectif
    }

    /** The passes played over a time: how many, the goals reached, the passes in a row with one at least, the passes with all three. */
    data class Bilan(val passages: Int, val etoiles: Int, val serie: Int, val parfaits: Int)

    /** A station heard through a satellite. */
    internal data class Ecoute(val quand: Long, val base: String, val carre: String?, val km: Double?, val pays: String?, val drapeau: String? = null)

    internal class Lecture(val ecoutes: List<Ecoute>, val vus: List<StationsAprs.Vu>, val passages: List<StationsAprs.Passage>)

    internal fun lit(paquets: List<Paquet>, moi: String, lat: Double?, lon: Double?): Lecture {
        val m = AprsJeu.base(moi)
        val vus = paquets.asSequence().filter { !it.emis }.map { StationsAprs.vu(it) }.filter { it.voie == Voie.SATELLITE }.sortedBy { it.p.quand }.toList()
        val ecoutes = vus.filter { StationsAprs.satellite(it.p.trame.source) == null && AprsJeu.base(it.p.source) != m && it.p.type != TypeAprs.OBJET }.map { v ->
            val p = v.p; val b = AprsJeu.base(p.source)
            val la = p.lat; val lo = p.lon
            Ecoute(p.quand, b, if (la != null && lo != null) Maidenhead.fromLatLon(la, lo).take(4).uppercase() else null,
                if (la != null && lo != null && lat != null && lon != null) Geo.distanceKm(lat, lon, la, lo) else null,
                Dxcc.entite(b)?.nom, Dxcc.entite(b)?.drapeau)
        }
        return Lecture(ecoutes, vus, StationsAprs.passages(vus).sortedBy { it.debut })
    }

    /** The three kinds of goals of the pass that comes after [n] passes heard: one of discovery, one of performance, one surprise. */
    fun choix(n: Int): List<Sorte> = listOf(
        listOf(Sorte.CARRE, Sorte.NOUVELLE, Sorte.PAYS)[Math.floorMod(n, 3)],
        listOf(Sorte.LOIN, Sorte.NOMBRE)[Math.floorMod(n, 2)],
        listOf(Sorte.BALISE, Sorte.MESSAGE, Sorte.ECHO)[Math.floorMod(n / 2, 3)],
    )

    private fun mediane(l: List<Int>): Int = if (l.isEmpty()) 0 else l.sorted()[l.size / 2]

    private fun defis(L: Lecture, moi: String, debut: Long, fin: Long): List<Defi> {
        val avant = L.ecoutes.filter { it.quand < debut }
        val pendant = L.ecoutes.filter { it.quand in debut..fin }
        val passes = L.passages.filter { it.fin < debut }
        val parPasse = passes.map { p -> avant.filter { it.quand in p.debut..p.fin } }
        return choix(passes.size).map { s ->
            when (s) {
                Sorte.CARRE -> {
                    val connus = avant.mapNotNull { it.carre }.toSet()
                    val neufs = pendant.mapNotNull { it.carre }.distinct().filter { it !in connus }
                    Defi(s, "Un nouveau carré", "Entendre une station dans un carré locator jamais reçu par satellite", 1, neufs.size, neufs)
                }
                Sorte.NOUVELLE -> {
                    val connues = avant.map { it.base }.toSet()
                    val neuves = pendant.map { it.base }.distinct().filter { it !in connues }
                    Defi(s, "Une nouvelle voix", "Entendre une station jamais reçue par satellite", 1, neuves.size, neuves)
                }
                Sorte.PAYS -> {
                    val obj = if (mediane(parPasse.map { l -> l.mapNotNull { it.pays }.distinct().size }) >= 3) 4 else 3
                    val pays = pendant.mapNotNull { it.pays }.distinct()
                    Defi(s, "Tour des pays", "Entendre des stations de $obj pays différents", obj, pays.size, pays)
                }
                Sorte.LOIN -> {
                    val record = avant.mapNotNull { it.km }.maxOrNull() ?: 0.0
                    val obj = maxOf(800, (record * 0.8 / 100).toInt() * 100)
                    val best = pendant.filter { it.km != null }.maxByOrNull { it.km!! }
                    Defi(s, "Longue portée", "Entendre une station à plus de $obj km", obj, best?.km?.toInt() ?: 0, listOfNotNull(best?.base))
                }
                Sorte.NOMBRE -> {
                    val obj = (mediane(parPasse.map { l -> l.map { it.base }.distinct().size }) + 1).coerceIn(3, 12)
                    val st = pendant.map { it.base }.distinct()
                    Defi(s, "Salle comble", "Entendre $obj stations différentes", obj, st.size, st)
                }
                Sorte.BALISE -> {
                    val b = L.vus.filter { it.p.quand in debut..fin && StationsAprs.satellite(it.p.trame.source) != null }.map { it.p.source }.distinct()
                    Defi(s, "La voix du satellite", "Décoder la balise du satellite lui-même", 1, minOf(1, b.size), b)
                }
                Sorte.MESSAGE -> {
                    val m = AprsJeu.base(moi)
                    val msg = L.vus.filter { it.p.quand in debut..fin && it.p.type == TypeAprs.MESSAGE && AprsJeu.base(it.p.source) != m &&
                        StationsAprs.satellite(it.p.trame.source) == null && !TelemesureAprs.estDefinition(it.p.message.orEmpty()) }
                        .map { AprsJeu.base(it.p.source) + " → " + AprsJeu.base(it.p.destinataire) }.distinct()
                    Defi(s, "Conversation surprise", "Voir passer un message entre deux stations", 1, minOf(1, msg.size), msg.take(3))
                }
                Sorte.ECHO -> {
                    val m = AprsJeu.base(moi)
                    val echo = m.isNotEmpty() && L.vus.any { it.p.quand in debut..fin && AprsJeu.base(it.p.source) == m }
                    Defi(s, "Écho de l'espace", "Si tu émets : voir ta propre trame revenir du satellite", 1, if (echo) 1 else 0, emptyList())
                }
            }
        }
    }

    /**
     * The three goals of the pass from [debut] to [fin] and where they
     * stand, from [paquets] (any order); [lat], [lon]: the station.
     */
    fun defis(paquets: List<Paquet>, moi: String, lat: Double?, lon: Double?, debut: Long, fin: Long): List<Defi> =
        defis(lit(paquets, moi, lat, lon), moi, debut, fin)

    /** A pass heard, with its goals as they ended. */
    data class Joue(val passage: StationsAprs.Passage, val defis: List<Defi>)

    /** Every pass heard among [paquets] with its goals, the oldest first. */
    fun joues(paquets: List<Paquet>, moi: String, lat: Double?, lon: Double?): List<Joue> {
        val L = lit(paquets, moi, lat, lon)
        return L.passages.map { Joue(it, defis(L, moi, it.debut, it.fin)) }
    }

    fun bilan(joues: List<Joue>): Bilan {
        val n = joues.map { j -> j.defis.count { it.fait } }
        return Bilan(n.size, n.sum(), n.asReversed().takeWhile { it > 0 }.size, n.count { it == 3 })
    }
}

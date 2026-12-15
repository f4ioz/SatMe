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
 * « Album d'aventures »: the satellite passes this station heard, kept as
 * the pages of an album — each pass with its stations, squares, farthest
 * station and the goals reached — with the records over all of them and a
 * « passport »: one stamp per country heard through a satellite, dated by
 * the first time. Read from the frames alone; nothing is sent.
 */
object AlbumPassages {

    data class Page(val debut: Long, val fin: Long, val satellite: String, val stations: List<String>, val carres: Int,
                    val loinKm: Int?, val loinIndicatif: String?, val etoiles: Int, val pays: List<String>)

    data class Tampon(val pays: String, val drapeau: String, val premier: Long, val station: String, val stations: Int)

    data class Record(val valeur: Int, val qui: String, val quand: Long)

    data class Album(
        /** The passes with one station at least, the latest first. */
        val pages: List<Page>,
        val tampons: List<Tampon>,
        val plusLoin: Record?, val plusDeStations: Record?, val plusDeCarres: Record?,
        val stations: Int, val carres: Int, val etoiles: Int,
    )

    fun album(paquets: List<Paquet>, moi: String, lat: Double?, lon: Double?): Album {
        val L = DefisPassage.lit(paquets, moi, lat, lon)
        val joues = DefisPassage.joues(paquets, moi, lat, lon)
        val pages = joues.mapNotNull { j ->
            val e = L.ecoutes.filter { it.quand in j.passage.debut..j.passage.fin }
            if (e.isEmpty()) return@mapNotNull null
            val loin = e.filter { it.km != null }.maxByOrNull { it.km!! }
            Page(j.passage.debut, j.passage.fin, j.passage.satellite, e.map { it.base }.distinct(), e.mapNotNull { it.carre }.distinct().size,
                loin?.km?.toInt(), loin?.base, j.defis.count { it.fait }, e.mapNotNull { it.pays }.distinct())
        }
        val tampons = L.ecoutes.filter { it.pays != null }.groupBy { it.pays!! }.map { (pays, l) ->
            val premier = l.minByOrNull { it.quand }!!
            Tampon(pays, premier.drapeau.orEmpty(), premier.quand, premier.base, l.map { it.base }.distinct().size)
        }.sortedBy { it.premier }
        return Album(
            pages = pages.sortedByDescending { it.debut }, tampons = tampons,
            plusLoin = pages.filter { it.loinKm != null }.maxByOrNull { it.loinKm!! }?.let { Record(it.loinKm!!, it.loinIndicatif.orEmpty(), it.debut) },
            plusDeStations = pages.maxByOrNull { it.stations.size }?.let { Record(it.stations.size, it.satellite, it.debut) },
            plusDeCarres = pages.filter { it.carres > 0 }.maxByOrNull { it.carres }?.let { Record(it.carres, it.satellite, it.debut) },
            stations = L.ecoutes.map { it.base }.distinct().size, carres = L.ecoutes.mapNotNull { it.carre }.distinct().size,
            etoiles = joues.sumOf { j -> j.defis.count { it.fait } },
        )
    }
}

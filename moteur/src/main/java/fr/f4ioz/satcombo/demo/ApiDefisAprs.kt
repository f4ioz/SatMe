/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.demo

import fr.f4ioz.satcombo.aprs.AlbumPassages
import fr.f4ioz.satcombo.aprs.DefisPassage
import fr.f4ioz.satcombo.aprs.Paquet
import fr.f4ioz.satcombo.aprs.QuiSeraLa
import org.json.JSONArray
import org.json.JSONObject

/** « Défis de passage » as the page reads them (`api/aprs/defis`): read only. */
object ApiDefisAprs {

    private fun defis(l: List<DefisPassage.Defi>) = JSONArray(l.map { d ->
        JSONObject().put("sorte", d.sorte.name).put("titre", d.titre).put("detail", d.detail).put("objectif", d.objectif)
            .put("valeur", d.valeur).put("fait", d.fait).put("exemples", JSONArray(d.exemples.take(6)))
    })

    /**
     * The next (or current) pass of the ISS from [aos] to [los] (null:
     * none known) with its goals, the last pass heard with its own, and
     * the tally of the passes among [paquets].
     */
    fun json(paquets: List<Paquet>, moi: String, lat: Double?, lon: Double?, maintenant: Long, aos: Long?, los: Long?, elMax: Double?,
             azimut: (Long) -> Double? = { null }): JSONObject {
        val joues = DefisPassage.joues(paquets, moi, lat, lon)
        val b = DefisPassage.bilan(joues)
        val o = JSONObject().put("maintenant", maintenant)
            .put("bilan", JSONObject().put("passages", b.passages).put("etoiles", b.etoiles).put("serie", b.serie).put("parfaits", b.parfaits))
        if (aos != null && los != null) {
            // A little before and after the horizon: the first frames often come early.
            val debut = aos - 120_000L; val fin = los + 120_000L
            o.put("prochain", JSONObject().put("aos", aos).put("los", los).put("elMax", elMax ?: JSONObject.NULL).put("enCours", maintenant in debut..fin)
                .put("defis", defis(DefisPassage.defis(paquets, moi, lat, lon, debut, fin))))
            // « Qui sera là ? »: the regulars, first those of this side of the sky.
            val az = runCatching { azimut((aos + los) / 2) }.getOrNull()
            o.put("attendus", JSONArray(QuiSeraLa.attendus(paquets, moi, lat, lon, debut, az, { t -> runCatching { azimut(t) }.getOrNull() }).map { a ->
                JSONObject().put("call", a.indicatif).put("passages", a.passages).put("cote", a.memeCote).put("dernier", a.dernier)
                    .put("km", a.km?.let { Math.round(it) } ?: JSONObject.NULL).put("carre", a.carre ?: JSONObject.NULL)
            }))
        }
        // The last pass heard, unless it is the one going on.
        joues.lastOrNull { aos == null || it.passage.fin < aos - 120_000L }?.let { j ->
            o.put("dernier", JSONObject().put("debut", j.passage.debut).put("fin", j.passage.fin).put("satellite", j.passage.satellite)
                .put("stations", j.passage.stations.size).put("defis", defis(j.defis)))
        }
        return o
    }

    /** « Album d'aventures » (`api/aprs/album`): the passes heard as pages, the records, the passport's stamps. */
    fun album(paquets: List<Paquet>, moi: String, lat: Double?, lon: Double?): JSONObject {
        val a = AlbumPassages.album(paquets, moi, lat, lon)
        fun rec(r: AlbumPassages.Record?): Any = r?.let { JSONObject().put("v", it.valeur).put("qui", it.qui).put("t", it.quand) } ?: JSONObject.NULL
        return JSONObject().put("passages", a.pages.size).put("stations", a.stations).put("carres", a.carres).put("etoiles", a.etoiles)
            .put("loin", rec(a.plusLoin)).put("salle", rec(a.plusDeStations)).put("carresPasse", rec(a.plusDeCarres))
            .put("tampons", JSONArray(a.tampons.map { JSONObject().put("pays", it.pays).put("drapeau", it.drapeau).put("t", it.premier).put("station", it.station).put("n", it.stations) }))
            .put("pages", JSONArray(a.pages.take(60).map { p ->
                JSONObject().put("debut", p.debut).put("fin", p.fin).put("sat", p.satellite).put("stations", JSONArray(p.stations.take(12))).put("n", p.stations.size)
                    .put("carres", p.carres).put("km", p.loinKm ?: JSONObject.NULL).put("loin", p.loinIndicatif ?: JSONObject.NULL).put("etoiles", p.etoiles).put("pays", p.pays.size)
            }))
    }
}

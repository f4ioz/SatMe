/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.demo

import fr.f4ioz.satcombo.aprs.CheminsSatellite
import fr.f4ioz.satcombo.aprs.Paquet
import fr.f4ioz.satcombo.aprs.TelemesureAprs
import org.json.JSONArray
import org.json.JSONObject

/** The APRS telemetry and the satellites' paths as the page reads them (`api/aprs/telemesure`, `api/aprs/chemins`). */
object ApiTelemesureAprs {

    private fun nombre(x: Double?): Any = if (x == null || !x.isFinite()) JSONObject.NULL else Math.round(x * 1000.0) / 1000.0

    /** The stations that send telemetry, the latest first. */
    fun stations(paquets: List<Paquet>): JSONObject =
        JSONObject().put("stations", JSONArray(TelemesureAprs.stations(paquets).entries.sortedByDescending { it.value.second }
            .map { JSONObject().put("id", it.key).put("n", it.value.first).put("dernier", it.value.second) }))

    /** One station's channels and points. */
    fun serie(station: String, paquets: List<Paquet>): JSONObject {
        val s = TelemesureAprs.serie(station, paquets)
        val d = s.definition
        val n = (s.points.maxOfOrNull { it.valeurs.size } ?: 0).coerceAtMost(TelemesureAprs.ANALOGIQUES)
        val canaux = JSONArray((0 until n).map { i ->
            val e = d.equation(i)
            JSONObject().put("nom", d.nom(i)).put("unite", d.unite(i)).put("eq", JSONArray(listOf(e.a, e.b, e.c)))
        })
        val avecBits = s.points.any { it.bits != null }
        val bits = JSONArray(if (!avecBits) emptyList() else (0 until TelemesureAprs.BITS).map { i ->
            JSONObject().put("nom", d.nom(TelemesureAprs.ANALOGIQUES + i)).put("unite", d.unite(TelemesureAprs.ANALOGIQUES + i))
        })
        val points = JSONArray(s.points.map { p ->
            JSONObject().put("t", p.quand).put("seq", p.sequence)
                .put("v", JSONArray((0 until n).map { nombre(p.valeurs.getOrNull(it)) }))
                .put("brut", JSONArray((0 until n).map { nombre(p.brutes.getOrNull(it)) }))
                .put("b", p.bits?.joinToString("") { if (it) "1" else "0" } ?: JSONObject.NULL)
        })
        return JSONObject().put("id", s.station).put("titre", d.titre).put("defini", !d.vide).put("canaux", canaux).put("bits", bits).put("points", points)
    }

    /** The table of paths: each satellite's default, the operator's own, what was heard; [suivi] the satellite followed now. */
    fun chemins(paquets: List<Paquet>, suivi: String, perso: (String) -> String?): JSONObject {
        val vus = CheminsSatellite.observes(paquets)
        val e = CheminsSatellite.pour(suivi)
        return JSONObject().put("suivi", suivi).put("cle", e?.cle ?: JSONObject.NULL)
            .put("chemin", CheminsSatellite.chemin(suivi, perso).joinToString(","))
            .put("table", JSONArray(CheminsSatellite.TABLE.map { t ->
                val p = perso(t.cle)?.let { CheminsSatellite.valide(it) }
                JSONObject().put("cle", t.cle).put("nom", t.nom).put("digi", t.digi).put("hz", t.frequenceHz).put("note", t.note)
                    .put("defaut", t.chemin.joinToString(",")).put("perso", p?.joinToString(",") ?: JSONObject.NULL)
                    .put("chemin", (p ?: t.chemin).joinToString(","))
                    .put("vus", JSONArray(vus[t.cle].orEmpty().map { JSONObject().put("digi", it.digi).put("n", it.nombre).put("dernier", it.dernier) }))
            }))
    }
}

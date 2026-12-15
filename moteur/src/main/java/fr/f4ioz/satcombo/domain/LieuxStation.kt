/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.domain

import fr.f4ioz.satcombo.location.Maidenhead
import org.json.JSONArray
import org.json.JSONObject

/**
 * The places the station operates from: home, a summit, a holiday square.
 * Each has a name, its grid square (or the squares of a grid line), the
 * callsign used there and what goes with it (DXCC, zones, IOTA, SOTA,
 * POTA…). They come from the online log's station locations (Wavelog) or
 * are typed by hand; the operator picks the one he is at, and marks those
 * whose contacts are brought in. Pure: reading, merging, checking.
 */
object LieuxStation {

    data class Lieu(
        /** Its own key here: "w<id>" for a Wavelog location, "m<n>" for one typed by hand. */
        val cle: String,
        val nom: String,
        /** One locator ("JN18FS"), or several squares separated by commas (a grid line). */
        val carres: String,
        val indicatif: String = "",
        /** The Wavelog station location's id; empty: typed by hand. */
        val profil: String = "",
        /** Marked: its contacts are brought in from the online log. */
        val actif: Boolean = true,
        /** What goes with the place (DXCC, zones, IOTA…), by label, in the order read. */
        val elements: Map<String, String> = emptyMap(),
    )

    /** The fields of a Wavelog station location worth showing, with their label, in order. */
    val ELEMENTS: List<Pair<String, String>> = listOf(
        "station_country" to "Pays", "station_dxcc" to "DXCC", "station_cq" to "Zone CQ", "station_itu" to "Zone ITU",
        "station_city" to "Ville", "state" to "Région", "station_cnty" to "Département",
        "station_iota" to "IOTA", "station_sota" to "SOTA", "station_pota" to "POTA", "station_wwff" to "WWFF",
        "station_sig" to "SIG", "station_sig_info" to "Réf. SIG", "station_power" to "Puissance (W)",
    )

    /** A Wavelog station location (its fields as text) as a place; null without an id or a square. */
    fun depuisWavelog(o: Map<String, String>): Lieu? {
        val id = o["station_id"].orEmpty().trim()
        val carres = o["station_gridsquare"].orEmpty().trim().uppercase()
        if (id.isEmpty() || carres.isEmpty()) return null
        val el = LinkedHashMap<String, String>()
        for ((k, lib) in ELEMENTS) o[k]?.trim()?.takeIf { it.isNotEmpty() && it != "0" && !it.equals("null", true) }?.let { el[lib] = it }
        return Lieu("w$id", o["station_profile_name"].orEmpty().trim().ifEmpty { carres }, carres, o["station_callsign"].orEmpty().trim().uppercase(), id, true, el)
    }

    /**
     * The places kept ([locaux]) brought up to date with the online log's
     * ([enLigne]): a known location takes its new name, squares and
     * elements and keeps its mark; a new one comes marked; one that the
     * online log no longer has is kept (its contacts are still in the log)
     * as a place typed by hand. Places typed by hand are untouched.
     */
    fun fusionne(locaux: List<Lieu>, enLigne: List<Lieu>): List<Lieu> {
        val parProfil = enLigne.associateBy { it.profil }
        val vus = HashSet<String>()
        val out = ArrayList<Lieu>()
        for (l in locaux) {
            val n = if (l.profil.isEmpty()) null else parProfil[l.profil]
            when {
                l.profil.isEmpty() -> out += l
                n != null -> { out += n.copy(actif = l.actif); vus += l.profil }
                else -> out += l.copy(profil = "", cle = "m" + l.cle)
            }
        }
        enLigne.filter { it.profil !in vus }.forEach { out += it }
        return out
    }

    /** The place's squares, four characters each. */
    fun carres4(l: Lieu): Set<String> = l.carres.split(',').map { it.trim().uppercase().take(4) }.filter { it.length == 4 }.toSet()

    /** The locator the station takes when the operator goes there: the first one. */
    fun locator(l: Lieu): String = l.carres.split(',').first().trim().uppercase()

    /** Why a place typed by hand cannot be kept, or null. */
    fun refus(nom: String, carres: String): String? {
        if (nom.isBlank()) return "donne un nom à ce lieu"
        val l = carres.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        if (l.isEmpty()) return "donne son locator (JN18FS) ou ses carrés (JN16,JN06)"
        if (l.size > 4) return "quatre carrés au plus (un coin de quatre carrés)"
        l.firstOrNull { it.length !in setOf(4, 6, 8) || Maidenhead.centre(it) == null }?.let { return "« $it » n'est pas un locator" }
        return null
    }

    /** The next free key for a place typed by hand. */
    fun cleLibre(l: List<Lieu>): String = "m" + ((l.mapNotNull { it.cle.removePrefix("m").toIntOrNull() }.maxOrNull() ?: 0) + 1)

    fun ecrit(l: List<Lieu>): String = JSONArray(l.map { x ->
        JSONObject().put("cle", x.cle).put("nom", x.nom).put("carres", x.carres).put("indicatif", x.indicatif).put("profil", x.profil).put("actif", x.actif)
            .put("elements", JSONArray(x.elements.map { JSONArray(listOf(it.key, it.value)) }))
    }).toString(1)

    fun lit(texte: String): List<Lieu> = runCatching {
        val a = JSONArray(texte)
        (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val el = LinkedHashMap<String, String>()
            o.optJSONArray("elements")?.let { e -> for (k in 0 until e.length()) e.optJSONArray(k)?.let { p -> el[p.optString(0)] = p.optString(1) } }
            val cle = o.optString("cle"); val carres = o.optString("carres")
            if (cle.isEmpty() || carres.isEmpty()) null
            else Lieu(cle, o.optString("nom"), carres, o.optString("indicatif"), o.optString("profil"), o.optBoolean("actif", true), el)
        }
    }.getOrDefault(emptyList())
}

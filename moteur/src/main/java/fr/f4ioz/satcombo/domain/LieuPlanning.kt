/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.domain

import fr.f4ioz.satcombo.data.Observer
import fr.f4ioz.satcombo.location.Maidenhead
import fr.f4ioz.satcombo.plateforme.Stockage
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * A place the planning is computed for: the usual station (the settings'
 * place, never stored here) or another one — a trip, a holiday. Pure data:
 * choosing a place changes nothing in the settings.
 */
class LieuPlanning(val nom: String, val locator: String, val latDeg: Double, val lonDeg: Double, val altM: Double) {
    /** The observer the passes are computed for. */
    val observer: Observer get() = Observer(latDeg, lonDeg, altM, locator)

    /** « Vacances (JN18FS) », or just the locator when the place has no name of its own. */
    val etiquette: String get() = etiquette(nom, locator)

    companion object {
        fun etiquette(nom: String, locator: String): String =
            if (nom.isBlank() || nom.trim().equals(locator, ignoreCase = true)) locator else "${nom.trim()} ($locator)"
    }
}

/** Building and checking the places; the notebook of the saved ones. */
object LieuxPlanning {

    /** From a 4 or 6 character Maidenhead locator (centre of the square); null if it is not one. */
    fun depuisLocator(texte: String, nom: String = "", altM: Double = 0.0): LieuPlanning? {
        val loc = texte.trim().uppercase(Locale.ROOT)
        val (lat, lon) = Maidenhead.toLatLon(loc) ?: return null
        if (!altOk(altM)) return null
        return LieuPlanning(nom.trim(), loc, lat, lon, altM)
    }

    /** From a latitude and a longitude in degrees (north and east positive); null if out of range. */
    fun depuisLatLon(lat: Double, lon: Double, nom: String = "", altM: Double = 0.0): LieuPlanning? {
        if (lat.isNaN() || lon.isNaN() || lat !in -90.0..90.0 || lon !in -180.0..180.0 || !altOk(altM)) return null
        return LieuPlanning(nom.trim(), Maidenhead.fromLatLon(lat, lon), lat, lon, altM)
    }

    /** True when none of the fields names a place (then the usual station is meant). */
    fun vide(loc: String?, lat: String?, lon: String?): Boolean = loc.isNullOrBlank() && lat.isNullOrBlank() && lon.isNullOrBlank()

    /**
     * A place from what a form gives: a locator, or a latitude and a longitude (a locator that
     * comes with them is kept as the place's label); [alt] empty means [altDefaut] (the usual
     * station's altitude). Null when something typed is not valid.
     */
    fun depuisChamps(loc: String?, lat: String?, lon: String?, alt: String?, nom: String?, altDefaut: Double = 0.0): LieuPlanning? {
        val a = if (alt.isNullOrBlank()) altDefaut else nombre(alt) ?: return null
        val n = nom.orEmpty()
        if (!lat.isNullOrBlank() || !lon.isNullOrBlank()) {
            val la = nombre(lat) ?: return null
            val lo = nombre(lon) ?: return null
            val l = depuisLatLon(la, lo, n, a) ?: return null
            val loc2 = loc?.trim()?.uppercase(Locale.ROOT)?.takeIf { it.isNotEmpty() && Maidenhead.toLatLon(it) != null }
            return if (loc2 != null) LieuPlanning(l.nom, loc2, l.latDeg, l.lonDeg, l.altM) else l
        }
        return depuisLocator(loc.orEmpty(), n, a)
    }

    /** How the place is chosen in the screen or page. */
    enum class Choix { HABITUEL, ENREGISTRE, LOCATOR, LATLON }

    /**
     * The place for a choice: null for the usual station ([Choix.HABITUEL], always valid) or when the
     * fields do not make a valid place — the caller tells the two apart by the choice.
     * [nomEnregistre]: the saved place picked ([Choix.ENREGISTRE]); an altitude typed overrides its own.
     */
    fun resout(choix: Choix, carnet: Carnet, nomEnregistre: String, loc: String, lat: String, lon: String, alt: String,
               nom: String, altDefaut: Double): LieuPlanning? = when (choix) {
        Choix.HABITUEL -> null
        Choix.ENREGISTRE -> carnet.trouve(nomEnregistre)?.let { l ->
            if (alt.isBlank()) l else nombre(alt)?.let { a -> if (altOk(a)) LieuPlanning(l.nom, l.locator, l.latDeg, l.lonDeg, a) else null }
        }
        Choix.LOCATOR -> depuisChamps(loc, null, null, alt, nom, altDefaut)
        Choix.LATLON -> depuisChamps(null, lat, lon, alt, nom, altDefaut)
    }

    /** A number typed with a comma or a point; null when it is not one. */
    fun nombre(s: String?): Double? = s?.trim()?.replace(',', '.')?.toDoubleOrNull()?.takeIf { !it.isNaN() && !it.isInfinite() }

    private fun altOk(a: Double) = !a.isNaN() && a in -500.0..9000.0

    /** True when [lieu] is the usual station: the same locator, or within about 500 m of it. */
    fun estHabituel(lieu: LieuPlanning, qth: Observer, qthLocator: String): Boolean =
        lieu.locator.equals(qthLocator.trim(), ignoreCase = true) ||
            (Math.abs(lieu.latDeg - qth.latDeg) < 0.005 && Math.abs(lieu.lonDeg - qth.lonDeg) < 0.005)

    // ------------------------------------------------------------ the notebook

    const val CLE = "planning_lieux"
    const val MAX = 50

    /** The named places kept on the device (a JSON list in a [Stockage]). Immutable: each change returns a new notebook. */
    class Carnet(val lieux: List<LieuPlanning> = emptyList()) {
        private fun idem(a: String, b: String) = a.trim().equals(b.trim(), ignoreCase = true)

        fun trouve(nom: String): LieuPlanning? = lieux.firstOrNull { idem(it.nom, nom) }

        /** Adds [l] (it needs a name), or replaces the place of the same name; null when unnamed or the notebook is full. */
        fun ajoute(l: LieuPlanning): Carnet? {
            if (l.nom.isBlank()) return null
            val sans = lieux.filterNot { idem(it.nom, l.nom) }
            if (sans.size >= MAX) return null
            return Carnet((sans + l).sortedBy { it.nom.lowercase(Locale.ROOT) })
        }

        /** Gives [ancien] the name [nouveau]; null when it is unknown, the new name empty or already another place's. */
        fun renomme(ancien: String, nouveau: String): Carnet? {
            val l = trouve(ancien) ?: return null
            if (nouveau.isBlank()) return null
            if (!idem(ancien, nouveau) && trouve(nouveau) != null) return null
            return Carnet((lieux - l + LieuPlanning(nouveau.trim(), l.locator, l.latDeg, l.lonDeg, l.altM)).sortedBy { it.nom.lowercase(Locale.ROOT) })
        }

        fun supprime(nom: String): Carnet = Carnet(lieux.filterNot { idem(it.nom, nom) })

        fun json(): String = JSONArray(lieux.map {
            JSONObject().put("nom", it.nom).put("loc", it.locator).put("lat", it.latDeg).put("lon", it.lonDeg).put("alt", it.altM)
        }).toString()

        companion object {
            /** Reads what [json] wrote; anything unreadable gives an empty notebook (or skips the bad entry). */
            fun depuisJson(s: String?): Carnet {
                if (s.isNullOrBlank()) return Carnet()
                return runCatching {
                    val a = JSONArray(s)
                    Carnet((0 until a.length()).mapNotNull { k ->
                        val o = a.optJSONObject(k) ?: return@mapNotNull null
                        val nom = o.optString("nom").trim()
                        if (nom.isEmpty()) null
                        else depuisLatLon(o.optDouble("lat", Double.NaN), o.optDouble("lon", Double.NaN), nom, o.optDouble("alt", 0.0))
                            ?.let { l -> LieuPlanning(nom, o.optString("loc").ifBlank { l.locator }, l.latDeg, l.lonDeg, l.altM) }
                    }.take(MAX))
                }.getOrDefault(Carnet())
            }

            fun charge(s: Stockage): Carnet = depuisJson(s.getString(CLE, null))
        }
    }

    fun enregistre(s: Stockage, c: Carnet) { s.edit().putString(CLE, c.json()).apply() }
}

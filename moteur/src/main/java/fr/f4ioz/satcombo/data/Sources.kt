/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.data

import fr.f4ioz.satcombo.plateforme.Stockage
import fr.f4ioz.satcombo.i18n.t

/** A selectable GP/TLE source. */
data class TleSource(val id: String, val label: String, val url: String)

object Sources {
    /**
     * All sources now use GP data in OMM JSON. CelesTrak exhausted 5-digit
     * catalog numbers (2026-07-11): new objects (100000+) are not published as
     * TLE at all, so JSON is the only future-proof format.
     * AMSAT publishes its own curated GP bulletin (with AMSAT_NAME designators).
     */
    // Computed so the localizable labels follow the active app language.
    val DE_BASE get() = listOf(
        TleSource("amsat_gp", t("src_amsat_gp"),
            "https://newark192.amsat.org/gpdata/current/daily-bulletin.json"),
        // The satellites sending pictures (SSTV, SSDV), most not in AMSAT's
        // bulletin: asked one by one ([SatellitesImages]), no address of its own.
        TleSource(IMAGES, t("src_images"), ""),
        TleSource("amateur", "Celestrak Amateur",
            "https://celestrak.org/NORAD/elements/gp.php?GROUP=amateur&FORMAT=json"),
        TleSource("stations", "Celestrak Stations (ISS)",
            "https://celestrak.org/NORAD/elements/gp.php?GROUP=stations&FORMAT=json"),
        TleSource("visual", "Celestrak Visual",
            "https://celestrak.org/NORAD/elements/gp.php?GROUP=visual&FORMAT=json"),
        TleSource("weather", t("src_weather"),
            "https://celestrak.org/NORAD/elements/gp.php?GROUP=weather&FORMAT=json"),
        TleSource("cubesat", "Celestrak CubeSat",
            "https://celestrak.org/NORAD/elements/gp.php?GROUP=cubesat&FORMAT=json"),
        // Every satellite SatNOGS follows (~1700), as TLE in JSON: read by
        // TleRepository.parse. On the SatMe GP server, the same, as OMM.
        TleSource(SATNOGS, t("src_satnogs"), "https://db.satnogs.org/api/tle/?format=json"),
    )
    /**
     * The groups the SatMe GP server offers beyond these (its /gp/index.json: « osc », « supgp_iss »…), kept
     * by the station: sources of their own, asked from the server only (no address of their own).
     */
    @Volatile var duServeur: List<TleSource> = emptyList()
    val ALL get() = DE_BASE + duServeur

    /** The server's group ids the base sources already cover (AMSAT's two files, CelesTrak's groups). */
    private val GROUPES_CONNUS = setOf("amsat", "amsat_tle", "amateur", "stations", "visual", "weather", "cubesat", SATNOGS_ID, IMAGES_ID)
    private const val SATNOGS_ID = "satnogs"
    private const val IMAGES_ID = "images"

    /** The extra groups of a server's index (`{"groupes":[{"id","nom",…}]}`): those no base source covers. */
    fun groupesDuServeur(index: String): List<TleSource> = runCatching {
        val g = org.json.JSONObject(index).getJSONArray("groupes")
        (0 until g.length()).map { g.getJSONObject(it) }
            .filter { it.optString("id").matches(Regex("[a-z0-9_]{1,40}")) && it.getString("id") !in GROUPES_CONNUS }
            .map { TleSource(it.getString("id"), it.optString("nom", it.getString("id")) + " (" + it.optInt("nombre") + ")", "") }
    }.getOrDefault(emptyList())

    /** A source only the server can give (a group of its own, not one of the base). */
    fun surServeurSeul(s: TleSource) = s.url.isEmpty() && s.id != IMAGES && ':' !in s.id
    const val SATNOGS = "satnogs"
    const val IMAGES = "images"

    /** One satellite from SatNOGS DB, rather than its whole list. */
    fun satnogsNumero(catnum: Int) = "https://db.satnogs.org/api/tle/?norad_cat_id=$catnum&format=json"
    // AMSAT only by default: one small curated download → much faster first
    // startup. Users can enable the Celestrak groups in Settings → Sources.
    val DEFAULT_IDS = setOf("amsat_gp")
    fun byIds(ids: Set<String>) = ALL.filter { it.id in ids }

    /**
     * AMSAT's TLE bulletin, read along with its JSON one: the JSON carried
     * ISS elements nine days old (23/09) while the TLE file had those of the
     * day (02/10) — five minutes off on the ISS. Same satellites, same names.
     */
    val AMSAT_TLE = TleSource("amsat_tle", "AMSAT (TLE)", "https://www.amsat.org/tle/current/nasabare.txt")

    /** What to download for [ids]: the sources, AMSAT's TLE with its JSON, each picture satellite on its own. */
    fun aTelecharger(ids: Set<String>): List<TleSource> =
        byIds(ids).flatMap {
            when (it.id) {
                "amsat_gp" -> listOf(it, AMSAT_TLE)
                IMAGES -> SatellitesImages.sources()
                else -> listOf(it)
            }
        }
}

/** Persists the user's enabled TLE source ids. */
class SourcesStore(private val prefs: Stockage) {
    private val key = "enabled_ids"

    fun load(): Set<String> =
        prefs.getStringSet(key, Sources.DEFAULT_IDS)?.takeIf { it.isNotEmpty() }
            ?: Sources.DEFAULT_IDS

    fun save(ids: Set<String>) {
        prefs.edit().putStringSet(key, ids.ifEmpty { Sources.DEFAULT_IDS }).apply()
    }
}

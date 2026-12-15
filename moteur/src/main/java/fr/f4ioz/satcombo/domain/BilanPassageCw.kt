/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.domain

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The CW pass's summary, read after the pass or on demand: my messages, how many came back as an echo (and how), the stations heard,
 * the contacts noted, and the likely cause in plain words (« pas d'écho : montée, niveau ou pointage », « écho faible »…).
 * Pure and read only, like [BilanPassageFt]: it is given what happened and writes nothing.
 */
object BilanPassageCw {
    /** One message: [simule] went nowhere; [echoRecu] null when its echo was not measured (no sound of the downlink). */
    data class Emission(val tMs: Long, val texte: String, val simule: Boolean, val echoRecu: Boolean?, val echoDb: Double? = null, val decalageHz: Double? = null)

    data class Station(val indicatif: String, val snr: Int, val wpm: Int)

    data class Bilan(
        val sat: String, val debutMs: Long, val finMs: Long,
        val emissions: Int, val simulees: Int, val mesurees: Int, val echos: Int, val echosFaibles: Int, val echosDecales: Int,
        val dbMoyen: Int?, val stations: List<Station>, val qsos: List<String>, val causes: List<String>,
    )

    /** Under this (dB) an echo is weak. */
    const val FAIBLE_DB = 10.0
    /** Farther than this (Hz) from my note, an echo says the uplink is off. */
    const val DECALAGE_MAX_HZ = 100.0

    fun bilan(sat: String, debutMs: Long, finMs: Long, emissions: List<Emission>, stations: List<Station>, qsos: List<String>): Bilan {
        val reelles = emissions.filter { !it.simule }
        val simulees = emissions.size - reelles.size
        val mesurees = reelles.filter { it.echoRecu != null }
        val recus = mesurees.filter { it.echoRecu == true }
        val faibles = recus.count { (it.echoDb ?: 0.0) < FAIBLE_DB }
        val decales = recus.count { abs(it.decalageHz ?: 0.0) > DECALAGE_MAX_HZ }
        val causes = ArrayList<String>()
        val n = mesurees.size; val e = recus.size
        when {
            reelles.isEmpty() && simulees > 0 -> causes += "Seulement des messages simulés : rien n'est parti au poste."
            reelles.isEmpty() -> causes += "Aucun message CW envoyé ce passage."
            n == 0 -> causes += "Écho non mesuré : pas de son de la descente pendant tes messages."
            e == 0 -> causes += "Pas d'écho : montée, niveau ou pointage."
            e * 2 < n -> causes += "Écho irrégulier ($e sur $n) : niveau, pointage ou Doppler de la montée."
        }
        if (e > 0 && faibles * 2 >= e) causes += "Écho faible : puissance ou pointage."
        if (e > 0 && decales * 3 >= e) causes += "Écho décalé de plus de ${DECALAGE_MAX_HZ.roundToInt()} Hz de ta note : aligner la montée."
        if (causes.isEmpty()) causes += "Rien d'anormal : tes messages reviennent bien."
        val db = recus.mapNotNull { it.echoDb }.takeIf { it.isNotEmpty() }?.average()?.roundToInt()
        return Bilan(sat, debutMs, finMs, reelles.size, simulees, n, e, faibles, decales, db,
            stations.sortedWith(compareByDescending<Station> { it.snr }.thenBy { it.indicatif }), qsos.distinct(), causes)
    }

    /** True when the cause is « nothing wrong » (the page colours it). */
    fun estNormal(cause: String) = cause.startsWith("Rien d'anormal")

    fun json(b: Bilan): JSONObject = JSONObject().put("ok", true)
        .put("sat", b.sat).put("debutMs", b.debutMs).put("finMs", b.finMs)
        .put("emissions", b.emissions).put("simulees", b.simulees).put("mesurees", b.mesurees).put("echos", b.echos)
        .put("echosFaibles", b.echosFaibles).put("echosDecales", b.echosDecales).put("dbMoyen", b.dbMoyen ?: JSONObject.NULL)
        .put("stations", JSONArray(b.stations.map { JSONObject().put("c", it.indicatif).put("snr", it.snr).put("wpm", it.wpm) }))
        .put("qsos", JSONArray(b.qsos))
        .put("causes", JSONArray(b.causes.map { JSONObject().put("texte", it).put("ok", estNormal(it)) }))
}

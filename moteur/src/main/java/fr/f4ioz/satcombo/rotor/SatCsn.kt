/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.rotor

import org.json.JSONObject

/**
 * The S.A.T. of CSN Technologies (Self-contained Antenna Tracker): a box with WiFi and a web page that drives a Yaesu G-5400, G-5500 or
 * G-5600 (or PSTRotator) and an Icom radio, and tracks a satellite by itself. What its manual (csntechnologies.net/sat/manual3) says
 * of it, and what is used here:
 *
 * - the rotor: its simple Hamlib server, TCP **4533** (also honoured on 4532): `P az el` to aim, `p` to read: the usual [RotctldRotor];
 * - its state: `GET http://rotator.local/track` (a JSON object; at most once every 3 s): [lis];
 * - its own tracking (`mode` 1): while it tracks, SatMe must not aim the same mast ([conflit]).
 *
 * Nothing else of its API is used (the manual says its command list is still being written).
 */
object SatCsn {
    /** The name the box announces on the network (the manual's examples), until the operator types an address. */
    const val HOTE_DEFAUT = "rotator.local"
    const val PORT_ROTOR = 4533
    /** Its `/track` is asked at most this often (ms): « so as not to overload the SAT ». */
    const val INTERVALLE_MS = 3_000L

    /** What `/track` says that matters here. Booleans are the manual's: 1 yes and -1 no (rotEnable: -1 enabled, 1 disabled). */
    data class Etat(
        /** `mode` 1: the box tracks a satellite by itself (0: idle). */
        val suitSeul: Boolean,
        val az: Double?, val el: Double?,
        /** The mast is enabled on the box (`rotEnable` -1). */
        val rotorActif: Boolean?,
        /** The box tracks in continuous mode (`continuous` 1). */
        val continu: Boolean?,
        val satNom: String, val satAz: Double?, val satEl: Double?,
        val dansAosS: Int?, val dansLosS: Int?,
        val message: String, val popup: String,
    )

    /** `/track`'s JSON as an [Etat]; null when it is not that. */
    fun lis(json: String): Etat? = runCatching {
        val o = JSONObject(json)
        if (!o.has("mode") || !o.has("az")) return null
        fun d(k: String) = if (o.has(k) && !o.isNull(k)) o.optDouble(k).takeIf { it.isFinite() } else null
        fun b(k: String, vrai: Int) = if (o.has(k) && !o.isNull(k)) o.optInt(k) == vrai else null
        fun i(k: String) = if (o.has(k) && !o.isNull(k)) o.optInt(k, Int.MIN_VALUE).takeIf { it != Int.MIN_VALUE } else null
        Etat(
            suitSeul = o.optInt("mode", 0) == 1, az = d("az"), el = d("el"),
            rotorActif = b("rotEnable", -1), continu = b("continuous", 1),
            satNom = o.optString("satName", ""), satAz = d("satAZ"), satEl = d("satEL"),
            dansAosS = i("ttaos"), dansLosS = i("ttlos"),
            message = o.optString("msg", ""), popup = o.optString("popup", ""))
    }.getOrNull()

    /**
     * Why SatMe should not aim the mast now, or null: the box is tracking a satellite by itself, and two programs aiming one mast
     * fight over it (the box moves ahead of the satellite by its tolerance, SatMe moves it back). [vieMs]: how old the state is.
     */
    fun conflit(e: Etat?, vieMs: Long): String? {
        if (e == null || vieMs > 3 * INTERVALLE_MS) return null
        if (!e.suitSeul) return null
        return "le S.A.T. suit déjà " + (e.satNom.ifBlank { "un satellite" }) + " : arrêtez son suivi (page du S.A.T.), ou laissez-le faire et coupez « Suivre le satellite » ici"
    }
}

/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import org.json.JSONArray
import org.json.JSONObject

/**
 * The « Direct » view of the telemetry tab: what a pass brings, counted since its AOS, a scrolling log and
 * two small curves (frames per 5 s, measured offset per 5 s). Fed once a second by [TelemesurePc]'s sampler
 * from counters the decoders keep anyway: no extra work in the decoders' threads.
 * Receive only; nothing here is sent anywhere.
 */
class DirectTlmPc(private val horloge: () -> Long = System::currentTimeMillis) {
    /** Where the followed satellite is and what is tuned (filled by Main from the station). */
    class Contexte(
        val satellite: String = "", val norad: Int = 0,
        val azDeg: Double? = null, val elDeg: Double? = null,
        val aosMs: Long = 0L, val losMs: Long = 0L,
        /** The frequency listened to, Doppler included (Hz); 0: unknown. */
        val rxHz: Long = 0L, val reposHz: Long = 0L,
        val sourceRx: String = "",
    )

    /** The decoders' running totals, all summed. */
    data class Cumuls(val trames: Int = 0, val crcFaux: Int = 0, val ssdv: Int = 0, val voix: Int = 0) {
        operator fun minus(o: Cumuls) = Cumuls(trames - o.trames, crcFaux - o.crcFaux, ssdv - o.ssdv, voix - o.voix)
    }

    class Evenement(val t: Long, val genre: String, val a: String = "", val b: String = "", val c: String = "")

    private val evts = ArrayDeque<Evenement>()
    private val seaux = ArrayDeque<LongArray>() // [bucket start, count, offset*10 sum, offset samples]
    private var passe = ""
    private var base = Cumuls()
    private var prec = Cumuls()
    @Volatile var debutPasseMs = 0L; private set
    @Volatile var derniereActiviteMs = 0L; private set

    @Synchronized fun evenement(genre: String, a: String = "", b: String = "", c: String = "", t: Long = horloge()) {
        evts.addFirst(Evenement(t, genre, a, b, c))
        while (evts.size > MAX_EVENEMENTS) evts.removeLast()
    }

    /** Called about once a second. Returns true when a new pass has begun (counters back to zero). */
    @Synchronized
    fun tick(now: Long, ctx: Contexte, c: Cumuls, derniereMs: Long, ecartHz: Double?): Boolean {
        val enVue = (ctx.elDeg ?: -90.0) >= 0.0
        val id = ctx.norad.toString() + ":" + ctx.aosMs
        var neuf = false
        // A new pass: another satellite, or another AOS while the satellite is above the horizon.
        if (id != passe && (enVue || passe.isEmpty() || passe.substringBefore(':') != ctx.norad.toString())) {
            passe = id; base = c; prec = c; debutPasseMs = now; neuf = true
            if (ctx.norad > 0) evenement("passage", ctx.satellite, t = now)
        }
        // A decoder's counters set back to zero (« Effacer »): counted again from there.
        if (c.trames < prec.trames || c.crcFaux < prec.crcFaux || c.ssdv < prec.ssdv || c.voix < prec.voix) {
            base = Cumuls(minOf(base.trames, c.trames), minOf(base.crcFaux, c.crcFaux), minOf(base.ssdv, c.ssdv), minOf(base.voix, c.voix))
            prec = Cumuls(minOf(prec.trames, c.trames), minOf(prec.crcFaux, c.crcFaux), minOf(prec.ssdv, c.ssdv), minOf(prec.voix, c.voix))
        }
        val d = c - prec
        prec = c
        if (derniereMs > derniereActiviteMs) derniereActiviteMs = derniereMs
        val debut = now / SEAU_MS * SEAU_MS
        if (seaux.isEmpty() || seaux.last()[0] != debut) {
            seaux.addLast(longArrayOf(debut, 0, 0, 0))
            while (seaux.size > N_SEAUX) seaux.removeFirst()
        }
        val s = seaux.last()
        s[1] += (d.trames + d.ssdv + d.voix).toLong()
        if (ecartHz != null) { s[2] += Math.round(ecartHz * 10); s[3]++ }
        return neuf
    }

    @Synchronized
    fun json(now: Long, c: Cumuls, doublons: Int): JSONObject {
        val ici = c - base
        val parMinute = seaux.filter { it[0] > now - 60_000L }.sumOf { it[1] }
        val debut = now / SEAU_MS * SEAU_MS - (N_SEAUX - 1) * SEAU_MS
        val courbe = JSONArray(); val ecart = JSONArray()
        for (k in 0 until N_SEAUX) {
            val s = seaux.firstOrNull { it[0] == debut + k * SEAU_MS }
            courbe.put(s?.get(1) ?: 0L)
            ecart.put(if (s != null && s[3] > 0) Math.round(s[2].toDouble() / s[3]) / 10.0 else JSONObject.NULL)
        }
        return JSONObject().put("depuisMs", debutPasseMs)
            .put("compteurs", JSONObject().put("trames", maxOf(0, ici.trames)).put("crcFaux", maxOf(0, ici.crcFaux)).put("ssdv", maxOf(0, ici.ssdv))
                .put("voix", maxOf(0, ici.voix)).put("doublons", doublons).put("parMinute", parMinute))
            .put("courbe", courbe).put("courbeEcart", ecart).put("seauMs", SEAU_MS)
            .put("journal", JSONArray(evts.take(60).map { JSONObject().put("t", it.t).put("k", it.genre).put("a", it.a).put("b", it.b).put("c", it.c) }))
    }

    companion object {
        const val MAX_EVENEMENTS = 200
        const val SEAU_MS = 5_000L
        /** 60 buckets of 5 s: the last 5 minutes. */
        const val N_SEAUX = 60
    }
}

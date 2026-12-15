/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.cw.skimmer

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * **What the skimmer has heard, counted** — for its statistics page: the last 24 hours, the last 30 days, the total;
 * the most active and the strongest stations; and **the squares** (the 4-character Maidenhead locators) the stations
 * were heard from, as a map.
 *
 * Only the **validated** callsigns count ([note] is called for those). The data stays **on this computer**
 * ([fichier]: `stats-cw.json` in the program's own folder); it is never sent to the site. A locator comes from
 * somewhere ([locator]): an FT8 / FT4 decode of the same call, a card already obtained, the locator the station sent
 * in its own QSO — the source is kept with it ("ft8", "carte", "qso"; "qrz" for a QRZ.com card, which is shown here
 * and never leaves).
 *
 * Bounded: [MAX_STATIONS] calls (the oldest seen leave first), [MAX_JOURS] days of days, 48 hours of hours.
 */
class StatistiquesCw(private val horloge: () -> Long = System::currentTimeMillis) {
    class Fiche(val indicatif: String) {
        var premiereMs = 0L; var derniereMs = 0L; var lectures = 0
        var meilleurDb = -99; var khz = 0.0; var wpm = 0; var pays = ""; var cqs = 0
        var loc = ""; var source = ""
        /** The days (UTC day numbers) it was heard. */
        val jours = java.util.TreeSet<Int>()
    }

    private val fiches = LinkedHashMap<String, Fiche>()
    /** Hour number (UTC) → the calls heard in it. */
    private val heures = java.util.TreeMap<Long, HashSet<String>>()
    private var fichier: File? = null
    private var sale = false
    private var ecritMs = 0L

    @Synchronized fun lie(f: File) {
        fichier = f
        runCatching {
            if (!f.isFile) return
            val o = JSONObject(f.readText(Charsets.UTF_8))
            val a = o.optJSONArray("fiches") ?: JSONArray()
            for (i in 0 until a.length()) a.getJSONObject(i).let { j ->
                val x = Fiche(j.getString("c"))
                x.premiereMs = j.optLong("p"); x.derniereMs = j.optLong("d"); x.lectures = j.optInt("n"); x.meilleurDb = j.optInt("db", -99)
                x.khz = j.optDouble("khz"); x.wpm = j.optInt("w"); x.pays = j.optString("pays"); x.cqs = j.optInt("cq"); x.loc = j.optString("loc"); x.source = j.optString("src")
                j.optJSONArray("j")?.let { jj -> for (k in 0 until jj.length()) x.jours += jj.getInt(k) }
                fiches[x.indicatif] = x
            }
            val h = o.optJSONObject("heures")
            if (h != null) for (k in h.keys()) h.optJSONArray(k)?.let { l -> heures[k.toLong()] = HashSet<String>().also { s -> for (i in 0 until l.length()) s += l.getString(i) } }
        }
    }

    /** A validated station heard: [khz], [snrDb], [wpm], its [pays]; [cq]: it was calling CQ. */
    @Synchronized fun note(indicatif: String, khz: Double, snrDb: Int, wpm: Int, cq: Boolean, pays: String, ms: Long = horloge()) {
        val f = fiches.remove(indicatif) ?: Fiche(indicatif).also { it.premiereMs = ms }
        f.derniereMs = ms; f.lectures++; if (snrDb > f.meilleurDb) f.meilleurDb = snrDb
        f.khz = khz; f.wpm = wpm; if (pays.isNotEmpty()) f.pays = pays; if (cq) f.cqs++
        f.jours += jour(ms)
        fiches[indicatif] = f
        heures.getOrPut(ms / HEURE_MS) { HashSet() } += indicatif
        while (fiches.size > MAX_STATIONS) fiches.remove(fiches.keys.first())
        while (f.jours.size > MAX_JOURS) f.jours.pollFirst()
        while (heures.size > 48) heures.pollFirstEntry()
        sale = true
        ecrisSiTemps()
    }

    /**
     * The square of [indicatif] ([loc]: 4 or 6 characters, kept as 4) from [source]. A square from a decode or the
     * station's own word is kept over a card's; a station already placed by a better source is not moved.
     */
    @Synchronized fun locator(indicatif: String, loc: String, source: String) {
        val c = carre(loc) ?: return
        val f = fiches[indicatif] ?: return
        if (f.loc == c) { if (rang(source) > rang(f.source)) { f.source = source; sale = true }; return }
        if (f.loc.isNotEmpty() && rang(f.source) > rang(source)) return
        f.loc = c; f.source = source; sale = true
    }

    /** The calls heard that have no square yet (to ask the other sources for). */
    @Synchronized fun sansLocator(): List<String> = fiches.values.filter { it.loc.isEmpty() }.map { it.indicatif }

    @Synchronized fun taille(): Int = fiches.size

    /**
     * The page's data. [periode]: "h24", "j30" or "total" for the lists and the squares; the three counts are always given.
     * Squares: each with how many stations and a few of their calls.
     */
    @Synchronized fun json(periode: String = "total", maintenant: Long = horloge()): JSONObject {
        val jourNow = jour(maintenant)
        fun h24(f: Fiche) = maintenant - f.derniereMs < 24 * HEURE_MS
        fun j30(f: Fiche) = f.jours.any { it > jourNow - 30 }
        fun dans(f: Fiche) = when (periode) { "h24" -> h24(f); "j30" -> j30(f); else -> true }
        val toutes = fiches.values
        fun bloc(l: Collection<Fiche>) = JSONObject().put("stations", l.size).put("pays", l.map { it.pays }.filter { it.isNotEmpty() }.toSet().size)
            .put("cq", l.count { it.cqs > 0 }).put("carres", l.mapNotNull { it.loc.ifEmpty { null } }.toSet().size)
        val l24 = toutes.filter(::h24); val l30 = toutes.filter(::j30)
        // Per hour (the last 24, the oldest first) and per day (the last 30).
        val hn = maintenant / HEURE_MS
        val parHeure = JSONArray((hn - 23..hn).map { heures[it]?.size ?: 0 })
        val parJour = JSONArray((jourNow - 29..jourNow).map { d -> toutes.count { d in it.jours } })
        val choisies = toutes.filter(::dans)
        val carres = LinkedHashMap<String, MutableList<Fiche>>()
        for (f in choisies) if (f.loc.isNotEmpty()) carres.getOrPut(f.loc) { ArrayList() } += f
        fun ligne(f: Fiche) = JSONObject().put("call", f.indicatif).put("db", f.meilleurDb).put("n", f.lectures).put("khz", Math.round(f.khz * 10) / 10.0)
            .put("pays", f.pays).put("vu", f.derniereMs).put("loc", f.loc).put("cq", f.cqs)
        return JSONObject().put("periode", periode).put("depuis", toutes.minOfOrNull { it.premiereMs } ?: 0L)
            .put("total", bloc(toutes)).put("h24", bloc(l24)).put("j30", bloc(l30))
            .put("parHeure", parHeure).put("parJour", parJour)
            .put("actifs", JSONArray(choisies.sortedByDescending { it.lectures }.take(TOP).map(::ligne)))
            .put("forts", JSONArray(choisies.sortedByDescending { it.meilleurDb }.take(TOP).map(::ligne)))
            .put("pays", JSONArray(choisies.filter { it.pays.isNotEmpty() }.groupBy { it.pays }.map { (p, l) -> p to l.size }.sortedByDescending { it.second }.take(TOP).map { JSONArray().put(it.first).put(it.second) }))
            .put("carres", JSONArray(carres.map { (c, l) ->
                JSONObject().put("sq", c).put("n", l.size).put("calls", JSONArray(l.sortedByDescending { it.derniereMs }.take(8).map { it.indicatif }))
                    .put("src", JSONArray(l.map { it.source }.toSet()))
            }))
            .put("sansLocator", choisies.count { it.loc.isEmpty() })
    }

    /** Forgets everything (the page's « Remettre à zéro »). */
    @Synchronized fun videTout() { fiches.clear(); heures.clear(); sale = true; ecris() }

    @Synchronized fun ecrisSiTemps() { if (sale && horloge() - ecritMs >= ECRIT_MS) ecris() }

    @Synchronized fun ecris() {
        val f = fichier ?: return
        ecritMs = horloge()
        if (!sale) return
        runCatching {
            val a = JSONArray()
            for (x in fiches.values) a.put(JSONObject().put("c", x.indicatif).put("p", x.premiereMs).put("d", x.derniereMs).put("n", x.lectures).put("db", x.meilleurDb)
                .put("khz", x.khz).put("w", x.wpm).put("pays", x.pays).put("cq", x.cqs).put("loc", x.loc).put("src", x.source).put("j", JSONArray(x.jours.toList())))
            val h = JSONObject(); for ((k, v) in heures) h.put(k.toString(), JSONArray(v.toList()))
            val o = JSONObject().put("version", 1).put("fiches", a).put("heures", h)
            f.parentFile?.mkdirs()
            val tmp = File(f.path + ".tmp"); tmp.writeText(o.toString(), Charsets.UTF_8)
            if (!tmp.renameTo(f)) { f.writeText(o.toString(), Charsets.UTF_8); tmp.delete() }
            sale = false
        }
    }

    private fun jour(ms: Long) = Math.floorDiv(ms, 86_400_000L).toInt()
    /** How much a source is trusted: a decode of the station itself, then its own words, a card of ours, QRZ. */
    private fun rang(s: String) = when (s) { "ft8", "ft4" -> 4; "qso" -> 3; "carte" -> 2; "qrz" -> 1; else -> 0 }

    companion object {
        const val MAX_STATIONS = 20_000; const val MAX_JOURS = 400; const val TOP = 10
        private const val HEURE_MS = 3_600_000L; private const val ECRIT_MS = 60_000L
        /** The 4-character square of [loc] (AA00–RR99), or null. */
        fun carre(loc: String): String? = loc.trim().uppercase().take(4).takeIf { Regex("^[A-R]{2}[0-9]{2}$").matches(it) }
    }
}

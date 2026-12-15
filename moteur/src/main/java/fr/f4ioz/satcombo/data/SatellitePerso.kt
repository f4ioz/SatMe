/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * « Mes satellites »: a satellite the operator adds by hand when the catalogues do not carry it yet, or carry it badly
 * (a satellite just launched, listed under no name, with no transmitter in SatNOGS DB): its elements (a TLE or an OMM pasted,
 * an address, or its number asked of the SatMe GP server) and any number of transmitters. The group « extra » of the GP
 * server brings the same things for everyone ([lisExtra]).
 */
object SatellitePerso {
    /** A transmitter typed by hand; frequencies in Hz, a band (low, high) for a linear transponder. */
    data class Emetteur(
        val nom: String, val dlBas: Long?, val dlHaut: Long?, val ulBas: Long?, val ulHaut: Long?,
        val mode: String?, val ctcss: Double?, val inverse: Boolean,
    )

    /** One satellite: [source] is « elements » (pasted), « url » (an address) or « numero » (the GP server's lookup by number). */
    data class Entree(
        val nom: String, val norad: Int, val source: String, val url: String, val elements: String, val majMs: Long,
        val emetteurs: List<Emetteur>,
    )

    const val MIN_HZ = 1_000_000L
    const val MAX_HZ = 30_000_000_000L

    /** « 145.925 » or « 145,925 » (MHz), or a band « 435.800-436.000 »: Hz; null when it is neither. */
    fun frequence(s: String): Pair<Long, Long>? {
        val t = s.trim().replace(',', '.').replace(" ", "")
        if (t.isEmpty()) return null
        fun hz(x: String): Long? = x.toDoubleOrNull()?.let { Math.round(it * 1_000_000.0) }?.takeIf { it in MIN_HZ..MAX_HZ }
        val i = t.indexOf('-', 1)
        if (i < 0) return hz(t)?.let { it to it }
        val a = hz(t.substring(0, i)) ?: return null; val b = hz(t.substring(i + 1)) ?: return null
        return minOf(a, b) to maxOf(a, b)
    }

    private val MODES = setOf("FM", "USB", "LSB", "CW", "AFSK", "BPSK", "FSK", "GMSK", "AM", "SSTV", "APRS", "LORA", "DIGITAL")

    /**
     * The transmitters typed one per line: « nom ; descente MHz ; montée MHz ; mode ; CTCSS Hz ; inverse », the last four
     * facultative (a band « 435.800-436.000 » for a transponder; « inverse » or « inv » for an inverting one). Returns what was read and
     * what was not (a line, why).
     */
    fun lisEmetteurs(texte: String): Pair<List<Emetteur>, List<String>> {
        val bons = ArrayList<Emetteur>(); val fautes = ArrayList<String>()
        for (ligne in texte.lines()) {
            val l = ligne.trim(); if (l.isEmpty() || l.startsWith("#")) continue
            val c = l.split(';').map { it.trim() }
            val nom = c.getOrNull(0).orEmpty().take(60).replace(Regex("[<>\"]"), "")
            val dlTexte = c.getOrNull(1).orEmpty()
            if (dlTexte.isEmpty()) { fautes += "$l : descente manquante"; continue }
            val dl = frequence(dlTexte)
            if (dl == null) { fautes += "$l : descente illisible (MHz)"; continue }
            val ulTexte = c.getOrNull(2).orEmpty()
            val ul = if (ulTexte.isEmpty()) null else frequence(ulTexte)
            if (ulTexte.isNotEmpty() && ul == null) { fautes += "$l : montée illisible (MHz)"; continue }
            val mode = c.getOrNull(3)?.uppercase()?.takeIf { it.isNotEmpty() }
            if (mode != null && mode !in MODES) { fautes += "$l : mode inconnu ($mode ; ${MODES.sorted().joinToString(" ")})"; continue }
            val ctcss = c.getOrNull(4)?.replace(',', '.')?.toDoubleOrNull()?.takeIf { it in 30.0..300.0 }
            val inv = c.drop(5).any { it.lowercase().startsWith("inv") } || c.getOrNull(4)?.lowercase()?.startsWith("inv") == true
            bons += Emetteur(nom.ifEmpty { "Émetteur" }, dl.first, dl.second, ul?.first, ul?.second, mode, ctcss, inv)
        }
        return bons to fautes
    }

    /** The transmitters back as the lines [lisEmetteurs] reads (the page's box). */
    fun texteEmetteurs(l: List<Emetteur>): String = l.joinToString("\n") { e ->
        fun mhz(x: Long) = java.math.BigDecimal(x).movePointLeft(6).stripTrailingZeros().toPlainString()
        fun f(a: Long?, b: Long?) = if (a == null) "" else if (b == null || a == b) mhz(a) else mhz(a) + "-" + mhz(b)
        listOf(e.nom, f(e.dlBas, e.dlHaut), f(e.ulBas, e.ulHaut), e.mode.orEmpty(), e.ctcss?.let { "%.1f".format(java.util.Locale.US, it) }.orEmpty(), if (e.inverse) "inverse" else "")
            .dropLastWhile { it.isEmpty() }.joinToString(" ; ")
    }

    /** What the program's transmitter list holds for one typed by hand (always « alive »). */
    fun transmitter(e: Emetteur): Transmitter {
        val bande = e.dlBas != e.dlHaut
        val desc = e.nom + (e.ctcss?.let { " (CTCSS ${"%.1f".format(java.util.Locale.US, it)} Hz)" } ?: "")
        return Transmitter(
            description = desc, mode = e.mode, uplinkLowHz = e.ulBas, uplinkHighHz = e.ulHaut, downlinkLowHz = e.dlBas, downlinkHighHz = e.dlHaut,
            invert = e.inverse, alive = true, type = if (bande) "Transponder" else if (e.ulBas != null) "Transceiver" else "Transmitter")
    }

    /** The elements of an entry, its name the one typed; null when there are none usable (or not yet received). */
    fun elements(e: Entree): TleEntry? {
        val l = LectureElements.lis(e.elements)
        val t = l.firstOrNull { it.catalogNumber == e.norad } ?: l.firstOrNull() ?: return null
        return t.copy(name = e.nom.ifBlank { t.name })
    }

    fun json(l: List<Entree>): String = JSONObject().put("version", 1).put("satellites", JSONArray(l.map { e ->
        JSONObject().put("nom", e.nom).put("norad", e.norad).put("source", e.source).put("url", e.url).put("elements", e.elements).put("maj", e.majMs)
            .put("emetteurs", JSONArray(e.emetteurs.map { x ->
                JSONObject().put("nom", x.nom).put("dlBas", x.dlBas ?: JSONObject.NULL).put("dlHaut", x.dlHaut ?: JSONObject.NULL)
                    .put("ulBas", x.ulBas ?: JSONObject.NULL).put("ulHaut", x.ulHaut ?: JSONObject.NULL).put("mode", x.mode ?: JSONObject.NULL)
                    .put("ctcss", x.ctcss ?: JSONObject.NULL).put("inverse", x.inverse)
            }))
    })).toString()

    fun lis(texte: String): List<Entree> = runCatching {
        val a = JSONObject(texte).getJSONArray("satellites")
        (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            fun lng(x: JSONObject, k: String) = if (x.isNull(k)) null else x.optLong(k).takeIf { it > 0 }
            val em = o.optJSONArray("emetteurs")
            Entree(o.optString("nom"), o.optInt("norad"), o.optString("source", "elements"), o.optString("url"), o.optString("elements"), o.optLong("maj"),
                (0 until (em?.length() ?: 0)).mapNotNull { k ->
                    val x = em!!.optJSONObject(k) ?: return@mapNotNull null
                    Emetteur(x.optString("nom"), lng(x, "dlBas"), lng(x, "dlHaut"), lng(x, "ulBas"), lng(x, "ulHaut"),
                        x.optString("mode").takeIf { it.isNotBlank() && it != "null" }, if (x.isNull("ctcss")) null else x.optDouble("ctcss"), x.optBoolean("inverse"))
                }).takeIf { it.norad > 0 }
        }
    }.getOrDefault(emptyList())

    /** The GP server's `extra-emetteurs.json` (version 1: satellites → emetteurs {nom, dl, ul, mode, ctcss, baud, inverse}, Hz). */
    fun lisExtra(json: String): Map<Int, List<Emetteur>> = runCatching {
        val a = JSONObject(json).getJSONArray("satellites")
        val m = HashMap<Int, List<Emetteur>>()
        for (i in 0 until a.length()) {
            val s = a.optJSONObject(i) ?: continue
            val n = s.optInt("norad"); val l = s.optJSONArray("emetteurs") ?: continue
            if (n <= 0) continue
            m[n] = (0 until l.length()).mapNotNull { k ->
                val x = l.optJSONObject(k) ?: return@mapNotNull null
                val dl = x.optLong("dl", 0).takeIf { it > 0 } ?: return@mapNotNull null
                val ul = if (x.isNull("ul")) null else x.optLong("ul", 0).takeIf { it > 0 }
                Emetteur(x.optString("nom", "Émetteur"), dl, dl, ul, ul, x.optString("mode").takeIf { it.isNotBlank() && it != "null" },
                    if (x.isNull("ctcss")) null else x.optDouble("ctcss").takeIf { it.isFinite() }, x.optBoolean("inverse"))
            }
        }
        m
    }.getOrDefault(emptyMap())
}

/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.telemesure.AssemblageSsdv
import org.json.JSONArray
import org.json.JSONObject

/**
 * What « Réception numérique » of the live parts says to the owner's site, built from the journal's own data: the SSDV
 * picture growing ([AssemblageSsdv.Photo]: `direct-ssdv`, the JPEG so far with its figures) and the Codec2 voice messages
 * ([fr.f4ioz.satcombo.telemesure.AssemblageVoix]: `direct-voix`, a WAV made by libcodec2). Pure functions, generic: any
 * receiver of the publication API may take them; nothing here names a site. Names, counts, levels only.
 */
object NumeriqueSitePc {

    /** One digit (0–9) a block row: how much of the row is really received ('0' none, '9' all). */
    fun lignes(vues: BooleanArray?, colonnes: Int, lignes: Int): String {
        if (vues == null || colonnes <= 0 || lignes <= 0 || vues.size < colonnes * lignes) return ""
        val sb = StringBuilder()
        for (r in 0 until minOf(lignes, 256)) {
            var n = 0
            for (c in 0 until colonnes) if (vues[r * colonnes + c]) n++
            sb.append(if (n == colonnes) '9' else if (n == 0) '0' else (1 + n * 8 / colonnes).coerceIn(1, 8).toString())
        }
        return sb.toString()
    }

    /** One 0/1 a packet of 0 until [total] (at most 4096). */
    fun paquets(numeros: Collection<Int>, total: Int): String {
        val n = minOf(total, 4096)
        val s = numeros.toHashSet()
        return buildString { for (i in 0 until n) append(if (i in s) '1' else '0') }
    }

    /**
     * The `meta` of `direct-ssdv` for [ph] as it stands: [apercu] its [AssemblageSsdv.Photo.apercu] (JPEG, MCUs seen, MCU size),
     * [contexte] the reception's words (`mode`, `debit`, `freqHz`, `niveauDb`, `snrDb`, `tele`, `aos`, `los`) as the caller knows them.
     */
    fun metaSsdv(ph: AssemblageSsdv.Photo, mcus: BooleanArray?, mcuTaille: Pair<Int, Int>, contexte: JSONObject?): JSONObject {
        val (total, estime) = ph.totalEstime()
        val heures = ph.heures()
        val dernier = heures.entries.maxByOrNull { e -> e.value.maxOrNull() ?: 0L }?.key
        val cols = if (mcuTaille.first > 0) ph.largeur / mcuTaille.first else 0
        val rows = if (mcuTaille.second > 0) ph.hauteur / mcuTaille.second else 0
        val o = JSONObject().put("sat", ph.satellite).put("indicatif", ph.indicatif).put("cle", ph.id).put("numeroImage", ph.numero)
            .put("recus", ph.recus).put("total", maxOf(total, 1)).put("estime", estime).put("pourcent", ph.pourcent()).put("complete", ph.complete)
            .put("largeur", ph.largeur).put("hauteur", ph.hauteur).put("debut", ph.debut)
            .put("paquets", paquets(heures.keys, total)).put("lignes", lignes(mcus, cols, rows))
        if (dernier != null) o.put("dernierNumero", dernier)
        contexte?.keySet()?.forEach { k -> if (k != "sat") o.put(k, contexte.get(k)) }
        return o
    }

    /** The voice message [m] (an [fr.f4ioz.satcombo.telemesure.AssemblageVoix.Message.json]) as the site's `meta`. */
    fun metaVoix(m: JSONObject): JSONObject = JSONObject().put("nom", m.optString("nom")).put("sat", m.optString("sat")).put("debut", m.optLong("debut"))
        .put("duree", m.optDouble("duree")).put("manquants", m.optJSONArray("manquants")?.length() ?: 0)
        .put("paquets", m.optJSONArray("recus")?.length() ?: 0)

    /** A few « label: value » of the latest decoded telemetry frames ([lecture]: type name → resume), at most [max]. */
    fun tele(lectures: List<Pair<String, String>>, max: Int = 8): JSONArray {
        val a = JSONArray()
        val vus = HashSet<String>()
        for ((l, v) in lectures) if (v.isNotBlank() && vus.add(l) && a.length() < max) a.put(JSONObject().put("l", l.take(30)).put("v", v.take(30)))
        return a
    }
}

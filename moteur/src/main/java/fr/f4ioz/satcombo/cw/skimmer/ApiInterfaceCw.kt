/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.cw.skimmer

import org.json.JSONObject

/**
 * What the skimmer's page asks of the engine beyond the traces, the same for TellusMe and SatMe-PC (each has only
 * to route `GET api/skimmer/stats`, `POST api/skimmer/corrige`… to it): the statistics with their squares, the word
 * corrections and what was learned from them. Everything here stays on this computer.
 */
object ApiInterfaceCw {
    /**
     * The statistics page's data for [periode] ("h24", "j30", "total"). The squares come from [externes] (call →
     * square and where it was read: "ft8", "ft4", "carte", "qrz") and from the stations' own words in their QSOs ("qso").
     */
    fun stats(s: SkimmerCw, periode: String, externes: Map<String, Pair<String, String>> = emptyMap()): JSONObject {
        for ((c, ls) in externes) s.stats.locator(c, ls.first, ls.second)
        for ((c, l) in s.conversations.locators()) s.stats.locator(c, l, "qso")
        val p = if (periode in setOf("h24", "j30", "total")) periode else "total"
        return s.stats.json(p).put("ok", true)
    }

    /** The last [n] overs heard in the conversations, the newest last, each with its words (confidence, what they were read as, mended by hand). */
    fun tours(s: SkimmerCw, n: Int = 14): JSONObject {
        val l = s.conversations.toutes().flatMap { q -> q.tours.map { it to q.id } }.sortedBy { it.first.finMs }.takeLast(n)
        return JSONObject().put("ok", true).put("tours", org.json.JSONArray(l.map { (t, q) -> t.json().put("qso", q) }))
    }

    /**
     * The operator mended word [index] of over [tour] into [bon]. [retiens]: also remember it on this computer
     * ([CorrectionsCw.apprends]); otherwise it only changes that over.
     */
    fun corrige(s: SkimmerCw, tour: Int, index: Int, bon: String, retiens: Boolean): JSONObject {
        val t = s.conversations.corrigeMot(tour, index, bon) ?: return JSONObject().put("ok", false).put("erreur", "mot introuvable (la conversation a peut-être été oubliée)")
        val m = t.mots[index]
        var appris = false
        if (retiens && m.lu.isNotEmpty()) {
            val ctx = t.mots.joinToString(" ") { it.texte }
            appris = s.corrections.apprends(m.lu, m.texte, t.hz.toInt(), t.wpm, t.niveauDb.toInt(), t.mots.getOrNull(index)?.conf.orEmpty(), ctx)
        }
        return JSONObject().put("ok", true).put("appris", appris).put("texte", m.texte).put("lu", m.lu).put("regles", s.corrections.taille())
    }
}

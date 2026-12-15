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

/**
 * **The stations the skimmer showed**, since it started: each call once,
 * where it was heard, when first and last, the best status it reached (once
 * believed, it was shown and spotted so), how often it was read, what it
 * was mended from and the call it was merged into later, if it was. Read
 * by `GET /api/skimmer/journal` for the developer's comparison with the
 * Reverse Beacon Network ([ComparaisonRbn]: a measure, nothing automatic,
 * nothing sent anywhere). Bounded: the [MAX] calls seen last.
 */
class JournalSkimmer {
    class Entree(val indicatif: String) {
        var khz = 0.0; var premiereMs = 0L; var derniereMs = 0L
        var valide = false; var lectures = 0; var corrigeDe = ""; var fusionneDans = ""
    }

    private val entrees = LinkedHashMap<String, Entree>()

    @Synchronized fun vu(s: SkimmerCw.StationCw, m: Long) {
        val e = entrees.remove(s.indicatif) ?: Entree(s.indicatif).also { it.premiereMs = m }
        e.khz = Math.round(s.hz / 100.0) / 10.0; e.derniereMs = m
        e.valide = e.valide || s.statut == ValidationIndicatifs.Statut.VALIDE
        e.lectures = maxOf(e.lectures, s.lectures); if (s.corrigeDe.isNotEmpty()) e.corrigeDe = s.corrigeDe
        if (e.fusionneDans.isNotEmpty() && s.statut == ValidationIndicatifs.Statut.VALIDE) e.fusionneDans = ""
        entrees[s.indicatif] = e
        while (entrees.size > MAX) entrees.remove(entrees.keys.first())
    }

    /** [v] was merged into [dans]: no station of its own any more. */
    @Synchronized fun fusionne(v: String, dans: String) { entrees[v]?.fusionneDans = dans }

    @Synchronized fun entrees(): List<Entree> = entrees.values.toList()

    @Synchronized fun json(): JSONObject = JSONObject().put("stations", JSONArray(entrees.values.map { e ->
        JSONObject().put("call", e.indicatif).put("khz", e.khz).put("statut", if (e.valide) "VALIDE" else "DOUTEUX").put("premiere", e.premiereMs).put("derniere", e.derniereMs)
            .put("lectures", e.lectures).put("corrigeDe", e.corrigeDe).put("fusionneDans", e.fusionneDans)
    }))

    companion object { const val MAX = 5000 }
}

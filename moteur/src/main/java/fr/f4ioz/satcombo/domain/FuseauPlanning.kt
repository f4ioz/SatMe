/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.domain

import fr.f4ioz.satcombo.plateforme.Stockage
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/**
 * The time zone of the local hours shown by the planning: automatic (the device's)
 * or one picked from the platform's own list. UTC is always shown beside it.
 * Summer/winter changes are java.time's. Changes nothing else (place, settings).
 */
object FuseauPlanning {
    const val CLE = "planning_fuseau"

    /** The region zones of the platform (« Europe/Paris », « Indian/Reunion »…), sorted; no legacy aliases. */
    fun ids(): List<String> = ZoneId.getAvailableZoneIds()
        .filter { '/' in it && !it.startsWith("Etc/") && !it.startsWith("SystemV/") && !it.startsWith("US/") && !it.startsWith("posix") && !it.startsWith("right") }
        .sorted()

    /** The ids that contain [q] (any case, « _ » = space), for a search box. */
    fun filtre(q: String, tous: List<String> = ids()): List<String> {
        val n = q.trim().lowercase(Locale.ROOT).replace(' ', '_')
        return if (n.isEmpty()) tous else tous.filter { it.lowercase(Locale.ROOT).contains(n) }
    }

    /** The zone for a saved choice: blank (automatic) or an unknown id gives [auto]. */
    fun resout(choix: String?, auto: ZoneId): ZoneId =
        choix?.trim()?.takeIf { it.isNotEmpty() }?.let { runCatching { ZoneId.of(it) }.getOrNull() } ?: auto

    /** True when [id] is a zone the platform knows. */
    fun valide(id: String): Boolean = id.isNotBlank() && runCatching { ZoneId.of(id.trim()) }.isSuccess

    /** « UTC+4 », « UTC+5:30 », « UTC » at [ms] in [zone]. */
    fun decalage(zone: ZoneId, ms: Long): String {
        val s = zone.rules.getOffset(Instant.ofEpochMilli(ms)).totalSeconds
        if (s == 0) return "UTC"
        val a = Math.abs(s); val h = a / 3600; val m = a % 3600 / 60
        return "UTC" + (if (s < 0) "-" else "+") + h + (if (m != 0) ":" + String.format(Locale.US, "%02d", m) else "")
    }

    /** « heure locale Europe/Madrid (UTC+2) » as the headers and shared texts say it, at [ms]. */
    fun libelle(zone: ZoneId, ms: Long): String = "heure locale ${zone.id} (${decalage(zone, ms)})"

    fun charge(s: Stockage): String = s.getString(CLE, "").orEmpty()
    /** Keeps the choice (blank = automatic). */
    fun enregistre(s: Stockage, id: String) { s.edit().putString(CLE, id.trim()).apply() }
}

/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.sstv

import org.json.JSONObject
import java.io.File

/**
 * The troubleshooting tool « Zone du numéro »: where the owner framed the
 * slide's number on a picture of a series, kept for that series (the
 * satellite and the series' number, « * » when not known), in the picture's
 * 320-wide coordinates, in a private file. The pictures of the series the
 * patterns do not read are then read on that zone with the numbers learnt
 * there ([Appris], style [style]), under the same strictness — nothing read
 * rather than a wrong number. Never required: without a zone everything
 * works by itself.
 */
class ZonesSstv(private val fichier: File?) {

    data class Zone(val x: Int, val y: Int, val w: Int, val h: Int)

    private val zones = LinkedHashMap<String, Zone>()
    @Volatile private var charge = false

    @Synchronized fun toutes(): Map<String, Zone> { charger(); return LinkedHashMap(zones) }

    /** The zone for [sat] and [serie] (0 unknown): the series' own, else the satellite's « * ». */
    @Synchronized fun pour(sat: String, serie: Int): Pair<String, Zone>? {
        charger()
        for (k in listOf(cle(sat, serie), cle(sat, 0))) zones[k]?.let { return k to it }
        return null
    }

    /** Frames [z] for [sat]/[serie]; false when the rectangle is not a number's size or outside the picture. */
    @Synchronized fun definit(sat: String, serie: Int, z: Zone): Boolean {
        charger()
        if (z.w !in 6..64 || z.h !in 6..32 || z.x < 0 || z.y < 0 || z.x + z.w > 320 || z.y + z.h > 240) return false
        zones[cle(sat, serie)] = z; enregistre(); return true
    }

    @Synchronized fun efface(cle: String): Boolean { charger(); val r = zones.remove(cle) != null; if (r) enregistre(); return r }

    private fun enregistre() {
        val f = fichier ?: return
        val o = JSONObject()
        for ((k, z) in zones) o.put(k, JSONObject().put("x", z.x).put("y", z.y).put("w", z.w).put("h", z.h))
        runCatching { f.parentFile?.mkdirs(); val t = File(f.path + ".tmp"); t.writeText(o.toString()); t.renameTo(f) }
    }

    private fun charger() {
        if (charge) return
        charge = true
        val f = fichier?.takeIf { it.isFile } ?: return
        runCatching {
            val o = JSONObject(f.readText())
            for (k in o.keys()) o.getJSONObject(k).let { zones[k] = Zone(it.getInt("x"), it.getInt("y"), it.getInt("w"), it.getInt("h")) }
        }
    }

    companion object {
        fun cle(sat: String, serie: Int) = sat.uppercase().replace(Regex("[^A-Z0-9]"), "") + ":" + (if (serie > 0) serie.toString() else "*")
        /** The [Appris] style of a zone's numbers. */
        fun style(cle: String) = "z:$cle"
    }
}

/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.horloge

import org.json.JSONObject

/**
 * What may be changed on the clock beyond the display: the display settings (`POST /api/settings`: the keys listed in [CLES], none of
 * the WiFi, MQTT or identity ones — the clock must stay reachable), its icons ([TeleverseIcones]). The original state is saved first
 * ([sauvegarde]) so that « Rétablir » puts it back. Never here: erase, reset, firmware update, sleep, sound, WiFi/MQTT. A restart is
 * a separate gesture ([redemarre]) asked by the operator, never done by itself.
 */
object ReglagesAwtrix {
    /** The settings keys of the API (docs of AWTRIX 3, firmware 0.98): display only. */
    val CLES = setOf(
        "ATIME", "TEFF", "TSPEED", "TCOL", "TMODE", "CHCOL", "CBCOL", "CTCOL", "WD", "WDCA", "WDCI", "BRI", "ABRI", "ATRANS", "CCORRECTION", "CTEMP",
        "TFORMAT", "DFORMAT", "SOM", "CEL", "BLOCKN", "UPPERCASE", "TIME_COL", "DATE_COL", "TEMP_COL", "HUM_COL", "BAT_COL", "SSPEED",
        "TIM", "DAT", "HUM", "TEMP", "BAT", "MATP", "VOL", "OVERLAY",
    )

    /** These apps' switches only count after the clock restarts (the firmware says so). */
    val APRES_REDEMARRAGE = setOf("TIM", "DAT", "HUM", "TEMP", "BAT")

    /** Paths this program never calls (a guard for what is built here): anything that erases, resets, updates, sleeps, plays or reconfigures the network. */
    private val INTERDITS = listOf("/api/erase", "/api/reset", "/api/resetsettings", "/api/doupdate", "/api/update", "/api/sleep", "/api/sound", "/api/rtttl", "/api/power", "/api/reboot")
    fun interdit(chemin: String) = INTERDITS.any { chemin.lowercase().startsWith(it) }

    /** What the dedicated station profile asks of the settings: the clock's own time, date, sensors and battery apps out (SatMe shows its own time and date), six seconds an app, the buzzer silent. */
    val PROFIL_STATION: Map<String, Any> = linkedMapOf("TIM" to false, "DAT" to false, "HUM" to false, "TEMP" to false, "BAT" to false, "ABRI" to true, "ATRANS" to true, "ATIME" to 6, "VOL" to 0)

    class Resultat(val ok: Boolean, val ecrits: Int, val ecarts: List<String>, val redemarrage: List<String>, val erreur: String = "") {
        fun texte(): String = when {
            erreur.isNotEmpty() -> erreur
            ecarts.isNotEmpty() -> "$ecrits réglages écrits, mais pas pris en compte : " + ecarts.joinToString(", ")
            redemarrage.isNotEmpty() -> "$ecrits réglages écrits ; au prochain redémarrage de l'horloge : " + redemarrage.joinToString(", ")
            else -> "$ecrits réglages écrits et relus"
        }
    }

    /** Takes the clock's own apps off the loop now (they stay off after a restart through the switches of [PROFIL_STATION]). Returns null when done, else why not. */
    fun masqueApplicationsNatives(t: TransportAwtrix, base: String): String? = try {
        val corps = org.json.JSONArray(listOf("Time", "Date", "Temperature", "Humidity", "Battery").map { JSONObject().put("name", it).put("show", false) }).toString()
        val code = t.post("$base/api/apps", corps)
        if (code in 200..299) null else "l'horloge a répondu $code"
    } catch (e: Exception) { "injoignable : " + (e.message ?: e.javaClass.simpleName) }

    /** The state to keep before anything is changed: settings, apps, loop, stats. */
    fun sauvegarde(t: TransportAwtrix, base: String, maintenant: Long = System.currentTimeMillis()): JSONObject {
        fun lis(p: String): Any = runCatching { org.json.JSONTokener(t.get("$base$p").orEmpty()).nextValue() }.getOrNull() ?: JSONObject.NULL
        return JSONObject().put("date", maintenant).put("settings", lis("/api/settings")).put("apps", lis("/api/apps")).put("loop", lis("/api/loop")).put("stats", lis("/api/stats"))
    }

    /** True when [avant] holds a usable copy of the settings. */
    fun utilisable(avant: JSONObject?): Boolean = avant?.optJSONObject("settings")?.let { s -> s.length() > 5 && CLES.any { s.has(it) } } == true

    /** Writes [voulu] (keys of [CLES] only), then reads the settings back and says what did not take. */
    fun applique(t: TransportAwtrix, base: String, voulu: Map<String, Any>): Resultat {
        val bons = voulu.filterKeys { it in CLES }
        if (bons.isEmpty()) return Resultat(true, 0, emptyList(), emptyList())
        val corps = JSONObject(); for ((k, v) in bons) corps.put(k, v)
        try {
            val code = t.post("$base/api/settings", corps.toString())
            if (code !in 200..299) return Resultat(false, 0, emptyList(), emptyList(), "l'horloge a répondu $code")
        } catch (e: Exception) { return Resultat(false, 0, emptyList(), emptyList(), "injoignable : " + (e.message ?: e.javaClass.simpleName)) }
        val relu = runCatching { JSONObject(t.get("$base/api/settings").orEmpty()) }.getOrNull()
            ?: return Resultat(false, bons.size, emptyList(), emptyList(), "réglages écrits, mais l'horloge ne les relit pas")
        val ecarts = ArrayList<String>(); val redem = ArrayList<String>()
        for ((k, v) in bons) {
            val lu = relu.opt(k)
            if (egal(v, lu)) { if (k in APRES_REDEMARRAGE) redem += k } else ecarts += "$k (voulu $v, lu ${lu ?: "absent"})"
        }
        return Resultat(ecarts.isEmpty(), bons.size, ecarts, redem)
    }

    /** Puts the saved settings back (the keys of [CLES] only). */
    fun retablit(t: TransportAwtrix, base: String, avant: JSONObject): Resultat {
        val s = avant.optJSONObject("settings") ?: return Resultat(false, 0, emptyList(), emptyList(), "pas de sauvegarde des réglages d'origine")
        val voulu = LinkedHashMap<String, Any>()
        for (k in s.keys()) if (k in CLES) s.opt(k)?.takeIf { it != JSONObject.NULL }?.let { voulu[k] = it }
        return applique(t, base, voulu)
    }

    /** The operator asked for it: the clock restarts (it is reachable again after a few seconds). Returns null when the clock took the order. */
    fun redemarre(t: TransportAwtrix, base: String): String? = try {
        val code = t.post("$base/api/reboot", "")
        if (code in 200..299) null else "l'horloge a répondu $code"
    } catch (e: Exception) { "injoignable : " + (e.message ?: e.javaClass.simpleName) }

    private fun egal(voulu: Any, lu: Any?): Boolean = when {
        lu == null -> false
        voulu is Boolean -> lu == voulu
        voulu is Number && lu is Number -> voulu.toDouble() == lu.toDouble()
        else -> voulu.toString() == lu.toString()
    }
}

/** The mascots' icons put on the clock (its ICONS folder, through the file manager of its web server), the missing ones only. */
object TeleverseIcones {
    /** Returns how many were put, or the reason when it failed. */
    fun assure(t: TransportAwtrix, base: String): Pair<Int, String?> {
        val presents = runCatching {
            val a = org.json.JSONArray(t.get("$base/list?dir=/ICONS").orEmpty())
            (0 until a.length()).map { a.optJSONObject(it)?.optString("name").orEmpty() }.toSet()
        }.getOrNull() ?: return 0 to "la liste des icônes de l'horloge n'est pas lisible"
        var n = 0
        for (s in SpritesHorloge.TOUS) {
            // A file already there is kept only if it reads as a GIF (a damaged one, with bytes before « GIF8 », crashes the clock): the clock's answer unreadable is taken as good.
            if (s.nom + ".gif" in presents && runCatching { t.get("$base/ICONS/" + s.nom + ".gif") }.getOrNull()?.let { !it.startsWith("GIF8") } != true) continue
            try {
                val code = t.envoieFichier("$base/edit", "/ICONS/" + s.nom + ".gif", SpritesHorloge.gif(s))
                if (code !in 200..299) return n to "l'horloge a répondu $code pour ${s.nom}"
                if (runCatching { t.get("$base/ICONS/" + s.nom + ".gif") }.getOrNull()?.let { !it.startsWith("GIF8") } == true) return n to "l'icône ${s.nom} est abîmée sur l'horloge après le dépôt"
                n++
            } catch (e: Exception) { return n to "injoignable : " + (e.message ?: e.javaClass.simpleName) }
        }
        return n to null
    }
}

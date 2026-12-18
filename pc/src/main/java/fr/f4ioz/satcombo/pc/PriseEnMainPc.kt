/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.plateforme.Stockage
import org.json.JSONArray
import org.json.JSONObject

/**
 * « Prise en main complète à distance » (Réglages › Accès à distance): one switch that lets a remote page, logged in by the
 * remote access password ([AccesDistantPc]), do everything this PC's own page may — the transmit settings, the automations,
 * transmitting over the network, the Pluto's key and paddles, the strip, the clock, the places…
 *
 * - **Switched on from this PC only**, by a click of its own page: never from afar, else anyone could open it to himself.
 *   Switched off from anywhere (the safe direction).
 * - **A password first**: without one, it refuses to switch on; one removed later makes it inactive at once.
 * - **A session always**: a remote request counts as this PC's only with a valid session ([autorise]).
 * - The guards stay: STOP from anyone, the time-outs, the power caps, the dead man of a remote holder (its link lost: cut).
 *
 * The remote addresses seen while it is on are kept a little while, for the band shown on every page.
 */
class PriseEnMainPc(private val stockage: Stockage, private val horloge: () -> Long = System::currentTimeMillis) {

    /** A remote access password is set (the server's [AccesDistantPc.defini]). */
    @Volatile var accesDefini: () -> Boolean = { false }
    /** The demonstration: never opened (its page may be public). */
    @Volatile var demo: () -> Boolean = { ModeDemo.actif }

    /** The switch as stored (on or off), whatever the password. */
    var demandee: Boolean
        get() = stockage.getBoolean(CLE, false)
        private set(v) { stockage.edit().putBoolean(CLE, v).apply() }

    /** On, and a password set (a password removed: inactive at once, the switch kept). */
    val active: Boolean get() = demandee && runCatching { accesDefini() }.getOrDefault(false) && !demo()

    private val vus = LinkedHashMap<String, Long>()

    /**
     * Switches it on or off. [ici]: a click of this PC's own page (only it may switch on). Null when done, else why not.
     */
    fun regle(on: Boolean, ici: Boolean): String? {
        if (!on) { demandee = false; synchronized(vus) { vus.clear() }; return null }
        if (!ici) return REFUS_DISTANT
        if (demo()) return REFUS_DEMO
        if (!runCatching { accesDefini() }.getOrDefault(false)) return REFUS_SANS_MDP
        demandee = true
        return null
    }

    /** May this request do what this PC's own page does? [ici]: from this PC; [session]: a remote one logged in by the password. */
    fun autorise(ici: Boolean, session: Boolean): Boolean = ici || (session && active)

    /** A request from [adresse], logged in, while it is on: remembered for the band. */
    fun vu(adresse: String) {
        if (adresse.isBlank()) return
        val t = horloge()
        synchronized(vus) {
            vus.remove(adresse)
            vus[adresse] = t
            while (vus.size > MAX_VUS) vus.remove(vus.keys.first())
        }
    }

    /** The remote addresses seen in the last [VU_MS], the latest last. */
    fun distants(): List<String> {
        val t = horloge()
        return synchronized(vus) { vus.entries.removeIf { t - it.value > VU_MS }; vus.keys.toList() }
    }

    /** What the page and the band read. [ici]: asked from this PC; [vous]: this request is let through by it. */
    fun json(ici: Boolean, vous: Boolean): JSONObject {
        val defini = runCatching { accesDefini() }.getOrDefault(false)
        return JSONObject().put("ok", true).put("active", active).put("demandee", demandee).put("motDePasse", defini)
            .put("ici", ici).put("vous", vous).put("demo", demo())
            .put("distants", JSONArray(if (active) distants() else emptyList<String>()))
    }

    companion object {
        const val CLE = "pc_prise_en_main_distante"
        const val VU_MS = 30_000L
        private const val MAX_VUS = 16
        const val REFUS_DISTANT = "la prise en main complète à distance s'active seulement depuis la page du PC de la station"
        const val REFUS_SANS_MDP = "définis d'abord le mot de passe d'accès à distance (Réglages › Accès à distance)"
        const val REFUS_DEMO = "démonstration : pas de prise en main à distance"

        /**
         * The band on every page while it is on: who is connected from afar, and a button to switch it off (from anywhere).
         * Inert while it is off: it asks every 5 s and shows nothing; a page that may not ask (the login page) stops asking.
         */
        const val BANDE = "<div id=\"satme-pem\" role=\"status\" hidden style=\"position:fixed;right:16px;bottom:30px;z-index:2147483000;" +
            "display:flex;gap:8px;align-items:center;max-width:calc(100vw - 32px);background:#b91c1c;color:#fff;font:600 12px/1.3 system-ui,sans-serif;" +
            "padding:4px 6px 4px 10px;border-radius:6px;box-shadow:0 2px 8px rgba(0,0,0,.35);opacity:.95\">" +
            "<span id=\"satme-pem-t\">Prise en main à distance active</span>" +
            "<button type=\"button\" id=\"satme-pem-x\" style=\"font:inherit;font-weight:500;background:rgba(255,255,255,.18);color:#fff;" +
            "border:1px solid rgba(255,255,255,.5);border-radius:4px;padding:1px 6px;cursor:pointer\">Couper</button></div>" +
            "<script>(function(){var b=document.getElementById('satme-pem'),t=document.getElementById('satme-pem-t'),x=document.getElementById('satme-pem-x'),fin=false;" +
            "function lit(){if(fin)return;fetch('/api/prise-en-main').then(function(r){if(!r.ok){fin=true;return null;}return r.json();}).then(function(j){if(!j)return;" +
            "if(!j.active){b.hidden=true;return;}var d=j.distants||[];" +
            "t.textContent='Prise en main à distance active'+(j.ici?'':' (cette page est à distance)')+' — '+(d.length?'connecté'+(d.length>1?'s':'')+' : '+d.join(', '):'aucun appareil distant en ce moment');" +
            "b.hidden=false;}).catch(function(){});}" +
            "x.onclick=function(){fetch('/api/prise-en-main?actif=0',{method:'POST'}).then(lit).catch(function(){});};" +
            "lit();setInterval(lit,5000);})();</script>"

        /**
         * Why a setting asked from afar would switch a guard off, or null: [sansZero] keys may not be emptied nor set to zero or
         * less (a limit removed), [sansArret] boxes may not be unticked.
         */
        fun refusGardeFou(q: Map<String, String>, sansZero: List<String> = emptyList(), sansArret: List<String> = emptyList()): String? {
            for (k in sansArret) if (k in q && q[k] != "1") return "à distance, un garde-fou ne se désactive pas ($k) : sur le PC de la station"
            for (k in sansZero) q[k]?.let { v ->
                val n = v.trim().replace(',', '.').toDoubleOrNull()
                if (n == null || n <= 0.0) return "à distance, une limite ne s'enlève pas ni ne se met à zéro ($k) : sur le PC de la station"
            }
            return null
        }

        /** [html] with the band right after `<body…>` (unchanged without a body). */
        fun bandeau(html: String): String {
            if (html.contains("id=\"satme-pem\"")) return html
            val m = Regex("<body[^>]*>", RegexOption.IGNORE_CASE).find(html) ?: return html
            return html.substring(0, m.range.last + 1) + BANDE + html.substring(m.range.last + 1)
        }

        fun bandeau(octets: ByteArray): ByteArray = bandeau(String(octets, Charsets.UTF_8)).toByteArray(Charsets.UTF_8)
    }
}

/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import org.json.JSONObject
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

/**
 * TellusMe over its HTTP API (default http://127.0.0.1:8093), for the box's TellusMe profile.
 * Only four calls exist here: read the dial (`/api/etat`), read the page focus (`/api/focus`), tune (`/api/accorde`)
 * and set the mode (`/api/mode`): receive side. No call can arm or transmit. Reads are cached and refreshed in
 * the background, so the box's loop never waits for the network.
 */
class ClientTellusBoitier(private val base: () -> String, private val lecteur: ((String) -> String?)? = null, private val envoyeur: ((String, String) -> String?)? = null) : MondeTellus {
    private val http = HttpClient.newBuilder().connectTimeout(Duration.ofMillis(600)).build()
    @Volatile private var etatCache: MondeTellus.Etat? = null
    @Volatile private var focusCache: Pair<Boolean, Long>? = null
    @Volatile private var plan: Map<String, Long> = emptyMap()
    @Volatile private var dernierEtat = 0L
    @Volatile private var dernierFocus = 0L
    @Volatile private var dernierPlan = 0L
    private val fil = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "satme-boitier-tellus").apply { isDaemon = true } }

    private fun get(chemin: String): String? = lecteur?.invoke(chemin) ?: runCatching {
        val r = http.send(HttpRequest.newBuilder(URI.create(base().trimEnd('/') + chemin)).timeout(Duration.ofMillis(900)).GET().build(), HttpResponse.BodyHandlers.ofString())
        r.body().takeIf { r.statusCode() == 200 }
    }.getOrNull()

    private fun post(chemin: String, corps: String): JSONObject? = (envoyeur?.invoke(chemin, corps) ?: runCatching {
        val r = http.send(HttpRequest.newBuilder(URI.create(base().trimEnd('/') + chemin)).timeout(Duration.ofMillis(1500))
            .header("Content-Type", "application/x-www-form-urlencoded").POST(HttpRequest.BodyPublishers.ofString(corps)).build(), HttpResponse.BodyHandlers.ofString())
        r.body().takeIf { r.statusCode() == 200 }
    }.getOrNull())?.let { runCatching { JSONObject(it) }.getOrNull() }

    private fun rafraichit(derniere: () -> Long, pose: (Long) -> Unit, travail: () -> Unit, periodeMs: Long) {
        val t = System.currentTimeMillis()
        if (t - derniere() < periodeMs) return
        pose(t)
        fil.execute { runCatching(travail) }
    }

    override fun etat(): MondeTellus.Etat? {
        rafraichit({ dernierEtat }, { dernierEtat = it }, {
            etatCache = get("/api/etat")?.let { JSONObject(it) }?.let { j ->
                MondeTellus.Etat(j.optLong("hz"), j.optString("mode"), j.optString("bande"),
                    j.optJSONArray("modes")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList(),
                    j.optJSONArray("bandes")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList(), j.optBoolean("connecte", true))
            }
        }, 500)
        return etatCache
    }

    override fun focus(): Pair<Boolean, Long>? {
        rafraichit({ dernierFocus }, { dernierFocus = it }, {
            focusCache = get("/api/focus")?.let { JSONObject(it) }?.let { j ->
                (j.optBoolean("focus") && j.optLong("age_ms", 99_999) < 6000) to (System.currentTimeMillis() - j.optLong("age_ms", 0))
            }
        }, 400)
        return focusCache
    }

    override fun carte(id: String): Boolean = id in setOf("c-spectre", "c-skimmer", "c-num", "c-sstv") && post("/api/boitier/ordre", "carte=$id")?.optBoolean("ok") == true

    @Volatile private var indicatifCache: String? = null
    @Volatile private var dernierIndicatif = 0L
    private fun traces(): org.json.JSONArray? = get("/api/skimmer")?.let { runCatching { JSONObject(it).optJSONArray("traces") }.getOrNull() }

    override fun indicatifActif(): String? {
        rafraichit({ dernierIndicatif }, { dernierIndicatif = it }, {
            indicatifCache = traces()?.let { a -> (0 until a.length()).map { a.getJSONObject(it) }.filter { it.optString("call").isNotEmpty() }.maxByOrNull { it.optInt("snr") }?.optString("call") }
        }, 2000)
        return indicatifCache
    }

    /** The strongest trace is chosen for fine decoding: `/api/skimmer/choisis` only reads, it never tunes nor transmits. */
    override fun traceSkimmer(): Boolean {
        val a = traces() ?: return false
        val t = (0 until a.length()).map { a.getJSONObject(it) }.maxByOrNull { it.optInt("snr") } ?: return false
        return post("/api/skimmer/choisis", "id=" + t.getInt("id"))?.optBoolean("ok") == true
    }

    override fun accorde(hz: Long) = post("/api/accorde", "hz=$hz")?.optBoolean("ok") == true
    override fun regleMode(mode: String) = post("/api/mode", "m=" + URLEncoder.encode(mode, "UTF-8"))?.optBoolean("ok") == true

    override fun accordBande(nom: String): Long? {
        rafraichit({ dernierPlan }, { dernierPlan = it }, {
            get("/api/plan")?.let { JSONObject(it) }?.optJSONArray("bandes")?.let { a ->
                plan = (0 until a.length()).associate { a.getJSONObject(it).let { b -> b.getString("nom") to b.getLong("accord") } }
            }
        }, 60_000)
        return plan[nom]
    }
}

/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.rotor.SatCsn
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * The state of a S.A.T. (CSN Technologies) read from its `/track` ([SatCsn]) every 3 seconds while the rotor link is a S.A.T.: shown in
 * the rotor's card, and asked before each move so that SatMe does not fight the box when it tracks by itself.
 * Read only: nothing is ever sent to the box here (the moves go over its Hamlib port, [fr.f4ioz.satcombo.rotor.RotctldRotor]).
 */
class SatCsnPc(
    /** The box's address (the rotor's host), or null when the link is not a S.A.T.: then nothing is asked. */
    private val hote: () -> String?,
    private val lit: (String) -> String? = { adresse -> lisHttp(adresse) },
    private val horloge: () -> Long = System::currentTimeMillis,
    demarre: Boolean = true,
) {
    @Volatile private var dernier: SatCsn.Etat? = null
    @Volatile private var dernierMs = 0L
    @Volatile private var erreur = ""

    private val executeur = if (demarre) Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "sat-csn").also { it.isDaemon = true } } else null

    init { executeur?.scheduleWithFixedDelay({ runCatching { tic() } }, 1, SatCsn.INTERVALLE_MS, TimeUnit.MILLISECONDS) }

    /** One reading, if the link is a S.A.T. (the scheduler's, and the tests'). */
    fun tic() {
        val h = hote()?.trim().orEmpty()
        if (h.isEmpty()) { dernier = null; erreur = ""; return }
        val t = lit("http://$h/track")
        if (t == null) { erreur = "le S.A.T. ne répond pas ($h) : son nom rotator.local passe mal sur certains réseaux, essayer son adresse IP"; return }
        val e = SatCsn.lis(t)
        if (e == null) { erreur = "réponse inattendue de $h/track"; return }
        dernier = e; dernierMs = horloge(); erreur = ""
    }

    /** Why not to aim the mast now (the box tracks by itself), or null. */
    fun conflit(): String? = SatCsn.conflit(dernier, horloge() - dernierMs)

    fun json(): JSONObject {
        val actif = !hote().isNullOrBlank()
        val o = JSONObject().put("actif", actif)
        if (!actif) return o
        val e = dernier; val vie = horloge() - dernierMs
        o.put("joignable", e != null && vie <= 3 * SatCsn.INTERVALLE_MS).put("erreur", erreur)
        if (e != null) {
            o.put("vieMs", vie).put("suitSeul", e.suitSeul).put("az", e.az ?: JSONObject.NULL).put("el", e.el ?: JSONObject.NULL)
                .put("retourne", (e.el ?: 0.0) > 90.0).put("rotorActif", e.rotorActif ?: JSONObject.NULL).put("continu", e.continu ?: JSONObject.NULL)
                .put("satNom", e.satNom).put("satAz", e.satAz ?: JSONObject.NULL).put("satEl", e.satEl ?: JSONObject.NULL)
                .put("dansAos", e.dansAosS ?: JSONObject.NULL).put("dansLos", e.dansLosS ?: JSONObject.NULL)
                .put("message", e.message).put("popup", e.popup)
        }
        o.put("conflit", conflit() ?: JSONObject.NULL)
        return o
    }

    fun ferme() { executeur?.shutdownNow() }

    companion object {
        /** A GET with a short timeout; null on any failure. */
        fun lisHttp(adresse: String): String? = runCatching {
            val c = URL(adresse).openConnection() as HttpURLConnection
            c.connectTimeout = 2000; c.readTimeout = 2500; c.requestMethod = "GET"
            try { if (c.responseCode == 200) c.inputStream.bufferedReader().use { it.readText() } else null } finally { c.disconnect() }
        }.getOrNull()
    }
}

/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.aprs.AprsEmission
import fr.f4ioz.satcombo.aprs.AprsJeudi
import fr.f4ioz.satcombo.aprs.MessagesAprs
import fr.f4ioz.satcombo.aprs.Paquet
import fr.f4ioz.satcombo.plateforme.Stockage
import org.json.JSONObject

/**
 * Automatic APRS by the ISS digipeater, by its own « APRS automatique » box: unticked at every start, ticked from this PC's own
 * page only (no unlocking step), unticked again by STOP or by the limit of [autoMax] frames. Ticked, and only **while the ISS is up** (above [ELEV_MIN]°), it may:
 *  - answer, once, each numbered message addressed to this station (« ack12 »), as APRS asks;
 *  - send the #APRSThursday check-in (to APRSPH: logged on the net's page, not sent on to the group), once per
 *    Thursday UTC;
 *  - send a status line every [statutMin] minutes of a pass (off unless ticked), [STATUT_PAR_PASSE] times at most.
 * Every frame goes through the way that is there ([envoie]: the KISS radio's guard — valid callsign, the
 * rig on 145.825 MHz — or the IC-9700's PTT guards), at least [ECART_MS] apart; nothing is sent to a
 * station that did not write first, and nothing when the way refuses (the refusal is shown, tried again later).
 */
class AprsAutoPc(
    private val stockage: Stockage,
    private val moi: () -> String,
    private val locator: () -> String,
    private val horloge: () -> Long,
    /** The ISS's elevation now (degrees), null when it cannot be worked out. */
    private val elevationIss: () -> Double?,
    /** The messages heard and sent so far. */
    private val paquets: () -> List<Paquet>,
    /** One frame through the way that is there: (type, addressee, text, numbered); null when sent, else why not. */
    private val envoie: (String, String, String, Boolean) -> String?,
    /** A packet is on the channel now: the satellite is sending (it cannot hear meanwhile), so the frame waits for the next look. */
    private val canalOccupe: () -> Boolean = { false },
) {
    /** The last look found the channel taken and put its frame off. */
    @Volatile var attendCanal = false; private set
    @Volatile var marche = false; private set
    @Volatile var raison = ""; private set
    @Volatile var compte = 0; private set
    @Volatile var dernierRefus = ""; private set
    @Volatile private var depuisMs = 0L
    @Volatile private var dernierEnvoiMs = Long.MIN_VALUE / 2
    @Volatile private var dernierEssaiMs = Long.MIN_VALUE / 2
    @Volatile private var dernierStatutMs = Long.MIN_VALUE / 2
    private var statutsCePasse = 0
    private var passeCle = 0L
    private val accuses = HashSet<String>()
    @Volatile var envoyes: List<String> = emptyList(); private set

    var accuseReception: Boolean
        get() = stockage.getBoolean("pc_aprs_auto_ack", true)
        set(v) { stockage.edit().putBoolean("pc_aprs_auto_ack", v).apply() }
    var checkinJeudi: Boolean
        get() = stockage.getBoolean("pc_aprs_auto_jeudi", false)
        set(v) { stockage.edit().putBoolean("pc_aprs_auto_jeudi", v).apply() }
    var checkinTexte: String
        get() = stockage.getString("pc_aprs_auto_jeudi_texte", "") ?: ""
        set(v) { stockage.edit().putString("pc_aprs_auto_jeudi_texte", v.take(50)).apply() }
    var statutPasse: Boolean
        get() = stockage.getBoolean("pc_aprs_auto_statut", false)
        set(v) { stockage.edit().putBoolean("pc_aprs_auto_statut", v).apply() }
    var statutTexte: String
        get() = stockage.getString("pc_aprs_auto_statut_texte", "") ?: ""
        set(v) { stockage.edit().putString("pc_aprs_auto_statut_texte", v.take(60)).apply() }
    var statutMin: Int
        get() = stockage.getInt("pc_aprs_auto_statut_min", 10).coerceIn(5, 60)
        set(v) { stockage.edit().putInt("pc_aprs_auto_statut_min", v.coerceIn(5, 60)).apply() }
    var autoMax: Int
        get() = stockage.getInt("pc_aprs_auto_max", 10).coerceIn(1, 50)
        set(v) { stockage.edit().putInt("pc_aprs_auto_max", v.coerceIn(1, 50)).apply() }

    /** One POST of the page: the stop, the box (this PC's page only) and the options. */
    fun applique(q: Map<String, String>, locale: Boolean): JSONObject {
        if (q["arret"] == "1") coupe("arrêt demandé")
        val err = if (q.containsKey("marche")) metMarche(q["marche"] == "1", locale) else null
        q["ack"]?.let { accuseReception = it == "1" }
        q["jeudi"]?.let { checkinJeudi = it == "1" }
        q["jt"]?.let { checkinTexte = it }
        q["statut"]?.let { statutPasse = it == "1" }
        q["st"]?.let { statutTexte = it }
        q["min"]?.toIntOrNull()?.let { statutMin = it }
        q["max"]?.toIntOrNull()?.let { autoMax = it }
        val j = json()
        if (err != null) j.put("ok", false).put("erreur", err)
        return j
    }

    @Synchronized fun metMarche(on: Boolean, locale: Boolean): String? {
        if (!on) { coupe("APRS automatique arrêté"); return null }
        if (!locale) return "l'APRS automatique se coche depuis la page de ce PC, pas à distance"
        if (moi().isBlank()) return "indicatif de la station manquant (Réglages › Station)"
        marche = true; raison = ""; compte = 0; dernierRefus = ""; depuisMs = horloge()
        accuses.clear(); statutsCePasse = 0; envoyes = emptyList()
        return null
    }

    /** STOP, an error, the limit: everything off, the box unticked. */
    @Synchronized fun coupe(pourquoi: String) { if (marche) raison = pourquoi; marche = false }

    /** Called often (every few seconds): at most one frame per call, and per [ECART_MS]. */
    @Synchronized fun tic(t: Long = horloge()) {
        if (!marche) return
        if (compte >= autoMax) { coupe("limite atteinte : $autoMax trames automatiques"); return }
        val el = elevationIss() ?: return
        if (el < ELEV_MIN) return
        if (t - dernierEnvoiMs < ECART_MS || t - dernierEssaiMs < ESSAI_MS) return
        attendCanal = runCatching { canalOccupe() }.getOrDefault(false)
        if (attendCanal) return
        // A new pass: its status count starts over.
        val cle = t / PASSE_MS
        if (cle != passeCle) { passeCle = cle; statutsCePasse = 0 }
        val m = moi().trim().uppercase()
        // 1. the acknowledgement of a numbered message heard since the box was ticked, once each
        if (accuseReception) {
            val a = aAcquitter(t, m)
            if (a != null) {
                if (agit(t, "message", a.de, "ack" + a.id, false, "ack " + a.id + " → " + a.de)) accuses.add(a.de.uppercase() + "#" + a.id)
                return
            }
        }
        // 2. the Thursday check-in, once a Thursday (UTC)
        if (checkinJeudi && AprsJeudi.estJeudi(t) && stockage.getLong("pc_aprs_auto_jeudi_jour", -1L) != t / 86_400_000L) {
            val texte = AprsJeudi.texte(AprsJeudi.modele("aprsph")!!, checkinTexte.ifBlank { AprsJeudi.messageDefaut(locator(), true) })
            if (agit(t, "message", "APRSPH", texte, true, "check-in APRS Thursday")) stockage.edit().putLong("pc_aprs_auto_jeudi_jour", t / 86_400_000L).apply()
            return
        }
        // 3. a status line during the pass
        if (statutPasse && statutsCePasse < STATUT_PAR_PASSE && t - dernierStatutMs >= statutMin * 60_000L) {
            val texte = statutTexte.ifBlank { "QRV via ISS - SatMe" }
            if (agit(t, "statut", "", texte, false, "statut")) { dernierStatutMs = t; statutsCePasse++ }
        }
    }

    /** The first numbered message to me, heard since the box was ticked, not yet acknowledged. */
    private fun aAcquitter(t: Long, m: String): MessagesAprs.Message? {
        for (x in MessagesAprs.boite(paquets(), m)) {
            if (x.genre != MessagesAprs.Genre.POUR_MOI || x.id == null) continue
            if (x.t < depuisMs || t - x.t >= 30 * 60_000L) continue
            if (MessagesAprs.base(x.de) == MessagesAprs.base(m)) continue
            if ((x.de.uppercase() + "#" + x.id) in accuses) continue
            return x
        }
        return null
    }

    private fun agit(t: Long, type: String, dest: String, texte: String, numero: Boolean, quoi: String): Boolean {
        dernierEssaiMs = t
        val r = runCatching { envoie(type, dest, texte, numero) }.getOrElse { it.message ?: "erreur" }
        if (r == null) {
            dernierEnvoiMs = t; compte++; dernierRefus = ""
            envoyes = (envoyes + (hms(t) + " " + quoi)).takeLast(8)
            return true
        }
        // The way said no (not armed, the rig elsewhere…): shown, tried again in a little while — not hammered, not cut.
        dernierRefus = r
        return false
    }

    private fun hms(t: Long) = java.text.SimpleDateFormat("HH:mm:ss").apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.format(java.util.Date(t))

    fun json(t: Long = horloge()): JSONObject = JSONObject().put("marche", marche).put("attendCanal", attendCanal).put("raison", raison).put("compte", compte).put("max", autoMax)
        .put("ack", accuseReception).put("jeudi", checkinJeudi).put("jeudiTexte", checkinTexte).put("statut", statutPasse).put("statutTexte", statutTexte)
        .put("statutMin", statutMin).put("refus", dernierRefus).put("envoyes", org.json.JSONArray(envoyes))
        .put("issHaute", (elevationIss() ?: -90.0) >= ELEV_MIN)

    companion object {
        /** Nothing automatic below this elevation (the digipeater hears little there). */
        const val ELEV_MIN = 10.0
        /** Two automatic frames at least this far apart (more than the 20–30 s the ways ask). */
        const val ECART_MS = 60_000L
        /** After a refusal, wait this long before trying again. */
        const val ESSAI_MS = 20_000L
        const val STATUT_PAR_PASSE = 2
        /** A pass's key: the 40 minutes it falls in (an ISS pass lasts at most ~12 minutes). */
        const val PASSE_MS = 40 * 60_000L
    }
}

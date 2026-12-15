/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.aprs.MessagesAprs
import fr.f4ioz.satcombo.domain.AprsOta
import fr.f4ioz.satcombo.domain.AprsOta.Commande
import fr.f4ioz.satcombo.plateforme.Stockage
import org.json.JSONArray
import org.json.JSONObject

/**
 * APRS OTA on the PC ([AprsOta]): the page's « APRS OTA » card in the APRS tab. This class holds the session, reads the bot's
 * messages from the APRS tab's inbox (what the radio, the sound card or the KISS link already decoded: the messages addressed to
 * this station from `OTA`), and sends nothing by itself.
 *
 * **Every frame is one click.** [envoie] and [position] go through the frame senders this class is given (the KISS radio's
 * [KissPc.emet], the IC-9700's [TraficLeoPc.envoieAprs] through the satellite): their own guards stay — the arming of the
 * session, the click of this PC's page, one frame every 20 s at most, the frequency window. A command or a position report
 * that was refused changes nothing in the session. The only thing done without a click is **logging a finished QSO** when the
 * operator ticked the box ([auto]): a line in the log, never a transmission.
 *
 * Not sent from here, ever: the answer to the bot's messages (APRS acknowledgements): SatMe's APRS tab is receive-only; the bot
 * sends each message up to three times when it hears no ack, which only costs it a little air time.
 */
class AprsOtaPc(
    private val stockage: Stockage,
    private val moi: () -> String,
    private val carre: () -> String,
    private val messages: () -> List<MessagesAprs.Message>,
    /** One message frame to the bot through [voie] (« kiss » or « satellite »): null when sent, else why not. */
    private val envoieMessage: (voie: String, texte: String, chemin: String, confirme: Boolean) -> String?,
    /** One position frame ([choix] « floue » or « exacte ») through [voie]: null when sent, else why not. */
    private val envoiePosition: (voie: String, choix: String, texte: String, chemin: String, confirme: Boolean) -> String?,
    /** A finished QSO into the log: null when logged, else why not ([satellite]: on the satellite followed). */
    private val note: (AprsOta.QsoOta, Boolean) -> String?,
    private val horloge: () -> Long = System::currentTimeMillis,
) {
    private val session = AprsOta.Session(moi, carre, horloge)
    private val debutMs = horloge()
    private val traites = HashSet<String>()
    private val notes = HashSet<Int>()
    private var derniere = ""
    private var voieNotes = "kiss"

    /** « Log a finished QSO as it comes »: off unless ticked here, this station's choice (never a default). */
    var auto: Boolean
        get() = stockage.getBoolean(CLE_AUTO, false)
        set(v) { stockage.edit().putBoolean(CLE_AUTO, v).apply() }

    /** The bot's new messages into the session, the deadlines, the automatic logging. */
    @Synchronized fun maj() {
        val t = horloge()
        val m = moi()
        if (m.isNotBlank()) {
            for (x in messages().sortedBy { it.t }) {
                if (x.genre != MessagesAprs.Genre.POUR_MOI || MessagesAprs.base(x.de) != AprsOta.BOT || x.t < debutMs - 60_000L) continue
                val cle = x.t.toString() + "|" + (x.id ?: "") + "|" + x.texte
                if (!traites.add(cle)) continue
                session.recu(x.texte, x.t)
            }
        }
        session.tic(t)
        for (e in session.evenements()) {
            if (e is AprsOta.Evenement.Qso && auto) { val i = session.etat().qsos.indexOf(e.qso); if (i >= 0 && notes.add(i)) note(e.qso, voieNotes == "satellite") }
        }
    }

    /**
     * Sends the command [cmd] (`ping`, `cq`, `chase`…) with its arguments, by [voie]: one frame. [geste]: a click of this PC's page.
     * Returns null when sent, else why not.
     */
    @Synchronized fun envoie(cmd: String, q: Map<String, String>, voie: String, geste: Boolean): String? {
        if (!geste) return "l'émission part d'un clic sur la page de ce PC, pas d'une autre origine"
        if (moi().isBlank()) return "indicatif de la station manquant (Réglages › Station)"
        val c = commande(cmd, q) ?: return "commande inconnue ou incomplète"
        val refus = envoieMessage(voie, AprsOta.texte(c), q["chemin"].orEmpty(), q["confirme"] == "1")
        if (refus != null) return refus
        voieNotes = voie
        session.commandeEnvoyee(c, horloge())
        derniere = AprsOta.texte(c)
        return null
    }

    /** The beacon the bot awaits from this station (one position frame, the position chosen for it): null when sent, else why not. */
    @Synchronized fun position(voie: String, choix: String, texte: String, chemin: String, confirme: Boolean, geste: Boolean): String? {
        if (!geste) return "l'émission part d'un clic sur la page de ce PC, pas d'une autre origine"
        val refus = envoiePosition(voie, choix, texte, chemin, confirme)
        if (refus != null) return refus
        session.positionEnvoyee(horloge())
        return null
    }

    /** Logs the finished QSO number [i] (the page's button): null when logged, else why not. */
    @Synchronized fun noter(i: Int, voie: String): String? {
        val q = session.etat().qsos.getOrNull(i) ?: return "contact inconnu"
        if (i in notes) return "déjà noté"
        val r = note(q, voie == "satellite")
        if (r == null) notes += i
        return r
    }

    @Synchronized fun repos() { session.repos() }

    private fun commande(cmd: String, q: Map<String, String>): Commande? {
        val hote = q["hote"].orEmpty().trim()
        val texte = q["texte"].orEmpty().trim()
        return when (cmd) {
            "ping" -> Commande.Ping(texte)
            "cq" -> Commande.Cq(machine = q["humain"] != "1")
            "chase" -> if (hote.isEmpty()) null else Commande.Chase(hote, texte)
            "host" -> Commande.Host(texte)
            "qsl" -> if (hote.isEmpty()) null else Commande.Qsl(hote, texte)
            "done" -> Commande.Done(texte)
            "stay" -> Commande.Stay
            "temps" -> Commande.Temps(machine = true)
            "chasers" -> Commande.Chasers(machine = true)
            "blast" -> if (texte.isEmpty()) null else Commande.Blast(texte, hote.ifEmpty { null })
            "info" -> Commande.Info(hote.ifEmpty { null }, machine = true)
            "plan" -> q["quand"].orEmpty().trim().let { quand -> if (quand.isEmpty()) null else Commande.Plan(quand, texte) }
            "unplan" -> q["quand"].orEmpty().trim().let { quand -> if (quand.isEmpty()) null else Commande.Unplan(quand) }
            "aide" -> Commande.Help
            else -> null
        }
    }

    /** What the card shows: the phase, the wait, the hosts with their distance, the chasers, the QSOs, the thread. */
    @Synchronized fun json(): JSONObject {
        val e = session.etat()
        val t = horloge()
        val o = JSONObject().put("ok", true).put("present", true).put("moi", moi()).put("carre", carre())
            .put("phase", e.phase.name).put("message", e.message).put("cible", e.cible ?: JSONObject.NULL)
            .put("restantS", e.restantMs(t)?.let { it / 1000 } ?: JSONObject.NULL)
            .put("finOpS", e.finOpMs?.let { Math.max(0L, (it - t) / 1000) } ?: JSONObject.NULL)
            .put("auto", auto).put("derniere", derniere)
            .put("ping", e.ping?.let { JSONObject().put("rf", it.rf).put("via", it.via) } ?: JSONObject.NULL)
            .put("hoteChasse", e.hoteChasse?.let { JSONObject().put("hote", it.hote).put("lieu", it.lieu).put("op", it.numeroOp).put("indicatif", it.indicatifHote) } ?: JSONObject.NULL)
        o.put("hotes", JSONArray(e.hotes.map { h ->
            JSONObject().put("station", h.station).put("carre", h.carre ?: JSONObject.NULL).put("distanceKm", h.distanceKm ?: JSONObject.NULL)
                .put("restantMin", h.finMs?.let { Math.max(0L, (it - t) / 60_000L) } ?: JSONObject.NULL)
        }))
        o.put("chasseurs", JSONArray(e.chasseurs.map { c ->
            JSONObject().put("station", c.station).put("carre", c.carre).put("message", c.message).put("qsl", c.qslEnvoyee)
                .put("distanceKm", AprsOta.distanceKm(carre(), c.carre) ?: JSONObject.NULL)
        }))
        o.put("qsos", JSONArray(e.qsos.mapIndexed { i, q ->
            JSONObject().put("i", i).put("role", q.role.name).put("station", q.station).put("indicatif", q.indicatif).put("carre", q.carre)
                .put("t", q.tMs).put("commentaire", q.commentaire).put("url", q.url).put("note", i in notes)
                .put("distanceKm", AprsOta.distanceKm(carre(), q.carre) ?: JSONObject.NULL)
        }))
        o.put("fil", JSONArray(e.fil.takeLast(60).map { l ->
            JSONObject().put("t", l.tMs).put("sens", l.sens.name).put("texte", l.texte)
                .put("resume", if (l.sens == AprsOta.Ligne.Sens.RECU) AprsOta.resume(AprsOta.analyse(l.texte)) else "")
        }))
        return o
    }

    companion object {
        const val CLE_AUTO = "pc_ota_auto_carnet"
    }
}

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
import java.time.Instant
import java.time.ZoneOffset

/**
 * **Help to work a station** — the skimmer's conversations put to use:
 * where the QSO with [cible] stands and what he waits for from you now
 * (« attend »), the next message **proposed** for that state (answer his
 * CQ, give the report, send back the name and the QTH read, close), filled
 * with what was understood (his call, his name, a report from his measured
 * strength), and the logbook line **pre-filled** from the conversation.
 *
 * It only proposes. **Nothing here sends anything**: a proposal is text the
 * page loads into the sending box, and it leaves only by the operator's
 * own gesture through the one gate ([PorteEmissionCw]) and the transmit
 * guard — one gesture, one message. No answer, no sequence, no CQ is ever
 * sent by itself (no ESM: Olivier's decision). The logbook line is saved
 * only on the operator's click.
 */
object AssistanceQsoCw {
    /** One message proposed: its text (macros left for the gate: {NR}), and a key saying what it is for. */
    data class Proposition(val cle: String, val texte: String)

    /** The greeting of the hour (UTC): GM, GA, GE. */
    fun salut(ms: Long): String = when (Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).hour) { in 4..11 -> "GM"; in 12..17 -> "GA"; else -> "GE" }

    /**
     * A report proposed from the strength the skimmer measures (dB over the noise in one FFT bin, as the spots
     * give it): a contest or a pile-up always gets 5NN, as everybody sends.
     */
    fun rstPropose(snrDb: Double?, run: Boolean): String = when {
        run -> "5NN"
        snrDb == null -> "599"
        snrDb >= 30 -> "599"
        snrDb >= 22 -> "589"
        snrDb >= 16 -> "579"
        snrDb >= 11 -> "559"
        else -> "449"
    }

    /**
     * Where the QSO with [cible] stands in [q], what he waits for, the messages proposed, the logbook line. [moi]
     * this station's call, [nom] and [qth] the operator's own (may be blank), [snrDb] the target's strength now.
     */
    fun json(q: ConversationsCw.QsoCw, cible: String, moi: String, nom: String, qth: String, snrDb: Double?, m: Long): JSONObject {
        val o = JSONObject().put("cible", cible).put("moi", moi)
        val props = ArrayList<Proposition>()
        val s = q.stations[cible]
        if (moi.isEmpty() || s == null) return o.put("attend", cle("sk_at_choisir")).put("propositions", JSONArray())
        val run = q.genre == ConversationsCw.Genre.CONCOURS || q.genre == ConversationsCw.Genre.PILEUP
        val rst = rstPropose(snrDb, run)
        val sien = q.tours.filter { it.de == cible && !it.moi }
        val mien = q.tours.filter { it.moi }
        val dernierSien = sien.lastOrNull()
        val dernierMien = mien.lastOrNull()
        val pourMoi = sien.filter { t -> t.a == moi || t.mots.any { it.texte == moi } }
        val sonNom = s.champs["nom"]?.first.orEmpty()
        val sonRst = pourMoi.lastOrNull { "rst" in it.champs }?.champs?.get("rst").orEmpty()
        val monRst = mien.lastOrNull { "rst" in it.champs }?.champs?.get("rst").orEmpty()
        val split = if (q.ecouteHz != 0.0 && cible == q.principal) Math.round(q.ecouteHz / 1000.0) else 0L
        fun p(c: String, t: String) { props += Proposition(c, t.replace(Regex("\\s+"), " ").trim()) }
        val perso = (if (nom.isNotBlank()) " NAME $nom $nom" else "") + (if (qth.isNotBlank()) " QTH $qth $qth" else "")
        val bonjour = salut(m) + (if (sonNom.isNotEmpty()) " $sonNom" else "")
        val attend: JSONObject
        when {
            q.etat == ConversationsCw.Etat.BALISE -> attend = cle("sk_at_balise", cible)
            // He only sends his call: he is calling somebody else (a pile-up, a contest) — nothing to answer.
            q.etat == ConversationsCw.Etat.APPELLE && dernierMien == null -> attend = cle("sk_at_appelle", cible)
            dernierMien == null || dernierSien == null || dernierMien.finMs > dernierSien.finMs && pourMoi.isEmpty() -> {
                // Not in contact yet: he calls (or is free), or he is busy with another (a QSO under way, a run working a caller).
                val autre = dernierSien?.a?.takeIf { it.isNotEmpty() && it != moi } ?: q.calls.firstOrNull { it != cible && it != moi }
                val signe = dernierSien != null && dernierSien.a.isEmpty() && (ActeCw.CQ in dernierSien.actes || ActeCw.QRZ in dernierSien.actes || ActeCw.UP in dernierSien.actes || ActeCw.TEST in dernierSien.actes)
                val occupe = autre != null && !signe && q.etat in setOf(ConversationsCw.Etat.APPEL, ConversationsCw.Etat.RAPPORTS, ConversationsCw.Etat.ECHANGE)
                when {
                    dernierMien != null -> { attend = cle("sk_at_attente", cible); p("sk_p_rappel", if (run) moi else "$cible DE $moi $moi K") }
                    q.etat == ConversationsCw.Etat.QRL -> attend = cle("sk_at_qrl", cible)
                    occupe -> attend = cle(if (run) "sk_at_occupe_run" else "sk_at_occupe", cible, autre!!)
                    run -> {
                        attend = if (split != 0L) cle("sk_at_split", cible, split) else cle("sk_at_run", cible)
                        p("sk_p_indicatif", moi); p("sk_p_indicatif2", "$moi $moi")
                    }
                    else -> {
                        attend = cle(if (q.etat == ConversationsCw.Etat.FIN || q.etat == ConversationsCw.Etat.ABANDON) "sk_at_libre" else "sk_at_cq", cible)
                        p("sk_p_repondre", "$cible DE $moi $moi K"); p("sk_p_repondre_court", "$cible DE $moi K")
                    }
                }
            }
            else -> {
                // In contact: his last over to you says what comes next.
                val t = dernierSien
                val aMoi = t.a == moi || t.mots.any { it.texte == moi }
                val partiel = t.mots.any { w -> w.texte.endsWith("?") && w.texte.length > 2 && moi.startsWith(w.texte.dropLast(1)) }
                when {
                    !aMoi && dernierMien.finMs < t.finMs && t.a.isNotEmpty() -> attend = cle("sk_at_autre", cible, t.a)
                    !aMoi && dernierMien.finMs < t.finMs && (ActeCw.CQ in t.actes || ActeCw.QRZ in t.actes) -> {
                        attend = cle("sk_at_pas_entendu", cible)
                        p("sk_p_rappel", if (run) moi else "$cible DE $moi $moi K")
                    }
                    partiel || ActeCw.AGN in t.actes -> {
                        attend = cle("sk_at_agn", cible)
                        p("sk_p_repete", if (partiel) "$moi $moi" else dernierMien.texte)
                    }
                    dernierMien.finMs > t.finMs -> attend = cle("sk_at_attente", cible)
                    monRst.isEmpty() && run -> {
                        attend = cle("sk_at_run_rapport", cible, sonRst.ifEmpty { "5NN" })
                        if (q.genre == ConversationsCw.Genre.CONCOURS || "nr" in t.champs) p("sk_p_echange", "TU 5NN {NR}") else p("sk_p_echange", "R 5NN TU")
                    }
                    monRst.isEmpty() -> {
                        attend = cle("sk_at_rapport", cible, sonRst.ifEmpty { "?" }, sonNom.ifEmpty { "?" })
                        p("sk_p_rapport_complet", "$cible DE $moi R $bonjour TNX FER CALL UR RST $rst $rst$perso HW? $cible DE $moi KN")
                        p("sk_p_rapport_court", "$cible DE $moi R UR $rst $rst TU $cible DE $moi KN")
                    }
                    ActeCw.FIN in t.actes || ActeCw.MERCI in t.actes && run -> {
                        attend = cle("sk_at_fin", cible)
                        if (run) p("sk_p_fin_run", "TU") else p("sk_p_fin", "$cible DE $moi R TNX FER QSO${if (sonNom.isNotEmpty()) " $sonNom" else ""} 73 GL <SK> E E")
                    }
                    else -> {
                        attend = cle("sk_at_suite", cible)
                        p("sk_p_fin", "$cible DE $moi R TNX FER QSO${if (sonNom.isNotEmpty()) " $sonNom" else ""} 73 GL <SK> E E")
                        p("sk_p_repete_info", "$cible DE $moi R UR $rst $rst$perso BK")
                    }
                }
            }
        }
        o.put("attend", attend).put("run", run).put("rst", rst).put("split", split)
            .put("propositions", JSONArray(props.map { JSONObject().put("cle", it.cle).put("texte", it.texte) }))
            .put("manque", JSONArray(listOfNotNull("nom".takeIf { nom.isBlank() }, "qth".takeIf { qth.isBlank() })))
        o.put("carnet", carnet(q, cible, monRst.ifEmpty { rst }, sonRst, m))
        return o
    }

    /** The logbook line from the conversation: his call, the reports both ways, his name, QTH, locator, the frequency, CW, the time. */
    fun carnet(q: ConversationsCw.QsoCw, cible: String, rs: String, rr: String, m: Long): JSONObject {
        val s = q.stations[cible] ?: return JSONObject()
        val debut = q.tours.firstOrNull { it.moi }?.debutMs ?: q.tours.firstOrNull { it.de == cible }?.debutMs ?: m
        val note = listOfNotNull(s.champs["nom"]?.first?.let { "Nom $it" }, s.champs["qth"]?.first?.let { "QTH $it" }, s.champs["rig"]?.first?.let { "Rig $it" },
            s.champs["pwr"]?.first?.let { "PWR $it" }, s.champs["nr"]?.first?.let { "NR $it" }).joinToString(" · ")
        return JSONObject().put("indicatif", cible).put("hz", Math.round(s.hz)).put("mode", "CW").put("rs", rs).put("rr", rr)
            .put("nom", s.champs["nom"]?.first.orEmpty()).put("qth", s.champs["qth"]?.first.orEmpty()).put("loc", s.champs["loc"]?.first.orEmpty())
            .put("t", debut).put("note", note).put("moiDans", q.tours.any { it.moi })
    }

    private fun cle(c: String, vararg args: Any) = JSONObject().put("cle", c).put("args", JSONArray(args.map { it.toString() }))
}

/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.domain

import fr.f4ioz.satcombo.aprs.AprsEmission
import fr.f4ioz.satcombo.location.Maidenhead
import kotlin.math.max

/**
 * APRS OTA (aprsota.org): an on-the-air activity played with APRS messages. A **host** goes on the air (`HOST`, then a position
 * report within five minutes), **chasers** call in (`CHASE`, then their own position report), the host confirms (`QSL`) and the
 * bot relays everything and logs the contact. The service is a bot, « OTA », addressed like a station. Everything here is the
 * handbook's text (https://aprsota.org/handbook), written from it, with no dependency on the PC or the phone:
 *
 *  - [Commande]: the texts to send (the command is the first word of the message to OTA, upper or lower case);
 *  - [Reponse] / [analyse]: what the bot sends back, read from its exact wording (and from the machine forms `CQ!`, `INFO!`,
 *    `TIME!`, `CHASERS!`);
 *  - [SessionOta]: one operator's session (chaser and host halves), its waits and timeouts, the QSOs it completed.
 *
 * **Nothing here transmits.** The engine says what to send and what is awaited; the page sends it through the APRS path it
 * already has (one frame per click, its guards unchanged). The position report, which the bot needs from the same station
 * within five minutes, is a reminder and a countdown, never sent from here. The HTTP API (a token) is not used.
 */
object AprsOta {

    /** The bot's address: a station without SSID. The addressee of the message, not part of its text. */
    const val BOT = "OTA"

    /** An APRS message holds 67 characters. */
    const val LONGUEUR_MAX = 67

    /** The position report must follow its command within this many minutes (the bot says so in its reply). */
    const val DELAI_POSITION_MIN = 5

    /** An op stays on the air at least an hour, two hours at most. */
    const val DUREE_OP_MIN = 60
    const val PLAFOND_OP_MIN = 120

    // ------------------------------------------------------------------ the commands

    /** What the operator can ask of the bot; each is turned into its message text by [texte]. */
    sealed class Commande {
        data class Ping(val texte: String = "") : Commande()
        /** `CQ`, or its machine form `CQ!` (the hosts with their grid and minutes left). */
        data class Cq(val machine: Boolean = true) : Commande()
        data class Chase(val hote: String, val message: String = "") : Commande()
        data class Host(val description: String = "") : Commande()
        data class Qsl(val chasseur: String, val message: String = "") : Commande()
        data class Done(val signoff: String = "") : Commande()
        /** A chaser leaves another op's blasts. */
        data class QuitteBlasts(val hote: String) : Commande()
        object Stay : Commande()
        data class Temps(val machine: Boolean = false) : Commande()
        data class Chasers(val machine: Boolean = true) : Commande()
        /** [hote] null: to my own op, from the station running it. */
        data class Blast(val texte: String, val hote: String? = null) : Commande()
        data class Info(val indicatif: String? = null, val machine: Boolean = false) : Commande()
        data class Plan(val quand: String, val description: String = "") : Commande()
        data class Unplan(val quand: String) : Commande()
        object Help : Commande()
    }

    /** The message text for [c], at most [LONGUEUR_MAX] characters, plain ASCII (the reserved `| ~ {` out): the longest free text is cut. */
    fun texte(c: Commande): String = when (c) {
        is Commande.Ping -> mot("PING", c.texte)
        is Commande.Cq -> if (c.machine) "CQ!" else "CQ"
        is Commande.Chase -> mot("CHASE ${station(c.hote)}", c.message)
        is Commande.Host -> mot("HOST", c.description)
        is Commande.Qsl -> mot("QSL ${station(c.chasseur)}", c.message)
        is Commande.Done -> mot("DONE", c.signoff)
        is Commande.QuitteBlasts -> "DONE ${station(c.hote)}"
        Commande.Stay -> "STAY"
        is Commande.Temps -> if (c.machine) "TIME!" else "TIME"
        is Commande.Chasers -> if (c.machine) "CHASERS!" else "CHASERS"
        is Commande.Blast -> mot("BLAST" + (c.hote?.let { " " + station(it) } ?: ""), c.texte)
        is Commande.Info -> (if (c.machine) "INFO!" else "INFO") + (c.indicatif?.takeIf { it.isNotBlank() }?.let { " " + station(it) } ?: "")
        is Commande.Plan -> mot("PLAN ${c.quand.trim()}", c.description)
        is Commande.Unplan -> "UNPLAN ${c.quand.trim()}"
        Commande.Help -> "HELP"
    }.let { AprsEmission.ascii(it).take(LONGUEUR_MAX) }

    private fun mot(debut: String, libre: String) = if (libre.isBlank()) debut else debut + " " + libre.trim()

    /** A station as the bot reads it: upper case, no `@`, no space. */
    fun station(s: String): String = s.trim().removePrefix("@").uppercase().replace(Regex("\\s+"), "")

    /** A callsign with no SSID, upper case: « k7abc-6 » → « K7ABC ». */
    fun indicatif(s: String): String = station(s).substringBefore('-')

    private val APPEL = Regex("^[A-Z0-9]{1,3}[0-9][A-Z0-9]{0,3}[A-Z](-[0-9]{1,2})?$", RegexOption.IGNORE_CASE)
    private val APPEL_PREFIXE = Regex("^[A-Z0-9]{1,4}/[A-Z0-9]{3,}(-[0-9]{1,2})?$", RegexOption.IGNORE_CASE)

    /** Does [s] look like a station: callsign with an optional SSID (`K7ABC-6`), or with a prefix (`SM/R1CR`). */
    fun estStation(s: String): Boolean = APPEL.matches(s.trim()) || APPEL_PREFIXE.matches(s.trim())

    private val CARRE = Regex("^[A-R]{2}[0-9]{2}([A-X]{2})?$", RegexOption.IGNORE_CASE)

    /** A Maidenhead square of 4 or 6 characters. */
    fun estCarre(s: String): Boolean = CARRE.matches(s.trim())

    // ------------------------------------------------------------------ what the bot says

    /** One op as the machine forms give it (`CQ!`: station, grid, minutes left; `INFO!`: all of the fields). */
    data class Op(
        val station: String, val carre: String?, val minutesRestantes: Int?,
        val qsos: Int? = null, val chasseurs: Int? = null, val points: Int? = null, val lat: Double? = null, val lon: Double? = null,
    )

    sealed class Reponse {
        data class Pong(val via: String, val texte: String) : Reponse() { val rf: Boolean get() = via.equals("RF", true) }
        /** `CQ! 1/2 5 K0TFU-1 CN87xo 12 …`: a page of the hosts on the air, [total] of them in all. */
        data class CqMachine(val page: Int, val pages: Int, val total: Int, val ops: List<Op>) : Reponse()
        data class AucunOp(val texte: String) : Reponse()
        /** A list of stations with nothing else: the human `CQ` and `CHASERS` answers (the command asked tells which); `(1/2)` pages. */
        data class Indicatifs(val stations: List<String>, val page: Int?, val pages: Int?, val suite: Boolean) : Reponse()
        data class ChasersMachine(val page: Int, val pages: Int, val total: Int, val stations: List<String>) : Reponse()
        object PersonneNAttend : Reponse()
        data class DemandePositionChase(val minutes: Int, val hote: String) : Reponse()
        data class DemandePositionHote(val minutes: Int) : Reponse()
        data class Chasing(val hote: String, val lieu: String, val indicatifHote: String, val numeroOp: Int) : Reponse()
        data class Description(val station: String, val texte: String) : Reponse()
        data class EnLAir(val station: String, val lieu: String, val indicatif: String) : Reponse()
        /** Sent to a host: a chaser calls (`DE W1XYZ-5 DN40fb greetings`). */
        data class DeChasseur(val chasseur: String, val carre: String, val message: String) : Reponse()
        /** Sent to a chaser: the host's QSL (`DE K7ABC-6 QSL thx for the contact 73`). */
        data class QslRelayee(val hote: String, val message: String) : Reponse()
        data class PasDeBalise(val commande: String, val cible: String?) : Reponse()
        object BaliseSurAprsIs : Reponse()
        object BaliseSansPosition : Reponse()
        object HostSansRf : Reponse()
        object QslSansRf : Reponse()
        data class InfoMachine(val op: Op) : Reponse()
        data class InfoDescription(val station: String, val texte: String) : Reponse()
        data class InfoAbsent(val indicatif: String) : Reponse()
        /** `K7ABC-6 on the air from DN40fb, 5 QSOs, 22 min left`. */
        data class InfoAutre(val station: String, val lieu: String, val qsos: Int, val minutesRestantes: Int) : Reponse()
        /** My own op: `3 chasing, 5 QSOs, 5 pts, 22 min left. STAY adds 30 mins`. */
        data class InfoMonOp(val chasseurs: Int, val qsos: Int, val points: Int, val minutesRestantes: Int, val stayAjoute: Int?) : Reponse()
        data class InfoPasHote(val indicatif: String) : Reponse()
        data class Temps(val minutesRestantes: Int, val plafond: Int, val stayAjoute: Int?) : Reponse()
        data class Reste(val minutesRestantes: Int, val plafond: Int?, val auPlafond: Boolean) : Reponse()
        data class Blast(val de: String, val sur: String?, val texte: String) : Reponse()
        data class BlastEnvoye(val destinataires: Int) : Reponse()
        data class OpTerminee(val resume: String, val indicatif: String) : Reponse()
        data class HoteParti(val indicatif: String) : Reponse()
        data class Plan(val quand: String) : Reponse()
        data class PlanAnnule(val quand: String) : Reponse()
        object Aide : Reponse()
        data class Limite(val hote: String, val minutes: Int) : Reponse()
        /** A hint or a refusal (`X is not on the air`, `You cannot chase your own op`…): its [code] and the bot's own words. */
        data class Refus(val code: String, val texte: String) : Reponse()
        data class Inconnu(val texte: String) : Reponse()
    }

    private val R_PONG = Regex("^PONG heard on (RF|APRS-IS)(?: (.*))?$", RegexOption.IGNORE_CASE)
    private val R_CQ_MACHINE = Regex("^CQ!\\s+(\\d+)\\s*/\\s*(\\d+)\\s+(\\d+)(?:\\s+(.*))?$", RegexOption.IGNORE_CASE)
    private val R_CHASERS_MACHINE = Regex("^CHASERS!\\s+(\\d+)\\s*/\\s*(\\d+)\\s+(\\d+)(?:\\s+(.*))?$", RegexOption.IGNORE_CASE)
    private val R_POSITION_CHASE = Regex("^Send a position report within (\\d+) mins? to chase (\\S+)$", RegexOption.IGNORE_CASE)
    private val R_POSITION_HOTE = Regex("^Send a position report within (\\d+) mins? to go on the air", RegexOption.IGNORE_CASE)
    private val R_CHASING = Regex("^Now chasing (\\S+) (\\S+?)\\.?\\s+aprsota\\.org/(\\S+?)/ops/(\\d+)", RegexOption.IGNORE_CASE)
    private val R_EN_L_AIR = Regex("^(\\S+) is on the air (?:from )?(\\S+?)\\.\\s+aprsota\\.org/(\\S+)", RegexOption.IGNORE_CASE)
    private val R_DE_QSL = Regex("^DE (\\S+) QSL(?:\\s+(.*))?$", RegexOption.IGNORE_CASE)
    private val R_DE_CHASSEUR = Regex("^DE (\\S+) ([A-R]{2}[0-9]{2}(?:[A-X]{2})?)(?:\\s+(.*))?$", RegexOption.IGNORE_CASE)
    private val R_PAS_DE_BALISE = Regex("^No beacon received\\. Send (HOST|CHASE)(?: (\\S+))? to try again", RegexOption.IGNORE_CASE)
    private val R_INFO_DESC = Regex("^INFO!\\s+(\\S+)\\s+DESC\\s+(.*)$", RegexOption.IGNORE_CASE)
    private val R_INFO_NIL = Regex("^INFO!\\s+(\\S+)\\s+NIL$", RegexOption.IGNORE_CASE)
    private val R_INFO_REC = Regex("^INFO!\\s+(\\S+)\\s+(\\S+)\\s+(\\S+)\\s+(\\S+)\\s+(\\S+)\\s+(\\S+)\\s+(\\S+)\\s+(\\S+)", RegexOption.IGNORE_CASE)
    private val R_INFO_AUTRE = Regex("^(\\S+) on the air (?:from )?(\\S+?), (\\d+) QSOs?, (\\d+) min left", RegexOption.IGNORE_CASE)
    private val R_INFO_MOI = Regex("^(\\d+) chasing, (\\d+) QSOs?, (\\d+) pts?, (\\d+) min left(?:\\. STAY adds (\\d+) mins?)?", RegexOption.IGNORE_CASE)
    private val R_INFO_PAS_HOTE = Regex("^(\\S+) isn't hosting an op", RegexOption.IGNORE_CASE)
    private val R_TIME_MACHINE = Regex("^TIME!\\s+(\\d+)\\s+(\\d+)", RegexOption.IGNORE_CASE)
    private val R_TIME = Regex("^Off the air in (\\d+) minutes?, max (\\d+) minutes?(?:\\. STAY adds (\\d+) mins?)?", RegexOption.IGNORE_CASE)
    private val R_STAY = Regex("^Staying on the air\\. Off the air in (\\d+) minutes?, max (\\d+) minutes?", RegexOption.IGNORE_CASE)
    private val R_PLAFOND = Regex("^At the 2 hour max\\. Off the air in (\\d+) minutes?", RegexOption.IGNORE_CASE)
    private val R_BLAST = Regex("^BLAST (\\S+?)(?: on (\\S+?))?: (.*)$", RegexOption.IGNORE_CASE)
    private val R_BLAST_ENVOYE = Regex("^Blast sent to (\\d+) stations?", RegexOption.IGNORE_CASE)
    private val R_OP_TERMINEE = Regex("^Op complete: (.*?)\\.?\\s+aprsota\\.org/(\\S+)", RegexOption.IGNORE_CASE)
    private val R_HOTE_PARTI = Regex("^(\\S+) went off the air", RegexOption.IGNORE_CASE)
    private val R_PLAN = Regex("^Op planned for (.*?)\\.\\s+aprsota\\.org/plans", RegexOption.IGNORE_CASE)
    private val R_PLAN_ANNULE = Regex("^Plan for (.*?) canceled", RegexOption.IGNORE_CASE)
    private val R_LIMITE = Regex("^Chase limit reached\\. Send CHASE (\\S+) again in (\\d+) min", RegexOption.IGNORE_CASE)
    private val R_DESCRIPTION = Regex("^(\\S+): (.+)$")
    private val R_PAGE = Regex("^\\((\\d+)/(\\d+)\\)\\s*(.*)$")

    /** The hints and refusals the handbook lists, by the start of their wording → a stable code. */
    private val REFUS = listOf(
        Regex("is not on the air", RegexOption.IGNORE_CASE) to "pas_en_l_air",
        Regex("^You cannot chase your own op", RegexOption.IGNORE_CASE) to "sa_propre_op",
        Regex("^Already chasing", RegexOption.IGNORE_CASE) to "deja_en_chasse",
        Regex("^CHASE needs a callsign", RegexOption.IGNORE_CASE) to "chase_sans_indicatif",
        Regex("^QSL needs a callsign", RegexOption.IGNORE_CASE) to "qsl_sans_indicatif",
        Regex("^You already have an op on the air", RegexOption.IGNORE_CASE) to "deja_hote",
        Regex("^Going quiet for maintenance", RegexOption.IGNORE_CASE) to "maintenance",
        Regex("^Unknown command", RegexOption.IGNORE_CASE) to "commande_inconnue",
        Regex("^Your op is run by", RegexOption.IGNORE_CASE) to "autre_station",
        Regex("needs an op on the air", RegexOption.IGNORE_CASE) to "sans_op",
        Regex("^No chase from", RegexOption.IGNORE_CASE) to "pas_de_chase",
        Regex("is waiting on your QSL", RegexOption.IGNORE_CASE) to "attend_qsl",
        Regex("^You are not chasing", RegexOption.IGNORE_CASE) to "pas_en_chasse",
        Regex("^No more blasts from", RegexOption.IGNORE_CASE) to "blasts_quittes",
        Regex("^Beacon has no usable position", RegexOption.IGNORE_CASE) to "balise_sans_position",
        Regex("^Couldn't read that time", RegexOption.IGNORE_CASE) to "heure_illisible",
        Regex("^That time already passed", RegexOption.IGNORE_CASE) to "heure_passee",
        Regex("^Plans can be at most", RegexOption.IGNORE_CASE) to "plan_trop_loin",
        Regex("^You already have 3 planned ops", RegexOption.IGNORE_CASE) to "plans_max",
        Regex("^Too close to another of your plans", RegexOption.IGNORE_CASE) to "plan_trop_proche",
        Regex("^No matching plan", RegexOption.IGNORE_CASE) to "plan_inconnu",
        Regex("^BLAST needs", RegexOption.IGNORE_CASE) to "blast_sans_texte",
        Regex("^Chase .* first to send a blast", RegexOption.IGNORE_CASE) to "blast_sans_chase",
        Regex("^You have sent all your blasts", RegexOption.IGNORE_CASE) to "blast_max_expediteur",
        Regex("^This op has taken all the blasts", RegexOption.IGNORE_CASE) to "blast_max_op",
        Regex("^Too many stations on this op", RegexOption.IGNORE_CASE) to "blast_trop_de_monde",
        Regex("^You aren't hosting an op", RegexOption.IGNORE_CASE) to "info_sans_op",
    )

    /**
     * What the bot's message [texte] says (its text only: the sender is `OTA`, the addressee me). Never throws; what it does not
     * know is [Reponse.Inconnu], what it knows as a refusal is [Reponse.Refus].
     */
    fun analyse(texte: String): Reponse {
        val t = texte.trim()
        R_PONG.find(t)?.let { return Reponse.Pong(it.groupValues[1].uppercase(), it.groupValues[2]) }
        R_CQ_MACHINE.find(t)?.let { return cqMachine(it) }
        R_CHASERS_MACHINE.find(t)?.let { m ->
            return Reponse.ChasersMachine(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt(),
                m.groupValues[4].trim().split(Regex("\\s+")).filter { it.isNotEmpty() })
        }
        if (t.startsWith("No ops on the air", true)) return Reponse.AucunOp(t)
        if (t.startsWith("No one is waiting on your QSL", true)) return Reponse.PersonneNAttend
        R_POSITION_CHASE.find(t)?.let { return Reponse.DemandePositionChase(it.groupValues[1].toInt(), it.groupValues[2]) }
        R_POSITION_HOTE.find(t)?.let { return Reponse.DemandePositionHote(it.groupValues[1].toInt()) }
        R_CHASING.find(t)?.let { return Reponse.Chasing(it.groupValues[1], it.groupValues[2], it.groupValues[3], it.groupValues[4].toInt()) }
        R_EN_L_AIR.find(t)?.let { return Reponse.EnLAir(it.groupValues[1], it.groupValues[2], it.groupValues[3]) }
        R_DE_QSL.find(t)?.let { return Reponse.QslRelayee(it.groupValues[1], it.groupValues[2].trim()) }
        R_DE_CHASSEUR.find(t)?.let { return Reponse.DeChasseur(it.groupValues[1], it.groupValues[2], it.groupValues[3].trim()) }
        R_PAS_DE_BALISE.find(t)?.let { return Reponse.PasDeBalise(it.groupValues[1].uppercase(), it.groupValues[2].ifBlank { null }) }
        if (Regex("^Beacons? arrived on APRS-IS, not RF", RegexOption.IGNORE_CASE).containsMatchIn(t)) return Reponse.BaliseSurAprsIs
        if (Regex("^Beacons? (?:has|had) no usable position", RegexOption.IGNORE_CASE).containsMatchIn(t)) return Reponse.BaliseSansPosition
        if (t.startsWith("Must transmit via RF to host", true)) return Reponse.HostSansRf
        if (Regex("^Your QSL for \\S+ must be sent via RF", RegexOption.IGNORE_CASE).containsMatchIn(t)) return Reponse.QslSansRf
        R_INFO_DESC.find(t)?.let { return Reponse.InfoDescription(it.groupValues[1], it.groupValues[2]) }
        R_INFO_NIL.find(t)?.let { return Reponse.InfoAbsent(it.groupValues[1]) }
        R_INFO_REC.find(t)?.let { return infoRecord(it) }
        R_INFO_MOI.find(t)?.let { return Reponse.InfoMonOp(it.groupValues[1].toInt(), it.groupValues[2].toInt(), it.groupValues[3].toInt(), it.groupValues[4].toInt(), it.groupValues[5].toIntOrNull()) }
        R_INFO_AUTRE.find(t)?.let { return Reponse.InfoAutre(it.groupValues[1], it.groupValues[2], it.groupValues[3].toInt(), it.groupValues[4].toInt()) }
        R_INFO_PAS_HOTE.find(t)?.let { return Reponse.InfoPasHote(it.groupValues[1]) }
        R_TIME_MACHINE.find(t)?.let { return Reponse.Temps(it.groupValues[1].toInt(), it.groupValues[2].toInt(), null) }
        R_TIME.find(t)?.let { return Reponse.Temps(it.groupValues[1].toInt(), it.groupValues[2].toInt(), it.groupValues[3].toIntOrNull()) }
        R_STAY.find(t)?.let { return Reponse.Reste(it.groupValues[1].toInt(), it.groupValues[2].toInt(), false) }
        R_PLAFOND.find(t)?.let { return Reponse.Reste(it.groupValues[1].toInt(), null, true) }
        R_BLAST_ENVOYE.find(t)?.let { return Reponse.BlastEnvoye(it.groupValues[1].toInt()) }
        R_BLAST.find(t)?.let { return Reponse.Blast(it.groupValues[1], it.groupValues[2].ifBlank { null }, it.groupValues[3]) }
        R_OP_TERMINEE.find(t)?.let { return Reponse.OpTerminee(it.groupValues[1].trim(), it.groupValues[2]) }
        R_HOTE_PARTI.find(t)?.let { return Reponse.HoteParti(it.groupValues[1]) }
        R_PLAN.find(t)?.let { return Reponse.Plan(it.groupValues[1]) }
        R_PLAN_ANNULE.find(t)?.let { return Reponse.PlanAnnule(it.groupValues[1]) }
        R_LIMITE.find(t)?.let { return Reponse.Limite(it.groupValues[1], it.groupValues[2].toInt()) }
        if (t.startsWith("CQ finds an op", true)) return Reponse.Aide
        if (t.startsWith("Want to continue on the air", true)) return Reponse.Refus("op_finie", t)
        for ((re, code) in REFUS) if (re.containsMatchIn(t)) return Reponse.Refus(code, t)
        liste(t)?.let { return it }
        R_DESCRIPTION.find(t)?.let { m -> if (estStation(m.groupValues[1])) return Reponse.Description(m.groupValues[1], m.groupValues[2]) }
        return Reponse.Inconnu(t)
    }

    private fun cqMachine(m: MatchResult): Reponse {
        val champs = m.groupValues[4].trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        // Three fields an op, no delimiter; whatever is left past the groups of three is ignored (new fields only ever append).
        val ops = champs.chunked(3).filter { it.size == 3 }.map { (s, g, mn) ->
            Op(s.uppercase(), g.takeIf { it != "_" && estCarre(it) }, mn.toIntOrNull())
        }
        return Reponse.CqMachine(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt(), ops)
    }

    private fun infoRecord(m: MatchResult): Reponse {
        val g = m.groupValues
        fun n(i: Int) = g[i].toIntOrNull()
        return Reponse.InfoMachine(Op(g[1].uppercase(), g[2].takeIf { it != "_" && estCarre(it) }, n(3), n(4), n(5), n(6), g[7].toDoubleOrNull(), g[8].toDoubleOrNull()))
    }

    /** The human `CQ` and `CHASERS` answers: stations only (`(1/2)` first when paged, `more at aprsota.org/…` at the end). */
    private fun liste(t: String): Reponse? {
        var corps = t; var page: Int? = null; var pages: Int? = null
        R_PAGE.find(corps)?.let { page = it.groupValues[1].toInt(); pages = it.groupValues[2].toInt(); corps = it.groupValues[3] }
        val mots = corps.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (mots.isEmpty()) return null
        val suite = mots.any { it.equals("more", true) }
        val appels = mots.takeWhile { !it.equals("more", true) }
        if (appels.isEmpty() || !appels.all { APPEL.matches(it) }) return null
        return Reponse.Indicatifs(appels.map { it.uppercase() }, page, pages, suite)
    }

    /** A short French sentence for [r], for the page's thread of the bot's replies. */
    fun resume(r: Reponse): String = when (r) {
        is Reponse.Pong -> "PONG : le bot vous entend " + (if (r.rf) "sur la radio (RF)" else "par Internet (APRS-IS), pas par la radio") + (if (r.texte.isNotBlank()) " · " + r.texte else "")
        is Reponse.CqMachine -> "${r.ops.size} hôte(s) en l'air sur ${r.total} (page ${r.page}/${r.pages})"
        is Reponse.AucunOp -> "Personne n'est en l'air. HOST pour lancer la vôtre."
        is Reponse.Indicatifs -> r.stations.joinToString(" ") + (if (r.suite) " … (la suite sur aprsota.org/now)" else "")
        is Reponse.ChasersMachine -> "${r.total} chasseur(s) attendent votre QSL : " + r.stations.joinToString(" ")
        Reponse.PersonneNAttend -> "Personne n'attend votre QSL."
        is Reponse.DemandePositionChase -> "Envoyez votre position (balise) dans les ${r.minutes} min pour appeler ${r.hote}"
        is Reponse.DemandePositionHote -> "Envoyez votre position (balise) dans les ${r.minutes} min pour passer en l'air"
        is Reponse.Chasing -> "Vous appelez ${r.hote} (${r.lieu}) : ${r.indicatifHote}/ops/${r.numeroOp}. Il reste à attendre sa QSL."
        is Reponse.Description -> "${r.station} : ${r.texte}"
        is Reponse.EnLAir -> "${r.station} est en l'air depuis ${r.lieu} (aprsota.org/${r.indicatif})"
        is Reponse.DeChasseur -> "${r.chasseur} (${r.carre}) vous appelle" + (if (r.message.isNotBlank()) " : " + r.message else "")
        is Reponse.QslRelayee -> "QSL de ${r.hote}" + (if (r.message.isNotBlank()) " : " + r.message else "") + " — contact complet"
        is Reponse.PasDeBalise -> "Pas de balise reçue à temps. Renvoyez " + r.commande + (r.cible?.let { " $it" } ?: "")
        Reponse.BaliseSurAprsIs -> "Votre balise est arrivée par Internet (APRS-IS), pas par la radio : vérifiez le réglage de votre appli ou de votre radio"
        Reponse.BaliseSansPosition -> "Votre balise n'avait pas de position exploitable (attendez un fix GPS)"
        Reponse.HostSansRf -> "Pour héberger, le message doit partir par la radio (RF)"
        Reponse.QslSansRf -> "La QSL doit partir par la radio (RF)"
        is Reponse.InfoMachine -> "${r.op.station} ${r.op.carre ?: "?"} : ${r.op.minutesRestantes ?: "?"} min, ${r.op.qsos ?: 0} QSO, ${r.op.chasseurs ?: 0} en attente, ${r.op.points ?: 0} pts"
        is Reponse.InfoDescription -> "${r.station} : ${r.texte}"
        is Reponse.InfoAbsent -> "${r.indicatif} n'héberge pas d'op"
        is Reponse.InfoAutre -> "${r.station} en l'air depuis ${r.lieu}, ${r.qsos} QSO, ${r.minutesRestantes} min restantes"
        is Reponse.InfoMonOp -> "${r.chasseurs} en attente, ${r.qsos} QSO, ${r.points} pts, ${r.minutesRestantes} min restantes" + (r.stayAjoute?.let { " (STAY ajoute $it min)" } ?: "")
        is Reponse.InfoPasHote -> "${r.indicatif} n'héberge pas d'op"
        is Reponse.Temps -> "Encore ${r.minutesRestantes} min en l'air (plafond ${r.plafond} min)" + (r.stayAjoute?.let { " · STAY ajoute $it min" } ?: "")
        is Reponse.Reste -> if (r.auPlafond) "Au plafond de 2 h : encore ${r.minutesRestantes} min" else "Prolongé : encore ${r.minutesRestantes} min (plafond ${r.plafond} min)"
        is Reponse.Blast -> "BLAST de ${r.de}" + (r.sur?.let { " sur $it" } ?: "") + " : " + r.texte
        is Reponse.BlastEnvoye -> "Blast envoyé à ${r.destinataires} station(s)"
        is Reponse.OpTerminee -> "Op terminée : ${r.resume}"
        is Reponse.HoteParti -> "${r.indicatif} a quitté l'antenne. CQ pour en trouver une autre."
        is Reponse.Plan -> "Op planifiée : ${r.quand}"
        is Reponse.PlanAnnule -> "Plan annulé : ${r.quand}"
        Reponse.Aide -> "Aide : CQ trouve une op, CHASE l'appelle, HOST lance la vôtre."
        is Reponse.Limite -> "Limite de chasses atteinte : renvoyez CHASE ${r.hote} dans ${r.minutes} min"
        is Reponse.Refus -> refusFr(r)
        is Reponse.Inconnu -> r.texte
    }

    private fun refusFr(r: Reponse.Refus): String = when (r.code) {
        "pas_en_l_air" -> "Cet indicatif n'est pas en l'air (aprsota.org/now)"
        "sa_propre_op" -> "On ne peut pas chasser sa propre op"
        "deja_en_chasse" -> "Déjà en chasse : attendez sa QSL"
        "chase_sans_indicatif", "qsl_sans_indicatif" -> "Il faut un indicatif après la commande"
        "deja_hote" -> "Votre op est déjà en l'air"
        "maintenance" -> "Le service s'arrête pour maintenance : pas de nouvelle op"
        "commande_inconnue" -> "Commande inconnue du bot (HELP)"
        "autre_station" -> "Votre op est menée par une autre station (SSID) : envoyez depuis celle-là"
        "sans_op" -> "Il faut une op en l'air : HOST d'abord"
        "pas_de_chase" -> "Pas de chasse de cette station à confirmer"
        "attend_qsl" -> "Cette station attend votre QSL"
        "pas_en_chasse" -> "Vous ne chassez pas cette op"
        "blasts_quittes" -> "Vous ne recevez plus les blasts de cette op"
        else -> r.texte
    }

    // ------------------------------------------------------------------ the session

    /** The QSO the session completed: for the log (the page writes it, the engine never does). */
    data class QsoOta(
        val role: Role, val station: String, val indicatif: String, val carre: String, val tMs: Long, val message: String,
        val numeroOp: Int?, val url: String,
    ) {
        enum class Role { CHASSEUR, HOTE }
        /** The log's comment: « APRS OTA op n° 3 : thx for the contact 73 ». */
        val commentaire: String get() = "APRS OTA" + (numeroOp?.let { " op n° $it" } ?: "") + (if (message.isNotBlank()) " : $message" else "")
        /** The log's mode (the log maps it to ADIF `PKT`, as for every APRS contact). */
        val mode: String get() = "APRS"
    }

    enum class Phase {
        REPOS,
        PING_ATTENDU, PING_OK,
        CQ_ATTENDU, HOTES,
        CHASE_ENVOYE, POSITION_ATTENDUE, BALISE_ENVOYEE, EN_CHASSE, QSL_RECUE, CHASSE_ECHEC,
        HOST_ENVOYE, POSITION_HOTE_ATTENDUE, BALISE_HOTE_ENVOYEE, EN_L_AIR, OP_FINIE, HOST_ECHEC,
    }

    /** What the session knows of a host seen in a `CQ`. */
    data class Hote(val station: String, val carre: String?, val finMs: Long?, val distanceKm: Int?)

    /** The thread of what was sent and what the bot answered, newest last. */
    data class Ligne(val tMs: Long, val sens: Sens, val texte: String) { enum class Sens { ENVOYE, RECU } }

    /** A chaser waiting for my QSL (I host). */
    data class Chasseur(val station: String, val carre: String, val message: String, val tMs: Long, val qslEnvoyee: Boolean = false)

    data class Etat(
        val phase: Phase,
        val ping: Reponse.Pong? = null,
        val hotes: List<Hote> = emptyList(),
        /** The host chased, and the wait for the position report (or the bot's answer) that runs out at [echeanceMs]. */
        val cible: String? = null,
        val echeanceMs: Long? = null,
        val hoteChasse: Reponse.Chasing? = null,
        val miseEnLAirMs: Long? = null,
        val finOpMs: Long? = null,
        val chasseurs: List<Chasseur> = emptyList(),
        val qsos: List<QsoOta> = emptyList(),
        val fil: List<Ligne> = emptyList(),
        val message: String = "",
    ) {
        /** Time left before the pending deadline, or null. */
        fun restantMs(maintenantMs: Long): Long? = echeanceMs?.let { max(0L, it - maintenantMs) }
    }

    /** What the session notices and tells the page (a notice, a QSO to log…). */
    sealed class Evenement {
        data class Qso(val qso: QsoOta) : Evenement()
        data class Delai(val quoi: String) : Evenement()
        data class Note(val texte: String) : Evenement()
    }

    /**
     * One operator's session with the bot. [moi] is the station's callsign (any SSID), [monCarre] its square (for the distances).
     * The page feeds it: [commandeEnvoyee] and [positionEnvoyee] when it sent something, [recu] for each message from OTA,
     * [tic] now and then (the deadlines). Pure: the clock is [horloge].
     */
    class Session(private val moi: () -> String, private val monCarre: () -> String = { "" }, private val horloge: () -> Long = System::currentTimeMillis) {
        private var phase = Phase.REPOS
        private var ping: Reponse.Pong? = null
        private var hotes: List<Hote> = emptyList()
        private var cible: String? = null
        private var echeance: Long? = null
        private var chasing: Reponse.Chasing? = null
        private var depuisHost: Long? = null
        private var finOp: Long? = null
        private val chasseurs = ArrayList<Chasseur>()
        private val qsos = ArrayList<QsoOta>()
        private val fil = ArrayList<Ligne>()
        private var attendu: Commande? = null
        private var message = ""
        private var pagesCq = HashMap<Int, List<Hote>>()
        private var descriptionHote: String = ""
        private var numeroOp: Int? = null
        private val evenements = ArrayList<Evenement>()

        private fun distance(carre: String?): Int? =
            if (carre.isNullOrBlank() || monCarre().isBlank()) null else JournalPassage.distanceKm(monCarre(), carre)

        fun etat(): Etat = Etat(
            phase, ping, hotes, cible, echeance, chasing, depuisHost, finOp, chasseurs.toList(), qsos.toList(), fil.toList(), message)

        /** The notices since the last call. */
        fun evenements(): List<Evenement> = evenements.toList().also { evenements.clear() }

        /** The operator sent [c] (its text went out by the page): the session moves and awaits the bot's answer. */
        fun commandeEnvoyee(c: Commande, tMs: Long = horloge()) {
            fil += Ligne(tMs, Ligne.Sens.ENVOYE, texte(c))
            attendu = c
            when (c) {
                is Commande.Ping -> { phase = Phase.PING_ATTENDU; ping = null; message = "" }
                is Commande.Cq -> { phase = Phase.CQ_ATTENDU; pagesCq = HashMap(); hotes = emptyList() }
                is Commande.Chase -> {
                    cible = station(c.hote); chasing = null; descriptionHote = ""; numeroOp = null
                    phase = Phase.CHASE_ENVOYE; echeance = tMs + DELAI_POSITION_MIN * 60_000L; message = ""
                }
                is Commande.Host -> { phase = Phase.HOST_ENVOYE; echeance = tMs + DELAI_POSITION_MIN * 60_000L; message = "" }
                is Commande.Qsl -> qslEnvoyee(c, tMs)
                is Commande.Done -> if (c.signoff.isNotBlank() || phase == Phase.EN_L_AIR) finDeMonOp()
                else -> Unit
            }
        }

        /** The operator sent their position report (the beacon the bot awaits from this very station). */
        fun positionEnvoyee(tMs: Long = horloge()) {
            fil += Ligne(tMs, Ligne.Sens.ENVOYE, "(position)")
            when (phase) {
                Phase.POSITION_ATTENDUE, Phase.CHASE_ENVOYE -> phase = Phase.BALISE_ENVOYEE
                Phase.POSITION_HOTE_ATTENDUE, Phase.HOST_ENVOYE -> phase = Phase.BALISE_HOTE_ENVOYEE
                else -> Unit
            }
        }

        /** A message from OTA (its [texte]): read, the session moved, the reading returned. */
        fun recu(texte: String, tMs: Long = horloge()): Reponse {
            val r = analyse(texte)
            fil += Ligne(tMs, Ligne.Sens.RECU, texte.trim())
            applique(r, tMs)
            return r
        }

        /** The deadlines: a position report that never came is a notice (the bot says it too). */
        fun tic(tMs: Long = horloge()) {
            val e = echeance
            val attente = phase == Phase.POSITION_ATTENDUE || phase == Phase.CHASE_ENVOYE || phase == Phase.BALISE_ENVOYEE ||
                phase == Phase.POSITION_HOTE_ATTENDUE || phase == Phase.HOST_ENVOYE || phase == Phase.BALISE_HOTE_ENVOYEE
            if (attente && e != null && tMs > e + MARGE_MS) {
                val chasse = phase == Phase.POSITION_ATTENDUE || phase == Phase.CHASE_ENVOYE || phase == Phase.BALISE_ENVOYEE
                phase = if (chasse) Phase.CHASSE_ECHEC else Phase.HOST_ECHEC
                echeance = null
                message = "délai de 5 minutes dépassé"
                evenements += Evenement.Delai(if (chasse) "chasse" else "host")
            }
            if (phase == Phase.EN_L_AIR && finOp != null && tMs > finOp!! + MARGE_MS) {
                phase = Phase.OP_FINIE; finOp = null
                evenements += Evenement.Note("votre op a atteint son heure de fin")
            }
        }

        /** Forget the session (back to rest, the QSOs kept). */
        fun repos() { phase = Phase.REPOS; cible = null; echeance = null; chasing = null; attendu = null; message = "" }

        private fun applique(r: Reponse, t: Long) {
            when (r) {
                is Reponse.Pong -> { ping = r; phase = Phase.PING_OK }
                is Reponse.CqMachine -> cq(r)
                is Reponse.Indicatifs -> indicatifs(r)
                is Reponse.AucunOp -> { hotes = emptyList(); phase = Phase.HOTES }
                is Reponse.DemandePositionChase -> { phase = Phase.POSITION_ATTENDUE; echeance = t + r.minutes * 60_000L; cible = station(r.hote) }
                is Reponse.DemandePositionHote -> { phase = Phase.POSITION_HOTE_ATTENDUE; echeance = t + r.minutes * 60_000L }
                is Reponse.Chasing -> { chasing = r; numeroOp = r.numeroOp; phase = Phase.EN_CHASSE; echeance = null }
                is Reponse.Description -> if (cible != null && indicatif(r.station) == indicatif(cible!!)) descriptionHote = r.texte
                is Reponse.EnLAir -> enLAir(t)
                is Reponse.DeChasseur -> chasseur(r, t)
                is Reponse.QslRelayee -> qslRecue(r, t)
                is Reponse.PasDeBalise -> pasDeBalise(r)
                is Reponse.BaliseSurAprsIs -> echec("la balise est arrivée par Internet (APRS-IS), pas par la radio")
                is Reponse.BaliseSansPosition -> echec("la balise n'avait pas de position exploitable")
                is Reponse.HostSansRf -> { phase = Phase.HOST_ECHEC; message = "le message doit partir par la radio (RF)"; echeance = null }
                is Reponse.Temps -> if (phase == Phase.EN_L_AIR) finOp = t + r.minutesRestantes * 60_000L
                is Reponse.Reste -> if (phase == Phase.EN_L_AIR) finOp = t + r.minutesRestantes * 60_000L
                is Reponse.InfoMonOp -> if (phase == Phase.EN_L_AIR) finOp = t + r.minutesRestantes * 60_000L
                is Reponse.ChasersMachine -> majChasseurs(r.stations, t)
                is Reponse.OpTerminee -> finDeMonOp()
                is Reponse.HoteParti -> if (cible != null && indicatif(r.indicatif) == indicatif(cible!!) && phase != Phase.QSL_RECUE) {
                    phase = Phase.CHASSE_ECHEC; message = "${r.indicatif} a quitté l'antenne"; echeance = null
                }
                is Reponse.Limite -> { phase = Phase.CHASSE_ECHEC; message = "limite de chasses : réessayer dans ${r.minutes} min"; echeance = null }
                is Reponse.Refus -> refus(r)
                else -> Unit
            }
        }

        private fun cq(r: Reponse.CqMachine) {
            pagesCq[r.page] = r.ops.map { Hote(it.station, it.carre, it.minutesRestantes?.let { m -> horloge() + m * 60_000L }, distance(it.carre)) }
            hotes = pagesCq.toSortedMap().values.flatten()
            phase = Phase.HOTES
        }

        private fun indicatifs(r: Reponse.Indicatifs) {
            when (attendu) {
                is Commande.Cq -> {
                    hotes = (hotes + r.stations.map { Hote(it, null, null, null) }).distinctBy { it.station }
                    phase = Phase.HOTES
                }
                is Commande.Chasers -> majChasseurs(r.stations, horloge())
                else -> Unit
            }
        }

        private fun enLAir(t: Long) {
            val debut = depuisHost ?: t
            depuisHost = debut; finOp = t + DUREE_OP_MIN * 60_000L; echeance = null
            phase = Phase.EN_L_AIR; message = ""
        }

        private fun chasseur(r: Reponse.DeChasseur, t: Long) {
            val st = station(r.chasseur)
            val i = chasseurs.indexOfFirst { it.station == st }
            val c = Chasseur(st, carreNormal(r.carre), r.message, t)
            if (i >= 0) chasseurs[i] = c.copy(qslEnvoyee = chasseurs[i].qslEnvoyee) else chasseurs += c
            // A host chased while the op was starting: the op is on the air as soon as a chaser calls.
            if (phase == Phase.HOST_ENVOYE || phase == Phase.POSITION_HOTE_ATTENDUE || phase == Phase.BALISE_HOTE_ENVOYEE) enLAir(t)
        }

        private fun majChasseurs(stations: List<String>, t: Long) {
            val attendent = stations.map { station(it) }.toSet()
            for (s in attendent) if (chasseurs.none { it.station == s }) chasseurs += Chasseur(s, "", "", t)
        }

        private fun qslEnvoyee(c: Commande.Qsl, t: Long) {
            val st = station(c.chasseur)
            val i = chasseurs.indexOfFirst { indicatif(it.station) == indicatif(st) }
            val ch = if (i >= 0) chasseurs[i] else Chasseur(st, "", "", t)
            if (i >= 0) chasseurs[i] = ch.copy(qslEnvoyee = true)
            qsos += QsoOta(QsoOta.Role.HOTE, ch.station, indicatif(ch.station), ch.carre, t, c.message.ifBlank { ch.message },
                null, "aprsota.org/" + indicatif(moi()))
            evenements += Evenement.Qso(qsos.last())
        }

        private fun qslRecue(r: Reponse.QslRelayee, t: Long) {
            val ch = chasing
            val st = station(r.hote)
            val carre = ch?.lieu?.takeIf { estCarre(it) } ?: hotes.firstOrNull { indicatif(it.station) == indicatif(st) }?.carre.orEmpty()
            val q = QsoOta(QsoOta.Role.CHASSEUR, st, indicatif(st), carre, t, r.message, numeroOp,
                "aprsota.org/" + (ch?.indicatifHote ?: indicatif(st)) + (numeroOp?.let { "/ops/$it" } ?: ""))
            qsos += q; evenements += Evenement.Qso(q)
            phase = Phase.QSL_RECUE; echeance = null
        }

        private fun pasDeBalise(r: Reponse.PasDeBalise) {
            echeance = null; message = "la balise n'est pas arrivée à temps"
            phase = if (r.commande == "HOST") Phase.HOST_ECHEC else Phase.CHASSE_ECHEC
        }

        private fun echec(texte: String) {
            val hote = phase == Phase.HOST_ENVOYE || phase == Phase.POSITION_HOTE_ATTENDUE || phase == Phase.BALISE_HOTE_ENVOYEE
            phase = if (hote) Phase.HOST_ECHEC else Phase.CHASSE_ECHEC
            message = texte; echeance = null
        }

        private fun refus(r: Reponse.Refus) {
            when (r.code) {
                "pas_en_l_air", "sa_propre_op", "deja_en_chasse", "chase_sans_indicatif" -> if (phase == Phase.CHASE_ENVOYE || phase == Phase.POSITION_ATTENDUE) { phase = Phase.CHASSE_ECHEC; message = r.texte; echeance = null }
                "deja_hote", "maintenance" -> if (phase == Phase.HOST_ENVOYE || phase == Phase.POSITION_HOTE_ATTENDUE) { phase = Phase.HOST_ECHEC; message = r.texte; echeance = null }
                else -> message = r.texte
            }
        }

        private fun finDeMonOp() {
            phase = Phase.OP_FINIE; finOp = null; echeance = null; depuisHost = null
        }
    }

    /** The slack allowed past a deadline before the session calls it missed (the bot's own notice may be a few seconds late). */
    const val MARGE_MS = 20_000L

    /** Square of a station: its first six characters of grid, in the usual case (`DN40FB` → `DN40fb`). */
    fun carreNormal(s: String): String = s.trim().let { if (it.length >= 6) it.substring(0, 2).uppercase() + it.substring(2, 4) + it.substring(4, 6).lowercase() else it.uppercase() }

    /** Distance (km) between two squares, null when one is unknown. */
    fun distanceKm(a: String, b: String): Int? =
        if (a.isBlank() || b.isBlank() || Maidenhead.toLatLon(a) == null || Maidenhead.toLatLon(b) == null) null else JournalPassage.distanceKm(a, b)
}

/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.domain

import kotlin.math.abs

/**
 * One FT8/FT4 contact, as WSJT-X's operators know it: six messages (Tx1
 * to Tx6) made from my callsign and grid and the station worked, and the
 * sequence through them — call, report, R and report, RR73, 73.
 *
 * **Prepares, never sends.** SatMe-PC sends one message per operator
 * gesture (one click, one message), never chained, never a repeated CQ.
 * This class only works out *what to propose* and keeps the contact's
 * state:
 *
 * - a contact **starts only from the operator**: [repond] (a decoded line
 *   chosen) or [appelleCq]. A station calling me while nothing was started
 *   is shown, never answered;
 * - **the answer follows what the station sent** ([repond]): its CQ → Tx1 (call with my grid);
 *   it calling me with its grid (or nothing) → Tx2 (my measured report); its report → Tx3
 *   (R and my measured report); its R-report → Tx4 (RR73); its RR73 or RRR → Tx5 (73); its
 *   plain 73 → the contact is closed, nothing to send. The station becomes the partner;
 * - what the partner sends ([recoit]) moves the *proposed* next message
 *   (Tx2 after its call, Tx3 after its report…): the text is ready, the
 *   operator decides whether and when to send it;
 * - after RR73 or 73 is sent, nothing more is proposed: the contact is
 *   offered to the log ([aNoter]), for the operator to confirm.
 *
 * Pure logic, the time given: everything here is tested without a radio.
 */
class Ft8Qso(moi: String = "", carre: String = "") {

    /** A decoded line, as the sequencer needs it. */
    data class Recu(
        val texte: String,
        val appelant: String?,
        val appele: String?,
        val locator: String?,
        /** Its SNR as heard here (the report to send it), dB. */
        val snrDb: Int,
        val frequenceHz: Int,
        /** Its slot's start (UTC ms). */
        val tranche: Long,
        /** Sent in an even slot. */
        val pair: Boolean,
    )

    enum class Etape(val libelle: String) {
        REPOS("au repos"),
        CQ("appel général (CQ)"),
        APPEL("appel de la station"),
        RAPPORT("envoi du rapport"),
        R_RAPPORT("envoi de R + rapport"),
        RR73("envoi de RR73"),
        FIN73("envoi de 73"),
        FINI("QSO terminé"),
    }

    /** A finished contact, offered to the log. */
    data class Fin(val indicatif: String, val carre: String, val rapportEnvoye: String, val rapportRecu: String, val quandMs: Long)

    var moi: String = moi.trim().uppercase()
        set(v) { field = v.trim().uppercase() }
    var carre: String = carre.trim().uppercase().take(4)
        set(v) { field = v.trim().uppercase().take(4) }

    /** The word of a directed call (« CQ POTA », « CQ DX »): one to four letters, as the message format has it; empty for a plain CQ. */
    var motCq: String = ""
        set(v) { field = v.trim().uppercase().takeIf { MOT_CQ.matches(it) } ?: "" }

    var etape = Etape.REPOS; private set
    var partenaire: String? = null; private set
    var sonCarre: String? = null; private set
    var rapportEnvoye: Int? = null; private set
    var rapportRecu: Int? = null; private set
    /** The message to send next, 1 to 6; 0: nothing (the contact over, or not started). */
    var prochain = 0; private set
    /** Our slot parity: even slots when true. */
    var pair = true; private set
    /** « RRR » rather than « RR73 » in Tx4 (when the partner should still say 73). */
    var rrr = false
    /** The contact over: offered to the log until noted or dismissed. */
    var aNoter: Fin? = null; private set
    /** Who began this contact: true when I called a station (its CQ, or by hand); false when it called me (answer to my CQ, or its call). Read only, for the page's overlay. */
    var jAppelle = false; private set
    /** What the last event did, for the status line. */
    var dernier = ""; private set
    /** When the partner last sent something for me (the end of its slot, UTC ms); 0: nothing since the contact began. */
    var dernierRetourMs = 0L; private set
    /**
     * Who to answer among the stations that answered my CQ in the same slots (several at once: a pile-up): the operator's criteria
     * ([Pileup]); null from it: none (e.g. all already worked on this pass). Not set: the first of the list. Only used when none is chosen yet.
     */
    var departage: ((List<Recu>) -> Recu?)? = null
    /**
     * Lines already read (slot, callsign, text), so a line is never read twice. By line, not by slot: the decoder publishes a slot in two
     * passes when the automation is on (quick, then deep), and a weak partner found by the deep pass only was never read once the slot was
     * marked by the quick pass's lines (audit 14/12, DÉFAUT 1).
     */
    private var lues = LinkedHashSet<String>()
    private fun cle(r: Recu) = r.tranche.toString() + "|" + (r.appelant?.let { base(it) } ?: "") + "|" + r.texte.trim().uppercase()
    /** Texts typed by the operator over the generated ones (index 0 = Tx1). */
    private val modifies = arrayOfNulls<String>(6)

    // --------------------------------------------------------------- messages

    /** Tx1 to Tx6 (empty when it cannot be made: no partner, no callsign). */
    fun messages(): List<String> = List(6) { i -> modifies[i] ?: genere(i + 1) }

    /** The message [n] (1 to 6) as generated, without the operator's edits. */
    fun genere(n: Int): String {
        val m = moi.takeIf { it.isNotBlank() } ?: return ""
        val g = carre.takeIf { Ft8Pliage.grille(it) != null }
        val mStd = Ft8.indicatifVers28(m) != null
        // A compound callsign goes in clear (type 4): no room for a word nor a square.
        if (n == 6) return if (mStd) listOfNotNull("CQ", motCq.takeIf { it.isNotEmpty() }, m, g).joinToString(" ") else "CQ $m"
        val p = partenaire ?: return ""
        val pStd = Ft8.indicatifVers28(p) != null
        val r = rapport(rapportEnvoye ?: -10)
        // Two standard callsigns: type 1 throughout. A compound one goes in clear when it can
        // (type 4 has no room for a grid or a report: those messages hash it instead).
        return when {
            mStd && pStd -> when (n) {
                1 -> listOfNotNull(p, m, g).joinToString(" "); 2 -> "$p $m $r"; 3 -> "$p $m R$r"
                4 -> "$p $m " + (if (rrr) "RRR" else "RR73"); else -> "$p $m 73"
            }
            mStd -> when (n) {
                1 -> listOfNotNull("<$p>", m, g).joinToString(" "); 2 -> "<$p> $m $r"; 3 -> "<$p> $m R$r"
                4 -> "$p <$m> " + (if (rrr) "RRR" else "RR73"); else -> "$p <$m> 73"
            }
            pStd -> when (n) {
                1 -> "<$p> $m"; 2 -> "$p <$m> $r"; 3 -> "$p <$m> R$r"
                4 -> "<$p> $m " + (if (rrr) "RRR" else "RR73"); else -> "<$p> $m 73"
            }
            else -> when (n) {
                1 -> "<$p> $m"; 2 -> "<$p> <$m> $r"; 3 -> "<$p> <$m> R$r"
                4 -> "<$p> $m " + (if (rrr) "RRR" else "RR73"); else -> "<$p> $m 73"
            }
        }
    }

    /** The text to send now, or null (nothing to send, or it cannot be packed). */
    fun aEnvoyer(): String? {
        if (prochain !in 1..6) return null
        return messages()[prochain - 1].takeIf { it.isNotBlank() && Ft8Pliage.plie(it) != null }
    }

    /** The operator's own text for Tx[n]; blank: back to the generated one. */
    fun edite(n: Int, texte: String) {
        if (n !in 1..6) return
        modifies[n - 1] = Ft8Pliage.normalise(texte).ifBlank { null }
    }

    /** The operator picks the next message. */
    fun choisit(n: Int) {
        if (n !in 0..6) return
        prochain = n
        if (n == 6) { etape = Etape.CQ } else if (n in 1..5) etape = etapeDe(n)
    }

    // --------------------------------------------------------------- the operator starts

    /** « Appeler CQ »: in even slots ([pair]) or odd ones. */
    fun appelleCq(pair: Boolean, t: Long) {
        nouveau(t)
        jAppelle = false
        this.pair = pair
        etape = Etape.CQ
        prochain = 6
        dernier = "appel général"
    }

    /**
     * Answer [r], chosen by the operator (a double-click on the line): its
     * station becomes the partner, in the slots opposite to its own; the
     * message follows from what it sent (a CQ or another's contact: Tx1;
     * it calling me: the next step, as if the sequence had read it).
     */
    fun repond(r: Recu, t: Long): String? {
        val lui = r.appelant ?: return "indicatif haché inconnu : impossible de répondre à cette ligne"
        if (base(lui) == base(moi)) return "c'est ta propre ligne"
        // The partner's own line while its contact is under way (a click on its RR73, an automatic answer): the contact goes on, its
        // reports are kept. Starting afresh here wiped the report received and replaced ours by its RR73's SNR (KB2M, 16/11).
        // Same for its sign-off (RR73, RRR, 73) once the contact is over and not yet logged: the click must not wipe the contact offered to the
        // log with both reports (a click on the partner's 73 started afresh and lost them). Its RR73 repeated asks for our 73 again.
        val memePartenaire = memeStation(partenaire, lui) && etape != Etape.REPOS
        val cloture = bout(r.texte) is Bout.Accuse
        // Its R-report again after our RR73 (it did not hear it): the same contact, our RR73 proposed again, never a new contact noted twice (DÉFAUT 3).
        val rRapportRepete = bout(r.texte) is Bout.RRapport && rr73Envoye && !fin73 && etape == Etape.FINI
        val suite = memePartenaire && ((etape != Etape.FINI && aNoter == null) || (cloture && (etape == Etape.FINI || aNoter != null)) || rRapportRepete)
        if (suite) {
            lues.add(cle(r))
            carreDe(r)?.let { if (sonCarre == null) sonCarre = it }
            avance(r, true)
        } else {
            val etaitCq = etape == Etape.CQ
            nouveau(t)
            jAppelle = !etaitCq && !pourMoi(r)
            partenaire = lui
            sonCarre = carreDe(r)
            rapportEnvoye = borne(r.snrDb)
            pair = !r.pair
            prochain = 1; etape = Etape.APPEL
            lues.add(cle(r))
            if (pourMoi(r)) avance(r, true)
        }
        dernier = "réponse à $lui"
        val b0 = bout(r.texte)
        if (suite && etape == Etape.FINI && b0 is Bout.Accuse && b0.mot != "73") { prochain = 5; etape = Etape.FIN73 }
        // A plain 73 closes the contact: nothing to answer (a courtesy 73 stays Tx5, by hand). RR73 and RRR do get our 73.
        val b = b0
        if (b is Bout.Accuse && b.mot == "73" && (prochain == 1 || (suite && etape == Etape.FINI))) {
            prochain = 0; etape = Etape.FINI
            dernier = "$lui : 73 reçu, contact clos"
            return "73 de $lui : le contact est clos, rien à envoyer (Tx5 pour un 73 de courtoisie)"
        }
        return null
    }

    /**
     * The grid a line gives, or null. « RR73 » looks like a square (field RR, square 73) but is the sign-off: a click on it (or a
     * decoder that left it as a locator) must give our 73, not a grid for the log.
     */
    private fun carreDe(r: Recu): String? = r.locator?.take(4)?.takeIf { it.uppercase() != "RR73" }

    private fun nouveau(t: Long) {
        partenaire = null; sonCarre = null; rapportEnvoye = null; rapportRecu = null
        aNoter = null; modifies.fill(null); lues.clear()
        fin73 = false; clos = false; rr73Envoye = false
        dernierRetourMs = 0L
        depuisMs = t
    }

    /** FT4 (7.5 s slots) rather than FT8. */
    var ft4 = false
    /** When the contact was started: only slots that closed after it are read. */
    private var depuisMs = 0L
    /** When the contact began (UTC ms), for the page's overlay; 0 before any. */
    val debutMs: Long get() = depuisMs

    // --------------------------------------------------------------- the sequence

    /**
     * The decodes of a slot that just closed. Only lines for me count;
     * from the partner once there is one, from the first station to answer
     * my CQ otherwise. [propose] true: the proposed next message moves with
     * what was heard (nothing is sent); false: what was heard is only noted.
     * True when something changed.
     */
    fun recoit(lignes: List<Recu>, propose: Boolean): Boolean {
        if (etape == Etape.REPOS) return false
        val nouvelles = lignes.filter { cle(it) !in lues && it.tranche + dureeTrancheMs(ft4) > depuisMs }
        nouvelles.forEach { lues.add(cle(it)) }
        if (lues.size > 400) lues = LinkedHashSet(lues.toList().takeLast(200))
        // Only the other slots: ours hold, on a satellite, our own signal coming back.
        val pourMoi = nouvelles.filter { pourMoi(it) && it.pair != pair }
        val p = partenaire
        // The partner's home call alone counts as the partner (its full call stays for our messages and the log); another compound form does not.
        val r = if (p != null) pourMoi.firstOrNull { memeStation(p, it.appelant) }
            else if (etape == Etape.CQ) pourMoi.filter { it.appelant != null }.let { c -> departage?.let { d -> d(c) } ?: if (departage == null) c.firstOrNull() else null } else null
        r ?: return false
        if (p == null) {
            partenaire = r.appelant
            rapportEnvoye = borne(r.snrDb)
        }
        return avance(r, propose)
    }

    /** What [r] (from the partner, for me) moves the sequence to. */
    private fun avance(r: Recu, propose: Boolean): Boolean {
        val b = bout(r.texte)
        val lui = partenaire ?: return false
        // Our report is the SNR of its latest line to us, as long as we have not sent it yet (WSJT-X does the same): the line we
        // clicked (its CQ, -06) is not the one that answers (-16, UA9APA 08/12). Once sent, it stays the same in R+report.
        if (rapportEnvoye == null || etape == Etape.CQ || etape == Etape.APPEL) rapportEnvoye = borne(r.snrDb)
        dernierRetourMs = r.tranche + dureeTrancheMs(ft4)
        val avant = prochain
        when (b) {
            is Bout.Grille -> { sonCarre = b.carre; if (propose && etape in setOf(Etape.CQ, Etape.APPEL)) va(2) }
            is Bout.Rien -> if (propose && etape in setOf(Etape.CQ, Etape.APPEL)) va(2)
            is Bout.Rapport -> { rapportRecu = b.db; if (propose && etape.ordinal <= Etape.RAPPORT.ordinal) va(3) }
            is Bout.RRapport -> {
                rapportRecu = b.db
                if (propose && etape != Etape.FIN73 && etape != Etape.FINI) va(4)
                // Its R-report again after our RR73: it did not hear it, our RR73 is proposed again (the contact stays over, noted once) (DÉFAUT 2).
                else if (propose && etape == Etape.FINI && rr73Envoye && !fin73) prochain = 4
            }
            is Bout.Accuse -> if (propose && etape != Etape.FINI) {
                // RRR or RR73: our 73 closes it. A 73: over, once reports were exchanged.
                if (b.mot != "73") va(5)
                else if (rapportRecu != null || etape == Etape.RR73 || etape == Etape.FIN73) termine(r.tranche)
            } else if (propose && b.mot != "73" && fin73) {
                // Its RR73 (or RRR) again after our 73: it did not hear it. Our 73 is proposed again (the contact stays over, noted once);
                // the operator sends it, or the automation does ([Ft8EmissionCoeur], twice at most) (F4EGM, 14/12).
                prochain = 5
            }
            is Bout.Autre -> Unit
        }
        dernier = "$lui : " + r.texte + (if (!propose) " (séquence manuelle : choisir le message)" else "")
        return prochain != avant || !propose
    }

    private fun va(n: Int) { prochain = n; etape = etapeDe(n) }

    private fun etapeDe(n: Int) = when (n) {
        1 -> Etape.APPEL; 2 -> Etape.RAPPORT; 3 -> Etape.R_RAPPORT; 4 -> Etape.RR73; 5 -> Etape.FIN73; 6 -> Etape.CQ; else -> Etape.REPOS
    }

    /**
     * Message [n] went out at [t]. After RR73 (or RRR) or 73, nothing more
     * is sent and the contact is offered to the log.
     */
    fun envoye(n: Int, t: Long) {
        if (n == 4 || n == 5) {
            val renvoi = n == 5 && fin73
            if (aNoter == null && !clos) aNoter = fin(t)
            prochain = 0
            if (n == 5 || !rrr) etape = Etape.FINI
            if (n == 5) fin73 = true
            if (n == 4) rr73Envoye = true
            dernier = if (n == 4) "RR73 envoyé : QSO à noter" else if (renvoi) "73 renvoyé : QSO déjà terminé" else "73 envoyé : QSO terminé"
        }
    }

    private fun termine(t: Long) {
        prochain = 0; etape = Etape.FINI
        if (aNoter == null && !clos) aNoter = fin(t)
    }

    private fun fin(t: Long): Fin? {
        val p = partenaire ?: return null
        return Fin(p, sonCarre.orEmpty(), rapportEnvoye?.let { rapport(it) }.orEmpty(), rapportRecu?.let { rapport(it) }.orEmpty(), t)
    }

    /** The contact offered to the log, noted or dismissed: never offered again (a 73 sent again after its repeated RR73). */
    fun oublieFin() { if (aNoter != null) clos = true; aNoter = null }

    /** Our RR73 (or RRR) went out in this contact: a repeated R-report of the partner proposes it again. */
    var rr73Envoye = false; private set

    /**
     * Our RRR went out and the partner's next slot brought no 73 (nor its R-report again): the contact is over (it was noted with the RRR).
     * Without it the sequence stayed at RR73 and the automation answered nobody any more (DÉFAUT 8).
     */
    fun clotApresRrr() { if (etape == Etape.RR73 && rr73Envoye) { etape = Etape.FINI; prochain = 0 } }

    /** Our 73 went out in this contact: a repeated RR73 (or RRR) of the partner proposes it again. */
    var fin73 = false; private set
    /** This contact was noted (or dismissed) already: it is not offered to the log a second time. */
    private var clos = false

    /** Halt: nothing more to send; the partner and the messages stay on screen. */
    fun arrete() { if (etape == Etape.CQ) etape = Etape.REPOS; prochain = 0 }

    /** Everything forgotten (a new mode, a new callsign). */
    fun efface() { nouveau(depuisMs); etape = Etape.REPOS; prochain = 0; dernier = "" }

    /**
     * A guessed (a priori) message of the partner is the very next one the contact waits for: its report after my call, its
     * R-report after my report, its RRR / RR73 / 73 after my R-report, its 73 after my RR73. Anything else guessed (an RR73 before
     * any report, a report again, a CQ) is not taken: on 12/12 a guessed R-report sent the RR73 and wrote a contact to the log.
     */
    fun devinAttendu(texte: String): Boolean = when (val b = bout(texte)) {
        is Bout.Rapport -> etape == Etape.APPEL
        is Bout.RRapport -> etape == Etape.RAPPORT
        is Bout.Accuse -> etape == Etape.R_RAPPORT || (etape == Etape.RR73 && b.mot == "73")
        else -> false
    }

    /** [r] is a general call (CQ…), not for a station in particular. */
    fun estCq(r: Recu): Boolean = r.texte.trim().uppercase().startsWith("CQ ") || r.texte.trim().uppercase() == "CQ"

    /** [r] is addressed to me (and not sent by me). */
    fun pourMoi(r: Recu): Boolean = pourMoiPrive(r)

    private fun pourMoiPrive(r: Recu): Boolean {
        if (moi.isBlank()) return false
        val premier = r.texte.trim().split(Regex("\\s+")).firstOrNull()?.removePrefix("<")?.removeSuffix(">") ?: return false
        val a = r.appele ?: premier
        return base(a) == base(moi) && (r.appelant == null || base(r.appelant) != base(moi))
    }

    // --------------------------------------------------------------- what a message ends with

    sealed class Bout {
        data class Grille(val carre: String) : Bout()
        data class Rapport(val db: Int) : Bout()
        data class RRapport(val db: Int) : Bout()
        data class Accuse(val mot: String) : Bout()
        object Rien : Bout()
        object Autre : Bout()
    }

    companion object {
        /** A directed CQ's word. */
        val MOT_CQ = Regex("[A-Z]{1,4}")
        /** What follows the two callsigns of [texte]. */
        fun bout(texte: String): Bout {
            val mots = texte.trim().uppercase().split(Regex("\\s+"))
            if (mots.size < 2 || mots[0] == "CQ") return Bout.Autre
            val reste = mots.drop(2)
            if (reste.isEmpty()) return Bout.Rien
            val m = reste.joinToString(" ")
            return when {
                m == "RRR" || m == "RR73" || m == "73" -> Bout.Accuse(m)
                Regex("R[+-]\\d{1,2}").matches(m) -> Bout.RRapport(m.substring(1).toInt())
                Regex("[+-]\\d{1,2}").matches(m) -> Bout.Rapport(m.toInt())
                Regex("R [A-R]{2}\\d\\d").matches(m) -> Bout.Grille(m.substring(2))
                Regex("[A-R]{2}\\d\\d").matches(m) -> Bout.Grille(m)
                else -> Bout.Autre
            }
        }

        /**
         * The reports exchanged with [lui], read back from the lines heard ([recentsDabord]: newest first, mine included when heard on the
         * satellite's downlink), for a contact logged by hand whose reports are missing: (sent, received), each null when not found.
         * The search stops at a CQ of either station, so the reports of an earlier contact with the same callsign are never taken.
         */
        fun rapportsRetrouves(recentsDabord: List<Recu>, moi: String, lui: String): Pair<String?, String?> {
            var envoye: String? = null; var recu: String? = null
            for (r in recentsDabord) {
                val de = r.appelant?.let { base(it) }
                val a = r.appele?.let { base(it) } ?: r.texte.trim().split(Regex("\\s+")).firstOrNull()?.let { base(it) }
                val estCq = r.texte.trim().uppercase().let { it == "CQ" || it.startsWith("CQ ") }
                if (estCq && (de == base(moi) || de == base(lui))) break
                val db = when (val b = bout(r.texte)) { is Bout.Rapport -> b.db; is Bout.RRapport -> b.db; else -> continue }
                if (envoye == null && de == base(moi) && a == base(lui)) envoye = rapport(db)
                else if (recu == null && de == base(lui) && a == base(moi)) recu = rapport(db)
                if (envoye != null && recu != null) break
            }
            return envoye to recu
        }

        /** A report as sent: "-07", "+05". */
        fun rapport(db: Int): String { val d = borne(db); return (if (d >= 0) "+" else "-") + abs(d).toString().padStart(2, '0') }

        fun borne(db: Int): Int = db.coerceIn(Ft8Pliage.RAPPORT_MIN, Ft8Pliage.RAPPORT_MAX)

        fun base(c: String): String = Ft8Veille.base(c.removePrefix("<").removeSuffix(">"))

        private fun nu(c: String?): String = c.orEmpty().trim().removePrefix("<").removeSuffix(">").uppercase()

        /**
         * [entendu] is the station worked as [partenaire]: the same callsign, or one of the two is the other's home call alone. A station
         * on a compound callsign often answers with its home call only (« F4IOZ R1CR -11 » while worked as SM/R1CR), and the log keeps the
         * full one. Two different compound forms are two stations: EA8/R1CR does not take a contact with SM/R1CR, nor F5ABC/M one with F5ABC/P.
         */
        fun memeStation(partenaire: String?, entendu: String?): Boolean {
            val a = nu(partenaire); val b = nu(entendu)
            if (a.isEmpty() || b.isEmpty() || a == "..." || b == "...") return false
            if (a == b) return true
            if (base(a) != base(b)) return false
            return '/' !in a || '/' !in b
        }

        private val SIGNATURES = setOf("73", "RR73", "RRR", "TNX", "TU", "GL", "CQ", "DE", "QRZ")
        private val RAPPORT_MOT = Regex("R?[+-]\\d{1,2}")

        /**
         * [mot] can name a station on the air: letters and at least one digit, an optional '/', 3 to 13 characters; never a sign-off nor a
         * report (« 73 », « RR73 », « RRR », « -05 », « R+03 »). A free text « LY1R 73 » must not make a station called « 73 » (nor « RR73 »).
         */
        fun estIndicatif(mot: String?): Boolean {
            val c = nu(mot)
            if (c.length !in 3..13 || c in SIGNATURES || RAPPORT_MOT.matches(c)) return false
            if (c.any { !(it in 'A'..'Z' || it in '0'..'9' || it == '/') }) return false
            return c.any { it in 'A'..'Z' } && c.any { it in '0'..'9' }
        }

        /** [mot] ends a two-word free text a station sends to nobody (« LY1R 73 », « LY1R RR73 », « LY1R -05 »): a sign-off or a report. */
        fun estFinLibre(mot: String): Boolean = mot.trim().uppercase().let { it == "73" || it == "RR73" || it == "RRR" || RAPPORT_MOT.matches(it) }

        // ----------------------------------------------------------- slots and timing

        fun dureeTrancheMs(ft4: Boolean): Long = if (ft4) 7_500L else 15_000L

        /** The slot number holding [t]. */
        fun tranche(t: Long, ft4: Boolean): Long = Math.floorDiv(t, dureeTrancheMs(ft4))

        fun estPaire(numero: Long): Boolean = Math.floorMod(numero, 2L) == 0L

        /** A station on time starts sending this far into its slot. */
        const val DEBUT_MS = 500L

        /**
         * The latest start (ms into the slot): later, an FT8 transmission
         * would run into the next slot (12.64 s from 2 s ends at 14.8 s),
         * and an FT4 one beyond what the stations' decoders search.
         */
        fun debutMaxMs(ft4: Boolean): Long = if (ft4) 1_300L else 2_000L

        /** The clock's limit for transmitting (s): FT4 half a second, FT8 one. */
        fun horlogeMaxS(ft4: Boolean): Double = if (ft4) 0.5 else 1.0

        /** Why our clock forbids transmitting ([decalageS] read from the stations' DT, null: unknown), or null. */
        fun refusHorloge(decalageS: Double?, ft4: Boolean): String? {
            val d = decalageS ?: return null
            val max = horlogeMaxS(ft4)
            if (abs(d) <= max) return null
            return "horloge du PC décalée de " + (if (d > 0) "+" else "−") + "%.1f".format(java.util.Locale.FRANCE, abs(d)) +
                " s (au-delà de ±" + "%.1f".format(java.util.Locale.FRANCE, max) + " s en " + (if (ft4) "FT4" else "FT8") +
                ") : la synchroniser (NTP) avant d'émettre"
        }

        /** Bandwidth of one transmission (Hz): 8 × 6.25 for FT8, 4 × 20.83 for FT4. */
        fun largeurHz(ft4: Boolean): Int = if (ft4) 84 else 50

        /**
         * A clear audio frequency to transmit on: [voulue] when no station
         * decoded lately ([occupees], their lowest tones) overlaps it,
         * otherwise the nearest that is clear within [bas]..[haut] (10 Hz
         * steps). Null when the whole range is taken.
         */
        fun frequenceLibre(occupees: Collection<Int>, voulue: Int, ft4: Boolean, bas: Int = 300, haut: Int = 2_700): Int? {
            val l = largeurHz(ft4)
            val marge = 10
            fun libre(f: Int) = f >= bas && f + l <= haut && occupees.none { o -> f < o + l + marge && o < f + l + marge }
            if (libre(voulue)) return voulue
            for (d in 10..(haut - bas) step 10) {
                if (libre(voulue - d)) return voulue - d
                if (libre(voulue + d)) return voulue + d
            }
            return null
        }
    }
}

/**
 * Where an FT8/FT4 transmission lands through a linear transponder: the
 * audio offset added to the rig's uplink dial (taken off on an inverting
 * transponder, the uplink then in LSB), and heard back on the downlink at
 * the same offset above its dial (USB). The rig's dials are the Doppler
 * loop's, already corrected (and shifted by the satellite's own TX offset).
 */
object Ft8Montee {

    /** The uplink frequency (sky Hz) the tones start on, the dial at [monteeHz]. */
    fun montee(monteeHz: Long, audioHz: Int, inverse: Boolean): Long = if (inverse) monteeHz - audioHz else monteeHz + audioHz

    /** The downlink frequency (sky Hz) our lowest tone comes back on, the RX dial at [descenteHz] (USB). */
    fun descente(descenteHz: Long, audioHz: Int): Long = descenteHz + audioHz

    /**
     * Why the signal falls outside the transponder's uplink passband
     * [bas]..[haut] (rest frequencies, the signal brought back to rest by
     * [rangeRateKmS]), or null when inside.
     */
    fun horsBande(monteeHz: Long, audioHz: Int, largeurHz: Int, inverse: Boolean, rangeRateKmS: Double, bas: Long, haut: Long): String? {
        val f1 = montee(monteeHz, audioHz, inverse)
        val f2 = if (inverse) f1 - largeurHz else f1 + largeurHz
        // Back to what the satellite receives: the uplink was raised by the Doppler, the satellite hears it at rest.
        val r1 = Math.round(f1 / (1.0 + rangeRateKmS / 299_792.458))
        val r2 = Math.round(f2 / (1.0 + rangeRateKmS / 299_792.458))
        val lo = minOf(bas, haut); val hi = maxOf(bas, haut)
        return if (minOf(r1, r2) < lo || maxOf(r1, r2) > hi)
            "le signal sortirait de la bande passante montante du transpondeur (" + "%.3f".format(java.util.Locale.FRANCE, lo / 1e6) +
                " – " + "%.3f".format(java.util.Locale.FRANCE, hi / 1e6) + " MHz) : rapprocher l'accord du milieu ou changer la fréquence audio"
        else null
    }
}

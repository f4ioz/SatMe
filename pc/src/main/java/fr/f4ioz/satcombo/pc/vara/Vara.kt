/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc.vara

import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.Socket

/*
 * Written after TellusMe's VARA client (the same author's, read for it, docs/VARA.fr.md there), cut down to what a
 * satellite modem needs. VARA is a closed Windows program the operator installs: SatMe only talks to it over TCP
 * and contains none of it. The protocol of VarAC above VARA is not published and its terms forbid reverse
 * engineering: nothing here drives or imitates VarAC.
 */

/**
 * What a VARA modem says on its command port: ASCII lines ended by a carriage return alone. Source of each line:
 * « VARA Protocol Native TNC Commands », EA5HVK (revision of 10 October 2025, linked from rosmodem.wordpress.com),
 * as summarised in TellusMe's docs/VARA.fr.md; not re-checked against the document here, nor against a real VARA SAT.
 */
sealed class MessageVara {
    /** `CONNECTED <src> <dst> [<bw>]`: HF adds the bandwidth, SAT has none. */
    data class Connecte(val source: String, val destination: String) : MessageVara()
    /** `DISCONNECTED`. */
    object Deconnecte : MessageVara()
    /** `PTT ON` / `PTT OFF`: the modem asks its client to key the transmitter. */
    data class Ptt(val on: Boolean) : MessageVara()
    /** `BUFFER n`: bytes still to send. */
    data class Tampon(val octets: Int) : MessageVara()
    /** `BUSY ON` / `BUSY OFF`: the channel's state. */
    data class Occupe(val on: Boolean) : MessageVara()
    /** `PENDING` (a connect request is being decoded) / `CANCELPENDING`. */
    data class EnAttente(val on: Boolean) : MessageVara()
    object Vivant : MessageVara()
    object CarteSonPerdue : MessageVara()
    /** `CQFRAME <src> [<bw>]`: a CQ heard. */
    data class Cq(val source: String) : MessageVara()
    /** `SN <dB>`. */
    data class Sn(val db: Double) : MessageVara()
    /** `BITRATE (<level>) <n> BPS`. */
    data class Debit(val niveau: Int?, val bps: Int) : MessageVara()
    data class Version(val texte: String) : MessageVara()
    data class Enregistre(val indicatif: String) : MessageVara()
    object Ok : MessageVara()
    object Refuse : MessageVara()
    data class Autre(val ligne: String) : MessageVara()

    companion object {
        fun lis(ligne: String): MessageVara {
            val l = ligne.trim()
            val m = l.split(Regex("\\s+"))
            val tete = m.firstOrNull()?.uppercase().orEmpty()
            return when {
                tete == "CONNECTED" && m.size >= 3 -> Connecte(m[1], m[2])
                l.equals("DISCONNECTED", true) -> Deconnecte
                l.equals("PTT ON", true) -> Ptt(true)
                l.equals("PTT OFF", true) -> Ptt(false)
                tete == "BUFFER" && m.size == 2 && m[1].toIntOrNull() != null -> Tampon(m[1].toInt())
                l.equals("BUSY ON", true) -> Occupe(true)
                l.equals("BUSY OFF", true) -> Occupe(false)
                l.equals("PENDING", true) -> EnAttente(true)
                l.equals("CANCELPENDING", true) -> EnAttente(false)
                tete == "REGISTERED" && m.size == 2 -> Enregistre(m[1])
                l.equals("IAMALIVE", true) -> Vivant
                l.equals("MISSING SOUNDCARD", true) -> CarteSonPerdue
                tete == "CQFRAME" && m.size >= 2 -> Cq(m[1])
                tete == "SN" && m.size == 2 && m[1].replace(',', '.').toDoubleOrNull() != null -> Sn(m[1].replace(',', '.').toDouble())
                tete == "BITRATE" -> {
                    val niveau = Regex("\\((\\d+)\\)").find(l)?.groupValues?.get(1)?.toIntOrNull()
                    val bps = m.drop(1).filterNot { it.startsWith("(") }.firstNotNullOfOrNull { it.toIntOrNull() }
                    if (bps != null) Debit(niveau, bps) else Autre(l)
                }
                tete == "VERSION" && m.size >= 2 -> Version(l.substring(7).trim())
                l.equals("OK", true) -> Ok
                l.equals("WRONG", true) -> Refuse
                else -> Autre(l)
            }
        }
    }
}

/**
 * The link to a VARA modem: its command port ([port], 8300 by default) and its data port (the next one).
 *
 * **Two kinds of command.** [envoie] sends only the commands of [RECEPTION], none of which keys the transmitter; the
 * first one, at opening, is `LISTEN OFF`, so that the modem answers no incoming call by itself. The commands that
 * make the modem transmit ([EMISSION]: a call, a CQ, answering calls) go through [envoieEmission], which only
 * [fr.f4ioz.satcombo.pc.vara.VaraSatPc] calls, after the session guard ([GardeSessionVara]) allowed it, on the
 * operator's click. The modem's `PTT ON` is handed to [surPtt] (the guard decides); with no one listening nothing is
 * keyed. Closing the command port may make VARA quit: [ferme] is only for the end of a session; it is never probed.
 */
class LienVara(
    val hote: String = "127.0.0.1",
    val port: Int = PORT,
    private val indicatif: String = "",
    private val horloge: () -> Long = System::currentTimeMillis,
    private val delaiMs: Int = 3_000,
) {
    @Volatile var ouvert = false; private set
    @Volatile var erreur = ""; private set
    @Volatile var version = ""; private set
    @Volatile var occupe = false; private set
    @Volatile var ptt = false; private set
    @Volatile var pttVus = 0; private set
    @Volatile var sn: Double? = null; private set
    @Volatile var debit: MessageVara.Debit? = null; private set
    @Volatile var enregistre = ""; private set
    @Volatile var liaison: MessageVara.Connecte? = null; private set
    @Volatile var enAttente = false; private set
    @Volatile var carteSonPerdue = false; private set
    @Volatile var vivantMs = 0L; private set
    @Volatile var tampon = 0; private set
    @Volatile var octetsRecus = 0L; private set
    @Volatile var octetsEnvoyes = 0L; private set
    /** The modem's PTT line (on, off), on the reader's thread: the guard's business, never this class's. */
    @Volatile var surPtt: ((Boolean) -> Unit)? = null
    /** A link made (the other station) or ended (null). */
    @Volatile var surLiaison: ((MessageVara.Connecte?) -> Unit)? = null
    /** A CQ heard. */
    @Volatile var surCq: ((String) -> Unit)? = null
    /** Text arriving on the data port (a link's stream), as it comes. */
    @Volatile var surTexte: ((String) -> Unit)? = null
    /** The data port's bytes as they come, untouched (TM1 files, Winlink's B2F); when set, [surTexte] is not called. */
    @Volatile var surOctets: ((ByteArray, Int) -> Unit)? = null
    /** The link to the modem is lost or closed. */
    @Volatile var surFin: (() -> Unit)? = null
    private val journal = ArrayDeque<String>()
    private var commande: Socket? = null
    private var donnees: Socket? = null

    fun lignes(): List<String> = synchronized(journal) { journal.toList() }
    private fun note(l: String) = synchronized(journal) { journal.addLast(l); while (journal.size > JOURNAL) journal.removeFirst() }

    /** Opens the ports and puts the modem in `LISTEN OFF`. Null when open, else why not. */
    fun ouvre(): String? {
        ferme()
        erreur = ""
        return try {
            fun vers(p: Int): Socket { val x = Socket(); x.connect(InetSocketAddress(hote, p), delaiMs); x.tcpNoDelay = true; return x }
            val c = vers(port)
            commande = c
            donnees = runCatching { vers(port + 1) }.getOrNull()
            ouvert = true
            vivantMs = horloge()
            fil("vara-commande") { lisCommandes(c.getInputStream()) }
            donnees?.let { d -> fil("vara-donnees") { lisDonnees(d.getInputStream()) } }
            envoie("LISTEN OFF")
            envoie("VERSION")
            if (indicatif.isNotEmpty()) envoie("MYCALL $indicatif")
            null
        } catch (e: Exception) {
            ferme()
            ("modem VARA injoignable sur $hote:$port (${e.message ?: e.javaClass.simpleName}) : VARA SAT est-il lancé, et son port de commande est-il bien $port ?").also { erreur = it }
        }
    }

    fun ferme() {
        val etait = ouvert
        ouvert = false; ptt = false; liaison = null; enAttente = false
        for (s in listOf(commande, donnees)) runCatching { s?.close() }
        commande = null; donnees = null
        if (etait) runCatching { surFin?.invoke() }
    }

    private fun ecris(c: String): String? {
        val s = commande ?: return "modem VARA non connecté"
        return try {
            synchronized(s) { s.getOutputStream().apply { write((c + "\r").toByteArray(Charsets.US_ASCII)); flush() } }
            note("→ $c"); null
        } catch (e: Exception) { perdu(e); erreur }
    }

    /** Sends a command of [RECEPTION] and nothing else: null when sent, else why not. */
    fun envoie(cmd: String): String? {
        val c = cmd.trim().uppercase()
        if (RECEPTION.none { c == it || (it == "MYCALL" && c.matches(Regex("MYCALL $APPEL"))) }) return "« ${c.take(24)} » : commande refusée, SatMe n'envoie au modem VARA que des commandes de réception"
        return ecris(c)
    }

    /**
     * A command that makes the modem transmit, or stops it: [EMISSION]'s shapes only. Null when sent, else why not.
     * The caller is [VaraSatPc], after the session guard allowed it (`ABORT`, `DISCONNECT`, `LISTEN OFF` stop things).
     */
    fun envoieEmission(c: String): String? {
        val u = c.trim().uppercase()
        if (EMISSION.none { it.matches(u) }) return "« ${u.take(24)} » : commande d'émission inconnue"
        return ecris(u)
    }

    /** Bytes to the linked station (the data port), as they are: the modem sends them on its next turn. Null when written. */
    fun ecrisOctets(o: ByteArray): String? {
        val d = donnees ?: return "port de données du modem fermé"
        if (liaison == null) return "aucune station reliée"
        return try { synchronized(d) { d.getOutputStream().apply { write(o); flush() } }; octetsEnvoyes += o.size; null } catch (e: Exception) { e.message ?: "écriture impossible" }
    }

    /** Text to the linked station (the data port): the modem sends it on its next turn. Null when written. */
    fun ecrisTexte(t: String): String? {
        val d = donnees ?: return "port de données du modem fermé"
        if (liaison == null) return "aucune station reliée"
        return try { synchronized(d) { d.getOutputStream().apply { write(t.toByteArray(Charsets.ISO_8859_1)); flush() } }; octetsEnvoyes += t.length; null } catch (e: Exception) { e.message ?: "écriture impossible" }
    }

    private fun fil(nom: String, f: () -> Unit) = Thread({ runCatching(f).onFailure { if (ouvert) perdu(it) } }, nom).apply { isDaemon = true; start() }

    private fun perdu(e: Throwable) {
        erreur = "liaison au modem VARA perdue (${e.message ?: e.javaClass.simpleName})"
        ferme()
    }

    private fun lisCommandes(flux: InputStream) {
        val l = StringBuilder()
        val b = ByteArray(1024)
        while (true) {
            val n = flux.read(b)
            if (n < 0) throw java.io.EOFException("le modem a fermé la liaison")
            for (k in 0 until n) {
                val c = b[k].toInt() and 0xFF
                if (c == 13 || c == 10) { if (l.isNotEmpty()) { recoit(l.toString()); l.setLength(0) } }
                else if (l.length < 512) l.append(if (c in 32..126) c.toChar() else '?')
            }
        }
    }

    internal fun recoit(ligne: String) {
        val m = MessageVara.lis(ligne)
        if (m !is MessageVara.Vivant) note("← $ligne")
        when (m) {
            is MessageVara.Vivant -> vivantMs = horloge()
            is MessageVara.Version -> version = m.texte
            is MessageVara.Occupe -> occupe = m.on
            is MessageVara.Ptt -> { ptt = m.on; if (m.on) pttVus++; runCatching { surPtt?.invoke(m.on) } }
            is MessageVara.Sn -> sn = m.db
            is MessageVara.Tampon -> tampon = m.octets
            is MessageVara.Debit -> debit = m
            is MessageVara.Enregistre -> enregistre = m.indicatif
            is MessageVara.EnAttente -> enAttente = m.on
            is MessageVara.Connecte -> { liaison = m; enAttente = false; runCatching { surLiaison?.invoke(m) } }
            is MessageVara.Deconnecte -> { liaison = null; enAttente = false; runCatching { surLiaison?.invoke(null) } }
            is MessageVara.CarteSonPerdue -> carteSonPerdue = true
            is MessageVara.Cq -> runCatching { surCq?.invoke(m.source) }
            else -> Unit
        }
    }

    private fun lisDonnees(flux: InputStream) {
        val b = ByteArray(2048)
        while (true) {
            val n = flux.read(b); if (n < 0) return
            octetsRecus += n
            val brut = surOctets
            if (brut != null) { runCatching { brut(b, n) }; continue }
            val t = String(b, 0, n, Charsets.ISO_8859_1).map { c -> if (c == '\r' || c == '\n' || c.code in 32..126 || c.code in 160..255) c else '·' }.joinToString("")
            runCatching { surTexte?.invoke(t) }
        }
    }

    fun json(): JSONObject = JSONObject().put("ouvert", ouvert).put("erreur", erreur).put("hote", hote).put("port", port)
        .put("version", version).put("occupe", occupe).put("ptt", ptt).put("pttVus", pttVus)
        .put("sn", sn ?: JSONObject.NULL).put("bps", debit?.bps ?: JSONObject.NULL).put("niveau", debit?.niveau ?: JSONObject.NULL)
        .put("enregistre", enregistre).put("carteSonPerdue", carteSonPerdue).put("tampon", tampon).put("enAttente", enAttente)
        .put("liaison", liaison?.let { JSONObject().put("source", it.source).put("destination", it.destination) } ?: JSONObject.NULL)
        .put("silenceS", if (ouvert) (horloge() - vivantMs) / 1000 else JSONObject.NULL).put("journal", JSONArray(lignes()))

    companion object {
        const val PORT = 8300
        private const val JOURNAL = 60
        private const val APPEL = "[A-Z0-9]{3,7}(-(1[0-5]|[1-9]|T|R|X|L))?"
        /** The commands that never key the transmitter (sources: the command document cited above). */
        val RECEPTION = listOf("LISTEN OFF", "VERSION", "MYCALL")
        /**
         * The commands that make the modem transmit, or stop it. `CQFRAME`, `CONNECT`, `LISTEN ON`, `DISCONNECT`,
         * `ABORT`, `CLEANTXBUFFER` come from the command document cited above (and the modem's ChangeLog for
         * `CLEANTXBUFFER`: « erases the transmission buffer, in case the transmission has not started yet »).
         */
        val EMISSION = listOf(Regex("CQFRAME $APPEL"), Regex("CONNECT $APPEL $APPEL"), Regex("LISTEN ON"), Regex("LISTEN OFF"), Regex("DISCONNECT"), Regex("ABORT"), Regex("CLEANTXBUFFER"))
    }
}

/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc.vara

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/*
 * Winlink's B2F (« FBB compressed forwarding », version B2), the client side, written for SatMe from these sources (read, not copied):
 *  - « Winlink Data Flow and Data Packaging », Winlink Development Team (2017),
 *    winlink.org/sites/default/files/downloads/winlink_data_flow_and_data_packaging.pdf: the secure login, the proposals, the
 *    framing of a compressed message (SOH, STX blocks, EOT and its checksum), the message's headers;
 *  - F6FBB's « FBB forward protocol » page, www.f6fbb.org/protocole.html: the FS answers, FF, FQ, the B1/B2 compressed form;
 *  - the client Pat and its library wl2k-go (github.com/la5nta/pat, github.com/la5nta/wl2k-go, MIT licence), packages `fbb`
 *    and `lzhuf`: how a real client orders its handshake, the secure login's salt and test vectors.
 * The page winlink.org/B2F could not be read (it asks a browser check).
 */

/** One Winlink message (B2F's format): headers, an empty line, the body, then each attachment. */
class MessageWinlink(
    val mid: String,
    val date: String,
    val de: String,
    val a: List<String>,
    val cc: List<String> = emptyList(),
    val sujet: String,
    val corps: ByteArray,
    val fichiers: List<Pair<String, ByteArray>> = emptyList(),
    val type: String = "Private",
    val mbo: String = de,
) {
    val texte: String get() = String(corps, Charsets.ISO_8859_1)

    /** The message as B2F carries it: lines ended by CR LF, « Mid » first; the text in ISO-8859-1. */
    fun octets(): ByteArray {
        val o = ByteArrayOutputStream()
        fun l(k: String, v: String) = o.write("$k: $v\r\n".toByteArray(Charsets.ISO_8859_1))
        l("Mid", mid); l("Body", corps.size.toString()); l("Content-Transfer-Encoding", "8bit"); l("Content-Type", "text/plain; charset=ISO-8859-1"); l("Date", date)
        for ((nom, b) in fichiers) l("File", "${b.size} $nom")
        l("From", de); l("Mbo", mbo); l("Subject", sujet)
        for (x in a) l("To", x)
        for (x in cc) l("Cc", x)
        l("Type", type)
        o.write("\r\n".toByteArray())
        o.write(corps)
        if (fichiers.isNotEmpty()) { o.write("\r\n".toByteArray()); for ((_, b) in fichiers) { o.write(b); o.write("\r\n".toByteArray()) } }
        return o.toByteArray()
    }

    companion object {
        val DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm").withZone(ZoneOffset.UTC)
        private val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"

        /** A message id of 12 characters, unique enough: a hash of the time and the call sign, in base 32. */
        fun nouveauMid(indicatif: String, ms: Long, sel: Long = System.nanoTime()): String {
            val h = MessageDigest.getInstance("MD5").digest("$ms-$sel-${indicatif.uppercase()}".toByteArray())
            return (0 until 12).map { ALPHABET[(h[it].toInt() and 0xff) % 32] }.joinToString("")
        }

        /** A new message from [de] (a text typed in SatMe: its line ends made CR LF). */
        fun nouveau(de: String, a: List<String>, sujet: String, texte: String, fichiers: List<Pair<String, ByteArray>>, ms: Long, cc: List<String> = emptyList()): MessageWinlink =
            MessageWinlink(nouveauMid(de, ms), DATE.format(Instant.ofEpochMilli(ms)), de.uppercase(), a, cc, sujet.replace(Regex("[\\r\\n]+"), " ").take(128),
                texte.replace("\r\n", "\n").replace("\r", "\n").replace("\n", "\r\n").toByteArray(Charsets.ISO_8859_1), fichiers)

        /** B2F's bytes → a message; an exception when they are not one. */
        fun lis(b: ByteArray): MessageWinlink {
            var i = 0
            val tetes = ArrayList<Pair<String, String>>()
            while (true) {
                val fin = (i until b.size - 1).firstOrNull { b[it] == '\r'.code.toByte() && b[it + 1] == '\n'.code.toByte() } ?: throw IllegalArgumentException("en-têtes sans fin")
                val ligne = String(b, i, fin - i, Charsets.ISO_8859_1); i = fin + 2
                if (ligne.isEmpty()) break
                val k = ligne.substringBefore(':', ""); if (k.isNotEmpty()) tetes += k.trim() to ligne.substringAfter(':').trim()
            }
            fun t(k: String) = tetes.firstOrNull { it.first.equals(k, true) }?.second.orEmpty()
            fun ts(k: String) = tetes.filter { it.first.equals(k, true) }.map { it.second }
            val n = t("Body").toIntOrNull() ?: throw IllegalArgumentException("« Body » manque")
            require(i + n <= b.size) { "corps plus court qu'annoncé" }
            val corps = b.copyOfRange(i, i + n); i += n
            val fichiers = ArrayList<Pair<String, ByteArray>>()
            val decl = ts("File")
            if (decl.isNotEmpty()) i += 2
            for (f in decl) {
                val taille = f.substringBefore(' ').toIntOrNull() ?: throw IllegalArgumentException("« File » illisible")
                require(i + taille <= b.size) { "pièce jointe plus courte qu'annoncé" }
                fichiers += f.substringAfter(' ').trim() to b.copyOfRange(i, i + taille); i += taille + 2
            }
            return MessageWinlink(t("Mid"), t("Date"), t("From"), ts("To"), ts("Cc"), t("Subject"), corps, fichiers, t("Type").ifEmpty { "Private" }, t("Mbo").ifEmpty { t("From") })
        }
    }
}

/** What both sides of B2F compute the same way. */
object B2f {
    /**
     * Winlink's secure login: the answer to the challenge « ;PQ: » is MD5(challenge + password + this salt); its first four bytes
     * taken low byte first, the top two bits cleared, written in decimal, the last 8 digits. The salt is the one paclink-unix and
     * wl2k-go (fbb/secure.go) carry. The password itself never leaves the PC: only this answer does.
     */
    private val SEL = intArrayOf(77, 197, 101, 206, 190, 249, 93, 200, 51, 243, 93, 237, 71, 94, 239, 138, 68, 108, 70, 185, 225, 137, 217, 16,
        51, 122, 193, 48, 194, 195, 198, 175, 172, 169, 70, 84, 61, 62, 104, 186, 114, 52, 61, 168, 66, 129, 192, 208,
        187, 249, 232, 193, 41, 113, 41, 45, 240, 16, 29, 228, 208, 228, 61, 20).map { it.toByte() }.toByteArray()

    fun reponseConnexion(defi: String, mdp: String): String {
        val h = MessageDigest.getInstance("MD5").digest(defi.toByteArray(Charsets.ISO_8859_1) + mdp.toByteArray(Charsets.ISO_8859_1) + SEL)
        val v = ((h[3].toLong() and 0x3f) shl 24) or ((h[2].toLong() and 0xff) shl 16) or ((h[1].toLong() and 0xff) shl 8) or (h[0].toLong() and 0xff)
        return "%08d".format(v).takeLast(8)
    }

    /** One proposal: « FC EM <mid> <size> <compressed size> 0 ». */
    data class Proposition(val mid: String, val taille: Int, val tailleCompressee: Int) {
        fun ligne() = "FC EM $mid $taille $tailleCompressee 0"
        companion object {
            fun lis(l: String): Proposition? {
                val m = l.trim().split(Regex("\\s+"))
                if (m.size < 6 || m[0] != "FC" || (m[1] != "EM" && m[1] != "CM") || m[2].length !in 1..12) return null
                return Proposition(m[2], m[3].toIntOrNull() ?: return null, m[4].toIntOrNull() ?: return null)
            }
        }
    }

    /** The « F> » checksum of a block of proposals: every byte of their lines, CR included, summed, negated, low byte. */
    fun somme(lignes: List<String>): Int = (-(lignes.sumOf { l -> l.sumOf { it.code } + 13 })) and 0xff

    /** An answer « FS … » → for each proposal: « + » take it (with an offset when given), « - » not, « = » later. */
    fun reponses(fs: String): List<Pair<Char, Int>> {
        val s = fs.trim().removePrefix("FS").trim()
        val r = ArrayList<Pair<Char, Int>>()
        var i = 0
        while (i < s.length) {
            val c = s[i++]
            when (c) {
                '+', 'Y', 'y' -> r += '+' to 0
                '-', 'N', 'n', 'R', 'r' -> r += '-' to 0
                '=', 'L', 'l', 'H', 'h' -> r += '=' to 0
                '!', 'A', 'a' -> { val d = i; while (i < s.length && s[i].isDigit()) i++; r += '+' to (s.substring(d, i).toIntOrNull() ?: 0) }
                ' ' -> Unit
                else -> throw IllegalArgumentException("réponse FS illisible : $fs")
            }
        }
        return r
    }

    /** A compressed message framed for the link: SOH header (title, offset), STX blocks of [BLOC] bytes, EOT and the checksum. */
    fun cadre(titre: String, compresse: ByteArray, offset: Int = 0): ByteArray {
        val o = ByteArrayOutputStream()
        val t = titre.filter { it.code in 32..126 }.take(80).ifEmpty { "message" }
        val off = offset.toString()
        o.write(1); o.write(t.length + off.length + 2); o.write(t.toByteArray(Charsets.US_ASCII)); o.write(0); o.write(off.toByteArray()); o.write(0)
        var somme = 0
        fun bloc(b: ByteArray, de: Int, n: Int) { o.write(2); o.write(n and 0xff); o.write(b, de, n); for (k in de until de + n) somme += b[k].toInt() and 0xff }
        // A resumed message: its first 6 bytes (CRC, size) go first, in a block of their own (the PDF cited above).
        if (offset > 0) bloc(compresse, 0, minOf(6, compresse.size))
        var i = if (offset > 0) maxOf(6, offset) else 0
        while (i < compresse.size) { val n = minOf(BLOC, compresse.size - i); bloc(compresse, i, n); i += n }
        o.write(4); o.write((-somme) and 0xff)
        return o.toByteArray()
    }

    /** The bytes the other side writes for one message (after SOH): its compressed form; an exception when the checksum is wrong. */
    fun litCadre(e: Lecteur): Pair<String, ByteArray> {
        val soh = e.octet()
        if (soh == '*'.code) throw IllegalStateException("la passerelle signale une erreur : *" + e.ligne())
        require(soh == 1) { "début de message attendu (SOH), reçu $soh" }
        val n = e.octet()
        val tete = e.octets(n)
        val titre = String(tete, 0, tete.indexOf(0).coerceAtLeast(0), Charsets.ISO_8859_1)
        val o = ByteArrayOutputStream(); var somme = 0
        while (true) {
            when (val c = e.octet()) {
                2 -> { var l = e.octet(); if (l == 0) l = 256; val b = e.octets(l); o.write(b); for (x in b) somme += x.toInt() and 0xff }
                4 -> { val k = e.octet(); require(((somme + k) and 0xff) == 0) { "somme de contrôle fausse : message abîmé" }; break }
                else -> throw IllegalArgumentException("bloc inattendu ($c)")
            }
        }
        // (A resumed message would carry its first 6 bytes, then what follows the offset: SatMe always accepts from 0.)
        return titre to o.toByteArray()
    }

    const val BLOC = 250
    const val PAR_BLOC = 5
}

/** What comes from the link, read as lines (ended by CR) or as bytes. */
class Lecteur(private val e: InputStream) {
    fun octet(): Int { val c = e.read(); if (c < 0) throw java.io.EOFException("liaison coupée"); return c }
    fun octets(n: Int): ByteArray { val b = ByteArray(n); var i = 0; while (i < n) { val k = e.read(b, i, n - i); if (k < 0) throw java.io.EOFException("liaison coupée"); i += k }; return b }
    fun ligne(): String {
        val s = StringBuilder()
        while (true) { val c = octet(); if (c == 13) return s.toString(); if (c != 10 && s.length < 1_000) s.append(c.toChar()) }
    }
}

/**
 * One B2F exchange, this station calling a Winlink gateway (RMS) over a link already made: the gateway's greeting and challenge,
 * this station's identity and its answer to the challenge, then turn by turn the outbox proposed and sent, the gateway's messages
 * accepted and received, until one side has nothing more (FF) and the other closes (FQ). The caller then ends the link.
 *
 * [mdp] is asked for only when the gateway sends a challenge; it is never written anywhere by this class (its journal shows the
 * answer as stars).
 */
class SessionB2f(
    private val moi: String,
    private val cible: String,
    private val mdp: () -> String?,
    private val entree: InputStream,
    private val sortie: OutputStream,
    private val boiteEnvoi: List<MessageWinlink>,
    private val dejaRecu: (String) -> Boolean,
    private val recu: (MessageWinlink) -> Unit,
    private val envoye: (String) -> Unit,
    private val journal: (String) -> Unit,
    private val logiciel: String = "SatMe-pc",
) {
    private val e = Lecteur(entree)
    private val compresses = HashMap<String, ByteArray>()

    private fun ecris(l: String, montre: String = l) { sortie.write((l + "\r").toByteArray(Charsets.ISO_8859_1)); sortie.flush(); journal("→ $montre") }
    private fun lit(): String { val l = e.ligne(); journal("← $l"); return l }

    /** Runs the exchange; null when it ended well, else why not. */
    fun deroule(): String? = try { echange(); null } catch (x: Exception) { erreurDeLaPasserelle() ?: x.message ?: x.javaClass.simpleName }

    /** A gateway that refuses (a wrong password) says why in a « *** » line, then hangs up: that line, when it came, is the reason. */
    private fun erreurDeLaPasserelle(): String? = runCatching {
        var n = 0
        while (entree.available() > 0 && n++ < 20) { val l = e.ligne().trim(); if (l.startsWith("***")) return "la passerelle : $l" }
        null
    }.getOrNull()

    private fun echange() {
        // The gateway's greeting: lines up to the prompt (ending with « > »); its SID says B2; « ;PQ: » is the challenge.
        var sid = ""; var defi: String? = null
        while (true) {
            val l = lit()
            val t = l.trim()
            if (t.startsWith("[") && t.endsWith("]")) sid = t.uppercase()
            else if (t.startsWith(";PQ:")) defi = t.substring(4).trim()
            else if (t.startsWith("***") && Regex("fail|error|denied|refus", RegexOption.IGNORE_CASE).containsMatchIn(t)) throw IllegalStateException("la passerelle refuse : $t")
            if (t.endsWith(">")) break
        }
        val codes = Regex("\\[.*-([A-Z0-9$]*)\\]").find(sid)?.groupValues?.get(1).orEmpty()
        if (!codes.contains("B2")) throw IllegalStateException("la passerelle ne parle pas B2F (SID « $sid »)")
        ecris(";FW: $moi")
        ecris("[$logiciel-B2FHM$]")
        if (defi != null) {
            val m = mdp() ?: throw IllegalStateException("la passerelle demande le mot de passe Winlink : l'enregistrer d'abord")
            ecris(";PR: " + B2f.reponseConnexion(defi, m), ";PR: ********")
        }
        ecris("; $cible DE $moi")
        // Turn by turn, this station first.
        val aEnvoyer = ArrayDeque(boiteEnvoi)
        var luiFini = false
        while (true) {
            // My turn.
            if (aEnvoyer.isEmpty()) {
                if (luiFini) { ecris("FQ"); return }
                ecris("FF")
            } else {
                val bloc = (0 until minOf(B2f.PAR_BLOC, aEnvoyer.size)).map { aEnvoyer.removeFirst() }
                val lignes = bloc.map { m -> val c = Lzhuf.compresse(m.octets()).also { compresses[m.mid] = it }; B2f.Proposition(m.mid, m.octets().size, c.size).ligne() }
                for (l in lignes) ecris(l)
                ecris("F> %02X".format(B2f.somme(lignes)))
                var fs: String
                do { fs = lit().trim(); if (fs.startsWith("***")) throw IllegalStateException("la passerelle : $fs") } while (fs.startsWith(";") || fs.isEmpty())
                if (!fs.startsWith("FS")) throw IllegalStateException("réponse FS attendue, reçu « $fs »")
                val r = B2f.reponses(fs)
                if (r.size != bloc.size) throw IllegalStateException("réponse FS pour ${r.size} propositions sur ${bloc.size}")
                for ((k, m) in bloc.withIndex()) {
                    val (quoi, off) = r[k]
                    when (quoi) {
                        '+' -> { val c = compresses.getValue(m.mid); sortie.write(B2f.cadre(m.sujet, c, off)); sortie.flush(); journal("→ message ${m.mid} (${c.size} octets compressés)"); envoye(m.mid) }
                        '-' -> { journal("· ${m.mid} : la passerelle l'a déjà"); envoye(m.mid) }
                        else -> journal("· ${m.mid} : remis à plus tard")
                    }
                }
            }
            // Its turn: proposals, FF, or FQ.
            val props = ArrayList<String>()
            while (true) {
                val l = lit().trim()
                when {
                    l.isEmpty() || l.startsWith(";") -> Unit
                    l.startsWith("***") -> throw IllegalStateException("la passerelle : $l")
                    l == "FQ" -> return
                    l == "FF" -> { luiFini = true; break }
                    l.startsWith("F>") -> {
                        val attendu = B2f.somme(props); val dit = l.substring(2).trim().toIntOrNull(16)
                        if (dit != null && dit != attendu) { ecris("*** checksum error"); throw IllegalStateException("somme des propositions fausse") }
                        val p = props.map { B2f.Proposition.lis(it) }
                        val oui = p.map { it != null && !dejaRecu(it.mid) }
                        ecris("FS " + oui.joinToString("") { if (it) "+" else "-" })
                        for ((k, x) in p.withIndex()) if (oui[k] && x != null) {
                            val (_, c) = B2f.litCadre(e)
                            val m = MessageWinlink.lis(Lzhuf.decompresse(c))
                            journal("← message ${m.mid} de ${m.de} : ${m.sujet}")
                            recu(m)
                        }
                        luiFini = false
                        break
                    }
                    l.startsWith("FC") || l.startsWith("FA") || l.startsWith("FB") || l.startsWith("FD") -> props += l
                    else -> journal("· ligne ignorée")
                }
            }
        }
    }
}

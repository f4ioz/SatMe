/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc.vara

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.CRC32

/**
 * « TM1 »: what two SatMe or TellusMe stations say to each other on a VARA link,
 * beside plain text — an open, documented format (TellusMe's docs/VARA.fr.md, SatMe's docs/VARA-SAT.fr.md),
 * taken from TellusMe (same author) so that the two programs understand each other
 * (nothing of VarAC's or VARA Chat's, whose formats are not published).
 *
 * The link is a byte stream the modem delivers whole and in order. Plain
 * text stays plain text (a line ends with CR), so any other program still
 * reads it. A control line starts with the byte 01 (SOH), is ASCII, and
 * ends with CR:
 *
 *     ␁TM1 HELLO <program> <version>           « I speak TM1 »
 *     ␁TM1 FILE <id> <size> <crc32> <IMG|BIN> <name, base64url>
 *     ␁TM1 DATA <id> <offset> <length>         followed by <length> raw bytes
 *     ␁TM1 OK <id>   |   ␁TM1 BAD <id>         the receiver's verdict (CRC-32 of the whole file)
 *     ␁TM1 STOP <id>                           either side gives up
 *
 * Blocks arrive in order, so a picture written as a progressive JPEG can
 * be shown while it comes: coarse first, then sharper.
 */
object Tm1 {
    const val SOH = 0x01
    const val TAILLE_MAX = 256 * 1024
    const val BLOC = 512
    private val ID = Regex("[a-z0-9]{1,8}")
    private val b64 = Base64.getUrlEncoder().withoutPadding()

    sealed class Evenement {
        data class Texte(val texte: String) : Evenement()
        data class Bonjour(val logiciel: String, val version: String) : Evenement()
        data class Debut(val id: String, val taille: Int, val crc: Long, val image: Boolean, val nom: String) : Evenement()
        class Bloc(val id: String, val offset: Int, val octets: ByteArray) : Evenement()
        data class Verdict(val id: String, val ok: Boolean) : Evenement()
        data class Arret(val id: String) : Evenement()
    }

    private fun ligne(t: String): ByteArray = byteArrayOf(SOH.toByte()) + "TM1 $t\r".toByteArray(Charsets.US_ASCII)
    /** « HELLO <program> <version> »: TellusMe says « TellusMe », SatMe « SatMe »; either reads any name. */
    fun bonjour(version: String, logiciel: String = "SatMe") = ligne("HELLO ${logiciel.filter { it.isLetterOrDigit() }.take(20).ifEmpty { "SatMe" }} ${version.filter { it.isLetterOrDigit() || it == '.' || it == '-' }.take(20).ifEmpty { "0" }}")
    fun debut(id: String, octets: ByteArray, image: Boolean, nom: String) =
        ligne("FILE $id ${octets.size} ${"%08x".format(crc(octets))} ${if (image) "IMG" else "BIN"} ${b64.encodeToString(propre(nom).toByteArray(Charsets.UTF_8))}")
    fun bloc(id: String, offset: Int, octets: ByteArray, de: Int, n: Int): ByteArray = ligne("DATA $id $offset $n") + octets.copyOfRange(de, de + n)
    fun verdict(id: String, ok: Boolean) = ligne("${if (ok) "OK" else "BAD"} $id")
    fun arret(id: String) = ligne("STOP $id")
    fun crc(b: ByteArray): Long = CRC32().apply { update(b) }.value

    /** A file name with nothing of a path in it, 60 characters at most. */
    fun propre(nom: String): String = nom.substringAfterLast('/').substringAfterLast('\\').filter { it.isLetterOrDigit() || it in " ._-()" }.trim().trim('.').take(60).ifEmpty { "fichier" }

    /** One control line's words (without « ␁TM1 » and the CR) → what it says; null when it says nothing known. */
    fun lis(l: String): Evenement? {
        val m = l.trim().split(' ')
        return when {
            m.size == 3 && m[0] == "HELLO" -> Evenement.Bonjour(m[1].take(20), m[2].take(20))
            m.size == 6 && m[0] == "FILE" && ID.matches(m[1]) -> {
                val taille = m[2].toIntOrNull()?.takeIf { it in 1..TAILLE_MAX } ?: return null
                val crc = m[3].toLongOrNull(16)?.takeIf { m[3].length == 8 } ?: return null
                if (m[4] != "IMG" && m[4] != "BIN") return null
                val nom = runCatching { String(Base64.getUrlDecoder().decode(m[5]), Charsets.UTF_8) }.getOrNull() ?: return null
                Evenement.Debut(m[1], taille, crc, m[4] == "IMG", propre(nom))
            }
            m.size == 2 && (m[0] == "OK" || m[0] == "BAD") && ID.matches(m[1]) -> Evenement.Verdict(m[1], m[0] == "OK")
            m.size == 2 && m[0] == "STOP" && ID.matches(m[1]) -> Evenement.Arret(m[1])
            else -> null
        }
    }

    /** The stream cut back into text lines, control lines and blocks, however the bytes were split on their way. */
    class Decodeur {
        private val texte = ByteArrayOutputStream()
        private val controle = ByteArrayOutputStream()
        private var enControle = false
        private var bloc: Triple<String, Int, ByteArray>? = null
        private var recu = 0

        private fun sortTexte(sortie: MutableList<Evenement>) {
            if (texte.size() == 0) return
            val t = String(texte.toByteArray(), Charsets.ISO_8859_1).map { c -> if (c.code in 32..126 || c.code in 160..255) c else '·' }.joinToString("")
            texte.reset()
            if (t.isNotBlank()) sortie += Evenement.Texte(t)
        }

        fun recoit(b: ByteArray, n: Int = b.size): List<Evenement> {
            val sortie = ArrayList<Evenement>()
            var i = 0
            while (i < n) {
                val enCours = bloc
                if (enCours != null) {
                    val k = minOf(n - i, enCours.third.size - recu)
                    System.arraycopy(b, i, enCours.third, recu, k); recu += k; i += k
                    if (recu == enCours.third.size) { sortie += Evenement.Bloc(enCours.first, enCours.second, enCours.third); bloc = null }
                    continue
                }
                val c = b[i].toInt() and 0xFF; i++
                if (enControle) {
                    if (c == 13 || c == 10) {
                        enControle = false
                        val l = String(controle.toByteArray(), Charsets.US_ASCII); controle.reset()
                        if (l.startsWith("TM1 ")) {
                            val m = l.substring(4).trim().split(' ')
                            // « DATA id offset length »: the raw bytes follow.
                            val n2 = m.getOrNull(3)?.toIntOrNull(); val off = m.getOrNull(2)?.toIntOrNull()
                            if (m.size == 4 && m[0] == "DATA" && ID.matches(m[1]) && off != null && off in 0 until TAILLE_MAX && n2 != null && n2 in 1..4096) { bloc = Triple(m[1], off, ByteArray(n2)); recu = 0 }
                            else lis(l.substring(4))?.let { sortie += it }
                        }
                    } else if (controle.size() < 300 && c in 32..126) controle.write(c)
                    else { enControle = false; controle.reset() }   // not a control line after all: dropped
                } else when (c) {
                    SOH -> { sortTexte(sortie); enControle = true }
                    13, 10 -> sortTexte(sortie)
                    else -> { texte.write(c); if (texte.size() >= 2_000) sortTexte(sortie) }
                }
            }
            return sortie
        }
    }
}

/** One file of a link, coming in or going out. */
class FichierVara(val id: String, val nom: String, val taille: Int, val crc: Long, val image: Boolean, val sens: String, val ms: Long, val pair: String) {
    val octets = ByteArray(taille)
    /** The bytes there from the start, without a hole (received), or handed to the modem (sent). */
    @Volatile var fait = 0
    /** « cours », « ok », « bad », « arret ». */
    @Volatile var etat = "cours"
    fun json(): JSONObject = JSONObject().put("id", id).put("nom", nom).put("taille", taille).put("fait", fait).put("image", image).put("sens", sens).put("etat", etat).put("ms", ms).put("pair", pair)
}

/** The files of the links, in memory (the last [MAX]); what comes in is put together and checked here. */
class BoiteVara(private val horloge: () -> Long = System::currentTimeMillis) {
    private val liste = ArrayDeque<FichierVara>()
    @Volatile var version = 0L; private set
    fun tous(): List<FichierVara> = synchronized(liste) { liste.toList() }
    fun trouve(id: String, sens: String? = null): FichierVara? = synchronized(liste) { liste.lastOrNull { it.id == id && (sens == null || it.sens == sens) } }
    fun ajoute(f: FichierVara) { synchronized(liste) { liste.addLast(f); while (liste.size > MAX) liste.removeFirst() }; version++ }
    fun touche() { version++ }

    /** What the other station sent ([e]) about a file; the answer to write back (a verdict), or null. */
    fun recoit(e: Tm1.Evenement, pair: String): ByteArray? {
        when (e) {
            is Tm1.Evenement.Debut -> ajoute(FichierVara(e.id, e.nom, e.taille, e.crc, e.image, "rx", horloge(), pair))
            is Tm1.Evenement.Bloc -> {
                val f = trouve(e.id, "rx")?.takeIf { it.etat == "cours" } ?: return null
                // In order and inside the announced size, or the file is given up (the stream is ordered: a hole means a mistake).
                if (e.offset != f.fait || e.offset + e.octets.size > f.taille) { f.etat = "bad"; version++; return Tm1.verdict(f.id, false) }
                System.arraycopy(e.octets, 0, f.octets, f.fait, e.octets.size); f.fait += e.octets.size; version++
                if (f.fait == f.taille) { val ok = Tm1.crc(f.octets) == f.crc; f.etat = if (ok) "ok" else "bad"; return Tm1.verdict(f.id, ok) }
            }
            is Tm1.Evenement.Verdict -> trouve(e.id, "tx")?.let { it.etat = if (e.ok) "ok" else "bad"; version++ }
            is Tm1.Evenement.Arret -> trouve(e.id)?.takeIf { it.etat == "cours" }?.let { it.etat = "arret"; version++ }
            else -> Unit
        }
        return null
    }

    companion object { const val MAX = 12 }
}

/** A picture as a progressive JPEG (coarse first, then sharper while it arrives); null when [octets] is not a picture Java reads. */
fun jpegProgressif(octets: ByteArray, qualite: Float = 0.6f): ByteArray? = runCatching {
    val img = javax.imageio.ImageIO.read(octets.inputStream()) ?: return null
    val rvb = java.awt.image.BufferedImage(img.width, img.height, java.awt.image.BufferedImage.TYPE_INT_RGB)
    rvb.createGraphics().apply { color = java.awt.Color.WHITE; fillRect(0, 0, img.width, img.height); drawImage(img, 0, 0, null); dispose() }
    val w = javax.imageio.ImageIO.getImageWritersByFormatName("jpeg").next()
    val p = w.defaultWriteParam.apply {
        compressionMode = javax.imageio.ImageWriteParam.MODE_EXPLICIT; compressionQuality = qualite
        progressiveMode = javax.imageio.ImageWriteParam.MODE_DEFAULT
    }
    val s = ByteArrayOutputStream()
    javax.imageio.ImageIO.createImageOutputStream(s).use { o -> w.output = o; w.write(null, javax.imageio.IIOImage(rvb, null, null), p) }
    w.dispose()
    s.toByteArray()
}.getOrNull()

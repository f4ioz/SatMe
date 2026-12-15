/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc.vara

import fr.f4ioz.satcombo.plateforme.Stockage
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Winlink mail in SatMe (VARA SAT): the folders (« in » received, « out » to send, « sent »), one `.b2f` file per message, in
 * SatMe's settings folder (`vara-sat/winlink/`); the gateway the operator chose; and his Winlink password.
 *
 * **The password** is typed by the operator in the page (a password field), kept in SatMe's local settings ([Stockage]), never
 * given back to any page ([json] only says whether one is kept), never written to a journal; it leaves the PC only as the
 * answer to the gateway's challenge ([B2f.reponseConnexion]).
 */
class CourrierWinlink(private val dossier: File, private val stockage: Stockage, private val horloge: () -> Long = System::currentTimeMillis) {
    private fun d(nom: String) = File(dossier, nom).also { it.mkdirs() }

    // ------------------------------------------------------------------ the account and the gateway
    fun mdp(): String? = stockage.getString(CLE_MDP, "")?.takeIf { it.isNotEmpty() }
    val mdpEnregistre: Boolean get() = mdp() != null
    fun regleMdp(m: String?): String? {
        val v = m.orEmpty()
        if (v.isEmpty() || v.length > 64 || v.any { it.code < 32 || it.code > 126 }) return "mot de passe vide, trop long ou avec des caractères que Winlink n'accepte pas"
        stockage.edit().putString(CLE_MDP, v).apply(); return null
    }
    fun oublieMdp() { stockage.edit().putString(CLE_MDP, "").apply() }

    val passerelle: String get() = stockage.getString("winlink_passerelle", "").orEmpty()
    val khz: String get() = stockage.getString("winlink_khz", "").orEmpty()
    fun reglePasserelle(indicatif: String?, frequenceKhz: String?): String? {
        val i = indicatif.orEmpty().trim().uppercase()
        if (i.isNotEmpty() && !APPEL.matches(i)) return "indicatif de passerelle illisible"
        val f = frequenceKhz.orEmpty().trim().replace(',', '.')
        val k = if (f.isEmpty()) "" else f.toBigDecimalOrNull()?.takeIf { it.toDouble() in 10_489_500.0..10_490_000.0 }?.stripTrailingZeros()?.toPlainString() ?: return "fréquence de descente QO-100 en kHz attendue (10 489 500 à 10 490 000)"
        stockage.edit().putString("winlink_passerelle", i).putString("winlink_khz", k).apply(); return null
    }

    // ------------------------------------------------------------------ the folders
    fun messages(dossier: String): List<MessageWinlink> = (if (dossier in DOSSIERS) d(dossier).listFiles { f -> f.name.endsWith(".b2f") }.orEmpty().toList() else emptyList())
        .sortedByDescending { it.lastModified() }.mapNotNull { runCatching { MessageWinlink.lis(it.readBytes()) }.getOrNull() }
    fun message(dossier: String, mid: String): MessageWinlink? = fichier(dossier, mid)?.takeIf { it.isFile }?.let { runCatching { MessageWinlink.lis(it.readBytes()) }.getOrNull() }
    private fun fichier(dossier: String, mid: String) = if (dossier in DOSSIERS && MID.matches(mid)) File(d(dossier), "$mid.b2f") else null

    /** A message written by the operator, put in « out »: [a] call signs or e-mail addresses, separated by commas or spaces. */
    fun depose(de: String, a: String?, sujet: String?, texte: String?, piece: Pair<String, ByteArray>?): Pair<MessageWinlink?, String?> {
        if (de.isBlank()) return null to "indicatif manquant : le donner dans Réglages › Station"
        val dest = a.orEmpty().split(Regex("[,;\\s]+")).map { it.trim() }.filter { it.isNotEmpty() }.map { if ('@' in it) "SMTP:$it" else it.uppercase() }
        if (dest.isEmpty()) return null to "destinataire manquant"
        if (dest.any { !it.startsWith("SMTP:") && !APPEL.matches(it) }) return null to "destinataire illisible : un indicatif ou une adresse électronique"
        val s = sujet.orEmpty().trim()
        if (s.isEmpty()) return null to "objet manquant"
        if (piece != null && piece.second.size > PIECE_MAX) return null to "pièce jointe trop grosse : au plus ${PIECE_MAX / 1024} ko"
        val m = MessageWinlink.nouveau(de, dest, s, texte.orEmpty().take(TEXTE_MAX), listOfNotNull(piece?.let { Tm1.propre(it.first) to it.second }), horloge())
        File(d("out"), "${m.mid}.b2f").writeBytes(m.octets())
        return m to null
    }

    fun efface(mid: String): String? { val f = fichier("out", mid) ?: return "message inconnu"; return if (f.delete()) null else "message inconnu" }

    fun boiteEnvoi(): List<MessageWinlink> = messages("out").reversed()
    fun dejaRecu(mid: String) = fichier("in", mid)?.isFile == true
    fun recu(m: MessageWinlink) { if (MID.matches(m.mid)) File(d("in"), "${m.mid}.b2f").writeBytes(m.octets()) }
    fun envoye(mid: String) { val f = fichier("out", mid) ?: return; if (f.isFile) f.renameTo(File(d("sent"), f.name)) }

    fun json(): JSONObject = JSONObject().put("mdpEnregistre", mdpEnregistre).put("passerelle", passerelle).put("khz", khz)
        .put("dossiers", JSONObject().apply { for (x in DOSSIERS) put(x, JSONArray(messages(x).take(100).map { resume(it) })) })

    private fun resume(m: MessageWinlink) = JSONObject().put("mid", m.mid).put("de", m.de).put("a", JSONArray(m.a)).put("sujet", m.sujet).put("date", m.date)
        .put("taille", m.corps.size).put("pieces", m.fichiers.size)

    fun detail(m: MessageWinlink) = resume(m).put("cc", JSONArray(m.cc)).put("texte", m.texte)
        .put("pieces", JSONArray(m.fichiers.mapIndexed { i, f -> JSONObject().put("n", i).put("nom", f.first).put("taille", f.second.size) }))

    companion object {
        val DOSSIERS = listOf("in", "out", "sent")
        private const val CLE_MDP = "winlink_mdp"
        private val APPEL = Regex("[A-Z0-9]{3,7}(-(1[0-5]|[1-9]))?")
        private val MID = Regex("[A-Z0-9]{1,12}")
        const val PIECE_MAX = 45 * 1024
        const val TEXTE_MAX = 6_000
    }
}

/** The bytes the modem brings during a Winlink session, handed to the B2F exchange's thread; closed, it reads as the end. */
class FluxB2f : InputStream() {
    private val file = LinkedBlockingQueue<ByteArray>()
    private var courant: ByteArray? = null; private var i = 0
    @Volatile private var ferme = false
    /** [delaiMs] without a byte: the link is taken as dead. */
    var delaiMs = 180_000L

    fun recoit(b: ByteArray, n: Int) { if (!ferme && n > 0) file.offer(b.copyOf(n)) }
    override fun close() { ferme = true; file.offer(ByteArray(0)) }

    override fun read(): Int {
        while (true) {
            val c = courant
            if (c != null && i < c.size) return c[i++].toInt() and 0xff
            if (c != null && c.isEmpty() && ferme) return -1
            courant = file.poll(delaiMs, TimeUnit.MILLISECONDS) ?: throw java.io.IOException("plus rien de la passerelle depuis ${delaiMs / 1000} s"); i = 0
            if (courant!!.isEmpty() && ferme) return -1
        }
    }

    override fun available(): Int = (courant?.let { it.size - i } ?: 0) + file.sumOf { it.size }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        val x = read(); if (x < 0) return -1
        b[off] = x.toByte(); var n = 1
        val c = courant
        while (n < len && c != null && i < c.size) { b[off + n] = c[i++]; n++ }
        return n
    }
}

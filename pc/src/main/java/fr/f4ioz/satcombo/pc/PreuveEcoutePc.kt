/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.aprs.AprsJeu
import fr.f4ioz.satcombo.aprs.IGate
import fr.f4ioz.satcombo.aprs.Paquet
import fr.f4ioz.satcombo.aprs.PreuveEcoute
import fr.f4ioz.satcombo.plateforme.Stockage
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException

/**
 * « Preuve d'écoute » on the PC: while I send APRS (or a pass is near), a
 * read-only connection to APRS-IS asks for my own callsign and keeps which
 * iGate passed each of my frames on ([PreuveEcoute]). Off unless chosen: it
 * tells the server my callsign. Apart from the iGate's connection (which
 * only sends): this one only listens, with « pass -1 », and closes itself
 * twenty minutes after the last frame sent.
 */
class PreuveEcoutePc(
    private val stockage: Stockage,
    private val moi: () -> String,
    private val paquets: () -> List<Paquet>,
    /** A pass of an APRS satellite is under way or about to start: be connected before the first frame goes. */
    private val passageProche: () -> Boolean = { false },
    private val dossier: File,
    private val version: String = "dev",
    private val horloge: () -> Long = System::currentTimeMillis,
    private val ouvre: (String, Int) -> Socket = { h, p -> Socket().apply { connect(InetSocketAddress(h, p), 10_000) } },
    demarre: Boolean = true,
) {
    var actif: Boolean
        get() = stockage.getBoolean("pc_aprs_preuve", false)
        set(v) { stockage.edit().putBoolean("pc_aprs_preuve", v).apply() }

    @Volatile var connecte = false; private set
    @Volatile var etat = ""; private set
    @Volatile var preuves: List<PreuveEcoute.Preuve> = emptyList(); private set
    private val fichier = File(dossier, "aprs-preuves.txt")
    @Volatile private var arrete = false

    init {
        charge()
        if (demarre) Thread({ while (!arrete) { runCatching { tour() }; Thread.sleep(2_000L) } }, "satme-aprs-preuve").apply { isDaemon = true }.start()
    }

    private fun charge() {
        preuves = runCatching { fichier.readLines() }.getOrDefault(emptyList()).mapNotNull { l ->
            val p = l.split('\t', limit = 2)
            if (p.size < 2) null else PreuveEcoute.lit(p[1], moi(), p[0].toLongOrNull() ?: return@mapNotNull null)
        }.sortedByDescending { it.quandMs }.take(MAX)
    }

    /** Wanted now: chosen, not the demonstration, and a frame of mine sent lately or a pass near. */
    fun voulu(t: Long = horloge()): Boolean = actif && !ModeDemo.actif && PreuveEcoute.filtre(moi()) != null &&
        (runCatching { passageProche() }.getOrDefault(false) || paquets().any { it.emis && t - it.quand < GARDE_MS })

    /** One line from the server; true when it was a proof kept. */
    @Synchronized fun recoit(ligne: String, t: Long = horloge()): Boolean {
        val p = PreuveEcoute.lit(ligne, moi(), t) ?: return false
        // The same frame by the same iGate within half a minute: the network's own repeat.
        if (preuves.any { it.igate == p.igate && it.info == p.info && kotlin.math.abs(it.quandMs - p.quandMs) < 30_000L }) return false
        preuves = (listOf(p) + preuves).take(MAX)
        runCatching { dossier.mkdirs(); fichier.appendText(t.toString() + "\t" + ligne.replace('\n', ' ') + "\n") }
        return true
    }

    /** One look: connects and listens for as long as it is wanted (tests call it themselves). */
    internal fun tour() {
        if (!voulu()) { etat = if (actif) "en veille : se connecte au prochain passage ou au prochain envoi" else ""; return }
        val (hote, port) = IGate.serveur(IGate.SERVEUR_DEFAUT) ?: return
        val login = PreuveEcoute.connexion(moi(), "SatMe-PC", version) ?: return
        val s = try { ouvre(hote, port) } catch (e: Exception) { etat = "connexion à APRS-IS impossible (" + e.javaClass.simpleName + ")"; Thread.sleep(20_000L); return }
        try {
            s.soTimeout = 500
            s.getOutputStream().apply { write((login + "\r\n").toByteArray(Charsets.ISO_8859_1)); flush() }
            val lecteur = Lecteur(s.getInputStream())
            connecte = true; etat = "à l'écoute d'APRS-IS"
            var dernier = horloge()
            while (!arrete && voulu()) {
                val l = lecteur.ligne()
                if (l != null) { dernier = horloge(); recoit(l) }
                else if (lecteur.fini) { etat = "APRS-IS a fermé la connexion"; break }
                else if (horloge() - dernier > SILENCE_MS) { etat = "APRS-IS muet"; break }
            }
        } catch (e: Exception) {
            etat = "connexion à APRS-IS perdue"
        } finally {
            connecte = false
            runCatching { s.close() }
        }
    }

    fun ferme() { arrete = true }

    /** The server's lines, read without blocking longer than the socket's timeout. */
    private class Lecteur(private val e: InputStream) {
        private val tampon = StringBuilder()
        private val prets = ArrayDeque<String>()
        var fini = false; private set
        private val buf = ByteArray(4096)
        fun ligne(): String? {
            prets.removeFirstOrNull()?.let { return it }
            if (fini) return null
            val n = try { e.read(buf) } catch (_: SocketTimeoutException) { return null }
            if (n < 0) { fini = true; return null }
            for (i in 0 until n) {
                val c = (buf[i].toInt() and 0xFF).toChar()
                if (c == '\n') { prets.addLast(tampon.toString().trimEnd('\r')); tampon.setLength(0) } else if (tampon.length < 2048) tampon.append(c)
            }
            return prets.removeFirstOrNull()
        }
    }

    /** The iGates that passed [p] on (mine left out: hearing myself proves nothing). */
    fun pour(p: Paquet): List<PreuveEcoute.Preuve> = preuves.filter { it.pour(p) && AprsJeu.base(it.igate) != AprsJeu.base(moi()) }

    fun json(): JSONObject = JSONObject().put("actif", actif).put("connecte", connecte).put("etat", etat)
        .put("preuves", JSONArray(preuves.filter { AprsJeu.base(it.igate) != AprsJeu.base(moi()) }.take(30).map {
            JSONObject().put("t", it.quandMs).put("igate", it.igate).put("sat", it.satellite ?: "").put("info", it.info) }))

    companion object {
        const val MAX = 300
        /** Kept connected this long after the last frame sent. */
        const val GARDE_MS = 20 * 60_000L
        const val SILENCE_MS = 120_000L
    }
}

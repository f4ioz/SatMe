/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.data.Adif
import fr.f4ioz.satcombo.data.LogEntry
import fr.f4ioz.satcombo.data.MessageWsjtx
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

/**
 * Each contact logged, told to the log programs that listen to WSJT-X on UDP
 * (Log4OM, GridTracker, JTAlert, a Wavelog gateway…): [MessageWsjtx]. Off
 * unless chosen (Réglages); to this PC, port 2237, unless another target is
 * given. A station only heard (SWL) is never sent, nor anything in the demonstration.
 */
class DiffusionWsjtxPc(
    private val station: StationPc,
    private val version: String,
    private val envoie: (String, Int, ByteArray) -> Unit = ::envoiUdp,
    private val horloge: () -> Long = System::currentTimeMillis,
) {
    @Volatile private var dernier = ""

    var actif: Boolean
        get() = station.settings.wsjtxUdp
        set(v) { station.settings.wsjtxUdp = v; if (!v) dernier = "" }

    /** « hôte:port »; empty: this PC, port 2237. Refused (false) when it cannot be read. */
    var cible: String
        get() = station.settings.wsjtxUdpCible
        set(v) { station.settings.wsjtxUdpCible = v.trim() }

    fun pose(t: String): Boolean { if (MessageWsjtx.cible(t) == null) return false; cible = t; return true }

    /** The contact [e], just logged. What happened, in words (also kept for [etat]). */
    fun contact(e: LogEntry): String {
        if (!actif || ModeDemo.actif) return ""
        val moi = station.settings.callsign.trim().uppercase()
        val lotw = station.settings.nomsLotw
        val fiche = Adif.enregistrement(e, moi, moi, lotw)
        if (fiche.isBlank()) return ""
        val (hote, port) = MessageWsjtx.cible(cible) ?: return note("adresse illisible : rien envoyé")
        val mhz = if (e.uplinkMhz > 0) e.uplinkMhz else e.downlinkMhz
        val prop = Regex("<PROP_MODE:\\d+>([A-Za-z0-9_]+)", RegexOption.IGNORE_CASE).find(fiche)?.groupValues?.get(1) ?: ""
        val champ = { tag: String -> Regex("<$tag:\\d+>([^<]*)", RegexOption.IGNORE_CASE).find(fiche)?.groupValues?.get(1)?.trim() ?: "" }
        return runCatching {
            envoie(hote, port, MessageWsjtx.battement(version))
            envoie(hote, port, MessageWsjtx.qso(e, moi, Math.round(mhz * 1e6), prop, champ("SAT_NAME"), champ("SAT_MODE"), if (champ("SAT_NAME").isNotEmpty()) e.downlinkMhz else 0.0))
            envoie(hote, port, MessageWsjtx.adif(fiche, version))
            note(e.callsign + " envoyé à " + hote + ":" + port + " à " + java.time.Instant.ofEpochMilli(horloge()).atZone(java.time.ZoneOffset.UTC).toLocalTime().withNano(0) + " UTC")
        }.getOrElse { note("envoi impossible vers " + hote + ":" + port + " (" + (it.message ?: it.javaClass.simpleName) + ")") }
    }

    private fun note(t: String): String { dernier = t; return t }

    fun etat(): String = when {
        !actif -> "Coupé : rien n’est envoyé."
        MessageWsjtx.cible(cible) == null -> "Adresse illisible (attendu : hôte ou hôte:port)."
        dernier.isNotEmpty() -> "Dernier envoi : " + dernier
        else -> MessageWsjtx.cible(cible)!!.let { "Activé : chaque contact noté part vers " + it.first + ":" + it.second + "." }
    }

    /** The beat that keeps SatMe listed in the log program, every 15 s while it is on. */
    fun demarre() {
        kotlin.concurrent.thread(isDaemon = true, name = "satme-wsjtx-udp") {
            while (true) {
                if (actif && !ModeDemo.actif) runCatching { MessageWsjtx.cible(cible)?.let { envoie(it.first, it.second, MessageWsjtx.battement(version)) } }
                Thread.sleep(15_000L)
            }
        }
    }

    fun ferme() { if (actif && !ModeDemo.actif) runCatching { MessageWsjtx.cible(cible)?.let { envoie(it.first, it.second, MessageWsjtx.ferme()) } } }

    companion object {
        fun envoiUdp(hote: String, port: Int, octets: ByteArray) {
            DatagramSocket().use { it.send(DatagramPacket(octets, octets.size, InetAddress.getByName(hote), port)) }
        }
    }
}

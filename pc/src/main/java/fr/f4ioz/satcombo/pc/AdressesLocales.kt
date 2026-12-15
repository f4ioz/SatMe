/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import java.net.InetAddress
import java.net.NetworkInterface

/**
 * Is a connection's source this machine's own? A TCP connection whose source address is one of the machine's
 * (127.x, ::1, 192.168.0.65 on its LAN card, Docker's bridge…) can only come from the machine itself: a browser on this PC
 * opened through its LAN address is still this PC. Only the connection's source counts, never a header
 * (X-Forwarded-For, Host): another machine of the network, or a session from afar, is not this machine.
 */
object AdressesLocales {
    /** Every address of this machine's interfaces. */
    fun deLaMachine(): Set<InetAddress> = runCatching {
        NetworkInterface.getNetworkInterfaces().toList().flatMap { it.inetAddresses.toList() }.toSet()
    }.getOrDefault(emptySet())

    fun estMachine(source: InetAddress?, adresses: () -> Set<InetAddress> = ::deLaMachine): Boolean {
        if (source == null) return false
        if (source.isLoopbackAddress) return true
        // An IPv6 address may carry a zone (fe80::1%eth0): compared without it.
        val brute = source.address
        return adresses().any { it.address.contentEquals(brute) }
    }
}

/**
 * The networks trusted to program the box (Réglages › Boîtier de touches): IPv4 prefixes, 8 at the most, each from /16 to /32
 * (never 0.0.0.0/0 nor a prefix that would open the Internet or a whole large network). `192.168.20.0/24`, the local VPN, by default.
 */
object ReseauxConfiance {
    const val DEFAUT = "192.168.20.0/24"
    const val MAX = 8
    class Refus(message: String) : Exception(message)

    private val CIDR = Regex("^(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})/(\\d{1,2})$")

    /** [texte] (separated by commas, semicolons, spaces or lines) as clean prefixes, or [Refus] saying which one is wrong. */
    fun parse(texte: String): List<String> = valide(texte.split(',', ';', ' ', '\n', '\t').map { it.trim() }.filter { it.isNotEmpty() })

    fun valide(liste: List<String>): List<String> {
        if (liste.size > MAX) throw Refus("au plus $MAX réseaux")
        return liste.map { c ->
            val m = CIDR.matchEntire(c) ?: throw Refus("« $c » : préfixe IPv4 attendu (ex. 192.168.20.0/24)")
            val o = (1..4).map { m.groupValues[it].toInt() }
            if (o.any { it > 255 }) throw Refus("« $c » : adresse invalide")
            val n = m.groupValues[5].toInt()
            if (n < 16 || n > 32) throw Refus("« $c » : le préfixe doit aller de /16 à /32 (0.0.0.0/0 et les grands réseaux sont refusés)")
            if (o[0] == 0 || o[0] == 127 || o[0] >= 224) throw Refus("« $c » : adresse non permise")
            val ip = (o[0] shl 24) or (o[1] shl 16) or (o[2] shl 8) or o[3]
            val reseau = if (n == 0) 0 else ip and (-1 shl (32 - n))
            "${reseau ushr 24}.${(reseau shr 16) and 255}.${(reseau shr 8) and 255}.${reseau and 255}/$n"
        }.distinct()
    }

    /** Is the connection's [source] inside one of [prefixes]? IPv4 only; the source of the TCP connection, never a header. */
    fun contient(prefixes: List<String>, source: java.net.InetAddress?): Boolean {
        if (source !is java.net.Inet4Address) return false
        val b = source.address
        val ip = ((b[0].toInt() and 255) shl 24) or ((b[1].toInt() and 255) shl 16) or ((b[2].toInt() and 255) shl 8) or (b[3].toInt() and 255)
        return prefixes.any { c ->
            val m = CIDR.matchEntire(c) ?: return@any false
            val o = (1..4).map { m.groupValues[it].toInt() }; val n = m.groupValues[5].toInt()
            val reseau = (o[0] shl 24) or (o[1] shl 16) or (o[2] shl 8) or o[3]
            val masque = if (n == 0) 0 else -1 shl (32 - n)
            (ip and masque) == (reseau and masque)
        }
    }

    /** Headers a reverse proxy adds: a request that carries one came through a relay, whatever the source address says. */
    private val RELAIS = setOf("x-forwarded-for", "forwarded", "x-real-ip", "x-forwarded-host", "x-forwarded-proto", "via")
    fun viaRelais(entetes: Map<String, String>) = entetes.keys.any { it.lowercase() in RELAIS }

    /**
     * May this connection program the box? Its source is this machine's own (loopback or one of its addresses) or inside a
     * trusted prefix, and no proxy header is there. The one place the rule lives; used for the box's programming routes only.
     */
    fun peutProgrammer(loopback: Boolean, source: java.net.InetAddress?, entetes: Map<String, String>, prefixes: List<String>,
                       adresses: () -> Set<java.net.InetAddress> = AdressesLocales::deLaMachine): Boolean {
        if (viaRelais(entetes)) return false
        return loopback || AdressesLocales.estMachine(source, adresses) || contient(prefixes, source)
    }
}

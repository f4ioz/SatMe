/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.plateforme.StockageMemoire
import org.junit.Assert.*
import org.junit.Test
import java.net.InetAddress

class AdressesLocalesTest {
    private fun ip(s: String) = InetAddress.getByName(s)
    /** This machine, as the tests imagine it: a LAN card, a second one, Docker's bridge. */
    private val machine = { setOf(ip("192.168.0.65"), ip("192.168.2.10"), ip("172.17.0.1")) }
    private fun peut(source: String, entetes: Map<String, String> = emptyMap(), prefixes: List<String> = listOf(ReseauxConfiance.DEFAUT)) =
        ReseauxConfiance.peutProgrammer(ip(source).isLoopbackAddress, ip(source), entetes, prefixes, machine)

    @Test fun laMachineElleMemeParSonAdresseDuReseau() {
        assertTrue(AdressesLocales.estMachine(ip("127.0.0.1"), machine)); assertTrue(AdressesLocales.estMachine(ip("::1"), machine))
        assertTrue(peut("192.168.0.65")); assertTrue(peut("192.168.2.10")); assertTrue(peut("172.17.0.1")); assertTrue(peut("127.0.0.1"))
        // Another machine of the same LAN: no.
        assertFalse(peut("192.168.0.77")); assertFalse(peut("192.168.0.66")); assertFalse(peut("203.0.113.9")); assertFalse(peut("2001:db8::1"))
        assertFalse(AdressesLocales.estMachine(null, machine))
        // The real interfaces of this machine are its own (when it has any beyond loopback).
        AdressesLocales.deLaMachine().filter { !it.isLoopbackAddress }.forEach { assertTrue(AdressesLocales.estMachine(it)) }
    }

    @Test fun leVpnLocalParDefautEtPasLeResteDuReseau() {
        assertTrue(peut("192.168.20.5")); assertTrue(peut("192.168.20.254"))
        assertFalse(peut("192.168.21.5")); assertFalse(peut("192.168.0.77")); assertFalse(peut("10.0.0.5"))
        // Without the VPN prefix it is refused; with another prefix that one is accepted.
        assertFalse(peut("192.168.20.5", prefixes = emptyList()))
        assertTrue(peut("10.8.0.7", prefixes = listOf("10.8.0.0/24")))
    }

    @Test fun laDecisionNeSeFondeJamaisSurUnEnTete() {
        for (h in listOf("x-forwarded-for", "forwarded", "x-real-ip", "X-Forwarded-Host", "via")) {
            assertFalse("$h : un relais", peut("127.0.0.1", mapOf(h to "192.168.20.5")))
            assertFalse(peut("192.168.20.5", mapOf(h to "127.0.0.1")))
        }
        // A header that claims to be this PC does not make a foreign source one.
        assertFalse(peut("192.168.0.77", mapOf("host" to "192.168.0.65:8090", "origin" to "http://localhost")))
        assertFalse(peut("203.0.113.9", mapOf("x-forwarded-for" to "127.0.0.1")))
    }

    @Test fun lesPrefixesSontValidesStrictement() {
        assertEquals(listOf("192.168.20.0/24"), ReseauxConfiance.parse("192.168.20.0/24"))
        assertEquals(listOf("192.168.20.0/24"), ReseauxConfiance.parse("192.168.20.77/24"))
        assertEquals(listOf("10.8.0.0/16", "192.168.20.5/32"), ReseauxConfiance.parse("10.8.3.4/16, 192.168.20.5/32"))
        for (mauvais in listOf("0.0.0.0/0", "0.0.0.0/24", "10.0.0.0/8", "172.16.0.0/12", "192.168.0.0/15", "192.168.20.0/33", "192.168.20.0", "192.168.20.0/",
            "256.1.1.1/24", "192.168.20/24", "127.0.0.0/16", "224.0.0.0/16", "abc", "192.168.20.0/24; rm", "::/0", "192.168.20.0/-1"))
            assertTrue(mauvais, runCatching { ReseauxConfiance.parse(mauvais) }.exceptionOrNull() is ReseauxConfiance.Refus)
        assertEquals(8, ReseauxConfiance.parse((1..8).joinToString(",") { "10.$it.0.0/16" }).size)
        assertTrue(runCatching { ReseauxConfiance.parse((1..9).joinToString(",") { "10.$it.0.0/16" }) }.exceptionOrNull() is ReseauxConfiance.Refus)
    }

    @Test fun leReglageDuPanneauSEnregistreOuEstRefuse() {
        val st = StockageMemoire()
        val g = GestionnaireBoitierPc(st, MondeFaux(), OuvreurBoitier { BoitierSimule() })
        assertEquals(listOf("192.168.20.0/24"), g.reseauxConfiance)
        val ok = g.regle(mapOf("reseaux" to "10.8.0.0/24, 192.168.20.0/24"))
        assertFalse(ok.has("erreur_reseaux")); assertEquals("10.8.0.0/24, 192.168.20.0/24", ok.getString("reseaux"))
        assertEquals(listOf("10.8.0.0/24", "192.168.20.0/24"), GestionnaireBoitierPc(st, MondeFaux(), null).reseauxConfiance)
        // A forbidden prefix is refused at saving; the saved value stays.
        val ko = g.regle(mapOf("reseaux" to "0.0.0.0/0"))
        assertTrue(ko.getString("erreur_reseaux").contains("/16")); assertEquals("10.8.0.0/24, 192.168.20.0/24", ko.getString("reseaux"))
        assertTrue(g.regle(mapOf("reseaux" to "192.168.0.0/15")).has("erreur_reseaux"))
        // The decision uses the saved list.
        assertTrue(g.peutProgrammer(false, ip("10.8.0.9"), emptyMap())); assertFalse(g.peutProgrammer(false, ip("192.168.99.9"), emptyMap()))
        // Emptied: only this machine.
        g.regle(mapOf("reseaux" to "")); assertEquals(emptyList<String>(), g.reseauxConfiance)
        assertFalse(g.peutProgrammer(false, ip("192.168.20.5"), emptyMap()))
    }
}

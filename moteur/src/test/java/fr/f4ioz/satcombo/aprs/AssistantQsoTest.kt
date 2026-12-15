/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.aprs

import fr.f4ioz.satcombo.aprs.AssistantQso.Etape
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A digipeater contact followed step by step, from the frames alone. */
class AssistantQsoTest {

    private val t0 = 1_795_000_000_000L
    private val moi = "F4IOZ-7"
    private val iss = listOf(Adresse("RS0ISS", repete = true))

    private fun p(info: String, de: String, s: Int, viaIss: Boolean = true, emis: Boolean = false) =
        Aprs.lit(Trame(Adresse("APRS"), Adresse.de(de), if (viaIss) iss else listOf(Adresse.de("ARISS")), info.toByteArray(Charsets.ISO_8859_1)), t0 + s * 1000L).copy(emis = emis)
    private fun msg(de: String, a: String, texte: String, s: Int, viaIss: Boolean = true, emis: Boolean = false) = p(":" + a.padEnd(9) + ":" + texte, de, s, viaIss, emis)
    private fun lignes(vararg l: Paquet, a: Int = 300) = AssistantQso.lignes(l.toList(), moi, "JN18FS", t0 + a * 1000L)

    @Test fun `une station entendue par le satellite est proposee avec un premier mot`() {
        val l = lignes(p(">en portable", "DL1ABC", 10))
        assertEquals(1, l.size)
        assertEquals(Etape.ENTENDUE, l[0].etape); assertEquals("DL1ABC", l[0].indicatif)
        assertEquals("Hello de JN18 via ISS", l[0].reponse); assertEquals("en portable", l[0].dernier)
    }

    @Test fun `la balise du satellite et mes propres trames ne sont pas des stations`() {
        assertTrue(lignes(p(">ARISS-International Space Station", "RS0ISS", 10), p(">essai", "F4IOZ-7", 20), p(">sol", "F5XYZ", 30, viaIss = false)).isEmpty())
    }

    @Test fun `qui appelle CQ passe avant qui est seulement entendu`() {
        val l = lignes(p(">QRV", "DL1ABC", 50), p(">CQ via ISS JO62", "DM2XYZ", 20))
        assertEquals(listOf("DM2XYZ", "DL1ABC"), l.map { it.indicatif })
        assertEquals(Etape.APPELLE_CQ, l[0].etape)
        assertEquals("Hello de JN18 via ISS, QSL?", l[0].reponse)
        // « CQ » inside a word is not a call.
        assertEquals(Etape.ENTENDUE, lignes(p(">ACQUISITION", "DL1ABC", 50))[0].etape)
    }

    @Test fun `un message pour moi passe en tete et demande son accuse`() {
        val l = lignes(p(">CQ", "DM2XYZ", 20), msg("EA3EA", "F4IOZ", "Hello QSL?{12", 40))
        assertEquals("EA3EA", l[0].indicatif); assertEquals(Etape.M_APPELLE, l[0].etape)
        assertEquals("12", l[0].aAccuser); assertEquals("QSL JN18, 73 via ISS", l[0].reponse); assertEquals("Hello QSL?", l[0].dernier)
    }

    @Test fun `mon appel sans reponse reste a renvoyer tel quel`() {
        val l = lignes(p(">QRV", "DL1ABC", 10), msg(moi, "DL1ABC", "Hello de JN18 via ISS", 30, viaIss = false, emis = true))
        assertEquals(Etape.APPELEE, l[0].etape); assertFalse(l[0].monDernierRepete)
        assertEquals("Hello de JN18 via ISS", l[0].reponse)
    }

    @Test fun `mon message revenu du satellite et sa reponse font l echange`() {
        val mien = msg(moi, "DL1ABC", "Hello de JN18 via ISS", 30, viaIss = false, emis = true)
        val revenu = msg(moi, "DL1ABC", "Hello de JN18 via ISS", 32)
        // Repeated by the satellite, but no word from the station: called, not yet an exchange.
        val a = lignes(p(">QRV", "DL1ABC", 10), mien, revenu)
        assertEquals(Etape.APPELEE, a[0].etape); assertTrue(a[0].monDernierRepete)
        val b = lignes(p(">QRV", "DL1ABC", 10), mien, revenu, msg("DL1ABC", moi, "QSL 73 de JO62", 60))
        assertEquals(Etape.ECHANGE, b[0].etape); assertEquals("73, merci pour le QSO via ISS", b[0].reponse)
    }

    @Test fun `sa demande suivie de ma reponse revenue du satellite fait aussi l echange`() {
        val l = lignes(msg("EA3EA", "F4IOZ-7", "Hello QSL?", 40), msg(moi, "EA3EA", "QSL JN18, 73 via ISS", 70, viaIss = false, emis = true), msg(moi, "EA3EA", "QSL JN18, 73 via ISS", 72))
        assertEquals(Etape.ECHANGE, l[0].etape)
        // Without the satellite's echo nor anything from the station, my answer may not have gone up.
        val sans = lignes(msg("EA3EA", "F4IOZ-7", "Hello QSL?", 40), msg(moi, "EA3EA", "QSL JN18, 73 via ISS", 70, viaIss = false, emis = true))
        assertEquals(Etape.APPELEE, sans[0].etape)
    }

    @Test fun `un accuse de sa part vaut reponse`() {
        val l = lignes(msg("EA3EA", "F4IOZ", "CQ", 20), msg(moi, "EA3EA", "Hello{07", 40, viaIss = false, emis = true), p(":F4IOZ-7  :ack07", "EA3EA", 55))
        assertEquals(Etape.ECHANGE, l[0].etape)
    }

    @Test fun `ce qui date d avant le passage ne compte plus et les serveurs ne sont pas des stations`() {
        assertTrue(lignes(p(">CQ", "DL1ABC", 10), a = 10 + 21 * 60).isEmpty())
        assertTrue(lignes(msg("ANSRVR", "F4IOZ", "N:HOTG hello", 40), msg(moi, "APRSPH", "HOTG salut", 50, viaIss = false, emis = true)).isEmpty())
    }

    @Test fun `mon dernier envoi dit si le satellite l a repete`() {
        val mien = p(">essai via ISS", moi, 30, viaIss = false, emis = true)
        val sans = AssistantQso.monDernierEnvoi(listOf(mien), moi, t0 + 60_000L)!!
        assertFalse(sans.repete); assertEquals(">essai via ISS", sans.texte)
        val avec = AssistantQso.monDernierEnvoi(listOf(mien, p(">essai via ISS", moi, 33)), moi, t0 + 60_000L)!!
        assertTrue(avec.repete); assertEquals(t0 + 33_000L, avec.repeteMs)
        assertNull(AssistantQso.monDernierEnvoi(listOf(mien), moi, t0 + 3_600_000L))
    }
}

/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.aprs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.TimeZone

class AprsJeudiTest {
    private fun utc(s: String): Long = SimpleDateFormat("yyyy-MM-dd HH:mm:ss").apply { timeZone = TimeZone.getTimeZone("UTC") }.parse(s)!!.time

    @Test fun le_jeudi_se_compte_en_utc_de_0h_a_23h59() {
        assertTrue(AprsJeudi.estJeudi(utc("2026-11-12 00:00:00")))
        assertTrue(AprsJeudi.estJeudi(utc("2026-11-12 23:59:59")))
        assertFalse(AprsJeudi.estJeudi(utc("2026-11-11 23:59:59")))
        assertFalse(AprsJeudi.estJeudi(utc("2026-11-13 00:00:00")))
        assertEquals(utc("2026-11-12 23:59:59") + 999, AprsJeudi.finJeudiMs(utc("2026-11-12 08:00:00")))
        // From a Thursday, the next one is a week on; from a Friday, six days on.
        assertEquals(utc("2026-11-19 00:00:00"), AprsJeudi.prochainDebutMs(utc("2026-11-12 08:00:00")))
        assertEquals(utc("2026-11-19 00:00:00"), AprsJeudi.prochainDebutMs(utc("2026-11-13 08:00:00")))
        assertEquals(utc("2026-11-12 00:00:00"), AprsJeudi.prochainDebutMs(utc("2026-11-11 23:00:00")))
    }

    @Test fun les_messages_du_net_suivent_le_format_des_pages() {
        assertEquals("CQ HOTG Hello from JN18 via ISS", AprsJeudi.texte(AprsJeudi.modele("ansrvr")!!, "Hello from JN18 via ISS"))
        assertEquals("HOTG Hello", AprsJeudi.texte(AprsJeudi.modele("aprsph")!!, " Hello "))
        assertEquals("K HOTG", AprsJeudi.texte(AprsJeudi.modele("garder")!!, "ignoré"))
        assertEquals("U HOTG", AprsJeudi.texte(AprsJeudi.modele("quitter")!!, ""))
        assertEquals("ANSRVR", AprsJeudi.modele("ansrvr")!!.dest); assertEquals("APRSPH", AprsJeudi.modele("aprsph")!!.dest)
        // 67 characters in all, accents off.
        assertEquals(67, AprsJeudi.texte(AprsJeudi.modele("ansrvr")!!, "é".repeat(100)).length)
        assertEquals(67 - 8, AprsJeudi.longueurLibre(AprsJeudi.modele("ansrvr")!!))
        assertEquals(0, AprsJeudi.longueurLibre(AprsJeudi.modele("quitter")!!))
        assertEquals("Hello from JN18 via ISS", AprsJeudi.messageDefaut("jn18fs", true))
        assertEquals("Hello", AprsJeudi.messageDefaut("", false))
    }

    private fun emis(t: Long, dest: String, texte: String, id: String?) = Paquet(
        AprsEmission.trame("F4IOZ", listOf("ARISS"), AprsEmission.message(dest, texte, id)), t, TypeAprs.MESSAGE,
        destinataire = dest, message = texte, idMessage = id, emis = true)
    private fun recu(t: Long, de: String, moi: String, corps: String, id: String) = Paquet(
        Trame(Adresse(AprsEmission.TOCALL), Adresse.de(de), emptyList(), (":" + moi.padEnd(9) + ":" + corps).toByteArray()), t, TypeAprs.ACCUSE,
        destinataire = moi, message = corps, idMessage = id)

    @Test fun l_accuse_du_destinataire_ferme_le_message_numerote() {
        val t = 1_000_000L
        val p = listOf(
            emis(t, "ANSRVR", "CQ HOTG Hello", "12"), emis(t + 60_000, "APRSPH", "HOTG Hello", "13"), emis(t + 120_000, "K1ABC", "salut", null),
            recu(t + 30_000, "ANSRVR", "F4IOZ", "ack12", "12"),
            recu(t + 90_000, "SOMEONE", "F4IOZ", "ack13", "13"),
            // An ack for another station's number: not ours.
            recu(t + 40_000, "ANSRVR", "N0XYZ", "ack13", "13"))
        val l = SuiviEnvois.derive(p, "F4IOZ", t + 200_000)
        assertEquals(3, l.size)
        val par = l.associateBy { it.dest }
        assertEquals(SuiviEnvois.Etat.ACQUITTE, par["ANSRVR"]!!.etat)
        assertEquals(t + 30_000, par["ANSRVR"]!!.accuseMs)
        // APRSPH's number was acked by someone else: still waiting.
        assertEquals(SuiviEnvois.Etat.ATTENTE, par["APRSPH"]!!.etat)
        assertEquals(SuiviEnvois.Etat.SANS_NUMERO, par["K1ABC"]!!.etat)
        assertEquals("K1ABC", l[0].dest)
        // Much later, with no answer: said so; a refusal is a refusal.
        val tard = SuiviEnvois.derive(p, "F4IOZ", t + 2 * SuiviEnvois.DELAI_ACCUSE_MS)
        assertEquals(SuiviEnvois.Etat.SANS_ACCUSE, tard.first { it.dest == "APRSPH" }.etat)
        val rej = SuiviEnvois.derive(listOf(emis(t, "ANSRVR", "x", "5"), recu(t + 1000, "ANSRVR", "F4IOZ", "rej5", "5")), "F4IOZ", t + 5000)
        assertEquals(SuiviEnvois.Etat.REFUSE, rej.single().etat)
        assertNotNull(SuiviEnvois.json(l))
    }
}

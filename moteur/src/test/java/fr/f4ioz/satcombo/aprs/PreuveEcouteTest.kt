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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Who heard my frame: read from APRS-IS lines. */
class PreuveEcouteTest {

    private val t = 1_795_000_000_000L

    @Test fun `le filtre et la connexion ne demandent que mon indicatif en lecture seule`() {
        assertEquals("b/F4IOZ/F4IOZ-*", PreuveEcoute.filtre("f4ioz-7"))
        assertEquals("user F4IOZ pass -1 vers SatMe-PC 2026.11.9 filter b/F4IOZ/F4IOZ-*", PreuveEcoute.connexion("F4IOZ-7", "SatMe-PC", "2026.11.9"))
        assertNull(PreuveEcoute.filtre("")); assertNull(PreuveEcoute.connexion("a b", "SatMe-PC", "1"))
    }

    @Test fun `ma trame relayee par un iGate apres le satellite est une preuve`() {
        val p = PreuveEcoute.lit("F4IOZ-7>APZSME,RS0ISS*,qAR,DB0XYZ-10::DL1ABC   :Hello de JN18 via ISS", "F4IOZ", t)!!
        assertEquals("DB0XYZ-10", p.igate); assertEquals("ISS", p.satellite); assertEquals("qAR", p.q)
        assertEquals(":DL1ABC   :Hello de JN18 via ISS", p.info); assertEquals("F4IOZ-7", p.source)
        // Heard direct by an iGate nearby: a proof too, without a satellite.
        assertNull(PreuveEcoute.lit("F4IOZ-7>APZSME,ARISS,qAO,F5ZZZ-10:>essai", "F4IOZ-7", t)!!.satellite)
    }

    @Test fun `ce qui n a pas ete entendu sur l air ou n est pas a moi n est pas une preuve`() {
        assertNull(PreuveEcoute.lit("# aprsc 2.1.15 20 Nov 2026 07:00:00 GMT T2FRANCE", "F4IOZ", t))
        assertNull(PreuveEcoute.lit("F4IOZ-7>APZSME,TCPIP*,qAC,T2FRANCE:>depuis Internet", "F4IOZ", t))
        assertNull(PreuveEcoute.lit("F4IOZ-7>APZSME,qAS,F4IOZ-7:>injectee", "F4IOZ", t))
        assertNull(PreuveEcoute.lit("DL1ABC>APRS,RS0ISS*,qAR,DB0XYZ-10:>pas moi", "F4IOZ", t))
        assertNull(PreuveEcoute.lit("F4IOZ-7>APZSME,RS0ISS*:>sans construction q", "F4IOZ", t))
        assertNull(PreuveEcoute.lit("", "F4IOZ", t)); assertNull(PreuveEcoute.lit("pas une trame", "F4IOZ", t))
        assertNull(PreuveEcoute.lit("F4IOZ-7>APZSME,RS0ISS*,qAR:>iGate absent", "F4IOZ", t))
    }

    @Test fun `la preuve se rattache a la trame envoyee juste avant`() {
        fun envoi(texte: String, quand: Long) = Aprs.lit(Trame(Adresse("APZSME"), Adresse.de("F4IOZ-7"), listOf(Adresse.de("ARISS")), texte.toByteArray(Charsets.ISO_8859_1)), quand).copy(emis = true)
        val p = PreuveEcoute.lit("F4IOZ-7>APZSME,RS0ISS*,qAR,DB0XYZ-10:>essai via ISS", "F4IOZ", t + 4_000)
        assertNotNull(p)
        assertTrue(p!!.pour(envoi(">essai via ISS", t)))
        assertFalse(p.pour(envoi(">autre texte", t)))
        assertFalse(p.pour(envoi(">essai via ISS", t - 600_000)))   // an older sending of the same words
        assertFalse(p.pour(envoi(">essai via ISS", t).copy(emis = false)))
    }
}

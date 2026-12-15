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
import org.junit.Assert.assertNull
import org.junit.Test

/** The satellites' APRS paths: the table, the operator's own, what was heard. */
class CheminsSatelliteTest {

    private val t0 = 1_795_000_000_000L
    private fun p(de: String, relais: List<Adresse>, sat: String, s: Int = 0) =
        Aprs.lit(Trame(Adresse("APRS"), Adresse.de(de), relais, ">x".toByteArray()), t0 + s * 1000L).copy(satellite = sat)

    @Test fun `le satellite est reconnu sous les noms du catalogue`() {
        assertEquals("ISS", CheminsSatellite.pour("ISS (ZARYA)")!!.cle)
        assertEquals("ISS", CheminsSatellite.pour("iss")!!.cle)
        assertEquals("NO-44", CheminsSatellite.pour("PCSAT (NO-44)")!!.cle)
        assertEquals("SONATE-2", CheminsSatellite.pour("SONATE-2")!!.cle)
        assertEquals("IO-86", CheminsSatellite.pour("LAPAN-A2")!!.cle)
        // « ISS » dans un autre nom n'est pas l'ISS.
        assertNull(CheminsSatellite.pour("MISSION-1")); assertNull(CheminsSatellite.pour("TISSAT")); assertNull(CheminsSatellite.pour(""))
    }

    @Test fun `le chemin est celui de la table sauf choix valide de l operateur`() {
        assertEquals(listOf("ARISS"), CheminsSatellite.chemin("ISS (ZARYA)") { null })
        assertEquals(listOf("W3ADO-1"), CheminsSatellite.chemin("NO-44") { null })
        assertEquals(listOf("ARISS"), CheminsSatellite.chemin("NO-44") { if (it == "NO-44") "ariss" else null })
        // Un choix invalide est ignoré ; un satellite inconnu garde ARISS.
        assertEquals(listOf("DP0SNX"), CheminsSatellite.chemin("SONATE-2") { "pas un chemin !" })
        assertEquals(listOf("ARISS"), CheminsSatellite.chemin("AO-91") { "W3ADO-1" })
    }

    @Test fun `un chemin tape est valide a un ou deux indicatifs`() {
        assertEquals(listOf("ARISS"), CheminsSatellite.valide(" ariss "))
        assertEquals(listOf("W3ADO-1", "WIDE2-1"), CheminsSatellite.valide("w3ado-1, wide2-1"))
        assertNull(CheminsSatellite.valide("")); assertNull(CheminsSatellite.valide("A,B,C"))
        assertNull(CheminsSatellite.valide("TROPLONG1")); assertNull(CheminsSatellite.valide("F4IOZ-16")); assertNull(CheminsSatellite.valide("AR*SS"))
    }

    @Test fun `les digipeaters entendus sont ranges par satellite sans les relais au sol`() {
        val o = CheminsSatellite.observes(listOf(
            p("DL1ABC", listOf(Adresse("RS0ISS", repete = true)), "ISS", 0),
            p("F1ABC", listOf(Adresse("RS0ISS", repete = true)), "", 60),
            p("F1XYZ", listOf(Adresse("F5KTR", 3, repete = true), Adresse("WIDE1", repete = true)), "ISS", 90),
            p("DK3ML", listOf(Adresse("DP0SNX", repete = true)), "", 120),
            p("F1AAA", listOf(Adresse.de("ARISS")), "ISS", 150),
        ))
        assertEquals(listOf(CheminsSatellite.Observation("RS0ISS", 2, t0 + 60_000L)), o["ISS"])
        assertEquals("DP0SNX", o["SONATE-2"]!!.single().digi)
        assertEquals(setOf("ISS", "SONATE-2"), o.keys)
    }
}

/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.domain

import fr.f4ioz.satcombo.domain.LieuxStation.Lieu
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The station's places: read from the online log, merged with those kept, checked. */
class LieuxStationTest {

    private val maison = mapOf("station_id" to "1", "station_profile_name" to "Maison", "station_gridsquare" to "jn18fs", "station_callsign" to "f4ioz",
        "station_dxcc" to "227", "station_cq" to "14", "station_itu" to "27", "station_iota" to "", "station_sota" to "null", "station_power" to "0")

    @Test fun `un lieu wavelog garde son nom son carre son indicatif et ses elements renseignes`() {
        val l = LieuxStation.depuisWavelog(maison)!!
        assertEquals("w1", l.cle); assertEquals("Maison", l.nom); assertEquals("JN18FS", l.carres); assertEquals("F4IOZ", l.indicatif); assertEquals("1", l.profil)
        assertTrue(l.actif)
        assertEquals(listOf("DXCC" to "227", "Zone CQ" to "14", "Zone ITU" to "27"), l.elements.toList())
        assertNull(LieuxStation.depuisWavelog(mapOf("station_id" to "2")))
        assertNull(LieuxStation.depuisWavelog(mapOf("station_gridsquare" to "JN18")))
        assertEquals("JN06", LieuxStation.depuisWavelog(mapOf("station_id" to "3", "station_gridsquare" to "JN06"))!!.nom)
    }

    @Test fun `la fusion garde la coche met a jour le nom ajoute les nouveaux et ne perd rien`() {
        val locaux = listOf(
            Lieu("w1", "Maison", "JN18FS", "F4IOZ", "1", actif = false),
            Lieu("m1", "Chez Paul", "JN05AA"),
            Lieu("w9", "Ancien", "IN88", "F4IOZ/P", "9"),
        )
        val enLigne = listOf(Lieu("w1", "Domicile", "JN18FS", "F4IOZ", "1", elements = mapOf("DXCC" to "227")), Lieu("w4", "Sommet", "JN16,JN06", "F4IOZ/P", "4"))
        val f = LieuxStation.fusionne(locaux, enLigne)
        assertEquals(listOf("w1", "m1", "mw9", "w4"), f.map { it.cle })
        assertEquals("Domicile", f[0].nom); assertFalse(f[0].actif); assertEquals("227", f[0].elements["DXCC"])
        assertEquals("", f[2].profil); assertEquals("Ancien", f[2].nom)
        assertTrue(f[3].actif)
        // Relire une seconde fois ne change plus rien.
        assertEquals(f, LieuxStation.fusionne(f, enLigne))
    }

    @Test fun `carres et locator d un lieu`() {
        val ligne = Lieu("w4", "Sommet", "jn16ab, JN06")
        assertEquals(setOf("JN16", "JN06"), LieuxStation.carres4(ligne)); assertEquals("JN16AB", LieuxStation.locator(ligne))
    }

    @Test fun `un lieu tape a la main est verifie`() {
        assertNull(LieuxStation.refus("Plage", "IN87"))
        assertNull(LieuxStation.refus("Coin", "JN16,JN06,JN15,JN05"))
        assertNotNull(LieuxStation.refus("", "IN87")); assertNotNull(LieuxStation.refus("Plage", ""))
        assertNotNull(LieuxStation.refus("Plage", "ZZ99")); assertNotNull(LieuxStation.refus("Plage", "IN8"))
        assertNotNull(LieuxStation.refus("Trop", "JN16,JN06,JN15,JN05,JN04"))
        assertEquals("m3", LieuxStation.cleLibre(listOf(Lieu("m2", "a", "JN18"), Lieu("w7", "b", "JN18"), Lieu("mw9", "c", "JN18"))))
        assertEquals("m1", LieuxStation.cleLibre(emptyList()))
    }

    @Test fun `les lieux s ecrivent et se relisent`() {
        val l = listOf(Lieu("w1", "Maison", "JN18FS", "F4IOZ", "1", false, linkedMapOf("DXCC" to "227", "Zone CQ" to "14")), Lieu("m1", "Chez « Paul »", "JN05AA"))
        assertEquals(l, LieuxStation.lit(LieuxStation.ecrit(l)))
        assertTrue(LieuxStation.lit("pas du json").isEmpty())
    }
}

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

/** APRS telemetry read from the frames: the measures, the definitions, the series. */
class TelemesureAprsTest {

    private val t0 = 1_795_000_000_000L
    private fun p(info: String, de: String, min: Int) =
        Aprs.lit(Trame(Adresse("APRS"), Adresse.de(de), emptyList(), info.toByteArray(Charsets.ISO_8859_1)), t0 + min * 60_000L)
    private fun def(station: String, texte: String, min: Int) = p(":" + station.padEnd(9) + ":" + texte, station, min)

    @Test fun `une mesure classique donne sa sequence ses cinq valeurs et ses huit bits`() {
        val m = TelemesureAprs.lit("T#251,190,010,000,028,179,00000101")!!
        assertEquals("251", m.sequence)
        assertEquals(listOf(190.0, 10.0, 0.0, 28.0, 179.0), m.valeurs)
        assertEquals(listOf(false, false, false, false, false, true, false, true), m.bits)
    }

    @Test fun `valeurs decimales champ vide commentaire colle et canaux en moins sont acceptes`() {
        val m = TelemesureAprs.lit("T#7,12.5,,3,00001111Solaire")!!
        assertEquals(listOf(12.5, null, 3.0), m.valeurs)
        assertEquals(listOf(false, false, false, false, true, true, true, true), m.bits)
        val sansBits = TelemesureAprs.lit("T#008,1,2,3,4,5")!!
        assertEquals(5, sansBits.valeurs.size); assertNull(sansBits.bits)
    }

    @Test fun `ce qui n est pas une mesure est refuse`() {
        assertNull(TelemesureAprs.lit(">T#001,1,2,3,4,5,00000000"))
        assertNull(TelemesureAprs.lit("T#"))
        assertNull(TelemesureAprs.lit("T#abc"))
        assertNull(TelemesureAprs.lit("T#001,x,y"))
    }

    @Test fun `la forme base91 en fin de commentaire est lue`() {
        // "!!" = 0, "!\"" = 1, "\"!" = 91 : séquence 1, deux valeurs 91 et 0.
        val m = TelemesureAprs.litBase91("balise |!\"\"!!!|")!!
        assertEquals("1", m.sequence); assertEquals(listOf(91.0, 0.0), m.valeurs); assertNull(m.bits)
        // Sept paires : cinq valeurs puis les bits (5 = bits 1 et 3).
        val b = TelemesureAprs.litBase91("|!!!\"!#!$!%!&!&|")!!
        assertEquals(listOf(1.0, 2.0, 3.0, 4.0, 5.0), b.valeurs)
        assertEquals(listOf(true, false, true, false, false, false, false, false), b.bits)
        assertNull(TelemesureAprs.litBase91("un | au milieu | du texte"))
        assertNull(TelemesureAprs.litBase91("|abc|"))
    }

    @Test fun `les definitions donnent noms unites equations et sens des bits`() {
        var d = TelemesureAprs.Definition()
        d = TelemesureAprs.definit(d, "PARM.Volt_in,Rx_1h,Dg_1h,Eff_1h,Temp,O1,O2,O3,O4,I1,I2,I3,I4")
        d = TelemesureAprs.definit(d, "UNIT.Volt,Pkt,Pkt,Pcnt,C,On,On,On,On,Hi,Hi,Hi,Hi")
        d = TelemesureAprs.definit(d, "EQNS.0,0.073,0,0,10,0,0,10,0,0,1,0,0,0.12,0")
        d = TelemesureAprs.definit(d, "BITS.11110000,WX3in1Plus20 Telemetry")
        assertEquals("Volt_in", d.nom(0)); assertEquals("I4", d.nom(12)); assertEquals("C", d.unite(4))
        assertEquals(13.87, d.equation(0).de(190.0), 1e-9)
        assertEquals(21.48, d.equation(4).de(179.0), 1e-9)
        assertTrue(d.actif(0, true)); assertFalse(d.actif(0, false)); assertTrue(d.actif(7, false))
        assertEquals("WX3in1Plus20 Telemetry", d.titre)
    }

    @Test fun `sans definition les canaux gardent un nom et la valeur brute`() {
        val d = TelemesureAprs.Definition()
        assertEquals("A1", d.nom(0)); assertEquals("B8", d.nom(12)); assertEquals("", d.unite(2))
        assertEquals(42.0, d.equation(3).de(42.0), 0.0)
        // Une équation toute à zéro ou incomplète ne met pas la courbe à plat.
        val e = TelemesureAprs.definit(d, "EQNS.0,0,0,0,2,1")
        assertEquals(42.0, e.equation(0).de(42.0), 0.0); assertEquals(85.0, e.equation(1).de(42.0), 0.0)
        assertEquals(d, TelemesureAprs.definit(d, "BITS.1111,trop court"))
    }

    @Test fun `la serie d une station applique ses equations meme arrivees apres et ignore les doublons`() {
        val paquets = listOf(
            p("T#001,190,010,000,028,179,00000000", "F6FKQ-3", 0),
            p("T#001,190,010,000,028,179,00000000", "F6FKQ-3", 1),      // la même, relayée
            p("T#002,200,011,000,030,180,10000000", "F6FKQ-3", 20),
            def("F6FKQ-3", "EQNS.0,0.073,0,0,10,0,0,10,0,0,1,0,0,0.12,0", 25),
            def("F6FKQ-3", "PARM.Volt_in,Rx_1h", 26),
            p("T#001,5,5,5,5,5,00000000", "F1ABC", 3),                   // une autre station
            p(">statut", "F6FKQ-3", 4),
        ).shuffled(java.util.Random(7))
        val s = TelemesureAprs.serie("f6fkq-3", paquets)
        assertEquals("F6FKQ-3", s.station)
        assertEquals(2, s.points.size)
        assertEquals(listOf("001", "002"), s.points.map { it.sequence })
        assertEquals(13.87, s.points[0].valeurs[0]!!, 1e-9); assertEquals(190.0, s.points[0].brutes[0]!!, 0.0)
        assertEquals(14.6, s.points[1].valeurs[0]!!, 1e-9)
        assertEquals("Volt_in", s.definition.nom(0))
        assertTrue(s.points[1].bits!![0])
    }

    @Test fun `une sequence qui revient apres un tour de compteur est un nouveau point`() {
        val s = TelemesureAprs.serie("F1ABC", listOf(p("T#001,1,1,1,1,1,00000000", "F1ABC", 0), p("T#001,2,2,2,2,2,00000000", "F1ABC", 600)))
        assertEquals(2, s.points.size)
    }

    @Test fun `les stations qui envoient de la telemesure sont comptees`() {
        val st = TelemesureAprs.stations(listOf(p("T#001,1,1,1,1,1,00000000", "F1ABC", 0), p("T#002,1,1,1,1,1,00000000", "F1ABC", 9), p(">rien", "F1XYZ", 1)))
        assertEquals(setOf("F1ABC"), st.keys); assertEquals(2, st["F1ABC"]!!.first); assertEquals(t0 + 9 * 60_000L, st["F1ABC"]!!.second)
        assertNotNull(TelemesureAprs.mesure(p("T#001,1,1,1,1,1,00000000", "F1ABC", 0)))
    }
}

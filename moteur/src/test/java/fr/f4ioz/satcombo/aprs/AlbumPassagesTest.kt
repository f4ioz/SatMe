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
import org.junit.Assert.assertTrue
import org.junit.Test

/** The album of the passes heard: pages, records, the passport's stamps. */
class AlbumPassagesTest {

    private val t0 = 1_795_000_000_000L
    private val h = 3_600_000L
    private val iss = listOf(Adresse("RS0ISS", repete = true))
    private fun p(info: String, de: String, t: Long, via: List<Adresse> = iss) = Aprs.lit(Trame(Adresse("APRS"), Adresse.de(de), via, info.toByteArray(Charsets.ISO_8859_1)), t)
    private fun munich(de: String, t: Long) = p("=4808.00N/01134.00E-via ISS", de, t)
    private fun madrid(de: String, t: Long) = p("=4025.00N/00342.00W-via ISS", de, t)

    private val journal = listOf(
        munich("DL1ABC", t0), madrid("EA4XYZ", t0 + 60_000), p(">sans position", "DL2DEF", t0 + 90_000),
        p(">balise", "RS0ISS", t0 + 5 * h, emptyList()),                       // un passage sans station : pas de page
        munich("DL9ZZZ-7", t0 + 10 * h), munich("F4IOZ-7", t0 + 10 * h + 30_000),
    )
    private val a = AlbumPassages.album(journal, "F4IOZ", 48.8, 2.3)

    @Test fun `une page par passage avec une station au moins - la plus recente d abord`() {
        assertEquals(2, a.pages.size)
        assertEquals(listOf("DL9ZZZ"), a.pages[0].stations)
        assertEquals(listOf("DL1ABC", "EA4XYZ", "DL2DEF"), a.pages[1].stations)
        assertEquals(2, a.pages[1].carres); assertEquals("EA4XYZ", a.pages[1].loinIndicatif); assertTrue(a.pages[1].loinKm!! in 1000..1100)
        assertEquals(2, a.pages[1].pays.size)
    }

    @Test fun `les records et les totaux portent sur tous les passages`() {
        assertEquals("EA4XYZ", a.plusLoin!!.qui); assertEquals(t0, a.plusLoin!!.quand)
        assertEquals(3, a.plusDeStations!!.valeur); assertEquals(2, a.plusDeCarres!!.valeur)
        assertEquals(4, a.stations); assertEquals(2, a.carres)
        assertTrue(a.etoiles >= 2)
    }

    @Test fun `le passeport a un tampon par pays date de la premiere ecoute`() {
        assertEquals(2, a.tampons.size)
        val de = a.tampons[0]
        assertEquals(t0, de.premier); assertEquals("DL1ABC", de.station); assertEquals(3, de.stations)
        assertEquals("EA4XYZ", a.tampons[1].station); assertEquals(1, a.tampons[1].stations)
        assertTrue(de.pays.isNotBlank()); assertTrue(de.pays != a.tampons[1].pays)
    }

    @Test fun `un journal vide donne un album vide`() {
        val v = AlbumPassages.album(emptyList(), "F4IOZ", 48.8, 2.3)
        assertTrue(v.pages.isEmpty()); assertTrue(v.tampons.isEmpty()); assertEquals(null, v.plusLoin); assertEquals(0, v.etoiles)
    }
}

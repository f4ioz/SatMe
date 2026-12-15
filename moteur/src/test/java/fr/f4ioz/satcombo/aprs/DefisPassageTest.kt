/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.aprs

import fr.f4ioz.satcombo.aprs.DefisPassage.Sorte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The goals of a pass: chosen from what was heard before it, counted from what came during it. */
class DefisPassageTest {

    private val t0 = 1_795_000_000_000L
    private val h = 3_600_000L
    private val iss = listOf(Adresse("RS0ISS", repete = true))
    private val lat = 48.8; private val lon = 2.3

    private fun p(info: String, de: String, t: Long, via: List<Adresse> = iss, emis: Boolean = false) =
        Aprs.lit(Trame(Adresse("APRS"), Adresse.de(de), via, info.toByteArray(Charsets.ISO_8859_1)), t).copy(emis = emis)
    /** A position near Munich (about 690 km), Madrid (about 1050 km) or Paris. */
    private fun munich(de: String, t: Long) = p("=4808.00N/01134.00E-via ISS", de, t)
    private fun madrid(de: String, t: Long) = p("=4025.00N/00342.00W-via ISS", de, t)
    private fun stockholm(de: String, t: Long) = p("=5920.00N/01804.00E-via ISS", de, t)

    @Test fun `les trois defis tournent avec le nombre de passages deja entendus`() {
        assertEquals(listOf(Sorte.CARRE, Sorte.LOIN, Sorte.BALISE), DefisPassage.choix(0))
        assertEquals(listOf(Sorte.NOUVELLE, Sorte.NOMBRE, Sorte.BALISE), DefisPassage.choix(1))
        assertEquals(listOf(Sorte.PAYS, Sorte.LOIN, Sorte.MESSAGE), DefisPassage.choix(2))
        assertEquals(listOf(Sorte.NOUVELLE, Sorte.LOIN, Sorte.ECHO), DefisPassage.choix(4))
        assertEquals(3, (0 until 12).flatMap { DefisPassage.choix(it) }.map { it }.toSet().size.coerceAtMost(3))
        assertEquals(Sorte.entries.toSet(), (0 until 12).flatMap { DefisPassage.choix(it) }.toSet())
    }

    @Test fun `premier passage - un carre neuf et une station au-dela de 800 km sont comptes`() {
        val l = listOf(munich("DL1ABC", t0 + 60_000), madrid("EA4XYZ", t0 + 120_000), p(">ARISS-International Space Station", "RS0ISS", t0 + 90_000, emptyList()))
        val d = DefisPassage.defis(l, "F4IOZ", lat, lon, t0, t0 + 10 * 60_000)
        assertEquals(listOf(Sorte.CARRE, Sorte.LOIN, Sorte.BALISE), d.map { it.sorte })
        assertEquals(2, d[0].valeur); assertTrue(d[0].fait); assertEquals(listOf("JN58", "IN80"), d[0].exemples)
        assertEquals(800, d[1].objectif); assertTrue(d[1].valeur in 1000..1100); assertTrue(d[1].fait); assertEquals(listOf("EA4XYZ"), d[1].exemples)
        assertTrue(d[2].fait); assertEquals(listOf("RS0ISS"), d[2].exemples)
    }

    @Test fun `avant le passage les memes defis sont a zero`() {
        val d = DefisPassage.defis(emptyList(), "F4IOZ", lat, lon, t0, t0 + 10 * 60_000)
        assertEquals(listOf(Sorte.CARRE, Sorte.LOIN, Sorte.BALISE), d.map { it.sorte })
        assertTrue(d.none { it.fait }); assertEquals(listOf(0, 0, 0), d.map { it.valeur })
    }

    @Test fun `apres un passage - seules les stations jamais entendues comptent et l objectif suit l habitude`() {
        val hier = listOf(munich("DL1ABC", t0), madrid("EA4XYZ", t0 + 60_000))
        val debut = t0 + 24 * h
        val ce = listOf(munich("DL1ABC-7", debut + 60_000), stockholm("SM0NEW", debut + 120_000), munich("DL9ZZZ", debut + 180_000))
        val d = DefisPassage.defis(hier + ce, "F4IOZ", lat, lon, debut, debut + 10 * 60_000)
        assertEquals(listOf(Sorte.NOUVELLE, Sorte.NOMBRE, Sorte.BALISE), d.map { it.sorte })
        // DL1ABC-7 est la station d'hier sous un autre SSID.
        assertEquals(listOf("SM0NEW", "DL9ZZZ"), d[0].exemples); assertTrue(d[0].fait)
        // Hier : 2 stations ; l'objectif est une de plus.
        assertEquals(3, d[1].objectif); assertEquals(3, d[1].valeur); assertTrue(d[1].fait)
        assertFalse(d[2].fait)
    }

    @Test fun `mes trames les objets et ce qui ne vient pas du satellite ne comptent pas`() {
        val l = listOf(munich("F4IOZ-7", t0 + 10_000), p("=4808.00N/01134.00E-direct", "F1SOL", t0 + 20_000, emptyList()),
            munich("F4IOZ-7", t0 + 30_000).copy(emis = true), p(";BALLON   *111111z4808.00N/01134.00EO", "DL5OBJ", t0 + 40_000))
        val d = DefisPassage.defis(l, "F4IOZ", lat, lon, t0, t0 + 10 * 60_000)
        assertEquals(0, d[0].valeur); assertEquals(0, d[1].valeur)
    }

    @Test fun `tour des pays message entre deux stations et echo de ma trame`() {
        // Deux passages déjà entendus : le troisième propose PAYS, LOIN, MESSAGE.
        val avant = listOf(munich("DL1ABC", t0), munich("DL1ABC", t0 + 5 * h))
        val debut = t0 + 24 * h
        val ce = listOf(munich("DL1ABC", debut + 10_000), madrid("EA4XYZ", debut + 20_000), stockholm("SM0NEW", debut + 30_000),
            p(":EA4XYZ   :73 via ISS{12", "DL1ABC", debut + 40_000))
        val d = DefisPassage.defis(avant + ce, "F4IOZ", lat, lon, debut, debut + 10 * 60_000)
        assertEquals(listOf(Sorte.PAYS, Sorte.LOIN, Sorte.MESSAGE), d.map { it.sorte })
        assertEquals(3, d[0].objectif); assertEquals(3, d[0].valeur); assertTrue(d[0].fait)
        assertTrue(d[2].fait); assertEquals(listOf("DL1ABC → EA4XYZ"), d[2].exemples)
        // Quatre passages entendus : ECHO, tenu seulement si ma trame revient par le satellite.
        val quatre = (0 until 4).map { munich("DL1ABC", t0 + it * 5 * h) }
        val deb2 = t0 + 48 * h
        fun echo(l: List<Paquet>) = DefisPassage.defis(quatre + l, "F4IOZ", lat, lon, deb2, deb2 + 600_000).last()
        assertEquals(Sorte.ECHO, echo(emptyList()).sorte)
        assertFalse(echo(listOf(p(">essai", "F4IOZ-7", deb2 + 5_000, emptyList(), emis = true))).fait)
        assertTrue(echo(listOf(p(">essai", "F4IOZ-7", deb2 + 9_000))).fait)
    }

    @Test fun `le bilan compte les etoiles la serie et les passages parfaits`() {
        val l = listOf(
            // Passage 1 (CARRE, LOIN, BALISE) : les trois tenus.
            munich("DL1ABC", t0), madrid("EA4XYZ", t0 + 60_000), p(">balise", "RS0ISS", t0 + 90_000, emptyList()),
            // Passage 2 (NOUVELLE, NOMBRE, BALISE) : rien de neuf.
            munich("DL1ABC", t0 + 5 * h),
            // Passage 3 (PAYS, LOIN, MESSAGE) : loin seulement.
            madrid("EA4XYZ", t0 + 10 * h),
        )
        val j = DefisPassage.joues(l, "F4IOZ", lat, lon)
        assertEquals(3, j.size)
        assertEquals(listOf(3, 0, 1), j.map { x -> x.defis.count { it.fait } })
        val b = DefisPassage.bilan(j)
        assertEquals(3, b.passages); assertEquals(4, b.etoiles); assertEquals(1, b.serie); assertEquals(1, b.parfaits)
    }
}

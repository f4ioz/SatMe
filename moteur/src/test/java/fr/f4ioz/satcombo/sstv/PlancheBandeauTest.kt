/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.sstv

import fr.f4ioz.satcombo.sstv.Planche.Champ
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** The « Banner » sheets, the labelled fields and the layer order. */
class PlancheBandeauTest {

    private val etiq = listOf("Callsign", "Name", "Locator", "Date")

    @Test fun bandeauGardeSesCasesEtSesEncartsDansLaPlanche() {
        for (v in 0..1) {
            val m = Planche.genereBandeau("b", "B", etiq, v)
            assertEquals(12, m.cases.size)
            val zones = m.cases + m.textes.map { it.zone }
            assertTrue(zones.all { it.x >= 0f && it.y >= 0f && it.x + it.w <= 1.0001f && it.y + it.h <= 1.0001f })
            // The four fields: label then value, the value under its label.
            val valeurs = m.textes.filter { it.champ in listOf(Champ.INDICATIF, Champ.NOM, Champ.LOCATOR, Champ.DATES) && it.fond != 0 }
            assertEquals(4, valeurs.size)
            assertEquals(etiq, m.textes.filter { it.champ == Champ.LIBRE && it.libre in etiq }.map { it.libre })
            // The grid clears the bottom band and the title banner.
            val bas = valeurs.minOf { it.zone.y }
            assertTrue(m.cases.all { it.y + it.h <= bas })
            assertTrue(m.decor.isNotEmpty() && PlancheDecor.integre(m.decor) != null)
        }
    }

    @Test fun bandeauSurvitAuFichierAvecLesNouveauxChamps() {
        val m = Planche.genereBandeau("b", "B", etiq, 1)
        val lu = Planche.lit("b", Planche.ecrit(m))
        assertNotNull(lu)
        assertEquals(m.textes.map { it.champ }, lu!!.textes.map { it.champ })
        assertTrue(lu.textes.any { it.champ == Champ.NOM } && lu.textes.any { it.champ == Champ.LOCATOR })
    }

    @Test fun encartAjouteDeuxTextesEtSArrete() {
        var m = Planche.genereGrille("g", "G")
        val n0 = m.textes.size
        m = Planche.ajouteEncart(m, Champ.LOCATOR, "Locator")
        assertEquals(n0 + 2, m.textes.size)
        assertEquals(Champ.LIBRE, m.textes[n0].champ)
        assertEquals(Champ.LOCATOR, m.textes[n0 + 1].champ)
        assertTrue(m.textes[n0 + 1].zone.y >= m.textes[n0].zone.y + m.textes[n0].zone.h)
        while (m.textes.size + 2 <= Planche.TEXTES_MAX) m = Planche.ajouteEncart(m, Champ.NOM, "Name")
        assertSame(m, Planche.ajouteEncart(m, Champ.NOM, "Name"))
    }

    @Test fun ordreDesCouches() {
        val m = Planche.genereGrille("g", "G")
        val premier = m.textes[0]
        val d = Planche.decaleTexte(m, 0, 1)
        assertEquals(premier, d.textes[1])
        assertSame(m, Planche.decaleTexte(m, 0, -1))
        assertSame(m, Planche.decaleTexte(m, m.textes.size - 1, 1))
        // The template's places follow the text.
        val avecOrigine = m.copy(textesOrigine = m.textes.map { it.copy(zone = Planche.Zone(0.1f, 0.1f, 0.1f, 0.1f)) })
        val d2 = Planche.decaleTexte(avecOrigine, 0, 2)
        assertEquals(d2.textes.size, d2.textesOrigine.size)
        val e = Planche.Ecusson("a", Planche.Zone(0f, 0f, 0.1f, 0.1f)); val f = e.copy(fichier = "b")
        val me = m.copy(ecussons = listOf(e, f))
        assertEquals(listOf(f, e), Planche.decaleEcusson(me, 0, 1).ecussons)
        assertFalse(Planche.ECUSSONS_MAX < 4)
    }
}

/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.domain

import fr.f4ioz.satcombo.domain.ZonesReceptionQo100.Sstv
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The zones in reception on QO-100: their place in the sky, their labels, their colours, the search's find fading. */
class ZonesReceptionQo100Test {
    private val d = 10_489_620_000L

    @Test fun la_bande_du_recepteur_suit_la_bande_laterale() {
        assertEquals((d + 300)..(d + 2_700), ZonesReceptionQo100.bandeRecepteur(d, "USB", 2_700))
        assertEquals((d - 2_700)..(d - 300), ZonesReceptionQo100.bandeRecepteur(d, "LSB", 2_700))
        assertEquals((d - 6_000)..(d + 6_000), ZonesReceptionQo100.bandeRecepteur(d, "FM", 12_000))
        // A narrow CW filter: the low edge comes down with it.
        assertEquals((d + 125)..(d + 500), ZonesReceptionQo100.bandeRecepteur(d, "usb", 500))
        // No width set: the usual 2.7 kHz; an absurd one held in bounds.
        assertEquals((d + 300)..(d + 2_700), ZonesReceptionQo100.bandeRecepteur(d, "USB", 0))
        assertEquals((d + 25)..(d + 100), ZonesReceptionQo100.bandeRecepteur(d, "USB", 60))
    }

    @Test fun etiquettes_du_principal_du_parallele_et_des_canaux() {
        val p = ZonesReceptionQo100.principal(d, "USB", 2_700, Sstv("Martin M1", 108, 256, 88))
        assertEquals("SSTV · Martin M1 · 42 %", p.etiquette); assertEquals("SSTV", p.court)
        assertTrue(p.principal); assertTrue(p.enCours); assertEquals("#FFB454", p.couleur)
        val repos = ZonesReceptionQo100.principal(d, "USB", 2_700, Sstv())
        assertEquals("SSTV · à l'écoute", repos.etiquette); assertFalse(repos.enCours)
        assertNull(Sstv().pourcent); assertEquals(100, Sstv("PD 50", 300, 256).pourcent)
        val par = ZonesReceptionQo100.parallele(d, "USB", 2_700, Sstv("Robot 36", 60, 240))
        assertEquals("SSTV ∥ · Robot 36 · 25 %", par.etiquette); assertFalse(par.principal)
        val c = ZonesReceptionQo100.canalSstv(2, 10_489_630_000L, Sstv("PD 50", 0, 496, 71), "PD 50")
        assertEquals("canal 2 · PD 50 · 0 %", c.etiquette); assertEquals("canal 2", c.court); assertEquals(2, c.id)
        // A picture's audio: 1 100 to 2 300 Hz over the channel's dial.
        assertEquals(10_489_631_100L, c.basHz); assertEquals(10_489_632_300L, c.hautHz)
        val attente = ZonesReceptionQo100.canalSstv(1, d, Sstv(), "Scottie S1")
        assertEquals("canal 1 · Scottie S1", attente.etiquette); assertEquals("Scottie S1", attente.mode)
        // One colour per kind, all different.
        assertEquals(ZonesReceptionQo100.Type.entries.size, ZonesReceptionQo100.Type.entries.map { it.couleur }.toSet().size)
    }

    @Test fun les_decodeurs_multiples_gardent_leur_couleur_et_leur_bande() {
        val ft8 = ZonesReceptionQo100.multiple(3, d, DecodeursMultiples.Decodeur.FT8, "USB", ecoute = false)
        assertEquals("FT8", ft8.etiquette); assertEquals("#B07CFF", ft8.couleur); assertEquals((d + 200)..(d + 3_000), ft8.basHz..ft8.hautHz)
        assertEquals("BLU", ft8.mode)
        val psk = ZonesReceptionQo100.multiple(4, d, DecodeursMultiples.Decodeur.PSK31, "USB", ecoute = true)
        assertEquals("PSK31 🔈", psk.etiquette); assertEquals("PSK31", psk.court); assertEquals(d + 940, psk.basHz)
        val cw = ZonesReceptionQo100.multiple(5, d, DecodeursMultiples.Decodeur.CW, "CW", ecoute = false)
        assertEquals((d + 450)..(d + 950), cw.basHz..cw.hautHz)
        val sk = ZonesReceptionQo100.skimmerCw(10_489_505_000L, 10_489_540_000L)
        assertEquals("CW skimmer", sk.etiquette); assertEquals(DecodeursMultiples.Decodeur.CW.couleur, sk.couleur)
    }

    @Test fun la_fouille_et_la_trouvaille_qui_s_efface() {
        val f = ZonesReceptionQo100.fouille(d, 5_000, false, 1L, 2L)
        assertEquals(d + 1_200 - 5_000, f.basHz); assertEquals(d + 2_300 + 5_000, f.hautHz); assertFalse(f.transpondeur)
        val t = ZonesReceptionQo100.fouille(d, 250_000, true, 10_489_540_000L, 10_489_990_000L)
        assertEquals(10_489_540_000L, t.basHz); assertTrue(t.transpondeur)
        // On its own dial (the whole transponder), or an offset from the main dial: the mark in the picture's middle.
        assertEquals(d + 1_700, ZonesReceptionQo100.trouvaille(0L, d, null, "Scottie S1", 54)!!.hz)
        assertEquals(d + 2_000 + 1_700, ZonesReceptionQo100.trouvaille(d, null, 2_000, "PD 50", 3)!!.hz)
        assertEquals("PD 50", ZonesReceptionQo100.trouvaille(d, null, -800, "PD 50", 120)!!.mode)
        assertNull(ZonesReceptionQo100.trouvaille(d, null, 2_000, "PD 50", 121))
        assertNull(ZonesReceptionQo100.trouvaille(d, null, null, "PD 50", 3))
    }

    @Test fun le_principal_se_dessine_en_dernier() {
        val l = listOf(
            ZonesReceptionQo100.principal(d, "USB", 2_700, Sstv()),
            ZonesReceptionQo100.skimmerCw(10_489_505_000L, 10_489_540_000L),
            ZonesReceptionQo100.canalSstv(1, d + 10_000, Sstv(), ""),
        )
        assertEquals(listOf("skimmer", "canal", "principal"), ZonesReceptionQo100.ordonne(l).map { it.type.cle })
    }
}

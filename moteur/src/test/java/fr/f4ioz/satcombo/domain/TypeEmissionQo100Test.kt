/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.domain

import fr.f4ioz.satcombo.domain.TypeEmissionQo100.Decode
import fr.f4ioz.satcombo.domain.TypeEmissionQo100.Detecte
import fr.f4ioz.satcombo.domain.TypeEmissionQo100.Forme
import fr.f4ioz.satcombo.domain.TypeEmissionQo100.Genre
import fr.f4ioz.satcombo.domain.TypeEmissionQo100.Source
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The kind of each transmission on the QO-100 labels, from synthetic shapes, the band plan and the decoders. */
class TypeEmissionQo100Test {

    private val t = 1_800_000_000_000L
    private fun type(d: Detecte, dec: List<Decode> = emptyList()) = TypeEmissionQo100.classe(d, dec, t)

    @Test fun `une porteuse`() {
        val v = type(Detecte(10_489_900_000L, 30, Forme(presence = 1.0, bascules = 0.0, enveloppeDb = 0.4, ecartTonHz = 0.3, dureeS = 20.0)))
        assertEquals(TypeEmission.PORTEUSE, v.type); assertEquals(Source.FORME, v.source)
    }

    @Test fun `de la cw`() {
        val v = type(Detecte(10_489_520_000L, 80, Forme(presence = 0.45, bascules = 4.0, enveloppeDb = 1.0, ecartTonHz = 1.5, dureeS = 20.0)))
        assertEquals(TypeEmission.CW, v.type)
    }

    @Test fun `une blu de 2,7 kHz`() {
        val v = type(Detecte(10_489_701_300L, 2_700, Forme(presence = 0.7, bascules = 1.5, enveloppeDb = 6.0, ecartTonHz = 30.0, dureeS = 20.0)))
        assertEquals(TypeEmission.BLU, v.type)
    }

    @Test fun `du ft8 de 50 Hz sur 8 tons`() {
        val v = type(Detecte(10_489_541_022L, 50, Forme(presence = 0.84, bascules = 0.1, enveloppeDb = 0.8, ecartTonHz = 14.0, tons = 8, etendueTonsHz = 43.75, dureeS = 30.0)))
        assertEquals(TypeEmission.FT8, v.type)
    }

    @Test fun `une balise par sa place`() {
        assertEquals(TypeEmission.BALISE, type(Detecte(Qo100.BALISE_BASSE_HZ + 100, 100)).type)
        assertEquals(TypeEmission.BALISE, type(Detecte(Qo100.BALISE_MEDIANE_HZ, 900)).type)
        assertEquals(Source.POSITION, type(Detecte(Qo100.BALISE_HAUTE_HZ - 200, 60)).source)
        // A voice beside the middle beacon is no beacon.
        assertEquals(TypeEmission.BLU, type(Detecte(Qo100.BALISE_MEDIANE_HZ + 6_000, 2_700, Forme(presence = 0.6, enveloppeDb = 6.0))).type)
    }

    @Test fun `l_analyseur sur passe la forme, le decodeur passe l_analyseur`() {
        val s = Detecte(10_489_541_022L, 50, null, ClasseQo100.PSK31, 0.6)
        assertEquals(TypeEmission.PSK, type(s).type)
        val ft8 = Decode(10_489_541_030L, Genre.FT8, "CQ F4IOZ JN03", t - 5_000)
        val v = type(s, listOf(ft8))
        assertEquals(TypeEmission.FT8, v.type); assertEquals("F4IOZ", v.texte); assertEquals(Source.DECODEUR, v.source)
        // Too old, or too far: no longer its own.
        assertEquals(TypeEmission.PSK, type(s, listOf(ft8.copy(tMs = t - 120_000))).type)
        assertEquals(TypeEmission.PSK, type(s, listOf(ft8.copy(hz = ft8.hz + 400))).type)
    }

    @Test fun `le texte des decodeurs`() {
        val cw = Detecte(10_489_521_000L, 60, null, ClasseQo100.CW, 0.7)
        assertEquals("DL1ABC", type(cw, listOf(Decode(10_489_521_010L, Genre.CW, "CQ CQ DE DL1ABC DL1ABC K", t))).texte)
        val ft = Detecte(10_489_541_500L, 50, null, ClasseQo100.FT8, 0.7)
        assertEquals("EA4XYZ", type(ft, listOf(Decode(10_489_541_510L, Genre.FT8, "F4IOZ EA4XYZ -12", t))).texte)
        // A voice: its words (the end of them), the language heard.
        val blu = Detecte(10_489_701_500L, 2_600, null, ClasseQo100.BLU, 0.6)
        val v = type(blu, listOf(Decode(10_489_701_500L, Genre.PHONIE, "bonjour à tous ici F4IOZ dans le département de la Drôme, je vous reçois cinq sur neuf", t, null, "fr", 0.97)))
        assertEquals(TypeEmission.BLU, v.type); assertTrue(v.texte, v.texte.startsWith("…") && v.texte.endsWith("cinq sur neuf") && v.texte.length <= 41)
        assertEquals("fr", v.langue)
    }

    @Test fun `ce qui ne ressemble a rien`() {
        // In a voice segment, 2.5 kHz with no shape known: a voice, by the band plan.
        val v = type(Detecte(10_489_700_000L, 2_500))
        assertEquals(TypeEmission.BLU, v.type); assertEquals(Source.PLAN, v.source)
        // Steady and flat out of any plan: a data signal not known.
        assertEquals(TypeEmission.NUMERIQUE, type(Detecte(10_489_920_000L, 800, Forme(presence = 0.97, enveloppeDb = 1.0, ecartTonHz = 40.0))).type)
        // Neither: unknown.
        assertEquals(TypeEmission.INCONNU, type(Detecte(10_489_920_000L, 800, Forme(presence = 0.5, enveloppeDb = 5.0, ecartTonHz = 40.0))).type)
    }

    @Test fun `freedv nomme par l_analyseur`() {
        val v = type(Detecte(10_489_626_000L, 921, null, ClasseQo100.FREEDV, 0.8, "FreeDV 700D : OFDM, porteuses à 55,6 Hz, ≈ 921 Hz"))
        assertEquals(TypeEmission.FREEDV, v.type); assertEquals("FreeDV 700D", v.nom)
        assertEquals("FreeDV ?", type(Detecte(10_489_626_000L, 921, null, ClasseQo100.FREEDV, 0.4, "FreeDV ? : bloc plat")).nom)
    }

    @Test fun `forme des indicatifs`() {
        listOf("F4IOZ", "DL1ABC", "2E0ABC", "EA4XYZ", "F4IOZ/P", "VE2/F4IOZ").forEach { assertTrue(it, TypeEmissionQo100.plausible(it)) }
        listOf("5NN", "JN03", "JN03AB", "CQ", "599", "TU", "73").forEach { assertFalse(it, TypeEmissionQo100.plausible(it)) }
    }
}

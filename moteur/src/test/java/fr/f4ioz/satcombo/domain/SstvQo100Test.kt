/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** SSTV off QO-100: the decoder's source by the context, the receiver's tuning through the LNB, the chain in words. */
class SstvQo100Test {

    private fun src(reglage: String, sdrJoue: Boolean = true, poste: Boolean = false, qo: Boolean = false, leve: Boolean = false, geste: Boolean = false) =
        SstvQo100.source(reglage, sdrJoue, poste, qo, leve, geste)

    @Test fun `auto keeps its old answers away from QO-100`() {
        assertEquals("sdr", src("auto"))
        assertEquals("carte", src("auto", sdrJoue = false))
        assertEquals("carte", src("auto", poste = true))
        assertEquals("carte", src("auto", poste = true, leve = true))
        assertEquals("carte", src("n'importe quoi", sdrJoue = false))
    }

    @Test fun `auto takes the receiver on QO-100 while the rig waits for a pass`() {
        // The case reported: the rig in CAT on a LEO below the horizon, the receiver on QO-100.
        assertEquals("sdr", src("auto", poste = true, qo = true, leve = false))
        // The LEO is up: its pass through the rig comes first, as before.
        assertEquals("carte", src("auto", poste = true, qo = true, leve = true))
        // The receiver stopped: nothing to take.
        assertEquals("carte", src("auto", sdrJoue = false, poste = true, qo = true))
    }

    @Test fun `a source chosen by hand is never overridden by the detection`() {
        assertEquals("carte", src("carte", qo = true))
        assertEquals("carte", src("carte", poste = true, qo = true))
        assertEquals("sdr", src("sdr", sdrJoue = false))
        assertEquals("sdr", src("sdr", poste = true, leve = true))
    }

    @Test fun `the gesture takes the receiver only while it plays QO-100`() {
        assertEquals("sdr", src("carte", qo = true, geste = true))
        assertEquals("sdr", src("auto", poste = true, qo = true, leve = true, geste = true))
        // Gone from QO-100, or stopped: the setting counts again.
        assertEquals("carte", src("carte", qo = false, geste = true))
        assertEquals("carte", src("carte", sdrJoue = false, qo = true, geste = true))
        assertEquals("carte", src("auto", poste = true, qo = false, geste = true))
    }

    @Test fun `the reason is said only when QO-100 decided`() {
        assertEquals("", SstvQo100.raison("auto", true, false, false, false, false))
        assertTrue(SstvQo100.raison("auto", true, true, true, false, false).contains("détecté"))
        assertEquals("", SstvQo100.raison("auto", true, true, true, true, false))
        assertTrue(SstvQo100.raison("carte", true, false, true, false, true).contains("carte son"))
        assertEquals("", SstvQo100.raison("carte", true, false, true, false, false))
        assertTrue(SstvQo100.raison("sdr", true, false, true, false, false).contains("choisie"))
    }

    @Test fun `the default dial is inside the mixed segment and may be transmitted nowhere near a beacon`() {
        val s = Qo100.segment(SstvQo100.CADRAN_DEFAUT_HZ)!!
        assertEquals("mixte", s.cle)
        assertEquals(Qo100.Usage.MIXTE, s.usage)
        // The picture's tones (1.1 to 2.3 kHz above the dial) stay in the same segment.
        assertEquals("mixte", Qo100.segment(SstvQo100.CADRAN_DEFAUT_HZ + 2_300)!!.cle)
        assertEquals(SstvQo100.SEGMENT, s)
        assertTrue(SstvQo100.LARGEUR_HZ <= s.largeurMaxHz)
    }

    @Test fun `the dial - already on a picture, else kept, else the default`() {
        val d = SstvQo100.CADRAN_DEFAUT_HZ
        assertEquals(d, SstvQo100.cadran(Qo100.BALISE_MEDIANE_HZ, "SSB", 0L))
        assertEquals(10_489_612_340L, SstvQo100.cadran(10_489_612_340L, "SSTV", 0L))
        assertEquals(10_489_880_000L, SstvQo100.cadran(Qo100.BALISE_MEDIANE_HZ, "SSB", 10_489_880_000L))
        assertEquals(10_489_612_340L, SstvQo100.cadran(10_489_612_340L, "sstv", 10_489_880_000L))
        // Kept outside the transponder (the wide one, a typo): ignored.
        assertEquals(d, SstvQo100.cadran(Qo100.BALISE_MEDIANE_HZ, "SSB", 10_495_000_000L))
        assertEquals(d, SstvQo100.cadran(10_495_000_000L, "SSTV", 0L))
    }

    @Test fun `the width is never narrower than a picture`() {
        assertEquals(2_700, SstvQo100.largeur(0))
        assertEquals(2_700, SstvQo100.largeur(500))
        assertEquals(3_000, SstvQo100.largeur(3_000))
    }

    @Test fun `the receiver's tuning goes through the LNB with the calibration`() {
        val d = SstvQo100.CADRAN_DEFAUT_HZ
        // A 9 750 MHz LNB: 10 489.900 − 9 750 = 739.900 MHz.
        assertEquals(739_900_000L, SstvQo100.accordRecepteur(d, 0L, 9_750_000_000L, false))
        // The LNB 1 250 Hz low: everything arrives 1 250 Hz higher.
        assertEquals(739_901_250L, SstvQo100.accordRecepteur(d, 1_250L, 9_750_000_000L, false))
        assertEquals(739_899_000L, SstvQo100.accordRecepteur(d, -1_000L, 9_750_000_000L, false))
        // High-side oscillator: the spectrum turned over, the drift too.
        assertEquals(110_100_000L, SstvQo100.accordRecepteur(d, 0L, 10_600_000_000L, true))
        assertEquals(110_099_000L, SstvQo100.accordRecepteur(d, 1_000L, 10_600_000_000L, true))
        // No converter: the sky itself.
        assertEquals(d + 300, SstvQo100.accordRecepteur(d, 300L, 0L, false))
    }

    @Test fun `the chain is ready or says what is missing`() {
        val cle = 24_000_000L..1_766_000_000L
        assertEquals(SstvQo100.Reglage.PRET, SstvQo100.reglage(true, 9_750_000_000L, 739_900_000L, cle))
        assertEquals(SstvQo100.Reglage.SANS_RECEPTEUR, SstvQo100.reglage(false, 9_750_000_000L, 739_900_000L, cle))
        assertEquals(SstvQo100.Reglage.SANS_CONVERSION, SstvQo100.reglage(true, 0L, 10_489_900_000L, cle))
        // A 25 MHz reference LNB typed as 9 000: the IF lands outside the dongle.
        assertEquals(SstvQo100.Reglage.HORS_GAMME, SstvQo100.reglage(true, 8_000_000_000L, 2_489_900_000L, cle))
        assertEquals("", SstvQo100.conseil(SstvQo100.Reglage.PRET, 0L))
        for (r in SstvQo100.Reglage.entries.filter { it != SstvQo100.Reglage.PRET }) assertFalse(r.name, SstvQo100.conseil(r, 2_489_900_000L).isBlank())
        assertTrue(SstvQo100.conseil(SstvQo100.Reglage.HORS_GAMME, 2_489_900_000L).contains("2489,900"))
    }

    @Test fun `the chain in one line`() {
        val l = SstvQo100.ligne("clé RTL-SDR · R820T", 9_750_000_000L, false, 739_901_250L, 1_250L, true)
        assertEquals("clé RTL-SDR · R820T — OL du LNB 9750,000 MHz — accordé sur 739,901 MHz — calage +1250 Hz (automatique)", l)
        assertTrue(SstvQo100.ligne("", 0L, false, 10_489_900_000L, 0L, null).startsWith("récepteur — sans convertisseur — "))
        assertTrue(SstvQo100.ligne("x", 10_600_000_000L, true, 1L, -40L, false).contains("(inversé)"))
        assertTrue(SstvQo100.ligne("x", 10_600_000_000L, true, 1L, -40L, false).endsWith("calage -40 Hz (à la main)"))
    }

    private fun part(reglage: String, sdrJoue: Boolean = true, poste: Boolean = false, qo: Boolean = true, leve: Boolean = false,
                     geste: Boolean = false, parallele: Boolean = true, demande: Boolean = false, carteCle: Boolean = false,
                     /** The card is the receiver itself (not the rig on QO-100). */ laCle: Boolean = false) =
        SstvQo100.partage(reglage, sdrJoue, poste, qo, leve, geste, parallele, demande, carteCle || laCle, laCle)

    @Test fun `without the second decoder the sharing is the old choice`() {
        for (r in listOf("auto", "carte", "sdr")) for (q in listOf(true, false)) for (g in listOf(true, false)) for (l in listOf(true, false)) {
            val p = part(r, qo = q, geste = g, leve = l, parallele = false)
            assertEquals(src(r, qo = q, geste = g, leve = l), p.principal)
            assertFalse(p.second)
        }
    }

    @Test fun `with the second decoder QO-100 is its own and the main one stays free for the passes`() {
        // « Auto », the receiver on QO-100: the second hears it, the main one stays on the card (up or not).
        assertEquals(SstvQo100.Partage("carte", true), part("auto"))
        assertEquals(SstvQo100.Partage("carte", true), part("auto", poste = true, leve = true))
        // The gesture asked, the main decoder on the card by hand (a pass through the rig): both at once.
        assertEquals(SstvQo100.Partage("carte", true), part("carte", geste = true))
        assertEquals(SstvQo100.Partage("carte", true), part("carte", demande = true))
        // On the card by hand, QO-100 not asked: nothing for the second.
        assertEquals(SstvQo100.Partage("carte", false), part("carte"))
        // The receiver chosen by hand: the main decoder hears QO-100 itself, the second waits (never twice).
        assertEquals(SstvQo100.Partage("sdr", false), part("sdr", demande = true))
        // The rig on QO-100, its card carrying it: the main decoder hears it there, the second waits.
        assertEquals(SstvQo100.Partage("carte", false), part("auto", carteCle = true))
        // The receiver feeding the card (D5, 27/12/2026: the second silent 54 min): in « Auto » QO-100 is the second's,
        // the main decoder hears nothing more of it — never twice; on the card by hand, the main one keeps it.
        assertEquals(SstvQo100.Partage(SstvQo100.AUCUN, true), part("auto", laCle = true))
        assertEquals(SstvQo100.Partage("carte", false), part("carte", laCle = true))
        // Off QO-100, the card that is the receiver is the main decoder's again (« Auto » as before).
        assertEquals(SstvQo100.Partage("sdr", false), part("auto", qo = false, laCle = true))
        // The receiver off QO-100 (on a LEO), or silent: the second hears nothing; « Auto » as before.
        assertEquals(SstvQo100.Partage("sdr", false), part("auto", qo = false, demande = true))
        assertEquals(SstvQo100.Partage("carte", false), part("auto", qo = false, poste = true))
        assertEquals(SstvQo100.Partage("carte", false), part("auto", sdrJoue = false, demande = true))
    }
}

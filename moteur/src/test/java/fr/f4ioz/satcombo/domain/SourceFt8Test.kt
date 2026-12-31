/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.domain

import fr.f4ioz.satcombo.domain.SourceFt8.Etat
import fr.f4ioz.satcombo.domain.SourceFt8.Voie
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** FT8/FT4's own source: Auto as before, the receiver, the rig's card; never a silent switch when the one chosen does not play. */
class SourceFt8Test {

    private val CODEC = "CODEC [plughw:2,0]"
    /** The case of 27/12: the Pluto on QO-100 holds the decoders' input, the IC-9700's USB card is known. */
    private val qo100 = Etat(entreeActive = true, entreeEstSdr = true, sdrJoue = true, cartePoste = CODEC)

    @Test fun autoSuitLEntreeCommuneCommeAvant() {
        assertEquals(SourceFt8.Decision(Voie.COMMUNE, SourceFt8.SDR), SourceFt8.decide("auto", qo100))
        assertEquals(SourceFt8.Decision(Voie.COMMUNE, SourceFt8.POSTE), SourceFt8.decide("auto", Etat(entreeActive = true, entreeCarte = CODEC)))
        // Stopped: nothing, and nothing said here (the reception's diagnosis says it, as before).
        assertEquals(SourceFt8.Decision(Voie.AUCUNE, ""), SourceFt8.decide("auto", Etat()))
        assertEquals("auto", SourceFt8.lit("n'importe quoi")); assertEquals("auto", SourceFt8.lit(null)); assertEquals("poste", SourceFt8.lit(" POSTE "))
    }

    @Test fun sonDuPosteSOuvrePourLeFt8SeulQuandLEntreeEstSurLeSdr() {
        assertEquals(SourceFt8.Decision(Voie.POSTE_PROPRE, SourceFt8.POSTE), SourceFt8.decide("poste", qo100))
        // The common input already on the rig's card: it is taken as it is, nothing opened twice.
        assertEquals(SourceFt8.Decision(Voie.COMMUNE, SourceFt8.POSTE), SourceFt8.decide("poste", Etat(entreeActive = true, entreeCarte = CODEC, cartePoste = CODEC)))
        // Another card as the common input, or none: the rig's own opened for FT8.
        assertEquals(Voie.POSTE_PROPRE, SourceFt8.decide("poste", Etat(entreeActive = true, entreeCarte = "Micro", cartePoste = CODEC)).voie)
        assertEquals(Voie.POSTE_PROPRE, SourceFt8.decide("poste", Etat(cartePoste = CODEC)).voie)
    }

    @Test fun sdrPrendLeRecepteurQuelleQueSoitLEntree() {
        assertEquals(SourceFt8.Decision(Voie.SDR, SourceFt8.SDR), SourceFt8.decide("sdr", Etat(entreeActive = true, entreeCarte = CODEC, sdrJoue = true, cartePoste = CODEC)))
    }

    @Test fun uneSourceQuiNeJouePasEstDiteAvecSonGeste() {
        val sdr = SourceFt8.decide("sdr", Etat(entreeActive = true, entreeCarte = CODEC, cartePoste = CODEC))
        assertEquals(Voie.AUCUNE, sdr.voie); assertEquals("", sdr.cle); assertEquals(SourceFt8.GESTE_SDR, sdr.geste)
        assertTrue(sdr.message, sdr.message.contains("ne joue pas"))
        val inconnue = SourceFt8.decide("poste", qo100.copy(cartePoste = null))
        assertEquals(Voie.AUCUNE, inconnue.voie); assertEquals(SourceFt8.GESTE_SON_POSTE, inconnue.geste)
        assertTrue(inconnue.message, inconnue.message.contains("Réglages › Son du poste"))
        val refus = SourceFt8.decide("poste", qo100.copy(erreurPoste = "carte son introuvable : CODEC"))
        assertEquals(Voie.AUCUNE, refus.voie); assertTrue(refus.message, refus.message.contains("introuvable") && refus.message.contains("Son du poste"))
        val reseau = SourceFt8.decide("poste", qo100.copy(posteVirtuel = true))
        assertEquals(Voie.AUCUNE, reseau.voie); assertTrue(reseau.message.contains("réseau"))
        val libre = SourceFt8.decide("poste", qo100.copy(carteLiberee = true))
        assertEquals(Voie.AUCUNE, libre.voie); assertTrue(libre.message.contains("Connecter"))
        // Never the other source in its place.
        for (d in listOf(sdr, inconnue, refus, reseau, libre)) assertEquals(Voie.AUCUNE, d.voie)
    }

    @Test fun lesReglagesDeChaqueChaineOntLeurCle() {
        assertEquals("", SourceFt8.suffixe(SourceFt8.POSTE)); assertEquals("", SourceFt8.suffixe(""))
        assertEquals("_sdr", SourceFt8.suffixe(SourceFt8.SDR))
    }
}

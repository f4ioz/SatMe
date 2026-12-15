/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.domain

import fr.f4ioz.satcombo.domain.FichePret.Etat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FichePretTest {

    private fun etats(s: FichePret.Station) = FichePret.lignes(s).associate { it.cle to it.etat }

    @Test fun `tout est pret`() {
        val l = FichePret.lignes(FichePret.Station(posteConnecte = true, posteNom = "IC-9700", rotorConnecte = true, rotorSuit = true,
            sonActif = true, source = "IC-9700 USB", sourceVoulue = "IC-9700 USB", decodeursVoulus = listOf("SSTV"),
            decodeursActifs = setOf("SSTV", "APRS"), enregistrementArme = true))
        assertEquals(listOf("poste", "rotor", "source", "decodeurs", "enregistrement"), l.map { it.cle })
        assertTrue(l.all { it.etat == Etat.PRET })
        assertEquals("Prêt", FichePret.resume(l))
        assertTrue(FichePret.manques(l).isEmpty())
    }

    @Test fun `rien de branche, tout manque sauf ce qui n'est pas demande`() {
        val l = FichePret.lignes(FichePret.Station(posteConnecte = false))
        val e = l.associate { it.cle to it.etat }
        assertEquals(Etat.MANQUE, e["poste"])
        // No mast in service and no decoder asked: neither ready nor missing.
        assertEquals(Etat.SANS, e["rotor"])
        assertEquals(Etat.SANS, e["decodeurs"])
        assertEquals(Etat.MANQUE, e["source"])
        assertEquals(Etat.MANQUE, e["enregistrement"])
        assertEquals("Il manque : poste, source, enregistrement", FichePret.resume(l))
    }

    @Test fun `le rotor connecte qui ne suit pas, ou voulu mais absent, manque`() {
        assertEquals(Etat.MANQUE, etats(FichePret.Station(true, rotorConnecte = true, rotorSuit = false))["rotor"])
        assertEquals(Etat.MANQUE, etats(FichePret.Station(true, rotorConnecte = false, rotorSuit = true))["rotor"])
    }

    @Test fun `une autre source que celle du satellite manque, et le dit`() {
        val l = FichePret.lignes(FichePret.Station(true, sonActif = true, source = "Micro", sourceVoulue = "récepteur SDR"))
        val s = l.first { it.cle == "source" }
        assertEquals(Etat.MANQUE, s.etat)
        assertTrue(s.texte, s.texte.contains("Micro") && s.texte.contains("récepteur SDR"))
        // Nothing asked: whatever feeds will do.
        assertEquals(Etat.PRET, etats(FichePret.Station(true, sonActif = true, source = "Micro"))["source"])
    }

    @Test fun `les decodeurs a lancer sont nommes`() {
        val d = FichePret.lignes(FichePret.Station(true, decodeursVoulus = listOf("SSTV", "APRS", "CW"), decodeursActifs = setOf("APRS")))
            .first { it.cle == "decodeurs" }
        assertEquals(Etat.MANQUE, d.etat)
        assertEquals("à lancer : SSTV et CW", d.texte)
    }

    @Test fun `enregistrement en cours, prevu ou automatique`() {
        assertEquals("en cours", FichePret.lignes(FichePret.Station(true, enregistre = true)).last().texte)
        assertEquals(Etat.PRET, etats(FichePret.Station(true, sonActif = true, enregistrementAuto = true))["enregistrement"])
        // The automatic recording needs a sound to record.
        assertEquals(Etat.MANQUE, etats(FichePret.Station(true, sonActif = false, enregistrementAuto = true))["enregistrement"])
    }
}

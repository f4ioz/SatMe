/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo

import fr.f4ioz.satcombo.domain.Ft8Decodeur
import fr.f4ioz.satcombo.domain.Ft8Signal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The options a terrestrial station turns on: edges, callsigns heard, summed periods, the VHF profile. */
class Ft8TerrestreTest {

    private val p = Ft8Decodeur.Profondeur.NORMALE

    private fun em(appele: String, appelant: String, bout: String, f: Double, snr: Double, dt: Double = 0.0): Ft8BancMoteur.Emission {
        val m = Ft8Banc.message(appele, appelant, bout)
        return Ft8BancMoteur.Emission(m, Ft8Banc.texte(m), f, snr, dt)
    }

    private fun audio(graine: Long, vararg e: Ft8BancMoteur.Emission, porteuses: List<Double> = emptyList()) =
        Ft8BancMoteur.audio(Ft8BancMoteur.Tranche(e.toList(), graine, porteuses), Ft8Signal.FT8)

    @Test fun le_codeur_rapide_donne_les_vrais_mots() {
        for (ft4 in listOf(false, true)) assertTrue(Ft8Decodeur.Codeur(ft4).juste(java.util.Random(3)))
    }

    @Test fun les_bords_de_la_periode_seulement_sur_demande() {
        assertEquals(7, Ft8Signal.bordMaxSymboles(Ft8Signal.FT8))
        assertEquals(5, Ft8Signal.bordMaxSymboles(Ft8Signal.FT4))
        val a = audio(1, em("CQ", "OK1DEF", "JO22", 900.0, -8.0, dt = 2.4), em("CQ", "G0ABC", "IO91", 1500.0, -8.0, dt = -1.2))
        val sans = Ft8Decodeur.decode(a, 12_800.0, profondeur = p).map { it.message.brut }
        val avec = Ft8Decodeur.decode(a, 12_800.0, profondeur = p, bords = true)
        assertTrue(sans.toString(), sans.isEmpty())
        assertEquals(setOf("CQ OK1DEF JO22", "CQ G0ABC IO91"), avec.map { it.message.brut }.toSet())
        assertTrue(avec.first { it.message.appelant == "G0ABC" }.instantS < 0.0)
    }

    @Test fun un_indicatif_entendu_fait_lire_une_station_faible_marquee_ap() {
        // Eight stations at −24.5 to −22 dB, their callsigns among 120 others heard earlier.
        val cas = Ft8BancMoteur.cas().first { it.nom == "ap_passif_1" }
        val t = cas.tranches.single()
        val a = Ft8BancMoteur.audio(t, cas.mode)
        assertTrue(Ft8Decodeur.decode(a, 12_800.0, profondeur = p).isEmpty())
        val r = Ft8Decodeur.decode(a, 12_800.0, profondeur = p, connus = Ft8Decodeur.Connus(cas.entendus, cas.moi, cas.carres))
        assertTrue(r.toString(), r.size >= 3 && r.all { it.ap && it.message.brut in t.attendus })
        // Never heard: not guessed.
        val autres = Ft8Decodeur.Connus(Ft8BancMoteur.liste(150, 5), "F4IOZ")
        assertTrue(Ft8Decodeur.decode(a, 12_800.0, profondeur = p, connus = autres).isEmpty())
    }

    @Test fun le_bruit_et_les_porteuses_ne_font_rien_dire_aux_indicatifs_entendus() {
        val connus = Ft8Decodeur.Connus(Ft8BancMoteur.liste(250, 9), "F4IOZ")
        for (g in 1..8) {
            val a = audio(900L + g, porteuses = if (g % 2 == 0) listOf(700.0 + 37 * g, 1503.1, 2250.0) else emptyList())
            for (pr in Ft8Decodeur.Profondeur.values()) {
                val r = Ft8Decodeur.decode(a, 12_800.0, profondeur = pr, bords = true, connus = connus, bande = Ft8Decodeur.Bande.VHF)
                assertTrue("graine $g, $pr : ${r.map { it.message.brut }}", r.isEmpty())
            }
        }
    }

    @Test fun un_cq_repete_trop_faible_se_lit_par_la_somme_des_periodes() {
        var seul = 0; var somme = 0
        for (cas in Ft8BancMoteur.cas().filter { it.famille == "repetes" }) {
            val mem = Ft8Decodeur.Memoire()
            for (t in cas.tranches) {
                val a = Ft8BancMoteur.audio(t, cas.mode)
                seul += Ft8Decodeur.decode(a, 12_800.0, profondeur = p).size
                val r = Ft8Decodeur.decode(a, 12_800.0, profondeur = p, memoire = mem)
                assertTrue(r.toString(), r.all { it.message.brut in t.attendus })
                somme += r.size
                assertTrue(r.none { it.periodes == 1 && it.message.brut !in t.attendus })
            }
            // Forgotten: nothing left to sum with.
            mem.oublie()
            assertTrue(Ft8Decodeur.decode(Ft8BancMoteur.audio(cas.tranches[0], cas.mode), 12_800.0, profondeur = p, memoire = mem).isEmpty())
        }
        assertEquals(0, seul)
        assertTrue("$somme", somme >= 12)
    }
}

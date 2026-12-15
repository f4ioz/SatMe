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
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The engine bench ([Ft8BancMoteur]) run on every budget: the table printed, false decodes held to zero, the
 * floors held. Raise the floors when the decoder improves, never lower them to pass.
 */
class Ft8BancMoteurTest {

    private fun lecteur(p: Ft8Decodeur.Profondeur) = Ft8BancMoteur.Lecteur { cas, _, audio ->
        Ft8Decodeur.decode(audio, cas.mode.cadenceHz, cas.mode, profondeur = p)
    }

    /**
     * As TellusMe decodes: edges read, the callsigns heard as a priori, one memory per sequence, the band's
     * profile ([bande] for every case, or by default VHF for the 2 m family only, as the station's band would choose).
     */
    private fun lecteurTerrestre(p: Ft8Decodeur.Profondeur, bande: Ft8Decodeur.Bande? = null): Ft8BancMoteur.Lecteur {
        val memoires = HashMap<String, Ft8Decodeur.Memoire>()
        return Ft8BancMoteur.Lecteur { cas, _, audio ->
            Ft8Decodeur.decode(audio, cas.mode.cadenceHz, cas.mode, profondeur = p, bords = true,
                connus = Ft8Decodeur.Connus(cas.entendus, cas.moi, cas.carres), memoire = memoires.getOrPut(cas.nom) { Ft8Decodeur.Memoire() },
                bande = bande ?: if (cas.famille == "2m") Ft8Decodeur.Bande.VHF else Ft8Decodeur.Bande.HF)
        }
    }

    /** Least decodes per family, TellusMe's way at NORMALE (the PC's budget): raise them, never lower them. */
    private val PLANCHERS = mapOf("seuil" to 15, "bords" to 40, "qsb" to 12, "2m" to 29, "ap_passif" to 8, "repetes" to 15, "ft4" to 10)

    @Test
    fun le_banc_du_moteur() {
        val tous = Ft8BancMoteur.cas()
        // One unmeasured run first: the JIT would otherwise be charged to the first case.
        Ft8BancMoteur.mesure(tous.first(), lecteur(Ft8Decodeur.Profondeur.NORMALE))
        val texte = StringBuilder()
        val resultats = LinkedHashMap<String, List<Ft8BancMoteur.Mesure>>()
        for (p in Ft8Decodeur.Profondeur.values()) {
            for ((nom, l) in listOf("$p, sans options (comme SatMe)" to lecteur(p), "$p, terrestre" to lecteurTerrestre(p))) {
                val m = tous.map { Ft8BancMoteur.mesure(it, l) }
                texte.append(Ft8BancMoteur.tableau("Banc moteur, $nom", m)); resultats[nom] = m
            }
        }
        // The 2 m profile on everything: what it costs on HF signals, and whether it invents.
        val vhf = tous.map { Ft8BancMoteur.mesure(it, lecteurTerrestre(Ft8Decodeur.Profondeur.NORMALE, Ft8Decodeur.Bande.VHF)) }
        texte.append(Ft8BancMoteur.tableau("Banc moteur, NORMALE, terrestre, profil 2 m partout", vhf)); resultats["VHF partout"] = vhf
        // And the other way: the 2 m cases read with the HF profile (what the VHF profile itself brings).
        val hf2m = tous.filter { it.famille == "2m" }.map { Ft8BancMoteur.mesure(it, lecteurTerrestre(Ft8Decodeur.Profondeur.NORMALE, Ft8Decodeur.Bande.HF)) }
        texte.append(Ft8BancMoteur.tableau("Banc moteur, NORMALE, terrestre, cas 2 m lus avec le profil HF", hf2m)); resultats["2 m en HF"] = hf2m
        texte.append(anticipe(tous))
        println(texte)
        for ((nom, m) in resultats) assertTrue("$nom : faux " + m.filter { it.faux.isNotEmpty() }.map { it.cas.nom + "=" + it.faux },
            m.all { it.faux.isEmpty() })
        val normale = resultats.getValue("NORMALE, terrestre").groupBy { it.cas.famille }
        for ((famille, plancher) in PLANCHERS) {
            val n = normale.getValue(famille).sumOf { it.trouves }
            assertTrue("$famille : $n décodés, il en faut au moins $plancher", n >= plancher)
        }
    }

    /**
     * Early decoding: the period's audio cut at 12.4 s (FT8) or 6.0 s (FT4), as a decoder started before the period ends
     * would have it, edges on. What it reads then is shown about 2.6 s (1.5 s) sooner.
     */
    private fun anticipe(tous: List<Ft8BancMoteur.Cas>): String {
        var tot = 0; var plein = 0; var faux = 0
        for (c in tous.filter { it.famille in setOf("seuil", "qsb", "2m", "ft4", "bords") }) for (t in c.tranches) {
            val audio = Ft8BancMoteur.audio(t, c.mode)
            val coupe = audio.copyOf(((if (c.mode.tons == 4) 6.0 else 12.4) * c.mode.cadenceHz).toInt())
            val p = Ft8Decodeur.Profondeur.NORMALE
            val tot1 = Ft8Decodeur.decode(coupe, c.mode.cadenceHz, c.mode, profondeur = p, bords = true).map { it.message.brut }
            val plein1 = Ft8Decodeur.decode(audio, c.mode.cadenceHz, c.mode, profondeur = p, bords = true).map { it.message.brut }
            tot += tot1.count { it in t.attendus }; plein += plein1.count { it in t.attendus }; faux += tot1.count { it !in t.attendus }
        }
        assertTrue("faux en décodage anticipé : $faux", faux == 0)
        return "\nDécodage anticipé (NORMALE, bords) : $tot décodés à 12,4 s (FT4 6,0 s) sur $plein à la fin de la période, faux $faux\n"
    }
}

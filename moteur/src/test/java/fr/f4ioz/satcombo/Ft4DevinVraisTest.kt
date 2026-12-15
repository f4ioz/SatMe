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

/**
 * The guess (a priori) still reads a weak partner where it is expected, and only there: a partner's FT4 report from −14 to −24 dB,
 * many noises, read with the guess at its frequency; the same guessed elsewhere in the band is refused.
 */
class Ft4DevinVraisTest {
    private val mode = Ft8Signal.FT4

    private fun lecture(snr: Double, graine: Long, frequenceDevin: Double?): List<Ft8Decodeur.Decode> {
        val message = Ft8Banc.message("F4IOZ", "EA4AB", "-12")
        val st = Ft8Banc.Station(message, Ft8Banc.texte(message), 1300.0, snr, 0.1)
        val s = Ft8Banc.Scenario("devin", listOf(st), graine = graine, mode = mode)
        val ap = Ft8Decodeur.Apriori("F4IOZ", "EA4AB", rapportsEchanges = true, carrePartenaire = "IN80", frequenceHz = frequenceDevin)
        return Ft8Decodeur.decode(Ft8Banc.audio(s), mode.cadenceHz, mode, profondeur = Ft8Decodeur.Profondeur.PROFONDE, apriori = ap)
    }

    @Test fun un_partenaire_faible_est_lu_par_le_devin_a_sa_frequence() {
        val sondes = ArrayList<Ft8Decodeur.SondeAp>()
        Ft8Decodeur.sondeAp = { synchronized(sondes) { sondes += it } }
        val texte = StringBuilder("\nDevin sur un vrai partenaire (FT4, -12 à 1300 Hz) :\n")
        var apTotal = 0; var faux = 0
        try {
            for (snr in listOf(-14.0, -16.0, -18.0, -19.0, -20.0, -21.0, -22.0, -23.0, -24.0)) {
                var code = 0; var ap = 0
                val bits = ArrayList<Double>(); val accords = ArrayList<Double>()
                for (g in 1L..12L) {
                    synchronized(sondes) { sondes.clear() }
                    val r = lecture(snr, 1000L + g, 1310.0)
                    for (d in r) {
                        if (d.message.brut != "F4IOZ EA4AB -12") { faux++; texte.append("   autre : " + d.message.brut + " ap=" + d.ap + "\n"); continue }
                        if (d.ap) { ap++; synchronized(sondes) { sondes.lastOrNull() }?.let { bits += it.durs; accords += it.accord } } else code++
                    }
                }
                apTotal += ap
                texte.append("%5.1f dB : code seul %2d/12, devin %2d/12, bits %s, accord %s\n".format(snr, code, ap,
                    bits.sorted().joinToString(" ") { "%.2f".format(it) }, accords.sorted().joinToString(" ") { "%.2f".format(it) }))
            }
        } finally { Ft8Decodeur.sondeAp = null }
        println(texte)
        assertEquals("aucun autre message", 0, faux)
        assertTrue("le devin lit encore des partenaires que le code seul ne lit pas", apTotal >= 10)
    }

    @Test fun le_meme_partenaire_devine_ailleurs_dans_la_bande_est_refuse() {
        // Heard last at 600 Hz: a copy at 1300 Hz is not its, whatever it agrees with.
        var ap = 0
        for (g in 1L..12L) ap += lecture(-21.0, 1000L + g, 600.0).count { it.ap }
        assertEquals(0, ap)
    }
}

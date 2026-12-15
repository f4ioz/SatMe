/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.aprs

import fr.f4ioz.satcombo.cat.Ft817Cat
import fr.f4ioz.satcombo.cat.Ft817Sim
import fr.f4ioz.satcombo.station.ArmementSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

/** The APRS guard of Android: armed first, nothing keyed otherwise, every attempt journaled. */
class GardeAprsTest {

    private var indicatif = "F4IOZ"
    private var t = 1_000L
    private val garde = GardeAprs(ArmementSession({ indicatif }, { t }))
    private var appels = 0
    private val ok: suspend () -> GardeAprs.Resultat = { appels++; GardeAprs.Resultat(true, "envoyé") }

    @Test fun desarme_au_depart_et_mauvais_mot_refuse() {
        assertFalse(garde.armee)
        assertNotNull(garde.arme("arme"))
        assertNotNull(garde.arme(""))
        assertFalse(garde.armee)
    }

    @Test fun le_bon_mot_arme_et_l_indicatif_change_desarme() = runBlocking {
        assertNull(garde.arme(" armer "))
        assertTrue(garde.armee)
        indicatif = "F4XYZ"
        val r = garde.emet("AUDIO", "", "A>B:x", ok)
        assertFalse(r.envoye); assertEquals(0, appels); assertFalse(garde.armee)
        assertTrue(garde.armement.journal().last().resultat.startsWith("refusé"))
    }

    @Test fun stop_desarme_et_coupe() {
        garde.arme("ARMER")
        var coupe = 0
        garde.surStop = { coupe++ }
        garde.stop()
        assertFalse(garde.armee); assertEquals(1, coupe)
        assertTrue(garde.armement.journal().any { it.quoi == "STOP" })
    }

    @Test fun les_trois_voies_refusent_desarmees_et_le_journal_les_garde() = runBlocking {
        for ((voie, origine) in listOf("AUDIO" to "", "KISS" to "", "AUDIO" to "balise")) {
            val r = garde.emet(voie, origine, "F4IOZ>APZSME:>x", ok)
            assertFalse(r.envoye)
        }
        assertEquals("the way's own code never runs while disarmed", 0, appels)
        val j = garde.armement.journal()
        assertEquals(3, j.size)
        assertTrue(j.all { it.resultat.startsWith("refusé") })
        assertTrue(j[2].quoi.startsWith("AUDIO (balise)"))
    }

    @Test fun armee_la_voie_passe_une_fois_par_appel() = runBlocking {
        garde.arme("ARMER")
        assertTrue(garde.emet("KISS", "", "T", ok).envoye)
        assertTrue(garde.emet("KISS", "", "T", ok).envoye)
        assertEquals(2, appels)
        assertTrue(garde.armee)
        assertEquals(3, garde.armement.journal().size)   // arming + two sends
    }

    @Test fun un_stop_pendant_l_envoi_est_journalise() = runBlocking {
        garde.arme("ARMER")
        val job = async { garde.emet("AUDIO", "", "T") { delay(60_000); GardeAprs.Resultat(true, "") } }
        delay(50); job.cancel()
        assertTrue(runCatching { job.await() }.exceptionOrNull() is CancellationException)
        assertTrue(garde.armement.journal().last().resultat.contains("interrompu"))
    }

    // ---- FT-817: audio + PTT by CAT, checked against the simulated rig

    private fun ft817(sim: Ft817Sim) = Ft817Cat().also { it.pacingMs = 0L; it.attach(sim) }

    @Test fun ft817_ptt_par_cat_puis_relache() = runBlocking {
        val sim = Ft817Sim()
        val poste = PosteAprsFt817(ft817(sim))
        assertTrue(poste.emission(true)); assertTrue(sim.transmitting)
        assertEquals(true, poste.enEmission())
        assertTrue(poste.emission(false)); assertFalse(sim.transmitting)
        assertTrue(sim.received.any { it.contentEquals(byteArrayOf(0, 0, 0, 0, 0x08)) })
        assertTrue(sim.received.any { it.contentEquals(byteArrayOf(0, 0, 0, 0, 0x88.toByte())) })
    }

    @Test fun ft817_fm_sur_145825_passe_les_controles_et_emet() = runBlocking {
        val sim = Ft817Sim()
        val c = ft817(sim)
        c.setFrequency(145_825_000L); c.setMode("FM")
        val poste = PosteAprsFt817(c)
        assertEquals(0x05, poste.mode()); assertEquals(false, poste.modeSatellite())
        assertNull(AprsEmission.refus("F4IOZ", 100_000, 0, poste.frequence(), poste.mode(), poste.modeSatellite(), poste.enEmission()))
        var enTx = false
        assertNull(AprsEmission.emet(poste, 100) { enTx = sim.transmitting; true })
        assertTrue("PTT held while the audio plays", enTx)
        assertFalse("released after", sim.transmitting)
    }

    @Test fun ft817_pas_en_fm_est_refuse() = runBlocking {
        val sim = Ft817Sim()
        val c = ft817(sim)
        c.setFrequency(145_825_000L); c.setMode("USB")
        val poste = PosteAprsFt817(c)
        assertEquals("mode", AprsEmission.refus("F4IOZ", 100_000, 0, poste.frequence(), poste.mode(), poste.modeSatellite(), poste.enEmission()))
    }
}

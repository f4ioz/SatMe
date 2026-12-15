/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.cat.Ic9700Sim
import fr.f4ioz.satcombo.data.Observer
import fr.f4ioz.satcombo.domain.PassPredictor
import fr.f4ioz.satcombo.plateforme.StockageMemoire
import fr.f4ioz.satcombo.station.ModePosteFt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The report: an IC-9700 left in CW did not go back by itself when the operator went to FT4. Three ways the rig gets there,
 * each played on the simulated IC-9700 with the PC station driving an inverting linear transponder (LSB up, USB down):
 * (a) « Passer la montée en CW » held by the CW tab, (b) a CW text keyed by the rig after it, (c) CW put by hand on the front
 * panel. Before the operator's start of FT4 the uplink stays in CW (FT4 would be keyed in CW); the start puts both legs back.
 */
class Ft4ModePostePcTest {
    private val dossier = File(System.getProperty("java.io.tmpdir"), "satme-ft4mode-" + System.nanoTime()).apply {
        File(this, "emetteurs").mkdirs()
        File(this, "amsat-tle.txt").writeText("""ISS
1 25544U 98067A   26284.17638745  .00009430  00000-0  18014-3 0  9996
2 25544  51.6312  86.0933 0006713 248.1316 111.8959 15.48821882589734
""")
        File(this, "emetteurs/25544.json").writeText("""[
          {"description":"Linear transponder (essai)","mode":"USB","uplink_low":145900000,"uplink_high":145960000,"downlink_low":435600000,"downlink_high":435660000,"alive":true,"invert":true,"type":"Transponder"}]""")
    }
    private val portee = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @After fun fin() { portee.cancel(); dossier.deleteRecursively() }

    private fun attends(ms: Long = 10_000, quoi: () -> Boolean) {
        val fin = System.currentTimeMillis() + ms
        while (!quoi()) { check(System.currentTimeMillis() < fin) { "trop long" }; Thread.sleep(50) }
    }

    /** The station driving the satellite in the middle of a pass, on the simulated IC-9700, armed (LSB up, USB down). */
    private fun station(): Pair<StationPc, Ic9700Sim> {
        val iss = Catalogue.lisTle(File(dossier, "amsat-tle.txt").readText()).first()
        val passage = PassPredictor().upcomingPasses(iss, Observer(48.77, 2.46), iss.epochMs!!, 48, 10.0).first()
        val heure = (passage.aosEpochMs + passage.losEpochMs) / 2
        val st = StationPc(StockageMemoire(), Catalogue(dossier, enLigne = false), PortsSeriePc(), portee, horloge = { heure })
        st.settings.manualLocator = "JN18FS"
        st.demarre()
        assertTrue(st.suis(25544))
        attends { st.etat.value.position != null && st.etat.value.emetteurs.isNotEmpty() }
        st.connecteCat("SIM", 0, 0)
        attends { st.pilotageDoppler() && st.posteSimule?.satMode == true }
        val sim = st.posteSimule!!
        attends { sim.subMode == 0x00 && sim.mainMode == 0x01 }
        return st to sim
    }

    /**
     * The report as told: CW worked before (the CW tab held the uplink in CW), then another satellite chosen, then back to the
     * linear one for FT4. The hold was kept per satellite for the whole session, so coming back re-armed the uplink in CW.
     */
    @Test fun d_la_montee_tenue_en_cw_ne_survit_pas_au_changement_de_satellite() = runBlocking {
        val (st, sim) = station()
        val p = CwEmissionPc.PosteStation(st)
        assertNull(p.monteeCw(true)); assertEquals(0x03, sim.subMode); assertTrue(st.monteeCwTenue())
        // Another satellite (here: none), then this one again, as for its next pass.
        st.neSuisRien()
        assertFalse("the hold ends with the satellite", st.monteeCwTenue())
        assertTrue(st.suis(25544))
        attends { st.etat.value.emetteurs.isNotEmpty() && st.pilotageDoppler() }
        assertFalse(st.monteeCwTenue())
        // Armed again in the transponder's modes: LSB up, USB down. FT4 started then: nothing more to do.
        attends { sim.subMode == 0x00 && sim.mainMode == 0x01 }
        Thread.sleep(1_000); assertEquals(0x00, sim.subMode)
        assertEquals(ModePosteFt.Action.RIEN, st.ftChoix())
        assertTrue(sim.commandesPtt.isEmpty())
    }

    /**
     * A rig that brings back a band's last mode when a frequency moves a receiver to another band: the arming writes the modes
     * first, the uplink's frequency then lands on a band last used in CW. The uplink is read once after the arming and put back.
     */
    @Test fun e_le_mode_cw_rappele_par_la_bande_est_corrige_apres_l_armement() = runBlocking {
        File(dossier, "emetteurs/25544.json").writeText("""[
          {"description":"Linear transponder (essai)","mode":"USB","uplink_low":145900000,"uplink_high":145960000,"downlink_low":435600000,"downlink_high":435660000,"alive":true,"invert":true,"type":"Transponder"},
          {"description":"Linear L/U (essai)","mode":"USB","uplink_low":1268100000,"uplink_high":1268160000,"downlink_low":435700000,"downlink_high":435760000,"alive":true,"invert":true,"type":"Transponder"}]""")
        val (st, sim) = station()
        sim.rappelModeBande = true
        sim.modeParBande[true to fr.f4ioz.satcombo.cat.BandPlan.Band.L] = 0x03   // CW left on SUB's 23 cm earlier
        st.choisitEmetteur(1)
        attends { sim.subHz > 1_000_000_000L }
        assertTrue("the band change brought CW back on SUB", sim.rappels >= 1)
        // Put back by the check after the arming (the loop never reads SUB otherwise).
        attends(5_000) { sim.subMode == 0x00 }
        Thread.sleep(5_000)
        assertEquals("the check runs once: a later change is left alone", 0x00, sim.subMode); assertEquals(0x01, sim.mainMode)
    }

    @Test fun a_la_montee_tenue_en_cw_par_l_onglet_cw_est_rendue_au_demarrage_du_ft4() = runBlocking {
        val (st, sim) = station()
        val p = CwEmissionPc.PosteStation(st)
        assertNull(p.monteeCw(true))
        assertEquals(0x03, sim.subMode)
        // FT4 wants USB-D (« Mode données » ticked): the data flag cannot go on a CW leg.
        st.donneesFt8 = { true }
        Thread.sleep(3_000)
        // The report: the downlink is USB (the loop keeps it so: the decoder hears), but the uplink stays in CW, FT4 would be keyed in CW.
        assertEquals(0x01, sim.mainMode); assertEquals("uplink still CW before the fix's gesture", 0x03, sim.subMode); assertFalse(sim.subData)
        assertTrue(st.monteeCwTenue())
        assertNotNull("the tab warns while the decoder runs", st.avisModeFtPage(true)?.takeIf { !it.second })
        // The operator's gesture: FT4 started.
        val d = st.ft8RemetLePoste("FT4")
        assertEquals(ModePosteFt.Action.REMET, d.action)
        assertEquals("poste remis en USB-D (montée en LSB-D) pour le FT4", d.texte)
        assertFalse("the CW tab's hold given back", st.monteeCwTenue())
        attends { sim.subMode == 0x00 && sim.subData && sim.mainMode == 0x01 && sim.mainData }
        assertEquals("poste remis en USB-D (montée en LSB-D) pour le FT4" to true, st.avisModeFtPage(true))
        assertTrue("nothing keyed", sim.commandesPtt.isEmpty())
        // The last gesture wins the other way too: the CW tab holds the uplink in CW again, FT4 running does not undo it.
        assertNull(p.monteeCw(true)); assertEquals(0x03, sim.subMode)
        Thread.sleep(2_500); assertEquals(0x03, sim.subMode); assertTrue(st.monteeCwTenue())
    }

    @Test fun b_un_message_cw_puis_le_ft4_pendant_le_texte_rien_apres_remis() = runBlocking {
        val (st, sim) = station()
        val p = CwEmissionPc.PosteStation(st)
        assertNull(p.monteeCw(true))
        // A CW text keyed by the rig (the CW emission holds the settings meanwhile).
        st.tientDopplerPourTexteCw(true)
        assertTrue(st.texteCwEntreDeuxTours("CQ CQ", 20))
        assertEquals(listOf("CQ CQ"), sim.messagesCw)
        // FT4 started while the text goes out: nothing written, said.
        val pendant = st.ft8RemetLePoste("FT4")
        assertEquals(ModePosteFt.Action.AVERTIT, pendant.action)
        assertTrue(pendant.texte!!, pendant.texte!!.startsWith("le poste émet"))
        Thread.sleep(1_500); assertEquals(0x03, sim.subMode); assertTrue(st.monteeCwTenue())
        st.tientDopplerPourTexteCw(false)
        // After the text, the uplink is still in CW (the same as a): started again, put back.
        Thread.sleep(2_000); assertEquals(0x03, sim.subMode)
        assertEquals(ModePosteFt.Action.REMET, st.ftChoix())
        attends { sim.subMode == 0x00 && sim.mainMode == 0x01 }
        assertTrue(sim.modesPendantEmission.isEmpty())
    }

    @Test fun c_le_cw_mis_a_la_main_sur_la_facade_est_remis_si_satme_pilote_sinon_dit() = runBlocking {
        val (st, sim) = station()
        // Well after the arming (its one look at the uplink is over).
        Thread.sleep(1_500)
        // The operator presses CW on both bands of the front panel while SatMe-PC drives.
        sim.modeALaMain(sub = false, mode = 0x03); sim.modeALaMain(sub = true, mode = 0x03)
        Thread.sleep(3_500)
        // The loop puts the downlink back (it reads it every 2 s); the uplink is never read back: it stays in CW.
        assertEquals(0x01, sim.mainMode); assertEquals("uplink left in CW", 0x03, sim.subMode)
        assertEquals(ModePosteFt.Action.REMET, st.ftChoix())
        attends { sim.subMode == 0x00 && sim.mainMode == 0x01 }

        // On « Maintien » (the operator holds the dial): CW by hand stays on both legs, the decoder hears through a CW filter.
        st.maintien(true)
        Thread.sleep(300)
        sim.modeALaMain(sub = false, mode = 0x03); sim.modeALaMain(sub = true, mode = 0x03)
        Thread.sleep(3_000)
        assertEquals(0x03, sim.mainMode); assertEquals(0x03, sim.subMode)
        val d = st.ft8RemetLePoste("FT4")
        assertEquals(ModePosteFt.Action.AVERTIT, d.action)
        assertTrue(d.texte!!, d.texte!!.startsWith("le poste est en CW") && d.texte!!.endsWith("repasse-le en USB (montée en LSB), ou rends la main au pilote"))
        Thread.sleep(1_500)
        assertEquals("nothing written on hold", 0x03, sim.mainMode); assertEquals(0x03, sim.subMode)
        assertEquals(false, st.avisModeFtPage(true)?.second)
    }

    /** One module at a time: the CW module puts both legs in CW and keeps them so; FT4 activated after it puts USB-D / LSB-D back. */
    @Test fun f_le_mode_du_poste_suit_le_module_active() = runBlocking {
        val (st, sim) = station()
        val avis = st.cwActiveParLOperateur(listOf(fr.f4ioz.satcombo.station.ModuleTrafic.Decodeur.FT))
        assertEquals("décodeur FT4/FT8 arrêté : le poste passe en CW pour la CW" to true, avis)
        attends { sim.subMode == 0x03 && sim.mainMode == 0x03 }
        // The loop's look every 2 s keeps the downlink in CW now (it used to put USB back).
        sim.modeALaMain(sub = false, mode = 0x01)
        attends(5_000) { sim.mainMode == 0x03 }
        // FT4 activated: the CW decoder stopped, both legs back in the transponder's modes with the data flag.
        st.donneesFt8 = { true }
        val d = st.ft8RemetLePoste("FT4", listOf(fr.f4ioz.satcombo.station.ModuleTrafic.Decodeur.CW))
        assertEquals(ModePosteFt.Action.REMET, d.action)
        assertEquals("décodeur CW arrêté : le poste passe en USB-D (montée en LSB-D) pour le FT4", d.texte)
        attends { sim.subMode == 0x00 && sim.subData && sim.mainMode == 0x01 && sim.mainData }
        Thread.sleep(2_500); assertEquals(0x01, sim.mainMode); assertTrue(sim.mainData)
        // On hold, activating the CW writes nothing and says what to do.
        st.maintien(true)
        val m = st.cwActiveParLOperateur()
        assertEquals(false, m?.second)
        Thread.sleep(1_500); assertEquals(0x01, sim.mainMode); assertEquals(0x00, sim.subMode)
        assertTrue(sim.commandesPtt.isEmpty())
    }

    @Test fun rien_quand_le_poste_n_est_pas_en_cw() = runBlocking {
        val (st, sim) = station()
        assertEquals(ModePosteFt.Action.RIEN, st.ft8RemetLePoste("FT8").action)
        assertNull(st.avisModeFtPage(true))
        assertEquals(0x00, sim.subMode); assertEquals(0x01, sim.mainMode)
    }

    private suspend fun StationPc.ftChoix(): ModePosteFt.Action = ft8RemetLePoste("FT4").action
}

/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.station

import fr.f4ioz.satcombo.cat.CivController
import fr.f4ioz.satcombo.cat.Ic9700Sim
import fr.f4ioz.satcombo.cat.PosteCat
import fr.f4ioz.satcombo.cat.PosteCatCiv
import fr.f4ioz.satcombo.data.SatPosition
import fr.f4ioz.satcombo.data.Transmitter
import fr.f4ioz.satcombo.domain.Doppler
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The CAT Doppler loop against a simulated IC-9700, on a computer. Until the
 * move to the engine it lived in the phone's ViewModel, between serial reads
 * and screen state, and only its small pieces could be tested.
 */
class StationCatTest {

    /** SO-50 like: FM, V up, U down, 67.0 Hz in the description. */
    private val fm = Transmitter("Mode V/U FM CTCSS 67.0", "FM", 145_850_000L, 145_850_000L,
        436_795_000L, 436_795_000L, invert = false, alive = true, type = "Transceiver")

    /** RS-44 like: linear, inverting, V up, U down. */
    private val lineaire = Transmitter("Linear transponder", "USB", 145_935_000L, 145_995_000L,
        435_610_000L, 435_670_000L, invert = true, alive = true, type = "Transponder")

    private class Monde(val poste: PosteCat, var t: Transmitter) : MondeCat {
        var el = 30.0
        var rr = 0.0
        var maintien = false
        var repos: Long? = null
        var connecte = true
        var sansSatellite = false
        var afc = 0L
        var fin = false
        var monteeCw = false
        var texteCw = false
        override fun texteCwEnCours() = texteCw
        override fun monteeCw() = monteeCw
        override fun afcRxHz() = afc
        override fun dopplerFin() = fin
        override fun connecte() = connecte
        override fun poste() = poste
        override fun emetSeul() = false
        override fun aprsEnEmission() = false
        override fun satellite() = if (sansSatellite) null else SatPosition(180.0, el, 1000.0, rr, 800.0, 0.0, 0.0, true)
        override fun catnum() = 27607
        override fun transpondeur() = t
        override fun sousHorizonAussi() = false
        override fun calibrationHz() = 0L
        override fun decalageTxHz() = 0L
        override fun poseDecalageTx(hz: Long) {}
        override fun decalageRxHz() = 0L
        override fun modeCw() = false
        override fun maintienDoppler() = maintien
        override fun dopplerRx() = true
        override fun moletteTxDecalage() = false
        override fun txSuitVite() = false
        override fun modelePoste() = "IC9700"
        override fun inversionForcee(): Boolean? = null
        override fun ctcssChoisi() = 0
        override fun ctcssAuto() = true
        override fun repos() = repos
        override fun poseRepos(hz: Long) { repos = hz }
        override fun posteRx(satHz: Long) = satHz
        override fun satDepuisPoste(posteHz: Long) = posteHz
        override fun posteTx(satHz: Long) = satHz
        override fun satDepuisPosteTx(posteHz: Long) = posteHz
    }

    private var t = 1_000_000L
    private val sim = Ic9700Sim()
    private val civ = CivController().apply { pacingMs = 0L; attach(sim) }

    private fun station(tx: Transmitter): Pair<StationCat, Monde> {
        val m = Monde(PosteCatCiv(civ), tx)
        return StationCat(m, horloge = { t }) to m
    }

    /** Writes the simulator received: CI-V command 0x05 (frequency) or 0x16 (functions). */
    private fun ecritures() = sim.received.count { it.size > 4 && ((it[4].toInt() and 0xFF) == 0x05) }

    @Test
    fun un_satellite_fm_en_bandes_croisees_est_arme_puis_suivi() = runBlocking {
        val (st, _) = station(fm)
        st.tour()
        assertTrue("satellite mode", sim.satMode)
        assertTrue("access tone", sim.toneOn)
        assertEquals(670, sim.toneTenthHz)
        assertEquals(0x05, sim.mainMode); assertEquals(0x05, sim.subMode)
        assertEquals(436_795_000L, sim.mainHz)
        assertEquals(145_850_000L, sim.subHz)
        assertFalse("ends on MAIN", sim.onSub)
        assertEquals(0, sim.refusals)
        assertEquals(436_795_000L, st.etat.value.descenteHz)
        assertTrue(st.etat.value.rxPilote)
    }

    /**
     * « Passer la montée en CW »: the operator's choice holds against the loop. The arming writes CW on SUB only, the mode
     * watch (which puts MAIN back) never touches SUB, a new arming keeps CW, and the transponder's mode comes back only
     * when the operator takes his choice back.
     */
    @Test
    fun la_montee_en_cw_choisie_par_l_operateur_tient_face_au_pilotage() = runBlocking {
        val (st, m) = station(lineaire)
        st.tour()
        assertEquals("inverting: LSB up", 0x00, sim.subMode); assertEquals(0x01, sim.mainMode)
        // His gesture: SUB in CW (what StationPc writes), and the choice known to the loop.
        m.monteeCw = true
        assertEquals(true to 0x03, civ.setModeTx(0x03))
        repeat(60) { t += 100; st.tour() }   // three looks at the mode
        assertEquals("the loop left the uplink in CW", 0x03, sim.subMode); assertEquals(0x01, sim.mainMode)
        // The operator turns MAIN to LSB by mistake: MAIN is put back, SUB still CW.
        civ.setMode(0x00)
        repeat(45) { t += 100; st.tour() }
        assertEquals(0x01, sim.mainMode); assertEquals(0x03, sim.subMode)
        // A new arming (reconnection, transponder chosen again): CW again on the uplink, USB on the downlink.
        civ.selectMainSub(true); civ.setMode(0x01); civ.selectMainSub(false)
        st.oublieArmement(); st.tour()
        assertEquals(0x03, sim.subMode); assertEquals(0x01, sim.mainMode)
        assertEquals(0x03, st.modeMonteeVoulu()!!.civ)
        // He takes it back: the transponder's mode at the next arming.
        m.monteeCw = false
        assertEquals(0x00, st.modeMonteeVoulu()!!.civ)
        st.oublieArmement(); st.tour()
        assertEquals(0x00, sim.subMode); assertEquals(0x01, sim.mainMode)
        assertFalse(sim.onSub)
    }

    @Test
    fun le_doppler_fm_suit_la_vitesse_radiale() = runBlocking {
        val (st, m) = station(fm)
        m.rr = -6.5   // coming closer: downlink above, uplink below
        st.tour()
        assertEquals(Doppler.downlink(436_795_000L, -6.5), sim.mainHz)
        assertEquals(Doppler.uplink(145_850_000L, -6.5), sim.subHz)
        assertTrue(sim.mainHz > 436_795_000L)
    }

    @Test
    fun sous_l_horizon_rien_n_est_ecrit() = runBlocking {
        val (st, m) = station(fm)
        m.el = -5.0
        repeat(5) { st.tour(); t += 100 }
        assertEquals(0, ecritures())
        assertFalse(sim.satMode)
        assertEquals(435_000_000L, st.etat.value.descenteHz)
    }

    @Test
    fun le_maintien_du_doppler_n_ecrit_rien() = runBlocking {
        val (st, m) = station(fm)
        m.maintien = true
        repeat(5) { st.tour(); t += 100 }
        assertEquals(0, ecritures())
        assertFalse("not even armed", sim.satMode)
    }

    @Test
    fun en_lineaire_la_boucle_lache_le_bouton_puis_reprend() = runBlocking {
        val (st, m) = station(lineaire)
        m.repos = 435_640_000L
        // A few quiet rounds: the loop drives and puts the rig on the rest.
        repeat(30) { st.tour(); t += 100 }
        assertEquals(435_640_000L, sim.mainHz)
        val ulAvant = sim.subHz
        assertTrue(st.etat.value.rxPilote)
        // The operator turns the RX dial 2 kHz up.
        val operateur = CivController().apply { pacingMs = 0L; attach(sim) }
        operateur.selectMainSub(false); operateur.setFrequency(435_642_000L)
        st.tour(); t += 100
        // The loop lets go: the rig stays where the operator put it, and the rest follows him.
        assertEquals(435_642_000L, sim.mainHz)
        assertFalse(st.etat.value.rxPilote)
        assertEquals(435_642_000L, m.repos)
        // One knob on an IC-9700: its uplink is not written while he turns.
        assertEquals(ulAvant, sim.subHz)
        // After the hold time (2 s by default), the loop drives again from the new rest,
        // the uplink moved 2 kHz down (inverting transponder).
        repeat(30) { st.tour(); t += 100 }
        assertTrue(st.etat.value.rxPilote)
        assertEquals(435_642_000L, sim.mainHz)
        assertEquals(ulAvant - 2_000L, sim.subHz)
        assertEquals(0, sim.refusals)
    }

    @Test
    fun le_calage_sstv_passe_par_les_ecritures_de_la_boucle_sans_bouger_le_repos() = runBlocking {
        val (st, m) = station(lineaire)
        m.repos = 435_640_000L
        repeat(30) { st.tour(); t += 100 }
        val avant = ecritures()
        assertEquals(435_640_000L, sim.mainHz)
        // The SSTV tuning asks 60 Hz more: the next round writes it, once.
        m.afc = 60L
        repeat(10) { st.tour(); t += 100 }
        assertEquals(435_640_060L, sim.mainHz)
        assertEquals(435_640_000L, m.repos)
        assertTrue(ecritures() - avant <= 2)
        // On hold: nothing written, the rest read back without the tuning's share.
        m.maintien = true
        m.afc = 120L
        repeat(10) { st.tour(); t += 100 }
        assertEquals(435_640_060L, sim.mainHz)
        assertEquals(0, sim.refusals)
    }

    @Test
    fun une_montee_hors_des_bandes_du_poste_n_est_pas_envoyee() = runBlocking {
        // A QO-100 like uplink (2.4 GHz) the rig cannot reach: only the downlink goes out.
        val qo = Transmitter("NB", "USB", 2_400_250_000L, 2_400_250_000L, 435_640_000L, 435_640_000L,
            invert = false, alive = true, type = "Transponder")
        val (st, _) = station(qo)
        st.ecrireCouple(435_640_000L, 2_400_250_000L, sameBand = false)
        assertEquals(435_640_000L, sim.mainHz)
        assertEquals(145_000_000L, sim.subHz)
    }

    /** The rig left on SO-50 (FM, with Doppler), then the operator picks RS-44. */
    private suspend fun so50PuisRs44(appelNouveauSatellite: Boolean): Pair<StationCat, Monde> {
        val (st, m) = station(fm)
        m.rr = -5.7
        repeat(10) { st.tour(); t += 100 }
        assertEquals(Doppler.downlink(436_795_000L, -5.7), sim.mainHz)
        // RS-44: no rest chosen yet, the satellite receding.
        m.t = lineaire; m.repos = null; m.rr = 5.61
        if (appelNouveauSatellite) st.nouveauSatellite() else st.oublieArmement()
        st.tour(); t += 100
        return st to m
    }

    @Test
    fun de_so50_a_rs44_le_poste_va_au_centre_de_la_bande_en_un_tour() = runBlocking {
        for (nouveau in listOf(true, false)) {
            val (st, _) = so50PuisRs44(nouveau)
            assertEquals(Doppler.downlink(435_640_000L, 5.61), sim.mainHz)
            assertEquals(Doppler.uplink(145_965_000L, 5.61), sim.subHz)
            assertTrue(st.etat.value.rxPilote)
            // The transponder's modes: USB down, LSB up (inverting), no tone.
            assertEquals(0x01, sim.mainMode); assertEquals(0x00, sim.subMode)
            assertFalse(sim.toneOn)
            assertEquals(0, sim.refusals)
            // Then it keeps following, not falling back to the old frequency.
            repeat(30) { st.tour(); t += 100 }
            assertEquals(Doppler.downlink(435_640_000L, 5.61), sim.mainHz)
            assertTrue(st.etat.value.rxPilote)
        }
    }

    @Test
    fun apres_le_changement_la_main_dans_la_bande_est_toujours_suivie() = runBlocking {
        val (st, m) = so50PuisRs44(true)
        repeat(10) { st.tour(); t += 100 }
        val operateur = CivController().apply { pacingMs = 0L; attach(sim) }
        operateur.selectMainSub(false); operateur.setFrequency(435_652_000L)
        st.tour(); t += 100
        assertFalse(st.etat.value.rxPilote)
        assertEquals(435_652_000L, sim.mainHz)
        assertEquals(Doppler.restFromDownlink(435_652_000L, 5.61), m.repos)
        // After the hold, SatMe drives from the operator's rest.
        repeat(30) { st.tour(); t += 100 }
        assertTrue(st.etat.value.rxPilote)
        assertEquals(Doppler.downlink(m.repos!!, 5.61), sim.mainHz)
    }

    @Test
    fun une_relecture_sur_une_autre_bande_n_est_pas_un_geste() = runBlocking {
        val (st, m) = station(lineaire)
        m.repos = 435_640_000L
        repeat(10) { st.tour(); t += 100 }
        // The rig is found on 23 cm (band memory, another program...).
        val autre = CivController().apply { pacingMs = 0L; attach(sim) }
        autre.selectMainSub(false); autre.setFrequency(1_296_200_000L)
        assertEquals(1_296_200_000L, sim.mainHz)
        st.tour(); t += 100
        assertTrue(st.etat.value.rxPilote)
        assertEquals(435_640_000L, sim.mainHz)
        assertEquals(435_640_000L, m.repos)
        // Far on the same band too (beyond the band, its Doppler and the margin),
        // a second later: the rewrite after a far read-back is paced to once a second.
        t += 1_000
        autre.selectMainSub(false); autre.setFrequency(437_800_000L)
        st.tour(); t += 100
        assertTrue(st.etat.value.rxPilote)
        assertEquals(435_640_000L, sim.mainHz)
        assertEquals(0, sim.refusals)
    }

    @Test
    fun d_un_satellite_fm_a_un_autre_le_poste_change_de_canal() = runBlocking {
        val (st, m) = station(fm)
        repeat(10) { st.tour(); t += 100 }
        assertEquals(436_795_000L, sim.mainHz)
        // U up, V down: the bands swap.
        val autreFm = Transmitter("Mode U/V FM", "FM", 437_500_000L, 437_500_000L,
            145_900_000L, 145_900_000L, invert = false, alive = true, type = "Transceiver")
        m.t = autreFm; m.repos = null
        st.nouveauSatellite()
        st.tour(); t += 100
        assertEquals(145_900_000L, sim.mainHz)
        assertEquals(437_500_000L, sim.subHz)
        assertTrue(st.etat.value.rxPilote)
        assertFalse("no tone in its description", sim.toneOn)
        assertEquals(0, sim.refusals)
    }

    @Test
    fun pendant_l_ecoute_ft8_la_descente_suit_par_pas_de_4_hz() = runBlocking {
        for (fin in listOf(false, true)) {
            val (st, m) = station(lineaire)
            m.repos = 435_640_000L; m.fin = fin
            repeat(30) { st.tour(); t += 100 }
            assertEquals(435_640_000L, sim.mainHz)
            // 8 Hz of Doppler on the downlink: under 20, over 4.
            m.rr = -8.0 / 435_640_000.0 * 299_792.458
            repeat(3) { st.tour(); t += 100 }
            val dl = Doppler.downlink(435_640_000L, m.rr)
            assertTrue(kotlin.math.abs(dl - 435_640_000L) in 6..10)
            assertEquals("FT8/FT4 à l'écoute : $fin", if (fin) dl else 435_640_000L, sim.mainHz)
            assertEquals(if (fin) 4L else 20L, st.pasDopplerHz())
        }
    }

    /** What the simulated rig was sent: a write to the dial, the mode, the VFO, the split or the functions (the questions are not). */
    private var marque = 0
    init { sim.bandExclusive = false }
    private suspend fun regle(main: Long, sub: Long? = null) {
        civ.setFrequency(main)
        if (sub != null) { civ.selectVfo(true); civ.setFrequency(sub); civ.selectVfo(false) }
    }
    private fun ecritesAuPoste() = sim.received.drop(marque).count { f ->
        // [FE FE to from cmd data… FD]: a question has one byte of data less than the same command written.
        when (f.getOrElse(4) { 0 }.toInt() and 0xFF) {
            0x05, 0x06, 0x07, 0x26 -> true
            0x0F -> f.size > 6
            0x16, 0x1A, 0x25 -> f.size > 7
            else -> false
        }
    }

    @Test
    fun sans_satellite_la_lecture_libre_donne_le_cadran_du_poste_sans_rien_ecrire() = runBlocking {
        val (st, m) = station(fm)
        m.sansSatellite = true
        sim.satMode = false
        regle(144_125_000L)
        marque = sim.received.size
        st.lisLibre()
        assertEquals(144_125_000L, st.etat.value.descenteHz)
        assertEquals(null, st.etat.value.monteeHz)
        assertFalse(st.etat.value.rxPilote)
        assertEquals("rien n'est ecrit au poste", 0, ecritesAuPoste())
    }

    @Test
    fun en_split_la_lecture_libre_donne_aussi_l_emission() = runBlocking {
        val (st, m) = station(fm)
        m.sansSatellite = true
        sim.satMode = false
        regle(144_125_000L, 144_127_000L); civ.setSplitOn(true)
        marque = sim.received.size
        st.lisLibre()
        assertEquals(144_125_000L, st.etat.value.descenteHz)
        assertEquals(144_127_000L, st.etat.value.monteeHz)
        assertEquals(0, ecritesAuPoste())
    }

    @Test
    fun en_mode_satellite_sans_suivi_seul_le_cadran_est_lu() = runBlocking {
        val (st, m) = station(fm)
        m.sansSatellite = true
        sim.satMode = true
        marque = sim.received.size
        st.lisLibre()
        assertEquals(sim.mainHz, st.etat.value.descenteHz)
        assertEquals(null, st.etat.value.monteeHz)
        assertEquals(0, ecritesAuPoste())
    }

    @Test
    fun une_lecture_qui_echoue_puis_la_peremption_laissent_la_frequence_inconnue() = runBlocking {
        val (st, m) = station(fm)
        m.sansSatellite = true
        sim.satMode = false; regle(144_125_000L)
        st.lisLibre()
        assertEquals(144_125_000L, st.etat.value.descenteHz)
        // The rig stops answering: still shown for a few seconds, then unknown (never an old value kept as if read now).
        civ.attach(object : fr.f4ioz.satcombo.cat.SerialLink {
            override fun write(bytes: ByteArray, timeoutMs: Int) = true
            override fun read(buf: ByteArray, timeoutMs: Int) = 0
            override fun close() {}
        })
        t += 2_000L; st.lisLibre()
        assertEquals(144_125_000L, st.etat.value.descenteHz)
        t += 4_000L; st.lisLibre()
        assertEquals(null, st.etat.value.descenteHz); assertEquals(null, st.etat.value.monteeHz)
    }

    @Test
    fun la_boucle_qui_pilote_un_satellite_reprend_la_main() = runBlocking {
        val (st, m) = station(fm)
        m.sansSatellite = true
        sim.satMode = false; regle(144_125_000L)
        st.lisLibre()
        assertEquals(144_125_000L, st.etat.value.descenteHz)
        m.sansSatellite = false
        st.tour()
        // Driven again: the satellite's own frequency, not the reading.
        assertEquals(436_795_000L, st.etat.value.descenteHz)
        assertTrue(st.etat.value.rxPilote)
    }

    /** The mode writes (06, 1A 06, 26) and the satellite-mode or split settings (16 5A, 0F 0x) the simulated rig received since [depuis]. */
    private fun reglagesDepuis(depuis: Int) = sim.received.drop(depuis).count { f ->
        when (f.getOrElse(4) { 0 }.toInt() and 0xFF) {
            0x06, 0x26 -> true
            0x0F -> f.size > 6
            0x16 -> f.size > 7 && (f[5].toInt() and 0xFF) == 0x5A
            0x1A -> f.size > 7 && (f[5].toInt() and 0xFF) == 0x06
            else -> false
        }
    }

    /**
     * The rig's own CW text (a memory sent by CI-V 17): the Doppler goes on — a 30 s CQ on a low orbit is kilohertz of
     * drift — but no setting that would cut the text is written meanwhile (no arming, no mode put back); those come back
     * once the text is over.
     */
    @Test
    fun le_doppler_continue_pendant_le_texte_cw_du_poste_sans_reglage_qui_le_couperait() = runBlocking {
        val (st, m) = station(lineaire)
        repeat(5) { t += 100; st.tour() }
        m.texteCw = true
        // The rig's mode moved under the text (the operator, a band memory): put back only after the text.
        civ.setMode(0x00)
        val marqueReglages = sim.received.size
        val avant = ecritures()
        for (i in 1..40) { m.rr = i * 0.2; t += 100; st.tour() }
        assertTrue("the Doppler writes go on while the text goes out", ecritures() - avant >= 20)
        assertEquals("no mode, satellite-mode or split write during the text", 0, reglagesDepuis(marqueReglages))
        assertEquals("the moved mode waits", 0x00, sim.mainMode)
        // A new arming asked meanwhile (another transponder) waits as well.
        st.oublieArmement()
        repeat(5) { t += 100; st.tour() }
        assertEquals(0, reglagesDepuis(marqueReglages))
        m.texteCw = false
        repeat(25) { t += 100; st.tour() }
        assertEquals("the mode comes back once the text is over", 0x01, sim.mainMode)
        assertTrue("and the arming", reglagesDepuis(marqueReglages) > 0)
    }

    /** The IC-9700 keying a CW text answers late: a downlink read that fails. */
    private class PosteMuet(private val p: PosteCat) : PosteCat by p {
        @Volatile var muet = false
        override suspend fun lisDescente(memeBande: Boolean): Long? = if (muet) null else p.lisDescente(memeBande)
    }

    private fun stationMuette(tx: Transmitter): Triple<StationCat, Monde, PosteMuet> {
        val pm = PosteMuet(PosteCatCiv(civ))
        val m = Monde(pm, tx)
        return Triple(StationCat(m, horloge = { t }), m, pm)
    }

    /**
     * Hands-off on a linear transponder: a missed downlink read is the busy line's, not the operator's hand. The Doppler
     * goes on from the rest frequency for [StationCat.LECTURES_MANQUEES_MAX] reads in a row (counted in reads: one round
     * with its writes lasts longer than a read's timeout), then waits for a read.
     */
    @Test
    fun une_lecture_manquee_en_mains_libres_ne_coupe_pas_le_doppler() = runBlocking {
        val (st, m, pm) = stationMuette(lineaire)
        repeat(6) { t += 100; st.tour() }
        assertTrue(st.etat.value.rxPilote)
        pm.muet = true
        val parTour = (1..5).map { i ->
            val avant = ecritures(); m.rr = i * 0.5; t += 100; st.tour(); ecritures() - avant
        }
        assertTrue("three missed reads: still written", parTour.take(StationCat.LECTURES_MANQUEES_MAX).all { it > 0 })
        assertEquals("beyond: nothing written blind", listOf(0, 0), parTour.drop(StationCat.LECTURES_MANQUEES_MAX))
        // One good read and the count starts again.
        pm.muet = false
        t += 100; st.tour()
        pm.muet = true
        val avant = ecritures(); m.rr = 4.0; t += 100; st.tour()
        assertTrue(ecritures() > avant)
    }

    /** The operator turned the dial just before: a missed read then is never written over (the gesture may still go on). */
    @Test
    fun une_lecture_manquee_pendant_que_l_operateur_tient_la_molette_n_ecrit_rien() = runBlocking {
        val (st, m, pm) = stationMuette(lineaire)
        repeat(6) { t += 100; st.tour() }
        sim.tourneMolette(sim.mainHz + 1_500)
        t += 100; st.tour()
        assertFalse(st.etat.value.rxPilote)
        pm.muet = true
        val avant = ecritures()
        for (i in 1..4) { m.rr = i * 0.5; t += 100; st.tour() }
        // The IC-9700 holds the pair itself: no uplink write either while the dial is held (SuiviMontee).
        assertEquals(avant, ecritures())
    }
}

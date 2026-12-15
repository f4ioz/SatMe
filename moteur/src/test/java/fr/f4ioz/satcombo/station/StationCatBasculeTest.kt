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
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The band switch (SUB selected, 07 D1) of the Doppler loop against the operator's knob, on the simulated IC-9700: nothing is switched
 * when the dial moved since the last read, nothing for 1.5 s after a gesture, one pair to catch up, fewer switches with the wide uplink
 * threshold; FM, FT8/FT4 and the two-rig pairs as before.
 */
class StationCatBasculeTest {
    private val lineaire = Transmitter("Linear transponder", "USB", 145_935_000L, 145_995_000L,
        435_610_000L, 435_670_000L, invert = true, alive = true, type = "Transponder")
    private val fm = Transmitter("Mode V/U FM CTCSS 67.0", "FM", 145_850_000L, 145_850_000L,
        436_795_000L, 436_795_000L, invert = false, alive = true, type = "Transceiver")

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

    /** SUB selections received so far (07 D1). */
    private fun d1() = sim.received.count { it.size > 5 && (it[4].toInt() and 0xFF) == 0x07 && (it[5].toInt() and 0xFF) == 0xD1 }
    private fun ecritures() = sim.received.count { it.size > 4 && (it[4].toInt() and 0xFF) == 0x05 }

    /** A pass already armed and tracking, the dial untouched. */
    private suspend fun enMarche(tx: Transmitter = lineaire): Pair<StationCat, Monde> {
        val (st, m) = station(tx)
        st.regleMaintien(200)
        repeat(3) { st.tour(); t += 100 }
        return st to m
    }

    @Test
    fun une_molette_tournee_juste_avant_l_ecriture_empeche_la_bascule() = runBlocking {
        val (st, m) = enMarche()
        val avant = d1(); val ecrit = ecritures()
        m.rr = 0.5   // a write is due
        // The operator's click lands between the loop's read and the check before the switch: the second read of the tour sees it.
        var lectures = 0
        sim.avantTrame = { f -> if ((f[4].toInt() and 0xFF) == 0x03 && ++lectures == 2) sim.tourneMolette(sim.mainHz + 10) }
        val dial = sim.mainHz
        st.tour()
        sim.avantTrame = null
        assertEquals("SUB not selected", avant, d1())
        assertEquals("nothing written over his dial", ecrit, ecritures())
        assertEquals(dial + 10, sim.mainHz)
        assertEquals(1L, st.etat.value.gestes); assertEquals(1L, st.etat.value.basculesEvitees)
        assertFalse("the dial is his", st.etat.value.rxPilote)
        assertTrue(st.calmeActif())
    }

    @Test
    fun calme_de_1_5_s_apres_un_geste_puis_un_seul_rattrapage() = runBlocking {
        val (st, m) = enMarche()
        m.rr = 0.5
        var lectures = 0
        sim.avantTrame = { f -> if ((f[4].toInt() and 0xFF) == 0x03 && ++lectures == 2) sim.tourneMolette(sim.mainHz + 10) }
        st.tour(); sim.avantTrame = null
        val geste = t
        val d1Apres = d1()
        // The arbiter lets go after about half a second (its hold was set to 200 ms); the calm lasts 1.5 s from the gesture.
        while (t - geste < StationCat.CALME_APRES_GESTE_MS - 100) { t += 100; st.tour(); assertEquals("calm at +" + (t - geste), d1Apres, d1()) }
        assertTrue(st.calmeActif(geste + 1_000))
        // Past the calm, one pair at once (whatever the loop owed meanwhile), not a burst.
        repeat(8) { t += 100; st.tour() }
        assertEquals("a single switch group for the catch-up", d1Apres + 1, d1())
        assertTrue("the loop drives again", st.etat.value.rxPilote)
        assertFalse(st.etat.value.calme)
    }

    @Test
    fun le_seuil_large_de_la_montee_ecrit_la_descente_seule_entre_deux_paires() = runBlocking {
        val (st, m) = enMarche()
        val avant = d1()
        // Each round the downlink moves by about 20 Hz and the uplink by about 7: the downlink alone twice, then a whole pair.
        val durees = ArrayList<Int>()
        repeat(9) { m.rr += 0.0145; val d = d1(); st.tour(); t += 100; durees += d1() - d }
        assertEquals(listOf(0, 0, 1, 0, 0, 1, 0, 0, 1), durees)
        assertEquals(avant + 3, d1())
    }

    @Test
    fun avec_ft8_ft4_a_l_ecoute_le_seuil_fin_et_la_paire_a_chaque_pas_restent() = runBlocking {
        val (st, m) = enMarche()
        m.fin = true
        repeat(6) { m.rr += 0.003; val d = d1(); st.tour(); t += 100; assertTrue("a whole pair at each fine step", d1() - d <= 1) }
        val d = d1(); m.rr += 0.003; st.tour()
        assertEquals("pair", d + 1, d1())
    }

    @Test
    fun la_fm_n_est_pas_changee_et_les_bascules_sont_comptees() = runBlocking {
        val (st, m) = enMarche(fm)
        val avant = d1()
        m.rr = -6.5
        st.tour()
        assertEquals(avant + 1, d1())
        assertEquals(civ.basculesSub, st.etat.value.basculesSub)
        assertEquals(0L, st.etat.value.gestes)
    }

    @Test
    fun deux_postes_et_qo100_ne_sont_pas_touches() = runBlocking {
        // A pair (two rigs): no band is selected, the guard and the calm do not apply.
        val ecrits = ArrayList<String>()
        var lus = 0L
        val paire = object : PosteCat {
            override val paire = true
            override suspend fun arme(disposition: fr.f4ioz.satcombo.cat.DispositionSat, descente: fr.f4ioz.satcombo.cat.ModePoste, montee: fr.f4ioz.satcombo.cat.ModePoste, ctcssDixiemes: Int) {}
            override suspend fun lisDescente(memeBande: Boolean): Long? { lus++; return 435_640_000L }
            override suspend fun ecrisDescente(hz: Long) { ecrits += "dl" }
            override suspend fun ecrisCouple(descente: Long, montee: Long, memeBande: Boolean) { ecrits += "couple" }
            override suspend fun ecrisMontee(montee: Long, memeBande: Boolean) { ecrits += "ul" }
        }
        val m = Monde(paire, lineaire)
        val st = StationCat(m, horloge = { t })
        repeat(5) { m.rr += 0.5; st.tour(); t += 100 }
        assertTrue(ecrits.isNotEmpty())
        assertEquals(0L, st.etat.value.basculesEvitees)
        assertEquals(0L, st.etat.value.basculesSub)
    }
}

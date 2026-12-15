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
 * A rig whose reads fail (busy, bad frame) behind the Doppler loop, on a simulated IC-9700: the last known state
 * stays on the status flagged « incertain », and nothing stale is ever written back to the rig.
 */
class StationCatLectureTest {

    private val lineaire = Transmitter("Linear transponder", "USB", 145_935_000L, 145_995_000L,
        435_610_000L, 435_670_000L, invert = true, alive = true, type = "Transponder")
    private val fm = Transmitter("Mode V/U FM CTCSS 67.0", "FM", 145_850_000L, 145_850_000L,
        436_795_000L, 436_795_000L, invert = false, alive = true, type = "Transceiver")

    /** The real driver, with reads that can be made to fail. */
    private class Capricieux(val vrai: PosteCat) : PosteCat by vrai {
        @Volatile var casse = false
        override suspend fun lisDescente(memeBande: Boolean): Long? = if (casse) null else vrai.lisDescente(memeBande)
        override suspend fun lisMode(): Int? = if (casse) null else vrai.lisMode()
    }

    private class Monde(val poste: PosteCat, var t: Transmitter) : MondeCat {
        var repos: Long? = null
        var maintien = false
        override fun afcRxHz() = 0L
        override fun dopplerFin() = false
        override fun connecte() = true
        override fun poste() = poste
        override fun emetSeul() = false
        override fun aprsEnEmission() = false
        override fun satellite() = SatPosition(180.0, 30.0, 1000.0, 0.0, 800.0, 0.0, 0.0, true)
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
    private val poste = Capricieux(PosteCatCiv(civ))

    private fun station(tx: Transmitter): Pair<StationCat, Monde> {
        val m = Monde(poste, tx)
        return StationCat(m, horloge = { t }) to m
    }

    private fun ecritures() = sim.received.count { it.size > 4 && ((it[4].toInt() and 0xFF) == 0x05) }

    @Test
    fun en_lineaire_une_lecture_ratee_n_ecrit_rien_et_garde_le_dernier_etat() = runBlocking {
        val (st, m) = station(lineaire)
        m.repos = 435_640_000L
        repeat(30) { st.tour(); t += 100 }
        val avant = st.etat.value
        assertEquals(435_640_000L, sim.mainHz)
        assertFalse(avant.lectureIncertaine)
        val ecrites = ecritures()
        // The rig stops answering reads; the knob was left where it is.
        poste.casse = true
        repeat(10) { st.tour(); t += 100 }
        assertEquals("no frequency written on a read that failed", ecrites, ecritures())
        assertEquals("the last known downlink stays shown", avant.descenteHz, st.etat.value.descenteHz)
        assertTrue("flagged uncertain", st.etat.value.lectureIncertaine)
        assertEquals(0, sim.refusals)
        // The rig answers again: the flag clears and the loop goes on from a fresh read.
        poste.casse = false
        repeat(5) { st.tour(); t += 100 }
        assertFalse(st.etat.value.lectureIncertaine)
        assertEquals(435_640_000L, sim.mainHz)
    }

    @Test
    fun en_fm_les_lectures_ratees_ne_font_jamais_reecrire_l_ancienne_valeur() = runBlocking {
        val (st, _) = station(fm)
        repeat(10) { st.tour(); t += 100 }
        assertEquals(436_795_000L, sim.mainHz)
        // The operator (or the rig's memory) moved the main dial, then reads begin to fail: the loop must not
        // « restore » anything it believes it read before.
        val operateur = CivController().apply { pacingMs = 0L; attach(sim) }
        operateur.selectMainSub(false); operateur.setFrequency(436_900_000L)
        poste.casse = true
        val ecrites = ecritures()
        repeat(10) { st.tour(); t += 100 }
        // It may write its own computed command (no read-back possible, the satellite's Doppler), never a stale read:
        // the dial the operator left is not rewritten with a past reading, and what goes out is the computed value.
        sim.received.filter { it.size > 4 && (it[4].toInt() and 0xFF) == 0x05 }.drop(ecrites).forEach { f ->
            val hz = fr.f4ioz.satcombo.cat.CatDecode.bcdLeToFreq(f.copyOfRange(5, f.size - 1))
            assertTrue("only the computed command is written ()", hz == 436_795_000L || hz == 145_850_000L)
        }
        assertTrue(st.etat.value.lectureIncertaine)
    }

    @Test
    fun le_mode_lu_de_travers_n_est_pas_reecrit_et_est_signale() = runBlocking {
        val (st, _) = station(fm)
        repeat(45) { st.tour(); t += 100 }
        val modeAvant = st.etat.value.mode
        val modes = sim.received.count { it.size > 4 && (it[4].toInt() and 0xFF) == 0x06 }
        poste.casse = true
        repeat(60) { st.tour(); t += 100 }
        assertEquals("mode shown stays the last known", modeAvant, st.etat.value.mode)
        assertTrue(st.etat.value.modeIncertain)
        assertEquals("no mode written on a failed read", modes, sim.received.count { it.size > 4 && (it[4].toInt() and 0xFF) == 0x06 })
    }
}

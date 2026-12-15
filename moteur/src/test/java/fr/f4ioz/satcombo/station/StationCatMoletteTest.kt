/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.station

import fr.f4ioz.satcombo.cat.DispositionSat
import fr.f4ioz.satcombo.cat.ModePoste
import fr.f4ioz.satcombo.cat.PosteCat
import fr.f4ioz.satcombo.data.SatPosition
import fr.f4ioz.satcombo.data.Transmitter
import fr.f4ioz.satcombo.domain.Doppler
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * The operator turns the IC-9700's dial during a pass (18 November 2026, RS-44):
 * "the frequency changes, then goes back — Doppler written while I turn". The
 * loop against a fake rig whose dial is turned click by click, Doppler drifting.
 * Rule checked: from the first click, no frequency is written (RX or TX) until
 * the hold delay has run out, and tracking then resumes from where the dial
 * stopped, without a jump back.
 */
class StationCatMoletteTest {

    /** RS-44 like: linear, inverting, V up, U down. */
    private val lineaire = Transmitter("Linear transponder", "USB", 145_935_000L, 145_995_000L,
        435_610_000L, 435_670_000L, invert = true, alive = true, type = "Transponder")

    private val fm = Transmitter("Mode V/U FM CTCSS 67.0", "FM", 145_850_000L, 145_850_000L,
        436_795_000L, 436_795_000L, invert = false, alive = true, type = "Transceiver")

    /** A rig with a dial: MAIN (RX) and SUB (TX), its tuning step, and reads that may fail or come late. */
    private class FauxPoste : PosteCat {
        override val paire = false
        var main = 435_640_000L
        var sub = 145_965_000L
        /** The rig rounds what it is written to this step (1: to the hertz, like an IC-9700). */
        var pas = 1L
        /** Writes received: (time, MAIN, SUB). */
        val ecritures = ArrayList<Triple<Long, Long?, Long?>>()
        var horloge: () -> Long = { 0L }
        /** Next reads: null fails, a value is a late read-back. Empty: the dial as it is. */
        val lectures = ArrayDeque<Long?>()
        private fun arrondi(hz: Long) = Math.floorDiv(hz, pas) * pas
        fun clic(hz: Long) { main += hz }
        override suspend fun arme(disposition: DispositionSat, descente: ModePoste, montee: ModePoste, ctcssDixiemes: Int) {}
        override suspend fun lisDescente(memeBande: Boolean): Long? = if (lectures.isNotEmpty()) lectures.removeFirst() else main
        override suspend fun ecrisDescente(hz: Long) { main = arrondi(hz); ecritures += Triple(horloge(), hz, null) }
        override suspend fun ecrisCouple(descente: Long, montee: Long, memeBande: Boolean) {
            main = arrondi(descente); sub = arrondi(montee); ecritures += Triple(horloge(), descente, montee)
        }
        override suspend fun ecrisMontee(montee: Long, memeBande: Boolean) { sub = arrondi(montee); ecritures += Triple(horloge(), null, montee) }
    }

    private class Monde(val poste: PosteCat, val t: Transmitter) : MondeCat {
        var rr = 0.0
        var repos: Long? = null
        override fun connecte() = true
        override fun poste() = poste
        override fun emetSeul() = false
        override fun aprsEnEmission() = false
        override fun satellite() = SatPosition(180.0, 30.0, 1000.0, rr, 800.0, 0.0, 0.0, true)
        override fun catnum() = 44909
        override fun transpondeur() = t
        override fun sousHorizonAussi() = false
        override fun calibrationHz() = 0L
        override fun decalageTxHz() = 0L
        override fun poseDecalageTx(hz: Long) {}
        override fun decalageRxHz() = 0L
        override fun modeCw() = false
        override fun maintienDoppler() = false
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
    private val poste = FauxPoste().also { it.horloge = { t } }

    /** Range rate drifting so that the 435 MHz downlink slides by [hzParS] (receding: going down). */
    private fun rrPour(hzParS: Double, ms: Long) = hzParS * ms / 1_000.0 / 435_640_000.0 * 299_792.458

    private class Boucle(val st: StationCat, val m: Monde)

    private fun boucle(tx: Transmitter = lineaire): Boucle {
        val m = Monde(poste, tx)
        m.repos = 435_640_000L
        return Boucle(StationCat(m, horloge = { t }), m)
    }

    /** One loop round, 100 ms later, the satellite's Doppler drifting by [derive] Hz/s. */
    private suspend fun Boucle.tour(derive: Double, t0: Long) {
        m.rr = rrPour(derive, t - t0)
        st.tour(); t += 100
    }

    /** Settles: quiet rounds until the rig sits on the computed downlink. */
    private suspend fun Boucle.installe(derive: Double, t0: Long) {
        repeat(40) { tour(derive, t0) }
        assertTrue(st.etat.value.rxPilote)
    }

    private fun ecrituresDepuis(ms: Long) = poste.ecritures.count { it.first >= ms }

    @Test
    fun a_une_rotation_lente_par_clics_de_10_hz_n_est_jamais_reecrite() = runBlocking {
        val b = boucle()
        val t0 = t
        b.installe(5.0, t0)
        val debut = t
        var cadran = poste.main
        // Six seconds of slow tuning up: one 10 Hz click every 300 ms.
        repeat(60) { i ->
            if (i % 3 == 0) { poste.clic(10L); cadran += 10L }
            b.tour(5.0, t0)
            assertEquals("la molette a été ramenée en arrière à ${t - debut} ms", cadran, poste.main)
        }
        assertEquals("rien ne doit être écrit pendant la rotation", 0, ecrituresDepuis(debut))
        // Then the hands stop: still nothing before the hold delay (2 s).
        val arret = t
        repeat(15) { b.tour(5.0, t0); assertEquals(cadran, poste.main) }
        assertEquals("rien ne doit être écrit avant la fin du délai", 0, ecrituresDepuis(debut))
        assertTrue(arret > debut)
        // Taken over from the dial, then the Doppler only (5 Hz/s, downwards): never back to before the gesture.
        repeat(40) { b.tour(5.0, t0) }
        assertTrue(b.st.etat.value.rxPilote)
        assertTrue("reprise loin du cadran : ${poste.main} contre $cadran", poste.main in cadran - 40..cadran)
    }

    @Test
    fun b_une_pause_courte_au_milieu_de_la_rotation_ne_rend_pas_la_main() = runBlocking {
        val b = boucle()
        val t0 = t
        b.installe(5.0, t0)
        val debut = t
        repeat(10) { poste.clic(100L); b.tour(5.0, t0) }
        repeat(10) { b.tour(5.0, t0) }          // 1 s pause, under the 2 s delay
        repeat(10) { poste.clic(-30L); b.tour(5.0, t0) }
        val cadran = poste.main
        repeat(15) { b.tour(5.0, t0) }
        assertEquals("rien ne doit être écrit pendant le geste et la pause", 0, ecrituresDepuis(debut))
        assertEquals(cadran, poste.main)
    }

    @Test
    fun c_apres_le_delai_la_reprise_part_du_cadran_sans_retour_en_arriere() = runBlocking {
        val b = boucle()
        val t0 = t
        val derive = 9.0
        b.installe(derive, t0)
        // A fast turn, then three single clicks: the rest noted on the way lags the dial by up to 20 Hz.
        poste.clic(100L); b.tour(derive, t0)
        repeat(3) { poste.clic(10L); b.tour(derive, t0) }
        val cadran = poste.main
        val avant = poste.ecritures.size
        // Quiet: the loop takes over after 2 s, its first write lands on the dial (to the hertz, Doppler of that round aside).
        var n = 0
        while (!b.st.etat.value.rxPilote && n++ < 40) b.tour(derive, t0)
        assertTrue(b.st.etat.value.rxPilote)
        val premiere = poste.ecritures.drop(avant).firstOrNull { it.second != null }
        if (premiere != null) assertTrue("première écriture ${premiere.second} loin du cadran $cadran", abs(premiere.second!! - cadran) <= 2)
        // And the dial only follows the Doppler afterwards.
        repeat(20) { b.tour(derive, t0); assertTrue("retour en arrière : ${poste.main} contre $cadran", poste.main in cadran - 30..cadran) }
    }

    @Test
    fun d_une_lecture_ratee_ou_en_retard_pendant_le_geste_ne_fait_rien_ecrire() = runBlocking {
        val b = boucle()
        val t0 = t
        b.installe(5.0, t0)
        val debut = t
        val avantGeste = poste.main
        poste.clic(10L); b.tour(5.0, t0)
        poste.lectures += listOf(null, avantGeste, null)   // a failed read, a late one (the dial before the click), another failure
        repeat(3) { poste.clic(10L); b.tour(5.0, t0) }
        repeat(5) { poste.clic(10L); b.tour(5.0, t0) }
        val cadran = poste.main
        repeat(15) { b.tour(5.0, t0) }
        assertEquals("rien ne doit être écrit", 0, ecrituresDepuis(debut))
        repeat(20) { b.tour(5.0, t0) }
        assertTrue(b.st.etat.value.rxPilote)
        assertTrue("reprise loin du cadran : ${poste.main} contre $cadran", abs(poste.main - cadran) <= 25)
        assertTrue(poste.main > avantGeste)
    }

    @Test
    fun e_un_poste_qui_arrondit_a_10_hz_sans_operateur_reste_pilote() = runBlocking {
        for (pas in listOf(1L, 10L)) {
            poste.pas = pas; poste.ecritures.clear()
            val b = boucle()
            val t0 = t
            // A minute of a fast pass: 40 Hz/s, nobody at the rig.
            repeat(600) {
                b.tour(40.0, t0)
                assertTrue("lâché tout seul (pas de $pas Hz) à ${t - t0} ms", b.st.etat.value.rxPilote)
            }
            assertTrue("le Doppler n'a pas été suivi", poste.ecritures.size > 100)
            assertEquals(Doppler.downlink(435_640_000L, b.m.rr).toDouble(), poste.main.toDouble(), 35.0)
        }
    }

    @Test
    fun e_bis_un_clic_de_10_hz_sur_un_poste_au_hertz_est_vu_meme_a_la_relecture_d_une_ecriture() = runBlocking {
        val b = boucle()
        val t0 = t
        b.installe(40.0, t0)
        // Wait for a round that writes, then click just after the write (the next read sees write + click).
        var n = 0
        while (n++ < 20) {
            val avant = poste.ecritures.size
            b.tour(40.0, t0)
            if (poste.ecritures.size > avant) break
        }
        poste.clic(10L)
        val cadran = poste.main
        val debut = t
        b.tour(40.0, t0)
        assertTrue("le clic n'a pas été vu", !b.st.etat.value.rxPilote)
        repeat(10) { b.tour(40.0, t0) }
        assertEquals(0, ecrituresDepuis(debut))
        assertEquals(cadran, poste.main)
    }

    @Test
    fun f_en_fm_l_arrondi_au_kilohertz_ne_lache_pas_et_un_canal_change_la_main() = runBlocking {
        poste.pas = 1_000L
        poste.main = 436_795_000L; poste.sub = 145_850_000L
        val m = Monde(poste, fm)
        val st = StationCat(m, horloge = { t })
        val t0 = t
        repeat(300) {
            m.rr = rrPour(100.0, t - t0); st.tour(); t += 100
            assertTrue("FM lâchée toute seule", st.etat.value.rxPilote)
        }
        poste.clic(5_000L)
        val debut = t
        m.rr = rrPour(100.0, t - t0); st.tour(); t += 100
        assertTrue(!st.etat.value.rxPilote)
        repeat(10) { m.rr = rrPour(100.0, t - t0); st.tour(); t += 100 }
        assertEquals(0, ecrituresDepuis(debut))
    }
}

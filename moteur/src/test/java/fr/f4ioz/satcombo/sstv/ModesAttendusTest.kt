/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.sstv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A damaged VIS header mended by one bit, only when the mode obtained is one the satellite sends. Simulated: made-up
 * tones, a synthetic header; no radio, no recording.
 */
class ModesAttendusTest {

    private val fs = 48_000
    private val r36 = SstvMode.byName("Robot 36")!!
    private val pd120 = SstvMode.byName("PD 120")!!

    /** The 8 bits' tones for [vis] (LSB first, then even parity), the way the decoder reads them (Hz). */
    private fun tons(vis: Int): DoubleArray {
        val b = IntArray(8) { if (it < 7) (vis shr it) and 1 else 0 }
        b[7] = b.sum() % 2
        return DoubleArray(8) { if (b[it] == 1) 1100.0 else 1300.0 }
    }

    // ---- the table

    @Test
    fun la_table_donne_les_modes_de_l_iss_et_marque_ce_qui_est_a_verifier() {
        val iss = ModesAttendus.pour("ISS")
        assertTrue(r36 in iss); assertTrue(pd120 in iss); assertTrue(SstvMode.byName("PD 180")!! in iss)
        assertEquals("a TLE-style name is the same satellite", iss, ModesAttendus.pour("ISS (ZARYA)"))
        assertEquals(setOf(r36), ModesAttendus.pour("SAKHACUBE-CHOLBON"))
        assertTrue(ModesAttendus.pour("SO-50").isEmpty())
        assertTrue(ModesAttendus.pour("").isEmpty())
        // The older ISS series (PD 120/180) and UmKA-1 are not confirmed: said so.
        assertTrue(ModesAttendus.TABLE.first { it.modes.contains("PD 120") }.aVerifier)
        assertTrue(ModesAttendus.TABLE.first { it.satellite == "UmKA-1" }.aVerifier)
        assertFalse(ModesAttendus.TABLE.first { it.satellite == "ISS" && it.modes == listOf("Robot 36") }.aVerifier)
        // Every mode named exists.
        ModesAttendus.TABLE.flatMap { it.modes }.forEach { assertNotNull(it, SstvMode.byName(it)) }
    }

    // ---- the repair

    @Test
    fun un_bit_incertain_avec_parite_fausse_est_corrige_si_le_mode_est_attendu() {
        val f = tons(r36.vis)
        // The only one bit of Robot 36 (bit 3) heard at 1235 Hz: read as a zero, sure of nothing.
        f[3] = 1235.0
        val r = ReparationVis.repare(f, 40.0, setOf(r36))!!
        assertEquals(3, r.bitCorrige)
        assertEquals(r36.vis, r.vis)
        assertEquals(r36, r.mode)
    }

    @Test
    fun la_correction_est_refusee_si_le_mode_n_est_pas_attendu_ou_sans_liste() {
        val f = tons(r36.vis); f[3] = 1235.0
        assertNull("another satellite: refused", ReparationVis.repare(f, 40.0, setOf(pd120))!!.mode)
        assertNull("no list: nothing mended", ReparationVis.repare(f, 40.0, emptySet()))
    }

    @Test
    fun deux_bits_douteux_ou_un_entete_intact_ne_sont_pas_touches() {
        val deux = tons(r36.vis); deux[3] = 1235.0; deux[5] = 1170.0
        assertNull(ReparationVis.repare(deux, 40.0, setOf(r36)))
        assertNull("intact header: the ordinary path", ReparationVis.repare(tons(r36.vis), 40.0, setOf(r36)))
    }

    @Test
    fun un_bit_vraiment_faux_est_le_moins_sur_et_la_parite_revient() {
        // Bit 0 flipped by noise but heard at 1150 (50 Hz from the threshold, 'sure' by the old rule): parity broken.
        val f = tons(r36.vis); f[0] = 1150.0
        val r = ReparationVis.repare(f, 40.0, setOf(r36))!!
        assertEquals(0, r.bitCorrige)
        assertEquals(r36, r.mode)
    }

    @Test
    fun un_bit_flou_a_parite_juste_est_gardee_telle_que_lue_si_le_mode_est_attendu() {
        // Bit 7 (parity) read 1190: a one by the threshold, unsure, and the parity comes out right.
        val f = tons(r36.vis); f[7] = 1190.0
        val r = ReparationVis.repare(f, 40.0, setOf(r36))!!
        assertEquals(-1, r.bitCorrige)
        assertEquals(r36, r.mode)
    }

    // ---- in the decoder, on a synthetic transmission

    private fun entete(vis: Int): ShortArray = SstvEncoder.encode(r36.copy(vis = vis), IntArray(r36.width * r36.height) { 0x808080 }, fs, blocks = 30)

    /** The parity bit of Robot 36's header (bit 7) overwritten by a tone of [hz]: 30 ms from 120 + 640 + 7 x 30 ms. */
    private fun abime(pcm: ShortArray, bit: Int, hz: Double): ShortArray {
        val out = pcm.copyOf()
        val debut = ((120 + 640 + 30 * bit) * fs / 1000)
        val n = 30 * fs / 1000
        val amp = pcm.maxOf { Math.abs(it.toInt()) }.toDouble()
        for (i in 0 until n) out[debut + i] = (amp * Math.sin(2 * Math.PI * hz * i / fs)).toInt().toShort()
        return out
    }

    private class Vu(var onVis: SstvMode? = null, var repare: Triple<SstvMode?, Int, Boolean>? = null) : SstvDecoder.Listener {
        override fun onVis(mode: SstvMode) { onVis = mode }
        override fun onVisRepare(vis: Int, mode: SstvMode?, bitCorrige: Int, accepte: Boolean) { repare = Triple(mode, bitCorrige, accepte) }
    }

    private fun decode(pcm: ShortArray, attendus: Set<SstvMode>): Vu {
        val v = Vu()
        val d = SstvDecoder(fs, v).also { it.modesAttendus = attendus }
        var i = 0
        while (i < pcm.size) { val n = minOf(960, pcm.size - i); d.feed(pcm.copyOfRange(i, i + n), n); i += n }
        return v
    }

    @Test
    fun le_decodeur_repare_l_en_tete_abime_quand_le_mode_est_attendu() {
        // Robot 36's parity bit (a one: 1100 Hz) heard at 1235 Hz instead: parity broken.
        val pcm = abime(entete(r36.vis), 7, 1235.0)
        val sans = decode(pcm, emptySet())
        assertNull("without a list the damaged header is refused, as before", sans.onVis)
        val avec = decode(pcm, setOf(r36))
        assertEquals("mended and accepted", r36, avec.onVis)
        assertEquals(7, avec.repare!!.second); assertTrue(avec.repare!!.third)
    }

    @Test
    fun le_decodeur_refuse_la_reparation_si_le_mode_n_est_pas_attendu() {
        val pcm = abime(entete(r36.vis), 7, 1235.0)
        val v = decode(pcm, setOf(pd120))
        assertNull("not an expected mode: no picture started", v.onVis)
        assertFalse(v.repare!!.third)
    }

    @Test
    fun un_en_tete_intact_reste_decode_comme_avant_avec_ou_sans_liste() {
        val pcm = entete(r36.vis)
        assertEquals(r36, decode(pcm, emptySet()).onVis)
        assertEquals(r36, decode(pcm, setOf(pd120)).onVis)
    }
}

/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.domain

import fr.f4ioz.satcombo.domain.AlignementMontee.Absence
import fr.f4ioz.satcombo.domain.AlignementMontee.Decision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.PI
import kotlin.math.sin

/** The echo's pitch read in some audio, and the uplink shift it calls for: pure, nothing keyed. */
class AlignementMonteeTest {
    private val rate = 12_000

    private fun bruit(n: Int, sigma: Double = 0.05, graine: Long = 3): FloatArray { val r = Random(graine); return FloatArray(n) { (sigma * r.nextGaussian()).toFloat() } }

    /** A tone of [hz] (steady, or keyed: [on] ms of tone then [off] ms of silence) over noise. */
    private fun ton(hz: Double, secondes: Double, amp: Double = 0.3, on: Int = 0, off: Int = 0, sigma: Double = 0.05): FloatArray {
        val n = (secondes * rate).toInt(); val a = bruit(n, sigma)
        for (i in 0 until n) {
            val ms = i * 1000 / rate
            val actif = on == 0 || ms % (on + off) < on
            if (actif) a[i] += (amp * sin(2 * PI * hz * i / rate)).toFloat()
        }
        return a
    }

    @Test fun une_porteuse_est_lue_a_quelques_hertz() {
        for (hz in listOf(412.0, 700.0, 1234.5, 2100.0)) {
            val m = AlignementMontee.mesure(ton(hz, 3.0), 3 * rate, rate)
            assertNotNull("$hz", m.echo); assertEquals(hz, m.echo!!.hz, 3.0)
            assertTrue(m.echo!!.snrDb > 10)
        }
    }

    @Test fun une_note_manipulee_en_cw_est_lue_aussi() {
        val m = AlignementMontee.mesure(ton(655.0, 6.0, on = 120, off = 120), 6 * rate, rate)
        assertNotNull(m.echo); assertEquals(655.0, m.echo!!.hz, 4.0)
    }

    @Test fun du_bruit_seul_ne_donne_rien() {
        val m = AlignementMontee.mesure(bruit(4 * rate), 4 * rate, rate)
        assertNull(m.echo); assertEquals(Absence.RIEN, m.absence)
    }

    @Test fun deux_notes_qui_ne_s_accordent_pas_sont_ambigues_et_rien_n_est_propose() {
        val a = ton(500.0, 4.0); val b = ton(1100.0, 4.0)
        // Half the time one tone, half the time the other: the frames do not agree.
        val m = FloatArray(a.size) { i -> if ((i * 1000L / rate) % 800 < 400) a[i] else b[i] }
        val r = AlignementMontee.mesure(m, m.size, rate)
        assertNull(r.echo); assertEquals(Absence.AMBIGU, r.absence)
    }

    @Test fun un_audio_trop_court_ou_vide_ne_donne_rien() {
        assertNull(AlignementMontee.mesure(FloatArray(100), 100, rate).echo)
        assertNull(AlignementMontee.mesure(FloatArray(0), 0, rate).echo)
        assertNull(AlignementMontee.mesure(FloatArray(10), 10, 0).echo)
    }

    @Test fun le_taux_de_la_carte_n_importe_pas() {
        for (r in listOf(8_000, 44_100, 48_000)) {
            val n = 3 * r; val rd = Random(1)
            val a = FloatArray(n) { (0.05 * rd.nextGaussian() + 0.3 * sin(2 * PI * 800.0 * it / r)).toFloat() }
            assertEquals("$r", 800.0, AlignementMontee.mesure(a, n, r).echo!!.hz, 3.0)
        }
    }

    // ----------------------------------------------------------------------------- the shift

    @Test fun le_signe_suit_le_transpondeur_et_la_bande_de_reception() {
        // Echo 100 Hz high: a non-inverting transponder wants the uplink 100 Hz lower, an inverting one 100 Hz higher.
        assertEquals(-100L, AlignementMontee.evalue(800.0, 700.0, false, 1, 0L, 1500).deltaHz)
        assertEquals(100L, AlignementMontee.evalue(800.0, 700.0, true, 1, 0L, 1500).deltaHz)
        // Received in LSB / CW-R the audio runs the other way.
        assertEquals(100L, AlignementMontee.evalue(800.0, 700.0, false, -1, 0L, 1500).deltaHz)
        assertEquals(-100L, AlignementMontee.evalue(800.0, 700.0, true, -1, 0L, 1500).deltaHz)
        // Echo low: the reverse.
        assertEquals(60L, AlignementMontee.evalue(640.0, 700.0, false, 1, 0L, 1500).deltaHz)
    }

    @Test fun le_nouveau_decalage_part_de_celui_en_vigueur() {
        val e = AlignementMontee.evalue(760.0, 700.0, true, 1, 250L, 1500)
        assertEquals(Decision.PROPOSE, e.decision); assertEquals(60L, e.deltaHz); assertEquals(310L, e.nouveauTxHz)
    }

    @Test fun deja_aligne_sous_la_zone_morte_et_au_dessus_du_plafond_rien_n_est_propose() {
        val ok = AlignementMontee.evalue(705.0, 700.0, false, 1, 40L, 1500)
        assertEquals(Decision.DEJA_ALIGNE, ok.decision); assertEquals(40L, ok.nouveauTxHz)
        val trop = AlignementMontee.evalue(2300.0, 700.0, false, 1, 40L, 1500)
        assertEquals(Decision.DEPASSE_PLAFOND, trop.decision); assertEquals(40L, trop.nouveauTxHz)
        // The ceiling is a setting, kept inside its bounds.
        assertEquals(Decision.PROPOSE, AlignementMontee.evalue(2300.0, 700.0, false, 1, 0L, 2500).decision)
        assertEquals(200, AlignementMontee.plafond(5)); assertEquals(2500, AlignementMontee.plafond(99_999))
        assertEquals(Decision.DEPASSE_PLAFOND, AlignementMontee.evalue(1000.0, 700.0, false, 1, 0L, 10).decision)
    }

    @Test fun un_sens_ou_un_mode_inconnu_ne_propose_jamais() {
        assertEquals(Decision.INVALIDE, AlignementMontee.evalue(800.0, 700.0, null, 1, 0L, 1500).decision)
        assertEquals(Decision.INVALIDE, AlignementMontee.evalue(800.0, 700.0, false, null, 0L, 1500).decision)
        assertEquals(Decision.INVALIDE, AlignementMontee.evalue(Double.NaN, 700.0, false, 1, 0L, 1500).decision)
        assertEquals(1, AlignementMontee.signeReception("CW")); assertEquals(1, AlignementMontee.signeReception("usb"))
        assertEquals(-1, AlignementMontee.signeReception("CW-R")); assertEquals(-1, AlignementMontee.signeReception("LSB"))
        assertNull(AlignementMontee.signeReception("FM")); assertNull(AlignementMontee.signeReception(null))
    }
}

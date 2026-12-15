/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.domain

import fr.f4ioz.satcombo.station.EcartDescente
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.PI
import kotlin.math.sin

class DecalageAudioTest {

    /** The frequency of a pure tone between samples [de] and [a], by counting its rising zero crossings. */
    private fun frequence(x: FloatArray, de: Int, a: Int, cadence: Double): Double {
        var n = 0; var premier = -1; var dernier = -1
        for (i in de + 1 until a) if (x[i - 1] < 0f && x[i] >= 0f) { if (premier < 0) premier = i; dernier = i; n++ }
        return (n - 1) * cadence / (dernier - premier)
    }

    @Test
    fun une_marche_est_retiree_du_son() {
        val c = 12_000.0
        // A 1000 Hz tone; from 1 s on, the "rig" moved it to 970 Hz (a 30 Hz step).
        var ph = 0.0
        val x = FloatArray(24_000) { i -> val f = if (i < 12_000) 1000.0 else 970.0; val v = sin(ph).toFloat(); ph += 2 * PI * f / c; v }
        val y = DecalageAudio.applique(x, c, 5_000L) { t -> if (t >= 6_000L) 30.0 else 0.0 }
        assertEquals(1000.0, frequence(y, 1_000, 11_000, c), 0.5)
        assertEquals(1000.0, frequence(y, 13_000, 23_000, c), 0.5)
    }

    @Test
    fun sans_decalage_le_son_est_rendu_tel_quel() {
        val x = FloatArray(1000) { sin(it * 0.3).toFloat() }
        assertSame(x, DecalageAudio.applique(x, 12_000.0, 0L) { null })
        assertSame(x, DecalageAudio.applique(x, 12_000.0, 0L) { 0.2 })
    }

    @Test
    fun l_ecart_suit_les_ecritures_et_la_pente() {
        val e = EcartDescente()
        assertNull(e.ecartHz(1_000L))
        // Ideal 435 640 000 at t=1000 moving −40 Hz/s, USB (audio against the dial).
        e.ancre(1_000L, 435_640_000.0, -40.0, -1)
        e.ecrit(1_000L, 435_639_990L)
        // Written 10 Hz below the ideal: the audio is 10 Hz high, take 10 off.
        assertEquals(-10.0, e.ecartHz(1_000L)!!, 1e-6)
        // 0.5 s later the ideal fell 20 Hz: the dial is now 10 Hz above, add 10.
        assertEquals(10.0, e.ecartHz(1_500L)!!, 1e-6)
        assertNull("too long without a round", e.ecartHz(1_000L + EcartDescente.TROU_MAX_MS + 1))
        e.oublie()
        assertNull(e.ecartHz(1_500L))
    }

    @Test
    fun chaque_ecriture_a_sa_ligne_a_cote_du_journal() {
        val d = File(System.getProperty("java.io.tmpdir"), "satme-ecritures-" + System.nanoTime()).apply { mkdirs() }
        try {
            val j = JournalDoppler(d)
            fun ech(t: Long, el: Double) = JournalDoppler.Echantillon(t, 10.0, el, 1500.0, -3.0, 435_640_000L, 145_965_000L, null, null, null)
            // No pass open: dropped.
            j.ecritures(listOf(JournalDoppler.Ecriture(1L, 1L, null, null, null, null)))
            j.tic(true, "RS-44", 44909, ech(1_797_016_918_779L, 10.0))
            j.ecritures(listOf(JournalDoppler.Ecriture(1_797_016_918_900L, 435_644_360L, 435_644_351.5, -34.2, 300L, 145_990_000L),
                JournalDoppler.Ecriture(1_797_016_919_150L, 435_644_352L, null, null, null, null)))
            val f = d.listFiles()!!.single { it.name.startsWith("ecritures-") }
            assertEquals("ecritures-" + j.enCours!!.name.removePrefix("doppler-"), f.name)
            val l = f.readLines()
            assertEquals(JournalDoppler.ENTETE_ECRITURES, l[0])
            assertEquals("2026-12-11T19:21:58.900Z,1797016918900,435644360,435644351.5,8.5,-34.20,300,145990000", l[1])
            assertEquals("2026-12-11T19:21:59.150Z,1797016919150,435644352,,,,,", l[2])
            assertTrue("not listed as a pass", JournalDoppler.liste(d).none { it.name.startsWith("ecritures-") })
        } finally { d.deleteRecursively() }
    }
}

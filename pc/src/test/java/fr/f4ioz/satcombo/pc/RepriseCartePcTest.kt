/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.plateforme.StockageMemoire
import fr.f4ioz.satcombo.sdr.Dsp
import fr.f4ioz.satcombo.sstv.SstvMeta
import fr.f4ioz.satcombo.sstv.SstvMode
import fr.f4ioz.satcombo.sstv.SstvTestSignal
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * D4 (QO-100, 27/12/2026): the main decoder fed by the receiver through the card (the Son tab's source is the receiver)
 * never had its pictures decoded again from the IQ kept — the reprise was told of a picture only when its source was
 * the receiver directly. Now through the card that is the receiver too; through a real sound card, never. Receive only.
 */
class RepriseCartePcTest {

    private val dossier = File(System.getProperty("java.io.tmpdir"), "satme-reprisecarte-" + System.nanoTime()).apply { mkdirs() }
    @After fun fin() { dossier.deleteRecursively() }

    private var t = 1_800_000_000_000L
    private val rate = Dsp.AUDIO_RATE
    private val robot = SstvMode.byName("Robot 36")!!

    private class Espion : SstvPc.Reprise {
        val debuts = ArrayList<Long>()
        val fins = ArrayList<String?>()
        override fun debut(debutMs: Long) { debuts += debutMs }
        override fun fin(nom: String?, shot: SstvMeta.SstvShot?, mode: SstvMode, correctionHz: Double, ppm: Double) { fins += nom }
        override fun annule() {}
    }

    private fun recoit(carteEstLaCle: Boolean): Espion {
        val st = StockageMemoire()
        st.edit().putString("pc_sstv_source", SstvPc.CARTE).apply()
        val s = SstvPc(st, File(dossier, "c$carteEstLaCle"), { SstvPc.Contexte(SstvPc.QO100, "JN18", "F4XYZ") }, { t })
        s.satelliteDe = { SstvPc.QO100 }
        s.carteEstLaCle = { carteEstLaCle }
        val e = Espion()
        s.reprise = e
        val img = IntArray(robot.width * robot.height) { i -> val v = (i % robot.width) * 255 / robot.width; (0xFF shl 24) or (v shl 16) or (v shl 8) or v }
        val pcm = SstvTestSignal.encode(robot, img, rate) + ShortArray(rate)
        val b = ShortArray(1024)
        var i = 0
        while (i < pcm.size) {
            val n = minOf(b.size, pcm.size - i); System.arraycopy(pcm, i, b, 0, n)
            s.ecouteCarte(b, n, rate)
            i += n; t += n * 1000L / rate
        }
        assertEquals(SstvPc.CARTE, s.sourceActive)
        return e
    }

    @Test fun `the card that is the receiver - its picture's IQ kept and decoded again`() {
        val e = recoit(carteEstLaCle = true)
        println("carte = récepteur : débuts ${e.debuts}, fins ${e.fins}")
        assertEquals(1, e.debuts.size)
        assertEquals(1, e.fins.size)
        assertNotNull(e.fins.single())
    }

    @Test fun `a real sound card - nothing kept, nothing decoded again`() {
        val e = recoit(carteEstLaCle = false)
        assertTrue(e.debuts.isEmpty())
    }
}

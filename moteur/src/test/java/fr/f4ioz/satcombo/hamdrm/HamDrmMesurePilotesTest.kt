/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.hamdrm

import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.log10
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Measures on the real recordings what the sender must reproduce: the phase
 * of each time reference, and the power of every kind of pilot against the
 * data cells of the same carrier (boosted edge pilots or not). Skipped when
 * the recordings are absent. The table of [TablesHamDrm] is checked against it.
 */
class HamDrmMesurePilotesTest {

    private fun dossier(): File {
        val v = System.getenv("HAMDRM_WAV")
        return if (!v.isNullOrBlank()) File(v) else File(System.getProperty("user.home"), "lecture-autres/hamdrm-donnees/youtube")
    }

    class Mesure(val phases: Map<Int, Int>, val coherence: Map<Int, Double>, val gainDb: Map<Int, Double>, val freqDb: Map<Int, Double>, val tempsDb: Double, val facDb: Double)

    /** Measures one block of sound (12 kHz), by the receiver's probe. */
    fun mesure(son: FloatArray): Mesure? {
        var m: Mesure? = null
        RecepteurHamDrm.sonde = { p ->
            val mode = p.mode; val kr = p.porteuses
            val nt = p.n / 15
            val fac = TablesHamDrm.cellulesFac(mode).toHashSet()
            fun estData(s: Int, k: Int) = k != 0 && mode.phaseFreq(k) < 0 && !(s == 0 && k in mode.pilotesTemps) &&
                !mode.estGain(s, k, kr.first, kr.last) && (s to k) !in fac
            fun p2(s: Int, k: Int) = p.brut(s, k).let { (it[0] * it[0] + it[1] * it[1]).toDouble() }
            fun data(k: Int): Double { var a = 0.0; var n = 0; for (s in 0 until p.n) if (estData(s % 15, k)) { a += p2(s, k); n++ }; return a / maxOf(1, n) }
            val phases = HashMap<Int, Int>(); val coh = HashMap<Int, Double>()
            for (k in mode.pilotesTemps) {
                var r = 0.0; var i = 0.0; var a = 0.0
                for (t in 0 until nt) { val e = p.egalise(15 * t, k); r += e[0]; i += e[1]; a += sqrt((e[0] * e[0] + e[1] * e[1]).toDouble()) }
                phases[k] = Math.floorMod((atan2(i, r) / (2 * PI) * 1024).roundToInt(), 1024)
                coh[k] = sqrt(r * r + i * i) / (a + 1e-12)
            }
            val gain = HashMap<Int, Double>()
            for (k in kr) {
                var a = 0.0; var n = 0
                for (s in 0 until p.n) if (mode.estGain(s % 15, k, kr.first, kr.last)) { a += p2(s, k); n++ }
                if (n > 0) gain[k] = 10 * log10(a / n / data(k))
            }
            val freq = mode.pilotesFreq.associateWith { k ->
                var a = 0.0; for (s in 0 until p.n) a += p2(s, k)
                10 * log10(a / p.n / ((data(k - 1) + data(k + 1)) / 2))
            }
            var tr = 0.0; var tn = 0
            for (k in mode.pilotesTemps) { var a = 0.0; for (t in 0 until nt) a += p2(15 * t, k); tr += a / nt / data(k); tn++ }
            var fr = 0.0; var fn = 0
            for ((s, k) in fac) { var a = 0.0; for (t in 0 until nt) a += p2(15 * t + s, k); fr += a / nt / data(k); fn++ }
            m = Mesure(phases, coh, gain, freq, 10 * log10(tr / tn), 10 * log10(fr / fn))
        }
        try { RecepteurHamDrm.analyse(son, 12000) } finally { RecepteurHamDrm.sonde = null }
        return m
    }

    @Test fun `pilotes des enregistrements reels`() {
        val fichiers = listOf("bRqvrdQeC8Q.wav" to ModeHamDrm.A, "Y_c8Q-PmE04.wav" to ModeHamDrm.B)
        assumeTrue(fichiers.any { File(dossier(), it.first).isFile })
        for ((nom, mode) in fichiers) {
            val f = File(dossier(), nom)
            if (!f.isFile) continue
            val son = HamDrmBancTest().lit12k(f)!!.let { it.copyOfRange(0, minOf(it.size, 60 * 12000)) }
            val m = mesure(son)!!
            println("HAMDRM-PILOTES $nom mode $mode")
            println("  temps (porteuse: phase mesurée / table, cohérence) : " + mode.pilotesTemps.joinToString { k ->
                "$k: ${m.phases[k]}/${TablesHamDrm.phaseTemps(mode, k)} (%.2f)".format(m.coherence[k]) })
            println("  gain, dB au-dessus des données de la porteuse : " + m.gainDb.entries.sortedBy { it.key }.joinToString { "%d:%.1f".format(it.key, it.value) })
            println("  fréquence : " + m.freqDb.entries.joinToString { "%d:%.1f".format(it.key, it.value) } +
                "   temps : %.1f dB   FAC : %.1f dB".format(m.tempsDb, m.facDb))
            for (k in mode.pilotesTemps) {
                if (m.coherence[k]!! < 0.8) continue
                val d = Math.floorMod(m.phases[k]!! - TablesHamDrm.phaseTemps(mode, k) + 512, 1024) - 512
                assertTrue("$nom porteuse $k : écart de phase $d/1024", kotlin.math.abs(d) < 40)
            }
        }
    }
}

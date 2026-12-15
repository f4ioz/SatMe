/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.telemesure.AssemblageSsdv
import fr.f4ioz.satcombo.telemesure.CalageTlm
import fr.f4ioz.satcombo.telemesure.LectureWav
import fr.f4ioz.satcombo.telemesure.RecepteurGenesis
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Bench, off by default: a recording (WAV, SATME_BANC_WAV) replayed through the GENESIS receiver without and with the
 * automatic tuning (the tuning's move is imitated by shifting the audio), frames counted. Nothing is written.
 */
class BancCalageWavTest {
    private val taps = 129
    private val hilbert = DoubleArray(taps) { n -> val m = n - taps / 2; if (m % 2 == 0) 0.0 else 2.0 / (PI * m) * (0.54 + 0.46 * cos(2 * PI * m / taps)) }

    private fun rejoue(pcm: ShortArray, rate: Int, calage: Boolean): String {
        var t = 0L
        val asm = AssemblageSsdv(null) { t }
        val r = RecepteurGenesis(null, asm) { t }
        r.contexte = { RecepteurGenesis.Contexte("HADES-SA", 99999, enVue = true) }
        val k = CalageTlm(CalageTlm.plafondPour("genesis"))
        var decal = 0.0 // Hz the receiver went up: the audio goes down
        var phase = 0.0
        var vus = 0
        val bloc = 2048
        val x = DoubleArray(pcm.size) { pcm[it] / 32768.0 }
        val sortie = ShortArray(pcm.size)
        var prochainPas = 0L
        var i = 0
        val temps = StringBuilder()
        while (i < pcm.size) {
            val n = minOf(bloc, pcm.size - i)
            for (j in i until i + n) {
                var re = 0.0; var im = 0.0
                if (calage && decal != 0.0) {
                    // analytic signal (delay taps/2), shifted down by decal
                    for (q in 0 until taps) { val idx = j - q; if (idx >= 0) im += hilbert[q] * x[idx] }
                    re = x[maxOf(0, j - taps / 2)]
                    phase += 2 * PI * decal / rate
                    sortie[j] = ((re * cos(phase) + im * sin(phase)) * 32768.0).toInt().coerceIn(-32768, 32767).toShort()
                } else sortie[j] = pcm[j]
            }
            t = (i + n).toLong() * 1000 / rate
            r.traite(sortie.copyOfRange(i, i + n), n, rate)
            val e = r.etat
            if (calage) {
                if (e.trames + e.ssdv > vus && e.presence) { vus = e.trames + e.ssdv; k.mesure(e.centreHz - 1650.0 + decal * 0.0, t) }
                if (t >= prochainPas) { prochainPas = t + 1000; val d = k.pas(t, e.presence); decal += d }
            }
            if ((i / rate) % 60 == 0 && (i % rate) < bloc) temps.append(" t=${i / rate}s:c=${e.centreHz.toInt()}/snr=${e.snrDb.toInt()}")
            i += n
        }
        val e = r.etat
        return "calage=$calage trames=${e.trames} crcFaux=${e.crcFaux} ssdv=${e.ssdv} voix=${e.voix} syncs=${e.syncs} decalFinal=${decal.toInt()}Hz | $temps"
    }

    @Test fun banc() {
        val f = System.getenv("SATME_BANC_WAV")?.let { File(it) }
        assumeTrue("SATME_BANC_WAV absent", f != null && f.isFile)
        val (pcm, rate) = LectureWav.lis(f!!.readBytes())!!
        println("BANC " + rejoue(pcm, rate, false))
        println("BANC " + rejoue(pcm, rate, true))
    }
}

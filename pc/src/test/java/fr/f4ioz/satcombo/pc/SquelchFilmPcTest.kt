/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class SquelchFilmPcTest {
    private fun rms(a: ShortArray, de: Int, vers: Int): Double { var s = 0.0; for (i in de until vers) s += a[i].toDouble() * a[i]; return Math.sqrt(s / (vers - de).coerceAtLeast(1)) }
    private fun db(x: Double) = 20 * Math.log10(x.coerceAtLeast(1e-9))

    @Test fun lePouffleFmFondEtLaVoixResteIntacte() {
        val rate = 24_000; val r = java.util.Random(7)
        // 12 s: broadband hiss all along (large, flat), a "voice" from 3 to 5 s (a 140 Hz harmonic series, syllables at 4 Hz), an FT4-like tone burst from 8 to 10 s.
        val x = ShortArray(12 * rate) { i ->
            val t = i / rate.toDouble()
            var v = r.nextGaussian() * 2500
            if (t in 3.0..5.0) { val env = 0.4 + 0.6 * Math.abs(Math.sin(2 * PI4 * t)); for (h in 1..12) v += env * 5000.0 / h * Math.sin(2 * Math.PI * 140 * h * t) }
            if (t in 8.0..10.0) v += 6000 * Math.sin(2 * Math.PI * 1500 * t)
            v.toInt().coerceIn(-32768, 32767).toShort()
        }
        val y = SquelchFilmPc.attenue(x, rate, 1f)
        // The silences (after the fades): at least 30 dB less; the voice and the tones whole (within 1 dB).
        for ((a, b) in listOf(0.5 to 2.5, 5.6 to 7.5, 10.6 to 11.8)) {
            val av = db(rms(x, (a * rate).toInt(), (b * rate).toInt())); val ap = db(rms(y, (a * rate).toInt(), (b * rate).toInt()))
            assertTrue("silence $a-$b : $av -> $ap dB", av - ap >= 30.0)
        }
        for ((a, b) in listOf(3.2 to 4.8, 8.2 to 9.8)) {
            val av = db(rms(x, (a * rate).toInt(), (b * rate).toInt())); val ap = db(rms(y, (a * rate).toInt(), (b * rate).toInt()))
            assertTrue("voix $a-$b : $av -> $ap dB", av - ap < 1.0)
        }
        // 50 %: the hiss halved (6 dB), not silenced.
        val m = SquelchFilmPc.attenue(x, rate, 0.5f)
        val d = db(rms(x, rate, 2 * rate)) - db(rms(m, rate, 2 * rate))
        assertTrue("moitie $d", d in 5.0..7.0)
        // Nothing asked: the very same sound.
        assertTrue(SquelchFilmPc.attenue(x, rate, 0f) === x)
    }

    private val PI4 = Math.PI * 2

    /** A real recording (the ISS pass of 17:43): numbers for the hiss and the voice, run only where the file is. */
    @Test fun surUnVraiEnregistrement() {
        val f = File(System.getProperty("user.home"), ".satme/enregistrements/SatMe_ISS_20261116_164351Z.wav")
        assumeTrue("enregistrement absent", f.isFile)
        val (pcm, rate) = fr.f4ioz.satcombo.sstv.SstvSon.litWav(f) ?: return
        val act = File(f.parentFile, f.name.removeSuffix(".wav") + ".activite").readText().lines().mapNotNull { l -> l.trim().split(Regex("\\s+")).takeIf { it.size == 2 }?.let { it[0].toLong() to it[1].toLong() } }
        val y = SquelchFilmPc.attenue(pcm, rate, 1f)
        fun dans(ms: Long) = act.any { ms >= it.first - 1500 && ms <= it.second + 1500 }
        // Seconds far from any activity: the reduction of each (dB); the median is the hiss's (the few seconds where something real, that the
        // level detector missed, is heard stay open and are not hiss). Seconds inside an activity: the voice's level kept.
        val baisses = ArrayList<Double>(); var voix = 0.0; var voixAp = 0.0; var nV = 0
        for (s in 0 until pcm.size / rate - 1) {
            val a = s * rate; val b = a + rate
            val actif = act.any { s * 1000L < it.second && (s + 1) * 1000L > it.first }
            if (!dans(s * 1000L) && !dans((s + 1) * 1000L)) baisses += db(rms(pcm, a, b)) - db(rms(y, a, b))
            else if (actif) { voix += rms(pcm, a, b); voixAp += rms(y, a, b); nV++ }
        }
        baisses.sort()
        val mediane = baisses[baisses.size / 2]; val fermes = baisses.count { it >= 30.0 } * 100.0 / baisses.size
        System.err.println("SQUELCH reel : ${baisses.size} s de silences : mediane ${"%.1f".format(mediane)} dB de moins, ${"%.0f".format(fermes)} % des secondes baissees d'au moins 30 dB ; activite $nV s : ${"%.2f".format(db(voix / nV) - db(voixAp / nV))} dB perdus")
        assertTrue("mediane $mediane", mediane >= 30.0)
        assertTrue("fermes $fermes %", fermes >= 85.0)
        assertTrue("activite : " + (db(voix / nV) - db(voixAp / nV)), db(voix / nV) - db(voixAp / nV) < 1.0)
    }

    /**
     * Olivier's film: a stretch where voice is most of the time and the hiss only a part. The noise template of that stretch alone must not
     * be the voice's (a median would be): its decisions agree with those made on the whole recording.
     */
    @Test fun unExtraitSurtoutVocalDecideCommeLEnregistrementEntier() {
        val f = File(System.getProperty("user.home"), ".satme/enregistrements/SatMe_ISS_20261116_164351Z.wav")
        assumeTrue("enregistrement absent", f.isFile)
        val (pcm, rate) = fr.f4ioz.satcombo.sstv.SstvSon.litWav(f) ?: return
        val act = File(f.parentFile, f.name.removeSuffix(".wav") + ".activite").readText().lines().mapNotNull { l -> l.trim().split(Regex("\\s+")).takeIf { it.size == 2 }?.let { it[0].toLong() to it[1].toLong() } }
        // The 70 s with the most activity.
        val debut = (0 until pcm.size / rate - 70).maxByOrNull { s -> act.sumOf { (minOf(it.second, (s + 70) * 1000L) - maxOf(it.first, s * 1000L)).coerceAtLeast(0L) } }!!
        val n = SquelchFilmPc.fenetre(rate)
        val a = debut * rate; val extrait = pcm.copyOfRange(a, a + 70 * rate)
        val entier = SquelchFilmPc.masque(pcm, rate); val local = SquelchFilmPc.masque(extrait, rate)
        val w0 = a / n
        var accord = 0; var bruitEntier = 0; var bruitLocal = 0
        for (w in local.indices) { val e = entier[w0 + w]; if (e == local[w]) accord++; if (!e) bruitEntier++; if (!local[w]) bruitLocal++ }
        System.err.println("SQUELCH extrait vocal : $debut s, accord ${"%.1f".format(100.0 * accord / local.size)} %, bruit ferme : entier $bruitEntier / local $bruitLocal sur ${local.size} fenetres")
        assertTrue("accord ${100.0 * accord / local.size} %", accord >= 0.93 * local.size)
        // The hiss of the stretch is closed (the template is its own): at least 90 % of what the whole recording closes there.
        assertTrue("bruit local $bruitLocal / entier $bruitEntier", bruitEntier == 0 || bruitLocal >= 0.9 * bruitEntier)
    }
}

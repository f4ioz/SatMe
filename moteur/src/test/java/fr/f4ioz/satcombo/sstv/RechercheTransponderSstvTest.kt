/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.sstv

import fr.f4ioz.satcombo.domain.Qo100
import fr.f4ioz.satcombo.sdr.Dsp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * « Tout le transpondeur », on synthetic IQ at the receiver's own rate
 * (1 058 400 S/s, the PLL on the dial): a picture 45 kHz up in the digital
 * band is found and confirmed; the beacons (CW low and high, the middle
 * one's BPSK, the multimedia one) are never taken for one, excluded or not;
 * noise alone gives nothing.
 */
class RechercheTransponderSstvTest {

    private val fs = Dsp.RTL_RATE.toDouble()

    /**
     * The transponder as the receiver gives it, made a block at a time
     * (never all in memory): noise, then each station added.
     */
    private class Bande(val fs: Double, val pllHz: Long, seed: Long) {
        val rnd = java.util.Random(seed)
        val sigma = 0.01
        private val n0 = 2 * sigma * sigma / fs
        /** Amplitude of a signal [snrDb] over the noise in 2.5 kHz. */
        fun amplitude(snrDb: Double) = sqrt(10.0.pow(snrDb / 10) * n0 * 2500)
        private val stations = ArrayList<(Long, FloatArray, FloatArray, Int) -> Unit>()

        /** A tone at [hz] (sky) whose amplitude at sample k is [a] (from its phase so far). */
        private fun ton(hz: Double, a: (Long) -> Double) {
            val w = 2 * PI * (hz - pllHz) / fs
            val wr = cos(w); val wi = sin(w)
            var cr = 1.0; var ci = 0.0
            stations += { k0, i, q, m ->
                for (j in 0 until m) {
                    val v = a(k0 + j)
                    if (v != 0.0) { i[j] += (v * cr).toFloat(); q[j] += (v * ci).toFloat() }
                    val nr = cr * wr - ci * wi; ci = cr * wi + ci * wr; cr = nr
                }
                val g = 1.0 / sqrt(cr * cr + ci * ci); cr *= g; ci *= g
            }
        }

        /** A CW beacon: its call keyed over and over at [wpm], 4 ms edges. */
        fun cw(hz: Double, snrDb: Double, wpm: Int = 20) {
            val motif = "1110101110100010111010100011101011101110001110111011100011101010001110111000101011100000001110101000000".map { it == '1' }
            val point = 1.2 / wpm * fs
            val a = amplitude(snrDb)
            val rampe = 0.004 * fs
            ton(hz) { k ->
                val u = (k / point).toLong()
                if (!motif[(u % motif.size).toInt()]) 0.0 else {
                    val dans = k - u * point
                    val debut = u == 0L || !motif[((u - 1) % motif.size).toInt()]
                    val fin = !motif[((u + 1) % motif.size).toInt()]
                    a * minOf(1.0, if (debut) dans / rampe else 1.0, if (fin) (point - dans) / rampe else 1.0)
                }
            }
        }

        /** BPSK at [baud] (the middle beacon's 400), a cosine through each reversal. */
        fun bpsk(hz: Double, snrDb: Double, baud: Double) {
            val a = amplitude(snrDb)
            val parSym = fs / baud
            val r = java.util.Random(rnd.nextLong())
            val signes = IntArray(200_000); var s = 1
            val inv = BooleanArray(signes.size) { r.nextBoolean() }
            for (j in signes.indices) { signes[j] = s; if (inv[j]) s = -s }
            ton(hz) { k ->
                val x = k / parSym; val j = x.toInt().coerceAtMost(signes.size - 1); val f = x - j
                a * if (inv[j]) signes[j] * cos(PI * f) else signes[j].toDouble()
            }
        }

        /** SSTV pictures one after another, USB, the suppressed carrier at [hz] (sky). */
        fun sstv(hz: Double, snrDb: Double, mode: SstvMode, dureeS: Double) {
            val ra = 11_025.0
            val img = IntArray(mode.width * mode.height) { k -> val x = k % mode.width; val y = k / mode.width; (0xff shl 24) or ((x * 255 / mode.width) shl 16) or ((y * 255 / mode.height) shl 8) or ((x xor y) and 0xff) }
            val audio = FloatArray((dureeS * ra).toInt() + 8)
            var k = 0
            while (k < audio.size) {
                val pcm = SstvEncoder.encode(mode, img, ra.toInt())
                for (s in pcm) { if (k >= audio.size) break; audio[k++] = s / 26000f }
                k += ra.toInt() / 2
            }
            // The upper side alone: a complex band-pass 150..3150 Hz.
            val lp = Dsp.lowPass(127, 1500.0, ra)
            val hr = DoubleArray(lp.size) { lp[it] * cos(2 * PI * 1650.0 * it / ra) }
            val hi = DoubleArray(lp.size) { lp[it] * sin(2 * PI * 1650.0 * it / ra) }
            val ar = FloatArray(audio.size); val ai = FloatArray(audio.size)
            for (x in audio.indices) {
                var r = 0.0; var m = 0.0
                for (j in lp.indices) { val y = x - j; if (y < 0) break; r += hr[j] * audio[y]; m += hi[j] * audio[y] }
                ar[x] = r.toFloat(); ai[x] = m.toFloat()
            }
            val g = amplitude(snrDb) * sqrt(2.0)
            val w = 2 * PI * (hz - pllHz) / fs
            val wr = cos(w); val wi = sin(w)
            var cr = 1.0; var ci = 0.0
            fun cubique(v: FloatArray, x: Double): Double {
                val b = x.toInt(); val f = x - b
                fun at(j: Int) = v[j.coerceIn(0, v.size - 1)].toDouble()
                val p0 = at(b - 1); val p1 = at(b); val p2 = at(b + 1); val p3 = at(b + 2)
                return 0.5 * (2 * p1 + (-p0 + p2) * f + (2 * p0 - 5 * p1 + 4 * p2 - p3) * f * f + (-p0 + 3 * p1 - 3 * p2 + p3) * f * f * f)
            }
            stations += { k0, i, q, m ->
                for (j in 0 until m) {
                    val x = (k0 + j) * ra / fs
                    val r = cubique(ar, x) * g; val u = cubique(ai, x) * g
                    i[j] += (r * cr - u * ci).toFloat(); q[j] += (r * ci + u * cr).toFloat()
                    val nr = cr * wr - ci * wi; ci = cr * wi + ci * wr; cr = nr
                }
                val n = 1.0 / sqrt(cr * cr + ci * ci); cr *= n; ci *= n
            }
        }

        /** The block of [m] samples from [k0]. */
        fun bloc(k0: Long, i: FloatArray, q: FloatArray, m: Int) {
            for (j in 0 until m) { i[j] = (sigma * rnd.nextGaussian()).toFloat(); q[j] = (sigma * rnd.nextGaussian()).toFloat() }
            for (s in stations) s(k0, i, q, m)
        }
    }

    /** One search a second over [b] for [dureeS] s, as SatMe-PC runs it; each second's result, and its cost (ms of the search's thread a second). */
    private fun recherche(b: Bande, dureeS: Double, interdites: List<ClosedFloatingPointRange<Double>> = RechercheTransponderSstv.interdites()):
        Pair<List<RechercheLargeSstv.Trouvaille?>, Double> {
        val d = RechercheTransponderSstv.decimateur(fs)
        val r = RechercheTransponderSstv(d.cadence, d::gain)
        val dial = (RechercheTransponderSstv.CENTRE_HZ - b.pllHz).toDouble()
        val bloc = 16_384
        val i = FloatArray(bloc); val q = FloatArray(bloc)
        val oi = FloatArray(bloc / d.facteur + 1); val oq = FloatArray(bloc / d.facteur + 1)
        val out = ArrayList<RechercheLargeSstv.Trouvaille?>()
        var k = 0L; var seconde = 1; var pire = 0.0
        val n = (dureeS * fs).toLong()
        while (k < n) {
            val c = minOf(bloc.toLong(), n - k).toInt()
            b.bloc(k, i, q, c)
            val m = d.pousse(i, q, null, null, c, dial, 1, oi, oq)
            k += c
            val t0 = System.nanoTime()
            r.ajoute(oi, oq, m)
            if (k >= seconde * fs) {
                seconde++
                out += r.cherche(interdites)
            }
            pire += (System.nanoTime() - t0) / 1e6
        }
        return out to pire / dureeS
    }

    private fun confirme(l: List<RechercheLargeSstv.Trouvaille?>): RechercheLargeSstv.Trouvaille? {
        val c = RechercheLargeSstv.Confirmation(seuilHz = 0.0)
        return l.firstNotNullOfOrNull { c.observe(it) }
    }

    private fun texte(l: List<RechercheLargeSstv.Trouvaille?>) =
        l.map { it?.let { t -> "%.3f %s %d".format((RechercheTransponderSstv.CENTRE_HZ + t.decalageHz) / 1e6, t.mode, t.tops) } ?: "—" }

    /** The beacons as they are: CW low and high, BPSK 400 in the middle, the multimedia one (fast PSK). */
    private fun balises(b: Bande) {
        b.cw(Qo100.BALISE_BASSE_HZ.toDouble(), 25.0)
        b.bpsk(Qo100.BALISE_MEDIANE_HZ.toDouble(), 25.0, 400.0)
        b.bpsk(Qo100.BALISE_MULTIMEDIA_HZ.toDouble(), 20.0, 2_400.0)
        b.cw(Qo100.BALISE_HAUTE_HZ.toDouble(), 25.0, wpm = 16)
    }

    @Test fun `a picture 45 kHz up from the dial, in the digital band, is found among the beacons`() {
        val dial = 10_489_550_000L
        val b = Bande(fs, dial, 1)
        balises(b)
        val sstv = dial + 45_000L
        b.sstv(sstv.toDouble(), 12.0, SstvMode.byName("Martin M1")!!, 12.0)
        val (l, pire) = recherche(b, 12.0)
        println("SSTV +45 kHz : " + texte(l) + " ; %.0f ms de calcul par seconde".format(pire))
        val t = confirme(l)
        assertNotNull(t)
        val vu = RechercheTransponderSstv.CENTRE_HZ + t!!.decalageHz
        assertEquals(sstv.toDouble(), vu, 60.0)
        assertEquals("Martin M1", t.mode)
        assertEquals("numérique ≤ 2,7 kHz", RechercheTransponderSstv.zone(Math.round(vu)))
        assertTrue(RechercheTransponderSstv.loin(vu, dial.toDouble()))
        // Nothing else, ever.
        assertTrue(l.filterNotNull().all { Math.abs(RechercheTransponderSstv.CENTRE_HZ + it.decalageHz - sstv) < 100.0 })
    }

    @Test fun `another mode at the other end of the transponder, the dial low`() {
        val dial = 10_489_560_000L
        val b = Bande(fs, dial, 2)
        balises(b)
        val sstv = 10_489_940_000L
        b.sstv(sstv.toDouble(), 10.0, SstvMode.byName("Scottie S1")!!, 12.0)
        val (l, _) = recherche(b, 12.0)
        println("Scottie S1 à 10 489,940 : " + texte(l))
        val t = confirme(l)
        assertNotNull(t)
        assertEquals(sstv.toDouble(), RechercheTransponderSstv.CENTRE_HZ + t!!.decalageHz, 60.0)
        assertEquals("Scottie S1", t.mode)
        assertEquals("mixte (concours dès 870)", RechercheTransponderSstv.zone(sstv))
        // The band plan's own names, as the QO-100 analyser shows them (10 489,625: 27/12/2026, said « bande numérique »).
        assertEquals("numérique ≤ 2,7 kHz", RechercheTransponderSstv.zone(10_489_625_101L))
        assertEquals("BLU", RechercheTransponderSstv.zone(10_489_700_000L))
        assertEquals("hors transpondeur", RechercheTransponderSstv.zone(10_490_100_000L))
    }

    @Test fun `the beacons are never taken for a picture, even when not excluded`() {
        for ((graine, dial) in listOf(3L to 10_489_600_000L, 4L to 10_489_900_000L)) {
            for (exclues in listOf(true, false)) {
                val b = Bande(fs, dial, graine)
                balises(b)
                val (l, _) = recherche(b, 10.0, if (exclues) RechercheTransponderSstv.interdites() else emptyList())
                println("balises seules ($graine, exclues $exclues) : " + texte(l))
                assertTrue("$graine $exclues : $l", l.all { it == null })
            }
        }
    }

    @Test fun `noise alone gives nothing`() {
        val b = Bande(fs, 10_489_750_000L, 5)
        val (l, pire) = recherche(b, 10.0)
        println("bruit seul : " + texte(l) + " ; %.0f ms de calcul par seconde".format(pire))
        assertTrue(l.all { it == null })
        assertNull(confirme(l))
    }

    @Test fun `the excluded places are the beacons and the CW segment`() {
        val ex = RechercheTransponderSstv.EXCLUES_HZ
        assertTrue(ex.any { Qo100.BALISE_BASSE_HZ in it })
        assertTrue(ex.any { 10_489_520_000L in it })
        assertTrue(ex.any { Qo100.BALISE_MEDIANE_HZ in it })
        assertTrue(ex.any { Qo100.BALISE_MULTIMEDIA_HZ in it })
        assertTrue(ex.any { Qo100.BALISE_HAUTE_HZ - 1 in it })
        assertTrue(ex.none { 10_489_595_000L in it || 10_489_900_000L in it })
        // A picture whose tones would reach a beacon is left out; one well inside a segment is not.
        val i = RechercheTransponderSstv.interdites()
        val c = RechercheTransponderSstv.CENTRE_HZ
        assertTrue(SignatureSstv.touche(i, (Qo100.BALISE_MEDIANE_HZ - 5_000L + 300L - c).toDouble()))
        assertTrue(!SignatureSstv.touche(i, (10_489_595_000L + 1_200L - c).toDouble()))
    }

    @Test fun `levels kept in bytes come back within a step`() {
        for (db in listOf(-15.0, -3.0, 0.0, 0.2, 7.5, 33.3, 80.0)) {
            val v = 10.0.pow(db / 10).toFloat()
            val c = RechercheTransponderSstv.code(v)
            val back = RechercheTransponderSstv.BAS_DB + c * RechercheTransponderSstv.PAS_DB
            assertEquals("$db dB", db, back, RechercheTransponderSstv.PAS_DB / 2 + 0.01)
        }
        assertEquals(0, RechercheTransponderSstv.code(0f))
        assertEquals(255, RechercheTransponderSstv.code(1e12f))
    }
}

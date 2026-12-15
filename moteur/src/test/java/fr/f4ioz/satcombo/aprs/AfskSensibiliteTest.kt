/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.aprs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.exp
import kotlin.random.Random

/**
 * The 1200-baud demodulator's filters (a narrow band-pass a few bits long, raised-cosine tone detectors)
 * against the former ones (a wide short band-pass, one-bit sums), on made-up audio from a radio: noise,
 * the space tone weakened by de-emphasis, tones a little off. And noise alone never gives a frame.
 */
class AfskSensibiliteTest {
    /** The filters as they were before (wide band-pass 3.84 bits long, one-bit sums). */
    private val ancien = ReglagesAfsk(margeFiltre = 0.25, longueurFiltreBits = 3.84, fenetreBlackman = true, detecteurBits = 0.0)
    private val f = 12_000

    private fun Random.gauss(): Double {
        var u: Double; var v: Double; var s: Double
        do { u = nextDouble() * 2 - 1; v = nextDouble() * 2 - 1; s = u * u + v * v } while (s >= 1 || s == 0.0)
        return u * kotlin.math.sqrt(-2 * kotlin.math.ln(s) / s)
    }

    private fun trameNo(i: Int) = Trame(Adresse("APRS"), Adresse("F4IOZ", i % 16), listOf(Adresse("WIDE2", 1)),
        "!4852.${(10 + i % 80)}N/00220.00E-essai $i, une trame de taille ordinaire".toByteArray())

    /**
     * Frame [i] as a radio's audio: de-emphasised by a first-order low-pass at [coudeHz] (0 = none: at 1 kHz the
     * space tone comes 4 dB under the mark), then white noise [snrDb] under the signal's power.
     */
    private fun canal(i: Int, snrDb: Double, coudeHz: Double = 0.0, decalageHz: Double = 0.0): ShortArray {
        val brut = Afsk.module(listOf(Ax25.encode(trameNo(i))), f, niveau = 0.3, drapeauxAvant = 16,
            marque = Afsk.MARQUE + decalageHz, espace = Afsk.ESPACE + decalageHz) + ShortArray(f / 4)
        val x = DoubleArray(brut.size) { brut[it].toDouble() }
        if (coudeHz > 0) {
            val a = exp(-2 * PI * coudeHz / f)
            var y = 0.0
            for (k in x.indices) { y = (1 - a) * x[k] + a * y; x[k] = y }
        }
        val p = x.sumOf { it * it } / x.size
        val sigma = kotlin.math.sqrt(p / Math.pow(10.0, snrDb / 10))
        val rnd = Random(1000 + i)
        val gain = 0.3 * 32767 / kotlin.math.sqrt(2 * p)
        return ShortArray(x.size) { ((x[it] + rnd.gauss() * sigma) * gain).coerceIn(-32768.0, 32767.0).toInt().toShort() }
    }

    /** Frames heard out of [n] (and none other than the one sent). */
    private fun taux(r: ReglagesAfsk, n: Int, snrDb: Double, coudeHz: Double = 0.0, decalageHz: Double = 0.0): Int {
        var ok = 0
        for (i in 0 until n) {
            val t = trameNo(i)
            val recues = ArrayList<Trame>()
            AfskDemodulateur(f, r) { recues += it }.traite(canal(i, snrDb, coudeHz, decalageHz))
            assertTrue("trame inventée : $recues", recues.all { it == t })
            if (t in recues) ok++
        }
        return ok
    }

    @Test
    fun filtres_adaptes_gagnent_dans_le_bruit() {
        val avant = taux(ancien, 40, 1.0)
        val apres = taux(ReglagesAfsk.APRS, 40, 1.0)
        println("bruit, 1 dB : avant $avant/40, après $apres/40")
        assertTrue("avant $avant, après $apres", apres >= avant + 6)
    }

    @Test
    fun desaccentuation_et_tons_decales() {
        var gain = 0
        for ((coude, decalage) in listOf(1000.0 to 0.0, 700.0 to 0.0, 1000.0 to 40.0, 1000.0 to -40.0)) {
            val avant = taux(ancien, 30, 3.0, coude, decalage)
            val apres = taux(ReglagesAfsk.APRS, 30, 3.0, coude, decalage)
            println("désaccentuation $coude Hz, décalage $decalage Hz, 3 dB : avant $avant/30, après $apres/30")
            assertTrue("coude $coude, décalage $decalage : avant $avant, après $apres", apres >= avant)
            gain += apres - avant
        }
        assertTrue("gain $gain", gain >= 12)
    }

    @Test
    fun dix_minutes_de_bruit_sans_trame() {
        for ((nom, bruit) in listOf("blanc" to 0.0, "désaccentué" to 1000.0)) {
            val rnd = Random(21)
            val d = AfskDemodulateur(f) { }
            var octets = 0
            d.surOctets = { octets++ }
            val a = if (bruit > 0) exp(-2 * PI * bruit / f) else 0.0
            val g = if (bruit > 0) 3.0 else 1.0
            var y = 0.0
            val bloc = ShortArray(f)
            repeat(600) {
                for (i in bloc.indices) {
                    y = (1 - a) * rnd.gauss() + a * y
                    bloc[i] = (y * g * 6000).toInt().coerceIn(-32768, 32767).toShort()
                }
                d.traite(bloc)
            }
            assertEquals("bruit $nom", StatsAfsk(), d.statistiques)
            assertEquals("bruit $nom", 0, octets)
        }
    }

    @Test
    fun texte_plausible_pour_une_trame_raccommodee() {
        fun ui(texte: ByteArray) = Ax25.encodeSansFcs(Trame(Adresse("APRS"), Adresse("F4IOZ"), emptyList(), texte))
        assertTrue(Ax25.textePlausible(ui("!4852.10N/00220.00E-météo 12°C".toByteArray())))
        assertTrue(Ax25.textePlausible(ui("`(_fn\"Oj/]\u001c".toByteArray())))  // Mic-E
        assertTrue(!Ax25.textePlausible(ui("essyi 50, \u00b5ne trame".toByteArray(Charsets.ISO_8859_1))))
        assertTrue(!Ax25.textePlausible(ui(byteArrayOf(0x41, 0x02, 0x42))))
    }

    /** On demand (SATME_MESURE_AFSK=n): frames heard out of n against the SNR, before and after, plain and de-emphasised. */
    @Test
    fun mesures() {
        val n = (System.getenv("SATME_MESURE_AFSK") ?: System.getProperty("satme.mesureAfsk"))?.toIntOrNull()
        assumeTrue(n != null)
        println("SNR | avant | après | avant désacc. 1 kHz | après désacc. 1 kHz")
        for (snr in listOf(-1.0, 0.0, 1.0, 2.0, 3.0, 4.0, 6.0)) {
            println("$snr dB | ${taux(ancien, n!!, snr)} | ${taux(ReglagesAfsk.APRS, n, snr)} | " +
                "${taux(ancien, n, snr, 1000.0)} | ${taux(ReglagesAfsk.APRS, n, snr, 1000.0)}")
        }
        // An hour of noise, white then de-emphasised: no frame, not even a mended one.
        for (coude in listOf(0.0, 1000.0)) {
            val rnd = Random(77)
            val d = AfskDemodulateur(f) { }
            var octets = 0
            d.surOctets = { octets++ }
            val a = if (coude > 0) exp(-2 * PI * coude / f) else 0.0
            var y = 0.0
            val bloc = ShortArray(f)
            var ns = 0L
            repeat(3600) {
                for (i in bloc.indices) { y = (1 - a) * rnd.gauss() + a * y; bloc[i] = (y * (if (coude > 0) 3 else 1) * 6000).toInt().coerceIn(-32768, 32767).toShort() }
                val t0 = System.nanoTime(); d.traite(bloc); ns += System.nanoTime() - t0
            }
            println("bruit 60 min, coude $coude Hz : ${d.statistiques.ligne()}, octets bruts $octets, calcul %.1f s".format(ns / 1e9))
        }
    }
}

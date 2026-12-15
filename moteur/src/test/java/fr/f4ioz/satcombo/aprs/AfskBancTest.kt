/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.aprs

import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * A reproducible bench for the 1200-baud receiver: made-up AX.25 frames (APRS positions, ISS-like beacons
 * and digipeated messages), sent through a channel with white noise, tones off by up to ±500 Hz, and the
 * space tone weakened (de-emphasis) or strengthened (pre-emphasis). 100 frames per point; the same audio
 * for every receiver measured.
 *
 * SNR is the signal's power against the noise's in a 3 kHz band (Eb/N0 is 4 dB more).
 */
class AfskBancTest {

    /** One point of the bench: the channel. */
    data class Point(val nom: String, val snrDb: Double, val decalageHz: Double = 0.0,
                     val desaccentuationHz: Double = 0.0, val preaccentuationHz: Double = 0.0, val frequence: Int = 12_000)

    companion object {
        const val N = 100

        val POINTS = listOf(
            Point("bruit", 4.0), Point("bruit", 5.0), Point("bruit", 6.0), Point("bruit", 7.0), Point("bruit", 8.0),
            Point("désacc. 1 kHz", 6.0, desaccentuationHz = 1000.0), Point("désacc. 1 kHz", 8.0, desaccentuationHz = 1000.0),
            Point("préacc. 1 kHz", 6.0, preaccentuationHz = 1000.0), Point("préacc. 1 kHz", 8.0, preaccentuationHz = 1000.0),
            Point("décalage -100", 8.0, decalageHz = -100.0), Point("décalage +100", 8.0, decalageHz = 100.0),
            Point("décalage -250", 8.0, decalageHz = -250.0), Point("décalage +250", 8.0, decalageHz = 250.0),
            Point("décalage -500", 8.0, decalageHz = -500.0), Point("décalage +500", 8.0, decalageHz = 500.0),
            Point("décalage +500", 6.0, decalageHz = 500.0),
            Point("décalage -500 désacc.", 8.0, decalageHz = -500.0, desaccentuationHz = 1000.0),
            Point("bruit 48 kHz", 5.0, frequence = 48_000), Point("bruit 48 kHz", 7.0, frequence = 48_000),
            Point("bruit 8 kHz", 6.0, frequence = 8_000),
        )

        fun Random.gauss(): Double {
            var u: Double; var v: Double; var s: Double
            do { u = nextDouble() * 2 - 1; v = nextDouble() * 2 - 1; s = u * u + v * v } while (s >= 1 || s == 0.0)
            return u * sqrt(-2 * ln(s) / s)
        }

        /** Frame [i]: an APRS position, an ISS-like beacon, or a message through the ISS digipeater. */
        fun trameNo(i: Int): Trame = when (i % 3) {
            0 -> Trame(Adresse("APRS"), Adresse("F4IOZ", i % 16), listOf(Adresse("WIDE2", 1)),
                "!4852.${10 + i % 80}N/00220.00E-essai $i, une trame de taille ordinaire".toByteArray())
            1 -> Trame(Adresse("CQ"), Adresse("RS0ISS"), emptyList(), ">ARISS - International Space Station $i".toByteArray())
            else -> Trame(Adresse("APRS"), Adresse("DL${i % 10}ABC", 9), listOf(Adresse("RS0ISS", repete = true)),
                ":F4IOZ    :73 de JO62 via ISS, passage $i{${i % 100}".toByteArray())
        }

        /** Frame [i] through the channel [p], with silence either side. */
        fun canal(i: Int, p: Point): ShortArray {
            val f = p.frequence
            val brut = ShortArray(f / 8) + Afsk.module(listOf(Ax25.encode(trameNo(i))), f, niveau = 0.3, drapeauxAvant = 24,
                marque = Afsk.MARQUE + p.decalageHz, espace = Afsk.ESPACE + p.decalageHz) + ShortArray(f / 4)
            val x = DoubleArray(brut.size) { brut[it].toDouble() }
            if (p.desaccentuationHz > 0) {
                val a = exp(-2 * PI * p.desaccentuationHz / f)
                var y = 0.0
                for (k in x.indices) { y = (1 - a) * x[k] + a * y; x[k] = y }
            }
            if (p.preaccentuationHz > 0) {
                val a = exp(-2 * PI * p.preaccentuationHz / f)
                var avant = 0.0
                for (k in x.indices) { val v = x[k]; x[k] = v - a * avant; avant = v }
            }
            // The signal's power where it is (not the silence), the noise everywhere.
            val n0 = f / 8; val n1 = x.size - f / 4
            var p0 = 0.0
            for (k in n0 until n1) p0 += x[k] * x[k]
            p0 /= (n1 - n0)
            val sigma = sqrt(p0 / Math.pow(10.0, p.snrDb / 10) * (f / 2.0) / 3000.0)
            val rnd = Random(7919 * i + 17)
            val gain = 0.25 * 32767 / sqrt(p0 + sigma * sigma) / 3
            return ShortArray(x.size) { ((x[it] + rnd.gauss() * sigma) * gain).coerceIn(-32768.0, 32767.0).toInt().toShort() }
        }

        /** Frames right out of [n] for receiver [r] on [p]; a frame other than the one sent fails the test. */
        fun taux(r: ReglagesAfsk, p: Point, n: Int = N): Int {
            var ok = 0
            for (i in 0 until n) {
                val t = trameNo(i)
                val recues = ArrayList<Trame>()
                AfskDemodulateur(p.frequence, r) { recues += it }.traite(canal(i, p))
                assertTrue("trame inventée ($p) : $recues", recues.all { it == t })
                assertTrue("doublon ($p) : $recues", recues.size <= 1)
                if (recues.isNotEmpty()) ok++
            }
            return ok
        }
    }

    /** Before (the receiver as it was) and after, on the points that matter most; the whole table on demand. */
    @Test
    fun rien_ne_regresse_et_le_point_faible_gagne() {
        val pts = listOf(Point("bruit", 5.0), Point("désacc. 1 kHz", 6.0, desaccentuationHz = 1000.0),
            Point("préacc. 1 kHz", 6.0, preaccentuationHz = 1000.0), Point("bruit 48 kHz", 5.0, frequence = 48_000),
            Point("décalage +500", 8.0, decalageHz = 500.0), Point("décalage -250", 8.0, decalageHz = -250.0))
        val r = pts.map { p -> Triple(p, taux(ReglagesAfsk.APRS_SIMPLE, p), taux(ReglagesAfsk.APRS, p)) }
        r.forEach { (p, a, b) -> println("${p.nom} ${p.snrDb} dB : avant $a, après $b /$N") }
        for ((p, a, b) in r) assertTrue("${p.nom} ${p.snrDb} dB : avant $a, après $b", b >= a)
        val (_, faibleAvant, faibleApres) = r[0]
        assertTrue("point faible : avant $faibleAvant, après $faibleApres", faibleApres >= faibleAvant + 10)
        assertTrue("décalé de 500 Hz : ${r[4].third}", r[4].third >= 90)
        assertTrue("décalé de 250 Hz : ${r[5].third}", r[5].third >= 90)
    }

    /**
     * The CPU stays bounded: the full receiver (seven tone pairs, discriminators, some 22 kHz inside) costs
     * at most 4 times the former one on 48 kHz audio, the sound card's rate on the PC.
     */
    @Test
    fun cout_borne() {
        val f = 48_000
        val rnd = Random(5)
        val audio = ShortArray(f * 20) { (rnd.gauss() * 3000).toInt().toShort() }
        fun mesure(r: ReglagesAfsk): Long {
            var meilleur = Long.MAX_VALUE
            repeat(3) {
                val d = AfskDemodulateur(f, r) { }
                val t0 = System.nanoTime(); d.traite(audio); meilleur = minOf(meilleur, System.nanoTime() - t0)
            }
            return meilleur
        }
        mesure(ReglagesAfsk.APRS); mesure(ReglagesAfsk.APRS_SIMPLE)  // warm-up
        val avant = mesure(ReglagesAfsk.APRS_SIMPLE)
        val apres = mesure(ReglagesAfsk.APRS)
        println("20 s à 48 kHz : avant %.2f s, après %.2f s (× %.1f)".format(avant / 1e9, apres / 1e9, apres.toDouble() / avant))
        assertTrue("après ${apres / 1e6} ms, avant ${avant / 1e6} ms", apres <= 4 * avant)
    }

    /** On demand (SATME_BANC_AFSK=1): the whole table, before and after. */
    @Test
    fun tableau() {
        assumeTrue(System.getenv("SATME_BANC_AFSK") != null || System.getProperty("satme.bancAfsk") != null)
        println("point | S/B 3 kHz | avant | après   /$N")
        for (p in POINTS) {
            val t0 = System.nanoTime()
            val a = taux(ReglagesAfsk.APRS_SIMPLE, p)
            val t1 = System.nanoTime()
            val b = taux(ReglagesAfsk.APRS, p)
            val t2 = System.nanoTime()
            println("${p.nom} | ${p.snrDb} dB | $a | $b   (%.1f s / %.1f s)".format((t1 - t0) / 1e9, (t2 - t1) / 1e9))
        }
    }

    /** On demand (`-Dsatme.aprs=a.wav,b.wav`): frames found in real recordings, before and after. */
    @Test
    fun enregistrements() {
        val fichiers = (System.getProperty("satme.aprs") ?: System.getenv("SATME_APRS") ?: "").split(',').filter { it.isNotBlank() }
        assumeTrue(fichiers.isNotEmpty())
        for (chemin in fichiers) {
            val b = java.io.File(chemin).readBytes()
            val bb = java.nio.ByteBuffer.wrap(b).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            var i = 12; var f = 0; var voies = 1; var pcm = ShortArray(0)
            while (i + 8 <= b.size) {
                val id = String(b, i, 4); val taille = bb.getInt(i + 4)
                if (id == "fmt ") { voies = bb.getShort(i + 10).toInt(); f = bb.getInt(i + 12) }
                if (id == "data") { val n = minOf(taille, b.size - i - 8) / 2 / voies; pcm = ShortArray(n) { bb.getShort(i + 8 + it * 2 * voies) }; break }
                i += 8 + taille + (taille and 1)
            }
            val l = listOf(ReglagesAfsk.APRS_SIMPLE, ReglagesAfsk.APRS).map { r ->
                val t = ArrayList<String>(); AfskDemodulateur(f, r) { t += it.tnc2() }.traite(pcm); t
            }
            println("${java.io.File(chemin).name} ($f Hz, %.0f s) : avant ${l[0].size}, après ${l[1].size} trames".format(pcm.size.toDouble() / f))
            (l[1] - l[0].toSet()).forEach { println("  en plus : $it") }
            (l[0] - l[1].toSet()).forEach { println("  perdue : $it") }
        }
    }
}

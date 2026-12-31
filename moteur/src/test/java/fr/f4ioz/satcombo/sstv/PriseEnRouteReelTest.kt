/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.sstv

import org.junit.Assume.assumeTrue
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

/**
 * « Prise en route » on the real sound of QO-100, 27/12/2026 13:07–13:12 (SATME_SSTV_CONTINU = the continuous
 * recording's .wav, its .temps beside it; SATME_SSTV_SORTIE_DIR = where the pictures go). Skipped without it; the
 * file is only read.
 *
 * The decoder alone, then started on the picture under way at 13:09:14 as the search did, forced by hand (as before)
 * and « en route »: each picture's row 0, rows, rows put above.
 */
class PriseEnRouteReelTest {

    private class Vu(val nom: String, val mode: SstvMode, val px: IntArray, val lignes: Int, val complete: Boolean, val avant: Int,
                     val ligne0Ms: Long, val accordHz: Float)

    private fun heure(ms: Long) = java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss.SSS").withZone(java.time.ZoneOffset.UTC).format(java.time.Instant.ofEpochMilli(ms))

    private fun joue(pcm: ShortArray, rate: Int, debutMs: Long, deMs: Long, aMs: Long, prise: Pair<Long, Boolean>?, nom: String, ecartHz: Double = 0.0): List<Vu> {
        val vus = ArrayList<Vu>()
        val a = ((deMs - debutMs) * rate / 1000).toInt().coerceAtLeast(0)
        val b = ((aMs - debutMs) * rate / 1000).toInt().coerceAtMost(pcm.size)
        lateinit var d: SstvDecoder
        fun ms(ech: Long) = deMs + ech * 1000 / rate
        d = SstvDecoder(rate, object : SstvDecoder.Listener {
            override fun onVis(mode: SstvMode) {
                println("   [$nom] départ ${mode.name} à ${heure(ms(d.echantillons))}" + if (d.avecEntete) " (en-tête)" else " (sans en-tête)")
            }
            override fun onImage(mode: SstvMode, pixels: IntArray, linesDone: Int, complete: Boolean) {
                vus += Vu(nom, mode, pixels.copyOf(), linesDone, complete, d.lignesAvant, ms(d.debutImage), d.correctionHz)
            }
        }).also { it.continuous = true }
        val m1 = SstvMode.byName("Martin M1")!!
        var i = a; var pris = false
        while (i < b) {
            val k = minOf(1024, b - i)
            if (prise != null && !pris && debutMs + i.toLong() * 1000 / rate >= prise.first) {
                pris = true
                println("   [$nom] prise en route à ${heure(prise.first)} (en cours : ${d.decoding})" + if (prise.second) " « en route »" else " forcée")
                // As SatMe-PC's prendEnRoute: the search's tuning error, then the start.
                if (ecartHz != 0.0) d.recale(0.0, ecartHz)
                d.forceStart(m1, prise.second)
            }
            d.feed(pcm.copyOfRange(i, i + k), k); i += k
        }
        d.finish()
        for (v in vus) println("   [$nom] image ${v.mode.name} ligne 0 à ${heure(v.ligne0Ms)} : ${v.lignes} lignes, complète ${v.complete}, " +
            "placée ${v.avant} lignes plus bas, accord ${v.accordHz.toInt()} Hz")
        return vus
    }

    @Test
    fun prise_en_route_13h09() {
        val f = System.getenv("SATME_SSTV_CONTINU")?.let(::File)
        assumeTrue("SATME_SSTV_CONTINU non donné", f != null && f.isFile)
        val temps = File(f!!.parentFile, f.name.removeSuffix(".wav") + ".temps").readLines()
            .mapNotNull { l -> l.split('=').takeIf { it.size == 2 }?.let { it[0] to it[1] } }.toMap()
        val debutMs = temps["debut"]!!.toLong()
        val (pcm, rate) = SstvSon.litWav(f)!!
        val de = 1798376840000L       // 13:07:20
        val a = minOf(1798377150000L, debutMs + pcm.size.toLong() * 1000 / rate)
        val prise = 1798376954000L    // 13:09:14
        val tous = joue(pcm, rate, debutMs, de, a, null, "seul") +
            joue(pcm, rate, debutMs, de, a, prise to false, "forcée", -190.0) +
            joue(pcm, rate, debutMs, de, a, prise to true, "en route", -190.0)
        val sortie = System.getenv("SATME_SSTV_SORTIE_DIR")?.let(::File)?.also { it.mkdirs() } ?: return
        for ((j, v) in tous.withIndex()) {
            val img = BufferedImage(v.mode.width, v.mode.height, BufferedImage.TYPE_INT_RGB)
            img.setRGB(0, 0, v.mode.width, v.mode.height, v.px, 0, v.mode.width)
            ImageIO.write(img, "png", File(sortie, "prise-%02d-%s-%s.png".format(j, v.nom.replace(' ', '_'), heure(v.ligne0Ms).replace(':', '-'))))
        }
    }
}

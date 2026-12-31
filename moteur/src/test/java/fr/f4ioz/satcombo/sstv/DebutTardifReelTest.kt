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
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

/**
 * Pictures joined late on real sounds (SATME_SSTV_TARDIF = folder of the
 * pictures' PNG and own .wav; SATME_SSTV_SORTIE_DIR = folder for the sheet).
 * Skipped without it; the folder given is only read.
 *
 * For each sound: the picture kept at the time (its PNG) beside the live
 * decoder's now, and each header heard (time in the sound, the picture under
 * way joined late or not).
 */
class DebutTardifReelTest {

    private class Vu(val mode: SstvMode, val px: IntArray, val lignes: Int, val complete: Boolean, val avant: Int, val trous: List<IntRange>)

    @Test
    fun sons_reels_avant_apres() {
        val dir = System.getenv("SATME_SSTV_TARDIF")?.let(::File)
        assumeTrue("SATME_SSTV_TARDIF non donné", dir != null && dir.isDirectory)
        val sortie = System.getenv("SATME_SSTV_SORTIE_DIR")?.let(::File)?.also { it.mkdirs() }
        val planche = ArrayList<Pair<BufferedImage?, Vu?>>()
        for (f in dir!!.listFiles { x -> x.name.endsWith(".wav") }!!.sortedBy { it.name }) {
            val (son, rate) = SstvSon.litWav(f) ?: continue
            // The sound went on after the picture's own: 10 s of the receiver's noise, as live.
            val rnd = java.util.Random(1)
            val pcm = son + ShortArray(10 * rate) { (rnd.nextGaussian() * 1500).toInt().toShort() }
            var ecart = 0.0
            val vus = ArrayList<Vu>()
            val entetes = ArrayList<String>()
            lateinit var d: SstvDecoder
            d = SstvDecoder(rate, object : SstvDecoder.Listener {
                override fun onVis(mode: SstvMode) {
                    entetes += String.format(java.util.Locale.US, "%.2f s %s%s", d.echantillons.toDouble() / rate, mode.name, if (d.avecEntete) " (en-tête)" else " (tops)")
                }
                override fun onImage(mode: SstvMode, pixels: IntArray, linesDone: Int, complete: Boolean) {
                    vus += Vu(mode, pixels.copyOf(), linesDone, complete, d.lignesAvant, d.trous)
                    if (linesDone > 100) ecart = d.correctionHz.toDouble()
                }
            }).also { it.continuous = true }
            var i = 0
            while (i < pcm.size) { val k = minOf(2048, pcm.size - i); d.feed(pcm.copyOfRange(i, i + k), k); i += k }
            d.finish()
            println("== ${f.name}")
            println("   départs : $entetes")
            for (v in vus) println("   image ${v.mode.name} : ${v.lignes} lignes, complete=${v.complete}, placées ${v.avant} lignes plus bas, trous=${v.trous}")
            // The whole sound decoded again, with and without the tuning error the live decoder ended on.
            val m = vus.maxByOrNull { it.lignes }?.mode
            if (m != null) for ((e, o) in listOf(0.0 to RedecodageSstv.Options(), ecart to RedecodageSstv.Options(ecartHz = ecart),
                    ecart to RedecodageSstv.optionsPour(ecart))) {
                val r = RedecodageSstv.decode(son, rate, m, o)
                println(String.format(java.util.Locale.US, "   redécodage écart %.0f Hz bande %s filtre %.0f : %s", e, o.bande, o.filtreHz,
                    r?.let { "${it.lignes} lignes, tops ${(it.syncs * 100).toInt()} %, note ${ClassementSstv.analyse(it.pixels, m.width, it.lignes.coerceIn(1, m.height), m.height, it.complete).note}" } ?: "rien"))
            }
            val png = File(f.parentFile, f.name.removeSuffix(".wav") + ".png").takeIf { it.isFile }?.let { ImageIO.read(it) }
            planche += png to vus.maxByOrNull { it.lignes }
        }
        if (sortie != null && planche.isNotEmpty()) ImageIO.write(feuille(planche), "png", File(sortie, "planche-debut-tardif.png"))
    }

    /** Before (the PNG kept then) | after (the live decoder now), one row a sound, the rows never heard grey. */
    private fun feuille(l: List<Pair<BufferedImage?, Vu?>>): BufferedImage {
        val w = 320; val h = 256; val m = 12; val titre = 22
        val img = BufferedImage(m + 2 * (w + m), titre + l.size * (h + m) + m, BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.color = Color(0x14, 0x18, 0x20); g.fillRect(0, 0, img.width, img.height)
        g.color = Color.WHITE
        g.drawString("avant (gardée le 26/12)", m, 16); g.drawString("après (décodeur en direct)", 2 * m + w, 16)
        for ((k, p) in l.withIndex()) {
            val y = titre + k * (h + m)
            p.first?.let { g.drawImage(it, m, y, w, minOf(h, it.height * w / maxOf(1, it.width)), null) }
            p.second?.let { v ->
                val b = BufferedImage(v.mode.width, v.lignes.coerceIn(1, v.mode.height), BufferedImage.TYPE_INT_RGB)
                b.setRGB(0, 0, b.width, b.height, v.px, 0, v.mode.width)
                g.drawImage(b, 2 * m + w, y, w, b.height * w / b.width, null)
            }
        }
        g.dispose()
        return img
    }
}

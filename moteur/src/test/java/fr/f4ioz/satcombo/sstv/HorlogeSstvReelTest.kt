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
import java.util.Locale
import javax.imageio.ImageIO

/**
 * The transmitter's clock on real sounds (SATME_SSTV_HORLOGE=folder of
 * pictures' own .wav; SATME_SSTV_SORTIE_DIR=folder for the results and the
 * sheet). Skipped without it; the folder given is only read.
 *
 * For each sound: the live decoder's picture and the whole-sound one, their
 * colour fringe ([HorlogeSstvMesure.decalageCanaux]: how far red and blue sit
 * from green, px) and their gallery mark ([ClassementSstv]).
 */
class HorlogeSstvReelTest {

    private class Img(val px: IntArray, val w: Int, val h: Int, val lignes: Int, val ppm: Double)

    private fun direct(pcm: ShortArray, rate: Int): Img? {
        var res: Img? = null
        lateinit var d: SstvDecoder
        d = SstvDecoder(rate, object : SstvDecoder.Listener {
            override fun onImage(mode: SstvMode, pixels: IntArray, linesDone: Int, complete: Boolean) {
                if (res == null || linesDone > res!!.lignes)
                    res = Img(SstvNettoyage.nettoie(pixels, mode.width, mode.height, linesDone), mode.width, mode.height, linesDone, ppmDe(d))
            }
        })
        var i = 0
        while (i < pcm.size) { val k = minOf(4096, pcm.size - i); d.feed(pcm.copyOfRange(i, i + k), k); i += k }
        d.finish()
        return res
    }

    /** The clock error the live decoder measured, ppm (NaN when it has none to say). */
    private fun ppmDe(d: SstvDecoder): Double = d.ecartHorlogePpm

    private fun entier(pcm: ShortArray, rate: Int, mode: SstvMode, centre: Double): Img? {
        val r = RedecodageSstv.decode(pcm, rate, mode, optionsCentrees(centre)) ?: return null
        return Img(SstvNettoyage.nettoie(r.pixels, mode.width, mode.height, r.lignes), mode.width, mode.height, r.lignes, r.derivePpm)
    }

    /** Centred on what the live decoder measured (the comb's reach is ±4000 ppm around it). */
    private fun optionsCentrees(centre: Double) = RedecodageSstv.Options(centrePpm = if (centre.isNaN() || kotlin.math.abs(centre) < SstvDecoder.HORLOGE_SEUIL_PPM) 0.0 else centre)

    private fun note(i: Img) = ClassementSstv.analyse(i.px, i.w, i.lignes.coerceIn(1, i.h), i.h, i.lignes >= i.h).note

    @Test
    fun mesure_les_sons_reels() {
        val dir = System.getenv("SATME_SSTV_HORLOGE")?.let(::File)
        assumeTrue("SATME_SSTV_HORLOGE non donné", dir != null && dir.isDirectory)
        val sortie = System.getenv("SATME_SSTV_SORTIE_DIR")?.let(::File)?.also { it.mkdirs() }
        val sons = dir!!.listFiles { f -> f.name.endsWith(".wav") }!!.sortedBy { it.name }
        val lignes = ArrayList<String>()
        lignes += "son;mode;direct_ppm;direct_GR_px;direct_GB_px;direct_dechirure_px;direct_note;entier_ppm;entier_GR_px;entier_GB_px;entier_dechirure_px;entier_note"
        val planche = ArrayList<Pair<Img?, Img?>>()
        for (f in sons) {
            val (pcm, rate) = SstvSon.litWav(f) ?: continue
            val mode = SstvMode.ALL.firstOrNull { m -> f.name.contains("_" + m.name.replace(" ", "") ) } ?: continue
            val a = direct(pcm, rate)
            val b = entier(pcm, rate, mode, a?.ppm ?: Double.NaN)
            fun c(i: Img?): String {
                if (i == null) return "-;-;-;-;-"
                val (gr, gb) = HorlogeSstvMesure.decalageCanaux(i.px, i.w, i.lignes)
                return String.format(Locale.US, "%.0f;%.2f;%.2f;%.2f;%d", i.ppm, gr, gb, HorlogeSstvMesure.dechirure(i.px, i.w, i.lignes), note(i))
            }
            lignes += f.name.removeSuffix(".wav") + ";" + mode.name + ";" + c(a) + ";" + c(b)
            planche += a to b
        }
        lignes.forEach(::println)
        if (sortie != null) {
            File(sortie, "mesures.csv").writeText(lignes.joinToString("\n") + "\n")
            val w = 320; val h = 256; val g = 8
            val out = BufferedImage(2 * w + g, planche.size * (h + g), BufferedImage.TYPE_INT_RGB)
            for ((k, p) in planche.withIndex()) for ((j, i) in listOf(p.first, p.second).withIndex()) if (i != null)
                out.setRGB(j * (w + g), k * (h + g), minOf(w, i.w), minOf(h, i.lignes), i.px, 0, i.w)
            ImageIO.write(out, "png", File(sortie, "planche.png"))
        }
    }
}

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
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * How sharp the decoder is, measured (SATME_NETTETE=folder for the report;
 * skipped without it). On a test card: the width of a black→white edge
 * (10 % to 90 %, pixels; a perfect step reads 0.8), where it sits against
 * the true edge (pixels, per channel), how much of a 1-pixel stripe pattern
 * survives (0..1), and the grain of the flat areas (luma, 0..255). On the
 * real recordings (SATME_NETTETE_WAV=folder, only read): the noise in the
 * pulses, the gallery's mark and the gradient energy.
 *
 * Band-pass variants (SATME_NETTETE_BANDES, comma-separated): empty for the
 * decoder's own, "off", or "low-high[/order]" in Hz.
 */
class NetteteSstvMesure {

    class Mesure(
        val grain: Double, val front: Double, val montee: Double, val descente: Double,
        val decalR: Double, val decalG: Double, val decalB: Double, val raies: Double, val bruit: Double
    )

    companion object {
        /** Top half: black, white from w/2 to 3w/4, black after. Bottom half: 1-pixel vertical stripes. */
        fun mire(m: SstvMode): IntArray {
            val w = m.width; val h = m.height
            val img = IntArray(w * h)
            for (y in 0 until h) for (x in 0 until w) {
                val blanc = if (y < h / 2) x >= w / 2 && x < 3 * w / 4 else x % 2 == 1
                img[y * w + x] = if (blanc) 0xFFFFFFFF.toInt() else 0xFF000000.toInt()
            }
            return img
        }

        /** White noise at [snrDb] in a 3 kHz band. */
        fun bruite(pcm: ShortArray, fs: Int, snrDb: Double, graine: Long = 7): ShortArray {
            if (snrDb.isInfinite()) return pcm
            var e = 0.0; for (v in pcm) e += v.toDouble() * v
            val rms = sqrt(e / pcm.size)
            val sigma = rms / 10.0.pow(snrDb / 20) * sqrt(fs / 2.0 / 3000.0)
            val r = java.util.Random(graine)
            return ShortArray(pcm.size) { (pcm[it] + r.nextGaussian() * sigma).coerceIn(-32768.0, 32767.0).toInt().toShort() }
        }

        /** Decoded picture, its lines, and the pulses' noise. */
        /** Median noise of the pulses during the last [decode] (from [SstvDecoder.mesureLigne]), Hz. */
        var bruitMedian = -1.0

        /** [lecture]: "0" (as live), "1" wide, "2" narrow, optionally followed by "L<ms>", a forced averaging span. */
        fun decode(pcm: ShortArray, fs: Int, lecture: String = "0", bandeSpec: String = ""): Triple<IntArray, Int, Double>? {
            var px: IntArray? = null; var lignes = 0
            val bruits = ArrayList<Double>()
            val garde = RedecodageSstv.bandeParDefaut
            RedecodageSstv.bandeParDefaut = bandeSpec != "off"
            try {
                val d = SstvDecoder(fs, object : SstvDecoder.Listener {
                    override fun onImage(mode: SstvMode, pixels: IntArray, linesDone: Int, complete: Boolean) {
                        if (px == null || linesDone > lignes) { px = pixels.copyOf(); lignes = linesDone }
                    }
                })
                d.lecturePixels = lecture.take(1).toInt()
                // "L<ms>" after the reading: the averaging span forced.
                if ("L" in lecture) d.lissageEssai = lecture.substringAfter("L").toDouble()
                d.mesureLigne = { _, _, trouve, _, b -> if (trouve && b >= 0) bruits += b }
                if (bandeSpec.isNotEmpty() && bandeSpec != "off") {
                    val parts = bandeSpec.split("/")
                    val bh = parts[0].split("-").map { it.toDouble() }
                    d.bandeEssai = Triple(bh[0], bh[1], parts.getOrNull(1)?.toInt() ?: 4)
                }
                var i = 0
                while (i < pcm.size) { val k = minOf(4096, pcm.size - i); d.feed(pcm.copyOfRange(i, i + k), k); i += k }
                d.finish()
                bruitMedian = if (bruits.isEmpty()) -1.0 else bruits.sorted()[bruits.size / 2]
                return px?.let { Triple(it, lignes, d.bruitSyncHz) }
            } finally { RedecodageSstv.bandeParDefaut = garde }
        }

        private fun ch(c: Int, s: Int) = ((c shr s) and 255).toDouble()
        fun luma(c: Int) = 0.299 * ch(c, 16) + 0.587 * ch(c, 8) + 0.114 * ch(c, 0)

        /** Where [v] crosses [seuil] between [x0] and [x1] (rising or falling), fractional. */
        private fun croise(v: DoubleArray, x0: Int, x1: Int, seuil: Double, montant: Boolean): Double {
            for (x in x0 until x1) {
                val a = v[x]; val b = v[x + 1]
                if (montant && a < seuil && b >= seuil || !montant && a > seuil && b <= seuil) return x + (seuil - a) / (b - a)
            }
            return Double.NaN
        }

        fun mesure(m: SstvMode, px: IntArray, lignes: Int, bruit: Double): Mesure {
            val w = m.width; val h = minOf(lignes, m.height)
            val e = w / 2; val f = 3 * w / 4
            var sm = 0.0; var sd = 0.0; var n = 0
            val dec = DoubleArray(3)
            for (y in h / 8 until 3 * h / 8) {
                val l = DoubleArray(w) { luma(px[y * w + it]) }
                val r = croise(l, e - 6, e + 6, 25.5, true); val r9 = croise(l, e - 6, e + 6, 229.5, true)
                val d = croise(l, f - 6, f + 6, 229.5, false); val d1 = croise(l, f - 6, f + 6, 25.5, false)
                if (r.isNaN() || r9.isNaN() || d.isNaN() || d1.isNaN()) continue
                sm += r9 - r; sd += d1 - d; n++
                for ((k, s) in intArrayOf(16, 8, 0).withIndex()) {
                    val c = DoubleArray(w) { ch(px[y * w + it], s) }
                    dec[k] += croise(c, e - 6, e + 6, 127.5, true) - (e - 0.5)
                }
            }
            var rs = 0.0; var rn = 0
            for (y in 5 * h / 8 until 7 * h / 8) for (x in w / 4 until 3 * w / 4) {
                rs += abs(luma(px[y * w + x]) - luma(px[y * w + x + 1])) / 255.0; rn++
            }
            // Grain: luma spread around each column's mean, in the flat black and white areas.
            var gs = 0.0; var gn = 0
            for (x0 in intArrayOf(w / 8, 5 * w / 8)) for (x in x0 until x0 + w / 16) {
                val y0 = h / 8; val y1 = 3 * h / 8
                var mo = 0.0
                for (y in y0 until y1) mo += luma(px[y * w + x])
                mo /= (y1 - y0)
                for (y in y0 until y1) { gs += abs(luma(px[y * w + x]) - mo); gn++ }
            }
            val nn = maxOf(n, 1)
            return Mesure(gs / maxOf(gn, 1), (sm + sd) / (2 * nn), sm / nn, sd / nn, dec[0] / nn, dec[1] / nn, dec[2] / nn, rs / maxOf(rn, 1), bruit)
        }

        /** Mean squared luma gradient (horizontal + vertical) over the rows received. */
        fun gradients(px: IntArray, w: Int, h: Int): Double {
            var s = 0.0; var n = 0
            for (y in 0 until h - 1) for (x in 0 until w - 1) {
                val c = luma(px[y * w + x])
                val gx = luma(px[y * w + x + 1]) - c; val gy = luma(px[(y + 1) * w + x]) - c
                s += gx * gx + gy * gy; n++
            }
            return s / maxOf(n, 1)
        }

        private fun env(nom: String, defaut: String) = System.getenv(nom) ?: defaut
    }

    @Test fun mire() {
        val dir = System.getenv("SATME_NETTETE")?.let(::File)
        assumeTrue(dir != null)
        dir!!.mkdirs()
        val modes = env("SATME_NETTETE_MODES", "Martin M1,Scottie S1,Robot 36,PD 120").split(",")
        val lectures = env("SATME_NETTETE_LECTURES", "0,1,2").split(",")
        val bandes = env("SATME_NETTETE_BANDES", ",off").split(",")
        val snrs = env("SATME_NETTETE_SNR", "inf,25,15").split(",").map { if (it == "inf") Double.POSITIVE_INFINITY else it.toDouble() }
        val rates = env("SATME_NETTETE_FS", "11025,48000").split(",").map { it.toInt() }
        val t = StringBuilder("mode\tfs\tsnr\tbande\tlecture\tbruitHz\tgrain\tfront\tmontee\tdescente\tdecR\tdecG\tdecB\traies\n")
        for (nom in modes) {
            val m = SstvMode.byName(nom)!!
            for (fs in rates) {
                val propre = SstvTestSignal.encode(m, mire(m), fs)
                for (snr in snrs) {
                    val pcm = bruite(propre, fs, snr)
                    for (bande in bandes) for (lec in lectures) {
                        val b = bande.ifEmpty { "defaut" }
                        val r = decode(pcm, fs, lec, bande)
                        if (r == null) { t.append("$nom\t$fs\t$snr\t$b\t$lec\tpas d'image\n"); continue }
                        val z = mesure(m, r.first, r.second, r.third)
                        t.append(String.format(Locale.ROOT, "%s\t%d\t%.0f\t%s\t%s\t%.0f\t%.1f\t%.2f\t%.2f\t%.2f\t%+.2f\t%+.2f\t%+.2f\t%.3f\n",
                            nom.replace(" ", ""), fs, snr, b, lec, bruitMedian, z.grain, z.front, z.montee, z.descente, z.decalR, z.decalG, z.decalB, z.raies))
                        if (System.getenv("SATME_NETTETE_PNG") != null && snr.isInfinite()) {
                            val im = BufferedImage(m.width, m.height, BufferedImage.TYPE_INT_RGB)
                            im.setRGB(0, 0, m.width, m.height, r.first, 0, m.width)
                            ImageIO.write(im, "png", File(dir, "mire-${nom.replace(" ", "")}-$fs-$lec-${b.replace("/", "_")}.png"))
                        }
                    }
                }
            }
        }
        File(dir, env("SATME_NETTETE_NOM", "mire.tsv")).writeText(t.toString())
    }

    @Test fun reel() {
        val dir = System.getenv("SATME_NETTETE")?.let(::File)
        val src = System.getenv("SATME_NETTETE_WAV")?.let(::File)
        assumeTrue(dir != null && src != null && src.isDirectory)
        dir!!.mkdirs()
        val motif = Regex(env("SATME_NETTETE_MOTIF", "QO-100_20261227_0.*MartinM1"))
        val pngs = env("SATME_NETTETE_PNGS", "").split(",").filter { it.isNotBlank() }
        val tag = env("SATME_NETTETE_TAG", "avant")
        val lectures = env("SATME_NETTETE_LECTURES", "0").split(",")
        val bandes = env("SATME_NETTETE_BANDES", "").split(",")
        val t = StringBuilder("fichier\tbande\tlecture\tbruitHz\tlignes\tnote\tgradients\n")
        for (f in src!!.listFiles { f -> f.name.endsWith(".wav") && motif.containsMatchIn(f.name) }!!.sortedBy { it.name }) {
            val (pcm, fs) = SstvSon.litWav(f) ?: continue
            for (bande in bandes) for (lec in lectures) {
                val b = bande.ifEmpty { "defaut" }
                val r = decode(pcm, fs, lec, bande)
                if (r == null) { t.append("${f.name}\t$b\t$lec\tpas d'image\n"); continue }
                val m = SstvMode.ALL.first { it.width * it.height == r.first.size }
                val px = SstvNettoyage.nettoie(r.first, m.width, m.height, r.second)
                val note = ClassementSstv.analyse(px, m.width, r.second.coerceIn(1, m.height), m.height, r.second >= m.height).note
                t.append(String.format(Locale.ROOT, "%s\t%s\t%s\t%.0f\t%d\t%d\t%.1f\n", f.name, b, lec, bruitMedian, r.second, note, gradients(px, m.width, r.second)))
                if (pngs.any { f.name.contains(it) }) {
                    val im = BufferedImage(m.width, m.height, BufferedImage.TYPE_INT_RGB)
                    im.setRGB(0, 0, m.width, m.height, px, 0, m.width)
                    ImageIO.write(im, "png", File(dir, (f.name.removeSuffix(".wav") + "-$tag-$b-$lec.png").replace("/", "_")))
                }
            }
        }
        File(dir, "reel-$tag.tsv").writeText(t.toString())
    }
}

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
import kotlin.math.abs

/**
 * The QO-100 pictures of 27/12/2026 that came out in bands (magenta, then
 * green): their sound decoded again as live — the automatic tuning on and
 * coupled, its moves already in the sound (it was recorded after them), so
 * only the decoder's correction follows them. Read only; skipped without the
 * station's recordings. SATME_SAUT_SORTIE: a folder for the PNGs, named with
 * SATME_SAUT_ETIQUETTE (« avant », « apres »).
 */
class SstvSautAccordReelTest {

    private val noms = listOf("094808Z", "095030Z", "095113Z", "095150Z", "095240Z")

    @Test fun `the banded pictures of 27 December decoded again`() {
        val dossier = File(System.getProperty("user.home"), ".satme/sstv")
        val fichiers = noms.map { File(dossier, "SatMe_SSTV_QO-100_20261227_${it}_Robot36.wav") }.filter { it.isFile }
        assumeTrue(fichiers.isNotEmpty())
        val sortie = System.getenv("SATME_SAUT_SORTIE")?.takeIf { it.isNotBlank() }?.let { File(it) }
        val etiquette = System.getenv("SATME_SAUT_ETIQUETTE")?.ifBlank { null } ?: "essai"
        for (f in fichiers) {
            val (pcm, rate) = AfcBanc.litWav(f) ?: continue
            var image: Pair<SstvMode, IntArray>? = null
            var lignes = 0
            val dec = SstvDecoder(rate, object : SstvDecoder.Listener {
                override fun onImage(mode: SstvMode, pixels: IntArray, linesDone: Int, complete: Boolean) {
                    if (linesDone >= lignes) { image = mode to pixels.copyOf(); lignes = linesDone }
                }
            })
            val afc = SstvAfc(rate)
            var pos = 0L
            var pas = 0
            // Live, its moves changed the sound itself; here they are already in it: only the decoder is told.
            val cible = object : CibleAfc {
                override fun sens() = 1
                override val couplee = true
                override fun position() = pos
                override fun deplace(hz: Int) { pos += hz; pas++ }
            }
            var i = 0
            var finale = 0f
            while (i < pcm.size) {
                val n = minOf(1024, pcm.size - i)
                afc.nourrit(dec, pcm.copyOfRange(i, i + n), n, cible)
                if (dec.decoding) finale = dec.correctionHz
                i += n
            }
            dec.finish()
            val vue = image
            if (vue == null) { println("Saut réel : ${f.name} : aucune image"); continue }
            val (m, px) = vue
            val h = minOf(lignes, m.height)
            val note = ClassementSstv.analyse(px, m.width, h, m.height, true).note
            val teintes = teintes(px, m.width, h)
            val bandes = teintes.count { abs(it) > 30.0 }
            println("Saut réel [%s] %s : %d lignes, note %d, lignes teintées (|(R+B)/2−G| > 30) %d, correction finale %+.0f Hz, AFC %d pas (%+d Hz)".format(
                etiquette, f.name.substringAfter("20261227_").substringBefore("_"), h, note, bandes, finale, pas, pos))
            if (sortie != null) {
                sortie.mkdirs()
                val bi = BufferedImage(m.width, h, BufferedImage.TYPE_INT_RGB)
                for (y in 0 until h) for (x in 0 until m.width) bi.setRGB(x, y, px[y * m.width + x] and 0xFFFFFF)
                ImageIO.write(bi, "png", File(sortie, f.name.removeSuffix(".wav") + "_" + etiquette + ".png"))
            }
        }
    }

    /** Each line's colour cast: the mean of (R+B)/2 − G (magenta above zero, green below). */
    private fun teintes(px: IntArray, w: Int, h: Int) = DoubleArray(h) { y ->
        var s = 0.0
        for (x in 0 until w) { val p = px[y * w + x]; s += ((p shr 16 and 255) + (p and 255)) / 2.0 - (p shr 8 and 255) }
        s / w
    }
}

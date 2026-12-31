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
 * Measure on a real gallery (SATME_SSTV_REEL=folder, SATME_SSTV_SORTIE=output folder, SATME_TAG=avant|apres):
 * writes the groups (one line per picture) and a sheet of the groups of a satellite (SATME_SAT, default UmKA).
 * Skipped without the folder.
 */
class RegroupementSstvReelTest {

    @Test fun mesure_de_la_galerie() {
        val d = System.getenv("SATME_SSTV_REEL")?.let(::File)
        val sortie = System.getenv("SATME_SSTV_SORTIE")?.let(::File)
        assumeTrue(d != null && d.isDirectory && sortie != null)
        sortie!!.mkdirs()
        val tag = System.getenv("SATME_TAG") ?: "mesure"
        val sat = System.getenv("SATME_SAT") ?: "UmKA"
        val seuls = System.getenv("SATME_SEUL")?.split(",")
        val shots = d!!.listFiles { f -> f.name.endsWith(".png") && (seuls == null || seuls.any { f.name.contains(it) }) }!!.sortedBy { it.name }.map { f ->
            SstvMeta.decode(f.name, File(d, SstvMeta.sidecarName(f.name)).takeIf { it.isFile }?.readText())
        }
        val an = shots.associate { s ->
            val b = ImageIO.read(File(d, s.fileName))
            val px = b.getRGB(0, 0, b.width, b.height, null, 0, b.width)
            val hm = SstvMode.byName(s.mode)?.height ?: 0
            s.fileName to ClassementSstv.avecLu(ClassementSstv.analyse(px, b.width, b.height, hm, s.complete), LectureDiapo.lit(px, b.width, b.height))
        }
        val g = ClassementSstv.groupe(shots, an)
        File(sortie, "notes-$tag.tsv").writeText(shots.joinToString("") { s -> an[s.fileName]!!.let { a ->
            "${s.fileName}\t${a.note}\t%.3f\t%.3f\t%.4f\t${a.glissements}\n".format(a.manque, a.abimees, a.vert) } })
        File(sortie, "groupes-$tag.tsv").writeText(g.joinToString("") { gr ->
            gr.images.joinToString("") { s -> "${s.satName}\t${gr.id}\t${gr.images.size}\t${s.fileName}\n" } })
        // Sheet: one row per group of the satellite (those with several pictures), 8 thumbnails a row at most.
        val lignes = g.filter { gr -> gr.images.first().satName.contains(sat, true) && gr.images.size > 1 }
        val tw = 96; val th = 72; val cols = 8
        val rows = lignes.sumOf { (it.images.size + cols - 1) / cols }
        val img = BufferedImage(cols * (tw + 4) + 4, maxOf(1, rows) * (th + 6) + 4 + lignes.size * 4, BufferedImage.TYPE_INT_RGB)
        val gr2 = img.createGraphics(); gr2.color = Color(40, 40, 40); gr2.fillRect(0, 0, img.width, img.height)
        gr2.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        var y = 4
        for (l in lignes) {
            for ((k, s) in l.images.withIndex()) {
                val r = k / cols; val c = k % cols
                gr2.drawImage(ImageIO.read(File(d, s.fileName)), 4 + c * (tw + 4), y + r * (th + 6), tw, th, null)
            }
            y += (l.images.size + cols - 1) / cols * (th + 6) + 4
            gr2.color = Color.ORANGE; gr2.fillRect(0, y - 4, img.width, 2); gr2.color = Color(40, 40, 40)
        }
        gr2.dispose()
        ImageIO.write(img, "png", File(sortie, "planche-$sat-$tag.png"))
        File(sortie, "comptes-$tag.txt").writeText(g.groupBy { it.images.first().satName }.entries.joinToString("") { (k, v) -> "$k\t${v.size}\t${v.sumOf { it.images.size }}\n" })
    }

    /** The three pictures of the report: pairwise [ClassementSstv.ressemblance], printed. */
    @Test fun les_trois_umka() {
        val d = System.getenv("SATME_SSTV_REEL")?.let(::File)
        assumeTrue(d != null && d.isDirectory)
        val n = listOf("20261128_213448Z", "20261011_111042Z", "20261226_092039Z").map { "SatMe_SSTV_UmKA-1--RS40S_${it}_Robot36.png" }
        val an = n.map { f ->
            val b = ImageIO.read(File(d!!, f)); ClassementSstv.analyse(b.getRGB(0, 0, b.width, b.height, null, 0, b.width), b.width, b.height, 240, true) }
        val t = StringBuilder()
        for (i in 0 until 3) for (j in i + 1 until 3) t.append("ressemblance $i-$j = ${ClassementSstv.ressemblance(an[i], an[j])}\n")
        println(t)
        System.getenv("SATME_SSTV_SORTIE")?.let { File(it).mkdirs(); File(it, "trois-${System.getenv("SATME_TAG") ?: "mesure"}.txt").writeText(t.toString()) }
    }
}

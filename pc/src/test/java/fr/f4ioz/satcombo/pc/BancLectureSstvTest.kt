/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.sstv.LecteurTexte
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import javax.imageio.ImageIO
import kotlin.concurrent.thread

/**
 * The bench of the pictures' reader, run by hand: SATME_BANC_LECTURE, a
 * folder with « ia/ » (the models, ONNX Runtime) and « liste.txt » (one PNG
 * a line). Every line read is written in « lignes.json », to try the
 * reading of callsigns on without reading the pictures again.
 */
class BancLectureSstvTest {
    @Test fun `lit les images du banc`() {
        val d = System.getenv("SATME_BANC_LECTURE")?.let { File(it) }
        assumeTrue(d != null)
        val l = File(d!!, "liste.txt").readLines().filter { it.isNotBlank() }
        val sortie = java.util.concurrent.ConcurrentHashMap<String, JSONObject>(); val i = java.util.concurrent.atomic.AtomicInteger()
        (1..4).map { thread {
            val lt = LecteurTexte(LecteurSstvPc(d))
            while (true) {
                val f = l.getOrNull(i.getAndIncrement()) ?: break
                val img = ImageIO.read(File(f)); val t0 = System.nanoTime()
                val r = lt.lis(img.getRGB(0, 0, img.width, img.height, null, 0, img.width), img.width, img.height)
                sortie[f] = JSONObject().put("w", img.width).put("h", img.height).put("ms", (System.nanoTime() - t0) / 1_000_000)
                    .put("lignes", JSONArray(r.map { JSONArray(listOf(it.texte, it.score.toDouble(), it.x0, it.y0, it.x1, it.y1, it.vue)) }))
            }
        } }.forEach { it.join() }
        File(d, "lignes.json").writeText(JSONObject(sortie as Map<*, *>).toString())
        println("LUES ${sortie.size}, ${sortie.values.sumOf { it.getLong("ms") } / maxOf(1, sortie.size)} ms par image")
    }

    /** « rejoue.txt »: name, time, satellite, FSK id, truth (sender/others; « ? » unknown), in the order received. */
    @Test fun `rejoue les images dans l'ordre`() {
        val d = System.getenv("SATME_BANC_LECTURE")?.let { File(it) }
        assumeTrue(d != null && File(d, "rejoue.txt").isFile)
        val lues = JSONObject(File(d!!, "lignes.json").readText()); val memoire = fr.f4ioz.satcombo.sstv.LecturesSstv()
        val lecteur = if (System.getenv("SATME_BANC_MOYENNE") == "0") null else LecteurTexte(LecteurSstvPc(d))
        val vrai = LinkedHashMap<String, String>()
        for (x in File(d, "rejoue.txt").readLines()) {
            val (f, t, sat, id, v) = x.split('\t')
            val o = lues.optJSONObject(f) ?: continue
            val img = ImageIO.read(File(f)); val px = img.getRGB(0, 0, img.width, img.height, null, 0, img.width)
            val l = o.getJSONArray("lignes").let { a -> (0 until a.length()).map { a.getJSONArray(it) }.map { LecteurTexte.Ligne(it.getString(0), it.getDouble(1).toFloat(), it.getInt(2), it.getInt(3), it.getInt(4), it.getInt(5), it.getInt(6)) } }
            val h = File(f).name.removeSuffix(".png").split('_').firstNotNullOfOrNull { p -> fr.f4ioz.satcombo.sstv.SstvMode.byName(p) }?.height ?: img.height
            // The FSK id kept apart: the reading judged alone.
            val fi = memoire.ajoute(f, t.toLong(), sat, img.height, img.height >= h && !f.contains("partiel"), l, fr.f4ioz.satcombo.sstv.LecturesSstv.signature(px, img.width, img.height, h), if (System.getenv("SATME_BANC_FSK") == "1") id else "", "F4IOZ").first()
            if (lecteur != null) memoire.pourMoyenne(fi)?.let { c ->
                val ims = c.takeLast(fr.f4ioz.satcombo.sstv.LecturesSstv.COPIES_MAX).map { ImageIO.read(File(it.nom)) }.filter { it.width == img.width && it.height == img.height }.map { it.getRGB(0, 0, it.width, it.height, null, 0, it.width) }
                val lm = lecteur.lis(fr.f4ioz.satcombo.sstv.LecturesSstv.moyenne(ims, img.width, img.height), img.width, img.height)
                val ch = memoire.ajouteMoyenne(c, lm, "F4IOZ")
                println("MOYENNE de ${ims.size} : " + lm.take(4).map { it.texte } + " → ${ch.size} nommées ${ch.firstOrNull()?.elements?.emetteur}")
            }
            vrai[f] = v
        }
        println("REFAIT ${memoire.refait("F4IOZ").size}")
        val n = HashMap<String, Int>()
        File(d, "rejoue-lu.txt").printWriter().use { w -> for (f in memoire.toutes()) {
            val v = vrai.getValue(f.nom); val e = f.elements; val att = v.substringBefore('/')
            val cas = when { v == "?" -> if (e.emetteur.isEmpty()) "muet" else "sans-verite"; e.emetteur.isEmpty() -> if (att.isEmpty()) "vide-ok" else "manque"
                att.isEmpty() -> "invente-" + e.surete.code; e.emetteur == att -> "juste-" + e.surete.code; else -> "faux-" + e.surete.code }
            n.merge(cas, 1, Int::plus)
            w.println(listOf(cas, v, e.emetteur + (if (e.parCopies) " (copies)" else ""), e.correspondants, e.locators, e.report, File(f.nom).name.removePrefix("SatMe_SSTV_"), e.texte.take(160)).joinToString("\t"))
        } }
        println("REJOUE " + n.toSortedMap())
    }
}

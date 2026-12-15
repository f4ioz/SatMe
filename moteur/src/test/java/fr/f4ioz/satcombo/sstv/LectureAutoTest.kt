/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.sstv

import com.sun.net.httpserver.HttpServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.Random
import javax.imageio.ImageIO

/**
 * The autonomous reading of the slide numbers: the timetable from one
 * anchor, the footer numbers learnt by the station itself, the local AI
 * (a fake Ollama) and its validation — no picture of a future series needed.
 */
class LectureAutoTest {

    private val T0 = 1_794_251_000_000L
    private fun shot(nom: String, t: Long) = SstvMeta.SstvShot(fileName = nom, satName = "ISS", timeMs = t, mode = "Robot 36", complete = true)

    // ------------------------------------------------------------ timetable

    @Test fun un_seul_repere_numerote_les_autres_images_reelles_du_9_novembre() {
        // Times of the four real pictures (the end of each), slide 6 read: 5, 7 and 8 follow from the clock.
        val fin = mapOf(5 to 1_794_251_137_000L, 6 to 1_794_251_288_000L, 7 to 1_794_251_447_000L, 8 to 1_794_251_632_000L)
        val m = HoraireDiapos.ajuste(listOf(HoraireDiapos.Repere(fin.getValue(6) - 36_000L, 6)))!!
        for ((n, t) in fin) assertEquals("diapo $n", n, HoraireDiapos.diapoA(m, t - 36_000L, 40.0))
    }

    @Test fun la_boucle_continue_hors_de_vue_et_une_ancre_vaut_pour_toute_la_serie() {
        // One anchor: good for a whole loop (the announced period may be a few seconds off per slide).
        val m1 = HoraireDiapos.ajuste(listOf(HoraireDiapos.Repere(T0, 3)))!!
        for (k in listOf(1, 5, 11)) assertEquals(((3 - 1 + k) % 12) + 1, HoraireDiapos.diapoA(m1, T0 + k * 156_000L, 40.0))
        // Two anchors an hour apart (the ISS out of sight between): the period fitted, the count kept for days.
        val p = 157_000L
        val m = HoraireDiapos.ajuste(listOf(HoraireDiapos.Repere(T0, 3), HoraireDiapos.Repere(T0 + 24 * p, 3)))!!
        for (k in listOf(25, 29, 37, 70)) assertEquals(((3 - 1 + k) % 12) + 1, HoraireDiapos.diapoA(m, T0 + k * p, 40.0))
    }

    @Test fun une_derive_de_detection_de_40_s_est_acceptee_et_60_s_refusee() {
        val m = HoraireDiapos.ajuste(listOf(HoraireDiapos.Repere(T0, 3)))!!
        assertEquals(4, HoraireDiapos.diapoA(m, T0 + 156_000L + 38_000L, 40.0))
        assertEquals(0, HoraireDiapos.diapoA(m, T0 + 156_000L + 78_000L, 40.0))
    }

    @Test fun sur_les_4_images_reelles_une_seule_ancre_lue_et_les_trois_autres_deduites() {
        // Real pictures of 9 November (callsigns blanked), times from their sidecars; only slide 6 is known to the patterns.
        val d = Files.createTempDirectory("reel35").toFile()
        try {
            val noms = listOf("20261109_190537" to 5, "20261109_190808" to 6, "20261109_191047" to 7, "20261109_191352" to 8)
            val temps = mapOf("20261109_190537" to 1_794_251_137_163L, "20261109_190808" to 1_794_251_288_781L,
                "20261109_191047" to 1_794_251_447_948L, "20261109_191352" to 1_794_251_632_406L)
            val shots = noms.map { (n, _) ->
                File(javaClass.getResource("/sstv-serie35/$n.png")!!.toURI()).copyTo(File(d, "$n.png"))
                SstvMeta.SstvShot(fileName = "$n.png", satName = "ISS", timeMs = temps.getValue(n), mode = "Robot 36", complete = n != "20261109_190537")
            }
            val g = ClassementGalerie { f -> ImageIO.read(f).let { ClassementGalerie.Pixels(it.getRGB(0, 0, it.width, it.height, null, 0, it.width), it.width, it.height) } }
            val s35 = LectureDiapo.SERIE_35
            g.styles = listOf(LectureDiapo.Style(s35.nom, s35.barre, s35.bl, s35.bh, s35.zl, s35.nombres.filterKeys { it == 6 }, s35.rangs, s35.serie, s35.motifSerie, s35.sx, s35.sy, s35.sl))
            val e = g.etat(d, shots, attendre = true)
            assertEquals(listOf(0, 6, 0, 0), shots.map { e.analyses.getValue(it.fileName).lu })
            val m = HoraireDiapos.ajuste(ClassementSstv.reperes(e.groupes, e.analyses))
            val est = ClassementSstv.estime(e.groupes, m, { ClassementSstv.debut(it, e.analyses[it.fileName]) })
            val parNom = est.flatMap { gr -> gr.images.map { it.fileName to (gr.diapo to gr.origine) } }.toMap()
            for ((n, v) in noms) {
                val (d1, o) = parNom.getValue("$n.png")
                assertEquals("diapo de $n", v, d1)
                assertEquals(if (v == 6) ClassementSstv.Origine.LU else ClassementSstv.Origine.ESTIME, o)
            }
        } finally { d.deleteRecursively() }
    }

    // ------------------------------------------------------------ AI

    private fun serveur(reponse: () -> String, modeles: String = "qwen2.5vl:7b"): HttpServer {
        val s = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        s.createContext("/api/tags") { e -> val b = """{"models":[{"name":"$modeles"}]}""".toByteArray(); e.sendResponseHeaders(200, b.size.toLong()); e.responseBody.use { it.write(b) } }
        s.createContext("/api/version") { e -> val b = """{"version":"0.40.0"}""".toByteArray(); e.sendResponseHeaders(200, b.size.toLong()); e.responseBody.use { it.write(b) } }
        s.createContext("/api/chat") { e ->
            e.requestBody.readBytes()
            val c = reponse().replace("\\", "\\\\").replace("\"", "\\\"")
            val b = """{"message":{"role":"assistant","content":"$c"}}""".toByteArray(); e.sendResponseHeaders(200, b.size.toLong()); e.responseBody.use { it.write(b) }
        }
        s.start(); return s
    }

    @Test fun la_reponse_de_l_ia_est_lue_strictement() {
        assertEquals(LectureIa.Reponse(35, 7, 12), LectureIa.analyse("""{"serie":35,"diapo":7,"sur":12}"""))
        assertEquals(LectureIa.Reponse(35, 7, 12), LectureIa.analyse("```json\n{\"serie\":\"35\",\"diapo\":7,\"sur\":12}\n```"))
        assertNull(LectureIa.analyse("inconnu"))
        assertNull(LectureIa.analyse("""{"serie":35,"diapo":13,"sur":12}"""))
        assertNull(LectureIa.analyse("""{"serie":35,"diapo":0,"sur":12}"""))
        assertNull(LectureIa.analyse("Je pense que c'est la diapo 7"))
    }

    @Test fun ollama_joignable_et_modele_present_ou_non() {
        val s = serveur({ "inconnu" })
        try {
            val url = "http://127.0.0.1:${s.address.port}"
            val e = LectureIa({ url }, { "qwen2.5vl:7b" }).etat()
            assertTrue(e.joignable); assertTrue(e.modelePresent); assertEquals("0.40.0", e.version)
            assertFalse(LectureIa({ url }, { "autre:3b" }).etat().modelePresent)
        } finally { s.stop(0) }
        val e = LectureIa({ "http://127.0.0.1:1" }, { "qwen2.5vl:7b" }).etat()
        assertFalse(e.joignable)
    }

    private fun lu(nom: String, k: Int, n: Int, src: Int, serie: Int = 35) = LectureIa.Validation.Lu(nom, T0 + k * 156_000L, n, 12, serie, src)

    @Test fun une_lecture_ia_seule_n_est_pas_crue_mais_deux_qui_s_accordent_oui() {
        // No pattern read: one AI reading alone, nothing.
        assertTrue(LectureIa.Validation.accepte(listOf(lu("a", 0, 7, 2)), emptyList()).isEmpty())
        // Two AI readings on the same loop agree (slide 7, then 8 one slot later).
        val ok = LectureIa.Validation.accepte(listOf(lu("a", 0, 7, 2), lu("b", 1, 8, 2)), emptyList())
        assertEquals(setOf("a", "b"), ok.map { it.nom }.toSet())
        // One that disagrees with the clock is refused, the others kept.
        val mix = LectureIa.Validation.accepte(listOf(lu("a", 0, 7, 2), lu("b", 1, 8, 2), lu("c", 2, 3, 2)), emptyList())
        assertEquals(setOf("a", "b"), mix.map { it.nom }.toSet())
    }

    @Test fun la_vraie_periode_de_la_boucle_fait_croire_une_lecture_ia_eloignee() {
        // The loop really runs every 162.66 s (156 announced): a reading 14 slots after the pattern ones is right...
        val p = 162_660L
        fun l(nom: String, k: Int, n: Int, src: Int) = LectureIa.Validation.Lu(nom, T0 + k * p, n, 12, 35, src)
        val sures = listOf(l("m5", 0, 5, 0), l("m6", 1, 6, 0), l("m7", 2, 7, 0), l("m8", 3, 8, 0))
        val loin = l("ia", 14, 7, 2)
        val periode = HoraireDiapos.ajuste(sures.map { HoraireDiapos.Repere(it.debutMs, it.diapo) })!!.periodeS
        assertEquals(162.66, periode, 1.0)
        // ...believed with the fitted period, dropped with the announced one.
        assertEquals(listOf("ia"), LectureIa.Validation.accepte(listOf(loin), sures, periode).map { it.nom })
        assertTrue(LectureIa.Validation.accepte(listOf(loin), sures).isEmpty())
    }

    @Test fun l_ia_confirmee_par_les_motifs_et_refusee_si_mauvaise_serie_ou_hors_bornes() {
        val sures = listOf(lu("m", 0, 6, 0))
        assertEquals(1, LectureIa.Validation.accepte(listOf(lu("a", 1, 7, 2)), sures).size)
        assertEquals(0, LectureIa.Validation.accepte(listOf(lu("a", 1, 9, 2)), sures).size)
        assertEquals(0, LectureIa.Validation.accepte(listOf(lu("a", 1, 7, 2, serie = 36)), sures).size)
        assertEquals(0, LectureIa.Validation.accepte(listOf(LectureIa.Validation.Lu("a", T0 + 156_000L, 15, 12, 35, 2)), sures).size)
    }

    @Test fun la_file_lit_une_image_a_la_fois_en_arriere_plan_et_garde_le_resultat_en_prive() {
        val s = serveur({ """{"serie":35,"diapo":7,"sur":12}""" })
        val d = Files.createTempDirectory("ia").toFile()
        try {
            val url = "http://127.0.0.1:${s.address.port}"
            val png = File(d, "x.png")
            ImageIO.write(java.awt.image.BufferedImage(320, 240, java.awt.image.BufferedImage.TYPE_INT_RGB), "png", png)
            val f = LectureIaFile(LectureIa({ url }), { ClassementGalerie.Pixels(IntArray(320 * 240), 320, 240) }, File(d, "ia.json"))
            assertTrue(f.actif())
            f.demande(png)
            val fin = System.currentTimeMillis() + 15_000
            while (f.lue("x.png") == null && System.currentTimeMillis() < fin) Thread.sleep(50)
            assertEquals(7, f.lue("x.png")?.diapo)
            // Kept, and found again by a new file object.
            assertEquals(7, LectureIaFile(LectureIa({ url }), { null }, File(d, "ia.json")).lue("x.png")?.diapo)
            // Cut by the owner: not active.
            assertFalse(LectureIaFile(LectureIa({ url }), { null }, null, coupe = { true }).actif())
        } finally { s.stop(0); d.deleteRecursively() }
    }

    @Test fun le_thermometre_compte_le_lot_en_cours_et_estime_le_temps_restant() {
        val s = serveur({ """{"serie":35,"diapo":7,"sur":12}""" })
        val d = Files.createTempDirectory("ia").toFile()
        try {
            val url = "http://127.0.0.1:${s.address.port}"
            val f = LectureIaFile(LectureIa({ url }), { ClassementGalerie.Pixels(IntArray(320 * 240), 320, 240) }, null)
            val fichiers = (1..3).map { File(d, "i$it.png").also { p -> ImageIO.write(java.awt.image.BufferedImage(320, 240, java.awt.image.BufferedImage.TYPE_INT_RGB), "png", p) } }
            fichiers.forEach { f.demande(it) }
            assertEquals(3, f.lot().total)
            val fin = System.currentTimeMillis() + 20_000
            while (f.enAttente() > 0 && System.currentTimeMillis() < fin) Thread.sleep(50)
            val l = f.lot()
            assertEquals(3, l.total); assertEquals(3, l.faits); assertEquals(-1, l.etaS)
            // The queue empty: the next ask starts a new batch.
            f.demande(File(d, "autre.png"))
            assertEquals(1, f.lot().total); assertEquals(0, f.lot().faits)
        } finally { s.stop(0); d.deleteRecursively() }
    }

    @Test fun sans_ollama_la_file_reste_silencieuse() {
        val f = LectureIaFile(LectureIa({ "http://127.0.0.1:1" }), { null }, null)
        assertFalse(f.actif())
    }

    // ------------------------------------------------------------ pauses

    @Test fun la_lecture_ia_attend_avant_pendant_et_apres_un_passage() {
        var t = 1_000_000_000L
        val aos = t + 3_600_000L; val los = aos + 600_000L
        val p = PauseIa({ t }, { listOf(aos to los) })
        assertEquals("", p.raison())
        t = aos - 11 * 60_000L; assertEquals("", p.raison())
        t = aos - 9 * 60_000L; assertEquals("passage", p.raison())
        t = aos + 300_000L; assertEquals("passage", p.raison())
        t = los + 90_000L; assertEquals("passage", p.raison())
        t = los + 130_000L; assertEquals("", p.raison())
    }

    @Test fun la_lecture_ia_attend_si_l_autopilote_ou_le_decodeur_ou_la_charge() {
        var occ = ""; var dec = false; var ch = 0.1
        val p = PauseIa({ 0L }, { emptyList() }, { occ }, { dec }, { ch })
        assertEquals("", p.raison())
        occ = "autopilote ISS"; assertTrue(p.raison().startsWith("occupation"))
        occ = ""; dec = true; assertEquals("decodeur", p.raison())
        dec = false; ch = 0.9; assertEquals("charge", p.raison())
        ch = 0.2; assertFalse(p.enPause())
    }

    @Test fun la_file_ne_lit_rien_pendant_une_pause_puis_reprend() {
        val s = serveur({ """{"serie":35,"diapo":7,"sur":12}""" })
        val d = Files.createTempDirectory("pause").toFile()
        try {
            val url = "http://127.0.0.1:${s.address.port}"
            val png = File(d, "x.png")
            ImageIO.write(java.awt.image.BufferedImage(320, 240, java.awt.image.BufferedImage.TYPE_INT_RGB), "png", png)
            val pause = java.util.concurrent.atomic.AtomicBoolean(true)
            val f = LectureIaFile(LectureIa({ url }), { ClassementGalerie.Pixels(IntArray(320 * 240), 320, 240) }, null,
                pause = PauseIa({ 0L }, { emptyList() }, { if (pause.get()) "x" else "" }), pauseOccupeMs = 50L)
            f.demande(png)
            Thread.sleep(600)
            assertNull(f.lue("x.png"))
            pause.set(false)
            val fin = System.currentTimeMillis() + 15_000
            while (f.lue("x.png") == null && System.currentTimeMillis() < fin) Thread.sleep(50)
            assertEquals(7, f.lue("x.png")?.diapo)
        } finally { s.stop(0); d.deleteRecursively() }
    }

    @Test fun seules_les_images_recentes_de_la_serie_active_sont_mises_en_file() {
        val d = Files.createTempDirectory("hist").toFile()
        val s = serveur({ """{"serie":35,"diapo":7,"sur":12}""" })
        try {
            val url = "http://127.0.0.1:${s.address.port}"
            val t = 1_794_300_000_000L
            val vieux = "vieux.png"; val recent = "recent.png"; val autre = "autre.png"
            for (n in listOf(vieux, recent, autre)) ImageIO.write(java.awt.image.BufferedImage(320, 240, java.awt.image.BufferedImage.TYPE_INT_RGB), "png", File(d, n))
            val g = ClassementGalerie { f -> ClassementGalerie.Pixels(IntArray(320 * 240), 320, 240) }
            // The AI waits (paused): we only look at what is queued.
            val f = LectureIaFile(LectureIa({ url }), { null }, null, pause = PauseIa({ 0L }, { emptyList() }, { "x" }), pauseOccupeMs = 1_000_000L)
            g.ia = f; g.horloge = { t }
            g.iaDans = { it.fileName != autre }
            val shots = listOf(shot(vieux, t - 3 * 86_400_000L), shot(recent, t - 3_600_000L), shot(autre, t - 3_600_000L))
            g.etat(d, shots, attendre = true)
            assertEquals(1, f.enAttente())
            // On request, the old ones too.
            assertEquals(2, g.lireHistorique(d, shots))
        } finally { s.stop(0); d.deleteRecursively() }
    }

    // ------------------------------------------------------------ learning, end to end

    private fun hasard(g: Long) = Random(g)

    /** The slides sent (series 34's patterns exist for these). */
    private val SLIDES = listOf(1, 2, 3, 4, 7, 8, 9, 10, 11, 12)

    /** A series 34 footer of slide [n] on dark noise, built from the full style's patterns. */
    private fun pied(n: Int, graine: Long): IntArray {
        val st = LectureDiapo.SERIE_34; val r = hasard(graine)
        val px = IntArray(320 * 240) { val v = (14 + r.nextGaussian() * 6).toInt().coerceIn(0, 255); (0xFF shl 24) or (v shl 16) or (v shl 8) or v }
        fun peint(m: FloatArray, w: Int, x0: Int, y0: Int) {
            for (i in m.indices) { val x = x0 + i % w; val y = y0 + i / w; if (x in 0..319 && y in 0..239) {
                val v = (m[i] + r.nextGaussian() * 6).toInt().coerceIn(0, 255); px[y * 320 + x] = (0xFF shl 24) or (v shl 16) or (v shl 8) or v } }
        }
        // The slide's own picture: blocks of grey fixed by its number (copies of a slide alike, slides unlike).
        val q = Random(n * 7919L)
        for (cy in 2 until 28) for (cx in 2 until 28) { val v = 40 + q.nextInt(200); for (y in cy * 5 until cy * 5 + 5) for (x in cx * 10 until cx * 10 + 10)
            if (x < 320 && y < 200) px[y * 320 + x] = (0xFF shl 24) or (v shl 16) or (v shl 8) or v }
        peint(st.nombres.getValue(n), st.zl, 174 - st.zl, 219)
        peint(st.barre, st.bl, 174, 219)
        peint(st.motifSerie!!, st.sl, 174 + st.sx, 219 + st.sy)
        return px
    }

    /** Series 34's style knowing only slides 1 to 4: the others are what the station must learn. */
    private fun styleIncomplet() = LectureDiapo.SERIE_34.let { s ->
        LectureDiapo.Style("34", s.barre, s.bl, s.bh, s.zl, s.nombres.filterKeys { it in 1..4 }, s.rangs, s.serie, s.motifSerie, s.sx, s.sy, s.sl)
    }

    @Test fun une_serie_de_12_diapos_jouee_deux_fois_s_apprend_toute_seule() {
        val d = Files.createTempDirectory("appr").toFile()
        try {
            val styles = listOf(styleIncomplet())
            val shots = ArrayList<SstvMeta.SstvShot>()
            for (boucle in 0..2) for (n in SLIDES) {
                val nom = "b${boucle}_$n.png"
                val b = java.awt.image.BufferedImage(320, 240, java.awt.image.BufferedImage.TYPE_INT_RGB)
                val px = pied(n, boucle * 100L + n)
                b.setRGB(0, 0, 320, 240, px, 0, 320); ImageIO.write(b, "png", File(d, nom))
                shots += shot(nom, T0 + (boucle * 12 + n - 1) * 156_000L + 36_000L)
            }
            val appris = Appris(File(d, "appris.json"))
            val g = ClassementGalerie { f -> ImageIO.read(f).let { ClassementGalerie.Pixels(it.getRGB(0, 0, 320, 240, null, 0, 320), 320, 240) } }
            g.appris = appris; g.styles = styles
            val e0 = g.etat(d, shots, attendre = true)
            // Only 1 to 4 read at first, in each of the three loops.
            for (s in shots) { val n = s.fileName.substringAfter('_').removeSuffix(".png").toInt(); assertEquals(if (n <= 4) n else 0, e0.analyses.getValue(s.fileName).lu) }
            fun estimes(e: ClassementGalerie.Etat): List<ClassementSstv.Groupe> {
                val m = HoraireDiapos.ajuste(ClassementSstv.reperes(e.groupes, e.analyses))
                return ClassementSstv.estime(e.groupes, m, { ClassementSstv.debut(it, e.analyses[it.fileName]) })
            }
            val est = estimes(e0)
            // The copies of a slide in the three loops make one group: 10 slides.
            assertEquals(10, est.count { it.diapo > 0 })
            assertTrue(est.filter { it.origine == ClassementSstv.Origine.ESTIME }.all { g1 -> g1.images.first().fileName.substringAfter('_').removeSuffix(".png").toInt() == g1.diapo })
            // The station learns from the deduced ones.
            assertTrue(g.apprends(d, e0, est, fiable = true) > 0)
            val e1 = g.etat(d, shots, attendre = true)
            var lus = 0
            for (s in shots) {
                val n = s.fileName.substringAfter('_').removeSuffix(".png").toInt()
                val a = e1.analyses.getValue(s.fileName)
                assertTrue("${s.fileName} lu ${a.lu}", a.lu == 0 || a.lu == n)
                if (a.lu == n && n > 4) { lus++; assertEquals(2, a.source) }
            }
            // The third loop's 8 unknown slides at least are now read by what was learnt (the first two gave the examples).
            assertTrue("lues par l'appris : $lus", lus >= 6)
            // Kept in private, and found again.
            assertTrue(Appris(File(d, "appris.json")).actifs("34").size >= 6)
        } finally { d.deleteRecursively() }
    }

    @Test fun un_exemple_qui_ne_ressemble_pas_aux_autres_ou_plat_est_refuse() {
        val ap = Appris()
        val h = LectureDiapo.SERIE_34.bh
        val g5 = LectureDiapo.gris(pied(7, 1), 320, 240)
        val g6 = LectureDiapo.gris(pied(8, 2), 320, 240)
        val z5 = ap.zone(g5, 174, 219, h); val z6 = ap.zone(g6, 174, 219, h)
        assertTrue(ap.apprend("s", 5, z5, h, "a"))
        // The same picture twice is not two examples.
        assertFalse(ap.apprend("s", 5, z5, h, "a"))
        // A 6 given as a 5: unlike, refused.
        assertFalse(ap.apprend("s", 5, z6, h, "b"))
        // A flat zone: refused.
        assertFalse(ap.apprend("s", 9, FloatArray(Appris.ZL * h) { 20f }, h, "c"))
        assertEquals(0, ap.actifs("s").size)
    }

    // ------------------------------------------------------------ zone

    @Test fun la_zone_encadree_se_garde_en_prive_et_se_refuse_si_elle_n_est_pas_un_nombre() {
        val d = Files.createTempDirectory("zones").toFile()
        try {
            val z = ZonesSstv(File(d, "z.json"))
            assertTrue(z.definit("ISS", 35, ZonesSstv.Zone(270, 168, 16, 20)))
            assertFalse(z.definit("ISS", 35, ZonesSstv.Zone(0, 0, 300, 200)))
            assertFalse(z.definit("ISS", 35, ZonesSstv.Zone(310, 168, 16, 20)))
            // Found again by another object, the series' own zone before the satellite's.
            assertEquals("ISS:35", ZonesSstv(File(d, "z.json")).pour("iss", 35)?.first)
            assertNull(ZonesSstv(File(d, "z.json")).pour("ISS", 36))
            z.definit("ISS", 0, ZonesSstv.Zone(1, 1, 10, 10))
            assertEquals("ISS:*", z.pour("ISS", 36)?.first)
            assertTrue(z.efface("ISS:*")); assertNull(z.pour("ISS", 36))
        } finally { d.deleteRecursively() }
    }

    @Test fun les_images_d_une_serie_sans_style_se_lisent_sur_la_zone_encadree() {
        val d = Files.createTempDirectory("zlect").toFile()
        try {
            val st = LectureDiapo.SERIE_34
            val zone = ZonesSstv.Zone(174 - st.zl, 219, st.zl, st.bh)
            val ap = Appris(File(d, "a.json"))
            val zs = ZonesSstv(null); zs.definit("ISS", 0, zone)
            val cle = ZonesSstv.style("ISS:*")
            val shots = ArrayList<SstvMeta.SstvShot>()
            for (boucle in 0..2) for (n in SLIDES) {
                val px = pied(n, boucle * 100L + n)
                // Two loops teach what the owner and the station know; the third is read.
                if (boucle < 2) ap.apprend(cle, n, ap.zone(LectureDiapo.gris(px, 320, 240), zone.x + zone.w, zone.y, zone.h, zone.w), zone.h, "b${boucle}_$n", zone.w)
                val nom = "b${boucle}_$n.png"
                val b = java.awt.image.BufferedImage(320, 240, java.awt.image.BufferedImage.TYPE_INT_RGB)
                b.setRGB(0, 0, 320, 240, px, 0, 320); ImageIO.write(b, "png", File(d, nom))
                shots += shot(nom, T0 + (boucle * 12 + n - 1) * 156_000L + 36_000L)
            }
            val g = ClassementGalerie { f -> ImageIO.read(f).let { ClassementGalerie.Pixels(it.getRGB(0, 0, 320, 240, null, 0, 320), 320, 240) } }
            g.styles = emptyList(); g.appris = ap; g.zones = zs
            val e = g.etat(d, shots, attendre = true)
            var lus = 0
            for (s in shots) {
                val n = s.fileName.substringAfter('_').removeSuffix(".png").toInt()
                val a = e.analyses.getValue(s.fileName)
                assertTrue("${s.fileName} lu ${a.lu}", a.lu == 0 || a.lu == n)
                if (a.lu == n) lus++
            }
            assertTrue("lues sur la zone : $lus", lus >= 25)
            // No zone: nothing read.
            val g2 = ClassementGalerie { f -> ImageIO.read(f).let { ClassementGalerie.Pixels(it.getRGB(0, 0, 320, 240, null, 0, 320), 320, 240) } }
            g2.styles = emptyList(); g2.appris = ap
            assertTrue(g2.etat(d, shots, attendre = true).analyses.values.all { it.lu == 0 })
        } finally { d.deleteRecursively() }
    }

    @Test fun les_lectures_sur_24_ne_sont_pas_jugees_par_celles_sur_12() {
        val p = HoraireDiapos.PERIODE_ANNONCEE_S
        val sur12 = listOf(LectureIa.Validation.Lu("a", T0, 3, 12, 35, 0), LectureIa.Validation.Lu("b", T0 + (p * 1000).toLong(), 4, 12, 35, 0))
        fun l(nom: String, k: Int, n: Int) = LectureIa.Validation.Lu(nom, T0 + 6 * 3_600_000L / 100 + (k * p * 1000).toLong(), n, 24, 35, 2)
        val ok = LectureIa.Validation.accepte(listOf(l("x", 0, 20), l("y", 1, 21), l("z", 2, 22)), sur12, p)
        assertEquals(listOf("x", "y", "z"), ok.map { it.nom })
    }
}

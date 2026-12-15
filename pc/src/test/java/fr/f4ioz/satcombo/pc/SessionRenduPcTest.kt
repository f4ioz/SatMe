/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.domain.CadreSstv
import fr.f4ioz.satcombo.domain.JournalPassage
import fr.f4ioz.satcombo.domain.JournalPassage.Marque
import fr.f4ioz.satcombo.domain.JournalPassage.TypeMarque
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import fr.f4ioz.satcombo.domain.SourcePcm
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

/** A session's video: its words, its frames' plan in both modes, its frames, its MP4. */
class SessionRenduPcTest {

    private val t0 = 1_792_510_800_000L   // 2026-10-20 15:40 UTC
    private val echantillons = File(System.getenv("SATME_SESSION") ?: "build/session-echantillons").apply { mkdirs() }

    /** A picture received: bands of colour, numbered by its shade. */
    private fun photo(n: Int): String {
        val b = BufferedImage(320, 240, BufferedImage.TYPE_INT_RGB)
        val g = b.createGraphics()
        for (k in 0 until 8) { g.color = Color.getHSBColor((n * 0.21f + k * 0.1f) % 1f, 0.7f, 0.95f); g.fillRect(0, k * 30, 320, 30) }
        g.color = Color.WHITE; g.font = g.font.deriveFont(60f); g.drawString("SSTV $n", 40, 140); g.dispose()
        val f = File(echantillons, "photo-$n.png"); ImageIO.write(b, "png", f); return f.path
    }

    /** Three passes of 6 minutes, 95 minutes apart, over France; pictures in the first and the last, a contact in the second. */
    private fun scenes(vignettes: Boolean = true, police: Float = 1f, tz: java.util.TimeZone = LegendePc.UTC, avecSon: Boolean = false): List<RenduPc.Scene> = (0..2).map { k ->
        val de = t0 + k * 95 * 60_000L
        val sol = (0..24).map { s -> val f = s / 24.0; JournalPassage.Sol(de + s * 15_000L, 60.0 - 28 * f, -18.0 + 8 * k + 32 * f, 420.0) }
        val e = JournalPassage.Entree(25544, "ISS", de, de + 360_000L, "JN18DU",
            enregistrements = if (avecSon && k == 1) listOf("qso.wav") else emptyList(),
            points = (0..6).map { JournalPassage.Point(de + it * 60_000L, (300.0 + it * 20) % 360, if (it <= 3) 5.0 + it * 15 else 50.0 - (it - 3) * 15) })
        val marques = when (k) {
            0 -> listOf(Marque(TypeMarque.SSTV, de + 60_000L, de + 96_000L, "Robot 36", fichier = photo(1)))
            1 -> listOf(Marque(TypeMarque.QSO, de + 150_000L, de + 150_000L, "F5XYZ", lat = 43.6, lon = 1.4))
            else -> listOf(Marque(TypeMarque.SSTV, de + 90_000L, de + 126_000L, "Robot 36", fichier = photo(2)),
                Marque(TypeMarque.SSTV, de + 200_000L, de + 236_000L, "Robot 36", fichier = photo(3)))
        }
        RenduPc.Scene(e, emptyList(), marques, "F4IOZ", sol = sol, qth = 48.85 to 2.35, etiquetteQth = "F4IOZ · JN18DU",
            paysage = true, surGlobe = true, styleGlobe = "cartoon", resolution = "XS", police = police, fuseau = tz).also { sc ->
            // Between the passes: an orbit of 92 minutes, inclined 51.6°, the Earth turning under it.
            sc.horsTrace = { t ->
                val a = 2 * Math.PI * (t - t0) / (92 * 60_000.0)
                val la = Math.toDegrees(Math.asin(Math.sin(Math.toRadians(51.6)) * Math.sin(a)))
                val lo = Math.toDegrees(Math.atan2(Math.cos(Math.toRadians(51.6)) * Math.sin(a), Math.cos(a))) - (t - t0) / 240_000.0 - 20
                JournalPassage.Sol(t, la, ((lo + 540) % 360) - 180, 420.0)
            }
        }
    }

    @Test
    fun la_demande_dit_les_passages_le_mode_et_les_allures() {
        fun lit(vararg kv: Pair<String, String>) = SessionRenduPc.parametres { k -> kv.toMap()[k].orEmpty() }
        val d = lit()
        assertEquals(emptyList<String>(), d.ids); assertEquals("passages", d.mode)
        assertEquals(SessionRenduPc.Vitesses(1000.0, 20.0, 3.0), d.v)
        assertNull(d.titre); assertTrue(!d.vignettes)
        val c = lit("ids" to " 25544_1, 25544_2,,25544_1 ", "mode" to "continu", "vHors" to "5000", "vPassage" to "50", "vImage" to "1.5",
            "titre" to "  Ma semaine ", "vignettes" to "1")
        assertEquals(listOf("25544_1", "25544_2"), c.ids); assertEquals("continu", c.mode)
        assertEquals(SessionRenduPc.Vitesses(5000.0, 50.0, 1.5), c.v)
        assertEquals("Ma semaine", c.titre); assertTrue(c.vignettes)
        // Held to their bounds.
        assertEquals(SessionRenduPc.Vitesses(20_000.0, 500.0, 100.0), lit("vHors" to "1e9", "vPassage" to "9999", "vImage" to "400").v)
        assertEquals(SessionRenduPc.Vitesses(1.0, 1.0, 0.5), lit("vHors" to "0.1", "vPassage" to "0.2", "vImage" to "0.1").v)
        assertEquals(SessionRenduPc.Vitesses(1000.0, 20.0, 3.0), lit("vHors" to "abc", "vPassage" to "-4", "vImage" to "NaN").v)
        // The old words when the new ones are missing: vPassage = vitesse, vHors = vitesse × entre (10 by default).
        assertEquals(SessionRenduPc.Vitesses(300.0, 30.0, 3.0), lit("vitesse" to "30").v)
        assertEquals(SessionRenduPc.Vitesses(1500.0, 30.0, 3.0), lit("vitesse" to "30", "entre" to "50").v)
        assertEquals(SessionRenduPc.Vitesses(700.0, 30.0, 3.0), lit("vitesse" to "30", "entre" to "50", "vHors" to "700").v)
        assertEquals(SessionRenduPc.Vitesses(20_000.0, 500.0, 3.0), lit("vitesse" to "6000").v)
        assertEquals("passages", lit("mode" to "autre").mode)
    }

    /** Real time per video time between each frame and the next, by frame. */
    private fun allures(plan: List<SessionRenduPc.Trame>) = plan.zipWithNext().map { (a, b) -> (b.t - a.t) * SessionRenduPc.FPS / 1000.0 }

    @Test
    fun le_plan_des_images_dans_les_deux_modes() {
        val sc = scenes()
        val f = sc.map { (it.e.debutMs - 30_000L)..(it.e.finMs + 30_000L) }
        val actifs = SessionRenduPc.actifs(sc)
        // The three pictures (the contact has no sound recorded): 3 s around each.
        assertEquals(3, actifs.size); assertEquals(sc[0].e.debutMs + 57_000L, actifs[0].first)
        // « passages »: a turn between two, the passes' frames in order.
        val p = SessionRenduPc.plan(f, actifs, "passages", SessionRenduPc.Vitesses())
        assertEquals(2 * SessionRenduPc.tourne(1.5), p.count { it is SessionRenduPc.Trame.Tourne })
        assertTrue(p.zipWithNext().all { (a, b) -> b.t >= a.t })
        // « continu »: the time runs on, from the first pass's start to the last one's end.
        val c = SessionRenduPc.plan(f, actifs, "continu", SessionRenduPc.Vitesses())
        assertTrue(c.zipWithNext().all { (a, b) -> b.t > a.t })
        assertEquals(f.first().first, c.first().t); assertEquals(f.last().last, c.last().t)
        for (i in f.indices) assertTrue(c.any { it is SessionRenduPc.Trame.Passe && it.i == i })
        // Frames per real minute: many more while a picture comes than in the rest of the pass, and in the pass than outside.
        fun parMinute(dans: (Long) -> Boolean): Double {
            val n = c.count { dans(it.t) }
            var reel = 0L; var t = f.first().first
            while (t < f.last().last) { if (dans(t)) reel += 1000; t += 1000 }
            return n / (reel / 60_000.0)
        }
        val image = parMinute { t -> actifs.any { t in it } }
        val passe = parMinute { t -> f.any { t in it } && actifs.none { t in it } }
        val dehors = parMinute { t -> f.none { t in it } }
        assertTrue("image $image, passe $passe", image > passe * 3)
        assertTrue("passe $passe, dehors $dehors", passe > dehors * 10)
        // Far from the passes, the pace is vHors: ×1000, 125 s a frame.
        assertTrue(allures(c).count { Math.abs(it - 1000.0) < 1 } > 10)
    }

    @Test
    fun hors_passage_avant_l_aos_et_apres_le_los_pendant_le_passage_de_l_aos_au_los() {
        // One pass, 5 minutes before its AOS and after its LOS: the margins at « Hors passage », AOS → LOS at « Pendant le passage ».
        fun un(v: SessionRenduPc.Vitesses, son: Boolean = false, entendus: List<LongRange>? = null, k: Int = 0) =
            SessionRenduPc.Session(scenes(avecSon = son).drop(k).take(1), "passages", v, ouverture = false, recap = false,
                avant = 300_000L, apres = 300_000L, son = son, entendus = entendus)
        val e = scenes()[0].e
        val s = un(SessionRenduPc.Vitesses(hors = 2000.0, passage = 20.0))
        val al = SessionRenduPc.allure(s)
        assertEquals(2000.0, al.a(e.debutMs - 250_000L), 1e-9); assertEquals(2000.0, al.a(e.finMs + 250_000L), 1e-9)
        assertEquals(20.0, al.a(e.debutMs + 200_000L), 1e-9); assertEquals(20.0, al.a(e.debutMs), 1e-9)
        assertTrue(al.morceaux.any { it.first == e.debutMs && it.third == 20.0 })
        // Quickly reached: ×1000 about 100 s of real time before the AOS (gently, it would take 8 minutes).
        assertEquals(20.0 + SessionRenduPc.EASE_HORS * 98, al.a(e.debutMs - 98_000L), 1e-6)
        // The video's length follows « Hors passage »: clearly shorter from ×20 to ×200 to ×2000.
        val d = listOf(20.0, 200.0, 2000.0).map { SessionRenduPc.chronologie(un(SessionRenduPc.Vitesses(hors = it, passage = 20.0))).secondes }
        assertTrue("$d", d[0] > d[1] + 20 && d[1] > d[2] + 2)
        // 600 s of margins at ×20 = 30 s: the pass alone (360 s at ×20 = 18 s, its picture slowed) and the margins.
        assertEquals(30.0, d[0] - d[2], 3.0)
        // Nothing in the pass jumped over: a frame at most one pass step after the AOS, the pass frame by frame at ×20 (2.5 s).
        val plan = SessionRenduPc.plan(s)
        assertTrue(plan.first { it.t >= e.debutMs }.t - e.debutMs <= 5_000L)
        assertTrue(plan.zipWithNext().filter { (a, b) -> a.t >= e.debutMs && b.t <= e.finMs }.all { (a, b) -> b.t - a.t <= 2_500L })
        // « Pendant le passage » ×1: real time from the AOS to the LOS, the sound normal; the margins still quick.
        val reel = SessionRenduPc.chronologie(un(SessionRenduPc.Vitesses(hors = 1000.0, passage = 1.0, image = 1.0), son = true, k = 1))
        val e1 = scenes()[1].e
        for (t in e1.debutMs..e1.finMs step 10_000L) { assertTrue("$t", reel.allure.reel(t)); assertTrue(reel.allure.entendu(t, false)) }
        assertTrue(!reel.allure.reel(e1.debutMs - 60_000L)); assertEquals(1000.0, reel.allure.a(e1.debutMs - 250_000L), 1e-9)
        assertEquals(360.0, reel.secondes, 5.0)
        // The heard sound held to ×4 only from the AOS to the LOS: a recording heard from 25 s before the AOS doesn't slow the margin.
        val tot = (e1.debutMs - 25_000L)..(e1.debutMs + 60_000L)
        val cap = SessionRenduPc.allure(un(SessionRenduPc.Vitesses(hors = 20.0, passage = 20.0), son = true, entendus = listOf(tot), k = 1))
        assertEquals(20.0, cap.a(e1.debutMs - 20_000L), 1e-9); assertTrue(!cap.entendu(e1.debutMs - 20_000L, true))
        assertEquals(SessionRenduPc.SON_MAX, cap.a(e1.debutMs + 30_000L), 1e-9); assertTrue(cap.entendu(e1.debutMs + 30_000L, true))
        // « Hors passage » ×4 itself: the margin heard there (×4 at most).
        val lent = SessionRenduPc.allure(un(SessionRenduPc.Vitesses(hors = 4.0, passage = 20.0), son = true, entendus = listOf(tot), k = 1))
        assertTrue(lent.entendu(e1.debutMs - 20_000L, true))
        // « Continu »: between two passes « Hors passage » too.
        val c = SessionRenduPc.Session(scenes(), "continu", SessionRenduPc.Vitesses(hors = 2000.0, passage = 20.0))
        val sc = c.scenes
        assertEquals(2000.0, SessionRenduPc.allure(c).a((sc[0].e.finMs + sc[1].e.debutMs) / 2), 1e-9)
    }

    @Test
    fun l_allure_change_sans_a_coup() {
        val sc = scenes()
        val f = sc.map { (it.e.debutMs - 120_000L)..(it.e.finMs + 120_000L) }
        val pp = sc.map { it.e.debutMs..it.e.finMs }
        for (mode in listOf("continu", "passages")) for (v in listOf(SessionRenduPc.Vitesses(), SessionRenduPc.Vitesses(20_000.0, 500.0, 0.5), SessionRenduPc.Vitesses(50.0, 100.0, 100.0))) {
            val plan = SessionRenduPc.plan(f, SessionRenduPc.actifs(sc), mode, v, passages = pp)
            val allure = SessionRenduPc.Allure(f, SessionRenduPc.actifs(sc), mode == "continu", v, passages = pp)
            // From AOS to LOS, from one frame to the next, the pace changes by about e^(±EASE / FPS) at most (×0.75 … ×1.28),
            // never a jump; outside (the margins, between two) quicker, ×2.25 at most up, ×0.2 at least down.
            val k = Math.exp(SessionRenduPc.EASE / SessionRenduPc.FPS) * 1.02; val kBas = 1 - SessionRenduPc.EASE / SessionRenduPc.FPS - 0.01
            val kHors = 1 + SessionRenduPc.EASE_HORS / SessionRenduPc.FPS + 0.01
            fun dans(t: Long) = pp.any { t in it }
            plan.filter { it !is SessionRenduPc.Trame.Tourne }.zipWithNext().filter { (a, b) -> mode == "continu" || (a as? SessionRenduPc.Trame.Passe)?.i == (b as? SessionRenduPc.Trame.Passe)?.i }
                .forEach { (a, b) ->
                    val r = allure.a(b.t) / allure.a(a.t)
                    if (dans(a.t) && dans(b.t)) assertTrue("$mode $v ${a.t - t0} → ${b.t - t0}: ×$r", r <= k && r >= kBas)
                    else assertTrue("$mode $v hors ${a.t - t0} → ${b.t - t0}: ×$r", r <= kHors && r >= 0.2)
                }
            // Nothing from the AOS to the LOS jumped over: the first frame in a pass within a frame's step of its AOS.
            for (p in pp) {
                val premier = plan.first { it.t >= p.first }
                assertTrue("$mode $v ${premier.t - p.first}", premier.t - p.first <= 2 * 1000.0 / SessionRenduPc.FPS * v.passage)
            }
            // « Hors passage » reached in the 2-minute margins (×1000 at least half of the way when asked).
            assertTrue(plan.any { !dans(it.t) && allure.a(it.t) >= minOf(v.hors, 1000.0) - 1e-6 })
            // Each pace is reached.
            assertTrue(plan.any { Math.abs(allure.a(it.t) - v.image) < 1e-6 })
        }
    }

    private fun proche(c: Int, cible: Color, tol: Int) =
        Math.abs(((c shr 16) and 255) - cible.red) <= tol && Math.abs(((c shr 8) and 255) - cible.green) <= tol && Math.abs((c and 255) - cible.blue) <= tol

    @Test
    fun les_images_de_la_session() {
        val s = SessionRenduPc.Session(scenes(), "passages", SessionRenduPc.Vitesses(passage = 30.0), titre = null, vignettes = true)
        assertEquals(3, s.images.size)
        val w = 1280; val h = 720
        val plan = SessionRenduPc.plan(s)
        // The last pass, its second picture arriving: the strip holds the two before it.
        val arrive = plan.first { it is SessionRenduPc.Trame.Passe && it.i == 2 && it.t >= s.scenes[2].e.debutMs + 215_000L }
        val img = SessionRenduPc.image(s, arrive, w, h)
        ImageIO.write(img, "png", File(echantillons, "session-image-arrive.png"))
        // The strip, bottom right of the view: the picture's colours, framed in orange.
        val dp = RenduPc.echelle(w, h); val haut = RenduPc.hautVue(w, h, s.scenes[2]).toFloat()
        var orange = 0
        for (y in (haut - 50 * dp).toInt() until haut.toInt()) for (x in (w - 200 * dp).toInt() until w) if (proche(img.getRGB(x, y), RenduPc.SSTV, 30)) orange++
        assertTrue("strip $orange", orange > 50)
        // The turn to the second pass, its card in the middle.
        val tourne = plan.filterIsInstance<SessionRenduPc.Trame.Tourne>().first { it.i == 1 && it.k >= 0.45 }
        val ti = SessionRenduPc.image(s, tourne, w, h)
        ImageIO.write(ti, "png", File(echantillons, "session-transition.png"))
        // Inside the card, above its words: dark.
        val dans = Color(ti.getRGB(w / 2, (haut / 2 - 30 * dp).toInt()))
        assertTrue("$dans", dans.red < 70 && dans.green < 70)
        // Turning: the camera half way, different from both ends.
        val a = SessionRenduPc.image(s, plan.filterIsInstance<SessionRenduPc.Trame.Tourne>().first { it.i == 1 }, w, h)
        val b = SessionRenduPc.image(s, plan.filterIsInstance<SessionRenduPc.Trame.Tourne>().last { it.i == 1 }, w, h)
        assertTrue(a.getRGB(0, 0, w, h, null, 0, w).contentEquals(b.getRGB(0, 0, w, h, null, 0, w)).not())
        // « continu », between two passes: the satellite where its elements put it.
        val c = SessionRenduPc.Session(scenes(), "continu", SessionRenduPc.Vitesses(hors = 6000.0, passage = 600.0), vignettes = true)
        val entre = SessionRenduPc.plan(c).filterIsInstance<SessionRenduPc.Trame.Entre>().let { it[it.size / 2] }
        ImageIO.write(SessionRenduPc.image(c, entre, w, h), "png", File(echantillons, "session-entre.png"))
        ImageIO.write(SessionRenduPc.titre(s, w, h), "png", File(echantillons, "session-titre.png"))
        // Larger texts, the PC's own time: the turn's card and the caption.
        val s2 = SessionRenduPc.Session(scenes(police = 2f, tz = java.util.TimeZone.getTimeZone("Europe/Paris")), "passages", SessionRenduPc.Vitesses(passage = 30.0), vignettes = true, transition = 3.0)
        val p2 = SessionRenduPc.plan(s2)
        assertEquals(2 * 24, p2.count { it is SessionRenduPc.Trame.Tourne })
        ImageIO.write(SessionRenduPc.image(s2, p2.filterIsInstance<SessionRenduPc.Trame.Tourne>().first { it.i == 2 && it.k >= 0.45 }, w, h), "png",
            File(echantillons, "session-transition-police2-locale.png"))
        ImageIO.write(SessionRenduPc.titre(s2, w, h), "png", File(echantillons, "session-titre-police2.png"))
        val m = SessionRenduPc.bilan(s, w, h)
        ImageIO.write(m, "png", File(echantillons, "session-bilan.png"))
        var couleurs = 0
        for (y in 0 until h step 4) for (x in 0 until w step 4) if (Color(m.getRGB(x, y)).let { maxOf(it.red, it.green, it.blue) - minOf(it.red, it.green, it.blue) > 120 }) couleurs++
        assertTrue("mosaic $couleurs", couleurs > 2000)
    }

    private fun duree(ff: String, f: File): Double = ProcessBuilder(ff.replace("ffmpeg", "ffprobe"), "-v", "error", "-show_entries", "format=duration", "-of", "csv=p=0", f.path)
        .redirectErrorStream(true).start().inputStream.bufferedReader().readText().trim().toDouble()

    @Test
    fun la_session_en_video_dans_les_deux_modes() {
        val ff = RenduPc.ffmpeg() ?: return
        for ((mode, v) in listOf("passages" to SessionRenduPc.Vitesses(passage = 100.0, image = 20.0), "continu" to SessionRenduPc.Vitesses(10_000.0, 500.0, 50.0))) {
            val s = SessionRenduPc.Session(scenes(), mode, v, titre = "Essai", vignettes = true)
            val n = SessionRenduPc.trames(s)
            val mp4 = SessionRenduPc.video(s, File(echantillons, "session-$mode.mp4")) {}
            assertTrue(mode, mp4 != null && mp4.length() > 10_000)
            val d = duree(ff, mp4!!)
            assertEquals(mode, n.toDouble() / SessionRenduPc.FPS, d, 0.5)
            // The card 3 s and the mosaic 6 s around the passes.
            assertTrue("$mode $d s", d > 9.5 && d < 60)
        }
    }

    @Test
    fun la_route_fabrique_la_session() {
        val dossier = File(System.getProperty("java.io.tmpdir"), "satme-session-" + System.nanoTime()).apply { mkdirs() }
        val portee = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default)
        try {
            val st = StationPc(fr.f4ioz.satcombo.plateforme.StockageMemoire(), Catalogue(File(dossier, "cache"), enLigne = false), PortsSeriePc(), portee)
            val carnet = CarnetPc(st, fr.f4ioz.satcombo.data.LogStore(File(dossier, "qso_log.json")))
            val son = SonStation(SonPc(), st, File(dossier, "enregistrements"), File(dossier, "sstv"))
            val j = JournalPc(st, carnet, son, File(dossier, "journal"))
            val web = JournalWebPc(j, st, dossier)
            val es = (0..1).map { k ->
                val de = t0 + k * 95 * 60_000L
                JournalPassage.Entree(27607, "SO-50", de, de + 240_000L, "JN18FS",
                    points = (0..4).map { JournalPassage.Point(de + it * 60_000L, 100.0 + it * 10, 5.0 + it * 8) }).also { j.rangement.enregistre(it) }
            }
            fun lit(route: String, p: Map<String, String>) = org.json.JSONObject(String(web.sert(route) { p[it].orEmpty() }.corps))
            // Nothing known: said so.
            assertEquals("vide", lit("/fabrique-session", mapOf("ids" to "inconnu_1")).optString("raison").let { if (RenduPc.ffmpeg() == null) "vide" else it })
            if (RenduPc.ffmpeg() == null) return
            val r = lit("/fabrique-session", mapOf("ids" to es.joinToString(",") { it.id } + ",inconnu_2", "mode" to "passages", "vitesse" to "100",
                "res" to "XS", "format" to "paysage", "style" to "vintage", "villes" to "capitales", "vignettes" to "1", "ouverture" to "1", "recap" to "0"))
            assertTrue(r.toString(), r.getBoolean("ok")); assertEquals(2, r.getInt("passages"))
            var tr: org.json.JSONObject
            do { Thread.sleep(200); tr = lit("/travail", mapOf("n" to r.getString("travail"))) } while (!tr.getBoolean("fini"))
            assertTrue(tr.toString(), tr.getBoolean("ok"))
            val mp4 = web.sert("/fichier") { mapOf("n" to r.getString("travail"))[it].orEmpty() }.fichier!!
            assertTrue(mp4.name, mp4.name.endsWith("_session.mp4") && mp4.length() > 10_000)
            // The card 3 s, two passes of 5 minutes at ×100 (3 s each), one turn.
            val d = duree(RenduPc.ffmpeg()!!, mp4)
            assertTrue("$d s", d > 8 && d < 12)

            fun fait(r: org.json.JSONObject): File {
                assertTrue(r.toString(), r.getBoolean("ok"))
                var x: org.json.JSONObject
                do { Thread.sleep(200); x = lit("/travail", mapOf("n" to r.getString("travail"))) } while (!x.getBoolean("fini"))
                assertTrue(x.toString(), x.getBoolean("ok"))
                return web.sert("/fichier") { mapOf("n" to r.getString("travail"))[it].orEmpty() }.fichier!!
            }
            // The margins (ms): one pass of 4 minutes at ×100 without a card, then 10 minutes more before its AOS at « Hors passage » ×100 (+6 s).
            val base = mapOf("ids" to es[0].id, "mode" to "passages", "vPassage" to "100", "vHors" to "100", "res" to "XS", "ouverture" to "0", "recap" to "0")
            val court = duree(RenduPc.ffmpeg()!!, fait(lit("/fabrique-session", base + ("avant" to "0") + ("apres" to "0"))))
            val long = duree(RenduPc.ffmpeg()!!, fait(lit("/fabrique-session", base + ("avant" to "600000") + ("apres" to "0"))))
            assertEquals("$court → $long", 6.0, long - court, 1.0)
            // One pass whole on the globe, asked the session's way: made as a session of one, its margins too.
            val seul = lit("/fabrique", mapOf("id" to es[0].id, "quoi" to "video", "vue" to "globe", "moteur" to "session", "vPassage" to "100", "vHors" to "100", "res" to "XS",
                "ouverture" to "0", "recap" to "0", "margeAvant" to "600000", "margeApres" to "0", "avant" to "10", "apres" to "30"))
            assertEquals(1, seul.getInt("passages"))
            val f1 = fait(seul)
            assertTrue(f1.name, f1.name.endsWith("_passage.mp4"))
            assertEquals(long, duree(RenduPc.ffmpeg()!!, f1), 0.3)
            // Every other way of asking (the phone's words, the sky, a stretch, the accelerated video): the same engine, one pass.
            for (autre in listOf(mapOf("vue" to "globe"), mapOf("vue" to "ciel", "moteur" to "session"), mapOf("vue" to "globe", "moteur" to "session", "accelere" to "1"),
                mapOf("vue" to "globe", "moteur" to "session", "de" to "${es[0].debutMs + 10_000L}", "a" to "${es[0].debutMs + 40_000L}"), mapOf("carte" to "1")))
                assertEquals(autre.toString(), 1, lit("/fabrique", mapOf("id" to es[0].id, "quoi" to "image", "t" to "${es[0].debutMs + 60_000L}") + autre).getInt("passages"))
            // The editor's words for one pass or several, a stretch: only the passes it reaches.
            val bout = lit("/fabrique-session", mapOf("ids" to es.joinToString(",") { it.id }, "quoi" to "gif", "margeAvant" to "0", "margeApres" to "0",
                "de" to "${es[1].debutMs + 10_000L}", "a" to "${es[1].debutMs + 40_000L}", "vue" to "ciel"))
            assertEquals(1, bout.getInt("passages"))
            fait(bout)
            // Several passes' pass files: one each, together in a ZIP.
            val zip = fait(lit("/fabrique-session", mapOf("ids" to es.joinToString(",") { it.id }, "quoi" to "paquet")))
            val noms = java.util.zip.ZipFile(zip).use { z -> z.entries().toList().map { it.name } }
            assertEquals(noms.toString(), 2, noms.size)
            // A phone's 9:16, on the sky, the SSTV picture where the page put it: the picture upright.
            val tel = ImageIO.read(fait(lit("/fabrique-session", mapOf("ids" to es[0].id, "quoi" to "image", "t" to "${es[0].debutMs + 60_000L}",
                "format" to "telephone", "vue" to "ciel"))))
            assertEquals(1080, tel.width); assertEquals(1920, tel.height)
        } finally { portee.coroutineContext[kotlinx.coroutines.Job]?.cancel(); dossier.deleteRecursively() }
    }

    @Test
    fun le_format_telephone_et_les_incrustations_placees() {
        // 9:16: the phone's whole screen upright, at each resolution; a picture, a GIF.
        assertEquals(720 to 1280, RenduPc.tailleVideo(false, "M", vertical = true))
        assertEquals(480 to 854, RenduPc.tailleVideo(true, "XS", vertical = true))
        assertEquals(1080 to 1920, RenduPc.tailleVideo(false, "HD", vertical = true))
        // The older two unchanged: 16:9 and the phone app's 3:4.
        assertEquals(1280 to 720, RenduPc.tailleVideo(true, "M")); assertEquals(720 to 960, RenduPc.tailleVideo(false, "M"))
        fun scene(paysage: Boolean, vertical: Boolean, cadre: CadreSstv?) = scenes().first().let { sc ->
            RenduPc.Scene(sc.e, emptyList(), sc.marques, "F4IOZ", sol = sc.sol, qth = sc.qth, paysage = paysage, vertical = vertical, surGlobe = true,
                resolution = "XS", cadreSstv = cadre, ouverture = false, recap = false)
        }
        val v = scene(false, true, null)
        assertEquals(1080 to 1920, RenduPc.tailleImage(v)); assertEquals(360 to 640, RenduPc.tailleGif(v))
        assertEquals(1920 to 1080, RenduPc.tailleImage(scene(true, false, null))); assertEquals(1080 to 1440, RenduPc.tailleImage(scene(false, false, null)))
        // Upright, the view over the caption is taller than wide (not the 3:4's square).
        val haut = RenduPc.hautVue(1080, 1920, v)
        assertTrue("$haut", haut in 1300..1800)
        assertTrue(RenduPc.hautVue(1080, 1440, scene(false, false, null)) <= 1080)
        for ((w, h) in listOf(1280 to 720, 720 to 1280, 1920 to 1080, 1080 to 1920)) println("vue $w×$h : ${RenduPc.hautVue(w, h, scene(w > h, h > w, null))}")
        // The SSTV picture placed on the page, in shares of the view: the same place in each format.
        val m = scenes().first().marques.first()
        for ((paysage, vertical) in listOf(true to false, false to true, false to false)) {
            val sc = scene(paysage, vertical, CadreSstv(0.5f, 0.25f, 0.4f))
            val s = SessionRenduPc.Session(listOf(sc), "passages", avant = 0L, apres = 0L, ouverture = false, recap = false)
            val f = File(echantillons, "format-$paysage-$vertical.png")
            SessionRenduPc.png(s, m.finMs, f)
            val b = ImageIO.read(f)
            assertEquals(RenduPc.tailleImage(sc), b.width to b.height)
            val hv = RenduPc.hautVue(b.width, b.height, sc)
            // Its centre: 70 % across, 25 % + 15 % × width × 3/4 / height down the view.
            val l = 0.4f * b.width; val x = (0.5f * b.width + l / 2).toInt(); val y = (0.25f * hv + l * 3 / 8).toInt()
            val c = Color(b.getRGB(x, y)); val n = Color(b.getRGB((0.1f * b.width).toInt(), (0.15f * hv).toInt()))
            assertTrue("$paysage $vertical $c", maxOf(c.red, c.green, c.blue) - minOf(c.red, c.green, c.blue) > 100)
            assertTrue("$paysage $vertical outside $n", n != c)
        }
    }

    @Test
    fun un_morceau_en_temps_reel_et_l_accelere() {
        val sc = scenes()
        val e = sc[1].e
        // A stretch: the windows cut to it, in real time with its sound.
        val m = (e.debutMs + 100_000L)..(e.debutMs + 160_000L)
        assertTrue(SessionRenduPc.touche(e, 0L, 0L, m)); assertTrue(!SessionRenduPc.touche(sc[0].e, 0L, 0L, m))
        val s = SessionRenduPc.Session(listOf(sc[1]), "passages", SessionRenduPc.Vitesses(passage = 50.0), son = true, morceau = m, avant = 0L, apres = 0L)
        assertEquals(m, s.fenetres.single())
        assertEquals(listOf(m), s.ecoute)
        val plan = SessionRenduPc.plan(s)
        assertEquals(60.0, plan.size.toDouble() / SessionRenduPc.FPS, 1.0)
        // Accelerated: real time on its normal stretches, its own pace on the fast ones, the margins at « Hors passage » (quickly reached).
        val segs = listOf(JournalPassage.Segment(e.debutMs, e.debutMs + 140_000L, 10), JournalPassage.Segment(e.debutMs + 140_000L, e.debutMs + 170_000L, 1),
            JournalPassage.Segment(e.debutMs + 170_000L, e.finMs, 10))
        val a = SessionRenduPc.Session(listOf(scenes(avecSon = true)[1]), "passages", SessionRenduPc.Vitesses(passage = 50.0), son = true, accelere = segs, avant = 60_000L, apres = 0L)
        val al = SessionRenduPc.allure(a)
        assertEquals(1.0, al.a(e.debutMs + 155_000L), 1e-9)
        assertEquals(10.0, al.a(e.debutMs + 60_000L), 1e-9)
        assertEquals(10.0 + SessionRenduPc.EASE_HORS * 50, al.a(e.debutMs - 50_000L), 1e-6)
        assertEquals(listOf((e.debutMs + 140_000L)..(e.debutMs + 170_000L)), a.ecoute)
        // The sounds one after the other: a second of silence between, each at the first's rate.
        val un = fr.f4ioz.satcombo.domain.SourcePcm.de(ShortArray(8000) { 100 })
        val deux = SessionRenduPc.auTaux(fr.f4ioz.satcombo.domain.SourcePcm.de(ShortArray(16000) { 200 }), 16000, 8000)
        val tout = SessionRenduPc.suite(SessionRenduPc.suite(un, fr.f4ioz.satcombo.domain.SourcePcm.de(ShortArray(8000))), deux)
        val l = ArrayList<Short>(); val buf = ShortArray(3000)
        while (true) { val k = tout.lis(buf); if (k <= 0) break; for (i in 0 until k) l += buf[i] }
        assertEquals(24000, l.size); assertEquals(100.toShort(), l[0]); assertEquals(0.toShort(), l[12000]); assertEquals(200.toShort(), l[23999])
    }

    @Test
    fun les_marges_avant_l_aos_et_apres_le_los() {
        fun lit(vararg kv: Pair<String, String>) = SessionRenduPc.parametres { k -> kv.toMap()[k].orEmpty() }
        // 30 s by default; in ms, « margeAvant » before « avant »; 0 to 30 min.
        assertEquals(30_000L, lit().avant); assertEquals(30_000L, lit().apres)
        assertEquals(180_000L, lit("avant" to "180000").avant); assertEquals(60_000L, lit("apres" to "60000").apres)
        assertEquals(240_000L, lit("avant" to "180000", "margeAvant" to "240000").avant)
        assertEquals(0L, lit("margeApres" to "0").apres)
        assertEquals(SessionRenduPc.MARGE_MAX_MS, lit("avant" to "1e12").avant); assertEquals(0L, lit("avant" to "-5").avant)
        assertEquals(30_000L, lit("avant" to "abc", "apres" to "NaN").avant)

        // One pass, 3 minutes before: it starts 3 minutes before the AOS, the satellite coming.
        val un = SessionRenduPc.Session(scenes().take(1), "passages", SessionRenduPc.Vitesses(hors = 20.0, passage = 20.0), avant = 180_000L, apres = 60_000L)
        val e = un.scenes[0].e
        assertTrue(un.seul)
        assertEquals((e.debutMs - 180_000L)..(e.finMs + 60_000L), un.fenetres.single())
        val plan = SessionRenduPc.plan(un)
        assertEquals(e.debutMs - 180_000L, plan.first().t); assertEquals(e.finMs + 60_000L, plan.last().t)
        assertTrue(plan.none { it is SessionRenduPc.Trame.Tourne })
        // « Hors passage » ×20: 3 minutes in about 9 s of video; at ×1000 (by default) in well under 2 s.
        val avant = plan.filter { it.t < e.debutMs }
        assertEquals(9.0, avant.size.toDouble() / SessionRenduPc.FPS, 1.0)
        val vite = SessionRenduPc.plan(SessionRenduPc.Session(scenes().take(1), "passages", SessionRenduPc.Vitesses(passage = 20.0), avant = 180_000L, apres = 60_000L))
        assertTrue(vite.count { it.t < e.debutMs } < 2 * SessionRenduPc.FPS)
        // Two minutes before the AOS: the satellite drawn where its elements put it (not without them).
        val tr = avant.first { it.t >= e.debutMs - 120_000L }
        val vu = SessionRenduPc.image(un, tr, 1280, 720)
        ImageIO.write(vu, "png", File(echantillons, "marge-avant-aos.png"))
        val sansElements = SessionRenduPc.Session(scenes().take(1).onEach { sc -> sc.horsTrace = { null } }, "passages", SessionRenduPc.Vitesses(passage = 20.0), avant = 180_000L)
        val cache = SessionRenduPc.image(sansElements, tr, 1280, 720)
        var diff = 0
        for (y in 0 until 720 step 2) for (x in 0 until 1280 step 2) if (vu.getRGB(x, y) != cache.getRGB(x, y)) diff++
        assertTrue("$diff", diff > 30)
        // A pass alone: its own title and caption (not « Passage 1 / 1 »), its own summary after it.
        assertNull(un.scenes[0].legendeSession)
        assertEquals(3 * SessionRenduPc.FPS, SessionRenduPc.debut(un, 640, 360).sumOf { it.second })
        assertTrue(SessionRenduPc.fin(un, 640, 360).isNotEmpty())
        assertEquals(SessionRenduPc.debut(un, 1, 1).sumOf { it.second } + plan.size + SessionRenduPc.fin(un, 1, 1).sumOf { it.second }, SessionRenduPc.trames(un))

        // Several passes: each its windows, in both modes.
        val n = SessionRenduPc.Session(scenes(), "passages", SessionRenduPc.Vitesses(), avant = 120_000L, apres = 0L)
        assertTrue(!n.seul)
        n.scenes.forEachIndexed { i, sc -> assertEquals((sc.e.debutMs - 120_000L)..sc.e.finMs, n.fenetres[i]) }
        val pn = SessionRenduPc.plan(n)
        for (i in 0..2) {
            val l = pn.filter { it is SessionRenduPc.Trame.Passe && it.i == i }
            assertEquals(n.scenes[i].e.debutMs - 120_000L, l.first().t); assertEquals(n.scenes[i].e.finMs, l.last().t)
        }
        val c = SessionRenduPc.plan(SessionRenduPc.Session(scenes(), "continu", SessionRenduPc.Vitesses(), avant = 120_000L, apres = 0L))
        assertEquals(n.scenes[0].e.debutMs - 120_000L, c.first().t); assertEquals(n.scenes[2].e.finMs, c.last().t)
    }

    @Test
    fun avec_une_longue_marge_on_voit_venir_le_satellite_de_loin() {
        // One pass, 5 minutes before at « Hors passage » ×20: the margin starts from afar (« zoom hors passage »), the AOS near.
        val un = SessionRenduPc.Session(scenes().take(1), "passages", SessionRenduPc.Vitesses(hors = 20.0, passage = 20.0), avant = 300_000L, zHors = 0.8, zPassage = 2.0)
        val e = un.scenes[0].e
        val plan = SessionRenduPc.plan(un)
        val z = plan.map { SessionRenduPc.zoom(un, it) }
        assertEquals(0.8, z.first(), 1e-6)
        assertTrue(plan.take(SessionRenduPc.FPS * 3).all { Math.abs(SessionRenduPc.zoom(un, it) - 0.8) < 1e-6 })
        assertEquals(2.0, z[plan.indexOfFirst { it.t >= e.debutMs }], 1e-6)
        assertTrue(plan.filter { it.t in e.debutMs..e.finMs }.all { Math.abs(SessionRenduPc.zoom(un, it) - 2.0) < 1e-6 })
        // Coming nearer before the AOS, step by step.
        val l = Math.log(2.0 / 0.8)
        for (k in 1 until z.size) assertTrue("$k", Math.abs(Math.log(z[k] / z[k - 1])) <= l / 6)
        ImageIO.write(SessionRenduPc.image(un, plan.first(), 1280, 720), "png", File(echantillons, "marge-5min-loin.png"))
        ImageIO.write(SessionRenduPc.image(un, plan.first { it.t >= e.debutMs }, 1280, 720), "png", File(echantillons, "marge-5min-aos.png"))
    }

    @Test
    fun un_passage_seul_en_video_et_en_gif() {
        val un = SessionRenduPc.Session(scenes().take(1), "passages", SessionRenduPc.Vitesses(passage = 60.0, image = 20.0), avant = 180_000L, apres = 60_000L, titre = null)
        val gif = SessionRenduPc.gif(un, File(echantillons, "passage-seul.gif")) {}!!
        assertTrue(gif.length() > 20_000)
        val ff = RenduPc.ffmpeg() ?: return
        val mp4 = SessionRenduPc.video(un, File(echantillons, "passage-seul.mp4")) {}!!
        assertEquals(SessionRenduPc.trames(un).toDouble() / SessionRenduPc.FPS, duree(ff, mp4), 0.5)
    }

    @Test
    fun une_image_arrive_lentement() {
        val dossier = File(System.getenv("SATME_SESSION3") ?: "build/session3-echantillons").apply { mkdirs() }
        val s = SessionRenduPc.Session(scenes(), "passages", SessionRenduPc.Vitesses(), vignettes = true)
        val plan = SessionRenduPc.plan(s)
        // The last pass's second picture, 36 s received: at ×3 about 12 s of video (with its easing).
        val m = s.scenes[2].marques.last()
        val pendant = plan.filter { it is SessionRenduPc.Trame.Passe && it.t in m.debutMs..m.finMs }
        assertTrue("${pendant.size} frames", pendant.size >= 11 * SessionRenduPc.FPS)
        // A frame each second of video while it comes, from 1 s before.
        val de = plan.indexOf(pendant.first()) - SessionRenduPc.FPS
        var n = 0
        for (k in de until plan.indexOf(pendant.last()) + SessionRenduPc.FPS step SessionRenduPc.FPS) {
            ImageIO.write(SessionRenduPc.image(s, plan[k], 1280, 720), "png", File(dossier, "image-lente-%02d.png".format(n++)))
        }
        assertTrue(n >= 12)
        // Not long before it, the pass's pace (×20): it slowed down on the way.
        val avant = plan.filter { it is SessionRenduPc.Trame.Passe && it.t in (m.debutMs - 60_000L)..(m.debutMs - 40_000L) }
        assertTrue(avant.size in 3..12)
    }

    @Test
    fun deux_zooms_et_le_passage_de_l_un_a_l_autre() {
        // « Hors passage » ×1000: some seconds of video between two passes, the camera has time to go away and come back.
        val s = SessionRenduPc.Session(scenes(), "continu", SessionRenduPc.Vitesses(1000.0, 20.0, 3.0), zHors = 0.8, zPassage = 2.0)
        val f = s.passages
        // In a pass (AOS to LOS): the pass's zoom; in its margin, on the way; far between two: the other.
        assertEquals(1.0, SessionRenduPc.partPassage(f, f[1].first + 1000, 20.0, 1000.0), 1e-9)
        assertTrue(SessionRenduPc.partPassage(f, s.fenetres[1].first, 20.0, 1000.0) in 0.3..0.9)
        assertEquals(0.0, SessionRenduPc.partPassage(f, (f[0].last + f[1].first) / 2, 20.0, 1000.0), 1e-9)
        val plan = SessionRenduPc.plan(s)
        val z = plan.map { SessionRenduPc.zoom(s, it) }
        assertTrue(z.all { it in 0.8 - 1e-9..2.0 + 1e-9 })
        assertEquals(0.8, z.min(), 1e-6); assertEquals(2.0, z.max(), 1e-6)
        // Progressive: never more than a sixth of the way from one frame to the next (over 1.5 s, 12 frames, eased).
        val l = Math.log(2.0 / 0.8)
        for (k in 1 until z.size) assertTrue("$k ${z[k - 1]} → ${z[k]}", Math.abs(Math.log(z[k] / z[k - 1])) <= l / 6)
        val avant = plan.indexOfFirst { it is SessionRenduPc.Trame.Passe && it.i == 1 && it.t >= s.scenes[1].e.debutMs }
        assertTrue("${z[avant - SessionRenduPc.FPS]}", z[avant] > 1.99 && z[avant - SessionRenduPc.FPS] in 0.85..1.99)
        // Passes in a row: out half way through the turn, back at its ends to the windows' zoom (one turn step from it).
        val p = SessionRenduPc.Session(scenes(), "passages", SessionRenduPc.Vitesses(), zHors = 0.8, zPassage = 2.0, transition = 2.0)
        val pp = SessionRenduPc.plan(p)
        val tours = pp.filterIsInstance<SessionRenduPc.Trame.Tourne>().filter { it.i == 1 }
        assertTrue(SessionRenduPc.zoom(p, tours[tours.size / 2]) < 0.85)
        val finPrec = SessionRenduPc.zoom(p, pp[pp.indexOf(tours.first()) - 1]); val debutSuiv = SessionRenduPc.zoom(p, pp[pp.indexOf(tours.last()) + 1])
        assertTrue("$finPrec ${SessionRenduPc.zoom(p, tours.first())}", Math.abs(Math.log(SessionRenduPc.zoom(p, tours.first()) / finPrec)) < 0.2)
        assertTrue("$debutSuiv ${SessionRenduPc.zoom(p, tours.last())}", Math.abs(Math.log(SessionRenduPc.zoom(p, tours.last()) / debutSuiv)) < 0.2)
        // The frame shows it: the globe larger in the pass than between two (less of the sky round it).
        fun bleu(b: BufferedImage): Int { var n = 0; for (y in 0 until b.height step 4) for (x in 0 until b.width step 4) { val c = Color(b.getRGB(x, y)); if (c.red < 45 && c.green < 70 && c.blue in 40..140) n++ }; return n }
        val dedans = SessionRenduPc.image(s, plan[avant + 10], 640, 360)
        val dehors = SessionRenduPc.image(s, plan.first { it is SessionRenduPc.Trame.Entre && Math.abs(SessionRenduPc.zoom(s, it) - 0.8) < 1e-6 }, 640, 360)
        ImageIO.write(dedans, "png", File(echantillons, "zoom-passage.png")); ImageIO.write(dehors, "png", File(echantillons, "zoom-hors.png"))
        assertTrue("${bleu(dedans)} / ${bleu(dehors)}", bleu(dehors) > bleu(dedans) * 1.3)
    }

    @Test
    fun d_autres_satellites_tournent_aussi() {
        val violet = Color(0xFF00FF)
        // Over Paris, at 800 km.
        val autre = GlobeRenduPc.Autre("AO-91", violet) { t -> JournalPassage.Sol(t, 47.0, 4.0, 800.0) }
        fun violets(b: BufferedImage): Int { var n = 0; for (y in 0 until b.height) for (x in 0 until b.width) { val c = Color(b.getRGB(x, y)); if (c.red > 200 && c.blue > 200 && c.green < 80) n++ }; return n }
        val sans = SessionRenduPc.Session(scenes(), "passages")
        val avec = SessionRenduPc.Session(scenes(), "passages", autres = listOf(autre))
        val taches = SessionRenduPc.Session(scenes(), "passages", autres = listOf(autre), tachesAutres = true)
        val tr = SessionRenduPc.plan(sans).first { it is SessionRenduPc.Trame.Passe && it.i == 1 }
        val a = SessionRenduPc.image(sans, tr, 1280, 720); val b = SessionRenduPc.image(avec, tr, 1280, 720); val c = SessionRenduPc.image(taches, tr, 1280, 720)
        ImageIO.write(c, "png", File(echantillons, "compagnon.png"))
        assertEquals(0, violets(a))
        assertTrue("${violets(b)}", violets(b) > 20)
        // Its footprint too.
        var diff = 0
        for (y in 0 until c.height step 2) for (x in 0 until c.width step 2) if (b.getRGB(x, y) != c.getRGB(x, y)) diff++
        assertTrue("$diff", diff > 2000)
        // Not kept on the pass's scene afterwards.
        assertTrue(sans.scenes.all { it.autres.isEmpty() && it.gzImpose == null })
    }

    @Test
    fun avec_le_son_un_contact_passe_en_temps_reel() {
        // Without « Son accéléré »: only in real time (the sped-up sound: [le_son_accelere_dans_la_video]).
        val s = SessionRenduPc.Session(scenes(avecSon = true), "passages", SessionRenduPc.Vitesses(passage = 50.0, image = 3.0), son = true, sonAccelere = false)
        val q = s.scenes[1].marques.single()
        val plan = SessionRenduPc.plan(s)
        val pendant = plan.filter { it is SessionRenduPc.Trame.Passe && it.t in q.debutMs - 9_000..q.debutMs + 9_000 }
        // 18 s at ×1, 8 frames a second.
        assertTrue("${pendant.size}", pendant.size >= 18 * SessionRenduPc.FPS - 2)
        for (k in 1 until pendant.size) assertEquals(1000L / SessionRenduPc.FPS, pendant[k].t - pendant[k - 1].t)
        // Without the sound: as a picture, ×3.
        val sansSon = SessionRenduPc.plan(SessionRenduPc.Session(scenes(avecSon = true), "passages", SessionRenduPc.Vitesses(passage = 50.0, image = 3.0)))
        assertTrue(sansSon.count { it is SessionRenduPc.Trame.Passe && it.t in q.debutMs - 9_000..q.debutMs + 9_000 } < pendant.size / 2)

        // A recording from 10 s before the contact, 30 s long: heard where the contact goes in real time, silent elsewhere.
        val rate = 22_050
        val wav = File(echantillons, "qso.wav")
        val pcm = ShortArray(30 * rate) { i -> (8000 * Math.sin(2 * Math.PI * 440 * i / rate)).toInt().toShort() }
        RenduPc.ecritWav(fr.f4ioz.satcombo.domain.SourcePcm.de(pcm), rate, wav)
        val de = s.fenetres[1].first
        val sp = fr.f4ioz.satcombo.domain.SonPassage.fabrique(listOf(fr.f4ioz.satcombo.domain.SonPassage.Morceau(wav, q.debutMs - 10_000, 0L, 30_000L)),
            de, s.fenetres[1].last, echantillons, JournalPc.decodeur)!!
        sp.use {
            val src = SessionRenduPc.source(s, plan, SessionRenduPc.Son(mapOf(1 to sp), mapOf(1 to de), rate))
            val buf = ShortArray(4096); var total = 0L; var sonore = 0L
            while (true) { val n = src.lis(buf); if (n <= 0) break; total += n; for (i in 0 until n) if (buf[i].toInt() != 0) sonore++ }
            val attendu = (3 * SessionRenduPc.FPS + plan.size).toLong() * rate / SessionRenduPc.FPS
            assertTrue("$total / $attendu", Math.abs(total - attendu) <= rate / SessionRenduPc.FPS + 1)
            // The contact's 20 s, in the recording: about 20 s heard.
            assertTrue("${sonore / rate.toDouble()} s", sonore > 18L * rate && sonore < 21L * rate)
        }
    }

    @Test
    fun le_son_accelere_dans_la_video() {
        val ff = RenduPc.ffmpeg() ?: return
        // The same recording (30 s, from 10 s before the contact), « Son accéléré »: the pass held to ×4 there, the contact
        // at ×1; the 30 s all heard — the contact's 20 s in real time, the 10 s after it sped up (about 2.5 s more).
        val sc = scenes(avecSon = true)
        val q = sc[1].marques.single()
        val rate = 22_050
        val wav = File(echantillons, "qso-accelere.wav")
        val pcm = ShortArray(30 * rate) { i -> (8000 * Math.sin(2 * Math.PI * 440 * i / rate)).toInt().toShort() }
        RenduPc.ecritWav(fr.f4ioz.satcombo.domain.SourcePcm.de(pcm), rate, wav)
        val s = SessionRenduPc.Session(sc, "passages", SessionRenduPc.Vitesses(passage = 50.0, image = 3.0), son = true, ouverture = false, recap = false,
            enregistres = listOf((q.debutMs - 10_000)..(q.debutMs + 20_000)))
        val plan = SessionRenduPc.plan(s)
        val c = SessionRenduPc.allure(s)
        assertEquals(SessionRenduPc.SON_MAX, c.a(q.debutMs + 16_000), 1e-9)
        val de = s.fenetres[1].first
        val sp = fr.f4ioz.satcombo.domain.SonPassage.fabrique(listOf(fr.f4ioz.satcombo.domain.SonPassage.Morceau(wav, q.debutMs - 10_000, 0L, 30_000L)),
            de, s.fenetres[1].last, echantillons, JournalPc.decodeur)!!
        sp.use {
            val src = SessionRenduPc.source(s, plan, SessionRenduPc.Son(mapOf(1 to sp), mapOf(1 to de), rate), ff)
            val buf = ShortArray(4096); var total = 0L; var sonore = 0L
            while (true) { val n = src.lis(buf); if (n <= 0) break; total += n; for (i in 0 until n) if (buf[i].toInt() != 0) sonore++ }
            assertTrue("$total", Math.abs(total - plan.size.toLong() * rate / SessionRenduPc.FPS) <= rate / SessionRenduPc.FPS + 1)
            val heard = sonore / rate.toDouble()
            assertTrue("$heard s", heard > 20.5 && heard < 25.0)
        }
    }

    @Test
    fun la_session_en_gif_et_en_image() {
        val s = SessionRenduPc.Session(scenes(), "continu", SessionRenduPc.Vitesses(10_000.0, 300.0, 30.0), titre = "Essai")
        val gif = SessionRenduPc.gif(s, File(echantillons, "session.gif")) {}!!
        assertTrue(gif.length() > 50_000)
        val lecteur = ImageIO.getImageReadersByFormatName("gif").next()
        lecteur.input = ImageIO.createImageInputStream(gif)
        val n = lecteur.getNumImages(true)
        assertTrue("$n", n > 20 && n <= SessionRenduPc.GIF_MAX + 2)
        val png = SessionRenduPc.png(s, s.scenes[2].marques.first().finMs + 1000, File(echantillons, "session-moment.png"))
        assertEquals(1920, ImageIO.read(png).width)
        // Between two passes: a moment of the turn, not a pass's end.
        assertTrue(SessionRenduPc.trameA(s, (s.fenetres[0].last + s.fenetres[1].first) / 2) is SessionRenduPc.Trame.Entre)
    }

    // ---------------------------------------------------------------- the timeline shared by the page and the video

    @Test
    fun la_demande_dit_la_vitesse_de_lecture_et_la_camera() {
        fun lit(vararg kv: Pair<String, String>) = SessionRenduPc.parametres { k -> kv.toMap()[k].orEmpty() }
        assertEquals(1.0, lit().lecture, 0.0); assertEquals("espace", lit().camera)
        assertEquals(4.0, lit("lecture" to "4").lecture, 0.0); assertEquals("poursuite", lit("cam" to "poursuite").camera)
        assertEquals(SessionRenduPc.LECTURE_MAX, lit("lecture" to "1e9").lecture, 0.0)
        assertEquals(1.0, lit("lecture" to "-2").lecture, 0.0); assertEquals("espace", lit("cam" to "drone").camera)
    }

    /** One pass of 6 min, 30 s margins, no picture nor contact: the paces alone. */
    private fun seul(v: SessionRenduPc.Vitesses, lecture: Double = 1.0, mode: String = "continu", accelere: List<JournalPassage.Segment>? = null, son: Boolean = false,
                     sonAccelere: Boolean = true) =
        SessionRenduPc.Session(scenes(avecSon = son).drop(1).take(1), mode, v, ouverture = false, recap = false, avant = 30_000L, apres = 30_000L,
            lecture = lecture, accelere = accelere, son = son, sonAccelere = sonAccelere)

    @Test
    fun seul_ce_qui_est_entendu_est_ralenti() {
        val e = scenes(avecSon = true)[1].e
        val v = SessionRenduPc.Vitesses(hors = 20.0, passage = 20.0, image = 3.0)
        // A recording whose activity is only one minute in the middle: ×4 (heard) there, the pace chosen (×20, silent) elsewhere.
        val voix = (e.debutMs + 60_000L)..(e.debutMs + 120_000L)
        val s = SessionRenduPc.Session(scenes(avecSon = true).drop(1).take(1), "continu", v, ouverture = false, recap = false, avant = 30_000L, apres = 30_000L,
            son = true, entendus = listOf(voix))
        val c = SessionRenduPc.chronologie(s)
        assertEquals(SessionRenduPc.SON_MAX, c.allure.a(e.debutMs + 90_000L), 1e-9); assertTrue(c.allure.entendu(e.debutMs + 90_000L, true))
        assertEquals(20.0, c.allure.a(e.debutMs + 300_000L), 1e-9); assertTrue(!c.allure.entendu(e.debutMs + 300_000L, true))
        // Nothing heard at all: the recording plays at the paces chosen.
        val rien = SessionRenduPc.chronologie(SessionRenduPc.Session(scenes(avecSon = true).drop(1).take(1), "continu", v, ouverture = false, recap = false,
            avant = 30_000L, apres = 30_000L, son = true, entendus = emptyList()))
        assertEquals(20.0, rien.allure.a(e.debutMs + 60_000L), 1e-9)
        assertTrue(rien.secondes < c.secondes)
    }

    @Test
    fun le_son_accelere_jusqu_a_4_la_hauteur_gardee() {
        val e = scenes(avecSon = true)[1].e
        val v = SessionRenduPc.Vitesses(hors = 20.0, passage = 20.0, image = 3.0)
        // A pass recorded, « Pendant le passage » ×20: held to ×4 over its recording, heard all along (sped up), the contact at ×1.
        val s = seul(v, son = true)
        val c = SessionRenduPc.chronologie(s)
        assertEquals(listOf(e.debutMs..e.finMs), s.enregistres)
        for (t in e.debutMs..e.finMs step 5_000L) {
            assertTrue("$t ${c.allure.a(t)}", c.allure.a(t) <= SessionRenduPc.SON_MAX + 1e-9)
            assertTrue(c.allure.entendu(t, true))
        }
        assertEquals(1.0, c.allure.a(e.debutMs + 150_000L), 1e-9)
        // The margins (not recorded) at ×20, silent.
        assertTrue(!c.allure.entendu(e.debutMs - 25_000L, true))
        // The announced length says so: longer than at ×20 without the sound, about 360 s / 4 + the contact.
        val sans = SessionRenduPc.chronologie(seul(v, son = true, sonAccelere = false))
        assertTrue("${c.secondes} ${sans.secondes}", c.secondes > sans.secondes + 40)
        assertTrue("${c.secondes}", c.secondes in 100.0..140.0)
        // Without « Son accéléré »: ×20, only the contact heard (in real time).
        assertTrue(!sans.allure.entendu(e.debutMs + 60_000L, false)); assertTrue(sans.allure.entendu(e.debutMs + 150_000L, false))
        assertEquals(20.0, sans.allure.a(e.debutMs + 60_000L), 1e-9)
        // « Vitesse » ×2: the pace there held to ×2 so ×4 in all, still heard; ×8: as asked, silent.
        val x2 = SessionRenduPc.chronologie(seul(v, lecture = 2.0, son = true))
        assertEquals(4.0, x2.allure.a(e.debutMs + 60_000L), 1e-9); assertTrue(x2.allure.entendu(e.debutMs + 60_000L, true))
        val x8 = SessionRenduPc.chronologie(seul(v, lecture = 8.0, son = true))
        assertEquals(160.0, x8.allure.a(e.debutMs + 60_000L), 1e-9); assertTrue(!x8.allure.entendu(e.debutMs + 60_000L, true))
        // Skipping the silences keeps its paces (×10 silent), the normal stretch heard in real time.
        val segs = listOf(JournalPassage.Segment(e.debutMs, e.debutMs + 140_000L, 10), JournalPassage.Segment(e.debutMs + 140_000L, e.debutMs + 170_000L, 1),
            JournalPassage.Segment(e.debutMs + 170_000L, e.finMs, 10))
        val saute = SessionRenduPc.chronologie(seul(v, accelere = segs, son = true))
        assertEquals(10.0, saute.allure.a(e.debutMs + 60_000L), 1e-9); assertTrue(saute.allure.reel(e.debutMs + 155_000L))
        // No sound asked: nothing held, nothing heard.
        val muet = seul(v, son = false)
        assertTrue(muet.enregistres.isEmpty()); assertEquals(20.0, SessionRenduPc.chronologie(muet).allure.a(e.debutMs + 60_000L), 1e-9)
        // The runs of frames heard: in the pass with its sound, each at about one pace (×4, ×1, the easing between).
        val courses = SessionRenduPc.courses(s, c.plan) { true }
        assertTrue(courses.isNotEmpty())
        assertTrue(courses.any { kotlin.math.abs(it.allure - 4) < 0.05 } && courses.any { kotlin.math.abs(it.allure - 1) < 0.05 })
        courses.forEach { k -> for (n in k.de..k.a) assertTrue(c.plan[n] is SessionRenduPc.Trame.Passe && c.plan[n].t in e.debutMs..e.finMs) }
        assertTrue(SessionRenduPc.courses(s, c.plan) { false }.isEmpty())
        // The page is told.
        val j = org.json.JSONObject(SessionRenduPc.json(c, s))
        assertTrue(j.getBoolean("sonAccelere")); assertEquals(4.0, j.getDouble("sonMax"), 0.0)
        assertTrue(!SessionRenduPc.parametres { k -> if (k == "sonAccelere") "0" else "" }.sonAccelere)
        assertTrue(SessionRenduPc.parametres { "" }.sonAccelere)
    }

    @Test
    fun atempo_par_etages_de_0_5_a_2() {
        assertEquals("atempo=1.5", SessionRenduPc.atempo(1.5))
        assertEquals("atempo=2.0", SessionRenduPc.atempo(2.0))
        assertEquals("atempo=2.0,atempo=1.5", SessionRenduPc.atempo(3.0))
        assertEquals("atempo=2.0,atempo=2.0", SessionRenduPc.atempo(4.0))
        assertEquals("atempo=0.5,atempo=0.6", SessionRenduPc.atempo(0.3))
        // Through ffmpeg: 4 s of a tone at ×4 → 1 s, its pitch kept (the same number of zero crossings a second).
        val ff = RenduPc.ffmpeg() ?: return
        val rate = 8000
        val src = ShortArray(4 * rate) { (8000 * Math.sin(2 * Math.PI * 440.0 * it / rate)).toInt().toShort() }
        val r = SessionRenduPc.tempo(ff, src, rate, rate, 4.0, rate)
        assertEquals(rate, r.size)
        val milieu = r.copyOfRange(rate / 4, 3 * rate / 4)
        val passages = milieu.toList().zipWithNext().count { (a, b) -> (a < 0) != (b < 0) }
        assertEquals(440.0, passages / 2.0 / 0.5, 25.0)
        assertTrue(milieu.maxOf { kotlin.math.abs(it.toInt()) } > 4000)
    }

    @Test
    fun la_chronologie_vitesses_duree_et_ordre() {
        // ×4 from the AOS to the LOS: 360 s (the contact has no sound: no slowing) in 90 s of video; the margins (2 × 30 s)
        // at « Hors passage » ×20, reached in about 1.6 s: about 3.4 s more; the cards none.
        val s = seul(SessionRenduPc.Vitesses(hors = 20.0, passage = 4.0, image = 3.0))
        val c = SessionRenduPc.chronologie(s)
        assertEquals(0, c.debut); assertEquals(0, c.fin)
        assertEquals(93.4, c.secondes, 0.5)
        assertEquals(c.trames, SessionRenduPc.trames(s))
        // Never back in time; t_video → t_real → t_video gives the same.
        assertTrue(c.plan.zipWithNext().all { (a, b) -> b.t > a.t })
        var avant = Long.MIN_VALUE
        for (k in 0..1000) {
            val x = c.secondesPassages * k / 1000
            val t = c.reel(x) ?: break
            assertTrue("$x", t >= avant); avant = t
            assertEquals(x, c.video(t), 1.0 / SessionRenduPc.FPS)
        }
        assertEquals(s.fenetres[0].first, c.reel(0.0)); assertNull(c.reel(c.secondesPassages + 1))
        // ×4 between frames: 500 ms of the pass a frame.
        assertEquals(500L, c.plan[100].t - c.plan[99].t)
        // The page's « Vitesse » ×2: everything twice as fast, half as long.
        val d = SessionRenduPc.chronologie(seul(SessionRenduPc.Vitesses(hors = 20.0, passage = 4.0, image = 3.0), lecture = 2.0))
        assertEquals(c.secondes / 2, d.secondes, 0.3)
        // The cards before and after count in the length (a single pass: its title 3 s, its summary 6 s).
        val avecCartes = SessionRenduPc.Session(s.scenes, "continu", s.v, avant = 30_000L, apres = 30_000L)
        val e = SessionRenduPc.chronologie(avecCartes)
        assertEquals(3 * SessionRenduPc.FPS, e.debut); assertTrue(e.fin >= 6 * SessionRenduPc.FPS)
        // The closing card: « Durée du bilan » (7 s by default) counted in the video's length, as asked.
        assertEquals(Math.round(BilanPc.DUREE_S * SessionRenduPc.FPS).toInt(), e.fin)
        val long = SessionRenduPc.chronologie(SessionRenduPc.Session(s.scenes, "continu", s.v, avant = 30_000L, apres = 30_000L, bilan = 12.0))
        assertEquals(12 * SessionRenduPc.FPS, long.fin)
        assertEquals(e.secondes + 5, long.secondes, 1e-9)
        assertEquals(12.0, SessionRenduPc.parametres { k -> if (k == "dureeBilan") "12" else "" }.bilan, 0.0)
        assertEquals(BilanPc.DUREE_MAX_S, SessionRenduPc.parametres { k -> if (k == "dureeBilan") "999" else "" }.bilan, 0.0)
        assertEquals(BilanPc.DUREE_S, SessionRenduPc.parametres { "" }.bilan, 0.0)
        assertEquals(e.trames.toDouble() / SessionRenduPc.FPS, e.secondes, 1e-9)
    }

    @Test
    fun la_chronologie_des_silences_sautes_et_du_son() {
        val e = scenes()[1].e
        // Skipping the silences: ×1 round the contact (30 s), ×10 elsewhere in the pass, the margins at « Hors passage » ×20.
        val segs = listOf(JournalPassage.Segment(e.debutMs, e.debutMs + 140_000L, 10), JournalPassage.Segment(e.debutMs + 140_000L, e.debutMs + 170_000L, 1),
            JournalPassage.Segment(e.debutMs + 170_000L, e.finMs, 10))
        val s = seul(SessionRenduPc.Vitesses(hors = 20.0, passage = 4.0), accelere = segs, son = true)
        val c = SessionRenduPc.chronologie(s)
        // 60 s of margins at ×20 = 3 s; 330 s at ×10 = 33 s; 30 s at ×1 = 30 s; plus the easing in and out.
        assertTrue("${c.secondes}", c.secondes in 64.0..74.0)
        // Real time (its sound heard) only on the normal stretch, never elsewhere.
        assertTrue(c.allure.reel(e.debutMs + 155_000L)); assertTrue(!c.allure.reel(e.debutMs + 60_000L)); assertTrue(!c.allure.reel(e.debutMs - 20_000L))
        assertTrue(c.allure.morceaux.any { it.third == 1.0 } && c.allure.morceaux.any { it.third == 10.0 })
        // A contact heard plays in real time even when « Image ou contact » is slower (×0.5): never slowed sound.
        val lent = SessionRenduPc.Allure(s.fenetres, emptyList(), true, SessionRenduPc.Vitesses(passage = 4.0, image = 0.5),
            ecoute = listOf((e.debutMs + 140_000L)..(e.debutMs + 170_000L)))
        assertEquals(1.0, lent.a(e.debutMs + 155_000L), 1e-9)
        // Nothing to hear (no sound asked, or no recording): the normal stretch at the pace of a picture or a contact, not ×1.
        val muet = SessionRenduPc.chronologie(seul(SessionRenduPc.Vitesses(hors = 20.0, passage = 4.0, image = 3.0), accelere = segs, son = false))
        assertEquals(3.0, muet.allure.a(e.debutMs + 155_000L), 1e-9); assertTrue(muet.plan.none { muet.allure.reel(it.t) })
        assertTrue("${muet.secondes}", muet.secondes < c.secondes - 15)
        // « Vitesse » ×2: nothing in real time any more, silent.
        val vite = SessionRenduPc.chronologie(seul(SessionRenduPc.Vitesses(hors = 20.0, passage = 4.0), lecture = 2.0, accelere = segs, son = true))
        assertTrue(vite.plan.none { vite.allure.reel(it.t) })
    }

    @Test
    fun la_chronologie_pour_la_page_et_les_tours() {
        // Three passes in a row: the turns between them in the page's words, its steps adding up to each frame's time.
        val s = SessionRenduPc.Session(scenes(), "passages", SessionRenduPc.Vitesses(passage = 20.0), lecture = 1.0, camera = "poursuite")
        val c = SessionRenduPc.chronologie(s)
        val j = org.json.JSONObject(SessionRenduPc.json(c, s))
        assertTrue(j.getBoolean("ok")); assertEquals(SessionRenduPc.FPS, j.getInt("fps"))
        assertEquals(c.debut, j.getInt("debut")); assertEquals(c.fin, j.getInt("fin")); assertEquals(c.secondes, j.getDouble("secondes"), 0.001)
        assertEquals("poursuite", j.getString("camera"))
        val k = j.getString("k"); val dt = j.getJSONArray("dt"); val ii = j.getJSONArray("i")
        assertEquals(c.plan.size, k.length); assertEquals(c.plan.size - 1, dt.length()); assertEquals(c.plan.size, ii.length())
        var t = j.getLong("t0")
        for (n in c.plan.indices) {
            if (n > 0) t += dt.getLong(n - 1)
            assertEquals(c.plan[n].t, t)
            assertEquals(if (c.plan[n] is SessionRenduPc.Trame.Tourne) 't' else 'p', k[n])
        }
        assertEquals(2 * SessionRenduPc.tourne(s.transition), k.count { it == 't' })
        // On a turn, the time held: the next window's start.
        val tour = c.plan.indexOfFirst { it is SessionRenduPc.Trame.Tourne }
        assertEquals(s.fenetres[1].first, c.reel(tour.toDouble() / c.fps + 0.01))
    }

    @Test
    fun la_camera_de_la_page_dans_la_video() {
        val sc = scenes()[0]
        val t = sc.e.debutMs + 30_000L
        val sat = GlobeRenduPc.ou(sc, t)!!.first
        // « Poursuite », « satellite »: the view on the satellite; « sol »: on my station; « espace »: between both.
        fun angle(a: DoubleArray, b: DoubleArray) = Math.toDegrees(Math.acos((a[0] * b[0] + a[1] * b[1] + a[2] * b[2]).coerceIn(-1.0, 1.0)))
        assertTrue(angle(GlobeRenduPc.centreCamera(sc, t, "poursuite"), sat) < 3)
        assertTrue(angle(GlobeRenduPc.centreCamera(sc, t, "satellite"), sat) < 3)
        val qth = GlobeRenduPc.centreCamera(sc, t, "sol")
        assertTrue(angle(qth, sat) > 5)
        val milieu = GlobeRenduPc.centreCamera(sc, t, "espace")
        assertTrue(angle(milieu, sat) > 2 && angle(milieu, qth) > 2)
        // A frame with the chase camera differs from the overall view.
        val s1 = SessionRenduPc.Session(listOf(sc), "passages", ouverture = false, recap = false, camera = "poursuite")
        val s2 = SessionRenduPc.Session(listOf(sc), "passages", ouverture = false, recap = false, camera = "espace")
        val tr = SessionRenduPc.Trame.Passe(0, t)
        val a = SessionRenduPc.image(s1, tr, 320, 180); val b = SessionRenduPc.image(s2, tr, 320, 180)
        var diff = 0
        for (y in 0 until 180) for (x in 0 until 320) if (a.getRGB(x, y) != b.getRGB(x, y)) diff++
        assertTrue("$diff", diff > 1000)
    }

    @Test
    fun le_logo_et_les_sous_titres_dans_les_images_et_les_cartes() {
        val w = 1280; val h = 720
        val base = SessionRenduPc.Session(scenes(), "passages", SessionRenduPc.Vitesses(passage = 30.0), titre = "Essai", vignettes = true)
        val plan = SessionRenduPc.plan(base)
        val tr = plan.first { it is SessionRenduPc.Trame.Passe && it.i == 1 } as SessionRenduPc.Trame.Passe
        val lg = LogoFilmPc.Logo(java.awt.image.BufferedImage(40, 40, java.awt.image.BufferedImage.TYPE_INT_ARGB).also { b ->
            for (y in 0 until 40) for (x in 0 until 40) b.setRGB(x, y, 0xFF00FF00.toInt()) }, 1f, 0f, 0.1f, 1f)
        val st = listOf(SousTitresPc.Replique(tr.t - 500, tr.t + 5_000, "Bonjour la classe", "Hello class"))
        val sans = SessionRenduPc.image(base, tr, w, h)
        val avec = SessionRenduPc.image(SessionRenduPc.Session(scenes(), "passages", SessionRenduPc.Vitesses(passage = 30.0), titre = "Essai", vignettes = true,
            logo = lg, soustitres = st), tr, w, h)
        ImageIO.write(avec, "png", File(echantillons, "session-logo-soustitres.png"))
        // The logo: its green at the top right corner (128 px wide), absent without it.
        assertTrue(proche(avec.getRGB(w - 60, 60), Color(0, 255, 0), 4))
        assertTrue(!proche(sans.getRGB(w - 60, 60), Color(0, 255, 0), 40))
        // The subtitles: white text appears at the bottom, where there was none.
        var blancs = 0
        for (y in 350 until h) for (x in 300 until 980) if (((avec.getRGB(x, y) shr 8) and 255) > 235 && (avec.getRGB(x, y) and 255) > 235 && ((avec.getRGB(x, y) shr 16) and 255) > 235) blancs++
        var blancsSans = 0
        for (y in 350 until h) for (x in 300 until 980) if (((sans.getRGB(x, y) shr 8) and 255) > 235 && (sans.getRGB(x, y) and 255) > 235 && ((sans.getRGB(x, y) shr 16) and 255) > 235) blancsSans++
        assertTrue("sous-titres $blancs / $blancsSans", blancs > blancsSans + 100)
        // The mapping with the silences skipped: the frames run fast, then at real time over the spoken line; the first frame showing it is its start.
        val sc = scenes(); val dt = sc[1].e.debutMs + 100_000L
        val ligne = listOf(SousTitresPc.Replique(dt, dt + 4_000L, "Bonjour", "Hello"))
        val s2 = SessionRenduPc.Session(sc, "passages", SessionRenduPc.Vitesses(passage = 30.0), son = true, soustitres = ligne, voix = SousTitresPc.plages(ligne),
            enregistres = listOf(sc[1].e.debutMs..sc[1].e.finMs), sonAccelere = false)
        val p2 = SessionRenduPc.plan(s2).filterIsInstance<SessionRenduPc.Trame.Passe>()
        val premier = p2.first { SousTitresPc.ligneA(ligne, it.t) != null }
        assertTrue("premier cadre ${premier.t - dt} ms apres le debut de la ligne", premier.t - dt in 0..130)
        val dedans = p2.filter { it.t in dt..(dt + 3_000L) }
        assertTrue(dedans.size >= 20)
        assertTrue(dedans.zipWithNext().all { (a, b) -> b.t - a.t in 100..150 })
        // The cards carry the logo too.
        val carte = SessionRenduPc.debut(SessionRenduPc.Session(scenes(), "passages", SessionRenduPc.Vitesses(passage = 30.0), titre = "Essai", logo = lg), w, h)
        assertTrue(carte.isNotEmpty())
        assertTrue(proche(carte[0].first.invoke().getRGB(w - 60, 60), Color(0, 255, 0), 4))
    }

    @Test
    fun une_video_avec_musique_fondu_logo_et_sous_titres() {
        val ff = RenduPc.ffmpeg() ?: return
        val musique = File(echantillons, "musique-essai.wav")
        val g = ProcessBuilder(ff, "-y", "-loglevel", "error", "-f", "lavfi", "-i", "sine=frequency=440:duration=4", musique.path).redirectErrorStream(true).start()
        g.inputStream.readBytes(); g.waitFor()
        assertTrue(musique.isFile)
        val sc = scenes().take(1)
        val dt = sc[0].e.debutMs + 60_000L
        val lg = LogoFilmPc.Logo(java.awt.image.BufferedImage(20, 20, java.awt.image.BufferedImage.TYPE_INT_ARGB).also { b -> for (y in 0 until 20) for (x in 0 until 20) b.setRGB(x, y, 0xFFFF8800.toInt()) }, 0.95f, 0.05f, 0.1f, 0.8f)
        val un = SessionRenduPc.Session(sc, "passages", SessionRenduPc.Vitesses(passage = 60.0, image = 20.0), avant = 60_000L, apres = 30_000L, titre = null,
            logo = lg, soustitres = listOf(SousTitresPc.Replique(dt, dt + 3000, "Bonjour", "Hello")), fondu = true, musique = MusiqueFilmPc.Reglage(musique, 0.3f, true))
        val mp4 = SessionRenduPc.video(un, File(echantillons, "passage-musique.mp4")) {}!!
        assertEquals(SessionRenduPc.trames(un).toDouble() / SessionRenduPc.FPS, duree(ff, mp4), 0.5)
        // An audio stream is there (the music alone: no recording).
        val p = ProcessBuilder(ff.replace("ffmpeg", "ffprobe"), "-v", "error", "-select_streams", "a", "-show_entries", "stream=codec_name", "-of", "csv=p=0", mp4.path).redirectErrorStream(true).start()
        assertEquals("aac", p.inputStream.bufferedReader().readText().trim())
    }

    @Test
    fun la_voix_sous_la_musique_garde_son_pas() {
        // The film's sound is written by 8192-sample buffers (RenduPc.ecritWav): 8192 is not a whole number of 20 ms blocks at 24 kHz.
        // The recording under the music must come out sample for sample — it used to skip 448 samples a buffer (+5.5 %: the
        // subtitles, at the pictures' time, fell 15 s behind the voice over a 5 min film).
        val rate = 24_000; val total = 60L * rate
        val voix = ShortArray(total.toInt()) { i -> ((i % 30_000) - 15_000).toShort() }
        val muette = ShortArray(rate)
        val f = File.createTempFile("satme-mix", ".wav")
        try {
            RenduPc.ecritWav(MusiqueFilmPc.mixe(SourcePcm.de(voix), rate, muette, MusiqueFilmPc.Reglage(File("x"), 0.5f, true), total), rate, f)
            val b = f.readBytes()
            assertEquals(44 + 2 * total.toInt(), b.size)
            var ecarts = 0
            for (i in 0 until total.toInt()) { val v = ((b[44 + 2 * i].toInt() and 0xFF) or (b[45 + 2 * i].toInt() shl 8)).toShort(); if (v != voix[i]) ecarts++ }
            assertEquals(0, ecarts)
        } finally { f.delete() }
        // Whatever the buffers' sizes, odd ones included.
        for (taille in listOf(1, 7, 479, 481, 1000, 8192)) {
            val src = MusiqueFilmPc.mixe(SourcePcm.de(voix.copyOf(5000)), rate, muette, MusiqueFilmPc.Reglage(File("x"), 0.5f, true), 5000)
            val out = ShortArray(5000); var n = 0; val buf = ShortArray(taille)
            while (n < out.size) { val k = src.lis(buf); if (k <= 0) break; System.arraycopy(buf, 0, out, n, k); n += k }
            assertTrue("tampon $taille", out.contentEquals(voix.copyOf(5000)))
        }
    }

    @Test
    fun la_musique_baisse_sous_une_voix_et_le_fondu_assombrit() {
        val rate = 8000; val total = 10L * rate
        // A "voice" (300 Hz) from 5.5 s to 7 s; the music (1000 Hz) all along.
        val voix = ShortArray(total.toInt()) { i -> val s = i / rate.toDouble(); if (s in 5.5..7.0) (8000 * Math.sin(2 * Math.PI * 300 * s)).toInt().toShort() else 0 }
        val musique = ShortArray(rate) { i -> (10000 * Math.sin(2 * Math.PI * 1000 * i / rate.toDouble())).toInt().toShort() }
        val out = ShortArray(total.toInt()); val src = MusiqueFilmPc.mixe(SourcePcm.de(voix), rate, musique, MusiqueFilmPc.Reglage(File("x"), 0.5f, true), total)
        var n = 0; val b = ShortArray(4000); while (n < out.size) { val k = src.lis(b); if (k <= 0) break; System.arraycopy(b, 0, out, n, k); n += k }
        assertEquals(out.size, n)
        fun goertzel(a: Int, z: Int, f: Double): Double { var re = 0.0; var im = 0.0; for (i in a until z) { val w = 2 * Math.PI * f * i / rate; re += out[i] * Math.cos(w); im += out[i] * Math.sin(w) }; return Math.hypot(re, im) / (z - a) }
        val libre = goertzel((4.0 * rate).toInt(), (4.5 * rate).toInt(), 1000.0)
        val duck = goertzel((6.2 * rate).toInt(), (6.7 * rate).toInt(), 1000.0)
        assertTrue("libre $libre duck $duck", duck < libre * 0.4 && duck > libre * 0.1)
        // Faded in at the very start and out at the end.
        assertTrue(goertzel(0, 800, 1000.0) < libre * 0.2)
        // The music runs at its own constant pace for the film's whole length (here looped 10 times): the same tone, neither higher nor lower, late as early.
        assertTrue(goertzel((8.0 * rate).toInt(), (8.5 * rate).toInt(), 1000.0) > 4 * goertzel((8.0 * rate).toInt(), (8.5 * rate).toInt(), 1100.0)); assertTrue(goertzel(total.toInt() - 800, total.toInt(), 1000.0) < libre * 0.2)
        // The fade through black: dark at the first frame, whole in the middle, dipping at a boundary.
        assertEquals(1f, MusiqueFilmPc.facteur(100, 200, listOf(50), 5), 0f)
        assertTrue(MusiqueFilmPc.facteur(0, 200, listOf(50), 5) < 0.2f); assertTrue(MusiqueFilmPc.facteur(199, 200, listOf(50), 5) < 0.2f)
        assertTrue(MusiqueFilmPc.facteur(50, 200, listOf(50), 5) < 0.2f)
        val c = java.awt.image.BufferedImage(4, 4, java.awt.image.BufferedImage.TYPE_INT_RGB).also { it.setRGB(1, 1, 0xFFFFFF) }
        assertEquals(0xFFFFFF, MusiqueFilmPc.assombri(c, 1f).getRGB(1, 1) and 0xFFFFFF)
        assertTrue((MusiqueFilmPc.assombri(c, 0.5f).getRGB(1, 1) and 0xFF) in 120..135); assertEquals(0xFFFFFF, c.getRGB(1, 1) and 0xFFFFFF)
    }

    @Test
    fun le_credit_de_la_musique_ia_ne_change_pas_la_duree() {
        val w = 640; val h = 360
        val rg = MusiqueFilmPc.Reglage(File("x"), 0.3f, true, "Musique générée par IA (ACE-Step 1.5, MIT)")
        // The film's length is the same with and without the music, the margins before and after and the markers included.
        for (recap in listOf(false, true)) for (marq in listOf(false, true)) {
            fun session(m: MusiqueFilmPc.Reglage?): SessionRenduPc.Session {
                val sc = scenes().take(1); val e = sc[0].e
                return SessionRenduPc.Session(sc, "passages", SessionRenduPc.Vitesses(passage = 40.0, image = 10.0), recap = recap, avant = 240_000L, apres = 180_000L, musique = m, fondu = true,
                    marqueurs = if (marq) mapOf(e.id to ((e.debutMs + 60_000L)..(e.finMs - 60_000L))) else emptyMap())
            }
            assertEquals("recap $recap marq $marq", SessionRenduPc.trames(session(null)), SessionRenduPc.trames(session(rg)))
        }
        val avec = SessionRenduPc.Session(scenes().take(1), "passages", SessionRenduPc.Vitesses(), recap = false, musique = rg)
        assertTrue(SessionRenduPc.fin(avec, w, h).isEmpty())
        // No closing card: the credit is on the last frames of the pass, not before.
        val plan = SessionRenduPc.plan(avec).filterIsInstance<SessionRenduPc.Trame.Passe>()
        fun bas(tr: SessionRenduPc.Trame.Passe): Int { val img = SessionRenduPc.image(avec, tr, w, h); var n = 0
            for (y in h - 30 until h - 8) for (x in 150 until w - 150) { val c = img.getRGB(x, y); if ((c and 0xFF) in 150..215 && ((c shr 16) and 0xFF) in 140..185 && ((c shr 8) and 0xFF) in 160..200) n++ }; return n }
        assertTrue("fin ${bas(plan.last())} milieu ${bas(plan[plan.size / 2])}", bas(plan.last()) > bas(plan[plan.size / 2]) + 12)
        // With a closing card, the credit is on it.
        val avec2 = SessionRenduPc.Session(scenes().take(1), "passages", SessionRenduPc.Vitesses(), recap = true, musique = rg)
        val f = SessionRenduPc.fin(avec2, w, h); assertTrue(f.isNotEmpty())
        val img = f.last().first(); var clair = 0; for (y in h - 40 until h) for (x in 0 until w) if ((img.getRGB(x, y) and 0xFF) > 150) clair++
        assertTrue("credit $clair", clair > 60)
    }

    @Test
    fun les_deux_marqueurs_remplacent_l_aos_et_le_los() {
        val sc = scenes().take(1); val e = sc[0].e
        fun s(m: Map<String, LongRange>) = SessionRenduPc.Session(sc, "passages", SessionRenduPc.Vitesses(hors = 1000.0, passage = 20.0, image = 5.0), avant = 300_000L, apres = 300_000L, marqueurs = m)
        assertEquals(e.debutMs..e.finMs, s(emptyMap()).passages[0])
        val deb = e.debutMs + 90_000L; val fin = e.finMs - 90_000L
        assertEquals(deb..fin, s(mapOf(e.id to (deb..fin))).passages[0])
        // Outside the window: brought back into it; crossed: kept apart.
        val f = s(emptyMap()).fenetres[0]
        val p = s(mapOf(e.id to ((f.first - 9_999_999L)..(f.last + 9_999_999L)))).passages[0]
        assertEquals(f.first, p.first); assertEquals(f.last, p.last)
        val croise = s(mapOf(e.id to (fin..deb))).passages[0]
        assertTrue(croise.last > croise.first)
        // What the markers mean: fast before the first one, the pass pace between, fast after the second; the film changes with them.
        val a = SessionRenduPc.Allure(listOf(0L..1_000_000L), emptyList(), false, SessionRenduPc.Vitesses(1000.0, 20.0, 5.0), passages = listOf(300_000L..600_000L))
        assertEquals(20.0, a.a(450_000L), 0.5); assertTrue(a.a(20_000L) > 500.0); assertTrue(a.a(980_000L) > 500.0)
        assertTrue(SessionRenduPc.trames(s(emptyMap())) != SessionRenduPc.trames(s(mapOf(e.id to (deb..fin)))))
        assertEquals(mapOf("a" to (5L..9L)), SessionRenduPc.marqueurs("""{"a":[5,9],"b":[9,5],"c":"x"}"""))
        assertTrue(SessionRenduPc.marqueurs("pas du json").isEmpty())
    }

    @Test
    fun hors_des_reperes_tout_est_accelere_et_muet_comme_a_l_apercu() {
        val sc = scenes(avecSon = true).drop(1).take(1); val e = sc[0].e
        val deb = e.debutMs + 120_000L; val fin = e.finMs - 120_000L
        val v = SessionRenduPc.Vitesses(hors = 1000.0, passage = 20.0, image = 5.0)
        // Activity heard, a real-time stretch and a voice, before the first marker, between them, and after the second.
        val avant = (e.debutMs + 20_000L)..(e.debutMs + 80_000L); val dedans = (deb + 30_000L)..(deb + 90_000L); val apres = (fin + 30_000L)..(fin + 80_000L)
        val ecoutes = listOf(avant, dedans, apres)
        fun session(marq: Boolean) = SessionRenduPc.Session(sc, "passages", v, avant = 240_000L, apres = 240_000L, son = true,
            accelere = ecoutes.map { JournalPassage.Segment(it.first, it.last, 1) }, entendus = ecoutes, enregistres = listOf((e.debutMs - 200_000L)..(e.finMs + 200_000L)),
            voix = listOf((e.debutMs + 90_000L)..(e.debutMs + 100_000L), (deb + 100_000L)..(deb + 110_000L)),
            marqueurs = if (marq) mapOf(e.id to (deb..fin)) else emptyMap())
        val sans = session(false); val avec = session(true)
        // Without markers the stretches play at ×1, as ever (the films already set keep their look).
        assertEquals(1.0, SessionRenduPc.chronologie(sans).allure.a(avant.first + 20_000L), 0.01)
        val c = SessionRenduPc.chronologie(avec)
        // With them: fast before the first, ×1 between, fast after the second, whatever was heard outside.
        assertTrue("avant ${c.allure.a(avant.first + 20_000L)}", c.allure.a(avant.first + 20_000L) > 100.0)
        assertEquals(1.0, c.allure.a(dedans.first + 20_000L), 0.01)
        assertTrue("apres ${c.allure.a(apres.first + 20_000L)}", c.allure.a(apres.first + 20_000L) > 100.0)
        // No sound outside the markers, nothing imposed there, the paces by the pass only.
        assertTrue(avec.enregistres.all { it.first >= deb && it.last <= fin })
        assertTrue(avec.ecoute.all { it.first >= deb && it.last <= fin } && avec.actifs.all { it.first >= deb && it.last <= fin })
        assertTrue(avec.imposes!!.all { it.deMs >= deb && it.aMs <= fin })
        assertTrue(avec.horsRepere(avant.first) && avec.horsRepere(apres.first) && !avec.horsRepere(dedans.first))
        // Shorter than without them (the heard parts outside no longer play in real time); the preview's timeline and the file's are one: the same frames.
        assertTrue(SessionRenduPc.trames(avec) < SessionRenduPc.trames(sans))
        val plan = SessionRenduPc.plan(avec).filterIsInstance<SessionRenduPc.Trame.Passe>()
        assertEquals(SessionRenduPc.trames(avec), SessionRenduPc.chronologie(avec).trames)
        // In the frames before the first marker the real time jumps (never ×1: 125 ms a frame there would be a step of 125 ms).
        val av = plan.filter { it.t in avant }.zipWithNext().map { (a, b) -> b.t - a.t }
        assertTrue("pas avant : $av", av.isEmpty() || av.all { it > 1000L })
        // The music alongside: its length is the final timeline's, whatever the markers.
        val rg = MusiqueFilmPc.Reglage(File("x"), 0.3f, true, null)
        val avecM = SessionRenduPc.Session(sc, "passages", v, avant = 240_000L, apres = 240_000L, son = true, marqueurs = mapOf(e.id to (deb..fin)), musique = rg)
        val sansM = SessionRenduPc.Session(sc, "passages", v, avant = 240_000L, apres = 240_000L, son = true, marqueurs = mapOf(e.id to (deb..fin)))
        assertEquals(SessionRenduPc.trames(sansM), SessionRenduPc.trames(avecM))
    }

    /** The case of Olivier's export: a stretch chosen (« moment ») beginning after the AOS and ending after the LOS, the markers inside it. */
    private fun momentAvecRepères(son: Boolean = true, musique: MusiqueFilmPc.Reglage? = null, st: Boolean = false, marq: Boolean = true,
                                  deb: Long = 318_000L, fin: Long = 0L): SessionRenduPc.Session {
        val sc = scenes(avecSon = son).drop(1).take(1); val e = sc[0].e
        val morceau = (e.debutMs + 52_000L)..(e.finMs + 138_000L)
        val ligne = listOf(SousTitresPc.Replique(e.debutMs + 330_000L, e.debutMs + 336_000L, "Bonjour", "Hello"))
        return SessionRenduPc.Session(sc, "passages", SessionRenduPc.Vitesses(hors = 1000.0, passage = 20.0, image = 3.0), avant = 60_000L, apres = 200_000L, son = son,
            morceau = morceau, ouverture = false, recap = false, musique = musique, soustitres = if (st) ligne else emptyList(), voix = if (st) SousTitresPc.plages(ligne) else emptyList(),
            marqueurs = if (marq) mapOf(e.id to ((e.debutMs + deb)..(e.finMs + fin))) else emptyMap())
    }

    @Test
    fun un_moment_choisi_respecte_les_reperes() {
        val e = scenes()[1].e
        assertTrue("passage trop court pour ce cas : ${e.dureeMs}", e.dureeMs > 330_000L)
        val sans = SessionRenduPc.chronologie(momentAvecRepères(marq = false))
        val deb = e.debutMs + 318_000L
        // Without markers, a stretch chosen is real time throughout (as ever): 8 frames a second over the whole range.
        val reel = (e.finMs + 138_000L) - (e.debutMs + 52_000L)
        assertEquals(reel / 1000.0 * SessionRenduPc.FPS, sans.trames.toDouble(), 20.0)
        for (variante in listOf(Triple(true, null as MusiqueFilmPc.Reglage?, false), Triple(false, null, true), Triple(true, MusiqueFilmPc.Reglage(File("x"), 0.3f, true, "IA"), true))) {
            val s = momentAvecRepères(son = variante.first, musique = variante.second, st = variante.third)
            val c = SessionRenduPc.chronologie(s)
            // Before the first marker and after the second: fast; between: real time.
            assertTrue("avant ${c.allure.a(e.debutMs + 150_000L)}", c.allure.a(e.debutMs + 150_000L) > 100.0)
            assertEquals(1.0, c.allure.a(deb + 20_000L), 0.01)
            assertTrue("apres ${c.allure.a(e.finMs + 100_000L)}", c.allure.a(e.finMs + 100_000L) > 100.0)
            // The film is far shorter than the range (only the pass between the markers runs in real time).
            val entre = (e.finMs - deb) / 1000.0 * SessionRenduPc.FPS
            assertTrue("${c.trames} images pour ${sans.trames}", c.trames < entre + 0.2 * sans.trames && c.trames < sans.trames * 0.8)
            assertEquals(SessionRenduPc.trames(s), c.trames)
            assertTrue(s.enregistres.none { it.first < deb && it.last >= e.debutMs + 52_000L })
        }
        // The same with and without the music: one length.
        assertEquals(SessionRenduPc.trames(momentAvecRepères(son = false)), SessionRenduPc.trames(momentAvecRepères(son = false, musique = MusiqueFilmPc.Reglage(File("x"), 0.3f, true, null))))
    }

    @Test
    fun un_moment_avec_reperes_rendu_par_ffmpeg_est_plus_court_que_la_plage() {
        val ff = RenduPc.ffmpeg() ?: return
        val e = scenes()[1].e
        // Markers: only the last 40 s of the pass in real time; the rest of the stretch chosen runs fast.
        val s = momentAvecRepères(son = false, deb = e.dureeMs - 40_000L)
        val reel = ((e.finMs + 138_000L) - (e.debutMs + 52_000L)) / 1000.0
        val mp4 = SessionRenduPc.video(s, File(echantillons, "moment-reperes.mp4")) {}!!
        val d = duree(ff, mp4)
        assertEquals(SessionRenduPc.trames(s).toDouble() / SessionRenduPc.FPS, d, 0.5)
        assertTrue("duree $d s pour une plage reelle de $reel s", d < reel * 0.4 && d > 40.0)
    }

    @Test
    fun le_bruit_de_la_radio_baisse_hors_parole_et_donnees() {
        val rate = 8000; val fps = SessionRenduPc.FPS; val total = 8 * rate
        // Noise all along (a 3 kHz tone), a "voice" (300 Hz) from 3 s to 5 s.
        val son = ShortArray(total) { i -> val t = i / rate.toDouble(); ((3000 * Math.sin(2 * Math.PI * 3000 * t)) + (if (t in 3.0..5.0) 8000 * Math.sin(2 * Math.PI * 300 * t) else 0.0)).toInt().toShort() }
        val garde = BooleanArray(8 * fps) { k -> k / fps.toDouble() in 3.0..5.0 }
        fun passe(q: Float): ShortArray { val s = MusiqueFilmPc.attenue(SourcePcm.de(son), rate, garde, fps, q); val o = ShortArray(total); var n = 0; val b = ShortArray(1000)
            while (n < total) { val k = s.lis(b); if (k <= 0) break; System.arraycopy(b, 0, o, n, k); n += k }; assertEquals(total, n); return o }
        fun niveau(a: ShortArray, de: Double, vers: Double, f: Double): Double { var re = 0.0; var im = 0.0
            for (i in (de * rate).toInt() until (vers * rate).toInt()) { val w = 2 * Math.PI * f * i / rate; re += a[i] * Math.cos(w); im += a[i] * Math.sin(w) }; return Math.hypot(re, im) / ((vers - de) * rate) }
        val nul = passe(0f); val mi = passe(0.7f); val plein = passe(1f)
        assertTrue(nul.contentEquals(son))
        // Outside the voice: the noise at 30 % (70 % removed), at 0 with 100 %; in the voice it is whole.
        assertEquals(0.3, niveau(mi, 6.0, 7.5, 3000.0) / niveau(son, 6.0, 7.5, 3000.0), 0.03)
        assertTrue(niveau(plein, 6.0, 7.5, 3000.0) < 0.02 * niveau(son, 6.0, 7.5, 3000.0))
        assertEquals(1.0, niveau(mi, 3.5, 4.5, 300.0) / niveau(son, 3.5, 4.5, 300.0), 0.03)
        // No click: the change is smooth (the largest step between samples stays near the signal's own).
        var pas = 0; for (i in 1 until total) pas = maxOf(pas, Math.abs(plein[i] - plein[i - 1]))
        var pasSon = 0; for (i in 1 until total) pasSon = maxOf(pasSon, Math.abs(son[i] - son[i - 1]))
        assertTrue("saut $pas / $pasSon", pas <= pasSon + 200)
        // The frames kept: the voice, data and pictures marked; the others lowered; the film's length is untouched.
        val sc = scenes(avecSon = true).drop(1).take(1); val e = sc[0].e
        val a = SessionRenduPc.Session(sc, "passages", SessionRenduPc.Vitesses(passage = 40.0), attenuation = 0.7f, gardes = listOf((e.debutMs + 100_000L)..(e.debutMs + 140_000L)))
        val b = SessionRenduPc.Session(sc, "passages", SessionRenduPc.Vitesses(passage = 40.0))
        assertEquals(SessionRenduPc.trames(b), SessionRenduPc.trames(a))
        val plan = SessionRenduPc.plan(a); val g = SessionRenduPc.gardeParTrame(a, plan, 0)
        assertEquals(plan.size, g.size)
        assertTrue(g.indices.any { g[it] } && g.indices.any { !g[it] })
        assertTrue(plan.indices.all { k -> val t = (plan[k] as? SessionRenduPc.Trame.Passe)?.t; t == null || g[k] == (t in (e.debutMs + 100_000L)..(e.debutMs + 140_000L)) })
    }

    /** The real recording of the ISS pass (17:43) through the film's own path: the sound of a stretch chosen, with and without the squelch. */
    @Test
    fun le_film_d_un_vrai_enregistrement_baisse_le_souffle() {
        val ff = RenduPc.ffmpeg() ?: return
        val wav = File(System.getProperty("user.home"), ".satme/enregistrements/SatMe_ISS_20261116_164351Z.wav")
        org.junit.Assume.assumeTrue("enregistrement absent", wav.isFile)
        val sc = scenes(avecSon = true).drop(1).take(1); val e = sc[0].e
        // The recording laid on this pass's time: its start at the pass's AOS - 60 s; the stretch chosen: 3 minutes from the 5th minute.
        val origine = e.debutMs - 60_000L
        val dossier = File(echantillons, "reel").apply { mkdirs() }
        val sp = fr.f4ioz.satcombo.domain.SonPassage.fabrique(listOf(fr.f4ioz.satcombo.domain.SonPassage.Morceau(wav, origine, 0L, 680_000L)), origine, origine + 680_000L, dossier, JournalPc.decodeur)!!
        try {
            val morceau = (origine + 300_000L)..(origine + 360_000L)
            fun rend(att: Float): DoubleArray {
                val s = SessionRenduPc.Session(sc, "passages", SessionRenduPc.Vitesses(passage = 40.0), avant = 600_000L, apres = 600_000L, son = true, morceau = morceau, ouverture = false, recap = false,
                    enregistres = listOf(origine..(origine + 680_000L)), attenuation = att, gardes = emptyList())
                val mp4 = SessionRenduPc.video(s, File(echantillons, "reel-$att.mp4"), SessionRenduPc.Son(mapOf(0 to sp), mapOf(0 to origine), sp.rate), dossier) {}!!
                val pcm = File(echantillons, "reel-$att.pcm")
                ProcessBuilder(ff, "-y", "-v", "error", "-i", mp4.path, "-vn", "-ac", "1", "-ar", "24000", "-f", "s16le", pcm.path).redirectErrorStream(true).start().let { it.inputStream.readBytes(); it.waitFor() }
                val b = pcm.readBytes(); val a = ShortArray(b.size / 2) { i -> ((b[2 * i].toInt() and 0xFF) or (b[2 * i + 1].toInt() shl 8)).toShort() }
                return DoubleArray(a.size / 24_000) { sec -> var q = 0.0; for (i in sec * 24_000 until (sec + 1) * 24_000) q += a[i].toDouble() * a[i]; 20 * Math.log10(Math.sqrt(q / 24_000) + 1e-9) }
            }
            val sans = rend(0f); val avec = rend(1f)
            System.err.println("REEL sans : " + sans.map { it.toInt() } + "\nREEL avec : " + avec.map { it.toInt() })
            val bas = sans.indices.count { sans[it] - avec[it] >= 30.0 }
            assertTrue("secondes baissees de 30 dB : $bas / ${sans.size}", bas >= sans.size / 3)
        } finally { sp.close() }
    }

    @Test
    fun les_zones_vides_a_la_main() {
        val (c, g) = SessionRenduPc.zonesSilence("1000-2000, g:5000-6000,3-1,abc,7000-7500")
        assertEquals(listOf(1000L..2000L, 7000L..7500L), c); assertEquals(listOf(5000L..6000L), g)
        assertTrue(SessionRenduPc.zonesSilence("").first.isEmpty())
        // The cut: the zone's windows closed whatever the squelch says (off here: all open before), the kept ones opened again.
        val rate = 24_000; val n = SquelchFilmPc.fenetre(rate)
        val sc = scenes(avecSon = true).drop(1).take(1)
        val s = SessionRenduPc.Session(sc, "passages", SessionRenduPc.Vitesses(), son = true, silences = listOf(1_000L..3_000L), gardesMan = listOf(2_000L..2_500L))
        val dossier = File(echantillons, "sil").apply { mkdirs() }
        val son = ShortArray(5 * rate) { 3000 }
        val tmp = File(dossier, "zone.wav")
        RenduPc.ecritWav(SourcePcm.de(son), rate, tmp)
        val sp = fr.f4ioz.satcombo.domain.SonPassage.fabrique(listOf(fr.f4ioz.satcombo.domain.SonPassage.Morceau(tmp, 0L, 0L, 5_000L)), 0L, 5_000L, dossier, JournalPc.decodeur)!!
        try {
            val m = SessionRenduPc.masqueDe(s, sp, 0L)
            fun ouvert(ms: Long) = m[(ms * rate / 1000 / n).toInt()]
            assertTrue(ouvert(500)); assertTrue(!ouvert(1_200)); assertTrue(!ouvert(1_800)); assertTrue(!ouvert(2_800)); assertTrue(ouvert(4_000))
            // The cut wins where a kept zone lies inside a cut one.
            assertTrue(!ouvert(2_200))
            // Applied: the cut zone silent at 100 %, the rest whole, with an eased edge.
            val out = SquelchFilmPc.applique(son, 0L, m, rate, 1f)
            assertEquals(3000.0, out[(0.5 * rate).toInt()].toDouble(), 2.0); assertEquals(0.0, out[(1.5 * rate).toInt()].toDouble(), 2.0); assertEquals(3000.0, out[(4 * rate).toInt()].toDouble(), 2.0)
            assertTrue(out[(1.0 * rate).toInt() + 100] in 0..3000)
        } finally { sp.close() }
    }

    @Test
    fun les_intros_des_mascottes() {
        val sc = scenes().take(1)
        val info = IntroFilmPc.Info("ISS", "F4IOZ", "JN18DU", "2026-11-16")
        val w = 640; val h = 360
        for (qui in listOf(MascottesBoitier.Qui.GAMMA, MascottesBoitier.Qui.KEPLER, MascottesBoitier.Qui.DOPPLER)) for (style in IntroFilmPc.STYLES) {
            val r = IntroFilmPc.Reglage(qui, style, 3, true)
            val n = IntroFilmPc.nbImages(r); assertEquals(24, n)
            val a = IntroFilmPc.image(0, r, info, w, h); val m = IntroFilmPc.image(n / 2, r, info, w, h); val z = IntroFilmPc.image(n - 1, r, info, w, h)
            fun diff(x: BufferedImage, y: BufferedImage): Int { var d = 0; for (j in 0 until h step 2) for (i in 0 until w step 2) if (x.getRGB(i, j) != y.getRGB(i, j)) d++; return d }
            assertTrue("$qui $style : l'image bouge ${diff(a, m)}", diff(a, m) > 300 && diff(m, z) > 300)
            // The last frame holds the title: the SatMe mark's cyan and the satellite in gold at the right.
            var or = 0; for (j in 0 until h) for (i in w / 2 until w) if (proche(z.getRGB(i, j), Color(0xFF, 0xC9, 0x4D), 30)) or++
            assertTrue("$qui $style titre $or", or > 60)
            if (qui == MascottesBoitier.Qui.KEPLER && style == "entree") { ImageIO.write(m, "png", File(echantillons, "intro-kepler-entree.png")); ImageIO.write(z, "png", File(echantillons, "intro-kepler-fin.png")) }
            if (style == "radio") ImageIO.write(m, "png", File(echantillons, "intro-" + qui.name.lowercase() + "-radio.png"))
            if (style == "satellite" && qui == MascottesBoitier.Qui.GAMMA) ImageIO.write(IntroFilmPc.image(n * 3 / 5, r, info, w, h), "png", File(echantillons, "intro-gamma-satellite.png"))
            ImageIO.write(IntroFilmPc.imageOutro(IntroFilmPc.nbOutro() / 2, r, info, w, h), "png", File(echantillons, "outro-" + qui.name.lowercase() + ".png"))
        }
        // Added before the film: its seconds in the length, nothing else changes (the music and the credit included).
        fun trames(r: IntroFilmPc.Reglage?, rg: MusiqueFilmPc.Reglage? = null) = SessionRenduPc.trames(SessionRenduPc.Session(sc, "passages", SessionRenduPc.Vitesses(passage = 40.0), intro = r, musique = rg))
        val base = trames(null)
        assertEquals(base + 3 * SessionRenduPc.FPS, trames(IntroFilmPc.Reglage(MascottesBoitier.Qui.DOPPLER, "radio", 3)))
        assertEquals(base + 10 * SessionRenduPc.FPS, trames(IntroFilmPc.Reglage(MascottesBoitier.Qui.KEPLER, "entree", 10)))
        assertEquals(base + 6 * SessionRenduPc.FPS + 3 * SessionRenduPc.FPS, trames(IntroFilmPc.Reglage(MascottesBoitier.Qui.GAMMA, "satellite", 6, true)))
        assertEquals(trames(IntroFilmPc.Reglage(MascottesBoitier.Qui.GAMMA, "radio", 3, true)), trames(IntroFilmPc.Reglage(MascottesBoitier.Qui.GAMMA, "radio", 3, true), MusiqueFilmPc.Reglage(File("x"), 0.3f, true, "IA")))
        // Off: the usual (the opening cards as they were).
        assertEquals(SessionRenduPc.debut(SessionRenduPc.Session(sc, "passages", SessionRenduPc.Vitesses()), w, h).size, SessionRenduPc.debut(SessionRenduPc.Session(sc, "passages", SessionRenduPc.Vitesses(), intro = null), w, h).size)
        assertNull(IntroFilmPc.reglage("", "entree", "3", false)); assertEquals("entree", IntroFilmPc.reglage("kepler", "zz", "7", false)!!.style)
    }

    @Test
    fun le_titre_dans_la_bulle_et_le_trio() {
        val w = 640; val h = 360
        val long = "Passage exceptionnel de la Station spatiale internationale avec une classe d'école et l'astronaute OR4ISS depuis le Canada, une très longue histoire à raconter"
        val info = IntroFilmPc.Info("ISS", "F4IOZ", "JN18DU", "2026-11-16", long)
        val g0 = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB).createGraphics()
        // The text is fitted: lines no wider than the box, not taller, even for a very long title; a word too long is cut.
        for (txt in listOf("Court", long, "Supercalifragilisticexpialidocious".repeat(4))) {
            val (f, l) = IntroFilmPc.ajuste(g0, txt, 200.0, 70.0, 22f, 8f)
            val fm = g0.getFontMetrics(f)
            assertTrue("largeur $txt", l.all { fm.stringWidth(it) <= 200 }); assertTrue("hauteur $txt : ${l.size}", l.size * fm.height <= 70 || f.size2D <= 8f)
        }
        // The bubble says the title (or the text asked, or the mascot's words).
        val rT = IntroFilmPc.reglage("kepler", "entree", "3", false, "titre", "")!!
        assertEquals(long, IntroFilmPc.texteBulle(rT, info))
        assertEquals("Mon mot", IntroFilmPc.texteBulle(IntroFilmPc.reglage("kepler", "entree", "3", false, "libre", " Mon mot ")!!, info))
        assertTrue(IntroFilmPc.texteBulle(IntroFilmPc.reglage("kepler", "entree", "3", false)!!, info).contains("ISS"))
        assertEquals("ISS · 2026-11-16", IntroFilmPc.texteBulle(rT, IntroFilmPc.Info("ISS", "", "", "2026-11-16")))
        // The title in the bubble: the bubble (white) stays inside the frame, with text (dark) in it, on every frame where it shows.
        val dossier = echantillons
        for (k in listOf(12, 13, 14)) {
            val img = IntroFilmPc.image(k, rT, info, w, h)
            var blancs = 0; var xmin = w; var xmax = 0; for (j in 0 until h) for (i in 0 until w) if (img.getRGB(i, j) and 0xFFFFFF == 0xFFFFFF) { blancs++; xmin = minOf(xmin, i); xmax = maxOf(xmax, i) }
            assertTrue("bulle $k : $blancs", blancs > 3000 && xmin >= 0 && xmax < w)
            if (k == 14) ImageIO.write(img, "png", File(dossier, "intro-titre-bulle.png"))
        }
        // The trio: they come in one after the other, move, and end around the title; 3, 6 and 10 s.
        val trio = IntroFilmPc.reglage("trio", "x", "3", true, "titre", "")!!
        assertEquals("trio", trio.style)
        val n = IntroFilmPc.nbImages(trio); assertEquals(24, n)
        val f0 = IntroFilmPc.image(0, trio, info, w, h); val f1 = IntroFilmPc.image(5, trio, info, w, h); val f2 = IntroFilmPc.image(10, trio, info, w, h)
        val f3 = IntroFilmPc.image(15, trio, info, w, h); val fz = IntroFilmPc.image(n - 1, trio, info, w, h)
        fun diff(x: BufferedImage, y: BufferedImage): Int { var d = 0; for (j in 0 until h step 2) for (i in 0 until w step 2) if (x.getRGB(i, j) != y.getRGB(i, j)) d++; return d }
        assertTrue(diff(f0, f1) > 200 && diff(f1, f2) > 300 && diff(f2, f3) > 300 && diff(f3, fz) > 300)
        // Their three colours are there at the end (Gamma's blue, Kepler's gold, Doppler's orange) and the title's gold.
        fun couleur(img: BufferedImage, c: Color) = (0 until h step 2).sumOf { j -> (0 until w step 2).count { i -> proche(img.getRGB(i, j), c, 18) } }
        assertTrue(couleur(fz, Color(0x4F, 0xC3, 0xFF)) > 150); assertTrue(couleur(fz, Color(0xF2, 0xB5, 0x44)) > 150); assertTrue(couleur(fz, Color(0xFF, 0x7A, 0x59)) > 150)
        for (kk in listOf(2, 6, 10, 14, 18, 23)) ImageIO.write(IntroFilmPc.image(kk, trio, info, w, h), "png", File(dossier, "trio-$kk.png"))
        // The mark says SatMe once: its text is not written a second time (the white title text is gone from the closing frame).
        val kz = IntroFilmPc.image(23, IntroFilmPc.reglage("kepler", "entree", "3", false)!!, info, w, h)
        ImageIO.write(kz, "png", File(dossier, "intro-fin-un-satme.png"))
        // The length: the trio's seconds are added, a closing too.
        val base = SessionRenduPc.trames(SessionRenduPc.Session(scenes().take(1), "passages", SessionRenduPc.Vitesses(passage = 40.0)))
        assertEquals(base + 10 * SessionRenduPc.FPS, SessionRenduPc.trames(SessionRenduPc.Session(scenes().take(1), "passages", SessionRenduPc.Vitesses(passage = 40.0), intro = IntroFilmPc.reglage("trio", "", "10", false))))
    }

    @Test
    fun les_zones_automatiques_corrigees_a_la_main() {
        fun seg(d: Long, a: Long, v: Int) = JournalPassage.Segment(d, a, v)
        val base = listOf(seg(0, 10_000, 10), seg(10_000, 30_000, 1), seg(30_000, 60_000, 10))
        // Nothing forced: as detected. Forced fast over the middle of the ×1 stretch: the ×1 shrinks, the fast pace there; forced ×1 over a fast stretch: ×1 there.
        assertEquals(base, SessionRenduPc.corrigeSegments(base, emptyList(), emptyList(), false, 10))
        val a = SessionRenduPc.corrigeSegments(base, listOf(40_000L..50_000L), listOf(15_000L..20_000L), false, 8)
        fun vitesseA(l: List<JournalPassage.Segment>, t: Long) = l.first { t >= it.deMs && t < it.aMs }.vitesse
        assertEquals(1, vitesseA(a, 12_000)); assertEquals(8, vitesseA(a, 17_000)); assertEquals(1, vitesseA(a, 25_000))
        assertEquals(1, vitesseA(a, 45_000)); assertEquals(10, vitesseA(a, 35_000)); assertEquals(10, vitesseA(a, 55_000))
        assertTrue(a.zipWithNext().all { (x, y) -> x.aMs <= y.deMs })
        // The automatic ones taken over (set aside): only what is forced to ×1 stays at ×1.
        val b = SessionRenduPc.corrigeSegments(base, listOf(12_000L..22_000L), emptyList(), true, 10)
        assertEquals(listOf(seg(12_000, 22_000, 1)), b)
        // Through the film: a stretch forced to ×1 in a quiet part plays in real time; one forced fast inside the ×1 stretch does not.
        val sc = scenes(avecSon = true).drop(1).take(1); val e = sc[0].e
        fun s(l: List<JournalPassage.Segment>) = SessionRenduPc.Session(sc, "passages", SessionRenduPc.Vitesses(hors = 1000.0, passage = 40.0, image = 5.0), avant = 60_000L, apres = 60_000L, son = true, accelere = l)
        val auto = listOf(seg(e.debutMs + 60_000L, e.debutMs + 100_000L, 1))
        val avec = SessionRenduPc.corrigeSegments(auto, listOf((e.debutMs + 150_000L)..(e.debutMs + 170_000L)), listOf((e.debutMs + 70_000L)..(e.debutMs + 90_000L)), false, 10)
        val a0 = SessionRenduPc.chronologie(s(auto)).allure; val a1 = SessionRenduPc.chronologie(s(avec)).allure
        assertEquals(1.0, a0.a(e.debutMs + 80_000L), 0.01); assertTrue(a1.a(e.debutMs + 80_000L) > 3.0)
        assertTrue(a0.a(e.debutMs + 160_000L) > 3.0); assertEquals(1.0, a1.a(e.debutMs + 160_000L), 0.01)
    }
}

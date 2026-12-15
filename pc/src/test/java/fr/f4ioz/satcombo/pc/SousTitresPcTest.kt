/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.domain.SourcePcm
import fr.f4ioz.satcombo.phonie.ProtocolePhonie.Message
import fr.f4ioz.satcombo.phonie.ProtocolePhonie.Morceau
import fr.f4ioz.satcombo.phonie.ProtocolePhonie.Mot
import java.awt.image.BufferedImage
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SousTitresPcTest {
    private fun r(a: Long, b: Long, t: String, x: String = "") = SousTitresPc.Replique(a, b, t, x)

    @Test fun laLigneAffichee() {
        val l = listOf(r(1000, 3000, "Bonjour la classe", "Hello class"), r(5000, 6000, "Fin"))
        assertNull(SousTitresPc.ligneA(l, 500))
        assertEquals("Bonjour la classe", SousTitresPc.ligneA(l, 2000)!!.texte)
        // Held 2 s after its end (until the next line, which then takes over), gone after.
        assertNotNull(SousTitresPc.ligneA(l, 3200)); assertEquals("Bonjour la classe", SousTitresPc.ligneA(l, 4900)!!.texte)
        assertEquals("Fin", SousTitresPc.ligneA(l, 5100)!!.texte)
        assertNotNull(SousTitresPc.ligneA(l, 7900)); assertNull(SousTitresPc.ligneA(l, 8100))
        // Real time to read them; the manual shift moves lines and real time together.
        assertEquals(400L..5600L, SousTitresPc.plages(l)[0])
        val d = SousTitresPc.decale(l, -500)
        assertEquals(500L, d[0].deMs); assertEquals(2500L, d[0].aMs); assertEquals(l, SousTitresPc.decale(l, 0))
        assertEquals(-100L..5100L, SousTitresPc.plages(d)[0])
    }

    @Test fun lesMotsPlacentChaqueLigne() {
        val mots = (1..40).map { i -> fr.f4ioz.satcombo.phonie.ProtocolePhonie.Mot(i * 0.5, i * 0.5 + 0.4, " mot$i") } +
            fr.f4ioz.satcombo.phonie.ProtocolePhonie.Mot(20.5, 20.6, "s")
        val x = SousTitresPc.decoupeMots(mots, { it }, "", 0.9, 20.7)
        assertTrue(x.size >= 2)
        assertEquals(900L, x.first().deMs); assertEquals(20_700L, x.last().aMs)
        // The second line begins on its own first word's time.
        val premier = x[1].texte.substringBefore(' ').removePrefix("mot").toInt()
        assertEquals((premier * 500).toLong(), x[1].deMs)
        assertTrue(x.all { it.texte.length <= SousTitresPc.LIGNE_MAX })
        assertTrue(x.last().texte.endsWith("mot40s"))
    }

    @Test fun lEnveloppeRameneLaLigneSurLeSon() {
        // 16 kHz: noise to 1.0 s, a "voice" from 1.0 to 3.0 s, noise after.
        val pcm = FloatArray(5 * 16_000) { i -> val s = i / 16000.0; if (s in 1.0..3.0) (0.3 * Math.sin(2 * Math.PI * 400 * s)).toFloat() else (0.002 * (((i * 7919) % 41) - 20) / 20.0).toFloat() }
        val (d, a) = SousTitresPc.Enveloppe(pcm).cale(0.4, 3.9)
        assertEquals(1.0, d, 0.09); assertTrue("fin $a", a in 3.0..3.25)
        // Already on the sound: never moved forward, back a little at most (a quarter of a second).
        assertTrue(SousTitresPc.Enveloppe(pcm).cale(1.5, 2.5).first in 1.2..1.5)
    }

    @Test fun uneLongueLigneEstCoupeeSansPerdreDeTemps() {
        val mots = (1..40).joinToString(" ") { "mot$it" }
        val x = SousTitresPc.decoupe(r(0, 10_000, mots, mots.uppercase()))
        assertTrue(x.size >= 2)
        assertEquals(0L, x.first().deMs); assertEquals(10_000L, x.last().aMs)
        for (i in 1 until x.size) assertEquals(x[i - 1].aMs, x[i].deMs)
        assertEquals(mots, x.joinToString(" ") { it.texte })
        assertTrue(x.all { it.texte.length <= SousTitresPc.LIGNE_MAX + 12 })
    }

    @Test fun gardeEtRelit() {
        val d = File.createTempFile("satme-st", "").let { it.delete(); it.also { f -> f.mkdirs() } }
        try {
            val f = SousTitresPc.fichier(d, "pass/1:2")
            f.writeText(SousTitresPc.json(listOf(r(2, 3, "b", "B"), r(0, 1, "a")), "fr", "en"))
            val lu = SousTitresPc.lit(f)!!
            assertEquals("fr", lu.cible); assertEquals(listOf("a", "b"), lu.repliques.map { it.texte }); assertEquals("B", lu.repliques[1].traduction)
            assertNull(SousTitresPc.lit(File(d, "absent.json")))
        } finally { d.deleteRecursively() }
    }

    /** A fake engine: the voice found by the piece's own level, its words placed [avance] s too early (as Whisper's often are). */
    private class Faux(val avance: Double = 0.0) : MoteurPhonie {
        val recus = ArrayList<Int>()
        override fun demarre() = Message.Pret("faux", "cpu", "x", 0.0, "")
        override fun transcrit(id: Long, pcm: FloatArray, langue: String, traduire: Boolean) = transcrit(id, pcm, langue, traduire, "")
        override fun transcrit(id: Long, pcm: FloatArray, langue: String, traduire: Boolean, cible: String): Message {
            recus += pcm.size
            // The first and the last loud 20 ms frame of the piece: where the voice truly is.
            val e = (0 until pcm.size / 320).map { i -> (i * 320 until i * 320 + 320).sumOf { (pcm[it] * pcm[it]).toDouble() } }
            val seuil = e.max() * 0.2
            val d = e.indexOfFirst { it > seuil } * 0.02; val f = (e.indexOfLast { it > seuil } + 1) * 0.02
            val milieu = (d + f) / 2
            return Message.Reponse(id, "en", 0.9, 0.1, listOf(
                Morceau(maxOf(0.0, d - avance), milieu, " Hello class, this is OR4ISS", -0.2, 0.01, 1.0, if (traduire) "Bonjour la classe, ici OR4ISS" else "",
                    listOf(Mot(maxOf(0.0, d - avance), milieu, " Hello class, this is OR4ISS"))),
                Morceau(milieu, f + avance, " Thank you", -0.2, 0.01, 1.0, if (traduire) "Merci" else "", listOf(Mot(milieu, f + avance, " Thank you")))), "", cible)
        }
        override fun arrete() {}
    }

    private fun voixA(rate: Int, de: Double, a: Double, total: Double) = ShortArray((total * rate).toInt()) { i ->
        val s = i / rate.toDouble()
        if (s in de..a) (12000 * Math.sin(2 * Math.PI * 300 * s) * Math.sin(2 * Math.PI * 4 * s).let { if (it > 0) 1.0 else 0.4 } + 5000 * Math.sin(2 * Math.PI * 1100 * s)).toInt().toShort()
        else (((i * 7919) % 41) - 20).toShort()
    }

    @Test fun ecritUnEnregistrementAvecLeMoteur() {
        // 24 kHz (a recording's rate): 2 s of silence, the voice from 2.0 to 6.0 s, 3 s of silence; the recording begins at t0.
        val rate = 24_000
        val pcm = voixA(rate, 2.0, 6.0, 9.0)
        val t0 = 1_700_000_000_000L
        for (avance in listOf(0.0, 0.5)) {
            val moteur = Faux(avance)
            val l = SousTitresPc.ecrit(SourcePcm.de(pcm), rate, t0, moteur, SousTitresPc.Reglages("", "fr"))
            assertTrue("moteur appele : ${moteur.recus}", moteur.recus.isNotEmpty())
            assertTrue(l.isNotEmpty())
            // Whatever the engine's lead, the first line begins where the voice does (2.0 s) and the last ends where it ends (6.0 s): the
            // resampling, the cut in pieces and the words' times leave no constant offset.
            assertEquals("avance $avance : debut", t0 + 2_000.0, l.first().deMs.toDouble(), 90.0)
            assertTrue("avance $avance : fin ${l.last().aMs - t0}", l.last().aMs - t0 in 5_950L..6_250L)
            assertTrue(l.first().texte.contains("OR4ISS"))
            assertEquals("Bonjour la classe, ici OR4ISS", l.first().traduction)
        }
        // Without a language to translate into: no translation.
        val l2 = SousTitresPc.ecrit(SourcePcm.de(pcm), rate, t0, Faux(), SousTitresPc.Reglages("", ""))
        assertTrue(l2.all { it.traduction.isEmpty() })
    }

    /** A fake engine: one piece of three phrases (pauses between), translated as a whole; its lines translated each on its own. */
    private class FauxPhrases(val parLigne: Boolean) : MoteurPhonie {
        val lots = ArrayList<List<String>>()
        override fun demarre() = Message.Pret("faux", "cpu", "x", 0.0, "")
        override fun transcrit(id: Long, pcm: FloatArray, langue: String, traduire: Boolean) = transcrit(id, pcm, langue, traduire, "")
        override fun transcrit(id: Long, pcm: FloatArray, langue: String, traduire: Boolean, cible: String): Message {
            val e = (0 until pcm.size / 320).map { i -> (i * 320 until i * 320 + 320).sumOf { (pcm[it] * pcm[it]).toDouble() } }
            val seuil = e.max() * 0.2
            val d = e.indexOfFirst { it > seuil } * 0.02; val f = (e.indexOfLast { it > seuil } + 1) * 0.02
            fun mots(t0: Double, t1: Double, txt: String): List<Mot> { val m = txt.split(" "); val p = (t1 - t0) / m.size
                return m.mapIndexed { k, x -> Mot(t0 + k * p, t0 + (k + 1) * p - 0.02, " $x") } }
            val ws = mots(d, d + 0.8, "Hello class") + mots(d + 1.6, d + 2.4, "this is OR4ISS") + mots(d + 3.2, f, "thank you all very much")
            // The whole piece's translation: other word counts, other order — shared by words it would slip from one line to the next.
            return Message.Reponse(id, "en", 0.9, 0.1, listOf(Morceau(d, f, " Hello class this is OR4ISS thank you all very much", -0.2, 0.01, 1.0,
                "Bonjour la classe ici OR4ISS merci beaucoup a tous", ws)), "", cible)
        }
        override fun traduit(id: Long, textes: List<String>, de: String, cible: String): List<String>? {
            if (!parLigne) return null
            lots += textes; return textes.map { "<$de>$cible:" + it.uppercase() }
        }
        override fun arrete() {}
    }

    @Test fun `chaque ligne porte la traduction de son propre texte`() {
        val pcm = voixA(24_000, 2.0, 6.0, 9.0)
        val moteur = FauxPhrases(true)
        val l = SousTitresPc.ecrit(SourcePcm.de(pcm), 24_000, 0L, moteur, SousTitresPc.Reglages("", "fr"))
        assertEquals(listOf("Hello class", "this is OR4ISS", "thank you all very much"), l.map { it.texte })
        // Each line its own text's translation, nothing of the line before or after; one exchange for the piece's lines.
        for (x in l) assertEquals("<en>fr:" + x.texte.uppercase(), x.traduction)
        assertEquals(1, moteur.lots.size); assertEquals(3, moteur.lots[0].size)
        // An engine that cannot (an older helper): the piece's translation shared by words, as before.
        val l2 = SousTitresPc.ecrit(SourcePcm.de(pcm), 24_000, 0L, FauxPhrases(false), SousTitresPc.Reglages("", "fr"))
        assertEquals("Bonjour la classe ici OR4ISS merci beaucoup a tous", l2.joinToString(" ") { it.traduction })
        // Not translated: none asked.
        val l3 = SousTitresPc.ecrit(SourcePcm.de(pcm), 24_000, 0L, FauxPhrases(true), SousTitresPc.Reglages("", ""))
        assertTrue(l3.all { it.traduction.isEmpty() })
    }

    @Test fun `le protocole de traduction des lignes`() {
        val o = java.io.DataInputStream(java.io.ByteArrayInputStream(fr.f4ioz.satcombo.phonie.ProtocolePhonie.trameTraduction(-3, listOf("a b", "c"), "pl", "fr")))
        val (h, pcm) = fr.f4ioz.satcombo.phonie.ProtocolePhonie.litTrame(o)!!
        assertEquals("traduis", h.getString("tache")); assertEquals("pl", h.getString("de")); assertEquals(2, h.getJSONArray("textes").length()); assertEquals(0, pcm.size)
        val m = fr.f4ioz.satcombo.phonie.ProtocolePhonie.lit("""{"id":-3,"traductions":["x","y"],"langue_cible":"fr"}""")
        assertEquals(Message.Traductions(-3, listOf("x", "y"), "fr"), m)
    }

    @Test fun deuxZonesSeparees() {
        val b = BufferedImage(1280, 720, BufferedImage.TYPE_INT_RGB)
        val g = RenduPc.g2(b)
        val orig = SousTitresPc.Zone(true, 0.5f, 0.2f, 0.6f, "", 0.05f, true, false, 0xFFFFFF, 0f, false, 0f, "center", false)
        val trad = SousTitresPc.Zone(true, 0.5f, 0.8f, 0.6f, "russo", 0.05f, false, false, 0xFFD166, 0f, false, 0f, "center", false)
        SousTitresPc.dessine(g, listOf(r(0, 5000, "Bonjour la classe, nous sommes en direct de la station spatiale", "Hello class, we are live from the space station")), SousTitresPc.Style(orig, trad), 2000, 1280, 720)
        g.dispose()
        fun compte(y0: Int, y1: Int, c: Int): Int { var n = 0; for (y in y0 until y1) for (x in 0 until 1280) if ((b.getRGB(x, y) and 0xFFFFFF) == c) n++; return n }
        // The words heard in white up, the translation in its yellow down, neither on the other's place.
        assertTrue(compte(60, 300, 0xFFFFFF) > 300); assertEquals(0, compte(60, 300, 0xFFD166))
        assertTrue(compte(500, 720, 0xFFD166) > 300); assertEquals(0, compte(500, 720, 0xFFFFFF))
        // Cut in lines at the zone's width (60 %), never beyond it.
        val g2 = BufferedImage(1280, 720, BufferedImage.TYPE_INT_RGB).createGraphics()
        val bo = SousTitresPc.boite(g2, "Bonjour la classe, nous sommes en direct de la station spatiale internationale", orig, 1280, 720)!!
        assertTrue(bo.lignes.size >= 2); assertTrue(bo.lignes.all { bo.fm.stringWidth(it) <= bo.l })
        // A zone off draws nothing; the fade starts near invisible.
        assertTrue(SousTitresPc.opacite(orig.let { SousTitresPc.Zone(true, 0f, 0f, 1f, "", 0.05f, false, false, 0, 0f, false, 0f, "left", true) }, 0, 0, 1000) < 0.1f)
    }

    @Test fun leStyleVientDuJson() {
        val s = SousTitresPc.style("""{"orig":{"on":false,"couleur":"#ff0000","police":"bungee","taille":9,"x":2},"trad":{"police":"inconnue","align":"left"}}""")
        assertTrue(!s.orig.actif); assertEquals(0xFF0000, s.orig.couleur); assertEquals("bungee", s.orig.police)
        assertEquals(0.12f, s.orig.taille, 0f); assertEquals(1f, s.orig.x, 0f)
        assertEquals("", s.trad.police); assertEquals("left", s.trad.align)
        assertTrue(SousTitresPc.style("pas du json") === SousTitresPc.DEFAUT)
        assertTrue(SousTitresPc.modeles().keys.containsAll(listOf("classique", "discret", "promo")))
    }

    @Test fun lesLignesSuiventLaVoixEtLaConfiance() {
        // Three phrases separated by pauses of a second: a line each, on their own words; the doubtful words make a dimmed line.
        fun m(t: Double, mot: String, p: Double = 0.95) = Mot(t, t + 0.4, " $mot", p)
        val mots = listOf(m(1.0, "Hello"), m(1.5, "class"), m(3.0, "this"), m(3.5, "is"), m(6.0, "OR4ISS", 0.2), m(6.5, "calling", 0.3))
        val x = SousTitresPc.decoupeMots(mots, { it }, "", 1.0, 6.9)
        assertEquals(3, x.size)
        assertEquals(listOf(1000L, 3000L, 6000L), x.map { it.deMs }); assertEquals("Hello class", x[0].texte)
        assertTrue(x[0].confiance > 0.9f && x[2].confiance < 0.5f)
    }

    @Test fun laQuantiteDeTexteAssouplitLeFiltre() {
        val faible = Morceau(0.0, 2.0, " mot faible a peine audible", -1.7, 0.7, 1.0)
        assertTrue(fr.f4ioz.satcombo.phonie.FiltrePhonie.garde(listOf(faible), 0.5).isEmpty())
        assertTrue(fr.f4ioz.satcombo.phonie.FiltrePhonie.garde(listOf(faible), 1.0).isNotEmpty())
        // Strict: what is only so-so goes.
        val moyen = Morceau(0.0, 2.0, " une phrase correcte", -1.0, 0.1, 1.0)
        assertTrue(fr.f4ioz.satcombo.phonie.FiltrePhonie.garde(listOf(moyen), 0.5).isNotEmpty())
        assertTrue(fr.f4ioz.satcombo.phonie.FiltrePhonie.garde(listOf(moyen), 0.0).isEmpty())
        // The invented phrases never come back, whatever the setting.
        assertTrue(fr.f4ioz.satcombo.phonie.FiltrePhonie.garde(listOf(Morceau(0.0, 2.0, " Merci d'avoir regardé", -0.2, 0.01, 1.0)), 1.0).isEmpty())
    }

    @Test fun `un mot seul avant une longue pause part avec la phrase qui suit`() {
        // Whisper puts « Hi, » on the noise 9 s before the voice (the ISS of 16/11): it is said with « Izzy. We have internet… ».
        fun m(t: Double, mot: String, d: Double = 0.3) = Mot(t, t + d, " $mot")
        val mots = listOf(m(1.0, "Hi,", 0.5), m(10.6, "Izzy."), m(11.0, "We"), m(11.3, "have"), m(11.6, "internet"))
        val x = SousTitresPc.decoupeMots(mots, { it }, "", 1.0, 12.0)
        assertEquals(1, x.size); assertEquals("Hi, Izzy. We have internet", x[0].texte)
        assertTrue("debut ${x[0].deMs}", x[0].deMs in 10_000L..10_400L)
        // A real phrase before the pause stays where it is.
        val y = SousTitresPc.decoupeMots(listOf(m(1.0, "Hello"), m(1.4, "class,"), m(1.8, "this"), m(2.2, "is"), m(2.6, "us")) + mots.drop(1), { it }, "", 1.0, 12.0)
        assertEquals(1000L, y[0].deMs); assertEquals(2, y.size)
    }

    @Test fun `une ligne dure six secondes au plus et chaque ligne part de son premier mot`() {
        // Speech without a pause, short words: cut every DUREE_MAX_S at least (the anchors), each line on its own first word.
        val mots = (0 until 60).map { i -> Mot(i * 0.35, i * 0.35 + 0.3, " m$i") }
        val x = SousTitresPc.decoupeMots(mots, { it }, "", 0.0, 21.0)
        assertTrue(x.size >= 3)
        for (k in 0 until x.size - 1) assertTrue("ligne $k : ${x[k].aMs - x[k].deMs} ms", x[k].aMs - x[k].deMs <= 6_100L)
        for (k in 1 until x.size) assertEquals(x[k].texte.substringBefore(' ').removePrefix("m").toInt() * 350L, x[k].deMs)
    }

    @Test fun `des temps de mots absurdes sont repartis entre les ancres`() {
        // Words 3 and 4 thrown back to 0 s by the engine: shared between word 2's end (1.4 s) and word 5's start (3.0 s), in order.
        fun u(t: String, de: Double, a: Double) = SousTitresPc.Unite(t, de, a, 0.9)
        val l = listOf(u("un", 1.0, 1.2), u("deux", 1.2, 1.4), u("trois", 0.0, 0.1), u("quatre", 0.0, 9.0), u("cinq", 3.0, 3.3))
        val r = SousTitresPc.repare(l, 1.0, 3.5)
        assertEquals(1.4, r[2].de, 1e-9); assertEquals(3.0, r[3].a, 1e-9)
        assertTrue(r[2].a <= r[3].de + 1e-9 && r[3].de > 1.4)
        // Right ones untouched.
        val bons = l.take(2); assertTrue(SousTitresPc.repare(bons, 1.0, 3.5) === bons)
        assertEquals(1.0, r[0].de, 0.0); assertEquals(3.0, r[4].de, 0.0)
    }

    @Test fun `l ancre met le debut d une ligne sur la reprise de la voix`() {
        // Voice 1.0-2.0 s, a gap, voice again 2.6-4.0 s: a line said to start at 2.3 (in the gap) starts on the voice at 2.6.
        val pcm = FloatArray(5 * 16_000) { i -> val s = i / 16000.0; if (s in 1.0..2.0 || s in 2.6..4.0) (0.3 * Math.sin(2 * Math.PI * 400 * s)).toFloat() else (0.002 * (((i * 7919) % 41) - 20) / 20.0).toFloat() }
        val env = SousTitresPc.Enveloppe(pcm)
        assertEquals(2.6, env.ancre(2.3, 3.3), 0.07)
        // On the voice already: back to the burst's start, a little at most.
        assertTrue(env.ancre(2.7, 3.7) in 2.58..2.7)
        // Nothing within reach: unchanged.
        assertEquals(4.3, env.ancre(4.3, 4.8), 0.0)
    }

    @Test fun `le texte deja passe s affiche attenue au-dessus`() {
        val l = listOf(r(0, 2000, "Première phrase dite"), r(2200, 4000, "Deuxième phrase dite"), r(4200, 7000, "La phrase en cours"))
        assertEquals(listOf("Première phrase dite", "Deuxième phrase dite"), SousTitresPc.passees(l, 2, 3).map { it.texte })
        assertEquals(listOf("Deuxième phrase dite"), SousTitresPc.passees(l, 2, 1).map { it.texte })
        // Too old (more than 15 s before): not shown.
        assertTrue(SousTitresPc.passees(listOf(r(0, 1000, "vieux"), r(20_000, 21_000, "neuf")), 1, 2).isEmpty())
        val orig = SousTitresPc.Zone(true, 0.5f, 0.9f, 0.8f, "", 0.05f, true, false, 0xFFFFFF, 0f, false, 0f, "center", false)
        val trad = SousTitresPc.Zone(false, 0.5f, 1f, 0.8f, "", 0.05f, false, false, 0xFFD166, 0f, false, 0f, "center", false)
        val bo = SousTitresPc.boite(RenduPc.g2(BufferedImage(1280, 720, BufferedImage.TYPE_INT_RGB)), "La phrase en cours", orig, 1280, 720)!!
        fun blancs(st: SousTitresPc.Style, t: Long = 5000): Pair<Int, Int> {
            val b = BufferedImage(1280, 720, BufferedImage.TYPE_INT_RGB); val g = RenduPc.g2(b)
            SousTitresPc.dessine(g, l, st, t, 1280, 720); g.dispose()
            var haut = 0; var bas = 0
            for (y in 0 until 720) for (x in 0 until 1280) if ((b.getRGB(x, y) and 0xFF) > 60) { if (y < bo.y) haut++ else bas++ }
            return haut to bas
        }
        val (h0, b0) = blancs(SousTitresPc.Style(orig, trad, 0)); val (h2, b2) = blancs(SousTitresPc.Style(orig, trad, 2))
        assertEquals(0, h0); assertTrue(b0 > 200)
        // Above the current line: the two lines said before, dimmed; the current line unchanged.
        assertTrue("au-dessus $h2", h2 > 150); assertEquals(b0, b2)
        // Same size and wrapping as the current line: the boxes of the column are all as high as one line of the zone.
        val g = RenduPc.g2(BufferedImage(1280, 720, BufferedImage.TYPE_INT_RGB))
        val (co, _) = SousTitresPc.colonnes(g, l, SousTitresPc.Style(orig, trad, 2), 5000, 1280, 720)!!
        assertEquals(3, co!!.alpha.count { it.value > 0f }); assertEquals(1, co.boites.values.map { it.h }.distinct().size)
        assertEquals(1f, co.alpha[2]!!, 1e-6f); assertEquals(SousTitresPc.PASSEES_OPACITE, co.alpha[1]!!, 1e-6f)
        // Never over the other zone's place: the translation just above the words heard leaves no room for them.
        val tradDessus = SousTitresPc.Zone(true, 0.5f, 0.78f, 0.8f, "", 0.05f, false, false, 0xFFD166, 0f, false, 0f, "center", false)
        val lt = l.map { r(it.deMs, it.aMs, it.texte, "x") }
        val (co2, _) = SousTitresPc.colonnes(g, lt, SousTitresPc.Style(orig, tradDessus, 2), 5000, 1280, 720)!!
        assertEquals(1, co2!!.alpha.count { it.value > 0f })
        // The page's setting: « passe » in the zones' JSON, 2 by default, 0 to 3.
        assertEquals(2, SousTitresPc.style("""{"orig":{}}""").passees); assertEquals(0, SousTitresPc.style("""{"passe":0}""").passees)
        assertEquals(3, SousTitresPc.style("""{"passe":9}""").passees)
    }

    @Test fun `la colonne monte sans saut quand une ligne arrive`() {
        // Lines of one, two and one lines on screen, each coming while the one before is shown, one of them before the last rise ended.
        val l = listOf(r(1000, 3000, "Bonjour la classe", "Hello class"),
            r(3500, 3900, "Ici la station spatiale internationale, nous vous entendons tres bien, a vous", "Here the international space station, we hear you very well, over"),
            r(4000, 7000, "Merci", "Thank you"), r(7600, 9000, "Fin", "End"))
        val g = RenduPc.g2(BufferedImage(1280, 720, BufferedImage.TYPE_INT_RGB))
        var avant: Pair<SousTitresPc.Colonne?, SousTitresPc.Colonne?>? = null
        var t = 3000L
        while (t <= 9000L) {
            val c = SousTitresPc.colonnes(g, l, SousTitresPc.DEFAUT, t, 1280, 720)!!
            val p = avant
            if (p != null) for ((a, b) in listOf(p.first!! to c.first!!, p.second!! to c.second!!)) {
                // Every 10 ms: no line moves more than a few pixels nor changes its opacity at once; the wrapping of each never changes.
                for (k in b.y.keys) {
                    val ya = a.y[k] ?: continue
                    assertTrue("t=$t ligne $k : ${ya} -> ${b.y[k]}", Math.abs(b.y[k]!! - ya) < 4f)
                    assertTrue("t=$t ligne $k : alpha ${a.alpha[k]} -> ${b.alpha[k]}", Math.abs(b.alpha[k]!! - (a.alpha[k] ?: 0f)) < 0.08f)
                    assertEquals(a.boites[k]!!.lignes, b.boites[k]!!.lignes)
                }
                assertTrue(Math.abs(b.bas - a.bas) < 4f); assertTrue(Math.abs(b.haut - a.haut) < 4f)
            }
            avant = c; t += 10
        }
    }

    @Test fun `les reglages d un passage selon le satellite et la langue`() {
        val base = SousTitresPc.Reglages("", "", "prompt", "mots")
        // Low orbit: cleaned, improved, French or English found among the two.
        val iss = SousTitresPc.reglagesPassage(base, 25544, true, "auto", 0.5)
        assertEquals("", iss.langue); assertTrue(iss.stt.nettoyer); assertTrue(iss.stt.ameliore); assertEquals(listOf("fr", "en"), iss.stt.langues)
        // The case unticked: the sound as it is.
        assertTrue(!SousTitresPc.reglagesPassage(base, 25544, false, "", 0.5).stt.nettoyer)
        // A language imposed: no list.
        val en = SousTitresPc.reglagesPassage(base, 25544, true, "en", 0.5)
        assertEquals("en", en.langue); assertTrue(en.stt.langues.isEmpty())
        // All languages: none imposed, none restricted.
        val tout = SousTitresPc.reglagesPassage(base, 25544, true, "tout", 0.5)
        assertEquals("", tout.langue); assertTrue(tout.stt.langues.isEmpty())
        // QO-100: unchanged (the engine's own settings), unless a language is imposed.
        val qo = SousTitresPc.reglagesPassage(base, SousTitresPc.QO100, true, "auto", 0.5)
        assertEquals(OptionsStt(), qo.stt); assertEquals("", qo.langue)
        assertEquals("de", SousTitresPc.reglagesPassage(base, SousTitresPc.QO100, true, "de", 0.5).langue)
        // The quantity of text and the base's words go through.
        assertEquals(0.5, iss.sensibilite, 1e-9); assertEquals("prompt", iss.prompt)
    }

    @Test fun `les lignes glissent vers le haut quand une nouvelle commence`() {
        assertEquals(0f, SousTitresPc.glisse(0), 1e-6f); assertEquals(1f, SousTitresPc.glisse(SousTitresPc.GLISSE_MS), 1e-6f)
        assertEquals(0.5f, SousTitresPc.glisse(SousTitresPc.GLISSE_MS / 2), 1e-3f); assertTrue(SousTitresPc.glisse(100) in 0.01f..0.5f)
        val l = listOf(r(1000, 3000, "Bonjour la classe", "Hello class"), r(3500, 5000, "Bien recu", "Well received"))
        fun image(t: Long): java.awt.image.BufferedImage {
            val im = java.awt.image.BufferedImage(640, 360, java.awt.image.BufferedImage.TYPE_INT_ARGB)
            val g = im.createGraphics(); g.setRenderingHint(java.awt.RenderingHints.KEY_TEXT_ANTIALIASING, java.awt.RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
            SousTitresPc.dessine(g, l, SousTitresPc.DEFAUT, t, 640, 360); g.dispose(); return im
        }
        fun egales(a: java.awt.image.BufferedImage, b: java.awt.image.BufferedImage) = (0 until 360).all { y -> (0 until 640).all { x -> a.getRGB(x, y) == b.getRGB(x, y) } }
        assertTrue(!egales(image(3600), image(3900)))     // moving during the glide
        assertTrue(egales(image(4300), image(4600)))      // still after it
    }
}

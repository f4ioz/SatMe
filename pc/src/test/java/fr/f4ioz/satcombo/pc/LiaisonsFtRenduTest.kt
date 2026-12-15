package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.domain.JournalFt
import fr.f4ioz.satcombo.domain.JournalPassage
import fr.f4ioz.satcombo.domain.LiaisonsFt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.image.BufferedImage

/** The links between the FT4/FT8 stations through the satellite on the journal's map and globe, the legend, and the summary card. */
class LiaisonsFtRenduTest {
    private val t0 = 1_792_510_800_000L

    private val res = LiaisonsFt.Resultat(
        liens = listOf(LiaisonsFt.Lien(t0 + 240_000L, t0 + 254_000L, "EA3ABC", "F5XYZ", 41.4, 2.2, 43.6, 1.4)),
        contacts = listOf(LiaisonsFt.Contact("EA3ABC", "F5XYZ", t0 + 240_000L, t0 + 300_000L, 5, listOf("appel", "locator", "rapport", "RR73"), true, "JN11", "JN03", "FT4", 260, false),
            LiaisonsFt.Contact("F4IOZ", "PD7JVW", t0 + 320_000L, t0 + 380_000L, 6, listOf("locator", "RR73"), true, "JN18", "JO31", "FT4", 480, true)),
        cqs = listOf(LiaisonsFt.Cq("F5XYZ", "JN03", 3, t0 + 100_000L, t0 + 200_000L, listOf("EA3ABC"), false)))

    private fun scene(r: LiaisonsFt.Resultat?, lia: Boolean, globe: Boolean = false, tab: Boolean = false): RenduPc.Scene {
        val sol = (0..40).map { k -> val f = k / 40.0; JournalPassage.Sol(t0 + k * 15_000L, 62.0 - 30 * f, -14.0 + 34 * f, 420.0) }
        val e = JournalPassage.Entree(25544, "ISS", t0, t0 + 600_000L, "JN18DU",
            points = (0..10).map { JournalPassage.Point(t0 + it * 60_000L, (300.0 + it * 15) % 360, if (it <= 5) 5.0 + it * 12 else 65.0 - (it - 5) * 12) })
        return RenduPc.Scene(e, emptyList(), emptyList(), "F4IOZ", sol = sol, qth = 48.85 to 2.35, paysage = true,
            surCarte = !globe, surGlobe = globe, styleGlobe = "cartoon", ouverture = false, recap = false, liaisons = r, affLiens = lia, tableauFt = tab,
            ft = listOf(JournalFt.Decode(t0 + 235_000L, "FT4", -5, 0.5, 1500, "CQ F5XYZ JN03", "F5XYZ", null, "JN03")))
    }

    private fun different(a: BufferedImage, b: BufferedImage): Int {
        var n = 0
        for (y in 0 until a.height) for (x in 0 until a.width) if (a.getRGB(x, y) != b.getRGB(x, y)) n++
        return n
    }

    private fun image(sc: RenduPc.Scene, t: Long): BufferedImage = RenduPc.image(960, 540, sc.also { it.prepare(960, RenduPc.hautVue(960, 540, it)) }, t)

    private fun compte(b: BufferedImage, c: java.awt.Color, tol: Int = 40): Int {
        var n = 0
        for (y in 0 until b.height) for (x in 0 until b.width) {
            val p = b.getRGB(x, y); val dr = Math.abs(((p shr 16) and 255) - c.red); val dg = Math.abs(((p shr 8) and 255) - c.green); val db = Math.abs((p and 255) - c.blue)
            if (dr < tol && dg < tol && db < tol) n++
        }
        return n
    }

    @Test fun `la carte trace la montee et la descente de deux couleurs, avec leur legende, puis les efface`() {
        val sans = image(scene(res, false), t0 + 245_000L)
        val avec = image(scene(res, true), t0 + 245_000L)
        assertTrue("links drawn: " + different(sans, avec), different(sans, avec) > 400)
        // The two colours are there (the legend at least, the lines over the map).
        assertTrue("uplink colour " + compte(avec, RenduPc.COUL_MONTEE), compte(avec, RenduPc.COUL_MONTEE) > compte(sans, RenduPc.COUL_MONTEE) + 30)
        assertTrue("downlink colour " + compte(avec, RenduPc.COUL_DESCENTE), compte(avec, RenduPc.COUL_DESCENTE) > compte(sans, RenduPc.COUL_DESCENTE) + 30)
        // After the link's time (and the CQ's ring), only the legend stays: fewer pixels differ than while the lines show.
        val tard = different(image(scene(res, false), t0 + 400_000L), image(scene(res, true), t0 + 400_000L))
        assertTrue("later: $tard against " + different(sans, avec), tard + 200 < different(sans, avec))
    }

    @Test fun `le globe trace les liens`() {
        val sans = image(scene(res, false, globe = true), t0 + 245_000L)
        val avec = image(scene(res, true, globe = true), t0 + 245_000L)
        assertTrue("links on the globe: " + different(sans, avec), different(sans, avec) > 150)
    }

    @Test fun `la carte de fin resume les contacts et les CQ`() {
        val sc = scene(res, false, tab = true)
        val cartes = RenduPc.finVideo(960, 540, sc, 3, 3, recap = false)
        assertEquals(1, cartes.size)
        val img = cartes[0].first()
        assertEquals(960, img.width)
        // Not blank: text lights pixels over the dark gradient; my own contact is picked out in red.
        assertTrue(compte(img, java.awt.Color(255, 107, 107), 30) > 15)
        assertTrue(compte(img, java.awt.Color(226, 233, 243), 30) > 100)
        // Nothing to say: no card.
        assertEquals(0, RenduPc.finVideo(960, 540, scene(LiaisonsFt.Resultat(emptyList(), emptyList(), emptyList()), false, tab = true), 3, 3, recap = false).size)
    }

    /** The editor's video (a pass or a session) ends with the table card: it was only added to the older single-video path. */
    @Test fun `la carte du tableau termine aussi la video de l'editeur`() {
        val v = SessionRenduPc.Vitesses(hors = 2000.0, passage = 20.0)
        val avec = SessionRenduPc.Session(listOf(scene(res, false, tab = true)), "passages", v, ouverture = false, recap = false)
        val sans = SessionRenduPc.Session(listOf(scene(res, false, tab = false)), "passages", v, ouverture = false, recap = false)
        val vide = SessionRenduPc.Session(listOf(scene(LiaisonsFt.Resultat(emptyList(), emptyList(), emptyList()), false, tab = true)), "passages", v, ouverture = false, recap = false)
        assertEquals(1, SessionRenduPc.fin(avec, 960, 540).size)
        assertEquals(0, SessionRenduPc.fin(sans, 960, 540).size)
        assertEquals(0, SessionRenduPc.fin(vide, 960, 540).size)
    }

    private fun grand(n: Int, nbCq: Int): LiaisonsFt.Resultat = LiaisonsFt.Resultat(emptyList(),
        (0 until n).map { k -> LiaisonsFt.Contact("EA$k" + "AB", "F$k" + "XYZ", t0 + k * 20_000L, t0 + k * 20_000L + 60_000L, 5, listOf("locator", "rapport", "RR73"), k % 3 != 0, "JN11", "JN03", "FT4", 300 + k, k == 2, "↔",
            LiaisonsFt.ORIGINE_PASSAGE, if (k % 2 == 0) LiaisonsFt.ORIGINE_JOUR else LiaisonsFt.ORIGINE_PASSAGE) },
        (0 until nbCq).map { k -> LiaisonsFt.Cq("CQ$k" + "AAA", "JO31", 3, t0 + k * 30_000L, t0 + k * 30_000L + 60_000L, if (k % 2 == 0) listOf("EA0AB") else emptyList(), false, LiaisonsFt.ORIGINE_CARNET) })

    @Test fun `tous les contacts et CQ passent, sur autant de cartes qu'il faut`() {
        val peu = scene(res, false, tab = true)
        assertEquals(1, ContactsFtPc.nbPages(960, 540, peu)); assertEquals(1, ContactsFtPc.pages(960, 540, peu).size)
        val beaucoup = scene(grand(90, 25), false, tab = true)
        val n = ContactsFtPc.nbPages(960, 540, beaucoup)
        assertTrue("pages $n", n >= 3)
        val l = ContactsFtPc.pages(960, 540, beaucoup)
        assertEquals(n, l.size); assertTrue(l.all { it.width == 960 && it.height == 540 })
        // The pages differ from each other (each its own rows).
        assertTrue(different(l[0], l[1]) > 500); assertTrue(different(l[1], l[2]) > 500)
        // The video's end card: one entry per page, every one as long as the closing card.
        val v = SessionRenduPc.Vitesses(hors = 2000.0, passage = 20.0)
        val s = SessionRenduPc.Session(listOf(beaucoup), "passages", v, ouverture = false, recap = false)
        val fin = SessionRenduPc.fin(s, 960, 540)
        assertEquals(n, fin.size); assertTrue(fin.map { it.second }.distinct().size == 1)
        assertEquals(n, RenduPc.finVideo(960, 540, beaucoup, 3, 3, recap = false).size)
    }

    @Test fun `une seule grande image garde la largeur et s'allonge, le fond clair est clair`() {
        val sc = scene(grand(60, 10), false, tab = true)
        val une = ContactsFtPc.uneImage(1280, sc)
        assertEquals(1280, une.width); assertTrue(une.height > 540 * 2)
        val sombre = ContactsFtPc.pages(960, 540, sc, ContactsFtPc.SOMBRE)[0].getRGB(5, 5) and 0xFF
        val clair = ContactsFtPc.pages(960, 540, sc, ContactsFtPc.CLAIR)[0].getRGB(5, 5) and 0xFF
        assertTrue("sombre $sombre clair $clair", sombre < 60 && clair > 200)
    }

    @Test fun `l'export donne un PNG s'il tient en une page, un ZIP de PNG numerotes sinon`() {
        val dossier = java.nio.file.Files.createTempDirectory("tab").toFile()
        try {
            val f1 = ContactsFtPc.exporte(listOf(scene(res, false, tab = true)), false, false, dossier)!!
            assertTrue(f1.name, f1.name.endsWith(".png") && f1.name.contains("tableau-ft")); assertTrue(javax.imageio.ImageIO.read(f1) != null)
            val f2 = ContactsFtPc.exporte(listOf(scene(grand(90, 25), false, tab = true)), false, true, dossier)!!
            assertTrue(f2.name.endsWith(".zip"))
            val noms = java.util.zip.ZipFile(f2).use { z -> z.entries().asSequence().map { it.name }.toList() }
            assertTrue(noms.toString(), noms.size >= 3 && noms.first().endsWith("-01.png") && noms.all { it.startsWith("tableau-ft-ISS-") })
            val f3 = ContactsFtPc.exporte(listOf(scene(grand(90, 25), false, tab = true)), true, false, dossier)!!
            assertTrue(f3.name.endsWith(".png"))
            assertEquals(null, ContactsFtPc.exporte(listOf(scene(LiaisonsFt.Resultat(emptyList(), emptyList(), emptyList()), false, tab = true)), false, false, dossier))
        } finally { dossier.deleteRecursively() }
    }
}

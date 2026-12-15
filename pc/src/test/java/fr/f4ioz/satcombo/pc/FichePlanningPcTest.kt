/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.data.Observer
import fr.f4ioz.satcombo.data.TleEntry
import fr.f4ioz.satcombo.data.Transmitter
import fr.f4ioz.satcombo.domain.FichePlanning
import fr.f4ioz.satcombo.domain.PassPredictor
import fr.f4ioz.satcombo.domain.PlanningDemo
import org.apache.pdfbox.Loader
import org.apache.pdfbox.text.PDFTextStripper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.time.ZoneId
import javax.imageio.ImageIO

/** The planning sheet as a PDF and as pictures: valid, the pages expected, the key content in it. */
class FichePlanningPcTest {

    private val iss = TleEntry("ISS (ZARYA)",
        "1 25544U 98067A   24001.50000000  .00016717  00000-0  30777-3 0  9990",
        "2 25544  51.6416 247.4627 0006703 130.5360 325.0288 15.49512407430303")
    private val fo29 = TleEntry("FO-29",
        "1 24278U 96046B   24001.50000000  .00000010  00000-0  00000-0 0  9990",
        "2 24278  98.5000 200.0000 0350000  30.0000 330.0000 13.53000000 24000")
    private val paris = Observer(48.80, 2.48, 50.0, "JN18FS")
    private val t0 = 1704110400000L
    private val jour = 86_400_000L
    private val fm = Transmitter("FM voice", "FM", 145_990_000L, null, 145_800_000L, null, false, true, "Transceiver")

    private fun fiche(jours: Int): FichePlanning.Donnees {
        val p = PassPredictor()
        val l = PlanningDemo.calcule(p, paris, listOf(iss, fo29), t0, t0 + jours * jour, 10.0, mapOf(25544 to listOf(fm)))
        return FichePlanning.construit(p, paris, listOf(iss, fo29), l, t0, t0 + jours * jour, 10.0, ZoneId.of("Europe/Paris"), t0, "F4IOZ", "JN18FS")
    }

    @Test fun le_pdf_est_valide_avec_le_nombre_de_pages_attendu_et_le_contenu_cle() {
        val f = fiche(2)
        val pdf = FichePlanningPc.pdf(f)
        assertTrue(String(pdf, 0, 5, Charsets.ISO_8859_1) == "%PDF-")
        Loader.loadPDF(pdf).use { doc ->
            // One page of summary for a couple of days, then the cards three to a page.
            val resume = 1
            assertEquals(resume + (f.details.size + 2) / 3, doc.numberOfPages)
            assertTrue(f.details.size >= 4)
            val a4 = doc.getPage(0).mediaBox
            assertEquals(595.3f, a4.width, 0.5f); assertEquals(841.9f, a4.height, 0.5f)
            val t = PDFTextStripper().getText(doc)
            for (mot in listOf("SatMe-PC", "Planning de passages satellites", "F4IOZ", "JN18FS", "Éléments orbitaux (TLE)", "Résumé chronologique",
                "AOS", "TCA", "LOS", "Doppler", "145.8000", "ISS (ZARYA)", "FO-29", "UTC", "page 1/${doc.numberOfPages}", "À régler")) assertTrue("manque : $mot", t.contains(mot))
            assertTrue(doc.documentInformation.title.contains("Planning"))
            for (p in doc.pages) for (n in p.resources.fontNames) assertTrue(p.resources.getFont(n).isEmbedded)
            // The logo on the first page.
            assertTrue(doc.getPage(0).resources.xObjectNames.any { doc.getPage(0).resources.isImageXObject(it) })
        }
        System.getenv("SATME_FICHE_PDF_TEST")?.takeIf { it.isNotBlank() }?.let { File(it).writeBytes(pdf) }
    }

    @Test fun la_fiche_des_skeds_est_celle_du_planning_avec_le_correspondant() {
        val p = PassPredictor()
        val lui = fr.f4ioz.satcombo.domain.PlanningSked.correspondant("IN80", "F1ABC")!!
        val l = fr.f4ioz.satcombo.domain.PlanningSked.fenetres(p, listOf(iss, fo29), paris, lui.obs, 0.0, 0.0, t0).take(4)
        val f = fr.f4ioz.satcombo.domain.PlanningSked.fiche(p, paris, lui, l, mapOf(25544 to listOf(fm)), ZoneId.of("Europe/Paris"), t0, "F4IOZ", "JN18FS", note = "FM 145.990")
        val pdf = FichePlanningPc.pdf(f)
        Loader.loadPDF(pdf).use { doc ->
            val t = PDFTextStripper().getText(doc).replace('\n', ' ')
            for (mot in listOf("Skeds satellites avec F1ABC (IN80)", "Fiche de skeds", "Correspondant : F1ABC (IN80)", "km", "Note : FM 145.990", "Résumé chronologique", "lui ", "À régler"))
                assertTrue("manque : $mot", t.contains(mot))
            assertTrue(doc.documentInformation.title.contains("Skeds"))
            assertEquals(1 + (f.details.size + 2) / 3, doc.numberOfPages)
        }
        assertEquals(FichePlanningPc.png(f).size, Loader.loadPDF(pdf).use { it.numberOfPages })
    }

    @Test fun l_entete_du_pdf_dit_le_lieu_choisi_et_avertit() {
        val vac = fr.f4ioz.satcombo.domain.LieuxPlanning.depuisLocator("IN88", "Vacances")!!
        val p = PassPredictor()
        val l = PlanningDemo.calcule(p, vac.observer, listOf(iss), t0, t0 + 2 * jour, 10.0)
        val f = FichePlanning.construit(p, vac.observer, listOf(iss), l, t0, t0 + 2 * jour, 10.0, ZoneId.of("Europe/Paris"), t0, "F4IOZ", vac.locator,
            lieuNom = vac.nom, lieuAutre = true)
        Loader.loadPDF(FichePlanningPc.pdf(f)).use { doc ->
            val t = PDFTextStripper().getText(doc).replace('\n', ' ')
            assertTrue(t, t.contains("Lieu : Vacances (IN88)") && t.contains("hors station habituelle") && t.contains("Lieu différent"))
        }
    }

    @Test fun l_entete_du_pdf_dit_le_fuseau_utilise() {
        val p = PassPredictor()
        val l = PlanningDemo.calcule(p, paris, listOf(iss), t0, t0 + jour, 10.0)
        val f = FichePlanning.construit(p, paris, listOf(iss), l, t0, t0 + jour, 10.0, ZoneId.of("Indian/Reunion"), t0, "F4IOZ", "JN18FS")
        Loader.loadPDF(FichePlanningPc.pdf(f)).use { doc ->
            val t = PDFTextStripper().getText(doc).replace('\n', ' ')
            assertTrue(t, t.contains("heure locale Indian/Reunion (UTC+4)") && t.contains("UTC :"))
        }
    }

    @Test fun un_tle_vieux_est_signale_dans_le_pdf() {
        val f = fiche(25)
        Loader.loadPDF(FichePlanningPc.pdf(f)).use { doc ->
            val t = PDFTextStripper().getText(doc)
            assertTrue(t.contains("ATTENTION") && t.contains("TROP VIEUX") && t.contains("Rafraîchis"))
            // The summary alone takes more than a page; the cards are cut at the most numerous detailed.
            assertTrue(f.details.size <= FichePlanning.DETAIL_MAX)
            assertEquals(f.details.size, FichePlanning.DETAIL_MAX.coerceAtMost(f.creneaux.size))
        }
    }

    @Test fun les_pages_png_sont_aussi_nombreuses_que_celles_du_pdf() {
        val f = fiche(1)
        val png = FichePlanningPc.png(f, 1f)
        Loader.loadPDF(FichePlanningPc.pdf(f)).use { assertEquals(it.numberOfPages, png.size) }
        val im = ImageIO.read(ByteArrayInputStream(png[0]))
        assertEquals(595, im.width); assertEquals(842, im.height)
        // Not a blank page.
        assertTrue((0 until im.width step 7).any { x -> (0 until im.height step 7).any { y -> (im.getRGB(x, y) and 0xFFFFFF) != 0xFFFFFF } })
    }

    @Test fun l_image_unique_empile_toutes_les_pages() {
        val png = FichePlanningPc.png(fiche(1), 1f)
        val im = ImageIO.read(ByteArrayInputStream(FichePlanningPc.pngUnique(png)))
        assertEquals(595, im.width)
        assertEquals(842 * png.size, im.height)
    }

    /** Opt-in: the sample sheet from the station's own data on disk (SATME_FICHE_EXEMPLE=/path/out.pdf). */
    @Test fun fiche_d_exemple_depuis_les_donnees_de_la_station() {
        val sortie = System.getenv("SATME_FICHE_EXEMPLE")?.takeIf { it.isNotBlank() } ?: return
        val home = File(System.getProperty("user.home"), ".satme")
        val cat = Catalogue(File(home, "cache"), enLigne = false)
        val favoris = listOf(25544, 27607, 43803, 24278, 44909, 57172, 68446, 7530)
        val sats = cat.satellites().filter { it.catalogNumber in favoris }
        val em = cat.emetteursConnus()
        val de = java.time.ZonedDateTime.of(2026, 11, 14, 8, 0, 0, 0, ZoneId.of("Europe/Paris")).toInstant().toEpochMilli()
        val a = java.time.ZonedDateTime.of(2026, 11, 14, 18, 0, 0, 0, ZoneId.of("Europe/Paris")).toInstant().toEpochMilli()
        val (lat, lon) = fr.f4ioz.satcombo.location.Maidenhead.centre("JN18FS")!!
        val obs = Observer(lat, lon, 100.0, "JN18FS")
        val p = PassPredictor()
        val l = PlanningDemo.calcule(p, obs, sats, de, a, 10.0, em)
        val f = FichePlanning.construit(p, obs, sats, l, de, a, 10.0, ZoneId.of("Europe/Paris"), System.currentTimeMillis(), "F4IOZ", "JN18FS")
        File(sortie).writeBytes(FichePlanningPc.pdf(f))
        File(sortie.removeSuffix(".pdf") + ".txt").writeText(FichePlanning.texteX(f) + "\n\n" + FichePlanning.texteWhatsApp(f))
        FichePlanningPc.png(f, 1.5f).forEachIndexed { k, b -> File(sortie.removeSuffix(".pdf") + "-${k + 1}.png").writeBytes(b) }
    }
}

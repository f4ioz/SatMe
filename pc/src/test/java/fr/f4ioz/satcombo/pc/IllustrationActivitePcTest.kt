/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.plateforme.StockageMemoire
import fr.f4ioz.satcombo.sstv.Planche
import fr.f4ioz.satcombo.sstv.SstvMeta
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

/** The AI illustration: the prompt, the guard of the passes, the engine absent; with FAKE scripts only (nothing real ever runs here). */
class IllustrationActivitePcTest {
    private fun racine(): File = File.createTempFile("satme-illu", "").let { it.delete(); it.also { d -> d.mkdirs() } }

    private fun installe(d: File, corps: String): File {
        File(d, "venv/bin").mkdirs(); File(d, "venv/bin/python").writeText("")
        File(d, "modeles").mkdirs(); File(d, "modeles/poids.bin").writeText("x")
        return File(d, "genere.sh").also { it.writeText("#!/bin/bash\n$corps\n"); it.setExecutable(true) }
    }

    private fun attend(m: IllustrationActivitePc, ms: Long = 8000) { val fin = System.currentTimeMillis() + ms; while (m.travail?.etat == "cours" && System.currentTimeMillis() < fin) Thread.sleep(20) }

    private val A = IllustrationActivitePc.Companion

    @Test fun lePromptDependDuSatelliteDuModeEtDuNombre() {
        val iss = A.prompt(IllustrationActivitePc.Activite("ISS", "PD120", 12, 22, 11))
        assertTrue(iss, "International Space Station" in iss && "scan lines" in iss && "very busy" in iss && "night" in iss && "amber" in iss)
        val rs = A.prompt(IllustrationActivitePc.Activite("RS-44", "CW", 1, 10, 7))
        assertTrue(rs, "ribbons" in rs && "Morse" in rs && "few glowing" in rs && "golden" in rs)
        val meteo = A.prompt(IllustrationActivitePc.Activite("NOAA 19", "APT", 0))
        assertTrue(meteo, "weather satellite" in meteo && "quiet" in meteo)
        // Always without text, people, logos or brands.
        for (p in listOf(iss, rs, meteo, A.prompt(IllustrationActivitePc.Activite(), "ecusson"))) assertTrue(p, "no text" in p && "no people" in p && "no logos" in p && "no brands" in p)
        assertTrue("emblem" in A.prompt(IllustrationActivitePc.Activite("SO-50", "FM", 5), "ecusson"))
        assertEquals(IllustrationActivitePc.Type.ISS, A.type("ISS (ZARYA)"))
    }

    @Test fun lesFamillesLesTypesEtLesTailles() {
        assertEquals("SSTV", A.famille("Robot36")); assertEquals("SSTV", A.famille("PD 120")); assertEquals("FT", A.famille("FT4"))
        assertEquals("FM", A.famille("FM voix")); assertEquals("CW", A.famille("CW")); assertEquals("APRS", A.famille("APRS 1200")); assertEquals("", A.famille("?"))
        assertEquals(0, A.intensite(0)); assertEquals(1, A.intensite(3)); assertEquals(2, A.intensite(10)); assertEquals(3, A.intensite(11))
        assertEquals(1344 to 944, A.taille("fond", 1.414f)); assertEquals(768 to 768, A.taille("ecusson", 1.414f))
        val (w, h) = A.taille("fond", 0.7f); assertTrue(h == 1344 && w % 16 == 0 && w < h)
    }

    @Test fun lePromptSaisiEstNettoye() {
        assertEquals("A help x", A.nettoie("--help x"))
        assertFalse(A.nettoie("--seed 3").startsWith("-"))
        assertEquals(700, A.nettoie("a".repeat(2000)).length)
        assertTrue(A.nettoie("   ").contains("no text"))
    }

    @Test fun sansLeModeleRienNeChange() {
        val d = racine()
        try {
            val m = IllustrationActivitePc(File(d, "bib"), { File(d, "nexiste/genere.sh") })
            assertFalse(m.disponible()); assertEquals("absent", m.genere("x", 512, 512, "fond")); assertNull(m.travail)
            // The script without its weights: not installed either.
            val s = installe(d, "exit 0"); File(d, "modeles/poids.bin").delete()
            assertFalse(IllustrationActivitePc(File(d, "bib"), { s }).disponible())
            File(d, "modeles/poids.bin").writeText("x")
            val ok = IllustrationActivitePc(File(d, "bib"), { s }); assertTrue(ok.disponible())
            ok.autorise = false; assertFalse(ok.disponible())
        } finally { d.deleteRecursively() }
    }

    @Test fun refusPendantUnPassageSansLancerLeScript() {
        val d = racine()
        try {
            val s = installe(d, "touch \"$d/lance\"")
            val m = IllustrationActivitePc(File(d, "bib"), { s }, { "Refus : passage de ISS dans 4 min (ou en cours)." })
            assertEquals("Refus : passage de ISS dans 4 min (ou en cours).", m.genere("x", 512, 512, "fond"))
            Thread.sleep(200); assertFalse(File(d, "lance").exists()); assertNull(m.travail)
        } finally { d.deleteRecursively() }
    }

    @Test fun refusDuScriptEtSucces() {
        val d = racine()
        try {
            val refus = installe(d, "echo 'Refus : un passage est en cours.' >&2; exit 1")
            val m = IllustrationActivitePc(File(d, "bib"), { refus })
            assertNull(m.genere("x", 512, 512, "fond")); attend(m)
            assertEquals("echec", m.travail!!.etat); assertEquals("Refus : un passage est en cours.", m.travail!!.message)
            // The fake writes a picture at its fourth argument, given the prompt, the size and the seed; says the seed as the real one.
            val ok = installe(d, "[[ \"\$1\" == *galaxy* ]] && [ \"\$2\" = 640 ] && [ \"\$3\" = 448 ] && [ \"\$6\" = 42 ] && head -c 5000 /dev/zero > \"\$4\" && echo '{\"seed\": 42}'")
            val n = IllustrationActivitePc(File(d, "bib2"), { ok })
            assertNull(n.genere("a galaxy", 640, 448, "fond", 42)); attend(n)
            assertEquals(n.travail!!.message, "fini", n.travail!!.etat); assertEquals(42L, n.travail!!.graine)
            val id = n.travail!!.id
            assertTrue(n.image(id)!!.isFile); assertNull(n.image("../x"))
            assertEquals("a galaxy", n.json(id)!!.getString("prompt")); assertTrue(n.json(id)!!.getBoolean("ia"))
            // One at a time.
            val lent = installe(d, "sleep 3; head -c 5000 /dev/zero > \"\$4\"")
            val l = IllustrationActivitePc(File(d, "bib3"), { lent })
            assertNull(l.genere("x", 512, 512, "fond")); assertEquals("deja", l.genere("y", 512, 512, "fond"))
            l.annule(); attend(l); assertEquals("annule", l.travail!!.etat)
        } finally { d.deleteRecursively() }
    }

    // ---- the sheet: the route and the mention

    @Test fun laPlancheDitIllustrationIaSeulementSiLeReglageEstActif() {
        val m = Planche.genereGrille("g", "Démo").copy(decor = "decor_ia_x1.jpg")
        assertTrue(Planche.illustrationIa(m)); assertFalse(Planche.illustrationIa(m.copy(decor = "decor_x1.jpg")))
        assertTrue(Planche.illustrationIa(Planche.genereGrille("g", "d").copy(ecussons = listOf(Planche.Ecusson("ecusson_ia_a.png", Planche.Zone(0.4f, 0.4f, 0.2f, 0.2f))))))
        val decor = BufferedImage(400, 300, BufferedImage.TYPE_INT_RGB).apply { createGraphics().apply { color = Color(10, 20, 60); fillRect(0, 0, 400, 300) } }
        val v = PlancheRenduPc.Valeurs("F4IOZ", "Olivier", "JN18DU", "2026-10-23", "ISS · SSTV")
        fun rend(modele: Planche.Modele, ia: Boolean) = PlancheRenduPc.dessine(modele, null, 1000, emptyMap(), v, logo = null, decor = decor, mentionIa = ia)
        fun egal(a: BufferedImage, b: BufferedImage) = (0 until a.height).all { y -> (0 until a.width).all { x -> a.getRGB(x, y) == b.getRGB(x, y) } }
        assertFalse(egal(rend(m, true), rend(m, false)))
        // Not an AI picture: the same whatever the setting.
        val autre = m.copy(decor = "decor_x1.jpg"); assertTrue(egal(rend(autre, true), rend(autre, false)))
        File("build/planches-illustration-ia").apply { mkdirs() }.let { ImageIO.write(rend(m, true), "png", File(it, "planche-avec-mention.png")) }
    }

    @Test fun laRouteDitQueLeModeleEstAbsentEtRefuseDeGenerer() {
        val dossier = File(System.getProperty("java.io.tmpdir"), "satme-illu-" + System.nanoTime()).apply { mkdirs() }
        val portee = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val st = StationPc(StockageMemoire(), Catalogue(File(dossier, "cache"), enLigne = false), PortsSeriePc(), portee)
            val sstv = File(dossier, "sstv").apply { mkdirs() }
            val nom = SstvMeta.fileName("ISS", 1_791_792_000_000L, "PD120", true)
            ImageIO.write(BufferedImage(320, 256, BufferedImage.TYPE_INT_RGB), "png", File(sstv, nom))
            File(sstv, SstvMeta.sidecarName(nom)).writeText(SstvMeta.encode(SstvMeta.SstvShot(nom, "ISS", 1_791_792_000_000L, mode = "PD120", source = "live")))
            val pl = PlancheWebPc(st, SonStation(SonPc(), st, File(dossier, "enregistrements"), sstv), dossier)
            fun lit(r: String, p: Map<String, String>, mt: String = "GET") = pl.sert(r, mt, { p[it].orEmpty() }) { null }
            val id = JSONObject(String(lit("/nouveau", mapOf("type" to "grille")).corps)).getString("id")
            lit("/remplit", mapOf("id" to id))
            val e = JSONObject(String(lit("/illustration/etat", mapOf("id" to id)).corps))
            assertFalse(e.getBoolean("dispo")); assertTrue(e.getString("prompt").contains("International Space Station")); assertTrue(!e.has("travail"))
            val g = JSONObject(String(lit("/illustration/genere", mapOf("id" to id), "POST").corps))
            assertFalse(g.getBoolean("ok")); assertEquals("absent", g.getString("raison"))
            assertEquals("404 Not Found", lit("/illustration/image", mapOf("job" to "../x")).statut)
        } finally { portee.cancel(); dossier.deleteRecursively() }
    }
}

/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.pc.EcranAttente.Phase
import fr.f4ioz.satcombo.plateforme.StockageMemoire
import org.junit.Assert.*
import org.junit.Test
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.File
import java.util.Random
import javax.imageio.ImageIO

class AttenteBoitierTest {
    private val dossier = File(System.getProperty("user.home"), "Documents/essai-boitier-n3")
    private val txFr: (String) -> String = { k -> fr.f4ioz.satcombo.i18n.FR[k] ?: k }
    private val txEn: (String) -> String = { k -> fr.f4ioz.satcombo.i18n.EN[k] ?: k }

    private fun distincts(i: BufferedImage): Int { val s = HashSet<Int>(); for (y in 0 until i.height step 2) for (x in 0 until i.width step 2) s += i.getRGB(x, y); return s.size }
    private fun pixelsClairs(i: BufferedImage, de: Int, a: Int, seuil: Int = 170): Int {
        var n = 0; for (y in 0 until i.height) for (x in de until a) { val c = Color(i.getRGB(x, y)); if (c.red + c.green + c.blue > seuil * 2) n++ }; return n
    }
    private fun egal(a: BufferedImage, b: BufferedImage): Boolean { for (y in 0 until a.height) for (x in 0 until a.width) if (a.getRGB(x, y) != b.getRGB(x, y)) return false; return true }

    /** The six keys as the box shows them: tiles with a gap, as the real keys are apart. */
    private fun cles(tuiles: List<BufferedImage>, k: Int = 2): BufferedImage {
        val t = 64 * k; val ecart = 10
        val o = BufferedImage(3 * t + 4 * ecart, 2 * t + 3 * ecart, BufferedImage.TYPE_INT_RGB)
        val g = o.createGraphics(); g.color = Color(0x222222); g.fillRect(0, 0, o.width, o.height)
        tuiles.forEachIndexed { i, im -> g.drawImage(im, ecart + (i % 3) * (t + ecart), ecart + (i / 3) * (t + ecart), t, t, null) }
        g.dispose(); return o
    }
    private fun enregistre(i: BufferedImage, nom: String) { dossier.mkdirs(); ImageIO.write(i, "png", File(dossier, nom)) }

    @Test fun lesLettresSATMEEtLePetitSatellite() {
        val st = AttenteBoitier.lettres()
        assertEquals(192, st.width); assertEquals(128, st.height)
        val t = List(6) { AttenteBoitier.tuile(st, it) }
        t.forEach { assertEquals(64, it.width); assertTrue("une tuile vivante", distincts(it) > 20) }
        // Each of the five letter keys has a bright letter on its dark tile; the three on top differ from one another.
        for (i in 0 until 6) assertTrue("tuile $i lisible", pixelsClairs(t[i], 8, 56) > 120)
        assertFalse(egal(t[0], t[1])); assertFalse(egal(t[1], t[2])); assertFalse(egal(t[3], t[4])); assertFalse(egal(t[4], t[5]))
        // Dark ground, bright brand-coloured letters.
        val fond = Color(t[0].getRGB(4, 4)); assertTrue(fond.red + fond.green + fond.blue < 250)
        // The dim version is darker.
        val att = AttenteBoitier.lettres(true); assertTrue(pixelsClairs(AttenteBoitier.tuile(att, 0), 0, 64) < pixelsClairs(t[0], 0, 64))
        enregistre(cles(t, 3), "attente-lettres.png")
    }

    @Test fun lesScenesSeDessinentEtBougent() {
        assertTrue(AttenteBoitier.SCENES.size >= 5)
        assertTrue("durées d'environ 8 à 15 s", AttenteBoitier.SCENES.all { it.duree in 8.0..15.0 })
        val colonnes = 5; val k = 1.0
        val planche = BufferedImage((colonnes * 192 * k).toInt() + 10 * (colonnes + 1), (AttenteBoitier.SCENES.size * 128 * k).toInt() + 10 * (AttenteBoitier.SCENES.size + 1), BufferedImage.TYPE_INT_RGB)
        val gp = planche.createGraphics(); gp.color = Color(0x303030); gp.fillRect(0, 0, planche.width, planche.height)
        AttenteBoitier.SCENES.forEachIndexed { r, sc ->
            val images = (0 until colonnes).map { c -> AttenteBoitier.scene(sc, sc.duree * (c + .5) / colonnes, txFr) }
            images.forEach { assertTrue("${sc.nom} dessine", distincts(it) > 30) }
            val uniques = images.indices.count { a -> (0 until a).none { b -> egal(images[a], images[b]) } }
            assertTrue("${sc.nom} : au moins 4 images différentes sur $colonnes", uniques >= 4)
            images.forEachIndexed { c, im -> gp.drawImage(im, 10 + c * (192 + 10), 10 + r * (128 + 10), 192, 128, null) }
            // The same scene on its own, bigger, and cut in keys.
            enregistre(BufferedImage(4 * 250 + 20, 128 + 20 + 148 + 20, BufferedImage.TYPE_INT_RGB).also { o ->
                val g = o.createGraphics(); g.color = Color(0x303030); g.fillRect(0, 0, o.width, o.height)
                (0 until 4).forEach { c -> val im = AttenteBoitier.scene(sc, sc.duree * (c + .5) / 4, txFr); g.drawImage(im, 10 + c * 250, 10, null); g.drawImage(cles(List(6) { AttenteBoitier.tuile(im, it) }, 1), 10 + c * 250, 128 + 20, null) }
                g.dispose() }, "attente-${sc.nom}.png")
        }
        gp.dispose(); enregistre(planche, "attente-planche.png")
        // The English version draws too (other words, same scenes).
        AttenteBoitier.SCENES.forEach { assertTrue(distincts(AttenteBoitier.scene(it, it.duree / 2, txEn)) > 30) }
    }

    @Test fun lesTextesExistentEnFrancaisEtEnAnglais() {
        val cles = listOf("antenne1", "antenne2", "antenne3", "vroum", "ouf", "ros", "parfait", "retard", "salut", "he", "chut", "hein").map { "bn3_at_$it" }
        for (c in cles) { assertTrue("FR $c", fr.f4ioz.satcombo.i18n.FR.containsKey(c)); assertTrue("EN $c", fr.f4ioz.satcombo.i18n.EN.containsKey(c)) }
        assertEquals(5, txFr("bn3_at_retard").split('|').size); assertEquals(5, txEn("bn3_at_retard").split('|').size)
        // Short enough for a 64 px key: a bubble holds one or two words.
        for (c in cles.filter { it != "bn3_at_ros" }) for (l in listOf(txFr, txEn)) l(c).split('|').forEach { assertTrue("$c : $it", it.length <= 16) }
        assertNotEquals(txFr("bn3_at_vroum"), txEn("bn3_at_vroum"))
        // The three mascots are all in the scenes.
        enregistre(BufferedImage(3 * 70 * 2, 70 * 2, BufferedImage.TYPE_INT_RGB).also { o ->
            val g = o.createGraphics(); g.color = Color(0x1B2A48); g.fillRect(0, 0, o.width, o.height)
            MascottesBoitier.Qui.values().forEachIndexed { i, q -> MascottesBoitier.dessine(g, q, MascottesBoitier.Humeur.CONTENT, 70.0 + i * 140, 72.0, 2.0) }; g.dispose() }, "attente-mascottes.png")
    }

    // ------------------------------------------------------------------ the life of the screen
    private class Reg(override var actif: Boolean = true, override var anime: Boolean = true, override var frequence: String = "normal", override var luminosite: Int = 25,
                      override var attenueApresMin: Int = 30, override var eteintApresMin: Int = 60) : ReglagesAttente
    private class Montre(var ms: Long = 1_000_000L) : () -> Long { override fun invoke() = ms }

    private fun ecran(reg: Reg, m: Montre, graine: Long = 7) = EcranAttente(reg, txFr, Random(graine), m)

    @Test fun auReposUneImageFixeEtRien() {
        val m = Montre(); val e = ecran(Reg(), m)
        val c = e.cadre()!!
        assertEquals(Phase.REPOS, c.phase); assertEquals(6, c.tuiles.size); assertEquals(25, c.luminosite)
        // Nothing more is sent while the picture does not change: the box is not kept busy.
        repeat(50) { m.ms += 100; if (e.phase() == Phase.REPOS) assertNull(e.cadre()) }
    }

    @Test fun uneScenePuisLeRepos_plafondDeDebit() {
        val m = Montre(); val e = ecran(Reg(), m); e.cadre()
        var enScene = 0; var cadres = 0; var debutScene = -1L; var finScene = -1L
        val vues = HashSet<String>()
        // 8 minutes in 20 ms steps.
        while (m.ms < 1_000_000L + 8 * 60_000) {
            m.ms += 20
            val c = e.cadre()
            if (c != null) {
                if (c.phase == Phase.SCENE) { cadres++; vues += c.scene!!; if (debutScene < 0) debutScene = m.ms; finScene = m.ms } else if (cadres > 0 && c.phase == Phase.REPOS) { }
            }
            if (e.phase() == Phase.SCENE) enScene++
        }
        assertTrue("des scènes ont joué", cadres > 0 && vues.size >= 2)
        // At most 5 pictures a second while a scene plays (a little over for the borders).
        val secondes = enScene * 20 / 1000.0
        assertTrue("$cadres images en $secondes s", cadres <= secondes * EcranAttente.FPS + vues.size * 2)
        // And a scene is a small part of the time: rests of 30 to 90 s between them.
        assertTrue("les scènes ne sont pas continues", secondes < 8 * 60 * 0.5)
    }

    @Test fun lesScenesNeSeRepetentPasDeSuite() {
        val m = Montre(); val e = ecran(Reg(frequence = "souvent", attenueApresMin = 0, eteintApresMin = 0), m); e.cadre()
        val ordre = ArrayList<String>(); var dernier: String? = null
        while (m.ms < 1_000_000L + 40 * 60_000) { m.ms += 100; val c = e.cadre(); if (c != null && c.phase == Phase.SCENE && c.scene != dernier) { ordre += c.scene!!; dernier = c.scene } }
        assertTrue(ordre.size > 20)
        assertTrue((1 until ordre.size).all { ordre[it] != ordre[it - 1] })
        assertTrue("toutes les scènes passent", ordre.toSet().size == AttenteBoitier.SCENES.size)
    }

    @Test fun laFrequenceDesScenettes() {
        fun premiereScene(f: String, graine: Long): Long {
            val m = Montre(); val e = ecran(Reg(frequence = f, attenueApresMin = 0, eteintApresMin = 0), m, graine); e.cadre(); val t0 = m.ms
            while (e.phase() != Phase.SCENE && m.ms < t0 + 20 * 60_000) { m.ms += 500; e.cadre() }
            return (m.ms - t0) / 1000
        }
        for (g in 1L..5L) { assertTrue(premiereScene("souvent", g) <= 30); assertTrue(premiereScene("rare", g) >= 60) }
    }

    @Test fun sansAnimationSeulementSATME() {
        val m = Montre(); val e = ecran(Reg(anime = false, attenueApresMin = 0, eteintApresMin = 0), m); e.cadre()
        while (m.ms < 1_000_000L + 20 * 60_000) { m.ms += 1000; assertNotEquals(Phase.SCENE, e.phase()); e.cadre() }
    }

    @Test fun puisAtteniePuisEteintEtUnAppuiReveille() {
        val m = Montre(); val reg = Reg(attenueApresMin = 30, eteintApresMin = 60); val e = ecran(reg, m); e.cadre()
        m.ms += 31 * 60_000; var c = e.cadre()!!
        assertEquals(Phase.ATTENUE, c.phase); assertEquals(EcranAttente.LUM_ATTENUE, c.luminosite); assertTrue(c.tuiles.all { it != null })
        m.ms += 30 * 60_000; c = e.cadre()!!
        assertEquals(Phase.ETEINT, c.phase); assertTrue(c.tuiles.all { it == null })
        // A key pressed: back to the waiting screen at its own brightness, the timers begin again.
        e.reveil(); c = e.cadre()!!
        assertEquals(Phase.REPOS, c.phase); assertEquals(25, c.luminosite); assertTrue(c.tuiles.all { it != null })
        // Never: 0 keeps it on.
        reg.attenueApresMin = 0; reg.eteintApresMin = 0; m.ms += 5 * 3600_000L; assertNotEquals(Phase.ETEINT, e.phase()); assertNotEquals(Phase.ATTENUE, e.phase())
    }

    @Test fun desactiveLesEcransRestentEteints() {
        val m = Montre(); val e = ecran(Reg(actif = false), m)
        val c = e.cadre()!!; assertEquals(Phase.DESACTIVE, c.phase); assertTrue(c.tuiles.all { it == null })
    }

    // ------------------------------------------------------------------ with the box
    private fun attend(ms: Long = 4000, c: () -> Boolean): Boolean { val fin = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < fin) { if (c()) return true; Thread.sleep(10) }; return c() }

    @Test fun sansFocusAttenteAvecFocusLeProfilEtRetour() {
        val monde = MondeFaux(); val b = BoitierSimule()
        val g = GestionnaireBoitierPc(StockageMemoire(), monde, OuvreurBoitier { b }, sondeMs = 20, rafraichitMs = 20)
        g.actif = true; g.demarre()
        assertTrue(attend { g.etat == "ouvert" })
        // No focus: SAT ME on six screens, dimmed to the waiting brightness; the keys do nothing.
        assertTrue(attend { b.images.size == 6 && b.lum == 25 })
        val avant = b.images[0]!!
        b.envoie(BoitierTouches.Evenement.Touche(1, true)); b.envoie(BoitierTouches.Evenement.Rotation(1, 2)); Thread.sleep(150)
        assertNull(monde.courant); assertEquals(0L, monde.decalage)
        // A page takes the focus: the application's profile at once, the normal light.
        val t0 = System.currentTimeMillis(); g.declareFocus("satme", true)
        assertTrue(attend(1000) { b.lum == 60 && b.images[0] !== avant && !egal(b.images[0]!!, avant) })
        assertTrue("retour immédiat", System.currentTimeMillis() - t0 < 1000)
        b.envoie(BoitierTouches.Evenement.Rotation(1, 2)); assertTrue(attend { monde.decalage == 20L })
        // The focus is lost: the waiting screen again.
        g.declareFocus("satme", false)
        assertTrue(attend { b.lum == 25 && egal(b.images[0]!!, avant) })
        // The user's own programmed key keeps priority while an application has the focus (the profile is drawn, not SAT ME).
        g.enregistreProfil(g.profilDe("satme").let { p -> p.copy(pages = listOf(p.pages[0].copy(touches = p.pages[0].touches.toMutableList().also { it[0] = ToucheDef(libelle = "MOI", fond = "#ff0000") }))) })
        g.declareFocus("satme", true)
        assertTrue(attend { b.images[0]?.getRGB(8, 8)?.and(0xFFFFFF) == 0xFF0000 })
        g.arrete()
    }

    @Test fun lEcranDAttenteSeReglesEtSeCoupe() {
        val b = BoitierSimule()
        val g = GestionnaireBoitierPc(StockageMemoire(), MondeFaux(), OuvreurBoitier { b }, sondeMs = 20, rafraichitMs = 20)
        val j = g.regle(mapOf("att_freq" to "souvent", "att_lum" to "40", "att_dim" to "5", "att_off" to "10", "att_anim" to "0"))
        assertEquals("souvent", j.getString("att_freq")); assertEquals(40, j.getInt("att_lum")); assertEquals(5, j.getInt("att_dim")); assertEquals(10, j.getInt("att_off")); assertFalse(j.getBoolean("att_anim"))
        assertTrue(j.getBoolean("att"))     // on by default
        g.regle(mapOf("att_freq" to "n'importe quoi")); assertEquals("normal", g.attenteFrequence)
        g.regle(mapOf("att" to "0", "att_lum" to "40"))
        g.actif = true; g.demarre()
        assertTrue(attend { g.etat == "ouvert" })
        Thread.sleep(200); assertTrue("désactivé : écrans éteints", b.images.isEmpty())
        g.regle(mapOf("att" to "1")); assertTrue(attend { b.images.size == 6 && b.lum == 40 })
        g.arrete()
    }

    @Test fun apresUnDebranchementLEcranDAttenteRevient() {
        val boites = ArrayList<BoitierSimule>(); val present = java.util.concurrent.atomic.AtomicBoolean(true)
        val g = GestionnaireBoitierPc(StockageMemoire(), MondeFaux(), OuvreurBoitier { if (!present.get()) throw BoitierAbsent(); BoitierSimule().also { boites += it } }, sondeMs = 20, rafraichitMs = 20)
        g.actif = true; g.demarre()
        assertTrue(attend { boites.size == 1 && boites[0].images.size == 6 })
        boites[0].debranche(); present.set(false); Thread.sleep(150); present.set(true)
        assertTrue(attend { boites.size == 2 && boites[1].images.size == 6 && boites[1].lum == 25 })
        g.arrete()
    }
}

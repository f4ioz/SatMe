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
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO

class ProgrammationRoutesTest {
    @get:Rule val tmp = TemporaryFolder()
    private val stockage = StockageMemoire()
    private val monde = MondeFaux()
    private lateinit var g: GestionnaireBoitierPc
    private lateinit var prog: ProgrammationBoitier

    private fun monte(ouvreur: OuvreurBoitier? = null, tellus: MondeTellus? = null) {
        g = GestionnaireBoitierPc(stockage, monde, ouvreur, sondeMs = 20, rafraichitMs = 20, tellusMonde = tellus)
        prog = ProgrammationBoitier(g, IconesUtilisateur(tmp.newFolder()))
    }
    private fun appel(m: String, ch: String, q: Map<String, String> = emptyMap(), corps: ByteArray? = null, local: Boolean = true) = prog.sert(m, ch, q, { corps }, local)
    private fun jsonDe(r: RepBoitier?) = JSONObject(String(r!!.corps, Charsets.UTF_8))
    private fun png(w: Int, h: Int) = ByteArrayOutputStream().also { ImageIO.write(BufferedImage(w, h, BufferedImage.TYPE_INT_RGB), "png", it) }.toByteArray()
    private fun attend(ms: Long = 3000, c: () -> Boolean): Boolean { val fin = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < fin) { if (c()) return true; Thread.sleep(10) }; return c() }

    @Test fun toutEstRefuseDepuisUneAutreMachine() {
        monte()
        for ((m, ch) in listOf("GET" to "catalogue", "GET" to "profil", "POST" to "profil", "POST" to "profil/import", "POST" to "profil/defaut", "GET" to "profil/export",
            "GET" to "apercu.png", "POST" to "essai", "GET" to "icones", "GET" to "icone", "POST" to "icone", "POST" to "icone/supprime")) {
            val r = appel(m, ch, corps = png(32, 32), local = false)!!
            assertEquals("$m $ch", "403 Forbidden", r.statut)
        }
        // And the other routes are not mine (the focus, the order…).
        assertNull(appel("POST", "focus"))
    }

    @Test fun catalogueSansRienDEmetteur() {
        monte()
        val c = jsonDe(appel("GET", "catalogue"))
        val ids = (0 until c.getJSONObject("actions").getJSONArray("satme").length()).map { c.getJSONObject("actions").getJSONArray("satme").getJSONObject(it).getString("id") }
        assertTrue(ids.containsAll(listOf("sat_suiv", "suivre", "rx+10", "macro", "page+")))
        assertTrue(ids.none { it.startsWith("t_") })
        val tous = c.getJSONObject("actions").keySet().flatMap { k -> (0 until c.getJSONObject("actions").getJSONArray(k).length()).map { c.getJSONObject("actions").getJSONArray(k).getJSONObject(it) } }
        assertTrue(tous.all { it.getString("aide").isNotBlank() && it.getString("nom").isNotBlank() && !it.getString("aide").startsWith("bn3_") && !it.getString("nom").startsWith("bn3_") })
        assertTrue(tous.none { a -> listOf("ptt", "tx", "arm").any { a.getString("id").contains(it) } })
        assertEquals(19, c.getJSONArray("icones").length()); assertTrue(c.getJSONArray("jetons").toList().contains("compte"))
        assertTrue(c.getJSONObject("textes").has("bn3_ed_titre"))
    }

    @Test fun profilEnregistreExporteImporteRetabli() {
        monte()
        val p = jsonDe(appel("GET", "profil", mapOf("ctx" to "satme-facile"))).getJSONObject("profil")
        p.getJSONArray("pages").getJSONObject(0).getJSONArray("touches").getJSONObject(1).put("libelle", "Mon ISS").put("icone", "builtin:iss")
        assertTrue(jsonDe(appel("POST", "profil", mapOf("ctx" to "satme-facile"), p.toString().toByteArray())).getBoolean("ok"))
        // Kept by the program: a new manager on the same storage finds it.
        val g2 = GestionnaireBoitierPc(stockage, monde, null)
        assertEquals("Mon ISS", g2.profilDe("satme-facile").pages[0].touches[1].libelle)
        assertEquals("", g2.profilDe("satme").pages[0].touches[1].libelle)
        // Export, then import elsewhere.
        val exp = appel("GET", "profil/export", mapOf("ctx" to "satme-facile"))!!
        assertTrue(exp.entetes.contains("attachment"))
        val r = jsonDe(appel("POST", "profil/import", mapOf("ctx" to "satme-facile"), exp.corps))
        assertTrue(r.getBoolean("ok"))
        // An import with an unknown field or an action outside the list is refused and changes nothing.
        val mauvais = JSONObject(String(exp.corps)).put("exec", "x")
        val r2 = jsonDe(appel("POST", "profil/import", mapOf("ctx" to "satme-facile"), mauvais.toString().toByteArray()))
        assertFalse(r2.getBoolean("ok")); assertTrue(r2.getString("erreur").contains("champ inconnu"))
        val hors = JSONObject(String(exp.corps)); hors.getJSONArray("pages").getJSONObject(0).getJSONArray("touches").getJSONObject(0).getJSONObject("court").put("id", "ptt")
        assertFalse(jsonDe(appel("POST", "profil", mapOf("ctx" to "satme-facile"), hors.toString().toByteArray())).getBoolean("ok"))
        assertEquals("Mon ISS", g.profilDe("satme-facile").pages[0].touches[1].libelle)
        // Back to the default.
        assertTrue(jsonDe(appel("POST", "profil/defaut", mapOf("ctx" to "satme-facile"))).getBoolean("ok"))
        assertEquals("", g.profilDe("satme-facile").pages[0].touches[1].libelle)
        assertEquals("", GestionnaireBoitierPc(stockage, monde, null).profilDe("satme-facile").pages[0].touches[1].libelle)
    }

    @Test fun apercuEtEssai() {
        monte()
        val def = JSONObject().put("court", JSONObject().put("id", "rien")).put("long", JSONObject().put("id", "rien")).put("libelle", "Test").put("fond", "#204060")
        val r = appel("GET", "apercu.png", mapOf("def" to def.toString()))!!
        assertEquals("image/png", r.type)
        val im = ImageIO.read(ByteArrayInputStream(r.corps))
        assertEquals(192, im.width)
        assertEquals(0x204060, im.getRGB(20, 20) and 0xFFFFFF)
        assertEquals("400 Bad Request", appel("GET", "apercu.png", mapOf("def" to def.put("hack", 1).toString()))!!.statut)
        // No box open: the trial says so.
        val e = jsonDe(appel("POST", "essai", mapOf("i" to "2"), def.toString().toByteArray()))
        assertFalse(e.getBoolean("ok"))
    }

    @Test fun importDIconesParLaRoute() {
        monte()
        val ok = jsonDe(appel("POST", "icone", mapOf("ajuste" to "cover"), png(100, 80)))
        assertTrue(ok.getBoolean("ok"))
        val id = ok.getString("id")
        assertEquals(1, jsonDe(appel("GET", "icones")).getJSONArray("icones").length())
        assertEquals("image/png", appel("GET", "icone", mapOf("id" to id))!!.type)
        assertFalse(jsonDe(appel("POST", "icone", corps = "pas une image".toByteArray())).getBoolean("ok"))
        assertEquals("404 Not Found", appel("GET", "icone", mapOf("id" to "../../etc/passwd"))!!.statut)
        assertTrue(jsonDe(appel("POST", "icone/supprime", mapOf("id" to id))).getBoolean("ok"))
        // A profile using it still renders (the picture is just missing).
        val d = ToucheDef(icone = id)
        monte(); assertNotNull(g.imageDe(d, "satme"))
    }

    // ------------------------------------------------------------------ the manager runs what was programmed
    private fun lance(profil: (ProfilDef) -> ProfilDef): BoitierSimule {
        monte(OuvreurBoitier { b })
        g.enregistreProfil(profil(ProfilDef.defaut("satme")))
        g.actif = true; g.declareFocus("satme", true); g.demarre()
        assertTrue(attend { g.etat == "ouvert" })
        return b
    }
    private val b = BoitierSimule()
    private fun avecTouche(p: ProfilDef, i: Int, t: ToucheDef, page: Int = 0): ProfilDef {
        val pg = p.pages[page]; val l = pg.touches.toMutableList(); l[i] = t
        return p.copy(pages = p.pages.toMutableList().also { it[page] = pg.copy(touches = l) })
    }
    private fun ligne(t: ToucheDef = ToucheDef()) = t

    @Test fun pagesDeTouches() {
        val b = lance { p ->
            val p2 = PageDef("deux", List(9) { ToucheDef() }.toMutableList().also { it[0] = ToucheDef(court = ActBoitier("sat_prec")) })
            avecTouche(p, 8, ToucheDef(court = ActBoitier("page+"))).copy(pages = avecTouche(p, 8, ToucheDef(court = ActBoitier("page+"))).pages + p2)
        }
        monde.courant = 2
        b.envoie(BoitierTouches.Evenement.Touche(8, true))
        assertTrue(attend { g.page("satme") == 1 })
        assertTrue(attend { b.images.size < 6 })   // page 2 has one key with a picture and five dark
        b.envoie(BoitierTouches.Evenement.Touche(0, true))
        assertTrue(attend { g.json().getString("dernier").startsWith("sat") })
        g.regle(emptyMap())
        g.execute(ActBoitier("page-"), "satme")
        assertEquals(0, g.page("satme"))
        g.arrete()
    }

    @Test fun appuiLongEtAppuiCourt() {
        val b = lance { p -> avecTouche(p, 0, ToucheDef(court = ActBoitier("sat_suiv"), long = ActBoitier("suivre"))) }
        g.appuiLongMs = 200
        // Quick press: the short action (on release), the satellite is only chosen.
        b.envoie(BoitierTouches.Evenement.Touche(0, true)); Thread.sleep(40); b.envoie(BoitierTouches.Evenement.Touche(0, false))
        Thread.sleep(250)
        assertNull(monde.courant); assertTrue(g.json().getString("dernier").startsWith("sat"))
        // Held: the long action once, nothing more on release.
        b.envoie(BoitierTouches.Evenement.Touche(0, true))
        assertTrue(attend { monde.courant != null })
        val suivi = monde.courant
        b.envoie(BoitierTouches.Evenement.Touche(0, false)); Thread.sleep(200)
        assertEquals(suivi, monde.courant)
        g.arrete()
    }

    @Test fun macroEnchaineSesActionsAvecLeursAttentes() {
        val macro = ActBoitier("macro", listOf(PasMacro("sat_suiv", 60), PasMacro("sat_suiv", 60), PasMacro("suivre", 0)))
        val b = lance { p -> avecTouche(p, 6, ToucheDef(court = macro)) }
        val t0 = System.currentTimeMillis()
        b.envoie(BoitierTouches.Evenement.Touche(6, true))
        assertTrue(attend { monde.courant == 2 })
        assertTrue("les attentes sont tenues", System.currentTimeMillis() - t0 >= 100)
        g.arrete()
    }

    @Test fun uneMacroQuiChangeDeProfilS_arrete() {
        val macro = ActBoitier("macro", listOf(PasMacro("rx+10", 400), PasMacro("rx+10", 0)))
        val b = lance { p -> avecTouche(p, 6, ToucheDef(court = macro)) }
        b.envoie(BoitierTouches.Evenement.Touche(6, true))
        assertTrue(attend { monde.decalage == 10L })
        g.declareFocus("satme", false)     // no page has the focus any more
        Thread.sleep(700)
        assertEquals("the second step did not run", 10L, monde.decalage)
        g.arrete()
    }

    @Test fun uneActionHorsListeOuD_unAutreProfilNeFaitRien() {
        val b = lance { p -> p }
        g.execute(ActBoitier("ptt"), "satme"); g.execute(ActBoitier("t_freq"), "satme"); g.execute(ActBoitier("macro", listOf(PasMacro("ptt", 0))), "satme")
        Thread.sleep(100)
        assertNull(monde.courant); assertEquals(0L, monde.decalage)
        g.arrete()
    }

    @Test fun unProfilParInterfaceSelonLeFocus() {
        val b = lance { p -> p }
        g.enregistreProfil(avecTouche(ProfilDef.defaut("satme-facile").let { it }, 0, ToucheDef(court = ActBoitier("rx+50"))).copy(contexte = "satme-facile"))
        g.declareFocus("satme", true, "facile")
        assertEquals("satme-facile", g.contexteActif())
        b.envoie(BoitierTouches.Evenement.Touche(0, true))
        assertTrue(attend { monde.decalage == 50L })
        g.declareFocus("satme", true, "complete")
        assertEquals("satme", g.contexteActif())
        b.envoie(BoitierTouches.Evenement.Touche(0, true))
        assertTrue(attend { g.json().getString("dernier").startsWith("sat") })
        assertEquals(50L, monde.decalage)
        g.arrete()
    }

    @Test fun libellesDynamiquesEtMolettesProgrammees() {
        val b = lance { p -> p }
        monde.courant = 2; monde.el = 41.6; monde.maintenant = 1_000_000L
        assertEquals("RS-44 · 2:05 · 42°", g.resous("{sat} · {compte} · {elev}", "satme").let { it })
        assertEquals("{inconnu}", g.resous("{inconnu}", "satme"))
        assertEquals("10 Hz", g.resous("{pas}", "satme"))
        // A knob's press can be programmed (the right one validates by default; here it moves the RX offset).
        g.enregistreProfil(g.profilDe("satme").copy(molettes = listOf(ActBoitier("rien"), ActBoitier("rien"), ActBoitier("rx+10"))))
        b.envoie(BoitierTouches.Evenement.Appui(2, true))
        assertTrue(attend { monde.decalage == 10L })
        g.arrete()
    }

    @Test fun lEssaiMontreLaTouchePendantUnTemps() {
        val b = lance { p -> p }
        assertTrue(g.essai(1, ToucheDef(libelle = "ESSAI", fond = "#ff0000"), 400))
        assertTrue(attend { b.images[1]?.getRGB(8, 8)?.and(0xFFFFFF) == 0xFF0000 })
        assertTrue(attend(3000) { b.images[1]?.getRGB(8, 8)?.and(0xFFFFFF) != 0xFF0000 })
        assertFalse(g.essai(7, ToucheDef()))
        g.arrete()
    }
}

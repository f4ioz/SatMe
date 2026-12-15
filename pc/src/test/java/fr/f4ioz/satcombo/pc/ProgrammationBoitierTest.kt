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
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO

class ProfilBoitierTest {
    private fun refuse(texte: String, ctx: String = "satme"): String? = try { ProfilDef.de(texte, ctx); null } catch (e: ProfilDef.Companion.Refus) { e.message }
    private fun json(ctx: String = "satme") = ProfilDef.defaut(ctx).json()

    @Test fun leProfilParDefautFaitLeTourDuJson() {
        for (c in ProfilDef.CONTEXTES) {
            val p = ProfilDef.defaut(c)
            assertEquals(p, ProfilDef.de(p.json().toString(), c))
            assertEquals(9, p.pages[0].touches.size); assertEquals(3, p.molettes.size)
        }
    }

    @Test fun toutChampInconnuEstRefuse() {
        val j = json(); j.put("script", "rm -rf /"); assertTrue(refuse(j.toString())!!.contains("champ inconnu"))
        val j2 = json(); j2.getJSONArray("pages").getJSONObject(0).put("url", "http://x"); assertTrue(refuse(j2.toString())!!.contains("champ inconnu"))
        val j3 = json(); j3.getJSONArray("pages").getJSONObject(0).getJSONArray("touches").getJSONObject(0).put("commande", "ls"); assertTrue(refuse(j3.toString())!!.contains("champ inconnu"))
        val j4 = json(); j4.getJSONArray("pages").getJSONObject(0).getJSONArray("touches").getJSONObject(0).getJSONObject("court").put("url", "x"); assertTrue(refuse(j4.toString())!!.contains("champ inconnu"))
        val j5 = json(); j5.getJSONArray("molettes").getJSONObject(0).put("pas", JSONArray()); assertNotNull(refuse(j5.toString()))
    }

    private fun avecCourt(id: String, ctx: String = "satme", pas: JSONArray? = null): String {
        val j = json(ctx)
        val c = j.getJSONArray("pages").getJSONObject(0).getJSONArray("touches").getJSONObject(0).getJSONObject("court")
        c.put("id", id); if (pas != null) c.put("pas", pas)
        return j.toString()
    }
    private fun pas(vararg p: Pair<String, Int>) = JSONArray(p.map { JSONObject().put("action", it.first).put("delai", it.second) })

    @Test fun laListeDActionsEstFermee() {
        for (mauvais in listOf("ptt", "tx", "arme", "emission", "puissance", "rotor", "cmd", "exec", "http://x", "rx+9999", "T_FREQ", ""))
            assertNotNull(mauvais, refuse(avecCourt(mauvais)))
        assertNull(refuse(avecCourt("rx+10")))
        // Another profile's action is not here: TellusMe's in SatMe-PC's, and the reverse.
        assertNotNull(refuse(avecCourt("t_freq")))
        assertNull(refuse(avecCourt("t_freq", "tellus"), "tellus"))
        assertNotNull(refuse(avecCourt("sat_suiv", "tellus"), "tellus"))
        // Nothing in the list can transmit, arm, key the PTT or set a power.
        assertTrue(ActionBoitier.values().none { a -> listOf("ptt", "tx", "arm", "emet", "puiss", "power").any { a.id.contains(it, true) || a.name.contains(it, true) } })
    }

    @Test fun lesMacrosOntUnPlafond() {
        assertNull(refuse(avecCourt("macro", pas = pas("sat_suiv" to 100, "suivre" to 0))))
        assertNotNull("sans pas", refuse(avecCourt("macro", pas = JSONArray())))
        assertNotNull("9 pas", refuse(avecCourt("macro", pas = pas(*Array(9) { "sat_suiv" to 10 }))))
        assertNotNull("attente trop longue", refuse(avecCourt("macro", pas = pas("sat_suiv" to 5001))))
        assertNotNull("attente négative", refuse(avecCourt("macro", pas = pas("sat_suiv" to -1))))
        assertNotNull("total > 15 s", refuse(avecCourt("macro", pas = pas("sat_suiv" to 5000, "sat_suiv" to 5000, "sat_suiv" to 5000, "sat_suiv" to 1))))
        assertNotNull("macro dans une macro", refuse(avecCourt("macro", pas = pas("macro" to 0))))
        assertNotNull("page dans une macro", refuse(avecCourt("macro", pas = pas("page+" to 0))))
        assertNotNull("action hors liste", refuse(avecCourt("macro", pas = pas("ptt" to 0))))
        assertNotNull("action d'un autre profil", refuse(avecCourt("macro", pas = pas("t_freq" to 0))))
        assertNotNull("pas sans macro", refuse(avecCourt("sat_suiv", pas = pas("sat_suiv" to 0))))
        // A knob's press is no macro.
        val j = json(); j.getJSONArray("molettes").getJSONObject(0).put("id", "macro").put("pas", pas("sat_suiv" to 0)); assertNotNull(refuse(j.toString()))
    }

    @Test fun limitesEtFormats() {
        fun touche(f: JSONObject.() -> Unit): String { val j = json(); j.getJSONArray("pages").getJSONObject(0).getJSONArray("touches").getJSONObject(0).f(); return j.toString() }
        assertNull(refuse(touche { put("libelle", "{sat} {compte}"); put("fond", "#102030"); put("texte", "#FFFFFF"); put("taille", "g"); put("icone", "builtin:satellite") }))
        assertNotNull(refuse(touche { put("libelle", "x".repeat(25)) }))
        assertNotNull(refuse(touche { put("libelle", "a\u0007b") }))
        assertNotNull(refuse(touche { put("fond", "red") }))
        assertNotNull(refuse(touche { put("fond", "#12345") }))
        assertNotNull(refuse(touche { put("taille", "xl") }))
        assertNotNull(refuse(touche { put("icone", "builtin:inconnue") }))
        assertNotNull(refuse(touche { put("icone", "../../etc/passwd") }))
        assertNotNull(refuse(touche { put("icone", "http://x/a.png") }))
        assertNotNull(refuse(touche { put("icone", "user:xyz") }))
        assertNull(refuse(touche { put("icone", "user:0123456789ab") }))
        assertNotNull(refuse(touche { put("libelle", 12) }))
        val j = json(); j.put("version", 2); assertNotNull(refuse(j.toString()))
        val k = json(); k.put("contexte", "tellus"); assertNotNull("un profil ne passe pas d'un contexte à l'autre", refuse(k.toString()))
        val p5 = json(); repeat(4) { p5.getJSONArray("pages").put(p5.getJSONArray("pages").get(0)) }; assertNotNull("5 pages", refuse(p5.toString()))
        val p0 = json(); p0.put("pages", JSONArray()); assertNotNull(refuse(p0.toString()))
        val t8 = json(); t8.getJSONArray("pages").getJSONObject(0).getJSONArray("touches").remove(0); assertNotNull(refuse(t8.toString()))
        assertNotNull(refuse("pas du json")); assertNotNull(refuse("[]")); assertNotNull(refuse("x".repeat(70_000)))
    }
}

class IconesUtilisateurTest {
    @get:Rule val tmp = TemporaryFolder()
    private fun png(w: Int, h: Int, rgb: Int = 0xFF0000): ByteArray {
        val i = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB); for (y in 0 until h) for (x in 0 until w) i.setRGB(x, y, rgb)
        return ByteArrayOutputStream().also { ImageIO.write(i, "png", it) }.toByteArray()
    }
    private fun jpeg(w: Int, h: Int) = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB).let { ByteArrayOutputStream().also { o -> ImageIO.write(it, "jpg", o) }.toByteArray() }
    private fun icones() = IconesUtilisateur(tmp.newFolder())

    @Test fun importeListeSupprime() {
        val ic = icones()
        val id = ic.importe(png(300, 200))
        assertTrue(Regex("^user:[0-9a-f]{12}$").matches(id))
        val im = ic.image(id)!!
        assertEquals(128, im.width); assertEquals(128, im.height)
        assertEquals(listOf(id), ic.liste().map { it.id })
        assertEquals(id, ic.importe(png(300, 200)))
        assertEquals(1, ic.liste().size)
        assertTrue(ic.importe(jpeg(64, 64)).startsWith("user:"))
        assertTrue(ic.supprime(id)); assertNull(ic.png(id)); assertFalse(ic.supprime(id))
    }

    @Test fun refuseCeQuiNEstPasUneImageSaine() {
        val ic = icones()
        fun refus(b: ByteArray) = try { ic.importe(b); null } catch (e: IconesUtilisateur.Refus) { e.message }
        assertNotNull("texte nommé .png", refus("<html>pas une image</html>".toByteArray()))
        assertNotNull("SVG", refus("<svg xmlns=\"http://www.w3.org/2000/svg\"/>".toByteArray()))
        assertNotNull("vide", refus(ByteArray(0)))
        assertNotNull("signature seule", refus(byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 0, 0, 0, 0, 0, 0)))
        assertNotNull("trop gros", refus(png(10, 10) + ByteArray(IconesUtilisateur.MAX_OCTETS)))
        assertNotNull("trop grande", refus(png(IconesUtilisateur.MAX_PX + 1, 16)))
        assertNotNull("trop petite", refus(png(4, 4)))
        assertTrue(ic.liste().isEmpty())
    }

    @Test fun ajustementRotationEtNomsSurs() {
        val ic = icones()
        // 'contain' keeps margins (transparent corners); 'cover' fills.
        val large = png(400, 100, 0x00FF00)
        val cover = ic.image(ic.importe(large, "cover"))!!; val contain = ic.image(ic.importe(large, "contain"))!!
        assertTrue((cover.getRGB(64, 5) ushr 24) > 200); assertTrue((contain.getRGB(64, 5) ushr 24) < 50)
        // A rotation of 90°: the red left half goes to the top.
        val demi = BufferedImage(64, 64, BufferedImage.TYPE_INT_RGB).also { for (y in 0 until 64) for (x in 0 until 32) it.setRGB(x, y, 0xFF0000) }
        val rot = ic.image(ic.importe(ByteArrayOutputStream().also { ImageIO.write(demi, "png", it) }.toByteArray(), "cover", 90))!!
        assertTrue((rot.getRGB(64, 10) shr 16 and 0xFF) > 200)
        assertNull(ic.png("user:../../etc/passwd")); assertNull(ic.png("../x")); assertFalse(ic.supprime("../../x"))
        assertTrue(ic.liste().all { Regex("^user:[0-9a-f]{12}$").matches(it.id) })
    }
}

class RenduBoitierTest {
    @Test fun chaqueIconeIntegreeDessineQuelqueChose() {
        val vide = IconesBoitier.personnalisee(ToucheDef(), "")
        for (n in IconesBoitier.NOMS) {
            val im = IconesBoitier.personnalisee(ToucheDef(icone = "builtin:$n"), "")
            assertEquals(n, 64, im.width)
            var diff = 0; for (y in 8 until 56) for (x in 8 until 56) if (im.getRGB(x, y) != vide.getRGB(x, y)) diff++
            assertTrue("$n dessine", diff > 20)
        }
        assertTrue(IconesBoitier.NOMS.containsAll(listOf("satellite", "antenne", "rotor", "micro_coupe", "haut_parleur", "horloge", "carnet", "etoile", "iss", "bandes", "fleche_haut")))
    }

    @Test fun couleursTexteEtVignette() {
        val a = IconesBoitier.personnalisee(ToucheDef(libelle = "ISS", fond = "#204060", texte = "#FFEE00", taille = "g"), "ISS")
        assertEquals(0x204060, a.getRGB(10, 10) and 0xFFFFFF)
        var jaune = 0; for (y in 0 until 64) for (x in 0 until 64) if ((a.getRGB(x, y) and 0xFFFFFF) == 0xFFEE00) jaune++
        assertTrue(jaune > 30)
        // The same inputs draw the same picture; a user picture shows.
        assertTrue(java.util.Arrays.equals(pixels(a), pixels(IconesBoitier.personnalisee(ToucheDef(libelle = "ISS", fond = "#204060", texte = "#FFEE00", taille = "g"), "ISS"))))
        val vignette = BufferedImage(128, 128, BufferedImage.TYPE_INT_ARGB).also { g -> for (y in 0 until 128) for (x in 0 until 128) g.setRGB(x, y, 0xFFFF0000.toInt()) }
        val b = IconesBoitier.personnalisee(ToucheDef(icone = "user:0123456789ab"), "", vignette)
        assertEquals(0xFF0000, b.getRGB(32, 32) and 0xFFFFFF)
        // A long label is cut in lines and shrunk, never out of the key.
        val long = IconesBoitier.personnalisee(ToucheDef(libelle = "x"), "UN LIBELLÉ BEAUCOUP TROP LONG POUR UNE TOUCHE")
        assertEquals(64, long.width)
    }
    private fun pixels(i: BufferedImage) = IntArray(64 * 64) { i.getRGB(it % 64, it / 64) }
}

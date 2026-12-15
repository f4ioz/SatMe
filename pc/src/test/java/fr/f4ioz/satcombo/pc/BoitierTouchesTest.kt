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
import org.junit.Assert.*
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import javax.imageio.ImageIO

/** A box without hardware: what the manager sends it is kept, its events are fed by the test. */
class BoitierSimule(val luminositeInitiale: Int = 60) : BoitierTouches {
    override val description = BoitierTouches.Description("Simulé", 6, 3, 3, 64)
    @Volatile override var connecte = true
    private val file = LinkedBlockingQueue<BoitierTouches.Evenement>()
    val images = java.util.concurrent.ConcurrentHashMap<Int, BufferedImage>()
    @Volatile var lum = luminositeInitiale
    @Volatile var ferme = false
    fun envoie(e: BoitierTouches.Evenement) { file.offer(e) }
    fun debranche() { connecte = false }
    override fun prochain(attenteMs: Long) = file.poll(attenteMs, TimeUnit.MILLISECONDS)
    override fun afficher(touche: Int, image: BufferedImage) { images[touche] = image }
    override fun luminosite(pourcent: Int) { lum = pourcent }
    override fun efface(touche: Int?) { if (touche == null) images.clear() else images.remove(touche) }
    override fun close() { ferme = true; connecte = false }
}

class FauxTransport : TransportHid {
    val ecrits = java.util.Collections.synchronizedList(ArrayList<ByteArray>())
    val entrees = LinkedBlockingQueue<ByteArray>()
    @Volatile var ferme = false
    override fun ecrit(rapport: ByteArray) { ecrits += rapport }
    override fun lit(): ByteArray? { while (!ferme) { entrees.poll(50, TimeUnit.MILLISECONDS)?.let { return it } }; return null }
    override fun close() { ferme = true }
    fun rapport(code: Int, etat: Int) = ByteArray(512).also { it[0] = 'A'.code.toByte(); it[1] = 'C'.code.toByte(); it[2] = 'K'.code.toByte(); it[9] = code.toByte(); it[10] = etat.toByte() }
}

class ProtocoleMiraboxTest {
    @Test fun commandesAuFormat() {
        val c = ProtocoleMirabox.luminosite(70)
        assertEquals(1025, c.size)
        assertArrayEquals(byteArrayOf(0, 'C'.code.toByte(), 'R'.code.toByte(), 'T'.code.toByte(), 0, 0, 'L'.code.toByte(), 'I'.code.toByte(), 'G'.code.toByte(), 0, 0, 70), c.copyOf(12))
        assertEquals(100, ProtocoleMirabox.luminosite(500)[11].toInt())
        assertEquals(0xFF, ProtocoleMirabox.efface(null)[12].toInt() and 0xFF)
        assertEquals(4, ProtocoleMirabox.efface(3)[12].toInt())
        assertEquals("STP", String(ProtocoleMirabox.rafraichit(), 6, 3))
    }

    @Test fun imageEnEnteteEtPaquets() {
        val jpeg = ByteArray(2500) { it.toByte() }
        val p = ProtocoleMirabox.image(2, jpeg)
        assertEquals(4, p.size)
        assertEquals("BAT", String(p[0], 6, 3))
        assertEquals(2500 shr 8, p[0][11].toInt()); assertEquals(2500 and 0xFF, p[0][12].toInt() and 0xFF)
        assertEquals(3, p[0][13].toInt())
        p.forEach { assertEquals(1025, it.size) }
        assertEquals(jpeg[1024], p[2][1]); assertEquals(0, p[3][1 + 2500 - 2048].toInt())
    }

    @Test fun jpegEstUneImage64TourneeD_un_quart() {
        val src = BufferedImage(64, 64, BufferedImage.TYPE_INT_RGB)
        for (y in 0 until 20) for (x in 0 until 20) src.setRGB(x, y, 0xFF0000)
        val j = ProtocoleMirabox.jpeg(src)
        assertEquals(0xFF, j[0].toInt() and 0xFF); assertEquals(0xD8, j[1].toInt() and 0xFF)
        val r = ImageIO.read(ByteArrayInputStream(j))
        assertEquals(64, r.width); assertEquals(64, r.height)
        // Turned a quarter clockwise: the top-left square goes to the top-right.
        assertTrue((r.getRGB(55, 8) shr 16 and 0xFF) > 180)
        assertTrue((r.getRGB(8, 8) shr 16 and 0xFF) < 80)
    }

    @Test fun evenements() {
        val t = FauxTransport()
        fun ev(code: Int, etat: Int = 1) = ProtocoleMirabox.evenements(t.rapport(code, etat))
        assertEquals(listOf(BoitierTouches.Evenement.Touche(0, true)), ev(1))
        assertEquals(listOf(BoitierTouches.Evenement.Touche(5, false)), ev(6, 0))
        assertEquals(listOf(BoitierTouches.Evenement.Touche(6, true)), ev(0x25))
        assertEquals(listOf(BoitierTouches.Evenement.Touche(8, true)), ev(0x31))
        assertEquals(listOf(BoitierTouches.Evenement.Rotation(0, -1)), ev(0x90))
        assertEquals(listOf(BoitierTouches.Evenement.Rotation(1, 1)), ev(0x51))
        assertEquals(listOf(BoitierTouches.Evenement.Rotation(2, -1)), ev(0x60))
        assertEquals(listOf(BoitierTouches.Evenement.Appui(1, true)), ev(0x35))
        assertEquals(listOf(BoitierTouches.Evenement.Appui(2, false)), ev(0x34, 0))
        assertTrue(ev(0x77).isEmpty())
        assertTrue(ProtocoleMirabox.evenements(ByteArray(512)).isEmpty())
    }

    @Test fun boitierSurFauxTransport() {
        val t = FauxTransport()
        val b = BoitierMiraboxN3(t, luminositeInitiale = 40, gardeS = 0)
        assertEquals("DIS", String(t.ecrits[0], 6, 3))
        assertEquals(40, t.ecrits[1][11].toInt())
        val img = BufferedImage(64, 64, BufferedImage.TYPE_INT_RGB)
        b.afficher(1, img)
        val n = t.ecrits.size
        b.afficher(1, img)
        assertEquals("same picture: nothing sent again", n, t.ecrits.size)
        assertEquals("BAT", String(t.ecrits[2], 6, 3)); assertEquals(2, t.ecrits[2][13].toInt())
        assertEquals("STP", String(t.ecrits.last(), 6, 3))
        t.entrees.offer(t.rapport(0x91, 1))
        assertEquals(BoitierTouches.Evenement.Rotation(0, 1), b.prochain(1000))
        b.efface(1); val m = t.ecrits.size; b.efface(1)
        assertEquals(m, t.ecrits.size)
        b.close()
        assertFalse(b.connecte)
    }
}

class MondeFaux : MondeBoitier {
    var sats = listOf(MondeBoitier.Sat(1, "AO-7"), MondeBoitier.Sat(2, "RS-44"), MondeBoitier.Sat(3, "SO-50"))
    var courant: Int? = null
    var possible = true
    var decalage = 0L
    var maintenant = 1_000_000L
    var passageCourant: MondeBoitier.Passage? = MondeBoitier.Passage(1_000_000L + 125_000L, 1_000_000L + 700_000L, 45)
    var el: Double? = null
    override fun satellites() = sats
    override fun suivi() = courant
    override fun suis(catnum: Int): Boolean { courant = catnum; return true }
    override fun neSuisRien() { courant = null }
    override fun passage() = passageCourant
    override fun elevation() = el
    override fun reposPossible() = possible
    override fun deplaceRx(dHz: Long): Boolean { if (!possible) return false; decalage += dHz; return true }
    override fun zeroRx(): Boolean { if (!possible) return false; decalage = 0; return true }
    override fun decalageRxHz() = decalage
    override fun maintenant() = maintenant
}

class GestionnaireBoitierTest {
    private fun gest(monde: MondeBoitier, ouvreur: OuvreurBoitier) = GestionnaireBoitierPc(StockageMemoire(), monde, ouvreur, sondeMs = 20, rafraichitMs = 20)

    private fun attend(ms: Long = 3000, c: () -> Boolean): Boolean {
        val fin = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < fin) { if (c()) return true; Thread.sleep(10) }
        return c()
    }

    @Test fun desactiveParDefautEtRienNeS_ouvre() {
        var ouvertures = 0
        val g = gest(MondeFaux()) { ouvertures++; BoitierSimule() }
        assertFalse(g.actif)
        g.demarre(); Thread.sleep(200)
        assertEquals(0, ouvertures); assertEquals("coupe", g.etat)
        g.arrete()
    }

    @Test fun actionsSuivreEtChoisir() {
        val monde = MondeFaux(); val b = BoitierSimule()
        val g = gest(monde) { b }
        g.actif = true; g.declareFocus("satme", true); g.demarre()
        assertTrue(attend { g.etat == "ouvert" })
        // Next satellite, next again, then validate with the right knob's press.
        b.envoie(BoitierTouches.Evenement.Touche(1, true)); b.envoie(BoitierTouches.Evenement.Touche(1, true))
        b.envoie(BoitierTouches.Evenement.Appui(2, true))
        assertTrue(attend { monde.courant == 2 })
        // Key 3 (follow/stop) stops it.
        b.envoie(BoitierTouches.Evenement.Touche(2, true))
        assertTrue(attend { monde.courant == null })
        // Knob 0 browses; its press follows.
        b.envoie(BoitierTouches.Evenement.Rotation(0, 1)); b.envoie(BoitierTouches.Evenement.Appui(0, true))
        assertTrue(attend { monde.courant != null })
        g.arrete()
    }

    @Test fun repos10Et50EtJamaisSansPoste() {
        val monde = MondeFaux(); val b = BoitierSimule()
        val g = gest(monde) { b }
        g.actif = true; g.declareFocus("satme", true); g.demarre(); assertTrue(attend { g.etat == "ouvert" })
        b.envoie(BoitierTouches.Evenement.Rotation(1, 1)); b.envoie(BoitierTouches.Evenement.Rotation(1, 1))
        assertTrue(attend { monde.decalage == 20L })
        b.envoie(BoitierTouches.Evenement.Appui(1, true))
        assertTrue(attend { g.pasRxHz == 50 })
        b.envoie(BoitierTouches.Evenement.Rotation(1, -1))
        assertTrue(attend { monde.decalage == -30L })
        monde.possible = false
        b.envoie(BoitierTouches.Evenement.Touche(7, true)); b.envoie(BoitierTouches.Evenement.Touche(6, true))
        Thread.sleep(150)
        assertEquals(-30L, monde.decalage)
        monde.possible = true
        b.envoie(BoitierTouches.Evenement.Touche(5, true))
        assertTrue(attend { monde.decalage == 0L })
        g.arrete()
    }

    @Test fun ecransRendus() {
        val monde = MondeFaux(); val b = BoitierSimule()
        monde.courant = 2; monde.el = 30.0
        val g = gest(monde) { b }
        g.actif = true; g.declareFocus("satme", true); g.demarre()
        assertTrue(attend { b.images.size == 6 })
        b.images.values.forEach { assertEquals(64, it.width); assertEquals(64, it.height) }
        g.arrete()
    }

    @Test fun brancheDebrancheARechaud() {
        val monde = MondeFaux()
        val boites = ArrayList<BoitierSimule>()
        val present = java.util.concurrent.atomic.AtomicBoolean(false)
        val g = gest(monde) { if (!present.get()) throw BoitierAbsent(); BoitierSimule().also { boites += it } }
        g.actif = true; g.demarre()
        assertTrue(attend { g.etat == "absent" })
        present.set(true)
        assertTrue(attend { g.etat == "ouvert" })
        boites[0].debranche()
        present.set(false)
        assertTrue(attend { g.etat == "absent" }); assertTrue(boites[0].ferme)
        present.set(true)
        assertTrue(attend { g.etat == "ouvert" && boites.size == 2 })
        g.arrete()
    }

    @Test fun sansDroitsDitLaRegleUdev() {
        val g = gest(MondeFaux()) { throw BoitierSansDroits("/dev/hidraw7") }
        g.actif = true; g.demarre()
        assertTrue(attend { g.etat == "droits" })
        val j = g.json()
        assertTrue(j.getString("udev").contains("6603") && j.getString("udev").contains("1003") && j.getString("udev").contains("hidraw"))
        assertTrue(j.getString("message").contains("/dev/hidraw7"))
        g.arrete()
    }

    @Test fun reglagesGardes() {
        val st = StockageMemoire()
        val g = GestionnaireBoitierPc(st, MondeFaux(), null)
        assertFalse(g.dispo)
        val g2 = GestionnaireBoitierPc(st, MondeFaux(), OuvreurBoitier { BoitierSimule() })
        g2.regle(mapOf("lum" to "80", "touche0" to "rx+50", "pas" to "50"))
        val g3 = GestionnaireBoitierPc(st, MondeFaux(), OuvreurBoitier { BoitierSimule() })
        assertEquals(80, g3.luminosite); assertEquals(ActionBoitier.RX_PLUS_50, g3.action(0)); assertEquals(50, g3.pasRxHz)
        assertEquals(ActionBoitier.SAT_SUIVANT, g3.action(1))
        // An unknown action is ignored: nothing else can be configured.
        g3.regle(mapOf("touche1" to "ptt"))
        assertEquals(ActionBoitier.SAT_SUIVANT, g3.action(1))
        assertTrue(ActionBoitier.values().none { it.id.contains("ptt", true) || it.id.contains("tx", true) })
    }
}

/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.sstv

import fr.f4ioz.satcombo.sstv.ElementsImage.Surete
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The sender, the one called, the square and the report, from lines as the reader gives them. */
class ElementsImageTest {
    private var y = 0
    private fun l(t: String, score: Float = 0.99f, haut: Int = 20, vue: Int = 0, x: Int = 40): LecteurTexte.Ligne { y += 30; return LecteurTexte.Ligne(t, score, x, y, x + 200, y + haut, vue) }
    private fun lis(vararg t: String, fsk: String = "", connus: Map<String, Int> = emptyMap(), entiere: Boolean = true): ElementsImage.Elements { y = 0; return ElementsImage.lis(t.map { l(it) }, 256, fsk, "F4IOZ", connus, entiere) }

    @Test fun `l'emetteur suit DE`() {
        lis("EA4ABC de G4XYZ").let { assertEquals("G4XYZ", it.emetteur); assertEquals(Surete.SUR, it.surete); assertEquals(listOf("EA4ABC"), it.correspondants) }
        assertEquals("DO4ABC", lis("CQSSTVdeDO4ABC").emetteur)
        assertEquals("3B8ABC", lis("73", "de 3b8abc").emetteur)
        lis("TO F4XYZ", "595", "DE OK2ABC").let { assertEquals("OK2ABC", it.emetteur); assertEquals(listOf("F4XYZ"), it.correspondants); assertEquals("595", it.report) }
    }

    @Test fun `seul ou en bas`() {
        lis("CQ SSTV", "PY4XYZ", "GH80BC").let { assertEquals("PY4XYZ", it.emetteur); assertEquals(Surete.SUR, it.surete); assertEquals(listOf("GH80BC"), it.locators) }
        // Two callsigns, nothing said: the lower one, only likely.
        lis("HA8XYZ", "PA5ABC").let { assertEquals("PA5ABC", it.emetteur); assertEquals(Surete.PROBABLE, it.surete); assertEquals(listOf("HA8XYZ"), it.correspondants) }
        // Alone with a report: the one answered, the sender unknown.
        lis("TA2ABC RSV 595", "HAPPY WEEKEND").let { assertEquals("", it.emetteur); assertEquals(listOf("TA2ABC"), it.correspondants) }
        // Half a picture: the callsign may be the other's.
        assertEquals(Surete.PROBABLE, lis("F4XYZ", entiere = false).surete)
        // Our own callsign beside another: we are the one called.
        assertEquals("G4XYZ", lis("G4XYZ", "F4IOZ").emetteur)
    }

    @Test fun `le FSK l'emporte sauf quand il est mal entendu`() {
        lis("OK2ABC", "F4XYZ", fsk = "OK2ABC").let { assertEquals("OK2ABC", it.emetteur); assertEquals(Surete.FSK, it.surete); assertEquals(listOf("F4XYZ"), it.correspondants) }
        lis("de 3B8ABC", fsk = "SM8ABC", connus = mapOf("3B8ABC" to 5)).let { assertEquals("3B8ABC", it.emetteur); assertEquals(Surete.SUR, it.surete) }
        assertEquals("G4XYZ", lis("Merry Christmas", fsk = "G4XYZ").emetteur)
    }

    @Test fun `les lettres sosies`() {
        val connus = mapOf("OM4ABC" to 6, "HA8XYZ" to 4)
        for (t in listOf("OMAABC", "M4ABC", "OM4AB", "OM4ABG")) assertEquals(t, "OM4ABC", lis(t, connus = connus).emetteur)
        lis("HA3XYZ", connus = connus).let { assertEquals("HA8XYZ", it.emetteur); assertEquals(Surete.PROBABLE, it.surete) }
        // Nothing known: a slashed zero read O, an S for a 5.
        assertEquals("DG0XYZ", lis("CQSSTV", "DGØXYZ").emetteur)
        assertEquals("DG0XYZ", lis("CQSSTV", "DGOXYZ").emetteur)
        assertEquals("PA5DJX", lis("CQ", "PASDJX").emetteur)
    }

    @Test fun `des mots ne sont pas des indicatifs`() {
        for (t in listOf("CQSSTV", "CQ5STV", "CQ-SSTV", "MMSSTV Ver 1.13", "MMS8IV Ver 1.13", "24 YEARS", "QO100", "QO-100 Uplink", "JO52TG", "JO52", "RSV 595", "Happy New Year 2027", "IC-9700", "3 Watt Up", "SLIDE 7/12", "PHOTOS", "SHOULD"))
            assertEquals(t, "", lis(t).emetteur)
    }

    @Test fun `les carres`() {
        assertEquals(listOf("JO52TG"), lis("Dirk JO52TG Germany", "CQ de DO4ABC", "JO52").locators)
        assertEquals(listOf("GH80BC"), lis("PY4XYZ", "GH8ØBC").locators)
        assertEquals(listOf("GH80BC"), lis("PY4XYZ", "GH8QBC").locators)
        assertEquals("PY4XYZ", lis("PY4XYZ", "GH8QBC").emetteur)
        assertEquals(listOf("JO51"), lis("JO51", "CQ").locators)
    }

    @Test fun `une image de rien`() { assertTrue(ElementsImage.lis(emptyList(), 256).vide); assertEquals("", lis("Lysá pod Makytou").emetteur) }

    // ------------------------------------------------------------------ several pictures

    private fun image(graine: Int, bruit: Int = 0): IntArray { val r = java.util.Random(graine.toLong()); val cases = IntArray(16 * 13) { r.nextInt(0x1000000) }; val b = java.util.SplittableRandom(bruit * 7919L)
        return IntArray(320 * 256) { i -> val c = cases[(i / 320 / 21) * 16 + i % 320 / 20]
            fun k(d: Int) = ((c shr d and 255) + (if (bruit == 0) 0 else b.nextInt(41) - 20)).coerceIn(0, 255)
            (k(16) shl 16) or (k(8) shl 8) or k(0) } }
    private fun sig(px: IntArray, h: Int = 256) = LecturesSstv.signature(px, 320, h, 256)

    @Test fun `la meme image malgre le bruit ou coupee`() {
        assertTrue(LecturesSstv.semblables(sig(image(1)), sig(image(1, 5))))
        assertTrue(LecturesSstv.semblables(sig(image(1)), sig(image(1, 5), 150)))
        assertFalse(LecturesSstv.semblables(sig(image(1)), sig(image(2))))
        assertFalse(LecturesSstv.semblables(sig(image(1)), sig(image(1), 60)))
    }

    private fun LecturesSstv.mets(n: Int, graine: Int, vararg t: String): List<LecturesSstv.Fiche> { y = 0; return ajoute("i$n.png", n * 1000L, "QO-100", 256, true, t.map { l(it) }, sig(image(graine, n + 1)), "") }

    @Test fun `les copies se nomment entre elles`() {
        val m = LecturesSstv()
        m.mets(1, 1, "Merry Christmas"); m.mets(2, 1, "CQ de OM4ABC")
        assertEquals("", m.fiche("i1.png")!!.elements.emetteur)
        assertEquals(setOf("i1.png", "i3.png"), m.mets(3, 1, "CQ de OM4ABC").map { it.nom }.toSet())
        m.fiche("i1.png")!!.elements.let { assertEquals("OM4ABC", it.emetteur); assertTrue(it.parCopies) }
        assertEquals("OM4ABC", m.mets(4, 1, "xx")[0].elements.emetteur)
        assertEquals("", m.mets(5, 2, "xx")[0].elements.emetteur)
        // Kept and read back as they were.
        val n = LecturesSstv(); n.charge(m.json())
        assertEquals(m.toutes().map { it.nom to it.elements }, n.toutes().map { it.nom to it.elements })
        n.charge("pas du JSON"); assertEquals(5, n.toutes().size)
    }

    @Test fun `la moyenne des copies`() {
        val m = LecturesSstv()
        m.mets(1, 1, "CQ de OM4ABC"); m.mets(2, 2, "CQ de OM4ABC")
        var c: List<LecturesSstv.Fiche>? = null
        for (k in 10..14) { val f = m.mets(k, 3, "Merry Christmas")[0]; c = m.pourMoyenne(f) }
        assertEquals(5, c!!.size)
        // Not tried again with as many.
        assertEquals(null, m.pourMoyenne(m.fiche("i14.png")!!))
        // A sender nobody knows is not taken from it; one known names them all, the next copy too.
        y = 0; assertTrue(m.ajouteMoyenne(c, listOf(l("G4XYZ"))).isEmpty())
        y = 0; assertEquals(5, m.ajouteMoyenne(c, listOf(l("OMAABC", 0.8f))).size)
        assertEquals("OM4ABC", m.mets(15, 3, "Merry Christmas")[0].elements.emetteur)
        val px = LecturesSstv.moyenne((1..12).map { image(4, it) }, 320, 256); val vrai = image(4)
        fun ecart(a: IntArray) = a.indices.map { kotlin.math.abs((a[it] shr 8 and 255) - (vrai[it] shr 8 and 255)) }.average()
        assertTrue("${ecart(px)} ${ecart(image(4, 1))}", ecart(px) < ecart(image(4, 1)) / 2)
    }

    @Test fun `le lecteur trouve et redresse les lignes`() {
        // Two false networks: the finder sees the bright band, the reader answers « OK » when it gets it straight.
        var vu = 0
        val r = object : LecteurTexte.Reseaux {
            override fun trouve(bgr: FloatArray, w: Int, h: Int) = FloatArray(w * h) { if (bgr[it] > 0f) 1f else 0f }
            override fun lit(bgr: FloatArray, w: Int): FloatArray { vu = w; return floatArrayOf(0f, .9f, 0f, 0f, 0f,  0f, .9f, 0f, 0f, 0f,  .9f, 0f, 0f, 0f, 0f,  0f, 0f, 0f, .2f, .8f,  0f, 0f, .7f, .8f, 0f) }
            override val signes = listOf("O", "K", "漢")
            override val classes = 5
        }
        val px = IntArray(320 * 256) { i -> val x = i % 320; val y = i / 320; if (x in 60..259 && y - (100 + (x - 60) / 10) in 0..19) 0xFFFFFF else 0 }
        val l = LecteurTexte(r).lis(px, 320, 256)
        assertEquals(listOf(0, 1), l.map { it.vue })
        // Repeats merged, the space last, the sign that is not Latin passed over.
        assertEquals("O K", l[0].texte)
        assertTrue("$l", l[0].x0 in 40..62 && l[0].x1 in 256..280 && vu >= 320)
        assertTrue(LecteurTexte(r).lis(IntArray(320 * 256), 320, 256).isEmpty())
    }
}

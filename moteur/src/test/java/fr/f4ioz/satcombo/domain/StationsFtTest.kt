package fr.f4ioz.satcombo.domain

import fr.f4ioz.satcombo.location.Maidenhead
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StationsFtTest {
    private val t0 = 1_800_000_000_000L - 1_800_000_000_000L % 7_500L

    private fun d(dec: Int, de: String?, loc: String?, texte: String, a: String? = null) =
        JournalFt.Decode(t0 + dec * 7_500L, "FT4", -5, 0.1, 1500, texte, de, a, loc)

    private fun pres(l: List<JournalFt.Decode>, qsos: Set<String> = emptySet()) = StationsFt.presences(l, "F4IOZ", qsos) { Maidenhead.centre(it) }

    @Test fun `une station qui appelle a chaque creneau n'est qu'une presence, placee au centre de son carre`() {
        val l = (0 until 6).map { d(it, "TA2ZNX", "KM69", "CQ TA2ZNX KM69") }
        val p = pres(l)
        assertEquals(1, p.size)
        assertEquals("TA2ZNX", p[0].indicatif); assertEquals("KM69", p[0].locator); assertEquals(StationsFt.CQ, p[0].genre)
        assertEquals(Maidenhead.centre("KM69")!!.first, p[0].lat, 1e-9)
        assertEquals(JournalFt.instant(l[0]), p[0].deMs)
        assertEquals(JournalFt.instant(l[5]) + StationsFt.RESTE_MS, p[0].finMs)
    }

    @Test fun `deux passages separes de plus d'une minute font deux presences, le locator d'un autre message sert`() {
        val l = listOf(d(0, "PD7JVW", null, "CQ PD7JVW"), d(1, "PD7JVW", "JO31", "CQ PD7JVW JO31"), d(20, "PD7JVW", null, "CQ PD7JVW"))
        val p = pres(l)
        assertEquals(2, p.size); assertTrue(p.all { it.locator == "JO31" })
    }

    @Test fun `sans locator ou avec un locator illisible, pas de place`() {
        assertTrue(pres(listOf(d(0, "SM/R1CR", null, "CQ SM/R1CR"), d(1, "X1ABC", "ZZZZ", "CQ X1ABC ZZZZ"))).isEmpty())
    }

    @Test fun `le genre moi contact cq autre, et un contact reste plus longtemps`() {
        val l = listOf(
            d(0, "F4ELJ", "IN78", "F4IOZ F4ELJ IN78", "F4IOZ"),
            d(0, "PD7JVW", "JO31", "CQ PD7JVW JO31"),
            d(0, "K0LB", "EM28", "K0LB W1AW R-05", "W1AW"),
            d(0, "TA2ZNX", "KM69", "F4IOZ TA2ZNX KM69", "F4IOZ"))
        val p = pres(l, qsos = setOf("TA2ZNX")).associateBy { it.indicatif }
        assertEquals(StationsFt.MOI, p["F4ELJ"]!!.genre)
        assertEquals(StationsFt.CQ, p["PD7JVW"]!!.genre)
        assertEquals(StationsFt.AUTRE, p["K0LB"]!!.genre)
        // Called me and is a contact of the pass: the higher rank (mine).
        assertEquals(StationsFt.MOI, p["TA2ZNX"]!!.genre)
        assertEquals(StationsFt.RESTE_QSO_MS, p["TA2ZNX"]!!.finMs - JournalFt.instant(l[3]))
        assertEquals(StationsFt.RESTE_MS, p["K0LB"]!!.finMs - JournalFt.instant(l[2]))
    }

    @Test fun `l estompage absent avant plein pendant decroit sur les dix dernieres secondes absent apres`() {
        val p = StationsFt.Presence(1_000_000L, 1_100_000L, 0.0, 0.0, "X1ABC", "JN18", StationsFt.AUTRE)
        assertEquals(0.0, StationsFt.alpha(p, 999_999L), 0.0)
        assertEquals(1.0, StationsFt.alpha(p, 1_000_000L), 0.0)
        assertEquals(1.0, StationsFt.alpha(p, 1_089_000L), 0.0)
        assertEquals(0.5, StationsFt.alpha(p, 1_095_000L), 1e-9)
        assertEquals(0.0, StationsFt.alpha(p, 1_100_001L), 0.0)
        assertEquals(1, StationsFt.visibles(listOf(p), 1_050_000L).size); assertEquals(0, StationsFt.visibles(listOf(p), 1_200_000L).size)
    }

    @Test fun `les libelles indicatif locator les deux`() {
        val p = StationsFt.Presence(0, 1, 0.0, 0.0, "TA2ZNX", "KM69", StationsFt.CQ)
        assertEquals("TA2ZNX", StationsFt.libelle(p, "indicatif")); assertEquals("KM69", StationsFt.libelle(p, "locator"))
        assertEquals("TA2ZNX · KM69", StationsFt.libelle(p, "les-deux"))
    }

    @Test fun `jamais plus de quatre cents etiquettes, les contacts d'abord`() {
        val l = (0 until 500).map { d(it * 10, "S" + it, "JN18", "CQ S" + it + " JN18") } + d(0, "TA2ZNX", "KM69", "F4IOZ TA2ZNX KM69", "F4IOZ")
        val p = pres(l)
        assertEquals(StationsFt.MAX, p.size)
        assertNotNull(p.firstOrNull { it.indicatif == "TA2ZNX" })
    }
}

package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.domain.JournalPassage
import fr.f4ioz.satcombo.domain.StationsFt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.image.BufferedImage

/** The FT4/FT8 stations on the journal's map and globe, in the video and the pictures. */
class StationsFtRenduTest {
    private val t0 = 1_792_510_800_000L

    private fun scene(ftc: List<StationsFt.Presence>, mode: String = "indicatif", globe: Boolean = false): RenduPc.Scene {
        val sol = (0..40).map { k -> val f = k / 40.0; JournalPassage.Sol(t0 + k * 15_000L, 62.0 - 30 * f, -14.0 + 34 * f, 420.0) }
        val e = JournalPassage.Entree(25544, "ISS", t0, t0 + 600_000L, "JN18DU",
            points = (0..10).map { JournalPassage.Point(t0 + it * 60_000L, (300.0 + it * 15) % 360, if (it <= 5) 5.0 + it * 12 else 65.0 - (it - 5) * 12) })
        return RenduPc.Scene(e, emptyList(), emptyList(), "F4IOZ", sol = sol, qth = 48.85 to 2.35, paysage = true,
            surCarte = !globe, surGlobe = globe, styleGlobe = "cartoon", ouverture = false, recap = false, ftc = ftc, ftcMode = mode)
    }

    private val pres = listOf(
        StationsFt.Presence(t0 + 240_000L, t0 + 340_000L, 41.4, 2.2, "EA3ABC", "JN11", StationsFt.CQ),
        StationsFt.Presence(t0 + 240_000L, t0 + 340_000L, 43.6, 1.4, "F5XYZ", "JN03", StationsFt.QSO))

    private fun different(a: BufferedImage, b: BufferedImage): Int {
        var n = 0
        for (y in 0 until a.height) for (x in 0 until a.width) if (a.getRGB(x, y) != b.getRGB(x, y)) n++
        return n
    }

    @Test fun `la carte dessine les stations a leur moment et les efface apres`() {
        val sans = RenduPc.image(960, 540, scene(emptyList()).also { it.prepare(960, RenduPc.hautVue(960, 540, it)) }, t0 + 250_000L)
        val avec = RenduPc.image(960, 540, scene(pres).also { it.prepare(960, RenduPc.hautVue(960, 540, it)) }, t0 + 250_000L)
        assertTrue("stations drawn: " + different(sans, avec), different(sans, avec) > 300)
        // Before they were decoded, nothing; long after they stay (fade done), nothing.
        val avant = RenduPc.image(960, 540, scene(pres).also { it.prepare(960, RenduPc.hautVue(960, 540, it)) }, t0 + 200_000L)
        assertEquals(0, different(sans.let { RenduPc.image(960, 540, scene(emptyList()).also { s -> s.prepare(960, RenduPc.hautVue(960, 540, s)) }, t0 + 200_000L) }, avant))
        val apres = RenduPc.image(960, 540, scene(pres).also { it.prepare(960, RenduPc.hautVue(960, 540, it)) }, t0 + 400_000L)
        assertEquals(0, different(RenduPc.image(960, 540, scene(emptyList()).also { s -> s.prepare(960, RenduPc.hautVue(960, 540, s)) }, t0 + 400_000L), apres))
    }

    @Test fun `le globe dessine les stations et le libelle change l'image`() {
        val sans = RenduPc.image(960, 540, scene(emptyList(), globe = true), t0 + 250_000L)
        val ind = RenduPc.image(960, 540, scene(pres, "indicatif", globe = true), t0 + 250_000L)
        val loc = RenduPc.image(960, 540, scene(pres, "locator", globe = true), t0 + 250_000L)
        assertTrue("stations drawn on the globe: " + different(sans, ind), different(sans, ind) > 100)
        assertTrue("the wording changes the picture", different(ind, loc) > 20)
    }
}

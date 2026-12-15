package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.domain.JournalFt
import java.awt.image.BufferedImage
import org.junit.Test
import org.junit.Assert.assertTrue

class CascadeVideoPcTest {
    @Test fun la_chute_d_eau_est_dessinee_avec_l_indicatif() {
        val cols = 256; val nb = 200
        val l = CascadeJournal.Lignes(ByteArray(cols * nb) { if (it % cols in 100..110) 200.toByte() else 10 }, cols, nb, 384.0, 200, 3000)
        val t0 = 1_700_000_000_000L
        val ft = listOf(JournalFt.Decode(t0 + 30_000L, "FT4", -5, 0.1, 1500, "CQ TA2ZNX KN41", "TA2ZNX", null, "KN41"))
        val img = BufferedImage(800, 450, BufferedImage.TYPE_INT_RGB)
        val g = RenduPc.g2(img)
        CascadeVideoPc.dessine(g, listOf(CascadeVideoPc.Piece(t0, l)), ft, CascadeVideoPc.Place(0f, 0f, 0.5f, 0.5f), t0 + 60_000L, 800f, 450f, "F4IOZ", emptySet())
        g.dispose()
        // Inside the panel's rectangle something other than its black background was drawn.
        var autres = 0
        for (y in 0 until 220) for (x in 0 until 390) if (img.getRGB(x, y) and 0xFFFFFF != 0x05070D && img.getRGB(x, y) and 0xFFFFFF != 0) autres++
        assertTrue("drawn: $autres", autres > 1000)
        // Outside it, nothing.
        assertTrue(img.getRGB(600, 400) and 0xFFFFFF == 0)
    }
}

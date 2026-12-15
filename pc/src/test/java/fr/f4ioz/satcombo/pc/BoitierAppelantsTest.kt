package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.plateforme.StockageMemoire
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.image.BufferedImage

/** The keys that blink with the stations calling (FT4/FT8): a box without hardware, a world that lists the callers. */
class BoitierAppelantsTest {
    private class MondeAppels : MondeBoitier by MondeFaux() {
        @Volatile var appels: List<Pair<String, Long?>> = emptyList()
        val choisis = java.util.Collections.synchronizedList(ArrayList<String>())
        @Volatile var heure = 1_000_000L
        override fun appelants() = appels
        override fun choisitAppelant(indicatif: String): Boolean { choisis += indicatif; return true }
        override fun maintenant() = heure
    }

    private fun attend(ms: Long = 3000, c: () -> Boolean): Boolean {
        val fin = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < fin) { if (c()) return true; Thread.sleep(10) }
        return c()
    }

    private fun signature(im: BufferedImage?): Int = im?.let { var h = 7; for (y in 0 until it.height step 3) for (x in 0 until it.width step 3) h = h * 31 + it.getRGB(x, y); h } ?: 0

    private fun gest(monde: MondeBoitier, b: BoitierSimule) = GestionnaireBoitierPc(StockageMemoire(), monde, OuvreurBoitier { b }, sondeMs = 20, rafraichitMs = 20).also {
        it.regleAction(0, ActionBoitier.APPELANT_1); it.regleAction(1, ActionBoitier.APPELANT_2); it.regleAction(2, ActionBoitier.APPELANT_3)
        it.actif = true; it.declareFocus("satme", true)
    }

    @Test fun `la touche clignote avec l'appelant et s'eteint quand il part`() {
        val monde = MondeAppels(); val b = BoitierSimule(); val g = gest(monde, b)
        g.demarre(); assertTrue(attend { g.etat == "ouvert" })
        // No caller: the three keys are dim, the same.
        assertTrue(attend { b.images.size >= 3 })
        val vide = signature(b.images[0]); val vide2 = signature(b.images[1])
        // A station calls: key 1 shows it, and the picture alternates with the clock (it blinks); the second key stays dim.
        monde.appels = listOf("SM/R1CR" to 95L)
        monde.heure = 1_000_000L
        assertTrue(attend { signature(b.images[0]) != vide })
        val a = signature(b.images[0])
        monde.heure += 450L
        assertTrue(attend { signature(b.images[0]) != a })
        assertEquals(vide2, signature(b.images[1]))
        // It is gone: back to dim.
        monde.appels = emptyList()
        assertTrue(attend { signature(b.images[0]) == vide })
        g.arrete()
    }

    @Test fun `plusieurs appelants prennent les touches dans l'ordre de la file et la touche choisit sans envoyer`() {
        val monde = MondeAppels(); val b = BoitierSimule(); val g = gest(monde, b)
        monde.appels = listOf("DL1ABC" to 40L, "EA4XYZ" to null, "F6AAA" to 600L)
        g.demarre(); assertTrue(attend { g.etat == "ouvert" })
        assertTrue(attend { b.images.size >= 3 })
        // Three different pictures: three callsigns.
        assertEquals(3, setOf(signature(b.images[0]), signature(b.images[1]), signature(b.images[2])).size)
        b.envoie(BoitierTouches.Evenement.Touche(1, true))
        assertTrue(attend { monde.choisis == listOf("EA4XYZ") })
        b.envoie(BoitierTouches.Evenement.Touche(0, true)); b.envoie(BoitierTouches.Evenement.Touche(2, true))
        assertTrue(attend { monde.choisis == listOf("EA4XYZ", "DL1ABC", "F6AAA") })
        // The world has no way to send: a key only picks. A key with no caller does nothing.
        monde.appels = listOf("DL1ABC" to 40L)
        b.envoie(BoitierTouches.Evenement.Touche(2, true)); Thread.sleep(150)
        assertEquals(3, monde.choisis.size)
        g.arrete()
    }

    @Test fun `ces actions ne sont jamais dans le profil TellusMe et n'emettent rien par construction`() {
        for (a in listOf(ActionBoitier.APPELANT_1, ActionBoitier.APPELANT_2, ActionBoitier.APPELANT_3)) {
            assertTrue(a.autorise("satme")); assertFalse(a.autorise("tellus"))
        }
    }
}

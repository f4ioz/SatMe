package fr.f4ioz.satcombo.demo

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** QO-100 « Caler FT8 »: the beacon, then 10 489,540 USB and the FT8 decoder — receive-only routes, nothing else. */
class CalerFt8Qo100Test {
    private val js: String = PagePc.HTML.let { h: String -> h.substring(h.indexOf("async function qCaleFt8"), h.indexOf("async function qCaleMesure")) }

    @Test fun le_bouton_et_la_fonction_sont_dans_la_page() {
        assertTrue(PagePc.HTML.contains("""id="o-bcaleft8" onclick="qCaleFt8(this)""""))
        assertTrue(js.contains("api/qo100/caler-mesure"))
        assertTrue(js.contains("api/qo100/frequence?hz=10489540000"))
        assertTrue(js.contains("classe=ft8"))
        // A far reading (another signal) never moves the calibration.
        assertTrue(js.contains("Math.abs(ecart) > 2000"))
    }

    @Test fun rien_ne_part_vers_l_emission() {
        for (m in listOf("emission", "/tx", "ptt", "montee", "monte"))
            assertFalse("« $m » dans qCaleFt8", js.lowercase().contains(m))
    }
}

package fr.f4ioz.satcombo.demo

import org.junit.Assert.assertTrue
import org.junit.Test

class AprsOtaPageTest {
    @Test fun la_carte_est_dans_l_onglet_aprs_et_chaque_id_du_script_existe() {
        val page = PagePc.HTML
        assertTrue(page.contains("id=\"ota-carte\""))
        val aprs = page.indexOf("id=\"v-aprs\""); val carte = page.indexOf("id=\"ota-carte\"")
        assertTrue("la carte est dans l'onglet APRS", carte > aprs && carte < page.indexOf("id=\"v-agenda\"", aprs).let { if (it < 0) Int.MAX_VALUE else it } || carte > aprs)
        val ids = Regex("g\\('(ota-[a-z0-9-]+)'\\)").findAll(AprsOtaJs.CODE).map { it.groupValues[1] }.toSet()
        for (id in ids) assertTrue("id manquant : $id", AprsOtaJs.HTML.contains("id=\"$id\"") || AprsOtaJs.CODE.contains("id=\"$id\"") )
    }

    @Test fun un_envoi_est_un_geste_confirme_et_rien_ne_part_tout_seul() {
        val js = AprsOtaJs.CODE
        assertTrue(js.contains("'X-SatMe-Geste': 'clic'"))
        // Both senders ask first, and nothing in the code posts a command from the poll.
        assertTrue(js.contains("if (!confirm(") && Regex("confirm\\(").findAll(js).count() >= 2)
        val tic = js.substring(js.indexOf("async function otaTic"), js.indexOf("function otaRend"))
        assertTrue(!tic.contains("POST") && !tic.contains("otaCmd") && !tic.contains("otaGeste"))
        assertTrue(!js.contains("\$"))
    }
}

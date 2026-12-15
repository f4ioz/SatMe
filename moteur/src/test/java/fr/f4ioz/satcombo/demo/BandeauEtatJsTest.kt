/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.demo

import fr.f4ioz.satcombo.data.SatPosition
import fr.f4ioz.satcombo.station.EtatBoucleCat
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.TimeUnit

/** The state strip's radio part (BandeauEtatJs): it reads the fields api/etat really has, and sends nothing. */
class BandeauEtatJsTest {

    private fun node(): String? = listOf("/usr/bin/node", "/usr/local/bin/node").firstOrNull { File(it).canExecute() }
        ?: runCatching { ProcessBuilder("which", "node").start().inputStream.bufferedReader().readText().trim() }.getOrNull()?.takeIf { it.isNotEmpty() }

    private fun lance(code: String, check: Boolean = false) {
        val n = node()
        assumeTrue("node absent", n != null)
        val f = File.createTempFile("bandeau", ".js")
        try {
            f.writeText(code)
            val p = ProcessBuilder(listOfNotNull(n, if (check) "--check" else null, f.path)).redirectErrorStream(true).start()
            val sortie = p.inputStream.bufferedReader().readText()
            assertTrue("node trop long", p.waitFor(60, TimeUnit.SECONDS))
            assertEquals(sortie, 0, p.exitValue())
        } finally { f.delete() }
    }

    /** api/etat as the server builds it, for the parts the strip reads (the same builders as ServeurPc). */
    private fun etat(connecte: Boolean, enVue: Boolean, suivi: Boolean = true, vitesse: Double = -2.0): JSONObject {
        val cat = ApiStation.cat(EtatBoucleCat(descenteHz = 145_936_420L, monteeHz = 435_812_350L, rxPilote = true, mode = "FM"),
            "IC-9700", 3, connecte, false, "Doppler en marche", false, false, "")
        val o = JSONObject().put("cat", cat).put("ciel", JSONObject().put("dl", 145_936_000L).put("ul", 435_813_000L))
            .put("emetteur", 0).put("emetteurs", JSONArray().put(JSONObject().put("desc", "FM").put("mode", "FM").put("lineaire", false).put("inverse", false)))
            .put("maintenant", 1_000_000L)
        if (suivi) o.put("suivi", JSONObject().put("nom", "ISS").put("catnum", 25544))
        if (suivi) o.put("position", ApiStation.position(SatPosition(120.0, if (enVue) 34.4 else -12.0, 900.0, vitesse, 420.0, 45.0, 5.0, true)))
        if (suivi) o.put("passage", JSONObject().put("aos", 1_000_000L + 750_000L).put("los", 1_000_000L + 1_350_000L))
        return o
    }

    private fun essai(js: String) = lance(BandeauEtatJs.CODE + "\nconst assert = require('assert');\n" + js)

    @Test fun `le code passe node --check`() {
        lance(BandeauEtatJs.CODE + BandeauEtatJs.PAGE, check = true)
        val h = PagePc.HTML
        assertTrue(h.contains("id=\"sb-radio\"")); assertTrue(h.contains("id=\"h-radio\"")); assertTrue(h.contains("beMaj(document, E,"))
        assertTrue(FacilePagePc.HTML.contains("id=\"fc-radio\""))
    }

    @Test fun `les frequences se lisent en MHz avec les kHz separes`() {
        essai("""
            assert.strictEqual(beFreq(145936420).texte, '145,936 42');
            assert.strictEqual(beFreq(435812350, false).texte, '435.812 35');
            assert.strictEqual(beFreq(10489540000).mhz, '10489');
            assert.strictEqual(beFreq(145000000).texte, '145,000 00');
            assert.strictEqual(beFreq(null), null);
            assert.strictEqual(beFreq(0), null);
            assert.strictEqual(beDuree(750000), '13 min'); assert.strictEqual(beDuree(42000), '42 s'); assert.strictEqual(beDuree(7500000), '2 h 05');
        """)
    }

    @Test fun `le bandeau lit les champs de api etat tels que le serveur les ecrit`() {
        val connecte = etat(true, true); val deco = etat(false, false); val sans = etat(true, false, suivi = false)
        essai("""
            const co = ${connecte}, de = ${deco}, sans = ${sans};
            let d = beDonnees(co, 1000000, null);
            assert.strictEqual(d.poste.connecte, true); assert.strictEqual(d.poste.modele, 'IC-9700'); assert.strictEqual(d.poste.statut, 'Doppler en marche');
            assert.strictEqual(d.rx, 145936420); assert.strictEqual(d.tx, 435812350); assert.strictEqual(d.source, 'poste'); assert.strictEqual(d.mode, 'FM');
            assert.strictEqual(d.sat.nom, 'ISS'); assert.strictEqual(d.sat.etat, 'monte'); assert.ok(Math.abs(d.sat.el - 34.4) < 0.01);
            // Poste not connected: the sky's frequencies (Doppler applied), the satellite out of its pass.
            d = beDonnees(de, 1000000, null);
            assert.strictEqual(d.poste.connecte, false); assert.strictEqual(d.rx, 145936000); assert.strictEqual(d.tx, 435813000); assert.strictEqual(d.source, 'ciel');
            assert.strictEqual(d.sat.etat, 'hors'); assert.strictEqual(d.sat.aos, 1750000);
            // No satellite followed: the next pass counted down.
            d = beDonnees(sans, 1000000, { nom: 'SO-50', aos: 1000000 + 600000 });
            assert.strictEqual(d.sat.etat, 'aucun'); assert.strictEqual(d.prochain.nom, 'SO-50'); assert.strictEqual(d.prochain.dans, 600000);
            // Going away: setting.
            const co2 = JSON.parse(JSON.stringify(co)); co2.position.vitesse = 1.5;
            assert.strictEqual(beDonnees(co2, 0, null).sat.etat, 'descend');
            // A linear transponder: both frequencies, flagged.
            const tr = JSON.parse(JSON.stringify(co)); tr.emetteurs = [{ desc: 'Linear', mode: 'SSB', lineaire: true, inverse: true }];
            const dt = beDonnees(tr, 0, null); assert.strictEqual(dt.lineaire, true); assert.strictEqual(dt.inverse, true); assert.strictEqual(dt.mode, 'FM');
            // Nothing at all: nothing shown, no error.
            const v = beDonnees({}, 0, null); assert.strictEqual(v.rx, null); assert.strictEqual(v.sat.etat, 'aucun');
        """)
    }

    @Test fun `le bandeau ne fait rien partir, il lit`() {
        val code = BandeauEtatJs.CODE + BandeauEtatJs.PAGE
        for (mot in listOf("fetch", "XMLHttpRequest", "post(", "POST", "api/", "sendBeacon", "WebSocket")) assertFalse("« $mot » dans le bandeau", code.contains(mot))
        // And the page's call of it reads E and the passage list only.
        val appel = PagePc.HTML.substringAfter("// The radio part of the strip").substringBefore("cvBarre();")
        assertFalse(appel.contains("fetch(")); assertFalse(appel.contains("post("))
    }
}

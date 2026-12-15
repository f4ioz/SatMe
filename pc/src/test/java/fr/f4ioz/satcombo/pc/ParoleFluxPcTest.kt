/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.phonie.BullePhonie
import fr.f4ioz.satcombo.phonie.ProtocolePhonie
import fr.f4ioz.satcombo.plateforme.StockageMemoire
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Collections
import kotlin.math.PI
import kotlin.math.sin

/** « Traduction parlée » as SatMe-PC runs it (the chain): fake voice and speaker, nothing loaded. */
class ParoleFluxPcTest {

    private val dossier = File(System.getProperty("java.io.tmpdir"), "satme-parole-flux-" + System.nanoTime()).apply { mkdirs() }
    private val ouverts = ArrayList<ParolePc>()
    @After fun fin() { ouverts.forEach { it.arrete() }; dossier.deleteRecursively() }
    private val horloge = System::currentTimeMillis

    private fun voisee(rate: Int, s: Double, f0: Double) = FloatArray((rate * s).toInt()) { i ->
        var v = 0.0; var k = 1
        while (k * f0 < 3500) { v += sin(2 * PI * k * f0 * i / rate) / k; k++ }
        (0.25 * v).toFloat()
    }

    private inner class Synthese : SyntheseVoix {
        val phrases = Collections.synchronizedList(ArrayList<String>())
        override fun dit(voix: String, locuteur: String, phrases: List<String>, longueur: Double): Pair<List<FloatArray>, Int> {
            this.phrases += phrases
            return phrases.map { voisee(22_050, 0.3, 200.0) } to 22_050
        }
        override fun arrete() {}
    }

    private val joues = Collections.synchronizedList(ArrayList<Int>())
    private fun parole(s: SyntheseVoix): ParolePc {
        val install = InstallPhoniePc(dossier).apply { voix.mkdirs(); listOf("fr_FR-siwis-medium", "fr_FR-gilles-low").forEach { File(voix, "$it.onnx").writeText(""); File(voix, "$it.onnx.json").writeText("{}") } }
        return ParolePc(StockageMemoire(), install, { "/bin/false" }, { "fr" }, horloge, { null }, {}, { pcm, _ -> joues += pcm.size },
            fabriqueSynthese = { s }, fabriqueClone = { null }, flux = true).also { ouverts += it; it.intonation = "neutre"; it.actif = true }
    }

    private fun entendu(m: List<ProtocolePhonie.Morceau>, langue: String = "es"): ParolePc.Entendu {
        val b = BullePhonie(1, horloge() - 3000, 3.0, "carte", null, "", langue, 0.98, m.joinToString(" ") { it.texte },
            m.joinToString(" ") { it.traduction }, 0.9, 0.3, emptyList(), "fr")
        return ParolePc.Entendu(b, voisee(16_000, 3.0, 110.0), m, "", "EA4ABC")
    }
    private fun m(t: String, tr: String, lp: Double = -0.2) = ProtocolePhonie.Morceau(0.0, 2.0, t, lp, 0.01, 1.2, tr)

    @Test fun `dit a la maniere radio, une fois, sans les phrases inventees`() {
        val s = Synthese(); val p = parole(s)
        p.entendu(entendu(listOf(m("roger EB1AO cinco nueve", "roger EB1AO 59, merci"), m("Gracias por ver el vídeo", "Merci d'avoir regardé la vidéo"))))
        val fin = System.currentTimeMillis() + 5000
        while (System.currentTimeMillis() < fin && joues.isEmpty()) Thread.sleep(10)
        assertEquals(listOf("Roger Echo Bravo 1 Alfa Oscar 5 9, merci."), s.phrases.toList())
        // The text shown keeps the callsign as written.
        assertEquals("Roger EB1AO 59, merci.", p.depuis(0).single().getString("texte"))
        // The same phrase again a moment later: not said twice.
        p.entendu(entendu(listOf(m("roger EB1AO cinco nueve", "roger EB1AO 59, merci"))))
        Thread.sleep(400)
        assertEquals(1, joues.size)
        assertTrue(p.json().getJSONObject("ecartes").getInt("doublon") >= 1)
    }

    @Test fun `filtrage strict, un segment peu sur n est pas dit`() {
        val s = Synthese(); val p = parole(s)
        p.filtrage = "strict"
        assertEquals("strict", p.json().getString("filtrage"))
        assertNull(p.prepare(entendu(listOf(m("algo dudoso", "quelque chose de douteux", lp = -0.9)))))
        p.filtrage = "leger"
        assertEquals("Quelque chose de douteux.", p.prepare(entendu(listOf(m("algo dudoso", "quelque chose de douteux", lp = -0.9))))!!.texte)
    }
}

/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.cw.skimmer.SyntheseCw
import fr.f4ioz.satcombo.cw.skimmer.ChoixMoteurCw
import fr.f4ioz.satcombo.plateforme.StockageMemoire
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

/** The CW skimmer on the PC's sound: made-up CW in a sound card's 16-bit audio, the traces and calls it gives, and the settings. */
class SkimmerPcTest {
    private fun audio(fs: Int, secondes: Int, tonHz: Double, wpm: Double, texte: String, bruit: Double): ShortArray {
        val n = fs * secondes
        val synth = SyntheseCw(wpm, graine = 3L)
        val el = ArrayList<Pair<Boolean, Double>>()
        el += false to 500.0
        while (el.sumOf { it.second } < secondes * 1000) { el += synth.elements(texte); el += false to 2000.0 }
        val env = SyntheseCw.enveloppe(el, fs)
        val r = java.util.Random(7)
        return ShortArray(n) { i -> ((env[i] * 6000 * sin(2 * PI * tonHz * i / fs) + r.nextGaussian() * bruit).toInt()).coerceIn(-32000, 32000).toShort() }
    }

    private fun nourris(s: SkimmerPc, x: ShortArray, fs: Int) { var i = 0; while (i < x.size) { val n = minOf(2048, x.size - i); s.ecoute(x.copyOfRange(i, i + n), n, fs); i += n } }

    @Test fun note_de_la_carte_son_decodee_et_indicatif_valide() {
        val s = skimmerEssai(false)
        s.actif = true
        s.json()   // the page looks: the engine starts
        val fs = 48_000
        nourris(s, audio(fs, 45, 700.0, 20.0, "CQ CQ DE DL1ABC DL1ABC K", 8000.0), fs)
        val j = s.json()
        val traces = j.getJSONArray("traces")
        val t = (0 until traces.length()).map { traces.getJSONObject(it) }.firstOrNull { kotlin.math.abs(it.getInt("hz") - 700) < 30 }
        println("SKIMMER-PC trace : $t")
        assertTrue("trace à 700 Hz", t != null)
        assertEquals("DL1ABC", t!!.getString("call"))
        assertEquals("sur", t.getString("fiab"))
        assertTrue(j.getJSONArray("stations").length() == 1)
    }

    @Test fun bruit_de_la_carte_son_pas_d_indicatif() {
        val s = skimmerEssai(false)
        s.actif = true; s.json()
        val fs = 48_000
        nourris(s, audio(fs, 60, 700.0, 20.0, "", 8000.0), fs)
        val j = s.json()
        assertEquals(0, j.getJSONArray("stations").length())
    }

    @Test fun reglages_et_coupure() {
        val s = SkimmerPc(StockageMemoire(), fil = false)
        s.detecteMateriel = { ChoixMoteurCw.Materiel(true, "carte d'essai", "", true, 12) }
        s.fabriqueGpu = { CarteFausse(fr.f4ioz.satcombo.cw.skimmer.ModeleCw.embarque()!!) }
        assertFalse(s.actif)
        s.action("/api/skimmer/on", mapOf("on" to "1")); assertTrue(s.actif)
        s.action("/api/skimmer/reglages", mapOf("ia" to "cpu", "snrMini" to "12"))
        assertEquals("cpu", s.reglageIa()); assertEquals(12, s.reglages.snrMiniDb)
        s.action("/api/skimmer/reglages", mapOf("ia" to "coupe")); assertEquals("coupe", s.reglageIa())
        s.action("/api/skimmer/reglages", mapOf("ia" to "auto")); assertEquals("auto", s.reglageIa())
        s.action("/api/skimmer/on", mapOf("on" to "0")); assertFalse(s.actif)
        assertEquals(0, s.json().getJSONArray("traces").length())
        // Nothing the engine does transmits: its sources name no transmitter.
    }

    // ------------------------------------------------------------------ the IA setting of the CW tab: the engine chosen from the machine

    /** A « card » that is the processor in disguise: no test touches the real graphics card. */
    private class CarteFausse(private val m: fr.f4ioz.satcombo.cw.skimmer.ModeleCw) : fr.f4ioz.satcombo.cw.skimmer.LecteurCw {
        override val nom = "carte d'essai"; override val gpu = true
        override fun probabilites(x: FloatArray, t: Int) = m.probabilites(x, t)
    }
    private fun skimmerEssai(carte: Boolean, coeurs: Int = 12): SkimmerPc = SkimmerPc(StockageMemoire(), fil = false).also {
        it.detecteMateriel = machine(carte, coeurs)
        it.fabriqueGpu = { CarteFausse(fr.f4ioz.satcombo.cw.skimmer.ModeleCw.embarque()!!) }
    }

    private fun machine(carte: Boolean, coeurs: Int = 12, modele: Boolean = true) = { ChoixMoteurCw.Materiel(carte, if (carte) "RTX 3060 (essai)" else "", if (carte) "" else "pas de carte", modele, coeurs) }

    @Test fun auto_au_demarrage_prend_la_carte_quand_elle_est_la() {
        val s = skimmerEssai(true)
        s.actif = true; s.json()
        val m = s.moteurJson()
        assertEquals("auto", m.getString("reglage")); assertEquals("gpu", m.getString("voulu")); assertTrue(s.reglages.neurones)
        assertEquals(12, s.reglages.neuronesTraces); assertFalse(m.getBoolean("repli"))
        assertEquals("auto", s.json().getJSONObject("pc").getString("iaReglage"))
    }

    @Test fun auto_sans_carte_prend_le_processeur_et_sur_un_petit_pc_le_classique() {
        val s = skimmerEssai(false)
        s.actif = true; s.json()
        assertEquals("cpu", s.moteurJson().getString("utilise")); assertTrue(s.reglages.neurones); assertEquals("cpu", s.reglages.materielIa)
        val p = skimmerEssai(false, 2)
        p.actif = true; p.json()
        assertEquals("classique", p.moteurJson().getString("utilise")); assertFalse(p.reglages.neurones)
    }

    @Test fun gpu_demande_sans_carte_se_replie_sur_le_processeur_et_le_dit() {
        val s = skimmerEssai(false)
        s.action("/api/skimmer/reglages", mapOf("ia" to "gpu"))
        val m = s.moteurJson()
        assertEquals("cpu", m.getString("voulu")); assertTrue(m.getBoolean("repli")); assertTrue(m.getString("dit"), m.getString("dit").contains("carte"))
    }

    @Test fun classique_et_aucune() {
        val s = skimmerEssai(true)
        s.action("/api/skimmer/on", mapOf("on" to "1"))
        s.action("/api/skimmer/reglages", mapOf("ia" to "classique"))
        assertFalse(s.reglages.neurones); assertEquals("classique", s.moteurJson().getString("utilise")); assertEquals("coupe", s.reglageIa())
        s.action("/api/skimmer/reglages", mapOf("ia" to "aucune"))
        assertFalse(s.skimmerPermis); assertEquals("aucune", s.moteurJson().getString("utilise"))
        assertEquals(0, s.json().getJSONArray("traces").length())
        s.action("/api/skimmer/reglages", mapOf("ia" to "bidule")); assertEquals("aucune", s.iaReglage)
    }

    @Test fun le_nombre_de_traces_choisi_a_la_main_n_est_plus_ecrase() {
        val s = skimmerEssai(true)
        s.applique(); assertEquals(12, s.reglages.neuronesTraces)
        s.action("/api/skimmer/reglages", mapOf("traces" to "5"))
        s.detecteMateriel = machine(false); s.applique()
        assertEquals(5, s.reglages.neuronesTraces)
    }
}

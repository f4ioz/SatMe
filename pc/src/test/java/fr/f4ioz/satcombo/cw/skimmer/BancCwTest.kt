/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.cw.skimmer

import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * The bench's run, and its guard: the error rates must not rise over those kept in `banc/reference.json`
 * (`BANC_CW_ECRIT=1` rewrites that file from this run). The report (JSON) goes to `build/reports/banc-cw/`;
 * tools/banc-cw/banc_cw.py `rapport` turns it into the Markdown report, with DeepCW as the outside judge.
 */
class BancCwTest {
    private val sortie = File("build/reports/banc-cw").apply { mkdirs() }
    private val ref = File("src/test/resources/fr/f4ioz/satcombo/cw/skimmer/banc/reference.json")

    private fun garde(nom: String, r: JSONObject, tolerance: Double) {
        println("BANC $nom")
        for (d in BancCw.DECODEURS) { val t = r.getJSONObject("totaux").getJSONObject(d); println("  %-18s CER %5.1f %%  WER %5.1f %%  indicatifs %d/%d  faux %d".format(d, 100 * t.getDouble("cer"), 100 * t.getDouble("wer"), t.getInt("appelsTrouves"), t.getInt("appels"), t.getInt("faux"))) }
        val ecrit = System.getenv("BANC_CW_ECRIT") == "1"
        val base = if (ref.isFile) JSONObject(ref.readText()) else JSONObject()
        if (ecrit) { base.put(nom, r.getJSONObject("totaux")); ref.writeText(base.toString(1)); return }
        val b = base.optJSONObject(nom) ?: return
        for (d in BancCw.DECODEURS) {
            val avant = b.optJSONObject(d)?.getDouble("cer") ?: continue
            val apres = r.getJSONObject("totaux").getJSONObject(d).getDouble("cer")
            assertTrue("$nom / $d : CER $apres > $avant + $tolerance", apres <= avant + tolerance)
        }
    }

    /** The same reading, once with the windows cut on a word gap and once as before (the sliding windows): the cut's gain. */
    private fun avantApres(nom: String, clips: List<BancCw.Clip>, modele: ModeleCw): JSONObject {
        val avant = BancCw.passe(clips, modele, "$nom, fenêtres glissantes (avant)") { it.coupeSurEspace = false }
        val apres = BancCw.passe(clips, modele, "$nom, coupe sur espace (après)")
        println("BANC $nom : avant (fenêtres glissantes) puis après (coupe sur espace)")
        for ((t, r) in listOf("avant" to avant, "après" to apres)) for (d in BancCw.DECODEURS.drop(2)) {
            val x = r.getJSONObject("totaux").getJSONObject(d)
            println("  %-6s %-18s CER %5.2f %%  WER %5.2f %%  indicatifs %d/%d  faux %d".format(t, d, 100 * x.getDouble("cer"), 100 * x.getDouble("wer"), x.getInt("appelsTrouves"), x.getInt("appels"), x.getInt("faux")))
        }
        File(sortie, "$nom-avant.json").writeText(avant.toString(1))
        return apres
    }

    @Test fun enregistrements_reels() {
        val clips = BancCw.clipsReels()
        assumeTrue("pas de clips réels dans ${BancCw.dossier()}", clips.isNotEmpty())
        val modele = ModeleCw.embarque() ?: return
        val r = avantApres("reels", clips, modele)
        File(sortie, "reels.json").writeText(r.toString(1))
        garde("reels", r, 0.02)
    }

    @Test fun scenes_synthetiques_longues() {
        val modele = ModeleCw.embarque() ?: return
        val scenes = BancCw.scenes()
        // The scenes' audio too (the real part of the signal, 6 kHz), for the outside judge (tools/banc-cw).
        for (c in scenes) BancCw.ecritWav(File(sortie, "${c.id}.wav"), c.iq)
        val r = avantApres("synthese", scenes, modele)
        File(sortie, "synthese.json").writeText(r.toString(1))
        garde("synthese", r, 0.01)
    }
}

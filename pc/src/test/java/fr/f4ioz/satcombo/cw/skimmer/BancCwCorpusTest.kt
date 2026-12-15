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
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.lang.management.ManagementFactory

/**
 * The neural reader's corrections (lot cwia) on a corpus of real clips: `BANC_CW_MANIF` a folder with a manifeste.json
 * (clips kept out of the repository: other people's QSOs), `BANC_CW_VARIANTES` the variants to read with (comma
 * separated, [VARIANTES]). Writes build/reports/banc-cw/corpus.json: per variant and clip the four texts, the calls the
 * skimmer's check would believe, the CPU time. The scoring (with the reference's uncertain words) is done outside.
 */
class BancCwCorpusTest {
    private val scp: Set<String> by lazy {
        val f = File(System.getenv("BANC_CW_SCP") ?: "")
        if (f.isFile) f.readLines().map { it.trim().uppercase() }.filter { it.isNotEmpty() && !it.startsWith("#") }.toSet() else emptySet()
    }

    private fun faisceau(alpha: Float = 0.2f, beta: Float = 0.25f) = FaisceauCtc(alpha = alpha, beta = beta)

    /**
     * The variants measured. Lot cwia also tried, on the decoder itself, and dropped (no gain on CER and calls
     * together, see RAPPORT-CWIA): an evanescence aid on the features (much worse), the first window's edge trimmed
     * (no effect), the frames resampled toward 20 WPM (within the noise), a call the beam made given back as read.
     */
    private val VARIANTES: Map<String, (DecodeurNeuronal) -> Unit> = mapOf(
        "base" to { _ -> },
        "alpha0" to { d -> d.faisceau = faisceau(alpha = 0f) },
        "alpha0.4" to { d -> d.faisceau = faisceau(alpha = 0.4f) },
        "beta0" to { d -> d.faisceau = faisceau(beta = 0f) },
        "beta0.5" to { d -> d.faisceau = faisceau(beta = 0.5f) },
        "connus" to { d -> val c = ContexteCw(connu = { it in scp }); d.contexte = { c } },
    )

    @Test fun corpus() {
        val dir = System.getenv("BANC_CW_MANIF") ?: return
        val modele = ModeleCw.embarque()
        assumeTrue("pas de modèle", modele != null)
        val m = JSONObject(File(dir, "manifeste.json").readText()).getJSONArray("clips")
        val clips = (0 until m.length()).map { m.getJSONObject(it) }.map { c ->
            val x = BancCw.lisWav(File(dir, c.getString("wav")))
            Triple(c.getString("id"), BancCw.analytique(x), Pair(c.getDouble("hz"), x.size / BancCw.FS.toDouble()))
        }
        val noms = (System.getenv("BANC_CW_VARIANTES") ?: "base").split(',').map { it.trim() }.filter { it.isNotEmpty() }
        val tmx = ManagementFactory.getThreadMXBean()
        BancCw.lis(clips[0].second, clips[0].third.first, modele!!) // warm-up
        val out = JSONObject()
        val modeDefaut = BancCw.modeSuivi
        for (n in noms) {
            // « suivi:<mode> »: the base reader, the note followed another way (BancCw.modeSuivi).
            BancCw.modeSuivi = if (n.startsWith("suivi:")) n.removePrefix("suivi:") else modeDefaut
            val cfg = if (n.startsWith("suivi:")) VARIANTES.getValue("base") else VARIANTES[n] ?: if (n.contains('+')) { d: DecodeurNeuronal -> for (p in n.split('+')) VARIANTES.getValue(p)(d) } else error("variante $n inconnue")
            val o = JSONObject(); var cpu = 0.0; var duree = 0.0
            for ((id, iq, hd) in clips) {
                val t0 = tmx.currentThreadCpuTime
                val l = BancCw.lis(iq, hd.first, modele, config = cfg)
                val c = (tmx.currentThreadCpuTime - t0) / 1e9; cpu += c; duree += hd.second
                val r = JSONObject().put("cpu_s", c).put("duree_s", hd.second)
                for ((k, d) in BancCw.DECODEURS.withIndex()) { r.put(d, BancCw.normalise(l.textes[k])); r.put("valides $d", l.valides.getOrNull(k)?.sorted() ?: emptyList<String>()) }
                o.put(id, r)
            }
            println("CORPUS $n : CPU %.3f s par s d'audio".format(cpu / duree))
            out.put(n, JSONObject().put("clips", o).put("cpu_par_s", cpu / duree))
        }
        BancCw.modeSuivi = modeDefaut
        File("build/reports/banc-cw").apply { mkdirs() }.let { File(it, "corpus.json").writeText(out.toString(1)) }
    }
}

/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.cw.skimmer

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.lang.management.ManagementFactory

/** Bench on any set of clips: reads un manifeste BANC_CW_MANIF (dossier de WAV) et écrit build/reports/banc-cw/derive.json. */
class BancCwDeriveTest {
    @Test fun derive() {
        val d = System.getenv("BANC_CW_MANIF") ?: return
        val modele = ModeleCw.embarque()
        assumeTrue("pas de modèle", modele != null)
        val m = JSONObject(File(d, "manifeste.json").readText()).getJSONArray("clips")
        val clips = ArrayList<BancCw.Clip>(); val cpu = HashMap<String, Double>(); val dur = HashMap<String, Double>()
        for (i in 0 until m.length()) {
            val c = m.getJSONObject(i); val x = BancCw.lisWav(File(d, c.getString("wav")))
            val ap = c.getJSONArray("appels"); val l = (0 until ap.length()).map { ap.getString(it) }
            clips += BancCw.Clip(c.getString("id"), BancCw.analytique(x), c.getDouble("hz"), c.getString("ref"), l, c.optString("source"))
            dur[c.getString("id")] = x.size / 6000.0
        }
        val tmx = ManagementFactory.getThreadMXBean()
        // Chauffe (JIT) sur le premier clip.
        BancCw.lis(clips[0].iq, clips[0].hz, modele!!)
        val r = JSONObject()
        val tot = BancCw.DECODEURS.map { BancCw.Mesure() }
        val cl = JSONObject()
        for (c in clips) {
            val t0 = tmx.currentThreadCpuTime; val w0 = System.nanoTime()
            val l = BancCw.lis(c.iq, c.hz, modele)
            val cp = (tmx.currentThreadCpuTime - t0) / 1e9; val wl = (System.nanoTime() - w0) / 1e9
            val o = JSONObject().put("ref", c.ref).put("source", c.source).put("cpu_s", cp).put("mur_s", wl).put("duree_s", dur[c.id])
            for ((k, n) in BancCw.DECODEURS.withIndex()) {
                val me = BancCw.mesure(l.textes[k], c.ref, c.appels); tot[k].ajoute(me)
                o.put(n, BancCw.normalise(l.textes[k])); o.put("mesure $n", me.json())
            }
            cl.put(c.id, o)
        }
        val t = JSONObject(); for ((k, n) in BancCw.DECODEURS.withIndex()) t.put(n, tot[k].json())
        r.put("decodeurs", JSONArray(BancCw.DECODEURS)).put("clips", cl).put("totaux", t)
        File("build/reports/banc-cw").apply { mkdirs() }.let { File(it, "derive.json").writeText(r.toString(1)) }
    }
}

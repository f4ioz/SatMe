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
import org.junit.Test
import java.io.File
import java.lang.management.ManagementFactory
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The **large CW bench**: made-up QSOs of every kind (10 to 40 WPM, a keyer or a hand, noise, fading, drift, a neighbour,
 * callsigns of every continent) read by the four readers, in two sets with disjoint seeds: « reglage » (what is tuned on)
 * and « validation » (looked at only at the end). `BANC_CW_JEU` = reglage | validation | les deux (default).
 * Writes build/reports/banc-cw/grand-<jeu>.json: per scene the texts and measures, the totals, the CPU time.
 */
class BancCwGrandTest {
    private val appels = listOf("F4IOZ", "F6DWG", "DL1ABC", "OK2ZC", "G3XYZ", "I2ABC", "EA4XYZ", "SP5ABC", "PA3DEF", "ON4ABC", "HB9XYZ", "OE1ABC",
        "ES4RM", "K2MO", "W1AW", "N6TR", "VE3XYZ", "JA1ABC", "BG7XYZ", "VK2ABC", "ZL1ABC", "PY2XYZ", "LU1ABC", "ZS6ABC", "EA8ABC", "UA3DEF",
        "RA9XYZ", "UR5ABC", "YO3ABC", "LZ1ABC", "SM5ABC", "OH2ABC", "LA1ABC", "OZ1ABC", "HA5ABC", "OM3ABC", "S52ABC", "9A1ABC", "TA1ABC", "4X1ABC",
        "A71ABC", "VU2ABC", "HL1ABC", "BV2ABC", "DU1ABC", "9M2ABC", "XE1ABC", "CE3ABC", "HK3ABC", "YV5ABC", "CX2ABC", "5B4ABC", "SV1ABC", "CT1ABC",
        "TF3ABC", "EI2ABC", "GM3ABC", "KH6ABC", "VA3XYZ", "AB1CD")

    private fun phrase(a: java.util.Random): Pair<String, List<String>> {
        fun c() = appels[a.nextInt(appels.size)]
        val x = c(); val y = c()
        val t = when (a.nextInt(6)) {
            0 -> "CQ CQ DE $x $x K"; 1 -> "CQ DE $x $x K"; 2 -> "$y DE $x UR 5NN 5NN K"
            3 -> "$x DE $y R 5NN TU 73 SK"; 4 -> "$y DE $x TU 73 E E"; else -> "$x DE $y R R 73 SK"
        }
        return t to t.split(' ').filter { it in appels }
    }

    internal class Scene(val id: String, val iq: FloatArray, val ref: String, val appels: List<String>, val duree: Double)

    private fun texte(a: java.util.Random, dureeS: Double, wpm: Double): Triple<String, List<String>, Double> {
        val mots = ArrayList<String>(); val ap = ArrayList<String>(); var t = 0.0
        while (t < dureeS) { val (p, c) = phrase(a); mots += p.split(' '); ap += c; t += p.length * 6.5 * 1.2 / wpm + 1.0 }
        return Triple(mots.joinToString(" "), ap.distinct(), t)
    }

    internal fun scene(graine: Long, profond: Boolean = false): Scene {
        val a = java.util.Random(graine * -7046029254386353131L + 12345L).also { repeat(4) { _ -> it.nextDouble() } }
        val wpm0 = 10 + 30 * a.nextDouble()
        val wpm = if (profond) 18 + 8 * (wpm0 - 10) / 30 else wpm0
        val main = listOf(0.0, 0.05, 0.12, 0.2)[a.nextInt(4)]
        val snr = listOf(-2.0, 0.0, 3.0, 6.0, 10.0)[a.nextInt(5)].let { if (profond) 16.0 else it }
        val qsb = a.nextInt(3) == 0 || profond
        val derive = if (a.nextInt(4) == 0) (if (a.nextBoolean()) 3.0 else -3.0) else 0.0
        val voisin = a.nextInt(3) == 0
        val synth = SyntheseCw(wpm, main = main, ratioTrait = if (main > 0) 3.0 + 0.6 * a.nextDouble() else 3.0, espacement = listOf(1.0, 1.0, 1.0, 1.4, 1.8)[a.nextInt(5)],
            espacementMot = if (main > 0) 0.75 + 0.25 * a.nextDouble() else 1.0, graine = graine + 1)
        val (txt, ap, _) = texte(a, 24.0, wpm)
        val el = synth.elements(txt)
        val env = SyntheseCw.enveloppe(el, BancCw.FS, silenceAvantMs = 800.0, silenceApresMs = 2000.0)
        val n = env.size
        // the neighbour: another speed and text, 200 Hz away, 6 dB weaker
        val envV = if (voisin) { val s2 = SyntheseCw(10 + 30 * a.nextDouble(), main = 0.1, graine = graine + 5)
            val e = s2.elements(texte(java.util.Random(graine + 9), 30.0, 20.0).first); SyntheseCw.enveloppe(e, BancCw.FS, silenceAvantMs = 300.0, silenceApresMs = 0.0) } else null
        val fs = BancCw.FS
        val sigma = sqrt(fs / (2.0 * 2500.0) / Math.pow(10.0, snr / 10.0))
        val alea = java.util.Random(graine + 2)
        val x = FloatArray(2 * n)
        var ph = alea.nextDouble() * 2 * PI; var ph2 = 0.0
        val qHz = if (profond) 0.12 + 0.6 * a.nextDouble() else 0.05 + 0.1 * a.nextDouble()
        val profDb = if (profond) (if (graine % 2 == 0L) 18.0 else 24.0) else 9.0
        val f0 = 700.0
        for (i in 0 until n) {
            val tt = i.toDouble() / fs
            val g = if (qsb) Math.pow(10.0, -profDb / 20 * (0.5 - 0.5 * cos(2 * PI * qHz * tt))) else 1.0
            val am = env[i] * g
            var re = am * cos(ph); var im = am * sin(ph)
            if (envV != null && i < envV.size) { val b = 0.5 * envV[i]; re += b * cos(ph2); im += b * sin(ph2) }
            x[2 * i] = (re + sigma * alea.nextGaussian()).toFloat(); x[2 * i + 1] = (im + sigma * alea.nextGaussian()).toFloat()
            ph += 2 * PI * (f0 + derive * tt) / fs; ph2 += 2 * PI * (f0 + 200.0) / fs
        }
        val id = "g%d-%dwpm-%ddB-m%.2f-e%.1f%s%s%s".format(graine, wpm.toInt(), snr.toInt(), main, synth.espacement, if (qsb) "-qsb" else "", if (derive != 0.0) "-derive" else "", if (voisin) "-voisin" else "")
        return Scene(id, x, txt, ap, n.toDouble() / fs)
    }

    private fun jeu(nom: String, graines: List<Long>, modele: ModeleCw?): JSONObject {
        val tmx = ManagementFactory.getThreadMXBean()
        val tot = BancCw.DECODEURS.map { BancCw.Mesure() }
        val cl = JSONObject(); val cpus = ArrayList<Double>()
        for (g in graines) {
            val s = scene(g)
            val t0 = tmx.currentThreadCpuTime
            val l = BancCw.lis(s.iq, 700.0, modele ?: return JSONObject())
            val cpu = (tmx.currentThreadCpuTime - t0) / 1e9 / s.duree; cpus += cpu
            val o = JSONObject().put("ref", s.ref).put("cpu_par_s", cpu)
            for ((k, d) in BancCw.DECODEURS.withIndex()) { val m = BancCw.mesure(l.textes[k], s.ref, s.appels, l.valides.getOrNull(k)); tot[k].ajoute(m); o.put(d, BancCw.normalise(l.textes[k])); o.put("mesure $d", m.json()) }
            cl.put(s.id, o)
        }
        val t = JSONObject(); for ((k, d) in BancCw.DECODEURS.withIndex()) t.put(d, tot[k].json())
        cpus.sort()
        println("GRAND $nom : ${graines.size} scènes ; CPU/s médiane %.3f pire %.3f".format(cpus[cpus.size / 2], cpus.last()))
        for (d in BancCw.DECODEURS) { val x = t.getJSONObject(d); println("  %-18s CER %5.1f %%  WER %5.1f %%  indicatifs %d/%d  faux %d  | valides %d  faux valides %d".format(d, 100 * x.getDouble("cer"), 100 * x.getDouble("wer"), x.getInt("appelsTrouves"), x.getInt("appels"), x.getInt("faux"), x.getInt("valides"), x.getInt("fauxValides"))) }
        return JSONObject().put("jeu", nom).put("clips", cl).put("totaux", t).put("cpu_mediane", cpus[cpus.size / 2]).put("cpu_pire", cpus.last())
    }

    @Test fun mesure() {
        val choix = System.getenv("BANC_CW_JEU") ?: "les deux"
        val modele = ModeleCw.embarque()
        val sortie = File("build/reports/banc-cw").apply { mkdirs() }
        val n = (System.getenv("BANC_CW_N") ?: "40").toInt()
        BancCw.lis(scene(1).iq, 700.0, modele ?: return) // warm-up
        if (choix != "validation") File(sortie, "grand-reglage.json").writeText(jeu("reglage", (0 until n).map { 1000L + 13 * it }, modele).toString(1))
        if (choix != "reglage") File(sortie, "grand-validation.json").writeText(jeu("validation", (0 until n).map { 70000L + 17 * it }, modele).toString(1))
    }
}

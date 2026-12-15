/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo

import fr.f4ioz.satcombo.domain.Ft8Decodeur
import fr.f4ioz.satcombo.domain.Ft8Onde
import fr.f4ioz.satcombo.domain.Ft8Signal
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.Random

/**
 * The bench of « answer a CQ sooner » (FT4 through a satellite). Only run when `FT4_APPEL_BANC` names a folder of kept slots
 * (`ft8-tranches/`); `FT4_APPEL_FILTRE` is the start of the names read (« 20261213_08 »), `FT4_APPEL_SORTIE` a file for the result.
 *
 * 1. The early decode: each real slot read again cut at 5.8, 6.0, 6.2 and 6.4 s, against the whole slot and against what the
 *    station decoded live: how many messages are on the screen before the slot ends, and what the pass costs.
 * 2. The late start: a message made to start 1.3 to 2.3 s into its slot, in noise, read from the first 6.05 s only (a receiver that
 *    stops listening there) and from the whole slot.
 *
 * Read on 13/12/2026 (RS-44's pass of 08:30 UTC, 150 slots with decodes, 523 messages live): the same quick pass reads 324 messages in
 * the whole slot, 304 cut at 5.8 s, 316 at 6.0 s, 321 at 6.2 s, 324 at 6.4 s, none false, 140 to 160 ms a slot: hence 6.2 s. A message
 * that starts 1.3 s or later into its slot is never read from the first 6.05 s (0/10 at −6 and −12 dB: its end is cut), always from the
 * whole slot up to 2.3 s (10/10): a later start is only safe with receivers that read the whole slot, so the bound stays at 1.3 s.
 */
class Ft4AppelBancTest {

    private fun litWav(f: File): Pair<FloatArray, Int>? {
        val b = f.readBytes()
        if (b.size < 44 || String(b, 0, 4) != "RIFF") return null
        fun u16(i: Int) = (b[i].toInt() and 0xff) or ((b[i + 1].toInt() and 0xff) shl 8)
        fun u32(i: Int) = u16(i) or (u16(i + 2) shl 16)
        var i = 12; var cadence = 0
        while (i + 8 <= b.size) {
            val id = String(b, i, 4); val n = u32(i + 4)
            if (id == "fmt ") cadence = u32(i + 12)
            if (id == "data") {
                val nb = minOf(n, b.size - i - 8) / 2
                return FloatArray(nb) { k -> (u16(i + 8 + k * 2).toShort() / 32768f) } to cadence
            }
            i += 8 + n + (n and 1)
        }
        return null
    }

    @Test
    fun banc() {
        val dossier = System.getenv("FT4_APPEL_BANC")?.let(::File)
        assumeTrue("FT4_APPEL_BANC non défini : banc sauté", dossier != null && dossier.isDirectory)
        val filtre = System.getenv("FT4_APPEL_FILTRE") ?: ""
        val s = StringBuilder()
        val mode = Ft8Signal.FT4
        val p = Ft8Decodeur.Profondeur.NORMALE

        // ---- 1. the early decode on real slots
        val coupes = listOf(5.8, 6.0, 6.2, 6.4)
        val vus = IntArray(coupes.size); val faux = IntArray(coupes.size); val ms = LongArray(coupes.size)
        var tranches = 0; var direct = 0; var entier = 0; var msEntier = 0L
        val jsons = dossier!!.listFiles { f -> f.name.startsWith(filtre) && f.name.endsWith("_FT4.json") }!!.sortedBy { it.name }
        for (j in jsons) {
            val o = JSONObject(j.readText())
            val avant = o.optJSONArray("decodes")?.let { a -> (0 until a.length()).map { a.getJSONObject(it).getString("texte") } }.orEmpty().toSet()
            if (avant.isEmpty()) continue
            val (audio, cadence) = litWav(File(dossier, j.name.removeSuffix(".json") + ".wav")) ?: continue
            tranches++; direct += avant.size
            val t0 = System.nanoTime()
            val tout = Ft8Decodeur.decode(audio, cadence.toDouble(), mode, profondeur = p).map { it.message.brut }.toSet()
            msEntier += (System.nanoTime() - t0) / 1_000_000
            entier += tout.size
            val reference = avant + tout
            for ((k, c) in coupes.withIndex()) {
                val n = minOf(audio.size, (c * cadence).toInt())
                val t1 = System.nanoTime()
                val tot = Ft8Decodeur.decode(audio.copyOf(n), cadence.toDouble(), mode, profondeur = p).map { it.message.brut }.toSet()
                ms[k] += (System.nanoTime() - t1) / 1_000_000
                vus[k] += tot.count { it in reference }; faux[k] += tot.count { it !in reference }
            }
        }
        s.append("Décodage anticipé, $tranches tranches FT4 avec décodage ($filtre) : $direct messages en direct, $entier relus tranche entière (${if (tranches > 0) msEntier / tranches else 0} ms/tranche)\n")
        for ((k, c) in coupes.withIndex())
            s.append("  coupe à %.1f s : %d messages vus (%.1f %% du direct), %d hors référence, %d ms/tranche\n".format(c, vus[k], if (direct > 0) 100.0 * vus[k] / direct else 0.0, faux[k], if (tranches > 0) ms[k] / tranches else 0))

        // ---- 2. the late start, synthetic
        val cadence = 12_000
        val tons = Ft8Onde.tons("F0GOW F4IOZ JN18", true)!!
        s.append("Départ tardif (message synthétique, 10 essais par case ; lu sur 6,05 s puis sur 7,5 s) :\n")
        for (snr in listOf(-6, -12, -16)) {
            for (depart in listOf(0.5, 1.3, 1.5, 1.7, 1.9, 2.1, 2.3)) {
                var court = 0; var entierOk = 0
                for (essai in 0 until 10) {
                    val r = Random(1000L * essai + (depart * 100).toLong() - snr)
                    val amp = 0.05
                    // SNR in 2500 Hz: the noise's variance spread over the 6 kHz the rate carries.
                    val sigma = Math.sqrt((amp * amp / 2) / Math.pow(10.0, snr / 10.0) * (cadence / 2.0) / 2500.0)
                    val a = FloatArray((7.5 * cadence).toInt()) { (r.nextGaussian() * sigma).toFloat() }
                    val onde = Ft8Onde.onde(tons, mode, 1500.0, cadence.toDouble(), amp)
                    val i0 = (depart * cadence).toInt()
                    for (i in onde.indices) if (i0 + i < a.size) a[i0 + i] += onde[i]
                    if (Ft8Decodeur.decode(a.copyOf((6.048 * cadence).toInt()), cadence.toDouble(), mode, profondeur = p).any { it.message.brut == "F0GOW F4IOZ JN18" }) court++
                    if (Ft8Decodeur.decode(a, cadence.toDouble(), mode, profondeur = p).any { it.message.brut == "F0GOW F4IOZ JN18" }) entierOk++
                }
                s.append("  %+d dB, départ %.1f s : %d/10 sur 6,05 s, %d/10 sur la tranche\n".format(snr, depart, court, entierOk))
            }
        }
        println(s)
        System.getenv("FT4_APPEL_SORTIE")?.let { File(it).writeText(s.toString()) }
    }
}

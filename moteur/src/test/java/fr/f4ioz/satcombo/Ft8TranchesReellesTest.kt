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
import fr.f4ioz.satcombo.domain.Ft8Signal
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * Real periods: the slots a station kept (`ft8-tranches/`, a WAV and a JSON of what was decoded then, per period).
 * Only run when `FT8_TRANCHES` names that folder (`FT8_TRANCHES_NB`: how many of each mode, spread over the folder).
 *
 * The truth is not known on the air; what stands in for it: a decode is **confirmed** when the decoder of the time
 * read it too, **plausible** when every callsign in it was heard in another period of the folder, **suspect**
 * otherwise (a false decode, most likely).
 */
class Ft8TranchesReellesTest {

    class Wav(val audio: FloatArray, val cadence: Int)

    private fun litWav(f: File): Wav? {
        val b = f.readBytes()
        if (b.size < 44 || String(b, 0, 4) != "RIFF") return null
        fun u16(i: Int) = (b[i].toInt() and 0xff) or ((b[i + 1].toInt() and 0xff) shl 8)
        fun u32(i: Int) = u16(i) or (u16(i + 2) shl 16)
        var i = 12; var cadence = 0; var bits = 16; var canaux = 1
        while (i + 8 <= b.size) {
            val id = String(b, i, 4); val n = u32(i + 4)
            if (id == "fmt ") { canaux = u16(i + 10); cadence = u32(i + 12); bits = u16(i + 22) }
            if (id == "data") {
                if (bits != 16) return null
                val nb = minOf(n, b.size - i - 8) / 2 / canaux
                return Wav(FloatArray(nb) { k -> (u16(i + 8 + k * 2 * canaux).toShort() / 32768f) }, cadence)
            }
            i += 8 + n + (n and 1)
        }
        return null
    }

    data class Tranche(val wav: File, val debut: Long, val mode: Ft8Signal.Mode, val avant: Set<String>)

    /** The callsigns of a decoded text (tokens, hashes and grids left out). */
    private fun indicatifs(texte: String): List<String> = texte.split(" ").filter {
        it.length >= 3 && it.any(Char::isDigit) && it.any(Char::isLetter) && !it.startsWith("<") &&
            !Regex("[A-R]{2}[0-9]{2}").matches(it) && !Regex("R?[+-][0-9]{2}").matches(it)
    }

    data class Bilan(var tranches: Int = 0, var decodes: Int = 0, var confirmes: Int = 0, var plausibles: Int = 0,
                     var suspects: MutableList<String> = ArrayList(), var ap: Int = 0, var ms: Long = 0, var pire: Long = 0, var anciens: Int = 0)

    /** What a station would know before [debut]: the callsigns of the last two hours' decodes, and their grids. */
    private fun connus(chrono: List<Pair<Long, List<String>>>, debut: Long): Ft8Decodeur.Connus {
        val ind = LinkedHashSet<String>(); val carres = HashMap<String, String>()
        for ((t, textes) in chrono) {
            if (t >= debut) break
            if (debut - t > 2 * 3_600_000L) continue
            for (x in textes) {
                ind += indicatifs(x)
                val m = x.split(" ")
                if (m.size == 3 && Regex("[A-R]{2}[0-9]{2}").matches(m[2])) carres[m[1]] = m[2]
            }
        }
        return Ft8Decodeur.Connus(ind.toList().takeLast(400), null, carres)
    }

    @Test
    fun les_tranches_reelles() {
        val dossier = System.getenv("FT8_TRANCHES")?.let(::File)
        assumeTrue("FT8_TRANCHES non défini : banc réel sauté", dossier != null && dossier.isDirectory)
        val nb = System.getenv("FT8_TRANCHES_NB")?.toIntOrNull() ?: 150
        val jsons = dossier!!.listFiles { f -> f.name.endsWith(".json") }!!.sortedBy { it.name }
        // Every period's decodes of the time, by name; every callsign and in which periods it was heard.
        val anciens = HashMap<String, Pair<Long, List<String>>>()
        val ouVu = HashMap<String, MutableList<Long>>()
        for (j in jsons) runCatching {
            val o = JSONObject(j.readText())
            val textes = o.optJSONArray("decodes")?.let { a -> (0 until a.length()).map { a.getJSONObject(it).getString("texte") } }.orEmpty()
            val debut = o.getLong("debut")
            anciens[j.name.removeSuffix(".json")] = debut to textes
            for (t in textes) for (c in indicatifs(t)) ouVu.getOrPut(c) { ArrayList() } += debut
        }
        val chrono = anciens.values.sortedBy { it.first }
        val texte = StringBuilder("\nTranches réelles (${dossier.path}) :\n")
        for (nomMode in listOf("FT8", "FT4")) {
            val mode = if (nomMode == "FT4") Ft8Signal.FT4 else Ft8Signal.FT8
            val wavs = dossier.listFiles { f -> f.name.endsWith("_$nomMode.wav") }!!.sortedBy { it.name }
            if (wavs.isEmpty()) continue
            val pas = maxOf(1, wavs.size / nb)
            val choix = wavs.filterIndexed { i, _ -> i % pas == 0 }.take(nb)
            for (terrestre in listOf(false, true)) {
                val p = Ft8Decodeur.Profondeur.NORMALE
                val b = Bilan()
                for (w in choix) {
                    val cle = w.name.removeSuffix(".wav")
                    val (debut, avant) = anciens[cle] ?: continue
                    val wav = litWav(w) ?: continue
                    val t0 = System.nanoTime()
                    val r = if (!terrestre) Ft8Decodeur.decode(wav.audio, wav.cadence.toDouble(), mode, profondeur = p)
                        else Ft8Decodeur.decode(wav.audio, wav.cadence.toDouble(), mode, profondeur = p, bords = true,
                            connus = connus(chrono, debut))
                    val ms = (System.nanoTime() - t0) / 1_000_000
                    b.tranches++; b.ms += ms; b.pire = maxOf(b.pire, ms); b.anciens += avant.size
                    for (d in r) {
                        b.decodes++
                        if (d.ap) b.ap++
                        val t = d.message.brut
                        when {
                            t in avant -> b.confirmes++
                            indicatifs(t).all { c -> ouVu[c].orEmpty().any { it != debut } } -> b.plausibles++
                            else -> b.suspects += t
                        }
                    }
                }
                texte.append("%s %-8s %-10s %4d tranches : %5d décodés (%d avant), confirmés %d, plausibles %d, suspects %d, AP %d, %d ms (pire %d ms)\n".format(
                    nomMode, p.name, if (terrestre) "terrestre" else "sans", b.tranches, b.decodes, b.anciens, b.confirmes, b.plausibles, b.suspects.size, b.ap, b.ms, b.pire))
                if (b.suspects.isNotEmpty()) texte.append("   suspects : ${b.suspects.take(20).joinToString(" | ")}\n")
            }
        }
        println(texte)
    }
}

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
 * The a priori (a guessed partner) on real slots: a station's kept FT4 slots (`ft8-tranches/`), split in two windows.
 *
 * - **noise**: no satellite above the horizon, nothing on the air: every decode there is false. Each slot is read with the
 *   guess of several partners (the callsigns of the pass, reports exchanged, their grid, their last frequency);
 * - **pass**: the slots of a pass, each read with the partner of the time (the station we transmitted to in the last slots,
 *   else the last one that called us), against what was decoded then.
 *
 * Only run when `FT4_FAUX_AP` names the folder; `FT4_FAUX_AP_JOUR` (yyyyMMdd), `FT4_FAUX_AP_BRUIT` and `FT4_FAUX_AP_PASSAGE`
 * (HHmmss-HHmmss, UTC) choose the windows, `FT4_FAUX_AP_TX` the transmit journal of the day, `FT4_FAUX_AP_PROF` the depth.
 * The numbers are printed: a bench, not a floor.
 */
class Ft4FauxApBancTest {

    private class Wav(val audio: FloatArray, val cadence: Int)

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

    private class Tranche(val nom: String, val debut: Long, val wav: File, val lus: List<JSONObject>)

    private fun hms(t: Long) = java.time.Instant.ofEpochMilli(t).atZone(java.time.ZoneOffset.UTC).toLocalTime().toString()

    /** The slot's audio as the listening gives it: the end of the slot before in front ([Ft8Decodeur.AVANT_FT4_SAT_S]). */
    private fun audio(tr: Tranche, parDebut: Map<Long, Tranche>): Triple<FloatArray, Int, Double>? {
        val w = litWav(tr.wav) ?: return null
        val avant = parDebut[tr.debut - 7_500L]?.let { litWav(it.wav) }
        val n = (Ft8Decodeur.AVANT_FT4_SAT_S * w.cadence).toInt()
        if (avant == null || avant.cadence != w.cadence || avant.audio.size < n) return Triple(w.audio, w.cadence, 0.0)
        return Triple(avant.audio.copyOfRange(avant.audio.size - n, avant.audio.size) + w.audio, w.cadence, n.toDouble() / w.cadence)
    }

    @Test
    fun le_devine_sur_le_bruit_et_pendant_le_passage() {
        val dossier = System.getenv("FT4_FAUX_AP")?.let(::File)
        assumeTrue("FT4_FAUX_AP non défini : banc sauté", dossier != null && dossier.isDirectory)
        val jour = System.getenv("FT4_FAUX_AP_JOUR") ?: "20261213"
        fun fenetre(v: String): Pair<String, String> = v.split("-").let { it[0] to it[1] }
        val bruit = fenetre(System.getenv("FT4_FAUX_AP_BRUIT") ?: "090000-102000")
        val passage = fenetre(System.getenv("FT4_FAUX_AP_PASSAGE") ?: "082900-084915")
        val prof = when (System.getenv("FT4_FAUX_AP_PROF")) { "NORMALE" -> Ft8Decodeur.Profondeur.NORMALE; else -> Ft8Decodeur.Profondeur.PROFONDE }
        val mode = Ft8Signal.FT4
        val toutes = dossier!!.listFiles { f -> f.name.startsWith(jour + "_") && f.name.endsWith("_FT4.json") }!!.sortedBy { it.name }.mapNotNull { j ->
            val o = runCatching { JSONObject(j.readText()) }.getOrNull() ?: return@mapNotNull null
            val wav = File(j.path.removeSuffix(".json") + ".wav").takeIf { it.isFile } ?: return@mapNotNull null
            val l = o.optJSONArray("decodes")?.let { a -> (0 until a.length()).map { a.getJSONObject(it) } }.orEmpty()
            Tranche(j.name.removeSuffix("_FT4.json"), o.getLong("debut"), wav, l)
        }
        val parDebut = toutes.associateBy { it.debut }
        fun dans(tr: Tranche, f: Pair<String, String>): Boolean { val h = tr.nom.substringAfter('_'); return h >= f.first && h < f.second }
        val duPassage = toutes.filter { dans(it, passage) }
        val duBruit = toutes.filter { dans(it, bruit) }
        val moi = System.getenv("FT4_FAUX_AP_MOI") ?: "F4IOZ"

        // The partners of the pass: their grid and their last frequency read by the code alone.
        val carres = HashMap<String, String>(); val frequences = HashMap<String, Double>()
        for (tr in duPassage) for (d in tr.lus) {
            if (d.optBoolean("ap")) continue
            val m = d.getString("texte").split(" ")
            val de = if (m[0] == "CQ") m.getOrNull(1) else m.getOrNull(1)
            if (de == null || de == moi) continue
            if (m.size == 3 && Regex("[A-R]{2}[0-9]{2}").matches(m[2])) carres[de] = m[2]
            frequences[de] = d.getDouble("frequenceHz")
        }
        // The transmit journal: who we worked, slot by slot.
        val partenaireTx = java.util.TreeMap<Long, String>()
        System.getenv("FT4_FAUX_AP_TX")?.let(::File)?.takeIf { it.isFile }?.readLines()?.forEach { ligne ->
            val c = ligne.split("\t")
            if (c.size > 5 && c[0] == "TX" && c[5].isNotBlank()) c[1].toLongOrNull()?.let { partenaireTx[it] = c[5] }
        }

        val sondes = ArrayList<Ft8Decodeur.SondeAp>()
        Ft8Decodeur.sondeAp = { synchronized(sondes) { sondes += it } }
        fun sonde(d: Ft8Decodeur.Decode): String = synchronized(sondes) {
            sondes.lastOrNull { it.texte == d.message.brut && Math.abs(it.frequenceHz - d.frequenceHz) < 1.0 }
        }?.let { " [accord %.2f, suivant %.2f, bits %.2f%s]".format(it.accord, it.second, it.durs, if (it.porteuse) ", porteuse" else "") } ?: ""
        val texte = StringBuilder("\nBanc du devin (a priori), $jour, profondeur ${prof.name} :\n")

        // --- noise: everything decoded is false ---
        val devines = (listOf("HG1DBQ") + frequences.keys.filter { it != "HG1DBQ" && it in carres }.sorted()).take(10)
        var lectures = 0; var faux = 0; var fauxSansFreq = 0
        val fauxListe = ArrayList<String>()
        val t0 = System.nanoTime()
        for (tr in duBruit) {
            val (a, c, avantS) = audio(tr, parDebut) ?: continue
            for (lui in devines) {
                val ap = Ft8Decodeur.Apriori(moi, lui, true, carres[lui], frequences[lui])
                val r = Ft8Decodeur.decode(a.copyOfRange((avantS * c).toInt(), a.size), c.toDouble(), mode, profondeur = prof, apriori = ap, avantS = 0.0)
                lectures++
                for (d in r) {
                    if (d.ap) faux++ else fauxSansFreq++
                    fauxListe += "%s %s %4.0f Hz dt %.1f %d dB%s (devin %s à %s Hz)".format(hms(tr.debut), d.message.brut, d.frequenceHz, d.instantS, d.rapportDb,
                        if (d.ap) " ap" + sonde(d) else "", lui, frequences[lui]?.let { "%.0f".format(it) } ?: "?")
                }
            }
        }
        texte.append("BRUIT %d tranches × %d partenaires devinés (%s) = %d lectures : %d faux a priori, %d faux du code seul, %d s\n".format(
            duBruit.size, devines.size, devines.joinToString(","), lectures, faux, fauxSansFreq, (System.nanoTime() - t0) / 1_000_000_000))
        fauxListe.forEach { texte.append("   faux : $it\n") }

        // --- the pass: the partner of the time ---
        var avant = 0; var avantAp = 0; var lus = 0; var lusAp = 0; var retrouves = 0
        val apListe = ArrayList<String>(); val perdus = ArrayList<String>()
        for (tr in duPassage) {
            val (a, c, avantS) = audio(tr, parDebut) ?: continue
            // The contact SatMe was in (transmitted to in the last four slots), else the last station that called us (3 min).
            val tx = partenaireTx.floorEntry(tr.debut - 1)?.takeIf { tr.debut - it.key <= 4 * 7_500L }?.value
            val appelant = if (tx != null) null else toutes.asSequence().filter { it.debut < tr.debut && tr.debut - it.debut < 180_000L }
                .sortedByDescending { it.debut }.flatMap { it.lus.asSequence() }.filter { !it.optBoolean("ap") }
                .map { it.getString("texte").split(" ") }.firstOrNull { it.size >= 2 && it[0] == moi }?.get(1)
            val lui = tx ?: appelant
            val ap = lui?.let { Ft8Decodeur.Apriori(moi, it, true, carres[it], frequences[it]) }
            val r = Ft8Decodeur.decode(a.copyOfRange((avantS * c).toInt(), a.size), c.toDouble(), mode, profondeur = prof, apriori = ap, avantS = 0.0)
            avant += tr.lus.size; avantAp += tr.lus.count { it.optBoolean("ap") }
            lus += r.size; lusAp += r.count { it.ap }
            val anciens = tr.lus.filter { !it.optBoolean("ap") }.map { it.getString("texte") }
            retrouves += anciens.count { x -> r.any { it.message.brut == x } }
            anciens.filter { x -> r.none { it.message.brut == x } }.forEach { perdus += hms(tr.debut) + " " + it }
            for (d in r.filter { it.ap }) apListe += "%s %s %4.0f Hz dt %.1f %d dB (devin %s, sa fréquence %s)".format(
                hms(tr.debut), d.message.brut, d.frequenceHz, d.instantS, d.rapportDb, lui, lui?.let { frequences[it] }?.let { "%.0f".format(it) } ?: "?") + sonde(d)
            for (x in tr.lus.filter { it.optBoolean("ap") }) apListe += "%s %s %4.0f Hz (a priori de l'époque)".format(hms(tr.debut), x.getString("texte"), x.getDouble("frequenceHz"))
        }
        texte.append("PASSAGE %d tranches : à l'époque %d décodés dont %d a priori ; relus %d dont %d a priori ; %d des %d lus par le code seul retrouvés\n".format(
            duPassage.size, avant, avantAp, lus, lusAp, retrouves, avant - avantAp))
        apListe.forEach { texte.append("   a priori : $it\n") }
        texte.append("   non retrouvés (le code seul, relecture sans le son exact de l'époque) : ${perdus.size}\n")
        Ft8Decodeur.sondeAp = null
        println(texte)
    }
}

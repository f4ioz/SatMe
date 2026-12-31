/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.audio.BilanEnregistrement
import fr.f4ioz.satcombo.sstv.EnregContinu
import fr.f4ioz.satcombo.sstv.SstvMeta
import fr.f4ioz.satcombo.sstv.TopsSstv
import fr.f4ioz.satcombo.sstv.ZonesSstvPerdues
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * « SSTV non décodée ? »: where a recording holds the sync pulses of a picture that came out nowhere
 * ([ZonesSstvPerdues]). The pulses are looked for once, in the background at the lowest priority and never during a
 * pass, and kept beside the recording (« .tops »); the zones are worked out from them and from the pictures decoded
 * since, so a picture decoded again from a zone clears its mark. Receive only: nothing here transmits.
 */
class ZonesEnregPc(
    private val son: SonStation,
    /** True while a pass is under way: the search waits. */
    private val occupe: () -> Boolean = { false },
) {
    private val enCours = ConcurrentHashMap<String, Boolean>()
    private val executeur = Executors.newSingleThreadExecutor { r -> Thread(r, "satme-sstv-tops").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } }

    private fun fichierTops(f: File) = File(f.parentFile, f.name.substringBeforeLast('.') + ".tops")

    /** The pulses kept beside [f] when they are of its present length; null otherwise. */
    fun tops(f: File): List<TopsSstv.Top>? = runCatching {
        val t = fichierTops(f).takeIf { it.isFile }?.readLines() ?: return null
        if (t.firstOrNull() != ENTETE + f.length()) return null
        t.drop(1).filter { it.isNotBlank() }.map { l -> l.split('\t').let { TopsSstv.Top(it[0].toLong(), it[1].toDouble()) } }
    }.getOrNull()

    /** True while [f] is the one being written (its pulses are not looked for yet). */
    private fun ouvert(f: File) = f.name in son.continusOuverts() || f.name == son.etat.value.enregistrement

    /** Starts the search for [f]'s pulses when they are not kept (once at a time, one file after another). */
    fun demande(f: File) {
        if (!f.isFile || ouvert(f) || tops(f) != null) return
        if (enCours.putIfAbsent(f.name, true) != null) return
        executeur.execute {
            try {
                while (occupe()) Thread.sleep(15_000L)
                val longueur = f.length()
                val m = arrayOfNulls<TopsSstv>(1)
                JournalPc.decodeur.decode(f) { pcm, n, rate -> (m[0] ?: TopsSstv(rate).also { m[0] = it }).ajoute(pcm, n); true }
                val l = m[0]?.tops ?: emptyList()
                val tmp = File(f.parentFile, fichierTops(f).name + ".tmp")
                tmp.writeText(ENTETE + longueur + "\n" + l.joinToString("\n") { "${it.finMs}\t${"%.1f".format(java.util.Locale.ROOT, it.dureeMs)}" } + "\n")
                if (!tmp.renameTo(fichierTops(f))) { fichierTops(f).delete(); tmp.renameTo(fichierTops(f)) }
            } catch (_: Throwable) {
            } finally { enCours.remove(f.name) }
        }
    }

    /** When [f] began: the recorder's own millisecond when it is in the name's second or the next, else the name's. */
    fun debut(f: File): Long {
        val nom = SstvMeta.debutEnregistrement(f.name)
        if (nom <= 0L) return nom
        val t = runCatching { BilanEnregistrement.fichierTemps(f).takeIf { it.isFile }?.readText()?.let { BilanEnregistrement.Temps.decode(it) } }.getOrNull()
        return if (t != null && t.debutMs in nom until nom + 2_000L) t.debutMs else nom
    }

    /** The stretches of [f] (ms from its start) with the pulses of a picture and no picture; null while they are not known (the search is asked). */
    fun zones(f: File): List<ZonesSstvPerdues.Zone>? {
        val t = tops(f)
        if (t == null) { demande(f); return null }
        val debut = debut(f).takeIf { it > 0L } ?: return emptyList()
        val duree = JournalPc.dureeWav(f)
        val images = runCatching { son.sstv.imagesToutes() }.getOrDefault(emptyList())
            .filter { it.source != SstvPc.ESSAI && it.timeMs in (debut - 60_000L)..(debut + duree + 60_000L) }
            .map { ZonesSstvPerdues.plageImage(it.timeMs - debut, it.mode) }
        return ZonesSstvPerdues.nonDecodees(t, images)
    }

    /** « Décoder cette zone en SSTV »: the SSTV decoder on the stretch (a few seconds before it, a minute after); null when started, else why not. */
    fun decode(f: File, deMs: Long, aMs: Long): String? {
        if (!f.isFile) return "enregistrement introuvable"
        if (aMs <= deMs) return "zone vide"
        val z = ZonesSstvPerdues.aDecoder(ZonesSstvPerdues.Zone(deMs, aMs, "", 0), JournalPc.dureeWav(f))
        return son.sstv.redecode(f, null, z)
    }

    /** The recordings made in continuous, newest first, with their zones, for the settings' page. */
    fun json(max: Int = 12): JSONObject {
        val noms = EnregContinu.lit(runCatching { son.fichierContinu.readText() }.getOrNull())
        val fichiers = son.enregistrements().filter { it.name in noms }
        val liste = fichiers.take(max).map { f ->
            val z = zones(f)
            JSONObject().put("nom", f.name).put("octets", f.length()).put("debut", debut(f)).put("dureeMs", JournalPc.dureeWav(f))
                .put("enCours", ouvert(f)).put("calcul", z == null && !ouvert(f))
                .put("zones", JSONArray((z ?: emptyList()).map { JSONObject().put("de", it.debutMs).put("a", it.finMs).put("mode", it.mode).put("tops", it.tops) }))
        }
        return JSONObject().put("ok", true).put("enCours", son.continuNom.ifBlank { son.continuQo100Nom })
            .put("secondes", maxOf(son.continuSecondes(), son.continuQo100Secondes()))
            .put("total", fichiers.size).put("octets", fichiers.sumOf { it.length() }).put("fichiers", JSONArray(liste))
    }

    companion object {
        private const val ENTETE = "# SatMe tops SSTV v1 "
    }
}

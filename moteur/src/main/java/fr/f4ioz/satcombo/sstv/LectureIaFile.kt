/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.sstv

import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue

/**
 * The AI's readings, asked one picture at a time, in the background, after
 * the picture is received (never while it is decoded): low priority, paused
 * while [occupe] says so (a pass under way, the processor busy), at most
 * [parHeure] a hour, only the pictures the patterns did not read. The
 * readings are kept in a private file ([fichier]); [LectureIa.Validation]
 * says which are believed. On by itself when Ollama and the model are found
 * ([actif]), unless the owner cut it ([coupe]).
 */
class LectureIaFile(
    private val ia: LectureIa,
    private val charge: (File) -> ClassementGalerie.Pixels?,
    private val fichier: File?,
    private val coupe: () -> Boolean = { false },
    private val pause: PauseIa = PauseIa(),
    private val parHeure: Int = 20,
    private val horloge: () -> Long = System::currentTimeMillis,
    private val pauseOccupeMs: Long = 60_000L,
) {
    /** A reading kept: the slide (0 « inconnu »), of, the series, when it was asked. */
    data class Lue(val diapo: Int, val sur: Int, val serie: Int, val quand: Long)

    private val lues = ConcurrentHashMap<String, Lue>()
    private val file = LinkedBlockingQueue<Pair<String, File>>()
    private val enFile = ConcurrentHashMap.newKeySet<String>()
    private val faits = ArrayList<Long>()
    @Volatile private var fil: Thread? = null
    @Volatile private var etatCache: Pair<Long, LectureIa.Etat>? = null
    @Volatile var enCours: String = ""; private set
    @Volatile var enCoursDepuisMs: Long = 0L; private set

    /** The batch under way (what the thermometer shows): reset when the queue was empty, counted as the pictures are read. */
    private var lotTotal = 0
    private var lotFaits = 0
    private var lotDebutMs = 0L
    private val durees = ArrayList<Long>()

    /** The batch's progress: how many pictures it holds, how many are read, the mean read (s) and the time left (s, -1 unknown). */
    data class Lot(val total: Int, val faits: Int, val moyS: Double, val etaS: Int, val debutMs: Long, val enCoursDepuisMs: Long)

    @Synchronized fun lot(): Lot {
        val moy = if (durees.isEmpty()) 0.0 else durees.average() / 1000.0
        val restent = enFile.size
        return Lot(lotTotal, lotFaits, moy, if (moy > 0 && restent > 0) Math.round(moy * restent).toInt() else -1, lotDebutMs, enCoursDepuisMs)
    }
    @Volatile var derniereErreur: String = ""; private set

    init {
        fichier?.takeIf { it.isFile }?.let { f -> runCatching {
            val o = JSONObject(f.readText())
            for (k in o.keys()) o.getJSONObject(k).let { lues[k] = Lue(it.getInt("d"), it.optInt("sur", 12), it.optInt("s"), it.optLong("t")) }
        } }
    }

    /** Ollama and the model there (asked at most once a minute). */
    fun etat(): LectureIa.Etat {
        val t = horloge()
        etatCache?.let { (q, e) -> if (t - q < 60_000L) return e }
        return ia.etat().also { etatCache = t to it }
    }

    /** Works by itself when the service and the model are found and the owner did not cut it. */
    fun actif(): Boolean = !coupe() && etat().let { it.joignable && it.modelePresent }

    fun lue(nom: String): Lue? = lues[nom]
    fun toutes(): Map<String, Lue> = lues

    /** How many pictures wait. */
    /** Why it waits now ("" it does not). */
    fun raisonPause(): String = pause.raison()

    fun enAttente(): Int = enFile.size

    /** [f] to be read when its turn comes (once: a picture already asked is not asked again). */
    fun demande(f: File): Boolean {
        if (lues.containsKey(f.name)) return false
        synchronized(this) {
            if (enFile.isEmpty()) { lotTotal = 0; lotFaits = 0; lotDebutMs = horloge() }
            if (!enFile.add(f.name)) return false
            lotTotal++
        }
        file += f.name to f
        demarre()
        return true
    }

    @Synchronized private fun demarre() {
        if (fil?.isAlive == true) return
        fil = Thread({ boucle() }, "lecture-ia-sstv").apply { isDaemon = true; priority = Thread.MIN_PRIORITY; start() }
    }

    private fun place(): Boolean {
        val t = horloge()
        synchronized(faits) { faits.removeAll { t - it > 3_600_000L }; return faits.size < parHeure }
    }

    private fun boucle() {
        while (true) {
            val (nom, f) = file.poll(30, java.util.concurrent.TimeUnit.SECONDS) ?: return
            // Waits: switched off, nothing to ask, busy or the hour's share used.
            while (coupe() || pause.enPause() || !place() || !actif()) {
                if (coupe()) { file.clear(); enFile.clear(); synchronized(this) { lotTotal = 0; lotFaits = 0 }; return }
                try { Thread.sleep(pauseOccupeMs) } catch (_: InterruptedException) { return }
            }
            enCours = nom; enCoursDepuisMs = horloge()
            try {
                synchronized(faits) { faits += horloge() }
                val p = if (f.isFile) runCatching { charge(f) }.getOrNull() else null
                if (p != null) {
                    val r = ia.lit(p.px, p.w, p.h)
                    if (r != null) lues[nom] = Lue(r.diapo, r.sur, r.serie, horloge()) else lues[nom] = Lue(0, 12, 0, horloge())
                    enregistre()
                }
            } catch (e: Throwable) { derniereErreur = e.message.orEmpty() }
            finally {
                synchronized(this) { lotFaits++; durees += horloge() - enCoursDepuisMs; if (durees.size > 8) durees.removeAt(0) }
                enCours = ""; enCoursDepuisMs = 0L; enFile.remove(nom)
            }
        }
    }

    @Synchronized private fun enregistre() {
        val f = fichier ?: return
        val o = JSONObject()
        for ((k, v) in lues) o.put(k, JSONObject().put("d", v.diapo).put("sur", v.sur).put("s", v.serie).put("t", v.quand))
        runCatching { f.parentFile?.mkdirs(); val t = File(f.path + ".tmp"); t.writeText(o.toString()); t.renameTo(f) }
    }

    /** Forgets the readings (all). */
    fun oublie() { lues.clear(); enregistre() }
}

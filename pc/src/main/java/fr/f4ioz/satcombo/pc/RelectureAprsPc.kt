/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.aprs.RelectureAprs
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * « Seconde chance »: the passes' recordings read again for APRS, after the
 * fact. What the live decoder did not keep (it was off, the sound had gaps,
 * SatMe was restarted) joins the log at its own time, marked « retrouvée ».
 * One reading at a time, at the lowest priority, and it waits while a pass
 * is being worked: the live sound comes first.
 */
class RelectureAprsPc(
    private val aprs: AprsPc,
    private val enregistrements: () -> List<File>,
    /** When a recording started (ms), 0 unknown. */
    private val debut: (File) -> Long,
    /** A pass is being worked: the reading waits. */
    private val occupe: () -> Boolean = { false },
    private val dossier: File,
    private val horloge: () -> Long = System::currentTimeMillis,
) {
    /** One recording read: what it held and what the log lacked. */
    class Fait(val nom: String, val satellite: String, val debutMs: Long, val trouvees: Int, val nouvelles: List<Pair<Long, String>>, val erreur: String = "")

    class Etat(val enCours: Boolean = false, val fichier: String = "", val rang: Int = 0, val total: Int = 0, val progres: Float = 0f,
               val attend: Boolean = false, val faits: List<Fait> = emptyList(), val message: String = "")

    @Volatile var etat = Etat()
        private set
    @Volatile private var annule = false
    private val fichierRelus = File(dossier, "aprs-relus.txt")
    private fun relus(): Set<String> = runCatching { fichierRelus.readLines().filter { it.isNotBlank() }.toSet() }.getOrDefault(emptySet())

    /** The satellite of a recording, as its name says it (« SatMe_ISS_20261118_214022Z.wav » → « ISS »). */
    fun satellite(f: File): String = f.name.removePrefix("SatMe_").substringBefore("_20").replace(Regex("-+"), "-").trim('-')

    /** When a recording started, from its name alone (cheap: the lists are made of it; the reading itself takes [debut]). */
    private fun duNom(f: File): Long = fr.f4ioz.satcombo.sstv.SstvMeta.debutEnregistrement(f.name)

    /** The satellites that have recordings, the most recorded first. */
    fun satellites(): List<String> = enregistrements().filter { it.name.endsWith(".wav") }.groupingBy { satellite(it) }.eachCount()
        .entries.sortedByDescending { it.value }.map { it.key }

    /**
     * The recordings a reading would take: WAV files of [sat] (« » or « * »: every satellite) begun since [depuisMs],
     * oldest first; those read before are left out unless [tout].
     */
    fun choix(sat: String, depuisMs: Long, tout: Boolean = false): List<File> {
        val deja = if (tout) emptySet() else relus()
        return enregistrements().filter { it.name.endsWith(".wav") && (sat.isBlank() || sat == "*" || satellite(it) == sat) }
            .filter { duNom(it).let { d -> d > 0L && d >= depuisMs } && it.name !in deja }.sortedBy { duNom(it) }
    }

    /** Starts a reading in the background; null when started, else why not. */
    @Synchronized fun lance(sat: String, depuisMs: Long, tout: Boolean = false): String? {
        if (etat.enCours) return "une relecture est déjà en cours"
        val l = choix(sat, depuisMs, tout)
        if (l.isEmpty()) return if (tout) "aucun enregistrement sur cette période" else "aucun enregistrement à relire sur cette période (ceux déjà relus sont passés)"
        annule = false
        etat = Etat(enCours = true, total = l.size)
        Thread({ runCatching { travaille(l) }.onFailure { etat = Etat(faits = etat.faits, message = "relecture interrompue : " + (it.message ?: it.javaClass.simpleName)) } },
            "satme-aprs-relecture").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }.start()
        return null
    }

    /** The last pass recorded of [sat] (its last recording and those begun within the half hour before it), read again whatever was read before. */
    fun lanceDernier(sat: String): String? {
        val l = choix(sat, 0L, tout = true)
        val dernier = l.lastOrNull() ?: return "aucun enregistrement" + (if (sat.isBlank() || sat == "*") "" else " de $sat")
        return lance(satellite(dernier), duNom(dernier) - 30 * 60_000L, tout = true)
    }

    fun arrete() { annule = true }

    private fun travaille(l: List<File>) {
        val faits = ArrayList<Fait>()
        for ((i, f) in l.withIndex()) {
            if (annule) break
            etat = Etat(true, f.name, i + 1, l.size, 0f, false, faits.toList())
            faits += runCatching { lit(f, i + 1, l.size, faits) }.getOrElse { Fait(f.name, satellite(f), debut(f), 0, emptyList(), it.message ?: it.javaClass.simpleName) }
            if (!annule) runCatching { fichierRelus.appendText(f.name + "\n") }
        }
        val n = faits.sumOf { it.nouvelles.size }
        etat = Etat(faits = faits.toList(), message = (if (annule) "Arrêtée : " else "") + faits.size + " enregistrement" + (if (faits.size > 1) "s" else "") + " relu" + (if (faits.size > 1) "s" else "") +
            ", " + (if (n == 0) "aucune trame nouvelle" else "$n trame" + (if (n > 1) "s" else "") + " retrouvée" + (if (n > 1) "s" else "")))
    }

    private fun lit(f: File, rang: Int, total: Int, faits: List<Fait>): Fait {
        val d0 = debut(f).takeIf { it > 0L } ?: duNom(f)
        val sat = satellite(f)
        val ais0 = javax.sound.sampled.AudioSystem.getAudioInputStream(f)
        val voulu = javax.sound.sampled.AudioFormat(ais0.format.sampleRate, 16, 1, true, false)
        val ais = if (ais0.format.matches(voulu)) ais0 else javax.sound.sampled.AudioSystem.getAudioInputStream(voulu, ais0)
        val rate = voulu.sampleRate.toInt()
        val echantillons = ais0.frameLength.takeIf { it > 0 } ?: (f.length() / 2)
        val trouvees = ais.use { s ->
            RelectureAprs.relit(s, rate, annule = {
                // A pass being worked: wait, the live decoders have the processor.
                while (!annule && runCatching { occupe() }.getOrDefault(false)) {
                    if (!etat.attend) etat = Etat(true, f.name, rang, total, etat.progres, true, faits)
                    Thread.sleep(2_000L)
                }
                annule
            }, progres = { lus -> etat = Etat(true, f.name, rang, total, (lus.toFloat() / echantillons).coerceIn(0f, 1f), false, faits) })
        }
        val fin = d0 + echantillons * 1000 / rate
        val nouvelles = RelectureAprs.nouvelles(trouvees, d0, aprs.connues(d0 - 60_000L, fin + 60_000L))
        val gardees = nouvelles.filter { aprs.ajouteRetrouvee(it.trame, d0 + it.dansMs, sat) }
        return Fait(f.name, sat, d0, trouvees.size, gardees.map { (d0 + it.dansMs) to (it.trame.tnc2() + (it.marque?.let { m -> "  [$m]" } ?: "")) })
    }

    fun json(): JSONObject {
        val e = etat
        val maintenant = horloge()
        return JSONObject().put("enCours", e.enCours).put("fichier", e.fichier).put("rang", e.rang).put("total", e.total)
            .put("progres", Math.round(e.progres * 100)).put("attend", e.attend).put("message", e.message)
            .put("satellites", JSONArray(satellites()))
            .put("aRelire", JSONObject().put("j1", choix("*", maintenant - 86_400_000L).size).put("j7", choix("*", maintenant - 7 * 86_400_000L).size))
            .put("faits", JSONArray(e.faits.asReversed().map { f ->
                JSONObject().put("nom", f.nom).put("sat", f.satellite).put("debut", f.debutMs).put("trouvees", f.trouvees).put("erreur", f.erreur)
                    .put("nouvelles", JSONArray(f.nouvelles.map { (t, l) -> JSONObject().put("t", t).put("ligne", l) }))
            }))
    }
}

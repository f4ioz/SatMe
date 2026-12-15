/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import org.json.JSONObject

/**
 * The film's background music made locally by an OPTIONAL engine (ACE-Step 1.5 turbo, installed by the user beside SatMe, its
 * weights never carried nor fetched by SatMe): a script ([script]: « genere.sh "<prompt>" <seconds> <out.wav> ») run at the
 * lowest priority, one job at a time, cancellable, with a time limit, never during a pass or within [MARGE_MS] of one.
 * The pieces made join a library ([dossier]: a WAV and a JSON each — name, style, length, date, prompt). Nothing leaves the machine.
 */
class MusiqueGenereePc(
    val dossier: File,
    /** The script now (settings, else the default beside SatMe's data). */
    private val script: () -> File,
    /** Why not now (a pass under way or near), null when free. */
    private val occupe: () -> String? = { null },
    private val horloge: () -> Long = System::currentTimeMillis,
    private val delaiMs: Long = 10 * 60_000L,
) {
    /** The engine runs only where allowed (never in the demo mode, never in tests without a fake script). */
    @Volatile var autorise = true

    /** A style: [id], what its prompt says (English, no voice, no artist or work named). */
    class Style(val id: String, val prompt: String)

    /** One piece of the library. */
    class Morceau(val id: String, val nom: String, val style: String, val dureeS: Int, val dateMs: Long, val fichier: File) {
        fun json(): JSONObject = JSONObject().put("id", id).put("nom", nom).put("style", style).put("duree", dureeS).put("date", dateMs)
    }

    /** The job under way or the last one: [etat] « cours », « fini », « echec », « annule »; [message] why (the script's own words). */
    class Travail(val id: String, val style: String, val dureeS: Int, val debutMs: Long) {
        @Volatile var etat = "cours"; @Volatile var message = ""; @Volatile var morceau: String = ""
        @Volatile var processus: Process? = null; @Volatile var annule = false
    }

    @Volatile var travail: Travail? = null
        private set

    /** The script, its virtual environment and its weights all there (a missing one: not installed). */
    fun disponible(): Boolean {
        if (!autorise) return false
        val s = script()
        if (!s.isFile || !s.canExecute()) return false
        val d = s.absoluteFile.parentFile
        return File(d, "venv/bin/python").exists() && (File(d, "modeles").listFiles()?.isNotEmpty() == true)
    }

    // ---------------------------------------------------------------- the library

    fun bibliotheque(): List<Morceau> = (dossier.listFiles { f -> f.name.endsWith(".json") } ?: emptyArray()).mapNotNull { f ->
        runCatching {
            val o = JSONObject(f.readText(Charsets.UTF_8)); val id = f.name.removeSuffix(".json")
            val w = File(dossier, "$id.wav").takeIf { it.isFile } ?: return@runCatching null
            Morceau(id, o.optString("nom", id), o.optString("style"), o.optInt("duree"), o.optLong("date"), w)
        }.getOrNull()
    }.sortedByDescending { it.dateMs }

    fun morceau(id: String): Morceau? = if (id.matches(Regex("[A-Za-z0-9_-]{1,60}"))) bibliotheque().firstOrNull { it.id == id } else null

    fun supprime(id: String): Boolean {
        val m = morceau(id) ?: return false
        m.fichier.delete(); File(dossier, "$id.json").delete(); return true
    }

    // ---------------------------------------------------------------- the job

    /** Starts a piece (null), or says why not: « absent », « occupe », or the reason of a pass near ([occupe]). */
    fun genere(style: Style, dureeS: Int, nom: String, seed: Int = -1): String? {
        if (!disponible()) return "absent"
        occupe()?.let { return it }
        val t = Travail("m" + horloge().toString(36), style.id, dureeS.coerceIn(10, 240), horloge())
        synchronized(this) {
            if (travail?.etat == "cours") return "deja"
            travail = t
        }
        dossier.mkdirs()
        val sortie = File(dossier, t.id + ".wav")
        thread(name = "MusiqueGenereePc", isDaemon = true) {
            try {
                val cmd = arrayListOf(script().absolutePath, style.prompt, t.dureeS.toString(), sortie.absolutePath)
                if (seed >= 0) { cmd += "--seed"; cmd += seed.toString() }
                val p = ProcessBuilder(cmd).redirectErrorStream(true).start()
                t.processus = p
                val dit = StringBuilder()
                val lecteur = thread(isDaemon = true) { runCatching { p.inputStream.bufferedReader().forEachLine { l -> synchronized(dit) { dit.append(l).append('\n'); if (dit.length > 4000) dit.delete(0, dit.length - 4000) } } } }
                val fini = p.waitFor(delaiMs, TimeUnit.MILLISECONDS)
                if (!fini) { p.destroyForcibly(); t.etat = "echec"; t.message = "timeout"; return@thread }
                lecteur.join(1000)
                val sortieTexte = synchronized(dit) { dit.toString() }
                when {
                    t.annule -> { t.etat = "annule" }
                    p.exitValue() == 0 && sortie.isFile && sortie.length() > 1000 -> {
                        File(dossier, t.id + ".json").writeText(JSONObject().put("nom", nom.ifBlank { t.id }.take(60)).put("style", style.id).put("duree", t.dureeS)
                            .put("date", horloge()).put("prompt", style.prompt).put("ia", true).toString(), Charsets.UTF_8)
                        t.morceau = t.id; t.etat = "fini"
                    }
                    else -> { t.etat = "echec"; t.message = raison(sortieTexte, p.exitValue()) }
                }
            } catch (x: Exception) {
                t.etat = if (t.annule) "annule" else "echec"; t.message = if (t.annule) "" else (x.message ?: x.toString()).take(200)
            } finally {
                if (t.etat != "fini") runCatching { sortie.delete() }
            }
        }
        return null
    }

    /** The last meaningful line the script said (its refusal: a pass, too little VRAM…), else its exit code. */
    private fun raison(texte: String, code: Int): String {
        val l = texte.lines().map { it.trim() }.filter { it.isNotEmpty() }
        return l.lastOrNull { it.startsWith("Refus") } ?: l.lastOrNull()?.take(300) ?: "code $code"
    }

    fun annule() {
        val t = travail ?: return
        if (t.etat != "cours") return
        t.annule = true
        t.processus?.let { p -> runCatching { p.descendants().forEach { it.destroyForcibly() } }; p.destroyForcibly() }
    }

    /** Progress 0..1 estimated from the time (the script says nothing: about 25 s for 30 s of music, loading included). */
    fun progres(): Float {
        val t = travail ?: return 0f
        return when (t.etat) { "cours" -> ((horloge() - t.debutMs) / (1000f * (20f + t.dureeS * 0.6f))).coerceIn(0.02f, 0.95f); "fini" -> 1f; else -> 0f }
    }

    companion object {
        /** A pass under way or within 10 minutes: refused. */
        const val MARGE_MS = 10 * 60_000L

        val STYLES = listOf(
            Style("spatial", "ambient space soundtrack, slow evolving synth pads, deep reverb, calm and hopeful, no drums"),
            Style("cinematique", "cinematic hopeful orchestral score, synthetic strings, warm brass swells, documentary"),
            Style("documentaire", "soft pulsing electronic, gentle arpeggiated synth, light steady beat, optimistic"),
            Style("generique", "energetic uplifting opening title theme, driving synth bass, bright arpeggios, epic, technology and space"),
            Style("fin", "calm closing piece, soft piano with warm slow pads, fading ending"),
            Style("retro", "retro-futuristic 1980s synthwave instrumental, analog synth, gated reverb drums, optimistic"))
        fun style(id: String) = STYLES.firstOrNull { it.id == id }
        val DUREES = listOf(30, 60, 120)
    }
}

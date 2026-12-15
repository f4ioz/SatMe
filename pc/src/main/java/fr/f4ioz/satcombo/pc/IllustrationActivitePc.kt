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
 * A backdrop or a patch for the sheets, made locally by an OPTIONAL image engine (FLUX.1-schnell quantised, installed by the user beside
 * SatMe, its weights never carried nor fetched by SatMe): a script ([script]: « genere.sh "<prompt>" <width> <height> <out.png> [--seed N] »)
 * run at the lowest priority, one job at a time, cancellable, with a time limit, never during a pass or within [MARGE_MS] of one.
 * [prompt] writes the description from the moment's activity (satellite, mode, number of receptions); the pictures made join a small library
 * (a PNG and a JSON: prompt, seed, size, date). Nothing leaves the machine.
 */
class IllustrationActivitePc(
    val dossier: File,
    /** The script now (settings, else the default beside SatMe's data). */
    private val script: () -> File,
    /** Why not now (a pass under way or near), null when free. */
    private val occupe: () -> String? = { null },
    private val horloge: () -> Long = System::currentTimeMillis,
    private val delaiMs: Long = 8 * 60_000L,
) {
    /** The engine runs only where allowed (never in the demo mode, never in tests without a fake script). */
    @Volatile var autorise = true

    /** The kinds of satellites the prompt tells apart. */
    enum class Type { ISS, METEO, LINEAIRE, FM, BALISE, GEO, AUTRE }

    /** What the sheet is about, as the prompt needs it. */
    data class Activite(
        val satellite: String = "", val mode: String = "", val nombre: Int = 0,
        /** UTC hour of the activity, or -1 when unknown. */
        val heureUtc: Int = -1,
        /** Month 1..12 or 0 when unknown. */
        val mois: Int = 0,
    )

    /** The job under way or the last one: [etat] « cours », « fini », « echec », « annule »; [message] why (the script's own words). */
    class Travail(val id: String, val cible: String, val debutMs: Long) {
        @Volatile var etat = "cours"; @Volatile var message = ""; @Volatile var graine = -1L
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

    fun image(id: String): File? = if (id.matches(ID)) File(dossier, "$id.png").takeIf { it.isFile } else null

    fun json(id: String): JSONObject? = if (id.matches(ID)) runCatching { JSONObject(File(dossier, "$id.json").readText(Charsets.UTF_8)) }.getOrNull() else null

    /** Starts a picture (null), or says why not: « absent », « deja », or the reason of a pass near ([occupe]). */
    fun genere(prompt: String, largeur: Int, hauteur: Int, cible: String, graine: Long = -1, meta: Activite = Activite()): String? {
        if (!disponible()) return "absent"
        occupe()?.let { return it }
        val t = Travail("i" + horloge().toString(36), cible, horloge())
        synchronized(this) {
            if (travail?.etat == "cours") return "deja"
            travail = t
        }
        dossier.mkdirs()
        val texte = nettoie(prompt)
        val sortie = File(dossier, t.id + ".png")
        thread(name = "IllustrationActivitePc", isDaemon = true) {
            try {
                val cmd = arrayListOf(script().absolutePath, texte, largeur.coerceIn(256, 1536).toString(), hauteur.coerceIn(256, 1536).toString(), sortie.absolutePath)
                if (graine >= 0) { cmd += "--seed"; cmd += graine.toString() }
                val p = ProcessBuilder(cmd).redirectErrorStream(true).start()
                t.processus = p
                val dit = StringBuilder()
                val lecteur = thread(isDaemon = true) { runCatching { p.inputStream.bufferedReader().forEachLine { l -> synchronized(dit) { dit.append(l).append('\n'); if (dit.length > 6000) dit.delete(0, dit.length - 6000) } } } }
                val fini = p.waitFor(delaiMs, TimeUnit.MILLISECONDS)
                if (!fini) { p.descendants().forEach { it.destroyForcibly() }; p.destroyForcibly(); t.etat = "echec"; t.message = "timeout"; return@thread }
                lecteur.join(1000)
                val sortieTexte = synchronized(dit) { dit.toString() }
                when {
                    t.annule -> t.etat = "annule"
                    p.exitValue() == 0 && sortie.isFile && sortie.length() > 1000 -> {
                        val g = graineDit(sortieTexte) ?: graine
                        t.graine = g
                        File(dossier, t.id + ".json").writeText(JSONObject().put("prompt", texte).put("graine", g).put("largeur", largeur).put("hauteur", hauteur)
                            .put("cible", cible).put("satellite", meta.satellite).put("mode", meta.mode).put("nombre", meta.nombre)
                            .put("date", horloge()).put("ia", true).toString(), Charsets.UTF_8)
                        t.etat = "fini"
                        purge()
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

    /** The seed the script printed (its last JSON line), or null. */
    private fun graineDit(texte: String): Long? = texte.lines().asReversed().firstOrNull { it.trim().startsWith("{") }
        ?.let { runCatching { JSONObject(it.trim()).optLong("seed", -1L).takeIf { s -> s >= 0 } }.getOrNull() }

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

    /** Only the last [GARDE] pictures are kept. */
    private fun purge() {
        val l = (dossier.listFiles { f -> f.name.endsWith(".json") } ?: return).sortedByDescending { it.lastModified() }
        l.drop(GARDE).forEach { j -> j.delete(); File(dossier, j.name.removeSuffix(".json") + ".png").delete() }
    }

    /** Progress 0..1 estimated from the time (the script says nothing: about a minute, loading included). */
    fun progres(): Float {
        val t = travail ?: return 0f
        return when (t.etat) { "cours" -> ((horloge() - t.debutMs) / 90_000f).coerceIn(0.02f, 0.95f); "fini" -> 1f; else -> 0f }
    }

    companion object {
        /** A pass under way or within 10 minutes: refused. */
        const val MARGE_MS = 10 * 60_000L
        const val GARDE = 30
        private val ID = Regex("[A-Za-z0-9_-]{1,60}")

        fun type(satellite: String): Type {
            val s = satellite.uppercase()
            return when {
                "ISS" in s || "ZARYA" in s -> Type.ISS
                s.startsWith("NOAA") || s.startsWith("METEOR") || "METOP" in s || "LRPT" in s -> Type.METEO
                "QO-100" in s || "QO100" in s || "ES'HAIL" in s || "ESHAIL" in s -> Type.GEO
                s.startsWith("RS-44") || s.startsWith("RS44") || s.startsWith("AO-7") || s.startsWith("FO-29") || s.startsWith("JO-97") || s.startsWith("XW-") || s.startsWith("CAS-3") || s.startsWith("LILACSAT") -> Type.LINEAIRE
                s.startsWith("SO-50") || s.startsWith("AO-27") || s.startsWith("AO-85") || s.startsWith("AO-91") || s.startsWith("AO-95") || s.startsWith("PO-101") || s.startsWith("SAUDISAT") || s.startsWith("IO-26") || s.startsWith("CAS-4") || s.startsWith("TEVEL") -> Type.FM
                "HADES" in s || "BEACON" in s -> Type.BALISE
                s.isBlank() -> Type.AUTRE
                else -> Type.AUTRE
            }
        }

        /** The family of the mode: « SSTV », « FT », « FM », « CW », « APRS », « SSB », « DATV » or « » when unknown. */
        fun famille(mode: String): String {
            val m = mode.uppercase().replace(" ", "")
            return when {
                m.startsWith("PD") || m.startsWith("ROBOT") || m.startsWith("SCOTTIE") || m.startsWith("MARTIN") || m.startsWith("SSTV") || m.startsWith("WRAASE") || m.startsWith("PASOKON") -> "SSTV"
                m.startsWith("FT4") || m.startsWith("FT8") || m.startsWith("MSK") || m.startsWith("Q65") || m.startsWith("JT") -> "FT"
                m.startsWith("CW") || m == "MORSE" -> "CW"
                m.startsWith("APRS") || m.startsWith("PACKET") || m.startsWith("AX25") || m.startsWith("AX.25") || m.startsWith("1200") || m.startsWith("9600") -> "APRS"
                m.startsWith("SSB") || m.startsWith("USB") || m.startsWith("LSB") -> "SSB"
                m.startsWith("FM") || m.startsWith("VOIX") || m.startsWith("VOICE") -> "FM"
                m.startsWith("DATV") || m.startsWith("DVB") -> "DATV"
                m.startsWith("LRPT") || m.startsWith("APT") -> "METEO"
                else -> ""
            }
        }

        /** How lively the activity looks: 0 none, 1 a few, 2 lively, 3 intense. */
        fun intensite(n: Int): Int = when { n <= 0 -> 0; n <= 3 -> 1; n <= 10 -> 2; else -> 3 }

        /** What the illustration may never show (kept in every prompt). */
        const val SANS = "no text, no letters, no numbers, no logos, no brands, no flags, no people, no faces"

        /**
         * The description of a backdrop for [a], in English (the engine's language), a spatial decor without text, people, logos or brands.
         * The satellite sets the subject, the mode the signals drawn, the number of receptions the liveliness, the hour and the month the light.
         */
        fun prompt(a: Activite, cible: String = "fond"): String {
            val sujet = when (type(a.satellite)) {
                Type.ISS -> "the International Space Station with its long solar panels, orbiting high above the glowing curve of the Earth"
                Type.METEO -> "a polar weather satellite with a single solar panel, flying over swirling cloud patterns on the Earth below"
                Type.LINEAIRE -> "a small satellite with four antennas relaying a wide band of radio signals, drawn as thin colourful rippling ribbons"
                Type.FM -> "a small cube-shaped satellite with whip antennas, a narrow beam of radio waves pointing down to a distant ground station"
                Type.BALISE -> "a tiny cubesat with deployed antennas sending out a faint pulse of radio waves into the dark"
                Type.GEO -> "a large geostationary communications satellite with big solar wings, far above the Earth seen as a small blue disc"
                Type.AUTRE -> "a small amateur radio satellite with antennas and solar panels, orbiting above the Earth"
            }
            val signal = when (famille(a.mode)) {
                "SSTV" -> "faint rainbow scan lines and a small glowing stack of picture frames drifting along the radio beam"
                "FT" -> "a pattern of tiny glowing tone bars like a waterfall spectrum rising from the horizon"
                "FM" -> "smooth concentric radio waves and a gentle voice-like wave"
                "CW" -> "short and long glowing dashes and dots of light, like Morse code, travelling along the beam"
                "APRS" -> "small glowing data packets hopping along a path of light over a faint map grid"
                "SSB" -> "a flowing audio waveform with a soft glow"
                "DATV" -> "a small glowing video frame and a bright broadband beam"
                "METEO" -> "thin scan lines revealing a weather image of clouds"
                else -> "faint glowing radio waves"
            }
            val vie = when (intensite(a.nombre)) {
                0 -> "a quiet, calm scene with a single faint signal"
                1 -> "a calm scene with a few glowing signals"
                2 -> "a lively scene with many glowing signals criss-crossing"
                else -> "a very busy, energetic scene with a great many bright signals and sparkling lights"
            }
            val lumiere = when {
                a.heureUtc in 21..23 || a.heureUtc in 0..4 -> "deep night sky full of stars"
                a.heureUtc in 5..7 -> "the first light of dawn on the horizon of the Earth"
                a.heureUtc in 17..20 -> "dusk colours of orange and violet on the edge of the Earth"
                a.heureUtc in 8..16 -> "bright sunlight on the satellite against the black sky"
                else -> "starry sky"
            }
            val saison = when (a.mois) {
                12, 1, 2 -> ", cool blue tones"
                3, 4, 5 -> ", fresh green and pink tones"
                6, 7, 8 -> ", warm golden tones"
                9, 10, 11 -> ", amber and teal tones"
                else -> ""
            }
            val forme = if (cible == "ecusson") "a round emblem-like composition centred on the subject, plain dark background"
            else "wide cinematic composition with empty dark areas on the sides for text and pictures"
            return "Digital illustration, $sujet. $signal. $vie. $lumiere$saison. $forme. Clean modern space art style, detailed, $SANS."
        }

        /** The size of the picture for a sheet of this [ratio] (width / height) or a patch: sides multiples of 16, the long one 1344 / 768. */
        fun taille(cible: String, ratio: Float): Pair<Int, Int> {
            if (cible == "ecusson") return 768 to 768
            val r = ratio.coerceIn(0.5f, 2.5f)
            val long = 1344
            fun m16(x: Float) = (Math.round(x / 16f) * 16).coerceIn(256, 1536)
            return if (r >= 1f) long to m16(long / r) else m16(long * r) to long
        }

        /** A prompt as typed on the page: no control characters, 700 characters at most, never taken for an option of the script. */
        fun nettoie(p: String): String {
            val t = p.replace(Regex("[\\p{Cntrl}&&[^\n]]"), " ").replace('\n', ' ').trim().take(700)
            return if (t.startsWith("-")) "A " + t.trimStart('-', ' ') else t.ifBlank { prompt(Activite()) }
        }
    }
}

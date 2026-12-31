/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.sstv

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * What is known about a received image besides its pixels.
 *
 * The file name carries satellite, UTC time and mode: it is the only thing
 * that survives a copy to the phone gallery or a messaging app. The rest
 * (locator, callsign, source) goes in a sidecar file, one `key=value` line per
 * field. Not JSON: a missing brace would lose everything, a damaged line here
 * only loses its own field.
 *
 * No Android dependency, so it is unit-testable.
 */
object SstvMeta {

    data class SstvShot(
        /** PNG name as on disk. */
        val fileName: String,
        /** Satellite tracked at reception time, e.g. "ISS". */
        val satName: String = "",
        /**
         * Reception time, UTC ms; 0 if unreadable. For a picture decoded again
         * from a recording, still when it was received, not decoded.
         */
        val timeMs: Long = 0L,
        /** When it was decoded again from a recording, UTC ms; 0 if never. */
        val redecodeMs: Long = 0L,
        /** Its time already takes off the recording's spoken header (decoded again from 20.77 on). */
        val recale: Boolean = false,
        /** Decoded mode, e.g. PD120, Robot36. */
        val mode: String = "",
        /** False when the frame stopped early (signal loss). */
        val complete: Boolean = true,
        /** Station locator at reception time. */
        val locator: String = "",
        /** Station callsign. */
        val callsign: String = "",
        /** "live" during a pass, "file" when re-decoded from an MP3. */
        val source: String = "",
        /** Source recording, when re-decoded. */
        val recording: String = "",
        /** Free note for the operator. */
        val note: String = "",
        /** The sound that fed the decoder: "sdr" (the dongle) or "carte" (the rig's card); "" not said. */
        val entree: String = "",
        /** Slide number set by hand (the « 7 » of « SLIDE 7/12 »), 0 not set. */
        val diapo: Int = 0,
        /** Slides in its series (the « 12 »), 0 not set. */
        val diapos: Int = 0,
        /** Group set by hand ([ClassementSstv]), "" sorted by itself. */
        val groupe: String = "",
        /** Rows lost to a fade or a jump of the sound, the picture going on after them ([SstvDecoder.trous]). */
        val trous: List<IntRange> = emptyList(),
        /** Sound the capture lost while it came (ms; an overloaded PC): its holes filled with silence, a blank band in it. 0: none. */
        val sonPerduMs: Long = 0L,
        /** When its row 0 began, UTC ms (0: not known — pictures before 27/10/2026): for [ReunionSstv]. */
        val ligne0Ms: Long = 0L,
        /** A picture put together from these partial ones ([ReunionSstv]), their PNG names. */
        val reunion: List<String> = emptyList(),
        /** A partial picture put together with another in this one ([ReunionSstv]): hidden while it is there. */
        val reunieDans: String = "",
        /**
         * What was done to the picture shown in its place (a sheet's processed
         * version, [CorrectionsGalerie]: « corrigée », « fusion de 4 copies »);
         * "" as received. Never written to the sidecar.
         */
        val traitement: String = "",
        /** The callsign sent in FSK after the picture ([FskId]), "" when none was heard. */
        val idFin: String = "",
        /** The picture shown in its place went through a learnt denoiser ([RetouchesGalerie]): « IA » always said. Never written to the sidecar. */
        val retoucheIa: Boolean = false,
        /**
         * The transmitter's clock error the live decoder measured and corrected
         * ([SstvDecoder.ecartHorlogePpm]), ppm; 0 when it was near the nominal.
         */
        val horlogePpm: Int = 0,
        /**
         * The tuning error the live decoder was correcting at the picture's end ([SstvDecoder.correctionHz]), Hz:
         * its sound decoded again is read that much off ([RedecodageSstv.Options.ecartHz]); 0 when in tune.
         */
        val accordHz: Int = 0,
        /**
         * Where it was received (sky Hz, the dial of its USB channel), when a QO-100 SSTV channel of
         * « Décodeurs multiples » took it from the transponder's IQ; 0 not said.
         */
        val freqHz: Long = 0L,
        /** That channel's number (1..4), 0: the main decoder or the second one. */
        val canal: Int = 0,
        /**
         * What became of its second decoding from the transponder's IQ ([fr.f4ioz.satcombo.sstv.VerdictReprise]), in
         * French: « gardée … », « écartée : … », « impossible : … »; "" none tried.
         */
        val reprise: String = "",
    )

    /**
     * Names a picture after another satellite: its sidecar's satellite
     * changed (written when it had none), the file left as it is. False when
     * the name is not one.
     */
    fun changeSatellite(png: java.io.File, sat: String): Boolean {
        val s = sat.trim()
        if (s.isEmpty() || s.length > 40 || s.any { it < ' ' }) return false
        if (!png.isFile) return false
        val side = java.io.File(png.parentFile, sidecarName(png.name))
        val avant = decode(png.name, runCatching { side.readText(Charsets.UTF_8) }.getOrNull())
        return runCatching { side.writeText(encode(avant.copy(satName = s)), Charsets.UTF_8) }.isSuccess
    }

    /** The sidecar of [png] changed by [f] (written when it had none); false when it could not be. */
    fun change(png: java.io.File, f: (SstvShot) -> SstvShot): Boolean {
        if (!png.isFile) return false
        val side = java.io.File(png.parentFile, sidecarName(png.name))
        val avant = decode(png.name, runCatching { side.readText(Charsets.UTF_8) }.getOrNull())
        return runCatching { side.writeText(encode(f(avant)), Charsets.UTF_8) }.isSuccess
    }

    /** A picture's slide set by hand: [n] of [total]; 0 takes it off. */
    fun changeDiapo(png: java.io.File, n: Int, total: Int = 12): Boolean =
        n in 0..99 && total in 1..99 && change(png) { it.copy(diapo = n, diapos = if (n > 0) total else 0) }

    /** A picture put in group [g] by hand ("" back to sorting by itself). */
    fun changeGroupe(png: java.io.File, g: String): Boolean {
        val v = g.trim()
        if (v.length > 120 || v.any { it < ' ' }) return false
        return change(png) { it.copy(groupe = v) }
    }

    /**
     * Image kinds SatMe archives. Same name and sidecar format for all, only
     * the tag differs: APT and SSTV images raise the same question later —
     * which satellite, when, from where.
     */
    private val KINDS = setOf("SSTV", "APT", "LRPT")

    /** Sidecar file name for an image. */
    fun sidecarName(pngName: String): String = pngName.removeSuffix(".png") + ".meta"

    /**
     * Builds an image file name. The satellite name is stripped of anything
     * but letters, digits and '-': "ISS (ZARYA)" travels badly across file
     * systems, and an underscore would break parsing of where the date starts.
     */
    fun fileName(
        satName: String, timeMs: Long, mode: String, complete: Boolean,
        kind: String = "SSTV", variante: Int = 0
    ): String {
        val safeKind = if (kind in KINDS) kind else "SSTV"
        val safeSat = satName.replace(Regex("[^A-Za-z0-9-]"), "-")
            .trim('-').ifBlank { "SAT" }
        val safeMode = mode.replace(Regex("[^A-Za-z0-9-]"), "").ifBlank { safeKind }
        return "SatMe_" + safeKind + "_" + safeSat + "_" + stamp(timeMs) + "_" + safeMode +
            (if (complete) "" else "_partiel") + (if (variante > 0) "_r$variante" else "") + ".png"
    }

    private fun stamp(timeMs: Long): String =
        SimpleDateFormat("yyyyMMdd'_'HHmmss'Z'", Locale.US)
            .apply { timeZone = TimeZone.getTimeZone("UTC") }
            .format(Date(timeMs))

    private val DATE_RE = Regex("^\\d{8}$")
    private val TIME_RE = Regex("^\\d{6}Z$")

    /**
     * Parses a file name from the end (mode, then timestamp), so a satellite
     * name with an underscore from an older version does not shift the rest.
     */
    fun parseName(pngName: String): SstvShot {
        val base = pngName.removeSuffix(".png")
        val parts = base.split("_").toMutableList()
        if (parts.size < 5 || parts[0] != "SatMe" || parts[1] !in KINDS) {
            return SstvShot(fileName = pngName)
        }
        var complete = true
        // A second decoding of the same picture: "_r2", "_r3"…
        if (parts.size > 5 && Regex("^r\\d+$").matches(parts.last())) parts.removeAt(parts.size - 1)
        if (parts.last() == "partiel" || parts.last() == "partial") {
            complete = false
            parts.removeAt(parts.size - 1)
        }
        if (parts.size < 5) return SstvShot(fileName = pngName, complete = complete)
        val mode = parts.removeAt(parts.size - 1)
        val time = parts.removeAt(parts.size - 1)
        val date = parts.removeAt(parts.size - 1)
        if (!DATE_RE.matches(date) || !TIME_RE.matches(time)) {
            return SstvShot(fileName = pngName, complete = complete)
        }
        val sat = parts.drop(2).joinToString("_")
        return SstvShot(
            fileName = pngName,
            satName = sat,
            timeMs = parseStamp(date, time),
            mode = mode,
            complete = complete)
    }

    /**
     * When a picture was really received. A live one: its time. One decoded
     * again from a recording: the same picture received live at that moment
     * if there is one (same mode, up to 30 s before or 10 s after); else its
     * time less the recording's spoken header ([annonceMs], when the decoding
     * did not already take it off — before 20.77, or with no length kept).
     */
    fun heureOrigine(s: SstvShot, directs: List<SstvShot>, annonceMs: Long): Long {
        if (s.source != "file") return s.timeMs
        directs.filter { it.source == "live" && it.mode == s.mode && it.timeMs in (s.timeMs - 30_000L)..(s.timeMs + 10_000L) }
            .minByOrNull { kotlin.math.abs(it.timeMs - s.timeMs) }?.let { return it.timeMs }
        return if (s.recale) s.timeMs else s.timeMs - annonceMs
    }

    /** Written in the note of a picture decoded from a stretch of a recording (« Décoder cette zone en SSTV »). */
    const val NOTE_ENREGISTREMENT = "depuis l'enregistrement"

    /** Written in the note of a QO-100 picture decoded again from its start from the transponder's IQ kept (its « _r2 »). */
    const val NOTE_REPRISE_IQ = "redécodée depuis l'IQ"

    /**
     * The UTC start written in a recording's name ("SatMe_ISS_20261002_053005Z.mp3"),
     * or 0 when it has none.
     */
    fun debutEnregistrement(nom: String): Long {
        val m = Regex("_(\\d{8})_(\\d{6})Z").find(nom) ?: return 0L
        return parseStamp(m.groupValues[1], m.groupValues[2] + "Z")
    }

    private fun parseStamp(date: String, time: String): Long = runCatching {
        SimpleDateFormat("yyyyMMddHHmmss", Locale.US)
            .apply {
                timeZone = TimeZone.getTimeZone("UTC")
                isLenient = false
            }
            .parse(date + time.removeSuffix("Z"))!!.time
    }.getOrDefault(0L)

    // ------------------------------------------------------------ sidecar file

    /** The sidecar: one `key=value` line per known field. */
    fun encode(shot: SstvShot): String {
        val sb = StringBuilder()
        fun put(k: String, v: String) {
            if (v.isNotBlank()) sb.append(k).append('=')
                .append(v.replace('\n', ' ').replace('\r', ' ').trim()).append('\n')
        }
        put("sat", shot.satName)
        if (shot.timeMs > 0L) put("time", shot.timeMs.toString())
        if (shot.redecodeMs > 0L) put("redecode", shot.redecodeMs.toString())
        if (shot.recale) put("recale", "1")
        put("mode", shot.mode)
        put("complete", if (shot.complete) "1" else "0")
        put("locator", shot.locator)
        put("call", shot.callsign)
        put("source", shot.source)
        put("recording", shot.recording)
        put("note", shot.note)
        put("input", shot.entree)
        // Older versions ignore these lines (and drop them when they write the sidecar again).
        if (shot.diapo > 0) put("slide", shot.diapo.toString() + if (shot.diapos > 0) "/" + shot.diapos else "")
        put("group", shot.groupe)
        if (shot.trous.isNotEmpty()) put("gaps", trousTexte(shot.trous))
        if (shot.ligne0Ms > 0L) put("row0", shot.ligne0Ms.toString())
        if (shot.sonPerduMs > 0L) put("sonPerdu", shot.sonPerduMs.toString())
        if (shot.reunion.isNotEmpty()) put("merged", shot.reunion.joinToString(";"))
        put("mergedinto", shot.reunieDans)
        put("fskid", shot.idFin)
        if (shot.horlogePpm != 0) put("clockppm", shot.horlogePpm.toString())
        if (shot.accordHz != 0) put("tunehz", shot.accordHz.toString())
        if (shot.freqHz > 0L) put("freqHz", shot.freqHz.toString())
        if (shot.canal > 0) put("canal", shot.canal.toString())
        put("reprise", shot.reprise)
        return sb.toString()
    }

    /** Rows lost, as written in the sidecar: « 98-157;164-165 ». */
    fun trousTexte(t: List<IntRange>): String = t.joinToString(";") { it.first.toString() + "-" + it.last }

    fun trousDe(v: String): List<IntRange> = v.split(';').mapNotNull { p ->
        val a = p.substringBefore('-').trim().toIntOrNull(); val b = p.substringAfter('-', "").trim().toIntOrNull()
        if (a != null && b != null && a in 0..b) a..b else null
    }

    /**
     * Applies the sidecar over what the file name says: an image whose sidecar
     * is lost keeps satellite, time and mode, and only loses locator/callsign.
     */
    fun decode(pngName: String, text: String?): SstvShot {
        var shot = parseName(pngName)
        if (text.isNullOrBlank()) return shot
        text.split("\n").forEach { raw ->
            val line = raw.trim()
            val i = line.indexOf('=')
            if (i <= 0) return@forEach
            val k = line.substring(0, i)
            val v = line.substring(i + 1)
            if (v.isBlank()) return@forEach
            shot = when (k) {
                "sat" -> shot.copy(satName = v)
                "time" -> v.toLongOrNull()?.let { shot.copy(timeMs = it) } ?: shot
                "redecode" -> v.toLongOrNull()?.let { shot.copy(redecodeMs = it) } ?: shot
                "recale" -> shot.copy(recale = v == "1")
                "mode" -> shot.copy(mode = v)
                "complete" -> shot.copy(complete = v != "0")
                "locator" -> shot.copy(locator = v)
                "call" -> shot.copy(callsign = v)
                "source" -> shot.copy(source = v)
                "recording" -> shot.copy(recording = v)
                "note" -> shot.copy(note = v)
                "input" -> shot.copy(entree = v)
                "slide" -> {
                    val n = v.substringBefore('/').trim().toIntOrNull()?.takeIf { it in 1..99 } ?: 0
                    val t = v.substringAfter('/', "").trim().toIntOrNull()?.takeIf { it in 1..99 } ?: 0
                    if (n > 0) shot.copy(diapo = n, diapos = t) else shot
                }
                "group" -> shot.copy(groupe = v.trim().take(120))
                "gaps" -> shot.copy(trous = trousDe(v))
                "row0" -> v.toLongOrNull()?.let { shot.copy(ligne0Ms = it) } ?: shot
                "sonPerdu" -> v.toLongOrNull()?.takeIf { it > 0 }?.let { shot.copy(sonPerduMs = it) } ?: shot
                "merged" -> shot.copy(reunion = v.split(';').map { it.trim() }.filter { it.isNotEmpty() })
                "mergedinto" -> shot.copy(reunieDans = v.trim())
                "clockppm" -> v.trim().toIntOrNull()?.takeIf { it in -50_000..50_000 }?.let { shot.copy(horlogePpm = it) } ?: shot
                "tunehz" -> v.trim().toIntOrNull()?.takeIf { it in -1_000..1_000 }?.let { shot.copy(accordHz = it) } ?: shot
                "freqHz" -> v.trim().toLongOrNull()?.takeIf { it > 0L }?.let { shot.copy(freqHz = it) } ?: shot
                "canal" -> v.trim().toIntOrNull()?.takeIf { it in 1..99 }?.let { shot.copy(canal = it) } ?: shot
                "reprise" -> shot.copy(reprise = v.trim().take(200))
                "fskid" -> shot.copy(idFin = v.trim().uppercase().filter { it in 'A'..'Z' || it in '0'..'9' || it == '/' || it == '-' }.take(FskId.MAX))
                else -> shot
            }
        }
        return shot
    }
}

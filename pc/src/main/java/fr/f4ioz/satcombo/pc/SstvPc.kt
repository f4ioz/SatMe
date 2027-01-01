/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.plateforme.Stockage
import fr.f4ioz.satcombo.sstv.CibleAfc
import fr.f4ioz.satcombo.sstv.SuiviVfoSstv
import fr.f4ioz.satcombo.sstv.SstvAccord
import fr.f4ioz.satcombo.sstv.ProchaineImageSstv
import fr.f4ioz.satcombo.sstv.QualiteSstv
import fr.f4ioz.satcombo.sstv.ReunionSstv
import fr.f4ioz.satcombo.sstv.SstvAfc
import fr.f4ioz.satcombo.sstv.ModesAttendus
import fr.f4ioz.satcombo.sstv.SstvDecoder
import fr.f4ioz.satcombo.sstv.SstvMeta
import fr.f4ioz.satcombo.sstv.SstvMode
import fr.f4ioz.satcombo.sstv.SstvNettoyage
import fr.f4ioz.satcombo.sstv.SstvRythme
import fr.f4ioz.satcombo.sstv.SstvSon
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.awt.Color
import java.awt.Font
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import javax.imageio.ImageIO
import kotlin.concurrent.thread

/**
 * SSTV on the PC, as the phone: decoded live from the sound card or the SDR
 * dongle (« auto »: the dongle while it plays, else the card), a forced mode
 * and a start by hand, continuous decoding, cleaning, each picture kept with
 * its own sound; a recording decoded again; a picture's GIF.
 *
 * One decoder at a time, for one source at one rate: a block from another
 * source (or rate) starts a new one, and feeding is serialised, so the card's
 * thread and the dongle's never mix in the same decoder.
 *
 * A second one may be kept on QO-100 ([enParallele], see [parallele]): it hears only the receiver's QO-100 sound the
 * main decoder leaves, with its own pictures, sound, tuning and clock, so a pass never costs QO-100's pictures.
 */
class SstvPc private constructor(
    private val stockage: Stockage,
    val dossier: File,
    /** Who receives: the satellite followed, the locator, the callsign, the recording under way. */
    private val contexte: () -> Contexte,
    private val horloge: () -> Long,
    /** The second decoder, kept on QO-100 beside the main one ([parallele]). */
    val enParallele: Boolean,
    /** A QO-100 SSTV channel's decoder ([pourCanal], 1..4; 0: not one): fed by its channel only, its settings its own. */
    val canal: Int = 0,
) : ChutesSstvPc.Flux {
    constructor(stockage: Stockage, dossier: File, contexte: () -> Contexte, horloge: () -> Long = System::currentTimeMillis) :
        this(stockage, dossier, contexte, horloge, false)

    class Contexte(val satellite: String = "", val locator: String = "", val indicatif: String = "", val enregistrement: String = "",
                   /** Written on each live picture (« Campagne : … » while the SSTV auto-pilot runs). */
                   val note: String = "")

    /**
     * The sound is not on the air: [ESSAI] (the test generator) or [RELECTURE]
     * (an I/Q recording played back, [momentMs] when it was recorded, [fichier]).
     */
    class HorsAntenne(val genre: String, val momentMs: Long? = null, val fichier: String = "")

    /** What the sound of a source ([SDR], [CARTE]) is now, when not on the air; null: a real reception. */
    @Volatile var horsAntenne: (String) -> HorsAntenne? = { null }

    /**
     * The satellite a source ([SDR], [CARTE]) hears now (see [satelliteDuSon]);
     * null: the one followed. A picture is named after the sound that made it:
     * QO-100's, decoded from the dongle on QO-100, came out named after the
     * LEO followed meanwhile (22/10).
     */
    @Volatile var satelliteDe: (String) -> String? = { null }

    data class Etat(
        /** Mode of the picture under way ("" between pictures). */
        val mode: String = "",
        val lignes: Int = 0,
        val hauteur: Int = 0,
        /** The last picture kept (its file name). */
        val derniere: String = "",
        /** Bumps on every new line, so the page knows to reload the picture. */
        val version: Long = 0L,
        /** Pictures kept since SatMe-PC started. */
        val gardees: Int = 0,
        /** Pictures decoded from the test generator: shown while they come, never kept. */
        val essais: Int = 0,
        /** Last failure, shown. */
        val erreur: String = "",
        /** A recording decoded again: its name, progress (0..1, -1 idle), pictures found. */
        val redecode: String = "",
        val redecodeProgres: Float = -1f,
        val redecodeImages: Int = 0,
        /** A GIF being made (the picture's name), "" when none. */
        val gif: String = "",
        /** The last damaged header looked at again ([ModesAttendus]): in words, "" none. */
        val visNote: String = "",
        /** The callsign sent in FSK after the last picture ([fr.f4ioz.satcombo.sstv.FskId]), "" none; the picture it was written on ("" not kept). */
        val idFin: String = "",
        val idFinImage: String = "",
    )

    private val _etat = MutableStateFlow(Etat())
    val etat: StateFlow<Etat> = _etat.asStateFlow()

    // ------------------------------------------------------------------ settings

    /** The main decoder: SSTV decoded at all. The second one: « Garder QO-100 en parallèle pendant les passages » (on by default). */
    var actif: Boolean
        // A channel's decoder runs as long as its channel is open (it writes no setting).
        get() = canal > 0 || stockage.getBoolean(if (enParallele) CLE_PARALLELE else "pc_sstv", true)
        set(v) { if (canal == 0) stockage.edit().putBoolean(if (enParallele) CLE_PARALLELE else "pc_sstv", v).apply(); if (!v) oublie() }
    /** "auto" (the dongle while it plays, else the card), "carte", "sdr". */
    var source: String
        get() = (stockage.getString("pc_sstv_source", AUTO) ?: AUTO).takeIf { it in SOURCES } ?: AUTO
        set(v) { if (v in SOURCES && v != source) { stockage.edit().putString("pc_sstv_source", v).apply(); oublie() } }
    /** Mode forced (null: the header says it). */
    var force: SstvMode?
        // The second decoder never: a mode forced for a pass (the auto-pilot's) is not QO-100's.
        get() = if (enParallele || canal > 0) null else (stockage.getString("pc_sstv_force", "") ?: "").let { SstvMode.byName(it) }
        set(v) { if (enParallele || canal > 0) return; stockage.edit().putString("pc_sstv_force", v?.name ?: "").apply(); decodeur?.forcedMode = v }
    /** A train of sync pulses starts a picture without its header (as the phone, on by default). */
    var continu: Boolean
        get() = stockage.getBoolean("pc_sstv_continu", true)
        set(v) { stockage.edit().putBoolean("pc_sstv_continu", v).apply(); decodeur?.continuous = v }
    /**
     * A damaged VIS header with one bit wrong is mended — the least sure bit flipped — and kept only if the mode it
     * names is one this satellite sends ([ModesAttendus]; on by default, no effect for a satellite not in the table).
     */
    var visCorrection: Boolean
        get() = stockage.getBoolean("pc_sstv_vis_corr", true)
        set(v) { stockage.edit().putBoolean("pc_sstv_vis_corr", v).apply(); majModesAttendus() }
    /** Where a note is written (the PC's log). */
    @Volatile var journal: (String) -> Unit = { System.err.println(it) }
    private var attendusPour = "\u0000"
    /** The modes expected for the satellite whose sound this is, handed to the decoder (cached by satellite). */
    private fun majModesAttendus() {
        val d = decodeur ?: return
        val sat = if (visCorrection) runCatching { satelliteDe(sourceActive) }.getOrNull() ?: runCatching { contexte().satellite }.getOrDefault("") else ""
        if (sat == attendusPour) return
        attendusPour = sat
        d.modesAttendus = if (sat.isEmpty()) emptySet() else ModesAttendus.pour(sat)
    }
    /** Lines and dashes lost to noise mended before saving. */
    var nettoyage: Boolean
        get() = stockage.getBoolean("pc_sstv_nettoyage", true)
        set(v) { stockage.edit().putBoolean("pc_sstv_nettoyage", v).apply() }
    /**
     * Automatic tuning (off by default): the tones' offset measured, the
     * receiver nudged to bring them home (see [SstvAfc]). Off again: the
     * receiver goes back where the operator left it.
     */
    var afc: Boolean
        // A channel's always: it moves only its own dial, never the receiver.
        get() = canal > 0 || stockage.getBoolean("pc_sstv_afc", false)
        set(v) { if (canal > 0) return; stockage.edit().putBoolean("pc_sstv_afc", v).apply(); if (!v) coupeAfc() }

    /**
     * What the tuning may move for a source ("carte", "sdr"): the dongle's
     * fine offset, the rig through SatMe's CAT writes, or nothing (advice
     * only). Set by whoever knows the station.
     */
    @Volatile var cibleAfc: (source: String) -> CibleAfc? = { null }

    /**
     * Where SatMe has the receiver of a source listen for the block of sound just given (the Doppler taken out; null:
     * unknown): its steps are followed by the decoder during a picture ([SuiviVfoSstv]). Set by whoever knows the
     * station.
     */
    @Volatile var accordSon: (source: String) -> SuiviVfoSstv.Accord? = { null }

    // ------------------------------------------------------------------ the sound in

    @Volatile private var sdrVuMs = 0L
    @Volatile private var decodeur: SstvDecoder? = null
    @Volatile private var memoire: SstvSon.Memoire? = null
    @Volatile private var accord: SstvAccord? = null
    @Volatile private var calage: SstvAfc? = null
    /** The receiver's steps followed during a picture ([accordSon]). */
    @Volatile private var suiviVfo: SuiviVfoSstv? = null
    /** The live reception quality ([QualiteSstv]): measured beside the decoder, never in its way. */
    @Volatile private var qualite: QualiteSstv? = null
    /** The source feeding the decoder now ("carte", "sdr", "" before any sound). */
    @Volatile var sourceActive = ""; private set
    @Volatile var rateActif = 0; private set
    /** When the last block reached the decoder (0: never). */
    @Volatile var derniereMs = 0L; private set
    /** When the last picture was kept (ms), 0: none since SatMe-PC started. */
    @Volatile var derniereImageMs = 0L; private set
    /** When the decoder last had a picture under way, or its source started (ms): the wide search waits for a long silence. */
    @Volatile var derniereActiviteMs = 0L; private set
    /** A picture is under way in the decoder now: nothing may move the receiver far. */
    fun decodeMaintenant(): Boolean = decodeur?.decoding == true || enCours != null
    /**
     * A picture under way on the dongle's sound (directly, or through the card that is the dongle): the receiver's
     * tuning must not jump under it (the QO-100 calibration, the beacon lock's reference wait for its end).
     */
    fun imageSurLaCle(): Boolean = decodeMaintenant() &&
        (sourceActive == SDR || (sourceActive == CARTE && runCatching { carteEstLaCle() }.getOrDefault(false)))
    @Volatile private var enCours: Pair<SstvMode, IntArray>? = null
    @Volatile private var pannes = 0

    /**
     * In « auto », the card even while the dongle plays: the rig's own card
     * feeds it and the rig receives the satellite followed. Set by whoever
     * knows the station.
     */
    @Volatile var posteEntend: () -> Boolean = { false }
    /** The card's sound lost (ms) between two moments (UTC ms): written on a picture from the card. */
    @Volatile var perteEntre: (Long, Long) -> Long = { _, _ -> 0L }

    /**
     * A picture just kept with its own sound (its folder, its sidecar): for the
     * re-decoding at its end ([fr.f4ioz.satcombo.sstv.RedecodageAuto]), which
     * only queues it — the decoder goes on at once. Set by whoever has the
     * gallery's corrections.
     */
    @Volatile var imageGardee: (File, SstvMeta.SstvShot) -> Unit = { _, _ -> }

    /** Told of each picture received on the air and kept (not a test, not a recording played back): « Réglages › Envoyer vers un site web ». */
    @Volatile var nouvelleImage: (String, SstvMeta.SstvShot) -> Unit = { _, _ -> }

    /** QO-100 as the station sees it now: the receiver on it and running, the satellite followed above the horizon. */
    class StationQo100(val cleSurQo100: Boolean = false, val satelliteLeve: Boolean = false,
                       /** The rig itself on QO-100: the card carries QO-100 too. */
                       val posteSurQo100: Boolean = false)
    /** Set by whoever knows the station ([fr.f4ioz.satcombo.domain.SstvQo100.source]). */
    @Volatile var stationQo100: () -> StationQo100 = { StationQo100() }
    /**
     * « SSTV QO-100 » asked: the receiver's sound while it is on QO-100, whatever [source] says. In memory only, [source]
     * is not written; dropped when the receiver leaves QO-100 or the operator chooses a source.
     */
    @Volatile var gesteQo100 = false

    /**
     * The second decoder kept on QO-100 (the main one's only; null: none): it takes the receiver's QO-100 sound this
     * one leaves ([fr.f4ioz.satcombo.domain.SstvQo100.partage]). Set by whoever makes both.
     */
    @Volatile var parallele: SstvPc? = null

    /**
     * Its own SSTV waterfall ([ChutesSstvPc]): the sound it decodes, one small FFT five times a second, set only while a page
     * shows it (null otherwise: nothing done).
     */
    @Volatile override var chute: fr.f4ioz.satcombo.audio.ChuteAudio? = null
    /** The card's sound is the receiver's (the dongle feeds the Sound tab): the second decoder never hears it twice. */
    @Volatile var carteEstLaCle: () -> Boolean = { false }
    /**
     * The second decoder's: « SSTV QO-100 » asked while it runs. In memory only; dropped when the receiver leaves
     * QO-100, never by a source chosen for the main decoder (it goes on while the main one follows a pass).
     */
    @Volatile var demandeQo100 = false

    /** Who hears the block arriving ([sdrJoue]: the receiver's sound seen lately): the main decoder's source, and the second's part. */
    private fun partage(sdrJoue: Boolean): fr.f4ioz.satcombo.domain.SstvQo100.Partage {
        val r = source
        val s = parallele
        val par = s != null && s.actif
        val q = if (sdrJoue && (r == AUTO || gesteQo100 || par)) runCatching { stationQo100() }.getOrNull() ?: StationQo100() else StationQo100()
        // The receiver gone from QO-100 (seen while its sound still comes): the gesture is over, the setting counts again.
        if (gesteQo100 && sdrJoue && !q.cleSurQo100) gesteQo100 = false
        if (s != null && s.demandeQo100 && sdrJoue && !q.cleSurQo100) s.demandeQo100 = false
        return fr.f4ioz.satcombo.domain.SstvQo100.partage(r, sdrJoue, r == AUTO && runCatching { posteEntend() }.getOrDefault(false),
            q.cleSurQo100, q.satelliteLeve, gesteQo100, par, s?.demandeQo100 == true,
            par && (q.posteSurQo100 || runCatching { carteEstLaCle() }.getOrDefault(false)),
            runCatching { carteEstLaCle() }.getOrDefault(false))
    }

    /** The source for the block arriving ([sdrJoue]: the receiver's sound seen lately). */
    private fun choix(sdrJoue: Boolean): String = partage(sdrJoue).principal

    /** The second decoder hears QO-100 now (its sound came lately). */
    fun paralleleEcoute(): Boolean = parallele?.let { it.actif && it.derniereMs > 0 && horloge() - it.derniereMs < SON_VU_MS } == true

    /** Why the receiver's sound was taken for QO-100, in words ("" when QO-100 has no part in it). */
    fun raisonQo100(): String {
        // QO-100 is the second decoder's: this one is not on it for QO-100's sake.
        if (parallele?.actif == true && sourceActive != SDR) return ""
        val q = runCatching { stationQo100() }.getOrNull() ?: StationQo100()
        val r = source
        return fr.f4ioz.satcombo.domain.SstvQo100.raison(r, horloge() - sdrVuMs < SDR_VU_MS, r == AUTO && runCatching { posteEntend() }.getOrDefault(false),
            q.cleSurQo100, q.satelliteLeve, gesteQo100)
    }

    /** The sound card's blocks (the dongle's too when it is the card's source). */
    fun ecouteCarte(pcm: ShortArray, n: Int, rate: Int) {
        if (!actif) return
        if (choix(horloge() - sdrVuMs < SDR_VU_MS) != CARTE) return
        verse(CARTE, pcm, n, rate)
    }

    /**
     * The dongle's demodulated sound: this decoder's when it is its source; else the second decoder's on QO-100 when
     * [partage] gives it (the main decoder off: neither).
     */
    fun ecouteSdr(pcm: ShortArray, n: Int, rate: Int) {
        if (parallele != null) runCatching { suitQo100() }
        sdrVuMs = horloge()
        val s = parallele
        if (!actif) { s?.lache(); return }
        val p = partage(true)
        if (p.principal == SDR) { s?.lache(); verse(SDR, pcm, n, rate); return }
        if (s != null) { if (p.second) s.ecouteQo100(pcm, n, rate) else s.lache() }
    }

    // QO-100's reception seen on (the receiver playing on it) at the last block of the receiver.
    @Volatile private var qo100Vu = false

    /**
     * QO-100's narrow-band reception started, or started again (after it was switched off to free the receiver for a
     * pass, FT4 on a LEO…): its SSTV decoding back on by default, without a click, as « SSTV QO-100 » asks it
     * ([qo100Active]). Switched off by hand meanwhile, it stays off while QO-100 stays on: a short hole in the
     * receiver's sound (retuned, recentred) is no restart, only one of [QO100_ARRET_MS].
     * QO-100, 27/12/2026 20:25: switched off and on for FT4, its pictures no longer decoded until « SSTV QO-100 »
     * was clicked again. The DATV has nothing to do with it (not this receiver's sound).
     */
    private fun suitQo100() {
        // The receiver silent a while (stopped): QO-100 counts as off until it plays again.
        val vu = qo100Vu && horloge() - sdrVuMs < QO100_ARRET_MS
        val on = (runCatching { stationQo100() }.getOrNull() ?: StationQo100()).cleSurQo100
        qo100Vu = on
        if (on && !vu) qo100Active()
    }

    /**
     * QO-100's reception (re)started: SSTV decoding on, the second decoder asked for QO-100. The setting « Garder QO-100
     * en parallèle » is left as the operator put it; without it, « Auto » takes QO-100 as ever — never [gesteQo100] from
     * here: it would take the main decoder from a pass heard on the card.
     */
    fun qo100Active() {
        val s = parallele ?: return
        if (!actif) actif = true
        if (s.actif) s.demandeQo100 = true
        runCatching { journal("SSTV : réception QO-100 (re)lancée, décodage SSTV remis en marche" + (if (s.actif) " (« QO-100 en parallèle »)" else "")) }
    }

    /** The second decoder: the receiver's QO-100 sound, given by the main one. */
    fun ecouteQo100(pcm: ShortArray, n: Int, rate: Int) {
        if (!enParallele || !actif) return
        sdrVuMs = horloge()
        verse(SDR, pcm, n, rate)
    }

    /** A QO-100 SSTV channel's decoder: its channel's sound. */
    fun ecouteCanal(pcm: ShortArray, n: Int, rate: Int) {
        if (canal <= 0) return
        sdrVuMs = horloge()
        verse(SDR, pcm, n, rate)
    }

    /**
     * A picture heard from the receiver decoded again from its start from the transponder's IQ kept, when its sound
     * jumped ([RepriseIqPc]): told when a picture starts (its first line, ms), ends (its file, kept or not) or is
     * dropped.
     */
    interface Reprise {
        fun debut(debutMs: Long)
        fun fin(nom: String?, shot: SstvMeta.SstvShot?, mode: SstvMode, correctionHz: Double, ppm: Double)
        fun annule()
        /** The receiver stepped during the picture, the tones by [hz] ([SuiviVfoSstv]). */
        fun mouvement(hz: Double) {}
    }
    /** Set by whoever keeps the transponder's IQ (null: none). */
    @Volatile var reprise: Reprise? = null

    /**
     * Picture [live] decoded again ([r], its sound [pcm] at [rate]) from the IQ kept: kept as its « _r2 » beside it,
     * marked [SstvMeta.NOTE_REPRISE_IQ]; the gallery shows the better of the two. Its name, or null.
     */
    fun gardeReprise(live: SstvMeta.SstvShot, r: fr.f4ioz.satcombo.sstv.RedecodageSstv.Resultat, pcm: ShortArray, rate: Int, freqHz: Long): String? {
        val nom = garde(r.mode, r.pixels, r.lignes, r.complete, live.satName, live.timeMs, live.source, live.recording, live.locator, live.callsign,
            pcm to rate, note = SstvMeta.NOTE_REPRISE_IQ, entree = live.entree, ligne0Ms = live.ligne0Ms,
            horlogePpm = Math.round(r.derivePpm).toInt(), accordHz = Math.round(r.ecartHz).toInt(), freqHz = freqHz, canal = live.canal,
            variantDe = live.fileName)
        if (nom != null) _etat.update { it.copy(version = it.version + 1) }
        return nom
    }

    /**
     * Whether picture [live] decoded again ([r]) may be kept beside it: null when it may, else why not. Never one that
     * marks lower than the live one, nor one the rows of which sit shifted from the live one's (it began on another
     * picture's end), nor — the live one readable — one that does not look like it: the gallery would show it instead.
     */
    fun jugeReprise(live: SstvMeta.SstvShot, r: fr.f4ioz.satcombo.sstv.RedecodageSstv.Resultat): String? = verdictReprise(live, r).raison

    /** [jugeReprise] with both marks: the live picture's (the gallery's, its lost rows counted) and the reprise's. */
    class Verdict(val raison: String?, val noteDirect: Int?, val noteReprise: Int?)

    fun verdictReprise(live: SstvMeta.SstvShot, r: fr.f4ioz.satcombo.sstv.RedecodageSstv.Resultat): Verdict {
        val f = File(dossier, live.fileName)
        val img = runCatching { ImageIO.read(f) }.getOrNull() ?: return Verdict(null, null, null)
        val pd = IntArray(img.width * img.height).also { img.getRGB(0, 0, img.width, img.height, it, 0, img.width) }
        val h = r.lignes.coerceIn(1, r.mode.height)
        val pr = (if (nettoyage) runCatching { SstvNettoyage.nettoie(r.pixels, r.mode.width, r.mode.height, r.lignes) }.getOrDefault(r.pixels) else r.pixels)
            .copyOf(r.mode.width * h)
        // The live picture as the gallery marks it: its rows lost (a picture joined late, grey at the top) are no clean rows.
        val d = fr.f4ioz.satcombo.sstv.ClassementSstv.analyse(pd, img.width, img.height, r.mode.height, live.complete, live.trous)
        val x = fr.f4ioz.satcombo.sstv.ClassementSstv.analyse(pr, r.mode.width, h, r.mode.height, r.complete)
        return Verdict(fr.f4ioz.satcombo.sstv.VerdictReprise.juge(d, x), d.note, x.note)
    }

    /**
     * Picture [nom]'s mark, as the gallery gives it ([fr.f4ioz.satcombo.sstv.ClassementSstv], read on the file kept,
     * its lost rows counted): the one mark of a picture, shown and used everywhere — the second decoding started and
     * judged on it. Null when it cannot be read.
     */
    fun noteImage(nom: String): Int? = synchronized(notesImages) {
        notesImages[nom]?.let { return@synchronized it }
        val n = runCatching {
            val x = SstvMeta.decode(nom, File(dossier, SstvMeta.sidecarName(nom)).readText(Charsets.UTF_8))
            val img = ImageIO.read(File(dossier, nom))
            val px = IntArray(img.width * img.height); img.getRGB(0, 0, img.width, img.height, px, 0, img.width)
            fr.f4ioz.satcombo.sstv.ClassementSstv.analyse(px, img.width, img.height, SstvMode.byName(x.mode)?.height ?: img.height, x.complete, x.trous).note
        }.getOrNull() ?: return@synchronized null
        notesImages[nom] = n
        while (notesImages.size > 16) notesImages.remove(notesImages.keys.first())
        n
    }
    private val notesImages = LinkedHashMap<String, Int>()

    /**
     * What became of a picture's second decoding from the IQ ([RepriseIqPc]): the picture, both marks, the outcome in
     * French; written in its sidecar too ([SstvMeta.SstvShot.reprise]). For the page (null: none yet).
     */
    class SortReprise(val image: String, val noteDirect: Int?, val noteReprise: Int?, val texte: String, val ms: Long)
    @Volatile var derniereReprise: SortReprise? = null; private set

    /** [derniereReprise] for the page, null when none. */
    fun repriseJson(): org.json.JSONObject? = derniereReprise?.let { r ->
        org.json.JSONObject().put("image", r.image).put("noteDirect", r.noteDirect ?: org.json.JSONObject.NULL)
            .put("noteReprise", r.noteReprise ?: org.json.JSONObject.NULL).put("texte", r.texte).put("t", r.ms)
    }

    /**
     * The live mark for the page, one source: [QualiteSstv.Etat.noteFinale] is the gallery's once the picture is kept,
     * the live decoder's own estimate beside it ([QualiteSstv.Etat.noteDecodeur]) when it differed; the reprise's outcome.
     */
    fun notesJson(): org.json.JSONObject {
        val q = qualite()
        return org.json.JSONObject().put("note", q?.noteEstimee ?: org.json.JSONObject.NULL).put("noteFinale", q?.noteFinale ?: org.json.JSONObject.NULL)
            .put("noteDecodeur", q?.noteDecodeur ?: org.json.JSONObject.NULL).put("reprise", repriseJson() ?: org.json.JSONObject.NULL)
    }

    /** [RepriseIqPc]: the outcome of picture [image]'s second decoding, noted and written in its sidecar. */
    fun noteReprise(image: String, noteDirect: Int?, noteReprise: Int?, texte: String) {
        derniereReprise = SortReprise(image, noteDirect, noteReprise, texte, horloge())
        runCatching { synchronized(verrouFichiers) { SstvMeta.change(File(dossier, image)) { it.copy(reprise = texte) } } }
    }

    /**
     * A channel's decoder, between two pictures: its dial was moved so that every tone now arrives [hz] lower (its
     * station recentred, [CanauxSstvPc]); the tuning error it was correcting goes with it. Nothing under a picture.
     */
    @Synchronized fun sonDecale(hz: Double): Boolean {
        val d = decodeur ?: return false
        if (decodeMaintenant()) return false
        runCatching { d.recale(hz) }
        runCatching { calage?.sonDecale(hz) }
        return true
    }

    /** The tuning error the decoder corrects now (Hz, the tones that much above where they should be), null without one. */
    fun correctionHz(): Float? = decodeur?.correctionHz

    /**
     * Partial picture [partielle] is the start of [complete], kept just after it (the same picture heard twice, a channel
     * moved and heard again from further back): filed inside it as a picture put together is ([SstvMeta.SstvShot.reunieDans]),
     * hidden while it is there ([images]), back by itself if it is deleted. Nothing is deleted, the whole one left as it
     * is (not marked « put together »: undoing that deletes it).
     */
    fun rangeDoublon(partielle: String, complete: String): Boolean = synchronized(verrouFichiers) {
        val p = File(dossier, partielle); val c = File(dossier, complete)
        if (!p.isFile || !c.isFile) return@synchronized false
        SstvMeta.change(p) { it.copy(reunieDans = complete) }.also { if (it) _etat.update { e -> e.copy(version = e.version + 1) } }
    }

    /** A channel's decoder: where its channel listens now (sky Hz), written with each picture ([SstvMeta.SstvShot.freqHz]). */
    @Volatile var frequenceCanal: () -> Long = { 0L }
    /** A channel's decoder: how far behind the live stream its sound is (ms, its catch-up), taken off its pictures' times. */
    @Volatile var retardMs: () -> Long = { 0L }

    /** The second decoder no longer given the sound (the main one took it, the receiver left QO-100): it starts over later. */
    fun lache() { if (decodeur != null) oublie() }

    /** Every second: the second decoder silent for a while (the receiver stopped) lets its picture go. */
    fun ticSilence() { if (enParallele && decodeur != null && derniereMs > 0 && horloge() - derniereMs > 2 * SON_VU_MS) oublie() }

    /**
     * Told of every block the decoder is given, with its source ([SDR], [CARTE]) and rate: what SatMe-PC keeps as the
     * continuous recording of the sound the decoder hears ([SonStation]); runs before decoding, off the decoder's failures.
     */
    @Volatile var surSon: (String, ShortArray, Int, Int) -> Unit = { _, _, _, _ -> }

    @Synchronized private fun verse(src: String, pcm: ShortArray, n: Int, rate: Int) {
        val d = decodeur?.takeIf { sourceActive == src && rateActif == rate } ?: nouveau(src, rate)
        derniereMs = horloge()
        runCatching { surSon(src, pcm, n, rate) }
        chute?.let { c -> runCatching { c.pousse(pcm, n, rate, horloge()) } }
        // Kept before decoding: a picture ending in this block takes it all.
        runCatching { memoire?.ajoute(pcm, n) }
        runCatching { accord?.ajoute(pcm, n) }
        runCatching { qualite?.son(pcm, n) }
        runCatching { fskId?.ajoute(pcm, n) }
        if (!afc && calage != null) coupeAfc()
        val a = if (afc) calage ?: SstvAfc(rate).also { calage = it } else null
        runCatching { majModesAttendus() }
        runCatching {
            val suivi = suiviVfo
            val cible = runCatching { cibleAfc(src) }.getOrNull()?.let { c -> suivi?.surveille(c) ?: c }
            val nourrit: (ShortArray, Int) -> Unit = if (a != null) { p, k -> a.nourrit(d, p, k, cible) } else { p, k -> d.feed(p, k) }
            if (suivi == null) nourrit(pcm, n)
            else suivi.verse(d, pcm, n, runCatching { accordSon(src) }.getOrNull(), nourrit) { hz -> pasSuivi(hz, a) }
        }.onFailure { e ->
            val k = ++pannes
            _etat.update { it.copy(erreur = e.javaClass.simpleName + (if (k > 1) " ×$k" else "")) }
        }
        if (d.decoding) derniereActiviteMs = horloge()
    }

    /** A step of the receiver followed by the decoder ([SuiviVfoSstv]): the tuning's measures moved, the IQ reprise told, written down. */
    private fun pasSuivi(hz: Double, a: SstvAfc?) {
        runCatching { a?.sonDecale(hz) }
        runCatching { reprise?.mouvement(hz) }
        val dit = Math.round(hz)
        runCatching { journal("SSTV : réception déplacée pendant l’image, son ${if (dit > 0) "−$dit" else "+${-dit}"} Hz, suivi par le décodeur") }
    }

    /** A picture is being decoded now (the AI reading waits). */
    fun recoit(): Boolean = enCours != null

    /** Another source or rate: a fresh decoder (the picture under way is dropped). */
    private fun nouveau(src: String, rate: Int): SstvDecoder {
        // The tuning belonged to the old source: its receiver back where the operator left it.
        calage?.let { c -> runCatching { c.remiseAZero(cibleAfc(sourceActive)) } }
        calage = null
        sourceActive = src; rateActif = rate; attendusPour = "\u0000"
        derniereActiviteMs = horloge()
        enCours = null; pannes = 0; debutEnCoursMs = 0L
        memoire = SstvSon.Memoire(rate)
        accord = SstvAccord(rate)
        suiviVfo = SuiviVfoSstv(rate)
        fskId = fr.f4ioz.satcombo.sstv.FskId(rate) { idRecu(it) }
        val q = QualiteSstv(rate, horloge).also { qualite = it }
        _etat.update { it.copy(mode = "", lignes = 0, hauteur = 0, erreur = "") }
        return SstvDecoder(rate, ecouteur).also { it.forcedMode = force; it.continuous = continu; it.mesureLigne = { _, l, t, n, b -> q.ligne(l, t, n, b) }; decodeur = it }
    }

    /** Settings changed so that the decoder must start over (source, off). */
    @Synchronized private fun oublie() {
        runCatching { reprise?.annule() }
        calage?.let { c -> runCatching { c.remiseAZero(cibleAfc(sourceActive)) } }
        calage = null
        decodeur = null; memoire = null; accord = null; enCours = null; qualite = null; fskId = null; idAttendu = null; suiviVfo = null
        sourceActive = ""; rateActif = 0; derniereMs = 0L
        _etat.update { it.copy(mode = "", lignes = 0, hauteur = 0) }
    }

    // ------------------------------------------------------------------ the callsign sent after the picture (FSK ID)

    @Volatile private var fskId: fr.f4ioz.satcombo.sstv.FskId? = null
    /** The last picture kept (its file, when), for the identifier that follows it. */
    private var derniereGardee = ""; private var derniereGardeeMs = 0L
    /** An identifier heard while the decoder had not yet closed its picture: written on it when it is kept. */
    private var idAttendu: Pair<String, Long>? = null

    /**
     * An identifier heard (called while a block is fed): written in the sidecar of the picture just kept, shown under it.
     * One heard long after a picture is shown only — it belongs to none.
     */
    private fun idRecu(id: fr.f4ioz.satcombo.sstv.FskId.Id) {
        val t = horloge()
        if (enCours != null) { idAttendu = id.texte to t; return }
        val nom = derniereGardee.takeIf { it.isNotEmpty() && t - derniereGardeeMs <= ID_APRES_MS }
        if (nom != null) runCatching { SstvMeta.change(File(dossier, nom)) { it.copy(idFin = id.texte) } }
        _etat.update { it.copy(idFin = id.texte, idFinImage = nom.orEmpty()) }
        runCatching { journal("SSTV : identifiant de fin « ${id.texte} »" + (nom?.let { " ($it)" } ?: "") + ", décalage ${id.decalageHz} Hz") }
    }

    private val ecouteur = object : SstvDecoder.Listener {
        override fun onVis(mode: SstvMode) {
            runCatching { qualite?.debut(mode) }
            idAttendu = null
            _etat.update { it.copy(mode = mode.name, lignes = 0, hauteur = mode.height, erreur = "", idFin = "", idFinImage = "") }
        }
        override fun onVisRepare(vis: Int, mode: SstvMode?, bitCorrige: Int, accepte: Boolean) {
            val sat = runCatching { satelliteDe(sourceActive) }.getOrNull() ?: runCatching { contexte().satellite }.getOrDefault("")
            val m = mode?.name ?: "VIS $vis"
            val note = fr.f4ioz.satcombo.i18n.tf(if (accepte) "sstv_vis_corrige" else "sstv_vis_refuse", m, sat)
            _etat.update { it.copy(visNote = note) }
            runCatching { journal("SSTV : $note (bit ${if (bitCorrige < 0) "—" else bitCorrige.toString()})") }
        }
        override fun onProgress(mode: SstvMode, pixels: IntArray, linesDone: Int) {
            // When this picture began (its row 0), once: a picture continued after a lost sync keeps its own.
            val d = decodeur
            if (debutEnCoursMs == 0L && d != null && rateActif > 0) {
                debutEnCoursMs = horloge() - runCatching { retardMs() }.getOrDefault(0L) - (d.echantillons - d.debutImage).coerceAtLeast(0L) * 1000L / rateActif
                enCoursEntete = d.avecEntete
                // Joined late (no header): its row 0 may be up to a picture's length earlier — the IQ kept from there.
                // The receiver's sound, directly or through the card that is the receiver (the main decoder fed so: QO-100, 27/12/2026).
                if (sourceActive == SDR || (sourceActive == CARTE && runCatching { carteEstLaCle() }.getOrDefault(false)))
                    runCatching { reprise?.debut(if (d.avecEntete) debutEnCoursMs else debutEnCoursMs - Math.round(mode.frameSeconds * 1000)) }
            }
            enCours = mode to pixels.copyOf()
            runCatching { qualite?.image(pixels, mode.width, linesDone.coerceAtMost(mode.height)) }
            _etat.update { it.copy(mode = mode.name, lignes = linesDone, hauteur = mode.height, version = it.version + 1) }
        }
        override fun onImage(mode: SstvMode, pixels: IntArray, linesDone: Int, complete: Boolean) {
            val c = runCatching { contexte() }.getOrDefault(Contexte())
            val h = runCatching { horsAntenne(sourceActive) }.getOrNull()
            runCatching { qualite?.image(pixels, mode.width, linesDone.coerceAtMost(mode.height), force = true); qualite?.fin() }
            enCours = null
            // Its start, for the countdown to the next picture (one begun on its header only: one joined late says nothing of the rhythm).
            if (debutEnCoursMs > 0L && enCoursEntete && h?.genre != ESSAI) synchronized(debuts) {
                debuts += Triple(debutEnCoursMs, runCatching { satelliteDe(sourceActive) }.getOrNull() ?: c.satellite, mode.name)
                while (debuts.size > 40) debuts.removeAt(0)
            }
            debutEnCoursMs = 0L
            // The test generator's pictures: seen while they come, never in the gallery (nor anything fed from it).
            if (h?.genre == ESSAI) { runCatching { reprise?.annule() }; _etat.update { it.copy(mode = "", lignes = 0, essais = it.essais + 1, version = it.version + 1) }; return }
            // The satellite of the sound that made it; the campaign's note only on the campaign's satellite.
            val sat = runCatching { satelliteDe(sourceActive) }.getOrNull() ?: c.satellite
            // A picture held while its sync was lost ends where it was given up, not now.
            val d = decodeur
            val avantMs = if (d != null && rateActif > 0) (d.echantillons - d.finTrame).coerceAtLeast(0L) * 1000L / rateActif else 0L
            val finMs = (h?.momentMs ?: (horloge() - runCatching { retardMs() }.getOrDefault(0L))) - avantMs
            val ligne0 = if (d != null && rateActif > 0) finMs - (d.finTrame - d.debutImage).coerceAtLeast(0L) * 1000L / rateActif else 0L
            // A recording played back: kept, marked, at the time it was received; no « new picture » for it.
            val nom = if (linesDone >= minLignes(mode)) garde(mode, pixels, linesDone, complete, sat, finMs,
                if (h != null) RELECTURE else "live", if (h != null) h.fichier else if (sat == c.satellite) c.enregistrement else "", c.locator, c.indicatif,
                sonDe(decodeur, memoire), note = if (h == null && sat == c.satellite) c.note else "", entree = sourceActive,
                trous = d?.trous.orEmpty(), ligne0Ms = ligne0,
                horlogePpm = if (d != null && d.horlogeCorrigee && !d.ecartHorlogePpm.isNaN()) Math.round(d.ecartHorlogePpm).toInt() else 0,
                accordHz = d?.correctionHz?.let { Math.round(it) } ?: 0,
                freqHz = if (canal > 0) runCatching { frequenceCanal() }.getOrDefault(0L) else 0L, canal = canal,
                // Its sound's losses: noted when the card's block was read, a moment before the decoder heard it.
                sonPerduMs = if (sourceActive == CARTE && h == null && ligne0 > 0L) runCatching { perteEntre(ligne0 - 2_000L, finMs) }.getOrDefault(0L) else 0L) else null
            // Joined late (no header): the sound before it, still in memory, taken now; looked back into after.
            val tardive = if (nom != null && d != null && !d.avecEntete) runCatching { sonAvant(d, mode, memoire) }.getOrNull() else null
            // One mark per picture: the gallery's, read on the file kept, from now on the one shown (and the reprise's).
            if (nom != null) runCatching { qualite?.fixeNote(noteImage(nom)) }
            // Its sound jumped (recentred, retuned): decoded again from the IQ kept, in the background.
            if (h == null) runCatching {
                val s = nom?.let { SstvMeta.decode(it, File(dossier, SstvMeta.sidecarName(it)).readText(Charsets.UTF_8)) }
                // Its clock as measured on its pulses, corrected or not (NaN: too few pulses to say).
                reprise?.fin(nom, s, mode, (d?.correctionHz ?: 0f).toDouble(), d?.ecartHorlogePpm ?: Double.NaN)
            } else runCatching { reprise?.annule() }
            if (nom != null) runCatching {
                val s = SstvMeta.decode(nom, File(dossier, SstvMeta.sidecarName(nom)).readText(Charsets.UTF_8))
                if (tardive != null) rattrapeEnFond(s, tardive)
                else if (SstvSon.fichier(File(dossier, nom)).isFile) imageGardee(dossier, s)
                if (h == null) nouvelleImage(nom, s)
            }
            _etat.update { it.copy(mode = "", lignes = 0, derniere = if (h == null) nom ?: it.derniere else it.derniere,
                gardees = it.gardees + (if (nom != null) 1 else 0), version = it.version + 1) }
            if (nom != null && h == null) derniereImageMs = horloge()
            if (nom != null) { derniereGardee = nom; derniereGardeeMs = horloge() }
            // Its identifier came before the decoder closed the picture (the last lines' wait): it is this picture's.
            val avant = idAttendu?.takeIf { horloge() - it.second <= ID_AVANT_MS }?.first
            idAttendu = null
            if (avant != null) {
                if (nom != null) runCatching { SstvMeta.change(File(dossier, nom)) { it.copy(idFin = avant) } }
                _etat.update { it.copy(idFin = avant, idFinImage = nom.orEmpty()) }
            }
        }
    }

    // ------------------------------------------------------------------ the next picture

    /** When the picture arriving began (UTC ms, 0: none), and whether on its header. */
    @Volatile private var debutEnCoursMs = 0L
    @Volatile private var enCoursEntete = false
    /** The starts of the pictures received on their header: when, the satellite, the mode. */
    private val debuts = ArrayList<Triple<Long, String, String>>()

    /**
     * The countdown to the next picture of [sat] ([ProchaineImageSstv]):
     * the starts received since [aosMs] (the pass's AOS; else the last half
     * hour), the picture arriving, [horaire] the announced timetable
     * (« 36 s on / 2 min off », "" none), [losMs] the pass's LOS.
     */
    fun prochaine(sat: String, aosMs: Long?, losMs: Long?, horaire: String = "", modeAnnonce: String = ""): ProchaineImageSstv.Etat {
        val t = horloge()
        val depuis = (aosMs ?: (t - 30 * 60_000L)) - 60_000L
        fun n(x: String) = x.lowercase().filter { it.isLetterOrDigit() }
        val l = synchronized(debuts) { debuts.filter { n(it.second) == n(sat) && it.first >= depuis } }
        val d = decodeur
        val m = d?.currentMode
        val ec = if (m != null && debutEnCoursMs > 0L) ProchaineImageSstv.EnCours(debutEnCoursMs, _etat.value.lignes, m) else null
        val mode = m ?: l.lastOrNull()?.third?.let { SstvMode.byName(it) } ?: SstvMode.byName(modeAnnonce)
        return ProchaineImageSstv.etat(t, l.map { it.first }, ec, fr.f4ioz.satcombo.sstv.HoraireDiapos.periodeOuNull(horaire), losMs, mode)
    }

    // ------------------------------------------------------------------ by hand

    /** Starts a picture now, without its header: in [mode], else the mode forced. Null when started, else why not. */
    @Synchronized fun cale(mode: SstvMode? = null, enRoute: Boolean = false): String? {
        val m = mode ?: force ?: return "choisir un mode d'abord"
        val d = decodeur?.takeIf { horloge() - derniereMs < SON_VU_MS } ?: return "aucun son n'arrive au décodeur SSTV"
        runCatching { d.forceStart(m, enRoute) }.onFailure { return it.javaClass.simpleName }
        runCatching { qualite?.debut(m) }
        return null
    }

    /**
     * « Prise en route » for the QO-100 search ([RechercheLargeSstvPc]): a picture it saw where this decoder listens,
     * in [mode], its tones about [ecartHz] above where they should be, started now without its header — unless a
     * picture is under way already. Null when started, else why not.
     */
    @Synchronized fun prendEnRoute(mode: SstvMode, ecartHz: Double): String? {
        val d = decodeur ?: return "aucun son n'arrive au décodeur SSTV"
        if (decodeMaintenant()) return "une image est déjà en cours"
        // A picture held while its pulses are lost may go on: forcing a start cut it (written with the new tuning).
        if (d.tientImage) return "une image attend le retour de ses tops"
        // The search's error, from where the receiver listens, set once as the decoder's own (not added to it).
        if (ecartHz != 0.0) runCatching { d.recale(0.0, ecartHz) }
        // Joined midway: followed as a picture joined late, its rows put back at their true height at its end.
        return cale(mode, enRoute = true)
    }

    /** The tuning off: the receiver back, the decoder left alone. */
    @Synchronized private fun coupeAfc() {
        calage?.let { c -> runCatching { c.remiseAZero(cibleAfc(sourceActive)) } }
        calage = null
        decodeur?.mesureSync = null
    }

    /** The tuning's « reset »: the receiver back where the operator left it, the measurements forgotten. */
    @Synchronized fun remiseAZeroAfc() {
        // Its move back is its own (the decoder told by it), not a step to follow.
        calage?.let { c -> runCatching { c.remiseAZero(cibleAfc(sourceActive)?.let { x -> suiviVfo?.surveille(x) ?: x }) } }
    }

    /** The tuning for the page: on, measured, applied, and what to do by hand. */
    class Calage(val actif: Boolean, val mesureHz: Int?, val totalHz: Int, val applique: Boolean, val sens: Int,
                 val visHz: Int?, val corrections: Int, val voie: String, val conseil: String)

    fun calage(voie: String): Calage {
        val e = calage?.etat ?: SstvAfc.Etat()
        val frais = derniereMs > 0 && horloge() - derniereMs < SON_VU_MS
        val m = if (frais) e.mesureHz else null
        return Calage(afc, m, e.totalHz, e.applique, e.sens, e.visHz, e.corrections, voie, conseilAfc(afc, m, e.applique, e.sens))
    }

    /** Ends the picture under way (kept when it has enough lines) and listens again. */
    @Synchronized fun abandonne() {
        val d = decodeur ?: return
        runCatching { d.abort() }
        enCours = null
        _etat.update { it.copy(mode = "", lignes = 0) }
    }

    /** The live reception quality while the sound arrives; null when none comes. */
    fun qualite(): QualiteSstv.Etat? = qualite?.etat?.takeIf { derniereMs > 0 && horloge() - derniereMs < SON_VU_MS }

    /** An end identifier is being received now (its header was heard, its text is still coming). */
    fun idEnCours(): Boolean = fskId?.enLecture == true && derniereMs > 0 && horloge() - derniereMs < SON_VU_MS

    /** The decoder's state for the page. */
    class Ecoute(val decodage: Boolean, val mode: String, val progres: Float, val niveau: Float, val ecartHz: Int?,
                 val ecartSyncHz: Int?, val spectre: FloatArray?, val depuisMs: Long)

    fun ecoute(): Ecoute {
        val d = decodeur
        val a = accord
        val vu = derniereMs
        val frais = vu > 0 && horloge() - vu < SON_VU_MS
        return Ecoute(d?.decoding == true, d?.armedMode?.name.orEmpty(), d?.progress ?: 0f,
            if (frais) a?.niveau ?: 0f else 0f,
            d?.correctionHz?.takeIf { it != 0f }?.let { Math.round(it) },
            if (frais) a?.ecartSyncHz else null, if (frais) a?.spectre else null,
            if (vu == 0L) -1L else horloge() - vu)
    }

    /**
     * What to tell the operator when the decoder hears nothing useful: the
     * source has no sound, a muted or saturated one. Null when all is well.
     * [carteActive]: the sound card runs; [sdrActive]: the dongle receives.
     */
    fun conseil(carteActive: Boolean, sdrActive: Boolean): String? {
        if (!actif) return "Décodage SSTV coupé : le cocher ci-dessous (ou onglet Son)."
        val e = ecoute()
        if ((e.depuisMs < 0 || e.depuisMs > SON_VU_MS) && paralleleEcoute())
            return "QO-100 est décodé à part (« QO-100 en parallèle ») ; ce décodeur attend le son de la carte pour un passage."
        if (e.depuisMs < 0 || e.depuisMs > SON_VU_MS) return when (source) {
            SDR -> if (sdrActive) "La clé SDR reçoit mais ne donne pas de son (METEOR ou radiosondes ?) : la démarrer depuis l'onglet SDR."
                else "Source « clé SDR » : la clé n'est pas démarrée (onglet SDR)."
            CARTE -> if (carteActive) "La carte son ne donne rien : vérifier la carte choisie (onglet Son)."
                else "Source « carte son » : la carte n'est pas démarrée — la choisir dans « Source » (Réception)."
            else -> "Aucun son n'arrive : choisir une carte son dans « Source » (Réception), ou démarrer la clé SDR (onglet SDR)."
        }
        if (e.niveau < 0.003f) return "Le son de la " + nomSource(sourceActive) + " est presque muet : monter le volume ou le gain."
        if (e.niveau > 0.97f) return "Le son de la " + nomSource(sourceActive) + " sature : baisser le niveau."
        return null
    }

    // ------------------------------------------------------------------ pictures

    private fun sonDe(d: SstvDecoder?, m: SstvSon.Memoire?): Pair<ShortArray, Int>? {
        if (d == null || m == null) return null
        val rateEntree = m.rate * m.facteur
        return runCatching { m.extrait(d.debutTrame, d.finTrame + rateEntree / 2) to m.rate }.getOrNull()
    }

    /** Shared by the main decoder and the second one: the same gallery, never two pictures under one name. */
    private val verrouFichiers get() = VERROU_GALERIE

    // ------------------------------------------------------------------ a picture joined late

    /**
     * A picture joined late, decoded again from its true start ([DebutTardif]), handed to whoever keeps the
     * gallery's corrections: kept only when it marks better (as the automatic re-decoding). True when kept.
     */
    @Volatile var rattrapage: (File, SstvMeta.SstvShot, fr.f4ioz.satcombo.sstv.CorrectionsGalerie.Version) -> Boolean = { _, _, _ -> false }

    /** The sound before a picture joined late and the picture's own, at the memory's rate: where its first block received begins, its line period, its tones' offset. */
    private class SonAvant(val mode: SstvMode, val pcm: ShortArray, val rate: Int, val recu: Double, val periode: Double, val ecartHz: Double, val ppm: Double)

    /** Picture's sound from a whole picture's length before its first block received (as far as still kept); null without enough. */
    private fun sonAvant(d: SstvDecoder, mode: SstvMode, m: SstvSon.Memoire?): SonAvant? {
        if (m == null || rateActif <= 0) return null
        val p = d.periodeLigne.takeIf { it > 0 } ?: return null
        val recu = if (d.lignesAvant > 0) d.debutRecu else d.debutImage
        val de = maxOf(m.premier(), (recu - (mode.blocks + 2) * p - 3.0 * rateActif).toLong())
        if (recu - de < 2 * p) return null
        val pcm = m.extrait(de, d.finTrame + rateActif / 2)
        if (pcm.isEmpty()) return null
        val ppm = if (d.horlogeCorrigee && !d.ecartHorlogePpm.isNaN()) d.ecartHorlogePpm else 0.0
        return SonAvant(mode, pcm, m.rate, (recu - de).toDouble() / m.facteur, p / m.facteur, d.correctionHz.toDouble(), ppm)
    }

    /** Low priority, one at a time: the decoder never waits for it. */
    private val filRattrapage by lazy { fr.f4ioz.satcombo.sstv.RedecodageAuto.filBas("sstv-debut-tardif") }

    /**
     * In the background: picture [s] joined late looked back for in [a] — its pulses, its header —, decoded
     * again from its true start and kept when better ([rattrapage]); its own sound then starts there. Then
     * the automatic re-decoding as for any picture ([imageGardee]).
     */
    private fun rattrapeEnFond(s: SstvMeta.SstvShot, a: SonAvant) {
        val d = dossier
        runCatching { filRattrapage(Runnable {
            runCatching {
                val r = fr.f4ioz.satcombo.sstv.DebutTardif.rattrape(a.pcm, a.rate, a.mode, a.recu, a.periode, a.ecartHz, centrePpm = a.ppm)
                if (r != null) {
                    val png = File(d, s.fileName)
                    synchronized(verrouFichiers) { if (png.isFile) SstvSon.ecritWav(SstvSon.fichier(png), a.pcm.copyOfRange(r.extraitDe, a.pcm.size), a.rate) }
                    val m = a.mode
                    val px = fr.f4ioz.satcombo.sstv.SstvNettoyage.nettoie(r.resultat.pixels, m.width, m.height, r.resultat.lignes)
                    val garde = runCatching { rattrapage(d, s, fr.f4ioz.satcombo.sstv.CorrectionsGalerie.Version(px, m.width, m.height, r.resultat.lignes,
                        fr.f4ioz.satcombo.sstv.CorrectionsGalerie.Methode.SON, r.resultat)) }.getOrDefault(false)
                    runCatching { journal("SSTV : image prise en route (${s.fileName}) : ${r.debut.blocsAvant * m.linesPerBlock} lignes retrouvées avant" +
                        (if (r.debut.entete) ", en-tête compris" else "") + (if (garde) ", version complète gardée" else ", version reçue meilleure")) }
                }
            }
            runCatching { if (SstvSon.fichier(File(d, s.fileName)).isFile) imageGardee(d, s) }
        }) }.onFailure { runCatching { imageGardee(d, s) } }
    }

    /** A picture received: PNG, sidecar and its own sound, named as on the phone; a second decoding never overwrites the first. */
    private fun garde(mode: SstvMode, pixels: IntArray, lignes: Int, complete: Boolean, sat: String, quandMs: Long,
                      origine: String, enregistrement: String, locator: String, indicatif: String,
                      son: Pair<ShortArray, Int>?, recale: Boolean = false, note: String = "", entree: String = "",
                      trous: List<IntRange> = emptyList(), ligne0Ms: Long = 0L, sonPerduMs: Long = 0L, reunion: List<String> = emptyList(), nettoie: Boolean = nettoyage,
                      horlogePpm: Int = 0, accordHz: Int = 0, freqHz: Long = 0L, canal: Int = 0,
                      /** Kept as a second decoding of this picture: its name with « _r2 » (« _r3 »…). */
                      variantDe: String? = null): String? = synchronized(verrouFichiers) {
        dossier.mkdirs()
        val px = if (nettoie) runCatching { SstvNettoyage.nettoie(pixels, mode.width, mode.height, lignes) }.getOrDefault(pixels) else pixels
        var nom = SstvMeta.fileName(sat.ifBlank { "SAT" }, quandMs, mode.name, complete)
        var v = 0
        if (variantDe != null) {
            val base = variantDe.removeSuffix(".png").replace(Regex("_r\\d+$"), "")
            v = 2
            while (File(dossier, base + "_r" + v + ".png").exists() && v < 99) v++
            nom = base + "_r" + v + ".png"
        } else while (File(dossier, nom).exists() && v < 99) nom = SstvMeta.fileName(sat.ifBlank { "SAT" }, quandMs, mode.name, complete, variante = ++v + 1)
        val h = lignes.coerceIn(1, mode.height)
        val img = BufferedImage(mode.width, h, BufferedImage.TYPE_INT_RGB)
        img.setRGB(0, 0, mode.width, h, px, 0, mode.width)
        val png = File(dossier, nom)
        if (runCatching { ImageIO.write(img, "png", png) }.isFailure) return null
        val meta = SstvMeta.SstvShot(fileName = nom, satName = sat, timeMs = quandMs, mode = mode.name, complete = complete,
            redecodeMs = if (origine == "file") horloge() else 0L, recale = recale,
            locator = locator, callsign = indicatif, source = origine, recording = enregistrement, note = note, entree = entree,
            trous = trous, ligne0Ms = ligne0Ms, sonPerduMs = sonPerduMs, reunion = reunion, horlogePpm = horlogePpm, accordHz = accordHz,
            freqHz = freqHz, canal = canal)
        runCatching { File(dossier, SstvMeta.sidecarName(nom)).writeText(SstvMeta.encode(meta), Charsets.UTF_8) }
        son?.let { (pcm, rate) -> if (pcm.isNotEmpty()) runCatching { SstvSon.ecritWav(SstvSon.fichier(png), pcm, rate) } }
        nom
    }

    /** What this decoder hears now comes from QO-100, on the air (no recording played back, no test generator). */
    fun entendQo100(): Boolean = runCatching { horsAntenne(sourceActive) }.getOrNull() == null &&
        (runCatching { satelliteDe(sourceActive) }.getOrNull() ?: runCatching { contexte().satellite }.getOrDefault("")) == QO100

    /** The picture arriving, as PNG; null when none. */
    fun imageEnCours(): ByteArray? {
        val (m, px) = enCours ?: return null
        val h = _etat.value.lignes.coerceIn(1, m.height)
        // The whole frame at its own size, the lines still to come dark, the line arriving marked:
        // the picture fills in from the top, never stretched.
        val img = BufferedImage(m.width, m.height, BufferedImage.TYPE_INT_RGB)
        img.setRGB(0, 0, m.width, h, px, 0, m.width)
        if (h < m.height) {
            val g = img.createGraphics()
            g.color = java.awt.Color(0x0E, 0x17, 0x20); g.fillRect(0, h, m.width, m.height - h)
            g.color = java.awt.Color(0x3F, 0xE0, 0xC8); g.fillRect(0, h, m.width, 1)
            g.dispose()
        }
        val o = java.io.ByteArrayOutputStream()
        ImageIO.write(img, "png", o)
        return o.toByteArray()
    }

    /**
     * The pictures kept, newest first, with what their sidecars say — the
     * partial ones put together in another ([reunit]) left out while it is
     * there (see [imagesToutes]).
     */
    fun images(): List<SstvMeta.SstvShot> = imagesToutes().let { l ->
        val noms = l.mapTo(HashSet()) { it.fileName }
        l.filter { it.reunieDans.isEmpty() || it.reunieDans !in noms }
    }

    /** Every picture kept, the partial ones put together in another too. */
    fun imagesToutes(): List<SstvMeta.SstvShot> =
        (dossier.listFiles { f -> f.name.endsWith(".png") } ?: emptyArray())
            .also { l -> if (lues.size > l.size + 500) lues.clear() }
            .map { f ->
                val m = File(dossier, SstvMeta.sidecarName(f.name))
                val cle = m.lastModified() to m.length()
                lues[f.name]?.takeIf { it.first == cle && System.currentTimeMillis() - cle.first > 5_000L }?.second ?: run {
                    val s = SstvMeta.decode(f.name, runCatching { m.readText() }.getOrNull())
                    (if (s.timeMs <= 0L) s.copy(timeMs = f.lastModified()) else s).also { lues[f.name] = cle to it }
                }
            }
            .sortedByDescending { it.timeMs }

    /** Each picture's sidecar as read, with its date and size: thousands of files not opened again at each request. */
    private val lues = java.util.concurrent.ConcurrentHashMap<String, Pair<Pair<Long, Long>, SstvMeta.SstvShot>>()

    /** A picture's file: the PNG, its sound (.wav) or its GIF; only a plain name inside the folder. */
    fun fichier(nom: String): File? {
        val n = File(nom).name
        if (n != nom || n.startsWith('.') || !(n.endsWith(".png") || n.endsWith(".wav") || n.endsWith(".gif"))) return null
        return File(dossier, n).takeIf { it.isFile }
    }

    /** Removes a picture with its sidecar, sound and GIF. */
    /** A picture named after another satellite (its sidecar only: the file keeps its name). False when not found. */
    fun renommeSatellite(nom: String, sat: String): Boolean {
        val png = fichier(nom)?.takeIf { it.name.endsWith(".png") } ?: return false
        return synchronized(verrouFichiers) { SstvMeta.changeSatellite(png, sat) }
    }

    fun supprime(nom: String): Boolean {
        val png = fichier(nom)?.takeIf { it.name.endsWith(".png") } ?: return false
        // A picture put together: its partial ones back in the gallery.
        runCatching { libereMorceaux(png.name) }
        runCatching { File(dossier, SstvMeta.sidecarName(png.name)).delete() }
        runCatching { SstvSon.fichier(png).delete() }
        runCatching { SstvSon.gif(png).delete() }
        // Its corrected version with it (a fused picture of its group stays: the other copies made it too).
        runCatching { fr.f4ioz.satcombo.sstv.CorrectionsGalerie.dossier(dossier).let { d -> val c = File(d, fr.f4ioz.satcombo.sstv.CorrectionsGalerie.nomCorrigee(png.name)); File(d, c.name.removeSuffix(".png") + ".meta").delete(); c.delete() } }
        // Its colour's and IA's versions, and its switches.
        runCatching { fr.f4ioz.satcombo.sstv.RetouchesGalerie.oublie(dossier, png.name) }
        return png.delete()
    }

    // ------------------------------------------------------------------ put together

    /** The pass recording named in a picture's sidecar, when still kept (set by whoever keeps them). */
    @Volatile var enregistrementDe: (String) -> File? = { null }

    /** The partial pictures put together in [nom] marked so no longer (their sidecars). */
    private fun libereMorceaux(nom: String) = synchronized(verrouFichiers) {
        val s = SstvMeta.decode(nom, runCatching { File(dossier, SstvMeta.sidecarName(nom)).readText() }.getOrNull())
        for (m in s.reunion) File(dossier, File(m).name).takeIf { it.isFile }?.let { f -> SstvMeta.change(f) { if (it.reunieDans == nom) it.copy(reunieDans = "") else it } }
    }

    /** The other half of partial picture [nom], when it has one ([ReunionSstv.paires]). */
    fun partenaire(nom: String): SstvMeta.SstvShot? = ReunionSstv.partenaire(images().filter { it.source != ESSAI }, nom)

    /** Picture [s]'s pixels at its mode's full height (rows not received grey), or null. */
    private fun morceau(s: SstvMeta.SstvShot, m: SstvMode): ReunionSstv.Morceau? {
        val img = runCatching { ImageIO.read(File(dossier, s.fileName)) }.getOrNull() ?: return null
        if (img.width != m.width) return null
        val h = minOf(img.height, m.height)
        val px = IntArray(m.width * m.height) { ReunionSstv.GRIS }
        img.getRGB(0, 0, m.width, h, px, 0, m.width)
        return ReunionSstv.Morceau(px, h, s.trous)
    }

    /** Both pictures' sound as one: their own `.wav`s, else the pass recording around them; null when none. */
    private fun sonReuni(a: SstvMeta.SstvShot, b: SstvMeta.SstvShot, m: SstvMode): ReunionSstv.Son? {
        fun propre(s: SstvMeta.SstvShot) = SstvSon.litWav(SstvSon.fichier(File(dossier, s.fileName)))?.let { (pcm, r) -> ReunionSstv.sonDe(s, pcm, r) }
        val sa = propre(a); val sb = propre(b)
        if (sa != null && sb != null && sa.rate == sb.rate) return ReunionSstv.colle(sa, sb)
        // The pass recording: from a picture's length before the first one's end to the second one's end.
        val f = a.recording.ifBlank { b.recording }.takeIf { it.isNotBlank() }?.let { runCatching { enregistrementDe(it) }.getOrNull() } ?: return sa ?: sb
        val debutEnr = SstvMeta.debutEnregistrement(f.name).takeIf { it > 0L } ?: return sa ?: sb
        val (pcm, r) = SstvSon.litWav(f) ?: return sa ?: sb
        val de = ((a.ligne0Ms.takeIf { it > 0L } ?: (a.timeMs - (m.frameSeconds * 1000).toLong())) - 3_000L - debutEnr) * r / 1000L
        val a1 = ((b.timeMs + 1_500L - debutEnr) * r / 1000L)
        val i0 = de.coerceIn(0L, pcm.size.toLong()).toInt(); val i1 = a1.coerceIn(0L, pcm.size.toLong()).toInt()
        if (i1 - i0 < r) return sa ?: sb
        return ReunionSstv.Son(pcm.copyOfRange(i0, i1), r, debutEnr + i0 * 1000L / r)
    }

    /**
     * Partial pictures [nomA] and [nomB] put together in one ([ReunionSstv]):
     * kept as a picture of its own (its sound too), the two marked
     * « put together » and hidden while it is there. Its name, else why not.
     */
    fun reunit(nomA: String, nomB: String): Result<String> = runCatching {
        val tout = imagesToutes()
        val (a, b) = listOf(tout.firstOrNull { it.fileName == nomA } ?: error("introuvable"), tout.firstOrNull { it.fileName == nomB } ?: error("introuvable"))
            .sortedBy { it.timeMs }.let { it[0] to it[1] }
        if (!ReunionSstv.peutReunir(a, b)) error("pas_reunissables")
        val m = SstvMode.byName(a.mode) ?: error("mode")
        val pa = morceau(a, m) ?: error("illisible"); val pb = morceau(b, m) ?: error("illisible")
        val son = sonReuni(a, b, m)
        val r = ReunionSstv.reunit(m, pa, pb, son, ReunionSstv.decalageTemps(m, a, b)) ?: error("non_placee")
        val pcm = son?.let { it.pcm to it.rate }
        val nom = garde(m, r.px, r.lignes, r.complete, a.satName, b.timeMs, a.source, a.recording.ifBlank { b.recording }, a.locator.ifBlank { b.locator },
            a.callsign.ifBlank { b.callsign }, pcm, note = a.note.ifBlank { b.note }, entree = a.entree, trous = r.trous,
            ligne0Ms = a.ligne0Ms, reunion = listOf(a.fileName, b.fileName), nettoie = false) ?: error("ecriture")
        synchronized(verrouFichiers) { for (s in listOf(a, b)) SstvMeta.change(File(dossier, s.fileName)) { it.copy(reunieDans = nom) } }
        _etat.update { it.copy(version = it.version + 1) }
        nom
    }

    /** Picture [nom] put together undone: it is deleted, its partial ones come back. */
    fun separe(nom: String): Boolean {
        val s = imagesToutes().firstOrNull { it.fileName == nom }?.takeIf { it.reunion.isNotEmpty() } ?: return false
        return supprime(s.fileName).also { _etat.update { it.copy(version = it.version + 1) } }
    }

    /**
     * At a pass's end: every pair of partial pictures received from [deMs]
     * to [aMs] that are one picture, put together ([reunit]). The names made.
     */
    fun reunitPartielles(deMs: Long, aMs: Long): List<String> =
        ReunionSstv.paires(images().filter { it.timeMs in deMs..aMs && !horsAntenne(it) })
            .mapNotNull { (a, b) -> reunit(a.fileName, b.fileName).getOrNull() }

    // ------------------------------------------------------------------ decoded again

    @Volatile private var annuleRedecode = false

    fun annuleRedecodage() { annuleRedecode = true }

    /**
     * Decodes a recording again (a WAV; or a picture's own sound when [origine]
     * is that picture), in the background. Null when started, else why not.
     */
    fun redecode(f: File, origine: SstvMeta.SstvShot? = null, zone: LongRange? = null): String? {
        if (_etat.value.redecodeProgres >= 0f) return "un décodage est déjà en cours"
        if (!f.isFile) return "fichier introuvable"
        if (!f.name.endsWith(".wav", ignoreCase = true)) return "seuls les WAV se décodent ici (un MP3 du téléphone : le décoder sur le téléphone)"
        annuleRedecode = false
        _etat.update { it.copy(redecode = f.name, redecodeProgres = 0f, redecodeImages = 0, erreur = "") }
        thread(isDaemon = true, name = "satme-sstv-redecode") {
            val n = runCatching { decodeFichier(f, origine, zone) }.getOrElse { e ->
                _etat.update { it.copy(erreur = "décodage : " + (e.message ?: e.javaClass.simpleName)) }; -1
            }
            _etat.update { it.copy(redecodeProgres = -1f, redecodeImages = n.coerceAtLeast(0)) }
        }
        return null
    }

    /**
     * Blocking: the pictures found in [f], or only in [zone] (ms from its start: « Décoder cette zone en SSTV »);
     * those found in a zone are noted [SstvMeta.NOTE_ENREGISTREMENT].
     */
    fun decodeFichier(f: File, origine: SstvMeta.SstvShot? = null, zone: LongRange? = null): Int {
        val ais0 = javax.sound.sampled.AudioSystem.getAudioInputStream(f)
        val voulu = javax.sound.sampled.AudioFormat(ais0.format.sampleRate, 16, 1, true, false)
        val ais = if (ais0.format.matches(voulu)) ais0 else javax.sound.sampled.AudioSystem.getAudioInputStream(voulu, ais0)
        val rate = voulu.sampleRate.toInt()
        val totalFichier = ais0.frameLength.takeIf { it > 0 } ?: (f.length() / 2)
        // A zone: the samples before it are skipped, those after it never read.
        val saut = zone?.let { (it.first * rate / 1000).coerceIn(0L, totalFichier) } ?: 0L
        val limite = zone?.let { (it.last * rate / 1000).coerceIn(saut, totalFichier) } ?: totalFichier
        val total = (limite - saut).coerceAtLeast(1L)
        val sat = origine?.satName?.ifBlank { null } ?: f.name.removePrefix("SatMe_").substringBefore("_").ifBlank { "SAT" }
        // When the sound starts: a picture's own sound ends half a second after it; a recording's start is in its name.
        val debut = if (origine != null && origine.timeMs > 0L) origine.timeMs - (totalFichier * 1000 / rate - 500)
            else SstvMeta.debutEnregistrement(f.name).takeIf { it > 0L }?.let { it + (zone?.first ?: 0L) }
        // The same pictures received live: their exact time and place.
        val directs = if (origine == null) images().filter { it.source == "live" && it.satName.replace(Regex("[^A-Za-z0-9-]"), "-").trim('-') == sat } else emptyList()
        val memoire = SstvSon.Memoire(rate)
        var trouvees = 0
        lateinit var d: SstvDecoder
        val ecoute = object : SstvDecoder.Listener {
            override fun onImage(mode: SstvMode, pixels: IntArray, linesDone: Int, complete: Boolean) {
                if (linesDone < minLignes(mode)) return
                var recu = debut?.let { it + d.finTrame * 1000 / rate }
                val direct = recu?.let { r -> directs.filter { it.mode == mode.name && it.timeMs in (r - 30_000L)..(r + 10_000L) }.minByOrNull { kotlin.math.abs(it.timeMs - r) } }
                if (direct != null) recu = direct.timeMs
                val lieu = origine?.locator ?: direct?.locator ?: ""
                val nom = garde(mode, pixels, linesDone, complete, origine?.satName?.ifBlank { null } ?: direct?.satName ?: sat,
                    recu ?: horloge(), "file", origine?.recording?.ifBlank { null } ?: f.name, lieu,
                    origine?.callsign?.ifBlank { null } ?: direct?.callsign ?: "", sonDe(d, memoire), recale = recu != null,
                    note = if (zone != null) SstvMeta.NOTE_ENREGISTREMENT else "",
                    trous = d.trous, ligne0Ms = recu?.let { it - (d.finTrame - d.debutImage).coerceAtLeast(0L) * 1000 / rate } ?: 0L,
                    horlogePpm = if (d.horlogeCorrigee && !d.ecartHorlogePpm.isNaN()) Math.round(d.ecartHorlogePpm).toInt() else 0)
                if (nom != null) { trouvees++; _etat.update { it.copy(derniere = nom, redecodeImages = trouvees, version = it.version + 1) } }
            }
        }
        d = SstvDecoder(rate, ecoute).also { it.forcedMode = force; it.continuous = continu; if (visCorrection) it.modesAttendus = ModesAttendus.pour(sat) }
        ais.use { s ->
            val octets = ByteArray(8192)
            val pcm = ShortArray(4096)
            var lus = 0L
            var reste = -1
            var aSauter = saut * 2
            while (aSauter > 0) { val k = s.skip(aSauter); if (k <= 0) break; aSauter -= k }
            while (!annuleRedecode && (zone == null || lus < total)) {
                val k = s.read(octets, 0, if (zone == null) octets.size else minOf(octets.size.toLong(), (total - lus) * 2 + 2).toInt())
                if (k <= 0) break
                var n = 0; var i = 0
                if (reste >= 0) { pcm[n++] = ((reste and 0xFF) or (octets[0].toInt() shl 8)).toShort(); i = 1; reste = -1 }
                while (i + 1 < k) { pcm[n++] = ((octets[i].toInt() and 0xFF) or (octets[i + 1].toInt() shl 8)).toShort(); i += 2 }
                if (i < k) reste = octets[i].toInt() and 0xFF
                memoire.ajoute(pcm, n)
                d.feed(pcm, n)
                lus += n
                _etat.update { it.copy(redecodeProgres = (lus.toFloat() / total).coerceIn(0f, 1f)) }
            }
        }
        runCatching { d.finish() }
        return trouvees
    }

    // ------------------------------------------------------------------ GIF

    /** Makes the GIF of a picture arriving, in the background. Null when started, else why not. */
    fun gif(nom: String): String? {
        val png = fichier(nom)?.takeIf { it.name.endsWith(".png") } ?: return "image introuvable"
        if (_etat.value.gif.isNotEmpty()) return "un GIF est déjà en cours"
        _etat.update { it.copy(gif = png.name) }
        thread(isDaemon = true, name = "satme-sstv-gif") {
            runCatching { fabriqueGif(png) }.onFailure { e -> _etat.update { it.copy(erreur = "GIF : " + (e.message ?: e.javaClass.simpleName)) } }
            _etat.update { it.copy(gif = "", version = it.version + 1) }
        }
        return null
    }

    /** Blocking: the GIF next to [png], its pace that of its own sound when kept. */
    fun fabriqueGif(png: File): File? {
        val image = ImageIO.read(png) ?: return null
        val shot = SstvMeta.decode(png.name, runCatching { File(dossier, SstvMeta.sidecarName(png.name)).readText() }.getOrNull())
        val son = SstvSon.litWav(SstvSon.fichier(png))
        val cal = son?.let { SstvRythme.calendrier(it.first, it.second) } ?: emptyList()
        val total = son?.first?.size?.toLong() ?: 0L
        val w = LARGEUR_GIF
        val hImage = (image.height * w / image.width + 1) and 1.inv()
        val h = hImage + BANDEAU
        val pleine = cadre(image, shot, w, h, hImage, true)
        val vide = cadre(image, shot, w, h, hImage, false)
        val sortie = SstvSon.gif(png)
        sortie.outputStream().buffered().use { o ->
            SstvRythme.ecritGif(o, pleine, vide, w, h, hImage, image.height, SstvRythme.etapesGif(cal, total, image.height))
        }
        return sortie.takeIf { it.length() > 0 }
    }

    /** The picture (or its empty place) over a caption: satellite, mode, time, locator, callsign. */
    private fun cadre(image: BufferedImage, s: SstvMeta.SstvShot, w: Int, h: Int, hImage: Int, avecImage: Boolean): IntArray {
        val b = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        val g = b.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        g.color = Color(11, 16, 22); g.fillRect(0, 0, w, h)
        if (avecImage) g.drawImage(image, 0, 0, w, hImage, null)
        g.color = Color(19, 28, 36); g.fillRect(0, hImage, w, h - hImage)
        val quand = if (s.timeMs > 0) SimpleDateFormat("yyyy-MM-dd HH:mm 'UTC'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(s.timeMs)) else ""
        g.font = Font(Font.SANS_SERIF, Font.BOLD, 17); g.color = Color(0x3F, 0xE0, 0xC8)
        g.drawString(listOf(s.satName, s.mode).filter { it.isNotBlank() }.joinToString(" · "), 10, hImage + 22)
        g.font = Font(Font.SANS_SERIF, Font.PLAIN, 14); g.color = Color(0xE8, 0xF0, 0xF7)
        g.drawString(listOf(quand, s.locator, s.callsign).filter { it.isNotBlank() }.joinToString(" · "), 10, hImage + 42)
        g.color = Color(0x9A, 0xA7, 0xB4)
        val m = g.fontMetrics.stringWidth("SatMe")
        g.drawString("SatMe", w - m - 10, hImage + 42)
        g.dispose()
        return IntArray(w * h).also { b.getRGB(0, 0, w, h, it, 0, w) }
    }

    companion object {
        const val AUTO = "auto"
        const val CARTE = "carte"
        const val SDR = "sdr"
        /** A picture's source: the test generator (never kept), an I/Q recording played back. */
        const val ESSAI = "essai"
        const val RELECTURE = "relecture"
        /** Pictures not received on the air at the time: kept out of the journal and the board. */
        fun horsAntenne(s: SstvMeta.SstvShot) = s.source == ESSAI || s.source == RELECTURE
        val SOURCES = listOf(AUTO, CARTE, SDR)
        /** The dongle counts as playing this long after its last block. */
        const val SDR_VU_MS = 1500L
        /** The receiver silent this long: QO-100 was switched off, its next sound is a new start ([suitQo100]). */
        const val QO100_ARRET_MS = 30_000L
        /** An identifier is its picture's when heard within this of the picture kept; or heard this long before the decoder closed it. */
        const val ID_APRES_MS = 30_000L
        const val ID_AVANT_MS = 20_000L
        /** No block for this long: the source is silent. */
        const val SON_VU_MS = 2500L
        private const val LARGEUR_GIF = 640
        private const val BANDEAU = 52

        /**
         * Which source feeds the decoder: the one chosen, or in « auto » the
         * dongle while it plays — unless the rig's own card hears the
         * satellite followed ([posteEntend]).
         */
        /**
         * The satellite a picture's sound came from: by the dongle ([parLaCle]:
         * the decoder's own SDR source, or the card when the dongle feeds it),
         * QO-100 while QO-100's tab holds it, else what the dongle receives
         * ([satelliteCle]: the satellite it follows; on a frequency of its own,
         * the one followed); by the rig, QO-100 while the rig is on it, else the satellite
         * followed ([suivi]).
         */
        fun satelliteDuSon(parLaCle: Boolean, cleSurQo100: Boolean, satelliteCle: String, posteSurQo100: Boolean, suivi: String): String =
            if (parLaCle) { if (cleSurQo100) QO100 else satelliteCle.ifBlank { suivi } } else if (posteSurQo100) QO100 else suivi
        const val QO100 = "QO-100"
        private val VERROU_GALERIE = Any()
        /** « Garder QO-100 en parallèle pendant les passages » (Réglages › SSTV, and the card's switch). */
        const val CLE_PARALLELE = "pc_sstv_qo100_parallele"

        /** The second decoder, kept on QO-100 ([parallele]). */
        fun enParallele(stockage: Stockage, dossier: File, contexte: () -> Contexte, horloge: () -> Long = System::currentTimeMillis) =
            SstvPc(stockage, dossier, contexte, horloge, true)

        /** A QO-100 SSTV channel's decoder (number [canal], 1..4): its own pictures, sound, quality and tuning, the same gallery. */
        fun pourCanal(stockage: Stockage, dossier: File, contexte: () -> Contexte, canal: Int, horloge: () -> Long = System::currentTimeMillis) =
            SstvPc(stockage, dossier, contexte, horloge, false, canal.coerceAtLeast(1))

        fun choisie(reglage: String, sdrJoue: Boolean, posteEntend: Boolean = false): String = when (reglage) {
            CARTE -> CARTE
            SDR -> SDR
            else -> if (sdrJoue && !posteEntend) SDR else CARTE
        }

        /** A picture is kept from an eighth of its lines, as on the phone. */
        fun minLignes(m: SstvMode) = (m.height / 8).coerceAtLeast(1)

        fun nomSource(s: String) = when (s) { SDR -> "clé SDR"; CARTE -> "carte son"; else -> "source" }

        /** What to tell when the tuning measures but cannot move the receiver. */
        fun conseilAfc(actif: Boolean, mesureHz: Int?, applique: Boolean, sens: Int): String {
            if (mesureHz == null || kotlin.math.abs(mesureHz) <= SstvAfc.ZONE_MORTE_HZ) return ""
            if (actif && applique) return ""
            val hz = if (sens != 0) sens * mesureHz else mesureHz
            val signe = if (hz > 0) "+" else "−"
            return when (sens) {
                0 -> "Tons décalés de " + (if (mesureHz > 0) "+" else "−") + kotlin.math.abs(mesureHz) + " Hz : en BLU, accorder de " +
                    (if (mesureHz > 0) "+" else "−") + kotlin.math.abs(mesureHz) + " Hz en USB (" + (if (mesureHz > 0) "−" else "+") +
                    kotlin.math.abs(mesureHz) + " en LSB) ; en FM l'accord n'y change rien."
                else -> "Accorder de " + signe + kotlin.math.abs(hz) + " Hz."
            }
        }
    }
}

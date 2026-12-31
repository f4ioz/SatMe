/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.domain.Ft8Cascade
import fr.f4ioz.satcombo.domain.Ft8Decodeur
import fr.f4ioz.satcombo.domain.Ft8Signal
import fr.f4ioz.satcombo.domain.HorlogeSon
import fr.f4ioz.satcombo.plateforme.Stockage
import fr.f4ioz.satcombo.station.Ft8Ecoute
import fr.f4ioz.satcombo.station.Ft8Entendu
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

/**
 * FT8 and FT4 heard through the PC's sound card, as the phone hears them
 * (`Ft8Hub`): slots on UTC (15 s, 7.5 s for FT4), the first one dropped (it
 * starts mid-transmission), each decoded by the engine as it closes, the
 * waterfall and the spectrum. The card's rate brought down by an integer
 * factor to about 12 kHz, the decoder's.
 */
class Ft8Pc(
    private val stockage: Stockage?,
    /** Where [enregistreTranches] keeps the slots (`ft8-tranches/` in the data folder). */
    private val dossierTranches: File?,
    private val horloge: () -> Long = System::currentTimeMillis,
) : Ft8Ecoute {

    constructor(horloge: () -> Long = System::currentTimeMillis) : this(null, null, horloge)

    /**
     * Each decoded slot kept as WAV + JSON of its decodes, for the bench: off
     * unless chosen, purged after [GARDE_TRANCHES_MS].
     */
    var enregistreTranches: Boolean
        get() = stockage?.getBoolean("pc_ft8_tranches", false) ?: false
        set(v) { stockage?.edit()?.putBoolean("pc_ft8_tranches", v)?.apply() }

    /**
     * The other mode decoded too (FT4 while listening in FT8, FT8 in FT4): its own
     * slots cut from the same sound, read at the normal depth after the chosen
     * mode's. On by default where settings are kept (the station's card): a pass
     * of RS-44 heard in FT8 on 27 October 2026 held FT4 the listening never read.
     * Receive only.
     */
    var deuxModes: Boolean
        get() = stockage?.getBoolean(CLE_DEUX, true) ?: deuxModesSansReglages
        set(v) { if (stockage != null) stockage.edit().putBoolean(CLE_DEUX, v).apply() else deuxModesSansReglages = v }
    @Volatile private var deuxModesSansReglages = false

    /**
     * The listening's lateness (ms) against the slots: on some PCs the sound reaches the program late (a virtual cable, a big
     * buffer) and every station then reads the same DT too high, while WSJT-X, which dates its samples, is right. The slots are cut
     * this much later so that DT reads as it should (« Caler » by the Horloge line). Receive only: transmissions keep the PC's clock.
     */
    var calageMs: Long
        // Kept per receive chain ([sourceRx]): the receiver's sound and the rig's card do not come equally late.
        get() = stockage?.getLong(CLE_CALAGE + fr.f4ioz.satcombo.domain.SourceFt8.suffixe(sourceRx), 0L) ?: calageSansReglages
        set(v) {
            val n = v.coerceIn(-CALAGE_MAX_MS, CALAGE_MAX_MS)
            if (stockage != null) stockage.edit().putLong(CLE_CALAGE + fr.f4ioz.satcombo.domain.SourceFt8.suffixe(sourceRx), n).apply() else calageSansReglages = n
            calageDepuisMs = horloge()
        }

    /** The receive chain heard now ([fr.f4ioz.satcombo.domain.SourceFt8.SDR] or [fr.f4ioz.satcombo.domain.SourceFt8.POSTE]; "" before any), set by [SourceFt8Pc]. */
    @Volatile override var sourceRx: String = ""
        private set
    @Volatile override var sourceDepuisMs: Long = 0L
        private set

    /**
     * Another chain feeds the decoder from now on: the slot being filled (half one, half the other) is dropped, the clock's and the
     * return's measures start again from here. The first chain known (at start-up) changes nothing.
     */
    @Synchronized fun changeSource(cle: String) {
        if (cle == sourceRx) return
        val avant = sourceRx
        sourceRx = cle
        if (avant.isEmpty()) return
        val t = horloge()
        sourceDepuisMs = t; calageDepuisMs = t
        principal = Fil(mode); autre = null; cadence = 0
    }
    @Volatile private var calageSansReglages = 0L
    /** When the lateness was last changed: the clock is read again from the slots heard after. */
    @Volatile var calageDepuisMs = 0L

    /** The lateness to add to [calageMs] to bring the DT to 0 (ms), from the slots heard since it last changed; null when the stations disagree or too few. */
    fun calageMesureMs(): Long? =
        calageMesure(entendus.filter { it.mode == mode && it.tranche >= calageDepuisMs }.map { it.tranche to it.decalageS }, horloge())

    /** My callsign (the settings'), for decoding with what a QSO lets us expect. */
    @Volatile var indicatif = ""

    /** False while a satellite was worked and its pass is not under way (set by the transmitter): nobody is guessed then. */
    @Volatile override var aprioriPermis = true

    /**
     * The QSO evident from what was heard: the last station that called me, read by the code alone in the last few slots
     * (`Ft8Hypothese.CRENEAUX`; a guessed line never keeps the guess alive); reports exchanged once it sent me one.
     */
    fun apriori(): Ft8Decodeur.Apriori? {
        // The contact SatMe transmits in: its partner expected even before it answered (bounded by the transmitter).
        qsoEnCours?.let { return it }
        if (!aprioriPermis) return null
        val moi = indicatif.trim().uppercase().ifEmpty { return null }
        val fenetre = (fr.f4ioz.satcombo.domain.Ft8Hypothese.CRENEAUX + 1) * dureeTranche()
        val recents = entendus.filter { !it.ap && horloge() - it.tranche <= fenetre && it.appele == moi && it.appelant != null }
        val lui = recents.firstOrNull()?.appelant ?: return null
        val siens = recents.filter { it.appelant == lui }
        return Ft8Decodeur.Apriori(moi, lui, siens.any { Regex("[+-]\\d\\d$").containsMatchIn(it.texte) },
            siens.firstNotNullOfOrNull { it.locator }, siens.first().frequenceHz.toDouble())
    }

    /** The slots (start, UTC ms) in which this station transmitted, the last few: a guess (a priori) is never believed in one. */
    private val creneauxEmis = java.util.concurrent.ConcurrentLinkedDeque<Long>()
    override fun noteEmission(debutTrancheMs: Long) {
        creneauxEmis.add(debutTrancheMs)
        while (creneauxEmis.size > 40) creneauxEmis.pollFirst()
    }
    /** True when we transmitted in the slot that began at [debut]: what is heard there is our own echo and the decoder's guesses have no corroboration. */
    internal fun emisDans(debut: Long) = creneauxEmis.any { Math.abs(it - debut) < 1000L }

    @Volatile override var enMarche = false
        private set
    /** FT4 until the operator has chosen otherwise (then the last choice is kept). */
    @Volatile override var mode: String = if (stockage?.getString(CLE_MODE, "FT4") == "FT8") "FT8" else "FT4"
        private set
    @Volatile override var entendus: List<Ft8Entendu> = emptyList()
        internal set
    @Volatile var tranches = 0
        private set
    @Volatile var niveau = 0f
        private set
    @Volatile var cascade: Ft8Cascade? = null
        private set
    /** Each slot's decodes, as they come (PSK Reporter). */
    @Volatile var auDecode: ((List<Ft8Entendu>) -> Unit)? = null
    /** When the waterfall's newest row was made: the page draws the slots' edges from it. */
    @Volatile var derniereLigneMs = 0L
        private set
    /** When the card's last block came (or the listening started): no sound when it stops. */
    @Volatile var dernierSonMs = 0L
        private set
    /** Slots decoded in a row with nothing in them, since the start. */
    @Volatile var sansDecodage = 0
        private set

    // Below the sound's threads: a slow decode must never starve the capture (a lost second is a lost slot, and a torn SSTV picture).
    private val decodeur = Executors.newSingleThreadExecutor { r -> Thread(r, "satme-ft8").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } }
    /** Slots handed to the decoder and not done yet: the other mode's skipped while the chosen one's are behind. */
    private val enAttente = java.util.concurrent.atomic.AtomicInteger(0)
    private var facteur = 1
    private var cadence = 12_000

    /** One mode's slots as the sound comes: its buffer, the slot being filled, the first one (cut) dropped. */
    private class Fil(val mode: String) {
        val dureeMs: Long = if (mode == "FT4") 7_500L else 15_000L
        val sig: Ft8Signal.Mode = if (mode == "FT4") Ft8Signal.FT4 else Ft8Signal.FT8
        var tampon = FloatArray(0)
        var ecrit = 0
        var trancheCourante = -1L
        var premiere = true
        /**
         * The last 0.4 s of the sound as it came (FT4 only), kept apart from the slots so that it is continuous across a boundary: an early
         * copy begins before its slot. [queue] is that sound as it was when the slot before closed, and [queueNumero] the number of the slot.
         */
        var anneau = FloatArray(0)
        var posAnneau = 0
        var nAnneau = 0L
        var queue: FloatArray? = null
        var queueNumero = -1L
        /** How long after the boundary the ring was copied (s): the block that straddles it is already in. */
        var queueApresS = 0.0
        /** The slot already read before its end ([anticipe]), -1 when none. */
        var totNumero = -1L
        /** The slot being filled began at its boundary (not the cut one the listening started in). */
        var entiere = false
        /** The index ([compte]) of the first sample in [tampon]: the instant the Doppler's correction is given comes from it. */
        var debutCompte = 0L
        fun prepare(cadence: Int) {
            tampon = FloatArray((dureeMs * cadence / 1000).toInt()); ecrit = 0
            anneau = if (mode == "FT4") FloatArray(((Ft8Decodeur.AVANT_FT4_SAT_S + MARGE_ANNEAU_S) * cadence).toInt()) else FloatArray(0)
            posAnneau = 0; nAnneau = 0; queue = null; entiere = false
        }
        fun note(ech: Float) {
            if (anneau.isEmpty()) return
            anneau[posAnneau] = ech; posAnneau = (posAnneau + 1) % anneau.size; nAnneau++
        }
        /** The ring's content, oldest first; null before it is full. */
        fun photo(): FloatArray? = if (anneau.isEmpty() || nAnneau < anneau.size) null
            else anneau.copyOfRange(posAnneau, anneau.size) + anneau.copyOfRange(0, posAnneau)
    }
    /** The chosen mode's, and the other one's when [deuxModes]. */
    private var principal = Fil(mode)
    private var autre: Fil? = null
    private var somme = 0
    private var dansSomme = 0
    private val bloc = ShortArray(1024)
    private var dansBloc = 0
    /** Samples (at [cadence]) handed to the slots since the rate was last set, and their PC-clock instants ([HorlogeSon]). */
    private var compte = 0L
    private var horlogeSon = HorlogeSon(12_000.0)

    /** The followed satellite's Doppler as heard in the audio, (UTC ms, Hz), the last minute. */
    private val dopplers = ArrayDeque<Pair<Long, Double>>()

    /**
     * Each second: the satellite's Doppler on the downlink now, as the CW
     * decoder gets it. When the rig (CAT) or the dongle follows it
     * ([corrigeAvant]) nothing slides in the audio and nothing is removed;
     * [signe] is −1 in LSB, where the audio moves the other way.
     */
    @Synchronized fun ticDoppler(dopplerHz: Double?, corrigeAvant: Boolean, signe: Int, elevationDeg: Double? = null) {
        elevation = elevationDeg
        if (dopplerHz == null || corrigeAvant) { dopplers.clear(); return }
        val t = horloge()
        dopplers.addLast(t to signe * dopplerHz)
        while (dopplers.isNotEmpty() && dopplers.first().first < t - 60_000L) dopplers.removeFirst()
    }

    /**
     * The CAT's Doppler steps as the audio got them: the Hz to add at a UTC instant so that the decoder hears every signal where
     * perfect tracking would have put it, null when unknown ([fr.f4ioz.satcombo.station.StationCat.decalageAudioHz]; set by Main).
     * Taken out of the decoder's own copy of each slot only: the waterfall, what is heard and the slots kept stay as they came.
     */
    @Volatile var ecartDoppler: ((Long) -> Double?)? = null

    /**
     * [audio] with the CAT's steps taken out, or as it is. Its first sample arrived at [origineMs] (PC clock, from [HorlogeSon]);
     * unknown (a slot fed directly), at [debut] + the lateness, [avantS] before it.
     */
    private fun sansMarches(audio: FloatArray, cadence: Int, debut: Long, avantS: Double, origineMs: Long? = null): FloatArray {
        val f = ecartDoppler ?: return audio
        val origine = origineMs ?: (debut + calageMs - Math.round(avantS * 1000.0))
        return runCatching { fr.f4ioz.satcombo.domain.DecalageAudio.applique(audio, cadence.toDouble(), origine, f) }.getOrDefault(audio)
    }

    /** The contact the transmitter works ([Ft8EmissionPc]), for decoding with what it lets us expect. */
    @Volatile override var qsoEnCours: Ft8Decodeur.Apriori? = null
    /** FT8/FT4 transmit armed ([Ft8EmissionPc]): a quick decode rather than a deep one. */
    @Volatile override var presse = false
    /** The automation waits for a slot's lines to answer in the next ([Ft8EmissionPc]): the quick pass is published at once, the deep one adds to it. */
    @Volatile override var reponseRapide = false
    /**
     * The early decode ([Ft8EmissionPc], FT4 only): [TOT_S] into the slot, when every station on time has finished (a copy that starts by
     * 1.1 s is whole), a first quick pass reads what is there and publishes it; the slot is read whole at its end as always, and adds the rest.
     * Measured on the 150 slots with decodes of RS-44's pass of 13/12/2026: 321 of the 324 messages a quick pass reads in the whole slot are
     * already read at 6.2 s, none false, 155 ms a slot. Skipped while a message of ours waits or goes, or while the decoder is behind.
     */
    @Volatile override var anticipe = false
    /** The slot (start, UTC ms) whose lines so far are the early pass's only, -1 when none. */
    @Volatile override var trancheAnticipee = -1L
        private set
    /** What the early pass read, of which slot: the whole slot's passes do not publish it twice. */
    private var anticipes: Pair<Long, List<Ft8Decodeur.Decode>>? = null
    /** Slots the early pass still skips after a slow one. */
    private var totRepos = 0
    /** How long the last early pass took, ms. */
    @Volatile var dernierAnticipeMs = 0L
        private set
    /** The start (UTC ms) of the last slot decoded, -1 before any: the transmitter waits for it. */
    @Volatile override var derniereTrancheDecodee = -1L
        private set

    /**
     * Lines added as if decoded (the demonstration's fake stations): newest
     * first, never sent to PSK Reporter.
     */
    @Synchronized fun injecte(l: List<Ft8Entendu>) {
        if (l.isEmpty()) return
        entendus = (l + entendus).take(500)
    }

    /** The followed satellite's elevation, null when none is followed or it is down. */
    @Volatile private var elevation: Double? = null
    /** How long the last slot took to decode, ms. */
    @Volatile var dernierDecodageMs = 0L
        private set

    /**
     * The budget for the next slot: deep when the satellite is low (its
     * stations all weak) or when the last slot left plenty of time (a
     * geostationary satellite, a fast PC), normal otherwise. Never more than
     * the slot can afford: a deep decode that took over 40 % of the slot
     * falls back to normal.
     */
    fun profondeur(): Ft8Decodeur.Profondeur {
        // Transmitting: the slot's decodes are needed at once, to answer in the next one.
        if (presse) return Ft8Decodeur.Profondeur.NORMALE
        val budget = dureeTranche() * 0.4
        val bas = elevation?.let { it < 15.0 } ?: false
        return if (dernierDecodageMs < budget || (bas && dernierDecodageMs < dureeTranche() * 0.6))
            Ft8Decodeur.Profondeur.PROFONDE else Ft8Decodeur.Profondeur.NORMALE
    }

    /**
     * The drift over a slot (Hz/s): the Doppler's least-squares slope over the
     * seconds that fell in it, zero without enough of them.
     */
    @Synchronized fun penteSur(debut: Long, fin: Long): Double {
        val l = dopplers.filter { it.first in debut..fin }
        if (l.size < 3) return 0.0
        val mt = l.sumOf { (it.first - debut) / 1000.0 } / l.size
        val md = l.sumOf { it.second } / l.size
        var num = 0.0; var den = 0.0
        for ((t, d) in l) { val x = (t - debut) / 1000.0 - mt; num += x * (d - md); den += x * x }
        return if (den > 0.0) num / den else 0.0
    }

    private fun dureeTranche() = if (mode == "FT4") 7_500L else 15_000L
    private fun signal() = if (mode == "FT4") Ft8Signal.FT4 else Ft8Signal.FT8

    @Synchronized fun demarre(m: String = mode) {
        mode = if (m == "FT4") "FT4" else "FT8"
        principal = Fil(mode); autre = null
        enMarche = true; cadence = 0
        dernierSonMs = horloge(); sansDecodage = 0
        stockage?.edit()?.putBoolean(CLE_MARCHE, true)?.putString(CLE_MODE, mode)?.apply()
    }

    @Synchronized fun arrete() { enMarche = false; stockage?.edit()?.putBoolean(CLE_MARCHE, false)?.apply() }

    /** Listening again as it was left (on when SatMe-PC was closed with it on). */
    fun reprend() {
        val s = stockage ?: return
        if (s.getBoolean(CLE_MARCHE, false)) demarre(s.getString(CLE_MODE, "FT4") ?: "FT4")
    }

    /** Stopped for good (a channel removed): its decoding thread let go. */
    fun ferme() { synchronized(this) { enMarche = false }; decodeur.shutdown() }

    @Synchronized fun vide() { entendus = emptyList(); tranches = 0; sansDecodage = 0; trancheAnticipee = -1L; anticipes = null }

    /** A block of the card's sound. */
    @Synchronized fun ecoute(pcm: ShortArray, n: Int, rate: Int) {
        if (!enMarche) return
        dernierSonMs = horloge()
        if (cadence == 0 || cadence != rate / facteur) {
            facteur = Math.round(rate / 12_000.0).toInt().coerceAtLeast(1)
            cadence = rate / facteur
            cascade = Ft8Cascade(BASSE_HZ, HAUTE_HZ, COLONNES, cadence, LIGNES)
            principal.prepare(cadence); autre?.prepare(cadence)
            somme = 0; dansSomme = 0; dansBloc = 0
            compte = 0L; horlogeSon = HorlogeSon(cadence.toDouble())
            principal.debutCompte = 0L; autre?.debutCompte = 0L
        }
        // The other mode switched on or off as it is listened to.
        val voulu = if (deuxModes) (if (mode == "FT4") "FT8" else "FT4") else null
        if (autre?.mode != voulu) autre = voulu?.let { Fil(it).also { f -> f.prepare(cadence); f.debutCompte = compte } }
        val fils = listOfNotNull(principal, autre)
        var pic = 0
        val compteAvant = compte
        for (i in 0 until n) {
            val v = pcm[i].toInt()
            if (kotlin.math.abs(v) > pic) pic = kotlin.math.abs(v)
            somme += v; dansSomme++
            if (dansSomme < facteur) continue
            val s = somme / facteur
            somme = 0; dansSomme = 0
            val ech = s / 32768f
            compte++
            for (f in fils) { if (f.ecrit < f.tampon.size) f.tampon[f.ecrit++] = ech; f.note(ech) }
            bloc[dansBloc++] = s.toShort()
            if (dansBloc == bloc.size) { if (cascade?.verse(bloc, dansBloc) == true) derniereLigneMs = horloge(); dansBloc = 0 }
        }
        niveau = pic / 32768f
        // A new slot: the one just over is decoded (the first one, cut, is dropped).
        val t = horloge()
        horlogeSon.bloc((compte - compteAvant).toInt(), t)
        var principalMis = 0
        // The early decode of the slot being filled (FT4, the chosen mode): once, when nothing else waits for the decoder.
        principal.let { f ->
            if (!anticipe || presse || f.mode != "FT4" || !f.entiere || f.totNumero == f.trancheCourante) return@let
            if ((t - calageMs) / f.dureeMs != f.trancheCourante || f.ecrit < (TOT_S * cadence).toInt() || enAttente.get() > 0) return@let
            f.totNumero = f.trancheCourante
            // A loaded PC (the last early pass ran into the slot's end): the slot's own decode comes first, the early pass rests for a minute.
            if (dernierAnticipeMs > TOT_MAX_MS) { if (totRepos == 0) totRepos = TOT_REPOS; if (--totRepos > 0) return@let; dernierAnticipeMs = 0L }
            val debut = f.trancheCourante * f.dureeMs
            val q = f.queue
            val avecAvant = q != null && f.queueNumero == f.trancheCourante - 1
            val audio = if (avecAvant) q!! + f.tampon.copyOf(f.ecrit) else f.tampon.copyOf(f.ecrit)
            val avantS = if (avecAvant) q!!.size.toDouble() / cadence - f.queueApresS else 0.0
            val origine = horlogeSon.instantMs(f.debutCompte - (if (avecAvant) q!!.size else 0))?.let { Math.round(it) }
            val pente = penteSur(debut, debut + f.dureeMs)
            val sig = f.sig; val m = f.mode; val c = cadence
            enAttente.incrementAndGet()
            decodeur.execute { try { decodeTot(audio, c, sig, m, debut, pente, avantS, origine) } finally { enAttente.decrementAndGet() } }
        }
        for (f in fils) {
            val numero = (t - calageMs) / f.dureeMs
            if (numero == f.trancheCourante) continue
            val plein = f.tampon.copyOf(f.ecrit)
            val debut = (numero - 1) * f.dureeMs
            // FT4: the last 0.4 s of the slot before are put in front when it is the one just before (else the slot as is).
            val q = f.queue
            val avecAvant = q != null && f.queueNumero == numero - 2
            val pourDecoder = if (avecAvant) q!! + plein else plein
            // The slot began [queueApresS] before the end of the ring: that much less than the ring's length lies before it.
            val avantS = if (avecAvant) q!!.size.toDouble() / cadence - f.queueApresS else 0.0
            // When the decoder's first sample arrived, smoothed (the cut above is a block late or early, the card's rate drifts):
            // for the Doppler's correction only. The ring ends right where this slot's own sound begins.
            val origine = horlogeSon.instantMs(f.debutCompte - (if (avecAvant) q!!.size else 0))?.let { Math.round(it) }
            f.debutCompte = compte
            f.queue = f.photo()
            f.queueNumero = numero - 1
            f.queueApresS = (((t - calageMs) - numero * f.dureeMs) / 1000.0).coerceIn(0.0, MARGE_ANNEAU_S)
            val etaitPremiere = f.premiere || f.trancheCourante < 0
            f.entiere = f.trancheCourante >= 0
            f.trancheCourante = numero; f.ecrit = 0; f.premiere = false
            val sig = f.sig; val m = f.mode; val c = cadence; val second = f !== principal
            val pente = penteSur(debut, debut + f.dureeMs)
            if (etaitPremiere || plein.size <= sig.parSymbole * sig.symboles / 4) continue
            // A loaded PC: the other mode waits for no one, the chosen mode's slots come first.
            // (Every 15 s both close at once: the chosen one just handed over does not count.)
            if (second && enAttente.get() > principalMis) { autresSautees++; continue }
            enAttente.incrementAndGet()
            if (!second) principalMis = 1
            decodeur.execute {
                try { if (second) decodeAutre(plein, c, sig, m, debut, pente, pourDecoder, avantS, origine) else decode(plein, c, sig, m, debut, pente, pourDecoder, avantS, origine) }
                finally { enAttente.decrementAndGet() }
            }
        }
    }

    /**
     * The other mode's slot ([deuxModes]): normal depth, its lines among the others (with their
     * mode), kept and sent on as the chosen mode's; it leaves the chosen mode's counters alone.
     */
    private fun decodeAutre(audio: FloatArray, cadence: Int, sig: Ft8Signal.Mode, m: String, debut: Long, pente: Double,
                            aDecoder: FloatArray = audio, avantS: Double = 0.0, origineMs: Long? = null) {
        val aLire = sansMarches(aDecoder, cadence, debut, avantS, origineMs)
        val l = runCatching { Ft8Decodeur.decode(aLire, cadence.toDouble(), sig, penteHzS = pente, profondeur = Ft8Decodeur.Profondeur.NORMALE, avantS = avantS) }
            .getOrDefault(emptyList())
        if (l.isEmpty()) return
        val nouveaux = l.map {
            Ft8Entendu(debut, it.message.brut, it.message.appelant, it.message.appele, it.message.locator,
                Math.round(it.frequenceHz).toInt(), it.rapportDb, it.instantS, m, it.ap)
        }
        fr.f4ioz.satcombo.domain.Ft8Indicatifs.commun.sauve()
        if (enregistreTranches) runCatching { garde(audio, cadence, m, debut, l) }
        synchronized(this) {
            entendus = (nouveaux + entendus).take(500)
            dernierAutreMs = horloge()
        }
        auDecode?.let { runCatching { it(nouveaux) } }
    }

    /** The early pass ([anticipe]): [audio] is the slot so far (its lead-in in front), read at the normal depth, without any guess. */
    private fun decodeTot(audio: FloatArray, cadence: Int, sig: Ft8Signal.Mode, m: String, debut: Long, pente: Double, avantS: Double, origineMs: Long?) {
        val aLire = sansMarches(audio, cadence, debut, avantS, origineMs)
        val t0 = System.nanoTime()
        val l = runCatching { Ft8Decodeur.decode(aLire, cadence.toDouble(), sig, penteHzS = pente, profondeur = Ft8Decodeur.Profondeur.NORMALE, avantS = avantS) }
            .getOrDefault(emptyList())
        dernierAnticipeMs = (System.nanoTime() - t0) / 1_000_000
        if (l.isEmpty()) return
        val nouveaux = l.map {
            Ft8Entendu(debut, it.message.brut, it.message.appelant, it.message.appele, it.message.locator,
                Math.round(it.frequenceHz).toInt(), it.rapportDb, it.instantS, m, it.ap)
        }
        synchronized(this) {
            // The whole slot was read meanwhile (a late early pass): nothing to add.
            if (derniereTrancheDecodee >= debut || !enMarche || mode != m) return
            anticipes = debut to l
            trancheAnticipee = debut
            entendus = (nouveaux + entendus).take(500)
        }
        fr.f4ioz.satcombo.domain.Ft8Indicatifs.commun.sauve()
        auDecode?.let { runCatching { it(nouveaux) } }
    }

    /** The other mode's slots left out because the decoder was behind (a loaded PC). */
    @Volatile var autresSautees = 0
        private set

    /** When the other mode last decoded something (0: never): the reception's diagnostic says so. */
    @Volatile var dernierAutreMs = 0L
        private set

    /** How far into the current slot (0..1), for the page's bar. */
    fun avancement(): Float = (Math.floorMod(horloge() - calageMs, dureeTranche())).toFloat() / dureeTranche()

    /** Since the card's last block, for the reception's diagnostic. */
    fun sonDepuisMs(): Long = horloge() - dernierSonMs

    private fun decode(audio: FloatArray, cadence: Int, sig: Ft8Signal.Mode, m: String, debut: Long, pente: Double = 0.0,
                       aDecoder: FloatArray = audio, avantS: Double = 0.0, origineMs: Long? = null) {
        val aLire = sansMarches(aDecoder, cadence, debut, avantS, origineMs)
        val voulue = profondeur()
        // The answer to a call must leave in the slot that follows, at most 1.3 s into it (FT4): a deep decode (up to 40 % of the slot, 3 s in FT4)
        // finished too late for that (EI3FW's call of 21:00:07,5 on 16/11 was answered at 21:00:30, not 21:00:15). With the automation on, a
        // quick pass is published first, then the deep one adds what it finds more.
        val etapes = if (reponseRapide && voulue == Ft8Decodeur.Profondeur.PROFONDE) listOf(Ft8Decodeur.Profondeur.NORMALE, voulue) else listOf(voulue)
        // What the early pass already published of this slot is not published again.
        val deja = ArrayList<Ft8Decodeur.Decode>(synchronized(this) { anticipes?.takeIf { it.first == debut }?.second.orEmpty() })
        for ((i, prof) in etapes.withIndex()) {
            val t0 = System.nanoTime()
            val l = runCatching { Ft8Decodeur.decode(aLire, cadence.toDouble(), sig, penteHzS = pente, profondeur = prof, apriori = if (emisDans(debut)) null else apriori(), avantS = avantS) }
                .getOrDefault(emptyList())
            // The budget for the next slot is read from the pass the operator asked for (the deep one), not from the quick pass before it.
            if (i == etapes.size - 1) dernierDecodageMs = (System.nanoTime() - t0) / 1_000_000
            val neufs = l.filter { d -> deja.none { it.message.brut == d.message.brut && Math.abs(it.frequenceHz - d.frequenceHz) < 10.0 } }
            deja.addAll(neufs)
            fr.f4ioz.satcombo.domain.Ft8Indicatifs.commun.sauve()
            val nouveaux = neufs.map {
                Ft8Entendu(debut, it.message.brut, it.message.appelant, it.message.appele, it.message.locator,
                    Math.round(it.frequenceHz).toInt(), it.rapportDb, it.instantS, m, it.ap)
            }
            synchronized(this) {
                // Newest first, capped: an evening of listening would otherwise hold thousands of lines.
                entendus = (nouveaux + entendus).take(500)
                if (i == 0) tranches++
                derniereTrancheDecodee = debut
                if (trancheAnticipee == debut) trancheAnticipee = -1L
                sansDecodage = if (deja.isEmpty()) (if (i == 0) sansDecodage + 1 else sansDecodage) else 0
            }
            if (nouveaux.isNotEmpty()) auDecode?.let { runCatching { it(nouveaux) } }
        }
        if (enregistreTranches) runCatching { garde(audio, cadence, m, debut, deja) }
    }

    /** The slot and what came out of it, side by side; older slots purged. */
    private fun garde(audio: FloatArray, cadence: Int, m: String, debut: Long, l: List<Ft8Decodeur.Decode>) {
        val dossier = dossierTranches ?: return
        dossier.mkdirs()
        val nom = java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US)
            .apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.format(java.util.Date(debut)) + "_" + m
        ecritWav(File(dossier, "$nom.wav"), audio, cadence)
        val json = JSONObject().put("debut", debut).put("mode", m).put("cadence", cadence)
            .put("decodes", JSONArray(l.map {
                JSONObject().put("texte", it.message.brut).put("frequenceHz", it.frequenceHz)
                    .put("rapportDb", it.rapportDb).put("decalageS", it.instantS)
                    .put("penteHzS", it.penteHzS).put("passe", it.passe).put("ap", it.ap)
            }))
        File(dossier, "$nom.json").writeText(json.toString(1))
        val limite = horloge() - GARDE_TRANCHES_MS
        dossier.listFiles()?.filter { it.isFile && it.lastModified() < limite }?.forEach { it.delete() }
    }

    /** 16-bit mono PCM. */
    private fun ecritWav(f: File, audio: FloatArray, cadence: Int) {
        val b = java.nio.ByteBuffer.allocate(44 + audio.size * 2).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(36 + audio.size * 2).put("WAVE".toByteArray())
        b.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(cadence).putInt(cadence * 2)
            .putShort(2).putShort(16)
        b.put("data".toByteArray()).putInt(audio.size * 2)
        for (v in audio) b.putShort((v.coerceIn(-1f, 1f) * 32767).toInt().toShort())
        f.writeBytes(b.array())
    }

    /** Fed directly (the tests): a slot's audio, decoded at once. */
    fun decodeTranche(audio: FloatArray, cadence: Int, debut: Long, penteHzS: Double = 0.0, avantS: Double = 0.0) =
        decode(audio.copyOfRange((avantS * cadence).toInt(), audio.size), cadence, signal(), mode, debut, penteHzS, audio, avantS)

    companion object {
        /** Listening on or off, and the mode, kept across restarts. */
        const val CLE_MARCHE = "pc_ft8_marche"
        const val CLE_MODE = "pc_ft8_mode"
        /** The other mode decoded too ([deuxModes]). */
        const val CLE_DEUX = "pc_ft8_deux"
    /** The lateness (ms) of the listening from the slots' raw DT ([tranche] start, DT in s); null when there are too few or the stations disagree. */
    fun calageMesure(decodes: List<Pair<Long, Double>>, maintenant: Long): Long? {
        val h = fr.f4ioz.satcombo.domain.Ft8Veille.horloge(decodes, maintenant) ?: return null
        return if (h.dispersionS > 0.4) null else Math.round(h.decalageS * 1000.0)
    }
    const val CLE_CALAGE = "pc_ft8_calage_ms"
    const val CALAGE_MAX_MS = 1500L
        /** About 5.5 Hz a column (FT8's tones are 6.25 Hz apart). */
        const val COLONNES = 512
        /** About 46 s: three FT8 slots. */
        const val LIGNES = 360
        const val BASSE_HZ = 200
        const val HAUTE_HZ = 3000
        /** The ring holds this much more than the lead-in: the block that straddles a slot's boundary ends a little after it. */
        const val MARGE_ANNEAU_S = 0.1
        /** The early decode reads the slot this far into it (FT4): a copy that started by 1.1 s is whole (5.04 s long). */
        const val TOT_S = 6.2
        /** An early pass slower than this (ms) would delay the slot's own decode: the next [TOT_REPOS] slots have none. */
        const val TOT_MAX_MS = 1_000L
        const val TOT_REPOS = 8
        /** Recorded slots are kept three days. */
        const val GARDE_TRANCHES_MS = 3L * 24 * 3600 * 1000
    }
}

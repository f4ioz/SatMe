/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.station

import fr.f4ioz.satcombo.cat.BandPlan
import fr.f4ioz.satcombo.cat.CatDecode
import fr.f4ioz.satcombo.cat.DispositionSat
import fr.f4ioz.satcombo.cat.ModePoste
import fr.f4ioz.satcombo.cat.PosteCat
import fr.f4ioz.satcombo.cat.RxArbiter
import fr.f4ioz.satcombo.data.SatPosition
import fr.f4ioz.satcombo.data.Transmitter
import fr.f4ioz.satcombo.domain.Doppler
import fr.f4ioz.satcombo.domain.ModeRadio
import fr.f4ioz.satcombo.domain.MoletteTx
import fr.f4ioz.satcombo.domain.SuiviMontee
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * What the Doppler loop needs from the rest of the station: the satellite
 * and the transponder chosen, the operator's settings (shifts, mode, hold,
 * tone), the rest frequency (shared with the screen: the operator moves it,
 * so does the loop), and the converters between sky and rig.
 */
interface MondeCat {
    /** The rig is connected and answers. */
    fun connecte(): Boolean
    /** The rig to drive now (an Icom on CI-V, or a pair). */
    fun poste(): PosteCat
    /** Transmit only (a pair whose receive side is the SDR dongle): nothing to read back. */
    fun emetSeul(): Boolean
    /** An APRS frame is going out: no frequency write for that second or two. */
    fun aprsEnEmission(): Boolean
    /**
     * Text is going out by the rig's own CW keyer (CI-V 17). The Doppler goes on (a CQ of thirty seconds on a low orbit is
     * kilohertz of drift), but nothing that would cut or clip the text is written meanwhile: no arming (satellite mode, split,
     * tone), no mode put back, no mode check. The pieces of text themselves go between two rounds, never inside one
     * (see the PC's station). False when nothing of the kind (default).
     */
    fun texteCwEnCours(): Boolean = false
    fun satellite(): SatPosition?
    fun catnum(): Int?
    fun transpondeur(): Transmitter?
    /** Drive the rig below the horizon too (a test on the bench). */
    fun sousHorizonAussi(): Boolean
    fun calibrationHz(): Long
    fun decalageTxHz(): Long
    /** Change the TX shift (the TX knob acting as the shift control). */
    fun poseDecalageTx(hz: Long)
    /** The RX offset of the operating mode (voice or CW). */
    fun decalageRxHz(): Long
    /**
     * The automatic SSTV tuning's share of the downlink (sky Hz), taken up by
     * the loop's own writes only — never a write of its own. 0 by default.
     */
    fun afcRxHz(): Long = 0L
    fun modeCw(): Boolean
    /**
     * The operator put the **uplink** in CW for this satellite (CW by the rig's keyer) and has not taken it back: every
     * arming writes CW on the leg that transmits, the downlink keeps the transponder's mode. False by default.
     */
    fun monteeCw(): Boolean = false
    fun maintienDoppler(): Boolean
    fun dopplerRx(): Boolean
    fun moletteTxDecalage(): Boolean
    fun txSuitVite(): Boolean
    fun modelePoste(): String
    fun inversionForcee(): Boolean?
    fun ctcssChoisi(): Int
    fun ctcssAuto(): Boolean
    /** The rest frequency (sky, Hz), null when not chosen. */
    fun repos(): Long?
    fun poseRepos(hz: Long)
    /** Sky → rig (receive), rig → sky (receive), sky → rig (transmit), rig → sky (transmit). */
    fun posteRx(satHz: Long): Long
    fun satDepuisPoste(posteHz: Long): Long
    fun posteTx(satHz: Long): Long
    fun satDepuisPosteTx(posteHz: Long): Long
    /**
     * May the rig be sent [posteHz]? By default one of the satellite bands;
     * the PC adds the IFs of its converter table (a 28 MHz transverter).
     */
    fun atteignable(posteHz: Long): Boolean = BandPlan.band(posteHz) != BandPlan.Band.AUTRE
    /**
     * FT8/FT4 wants the data modes (USB-D, LSB-D, FM-D): every mode the loop
     * writes carries the data flag, so arming or putting a mode back never
     * undoes it. False by default.
     */
    fun donnees(): Boolean = false
    /** The rig is keyed (PTT held): no mode write until it is released; frequencies go on. */
    fun emissionEnCours(): Boolean = false
    /**
     * FT8/FT4 listens: the downlink written in [StationCat.PAS_FIN_HZ] steps
     * instead of 20 Hz (see [StationCat.pasDopplerHz]). False by default.
     */
    fun dopplerFin(): Boolean = false
    /**
     * The range rate (km/s) computed for the instant [tMs] itself, null when unknown. [satellite] is refreshed about once a
     * second, and late when the station is busy: with FT8/FT4 listening ([dopplerFin]) the downlink is aimed with this instead
     * ([StationCat.INTERVALLE_FIN_MS]). Null by default: the loop keeps the position as it is.
     */
    fun vitesseRadialeA(tMs: Long): Double? = null
}

/** What the loop shows: the rig's frequencies (sky), who drives the RX dial, its mode read back. */
data class EtatBoucleCat(
    val descenteHz: Long? = null,
    val monteeHz: Long? = null,
    val rxPilote: Boolean = false,
    val mode: String? = null,
    val modeEcart: Boolean = false,
    /** The data flag read back with the mode (USB-D…), null when not read. */
    val donnees: Boolean? = null,
    /** The last reads of the rig's frequency failed in a row: what is shown is the last known state, not a fresh one. */
    val lectureIncertaine: Boolean = false,
    /** The same for the mode. */
    val modeIncertain: Boolean = false,
    /** How many times the rig was switched to its SUB band since the link opened (the whole app's, not only the loop's). */
    val basculesSub: Long = 0L,
    /** Dial gestures seen (a click or more of the knob while the loop drives), by the loop's reads or by the check before a switch. */
    val gestes: Long = 0L,
    /** Writes held back instead of switching the band: a gesture seen just before, or the calm that follows one. */
    val basculesEvitees: Long = 0L,
    /** The calm after a gesture is on: nothing selects SUB. */
    val calme: Boolean = false,
)

/**
 * The CAT Doppler loop: sets the rig up for the satellite, then each round
 * (~100 ms) works out both frequencies and writes them when they moved —
 * letting go of the dial while the operator turns it. What used to be the
 * phone's ViewModel's `catTick`, shared now with the PC.
 */
class StationCat(private val monde: MondeCat, private val horloge: () -> Long = System::currentTimeMillis) {

    private val _etat = MutableStateFlow(EtatBoucleCat())
    val etat: StateFlow<EtatBoucleCat> = _etat.asStateFlow()
    private fun change(f: EtatBoucleCat.() -> EtatBoucleCat) = _etat.update { it.f() }

    // CAT session state (set up once when SAT mode armed for a transmitter).
    private var catArmedFor: Int? = null      // catnum currently armed
    private var catArmedTxDesc: String? = null
    private var lastSentDl = 0L
    private var lastSentUl = 0L
    private var catLayout: DispositionSat = DispositionSat.CROSS_BAND

    // Who holds the RX VFO: the operator, or us.
    private val rxArbiter = RxArbiter()

    /**
     * Same arbitration for FM, with a much coarser hand. 20 Hz recognises a
     * gesture on a linear transponder; in FM the rig rounds what we write to
     * its tuning step, and that rounding, read back, would look like an
     * operator gesture — control released every 100 ms with nobody touching
     * anything. A real FM channel change is at least 5 kHz; 1.5 kHz is wide
     * for one and out of reach for the other.
     */
    private val fmArbiter = RxArbiter(moveHz = 1_500L, plancherHz = 1_500L)

    /**
     * TX knob arbiter. Same class as RX on purpose: the problem is identical —
     * the rig does not say *who* turned the knob, and what we read after
     * writing looks exactly like a gesture. A separate arbiter would drift.
     */
    private val txArbiter = RxArbiter()

    /**
     * A TX knob gesture was seen and not yet absorbed. Without this flag,
     * absorption would fire on every round while the arbiter holds control —
     * i.e. always — and every rig rounding would drift into the shift.
     */
    @Volatile private var mainSurMoletteTx = false

    /** When a read-back far outside the band last had everything written again (ms). */
    private var repriseHorsBandeMs = Long.MIN_VALUE / 2

    /** Loop rounds since the rig's mode was last asked. */
    private var toursDepuisLeMode = 0
    /** Rounds since the last arming; -1 when nothing is left to check. */
    private var toursApresArmement = -1
    /** The uplink's mode written at the last arming: the check after it is skipped when the wish has changed since (a gesture). */
    private var monteeArmee: ModePoste? = null

    /**
     * What was last written to the rig and read back from it, in sky Hz (0:
     * nothing yet). Only noted on the way, for the pass log: nothing reads
     * them in the loop.
     */
    @Volatile var ecritDescenteHz = 0L; private set
    @Volatile var ecritMonteeHz = 0L; private set
    @Volatile var luDescenteHz = 0L; private set

    /**
     * The access tone written at the last arming (tenths of Hz, 0: none),
     * and how many armings so far: who changes the tone (SO-50's arming)
     * knows when the rig has it. -1 before any.
     */
    @Volatile var tonArme = -1; private set
    @Volatile var armements = 0L; private set

    // ---------------------------------------------- the fine Doppler (FT8/FT4)

    /** Written − ideal on the downlink, instant by instant, for the FT8/FT4 decoder ([decalageAudioHz]). */
    val ecartDescente = EcartDescente()
    /** The downlink last written by the loop (sky Hz, the fine aim included), and when. */
    private var ecritFinDl = 0L
    private var derniereEcritureDlMs = Long.MIN_VALUE / 2
    /** The loop's pace, ms between two rounds (smoothed; 0 before two rounds). */
    private var periodeTourMs = 0.0
    private var dernierTourMs = Long.MIN_VALUE / 2
    /** Each downlink write, for the Doppler log ([ecrituresAJournaliser]); the oldest dropped beyond [ECRITURES_MAX]. */
    private val ecrituresJournal = java.util.concurrent.ConcurrentLinkedQueue<fr.f4ioz.satcombo.domain.JournalDoppler.Ecriture>()

    /** The Hz to add to the audio heard at [tMs] (UTC ms) to take the CAT's steps out of it; null when not known. */
    fun decalageAudioHz(tMs: Long): Double? = ecartDescente.ecartHz(tMs)

    /** The downlink writes made since the last call, oldest first (the Doppler log takes them each second). */
    fun ecrituresAJournaliser(): List<fr.f4ioz.satcombo.domain.JournalDoppler.Ecriture> {
        val l = ArrayList<fr.f4ioz.satcombo.domain.JournalDoppler.Ecriture>()
        while (true) l += ecrituresJournal.poll() ?: break
        return l
    }

    private fun noteEcritureDl(dlHz: Long, v: Visee?, ulHz: Long?) {
        val t = horloge()
        ecritFinDl = dlHz; derniereEcritureDlMs = t
        if (v != null) ecartDescente.ecrit(t, dlHz)
        ecrituresJournal.add(fr.f4ioz.satcombo.domain.JournalDoppler.Ecriture(t, dlHz, v?.idealeHz, v?.penteHzS, v?.avanceMs, ulHz))
        while (ecrituresJournal.size > ECRITURES_MAX) ecrituresJournal.poll()
    }

    /**
     * Where the downlink should be: [idealeHz] now, [penteHzS] its slope, and [cibleHz] the value to write — the ideal
     * [avanceMs] ahead, half the time until the next write, so that the dial sits as much above the ideal as below between two
     * writes (a sawtooth centred on the signal rather than all on one side).
     */
    private class Visee(val cibleHz: Long, val idealeHz: Double, val penteHzS: Double, val avanceMs: Long)

    /**
     * The fine aim with FT8/FT4 listening and the range rate known for the instant ([MondeCat.vitesseRadialeA]), null otherwise
     * (the loop then writes as it always did). [baseHz]: calibration and offsets, added after the Doppler.
     */
    private fun visee(restHz: Long, baseHz: Long, now: Long): Visee? {
        if (!monde.dopplerFin()) return null
        val r0 = runCatching { monde.vitesseRadialeA(now) }.getOrNull() ?: return null
        val r1 = runCatching { monde.vitesseRadialeA(now + 1_000L) }.getOrNull() ?: return null
        if (!r0.isFinite() || !r1.isFinite()) return null
        val pente = -restHz * (r1 - r0) / Doppler.C_KM_S
        val parSeuil = if (kotlin.math.abs(pente) > 1e-6) 1000.0 * PAS_FIN_HZ / kotlin.math.abs(pente) else AVANCE_MAX_MS * 2.0
        val avance = (maxOf(INTERVALLE_FIN_MS.toDouble(), periodeTourMs, parSeuil) / 2.0).coerceAtMost(AVANCE_MAX_MS.toDouble()).toLong()
        val cible = Doppler.downlink(restHz, r0 + (r1 - r0) * avance / 1000.0) + baseHz
        return Visee(cible, restHz * (1.0 - r0 / Doppler.C_KM_S) + baseHz, pente, avance)
    }

    /** How the audio moves when the dial goes up: −1 in USB (and CW), +1 in LSB, times the converter's own sense. */
    private fun signeAudio(t: Transmitter, dlSat: Long): Int {
        val sens = if (monde.posteRx(dlSat + 1_000_000L) >= monde.posteRx(dlSat)) 1 else -1
        return (if (mode(t, isUplink = false).civ == 0x00) 1 else -1) * sens
    }

    /** The round's aim noted for the decoder, or everything forgotten when there is none (the operator's hand, no fresh Doppler). */
    private fun noteVisee(t: Transmitter, v: Visee?, now: Long) {
        if (v == null) { ecartDescente.oublie(); return }
        ecartDescente.ancre(now, v.idealeHz, v.penteHzS, signeAudio(t, Math.round(v.idealeHz)))
    }

    /** The fine write is due: the aim [PAS_FIN_HZ] away from what the rig has, and [INTERVALLE_FIN_MS] since the last write. */
    private fun finDue(v: Visee?, now: Long): Boolean =
        v != null && kotlin.math.abs(v.cibleHz - ecritFinDl) >= PAS_FIN_HZ && now - derniereEcritureDlMs >= INTERVALLE_FIN_MS

    // ---------------------------------------------- what the rest of the app tells

    // ---------------------------------------------- the band switch and the knob

    private var dernierGesteMs = Long.MIN_VALUE / 2
    private var gestes = 0L
    private var evitees = 0L
    /** Downlink-only writes since the last pair (see [DL_SEULS_MAX]). */
    private var dlSeuls = 0
    /** A gesture moved the dial (and the rig, which holds the pair, moved the uplink): the next write is a whole pair. */
    private var paireRequise = false
    /**
     * Downlink reads missed in a row while the software drove a linear transponder: the CI-V line is busy (the rig keying
     * a CW text answers late), not a hand on the dial. Up to [LECTURES_MANQUEES_MAX] of them the Doppler goes on from the
     * rest frequency; counted in reads, not in time, since one slow round already lasts longer than a read's timeout.
     */
    private var lecturesManquees = 0

    /** No band switch for [CALME_APRES_GESTE_MS] after the last dial gesture seen. */
    fun calmeActif(now: Long = horloge()): Boolean = now - dernierGesteMs < CALME_APRES_GESTE_MS

    private fun noteGeste(now: Long) {
        gestes++; dernierGesteMs = now; paireRequise = true
        change { copy(gestes = this@StationCat.gestes, calme = true) }
    }

    private fun noteEvitee() { evitees++; change { copy(basculesEvitees = evitees) } }

    /**
     * Does writing this pair select the uplink's band (SUB) on a CI-V rig, with the receive dial the operator's? Cross-band, one rig, the
     * downlink read from it. The two-rig pairs and QO-100 (downlink on the dongle) never switch anything and are left as they were.
     */
    private fun basculeLaMoletteDuPoste(sameBand: Boolean, auPoste: Boolean): Boolean =
        auPoste && !sameBand && !monde.poste().paire && !monde.emetSeul()

    /**
     * Just before a write that selects SUB: the downlink is read once more, and if the dial moved since the last read the loop saw,
     * the operator's hand is on it: **nothing is switched**, the arbiter holds, the gesture is counted. True when the write must wait.
     */
    private suspend fun gardeMolette(now: Long, sameBand: Boolean): Boolean {
        if (calmeActif(now)) { noteEvitee(); return true }
        val frais = lireDescente(sameBand) ?: return false
        if (!rxArbiter.controle(frais, now)) return false
        noteGeste(now); lastSentDl = 0L; noteEvitee()
        return true
    }

    /**
     * The downlink read failed: may the Doppler still be written (from the rest chosen, else the passband's centre)? Only
     * when the software drives, something was written already, the last read saw the rig quiet (our own write read back, or nothing moved),
     * and fewer than [LECTURES_MANQUEES_MAX] reads were missed in a row. Never during the calm after a gesture.
     */
    private fun lectureManqueeTolerable(): Boolean =
        rxArbiter.driven && rxArbiter.calme && lastSentDl != 0L &&
            lecturesManquees < LECTURES_MANQUEES_MAX && !calmeActif()

    /** The uplink's threshold: wider on the rigs that hold the pair themselves (see [SEUIL_MONTEE_BASCULE_HZ]), else 20 Hz as always. */
    private fun seuilMonteeHz(bascule: Boolean): Long =
        if (bascule && SuiviMontee.posteSuitSeul(monde.modelePoste()) && !monde.dopplerFin()) SEUIL_MONTEE_BASCULE_HZ else 20L

    /** The knob hold delay, the same for RX, FM and TX: two seconds too long is too long everywhere. */
    fun regleMaintien(ms: Long) { rxArbiter.regle(ms); fmArbiter.regle(ms); txArbiter.regle(ms) }

    /** Something the arming depends on changed (transponder, mode, tone): set the rig up again. */
    fun oublieArmement() { catArmedFor = null; catArmedTxDesc = null }

    /** Doppler hold released: everything is written again, the rig set up again. */
    fun relache() {
        lastSentDl = 0L; lastSentUl = 0L
        lecturesManquees = 0
        oublieArmement()
        rxArbiter.reset(); fmArbiter.reset()
        ecartDescente.oublie()
    }

    /** The TX knob changed role (shift control or not). */
    fun moletteTxChange() { txArbiter.reset(); mainSurMoletteTx = false }

    /** RX Doppler switched: the dial is the operator's until the loop takes it again. */
    fun dopplerRxChange(on: Boolean) {
        rxArbiter.reset()
        if (!on) change { copy(rxPilote = false) }
    }

    /**
     * Another satellite: nothing read from the rig stands for it. Where the
     * rig sits is the old satellite's frequency, not an operator's choice:
     * SatMe drives again, everything written again, the rig set up again.
     */
    fun nouveauSatellite() {
        ecritDescenteHz = 0L; ecritMonteeHz = 0L; luDescenteHz = 0L
        lectureDl.oublie(); lectureMode.oublie()
        lastSentDl = 0L; lastSentUl = 0L
        rxArbiter.reset(); fmArbiter.reset(); txArbiter.reset()
        mainSurMoletteTx = false; repriseHorsBandeMs = Long.MIN_VALUE / 2
        oublieArmement()
        ecartDescente.oublie()
        change { copy(descenteHz = null, monteeHz = null) }
    }

    private var lectureLibreMs = 0L
    private var lectureLibreActive = false

    /**
     * Nothing drives the rig (no satellite followed): where it stands, READ ONLY, put in the state so the top bar, FT4 on the ground and the
     * EME know the dial (and the TX VFO in split). A reading that fails leaves the old one shown for [PEREMPTION_LECTURE_MS] at most, then
     * the frequency is unknown again: never an old value kept as if just read.
     */
    suspend fun lisLibre() {
        if (!monde.connecte()) return
        val t = horloge()
        val lu = runCatching { monde.poste().lisPoste() }.getOrNull()
        if (lu == null) {
            if (lectureLibreActive && t - lectureLibreMs > PEREMPTION_LECTURE_MS) { lectureLibreActive = false; change { copy(descenteHz = null, monteeHz = null) } }
            return
        }
        lectureLibreMs = t; lectureLibreActive = true
        change { copy(descenteHz = monde.satDepuisPoste(lu.rxHz), monteeHz = lu.txHz?.let { monde.satDepuisPosteTx(it) }, rxPilote = false) }
    }

    /** The rig is gone. */
    fun deconnecte() {
        lectureLibreActive = false
        catArmedFor = null
        rxArbiter.reset(oublieArrondi = true); fmArbiter.reset(oublieArrondi = true); txArbiter.reset(oublieArrondi = true)
        toursDepuisLeMode = 0
        lecturesManquees = 0
        ecritDescenteHz = 0L; ecritMonteeHz = 0L; luDescenteHz = 0L
        lectureDl.oublie(); lectureMode.oublie()
        ecartDescente.oublie()
        _etat.value = EtatBoucleCat()
    }

    // ---------------------------------------------- the boundary between sky and rig
    //
    // These are the only places in the CAT loop where a frequency changes
    // domain. Everywhere else — Doppler, inversion, knob arbitration, write
    // thresholds — everything is in satellite frequencies and must stay so:
    // a `lastSentDl` mixing both domains would break the 20 Hz threshold, and
    // the arbiter would take our own command for an operator gesture.

    /**
     * What the rig can do. A frequency outside its bands is not a computation
     * error but a path that does not go through it: on a typical QO-100
     * station the downlink leaves the LNB at 739 MHz for the dongle, and the
     * rig only transmits on 144 or 432. Sending it 10 GHz would just get a
     * silent NAK ten times a second. Hence this guard, right where the
     * frequency becomes a frame.
     */
    fun atteignableParLePoste(posteHz: Long): Boolean = monde.atteignable(posteHz)

    /**
     * Does the downlink reach the rig? Asked before reading it back: otherwise
     * what we read would be the TX frequency, and the arbiter would see an
     * operator gesture on every round.
     */
    private fun descenteAuPoste(dlSat: Long): Boolean =
        !monde.emetSeul() && atteignableParLePoste(monde.posteRx(dlSat))

    /** Writes the downlink/uplink pair, each through its converter (QO-100 too). */
    suspend fun ecrireCouple(dlSat: Long, ulSat: Long, sameBand: Boolean) {
        val poste = monde.poste()
        if (monde.emetSeul()) { ecrireMontee(ulSat, sameBand); return }
        val dl = monde.posteRx(dlSat)
        if (!atteignableParLePoste(dl)) { ecrireMontee(ulSat, sameBand); return }
        val ul = monde.posteTx(ulSat)
        if (!atteignableParLePoste(ul)) {
            // The uplink goes elsewhere: keep only the downlink.
            poste.ecrisDescente(dl)
            ecritDescenteHz = dlSat
            return
        }
        poste.ecrisCouple(dl, ul, sameBand)
        ecritDescenteHz = dlSat; ecritMonteeHz = ulSat
        publieBascules()
    }

    /** The switch counter of the rig, on the state (after each write that may have selected SUB). */
    private fun publieBascules() { val b = monde.poste().basculesSub; if (_etat.value.basculesSub != b) change { copy(basculesSub = b) } }

    /** Writes the uplink only — when the operator holds the receive side. */
    private suspend fun ecrireMontee(ulSat: Long, sameBand: Boolean) {
        val ul = monde.posteTx(ulSat)
        if (!atteignableParLePoste(ul)) return
        monde.poste().ecrisMontee(ul, sameBand)
        ecritMonteeHz = ulSat
        publieBascules()
    }

    /** The rig's downlink as last read (sky Hz), and whether the reads still succeed ([LectureCat]). */
    private val lectureDl = fr.f4ioz.satcombo.cat.LectureCat<Long>()
    private val lectureMode = fr.f4ioz.satcombo.cat.LectureCat<Int>(seuil = 2)

    /**
     * Reads the downlink back and converts it straight to sky frequency. A failed read
     * (null) keeps the last known state ([lectureDl]) and is flagged on the status; it is
     * never turned into a value to write.
     */
    private suspend fun lireDescente(sameBand: Boolean): Long? {
        val lu = runCatching { monde.poste().lisDescente(sameBand) }.getOrNull()?.let { monde.satDepuisPoste(it) }
        lectureDl.note(lu, horloge())
        if (lu != null) luDescenteHz = lu
        signaleIncertitude()
        return lu
    }

    private fun signaleIncertitude() {
        val a = lectureDl.incertaine; val b = lectureMode.incertaine
        if (_etat.value.lectureIncertaine != a || _etat.value.modeIncertain != b) change { copy(lectureIncertaine = a, modeIncertain = b) }
    }

    // ---------------------------------------------- the transponder's rules

    private fun centreRx(t: Transmitter): Long? {
        val lo = t.downlinkLowHz ?: return null
        val hi = t.downlinkHighHz ?: lo
        return (lo + hi) / 2
    }

    companion object {
        /** A frequency read this long ago, and not since, is no longer known (ms). */
        const val PEREMPTION_LECTURE_MS = 5_000L
        /** Downlink reads missed in a row that still leave the Doppler running (see [lecturesManquees]). */
        const val LECTURES_MANQUEES_MAX = 3

        /** The fastest range rate of a low orbit, km/s. */
        const val VITESSE_MAX_KMS = 7.6
        /** Beyond the band and its Doppler, what a hand might still do (tuning past an edge, another FM channel). */
        const val MARGE_HORS_BANDE_HZ = 20_000L
        /** The downlink's step while FT8/FT4 listens ([pasDopplerHz]). */
        const val PAS_FIN_HZ = 4L
        /**
         * With FT8/FT4 listening and the range rate known for the instant ([MondeCat.vitesseRadialeA]), the downlink is aimed
         * again between two of the writes the position's second brings, but never sooner than this after the last write: at
         * most five of these a second, the budget [pasDopplerHz] already counted on, plus the one the position's refresh brings
         * (about one a second, carrying the uplink exactly as before). An IC-9700 pair is four CI-V frames, ~50 ms each at 40 ms
         * pacing, so the loop's own round is the usual bound: 2 to 3 writes a second at a pass's fastest, against ~1 before.
         */
        const val INTERVALLE_FIN_MS = 200L
        /** The aim never looks further ahead than this ([visee]). */
        const val AVANCE_MAX_MS = 1_000L
        /** Downlink writes kept for the log between two of its seconds. */
        const val ECRITURES_MAX = 600

        /**
         * No band switch (SUB selected) for this long after the last dial gesture seen: a click of the knob landing on the uplink's band
         * moves the downlink too, by the rig's own tracking, and the screen flips. The loop's own takeover delay (2 s) is longer, but
         * the switches of the loop are also asked outside it (the power read…): this is the floor of all of them.
         */
        const val CALME_APRES_GESTE_MS = 1_500L

        /**
         * The uplink's threshold on an IC-9700, IC-910 or IC-9100 in satellite mode, for voice, CW and data other than FT8/FT4: 50 Hz,
         * instead of 20. These rigs hold the pair, and the uplink's Doppler is a third of the downlink's (145 against 435 MHz): 50 Hz of
         * uplink is about a minute of a LEO pass's slow part, inaudible on a voice (a 50 Hz offset of a SSB signal is far under what
         * the other station tunes by) and under the 100 Hz tolerance of a CW tone. With FT8/FT4 listening ([MondeCat.dopplerFin]) the
         * threshold stays 20 Hz: a message is 50 Hz wide. FM has its own 200 Hz.
         */
        const val SEUIL_MONTEE_BASCULE_HZ = 50L

        /**
         * With the wide threshold, the downlink is written alone (MAIN stays selected, no switch) between two pairs, at most this many times
         * in a row: if the rig moves the uplink with the downlink on a CI-V write, the uplink is not left to drift by more than that.
         * 0: always a whole pair, as before.
         */
        const val DL_SEULS_MAX = 2
    }

    /** True if the chosen transmitter is FM (fixed channels) vs linear transponder. */
    private fun isFmMode(t: Transmitter): Boolean {
        if (t.isTransponder) return false
        return ModeRadio.surFm(t.mode, t.baud)
    }

    /** Effective inversion: manual override if set, else the transmitter's flag. */
    private fun effectiveInvert(t: Transmitter): Boolean = monde.inversionForcee() ?: t.invert

    /** How the loop sets the rig up for [t]: satellite mode (cross-band), split (same band), or receive only. */
    fun dispositionPour(t: Transmitter): DispositionSat = layoutFor(t)

    private fun layoutFor(t: Transmitter): DispositionSat {
        val dl = t.downlinkLowHz ?: centreRx(t) ?: 0L
        val ul = t.uplinkLowHz ?: 0L
        return when {
            ul <= 0L -> DispositionSat.BEACON
            kotlin.math.abs(dl - ul) > 10_000_000L -> DispositionSat.CROSS_BAND
            else -> DispositionSat.SAME_BAND   // V/V or U/U, e.g. ISS FM
        }
    }

    /** Map a transmitter mode string to an IC-9700 CI-V mode byte. */
    private fun civModeFor(t: Transmitter, isUplink: Boolean): Int {
        val m = t.mode?.uppercase() ?: ""
        return when {
            // The operator's own choice, a gesture on the page: the uplink in CW until he takes it back.
            isUplink && monde.monteeCw() -> 0x03
            // FM, and the digital modes heard in FM (ISS APRS is "AFSK").
            ModeRadio.surFm(m, t.baud) -> 0x05
            // Linear in CW op-mode (a transponder, or a fixed SSB pair such as an FT4 preset): use CW both sides.
            (t.isTransponder || paireBlu(t)) && monde.modeCw() -> 0x03
            m.contains("CW") -> 0x03
            // A preset of an inverting satellite (a fixed pair): the uplink is the downlink's mirror, USB heard goes up as LSB.
            fixeInverse(t) && isUplink && m.contains("USB") -> 0x00
            fixeInverse(t) && isUplink && m.contains("LSB") -> 0x01
            // Linear SSB: by convention downlink USB; uplink mirror is LSB if inverting.
            t.isTransponder && effectiveInvert(t) -> if (isUplink) 0x00 else 0x01  // LSB up / USB down
            m.contains("LSB") -> 0x00
            else -> 0x01  // USB default
        }
    }

    /** A fixed pair (not a transponder's band) heard in SSB with an uplink: an FT4/FT8 preset through a linear transponder. */
    private fun paireBlu(t: Transmitter): Boolean {
        val m = t.mode?.uppercase() ?: return false
        return !t.isTransponder && (t.uplinkLowHz ?: 0L) > 0L && (m.contains("USB") || m.contains("LSB"))
    }

    /** A fixed pair (not a transponder's band) that inverts: an FT4/FT8 preset through an inverting linear transponder. */
    private fun fixeInverse(t: Transmitter): Boolean = !t.isTransponder && t.invert && (t.uplinkLowHz ?: 0L) > 0L

    /** FT-817 mode string for a transmitter leg (same policy as civModeFor). */
    private fun ft817ModeFor(t: Transmitter, isUplink: Boolean): String {
        val m = (t.mode ?: "").uppercase()
        return when {
            isUplink && monde.monteeCw() -> "CW"
            ModeRadio.surFm(m, t.baud) -> "FM"
            (t.isTransponder || paireBlu(t)) && monde.modeCw() -> "CW"
            m.contains("CW") && !isUplink -> "CW"
            t.isTransponder && effectiveInvert(t) -> if (isUplink) "LSB" else "USB"
            fixeInverse(t) && isUplink && m.contains("USB") -> "LSB"
            fixeInverse(t) && isUplink && m.contains("LSB") -> "USB"
            m.contains("LSB") -> "LSB"
            else -> "USB"
        }
    }

    private fun mode(t: Transmitter, isUplink: Boolean): ModePoste {
        val civ = civModeFor(t, isUplink)
        return ModePoste(civ, ft817ModeFor(t, isUplink), donnees = (monde.donnees() || (!t.isTransponder && ModeRadio.donnees(t.mode, t.baud))) && civ in fr.f4ioz.satcombo.cat.CivController.MODES_DONNEES)
    }

    /** The mode the loop wants on the uplink now (the transponder's, or CW while [MondeCat.monteeCw]); null without a transponder. */
    fun modeMonteeVoulu(): ModePoste? = monde.transpondeur()?.let { mode(it, isUplink = true) }

    /** The mode the loop wants on the downlink now (the transponder's); null without a transponder. */
    fun modeDescenteVoulu(): ModePoste? = monde.transpondeur()?.let { mode(it, isUplink = false) }

    /**
     * Extract a CTCSS tone (tenths of Hz) from a transmitter description such as
     * "Mode V/U FM - Voice Repeater CTCSS 67.0". Returns 0 if none found.
     */
    private fun autoCtcssTenthHz(t: Transmitter): Int {
        val d = t.description
        val m = Regex("""(?:CTCSS|TONE|PL)\s*:?\s*(\d{2,3}(?:[.,]\d)?)""", RegexOption.IGNORE_CASE)
            .find(d) ?: return 0
        val hz = m.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return 0.0.toInt()
        return Math.round(hz * 10).toInt()
    }

    /** Effective CTCSS: explicit user setting wins; else auto-detected from name. */
    fun effectiveCtcss(t: Transmitter): Int {
        if (monde.ctcssChoisi() > 0) return monde.ctcssChoisi()
        return if (monde.ctcssAuto()) autoCtcssTenthHz(t) else 0
    }

    /**
     * A read-back (sky Hz, offsets removed) no hand on this satellite would
     * give: on another band, or beyond the band plus the largest Doppler of a
     * low orbit (7.6 km/s) plus a margin. It is where the previous satellite
     * left the rig (SO-50 at 436.795, then RS-44 chosen): taking it for a
     * gesture kept the rig there for a whole pass.
     */
    private fun loinDeLaBande(t: Transmitter, luHz: Long): Boolean {
        val bas = minOf(t.downlinkLowHz ?: return false, t.downlinkHighHz ?: t.downlinkLowHz!!)
        val haut = maxOf(t.downlinkLowHz!!, t.downlinkHighHz ?: bas)
        if (BandPlan.band(luHz) != BandPlan.band(bas)) return true
        val marge = Math.round(haut * VITESSE_MAX_KMS / Doppler.C_KM_S) + MARGE_HORS_BANDE_HZ
        return luHz < bas - marge || luHz > haut + marge
    }

    /**
     * Before the arbiter: a read-back far outside the band is not a gesture,
     * SatMe drives. When the rig is not where we last put it, everything is
     * written again — at most once a second, so a rig that refuses is not
     * hammered ten times a second.
     */
    private fun horsBande(t: Transmitter, luHz: Long, lu: Long, arbitre: RxArbiter): Boolean {
        if (!loinDeLaBande(t, luHz)) return false
        arbitre.reset()
        val now = horloge()
        if (kotlin.math.abs(lu - lastSentDl) >= 20 && now - repriseHorsBandeMs >= 1_000L) {
            lastSentDl = 0L; lastSentUl = 0L
            repriseHorsBandeMs = now
        }
        return true
    }

    /** Doppler threshold: FM channels move by 200 Hz steps at least, SSB by 20 (or [PAS_FIN_HZ], [pasDopplerHz]). */
    private fun dopplerThreshold(t: Transmitter): Long = if (isFmMode(t)) 200L else pasDopplerHz()

    /**
     * The step the SSB downlink is written by: 20 Hz, inaudible on a voice; [PAS_FIN_HZ] while FT8/FT4 listens
     * ([MondeCat.dopplerFin]). Each 20 Hz write is a jump in the audio, and in between every signal slides with
     * the Doppler: a sawtooth of 20 Hz, a second long at 20 Hz/s on a LEO pass (RS-44, 27 October 2026). An FT8
     * signal (6.25 Hz tones) is then never read, FT4 (20.8 Hz) loses 3 to 5 dB; 4 Hz steps leave them whole
     * (`Ft8DentsTest`). About five writes a second at the fastest, the loop's pace being ten.
     */
    fun pasDopplerHz(): Long = if (monde.dopplerFin()) PAS_FIN_HZ else 20L

    // ---------------------------------------------- the loop

    /** Arm the radio for the current satellite according to its RF layout. */
    private suspend fun armCatForCurrent() {
        // Doppler hold: arming writes mode, split and tone — that is touching
        // the rig. Return before the "already armed" test so nothing is
        // recorded as done: full arming happens on release.
        if (monde.maintienDoppler()) return
        // Keyed, or the rig keys a CW text: arming writes modes, never between PTT on and off. Done at release.
        if (pasDeReglage()) return
        val catnum = monde.catnum() ?: return
        val t = monde.transpondeur() ?: return
        if (catArmedFor == catnum && catArmedTxDesc == t.description) return
        val layout = layoutFor(t)
        val poste = monde.poste()
        val tone = effectiveCtcss(t)
        runCatching {
            poste.arme(layout, mode(t, isUplink = false), mode(t, isUplink = true),
                if (isFmMode(t) && tone > 0) tone else 0)
        }
        catArmedFor = catnum
        catArmedTxDesc = t.description
        toursApresArmement = 0
        monteeArmee = mode(t, isUplink = true)
        catLayout = layout
        tonArme = if (isFmMode(t) && tone > 0) tone else 0
        armements++
        lastSentDl = 0L; lastSentUl = 0L
        rxArbiter.reset(); fmArbiter.reset()
        // New satellite, new bands: what the driver knew about the rig is
        // void, and this is exactly when the order of the two writes is decided.
        poste.oublieBandes()
    }

    /**
     * One CAT cycle (~100 ms).
     *  - FM cross-band (V/U): both legs Doppler-tuned (MAIN downlink, SUB uplink).
     *  - FM same-band (V/V, ISS): split A/B; RX on VFO A, TX on VFO B.
     *  - Linear: read the operator's RX dial; pause Doppler while it moves; resume
     *    after RxArbiter.holdMs of quiet (setting, 2 s by default). While the
     *    dial turns, SuiviMontee decides whether the uplink follows (at once,
     *    except on single-knob rigs such as the IC-9700).
     *  - Beacon: receive-only, Doppler on downlink only.
     */
    suspend fun tour() {
        if (!monde.connecte()) return
        val debutTour = horloge()
        val ecartTours = debutTour - dernierTourMs
        dernierTourMs = debutTour
        if (ecartTours in 1..5_000) periodeTourMs = if (periodeTourMs <= 0.0) ecartTours.toDouble() else 0.8 * periodeTourMs + 0.2 * ecartTours
        // An APRS frame is going out: no frequency write for that second or two.
        if (monde.aprsEnEmission()) return
        // The rig's own CW text does not stop the loop: only the settings that would cut it wait ([pasDeReglage]).
        val poste = monde.poste()
        poste.basculesSub.let { b -> if (_etat.value.basculesSub != b) change { copy(basculesSub = b) } }
        if (_etat.value.calme && !calmeActif()) change { copy(calme = false) }
        val pos = monde.satellite()
        val belowHorizon = pos == null || pos.elevationDeg < 0
        if (belowHorizon && !monde.sousHorizonAussi()) {
            val dlNow = lireDescente(sameBand = false)
            // Below the horizon nobody drives: the hold countdown restarts
            // from zero at AOS.
            rxArbiter.reset(); fmArbiter.reset()
            if (dlNow != null) change { copy(descenteHz = dlNow, rxPilote = false) }
            return
        }
        val rr = pos?.rangeRateKmS ?: 0.0
        val t = monde.transpondeur() ?: return
        lectureLibreActive = false
        armCatForCurrent()
        val shift = monde.calibrationHz()
        val txShift = monde.decalageTxHz()

        when (catLayout) {
            DispositionSat.BEACON -> {
                val dlRest = monde.repos() ?: centreRx(t) ?: return
                val dl = Doppler.downlink(dlRest, rr) + shift + monde.afcRxHz()
                if (monde.maintienDoppler()) {
                    ecartDescente.oublie()
                    // On hold, show the rig as it is, not the command we do not
                    // send (that would fake tracking). Read via `lireDescente`,
                    // so already a sky frequency, never the LNB IF.
                    val lu = lireDescente(sameBand = false)
                    change { copy(descenteHz = lu ?: lectureDl.dernier ?: dl, monteeHz = null, rxPilote = false) }
                } else {
                    // FT8/FT4: aimed by the range rate of the instant between two of the position's seconds (no uplink here).
                    val v = if (isFmMode(t)) null else visee(dlRest, shift + monde.afcRxHz(), horloge())
                    noteVisee(t, v, horloge())
                    val dlEcrit = v?.cibleHz ?: dl
                    val dlDu = kotlin.math.abs(dl - lastSentDl) >= dopplerThreshold(t)
                    if (dlDu || finDue(v, horloge())) {
                        if (dlDu) lastSentDl = dl
                        runCatching { poste.ecrisDescente(monde.posteRx(dlEcrit)); ecritDescenteHz = dlEcrit; noteEcritureDl(dlEcrit, v, null) }
                    }
                    change { copy(descenteHz = dl, monteeHz = null) }
                }
            }

            DispositionSat.SAME_BAND -> {
                // ISS-type V/V. FM: fixed both sides + Doppler via split A/B.
                if (isFmMode(t)) interactiveFm(t, rr, shift, txShift, sameBand = true)
                else interactiveLinear(t, rr, shift, txShift, sameBand = true)
            }

            DispositionSat.CROSS_BAND -> {
                if (isFmMode(t)) interactiveFm(t, rr, shift, txShift, sameBand = false)
                else interactiveLinear(t, rr, shift, txShift, sameBand = false)
            }
        }

        surveillerLeMode(t)
        verifierApresArmement()
    }

    /**
     * Arming writes the modes BEFORE the frequencies; a rig that recalls a band's own mode when a VFO changes band
     * (the TS-2000, 2 m back to LSB) undoes it. So, a few rounds after the arming and once more later, the modes
     * are checked and written again if they moved. Never while holding or keyed.
     */
    private suspend fun verifierApresArmement() {
        if (toursApresArmement < 0) return
        toursApresArmement++
        if (toursApresArmement != 3 && toursApresArmement != 40) return
        if (toursApresArmement == 40) toursApresArmement = -1
        if (monde.maintienDoppler() || pasDeReglage()) return
        // The operator changed the uplink's mode since the arming (« Passer la montée en CW »): his choice, not checked against the old one.
        if (modeMonteeVoulu() != monteeArmee) return
        runCatching { monde.poste().verifieModes() }
    }

    /**
     * No setting of the rig now (mode, satellite mode, split, tone): it is keyed, or its keyer sends a CW text — a mode
     * written then cuts the text or changes what goes on the air. The frequencies go on all the same.
     */
    private fun pasDeReglage(): Boolean = monde.emissionEnCours() || monde.texteCwEnCours()

    /**
     * Checks and shows the rig's mode. Set once at arming, nobody looked at it
     * again: if the operator switched to LSB or the rig reverted to its band
     * memory, the screen still said USB and the other station became
     * inaudible with no explanation. So read it back, show it, and restore it
     * when it moved. One round in twenty (~2 s): the mode does not change ten
     * times a second, and the CI-V bus is busy with Doppler.
     */
    private suspend fun surveillerLeMode(t: Transmitter) {
        val poste = monde.poste()
        if (poste.paire) return
        if (++toursDepuisLeMode < 20) return
        toursDepuisLeMode = 0
        val lu = runCatching { poste.lisMode() }.getOrNull()
        lectureMode.note(lu, horloge())
        signaleIncertitude()
        // A failed read: the mode shown stays the last known one, and nothing is written back.
        if (lu == null) return
        val attendu = mode(t, isUplink = false)
        // The data flag, on the rigs SatMe switches it on: shown (USB-D), and
        // put back only while FT8/FT4 wants it — an operator's own USB-D is
        // never taken away.
        val donnees = if (poste.donneesPossibles) runCatching { poste.lisDonnees() }.getOrNull() else null
        val ecart = lu != attendu.civ || (attendu.donnees && donnees == false)
        change { copy(mode = CatDecode.civModeName(lu) + (if (donnees == true) "-D" else ""), modeEcart = ecart, donnees = donnees) }
        // Restoring the mode is a write like any other: on Doppler hold, only
        // report the mismatch; while keyed, nothing (the next look will).
        if (ecart && !monde.maintienDoppler() && !pasDeReglage())
            runCatching { poste.ecrisMode(attendu.civ, attendu.donnees) }
    }

    /**
     * FM: Doppler drives both legs, and lets go of the knob when the operator
     * touches it. It used to write both frequencies every round without
     * looking, so any manual RX touch was erased 100 ms later.
     *
     * Now the downlink is read back. A gap explained by none of our commands
     * is a gesture: go quiet, and the chosen channel becomes the new rest —
     * with the instant Doppler removed, or it would apply twice. After the
     * hold time, tracking resumes from that rest. The uplink never changes
     * channel: a satellite repeater input is fixed, only its Doppler varies.
     */
    private suspend fun interactiveFm(t: Transmitter, rr: Double, shift: Long, txShift: Long, sameBand: Boolean) {
        val ulRest = t.uplinkLowHz ?: return
        val dlObserved = lireDescente(sameBand)

        if (dlObserved != null && !horsBande(t, dlObserved - shift, dlObserved, fmArbiter)) {
            val geste = fmArbiter.observe(dlObserved, horloge())
            if (geste) {
                lastSentDl = 0L
                // The hand-picked channel is a rig frequency; rest is a
                // satellite frequency. Removing instant Doppler converts.
                monde.poseRepos(Doppler.restFromDownlink(dlObserved - shift, rr))
            }
        }

        val rest = monde.repos() ?: centreRx(t) ?: return
        val dl = Doppler.downlink(rest, rr) + shift
        val ul = Doppler.uplink(ulRest, rr) + txShift

        // No readback possible: always write — a mute rig must not lose
        // Doppler. On Doppler hold, never drive, whatever the arbiter says.
        val pilote = (dlObserved == null || fmArbiter.driven) && !monde.maintienDoppler()
        if (pilote) {
            if (kotlin.math.abs(dl - lastSentDl) >= 200 || kotlin.math.abs(ul - lastSentUl) >= 200) {
                lastSentDl = dl; lastSentUl = ul
                fmArbiter.commanded(dl)
                runCatching { ecrireCouple(dl, ul, sameBand) }
            }
            change { copy(descenteHz = dl, monteeHz = ul, rxPilote = true) }
        } else {
            // No readback (mute rig and hold): show the computed command
            // rather than nothing.
            change { copy(descenteHz = dlObserved ?: lectureDl.dernier ?: dl, monteeHz = ul, rxPilote = false) }
        }
    }

    /**
     * Linear transponder: the operator leads, then the software takes over.
     *
     * While the knob moves, read it and derive the rest frequency: the operator
     * chooses where to listen, and we touch nothing. After the hold time that
     * choice becomes a satellite frequency, and the phone tunes RX **and** TX,
     * both derived from the same frozen rest.
     *
     * **The frozen rest is the key.** Recomputing it on every read asked the rig
     * where it was only to tell it it was right: RX never moved, and TX drifted
     * with the Doppler we had just re-injected by mistake.
     */
    private suspend fun interactiveLinear(t: Transmitter, rr: Double, shift: Long, txShift: Long, sameBand: Boolean) {
        // The downlink comes back to the rig only if it can receive it. On a
        // QO-100 station it is heard on the dongle: nothing to read back or
        // arbitrate, and the rest chosen elsewhere drives TX.
        val auPoste = descenteAuPoste(monde.repos() ?: centreRx(t) ?: return)
        val dlObserved = if (auPoste) lireDescente(sameBand) else null
        if (auPoste && dlObserved == null) {
            // A missed read is not a gesture: while the software drove and the last reads were quiet, the Doppler goes on
            // from the rest frequency for a few reads; beyond, or when the operator held the dial, nothing is written.
            if (!lectureManqueeTolerable()) return
            lecturesManquees++
        } else lecturesManquees = 0
        val now = horloge()
        val loin = dlObserved != null &&
            horsBande(t, dlObserved - shift - monde.decalageRxHz() - monde.afcRxHz(), dlObserved, rxArbiter)
        val tenuParLOperateur = !rxArbiter.driven
        val geste = dlObserved != null && !loin && rxArbiter.observe(dlObserved, now)
        if (geste) { lastSentDl = 0L; noteGeste(now) }
        // The hold just ended: tracking resumes from where the dial stopped,
        // read now — not from a rest noted a few reads earlier (it moved by up
        // to 20 Hz of hysteresis, and the first write wound the dial back).
        val reprise = tenuParLOperateur && rxArbiter.driven && dlObserved != null && !loin
        val pilote = (!auPoste || rxArbiter.driven) && monde.dopplerRx() && !monde.maintienDoppler()

        // While not driving, rest is read from the rig, with calibration,
        // mode (voice/CW) and SSTV tuning offsets removed since they are
        // re-added on write.
        val lu = if (dlObserved != null)
            Doppler.restFromDownlink(dlObserved - shift - monde.decalageRxHz() - monde.afcRxHz(), rr)
        else monde.repos() ?: centreRx(t) ?: return
        val lo = t.downlinkLowHz ?: lu
        val hi = t.downlinkHighHz ?: lu
        if (!pilote) {
            val clamped = lu.coerceIn(minOf(lo, hi), maxOf(lo, hi))
            val r = monde.repos()
            if (r == null || kotlin.math.abs(r - clamped) >= 20) monde.poseRepos(clamped)
        } else if (reprise) {
            monde.poseRepos(lu.coerceIn(minOf(lo, hi), maxOf(lo, hi)))
        }
        // Driving with no rest chosen: the passband centre, never the rig's
        // read-back — that only told the rig it was right, and kept it on the
        // previous satellite's frequency.
        val rest = monde.repos() ?: if (pilote) centreRx(t) ?: lu else lu

        val ulRest = Doppler.transponderUplinkRest(
            rest, t.downlinkLowHz ?: rest, t.downlinkHighHz ?: rest,
            t.uplinkLowHz!!, t.uplinkHighHz ?: t.uplinkLowHz!!, effectiveInvert(t))
        val ul = Doppler.uplink(ulRest, rr) + txShift
        val dl = Doppler.downlink(rest, rr) + shift + monde.decalageRxHz() + monde.afcRxHz()

        // --- TX knob as shift control ---
        // `ul` = `Doppler.uplink(ulRest, rr) + txShift`; if the operator turned
        // the knob to `ulLu`, the shift expressed is `ulLu - (ul - txShift)`.
        // Two-rig duplex only, and only while driving — otherwise we would take
        // the drift of a rig not yet commanded for a gesture.
        val poste = monde.poste()
        if (monde.moletteTxDecalage() && poste.paire && !sameBand && pilote) {
            val ulLu = runCatching { poste.lisMontee() }.getOrNull()?.let { monde.satDepuisPosteTx(it) }
            if (ulLu != null) {
                // The computation lives in `MoletteTx`: it was wrong twice here,
                // untestable amid serial reads and writes. Isolated, it is
                // tested, including the Doppler drift that made the shift
                // oscillate between two values.
                if (txArbiter.observe(ulLu, now)) mainSurMoletteTx = true
                val d = MoletteTx.decide(
                    shiftHz = txShift,
                    referenceHz = lastSentUl,
                    lueHz = ulLu,
                    gesteVu = mainSurMoletteTx,
                    moletteTranquille = txArbiter.driven)
                if (d.absorbe) {
                    monde.poseDecalageTx(d.shiftHz)
                    lastSentUl = d.referenceHz
                }
                if (d.gesteConsomme) mainSurMoletteTx = false
            }
        }

        if (pilote) {
            // 20 Hz: below that the gap is inaudible and writing only loads
            // the CI-V bus — except to FT8/FT4 ([pasDopplerHz]): the
            // downlink then by finer steps (the uplink stays at 20). On a rig that
            // holds the pair itself and is switched band to band for each pair, the
            // uplink waits for [SEUIL_MONTEE_BASCULE_HZ] and the downlink goes alone
            // in between (MAIN stays selected: no band switch, nothing under the
            // operator's hand).
            val bascule = basculeLaMoletteDuPoste(sameBand, auPoste)
            val seuilUl = seuilMonteeHz(bascule)
            // FT8/FT4: the downlink aimed by the range rate of the instant ([visee]), null otherwise. Everything else — when
            // the uplink is written and what — is decided below on the position's second exactly as before: [dl] and
            // [lastSentDl] keep their old meaning, only the value written on the downlink changes.
            val v = visee(rest, shift + monde.decalageRxHz() + monde.afcRxHz(), now)
            noteVisee(t, v, now)
            val dlEcrit = v?.cibleHz ?: dl
            val dlDu = kotlin.math.abs(dl - lastSentDl) >= pasDopplerHz()
            val ulDu = kotlin.math.abs(ul - lastSentUl) >= seuilUl
            // Between those writes, the fine aim alone: the uplink sent again as it stands (the rig's uplink does not move).
            val finSeule = auPoste && !dlDu && !ulDu && finDue(v, now)
            if (dlDu || ulDu || finSeule) {
                // A write that selects SUB: not during the calm that follows a gesture, and not if the dial moved since the last read.
                if (bascule && gardeMolette(now, sameBand)) {
                    change { copy(descenteHz = dl, monteeHz = ul, rxPilote = rxArbiter.driven) }
                    return
                }
                if (finSeule) {
                    rxArbiter.commanded(dlEcrit)
                    // A pair of rigs: the receiving one alone. One rig: the whole pair, the uplink unchanged.
                    if (poste.paire) runCatching { poste.ecrisDescente(monde.posteRx(dlEcrit)); ecritDescenteHz = dlEcrit; noteEcritureDl(dlEcrit, v, null) }
                    else runCatching { ecrireCouple(dlEcrit, lastSentUl, sameBand); noteEcritureDl(dlEcrit, v, lastSentUl) }
                } else {
                    val seulDl = bascule && !ulDu && seuilUl > 20L && !paireRequise && dlSeuls < DL_SEULS_MAX && lastSentUl != 0L && atteignableParLePoste(monde.posteRx(dl))
                    lastSentDl = dl
                    rxArbiter.commanded(dlEcrit)
                    if (seulDl) {
                        dlSeuls++
                        runCatching { poste.ecrisDescente(monde.posteRx(dlEcrit)); ecritDescenteHz = dlEcrit; noteEcritureDl(dlEcrit, v, null) }
                    } else {
                        dlSeuls = 0; paireRequise = false
                        lastSentUl = ul
                        // Same for our own uplink.
                        txArbiter.commanded(ul)
                        runCatching { ecrireCouple(dlEcrit, ul, sameBand); noteEcritureDl(dlEcrit, v, ul) }
                    }
                }
            }
            change { copy(descenteHz = dl, monteeHz = ul, rxPilote = true) }
        } else {
            ecartDescente.oublie()
            // The uplink follows the RX knob — but not on every rig. "The hold
            // protects the RX knob, no reason to hold back TX" is false on a
            // dual-VFO rig with one knob: on an IC-9700 in satellite mode,
            // writing the uplink moves RX back, and the operator fights us
            // (filmed on RS-44 and FO-29: the sum of both VFOs stayed constant,
            // proof the rig held the pair). The decision is in `SuiviMontee`,
            // dependency-free and tested.
            if (SuiviMontee.doitEcrire(
                    rigModel = monde.modelePoste(),
                    operateurTourne = !rxArbiter.driven,
                    txSuitVite = monde.txSuitVite(),
                    maintienDoppler = monde.maintienDoppler(),
                    ecartHz = kotlin.math.abs(ul - lastSentUl))) {
                lastSentUl = ul
                txArbiter.commanded(ul)
                runCatching { ecrireMontee(ul, sameBand) }
            }
            change { copy(descenteHz = dlObserved ?: lectureDl.dernier, monteeHz = ul, rxPilote = false) }
        }
    }
}

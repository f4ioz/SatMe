/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.domain

import kotlin.math.abs
import kotlin.math.log10

/**
 * Full decode of one listening slot: from audio to messages.
 *
 * Chains `Ft8Signal` (reads tones) and `Ft8` (reads messages), and **decides**:
 * a candidate whose CRC fails is not shown, not even flagged.
 *
 * **The CRC is the last barrier; know what it is worth.** Random bits pass
 * the 14-bit CRC once in 16 384. At 32 candidates per slot and four slots a
 * minute, that is a false message about every two hours — rare, not never.
 * That is why [Decode] carries the SNR: a "valid" message at −20 dB from a
 * decoder that does not go below zero is not to be believed.
 */
object Ft8Decodeur {

    /**
     * A decoded message, with what is needed to judge whether to trust it.
     */
    data class Decode(
        val message: Ft8.Message,
        /** Audio frequency of the lowest tone, Hz. */
        val frequenceHz: Double,
        /** Start of the transmission within the slot, seconds. */
        val instantS: Double,
        /** SNR referred to 2500 Hz, like an FT8 report. */
        val rapportDb: Int,
        /** Sync score, for sorting and diagnostics. */
        val scoreSynchro: Float,
        /** The pass that found it: 1, or later once stronger signals were taken out. */
        val passe: Int = 1,
        /** Its frequency drift across the transmission, Hz/s: the slot's known one plus its own. */
        val penteHzS: Double = 0.0,
        /**
         * Read with what was expected ([Apriori]) rather than found by the
         * code alone: right in all likelihood, but to be shown as such.
         */
        val ap: Boolean = false,
        /** Periods whose likelihoods were summed to read it ([Memoire]): 1, the usual, from this period alone. */
        val periodes: Int = 1,
    )

    /**
     * What a QSO in progress lets us expect: my callsign and my partner's.
     *
     * A weak partner's next message is one of a few dozen (a report, R and a
     * report, RRR, RR73, 73, or its CQ); when the code fails on a candidate,
     * each is compared with what was received bit by bit, and one that agrees
     * far beyond chance is taken. Acknowledgements are expected only once
     * reports have been exchanged ([rapportsEchanges]): a 73 never comes out
     * of a QSO that has not happened.
     */
    data class Apriori(
        val moi: String,
        val partenaire: String,
        val rapportsEchanges: Boolean = false,
        /** The partner's grid (4 characters) when known: its CQ and its call with the grid. */
        val carrePartenaire: String? = null,
        /**
         * Where the partner was last read by the code alone (audio Hz, lowest tone); null: anywhere. A guess of the partner is
         * believed only within [TOLERANCE_AP_HZ] of it.
         */
        val frequenceHz: Double? = null,
    )

    /**
     * Least agreement between the received likelihoods and an expected
     * codeword, Σ llr·s / Σ |llr| (1 = every bit as sent, 0 = chance), and
     * the least lead over the next expected message. Set on the bench: over
     * 1400 noise candidates the best of 125 expected messages never passed
     * 0.40 (about five standard deviations); a partner at −22 dB gives
     * 0.6–0.8, at −23 dB 0.5–0.75.
     */
    private const val ACCORD_AP = 0.55
    /** Sync threshold of the extra spots searched during a QSO. */
    private const val SEUIL_AP = 0.7f
    private const val ECART_AP = 0.10
    /**
     * Least fraction of the 174 bits whose sign agrees with the guessed codeword (0.5: chance, σ 0.038). Set on real noise (RS-44,
     * 13/12, 627 slots × 10 guessed partners): the guesses taken there agreed on 0.49–0.70 of the bits, 0.65 at most within
     * [TOLERANCE_AP_HZ] of the partner; a true partner read only by the guess, FT4 −16 to −20 dB, 0.66–0.93.
     */
    private const val DURS_AP = 0.66
    /** How far (Hz) a guessed message may sit from where the partner was last read ([Apriori.frequenceHz]). */
    const val TOLERANCE_AP_HZ = 100.0

    /** The expected messages' codewords and their texts' 77 bits. */
    private class Attendu(val bits77: BooleanArray, val mot: BooleanArray)

    private fun attendus(ap: Apriori, mode: Ft8Signal.Mode): List<Attendu> {
        val moi = Ft8.indicatifVers28(ap.moi) ?: return emptyList()
        val lui = Ft8.indicatifVers28(ap.partenaire) ?: return emptyList()
        val l = ArrayList<Attendu>()
        fun ajoute(c1: Long, c2: Long, r: Boolean, g15: Int) {
            val m = BooleanArray(Ft8.BITS_MESSAGE)
            Ft8.ecritEntier(m, 0, 28, c1)
            Ft8.ecritEntier(m, 29, 28, c2)
            m[58] = r
            Ft8.ecritEntier(m, 59, 15, g15.toLong())
            Ft8.ecritEntier(m, 74, 3, 1L)
            val utiles = if (mode.tons == 4) Ft4.avecControle(m) else Ft8.avecControle(m)
            l += Attendu(m, Ldpc.encode(utiles))
        }
        for (r in -30..30) {
            ajoute(moi, lui, false, 32_435 + r)
            ajoute(moi, lui, true, 32_435 + r)
        }
        if (ap.rapportsEchanges) for (g in 32_402..32_404) ajoute(moi, lui, false, g)
        ap.carrePartenaire?.trim()?.uppercase()?.takeIf { Regex("[A-R]{2}[0-9]{2}").matches(it) }?.let { c ->
            val g = (c[0] - 'A') * 1800 + (c[1] - 'A') * 100 + (c[2] - '0') * 10 + (c[3] - '0')
            ajoute(moi, lui, false, g)
            ajoute(2L, lui, false, g)
        }
        return l
    }

    /**
     * What a station knows without being in a QSO: the callsigns it heard in the last hours (with their grid when
     * they sent one), and its own.
     *
     * A candidate the code cannot read on its own is compared, bit by bit as during a QSO ([Apriori]), with the
     * messages those callsigns would send: each callsign field is first compared with every known callsign (and
     * CQ) and the [PAR_CHAMP] closest kept; then every message of two kept callsigns — a report, R and a report,
     * RRR, RR73, 73, or the grid the second one is known by (its CQ, its call) — is encoded and compared with what
     * was received. One that agrees far beyond chance ([ACCORD_AP]) and far ahead of the next ([ECART_AP]), at a
     * believable start and SNR, is taken, marked [Decode.ap].
     *
     * A callsign never heard is not looked for this way: that is what keeps the a priori from inventing.
     */
    class Connus(indicatifs: Collection<String>, moi: String? = null,
                 /** The grid (4 characters) each callsign sent last, when it did. */
                 carres: Map<String, String> = emptyMap()) {
        /** The 28-bit fields: CQ, my callsign, those heard (first field); those heard (second field). */
        internal val premiers: LongArray
        internal val seconds: LongArray
        /** Grid of a heard callsign, as the 15-bit field, by its 28-bit field. */
        internal val carres = HashMap<Long, Int>()
        init {
            val entendus = indicatifs.asSequence().mapNotNull { Ft8.indicatifVers28(it) }.distinct().toList()
            val moi28 = moi?.let { Ft8.indicatifVers28(it) }
            premiers = (listOf(2L) + listOfNotNull(moi28) + entendus).distinct().toLongArray()
            seconds = entendus.filter { it != moi28 }.toLongArray()
            for ((ind, carre) in carres) {
                val c = carre.trim().uppercase().take(4)
                if (!Regex("[A-R]{2}[0-9]{2}").matches(c)) continue
                val v = Ft8.indicatifVers28(ind) ?: continue
                this.carres[v] = (c[0] - 'A') * 1800 + (c[1] - 'A') * 100 + (c[2] - '0') * 10 + (c[3] - '0')
            }
        }
        val vide: Boolean get() = seconds.isEmpty()
    }


    /**
     * What was received, period after period, where nothing could be read: a station calling CQ again and again
     * too weakly for one period is read from the sum of its periods' likelihoods (the noise adds up as the square
     * root, the signal in full: two periods, 3 dB).
     *
     * One memory per sequence: a station sends every other period, so a caller keeps two (even and odd periods)
     * and hands each period the one of its parity. Only failed candidates are kept, at most [MAXIMUM], summed
     * over at most [PERIODES_MAX] periods.
     */
    class Memoire {
        internal class Trace(val frequenceHz: Double, val instantS: Double, val douces: FloatArray, val periodes: Int)
        internal var precedentes: List<Trace> = emptyList()
        internal var courantes = ArrayList<Trace>()
        /** Forgets everything (the band or the frequency changed). */
        @Synchronized fun oublie() { precedentes = emptyList(); courantes = ArrayList() }
        internal fun fin() { precedentes = courantes.takeLast(MAXIMUM); courantes = ArrayList() }
        companion object {
            const val MAXIMUM = 200
            const val PERIODES_MAX = 4
        }
    }

    /**
     * Where the receiver is: on 2 m and above, a path changes the signal more than on HF — an aircraft's
     * reflection slides it by ten hertz a second or more, aurora and scatter make it flutter. [VHF] searches
     * drifts twice as wide and reads a symbol in two halves summed (a tone that wanders within a symbol is still
     * caught) when the straight reading failed.
     */
    enum class Bande(val penteMaxHzS: Double) { HF(0.0), VHF(16.0) }

    /** Known callsigns kept per field before whole messages are compared. */
    private const val PAR_CHAMP = 3
    /**
     * Least agreement, and least lead over the next message, of a message of callsigns heard ([Connus]): stricter
     * than during a QSO, for far more messages are compared and the callsigns kept were chosen because their bits
     * already agreed. On the bench, noise reached 0.54 with a lead under 0.10; stations at −22 to −24 dB 0.70–0.80
     * with leads of 0.17–0.37.
     */
    private const val ACCORD_CONNUS = 0.62
    private const val ECART_CONNUS = 0.15
    /** Highest SNR (dB) of a message read with the callsigns heard: above it the code alone reads a real signal. */
    private const val CONNUS_RAPPORT_MAX = -19
    /**
     * Least agreement of a word read from summed periods, over the sum and over this period alone. On the bench
     * the CQs read so (−22 to −19 dB, two periods) gave 0.89–0.98 over the sum and 0.76–0.90 alone.
     */
    private const val ACCORD_CUMUL = 0.70
    private const val ACCORD_CUMUL_SEULE = 0.40

    /** Σ llr·s / Σ |llr|, s = +1 where the codeword has a zero. */
    fun accord(douces: FloatArray, mot: BooleanArray): Double {
        var num = 0.0; var den = 0.0
        for (i in 0 until minOf(douces.size, mot.size)) {
            val v = douces[i].toDouble()
            num += if (mot[i]) -v else v
            den += abs(v)
        }
        return if (den > 0.0) num / den else 0.0
    }

    /**
     * How hard to look at a slot.
     *
     * More candidates and a lower sync threshold reach weaker stations, more
     * LDPC rounds save a few that converge late; all of it costs time, and a
     * slot must be decoded before the next one closes. [LEGERE] is what a
     * phone can always afford; [PROFONDE] is for a PC, or a low satellite
     * whose stations are all weak.
     *
     * More candidates are also more chances for noise to pass the CRC: that
     * is why the hard-decision fallback is held to a clean sync (see
     * [decode]).
     */
    enum class Profondeur(
        val candidats: Int,
        val seuilSynchro: Float,
        val toursLdpc: Int,
        /** Passes: after each, what was decoded is taken out and the rest searched again. */
        val passes: Int,
        /** Own drift searched, Hz/s each side, for candidates that failed without. */
        val penteMaxHzS: Double,
        /**
         * How many failed candidates get that search, per slot, best first:
         * it costs ten readings each, and a band full of QRM would otherwise
         * spend the slot on it.
         */
        val essaisPente: Int,
        /**
         * How many failed candidates get the second reading that follows the frequency block by block
         * ([Ft8Fin.lectureSuivie]), per slot, best first. It costs one straightening of the channel per
         * offset, a fraction of a drift search; the budget keeps a band full of QRM from spending the slot on it.
         */
        val essaisSuivi: Int = 0,
    ) {
        LEGERE(32, 1.5f, 30, 1, 0.0, 0, 0),
        NORMALE(60, 1.3f, 30, 2, 8.0, 25, 30),
        PROFONDE(120, 1.1f, 40, 3, 8.0, 60, 60),
    }

    /**
     * Fewest sync symbols the hard decisions must get right before a word
     * read without LDPC is believed: random bits pass the 14-bit CRC once in
     * 16 384, and a deep search tries many candidates. 13 of 21 for FT8,
     * 10 of 16 for FT4 (noise candidates stay below 11 of 21 on the bench): a
     * real signal strong enough to be read without the
     * code clears it easily; noise almost never does.
     */
    private fun synchroFranche(tons: IntArray, mode: Ft8Signal.Mode): Boolean =
        if (mode.tons == 4) Ft4.scoreCostas(tons) >= 10 else Ft8.scoreCostas(tons) >= 13

    /**
     * Noise bandwidth correction.
     *
     * A transform over exactly one symbol has a noise bandwidth equal to the
     * inverse of its duration (6.25 Hz for FT8); FT8 reports are referred to
     * 2500 Hz, hence a constant offset.
     */
    private fun correctionDb(mode: Ft8Signal.Mode): Double =
        10.0 * log10(2500.0 / mode.ecartHz)

    /**
     * Decodes one slot of audio.
     *
     * [cadenceHz] is the capture rate, whatever it is; resampling to the
     * mode's internal rate is done here.
     *
     * [penteHzS] is the slot's known frequency drift (Hz/s, as heard in the
     * audio): the derivative of the satellite's downlink Doppler, from the
     * ephemeris, when nothing upstream follows it. It is removed before
     * anything else (see [Ft8Signal.retirePente]); zero leaves the audio as is.
     *
     * [profondeur] sets the search budget; without it, [maximumCandidats]
     * candidates at the usual threshold (the light budget).
     *
     * [apriori], during a QSO, lets a candidate the code cannot read be
     * matched against what the partner is expected to send (see [Apriori]);
     * such decodes carry [Decode.ap].
     *
     * With a search budget that allows a drift ([Profondeur.penteMaxHzS]),
     * the slot's own shared drift is looked for too ([Ft8Signal.penteCommune]):
     * a receiver whose oscillator walks (a new LNB warming up drifted
     * 8–12 Hz/s on QO-100, 21 October) slides every station the same way,
     * beyond what each candidate's search reaches. When one stands out, the
     * slot is read again with it taken out and what is new is added.
     * [chercheDerive] false skips that (the second reading itself).
     *
     * Returns messages strongest first. An empty list — nothing passed the
     * CRC — is the most common and normal case.
     */
    fun decode(
        audio: FloatArray,
        cadenceHz: Double,
        mode: Ft8Signal.Mode = Ft8Signal.FT8,
        basseHz: Double = 200.0,
        hauteHz: Double = 3000.0,
        maximumCandidats: Int = 32,
        penteHzS: Double = 0.0,
        profondeur: Profondeur? = null,
        apriori: Apriori? = null,
        chercheDerive: Boolean = true,
        /**
         * [audio] starts this many seconds **before** the slot (the tail of the slot before): a signal that began early, whose first
         * symbols fall before the slot, is whole in it. The instants returned are still the slot's own (negative before it).
         */
        avantS: Double = 0.0,
        /**
         * Also read transmissions cut by the period's edges (started up to a second early, or late enough that
         * their end is past the audio): only their leading or trailing sync is missing ([Ft8Signal.bordMaxSymboles]).
         * Off by default: through a satellite, a copy that started early is better left alone (see [AVANT_FT4_SAT_S]).
         */
        bords: Boolean = false,
        /** The callsigns heard lately, for the a priori without a QSO ([Connus]). */
        connus: Connus? = null,
        /** This sequence's earlier periods, for summing a repeated message ([Memoire]); updated here. */
        memoire: Memoire? = null,
        bande: Bande = Bande.HF,
    ): List<Decode> {
        val o = Options(bords, connus?.takeIf { !it.vide }, memoire, bande)
        val l = if (memoire == null) decodeBrut(audio, cadenceHz, mode, basseHz, hauteHz, maximumCandidats, penteHzS, profondeur, apriori, chercheDerive, avantS, o)
            else synchronized(memoire) {
                try { decodeBrut(audio, cadenceHz, mode, basseHz, hauteHz, maximumCandidats, penteHzS, profondeur, apriori, chercheDerive, avantS, o) }
                finally { memoire.fin() }
            }
        return if (avantS == 0.0) l else l.map { it.copy(instantS = it.instantS - avantS) }
    }

    /** The engine options a terrestrial station turns on (all off: the decoder as SatMe has it). */
    private class Options(val bords: Boolean = false, val connus: Connus? = null, val memoire: Memoire? = null, val bande: Bande = Bande.HF) {
        /** Known-callsign tries left in this period (each candidate costs up to [PAR_CHAMP]² LDPC runs). */
        val essaisConnus = IntArray(1)
    }

    private fun decodeBrut(
        audio: FloatArray,
        cadenceHz: Double,
        mode: Ft8Signal.Mode,
        basseHz: Double,
        hauteHz: Double,
        maximumCandidats: Int,
        penteHzS: Double,
        profondeur: Profondeur?,
        apriori: Apriori?,
        chercheDerive: Boolean,
        avantS: Double = 0.0,
        o: Options = Options(),
    ): List<Decode> {
        if (mode.synchro.isEmpty()) return emptyList()
        val entree = Ft8Signal.reechantillonne(audio, cadenceHz, mode.cadenceHz)
        val ramene = if (penteHzS == 0.0) entree else Ft8Signal.retirePente(entree, mode.cadenceHz, penteHzS)
        // With the edges read, a block may be short of a transmission by its trailing sync (an early decoding).
        val minimum = mode.parSymbole * (mode.symboles - if (o.bords) Ft8Signal.bordMaxSymboles(mode) else 0)
        if (ramene.size < minimum) return emptyList()

        val tours = profondeur?.toursLdpc ?: Profondeur.LEGERE.toursLdpc
        val passes = profondeur?.passes ?: 1
        // Taken out pass after pass (already a copy: the caller's audio stays as given).
        val reste = ramene

        val sortie = ArrayList<Decode>()
        val dejaVus = HashSet<String>()
        // Drift searches spent so far, against the budget's.
        val essaisPente = IntArray(1)
        // Second readings that follow the frequency, spent so far; and the drift the slot's signals read so far agree on.
        val essaisSuivi = IntArray(1)
        val penteVue = DoubleArray(1) { Double.NaN }
        val attendus = apriori?.let { attendus(it, mode) }.orEmpty()
        var premier: Ft8Signal.Spectrogramme? = null
        // With what the station knows (callsigns heard, earlier periods), fainter spots are worth a try too.
        val plusBas = o.connus != null || o.memoire != null
        for (passe in 1..passes) {
            val spec = Ft8Signal.spectrogramme(reste, mode, basseHz, hauteHz)
            if (premier == null) premier = spec
            val seuil = profondeur?.seuilSynchro ?: Profondeur.LEGERE.seuilSynchro
            // During a QSO, fainter spots too: the partner may be below what
            // the code alone reads, and its expected messages are a far
            // stronger test than the sync.
            val candidats = Ft8Signal.candidats(spec,
                maximum = (profondeur?.candidats ?: maximumCandidats) + (if (attendus.isEmpty()) 0 else 60) + (if (plusBas) 30 else 0),
                scoreMinimal = if (attendus.isEmpty() && !plusBas) seuil else minOf(seuil, SEUIL_AP),
                voisins = true, bordSymboles = if (o.bords) Ft8Signal.bordMaxSymboles(mode) else 0)
            val spectre = Ft8Fin.spectre(reste, mode)
            val nouveaux = ArrayList<Lu>()
            for (c in candidats) {
                val f0 = c.frequenceHz(spec)
                val t0 = c.instantS(spec)
                // A neighbour of a signal already read in this pass: the same signal again.
                if (nouveaux.any { abs(it.decode.frequenceHz - f0) < mode.ecartHz &&
                        abs(it.decode.instantS - t0) < mode.dureeSymbole }) continue
                val penteMax = profondeur?.penteMaxHzS?.takeIf { it > 0.0 }?.let { maxOf(it, o.bande.penteMaxHzS) } ?: 0.0
                val pente = if (c.score >= seuil && essaisPente[0] < (profondeur?.essaisPente ?: 0)) penteMax else 0.0
                val budgetSuivi = if (essaisSuivi[0] < (profondeur?.essaisSuivi ?: 0) && c.score >= seuil) essaisSuivi else null
                val lu = essaie(spectre, mode, f0, t0, c.score, tours, pente, essaisPente, attendus, budgetSuivi, penteVue, avantS,
                    o, profondeur) ?: continue
                // A guess of the partner far from where it was last read is not its: on the bench, the noise read into its messages
                // anywhere in the band (RS-44, 13/12).
                if (lu.decode.ap && !auBonEndroit(lu.decode, apriori)) continue
                // Neighbouring candidates can yield the same message; keep only
                // the first, the list is already sorted by score.
                if (!dejaVus.add(lu.decode.message.brut)) continue
                nouveaux.add(lu)
                // What the signals read so far drift by, to try first on the next ones (the slot's drift is common to all).
                val lues = nouveaux.map { it.penteHzS }.filter { abs(it) >= 1.0 }.sorted()
                penteVue[0] = if (lues.isEmpty()) Double.NaN else lues[lues.size / 2]
            }
            sortie.addAll(nouveaux.map { it.decode.copy(passe = passe, penteHzS = penteHzS + it.penteHzS) })
            if (nouveaux.isEmpty() || passe == passes) break
            // Each signal read is rebuilt and taken out: the next pass hears
            // what it was hiding.
            for (lu in nouveaux) {
                // A signal read by following its frequency is not the straight one the subtraction rebuilds.
                if (lu.suivi) continue
                Ft8Signal.soustrait(reste, lu.tons, mode, lu.decode.frequenceHz, lu.decode.instantS, lu.penteHzS)
            }
        }
        // --- the slot's own drift ---
        val spec = premier
        if (chercheDerive && spec != null && profondeur != null && profondeur.penteMaxHzS > 0.0) {
            val derive = Ft8Signal.penteCommune(spec, maxHzS = DERIVE_MAX_HZ_S)
            if (abs(derive) >= DERIVE_MIN_HZ_S) {
                val vus = sortie.map { it.message.brut }.toHashSet()
                decodeBrut(audio, cadenceHz, mode, basseHz, hauteHz, maximumCandidats, penteHzS + derive, profondeur, apriori,
                    chercheDerive = false, o = Options(o.bords, o.connus, null, o.bande)).filter { vus.add(it.message.brut) }.let { sortie.addAll(it) }
            }
        }
        return sortie
    }

    /**
     * FT4 heard through a satellite: the start of a copy may be up to this many seconds **before** the slot's nominal start
     * (0.5 s into the slot, so −0.9 s on WSJT-X's DT scale, RS-44 at the start of a pass). The decoder is given that much of the
     * slot before; what started even earlier is not looked for (the sync is cut), which is also what keeps the known false decode
     * at −1.0 s out.
     */
    const val AVANT_FT4_SAT_S = 0.4

    /**
     * Where a guessed (a priori) message may start, in the slot's own time: from [AVANT_FT4_SAT_S] before the slot (the earliest
     * copy through a satellite, RS-44 at the start of a pass) to 1.5 s into it. Nominal start 0.5 s; the copies heard on RS-44 sit
     * at 0.5-1.1 s (an own echo up to 1.1 s). Beyond 1.5 s a satellite cannot be (a moon echo is at 2.5 s): it is noise
     * that looks like the guess. The bound is the same as autre logiciel's upper one, its lower one is ours.
     */
    const val AP_INSTANT_MIN_S = -AVANT_FT4_SAT_S
    const val AP_INSTANT_MAX_S = 1.5

    /** The slot's shared drift looked for up to this, Hz/s each side. */
    const val DERIVE_MAX_HZ_S = 15.0
    /** Below this, each candidate's own search is enough. */
    const val DERIVE_MIN_HZ_S = 1.5

    /** A decode and what is needed to take it out of the audio. */
    private class Lu(val decode: Decode, val tons: IntArray, val penteHzS: Double, val suivi: Boolean = false)

    /**
     * One candidate, from its rough place to a message or nothing: its own
     * channel, start, frequency and drift searched finely there
     * ([Ft8Fin.synchronise]), its tones read, LDPC, CRC, unpacking.
     */
    private fun essaie(
        spectre: Ft8Fin.Spectre,
        mode: Ft8Signal.Mode,
        f0: Double,
        t0: Double,
        score: Float,
        tours: Int,
        penteMaxHzS: Double = 0.0,
        /** Counts the drift searches made. */
        essaisPente: IntArray? = null,
        attendus: List<Attendu> = emptyList(),
        /** Counts the second readings that follow the frequency; null when none is left to spend on this candidate. */
        essaisSuivi: IntArray? = null,
        /** The drift the signals already read in this slot agree on (NaN: none yet), tried first. */
        penteVue: DoubleArray? = null,
        /** Seconds of the slot before, in front of the audio (for the a priori's time check). */
        avantS: Double = 0.0,
        /** The terrestrial options, for a candidate whose sync is worth them; null: none. */
        o: Options? = null,
        profondeur: Profondeur? = null,
    ): Lu? {
        val e = mode.ecartHz
        val canal = Ft8Fin.canal(spectre, f0, -2.5 * e, (mode.tons + 1.5) * e)
        // A rough start is within half a symbol, a rough frequency within a
        // quarter of a tone: search a little wider than that.
        val pas = e / 16
        val decalages = DoubleArray(13) { (it - 6) * pas }
        val debut = Math.round(t0 * canal.cadence).toInt()
        val l = Ft8Fin.synchronise(canal, mode, debut, Ft8Fin.PAR_SYMBOLE / 2, decalages, doubleArrayOf(0.0))
        lis(l, canal, mode, score, tours)?.let { return it }
        // --- the frequency followed ---
        //
        // The straight reading failed. Before searching drifts, which costs far more, read again with the
        // frequency followed block by block: what a signal does when the receiver is retuned in steps.
        // Only a code word that the parity accepts is believed here (no hard-decision shortcut).
        // FT8: after the drift search instead, not before: its long symbols and 6.25 Hz tones put up with a slide
        // that the following would read without telling its slope (nor letting the signal be taken out); the
        // following comes first only when no drift search is going to be made for this candidate.
        if (essaisSuivi != null && (mode.tons == 4 || penteMaxHzS <= 0.0)) {
            essaisSuivi[0]++
            lis(Ft8Fin.lectureSuivie(canal, mode, l), canal, mode, score, tours, suivi = true)?.let { return it }
        }
        // --- a fluttering tone (2 m: aircraft, aurora, scatter) ---
        if (o?.bande == Bande.VHF) lis(Ft8Fin.lectureDemi(canal, mode, l), canal, mode, score, tours, suivi = true)?.let { return it }
        if (penteMaxHzS <= 0.0) return dernier(l, canal, mode, score, tours, attendus, avantS, o, profondeur)
        essaisPente?.let { it[0]++ }

        // --- a drift of its own ---
        //
        // A station whose own Doppler nobody removes (its uplink, a rig
        // that does not follow), or a slot whose drift was not known: the
        // tones slide by a tone or more across the transmission and the
        // reading above failed. Coarse first: the drift the slot's other
        // signals agree on, when there is one, then 2 Hz/s apart over the
        // whole range; the best refined to a half, then a quarter.
        val marge = penteMaxHzS * mode.dureeS / 2
        val large = Ft8Fin.canal(spectre, f0, -2.5 * e - marge, (mode.tons + 1.5) * e + marge)
        val vue = penteVue?.get(0)?.takeIf { !it.isNaN() && abs(it) <= penteMaxHzS }
        if (vue != null) {
            val pres = Ft8Fin.synchronise(large, mode, debut, Ft8Fin.PAR_SYMBOLE / 2, decalages,
                DoubleArray(5) { vue + (it - 2) * 0.5 })
            lis(pres, large, mode, score, tours)?.let { return it }
        }
        val n = (penteMaxHzS / 2.0).toInt()
        val pentes = (-n..n).filter { it != 0 }.map { it * 2.0 }.toDoubleArray()
        val grossier = Ft8Fin.synchronise(large, mode, debut, Ft8Fin.PAR_SYMBOLE / 2, decalages, pentes)
        val fin = Ft8Fin.synchronise(large, mode, grossier.debut, 4,
            DoubleArray(5) { grossier.decalageHz + (it - 2) * pas / 2 },
            DoubleArray(9) { grossier.penteHzS + (it - 4) * 0.25 })
        lis(fin, large, mode, score, tours)?.let { return it }
        if (essaisSuivi != null) {
            essaisSuivi[0]++
            lis(Ft8Fin.lectureSuivie(large, mode, fin), large, mode, score, tours, suivi = true)?.let { return it }
        }
        if (o?.bande == Bande.VHF) lis(Ft8Fin.lectureDemi(large, mode, fin), large, mode, score, tours, suivi = true)?.let { return it }
        return dernier(l, canal, mode, score, tours, attendus, avantS, o, profondeur)
    }

    /**
     * Whether a steady tone sits in the candidate's band: one tone bin (or two, when it falls between) loud at nearly
     * every data symbol. A modulated signal holds a given tone about one symbol in eight (FT8) or four (FT4), so the
     * quiet quarter of each tone's symbols is noise; with a carrier there, even its quiet quarter stands far above
     * the median.
     */
    private fun porteuse(l: Ft8Fin.Lecture, mode: Ft8Signal.Mode): Boolean {
        val positions = Ft8Fin.positionsDonnees(mode)
        val tout = FloatArray(positions.size * mode.tons)
        var k = 0
        for (s in positions) for (t in 0 until mode.tons) tout[k++] = l.puissances[s][t]
        tout.sort()
        val mediane = tout[tout.size / 2]
        if (mediane <= 0f) return false
        for (t in 0 until mode.tons) {
            val p = FloatArray(positions.size) { l.puissances[positions[it]][t] }
            p.sort()
            if (p[p.size / 4] > PORTEUSE_FOND * mediane) return true
        }
        return false
    }

    /** How far above the median a tone's quiet quarter must stand to be a carrier. */
    private const val PORTEUSE_FOND = 3f

    /** Where a station read with what is known (a priori, sums) may start, in the period's own time, seconds (DT −1 to +2). */
    const val CONNUS_INSTANT_MIN_S = -0.5
    const val CONNUS_INSTANT_MAX_S = 2.5

    /**
     * The last chances of a candidate nothing could read: what the QSO expects ([parAttente]), then this
     * sequence's earlier periods summed ([parCumul]), then the callsigns heard lately ([parConnus]). What still
     * fails is remembered for the next period of the sequence.
     */
    private fun dernier(l: Ft8Fin.Lecture, canal: Ft8Fin.Canal, mode: Ft8Signal.Mode, score: Float, tours: Int,
                        attendus: List<Attendu>, avantS: Double, o: Options?, profondeur: Profondeur?): Lu? {
        parAttente(l, canal, mode, score, attendus, avantS)?.let { return it }
        if (o == null || (o.memoire == null && o.connus == null)) return null
        val instant = l.debut / canal.cadence - avantS
        if (instant < CONNUS_INSTANT_MIN_S || instant > CONNUS_INSTANT_MAX_S) return null
        // A carrier reads the same tone symbol after symbol: its likelihoods are a fixed pattern that some known message
        // always matches well (the bench's carriers gave agreements of 0.7-0.8). No modulated signal looks like that.
        if (porteuse(l, mode)) return null
        val douces = Ft8Fin.vraisemblances(l, mode)
        var aGarder: Memoire.Trace? = null
        o.memoire?.let { m ->
            val (lu, trace) = parCumul(l, canal, mode, score, tours, douces, m)
            if (lu != null) return lu
            aGarder = trace
        }
        o.connus?.let { c ->
            if (o.essaisConnus[0] < (profondeur?.candidats ?: Profondeur.LEGERE.candidats)) {
                o.essaisConnus[0]++
                parConnus(l, canal, mode, score, douces, c)?.let { return it }
            }
        }
        aGarder?.let { t ->
            val m = o.memoire!!
            m.courantes.removeAll { abs(it.frequenceHz - t.frequenceHz) <= 0.4 * mode.ecartHz && abs(it.instantS - t.instantS) <= 0.3 }
            m.courantes += t
        }
        return null
    }

    /**
     * This candidate summed with the same spot of the sequence's earlier periods (same frequency within 0.4 tone,
     * same start within 0.3 s). Returns what was read, or what to remember (the sum, or this period alone).
     */
    private fun parCumul(l: Ft8Fin.Lecture, canal: Ft8Fin.Canal, mode: Ft8Signal.Mode, score: Float, tours: Int,
                         douces: FloatArray, m: Memoire): Pair<Lu?, Memoire.Trace> {
        val f = canal.origineHz + l.decalageHz
        val t = l.debut / canal.cadence
        val seule = Memoire.Trace(f, t, douces, 1)
        val avant = m.precedentes.filter { abs(it.frequenceHz - f) <= 0.4 * mode.ecartHz && abs(it.instantS - t) <= 0.3 }
            .minByOrNull { abs(it.frequenceHz - f) }
        if (avant == null) return null to seule
        val somme = FloatArray(douces.size) { douces[it] + avant.douces[it] }
        val periodes = avant.periodes + 1
        val garde = if (periodes <= Memoire.PERIODES_MAX) Memoire.Trace(f, t, somme, periodes) else seule
        val bits = Ldpc.decode(somme, tours).bits ?: return null to garde
        if (accord(somme, bits) < ACCORD_CUMUL || accord(douces, bits) < ACCORD_CUMUL_SEULE) return null to garde
        val lu = verifie(bits, l, canal, mode, score) ?: return null to garde
        return Lu(lu.decode.copy(periodes = periodes), lu.tons, lu.penteHzS) to garde
    }

    /** A corrected word to a decode, if its CRC checks and it unpacks; marked [Decode.ap] by the caller as needed. */
    private fun verifie(bits: BooleanArray, l: Ft8Fin.Lecture, canal: Ft8Fin.Canal, mode: Ft8Signal.Mode, score: Float,
                        ap: Boolean = false): Lu? {
        val utiles = bits.copyOf(Ft8.BITS_UTILES)
        if (!Ft8.controleJuste(utiles)) return null
        val quatreTons = mode.tons == 4
        val message = Ft8.deplie(if (quatreTons) Ft4.message(utiles) else utiles.copyOf(Ft8.BITS_MESSAGE)) ?: return null
        val envoyes = if (quatreTons) Ft4.bitsVersSymboles(bits) else Ft8.bitsVersSymboles(bits)
        val rapport = Ft8Fin.rapportDb(l, envoyes, mode)
        if (rapport < -28) return null
        return Lu(Decode(message, canal.origineHz + l.decalageHz, l.debut / canal.cadence, rapport, score, penteHzS = l.penteHzS, ap = ap),
            envoyes, l.penteHzS)
    }

    private val MASQUE_FT4: BooleanArray by lazy { Ft4.brouille(BooleanArray(Ft8.BITS_MESSAGE)) }

    /** Agreement of a 28-bit field at [debut] with the value [v] (FT4: scrambled as sent). */
    private fun accordChamp(douces: FloatArray, debut: Int, v: Long, ft4: Boolean): Double {
        var s = 0.0
        for (k in 0 until 28) {
            val i = debut + k
            val bit = ((v shr (27 - k)) and 1L == 1L) xor (ft4 && MASQUE_FT4[i])
            s += if (bit) -douces[i] else douces[i]
        }
        return s
    }

    /** The [n] values of [valeurs] that agree best with the field at [debut]. */
    private fun meilleurs(douces: FloatArray, debut: Int, valeurs: LongArray, ft4: Boolean, n: Int): List<Long> =
        valeurs.map { it to accordChamp(douces, debut, it, ft4) }.sortedByDescending { it.second }.take(n).map { it.first }

    /** The reports and acknowledgements a station may send to another (the 15-bit field and the R bit). */
    private val BOUTS: List<Pair<Int, Boolean>> = (-30..30).flatMap { r -> listOf(32_435 + r to false, 32_435 + r to true) } +
        (32_402..32_404).map { it to false }

    /**
     * The whole chain from 77 message bits to the 174 bits sent (CRC, FT4's scrambling, LDPC parity) is affine over
     * GF(2): the word of a message is a constant XOR the words of its set bits. Built once per mode (and checked on
     * random messages), it encodes a candidate message in a few XORs instead of a full parity computation: thousands
     * of messages per candidate stay cheap.
     */
    internal class Codeur(val ft4: Boolean) {
        private fun encode(m: BooleanArray): BooleanArray = Ldpc.encode(if (ft4) Ft4.avecControle(m) else Ft8.avecControle(m))
        private fun paquet(b: BooleanArray): LongArray {
            val w = LongArray(3)
            for (i in b.indices) if (b[i]) w[i shr 6] = w[i shr 6] or (1L shl (i and 63))
            return w
        }
        val constante: LongArray = paquet(encode(BooleanArray(Ft8.BITS_MESSAGE)))
        private val base: Array<LongArray> = Array(Ft8.BITS_MESSAGE) { i ->
            val w = paquet(encode(BooleanArray(Ft8.BITS_MESSAGE) { it == i }))
            LongArray(3) { w[it] xor constante[it] }
        }
        /** The part of the word due to the integer [v] written on [longueur] bits at [debut] (without the constant). */
        fun champ(debut: Int, longueur: Int, v: Long): LongArray {
            val w = LongArray(3)
            for (k in 0 until longueur) if ((v shr (longueur - 1 - k)) and 1L == 1L) {
                val b = base[debut + k]; w[0] = w[0] xor b[0]; w[1] = w[1] xor b[1]; w[2] = w[2] xor b[2]
            }
            return w
        }
        /** Whether the shortcut gives the true word (it must: the chain is affine). */
        fun juste(alea: java.util.Random): Boolean = (0 until 8).all {
            val m = BooleanArray(Ft8.BITS_MESSAGE) { alea.nextBoolean() }
            val w = constante.copyOf()
            for (i in m.indices) if (m[i]) for (j in 0 until 3) w[j] = w[j] xor base[i][j]
            w.contentEquals(paquet(encode(m)))
        }
    }

    private val CODEURS: Array<Codeur?> by lazy {
        Array(2) { k -> Codeur(k == 1).takeIf { it.juste(java.util.Random(77L)) } }
    }

    /** Σ llr·s / Σ |llr| over bits [debut] until 174 of a packed word. */
    private fun accordPaquet(douces: FloatArray, w: LongArray, debut: Int): Double {
        var num = 0.0; var den = 0.0
        for (i in debut until Ft8.BITS) {
            val v = douces[i].toDouble()
            num += if ((w[i shr 6] ushr (i and 63)) and 1L == 1L) -v else v
            den += abs(v)
        }
        return if (den > 0.0) num / den else 0.0
    }

    /** The candidate compared with the messages of the callsigns heard; see [Connus]. */
    private fun parConnus(l: Ft8Fin.Lecture, canal: Ft8Fin.Canal, mode: Ft8Signal.Mode, score: Float,
                          douces: FloatArray, c: Connus): Lu? {
        val ft4 = mode.tons == 4
        val codeur = CODEURS[if (ft4) 1 else 0] ?: return null
        val premiers = meilleurs(douces, 0, c.premiers, ft4, PAR_CHAMP)
        val seconds = meilleurs(douces, 29, c.seconds, ft4, PAR_CHAMP)
        // Type 1 (i3 = 1), no /R: the constant part.
        val fixe = codeur.champ(74, 3, 1L).also { for (j in 0 until 3) it[j] = it[j] xor codeur.constante[j] }
        val parties = HashMap<Long, Pair<LongArray, LongArray>>()
        fun partie(v: Long) = parties.getOrPut(v) { codeur.champ(0, 28, v) to codeur.champ(29, 28, v) }
        val w = LongArray(3)
        var a1 = -1.0; var a2 = -1.0
        var meilleur: LongArray? = null
        fun essaie(p1: LongArray, p2: LongArray, g15: Int, r: Boolean) {
            val pg = codeur.champ(59, 15, g15.toLong())
            val pr = if (r) codeur.champ(58, 1, 1L) else null
            for (j in 0 until 3) w[j] = fixe[j] xor p1[j] xor p2[j] xor pg[j] xor (pr?.get(j) ?: 0L)
            // Judged on the bits after the two callsigns only: those were chosen because they agreed, the rest were not.
            val v = accordPaquet(douces, w, 57)
            if (v > a1) { a2 = a1; a1 = v; meilleur = longArrayOf(w[0], w[1], w[2]) } else if (v > a2) a2 = v
        }
        val carres = c.carres
        for (a in premiers) for (b in seconds) {
            if (a == b) continue
            val p1 = partie(a).first; val p2 = partie(b).second
            carres[b]?.let { essaie(p1, p2, it, false) }
            // CQ carries a grid, never a report.
            if (a != 2L) for ((g, r) in BOUTS) essaie(p1, p2, g, r)
        }
        val trouve = meilleur ?: return null
        val mot = BooleanArray(Ft8.BITS) { (trouve[it shr 6] ushr (it and 63)) and 1L == 1L }
        val utiles = mot.copyOf(Ft8.BITS_UTILES)
        if (!Ft8.controleJuste(utiles)) return null
        val bits77 = if (ft4) Ft4.message(utiles) else utiles.copyOf(Ft8.BITS_MESSAGE)
        val m = Attendu(bits77, mot)
        if (a1 < ACCORD_CONNUS || a1 - a2 < ECART_CONNUS) return null
        val message = Ft8.deplie(m.bits77) ?: return null
        val envoyes = if (ft4) Ft4.bitsVersSymboles(m.mot) else Ft8.bitsVersSymboles(m.mot)
        val rapport = Ft8Fin.rapportDb(l, envoyes, mode)
        // Read so only where the code alone could not have: a "signal" that shows −17 dB and still fails the code is
        // damaged or no signal at all (on the bench: a carrier's skirt, guessed into four false messages).
        if (rapport < -28 || rapport > CONNUS_RAPPORT_MAX) return null
        return Lu(Decode(message, canal.origineHz + l.decalageHz, l.debut / canal.cadence, rapport, score, penteHzS = l.penteHzS,
            ap = true), envoyes, l.penteHzS)
    }

    /**
     * The last chance of a candidate during a QSO: the expected message
     * that agrees best with what was received, if it agrees far beyond
     * chance, far ahead of the next one, at a believable SNR.
     */
    private fun parAttente(l: Ft8Fin.Lecture, canal: Ft8Fin.Canal, mode: Ft8Signal.Mode, score: Float,
                           attendus: List<Attendu>, avantS: Double = 0.0): Lu? {
        if (attendus.isEmpty()) return null
        // A guessed message is only believed where a satellite copy can be: the instant (in the slot's own time) between
        // [AP_INSTANT_MIN_S] and [AP_INSTANT_MAX_S]. A guess accepted at 1.9 s was a report that nobody had sent.
        val instant = l.debut / canal.cadence - avantS
        if (instant < AP_INSTANT_MIN_S || instant > AP_INSTANT_MAX_S) return null
        val douces = Ft8Fin.vraisemblances(l, mode)
        var meilleur: Attendu? = null
        var a1 = -1.0; var a2 = -1.0
        for (a in attendus) {
            val v = accord(douces, a.mot)
            if (v > a1) { a2 = a1; a1 = v; meilleur = a } else if (v > a2) a2 = v
        }
        val m = meilleur ?: return null
        if (a1 < ACCORD_AP || a1 - a2 < ECART_AP) return null
        val message = Ft8.deplie(m.bits77) ?: return null
        val envoyes = if (mode.tons == 4) Ft4.bitsVersSymboles(m.mot) else Ft8.bitsVersSymboles(m.mot)
        val rapport = Ft8Fin.rapportDb(l, envoyes, mode)
        if (rapport < -28) return null
        // The agreement is weighted by the likelihoods: a few strong bits (a spur, a burst) can carry it on noise. Most bits must
        // agree by their sign as well.
        val d = durs(douces, m.mot)
        if (d < DURS_AP) return null
        sondeAp?.invoke(SondeAp(message.brut, canal.origineHz + l.decalageHz, a1, a2, d, porteuse(l, mode), rapport))
        return Lu(Decode(message, canal.origineHz + l.decalageHz, l.debut / canal.cadence, rapport, score,
            ap = true), envoyes, l.penteHzS)
    }

    /** A guessed decode of the partner sits within [TOLERANCE_AP_HZ] of where it was last read (when that is known). */
    private fun auBonEndroit(d: Decode, ap: Apriori?): Boolean {
        val f = ap?.frequenceHz ?: return true
        if (d.message.appelant?.uppercase() != ap.partenaire.trim().uppercase()) return true
        return abs(d.frequenceHz - f) <= TOLERANCE_AP_HZ
    }

    /** What a guess was taken on, for the bench: agreement and the next one's, hard bits agreeing (fraction), a carrier, the SNR. */
    internal class SondeAp(val texte: String, val frequenceHz: Double, val accord: Double, val second: Double, val durs: Double,
                           val porteuse: Boolean, val rapport: Int)
    /** The bench's listener of the guesses taken; null in use. */
    @Volatile internal var sondeAp: ((SondeAp) -> Unit)? = null

    /** The fraction of bits whose sign agrees with [mot]. */
    private fun durs(douces: FloatArray, mot: BooleanArray): Double {
        val n = minOf(douces.size, mot.size)
        var k = 0
        for (i in 0 until n) if ((douces[i] < 0f) == mot[i]) k++
        return k.toDouble() / n
    }

    /** A candidate's tones, read where it sits, to a message or nothing. */
    private fun lis(l: Ft8Fin.Lecture, canal: Ft8Fin.Canal, mode: Ft8Signal.Mode, score: Float, tours: Int, suivi: Boolean = false): Lu? {

        // --- error correction first ---
        //
        // If LDPC does not converge, fall back to hard decisions: free, and
        // it saves very strong signals the decoder may reject when the
        // graph oscillates.
        val douces = Ft8Fin.vraisemblances(l, mode)
        val corrige = Ldpc.decode(douces, tours).bits
        val tons = Ft8Fin.tons(l)
        // The only place the two modes differ: FT4 packs two bits per
        // symbol instead of three and scrambles the 77 message bits before
        // the CRC. Past that, same CRC, format and unpacking.
        val quatreTons = mode.tons == 4
        if (corrige == null && (suivi || !synchroFranche(tons, mode))) return null
        val bits = corrige ?: (if (quatreTons) Ft4.symbolesVersBits(tons)
                   else Ft8.symbolesVersBits(tons))
        val utiles = bits.copyOf(Ft8.BITS_UTILES)
        // CRC first: no point unpacking what is wrong.
        if (!Ft8.controleJuste(utiles)) return null
        val brut = if (quatreTons) Ft4.message(utiles)
                   else utiles.copyOf(Ft8.BITS_MESSAGE)
        val message = Ft8.deplie(brut) ?: return null
        // The tones actually sent, for the SNR: the codeword's when LDPC
        // gave one, else what was read.
        val envoyes = if (corrige == null) tons
            else if (quatreTons) Ft4.bitsVersSymboles(corrige) else Ft8.bitsVersSymboles(corrige)
        return Lu(Decode(
            message = message,
            frequenceHz = canal.origineHz + l.decalageHz,
            instantS = l.debut / canal.cadence,
            rapportDb = Ft8Fin.rapportDb(l, envoyes, mode),
            scoreSynchro = score,
            penteHzS = l.penteHzS
        ), envoyes, l.penteHzS, suivi)
    }

    /**
     * Estimates a candidate's SNR, in dB in 2500 Hz.
     *
     * At the sync positions the expected tone carries signal plus noise; noise
     * is measured beside the signal band (see below). The difference gives
     * the signal, then the ratio is referred to the reference bandwidth.
     *
     * **It saturates at the top.** The Gaussian smoothing of the transitions
     * spreads a little energy either side, indistinguishable from noise, so
     * above about 15 dB the estimate stops rising. That does not hurt its job
     * (trust is decided at the bottom end), but SatMe reports are not
     * comparable with WSJT-X for strong stations.
     */
    fun rapportDb(
        spec: Ft8Signal.Spectrogramme,
        c: Ft8Signal.Candidat,
        mode: Ft8Signal.Mode
    ): Int {
        val pasParSymbole = mode.parSymbole / spec.pasTemps
        val largeur = (mode.tons - 1) * spec.raieParTon

        var attendu = 0.0
        var bruitSomme = 0.0
        var bruitComptes = 0L
        for ((position, tonAttendu) in mode.synchro) {
            val t = c.pas + position * pasParSymbole
            attendu += spec.puissance(t, c.raie + tonAttendu * spec.raieParTon).toDouble()
            // Noise is measured **outside** the signal band, not on its other
            // tones. The Gaussian smoothing leaks into those, and taking the
            // leak for noise capped the estimate near −9 dB: a clean signal
            // looked as poor as a buried one. Six guard bins leave the skirt
            // behind.
            for (d in 6..24) {
                val bas = c.raie - d
                val haut = c.raie + largeur + d
                if (bas >= 0) { bruitSomme += spec.puissance(t, bas).toDouble(); bruitComptes++ }
                if (haut < spec.nbRaies) {
                    bruitSomme += spec.puissance(t, haut).toDouble(); bruitComptes++
                }
            }
        }
        if (bruitComptes == 0L) return -99
        val n = mode.synchro.size.toDouble()
        val bruit = bruitSomme / bruitComptes
        val signal = (attendu / n) - bruit
        if (bruit <= 0.0 || signal <= 0.0) return -99
        val brut = 10.0 * log10(signal / bruit) - correctionDb(mode)
        // FT8 reports span −24 to +30; beyond that the number means nothing
        // and a wild value would cast doubt on the rest.

        return brut.coerceIn(-30.0, 30.0).toInt()
    }
}

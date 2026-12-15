/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.cw.skimmer

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.sqrt

/**
 * The second stage, for the trace the operator looks at and for weak
 * signals: a **hidden semi-Markov model** of the keying, decoded by
 * Viterbi — after the method of Bell's thesis (1977: a Markov model
 * of the sender, marks, gaps, their lengths and the speed as hidden
 * states), written here from that description.
 *
 * - **Observations.** The frames' power, grouped so that a dot is about
 *   eight of them; their likelihood under « key down » (a carrier in
 *   noise: Rician) and « key up » (noise alone), the noise and the
 *   carrier's power fitted by EM over the last four seconds, the carrier
 *   then followed mark by mark — fading moves it, the model follows.
 * - **States.** The Morse trie ([CodeMorse.TRIE]): a mark leads to a node,
 *   a short gap goes on in the same letter, a letter gap or a word gap
 *   ends it — so only real characters can come out, each weighed by how
 *   common it is ([CodeMorse.FREQUENCE]). Each segment's length is a
 *   log-normal around 1, 3 (dash ratio learnt), 1, 3, 7 dots (the weight
 *   learnt: a heavy one shortens the gaps), wide enough for a hand.
 * - **Speed.** Three models side by side, their dots apart by a factor
 *   0.75, 1 and 1.33; every two seconds the one that explains the last
 *   four seconds clearly best, twice running (its path's score), becomes
 *   the centre — the speed as a
 *   hidden variable, judged on the evidence. Within it, the path's own
 *   marks refine the dot and the dash ratio.
 * - **Decision.** The best path is followed with a fixed lag (about
 *   twelve dots): what lies further back is final and given out.
 *
 * Every segment's score is a sum of per-observation log-likelihood ratios
 * (prefix sums), so a dash in noise is judged on all of its length — that
 * is where the gain over a threshold comes from.
 */
class DecodeurFin(
    private val sortie: (String, Float) -> Unit,
    pointTramesInitial: Double = 1200.0 / 20 / CanalCw.TRAME_MS,
    /** The three speed models (false: the centre one only — the speed search's trial decoders). */
    hypotheses: Boolean = true,
) : DecodeurCwTrace {
    private val trie = CodeMorse.TRIE
    private val nN = trie.taille
    private val terminaux = (1 until nN).filter { trie.caractere[it] != null }.toIntArray()
    private val avecEnfants = BooleanArray(nN) { trie.enfants[it][0] >= 0 || trie.enfants[it][1] >= 0 }
    /** Each character's log prior (its share of the traffic, weighed by [PRIOR]): a letter always costs something. */
    private val priorLog = run {
        val total = terminaux.sumOf { CodeMorse.FREQUENCE[trie.caractere[it]] ?: 0.02 }
        DoubleArray(nN) { n -> val c = trie.caractere[n] ?: return@DoubleArray 0.0; PRIOR * ln((CodeMorse.FREQUENCE[c] ?: 0.02) / total) }
    }

    // ---- speed and grouping
    private var pointTrames = pointTramesInitial.coerceIn(3.0, 80.0)
    private var q = groupe(pointTrames)
    private var ratio = 3.0
    /** The element gap over the dot (1: weight 50; less: a heavy weight). */
    private var espace = 1.0
    private val espaces = ArrayDeque<Double>()
    /** The gaps between letters as the path read them (in dots, letter gaps and word gaps together), to learn the sender's spacing. */
    private val ecartsLettres = ArrayDeque<Double>()
    /** The sender's letter gaps and word gaps over the standard 3 and 7 dots (1: standard; a slow-spaced sender or one who runs his words together moves them). */
    private var facLettre = 1.0
    private var facMot = 1.0
    private val u: Double get() = pointTrames / q

    override val wpm: Double get() = 1200.0 / (pointTrames * CanalCw.TRAME_MS)

    // ---- observations
    private var accP = 0.0
    private var nAccP = 0
    private val fenetre = DoubleArray(1024)
    private var nFen = 0L
    /** Noise power and key-down carrier power (the frames' scale). */
    private var bruit = 1.0
    private var signal = 0.0
    private var pret = false
    /** The key-down carrier over the noise, in the channel (dB). */
    @Volatile var snrDb = -99.0; private set

    /** Observations so far: the time axis every model shares. */
    private var tau = 0L
    private val cum = DoubleArray(R)               // prefix sums of the LLR, by absolute step
    private val llrs = FloatArray(L)

    // ---- the speed models
    private val modeles = if (hypotheses) Array(3) { Modele(FACTEURS[it], 0L) } else Array(1) { Modele(1.0, 0L) }
    private val actif = modeles.size / 2
    private var derniereComparaison = 0L
    private var candidat = -1

    // ---- output
    private var dernierFin = -1L
    /** The silence before the letter being given (dots; NaN: unknown) — a hint for the word gaps ([DecoupeMots]). */
    @Volatile var ecartPoints = Double.NaN; private set
    private val vitesses = ArrayDeque<Double>()
    private val traits = ArrayDeque<Double>()

    /** Learns the speed from its own path (off: the speed given stays, for the tests). */
    var apprentissage = true
    private var niveauxFixes = false

    /** The levels given once and for all (the tests' bound: what the model does with perfect levels). */
    fun fixeNiveaux(bruit: Double, signal: Double) { this.bruit = bruit; this.signal = signal; pret = true; niveauxFixes = true }

    init { tablesPartout() }

    override fun vide() { dernierFin = tau }

    /** For diagnostics: the model's state in one line. */
    fun diagnostic(): String = "q=$q point=%.1f ratio=%.2f espace=%.2f snr=%.1f local=%.2f tau=$tau fin=$dernierFin".format(pointTrames, ratio, espace, snrDb,
        if (signal > 0) signalLocal / signal else 0.0)

    /** The fast decoder's dot, to start from (or to come back to when this one has lost the sender). */
    fun suisPoint(pointRapide: Double) {
        if (pointRapide <= 0) return
        if (kotlin.math.abs(pointRapide / pointTrames - 1) > 0.35) { pointTrames = pointRapide.coerceIn(3.0, 80.0); changeVitesse(true) }
    }

    /**
     * The levels measured first on frames already heard ([historique], the trace's last seconds), so that the
     * decoding of those same frames starts with the right noise and carrier. Nothing is decoded here.
     */
    fun amorce(historique: FloatArray, n: Int = historique.size, sansPasse: Boolean = false) {
        if (!sansPasse && apprentissage && !niveauxFixes && PRE_PASSES > 0 && n >= 1500 && wpm >= 8.0) apprendsSurHistorique(historique, n)
        val obs = ArrayList<Double>()
        var i = 0
        while (i + q <= n) { var s = 0.0; for (k in 0 until q) s += historique[i + k]; obs += s / q; i += q }
        val m = min(obs.size, fenetreObs())
        if (m < 24) return
        for (k in 0 until m) fenetre[k] = obs[k]
        nFen = m.toLong()
        ajusteNiveaux(m)
        nFen = 0
        amorce = true
    }
    private var amorce = false

    /** The last eight seconds of frames as they came, to check the speed on the evidence now and then. */
    private val brut = FloatArray((8000 / CanalCw.TRAME_MS).toInt())
    private var nBrut = 0L
    private var derniereVerif = 0L
    private var vitesseSuspecte = 0.0
    private var nSuspecte = 0

    /**
     * The speed's check, every second: the dot the last eight seconds' runs point to ([choisisPoint]) against the
     * one in use. When it is far (more than 1.6 times either way) twice running, at the same place, the decoder had
     * started on a wrong speed (a trace caught on its first marks, a neighbour's) and the three hypotheses 0.75, 1, 1.33
     * would take twenty seconds to walk there: it goes there now.
     */
    private fun verifieVitesse() {
        // Only on a signal: in the hiss the runs point anywhere.
        if (!VERIFIE_VITESSE || nBrut < brut.size || modeles.size != 3 || wpm < 10.0 || !pret || partMarques < 0.2 || snrDb < 1.0) { nSuspecte = 0; return }
        val n = brut.size
        val h = FloatArray(n) { brut[((nBrut + it) % n).toInt()] }
        val c = choisisPoint(h, indice = pointTrames)
        val rapport = c / pointTrames
        if (rapport in 1 / 1.6..1.6) { nSuspecte = 0; return }
        if (nSuspecte > 0 && kotlin.math.abs(c / vitesseSuspecte - 1) < 0.2) nSuspecte++ else { vitesseSuspecte = c; nSuspecte = 1 }
        if (nSuspecte < 2) return
        nSuspecte = 0
        pointTrames = c.coerceIn(3.0, 80.0)
        changeVitesse(true)
    }

    /**
     * A quick start: the sender is learnt (dot, dash ratio, element gap, the letter and word spacing) by reading the
     * history once with a throw-away decoder, [PRE_PASSES] times, each pass starting from what the one before learnt;
     * what is learnt is the starting point of this decoder, which then decodes the same frames for good. Without it the
     * first ten or twenty seconds are read with a standard sender's habits, and a hand's weight splits letters.
     */
    private fun apprendsSurHistorique(historique: FloatArray, n: Int) {
        var essai: DecodeurFin? = null
        repeat(PRE_PASSES) {
            val e = DecodeurFin({ _, _ -> }, essai?.pointTrames ?: pointTrames)
            if (essai != null) { e.ratio = essai!!.ratio; e.espace = essai!!.espace; e.facLettre = essai!!.facLettre; e.facMot = essai!!.facMot }
            e.amorce(historique, n, sansPasse = true)
            var i = 0
            while (i < n) { e.trame(historique[i]); i++ }
            e.decide(true)
            essai = e
        }
        val e = essai ?: return
        // A speed that ran away (the dot twice as long: a half-speed reading) is not trusted, nor what was learnt with it.
        if (kotlin.math.abs(e.pointTrames / pointTrames - 1) > MAX_ECART_PRE) return
        pointTrames = e.pointTrames; ratio = e.ratio; espace = e.espace; facLettre = e.facLettre; facMot = e.facMot
        q = groupe(pointTrames)
        for (i in modeles.indices) modeles[i] = Modele(if (modeles.size == 3) FACTEURS[i] else 1.0, 0L)
        tablesPartout()
    }

    override fun trame(p: Float) {
        brut[(nBrut % brut.size).toInt()] = p; nBrut++
        suisEvanouissement()
        accP += p; nAccP++
        if (nAccP < q) return
        val x = accP / nAccP
        accP = 0.0; nAccP = 0
        observe(x)
    }

    private fun observe(x: Double) {
        fenetre[(nFen % fenetre.size).toInt()] = x; nFen++
        val nF = min(nFen, fenetre.size.toLong()).toInt()
        val parFenetre = fenetreObs()
        // Primed: the levels are kept until the window holds enough of its own.
        if (!niveauxFixes && (nFen % 16 == 0L || !pret) && (!amorce || nF >= min(parFenetre, 200))) ajusteNiveaux(min(nF, parFenetre))
        val l = if (!pret) 0.0 else llrFading(x, local())
        // The carrier's level followed mark by mark (fading, QSB): the frames that look keyed pull it, quickly.
        if (pret && !niveauxFixes && signal > 0 && (l > 0.5 || x > 3 * bruit)) {
            if (signalLocal <= 0) signalLocal = signal
            signalLocal = (signalLocal + ALPHA_LOCAL * ((x - bruit) - signalLocal)).coerceIn(signal / PLANCHER_LOCAL, signal * 5)
        }
        val t = tau + 1
        cum[(t % R).toInt()] = cum[(tau % R).toInt()] + l
        llrs[(tau % L).toInt()] = l.toFloat()
        tau = t
        for (m in modeles) m.avance(t)
        if (t % max(8L, (2 * u).toLong()) == 0L) decide(false)
        // Every two seconds: the model that explains the last seconds best leads.
        if (modeles.size == 3 && t - derniereComparaison >= (2000.0 / (CanalCw.TRAME_MS * q)).toLong()) { derniereComparaison = t; compare() }
        if (modeles.size == 3 && t - derniereVerif >= (1000.0 / (CanalCw.TRAME_MS * q)).toLong()) { derniereVerif = t; verifieVitesse() }
    }

    /** The levels' window: four seconds, or forty dots for a slow sender (observations). */
    private fun fenetreObs(): Int = (max(4000.0, 40 * pointTrames * CanalCw.TRAME_MS) / (CanalCw.TRAME_MS * q)).toInt().coerceIn(32, fenetre.size)

    /**
     * The log-likelihood ratio of one observation (a power): key down (a carrier of power [signal] in noise of power
     * [bruit]: Rician) against key up (noise alone) — K·(−A/N + ln I₀(2√(PA)/N)). Its zero lies near half the
     * key-down amplitude, where the channel's smoothing ramps cross: a mark keeps its length however strong.
     */
    private fun llr(p: Double, a: Double = signal): Double {
        if (a <= 0) return 0.0
        val z = 2 * sqrt(max(p, 0.0) * a) / bruit
        return (K * (-a / bruit + lnI0(z))).coerceIn(-LLR_MAX, LLR_MAX)
    }

    /**
     * The ratio with the carrier's level uncertain (fading): « key down » is a mixture over a few levels around [a]
     * (twice it down to a thirty-second), most weight on [a] — a mark in a sudden fade is still a mark, at a small cost.
     */
    private fun llrFading(p: Double, a: Double): Double {
        if (a <= 0) return 0.0
        var s = 0.0
        for (k in NIVEAUX.indices) s += POIDS_NIVEAUX[k] * exp(llr(p, a * NIVEAUX[k]))
        return ln(s).coerceIn(-LLR_MAX, LLR_MAX)
    }

    // ---- fast, deep fading (QSB): a threshold reader follows it better than a model of one carrier level
    private val pics = DoubleArray(16)
    private var nPics = 0
    private var serieQsb = 0
    private var depassement = Long.MIN_VALUE / 2
    /** The swing of the carrier's peaks over the last eight seconds (dB; 0: not known). */
    @Volatile var ecartQsbDb = 0.0; private set
    /** True while the carrier's peaks swing by more than [ECART_QSB_DB] for a few seconds running, then held ninety seconds: the fast decoder reads better then. */
    val evanouissement: Boolean get() = tau - depassement < (90000.0 / (CanalCw.TRAME_MS * q)).toLong()

    /**
     * Every half second: the level of the carrier's peaks (the 85th percentile of the last half second's frames, in dB over
     * the noise) — a half second with no carrier in it (a gap) is left out. Over the last eight seconds, how far the
     * peaks went up and down: a fade of 12 dB and more, again and again, is beyond what one carrier level can follow.
     */
    private fun suisEvanouissement() {
        val pas = (500 / CanalCw.TRAME_MS).toInt()
        if (nBrut < pas || nBrut % pas != 0L || !pret || bruit <= 0) return
        val tri = DoubleArray(pas) { brut[((nBrut - pas + it) % brut.size).toInt()].toDouble() }
        tri.sort()
        val pic = tri[(pas * 0.85).toInt()]
        pics[(nPics++ % pics.size)] = if (pic > 4 * bruit) 10 * kotlin.math.log10(pic / bruit) else Double.NaN
        val v = pics.filter { !it.isNaN() }
        if (nPics < pics.size || v.size < 8) { serieQsb = 0; return }
        ecartQsbDb = v.max() - v.min()
        if (ecartQsbDb > ECART_QSB_DB) { if (++serieQsb >= 3) depassement = tau } else serieQsb = 0
    }

    /** The carrier's level as followed now (the window's, until a mark has been seen). */
    private fun local(): Double = if (signalLocal > 0) signalLocal else signal
    private var signalLocal = 0.0

    /**
     * The levels from the last [n] observations, by EM on the two shapes [llr] knows: noise alone and a carrier in
     * noise. Started from the lower quarter (the quarter point of the channel's noise, as grouped here, is 0.37 of
     * its mean) and from the mean (marks fill about 44 % of Morse's time); then each observation is shared between
     * key up and key down by its ratio, and the noise, the carrier and the share of marks measured again. A silence
     * brings the carrier down to nothing (the ratios to zero: no letter from hiss).
     */
    private var partMarques = 1.0
    private var signalMemoire = 0.0

    private fun ajusteNiveaux(n: Int) {
        if (n < 24) return
        val x = DoubleArray(n) { fenetre[((nFen - 1 - it) % fenetre.size).toInt()] }
        if (!pret) {
            val tri = x.sortedArray()
            bruit = max(tri[(n * 0.25).toInt()] / 0.37, 1e-30)
            signal = max(0.0, (x.average() - bruit) / 0.44)
        }
        var pi = 0.4
        repeat(6) {
            var w1 = 0.0; var w0 = 0.0; var s1 = 0.0; var s0 = 0.0
            for (v in x) {
                val r = 1.0 / (1.0 + exp(-(llr(v) + ln(pi / (1 - pi)))))
                w1 += r; w0 += 1 - r; s1 += r * v; s0 += (1 - r) * v
            }
            if (w0 > 1e-9) bruit = max(s0 / w0, 1e-30)
            signal = if (w1 > 1e-9) max(0.0, s1 / w1 - bruit) else 0.0
            partMarques = w1 / n
            pi = partMarques.coerceIn(0.05, 0.7)
        }
        // A window without a mark (the sender stopped for seconds): the carrier is not gone, it is not there to be seen. Its
        // last good level stays, so that the first marks of the next over are read at their true weight and not as faint ones.
        if (MEMOIRE_SILENCE && partMarques < 0.06 && signalMemoire > 0) signal = signalMemoire
        else if (signal > 0 && 10 * kotlin.math.log10(signal / bruit) >= 4.0) signalMemoire = signal
        snrDb = if (signal > 0) 10 * kotlin.math.log10(signal / bruit) else -99.0
        if (signalLocal > 0 && signal > 0) signalLocal = signalLocal.coerceIn(signal / PLANCHER_LOCAL, signal * 5)
        pret = true
    }

    // ------------------------------------------------------------------ speed

    /** Frames per observation, so that a dot is about eight; kept while the dot stays between 4.5 and 14 observations. */
    private fun groupe(point: Double, actuel: Int = 0): Int =
        if (actuel > 0 && point / actuel in 4.5..14.0) actuel else max(1, round(point / 8.0).toInt())

    private fun tablesPartout() { for (m in modeles) m.tables() }

    /** The dot moved: every model's tables again; the grouping changed (or [force]): everything from now on. */
    private fun changeVitesse(force: Boolean = false) {
        val nq = groupe(pointTrames, q)
        if (nq != q || force) {
            // What the path holds is given out first: the models start again from now.
            if (tau > 2) decide(true)
            q = nq; accP = 0.0; nAccP = 0; nFen = 0; pret = false
            for (i in modeles.indices) modeles[i] = Modele(if (modeles.size == 3) FACTEURS[i] else 1.0, tau)
            tablesPartout()
            derniereComparaison = tau
            dernierFin = max(dernierFin, tau)
        } else tablesPartout()
    }

    /**
     * The model whose path rose most over the last four seconds, clearly ([MARGE]) and twice running, becomes the
     * centre; the other two start again around it.
     */
    private fun compare() {
        val n = (4000.0 / (CanalCw.TRAME_MS * q)).toLong()
        val gains = modeles.map { m -> if (tau - m.debut < n) Double.NEGATIVE_INFINITY else m.gain(n) }
        val g = gains.indices.maxByOrNull { gains[it] } ?: return
        if (g == 1 || gains[g] == Double.NEGATIVE_INFINITY || gains[g] < gains[1] + MARGE) { candidat = -1; return }
        if (candidat != g) { candidat = g; return }
        candidat = -1
        // The winner's dot becomes the centre; it keeps its path, the others start afresh.
        val gagnant = modeles[g]
        pointTrames = (pointTrames * gagnant.facteur).coerceIn(3.0, 80.0)
        if (groupe(pointTrames, q) != q) { changeVitesse(); return }
        gagnant.facteur = 1.0
        modeles[1] = gagnant
        modeles[0] = Modele(FACTEURS[0], tau); modeles[2] = Modele(FACTEURS[2], tau)
        tablesPartout()
    }

    // ------------------------------------------------------------------ the model

    private class Duree(val min: Int, val log: DoubleArray)

    private fun duree(centre: Double, sigma: Double, min: Int = 1, max: Int = R - 2): Duree {
        val a = max(min, (centre * exp(-2.6 * sigma)).toInt())
        val b = min(max, (centre * exp(2.6 * sigma)).toInt() + 1).coerceAtLeast(a)
        val l = DoubleArray(b - a + 1) { val d = (a + it).toDouble(); val z = (ln(d) - ln(centre)) / sigma; -0.5 * z * z - ln(d) }
        val m = l.maxOrNull()!!
        val s = ln(l.sumOf { exp(it - m) }) + m
        for (i in l.indices) l[i] -= s
        return Duree(a, l)
    }

    /** One speed hypothesis: the dot × [facteur]; its scores over the last [R] steps, its back-pointers over [L]; started at step [debut]. */
    private inner class Modele(var facteur: Double, val debut: Long) {
        val sM = Array(R) { FloatArray(nN) }
        val sE = Array(R) { FloatArray(nN) }
        val sF = FloatArray(R); val sC = FloatArray(R); val sW = FloatArray(R); val sS = FloatArray(R); val sB = FloatArray(R)
        val bM = Array(L) { ShortArray(nN) }
        val bE = Array(L) { ShortArray(nN) }
        val bF = ShortArray(L); val bC = ShortArray(L); val bW = ShortArray(L); val bS = ShortArray(L)
        val bSde = ByteArray(L); val bB = ByteArray(L)
        /** The best score at each step (absolute: what [normalise] took off added back), to compare the models. */
        val meilleurs = DoubleArray(L)
        var decalage = 0.0
        lateinit var dPoint: Duree; lateinit var dTrait: Duree; lateinit var dEl: Duree
        lateinit var dLettre: Duree; lateinit var dMot: Duree; lateinit var dSil: Duree

        init {
            for (r in 0 until R) { sM[r].fill(MOINS); sE[r].fill(MOINS); sF[r] = MOINS; sC[r] = MOINS; sW[r] = MOINS; sS[r] = MOINS; sB[r] = MOINS }
            val r0 = (debut % R).toInt()
            sB[r0] = 0f; sW[r0] = 0f
        }

        fun tables() {
            val v = u * facteur
            dPoint = duree(v, SIGMA_MARQUE); dTrait = duree(ratio * v, SIGMA_MARQUE)
            // The weight: a dot D and an element gap G learnt apart; a letter gap is D + 2G, a word gap 3D + 4G
            // (3 and 7 units less the weight's lengthening of the mark before).
            val g = v * espace
            dEl = duree(g, SIGMA_ESPACE); dLettre = duree((v + 2 * g) * facLettre, SIGMA_ESPACE); dMot = duree((3 * v + 4 * g) * facMot, SIGMA_MOT)
            // Silence beyond a word: any length from a dot to the table's end, the same cost each.
            val a = max(1, v.toInt()); val b = R - 2
            dSil = Duree(a, DoubleArray(b - a + 1) { -ln((b - a + 1).toDouble()) })
        }

        /** How much its best score rose over the last [n] steps. */
        fun gain(n: Long): Double = meilleurs[(tau % L).toInt()] - meilleurs[((tau - n) % L).toInt()]

        /** The scores of every state at step [t] (the observation before it just came). */
        fun avance(t: Long) {
            val ri = (t % R).toInt()
            val c = cum[ri]
            val m = sM[ri]; val e = sE[ri]
            val bi = (t % L).toInt()
            val bm = bM[bi]; val be = bE[bi]
            val age = t - debut
            // Marks: each node, from its parent's element gap (or from a letter's start).
            for (n in 1 until nN) {
                val d = if (trie.dah[n]) dTrait else dPoint
                val p = trie.parent[n]
                var meilleur = MOINS.toDouble(); var bd = 0
                for (k in d.log.indices) {
                    val dd = d.min + k
                    if (dd > age) break
                    val r0 = ((t - dd) % R).toInt()
                    val avant = if (p == 0) sB[r0] else sE[r0][p]
                    if (avant <= MOINS) continue
                    val s = avant + d.log[k] + (c - cum[r0])
                    if (s > meilleur) { meilleur = s; bd = dd }
                }
                m[n] = meilleur.toFloat(); bm[n] = bd.toShort()
            }
            // Element gaps after a node that can go on.
            for (n in 1 until nN) {
                if (!avecEnfants[n]) { e[n] = MOINS; continue }
                var meilleur = MOINS.toDouble(); var bd = 0
                for (k in dEl.log.indices) {
                    val dd = dEl.min + k
                    if (dd > age) break
                    val avant = sM[((t - dd) % R).toInt()][n]
                    if (avant <= MOINS) continue
                    val s = avant + dEl.log[k]
                    if (s > meilleur) { meilleur = s; bd = dd }
                }
                e[n] = meilleur.toFloat(); be[n] = bd.toShort()
            }
            // A letter ends here: its best node, with its prior.
            var f = MOINS.toDouble(); var bf = 0
            for (n in terminaux) { if (m[n] <= MOINS) continue; val s = m[n] + priorLog[n]; if (s > f) { f = s; bf = n } }
            sF[ri] = f.toFloat(); bF[bi] = bf.toShort()
            // Letter gap, word gap (from a letter that ended earlier), silence.
            var cs = MOINS.toDouble(); var cd = 0
            for (k in dLettre.log.indices) {
                val dd = dLettre.min + k; if (dd > age) break
                val avant = sF[((t - dd) % R).toInt()]; if (avant <= MOINS) continue
                val s = avant + dLettre.log[k]; if (s > cs) { cs = s; cd = dd }
            }
            var ws = MOINS.toDouble(); var wd = 0
            for (k in dMot.log.indices) {
                val dd = dMot.min + k; if (dd > age) break
                val avant = sF[((t - dd) % R).toInt()]; if (avant <= MOINS) continue
                val s = avant + dMot.log[k]; if (s > ws) { ws = s; wd = dd }
            }
            sC[ri] = cs.toFloat(); bC[bi] = cd.toShort(); sW[ri] = ws.toFloat(); bW[bi] = wd.toShort()
            var ss = MOINS.toDouble(); var sd = 0; var sde = 0
            for (k in dSil.log.indices) {
                val dd = dSil.min + k
                if (dd > age) break
                val r0 = ((t - dd) % R).toInt()
                val a = sW[r0]; val b = sS[r0]
                val avant = max(a, b)
                if (avant <= MOINS) continue
                val s = avant + dSil.log[k]
                if (s > ss) { ss = s; sd = dd; sde = if (b >= a) 1 else 0 }
            }
            sS[ri] = ss.toFloat(); bS[bi] = sd.toShort(); bSde[bi] = sde.toByte()
            val b = maxOf(cs, ws, ss)
            sB[ri] = b.toFloat(); bB[bi] = (if (b == cs) 0 else if (b == ws) 1 else 2).toByte()
            var best = b
            for (n in 1 until nN) { if (m[n] > best) best = m[n].toDouble(); if (e[n] > best) best = e[n].toDouble() }
            meilleurs[bi] = best + decalage
            // Scores kept small: everything moved by the same amount now and then.
            if (best > 1e4) normalise(best.toFloat())
        }

        private fun normalise(x: Float) {
            decalage += x
            for (r in 0 until R) {
                for (n in 0 until nN) { if (sM[r][n] > MOINS) sM[r][n] -= x; if (sE[r][n] > MOINS) sE[r][n] -= x }
                if (sF[r] > MOINS) sF[r] -= x; if (sC[r] > MOINS) sC[r] -= x; if (sW[r] > MOINS) sW[r] -= x
                if (sS[r] > MOINS) sS[r] -= x; if (sB[r] > MOINS) sB[r] -= x
            }
        }

        /** The best path traced back from now: its letters, oldest first. */
        fun chemin(): List<Lettre> {
            val t = tau
            val ri = (t % R).toInt()
            var etat = 'B'; var noeud = 0; var meilleur = sB[ri].toDouble()
            for (n in 1 until nN) {
                if (sM[ri][n] > meilleur) { meilleur = sM[ri][n].toDouble(); etat = 'M'; noeud = n }
                if (sE[ri][n] > meilleur) { meilleur = sE[ri][n].toDouble(); etat = 'E'; noeud = n }
            }
            val lettres = ArrayList<Lettre>()
            var x = t
            var courante: Lettre? = null
            val limite = max(debut, t - L + 2)
            var pas = 0
            while (x > limite && pas++ < 6000) {
                val bi = (x % L).toInt()
                when (etat) {
                    'B' -> etat = when (bB[bi].toInt()) { 0 -> 'C'; 1 -> 'W'; else -> 'S' }
                    'C', 'W' -> {
                        val d = (if (etat == 'C') bC[bi] else bW[bi]).toInt(); if (d <= 0) break
                        val y = x - d
                        val n = bF[(y % L).toInt()].toInt(); if (n <= 0) break
                        courante = Lettre(n, y, y, etat == 'W', ArrayList()).also { lettres += it }
                        courante.segments += Triple(false, y, x)
                        x = y; etat = 'M'; noeud = n
                    }
                    'S' -> { val d = bS[bi].toInt(); if (d <= 0) break; etat = if (bSde[bi].toInt() == 1) 'S' else 'W'; x -= d }
                    'M' -> {
                        val d = bM[bi][noeud].toInt(); if (d <= 0) break
                        val y = x - d
                        courante?.let { it.debut = y; it.segments += Triple(true, y, x) }
                        val p = trie.parent[noeud]
                        if (p == 0) { etat = 'B'; courante = null } else { etat = 'E'; noeud = p }
                        x = y
                    }
                    'E' -> {
                        val d = bE[bi][noeud].toInt(); if (d <= 0) break
                        courante?.segments?.add(Triple(false, x - d, x))
                        x -= d; etat = 'M'
                    }
                }
            }
            return lettres.asReversed()
        }
    }

    /** A letter on the best path: its node, where its first mark starts and its last ends, a word gap after it, its segments. */
    private class Lettre(val n: Int, var debut: Long, val fin: Long, val mot: Boolean, val segments: MutableList<Triple<Boolean, Long, Long>>)

    /** Everything decided now, without waiting for the lag (the trace is gone, the test is over). */
    fun purge() = decide(true)


    /** The leading model's best path: the letters that lie more than the lag behind, after what was given out, go out. */
    private fun decide(sansDelai: Boolean) {
        val t = tau
        val lag = if (sansDelai) 0L else max((12 * u).toLong(), (900 / (CanalCw.TRAME_MS * q)).toLong())
        if (t <= lag || t < 2) return
        for (l in modeles[actif].chemin()) {
            if (l.fin > t - lag || l.debut <= dernierFin) continue
            if (l.segments.none { it.first }) continue
            val c = trie.caractere[l.n] ?: continue
            val conf = confiance(l)
            // A carrier barely above the noise in the channel is a neighbour's sidelobe, not a sender: no letters from it.
            if (SNR_PLANCHER > 0 && snrDb < SNR_PLANCHER) { dernierFin = l.fin; continue }
            ecartPoints = if (dernierFin >= 0 && u > 0) (l.debut - dernierFin) / u else Double.NaN
            sortie(c, conf.toFloat())
            if (l.mot) sortie(" ", 1f)
            if (precedentFin >= 0) apprendEcart((l.debut - precedentFin).toDouble() / (u * modeles[actif].facteur))
            precedentFin = l.fin
            dernierFin = l.fin
            apprends(l, conf)
        }
    }

    private var precedentFin = -1L

    /**
     * The spacing of the sender, learnt from the gaps the path put between its letters: two groups (letter gaps, word
     * gaps) when they stand clearly apart; else all are letter gaps. A hand that spaces its letters four or five dots wide
     * (or a slow-spaced one) must not have them read as word gaps — nor words that run together read as letters.
     */
    private fun apprendEcart(ecartDots: Double) {
        if (!apprentissage || ecartDots < 1.2 || ecartDots > 16) return
        ecartsLettres.addLast(ecartDots); while (ecartsLettres.size > 48) ecartsLettres.removeFirst()
        if (ecartsLettres.size < 6 || ecartsLettres.size % 2 != 0) return
        val l = ecartsLettres.map { ln(it) }.sorted()
        var a = l[l.size / 4]; var b = l[l.size * 3 / 4]
        repeat(8) { val m = (a + b) / 2; val bas = l.filter { it < m }; val haut = l.filter { it >= m }; if (bas.isEmpty() || haut.isEmpty()) return@repeat; a = bas.average(); b = haut.average() }
        val deux = b - a >= ln(1.6)
        val lettre = exp(if (deux) a else l[l.size / 2])
        val fl = (lettre / (1 + 2 * espace)).coerceIn(0.8, 2.2)
        val fm = if (deux) (exp(b) / (3 + 4 * espace)).coerceIn(0.6 * fl.coerceAtLeast(1.0), 2.5 * fl) else fl
        if (kotlin.math.abs(fl / facLettre - 1) > 0.1 || kotlin.math.abs(fm / facMot - 1) > 0.1) { facLettre = fl; facMot = fm; tablesPartout() }
    }

    private fun moyenneLlr(a: Long, b: Long): Double {
        if (b <= a) return 0.0
        var s = 0.0
        for (i in a until b) s += llrs[(i % L).toInt()]
        return s / (b - a)
    }

    private fun confiance(l: Lettre): Double {
        val m = l.segments.filter { it.first }.minOfOrNull { moyenneLlr(it.second, it.third) } ?: 0.0
        val g = l.segments.filter { !it.first }.maxOfOrNull { moyenneLlr(it.second, it.third) } ?: -LLR_MAX
        return ((m - g) / 6.0).coerceIn(0.0, 1.0) * (0.4 + 0.6 * ((snrDb - 1.0) / 9.0).coerceIn(0.0, 1.0))
    }

    /** The path's own marks teach the dot and the dash ratio. */
    private fun apprends(l: Lettre, conf: Double) {
        if (!apprentissage || conf < 0.35) return
        val code = trie.code(l.n)
        val marques = l.segments.filter { it.first }.sortedBy { it.second }
        if (marques.size != code.length) return
        val f = modeles[actif].facteur
        for ((i, s) in marques.withIndex()) {
            val d = (s.third - s.second).toDouble() / f
            if (code[i] == '.') vitesses.addLast(d) else traits.addLast(d)
        }
        for (e in l.segments.filter { !it.first && it.second >= marques.first().second && it.third <= marques.last().third }) espaces.addLast((e.third - e.second).toDouble() / f)
        while (vitesses.size > 40) vitesses.removeFirst()
        while (traits.size > 30) traits.removeFirst()
        while (espaces.size > 40) espaces.removeFirst()
        if (vitesses.size >= 6) {
            val pt = vitesses.sorted()[vitesses.size / 2]
            if (traits.size >= 4) ratio = (traits.sorted()[traits.size / 2] / pt).coerceIn(2.3, 4.5)
            if (espaces.size >= 6) espace = (espaces.sorted()[espaces.size / 2] / pt).coerceIn(0.4, 1.6)
            val nouveau = pt * q
            if (kotlin.math.abs(nouveau / pointTrames - 1) > 0.08) { pointTrames = (0.6 * pointTrames + 0.4 * nouveau).coerceIn(3.0, 80.0); changeVitesse() }
            else if (traits.size >= 4 || espaces.size >= 6) tablesPartout()
        }
    }

    companion object {
        /**
         * The speed of the sender in [historique] (the trace's last seconds of frames), on the evidence: the frames
         * shared between key down and key up by the same model as the decoder's (levels by EM, Rician ratio), the
         * runs of each counted, and the dot that puts most runs near 1 or 3 dots (marks), 1, 3 or 7 dots (gaps) wins
         * — a dot three times too long leaves the dots unexplained, three times too short the dashes. [indice] (the
         * fast decoder's, when it is sure) wins ties. 6 to 50 WPM.
         */
        fun choisisPoint(historique: FloatArray, n: Int = historique.size, indice: Double? = null): Double {
            val de = max(0, n - (8000 / CanalCw.TRAME_MS).toInt())
            val x = DoubleArray(n - de) { historique[de + it].toDouble() }
            if (x.size < 100) return indice ?: (1200.0 / 20 / CanalCw.TRAME_MS)
            val tri = x.sortedArray()
            var bruit = max(tri[(x.size * 0.25).toInt()] / 0.37, 1e-30)
            var signal = max(0.0, (x.average() - bruit) / 0.44)
            var pi = 0.4
            fun llr(p: Double): Double = if (signal <= 0) 0.0 else K * (-signal / bruit + lnI0(2 * sqrt(max(p, 0.0) * signal) / bruit))
            repeat(8) {
                var w1 = 0.0; var w0 = 0.0; var s1 = 0.0; var s0 = 0.0
                for (v in x) { val r = 1.0 / (1.0 + exp(-(llr(v).coerceIn(-30.0, 30.0) + ln(pi / (1 - pi))))); w1 += r; w0 += 1 - r; s1 += r * v; s0 += (1 - r) * v }
                if (w0 > 1e-9) bruit = max(s0 / w0, 1e-30)
                signal = if (w1 > 1e-9) max(0.0, s1 / w1 - bruit) else 0.0
                pi = (w1 / x.size).coerceIn(0.05, 0.7)
            }
            if (signal <= 0) return indice ?: (1200.0 / 20 / CanalCw.TRAME_MS)
            // Key down or up, each frame, then a majority of three (a lone flip in the hiss is not a run).
            val brut = BooleanArray(x.size) { llr(x[it]) > 0 }
            val cle = BooleanArray(x.size) { i -> if (i == 0 || i == x.size - 1) brut[i] else (brut[i - 1].compareTo(false) + brut[i].compareTo(false) + brut[i + 1].compareTo(false)) >= 2 }
            val marques = ArrayList<Double>(); val espaces = ArrayList<Double>()
            var debut = 0
            for (i in 1..x.size) {
                if (i == x.size || cle[i] != cle[debut]) {
                    if (debut > 0 && i < x.size) (if (cle[debut]) marques else espaces) += (i - debut).toDouble()
                    debut = i
                }
            }
            if (marques.size < 4) return indice ?: (1200.0 / 20 / CanalCw.TRAME_MS)
            fun ajuste(l: Double, u: Double, k: DoubleArray): Double {
                var m = 0.0
                for (c in k) { val z = ln(l / (c * u)) / 0.25; m = max(m, exp(-0.5 * z * z)) }
                return m
            }
            var meilleur = indice ?: 15.0; var score = -1.0
            val essais = (0..48).map { 6.0 * Math.pow(50.0 / 6.0, it / 48.0) }.map { 1200.0 / it / CanalCw.TRAME_MS } + listOfNotNull(indice)
            for (u in essais) {
                var sc = 0.0
                // Each run weighs by its length (the time it explains): a hiss's runs of two or three frames cannot outvote a dash.
                for (l in marques) sc += poids(l) * ajuste(l, u, MARQUES)
                for (l in espaces) if (l < 10 * u) sc += 0.5 * poids(l) * ajuste(l, u, ESPACES)
                if (u == indice) sc *= 1.03
                // Fast hands are rare on the air and hiss explains them just as well: above 30 WPM the score is held back (half at 50).
                sc *= vitessePrior(1200.0 / (u * CanalCw.TRAME_MS))
                if (sc > score) { score = sc; meilleur = u }
            }
            return meilleur
        }
        private fun vitessePrior(wpm: Double): Double = if (PRIOR_RAPIDE && wpm > 30.0) 1.0 - 0.5 * ((wpm - 30.0) / 20.0).coerceAtMost(1.0) else 1.0
        @JvmField var PRIOR_RAPIDE = true
        private fun poids(l: Double): Double = when (POIDS_DUREE) { 0 -> 1.0; 1 -> Math.sqrt(l); else -> l }
        @JvmField var POIDS_DUREE = 1
        private val MARQUES = doubleArrayOf(1.0, 3.0)
        private val ESPACES = doubleArrayOf(1.0, 3.0, 7.0)

        /** ln I₀(x): its series below 3.75, its asymptotic expansion above (Abramowitz & Stegun 9.8.1, 9.8.2). */
        fun lnI0(x: Double): Double {
            if (x < 3.75) {
                val t = (x / 3.75) * (x / 3.75)
                return ln(1.0 + t * (3.5156229 + t * (3.0899424 + t * (1.2067492 + t * (0.2659732 + t * (0.0360768 + t * 0.0045813))))))
            }
            val t = 3.75 / x
            return x - 0.5 * ln(x) + ln(0.39894228 + t * (0.01328592 + t * (0.00225319 + t * (-0.00157565 + t * (0.00916281 +
                t * (-0.02057706 + t * (0.02635537 + t * (-0.01647633 + t * 0.00392377))))))))
        }

        /** How many times the history is read to learn the sender before it is decoded for good (0: not at all). */
        @JvmField var PRE_PASSES = 1
        /** How far the learnt dot may be from the chosen one for the learning to be kept. */
        private const val MAX_ECART_PRE = 0.35
        /** The swing (dB) of the followed carrier over eight seconds from which the fast decoder leads. */
        @JvmField var ECART_QSB_DB = 12.0
        /** The carrier-over-noise (dB, in the channel) under which nothing is given out. */
        @JvmField var SNR_PLANCHER = 6.0
        @JvmField var VERIFIE_VITESSE = true
        @JvmField var MEMOIRE_SILENCE = true
        private const val MOINS = -1e30f
        /** Steps of scores kept (longer than the longest segment), and of back-pointers (the path traced back). */
        private const val R = 256
        private const val L = 2048
        /** The three speed hypotheses: the dot times these. */
        private val FACTEURS = doubleArrayOf(0.75, 1.0, 1.33)
        /** How much better (log-likelihood over four seconds) another speed must explain the signal to take the lead. */
        private const val MARGE = 8.0
        /**
         * The observations' degrees of freedom (complex), measured on the channel's noise as grouped here (its variance is
         * 0.8 of its mean squared): about 1.25 — the ratio is weighed by it.
         */
        const val K = 1.25
        /** The levels of the fading mixture ([llrFading]) and their weights. */
        private const val PLANCHER_LOCAL = 20.0
        private val NIVEAUX = doubleArrayOf(2.0, 1.0, 0.5, 0.25, 0.125, 0.0625, 0.03)
        private val POIDS_NIVEAUX = doubleArrayOf(0.10, 0.40, 0.18, 0.12, 0.08, 0.07, 0.05)
        /** How fast the followed carrier moves towards each keyed observation. */
        @JvmField var ALPHA_LOCAL = 0.08
        const val LLR_MAX = 6.0
        const val SIGMA_MARQUE = 0.26
        const val SIGMA_ESPACE = 0.34
        const val SIGMA_MOT = 0.3
        /** How much a character's commonness counts (0: not at all). */
        const val PRIOR = 0.6
    }
}

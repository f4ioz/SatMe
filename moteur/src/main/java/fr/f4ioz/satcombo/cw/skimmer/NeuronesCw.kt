/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.cw.skimmer

import java.io.DataInputStream
import java.io.InputStream
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.tanh

/*
 * The skimmer's neural second stage (« CW neuronale »): a small network
 * that reads again the traces chosen — the one followed, those of the
 * QSOs under way, the weak and doubtful ones — and gives their text with a
 * confidence per character. Written here from end to end: the features
 * ([TraitsCw]), the network's arithmetic ([ModeleCw]), the streaming
 * reader ([DecodeurNeuronal]); its weights trained by TellusMe on made-up
 * CW only (docs/CW-NEURONES.*, tellus/entrainement-cw/).
 */

/**
 * The network's input: a narrow spectrogram of the trace's channel (the
 * 3 kHz complex samples of [CanaliseurCw]) — every [PAS] samples (5.33
 * ms) a Hann window of [N] samples (21.3 ms), its [BINS] bins around the
 * centre (−140 to +140 Hz, 46.9 Hz apart), in dB over the channel's noise
 * floor (a running 30th percentile of the three middle bins), over 10,
 * clipped to −3..8 and rounded to 1/16 (what the training's files keep).
 * Whatever the trace's speed: the network finds the speed itself.
 */
class TraitsCw(
    /**
     * How the bins are scaled: [NORME_DB] (the original: dB over a followed 30th percentile of the middle bins, what
     * the first weights were trained on) or [NORME_Q90LOG] (the noise-quantile norm: ln(1 + amplitude / noise), the
     * noise being the 90th percentile of the amplitudes of the bins away from the carrier, over the last 1.3 s,
     * divided by the Rayleigh factor — so the network sees the noise at the same scale whatever the chain's gain or
     * the receiver's AGC; the idea is found in other decoders, the code here is our own).
     */
    val norme: Int = NORME_DB,
) {
    private val re = FloatArray(N)
    private val im = FloatArray(N)
    private var pos = 0
    private var vus = 0L
    private var depuis = 0
    private var plancher = Double.NaN
    private var nTrames = 0L
    private val p = DoubleArray(BINS)
    /** One frame's features, reused (read it in the callback). */
    val trame = FloatArray(BINS)

    /** [n] complex samples ([x] I, Q interleaved from [de]); each frame's features to [sortie]. */
    fun echantillons(x: FloatArray, de: Int, n: Int, sortie: (FloatArray) -> Unit) {
        for (i in 0 until n) {
            re[pos] = x[de + 2 * i]; im[pos] = x[de + 2 * i + 1]
            pos = (pos + 1) % N; vus++
            if (++depuis >= PAS && vus >= N) { depuis = 0; calcule(); sortie(trame) }
        }
    }

    // Noise-quantile norm: the amplitudes of the bins either side of the carrier (the Hann window's first nulls are
    // two bins away: the carrier does not leak there), kept for the last [Q_TRAMES] frames, one history a side.
    private val histoG = FloatArray(Q_TRAMES * 2)
    private val histoD = FloatArray(Q_TRAMES * 2)
    private val tri = FloatArray(Q_TRAMES * 2)
    private var hPos = 0
    private var hN = 0
    private var sigma = Double.NaN

    private fun quantile(h: FloatArray, n: Int): Double {
        System.arraycopy(h, 0, tri, 0, n)
        java.util.Arrays.sort(tri, 0, n)
        return tri[((n - 1) * Q90).toInt()].toDouble()
    }

    private fun calcule() {
        for (b in 0 until BINS) {
            val cr = COS[b]; val ci = SIN[b]
            var sr = 0.0; var si = 0.0
            for (j in 0 until N) {
                val k = (pos + j) % N
                // x · e^{−iωj}, Hann applied (the tables carry it).
                sr += re[k] * cr[j] + im[k] * ci[j]; si += im[k] * cr[j] - re[k] * ci[j]
            }
            p[b] = if (norme == NORME_Q90LOG) Math.sqrt(sr * sr + si * si) else 10 * log10(sr * sr + si * si + 1e-30)
        }
        if (norme == NORME_Q90LOG) { calculeQ90(); return }
        val m = (p[BINS / 2 - 1] + p[BINS / 2] + p[BINS / 2 + 1]) / 3
        if (plancher.isNaN()) plancher = m
        // The 30th percentile followed: fast for the first second, then about 3 dB/s up and 6 dB/s down.
        val eta = if (nTrames < 200) 0.5 else 0.05
        plancher += if (m < plancher) -eta * (1 - Q) else eta * Q
        nTrames++
        for (b in 0 until BINS) trame[b] = Math.round(((p[b] - plancher) / 10.0).coerceIn(-3.0, 8.0) * 16).toFloat() / 16f
    }

    /** [p] holds the amplitudes: ln(1 + amplitude / σ), σ the noise's scale from the quietest side's 90th percentile. */
    private fun calculeQ90() {
        val i = hPos * 2
        histoG[i] = p[0].toFloat(); histoG[i + 1] = p[1].toFloat()
        histoD[i] = p[BINS - 2].toFloat(); histoD[i + 1] = p[BINS - 1].toFloat()
        hPos = (hPos + 1) % Q_TRAMES
        if (hN < Q_TRAMES) hN++
        if (sigma.isNaN()) sigma = (p[0] + p[1] + p[BINS - 2] + p[BINS - 1]) / 4 / 1.2533 // Rayleigh's mean over σ
        // The quantile is refreshed every [Q_RAFRAICHIT] frames (a sort of a few hundred values), early on after 8.
        if (nTrames % Q_RAFRAICHIT == 0L && hN >= 8 || hN == 8 && nTrames < Q_RAFRAICHIT) {
            sigma = minOf(quantile(histoG, hN * 2), quantile(histoD, hN * 2)) / RAYLEIGH_Q90
        }
        nTrames++
        val s = maxOf(sigma, 1e-12)
        for (b in 0 until BINS) trame[b] = Math.round(ln(1.0 + p[b] / s).coerceIn(0.0, 7.9) * 16).toFloat() / 16f
    }

    companion object {
        const val NORME_DB = 0
        const val NORME_Q90LOG = 1
        /** Frames of history for the noise quantile (1.28 s), and how often it is refreshed. */
        const val Q_TRAMES = 240
        const val Q_RAFRAICHIT = 16
        const val Q90 = 0.9
        /** The 90th percentile of a Rayleigh law over its scale σ: sqrt(−2 ln 0.1). */
        val RAYLEIGH_Q90 = Math.sqrt(-2 * ln(1 - Q90))
        const val N = 64
        const val PAS = 16
        const val BINS = 7
        const val Q = 0.3
        /** Frames a second (3000 / 16). */
        const val PAR_SECONDE = CanaliseurCw.DEBIT_CANAL / PAS.toDouble()
        private val COS = Array(BINS) { b -> FloatArray(N) { j -> (hann(j) * cos(2 * PI * (b - BINS / 2) * j / N)).toFloat() } }
        private val SIN = Array(BINS) { b -> FloatArray(N) { j -> (hann(j) * sin(2 * PI * (b - BINS / 2) * j / N)).toFloat() } }
        private fun hann(j: Int) = 0.5 - 0.5 * cos(2 * PI * (j + 0.5) / N)
    }
}

/**
 * What reads a window of features and gives the probabilities of the [ModeleCw.ALPHABET]'s classes, step after step:
 * the processor ([ModeleCw]) or a graphics card (SatMe-PC's CUDA reader). Several windows of the same length can be
 * read in one go ([probabilitesLot]): that is what a graphics card is good at.
 */
interface LecteurCw {
    /** What does the arithmetic, in words for the page (« processeur (Java) », « NVIDIA GeForce RTX 3060 (CUDA) »). */
    val nom: String
    /** True when it is a graphics card. */
    val gpu: Boolean get() = false
    /** The features' norm the weights were trained on ([TraitsCw.NORME_DB], [TraitsCw.NORME_Q90LOG]). */
    val norme: Int get() = TraitsCw.NORME_DB
    fun probabilites(x: FloatArray, t: Int): FloatArray
    /** Windows of [t] frames each, in one go (the processor reads them one after the other). */
    fun probabilitesLot(xs: List<FloatArray>, t: Int): List<FloatArray> = xs.map { probabilites(it, t) }
}

/** A layer of the network as data (the weights as floats; the GRU's per direction). */
sealed class DescCouche {
    class Conv(val cin: Int, val cout: Int, val k: Int, val pas: Int, val bord: Int, val relu: Boolean, val w: FloatArray, val b: FloatArray) : DescCouche()
    class Gru(val cin: Int, val h: Int, val wih: Array<FloatArray>, val whh: Array<FloatArray>, val bih: Array<FloatArray>, val bhh: Array<FloatArray>) : DescCouche()
    class Lineaire(val cin: Int, val cout: Int, val w: FloatArray, val b: FloatArray) : DescCouche()
}

/**
 * The network: convolutions (the spectrogram's frames four to one output
 * step, 21.3 ms), a bidirectional GRU, a linear layer, a softmax over the
 * [ALPHABET] (CTC: its first class is the blank). Its weights come from a
 * small file in float16 (`CWN1`: the layers one after the other, each with
 * its sizes), turned into floats once; the arithmetic is plain Kotlin.
 */
class ModeleCw private constructor(private val couches: List<Couche>, val parametres: Int, override val norme: Int = TraitsCw.NORME_DB) : LecteurCw {

    override val nom: String get() = "processeur (Java)"

    private interface Couche { fun applique(x: FloatArray, t: Int): FloatArray; fun tSortie(t: Int): Int; val cSortie: Int }

    private class Conv(val cin: Int, override val cSortie: Int, val k: Int, val pas: Int, val bord: Int, val relu: Boolean, val w: FloatArray, val b: FloatArray) : Couche {
        // Reordered [o][k][i]: the inner loop over the input's channels, contiguous.
        private val wk = FloatArray(cSortie * k * cin).also { r -> for (o in 0 until cSortie) for (kk in 0 until k) for (i in 0 until cin) r[(o * k + kk) * cin + i] = w[(o * cin + i) * k + kk] }
        override fun tSortie(t: Int) = (t + 2 * bord - k) / pas + 1
        override fun applique(x: FloatArray, t: Int): FloatArray {
            val to = tSortie(t)
            val y = FloatArray(to * cSortie)
            for (s in 0 until to) {
                val t0 = s * pas - bord
                for (o in 0 until cSortie) {
                    var acc = b[o]
                    for (kk in 0 until k) {
                        val tt = t0 + kk
                        if (tt < 0 || tt >= t) continue
                        acc += point(wk, (o * k + kk) * cin, x, tt * cin, cin)
                    }
                    y[s * cSortie + o] = if (relu && acc < 0f) 0f else acc
                }
            }
            return y
        }
    }

    private class Gru(val cin: Int, val h: Int, val wih: Array<FloatArray>, val whh: Array<FloatArray>, val bih: Array<FloatArray>, val bhh: Array<FloatArray>) : Couche {
        override val cSortie = 2 * h
        override fun tSortie(t: Int) = t
        override fun applique(x: FloatArray, t: Int): FloatArray {
            val y = FloatArray(t * 2 * h)
            val g = FloatArray(3 * h)
            for (d in 0..1) {
                // The input's part of the gates for every step at once.
                val gi = FloatArray(t * 3 * h)
                for (s in 0 until t) for (j in 0 until 3 * h) gi[s * 3 * h + j] = bih[d][j] + point(wih[d], j * cin, x, s * cin, cin)
                val hh = FloatArray(h)
                for (n in 0 until t) {
                    val s = if (d == 0) n else t - 1 - n
                    for (j in 0 until 3 * h) g[j] = bhh[d][j] + point(whh[d], j * h, hh, 0, h)
                    val o = s * 3 * h
                    for (j in 0 until h) {
                        val r = sigmoide(gi[o + j] + g[j])
                        val z = sigmoide(gi[o + h + j] + g[h + j])
                        val nn = tanh((gi[o + 2 * h + j] + r * g[2 * h + j]).toDouble()).toFloat()
                        hh[j] = (1 - z) * nn + z * hh[j]
                    }
                    System.arraycopy(hh, 0, y, s * 2 * h + d * h, h)
                }
            }
            return y
        }
    }

    private class Lineaire(val cin: Int, override val cSortie: Int, val w: FloatArray, val b: FloatArray) : Couche {
        override fun tSortie(t: Int) = t
        override fun applique(x: FloatArray, t: Int): FloatArray {
            val y = FloatArray(t * cSortie)
            for (s in 0 until t) for (o in 0 until cSortie) y[s * cSortie + o] = b[o] + point(w, o * cin, x, s * cin, cin)
            return y
        }
    }

    /** The layers as plain data (weights as floats), for another backend that runs the same network (a graphics card). */
    fun description(): List<DescCouche> = couches.map { c ->
        when (c) {
            is Conv -> DescCouche.Conv(c.cin, c.cSortie, c.k, c.pas, c.bord, c.relu, c.w, c.b)
            is Gru -> DescCouche.Gru(c.cin, c.h, c.wih, c.whh, c.bih, c.bhh)
            is Lineaire -> DescCouche.Lineaire(c.cin, c.cSortie, c.w, c.b)
            else -> error("couche inconnue")
        }
    }

    /** Output steps for [t] input frames. */
    fun pas(t: Int): Int { var n = t; for (c in couches) n = c.tSortie(n); return n }

    /**
     * [t] frames of [TraitsCw.BINS] features ([x], frame after frame): for each output step the probabilities of
     * the [ALPHABET]'s classes (step after step).
     */
    override fun probabilites(x: FloatArray, t: Int): FloatArray {
        var y = x; var n = t
        for (c in couches) { y = c.applique(y, n); n = c.tSortie(n) }
        val k = ALPHABET.size
        for (s in 0 until n) {
            var m = Float.NEGATIVE_INFINITY
            for (j in 0 until k) m = maxOf(m, y[s * k + j])
            var z = 0f
            for (j in 0 until k) { val e = exp((y[s * k + j] - m).toDouble()).toFloat(); y[s * k + j] = e; z += e }
            for (j in 0 until k) y[s * k + j] /= z
        }
        return y
    }

    companion object {
        /** CTC's classes: the blank, the word gap, the characters, the prosigns (what [CodeMorse] calls them). */
        val ALPHABET: List<String> = listOf("", " ") + "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789/?=.,+(-".map { it.toString() } + listOf("<SK>", "<AS>", "<KA>")
        /** Output step: four frames, 21.3 ms. */
        const val SOUS_ECHANTILLONNAGE = 4
        const val RESSOURCE = "/fr/f4ioz/satcombo/cw/skimmer/neurones-cw.bin"

        @Volatile private var charge: ModeleCw? = null

        /** The model is shipped (without reading it). */
        val disponible: Boolean get() = ModeleCw::class.java.getResource(RESSOURCE) != null

        /** The model shipped with TellusMe (read once), or null when it is missing. */
        fun embarque(): ModeleCw? = charge ?: synchronized(this) {
            charge ?: ModeleCw::class.java.getResourceAsStream(RESSOURCE)?.use { lis(it) }?.also { charge = it }
        }

        fun lis(e: InputStream): ModeleCw {
            val d = DataInputStream(e.buffered())
            val magie = ByteArray(4).also { d.readFully(it) }
            val m = String(magie, Charsets.US_ASCII)
            require(m == "CWN1" || m == "CWN2") { "pas un modèle CW (CWN1 ou CWN2)" }
            val nClasses = d.readInt()
            // CWN2: the same file with the features' norm after the classes' count (CWN1: the original dB norm).
            val norme = if (m == "CWN2") d.readInt() else TraitsCw.NORME_DB
            require(norme == TraitsCw.NORME_DB || norme == TraitsCw.NORME_Q90LOG) { "norme $norme inconnue" }
            require(nClasses == ALPHABET.size) { "alphabet de $nClasses classes, ${ALPHABET.size} attendues" }
            var params = 0
            fun t(n: Int): FloatArray { params += n; return FloatArray(n) { demi(d.readShort()) } }
            val couches = ArrayList<Couche>()
            repeat(d.readInt()) {
                when (val type = d.readByte().toInt()) {
                    1 -> { val cin = d.readInt(); val co = d.readInt(); val k = d.readInt(); val s = d.readInt(); val b = d.readInt(); val r = d.readByte().toInt() == 1
                        couches += Conv(cin, co, k, s, b, r, t(co * cin * k), t(co)) }
                    2 -> { val cin = d.readInt(); val h = d.readInt()
                        val wih = arrayOfNulls<FloatArray>(2); val whh = arrayOfNulls<FloatArray>(2); val bih = arrayOfNulls<FloatArray>(2); val bhh = arrayOfNulls<FloatArray>(2)
                        for (dir in 0..1) { wih[dir] = t(3 * h * cin); whh[dir] = t(3 * h * h); bih[dir] = t(3 * h); bhh[dir] = t(3 * h) }
                        couches += Gru(cin, h, wih.requireNoNulls(), whh.requireNoNulls(), bih.requireNoNulls(), bhh.requireNoNulls()) }
                    3 -> { val cin = d.readInt(); val co = d.readInt(); couches += Lineaire(cin, co, t(co * cin), t(co)) }
                    else -> error("couche inconnue $type")
                }
            }
            require(couches.last().cSortie == ALPHABET.size) { "sortie ${couches.last().cSortie}" }
            return ModeleCw(couches, params, norme)
        }

        /** IEEE 754 half precision to float. */
        fun demi(h: Short): Float {
            val b = h.toInt() and 0xFFFF
            val s = b ushr 15; val e = (b ushr 10) and 0x1F; val m = b and 0x3FF
            val v = when (e) {
                0 -> m / 1024f * Math.pow(2.0, -14.0).toFloat()
                31 -> if (m == 0) Float.POSITIVE_INFINITY else Float.NaN
                else -> (1 + m / 1024f) * Math.pow(2.0, (e - 15).toDouble()).toFloat()
            }
            return if (s == 1) -v else v
        }

        private fun sigmoide(x: Float): Float = (1.0 / (1.0 + exp(-x.toDouble()))).toFloat()

        /** a[ia ..< ia+n] · b[ib ..< ib+n], four sums side by side. */
        private fun point(a: FloatArray, ia: Int, b: FloatArray, ib: Int, n: Int): Float {
            var s0 = 0f; var s1 = 0f; var s2 = 0f; var s3 = 0f
            var j = 0
            while (j + 3 < n) {
                s0 += a[ia + j] * b[ib + j]; s1 += a[ia + j + 1] * b[ib + j + 1]
                s2 += a[ia + j + 2] * b[ib + j + 2]; s3 += a[ia + j + 3] * b[ib + j + 3]
                j += 4
            }
            while (j < n) { s0 += a[ia + j] * b[ib + j]; j++ }
            return s0 + s1 + s2 + s3
        }
    }
}

/**
 * A trace read by the network, as it comes: its channel's samples make
 * features ([TraitsCw]) kept for [GARDE] frames; every [PAS_FENETRE]
 * output steps (2 s) a window of the last [FENETRE] frames (5.5 s) is read
 * whole (the GRU sees both ways), and only its characters between what is
 * already given and [MARGE] steps before its end (0.85 s: the right
 * context a character needs) are given — so the text comes about 1 to 3 s
 * behind the signal.
 *
 * Two readings of each window ([chemins]): the **greedy** one (the most
 * likely class each step, repeats merged, blanks dropped: the raw text, to
 * [brut]) and, when [faisceau] is set, the **beam search** with the
 * language model and the context ([FaisceauCtc], [contexte]): the text
 * given to [sortie]. A character the beam chose where the raw text has
 * another is given pale (its confidence held below [PALE]). A character's
 * confidence is its class's mean probability over its steps.
 *
 * The window's reading ([lis], then [chemins]) is the heavy part:
 * [fenetre] hands it out so that another thread can do it ([SkimmerCw]);
 * [applique] then gives the characters. [lisSiPret] does both here (the
 * tests, the measures).
 */
class DecodeurNeuronal(private val modele: LecteurCw, sortie: (String, Float) -> Unit, brut: ((String, Float) -> Unit)? = null) {
    private val traits = TraitsCw(modele.norme)
    private val anneau = FloatArray(GARDE * TraitsCw.BINS)
    /** Frames made so far. */
    var trames = 0L; private set
    /** Output steps already given (the absolute step every character before it was given from). */
    var fait = 0L; private set
    /** The end (output step) of the last window read: the next one comes [PAS_FENETRE] steps after it. */
    private var lu = MARGE
    /**
     * Where the text was cut on a word gap (output step; -1: nowhere yet). What comes before is given and its audio let
     * go: the next window starts there, so the rest is read again with more context and no window's edge falls in a
     * letter ([applique]). Without a word gap in reach the windows slide as they always did.
     */
    private var coupe = -1L
    /** Cut on a word gap, not on the window's edge (false: the sliding windows of before, for the bench's « before »). */
    @Volatile var coupeSurEspace = true
    private val principale = Flux(sortie)
    private val brute = brut?.let { Flux(it) }
    /** The beam search (null: the greedy reading only, as before). */
    @Volatile var faisceau: FaisceauCtc? = null
    /** The bias of the moment (asked once per window, on the thread that reads it). */
    @Volatile var contexte: () -> ContexteCw? = { null }
    /** Nanoseconds spent reading windows (the load), the network's and the beam's. */
    var nanos = 0L; private set
    var nanosFaisceau = 0L; private set
    /** The last window's reading (ns): the network, then the beam. */
    @Volatile var nanosDerniere = 0L; private set
    @Volatile var nanosDerniereFaisceau = 0L; private set

    /** A window to read: its frames, the step its first output is. */
    class Fenetre(val x: FloatArray, val t: Int, val pasDebut: Long, val pasFin: Long, val finale: Boolean)

    /** A window's two readings: the text given ([retenu]: the beam's, or the greedy one) and the raw one. */
    class Chemins(val retenu: List<FaisceauCtc.Car>, val glouton: List<FaisceauCtc.Car>)

    fun echantillons(x: FloatArray, de: Int, n: Int) {
        traits.echantillons(x, de, n) { f ->
            System.arraycopy(f, 0, anneau, ((trames % GARDE) * TraitsCw.BINS).toInt(), TraitsCw.BINS); trames++
        }
    }

    /** The frames' time of step [pas] (ms from the decoder's start). */
    fun ms(pas: Long): Double = pas * ModeleCw.SOUS_ECHANTILLONNAGE * 1000.0 / TraitsCw.PAR_SECONDE

    /** Given up to (ms of the channel since the start). */
    val faitMs: Double get() = ms(fait)
    /** The channel read so far (ms). */
    val luMs: Double get() = trames * 1000.0 / TraitsCw.PAR_SECONDE

    /** A window is due: [PAS_FENETRE] new steps beyond the margin ([finale]: everything, the trace goes). */
    fun fenetre(finale: Boolean = false): Fenetre? {
        val fin = trames - trames % ModeleCw.SOUS_ECHANTILLONNAGE
        val pasFin = fin / ModeleCw.SOUS_ECHANTILLONNAGE
        if (!finale && pasFin - lu < PAS_FENETRE) return null
        if (finale && pasFin <= fait) return null
        // The window slides (its last [FENETRE] frames) unless text is still held back: then it starts where the text given
        // ended (the cut, a few steps before it) and grows, up to the frames kept, while the next word gap is awaited.
        val ancre = maxOf(0L, fait - AVANT_COUPE) * ModeleCw.SOUS_ECHANTILLONNAGE
        val debut = if (coupeSurEspace) maxOf(0L, fin - GARDE + ModeleCw.SOUS_ECHANTILLONNAGE, minOf(fin - FENETRE, ancre))
            else maxOf(0L, fin - FENETRE, fin - GARDE + ModeleCw.SOUS_ECHANTILLONNAGE)
        val t = (fin - debut).toInt()
        if (t < 64) return null
        val x = FloatArray(t * TraitsCw.BINS)
        for (i in 0 until t) System.arraycopy(anneau, (((debut + i) % GARDE) * TraitsCw.BINS).toInt(), x, i * TraitsCw.BINS, TraitsCw.BINS)
        return Fenetre(x, t, debut / ModeleCw.SOUS_ECHANTILLONNAGE, pasFin, finale)
    }

    /** The heavy part (any thread): the window's probabilities. */
    fun lis(f: Fenetre): FloatArray {
        val t0 = System.nanoTime()
        val p = modele.probabilites(f.x, f.t)
        nanosDerniere = System.nanoTime() - t0
        nanos += nanosDerniere
        return p
    }

    /** A window read elsewhere (in a batch, [LecteurCw.probabilitesLot]): [ns] is its share of the time. */
    fun noteLecture(ns: Long) { nanosDerniere = ns; nanos += ns }

    /** The window's texts (any thread, after [lis]): the greedy one, and the beam's when [faisceau] is set. */
    fun chemins(p: FloatArray, ctx: ContexteCw? = runCatching { contexte() }.getOrNull()): Chemins {
        val k = ModeleCw.ALPHABET.size
        val g = glouton(p, k)
        val fx = faisceau ?: return Chemins(g, g)
        val t0 = System.nanoTime()
        val b = fx.decode(p, k, ctx)
        // A character the raw reading does not have there (± 3 steps): the language or the context chose it, pale.
        val r = b.map { c -> if (g.none { it.classe == c.classe && kotlin.math.abs(it.debut - c.debut) <= 3 }) FaisceauCtc.Car(c.classe, c.debut, minOf(c.conf, PALE)) else c }
        nanosDerniereFaisceau = System.nanoTime() - t0
        nanosFaisceau += nanosDerniereFaisceau
        return Chemins(r, g)
    }

    /**
     * The characters of window [f] (probabilities [p], read as [ch]) up to its margin, after the last one given: given
     * out. A character is placed by its first step; one the window before did not give (it ran past that window's end,
     * or a word gap whose next letter was not there yet) is given now, the same one again a step or two off is not.
     */
    fun applique(f: Fenetre, p: FloatArray, ch: Chemins = chemins(p)) {
        val n = p.size / ModeleCw.ALPHABET.size
        lu = maxOf(lu, f.pasFin)
        val ancienne = coupe
        var limite = if (f.finale) f.pasDebut + n else f.pasFin - MARGE
        if (!f.finale && coupeSurEspace) {
            // Given up to the last word gap that is at least [MARGE_ESPACE] steps (1.25 s) before the window's end: the
            // letters after it are still waiting for their right context. No such gap: held back, unless the window
            // is full (a long word) or the signal has been silent for [CALME] steps — then as before.
            val e = ch.retenu.lastOrNull { it.classe == ESPACE && f.pasDebut + it.debut <= f.pasFin - MARGE_ESPACE && f.pasDebut + it.debut > maxOf(ancienne, fait - 1) }
            val dernier = ch.retenu.lastOrNull { it.classe != ESPACE }
            val calme = dernier == null || f.pasFin - (f.pasDebut + dernier.debut) > CALME
            val plein = f.t >= GARDE - 4 * ModeleCw.SOUS_ECHANTILLONNAGE
            when {
                e != null -> { limite = f.pasDebut + e.debut + 1; coupe = f.pasDebut + e.debut }
                calme || plein -> coupe = -1
                else -> limite = fait
            }
        }
        principale.donne(ch.retenu, f.pasDebut, limite, ancienne)
        brute?.donne(ch.glouton, f.pasDebut, limite, ancienne)
        fait = maxOf(fait, limite)
    }

    /** The greedy reading: the likeliest class each step, repeats merged, blanks dropped. */
    private fun glouton(p: FloatArray, k: Int): List<FaisceauCtc.Car> {
        val n = p.size / k
        val r = ArrayList<FaisceauCtc.Car>()
        var prec = 0
        var courant = -1; var debut = 0; var somme = 0.0; var nb = 0
        fun ferme() { if (courant > 0) r += FaisceauCtc.Car(courant, debut, (somme / nb).toFloat()); courant = -1 }
        for (s in 0 until n) {
            var j = 0; var m = p[s * k]
            for (c in 1 until k) if (p[s * k + c] > m) { m = p[s * k + c]; j = c }
            if (j != prec) {
                ferme()
                if (j != 0) { courant = j; debut = s; somme = 0.0; nb = 0 }
            }
            if (j != 0 && j == courant) { somme += m; nb++ }
            prec = j
        }
        ferme()
        return r
    }

    /** One text's way out: what was given already (the windows overlap). */
    private class Flux(private val sortie: (String, Float) -> Unit) {
        private var dernier: String? = null
        private var dernierPas = -100L
        private var espace = true

        /** [apres]: what the cut already gave (its steps, and the lead-in before the cut, are not given twice). */
        fun donne(l: List<FaisceauCtc.Car>, pasDebut: Long, limite: Long, apres: Long = -1) {
            for (c in l) { val pas = pasDebut + c.debut; if (pas < limite && pas > apres) donne(c.classe, pas, c.conf) }
        }

        private fun donne(classe: Int, pas: Long, conf: Float) {
            val c = ModeleCw.ALPHABET[classe]
            if (c == " ") {
                // A word gap after the last character given, none given since.
                if (espace || pas <= dernierPas) return
                espace = true; sortie(c, 1f); return
            }
            // Given already by the window before (the same character's step moves a little from one window to the next).
            if (pas <= dernierPas + TOLERANCE || c == dernier && pas - dernierPas <= 6) return
            espace = false
            dernier = c; dernierPas = pas
            sortie(c, confiance(conf))
        }
    }

    /** Reads every window due now, here (the tests and the measures; [finale]: to the end). */
    fun lisSiPret(finale: Boolean = false) {
        while (true) { val f = fenetre(finale) ?: return; applique(f, lis(f)); if (finale) return }
    }

    companion object {
        /** Frames read at once: 1024 (5.46 s), 256 output steps. */
        const val FENETRE = 1024L
        /** A window every 96 steps (2.05 s). */
        const val PAS_FENETRE = 96L
        /** The right context kept (steps): 40 (0.85 s). */
        const val MARGE = 40L
        /** Frames kept: 12 s. */
        const val GARDE = 2250
        /** The class of the word gap. */
        const val ESPACE = 1
        /** A word gap commits the text before it once it is so many steps from the window's end: 59, 1.25 s. */
        const val MARGE_ESPACE = 59L
        /** Without a word gap, the text is given anyway after so many silent steps (130, 2.8 s). */
        const val CALME = 130L
        /** The next window starts so many steps before the cut (the letter after a gap that the CTC puts late). */
        const val AVANT_COUPE = 6L
        /** Steps a character's place may move between two windows. */
        const val TOLERANCE = 2L
        /** The highest probability of a character the beam put where the raw reading has another (shown pale). */
        const val PALE = 0.6f

        /** The network's mean probability over a character → the page's confidence (a pale letter below 0.7). */
        fun confiance(p: Float): Float = (p * p).coerceIn(0f, 1f)
    }
}

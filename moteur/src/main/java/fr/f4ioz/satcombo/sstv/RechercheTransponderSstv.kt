/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.sstv

import fr.f4ioz.satcombo.domain.Qo100
import fr.f4ioz.satcombo.sdr.Fft
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * « Tout le transpondeur »: SSTV searched over the whole narrow transponder
 * of QO-100 at once, in the receiver's full IQ (1 058 400 S/s, ±529 kHz
 * around its PLL, which follows the dial within 30 kHz: the 500 kHz of the
 * transponder are always in it).
 *
 * The raw IQ is brought down by two around [CENTRE_HZ] ([DecimateurIq],
 * [DECIMATION]: 529 200 S/s, ±264 kHz), then the same spectrogram as
 * [RechercheLargeSstv] — 129 Hz bins, a frame every 1.9 ms, over [fenetreS] s
 * — is made with 4 096 points, kept only over [basHz]..[hautHz] (stream Hz
 * from the centre), one byte a bin: its level against the frame's own floor
 * in 0.4 dB steps (−20 to +82 dB), 14 MB for 8 s where floats would take 60.
 *
 * The search reads it in slices of 256 bins (33 kHz, overlapping), each
 * with its own floor, through the very test the narrow search uses
 * ([SignatureSstv]); the best signal over all slices wins.
 *
 * Receive only: nothing here moves nor transmits; the caller decides.
 */
class RechercheTransponderSstv(
    val cadence: Double,
    private val gain: (Double) -> Double = { 1.0 },
    /** The sync searched from [basHz] to [hautHz] (Hz from the stream's centre, in the sky's sense; the picture kept off [cherche]'s exclusions). */
    val basHz: Double = BAS_HZ,
    val hautHz: Double = HAUT_HZ,
    val fenetreS: Double = RechercheLargeSstv.FENETRE_S,
) {
    /** Points of the FFT: bins as wide as the narrow search's (129.2 Hz). */
    val n: Int = Integer.highestOneBit(Math.round(cadence / LARGEUR_BIN_HZ).toInt() * 3 / 2).coerceAtLeast(256)
    private val pas = n / 4
    val pasHz = cadence / n
    val pasMs = pas * 1000.0 / cadence
    val trameMs = n * 1000.0 / cadence
    private val marge = RechercheLargeSstv.HAUT_IMAGE + 4
    /** The first bin kept (FFT bins, 0 Hz at n/2) and how many. */
    private val k0 = (Math.floor(basHz / pasHz).toInt() + n / 2 - marge).coerceAtLeast(0)
    private val largeur = (Math.ceil(hautHz / pasHz).toInt() + n / 2 + marge).coerceAtMost(n - 1) - k0 + 1
    private val cap = (fenetreS * cadence / pas).toInt()
    private val spectre = Array(cap) { ByteArray(largeur) }
    private val fen = DoubleArray(n) { 0.5 - 0.5 * cos(2 * PI * it / n) }
    private val normeFen = fen.sumOf { it * it } * n
    private val correction = FloatArray(largeur) { k ->
        val g = gain((k + k0 - n / 2) * pasHz).coerceAtLeast(1e-3)
        (1.0 / (g * g)).toFloat()
    }
    private val bi = FloatArray(n)
    private val bq = FloatArray(n)
    private val re = DoubleArray(n)
    private val im = DoubleArray(n)
    private val p = FloatArray(largeur)
    private val echant = FloatArray(ECHANTILLONS)
    private var ecrit = 0
    private var remplis = 0
    private var depuis = 0
    private var reference = 0.0
    private val signature = SignatureSstv(pasMs, trameMs)
    // A slice of the spectrogram back in floats, for the search (one, reused).
    private val tranche = Array(cap) { FloatArray(TRANCHE) }

    /** Frames computed since [vide]. */
    var trames = 0L; private set

    /** The window's seconds of spectrum on hand. */
    val secondes: Double get() = minOf(trames, cap.toLong()) * pasMs / 1000.0

    /** Forgets everything (the receiver moved, the search stopped). */
    fun vide() { trames = 0; remplis = 0; depuis = 0; ecrit = 0; reference = 0.0 }

    /** Samples brought down by [DECIMATION] around [CENTRE_HZ], as [DecimateurIq] gives them. */
    fun ajoute(i: FloatArray, q: FloatArray, m: Int) {
        for (k in 0 until m) {
            bi[ecrit] = i[k]; bq[ecrit] = q[k]
            if (++ecrit == n) ecrit = 0
            if (remplis < n) remplis++
            if (remplis == n && ++depuis >= pas) { depuis = 0; trame() }
        }
    }

    private fun trame() {
        for (k in 0 until n) { val s = (ecrit + k) and (n - 1); re[k] = bi[s] * fen[k]; im[k] = bq[s] * fen[k] }
        Fft.transform(re, im)
        val demi = n / 2
        for (k in 0 until largeur) {
            val kk = k + k0
            val src = if (kk < demi) kk + demi else kk - demi
            p[k] = ((re[src] * re[src] + im[src] * im[src]) / normeFen * correction[k]).toFloat()
        }
        // The frame's floor: the 30th percentile of bins taken across the band, smoothed over 0.1 s.
        val saut = largeur / ECHANTILLONS
        for (j in 0 until ECHANTILLONS) echant[j] = p[j * saut]
        echant.sort()
        val ici = echant[(ECHANTILLONS * 0.3).toInt()].toDouble().coerceAtLeast(1e-30)
        reference = if (reference <= 0.0) ici else reference + LISSAGE * (ici - reference)
        val ligne = spectre[(trames % cap).toInt()]
        val inv = (1.0 / reference).toFloat()
        for (k in 0 until largeur) ligne[k] = code(p[k] * inv).toByte()
        trames++
    }

    /**
     * The SSTV signal whose sync sits between [basHz] and [hautHz], none of
     * it in [interdites] (Hz from the centre: beacons, CW); null when none
     * shows SSTV's signature, or with less than [RechercheLargeSstv.SECONDES_MIN] s on hand.
     * Its [RechercheLargeSstv.Trouvaille.decalageHz]: the picture's dial (USB, 1200 Hz below the sync) from the centre.
     */
    fun cherche(interdites: List<ClosedFloatingPointRange<Double>> = emptyList()): RechercheLargeSstv.Trouvaille? =
        tous(interdites, 1).firstOrNull()

    /**
     * Every SSTV signal at once (several pictures sent together on the transponder), the best first, at most [max]:
     * the best place as [cherche] chooses it, then the places more than [SEPARATION_HZ] from those already taken
     * (a picture's own bars pulse within 1.2 kHz above its sync). The first is [cherche]'s.
     */
    fun tous(interdites: List<ClosedFloatingPointRange<Double>> = emptyList(), max: Int = MAX_SIGNAUX): List<RechercheLargeSstv.Trouvaille> {
        val f = minOf(trames, cap.toLong()).toInt()
        if (f * pasMs < RechercheLargeSstv.SECONDES_MIN * 1000) return emptyList()
        val premier = trames - f
        val rang = IntArray(f) { ((premier + it) % cap).toInt() }
        val bMin = (Math.round(basHz / pasHz).toInt() + n / 2 - k0).coerceAtLeast(marge)
        val bMax = (Math.round(hautHz / pasHz).toInt() + n / 2 - k0).coerceAtMost(largeur - 1 - marge)
        val passes = ArrayList<SignatureSstv.Passe>()
        val coeur = TRANCHE - 2 * marge
        var de = bMin - marge
        while (de + marge <= bMax) {
            val a = minOf(de + TRANCHE, largeur)
            val w = a - de
            for (t in 0 until f) { val src = spectre[rang[t]]; val dst = tranche[t]; for (k in 0 until w) dst[k] = DECODE[src[de + k].toInt() and 0xff] }
            val plancher = SignatureSstv.plancher(tranche, f, 0, w)
            val haut = minOf(de + marge + coeur - 1, bMax, a - 1 - marge)
            val origine = de
            signature.passes(tranche, f, marge, haut - de, plancher,
                { b -> !SignatureSstv.touche(interdites, (b + origine + k0 - n / 2) * pasHz) }, origine, passes)
            de += coeur
        }
        val out = ArrayList<RechercheLargeSstv.Trouvaille>()
        val ecart = Math.ceil(SEPARATION_HZ / pasHz).toInt()
        var reste: List<SignatureSstv.Passe> = passes
        while (out.size < max) {
            val choisi = SignatureSstv.choisi(reste) ?: break
            val fin = SignatureSstv.affine(choisi) { t, k -> if (k in 0 until largeur) DECODE[spectre[rang[t]][k].toInt() and 0xff] else 0f }
            val fSync = (choisi.bin + fin + k0 - n / 2) * pasHz
            out += RechercheLargeSstv.Trouvaille(fSync - 1200.0, choisi.mode, choisi.tops.size, choisi.rapportDb, choisi.nettete)
            reste = reste.filter { abs(it.bin - choisi.bin) > ecart }
        }
        return out
    }

    /**
     * [tous] confirmed: a signal is given once seen on two searches in a row within [accordHz] (as
     * [RechercheLargeSstv.Confirmation], for each signal at once).
     */
    class ConfirmationMultiple(private val accordHz: Double = 150.0) {
        private var precedentes: List<RechercheLargeSstv.Trouvaille> = emptyList()
        fun observe(l: List<RechercheLargeSstv.Trouvaille>): List<RechercheLargeSstv.Trouvaille> {
            val p = precedentes
            precedentes = l
            return l.filter { t -> p.any { abs(it.decalageHz - t.decalageHz) <= accordHz } }
        }
        fun oublie() { precedentes = emptyList() }
    }

    companion object {
        /** Two signals at least this far apart (Hz) are two pictures; closer, one (its bars pulse too). */
        const val SEPARATION_HZ = 1_500.0
        /** Signals given by [tous] at most. */
        const val MAX_SIGNAUX = 8
        /** The width of a bin, as the narrow search's: 33 075 / 256. */
        const val LARGEUR_BIN_HZ = RechercheLargeSstv.CADENCE / RechercheLargeSstv.N
        /** The receiver's rate brought down by this much (529 200 S/s: ±264 kHz around [CENTRE_HZ]). */
        const val DECIMATION = 2
        /** Where the stream is centred: the middle of what is searched (sky Hz). */
        const val CENTRE_HZ = 10_489_765_000L
        /** Where a picture's sync is looked for: above the CW segment, below the multimedia beacon (sky Hz). */
        val ZONE_HZ: LongRange = Qo100.SEGMENTS.first { it.usage == Qo100.Usage.CW }.hautHz until
            Qo100.SEGMENTS.first { it.cle == "balise_multimedia" }.basHz
        /** The sync's range from the centre: a picture's sync 1200 Hz above its dial. */
        val BAS_HZ: Double = (ZONE_HZ.first - CENTRE_HZ).toDouble()
        val HAUT_HZ: Double = (ZONE_HZ.last + 1 - CENTRE_HZ).toDouble()
        /** The beacons and the CW segment, never searched (sky Hz). */
        val EXCLUES_HZ: List<LongRange> = Qo100.SEGMENTS.filter { it.usage == Qo100.Usage.BALISE || it.usage == Qo100.Usage.CW }.map { it.basHz until it.hautHz }

        /** [EXCLUES_HZ] in Hz from the stream's centre. */
        fun interdites(): List<ClosedFloatingPointRange<Double>> =
            EXCLUES_HZ.map { (it.first - CENTRE_HZ).toDouble()..(it.last + 1 - CENTRE_HZ).toDouble() }

        /**
         * In words, where a picture's dial [hz] (sky) sits in the band plan, named as the QO-100 analyser names its
         * segments (« numérique ≤ 2,7 kHz », « BLU », « mixte (concours dès 870) »…).
         */
        fun zone(hz: Long): String {
            val s = Qo100.segment(hz) ?: return "hors transpondeur"
            val nom = fr.f4ioz.satcombo.i18n.FR["qo100_seg_" + s.cle] ?: return s.cle
            // Lower-cased inside a sentence, unless a word in capitals (« BLU », « URGENCE »).
            return if (nom.length > 1 && nom[1].isLowerCase()) nom.replaceFirstChar { it.lowercaseChar() } else nom
        }

        /** Bins back from bytes, the frame's floor at 1. */
        const val BAS_DB = -20.0
        const val PAS_DB = 0.4
        private val DECODE = FloatArray(256) { 10.0.pow((BAS_DB + it * PAS_DB) / 10).toFloat() }
        private const val TRANCHE = 256
        private const val ECHANTILLONS = 256
        private const val LISSAGE = 0.02
        private val LOG_MANTISSE = FloatArray(1024) { (Math.log(1.0 + (it + 0.5) / 1024.0) / Math.log(2.0)).toFloat() }

        /** A level against the floor in [PAS_DB] steps from [BAS_DB], 0..255 (log2 from the float's bits, ±0.005 dB). */
        internal fun code(v: Float): Int {
            if (!(v > 0f)) return 0
            val b = java.lang.Float.floatToRawIntBits(v)
            val l2 = ((b ushr 23) and 0xff) - 127 + LOG_MANTISSE[(b ushr 13) and 0x3ff]
            val db = l2 * 3.0103f
            return ((db - BAS_DB.toFloat()) / PAS_DB.toFloat()).roundToInt().coerceIn(0, 255)
        }

        /** The [DecimateurIq] that feeds it from the receiver's [cadenceEntree]. */
        fun decimateur(cadenceEntree: Double) = DecimateurIq(cadenceEntree, cadenceEntree / DECIMATION)

        /** Is [hz] (sky) far enough from [ecouteHz] (where the receiver listens) to go there? Closer, the decoder hears it. */
        fun loin(hz: Double, ecouteHz: Double): Boolean = abs(hz - ecouteHz) >= RechercheLargeSstv.SEUIL_HZ
    }
}

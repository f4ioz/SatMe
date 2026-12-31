/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.sstv

import fr.f4ioz.satcombo.sdr.Fft
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The receiver's raw IQ brought down to a narrow stream around where it
 * listens: [dialHz] (in the stream's own sense) moved to 0 Hz, four cascaded
 * moving sums of [facteur] samples as the low-pass (no multiplication but the
 * mixer's; −32 dB at ±10 kHz on what folds back), one sample in [facteur]
 * kept. With [sens] −1 (LSB, or a spectrum turned over) the result is
 * conjugated: a tone heard [f] Hz up in the sound always comes out at +[f].
 *
 * Runs on the receiver's own thread: a few operations a sample, nothing more.
 */
class DecimateurIq(val cadenceEntree: Double, cadenceVisee: Double = RechercheLargeSstv.CADENCE) {
    val facteur = maxOf(1, Math.round(cadenceEntree / cadenceVisee).toInt())
    val cadence = cadenceEntree / facteur
    private val h: FloatArray = run {
        var c = DoubleArray(1) { 1.0 }
        repeat(4) { val n = DoubleArray(c.size + facteur - 1); for (a in c.indices) for (b in 0 until facteur) n[a + b] += c[a]; c = n }
        val s = c.sum()
        FloatArray(c.size) { (c[it] / s).toFloat() }
    }
    val longueur = h.size
    private val hi = FloatArray(2 * longueur)
    private val hq = FloatArray(2 * longueur)
    private var p = 0
    private var compte = 0
    private var cr = 1.0
    private var ci = 0.0
    private var wr = 1.0
    private var wi = 0.0
    private var dial = Double.NaN
    private var tours = 0

    /** The filter's gain at [fHz] from the centre (1 at 0 Hz): what the spectrum puts back. */
    fun gain(fHz: Double): Double {
        val x = PI * fHz / cadenceEntree
        if (abs(x) < 1e-12) return 1.0
        val g = sin(x * facteur) / (facteur * sin(x))
        return g * g * g * g
    }

    /**
     * [paires] IQ pairs (from [i]/[q] floats, else 16-bit [b16], else 8-bit
     * [b8] as a dongle sends them), the result written into [oi]/[oq]
     * (room for paires / facteur + 1). Returns how many came out.
     */
    fun pousse(i: FloatArray?, q: FloatArray?, b16: ShortArray?, b8: ByteArray?, paires: Int, dialHz: Double, sens: Int,
               oi: FloatArray, oq: FloatArray): Int {
        if (dialHz != dial) {
            dial = dialHz
            val w = -2 * PI * dialHz / cadenceEntree
            wr = cos(w); wi = sin(w)
        }
        var sortis = 0
        val conj = sens < 0
        for (k in 0 until paires) {
            val x: Float; val y: Float
            if (i != null && q != null) { x = i[k]; y = q[k] }
            else if (b16 != null) { x = b16[2 * k] / 32768f; y = b16[2 * k + 1] / 32768f }
            else if (b8 != null) { x = ((b8[2 * k].toInt() and 0xff) - 127.5f) / 127.5f; y = ((b8[2 * k + 1].toInt() and 0xff) - 127.5f) / 127.5f }
            else return sortis
            val mr = (x * cr - y * ci).toFloat(); val mi = (x * ci + y * cr).toFloat()
            val nr = cr * wr - ci * wi; ci = cr * wi + ci * wr; cr = nr
            if (++tours == 1024) { tours = 0; val g = 1.0 / sqrt(cr * cr + ci * ci); cr *= g; ci *= g }
            hi[p] = mr; hi[p + longueur] = mr; hq[p] = mi; hq[p + longueur] = mi
            p++; if (p == longueur) p = 0
            if (++compte == facteur) {
                compte = 0
                // The newest [longueur] samples, oldest first, from p.
                var ar = 0f; var aq = 0f
                for (j in 0 until longueur) { val c = h[j]; ar += hi[p + j] * c; aq += hq[p + j] * c }
                if (sortis < oi.size) { oi[sortis] = ar; oq[sortis] = if (conj) -aq else aq; sortis++ }
            }
        }
        return sortis
    }
}


/**
 * Finds an SSTV signal far from where the receiver listens (several kHz), in
 * the receiver's IQ brought down by [DecimateurIq]: what the sound band of
 * 2.7 kHz and the fine tuning (±2 kHz) cannot see.
 *
 * A spectrogram of the stream (256 points, a frame every 64 samples: 129 Hz
 * bins, 2 ms apart) is kept over [fenetreS] s. For every place the 1200 Hz
 * sync could sit (±the width asked), the signal must have SSTV's signature
 * ([SignatureSstv]):
 * - a steady envelope over the 1200–2400 Hz above it (one FM tone, never
 *   silent while a picture goes);
 * - short pulses where the energy leaves the picture band for the sync bin
 *   alone (the 1200 Hz tops), no wider than the mode's sync;
 * - and those pulses at a known mode's line period, at least [TOPS_MIN] in a
 *   row (one missed allowed), the transmitter's clock off by 1.5 % at most.
 * A beacon, a steady carrier, CW (key-down far longer than a top, no envelope
 * between), voice (no cadence) have none of it.
 *
 * Receive only: nothing here moves nor transmits; the caller decides.
 */
class RechercheLargeSstv(val cadence: Double, private val gain: (Double) -> Double = { 1.0 }, val fenetreS: Double = FENETRE_S) {

    /** An SSTV signal found: its offset (Hz of sound: + the tones sit that much higher), the mode its cadence names, the tops seen. */
    data class Trouvaille(val decalageHz: Double, val mode: String, val tops: Int, val rapportDb: Double, val nettete: Double)

    private val fen = DoubleArray(N) { 0.5 - 0.5 * cos(2 * PI * it / N) }
    private val normeFen = fen.sumOf { it * it } * N
    private val pasHz = cadence / N
    val pasMs = PAS * 1000.0 / cadence
    val trameMs = N * 1000.0 / cadence
    private val cap = (fenetreS * cadence / PAS).toInt()
    private val spectre = Array(cap) { FloatArray(N) }
    private val correction = FloatArray(N) { k ->
        val g = gain((k - N / 2) * pasHz).coerceAtLeast(1e-3)
        (1.0 / (g * g)).toFloat()
    }
    private val bi = FloatArray(N)
    private val bq = FloatArray(N)
    private var remplis = 0
    private var depuis = 0
    private val re = DoubleArray(N)
    private val im = DoubleArray(N)
    private val signature = SignatureSstv(pasMs, trameMs)

    /** Frames computed since [vide]. */
    var trames = 0L; private set

    /** The window's seconds of spectrum on hand. */
    val secondes: Double get() = minOf(trames, cap.toLong()) * pasMs / 1000.0

    /** Forgets everything (the receiver moved, the search stopped). */
    fun vide() { trames = 0; remplis = 0; depuis = 0; ecrit = 0 }

    /** Decimated samples, as [DecimateurIq] gives them. */
    fun ajoute(i: FloatArray, q: FloatArray, n: Int) {
        for (k in 0 until n) {
            // A ring of the last N samples; [ecrit] is the oldest once it is full.
            bi[ecrit] = i[k]; bq[ecrit] = q[k]
            if (++ecrit == N) ecrit = 0
            if (remplis < N) remplis++
            if (remplis == N && ++depuis >= PAS) { depuis = 0; trame() }
        }
    }

    private var ecrit = 0

    private fun trame() {
        for (k in 0 until N) { val s = (ecrit + k) and (N - 1); re[k] = bi[s] * fen[k]; im[k] = bq[s] * fen[k] }
        Fft.transform(re, im)
        val ligne = spectre[(trames % cap).toInt()]
        val demi = N / 2
        for (k in 0 until N) {
            val src = if (k < demi) k + demi else k - demi
            ligne[k] = ((re[src] * re[src] + im[src] * im[src]) / normeFen * correction[k]).toFloat()
        }
        trames++
    }

    /**
     * The SSTV signal whose sync sits within ±[demiLargeurHz] of 1200 Hz,
     * none of it in [interdites] (Hz of sound: the beacons); null when none
     * shows its signature, or with less than [SECONDES_MIN] s on hand.
     */
    fun cherche(demiLargeurHz: Double, interdites: List<ClosedFloatingPointRange<Double>> = emptyList()): Trouvaille? {
        val f = minOf(trames, cap.toLong()).toInt()
        if (f * pasMs < SECONDES_MIN * 1000) return null
        val premier = trames - f
        val lignes = Array(f) { spectre[((premier + it) % cap).toInt()] }
        // The floor: the 30th percentile of each bin's mean over the window, away from the stream's edges.
        val bord = (N * 0.06).toInt()
        val plancher = SignatureSstv.plancher(lignes, f, bord, N - bord)
        val utile = (cadence * 0.45).coerceAtMost(cadence / 2 - 2 * pasHz)
        val haut = minOf(1200.0 + demiLargeurHz, utile - 1300.0)
        val bas = maxOf(1200.0 - demiLargeurHz, -utile)
        val bMin = (Math.round(bas / pasHz) + N / 2).toInt().coerceAtLeast(HAUT_IMAGE)
        val bMax = (Math.round(haut / pasHz) + N / 2).toInt().coerceAtMost(N - 1 - HAUT_IMAGE)
        val passes = ArrayList<SignatureSstv.Passe>()
        signature.passes(lignes, f, bMin, bMax, plancher, { b -> !SignatureSstv.touche(interdites, (b - N / 2) * pasHz) }, 0, passes)
        val choisi = SignatureSstv.choisi(passes) ?: return null
        // The sync's own frequency: the pulses' mean spectrum, its peak near the bin, interpolated.
        val fin = SignatureSstv.affine(choisi) { t, k -> if (k in 0 until N) lignes[t][k] else 0f }
        val fSync = (choisi.bin + fin - N / 2) * pasHz
        return Trouvaille(fSync - 1200.0, choisi.mode, choisi.tops.size, choisi.rapportDb, choisi.nettete)
    }

    /**
     * Two searches in a row must agree (within [accordHz]) before anything
     * moves, and the signal must be beyond [seuilHz]: closer, the decoder and
     * the fine tuning find it themselves.
     */
    class Confirmation(private val seuilHz: Double = SEUIL_HZ, private val accordHz: Double = 150.0) {
        private var precedente: Trouvaille? = null
        fun observe(t: Trouvaille?): Trouvaille? {
            val p = precedente
            precedente = t
            if (t == null || p == null || abs(t.decalageHz - p.decalageHz) > accordHz || abs(t.decalageHz) < seuilHz) return null
            precedente = null
            return t
        }
        fun oublie() { precedente = null }
    }

    companion object {
        /** The stream's rate: the receiver's 1 058 400 S/s over 32. */
        const val CADENCE = 33_075.0
        const val N = 256
        const val PAS = 64
        const val FENETRE_S = 8.0
        const val SECONDES_MIN = 3.0
        /** The picture's bins above the sync bin: 1500–2300 Hz and the edges (3 to 9 bins of 129 Hz). */
        const val BAS_IMAGE = 3
        const val HAUT_IMAGE = 9
        const val ENVELOPPE = 1.6
        const val ACTIF_MIN = 0.6
        const val Z_TOP = 0.45
        /** Between the first and last tops: the envelope on that share of the time at least… */
        const val CONTINU_MIN = 0.9
        /** …and away from the tops, the energy mostly in the picture's bins that share of the time. */
        const val IMAGE_MIN = 0.6
        /** The strongest picture bin's share of the picture's energy (a tone over a 129 Hz bin and its neighbours). */
        const val CONCENTRATION = 0.35
        /** Around the tops, the strongest bin 260–1160 Hz below the sync against it. */
        const val DESSOUS_MAX = 0.3
        /** At the tops, the picture's bins against their mean away from them. */
        const val VIDE_AUX_TOPS = 0.4
        /** The tops' mean share of the sync bin (≈ 0.9 for SSTV heard well). */
        const val NETTETE_MIN = 0.6
        /** The sync bin away from the tops against at them. */
        const val SYNC_LOIN_MAX = 0.3
        /** The picture's energy above 1850 Hz, at least (a picture all black would wait for a brighter one). */
        const val CLAIR_MIN = 0.1
        /** The tops' spread around a steady clock (the frames are 1.9 ms apart). */
        const val RESIDU_MAX_MS = 3.0
        const val TOPS_MIN = 6
        /** Closer than this, nothing moves: the decoder (±235 Hz) and the fine tuning do it. */
        const val SEUIL_HZ = 300.0
        /**
         * « Tout le transpondeur »: not a width around the dial but the whole narrow transponder, searched by
         * [RechercheTransponderSstv] in the receiver's full IQ (beacons and the CW segment left out).
         */
        const val TRANSPONDEUR_HZ = 250_000
        /** The widths offered (Hz either side): the stream holds ±14.9 kHz, the picture takes 1.2 kHz above the sync. */
        val LARGEURS_HZ = listOf(3_000, 5_000, 10_000, 12_000, TRANSPONDEUR_HZ)
        const val LARGEUR_DEFAUT_HZ = 10_000
    }
}

/**
 * SSTV's signature over a spectrogram of 129 Hz bins and frames [pasMs]
 * apart (each [trameMs] long): the test [RechercheLargeSstv] and
 * [RechercheTransponderSstv] share, sync place by sync place.
 */
internal class SignatureSstv(private val pasMs: Double, private val trameMs: Double) {

    class Top(val ms: Double, val largeurMs: Double, val z: Double, val trame: Int)

    /** A sync place whose tops follow a mode's cadence: [bin] counted from the caller's origin. */
    class Passe(val bin: Int, val periodeMs: Double, val mode: String, val tops: List<Top>, val etendueMs: Double,
                val manques: Int, val nettete: Double, val rapportDb: Double) {
        val score get() = tops.size * nettete
    }

    private val modes = SstvMode.ALL.distinctBy { it.blockMs }.sortedBy { it.blockMs }

    /**
     * Every sync place [bMin]..[bMax] of [lignes] (frames 0 until [f]; the
     * bins from [bMin] − [RechercheLargeSstv.HAUT_IMAGE] to [bMax] +
     * [RechercheLargeSstv.HAUT_IMAGE] read) that [permis] lets through and that
     * shows SSTV's signature, added to [sortie] with its bin moved by [origine].
     */
    fun passes(lignes: Array<FloatArray>, f: Int, bMin: Int, bMax: Int, plancher: Double, permis: (Int) -> Boolean,
               origine: Int, sortie: MutableList<Passe>) {
        val H = RechercheLargeSstv.HAUT_IMAGE
        val B = RechercheLargeSstv.BAS_IMAGE
        val z = DoubleArray(f)
        val actif = BooleanArray(f)
        val seuilEnv = RechercheLargeSstv.ENVELOPPE * (H + 1) * plancher
        for (b in bMin..bMax) {
            if (!permis(b)) continue
            // The envelope: one FM tone over the sync and picture bins, above the floor most of the window.
            var actifs = 0; var somme = 0.0
            for (t in 0 until f) {
                val l = lignes[t]
                var img = 0.0; for (k in b + B..b + H) img += l[k]
                var e = img; for (k in b until b + B) e += l[k]
                actif[t] = e > seuilEnv
                if (actif[t]) { actifs++; somme += e }
                z[t] = l[b] / (l[b] + img + plancher)
            }
            if (actifs < RechercheLargeSstv.ACTIF_MIN * f) continue
            val rapport = 10 * log10(somme / actifs / ((H + 1) * plancher))
            val tops = tops(z, actif, f)
            if (tops.size < RechercheLargeSstv.TOPS_MIN) continue
            var meilleur: Passe? = null
            for (m in modes) {
                val largeurMax = m.syncMs * 1.4 + trameMs + 2 * pasMs
                val c = chaine(tops.filter { it.largeurMs <= largeurMax }, m.blockMs)
                if (c.first.size < RechercheLargeSstv.TOPS_MIN) continue
                val etendue = c.first.last().ms - c.first.first().ms
                if (etendue < (RechercheLargeSstv.TOPS_MIN - 1) * m.blockMs) continue
                // A train made of chance pulses skips many lines; SSTV's misses few.
                if (c.second > maxOf(1, c.first.size / 4)) continue
                if (c.first.sumOf { it.z } / c.first.size < RechercheLargeSstv.NETTETE_MIN) continue
                if (residuMs(c.first, m.blockMs) > RechercheLargeSstv.RESIDU_MAX_MS) continue
                if (!signature(lignes, f, b, c.first, plancher)) continue
                val cand = Passe(b + origine, m.blockMs, m.name, c.first, etendue, c.second, c.first.map { it.z }.average(), rapport)
                // The cadence that explains the most tops (a multiple of the line skips most of them).
                val mb = meilleur
                if (mb == null || cand.tops.size > mb.tops.size || (cand.tops.size == mb.tops.size && cand.manques < mb.manques)) meilleur = cand
            }
            meilleur?.let { sortie += it }
        }
    }

    /**
     * Between the train's first and last tops, what one FM tone sending a
     * picture gives: the envelope on all along (voice pauses between
     * syllables), and away from the tops the energy in the picture's bins
     * (FSK, PSK, a carrier pulsing on the sync bin leave them empty).
     */
    private fun signature(lignes: Array<FloatArray>, f: Int, b: Int, tops: List<Top>, plancher: Double): Boolean {
        val H = RechercheLargeSstv.HAUT_IMAGE
        val B = RechercheLargeSstv.BAS_IMAGE
        val de = tops.first().trame; val a = tops.last().trame
        val pres = BooleanArray(a - de + 1)
        val marge = (trameMs / pasMs).toInt() + 2
        for (t in tops) for (k in t.trame - marge..t.trame + marge) if (k in de..a) pres[k - de] = true
        val seuilEnv = RechercheLargeSstv.ENVELOPPE * (H + 1) * plancher
        var actifs = 0; var loin = 0; var image = 0; var imageLoin = 0.0; var syncLoin = 0.0; var clair = 0.0
        for (t in de..a) {
            val l = lignes[t]
            var e = 0.0; for (k in b..b + H) e += l[k]
            if (e > seuilEnv) actifs++
            if (pres[t - de]) continue
            loin++
            var img = 0.0; for (k in b + 2..b + H) img += l[k]
            imageLoin += img; syncLoin += l[b]
            for (k in b + 5..b + H) clair += l[k]
            // One FM tone: most of it in a bin or two, never spread over all as a voice's harmonics.
            var pic = 0.0; for (k in b + 2..b + H) pic = maxOf(pic, l[k].toDouble())
            if (img >= 0.5 * e && e > seuilEnv && pic >= RechercheLargeSstv.CONCENTRATION * img) image++
        }
        if (actifs < RechercheLargeSstv.CONTINU_MIN * (a - de + 1) || loin == 0 || image < RechercheLargeSstv.IMAGE_MIN * loin) return false
        // The tone travels over the picture's range: some of it above 1850 Hz (PSK's sidebands stay by the carrier).
        if (clair < RechercheLargeSstv.CLAIR_MIN * imageLoin) return false
        // At the tops: the sync is the signal's lowest tone, nothing pulsing up to 1.1 kHz below it.
        // …and the picture's bins emptied: the one tone left them for the sync (another signal there would stay).
        // Around each top (from a sync's length before it): a 1500 Hz porch right after a 1200 Hz sync pulses too, the sync below it.
        var sync = 0.0; var dessous = 0.0; var imageTops = 0.0
        val avant = ((20.0 + trameMs) / pasMs).toInt()
        for (t in tops) {
            val l = lignes[t.trame]; sync += l[b]
            var m = 0.0
            for (k in t.trame - avant..t.trame + 2) if (k in 0 until f) for (j in b - H..b - 2) m = maxOf(m, lignes[k][j].toDouble())
            dessous += m
            for (k in b + B..b + H) imageTops += l[k]
        }
        val baisse = imageTops / tops.size <= RechercheLargeSstv.VIDE_AUX_TOPS * imageLoin / loin + (H - B + 1) * plancher
        // The sync bin empty between the tops: a carrier keyed or reversed there (PSK, a beacon) stays in it.
        val creux = syncLoin / loin <= RechercheLargeSstv.SYNC_LOIN_MAX * sync / tops.size + plancher
        return baisse && creux && dessous <= RechercheLargeSstv.DESSOUS_MAX * sync + 8 * tops.size * plancher
    }

    /**
     * How far the tops stray from a steady clock (ms, root mean square): a
     * line fitted through their times against their line numbers. A
     * transmitter's clock may be off, never irregular; chance pulses are.
     */
    private fun residuMs(tops: List<Top>, p: Double): Double {
        val x = DoubleArray(tops.size)
        for (j in 1 until tops.size) x[j] = x[j - 1] + ((tops[j].ms - tops[j - 1].ms) / p).roundToInt()
        val mx = x.average(); val my = tops.sumOf { it.ms } / tops.size
        var sxx = 0.0; var sxy = 0.0
        for (j in tops.indices) { sxx += (x[j] - mx) * (x[j] - mx); sxy += (x[j] - mx) * (tops[j].ms - my) }
        if (sxx <= 0.0) return Double.MAX_VALUE
        val pente = sxy / sxx
        var r = 0.0
        for (j in tops.indices) { val e = tops[j].ms - (my + pente * (x[j] - mx)); r += e * e }
        return sqrt(r / tops.size)
    }

    /** The pulses of [z]: local peaks over [RechercheLargeSstv.Z_TOP] with the envelope on, their width at half height. */
    private fun tops(z: DoubleArray, actif: BooleanArray, f: Int): List<Top> {
        val out = ArrayList<Top>()
        var t = 2
        while (t < f - 2) {
            val v = z[t]
            if (v >= RechercheLargeSstv.Z_TOP && actif[t] && v >= z[t - 1] && v >= z[t - 2] && v > z[t + 1] && v >= z[t + 2]) {
                val seuil = v / 2
                var l = t; while (l > 0 && z[l - 1] >= seuil) l--
                var r = t; while (r < f - 1 && z[r + 1] >= seuil) r++
                out += Top(t * pasMs, (r - l + 1) * pasMs, v, t)
                t = r + 1
            } else t++
        }
        return out
    }

    /**
     * The longest train of [tops] one period [p] apart (two when one was
     * lost), each step within 1.5 % of it: the tops kept and how many were missed.
     */
    private fun chaine(tops: List<Top>, p: Double): Pair<List<Top>, Int> {
        val tol = maxOf(2.5 * pasMs, 0.015 * p)
        var best: List<Top> = emptyList(); var bestManques = 0
        for (i in tops.indices) {
            if (tops.size - i <= best.size) break
            val c = arrayListOf(tops[i]); var manques = 0
            var dernier = tops[i]
            for (j in i + 1 until tops.size) {
                val e = tops[j].ms - dernier.ms
                if (e > 2 * p + 2 * tol) break
                val k = (e / p).roundToInt()
                if (k in 1..2 && abs(e - k * p) <= tol * k) { c += tops[j]; manques += k - 1; dernier = tops[j] }
            }
            if (c.size > best.size || (c.size == best.size && manques < bestManques)) { best = c; bestManques = manques }
        }
        return best to bestManques
    }

    companion object {
        /** The floor: the 30th percentile of each bin's mean over the window, bins [de] until [a]. */
        fun plancher(lignes: Array<FloatArray>, f: Int, de: Int, a: Int): Double {
            val moyennes = DoubleArray(a - de) { k -> var s = 0.0; for (t in 0 until f) s += lignes[t][k + de]; s / f }
            moyennes.sort()
            return moyennes[(moyennes.size * 0.3).toInt()].coerceAtLeast(1e-30)
        }

        /** Does a picture whose sync sits at [fSync] Hz touch one of [interdites] (from 150 Hz below it to 1250 Hz above)? */
        fun touche(interdites: List<ClosedFloatingPointRange<Double>>, fSync: Double): Boolean =
            interdites.any { it.start <= fSync + 1250.0 && it.endInclusive >= fSync - 150.0 }

        /**
         * The signal among [passes]: the best score, then its lowest pulsing line close below (a picture's bar
         * higher up can pulse at the same cadence; Robot 36's separator at 1500 Hz, every other line, pulses
         * at Robot 72's cadence).
         */
        fun choisi(passes: List<Passe>): Passe? {
            val best = passes.maxByOrNull { it.score } ?: return null
            return passes.filter { it.bin in best.bin - RechercheLargeSstv.HAUT_IMAGE - 1..best.bin }.minByOrNull { it.bin } ?: best
        }

        /** Where in bins the sync's peak sits from [p]'s bin: the tops' mean spectrum ([l] at a frame and a bin), interpolated. */
        fun affine(p: Passe, l: (Int, Int) -> Float): Double {
            val moy = DoubleArray(7)
            for (t in p.tops) for (d in -3..3) moy[d + 3] += l(t.trame, p.bin + d)
            var kp = 3
            for (d in 1..5) if (moy[d] > moy[kp]) kp = d
            val a = ln(moy[kp - 1].coerceAtLeast(1e-30)); val c0 = ln(moy[kp].coerceAtLeast(1e-30)); val c1 = ln(moy[kp + 1].coerceAtLeast(1e-30))
            val den = a - 2 * c0 + c1
            val frac = if (den < 0) (0.5 * (a - c1) / den).coerceIn(-0.5, 0.5) else 0.0
            return (kp - 3) + frac
        }
    }
}

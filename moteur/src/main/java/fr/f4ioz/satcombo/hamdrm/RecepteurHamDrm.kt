/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.hamdrm

import fr.f4ioz.satcombo.sdr.Dsp
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** What one stretch of sound gave. */
data class AnalyseHamDrm(
    val mode: ModeHamDrm?,
    /** Guard correlation peak (0..1) of the chosen mode, and the runner-up's. */
    val correlation: Double,
    val correlationAutre: Double,
    /** Audio frequency of the HamDRM DC carrier (k = 0), Hz; ≈ 350 Hz nominal. */
    val dcHz: Double,
    val occupation: Int,
    val trames: Int,
    val facBons: Int,
    /** Mean error ratio on the decoded FAC cells, dB (an SNR estimate). */
    val snrDb: Double,
    val fac: List<FacHamDrm>,
    val indicatif: String,
    /** Drift of the sound card clock, samples per second at 12 kHz (+ = sender's clock slower). */
    val deriveEchParS: Double,
    /** MSC settings read in the FAC (most frequent), null if no FAC. */
    val reglage: ReglageMsc? = null,
    /** The multiplex frames decoded, in order (one HamDRM packet each). */
    val msc: List<MscHamDrm.Trame> = emptyList(),
    /** Start of the first frame in the block, s. */
    val debutS: Double = 0.0,
    /** Mean power per carrier (k = 0 .. 63) before equalisation, dB relative to the strongest: the display's spectrum. Empty if no synchronisation. */
    val spectre: FloatArray = FloatArray(0),
    /** Equalised MSC cells (re, im pairs, mean power 1), a sample of at most [MAX_POINTS]: the display's constellation. */
    val constellation: FloatArray = FloatArray(0),
    /** Same for the FAC cells (4-QAM). */
    val constellationFac: FloatArray = FloatArray(0),
    /** Carrier range occupied (first, last). */
    val porteuses: IntRange = IntRange.EMPTY,
) {
    val mscBons get() = msc.count { it.crcBon }
    /** Coded bit error ratio before Viterbi, over the frames whose CRC is good. */
    val tebAvantViterbi: Double get() {
        val b = msc.filter { it.crcBon }
        val n = b.sumOf { it.bitsCanal }
        return if (n == 0) Double.NaN else b.sumOf { it.erreursCanal }.toDouble() / n
    }
    val decalageHz get() = dcHz - DC_NOMINAL_HZ
    companion object { const val DC_NOMINAL_HZ = 350.0; const val MAX_POINTS = 1200 }
}

/**
 * HamDRM receiver: OFDM synchronisation, demodulation, channel estimate, FAC,
 * then the MSC ([MscHamDrm]). Works on a block of sound; [FluxHamDrm] runs
 * it on sliding windows for a continuous stream. Reception only.
 *
 * Chain: real sound → 12 kHz → complex baseband (mixed by 1500 Hz) → guard
 * interval correlation (mode, symbol timing, fine frequency modulo the
 * carrier spacing) → frequency references (whole carrier offset) → per-symbol
 * DFT → common phase from the frequency references → frame start from the
 * gain reference phases → channel by the gain references (time then
 * frequency interpolation; noise per carrier from the pilots) → FAC → MSC.
 */
object RecepteurHamDrm {

    private const val FE = TablesHamDrm.FE
    private const val F_MELANGE = 1500.0
    /** Carriers computed per symbol (k = 0 .. K_MAX-1). */
    private const val K_MAX = 64

    /** Channel smoothing in time, ± symbols (0 = straight line between the two nearest pilots). */
    var lissageTemps = 10
    /** Extra passes of the multilevel decoder (each level again, knowing the others). */
    var iterationsMsd = 2
    /** Weights the soft decisions by the noise the pilots show (needs [lissageTemps] > 0). */
    var ponderationBruit = true
    private const val BRUIT_SYMBOLES = 75

    /**
     * Measuring probe (tests and benches only): the cells of an analysed block,
     * symbol [n] counted from the first frame start. [brut] (s, k) is the cell
     * after the common phase, [egalise] (s, k) after the channel (re, im, weight).
     */
    class Sonde(val mode: ModeHamDrm, val porteuses: IntRange, val n: Int,
                val brut: (Int, Int) -> FloatArray, val egalise: (Int, Int) -> FloatArray)
    internal var sonde: ((Sonde) -> Unit)? = null

    fun analyse(son: FloatArray, fe: Int): AnalyseHamDrm {
        val x = vers12k(son, fe)
        val (zr, zi) = bandeBase(x)
        return analyseBandeBase(zr, zi)
    }

    /** Long recordings: one analysis per [segmentS] seconds. */
    fun analyseLongue(son: FloatArray, fe: Int, segmentS: Int = 60): List<Pair<Double, AnalyseHamDrm>> {
        val x = vers12k(son, fe)
        val pas = segmentS * FE
        val res = ArrayList<Pair<Double, AnalyseHamDrm>>()
        var d = 0
        while (d + 10 * FE <= x.size) {
            val seg = x.copyOfRange(d, minOf(x.size, d + pas))
            val (zr, zi) = bandeBase(seg)
            res += d.toDouble() / FE to analyseBandeBase(zr, zi)
            d += pas
        }
        return res
    }

    // ---- sound → 12 kHz → complex baseband -------------------------------------

    fun vers12k(son: FloatArray, fe: Int): FloatArray {
        if (fe == FE) return son
        val lp = Dsp.lowPass(if (fe > 24000) 127 else 63, 3200.0, fe.toDouble())
        val filtre = convolue(son, lp)
        if (fe % FE == 0) {
            val r = fe / FE
            return FloatArray(filtre.size / r) { filtre[it * r] }
        }
        val n = (filtre.size.toLong() * FE / fe).toInt()
        return FloatArray(n) { i ->
            val t = i.toDouble() * fe / FE
            val a = t.toInt().coerceAtMost(filtre.size - 2)
            val f = (t - a).toFloat()
            filtre[a] * (1 - f) + filtre[a + 1] * f
        }
    }

    private fun convolue(x: FloatArray, h: FloatArray): FloatArray {
        val m = h.size / 2
        return FloatArray(x.size) { i ->
            var s = 0f
            val j0 = maxOf(0, i - m); val j1 = minOf(x.size - 1, i + m)
            for (j in j0..j1) s += x[j] * h[i - j + m]
            s
        }
    }

    /** Mixed by 1500 Hz and low-passed at 1450 Hz: the HamDRM band lands around 0. */
    fun bandeBase(x: FloatArray): Pair<FloatArray, FloatArray> {
        val h = Dsp.lowPass(97, 1450.0, FE.toDouble())
        val n = x.size
        val mr = FloatArray(n); val mi = FloatArray(n)
        val w = 2 * PI * F_MELANGE / FE
        for (i in 0 until n) { mr[i] = (x[i] * cos(w * i)).toFloat(); mi[i] = (-x[i] * sin(w * i)).toFloat() }
        return convolue(mr, h) to convolue(mi, h)
    }

    // ---- guard interval -------------------------------------------------------

    /** |Σ z(n+i+Tu) z*(n+i)| / energy over the guard, for every start n; plus the complex sums. */
    private class Garde(val m: FloatArray, val cr: FloatArray, val ci: FloatArray)

    private fun garde(zr: FloatArray, zi: FloatArray, mode: ModeHamDrm, limite: Int = zr.size): Garde {
        val tu = mode.tu; val tg = mode.tg
        val n = maxOf(0, minOf(zr.size, limite) - tu - tg)
        val m = FloatArray(n); val cr = FloatArray(n); val ci = FloatArray(n)
        var sr = 0.0; var si = 0.0; var e = 0.0
        fun pr(j: Int) = zr[j + tu] * zr[j] + zi[j + tu] * zi[j]
        fun pi(j: Int) = zi[j + tu] * zr[j] - zr[j + tu] * zi[j]
        fun en(j: Int) = 0.5 * (zr[j] * zr[j] + zi[j] * zi[j] + zr[j + tu] * zr[j + tu] + zi[j + tu] * zi[j + tu])
        for (j in 0 until tg) { sr += pr(j); si += pi(j); e += en(j) }
        for (i in 0 until n) {
            cr[i] = sr.toFloat(); ci[i] = si.toFloat()
            m[i] = (sqrt(sr * sr + si * si) / (e + 1e-12)).toFloat()
            sr += pr(i + tg) - pr(i); si += pi(i + tg) - pi(i); e += en(i + tg) - en(i)
        }
        return Garde(m, cr, ci)
    }

    /** Fold of the guard metric over one symbol: (peak, median). */
    private fun pliage(g: Garde, ts: Int): Pair<Double, Double> {
        val p = DoubleArray(ts)
        val ns = g.m.size / ts
        if (ns == 0) return 0.0 to 0.0
        for (s in 0 until ns) for (t in 0 until ts) p[t] += g.m[s * ts + t].toDouble()
        for (t in 0 until ts) p[t] /= ns.toDouble()
        val tri = p.sorted()
        return tri.last() to tri[ts / 2]
    }

    // ---- the analysis ---------------------------------------------------------

    fun analyseBandeBase(zr: FloatArray, zi: FloatArray): AnalyseHamDrm {
        // 1. Mode: the guard correlation that stands out most over the first 20 s.
        val essais = ModeHamDrm.entries.map { md ->
            val (pic, med) = pliage(garde(zr, zi, md, 20 * FE), md.ts)
            Triple(md, pic, med)
        }.sortedByDescending { it.second - it.third }
        val (mode, pic, med) = essais[0]
        val autre = essais.getOrNull(1)?.second ?: 0.0
        val vide = AnalyseHamDrm(null, pic, autre, 0.0, 0, 0, 0, Double.NaN, emptyList(), "", 0.0)
        if (pic < 0.35 || pic - med < 0.12) return vide

        val tu = mode.tu; val tg = mode.tg; val ts = mode.ts
        val g = garde(zr, zi, mode)

        // 2. Symbol timing: per-symbol argmax of the metric averaged over ±15 symbols, smoothed.
        val ns = g.m.size / ts - 1
        if (ns < 3 * TablesHamDrm.SYMBOLES) return vide
        val debuts = timing(g.m, ns, ts)

        // 3. Fine frequency (modulo the spacing) from the guard phase.
        var sr = 0.0; var si = 0.0
        for (d in debuts) { val i = d.roundToInt(); if (i in g.cr.indices) { sr += g.cr[i]; si += g.ci[i] } }
        val ecart = mode.ecart
        val foFrac = atan2(si, sr) * FE / (2 * PI * tu)

        // 4. Whole offset: the three frequency references stand out in the mean spectrum.
        val nEssai = minOf(ns, 300)
        val puiss = DoubleArray(tu)
        val dft = Dft(tu)
        val ar = DoubleArray(tu); val ai = DoubleArray(tu)
        for (s in 0 until nEssai) {
            fenetre(zr, zi, debuts[s].roundToInt() + tg / 2, tu, foFrac, ar, ai) ?: continue
            dft.tout(ar, ai) { b, re, im -> puiss[b] += re * re + im * im }
        }
        // DC between 150 and 650 Hz audio.
        var meilleur = Double.NEGATIVE_INFINITY; var n0 = 0
        val medP = puiss.sorted()[tu / 2] + 1e-12
        for (n in -tu / 2 until tu / 2) {
            val dcAudio = F_MELANGE + foFrac + n * ecart
            if (dcAudio < 150 || dcAudio > 650) continue
            var sc = 0.0
            for (kp in mode.pilotesFreq) sc += log10(puiss[Math.floorMod(n + kp, tu)] / medP + 1e-9)
            if (sc > meilleur) { meilleur = sc; n0 = n }
        }
        val dcBase = foFrac + n0 * ecart
        val dcHz = F_MELANGE + dcBase

        // 5. Cells: carrier k at dcBase + k·spacing.
        val c = Array(ns) { FloatArray(2 * K_MAX) }
        for (s in 0 until ns) {
            if (fenetre(zr, zi, debuts[s].roundToInt() + tg / 2, tu, dcBase, ar, ai) == null) continue
            dft.bins(ar, ai, K_MAX, c[s])
        }

        // 6. Occupancy: is there energy above the 2.3 kHz edge?
        val k0 = TablesHamDrm.porteuses(mode, 0); val k1 = TablesHamDrm.porteuses(mode, 1)
        var pIn = 0.0; var pHaut = 0.0
        for (s in 0 until ns) {
            for (k in k0.last - 10..k0.last - 3) pIn += p2(c[s], k)
            for (k in k0.last + 2..k1.last - 1) pHaut += p2(c[s], k)
        }
        val occ = if (pHaut / (k1.last - 1 - k0.last - 1) > 0.25 * pIn / 8) 1 else 0
        val kRange = TablesHamDrm.porteuses(mode, occ)

        // 7. Common phase per symbol from the frequency references.
        phaseCommune(c, mode)

        // 8. Frame start from the gain reference phases.
        val dec = debutTrame(c, mode, kRange)

        // 9. Channel and FAC per frame.
        val nt = (ns - dec) / TablesHamDrm.SYMBOLES
        val canal = Egaliseur(mode, kRange, c, dec, nt * TablesHamDrm.SYMBOLES, lissageTemps)
        sonde?.invoke(Sonde(mode, kRange, nt * TablesHamDrm.SYMBOLES, { s, k -> c[dec + s].let { v -> floatArrayOf(v[2 * k], v[2 * k + 1]) } }, canal::egalise))
        val cells = TablesHamDrm.cellulesFac(mode)
        val fac = ArrayList<FacHamDrm>()
        val facParTrame = arrayOfNulls<FacHamDrm>(nt)
        var errNum = 0.0; var errDen = 0.0
        val re = FloatArray(cells.size); val im = FloatArray(cells.size); val w = FloatArray(cells.size)
        val ptsFac = ArrayList<Float>()
        for (t in 0 until nt) {
            for ((i, sk) in cells.withIndex()) {
                val e = canal.egalise(t * TablesHamDrm.SYMBOLES + sk.first, sk.second)
                re[i] = e[0]; im[i] = e[1]; w[i] = e[2]
            }
            for (i in cells.indices) if (w[i] > 0f && ptsFac.size < 2 * AnalyseHamDrm.MAX_POINTS) { ptsFac += re[i]; ptsFac += im[i] }
            val f = FacHamDrm.decode(re, im, w) ?: continue
            // An 8-bit CRC lets one random block in 256 through: it must also say "data service".
            if (!f.donnees) continue
            fac += f
            facParTrame[t] = f
            val ref = FacHamDrm.cellules(f.bits)
            val a = (1 / sqrt(2.0)).toFloat()
            for (i in cells.indices) {
                val dr = re[i] - ref[2 * i] * a; val di = im[i] - ref[2 * i + 1] * a
                errNum += dr * dr + di * di; errDen += 1.0
            }
        }
        val snr = if (errDen > 0) 10 * log10(errDen / (errNum + 1e-12)) else Double.NaN
        val derive = if (ns > 1) (debuts[ns - 1] - debuts[0] - (ns - 1) * ts) / ((ns - 1) * ts.toDouble() / FE) else 0.0
        // 10. MSC with the settings most FAC blocks give.
        val reglage = fac.groupingBy { ReglageMsc.de(it, mode) }.eachCount().maxByOrNull { it.value }?.key
        val pts = ArrayList<Float>()
        val msc = if (reglage == null) emptyList() else decodeMsc(reglage, canal, nt, pts)
        val debutS = if (dec < ns) (debuts[dec] - tg / 2.0) / FE else 0.0
        // Display data: the mean spectrum by carrier, the constellations normalised to unit mean power.
        val moy = DoubleArray(K_MAX)
        for (s in 0 until ns) for (k in 0 until K_MAX) moy[k] += p2(c[s], k)
        val maxP = (moy.maxOrNull() ?: 0.0) + 1e-12
        val spectre = FloatArray(K_MAX) { (10 * log10(moy[it] / maxP + 1e-9)).toFloat() }
        return AnalyseHamDrm(mode, pic, autre, dcHz, occ, nt, fac.size, snr, fac, indicatif(fac), derive, reglage, msc, debutS,
            spectre, normalise(pts), normalise(ptsFac), kRange)
    }

    /** All the multiplex frames the block holds whole (long interleaving needs four more). */
    private fun decodeMsc(r: ReglageMsc, canal: Egaliseur, nt: Int, points: MutableList<Float>? = null): List<MscHamDrm.Trame> {
        val d = MscHamDrm(r, iterationsMsd)
        val n = d.nMux
        if (n == 0 || nt < d.profondeur) return emptyList()
        val re = Array(nt) { FloatArray(n) }; val im = Array(nt) { FloatArray(n) }; val w = Array(nt) { FloatArray(n) }
        for (t in 0 until nt) for ((i, sk) in d.cellules.withIndex()) {
            val e = canal.egalise(t * TablesHamDrm.SYMBOLES + sk.first, sk.second)
            re[t][i] = e[0]; im[t][i] = e[1]; w[t][i] = e[2]
        }
        if (points != null) {
            // A regular sample of the cells the channel estimate vouches for.
            val total = (0 until nt).sumOf { t -> (0 until n).count { w[t][it] > 0f } }
            val pas = maxOf(1, total / AnalyseHamDrm.MAX_POINTS)
            var j = 0
            for (t in 0 until nt) for (i in 0 until n) if (w[t][i] > 0f) { if (j++ % pas == 0) { points += re[t][i]; points += im[t][i] } }
        }
        return d.decodeTrames(re, im, w)
    }

    /** Scales a list of (re, im) points to mean power 1. */
    private fun normalise(p: List<Float>): FloatArray {
        if (p.isEmpty()) return FloatArray(0)
        var e = 0.0; for (i in 0 until p.size / 2) e += p[2 * i] * p[2 * i] + p[2 * i + 1] * p[2 * i + 1]
        val g = if (e > 0) sqrt((p.size / 2) / e).toFloat() else 1f
        return FloatArray(p.size) { p[it] * g }
    }

    private fun p2(v: FloatArray, k: Int) = (v[2 * k] * v[2 * k] + v[2 * k + 1] * v[2 * k + 1]).toDouble()

    /** Callsign from the blocks of one super frame (most frequent reading per position). */
    fun indicatif(fac: List<FacHamDrm>): String {
        val car = Array(9) { HashMap<Char, Int>() }
        for (f in fac) for (i in 0 until 3) {
            val ch = f.caracteres[i]
            car[f.rangIndicatif + i].merge(ch, 1, Int::plus)
        }
        return car.map { m -> m.maxByOrNull { it.value }?.key ?: '\u0000' }
            .joinToString("").trimEnd('\u0000').replace('\u0000', ' ').trim()
    }

    private fun timing(m: FloatArray, ns: Int, ts: Int): DoubleArray {
        val w = 15
        val am = DoubleArray(ns)
        val acc = DoubleArray(ts)
        // Sliding sum of rows.
        for (s in 0 until minOf(ns, w + 1)) for (t in 0 until ts) acc[t] += m[s * ts + t]
        for (s in 0 until ns) {
            var bi = 0
            for (t in 1 until ts) if (acc[t] > acc[bi]) bi = t
            am[s] = bi.toDouble()
            val add = s + w + 1; val rem = s - w
            if (add < ns) for (t in 0 until ts) acc[t] += m[add * ts + t]
            if (rem >= 0) for (t in 0 until ts) acc[t] -= m[rem * ts + t]
        }
        // Unwrap (the peak may cross the symbol edge as the clock drifts).
        val u = DoubleArray(ns); u[0] = am[0]
        for (s in 1 until ns) {
            var d = am[s] - am[s - 1]
            while (d > ts / 2) d -= ts
            while (d < -ts / 2) d += ts
            u[s] = u[s - 1] + d
        }
        val med = DoubleArray(ns) { s ->
            val a = maxOf(0, s - w); val b = minOf(ns - 1, s + w)
            u.copyOfRange(a, b + 1).sorted()[(b - a) / 2]
        }
        val lisse = DoubleArray(ns) { s ->
            val a = maxOf(0, s - w); val b = minOf(ns - 1, s + w)
            var sum = 0.0; for (i in a..b) sum += med[i]; sum / (b - a + 1)
        }
        // Keep the windows inside the sound.
        var base = 0.0
        while (lisse[0] + base < 0) base += ts
        return DoubleArray(ns) { s -> s * ts.toDouble() + lisse[s] + base }
    }

    /** Copies Tu samples from [debut], mixed down by [fHz] (absolute time reference). */
    private fun fenetre(zr: FloatArray, zi: FloatArray, debut: Int, tu: Int, fHz: Double, ar: DoubleArray, ai: DoubleArray): Unit? {
        if (debut < 0 || debut + tu > zr.size) return null
        val w = -2 * PI * fHz / FE
        for (i in 0 until tu) {
            val ph = w * (debut + i)
            val c = cos(ph); val s = sin(ph)
            ar[i] = zr[debut + i] * c - zi[debut + i] * s
            ai[i] = zr[debut + i] * s + zi[debut + i] * c
        }
        return Unit
    }

    /**
     * Removes the common phase of each symbol: the frequency references are
     * continuous tones, so their phase from one symbol to the next is the
     * receiver's phase noise and residual frequency error.
     */
    private fun phaseCommune(c: Array<FloatArray>, mode: ModeHamDrm) {
        val ns = c.size; val kp = mode.pilotesFreq
        val ph = DoubleArray(ns)
        for (s in 1 until ns) {
            var r = 0.0; var i = 0.0
            for (k in kp) {
                val ar = c[s][2 * k]; val ai = c[s][2 * k + 1]; val br = c[s - 1][2 * k]; val bi = c[s - 1][2 * k + 1]
                r += ar * br + ai * bi; i += ai * br - ar * bi
            }
            ph[s] = ph[s - 1] + atan2(i, r)
        }
        tourne(c, ph)
        // Residual against the references smoothed over ±3 symbols.
        val res = DoubleArray(ns)
        for (s in 0 until ns) {
            var r = 0.0; var i = 0.0
            for (k in kp) {
                var mr = 0.0; var mi = 0.0
                for (t in maxOf(0, s - 3)..minOf(ns - 1, s + 3)) { mr += c[t][2 * k]; mi += c[t][2 * k + 1] }
                val ar = c[s][2 * k]; val ai = c[s][2 * k + 1]
                r += ar * mr + ai * mi; i += ai * mr - ar * mi
            }
            res[s] = atan2(i, r)
        }
        tourne(c, res)
    }

    private fun tourne(c: Array<FloatArray>, ph: DoubleArray) {
        for (s in c.indices) {
            val co = cos(-ph[s]).toFloat(); val si = sin(-ph[s]).toFloat()
            val v = c[s]
            for (k in 0 until v.size / 2) {
                val r = v[2 * k]; val i = v[2 * k + 1]
                v[2 * k] = r * co - i * si; v[2 * k + 1] = r * si + i * co
            }
        }
    }

    /** The symbol (0..14) that starts a frame: where the gain references have their phases. */
    private fun debutTrame(c: Array<FloatArray>, mode: ModeHamDrm, kr: IntRange): Int {
        var best = 0; var bestV = -1.0
        val n = minOf(c.size, 600)
        for (o in 0 until TablesHamDrm.SYMBOLES) {
            var sr = 0.0; var si = 0.0; var sa = 0.0
            for (s in o until n) {
                val sy = (s - o) % TablesHamDrm.SYMBOLES
                var prev = -1; var pr = 0.0; var pi = 0.0
                for (k in kr) {
                    if (!mode.estGain(sy, k, kr.first, kr.last)) continue
                    val th = 2 * PI * mode.phaseGain(sy, k) / 1024
                    val cr = c[s][2 * k] * cos(th) + c[s][2 * k + 1] * sin(th)
                    val ci = c[s][2 * k + 1] * cos(th) - c[s][2 * k] * sin(th)
                    if (prev >= 0) {
                        val r = cr * pr + ci * pi; val i = ci * pr - cr * pi
                        sr += r; si += i; sa += sqrt(r * r + i * i)
                    }
                    prev = k; pr = cr; pi = ci
                }
            }
            val v = sqrt(sr * sr + si * si) / (sa + 1e-12)
            if (v > bestV) { bestV = v; best = o }
        }
        return best
    }

    /** Partial DFT of fixed size (Tu = 288 or 256: not always a power of two). */
    private class Dft(val n: Int) {
        private val co = DoubleArray(n) { cos(2 * PI * it / n) }
        private val si = DoubleArray(n) { -sin(2 * PI * it / n) }
        fun bins(ar: DoubleArray, ai: DoubleArray, nb: Int, out: FloatArray) {
            for (b in 0 until nb) {
                var r = 0.0; var i = 0.0; var idx = 0
                for (t in 0 until n) {
                    val c = co[idx]; val s = si[idx]
                    r += ar[t] * c - ai[t] * s; i += ar[t] * s + ai[t] * c
                    idx += b; if (idx >= n) idx -= n
                }
                out[2 * b] = r.toFloat(); out[2 * b + 1] = i.toFloat()
            }
        }
        inline fun tout(ar: DoubleArray, ai: DoubleArray, f: (Int, Double, Double) -> Unit) {
            val o = FloatArray(2 * n); bins(ar, ai, n, o)
            for (b in 0 until n) f(b, o[2 * b].toDouble(), o[2 * b + 1].toDouble())
        }
    }

    /**
     * Channel estimate from the gain references: a constant slope across the
     * carriers (window placed early in the guard) is taken out first, then
     * each pilot column is interpolated in time, then every symbol across
     * the carriers.
     */
    private class Egaliseur(val mode: ModeHamDrm, val kr: IntRange, c: Array<FloatArray>, val dec: Int, val n: Int, val lissage: Int) {
        private val hr = Array(n) { FloatArray(K_MAX) }
        private val hi = Array(n) { FloatArray(K_MAX) }
        private val cr = Array(n) { FloatArray(K_MAX) }
        private val ci = Array(n) { FloatArray(K_MAX) }
        /** Noise power around the channel estimate (1 when not measured). */
        private val nz = Array(n) { FloatArray(K_MAX) }

        init {
            val x = mode.x
            // Pilot values divided by their known phase.
            fun pilote(s: Int, k: Int, v: FloatArray): DoubleArray {
                val th = 2 * PI * mode.phaseGain(s % TablesHamDrm.SYMBOLES, k) / 1024
                return doubleArrayOf(v[2 * k] * cos(th) + v[2 * k + 1] * sin(th), v[2 * k + 1] * cos(th) - v[2 * k] * sin(th))
            }
            // Slope: adjacent pilot columns (x apart), nearest symbols holding them.
            var ar = 0.0; var ai = 0.0
            for (s in 0 until n - TablesHamDrm.SYMBOLES) for (k in kr.first..kr.last - x) {
                if (!mode.estGain(s % 15, k, kr.first, kr.last)) continue
                for (d in 0 until TablesHamDrm.SYMBOLES) if (mode.estGain((s + d) % 15, k + x, kr.first, kr.last)) {
                    val a = pilote(s, k, c[dec + s]); val b = pilote(s + d, k + x, c[dec + s + d])
                    ar += b[0] * a[0] + b[1] * a[1]; ai += b[1] * a[0] - b[0] * a[1]; break
                }
            }
            val pente = atan2(ai, ar) / x
            for (s in 0 until n) for (k in 0 until K_MAX) {
                val v = c[dec + s]; val co = cos(-pente * k); val si = sin(-pente * k)
                cr[s][k] = (v[2 * k] * co - v[2 * k + 1] * si).toFloat()
                ci[s][k] = (v[2 * k] * si + v[2 * k + 1] * co).toFloat()
            }
            // Time interpolation on each pilot column.
            val colonnes = kr.filter { Math.floorMod(it - mode.k0, x) == 0 }
            for (k in colonnes) {
                val idx = (0 until n).filter { mode.estGain(it % 15, k, kr.first, kr.last) }
                if (idx.isEmpty()) continue
                // Boosted edge pilots (amplitude 2) included.
                val amp = TablesHamDrm.amplitudeGain(mode, kr, k)
                val vr = DoubleArray(idx.size); val vi = DoubleArray(idx.size)
                for ((j, s) in idx.withIndex()) {
                    val th = 2 * PI * mode.phaseGain(s % 15, k) / 1024
                    vr[j] = (cr[s][k] * cos(th) + ci[s][k] * sin(th)) / amp
                    vi[j] = (ci[s][k] * cos(th) - cr[s][k] * sin(th)) / amp
                }
                if (lissage > 0) {
                    // Local straight line through the pilots within ±lissage symbols
                    // (triangular weights): less noise than joining the nearest two.
                    var j0 = 0
                    for (s in 0 until n) {
                        while (j0 < idx.size && idx[j0] < s - lissage) j0++
                        var sw = 0.0; var st = 0.0; var stt = 0.0; var sr = 0.0; var si = 0.0; var str = 0.0; var sti = 0.0
                        var j = j0
                        while (j < idx.size && idx[j] <= s + lissage) {
                            val d = (idx[j] - s).toDouble()
                            val wgt = 1.0 - kotlin.math.abs(d) / (lissage + 1)
                            sw += wgt; st += wgt * d; stt += wgt * d * d
                            sr += wgt * vr[j]; si += wgt * vi[j]; str += wgt * d * vr[j]; sti += wgt * d * vi[j]
                            j++
                        }
                        val det = sw * stt - st * st
                        if (sw == 0.0) continue
                        if (det < 1e-9 * sw * sw) { hr[s][k] = (sr / sw).toFloat(); hi[s][k] = (si / sw).toFloat(); continue }
                        // Value of the fitted line at d = 0.
                        hr[s][k] = ((sr * stt - st * str) / det).toFloat()
                        hi[s][k] = ((si * stt - st * sti) / det).toFloat()
                    }
                } else {
                    var j = 0
                    for (s in 0 until n) {
                        while (j + 1 < idx.size && idx[j + 1] <= s) j++
                        if (s <= idx[0]) { hr[s][k] = vr[0].toFloat(); hi[s][k] = vi[0].toFloat(); continue }
                        if (j + 1 >= idx.size) { hr[s][k] = vr[j].toFloat(); hi[s][k] = vi[j].toFloat(); continue }
                        val f = (s - idx[j]).toDouble() / (idx[j + 1] - idx[j])
                        hr[s][k] = (vr[j] * (1 - f) + vr[j + 1] * f).toFloat()
                        hi[s][k] = (vi[j] * (1 - f) + vi[j + 1] * f).toFloat()
                    }
                }
            }
            // Noise on each pilot column: what the pilots leave around the smoothed
            // channel, averaged over ±BRUIT_SYMBOLES (only with smoothing: a line
            // through two pilots leaves nothing).
            if (lissage > 0 && ponderationBruit) for (k in colonnes) {
                val idx = (0 until n).filter { mode.estGain(it % 15, k, kr.first, kr.last) }
                if (idx.isEmpty()) continue
                val amp = TablesHamDrm.amplitudeGain(mode, kr, k)
                val r = DoubleArray(idx.size) { j ->
                    val s = idx[j]
                    val th = 2 * PI * mode.phaseGain(s % 15, k) / 1024
                    val pr = (cr[s][k] * cos(th) + ci[s][k] * sin(th)) / amp - hr[s][k]
                    val pi = (ci[s][k] * cos(th) - cr[s][k] * sin(th)) / amp - hi[s][k]
                    pr * pr + pi * pi
                }
                val cum = DoubleArray(idx.size + 1); for (j in idx.indices) cum[j + 1] = cum[j] + r[j]
                var a = 0; var b = 0
                for (s in 0 until n) {
                    while (a < idx.size && idx[a] < s - BRUIT_SYMBOLES) a++
                    while (b < idx.size && idx[b] <= s + BRUIT_SYMBOLES) b++
                    nz[s][k] = if (b > a) ((cum[b] - cum[a]) / (b - a)).toFloat() + 1e-12f else 1f
                }
            } else for (s in 0 until n) nz[s].fill(1f)
            // Frequency interpolation between pilot columns.
            for (s in 0 until n) {
                var j = 0
                for (k in kr) {
                    while (j + 1 < colonnes.size && colonnes[j + 1] <= k) j++
                    if (k in colonnes) continue
                    val a = colonnes[j]
                    val b = if (j + 1 < colonnes.size) colonnes[j + 1] else a
                    val f = if (b == a) 0.0 else (k - a).toDouble() / (b - a)
                    hr[s][k] = (hr[s][a] * (1 - f) + hr[s][b] * f).toFloat()
                    hi[s][k] = (hi[s][a] * (1 - f) + hi[s][b] * f).toFloat()
                    nz[s][k] = (nz[s][a] * (1 - f) + nz[s][b] * f).toFloat()
                }
            }
        }

        /** Equalised cell (re, im) and its reliability |H|²/noise, normalised by the mean. */
        private var moyH2 = -1.0
        fun egalise(s: Int, k: Int): FloatArray {
            if (moyH2 < 0) {
                var sum = 0.0; var cnt = 0
                for (t in 0 until n) for (q in kr) { sum += (hr[t][q] * hr[t][q] + hi[t][q] * hi[t][q]) / nz[t][q]; cnt++ }
                moyH2 = sum / cnt + 1e-20
            }
            val h2 = hr[s][k] * hr[s][k] + hi[s][k] * hi[s][k] + 1e-20f
            val er = (cr[s][k] * hr[s][k] + ci[s][k] * hi[s][k]) / h2
            val ei = (ci[s][k] * hr[s][k] - cr[s][k] * hi[s][k]) / h2
            return floatArrayOf(er, ei, (h2 / nz[s][k] / moyH2).toFloat())
        }
    }

}

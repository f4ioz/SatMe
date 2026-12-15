/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.cw.skimmer.ReglagesSkimmer
import fr.f4ioz.satcombo.cw.skimmer.SkimmerCw
import fr.f4ioz.satcombo.domain.TypeEmissionQo100
import fr.f4ioz.satcombo.plateforme.StockageMemoire
import fr.f4ioz.satcombo.sdr.Dsp
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The CW skimmer on QO-100's CW segment: every CW signal between 10 489,505
 * and 10 489,540 MHz decoded at once by the common skimmer engine
 * ([SkimmerCw]: its note tracking, its speed, its vote over several readings,
 * its callsign validation by shape and prefix — the engine TellusMe uses too).
 *
 * Here only the front end: the receiver's raw IQ (a copy, as for the signal
 * analysis) moved down around the segment's middle and brought to 66.15 kHz
 * (a 4-sample average, then a 4× low-pass FIR), on its own low-priority
 * thread; the engine works on its own thread too. Nothing on the receiver's
 * audio path, and off unless « Décoder tout le transpondeur » is on and a page
 * looks. The traces allowed follow the machine's cores (the engine trims them
 * further when its load climbs). Receive only.
 */
class SkimmerQo100Pc(private val sdr: SdrPc, private val horloge: () -> Long = System::currentTimeMillis,
                     coeurs: Int = Runtime.getRuntime().availableProcessors()) {

    /** On while « Décoder tout le transpondeur » is (set by the server). */
    @Volatile var actif = false
        set(v) { field = v; if (!v) file.clear() }

    /** Traces at most: a Pi or a small PC follow fewer stations. */
    val maxTraces = when { coeurs <= 2 -> 4; coeurs <= 4 -> 8; else -> 16 }

    // Its own settings (classic decoder, no neural network: light enough for a Pi), not the CW tab's.
    private val reglages = ReglagesSkimmer(StockageMemoire()) { maxTraces }
    val moteur = SkimmerCw(reglages, horloge = horloge, actif = { actif }, segmentsCw = { listOf(BAS_HZ to HAUT_HZ) })

    private class Bloc(val b8: ByteArray?, val b16: ShortArray?, val n: Int, val pll: Long)
    private val file = ArrayBlockingQueue<Bloc>(64)
    @Volatile private var fil: Thread? = null
    @Volatile var perdus = 0L; private set
    @Volatile var chargeFrontal = 0.0; private set

    init {
        val avant = sdr.iqQo100
        sdr.iqQo100 = { b8, b16, n, pll -> avant?.invoke(b8, b16, n, pll); recoit(b8, b16, n, pll) }
    }

    private fun recoit(b8: ByteArray?, b16: ShortArray?, n: Int, pll: Long) {
        if (!actif || n <= 0 || !moteur.enService()) return
        if (!file.offer(Bloc(b8?.copyOf(n), b16?.copyOf(n), n, pll))) perdus++
        if (fil?.isAlive != true) synchronized(this) {
            if (fil?.isAlive != true) fil = Thread({ boucle() }, "satme-skimmer-qo100").apply { isDaemon = true; priority = Thread.MIN_PRIORITY; start() }
        }
    }

    private val frontal = Frontal()

    private fun boucle() {
        var ns = 0L; var debut = horloge()
        while (actif) {
            val b = file.poll(500, TimeUnit.MILLISECONDS) ?: continue
            val t0 = System.nanoTime()
            val (centre, sens) = sdr.axeQo100(b.pll)
            frontal.pousse(b.b8, b.b16, b.n, centre, sens < 0)
            frontal.prend()?.let { (iq, n) -> moteur.recoit(iq, n, MILIEU_HZ, DEBIT_2) }
            ns += System.nanoTime() - t0
            val t = horloge()
            if (t - debut >= 5_000L) { chargeFrontal = ns / 1e6 / (t - debut); ns = 0; debut = t }
        }
        fil = null
    }

    /**
     * The front end: raw IQ at the receiver's rate (its axis: [centre] the
     * sky at the PLL, [miroir] behind an inverting converter) moved down so
     * that [MILIEU_HZ] falls at zero, averaged by 4, then low-passed (48-tap
     * Blackman sinc at 30 kHz) and decimated by 4: 66.15 kHz complex.
     */
    class Frontal {
        private var phR = 1.0; private var phI = 0.0
        private var pasR = 1.0; private var pasI = 0.0
        private var centreVu = Double.NaN
        private var accR = 0.0; private var accI = 0.0; private var nAcc = 0
        private val taps = fir(48, 30_000.0 / DEBIT_1)
        private val histR = DoubleArray(taps.size); private val histI = DoubleArray(taps.size)
        private var pos = 0; private var phase2 = 0
        private var sortie = FloatArray(4096); private var nSortie = 0

        /** [n] values (I, Q pairs: [b8] unsigned, or [b16] signed). */
        fun pousse(b8: ByteArray?, b16: ShortArray?, n: Int, centre: Double, miroir: Boolean) {
            if (centre != centreVu) {
                centreVu = centre
                val w = -2 * PI * (MILIEU_HZ - centre) / Dsp.RTL_RATE
                pasR = cos(w); pasI = sin(w)
            }
            for (k in 0 until n / 2) {
                val i: Double; var q: Double
                if (b16 != null) { i = b16[2 * k] * 256.0; q = b16[2 * k + 1] * 256.0 }
                else { i = ((b8!![2 * k].toInt() and 0xff) - 127.5) * 65_536.0; q = ((b8[2 * k + 1].toInt() and 0xff) - 127.5) * 65_536.0 }
                if (miroir) q = -q
                val r = i * phR - q * phI; val im = i * phI + q * phR
                val nr = phR * pasR - phI * pasI; phI = phR * pasI + phI * pasR; phR = nr
                accR += r; accI += im
                if (++nAcc < 4) continue
                filtre(accR / 4, accI / 4); accR = 0.0; accI = 0.0; nAcc = 0
            }
            // The phasor's length kept at one.
            val l = sqrt(phR * phR + phI * phI); phR /= l; phI /= l
        }

        private fun filtre(r: Double, i: Double) {
            histR[pos] = r; histI[pos] = i
            pos = (pos + 1) % taps.size
            if (++phase2 < 4) return
            phase2 = 0
            var sr = 0.0; var si = 0.0
            var j = pos
            for (c in taps) { sr += c * histR[j]; si += c * histI[j]; j = (j + 1) % taps.size }
            if (nSortie + 2 > sortie.size) sortie = sortie.copyOf(sortie.size * 2)
            sortie[nSortie++] = sr.toFloat(); sortie[nSortie++] = si.toFloat()
        }

        /** What came out since the last time (interleaved I, Q; complex count), or null. */
        fun prend(): Pair<FloatArray, Int>? {
            if (nSortie == 0) return null
            val r = sortie.copyOf(nSortie) to nSortie / 2
            nSortie = 0
            return r
        }
    }

    /**
     * What the skimmer read, for the labels and the « Spots CW » list: each
     * validated station at its trace's frequency (sky Hz, the receiver's
     * frame), its call, its speed and the last line read.
     */
    fun lu(): Pair<List<TypeEmissionQo100.Decode>, JSONArray> {
        if (!actif) return emptyList<TypeEmissionQo100.Decode>() to JSONArray()
        val j = moteur.json()
        val t = horloge()
        val traces = j.optJSONArray("traces") ?: JSONArray()
        val lignes = HashMap<Int, String>()
        for (k in 0 until traces.length()) traces.optJSONObject(k)?.let { lignes[it.optInt("id")] = it.optString("txt").trim() }
        val decodes = ArrayList<TypeEmissionQo100.Decode>()
        val spots = JSONArray()
        val st = j.optJSONArray("stations") ?: JSONArray()
        for (k in 0 until st.length()) {
            val s = st.optJSONObject(k) ?: continue
            if (s.optString("statut") != "VALIDE" || t - s.optLong("vu") > 120_000L) continue
            val ligne = lignes[s.optInt("trace", -1)].orEmpty().takeLast(60)
            decodes += TypeEmissionQo100.Decode(s.optLong("hz"), TypeEmissionQo100.Genre.CW, ligne.ifEmpty { s.optString("call") }, s.optLong("vu"),
                s.optString("call"), wpm = s.optInt("wpm"))
            spots.put(JSONObject().put("call", s.optString("call")).put("hz", s.optLong("hz")).put("wpm", s.optInt("wpm")).put("snr", s.optInt("snr"))
                .put("vu", s.optLong("vu")).put("cq", s.optBoolean("cq")).put("pays", s.optString("pays")).put("ligne", ligne))
        }
        return decodes to spots
    }

    fun json(): JSONObject = JSONObject().put("actif", actif).put("traces", moteur.traces().size).put("maxTraces", maxTraces)
        .put("charge", Math.round(moteur.chargePct * 10) / 10.0).put("frontal", Math.round(chargeFrontal * 1000) / 10.0).put("perdus", perdus)

    companion object {
        /** QO-100's CW segment (sky Hz). */
        const val BAS_HZ = 10_489_505_000L
        const val HAUT_HZ = 10_489_540_000L
        const val MILIEU_HZ = (BAS_HZ + HAUT_HZ) / 2
        const val DEBIT_1 = Dsp.RTL_RATE / 4.0
        const val DEBIT_2 = Dsp.RTL_RATE / 16

        /** A windowed-sinc low-pass of [n] taps, cut at [fc] (share of the rate), its gain one. */
        fun fir(n: Int, fc: Double): DoubleArray {
            val h = DoubleArray(n) { k ->
                val x = k - (n - 1) / 2.0
                val s = if (x == 0.0) 2 * fc else sin(2 * PI * fc * x) / (PI * x)
                s * (0.42 - 0.5 * cos(2 * PI * k / (n - 1)) + 0.08 * cos(4 * PI * k / (n - 1)))
            }
            val g = h.sum()
            return DoubleArray(n) { h[it] / g }
        }
    }
}


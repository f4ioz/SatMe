/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.cw.skimmer

import fr.f4ioz.satcombo.sdr.Fft
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min

/**
 * **The CW test bench on real recordings** (and, beside them, on long made-up scenes): the skimmer's decoders — fast,
 * fine, neural greedy, neural beam — read a clip through the same channel as a trace (the shared FFT, the narrow
 * channel, the decoders' own frames), and what they wrote is held against a reference text: the character error rate,
 * the word error rate, and the callsigns (found as written / false ones made).
 *
 * The real clips are not in the repository (they are other people's QSOs heard through a satellite): they live in
 * `BANC_CW_DIR` (`~/.satme/banc-cw` by default) and are listed, with their reference and where they were cut from, in
 * `banc/manifeste.json` (tools/banc-cw/banc_cw.py `extrait` makes them again from the recordings). Without them the
 * real part is skipped; the made-up part always runs.
 */
object BancCw {
    const val FS = 6000
    val DECODEURS = listOf("rapide", "fin", "neuronal glouton", "neuronal faisceau")

    class Clip(val id: String, val iq: FloatArray, val hz: Double, val ref: String?, val appels: List<String>, val source: String)

    /** One clip's four texts, and the neural reader's pending text. */
    class Lecture(val textes: List<String>, val valides: List<Set<String>> = emptyList())

    fun dossier(): File = File(System.getenv("BANC_CW_DIR") ?: (System.getProperty("user.home") + "/.satme/banc-cw"))

    fun normalise(s: String): String = s.uppercase().replace(Regex("\\s+"), " ").trim()

    // ------------------------------------------------------------------ the real clips

    /** The manifest's clips whose audio is there. */
    fun clipsReels(): List<Clip> {
        val m = JSONObject(BancCw::class.java.getResourceAsStream("/fr/f4ioz/satcombo/cw/skimmer/banc/manifeste.json")!!.reader().readText())
        val a = m.getJSONArray("clips")
        val r = ArrayList<Clip>()
        for (i in 0 until a.length()) {
            val c = a.getJSONObject(i)
            val f = File(dossier(), c.getString("wav")).takeIf { it.isFile } ?: continue
            val x = lisWav(f)
            r += Clip(c.getString("id"), analytique(x), c.getDouble("hz"), if (c.isNull("ref")) null else c.getString("ref"),
                c.optJSONArray("appels")?.let { l -> (0 until l.length()).map { l.getString(it) } } ?: emptyList(), c.optString("source"))
        }
        return r
    }

    /** A mono 16-bit WAV at [FS]: its samples, scaled to about unit noise. */
    fun lisWav(f: File): FloatArray {
        val b = ByteBuffer.wrap(f.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        // The data chunk.
        var p = 12
        while (p + 8 <= b.limit()) {
            val id = String(ByteArray(4) { b.get(p + it) }); val n = b.getInt(p + 4)
            if (id == "fmt ") require(b.getInt(p + 12) == FS) { "${f.name} : ${b.getInt(p + 12)} Hz, attendu $FS" }
            if (id == "data") {
                val k = min(n, b.limit() - p - 8) / 2
                val x = FloatArray(k) { b.getShort(p + 8 + 2 * it).toFloat() }
                val sd = Math.sqrt(x.sumOf { (it * it).toDouble() } / max(1, k)).toFloat().coerceAtLeast(1f)
                for (i in x.indices) x[i] /= sd
                return x
            }
            p += 8 + n + (n and 1)
        }
        error("${f.name} : pas de données")
    }

    /** The real part of [iq] (I, Q interleaved) as a mono 16-bit WAV at [FS]. */
    fun ecritWav(f: File, iq: FloatArray) {
        val n = iq.size / 2
        val sd = Math.sqrt((0 until n).sumOf { (iq[2 * it] * iq[2 * it]).toDouble() } / max(1, n)).coerceAtLeast(1e-9)
        val b = ByteBuffer.allocate(44 + 2 * n).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(36 + 2 * n).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(FS).putInt(FS * 2).putShort(2).putShort(16)
        b.put("data".toByteArray()).putInt(2 * n)
        for (i in 0 until n) b.putShort((iq[2 * i] / (6 * sd) * 32767).toInt().coerceIn(-32768, 32767).toShort())
        f.writeBytes(b.array())
    }

    /** The analytic signal of a real one (I, Q interleaved): its tone stands at +f Hz, where the channeliser looks. */
    fun analytique(x: FloatArray): FloatArray {
        var n = 1; while (n < x.size) n *= 2
        val re = DoubleArray(n); val im = DoubleArray(n)
        for (i in x.indices) re[i] = x[i].toDouble()
        Fft.transform(re, im)
        for (k in 1 until n / 2) { re[k] *= 2.0; im[k] *= 2.0 }
        for (k in n / 2 + 1 until n) { re[k] = 0.0; im[k] = 0.0 }
        // The inverse by conjugation.
        for (k in 0 until n) im[k] = -im[k]
        Fft.transform(re, im)
        val r = FloatArray(2 * x.size)
        for (i in x.indices) { r[2 * i] = (re[i] / n).toFloat(); r[2 * i + 1] = (-im[i] / n).toFloat() }
        return r
    }

    // ------------------------------------------------------------------ the readers

    /**
     * How the bench follows the note: « suivi » the skimmer's [SuiviNoteCw] (the default), « ancien » the old follower
     * (the peak within ±3 bins, a tenth of the way each time, silences included); « +fin » adds the channel's fine
     * tuning ([SuiviNoteCw.Decaleur]) for the fast and fine decoders (as the skimmer does), « +finneur » for the
     * network too. `BANC_CW_SUIVI` sets it.
     */
    private val TRACE = System.getenv("BANC_CW_TRACE") == "1"
    var modeSuivi: String = System.getenv("BANC_CW_SUIVI") ?: "suivi+fin"

    /** One trace's note followed on [c]'s blocks as [modeSuivi] says, and its channel cut there. */
    class Suiveur(hz: Double, private val c: CanaliseurCw, mode: String = modeSuivi) {
        private val ancien = mode.startsWith("ancien")
        private val fin = mode.contains("+fin")
        private val finNeur = mode.contains("+finneur")
        /** The channel for the fast and fine decoders (turned with « +fin »); [bloc]'s buffer is the network's. */
        val classique = FloatArray(CanaliseurCw.N_CANAL)
        var hz = hz; private set
        private var blocs = 0
        private val court = FloatArray(c.n)
        // The skimmer's levels (linear) and noise floor, the same running median as SkimmerCw's.
        private val courtLin = FloatArray(c.n); private val plancher = FloatArray(c.n)
        // « -v<Hz/s> »: the window widened that fast during silences.
        private val suivi = SuiviNoteCw(hz, c.binHz, vitesseHzS = Regex("-v(\\d+)").find(mode)?.groupValues?.get(1)?.toDouble() ?: SuiviNoteCw.VITESSE_HZ_S)
        private val decaleur = SuiviNoteCw.Decaleur()

        /** The block just transformed: the note followed, its channel ([CanaliseurCw.N_CANAL] / 2 samples) into [buf]. */
        fun bloc(buf: FloatArray) {
            blocs++
            val s = c.spectreDb
            if (!ancien) {
                for (k in 0 until c.n) {
                    val p = Math.pow(10.0, s[k] / 10.0).toFloat()
                    courtLin[k] = if (blocs == 1) p else 0.6f * courtLin[k] + 0.4f * p
                    plancher[k] = when {
                        blocs <= 24 -> (plancher[k] * (blocs - 1) + courtLin[k]) / blocs
                        courtLin[k] < plancher[k] -> plancher[k] * 0.97f
                        courtLin[k] < 4f * plancher[k] -> plancher[k] * 1.01f
                        else -> plancher[k] * 1.0005f
                    }
                }
                if (blocs % 4 == 0 && blocs > 20) {
                    val vu = suivi.regarde((blocs * 21.333).toLong(), courtLin, plancher, 0.0)
                    if (TRACE) {
                        val k0 = c.n / 2 + Math.round(suivi.hz / c.binHz).toInt()
                        val r = (k0 - 3..k0 + 3).joinToString(" ") { k -> "%.0f".format(10 * Math.log10((courtLin[k] / plancher[k]).toDouble())) }
                        println("SUIVI %6.2f s %7.1f Hz niv %5.1f %s [%s]".format(blocs * 0.021333, suivi.hz, suivi.niveauDb, if (vu) "vu" else "", r))
                    }
                }
                hz = suivi.hz
            } else {
                for (k in 0 until c.n) court[k] = if (blocs == 1) s[k] else 0.6f * court[k] + 0.4f * s[k]
                if (blocs % 4 == 0) {
                    val k0 = c.n / 2 + Math.round(hz / c.binHz).toInt()
                    var kb = k0
                    for (k in k0 - 3..k0 + 3) if (court[k] > court[kb]) kb = k
                    if (kb in 1 until c.n - 1) {
                        val y0 = court[kb - 1]; val y1 = court[kb]; val y2 = court[kb + 1]
                        val den = 2f * (y0 - 2 * y1 + y2)
                        val d = if (den == 0f) 0f else ((y0 - y2) / den).coerceIn(-0.5f, 0.5f)
                        hz += 0.1 * ((kb - c.n / 2 + d) * c.binHz - hz)
                    }
                }
            }
            c.canal(c.bin(hz), buf)
            System.arraycopy(buf, 0, classique, 0, CanaliseurCw.N_CANAL)
            if (fin) decaleur.decale(classique, CanaliseurCw.N_CANAL / 2, SuiviNoteCw.Decaleur.reste(hz, c.binHz))
            if (finNeur) System.arraycopy(classique, 0, buf, 0, CanaliseurCw.N_CANAL)
        }
    }

    /** The four texts of one trace on [iq] (at [FS]), the tone first at [hz] and then followed as the skimmer does ([Suiveur]). */
    fun lis(iq: FloatArray, hz: Double, modele: ModeleCw, faisceau: Boolean = true, config: (DecodeurNeuronal) -> Unit = {}): Lecture {
        val sbR = StringBuilder(); val sbF = StringBuilder(); val sbN = StringBuilder(); val sbB = StringBuilder()
        // What the skimmer's call check would believe of each reader's text (two readings that agree, a real prefix).
        val verif = List(4) { ValidationIndicatifs().Trace() }
        var msCar = 0L
        val rapide = DecodeurRapide({ c, k -> sbR.append(c); verif[0].caractere(c, k, msCar) }, 20.0)
        val canal = CanalCw()
        val neur = DecodeurNeuronal(modele, { c, k -> sbB.append(c); verif[3].caractere(c, k, msCar) }, { c, k -> sbN.append(c); verif[2].caractere(c, k, msCar) }).also { it.faisceau = if (faisceau) FaisceauCtc() else null; config(it) }
        val c = CanaliseurCw(FS)
        val buf = FloatArray(CanaliseurCw.N_CANAL)
        val suiveur = Suiveur(hz, c)
        var blocs = 0
        val trames = ArrayList<Float>()
        var point = 0.0
        c.echantillons(iq, iq.size / 2) {
            blocs++; msCar = (blocs * 21.3).toLong()
            suiveur.bloc(buf)
            canal.echantillons(suiveur.classique, 0, CanaliseurCw.N_CANAL / 2) { p -> rapide.trame(p); trames += p; if (point == 0.0 && rapide.fiable) point = rapide.pointTrames }
            canal.suisPoint(rapide.pointTrames, rapide.verrouille)
            neur.echantillons(buf, 0, CanaliseurCw.N_CANAL / 2)
            while (true) { val f = neur.fenetre() ?: break; val p = neur.lis(f); neur.applique(f, p) }
        }
        neur.fenetre(true)?.let { val p = neur.lis(it); neur.applique(it, p) }
        val h = trames.toFloatArray()
        val fine = DecodeurFin({ c2, k2 -> sbF.append(c2); verif[1].caractere(c2, k2, msCar) }, DecodeurFin.choisisPoint(h, indice = point.takeIf { it > 0 }))
        fine.amorce(h)
        for (p in trames) fine.trame(p)
        fine.purge()
        for (v in verif) v.finMot(msCar + 10_000)
        val valides = verif.map { v -> v.seules().filter { v.statut(it) == ValidationIndicatifs.Statut.VALIDE }.map { it.indicatif }.toSet() }
        return Lecture(listOf(sbR.toString(), sbF.toString(), sbN.toString(), sbB.toString()), valides)
    }

    // ------------------------------------------------------------------ the measures

    fun distance(a: List<String>, b: List<String>): Int {
        var d = IntArray(b.size + 1) { it }
        for (i in 1..a.size) {
            val n = IntArray(b.size + 1); n[0] = i
            for (j in 1..b.size) n[j] = minOf(d[j] + 1, n[j - 1] + 1, d[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            d = n
        }
        return d[b.size]
    }

    class Mesure(var carErr: Int = 0, var car: Int = 0, var motErr: Int = 0, var mots: Int = 0, var appelsOk: Int = 0, var appels: Int = 0, var faux: Int = 0, var valOk: Int = 0, var valFaux: Int = 0) {
        fun cer() = if (car == 0) 0.0 else carErr.toDouble() / car
        fun wer() = if (mots == 0) 0.0 else motErr.toDouble() / mots
        fun json(): JSONObject = JSONObject().put("cer", cer()).put("wer", wer()).put("carErr", carErr).put("car", car).put("motErr", motErr).put("mots", mots)
            .put("appelsTrouves", appelsOk).put("appels", appels).put("faux", faux).put("valides", valOk).put("fauxValides", valFaux)
        fun ajoute(o: Mesure) { carErr += o.carErr; car += o.car; motErr += o.motErr; mots += o.mots; appelsOk += o.appelsOk; appels += o.appels; faux += o.faux; valOk += o.valOk; valFaux += o.valFaux }
    }

    /** Every call a made-up scene may use (a call-shaped word outside the scene's own is not a false one when it is one of these only if the scene says it). */
    private val TOUS: Set<String> = emptySet()

    fun mesure(hyp: String, ref: String?, appels: List<String>, valides: Set<String>? = null): Mesure {
        val m = Mesure()
        val h = normalise(hyp)
        if (ref != null) {
            val r = normalise(ref)
            m.carErr = distance(r.map { it.toString() }, h.map { it.toString() }); m.car = r.length
            val rm = r.split(' '); m.motErr = distance(rm, h.split(' ').filter { it.isNotEmpty() }); m.mots = rm.size
        }
        val mots = h.split(' ').toSet()
        m.appels = appels.size; m.appelsOk = appels.count { it in mots }
        m.faux = mots.count { ValidationIndicatifs.forme(it) && it !in appels && it !in TOUS }
        if (valides != null) { m.valOk = appels.count { it in valides }; m.valFaux = valides.count { it !in appels } }
        return m
    }

    /** Everything on [clips]: per clip and per reader the texts and the measures, the totals, as JSON. */
    fun passe(clips: List<Clip>, modele: ModeleCw, titre: String, config: (DecodeurNeuronal) -> Unit = {}): JSONObject {
        val tot = DECODEURS.map { Mesure() }
        val cl = JSONObject()
        for (c in clips) {
            val l = lis(c.iq, c.hz, modele, config = config)
            val o = JSONObject().put("ref", c.ref ?: JSONObject.NULL).put("source", c.source)
            for ((k, n) in DECODEURS.withIndex()) {
                val m = mesure(l.textes[k], c.ref, c.appels, l.valides.getOrNull(k)); tot[k].ajoute(m)
                o.put(n, normalise(l.textes[k])); o.put("mesure $n", m.json())
            }
            cl.put(c.id, o)
        }
        val t = JSONObject(); for ((k, n) in DECODEURS.withIndex()) t.put(n, tot[k].json())
        return JSONObject().put("titre", titre).put("decodeurs", JSONArray(DECODEURS)).put("clips", cl).put("totaux", t)
    }

    // ------------------------------------------------------------------ the made-up long scenes

    private val APPELS = listOf("F4IOZ", "DL1ABC", "OK2ZC", "ES4RM", "K2MO", "G3XYZ", "I2ABC", "EA4XYZ", "SP5ABC", "PA3DEF", "F6DWG", "ON4ABC", "HB9XYZ", "OE1ABC")

    /** A long scene: a QSO, repeated for [dureeS], at [wpm], through QSB; [snr2500] in 2500 Hz. */
    fun scene(graine: Long, snr2500: Double, dureeS: Double = 60.0, qsb: Boolean = true): Clip {
        val a = java.util.Random(graine)
        val wpm = 18 + 10 * a.nextDouble()
        val synth = SyntheseCw(wpm, main = 0.08, graine = graine + 1)
        val el = ArrayList<Pair<Boolean, Double>>()
        val mots = ArrayList<String>()
        var t = 0.0
        while (t < dureeS * 1000) {
            val x = APPELS[a.nextInt(APPELS.size)]; val y = APPELS[a.nextInt(APPELS.size)]
            val phrase = when (a.nextInt(3)) { 0 -> "CQ CQ DE $x $x K"; 1 -> "$y DE $x UR 5NN 5NN K"; else -> "$x DE $y R TU 73 SK" }
            val e = synth.elements(phrase) + listOf(false to 7 * 1200.0 / wpm)
            el += e; t += e.sumOf { it.second }; mots += phrase.split(' ')
        }
        val env = SyntheseCw.enveloppe(el, FS, silenceAvantMs = 800.0, silenceApresMs = 3000.0)
        val iq = SyntheseCw.bande(env, FS, 700.0, snr2500, graine = graine + 2, qsbHz = if (qsb) 0.07 else 0.0, qsbDb = if (qsb) 9.0 else 0.0)
        // The audio the decoders read is real: the analytic signal's real part is what a receiver gives.
        return Clip("synth-${"%.0f".format(snr2500)}dB-$graine", iq, 700.0, mots.joinToString(" "), mots.filter { it in APPELS }.distinct(), "synthèse %.0f WPM".format(wpm))
    }

    fun scenes(): List<Clip> = listOf(-3.0, 0.0, 4.0).flatMap { s -> (0 until 2).map { i -> scene(4_100_000L + 100 * s.toLong() + 7 * i, s) } }
}

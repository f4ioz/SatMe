/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.cw.skimmer

import fr.f4ioz.satcombo.plateforme.StockageMemoire
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * **The trace-following bench**: a made-up span with five stations (a strong one, one in deep QSB, one that pauses
 * twenty seconds, a weak one, short bursts) and plain noise, read by the skimmer on a simulated clock; what the traces
 * did is counted — ghosts (traces on no station), cuts (several traces for one station), coverage while a station
 * speaks, delay to the first trace, zombies (traces kept while the station is silent). The settings of the fiche on
 * DeepCW's tracker (lock 12 dB / release 9 dB, confirmation 400 ms, kept 5 s) are tried against ours.
 */
class BancSuiviTest {
    private val debit = 12000
    private val duree = 150.0

    private class Station(val hz: Double, val snr: Double, val actifs: List<Pair<Double, Double>>, val qsbDb: Double = 0.0, val qsbHz: Double = 0.0, val wpm: Double = 22.0)

    private val stations = listOf(
        // SNR in 2500 Hz: a trace's bin (23 Hz) stands 20 dB higher; the detection asks 9 dB over the bin's noise.
        Station(600.0, 0.0, listOf(2.0 to 148.0)),
        Station(-1500.0, -3.0, listOf(2.0 to 148.0), qsbDb = 15.0, qsbHz = 0.08),
        Station(2200.0, -6.0, listOf(2.0 to 40.0, 60.0 to 148.0)),
        Station(-3000.0, -10.0, listOf(2.0 to 148.0), wpm = 18.0),
        Station(1000.0, -4.0, listOf(30.0 to 45.0, 95.0 to 105.0)))

    class Resultat(val nom: String, val fantomes: Int, val visibles: Int, val fantomesS: Double, val coupures: Int, val couverture: Double, val delai: Double, val zombiesS: Double)

    private fun signal(graine: Long): FloatArray {
        val n = (duree * debit).toInt()
        val x = FloatArray(2 * n)
        val a = java.util.Random(11 + graine)
        val sigma = Math.sqrt(debit / (2.0 * 2500.0))
        for (i in 0 until 2 * n) x[i] = (sigma * a.nextGaussian()).toFloat()
        for ((k, s) in stations.withIndex()) {
            val synth = SyntheseCw(s.wpm, main = 0.06, graine = 50L + k + 100 * graine)
            val el = ArrayList<Pair<Boolean, Double>>()
            val phrase = "CQ CQ DE F${k}ABC F${k}ABC K"
            for ((d0, d1) in s.actifs) {
                var t = d0
                // Overs, five seconds apart, inside the active spans.
                val e0 = el.size
                var fin = d0
                while (true) {
                    val e = synth.elements(phrase)
                    val ms = e.sumOf { it.second } / 1000
                    if (t + ms > d1) break
                    el += (false to (t - fin) * 1000) ; el += e; t += ms + 5.0; fin = t - 5.0
                    if (e0 < 0) break
                }
                el += (false to (duree - fin) * 1000 + 1000)
                // The spans are joined: each span is its own list, summed below.
                val env = SyntheseCw.enveloppe(el.drop(0).let { l -> listOf(false to d0 * 1000) + l.filterIndexed { i, _ -> i >= e0 } }, debit, frontsMs = 5.0)
                val amp = Math.pow(10.0, s.snr / 20.0)
                val w = 2 * PI * s.hz / debit
                for (i in 0 until minOf(n, env.size)) {
                    if (env[i] <= 0f) continue
                    val g = if (s.qsbHz > 0) Math.pow(10.0, -s.qsbDb / 20.0 * (0.5 - 0.5 * cos(2 * PI * s.qsbHz * i / debit))) else 1.0
                    val p = amp * env[i] * g
                    x[2 * i] += (p * cos(w * i)).toFloat(); x[2 * i + 1] += (p * sin(w * i)).toFloat()
                }
                el.clear()
            }
        }
        // Birdies: short keyed tones nobody sends (0.4 s, 24 of them) and clicks (0.1 s of broadband noise, every 6 s).
        val b = java.util.Random(77 + graine)
        repeat(24) {
            val t0 = 5 + b.nextDouble() * (duree - 10); val hz = (b.nextDouble() * 2 - 1) * 4800
            if (stations.none { abs(it.hz - hz) < 150 }) {
                val amp = Math.pow(10.0, -4.0 / 20.0)
                for (i in (t0 * debit).toInt() until ((t0 + 0.4) * debit).toInt()) { x[2 * i] += (amp * cos(2 * PI * hz * i / debit)).toFloat(); x[2 * i + 1] += (amp * sin(2 * PI * hz * i / debit)).toFloat() }
            }
        }
        var tc = 6.0
        while (tc < duree - 1) { for (i in (tc * debit).toInt() until ((tc + 0.1) * debit).toInt()) { x[2 * i] += (4 * sigma * b.nextGaussian()).toFloat(); x[2 * i + 1] += (4 * sigma * b.nextGaussian()).toFloat() }; tc += 6 }
        return x
    }

    private fun joue(nom: String, suivi: ReglagesSuivi, x: FloatArray): Resultat {
        var ms = 0L
        val sk = SkimmerCw(ReglagesSkimmer(StockageMemoire()), horloge = { ms }, fil = false, suivi = suivi)
        val bloc = 256
        val pas = bloc * 1000.0 / debit
        val centre = 14_050_000L
        // Per trace id: the stations it covered, its first and last instants.
        class Vie(var premier: Double, var dernier: Double, val stations: MutableSet<Int> = HashSet(), var visible: Boolean = false)
        val vies = HashMap<Int, Vie>()
        val couverts = IntArray(stations.size); val actifsN = IntArray(stations.size)
        val premier = DoubleArray(stations.size) { Double.NaN }
        var zombies = 0.0
        val buf = FloatArray(2 * bloc)
        var i = 0; var tPrec = 0.0
        while ((i + bloc) * 2 <= x.size) {
            System.arraycopy(x, 2 * i, buf, 0, 2 * bloc)
            ms = (i * 1000.0 / debit).toLong()
            sk.traite(buf, bloc, centre, debit)
            i += bloc
            val t = i.toDouble() / debit
            if (t - tPrec >= 0.5) {
                tPrec = t
                for (tr in sk.traces()) {
                    val v = vies.getOrPut(tr.id) { Vie(t, t) }; v.dernier = t; if (!tr.bruit) v.visible = true
                    for ((k, s) in stations.withIndex()) if (abs((tr.hz - centre) - s.hz) < 60) v.stations += k
                }
                for ((k, s) in stations.withIndex()) {
                    val vue = sk.traces().any { abs((it.hz - centre) - s.hz) < 60 }
                    val actif = s.actifs.any { t >= it.first && t <= it.second }
                    if (actif) { actifsN[k]++; if (vue) { couverts[k]++; if (premier[k].isNaN()) premier[k] = t - s.actifs.first { t >= it.first && t <= it.second }.first } }
                    else if (vue && t > s.actifs.first().first) zombies += 0.5
                }
            }
        }
        val fant = vies.values.filter { it.stations.isEmpty() }
        val coupures = stations.indices.sumOf { k -> maxOf(0, vies.values.count { k in it.stations } - 1) }
        val delais = premier.filter { !it.isNaN() }
        return Resultat(nom, fant.size, fant.count { it.visible }, fant.sumOf { it.dernier - it.premier + 0.5 }, coupures, couverts.sum().toDouble() / actifsN.sum().coerceAtLeast(1), delais.average(), zombies)
    }

    @Test fun suivi_des_traces() {
        val signaux = (0L until 3L).map { signal(it) }
        val variantes = listOf(
            "actuel : 9 dB / 9 dB, 3 confirmations, tenue 25 s (les marques prolongent)" to ReglagesSuivi(),
            "fiche : verrou 12 dB, relâche 9 dB" to ReglagesSuivi(verrouDb = 12, relacheDb = 9),
            "fiche complète : 12 / 9, 5 confirmations (400 ms), tenue 5 s" to ReglagesSuivi(verrouDb = 12, relacheDb = 9, confirmations = 5, oubliMs = 5000),
            "tenue 5 s seule" to ReglagesSuivi(oubliMs = 5000),
            "5 confirmations (400 ms) seules" to ReglagesSuivi(confirmations = 5),
            "niveau seul (les marques ne prolongent pas), tenue 25 s" to ReglagesSuivi(marquesProlongent = false),
            "niveau seul, tenue 15 s" to ReglagesSuivi(marquesProlongent = false, oubliMs = 15_000),
            "niveau seul, tenue 10 s" to ReglagesSuivi(marquesProlongent = false, oubliMs = 10_000),
            "niveau seul, tenue 5 s" to ReglagesSuivi(marquesProlongent = false, oubliMs = 5_000))
        println("SUIVI 5 stations, ${duree.toInt()} s, ${signaux.size} tirages : fantômes (traces sur aucune station, secondes de vie) ; coupures (traces en plus par station) ; couverture pendant la parole ; délai moyen ; zombies (s)")
        var ok = false
        for ((nom, v) in variantes) {
            val r = signaux.map { joue(nom, v, it) }
            println("SUIVI %-62s fantômes %4.1f (%6.1f s)  coupures %4.1f  couverture %5.1f %%  délai %4.1f s  zombies %5.1f s   [fantômes s par tirage : %s]".format(nom,
                r.map { it.fantomes }.average(), r.map { it.fantomesS }.average(), r.map { it.coupures }.average(), 100 * r.map { it.couverture }.average(), r.map { it.delai }.average(), r.map { it.zombiesS }.average(),
                r.joinToString(" ") { "%.0f".format(it.fantomesS) }))
            if (nom.startsWith("actuel")) ok = r.all { it.couverture > 0.5 }
        }
        assertTrue("le suivi actuel doit couvrir plus de la moitié du temps de parole", ok)
    }
}

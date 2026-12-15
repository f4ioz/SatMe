/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.cw.skimmer

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * A trace's decoder: fed with the trace's power, one value every
 * [CanalCw.TRAME_MS] ms ([trame]); gives characters with how sure it is
 * (0..1) as they come. The skimmer runs a [DecodeurRapide] on every trace
 * and a [DecodeurFin] on the one the operator looks at. Another decoder
 * only has to take the same frames and give the same characters; the
 * neural stage ([DecodeurNeuronal]) reads the trace's channel itself (a
 * narrow spectrogram, [TraitsCw]) and gives the same characters.
 */
interface DecodeurCwTrace {
    /** One frame: the mean power over [CanalCw.TRAME_MS] ms (any scale). */
    fun trame(p: Float)
    /** The speed it reads now (words per minute). */
    val wpm: Double
    fun vide()
}

/**
 * The first stage, for every trace: fast and adaptive, cheap enough for
 * dozens at once.
 *
 * - **Levels.** In dB (the channel's smoothing, [CanalCw]): the key-down and
 *   key-up levels are two running means (each frame updates the one it
 *   belongs to), started from the first quarter second's spread; the
 *   threshold sits between them (never lower than half the key-down
 *   amplitude, where the smoothing's ramps keep a mark's length) with a
 *   little hysteresis. Fading (QSB) is
 *   followed: with no mark for a while, the key-down level sinks back
 *   towards the noise. A mark whose top stays near the noise is a hiss
 *   peak, not a mark.
 * - **Speed.** Dots and dashes are two clusters of mark lengths (log
 *   scale): each mark updates its own; every few marks a two-means pass
 *   over the last ones (outliers set aside) puts both right again — a new
 *   station, a speed change, a hand's long dashes. The same for the gaps:
 *   inside a letter, between letters.
 * - **Glitches.** A change shorter than a quarter of a dot is merged into
 *   what surrounds it; a lone mark much shorter than a dot is dropped.
 * - **Confidence.** How clearly each element fell in its class, and how
 *   far the signal stands above the noise: a pale letter on the page.
 */
class DecodeurRapide(
    private val sortie: (String, Float) -> Unit,
    wpmInitial: Double = 20.0,
) : DecodeurCwTrace {
    private val trameMs = CanalCw.TRAME_MS

    // Levels (dB).
    /** The noise's mean power (linear) while the key is up, and the same in dB. */
    private var bruitLin = 0.0
    private var bruitDb = 0.0
    private var signalDb = 0.0
    private val depart = DoubleArray(64)
    private var nDepart = 0
    private var sansMarque = 0
    private var hautMarque = -1e9
    /** How high the marks of late stood above the noise (dB). */
    private var reference = 0.0

    // Timing (frames).
    private var point = 1200.0 / wpmInitial / trameMs
    private var trait = 3 * point
    private var espEl = point
    private var espLettre = 3 * point
    private val marques = DoubleArray(24)
    private var nMarques = 0
    private val espaces = DoubleArray(24)
    private var nEspaces = 0
    private var courtsDeSuite = 0

    // The keying as it is read.
    private var etat = false
    private var duree = 0
    private var dureeCandidat = 0
    private val symboles = StringBuilder()
    private var confiance = 1.0
    private var motFini = true

    /** For diagnostics: each mark and gap as it is classed. */
    var trace: ((String) -> Unit)? = null

    /** The key down now (after the glitch filter). */
    val marque: Boolean get() = etat
    /** The signal above the noise (dB), as the decoder sees it. */
    val ecartDb: Double get() = signalDb - bruitDb
    override val wpm: Double get() = 1200.0 / (unite() * trameMs)
    /** The dot (frames), for the channel's smoothing and the fine decoder's start. */
    val pointTrames: Double get() = unite()
    /** Marks read (for the tests and the detector: a steady carrier has none). */
    val marquesLues: Int get() = nMarques
    /** Locked on a sender: enough marks read for the speed to be trusted. */
    val verrouille: Boolean get() = nMarques >= 8
    /** Locked on a clear signal (its marks 15 dB over the noise): its speed may lead the fine decoder. */
    val fiable: Boolean get() = verrouille && reference >= 15.0

    /** A sender's fist (the « empreinte du poing »), from the decoder's own clusters. */
    data class Poing(val wpm: Double, val traitPoint: Double, val espacePoint: Double, val lettrePoint: Double, val poids: Double, val regularite: Double)

    /** The fist measured: dash/dot, gap/dot inside a letter, letter gap/dot, weight (%), regularity (1: a keyer). */
    fun poing(): Poing = Poing(wpm, trait / point, espEl / point, espLettre / point, 50.0 * (1 + (point - espEl) / (point + espEl)), regularite())

    private fun unite(): Double = ((point + trait / 3.0) / 2.0).coerceIn(3.0, 90.0)

    private fun regularite(): Double {
        val seuil = sqrt(point * trait)
        val l = (0 until min(nMarques, marques.size)).map { marques[it] }.filter { it < seuil && it > 0.4 * point }
        if (l.size < 4) return 1.0
        val m = l.average()
        val s = sqrt(l.sumOf { (it - m) * (it - m) } / l.size)
        return (1.0 - s / m).coerceIn(0.0, 1.0)
    }

    override fun vide() { symboles.setLength(0); motFini = true }

    override fun trame(p: Float) {
        // The channel's running mean is the smoothing ([CanalCw]): one more here would bias the lengths.
        val db = 10 * log10(p + 1e-30)
        // The first quarter second only measures: the noise from its low part, the key-down level from its top.
        if (nDepart < depart.size) {
            depart[nDepart++] = db
            if (nDepart < depart.size) return
            val t = depart.sortedArray()
            // An exponential's median is ln 2 of its mean: the noise's mean power from the median (a signal there only raises it).
            bruitLin = Math.pow(10.0, t[t.size / 2] / 10) / ln(2.0); bruitDb = 10 * log10(bruitLin)
            signalDb = max(bruitDb + 12.0, t[t.size - 2])
        }
        // Halfway in dB on a weak signal; on a strong one, half the key-down amplitude (−6 dB): the smoothing's
        // ramps then cross it at their middle, and a mark keeps its true length.
        val seuil = max(bruitDb + 0.5 * (signalDb - bruitDb), signalDb - 6.0)
        val hyst = min(1.5, 0.08 * (signalDb - bruitDb))
        val brut = if (etat) db > seuil - hyst else db > seuil + hyst
        if (brut) { signalDb += (db - signalDb) * 0.05; sansMarque = 0 }
        else {
            // The noise: not the frames of a faded signal (a mark that fell under the threshold in a fade would lift the noise and the
            // threshold with it); they teach only slowly, and only after two seconds without a mark (the noise itself has risen).
            if (p.toDouble() < BRUIT_HAUT * bruitLin) bruitLin += (p - bruitLin) * 0.015
            else if (sansMarque > 500) bruitLin += (min(p.toDouble(), 20 * bruitLin) - bruitLin) * 0.002
            bruitDb = 10 * log10(bruitLin + 1e-30); sansMarque++
        }
        // No mark for a while (longer than a word gap): the key-down level sinks (fading, 3 dB/s), never below the gate.
        // The longer the silence, the faster: a deep fade (20 dB in a second or two) must not leave the threshold up where the next mark
        // cannot reach it. The marks' reference follows the level down (a mark far below the marks of late is a hiss peak — unless the signal faded).
        val limite = max(700.0 / trameMs, 8 * unite())
        if (sansMarque > limite) {
            val s = (sansMarque - limite) * trameMs / 1000.0
            signalDb -= (3.0 + min(CHUTE_MAX_DB_S, CHUTE_DB_S2 * s)) * 0.001 * trameMs; reference -= 0.0005 * trameMs
        }
        if (signalDb < bruitDb + PORTE_DB) signalDb = bruitDb + PORTE_DB
        if (sansMarque > limite) reference = min(reference, max(PORTE_DB, signalDb - bruitDb) + 16.0 - PORTE_DB + 4.0)
        if (etat) hautMarque = max(hautMarque, db)
        // Glitch filter: a change counts once it lasted a quarter of a dot.
        val g = max(1, (unite() / 4).toInt())
        if (brut != etat) {
            dureeCandidat++
            if (dureeCandidat >= g) {
                finSegment(etat, duree)
                etat = brut; duree = dureeCandidat; dureeCandidat = 0
                if (etat) hautMarque = db
            }
        } else {
            if (dureeCandidat > 0) { duree += dureeCandidat; dureeCandidat = 0 }
            duree++
        }
        // A gap growing: a letter ends, then a word.
        if (!etat) enCours(duree)
    }

    private fun finSegment(marque: Boolean, d: Int) {
        if (marque) finMarque(d.toDouble())
        else if (d > 0) finEspace(d.toDouble())
    }

    private fun finMarque(l: Double) {
        trace?.invoke("M %.0f p=%.1f t=%.1f h=%.1f".format(l, point, trait, hautMarque - bruitDb))
        // A hiss peak: its top less than [PORTE_DB] over the noise's mean power (noise alone gets there once in e^10
        // samples), or far below the marks of late (a fade of more than 16 dB is lost).
        val haut = hautMarque - bruitDb
        val porte = max(PORTE_DB, reference - 16.0)
        if (haut < porte) return
        // Much shorter than a dot: a crackle — unless it stands well clear, or they keep coming (the sender is faster than thought).
        if (l < 0.45 * point && haut < porte + 4.0) {
            if (++courtsDeSuite < 3) return
        } else courtsDeSuite = 0
        reference = if (reference <= 0) haut else reference + (haut - reference) * 0.2
        marques[nMarques % marques.size] = l; nMarques++
        val seuil = sqrt(point * trait)
        val estTrait = l >= seuil
        // How clearly it fell on its side (1: at its cluster's centre).
        val m = abs(ln(l / seuil)) / (0.5 * ln(trait / point))
        confiance = min(confiance, m.coerceIn(0.0, 1.0))
        if (estTrait) trait += (l - trait) * 0.2 else point += (l - point) * 0.2
        if (nMarques % 4 == 0 || nMarques < 4) reclasseMarques()
        separe()
        symboles.append(if (estTrait) '-' else '.')
        if (symboles.length > 8) { symboles.setLength(0); confiance = 0.0 }
    }

    /** Dashes 2 to 5 dots: the two clusters kept apart around their geometric mean. */
    private fun separe() {
        if (trait < 2 * point) { val m = sqrt(point * trait); point = m / sqrt(2.0); trait = m * sqrt(2.0) }
        if (trait > 5 * point) { val m = sqrt(point * trait); point = m / sqrt(5.0); trait = m * sqrt(5.0) }
        point = point.coerceIn(3.0, 90.0); trait = trait.coerceIn(6.0, 400.0)
    }

    /** The last marks (outliers set aside) in two clusters; one cluster only: whichever it is nearer. */
    private fun reclasseMarques() {
        val l = (0 until min(nMarques, marques.size)).map { ln(marques[it]) }.sorted()
        if (l.size < 3) return
        val med = l[l.size / 2]
        val v = l.filter { abs(it - med) < ln(4.5) }
        if (v.size < 3) return
        val (a, b) = deuxMoyennes(v)
        if (b - a >= ln(1.8)) { point = exp(a); trait = exp(b) }
        else {
            // All alike (« EEEE », « TTTT », or the first marks): moves the nearer cluster to them.
            val c = (a + b) / 2
            if (abs(c - ln(point)) < abs(c - ln(trait))) point = exp(c) else trait = exp(c)
        }
    }

    private fun deuxMoyennes(v: List<Double>): Pair<Double, Double> {
        var a = v[(v.size * 0.2).toInt()]; var b = v[(v.size * 0.8).toInt().coerceAtMost(v.size - 1)]
        repeat(8) {
            val m = (a + b) / 2
            val bas = v.filter { it < m }; val haut = v.filter { it >= m }
            if (bas.isEmpty() || haut.isEmpty()) return a to b
            a = bas.average(); b = haut.average()
        }
        return a to b
    }

    private fun finEspace(l: Double) {
        trace?.invoke("E %.0f el=%.1f le=%.1f".format(l, espEl, espLettre))
        // Only the gaps inside a word teach the spacing.
        val u = unite()
        if (l < 5.5 * u && l > 0.4 * u) {
            espaces[nEspaces % espaces.size] = l; nEspaces++
            if (l < sqrt(espEl * espLettre)) espEl += (l - espEl) * 0.15 else espLettre += (l - espLettre) * 0.15
            if (nEspaces % 4 == 0) {
                val v = (0 until min(nEspaces, espaces.size)).map { ln(espaces[it]) }.sorted()
                if (v.size >= 6) { val (a, b) = deuxMoyennes(v); if (b - a >= ln(1.8)) { espEl = exp(a); espLettre = exp(b) } }
            }
        }
        espEl = espEl.coerceIn(0.5 * u, 1.8 * u)
        espLettre = espLettre.coerceIn(2.0 * u, 5.0 * u)
    }

    private fun enCours(d: Int) {
        val u = unite()
        val finLettre = sqrt(espEl * espLettre).coerceIn(1.6 * u, 2.6 * u)
        if (symboles.isNotEmpty() && d >= finLettre) {
            val c = CodeMorse.lis(symboles.toString())
            val snr = ((ecartDb - 8.0) / 12.0).coerceIn(0.0, 1.0)
            val conf = if (c == "*") 0.1 else (0.35 + 0.65 * confiance) * (0.4 + 0.6 * snr)
            sortie(c, conf.toFloat())
            symboles.setLength(0); confiance = 1.0
            motFini = false
        }
        if (!motFini && d >= max(espLettre * 1.9, 4.8 * u)) { sortie(" ", 1f); motFini = true }
    }

    companion object {
        /** How far over the noise's mean power a mark's top must stand (dB). */
        const val PORTE_DB = 10.0
        /** A key-up frame this many times the noise's mean power is not noise (a faded mark), and is left out of its estimate. */
        const val BRUIT_HAUT = 12.0
        /** The key-down level's fall in a silence: 3 dB/s, plus this much per second of silence (at most this many dB/s more). */
        const val CHUTE_DB_S2 = 7.0
        const val CHUTE_MAX_DB_S = 12.0
    }
}

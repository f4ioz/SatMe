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

/**
 * HamDRM reception on a continuous stream: sound goes in by pieces of any
 * size, files come out. Reception only.
 *
 * It works by sliding windows: every [pasS] seconds the last [fenetreS]
 * seconds are analysed (synchronisation, channel, FAC, MSC) and the frames not
 * yet seen are passed on to the MOT assembly. The overlap keeps the frames
 * the long interleaving (2 s) needs at the window edges, and each window
 * follows the station on the air at that moment (mode, frequency, timing).
 * Latency: about [pasS] seconds; cost: (fenetreS / pasS) times one pass.
 */
class FluxHamDrm(val fe: Int, val fenetreS: Int = 40, val pasS: Int = 30, val maxFenetres: Int = Int.MAX_VALUE) {
    init { require(pasS in 5..fenetreS - 4) }

    /** What one window gave (for the display: mode, SNR, callsign, packets). */
    class Fenetre(val debutS: Double, val analyse: AnalyseHamDrm, val nouvellesTrames: Int, val nouveauxBons: Int)

    val mot = AssembleurMot()
    val fenetres = ArrayList<Fenetre>()
    var reglage: ReglageMsc? = null; private set
    var indicatif: String = ""; private set
    var paquets = 0; private set
    var paquetsBons = 0; private set

    private val fe12 = TablesHamDrm.FE
    private var tampon = FloatArray(fenetreS * fe12 + fe12)
    private var rempli = 0
    /** Time of tampon[0], seconds since the start of the stream. */
    private var origine = 0.0
    /** Start time of the next frame not yet passed on. */
    private var curseur = 0.0

    // Down to 12 kHz as the sound comes (integer ratios only: 12, 24, 48, 96 kHz).
    private val r = fe / fe12
    private val h = if (r > 1) Dsp.lowPass(127, 3200.0, fe.toDouble()) else floatArrayOf(1f)
    private val hist = FloatArray(h.size)
    private var pos = 0
    private var compte = 0L

    init { require(fe % fe12 == 0) { "fréquence $fe : multiple de 12 kHz attendu" } }

    /** Adds sound (mono, ±1). Returns the objects that received something new. */
    fun ajoute(son: FloatArray): Set<AssembleurMot.Objet> {
        val touches = LinkedHashSet<AssembleurMot.Objet>()
        for (x in son) {
            hist[pos] = x; pos = (pos + 1) % h.size; compte++
            if (compte % r != 0L) continue
            var acc = 0f
            for (j in h.indices) acc += h[j] * hist[(pos + j) % h.size]
            tampon[rempli++] = acc
            if (rempli == fenetreS * fe12) touches += traite(false)
        }
        return touches
    }

    /** End of the stream: analyses what is left. */
    fun termine(): Set<AssembleurMot.Objet> = if (rempli >= 10 * fe12) traite(true) else emptySet()

    private fun traite(fin: Boolean): Set<AssembleurMot.Objet> {
        val touches = LinkedHashSet<AssembleurMot.Objet>()
        val x = tampon.copyOf(rempli)
        val (zr, zi) = RecepteurHamDrm.bandeBase(x)
        val a = RecepteurHamDrm.analyseBandeBase(zr, zi)
        var nouvelles = 0; var bons = 0
        if (a.reglage != null) reglage = a.reglage
        if (a.indicatif.isNotBlank()) indicatif = a.indicatif
        for ((m, t) in a.msc.withIndex()) {
            val ts = origine + a.debutS + 0.4 * m
            if (ts < curseur - 0.2) continue
            curseur = ts + 0.4
            nouvelles++; paquets++
            if (!t.crcBon) continue
            bons++; paquetsBons++
            mot.trame(t.octets, ts, a.indicatif)?.let { if (it.reglage == null) it.reglage = a.reglage; touches += it }
        }
        fenetres += Fenetre(origine, a, nouvelles, bons)
        while (fenetres.size > maxFenetres) fenetres.removeAt(0)
        if (!fin) {
            // Keep the last (fenetre − pas) seconds.
            val garde = (fenetreS - pasS) * fe12
            tampon.copyInto(tampon, 0, rempli - garde, rempli)
            rempli = garde
            origine += pasS
        }
        return touches
    }

    /** The file of every object received so far ([heure] noted in the JSON). */
    fun fichiers(heure: (AssembleurMot.Objet) -> String): List<FichierRecu> =
        mot.objets.values.mapNotNull { FichierRecu.de(it, reglage, heure(it)) }
}

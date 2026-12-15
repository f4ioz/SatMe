/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.domain

import kotlin.math.PI
import kotlin.math.log10

/**
 * The link budget of an EME echo: the radar equation, with the Moon as the target.
 *
 *   Pr = Pt·Gt·Gr·λ²·σ / ((4π)³·R⁴),   σ = ρ·π·r²   (the Moon's radar cross section: ρ ≈ 0.065 of its disc, r = 1737.4 km)
 *
 * against the noise k·T·B in 2500 Hz, the reference of the EME world. The signal-to-noise ratio is that of the **echo of your own
 * transmission** received on the same station (the echo test); a QSO between two stations is the same budget with the second one's
 * gain at one end. The path's own losses (Faraday, polarisation, libration) are not in it.
 */
object LiaisonEme {
    const val RAYON_LUNE_M = 1_737_400.0
    /** The Moon's radar reflectivity (fraction of the geometric disc): about 6.5 %. */
    const val REFLECTIVITE = 0.065
    private const val K = 1.380649e-23
    private const val C = 299_792_458.0

    data class Resultat(val echoDbm: Double, val bruitDbm: Double, val snr2500Db: Double, val snrBinDb: Double)

    /**
     * [bandeMHz] the frequency, [puissanceW] the transmitter's power at the antenna's connector side, [gtDbi]/[grDbi] the antenna's gain
     * (transmit/receive), [tsysK] the system's noise temperature (sky, ground, receiver) in kelvin, [pertesDb] the feed line's loss each
     * way, [distKm] the Moon's distance.
     */
    fun calcule(bandeMHz: Double, puissanceW: Double, gtDbi: Double, grDbi: Double, tsysK: Double, pertesDb: Double, distKm: Double): Resultat {
        val lambda = C / (bandeMHz * 1e6)
        val sigma = REFLECTIVITE * PI * RAYON_LUNE_M * RAYON_LUNE_M
        val r = distKm * 1000.0
        val pt = puissanceW * Math.pow(10.0, -pertesDb / 10)
        val gt = Math.pow(10.0, gtDbi / 10); val gr = Math.pow(10.0, grDbi / 10) * Math.pow(10.0, -pertesDb / 10)
        val pr = pt * gt * gr * lambda * lambda * sigma / (Math.pow(4 * PI, 3.0) * r * r * r * r)
        val bruit = K * tsysK * 2500.0
        val snr = 10 * log10(pr / bruit)
        return Resultat(10 * log10(pr * 1000), 10 * log10(bruit * 1000), snr, snr + 10 * log10(2500.0 / 2.692))
    }
}

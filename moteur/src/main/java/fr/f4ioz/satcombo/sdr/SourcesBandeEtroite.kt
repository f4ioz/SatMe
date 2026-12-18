/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.sdr

import fr.f4ioz.satcombo.cw.emission.FormeCw
import fr.f4ioz.satcombo.cw.emission.Manipulateur
import fr.f4ioz.satcombo.phonie.Reechantillonneur
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Live audio for a transmitter that must never wait: a microphone's frames
 * (a browser's, by the network) or a sound card's blocks come in bursts; the
 * modulator takes samples at its own steady pace ([lis]).
 *
 * - Short of samples: silence fills the gap (the transmitter never starves,
 *   [manques] counts the gaps).
 * - Too many (the sender ahead of the transmitter): the oldest dropped down
 *   to [cibleMs] — the voice never lags behind more than that.
 *
 * Any input rate is brought to [debit] here.
 */
class TamponAudio(
    val debit: Int = 48_000,
    /** Kept at most (ms) before the oldest is dropped. */
    private val maxMs: Int = 400,
    /** Brought back to this (ms) when over [maxMs]. */
    private val cibleMs: Int = 120,
) : (ShortArray) -> Int {
    private val anneau = ShortArray(debit * 2)
    private var lecture = 0
    private var ecriture = 0
    private var n = 0
    private var reech: Reechantillonneur? = null

    @Volatile var manques = 0L; private set
    @Volatile var jetes = 0L; private set
    @Volatile var recus = 0L; private set

    /** In the buffer now (ms). */
    val retardMs: Int get() = synchronized(this) { n * 1000 / debit }

    /** [count] samples of [pcm] at [taux] in. */
    fun pousse(pcm: ShortArray, count: Int = pcm.size, taux: Int = debit) {
        val src: ShortArray
        val k: Int
        if (taux == debit) { src = pcm; k = count } else {
            val r = reech?.takeIf { it.entree == taux } ?: Reechantillonneur(taux, debit).also { reech = it }
            val y = r.pousse(pcm, count)
            src = ShortArray(y.size) { (y[it].coerceIn(-1f, 1f) * 32767f).toInt().toShort() }; k = y.size
        }
        synchronized(this) {
            for (i in 0 until k) {
                anneau[ecriture] = src[i]
                ecriture = (ecriture + 1) % anneau.size
                if (n == anneau.size) lecture = (lecture + 1) % anneau.size else n++
            }
            recus += k
            if (n > debit * maxMs / 1000) {
                val garde = debit * cibleMs / 1000
                val jete = n - garde
                lecture = (lecture + jete) % anneau.size; n = garde; jetes += jete
            }
        }
    }

    /** Fills [dst] entirely: the samples waiting, silence for the rest. */
    override fun invoke(dst: ShortArray): Int = lis(dst)

    fun lis(dst: ShortArray): Int {
        synchronized(this) {
            val k = minOf(n, dst.size)
            for (i in 0 until k) { dst[i] = anneau[lecture]; lecture = (lecture + 1) % anneau.size }
            n -= k
            if (k < dst.size) { dst.fill(0, k, dst.size); if (recus > 0) manques++ }
        }
        return dst.size
    }

    fun vide() = synchronized(this) { lecture = 0; ecriture = 0; n = 0 }
}

/**
 * CW as audio: a tone of [tonHz], keyed by the shared keyer ([Manipulateur]: raised-cosine edges of [rampeMs], the weight
 * [poids], text queued at [wpm], the straight key [touche], the paddles [palettes]). Silence between.
 * Never ends by itself: the transmitter's own guards stop it.
 */
class ManipulateurCw(
    val debit: Int = 48_000,
    wpm: Int = 20,
    val tonHz: Double = 700.0,
    private val niveau: Double = 0.9,
    rampeMs: Double = FormeCw.RAMPE_DEFAUT_MS,
    poids: Int = FormeCw.POIDS_DEFAUT,
    horloge: () -> Long = System::currentTimeMillis,
) : (ShortArray) -> Int {
    /** The keyer itself: iambic paddles, straight key, text, break-in, dead man. */
    val manip = Manipulateur(debit, horloge).also { it.wpm = wpm; it.rampeMs = rampeMs; it.poids = poids }
    var wpm: Int
        get() = manip.wpm
        set(v) { manip.wpm = v }
    /** The edges' raised cosine (ms, 2 to 10): taken at once, even in the middle of a text. */
    var rampeMs: Double
        get() = manip.rampeMs
        set(v) { manip.rampeMs = v }
    /** The weight (30 to 70, 50 standard): for what is keyed from now on. */
    var poids: Int
        get() = manip.poids
        set(v) { manip.poids = v }
    private var phase = 0.0

    /** Text still to send (characters queued, roughly). */
    val enAttente: Int get() = manip.enAttente

    /** The keyboard keyer's feed ([Manipulateur.alimentation]). */
    var alimentation: (() -> Char?)?
        get() = manip.alimentation
        set(v) { manip.alimentation = v }

    /** Queues [texte] ([Manipulateur.envoie]). */
    fun envoie(texte: String, enchaine: Boolean = false) = manip.envoie(texte, enchaine)

    /** The straight key: down while [on]. */
    fun touche(on: Boolean) = manip.droite(on)

    /** The paddles as held now. */
    fun palettes(dit: Boolean, dah: Boolean) = manip.palettes(dit, dah)

    /** Everything queued dropped, paddles and key released. */
    fun annule() = manip.stop()

    /** True while text is being sent (the break-in's hold not counted). */
    val occupe: Boolean get() = manip.texteEnCours

    override fun invoke(dst: ShortArray): Int {
        val w = 2 * PI * tonHz / debit
        synchronized(manip) {
            for (i in dst.indices) {
                val g = manip.echantillon()
                phase += w; if (phase > 2 * PI) phase -= 2 * PI
                dst[i] = (sin(phase) * g * niveau * 32767).roundToInt().toShort()
            }
        }
        return dst.size
    }
}

/**
 * Moves I/Q samples by a frequency that may change at any time ([ncoHz],
 * read once per buffer, the phase carried on): the uplink retuned while
 * transmitting without touching the LO.
 */
class MelangeurNco(private val debit: Long, @Volatile var ncoHz: Double) {
    private var c = 1.0
    private var s = 0.0

    /** [n] I/Q pairs of [b] moved in place. */
    fun applique(b: ShortArray, n: Int = b.size / 2) {
        val w = 2 * PI * ncoHz / debit
        val cw = cos(w); val sw = sin(w)
        for (k in 0 until n) {
            val i = b[2 * k].toDouble(); val q = b[2 * k + 1].toDouble()
            b[2 * k] = sature(i * c - q * s)
            b[2 * k + 1] = sature(i * s + q * c)
            val nc = c * cw - s * sw
            s = c * sw + s * cw
            c = nc
        }
        val m = hypot(c, s)
        c /= m; s /= m
    }

    private fun sature(v: Double): Short = v.roundToInt().coerceIn(-32767, 32767).toShort()
}

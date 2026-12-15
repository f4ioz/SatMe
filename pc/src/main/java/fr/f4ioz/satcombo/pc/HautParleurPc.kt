/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.DataLine
import javax.sound.sampled.SourceDataLine

/**
 * The dongle's sound to this PC's speaker.
 *
 * The receiver hands its blocks in bursts and its clock is not the sound
 * card's: writing a block only when the line had room dropped one block in
 * four once the line was full — a dip every 31 ms, the sound « chevrotant ».
 * Here the blocks go to a ring ([pousse] never waits); a thread of its own
 * writes 10 ms at a time, the card setting the pace, and holds the ring near
 * [CIBLE_S] by reading one to three samples more or fewer per 10 ms
 * (≤ 0.7 %, unheard), linearly interpolated. Run dry, it plays silence until
 * the cushion is back; far behind (a stall then a burst), it skips to it.
 */
class HautParleurPc(private val rate: Int,
                    /** The cushion held (s): 0.15 for listening; less for the microphone to the rig. */
                    cibleS: Double = CIBLE_S,
                    private val ouvre: () -> SourceDataLine? = { ligne(rate) }) {

    private val anneau = ShortArray(Integer.highestOneBit(rate * 4))
    private val masque = anneau.size - 1
    private var ecrit = 0L
    private var lu = 0.0
    private var amorce = true
    private val bloc = rate / 100
    private val cible = (rate * cibleS).toLong()
    @Volatile private var enMarche = true
    /** The level asked (1 as received): lowered while SatMe speaks; reached over about 30 ms, no click. */
    @Volatile var gain = 1f
    private var gainVu = 1f
    private val fil = Thread({ boucle() }, "satme-haut-parleur").apply { isDaemon = true; priority = Thread.MAX_PRIORITY; start() }

    /** A block from the receiver: kept, never waited for. */
    @Synchronized fun pousse(pcm: ShortArray, n: Int) {
        for (i in 0 until n) anneau[((ecrit + i) and masque.toLong()).toInt()] = pcm[i]
        ecrit += n
        // Far behind: back to the cushion.
        if (ecrit - lu > rate * MAX_S) lu = (ecrit - cible).toDouble()
    }

    /** The next 10 ms for the card. */
    @Synchronized internal fun prochain(sortie: ShortArray) {
        val enFile = ecrit - lu
        if (amorce) {
            if (enFile < cible) { sortie.fill(0); return }
            amorce = false
        }
        // One sample more or fewer per 10 ms for each tenth of the cushion away from it, three at most.
        val ecart = ((enFile - cible) * 10 / cible).toLong().coerceIn(-3, 3)
        val pas = (bloc + ecart).toDouble() / bloc
        for (i in sortie.indices) {
            if (ecrit - lu < 2) { sortie.fill(0, i, sortie.size); amorce = true; return }
            val k = lu.toLong()
            val x = lu - k
            val a = anneau[(k and masque.toLong()).toInt()].toInt()
            val b = anneau[((k + 1) and masque.toLong()).toInt()].toInt()
            sortie[i] = (a + (b - a) * x).toInt().toShort()
            lu += pas
        }
        val voulu = gain.coerceIn(0f, 1f)
        if (voulu != 1f || gainVu != 1f) for (i in sortie.indices) {
            gainVu += (voulu - gainVu) * 0.002f
            if (kotlin.math.abs(voulu - gainVu) < 1e-4f) gainVu = voulu
            sortie[i] = (sortie[i] * gainVu).toInt().toShort()
        }
    }

    fun ferme() { enMarche = false; fil.interrupt() }

    /** Why the card's line did not open (absent, refused), null while it plays or has not tried yet. */
    @Volatile var echec: String? = null; private set

    private fun boucle() {
        val r = runCatching { ouvre() }
        val l = r.getOrNull() ?: run { echec = r.exceptionOrNull()?.message?.let { "ne s'ouvre pas ($it)" } ?: "absente ou refusée"; return }
        val s = ShortArray(bloc)
        // The line as it opened: mono or stereo (the same signal on both channels), at [rate] or at the rate the card offers.
        val canaux = l.format.channels.coerceAtLeast(1)
        val tauxLigne = l.format.sampleRate.toInt()
        val reech = if (tauxLigne > 0 && tauxLigne != rate) fr.f4ioz.satcombo.phonie.Reechantillonneur(rate, tauxLigne) else null
        var o = ByteArray(bloc * 2 * canaux)
        try {
            while (enMarche) {
                prochain(s)
                val n = if (reech == null) { octets(s, s.size, canaux, o); s.size } else {
                    val y = reech.pousse(s, s.size)
                    if (o.size < y.size * 2 * canaux) o = ByteArray(y.size * 2 * canaux)
                    octets(y, y.size, canaux, o); y.size
                }
                l.write(o, 0, n * 2 * canaux)   // the card's pace
            }
        } catch (_: Exception) {
        } finally { runCatching { l.stop(); l.close() } }
    }

    companion object {
        const val CIBLE_S = 0.15
        const val MAX_S = 0.6

        private fun ligne(rate: Int): SourceDataLine? = ligne(rate, null)

        /** [n] samples of [s] as 16-bit little-endian frames of [canaux] channels (each channel the same sample) into [o]. */
        fun octets(s: ShortArray, n: Int, canaux: Int, o: ByteArray) {
            var k = 0
            for (i in 0 until n) { val v = s[i].toInt(); for (c in 0 until canaux) { o[k++] = v.toByte(); o[k++] = (v shr 8).toByte() } }
        }

        /** The same from samples in −1…1 (the resampler's), clipped. */
        fun octets(y: FloatArray, n: Int, canaux: Int, o: ByteArray) {
            var k = 0
            for (i in 0 until n) { val v = (y[i].coerceIn(-1f, 1f) * 32767f).toInt(); for (c in 0 until canaux) { o[k++] = v.toByte(); o[k++] = (v shr 8).toByte() } }
        }

        /**
         * A playback line at [rate], mono, 100 ms of buffer: the default one ([mixer] null), or the card [mixer] (Java's name) —
         * its playback side when that name only records (Windows, see [SortiesSonPc]). Always mono at [rate]: the callers write
         * mono frames themselves. The card opened in whatever it offers (stereo, another rate) is [SortiesSonPc.ouvre].
         */
        fun ligne(rate: Int, mixer: String?): SourceDataLine? {
            // The demonstration plays nothing on this computer: the browsers listening get the sound.
            if (ModeDemo.actif) return null
            if (mixer != null) return SortiesSonPc.ouvre(mixer, rate, monoSeul = true).ligne
            val f = AudioFormat(rate.toFloat(), 16, 1, true, false)
            val di = DataLine.Info(SourceDataLine::class.java, f)
            return (AudioSystem.getLine(di) as SourceDataLine).also {
                it.open(f, rate / 10 * 2)   // 100 ms
                it.start()
            }
        }
    }
}

/**
 * The speaker's level asked by several voices at once (the announcements,
 * the spoken translation): the lowest wins, 1 again only when all are done.
 */
class BaisseSon(private val applique: (Float) -> Unit) {
    private val niveaux = HashMap<String, Float>()

    @Synchronized fun regle(qui: String, niveau: Float) {
        if (niveau >= 1f) niveaux.remove(qui) else niveaux[qui] = niveau.coerceAtLeast(0f)
        applique(niveaux.values.minOrNull() ?: 1f)
    }
}

/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.sstv

/**
 * **The receiver retuned by SatMe itself under a picture**, followed by the decoder hearing it (QO-100, 27/12/2026:
 * the analyser's wheel, +100 Hz three times then −400 Hz, during Robot 36 pictures; each step was read as a tuning
 * error and the picture came out in colour bands).
 *
 * Each block of sound comes with where SatMe had the receiver listen for it ([Accord]: the operator's dial, the
 * page's offsets, the automatic tuning's share; the Doppler it follows taken out, as the signal moves with it). A
 * change between two blocks is a step of the sound: the decoder's correction ([SstvDecoder.suitAccord]) takes it at
 * the very sample its sound arrives, so the picture sees nothing.
 *
 * - The automatic tuning tells the decoder of its own moves ([SstvAfc]): they are left out ([surveille]).
 * - A receiver whose sound comes back later (a rig through its card): the step is applied that much later
 *   ([Accord.latenceMs]), the block split there.
 * - A dial read back late (a rig's knob turned by hand): applied when read; the pulses' own jump may have taken
 *   it already ([Accord.retardMs]).
 * - Between pictures nothing is moved (the next header tunes); the reference follows.
 *
 * Receive only: it reads where the receiver is, it never moves it.
 */
class SuiviVfoSstv(private val rate: Int) {

    /** Where SatMe had the receiver listen for a block's sound. */
    class Accord(
        /** Receiver Hz: the tuning SatMe set, the Doppler it follows taken out. Only its changes count. */
        val hz: Long,
        /** How the tones follow the receiver ([CibleAfc.sens]): +1 they go down when it goes up; 0: they do not, nothing followed. */
        val sens: Int,
        /** Its sound comes this much later than the change is seen here (ms); 0 for the receiver's own blocks. */
        val latenceMs: Int = 0,
        /** Seen late (a dial read back): its sound may have come up to this long before (ms). */
        val retardMs: Int = 0,
        /** What [hz] is read from (a rig driven by SatMe, or its dial read back): from one to the other is no step. */
        val base: Int = 0,
    )

    private var dernier: Long? = null
    private var sensDernier = 0
    private var baseDerniere = 0
    // The automatic tuning's moves since the last block (receiver Hz): its own, not to be followed twice.
    private var afcEnVol = 0L
    // Steps not yet in the sound: the sample (decoder's count) they land at, the tones' shift (Hz, lower by it), how late seen (samples).
    private class Pas(val ech: Long, val hz: Double, val retard: Long)
    private val aVenir = ArrayDeque<Pas>()
    private var morceau = ShortArray(0)

    /** Steps followed so far. */
    var suivis = 0; private set

    /** The automatic tuning moved the receiver by [hz] (receiver Hz): its own move, the decoder told by it. */
    @Synchronized fun afc(hz: Int) { afcEnVol += hz }

    /** [c] as the automatic tuning is given it: its moves noted ([afc]) before they reach the next block. */
    fun surveille(c: CibleAfc): CibleAfc = object : CibleAfc by c {
        override fun deplace(hz: Int) { c.deplace(hz); afc(hz) }
    }

    /**
     * One block of [n] samples for [d], heard with [a] (null: unknown, nothing followed): given to [nourrit] (which
     * feeds the decoder, the automatic tuning's way or not), split where a step lands, the decoder told of each step
     * before its first sample. [surPas]: each step followed (tones' shift, Hz).
     */
    @Synchronized
    fun verse(d: SstvDecoder, pcm: ShortArray, n: Int, a: Accord?, nourrit: (ShortArray, Int) -> Unit, surPas: (Double) -> Unit = {}) {
        val t0 = d.echantillons
        val avant = dernier
        if (a == null || a.sens == 0) { dernier = null; sensDernier = 0 }
        else {
            if (avant != null && a.sens == sensDernier && a.base == baseDerniere) {
                val rx = a.hz - avant - afcEnVol
                if (rx != 0L && d.decoding) aVenir.addLast(Pas(t0 + a.latenceMs.toLong() * rate / 1000, a.sens * rx.toDouble(), a.retardMs.toLong() * rate / 1000))
            }
            dernier = a.hz; sensDernier = a.sens; baseDerniere = a.base
        }
        afcEnVol = 0L
        var fait = 0
        while (fait < n) {
            val p = aVenir.firstOrNull()
            val ici = t0 + fait
            if (p != null && p.ech <= ici) {
                aVenir.removeFirst()
                // The picture ended meanwhile: the next header tunes.
                if (d.decoding) { d.suitAccord(p.hz, p.retard); suivis++; runCatching { surPas(p.hz) } }
                continue
            }
            val k = if (p == null) n - fait else minOf(n - fait, (p.ech - ici).toInt())
            if (fait == 0 && k == n) nourrit(pcm, n)
            else {
                if (morceau.size < k) morceau = ShortArray(k)
                System.arraycopy(pcm, fait, morceau, 0, k)
                nourrit(morceau, k)
            }
            fait += k
        }
        if (!d.decoding) aVenir.clear()
    }

    /** Forgets everything (another source, the decoder started over). */
    @Synchronized fun oublie() { dernier = null; sensDernier = 0; afcEnVol = 0L; aVenir.clear() }
}

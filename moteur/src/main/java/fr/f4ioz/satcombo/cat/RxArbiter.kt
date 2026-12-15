/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.cat

import kotlin.math.abs

/**
 * Who holds the RX VFO: the operator or the software.
 *
 * On a linear transponder both are right in turn. While the operator tunes,
 * nothing must fight the dial. Once he stops, his frequency becomes a
 * *satellite* frequency and the software must hold it, moving the VFO with
 * Doppler — otherwise the station drifts out of the filter within a minute.
 *
 * Pitfall (fixed in 18.17): RX was read constantly but never written, so the
 * rest frequency, recomputed from a still VFO, drifted by the full Doppler and
 * the uplink moved the wrong way instead.
 *
 * The core difficulty: the rig doesn't say *who* moved the VFO. Reading back
 * our own write looks exactly like an operator gesture. Hence the last write
 * remembered: its read-back, within the rig's measured rounding, is ours; any
 * other change from where the rig should sit is the operator's.
 *
 * No Android here on purpose: this is the only part of the CAT chain that can
 * be tested without a radio.
 */
class RxArbiter(
    /**
     * Ceiling of the rig's rounding of our own writes: a read-back further than
     * this from what we wrote is never ours. Also the tolerance used until the
     * rig's real rounding has been measured ([toleranceHz]).
     */
    private val moveHz: Long = 20L,
    /**
     * Smallest change that counts as a gesture when compared with what the rig
     * should show. Floor of the measured rounding tolerance too.
     */
    private val plancherHz: Long = minOf(PLANCHER_HZ, moveHz),
    /** Quiet time required after the last gesture before taking over. */
    private var holdMs: Long = 2_000L,
    /** Quiet reads required on top of the quiet time. */
    private var stableSamples: Int = 8,
    /** How many write/read-back errors are kept to measure the rig's rounding. */
    private val memory: Int = 16
) {

    /** True when the software sets the RX frequency. */
    var driven: Boolean = true
        private set

    /**
     * What the rig should show if nobody touches it (0: nothing read yet): the
     * read-back of our last write, or where the dial last stopped. Every read is
     * compared with **this**, never with the previous read — a slow dial, a few
     * hertz per read, passed under any threshold read after read and was never
     * seen, and the next Doppler write wound it back (18 November 2026, IC-9700).
     */
    private var reference = 0L
    /** Our last write not yet seen read back, or null. */
    private var enAttente: Long? = null
    /** |read-back − write| of the last writes seen read back: the rig's rounding. */
    private val erreurs = ArrayDeque<Long>()
    private var lastMoveMs = 0L
    private var stable = 0
    /** The last release happened on the read-back of a write, and nothing moved since. */
    private var relacheSurEcho = false

    /** Consecutive quiet reads so far (for display). */
    val stableCount: Int get() = stable

    /**
     * The software drives and the last read saw the rig quiet (our write read back, or nothing moved): a read missed now
     * is the line's, not the operator's (see the Doppler loop's tolerance of missed reads).
     */
    val calme: Boolean get() = driven && stable > 0

    /**
     * How far a read-back may sit from our write and still be ours: twice the
     * worst rounding measured lately (plus the floor), between [plancherHz] and
     * [moveHz]. [moveHz] until a few writes have been measured. An IC-9700
     * writes to the hertz: 5 Hz, so one 10 Hz click is seen; a rig rounding to
     * 10 Hz keeps 20 Hz, as before.
     */
    val toleranceHz: Long get() =
        if (erreurs.size < MESURES_MIN) moveHz
        else (2 * erreurs.max() + plancherHz).coerceIn(plancherHz, moveHz)

    /**
     * Changes the takeover delay at runtime.
     *
     * Both values move **together**: the quiet time is always paired with a
     * count of quiet reads. Setting 0.5 s while still waiting for eight reads
     * would change nothing — at the rig's poll rate those reads often last
     * longer. A setting with no effect is worse than no setting.
     */
    fun regle(nouveauHoldMs: Long) {
        holdMs = nouveauHoldMs.coerceIn(200L, 5_000L)
        stableSamples = echantillonsPour(holdMs)
    }

    companion object {
        /** Gesture floor of a linear transponder: under one dial click (10 Hz), over a converter's 1 Hz rounding. */
        const val PLANCHER_HZ = 5L
        /** Measured read-backs needed before trusting them over [moveHz]. */
        private const val MESURES_MIN = 4

        /**
         * Quiet reads required for a delay: one per 250 ms, at least two — a
         * single quiet read may just be the gap between two dial clicks.
         */
        fun echantillonsPour(holdMs: Long): Int =
            (holdMs / 250L).toInt().coerceAtLeast(2)
    }

    /** Reset: new pass, new satellite, or link reopened ([oublieArrondi]: another rig, its rounding unknown). */
    fun reset(oublieArrondi: Boolean = false) {
        // True, not false. After a satellite/transponder change or reconnect,
        // **we** know where to be. Starting operator-driven adopted wherever the
        // rig happened to sit instead of the computed passband centre.
        driven = true
        reference = 0L
        enAttente = null
        lastMoveMs = 0L
        stable = 0
        relacheSurEcho = false
        // The rounding measured stays: it is the rig's, not the satellite's.
        if (oublieArrondi) erreurs.clear()
    }

    /** Remember what we just wrote, so reading it back doesn't look like a gesture. */
    fun commanded(hz: Long) {
        enAttente = hz
    }

    /**
     * A timestamped read from the rig.
     *
     * @return true if it came from the operator, i.e. no write of ours explains it.
     */
    fun observe(hz: Long, nowMs: Long): Boolean {
        // The very first read is not a gesture. It used to hand control to the
        // operator, and the app then adopted wherever the rig had been left as
        // the channel, ignoring the selected satellite's passband centre.
        if (reference == 0L) {
            reference = hz
            enAttente = null
            lastMoveMs = nowMs
            stable = 0
            driven = true
            return false
        }
        val attendu = enAttente
        val bouge = when {
            // Our write read back, within the rig's rounding: the rig now sits there.
            attendu != null && abs(hz - attendu) <= toleranceHz -> {
                apprends(abs(hz - attendu))
                reference = hz; enAttente = null
                false
            }
            // Where it was before our write: not applied yet (a late read). Not a gesture.
            abs(hz - reference) < plancherHz -> false
            else -> true
        }
        if (bouge) {
            relacheSurEcho = attendu != null && driven
            driven = false
            stable = 0
            lastMoveMs = nowMs
            reference = hz
            enAttente = null
        } else {
            stable++
        }
        if (!driven && stable >= stableSamples && nowMs - lastMoveMs >= holdMs) {
            // Guard against "let go at every write": released on a read-back
            // alone and nothing moved after — perhaps a rounding larger than
            // measured. Back to the ceiling until measured again.
            if (relacheSurEcho) erreurs.clear()
            relacheSurEcho = false
            driven = true
        }
        return bouge
    }

    /**
     * A read made **just before** a write that would select the other band: has the dial moved since the last read the arbiter saw?
     * True when it has (the same effects as a gesture seen by [observe]: the operator holds the dial); a quiet read changes nothing
     * and is not counted as one of the quiet reads of the takeover delay. Our own write read back is not a gesture.
     */
    fun controle(hz: Long, nowMs: Long): Boolean {
        if (reference == 0L) return false
        val attendu = enAttente
        if (attendu != null && abs(hz - attendu) <= toleranceHz) return false
        if (abs(hz - reference) < plancherHz) return false
        return observe(hz, nowMs)
    }

    private fun apprends(e: Long) {
        erreurs.addLast(e)
        while (erreurs.size > memory) erreurs.removeFirst()
    }
}

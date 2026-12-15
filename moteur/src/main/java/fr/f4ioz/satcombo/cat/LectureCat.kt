/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.cat

/**
 * What the rig last said of one of its settings (a frequency, a mode), and
 * whether the last reads can still be trusted.
 *
 * A read can fail (timeout, bad frame: an IC-9700 busy with its own menu, a
 * noisy bus). Two rules, both here so they can be tested without a rig:
 *
 * - **Keep the last known state.** A failed read changes nothing: the screen
 *   goes on showing the last value read ([dernier]), flagged uncertain
 *   ([incertaine]) once [seuil] reads in a row failed.
 * - **Never write a stale value back.** [fraiche] gives a value only when the
 *   very last read succeeded; anything that would send the rig a value taken
 *   from a read goes through it, so an old reading can never be written to the
 *   rig as if it were current. (What the Doppler loop writes is computed from
 *   the satellite's position, never from this memory.)
 *
 * Reading only: nothing here touches the rig.
 */
class LectureCat<T : Any>(
    /** Reads in a row that must fail before the state is called uncertain. */
    val seuil: Int = 3,
) {
    @Volatile var dernier: T? = null; private set
    /** When [dernier] was read (ms), 0: never. */
    @Volatile var dernierMs: Long = 0L; private set
    /** Reads failed in a row. */
    @Volatile var echecs: Int = 0; private set
    /** Reads failed since the start (the tests, the journal). */
    @Volatile var echecsTotal: Int = 0; private set

    /** A read gave [v] (null: it failed) at [t]. Returns [v]. */
    fun note(v: T?, t: Long): T? {
        if (v != null) { dernier = v; dernierMs = t; echecs = 0 } else { echecs++; echecsTotal++ }
        return v
    }

    /** The reads can no longer be trusted: [seuil] failures in a row. Back to false at the first good read. */
    val incertaine: Boolean get() = echecs >= seuil

    /** The last value read, only while the last read succeeded: the only one a write may be derived from. */
    val fraiche: T? get() = if (echecs == 0) dernier else null

    /** A new satellite, a new connection: what was read is void. */
    fun oublie() { dernier = null; dernierMs = 0L; echecs = 0 }
}

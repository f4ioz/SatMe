/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.rotor

/**
 * The last line of defence at the foot of the mast: whatever the planner,
 * the park, the hand or the measuring raster asked, **no azimuth outside the
 * rotator's travel leaves the program** (360° or 450°, stop north or south).
 *
 * The planner already clamps and the park and hand commands already refuse;
 * this layer exists because a sign slip anywhere above would otherwise be a
 * mast driven into its stop, or round the long way against it. A command
 * outside is **refused, not clamped**: the mast holds where it stands, which
 * on a 360° rotator at the north stop is the right answer for a satellite
 * just behind it (the dead zone), never a lap round the sky.
 */
class RotorGardeButee(
    private val interne: RotorDriver,
    private val bornes: () -> BornesControleur
) : RotorDriver {

    /** Commands refused since the start (for the diagnostics). */
    @Volatile var refus: Int = 0
        private set

    /** The last refused command, null if none. */
    @Volatile var dernierRefus: RotorPos? = null
        private set

    override val isOpen: Boolean get() = interne.isOpen

    override suspend fun moveTo(azDeg: Double, elDeg: Double): Boolean {
        val b = bornes()
        if (azDeg.isNaN() || elDeg.isNaN() || azDeg < b.azMin - TOLERANCE_DEG || azDeg > b.azMax + TOLERANCE_DEG) {
            refus++; dernierRefus = RotorPos(azDeg, elDeg)
            return false
        }
        return interne.moveTo(azDeg, elDeg)
    }

    override suspend fun readPosition(): RotorPos? = interne.readPosition()
    override suspend fun stop(): Boolean = interne.stop()
    override fun close() = interne.close()

    companion object {
        /** A rounding's worth: the frame carries whole degrees. */
        const val TOLERANCE_DEG = 0.5
    }
}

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
 * What follows a move onto an SSTV the search found (« Aller écouter », by hand or on its own, or the automatic
 * recentring): the picture there was joined after its header, and a weak one's sync pulses (a few dB over the
 * noise, the tones 100 Hz off) never make a train the decoder trusts on its own — the search, which sums 8 s of
 * spectrum, saw its cadence plainly. So:
 * - the decoder is started on it without its header (« prise en route »), in the mode the search read, once the
 *   sound comes from the new dial ([aPrendre]), unless it began a picture itself meanwhile;
 * - the receiver stays there ([tient]): no other move, nor the way back, while that picture comes, and at least one
 *   picture's length of its mode after the move ([SstvMode.frameSeconds] and [MARGE_MS]).
 *
 * Pure logic; the clock is the caller's. Receive only.
 */
class TenueAllerSstv(private val horloge: () -> Long = System::currentTimeMillis) {

    private var mode: SstvMode? = null
    private var ecartHz = 0.0
    private var allerMs = 0L
    private var aFaire = false

    /** The decoder to start in [mode], its tones about [ecartHz] above where they should be (Hz). */
    data class Prise(val mode: SstvMode, val ecartHz: Double)

    /**
     * The receiver just moved onto a picture of [mode] (null: a cadence no decoder mode names; only held) — or a
     * picture was seen where it listens already, its tones [ecartHz] off.
     */
    @Synchronized fun aller(mode: SstvMode?, ecartHz: Double = 0.0) {
        this.mode = mode
        this.ecartHz = ecartHz
        allerMs = horloge()
        aFaire = mode != null
    }

    /**
     * Each second, [decode]: whether the decoder has a picture under way. What to start the decoder on now (once), or
     * null: not yet (the sound from the old dial still in the decoder), already started, or nothing to start.
     */
    @Synchronized fun aPrendre(decode: Boolean): Prise? {
        val m = mode ?: return null
        if (!aFaire) return null
        // It began on its own (a header, a train of pulses): nothing to start.
        if (decode) { aFaire = false; return null }
        val t = horloge()
        if (t - allerMs < DELAI_PRISE_MS) return null
        aFaire = false
        // Too late to be the same picture: left to the decoder and the search.
        return if (t - allerMs <= m.frameSeconds * 1000) Prise(m, ecartHz) else null
    }

    /** The receiver is held where it was moved: [decode] a picture under way there, or within a picture's length. */
    @Synchronized fun tient(decode: Boolean): Boolean {
        if (allerMs == 0L) return false
        if (decode) return true
        val duree = (mode?.frameSeconds ?: DUREE_INCONNUE_S) * 1000 + MARGE_MS
        if (horloge() - allerMs < duree) return true
        // Over: forgotten.
        mode = null; allerMs = 0L; aFaire = false
        return false
    }

    /** Seconds the receiver is still held for at least (0: not held, or only while a picture comes). */
    @Synchronized fun resteS(): Long {
        if (allerMs == 0L) return 0L
        val duree = (mode?.frameSeconds ?: DUREE_INCONNUE_S) * 1000 + MARGE_MS
        return maxOf(0L, Math.round((allerMs + duree - horloge()) / 1000.0))
    }

    /** The way back taken, or the search switched off: nothing held any more. */
    @Synchronized fun oublie() { mode = null; ecartHz = 0.0; allerMs = 0L; aFaire = false }

    companion object {
        /** After the move, the decoder waits this long for the new dial's sound before it is started. */
        const val DELAI_PRISE_MS = 1_500L
        /** Held this much longer than the mode's picture (its end, the decoder's last lines). */
        const val MARGE_MS = 5_000L
        /** A cadence no mode names: held two minutes (Martin M1, Scottie S1 and PD 120 are shorter). */
        const val DUREE_INCONNUE_S = 120.0
    }
}

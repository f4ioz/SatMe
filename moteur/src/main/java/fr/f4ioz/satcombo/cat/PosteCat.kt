/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.cat

/** How the satellite's frequencies lie, which decides how the rig is set up. */
enum class DispositionSat {
    /** Up and down on two bands (V/U, U/V): satellite mode, MAIN downlink, SUB uplink. */
    CROSS_BAND,
    /** Up and down on one band (the ISS V/V): split, RX on VFO A, TX on VFO B. */
    SAME_BAND,
    /** Receive only. */
    BEACON
}

/**
 * A leg's mode, as each kind of rig wants it: a CI-V byte, or a name ("USB",
 * "FM"…); [donnees]: its data variant (USB-D…) while FT8/FT4 wants it, on
 * the rigs SatMe switches it on (see [PosteCat.donneesPossibles]).
 */
data class ModePoste(val civ: Int, val nom: String, val donnees: Boolean = false)

/**
 * The data flags (USB-D…) of the bands FT8/FT4 uses, as read before SatMe
 * switched them: in satellite mode both bands ([secondaire] is SUB), else the
 * VFO in use alone. What is put back afterwards.
 */
data class EtatDonnees(val satellite: Boolean, val principale: Boolean, val secondaire: Boolean? = null)

/**
 * The rig as the Doppler loop sees it: what to write, what to read. All
 * frequencies here are the **rig's** (converters already applied).
 *
 * Two kinds: one Icom on CI-V, which juggles MAIN/SUB or VFO A/B on one bus;
 * and a pair ([paire]) — two rigs, or a TS-2000 / TH-D72 driven as two —
 * where each leg has its own rig and nothing has to be juggled.
 */
/** What the rig shows with nothing driving it: its dial ([rxHz]) and, in split, the TX VFO ([txHz]). The rig's own frequencies. */
data class LecturePosteCat(val rxHz: Long, val txHz: Long?)

interface PosteCat {
    val paire: Boolean

    /** Sets the rig up for a satellite: layout, modes of each leg, access tone (0: none). */
    suspend fun arme(disposition: DispositionSat, descente: ModePoste, montee: ModePoste, ctcssDixiemes: Int)

    /** The modes set at arming are checked again once the frequencies are written (a TS-2000 recalls a band's own mode when its VFO changes band). False: a mode did not hold (told on the rig's status line). */
    suspend fun verifieModes(): Boolean = true

    /** What the rig knew of its bands is void (a new satellite). */
    fun oublieBandes() {}

    /** The downlink as the rig shows it, or null. */
    suspend fun lisDescente(memeBande: Boolean): Long?

    /**
     * Where the rig stands with nothing driving it, READ ONLY (not a single command that changes anything, not even a band or VFO
     * selection): its dial, and the other VFO's frequency when split is on. Null when the rig did not say or this kind cannot be asked.
     */
    suspend fun lisPoste(): LecturePosteCat? = null

    /**
     * The RF power the rig is set to (read only; the band that transmits, [hz] its frequency), or null when this rig's CAT
     * cannot say or did not answer. Never a transmit command, never a band selection the rig did not already have.
     */
    suspend fun lisPuissance(hz: Long?): PuissancePoste? = null

    /** Brings the power down so that it is at most [w] watts (a setting; never a PTT). False when the rig cannot or refused. */
    suspend fun ramenePuissance(w: Double, hz: Long?): Boolean = false

    /** The model's id for [PuissancePostes] ("IC9700", "TS2000"…), "" when unknown. */
    val modelePuissance: String get() = ""

    /** The uplink as the rig shows it — a pair only (its TX rig has its own knob). */
    suspend fun lisMontee(): Long? = null

    /** The downlink alone (a beacon, an uplink the rig cannot reach). */
    suspend fun ecrisDescente(hz: Long)

    suspend fun ecrisCouple(descente: Long, montee: Long, memeBande: Boolean)

    /** How many times this rig was switched to its SUB band (a CI-V rig in satellite mode); 0 for the others. */
    val basculesSub: Long get() = 0L

    suspend fun ecrisMontee(montee: Long, memeBande: Boolean)

    /** The rig's mode as a CI-V byte, null when not known (a pair). */
    suspend fun lisMode(): Int? = null

    /** Writes the rig's mode (the band in use), its data variant too when [donnees]. */
    suspend fun ecrisMode(civ: Int, donnees: Boolean = false) {}

    /**
     * Does SatMe switch this rig's data mode (USB-D…)? The IC-9700 only;
     * a pair (FT-817, IC-705, TS-2000, TH-D72) is left as it is.
     */
    val donneesPossibles: Boolean get() = false

    /** The data flag of the band in use, null when unknown or not switched by SatMe. */
    suspend fun lisDonnees(): Boolean? = null

    /**
     * The data flags of the bands FT8/FT4 uses (both in satellite mode), read
     * then set to [on], the modes untouched; returns what was read, null when
     * the rig did not say.
     */
    suspend fun posDonnees(on: Boolean): EtatDonnees? = null

    /** Puts back the data flags [posDonnees] read. */
    suspend fun remetDonnees(e: EtatDonnees) {}
}

/** An Icom satellite rig on CI-V (IC-9700, IC-9100, IC-910H). */
class PosteCatCiv(private val cat: CivController) : PosteCat {
    override val paire = false
    override val basculesSub: Long get() = cat.basculesSub

    /** The uplink's mode written at the last arming in satellite mode (null: another layout), checked again by [verifieModes]. */
    @Volatile private var monteeArmee: ModePoste? = null

    /**
     * The uplink (SUB in satellite mode) read again after the arming's frequencies, and its mode written again if it moved: the
     * arming writes the modes first, and a frequency that moves a band to another one may bring back that band's last mode (CW
     * left from an earlier CW session). The downlink is the Doppler loop's own check (every 2 s); SUB is looked at only here,
     * once a few rounds after an arming, never while keyed (see [fr.f4ioz.satcombo.station.StationCat]).
     */
    override suspend fun verifieModes(): Boolean {
        // Once per arming, the first look after it: a later change (the CW tab's uplink in CW, the operator's hand) is not undone.
        val m = monteeArmee ?: return true
        monteeArmee = null
        if (cat.readSatelliteMode() != true) return true
        cat.selectMainSub(true)
        try {
            val lu = cat.readMode() ?: return true
            if (lu == m.civ) return true
            cat.setModeData(m.civ, m.donnees)
            return false
        } finally { cat.selectMainSub(false) }
    }

    override suspend fun arme(disposition: DispositionSat, descente: ModePoste, montee: ModePoste, ctcssDixiemes: Int) {
        monteeArmee = null
        when (disposition) {
            DispositionSat.CROSS_BAND -> {
                monteeArmee = montee
                cat.setSatelliteMode(true)
                cat.setSplitOn(false)
                // SUB = uplink: mode + CTCSS while selected.
                cat.selectMainSub(true)
                cat.setModeData(montee.civ, montee.donnees)
                if (ctcssDixiemes > 0) {
                    cat.setToneFreq(ctcssDixiemes); cat.setToneOn(true)
                } else cat.setToneOn(false)
                // MAIN = downlink: mode; finish on MAIN.
                cat.selectMainSub(false)
                cat.setModeData(descente.civ, descente.donnees)
            }
            DispositionSat.SAME_BAND -> {
                // ISS V/V etc.: sat mode OFF, split ON, RX=VFO A, TX=VFO B.
                cat.armSameBandSplit()
                cat.selectVfo(true)
                cat.setModeData(montee.civ, montee.donnees)
                if (ctcssDixiemes > 0) {
                    cat.setToneFreq(ctcssDixiemes); cat.setToneOn(true)
                } else cat.setToneOn(false)
                cat.selectVfo(false)
                cat.setModeData(descente.civ, descente.donnees)
            }
            DispositionSat.BEACON -> {
                // Receive-only: sat mode off, tune downlink on MAIN only.
                cat.setSatelliteMode(false)
                cat.setSplitOn(false)
                cat.setToneOn(false)
                cat.selectMainSub(false)
                cat.setModeData(descente.civ, descente.donnees)
            }
        }
    }

    override suspend fun lisPoste(): LecturePosteCat? {
        val rx = cat.readFrequency() ?: return null
        // Satellite mode: MAIN and SUB cannot both be read without selecting a band (a command that changes the rig): the dial in use only.
        if (cat.readSatelliteMode() == true) return LecturePosteCat(rx, null)
        val tx = if (cat.readSplit() == true) cat.readVfoFreq(unselected = true) else null
        return LecturePosteCat(rx, tx)
    }

    override fun oublieBandes() = cat.forgetBands()

    override val modelePuissance: String get() = cat.modele.id

    /** `14 0A` on the band that transmits (SUB in satellite mode, selected for the read and MAIN put back). */
    override suspend fun lisPuissance(hz: Long?): PuissancePoste? =
        cat.readRfPowerTx()?.let { PuissancePostes.deIcom(cat.modele.id, it, hz) }

    override suspend fun ramenePuissance(w: Double, hz: Long?): Boolean {
        val n = PuissancePostes.niveauIcom(cat.modele.id, w, hz) ?: return false
        return cat.setRfPowerTx(n) && (cat.readRfPowerTx()?.let { it <= n } == true)
    }

    override suspend fun lisDescente(memeBande: Boolean): Long? =
        if (memeBande) cat.readVfoAFrequency() else cat.readMainFrequency()

    override suspend fun ecrisDescente(hz: Long) { cat.readMainFrequency(); cat.setFrequency(hz) }

    override suspend fun ecrisCouple(descente: Long, montee: Long, memeBande: Boolean) {
        if (memeBande) cat.setSplitPair(descente, montee) else cat.setSatellitePair(descente, montee)
    }

    override suspend fun ecrisMontee(montee: Long, memeBande: Boolean) {
        if (memeBande) cat.setSplitUplink(montee) else cat.setUplink(montee)
    }

    override suspend fun lisMode(): Int? = cat.readMode()

    override suspend fun ecrisMode(civ: Int, donnees: Boolean) { cat.setModeData(civ, donnees) }

    override val donneesPossibles: Boolean get() = cat.modele.donnees

    override suspend fun lisDonnees(): Boolean? = cat.readDataMode()

    /**
     * In satellite mode both bands, SUB then MAIN, ending on MAIN (the
     * operator's dial): 07 D1, 1A 06 (read), 1A 06 01 01, 07 D0, 1A 06,
     * 1A 06 01 01. Out of it, the VFO in use: 1A 06, 1A 06 01 01. The
     * 0x26 shortcut is refused in satellite mode (see [CivController.setDataMode]).
     */
    override suspend fun posDonnees(on: Boolean): EtatDonnees? {
        if (!cat.modele.donnees) return null
        val sat = cat.readSatelliteMode() ?: return null
        if (!sat) {
            val avant = cat.readDataMode() ?: return null
            cat.setDataMode(on)
            return EtatDonnees(false, avant)
        }
        cat.selectMainSub(true)
        val sub = cat.readDataMode()
        cat.setDataMode(on)
        cat.selectMainSub(false)
        val main = cat.readDataMode()
        cat.setDataMode(on)
        if (main == null && sub == null) return null
        return EtatDonnees(true, main ?: false, sub ?: false)
    }

    override suspend fun remetDonnees(e: EtatDonnees) {
        if (!cat.modele.donnees) return
        val sat = cat.readSatelliteMode() ?: e.satellite
        if (sat) {
            cat.selectMainSub(true)
            cat.setDataMode(e.secondaire ?: e.principale)
            cat.selectMainSub(false)
        }
        cat.setDataMode(e.principale)
    }
}

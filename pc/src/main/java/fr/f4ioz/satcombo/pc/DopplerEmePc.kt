/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.data.Observer
import fr.f4ioz.satcombo.domain.EmeLune
import fr.f4ioz.satcombo.location.Maidenhead
import fr.f4ioz.satcombo.plateforme.Stockage
import org.json.JSONObject
import kotlin.concurrent.thread

/**
 * The Doppler of the Moon followed on the rig (EME tab, « Écho · Doppler »). The rig is put in split (VFO A receives, VFO B sends, outside
 * the satellite mode) and its two frequencies follow the Moon:
 *  - **mon écho**: the receiver follows my own echo's Doppler (the two-way shift), the transmitter stays on the nominal frequency: my echo
 *    falls on the nominal frequency and so does the station that does the same;
 *  - **chez le DX**: the receiver the same, and the transmitter is pre-compensated by half the difference of the two stations' Doppler,
 *    so that the correspondent, whose receiver follows his own echo, hears me on his nominal frequency.
 * The frequencies are written by the station's CAT loop ([StationPc]), never while the rig is keyed and never while a satellite's Doppler
 * is driving the rig. Off at every start; switched on by a gesture of this PC's page.
 */
class DopplerEmePc(
    private val stockage: Stockage,
    private val observateur: () -> Observer?,
    /** Gives the targets (RX Hz, TX Hz) to the station's loop; null: nothing to write. */
    private val cible: (Pair<Long, Long>?) -> Unit,
    /** What the station says about the last write: empty when all is well, else why not. */
    private val etatStation: () -> String,
    private val appliquee: () -> Pair<Long, Long>?,
    private val horloge: () -> Long = System::currentTimeMillis,
) {
    /** "echo" or "dx". */
    var mode: String
        get() = stockage.getString("pc_eme_dop_mode", "echo").takeIf { it == "echo" || it == "dx" } ?: "echo"
        set(v) { if (v == "echo" || v == "dx") stockage.edit().putString("pc_eme_dop_mode", v).apply() }
    /** The nominal frequency (Hz): the EME frequency, where the signals should fall. */
    var nominalHz: Long
        get() = stockage.getLong("pc_eme_dop_nominal", 144_125_000L).coerceIn(50_000_000L, 24_000_000_000L)
        set(v) { stockage.edit().putLong("pc_eme_dop_nominal", v.coerceIn(50_000_000L, 24_000_000_000L)).apply() }
    var dx: String
        get() = stockage.getString("pc_eme_dop_dx", "") ?: ""
        set(v) { stockage.edit().putString("pc_eme_dop_dx", v.trim().uppercase().take(8)).apply() }

    @Volatile var actif = false; private set
    @Volatile var raison = ""; private set
    @Volatile private var rx = 0L
    @Volatile private var tx = 0L
    @Volatile private var dopMe = 0.0
    @Volatile private var dopDx: Double? = null
    @Volatile private var retourDepuisMs = 0L

    fun demarre(): String? {
        if (observateur() == null) return "position de la station inconnue (Réglages › Station)"
        if (mode == "dx" && dxPosition() == null) return "mode « chez le DX » : il faut le locator du correspondant (4 caractères au moins)"
        actif = true; raison = ""; retourDepuisMs = 0L
        return null
    }

    /** Switches off and puts the rig back on the nominal frequency, both VFOs. */
    fun arrete(pourquoi: String = "arrêté") {
        if (!actif) return
        actif = false; raison = pourquoi
        retourDepuisMs = horloge()
        cible(nominalHz to nominalHz)
    }

    private fun dxPosition(): Pair<Double, Double>? = dx.takeIf { it.length >= 4 }?.let { runCatching { Maidenhead.centre(it) }.getOrNull() }

    /** Every second: the targets from the orbit, handed to the station. */
    fun tic() {
        val t = horloge()
        if (!actif) {
            // The way back: the nominal frequency written once, then the station is left alone.
            if (retourDepuisMs != 0L && (appliquee() == nominalHz to nominalHz || t - retourDepuisMs > 15_000L)) { cible(null); retourDepuisMs = 0L }
            return
        }
        val o = observateur() ?: run { arrete("position inconnue"); return }
        val f = nominalHz / 1e6
        dopMe = EmeLune.point(o.latDeg, o.lonDeg, o.altMeters, t, f).dopplerHz
        val base = nominalHz
        rx = base + Math.round(dopMe)
        if (mode == "dx") {
            val (la, lo) = dxPosition() ?: run { arrete("locator du correspondant manquant"); return }
            val d = EmeLune.point(la, lo, 0.0, t, f).dopplerHz
            dopDx = d
            tx = base + Math.round((d - dopMe) / 2.0)
        } else { dopDx = null; tx = base }
        cible(rx to tx)
    }

    fun demarreBoucle() { thread(isDaemon = true, name = "satme-eme-doppler") { while (true) { runCatching { tic() }; Thread.sleep(1_000) } } }

    /** The two-way Doppler now at the nominal frequency (Hz), for the echo test's expected shift. */
    fun dopplerMaintenant(): Double {
        val o = observateur() ?: return 0.0
        return EmeLune.point(o.latDeg, o.lonDeg, o.altMeters, horloge(), nominalHz / 1e6).dopplerHz
    }

    fun json(): JSONObject = JSONObject().put("ok", true).put("actif", actif).put("mode", mode).put("nominalHz", nominalHz).put("dx", dx)
        .put("rxHz", if (actif) rx else JSONObject.NULL).put("txHz", if (actif) tx else JSONObject.NULL)
        .put("dopplerMoi", Math.round(dopplerMaintenant())).put("dopplerDx", dopDx?.let { Math.round(it) } ?: JSONObject.NULL)
        .put("raison", raison).put("etatPoste", if (actif) etatStation() else "")
        .put("appliquee", appliquee()?.let { JSONObject().put("rx", it.first).put("tx", it.second) } ?: JSONObject.NULL)

    companion object
}

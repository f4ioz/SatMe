/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.domain.EchoLune
import fr.f4ioz.satcombo.plateforme.Stockage
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors

/**
 * The echo test's receiving side (EME tab, « Écho · Doppler »): the sound card's last seconds kept at 12 kHz; when the transmitting side
 * says a tone started ([debutCycle]), the cycle is read 6.5 s later by [EchoLune.analyse] and added to the average. Read only: it
 * transmits nothing (the tone is sent by [Jt65EmissionPc], armed, a click for a series of cycles).
 */
class EchoPc(
    private val stockage: Stockage?,
    /** The echo's round-trip delay expected now (s). */
    private val delaiAttendu: () -> Double = { 2.55 },
    /** How far the echo falls from the tone sent when the receiver is not Doppler-tuned (Hz, the two-way Doppler), 0 when it is. */
    private val decalageAttendu: () -> Double = { 0.0 },
    private val horloge: () -> Long = System::currentTimeMillis,
) {
    var tonHz: Int
        get() = (stockage?.getInt("pc_eme_echo_ton", 1500) ?: 1500).coerceIn(500, 2500)
        set(v) { stockage?.edit()?.putInt("pc_eme_echo_ton", v.coerceIn(500, 2500))?.apply() }

    data class Cycle(val debutMs: Long, val snrDb: Double, val dfHz: Double, val largeurHz: Double, val delaiS: Double, val ok: Boolean)

    private val tampon = FloatArray(TAMPON)
    private var ecrit = 0L            // samples written since the start
    private var dernierMs = 0L        // the time of the last sample written
    private var facteur = 1
    private var somme = 0
    private var dansSomme = 0
    private val moyenne = EchoLune.Moyenne()
    @Volatile private var cycles: List<Cycle> = emptyList()
    @Volatile private var enveloppe: FloatArray = FloatArray(0)
    @Volatile private var spectreMoyen: FloatArray = FloatArray(0)
    @Volatile private var derniereMesure: EchoLune.Mesure? = null
    @Volatile var erreur = ""; private set
    private val fil = Executors.newSingleThreadExecutor { r -> Thread(r, "satme-echo").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } }

    /** Every block of the sound card. */
    @Synchronized fun ecoute(pcm: ShortArray, n: Int, rate: Int) {
        facteur = Math.round(rate / EchoLune.RATE.toDouble()).toInt().coerceAtLeast(1)
        for (i in 0 until n) {
            somme += pcm[i].toInt(); dansSomme++
            if (dansSomme < facteur) continue
            tampon[(ecrit % TAMPON).toInt()] = somme / facteur / 32768f
            ecrit++; somme = 0; dansSomme = 0
        }
        dernierMs = horloge()
    }

    /** The tone sent started at [debutMs]: read the cycle once its 6 s are in. */
    fun debutCycle(debutMs: Long) {
        fil.execute {
            try {
                val attente = debutMs + (EchoLune.CYCLE_S * 1000).toLong() + 400 - horloge()
                if (attente > 0) Thread.sleep(attente)
                val x = extrait(debutMs) ?: return@execute
                val delai = delaiAttendu()
                val ton = tonHz + decalageAttendu()
                val m = EchoLune.analyse(x, ton, delai)
                val sp = EchoLune.spectreFenetre(x, ton, delai)
                moyenne.ajoute(sp, m.delaiS)
                synchronized(this) {
                    cycles = (listOf(Cycle(debutMs, m.snrDb, m.dfHz, m.largeurHz, m.delaiS, m.ok)) + cycles).take(MAX)
                    derniereMesure = m; enveloppe = m.enveloppe
                    moyenne.mesure()?.let { spectreMoyen = it.spectre }
                }
            } catch (e: Exception) { erreur = e.message ?: "erreur" }
        }
    }

    /** The 6 s of audio from [debutMs], by the time of the samples (±50 ms), or null when the card did not give them. */
    @Synchronized private fun extrait(debutMs: Long): FloatArray? {
        val n = (EchoLune.CYCLE_S * EchoLune.RATE).toInt()
        val fin = ecrit - ((horloge() - dernierMs).coerceAtLeast(0) * EchoLune.RATE / 1000)
        val debut = fin - ((dernierMs - debutMs) * EchoLune.RATE / 1000)
        if (dernierMs - debutMs < (EchoLune.CYCLE_S * 1000).toLong() || debut < 0 || ecrit - debut > TAMPON - 100) return null
        return FloatArray(n) { tampon[((debut + it) % TAMPON).toInt()] }
    }

    @Synchronized fun efface() { moyenne.efface(); cycles = emptyList(); enveloppe = FloatArray(0); spectreMoyen = FloatArray(0); derniereMesure = null }

    fun json(): JSONObject {
        val mo = moyenne.mesure()
        fun mj(m: EchoLune.Mesure?) = if (m == null) JSONObject.NULL else JSONObject().put("ok", m.ok).put("snr", m.snrDb).put("df", m.dfHz).put("largeur", m.largeurHz).put("delai", m.delaiS)
        return JSONObject().put("ok", true).put("ton", tonHz).put("delaiAttendu", Math.round(delaiAttendu() * 100) / 100.0)
            .put("decalageAttendu", Math.round(decalageAttendu()).toInt()).put("cyclesMoyenne", moyenne.cycles).put("erreur", erreur)
            .put("derniere", mj(derniereMesure)).put("moyenne", mj(mo))
            .put("spectre", JSONArray(reduit(spectreMoyen, 160))).put("enveloppe", JSONArray(enveloppe.map { Math.round(it * 1e6) / 1e6 }))
            .put("cycles", JSONArray(cycles.take(30).map { JSONObject().put("t", it.debutMs).put("snr", it.snrDb).put("df", it.dfHz).put("largeur", it.largeurHz).put("delai", it.delaiS).put("ok", it.ok) }))
    }

    private fun reduit(a: FloatArray, max: Int): List<Double> {
        if (a.isEmpty()) return emptyList()
        val pas = Math.max(1, a.size / max)
        return (0 until a.size / pas).map { k -> var s = 0.0; for (i in 0 until pas) s += a[k * pas + i]; Math.round(s / pas * 100) / 100.0 }
    }

    companion object {
        const val TAMPON = 20 * EchoLune.RATE
        const val MAX = 100
    }
}

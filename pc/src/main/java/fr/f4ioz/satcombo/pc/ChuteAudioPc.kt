/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.audio.ChuteAudio
import org.json.JSONObject

/**
 * `GET /api/son/chute?source=carte|sdr&depuis=N`: the rows of the audio waterfall ([ChuteAudio]) of the sound the decoders hear.
 * Read only, nothing tuned, nothing sent. A source is watched (one FFT, shared by every page, ten rows a second at most)
 * only while a page asks: [SILENCE_MS] after the last request it is let go and costs nothing.
 */
class ChuteAudioPc(private val diffusion: DiffusionSon, private val horloge: () -> Long = System::currentTimeMillis) {

    private class Suivi(val chute: ChuteAudio, val espion: DiffusionSon.Abonne) { @Volatile var dernier = 0L }

    private val suivis = HashMap<String, Suivi>()

    /** The sources that can be shown (the DATV sound is left alone: watching it would start its local player). */
    fun source(q: String?): String? = when (q) { "carte" -> "carte"; "sdr" -> "sdr"; null, "", "auto" -> "carte"; else -> null }

    @Synchronized fun repond(source: String, depuis: Long): JSONObject {
        val now = horloge()
        val s = suivis.getOrPut(source) {
            val c = ChuteAudio()
            val e = DiffusionSon.Abonne(source) { pcm, n, rate -> c.pousse(pcm, n, rate, horloge()) }
            diffusion.espionne(e)
            Suivi(c, e)
        }
        s.dernier = now
        verifie(now)
        return s.chute.json(depuis, now).put("source", source)
    }

    private var fil: Thread? = null

    private fun verifie(now: Long) {
        if (fil != null) return
        fil = Thread({
            try {
                while (true) {
                    Thread.sleep(2000)
                    synchronized(this) {
                        val t = horloge()
                        suivis.entries.removeAll { (_, s) -> (t - s.dernier > SILENCE_MS).also { fini -> if (fini) diffusion.desespionne(s.espion) } }
                        if (suivis.isEmpty()) { fil = null; return@Thread }
                    }
                }
            } catch (_: InterruptedException) { synchronized(this) { fil = null } }
        }, "satme-chute-audio").apply { isDaemon = true; start() }
    }

    /** How many sources are watched now (tests, the load). */
    @Synchronized fun nombre(): Int = suivis.size

    companion object { const val SILENCE_MS = 6000L }
}

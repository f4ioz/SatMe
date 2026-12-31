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
 * `GET /api/sstv/chutes?p=N&q=N&1=N…`: the SSTV waterfall of every stream at once — the main decoder (`p`), QO-100 in
 * parallel (`q`), each channel open (`1` to `4`) — the rows after number N of each, in `api/son/chute`'s format
 * ([ChuteAudio.json]: one byte a bin, base 64).
 *
 * Each stream's waterfall is made from the sound its own decoder already hears ([SstvPc.chute], fed in its `verse`): one
 * small FFT every [CADENCE_MS] (five rows a second), up to [MAX_HZ]. Set on a decoder only while a page asks; let go
 * [SILENCE_MS] after the last request, or as soon as its stream is gone. Read only: nothing tuned, nothing sent.
 */
class ChutesSstvPc(private val flux: () -> List<Pair<String, Flux>>, private val horloge: () -> Long = System::currentTimeMillis) {

    /** A decoder that can carry a waterfall of its sound. */
    interface Flux { var chute: ChuteAudio? }

    private val suivis = HashMap<Flux, Long>()
    private var fil: Thread? = null

    /** The answer: `flux` → { key → the waterfall's JSON after [depuis]`[key]` }. */
    @Synchronized fun repond(depuis: Map<String, Long>): JSONObject {
        val now = horloge()
        val f = runCatching { flux() }.getOrDefault(emptyList())
        val o = JSONObject()
        for ((cle, d) in f) {
            val c = d.chute ?: ChuteAudio(MAX_HZ, CADENCE_MS).also { d.chute = it }
            suivis[d] = now
            o.put(cle, c.json(depuis[cle] ?: 0L, now))
        }
        // A stream gone (a channel closed): its waterfall let go at once.
        val vus = f.map { it.second }.toSet()
        lache { d, _ -> d !in vus }
        verifie()
        return JSONObject().put("ok", true).put("cadenceMs", CADENCE_MS).put("flux", o)
    }

    /** The decoders that carry a waterfall now (tests, the load). */
    @Synchronized fun nombre(): Int = suivis.size

    /** Let go of the waterfalls no page asked for since [SILENCE_MS]. */
    @Synchronized fun menage() { val now = horloge(); lache { _, t -> now - t > SILENCE_MS } }

    private fun lache(si: (Flux, Long) -> Boolean) {
        suivis.entries.removeAll { (d, t) -> si(d, t).also { if (it) d.chute = null } }
    }

    private fun verifie() {
        if (fil != null) return
        fil = Thread({
            try {
                while (true) {
                    Thread.sleep(2000)
                    synchronized(this) { menage(); if (suivis.isEmpty()) { fil = null; return@Thread } }
                }
            } catch (_: InterruptedException) { synchronized(this) { fil = null } }
        }, "satme-chutes-sstv").apply { isDaemon = true; start() }
    }

    companion object {
        /** Five rows a second: about 13 s in the page's 64 rows. */
        const val CADENCE_MS = 200
        /** The SSTV tones up to the white (2300 Hz) and a little over. */
        const val MAX_HZ = 2800
        const val SILENCE_MS = 10_000L
        /** The keys of the streams, in the page's order. */
        val CLES = listOf("p", "q", "1", "2", "3", "4")
    }
}

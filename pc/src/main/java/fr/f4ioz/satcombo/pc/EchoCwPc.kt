/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.cw.DecodeurCw
import fr.f4ioz.satcombo.cw.EchoCw
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.CopyOnWriteArrayList

/**
 * « Écho de soi » for the CW tab: while a CW message goes out and for a few seconds after it, my own note is searched in the downlink's
 * audio ([EchoCw]), and each message's verdict is kept, pass by pass (the CW pass summary reads them).
 *
 * Listening only: nothing here keys, tunes or writes to the rig. A simulated message went nowhere: no echo is searched for it.
 */
class EchoCwPc(
    /** The last [ms] ms of the downlink's audio, oldest first, and its rate (null: nothing heard lately). */
    private val audio: (Long) -> Pair<FloatArray, Int>?,
    /** The CW tab's last message (`t`, `duree`, `texte`, `wpm`, `simule`), null when none yet. */
    private val dernierEnvoi: () -> JSONObject?,
    /** The pitch my echo should sound at (Hz): the CW note, the Doppler being followed by the rig. */
    private val ton: () -> Int,
    /** The pass now (null when no satellite is followed). */
    private val passage: () -> Passage?,
    private val horloge: () -> Long = System::currentTimeMillis,
    /** The uplink shift in force (Hz), kept with each echo: the calage on a correspondent follows it. */
    private val txHz: () -> Long = { 0L },
    /** True when a satellite followed is above the horizon (a geostationary one included): only then can an echo come back through it. */
    private val satelliteAuDessus: () -> Boolean = { true },
) {
    /** The satellite followed and its pass ([aosMs] 0: no pass known, as for a geostationary satellite). */
    data class Passage(val sat: String, val catnum: Int, val aosMs: Long, val losMs: Long)

    /** One message sent, and its echo once measured. */
    class Emission(val tMs: Long, val texte: String, val wpm: Int, val simule: Boolean, val catnum: Int = 0) {
        @Volatile var echo: EchoCw.Resultat? = null
        /** The uplink shift when the echo was measured. */
        @Volatile var txHz = 0L
    }

    /** What happened in CW during one pass (or one stretch without a pass). */
    class Session(val sat: String, val catnum: Int, val aosMs: Long, val losMs: Long, val debutMs: Long = 0L) {
        val emissions = CopyOnWriteArrayList<Emission>()
        /** The stations heard (base callsign → best SNR, speed), filled by [entendu]. */
        val stations = java.util.concurrent.ConcurrentHashMap<String, IntArray>()
        @Volatile var derniereMs = 0L
    }

    private val sessions = CopyOnWriteArrayList<Session>()
    @Volatile private var suivi = Long.MIN_VALUE
    @Volatile private var courante: Emission? = null
    @Volatile private var fini = true
    @Volatile private var dernierCalculMs = 0L
    /** The latest verdict (provisional while the message goes out). */
    @Volatile var resultat: EchoCw.Resultat? = null; private set
    @Volatile var provisoire = false; private set
    /** The last message went out with no satellite above the horizon: no echo is searched for it. */
    @Volatile var sansSatellite = false; private set

    /** The session of [p] at [t]: the same satellite and pass, or a new one (without a pass: after [ECART_MS] of nothing). */
    @Synchronized fun session(p: Passage?, t: Long): Session {
        val cat = p?.catnum ?: 0; val aos = p?.aosMs ?: 0L
        val d = sessions.lastOrNull()
        val s = if (d != null && d.catnum == cat && d.aosMs == aos && (aos != 0L || t - d.derniereMs < ECART_MS)) d
            else Session(p?.sat.orEmpty(), cat, aos, p?.losMs ?: 0L, t).also { sessions += it; while (sessions.size > GARDEES) sessions.removeAt(0) }
        s.derniereMs = t
        return s
    }

    /** The sessions kept, the newest last. */
    fun sessions(): List<Session> = sessions.toList()

    /** A few times a second: a new message noted, its echo searched while it goes out and [APRES_MS] after it. */
    fun tic() {
        val m = dernierEnvoi() ?: return
        val t0 = m.optLong("t")
        val now = horloge()
        if (t0 != suivi) {
            suivi = t0
            // No satellite to go through: what is keyed like my message in the audio is the rig's side tone or my own transmitter
            // heard directly, not an echo. Nothing is searched, and the message is counted neither in the pass nor in the summary.
            if (!runCatching { satelliteAuDessus() }.getOrDefault(true)) {
                courante = null; fini = true; resultat = null; provisoire = false; sansSatellite = true
                return
            }
            sansSatellite = false
            val p = runCatching { passage() }.getOrNull()
            val e = Emission(t0, m.optString("texte"), m.optInt("wpm", 20), m.optBoolean("simule", true), p?.catnum ?: 0)
            session(p, now).emissions += e
            courante = e; fini = false; resultat = null; provisoire = false; dernierCalculMs = 0L
        }
        val e = courante ?: return
        if (fini) return
        if (e.simule) { fini = true; return }
        if (now - t0 < 1_500L) return
        val finEcoute = t0 + m.optLong("duree") + APRES_MS
        if (now < finEcoute && now - dernierCalculMs < 1_000L) return
        dernierCalculMs = now
        val r = mesure(e, now)
        resultat = r
        provisoire = now < finEcoute
        if (!provisoire) { e.txHz = runCatching { txHz() }.getOrDefault(0L); e.echo = r; fini = true }
    }

    private fun mesure(e: Emission, now: Long): EchoCw.Resultat? {
        val ms = minOf(now - e.tMs + 500L, GARDE_MS)
        val (pcm, rate) = audio(ms) ?: return null
        val debutS = pcm.size.toDouble() / rate - (now - e.tMs) / 1000.0
        val plan = DecodeurCw.manipulation(e.texte, e.wpm)
        return runCatching { EchoCw.cherche(pcm, pcm.size, rate, plan, debutS, ton().toDouble()) }.getOrNull()
    }

    /** My last echo heard for satellite [catnum] within [ageMaxMs]: its pitch and the uplink shift then (for the calage). */
    fun dernierEchoRecu(catnum: Int, ageMaxMs: Long = ECHO_VALIDE_MS): fr.f4ioz.satcombo.domain.CalageCorrespondant.EchoMesure? {
        val t = horloge()
        val e = sessions.toList().flatMap { it.emissions }.lastOrNull { it.echo?.recu == true && it.catnum == catnum && t - it.tMs <= ageMaxMs } ?: return null
        return fr.f4ioz.satcombo.domain.CalageCorrespondant.EchoMesure(e.echo!!.hz, e.txHz)
    }

    /** A station heard by the skimmer: kept in the session now (its best SNR and its speed). */
    fun entendu(call: String, snr: Int, wpm: Int, p: Passage? = runCatching { passage() }.getOrNull()) {
        if (call.isBlank()) return
        val s = session(p, horloge())
        val v = s.stations.getOrPut(call) { intArrayOf(snr, wpm) }
        if (snr > v[0]) v[0] = snr
        if (wpm > 0) v[1] = wpm
    }

    /**
     * « Bilan CW du passage » (read only): the session holding [t] (default: the latest), its messages and echoes, the stations heard,
     * and the contacts noted in CW meanwhile ([qsos]: from, to, catalogue number → callsigns).
     */
    fun bilan(t: Long?, qsos: (Long, Long, Int) -> List<String>): JSONObject {
        val l = sessions.toList()
        val s = (if (t != null) l.lastOrNull { t >= minOf(it.debutMs, it.aosMs.takeIf { a -> a > 0 } ?: it.debutMs) && t <= maxOf(it.derniereMs, it.losMs) } else null)
            ?: l.lastOrNull() ?: return JSONObject().put("ok", false).put("erreur", "rien en CW depuis le démarrage de SatMe-PC")
        val de = if (s.aosMs > 0) minOf(s.aosMs, s.debutMs) else s.debutMs
        val a = maxOf(s.losMs, s.derniereMs)
        val em = s.emissions.map { e -> val r = e.echo
            fr.f4ioz.satcombo.domain.BilanPassageCw.Emission(e.tMs, e.texte, e.simule, r?.recu, r?.contrasteDb, r?.decalageHz) }
        val st = s.stations.entries.map { (c, v) -> fr.f4ioz.satcombo.domain.BilanPassageCw.Station(c, v[0], v[1]) }
        val q = runCatching { qsos(de, a + 10 * 60_000L, s.catnum) }.getOrDefault(emptyList())
        return fr.f4ioz.satcombo.domain.BilanPassageCw.json(fr.f4ioz.satcombo.domain.BilanPassageCw.bilan(s.sat, de, a, em, st, q))
    }

    fun json(): JSONObject {
        val r = resultat
        val e = courante
        val s = sessions.lastOrNull()
        val controle = r != null && r.recu && r.delaiMs <= DELAI_CONTROLE_MS
        val o = JSONObject().put("ok", true).put("texte", when {
                sansSatellite -> "pas de satellite : l'écho n'est pas cherché"
                e?.simule == true -> "simulation : rien n'est parti, pas d'écho à chercher"
                controle -> EchoCw.texte(r) + ", délai quasi nul : note de contrôle du poste ? coupe-la"
                else -> EchoCw.texte(r) })
            .put("provisoire", provisoire).put("simule", e?.simule ?: false).put("sansSatellite", sansSatellite).put("controle", controle)
        if (r != null && !sansSatellite) o.put("recu", r.recu).put("db", Math.round(r.contrasteDb)).put("decalage", Math.round(r.decalageHz)).put("delai", r.delaiMs).put("faible", EchoCw.faible(r))
        if (s != null) {
            val reelles = s.emissions.filter { !it.simule }
            o.put("passage", JSONObject().put("sat", s.sat).put("emissions", reelles.size).put("simulees", s.emissions.size - reelles.size)
                .put("echos", reelles.count { it.echo?.recu == true })
                .put("liste", JSONArray(reelles.takeLast(8).map { x -> JSONObject().put("t", x.tMs).put("texte", EchoCw.texte(x.echo)) })))
        }
        return o
    }

    companion object {
        /** How long after the message's end its echo is still searched (ms). */
        const val APRES_MS = 3_000L
        /**
         * An echo heard with a delay this short (ms) is flagged as probably the rig's side tone: a real one has the satellite's round
         * trip (LEO 5 to 30 ms, QO-100 about 250 ms) on top of the sound card's latency. The delay cannot tell them apart reliably for
         * a LEO satellite (the card's own latency is of the same order), so this only adds a hint; nothing is rejected.
         */
        const val DELAI_CONTROLE_MS = 15
        /** The longest audio read (ms): what the alignment's ring keeps. */
        const val GARDE_MS = (AlignementMonteePc.GARDE_S * 1000L) - 500L
        /** Without a pass, a stretch ends after this long without a message (ms). */
        const val ECART_MS = 30 * 60_000L
        const val GARDEES = 6
        /** An echo serves the calage this long (ms). */
        const val ECHO_VALIDE_MS = 5 * 60_000L
    }
}

/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import com.fazecast.jSerialComm.SerialPort
import fr.f4ioz.satcombo.cw.DecodeurCw
import fr.f4ioz.satcombo.plateforme.Stockage
import org.json.JSONArray
import org.json.JSONObject
import kotlin.concurrent.thread

/**
 * The CW keyed on the rig itself (a straight key or a paddle plugged into the IC-9700, the TS-2000…), read two ways, the
 * operator's choice:
 *  - **audio**: the rig's side tone on the sound card, read by a decoder listening to that note only;
 *  - **serial line**: the key wired to a control line (CTS, DSR, DCD or RI) of a USB serial adapter. SatMe reads the contact about
 *    a thousand times a second, so the dots and dashes are exact, and decodes them with the same decoder as the audio.
 * Read only: nothing is ever written to the rig or to the adapter. The adapter's own outputs (RTS, DTR) are kept low.
 */
class ManipCwPc(private val stockage: Stockage, private val horloge: () -> Long = System::currentTimeMillis) {

    /** From the key's contact, as a note: the same decoder reads it as reads the sound (8 kHz, 700 Hz in memory only). */
    class CleVersTexte(private val sortie: (String) -> Unit) {
        private val decodeur = DecodeurCw(RATE, sortie, TON)
        private var dernierMs = -1L
        private var bas = false
        @Volatile var marque = false; private set
        val wpm: Int get() = decodeur.wpm

        /** The key is [basNow] at [tMs]: the time since the last call is rendered in the state it had. */
        fun etat(basNow: Boolean, tMs: Long) {
            if (dernierMs < 0) { dernierMs = tMs; bas = basNow; marque = basNow; return }
            var n = ((tMs - dernierMs) * RATE / 1000).toInt()
            if (n > 0) {
                dernierMs += n * 1000L / RATE
                var i = 0
                val bloc = ShortArray(512)
                while (n > 0) {
                    val k = minOf(n, bloc.size)
                    for (j in 0 until k) bloc[j] = if (bas) (Math.sin(2 * Math.PI * TON * (i + j) / RATE) * 20000).toInt().toShort() else 0
                    decodeur.ecoute(bloc, k); n -= k; i += k
                }
            }
            bas = basNow; marque = basNow
        }
    }

    // ------------------------------------------------------------ settings (this PC's)

    /** "aucune", "audio" (the side tone on the sound card) or "serie" (the key on a control line). */
    var source: String
        get() = stockage.getString("pc_cwk_source", "aucune").takeIf { it in SOURCES } ?: "aucune"
        set(v) { if (v in SOURCES) { stockage.edit().putString("pc_cwk_source", v).apply(); redemarre() } }
    var port: String
        get() = stockage.getString("pc_cwk_port", "") ?: ""
        set(v) { stockage.edit().putString("pc_cwk_port", v.take(200)).apply(); redemarre() }
    var ligne: String
        get() = stockage.getString("pc_cwk_ligne", "CTS").takeIf { it in LIGNES } ?: "CTS"
        set(v) { if (v in LIGNES) { stockage.edit().putString("pc_cwk_ligne", v).apply(); redemarre() } }
    /** The key down reads as the line low (a contact to the ground that pulls the line) or high. */
    var inverse: Boolean
        get() = stockage.getBoolean("pc_cwk_inverse", false)
        set(v) { stockage.edit().putBoolean("pc_cwk_inverse", v).apply() }
    /** The side tone's pitch (Hz) the audio reading listens to. */
    var tonHz: Int
        get() = stockage.getInt("pc_cwk_ton", 700).coerceIn(300, 1000)
        set(v) { stockage.edit().putInt("pc_cwk_ton", v.coerceIn(300, 1000)).apply(); audio = null }

    // ------------------------------------------------------------ the text read

    private val texte = StringBuilder()
    @Volatile var version = 0L; private set
    @Synchronized fun texte(): String = texte.toString()
    @Synchronized fun efface() { texte.setLength(0); version++ }
    @Synchronized private fun ajoute(s: String) {
        if (s == " " && (texte.isEmpty() || texte.last() == ' ')) return
        texte.append(s)
        if (texte.length > MAX) texte.delete(0, texte.length - MAX)
        version++
    }

    // ------------------------------------------------------------ the audio reading

    @Volatile private var audio: DecodeurCw? = null
    @Volatile private var rateAudio = 0
    @Volatile private var marqueAudio = false

    /** The sound card's block (called for every block): read only when the source is « audio ». */
    fun ecouteAudio(pcm: ShortArray, n: Int, rate: Int) {
        if (source != "audio") return
        val d = audio?.takeIf { rateAudio == rate } ?: DecodeurCw(rate, { ajoute(it) }, tonHz).also { audio = it; rateAudio = rate }
        d.ecoute(pcm, n)
        marqueAudio = d.marque
    }

    // ------------------------------------------------------------ the serial line reading

    @Volatile var erreur = ""; private set
    @Volatile var ouvert = false; private set
    @Volatile private var generation = 0
    private val cle = CleVersTexte { ajoute(it) }

    private fun redemarre() { generation++; audio = null; erreur = "" }

    /** The reading thread: opens the chosen port when the source is « serie », reads the line, closes when the choice changes. */
    fun demarre() {
        thread(isDaemon = true, name = "satme-cw-cle") {
            while (true) {
                val g = generation
                if (source == "serie" && port.isNotBlank() && !PortsSeriePc.sansSerie() && !ModeDemo.actif) {
                    runCatching { lis(g) }.onFailure { erreur = it.message ?: "erreur" }
                    ouvert = false
                }
                runCatching { Thread.sleep(if (source == "serie") 3000 else 500) }
            }
        }
    }

    private fun lis(g: Int) {
        val p = SerialPort.getCommPort(port)
        // Read only: the adapter's outputs stay low whatever opens or closes.
        p.clearRTS(); p.clearDTR()
        if (!p.openPort()) { erreur = "port $port : ouverture refusée (déjà pris par un autre réglage de SatMe ? droits : groupe dialout ?)"; return }
        p.clearRTS(); p.clearDTR()
        ouvert = true; erreur = ""
        val l = ligne
        var stable = false; var candidat = false; var depuis = 0L
        try {
            while (g == generation && source == "serie") {
                val t = horloge()
                val lu = when (l) { "CTS" -> p.cts; "DSR" -> p.dsr; "DCD" -> p.dcd; else -> p.ri } != inverse
                if (lu != candidat) { candidat = lu; depuis = t }
                // A contact bounces: the new state counts once it has stayed 3 ms.
                if (candidat != stable && t - depuis >= DEBOUNCE_MS) stable = candidat
                cle.etat(stable, t)
                Thread.sleep(1)
            }
        } finally { runCatching { p.closePort() } }
    }

    // ------------------------------------------------------------ the page

    fun ports(): List<String> = if (PortsSeriePc.sansSerie() || ModeDemo.actif) emptyList()
        else runCatching { PortsSeriePc.chemins() }.getOrDefault(emptyList())

    fun json(avecPorts: Boolean = true): JSONObject {
        val o = JSONObject().put("ok", true).put("source", source).put("port", port).put("ligne", ligne).put("inverse", inverse)
            .put("ton", tonHz).put("ouvert", ouvert).put("erreur", erreur).put("version", version).put("texte", texte().takeLast(600))
            .put("marque", if (source == "serie") cle.marque else marqueAudio)
            .put("wpm", if (source == "serie") cle.wpm else audio?.wpm ?: 0)
            .put("lignes", JSONArray(LIGNES))
        if (avecPorts) o.put("ports", JSONArray(ports()))
        return o
    }

    companion object {
        val SOURCES = setOf("aucune", "audio", "serie")
        val LIGNES = listOf("CTS", "DSR", "DCD", "RI")
        const val RATE = 8000
        const val TON = 700
        const val MAX = 2000
        const val DEBOUNCE_MS = 3L
    }
}

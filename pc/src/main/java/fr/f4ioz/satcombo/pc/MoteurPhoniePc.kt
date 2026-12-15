/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.phonie.ProtocolePhonie
import fr.f4ioz.satcombo.phonie.ProtocolePhonie.Message
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStream
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** The speech recogniser, as [PhoniePc] sees it: started, asked, stopped. */
interface MoteurPhonie {
    /** Loads the model; the engine's [Message.Pret], or an exception saying why not. */
    fun demarre(): Message.Pret
    /** One piece of voice: the answer ([Message.Reponse] or [Message.Erreur]); an exception when the engine died. */
    fun transcrit(id: Long, pcm: FloatArray, langue: String, traduire: Boolean): Message
    /** The same, the translation into [cible] (a language code; "" or "whisper": Whisper's English). */
    fun transcrit(id: Long, pcm: FloatArray, langue: String, traduire: Boolean, cible: String): Message = transcrit(id, pcm, langue, traduire)
    /** The same, Whisper told ham radio's words first ([prompt]: its « initial_prompt », [mots]: its « hotwords »). */
    fun transcrit(id: Long, pcm: FloatArray, langue: String, traduire: Boolean, cible: String, prompt: String, mots: String): Message =
        transcrit(id, pcm, langue, traduire, cible)
    /**
     * [textes] translated from [de] into [cible], each on its own, in one exchange (the subtitles' lines: each line carries its own
     * text's translation); null when the engine cannot (an older helper, a pair missing, an error): the caller keeps its old way.
     */
    fun traduit(id: Long, textes: List<String>, de: String, cible: String): List<String>? = null
    /** How the sound is prepared and decoded from now on ([OptionsStt]); engines that do not know it ignore it. */
    fun options(o: OptionsStt) {}
    fun arrete()
}

/**
 * What the subtitles ask of the engine beyond the text: [nettoyer] the sound cleaned first (voice band, light denoising, gentle AGC, and
 * silence where nothing is modulated, so nothing is written in the hiss), [ameliore] the improved decoding settings, [langues] a short list
 * the language is found among when none is imposed (empty: the engine's own choice among all, as for QO-100).
 */
data class OptionsStt(val nettoyer: Boolean = false, val ameliore: Boolean = false, val langues: List<String> = emptyList(),
                      /** Only the voice band and a gentle denoising (« Traduction parlée »: light, nothing silenced, no AGC). */
                      val leger: Boolean = false)

/**
 * The helper as a child process: frames on its stdin, JSON lines on its
 * stdout ([ProtocolePhonie]); what it says on stderr kept (its last lines
 * explain a crash).
 */
class MoteurProcessus(
    private val commande: List<String>,
    private val environnement: Map<String, String> = emptyMap(),
    private val delaiChargementMs: Long = 300_000L,
    /** The words' own times asked of the engine too (the film's subtitles). */
    private val horodateMots: Boolean = false,
    /** The subtitles' sensitivity (0 strict … 1 faint speech kept), told to the engine; negative: not told. */
    private val sensibilite: Double = -1.0,
) : MoteurPhonie {

    @Volatile private var optionsStt = OptionsStt()
    override fun options(o: OptionsStt) { optionsStt = o }

    @Volatile private var processus: Process? = null
    private var entree: OutputStream? = null
    private val lignes = LinkedBlockingQueue<String>()
    private val erreurs = ArrayDeque<String>()

    /** The last lines on its stderr. */
    fun dernieresErreurs(): List<String> = synchronized(erreurs) { erreurs.toList() }

    override fun demarre(): Message.Pret {
        val pb = ProcessBuilder(commande)
        pb.environment().putAll(environnement)
        val p = runCatching { pb.start() }.getOrElse { throw IllegalStateException("Python introuvable ou ne démarre pas : ${commande.firstOrNull()} (${it.message})") }
        processus = p
        entree = p.outputStream
        thread(isDaemon = true, name = "satme-phonie-sortie") {
            runCatching { BufferedReader(InputStreamReader(p.inputStream, Charsets.UTF_8)).forEachLine { lignes.put(it) } }
            lignes.put(FIN)
        }
        thread(isDaemon = true, name = "satme-phonie-erreurs") {
            runCatching {
                BufferedReader(InputStreamReader(p.errorStream, Charsets.UTF_8)).forEachLine { l ->
                    synchronized(erreurs) { erreurs.addLast(l.take(400)); while (erreurs.size > 40) erreurs.removeFirst() }
                }
            }
        }
        val fin = System.currentTimeMillis() + delaiChargementMs
        while (true) {
            val reste = fin - System.currentTimeMillis()
            if (reste <= 0) { arrete(); throw IllegalStateException("le modèle ne se charge pas (plus de ${delaiChargementMs / 1000} s)") }
            val l = lignes.poll(reste, TimeUnit.MILLISECONDS) ?: continue
            if (l == FIN) { p.waitFor(2, TimeUnit.SECONDS); throw IllegalStateException(raisonArret()) }
            when (val m = ProtocolePhonie.lit(l)) {
                is Message.Pret -> return m
                is Message.Erreur -> { arrete(); throw IllegalStateException(m.texte) }
                else -> {}
            }
        }
    }

    override fun transcrit(id: Long, pcm: FloatArray, langue: String, traduire: Boolean): Message = transcrit(id, pcm, langue, traduire, "")

    override fun transcrit(id: Long, pcm: FloatArray, langue: String, traduire: Boolean, cible: String): Message =
        transcrit(id, pcm, langue, traduire, cible, "", "")

    override fun transcrit(id: Long, pcm: FloatArray, langue: String, traduire: Boolean, cible: String, prompt: String, mots: String): Message {
        val o = entree ?: throw IllegalStateException("moteur arrêté")
        runCatching { o.write(ProtocolePhonie.trame(id, pcm, langue, traduire, cible, prompt, mots, horodateMots, sensibilite,
            optionsStt.nettoyer, optionsStt.ameliore, optionsStt.langues, optionsStt.leger)); o.flush() }
            .onFailure { throw IllegalStateException(raisonArret()) }
        // Translating doubles the work; a slow processor takes a few times the piece's length.
        val delai = 60_000L + pcm.size / 16L * (if (traduire) 20 else 10)
        val fin = System.currentTimeMillis() + delai
        while (true) {
            val reste = fin - System.currentTimeMillis()
            if (reste <= 0) { arrete(); throw IllegalStateException("le moteur ne répond plus (${delai / 1000} s)") }
            val l = lignes.poll(reste, TimeUnit.MILLISECONDS) ?: continue
            if (l == FIN) throw IllegalStateException(raisonArret())
            when (val m = ProtocolePhonie.lit(l)) {
                is Message.Reponse -> if (m.id == id) return m
                is Message.Erreur -> if (m.id == id || m.id == null) return m
                else -> {}
            }
        }
    }

    override fun traduit(id: Long, textes: List<String>, de: String, cible: String): List<String>? {
        if (textes.isEmpty()) return emptyList()
        val o = entree ?: return null
        runCatching { o.write(ProtocolePhonie.trameTraduction(id, textes, de, cible)); o.flush() }.onFailure { return null }
        val fin = System.currentTimeMillis() + 60_000L + 2_000L * textes.size
        while (true) {
            val reste = fin - System.currentTimeMillis()
            if (reste <= 0) return null
            val l = lignes.poll(reste, TimeUnit.MILLISECONDS) ?: continue
            if (l == FIN) { lignes.put(FIN); return null }
            when (val m = ProtocolePhonie.lit(l)) {
                is Message.Traductions -> if (m.id == id) return m.textes.takeIf { it.size == textes.size && m.langueCible == cible }
                // An older helper takes the frame for (empty) sound: its answer, or its error, under the same number.
                is Message.Reponse -> if (m.id == id) return null
                is Message.Erreur -> if (m.id == id || m.id == null) return null
                else -> {}
            }
        }
    }

    /** Whether the helper still runs. */
    fun vivant(): Boolean = processus?.isAlive == true

    override fun arrete() {
        val p = processus ?: return
        processus = null
        entree = null
        // Its input closed for it to end cleanly, never waited on (a write may be stuck in it), then stopped.
        ArretProcessus.fermePuisArrete(p, 1_500L, 1_500L)
    }

    /** Why it stopped: its exit code and the last line it wrote on stderr. */
    private fun raisonArret(): String {
        val p = processus
        val code = p?.let { runCatching { if (it.waitFor(2, TimeUnit.SECONDS)) it.exitValue() else null }.getOrNull() }
        val derniere = dernieresErreurs().lastOrNull { it.isNotBlank() && !it.startsWith(" ") }?.trim().orEmpty()
        return "le moteur s'est arrêté" + (code?.let { " (code $it)" } ?: "") + (if (derniere.isNotEmpty()) " : $derniere" else "")
    }

    private companion object { const val FIN = "\u0000fin" }
}

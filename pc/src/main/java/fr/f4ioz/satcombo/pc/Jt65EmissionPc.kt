/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.cw.emission.RegleCw
import fr.f4ioz.satcombo.domain.Ft8Onde
import fr.f4ioz.satcombo.domain.Jt65
import fr.f4ioz.satcombo.plateforme.Stockage
import org.json.JSONArray
import org.json.JSONObject
import kotlin.concurrent.thread

/**
 * JT65 on the air for EME, from the EME tab, through the rig SatMe already keys ([EmissionPostePc]: its PTT, its time-out, its
 * guards, the sound by the rig's USB card): **no arming by hand** (ready as soon as a callsign is set),
 * **simulation by default** (nothing keyed, the sound made and thrown away), **one click, one message**: the message chosen is sent in
 * the next period of the minute parity asked (first or second period), once, or [repetitions] times — one every two minutes, each
 * announced, never more than [REPETITIONS_MAX], never without the count being chosen by the click. STOP, Escape, a refusal, a guard
 * cut the key at once. Nothing answers, nothing calls by itself.
 *
 * The message goes into the rig as audio (sync tone at 1270.5 Hz plus the chosen offset): the rig's data mode (USB-D) carries it.
 * The rig's frequency is the operator's (the EME dial, Doppler included): SatMe keys only inside the rig's amateur bands and refuses
 * while a satellite's Doppler loop is writing the rig's frequency.
 */
class Jt65EmissionPc(
    private val stockage: Stockage,
    private val armement: ArmementSession,
    private val poste: EmissionPostePc?,
    private val moi: () -> String,
    private val carre: () -> String,
    /** The rig's transmit frequency (Hz), null when unknown. */
    private val frequenceTx: () -> Long?,
    /** A satellite is being followed by the rig (its Doppler loop owns the frequency). */
    private val satelliteSuivi: () -> Boolean = { false },
    /** The PC's clock against the stations' (s), null when unknown. */
    private val decalageHorloge: () -> Double? = { null },
    private val horloge: () -> Long = System::currentTimeMillis,
    val cadence: Int = 48_000,
) {
    /** What is being sent. */
    class Emission(val texte: String, val type: String, val pcm: ShortArray, val debutSonMs: Long, val simule: Boolean, val ooo: Boolean) {
        @Volatile var pousses = 0
        @Volatile var finSonMs = 0L
    }

    // ------------------------------------------------------------ settings (this PC's, never armed by them)

    /** Simulation: on by default, off only by an explicit gesture of the page. */
    var simulation: Boolean
        get() = stockage.getBoolean("pc_eme_tx_simulation", true)
        set(v) { stockage.edit().putBoolean("pc_eme_tx_simulation", v).apply(); if (v != simule) arrete("voie changée") }
    /** The level of the sound sent (dB below full scale). */
    var niveauDb: Int
        get() = stockage.getInt("pc_eme_tx_niveau", -12).coerceIn(-40, -3)
        set(v) { stockage.edit().putInt("pc_eme_tx_niveau", v.coerceIn(-40, -3)).apply() }
    /** The sync tone's offset from 1270.5 Hz (Hz): where the signal sits in the rig's passband. */
    var dfHz: Int
        get() = stockage.getInt("pc_eme_tx_df", 0).coerceIn(-400, 400)
        set(v) { stockage.edit().putInt("pc_eme_tx_df", v.coerceIn(-400, 400)).apply() }
    /** 1, 2, 4: sub-mode A, B, C. */
    var sousMode: Int
        get() = stockage.getInt("pc_eme_tx_m", 2).let { if (it == 1 || it == 2 || it == 4) it else 2 }
        set(v) { if (v == 1 || v == 2 || v == 4) stockage.edit().putInt("pc_eme_tx_m", v).apply() }
    /** The rig's data mode (USB-D) carries the sound (on by default, as FT8/FT4's). */
    var donnees: Boolean
        get() = stockage.getBoolean("pc_eme_tx_donnees", true)
        set(v) { stockage.edit().putBoolean("pc_eme_tx_donnees", v).apply() }

    private val simule: Boolean get() = simulation || ModeDemo.actif

    // ------------------------------------------------------------ state

    @Volatile private var attenteDebutSonMs = 0L
    @Volatile private var attente: Programme? = null
    @Volatile var enCours: Emission? = null; private set
    @Volatile var restantes = 0; private set
    @Volatile var raison = ""; private set
    @Volatile var erreur = ""; private set
    @Volatile var envois = 0; private set
    private val historique = java.util.concurrent.CopyOnWriteArrayList<JSONObject>()

    /** One message armed for its period (and the count of times still to go). */
    private class Programme(val texte: String, val type: String, val paire: Boolean, val court: String?, val ooo: Boolean, val echo: Boolean = false)

    /** Called when an echo tone's sound starts (epoch ms): the echo test's receiving side reads that cycle 6.4 s later. */
    @Volatile var auDebutEcho: ((Long) -> Unit)? = null

    /** The echo test's tone (Hz in the rig's audio). */
    var echoHz: Int
        get() = stockage.getInt("pc_eme_echo_ton", 1500).coerceIn(500, 2500)
        set(v) { stockage.edit().putInt("pc_eme_echo_ton", v.coerceIn(500, 2500)).apply() }

    /** The data mode wanted by the station's loop (the rig switched to USB-D) while something is armed and the way is real. */
    val veutDonnees: Boolean get() = donnees && !simule && (attente != null || enCours != null)

    enum class Etat(val id: String) { DESARMEE("desarmee"), ARMEE("armee"), ATTENTE("attente"), EMISSION("emission") }

    fun etat(): Etat = when {
        enCours != null -> Etat.EMISSION
        attente != null -> Etat.ATTENTE
        armement.armee -> Etat.ARMEE
        else -> Etat.DESARMEE
    }

    /** The message of a button: « cq », « reponse », « ooo », « ro », « rrr », « 73 », or a free standard text. */
    fun compose(type: String, dx: String, libre: String): Triple<String?, String?, Boolean>? {
        val a = moi().trim().uppercase(); val g = carre().trim().uppercase().take(4); val d = dx.trim().uppercase()
        return when (type) {
            "cq" -> if (a.isBlank() || g.length != 4) null else Triple("CQ $a $g", null, false)
            "reponse" -> if (d.isBlank() || a.isBlank() || g.length != 4) null else Triple("$d $a $g", null, false)
            "ooo" -> if (d.isBlank() || a.isBlank() || g.length != 4) null else Triple("$d $a $g", null, true)
            "ro", "rrr" -> Triple(null, type.uppercase(), false)
            "73" -> Triple(null, "73", false)
            "libre" -> if (libre.isBlank()) null else Triple(libre.trim().uppercase(), null, false)
            else -> null
        }
    }

    /**
     * « Send »: [type] of message in the next period of the minute parity [paire] (true: even UTC minutes), [fois] times (one every two
     * minutes). Null when armed for its period, else why not. From a click of this PC's page only ([geste]).
     */
    @Synchronized fun envoie(type: String, dx: String, libre: String, paire: Boolean, fois: Int, geste: Boolean): String? {
        fun refuse(m: String): String { armement.journalise("EME JT65", "refusé : $m"); erreur = m; return m }
        if (!geste) return refuse("l'émission JT65 part d'un clic de la page de ce PC, pas d'une autre origine")
        armement.refus()?.let { return refuse(it) }
        if (attente != null || enCours != null) return refuse("un message part déjà : STOP, ou attendre sa fin")
        val echo = type == "echo"
        val (texte, court, ooo) = if (echo) Triple("ÉCHO", null, false) else compose(type, dx, libre) ?: return refuse("message impossible : l'indicatif du correspondant, ta position (locator) ou le texte manquent")
        if (!echo && texte != null && Jt65.pack(texte.removeSuffix(" OOO")) == null) return refuse("« $texte » ne se code pas en JT65 (deux indicatifs standard et un locator, un report −NN, RO, RRR ou 73)")
        refusPermanent()?.let { return refuse(it) }
        val n = fois.coerceIn(1, if (echo) ECHO_MAX else REPETITIONS_MAX)
        val t = horloge()
        attente = Programme(texte ?: court!!, type, paire, court, ooo, echo)
        attenteDebutSonMs = if (echo) prochainDebutEcho(t) else prochainDebutSon(t, paire)
        restantes = n
        erreur = ""; raison = ""
        armement.journalise((if (echo) "EME écho" else "EME JT65") + (if (simule) " (simulation)" else " (poste)"),
            "armé : « " + (texte ?: court) + (if (ooo) " OOO" else "") + " » · " + (if (echo) "cycles de 6 s" else (if (paire) "1re" else "2e") + " période") + " · " + n + " fois")
        return null
    }

    /** The audio's start in the next period of the parity wanted: a minute boundary at least four seconds ahead, plus one second. */
    internal fun prochainDebutSon(t: Long, paire: Boolean): Long {
        var m = (t + 4_000L) / 60_000L + 1
        while ((m % 2L == 0L) != paire) m++
        // Within the current minute still, if its start is far enough ahead.
        val c = t / 60_000L
        if ((c % 2L == 0L) == paire && c * 60_000L + 1_000L - DELAI_PTT_MS > t + 3_000L) m = c
        return m * 60_000L + (Jt65.DEBUT_S * 1000).toLong()
    }

    /** The echo's next cycle: a 6-second boundary of the UTC clock at least four seconds ahead (the tone starts on it). */
    internal fun prochainDebutEcho(t: Long): Long = ((t + 4_000L) / 6_000L + 1) * 6_000L

    /** Halt: whatever is on the air or waiting goes now, the key released first. From anyone. */
    @Synchronized fun arrete(pourquoi: String = "STOP") {
        val e = enCours
        enCours = null; attente = null; restantes = 0
        if (e != null && !e.simule) runCatching { poste?.relache("EME JT65 : $pourquoi") }
        if (e != null || pourquoi == "STOP") armement.journalise("EME JT65", "arrêt : $pourquoi")
        raison = pourquoi
    }

    /** Why transmitting is refused whatever the period, or null. */
    fun refusPermanent(): String? {
        if (moi().isBlank()) return "indicatif de la station manquant (Réglages › Station)"
        if (carre().trim().length < 4) return "locator de la station manquant (Réglages › Station)"
        decalageHorloge()?.let { if (kotlin.math.abs(it) > 1.5) return "horloge du PC décalée de " + it + " s d'après les stations lues (JT65 veut mieux que ±1,5 s) : mettre le PC à l'heure (NTP)" }
        if (!simule) {
            if (satelliteSuivi()) return "un satellite est suivi par le poste (sa boucle Doppler écrit la fréquence) : l'arrêter avant d'émettre en EME"
            RegleCw.refusFrequence(frequenceTx())?.let { return it }
            val p = poste ?: return "pas de poste pour émettre"
            p.refus()?.let { return it }
        }
        return null
    }

    /** Often (every 20 ms): the guards, the start of the period, the audio paced to the rig, the end. */
    fun tic() {
        val t = horloge()
        val p = attente
        val e = enCours
        if (p == null && e == null) return
        armement.refus()?.let { arrete(it); return }
        refusPermanent()?.let { arrete(it); return }
        if (e == null && p != null) {
            if (t >= attenteDebutSonMs - DELAI_PTT_MS) demarre(p, t)
            return
        }
        e ?: return
        if (!e.simule) {
            val pp = poste ?: return
            pp.vie(CLIENT)
            if (!pp.poste.tenuPar(CLIENT)) { arrete("PTT relâché : " + pp.poste.etat.raison.ifBlank { "garde du poste" }); return }
        }
        if (t >= e.debutSonMs) {
            val voulu = (((t - e.debutSonMs + AVANCE_SON_MS) * cadence) / 1000).toInt().coerceAtMost(e.pcm.size)
            while (e.pousses < voulu) {
                val k = minOf(voulu - e.pousses, BLOC)
                if (!e.simule) poste!!.sonInterne(CLIENT, e.pcm.copyOfRange(e.pousses, e.pousses + k), k, cadence)?.let { err -> arrete("son vers le poste : $err"); return }
                e.pousses += k
            }
        }
        if (e.pousses >= e.pcm.size) {
            if (e.finSonMs == 0L) e.finSonMs = t
            if (t - e.finSonMs >= QUEUE_MS) fini(e, t)
        }
    }

    @Synchronized private fun demarre(p: Programme, t: Long) {
        val rate = cadence
        val amplitude = Math.pow(10.0, niveauDb / 20.0)
        val f0 = Jt65.SYNC_HZ + dfHz
        val m = sousMode
        val onde = if (p.echo) ondeEcho(echoHz.toDouble(), rate, amplitude)
            else if (p.court != null) Jt65.ondeCourte(p.court, f0, m, rate, amplitude)
            else Jt65.onde(p.texte.removeSuffix(" OOO"), f0, m, rate, amplitude, p.ooo)
        if (onde == null) { arrete("message impossible à coder : " + p.texte); return }
        val sim = simule
        if (!sim) {
            val pp = poste ?: run { arrete("pas de poste pour émettre"); return }
            val r = runCatching { pp.appuie(CLIENT, false, "") }.getOrElse { it.message ?: "erreur" }
            if (r != null) { arrete("PTT refusé : $r"); return }
        }
        enCours = Emission(p.texte, p.type, Ft8Onde.pcm(onde), attenteDebutSonMs, sim, p.ooo)
        attente = null
        armement.journalise((if (p.echo) "EME écho" else "EME JT65") + (if (sim) " (simulation)" else " (poste)"), "émission : « " + p.texte + (if (p.ooo) " OOO" else "") + " »")
        if (p.echo) runCatching { auDebutEcho?.invoke(attenteDebutSonMsAvant(t)) }
    }

    /** The start of the tone just begun: the audio's start, kept in the emission. */
    private fun attenteDebutSonMsAvant(@Suppress("UNUSED_PARAMETER") t: Long): Long = enCours?.debutSonMs ?: horloge()

    /** The echo's tone: [hz] for 2.3 s with 20 ms ramps (no click), at [rate]. */
    internal fun ondeEcho(hz: Double, rate: Int, amplitude: Double): FloatArray {
        val n = (fr.f4ioz.satcombo.domain.EchoLune.DUREE_TON_S * rate).toInt()
        val rampe = (0.02 * rate).toInt()
        return FloatArray(n) { i ->
            val a = if (i < rampe) i.toDouble() / rampe else if (i >= n - rampe) (n - 1 - i).toDouble() / rampe else 1.0
            (amplitude * a * Math.sin(2 * Math.PI * hz * i / rate)).toFloat()
        }
    }

    @Synchronized private fun fini(e: Emission, t: Long) {
        if (enCours !== e) return
        enCours = null
        if (!e.simule) runCatching { poste?.relache("fin du message EME JT65") }
        envois++
        historique += JSONObject().put("t", e.debutSonMs).put("texte", e.texte + (if (e.ooo) " OOO" else "")).put("simule", e.simule)
        while (historique.size > 20) historique.removeAt(0)
        restantes--
        if (restantes > 0) {
            // The same period two minutes later: announced, counted, cut by STOP.
            val modele = e.texte
            val echo = e.type == "echo"
            attente = Programme(modele, e.type, (e.debutSonMs / 60_000L) % 2L == 0L, Jt65.COURTS.keys.firstOrNull { it == modele }, e.ooo, echo)
            attenteDebutSonMs = e.debutSonMs + (if (echo) 6_000L else 120_000L)
            raison = "reste " + restantes + " envoi" + (if (restantes > 1) "s" else "")
        } else raison = "message envoyé"
    }

    /** Every 100 ms; the thread of the loop. */
    fun demarreBoucle() {
        thread(isDaemon = true, name = "satme-eme-tx") { while (true) { runCatching { tic() }; Thread.sleep(20) } }
    }

    fun json(): JSONObject {
        val t = horloge()
        val et = etat()
        val o = JSONObject().put("ok", true).put("etat", et.id).put("armee", armement.armee).put("emet", et == Etat.EMISSION)
            .put("indicatif", armement.indicatif ?: JSONObject.NULL)
            .put("simulation", simulation).put("niveau", niveauDb).put("df", dfHz).put("sousMode", sousMode).put("donnees", donnees)
            .put("moi", moi().trim().uppercase()).put("carre", carre().trim().uppercase().take(4)).put("echoHz", echoHz)
            .put("type", enCours?.type ?: attente?.type ?: "")
            .put("raison", raison).put("erreur", erreur).put("envois", envois).put("restantes", restantes)
            .put("pourquoiPas", refusPermanent() ?: "")
            .put("tonHz", Jt65.SYNC_HZ + dfHz).put("largeurHz", Math.round(Jt65.ECART_HZ * 65 * sousMode))
            .put("historique", JSONArray(historique.toList()))
            .put("journal", armement.json().getJSONArray("journal"))
            .put("son", poste?.sonVers() ?: JSONObject())
        attente?.let { a -> o.put("prochain", JSONObject().put("texte", a.texte + (if (a.ooo) " OOO" else "")).put("debutMs", attenteDebutSonMs).put("dansS", Math.max(0, (attenteDebutSonMs - t) / 1000))
            .put("paire", ((attenteDebutSonMs / 60_000L) % 2L == 0L)) ) }
        enCours?.let { e -> o.put("enCours", JSONObject().put("texte", e.texte + (if (e.ooo) " OOO" else "")).put("simule", e.simule)
            .put("ecouleMs", Math.max(0, t - e.debutSonMs)).put("dureeMs", Math.round(e.pcm.size * 1000.0 / cadence))) }
        return o
    }

    companion object {
        const val CLIENT = "satme-eme"
        const val REPETITIONS_MAX = 10
        /** The echo test: at most 20 cycles of 6 s (two minutes of series). */
        const val ECHO_MAX = 20
        const val DELAI_PTT_MS = 450L
        const val AVANCE_SON_MS = 80L
        const val QUEUE_MS = 300L
        const val BLOC = 960
    }
}

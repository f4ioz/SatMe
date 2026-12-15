/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.domain.AlignementMontee
import fr.f4ioz.satcombo.domain.CalageCorrespondant
import fr.f4ioz.satcombo.plateforme.Stockage
import org.json.JSONArray
import org.json.JSONObject

/**
 * « Aligner la montée » on a linear transponder: our own signal heard again on the downlink (the echo) is measured, the uplink shift it
 * calls for is **proposed**, and the operator applies it (or not) and can take it back.
 *
 * Two ways to have an echo to measure, **both started by a click of this PC's page and nothing else**:
 *  - [mesureCw]: the operator has just sent a CW message himself (the CW tab); the echo of that message is read from the audio of the
 *    last seconds. Nothing is keyed here.
 *  - [tuneEtMesure]: the operator asks for a short carrier. It is the very « Tune » of the FT8/FT4 panel ([tune]), with all its guards (the
 *    power ceiling, the rig's time-out and STOP, the link, a refusal when another transmission is under way, the PTT given back whatever
 *    happens); this class only asks for it once, for [TUNE_S] seconds at most, waits for its end ([tic]) and reads the echo. It never
 *    asks again by itself, never twice within [ENTRE_TUNES_MS], never for another reason than that click.
 *
 * **Nothing is written to the rig or to the satellite's settings by itself**: [applique] (a click) writes the uplink shift, [annule]
 * (a click) puts the previous one back. Every step is in the journal.
 */
class AlignementMonteePc(
    private val stockage: Stockage,
    /** The uplink shift in force for the satellite followed (Hz), and how to set it (the satellite's own setting). */
    private val txHz: () -> Long,
    private val poseTx: (Long) -> Unit,
    /** The satellite followed (catalogue number, 0 none), and whether its linear transponder inverts (null: none, or unknown). */
    private val satellite: () -> Int,
    private val inverse: () -> Boolean?,
    /** The mode the rig receives the downlink in (« USB », « CW »…), null when not known. */
    private val modeRx: () -> String?,
    /** The pitch aimed at for a CW message (Hz): where the echo should sound. */
    private val cibleCw: () -> Int,
    /** The last message really keyed on the rig by the CW tab: (start ms, length ms), null when none. */
    private val dernierMessageCw: () -> Pair<Long, Long>?,
    /** « Tune », once, [TUNE_S] seconds at most: null when it started, else why not (the FT8/FT4 panel's own guards). */
    private val tune: (Int) -> String?,
    /** A Tune tone is going out; the pitch it keys (Hz); and how the last one ended (« Tune terminé » when it ran its course). */
    private val tuneEnCours: () -> Boolean,
    private val tonTune: () -> Int,
    private val finTune: () -> String,
    /** Stops a Tune under way (the FT8/FT4 STOP: releases the PTT). */
    private val arreteTune: (String) -> Unit,
    private val journalise: (String) -> Unit = {},
    private val horloge: () -> Long = System::currentTimeMillis,
    /** My last CW echo heard (pitch, and the uplink shift then) for the satellite followed, recent enough; null when none. */
    private val echoCw: () -> CalageCorrespondant.EchoMesure? = { null },
) {
    // ------------------------------------------------------------------------------------ settings

    /** The ceiling of a proposed shift (Hz), this PC's. */
    var plafondHz: Int
        get() = AlignementMontee.plafond(stockage.getInt("pc_align_plafond_hz", AlignementMontee.PLAFOND_DEFAUT_HZ))
        set(v) { stockage.edit().putInt("pc_align_plafond_hz", AlignementMontee.plafond(v)).apply() }

    // ------------------------------------------------------------------------------------ the audio heard

    private var anneau = FloatArray(0)
    private var rateAnneau = 0
    private var ecrits = 0L
    @Volatile private var dernierSonMs = 0L

    /** The downlink's audio, as the card gives it: the last [GARDE_S] seconds are kept (nothing else is done with it). */
    @Synchronized fun ecoute(pcm: ShortArray, n: Int, rate: Int) {
        if (rate <= 0) return
        if (rate != rateAnneau) { rateAnneau = rate; anneau = FloatArray(rate * GARDE_S); ecrits = 0 }
        val taille = anneau.size
        for (i in 0 until n) anneau[((ecrits + i) % taille).toInt()] = pcm[i] / 32768f
        ecrits += n
        dernierSonMs = horloge()
    }

    /** The last [ms] ms of audio, oldest first (null: nothing heard lately). */
    @Synchronized private fun dernier(ms: Long): Pair<FloatArray, Int>? {
        if (rateAnneau == 0 || ecrits == 0L || horloge() - dernierSonMs > 5_000L) return null
        val n = minOf((ms * rateAnneau / 1000).coerceAtLeast(1), ecrits, anneau.size.toLong()).toInt()
        val sortie = FloatArray(n)
        for (i in 0 until n) sortie[i] = anneau[((ecrits - n + i) % anneau.size).toInt()]
        return sortie to rateAnneau
    }

    /** The last [ms] ms of the downlink's audio and its rate, for the CW echo ([EchoCwPc]); null when nothing was heard lately. */
    fun audio(ms: Long): Pair<FloatArray, Int>? = dernier(ms)

    // ------------------------------------------------------------------------------------ state

    /** What was measured and is proposed (null when nothing). */
    class Proposition(
        val source: String, val catnum: Int, val quandMs: Long,
        val echoHz: Double, val cibleHz: Double, val snrDb: Double, val trames: Int,
        val decision: AlignementMontee.Decision, val ecartHz: Double, val deltaHz: Long, val ancienTxHz: Long, val nouveauTxHz: Long,
    )

    /** What [applique] did, for [annule]. */
    private class Appliquee(val catnum: Int, val ancienHz: Long, val nouveauHz: Long, val quandMs: Long)

    @Volatile var proposition: Proposition? = null; private set
    @Volatile private var appliquee: Appliquee? = null
    @Volatile var message = ""; private set
    @Volatile var refus = ""; private set
    private val lignes = java.util.concurrent.CopyOnWriteArrayList<String>()

    private class TuneSuivi(val debutMs: Long, val limiteMs: Long, val tonHz: Int)
    @Volatile private var suivi: TuneSuivi? = null
    @Volatile private var finDernierTuneMs = Long.MIN_VALUE / 2

    /** True while a Tune started from here is being waited for. */
    val enCours: Boolean get() = suivi != null

    private fun note(m: String) {
        message = m
        lignes += java.text.SimpleDateFormat("HH:mm:ss").format(java.util.Date(horloge())) + " " + m
        while (lignes.size > 30) lignes.removeAt(0)
        runCatching { journalise(m) }
    }

    private fun non(m: String): String { refus = m; note("refusé : $m"); return m }

    // ------------------------------------------------------------------------------------ A: the echo of a CW message

    /**
     * Measures the echo of the CW message the operator sent. Only on a click ([geste]); nothing is keyed. Null when a proposal (or a
     * verdict) is ready, else why not.
     */
    fun mesureCw(geste: Boolean): String? {
        refus = ""
        if (!geste) return non("la mesure part d'un clic sur la page de ce PC, pas d'une autre origine")
        if (suivi != null) return non("un Tune est en cours : attendre sa fin")
        val m = dernierMessageCw() ?: return non("aucun message CW envoyé par le poste : envoie d'abord un message (onglet CW)")
        val t = horloge()
        val fin = m.first + m.second
        if (t - fin > MESSAGE_RECENT_MS) return non("le dernier message CW date de plus de " + MESSAGE_RECENT_MS / 1000 + " s : en envoyer un autre")
        if (t < m.first + 1_000L) return non("le message part encore : attendre sa fin")
        val prereq = prerequis()
        if (prereq is String) return non(prereq)
        val cible = cibleCw().toDouble()
        // From a second before the message to now: the echo comes back a moment after the keying.
        val audio = dernier(t - m.first + 1_000L) ?: return non("aucun son reçu de la descente (carte son, onglet CW à l'écoute ?)")
        return evalueDepuis("CW", audio, cible)
    }

    // ------------------------------------------------------------------------------------ B: Tune, then the echo

    /**
     * One carrier of [TUNE_S] seconds at most, asked by a click ([geste]) and no other way, then the echo measured. Null when it started,
     * else why not. The Tune itself is the FT8/FT4 panel's, with its own guards; if it refuses (an emission under way, the power over
     * the ceiling, the PTT refused…), nothing goes out and nothing is measured.
     */
    @Synchronized fun tuneEtMesure(geste: Boolean): String? {
        refus = ""
        if (!geste) return non("le Tune part d'un clic sur la page de ce PC, jamais d'une autre origine")
        if (suivi != null) return non("un Tune est déjà en cours")
        val t = horloge()
        if (t - finDernierTuneMs < ENTRE_TUNES_MS) return non("un Tune vient de finir : attendre " + ((ENTRE_TUNES_MS - (t - finDernierTuneMs) + 999) / 1000) + " s")
        val prereq = prerequis()
        if (prereq is String) return non(prereq)
        if (dernier(2_000L) == null) return non("aucun son reçu de la descente : le Tune ne serait pas mesuré, rien n'est émis")
        note("Tune demandé : porteuse de " + TUNE_S + " s au plus, mesure de l'écho ensuite")
        val err = runCatching { tune(TUNE_S) }.getOrElse { it.message ?: "erreur" }
        if (err != null) return non("le Tune est refusé : $err")
        // From now on the Tune is the FT8/FT4 panel's: this class only waits, with a hard limit after which it stops it.
        suivi = TuneSuivi(t, t + (TUNE_S + 4) * 1000L, runCatching { tonTune() }.getOrDefault(0))
        proposition = null
        note("Tune en cours (le PTT est tenu par le poste, STOP l'arrête et le relâche)")
        return null
    }

    /** A few times a second (a thread of the PC's main, or the tests): follows the Tune and measures its echo once it is over. */
    @Synchronized fun tic() {
        val s = suivi ?: return
        val t = horloge()
        val enCours = runCatching { tuneEnCours() }.getOrDefault(false)
        if (enCours && t > s.limiteMs) {
            // Never left on: past the hard limit the Tune is stopped (the PTT released) and nothing is measured.
            runCatching { arreteTune("Tune d'alignement : délai dépassé") }
            suivi = null; finDernierTuneMs = t
            note("délai dépassé : Tune coupé, rien mesuré")
            return
        }
        if (enCours) return
        suivi = null; finDernierTuneMs = t
        val fin = runCatching { finTune() }.getOrDefault("")
        if (fin != FIN_NORMALE) { note("Tune interrompu ($fin) : rien mesuré"); return }
        note("Tune terminé : mesure de l'écho")
        val audio = dernier(t - s.debutMs + 1_000L) ?: run { note("aucun son reçu : rien mesuré"); return }
        evalueDepuis("Tune", audio, s.tonHz.toDouble().takeIf { it > 0 } ?: run { note("tonalité du Tune inconnue : rien mesuré"); return })
    }

    // ------------------------------------------------------------------------------------ the proposal

    /** What a proposal needs ([Pre]: the sense of the transponder and of the receive sideband), or a String: why it cannot be made. */
    private class Pre(val inverse: Boolean, val signe: Int)
    private fun prerequis(): Any {
        val inv = inverse() ?: return "pas de transpondeur linéaire suivi : l'alignement de la montée ne vaut que sur un transpondeur linéaire"
        val signe = AlignementMontee.signeReception(modeRx())
            ?: return "mode de réception inconnu ou non linéaire (" + (modeRx() ?: "poste non lu") + ") : USB, LSB, CW ou CW-R attendu"
        if (satellite() <= 0) return "aucun satellite suivi"
        return Pre(inv, signe)
    }

    private fun evalueDepuis(source: String, audio: Pair<FloatArray, Int>, cible: Double): String? {
        val pre = prerequis() as? Pre ?: return non("transpondeur ou mode inconnu")
        val inv = pre.inverse; val signe = pre.signe
        val m = AlignementMontee.mesure(audio.first, audio.first.size, audio.second)
        val echo = m.echo
        if (echo == null) {
            proposition = null
            return non(if (m.absence == AlignementMontee.Absence.AMBIGU) "plusieurs notes, aucune ne domine : rien proposé (un autre signal dans la bande ?)"
                else "aucun écho net dans la descente : rien proposé (le satellite est-il à portée, la note du poste coupée ?)")
        }
        val e = AlignementMontee.evalue(echo.hz, cible, inv, signe, txHz(), plafondHz)
        val p = Proposition(source, satellite(), horloge(), echo.hz, cible, echo.snrDb, echo.trames, e.decision, e.ecartEchoHz, e.deltaHz, txHz(), e.nouveauTxHz)
        proposition = p
        when (e.decision) {
            AlignementMontee.Decision.PROPOSE -> note(String.format(java.util.Locale.FRANCE, "écho à %.0f Hz pour %.0f visés : décalage d'émission proposé %+d Hz (de %+d à %+d Hz), à appliquer par un clic",
                echo.hz, cible, e.deltaHz, p.ancienTxHz, e.nouveauTxHz))
            AlignementMontee.Decision.DEJA_ALIGNE -> note(String.format(java.util.Locale.FRANCE, "écho à %.0f Hz pour %.0f visés : déjà aligné, rien à changer", echo.hz, cible))
            AlignementMontee.Decision.DEPASSE_PLAFOND -> note(String.format(java.util.Locale.FRANCE, "écho à %.0f Hz pour %.0f visés : il faudrait %+d Hz, au-dessus du plafond de %d Hz, rien proposé",
                echo.hz, cible, e.deltaHz, e.plafondHz))
            AlignementMontee.Decision.INVALIDE -> note("mesure inutilisable")
        }
        return null
    }

    /** « Appliquer »: the proposal written as the satellite's uplink shift, by a click ([geste]) and only if nothing moved since. */
    fun applique(geste: Boolean): String? {
        refus = ""
        if (!geste) return non("l'application part d'un clic sur la page de ce PC")
        val p = proposition ?: return non("aucune proposition à appliquer")
        if (p.decision != AlignementMontee.Decision.PROPOSE) return non("rien à appliquer")
        val t = horloge()
        if (t - p.quandMs > PROPOSITION_VALIDE_MS) return non("la proposition date de plus de " + PROPOSITION_VALIDE_MS / 60_000 + " min : mesurer à nouveau")
        if (satellite() != p.catnum) return non("le satellite suivi a changé : mesurer à nouveau")
        if (txHz() != p.ancienTxHz) return non("le décalage d'émission a changé depuis la mesure : mesurer à nouveau")
        if (Math.abs(p.deltaHz) > plafondHz) return non("au-dessus du plafond de " + plafondHz + " Hz")
        poseTx(p.nouveauTxHz)
        appliquee = Appliquee(p.catnum, p.ancienTxHz, p.nouveauTxHz, t)
        proposition = null
        note(String.format(java.util.Locale.FRANCE, "décalage d'émission appliqué : %+d Hz (de %+d à %+d Hz)", p.deltaHz, p.ancienTxHz, p.nouveauTxHz))
        return null
    }

    /**
     * « Se caler sur le correspondant »: the uplink shift that puts my echo on the note [saNoteHz] of a station heard (a click on its
     * trace), **applied on that click** and then held by the Doppler loop like any uplink shift; [annule] takes it back. It sets a
     * frequency only: nothing is keyed. Null when done (or already there), else why not.
     */
    fun caleSur(saNoteHz: Double, geste: Boolean): String? {
        refus = ""
        if (!geste) return non("le calage part d'un clic sur la page de ce PC, pas d'une autre origine")
        if (suivi != null) return non("un Tune est en cours : attendre sa fin")
        val pre = prerequis()
        if (pre is String) return non(pre)
        pre as Pre
        val avant = txHz()
        val echo = runCatching { echoCw() }.getOrNull()
        val c = CalageCorrespondant.calcule(saNoteHz, echo, cibleCw().toDouble(), pre.inverse, pre.signe, avant, plafondHz)
        val ref = if (c.depuisEcho) String.format(java.util.Locale.FRANCE, "mon écho (%.0f Hz)", c.echoHz) else "ma note (" + cibleCw() + " Hz, sans écho mesuré)"
        return when (c.decision) {
            AlignementMontee.Decision.DEJA_ALIGNE -> { note(String.format(java.util.Locale.FRANCE, "calage sur %.0f Hz : %s y est déjà", saNoteHz, ref)); null }
            AlignementMontee.Decision.DEPASSE_PLAFOND -> non(String.format(java.util.Locale.FRANCE, "calage sur %.0f Hz : il faudrait %+d Hz, au-dessus du plafond de %d Hz", saNoteHz, c.deltaHz, plafondHz))
            AlignementMontee.Decision.INVALIDE -> non("calage impossible : note inconnue")
            AlignementMontee.Decision.PROPOSE -> {
                poseTx(c.nouveauTxHz)
                appliquee = Appliquee(satellite(), avant, c.nouveauTxHz, horloge())
                proposition = null
                note(String.format(java.util.Locale.FRANCE, "calé sur la note de %.0f Hz depuis %s : décalage d'émission %+d Hz (de %+d à %+d Hz), tenu par le Doppler ; « Annuler » le remet",
                    saNoteHz, ref, c.deltaHz, avant, c.nouveauTxHz))
                null
            }
        }
    }

    /** « Annuler »: the shift as it was before [applique], by a click ([geste]), for the same satellite. */
    fun annule(geste: Boolean): String? {
        refus = ""
        if (!geste) return non("l'annulation part d'un clic sur la page de ce PC")
        val a = appliquee ?: return non("rien à annuler")
        if (satellite() != a.catnum) { appliquee = null; return non("le satellite suivi a changé : l'ancienne valeur ne vaut plus pour lui") }
        poseTx(a.ancienHz)
        appliquee = null
        note(String.format(java.util.Locale.FRANCE, "décalage d'émission remis à %+d Hz (avant : %+d Hz)", a.ancienHz, a.nouveauHz))
        return null
    }

    /** The page's view. */
    fun json(): JSONObject {
        val p = proposition
        val o = JSONObject().put("plafond", plafondHz).put("tuneS", TUNE_S).put("enCours", enCours).put("message", message).put("refus", refus)
            .put("peutAnnuler", appliquee != null).put("tx", txHz()).put("cibleCw", cibleCw())
            .put("transpondeur", inverse()?.let { if (it) "inverseur" else "direct" } ?: JSONObject.NULL)
            .put("modeRx", modeRx() ?: JSONObject.NULL)
            .put("journal", JSONArray(lignes.toList().takeLast(8)))
        o.put("proposition", if (p == null) JSONObject.NULL else JSONObject().put("source", p.source).put("echo", Math.round(p.echoHz * 10) / 10.0)
            .put("cible", p.cibleHz).put("ecart", Math.round(p.ecartHz * 10) / 10.0).put("snr", Math.round(p.snrDb)).put("delta", p.deltaHz)
            .put("ancien", p.ancienTxHz).put("nouveau", p.nouveauTxHz).put("decision", p.decision.name))
        return o
    }

    companion object {
        /** The carrier's length for an alignment (s): a few seconds, the Tune's own bounds apply below it. */
        const val TUNE_S = 4
        /** Between two Tunes started from here (ms). */
        const val ENTRE_TUNES_MS = 15_000L
        /** What the Tune ends with when it ran its course ([fr.f4ioz.satcombo.station.Ft8EmissionCoeur]). */
        const val FIN_NORMALE = "Tune terminé"
        /** A CW message counts for this long after it ended (ms). */
        const val MESSAGE_RECENT_MS = 45_000L
        /** A proposal stays valid this long (ms). */
        const val PROPOSITION_VALIDE_MS = 5 * 60_000L
        /** The audio kept (s). */
        const val GARDE_S = 20
    }
}

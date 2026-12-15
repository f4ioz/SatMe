/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc.vara

/**
 * The guard of VARA SAT's emission: a **session** the operator opens by a click (« Connecter à… », « CQ », « Balise »,
 * « Accepter les appels »), during which, and only then, the modem may drive its own PTT (the ARQ acknowledgements).
 *
 * - no session, no PTT: [pttAutorise] says why not;
 * - a session has a length ([dureeDefautMs], 15 min by default) and ends by itself at its end; it is lengthened only by
 *   another click ([prolonge], never beyond [dureeMaxMs] in all);
 * - [ferme] (STOP, the ARQ session over, the modem closed, the link lost) ends it at once.
 *
 * Pure: the clock is given. The transmit chain itself (band plan, level, journal) is [ChaineVara]'s.
 */
class GardeSessionVara(
    private val horloge: () -> Long = System::currentTimeMillis,
    val dureeDefautMs: Long = 15 * 60_000L,
    val dureeMaxMs: Long = 60 * 60_000L,
) {
    /** What opens a session: a click on the page. Nothing else (no schedule, no incoming call) is a gesture. */
    enum class Geste { CLIC }

    @Volatile var ouverte = false; private set
    @Volatile var quoi = ""; private set
    @Volatile var depuisMs = 0L; private set
    @Volatile var finMs = 0L; private set
    /** Why the last session ended. */
    @Volatile var raison = ""; private set

    /** Opens a session of [dureeMs] for [quoi] on a click; null when open, else why not. */
    @Synchronized fun ouvre(geste: Geste?, quoi: String, dureeMs: Long = dureeDefautMs): String? {
        if (geste != Geste.CLIC) return "une session d'émission ne s'ouvre que par un clic de l'opérateur"
        if (ouverte && horloge() < finMs) return "une session est déjà ouverte : « $quoi » attendra sa fin ou STOP"
        val t = horloge()
        this.quoi = quoi; depuisMs = t; finMs = t + dureeMs.coerceIn(60_000L, dureeMaxMs); ouverte = true; raison = ""
        return null
    }

    /** Lengthens the open session by [dureeMs] from now, on a click; never beyond [dureeMaxMs] since it opened. Null when done. */
    @Synchronized fun prolonge(geste: Geste?, dureeMs: Long = dureeDefautMs): String? {
        if (geste != Geste.CLIC) return "une session ne se prolonge que par un clic de l'opérateur"
        if (!ouverte) return "aucune session ouverte"
        val t = horloge()
        finMs = minOf(t + dureeMs.coerceAtLeast(60_000L), depuisMs + dureeMaxMs)
        return null
    }

    /** Closes the session (a no-op when none is open). True when one was open. */
    @Synchronized fun ferme(pourquoi: String): Boolean {
        if (!ouverte) return false
        ouverte = false; raison = pourquoi
        return true
    }

    /** Every few hundred milliseconds: the reason the session just ended by its time, or null. */
    @Synchronized fun tic(): String? {
        if (ouverte && horloge() >= finMs) { ouverte = false; raison = "durée de la session écoulée"; return raison }
        return null
    }

    /** Null when the modem's `PTT ON` may be followed (a session is open and not over), else why not. */
    fun pttAutorise(): String? = if (ouverte && horloge() < finMs) null else "aucune session d'émission ouverte : le PTT du modem n'est pas suivi"

    fun restantMs(): Long = if (ouverte) maxOf(0L, finMs - horloge()) else 0L
}

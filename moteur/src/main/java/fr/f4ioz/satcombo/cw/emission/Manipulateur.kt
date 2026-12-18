/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.cw.emission

import fr.f4ioz.satcombo.cw.DecodeurCw
import kotlin.math.roundToInt

/**
 * The CW keyer, sample by sample (the tone's rate): iambic A or B paddles, a straight key, text (memories, the keyboard keyer's
 * feed), speed, weight and the envelope ([FormeCw]: raised-cosine edges, no clicks). TellusMe's keyer, shared by every tone way
 * of SatMe (the Pluto, the rig's sound); it only shapes the key, every transmitter guard stays the caller's.
 *
 * - **Iambic.** Both paddles squeezed: dits and dahs alternate. **Mode A** stops after the element under way once both are
 *   released; **mode B** sends one more, the opposite one, if the other paddle was pressed during it.
 * - **Weight** [poids] 50 is the standard 1:1 dot-space; above it lengthens every mark by the time it shortens the following gap.
 * - **Break-in.** [actif] (the transmitter needed) goes up [retardMs] before the first edge and stays up [maintienMs] after the
 *   last mark: semi break-in, or nearly QSK with a few ms.
 * - **Dead man.** Paddles or key not refreshed ([palettes], [droite], [vivant]) for [chienMs] count as released: a page closed or
 *   a link lost never leaves a key down. Checked by the keyer itself as it runs.
 * - **Priority**: the text first, then the straight key, then the paddles.
 */
class Manipulateur(
    val debit: Int = 48_000,
    private val horloge: () -> Long = System::currentTimeMillis,
    val chienMs: Long = CHIEN_MS,
) {
    enum class Iambique { A, B; companion object { fun de(s: String?): Iambique = if (s?.trim()?.uppercase() == "A") A else B } }

    @Volatile var wpm = 20; set(v) { field = v.coerceIn(WPM_MIN, WPM_MAX) }
    @Volatile var poids = FormeCw.POIDS_DEFAUT; set(v) { field = FormeCw.poids(v) }
    @Volatile var iambique = Iambique.B
    /** The paddles swapped (a left-handed operator, or keys the other way). */
    @Volatile var inverse = false
    @Volatile var retardMs = 0; set(v) { field = v.coerceIn(0, RETARD_MAX_MS) }
    @Volatile var maintienMs = MAINTIEN_DEFAUT_MS; set(v) { field = v.coerceIn(MAINTIEN_MIN_MS, MAINTIEN_MAX_MS) }
    private val enveloppe = FormeCw.Enveloppe(debit)
    /** The edges' raised cosine (ms, 2 to 10): taken at once. */
    var rampeMs: Double
        get() = enveloppe.rampeMs
        set(v) { enveloppe.rampeMs = v }

    @Volatile private var ditPresse = false
    @Volatile private var dahPresse = false
    @Volatile private var cleDroite = false
    @Volatile private var majPalettes = 0L
    private var ditMemo = false
    private var dahMemo = false

    private enum class El { DIT, DAH }
    private var dernier: El? = null
    private var enElement = false
    /** The text's elements, in samples, already weighted. */
    private val elements = ArrayDeque<Pair<Boolean, Int>>()
    @Volatile private var stopDemande = false

    private var marque = false
    private var deTexte = false
    private var reste = 0L
    private var preambule = 0L
    private var maintien = 0L
    private var compteChien = 0
    /** The transmitter is needed now (break-in): from [retardMs] before the first edge to [maintienMs] after the last mark. */
    @Volatile var actif = false; private set
    /** The raw key (before the envelope), for the tests and the page. */
    @Volatile var cle = false; private set
    /** Characters of text still queued, roughly (the page's « en attente »). */
    @Volatile var enAttente = 0; private set

    /**
     * The keyboard keyer's feed: asked for the next character only when everything queued is out (null: nothing waits), so a
     * buffer ([TamponFrappeCw]) knows what is gone and what may still be taken back.
     */
    @Volatile var alimentation: (() -> Char?)? = null

    private fun unite(): Double = 1.2 / wpm * debit
    private fun delta(): Double = (poids - FormeCw.POIDS_DEFAUT) / 50.0 * unite()

    /** The paddles as the operator holds them now (also the dead man's heartbeat). */
    fun palettes(dit: Boolean, dah: Boolean) {
        if (inverse) { ditPresse = dah; dahPresse = dit } else { ditPresse = dit; dahPresse = dah }
        majPalettes = horloge()
    }

    /** The straight key, down while [bas] (also the dead man's heartbeat). */
    fun droite(bas: Boolean) { cleDroite = bas; majPalettes = horloge() }

    /** The page is still there and still holds what it holds: the dead man fed without changing anything. */
    fun vivant() { majPalettes = horloge() }

    /** Paddles or key held now. */
    val tenu: Boolean get() = ditPresse || dahPresse || cleDroite

    /**
     * Queues [texte] at the current speed and weight; a word gap before it when something is already queued — unless [enchaine]
     * (typed one key at a time: the letters run on, a space alone is the word gap).
     */
    @Synchronized
    fun envoie(texte: String, enchaine: Boolean = false) {
        val v = wpm
        val u = 1200.0 / v * debit / 1000
        if (enchaine && texte.isBlank()) {
            // Each character already ends with a letter gap (3): 4 more make the word gap (7).
            if (elements.isNotEmpty() || (deTexte && reste > 0)) { elements.addLast(false to (4 * u).roundToInt()); enAttente++ }
            return
        }
        val m = DecodeurCw.manipulation(texte, v)
        if (m.isEmpty()) return
        if (!enchaine && (elements.isNotEmpty() || (deTexte && reste > 0))) elements.addLast(false to (7 * u).roundToInt())
        ajoute(m, v)
        enAttente += texte.length
    }

    /** [m] (marks and spaces in ms) weighted, then the letter gap, as samples at the end of the queue. */
    private fun ajoute(m: List<Pair<Boolean, Double>>, v: Int) {
        for ((b, ms) in FormeCw.pondere(m + (false to 3 * 1200.0 / v), v, poids)) elements.addLast(b to (ms * debit / 1000).roundToInt())
    }

    /** One character from the feed, after the previous one's letter gap: a space is the rest of the word gap (4 units). */
    private fun ajouteFrappe(c: Char) {
        val v = wpm
        if (c == ' ') { elements.addLast(false to (4 * 1200.0 / v * debit / 1000).roundToInt()); return }
        val m = DecodeurCw.manipulation(c.toString(), v)
        if (m.isNotEmpty()) ajoute(m, v)
    }

    /** Everything stops: the text dropped, paddles and key released; the envelope falls on its soft edge. */
    @Synchronized
    fun stop() {
        stopDemande = true; elements.clear(); enAttente = 0
        ditPresse = false; dahPresse = false; cleDroite = false; ditMemo = false; dahMemo = false
    }

    /** Text is being keyed (queued or under way): what a message waits for, the break-in's hold not counted. */
    val texteEnCours: Boolean @Synchronized get() = elements.isNotEmpty() || (deTexte && reste > 0)

    /** Anything at all: the transmitter needed, text, or paddles or key held. */
    val occupe: Boolean get() = actif || texteEnCours || tenu

    /** Paddles or key silent for too long are released (the page closed, the link lost). */
    fun verifie() {
        if (tenu && horloge() - majPalettes > chienMs) { ditPresse = false; dahPresse = false; cleDroite = false; ditMemo = false; dahMemo = false }
    }

    /** One sample: the envelope, 0..1. */
    @Synchronized
    fun echantillon(): Double {
        if (++compteChien >= debit / 100) { compteChien = 0; verifie() }
        if (stopDemande) { stopDemande = false; marque = false; deTexte = false; reste = 0; enElement = false; preambule = 0; maintien = 0 }
        if (reste <= 0) suivant()
        if (preambule > 0) { preambule--; cle = false } else {
            if (reste > 0) reste--
            cle = marque
        }
        if (enElement && iambique == Iambique.B) {
            if (dernier == El.DIT && dahPresse) dahMemo = true
            if (dernier == El.DAH && ditPresse) ditMemo = true
        }
        if (cle) maintien = maintienMs.toLong() * debit / 1000L else if (maintien > 0) maintien--
        val g = enveloppe.suivant(cle)
        actif = cle || (marque && reste > 0) || preambule > 0 || maintien > 0 || enveloppe.ouverte
        return g
    }

    private fun demarre() { if (!actif) preambule = retardMs.toLong() * debit / 1000L }

    private fun suivant() {
        // A gap after a paddle's mark is part of the element: done here.
        if (marque && !deTexte) {
            marque = false
            val u = if (elements.isEmpty() && enElement) unite() - delta() else 0.0
            if (u > 0) { reste = Math.round(u); return }
        }
        marque = false
        enElement = false
        deTexte = false
        // Text first (the feed asked only when nothing else waits), then the straight key, then the paddles.
        if (elements.isEmpty()) alimentation?.let { f -> runCatching { f() }.getOrNull()?.let { ajouteFrappe(it) } }
        val t = elements.removeFirstOrNull()
        if (t != null) {
            demarre()
            deTexte = true
            marque = t.first
            reste = t.second.toLong().coerceAtLeast(1L)
            return
        }
        enAttente = 0
        if (cleDroite) { demarre(); marque = true; reste = 1; return }
        val dit = ditPresse || ditMemo
        val dah = dahPresse || dahMemo
        ditMemo = false; dahMemo = false
        val e = when {
            dit && dah -> if (dernier == El.DIT) El.DAH else El.DIT
            dit -> El.DIT
            dah -> El.DAH
            else -> null
        }
        if (e == null) { reste = 0; return }
        demarre()
        dernier = e
        enElement = true
        marque = true
        reste = Math.round((if (e == El.DIT) unite() else 3 * unite()) + delta())
    }

    companion object {
        const val WPM_MIN = 5
        const val WPM_MAX = 60
        /** Paddles or key not refreshed for so long count as released. */
        const val CHIEN_MS = 1_500L
        const val RETARD_MAX_MS = 50
        const val MAINTIEN_MIN_MS = 2
        const val MAINTIEN_MAX_MS = 2_000
        const val MAINTIEN_DEFAUT_MS = 600
    }
}

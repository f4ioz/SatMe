/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.domain.SourceFt8

/**
 * The sound the FT8/FT4 decoder hears, chosen apart from the SSTV's and the QO-100 channels' ([SourceFt8]): the decoders' common
 * input (« Auto »), the receiver's sound straight from it (« SDR »), or the rig's card (« Son du poste »), opened for FT8 alone
 * while the common input carries the receiver — so one ADALM-PLUTO can stay on QO-100 while the rig's FT4 is decoded. Nothing
 * here retunes the receiver nor writes to the rig: receive only. The card opened for FT8 is let go as soon as the common input
 * wants it, FT8 stops, or the operator frees the rig's card.
 */
class SourceFt8Pc(
    private val ft8: Ft8Pc,
    private val son: SonPc,
    private val stockage: fr.f4ioz.satcombo.plateforme.Stockage?,
    /** The rig's card (recognised, else the one chosen in « Son du poste »), null when none is known (the tests put their own). */
    cartePoste: () -> String?,
    private val horloge: () -> Long = System::currentTimeMillis,
) {
    @Volatile internal var cartePoste: () -> String? = cartePoste
    /** The rig's card opened for FT8 alone: its rate and closer, or null and why (the tests put their own). */
    @Volatile internal var ouvre: (String, (ShortArray, Int, Int) -> Unit) -> Pair<Pair<Int, () -> Unit>?, String> =
        { nom, recoit -> son.capture(nom, recoit) }

    /** « Auto », « SDR » or « Son du poste », kept with the settings (a profile puts it back). */
    var choix: String
        get() = SourceFt8.lit(stockage?.getString(CLE, SourceFt8.AUTO) ?: choixSansReglages)
        set(v) {
            val c = SourceFt8.lit(v)
            if (stockage != null) stockage.edit().putString(CLE, c).apply() else choixSansReglages = c
            // A new choice tries the rig's card again at once.
            erreurPoste = ""; essaiMs = 0L
            tic()
        }
    @Volatile private var choixSansReglages = SourceFt8.AUTO

    @Volatile var decision: SourceFt8.Decision = SourceFt8.Decision(SourceFt8.Voie.AUCUNE, ""); private set
    @Volatile private var sdrVuMs = 0L
    @Volatile private var posteVuMs = 0L
    /** The level (peak, 0..1) of the last block FT8 was given, and when. */
    @Volatile var niveau = 0f; private set
    @Volatile var niveauMs = 0L; private set

    // The rig's card opened for FT8 alone.
    @Volatile private var propre: Pair<String, () -> Unit>? = null
    @Volatile private var propreDepuisMs = 0L
    @Volatile private var erreurPoste = ""
    @Volatile private var essaiMs = 0L
    /** « Libérer la carte son »: the rig's card is not taken again for FT8 until the common input opens a card. */
    @Volatile var carteLiberee = false; private set

    /** The card FT8 holds of its own now (its name), null when none. */
    val carteTenue: String? get() = propre?.first

    init {
        // The common input opening a card (« Connecter », the SDR stopped and the card given back) or the rig's IF opened for the
        // SDR tab: FT8 lets go of it first (one line a card on some systems); the next look takes the common input's sound.
        son.avantOuverture += { nom, commune -> if (commune) carteLiberee = false; if (propre?.first == nom) ferme() }
    }

    /** The common input's blocks (from [SonPc.auditeurs]). */
    fun deCommune(pcm: ShortArray, n: Int, rate: Int) {
        if (decision.voie == SourceFt8.Voie.COMMUNE) verse(pcm, n, rate)
    }

    /** The receiver's demodulated sound, straight from it ([SdrPc.ecouteFt8]), whatever the common input carries. */
    fun deSdr(pcm: ShortArray, n: Int, rate: Int) {
        sdrVuMs = horloge()
        if (decision.voie == SourceFt8.Voie.SDR) verse(pcm, n, rate)
    }

    private fun dePoste(pcm: ShortArray, n: Int, rate: Int) {
        posteVuMs = horloge()
        if (decision.voie == SourceFt8.Voie.POSTE_PROPRE) verse(pcm, n, rate)
    }

    private fun verse(pcm: ShortArray, n: Int, rate: Int) {
        var pic = 0
        for (i in 0 until n) { val v = kotlin.math.abs(pcm[i].toInt()); if (v > pic) pic = v }
        niveau = pic / 32768f; niveauMs = horloge()
        ft8.ecoute(pcm, n, rate)
    }

    /** What is known now, for [SourceFt8.decide]. */
    fun etat(): SourceFt8.Etat {
        val e = son.etat.value
        val poste = runCatching { cartePoste() }.getOrNull()?.takeIf { it.isNotBlank() }
        return SourceFt8.Etat(entreeActive = e.actif, entreeEstSdr = e.appareil == SdrPc.NOM_SOURCE,
            entreeCarte = if (e.appareil == SdrPc.NOM_SOURCE) "" else e.appareil,
            sdrJoue = horloge() - sdrVuMs < SON_VU_MS, cartePoste = poste,
            posteVirtuel = poste != null && son.virtuelles.any { it.nom == poste }, erreurPoste = erreurPoste, carteLiberee = carteLiberee)
    }

    /**
     * Every second (and on a new choice): the way decided again; the rig's card opened for FT8 when it is the way (FT8 listening),
     * closed otherwise; the decoder told when the chain changes.
     */
    @Synchronized fun tic() {
        val t = horloge()
        var d = SourceFt8.decide(choix, etat())
        // The rig's card opened for FT8 gone silent (unplugged): let go, said, tried again a little later.
        propre?.let { if (t - maxOf(posteVuMs, propreDepuisMs) > MUET_MS) { ferme(); erreurPoste = "elle ne donne plus de son"; essaiMs = t } }
        if (d.voie == SourceFt8.Voie.POSTE_PROPRE && ft8.enMarche) {
            if (propre == null) {
                val nom = runCatching { cartePoste() }.getOrNull()
                if (nom != null) ouvrePropre(nom, t)
                d = SourceFt8.decide(choix, etat())
            }
        } else if (propre != null) ferme()
        // A card that refused is tried again every few seconds (another program may have let it go).
        if (erreurPoste.isNotEmpty() && propre == null && t - essaiMs >= ESSAI_MS) erreurPoste = ""
        decision = d
        if (d.cle.isNotEmpty()) ft8.changeSource(d.cle)
    }

    private fun ouvrePropre(nom: String, t: Long) {
        if (erreurPoste.isNotEmpty() && t - essaiMs < ESSAI_MS) return
        essaiMs = t
        val (ok, pourquoi) = runCatching { ouvre(nom) { pcm, n, rate -> dePoste(pcm, n, rate) } }.getOrElse { null to (it.message ?: "erreur") }
        if (ok == null) { erreurPoste = pourquoi.ifBlank { "carte introuvable" }; return }
        erreurPoste = ""
        propre = nom to ok.second
        propreDepuisMs = t
    }

    private fun ferme() {
        val p = propre ?: return
        propre = null
        runCatching { p.second() }
    }

    /** « Libérer la carte son » (Réglages › Son du poste): the card opened for FT8 let go too, and not taken again until connected. */
    fun libere() { carteLiberee = true; ferme(); tic() }

    /** SatMe-PC stops. */
    fun arrete() { ferme() }

    /** What the FT8 tab shows: the choice, the chain heard, its name, its level, why nothing plays and the gesture. */
    fun json(): org.json.JSONObject {
        val d = decision
        val vu = horloge() - niveauMs < SON_VU_MS
        val nom = when (d.voie) {
            SourceFt8.Voie.SDR -> "récepteur SDR"
            SourceFt8.Voie.POSTE_PROPRE -> carteTenue.orEmpty()
            SourceFt8.Voie.COMMUNE -> son.etat.value.appareil
            SourceFt8.Voie.AUCUNE -> ""
        }
        return org.json.JSONObject().put("choix", choix).put("voie", d.voie.name.lowercase()).put("joue", d.cle)
            .put("nom", nom).put("propre", carteTenue != null).put("niveau", if (vu) Math.round(niveau * 1000.0) / 1000.0 else 0.0)
            .put("message", d.message).put("geste", d.geste)
    }

    companion object {
        const val CLE = "pc_ft8_source"
        /** The receiver's sound counts as playing this long after its last block. */
        const val SON_VU_MS = 1_500L
        /** The rig's card opened for FT8 with no block this long: let go. */
        const val MUET_MS = 4_000L
        /** A card that would not open is tried again after this long. */
        const val ESSAI_MS = 5_000L
    }
}

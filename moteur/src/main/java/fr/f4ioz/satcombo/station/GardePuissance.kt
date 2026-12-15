/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.station

import fr.f4ioz.satcombo.cat.PuissancePoste
import fr.f4ioz.satcombo.cat.PuissancePostes
import fr.f4ioz.satcombo.i18n.I18n
import fr.f4ioz.satcombo.plateforme.Stockage
import org.json.JSONObject

/**
 * « Puissance max » (Réglages): the most power SatMe lets the rig transmit with. Empty (the default) = no limit,
 * nothing changes. A value for one rig model comes on top of the general one (the lower of the two counts).
 * Lives in the engine, free of any screen: SatMe-PC, the phone and TellusMe set and read it the same way.
 */
class ReglagePuissance(private val stockage: Stockage) {
    /** The general limit in watts, null: none. */
    var maxW: Double?
        get() = lit(CLE_MAX)
        set(v) = ecrit(CLE_MAX, v)

    /** The limit for one rig model ("IC9700"…), null: none of its own. */
    fun maxPoste(modele: String): Double? = lit(CLE_POSTE + modele)
    fun reglePoste(modele: String, w: Double?) = ecrit(CLE_POSTE + modele, w)

    /** Block when the rig's power cannot be checked (the rig has no CAT command for it, or did not answer). Off by default. */
    var bloqueSiInverifiable: Boolean
        get() = stockage.getBoolean(CLE_BLOQUE, false)
        set(v) { stockage.edit().putBoolean(CLE_BLOQUE, v).apply() }

    /** The limit that counts for [modele]: the lower of the general one and the model's own; null: none. */
    fun limite(modele: String): Double? = listOfNotNull(maxW, if (modele.isBlank()) null else maxPoste(modele)).minOrNull()

    private fun lit(cle: String): Double? = stockage.getString(cle, "")?.trim()?.replace(',', '.')?.toDoubleOrNull()?.takeIf { it > 0.0 && it.isFinite() }
    private fun ecrit(cle: String, w: Double?) {
        val e = stockage.edit()
        if (w == null || !w.isFinite() || w <= 0.0) e.remove(cle) else e.putString(cle, if (w == Math.rint(w)) w.toLong().toString() else w.toString())
        e.apply()
    }

    companion object {
        const val CLE_MAX = "pw_max_w"
        const val CLE_POSTE = "pw_max_w_"
        const val CLE_BLOQUE = "pw_bloque_inverifiable"
    }
}

/**
 * The one place that decides whether the rig's power allows transmitting: what the rig says it is set to
 * ([note], from the CAT, read only) against the limit ([ReglagePuissance]).
 *
 * - **No limit**: free, as before.
 * - **Read and over the limit** (the watts, an estimate for an Icom): [refus] gives the reason, every transmission
 *   path asks it (before a PTT, while keyed: the PTT is released).
 * - **Not readable** (no CAT command, no answer, an old reading): not blocked, shown « puissance non vérifiable », unless
 *   « Bloquer si non vérifiable » is ticked. Exception: a rig whose full power is already under the limit cannot exceed it.
 * - Nothing is ever shown or invented for a rig that cannot say.
 */
class GardePuissance(val reglage: ReglagePuissance, private val horloge: () -> Long = System::currentTimeMillis) {

    enum class Etat { LIBRE, OK, DEPASSE, INVERIFIABLE }

    class Verdict(val etat: Etat, val limiteW: Double?, val luW: Double?, val approx: Boolean, val message: String, val bloque: Boolean)

    /** The rig whose power is watched ("IC9700", "TS2000", "FT817"…); set by the station from the connection. */
    @Volatile var modele: String = ""
    /** The band that transmits (« VHF », « UHF »), null: unknown, the highest full power is then assumed. Set by the station. */
    @Volatile var bande: String? = null
    @Volatile var lue: PuissancePoste? = null; private set
    @Volatile var lueMs = 0L; private set
    /** The last attempt to read, successful or not (a pending read is waited for until it moves). */
    @Volatile var tentativeMs = 0L; private set

    /** A reading ([p] null: the rig did not say). */
    fun note(p: PuissancePoste?) {
        val t = horloge()
        tentativeMs = t
        if (p != null) { lue = p; lueMs = t }
    }

    /** The rig's own output meter while keyed (its scale, not calibrated); null when not keyed or not read. Shown only. */
    @Volatile var emis: Int? = null; private set
    fun noteEmis(po: Int?) { emis = po }

    /** A new connection: what was read is void. */
    fun oublie() { lue = null; lueMs = 0L; tentativeMs = 0L }

    fun limite(): Double? = reglage.limite(modele)

    fun verdict(): Verdict {
        val lim = limite() ?: return Verdict(Etat.LIBRE, null, null, false, "", false)
        val l = lue
        val age = if (l == null) Long.MAX_VALUE else horloge() - lueMs
        val w = l?.watts
        val txtLim = PuissancePostes.texteW(lim, false)
        if (l != null && w != null && age <= AGE_MAX_MS) {
            return if (w > lim + EPS) Verdict(Etat.DEPASSE, lim, w, l.approx, I18n.tf("pw_depasse", PuissancePostes.texteW(w, l.approx), txtLim), true)
            else Verdict(Etat.OK, lim, w, l.approx, "", false)
        }
        // Not read (or too old): a rig that never gives more than the limit cannot exceed it.
        val fond = PuissancePostes.maxWatts(modele, null)
        if (fond != null && fond <= lim + EPS) return Verdict(Etat.OK, lim, null, false, I18n.tf("pw_par_construction", PuissancePostes.texteW(fond, false)), false)
        val raison = when {
            modele.isBlank() -> I18n.t("pw_pas_de_poste")
            !PuissancePostes.lisible(modele) -> PuissancePostes.NON_LISIBLE[modele] ?: I18n.t("pw_non_lisible")
            l == null -> I18n.t("pw_pas_de_reponse")
            else -> I18n.tf("pw_perimee", age / 1000)
        }
        val bloque = reglage.bloqueSiInverifiable
        return Verdict(Etat.INVERIFIABLE, lim, null, false,
            I18n.tf(if (bloque) "pw_inverifiable_bloque" else "pw_inverifiable", txtLim, raison), bloque)
    }

    /** Why transmitting is refused now, or null. */
    fun refus(): String? = verdict().let { if (it.bloque) it.message else null }

    /** The watts to bring the rig back to: the limit (never above it), null when there is none. */
    fun cibleW(): Double? = limite()

    fun json(): JSONObject {
        val v = verdict()
        val l = lue
        val o = JSONObject().put("etat", v.etat.name.lowercase()).put("bloque", v.bloque).put("message", v.message)
            .put("max", reglage.maxW ?: JSONObject.NULL).put("limite", v.limiteW ?: JSONObject.NULL)
            .put("maxPoste", if (modele.isBlank()) JSONObject.NULL else (reglage.maxPoste(modele) ?: JSONObject.NULL)).put("modele", modele)
            .put("bloqueInverifiable", reglage.bloqueSiInverifiable)
            .put("bande", bande ?: JSONObject.NULL)
            .put("lisible", modele.isNotBlank() && PuissancePostes.lisible(modele))
        if (l != null && horloge() - lueMs <= AGE_MAX_MS) {
            o.put("watts", l.watts ?: JSONObject.NULL).put("approx", l.approx).put("brut", l.brut).put("pct", l.pct ?: JSONObject.NULL)
                .put("maxW", l.maxW ?: JSONObject.NULL).put("emis", emis ?: JSONObject.NULL)
                .put("texte", l.watts?.let { PuissancePostes.texteW(it, l.approx) } ?: l.brut)
        }
        return o
    }

    companion object {
        /** A reading older than this no longer counts (the loop reads every 5 to 10 s). */
        const val AGE_MAX_MS = 30_000L
        /** Rounding: an Icom's 0..255 knob is not finer than this. */
        const val EPS = 0.05
    }
}

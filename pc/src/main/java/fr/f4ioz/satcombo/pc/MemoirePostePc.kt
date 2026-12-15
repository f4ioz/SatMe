/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.domain.MemoirePoste
import org.json.JSONObject

/**
 * What goes with each rig, kept and brought back when it is connected: the sound cards (input of the decoders, output of
 * the transmit audio) and, for an Icom, its link and the way its sound comes (AF or IF). The port and the speed are kept
 * by [StationPc] (`pc_cat_profils`, found again by the adapter's identity); this memory (`pc_poste_son`) is the sound's,
 * under the same model key.
 *
 * Saved at a successful connection of a rig that has no memory yet, then at each change of card while that rig is the
 * connected one. Brought back at a successful connection of a rig that has one: a card that is not there is said
 * ([messages]) and never replaced by another. Simulated rigs and the demonstration keep nothing. Nothing here starts a
 * transmission, opens a port, or changes a transmit setting but the output card's name.
 */
class MemoirePostePc(
    private val station: StationPc,
    private val son: () -> SonStation?,
    private val emission: () -> EmissionPostePc?,
    private val icom: () -> IcomReseauPc?,
    /** The cards present (Java's mixer names): the input's list, also the output's. */
    private val cartes: () -> List<String> = { son()?.son?.appareils()?.map { it.nom }.orEmpty() },
    /** The model of the rig connected for real, null when none (the tests' door). */
    private val modele: () -> String? = {
        val e = station.etat.value
        e.catModele.takeIf { e.catConnecte && !e.catSimule && it !in StationPc.SIMULES && !ModeDemo.actif && it.isNotBlank() }
    },
    /** Opens [SonStation]'s input on a card now (receive only); an error in plain words, null when open (the tests' door). */
    private val ouvre: (SonStation, String) -> String? = { so, nom -> so.prendCarte(nom) },
    /** Why card [String] is held by another program (« carte « CODEC » occupée par un autre logiciel (…) »), null when it is not; read only. */
    private val occupee: (String) -> String? = { nom -> son()?.son?.occupation(nom) },
    private val horloge: () -> Long = System::currentTimeMillis,
) {
    @Volatile private var ramene = false
    /** Per model: the input card found busy at the last connection (opened again by [reessaie] as soon as it is free). */
    private val enAttente = java.util.concurrent.ConcurrentHashMap<String, String>()
    @Volatile private var dernierEssaiMs = 0L
    /** Per model: what could not be brought back at the last connection, in plain words. */
    val messages = java.util.concurrent.ConcurrentHashMap<String, String>()

    private fun json(): String? = station.stockage.getString(CLE, null)
    fun lit(modele: String): MemoirePoste.Son? = MemoirePoste.lit(json(), modele)
    private fun ecrit(modele: String, s: MemoirePoste.Son) { station.stockage.edit().putString(CLE, MemoirePoste.ecrit(json(), modele, s)).apply() }

    private fun modeleReel(): String? = modele()

    /** What the cards and the Icom's settings are now. */
    private fun courant(modele: String, avant: MemoirePoste.Son?): MemoirePoste.Son {
        val ir = icom()
        var s = avant ?: MemoirePoste.Son()
        son()?.carte?.takeIf { it.isNotBlank() }?.let { s = s.copy(entree = it) }
        emission()?.let { s = s.copy(sortie = it.carte) }
        if (modele in StationPc.ICOMS && ir != null)
            s = s.copy(liaison = station.settings.icomLiaison, sonFi = ir.sonFi, fiTransport = ir.fiTransport, fiCarte = ir.fiCarte, fiInverse = ir.fiInverse)
        return s
    }

    /** A rig connected for real: its memory brought back when it has one, else what is chosen now is kept for it. */
    fun apresConnexion() {
        val m = modeleReel() ?: return
        val s = lit(m)
        if (s == null) { ecrit(m, courant(m, null)); messages.remove(m) } else ramene(m, s)
    }

    private fun ramene(m: String, s: MemoirePoste.Son) {
        ramene = true
        try {
            val noms = cartes()
            val dit = mutableListOf<String>()
            enAttente.remove(m)
            val so = son()
            when (val c = MemoirePoste.carteActuelle(s.entree, noms, "d'entrée")) {
                is MemoirePoste.Carte.Trouvee -> if (so != null) {
                    // Opened at once (no restart): a card feeding now, or none at all, gives way to the rig's. Only the SDR feeding
                    // keeps its place, the rig's card being then the one the decoders take when the SDR stops.
                    val e = so.son.etat.value
                    val sdr = e.actif && !noms.contains(e.appareil)
                    if (sdr) so.carte = c.nom
                    else if (!(e.actif && e.appareil == c.nom)) ouvre(so, c.nom)?.let { err ->
                        so.carte = c.nom
                        // Held by another program: said so, kept to be opened again when it is free (never « absent »).
                        if (CarteOccupee.estOccupee(err)) { enAttente[m] = c.nom; dit += err + " : libère-la dans l'autre logiciel, SatMe-PC la reprendra seul" }
                        else dit += "carte d'entrée « ${c.nom} » : $err"
                    }
                    else so.carte = c.nom
                }
                is MemoirePoste.Carte.Absente -> {
                    val occ = occupee(s.entree)
                    if (occ != null) { enAttente[m] = s.entree; dit += occ + " : libère-la dans l'autre logiciel, SatMe-PC la reprendra seul" } else dit += c.message
                }
                MemoirePoste.Carte.Aucune -> {}
            }
            val em = emission()
            if (em != null) when (val c = MemoirePoste.carteActuelle(s.sortie, noms, "de sortie")) {
                is MemoirePoste.Carte.Trouvee -> em.carte = c.nom
                is MemoirePoste.Carte.Absente -> dit += occupee(s.sortie) ?: c.message
                // Remembered as « the rig's own, recognised » (automatic): put back as such.
                MemoirePoste.Carte.Aucune -> em.carte = ""
            }
            val ir = icom()
            if (m in StationPc.ICOMS && ir != null && s.liaison.isNotBlank()) {
                ir.sonFi = s.sonFi; ir.fiTransport = s.fiTransport.ifBlank { "reseau" }; ir.fiInverse = s.fiInverse
                if (s.fiCarte.isBlank()) ir.fiCarte = ""
                else when (val c = MemoirePoste.carteActuelle(s.fiCarte, noms, "de la FI")) {
                    is MemoirePoste.Carte.Trouvee -> ir.fiCarte = c.nom
                    is MemoirePoste.Carte.Absente -> dit += occupee(s.fiCarte) ?: c.message
                    MemoirePoste.Carte.Aucune -> {}
                }
            }
            if (dit.isEmpty()) messages.remove(m) else messages[m] = dit.joinToString(" ; ")
        } finally { ramene = false }
    }

    /**
     * Gentle retry: the input card of the connected rig was found busy (another program held it): opened again, receive only, as
     * soon as it is free — one look every [PAUSE_MS], never while another source feeds the decoders. True when it was opened now.
     */
    fun reessaie(t: Long = horloge()): Boolean {
        if (enAttente.isEmpty() || t - dernierEssaiMs < PAUSE_MS) return false
        dernierEssaiMs = t
        val m = modeleReel() ?: run { enAttente.clear(); return false }
        val nom = enAttente[m] ?: return false
        val so = son() ?: return false
        val e = so.son.etat.value
        // Something feeds the decoders already (the card itself, the SDR): nothing to take back.
        if (e.actif) { enAttente.remove(m); if (e.appareil == nom) messages.remove(m); return false }
        val noms = cartes()
        val cible = (MemoirePoste.carteActuelle(nom, noms) as? MemoirePoste.Carte.Trouvee)?.nom ?: nom
        // Still held by someone else: wait (no open attempt, no noise).
        if (occupee(cible) != null) return false
        ramene = true
        val err = try { ouvre(so, cible) } finally { ramene = false }
        if (err == null) { enAttente.remove(m); messages.remove(m); return true }
        if (!CarteOccupee.estOccupee(err)) { enAttente.remove(m); messages[m] = "carte d'entrée « $cible » : $err" }
        return false
    }

    /** The look of [reessaie], every few seconds in the background (once). */
    fun lanceReessai() {
        if (fil != null) return
        fil = kotlin.concurrent.thread(isDaemon = true, name = "satme-carte-reessai") {
            while (true) { try { Thread.sleep(PAUSE_MS) } catch (_: InterruptedException) { return@thread }; runCatching { reessaie() } }
        }
    }
    @Volatile private var fil: Thread? = null

    /** The input card changed while a rig is connected: kept for it. */
    fun carteEntree(nom: String) {
        val m = modeleReel() ?: return
        if (ramene || nom.isBlank()) return
        ecrit(m, (lit(m) ?: courant(m, null)).copy(entree = nom)); messages.remove(m)
    }

    fun carteSortie(nom: String) {
        val m = modeleReel() ?: return
        if (ramene) return
        ecrit(m, (lit(m) ?: courant(m, null)).copy(sortie = nom)); messages.remove(m)
    }

    /** The Icom's link or sound changed. */
    fun icomChange() {
        val m = modeleReel()?.takeIf { it in StationPc.ICOMS } ?: return
        if (ramene) return
        ecrit(m, courant(m, lit(m)))
    }

    /**
     * The sound of [modele] chosen on purpose (the page's « Associer »), whether that rig is connected or not. [entree]: a card of
     * the list, blank for none. [sortie]: a card, « meme » (the input's), blank or « auto » (the rig's own card, recognised). A card
     * that is not there is refused, nothing written. Written over the implicit memory; when [modele] is the rig connected it is
     * applied at once like at a connection (input card opened, receive only; output card set), else nothing is opened.
     */
    fun associe(modele: String, entree: String, sortie: String): JSONObject {
        fun refus(t: String) = JSONObject().put("ok", false).put("erreur", t)
        if (modele !in StationPc.MODELES) return refus("poste inconnu")
        val noms = cartes()
        fun trouve(voulue: String, role: String): Pair<String?, String?> = when (val c = MemoirePoste.carteActuelle(voulue, noms, role)) {
            is MemoirePoste.Carte.Trouvee -> c.nom to null
            is MemoirePoste.Carte.Absente -> null to "carte inconnue : « $voulue » n'est pas parmi les cartes présentes (${c.message})"
            MemoirePoste.Carte.Aucune -> "" to null
        }
        val (e, ee) = trouve(entree.trim(), "d'entrée"); if (ee != null) return refus(ee)
        val so = sortie.trim()
        val (s2, se) = when (so) { "", "auto" -> "" to null; "meme" -> e to null; else -> trouve(so, "de sortie") }
        if (se != null) return refus(se)
        val connecte = modeleReel() == modele
        val avant = lit(modele) ?: if (connecte) courant(modele, null) else MemoirePoste.Son()
        val nouveau = avant.copy(entree = e.orEmpty(), sortie = s2.orEmpty())
        // Both blank (and no Icom link kept): nothing left to remember, the entry reads back as « no memory ».
        ecrit(modele, nouveau)
        if (connecte) ramene(modele, nouveau) else messages.remove(modele)
        return JSONObject().put("ok", true).put("modele", modele).put("entree", e.orEmpty()).put("sortie", s2.orEmpty())
            .put("appliquee", connecte).put("message", messages[modele].orEmpty())
    }

    /** [modele] forgotten: its sound here, its port and speed in the station. */
    fun oublie(modele: String) {
        station.stockage.edit().putString(CLE, MemoirePoste.oublie(json(), modele)).apply()
        messages.remove(modele)
        station.oublieProfilCat(modele)
    }

    /** For the page: per model, the sound kept and what could not be brought back. */
    fun versJson(): JSONObject {
        val o = JSONObject()
        val noms = cartes()
        for (m in MemoirePoste.modeles(json())) {
            val s = lit(m) ?: continue
            // Held by another program is not « absent »: the message says so, the retry takes it back.
            fun etat(c: String) = (MemoirePoste.carteActuelle(c, noms) as? MemoirePoste.Carte.Absente)?.let { occupee(c) ?: it.message }.orEmpty()
            o.put(m, JSONObject().put("entree", s.entree).put("sortie", s.sortie).put("liaison", s.liaison).put("sonFi", s.sonFi)
                .put("entreeAbsente", etat(s.entree)).put("sortieAbsente", etat(s.sortie)).put("message", messages[m].orEmpty()))
        }
        return o
    }

    companion object { const val CLE = "pc_poste_son"; const val PAUSE_MS = 5_000L }
}

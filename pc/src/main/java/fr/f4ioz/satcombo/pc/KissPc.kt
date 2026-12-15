/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.aprs.AprsEmission
import fr.f4ioz.satcombo.aprs.EmissionKiss
import fr.f4ioz.satcombo.aprs.FrequenceKiss
import fr.f4ioz.satcombo.aprs.LienKiss
import fr.f4ioz.satcombo.plateforme.Lignes
import fr.f4ioz.satcombo.plateforme.portPttRigExpert

/**
 * A radio with a KISS TNC on one of the PC's serial ports (a TH-D72 on its
 * USB cable, a TM-D710, a Mobilinkd…), as on the phone: put in KISS and
 * tuned for APRS (the ground, the ISS, or the ISS when it is up, stepped
 * by its Doppler), its frames into the APRS tab; put back as it was when
 * left. It sends only what the operator asks, **one frame per click** (a
 * message, the position, a status), never a beacon, and only under the
 * same guard as the rest of SatMe-PC's transmitting: a valid callsign
 * ([ArmementSession]), the request a click on this
 * PC's own page (`geste`), every check of the phone's before the radio keys
 * ([EmissionKiss]: frequency, 20 s between frames, callsign), each attempt
 * in the session's log.
 *
 * **RTS and DTR low unless asked**: opened with them up, a rig interface
 * goes to transmit. A port in use by the rig or the rotator, or a
 * RigExpert's transmit-control port, is never taken.
 */
class KissPc(private val station: StationPc, private val aprs: AprsPc, private val horloge: () -> Long = System::currentTimeMillis) {

    val lien = LienKiss { t -> aprs.ajoute(t, horloge()) }

    /**
     * The session's arming and log ([EmissionPostePc.armement]), set by the
     * station at start. Absent: nothing is sent (the guard is not optional).
     */
    @Volatile var armement: ArmementSession? = null

    /**
     * « Puissance max » (Réglages): why the power forbids this frame, null when it may go. Set by the PC's start-up; it only
     * answers for the TH-D72 when that is the rig the CAT drives (any other radio's power is not read here).
     */
    @Volatile var gardePuissance: () -> String? = { null }

    /** Raise RTS/DTR on opening: only for a TNC that needs them (a TH-D72's own adapter), never on a rig interface. */
    var lignesLevees: Boolean
        get() = station.stockage.getBoolean("pc_kiss_lignes", false)
        set(v) { station.stockage.edit().putBoolean("pc_kiss_lignes", v).apply() }

    /** The box ticked by default for the port known to be a TH-D72's (it answered as one on CAT). */
    fun lignesPour(cle: String?): Boolean = lignesLevees || (cle != null && cle.isNotBlank() && cle == station.cleThd72)

    @Volatile private var changeMs = 0L

    /** The ISS's elevation and range rate at [t], when known. */
    private fun iss(t: Long) = station.positionSatellite(25544, t)

    /** Where the radio should listen now ([FrequenceKiss]), or null to leave it. */
    fun frequenceVoulue(): Long? {
        val maintenant = horloge()
        val p = iss(maintenant)
        val enVue = listOf(maintenant, maintenant + 60_000L).any { (iss(it)?.elevationDeg ?: -90.0) > 0.0 }
        return FrequenceKiss.voulue(station.settings.aprsTravail, enVue, station.settings.aprsKissDoppler, p?.elevationDeg, p?.rangeRateKmS)
    }

    /** The port [index] opened at [vitesse] and the radio put in KISS; null when done, else why not. */
    suspend fun connecte(index: Int, vitesse: Int, lever: Boolean): String? {
        ModeDemo.refus("le poste KISS")?.let { return it }
        val s = station.settings
        val p = station.ports.liste().firstOrNull { it.index == index } ?: return "port inconnu"
        if (p.portPttRigExpert()) return "c'est la commande d'émission d'un RigExpert : jamais ouvert"
        if (station.portDAutrePoste(p)) return "${station.nomPort(p)} est l'interface d'un autre poste : jamais ouvert pour le KISS"
        if (p.cle in station.clesPoste() || (station.etat.value.catConnecte && index == s.civUsbIndex))
            return "c'est le port du poste (CAT) : un seul câble — déconnecter le CAT pour passer la radio en KISS"
        if (station.stationRotor.etat.value.rotorConnected && index == s.rotorUsbIndex) return "c'est le port du rotor"
        lien.deconnecte(sortirDuKiss = false)
        val o = station.ports.ouvre(p, vitesse, if (lever) Lignes.LEVEES else Lignes.BASSES)
        val l = o.lien ?: return o.erreur.ifBlank { "ouverture refusée" }
        s.aprsKissCle = p.cle; s.aprsKissVitesse = vitesse; lignesLevees = lever
        lien.attache(l, p.libelle, vitesse)
        changeMs = horloge()
        if (!lien.passeEnKiss(frequenceVoulue())) return "la radio ne passe pas en KISS (" + (lien.etat.value.erreur ?: "silence") + ")"
        return null
    }

    /** Back to the radio's normal mode, the line closed. Blocking about a second. */
    fun deconnecte() = lien.deconnecte()

    /** Working mode and Doppler; the radio retuned at once when connected. */
    suspend fun regle(travail: String?, doppler: Boolean?) {
        travail?.takeIf { it in setOf("TERRE", "ISS", "AUTO", "POSTE") }?.let { station.settings.aprsTravail = it }
        doppler?.let { station.settings.aprsKissDoppler = it }
        val hz = frequenceVoulue() ?: return
        if (lien.etat.value.connecte) { changeMs = horloge(); lien.regleFrequence(hz) }
    }

    // ------------------------------------------------------------ sending

    /** When the last frame went, and what became of the last one asked. */
    @Volatile private var derniereMs = 0L
    @Volatile var envoi = ""; private set

    fun issEnVue(): Boolean = horloge().let { m -> listOf(m, m + 60_000L).any { (iss(it)?.elevationDeg ?: -90.0) > 0.0 } }

    /** The path asked: the ISS digipeater, the terrestrial network, or where APRS works now. */
    fun chemin(choix: String): List<String> = when (choix) {
        "ARISS" -> listOf("ARISS")
        "WIDE" -> listOf("WIDE1-1", "WIDE2-1")
        // A satellite of the table chosen by its key; else where APRS works now (the ISS's path being the table's, or the operator's).
        else -> cheminSatellite(choix) ?: EmissionKiss.chemin(station.settings.aprsTravail, issEnVue()).let { c ->
            if (c == listOf("ARISS")) cheminSatellite("ISS") ?: c else c
        }
    }

    /** The path of the satellites' table for one of its keys ([CheminsAprsPc.parCle]); null: not a key of it. */
    @Volatile var cheminSatellite: (String) -> List<String>? = { null }

    /**
     * Sends **one** frame through the radio: [type] "message" (to [dest],
     * numbered for its ack when [numero]), "position" (the QTH, with [texte]
     * as comment) or "statut". Null when the radio took it, else why not.
     *
     *  - [geste]: the request came from a click on this PC's own page (the
     *    server decides: local address, own origin); anything else is refused;
     *  - the settings must hold a valid callsign ([ArmementSession]);
     *  - [position] is the position joined to **this** frame
     *    ([EmissionKiss.POS_AUCUNE] by default, [EmissionKiss.POS_FLOUE],
     *    [EmissionKiss.POS_EXACTE]); only a "position" frame carries one, and
     *    without a choice it is refused;
     *  - [frequenceConfirmee]: the operator vouches for the radio's
     *    frequency when SatMe could not read it.
     */
    suspend fun emet(type: String, dest: String, texte: String, numero: Boolean, choixChemin: String, frequenceConfirmee: Boolean,
                     position: String? = null, geste: Boolean = false): String? {
        ModeDemo.refus("l'émission APRS")?.let { return it }
        val a = armement
        fun refuse(m: String): String { a?.journalise("APRS $type (TH-D72)", "refusé : $m"); return m.also { envoi = it } }
        if (!geste) return refuse("l'émission APRS part d'un clic sur la page de ce PC, pas d'une autre origine")
        if (a == null) return refuse("garde d'émission absente : rien n'est émis")
        a.refus()?.let { return refuse(it) }
        gardePuissance()?.let { return refuse(it) }
        val s = station.settings
        val info = when (type) {
            "message" -> {
                if (dest.isBlank()) return refuse("à qui ? (son indicatif)")
                if (texte.isBlank()) return refuse("le message est vide")
                AprsEmission.message(dest, texte, if (numero) EmissionKiss.numeroSuivant(s) else null)
            }
            "position" -> {
                val o = station.etat.value.observateur ?: return refuse("position inconnue (locator dans Réglages)")
                val (la, lo) = EmissionKiss.positionChoisie(s, position, o.latDeg, o.lonDeg)
                    ?: return refuse("choisir la position à joindre à cette trame : floue (moins de 500 m) ou exacte ; « aucune » = rien à envoyer")
                AprsEmission.position(la, lo, "/-", texte.ifBlank { "SatMe " + station.etat.value.locator.take(4) })
            }
            "statut" -> { if (texte.isBlank()) return refuse("le statut est vide"); AprsEmission.statut(texte) }
            else -> return refuse("quoi émettre ?")
        }
        val r = envoie(AprsEmission.trame(EmissionKiss.source(s), chemin(choixChemin), info), frequenceConfirmee)
        a.journalise("APRS $type (TH-D72)" + (if (type == "position") " [position $position]" else ""), r ?: "émis")
        return r
    }

    private suspend fun envoie(t: fr.f4ioz.satcombo.aprs.Trame, frequenceConfirmee: Boolean): String? {
        val e = lien.etat.value
        EmissionKiss.refus(e, frequenceConfirmee, t.source.indicatif, derniereMs, horloge())?.let {
            return EmissionKiss.texte(it, e).also { m -> envoi = m }
        }
        if (!lien.envoie(t)) return fr.f4ioz.satcombo.i18n.t("aprs_kiss_echec").also { envoi = it }
        derniereMs = horloge()
        aprs.ajouteEmis(t, derniereMs)
        envoi = fr.f4ioz.satcombo.i18n.t("aprs_kiss_ok")
        return null
    }

    /** Every few seconds: the ISS's arrival or its Doppler followed, one switch a minute at most (as on the phone). Never sends. */
    suspend fun tic() {
        val s = station.settings
        if (!FrequenceKiss.suivie(s.aprsTravail, s.aprsKissDoppler)) return
        val k = lien.etat.value
        if (!k.connecte || !k.initialise || k.frequenceHz == null) return
        val hz = frequenceVoulue() ?: return
        if (k.frequenceHz == hz || horloge() - changeMs < FrequenceKiss.INTERVALLE_MS) return
        changeMs = horloge()
        lien.regleFrequence(hz)
    }
}

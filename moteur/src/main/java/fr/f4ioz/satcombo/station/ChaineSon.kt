/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.station

/**
 * « Pourquoi pas de modulation ? »: the sound's way from SatMe to the rig's power, link by link, in the order the sound takes it.
 * Pure and read only: fed what was observed (the last over, the output card, the card's mixer, the rig's menus and meters), it says
 * for each link ✓ / ✗ / « non lu », and the first ✗ is the one to fix. Nothing here touches the card, the mixer or the rig.
 */
object ChaineSon {
    enum class Etat { OK, KO, NON_LU, SANS_OBJET }

    /** One link. [action]: what SatMe can do about it on a click (« carte », « mixer », « usbmod »), empty when only the operator can. */
    data class Maillon(val id: String, val nom: String, val etat: Etat, val detail: String, val action: String = "")

    /** A playback control of the card (ALSA), as `amixer` reads it. [pourcent], [db]: the lowest channel; [actif]: every channel on. */
    data class Mixer(val controle: String, val pourcent: Int?, val db: Double?, val actif: Boolean?)

    enum class EtatCarte { OK, AUCUNE, ABSENTE, RENUMEROTEE, OCCUPEE, ERREUR, RESEAU, SIMULE }

    /** The output card as found now. [proposee]: the present card of the same name SatMe can switch to; [index]: its ALSA number. */
    data class Carte(val etat: EtatCarte, val nom: String = "", val message: String = "", val proposee: String = "", val index: Int? = null)

    /** What was seen. [emis]: a real over (message, Tune or setting) lately; its samples, highest peak, the rig's TX state and meters. */
    data class Entrees(
        val emis: Boolean = false,
        val echantillons: Long = 0L,
        val creteDb: Double? = null,
        val carte: Carte? = null,
        val mixer: Mixer? = null,
        val pttVu: Boolean? = null,
        val modePoste: String? = null,
        val donneesCoche: Boolean = true,
        val menus: MenusModulation? = null,
        val reseau: Boolean = false,
        val alc: Int? = null,
        val po: Int? = null,
    )

    /** Under this peak (dBFS) SatMe's own sound counts as nothing. */
    const val SILENCE_DB = -60.0
    /** A mixer at or under this (percent) is very low. */
    const val MIXER_BAS = 25
    /** Po (of 255) at or under this: no power. */
    const val PO_MUET = 2
    /** ALC (of 255) from which it moves. */
    const val ALC_BOUGE = 12

    fun diagnostique(e: Entrees): List<Maillon> {
        val l = ArrayList<Maillon>()
        val pasEmis = "pas d'émission récente : « Tester en émission » ou un Tune pour le mesurer"
        // 1. SatMe's own sound.
        l += when {
            !e.emis -> Maillon("son", "Son envoyé par SatMe", Etat.NON_LU, pasEmis)
            e.echantillons <= 0L -> Maillon("son", "Son envoyé par SatMe", Etat.KO, "SatMe n'a envoyé aucun son à la carte pendant l'émission")
            e.creteDb == null || e.creteDb < SILENCE_DB -> Maillon("son", "Son envoyé par SatMe", Etat.KO,
                "SatMe envoie un son nul : monter « Niveau audio » (onglet Son)")
            else -> Maillon("son", "Son envoyé par SatMe", Etat.OK, "crête " + fmt(e.creteDb) + " dBFS")
        }
        // 2. The output card.
        val c = e.carte
        val nomCarte = c?.let { court(it.nom) }.orEmpty()
        l += when (c?.etat) {
            null -> Maillon("carte", "Carte son de sortie", Etat.NON_LU, "carte non lue")
            EtatCarte.RESEAU -> Maillon("carte", "Carte son de sortie", Etat.SANS_OBJET, "son par le réseau (LAN) : pas de carte du PC")
            EtatCarte.SIMULE -> Maillon("carte", "Carte son de sortie", Etat.SANS_OBJET, "poste simulé : aucune carte ouverte")
            EtatCarte.OK -> Maillon("carte", "Carte son de sortie", Etat.OK, "« $nomCarte »" + (c.index?.let { " (carte $it)" } ?: ""))
            EtatCarte.AUCUNE -> Maillon("carte", "Carte son de sortie", Etat.KO,
                "aucune carte de sortie choisie et celle du poste n'est pas reconnue : la choisir dans Réglages › Émission")
            EtatCarte.RENUMEROTEE -> Maillon("carte", "Carte son de sortie", Etat.KO,
                "la carte « $nomCarte » a changé de numéro (" + c.message + ") : SatMe envoyait le son à l'ancienne place", "carte")
            EtatCarte.OCCUPEE -> Maillon("carte", "Carte son de sortie", Etat.KO, c.message + " : la libérer dans l'autre logiciel")
            EtatCarte.ABSENTE -> Maillon("carte", "Carte son de sortie", Etat.KO,
                c.message.ifBlank { "carte « $nomCarte » absente : brancher le câble USB du poste" }, if (c.proposee.isNotBlank()) "carte" else "")
            EtatCarte.ERREUR -> Maillon("carte", "Carte son de sortie", Etat.KO, c.message.ifBlank { "la carte ne s'ouvre pas" }, if (c.proposee.isNotBlank()) "carte" else "")
        }
        // 3. The card's own volume (ALSA).
        val m = e.mixer
        l += when {
            c?.etat == EtatCarte.RESEAU || c?.etat == EtatCarte.SIMULE -> Maillon("mixer", "Volume de la carte (ALSA)", Etat.SANS_OBJET, "sans objet")
            m == null -> Maillon("mixer", "Volume de la carte (ALSA)", Etat.NON_LU, "volume non lu (pas de commande amixer, ou carte inconnue)")
            m.actif == false -> Maillon("mixer", "Volume de la carte (ALSA)", Etat.KO, "« ${m.controle} » est coupé (muet)", "mixer")
            m.pourcent != null && m.pourcent <= MIXER_BAS -> Maillon("mixer", "Volume de la carte (ALSA)", Etat.KO,
                "« ${m.controle} » très bas (${m.pourcent} %)", "mixer")
            else -> Maillon("mixer", "Volume de la carte (ALSA)", Etat.OK, "« ${m.controle} » " + (m.pourcent?.let { "$it %" } ?: "") + (m.db?.let { " (" + fmt(it) + " dB)" } ?: ""))
        }
        // 4. The rig keyed.
        l += when (e.pttVu) {
            null -> Maillon("ptt", "PTT vu par le poste", Etat.NON_LU, if (e.emis) "état d'émission du poste non lu" else pasEmis)
            false -> Maillon("ptt", "PTT vu par le poste", Etat.KO, "le poste n'a pas dit qu'il émettait : liaison CAT (câble USB, CI-V) à vérifier")
            true -> Maillon("ptt", "PTT vu par le poste", Etat.OK, "le poste est passé en émission")
        }
        // 5. The data mode (the sound taken from DATA MOD).
        val mode = e.modePoste?.takeIf { it.isNotBlank() }
        l += when {
            mode != null && mode.endsWith("-D") -> Maillon("mode", "Mode données (USB-D)", Etat.OK, "poste en $mode")
            mode != null && e.donneesCoche -> Maillon("mode", "Mode données (USB-D)", Etat.KO,
                "le poste était en $mode, pas en mode données : il prend alors le son du micro")
            mode != null -> Maillon("mode", "Mode données (USB-D)", Etat.NON_LU,
                "« Mode données » décoché : le poste en $mode prend le son de DATA OFF MOD (le mettre sur USB)")
            else -> Maillon("mode", "Mode données (USB-D)", Etat.NON_LU, "mode du poste non lu")
        }
        // 6 and 7. The rig's menus.
        val me = e.menus
        l += when {
            me?.dataMod == null -> Maillon("datamod", "DATA MOD", Etat.NON_LU, "menu non lu (IC-9700 par le CAT seulement)")
            else -> AvertissementNiveau.dataMod(me, e.reseau)?.let { Maillon("datamod", "DATA MOD", Etat.KO, it) }
                ?: Maillon("datamod", "DATA MOD", Etat.OK, if (e.reseau) "LAN" else "USB")
        }
        l += when {
            e.reseau -> Maillon("usbmod", "USB MOD Level", Etat.SANS_OBJET, "son par le réseau")
            me?.usbModLevel == null -> Maillon("usbmod", "USB MOD Level", Etat.NON_LU, "menu non lu (IC-9700 par le CAT seulement)")
            else -> AvertissementNiveau.usbMod(me, false)?.let { Maillon("usbmod", "USB MOD Level", Etat.KO, it, "usbmod") }
                ?: Maillon("usbmod", "USB MOD Level", Etat.OK, "${me.pourcentUsb} %")
        }
        // 8. What the rig does with it.
        val po = e.po; val alc = e.alc
        l += when {
            po == null -> Maillon("rf", "Puissance (Po) et ALC", Etat.NON_LU, if (e.emis) "Po non lue pendant l'émission" else pasEmis)
            po > PO_MUET -> Maillon("rf", "Puissance (Po) et ALC", Etat.OK, "Po $po/255" + (alc?.let { " · ALC $it/255" } ?: ""))
            alc != null && alc >= ALC_BOUGE -> Maillon("rf", "Puissance (Po) et ALC", Etat.KO,
                "l'ALC bouge mais Po reste à 0 : puissance RF à 0, ROS trop fort ou protection du poste (antenne, câble)")
            else -> Maillon("rf", "Puissance (Po) et ALC", Etat.KO,
                "Po et ALC à 0 : le son n'arrive pas au poste (câble USB, volume Windows/Linux de « USB Audio CODEC », DATA MOD)")
        }
        return l
    }

    /** The first link that fails, null when none does. */
    fun premier(l: List<Maillon>): Maillon? = l.firstOrNull { it.etat == Etat.KO }

    /** One line for the page: the first failure, or what was not read. */
    fun resume(l: List<Maillon>): String {
        premier(l)?.let { return it.nom + " : " + it.detail }
        val nl = l.filter { it.etat == Etat.NON_LU }
        return if (nl.isEmpty()) "chaîne du son correcte" else "rien de faux trouvé ; non lu : " + nl.joinToString(", ") { it.nom }
    }

    private fun court(nom: String) = nom.replace(Regex("\\s*\\[[^]]*]\\s*$"), "").trim().ifEmpty { nom }
    private fun fmt(d: Double) = (Math.round(d * 10) / 10.0).toString().replace('.', ',')

    // ------------------------------------------------------------ amixer's output

    private val ENTETE = Regex("^\\s*Simple mixer control '(.+)',(\\d+)\\s*$")
    private val CANAL = Regex("^\\s*([A-Za-z][A-Za-z ]*?):\\s*Playback\\b(.*)$")
    private val POURCENT = Regex("\\[(\\d{1,3})%]")
    private val DB = Regex("\\[(-?\\d+(?:\\.\\d+)?)dB]")
    private val ONOFF = Regex("\\[(on|off)]")

    /**
     * The playback controls in `amixer -c N scontents` (or `sget`) output. Lines that do not parse are skipped; a control with no
     * playback channel is left out. Capture channels are ignored.
     */
    fun litAmixer(texte: String): List<Mixer> {
        val r = ArrayList<Mixer>()
        var nom: String? = null
        var pcts = ArrayList<Int>(); var dbs = ArrayList<Double>(); var etats = ArrayList<Boolean>(); var vu = false
        fun clos() {
            val n = nom ?: return
            if (vu) r += Mixer(n, pcts.minOrNull(), dbs.minOrNull(), if (etats.isEmpty()) null else etats.all { it })
        }
        for (ligne in texte.lineSequence()) {
            val e = ENTETE.find(ligne.trimEnd())
            if (e != null) { clos(); nom = e.groupValues[1]; pcts = ArrayList(); dbs = ArrayList(); etats = ArrayList(); vu = false; continue }
            if (nom == null) continue
            val c = CANAL.find(ligne) ?: continue
            val reste = c.groupValues[2]
            // « Playback channels: … » and « Limits: Playback 0 - 128 » carry no level.
            if (!reste.contains('[')) continue
            val p = POURCENT.find(reste)?.groupValues?.get(1)?.toIntOrNull()
            val d = DB.find(reste)?.groupValues?.get(1)?.toDoubleOrNull()
            val o = ONOFF.find(reste)?.groupValues?.get(1)
            if (p == null && o == null) continue
            vu = true
            p?.let { pcts += it.coerceIn(0, 100) }; d?.let { dbs += it }; o?.let { etats += it == "on" }
        }
        clos()
        return r
    }

    /** The control that carries the card's playback: PCM first, then Speaker, Master, Headphone, then the first with a volume. */
    fun choisitMixer(l: List<Mixer>): Mixer? {
        for (n in listOf("PCM", "Speaker", "Master", "Headphone")) l.firstOrNull { it.controle.equals(n, true) }?.let { return it }
        return l.firstOrNull { it.pourcent != null } ?: l.firstOrNull()
    }
}

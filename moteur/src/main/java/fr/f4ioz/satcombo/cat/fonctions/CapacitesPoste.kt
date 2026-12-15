/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.cat.fonctions

import fr.f4ioz.satcombo.cat.fonctions.Groupe.*
import fr.f4ioz.satcombo.cat.fonctions.TypeFonction.*

/**
 * The tables ([Capacites]) of the six rigs. Written from the rigs' documentation (each function says its [Fonction.source]), reading the
 * other programs for ideas only (Hamlib's rig backends, pihpsdr's radio menus) and rewriting everything. **Not tried on any rig.**
 *
 * - **TS-2000**: the instruction manual's PC control command table (`AG`, `RG`, `SQ`, `GT`, `RA`, `PA`, `NB`, `NL`, `NR`, `RL`, `NT`, `BC`, `SH`,
 *   `SL`, `KS`, `MG`, `PR`, `VX`, `VG`, `VD`, `PC`, `AC`, `LK`, `AN`, `SC`, `MC`, `XT`, `SM`, `RM`); `RT` (the RIT switch) is Hamlib's Kenwood backend's.
 * - **IC-7000, IC-9700**: the CI-V lists of their manuals (`14` levels, `16` functions, `11`, `12`, `07`, `0F`, `21`, `08`, `15` meters); the
 *   IC-9700's break-in `16 47` and power `14 0A` were already driven by SatMe's engine.
 * - **FT-920**: the CAT table as Hamlib's FT-920 backend reads it (`01` split, `05` VFO, `09` clarifier, `81` tuner in line or not, `8C` filter, `FA`
 *   status flags). Its tuner start (`82`) is never sent.
 * - **G90**: what the Radioddity guide's table lists and SatMe already drives: VFO A/B, split, power, the meters. The rest is « non piloté ».
 * - **Brick2** (lot « brick2fonctions »): no CAT line — a software receiver: its filter, AGC, noise processing, gain and mode are TellusMe's own engine's settings ([Cmd.Logiciel]).
 */
object CapacitesPoste {
    private fun ch(v: Int, fr: String, en: String = fr) = Choix(v, fr, en)
    private val ARRET = ch(0, "Coupé", "Off")
    /** The Brick2's receive modes, in the order of TellusMe's ModesTellus.BRICK2_RX (a TellusMe test keeps the two equal). */
    val MODES_BRICK2 = listOf("LSB", "USB", "DSB", "CW", "CW-R", "AM", "SAM", "FM", "DIGU", "DIGL", "SPEC")

    // ------------------------------------------------------------------------------------------------ TS-2000 (Kenwood)
    private fun kw(nom: String, largeur: Int) = Cmd.Kw("$nom;", { v -> "$nom%0${largeur}d;".format(v) }, Regex("^$nom(\\d{$largeur});$"))
    private fun kwDeux(nom: String, ecrire: (Int) -> String, chiffres: String) = Cmd.Kw("$nom;", ecrire, Regex("^$nom$chiffres;$"))

    val TS2000: Capacites = run {
        val s = "TS-2000, manuel, tableau des commandes PC"
        fun f(id: String, fr: String, en: String, g: Groupe, t: TypeFonction, c: Cmd, min: Int = 0, max: Int = 1, pas: Int = 1, unite: String = "", choix: List<Choix> = emptyList(),
              lecture: Boolean = true, ecriture: Boolean = true, emission: Boolean = false, surPlace: Boolean = false, src: String) =
            Fonction(id, fr, en, g, t, c, min, max, pas, unite, choix, lecture, ecriture, emission, surPlace, "$s : $src")
        Capacites("TS2000", "Kenwood TS-2000", listOf(
            f("af", "Volume (gain AF)", "AF gain", RECEPTEUR, CURSEUR, Cmd.Kw("AG0;", { "AG0%03d;".format(it) }, Regex("^AG0(\\d{3});$")), 0, 255, unite = "/255", src = "AG"),
            f("rf", "Gain HF (RF)", "RF gain", RECEPTEUR, CURSEUR, kw("RG", 3), 0, 255, unite = "/255", src = "RG"),
            f("sql", "Squelch", "Squelch", RECEPTEUR, CURSEUR, Cmd.Kw("SQ0;", { "SQ0%03d;".format(it) }, Regex("^SQ0(\\d{3});$")), 0, 255, unite = "/255", src = "SQ"),
            f("att", "Atténuateur", "Attenuator", RECEPTEUR, INTERRUPTEUR, kwDeux("RA", { "RA%02d;".format(it) }, "(\\d{2})\\d{2}"), src = "RA"),
            f("preampli", "Préampli", "Pre-amp", RECEPTEUR, INTERRUPTEUR, kwDeux("PA", { "PA$it;" }, "(\\d)\\d"), src = "PA"),
            f("agc", "Constante AGC (0 = coupé, 1 à 20)", "AGC constant (0 = off, 1 to 20)", RECEPTEUR, CURSEUR, kw("GT", 3), 0, 20, src = "GT (inutilisable en FM)"),
            f("rit", "RIT", "RIT", RECEPTEUR, INTERRUPTEUR, kw("RT", 1), src = "RT (Hamlib, backend Kenwood : le manuel en donne la mise en marche par l'écran « IF »)"),
            f("verrou", "Verrouillage du réglage", "Frequency lock", RECEPTEUR, INTERRUPTEUR, kwDeux("LK", { "LK${it}0;" }, "(\\d)\\d"), src = "LK"),
            f("scan", "Balayage", "Scan", RECEPTEUR, INTERRUPTEUR, kw("SC", 1), src = "SC"),
            f("sl", "Filtre DSP : coupure basse (indice 0 à 11 en BLU)", "DSP filter: low cut (index 0 to 11 in SSB)", FILTRES, CURSEUR, kw("SL", 2), 0, 11, src = "SL"),
            f("sh", "Filtre DSP : coupure haute (indice 0 à 11 en BLU)", "DSP filter: high cut (index 0 to 11 in SSB)", FILTRES, CURSEUR, kw("SH", 2), 0, 11, src = "SH"),
            f("nb", "Réducteur d'impulsions (NB)", "Noise blanker (NB)", DSP, INTERRUPTEUR, kw("NB", 1), src = "NB"),
            f("nb-niv", "Niveau du NB (1 à 10)", "NB level (1 to 10)", DSP, CURSEUR, kw("NL", 3), 1, 10, src = "NL"),
            f("nr", "Réduction de bruit (NR)", "Noise reduction (NR)", DSP, CHOIX, kw("NR", 1), choix = listOf(ARRET, ch(1, "NR 1"), ch(2, "NR 2")), src = "NR"),
            f("nr-niv", "Niveau du NR (0 à 9)", "NR level (0 to 9)", DSP, CURSEUR, kw("RL", 2), 0, 9, src = "RL"),
            f("anf", "Notch automatique", "Auto notch", DSP, INTERRUPTEUR, kw("NT", 1), src = "NT"),
            f("bc", "Annuleur de battement", "Beat canceller", DSP, CHOIX, kw("BC", 1), choix = listOf(ARRET, ch(1, "Automatique", "Auto"), ch(2, "Manuel", "Manual")), src = "BC"),
            f("cw-vitesse", "Vitesse du manipulateur", "Keyer speed", CW, CURSEUR, kw("KS", 3), 10, 60, unite = "wpm", src = "KS"),
            f("micro", "Gain micro", "Microphone gain", VOIX, CURSEUR, kw("MG", 3), 0, 100, unite = "%", emission = true, src = "MG"),
            f("comp", "Compresseur de parole", "Speech processor", VOIX, INTERRUPTEUR, kw("PR", 1), emission = true, src = "PR"),
            f("vox", "VOX (mise en marche)", "VOX (on / off)", VOIX, INTERRUPTEUR, kw("VX", 1), emission = true, surPlace = true, src = "VX"),
            f("vox-gain", "Gain du VOX (0 à 9)", "VOX gain (0 to 9)", VOIX, CURSEUR, kw("VG", 3), 0, 9, emission = true, src = "VG"),
            f("vox-delai", "Retard du VOX", "VOX delay", VOIX, CURSEUR, kw("VD", 4), 0, 3000, 150, "ms", emission = true, src = "VD"),
            f("memoire", "Rappel d'une mémoire (0 à 299)", "Recall a memory (0 to 299)", MEMOIRES, ACTION, kw("MC", 3), 0, 299, src = "MC"),
            f("ant", "Antenne 1 / 2", "Antenna 1 / 2", ANTENNE, CHOIX, kw("AN", 1), choix = listOf(ch(1, "Antenne 1", "Antenna 1"), ch(2, "Antenne 2", "Antenna 2")), emission = true, src = "AN"),
            f("smetre", "S-mètre", "S-meter", MESURES, CURSEUR, kw("SM0", 4), 0, 30, unite = "pts", ecriture = false, src = "SM0"),
            f("ros", "ROS (sélectionne le compteur du poste)", "SWR (selects the rig's meter)", MESURES, CURSEUR, Cmd.Kw("RM;", null, Regex("^RM1(\\d{4});$"), avant = "RM1;"), 0, 30, unite = "pts", ecriture = false, src = "RM"),
            f("alc", "ALC (sélectionne le compteur du poste)", "ALC (selects the rig's meter)", MESURES, CURSEUR, Cmd.Kw("RM;", null, Regex("^RM3(\\d{4});$"), avant = "RM3;"), 0, 30, unite = "pts", ecriture = false, src = "RM"),
            f("puissance", "Puissance de sortie", "Output power", EMISSION, CURSEUR, kw("PC", 3), 5, 100, unite = "W", emission = true, src = "PC (5 à 100 W ; 50 W en 430 MHz, 10 W en 1,2 GHz)"),
            f("xit", "XIT", "XIT", EMISSION, INTERRUPTEUR, kw("XT", 1), emission = true, src = "XT"),
            f("coupleur", "Coupleur d'antenne intégré en ligne (jamais d'accord lancé)", "Built-in tuner in line (a tuning is never started)", EMISSION, INTERRUPTEUR, Cmd.KwCoupleur, emission = true, src = "AC (P3 toujours 0)"),
        ))
    }

    // ------------------------------------------------------------------------------------------------ Icom CI-V
    private fun civ(cmd: Int, sub: Int? = null, forme: Forme) = Cmd.Civ(cmd, listOfNotNull(sub), forme)

    /** The Icom table shared by the IC-7000 and the IC-9700; [neuf] is the IC-9700. */
    private fun icom(id: String, libelle: String, neuf: Boolean): Capacites {
        val s = "$libelle, liste CI-V"
        fun niv(i: String, fr: String, en: String, g: Groupe, sub: Int, unite: String = "/255", emission: Boolean = false, cmd: Int = 0x14) =
            Fonction(i, fr, en, g, CURSEUR, civ(cmd, sub, Forme.NIVEAU), 0, 255, 1, unite, emptyList(), true, true, emission, false, "$s : %02X %02X".format(cmd, sub))
        fun onoff(i: String, fr: String, en: String, g: Groupe, sub: Int, cmd: Int = 0x16, emission: Boolean = false, surPlace: Boolean = false, lecture: Boolean = true) =
            Fonction(i, fr, en, g, INTERRUPTEUR, civ(cmd, sub, Forme.OCTET), 0, 1, 1, "", emptyList(), lecture, true, emission, surPlace, "$s : %02X %02X".format(cmd, sub))
        val l = ArrayList<Fonction>()
        l += niv("af", "Volume (gain AF)", "AF gain", RECEPTEUR, 0x01)
        l += niv("rf", "Gain HF (RF)", "RF gain", RECEPTEUR, 0x02)
        l += niv("sql", "Squelch", "Squelch", RECEPTEUR, 0x03)
        if (!neuf) l += Fonction("att", "Atténuateur", "Attenuator", RECEPTEUR, CHOIX, civ(0x11, null, Forme.OCTET), 0, 1, 1, "", listOf(ch(0, "Aucun", "None"), ch(0x20, "20 dB")), true, true, false, false, "$s : 11")
        l += Fonction("preampli", "Préampli", "Pre-amp", RECEPTEUR, CHOIX, civ(0x16, 0x02, Forme.OCTET), 0, 1, 1, "",
            if (neuf) listOf(ARRET, ch(1, "Préampli", "Pre-amp")) else listOf(ARRET, ch(1, "Préampli 1", "Pre-amp 1"), ch(2, "Préampli 2", "Pre-amp 2")), true, true, false, false, "$s : 16 02")
        l += Fonction("agc", "AGC", "AGC", RECEPTEUR, CHOIX, civ(0x16, 0x12, Forme.OCTET), 1, 3, 1, "", listOf(ch(1, "Rapide", "Fast"), ch(2, "Moyen", "Mid"), ch(3, "Lent", "Slow")), true, true, false, false, "$s : 16 12")
        l += onoff("rit", "RIT", "RIT", RECEPTEUR, 0x01, cmd = 0x21)
        if (neuf) l += onoff("verrou", "Verrouillage du réglage", "Dial lock", RECEPTEUR, 0x50)
        l += Fonction("vfo", "VFO A / B", "VFO A / B", RECEPTEUR, CHOIX, civ(0x07, null, Forme.OCTET), 0, 1, 1, "", listOf(ch(0, "VFO A"), ch(1, "VFO B")), false, true, false, false, "$s : 07")
        if (!neuf) {
            l += Fonction("vfo-egal", "A = B", "A = B", RECEPTEUR, ACTION, Cmd.CivFixe(0x07, listOf(0xA0)), 0, 0, 1, "", emptyList(), false, true, false, false, "$s : 07 A0")
            l += Fonction("vfo-echange", "Échange A / B", "Swap A / B", RECEPTEUR, ACTION, Cmd.CivFixe(0x07, listOf(0xB0)), 0, 0, 1, "", emptyList(), false, true, false, false, "$s : 07 B0")
            l += Fonction("filtre", "Filtre FIL1 à FIL3 (mode en cours)", "Filter FIL1 to FIL3 (current mode)", FILTRES, CHOIX, Cmd.CivFiltre, 1, 3, 1, "", listOf(ch(1, "FIL1"), ch(2, "FIL2"), ch(3, "FIL3")), true, true, false, false, "$s : 04 / 06")
        }
        l += niv("pbt-int", "PBT intérieur", "Inner PBT", FILTRES, 0x07)
        l += niv("pbt-ext", "PBT extérieur", "Outer PBT", FILTRES, 0x08)
        l += niv("notch-pos", "Position du notch manuel", "Manual notch position", FILTRES, 0x0D)
        l += onoff("notch", "Notch manuel", "Manual notch", FILTRES, 0x48)
        l += onoff("nb", "Réducteur d'impulsions (NB)", "Noise blanker (NB)", DSP, 0x22)
        l += niv("nb-niv", "Niveau du NB", "NB level", DSP, 0x12)
        l += onoff("nr", "Réduction de bruit (NR)", "Noise reduction (NR)", DSP, 0x40)
        l += niv("nr-niv", "Niveau du NR", "NR level", DSP, 0x06)
        l += onoff("anf", "Notch automatique", "Auto notch", DSP, 0x41)
        l += Fonction("cw-tonalite", "Tonalité CW (300 à 900 Hz)", "CW pitch (300 to 900 Hz)", CW, CURSEUR, civ(0x14, 0x09, Forme.NIVEAU), 0, 255, 1, "cwhz", emptyList(), true, true, false, false, "$s : 14 09")
        l += Fonction("cw-vitesse", "Vitesse du manipulateur (6 à 48 mots/min)", "Keyer speed (6 to 48 wpm)", CW, CURSEUR, civ(0x14, 0x0C, Forme.NIVEAU), 0, 255, 1, "wpm648", emptyList(), true, true, false, false, "$s : 14 0C")
        l += Fonction("break-in", "Break-in (BK-IN)", "Break-in (BK-IN)", CW, CHOIX, civ(0x16, 0x47, Forme.OCTET), 0, 2, 1, "", listOf(ARRET, ch(1, "Semi"), ch(2, "Total", "Full")), true, true, true, true, "$s : 16 47")
        l += niv("break-in-delai", "Retard du break-in", "Break-in delay", CW, 0x0F, emission = true)
        l += niv("micro", "Gain micro", "Microphone gain", VOIX, 0x0B, emission = true)
        l += onoff("comp", "Compresseur de parole", "Speech compressor", VOIX, 0x44, emission = true)
        l += niv("comp-niv", "Niveau du compresseur", "Compressor level", VOIX, 0x0E, emission = true)
        l += onoff("moniteur", "Moniteur d'émission", "Transmit monitor", VOIX, 0x45)
        l += niv("moniteur-niv", "Niveau du moniteur", "Monitor level", VOIX, 0x15)
        l += onoff("vox", "VOX (mise en marche)", "VOX (on / off)", VOIX, 0x46, emission = true, surPlace = true)
        l += niv("vox-gain", "Gain du VOX", "VOX gain", VOIX, 0x16, emission = true)
        l += niv("anti-vox", "Anti-VOX", "Anti-VOX", VOIX, 0x17, emission = true)
        l += Fonction("memoire", "Rappel d'une mémoire (1 à 99)", "Recall a memory (1 to 99)", MEMOIRES, ACTION, Cmd.CivMemoire, 1, 99, 1, "", emptyList(), false, true, false, false, "$s : 08")
        if (!neuf) l += Fonction("ant", "Antenne 1 / 2", "Antenna 1 / 2", ANTENNE, CHOIX, civ(0x12, null, Forme.OCTET), 0, 1, 1, "", listOf(ch(0, "Antenne 1", "Antenna 1"), ch(1, "Antenne 2", "Antenna 2")), true, true, true, false, "$s : 12")
        l += Fonction("smetre", "S-mètre", "S-meter", MESURES, CURSEUR, civ(0x15, 0x02, Forme.NIVEAU), 0, 255, 1, "/255", emptyList(), true, false, false, false, "$s : 15 02")
        l += Fonction("po", "Puissance mesurée (Po)", "Output power meter (Po)", MESURES, CURSEUR, civ(0x15, 0x11, Forme.NIVEAU), 0, 255, 1, "/255", emptyList(), true, false, false, false, "$s : 15 11")
        l += Fonction("ros", "ROS", "SWR", MESURES, CURSEUR, civ(0x15, 0x12, Forme.NIVEAU), 0, 255, 1, "/255", emptyList(), true, false, false, false, "$s : 15 12")
        l += Fonction("alc", "ALC", "ALC", MESURES, CURSEUR, civ(0x15, 0x13, Forme.NIVEAU), 0, 255, 1, "/255", emptyList(), true, false, false, false, "$s : 15 13")
        l += niv("puissance", "Puissance de sortie", "Output power", EMISSION, 0x0A, emission = true)
        l += Fonction("split", "Split", "Split", EMISSION, INTERRUPTEUR, civ(0x0F, null, Forme.OCTET), 0, 1, 1, "", emptyList(), true, true, true, false, "$s : 0F")
        l += onoff("xit", "ΔTX (XIT)", "ΔTX (XIT)", EMISSION, 0x02, cmd = 0x21, emission = true)
        return Capacites(id, libelle, l)
    }

    val IC7000: Capacites = icom("IC7000", "Icom IC-7000", false)
    val IC9700: Capacites = icom("IC9700", "Icom IC-9700", true)

    // ------------------------------------------------------------------------------------------------ Xiegu G90
    val G90: Capacites = run {
        val s = "G90, guide CI-V de Radioddity, tableau 1"
        Capacites("G90", "Xiegu G90", listOf(
            Fonction("vfo", "VFO A / B", "VFO A / B", RECEPTEUR, CHOIX, civ(0x07, null, Forme.OCTET), 0, 1, 1, "", listOf(ch(0, "VFO A"), ch(1, "VFO B")), false, true, false, false, "$s : 07"),
            Fonction("smetre", "S-mètre", "S-meter", MESURES, CURSEUR, civ(0x15, 0x02, Forme.NIVEAU), 0, 255, 1, "/255", emptyList(), true, false, false, false, "$s : 15 02"),
            Fonction("po", "Puissance mesurée (Po)", "Output power meter (Po)", MESURES, CURSEUR, civ(0x15, 0x11, Forme.NIVEAU), 0, 255, 1, "/255", emptyList(), true, false, false, false, "$s : 15 11"),
            Fonction("ros", "ROS", "SWR", MESURES, CURSEUR, civ(0x15, 0x12, Forme.NIVEAU), 0, 255, 1, "/255", emptyList(), true, false, false, false, "$s : 15 12"),
            Fonction("puissance", "Puissance de sortie (2 à 20 W)", "Output power (2 to 20 W)", EMISSION, CURSEUR, civ(0x14, 0x0A, Forme.NIVEAU), 0, 255, 1, "/255", emptyList(), false, true, true, false, "$s : 14 0A (relecture non garantie)"),
            Fonction("split", "Split", "Split", EMISSION, INTERRUPTEUR, civ(0x0F, null, Forme.OCTET), 0, 1, 1, "", emptyList(), false, true, true, false, "$s : 0F"),
        ))
    }

    // ------------------------------------------------------------------------------------------------ Yaesu FT-920
    private fun yae(p4: (Int) -> Int) = { v: Int -> intArrayOf(0, 0, 0, p4(v)) }
    val FT920: Capacites = run {
        val s = "FT-920, table CAT (backend Hamlib FT-920)"
        Capacites("FT920", "Yaesu FT-920", listOf(
            Fonction("vfo", "VFO A / B", "VFO A / B", RECEPTEUR, CHOIX, Cmd.Yae(0x05, yae { it }, "vfo"), 0, 1, 1, "", listOf(ch(0, "VFO A"), ch(1, "VFO B")), true, true, false, false, "$s : 05, état FA"),
            Fonction("rit", "RIT", "RIT", RECEPTEUR, INTERRUPTEUR, Cmd.Yae(0x09, { v -> intArrayOf(v, 0, 0, 0) }), 0, 1, 1, "", emptyList(), false, true, false, false, "$s : 09 (P1 = 0 ou 1)"),
            Fonction("etroit-a", "Filtre étroit, VFO A", "Narrow filter, VFO A", FILTRES, INTERRUPTEUR, Cmd.Yae(0x8C, yae { if (it == 1) 0x02 else 0x00 }), 0, 1, 1, "", emptyList(), false, true, false, false, "$s : 8C"),
            Fonction("etroit-b", "Filtre étroit, VFO B", "Narrow filter, VFO B", FILTRES, INTERRUPTEUR, Cmd.Yae(0x8C, yae { if (it == 1) 0x82 else 0x80 }), 0, 1, 1, "", emptyList(), false, true, false, false, "$s : 8C"),
            Fonction("split", "Split", "Split", EMISSION, INTERRUPTEUR, Cmd.Yae(0x01, yae { it }, "split"), 0, 1, 1, "", emptyList(), true, true, true, false, "$s : 01, état FA"),
            Fonction("xit", "XIT", "XIT", EMISSION, INTERRUPTEUR, Cmd.Yae(0x09, { v -> intArrayOf(0x80 or v, 0, 0, 0) }), 0, 1, 1, "", emptyList(), false, true, true, false, "$s : 09 (P1 = 80 ou 81)"),
            Fonction("coupleur", "Coupleur d'antenne en ligne (jamais d'accord lancé)", "Antenna tuner in line (a tuning is never started)", EMISSION, INTERRUPTEUR, Cmd.Yae(0x81, yae { it }, "coupleur"), 0, 1, 1, "", emptyList(), true, true, true, false, "$s : 81 (le 82, départ d'accord, n'est jamais envoyé)"),
        ))
    }

    // ------------------------------------------------------------------------------------------------ Brick2 and none
    /**
     * The Brick2 (Hermes class) is a rig like the others for the functions, but **no line**: it is a software receiver, so each function is a
     * setting of TellusMe's own engine (TellusMe's ReglagesRx through `/api/rx/dsp`, GainRx through
     * `/api/brick/gain`, the demodulator's mode and volume) — only what that engine already does, nothing made up. Receive side only: the
     * transmit side of the Brick2 (drive, MOX) belongs to the transmit core and its guard, and has no setting of its own outside a transmission,
     * so no function here is marked [Fonction.emission]. The dial, the step and VFO A / B live in the page's header (this browser), not here.
     */
    val BRICK2: Capacites = run {
        val l = ArrayList<Fonction>()
        fun f(id: String, fr: String, en: String, g: Groupe, t: TypeFonction, min: Int = 0, max: Int = 1, pas: Int = 1, unite: String = "", choix: List<Choix> = emptyList(),
              lecture: Boolean = true, ecriture: Boolean = true, src: String) {
            l += Fonction(id, fr, en, g, t, Cmd.Logiciel, min, max, pas, unite, choix, lecture, ecriture, false, false, "TellusMe, récepteur du Brick2 : $src")
        }
        val dsp = "traitement du son (/api/rx/dsp)"; val gain = "gain de réception (/api/brick/gain)"
        f("mode", "Mode de réception", "Receive mode", RECEPTEUR, CHOIX, choix = MODES_BRICK2.mapIndexed { i, m -> ch(i, m) }, src = "démodulateur (/api/mode)")
        f("af", "Volume (gain AF)", "AF gain", RECEPTEUR, CURSEUR, 0, 100, unite = "%", src = "volume du démodulateur (/api/brick/audio)")
        f("audio", "Son du récepteur", "Receiver audio", RECEPTEUR, INTERRUPTEUR, src = "envoi du son (/api/brick/audio)")
        f("att", "Atténuateur d'entrée (0 à 31 dB)", "Input attenuator (0 to 31 dB)", RECEPTEUR, CURSEUR, 0, 31, unite = "dB", src = gain)
        f("att-auto", "Atténuation automatique (surcharge)", "Auto attenuation (overload)", RECEPTEUR, INTERRUPTEUR, src = gain)
        f("att-max", "Plafond de l'atténuation automatique", "Auto attenuation ceiling", RECEPTEUR, CURSEUR, 0, 31, unite = "dB", src = gain)
        f("agc", "AGC (type)", "AGC (type)", RECEPTEUR, CHOIX, 0, 3, choix = listOf(ARRET, ch(1, "Lent", "Slow"), ch(2, "Moyen", "Mid"), ch(3, "Rapide", "Fast")), src = dsp)
        f("gain-fixe", "Gain fixe, AGC coupé (0 à 60 dB)", "Fixed gain, AGC off (0 to 60 dB)", RECEPTEUR, CURSEUR, 0, 60, unite = "dB", src = dsp)
        f("sql", "Squelch", "Squelch", RECEPTEUR, INTERRUPTEUR, src = dsp)
        f("sql-niv", "Seuil du squelch (−140 à 0 dB)", "Squelch threshold (−140 to 0 dB)", RECEPTEUR, CURSEUR, -140, 0, unite = "dB", src = dsp)
        f("rit", "RIT", "RIT", RECEPTEUR, INTERRUPTEUR, src = dsp)
        f("rit-hz", "Décalage du RIT (±5 000 Hz)", "RIT offset (±5,000 Hz)", RECEPTEUR, CURSEUR, -5000, 5000, 10, "Hz", src = dsp)
        f("filtre-bas", "Filtre : bord bas (Hz, borné selon le mode)", "Filter: low edge (Hz, limited by the mode)", FILTRES, CURSEUR, -5000, 5000, 50, "Hz", src = "$dsp, filtre du mode en cours")
        f("filtre-haut", "Filtre : bord haut (Hz, borné selon le mode)", "Filter: high edge (Hz, limited by the mode)", FILTRES, CURSEUR, -5000, 5000, 50, "Hz", src = "$dsp, filtre du mode en cours")
        f("filtre-largeur", "Filtre : largeur (Hz)", "Filter: width (Hz)", FILTRES, CURSEUR, 100, 10000, 50, "Hz", src = "$dsp, déduit des deux bords")
        f("filtre-decalage", "Filtre : décalage du centre (Hz)", "Filter: centre shift (Hz)", FILTRES, CURSEUR, -5000, 5000, 10, "Hz", src = "$dsp, déduit des deux bords")
        f("notch", "Notch manuel : nombre de coupures (0 à 4)", "Manual notch: how many (0 to 4)", FILTRES, CURSEUR, 0, 4, ecriture = false, src = dsp)
        f("notch-ajoute", "Notch manuel : couper la fréquence du cadran", "Manual notch: cut the dial frequency", FILTRES, ACTION, 0, 0, lecture = false, src = "$dsp (notchAjoute)")
        f("notch-efface", "Notch manuel : tout retirer", "Manual notch: remove all", FILTRES, ACTION, 0, 0, lecture = false, src = "$dsp (notches vide)")
        f("notch-largeur", "Notch manuel : largeur (20 à 400 Hz)", "Manual notch: width (20 to 400 Hz)", FILTRES, CURSEUR, 20, 400, 10, "Hz", src = dsp)
        f("nb", "Réducteur d'impulsions (NB)", "Noise blanker (NB)", DSP, INTERRUPTEUR, src = dsp)
        f("nb-niv", "Seuil du NB (2 à 20)", "NB threshold (2 to 20)", DSP, CURSEUR, 2, 20, src = dsp)
        f("nr", "Réduction de bruit (NR)", "Noise reduction (NR)", DSP, INTERRUPTEUR, src = dsp)
        f("nr-niv", "Force du NR (1 à 4)", "NR strength (1 to 4)", DSP, CURSEUR, 1, 4, src = dsp)
        f("anf", "Notch automatique", "Auto notch", DSP, INTERRUPTEUR, src = dsp)
        f("sam-bande", "AM synchrone : bande", "Synchronous AM: sideband", DSP, CHOIX, 0, 2, choix = listOf(ch(0, "Deux bandes", "Both"), ch(1, "Basse (LSB)", "Lower (LSB)"), ch(2, "Haute (USB)", "Upper (USB)")), src = dsp)
        f("memoire", "Rappel d'une mémoire (rang dans la liste, 1 à 100)", "Recall a memory (its place in the list, 1 to 100)", MEMOIRES, ACTION, 1, 100, lecture = false, src = "mémoires nommées (/api/memoires) : fréquence, mode et filtre")
        f("smetre", "S-mètre (niveau reçu, dB pleine échelle)", "S-meter (received level, dB full scale)", MESURES, CURSEUR, -140, 0, unite = "dBFS", ecriture = false, src = "niveau du récepteur")
        val ailleurs = "réglé dans l'en-tête de la page (cadran, pas, VFO A / B de ce navigateur), pas par un pilotage du poste"
        Capacites("BRICK2", "Brick2 (Hermes)", l, raisons = mapOf(
            "vfo" to ailleurs, "vfo-egal" to ailleurs, "vfo-echange" to ailleurs, "pas" to ailleurs,
            "split" to "pas avec le Brick2 pour l'instant : le récepteur suit le NCO d'émission, à vérifier sur le matériel",
            "xit" to "pas avec le Brick2 pour l'instant (il passe par le split)",
            "filtre" to "le Brick2 n'a pas de filtres FIL1 à FIL3 : son filtre se règle en Hz, groupe « Filtres »",
            "scan" to "pas de balayage dans le récepteur de TellusMe", "horloge" to "sans objet : pas d'horloge dans le Brick2 que TellusMe lise",
            "memoire-ecrit" to "les mémoires sont celles de TellusMe (page Poste ou tuile Mémoires), pas celles d'un poste", "verrou" to "pas de verrouillage du cadran dans le récepteur de TellusMe",
            "puissance" to "pas de réglage de puissance hors émission : le niveau de commande se fixe à chaque émission, derrière la garde d'émission",
        ), defaut = "sans objet pour le Brick2 : c'est un récepteur logiciel, TellusMe n'a pas cette fonction pour lui")
    }
    val AUCUN: Capacites = Capacites("AUCUN", "Aucun poste", emptyList(), "Aucun poste n'est choisi.")

    val TOUS: Map<String, Capacites> by lazy { listOf(TS2000, IC7000, IC9700, FT920, G90, BRICK2, AUCUN).associateBy { it.poste } }
    fun de(poste: String?): Capacites = TOUS[poste] ?: AUCUN
}

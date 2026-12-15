/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.cat.fonctions

import fr.f4ioz.satcombo.cat.PuissanceRf
import org.json.JSONArray
import org.json.JSONObject

/**
 * **What each rig can be asked by CAT** (lot « catcomplet », 28/11/2026, the owner's request: « bien prendre en compte la gestion des
 * fonctions de chaque poste accessible en CAT (puissance, filtre etc.) le maximum. l'idée est toujours de pouvoir faire du remote
 * aussi »). One table per rig: every function is an id, its words (French and English), its kind (switch, slider, choice, action), its
 * range, whether it can be read and written, whether it **touches the transmit side** ([Fonction.emission]) and the one command that does
 * it ([Cmd]). The interface is *generated* from these tables (a rig shows only what it can do), the three line guards are *generated* from
 * them too ([Capacites.autorisesKw], [Capacites.autorisesCiv], [Capacites.autorisesYae]): a frame that is not in a table never leaves.
 *
 * **Nothing here keys a transmitter**: no PTT, no TX, no CW message, no tuner start. A function is only a *setting* (a level, a switch, a
 * choice); the ones that act on the transmit side (the output power, the microphone, the compressor, the VOX, the tuner in line, the
 * antenna) are marked [Fonction.emission]: from afar they go only for the TX token's holder, and always by their own route.
 *
 * **Never a command made up**: only what the rig's own documentation gives — the TS-2000's instruction manual (PC control command table),
 * the IC-7000's and IC-9700's CI-V lists, the FT-920's CAT table (as Hamlib's backend reads it), the G90's CI-V guide — is here, said in
 * [Fonction.source]. What a rig does not document is listed as « non piloté pour ce poste » ([Capacites.nonPilotes]), never written blind.
 * Nothing here was tried on a rig: the tests use simulated rigs.
 */
enum class Groupe(val id: String, val fr: String, val en: String) {
    RECEPTEUR("recepteur", "Récepteur", "Receiver"), FILTRES("filtres", "Filtres", "Filters"), DSP("dsp", "Traitement du signal", "Signal processing"),
    CW("cw", "CW", "CW"), VOIX("voix", "Voix", "Voice"), MEMOIRES("memoires", "Mémoires", "Memories"), ANTENNE("antenne", "Antenne", "Antenna"),
    MESURES("mesures", "Mesures", "Meters"), EMISSION("emission", "Émission", "Transmit");
    companion object { fun de(id: String?): Groupe? = entries.firstOrNull { it.id == id } }
}

enum class TypeFonction(val id: String) { INTERRUPTEUR("interrupteur"), CURSEUR("curseur"), CHOIX("choix"), ACTION("action") }

/** One choice of a [TypeFonction.CHOIX]: the value the rig takes and its words. */
class Choix(val v: Int, val fr: String, val en: String)

/** How a function is spoken to the rig. The line's guard is made from these. */
sealed class Cmd {
    /** Kenwood: [lire] (e.g. `AG0;`) answered by a line [rep] matches (group 1 = the value), [ecrire] builds the setting; [avant] is sent first (a selection). */
    class Kw(val lire: String, val ecrire: ((Int) -> String)? = null, val rep: Regex, val avant: String? = null) : Cmd()
    /** Kenwood's internal tuner in line for the transmit side (`AC P1 P2 P3`: P2 = TX-AT; P1 kept as read, P3 = 0 so never a tuning). */
    object KwCoupleur : Cmd()
    /** Icom CI-V: command [cmd], sub-command [sub] (maybe none), the value as [forme]. */
    class Civ(val cmd: Int, val sub: List<Int> = emptyList(), val forme: Forme) : Cmd()
    /** Icom CI-V: a command with fixed data and no value (equalise VFOs…): write only. */
    class CivFixe(val cmd: Int, val data: List<Int>) : Cmd()
    /** Icom CI-V `08` + a channel in four BCD digits: recalls a memory. Write only. */
    object CivMemoire : Cmd()
    /** Icom CI-V `04` / `06`: the filter number (FIL1..3) of the mode in use. */
    object CivFiltre : Cmd()
    /** Old Yaesu 5-byte block: opcode [op], the four parameters [ecrire] builds, and what [lire] reads in the status flags (`FA`): vfo, split, coupleur. */
    class Yae(val op: Int, val ecrire: ((Int) -> IntArray)? = null, val lire: String? = null) : Cmd()
    /** A software receiver's own setting (the Brick2: TellusMe's filter, AGC, noise processing…): no line, no frame, nothing for a guard to list. */
    object Logiciel : Cmd()
}

/** Icom's value forms: a level 0000–0255 in two BCD bytes, or one byte. */
enum class Forme { NIVEAU, OCTET }

class Fonction(
    val id: String, val fr: String, val en: String, val groupe: Groupe, val type: TypeFonction, val cmd: Cmd,
    val min: Int = 0, val max: Int = 1, val pas: Int = 1, val unite: String = "", val choix: List<Choix> = emptyList(),
    val lecture: Boolean = true, val ecriture: Boolean = true,
    /** It acts on the transmit side: from afar the TX token's holder only, by `/api/poste/fonction/emission`. */
    val emission: Boolean = false,
    /** … and it stays on this PC (the VOX, the break-in: they can key from the sound or the key; the existing rule, kept). */
    val surPlace: Boolean = false,
    val source: String = "",
) {
    /** The values a write may carry. */
    fun valeurs(): List<Int> = when (type) {
        TypeFonction.INTERRUPTEUR -> listOf(0, 1)
        TypeFonction.CHOIX -> choix.map { it.v }
        TypeFonction.CURSEUR, TypeFonction.ACTION -> (min..max).toList()
    }
    fun accepte(v: Int): Boolean = when (type) {
        TypeFonction.INTERRUPTEUR -> v in 0..1
        TypeFonction.CHOIX -> choix.any { it.v == v }
        TypeFonction.CURSEUR, TypeFonction.ACTION -> v in min..max
    }
    fun json(): JSONObject = JSONObject().put("id", id).put("fr", fr).put("en", en).put("groupe", groupe.id).put("type", type.id)
        .put("min", min).put("max", max).put("pas", pas).put("unite", unite).put("lecture", lecture).put("ecriture", ecriture)
        .put("emission", emission).put("surPlace", surPlace).put("source", source)
        .put("choix", JSONArray(choix.map { JSONObject().put("v", it.v).put("fr", it.fr).put("en", it.en) }))
}

/** What a rig can be asked, and why the rest is not. */
class Capacites(
    val poste: String, val libelle: String, val fonctions: List<Fonction>, val raison: String? = null,
    /** What to say, function by function, for a wish this rig does not have (the Brick2 says where it is done instead). */
    val raisons: Map<String, String> = emptyMap(),
    /** What to say for the other wishes (default: no documented command). */
    val defaut: String = "non piloté pour ce poste (aucune commande documentée n'est retenue pour lui)",
) {
    val parId: Map<String, Fonction> = fonctions.associateBy { it.id }
    fun nonPilotes(): List<Souhait> = SOUHAITS.filter { it.id !in parId }.map { s -> Souhait(s.id, s.fr, s.en, raison ?: raisons[s.id] ?: defaut) }

    /** Kenwood: every command (without its `;`) the table lets out. */
    val autorisesKw: Set<String> by lazy {
        val s = HashSet<String>()
        for (f in fonctions) when (val c = f.cmd) {
            is Cmd.Kw -> { s += c.lire.removeSuffix(";"); c.avant?.let { s += it.removeSuffix(";") }
                if (f.ecriture) c.ecrire?.let { e -> for (v in f.valeurs()) s += e(v).removeSuffix(";") } }
            is Cmd.KwCoupleur -> { s += "AC"; for (p1 in 0..1) for (v in 0..1) s += "AC$p1${v}0" }
            else -> {}
        }
        s
    }

    /** Icom: by command byte, the data lists (sub-command and value bytes) the table lets out. */
    val autorisesCiv: Map<Int, Set<List<Int>>> by lazy {
        val m = HashMap<Int, MutableSet<List<Int>>>()
        fun ajoute(cmd: Int, d: List<Int>) { m.getOrPut(cmd) { HashSet() } += d }
        for (f in fonctions) when (val c = f.cmd) {
            is Cmd.Civ -> {
                if (f.lecture) ajoute(c.cmd, c.sub)
                if (f.ecriture) for (v in f.valeurs()) ajoute(c.cmd, c.sub + octets(c.forme, v))
            }
            is Cmd.CivFixe -> ajoute(c.cmd, c.data)
            is Cmd.CivMemoire -> for (v in f.valeurs()) ajoute(0x08, bcd4(v))
            else -> {}
        }
        m
    }

    /** Yaesu: the 5-byte blocks (parameters then opcode) the table lets out. */
    val autorisesYae: Set<List<Int>> by lazy {
        val s = HashSet<List<Int>>()
        for (f in fonctions) { val c = f.cmd as? Cmd.Yae ?: continue
            if (f.lecture && c.lire != null) s += listOf(0, 0, 0, 1, 0xFA)
            if (f.ecriture) c.ecrire?.let { e -> for (v in f.valeurs()) s += e(v).toList() + c.op } }
        s
    }

    fun json(): JSONObject = JSONObject().put("poste", poste).put("libelle", libelle).put("raison", raison ?: JSONObject.NULL)
        .put("fonctions", JSONArray(fonctions.map { it.json() }))
        .put("nonPilotes", JSONArray(nonPilotes().map { JSONObject().put("id", it.id).put("fr", it.fr).put("en", it.en).put("raison", it.raison) }))

    companion object {
        fun octets(f: Forme, v: Int): List<Int> = when (f) {
            Forme.NIVEAU -> PuissanceRf.encode(v).map { it.toInt() and 0xFF }
            Forme.OCTET -> listOf(v and 0xFF)
        }
        /** Four BCD digits, most significant first (0001 → `00 01`). */
        fun bcd4(v: Int): List<Int> = listOf((v / 1000) shl 4 or (v / 100 % 10), (v / 10 % 10) shl 4 or (v % 10))
    }
}

/** A function a rig does not have by CAT (said in the interface, with the reason). */
class Souhait(val id: String, val fr: String, val en: String, val raison: String)

private val SOUHAITS_BASE = listOf(
    Triple("vfo", "VFO A / B", "VFO A / B"), Triple("vfo-egal", "A = B", "A = B"), Triple("vfo-echange", "Échange A / B", "Swap A / B"),
    Triple("split", "Split", "Split"), Triple("filtre", "Filtre (FIL1 à FIL3)", "Filter (FIL1 to FIL3)"), Triple("pas", "Pas de syntonisation", "Tuning step"),
    Triple("scan", "Balayage", "Scan"), Triple("horloge", "Horloge du poste", "Rig clock"), Triple("memoire-ecrit", "Écriture des mémoires du poste", "Writing the rig's memories"),
    Triple("verrou", "Verrouillage", "Lock"), Triple("sql", "Squelch", "Squelch"), Triple("agc", "AGC", "AGC"),
)

/** Every function we would like for every rig (the ids of all the tables, plus the few no table has): what is missing says « non piloté pour ce poste ». */
val SOUHAITS: List<Souhait> by lazy {
    val connus = LinkedHashMap<String, Souhait>()
    for ((i, f, e) in SOUHAITS_BASE) connus[i] = Souhait(i, f, e, "")
    for (c in CapacitesPoste.TOUS.values) if (c.poste != "BRICK2") for (f in c.fonctions) if (f.id !in connus) connus[f.id] = Souhait(f.id, f.fr, f.en, "")
    connus.values.toList()
}

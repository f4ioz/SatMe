/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.station

import fr.f4ioz.satcombo.station.Montage.Chaine
import fr.f4ioz.satcombo.station.Montage.Genre
import fr.f4ioz.satcombo.station.Montage.Signal
import fr.f4ioz.satcombo.station.VerificationMontage.Niveau
import fr.f4ioz.satcombo.station.VerificationMontage.Remarque
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * « Le chemin actif »: the way the signal really takes now, deduced from
 * how the station is used (the SDR receiver, the conversion lines, the rig's
 * CAT, the node's board…), then compared with the plan drawn.
 *
 *  - [deduit] (pure): from [Faits], the paths in use, each a list of
 *    [Maillon]s from the antenna to the computer ("parabole → LNB → Pluto →
 *    SatMe-Node → PC");
 *  - [analyse] / [ecarts] (pure): how a plan draws them, the pieces and
 *    cables that light, the differences told in clear ("le plan ne relie pas
 *    le LNB au Pluto"), each with a [Remarque.correctif];
 *  - [corrige] (pure): the chain with that one difference mended, when the
 *    owner clicks « Mettre le plan à jour ». Nothing is changed by itself.
 */
object CheminMontage {

    enum class Type { ANTENNE, LNB, CONVERTISSEUR, MATERIEL, NOEUD, POSTE, PC }

    /**
     * One piece of the path. [modele]: the catalogue model looked for (null: any
     * of its kind); [mhz]: the frequency expected at its input, when known; [ol]: its oscillator (Hz).
     */
    data class Maillon(val type: Type, val nom: String, val modele: String? = null, val mhz: Double? = null, val ol: Double? = null, val qo100: Boolean = false)

    /** A path in use: [fonction] what it is for, [texte] the sentence of the summary, [liaison] "noeud", "usb", "reseau" or "". */
    data class Chemin(val fonction: String, val maillons: List<Maillon>, val texte: String, val liaison: String = "", val noeud: Boolean = false) {
        fun json(): JSONObject = JSONObject().put("fonction", fonction).put("texte", texte).put("liaison", liaison)
            .put("maillons", JSONArray(maillons.map { JSONObject().put("type", it.type.name.lowercase()).put("nom", it.nom).put("modele", it.modele ?: JSONObject.NULL) }))
    }

    /** One line of the conversion table (`api/conversion`). [ol] in Hz. */
    data class Bande(val nom: String, val actif: Boolean, val sdr: Boolean, val catRx: Boolean, val catTx: Boolean, val ol: Double, val fiBasMhz: Double)

    /** What the deduction reads. */
    data class Faits(
        /** `api/sdr`: the receiver chosen ("noeud", "pluto", "rtl"…), whether it listens, its name, the board the node announces. */
        val recepteur: String = "", val sdrActif: Boolean = false, val sdrTuner: String = "", val noeudSdr: String = "",
        val datvActif: Boolean = false, val datvRecepteur: String = "", val datvNoeud: Boolean = false,
        /** The sky frequency received now (MHz), the station's oscillator for the SDR and for the rig (Hz). */
        val cielMhz: Double? = null, val olSdr: Double? = null, val olPoste: Double? = null,
        val bandes: List<Bande> = emptyList(),
        val catRx: Boolean = false, val catModele: String = "", val catReseau: Boolean = false,
        val surBalise: Boolean = false,
        val erreurs: Map<String, String> = emptyMap(),
    )

    private fun JSONObject?.b(k: String) = this?.optBoolean(k, false) == true
    private fun JSONObject?.s(k: String) = this?.optString(k, "").orEmpty()
    private fun JSONObject?.d(k: String) = this?.optDouble(k, Double.NaN) ?: Double.NaN

    /** The facts from SatMe's routes and the activity already read. */
    fun faits(l: ActiviteMontage.Lectures, a: ActiviteMontage.Activite): Faits {
        val s = l.sdr?.takeIf { !it.b("absent") }
        val d = l.datv?.takeIf { it.optBoolean("ok", true) }
        val nm = d?.optJSONObject("noeudMateriel")
        val q = l.qo100
        val conv = l.etat?.optJSONObject("convertisseurs")
        val cat = l.etat?.optJSONObject("cat")
        val bandes = l.conversion?.optJSONArray("bandes")?.let { t ->
            (0 until t.length()).mapNotNull { t.optJSONObject(it) }.map { o ->
                Bande(o.s("nom"), o.b("actif"), o.b("sdr"), o.b("catRx"), o.b("catTx"), o.d("ol").takeIf { !it.isNaN() } ?: 0.0, (o.d("fiBas") / 1e6).takeIf { !it.isNaN() } ?: 0.0)
            }
        }.orEmpty()
        return Faits(
            recepteur = s.s("recepteur").ifBlank { if (s != null) "rtl" else "" }, sdrActif = s.b("actif"), sdrTuner = s.s("tuner"),
            noeudSdr = nm.s("sdr"),
            datvActif = d.b("actif"), datvRecepteur = d.s("recepteur").ifBlank { "minitiouner" }, datvNoeud = d.s("noeud").isNotBlank(),
            cielMhz = a.mhz["ciel-rx"], olSdr = conv.d("rxOl").takeIf { !it.isNaN() && it > 1e8 },
            olPoste = q.d("olRx").takeIf { !it.isNaN() && it > 1e8 },
            bandes = bandes, catRx = "cat" in a.rx, catModele = cat.s("modele").ifBlank { l.etat?.optJSONObject("poste").s("modele") },
            catReseau = a.liaisons["cat"] == "reseau", surBalise = q.b("surBalise"), erreurs = a.erreurs,
        )
    }

    // ------------------------------------------------------------------ the deduction

    private const val LNB_OL = 9750e6
    private fun f3(m: Double) = String.format(Locale.FRANCE, "%.3f", m)
    private fun mhz(m: Double) = f3(m).trimEnd('0').trimEnd(',')

    /** The catalogue model of an SDR board by its key. */
    private fun modeleCarte(k: String) = when (k) { "pluto" -> "pluto"; "bladerf" -> "bladerf"; "hackrf" -> "hackrf"; "rtl" -> "rtl-sdr"; "minitiouner" -> "minitiouner"; else -> "sdr-recepteur" }
    private fun nomCarte(k: String) = when (k) { "pluto" -> "Pluto"; "bladerf" -> "bladeRF"; "hackrf" -> "HackRF"; "rtl" -> "clé RTL-SDR"; "minitiouner" -> "MiniTiouner"; else -> "récepteur SDR" }

    /**
     * The board that really receives: the chosen one, or, for a SatMe-Node's
     * SDR, the model the node announces (else guessed from the name it gives).
     * Null: no hardware (a file, the test generator).
     */
    fun carte(recepteur: String, tuner: String, noeudSdr: String): String? = when (recepteur) {
        "fichier", "generateur", "" -> null
        "noeud" -> noeudSdr.takeIf { it.isNotBlank() && it != "aucun" } ?: devine(tuner) ?: "autre"
        "pluto", "bladerf", "hackrf", "rtl" -> recepteur
        else -> devine(tuner) ?: "autre"
    }

    private fun devine(nom: String) = when {
        nom.contains("pluto", true) -> "pluto"; nom.contains("blade", true) -> "bladerf"; nom.contains("hackrf", true) -> "hackrf"
        nom.contains("rtl", true) -> "rtl"; else -> null
    }

    private fun poste(m: String): Pair<String?, String> = when (m) {
        "IC9700", "SIM" -> "ic9700" to "IC-9700"; "TS2000", "TS2000SIM" -> "ts2000" to "TS-2000"; "PAIRE" -> "ic705" to "IC-705"
        "" -> null to "poste"; else -> null to m
    }

    /** The front end between the dish (or the antenna) and the receiver, for a sky frequency and an oscillator. */
    private fun avant(cielMhz: Double?, ol: Double?, fiMhz: Double?): Triple<List<Maillon>, String, Boolean> {
        if (cielMhz != null && cielMhz in 10400.0..10600.0) {
            val parabole = Maillon(Type.ANTENNE, "parabole QO-100", "parabole-qo100", qo100 = true)
            val lnb = Maillon(Type.LNB, "LNB 9750", ol = LNB_OL, mhz = 739.0)
            return if (ol == null || kotlin.math.abs(ol - LNB_OL) < 50e6) Triple(listOf(parabole, lnb), "LNB 9750", true)
            else Triple(listOf(parabole, lnb, Maillon(Type.CONVERTISSEUR, "convertisseur", ol = ol, mhz = 739.0)),
                "LNB 9750 → convertisseur (OL " + f3(ol / 1e6) + ")", true)
        }
        if (cielMhz != null && cielMhz in 100.0..3000.0) {
            val nom = if (cielMhz < 300) "antenne 2 m" else if (cielMhz < 600) "antenne 70 cm" else "antenne " + Math.round(cielMhz) + " MHz"
            return Triple(listOf(Maillon(Type.ANTENNE, nom, mhz = cielMhz)), nom, false)
        }
        return Triple(emptyList(), "", false)
    }

    /** The paths in use now. Several can be at once (an SDR and a rig). */
    fun deduit(f: Faits): List<Chemin> {
        val r = ArrayList<Chemin>()
        // The SDR board, here or on a node.
        if (f.sdrActif) carte(f.recepteur, f.sdrTuner, f.noeudSdr)?.let { k ->
            val noeud = f.recepteur == "noeud"
            val ol = f.bandes.firstOrNull { it.actif && it.sdr && it.ol > 0 }?.ol ?: f.olSdr
            val (devant, texteAvant, qo) = avant(f.cielMhz, ol, null)
            val suite = listOf(Maillon(Type.MATERIEL, nomCarte(k), modeleCarte(k))) + (if (noeud) listOf(Maillon(Type.NOEUD, "SatMe-Node", "satme-node")) else emptyList()) + Maillon(Type.PC, "PC", "pc")
            val dit = listOfNotNull(texteAvant.takeIf { it.isNotBlank() }, nomCarte(k) + (if (noeud) " (SatMe-Node)" else ""), "PC").joinToString(" → ")
            r += Chemin("sdr", devant + suite, (if (qo) "QO-100 réception : " else "Réception SDR : ") + dit +
                (if (qo && f.surBalise) ", calé sur la balise" else "") + (f.cielMhz?.takeIf { !qo }?.let { ", " + f3(it) + " MHz" } ?: ""),
                if (noeud) "noeud" else "usb", noeud)
        }
        // The DATV receiver (MiniTiouner).
        if (f.datvActif && f.datvRecepteur == "minitiouner") {
            val (devant, texteAvant, _) = avant(f.cielMhz ?: 10491.5, f.olSdr?.takeIf { kotlin.math.abs(it - LNB_OL) < 50e6 } ?: LNB_OL, null)
            val suite = listOf(Maillon(Type.MATERIEL, "MiniTiouner", "minitiouner")) + (if (f.datvNoeud) listOf(Maillon(Type.NOEUD, "SatMe-Node", "satme-node")) else emptyList()) + Maillon(Type.PC, "PC", "pc")
            r += Chemin("datv", devant + suite, "QO-100 DATV : " + listOf(texteAvant, "MiniTiouner" + (if (f.datvNoeud) " (SatMe-Node)" else ""), "PC").filter { it.isNotBlank() }.joinToString(" → "),
                if (f.datvNoeud) "noeud" else "usb", f.datvNoeud)
        }
        // The rig, by its CAT or its sound.
        if (f.catRx) {
            val (m, nom) = poste(f.catModele)
            val qo = f.cielMhz != null && f.cielMhz in 10400.0..10600.0
            val ol = f.olPoste ?: f.bandes.firstOrNull { it.actif && it.catRx && it.ol > 0 }?.ol
            val (devant, texteAvant, _) = if (qo) avant(f.cielMhz, ol, null) else avant(f.cielMhz, null, null)
            val fi = if (qo && ol != null && kotlin.math.abs(ol - LNB_OL) >= 50e6) kotlin.math.abs(f.cielMhz!! - ol / 1e6) else null
            r += Chemin("poste", devant + listOf(Maillon(Type.POSTE, nom, m, mhz = fi), Maillon(Type.PC, "PC", "pc")),
                (if (qo) "QO-100 réception : " else "Poste : ") + listOf(texteAvant, nom + (if (f.catReseau) " (réseau)" else ""), "PC").filter { it.isNotBlank() }.joinToString(" → "),
                if (f.catReseau) "reseau" else "usb")
        }
        return r
    }

    // ------------------------------------------------------------------ the plan against the path

    /** How a plan draws one path: the pieces found for each [Maillon], and, between two, whether they are joined (the cables and pieces on the way). */
    data class Paire(val de: Int, val vers: Int, val relie: Boolean, val liens: List<String> = emptyList(), val elements: List<String> = emptyList())
    data class Analyse(val chemin: Chemin, val trouves: List<List<String>>, val paires: List<Paire>) {
        /** The pieces and cables the path really takes in the plan. */
        fun allumes(): Pair<Set<String>, Set<String>> {
            val e = LinkedHashSet<String>(); val l = LinkedHashSet<String>()
            trouves.forEach { e += it.take(1).takeIf { x -> x.isNotEmpty() } ?: emptyList() }
            paires.filter { it.relie }.forEach { e += it.elements; l += it.liens; e += trouves[it.de]; e += trouves[it.vers] }
            return e to l
        }
    }

    private fun candidats(c: Chaine, m: Maillon): List<String> = c.elements.filter { e ->
        val mod = Montage.modele(e) ?: return@filter false
        when (m.type) {
            Type.ANTENNE -> if (m.qo100) mod.id.startsWith("parabole") else mod.genre == Genre.ANTENNE && !mod.id.startsWith("parabole") &&
                (m.mhz == null || Montage.ports(e).any { p -> p.signal == Signal.RF && (p.mhz == null || kotlin.math.abs(p.mhz - m.mhz) / m.mhz < 0.5) })
            Type.LNB -> mod.genre == Genre.LNB
            Type.CONVERTISSEUR -> mod.genre == Genre.CONVERTISSEUR && (mod.id.startsWith("dxp-down") || mod.id.startsWith("dc-"))
            Type.MATERIEL -> mod.id == m.modele
            Type.NOEUD -> mod.genre == Genre.NOEUD
            Type.POSTE -> mod.genre == Genre.POSTE && (m.modele == null || mod.id == m.modele)
            Type.PC -> mod.genre == Genre.ORDINATEUR
        }
    }.map { it.id }

    private fun passeRf(g: Genre?) = g == Genre.COUPLEUR || g == Genre.ALIMENTATION || g == Genre.FILTRE || g == Genre.CHARGE
    private fun passeDonnees(g: Genre?) = g == Genre.NOEUD || g == Genre.INTERFACE || g == Genre.CARTE_SON

    /**
     * A route from one of [de] to one of [vers] along cables that carry [rf]
     * (radio) or data, through pieces [passe] lets through: the cables and the
     * pieces on the way, null when none.
     */
    private fun route(c: Chaine, de: List<String>, vers: Set<String>, rf: Boolean, liaison: String = ""): Pair<List<String>, List<String>>? {
        for (depart in de) {
            val parent = HashMap<String, Pair<String, String>>()   // element -> (previous element, cable)
            val file = ArrayDeque(listOf(depart)); val vus = hashSetOf(depart)
            while (file.isNotEmpty()) {
                val id = file.removeFirst()
                for (l in c.liens) {
                    val (ici, la) = when (id) { l.de.element -> l.de to l.vers; l.vers.element -> l.vers to l.de; else -> continue }
                    val p = Montage.port(c, ici) ?: continue
                    val ok = if (rf) p.signal == Signal.RF && l.cable.famille in setOf(Montage.Famille.COAX, Montage.Famille.DIRECT) else p.signal.versPc
                    if (!ok || la.element in vus) continue
                    // The way the first hop reaches the computer, when the station says it (the Icom by its LAN, not its USB).
                    if (id == depart && !rf) {
                        val reseau = p.connecteur == "RJ45" || p.connecteur == "Wi-Fi"
                        if ((liaison == "reseau" && !reseau) || (liaison == "usb" && reseau)) continue
                    }
                    parent[la.element] = id to l.id
                    if (la.element in vers) {
                        val liens = ArrayList<String>(); val els = ArrayList<String>(); var k = la.element
                        while (k != depart) { val (pre, cab) = parent[k]!!; liens += cab; if (pre != depart) els += pre; k = pre }
                        return liens.reversed() to els.reversed()
                    }
                    val g = c.element(la.element)?.let { Montage.modele(it) }?.genre
                    if (if (rf) passeRf(g) else passeDonnees(g)) { vus += la.element; file.add(la.element) }
                }
            }
        }
        return null
    }

    /** How [c] draws [ch]. */
    fun analyse(c: Chaine, ch: Chemin): Analyse {
        val chemin = ch
        val trouves = ch.maillons.map { candidats(c, it) }
        val paires = (0 until ch.maillons.size - 1).map { i ->
            val a = ch.maillons[i]; val b = ch.maillons[i + 1]
            val de = trouves[i]; val vers = trouves[i + 1]
            if (de.isEmpty() || vers.isEmpty()) Paire(i, i + 1, false)
            else {
                val rf = a.type in setOf(Type.ANTENNE, Type.LNB, Type.CONVERTISSEUR) && b.type != Type.PC && b.type != Type.NOEUD
                route(c, de, vers.toSet(), rf, if (a.type == Type.MATERIEL || a.type == Type.POSTE) chemin.liaison else "")?.let { (l, e) -> Paire(i, i + 1, true, l, e) } ?: Paire(i, i + 1, false)
            }
        }
        return Analyse(ch, trouves, paires)
    }

    private fun nom(c: Chaine, id: String) = c.element(id)?.let { Montage.nomCourt(it) } ?: id
    private fun liste(c: Chaine, ids: List<String>) = ids.firstOrNull()?.let { nom(c, it) } ?: ""

    /**
     * The differences between [c] and what really happens: an « attention »
     * each, the pieces and cables concerned, and the [Remarque.correctif]
     * that mends it when the plan can be mended. [a]: the activity (the
     * pieces in error, the conversion lines) read with the paths.
     */
    fun ecarts(c: Chaine, a: ActiviteMontage.Activite): List<Remarque> {
        val f = a.faits
        val r = ArrayList<Remarque>()
        val avecLnb = HashSet<String>()
        for (ch in a.chemins) {
            val an = analyse(c, ch)
            val m = ch.maillons
            for ((i, mi) in m.withIndex()) if (an.trouves[i].isEmpty()) {
                if (mi.type == Type.LNB) avecLnb += "lnb"
                val texte = when (mi.type) {
                    Type.LNB -> "La réception passe par un LNB (oscillateur 9750 MHz, ligne de conversion active), mais le plan n'en dessine aucun"
                    Type.CONVERTISSEUR -> "La réception passe par un convertisseur (oscillateur " + mhz((mi.ol ?: 0.0) / 1e6) + " MHz), mais le plan n'en dessine aucun"
                    Type.NOEUD -> "Le SatMe-Node est utilisé (" + m.filter { it.type == Type.MATERIEL }.joinToString { it.nom } + " branché dessus), mais le plan n'en dessine aucun"
                    Type.PC -> "Le plan ne dessine pas le PC"
                    Type.ANTENNE -> "La réception passe par " + (if (mi.qo100) "la parabole QO-100" else "une " + mi.nom) + ", mais le plan ne la dessine pas"
                    else -> "« " + mi.nom + " » est utilisé (" + ch.texte.substringBefore(" :").lowercase() + "), mais le plan ne le dessine pas"
                }
                r += Remarque(Niveau.ATTENTION, texte, an.trouves.flatten().distinct(), emptyList(), "a:${ch.fonction}:$i".takeIf { corrige(c, a, it) != null })
            }
            for (p in an.paires) {
                if (p.relie || an.trouves[p.de].isEmpty() || an.trouves[p.vers].isEmpty()) continue
                val x = m[p.de]; val y = m[p.vers]
                val els = an.trouves[p.de] + an.trouves[p.vers]
                val texte = when {
                    x.type == Type.MATERIEL && y.type == Type.NOEUD -> {
                        val direct = c.liens.any { l -> (l.de.element in an.trouves[p.de] && c.element(l.vers.element)?.let { Montage.modele(it)?.genre } == Genre.ORDINATEUR) ||
                            (l.vers.element in an.trouves[p.de] && c.element(l.de.element)?.let { Montage.modele(it)?.genre } == Genre.ORDINATEUR) }
                        "Le " + x.nom + " est utilisé par le SatMe-Node, mais le plan ne le relie pas au Node" + (if (direct) " (il le branche directement sur le PC)" else "")
                    }
                    (x.type == Type.LNB || x.type == Type.CONVERTISSEUR) && y.type == Type.MATERIEL ->
                        "La réception " + (if (m.any { it.qo100 }) "QO-100 " else "") + "passe par le SDR (" + (x.ol?.let { "OL " + mhz(it / 1e6) } ?: "FI") +
                            "), mais le plan ne relie pas le " + (if (x.type == Type.LNB) "LNB" else "convertisseur") + " au " + y.nom
                    x.type == Type.NOEUD && y.type == Type.PC -> "Le SatMe-Node est utilisé, mais le plan ne le relie pas au PC"
                    y.type == Type.PC -> "Le plan ne relie pas « " + x.nom + " » au PC"
                    else -> "Le plan ne relie pas « " + x.nom + " » à « " + y.nom + " »"
                }
                r += Remarque(Niveau.ATTENTION, texte, els.distinct(), emptyList(), "f:${ch.fonction}:${p.de}".takeIf { corrige(c, a, it) != null })
            }
        }
        // A piece in error.
        for ((role, texte) in a.erreurs) {
            val ids = c.elements.filter { e -> role in (Montage.modele(e)?.roles ?: emptySet()) }.map { it.id }
            val nomEl = ids.firstOrNull()?.let { nom(c, it) } ?: role.substringAfter(':')
            val court = texte.split(" · ").map { it.trim() }.filter { it.isNotBlank() }.distinct().take(3).joinToString(" · ").take(160)
            r += Remarque(Niveau.ATTENTION, "« $nomEl » en erreur : $court", ids)
        }
        // A conversion line on, with no piece for it in the plan.
        if (f != null) for (b in f.bandes) {
            if (!b.actif || b.ol <= 0) continue
            val lnb = kotlin.math.abs(b.ol - LNB_OL) < 50e6
            val ya = c.elements.any { e -> Montage.modele(e)?.genre == (if (lnb) Genre.LNB else Genre.CONVERTISSEUR) }
            if (ya || (lnb && "lnb" in avecLnb)) continue
            val tx = b.catTx && !b.catRx && !b.sdr
            r += Remarque(Niveau.ATTENTION, "La ligne de conversion « " + b.nom + " » est active (oscillateur " + mhz(b.ol / 1e6) + " MHz), mais le plan n'a " +
                (if (lnb) "aucun LNB" else if (tx) "aucun convertisseur montant" else "aucun convertisseur descendant") + " qui lui corresponde",
                emptyList(), emptyList(), (if (tx) null else "b:" + b.nom.take(40).filter { it.isLetterOrDigit() || it == ' ' }.replace(' ', '_'))?.takeIf { corrige(c, a, it) != null })
        }
        return r.distinctBy { it.texte }
    }

    // ------------------------------------------------------------------ mending the plan

    private fun libre(c: Chaine, e: String, p: Montage.Port) = p.multiple || c.liens.none { (it.de.element == e && it.de.port == p.id) || (it.vers.element == e && it.vers.port == p.id) }

    private fun lie(c: Chaine, a: String, pa: String, b: String, pb: String): Chaine? {
        val x = Montage.port(c, Montage.Bout(a, pa)) ?: return null
        val y = Montage.port(c, Montage.Bout(b, pb)) ?: return null
        val k = Montage.cableParDefaut(x, y) ?: return null
        val de = Montage.Bout(a, pa); val vers = Montage.Bout(b, pb)
        if (Montage.refus(c, de, vers, k) != null) return null
        return c.copy(liens = c.liens + Montage.Lien(Montage.nouvelId(c, "l"), de, vers, k))
    }

    /** The first pair of free ports of [a] and [b] [ok] accepts, linked. */
    private fun lieLibres(c: Chaine, a: String, b: String, ok: (Montage.Port, Montage.Port) -> Boolean): Chaine? {
        val ea = c.element(a) ?: return null; val eb = c.element(b) ?: return null
        for (p in Montage.ports(ea)) for (q in Montage.ports(eb)) {
            if (!ok(p, q) || !libre(c, a, p) || !libre(c, b, q)) continue
            lie(c, a, p.id, b, q.id)?.let { return it }
        }
        return null
    }

    private fun rfSortie(p: Montage.Port) = p.signal == Signal.RF && p.sens != Montage.Sens.ENTREE && p.voie.recoit
    private fun rfEntree(p: Montage.Port) = p.signal == Signal.RF && p.sens != Montage.Sens.SORTIE && p.voie.recoit
    private fun ajoute(c: Chaine, modele: String, options: Map<String, String> = emptyMap()): Pair<Chaine, String> {
        val id = Montage.nouvelId(c, "e")
        return c.copy(elements = c.elements + Montage.Element(id, modele, options = options)) to id
    }

    /** What feeds [recepteur]'s input from the LNB or converter [source]: a free output (through a bias-T when nothing powers the LNB), else a splitter on an output. */
    private fun alimente(c: Chaine, source: String, recepteur: String): Chaine? {
        val es = c.element(source) ?: return null
        val sorties = Montage.ports(es).filter { rfSortie(it) }
        val libres = sorties.filter { libre(c, source, it) }
        val dc = c.elements.filter { Montage.modele(it)?.let { m -> m.id == "minitiouner" || m.id == "bias-t" || m.id == "injecteur" } == true }.map { it.id }
        // A free output: direct when something already powers the LNB, else through a bias-T.
        if (libres.isNotEmpty()) {
            val alimente = dc.isNotEmpty() && route(c, listOf(source), dc.toSet(), true) != null
            if (alimente || Montage.modele(es)?.genre != Genre.LNB) return lieLibres(c, source, recepteur) { p, q -> rfSortie(p) && rfEntree(q) && p.id == libres.first().id }
            val (c1, t) = ajoute(c, "bias-t")
            val c2 = lie(c1, source, libres.first().id, t, "lnb") ?: return null
            return lie(c2, t, "rx", recepteur, Montage.ports(c.element(recepteur)!!).first { rfEntree(it) && libre(c2, recepteur, it) }.id)
        }
        // No free output: a splitter on the output that feeds a DC source (the MiniTiouner), else the first one.
        val lien = c.liens.firstOrNull { l -> sorties.any { (l.de.element == source && l.de.port == it.id) || (l.vers.element == source && l.vers.port == it.id) } &&
            c.element(if (l.de.element == source) l.vers.element else l.de.element)?.let { Montage.modele(it)?.genre } == Genre.RECEPTEUR_DATV }
            ?: c.liens.firstOrNull { l -> sorties.any { (l.de.element == source && l.de.port == it.id) || (l.vers.element == source && l.vers.port == it.id) } } ?: return null
        val versSource = if (lien.de.element == source) lien.de else lien.vers
        val autre = if (lien.de.element == source) lien.vers else lien.de
        val suit = c.element(autre.element)?.let { Montage.modele(it)?.genre } == Genre.RECEPTEUR_DATV
        var x = c.copy(liens = c.liens.filter { it.id != lien.id })
        val (x1, rep) = ajoute(x, "repartiteur"); x = x1
        x = lie(x, source, versSource.port, rep, "entree") ?: return null
        x = lie(x, rep, "sortie1", autre.element, autre.port) ?: return null
        var tete = rep to "sortie2"
        if (suit) {
            val (x2, k) = ajoute(x, "dc-block"); x = x2
            x = lie(x, rep, "sortie2", k, "entree") ?: return null
            tete = k to "sortie"
        }
        val entree = Montage.ports(x.element(recepteur) ?: return null).firstOrNull { rfEntree(it) && libre(x, recepteur, it) } ?: return null
        return lie(x, tete.first, tete.second, recepteur, entree.id)
    }

    /** The cable between the pieces [de] and [vers] of a path, mended; null when it cannot be done. */
    private fun relie(c: Chaine, ch: Chemin, an: Analyse, i: Int): Chaine? {
        val x = ch.maillons[i]; val y = ch.maillons[i + 1]
        val a = an.trouves[i].firstOrNull() ?: return null; val b = an.trouves[i + 1].firstOrNull() ?: return null
        return when {
            x.type == Type.ANTENNE && y.type == Type.LNB -> lieLibres(c, a, b) { p, q -> p.signal == Signal.RF && q.signal == Signal.RF && p.id == "lnb" }
            x.type == Type.ANTENNE -> lieLibres(c, a, b) { p, q -> p.signal == Signal.RF && q.signal == Signal.RF && q.voie.recoit }
            (x.type == Type.LNB || x.type == Type.CONVERTISSEUR) && y.type == Type.MATERIEL -> alimente(c, a, b)
            (x.type == Type.LNB || x.type == Type.CONVERTISSEUR) && y.type == Type.CONVERTISSEUR -> alimente(c, a, b)
            x.type == Type.CONVERTISSEUR && y.type == Type.POSTE -> {
                val fi = y.mhz
                lieLibres(c, a, b) { p, q -> rfSortie(p) && rfEntree(q) && (fi == null || q.mhz == null || kotlin.math.abs(q.mhz - fi) / fi < 0.15) }
                    ?: lieLibres(c, a, b) { p, q -> rfSortie(p) && rfEntree(q) }
            }
            y.type == Type.NOEUD -> {
                // The board is on the node, not on the PC: its cable to the PC goes, its cable to the node comes.
                val pc = c.elements.filter { Montage.modele(it)?.genre == Genre.ORDINATEUR }.map { it.id }.toSet()
                val sans = c.copy(liens = c.liens.filter { l -> !((l.de.element == a && l.vers.element in pc) || (l.vers.element == a && l.de.element in pc)) })
                lieLibres(sans, a, b) { p, q -> p.signal.versPc && q.signal.versPc && p.connecteur == q.connecteur }
                    ?: lieLibres(sans, a, b) { p, q -> p.signal.versPc && q.signal.versPc }
            }
            y.type == Type.PC -> lieLibres(c, a, b) { p, q -> p.signal.versPc && q.signal.versPc && p.connecteur == q.connecteur }
                ?: lieLibres(c, a, b) { p, q -> p.signal.versPc && q.signal.versPc }
            else -> null
        }
    }

    /** The model added for a missing piece of a path. */
    private fun modeleAjoute(m: Maillon): Pair<String, Map<String, String>>? = when (m.type) {
        Type.ANTENNE -> (if (m.qo100) "parabole-qo100" else if ((m.mhz ?: 0.0) < 300) "yagi-2m" else "yagi-70cm") to emptyMap()
        Type.LNB -> "lnb-pll" to emptyMap()
        Type.CONVERTISSEUR -> "dxp-down-mk4" to emptyMap()
        Type.MATERIEL -> m.modele?.let { it to emptyMap() }
        Type.NOEUD -> "satme-node" to emptyMap()
        Type.POSTE -> (m.modele ?: "poste") to emptyMap()
        Type.PC -> "pc" to emptyMap()
    }

    /**
     * The chain with the difference [cle] (an [Remarque.correctif] of [ecarts])
     * mended: the missing piece added and cabled to its neighbours, or the
     * missing cable drawn. Null when [cle] is no longer a difference or cannot
     * be mended. Nothing else is touched.
     */
    fun corrige(c: Chaine, a: ActiviteMontage.Activite, cle: String): Chaine? {
        val f = a.faits
        val (genre, rest) = cle.substringBefore(':') to cle.substringAfter(':')
        if (genre == "b") {
            val b = f?.bandes?.firstOrNull { it.actif && "b:" + it.nom.take(40).filter { ch -> ch.isLetterOrDigit() || ch == ' ' }.replace(' ', '_') == cle } ?: return null
            val lnb = kotlin.math.abs(b.ol - LNB_OL) < 50e6
            val (c1, id) = ajoute(c, if (lnb) "lnb-pll" else "dxp-down-mk4", if (lnb) emptyMap() else mapOf("sortie" to (if (b.fiBasMhz < 300) "144" else "432")))
            val parabole = c.elements.firstOrNull { Montage.modele(it)?.id?.startsWith("parabole") == true }
            return if (parabole != null) lieLibres(c1, parabole.id, id) { p, q -> p.signal == Signal.RF && q.signal == Signal.RF && p.id == "lnb" } ?: c1 else c1
        }
        val fonction = rest.substringBefore(':'); val i = rest.substringAfter(':').toIntOrNull() ?: return null
        val ch = a.chemins.firstOrNull { it.fonction == fonction } ?: return null
        if (i !in ch.maillons.indices) return null
        return when (genre) {
            "f" -> if (i + 1 in ch.maillons.indices) relie(c, ch, analyse(c, ch), i) else null
            "a" -> {
                val (modele, options) = modeleAjoute(ch.maillons[i]) ?: return null
                var (x, id) = ajoute(c, modele, options)
                // Then its cables to the pieces next to it the plan already has.
                for (voisin in listOf(i - 1, i)) {
                    if (voisin !in 0 until ch.maillons.size - 1) continue
                    val an = analyse(x, ch)
                    if (an.trouves[voisin].isEmpty() || an.trouves[voisin + 1].isEmpty() || an.paires[voisin].relie) continue
                    relie(x, ch, an, voisin)?.let { x = it }
                }
                x
            }
            else -> null
        }
    }

    // ------------------------------------------------------------------ the lit path and the page

    /** What the drawing lights for the paths in use: the pieces and the cables they really take in [c]. */
    fun allumes(c: Chaine, chemins: List<Chemin>): Pair<Set<String>, Set<String>> {
        val e = LinkedHashSet<String>(); val l = LinkedHashSet<String>()
        for (ch in chemins) analyse(c, ch).allumes().let { e += it.first; l += it.second }
        return e to l
    }

    fun json(chemins: List<Chemin>, c: Chaine): JSONArray = JSONArray(chemins.map { ch ->
        val an = analyse(c, ch)
        val (e, l) = an.allumes()
        ch.json().put("elements", JSONArray(e.toList())).put("liens", JSONArray(l.toList()))
            .put("complet", an.trouves.none { it.isEmpty() } && an.paires.all { it.relie })
    })
}

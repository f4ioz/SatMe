/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import org.json.JSONArray
import org.json.JSONObject

/** One step of a macro: an action of the closed list, then a wait. */
data class PasMacro(val action: String, val delaiMs: Int)

/** What a key or knob press does: an action of the closed list; for `macro`, its steps. */
data class ActBoitier(val id: String = "rien", val pas: List<PasMacro> = emptyList())

/** One key as programmed: its two actions, and how its screen looks. */
data class ToucheDef(
    val court: ActBoitier = ActBoitier(),
    val long: ActBoitier = ActBoitier(),
    /** Short text, with `{sat}`-like values of the day; empty: the action's own picture. */
    val libelle: String = "",
    /** `builtin:<name>` or `user:<12 hex>`; empty: none. */
    val icone: String = "",
    /** `#rrggbb`, or empty: the default. */
    val fond: String = "",
    val texte: String = "",
    /** Text size: `p`, `m`, `g`, or empty (medium). */
    val taille: String = "",
) {
    /** Does the screen differ from the action's own picture? */
    val personnalisee: Boolean get() = libelle.isNotEmpty() || icone.isNotEmpty() || fond.isNotEmpty() || texte.isNotEmpty() || taille.isNotEmpty()
}

data class PageDef(val nom: String, val touches: List<ToucheDef>)

/** A profile: pages of nine keys (six with a screen, three plain buttons) and the three knobs' presses. */
data class ProfilDef(val contexte: String, val nom: String, val pages: List<PageDef>, val molettes: List<ActBoitier>) {
    companion object {
        const val VERSION = 1
        const val TOUCHES = 9
        const val PAGES_MAX = 4
        const val PAS_MAX = 8
        const val DELAI_MAX_MS = 5000
        const val TOTAL_MAX_MS = 15_000
        const val LIBELLE_MAX = 24
        val CONTEXTES = listOf("satme", "satme-simple", "satme-facile", "tellus")
        /** The values of the day a label may hold. */
        val JETONS = listOf("sat", "compte", "elev", "freq", "bande", "mode", "indicatif", "pas")
        private val COULEUR = Regex("^#[0-9a-fA-F]{6}$")
        private val ICONE = Regex("^(builtin:[a-z0-9_]{1,24}|user:[0-9a-f]{12})$")

        /** The profile as shipped: one page, the actions the box had before it was programmable. */
        fun defaut(contexte: String): ProfilDef {
            val tellus = contexte == "tellus"
            val l = if (tellus) ActionBoitier.DEFAUT_TELLUS else ActionBoitier.DEFAUT
            val m = if (tellus) listOf(ActionBoitier.RIEN, ActionBoitier.T_PAS, ActionBoitier.RIEN)
                else listOf(ActionBoitier.SUIVRE_ARRETER, ActionBoitier.PAS_RX, ActionBoitier.VALIDER)
            return ProfilDef(contexte, "", listOf(PageDef("", l.map { ToucheDef(court = ActBoitier(it.id)) })), m.map { ActBoitier(it.id) })
        }

        class Refus(message: String) : Exception(message)

        private fun refuse(m: String): Nothing = throw Refus(m)

        private fun cles(o: JSONObject, permis: Set<String>, ou: String) {
            for (k in o.keys()) if (k !in permis) refuse("champ inconnu : $ou.$k")
        }
        private fun chaine(o: JSONObject, k: String, max: Int, ou: String): String {
            if (!o.has(k)) return ""
            val v = o.get(k)
            if (v !is String) refuse("$ou.$k : du texte attendu")
            if (v.length > max) refuse("$ou.$k : trop long")
            if (v.any { it.code < 32 || it.code == 127 }) refuse("$ou.$k : caractère interdit")
            return v
        }
        private fun entier(o: JSONObject, k: String, ou: String): Int {
            val v = o.opt(k)
            if (v !is Int) refuse("$ou.$k : un entier attendu")
            return v
        }

        private fun act(v: Any?, contexte: String, ou: String, macroOk: Boolean = true): ActBoitier {
            if (v == null) return ActBoitier()
            if (v !is JSONObject) refuse("$ou : un objet attendu")
            cles(v, setOf("id", "pas"), ou)
            val id = chaine(v, "id", 16, ou)
            val a = ActionBoitier.parId(id) ?: refuse("$ou.id : action inconnue « $id »")
            if (!a.autorise(contexte)) refuse("$ou.id : « $id » n'existe pas dans ce profil")
            if (a == ActionBoitier.MACRO && !macroOk) refuse("$ou.id : pas de macro ici")
            if (a != ActionBoitier.MACRO) { if (v.has("pas")) refuse("$ou.pas : seulement pour une macro"); return ActBoitier(id) }
            val p = v.opt("pas")
            if (p !is JSONArray || p.length() == 0 || p.length() > PAS_MAX) refuse("$ou.pas : 1 à $PAS_MAX pas")
            var total = 0
            val pas = (0 until p.length()).map { i ->
                val o = p.get(i) as? JSONObject ?: refuse("$ou.pas[$i] : un objet attendu")
                cles(o, setOf("action", "delai"), "$ou.pas[$i]")
                val ida = chaine(o, "action", 16, "$ou.pas[$i]")
                val aa = ActionBoitier.parId(ida) ?: refuse("$ou.pas[$i].action : action inconnue « $ida »")
                if (!aa.dansMacro) refuse("$ou.pas[$i].action : « $ida » ne peut pas être dans une macro")
                if (!aa.autorise(contexte)) refuse("$ou.pas[$i].action : « $ida » n'existe pas dans ce profil")
                val d = entier(o, "delai", "$ou.pas[$i]")
                if (d < 0 || d > DELAI_MAX_MS) refuse("$ou.pas[$i].delai : 0 à $DELAI_MAX_MS ms")
                total += d
                PasMacro(ida, d)
            }
            if (total > TOTAL_MAX_MS) refuse("$ou : macro trop longue (plus de ${TOTAL_MAX_MS / 1000} s)")
            return ActBoitier(id, pas)
        }

        /** One key from JSON (the editor's preview and test send one alone). */
        fun toucheDe(o: JSONObject, contexte: String, ou: String = "touche"): ToucheDef {
            cles(o, setOf("court", "long", "libelle", "icone", "fond", "texte", "taille"), ou)
            val libelle = chaine(o, "libelle", LIBELLE_MAX, ou)
            val icone = chaine(o, "icone", 32, ou)
            if (icone.isNotEmpty() && (!ICONE.matches(icone) || (icone.startsWith("builtin:") && icone.removePrefix("builtin:") !in IconesBoitier.NOMS))) refuse("$ou.icone : icône inconnue")
            val fond = chaine(o, "fond", 7, ou); val texte = chaine(o, "texte", 7, ou)
            if (fond.isNotEmpty() && !COULEUR.matches(fond)) refuse("$ou.fond : couleur #rrggbb attendue")
            if (texte.isNotEmpty() && !COULEUR.matches(texte)) refuse("$ou.texte : couleur #rrggbb attendue")
            val taille = chaine(o, "taille", 1, ou)
            if (taille !in setOf("", "p", "m", "g")) refuse("$ou.taille : p, m ou g")
            return ToucheDef(act(o.opt("court"), contexte, "$ou.court"), act(o.opt("long"), contexte, "$ou.long"), libelle, icone, fond, texte, taille)
        }

        /** A profile from JSON, strictly: version, known fields only, actions of the closed list, limits. Throws [Refus] with the reason. */
        fun de(o: JSONObject, contexte: String): ProfilDef {
            cles(o, setOf("version", "contexte", "nom", "pages", "molettes"), "profil")
            if (o.opt("version") != VERSION) refuse("profil.version : $VERSION attendu")
            val c = chaine(o, "contexte", 16, "profil")
            if (c != contexte) refuse("profil.contexte : « $c » au lieu de « $contexte » (un profil ne se prête pas d'un contexte à l'autre)")
            val nom = chaine(o, "nom", 32, "profil")
            val p = o.opt("pages")
            if (p !is JSONArray || p.length() !in 1..PAGES_MAX) refuse("profil.pages : 1 à $PAGES_MAX pages")
            val pages = (0 until p.length()).map { i ->
                val po = p.get(i) as? JSONObject ?: refuse("pages[$i] : un objet attendu")
                cles(po, setOf("nom", "touches"), "pages[$i]")
                val t = po.opt("touches")
                if (t !is JSONArray || t.length() != TOUCHES) refuse("pages[$i].touches : $TOUCHES touches")
                PageDef(chaine(po, "nom", 16, "pages[$i]"), (0 until TOUCHES).map { j -> toucheDe(t.get(j) as? JSONObject ?: refuse("pages[$i].touches[$j] : un objet attendu"), contexte, "pages[$i].touches[$j]") })
            }
            val m = o.opt("molettes")
            if (m !is JSONArray || m.length() != 3) refuse("profil.molettes : 3 molettes")
            val molettes = (0 until 3).map { act(m.get(it), contexte, "molettes[$it]", macroOk = false) }
            return ProfilDef(contexte, nom, pages, molettes)
        }

        fun de(texte: String, contexte: String): ProfilDef {
            if (texte.length > 64 * 1024) refuse("fichier trop gros")
            val o = try { JSONObject(texte) } catch (e: Exception) { refuse("JSON illisible") }
            return de(o, contexte)
        }
    }

    fun json(): JSONObject = JSONObject().put("version", VERSION).put("contexte", contexte).put("nom", nom)
        .put("pages", JSONArray(pages.map { p -> JSONObject().put("nom", p.nom).put("touches", JSONArray(p.touches.map { toucheJson(it) })) }))
        .put("molettes", JSONArray(molettes.map { actJson(it) }))
}

fun actJson(a: ActBoitier): JSONObject = JSONObject().put("id", a.id).also { o ->
    if (a.id == "macro") o.put("pas", JSONArray(a.pas.map { JSONObject().put("action", it.action).put("delai", it.delaiMs) }))
}

fun toucheJson(t: ToucheDef): JSONObject = JSONObject().put("court", actJson(t.court)).put("long", actJson(t.long))
    .put("libelle", t.libelle).put("icone", t.icone).put("fond", t.fond).put("texte", t.texte).put("taille", t.taille)

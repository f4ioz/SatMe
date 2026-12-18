/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.cat.fonctions

import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.locks.ReentrantLock

/** What the service needs of a rig that has a line: how to speak to it, whether it answers, the frequency it transmits on (for the power ceiling). */
interface CiblePoste {
    val pilotage: PilotageCat?
    val connecte: Boolean
    val frequence: Long?
    /**
     * Runs [bloc] (a batch of reads, or a write and its read-back) as one turn on the rig's line. A program whose loop owns the line (SatMe-PC's
     * CAT loop) runs it between two of its own turns; the default runs it at once (TellusMe: the line's lock is the pilot's own).
     */
    fun <T> tour(bloc: () -> T): T = bloc()
}

/**
 * **The state of the rig's functions, and their writing** (`GET /api/poste/fonctions`, `POST /api/poste/fonction`, `POST /api/poste/fonction/emission`).
 *
 * - **Economical reading.** Nothing is polled on a timer: a function is read when a page asks for its group and its last reading is older than
 *   its time-to-live ([ttlMs]); at most [budget] reads per request, one conversation at a time on the rig's line (a second request meanwhile
 *   only gets the last values), and a function that stayed silent twice is asked again only every [REESSAI_MUET_MS]. Many pages, local and
 *   remote, share the one cache: ten viewers cost the line what one does.
 * - **Writing.** A value is checked against the table (type, range, choices), written through the rig's guarded line, **read back**, and
 *   compared. A function the rig refused, or that stays mute, is *marked* — never forced, never retried behind the operator's back.
 *   Those that act on the transmit side ([Fonction.emission]) have their own route, are written down in the transmit journal, and a remote
 *   operator's writes are put back when the TX token ends ([restaure]); the output power never goes above what the transmit guard allows on the band
 *   ([plafond]).
 * - **No keying, ever.** The table holds no PTT, no CW message, no tuner start; the line guards check it again (FonctionsPosteTest).
 */
class ServiceFonctions(
    private val poste: () -> CiblePoste?,
    private val posteId: () -> String,
    /** The highest value the transmit guard lets the `puissance` function take on this band (null: none known). */
    private val plafond: (posteId: String, hz: Long?) -> Int? = { _, _ -> null },
    /** The transmit journal. */
    private val journal: (JSONObject) -> Unit = {},
    private val horloge: () -> Long = System::currentTimeMillis,
    private val budget: Int = 10,
    /** A rig with no line (the Brick2: a software receiver, its settings are TellusMe's own): its pilot, null when it is not the rig in use. */
    private val logiciel: () -> PilotageCat? = { null },
    /** The table of a rig id; a program with rigs this one does not know (SatMe-PC's IC-705…) says why in a [Capacites.raison]. */
    private val capacitesDe: (String) -> Capacites = CapacitesPoste::de,
    /** What to say when the rig in use has no line this program holds. */
    private val sansLigne: String = "ce poste n'est pas relié par une ligne que ce programme tient",
) {
    private class Entree(@Volatile var v: Int? = null, @Volatile var etat: String = "attente", @Volatile var ms: Long = 0L, @Volatile var echecs: Int = 0)
    private val cache = ConcurrentHashMap<String, Entree>()
    private val ligne = ReentrantLock()
    /** What a remote holder changed: the value before and the value put, to put back when the token ends. */
    private class Avant(val avant: Int, var mis: Int)
    private val avantDistant = ConcurrentHashMap<String, Avant>()
    @Volatile var lectures = 0; private set

    private fun cle(c: Capacites, f: Fonction) = "${c.poste}/${f.id}"
    /** A software receiver's own settings cost no line: read every time asked (a change made in the receiver tile shows at once). */
    private fun ttlMs(f: Fonction) = if (f.groupe == Groupe.MESURES) 1_500L else 4_000L

    /** What a function is read and written on: a rig's line, or the software receiver's own engine. */
    private class Cible(val pilotage: PilotageCat?, val connecte: Boolean, val frequence: Long?, val logiciel: Boolean = false, val src: CiblePoste? = null) {
        fun <T> tour(bloc: () -> T): T = src?.tour(bloc) ?: bloc()
    }
    private fun cible(): Cible? = poste()?.let { Cible(it.pilotage, it.connecte, it.frequence, false, it) }
        ?: if (posteId() == "BRICK2") logiciel()?.let { Cible(it, true, null, true) } else null

    fun capacites(): Capacites = capacitesDe(posteId())

    /** Why the rig's functions are not reachable now, null when they are. */
    fun indisponible(): String? {
        val c = capacites()
        c.raison?.let { return it }
        val p = cible() ?: return sansLigne
        if (p.pilotage == null) return "ce poste n'est pas piloté par cette liaison"
        if (!p.connecte) return "le poste ne répond pas"
        return null
    }

    private fun lis(c: Capacites, f: Fonction, p: Cible) {
        val e = cache.getOrPut(cle(c, f)) { Entree() }
        val v = runCatching { p.pilotage?.lis(f) }.getOrNull()
        lectures++
        e.ms = horloge()
        if (v != null) { e.v = v; e.etat = "ok"; e.echecs = 0 } else { e.echecs++; e.etat = if (e.echecs >= 2) "muet" else "attente" }
    }

    /** Reads, for the functions of [groupes] (null: all), those whose reading is old enough — at most [budget], and only if no one else is on the line. */
    fun rafraichis(groupes: Set<Groupe>?, frais: Boolean = false) {
        if (indisponible() != null) return
        val c = capacites(); val p = cible() ?: return
        val t = horloge()
        val dues = c.fonctions.filter { f -> f.lecture && (groupes == null || f.groupe in groupes) }.filter { f ->
            val e = cache[cle(c, f)]
            e == null || (if (e.echecs >= 2) t - e.ms >= REESSAI_MUET_MS else p.logiciel || (frais && t - e.ms >= 300L) || t - e.ms >= ttlMs(f))
        }.sortedBy { cache[cle(c, it)]?.ms ?: 0L }.take(if (p.logiciel) Int.MAX_VALUE else budget)
        if (dues.isEmpty() || !ligne.tryLock()) return
        try { runCatching { p.tour { for (f in dues) lis(c, f, p) } } } finally { ligne.unlock() }
    }

    private fun jsonFonction(c: Capacites, f: Fonction, compact: Boolean): JSONObject {
        val e = cache[cle(c, f)]
        val o = if (compact) JSONObject().put("id", f.id) else f.json()
        val etat = when { e == null -> if (f.lecture) "attente" else "sans-lecture"; e.etat == "ecrit" && !f.lecture -> "ecrit-sans-lecture"; else -> e.etat }
        return o.put("valeur", e?.v ?: JSONObject.NULL).put("etat", etat).put("ageMs", if (e == null || e.ms == 0L) JSONObject.NULL else horloge() - e.ms)
    }

    /**
     * The state: [groupes] (null: every group) refreshed economically, then described. [compact]: only each function's id, value and state (the poll
     * after the first full answer).
     */
    fun json(groupes: Set<Groupe>?, compact: Boolean = false, frais: Boolean = false): JSONObject {
        val c = capacites()
        rafraichis(groupes, frais)
        val p = cible()
        val lesGroupes = Groupe.entries.filter { g -> c.fonctions.any { it.groupe == g } }
        val fs = c.fonctions.filter { groupes == null || it.groupe in groupes }
        return JSONObject().put("ok", true).put("poste", c.poste).put("libelle", c.libelle).put("connecte", p?.connecte == true)
            .put("indisponible", indisponible() ?: JSONObject.NULL)
            .put("groupes", JSONArray(lesGroupes.map { JSONObject().put("id", it.id).put("fr", it.fr).put("en", it.en) }))
            .put("fonctions", JSONArray(fs.map { jsonFonction(c, it, compact) }))
            // A rig with no CAT at all says why once (« indisponible »), not once per function.
            .put("nonPilotes", if (compact || c.raison != null) JSONArray() else JSONArray(c.nonPilotes().map { JSONObject().put("id", it.id).put("fr", it.fr).put("en", it.en).put("raison", it.raison) }))
    }

    private fun non(msg: String, f: Fonction? = null) = JSONObject().put("ok", false).put("erreur", msg).also { o -> f?.let { o.put("id", it.id) } }

    /**
     * Writes [f]'s [valeur]. [emission]: the route asked is the transmit one (a function that acts on the transmit side goes by it, and only it).
     * [local]: the operator on this PC (a remote operator's session otherwise, [qui] says who). [surPlacePermis]: the functions
     * kept for the operator on site allowed too (this PC, or a remote one given the full control). Answers the value read back.
     */
    fun ecris(id: String?, valeur: String?, emission: Boolean, local: Boolean, qui: String, surPlacePermis: Boolean = local): JSONObject {
        val c = capacites()
        val f = c.parId[id ?: ""] ?: return non("ce poste n'a pas cette fonction par CAT (non piloté pour ce poste)")
        if (!f.ecriture) return non("fonction en lecture seule", f)
        if (f.emission != emission) return non(if (f.emission) "cette fonction touche l'émission : elle passe par sa route à part (jeton TX à distance)" else "cette fonction ne touche pas l'émission : route ordinaire", f)
        if (!surPlacePermis && f.surPlace) return non("réglage du matériel qui peut faire émettre seul : sur place seulement", f)
        val v = valeur?.trim()?.toIntOrNull() ?: return non("valeur illisible", f)
        if (!f.accepte(v)) return non("valeur hors de la plage permise par le poste", f)
        indisponible()?.let { return non(it, f) }
        val p = cible() ?: return non("poste absent", f)
        val pil = p.pilotage ?: return non("poste non piloté", f)
        if (f.id == "puissance") {
            val max = plafond(c.poste, p.frequence)
            if (max != null && v > max) return non("au-dessus de ce que la garde d'émission permet sur cette bande (plafond : $max)", f)
        }
        val e = cache.getOrPut(cle(c, f)) { Entree() }
        ligne.lock()
        try {
            // The reads and the write as one turn on the line (a program whose loop owns the line runs it between two of its rounds).
            val (avant, ack, relu) = runCatching { p.tour {
                val a = if (!local && f.emission && f.lecture) runCatching { pil.lis(f) }.getOrNull() else null
                val k = runCatching { pil.ecris(f, v) }.getOrDefault(false)
                var r: Int? = null
                if (f.lecture) { r = runCatching { pil.lis(f) }.getOrNull(); if (r == null || r != v) { Thread.sleep(80); r = runCatching { pil.lis(f) }.getOrNull() } }
                Triple(a, k, r)
            } }.getOrNull() ?: return non("le poste n'a pas pris la demande à temps : rien n'est changé", f)
            lectures++
            e.ms = horloge()
            val ok: Boolean; val etat: String; var erreur = ""
            if (f.lecture) {
                ok = relu != null && (relu == v || (f.type == TypeFonction.CURSEUR && Math.abs(relu - v) < f.pas.coerceAtLeast(1)))
                if (relu != null) { e.v = relu; e.etat = "ok"; e.echecs = 0 } else { e.echecs++; e.etat = "muet" }
                etat = e.etat
                if (!ok) erreur = if (relu == null) (if (ack) "le poste ne répond pas à la relecture : réglage non confirmé" else "le poste n'a pas pris le réglage") else "le poste a gardé ${relu} au lieu de $v"
            } else {
                ok = ack; if (ack) { e.v = v; e.etat = "ecrit" } else e.etat = "refuse"
                etat = if (ack) "ecrit-sans-lecture" else "refuse"
                if (!ack) erreur = "le poste n'a pas pris le réglage"
            }
            if (ok && !local && f.emission) avantDistant.compute(cle(c, f)) { _, a -> a?.also { it.mis = v } ?: avant?.let { b -> Avant(b, v) } }
            if (f.emission) journal(JSONObject().put("ms", horloge()).put("evenement", "fonction du poste touchant l'émission")
                .put("poste", c.poste).put("fonction", f.id).put("valeur", v).put("relu", relu ?: JSONObject.NULL).put("ok", ok).put("par", qui).put("local", local))
            return JSONObject().put("ok", ok).put("id", f.id).put("valeur", e.v ?: JSONObject.NULL).put("etat", etat).also { if (erreur.isNotEmpty()) it.put("erreur", erreur) }
        } finally { ligne.unlock() }
    }

    /**
     * The TX token ended: what the remote holder changed of the transmit side is put back — only where the rig still says what the holder had put
     * (the operator on this PC keeps what he set himself since). Returns what was put back (for the journal and the tests). It keys nothing.
     */
    fun restaure(): JSONObject {
        val o = JSONObject()
        val c = capacites(); val p = cible(); val pil = p?.pilotage
        val liste = avantDistant.entries.toList(); avantDistant.clear()
        if (pil == null || p == null || !p.connecte) return o
        ligne.lock()
        try {
            runCatching { p.tour {
                for ((k, a) in liste) {
                    val f = c.parId[k.substringAfter('/')] ?: continue
                    if (k.substringBefore('/') != c.poste) continue
                    val actuel = runCatching { pil.lis(f) }.getOrNull()
                    if (actuel == a.mis && runCatching { pil.ecris(f, a.avant) }.getOrDefault(false)) {
                        o.put(f.id, a.avant)
                        cache[k]?.let { it.v = a.avant; it.ms = horloge() }
                    }
                }
            } }
        } finally { ligne.unlock() }
        if (o.length() > 0) journal(JSONObject().put("ms", horloge()).put("evenement", "fin du jeton TX : réglages du poste d'avant remis").put("remis", o))
        return o
    }

    companion object { const val REESSAI_MUET_MS = 30_000L }
}

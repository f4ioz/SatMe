/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.sstv

import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * A gallery sorted ([ClassementSstv]) and kept so: each picture measured
 * once (by name and date), in the background — a week of ISS passes is
 * a hundred pictures, a few seconds on a phone — the groups worked out
 * again when the gallery or what the hand set changes. The phone and
 * SatMe-PC each give [charge] (their own way of reading a PNG).
 */
class ClassementGalerie(private val charge: (File) -> Pixels?) {

    /** The numbers learnt on this station ([Appris]); null: none. */
    @Volatile var appris: Appris? = null
    /** The local AI readings ([LectureIaFile]); null: none. */
    @Volatile var ia: LectureIaFile? = null
    /** The footer styles known (tests give their own). */
    @Volatile var styles: List<LectureDiapo.Style> = LectureDiapo.STYLES
    /** The styles found by the station for series it did not know ([StyleGenerique]); null: none. */
    @Volatile var registre: StyleGenerique.Registre? = null

    /** The clock; the AI reads by itself only the pictures of the last [FENETRE_IA_MS] that [iaDans] accepts (the active series). */
    @Volatile var horloge: () -> Long = System::currentTimeMillis
    @Volatile var iaDans: (SstvMeta.SstvShot) -> Boolean = { true }

    /** The zones framed by the owner (troubleshooting, optional); null: none. */
    @Volatile var zones: ZonesSstv? = null

    private fun tous(): List<LectureDiapo.Style> = styles + registre?.styles().orEmpty()



    class Pixels(val px: IntArray, val w: Int, val h: Int)

    /** Where the sorting stands: the groups, the measures, how many pictures are still to measure. */
    class Etat(val groupes: List<ClassementSstv.Groupe>, val analyses: Map<String, ClassementSstv.Analyse>, val restent: Int)

    private val cache = ConcurrentHashMap<String, ClassementSstv.Analyse>()
    /** The last sortings (the gallery's, an event's pictures…), the newest last; emptied when something changed by hand. */
    private val derniers = object : LinkedHashMap<String, Etat>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Etat>?) = size > 6
    }
    private fun oublieTris() = synchronized(derniers) { derniers.clear() }
    /** One sorting at a time: those who ask for the same one meanwhile wait for it instead of working it out too. */
    private val tri = Any()
    private val accords = ClassementSstv.Accords()
    /** The pictures (their thumbnails' numbers) some sorting already compared. */
    private val tries = ConcurrentHashMap.newKeySet<Int>()
    @Volatile private var triEnFond: Thread? = null
    @Volatile private var travail: Thread? = null

    private fun cle(f: File) = f.name + "@" + f.lastModified() + "@" + f.length()

    /** The number the framed zone of [s]'s series reads in [g], null when none is framed or nothing is clear. */
    private fun lireZone(s: SstvMeta.SstvShot, serie: Int, g: IntArray): Int? {
        val ap = appris ?: return null
        val (k, z) = zones?.pour(s.satName, serie) ?: return null
        return ap.lit(g, ZonesSstv.style(k), z.x + z.w, z.y, z.h, z.w)
    }

    /**
     * « Relire l'historique »: on the owner's request only, every picture of [shots] the patterns could not
     * read is put in the AI's queue (it reads them when nothing is on air). How many were queued.
     */
    fun lireHistorique(dossier: File, shots: List<SstvMeta.SstvShot>): Int {
        val f = ia ?: return 0
        var n = 0
        for (s in shots) {
            val file = File(dossier, s.fileName)
            val a = cache[cle(file)] ?: continue
            if (a.lu == 0 && s.diapo == 0 && f.lue(s.fileName) == null) { if (f.demande(file)) n++ }
        }
        return n
    }

    /** One picture measured (and its footer read), kept; null when it cannot be read. */
    fun analyse(f: File, s: SstvMeta.SstvShot): ClassementSstv.Analyse? {
        val k = cle(f)
        cache[k]?.let { return it }
        val p = runCatching { charge(f) }.getOrNull() ?: return null
        val a = runCatching {
            val hm = SstvMode.byName(s.mode)?.height ?: 0
            var l = LectureDiapo.litTout(p.px, p.w, p.h, appris, tous())
            // Nothing read: the zone the owner framed for this series, with the numbers learnt on it.
            if (l.diapo == 0) lireZone(s, l.serie, LectureDiapo.gris(p.px, p.w, p.h))?.let { l = l.copy(diapo = it, source = 1) }
            ClassementSstv.avecLu(ClassementSstv.analyse(p.px, p.w, p.h, hm, s.complete, s.trous), l)
        }.getOrNull() ?: return null
        // Not read by the patterns: the AI is asked later, in the background (this runs apart from any decoding).
        if (a.lu == 0 && s.diapo == 0 && s.timeMs >= horloge() - FENETRE_IA_MS && iaDans(s)) ia?.let { if (it.actif()) it.demande(f) }
        if (cache.size > 5000) cache.clear()
        cache[k] = a
        return a
    }

    /**
     * The gallery [shots] of [dossier] as sorted now. Pictures not measured
     * yet are measured in the background ([Etat.restent] says how many;
     * ask again) — or here when [attendre].
     */
    fun etat(dossier: File, shots: List<SstvMeta.SstvShot>, attendre: Boolean = false): Etat {
        val fichiers = shots.map { File(dossier, it.fileName) to it }
        val cles = fichiers.map { (f, _) -> cle(f) }
        val manquent = fichiers.filterIndexed { i, (f, _) -> cache[cles[i]] == null && f.isFile }
        if (manquent.isNotEmpty()) {
            if (attendre) manquent.forEach { (f, s) -> analyse(f, s) }
            else lance(manquent)
        }
        val analyses = HashMap<String, ClassementSstv.Analyse>()
        fichiers.forEachIndexed { i, (_, s) -> cache[cles[i]]?.let { analyses[s.fileName] = it } }
        totauxLus(shots, analyses, ia?.toutes().orEmpty())
        val nbIa = avecIa(shots, analyses)
        val restent = fichiers.count { (f, s) -> analyses[s.fileName] == null && f.isFile }
        val signature = shots.joinToString("|") { it.fileName + ":" + it.groupe + ":" + it.diapo + ":" + it.diapos + ":" + it.satName + ":" + it.complete } + "#" + analyses.size + "#" + nbIa + "#" + (ia?.toutes()?.size ?: 0) + "#" + (appris?.resume()?.toString() ?: "") + "#" + (registre?.styles()?.size ?: 0)
        synchronized(derniers) { derniers[signature] }?.let { return it }
        fun trie() = synchronized(tri) {
            synchronized(derniers) { derniers[signature] }
                ?: Etat(ClassementSstv.groupe(shots, analyses, accords), analyses, restent).also {
                    synchronized(derniers) { derniers[signature] = it }
                    for (a in analyses.values) tries.add(a.no)
                }
        }
        // A large gallery never compared yet (after a start): minutes of work. Not while a page waits — each picture
        // alone for now, « ask again » said by [Etat.restent], the sorting made in the background.
        val neuves = analyses.values.count { it.no !in tries }
        if (attendre || neuves <= NEUVES_MAX) return trie()
        if (restent <= maxOf(NEUVES_MAX, shots.size / 10)) synchronized(derniers) {
            if (triEnFond?.isAlive != true)
                triEnFond = Thread({ runCatching { trie() } }, "tri-sstv").apply { isDaemon = true; priority = Thread.MIN_PRIORITY; start() }
        }
        return Etat(ClassementSstv.groupe(shots, emptyMap()), analyses, maxOf(restent, 1))
    }

    /**
     * What a number was read « of »: the patterns and the learnt reading find the digits, not the « /24 ». The AI's
     * total when it read the same number; else a number above 12 cannot be « /12 » (the second series has 24 slides).
     * [analyses] is the copy the groups are made from.
     */
    internal fun totauxLus(shots: List<SstvMeta.SstvShot>, analyses: MutableMap<String, ClassementSstv.Analyse>, lues: Map<String, LectureIaFile.Lue>) {
        for (s in shots) {
            val a = analyses[s.fileName] ?: continue
            if (a.lu <= 0) continue
            val sur = a.lecture?.sur ?: 12
            val ia = lues[s.fileName]?.takeIf { it.diapo == a.lu && it.sur >= a.lu }?.sur
            val bon = ia ?: if (a.lu > sur) (if (a.lu <= 24) 24 else 36) else sur
            if (bon != sur) analyses[s.fileName] = ClassementSstv.avecLu(a, a.lu, a.serie, (a.lecture ?: LectureDiapo.Lecture(a.lu)).copy(sur = bon))
        }
    }

    /**
     * The AI readings that may be believed ([LectureIa.Validation]) put in
     * [analyses] where the patterns read nothing (a copy: the cache keeps
     * what the patterns said). How many were taken.
     */
    private fun avecIa(shots: List<SstvMeta.SstvShot>, analyses: MutableMap<String, ClassementSstv.Analyse>): Int {
        val f = ia ?: return 0
        val lues = f.toutes()
        if (lues.isEmpty()) return 0
        fun lu(s: SstvMeta.SstvShot, a: ClassementSstv.Analyse, n: Int, sur: Int, serie: Int, src: Int) =
            LectureIa.Validation.Lu(s.fileName, ClassementSstv.debut(s, a), n, sur, serie, src)
        val sures = shots.mapNotNull { s -> analyses[s.fileName]?.takeIf { it.lu > 0 && s.complete && it.manque < 0.02f }?.let { lu(s, it, it.lu, it.lecture?.sur ?: 12, it.serie, 0) } }
        val candidats = shots.mapNotNull { s ->
            val a = analyses[s.fileName] ?: return@mapNotNull null
            val l = lues[s.fileName] ?: return@mapNotNull null
            if (a.lu > 0 || l.diapo <= 0 || !s.complete || a.manque >= 0.02f) null else lu(s, a, l.diapo, l.sur, l.serie, 2)
        }
        var n = 0
        // The loop's real period, fitted on the sure readings (162.66 s where 156 s is announced): with the announced
        // one, far-away neighbours contradict a right reading and it is dropped.
        val modele = HoraireDiapos.ajuste(sures.filter { it.diapo in 1..12 }.distinctBy { it.debutMs / 20_000L }.map { HoraireDiapos.Repere(it.debutMs, it.diapo) })
        val periode = modele?.takeIf { it.reperes >= 2 && it.residuS <= 20.0 }?.periodeS ?: HoraireDiapos.PERIODE_ANNONCEE_S
        for (c in LectureIa.Validation.accepte(candidats, sures, periode)) {
            val a = analyses[c.nom] ?: continue
            analyses[c.nom] = ClassementSstv.avecLu(a, c.diapo, maxOf(a.serie, c.serie),
                (a.lecture ?: LectureDiapo.Lecture(0)).copy(diapo = c.diapo, sur = c.sur, serie = c.serie, source = 2)); n++
        }
        return n
    }

    /**
     * A footer style for a series the styles do not know: from the pictures
     * of [groupes] whose slide is known (not read by a style: none found
     * there) the « /12 » is looked for ([StyleGenerique]); kept in the
     * [registre], the pictures measured again with it. True when one was found.
     */
    fun decouvre(dossier: File, e: Etat, groupes: List<ClassementSstv.Groupe>, fiable: Boolean): Boolean {
        val r = registre ?: return false
        val l = ArrayList<Pair<IntArray, Int>>(); var serie = 0
        for (g in groupes) {
            if (g.diapo <= 0 || g.origine == ClassementSstv.Origine.AUCUNE) continue
            if (g.origine == ClassementSstv.Origine.ESTIME && !fiable) continue
            for (s in g.images) {
                val a = e.analyses[s.fileName] ?: continue
                if (a.lecture?.style?.isNotEmpty() == true || a.note < 60 || a.manque > 0.02f || l.size >= 16) continue
                val p = runCatching { charge(File(dossier, s.fileName)) }.getOrNull() ?: continue
                l += LectureDiapo.gris(p.px, p.w, p.h) to g.diapo
                if (a.serie > 0) serie = a.serie
            }
        }
        val nom = "?" + (if (serie > 0) serie.toString() else "")
        val st = StyleGenerique.decouvre(l, nom) ?: return false
        r.ajoute(st)
        for ((k, v) in cache.entries.toList()) if (v.lecture?.style.isNullOrEmpty()) cache.remove(k)
        oublieTris()
        return true
    }

    /**
     * Learns the footer numbers ([Appris]) from the pictures of [groupes]
     * whose slide is known though the patterns did not read it: set by hand,
     * agreed by the AI, or worked out from the timetable when it stands on
     * several anchors ([fiable]); only a picture of a good mark with its
     * "/12" found. The pictures the patterns could not read are measured
     * again when something new was kept. How many examples were kept.
     */
    fun apprends(dossier: File, e: Etat, groupes: List<ClassementSstv.Groupe>, fiable: Boolean): Int {
        val ap = appris ?: return 0
        var gardes = 0
        // The framed zones: each picture of a known slide gives an example of its number there.
        zones?.let { zs -> for (g in groupes) {
            if (g.diapo <= 0 || g.origine == ClassementSstv.Origine.AUCUNE || (g.origine == ClassementSstv.Origine.ESTIME && !fiable)) continue
            for (s in g.images) {
                val a = e.analyses[s.fileName] ?: continue
                val (k, z) = zs.pour(s.satName, a.serie) ?: continue
                if (a.manque > 0.02f || (a.lu > 0 && a.source != 3)) continue
                val p = runCatching { charge(File(dossier, s.fileName)) }.getOrNull() ?: continue
                if (ap.apprend(ZonesSstv.style(k), g.diapo, ap.zone(LectureDiapo.gris(p.px, p.w, p.h), z.x + z.w, z.y, z.h, z.w), z.h, s.fileName, z.w)) gardes++
            }
        } }
        for (g in groupes) {
            if (g.diapo <= 0 || g.origine == ClassementSstv.Origine.AUCUNE) continue
            if (g.origine == ClassementSstv.Origine.ESTIME && !fiable) continue
            for (s in g.images) {
                val a = e.analyses[s.fileName] ?: continue
                val l = a.lecture ?: continue
                // Only where the patterns read nothing (the AI reading counts): a number the style does not know yet.
                if (l.style.isEmpty() || l.barre < 0.8f || a.note < 70 || a.manque > 0.02f) continue
                if (a.lu > 0 && l.source != 2) continue
                val st = tous().firstOrNull { it.nom == l.style } ?: continue
                val p = runCatching { charge(File(dossier, s.fileName)) }.getOrNull() ?: continue
                val z = ap.zone(LectureDiapo.gris(p.px, p.w, p.h), l.x, l.y, st.bh)
                if (ap.apprend(l.style, g.diapo, z, st.bh, s.fileName)) gardes++
            }
        }
        if (gardes > 0) {
            for ((k, v) in cache.entries.toList()) if (v.lu == 0 && v.lecture?.style?.isNotEmpty() == true) cache.remove(k)
            oublieTris()
        }
        return gardes
    }

    @Synchronized private fun lance(l: List<Pair<File, SstvMeta.SstvShot>>) {
        if (travail?.isAlive == true) return
        travail = Thread({ for ((f, s) in l) analyse(f, s) }, "classement-sstv").apply { isDaemon = true; priority = Thread.MIN_PRIORITY; start() }
    }

    /** The sheet's signatures with each picture's group and mark (copies are then those of one group). */
    fun signatures(base: Map<String, Planche.Signature>, e: Etat): Map<String, Planche.Signature> {
        val parNom = HashMap<String, Pair<String, Int>>()
        for (g in e.groupes) for (s in g.images) parNom[s.fileName] = g.id to (g.notes[s.fileName] ?: -1)
        return base.mapValues { (n, sig) -> parNom[n]?.let { (g, note) -> sig.avec(g, note) } ?: sig }
    }

    /**
     * « Relancer l'analyse »: the pictures of [shots] measured again, their
     * footer read again, the groups worked out afresh (in the background:
     * [etat] says how many are left). What the hand set — a slide's number,
     * a group — is kept, unless [oublieMain]: then taken off them too.
     * How many pictures are to be measured.
     */
    fun relance(dossier: File, shots: List<SstvMeta.SstvShot>, oublieMain: Boolean = false): Int {
        var n = 0
        for (s in shots) {
            val f = File(dossier, s.fileName)
            cache.remove(cle(f))
            if (!f.isFile) continue
            n++
            if (oublieMain && (s.diapo > 0 || s.diapos > 0 || s.groupe.isNotEmpty()))
                SstvMeta.change(f) { it.copy(diapo = 0, diapos = 0, groupe = "") }
        }
        oublieTris()
        return n
    }

    /** The pictures the patterns could not read are measured again (something new may read them). */
    fun relisNonLues() { for ((k, v) in cache.entries.toList()) if (v.lu == 0) cache.remove(k); oublieTris() }

    /** How many of [shots] are measured now (for « Relancer l'analyse »'s progress). */
    fun mesurees(dossier: File, shots: List<SstvMeta.SstvShot>): Int = shots.count { cache[cle(File(dossier, it.fileName))] != null }

    // ------------------------------------------------------------ by hand

    /**
     * Slide [n] of [total] set on [nom] and the pictures of its group (0
     * takes the number off them). False when [nom] is not in the gallery.
     */
    fun numerote(dossier: File, shots: List<SstvMeta.SstvShot>, nom: String, n: Int, total: Int = 12): Boolean {
        if (shots.none { it.fileName == nom } || n !in 0..99 || total !in 1..99) return false
        val g = etat(dossier, shots).groupes.firstOrNull { gr -> gr.images.any { it.fileName == nom } }
        val noms = g?.images?.map { it.fileName } ?: listOf(nom)
        var ok = true
        for (x in noms) ok = SstvMeta.changeDiapo(File(dossier, x), n, total) && ok
        oublieTris()
        return ok
    }

    /**
     * [nom] moved: into the group [vers] (its id — the group is then kept
     * as it is, its pictures named to it), [SEULE] alone, "" back to sorting
     * by itself. A number set by hand follows the group it goes into.
     */
    fun deplace(dossier: File, shots: List<SstvMeta.SstvShot>, nom: String, vers: String): Boolean {
        if (shots.none { it.fileName == nom }) return false
        val png = File(dossier, nom)
        val groupes = etat(dossier, shots).groupes
        // The group it leaves stays as it is (its copies do not follow it by their look).
        if (vers.isNotEmpty()) groupes.firstOrNull { gr -> gr.images.any { it.fileName == nom } }?.let { avant ->
            val cle = avant.id.removeSuffix(".png").takeLast(100)
            for (x in avant.images) if (x.fileName != nom && x.groupe.isEmpty()) SstvMeta.changeGroupe(File(dossier, x.fileName), cle)
        }
        val ok = when (vers) {
            "" -> SstvMeta.changeGroupe(png, "")
            SEULE -> SstvMeta.change(png) { it.copy(groupe = "seule-" + nom.removeSuffix(".png").takeLast(60), diapo = 0, diapos = 0) }
            else -> {
                val g = groupes.firstOrNull { it.id == vers } ?: return false
                val cle = vers.removeSuffix(".png").takeLast(100)
                for (x in g.images) if (x.groupe != cle) SstvMeta.changeGroupe(File(dossier, x.fileName), cle)
                SstvMeta.change(png) { it.copy(groupe = cle, diapo = g.diapo.takeIf { g.origine == ClassementSstv.Origine.MAIN } ?: 0,
                    diapos = if (g.origine == ClassementSstv.Origine.MAIN) g.total else 0) }
            }
        }
        oublieTris()
        return ok
    }

    companion object {
        /** [deplace] to a group of its own. */
        const val SEULE = "seule"
        /** More pictures than this never compared: sorted in the background, not while the caller waits. */
        const val NEUVES_MAX = 20
        /** The AI reads by itself only pictures this recent. */
        const val FENETRE_IA_MS = 24 * 3_600_000L
    }
}

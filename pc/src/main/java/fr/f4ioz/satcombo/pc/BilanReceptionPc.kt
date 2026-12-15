/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.domain.BilanReception
import fr.f4ioz.satcombo.domain.JournalPassage
import fr.f4ioz.satcombo.domain.RapportPassage
import java.io.File
import java.util.concurrent.Executors

/**
 * The reception summary of the passes on the PC ([BilanReception]): noted
 * when a followed pass closes, or when the journal opens a pass that has
 * none yet, from what the pass report gathers ([rapport]); kept in a small
 * bounded file beside the journal. Worked out one at a time on a thread of
 * the lowest priority. Read only: nothing is sent anywhere.
 */
class BilanReceptionPc(private val fichier: File, private val rapport: (JournalPassage.Entree) -> RapportPassage.Rapport) {

    private var lignes: List<BilanReception.Ligne>? = null
    private val enCours = HashSet<String>()
    private val file = Executors.newSingleThreadExecutor { r -> Thread(r, "satme-bilan-reception").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } }

    @Synchronized fun historique(): List<BilanReception.Ligne> =
        lignes ?: runCatching { BilanReception.litTout(fichier.readText(Charsets.UTF_8)) }.getOrDefault(emptyList()).also { lignes = it }

    /** Pass [e]'s line worked out now and kept; null for a pass rebuilt afterwards (nothing was followed). */
    fun note(e: JournalPassage.Entree): BilanReception.Ligne? {
        if (e.reconstitue) return null
        val l = BilanReception.duRapport(rapport(e))
        synchronized(this) {
            val h = BilanReception.ajoute(historique(), l)
            lignes = h
            runCatching {
                fichier.parentFile?.mkdirs()
                val tmp = File(fichier.path + ".part")
                tmp.writeText(BilanReception.ecritTout(h), Charsets.UTF_8)
                if (!tmp.renameTo(fichier)) { fichier.delete(); tmp.renameTo(fichier) }
            }.onFailure { System.err.println("bilan de réception : $it") }
        }
        return l
    }

    /** The same later, out of the caller's way ([force]: even when the pass has its line — a pass just closed). */
    fun demande(e: JournalPassage.Entree, force: Boolean = false) {
        if (e.reconstitue) return
        synchronized(this) {
            if (!force && historique().any { it.id == e.id }) return
            if (!enCours.add(e.id)) return
        }
        file.execute { runCatching { note(e) }.onFailure { System.err.println("bilan de réception de ${e.id} : $it") }; synchronized(this) { enCours.remove(e.id) } }
    }

    /** What the journal's list shows for pass [id]: the short line, the whole one, the verdict's key; null when not noted. */
    fun pour(id: String): Triple<String, String, String>? {
        val h = historique()
        val l = h.firstOrNull { it.id == id } ?: return null
        val c = BilanReception.compare(l, h)
        val en = fr.f4ioz.satcombo.i18n.I18n.current() == fr.f4ioz.satcombo.i18n.Lang.EN
        return Triple(BilanReception.court(l, c, en), BilanReception.texte(l, c, en), c.verdict.cle)
    }
}

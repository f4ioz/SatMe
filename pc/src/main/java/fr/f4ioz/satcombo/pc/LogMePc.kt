/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.data.AdifImport
import fr.f4ioz.satcombo.data.CarnetEnLigne
import fr.f4ioz.satcombo.domain.FiltreMoisson
import fr.f4ioz.satcombo.domain.LienLogMe
import fr.f4ioz.satcombo.domain.ProfilsStation
import org.json.JSONObject

/**
 * The online log when it is a LogMe ([LienLogMe]).
 *
 * - **Which log**: `api/version` is asked (again each hour, or when the address or key changes); only a LogMe gets the
 *   « Noter dans LogMe » links in the page ([json], put in `/api/etat`).
 * - **Its contacts read back**: `get_contacts_adif` from the last id read, every [LienLogMe.PASSAGE_MS] during a pass and
 *   every [LienLogMe.REPOS_MS] otherwise; each contact not in SatMe-PC's log yet is added (the log's usual key: same
 *   callsign, same satellite, within two minutes) and marked as already in the online log, so SatMe-PC never sends it
 *   back. LogMe sends to LoTW; SatMe-PC sends nothing anywhere here.
 *
 * Reading only: nothing is keyed, tuned or transmitted.
 */
class LogMePc(private val station: StationPc, private val carnet: CarnetPc, private val import: ImportPc,
              private val horloge: () -> Long = System::currentTimeMillis) {

    /** A pass under way in SatMe-PC (set by Main from the server's occupation). */
    @Volatile var passageEnCours: () -> Boolean = { false }

    @Volatile var estLogMe = false; private set
    @Volatile private var reglage = ""
    @Volatile private var verifieMs = 0L
    @Volatile var derniereLectureMs = 0L; private set
    @Volatile var ajoutes = 0; private set
    @Volatile var erreur = ""; private set
    private var profils: List<ProfilsStation.Profil> = emptyList()
    private var profilsMs = 0L
    /** The last id read per station location; absent: never read since the start. */
    private val curseurs = HashMap<String, Long>()

    private fun oublie() {
        estLogMe = false; verifieMs = 0L; derniereLectureMs = 0L; profils = emptyList(); profilsMs = 0L
        synchronized(curseurs) { curseurs.clear() }
    }

    /** Once a second (Main): the log identified, then read back when due. */
    suspend fun tic() {
        val s = station.settings
        val url = s.carnetUrl.trim(); val cle = s.carnetCle.trim()
        if (url.isEmpty() || cle.isEmpty()) { if (reglage.isNotEmpty()) { reglage = ""; oublie() }; return }
        val r = "$url\n$cle"
        if (r != reglage) { reglage = r; oublie() }
        val t = horloge()
        if (verifieMs == 0L || t - verifieMs >= (if (estLogMe) 3_600_000L else 1_800_000L) || t < verifieMs) {
            verifieMs = t
            estLogMe = LienLogMe.estLogMe(CarnetEnLigne.version(url, cle))
        }
        if (!estLogMe) return
        if (!LienLogMe.aLire(t, derniereLectureMs, runCatching { passageEnCours() }.getOrDefault(false))) return
        derniereLectureMs = t
        relit(url, cle, t)
    }

    /** One reading of every station location from where the last one stopped; returns the contacts added. */
    suspend fun relit(url: String, cle: String, maintenantMs: Long): Int {
        if (profils.isEmpty() || maintenantMs - profilsMs >= 1_800_000L || maintenantMs < profilsMs) {
            val l = runCatching { CarnetEnLigne.profils(url, cle) }
            l.exceptionOrNull()?.let { erreur = it.message ?: it.javaClass.simpleName }
            l.getOrNull()?.let { profils = it; profilsMs = maintenantMs }
        }
        val nouveaux = ArrayList<AdifImport.ContactEnLigne>()
        for (p in profils) {
            val depuis = synchronized(curseurs) { curseurs[p.id] }
            val r = runCatching { CarnetEnLigne.moissonne(url, cle, listOf(p.id), depuis ?: 0L, FiltreMoisson.SAT) }
            r.exceptionOrNull()?.let { erreur = it.message ?: it.javaClass.simpleName }
            val m = r.getOrNull() ?: continue
            synchronized(curseurs) { curseurs[p.id] = m.dernierId }
            if (m.adif.isBlank()) continue
            var l = AdifImport.contactsEnLigne(m.adif).map { AdifImport.avecLieu(it, p.carre) }
            // The first reading since the start: only the recent ones (a pass under way); « Importer » brings the rest.
            if (depuis == null) l = l.filter { it.quandMs >= maintenantMs - LienLogMe.PREMIERE_LECTURE_MS }
            nouveaux += l
        }
        if (nouveaux.isEmpty()) return 0
        val b = import.importe(nouveaux, dejaEnLigne = true)
        if (b.ajoutes > 0) { carnet.oublieMemoire(); ajoutes += b.ajoutes }
        erreur = ""
        return b.ajoutes
    }

    /** For `/api/etat`: the log's root and what SatMe knows of the contact now; null when the log is not a LogMe. */
    fun json(): JSONObject? {
        if (!estLogMe) return null
        val s = station.settings
        val base = LienLogMe.base(s.carnetUrl).ifEmpty { return null }
        val e = station.etat.value
        val (dl, ul) = station.frequencesDuCiel()
        val champs = LienLogMe.contexte(e.suivi?.name, dl, ul, e.locator, s.nomsLotw)
        return JSONObject().put("base", base).put("champs", JSONObject(champs as Map<*, *>))
            .put("lecture", JSONObject().put("derniere", derniereLectureMs).put("ajoutes", ajoutes).put("erreur", erreur))
    }
}

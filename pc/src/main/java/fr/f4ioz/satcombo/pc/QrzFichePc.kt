/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.datv.QrzDatv
import fr.f4ioz.satcombo.domain.LocatorPartenaire
import fr.f4ioz.satcombo.domain.QrzReponse
import org.json.JSONObject

/**
 * The QRZ.com record of the FT8/FT4 contact's partner, for the contact card
 * (`GET /api/qrz/fiche`, `GET /api/qrz/photo`). Read only: a directory lookup.
 * Kept in memory ([DUREE_MS] when found, a short time when the network
 * failed), at most [MAX_FICHES] records and [MAX_PHOTOS] photos, so QRZ is
 * not asked at every poll. The photo goes through here: the browser never
 * contacts QRZ itself.
 * [compte]: QRZ credentials given; [cherche]: one lookup (null: failed);
 * [telecharge]: one photo, at most [PHOTO_MAX] bytes.
 */
class QrzFichePc(
    private val compte: () -> Boolean,
    private val cherche: (String) -> QrzReponse.Fiche?,
    private val telecharge: (String) -> ByteArray? = ::telechargePhoto,
    private val horloge: () -> Long = System::currentTimeMillis,
) {
    private class Entree(val fiche: QrzReponse.Fiche?, val jusqua: Long)
    private class Photo(val octets: ByteArray?, val type: String, val jusqua: Long)

    private val fiches = object : LinkedHashMap<String, Entree>(16, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, Entree>?) = size > MAX_FICHES
    }
    private val photos = object : LinkedHashMap<String, Photo>(16, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, Photo>?) = size > MAX_PHOTOS
    }

    private fun cle(brut: String): String {
        val b = LocatorPartenaire.base(brut.trim()).uppercase()
        return if (b.length in 3..12 && b.all { it.isLetterOrDigit() } && b.any { it.isDigit() }) b else ""
    }

    private fun absente(raison: String) = JSONObject().put("ok", false).put("absente", true).put("raison", raison)

    /** The record found for [cle], looked up if not in memory. Null: failed (or none given). */
    private fun trouve(cle: String): QrzReponse.Fiche? {
        val t = horloge()
        synchronized(fiches) { fiches[cle]?.let { if (t < it.jusqua) return it.fiche } }
        val f = runCatching { cherche(cle) }.getOrNull()
        val ok = f != null && f.erreur.isBlank()
        // Found or really unknown: a day; a network or session failure: two minutes.
        val dure = if (ok) DUREE_MS else ECHEC_MS
        synchronized(fiches) { fiches[cle] = Entree(f, horloge() + dure) }
        return f
    }

    fun json(brut: String): JSONObject {
        val c = cle(brut)
        if (c.isEmpty()) return absente("indicatif invalide")
        if (!compte()) return absente("identifiants QRZ à saisir dans les réglages").put("sansCompte", true)
        val f = trouve(c) ?: return absente("QRZ ne répond pas")
        if (f.erreur.isNotBlank()) return absente(f.erreur)
        if (f.vide) return absente("pas de fiche QRZ pour $c")
        return JSONObject().put("ok", true).put("absente", false).put("indicatif", c)
            .put("nom", f.nom).put("prenom", f.prenom).put("qth", f.qth).put("pays", f.pays).put("carre", f.carre)
            .put("etat", f.etat).put("zoneCq", f.zoneCq).put("zoneItu", f.zoneItu).put("classe", f.classe)
            .put("lotw", f.lotw).put("eqsl", f.eqsl).put("qslPapier", f.qslPapier).put("qslManager", f.qslManager)
            .put("identiteDe", f.identiteDe)
            .put("photo", photoPermise(f.image))
            .put("lien", "https://www.qrz.com/db/$c")
    }

    /** The photo of [brut]'s record: bytes and type, or null (no record, none, a foreign host, too big, not an image). */
    fun photo(brut: String): Pair<ByteArray, String>? {
        val c = cle(brut)
        if (c.isEmpty() || !compte()) return null
        val f = trouve(c) ?: return null
        val url = f.image
        if (f.erreur.isNotBlank() || !photoPermise(url)) return null
        val t = horloge()
        synchronized(photos) {
            photos[c]?.let { if (t < it.jusqua) return it.octets?.let { b -> b to it.type } }
        }
        val b = runCatching { telecharge(url) }.getOrNull()?.takeIf { it.size <= PHOTO_MAX }
        val type = b?.let { QrzDatv.typeImage(it) }
        synchronized(photos) {
            photos[c] = if (b != null && type != null) Photo(b, type, horloge() + DUREE_MS) else Photo(null, "", horloge() + ECHEC_MS * 5)
        }
        return if (b != null && type != null) b to type else null
    }

    companion object {
        const val DUREE_MS = 24L * 3600_000L
        const val ECHEC_MS = 120_000L
        const val MAX_FICHES = 200
        const val MAX_PHOTOS = 50
        const val PHOTO_MAX = 2 * 1024 * 1024

        /** Only an https address on QRZ's own hosts. */
        fun photoPermise(url: String): Boolean =
            url.trim().startsWith("https://", ignoreCase = true) && QrzDatv.photoPermise(url)

        fun telechargePhoto(url: String): ByteArray? {
            if (!photoPermise(url)) return null
            val c = java.net.URI(url.trim()).toURL().openConnection() as java.net.HttpURLConnection
            return try {
                c.instanceFollowRedirects = false
                c.connectTimeout = 8000; c.readTimeout = 10000
                c.setRequestProperty("User-Agent", fr.f4ioz.satcombo.data.AgentHttp.USER_AGENT)
                if (c.responseCode != 200) return null
                if (c.contentLengthLong > PHOTO_MAX) return null
                c.inputStream.use { i ->
                    val b = i.readNBytes(PHOTO_MAX + 1)
                    if (b.size > PHOTO_MAX) null else b
                }
            } finally { runCatching { c.disconnect() } }
        }
    }
}

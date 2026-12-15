/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.i18n.t
import org.json.JSONArray
import org.json.JSONObject
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO

/** An answer of the box's programming routes. */
class RepBoitier(val statut: String, val type: String, val corps: ByteArray, val entetes: String = "")

/**
 * The routes under `/api/boitier/` that program the box (the editor in the Réglages panel): the catalogue (actions with their
 * explanation, built-in icons, the values a label may hold, the limits), a profile read / saved / exported / imported / reset,
 * the preview of a key (the very drawing the box shows), a trial on the box, the operator's own icons.
 * Everything here is for this PC only (the caller says so): from afar every route is refused. Nothing is run
 * from a profile but actions of the closed list ([ActionBoitier]); an import is validated field by field ([ProfilDef.de]).
 */
class ProgrammationBoitier(
    private val gest: GestionnaireBoitierPc,
    private val icones: IconesUtilisateur,
    /** The profiles this program offers: SatMe-PC's three interfaces and TellusMe's, or TellusMe's alone. */
    private val contextes: List<String> = ProfilDef.CONTEXTES,
) {
    init { gest.icones = icones }

    private fun json(o: JSONObject, statut: String = "200 OK") = RepBoitier(statut, "application/json; charset=utf-8", o.toString().toByteArray())
    private fun erreur(m: String, statut: String = "400 Bad Request") = json(JSONObject().put("ok", false).put("erreur", m), statut)

    /** Is [chemin] (after `/api/boitier/`) one of these routes? (The others, the focus and the orders, are the host's.) */
    fun possede(chemin: String) = chemin in ROUTES

    /** The route [chemin] (after `/api/boitier/`), or null when it is not one of these. [corps] reads the body; [local]: this PC's own request. */
    fun sert(methode: String, chemin: String, q: Map<String, String>, corps: () -> ByteArray?, local: Boolean): RepBoitier? {
        if (!possede(chemin)) return null
        if (!local) return json(JSONObject().put("ok", false).put("local", false).put("erreur", "réservé à l'opérateur sur place"), "403 Forbidden")
        val ctx = q["ctx"]?.takeIf { it in contextes } ?: contextes.first()
        return try {
            when (methode to chemin) {
                "GET" to "catalogue" -> json(catalogue())
                "GET" to "profil" -> json(JSONObject().put("ok", true).put("profil", gest.profilDe(ctx).json()))
                "POST" to "profil" -> {
                    val p = ProfilDef.de(String(corps() ?: return erreur("corps absent"), Charsets.UTF_8), ctx)
                    gest.enregistreProfil(p); json(JSONObject().put("ok", true).put("profil", p.json()))
                }
                "GET" to "profil/export" -> RepBoitier("200 OK", "application/json; charset=utf-8", gest.profilDe(ctx).json().toString(2).toByteArray(),
                    "Content-Disposition: attachment; filename=\"boitier-$ctx.json\"\r\n")
                "POST" to "profil/import" -> {
                    val p = ProfilDef.de(String(corps() ?: return erreur("corps absent"), Charsets.UTF_8), ctx)
                    gest.enregistreProfil(p); json(JSONObject().put("ok", true).put("profil", p.json()))
                }
                "POST" to "profil/defaut" -> { gest.reinitialiseProfil(ctx); json(JSONObject().put("ok", true).put("profil", gest.profilDe(ctx).json())) }
                "GET" to "apercu.png" -> {
                    val def = ProfilDef.toucheDe(JSONObject(q["def"] ?: return erreur("def absent")), ctx)
                    val img = gest.imageDe(def, ctx) ?: BufferedImage(ProtocoleMirabox.IMAGE, ProtocoleMirabox.IMAGE, BufferedImage.TYPE_INT_RGB).also { it.createGraphics().apply { color = IconesBoitier.FOND; fillRect(0, 0, 64, 64); dispose() } }
                    RepBoitier("200 OK", "image/png", png(agrandi(img, 3)), "Cache-Control: no-store\r\n")
                }
                "POST" to "essai" -> {
                    val def = ProfilDef.toucheDe(JSONObject(String(corps() ?: return erreur("corps absent"), Charsets.UTF_8)), ctx)
                    val i = q["i"]?.toIntOrNull() ?: return erreur("i absent")
                    json(JSONObject().put("ok", gest.essai(i, def)).put("erreur", if (gest.essaiPossible(i)) "" else t("bn3_ed_pasdeboitier")))
                }
                "GET" to "icones" -> json(JSONObject().put("ok", true).put("icones", JSONArray(icones.liste().map { JSONObject().put("id", it.id).put("octets", it.octets) })))
                "GET" to "icone" -> icones.png(q["id"].orEmpty())?.let { RepBoitier("200 OK", "image/png", it, "Cache-Control: max-age=60\r\n") } ?: erreur("introuvable", "404 Not Found")
                "POST" to "icone" -> {
                    val id = icones.importe(corps() ?: return erreur("corps absent"), q["ajuste"] ?: "cover", q["rot"]?.toIntOrNull() ?: 0, q["miroir"] == "1")
                    json(JSONObject().put("ok", true).put("id", id))
                }
                "POST" to "icone/supprime" -> json(JSONObject().put("ok", icones.supprime(q["id"].orEmpty())))
                else -> erreur("méthode non permise", "405 Method Not Allowed")
            }
        } catch (e: ProfilDef.Companion.Refus) { erreur(e.message.orEmpty())
        } catch (e: IconesUtilisateur.Refus) { erreur(e.message.orEmpty())
        } catch (e: org.json.JSONException) { erreur("JSON illisible") }
    }

    private fun agrandi(src: BufferedImage, k: Int): BufferedImage {
        val o = BufferedImage(src.width * k, src.height * k, BufferedImage.TYPE_INT_RGB)
        o.createGraphics().apply { setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR); drawImage(src, 0, 0, o.width, o.height, null); dispose() }
        return o
    }

    private fun png(i: BufferedImage): ByteArray = ByteArrayOutputStream().also { ImageIO.write(i, "png", it) }.toByteArray()

    private fun cleT(id: String) = t("bn3_a_" + id.replace("+", "p").replace("-", "m"))

    /** What the editor needs to draw itself: the actions with their explanation (per profile), the icons, the values, the limits, the words. */
    fun catalogue(): JSONObject {
        fun actions(ctx: String) = JSONArray(ActionBoitier.values().filter { it.autorise(ctx) }.map {
            JSONObject().put("id", it.id).put("nom", cleT(it.id)).put("aide", t("bn3_e_" + it.id.replace("+", "p").replace("-", "m"))).put("macro", it.dansMacro)
        })
        val textes = JSONObject()
        fr.f4ioz.satcombo.i18n.FR.keys.filter { it.startsWith("bn3_ed_") }.forEach { textes.put(it, t(it)) }
        return JSONObject().put("ok", true).put("contextes", JSONArray(contextes))
            .put("actions", JSONObject().also { o -> contextes.forEach { o.put(it, actions(it)) } })
            .put("icones", JSONArray(IconesBoitier.NOMS.toList()))
            .put("jetons", JSONArray(ProfilDef.JETONS))
            .put("limites", JSONObject().put("pages", ProfilDef.PAGES_MAX).put("pas", ProfilDef.PAS_MAX).put("delai", ProfilDef.DELAI_MAX_MS).put("total", ProfilDef.TOTAL_MAX_MS)
                .put("libelle", ProfilDef.LIBELLE_MAX).put("octets", IconesUtilisateur.MAX_OCTETS).put("px", IconesUtilisateur.MAX_PX))
            .put("textes", textes)
    }

    companion object {
        val ROUTES = setOf("catalogue", "profil", "profil/export", "profil/import", "profil/defaut", "apercu.png", "essai", "icones", "icone", "icone/supprime")
        /** The largest body a route reads: a picture (1 MiB) and a little more. */
        const val CORPS_MAX = IconesUtilisateur.MAX_OCTETS + 4096L
    }
}

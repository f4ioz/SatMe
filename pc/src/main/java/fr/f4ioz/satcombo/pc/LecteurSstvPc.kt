/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.sstv.LecteurTexte
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.function.Function
import kotlin.concurrent.thread

/**
 * The networks that read the text of the SSTV pictures ([LecteurTexte]):
 * PP-OCRv6 « small » (PaddlePaddle, Apache-2.0), as ONNX by RapidOCR
 * (Apache-2.0), run on the processor by ONNX Runtime ([OnnxPc]).
 *
 * Nothing of it comes with SatMe-PC: the two models (31 Mo), and ONNX
 * Runtime when the denoiser did not bring it already (93 Mo), are
 * downloaded into `ia/` when « Installer » is clicked, each checked against
 * its SHA-256. Pictures are read on this PC, never sent anywhere. The
 * models are let go after [INACTIF_MS] without a picture.
 */
class LecteurSstvPc(dossierSatme: File) : LecteurTexte.Reseaux {

    val dossier = File(dossierSatme, "ia")

    companion object {
        private const val RAPID = "https://www.modelscope.cn/models/RapidAI/RapidOCR/resolve/v3.10.0/onnx/PP-OCRv6/"
        val FICHIERS = listOf(
            IaSstvPc.FICHIERS[0],
            IaSstvPc.Fichier("PP-OCRv6_det_small.onnx", RAPID + "det/PP-OCRv6_det_small.onnx", 9_929_594L,
                "090f04abcd9d9a7498bc4ebf677e4cb9bdce1fe4197ddb7e529f1ef44e1ff94f", "PP-OCRv6, recherche des lignes (Apache-2.0)"),
            IaSstvPc.Fichier("PP-OCRv6_rec_small.onnx", RAPID + "rec/PP-OCRv6_rec_small.onnx", 21_234_383L,
                "6f327246b50388f3c176ae304bd95767ea6dc0c9ae92153ef8cbe210b3c14884", "PP-OCRv6, lecture des lignes (Apache-2.0)"),
        )
        const val INACTIF_MS = 5 * 60_000L
        /** Threads: the reading may take its time, the station's sound may not wait. */
        private const val FILS = 2
    }

    private fun fichier(f: IaSstvPc.Fichier) = File(dossier, f.nom)
    private fun la(f: IaSstvPc.Fichier) = fichier(f).let { it.isFile && it.length() == f.octets }
    fun installe(): Boolean = FICHIERS.all { la(it) }

    @Volatile var enCours = false; private set
    @Volatile var etape = ""; private set
    @Volatile var recus = 0L; private set
    @Volatile var erreur = ""; private set
    @Volatile private var total = 0L

    /** Downloads what is missing, in the background; false when already under way. */
    @Synchronized fun installe(apres: () -> Unit): Boolean {
        if (enCours) return false
        enCours = true; erreur = ""; recus = 0L; etape = ""
        val manque = FICHIERS.filter { !la(it) }
        total = manque.sumOf { it.octets }
        thread(isDaemon = true, name = "satme-lecture-installe") {
            try {
                dossier.mkdirs()
                for (f in manque) {
                    etape = f.role
                    val part = File(dossier, f.nom + ".part"); val avant = recus
                    IaSstvPc.telecharge(f.url, part) { recus = avant + it }
                    val h = IaSstvPc.sha256(part)
                    if (h != f.sha256) { part.delete(); throw IllegalStateException(f.nom + " : somme de contrôle fausse ($h)") }
                    val dest = fichier(f)
                    if (!part.renameTo(dest)) { dest.delete(); if (!part.renameTo(dest)) throw IllegalStateException(f.nom + " : écriture impossible") }
                }
                etape = "installé"
            } catch (e: Exception) { erreur = e.message ?: e.javaClass.simpleName } finally { enCours = false }
            if (erreur.isEmpty()) runCatching(apres)
        }
        return true
    }

    /** The two models taken away (ONNX Runtime stays when [gardeMoteur], or in use). */
    @Synchronized fun supprime(gardeMoteur: Boolean): Boolean {
        if (enCours) return false
        libere()
        for (f in FICHIERS.drop(if (gardeMoteur || OnnxPc.charge) 1 else 0)) { fichier(f).delete(); File(dossier, f.nom + ".part").delete() }
        return true
    }

    fun etat(): JSONObject = JSONObject().put("installe", installe()).put("enCours", enCours).put("etape", etape).put("erreur", erreur)
        .put("recus", recus).put("total", if (enCours) total else FICHIERS.filter { !la(it) }.sumOf { it.octets })
        .put("fichiers", JSONArray(FICHIERS.map { f -> JSONObject().put("nom", f.nom).put("role", f.role).put("octets", f.octets).put("present", la(f)) }))

    // ------------------------------------------------------------------ running

    private var det: Function<Array<Any>, Any>? = null
    private var rec: Function<Array<Any>, Any>? = null
    @Volatile private var utiliseMs = 0L
    @Volatile private var liste: List<String>? = null
    @Volatile private var nClasses = 0

    @Suppress("UNCHECKED_CAST")
    @Synchronized private fun session(n: Int): Function<Array<Any>, Any> {
        utiliseMs = System.currentTimeMillis()
        if (det == null || rec == null) {
            check(installe()) { "lecteur non installé" }
            val d = OnnxPc.session(fichier(FICHIERS[0]), "OnnxSessionTexte", fichier(FICHIERS[1]), FILS) as Function<Array<Any>, Any>
            val r = OnnxPc.session(fichier(FICHIERS[0]), "OnnxSessionTexte", fichier(FICHIERS[2]), FILS) as Function<Array<Any>, Any>
            det = d; rec = r
            thread(isDaemon = true, name = "satme-lecture-veille") {
                while (synchronized(this) { det === d }) {
                    Thread.sleep(30_000L)
                    if (System.currentTimeMillis() - utiliseMs > INACTIF_MS) { libere(); break }
                }
            }
        }
        return (if (n == 1) det else rec)!!
    }

    /** The models let go (called while none of them runs: [utiliseMs] is long past, or the reading stopped). */
    @Synchronized fun libere() {
        listOf(det, rec).forEach { s -> runCatching { (s as? AutoCloseable)?.close() } }
        det = null; rec = null
    }

    override fun trouve(bgr: FloatArray, w: Int, h: Int): FloatArray = synchronized(this) { session(1).apply(arrayOf(bgr, w, h)) as FloatArray }
    override fun lit(bgr: FloatArray, w: Int): FloatArray = synchronized(this) { session(2).apply(arrayOf(bgr, w, LecteurTexte.HAUTEUR)) as FloatArray }
    override val signes: List<String> get() = liste ?: (synchronized(this) { session(2).apply(arrayOf("signes")) as String }).removeSuffix("\n").split("\n").also { liste = it }
    override val classes: Int get() = nClasses.takeIf { it > 0 } ?: (synchronized(this) { session(2).apply(arrayOf("classes")) as Int }).also { nClasses = it }
}

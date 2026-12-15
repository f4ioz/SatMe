/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.data

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.core.content.FileProvider
import fr.f4ioz.satcombo.domain.FichePlanning
import fr.f4ioz.satcombo.sstv.RapportPdfTelephone
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Instant
import java.time.format.DateTimeFormatter

/**
 * The planning sheet ([FichePlanning]) on the phone: the same pages as on the
 * PC, drawn on the platform's PdfDocument through the common drawing
 * interface; the file kept in the cache, handed out by the FileProvider.
 * Nothing fetched, nothing sent: sharing goes through Android's own sheet,
 * the owner picks the recipient.
 */
object FichePlanningTelephone {

    /** The SatMe mark (launcher icon) as PNG, for the sheet's header. */
    private fun logo(c: Context): ByteArray? = runCatching {
        AppMark.icon(c, 256)?.let { b -> ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray() }
    }.getOrNull()

    fun pdf(c: Context, d: FichePlanning.Donnees): ByteArray {
        val lg = logo(c)
        return RapportPdfTelephone.pdfAvec { FichePlanning.dessine(d, it, lg) }
    }

    /** The sheet written to the cache (`export/planning-AAAA-MM-JJ.pdf`), or null when it could not be. */
    fun fichier(c: Context, d: FichePlanning.Donnees): File? = runCatching {
        val dir = File(c.cacheDir, "export").apply { mkdirs() }
        val nom = "planning-" + DateTimeFormatter.ofPattern("yyyy-MM-dd").withZone(d.zone).format(Instant.ofEpochMilli(d.deMs)) + ".pdf"
        File(dir, nom).also { it.writeBytes(pdf(c, d)) }
    }.getOrNull()

    fun uri(c: Context, f: File): Uri = FileProvider.getUriForFile(c, "${c.packageName}.fileprovider", f)

    /** Share sheet for the PDF, with the short WhatsApp text alongside. Nothing is sent before the owner chooses. */
    fun intentPdf(c: Context, f: File, texte: String, titre: String): Intent =
        Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri(c, f))
            putExtra(Intent.EXTRA_TEXT, texte)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }, titre).apply { addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) }

    /** Share sheet for a plain text (WhatsApp, X…): the apps installed offer themselves. */
    fun intentTexte(texte: String, titre: String): Intent =
        Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, texte)
        }, titre)

    /** Opens the PDF in the viewer of the owner's choice. */
    fun intentOuvre(c: Context, f: File): Intent =
        Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri(c, f), "application/pdf")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
}

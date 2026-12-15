/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import javax.imageio.ImageIO

/**
 * The operator's own pictures for the keys: checked (type by its signature, never by its name; at most 1 MiB, between 8
 * and 2048 px a side), fitted to a square, turned or mirrored if asked, and kept as a 128 px PNG in the data folder under
 * a name made from the picture itself (12 hex characters): a name given by the sender never reaches the disk.
 * PNG and JPEG only (a drawing format would need a renderer; none is bundled).
 */
class IconesUtilisateur(private val dossier: File) {
    class Refus(message: String) : Exception(message)

    data class Icone(val id: String, val octets: Long)

    /** Imports [octets]; [ajuste] `cover` (cropped to fill) or `contain` (whole picture, margins), [rotation] 0/90/180/270. Returns the icon's id (`user:xxxxxxxxxxxx`). */
    fun importe(octets: ByteArray, ajuste: String = "cover", rotation: Int = 0, miroir: Boolean = false): String {
        if (octets.isEmpty()) throw Refus("fichier vide")
        if (octets.size > MAX_OCTETS) throw Refus("fichier trop gros (1 Mo au plus)")
        val png = octets.size > 8 && octets[0] == 0x89.toByte() && octets[1] == 'P'.code.toByte() && octets[2] == 'N'.code.toByte() && octets[3] == 'G'.code.toByte()
        val jpeg = octets.size > 3 && octets[0] == 0xFF.toByte() && octets[1] == 0xD8.toByte() && octets[2] == 0xFF.toByte()
        if (!png && !jpeg) throw Refus("ni PNG ni JPEG (reconnu à son contenu)")
        if (rotation !in setOf(0, 90, 180, 270)) throw Refus("rotation : 0, 90, 180 ou 270")
        // Dimensions read before the picture is decoded: a small file may hold a huge picture.
        val lecteur = ImageIO.getImageReadersBySuffix(if (png) "png" else "jpg").asSequence().firstOrNull() ?: throw Refus("lecteur d'images absent")
        val img: BufferedImage = try {
            ImageIO.createImageInputStream(ByteArrayInputStream(octets)).use { ins ->
                lecteur.input = ins
                val w = lecteur.getWidth(0); val h = lecteur.getHeight(0)
                if (w < MIN_PX || h < MIN_PX || w > MAX_PX || h > MAX_PX) throw Refus("dimensions : de $MIN_PX à $MAX_PX px de côté")
                lecteur.read(0)
            }
        } catch (e: Refus) { throw e } catch (e: Exception) { throw Refus("image illisible") } finally { lecteur.dispose() }
        val n = TAILLE
        val sortie = BufferedImage(n, n, BufferedImage.TYPE_INT_ARGB)
        val g = sortie.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        val w = img.width.toDouble(); val h = img.height.toDouble()
        val k = if (ajuste == "contain") minOf(n / w, n / h) else maxOf(n / w, n / h)
        val dw = (w * k).toInt(); val dh = (h * k).toInt()
        g.translate(n / 2.0, n / 2.0)
        g.rotate(Math.toRadians(rotation.toDouble()))
        if (miroir) g.scale(-1.0, 1.0)
        g.drawImage(img, -dw / 2, -dh / 2, dw, dh, null)
        g.dispose()
        val o = ByteArrayOutputStream(); ImageIO.write(sortie, "png", o)
        val png2 = o.toByteArray()
        val id = MessageDigest.getInstance("SHA-1").digest(png2).joinToString("") { "%02x".format(it) }.take(12)
        if (liste().size >= MAX_ICONES && !fichier(id).exists()) throw Refus("trop d'icônes ($MAX_ICONES au plus) : en supprimer une")
        dossier.mkdirs()
        fichier(id).writeBytes(png2)
        return "user:$id"
    }

    private fun fichier(id: String) = File(dossier, "$id.png")

    private fun idValide(id: String) = Regex("^[0-9a-f]{12}$").matches(id)

    fun liste(): List<Icone> = dossier.listFiles { f -> Regex("^[0-9a-f]{12}\\.png$").matches(f.name) }.orEmpty().sortedBy { it.lastModified() }.map { Icone("user:" + it.nameWithoutExtension, it.length()) }

    /** The PNG of `user:xxxx` (or `xxxx`), null when unknown. */
    fun png(id: String): ByteArray? = id.removePrefix("user:").takeIf { idValide(it) }?.let { fichier(it) }?.takeIf { it.isFile }?.readBytes()

    fun image(id: String): BufferedImage? = png(id)?.let { runCatching { ImageIO.read(ByteArrayInputStream(it)) }.getOrNull() }

    fun supprime(id: String): Boolean = id.removePrefix("user:").takeIf { idValide(it) }?.let { fichier(it).delete() } == true

    companion object {
        const val MAX_OCTETS = 1024 * 1024
        const val MIN_PX = 8
        const val MAX_PX = 2048
        const val MAX_ICONES = 100
        const val TAILLE = 128
    }
}

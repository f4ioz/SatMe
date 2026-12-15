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
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam

/** One HID endpoint: whole reports out (report id 0 first), 512-byte reports in. */
interface TransportHid : Closeable {
    /** Writes one report as the kernel wants it (the report id 0 first byte included). */
    fun ecrit(rapport: ByteArray)
    /** The next input report; blocks; null once the device is gone or the transport closed. */
    fun lit(): ByteArray?
}

/**
 * The protocol of the Mirabox N3 (rev. 2, USB 6603:1003, "version 3": 1024-byte packets) as the community
 * documents it (mirajazz, MPL-2.0; OpenDeck's plugins for the Ajazz AKP03 / Mirabox N3): facts only, this
 * code is written here. Every command is « CRT » + two zero bytes + a 3-letter code, padded to a whole packet.
 */
object ProtocoleMirabox {
    const val VENDEUR = 0x6603
    const val PRODUIT = 0x1003
    const val PAQUET = 1024
    const val ENTREE = 512
    /** The key's screen, in pixels; the picture is turned a quarter (clockwise) before being sent. */
    const val IMAGE = 64
    const val ECRANS = 6
    const val BOUTONS = 3
    const val ROTATIFS = 3

    private val PREFIXE = byteArrayOf(0, 'C'.code.toByte(), 'R'.code.toByte(), 'T'.code.toByte(), 0, 0)

    /** One command packet: report id 0, prefix, [code] (ASCII) and its [params], zero-padded to 1 + 1024 bytes. */
    fun commande(code: String, vararg params: Int): ByteArray {
        val b = ByteArray(1 + PAQUET)
        PREFIXE.copyInto(b)
        code.forEachIndexed { i, c -> b[PREFIXE.size + i] = c.code.toByte() }
        params.forEachIndexed { i, p -> b[PREFIXE.size + code.length + i] = p.toByte() }
        return b
    }

    /** Wake up / reset the display, then the light: the first packets of a session. */
    fun initialisation(pourcent: Int) = listOf(commande("DIS"), luminosite(pourcent))
    fun luminosite(pourcent: Int) = commande("LIG", 0, 0, pourcent.coerceIn(0, 100))
    /** Dark: one key (0-based) or all (null). The change shows at the next [rafraichit]. */
    fun efface(touche: Int?) = commande("CLE", 0, 0, 0, if (touche == null) 0xFF else touche + 1)
    /** Shows what was sent. */
    fun rafraichit() = commande("STP")
    fun garde() = commande("CONNECT")
    fun veille() = commande("HAN")
    fun fermeture() = listOf(commande("CLE", 0, 0, 'D'.code, 'C'.code), veille())

    /** The header of a key's picture ([n] bytes of JPEG) then its data cut into whole packets. */
    fun image(touche: Int, jpeg: ByteArray): List<ByteArray> {
        val l = ArrayList<ByteArray>()
        l += commande("BAT", 0, 0, jpeg.size shr 8, jpeg.size and 0xFF, touche + 1)
        var i = 0
        while (i < jpeg.size) {
            val b = ByteArray(1 + PAQUET)
            val n = minOf(PAQUET, jpeg.size - i)
            System.arraycopy(jpeg, i, b, 1, n)
            l += b; i += n
        }
        return l
    }

    /**
     * The picture as the screen wants it: fitted to [IMAGE] square, turned a quarter clockwise, JPEG at
     * quality 0.9. [rotation] in degrees (0, 90, 180, 270) and [miroir] stay settable should a rev. differ.
     */
    fun jpeg(src: BufferedImage, taille: Int = IMAGE, rotation: Int = 90, miroir: Boolean = false): ByteArray {
        val a = BufferedImage(taille, taille, BufferedImage.TYPE_INT_RGB)
        a.createGraphics().apply {
            setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
            drawImage(src, 0, 0, taille, taille, null); dispose()
        }
        val r = BufferedImage(taille, taille, BufferedImage.TYPE_INT_RGB)
        for (y in 0 until taille) for (x in 0 until taille) {
            val xs = if (miroir) taille - 1 - x else x
            when (((rotation % 360) + 360) % 360) {
                90 -> r.setRGB(taille - 1 - y, x, a.getRGB(xs, y))
                180 -> r.setRGB(taille - 1 - x, taille - 1 - y, a.getRGB(xs, y))
                270 -> r.setRGB(y, taille - 1 - x, a.getRGB(xs, y))
                else -> r.setRGB(x, y, a.getRGB(xs, y))
            }
        }
        val w = ImageIO.getImageWritersByFormatName("jpeg").next()
        val p = w.defaultWriteParam.apply { compressionMode = ImageWriteParam.MODE_EXPLICIT; compressionQuality = 0.9f }
        val o = ByteArrayOutputStream()
        ImageIO.createImageOutputStream(o).use { ios -> w.output = ios; w.write(null, IIOImage(r, null, null), p) }
        w.dispose()
        return o.toByteArray()
    }

    /**
     * An input report (512 bytes) in events, or nothing. A report answers « ACK » at its start; byte 9 is the
     * code, byte 10 the state (non-zero: pressed). Screens 1 to 6 → keys 0 to 5; 0x25, 0x30, 0x31 → keys 6 to 8
     * (the three plain buttons); knobs: 0x90/0x91, 0x50/0x51, 0x60/0x61 turn (−/+), 0x33, 0x35, 0x34 press.
     * The code → key order is the community's; the probe (SondeBoitier) checks it on the device.
     */
    fun evenements(r: ByteArray): List<BoitierTouches.Evenement> {
        if (r.size < 11 || r[0] != 'A'.code.toByte() || r[1] != 'C'.code.toByte() || r[2] != 'K'.code.toByte()) return emptyList()
        val code = r[9].toInt() and 0xFF
        val appuye = (r[10].toInt() and 0xFF) != 0
        fun t(i: Int) = listOf(BoitierTouches.Evenement.Touche(i, appuye))
        fun a(i: Int) = listOf(BoitierTouches.Evenement.Appui(i, appuye))
        fun w(i: Int, c: Int) = listOf(BoitierTouches.Evenement.Rotation(i, c))
        return when (code) {
            in 1..6 -> t(code - 1)
            0x25 -> t(6); 0x30 -> t(7); 0x31 -> t(8)
            0x90 -> w(0, -1); 0x91 -> w(0, 1)
            0x50 -> w(1, -1); 0x51 -> w(1, 1)
            0x60 -> w(2, -1); 0x61 -> w(2, 1)
            0x33 -> a(0); 0x35 -> a(1); 0x34 -> a(2)
            else -> emptyList()
        }
    }
}

/** The Mirabox N3 over any [TransportHid] (hidraw on Linux; a fake in the tests). */
class BoitierMiraboxN3(
    private val transport: TransportHid,
    luminositeInitiale: Int = 60,
    /** The key (0-based, as the box counts) for each screen of the layout: identity unless the probe says otherwise. */
    private val ordreEcrans: IntArray = IntArray(ProtocoleMirabox.ECRANS) { it },
    private val rotation: Int = 90,
    private val miroir: Boolean = false,
    /** Seconds between two keep-alive packets (0: none, for the tests). */
    gardeS: Long = 10,
) : BoitierTouches {
    override val description = BoitierTouches.Description("Mirabox N3", ProtocoleMirabox.ECRANS, ProtocoleMirabox.BOUTONS, ProtocoleMirabox.ROTATIFS, ProtocoleMirabox.IMAGE)
    @Volatile override var connecte = true; private set
    private val file = LinkedBlockingQueue<BoitierTouches.Evenement>()
    private val verrou = Any()
    private val dernieres = HashMap<Int, Int>()
    @Volatile private var ferme = false
    private companion object { const val NOIR = Int.MIN_VALUE }

    init {
        ProtocoleMirabox.initialisation(luminositeInitiale).forEach { envoie(it) }
        Thread({
            try {
                while (!ferme) {
                    val r = transport.lit() ?: break
                    ProtocoleMirabox.evenements(r).forEach { file.offer(it) }
                }
            } catch (_: Exception) { }
            connecte = false
        }, "satme-boitier-lecture").apply { isDaemon = true; start() }
        if (gardeS > 0) Thread({
            try { while (!ferme && connecte) { Thread.sleep(gardeS * 1000); if (!ferme) envoie(ProtocoleMirabox.garde()) } } catch (_: Exception) { }
        }, "satme-boitier-garde").apply { isDaemon = true; start() }
    }

    private fun envoie(b: ByteArray) {
        try { synchronized(verrou) { transport.ecrit(b) } }
        catch (e: Exception) { connecte = false; throw e }
    }

    override fun prochain(attenteMs: Long): BoitierTouches.Evenement? = file.poll(attenteMs, TimeUnit.MILLISECONDS)

    override fun afficher(touche: Int, image: BufferedImage) {
        if (touche !in 0 until description.touchesEcran) return
        val jpeg = ProtocoleMirabox.jpeg(image, ProtocoleMirabox.IMAGE, rotation, miroir)
        val cle = jpeg.contentHashCode()
        synchronized(dernieres) { if (dernieres[touche] == cle) return; dernieres[touche] = cle }
        val k = ordreEcrans[touche]
        ProtocoleMirabox.image(k, jpeg).forEach { envoie(it) }
        envoie(ProtocoleMirabox.rafraichit())
    }

    override fun luminosite(pourcent: Int) = envoie(ProtocoleMirabox.luminosite(pourcent))

    override fun efface(touche: Int?) {
        synchronized(dernieres) {
            if (touche == null) { dernieres.clear(); for (i in 0 until description.touchesEcran) dernieres[i] = NOIR }
            else { if (dernieres[touche] == NOIR) return; dernieres[touche] = NOIR }
        }
        envoie(ProtocoleMirabox.efface(touche?.let { ordreEcrans[it] }))
        envoie(ProtocoleMirabox.rafraichit())
    }

    override fun close() {
        if (ferme) return
        if (connecte) runCatching { ProtocoleMirabox.fermeture().forEach { envoie(it) } }
        ferme = true
        connecte = false
        // The reader may be blocked in read(): the device answers a packet, or the transport closes under it.
        runCatching { transport.close() }
    }
}

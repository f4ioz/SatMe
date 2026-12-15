/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException

/**
 * The HID nodes of Linux (/dev/hidrawN), read and written as plain files: no native library, no helper.
 * Windows will have its own [TransportHid] later (the box is behind [BoitierTouches]).
 */
object HidrawLinux {

    /** One hidraw node of a USB device. */
    data class Noeud(
        val chemin: File,
        val vendeur: Int,
        val produit: Int,
        /** Its report descriptor opens on the vendor-defined page 0xFFA0: the box's own channel (the other one is a boot keyboard). */
        val canalConstructeur: Boolean,
        val nom: String,
    )

    class Refus(message: String) : IOException(message)

    /** The nodes of vendor:product [vendeur]:[produit], the vendor channel first. */
    fun cherche(vendeur: Int, produit: Int, sys: File = File("/sys/class/hidraw"), dev: File = File("/dev")): List<Noeud> {
        val l = sys.listFiles { f -> f.name.startsWith("hidraw") }.orEmpty().mapNotNull { n ->
            val u = runCatching { File(n, "device/uevent").readText() }.getOrNull() ?: return@mapNotNull null
            val id = Regex("HID_ID=[0-9A-Fa-f]+:([0-9A-Fa-f]+):([0-9A-Fa-f]+)").find(u) ?: return@mapNotNull null
            val v = id.groupValues[1].toLong(16).toInt(); val p = id.groupValues[2].toLong(16).toInt()
            if (v != vendeur || p != produit) return@mapNotNull null
            val d = runCatching { File(n, "device/report_descriptor").readBytes() }.getOrDefault(ByteArray(0))
            val constructeur = d.size >= 3 && d[0] == 0x06.toByte() && d[1] == 0xA0.toByte() && d[2] == 0xFF.toByte()
            Noeud(File(dev, n.name), v, p, constructeur, Regex("HID_NAME=(.*)").find(u)?.groupValues?.get(1).orEmpty())
        }
        return l.sortedWith(compareBy({ !it.canalConstructeur }, { it.chemin.name }))
    }

    /** The word the user reads when the node cannot be opened. */
    fun diagnostic(n: Noeud): String? = when {
        !n.chemin.exists() -> "absent"
        !n.chemin.canRead() || !n.chemin.canWrite() -> "droits"
        else -> null
    }

    /** The node as a transport; [Refus] when the rights lack. */
    fun ouvre(n: Noeud): TransportHid {
        val entree: FileInputStream
        val sortie: FileOutputStream
        try {
            entree = FileInputStream(n.chemin)
            try { sortie = FileOutputStream(n.chemin) } catch (e: IOException) { entree.close(); throw e }
        } catch (e: IOException) {
            throw Refus(if (e.message.orEmpty().contains("ermission")) "droits" else e.message ?: "erreur")
        }
        return object : TransportHid {
            @Volatile private var ferme = false
            private val b = ByteArray(ProtocoleMirabox.ENTREE)
            override fun ecrit(rapport: ByteArray) { sortie.write(rapport); sortie.flush() }
            override fun lit(): ByteArray? {
                if (ferme) return null
                return try {
                    val n = entree.read(b)
                    if (n <= 0) null else b.copyOf(n)
                } catch (_: IOException) { null }
            }
            override fun close() { ferme = true; runCatching { sortie.close() }; runCatching { entree.close() } }
        }
    }

    /** The udev rule that lets the `plugdev` group use the box (the owner types it, sudo in his own terminal). */
    fun regleUdev(vendeur: Int = ProtocoleMirabox.VENDEUR, produit: Int = ProtocoleMirabox.PRODUIT): String {
        val v = "%04x".format(vendeur); val p = "%04x".format(produit)
        return "echo 'SUBSYSTEM==\"hidraw\", ATTRS{idVendor}==\"$v\", ATTRS{idProduct}==\"$p\", MODE=\"0660\", GROUP=\"plugdev\"' | " +
            "sudo tee /etc/udev/rules.d/70-satme-boitier.rules && sudo udevadm control --reload && sudo udevadm trigger --subsystem-match=hidraw"
    }
}

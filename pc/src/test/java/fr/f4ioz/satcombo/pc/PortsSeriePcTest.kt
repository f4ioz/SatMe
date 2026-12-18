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
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The ports' identity read from a fake /sys: it follows the adapter, not what was first seen for a path. */
class PortsSeriePcTest {

    private fun sys(): File {
        val r = Files.createTempDirectory("sys").toFile()
        // Two ports of one IC-9700 (CP2102N), as /sys lays them out: tty → port folder → interface → USB device.
        for ((tty, pos, serie) in listOf(Triple("ttyUSB0", "1-10.2.2", "IC-9700 13012155 A"), Triple("ttyUSB1", "1-10.2.3", "IC-9700 13012155 B"))) {
            val dev = File(r, "devices/usb1/$pos").apply { mkdirs() }
            File(dev, "idVendor").writeText("10c4\n")
            File(dev, "idProduct").writeText("ea60\n")
            File(dev, "serial").writeText("$serie\n")
            File(dev, "product").writeText("CP2102N USB to UART Bridge Controller\n")
            val port = File(dev, "$pos:1.0/$tty").apply { mkdirs() }
            val classe = File(r, "class/tty/$tty").apply { mkdirs() }
            Files.createSymbolicLink(File(classe, "device").toPath(), port.toPath())
        }
        return File(r, "class/tty")
    }

    @Test fun identiteLueDansLeSysteme() {
        val racine = sys()
        val a = PortsSeriePc.idSysteme("/dev/ttyUSB0", racine)!!
        assertEquals(0x10c4, a.vid)
        assertEquals(0xea60, a.pid)
        assertEquals("IC-9700 13012155 A", a.serie)
        assertEquals("CP2102N USB to UART Bridge Controller", a.produit)
        assertEquals("IC-9700 13012155 B", PortsSeriePc.idSysteme("/dev/ttyUSB1", racine)!!.serie)
    }

    @Test fun portInconnuDuSysteme() {
        assertNull(PortsSeriePc.idSysteme("/dev/ttyUSB9", sys()))
    }
}

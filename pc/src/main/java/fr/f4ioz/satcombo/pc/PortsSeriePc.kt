/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import com.fazecast.jSerialComm.SerialPort
import fr.f4ioz.satcombo.cat.IdentiteUsb
import fr.f4ioz.satcombo.cat.SerialLink
import fr.f4ioz.satcombo.plateforme.FormatSerie
import fr.f4ioz.satcombo.plateforme.Lignes
import fr.f4ioz.satcombo.plateforme.Parite
import fr.f4ioz.satcombo.plateforme.Ouverture
import fr.f4ioz.satcombo.plateforme.PortSerie
import fr.f4ioz.satcombo.plateforme.PortsSerie
import fr.f4ioz.satcombo.plateforme.portPttRigExpert
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The PC's serial ports (`/dev/ttyUSB0`, `/dev/ttyACM0`, `COM3`…), through
 * jSerialComm.
 *
 * **Nothing is ever opened by itself**: a port opens only when the operator
 * picked it on the page for a rig or a mast. There is no permission to ask
 * on a PC (Linux: the user must be in the `dialout` group).
 *
 * **RTS and DTR low unless the driver asks** ([Lignes]): cleared before the
 * opening, so jSerialComm sets them low as soon as the port is open. On
 * Linux the system itself raises them for a few milliseconds while opening;
 * nothing can be done about that from here — which is why a port is opened
 * only on request, never tried at random.
 */
class PortsSeriePc : PortsSerie {

    /** The ports in a stable order: by path, so the indexes do not move between two lists. */
    private val verrou = Any()
    private var memoire: List<SerialPort> = emptyList()
    private var memoireNs = 0L

    /**
     * One native listing at a time, and not more than one every 1.5 s: the CAT loop, the pages and the masts all ask, and jSerialComm's
     * listing crashed the whole JVM (SIGSEGV in `getCommPortsNative`, 17 Nov. 2026, with a USB adapter coming and going).
     */
    private fun ports(): List<SerialPort> = synchronized(verrou) {
        val t = System.nanoTime()
        if (memoireNs != 0L && t - memoireNs < 1_500_000_000L) return@synchronized memoire
        memoire = enumere().sortedBy { it.systemPortPath }
        memoireNs = System.nanoTime()
        memoire
    }

    // The demonstration lists none: not even the native library loaded.
    override fun liste(): List<PortSerie> = if (ModeDemo.actif) emptyList() else decrit(ports()).map { it.first }

    override fun autorise(p: PortSerie): Boolean = true
    override fun demande(p: PortSerie) {}
    override suspend fun demandeEtAttends(p: PortSerie): Boolean = true

    override suspend fun ouvre(p: PortSerie, baud: Int, lignes: Lignes, deuxArrets: Boolean): Ouverture =
        ouvre(p, baud, lignes, FormatSerie(deuxArrets = deuxArrets))

    override suspend fun ouvre(p: PortSerie, baud: Int, lignes: Lignes, format: FormatSerie): Ouverture = withContext(Dispatchers.IO) {
        if (p.portPttRigExpert()) return@withContext Ouverture(null, "port PTT/CW d'un RigExpert : jamais ouvert")
        // A trial copy beside the station (tests, demos): no serial port at all — opening one raises RTS/DTR.
        if (sansSerie()) return@withContext Ouverture(null, "ports série désactivés pour cette instance (SATME_SANS_SERIE)")
        val port = decrit(ports()).firstOrNull { it.first.cle == p.cle && it.first.port == p.port }?.second
            ?: return@withContext Ouverture(null, "port introuvable : ${p.libelle}")
        // Before opening: jSerialComm applies them as the port opens.
        if (lignes == Lignes.LEVEES) { port.setDTR(); port.setRTS() } else { port.clearDTR(); port.clearRTS() }
        port.setComPortParameters(baud, format.bitsDonnees, if (format.deuxArrets) SerialPort.TWO_STOP_BITS else SerialPort.ONE_STOP_BIT,
            pariteJsc(format.parite))
        port.setFlowControl(SerialPort.FLOW_CONTROL_DISABLED)
        if (!port.openPort()) {
            return@withContext Ouverture(null, "ouverture refusée : ${port.systemPortPath}" +
                if (System.getProperty("os.name").orEmpty().startsWith("Linux")) " (groupe dialout ?)" else "")
        }
        // Once more after the opening, as on the phone: some adapters forget them.
        if (lignes == Lignes.LEVEES) { port.setDTR(); port.setRTS() } else { port.clearDTR(); port.clearRTS() }
        Ouverture(LienPc(port), "")
    }

    companion object {
        /**
         * The ports. On Linux the list comes from `/dev` (ttyUSB*, ttyACM*) and only those devices are described by jSerialComm:
         * its own listing walks every tty and crashed the JVM (SIGSEGV in `jni_ThrowNew`, 17 and 18 Nov. 2026) when a USB adapter went away
         * during the walk. Elsewhere it stays jSerialComm's listing.
         */
        fun enumere(): List<SerialPort> {
            if (!System.getProperty("os.name").orEmpty().startsWith("Linux")) return runCatching { SerialPort.getCommPorts().toList() }.getOrDefault(emptyList())
            val noms = runCatching { java.io.File("/dev").list().orEmpty().filter { it.startsWith("ttyUSB") || it.startsWith("ttyACM") }.sorted() }.getOrDefault(emptyList())
            return noms.mapNotNull { n -> runCatching { SerialPort.getCommPort("/dev/$n") }.getOrNull() }
        }

        /** The ports' paths, for the pages that only list them. */
        fun chemins(): List<String> = enumere().map { it.systemPortPath }.sorted()

        /** jSerialComm's parity constant. */
        fun pariteJsc(p: Parite): Int = when (p) {
            Parite.AUCUNE -> SerialPort.NO_PARITY
            Parite.PAIRE -> SerialPort.EVEN_PARITY
            Parite.IMPAIRE -> SerialPort.ODD_PARITY
            Parite.MARQUE -> SerialPort.MARK_PARITY
            Parite.ESPACE -> SerialPort.SPACE_PARITY
        }

        /** Set by `SATME_SANS_SERIE=1` (environment) or `-Dsatme.sansSerie=true`: this instance never opens a serial port. */
        fun sansSerie(): Boolean = System.getenv("SATME_SANS_SERIE") == "1" || System.getProperty("satme.sansSerie") == "true"

        /** What the system says of a USB serial port: vendor, product, serial number, product name. */
        data class IdSysteme(val vid: Int, val pid: Int, val serie: String?, val produit: String?)

        /**
         * Linux: the port's adapter as /sys tells it now. jSerialComm keeps what it first saw for a path:
         * on 16 Dec. 2026 the IC-9700 was switched off and on, its ports A and B came back as ttyUSB0 and
         * ttyUSB1 — the RigExpert that had been ttyUSB0 was gone — and jSerialComm went on naming ttyUSB1
         * « IC-9700 A » and ttyUSB0 « RigExpert »: the CAT reopened port B, and stayed silent.
         * Null when /sys has nothing (not Linux, not USB): jSerialComm's words then stand.
         */
        fun idSysteme(chemin: String, racine: java.io.File = java.io.File("/sys/class/tty")): IdSysteme? = runCatching {
            val nom = java.io.File(chemin).name
            var d: java.io.File? = java.io.File(racine, "$nom/device").canonicalFile
            // From the port up to the USB device: the first folder that holds idVendor.
            repeat(5) {
                val dd = d ?: return@runCatching null
                val v = java.io.File(dd, "idVendor")
                if (v.isFile) {
                    fun lit(n: String) = java.io.File(dd, n).takeIf { it.isFile }?.readText()?.trim()?.takeIf { it.isNotBlank() }
                    return@runCatching IdSysteme(v.readText().trim().toInt(16), (lit("idProduct") ?: "0").toInt(16), lit("serial"), lit("product"))
                }
                d = dd.parentFile
            }
            null
        }.getOrNull()

        private fun linux() = System.getProperty("os.name").orEmpty().startsWith("Linux")
        private fun idDe(p: SerialPort): IdSysteme? = if (linux()) idSysteme(p.systemPortPath) else null
        private fun serieJsc(p: SerialPort) = runCatching { p.serialNumber }.getOrNull()?.takeIf { it.isNotBlank() && it != "Unknown" }

        /** The port's lasting name: its serial number when it has one, else its path. */
        fun cle(p: SerialPort): String = cle(p, idDe(p))

        private fun cle(p: SerialPort, id: IdSysteme?): String {
            val serie = if (id != null) id.serie else serieJsc(p)
            val vid = id?.vid ?: p.vendorID.coerceAtLeast(0)
            val pid = id?.pid ?: p.productID.coerceAtLeast(0)
            return if (serie != null) IdentiteUsb.cle(serie, vid, pid, p.systemPortPath) else p.systemPortPath
        }

        /**
         * The ports as the drivers count them: by adapter (an IC-9700 shows
         * two ports with one serial number), then port by port within it.
         */
        fun decrit(ports: List<SerialPort>): List<Pair<PortSerie, SerialPort>> {
            val ids = ports.map { idDe(it) }
            val cles = ports.mapIndexed { i, p -> cle(p, ids[i]) }
            val appareils = cles.distinct()
            return ports.mapIndexed { i, p ->
                val id = ids[i]
                val desc = (if (id != null) id.produit else runCatching { p.portDescription }.getOrNull()).orEmpty()
                val c = cles[i]
                val freres = cles.withIndex().filter { it.value == c }.map { it.index }
                PortSerie(index = i, appareil = appareils.indexOf(c), port = freres.indexOf(i), nbPorts = freres.size,
                    libelle = (if (OutilsPc.windows) p.systemPortName else p.systemPortPath) + (if (desc.isNotBlank()) " — $desc" else ""),
                    cle = c, vendorId = id?.vid ?: p.vendorID, produit = desc.ifBlank { null },
                    serie = if (id != null) id.serie else serieJsc(p),
                    chemin = p.systemPortPath) to p
            }
        }
    }
}

/** An open port of the PC, as the drivers see a serial line. */
class LienPc(private val port: SerialPort) : SerialLink {
    override fun write(bytes: ByteArray, timeoutMs: Int): Boolean {
        port.setComPortTimeouts(SerialPort.TIMEOUT_WRITE_BLOCKING, 0, timeoutMs)
        return port.writeBytes(bytes, bytes.size) == bytes.size
    }

    override fun read(buf: ByteArray, timeoutMs: Int): Int {
        port.setComPortTimeouts(SerialPort.TIMEOUT_READ_SEMI_BLOCKING, timeoutMs, 0)
        return port.readBytes(buf, buf.size).coerceAtLeast(0)
    }

    override fun close() { runCatching { port.closePort() } }
}

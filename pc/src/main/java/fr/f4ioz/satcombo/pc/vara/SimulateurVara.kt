/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc.vara

import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList

/**
 * A stand-in for a VARA modem, on this machine only (loopback): its command port and its data port (the next one),
 * speaking as the documents say. It has no radio and no sound: it answers the commands, and [scene] plays a quiet band
 * (a busy channel, CQ frames) with callsigns of the Q series, which belong to nobody. For the tests and the
 * demonstration (`--demo`): nothing is ever keyed by it, its `PTT ON` is only a line the tests send.
 */
class SimulateurVara(
    private val periodeSceneMs: Long = 0L,
    /** The demonstration only: a made-up correspondent answers a call (a greeting, an echo, TM1, one picture). Never in the tests' modules. */
    private val correspondant: Boolean = false,
) : AutoCloseable {
    private val commande: ServerSocket
    private val donnees: ServerSocket
    val port: Int get() = commande.localPort
    /** Every command received, in order. */
    val recues = CopyOnWriteArrayList<String>()
    private val clients = CopyOnWriteArrayList<Socket>()
    private val clientsDonnees = CopyOnWriteArrayList<Socket>()
    /** What the program writes on the data port (what the modem would send to the linked station). */
    @Volatile var surDonnees: ((ByteArray) -> Unit)? = null
    @Volatile private var actif = true
    /** The call sign the program gave (« MYCALL »). */
    @Volatile var indicatif = ""; private set
    /** « LISTEN ON » was received and not taken back. */
    @Volatile var ecoute = false; private set
    /** The made-up modem answers a CONNECT with a link (true) or lets it fail (false). */
    @Volatile var accepteLiaison = true

    init {
        // The data port is the command port + 1: a pair of free neighbours is looked for.
        var paire: Pair<ServerSocket, ServerSocket>? = null
        var essais = 0
        while (paire == null && essais++ < 50) {
            val c = ServerSocket(0, 4, LOCAL)
            val d = runCatching { ServerSocket(c.localPort + 1, 4, LOCAL) }.getOrNull()
            if (d != null) paire = c to d else c.close()
        }
        val (c, d) = paire ?: error("pas de paire de ports libres pour le modem simulé")
        commande = c; donnees = d
        fil("vara-sim-commande") { while (actif) { val s = commande.accept(); clients += s; fil("vara-sim-client") { sert(s) } } }
        fil("vara-sim-donnees") { while (actif) { val s = donnees.accept(); clientsDonnees += s; fil("vara-sim-lit") {
            val b = ByteArray(4096); val flux = s.getInputStream()
            while (true) { val n = flux.read(b); if (n < 0) break; runCatching { surDonnees?.invoke(b.copyOf(n)) }; if (correspondant) runCatching { repondeur(b.copyOf(n)) } }
        } } }
        if (periodeSceneMs > 0) fil("vara-sim-scene") { var n = 0; while (actif) { Thread.sleep(periodeSceneMs); scene(n++) } }
    }

    private fun fil(nom: String, f: () -> Unit) = Thread({ runCatching(f) }, nom).apply { isDaemon = true; start() }

    private fun sert(s: Socket) {
        val flux = s.getInputStream()
        val l = StringBuilder()
        while (actif) {
            val c = flux.read()
            if (c < 0) break
            if (c == 13) { val cmd = l.toString().trim(); l.setLength(0); if (cmd.isNotEmpty()) repond(cmd) } else if (c != 10) l.append(c.toChar())
        }
        clients -= s
    }

    private fun repond(cmd: String) {
        recues += cmd
        val m = cmd.uppercase().split(Regex("\\s+"))
        when {
            cmd.equals("VERSION", true) -> dit("VERSION $VERSION")
            m[0] == "MYCALL" && m.size == 2 -> { indicatif = m[1]; dit("OK") }
            m[0] == "LISTEN" && m.size == 2 && m[1] in setOf("ON", "OFF") -> { ecoute = m[1] == "ON"; dit("OK") }
            m[0] == "CQFRAME" && m.size == 2 -> { dit("PTT ON"); Thread.sleep(30); dit("PTT OFF") }
            m[0] == "CONNECT" && m.size == 3 -> {
                dit("PENDING"); dit("PTT ON")
                if (accepteLiaison) { dit("PTT OFF"); dit("CONNECTED ${m[1]} ${m[2]}"); if (correspondant) bonjour(m[1], m[2]) } else { dit("PTT OFF"); dit("DISCONNECTED") }
            }
            m[0] == "DISCONNECT" && m.size == 1 -> dit("DISCONNECTED")
            m[0] == "ABORT" || m[0] == "CLEANTXBUFFER" -> dit("OK")
            else -> dit("WRONG")
        }
    }

    /** A line from the modem to every client of the command port. */
    fun dit(ligne: String) {
        for (s in clients) runCatching { synchronized(s) { s.getOutputStream().apply { write((ligne + "\r").toByteArray(Charsets.US_ASCII)); flush() } } }
    }

    /** Text « received from the linked station », given to the program on the data port. */
    fun recoitDonnees(o: ByteArray) { for (c in clientsDonnees) runCatching { c.getOutputStream().apply { write(o); flush() } } }

    /** The modem asks to key (what it does before it sends something). The tests send it, never the made-up band. */
    fun pttOn() = dit("PTT ON")
    fun pttOff() = dit("PTT OFF")

    // ------------------------------------------------------------------ the demonstration's made-up correspondent (only with a scene)
    @Volatile private var autre = ""
    @Volatile private var imageEnvoyee = false
    @Volatile private var bonjourDit = false
    private fun direBonjour() { if (!bonjourDit) { bonjourDit = true; recoitDonnees(Tm1.bonjour("demo", "Simulation")) } }
    private var decodeur = Tm1.Decodeur()

    private fun bonjour(moi: String, lui: String) {
        autre = lui; imageEnvoyee = false; bonjourDit = false; decodeur = Tm1.Decodeur()
        fil("vara-sim-bonjour") { Thread.sleep(1_500); dit("SN 7"); dit("BITRATE (4) 900 BPS"); recoitDonnees("Bonjour $moi, ici $lui par QO-100 (correspondant simulé)\r".toByteArray(Charsets.ISO_8859_1)) }
    }

    /** What SatMe sends the made-up correspondent: it answers a line, speaks TM1, checks a file, and sends one picture back. */
    private fun repondeur(b: ByteArray) {
        for (e in decodeur.recoit(b)) when (e) {
            is Tm1.Evenement.Texte -> fil("vara-sim-repond") {
                Thread.sleep(1_200); recoitDonnees("Bien reçu : « ${e.texte.take(80)} ». 73 !\r".toByteArray(Charsets.ISO_8859_1))
                if (!imageEnvoyee) { imageEnvoyee = true; Thread.sleep(800); envoieImage() }
            }
            is Tm1.Evenement.Bonjour -> direBonjour()
            is Tm1.Evenement.Debut -> { recuNom = e.id; recuTaille = e.taille; recuFait = 0 }
            is Tm1.Evenement.Bloc -> { recuFait += e.octets.size; if (e.id == recuNom && recuFait >= recuTaille) recoitDonnees(Tm1.verdict(e.id, true)) }
            else -> Unit
        }
    }
    @Volatile private var recuNom = ""; @Volatile private var recuTaille = 0; @Volatile private var recuFait = 0

    /** A made-up picture (a sky, a dish), as a progressive JPEG, a block every half second: the page shows it sharpening. */
    private fun envoieImage() {
        val img = java.awt.image.BufferedImage(360, 240, java.awt.image.BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.paint = java.awt.GradientPaint(0f, 0f, java.awt.Color(20, 60, 120), 0f, 240f, java.awt.Color(240, 170, 90)); g.fillRect(0, 0, 360, 240)
        g.color = java.awt.Color(230, 230, 235); g.fillOval(110, 70, 150, 150); g.color = java.awt.Color(60, 60, 70); g.fillRect(180, 140, 10, 100)
        g.color = java.awt.Color.WHITE; g.font = java.awt.Font(java.awt.Font.SANS_SERIF, java.awt.Font.BOLD, 22); g.drawString("$autre · QO-100", 14, 30); g.dispose()
        val png = java.io.ByteArrayOutputStream().also { javax.imageio.ImageIO.write(img, "png", it) }.toByteArray()
        val o = jpegProgressif(png, 0.7f) ?: return
        direBonjour()
        val id = "d" + (System.currentTimeMillis() % 100_000)
        recoitDonnees(Tm1.debut(id, o, true, "parabole.jpg"))
        var i = 0
        while (i < o.size && actif) { val n = minOf(Tm1.BLOC, o.size - i); recoitDonnees(Tm1.bloc(id, i, o, i, n)); i += n; Thread.sleep(500) }
    }

    /** One step of the made-up band: a busy channel, a CQ, a signal-to-noise figure, a speed. Nothing keyed. */
    fun scene(n: Int) {
        dit("IAMALIVE")
        when (n % 6) {
            0 -> { dit("BUSY ON"); dit("SN ${-4 + n % 9}") }
            1 -> dit("CQFRAME ${INDICATIFS[n / 6 % INDICATIFS.size]}")
            2 -> { dit("BUSY OFF"); dit("BITRATE (${1 + n % 4}) ${100 + 60 * (n % 5)} BPS") }
            4 -> dit("BUSY ON")
            5 -> dit("BUSY OFF")
        }
    }

    override fun close() {
        actif = false
        for (s in clients + clientsDonnees) runCatching { s.close() }
        for (s in listOf(commande, donnees)) runCatching { s.close() }
    }

    companion object {
        private val LOCAL: InetAddress = InetAddress.getByName("127.0.0.1")
        /** ASCII only, as everything on the command port. */
        const val VERSION = "simulation SatMe (pas un vrai VARA)"
        val INDICATIFS = listOf("QF4AAA", "QD1BBB", "QI2CCC", "QG3DDD")
    }
}

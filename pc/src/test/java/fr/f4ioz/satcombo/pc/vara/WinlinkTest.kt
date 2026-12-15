/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc.vara

import fr.f4ioz.satcombo.plateforme.StockageMemoire
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket

/**
 * Winlink by VARA SAT: the secure login (wl2k-go's published vectors), the proposals' checksum, the message format, and a whole
 * B2F exchange against a made-up gateway — through sockets on this machine, then through the module and its made-up modem.
 * The accounts are made up (« FOOBAR » is the published vector's, Q-series call signs belong to nobody); nothing is keyed.
 */
class WinlinkTest {
    private val dossier = java.nio.file.Files.createTempDirectory("vara-winlink").toFile()
    private val aFermer = ArrayList<AutoCloseable>()
    @After fun nettoie() { aFermer.forEach { runCatching { it.close() } }; dossier.deleteRecursively() }
    private fun attends(msMax: Long = 10_000, c: () -> Boolean): Boolean { val fin = System.currentTimeMillis() + msMax; while (System.currentTimeMillis() < fin) { if (c()) return true; Thread.sleep(20) }; return c() }

    @Test fun `la reponse au defi suit les vecteurs publies`() {
        // wl2k-go, fbb/secure_test.go.
        assertEquals("72768415", B2f.reponseConnexion("23753528", "FOOBAR"))
        assertEquals("95074758", B2f.reponseConnexion("23753528", "FooBar"))
    }

    @Test fun `propositions, somme et reponses`() {
        val l = listOf("FC EM TJKYEIMMHSRB 527 123 0")
        val s = l[0].sumOf { it.code } + 13
        assertEquals((-s) and 0xff, B2f.somme(l))
        assertEquals(B2f.Proposition("TJKYEIMMHSRB", 527, 123), B2f.Proposition.lis(l[0]))
        // F6FBB's example « YLA3350RH »: accepted, later, accepted from 3350, refused, held (later).
        assertEquals(listOf('+' to 0, '=' to 0, '+' to 3350, '-' to 0, '=' to 0), B2f.reponses("FS YLA3350RH"))
        assertEquals(listOf('+' to 0, '-' to 0, '=' to 0), B2f.reponses("FS +-="))
    }

    @Test fun `un message B2F s ecrit et se relit, piece jointe comprise`() {
        val m = MessageWinlink.nouveau("QF4AAA", listOf("QD1BBB", "SMTP:essai@example.org"), "Essai d'été", "ligne 1\nligne 2", listOf("note.txt" to "pièce".toByteArray(Charsets.ISO_8859_1)), 1_765_000_000_000L)
        assertEquals(12, m.mid.length)
        val t = String(m.octets(), Charsets.ISO_8859_1)
        assertTrue(t.startsWith("Mid: ${m.mid}\r\n")); assertTrue(t.contains("Body: 16\r\n")); assertTrue(t.contains("File: 5 note.txt\r\n")); assertTrue(t.contains("To: SMTP:essai@example.org\r\n"))
        assertTrue(t.contains("Date: 2025/12/06 05:46\r\n"))
        assertTrue(t.contains("\r\n\r\nligne 1\r\nligne 2\r\npièce\r\n"))
        val r = MessageWinlink.lis(m.octets())
        assertEquals(m.mid, r.mid); assertEquals("QF4AAA", r.de); assertEquals(listOf("QD1BBB", "SMTP:essai@example.org"), r.a); assertEquals("Essai d'été", r.sujet)
        assertEquals("ligne 1\r\nligne 2", r.texte); assertEquals("note.txt", r.fichiers.single().first); assertArrayEquals("pièce".toByteArray(Charsets.ISO_8859_1), r.fichiers.single().second)
        // Framed and read back (several STX blocks, the checksum checked).
        val c = Lzhuf.compresse(m.octets() + ByteArray(400) { (it * 7).toByte() })
        val (titre, b) = B2f.litCadre(Lecteur(B2f.cadre("Essai", c).inputStream()))
        assertEquals("Essai", titre); assertArrayEquals(c, b)
        val abime = B2f.cadre("Essai", c).also { it[it.size - 1] = (it[it.size - 1] + 1).toByte() }
        assertNotNull(runCatching { B2f.litCadre(Lecteur(abime.inputStream())) }.exceptionOrNull())
    }

    /** A made-up Winlink gateway (the master side of B2F), after the same sources; [mdp] is its made-up account's password. */
    class FaussePasserelle(private val mdp: String, private val aLivrer: List<MessageWinlink>, private val defi: String = "23753528") {
        val recus = java.util.concurrent.CopyOnWriteArrayList<MessageWinlink>()
        val lignes = java.util.concurrent.CopyOnWriteArrayList<String>()
        @Volatile var fini = false
        @Volatile var erreur: String? = null

        fun sert(entree: InputStream, sortie: OutputStream) {
            try { dialogue(Lecteur(entree), sortie) } catch (e: Exception) { erreur = e.message ?: e.toString() } finally { fini = true }
        }

        private fun dialogue(e: Lecteur, s: OutputStream) {
            fun dit(l: String) { s.write((l + "\r").toByteArray(Charsets.ISO_8859_1)); s.flush() }
            fun lit() = e.ligne().also { lignes += it }
            dit("*** MTD Stats Total connects = 1"); dit("[WL2K-5.0-B2FWIHJM$]"); dit(";PQ: $defi"); dit("CMS via QG0RMS >")
            var pr = ""; var sid = ""
            while (true) { val l = lit(); if (l.startsWith(";PR:")) pr = l.substring(4).trim(); if (l.startsWith("[")) sid = l; if (l.startsWith("; ")) break }
            require(sid.endsWith("-B2FHM$]")) { "SID du client : $sid" }
            if (pr != B2f.reponseConnexion(defi, mdp)) { dit("*** Secure login failed - account password does not match. - Disconnecting"); return }
            var file = ArrayDeque(aLivrer); var clientFini = false
            while (true) {
                // The client's turn.
                val props = ArrayList<String>()
                while (true) {
                    val l = lit()
                    if (l == "FQ") return
                    if (l == "FF") { clientFini = true; break }
                    if (l.startsWith("FC")) props += l
                    if (l.startsWith("F>")) {
                        require(l.substring(2).trim().toInt(16) == B2f.somme(props)) { "somme fausse" }
                        dit("FS " + "+".repeat(props.size))
                        repeat(props.size) { recus += MessageWinlink.lis(Lzhuf.decompresse(B2f.litCadre(e).second)) }
                        clientFini = false; break
                    }
                }
                // Its own turn.
                if (file.isEmpty()) { if (clientFini) { dit("FQ"); return }; dit("FF"); continue }
                val bloc = file.toList(); file = ArrayDeque()
                val c = bloc.map { Lzhuf.compresse(it.octets()) }
                val l = bloc.mapIndexed { i, m -> B2f.Proposition(m.mid, m.octets().size, c[i].size).ligne() }
                l.forEach { dit(it) }; dit("F> %02X".format(B2f.somme(l)))
                var fs: String
                do { fs = lit() } while (fs.startsWith(";"))
                B2f.reponses(fs).forEachIndexed { i, r -> if (r.first == '+') { s.write(B2f.cadre(bloc[i].sujet, c[i])); s.flush() } }
            }
        }
    }

    private fun paire(): Pair<Socket, Socket> {
        val ss = ServerSocket(0, 1, InetAddress.getLoopbackAddress()); aFermer += ss
        val a = Socket(InetAddress.getLoopbackAddress(), ss.localPort); val b = ss.accept()
        aFermer += a; aFermer += b; a.soTimeout = 10_000; b.soTimeout = 10_000
        return a to b
    }

    private val sienne = MessageWinlink.nouveau("QG0RMS", listOf("QF4AAA"), "Bienvenue", "Un message de la passerelle.", emptyList(), 1_765_000_000_000L)

    @Test fun `un echange B2F complet contre une fausse passerelle`() {
        val (client, serveur) = paire()
        val gw = FaussePasserelle("motdepasse-essai", listOf(sienne))
        Thread { gw.sert(serveur.getInputStream(), serveur.getOutputStream()) }.start()
        val miens = (1..6).map { MessageWinlink.nouveau("QF4AAA", listOf("QD1BBB"), "Essai $it", "texte $it ".repeat(it * 30), emptyList(), 1_765_000_000_000L + it) }
        val recus = ArrayList<MessageWinlink>(); val envoyes = ArrayList<String>(); val journal = ArrayList<String>()
        val r = SessionB2f("QF4AAA", "QG0RMS", { "motdepasse-essai" }, client.getInputStream(), client.getOutputStream(), miens, { false }, { recus += it }, { envoyes += it }, { journal += it }).deroule()
        assertNull(r)
        assertTrue(attends { gw.fini }); assertNull(gw.erreur)
        // Six messages proposed in two blocks (five at most each), all received whole; the gateway's message received.
        assertEquals(miens.map { it.mid }, gw.recus.map { it.mid }); assertEquals(miens.map { it.texte }, gw.recus.map { it.texte })
        assertEquals(miens.map { it.mid }, envoyes)
        assertEquals(2, gw.lignes.count { it.startsWith("F>") })
        assertEquals(listOf(sienne.mid), recus.map { it.mid }); assertEquals("Un message de la passerelle.", recus.single().texte)
        // The handshake as wl2k-go orders it; the password never written, only the answer (shown as stars in the journal).
        assertEquals(";FW: QF4AAA", gw.lignes[0]); assertTrue(gw.lignes[1].startsWith("[SatMe-")); assertTrue(gw.lignes[2].startsWith(";PR: "))
        assertTrue(gw.lignes.none { it.contains("motdepasse") }); assertTrue(journal.none { it.contains("motdepasse") })
        assertTrue(journal.contains("→ ;PR: ********")); assertFalse(journal.any { it.contains(B2f.reponseConnexion("23753528", "motdepasse-essai")) })
        assertEquals("FQ", gw.lignes.last())
    }

    @Test fun `un mauvais mot de passe est dit, rien n est envoye`() {
        val (client, serveur) = paire()
        val gw = FaussePasserelle("le-bon", emptyList())
        Thread { gw.sert(serveur.getInputStream(), serveur.getOutputStream()); serveur.close() }.start()
        val envoyes = ArrayList<String>()
        val r = SessionB2f("QF4AAA", "QG0RMS", { "le-mauvais" }, client.getInputStream(), client.getOutputStream(),
            listOf(sienne), { false }, { }, { envoyes += it }, { }).deroule()
        assertNotNull(r); assertTrue(r, r!!.contains("Secure login failed"))
        assertTrue(envoyes.isEmpty())
        // No password at all: nothing is answered.
        val (c2, s2) = paire()
        Thread { FaussePasserelle("x", emptyList()).sert(s2.getInputStream(), s2.getOutputStream()); s2.close() }.start()
        assertTrue(SessionB2f("QF4AAA", "QG0RMS", { null }, c2.getInputStream(), c2.getOutputStream(), emptyList(), { false }, { }, { }, { }).deroule()!!.contains("mot de passe"))
    }

    // ------------------------------------------------------------------ through the module, its made-up modem and its session

    @Test fun `la releve Winlink est une session ouverte par un clic, puis tout se referme`() {
        val v = VaraSatPc(File(dossier, "v"), StockageMemoire(), { "QF4AAA" }, null, SystemeSimule(true), SonMuetVara(), simule = { true },
            chaine = ChaineFacticeVara(), winlink = File(dossier, "v/vara-sat/winlink"))
        aFermer += AutoCloseable { v.arrete() }
        assertNull(v.demarre()); assertTrue(attends { v.lien?.ouvert == true })
        // No password kept: no session.
        assertTrue(v.connecteWinlink("QG0RMS", false, "", false)!!.contains("mot de passe"))
        assertFalse(v.sessionOuverte)
        // The password is given in the body, kept, never given back.
        v.sert("/api/vara/winlink/compte", "POST", emptyMap()) { "mdp=motdepasse-essai".toByteArray() }.let { assertTrue(it.toString(), it.getBoolean("ok")) }
        assertFalse(v.json().toString().contains("motdepasse"))
        assertTrue(v.json().getJSONObject("winlink").getBoolean("mdpEnregistre"))
        assertTrue(v.sert("/api/vara/winlink/passerelle", "POST", mapOf("indicatif" to "qg0rms", "khz" to "10489750")).getBoolean("ok"))
        // A message written, put in « out ».
        val corps = org.json.JSONObject().put("a", "QD1BBB, essai@example.org").put("sujet", "Par satellite").put("texte", "Bonjour par QO-100")
            .put("piece", org.json.JSONObject().put("nom", "a.txt").put("b64", java.util.Base64.getEncoder().encodeToString("abc".toByteArray())))
        assertTrue(v.sert("/api/vara/winlink/depose", "POST", emptyMap()) { corps.toString().toByteArray() }.getBoolean("ok"))
        assertEquals(1, v.courrier.messages("out").size)
        // The made-up gateway behind the made-up modem: what the module writes to the data port reaches it, its answers come back.
        val gw = FaussePasserelle("motdepasse-essai", listOf(sienne))
        val versGw = FluxB2f(); val sim = v.simulateur!!
        sim.surDonnees = { versGw.recoit(it, it.size) }
        val deGw = object : OutputStream() {
            val t = java.io.ByteArrayOutputStream()
            override fun write(b: Int) { t.write(b) }
            override fun flush() { val o = t.toByteArray(); t.reset(); if (o.isNotEmpty()) sim.recoitDonnees(o) }
        }
        Thread { if (attends { v.b2fEnCours }) gw.sert(versGw, deGw) }.start()
        // The click (the route the page calls): the session opens, the modem calls the gateway it was given.
        v.sert("/api/vara/winlink/connecte", "POST", emptyMap()).let { assertTrue(it.toString(), it.getBoolean("ok")) }
        assertTrue(attends(20_000) { gw.fini }); assertNull(gw.erreur)
        assertTrue(attends { !v.b2fEnCours })
        // Received kept in « in », sent moved to « sent »; the exchange hung up and the session closed.
        assertEquals(listOf(sienne.mid), v.courrier.messages("in").map { it.mid })
        assertTrue(v.courrier.messages("out").isEmpty()); assertEquals(1, v.courrier.messages("sent").size)
        assertEquals("Par satellite", gw.recus.single().sujet); assertEquals(listOf("QD1BBB", "SMTP:essai@example.org"), gw.recus.single().a)
        assertEquals("a.txt", gw.recus.single().fichiers.single().first)
        assertTrue(attends { !v.sessionOuverte })
        assertTrue(v.lien!!.lignes().contains("→ CONNECT QF4AAA QG0RMS")); assertTrue(v.lien!!.lignes().contains("→ DISCONNECT"))
        // The password is nowhere: not in the page's data, nor in the modem's journal.
        assertFalse(v.json().toString().contains("motdepasse")); assertFalse(v.lien!!.lignes().any { it.contains("motdepasse") })
        // Forgotten on request.
        assertTrue(v.sert("/api/vara/winlink/oublie", "POST", emptyMap()).getBoolean("ok"))
        assertFalse(v.courrier.mdpEnregistre)
    }
}

/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc.vara

import fr.f4ioz.satcombo.pc.DiffusionSon
import fr.f4ioz.satcombo.plateforme.StockageMemoire
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File

/** VARA SAT, lot 1: the installation, the command port, the sound copied to the modem, chat in reading; all against made-up machines. */
class VaraSatPcTest {

    private val dossier = java.nio.file.Files.createTempDirectory("vara-test").toFile()
    private val aFermer = ArrayList<AutoCloseable>()
    @After fun nettoie() { aFermer.forEach { runCatching { it.close() } }; dossier.deleteRecursively() }

    /** A made-up sound server: its cards, and what was played on the receiver's card. */
    private class SonFactice : ServeurSon {
        val cartes = HashSet<String>(); val commandes = ArrayList<List<String>>(); val joue = ByteArrayOutputStream()
        override fun pactl(vararg a: String): String? {
            commandes += a.toList()
            if (a.toList().take(3) == listOf("list", "short", "sinks")) return cartes.joinToString("\n") { "1\t$it\tmodule-null-sink.c\ts16le 1ch 48000Hz\tIDLE" }
            if (a[0] == "load-module") { cartes += a.first { it.startsWith("sink_name=") }.substringAfter("="); return "7\n" }
            return ""
        }
        override fun lecteur(carte: String, debit: Int): Pair<java.io.OutputStream?, String> = joue to ""
        override fun arreteLecteur() {}
        override fun capture(carte: String, recoit: (ShortArray, Int, Int) -> Unit): Pair<(() -> Unit)?, String> = ({ }) to ""
    }

    private fun attends(msMax: Long = 8_000, c: () -> Boolean): Boolean { val fin = System.currentTimeMillis() + msMax; while (System.currentTimeMillis() < fin) { if (c()) return true; Thread.sleep(25) }; return c() }

    // ------------------------------------------------------------------ the installer's archive

    @Test fun `l archive de VARA SAT n est pas celle des autres modems`() {
        assertTrue(InstallVara.estArchive("VARA SAT v4.4.5  setup.zip"))
        assertTrue(InstallVara.estArchive("VARA_SAT_v4.4.5_setup.zip"))
        for (n in listOf("VARA HF v4.9.3 setup.zip", "VARA FM v4.4.3 setup.zip", "VARA Chat v1.4.3   setup.zip", "VARA Terminal v1.2.2   setup.zip", "VARA SAT v4.4.5.txt", "satellite setup.zip"))
            assertFalse(n, InstallVara.estArchive(n))
    }

    // ------------------------------------------------------------------ the installation, simulated

    @Test fun `l assistant d installation va de Wine au modem pret`() {
        val sys = SystemeSimule(paquets = false)
        val dl = File("/telechargements")
        val i = InstallVara(File(dossier, "vara"), sys, telechargements = listOf(dl))
        assertEquals("paquets", i.etape())
        assertTrue(i.manquants().containsAll(listOf("wine", "winetricks", "cabextract")))
        assertTrue(i.prepare()!!.contains("commande"))
        assertTrue(i.json().getString("commande").startsWith("sudo "))
        // The operator runs the command: Wine is there.
        sys.paquets = true
        assertEquals("prefixe", i.etape())
        assertNull(i.prepare())
        assertTrue(attends { i.tache == null && i.prefixePret() })
        // The folder is made before wineboot (Wine does not make a prefix's parents), then the components, in a low priority.
        assertEquals(File(dossier, "vara").path, sys.dossiers.first())
        val cmds = sys.lancees.map { it.first.filter { c -> c != "nice" && c != "-n" && c != "19" } }
        assertEquals(listOf("wineboot", "-u"), cmds[0])
        assertEquals(listOf("winetricks", "-q", "vb6run", "pdh_nt4", "comdlg32ocx", "win7"), cmds[1])
        assertTrue(sys.lancees.all { it.second["WINEPREFIX"] == i.prefixe.absolutePath && it.second["WINEARCH"] == "win32" })
        // No archive yet: the operator's to download.
        assertEquals("installateur", i.etape())
        assertTrue(i.prepare()!!.contains("introuvable"))
        sys.fichiers += File(dl, "VARA SAT v4.4.5  setup.zip").path
        sys.fichiers += File(dl, "VARA HF v4.9.3 setup.zip").path
        assertEquals("modem", i.etape())
        assertEquals("VARA SAT v4.4.5  setup.zip", i.archive()!!.name)
        assertNull(i.prepare())
        assertTrue(attends { i.tache == null && i.programme() != null })
        assertEquals("pret", i.etape())
        assertTrue(sys.lancees.any { it.first.contains("/SILENT") })
        // The modem starts on the virtual cards, and the sound ini is written for Wine's PulseAudio driver.
        assertNull(i.lance(PontSonVara.ENTREE, PontSonVara.TX))
        val demarre = sys.lancees.last()
        assertEquals(PontSonVara.ENTREE, demarre.second["PULSE_SOURCE"]); assertEquals(PontSonVara.TX, demarre.second["PULSE_SINK"])
        assertTrue(i.enMarche())
        assertTrue(sys.fichiers.any { it.endsWith("VARASAT.ini") })
        i.arrete()
        assertFalse(i.enMarche())
    }

    // ------------------------------------------------------------------ the command port

    @Test fun `le port de commande ne recoit que des commandes de reception`() {
        val m = SimulateurVara().also { aFermer += it }
        val l = LienVara("127.0.0.1", m.port, "F4IOZ")
        assertNull(l.ouvre())
        assertTrue(attends { m.recues.size >= 3 })
        assertEquals(listOf("LISTEN OFF", "VERSION", "MYCALL F4IOZ"), m.recues.take(3))
        assertTrue(attends { l.version.isNotEmpty() })
        for (c in listOf("CONNECT F4IOZ F5ABC", "CQFRAME F4IOZ", "LISTEN ON", "DISCONNECT", "ABORT", "PTT ON", "TUNE", "BW2300"))
            assertTrue(c, l.envoie(c)!!.contains("refusée"))
        // The emission commands are a different door, with a shape check.
        assertNotNull(l.envoieEmission("PTT ON")); assertNotNull(l.envoieEmission("CONNECT F4IOZ"))
        Thread.sleep(150)
        assertEquals(3, m.recues.size)
        l.ferme()
    }

    @Test fun `ce que le modem annonce est lu`() {
        val m = SimulateurVara().also { aFermer += it }
        val l = LienVara("127.0.0.1", m.port, "F4IOZ")
        val cq = java.util.concurrent.CopyOnWriteArrayList<String>(); val texte = StringBuffer(); val liaisons = java.util.concurrent.CopyOnWriteArrayList<String?>()
        l.surCq = { cq += it }; l.surTexte = { texte.append(it) }; l.surLiaison = { liaisons += it?.source }
        assertNull(l.ouvre())
        m.dit("BUSY ON"); m.dit("SN 6.5"); m.dit("BITRATE (3) 321 BPS"); m.dit("BUFFER 12"); m.dit("CQFRAME QF4AAA 2300")
        assertTrue(attends { l.occupe && l.sn == 6.5 && l.debit?.bps == 321 && l.tampon == 12 })
        assertEquals(3, l.debit?.niveau)
        // The CQ frame comes after the others on the reader thread: waited for, not read at once (a race seen 07/12).
        assertTrue(attends { cq.isNotEmpty() })
        assertEquals(listOf("QF4AAA"), cq.toList())
        m.dit("CONNECTED QF4AAA F4IOZ")
        assertTrue(attends { l.liaison != null })
        assertEquals("QF4AAA", l.liaison!!.source)
        m.recoitDonnees("bonjour F4IOZ\r\n".toByteArray())
        assertTrue(attends { texte.contains("bonjour") })
        m.dit("DISCONNECTED")
        assertTrue(attends { l.liaison == null && liaisons.last() == null })
        l.ferme()
    }

    @Test fun `les lignes du modem sont comprises`() {
        assertEquals(MessageVara.Connecte("AA1BB", "CC2DD"), MessageVara.lis("CONNECTED AA1BB CC2DD"))
        assertEquals(MessageVara.Connecte("AA1BB", "CC2DD"), MessageVara.lis("CONNECTED AA1BB CC2DD 2300"))
        assertEquals(MessageVara.Ptt(true), MessageVara.lis("PTT ON"))
        assertEquals(MessageVara.Sn(-3.5), MessageVara.lis("SN -3,5"))
        assertEquals(MessageVara.Debit(2, 122), MessageVara.lis("BITRATE (2) 122 BPS"))
        assertEquals(MessageVara.EnAttente(true), MessageVara.lis("PENDING"))
        assertTrue(MessageVara.lis("SURPRISE") is MessageVara.Autre)
    }

    // ------------------------------------------------------------------ the module: start, sound, chat, no PTT

    private fun module(son: SonFactice = SonFactice(), diffusion: DiffusionSon? = DiffusionSon()): Triple<VaraSatPc, SonFactice, DiffusionSon?> {
        val v = VaraSatPc(File(dossier, "vara"), StockageMemoire(), { "F4IOZ" }, diffusion, SystemeSimule(true), son, simule = { true })
        aFermer += AutoCloseable { v.arrete() }
        return Triple(v, son, diffusion)
    }

    @Test fun `le modem simule demarre et la recopie audio va a la carte virtuelle de reception`() {
        val (v, son, diffusion) = module()
        assertNull(v.demarre())
        assertTrue(attends { v.lien?.ouvert == true })
        assertTrue(son.cartes.containsAll(listOf(PontSonVara.RX, PontSonVara.TX)))
        // The receiver's sound (the SDR's) is copied, at half scale; the other source's is not.
        val pcm = ShortArray(100) { 10_000 }
        diffusion!!.ajoute("sdr", pcm, 100, 22_050)
        assertTrue(attends { son.joue.size() >= 200 })
        val o = son.joue.toByteArray()
        assertEquals(5_000, (o[0].toInt() and 0xFF) or (o[1].toInt() shl 8))
        val avant = son.joue.size()
        diffusion.ajoute("carte", pcm, 100, 48_000)
        Thread.sleep(200)
        assertEquals(avant, son.joue.size())
        // The operator chooses the rig's card: now that one is copied.
        v.source = "carte"
        diffusion.ajoute("carte", pcm, 100, 48_000)
        assertTrue(attends { son.joue.size() > avant })
        // The made-up band: the card shows BUSY, a CQ; the chat reads what the data port brings.
        assertTrue(attends { v.json().getJSONArray("entendus").length() > 0 })
        "salut de QF4AAA\r\n".toByteArray().let { b -> v.lien!!.surOctets?.invoke(b, b.size) }
        assertTrue(v.json().getJSONArray("chat").getJSONObject(0).getString("texte").contains("salut"))
        // Without a transmit chain there is no emission at all, and no session can be opened.
        assertFalse(v.json().getJSONObject("emission").getBoolean("disponible"))
        assertTrue(v.ouvreSession("cq", "", false, "", false)!!.contains("pas de chaîne"))
    }

    @Test fun `aucune route ne declenche de PTT et un PTT du modem n est suivi de rien`() {
        val (v, _, _) = module()
        assertNull(v.demarre())
        assertTrue(attends { v.lien?.ouvert == true })
        val sim = v.lien!!.port
        // Every route, as a POST with plausible arguments: none of them can make the modem transmit.
        for (r in VaraSatPc.ROUTES) if (r != "/api/vara/demarre" && r != "/api/vara/arrete") v.sert(r, "POST", mapOf("v" to "sdr", "chemin" to "/rien.zip"))
        // The session routes with no transmit chain here: refused. Unknown routes: refused.
        for (r in VaraSatPc.ROUTES_EMISSION) assertFalse(r, v.sert(r, "POST", mapOf("mode" to "cq")).getBoolean("ok"))
        v.sert("/api/vara/emission", "POST", emptyMap()); v.sert("/api/vara/ptt", "POST", mapOf("on" to "1")); v.sert("/api/vara/connecte", "POST", mapOf("appel" to "F5ABC"))
        v.sert("/api/vara", "GET", emptyMap())
        // The modem asks to key: noted, refused, and nothing else is asked of it.
        v.lien!!.recoit("PTT ON")
        assertTrue(attends { v.json().getJSONArray("entendus").toString().contains("PTT") })
        val permis = setOf("LISTEN OFF", "VERSION", "MYCALL F4IOZ", "ABORT")
        Thread.sleep(200)
        assertTrue(v.lien!!.lignes().filter { it.startsWith("→") }.map { it.removePrefix("→ ") }.all { it in permis })
        assertTrue(sim > 0)
        // The routes that do not open a session never transmit: no emission word in them (STOP stops).
        assertTrue(VaraSatPc.ROUTES.none { Regex("ptt|emission|connecte|cq|balise|accepte|ouvre|prolonge", RegexOption.IGNORE_CASE).containsMatchIn(it) })
    }

    @Test fun `le module refuse sans indicatif ni installation`() {
        val v = VaraSatPc(File(dossier, "v2"), StockageMemoire(), { "" }, null, SystemeSimule(true), SonFactice(), simule = { false })
        assertTrue(v.demarre()!!.contains("indicatif"))
        val w = VaraSatPc(File(dossier, "v3"), StockageMemoire(), { "F4IOZ" }, null, SystemeSimule(true), SonFactice(), simule = { false })
        assertTrue(w.demarre()!!.contains("pas installé"))
        assertTrue(w.choisisArchive("/n/importe/quoi.zip")!!.contains("pas l'archive"))
    }
}

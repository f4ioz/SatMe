package fr.f4ioz.satcombo

import fr.f4ioz.satcombo.rotor.RotctldRotor
import fr.f4ioz.satcombo.rotor.SatCsn
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ServerSocket
import java.util.Collections

/** The S.A.T. (CSN Technologies): its `/track` read, and its rotor port against a fake that only knows P and p. */
class SatCsnTest {
    private val SUIT = """{"mode":1,"time":1794000000,"az":123.4,"el":45.6,"flipped":1,"rotEnable":-1,"continuous":-1,"msg":"Tracking","popup":"","satName":"RS-44","satAZ":120.1,"satEL":40.2,"ttaos":0,"ttlos":412}"""
    private val REPOS = """{"mode":0,"time":1794000000,"az":180,"el":90.5,"rotEnable":1,"msg":""}"""

    @Test fun `le suivi interne du boitier se lit dans son etat`() {
        val e = SatCsn.lis(SUIT)!!
        assertTrue(e.suitSeul); assertEquals(123.4, e.az!!, 0.01); assertEquals("RS-44", e.satNom); assertEquals(412, e.dansLosS)
        assertEquals(true, e.rotorActif); assertEquals(false, e.continu); assertEquals("Tracking", e.message)
        val r = SatCsn.lis(REPOS)!!
        assertFalse(r.suitSeul); assertEquals(false, r.rotorActif); assertNull(r.satAz)
        assertNull(SatCsn.lis("pas du json")); assertNull(SatCsn.lis("""{"autre":1}"""))
    }

    @Test fun `SatMe ne commande pas le mat tant que le boitier suit seul`() {
        assertNotNull(SatCsn.conflit(SatCsn.lis(SUIT), 1_000))
        assertTrue(SatCsn.conflit(SatCsn.lis(SUIT), 1_000)!!.contains("RS-44"))
        assertNull(SatCsn.conflit(SatCsn.lis(REPOS), 1_000))
        // An old state, or none, is no reason to hold back.
        assertNull(SatCsn.conflit(SatCsn.lis(SUIT), 60_000)); assertNull(SatCsn.conflit(null, 0))
    }

    /** A fake S.A.T. Hamlib port: `P az el` is accepted without a word (as a simple server may), `p` answers two lines, anything else is an error. */
    private class FauxSat(private val reponseP: Boolean = false) {
        private val server = ServerSocket(0)
        val port: Int get() = server.localPort
        val recu: MutableList<String> = Collections.synchronizedList(ArrayList())
        @Volatile var az = 200.0; @Volatile var el = 30.0
        fun demarre() { Thread { runCatching {
            val s = server.accept(); val r = s.getInputStream().bufferedReader(Charsets.US_ASCII); val w = s.getOutputStream().writer(Charsets.US_ASCII)
            while (true) {
                val l = r.readLine() ?: break; recu += l
                val t = l.trim()
                when {
                    t.startsWith("P ") -> { val p = t.split(' '); az = p[1].toDouble(); el = p[2].toDouble(); if (reponseP) w.write("RPRT 0\n") }
                    t == "p" -> w.write("%.2f\n%.2f\n".format(java.util.Locale.US, az, el))
                    else -> w.write("RPRT -1\n")
                }
                w.flush()
            }
        } }.also { it.isDaemon = true }.start() }
        fun arrete() { runCatching { server.close() } }
    }

    @Test fun `un S A T prend P et p, sans reponse au P, et le stop n'envoie jamais S`() = runBlocking {
        val f = FauxSat(); f.demarre()
        val d = RotctldRotor(sat = true)
        assertTrue(d.open("127.0.0.1", f.port))
        assertTrue("un P sans RPRT est accepté", d.moveTo(123.0, 45.0))
        assertEquals(123.0, f.az, 0.01)
        val p = d.readPosition()!!
        assertEquals(123.0, p.azDeg, 0.01); assertEquals(45.0, p.elDeg, 0.01)
        // The stop: the mast is aimed where it stands, no « S ».
        f.az = 130.0; f.el = 50.0
        assertTrue(d.stop())
        assertTrue("jamais de S : ${f.recu}", f.recu.none { it.trim() == "S" })
        assertEquals(130.0, f.az, 0.01)
        d.close(); f.arrete()
    }

    @Test fun `un rapport d'erreur au P est un refus`() = runBlocking {
        // A fake that refuses every move: P → RPRT -1.
        val s = ServerSocket(0)
        Thread { runCatching { val c = s.accept(); val r = c.getInputStream().bufferedReader(); val w = c.getOutputStream().writer()
            while (true) { r.readLine() ?: break; w.write("RPRT -1\n"); w.flush() } } }.also { it.isDaemon = true }.start()
        val d = RotctldRotor(sat = true)
        assertTrue(d.open("127.0.0.1", s.localPort))
        assertFalse(d.moveTo(10.0, 10.0))
        d.close(); s.close()
    }

    @Test fun `la garde empeche tout mouvement quand le boitier suit seul`() = runBlocking {
        val f = FauxSat(); f.demarre()
        var raison: String? = "le S.A.T. suit déjà RS-44"
        val d = RotctldRotor(sat = true, garde = { raison })
        assertTrue(d.open("127.0.0.1", f.port))
        assertFalse(d.moveTo(50.0, 20.0))
        assertTrue("rien n'est parti : ${f.recu}", f.recu.none { it.startsWith("P ") })
        raison = null
        assertTrue(d.moveTo(50.0, 20.0)); assertEquals(50.0, f.az, 0.01)
        d.close(); f.arrete()
    }
}

package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.led.ContexteLed
import fr.f4ioz.satcombo.led.Yeelight
import fr.f4ioz.satcombo.plateforme.StockageMemoire
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList

/** A pretend strip on 127.0.0.1: answers the Yeelight commands, sends a notification now and then, and keeps what it was asked. */
private class FausseBande : AutoCloseable {
    val serveur = ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"))
    val recus = CopyOnWriteArrayList<Pair<Long, String>>()
    @Volatile var connexions = 0
    @Volatile var etat = listOf("on", "40", "255", "4000", "2", "0", "0")
    private val clients = CopyOnWriteArrayList<Socket>()
    val adresse get() = "127.0.0.1:" + serveur.localPort

    init {
        kotlin.concurrent.thread(isDaemon = true) {
            while (!serveur.isClosed) {
                val c = try { serveur.accept() } catch (e: Exception) { break }
                connexions++; clients += c
                kotlin.concurrent.thread(isDaemon = true) {
                    runCatching {
                        val r = c.getInputStream().bufferedReader(); val w = c.getOutputStream()
                        while (true) {
                            val l = r.readLine() ?: break
                            val o = JSONObject(l); val m = o.getString("method"); recus += System.currentTimeMillis() to m + " " + o.getJSONArray("params")
                            w.write("""{"method":"props","params":{"power":"on"}}""".plus("\r\n").toByteArray())
                            val rep = if (m == "get_prop") JSONObject().put("id", o.getInt("id")).put("result", JSONArray(etat)) else JSONObject().put("id", o.getInt("id")).put("result", JSONArray(listOf("ok")))
                            w.write((rep.toString() + "\r\n").toByteArray()); w.flush()
                        }
                    }
                }
            }
        }
    }
    fun coupeLesLiaisons() { clients.forEach { runCatching { it.close() } }; clients.clear() }
    override fun close() { runCatching { serveur.close() }; coupeLesLiaisons() }
}

class BandeYeelightPcTest {
    private val ouverts = ArrayList<AutoCloseable>()
    @After fun ferme() { ouverts.forEach { runCatching { it.close() } } }
    private fun bande(f: FausseBande, st: StockageMemoire = StockageMemoire(), demo: Boolean = false, ctx: () -> ContexteLed): BandeYeelightPc { ouverts += f; return BandeYeelightPc(st, ctx, { demo }) }
    private fun attends(ms: Long = 8_000, cond: () -> Boolean): Boolean { val fin = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < fin) { if (cond()) return true; Thread.sleep(50) }; return cond() }
    private fun boucle(b: BandeYeelightPc, ms: Long, cond: () -> Boolean = { false }) = attends(ms) { b.tour(); cond() }

    @Test fun `tout est decoche et sans adresse a l'origine et rien ne part`() {
        val f = FausseBande(); val b = bande(f) { ContexteLed(System.currentTimeMillis(), emission = true) }
        assertFalse(b.actif); assertEquals("", b.adresse); assertFalse(b.options().emission || b.options().passage || b.options().compte || b.options().appel || b.options().nouveau)
        b.adresse = f.adresse; boucle(b, 1_500); assertEquals(0, f.connexions)   // address but not ticked
        b.actif = true; boucle(b, 1_500); assertEquals("cochée mais aucun effet : rien ne part", 0, f.recus.count { !it.second.startsWith("get_prop") })
    }

    @Test fun `en emission la bande devient rouge puis retrouve son etat d'avant`() {
        val f = FausseBande(); var emet = true
        val b = bande(f) { ContexteLed(System.currentTimeMillis(), emission = emet) }
        b.action(mapOf("adresse" to f.adresse, "actif" to "1", "opt_emission" to "1"), true)
        assertTrue(boucle(b, 8_000) { f.recus.any { it.second.startsWith("set_scene [\"color\",16711680") } })
        emet = false
        assertTrue(boucle(b, 8_000) { f.recus.any { it.second.startsWith("set_scene [\"ct\",4000,40]") } })
        assertTrue(f.recus.zipWithNext().all { (a, c) -> c.first - a.first >= 900 })
        assertTrue(b.json().getString("etat").startsWith("répond"))
    }

    @Test fun `apres un redemarrage la bande restee orange est remise et celle de l'utilisateur est laissee`() {
        val pose = fr.f4ioz.satcombo.led.Pose(setOf(0xFF5500), 25, false, fr.f4ioz.satcombo.led.EtatBande(true, 40, 255, 4000, true)).json()
        val f = FausseBande(); f.etat = listOf("on", "25", "${0xFF5500}", "4000", "1", "0", "0", "0")
        val st = StockageMemoire(); st.edit().putString(BandeYeelightPc.CLE_POSE, pose).apply()
        val b = bande(f, st) { ContexteLed(System.currentTimeMillis()) }
        b.action(mapOf("adresse" to f.adresse, "actif" to "1"), true)
        assertTrue(boucle(b, 8_000) { f.recus.any { it.second.startsWith("set_scene [\"ct\",4000,40]") } })
        assertTrue(boucle(b, 2_000) { st.getString(BandeYeelightPc.CLE_POSE, null) == null })
        val g = FausseBande(); g.etat = listOf("on", "70", "${0x00AAFF}", "4000", "1", "0", "0", "0")
        val st2 = StockageMemoire(); st2.edit().putString(BandeYeelightPc.CLE_POSE, pose).apply()
        val b2 = bande(g, st2) { ContexteLed(System.currentTimeMillis()) }
        b2.action(mapOf("adresse" to g.adresse, "actif" to "1"), true)
        boucle(b2, 3_000); assertEquals(listOf("get_prop"), g.recus.map { it.second.substringBefore(' ') }.distinct())
    }

    @Test fun `la liaison coupee est reprise et la case decochee remet l'etat`() {
        val f = FausseBande(); val b = bande(f) { ContexteLed(System.currentTimeMillis(), emission = true) }
        b.action(mapOf("adresse" to f.adresse, "actif" to "1", "opt_emission" to "1"), true)
        assertTrue(boucle(b, 8_000) { f.recus.any { it.second.startsWith("set_scene [\"color\"") } })
        f.coupeLesLiaisons()
        b.action(mapOf("lummax" to "30"), true)
        assertTrue("reconnexion", boucle(b, 12_000) { f.connexions >= 2 })
        b.action(mapOf("actif" to "0"), true)
        assertTrue(boucle(b, 8_000) { f.recus.any { it.second.startsWith("set_scene [\"ct\"") } })
    }

    @Test fun `l'essai fait un flash puis remet et la demo n'ouvre rien`() {
        val f = FausseBande(); val b = bande(f) { ContexteLed(System.currentTimeMillis()) }
        b.adresse = f.adresse
        assertTrue(b.action(mapOf("essai" to "1"), true).getBoolean("ok"))
        assertTrue(boucle(b, 12_000) { f.recus.any { it.second.startsWith("start_cf") } && f.recus.any { it.second.startsWith("set_scene [\"ct\"") } })
        val d = FausseBande(); val demo = bande(d, demo = true) { ContexteLed(System.currentTimeMillis(), emission = true) }
        demo.action(mapOf("adresse" to d.adresse, "actif" to "1", "opt_emission" to "1"), true); boucle(demo, 2_000)
        assertEquals(0, d.connexions); assertFalse(demo.action(mapOf("essai" to "1"), true).getBoolean("ok")); assertFalse(demo.action(mapOf("cherche" to "1"), true).getBoolean("ok"))
    }

    @Test fun `les reglages viennent de la page de ce PC seulement et une adresse publique est refusee`() {
        val f = FausseBande(); val b = bande(f) { ContexteLed(0) }
        assertFalse(b.action(mapOf("actif" to "1"), false).getBoolean("ok")); assertFalse(b.actif)
        assertFalse(b.action(mapOf("adresse" to "8.8.8.8"), true).getBoolean("ok")); assertEquals("", b.adresse)
    }

    @Test fun `la recherche SSDP parle a un faux annonceur local`() {
        val annonceur = DatagramSocket(0, InetAddress.getByName("127.0.0.1")); ouverts += annonceur
        kotlin.concurrent.thread(isDaemon = true) {
            val p = DatagramPacket(ByteArray(512), 512); annonceur.receive(p)
            assertTrue(String(p.data, 0, p.length).contains("ST: wifi_bulb"))
            val r = "HTTP/1.1 200 OK\r\nLocation: yeelight://127.0.0.1:55443\r\nmodel: strip1\r\nname: Test\r\n\r\n".toByteArray()
            annonceur.send(DatagramPacket(r, r.size, p.socketAddress))
        }
        val l = DecouverteYeelight.cherche(InetSocketAddress("127.0.0.1", annonceur.localPort), 1_000)
        assertEquals(listOf(Yeelight.Trouvee("127.0.0.1:55443", "strip1", "Test")), l)
    }
}

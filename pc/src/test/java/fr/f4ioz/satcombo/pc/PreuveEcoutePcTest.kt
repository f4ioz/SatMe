/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.aprs.Adresse
import fr.f4ioz.satcombo.aprs.Aprs
import fr.f4ioz.satcombo.aprs.Paquet
import fr.f4ioz.satcombo.aprs.Trame
import fr.f4ioz.satcombo.plateforme.StockageMemoire
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.ServerSocket
import java.net.Socket

/** « Preuve d'écoute »: off unless chosen, read only, and which iGate heard which frame. */
class PreuveEcoutePcTest {

    private val dossier = File(System.getProperty("java.io.tmpdir"), "satme-preuve-" + System.nanoTime())
    @After fun fin() { dossier.deleteRecursively() }

    private var t = 1_795_000_000_000L
    private var paquets: List<Paquet> = emptyList()
    private var proche = false
    private fun envoi(texte: String, quand: Long) =
        Aprs.lit(Trame(Adresse("APZSME"), Adresse.de("F4IOZ-7"), listOf(Adresse.de("ARISS")), texte.toByteArray(Charsets.ISO_8859_1)), quand).copy(emis = true)
    private fun preuve(st: StockageMemoire = StockageMemoire(), ouvre: (String, Int) -> Socket = { _, _ -> error("pas de réseau dans ce test") }) =
        PreuveEcoutePc(st, { "F4IOZ-7" }, { paquets }, { proche }, dossier, "essai", { t }, ouvre, demarre = false)

    @Test fun coupee_par_defaut_et_voulue_seulement_autour_d_un_envoi_ou_d_un_passage() {
        val p = preuve()
        assertFalse(p.actif); proche = true; assertFalse(p.voulu())
        p.actif = true
        assertTrue(p.voulu()); proche = false; assertFalse(p.voulu())
        paquets = listOf(envoi(">essai", t - 60_000)); assertTrue(p.voulu())
        t += PreuveEcoutePc.GARDE_MS; assertFalse(p.voulu())
    }

    @Test fun une_preuve_est_gardee_une_fois_rattachee_a_son_envoi_et_relue_au_demarrage() {
        val p = preuve()
        val e = envoi(">essai via ISS", t)
        t += 4_000
        assertTrue(p.recoit("F4IOZ-7>APZSME,RS0ISS*,qAR,DB0XYZ-10:>essai via ISS"))
        assertFalse(p.recoit("F4IOZ-7>APZSME,RS0ISS*,qAR,DB0XYZ-10:>essai via ISS"))   // the same again
        assertTrue(p.recoit("F4IOZ-7>APZSME,RS0ISS*,qAO,F4IOZ-10:>essai via ISS"))     // my own iGate: kept, never shown as a proof
        assertFalse(p.recoit("# aprsc keepalive")); assertFalse(p.recoit("DL1ABC>APRS,qAR,DB0XYZ-10:>pas moi"))
        assertEquals(listOf("DB0XYZ-10"), p.pour(e).map { it.igate })
        assertEquals(1, p.json().getJSONArray("preuves").length())
        assertEquals(listOf("DB0XYZ-10"), preuve().pour(e).map { it.igate })
    }

    @Test fun la_connexion_se_presente_en_lecture_seule_avec_le_filtre_et_garde_ce_qui_arrive() {
        val serveur = ServerSocket(0)
        val st = StockageMemoire()
        val p = preuve(st) { _, _ -> Socket("127.0.0.1", serveur.localPort) }
        p.actif = true; proche = true
        var login = ""
        val fil = Thread {
            serveur.accept().use { s ->
                login = s.getInputStream().bufferedReader(Charsets.ISO_8859_1).readLine()
                s.getOutputStream().apply {
                    write("# logresp F4IOZ unverified, server T2TEST\r\nF4IOZ-7>APZSME,RS0ISS*,qAR,DB0XYZ-10:>essai via ISS\r\n".toByteArray(Charsets.ISO_8859_1)); flush() }
                Thread.sleep(1_200)
            }
        }.apply { start() }
        val ecoute = Thread { p.tour() }.apply { start() }
        fil.join(5_000)
        proche = false   // nothing sent, no pass near any more: the connection is let go
        ecoute.join(5_000)
        serveur.close()
        assertEquals("user F4IOZ pass -1 vers SatMe-PC essai filter b/F4IOZ/F4IOZ-*", login)
        assertEquals(listOf("DB0XYZ-10"), p.preuves.map { it.igate })
        assertFalse(p.connecte)
    }
}

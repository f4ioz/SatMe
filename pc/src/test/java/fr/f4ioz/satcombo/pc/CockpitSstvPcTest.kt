/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.plateforme.StockageMemoire
import fr.f4ioz.satcombo.sstv.CompositionSstv
import fr.f4ioz.satcombo.sstv.SstvMeta
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.File
import java.util.concurrent.atomic.AtomicLong
import javax.imageio.ImageIO

/**
 * The SSTV cockpit with a fake rig and the real rig chain on the simulated rig: nothing goes without a confirmed
 * request, one request sends one picture and nothing follows it, ARRÊT releases the key, the rig's guards hold.
 */
class CockpitSstvPcTest {
    private val dossier = File(System.getProperty("java.io.tmpdir"), "satme-cockpit-" + System.nanoTime()).apply { mkdirs() }
    private val sstv = File(dossier, "sstv").apply { mkdirs() }
    private val portee = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @After fun fin() { portee.cancel(); dossier.deleteRecursively() }

    private var t = 1_798_000_000_000L
    private var frequence: Long? = 145_500_000L

    /** A fake rig: every PTT change and every sample counted. */
    private class FauxPoste : EmissionSstvPostePc.Poste {
        val ptt = mutableListOf<Boolean>(); val echantillons = AtomicLong(); var tenu = false; var refus: String? = null; var tot = 180
        override fun refus() = refus
        override fun appuie(client: String): String? { refus?.let { return it }; tenu = true; ptt += true; return null }
        override fun vie(client: String) {}
        override fun relache(raison: String) { if (tenu) { tenu = false; ptt += false } }
        override fun tenuPar(client: String) = tenu
        override fun raisonEtat() = "garde"
        override fun sonInterne(client: String, pcm: ShortArray, n: Int, taux: Int): String? { echantillons.addAndGet(n.toLong()); return null }
        override fun totS() = tot
    }

    private val faux = FauxPoste()
    private fun posteTx(p: EmissionSstvPostePc.Poste? = faux) =
        EmissionSstvPostePc(StockageMemoire(), p, { "F4IOZ" }, { frequence }, horloge = { t }, simule = { false })

    private fun cockpit(poste: EmissionSstvPostePc = posteTx()) = CockpitSstvPc(StockageMemoire(), File(dossier, "sstv-emission"), { "F4IOZ" }, { "JN18FS" },
        null, poste, recues = { emptyList() }, fichierRecu = { File(sstv, it) }, horloge = { t })

    private fun compo(mode: String = "Robot 36") = CompositionSstv.MODELES.getValue("CQ").copy(mode = mode, fond = CompositionSstv.Fond("uni"))

    /** Runs the rig's sender for [ms] (its 20 ms tick), the cockpit's second tick along. */
    private fun avance(p: EmissionSstvPostePc, k: CockpitSstvPc, ms: Long) { var f = 0L; while (f < ms) { t += 20; f += 20; p.tic(); if (f % 1000 == 0L) k.tic() } }

    @Test fun rien_ne_part_sans_confirmation_et_une_demande_n_envoie_qu_une_image() {
        val p = posteTx(); val k = cockpit(p)
        val a = k.ajoute(compo())!!; val b = k.ajoute(compo())!!
        // Nothing at all from adding, from time passing, or from a request not confirmed.
        avance(p, k, 5_000)
        assertTrue(faux.ptt.isEmpty()); assertEquals(0L, faux.echantillons.get())
        assertTrue(k.emet(a, "poste", confirme = false)!!.contains("confirm"))
        assertTrue(faux.ptt.isEmpty())
        // Confirmed: the key down, the picture out (36 s of Robot 36), the key up, and nothing else.
        assertNull(k.emet(a, "poste", confirme = true))
        assertEquals(listOf(true), faux.ptt)
        assertTrue(k.json().getBoolean("emet"))
        // While it goes: a second request is refused.
        assertNotNull(k.emet(b, "poste", confirme = true))
        avance(p, k, 40_000)
        assertEquals(listOf(true, false), faux.ptt)
        assertTrue(faux.echantillons.get() > 36L * 48_000)
        assertEquals("envoyee", k.element(a)!!.etat)
        assertEquals("prete", k.element(b)!!.etat)
        // Minutes later the second picture still waits for its own click.
        avance(p, k, 120_000)
        assertEquals(listOf(true, false), faux.ptt)
        assertFalse(k.json().getBoolean("emet"))
        // The history has the picture sent (file, mode, way); its file is kept.
        val h = k.historique()
        assertEquals(1, h.size); assertEquals("Robot 36", h[0].getString("mode")); assertEquals("poste", h[0].getString("voie")); assertTrue(h[0].getBoolean("entier"))
        assertNotNull(k.envoyee(h[0].getString("fichier")))
    }

    @Test fun arret_relache_le_ptt_tout_de_suite() {
        val p = posteTx(); val k = cockpit(p)
        val a = k.ajoute(compo())!!
        assertNull(k.emet(a, "poste", true))
        avance(p, k, 3_000)
        k.arrete()
        assertEquals(listOf(true, false), faux.ptt)
        val n = faux.echantillons.get()
        avance(p, k, 5_000)
        assertEquals(n, faux.echantillons.get())
        assertEquals("coupee", k.element(a)!!.etat)
        assertFalse(k.historique()[0].getBoolean("entier"))
    }

    @Test fun la_page_sait_avant_le_clic_si_son_image_peut_partir_et_les_emises_ne_s_empilent_pas() {
        val p = posteTx(); val k = cockpit(p)
        assertFalse(k.json().has("compo"))
        k.json("Robot 36", true).getJSONObject("compo").let {
            assertEquals("Robot 36", it.getString("mode")); assertTrue(it.getBoolean("fsk")); assertEquals(38L, it.getLong("s"))
            assertEquals("", it.getString("refus_poste_air")); assertTrue(it.getString("refus_pluto_air").isNotEmpty())
        }
        frequence = 145_800_000L
        assertTrue(k.json("Robot 36").getJSONObject("compo").getString("refus_poste_sat").contains("ISS"))
        assertFalse(k.json("inconnu").has("compo"))
        // Asking sends nothing.
        assertTrue(faux.ptt.isEmpty())
        frequence = 145_500_000L
        repeat(CockpitSstvPc.EMISES_GARDEES + 3) {
            val a = k.ajoute(compo())!!
            assertNull(k.emet(a, "poste", true)); avance(p, k, 1_000); k.arrete(); t += 1000
        }
        val prete = k.ajoute(compo())!!
        val f = k.json().getJSONArray("file")
        assertEquals(CockpitSstvPc.EMISES_GARDEES + 1, f.length())
        assertEquals("prete", k.element(prete)!!.etat)
    }

    @Test fun les_gardes_du_poste_tiennent() {
        val p = posteTx(); val k = cockpit(p)
        val a = k.ajoute(compo())!!
        frequence = null
        assertTrue(k.emet(a, "poste", true)!!.contains("inconnue"))
        frequence = 145_900_000L
        assertTrue(k.emet(a, "poste", true, "air")!!.contains("vers un satellite"))
        frequence = 145_800_000L
        assertTrue(k.emet(a, "poste", true, "sat")!!.contains("ISS"))
        frequence = 145_500_000L
        faux.refus = "le poste ne répond plus"
        assertTrue(k.emet(a, "poste", true)!!.contains("ne répond plus"))
        faux.refus = null
        // A picture longer than the rig's time-out (PD 240: 248 s against 3 min).
        val l = k.ajoute(compo("PD 240"))!!
        assertTrue(k.emet(l, "poste", true)!!.contains("relâche"))
        assertTrue(faux.ptt.isEmpty())
        // The page sees the refusal before any click.
        assertTrue(k.json("PD 240").getJSONObject("compo").getString("refus_poste_air").contains("relâche"))
    }

    @Test fun repondre_preremplit_depuis_le_meta_avec_fskid() {
        val nom = "SatMe_SSTV_QO-100_20261223_055618Z_ScottieS1.png"
        ImageIO.write(BufferedImage(320, 256, BufferedImage.TYPE_INT_RGB), "png", File(sstv, nom))
        File(sstv, SstvMeta.sidecarName(nom)).writeText("sat=QO-100\ntime=1798005378809\nmode=Scottie S1\ncomplete=1\nfskid=PA3EKI\n")
        val k = cockpit()
        val c = k.repondre(nom, 90)!!
        assertEquals("PA3EKI", c.dx); assertEquals("595", c.rst); assertEquals("Scottie S1", c.mode); assertEquals("recue:$nom", c.vignette!!.src)
        // Its thumbnail is read and drawn: the preview is a picture of the mode's size.
        val png = ImageIO.read(k.apercuPng(c).inputStream())
        assertEquals(320, png.width); assertEquals(256, png.height)
        assertNull(k.repondre("absente.png"))
        assertNull(k.repondre("../x.png"))
    }

    @Test fun les_modeles_sont_gardes_dans_les_donnees_de_satme_pc() {
        val k = cockpit()
        assertEquals(listOf("CQ", "Réponse", "73"), k.modeles().keys.toList())
        assertNull(k.enregistreModele("Concours", compo().copy(dx = "PA3EKI")))
        // Read again by another instance (as after a restart): kept, without the correspondent.
        val k2 = cockpit()
        assertEquals("", k2.modeles().getValue("Concours").dx)
        assertTrue(File(dossier, "sstv-emission/modeles.json").isFile)
        k2.supprimeModele("Concours")
        assertFalse(cockpit().modeles().containsKey("Concours"))
        // The queue too survives a restart; a transmission cut by it is not « en cours ».
        val a = k2.ajoute(compo())!!
        assertEquals("prete", cockpit().element(a)!!.etat)
    }

    @Test fun une_photo_collee_devient_une_source() {
        val k = cockpit()
        val b = BufferedImage(50, 40, BufferedImage.TYPE_INT_RGB).also { it.setRGB(1, 1, 0xFF0000) }
        val o = java.io.ByteArrayOutputStream().also { ImageIO.write(b, "jpg", it) }.toByteArray()
        val src = k.colle(o).getOrThrow()
        assertTrue(src, CompositionSstv.srcValide(src))
        assertNotNull(k.source(src, 320, 256))
        assertTrue(k.colle("pas une image".toByteArray()).isFailure)
    }

    /** The real rig chain ([EmissionPostePc]) on the simulated rig: the PTT goes through it, released at the end. */
    @Test fun la_voie_poste_passe_par_la_chaine_ptt_existante() {
        val st = StationPc(StockageMemoire(), Catalogue(dossier, enLigne = false), PortsSeriePc(), portee)
        st.settings.manualLocator = "JN18FS"
        st.connecteCat("SIM", 0, 0)
        val fin = System.currentTimeMillis() + 5_000
        while (!(st.etat.value.catConnecte && st.posteSimule != null)) { check(System.currentTimeMillis() < fin); Thread.sleep(20) }
        val recus = AtomicLong()
        val chaine = EmissionPostePc(st, { null }, { t }, { _, _ -> object : EmissionPostePc.Sortie {
            override val nom = "fausse"
            override fun pousse(pcm: ShortArray, n: Int, taux: Int): String? { recus.addAndGet(n.toLong()); return null }
            override fun ferme() {}
        } })
        val p = posteTx(EmissionSstvPostePc.DuPc(chaine)); val k = cockpit(p)
        val a = k.ajoute(compo())!!
        assertTrue(st.posteSimule!!.commandesPtt.isEmpty())
        assertNull(k.emet(a, "poste", true))
        assertTrue(st.posteSimule!!.transmitting)
        var f = 0L
        while (f < 40_000) { t += 20; f += 20; p.tic(); chaine.tic(); if (f % 1000 == 0L) k.tic() }
        assertFalse(st.posteSimule!!.transmitting)
        assertEquals(listOf(true, false), st.posteSimule!!.commandesPtt.toList())
        assertTrue(recus.get() > 30L * 48_000)
        assertEquals("envoyee", k.element(a)!!.etat)
    }
}
